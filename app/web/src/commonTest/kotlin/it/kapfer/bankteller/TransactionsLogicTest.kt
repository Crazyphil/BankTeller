package it.kapfer.bankteller

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import it.kapfer.bankteller.ui.components.appTabBarEntries
import it.kapfer.bankteller.ui.components.dashboardTab
import it.kapfer.bankteller.ui.components.settingsTab
import it.kapfer.bankteller.ui.components.transactionsTab
import it.kapfer.bankteller.ui.theme.DarkBankTellerColors
import it.kapfer.bankteller.ui.theme.LightBankTellerColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Unit tests covering tasks 6.1–6.4:
 * - 6.1: Tab bar entries, Screen enum, tab dispatch
 * - 6.2: Filter deck state, account picker group-check mechanism, pill strip, clear-all
 * - 6.3: Fallback headline chain, metadata subline omission (§6.2.1), amount sign & color mapping (§6.1.10), pending vs booked
 * - 6.4: Upcoming horizon divider re-labeling (§6.1.16), date timeline labels, future zone layout
 */
@OptIn(ExperimentalCoroutinesApi::class)
class TransactionsLogicTest {

    private val testDispatcher = StandardTestDispatcher()
    private val lightColors = LightBankTellerColors
    private val lightTheme = lightColorScheme()
    private val darkColors = DarkBankTellerColors
    private val darkTheme = darkColorScheme()

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    // -------------------------------------------------------------------------
    // 6.1 Tab Entry & Navigation
    // -------------------------------------------------------------------------

    @Test
    fun tab_bar_entries_has_transactions_between_dashboard_and_settings() {
        assertEquals(3, appTabBarEntries.size)
        assertEquals(dashboardTab, appTabBarEntries[0])
        assertEquals(transactionsTab, appTabBarEntries[1])
        assertEquals(settingsTab, appTabBarEntries[2])
        assertEquals("transactions", transactionsTab.id)
        assertEquals("Transactions", transactionsTab.label)
    }

    @Test
    fun screen_enum_has_transactions_between_dashboard_and_settings() {
        assertEquals(Screen.Transactions, Screen.entries[4])
        assertEquals(Screen.Dashboard, Screen.entries[3])
        assertEquals(Screen.Settings, Screen.entries[5])
    }

    @Test
    fun app_view_model_open_transactions_tab_switches_screen() {
        val vm = AppViewModel(apiClient = ApiClient())
        vm.openTransactionsTab()
        assertEquals(Screen.Transactions, vm.currentScreen)

        vm.openDashboardTab()
        assertEquals(Screen.Dashboard, vm.currentScreen)

        vm.openTransactionsTab()
        assertEquals(Screen.Transactions, vm.currentScreen)

        vm.openSettingsTab()
        assertEquals(Screen.Settings, vm.currentScreen)
    }

    // -------------------------------------------------------------------------
    // 6.3 Fallback Headline Chain
    // -------------------------------------------------------------------------

    @Test
    fun fallback_headline_chain_prefers_counterparty_name() {
        val headline = TransactionsLogic.transactionHeadline(
            counterpartyName = "Acme Corp",
            counterpartyIban = "••• 4321",
            remittanceInformation = listOf("Invoice 1234"),
        )
        assertEquals("Acme Corp", headline)
    }

    @Test
    fun fallback_headline_chain_falls_back_to_counterparty_iban() {
        val headline = TransactionsLogic.transactionHeadline(
            counterpartyName = null,
            counterpartyIban = "GB29NWBK60161331926819",
            remittanceInformation = listOf("Invoice 1234"),
        )
        assertEquals("GB29NWBK60161331926819", headline)
    }

    @Test
    fun fallback_headline_chain_falls_back_to_remittance() {
        val headline = TransactionsLogic.transactionHeadline(
            counterpartyName = "",
            counterpartyIban = null,
            remittanceInformation = listOf("Monthly Subscription"),
        )
        assertEquals("Monthly Subscription", headline)
    }

    @Test
    fun fallback_headline_chain_ignores_technical_bank_code() {
        // Ruling (g): the bank transaction code is technical matching data,
        // never a user-facing label. With no name/IBAN/remittance the chain
        // lands on the synthetic fallback, not the code.
        val headline = TransactionsLogic.transactionHeadline(
            counterpartyName = null,
            counterpartyIban = null,
            remittanceInformation = emptyList(),
        )
        assertEquals("Transaction", headline)
    }

    @Test
    fun fallback_headline_chain_default_transaction() {
        val headline = TransactionsLogic.transactionHeadline(
            counterpartyName = null,
            counterpartyIban = null,
            remittanceInformation = null,
        )
        assertEquals("Transaction", headline)
    }

    // -------------------------------------------------------------------------
    // 6.3 Metadata Subline & Clean Omission (§6.2.1)
    // -------------------------------------------------------------------------

    @Test
    fun metadata_subline_omits_remittance_when_used_as_headline() {
        val subline = TransactionsLogic.metadataSubline(
            remittanceInformation = listOf("Subscription Fee"),
            accountName = "Main Account",
            headlineUsedRemittance = true,
        )
        assertEquals("Main Account", subline)
    }

    @Test
    fun metadata_subline_includes_remittance_when_not_in_headline() {
        val subline = TransactionsLogic.metadataSubline(
            remittanceInformation = listOf("Invoice #987"),
            accountName = "Checking",
            headlineUsedRemittance = false,
        )
        assertEquals("Invoice #987 · Checking", subline)
    }

