package it.kapfer.bankteller.sync

import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.install
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.routing.routing
import io.ktor.server.sessions.Sessions
import io.ktor.server.sessions.cookie
import io.ktor.server.sessions.serialization.KotlinxSessionSerializer
import io.ktor.server.testing.testApplication
import it.kapfer.bankteller.database.BankTellerDatabase
import it.kapfer.bankteller.enablebanking.OtherAccountIdentification
import it.kapfer.bankteller.enablebanking.TransactionAccount
import it.kapfer.bankteller.enablebanking.TransactionAmount
import it.kapfer.bankteller.enablebanking.TransactionExchangeRate
import it.kapfer.bankteller.enablebanking.TransactionResource
import it.kapfer.bankteller.onboarding.EbSessionStore
import it.kapfer.bankteller.server.DatabaseFactory
import it.kapfer.bankteller.server.UserSession
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * Route tests for `GET /api/transactions` (transaction-sync tasks 4.1/4.2;
 * spec: transaction-overview): keyset window/cursor stability under inserts,
 * each filter, combined filters, the future-zone payload, the serving rule
 * (BOOK/PDNG stream, SCHD future zone, CNCL/HOLD/RJCT/OTHR never served),
 * masked IBAN at the boundary, and the additive-contract pass-through of
 * unknown query parameters (the future-filter extension pattern).
 */
class TransactionsRoutesTest {

    private val tempFiles = mutableListOf<Path>()

    @BeforeTest
    fun setUp() {
        val path = Files.createTempFile("bt-transactions-routes-", ".db")
        Files.delete(path) // let SQLite create it fresh
        tempFiles.add(path)
        System.setProperty("database.path", path.toString())
    }

    @AfterTest
    fun cleanup() {
        System.clearProperty("database.path")
        tempFiles.forEach { runCatching { Files.deleteIfExists(it) } }
    }

    private fun mergedAccount(iban: String, uid: String, name: String) =
        EbSessionStore.MergedAccount(iban, uid, "EUR", name)

    /** Seeds one bank with two accounts; returns (db, account ids by uid). */
    private fun seedBank(db: BankTellerDatabase): Pair<Long, Map<String, Long>> {
        val store = EbSessionStore(db)
        store.mergeSession(
            "s1", "Alpha Bank", "DE", "personal",
            listOf(mergedAccount("DE111222333444555666", "u1", "Giro"), mergedAccount("DE999888777666555444", "u2", "Spar")),
        )
        val sessionRow = db.ebSessionsQueries.selectSessionBySessionId("s1").executeAsOne()
        val accounts = db.ebSessionsQueries
            .selectAccountsBySessionIds(listOf(sessionRow.id))
            .executeAsList()
            .associateBy { it.uid ?: "" }
        return sessionRow.id to mapOf("u1" to accounts.getValue("u1").id, "u2" to accounts.getValue("u2").id)
    }

    private fun insertTx(
        db: BankTellerDatabase,
        accountId: Long,
        status: String,
        amount: String,
        bookingDate: String?,
        creditorName: String? = null,
        debtorName: String? = null,
        creditorIban: String? = null,
        debtorIban: String? = null,
        remittance: String? = null,
        entryReference: String? = null,
        indicator: String = "DBIT",
        inConsentLocalCopy: Boolean = false,
    ) {
        db.transactionsQueries.insertTransaction(
            account_id = accountId,
            status = status,
            amount = amount,
            currency = "EUR",
            credit_debit_indicator = indicator,
            entry_reference = entryReference,
            booking_date = bookingDate,
            value_date = null,
            transaction_date = null,
            creditor_name = creditorName,
            debtor_name = debtorName,
            creditor_account_iban = creditorIban,
            debtor_account_iban = debtorIban,
            remittance_information = remittance,
            balance_after_amount = null,
            balance_after_currency = null,
            bank_transaction_code = null,
            sync_log_id = null,
            created_at = 1_000L,
            updated_at = 1_000L,
        )
        if (inConsentLocalCopy) {
            // Keep the account row's session (the merge's real local-copy
            // path re-points to the new session; here the same session stays)
            // — only the in_consent flag flips, which is what the row's
            // local_copy discriminator reads.
            val sessionRowId = db.ebSessionsQueries.selectSessionBySessionId("s1").executeAsOne().id
            val account = db.ebSessionsQueries
                .selectAccountsBySessionIds(listOf(sessionRowId))
                .executeAsList()
                .first { it.id == accountId }
            db.ebSessionsQueries.updateAccountSessionKeepLocal(account.session_id, accountId)
        }
    }

    private fun txIds(body: kotlinx.serialization.json.JsonObject): List<Long> =
        body["transactions"]!!.jsonArray.map { it.jsonObject["id"]!!.jsonPrimitive.long }

