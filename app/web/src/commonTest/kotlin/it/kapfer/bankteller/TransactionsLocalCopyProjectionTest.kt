package it.kapfer.bankteller

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Hermetic JVM tests for the fourth-round review defects owned by the
 * transaction module:
 *
 * - **10.6** — the mixed-set info glyph's tooltip names the local-copy
 *   accounts' frozen balance AS OF each header's day
 *   ([TransactionsLogic.projectLocalCopyBalancesAtDate]), not the same final
 *   figure on every header. The projection is the live-account backward
 *   arithmetic applied to the frozen seed: final minus every booked local row
 *   strictly after the header's date, per currency, pending never counted.
 * - **9.16** — the custom-range dialog's seed mapping: the stored ISO dates
 *   round-trip through the picker's UTC-midnight millis
 *   ([TransactionsLogic.isoDateToEpochMillisUtc] / [epochMillisToIsoDate]).
 *
 * Pure arithmetic and plain model construction — zero browser or ViewModel
 * dependencies, the same hermeticity bar as the rest of the JVM trio. Listed
 * in the jvmTest include whitelist.
 */
class TransactionsLocalCopyProjectionTest {

    private val today = "2026-11-27"

    // -------------------------------------------------------------------------
    // Fixtures
    // -------------------------------------------------------------------------

    private fun account(
        id: Long,
        currency: String = "EUR",
        balance: String? = null,
        inConsent: Long = 1L,
    ): AccountData = AccountData(
        id = id,
        name = "Account $id",
        iban = null,
        currency = currency,
        balanceAmount = balance,
        balanceCurrency = currency,
        balanceType = null,
        referenceDate = null,
        fetchedAt = null,
        inConsent = inConsent,
    )

    private fun accountsFixture(vararg accounts: AccountData): AccountsData = AccountsData(
        syncInProgress = false,
        banks = listOf(
            BankData(
                bankName = "Bank",
                bankCountry = "DE",
                logo = null,
                validUntil = null,
                syncState = "fresh",
                lastSyncAt = null,
                lastSuccessAt = null,
                accounts = accounts.toList(),
            ),
        ),
    )

    private fun tx(
        id: Long,
        accountId: Long,
        date: String,
        amount: String,
        credit: Boolean = false,
        status: String = "BOOK",
        currency: String = "EUR",
    ): TransactionItem = TransactionItem(
        id = id,
        accountId = accountId,
        accountName = "Account $accountId",
        bankName = "Bank",
        bankCountry = "DE",
        status = status,
        amount = amount,
        currency = currency,
        creditDebitIndicator = if (credit) "CRDT" else "DBIT",
        bookingDate = date,
        isLocalCopy = true,
    )

    // -------------------------------------------------------------------------
    // 10.6 — per-date projection
    // -------------------------------------------------------------------------

    @Test
    fun projection_reverses_only_booked_rows_strictly_after_the_header_day() {
        val finals = mapOf(3L to 1250.0)
        val currency = mapOf(3L to "EUR")
        val stream = listOf(
            // On today: end-of-day today already includes it, so today's
            // figure stays the frozen final.
            tx(20L, 3L, today, "250.00"),
            // A pending row after an earlier header never moves the figure.
            tx(21L, 3L, today, "500.00", status = "PDNG"),
            // Before the header under test: never subtracted there.
            tx(22L, 3L, "2026-11-25", "100.00", credit = true),
        )

        // Today: nothing strictly after today.
        assertEquals(
            mapOf("EUR" to 1250.0),
            TransactionsLogic.projectLocalCopyBalancesAtDate(finals, currency, stream, today),
        )
        // 26 Nov: only today's debit sits after it → 1250 - (-250) = 1500.
        assertEquals(
            mapOf("EUR" to 1500.0),
            TransactionsLogic.projectLocalCopyBalancesAtDate(finals, currency, stream, "2026-11-26"),
        )
        // 25 Nov: today's debit is after it; the 25 Nov credit is not.
        assertEquals(
            mapOf("EUR" to 1500.0),
            TransactionsLogic.projectLocalCopyBalancesAtDate(finals, currency, stream, "2026-11-25"),
        )
        // 24 Nov: both later rows reverse out → 1250 + 250 - 100 = 1400.
        assertEquals(
            mapOf("EUR" to 1400.0),
            TransactionsLogic.projectLocalCopyBalancesAtDate(finals, currency, stream, "2026-11-24"),
        )
    }

