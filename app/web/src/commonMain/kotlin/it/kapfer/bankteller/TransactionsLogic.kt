package it.kapfer.bankteller

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import it.kapfer.bankteller.ui.theme.BankTellerColors
import kotlin.math.roundToLong

/**
 * Pure functions governing transaction presentation, fallback chains,
 * metadata segment omission (§6.2.1), amount formatting/coloring (§6.1.10),
 * and timeline structure (§6.1.16).
 */
object TransactionsLogic {

    /**
     * Fallback headline chain per transaction-overview spec delta:
     * 1. counterpartyName (creditor/debtor name)
     * 2. counterpartyIban (the full unmasked IBAN the API ships)
     * 3. remittanceInformation (first line/element)
     * 4. "Transaction" fallback
     *
     * The bank transaction code is deliberately absent (transaction-sync
     * ruling (g)): it is technical matching data, not a user-facing label.
     */
    fun transactionHeadline(
        counterpartyName: String?,
        counterpartyIban: String?,
        remittanceInformation: List<String>?,
    ): String {
        if (!counterpartyName.isNullOrBlank()) return counterpartyName.trim()
        if (!counterpartyIban.isNullOrBlank()) return counterpartyIban.trim()
        val remittance = remittanceInformation?.firstOrNull()?.trim()
        if (!remittance.isNullOrBlank()) return remittance
        return "Transaction"
    }

    /**
     * Checks if the remittance information was used as the headline.
     * When true, remittance must be omitted from the metadata subline (§6.2.1).
     */
    fun headlineUsedRemittance(
        counterpartyName: String?,
        counterpartyIban: String?,
        remittanceInformation: List<String>?,
    ): Boolean {
        return counterpartyName.isNullOrBlank() &&
            counterpartyIban.isNullOrBlank() &&
            !remittanceInformation?.firstOrNull().isNullOrBlank()
    }

    /**
     * Metadata subline with clean segment omission (§6.2.1):
     * Segments: [remittance excerpt (if not in headline), account name].
     * The date is deliberately absent — the row already sits under a
     * date-section header, so a redundant date segment is dropped.
     * Blank/absent segments omit cleanly without dangling separators.
     */
    fun metadataSubline(
        remittanceInformation: List<String>?,
        accountName: String?,
        headlineUsedRemittance: Boolean,
    ): String {
        val segments = mutableListOf<String>()

        if (!headlineUsedRemittance) {
            val rem = remittanceInformation?.firstOrNull()?.trim()
            if (!rem.isNullOrBlank()) {
                segments.add(rem)
            }
        }

        if (!accountName.isNullOrBlank()) {
            segments.add(accountName.trim())
        }

        return segments.joinToString(" · ")
    }

    /**
     * Resolves credit vs debit:
     * "CRDT" indicator or positive amount = credit.
     * "DBIT" indicator or negative amount = debit.
     */
    fun isCredit(creditDebitIndicator: String?, amount: String): Boolean {
        if (creditDebitIndicator.equals("CRDT", ignoreCase = true)) return true
        if (creditDebitIndicator.equals("DBIT", ignoreCase = true)) return false
        val cleanAmount = amount.trim()
        if (cleanAmount.startsWith("+")) return true
        if (cleanAmount.startsWith("-")) return false
        val num = cleanAmount.toDoubleOrNull() ?: return false
        return num > 0
    }

    /**
     * Checks if transaction is pending (§6.1.12).
     */
    fun isPending(status: String): Boolean {
        return status.equals("PDNG", ignoreCase = true) ||
            status.equals("PENDING", ignoreCase = true) ||
            status.equals("SCHD", ignoreCase = true)
    }

    /**
     * Dynamic counterparty role label (transaction-sync ruling (h)): a
     * credit's counterparty is the **Sender** (money in), a debit's is the
     * **Receiver** (money out). "Counterparty" never reaches user-facing
     * copy.
     */
    fun counterpartyRoleLabel(isCredit: Boolean): String = if (isCredit) "Sender" else "Receiver"

    /**
     * Formats amount text with explicit sign (+ for credit, - for debit).
     * When [localeTag] is supplied the figure follows the shared locale
     * formatter ([formatAmountForLocale] — the Dashboard precedent: locale
     * digit grouping/decimal separators, ISO currency-code suffix, never a
     * locale symbol). Omitting it keeps the raw stored figure (the pure
     * sign-convention contract pinned by tests).
     */
    fun formatAmountText(
        amount: String,
        currency: String,
        isCredit: Boolean,
        localeTag: String? = null,
    ): String {
        val cleanAmount = amount.trim().removePrefix("+").removePrefix("-").trim()
        val sign = if (isCredit) "+" else "-"
        val figure = if (localeTag != null) {
            formatAmountForLocale(cleanAmount, currency, localeTag)
        } else {
            "$cleanAmount $currency"
        }
        return "$sign$figure"
    }

    /**
     * Amount color mapping (§6.1.10, §6.1.12, §6.1.15):
     * - Pending / Local copy: muted onSurfaceVariant
     * - Booked credit: emerald
     * - Booked debit: onSurface (NEVER danger/red!)
     */
    fun amountColor(
        isCredit: Boolean,
        isPending: Boolean,
        isLocalCopy: Boolean,
        colors: BankTellerColors,
        colorScheme: ColorScheme,
    ): Color {
        return when {
            isPending || isLocalCopy -> colorScheme.onSurfaceVariant
            isCredit -> colors.emerald
            else -> colorScheme.onSurface
        }
    }