    private fun runTest(
        db: BankTellerDatabase,
        uri: String,
        block: (HttpStatusCode, kotlinx.serialization.json.JsonObject, String) -> Unit,
    ) = testApplication {
        val engine = BalanceSyncEngine(db) {
            error("GET /api/transactions must never call Enable Banking")
        }
        application {
            install(ContentNegotiation) {
                json(Json { ignoreUnknownKeys = true })
            }
            install(Sessions) {
                cookie<UserSession>("bankteller-session") {
                    serializer = KotlinxSessionSerializer(Json { ignoreUnknownKeys = true })
                }
            }
            routing {
                transactionsRoutes(engine)
            }
        }
        val response = client.get(uri)
        block(response.status!!, Json.parseToJsonElement(response.bodyAsText()).jsonObject, response.bodyAsText())
    }

    // ------------------------------------------------------------------
    // Window + cursor
    // ------------------------------------------------------------------

    @Test
    fun `windows page by booking_date-id keyset and next_cursor terminates the stream`() {
        val db: BankTellerDatabase = DatabaseFactory.init()
        val (_, ids) = seedBank(db)
        // 3 dates × 2 ids each = 6 rows; PAGE_SIZE is 50, so page manually
        // by taking the route's windowed slice through the cursor of a
        // bounded seed — with fewer rows than a window the cursor is null.
        for (d in 1..3) {
            insertTx(db, ids.getValue("u1"), "BOOK", "-10.0$d", "2026-11-0$d", creditorName = "Shop $d")
            insertTx(db, ids.getValue("u1"), "BOOK", "-20.0$d", "2026-11-0$d", creditorName = "Mall $d")
        }
        runTest(db, "/api/transactions") { status, body, _ ->
            assertEquals(HttpStatusCode.OK, status)
            assertEquals(6, body["transactions"]!!.jsonArray.size)
            assertNull(body["next_cursor"]!!.jsonPrimitive.contentOrNullOrNull(), "single window: no cursor")
            assertEquals(6L, body["total_count"]!!.jsonPrimitive.long)
            // Deterministic server-side sort: booking_date DESC, id DESC.
            val dates = body["transactions"]!!.jsonArray.map {
                it.jsonObject["booking_date"]!!.jsonPrimitive.content
            }
            assertEquals(listOf("2026-11-03", "2026-11-03", "2026-11-02", "2026-11-02", "2026-11-01", "2026-11-01"), dates)
        }
    }

    @Test
    fun `keyset cursor pages over 120 rows - stable under a newer insert - final page ends the stream`() {
        val db: BankTellerDatabase = DatabaseFactory.init()
        val (_, ids) = seedBank(db)
        val accountId = ids.getValue("u1")
        // 120 distinct past-dated rows — more than two full windows (PAGE_SIZE
        // is 50), so the cursor is exercised for real (T1: the former stub
        // seeded fewer rows than a window and could never produce a cursor).
        val start = java.time.LocalDate.of(2026, 1, 1)
        val dates = (0 until 120).map { start.plusDays(it.toLong()).toString() }
        dates.forEachIndexed { i, date ->
            insertTx(db, accountId, "BOOK", "-${i + 1}.00", date)
        }
        // The route's keyset order: booking_date DESC, id DESC. Distinct
        // dates make it the pure descending date list.
        val expectedOrder = dates.sortedDescending()

        fun fetch(uri: String): kotlinx.serialization.json.JsonObject {
            var captured: kotlinx.serialization.json.JsonObject? = null
            runTest(db, uri) { _, body, _ -> captured = body }
            return captured!!
        }

        fun datesOf(body: kotlinx.serialization.json.JsonObject): List<String> =
            body["transactions"]!!.jsonArray.map {
                it.jsonObject["booking_date"]!!.jsonPrimitive.content
            }

        val first = fetch("/api/transactions")
        assertEquals(50, first["transactions"]!!.jsonArray.size)
        assertEquals(expectedOrder.take(50), datesOf(first))
        val cursor1 = first["next_cursor"]!!.jsonPrimitive.content

        // A row NEWER than every cursor position lands between the fetches:
        // it sorts above the keyset, so the following window must not shift
        // (cursor stability under inserts).
        insertTx(db, accountId, "BOOK", "-999.00", "2026-11-01")

        val second = fetch("/api/transactions?cursor=${java.net.URLEncoder.encode(cursor1, "UTF-8")}")
        assertEquals(50, second["transactions"]!!.jsonArray.size)
        assertEquals(expectedOrder.subList(50, 100), datesOf(second), "page two is unaffected by the newer insert")
        val cursor2 = second["next_cursor"]!!.jsonPrimitive.content

        val third = fetch("/api/transactions?cursor=${java.net.URLEncoder.encode(cursor2, "UTF-8")}")
        assertEquals(expectedOrder.subList(100, 120), datesOf(third), "page three holds the tail window")
        assertNull(third["next_cursor"]!!.jsonPrimitive.contentOrNullOrNull(), "the final page ends the stream")

        // No skips and no duplicates across the windows.
        val paged = datesOf(first) + datesOf(second) + datesOf(third)
        assertEquals(expectedOrder, paged)
        assertEquals(expectedOrder.size, paged.toSet().size)
    }