    @Test
    fun metadata_subline_omits_missing_segments_cleanly() {
        val subline1 = TransactionsLogic.metadataSubline(
            remittanceInformation = null,
            accountName = "Savings",
            headlineUsedRemittance = false,
        )
        assertEquals("Savings", subline1)

        val subline2 = TransactionsLogic.metadataSubline(
            remittanceInformation = emptyList(),
            accountName = null,
            headlineUsedRemittance = false,
        )
        assertEquals("", subline2)
    }

    // -------------------------------------------------------------------------
    // 6.3 Amount Sign and Color Mapping (§6.1.10)
    // -------------------------------------------------------------------------

    @Test
    fun format_amount_text_adds_explicit_plus_and_minus() {
        val creditText = TransactionsLogic.formatAmountText("150.00", "EUR", isCredit = true)
        assertEquals("+150.00 EUR", creditText)

        val debitText = TransactionsLogic.formatAmountText("-42.50", "EUR", isCredit = false)
        assertEquals("-42.50 EUR", debitText)

        val debitUnsignedText = TransactionsLogic.formatAmountText("42.50", "EUR", isCredit = false)
        assertEquals("-42.50 EUR", debitUnsignedText)
    }

    @Test
    fun amount_color_debit_never_red() {
        // Booked debit must be onSurface, NEVER red/danger (§6.1.10)
        val debitColorLight = TransactionsLogic.amountColor(
            isCredit = false,
            isPending = false,
            isLocalCopy = false,
            colors = lightColors,
            colorScheme = lightTheme,
        )
        assertEquals(lightTheme.onSurface, debitColorLight)

        val debitColorDark = TransactionsLogic.amountColor(
            isCredit = false,
            isPending = false,
            isLocalCopy = false,
            colors = darkColors,
            colorScheme = darkTheme,
        )
        assertEquals(darkTheme.onSurface, debitColorDark)
    }

    @Test
    fun amount_color_booked_credit_emerald() {
        val creditColorLight = TransactionsLogic.amountColor(
            isCredit = true,
            isPending = false,
            isLocalCopy = false,
            colors = lightColors,
            colorScheme = lightTheme,
        )
        assertEquals(lightColors.emerald, creditColorLight)
    }

    @Test
    fun amount_color_pending_and_local_copy_muted() {
        val pendingColor = TransactionsLogic.amountColor(
            isCredit = true,
            isPending = true,
            isLocalCopy = false,
            colors = lightColors,
            colorScheme = lightTheme,
        )
        assertEquals(lightTheme.onSurfaceVariant, pendingColor)

        val localCopyColor = TransactionsLogic.amountColor(
            isCredit = false,
            isPending = false,
            isLocalCopy = true,
            colors = lightColors,
            colorScheme = lightTheme,
        )
        assertEquals(lightTheme.onSurfaceVariant, localCopyColor)
    }

    @Test
    fun pending_status_checks() {
        assertTrue(TransactionsLogic.isPending("PDNG"))
        assertTrue(TransactionsLogic.isPending("pending"))
        assertTrue(TransactionsLogic.isPending("SCHD"))
        assertFalse(TransactionsLogic.isPending("BOOK"))
        assertFalse(TransactionsLogic.isPending("booked"))
    }

    // -------------------------------------------------------------------------
    // 6.4 Upcoming Horizon Divider (§6.1.16) & Timeline Labels
    // -------------------------------------------------------------------------

    @Test
    fun upcoming_horizon_divider_relabeling_by_viewing_direction() {
        // Looking from present timeline side: shows count and provisional label
        val labelFromPresentMultiple = TransactionsLogic.upcomingHorizonDividerLabel(
            upcomingCount = 5,
            isLookingFromPresent = true,
        )
        assertEquals("5 upcoming transactions · provisional", labelFromPresentMultiple)

        val labelFromPresentSingle = TransactionsLogic.upcomingHorizonDividerLabel(
            upcomingCount = 1,
            isLookingFromPresent = true,
        )
        assertEquals("1 upcoming transaction · provisional", labelFromPresentSingle)

        // Scrolled into future zone: re-labels to point back downward to present
        val labelFromFuture = TransactionsLogic.upcomingHorizonDividerLabel(
            upcomingCount = 5,
            isLookingFromPresent = false,
        )
        assertEquals("Present timeline begins below", labelFromFuture)
    }

    @Test
    fun format_timeline_date_labels_are_locale_aware() {
        val today = "2026-11-27"
        val yesterday = "2026-11-26"

        assertEquals("Today", TransactionsLogic.formatTimelineDateLabel(today, today, yesterday, "en-GB"))
        assertEquals("Yesterday", TransactionsLogic.formatTimelineDateLabel(yesterday, today, yesterday, "en-GB"))
        // Long form in the header where space allows (ruling (j)).
        assertEquals(
            "25 November 2026",
            TransactionsLogic.formatTimelineDateLabel("2026-11-25", today, yesterday, "en-GB"),
        )
        assertEquals("Undated", TransactionsLogic.formatTimelineDateLabel(null, today, yesterday, "en-GB"))
    }

    @Test
    fun iso_date_round_trips_through_utc_epoch_millis() {
        assertEquals(0L, TransactionsLogic.isoDateToEpochMillisUtc("1970-01-01"))
        // 2026-11-25 is 20,782 days after the epoch.
        assertEquals(
            20_782L * 86_400_000L,
            TransactionsLogic.isoDateToEpochMillisUtc("2026-11-25"),
        )
        assertEquals(null, TransactionsLogic.isoDateToEpochMillisUtc("not-a-date"))
        assertEquals(null, TransactionsLogic.isoDateToEpochMillisUtc("2026-13-01"))
    }

