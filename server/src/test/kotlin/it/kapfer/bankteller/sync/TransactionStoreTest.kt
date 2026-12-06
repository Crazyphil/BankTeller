package it.kapfer.bankteller.sync

import it.kapfer.bankteller.database.BankTellerDatabase
import it.kapfer.bankteller.database.Transactions
import it.kapfer.bankteller.enablebanking.OtherAccountIdentification
import it.kapfer.bankteller.enablebanking.TransactionAccount
import it.kapfer.bankteller.enablebanking.TransactionAmount
import it.kapfer.bankteller.enablebanking.TransactionExchangeRate
import it.kapfer.bankteller.enablebanking.TransactionParty
import it.kapfer.bankteller.onboarding.EbSessionStore
import it.kapfer.bankteller.server.DatabaseFactory
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * JVM tests for [TransactionStore] — booked identity/upsert (task 2.2) and the
 * pending-overlay reconcile/promotion (task 2.3).
 *
 * Each test gets a fresh `:memory:` database.
 */
class TransactionStoreTest {

    companion object {
        init {
            System.setProperty("database.path", ":memory:")
        }
    }

    private fun freshDb(): BankTellerDatabase = DatabaseFactory.init()

    /** Seeds one session with one account; returns the account row id. */
    private fun seedAccount(db: BankTellerDatabase, uid: String = "uid-1"): Long {
        val store = EbSessionStore(db)
        store.mergeSession(
            sessionId = "sess-1",
            aspspName = "Bank",
            aspspCountry = "DE",
            psuType = "personal",
            accounts = listOf(
                EbSessionStore.MergedAccount("DE1", uid, "EUR", "Acc", "hash-1"),
            ),
        )
        val session = db.ebSessionsQueries.selectSessionBySessionId("sess-1").executeAsOne()
        return db.ebSessionsQueries
            .selectAccountsBySessionIds(listOf(session.id))
            .executeAsOne()
            .id
    }

    private fun BankTellerDatabase.count(accountId: Long): Long =
        transactionsQueries.countTransactionsByAccountId(accountId).executeAsOne()

    private fun BankTellerDatabase.rows(accountId: Long): List<Transactions> =
        transactionsQueries.selectTransactionsByAccountId(accountId).executeAsList()

    // ------------------------------------------------------------------
    // Task 2.2 — booked identity
    // ------------------------------------------------------------------

    @Test
    fun `stable reference refetch updates in place and never duplicates`() {
        val db = freshDb()
        val accountId = seedAccount(db)
        val store = TransactionStore(db)

        val first = store.applyFetchedTransactions(
            accountId = accountId,
            syncLogId = null,
            resources = listOf(booked(entryReference = "ref-1", amount = "12.30")),
            nowMillis = 1_000L,
        )
        assertEquals(1, first.inserted)
        assertEquals(1L, db.count(accountId))
        assertEquals("-12.30", db.rows(accountId).single().amount)

        // Re-fetch with the same reference and a changed amount: update in
        // place, still exactly one row.
        val second = store.applyFetchedTransactions(
            accountId = accountId,
            syncLogId = null,
            resources = listOf(booked(entryReference = "ref-1", amount = "12.45")),
            nowMillis = 2_000L,
        )
        assertEquals(1, second.updated)
        assertEquals(1L, db.count(accountId))
        val row = db.rows(accountId).single()
        assertEquals("-12.45", row.amount)
        assertEquals(2_000L, row.updated_at)
        assertEquals(1_000L, row.created_at)
    }

    @Test
    fun `null reference stored without invented reference and not duplicated on refetch`() {
        val db = freshDb()
        val accountId = seedAccount(db)
        val store = TransactionStore(db)

        val first = store.applyFetchedTransactions(
            accountId = accountId,
            syncLogId = null,
            resources = listOf(booked(entryReference = null, amount = "8.00")),
            nowMillis = 1_000L,
        )
        assertEquals(1, first.inserted)
        val stored = db.rows(accountId).single()
        assertNull(stored.entry_reference, "NULL-reference entries keep entry_reference NULL — never an invented value")

        val second = store.applyFetchedTransactions(
            accountId = accountId,
            syncLogId = null,
            resources = listOf(booked(entryReference = null, amount = "8.00")),
            nowMillis = 2_000L,
        )
        assertEquals(0, second.inserted)
        assertEquals(1, second.updated)
        assertEquals(1L, db.count(accountId), "re-fetch of a NULL-reference entry must not duplicate")
        assertNull(db.rows(accountId).single().entry_reference)
    }