    // ------------------------------------------------------------------
    // Filters
    // ------------------------------------------------------------------

    @Test
    fun `promoted rows ship the promotion detail object on the wire`() {
        // Task 4.3 (review B1): the wire contract is the promotion DETAIL
        // OBJECT `{"from_status": ..., "previous_amount": ...?}` — the store
        // and client sides are pinned separately; this asserts the object's
        // actual shape in the GET /api/transactions payload (never a boolean,
        // never-present on un-promoted rows).
        val db: BankTellerDatabase = DatabaseFactory.init()
        val (_, ids) = seedBank(db)
        insertTx(db, ids.getValue("u1"), "BOOK", "-8.00", "2026-11-01", entryReference = "ref-p")
        insertTx(db, ids.getValue("u1"), "BOOK", "-7.00", "2026-11-01")
        val promotedId = db.transactionsQueries
            .selectTransactionsByAccountId(ids.getValue("u1")).executeAsList()
            .single { it.entry_reference == "ref-p" }.id
        db.transactionsQueries.setTransactionPromotion(
            promoted_from_status = "PDNG",
            promoted_previous_amount = "-9.99",
            updated_at = 1_000L,
            id = promotedId,
        )
        runTest(db, "/api/transactions") { _, body, _ ->
            val rows = body["transactions"]!!.jsonArray.map { it.jsonObject }
            val promoted = rows.single { it["id"]!!.jsonPrimitive.long == promotedId }
            val promo = promoted["promoted"]?.jsonObject
                ?: fail("promoted rows must carry the promotion detail object, not a boolean or absence")
            assertEquals("PDNG", promo["from_status"]!!.jsonPrimitive.content)
            assertEquals("-9.99", promo["previous_amount"]!!.jsonPrimitive.content)
            // Never-promoted row: NO promoted key at all.
            val plain = rows.single { it["id"]!!.jsonPrimitive.long != promotedId }
            assertNull(plain["promoted"], "never-promoted rows carry no promoted key")
        }
    }

    @Test
    fun `status filter narrows within the served classes`() {
        val db: BankTellerDatabase = DatabaseFactory.init()
        val (_, ids) = seedBank(db)
        insertTx(db, ids.getValue("u1"), "BOOK", "-1.00", "2026-11-01")
        insertTx(db, ids.getValue("u1"), "PDNG", "-2.00", "2026-11-01")
        runTest(db, "/api/transactions?status=pending") { _, body, _ ->
            val rows = body["transactions"]!!.jsonArray
            assertEquals(1, rows.size)
            assertEquals("PDNG", rows.single().jsonObject["status"]!!.jsonPrimitive.content)
            assertEquals("pending", body["filters"]!!.jsonObject["status"]!!.jsonPrimitive.content)
        }
        runTest(db, "/api/transactions?status=booked") { _, body, _ ->
            assertEquals(1, body["transactions"]!!.jsonArray.size)
        }
    }

    @Test
    fun `date range filter is inclusive on both ends`() {
        val db: BankTellerDatabase = DatabaseFactory.init()
        val (_, ids) = seedBank(db)
        insertTx(db, ids.getValue("u1"), "BOOK", "-1.00", "2026-11-01")
        insertTx(db, ids.getValue("u1"), "BOOK", "-2.00", "2026-11-02")
        insertTx(db, ids.getValue("u1"), "BOOK", "-3.00", "2026-11-03")
        runTest(db, "/api/transactions?date_from=2026-11-02&date_to=2026-11-03") { _, body, _ ->
            val dates = body["transactions"]!!.jsonArray.map {
                it.jsonObject["booking_date"]!!.jsonPrimitive.content
            }
            assertEquals(listOf("2026-11-03", "2026-11-02"), dates)
        }
    }

    @Test
    fun `search matches counterparty remittance and normalized amount`() {
        val db: BankTellerDatabase = DatabaseFactory.init()
        val (_, ids) = seedBank(db)
        insertTx(db, ids.getValue("u1"), "BOOK", "-12.50", "2026-11-01", creditorName = "Grocery Mart")
        insertTx(db, ids.getValue("u1"), "BOOK", "-5.00", "2026-11-02", remittance = """["Rent November"]""")
        insertTx(db, ids.getValue("u1"), "BOOK", "-7.00", "2026-11-03")
        runTest(db, "/api/transactions?search=grocery") { _, body, _ ->
            assertEquals(1, body["transactions"]!!.jsonArray.size)
            assertEquals("Grocery Mart", body["transactions"]!!.jsonArray.single().jsonObject["counterparty_name"]!!.jsonPrimitive.content)
        }
        runTest(db, "/api/transactions?search=rent") { _, body, _ ->
            assertEquals(1, body["transactions"]!!.jsonArray.size)
        }
        runTest(db, "/api/transactions?search=12.50") { _, body, _ ->
            assertEquals(1, body["transactions"]!!.jsonArray.size)
        }
    }