    @Test
    fun projection_is_per_currency_and_sums_every_local_account() {
        val finals = mapOf(1L to 100.0, 2L to 200.0, 3L to 50.0)
        val currency = mapOf(1L to "EUR", 2L to "EUR", 3L to "USD")

        assertEquals(
            mapOf("EUR" to 300.0, "USD" to 50.0),
            TransactionsLogic.projectLocalCopyBalancesAtDate(finals, currency, emptyList(), today),
        )
    }

    @Test
    fun projection_returns_empty_without_a_frozen_balance_population() {
        assertTrue(
            TransactionsLogic.projectLocalCopyBalancesAtDate(
                emptyMap(),
                emptyMap(),
                listOf(tx(20L, 3L, today, "250.00")),
                today,
            ).isEmpty(),
        )
    }

    @Test
    fun compute_running_balances_carries_a_distinct_local_copy_figure_per_header() {
        // Mixed working set: one live account plus one local-copy account.
        val accounts = accountsFixture(
            account(1L, "EUR", "1000.00", inConsent = 1L),
            account(3L, "EUR", "1250.00", inConsent = 0L),
        )
        // A local row on the 26th keeps that header inside the loaded window
        // (the earliest-loaded-row cutoff); rows ON a header's day are
        // already inside its end-of-day figure, so it never moves that day's
        // projection.
        val stream = listOf(
            tx(20L, 3L, today, "250.00"),
            tx(23L, 3L, "2026-11-26", "10.00", credit = true),
        )

        val result = TransactionsLogic.computeRunningBalances(
            dateHeaders = listOf(today, "2026-11-26"),
            allTransactions = stream,
            accountsData = accounts,
            selectedAccountIds = setOf(1L, 3L),
            searchQuery = "",
            datePreset = "all",
            dateFrom = null,
            dateTo = null,
            todayStr = today,
        )

        // Today: the frozen final figure.
        assertEquals(mapOf("EUR" to 1250.0), result[today]!!.localCopyBalances)
        assertEquals(
            "Includes local-copy balances: 1,250.00 EUR",
            TransactionsLogic.mixedSetTooltipText(result[today]!!.localCopyBalances),
        )
        // 26 Nov: the same account projected at that header's day — the
        // today debit is reversed out, so the tooltip never repeats "1,250".
        assertEquals(mapOf("EUR" to 1500.0), result["2026-11-26"]!!.localCopyBalances)
        assertEquals(
            "Includes local-copy balances: 1,500.00 EUR",
            TransactionsLogic.mixedSetTooltipText(result["2026-11-26"]!!.localCopyBalances),
        )
        // The tooltip figure is the local-copy share of the header total.
        assertEquals(mapOf("EUR" to 2250.0), result[today]!!.balances)
        assertEquals(mapOf("EUR" to 2500.0), result["2026-11-26"]!!.balances)
    }

    // -------------------------------------------------------------------------
    // 9.16 — stored custom-range seed mapping
    // -------------------------------------------------------------------------

    @Test
    fun stored_iso_date_round_trips_through_utc_midnight_millis() {
        val iso = "2026-12-01"
        val millis = TransactionsLogic.isoDateToEpochMillisUtc(iso)
        requireNotNull(millis)
        // The picker stores UTC-day starts; the inverse must land on midnight.
        assertEquals(0L, millis % 86_400_000L)
        assertEquals(iso, epochMillisToIsoDate(millis))

        // The dialog's seeding is a plain pair of these inverses: a stored
        // range reopens on exactly the same two days.
        val startIso = "2026-11-03"
        val endIso = "2026-11-27"
        val startMillis = TransactionsLogic.isoDateToEpochMillisUtc(startIso)!!
        val endMillis = TransactionsLogic.isoDateToEpochMillisUtc(endIso)!!
        assertEquals(startIso, epochMillisToIsoDate(startMillis))
        assertEquals(endIso, epochMillisToIsoDate(endMillis))
    }

    @Test
    fun malformed_iso_date_has_no_seed() {
        assertNull(TransactionsLogic.isoDateToEpochMillisUtc("not-a-date"))
        assertNull(TransactionsLogic.isoDateToEpochMillisUtc("2026-13-01"))
    }
}