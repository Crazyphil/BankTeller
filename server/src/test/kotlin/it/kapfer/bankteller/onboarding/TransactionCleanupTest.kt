package it.kapfer.bankteller.onboarding

import it.kapfer.bankteller.database.BankTellerDatabase
import it.kapfer.bankteller.enablebanking.TransactionAmount
import it.kapfer.bankteller.enablebanking.TransactionParty
import it.kapfer.bankteller.enablebanking.TransactionResource
import it.kapfer.bankteller.server.DatabaseFactory
import it.kapfer.bankteller.sync.TransactionStore
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * JVM tests for the transaction cleanup paths (transaction-sync task 2.4):
 * remove-connection deletion (same transaction), local-copy deletion, and the
 * re-authorization merge's sync-run null-out.
 *
 * Each test gets a fresh `:memory:` database.
 */
class TransactionCleanupTest {

    companion object {
        init {
            System.setProperty("database.path", ":memory:")
        }
    }

    private fun freshDb(): BankTellerDatabase = DatabaseFactory.init()

    private fun store(db: BankTellerDatabase) = EbSessionStore(db)

    /** Seeds a session with one account and returns (session row id, account row id). */
    private fun seedSessionWithAccount(
        db: BankTellerDatabase,
        sessionId: String,
        uid: String,
        iban: String,
        hash: String,
    ): Pair<Long, Long> {
        store(db).mergeSession(
            sessionId = sessionId,
            aspspName = "Bank",
            aspspCountry = "DE",
            psuType = "personal",
            accounts = listOf(EbSessionStore.MergedAccount(iban, uid, "EUR", "Acc", hash)),
        )
        val session = db.ebSessionsQueries.selectSessionBySessionId(sessionId).executeAsOne()
        val account = db.ebSessionsQueries
            .selectAccountsBySessionIds(listOf(session.id))
            .executeAsOne()
        return session.id to account.id
    }

    private fun insertRun(db: BankTellerDatabase, sessionRowId: Long): Long {
        db.balancesQueries.insertSyncLog(
            session_id = sessionRowId,
            sync_type = "manual",
            started_at = 1_000L,
            completed_at = 1_001L,
            status = "success",
            error_code = null,
            error_message = null,
        )
        return db.balancesQueries.selectLatestSyncLogIdBySessionId(sessionRowId).executeAsOne()
    }

    private fun addTransaction(db: BankTellerDatabase, accountId: Long, syncLogId: Long? = null) {
        TransactionStore(db).applyFetchedTransactions(
            accountId = accountId,
            syncLogId = syncLogId,
            resources = listOf(
                TransactionResource(
                    status = "BOOK",
                    transactionAmount = TransactionAmount(currency = "EUR", amount = "12.30"),
                    creditDebitIndicator = "DBIT",
                    entryReference = "ref-1",
                    bookingDate = "2026-11-01",
                    debtor = TransactionParty(name = "Shop"),
                    remittanceInformation = listOf("Invoice 1"),
                ),
            ),
        )
    }

    private fun BankTellerDatabase.transactionCount(accountId: Long): Long =
        transactionsQueries.countTransactionsByAccountId(accountId).executeAsOne()

    // ------------------------------------------------------------------
    // Remove-connection cleanup
    // ------------------------------------------------------------------

    @Test
    fun `remove connection deletes the connection's transactions with everything else`() {
        val db = freshDb()
        val (sessionRowId, accountId) = seedSessionWithAccount(db, "sess-1", "u1", "DE1", "hash-1")
        val runId = insertRun(db, sessionRowId)
        addTransaction(db, accountId, runId)
        assertEquals(1L, db.transactionCount(accountId))

        store(db).removeConnectionCleanup(sessionRowId)

        assertEquals(0L, db.transactionCount(accountId), "no orphaned transaction rows may survive removal")
        assertEquals(0L, db.ebSessionsQueries.countAccounts().executeAsOne())
        assertEquals(0L, db.ebSessionsQueries.countSessions().executeAsOne())
        assertEquals(0L, db.balancesQueries.countSyncLogsBySessionId(sessionRowId).executeAsOne())
    }