    @Test
    fun `comma-decimal amount search matches the amount - remittance text stays literal`() {
        val db: BankTellerDatabase = DatabaseFactory.init()
        val (_, ids) = seedBank(db)
        insertTx(db, ids.getValue("u1"), "BOOK", "-12.50", "2026-11-02", creditorName = "Coffee")
        insertTx(
            db, ids.getValue("u1"), "BOOK", "-99.00", "2026-11-01",
            remittance = """["Paid 12,50 at the till"]""",
        )
        // A de-DE user's "12,50" must match the 12.50 amount (comma -> dot is
        // applied to the AMOUNT compare only). The remittance that literally
        // contains "12,50" still matches as text — both rows return.
        runTest(db, "/api/transactions?search=12,50") { _, body, _ ->
            val amounts = body["transactions"]!!.jsonArray.map {
                it.jsonObject["amount"]!!.jsonPrimitive.content
            }.sorted()
            assertEquals(listOf("-12.50", "-99.00"), amounts)
            assertEquals(2L, body["total_count"]!!.jsonPrimitive.long)
        }
        // The literal text search is untouched: only the remittance row matches.
        runTest(db, "/api/transactions?search=Paid%2012,50") { _, body, _ ->
            val rows = body["transactions"]!!.jsonArray
            assertEquals(1, rows.size)
            assertEquals("-99.00", rows.single().jsonObject["amount"]!!.jsonPrimitive.content)
        }
    }

    @Test
    fun `combined filters AND together`() {
        val db: BankTellerDatabase = DatabaseFactory.init()
        val (_, ids) = seedBank(db)
        insertTx(db, ids.getValue("u1"), "BOOK", "-1.00", "2026-11-01", creditorName = "Alpha Shop")
        insertTx(db, ids.getValue("u1"), "PDNG", "-2.00", "2026-11-02", creditorName = "Alpha Cafe")
        insertTx(db, ids.getValue("u2"), "BOOK", "-3.00", "2026-11-02", creditorName = "Beta Shop")
        runTest(db, "/api/transactions?status=booked&date_from=2026-11-02&search=alpha") { _, body, _ ->
            // Alpha Cafe is PDNG (excluded by status), Beta Shop fails the
            // search — the AND leaves nothing… wait: Alpha Shop is 11-01
            // (excluded by date_from). Empty result.
            assertEquals(0, body["transactions"]!!.jsonArray.size)
            assertEquals(0L, body["total_count"]!!.jsonPrimitive.long)
        }
        runTest(db, "/api/transactions?status=pending&search=alpha") { _, body, _ ->
            assertEquals(1, body["transactions"]!!.jsonArray.size)
        }
    }

    // ------------------------------------------------------------------
    // Serving rule + future zone
    // ------------------------------------------------------------------

    @Test
    fun `serving rule - BOOK and PDNG stream, SCHD future zone, others never served`() {
        val db: BankTellerDatabase = DatabaseFactory.init()
        val (_, ids) = seedBank(db)
        insertTx(db, ids.getValue("u1"), "BOOK", "-1.00", "2026-11-01")
        insertTx(db, ids.getValue("u1"), "PDNG", "-2.00", "2026-11-01")
        insertTx(db, ids.getValue("u1"), "SCHD", "-3.00", "2099-01-01")
        insertTx(db, ids.getValue("u1"), "SCHD", "-4.00", null) // undated future
        insertTx(db, ids.getValue("u1"), "CNCL", "-5.00", "2026-11-01")
        insertTx(db, ids.getValue("u1"), "HOLD", "-6.00", "2026-11-01")
        insertTx(db, ids.getValue("u1"), "RJCT", "-7.00", "2026-11-01")
        insertTx(db, ids.getValue("u1"), "OTHR", "-8.00", "2026-11-01")
        runTest(db, "/api/transactions") { _, body, _ ->
            val statuses = body["transactions"]!!.jsonArray.map {
                it.jsonObject["status"]!!.jsonPrimitive.content
            }.sorted()
            assertEquals(listOf("BOOK", "PDNG"), statuses, "stream serves BOOK/PDNG only")
            // Future zone: the dated SCHD (2099) + the undated one.
            val future = body["future_zone"]!!.jsonObject
            assertEquals(1, future["dated"]!!.jsonArray.size)
            assertEquals(1, future["undated"]!!.jsonArray.size)
            assertEquals("SCHD", future["dated"]!!.jsonArray.single().jsonObject["status"]!!.jsonPrimitive.content)
        }
    }

    // ------------------------------------------------------------------
    // Boundary masking + local copy + promotion marker
    // ------------------------------------------------------------------

