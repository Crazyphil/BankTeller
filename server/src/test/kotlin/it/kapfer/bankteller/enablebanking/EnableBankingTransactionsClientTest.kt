package it.kapfer.bankteller.enablebanking

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Unit tests for the transaction-fetch additions to [EnableBankingClient]
 * (spec: enable-banking-client, tasks 1.1 / 1.2):
 *   - `getTransactions` — `GET /accounts/{uid}/transactions`, query-parameter
 *     serialization (`date_to` never without `date_from`), PSU-header
 *     policy (two-header set, extended EB headers never sent), tolerant
 *     parsing of the full transaction payload, transactions-specific error
 *     codes through the sealed result, and continuation-key pagination
 *     (including an empty page with a non-null key).
 *   - the record-everything capture fields (design D9, task 1.3) —
 *     `merchant_category_code`, `reference_number`/`reference_number_schema`,
 *     `exchange_rate` (the EB wire object), `note`, and the per-side
 *     creditor/debtor `other` account identification with its scheme name:
 *     each parses with the right value when present, stays null when absent.
 *
 * Same harness as [EnableBankingBalancesClientTest]: MockEngine injection via
 * the `engine` constructor param, real RS256 JWT plugin with a throwaway RSA
 * key.
 */
class EnableBankingTransactionsClientTest {

    companion object {
        private val realKey: java.security.PrivateKey =
            java.security.KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair().private

        private val credentialProvider = object : EnableBankingCredentialProvider {
            override fun credentials(): CredentialResult =
                CredentialResult.Configured(applicationId = "app-123", privateKey = realKey)
        }

        /** The two headers the PSU context owns + the deferred extended EB set. */
        private val psuHeaderNames = listOf(
            "Psu-Ip-Address",
            "Psu-User-Agent",
            "Psu-Referer",
            "Psu-Accept",
            "Psu-Accept-Charset",
            "Psu-Accept-Encoding",
            "Psu-Accept-Language",
            "Psu-Geo-Location",
        )
    }