    @Test
    fun counterparty_role_labels_are_sender_for_credit_receiver_for_debit() {
        assertEquals("Sender", TransactionsLogic.counterpartyRoleLabel(isCredit = true))
        assertEquals("Receiver", TransactionsLogic.counterpartyRoleLabel(isCredit = false))
    }

    // -------------------------------------------------------------------------
    // 6.2 Account Picker Group-Check Mechanism & Filter State
    // -------------------------------------------------------------------------

    @Test
    fun account_picker_group_check_mechanism() {
        val accountsData = AccountsData(
            syncInProgress = false,
            banks = listOf(
                BankData(
                    bankName = "Revolut",
                    bankCountry = "GB",
                    logo = null,
                    validUntil = null,
                    syncState = "fresh",
                    lastSyncAt = null,
                    lastSuccessAt = null,
                    accounts = listOf(
                        AccountData(id = 1L, name = "Current", iban = "GB123", currency = "EUR", balanceAmount = null, balanceCurrency = null, balanceType = null, referenceDate = null, fetchedAt = null, inConsent = 1L),
                        AccountData(id = 2L, name = "Vault", iban = "GB456", currency = "EUR", balanceAmount = null, balanceCurrency = null, balanceType = null, referenceDate = null, fetchedAt = null, inConsent = 1L),
                    ),
                ),
                BankData(
                    bankName = "Local Bank",
                    bankCountry = "DE",
                    logo = null,
                    validUntil = null,
                    syncState = "stale",
                    lastSyncAt = null,
                    lastSuccessAt = null,
                    accounts = listOf(
                        AccountData(id = 3L, name = "Old Account", iban = "DE789", currency = "EUR", balanceAmount = null, balanceCurrency = null, balanceType = null, referenceDate = null, fetchedAt = null, inConsent = 0L), // Local copy
                    ),
                ),
            ),
        )

        // 1. Initial state: null explicit selection falls back to all live accounts (1 and 2), omitting local copy (3)
        assertFalse(TransactionsLogic.isAccountFilterActive(null, accountsData))

        // 2. Toggling off one account activates filter
        assertTrue(TransactionsLogic.isAccountFilterActive(setOf(1L), accountsData))

        // 3. Toggling on local copy account activates filter
        assertTrue(TransactionsLogic.isAccountFilterActive(setOf(1L, 2L, 3L), accountsData))

        // 4. Exactly all live accounts is NOT an active filter
        assertFalse(TransactionsLogic.isAccountFilterActive(setOf(1L, 2L), accountsData))
    }

    @Test
    fun account_filter_active_when_no_live_accounts_remain() {
        // Review B5 residual: a NULL stored selection with accounts loaded
        // but NONE live (every account a local copy — e.g. after a
        // re-authorization narrowed the consent to zero) computes to the
        // EXPLICIT EMPTY selection (the request already signals it, 9.13) —
        // the filter reads ACTIVE so the pill ("0 accounts"), the unchecked
        // picker, and the empty-selection panel tell one story. A user who
        // has never picked a filter is not shown "All accounts" over a
        // no-rows list.
        val allLocal = AccountsData(
            syncInProgress = false,
            banks = listOf(
                BankData(
                    bankName = "Local Bank",
                    bankCountry = "DE",
                    logo = null,
                    validUntil = null,
                    syncState = "stale",
                    lastSyncAt = null,
                    lastSuccessAt = null,
                    accounts = listOf(
                        AccountData(id = 3L, name = "Old Account", iban = "DE789", currency = "EUR", balanceAmount = null, balanceCurrency = null, balanceType = null, referenceDate = null, fetchedAt = null, inConsent = 0L),
                    ),
                ),
            ),
        )
        assertTrue(
            TransactionsLogic.isAccountFilterActive(null, allLocal),
            "null selection with only local-copy accounts is the explicit empty selection — active",
        )
        // An explicit empty selection stays active (9.13, unchanged).
        assertTrue(TransactionsLogic.isAccountFilterActive(emptySet(), allLocal))
        // Unloaded accounts payload: the filter never claims active.
        assertFalse(TransactionsLogic.isAccountFilterActive(null, null))
        // No accounts at all (fresh install): the deck is not the surface.
        assertFalse(
            TransactionsLogic.isAccountFilterActive(
                null,
                AccountsData(syncInProgress = false, banks = emptyList()),
            ),
        )
    }

    @Test
    fun app_view_model_clear_all_filters_resets_state() = runTest(testDispatcher) {
        val vm = AppViewModel(apiClient = ApiClient())
        vm.updateTransactionsSearchQuery("groceries")
        vm.updateTransactionsStatusFilter("PDNG")
        vm.updateTransactionsDatePreset("7d")

        assertEquals("groceries", vm.transactionsSearchQuery)
        assertEquals("PDNG", vm.transactionsStatusFilter)
        assertEquals("7d", vm.transactionsDatePreset)

        vm.clearAllTransactionsFilters()
        advanceUntilIdle()

        assertEquals("", vm.transactionsSearchQuery)
        assertEquals("all", vm.transactionsStatusFilter)
        assertEquals("all", vm.transactionsDatePreset)
        assertNull(vm.transactionsSelectedAccountIds)
    }

