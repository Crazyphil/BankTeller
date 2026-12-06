package it.kapfer.bankteller

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * ApiClient payload-parsing tests for the sandbox-credentials (task 8.5) and
 * consent-dead (task 8.9) extensions of the pinned server contracts:
 *
 * - GET /api/aspsps entries may carry
 *   `"sandbox": {"users": [{"username": ..., "password": ..., "otp": ...?}]}`
 *   (otp omitted when absent).
 * - GET /api/accounts bank objects carry `"consent_broken": true|false`.
 *
 * Exercises the internal parsers directly (the `internal` visibility follows
 * the buildOnboardingCompleteBody test-exposure precedent).
 */
class ApiClientParsingTest {

    /** The parsers are ApiClient members; the fake-client pattern constructs one freely. */
    private val api = ApiClient()

    // ---------------------------------------------------------------
    // parseAspspObject — sandbox users (task 8.5)
    // ---------------------------------------------------------------

    @Test
    fun parseAspspObject_parsesSandboxUsersWithOtp() {
        val json = """
            {"name":"Demo Bank","country":"DE","bic":"DEMODEFFXXX","logo":null,
             "psu_types":["personal"],"maximum_consent_validity":90,
             "sandbox":{"users":[{"username":"user1","password":"pass1","otp":"123456"}]}}
        """.trimIndent()
        val aspsp = api.parseAspspObject(json)
        assertEquals("Demo Bank", aspsp?.name)
        val users = aspsp?.sandbox?.users
        assertEquals(1, users?.size)
        assertEquals("user1", users?.first()?.username)
        assertEquals("pass1", users?.first()?.password)
        assertEquals("123456", users?.first()?.otp)
    }

    @Test
    fun parseAspspObject_otpOmittedWhenAbsent() {
        val json = """
            {"name":"Demo Bank","country":"DE",
             "sandbox":{"users":[{"username":"user1","password":"pass1"}]}}
        """.trimIndent()
        assertNull(api.parseAspspObject(json)?.sandbox?.users?.first()?.otp)
    }

    @Test
    fun parseAspspObject_multipleUsersPreservedInOrder() {
        val json = """
            {"name":"Demo Bank","country":"DE",
             "sandbox":{"users":[{"username":"u1","password":"p1"},{"username":"u2","password":"p2"}]}}
        """.trimIndent()
        val users = api.parseAspspObject(json)?.sandbox?.users
        assertEquals(listOf("u1", "u2"), users?.map { it.username })
    }

    @Test
    fun parseAspspObject_emptyUsersListKeepsSandboxCredentialsEmpty() {
        // The credential-less contract: a `sandbox` field with an EMPTY
        // users list — the panel's SANDBOX ACCESS variant.
        val json = """{"name":"Some Bank","country":"FI","sandbox":{"users":[]}}"""
        val sandbox = api.parseAspspObject(json)?.sandbox
        assertTrue(sandbox != null)
        assertTrue(sandbox?.users?.isEmpty() == true)
    }

    @Test
    fun parseAspspObject_skipsFullyBlankUsersKeepsPartiallyFilled() {
        val json = """
            {"name":"Demo Bank","country":"DE",
             "sandbox":{"users":[{"username":"","password":""},{"username":"","password":"p1"},
                                 {"username":"u2","password":""},{"username":"u3","password":"p3"}]}}
        """.trimIndent()
        val users = api.parseAspspObject(json)?.sandbox?.users
        // Only fully-blank entries are dropped; username-only and
        // password-only users survive (SE Sparbanken issue username only).
        assertEquals(listOf(Triple("", "p1", null), Triple("u2", "", null), Triple("u3", "p3", null)),
            users?.map { Triple(it.username, it.password, it.otp) })
    }