    @Test
    fun `counterparty IBAN ships unmasked and the local copy flag rides the row`() {
        val db: BankTellerDatabase = DatabaseFactory.init()
        val (_, ids) = seedBank(db)
        insertTx(
            db, ids.getValue("u1"), "BOOK", "-1.00", "2026-11-01",
            creditorIban = "DE111222333444555666", inConsentLocalCopy = false,
        )
        insertTx(
            db, ids.getValue("u2"), "BOOK", "-2.00", "2026-11-01",
            creditorIban = "DE111222333444555666", inConsentLocalCopy = true,
        )
        runTest(db, "/api/transactions") { _, body, _ ->
            val rows = body["transactions"]!!.jsonArray.map { it.jsonObject }
            val live = rows.first { !it["is_local_copy"]!!.jsonPrimitive.content.toBoolean() }
            val local = rows.first { it["is_local_copy"]!!.jsonPrimitive.content.toBoolean() }
            // Unmasked IBAN: this single-user self-hosted panel ships the
            // operator's own counterparty data in full.
            assertEquals("DE111222333444555666", local["counterparty_iban"]!!.jsonPrimitive.content)
            assertEquals("DE111222333444555666", live["counterparty_iban"]!!.jsonPrimitive.content)
        }
    }

    @Test
    fun `counterparty resolves direction-aware - debit uses creditor, credit uses debtor`() {
        val db: BankTellerDatabase = DatabaseFactory.init()
        val (_, ids) = seedBank(db)
        val accountId = ids.getValue("u1")
        // Canonical PSD2 shape: on a DEBIT (DBIT) the creditor is the payee —
        // the counterparty; on a CREDIT (CRDT) the debtor is the payer.
        insertTx(
            db, accountId, "BOOK", "-10.00", "2026-11-02",
            creditorName = "Payee GmbH", creditorIban = "DE00000000000000000001",
            debtorName = "Account Holder", debtorIban = "DE00000000000000000002",
            indicator = "DBIT",
        )
        insertTx(
            db, accountId, "BOOK", "20.00", "2026-11-01",
            creditorName = "Account Holder", creditorIban = "DE00000000000000000002",
            debtorName = "Payer AG", debtorIban = "DE00000000000000000003",
            indicator = "CRDT",
        )
        // Single-sided rows keep their sole populated side (unchanged).
        insertTx(db, accountId, "BOOK", "-30.00", "2026-10-31", creditorName = "Only Creditor", indicator = "DBIT")
        insertTx(db, accountId, "BOOK", "40.00", "2026-10-30", debtorName = "Only Debtor", indicator = "CRDT")
        runTest(db, "/api/transactions") { _, body, _ ->
            val byAmount = body["transactions"]!!.jsonArray.associateBy {
                it.jsonObject["amount"]!!.jsonPrimitive.content
            }.mapValues { it.value.jsonObject }

            val debit = byAmount.getValue("-10.00")
            assertEquals("Payee GmbH", debit["counterparty_name"]!!.jsonPrimitive.content, "a debit's counterparty is the creditor")
            assertEquals("DE00000000000000000001", debit["counterparty_iban"]!!.jsonPrimitive.content)

            val credit = byAmount.getValue("20.00")
            assertEquals("Payer AG", credit["counterparty_name"]!!.jsonPrimitive.content, "a credit's counterparty is the debtor")
            assertEquals("DE00000000000000000003", credit["counterparty_iban"]!!.jsonPrimitive.content)

            assertEquals(
                "Only Creditor",
                byAmount.getValue("-30.00")["counterparty_name"]!!.jsonPrimitive.content,
                "single-sided debit unchanged",
            )
            assertEquals(
                "Only Debtor",
                byAmount.getValue("40.00")["counterparty_name"]!!.jsonPrimitive.content,
                "single-sided credit unchanged",
            )
        }
    }

    // ------------------------------------------------------------------
    // Account filter + future-zone payload (9.2/9.4 manual-verification
    // findings: the account filter must actually narrow; the zone request
    // must return the zone, not the primary stream)
    // ------------------------------------------------------------------

    @Test
    fun `account filter narrows the stream via repeated account_id params`() {
        val db: BankTellerDatabase = DatabaseFactory.init()
        val (_, ids) = seedBank(db)
        insertTx(db, ids.getValue("u1"), "BOOK", "-1.00", "2026-11-01", creditorName = "From U1")
        insertTx(db, ids.getValue("u1"), "BOOK", "-2.00", "2026-11-01", creditorName = "From U1 too")
        insertTx(db, ids.getValue("u2"), "BOOK", "-3.00", "2026-11-01", creditorName = "From U2")
        runTest(db, "/api/transactions?account_id=${ids.getValue("u1")}") { _, body, _ ->
            assertEquals(2L, body["total_count"]!!.jsonPrimitive.long, "the filter must narrow the count")
            val names = body["transactions"]!!.jsonArray.map {
                it.jsonObject["counterparty_name"]!!.jsonPrimitive.content
            }
            assertTrue(names.all { it.startsWith("From U1") }, "only the selected account's rows return")
        }
        runTest(db, "/api/transactions?accounts=${ids.getValue("u2")}") { _, body, _ ->
            assertEquals(1L, body["total_count"]!!.jsonPrimitive.long, "the comma form filters identically")
        }
    }