    // -------------------------------------------------------------------------
    // 9.15 Stored-selection pruning (+ the 9.13 explicit-empty handoff)
    // -------------------------------------------------------------------------

    /** A fake delivering a scripted accounts-payload sequence and counting stream loads. */
    private class PruningFakeApiClient(val payloads: List<AccountsData>) : ApiClient() {
        var payloadIndex = 0
        var transactionsCalls = 0
        override suspend fun getAccounts(): AccountsData? = payloads.getOrNull(payloadIndex++)
        override suspend fun getTransactions(
            accountIds: List<Long>?,
            dateFrom: String?,
            dateTo: String?,
            status: String?,
            search: String?,
            cursor: String?,
            zone: String?,
        ): TransactionsResponse? {
            // A prune reload fetches the main stream AND the zone=upcoming
            // companion (two calls per load) — count the MAIN stream only.
            if (zone == null) transactionsCalls++
            return null
        }
    }

    @Test
    fun stored_selection_prunes_stale_ids_and_keeps_survivors() = runTest(testDispatcher) {
        val fake = PruningFakeApiClient(
            listOf(
                accountsFixture(accountFixture(1L), accountFixture(2L)), // full set
                accountsFixture(accountFixture(2L)), // account 1 deleted
                accountsFixture(accountFixture(2L)), // stable refresh
            ),
        )
        val vm = AppViewModel(apiClient = fake)
        vm.transactionsSelectedAccountIds = setOf(1L, 2L)

        vm.refreshAccounts()
        advanceUntilIdle()
        assertEquals(setOf(1L, 2L), vm.transactionsSelectedAccountIds, "all ids exist — nothing pruned")
        assertEquals(0, fake.transactionsCalls, "no prune — no reload")

        vm.refreshAccounts()
        advanceUntilIdle()
        assertEquals(setOf(2L), vm.transactionsSelectedAccountIds, "the stale id is pruned, the survivor kept")
        assertEquals(1, fake.transactionsCalls, "the prune reloads the stream so the list matches the pill")

        vm.refreshAccounts()
        advanceUntilIdle()
        assertEquals(setOf(2L), vm.transactionsSelectedAccountIds)
        assertEquals(1, fake.transactionsCalls, "a stable selection never reloads")
    }

    @Test
    fun total_selection_loss_yields_the_explicit_empty_selection() = runTest(testDispatcher) {
        val fake = PruningFakeApiClient(
            listOf(
                accountsFixture(accountFixture(1L)),
                accountsFixture(), // every selected account gone
            ),
        )
        val vm = AppViewModel(apiClient = fake)
        vm.transactionsSelectedAccountIds = setOf(1L)

        vm.refreshAccounts()
        advanceUntilIdle()
        assertEquals(setOf(1L), vm.transactionsSelectedAccountIds)

        vm.refreshAccounts()
        advanceUntilIdle()
        assertEquals(emptySet(), vm.transactionsSelectedAccountIds, "total loss → the explicit empty selection (9.13's 'No accounts selected' presentation), never a silent reset to all")
    }

    @Test
    fun null_selection_is_computed_and_never_pruned() = runTest(testDispatcher) {
        val fake = PruningFakeApiClient(listOf(accountsFixture(accountFixture(1L))))
        val vm = AppViewModel(apiClient = fake)

        vm.refreshAccounts()
        advanceUntilIdle()
        assertNull(vm.transactionsSelectedAccountIds, "the default (null) selection is derived from the live payload — it can never go stale")
    }

    // -------------------------------------------------------------------------
    // 6.5 Running balance
    // -------------------------------------------------------------------------

    private val today = "2026-11-27"