    @Test
    fun `two identical null-reference entries are stored twice and reconciled occurrence by occurrence`() {
        val db = freshDb()
        val accountId = seedAccount(db)
        val store = TransactionStore(db)

        val first = store.applyFetchedTransactions(
            accountId = accountId,
            syncLogId = null,
            resources = listOf(
                booked(entryReference = null, amount = "3.00"),
                booked(entryReference = null, amount = "3.00"),
            ),
            nowMillis = 1_000L,
        )
        assertEquals(2, first.inserted)
        assertEquals(2L, db.count(accountId))

        // Re-fetch both: each matches an existing row; no third row appears.
        val second = store.applyFetchedTransactions(
            accountId = accountId,
            syncLogId = null,
            resources = listOf(
                booked(entryReference = null, amount = "3.00"),
                booked(entryReference = null, amount = "3.00"),
            ),
            nowMillis = 2_000L,
        )
        assertEquals(0, second.inserted)
        assertEquals(2, second.updated)
        assertEquals(2L, db.count(accountId))
    }

    @Test
    fun `reference appearing later adopts the stored null-reference row instead of duplicating`() {
        val db = freshDb()
        val accountId = seedAccount(db)
        val store = TransactionStore(db)

        store.applyFetchedTransactions(
            accountId = accountId,
            syncLogId = null,
            resources = listOf(booked(entryReference = null, amount = "5.00")),
            nowMillis = 1_000L,
        )
        val second = store.applyFetchedTransactions(
            accountId = accountId,
            syncLogId = null,
            resources = listOf(booked(entryReference = "ref-late", amount = "5.00")),
            nowMillis = 2_000L,
        )
        assertEquals(0, second.inserted)
        assertEquals(1, second.updated)
        assertEquals(1L, db.count(accountId))
        assertEquals("ref-late", db.rows(accountId).single().entry_reference)
    }

    @Test
    fun `content hash fallback is scoped to the booking date window`() {
        val db = freshDb()
        val accountId = seedAccount(db)
        val store = TransactionStore(db)

        store.applyFetchedTransactions(
            accountId = accountId,
            syncLogId = null,
            resources = listOf(booked(entryReference = null, amount = "5.00", bookingDate = "2026-01-10")),
            nowMillis = 1_000L,
        )
        // Same content but a booking date outside the window: identical hash —
        // the window-scoped lookup must not see the January row, so a new row
        // is inserted.
        val outside = store.applyFetchedTransactions(
            accountId = accountId,
            syncLogId = null,
            resources = listOf(booked(entryReference = null, amount = "5.00", bookingDate = "2026-02-10")),
            window = TransactionStore.FetchWindow("2026-02-01", "2026-02-28"),
            nowMillis = 2_000L,
        )
        assertEquals(1, outside.inserted)
        assertEquals(2L, db.count(accountId))

        // In-window re-fetch updates the February row (no third row).
        val inside = store.applyFetchedTransactions(
            accountId = accountId,
            syncLogId = null,
            resources = listOf(booked(entryReference = null, amount = "5.00", bookingDate = "2026-02-10")),
            window = TransactionStore.FetchWindow("2026-02-01", "2026-02-28"),
            nowMillis = 3_000L,
        )
        assertEquals(0, inside.inserted)
        assertEquals(1, inside.updated)
        assertEquals(2L, db.count(accountId))
    }

    // ------------------------------------------------------------------
    // Task 2.3 — pending overlay + promotion
    // ------------------------------------------------------------------

    @Test
    fun `pending amount change updates in place`() {
        val db = freshDb()
        val accountId = seedAccount(db)
        val store = TransactionStore(db)

        val first = store.applyFetchedTransactions(
            accountId = accountId,
            syncLogId = null,
            resources = listOf(pending(amount = "5.00", bookingDate = "2026-11-10")),
            nowMillis = 1_000L,
        )
        assertEquals(1, first.pendingInserted)
        assertEquals("-5.00", db.rows(accountId).single().amount)

        val second = store.applyFetchedTransactions(
            accountId = accountId,
            syncLogId = null,
            resources = listOf(pending(amount = "7.50", bookingDate = "2026-11-10")),
            nowMillis = 2_000L,
        )
        assertEquals(1, second.pendingUpdated)
        assertEquals(1L, db.count(accountId), "amount change must update the pending row in place, not duplicate")
        assertEquals("-7.50", db.rows(accountId).single().amount)
    }