    /**
     * Label for the Upcoming Horizon Divider (§6.1.16).
     * - When viewed from present side: "N upcoming transaction(s) · provisional"
     * - When scrolled into future zone: "Present timeline begins below"
     */
    fun upcomingHorizonDividerLabel(upcomingCount: Int, isLookingFromPresent: Boolean): String {
        return if (isLookingFromPresent) {
            val suffix = if (upcomingCount == 1) "transaction" else "transactions"
            "$upcomingCount upcoming $suffix · provisional"
        } else {
            "Present timeline begins below"
        }
    }

    /**
     * Formats a date label for the timeline section headers (transaction-sync
     * ruling (j) — universal localization): "Today"/"Yesterday" stay as the
     * established header words; every other date renders in the user's
     * locale, long form where the header has room ("15 September 2026" /
     * "15. September 2026"). Internal grouping/comparison remains raw ISO —
     * only the rendered label is localized.
     */
    fun formatTimelineDateLabel(
        dateStr: String?,
        todayStr: String,
        yesterdayStr: String,
        localeTag: String,
    ): String {
        if (dateStr.isNullOrBlank()) return "Undated"
        if (dateStr == todayStr) return "Today"
        if (dateStr == yesterdayStr) return "Yesterday"
        return formatIsoDateLong(dateStr, localeTag)
    }

    /**
     * Long-form locale date for a raw "YYYY-MM-DD" ISO day — the header /
     * drawer form ("15 September 2026" en-GB, "15. September 2026" de-AT).
     * Unparseable input degrades to the friendly short form, never a
     * fabricated date.
     */
    fun formatIsoDateLong(isoDate: String?, localeTag: String): String {
        if (isoDate.isNullOrBlank()) return ""
        val millis = isoDateToEpochMillisUtc(isoDate) ?: return formatIsoDateFriendly(isoDate)
        return formatDateLongForLocale(millis, localeTag) ?: formatIsoDateFriendly(isoDate)
    }

    /**
     * Short-form locale date for a raw ISO day — the cramped pill/chip form
     * (the active-filter strip). Same degradation contract as
     * [formatIsoDateLong].
     */
    fun formatIsoDateShort(isoDate: String?, localeTag: String): String {
        if (isoDate.isNullOrBlank()) return ""
        val millis = isoDateToEpochMillisUtc(isoDate) ?: return formatIsoDateFriendly(isoDate)
        return formatDateForLocale(millis, localeTag) ?: formatIsoDateFriendly(isoDate)
    }

    /**
     * Inverse of [epochMillisToIsoDate] (UTC midnight): "YYYY-MM-DD" to epoch
     * milliseconds. Pure calendar arithmetic (Howard Hinnant's days-from-civil)
     * so localization never depends on a parser's timestamp shape. Returns
     * null for malformed input.
     */
    fun isoDateToEpochMillisUtc(isoDate: String): Long? {
        val parts = isoDate.split("-")
        if (parts.size != 3) return null
        val year = parts[0].toIntOrNull() ?: return null
        val month = parts[1].toIntOrNull() ?: return null
        val day = parts[2].toIntOrNull() ?: return null
        if (month !in 1..12 || day !in 1..31) return null
        val y = if (month <= 2) year - 1 else year
        val era = (if (y >= 0) y else y - 399) / 400
        val yoe = y - era * 400
        val mp = (month + 9) % 12
        val doy = (153 * mp + 2) / 5 + day - 1
        val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
        val days = era * 146097L + doe - 719468L
        return days * 86_400_000L
    }

    /**
     * Seed pair for the custom-range picker's edit-in-place rule (ruling (f),
     * review defect 9.16): with a custom preset already active the dialog opens
     * on the stored range, otherwise it starts empty.
     *
     * The end seed exists ONLY when the start parsed successfully — M3's
     * `setSelection` rejects an end date without a start date, so a half-open
     * stored range must collapse to no selection rather than a rejected one.
     * Either ISO side that is malformed or missing maps to null.
     *
     * @return (start millis, end millis) in UTC-midnight epoch milliseconds, or
     *   (null, null) when the dialog must open empty.
     */
    fun initialDateRangeSelection(
        customRangeActive: Boolean,
        fromIso: String?,
        toIso: String?,
    ): Pair<Long?, Long?> {
        if (!customRangeActive) return null to null
        val start = fromIso?.let { isoDateToEpochMillisUtc(it) }
        if (start == null) return null to null
        val end = toIso?.let { isoDateToEpochMillisUtc(it) }
        return start to end
    }

    /**
     * Converts "YYYY-MM-DD" to "DD Mon YYYY".
     */
    fun formatIsoDateFriendly(isoDate: String): String {
        val parts = isoDate.split("-")
        if (parts.size != 3) return isoDate
        val year = parts[0]
        val month = parts[1].toIntOrNull() ?: return isoDate
        val day = parts[2].toIntOrNull() ?: return isoDate
        val monthNames = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")
        val monthStr = if (month in 1..12) monthNames[month - 1] else parts[1]
        return "$day $monthStr $year"
    }