    @Test
    fun parseAspspObject_keepsUsernameOnlySandboxUser() {
        val json = """
            {"name":"Bergslagens Sparbank","country":"SE",
             "sandbox":{"users":[{"username":"19901111-1111","password":""}]}}
        """.trimIndent()
        val user = api.parseAspspObject(json)?.sandbox?.users?.single()
        assertEquals("19901111-1111", user?.username)
        assertEquals("", user?.password)
    }

    @Test
    fun parseAspspObject_withoutSandboxFieldYieldsNull() {
        val json = """{"name":"Nordea","country":"FI","psu_types":["personal"]}"""
        assertNull(api.parseAspspObject(json)?.sandbox)
    }

    @Test
    fun parseAspspObject_escapesPreservedInCredentials() {
        val json = """
            {"name":"Demo Bank","country":"DE",
             "sandbox":{"users":[{"username":"user\"1","password":"pa&ss"}]}}
        """.trimIndent()
        val user = api.parseAspspObject(json)?.sandbox?.users?.first()
        assertEquals("user\"1", user?.username)
        assertEquals("pa&ss", user?.password)
    }

    // ---------------------------------------------------------------
    // parseAccountsData — consent_broken (task 8.9)
    // ---------------------------------------------------------------

    @Test
    fun parseTransactionsResponse_liveEnvelopeWithNestedRemittanceArraysParsesFully() {
        // The 9.x manual-verification regression: the transactions
        // envelope carries nested arrays (each row's remittance_information)
        // inside the top-level `transactions` array, plus the trailing
        // filter/future_zone objects. The depth-aware array bound must
        // collect all 50 rows and the scalar extracts must read the
        // ENVELOPE's fields, not the first row's (total_count follows the
        // transactions array in the document).
        val json = """
            {"transactions":[
              {"id":321,"account_id":21,"account_name":"Nombre","bank_name":"Banco de Sabadell","status":"PDNG","amount":"-5.00","currency":"EUR","credit_debit_indicator":"DBIT","booking_date":"2026-09-15","remittance_information":["COMISIONES/DB/BSABESBB/TXT/"],"is_local_copy":false},
              {"id":318,"account_id":21,"account_name":"Nombre","bank_name":"Banco de Sabadell","status":"BOOK","amount":"-11.00","currency":"EUR","credit_debit_indicator":"DBIT","booking_date":"2026-09-15","remittance_information":["COMISIONES/DB/BSABESBB/TXT/"]}
            ],"next_cursor":"Y3Vyc29y","total_count":1068,"filters":{},"future_zone":{"dated":[],"undated":[]}}
        """.trimIndent()
        val res = api.parseTransactionsResponse(json)
        assertNotNull(res)
        assertEquals(2, res!!.transactions.size, "nested remittance arrays must not end the array scan early")
        assertEquals(1068L, res.totalCount, "the envelope's total_count must parse (it follows the array)")
        assertEquals("Y3Vyc29y", res.nextCursor)
        assertEquals("COMISIONES/DB/BSABESBB/TXT/", res.transactions.first().remittanceInformation.first())
        assertEquals("PDNG", res.transactions.first().status)
        assertFalse(res.transactions.first().isLocalCopy)
    }

    @Test
    fun parseTransactionsResponse_nullCursorAndEmptyZoneParse() {
        // The last window's envelope: null cursor, empty future zone.
        val json = """
            {"transactions":[],"next_cursor":null,"total_count":0,"filters":{},"future_zone":{"dated":[],"undated":[]}}
        """.trimIndent()
        val res = api.parseTransactionsResponse(json)
        assertNotNull(res)
        assertTrue(res!!.transactions.isEmpty())
        assertNull(res.nextCursor)
        assertEquals(0L, res.totalCount)
    }