    @Test
    fun `booked arrival promotes the matching pending row and records the previous amount when it differed`() {
        val db = freshDb()
        val accountId = seedAccount(db)
        val store = TransactionStore(db)

        store.applyFetchedTransactions(
            accountId = accountId,
            syncLogId = null,
            resources = listOf(pending(amount = "7.50", bookingDate = "2026-11-10")),
            nowMillis = 1_000L,
        )
        assertEquals("PDNG", db.rows(accountId).single().status)

        // Booked arrival with the SAME amount: promotion recorded, previous
        // amount not needed.
        val same = store.applyFetchedTransactions(
            accountId = accountId,
            syncLogId = null,
            resources = listOf(booked(entryReference = "ref-p", amount = "7.50", bookingDate = "2026-11-10")),
            nowMillis = 2_000L,
        )
        assertEquals(1, same.promoted)
        assertEquals(1L, db.count(accountId))
        val promoted = db.rows(accountId).single()
        assertEquals("BOOK", promoted.status)
        assertEquals("PDNG", promoted.promoted_from_status)
        assertNull(promoted.promoted_previous_amount)

        // A different pending amount promoted later records the previous amount.
        store.applyFetchedTransactions(
            accountId = accountId,
            syncLogId = null,
            resources = listOf(pending(amount = "9.99", bookingDate = "2026-11-11")),
            nowMillis = 3_000L,
        )
        val changed = store.applyFetchedTransactions(
            accountId = accountId,
            syncLogId = null,
            resources = listOf(booked(entryReference = "ref-q", amount = "8.00", bookingDate = "2026-11-11")),
            nowMillis = 4_000L,
        )
        assertEquals(1, changed.promoted)
        val second = db.rows(accountId).first { it.entry_reference == "ref-q" }
        assertEquals("PDNG", second.promoted_from_status)
        assertEquals("-9.99", second.promoted_previous_amount, "previous pending amount recorded when the booked amount differed")
        assertEquals("-8.00", second.amount)
    }

    @Test
    fun `promotion marker survives later field updates`() {
        // Task 4.3 (review B1, amended delta): the promotion detail is a
        // PERMANENT row fact — "this row was promoted from pending, at
        // amount X" is history the row's current status does not carry.
        // updateTransactionFields never touches the promoted columns, so a
        // later re-fetch updating the row's fields must leave the marker
        // intact (the spec's old clearing clause is dropped by the amendment).
        val db = freshDb()
        val accountId = seedAccount(db)
        val store = TransactionStore(db)

        // Promote: pending 9.99 → booked 8.00 (marker recorded with the
        // previous amount).
        store.applyFetchedTransactions(
            accountId = accountId,
            syncLogId = null,
            resources = listOf(pending(amount = "9.99", bookingDate = "2026-11-11")),
            nowMillis = 1_000L,
        )
        store.applyFetchedTransactions(
            accountId = accountId,
            syncLogId = null,
            resources = listOf(booked(entryReference = "ref-q", amount = "8.00", bookingDate = "2026-11-11")),
            nowMillis = 2_000L,
        )
        val promoted = db.rows(accountId).single()
        assertEquals("PDNG", promoted.promoted_from_status)
        assertEquals("-9.99", promoted.promoted_previous_amount)

        // A later fetch updates the same row's fields in place (same stable
        // reference): the amount and remittance change, the marker survives.
        val updated = it.kapfer.bankteller.enablebanking.TransactionResource(
            status = "BOOK",
            transactionAmount = TransactionAmount(currency = "EUR", amount = "8.00"),
            creditDebitIndicator = "DBIT",
            entryReference = "ref-q",
            bookingDate = "2026-11-11",
            debtor = TransactionParty(name = "Shop"),
            remittanceInformation = listOf("Invoice 1 — corrected"),
        )
        store.applyFetchedTransactions(
            accountId = accountId,
            syncLogId = null,
            resources = listOf(updated),
            nowMillis = 3_000L,
        )
        assertEquals(1L, db.count(accountId), "stable-reference re-fetch updates in place, no duplicate")
        val survivor = db.rows(accountId).single()
        assertEquals("BOOK", survivor.status)
        // The store persists remittance as its JSON array form — the raw
        // string lives in the parse layer, not the column.
        assertEquals("[\"Invoice 1 — corrected\"]", survivor.remittance_information, "fields updated by the re-fetch")
        assertEquals(
            "PDNG",
            survivor.promoted_from_status,
            "promotion marker is a permanent row fact — never cleared by later updates",
        )
        assertEquals(
            "-9.99",
            survivor.promoted_previous_amount,
            "the recorded previous amount survives later field updates",
        )
    }