    /**
     * Checks if account filter is active (not default live working set).
     *
     * Review B5 residual: a NULL stored selection with accounts loaded but
     * NONE live (every account a local copy) computes to the EXPLICIT EMPTY
     * selection — the request signals it (9.13 contract) and the filter
     * reads active, so the pill ("0 accounts"), the unchecked picker, and
     * the empty-selection panel tell one story. With no accounts at all the
     * deck is not the surface (state matrix: connect-a-bank), and while the
     * accounts payload is still unloaded the filter never claims active.
     */
    fun isAccountFilterActive(
        selectedIds: Set<Long>?,
        accountsData: AccountsData?,
    ): Boolean {
        val allAccounts = accountsData?.banks?.flatMap { it.accounts }
            ?: return selectedIds != null
        if (selectedIds != null) {
            // An explicitly EMPTY selection is always an active filter (task
            // 9.13): unchecking every account is a deliberate state — the
            // pill reads "0 accounts" even when the computed default is also
            // empty (the all-local-copy corner, review B5).
            if (selectedIds.isEmpty()) return true
            val liveIds = allAccounts.filter { it.inConsent == 1L }.map { it.id }.toSet()
            return selectedIds != liveIds
        }
        val liveIds = allAccounts.filter { it.inConsent == 1L }.map { it.id }.toSet()
        return allAccounts.isNotEmpty() && liveIds.isEmpty()
    }

    /**
     * Data holder for running balance header calculations (§6.1.14, §6.1.15).
     */
    data class RunningBalanceResult(
        val balances: Map<String, Double>,
        val isMixedSet: Boolean,
        val localCopyBalances: Map<String, Double>,
        val isPureLocal: Boolean,
    )