    @Test
    fun `explicitly empty account selection selects nothing - absent parameter selects all`() {
        val db: BankTellerDatabase = DatabaseFactory.init()
        val (_, ids) = seedBank(db)
        insertTx(db, ids.getValue("u1"), "BOOK", "-1.00", "2026-11-01", creditorName = "From U1")
        insertTx(db, ids.getValue("u2"), "BOOK", "-2.00", "2026-11-01", creditorName = "From U2")
        // The explicit empty selection (task 9.13, user ruling): the
        // parameter is PRESENT but carries no valid ids — a valid filter
        // matching no rows, never a silent fallback to all. Both wire forms.
        runTest(db, "/api/transactions?account_id=") { status, body, _ ->
            assertEquals(HttpStatusCode.OK, status)
            assertEquals(0, body["transactions"]!!.jsonArray.size, "empty selection returns no rows")
            assertEquals(0L, body["total_count"]!!.jsonPrimitive.long)
            assertNull(body["next_cursor"]?.jsonPrimitive?.contentOrNull, "no cursor at the end of an empty stream")
            assertEquals("", body["filters"]!!.jsonObject["accounts"]!!.jsonPrimitive.content, "the envelope echoes the empty selection")
        }
        runTest(db, "/api/transactions?accounts=") { _, body, _ ->
            assertEquals(0L, body["total_count"]!!.jsonPrimitive.long, "the comma form behaves identically")
        }
        runTest(db, "/api/transactions?account_id=abc") { _, body, _ ->
            assertEquals(0, body["transactions"]!!.jsonArray.size, "no valid ids = the empty selection")
        }
        // The zone request honors the empty selection too.
        runTest(db, "/api/transactions?zone=upcoming&account_id=") { _, body, _ ->
            assertEquals(0, body["transactions"]!!.jsonArray.size)
            assertEquals(0L, body["total_count"]!!.jsonPrimitive.long)
        }
        // Absent parameter = all accounts (the contract's other half).
        runTest(db, "/api/transactions") { _, body, _ ->
            assertEquals(2L, body["total_count"]!!.jsonPrimitive.long, "absent parameter selects all")
        }
    }

    @Test
    fun `zero-account database returns the ordinary empty envelope without an IN query`() {
        // No seedBank call: the database has zero live accounts, so the
        // resolved account filter is empty. The route must answer the
        // ordinary empty envelope instead of executing `IN ()` (B6).
        val db: BankTellerDatabase = DatabaseFactory.init()
        runTest(db, "/api/transactions") { status, body, _ ->
            assertEquals(HttpStatusCode.OK, status)
            assertEquals(0, body["transactions"]!!.jsonArray.size)
            assertEquals(0L, body["total_count"]!!.jsonPrimitive.long)
            assertNull(body["next_cursor"]!!.jsonPrimitive.contentOrNullOrNull())
            assertEquals(0, body["future_zone"]!!.jsonObject["dated"]!!.jsonArray.size)
            assertEquals(0, body["future_zone"]!!.jsonObject["undated"]!!.jsonArray.size)
        }
        // The zone request is empty on the same database.
        runTest(db, "/api/transactions?zone=upcoming") { _, body, _ ->
            assertEquals(0, body["transactions"]!!.jsonArray.size)
            assertEquals(0L, body["total_count"]!!.jsonPrimitive.long)
        }
    }