    @Test
    fun parseTransactionsResponse_promotionDetailObjectParses_notBoolean() {
        // Task 4.3 (review B1): the server ships the promotion DETAIL OBJECT
        // `{"from_status": ..., "previous_amount": ...}` — the earlier
        // boolean reader returned null against the object form, so the
        // marker never reached the UI. The object must parse into
        // TransactionPromotion; never-promoted rows carry no `promoted` key.
        val json = """
            {"transactions":[
              {"id":321,"account_id":21,"account_name":"Nombre","bank_name":"Bank","status":"BOOK","amount":"-8.00","currency":"EUR","credit_debit_indicator":"DBIT","booking_date":"2026-11-11","is_local_copy":false,
               "promoted":{"from_status":"PDNG","previous_amount":"-9.99"}},
              {"id":322,"account_id":21,"account_name":"Nombre","bank_name":"Bank","status":"BOOK","amount":"-7.50","currency":"EUR","credit_debit_indicator":"DBIT","booking_date":"2026-11-11","is_local_copy":false,
               "promoted":{"from_status":"PDNG"}}
            ],"next_cursor":null,"total_count":2,"filters":{},"future_zone":{"dated":[],"undated":[]}}
        """.trimIndent()
        val res = api.parseTransactionsResponse(json)
        assertNotNull(res)
        val promoted = res!!.transactions.first().promotion
        assertNotNull(promoted, "the promoted object must parse, not read as an absent boolean")
        assertEquals("PDNG", promoted.fromStatus)
        assertEquals("-9.99", promoted.previousAmount, "previous_amount present when the booked amount differed")
        // Same-amount promotion: from_status present, previous_amount absent.
        val sameAmount = res.transactions[1].promotion
        assertNotNull(sameAmount)
        assertEquals("PDNG", sameAmount.fromStatus)
        assertNull(sameAmount.previousAmount)
    }

    @Test
    fun parseTransactionsResponse_neverPromotedRowHasNullPromotion() {
        // A row without the promoted key parses with a null promotion —
        // the marker is a permanent row fact only promoted rows carry.
        val json = """
            {"transactions":[
              {"id":318,"account_id":21,"account_name":"Nombre","bank_name":"Bank","status":"BOOK","amount":"-11.00","currency":"EUR","credit_debit_indicator":"DBIT","booking_date":"2026-09-15","remittance_information":["X/"],"is_local_copy":false}
            ],"next_cursor":null,"total_count":1,"filters":{},"future_zone":{"dated":[],"undated":[]}}
        """.trimIndent()
        val res = api.parseTransactionsResponse(json)
        assertNotNull(res)
        assertNull(res!!.transactions.single().promotion)
    }

    @Test
    fun parseAccountsData_emptyBanksArrayNeverFabricatesABankFromFollowupObjects() {
        // The ghost-card regression (transaction-sync 7.1 finding): the
        // accounts response carries `initial_import` AFTER `banks`, and
        // its value is an OBJECT. An unbounded array scan collected that
        // object as a bank when `banks` was empty — a nameless card with
        // "Consent active · Never synced · No accounts shared" rendered
        // with zero banks in the database. The array scan must stop at the
        // banks array's own closing bracket.
        val json = """
            {"banks":[],"sync_in_progress":false,"initial_import":{"balance":{"status":"pending"},"transaction":{"status":"pending"}},"missing_accounts":null,"bank_name":null}
        """.trimIndent()
        val data = api.parseAccountsData(json)
        assertNotNull(data)
        assertTrue(data!!.banks.isEmpty(), "an empty banks array must parse to zero banks — never a bank fabricated from initial_import")
        assertNotNull(data.initialImport)
        assertEquals("pending", data.initialImport!!.balance.status)
    }