    /**
     * Computes running balance projections for date section headers (§6.1.14, §6.1.15).
     *
     * Backward projection per currency (booked rows only — pending is never
     * factored in): current balance minus the booked transactions after that
     * day, stacked per currency and never combined across currencies.
     *
     * Suppression is PARTITIONED BY FILTER CLASS (§6.1.14 post-implementation
     * user ruling) — the original "unfiltered working set only" gate
     * conflated account selection with history truncation:
     * - **account/bank filters never suppress**: the windowed stream loads the
     *   selected accounts' rows contiguously from now, so the projection over
     *   the selection is exact. A single-account view shows that account's
     *   balance; a bank group's selection shows the total held at that bank.
     *   The local-copy cases of §6.1.15 (mixed → info glyph, pure-local →
     *   `onSurfaceVariant`) are handled the same as before.
     * - **open-ended date presets** (blank/"all"/"today", and the windowed
     *   "7d"/"30d"/"month") project within their window: the preset's lower
     *   bound is the generalized earliest-loaded-row cutoff ([earliestDate]),
     *   exactly the hoover boundary's rule — headers below it render
     *   date-only.
     * - **active search suppresses** (the visible rows are a semantic subset —
     *   a tally of matching rows is not a balance).
     * - **closed historical custom ranges suppress** (`dateTo` before today:
     *   the present is excluded, contiguity from now is broken) UNLESS
     *   a row carries a `balance_after_transaction` bank anchor. An anchor
     *   seeds that account's projection exactly, so anchored days render the
     *   anchored figure and older days project backward from it. A custom
     *   range whose `dateTo` IS today includes the present, is contiguous from
     *   now, and projects within its bounds.
     * - below the generalized earliest-loaded row, headers render date-only.
     * - an empty working set or no computable account/anchor (nothing
     *   computable) renders date-only.
     *
     * Bank anchors (§6.1.14.4): where a row carries `balance_after_transaction`
     * that exact figure snaps that account's projection at that row's day (an
     * optional refinement, never a display dependency). The stream is
     * reverse-chronological within a day, so the first anchored row per account
     * is that day's latest movement and its anchor is the end-of-day figure.
     * [todayStr] exempts today's header from anchoring so its figure stays
     * identical to the dashboard hero (the current balance).
     *
     * A mixed working set's info-glyph amounts follow each header's own
     * projection: the tooltip names the local-copy accounts' frozen balance
     * AS OF THAT HEADER'S DAY ([projectLocalCopyBalancesAtDate]), never the
     * final figure repeated on every header (defect 10.6).
     */
    fun computeRunningBalances(
        dateHeaders: List<String>,
        allTransactions: List<TransactionItem>,
        accountsData: AccountsData?,
        selectedAccountIds: Set<Long>?,
        searchQuery: String,
        datePreset: String,
        dateFrom: String?,
        dateTo: String?,
        todayStr: String? = null,
    ): Map<String, RunningBalanceResult?> {
        if (accountsData == null) return dateHeaders.associateWith { null }

        val allAccounts = accountsData.banks.flatMap { it.accounts }
        val effectiveSelected = selectedAccountIds ?: allAccounts
            .filter { it.inConsent == 1L }
            .map { it.id }
            .toSet()

        if (effectiveSelected.isEmpty()) return dateHeaders.associateWith { null }

        val selectedAccounts = allAccounts.filter { it.id in effectiveSelected }
        val liveAccounts = selectedAccounts.filter { it.inConsent == 1L }
        val localAccounts = selectedAccounts.filter { it.inConsent == 0L }

        // Suppression is partitioned by filter class (user ruling): account /
        // bank filters NEVER suppress — a selection keeps each account's
        // history whole and the windowed stream is contiguous from now, so the
        // projection over the selection is exact (one account → its balance,
        // a bank's accounts → the total held at that bank). Search and closed
        // historical ranges are the only suppressing classes.
        val isSearchActive = searchQuery.isNotBlank()
        val isClosedHistoricalRange = !dateTo.isNullOrBlank() &&
            (todayStr == null || dateTo < todayStr)

        if (isSearchActive) return dateHeaders.associateWith { null }

        val isMixedSet = liveAccounts.isNotEmpty() && localAccounts.isNotEmpty()
        val isPureLocal = liveAccounts.isEmpty() && localAccounts.isNotEmpty()

        // Local-copy accounts carry their FINAL frozen balance. The header
        // tooltip names that balance as of EACH header's day (§6.1.15.2,
        // fourth-round review defect 10.6) — the running projection below
        // back-derives it per date instead of repeating the final figure on
        // every header.
        val localCopyFinalBalances = localAccounts.mapNotNull { acc ->
            val amt = acc.balanceAmount?.toDoubleOrNull() ?: return@mapNotNull null
            acc.id to amt
        }.toMap()
        val localCopyCurrency = localAccounts.associate { acc ->
            acc.id to (acc.balanceCurrency ?: acc.currency)
        }

        val earliestDate = earliestBookingDate(allTransactions)

        // Only accounts that actually carry a balance contribute a figure —
        // the same population the dashboard hero sums (§6.1.3's em-dash
        // case: no balance data is a permanent normal condition, never a
        // zero).
        val currentAccountBalances = mutableMapOf<Long, Double>()
        val accountCurrency = mutableMapOf<Long, String>()
        for (acc in selectedAccounts) {
            accountCurrency[acc.id] = acc.balanceCurrency ?: acc.currency
            val amt = acc.balanceAmount?.toDoubleOrNull() ?: continue
            currentAccountBalances[acc.id] = amt
        }

        val bookedTxs = allTransactions.filter { !isPending(it.status) }
        val txsByDate = bookedTxs.groupBy { it.bookingDate ?: it.transactionDate ?: "" }

        if (isClosedHistoricalRange) {
            // A closed historical range is not contiguous from now: the
            // current balances cannot seed the backward projection (the
            // rows between date_to and today never loaded). Only the bank's
            // own `balance_after_transaction` anchors can — each anchored
            // account seeds at its latest anchored row (the first in the
            // reverse-chronological stream), and a header renders once every
            // selected account is anchored, so no partial/stale total is
            // ever shown. Without an anchor the whole range renders date-only.
            val anchored = mutableMapOf<Long, Double>()
            val result = mutableMapOf<String, RunningBalanceResult?>()
            for (date in dateHeaders.distinct().sortedDescending()) {
                if (earliestDate != null && date < earliestDate) {
                    result[date] = null
                    continue
                }
                val dayTxs = txsByDate[date] ?: emptyList()
                for (tx in dayTxs) {
                    if (tx.accountId !in accountCurrency) continue
                    if (tx.accountId in anchored) continue
                    val anchor = tx.balanceAfterTransaction?.toDoubleOrNull() ?: continue
                    anchored[tx.accountId] = anchor
                }
                if (!anchored.keys.containsAll(accountCurrency.keys)) {
                    result[date] = null
                    continue
                }
                val balancesByCurrency = mutableMapOf<String, Double>()
                for ((accId, bal) in anchored) {
                    val curr = accountCurrency[accId] ?: "EUR"
                    balancesByCurrency[curr] = (balancesByCurrency[curr] ?: 0.0) + bal
                }
                result[date] = RunningBalanceResult(
                    balances = balancesByCurrency,
                    isMixedSet = isMixedSet,
                    localCopyBalances = projectLocalCopyBalancesAtDate(
                        localCopyFinalBalances = localCopyFinalBalances,
                        localCopyCurrency = localCopyCurrency,
                        allTransactions = allTransactions,
                        date = date,
                    ),
                    isPureLocal = isPureLocal,
                )
                for (tx in dayTxs) {
                    val accountBalance = anchored[tx.accountId] ?: continue
                    val netAmount = tx.amount.toDoubleOrNull() ?: 0.0
                    val credit = isCredit(tx.creditDebitIndicator, tx.amount)
                    val signedNet = if (credit) netAmount else -netAmount
                    anchored[tx.accountId] = accountBalance - signedNet
                }
            }
            return result
        }

        if (currentAccountBalances.isEmpty()) return dateHeaders.associateWith { null }

        val result = mutableMapOf<String, RunningBalanceResult?>()
        val sortedDatesDesc = dateHeaders.distinct().sortedDescending()
        val runningAccountBalances = currentAccountBalances.toMutableMap()

        for (date in sortedDatesDesc) {
            if (earliestDate != null && date < earliestDate) {
                result[date] = null
                continue
            }

            val dayTxs = txsByDate[date] ?: emptyList()

            // Bank anchors (§6.1.14.4): snap an account's projection at its
            // day's latest anchored row (first in reverse-chronological
            // stream order). Today's header is exempt: the current balance IS
            // today's end-of-day figure and the hero's primary trust figure —
            // a row-level anchor from earlier today could lag a fresher sync
            // and would make the two disagree (task 6.5: the "today" figure
            // equals the hero on a live-only selection).
            if (todayStr == null || date != todayStr) {
                val anchoredAccounts = mutableSetOf<Long>()
                for (tx in dayTxs) {
                    if (tx.accountId !in runningAccountBalances) continue
                    val anchor = tx.balanceAfterTransaction?.toDoubleOrNull() ?: continue
                    if (tx.accountId in anchoredAccounts) continue
                    runningAccountBalances[tx.accountId] = anchor
                    anchoredAccounts.add(tx.accountId)
                }
            }

            val balancesByCurrency = mutableMapOf<String, Double>()
            for ((accId, bal) in runningAccountBalances) {
                val curr = accountCurrency[accId] ?: "EUR"
                balancesByCurrency[curr] = (balancesByCurrency[curr] ?: 0.0) + bal
            }

            result[date] = RunningBalanceResult(
                balances = balancesByCurrency,
                isMixedSet = isMixedSet,
                localCopyBalances = projectLocalCopyBalancesAtDate(
                    localCopyFinalBalances = localCopyFinalBalances,
                    localCopyCurrency = localCopyCurrency,
                    allTransactions = allTransactions,
                    date = date,
                ),
                isPureLocal = isPureLocal,
            )

            for (tx in dayTxs) {
                if (tx.accountId in runningAccountBalances) {
                    val netAmount = tx.amount.toDoubleOrNull() ?: 0.0
                    val credit = isCredit(tx.creditDebitIndicator, tx.amount)
                    val signedNet = if (credit) netAmount else -netAmount
                    runningAccountBalances[tx.accountId] = (runningAccountBalances[tx.accountId] ?: 0.0) - signedNet
                }
            }
        }

        return result
    }