    @Test
    fun `single run absence does not delete a pending row, two consecutive runs do`() {
        val db = freshDb()
        val accountId = seedAccount(db)
        val store = TransactionStore(db)

        store.applyFetchedTransactions(
            accountId = accountId,
            syncLogId = null,
            resources = listOf(pending(amount = "4.00", bookingDate = "2026-11-10")),
            nowMillis = 1_000L,
        )
        assertEquals(1L, db.count(accountId))

        // One successful fetch without the entry: absent once, kept.
        val absent1 = store.applyFetchedTransactions(accountId = accountId, syncLogId = null, resources = emptyList(), nowMillis = 2_000L)
        assertEquals(0, absent1.pendingRemoved)
        assertEquals(1L, db.count(accountId))
        assertEquals(1L, db.rows(accountId).single().pending_absence_streak)

        // Second consecutive absence: removed.
        val absent2 = store.applyFetchedTransactions(accountId = accountId, syncLogId = null, resources = emptyList(), nowMillis = 3_000L)
        assertEquals(1, absent2.pendingRemoved)
        assertEquals(0L, db.count(accountId))
    }

    @Test
    fun `a pending row seen again between absences resets its streak and is never deleted by one gap`() {
        val db = freshDb()
        val accountId = seedAccount(db)
        val store = TransactionStore(db)

        store.applyFetchedTransactions(
            accountId = accountId,
            syncLogId = null,
            resources = listOf(pending(amount = "4.00", bookingDate = "2026-11-10")),
            nowMillis = 1_000L,
        )
        // Gap run.
        store.applyFetchedTransactions(accountId = accountId, syncLogId = null, resources = emptyList(), nowMillis = 2_000L)
        assertEquals(1L, db.rows(accountId).single().pending_absence_streak)
        // Back again: reset.
        store.applyFetchedTransactions(
            accountId = accountId,
            syncLogId = null,
            resources = listOf(pending(amount = "4.00", bookingDate = "2026-11-10")),
            nowMillis = 3_000L,
        )
        assertEquals(1L, db.count(accountId))
        assertEquals(0L, db.rows(accountId).single().pending_absence_streak)
        // One more gap run is again NOT enough to delete.
        store.applyFetchedTransactions(accountId = accountId, syncLogId = null, resources = emptyList(), nowMillis = 4_000L)
        assertEquals(1L, db.count(accountId), "a single gap after a reset must not delete")
        // Second consecutive gap run deletes.
        store.applyFetchedTransactions(accountId = accountId, syncLogId = null, resources = emptyList(), nowMillis = 5_000L)
        assertEquals(0L, db.count(accountId))
    }

    @Test
    fun `sync log id is the first-recording reference and is never overwritten by refetches`() {
        val db = freshDb()
        val accountId = seedAccount(db)
        // A run header so the FK reference is real.
        val session = db.ebSessionsQueries.selectSessionBySessionId("sess-1").executeAsOne()
        db.balancesQueries.insertSyncLog(
            session_id = session.id,
            sync_type = "manual",
            started_at = 1L,
            completed_at = 2L,
            status = "success",
            error_code = null,
            error_message = null,
        )
        val runId = db.balancesQueries.selectLatestSyncLogIdBySessionId(session.id).executeAsOne()
        val store = TransactionStore(db)

        store.applyFetchedTransactions(
            accountId = accountId,
            syncLogId = runId,
            resources = listOf(booked(entryReference = "ref-1", amount = "1.00")),
            nowMillis = 1_000L,
        )
        val stored = db.rows(accountId).single()
        assertEquals(runId, stored.sync_log_id)

        // A later run (different id) re-fetches the same entry: the reference
        // must stay on the FIRST-recording run.
        store.applyFetchedTransactions(
            accountId = accountId,
            syncLogId = runId + 1,
            resources = listOf(booked(entryReference = "ref-1", amount = "1.00")),
            nowMillis = 2_000L,
        )
        assertEquals(runId, db.rows(accountId).single().sync_log_id)
    }