    @Test
    fun parseAccountsData_realBanksArrayParsesDespiteNestedAccountsArrays() {
        // The inverse regression (the over-correction): bounding the array
        // scan at the FIRST `]` cut it inside the first bank's nested
        // `accounts` array — a freshly connected bank parsed as ZERO banks
        // while the server payload carried it (dashboard AND settings both
        // rendered empty with a live connection). The bound is the
        // depth-zero matching bracket: nested arrays must not end the scan.
        val json = """
            {"banks":[
              {"bank_name":"Demo Bank","bank_country":"DE","sync_state":"fresh",
               "valid_until":null,"consent_broken":false,
               "accounts":[
                 {"id":1,"name":"Giro","iban":"DE89370400440532013000","currency":"EUR",
                  "balance_amount":"100.00","balance_currency":"EUR","in_consent":1},
                 {"id":2,"name":"Spar","iban":"DE89370400440532019999","currency":"EUR",
                  "balance_amount":"50.00","balance_currency":"EUR","in_consent":1}
               ]},
              {"bank_name":"Second Bank","bank_country":"FI","sync_state":"fresh",
               "accounts":[]}
            ],"sync_in_progress":false,
            "initial_import":{"balance":{"status":"success"},"transaction":{"status":"success"}},
            "missing_accounts":null,"bank_name":null}
        """.trimIndent()
        val data = api.parseAccountsData(json)
        assertNotNull(data)
        assertEquals(2, data!!.banks.size, "the depth-zero bound must survive nested accounts arrays")
        val first = data.banks[0]
        assertEquals("Demo Bank", first.bankName)
        assertEquals(2, first.accounts.size)
        assertEquals("Giro", first.accounts[0].name)
        assertEquals("Second Bank", data.banks[1].bankName)
        assertTrue(data.banks[1].accounts.isEmpty())
        assertEquals("success", data.initialImport?.balance?.status)
    }

    @Test
    fun parseAccountsData_parsesConsentBrokenTrue() {
        val json = """
            {"sync_in_progress":false,
             "banks":[{"bank_name":"Demo Bank","bank_country":"DE","sync_state":"fresh",
                       "valid_until":"2026-11-01T00:00:00Z","consent_broken":true,
                       "accounts":[]}]}
        """.trimIndent()
        val data = api.parseAccountsData(json)
        assertTrue(data?.banks?.first()?.consentBroken == true)
    }

    @Test
    fun parseAccountsData_parsesConsentBrokenFalse() {
        val json = """
            {"sync_in_progress":false,
             "banks":[{"bank_name":"Demo Bank","bank_country":"DE","sync_state":"fresh",
                       "consent_broken":false,"accounts":[]}]}
        """.trimIndent()
        assertFalse(data(json).banks.first().consentBroken)
    }

    @Test
    fun parseAccountsData_consentBrokenDefaultsToFalseWhenAbsent() {
        val json = """
            {"sync_in_progress":false,
             "banks":[{"bank_name":"Demo Bank","bank_country":"DE","sync_state":"fresh",
                       "accounts":[]}]}
        """.trimIndent()
        assertFalse(data(json).banks.first().consentBroken)
    }

    @Test
    fun parseAccountsData_mixedBrokenFlagsPerBank() {
        val json = """
            {"sync_in_progress":false,
             "banks":[{"bank_name":"A","bank_country":"DE","sync_state":"fresh","consent_broken":true,"accounts":[]},
                      {"bank_name":"B","bank_country":"FI","sync_state":"fresh","consent_broken":false,"accounts":[]}]}
        """.trimIndent()
        val banks = data(json).banks
        assertTrue(banks[0].consentBroken)
        assertFalse(banks[1].consentBroken)
    }

    // ---------------------------------------------------------------
    // parseAspspObject — connected (task 9.2)
    // ---------------------------------------------------------------

    @Test
    fun parseAspspObject_parsesConnectedTrue() {
        val json = """{"name":"Demo Bank","country":"DE","connected":true}"""
        assertTrue(api.parseAspspObject(json)?.connected == true)
    }

    @Test
    fun parseAspspObject_parsesConnectedFalse() {
        val json = """{"name":"Demo Bank","country":"DE","connected":false}"""
        assertFalse(api.parseAspspObject(json)?.connected == true)
    }

    @Test
    fun parseAspspObject_connectedDefaultsToFalseWhenAbsent() {
        // A server predating the field: absent → NOT connected (entries stay
        // selectable — the block only fires on an explicit true).
        val json = """{"name":"Demo Bank","country":"DE","psu_types":["personal"]}"""
        assertFalse(api.parseAspspObject(json)?.connected == true)
    }