    /**
     * Projects the local-copy accounts' frozen balances backward to the END
     * of [date] — the figure the mixed-set info glyph names for THAT date
     * header (§6.1.15.2; fourth-round review defect 10.6). Local-copy
     * accounts stop updating at their frozen final balance, so the balance at
     * an earlier header is that final figure minus every BOOKED local-copy
     * row that sits AFTER [date] — the exact backward arithmetic the live
     * accounts' projection uses ([computeRunningBalances]), applied to the
     * frozen seed. Pending rows are never factored in. The result is grouped
     * per currency (summed; never combined across currencies), the same shape
     * [mixedSetTooltipText] renders.
     *
     * Only accounts present in [localCopyFinalBalances] contribute (the same
     * population the dashboard hero sums — no fabricated zero); an empty map
     * means the tooltip names no figures (its bare fallback copy).
     */
    fun projectLocalCopyBalancesAtDate(
        localCopyFinalBalances: Map<Long, Double>,
        localCopyCurrency: Map<Long, String>,
        allTransactions: List<TransactionItem>,
        date: String,
    ): Map<String, Double> {
        if (localCopyFinalBalances.isEmpty()) return emptyMap()
        val projected = localCopyFinalBalances.toMutableMap()
        for (tx in allTransactions) {
            if (isPending(tx.status)) continue
            if (tx.accountId !in projected) continue
            val txDate = tx.bookingDate ?: tx.transactionDate ?: ""
            // End of [date] already includes that day's rows; only rows
            // strictly after it must be reversed out of the frozen final.
            if (txDate <= date) continue
            val netAmount = tx.amount.toDoubleOrNull() ?: continue
            val signedNet = if (isCredit(tx.creditDebitIndicator, tx.amount)) netAmount else -netAmount
            projected[tx.accountId] = (projected[tx.accountId] ?: 0.0) - signedNet
        }
        val byCurrency = mutableMapOf<String, Double>()
        for ((accountId, balance) in projected) {
            val currency = localCopyCurrency[accountId] ?: "EUR"
            byCurrency[currency] = (byCurrency[currency] ?: 0.0) + balance
        }
        return byCurrency
    }

    /**
     * Earliest booking date in the loaded stream (hoover boundary proxy).
     */
    fun earliestBookingDate(transactions: List<TransactionItem>): String? {
        return transactions
            .filter { !isPending(it.status) }
            .mapNotNull { it.bookingDate ?: it.transactionDate }
            .minOrNull()
    }

    enum class TodayPillDirection { Up, Down }

    data class TodayPillState(
        val visible: Boolean,
        val direction: TodayPillDirection,
    )

    /**
     * Directional Today pill state calculation (§6.1.17, amended by the
     * 9.3 manual-verification finding): the pill appears as soon as the
     * today anchor leaves the visible window (threshold 0 — any scroll
     * past the anchor reveals it; closer anchors stay reachable by
     * scroll, the pill exists for the deep past). Direction always points
     * TOWARD today: up when scrolled into the past, down from the future
     * zone.
     */
    fun evaluateTodayPillState(
        todayIndex: Int,
        firstVisibleItemIndex: Int,
        lastVisibleItemIndex: Int,
        thresholdItems: Int = 0,
    ): TodayPillState {
        if (todayIndex < 0) return TodayPillState(visible = false, direction = TodayPillDirection.Up)
        // The anchor is off-screen when it lies outside the visible index
        // window (either direction).
        val anchorScrolledPast = todayIndex < firstVisibleItemIndex - thresholdItems ||
            todayIndex > lastVisibleItemIndex + thresholdItems
        if (!anchorScrolledPast) return TodayPillState(visible = false, direction = TodayPillDirection.Up)
        return if (todayIndex < firstVisibleItemIndex) {
            TodayPillState(visible = true, direction = TodayPillDirection.Up)
        } else {
            TodayPillState(visible = true, direction = TodayPillDirection.Down)
        }
    }