    @Test
    fun `pending and booked arrival in the same fetch promotes in place`() {
        val db = freshDb()
        val accountId = seedAccount(db)
        val store = TransactionStore(db)

        // A page-order race: the pending entry and its booked arrival arrive in
        // one fetch. The reconcile must not leave both rows.
        val result = store.applyFetchedTransactions(
            accountId = accountId,
            syncLogId = null,
            resources = listOf(
                pending(amount = "7.50", bookingDate = "2026-11-10"),
                booked(entryReference = "ref-x", amount = "7.50", bookingDate = "2026-11-10"),
            ),
            nowMillis = 1_000L,
        )
        assertEquals(1, result.promoted)
        assertEquals(1L, db.count(accountId), "a same-fetch pending + booked pair must collapse to one promoted row")
        val row = db.rows(accountId).single()
        assertEquals("BOOK", row.status)
        assertEquals("PDNG", row.promoted_from_status)
    }

    @Test
    fun `fetch of only pending and only booked mixes correctly`() {
        val db = freshDb()
        val accountId = seedAccount(db)
        val store = TransactionStore(db)

        val result = store.applyFetchedTransactions(
            accountId = accountId,
            syncLogId = null,
            resources = listOf(
                booked(entryReference = "b1", amount = "10.00"),
                pending(amount = "5.00", bookingDate = "2026-11-10"),
            ),
            nowMillis = 1_000L,
        )
        assertEquals(1, result.inserted)
        assertEquals(1, result.pendingInserted)
        assertEquals(2L, db.count(accountId))
        assertTrue(db.rows(accountId).any { it.status == "PDNG" })
        assertTrue(db.rows(accountId).any { it.status == "BOOK" })
    }

    // ------------------------------------------------------------------
    // Task 2.7 — record-everything capture fields (design D9)
    // ------------------------------------------------------------------

    @Test
    fun `capture fields round-trip on insert and update in place`() {
        val db = freshDb()
        val accountId = seedAccount(db)
        val store = TransactionStore(db)

        val first = store.applyFetchedTransactions(
            accountId = accountId,
            syncLogId = null,
            resources = listOf(captured()),
            nowMillis = 1_000L,
        )
        assertEquals(1, first.inserted)
        val inserted = db.rows(accountId).single()
        assertEquals("5411", inserted.merchant_category_code)
        assertEquals("RF18539007547034", inserted.reference_number)
        assertEquals("INTL", inserted.reference_number_schema)
        assertEquals("0.8555", inserted.exchange_rate)
        assertEquals("internal note", inserted.note)
        assertEquals("CID-1", inserted.creditor_other_identification)
        assertEquals("SCHEME-C", inserted.creditor_other_scheme)
        assertEquals("DID-1", inserted.debtor_other_identification)
        assertEquals("SCHEME-D", inserted.debtor_other_scheme)

        // Same stable reference, different capture values: the update-in-place
        // path (not an insert) rewrites every capture column.
        val second = store.applyFetchedTransactions(
            accountId = accountId,
            syncLogId = null,
            resources = listOf(
                captured(
                    merchantCategoryCode = "5814",
                    referenceNumber = "RF99",
                    referenceNumberSchema = "SEBG",
                    exchangeRate = "1.1234",
                    note = "changed note",
                    creditorOtherIdentification = "CID-2",
                    creditorOtherScheme = "SCHEME-C2",
                    debtorOtherIdentification = "DID-2",
                    debtorOtherScheme = "SCHEME-D2",
                ),
            ),
            nowMillis = 2_000L,
        )
        assertEquals(0, second.inserted)
        assertEquals(1, second.updated)
        assertEquals(1L, db.count(accountId))
        val updated = db.rows(accountId).single()
        assertEquals("5814", updated.merchant_category_code)
        assertEquals("RF99", updated.reference_number)
        assertEquals("SEBG", updated.reference_number_schema)
        assertEquals("1.1234", updated.exchange_rate)
        assertEquals("changed note", updated.note)
        assertEquals("CID-2", updated.creditor_other_identification)
        assertEquals("SCHEME-C2", updated.creditor_other_scheme)
        assertEquals("DID-2", updated.debtor_other_identification)
        assertEquals("SCHEME-D2", updated.debtor_other_scheme)
    }