    private fun accountFixture(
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

    private fun txFixture(
        id: Long,
        accountId: Long,
        date: String,
        amount: String,
        currency: String = "EUR",
        credit: Boolean = false,
        status: String = "BOOK",
        anchor: String? = null,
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
        balanceAfterTransaction = anchor,
    )

    @Test
    fun running_balance_projects_backwards_per_currency_booked_only() {
        val accounts = accountsFixture(
            accountFixture(1L, "EUR", "1000.00"),
            accountFixture(2L, "USD", "500.00"),
        )
        val stream = listOf(
            txFixture(10L, 1L, today, "100.00"),
            txFixture(11L, 2L, today, "40.00", currency = "USD", status = "PDNG"),
            txFixture(12L, 2L, "2026-11-26", "50.00", currency = "USD"),
            txFixture(13L, 1L, "2026-11-25", "20.00", credit = true),
        )
        val result = TransactionsLogic.computeRunningBalances(
            dateHeaders = listOf(today, "2026-11-26", "2026-11-25"),
            allTransactions = stream,
            accountsData = accounts,
            selectedAccountIds = null,
            searchQuery = "",
            datePreset = "all",
            dateFrom = null,
            dateTo = null,
            todayStr = today,
        )

        // End-of-day, per currency, never combined: the today figure IS the
        // current balance and the pending row is never factored in.
        assertEquals(mapOf("EUR" to 1000.0, "USD" to 500.0), result[today]!!.balances)
        // 26 Nov: today's booked debit reverses (+100 EUR); the pending USD
        // row leaves no trace (booked-only).
        assertEquals(mapOf("EUR" to 1100.0, "USD" to 500.0), result["2026-11-26"]!!.balances)
        // 25 Nov: 26 Nov's USD debit reverses too; the 25 Nov credit is
        // already inside the current balance.
        assertEquals(mapOf("EUR" to 1100.0, "USD" to 550.0), result["2026-11-25"]!!.balances)
    }

    @Test
    fun running_balance_today_figure_matches_dashboard_hero_on_live_set() {
        val accounts = accountsFixture(
            accountFixture(1L, "EUR", "1000.00"),
            accountFixture(2L, "USD", "500.00"),
        )
        val stream = listOf(
            // A row-level anchor from earlier today must not displace the
            // hero figure (the hero is the primary trust figure).
            txFixture(10L, 1L, today, "100.00", anchor = "890.00"),
        )
        val result = TransactionsLogic.computeRunningBalances(
            dateHeaders = listOf(today),
            allTransactions = stream,
            accountsData = accounts,
            selectedAccountIds = null,
            searchQuery = "",
            datePreset = "all",
            dateFrom = null,
            dateTo = null,
            todayStr = today,
        ).getValue(today)!!

        // The hero sums the live accounts' balance_amount per currency.
        val hero = accounts.banks.flatMap { it.accounts }
            .filter { it.inConsent == 1L && it.balanceAmount != null }
            .groupBy { it.balanceCurrency ?: it.currency }
            .mapValues { (_, accs) -> accs.sumOf { it.balanceAmount!!.toDouble() } }
        assertEquals(hero, result.balances)
        assertEquals(mapOf("EUR" to 1000.0, "USD" to 500.0), result.balances)
    }

    @Test
    fun running_balance_skips_accounts_without_balance_data() {
        val accounts = accountsFixture(
            accountFixture(1L, "EUR", "1000.00"),
            accountFixture(2L, "CHF", null),
        )
        val result = TransactionsLogic.computeRunningBalances(
            dateHeaders = listOf(today),
            allTransactions = listOf(txFixture(10L, 2L, today, "75.00", currency = "CHF")),
            accountsData = accounts,
            selectedAccountIds = null,
            searchQuery = "",
            datePreset = "all",
            dateFrom = null,
            dateTo = null,
            todayStr = today,
        )
        // No fabricated "0.00 CHF" subtotal — the same population the hero sums.
        assertEquals(mapOf("EUR" to 1000.0), result[today]!!.balances)
    }

    @Test
    fun running_balance_suppressed_under_active_search() {
        val accounts = accountsFixture(accountFixture(1L, "EUR", "1000.00"))
        val result = TransactionsLogic.computeRunningBalances(
            dateHeaders = listOf(today),
            allTransactions = listOf(txFixture(10L, 1L, today, "100.00")),
            accountsData = accounts,
            selectedAccountIds = null,
            searchQuery = "groceries",
            datePreset = "all",
            dateFrom = null,
            dateTo = null,
            todayStr = today,
        )
        assertNull(result[today])
    }

    @Test
    fun running_balance_projects_within_windowed_presets_and_suppresses_closed_ranges() {
        val accounts = accountsFixture(accountFixture(1L, "EUR", "1000.00"))
        val stream = listOf(txFixture(10L, 1L, today, "100.00"))

        // Windowed presets ("7d"/"30d"/"month") project within their window —
        // the filter-class partition: the preset's lower bound is the
        // generalized earliest-loaded-row cutoff, exactly the hoover rule.
        for (preset in listOf("7d", "30d", "month")) {
            val result = TransactionsLogic.computeRunningBalances(
                dateHeaders = listOf(today),
                allTransactions = stream,
                accountsData = accounts,
                selectedAccountIds = null,
                searchQuery = "",
                datePreset = preset,
                dateFrom = null,
                dateTo = null,
                todayStr = today,
            )
            assertEquals(
                mapOf("EUR" to 1000.0),
                result[today]!!.balances,
                "windowed preset '$preset' must project the figure",
            )
        }

        // An explicit upper bound before today closes the range: the present
        // is excluded, contiguity from now is broken → date-only.
        val bounded = TransactionsLogic.computeRunningBalances(
            dateHeaders = listOf(today),
            allTransactions = stream,
            accountsData = accounts,
            selectedAccountIds = null,
            searchQuery = "",
            datePreset = "all",
            dateFrom = null,
            dateTo = "2026-11-20",
            todayStr = today,
        )
        assertNull(bounded[today])

        // A custom range whose date_to IS today includes the present, is
        // contiguous from now, and projects within its bounds.
        val rangeEndingToday = TransactionsLogic.computeRunningBalances(
            dateHeaders = listOf(today),
            allTransactions = stream,
            accountsData = accounts,
            selectedAccountIds = null,
            searchQuery = "",
            datePreset = "custom",
            dateFrom = "2026-11-20",
            dateTo = today,
            todayStr = today,
        )
        assertEquals(mapOf("EUR" to 1000.0), rangeEndingToday[today]!!.balances)

        // The open-ended "today" preset qualifies.
        val openEnded = TransactionsLogic.computeRunningBalances(
            dateHeaders = listOf(today),
            allTransactions = stream,
            accountsData = accounts,
            selectedAccountIds = null,
            searchQuery = "",
            datePreset = "today",
            dateFrom = today,
            dateTo = today,
            todayStr = today,
        )
        assertEquals(mapOf("EUR" to 1000.0), openEnded[today]!!.balances)
    }

    @Test
    fun running_balance_closed_range_yields_to_bank_anchors() {
        val accounts = accountsFixture(accountFixture(1L, "EUR", "1000.00"))
        val stream = listOf(
            txFixture(10L, 1L, today, "100.00"),
            // The bank's exact figure on the range's latest row.
            txFixture(11L, 1L, "2026-11-26", "50.00", credit = true, anchor = "1050.00"),
            txFixture(12L, 1L, "2026-11-25", "20.00"),
        )
        val result = TransactionsLogic.computeRunningBalances(
            dateHeaders = listOf("2026-11-26", "2026-11-25"),
            allTransactions = stream,
            accountsData = accounts,
            selectedAccountIds = null,
            searchQuery = "",
            datePreset = "custom",
            dateFrom = "2026-11-01",
            dateTo = "2026-11-26",
            todayStr = today,
        )
        // Anchored day: the bank's own end-of-day figure, not a guess.
        assertEquals(mapOf("EUR" to 1050.0), result["2026-11-26"]!!.balances)
        // Older day inside the closed range projects backward from the
        // anchor (the 26 Nov credit reverses).
        assertEquals(mapOf("EUR" to 1000.0), result["2026-11-25"]!!.balances)
    }

    @Test
    fun running_balance_suppressed_below_hoover_boundary() {
        val accounts = accountsFixture(accountFixture(1L, "EUR", "1000.00"))
        val stream = listOf(
            txFixture(10L, 1L, today, "100.00"),
            txFixture(11L, 1L, "2026-11-25", "20.00"),
        )
        val result = TransactionsLogic.computeRunningBalances(
            dateHeaders = listOf(today, "2026-11-25", "2026-11-24"),
            allTransactions = stream,
            accountsData = accounts,
            selectedAccountIds = null,
            searchQuery = "",
            datePreset = "all",
            dateFrom = null,
            dateTo = null,
            todayStr = today,
        )
        // At the boundary (earliest synced booking date) the figure renders…
        assertEquals(mapOf("EUR" to 1100.0), result["2026-11-25"]!!.balances)
        // …below it the projection would lie about a past the bank never served.
        assertNull(result["2026-11-24"])
    }

    @Test
    fun running_balance_projects_for_single_account_and_bank_selections() {
        // Account/bank filters NEVER suppress (§6.1.14 filter partition): the
        // selection's loaded history is whole, so a single account projects
        // its own balance and a bank group projects the total held at that
        // bank — backward per day exactly as in the global view.
        val accounts = accountsFixture(
            accountFixture(1L, "EUR", "1000.00"),
            accountFixture(2L, "EUR", "250.00"),
        )
        val stream = listOf(
            txFixture(10L, 1L, today, "100.00"),
            txFixture(11L, 2L, today, "50.00"),
            txFixture(12L, 1L, "2026-11-25", "20.00"),
        )
        val headers = listOf(today, "2026-11-25")

        // Single account → its own balance, projected over its own history.
        val single = TransactionsLogic.computeRunningBalances(
            dateHeaders = headers,
            allTransactions = stream,
            accountsData = accounts,
            selectedAccountIds = setOf(1L),
            searchQuery = "",
            datePreset = "all",
            dateFrom = null,
            dateTo = null,
            todayStr = today,
        )
        assertEquals(mapOf("EUR" to 1000.0), single[today]!!.balances)
        // Backward: current 1000 minus the selected account's txs after
        // 11-25 (today's -100) = 1100.
        assertEquals(mapOf("EUR" to 1100.0), single["2026-11-25"]!!.balances)

        // Bank group (both accounts) → the total held at that bank.
        val bank = TransactionsLogic.computeRunningBalances(
            dateHeaders = headers,
            allTransactions = stream,
            accountsData = accounts,
            selectedAccountIds = setOf(1L, 2L),
            searchQuery = "",
            datePreset = "all",
            dateFrom = null,
            dateTo = null,
            todayStr = today,
        )
        assertEquals(mapOf("EUR" to 1250.0), bank[today]!!.balances)
        assertEquals(mapOf("EUR" to 1400.0), bank["2026-11-25"]!!.balances)
    }

    @Test
    fun running_balance_balance_after_transaction_anchors_projection() {
        val accounts = accountsFixture(accountFixture(1L, "EUR", "1000.00"))
        val stream = listOf(
            txFixture(10L, 1L, today, "100.00"),
            // 26 Nov's latest row carries the bank's exact figure — it snaps
            // the projection for that day instead of the back-derived 1100.
            txFixture(11L, 1L, "2026-11-26", "50.00", credit = true, anchor = "1050.00"),
        )
        val result = TransactionsLogic.computeRunningBalances(
            dateHeaders = listOf(today, "2026-11-26"),
            allTransactions = stream,
            accountsData = accounts,
            selectedAccountIds = null,
            searchQuery = "",
            datePreset = "all",
            dateFrom = null,
            dateTo = null,
            todayStr = today,
        )
        assertEquals(mapOf("EUR" to 1000.0), result[today]!!.balances)
        assertEquals(mapOf("EUR" to 1050.0), result["2026-11-26"]!!.balances)
    }

    @Test
    fun running_balance_mixed_set_carries_glyph_and_local_copy_amounts() {
        val accounts = accountsFixture(
            accountFixture(1L, "EUR", "1000.00", inConsent = 1L),
            accountFixture(3L, "EUR", "1250.00", inConsent = 0L),
        )
        val result = TransactionsLogic.computeRunningBalances(
            dateHeaders = listOf(today),
            allTransactions = listOf(txFixture(10L, 1L, today, "100.00")),
            accountsData = accounts,
            selectedAccountIds = setOf(1L, 3L),
            searchQuery = "",
            datePreset = "all",
            dateFrom = null,
            dateTo = null,
            todayStr = today,
        )[today]!!

        assertTrue(result.isMixedSet)
        assertFalse(result.isPureLocal)
        assertTrue(TransactionsLogic.shouldShowMixedSetGlyph(result))
        assertFalse(TransactionsLogic.runningBalanceFiguresMuted(result))
        assertEquals(mapOf("EUR" to 2250.0), result.balances)
        assertEquals(mapOf("EUR" to 1250.0), result.localCopyBalances)
        assertEquals(
            "Includes local-copy balances: 1,250.00 EUR",
            TransactionsLogic.mixedSetTooltipText(result.localCopyBalances),
        )
    }

    @Test
    fun running_balance_pure_local_selection_is_muted_and_glyph_free() {
        val accounts = accountsFixture(
            accountFixture(1L, "EUR", "1000.00", inConsent = 1L),
            accountFixture(3L, "EUR", "1250.00", inConsent = 0L),
        )
        val result = TransactionsLogic.computeRunningBalances(
            dateHeaders = listOf(today),
            allTransactions = listOf(txFixture(11L, 3L, today, "250.00")),
            accountsData = accounts,
            selectedAccountIds = setOf(3L),
            searchQuery = "",
            datePreset = "all",
            dateFrom = null,
            dateTo = null,
            todayStr = today,
        )[today]!!

        assertTrue(result.isPureLocal)
        assertFalse(result.isMixedSet)
        assertFalse(TransactionsLogic.shouldShowMixedSetGlyph(result))
        assertTrue(TransactionsLogic.runningBalanceFiguresMuted(result))
        assertEquals(mapOf("EUR" to 1250.0), result.balances)
    }

    @Test
    fun running_balance_glyph_hidden_on_live_only_set() {
        val accounts = accountsFixture(
            accountFixture(1L, "EUR", "1000.00"),
            accountFixture(2L, "EUR", "300.00"),
        )
        val result = TransactionsLogic.computeRunningBalances(
            dateHeaders = listOf(today),
            allTransactions = emptyList(),
            accountsData = accounts,
            selectedAccountIds = null,
            searchQuery = "",
            datePreset = "all",
            dateFrom = null,
            dateTo = null,
            todayStr = today,
        )[today]!!

        assertFalse(result.isMixedSet)
        assertFalse(result.isPureLocal)
        assertFalse(TransactionsLogic.shouldShowMixedSetGlyph(result))
        assertFalse(TransactionsLogic.shouldShowMixedSetGlyph(null))
        assertTrue(result.localCopyBalances.isEmpty())
    }

    @Test
    fun running_balance_figures_format_english_uk_with_grouping() {
        assertEquals("1,250.00", TransactionsLogic.formatProjectedAmount(1250.0))
        assertEquals("0.00", TransactionsLogic.formatProjectedAmount(0.0))
        assertEquals("-12.50", TransactionsLogic.formatProjectedAmount(-12.5))
        assertEquals("1,234,567.89", TransactionsLogic.formatProjectedAmount(1234567.891))
        assertEquals("1,000.00", TransactionsLogic.formatProjectedAmount(999.999))
        assertEquals("1,000.00 EUR", TransactionsLogic.formatRunningBalanceLine(1000.0, "EUR"))
    }

    @Test
    fun running_balance_tooltip_names_each_currency_in_order() {
        assertEquals(
            "Includes local-copy balances: 1,250.00 EUR · 300.00 USD",
            TransactionsLogic.mixedSetTooltipText(mapOf("USD" to 300.0, "EUR" to 1250.0)),
        )
        assertEquals(
            "Includes local-copy balances",
            TransactionsLogic.mixedSetTooltipText(emptyMap()),
        )
    }

    // -------------------------------------------------------------------------
    // 6.6 Scroll affordances & paging UX
    // -------------------------------------------------------------------------

    @Test
    fun prefetch_triggers_within_buffer_of_loaded_end() {
        // Last visible row 5 rows from the end (exactly at the buffer) fires.
        assertTrue(
            TransactionsLogic.shouldTriggerPrefetch(
                lastVisibleItemIndex = 45,
                contentRowCount = 50,
                hasNextCursor = true,
                isPaging = false,
                isInitialLoading = false,
            ),
        )
        // Beyond the buffer (10 rows of margin) does not.
        assertFalse(
            TransactionsLogic.shouldTriggerPrefetch(
                lastVisibleItemIndex = 40,
                contentRowCount = 50,
                hasNextCursor = true,
                isPaging = false,
                isInitialLoading = false,
            ),
        )
    }

    @Test
    fun prefetch_suppressed_without_cursor_or_during_loads() {
        // No next window.
        assertFalse(
            TransactionsLogic.shouldTriggerPrefetch(
                lastVisibleItemIndex = 49,
                contentRowCount = 50,
                hasNextCursor = false,
                isPaging = false,
                isInitialLoading = false,
            ),
        )
        // A paging window already in flight.
        assertFalse(
            TransactionsLogic.shouldTriggerPrefetch(
                lastVisibleItemIndex = 49,
                contentRowCount = 50,
                hasNextCursor = true,
                isPaging = true,
                isInitialLoading = false,
            ),
        )
        // The initial load still running.
        assertFalse(
            TransactionsLogic.shouldTriggerPrefetch(
                lastVisibleItemIndex = 49,
                contentRowCount = 50,
                hasNextCursor = true,
                isPaging = false,
                isInitialLoading = true,
            ),
        )
        // An empty list never fires.
        assertFalse(
            TransactionsLogic.shouldTriggerPrefetch(
                lastVisibleItemIndex = 0,
                contentRowCount = 0,
                hasNextCursor = true,
                isPaging = false,
                isInitialLoading = false,
            ),
        )
    }

    @Test
    fun end_of_stream_stamp_only_when_cursor_exhausted_and_rows_exist() {
        // Confirmed exhausted, not loading, with rows: the stamp renders.
        assertTrue(
            TransactionsLogic.shouldShowEndOfStreamStamp(
                nextCursor = null,
                isInitialLoading = false,
                isPaging = false,
                totalCount = 120,
            ),
        )
        // A remaining window keeps it hidden.
        assertFalse(
            TransactionsLogic.shouldShowEndOfStreamStamp(
                nextCursor = "opaque-cursor",
                isInitialLoading = false,
                isPaging = false,
                totalCount = 120,
            ),
        )
        // Empty result: no stamp (an empty state renders instead).
        assertFalse(
            TransactionsLogic.shouldShowEndOfStreamStamp(
                nextCursor = null,
                isInitialLoading = false,
                isPaging = false,
                totalCount = 0,
            ),
        )
    }

    @Test
    fun end_of_list_affordance_is_structurally_exclusive() {
        // A paging window in flight → the loader, never the stamp.
        assertEquals(
            TransactionsLogic.EndOfListAffordance.Loader,
            TransactionsLogic.endOfListAffordance(
                nextCursor = null,
                isInitialLoading = false,
                isPaging = true,
                totalCount = 10,
            ),
        )
        // Cursor exhausted, idle, rows exist → the stamp.
        assertEquals(
            TransactionsLogic.EndOfListAffordance.Stamp,
            TransactionsLogic.endOfListAffordance(
                nextCursor = null,
                isInitialLoading = false,
                isPaging = false,
                totalCount = 10,
            ),
        )
        // Windows remain, idle → nothing (the loader mounts only while paging).
        assertEquals(
            TransactionsLogic.EndOfListAffordance.None,
            TransactionsLogic.endOfListAffordance(
                nextCursor = "opaque-cursor",
                isInitialLoading = false,
                isPaging = false,
                totalCount = 10,
            ),
        )
    }

    @Test
    fun stamp_text_carries_verified_count() {
        assertEquals(
            "50 transactions",
            TransactionsLogic.formatEndOfStreamStamp(50),
        )
        assertEquals(
            "1 transaction",
            TransactionsLogic.formatEndOfStreamStamp(1),
        )
    }

    @Test
    fun today_pill_hidden_while_anchor_visible_shown_once_scrolled_past() {
        // The amended threshold (9.3 finding): the pill appears as soon as
        // the today anchor leaves the visible window — no 1.5-viewport
        // dead zone. The visible window spans firstVisible..lastVisible.
        // Anchor inside the visible window: hidden.
        assertEquals(
            TransactionsLogic.TodayPillState(
                visible = false,
                direction = TransactionsLogic.TodayPillDirection.Up,
            ),
            TransactionsLogic.evaluateTodayPillState(
                todayIndex = 30,
                firstVisibleItemIndex = 28,
                lastVisibleItemIndex = 40,
            ),
        )
        // Anchor just above the window (scrolled past today): visible, arrow UP toward today.
        assertEquals(
            TransactionsLogic.TodayPillState(
                visible = true,
                direction = TransactionsLogic.TodayPillDirection.Up,
            ),
            TransactionsLogic.evaluateTodayPillState(
                todayIndex = 30,
                firstVisibleItemIndex = 31,
                lastVisibleItemIndex = 43,
            ),
        )
        // Scrolled into the future zone (anchor below the window): visible, arrow DOWN toward today.
        assertEquals(
            TransactionsLogic.TodayPillState(
                visible = true,
                direction = TransactionsLogic.TodayPillDirection.Down,
            ),
            TransactionsLogic.evaluateTodayPillState(
                todayIndex = 30,
                firstVisibleItemIndex = 5,
                lastVisibleItemIndex = 17,
            ),
        )
        // No today anchor resolved: never visible.
        assertEquals(
            TransactionsLogic.TodayPillState(
                visible = false,
                direction = TransactionsLogic.TodayPillDirection.Up,
            ),
            TransactionsLogic.evaluateTodayPillState(
                todayIndex = -1,
                firstVisibleItemIndex = 100,
                lastVisibleItemIndex = 112,
            ),
        )
    }

    @Test
    fun today_anchor_index_accounts_for_future_zone_and_group_sizes() {
        // Future zone occupies items 0..4; the divider is 5; settled rows start at 6.
        // With groups [3, 4] and today in group 1 (index 1): the anchor is
        // 6 + (1 header + 3 rows of group 0) = the "Today" header itself.
        assertEquals(
            10,
            TransactionsLogic.todayAnchorItemIndex(
                settledStartIndex = 6,
                groupSizes = listOf(3, 4),
                todayGroupIndex = 1,
            ),
        )
        // Today group index out of range → the top of the settled stream.
        assertEquals(
            6,
            TransactionsLogic.todayAnchorItemIndex(
                settledStartIndex = 6,
                groupSizes = listOf(3, 4),
                todayGroupIndex = -1,
            ),
        )
        // Today in the first group: the anchor is the first settled item.
        assertEquals(
            6,
            TransactionsLogic.todayAnchorItemIndex(
                settledStartIndex = 6,
                groupSizes = listOf(3, 4),
                todayGroupIndex = 0,
            ),
        )
    }
}