    /**
     * End-of-stream stamp visibility gate (§6.1.13): the stamp renders ONLY
     * once the cursor is confirmed exhausted — never while windows remain,
     * never during the initial page load, and never on an empty result.
     */
    fun shouldShowEndOfStreamStamp(
        nextCursor: String?,
        isInitialLoading: Boolean,
        isPaging: Boolean,
        totalCount: Long,
    ): Boolean {
        return nextCursor == null && !isInitialLoading && !isPaging && totalCount > 0L
    }

    /** The list-edge affordance slot (§6.1.13) — exactly one state at a time. */
    enum class EndOfListAffordance { None, Loader, Stamp }

    /**
     * The list edge's single affordance (§6.1.13): the fixed-height quiet
     * loader while a window is in flight, the verified stamp once the cursor
     * is exhausted, otherwise nothing. Structurally mutually exclusive — the
     * "never a spinner graveyard" rule cannot be violated by construction.
     */
    fun endOfListAffordance(
        nextCursor: String?,
        isInitialLoading: Boolean,
        isPaging: Boolean,
        totalCount: Long,
    ): EndOfListAffordance = when {
        isPaging -> EndOfListAffordance.Loader
        shouldShowEndOfStreamStamp(nextCursor, isInitialLoading, isPaging, totalCount) ->
            EndOfListAffordance.Stamp
        else -> EndOfListAffordance.None
    }

    // -----------------------------------------------------------------
    // 6.5 Running-balance figure formatting & mixed-set disclosure
    // -----------------------------------------------------------------

    /**
     * Formats a projected balance figure in English (UK): comma thousands
     * separator, period decimal, two decimals — e.g. "1,250.00".
     * Overdrawn figures carry a leading minus (the color never changes, §6.1.10).
     */
    fun formatProjectedAmount(value: Double): String {
        val negative = value < 0
        val abs = if (negative) -value else value
        val scaled = (abs * 100.0).roundToLong()
        val intPart = scaled / 100
        val frac = scaled % 100
        val grouped = intPart.toString().reversed().chunked(3).joinToString(",").reversed()
        val fracStr = frac.toString().padStart(2, '0')
        return (if (negative) "-" else "") + "$grouped.$fracStr"
    }

    /**
     * One stacked line of the running-balance header: the figure plus its ISO
     * currency code suffix, mono tabular figures per §2.2. With [localeTag]
     * the figure follows the shared locale formatter (ruling (j): amounts
     * render locale-formatted everywhere — the today figure must read exactly
     * like the dashboard hero); without it the English (UK) fallback applies
     * (hermetic tests).
     */
    fun formatRunningBalanceLine(balance: Double, currency: String, localeTag: String? = null): String =
        if (localeTag != null) {
            formatAmountForLocale(balance.toString(), currency, localeTag)
        } else {
            "${formatProjectedAmount(balance)} $currency"
        }

    /**
     * Persistent diagnostic tooltip copy for the mixed-set info glyph (§6.1.15.2):
     * names the included frozen balances per currency, e.g.
     * "Includes local-copy balances: 1,250.00 EUR". Multiple currencies join
     * with the middle-dot separator (deterministic ordering). Figures follow
     * the shared locale formatter when [localeTag] is supplied (ruling (j)).
     */
    fun mixedSetTooltipText(localCopyBalances: Map<String, Double>, localeTag: String? = null): String {
        val parts = localCopyBalances.entries
            .sortedBy { it.key }
            .map { (currency, amount) -> formatRunningBalanceLine(amount, currency, localeTag) }
        return if (parts.isEmpty()) {
            "Includes local-copy balances"
        } else {
            "Includes local-copy balances: ${parts.joinToString(" · ")}"
        }
    }

    /**
     * Whether a header's balance area carries the mixed-set info glyph
     * (§6.1.15.2): exactly when the working set mixes live and local-copy
     * accounts. Live-only and pure-local sets carry no glyph.
     */
    fun shouldShowMixedSetGlyph(result: RunningBalanceResult?): Boolean =
        result?.isMixedSet == true

    /**
     * Pure-local views render every projected figure in `onSurfaceVariant`
     * (the archived-record convention, §6.1.15.4).
     */
    fun runningBalanceFiguresMuted(result: RunningBalanceResult): Boolean =
        result.isPureLocal

    // -----------------------------------------------------------------
    // 6.6 Scroll affordances & paging UX constants
    // -----------------------------------------------------------------

    /** Prefetch trigger when within this many rows of the loaded end (§6.1.13). */
    const val PREFETCH_ROW_BUFFER = 5

    /**
     * Fixed height of the inline paging loader and the end-of-stream stamp
     * slot — the loader mounts/dismounts at a FIXED footprint so the stream
     * never bounces (§6.1.2's zero-layout-shift discipline; §6.1.13). Asserted
     * in tests.
     */
    val PAGING_LOADER_HEIGHT = 56.dp