    private fun jsonHeaders() =
        headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())

    // -----------------------------------------------------------------------
    // Request shape: path, query parameters, PSU headers
    // -----------------------------------------------------------------------

    @Test
    fun `getTransactions hits the transactions endpoint with all query params and the two PSU headers`() = runBlocking {
        var calls = 0
        val engine = MockEngine { request ->
            calls++
            assertEquals("/accounts/uid-1/transactions", request.url.encodedPath, "Unexpected path: ${request.url}")
            assertEquals("api.enablebanking.com", request.url.host)
            val auth = request.headers["Authorization"]
            assertNotNull(auth, "getTransactions must send an Authorization header")
            assertTrue(auth.startsWith("Bearer "), "Authorization must be a Bearer token, got: $auth")

            assertEquals("2026-09-01", request.url.parameters["date_from"])
            assertEquals("2026-10-01", request.url.parameters["date_to"])
            assertEquals("BOOK", request.url.parameters["transaction_status"])
            assertEquals("default", request.url.parameters["strategy"])
            assertNull(request.url.parameters["continuation_key"], "First page must not carry a continuation key")

            // Two-header PSU set, all-or-none.
            assertEquals("203.0.113.7", request.headers["Psu-Ip-Address"])
            assertEquals("Mozilla/5.0 Test", request.headers["Psu-User-Agent"])
            // Extended EB header set is deliberately deferred.
            listOf("Psu-Referer", "Psu-Accept", "Psu-Accept-Charset", "Psu-Accept-Encoding", "Psu-Accept-Language", "Psu-Geo-Location")
                .forEach { assertNull(request.headers[it], "$it must not be sent in this change") }

            respond(
                content = """{"transactions":[]}""",
                status = HttpStatusCode.OK,
                headers = jsonHeaders(),
            )
        }
        val client = EnableBankingClient(credentialProvider, engine)
        val result = client.getTransactions(
            accountUid = "uid-1",
            dateFrom = "2026-09-01",
            dateTo = "2026-10-01",
            transactionStatus = "BOOK",
            strategy = "default",
            psuHeaders = PsuHeaders(ipAddress = "203.0.113.7", userAgent = "Mozilla/5.0 Test"),
        )
        assertTrue(result is TransactionsResult.Ok, "Expected Ok but got: $result")
        assertEquals(1, calls, "A null continuation key must stop after the first page")
        client.close()
    }

    @Test
    fun `getTransactions drops date_to when date_from is absent`() = runBlocking {
        val engine = MockEngine { request ->
            assertNull(request.url.parameters["date_from"], "date_from was not supplied")
            assertNull(
                request.url.parameters["date_to"],
                "date_to must never be sent without date_from (API rejects DATE_TO_WITHOUT_DATE_FROM)",
            )
            respond(content = """{"transactions":[]}""", status = HttpStatusCode.OK, headers = jsonHeaders())
        }
        val client = EnableBankingClient(credentialProvider, engine)
        val result = client.getTransactions(accountUid = "uid-1", dateTo = "2026-10-01")
        assertTrue(result is TransactionsResult.Ok, "Expected Ok but got: $result")
        client.close()
    }

    @Test
    fun `getTransactions sends date_from without date_to when only date_from is supplied`() = runBlocking {
        val engine = MockEngine { request ->
            assertEquals("2026-09-01", request.url.parameters["date_from"])
            assertNull(request.url.parameters["date_to"], "date_to was not supplied")
            respond(content = """{"transactions":[]}""", status = HttpStatusCode.OK, headers = jsonHeaders())
        }
        val client = EnableBankingClient(credentialProvider, engine)
        val result = client.getTransactions(accountUid = "uid-1", dateFrom = "2026-09-01")
        assertTrue(result is TransactionsResult.Ok, "Expected Ok but got: $result")
        client.close()
    }

    @Test
    fun `getTransactions omits every PSU header when no PSU context exists`() = runBlocking {
        val engine = MockEngine { request ->
            psuHeaderNames.forEach { assertNull(request.headers[it], "Background fetch must not send $it") }
            respond(content = """{"transactions":[]}""", status = HttpStatusCode.OK, headers = jsonHeaders())
        }
        val client = EnableBankingClient(credentialProvider, engine)
        val result = client.getTransactions(accountUid = "uid-1", psuHeaders = null)
        assertTrue(result is TransactionsResult.Ok, "Expected Ok but got: $result")
        client.close()
    }

    @Test
    fun `getTransactions omits a null member of a partial PSU header set`() = runBlocking {
        val engine = MockEngine { request ->
            assertEquals("203.0.113.7", request.headers["Psu-Ip-Address"])
            assertNull(request.headers["Psu-User-Agent"], "Null userAgent must be omitted")
            respond(content = """{"transactions":[]}""", status = HttpStatusCode.OK, headers = jsonHeaders())
        }
        val client = EnableBankingClient(credentialProvider, engine)
        client.getTransactions(accountUid = "uid-1", psuHeaders = PsuHeaders(ipAddress = "203.0.113.7"))
        client.close()
    }

    // -----------------------------------------------------------------------
    // Tolerant parsing
    // -----------------------------------------------------------------------

    @Test
    fun `getTransactions parses a full transaction payload preserving sign, indicator and remittance order`() = runBlocking {
        val engine = MockEngine {
            respond(
                content = """
                    {
                        "transactions": [
                            {
                                "entry_reference": "5561990681",
                                "transaction_amount": {"currency": "EUR", "amount": "-42.50"},
                                "credit_debit_indicator": "DBIT",
                                "status": "BOOK",
                                "booking_date": "2026-10-02",
                                "value_date": "2026-10-01",
                                "transaction_date": "2026-10-01",
                                "creditor": {"name": "ACME GmbH", "postal_address": {"country": "DE"}},
                                "debtor": {"name": "Max Mustermann"},
                                "creditor_account": {"iban": "DE89370400440532013000", "other": {"identification": "x", "scheme_name": "BBAN"}},
                                "debtor_account": {"iban": "DE44500105175407324931"},
                                "remittance_information": ["Invoice 123", "Thank you"],
                                "balance_after_transaction": {"currency": "EUR", "amount": "1000.00"},
                                "bank_transaction_code": {"description": "Card payment", "code": "12", "sub_code": "32"},
                                "merchant_category_code": "5411",
                                "transaction_id": "unstable-id",
                                "some_unknown_field": {"nested": true}
                            },
                            {
                                "transaction_amount": {"currency": "EUR", "amount": "2500.00"},
                                "credit_debit_indicator": "CRDT",
                                "status": "PDNG",
                                "bank_transaction_code": {"code": "SALA"}
                            }
                        ]
                    }
                """.trimIndent(),
                status = HttpStatusCode.OK,
                headers = jsonHeaders(),
            )
        }
        val client = EnableBankingClient(credentialProvider, engine)
        val result = client.getTransactions("uid-1")
        assertTrue(result is TransactionsResult.Ok, "Expected Ok but got: $result")
        assertEquals(2, result.transactions.size, "Wire order must be preserved (no sorting)")

        val first = result.transactions[0]
        assertEquals("BOOK", first.status)
        assertEquals("EUR", first.transactionAmount?.currency)
        assertEquals("-42.50", first.transactionAmount?.amount, "The signed amount string must be preserved verbatim")
        assertEquals("DBIT", first.creditDebitIndicator, "The indicator must be preserved verbatim")
        assertEquals("5561990681", first.entryReference)
        assertEquals("2026-10-02", first.bookingDate)
        assertEquals("2026-10-01", first.valueDate)
        assertEquals("2026-10-01", first.transactionDate)
        assertEquals("ACME GmbH", first.creditor?.name)
        assertEquals("Max Mustermann", first.debtor?.name)
        assertEquals("DE89370400440532013000", first.creditorAccount?.iban)
        assertEquals("DE44500105175407324931", first.debtorAccount?.iban)
        assertEquals(listOf("Invoice 123", "Thank you"), first.remittanceInformation, "Order must be preserved")
        assertEquals("EUR", first.balanceAfterTransaction?.currency)
        assertEquals("1000.00", first.balanceAfterTransaction?.amount)
        assertEquals("Card payment", first.bankTransactionCode?.description)
        assertEquals("12", first.bankTransactionCode?.code)
        assertEquals("32", first.bankTransactionCode?.subCode)
        // Capture fields present in this payload land on the result type.
        assertEquals("5411", first.merchantCategoryCode)
        assertEquals("x", first.creditorAccount?.other?.identification)
        assertEquals("BBAN", first.creditorAccount?.other?.schemeName)
        assertNull(first.debtorAccount?.other, "No other identification in this payload")

        // Minimal entry: absent optionals are null/empty, no crash.
        val second = result.transactions[1]
        assertEquals("PDNG", second.status)
        assertEquals("CRDT", second.creditDebitIndicator)
        assertEquals("2500.00", second.transactionAmount?.amount)
        assertNull(second.entryReference)
        assertNull(second.bookingDate)
        assertNull(second.valueDate)
        assertNull(second.transactionDate)
        assertNull(second.creditor)
        assertNull(second.debtor)
        assertNull(second.creditorAccount)
        assertNull(second.debtorAccount)
        assertEquals(emptyList(), second.remittanceInformation)
        assertNull(second.balanceAfterTransaction)
        // Minimal manifest entry; its bank_transaction_code carries only a code.
        assertEquals("SALA", second.bankTransactionCode?.code)
        assertNull(second.bankTransactionCode?.description)
        assertNull(second.bankTransactionCode?.subCode)
        client.close()
    }

    // -----------------------------------------------------------------------
    // Record-everything capture fields (task 1.3, design D9)
    // -----------------------------------------------------------------------

    @Test
    fun `getTransactions parses every record-everything capture field`() = runBlocking {
        val engine = MockEngine {
            respond(
                content = """
                    {
                        "transactions": [
                            {
                                "entry_reference": "cap-1",
                                "transaction_amount": {"currency": "EUR", "amount": "-12.99"},
                                "credit_debit_indicator": "DBIT",
                                "status": "BOOK",
                                "booking_date": "2026-10-03",
                                "creditor": {"name": "Cafe Central"},
                                "debtor": {"name": "Max Mustermann"},
                                "creditor_account": {
                                    "iban": "AT611904300234573201",
                                    "other": {"identification": "12345678", "scheme_name": "BBAN"}
                                },
                                "debtor_account": {
                                    "iban": "DE44500105175407324931",
                                    "other": {"identification": "999999", "scheme_name": "CPAN"}
                                },
                                "merchant_category_code": "5814",
                                "reference_number": "RF07850352502356628678117",
                                "reference_number_schema": "INTL",
                                "note": "Lunch with the team",
                                "exchange_rate": {
                                    "unit_currency": "GBP",
                                    "exchange_rate": "0.8555",
                                    "rate_type": "AGRD",
                                    "contract_identification": "FX-2026-10",
                                    "instructed_amount": {"currency": "GBP", "amount": "11.12"}
                                }
                            }
                        ]
                    }
                """.trimIndent(),
                status = HttpStatusCode.OK,
                headers = jsonHeaders(),
            )
        }
        val client = EnableBankingClient(credentialProvider, engine)
        val result = client.getTransactions("uid-1")
        assertTrue(result is TransactionsResult.Ok, "Expected Ok but got: $result")
        val transaction = result.transactions.single()

        assertEquals("5814", transaction.merchantCategoryCode)
        assertEquals("RF07850352502356628678117", transaction.referenceNumber)
        assertEquals("INTL", transaction.referenceNumberSchema)
        assertEquals("Lunch with the team", transaction.note)

        // Both sides carry their own other-identification + scheme name.
        assertEquals("12345678", transaction.creditorAccount?.other?.identification)
        assertEquals("BBAN", transaction.creditorAccount?.other?.schemeName)
        assertEquals("999999", transaction.debtorAccount?.other?.identification)
        assertEquals("CPAN", transaction.debtorAccount?.other?.schemeName)

        // exchange_rate is the EB wire OBJECT; the rate factor stays the raw string.
        val rate = assertNotNull(transaction.exchangeRate, "exchange_rate must parse as a nested object")
        assertEquals("GBP", rate.unitCurrency)
        assertEquals("0.8555", rate.exchangeRate)
        assertEquals("AGRD", rate.rateType)
        assertEquals("FX-2026-10", rate.contractIdentification)
        assertEquals("GBP", rate.instructedAmount?.currency)
        assertEquals("11.12", rate.instructedAmount?.amount)
        client.close()
    }

    @Test
    fun `getTransactions tolerates a payload with no capture fields`() = runBlocking {
        val engine = MockEngine {
            respond(
                content = """
                    {
                        "transactions": [
                            {
                                "transaction_amount": {"currency": "EUR", "amount": "5.00"},
                                "credit_debit_indicator": "CRDT",
                                "status": "BOOK"
                            }
                        ]
                    }
                """.trimIndent(),
                status = HttpStatusCode.OK,
                headers = jsonHeaders(),
            )
        }
        val client = EnableBankingClient(credentialProvider, engine)
        val result = client.getTransactions("uid-1")
        assertTrue(result is TransactionsResult.Ok, "Absent capture fields must not fail parsing, got: $result")
        val transaction = result.transactions.single()

        assertNull(transaction.merchantCategoryCode)
        assertNull(transaction.referenceNumber)
        assertNull(transaction.referenceNumberSchema)
        assertNull(transaction.note)
        assertNull(transaction.exchangeRate)
        assertNull(transaction.creditorAccount)
        assertNull(transaction.debtorAccount)
        client.close()
    }

    @Test
    fun `getTransactions parses other account identification per side`() = runBlocking {
        val engine = MockEngine {
            respond(
                content = """
                    {
                        "transactions": [
                            {
                                "transaction_amount": {"currency": "EUR", "amount": "-3.00"},
                                "credit_debit_indicator": "DBIT",
                                "status": "BOOK",
                                "creditor_account": {"other": {"identification": "12345678", "scheme_name": "BBAN"}},
                                "debtor_account": {"iban": "DE44500105175407324931"}
                            }
                        ]
                    }
                """.trimIndent(),
                status = HttpStatusCode.OK,
                headers = jsonHeaders(),
            )
        }
        val client = EnableBankingClient(credentialProvider, engine)
        val result = client.getTransactions("uid-1")
        assertTrue(result is TransactionsResult.Ok, "Expected Ok but got: $result")
        val transaction = result.transactions.single()

        // Creditor: no IBAN but a non-IBAN identifier — the case the capture policy exists for.
        assertNull(transaction.creditorAccount?.iban)
        assertEquals("12345678", transaction.creditorAccount?.other?.identification)
        assertEquals("BBAN", transaction.creditorAccount?.other?.schemeName)
        // Debtor: an IBAN only — the per-side absence stays null.
        assertEquals("DE44500105175407324931", transaction.debtorAccount?.iban)
        assertNull(transaction.debtorAccount?.other)
        client.close()
    }

    @Test
    fun `getTransactions tolerates an empty exchange_rate object`() = runBlocking {
        val engine = MockEngine {
            respond(
                content = """
                    {
                        "transactions": [
                            {
                                "transaction_amount": {"currency": "EUR", "amount": "-1.00"},
                                "credit_debit_indicator": "DBIT",
                                "status": "BOOK",
                                "exchange_rate": {"issuer": "some-unknown-member"}
                            }
                        ]
                    }
                """.trimIndent(),
                status = HttpStatusCode.OK,
                headers = jsonHeaders(),
            )
        }
        val client = EnableBankingClient(credentialProvider, engine)
        val result = client.getTransactions("uid-1")
        assertTrue(result is TransactionsResult.Ok, "Expected Ok but got: $result")
        val rate = result.transactions.single().exchangeRate

        // Present object with no documented members: nested type is non-null, all members null.
        assertNotNull(rate, "An exchange_rate object must still parse when its members are absent")
        assertNull(rate.unitCurrency)
        assertNull(rate.exchangeRate)
        assertNull(rate.rateType)
        assertNull(rate.contractIdentification)
        assertNull(rate.instructedAmount)
        client.close()
    }

    // -----------------------------------------------------------------------
    // Error mapping
    // -----------------------------------------------------------------------

    @Test
    fun `getTransactions maps transactions-specific error codes through the sealed result`() = runBlocking {
        val codes = listOf(
            "WRONG_TRANSACTIONS_PERIOD",
            "DATE_TO_WITHOUT_DATE_FROM",
            "DATE_FROM_IN_FUTURE",
            "WRONG_DATE_INTERVAL",
            "WRONG_CONTINUATION_KEY",
        )
        codes.forEach { code ->
            val engine = MockEngine {
                respond(
                    content = """{"code":422,"error":"$code","detail":"Rejected: $code"}""",
                    status = HttpStatusCode.UnprocessableEntity,
                    headers = jsonHeaders(),
                )
            }
            val client = EnableBankingClient(credentialProvider, engine)
            val result = client.getTransactions("uid-1")
            assertTrue(result is TransactionsResult.Error, "Expected Error for $code but got: $result")
            assertEquals(422, result.statusCode, "HTTP status must be preserved for $code")
            assertEquals(code, result.errorCode, "Transactions-specific code must surface as errorCode")
            assertEquals("Rejected: $code", result.message)
            client.close()
        }
    }

    @Test
    fun `getTransactions maps a non-200 without an error body to an Error with statusCode only`() = runBlocking {
        val engine = MockEngine {
            respond(
                content = """{"error":"unauthorized"}""",
                status = HttpStatusCode.Unauthorized,
                headers = jsonHeaders(),
            )
        }
        val client = EnableBankingClient(credentialProvider, engine)
        val result = client.getTransactions("uid-1")
        assertTrue(result is TransactionsResult.Error, "Expected Error but got: $result")
        assertEquals(401, result.statusCode)
        assertEquals("unauthorized", result.errorCode)
        client.close()
    }

    // -----------------------------------------------------------------------
    // Continuation-key pagination (task 1.2)
    // -----------------------------------------------------------------------

    @Test
    fun `getTransactions paginates through an empty page and terminates on a null continuation key`() = runBlocking {
        val pageKeys = mutableListOf<String?>()
        val engine = MockEngine { request ->
            val key = request.url.parameters["continuation_key"]
            pageKeys += key

            // Every page must carry the same non-continuation parameters.
            assertEquals("2026-09-01", request.url.parameters["date_from"])
            assertEquals("2026-10-01", request.url.parameters["date_to"])
            assertEquals("BOOK", request.url.parameters["transaction_status"])
            assertEquals("longest", request.url.parameters["strategy"])

            when (key) {
                null -> respond(
                    content = """
                        {"transactions":[
                            {"entry_reference":"a","transaction_amount":{"currency":"EUR","amount":"-1.00"},"credit_debit_indicator":"DBIT","status":"BOOK"},
                            {"entry_reference":"b","transaction_amount":{"currency":"EUR","amount":"2.00"},"credit_debit_indicator":"CRDT","status":"BOOK"}
                        ],"continuation_key":"key-1"}
                    """.trimIndent(),
                    status = HttpStatusCode.OK,
                    headers = jsonHeaders(),
                )
                "key-1" -> respond(
                    // Empty page with a non-null key: pagination must continue.
                    content = """{"transactions":[],"continuation_key":"key-2"}""",
                    status = HttpStatusCode.OK,
                    headers = jsonHeaders(),
                )
                "key-2" -> respond(
                    content = """
                        {"transactions":[
                            {"entry_reference":"c","transaction_amount":{"currency":"EUR","amount":"3.00"},"credit_debit_indicator":"CRDT","status":"BOOK"}
                        ],"continuation_key":null}
                    """.trimIndent(),
                    status = HttpStatusCode.OK,
                    headers = jsonHeaders(),
                )
                else -> error("Unexpected continuation key: $key")
            }
        }
        val client = EnableBankingClient(credentialProvider, engine)
        val result = client.getTransactions(
            accountUid = "uid-1",
            dateFrom = "2026-09-01",
            dateTo = "2026-10-01",
            transactionStatus = "BOOK",
            strategy = "longest",
        )
        assertTrue(result is TransactionsResult.Ok, "Expected Ok but got: $result")
        assertEquals(listOf(null, "key-1", "key-2"), pageKeys, "Pages must be requested in key order and stop at null")
        assertEquals(3, result.transactions.size, "Transactions from all pages must accumulate (empty page contributes none)")
        assertEquals(
            listOf("a", "b", "c"),
            result.transactions.map { it.entryReference },
            "Accumulated order must follow the wire, not be re-sorted",
        )
        client.close()
    }

    @Test
    fun `getTransactions fails instead of looping forever when the continuation key never clears`() = runBlocking {
        var calls = 0
        val engine = MockEngine {
            calls++
            // A stuck/hostile API: every page returns a non-null continuation
            // key. The client must stop at its page cap and surface an error
            // (never loop forever — that would hold the sync engine's run
            // mutex indefinitely).
            respond(
                content = """{"transactions":[],"continuation_key":"stuck-key"}""",
                status = HttpStatusCode.OK,
                headers = jsonHeaders(),
            )
        }
        val client = EnableBankingClient(credentialProvider, engine)
        val result = client.getTransactions("uid-1")
        assertTrue(result is TransactionsResult.Error, "A never-terminating continuation key must fail the fetch, got: $result")
        assertNull(result.statusCode)
        assertNull(result.errorCode)
        assertTrue(result.message.contains("safety cap"), "Error must explain the page cap, got: ${result.message}")
        assertTrue(calls <= 100, "The walk must be bounded by the page cap, made $calls requests")
        assertTrue(calls >= 2, "The walk must actually paginate before failing, made $calls requests")
        client.close()
    }

    @Test
    fun `getTransactions fails the whole fetch when a later page returns an error`() = runBlocking {
        val engine = MockEngine { request ->
            if (request.url.parameters["continuation_key"] == null) {
                respond(
                    content = """{"transactions":[],"continuation_key":"key-1"}""",
                    status = HttpStatusCode.OK,
                    headers = jsonHeaders(),
                )
            } else {
                respond(
                    content = """{"code":400,"error":"WRONG_CONTINUATION_KEY","detail":"Invalid key"}""",
                    status = HttpStatusCode.BadRequest,
                    headers = jsonHeaders(),
                )
            }
        }
        val client = EnableBankingClient(credentialProvider, engine)
        val result = client.getTransactions("uid-1")
        assertTrue(result is TransactionsResult.Error, "A later-page failure must fail the fetch, got: $result")
        assertEquals(400, result.statusCode)
        assertEquals("WRONG_CONTINUATION_KEY", result.errorCode)
        client.close()
    }
}