    @Test
    fun `remove connection is atomic - a mid-failure leaves no partial state`() {
        val db = freshDb()
        val (sessionRowId, accountId) = seedSessionWithAccount(db, "sess-1", "u1", "DE1", "hash-1")
        val runId = insertRun(db, sessionRowId)
        addTransaction(db, accountId, runId)

        val driver = assertNotNull(DatabaseFactory.lastInitializedDriver)
        // Inject a failure at the LAST step of the cleanup transaction (the
        // sync_log deletion), after accounts/transactions/balances were
        // already deleted inside the transaction.
        driver.execute(
            null,
            "CREATE TRIGGER fail_sync_log_delete BEFORE DELETE ON sync_log " +
                "BEGIN SELECT RAISE(ABORT, 'injected mid-removal failure'); END",
            0,
        )

        try {
            assertFailsWith<Throwable> { store(db).removeConnectionCleanup(sessionRowId) }
            // Everything must be back: the transaction rolled back as a unit.
            assertEquals(1L, db.ebSessionsQueries.countSessions().executeAsOne(), "session survived the rollback")
            assertEquals(1L, db.ebSessionsQueries.countAccounts().executeAsOne(), "account survived the rollback")
            assertEquals(1L, db.transactionCount(accountId), "transactions survived the rollback")
        } finally {
            driver.execute(null, "DROP TRIGGER fail_sync_log_delete", 0)
        }

        // A clean retry completes the whole removal.
        store(db).removeConnectionCleanup(sessionRowId)
        assertEquals(0L, db.transactionCount(accountId))
        assertEquals(0L, db.ebSessionsQueries.countAccounts().executeAsOne())
    }

    // ------------------------------------------------------------------
    // Local-copy deletion
    // ------------------------------------------------------------------

    @Test
    fun `local copy deletion deletes the account's transactions in the same transaction`() {
        val db = freshDb()
        val (_, localAccountId) = seedSessionWithAccount(db, "sess-1", "u1", "DE1", "hash-1")
        addTransaction(db, localAccountId)

        // A same-bank re-authorization with a different account keeps u1 as a
        // local copy.
        store(db).mergeSession(
            sessionId = "sess-2",
            aspspName = "Bank",
            aspspCountry = "DE",
            psuType = "personal",
            accounts = listOf(EbSessionStore.MergedAccount("DE2", "u2", "EUR", "Acc2", "hash-2")),
        )
        assertEquals(
            0L,
            db.ebSessionsQueries.selectAccountById(localAccountId).executeAsOne().in_consent,
            "u1 must be a kept-as-local-copy account",
        )
        assertEquals(1L, db.transactionCount(localAccountId))

        val deleted = store(db).deleteLocalCopyAccounts(listOf(localAccountId))

        assertEquals(listOf(localAccountId), deleted)
        assertEquals(0L, db.transactionCount(localAccountId))
        assertNull(db.ebSessionsQueries.selectAccountById(localAccountId).executeAsOneOrNull())
        // The live account of the new session is untouched.
        val live = db.ebSessionsQueries
            .selectAccountsBySessionIds(listOf(db.ebSessionsQueries.selectSessionBySessionId("sess-2").executeAsOne().id))
            .executeAsOne()
        assertEquals("u2", live.uid)
    }

    @Test
    fun `single local copy deletion also removes its transactions`() {
        val db = freshDb()
        val (_, localAccountId) = seedSessionWithAccount(db, "sess-1", "u1", "DE1", "hash-1")
        addTransaction(db, localAccountId)
        store(db).mergeSession(
            sessionId = "sess-2",
            aspspName = "Bank",
            aspspCountry = "DE",
            psuType = "personal",
            accounts = listOf(EbSessionStore.MergedAccount("DE2", "u2", "EUR", "Acc2", "hash-2")),
        )

        assertEquals(true, store(db).deleteLocalCopyAccount(localAccountId))
        assertEquals(0L, db.transactionCount(localAccountId))
    }

    // ------------------------------------------------------------------
    // Re-authorization merge
    // ------------------------------------------------------------------

    @Test
    fun `re-auth merge keeps matched transactions and nulls their sync-run reference`() {
        val db = freshDb()
        val (sessionRowId, accountId) = seedSessionWithAccount(db, "sess-1", "u1", "DE1", "hash-1")
        val oldRunId = insertRun(db, sessionRowId)
        addTransaction(db, accountId, oldRunId)
        assertEquals(oldRunId, db.transactionsQueries.selectTransactionsByAccountId(accountId).executeAsOne().sync_log_id)

        // Same-bank re-authorization matching the account by identification
        // hash: the account is re-pointed, its transaction survives, and the
        // old session's sync_log deletion nulls the reference through the FK.
        store(db).mergeSession(
            sessionId = "sess-2",
            aspspName = "Bank",
            aspspCountry = "DE",
            psuType = "personal",
            accounts = listOf(EbSessionStore.MergedAccount("DE1", "u1", "EUR", "Acc", "hash-1")),
        )

        val transaction = db.transactionsQueries.selectTransactionsByAccountId(accountId).executeAsOne()
        assertNull(transaction.sync_log_id, "old session's sync-log deletion must null the reference")
        assertEquals(accountId, transaction.account_id, "the transaction stays joined to the matched account")
        assertEquals(1L, db.transactionCount(accountId))
        // The account now points at the new session.
        assertEquals(
            "sess-2",
            db.ebSessionsQueries.selectSessionById(
                db.ebSessionsQueries.selectAccountById(accountId).executeAsOne().session_id,
            ).executeAsOne().session_id,
        )
        // The old run is gone.
        assertEquals(0L, db.balancesQueries.countSyncLogsBySessionId(sessionRowId).executeAsOne())
    }
}