    // ---------------------------------------------------------------
    // parseAccountsData — psu_type (task 9.3)
    // ---------------------------------------------------------------

    @Test
    fun parseAccountsData_parsesPsuType() {
        val json = """
            {"sync_in_progress":false,
             "banks":[{"bank_name":"Demo Bank","bank_country":"DE","sync_state":"fresh",
                       "psu_type":"personal","accounts":[]}]}
        """.trimIndent()
        assertEquals("personal", data(json).banks.first().psuType)
    }

    @Test
    fun parseAccountsData_psuTypeNullWhenAbsent() {
        val json = """
            {"sync_in_progress":false,
             "banks":[{"bank_name":"Demo Bank","bank_country":"DE","sync_state":"fresh",
                       "accounts":[]}]}
        """.trimIndent()
        assertNull(data(json).banks.first().psuType)
    }

    @Test
    fun parseAccountsData_psuTypePerBank() {
        val json = """
            {"sync_in_progress":false,
             "banks":[{"bank_name":"A","bank_country":"DE","sync_state":"fresh","psu_type":"business","accounts":[]},
                     {"bank_name":"B","bank_country":"FI","sync_state":"fresh","accounts":[]}]}
        """.trimIndent()
        val banks = data(json).banks
        assertEquals("business", banks[0].psuType)
        assertNull(banks[1].psuType)
    }

    // ---------------------------------------------------------------
    // parseAccountsData — the signal-level bank_name (13.3, review F4)
    // ---------------------------------------------------------------

    @Test
    fun parseAccountsData_signalBankName_prefersTheSignalSibling_overThePerBankField() {
        // The wire carries TWO `bank_name` spellings: the per-bank field
        // INSIDE the banks array (earlier in the wire) and the signal's
        // SIBLING field after `missing_accounts` (later). The signal
        // parse must anchor on the top-level `missing_accounts` and read
        // the sibling — never the per-bank field.
        val json = """
            {"sync_in_progress":false,
             "banks":[{"bank_name":"Demo Bank","bank_country":"DE","sync_state":"fresh","accounts":[]}],
             "missing_accounts":[{"id":7,"name":"Salary","iban":"DE11","newly_missing":true}],
             "bank_name":"Demo Bank"}
        """.trimIndent()
        val data = data(json)
        assertEquals(1, data.missingAccounts.size)
        assertEquals("Demo Bank", data.missingAccountsBankName)
    }

    @Test
    fun parseAccountsData_signalBankName_distinguishesFromThePerBankName() {
        // Same spelling, DIFFERENT values: the per-bank field says
        // "Other Bank" (a second connected bank's row) while the signal
        // names the re-authorized "Demo Bank" — the parse must take the
        // SIBLING, proving the anchor (a first-occurrence extraction
        // would grab the per-bank value).
        val json = """
            {"sync_in_progress":false,
             "banks":[{"bank_name":"Other Bank","bank_country":"DE","sync_state":"fresh","accounts":[]}],
             "missing_accounts":[{"id":7,"name":"Salary","iban":"DE11","newly_missing":false}],
             "bank_name":"Demo Bank"}
        """.trimIndent()
        assertEquals("Demo Bank", data(json).missingAccountsBankName)
    }

    @Test
    fun parseAccountsData_signalBankName_nullWhenJsonNull() {
        // The callback lacked the name → the server emits JsonNull — the
        // degrade contract (the client stash remains the null-fallback).
        val json = """
            {"sync_in_progress":false,
             "banks":[{"bank_name":"Demo Bank","bank_country":"DE","sync_state":"fresh","accounts":[]}],
             "missing_accounts":[{"id":7,"name":"Salary","iban":"DE11","newly_missing":true}],
             "bank_name":null}
        """.trimIndent()
        assertNull(data(json).missingAccountsBankName)
    }