    @Test
    fun `zone=upcoming returns the future zone - dated order plus complete undated set`() {
        val db: BankTellerDatabase = DatabaseFactory.init()
        val (_, ids) = seedBank(db)
        insertTx(db, ids.getValue("u1"), "BOOK", "-1.00", "2026-11-01")
        insertTx(db, ids.getValue("u1"), "SCHD", "-2.00", "2099-01-03", creditorName = "Later")
        insertTx(db, ids.getValue("u1"), "SCHD", "-3.00", "2099-01-01", creditorName = "Sooner")
        insertTx(db, ids.getValue("u1"), "SCHD", "-4.00", null) // undated zone row
        runTest(db, "/api/transactions?zone=upcoming") { _, body, _ ->
            // The zone payload IS the zone — never the primary stream.
            val rows = body["transactions"]!!.jsonArray.map { it.jsonObject }
            assertEquals(3, rows.size, "the zone carries only future-zone rows")
            assertEquals("SCHD", rows[0]["status"]!!.jsonPrimitive.content, "dated zone rows come first, in dated order")
            assertEquals("Sooner", rows[0]["counterparty_name"]!!.jsonPrimitive.content)
            assertNull(body["next_cursor"]!!.jsonPrimitive.contentOrNullOrNull(), "the zone is never windowed")
            // The embedded future_zone object carries the same split.
            val zone = body["future_zone"]!!.jsonObject
            assertEquals(2, zone["dated"]!!.jsonArray.size)
            assertEquals(1, zone["undated"]!!.jsonArray.size)
        }
        // A booked-only filter empties the zone by definition — and still
        // echoes the applied filters (N4: the short-circuit used to answer
        // `filters: {}` while every other envelope echoes).
        runTest(db, "/api/transactions?zone=upcoming&status=booked") { _, body, _ ->
            assertEquals(0, body["transactions"]!!.jsonArray.size)
            assertEquals(0L, body["total_count"]!!.jsonPrimitive.long)
            assertNull(body["next_cursor"]!!.jsonPrimitive.contentOrNullOrNull())
            assertEquals("booked", body["filters"]!!.jsonObject["status"]!!.jsonPrimitive.content)
        }
        // The same short-circuit echoes the other applied filters too.
        runTest(
            db,
            "/api/transactions?zone=upcoming&status=booked&date_from=2026-11-01&search=rent",
        ) { _, body, _ ->
            val filters = body["filters"]!!.jsonObject
            assertEquals("booked", filters["status"]!!.jsonPrimitive.content)
            assertEquals("2026-11-01", filters["date_from"]!!.jsonPrimitive.content)
            assertEquals("rent", filters["search"]!!.jsonPrimitive.content)
        }
    }

    // ------------------------------------------------------------------
    // Fourth-round user rulings (tasks 9.17/9.18): undated rows never
    // ride under a date filter; a pending filter keeps the zone's
    // COMPLETE set (the UI badges every zone row Pending).
    // ------------------------------------------------------------------

    @Test
    fun `undated zone rows never ride under a date filter`() {
        val db: BankTellerDatabase = DatabaseFactory.init()
        val (_, ids) = seedBank(db)
        insertTx(db, ids.getValue("u1"), "BOOK", "-1.00", "2026-11-01")
        insertTx(db, ids.getValue("u1"), "SCHD", "-2.00", "2099-01-01")
        insertTx(db, ids.getValue("u1"), "SCHD", "-3.00", null) // undated zone row
        // zone=upcoming with a date bound: the undated set is excluded
        // (an undated entry has no date at all — it qualifies for no range),
        // and the dated set stays bounded by the range.
        runTest(db, "/api/transactions?zone=upcoming&date_from=2026-11-01") { _, body, _ ->
            val zone = body["future_zone"]!!.jsonObject
            assertEquals(0, zone["undated"]!!.jsonArray.size, "an undated row qualifies for no date range")
            assertEquals(1, zone["dated"]!!.jsonArray.size, "the dated zone row is in range and rides")
        }
        runTest(db, "/api/transactions?zone=upcoming&date_to=2026-11-05") { _, body, _ ->
            val zone = body["future_zone"]!!.jsonObject
            assertEquals(0, zone["undated"]!!.jsonArray.size, "date_to alone also excludes the undated set")
            assertEquals(0, zone["dated"]!!.jsonArray.size, "the dated zone row is bounded by date_to")
        }
        // The primary stream's embedded zone obeys the same rule — the
        // header count and the rendered rows tell the same story.
        runTest(db, "/api/transactions?date_to=2026-11-05") { _, body, _ ->
            val zone = body["future_zone"]!!.jsonObject
            assertEquals(0, zone["undated"]!!.jsonArray.size)
            assertEquals(0, zone["dated"]!!.jsonArray.size)
        }
        // No date filter: the complete undated set rides as before.
        runTest(db, "/api/transactions?zone=upcoming") { _, body, _ ->
            assertEquals(1, body["future_zone"]!!.jsonObject["undated"]!!.jsonArray.size)
        }
    }

    @Test
    fun `pending filter keeps the zone complete - SCHD rows included`() {
        val db: BankTellerDatabase = DatabaseFactory.init()
        val (_, ids) = seedBank(db)
        insertTx(db, ids.getValue("u1"), "BOOK", "-1.00", "2026-11-01")
        insertTx(db, ids.getValue("u1"), "PDNG", "-2.00", "2026-11-01")
        insertTx(db, ids.getValue("u1"), "SCHD", "-3.00", "2099-01-01")
        insertTx(db, ids.getValue("u1"), "SCHD", "-4.00", null)
        // The UI renders every zone row (PDNG and SCHD alike) with its
        // Pending pill, so the pending filter selects the zone's COMPLETE
        // set — never a PDNG-only narrowing that hides rows the screen
        // badges as Pending.
        runTest(db, "/api/transactions?zone=upcoming&status=pending") { _, body, _ ->
            val rows = body["transactions"]!!.jsonArray.map { it.jsonObject }
            assertEquals(2, rows.size, "both SCHD zone rows ride the pending filter")
            assertTrue(rows.all { it["status"]!!.jsonPrimitive.content == "SCHD" })
        }
        // The primary stream keeps its PDNG-only narrowing, and its
        // embedded zone carries the complete set alongside.
        runTest(db, "/api/transactions?status=pending") { _, body, _ ->
            assertEquals(1, body["transactions"]!!.jsonArray.size, "the stream narrows to the past-dated PDNG row")
            assertEquals(1L, body["total_count"]!!.jsonPrimitive.long)
            val zone = body["future_zone"]!!.jsonObject
            assertEquals(1, zone["dated"]!!.jsonArray.size)
            assertEquals(1, zone["undated"]!!.jsonArray.size)
        }
        // Booked empties the zone by definition (unchanged short-circuit).
        runTest(db, "/api/transactions?status=booked") { _, body, _ ->
            val zone = body["future_zone"]!!.jsonObject
            assertEquals(0, zone["dated"]!!.jsonArray.size)
            assertEquals(0, zone["undated"]!!.jsonArray.size)
        }
    }