    @Test
    fun `capture fields are excluded from the content hash so a refetch still matches`() {
        val db = freshDb()
        val accountId = seedAccount(db)
        val store = TransactionStore(db)

        // A NULL reference forces the content-hash fallback (no stable key).
        store.applyFetchedTransactions(
            accountId = accountId,
            syncLogId = null,
            resources = listOf(captured(entryReference = null)),
            nowMillis = 1_000L,
        )
        val hashBefore = db.rows(accountId).single().content_hash
        assertEquals(1L, db.count(accountId))

        // Same identity content, DIFFERENT capture values: if the capture
        // fields were folded into the hash this would insert a duplicate.
        val second = store.applyFetchedTransactions(
            accountId = accountId,
            syncLogId = null,
            resources = listOf(
                captured(
                    entryReference = null,
                    merchantCategoryCode = "5814",
                    referenceNumber = "RF99",
                    note = "changed note",
                ),
            ),
            nowMillis = 2_000L,
        )
        assertEquals(0, second.inserted, "capture-field changes must not re-key a NULL-reference row")
        assertEquals(1, second.updated)
        assertEquals(1L, db.count(accountId))
        val updated = db.rows(accountId).single()
        assertEquals(hashBefore, updated.content_hash, "content hash composition excludes the capture fields")
        assertEquals("5814", updated.merchant_category_code)
        assertEquals("RF99", updated.reference_number)
        assertEquals("changed note", updated.note)
    }

    @Test
    fun `transaction without capture fields stores them all null`() {
        val db = freshDb()
        val accountId = seedAccount(db)
        val store = TransactionStore(db)

        store.applyFetchedTransactions(
            accountId = accountId,
            syncLogId = null,
            resources = listOf(booked(entryReference = "ref-1", amount = "1.00")),
            nowMillis = 1_000L,
        )
        val row = db.rows(accountId).single()
        assertNull(row.merchant_category_code)
        assertNull(row.reference_number)
        assertNull(row.reference_number_schema)
        assertNull(row.exchange_rate)
        assertNull(row.note)
        assertNull(row.creditor_other_identification)
        assertNull(row.creditor_other_scheme)
        assertNull(row.debtor_other_identification)
        assertNull(row.debtor_other_scheme)
    }

    // ------------------------------------------------------------------
    // Fixtures
    // ------------------------------------------------------------------

    private fun booked(
        entryReference: String?,
        amount: String,
        bookingDate: String = "2026-11-01",
        counterparty: String = "Shop",
    ) = it.kapfer.bankteller.enablebanking.TransactionResource(
        status = "BOOK",
        transactionAmount = TransactionAmount(currency = "EUR", amount = amount),
        creditDebitIndicator = "DBIT",
        entryReference = entryReference,
        bookingDate = bookingDate,
        debtor = TransactionParty(name = counterparty),
        remittanceInformation = listOf("Invoice 1"),
    )

    private fun pending(
        amount: String,
        bookingDate: String,
        counterparty: String = "Shop",
    ) = it.kapfer.bankteller.enablebanking.TransactionResource(
        status = "PDNG",
        transactionAmount = TransactionAmount(currency = "EUR", amount = amount),
        creditDebitIndicator = "DBIT",
        entryReference = null,
        bookingDate = bookingDate,
        debtor = TransactionParty(name = counterparty),
        remittanceInformation = listOf("Invoice 1"),
    )

    /** A booked entry carrying every record-everything capture field. */
    private fun captured(
        entryReference: String? = "cap-1",
        merchantCategoryCode: String? = "5411",
        referenceNumber: String? = "RF18539007547034",
        referenceNumberSchema: String? = "INTL",
        exchangeRate: String? = "0.8555",
        note: String? = "internal note",
        creditorOtherIdentification: String? = "CID-1",
        creditorOtherScheme: String? = "SCHEME-C",
        debtorOtherIdentification: String? = "DID-1",
        debtorOtherScheme: String? = "SCHEME-D",
    ) = it.kapfer.bankteller.enablebanking.TransactionResource(
        status = "BOOK",
        transactionAmount = TransactionAmount(currency = "EUR", amount = "10.00"),
        creditDebitIndicator = "DBIT",
        entryReference = entryReference,
        bookingDate = "2026-11-01",
        debtor = TransactionParty(name = "Shop"),
        remittanceInformation = listOf("Invoice 1"),
        merchantCategoryCode = merchantCategoryCode,
        referenceNumber = referenceNumber,
        referenceNumberSchema = referenceNumberSchema,
        exchangeRate = TransactionExchangeRate(exchangeRate = exchangeRate),
        note = note,
        creditorAccount = TransactionAccount(
            other = OtherAccountIdentification(creditorOtherIdentification, creditorOtherScheme),
        ),
        debtorAccount = TransactionAccount(
            other = OtherAccountIdentification(debtorOtherIdentification, debtorOtherScheme),
        ),
    )
}