    @Test
    fun parseAccountsData_signalBankName_absentOnAPrechangeServer() {
        // A server predating the change carries no signal sibling at all
        // (and no missing_accounts): null, never a guess.
        val json = """
            {"sync_in_progress":false,
             "banks":[{"bank_name":"Demo Bank","bank_country":"DE","sync_state":"fresh","accounts":[]}]}
        """.trimIndent()
        assertNull(data(json).missingAccountsBankName)
        assertTrue(data(json).missingAccounts.isEmpty())
    }

    @Test
    fun parseAccountsData_signalBankName_nullWhenTheSignalIsNotCarried() {
        // The one-shot lifetime: the sibling is JsonNull whenever the
        // signal is not carried (the server emits both as JsonNull).
        val json = """
            {"sync_in_progress":false,
             "banks":[{"bank_name":"Demo Bank","bank_country":"DE","sync_state":"fresh","accounts":[]}],
             "missing_accounts":null,
             "bank_name":null}
        """.trimIndent()
        assertNull(data(json).missingAccountsBankName)
    }

    // ---------------------------------------------------------------
    // parseAccountsData — additive per-account outcomes
    // (localized-sync-errors 3.2; the bank-level has_issues flag was
    // REMOVED by the 5.1a re-scope — no remaining consumer)
    // ---------------------------------------------------------------

    @Test
    fun parseAccountsData_parsesPresentPerAccountOutcomeFields() {
        val json = """
            {"sync_in_progress":false,
             "banks":[{"bank_name":"Demo Bank","bank_country":"DE","sync_state":"error",
                       "accounts":[{"id":1,"name":"Checking","currency":"EUR",
                                    "balance_amount":"10.00","balance_currency":"EUR",
                                    "sync_status":"error","error_bin":"transient",
                                    "error_message":"Read timed out",
                                    "last_fetch_at":1723456789000}]}]}
        """.trimIndent()
        val bank = data(json).banks.first()
        val account = bank.accounts.first()
        assertEquals("error", account.syncStatus)
        assertEquals("transient", account.errorBin)
        assertEquals("Read timed out", account.errorMessage)
        assertEquals(1723456789000L, account.lastFetchAt)
    }

    @Test
    fun parseAccountsData_parsesRateLimitedOutcome() {
        val json = """
            {"sync_in_progress":false,
             "banks":[{"bank_name":"Demo Bank","bank_country":"DE","sync_state":"fresh",
                       "accounts":[{"id":1,"name":"Checking","currency":"EUR",
                                    "sync_status":"rate_limited","error_bin":"rate_limited"}]}]}
        """.trimIndent()
        val bank = data(json).banks.first()
        assertEquals("rate_limited", bank.accounts.first().syncStatus)
        assertEquals("rate_limited", bank.accounts.first().errorBin)
    }

    @Test
    fun parseAccountsData_absentAdditiveFieldsDefaultToNull() {
        // A server predating the change (or an account with no outcome row):
        // the SPA model tolerates the absent fields — never a guessed default.
        val json = """
            {"sync_in_progress":false,
             "banks":[{"bank_name":"Demo Bank","bank_country":"DE","sync_state":"fresh",
                       "accounts":[{"id":1,"name":"Checking","currency":"EUR"}]}]}
        """.trimIndent()
        val bank = data(json).banks.first()
        val account = bank.accounts.first()
        assertNull(account.syncStatus)
        assertNull(account.errorBin)
        assertNull(account.lastFetchAt)
    }