    // ------------------------------------------------------------------
    // Additive-contract pass-through (task 4.2)
    // ------------------------------------------------------------------

    @Test
    fun `unknown query parameters pass through ignored - the additive-contract extension pattern`() {
        val db: BankTellerDatabase = DatabaseFactory.init()
        val (_, ids) = seedBank(db)
        insertTx(db, ids.getValue("u1"), "BOOK", "-1.00", "2026-11-01")
        // A future filter (`tag`) rides the request without breaking the
        // call — the route ignores what it does not know (task 4.2).
        runTest(db, "/api/transactions?tag=food&automation=rule-7&status=booked") { status, body, _ ->
            assertEquals(HttpStatusCode.OK, status, "unknown params must not break the route")
            assertEquals(1, body["transactions"]!!.jsonArray.size)
            assertEquals("booked", body["filters"]!!.jsonObject["status"]!!.jsonPrimitive.content)
        }
    }

    // ------------------------------------------------------------------
    // Technical-fields exclusion (task 2.7 / design D9)
    // ------------------------------------------------------------------

    @Test
    fun `capture fields never appear as keys in the API row payload`() {
        val db: BankTellerDatabase = DatabaseFactory.init()
        val (_, ids) = seedBank(db)
        // Store a real row carrying all nine capture fields through the
        // production mapping (not a hand-written SQL fixture).
        TransactionStore(db).applyFetchedTransactions(
            accountId = ids.getValue("u1"),
            syncLogId = null,
            resources = listOf(
                TransactionResource(
                    status = "BOOK",
                    transactionAmount = TransactionAmount(currency = "EUR", amount = "12.34"),
                    creditDebitIndicator = "DBIT",
                    entryReference = "cap-ref",
                    bookingDate = "2026-11-01",
                    merchantCategoryCode = "5411",
                    referenceNumber = "RF18539007547034",
                    referenceNumberSchema = "INTL",
                    exchangeRate = TransactionExchangeRate(exchangeRate = "0.8555"),
                    note = "captured note",
                    creditorAccount = TransactionAccount(
                        other = OtherAccountIdentification("CID-1", "SCHEME-C"),
                    ),
                    debtorAccount = TransactionAccount(
                        other = OtherAccountIdentification("DID-1", "SCHEME-D"),
                    ),
                ),
            ),
            nowMillis = 1_000L,
        )
        val captureKeys = setOf(
            "merchant_category_code",
            "reference_number",
            "reference_number_schema",
            "exchange_rate",
            "note",
            "creditor_other_identification",
            "creditor_other_scheme",
            "debtor_other_identification",
            "debtor_other_scheme",
        )
        runTest(db, "/api/transactions") { status, body, _ ->
            assertEquals(HttpStatusCode.OK, status)
            assertEquals(1, body["transactions"]!!.jsonArray.size, "the stored row is served")
            val leaked = collectJsonKeys(body) intersect captureKeys
            assertTrue(
                leaked.isEmpty(),
                "capture/technical fields must not appear as JSON keys in the API payload: $leaked",
            )
        }
    }

    /** Every object key in the tree (recursive) — keys, not values. */
    private fun collectJsonKeys(element: kotlinx.serialization.json.JsonElement): Set<String> =
        when (element) {
            is kotlinx.serialization.json.JsonObject ->
                element.flatMap { (key, value) -> listOf(key) + collectJsonKeys(value) }.toSet()
            is kotlinx.serialization.json.JsonArray ->
                element.flatMap { collectJsonKeys(it) }.toSet()
            else -> emptySet()
        }

    /** Null-or-content helper for the JsonPrimitive cursor slot. */
    private fun kotlinx.serialization.json.JsonElement?.contentOrNullOrNull(): String? =
        (this as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNullValue()

    private fun kotlinx.serialization.json.JsonPrimitive.contentOrNullValue(): String? =
        if (this is kotlinx.serialization.json.JsonNull) null else content
}