    /**
     * End-of-stream stamp text (§6.1.13): verified total count from the
     * windowed envelope.
     */
    fun formatEndOfStreamStamp(totalCount: Long): String {
        val suffix = if (totalCount == 1L) "transaction" else "transactions"
        // The quiet ledger closing line (§6.1.13, amended by the 9.3
        // finding): the verified count alone — the "verified against your
        // bank's records" clause carried no information the count itself
        // doesn't, and read as boilerplate.
        return "$totalCount $suffix"
    }

    /**
     * Tail clearance below the end-of-stream stamp (task 9.10): the exact
     * deficit that lets the earliest day's sticky header (with its closing
     * balance) scroll to the TOP of the viewport once the stream is
     * exhausted. Never gratuitous blank — the spacer is
     * `max(0, viewport − lastGroupContent − stamp)`, raised to the floating
     * Today pill's occlusion zone when that deficit is smaller: the stamp and
     * the earliest rows must scroll fully CLEAR of the pill, never linger
     * permanently occluded behind it.
     *
     * @param viewportPx the stream's visible height.
     * @param lastGroupContentPx the earliest date group's composed height
     *   (its sticky header plus all of its rows).
     * @param stampPx the terminal stamp's fixed height.
     * @param pillZonePx the floating Today pill's occlusion zone in px
     *   ([TODAY_PILL_OCCLUSION_ZONE]).
     */
    fun tailClearance(
        viewportPx: Int,
        lastGroupContentPx: Int,
        stampPx: Int,
        pillZonePx: Int,
    ): Int = (viewportPx - lastGroupContentPx - stampPx).coerceAtLeast(0)
        .coerceAtLeast(pillZonePx)

    /**
     * The floating Today pill's occlusion zone at the bottom of the content
     * viewport (§6.1.17): the 32dp pill + its 8dp offset above the tab bar +
     * an 8dp reading cushion. [tailClearance] never returns less than this, so
     * the end-of-stream stamp and the earliest rows always scroll clear of
     * (above) the pill.
     */
    val TODAY_PILL_OCCLUSION_ZONE = 48.dp

    /**
     * The clearance actually rendered below the end-of-stream stamp: the
     * measured [measuredPx] raised to the pill's occlusion zone
     * ([pillZonePx]).
     *
     * The floor is UNCONDITIONAL. The measurement returns 0 on its
     * uncomputable paths — most importantly when the earliest day's group is
     * TALLER than the viewport, so it can never be fully visible at once and
     * its composed height is never measurable. Applying the floor at the
     * rendering site (not only inside [tailClearance]) means that case still
     * gets the pill zone alone: the stamp scrolls fully clear of the floating
     * pill instead of pinning permanently beneath it.
     */
    fun effectiveTailClearance(measuredPx: Int, pillZonePx: Int): Int =
        maxOf(measuredPx, pillZonePx)

    /**
     * The composed timeline's structural facts: whether the Upcoming Horizon
     * Divider renders, where the settled stream starts, how many content rows
     * exist, and whether a today anchor exists at all.
     */
    data class TimelineComposition(
        val dividerVisible: Boolean,
        val settledStartIndex: Int,
        val contentRows: Int,
        val hasTodayAnchor: Boolean,
    )

    /**
     * Future-zone / settled-zone composition (§6.1.16, task 9.14 after the
     * post-implementation user ruling).
     *
     * The divider renders ONLY when the composed set actually carries settled
     * rows: a filtered set with future-zone rows only has no settled zone to
     * separate from, so the divider is NOT rendered — and neither is the Today
     * pill (no today anchor exists, so no affordance points at one). The
     * divider is hidden, never shown-disabled; both return the moment a
     * settled row enters the set.
     *
     * Composition follows the divider's presence: with it absent, the settled
     * stream starts immediately after the future zone and the tab-open anchor
     * is the future zone's absolute top. [TimelineComposition.contentRows]
     * excludes the paging loader / stamp slots.
     *
     * [TimelineComposition.hasTodayAnchor] is the pill's EXISTENCE gate only —
     * the composable still derives the concrete
     * [todayAnchorItemIndex] from the same timeline assembly (future zone,
     * divider when it renders, then each date group's header + rows); a false
     * gate means the anchor is -1 and the pill stays unrendered.
     *
     * @param futureItemsCount composed future-zone row count (headers + items).
     * @param settledItemsCount composed settled row count.
     * @param hasUpcoming whether a future zone exists at all.
     */
    fun timelineComposition(
        futureItemsCount: Int,
        settledItemsCount: Int,
        hasUpcoming: Boolean,
    ): TimelineComposition {
        val hasSettledRows = settledItemsCount > 0
        val dividerVisible = hasUpcoming && hasSettledRows
        val settledStartIndex = futureItemsCount + (if (dividerVisible) 1 else 0)
        return TimelineComposition(
            dividerVisible = dividerVisible,
            settledStartIndex = settledStartIndex,
            contentRows = settledStartIndex + settledItemsCount,
            hasTodayAnchor = hasSettledRows,
        )
    }