    @Test
    fun parseAccountsData_additiveFieldsDoNotChangeExistingParsing() {
        val json = """
            {"sync_in_progress":true,
             "banks":[{"bank_name":"Demo Bank","bank_country":"DE","sync_state":"fresh",
                       "valid_until":"2027-01-01T00:00:00Z","consent_broken":true,
                       "last_sync_at":111,"last_success_at":222,"bic":"DEMODEFFXXX",
                       "connected_at":333,
                       "accounts":[{"id":7,"name":"Savings","iban":"DE89370400440532013000",
                                    "currency":"EUR","balance_amount":"5.50",
                                    "balance_currency":"EUR","balance_type":"CLBD",
                                    "reference_date":"2026-01-01","fetched_at":444,
                                    "in_consent":0,
                                    "sync_status":"success","error_bin":null,
                                    "last_fetch_at":555}]}]}
        """.trimIndent()
        val bank = data(json).banks.first()
        assertEquals("Demo Bank", bank.bankName)
        assertEquals("DE", bank.bankCountry)
        assertEquals("fresh", bank.syncState)
        assertEquals("2027-01-01T00:00:00Z", bank.validUntil)
        assertTrue(bank.consentBroken)
        assertEquals(111L, bank.lastSyncAt)
        assertEquals(222L, bank.lastSuccessAt)
        assertEquals("DEMODEFFXXX", bank.bic)
        assertEquals(333L, bank.connectedAt)
        val account = bank.accounts.single()
        assertEquals(7L, account.id)
        assertEquals("Savings", account.name)
        assertEquals("DE89370400440532013000", account.iban)
        assertEquals("EUR", account.currency)
        assertEquals("5.50", account.balanceAmount)
        assertEquals("EUR", account.balanceCurrency)
        assertEquals("CLBD", account.balanceType)
        assertEquals("2026-01-01", account.referenceDate)
        assertEquals(444L, account.fetchedAt)
        assertEquals(0L, account.inConsent)
        assertEquals("success", account.syncStatus)
        assertNull(account.errorBin)
        assertEquals(555L, account.lastFetchAt)
    }

    private fun data(json: String): AccountsData = api.parseAccountsData(json)!!

    // ---------------------------------------------------------------
    // buildTransactionsQuery — the account filter's wire contract
    // (task 9.13, user ruling: an explicitly empty selection is a valid
    // filter matching no rows, never reinterpreted as "all")
    // ---------------------------------------------------------------

    @Test
    fun buildTransactionsQuery_nullAccountsOmitsTheParameter() {
        val q = api.buildTransactionsQuery(
            accountIds = null, dateFrom = null, dateTo = null,
            status = null, search = null, cursor = null, zone = null,
        )
        assertEquals("", q)
    }

    @Test
    fun buildTransactionsQuery_emptySelectionEmitsPresentButEmptyParameter() {
        val q = api.buildTransactionsQuery(
            accountIds = emptyList(), dateFrom = null, dateTo = null,
            status = null, search = null, cursor = null, zone = null,
        )
        assertEquals("?account_id=", q, "present-but-empty — distinct from the parameter's absence")
    }

    @Test
    fun buildTransactionsQuery_selectedIdsRepeatTheParameter() {
        val q = api.buildTransactionsQuery(
            accountIds = listOf(1L, 2L), dateFrom = null, dateTo = null,
            status = null, search = null, cursor = null, zone = null,
        )
        assertEquals("?account_id=1&account_id=2", q)
    }

    @Test
    fun buildTransactionsQuery_allFiltersCombineInDeterministicOrder() {
        val q = api.buildTransactionsQuery(
            accountIds = listOf(7L),
            dateFrom = "2026-11-01",
            dateTo = "2026-11-27",
            status = "PDNG",
            search = "miete",
            cursor = "Y3Vyc29y",
            zone = "upcoming",
        )
        assertEquals(
            "?account_id=7&date_from=2026-11-01&date_to=2026-11-27&status=PDNG&search=miete&cursor=Y3Vyc29y&zone=upcoming",
            q,
        )
    }

    @Test
    fun buildTransactionsQuery_statusAllOmitsTheParameter() {
        val q = api.buildTransactionsQuery(
            accountIds = null, dateFrom = null, dateTo = null,
            status = "all", search = null, cursor = null, zone = null,
        )
        assertEquals("", q, "\"all\" is the default — no parameter")
    }
}