    /**
     * Landing index for the floating Today pill's tap (user ruling, third
     * manual-verification round): the pill returns the stream to its
     * TAB-OPEN ANCHOR — with the upcoming-horizon divider at the viewport top
     * when the divider renders, exactly like a fresh tab open (the screen's
     * `initialFirstVisibleItemIndex`). It deliberately does NOT scroll to
     * today's section header: the anchored tab-open composition is what the
     * user recognises, and the divider row carries the future zone's
     * "N upcoming transactions · provisional" context directly above today.
     *
     * [hasDivider] is the DIVIDER's visibility (a settled zone must exist
     * alongside the future zone, task 9.14) — not merely "a future zone
     * exists": on a future-only filtered set the divider is hidden and the
     * tab-open anchor is the future zone's own top (0).
     *
     * The pill's visibility gate ([evaluateTodayPillState]) stays keyed on the
     * today anchor, not this index — landing at the divider leaves the anchor
     * within the visible cushion, so the pill fades out after the jump.
     * With no divider there is no divider row to pin, and the anchor is 0.
     */
    fun todayPillTargetIndex(hasDivider: Boolean, dividerIndex: Int): Int =
        if (hasDivider) dividerIndex else 0

    /**
     * Window-prefetch trigger (§6.1.13, task 6.6a): fire when the last visible
     * row is within [buffer] rows of the loaded content end, a next window
     * exists, and no load is already in flight. The initial load and a paging
     * window both suppress the trigger (the request guard lives here, not only
     * in the view model, so the flow cannot storm).
     */
    fun shouldTriggerPrefetch(
        lastVisibleItemIndex: Int,
        contentRowCount: Int,
        hasNextCursor: Boolean,
        isPaging: Boolean,
        isInitialLoading: Boolean,
        buffer: Int = PREFETCH_ROW_BUFFER,
    ): Boolean {
        if (contentRowCount <= 0) return false
        if (!hasNextCursor || isPaging || isInitialLoading) return false
        return lastVisibleItemIndex >= contentRowCount - buffer
    }

    /**
     * Index of the "Today" section header in the composed lazy list — the pill's
     * return anchor (§6.1.17.4), derived from the same timeline assembly as the
     * rows (future zone + divider first, then each date group's header + rows).
     * When no row is booked today the today position is the top of the settled
     * stream, so the fallback is [settledStartIndex].
     *
     * @param settledStartIndex index of the first settled row (after the future
     *   zone and its divider).
     * @param groupSizes row counts per settled date group, in stream order.
     * @param todayGroupIndex index of the "Today" group in [groupSizes], or -1.
     */
    fun todayAnchorItemIndex(
        settledStartIndex: Int,
        groupSizes: List<Int>,
        todayGroupIndex: Int,
    ): Int {
        if (todayGroupIndex < 0 || todayGroupIndex >= groupSizes.size) return settledStartIndex
        var index = settledStartIndex
        for (i in 0 until todayGroupIndex) index += 1 + groupSizes[i]
        return index
    }

    // -----------------------------------------------------------------
    // 6.7 State matrix copy & per-bank degradation notices
    // -----------------------------------------------------------------

    /**
     * Quiet no-results copy (§6.1.1's metadata-strip conventions): echoes the
     * active query when one is present, otherwise names the filters.
     */
    fun noFilterResultsMessage(searchQuery: String): String =
        if (searchQuery.isNotBlank()) {
            "No transactions match \"$searchQuery\"."
        } else {
            "No transactions match your filters."
        }

    /** Tier of a per-bank sync-degradation notice (§6.2.2 copy bins). */
    internal enum class BankNoticeTier { Danger, Brass }

    /** One bank-localized degradation notice above the list (§6.2.2). */
    internal data class BankSyncNotice(
        val bankName: String,
        val text: String,
        val tier: BankNoticeTier,
    )

    /**
     * Per-bank degradation notice (task 6.7d), derived from the accounts
     * payload's existing per-account outcome states via [accountSyncPresentation]
     * — localized to the affected bank, one bank's failure never smears across
     * siblings. Danger (consent) outranks brass (retryable). Suppressed while a
     * sync is in flight (ambient activity is the metadata strip's job).
     */
    internal fun perBankNotice(bank: BankData, syncInProgress: Boolean = false): BankSyncNotice? {
        if (syncInProgress) return null
        val presentations = bank.accounts
            .filter { it.inConsent == 1L }
            .mapNotNull { accountSyncPresentation(bank, it, syncInProgress) }
        if (presentations.isEmpty()) return null
        val danger = presentations.firstOrNull { it.tier == SyncPresentationTier.Danger }
        val brass = presentations.firstOrNull { it.tier == SyncPresentationTier.Brass }
        val selected = danger ?: brass ?: return null
        return BankSyncNotice(
            bankName = bank.bankName,
            text = selected.text,
            tier = if (selected.tier == SyncPresentationTier.Danger) BankNoticeTier.Danger else BankNoticeTier.Brass,
        )
    }

    /**
     * All per-bank notices for the working payload: one per affected bank,
     * danger before brass (severity-first ordering).
     */
    internal fun perBankNotices(banks: List<BankData>, syncInProgress: Boolean = false): List<BankSyncNotice> =
        banks.mapNotNull { perBankNotice(it, syncInProgress) }
            .sortedBy { if (it.tier == BankNoticeTier.Danger) 0 else 1 }
}
