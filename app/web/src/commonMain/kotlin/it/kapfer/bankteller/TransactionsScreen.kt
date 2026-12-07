package it.kapfer.bankteller

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.HoverInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.North
import androidx.compose.material.icons.outlined.Rule
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.South
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.DateRangePickerDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.kapfer.bankteller.ui.components.ActionButton
import it.kapfer.bankteller.ui.components.AppTabBar
import it.kapfer.bankteller.ui.components.BrandedTopBar
import it.kapfer.bankteller.ui.components.CropSignaledScroll
import it.kapfer.bankteller.ui.components.DenseTextField
import it.kapfer.bankteller.ui.components.LedgerScrollbar
import it.kapfer.bankteller.ui.components.ScreenShell
import it.kapfer.bankteller.ui.components.ThemeToggle
import it.kapfer.bankteller.ui.components.WaitingIndicator
import it.kapfer.bankteller.ui.components.WashScale
import it.kapfer.bankteller.ui.components.appTabBarEntries
import it.kapfer.bankteller.ui.components.dashboardTab
import it.kapfer.bankteller.ui.components.diagnosticTooltipOpenState
import it.kapfer.bankteller.ui.components.semantics.StatusText
import it.kapfer.bankteller.ui.components.semantics.collectionInfo
import it.kapfer.bankteller.ui.components.TopLevelPage
import it.kapfer.bankteller.ui.components.semantics.semanticIconAction
import it.kapfer.bankteller.ui.components.settingsTab
import it.kapfer.bankteller.ui.components.transactionsTab
import it.kapfer.bankteller.ui.theme.BankTellerShapes
import it.kapfer.bankteller.ui.theme.Dimens
import it.kapfer.bankteller.ui.theme.LocalBankTellerColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * Screen displaying the Transactions ledger stream, pinned filter deck,
 * timeline section headers, future zone, and upcoming horizon divider.
 * Implements tasks 6.1–6.4 of transaction-sync.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TransactionsScreen(viewModel: AppViewModel) {
    val coroutineScope = rememberCoroutineScope()

    // Stale-while-revalidate entry effect: ensure accounts data exists and load transactions
    LaunchedEffect(Unit) {
        if (viewModel.accountsData == null) {
            viewModel.refreshAccounts()
        }
        viewModel.loadTransactions(resetCursor = true)
    }

    val nowMillis = remember { getCurrentEpochMillis() }
    val todayStr = remember(nowMillis) { epochMillisToIsoDate(nowMillis) }
    val yesterdayStr = remember(nowMillis) { epochMillisToIsoDate(nowMillis - 86400000L) }
    // Universal localization (ruling (j)): dates render in the browser locale;
    // internal grouping/comparison stays raw ISO.
    val localeTag = remember { browserLocaleTag() }

    val banks = viewModel.accountsData?.banks.orEmpty()
    val allAccounts = remember(banks) { banks.flatMap { it.accounts } }
    // No banks connected (or a bank sharing zero accounts): a quiet empty
    // presentation — never an error, never an endless spinner (§6.1.1's
    // metadata-strip calm, task 6.7a). Only trusted AFTER the payload landed
    // (accountsData null is "still loading", not "no banks").
    val noAccountsConnected = viewModel.accountsData != null && allAccounts.isEmpty()

    // In-flight conventions mirror the dashboard's metadata strip (§6.7e):
    // stale-while-revalidate — rows stay visible, the line carries the quiet
    // brass updating indicator. The wizard import is a backgroundable run and
    // does not gate the tab.
    val dashboardSyncing = viewModel.refreshRequested || viewModel.accountsData?.syncInProgress == true
    val showUpdating = dashboardSyncing || viewModel.importInProgress || viewModel.isTransactionsLoading
    val updatingText = when {
        viewModel.importInProgress -> "Importing your transaction history…"
        else -> "Updating transactions…"
    }

    // An explicitly EMPTY account selection (task 9.13) is a valid filter
    // matching no rows — distinct from `null` (all accounts). The stored set is
    // the single source of truth: the pill reads "0 accounts", the picker is
    // fully unchecked, and the no-results panel names the empty selection.
    // Review B5 residual: a NULL stored selection with accounts loaded but
    // NONE live computes to the same explicit empty set (the request already
    // signals it) — the panel names the empty selection in that corner too.
    val isExplicitEmptyAccountSelection =
        viewModel.transactionsSelectedAccountIds?.isEmpty() == true ||
            (viewModel.transactionsSelectedAccountIds == null &&
                viewModel.accountsData?.banks?.flatMap { it.accounts }?.isNotEmpty() == true &&
                viewModel.effectiveSelectedAccountIds().isEmpty())

    val hasActiveFilters = viewModel.transactionsSearchQuery.isNotBlank() ||
        isExplicitEmptyAccountSelection ||
        TransactionsLogic.isAccountFilterActive(
            viewModel.transactionsSelectedAccountIds,
            viewModel.accountsData,
        ) ||
        viewModel.transactionsDatePreset != "all" ||
        viewModel.transactionsStatusFilter != "all"

    // Separate future zone items
    val upcomingItems = viewModel.upcomingTransactions
    val undatedUpcoming = remember(upcomingItems) {
        upcomingItems.filter { it.bookingDate.isNullOrBlank() }
    }
    val datedUpcoming = remember(upcomingItems, todayStr) {
        upcomingItems.filter { !it.bookingDate.isNullOrBlank() && it.bookingDate > todayStr }
            .groupBy { it.bookingDate!! }
    }

    // Settled stream items (today and past) grouped by bookingDate
    val settledItems = viewModel.transactionsStream
    val settledByDate = remember(settledItems) {
        settledItems.groupBy { it.bookingDate ?: "" }
    }

    // Running balance projections (§6.1.14, §6.1.15). The pure function owns
    // every suppression gate; a date header with a null entry renders date-only.
    val runningBalanceByDate = remember(
        settledItems,
        viewModel.accountsData,
        viewModel.transactionsSelectedAccountIds,
        viewModel.transactionsSearchQuery,
        viewModel.transactionsDatePreset,
        viewModel.transactionsDateFrom,
        viewModel.transactionsDateTo,
        todayStr,
    ) {
        TransactionsLogic.computeRunningBalances(
            dateHeaders = settledByDate.keys.toList(),
            allTransactions = settledItems,
            accountsData = viewModel.accountsData,
            selectedAccountIds = viewModel.transactionsSelectedAccountIds,
            searchQuery = viewModel.transactionsSearchQuery,
            datePreset = viewModel.transactionsDatePreset,
            dateFrom = viewModel.transactionsDateFrom,
            dateTo = viewModel.transactionsDateTo,
            todayStr = todayStr,
        )
    }

    // Calculate divider position index in the lazy column
    val hasUpcoming = upcomingItems.isNotEmpty()
    val futureItemsCount = remember(hasUpcoming, undatedUpcoming, datedUpcoming) {
        if (!hasUpcoming) 0
        else {
            var count = 0
            if (undatedUpcoming.isNotEmpty()) {
                count += 1 + undatedUpcoming.size // header + items
            }
            for ((_, items) in datedUpcoming) {
                count += 1 + items.size // header + items
            }
            count
        }
    }
    val dividerIndex = futureItemsCount

    // The divider renders only when a boundary exists (§6.1.16 post-
    // implementation ruling, task 9.14): a filtered set with only future-zone
    // rows has no settled zone to be separated from, so the divider is NOT
    // rendered — and neither is the Today pill (no today anchor exists, so no
    // affordance points at one; both return the moment a settled row enters
    // the set). The trigger is the composed settled set, re-evaluated on every
    // filter change, promotion, or window load.
    //
    // Composition follows the divider's presence: with it absent, the settled
    // stream starts immediately after the future zone and the tab-open anchor
    // is the future zone's absolute top.
    val composition = TransactionsLogic.timelineComposition(
        futureItemsCount = futureItemsCount,
        settledItemsCount = settledItems.size,
        hasUpcoming = hasUpcoming,
    )
    val dividerVisible = composition.dividerVisible
    val settledStartIndex = composition.settledStartIndex
    val tabOpenAnchorIndex = TransactionsLogic.todayPillTargetIndex(
        hasDivider = dividerVisible,
        dividerIndex = dividerIndex,
    )

    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = tabOpenAnchorIndex,
    )

    // Number of loaded (content) rows — excludes the paging loader / stamp
    // slots so the prefetch trigger tracks the stream, not the affordances.
    val contentRows = composition.contentRows
    val totalRows = contentRows

    // Cold-load anchor correction (task 9.21, user-found): the remembered
    // initial index latches at FIRST composition — on a freshly loaded page
    // the first tab visit composes before the initial window lands (empty
    // stream → no divider → anchor 0, the undated pending zone's top) and
    // the remembered state then HOLDS position 0 when the data arrives.
    // Warm visits recompose with data present, which is why only the first
    // visit after a page load mis-anchors. The one-shot scroll below
    // re-anchors when real content first composes: it fires exactly once
    // per composition lifetime (the latch), only when content exists and
    // the initial load is not in flight, and lands on the same tab-open
    // anchor a warm open would have used. The instant scrollToItem (no
    // animation) matches the initial-index behavior; later future-zone
    // growth deliberately does not re-scroll (no row-moving under the
    // user, task 10.6).
    var anchorCorrectionApplied by remember { mutableStateOf(false) }
    LaunchedEffect(contentRows, viewModel.isTransactionsLoading) {
        if (!anchorCorrectionApplied && contentRows > 0 && !viewModel.isTransactionsLoading) {
            anchorCorrectionApplied = true
            listState.scrollToItem(tabOpenAnchorIndex)
        }
    }

    // Window prefetch within ~5 rows of the loaded end (§6.1.13, task 6.6a).
    // The predicate is pure (and tested); loadNextTransactionsPage() re-guards
    // cursor/paging, so the flow fires only when the visible window genuinely
    // approaches the end.
    LaunchedEffect(listState, contentRows) {
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }
            .distinctUntilChanged()
            .collect { lastVisible ->
                if (TransactionsLogic.shouldTriggerPrefetch(
                        lastVisibleItemIndex = lastVisible,
                        contentRowCount = contentRows,
                        hasNextCursor = viewModel.transactionsNextCursor != null,
                        isPaging = viewModel.isPagingTransactions,
                        isInitialLoading = viewModel.isTransactionsLoading,
                    )
                ) {
                    viewModel.loadNextTransactionsPage()
                }
            }
    }

    // Directional viewing state for the Upcoming Horizon Divider (§6.1.16).
    // Keyed on the divider's presence and index: the remembered
    // `derivedStateOf` captures them at first composition, so a refresh that
    // grows or shrinks the future zone would otherwise compare against a stale
    // divider index. With no divider rendered (no future zone, or a
    // future-only set) the present side is the only meaningful reading.
    val isLookingFromPresent by remember(dividerVisible, dividerIndex) {
        derivedStateOf {
            if (!dividerVisible) true
            else listState.firstVisibleItemIndex >= dividerIndex
        }
    }

    // Today anchor (§6.1.17.4): the composed index of today's FIRST section
    // header — derived from the same timeline assembly as the rows (future
    // zone, the divider when it renders, then each date group's header + its
    // rows). With no row booked today, the today position is the top of the
    // settled stream. A future-only set has no today anchor at all (-1), which
    // keeps the Today pill unrendered (§6.1.16's boundary-exists rule).
    val todayAnchorIndex = if (!composition.hasTodayAnchor) {
        -1
    } else {
        TransactionsLogic.todayAnchorItemIndex(
            settledStartIndex = settledStartIndex,
            groupSizes = settledByDate.values.map { it.size },
            todayGroupIndex = settledByDate.keys.indexOf(todayStr),
        )
    }

    // Tail clearance (task 9.10): once the cursor is exhausted, the spacer
    // below the stamp lets the earliest day's sticky header (with its closing
    // balance) reach the TOP of the viewport. The deficit is measured from the
    // composed geometry: the earliest group's header + rows (fixed once
    // composed) and the stamp's fixed height. The spacer appends BELOW the
    // stamp, so growing it cannot change those measurements — stable inputs,
    // no oscillation.
    //
    // The measurement yields 0 on every path it cannot compute (no layout yet,
    // no groups), most importantly when the earliest group is TALLER than the
    // viewport: it can then never be fully visible at once, so
    // `visibleGroup.size != groupItemCount` is permanently true. The Stamp
    // branch therefore applies the floating Today pill's occlusion zone as an
    // UNCONDITIONAL floor (`maxOf(measured, pillZone)`): in the uncomputable
    // case the clearance is the pill zone alone, which still lets the stamp
    // scroll fully clear of the pill instead of pinning permanently beneath it.
    val density = LocalDensity.current
    val stampHeightPx = with(density) { TransactionsLogic.PAGING_LOADER_HEIGHT.toPx() }.toInt()
    // The floating Today pill's occlusion zone (32dp pill + 8dp tab-bar offset
    // + 8dp reading cushion) — the clearance floor that keeps the stamp and
    // the earliest rows scrollable fully clear of the pill.
    val pillZonePx = with(density) { TransactionsLogic.TODAY_PILL_OCCLUSION_ZONE.toPx() }.toInt()
    val tailClearancePx by remember(
        listState,
        settledByDate,
        settledStartIndex,
        stampHeightPx,
        pillZonePx,
    ) {
        derivedStateOf {
            val info = listState.layoutInfo
            val viewportPx = info.viewportEndOffset - info.viewportStartOffset
            if (viewportPx <= 0) return@derivedStateOf 0
            val groups = settledByDate.entries.toList()
            if (groups.isEmpty()) return@derivedStateOf 0
            val lastGroup = groups.last()
            val groupItemCount = 1 + lastGroup.value.size
            var groupStart = settledStartIndex
            for (entry in groups) {
                if (entry.key == lastGroup.key) break
                groupStart += 1 + entry.value.size
            }
            val groupEnd = groupStart + groupItemCount - 1
            val visibleGroup = info.visibleItemsInfo.filter { it.index in groupStart..groupEnd }
            if (visibleGroup.size != groupItemCount) return@derivedStateOf 0
            TransactionsLogic.tailClearance(
                viewportPx = viewportPx,
                lastGroupContentPx = visibleGroup.sumOf { it.size },
                stampPx = stampHeightPx,
                pillZonePx = pillZonePx,
            )
        }
    }
    // The pill's threshold (§6.1.17.2, amended by the 9.3 finding): a small
    // visible-window cushion around the today anchor — once the anchor
    // leaves the cushion, the pill appears. Keyed on the anchor: the derived
    // state must pick up a recomposed anchor (a filter change can drop every
    // settled row, turning the anchor into -1 and hiding the pill entirely
    // per the boundary-exists rule).
    val todayPillState by remember(todayAnchorIndex) {
        derivedStateOf {
            val info = listState.layoutInfo
            val visible = info.visibleItemsInfo
            val lastVisible = visible.lastOrNull()?.index ?: 0
            TransactionsLogic.evaluateTodayPillState(
                todayIndex = todayAnchorIndex,
                firstVisibleItemIndex = listState.firstVisibleItemIndex,
                lastVisibleItemIndex = lastVisible,
                thresholdItems = 0,
            )
        }
    }

    ScreenShell(
        scrollable = false,
        topBar = {
            BrandedTopBar(
                actions = {
                    ThemeToggle()
                    TextButton(onClick = { viewModel.logout() }) {
                        Text("Logout")
                    }
                },
            )
        },
        bottomBar = {
            AppTabBar(
                selectedTabId = transactionsTab.id,
                onTabSelected = { tabId ->
                    when (tabId) {
                        dashboardTab.id -> viewModel.openDashboardTab()
                        settingsTab.id -> viewModel.openSettingsTab()
                    }
                },
                tabs = appTabBarEntries,
            )
        },
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val isCompact = maxWidth < 480.dp

            Box(modifier = Modifier.fillMaxSize()) {
                // Standardized page structure (review-pass ruling): the
                // title block and content compose through TopLevelPage —
                // the shared top inset + md title-to-content contract,
                // identical to the dashboard's (the former hand-composed
                // padding stack and double horizontal padding retire).
                TopLevelPage(
                    title = "Transactions",
                    modifier = Modifier.fillMaxSize(),
                ) {
                    // Header block metadata line beneath the standardized title.
                    if (showUpdating) {
                        // Dashboard metadata-strip convention (§6.1.2): the
                        // quiet brass inline indicator beside the status line —
                        // never a spinner over the rows.
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(Dimens.sm),
                        ) {
                            WaitingIndicator.Inline()
                            StatusText(
                                text = updatingText,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    } else {
                        val count = viewModel.transactionsTotalCount
                        val countSuffix = if (count == 1L) "transaction" else "transactions"
                        StatusText(
                            text = "$count $countSuffix",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    // The status line's breathing room to the pinned filter
                    // deck beneath (the pre-standardization rhythm: md —
                    // without it the status text bleeds into the deck).
                    Spacer(modifier = Modifier.height(Dimens.md))

                    if (noAccountsConnected) {
                        // (a) No banks connected: Tier-4 info box, direct action.
                        NoBanksInfoBox(onConnect = { viewModel.startAddBankFlow() })
                    } else {
                        // Pinned Filter Deck (§6.1.11)
                        PinnedFilterDeck(
                            viewModel = viewModel,
                            isCompact = isCompact,
                            todayStr = todayStr,
                            nowMillis = nowMillis,
                            localeTag = localeTag,
                        )

                        // Per-bank degradation notices (task 6.7d) — localized to
                        // the affected bank; one bank's failure never smears rows.
                        val bankNotices = remember(banks, dashboardSyncing) {
                            TransactionsLogic.perBankNotices(banks, dashboardSyncing)
                        }
                        if (bankNotices.isNotEmpty()) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = Dimens.sm),
                                verticalArrangement = Arrangement.spacedBy(Dimens.xs),
                            ) {
                                bankNotices.forEach { notice ->
                                    BankSyncNoticeRow(notice)
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(Dimens.sm))

                        // Scrolling Stream Container with CropSignaledScroll & LedgerScrollbar
                        CropSignaledScroll(
                            listState = listState,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                            showBottomHairline = true,
                        ) {
                            LedgerScrollbar(listState = listState) {
                                LazyColumn(
                                    state = listState,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .collectionInfo(itemCount = totalRows),
                                ) {
                                    // 1. Future Zone (if upcoming items exist)
                                    if (hasUpcoming) {
                                        // Undated pending items at the absolute top (§6.1.16)
                                        if (undatedUpcoming.isNotEmpty()) {
                                            item(key = "header_undated_future") {
                                                TimelineSectionHeader(dateLabel = "Pending · Undated")
                                            }
                                            items(undatedUpcoming, key = { "upcoming_${it.id}" }) { item ->
                                                TransactionRow(item = item)
                                            }
                                        }

                                        // Future-dated pending/scheduled items
                                        for ((date, items) in datedUpcoming) {
                                            item(key = "header_future_$date") {
                                                TimelineSectionHeader(
                                                    dateLabel = TransactionsLogic.formatTimelineDateLabel(
                                                        date,
                                                        todayStr,
                                                        yesterdayStr,
                                                        localeTag,
                                                    ),
                                                )
                                            }
                                            items(items, key = { "upcoming_${it.id}" }) { item ->
                                                TransactionRow(item = item)
                                            }
                                        }

                                        // Upcoming Horizon Divider (§6.1.16) — rendered only when a
                                        // boundary exists (a settled zone is
                                        // present, task 9.14): never a divider
                                        // between the future zone and a void.
                                        if (dividerVisible) {
                                            item(key = "upcoming_horizon_divider") {
                                                UpcomingHorizonDivider(
                                                    upcomingCount = upcomingItems.size,
                                                    isLookingFromPresent = isLookingFromPresent,
                                                    isCompact = isCompact,
                                                    onClick = {
                                                        coroutineScope.launch {
                                                            if (isLookingFromPresent) {
                                                                // Scroll to the absolute top of future zone
                                                                listState.animateScrollToItem(0)
                                                            } else {
                                                                // Stop WITH the divider at the viewport
                                                                // top (the screen's initial anchor, above):
                                                                // firstVisible == dividerIndex, so the
                                                                // divider re-labels "N upcoming · provisional"
                                                                // and further taps are not dead ends.
                                                                listState.animateScrollToItem(dividerIndex)
                                                            }
                                                        }
                                                    },
                                                )
                                            }
                                        }
                                    }

                                    // 2. Settled History (Today and past)
                                    if (settledItems.isEmpty()) {
                                        when {
                                            viewModel.isTransactionsLoading -> {
                                                item(key = "initial_loading") {
                                                    Box(
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .padding(vertical = Dimens.xl),
                                                        contentAlignment = Alignment.Center,
                                                    ) {
                                                        WaitingIndicator.Inline()
                                                    }
                                                }
                                            }
                                            // Review B4 honesty path: a failed load is
                                            // NOT an empty account — the stream is empty
                                            // for both, so the error signal outranks the
                                            // plain empty state (and the filter-results
                                            // panel: the user must not "reset" their way
                                            // out of a transport failure).
                                            viewModel.transactionsError != null -> {
                                                item(key = "load_error") {
                                                    TransactionsLoadErrorPanel(
                                                        message = viewModel.transactionsError ?: "",
                                                        onRetry = { viewModel.loadTransactions() },
                                                    )
                                                }
                                            }
                                            hasActiveFilters && !hasUpcoming -> {
                                                item(key = "no_filter_results") {
                                                    NoFilterResultsPanel(
                                                        searchQuery = viewModel.transactionsSearchQuery,
                                                        emptyAccountSelection = isExplicitEmptyAccountSelection,
                                                        onReset = { viewModel.clearAllTransactionsFilters() },
                                                    )
                                                }
                                            }
                                            !hasUpcoming -> {
                                                item(key = "empty_state") {
                                                    Box(
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .padding(vertical = Dimens.xl),
                                                        contentAlignment = Alignment.Center,
                                                    ) {
                                                        Text(
                                                            text = "No transactions found",
                                                            style = MaterialTheme.typography.bodyMedium,
                                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    } else {
                                        // Keyed items with stable keys preserve identity
                                        // across stream refreshes: a mid-view promotion
                                        // (PDNG → BOOK) replaces the row's CONTENT under
                                        // the same key and the same date group, so
                                        // Compose updates it in place — rows never
                                        // re-sort under the cursor. Reconciliation of the
                                        // ORDER lands on the next refresh / tab revisit.
                                        for ((date, items) in settledByDate) {
                                            stickyHeader(key = "sticky_header_$date") {
                                                TimelineSectionHeader(
                                                    dateLabel = TransactionsLogic.formatTimelineDateLabel(
                                                        date.takeIf { it.isNotBlank() },
                                                        todayStr,
                                                        yesterdayStr,
                                                        localeTag,
                                                    ),
                                                    balanceSlot = {
                                                        val result = runningBalanceByDate[date]
                                                        if (result != null && result.balances.isNotEmpty()) {
                                                            RunningBalanceFigures(result)
                                                        }
                                                    },
                                                )
                                            }
                                            items(items, key = { "tx_${it.id}" }) { item ->
                                                TransactionRow(item = item)
                                            }
                                        }
                                    }

                                    // 3. Footer: exactly one list-edge affordance (§6.1.13)
                                    // — the fixed-height inline loader while a window
                                    // is in flight, the stamp once the cursor is
                                    // confirmed exhausted, nothing otherwise. The
                                    // single pure predicate makes the states mutually
                                    // exclusive by construction.
                                    when (TransactionsLogic.endOfListAffordance(
                                        nextCursor = viewModel.transactionsNextCursor,
                                        isInitialLoading = viewModel.isTransactionsLoading,
                                        isPaging = viewModel.isPagingTransactions,
                                        totalCount = viewModel.transactionsTotalCount,
                                    )) {
                                        TransactionsLogic.EndOfListAffordance.Loader -> {
                                            item(key = "paging_loader") {
                                                InlinePagingLoader()
                                            }
                                        }
                                        TransactionsLogic.EndOfListAffordance.Stamp -> {
                                            item(key = "end_of_stream_stamp") {
                                                EndOfStreamStamp(totalCount = viewModel.transactionsTotalCount)
                                            }
                                            // Tail clearance (task 9.10): blank
                                            // margin BELOW the terminal stamp.
                                            // The measured deficit lets the
                                            // earliest day reach the top; the
                                            // Today pill's occlusion zone is the
                                            // unconditional floor here — it applies
                                            // even when the deficit is uncomputable
                                            // (an earliest group taller than the
                                            // viewport never fully composes as one
                                            // visible span), so the stamp still
                                            // scrolls fully clear of the pill
                                            // instead of pinning beneath it.
                                            val effectiveClearancePx =
                                                TransactionsLogic.effectiveTailClearance(
                                                    measuredPx = tailClearancePx,
                                                    pillZonePx = pillZonePx,
                                                )
                                            if (effectiveClearancePx > 0) {
                                                item(key = "tail_clearance") {
                                                    Spacer(
                                                        modifier = Modifier.height(
                                                            with(density) { effectiveClearancePx.toDp() },
                                                        ),
                                                    )
                                                }
                                            }
                                        }
                                        TransactionsLogic.EndOfListAffordance.None -> Unit
                                    }
                                }
                            }
                        }
                    }
                }

                // Jump-to-Today pill (§6.1.17) — floating over the content
                // column, horizontally centered, 8dp above the tab bar. It
                // centers within the content column (never the scrollbar's
                // trailing track zone). The overlay Box provides the
                // bottom-center alignment scope (the shell's own content
                // scope is a ColumnScope, which would bind the wrong
                // AnimatedVisibility overload).
                Box(modifier = Modifier.fillMaxSize()) {
                    // Fully qualified: the shell's content scope is a
                    // ColumnScope, and the nested Box's DslMarker shadows it —
                    // the ColumnScope extension overload would otherwise be
                    // selected and rejected.
                    androidx.compose.animation.AnimatedVisibility(
                        // §6.1.16/§6.1.17 boundary-exists rule (task 9.14):
                        // with no settled rows there is no today anchor
                        // (`todayAnchorIndex` is -1), so the pill is not
                        // rendered at all — never shown disabled. It returns
                        // the moment a settled row enters the filtered set.
                        visible = todayPillState.visible,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = Dimens.sm),
                        enter = fadeIn(tween(durationMillis = 200)),
                        exit = fadeOut(tween(durationMillis = 200)),
                    ) {
                        TodayPill(
                            direction = todayPillState.direction,
                            onClick = {
                                coroutineScope.launch {
                                    // User ruling (third manual-verification
                                    // round): the pill lands at the TAB-OPEN
                                    // ANCHOR — the divider at the viewport top
                                    // when it renders — never on today's
                                    // section header. Literally the same value
                                    // as `initialFirstVisibleItemIndex`.
                                    listState.animateScrollToItem(tabOpenAnchorIndex)
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}

/**
 * Tier-4 info box for the no-banks state (task 6.7a): `OutlinedCard`,
 * `surfaceContainer` fill, 1dp `outline` border, 4dp corners (§4), with the
 * dashboard's direct "Connect a bank" action. No error, no spinner.
 */
@Composable
private fun NoBanksInfoBox(onConnect: () -> Unit) {
    OutlinedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = BankTellerShapes.medium,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        colors = CardDefaults.outlinedCardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
        ),
    ) {
        Column(modifier = Modifier.padding(Dimens.md)) {
            Text(
                text = "No accounts connected yet",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(modifier = Modifier.height(Dimens.xs))
            Text(
                text = "Connect a bank to see its transaction history here.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(Dimens.md))
            ActionButton(onClick = onConnect, label = "Connect a bank")
        }
    }
}

/**
 * (c) No filter results: a quiet Tier-4 panel echoing the active filter with a
 * "Reset filters" Inline Text XS control (§6.1.1 dense tier) wired to
 * [AppViewModel.clearAllTransactionsFilters].
 *
 * An explicitly EMPTY account selection (task 9.13) owns the copy when it is
 * the active cause — it outranks a simultaneous search echo, because the
 * account story is the actionable one (the "0 accounts" pill above and the
 * fully unchecked picker must tell the same story the panel tells):
 * "No accounts selected." instead of the query echo. The reset affordance is
 * the way out in both cases.
 */
@Composable
private fun NoFilterResultsPanel(
    searchQuery: String,
    emptyAccountSelection: Boolean,
    onReset: () -> Unit,
) {
    OutlinedCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = Dimens.md),
        shape = BankTellerShapes.medium,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        colors = CardDefaults.outlinedCardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
        ),
    ) {
        Column(modifier = Modifier.padding(Dimens.md)) {
            Text(
                text = if (emptyAccountSelection) {
                    "No accounts selected."
                } else {
                    TransactionsLogic.noFilterResultsMessage(searchQuery)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(modifier = Modifier.height(Dimens.sm))
            Text(
                text = "Reset filters",
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.primary,
                textDecoration = TextDecoration.Underline,
                modifier = Modifier
                    .clickable(onClick = onReset)
                    .padding(horizontal = Dimens.xs, vertical = 4.dp),
            )
        }
    }
}

/**
 * Load-failure panel (review B4 honesty path): the stream is empty for both
 * a failed load and an empty account, so the [AppViewModel.transactionsError]
 * signal outranks the plain "No transactions found" state — the message plus
 * a "Try again" affordance, never a silent empty presentation.
 */
@Composable
private fun TransactionsLoadErrorPanel(
    message: String,
    onRetry: () -> Unit,
) {
    OutlinedCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = Dimens.md),
        shape = BankTellerShapes.medium,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        colors = CardDefaults.outlinedCardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
        ),
    ) {
        Column(modifier = Modifier.padding(Dimens.md)) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(modifier = Modifier.height(Dimens.sm))
            Text(
                text = "Try again",
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.primary,
                textDecoration = TextDecoration.Underline,
                modifier = Modifier
                    .clickable(onClick = onRetry)
                    .padding(horizontal = Dimens.xs, vertical = 4.dp),
            )
        }
    }
}

/**
 * Per-bank degradation notice (§6.2.2 copy bins, task 6.7d): a tier-colored
 * glyph plus the bank name and its canonical remedy copy. Localized to the
 * affected bank — the list's other banks' rows are untouched.
 */
@Composable
private fun BankSyncNoticeRow(notice: TransactionsLogic.BankSyncNotice) {
    val icon = when (notice.tier) {
        TransactionsLogic.BankNoticeTier.Danger -> Icons.Outlined.ErrorOutline
        TransactionsLogic.BankNoticeTier.Brass -> Icons.Outlined.WarningAmber
    }
    val glyphTint = when (notice.tier) {
        TransactionsLogic.BankNoticeTier.Danger -> MaterialTheme.colorScheme.error
        TransactionsLogic.BankNoticeTier.Brass -> LocalBankTellerColors.current.brass
    }
    val textColor = when (notice.tier) {
        TransactionsLogic.BankNoticeTier.Danger -> MaterialTheme.colorScheme.error
        TransactionsLogic.BankNoticeTier.Brass -> LocalBankTellerColors.current.brassText
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                glyphTint.copy(alpha = 0.06f),
                shape = BankTellerShapes.small,
            )
            .padding(horizontal = Dimens.sm, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Dimens.xs),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = glyphTint,
            modifier = Modifier.size(16.dp),
        )
        StatusText(
            text = "${notice.bankName} · ${notice.text}",
            style = MaterialTheme.typography.labelSmall,
            color = textColor,
        )
    }
}

/**
 * Fixed-height inline paging loader (§6.1.13): "Loading earlier
 * transactions…" with the `WaitingIndicator.Inline` metrics. Its height is
 * constant (mount AND dismount) so the stream never bounces.
 */
@Composable
private fun InlinePagingLoader() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(TransactionsLogic.PAGING_LOADER_HEIGHT),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        WaitingIndicator.Inline()
        Spacer(modifier = Modifier.width(Dimens.sm))
        StatusText(
            text = "Loading earlier transactions…",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * End-of-stream ledger stamp (§6.1.13): mono, `labelSmall`-scale,
 * `onSurfaceVariant`, quiet terminal row carrying the verified total count.
 * Shares the loader's fixed height so the swap never bounces the stream.
 */
@Composable
private fun EndOfStreamStamp(totalCount: Long) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(TransactionsLogic.PAGING_LOADER_HEIGHT),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = TransactionsLogic.formatEndOfStreamStamp(totalCount),
            // Bundled JetBrains Mono (the §2.2 guardrail bans platform-generic
            // font constants — wasm's Monospace resolves to SansSerif; a count,
            // mono per §6.1.13, tnum harmless here).
            style = MaterialTheme.typography.labelSmall.copy(
                fontFamily = jetBrainsMonoFamily(),
                fontFeatureSettings = "tnum",
            ),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * Pinned Filter Deck (§6.1.11) with full-text search, account picker, date-range control,
 * status filter, and active-filter pill strip with "Clear all".
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun PinnedFilterDeck(
    viewModel: AppViewModel,
    isCompact: Boolean,
    todayStr: String,
    nowMillis: Long,
    localeTag: String,
) {
    var accountPickerOpen by remember { mutableStateOf(false) }
    var datePickerOpen by remember { mutableStateOf(false) }
    var statusPickerOpen by remember { mutableStateOf(false) }
    // The M3 DateRangePicker dialog lives at this level (not in the menu
    // content) so it survives the menu/sheet dismissal that opens it.
    var dateRangeDialogOpen by remember { mutableStateOf(false) }

    // Bottom sheet state for compact mode
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var activeBottomSheet by remember { mutableStateOf<String?>(null) } // "account" | "date" | "status"

    val isAccountFilterActive = remember(viewModel.transactionsSelectedAccountIds, viewModel.accountsData) {
        TransactionsLogic.isAccountFilterActive(
            viewModel.transactionsSelectedAccountIds,
            viewModel.accountsData,
        )
    }

    val hasActiveFilters = viewModel.transactionsSearchQuery.isNotBlank() ||
        isAccountFilterActive ||
        viewModel.transactionsDatePreset != "all" ||
        viewModel.transactionsStatusFilter != "all"

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background),
    ) {
        if (!isCompact) {
            // Desktop Filter Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Dimens.sm),
            ) {
                // Search Input Field
                DenseTextField(
                    value = viewModel.transactionsSearchQuery,
                    onValueChange = { viewModel.updateTransactionsSearchQuery(it) },
                    label = "Search transactions",
                    placeholder = "Search transactions…",
                    leadingIcon = Icons.Outlined.Search,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { viewModel.loadTransactions() }),
                    modifier = Modifier.weight(1f),
                    trailingIcon = if (viewModel.transactionsSearchQuery.isNotEmpty()) {
                        {
                            Box(
                                modifier = Modifier
                                    .size(20.dp)
                                    .clickable { viewModel.updateTransactionsSearchQuery("") }
                                    .semanticIconAction("Clear search"),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    Icons.Outlined.Clear,
                                    contentDescription = "Clear search",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(14.dp),
                                )
                            }
                        }
                    } else {
                        null
                    },
                )

                // Account Picker Button
                Box {
                    FilterChipButton(
                        label = if (isAccountFilterActive) {
                            "${viewModel.effectiveSelectedAccountIds().size} accounts"
                        } else {
                            "All accounts"
                        },
                        isActive = isAccountFilterActive,
                        icon = Icons.Outlined.FilterList,
                        onClick = { accountPickerOpen = true },
                    )
                    DropdownMenu(
                        expanded = accountPickerOpen,
                        onDismissRequest = { accountPickerOpen = false },
                    ) {
                        AccountPickerContent(viewModel = viewModel)
                    }
                }

                // Date Range Button
                Box {
                    FilterChipButton(
                        label = when (viewModel.transactionsDatePreset) {
                            "today" -> "Today"
                            "7d" -> "Last 7 days"
                            "30d" -> "Last 30 days"
                            "month" -> "This month"
                            "custom" -> "Custom range"
                            else -> "All time"
                        },
                        isActive = viewModel.transactionsDatePreset != "all",
                        icon = Icons.Outlined.DateRange,
                        onClick = { datePickerOpen = true },
                    )
                    DropdownMenu(
                        expanded = datePickerOpen,
                        onDismissRequest = { datePickerOpen = false },
                    ) {
                        DateFilterMenuContent(
                            viewModel = viewModel,
                            todayStr = todayStr,
                            nowMillis = nowMillis,
                            onClose = { datePickerOpen = false },
                            onOpenCustomRange = { dateRangeDialogOpen = true },
                        )
                    }
                }

                // Status Button
                Box {
                    FilterChipButton(
                        label = when (viewModel.transactionsStatusFilter) {
                            "BOOK" -> "Booked"
                            "PDNG" -> "Pending"
                            else -> "All status"
                        },
                        isActive = viewModel.transactionsStatusFilter != "all",
                        icon = Icons.Outlined.Rule,
                        onClick = { statusPickerOpen = true },
                    )
                    DropdownMenu(
                        expanded = statusPickerOpen,
                        onDismissRequest = { statusPickerOpen = false },
                    ) {
                        StatusFilterMenuContent(
                            viewModel = viewModel,
                            onClose = { statusPickerOpen = false },
                        )
                    }
                }
            }
        } else {
            // Mobile Compact Filter Deck (<480dp)
            Column(modifier = Modifier.fillMaxWidth()) {
                // Search Input Field
                DenseTextField(
                    value = viewModel.transactionsSearchQuery,
                    onValueChange = { viewModel.updateTransactionsSearchQuery(it) },
                    label = "Search transactions",
                    placeholder = "Search transactions…",
                    leadingIcon = Icons.Outlined.Search,
                    modifier = Modifier.fillMaxWidth(),
                    trailingIcon = if (viewModel.transactionsSearchQuery.isNotEmpty()) {
                        {
                            Box(
                                modifier = Modifier
                                    .size(20.dp)
                                    .clickable { viewModel.updateTransactionsSearchQuery("") }
                                    .semanticIconAction("Clear search"),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    Icons.Outlined.Clear,
                                    contentDescription = "Clear search",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(14.dp),
                                )
                            }
                        }
                    } else {
                        null
                    },
                )

                Spacer(modifier = Modifier.height(Dimens.sm))

                // Horizontally scrollable chip row
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(Dimens.xs),
                ) {
                    FilterChipButton(
                        label = if (isAccountFilterActive) {
                            "${viewModel.effectiveSelectedAccountIds().size} accounts"
                        } else {
                            "Accounts"
                        },
                        isActive = isAccountFilterActive,
                        icon = Icons.Outlined.FilterList,
                        onClick = { activeBottomSheet = "account" },
                    )
                    FilterChipButton(
                        label = when (viewModel.transactionsDatePreset) {
                            "today" -> "Today"
                            "7d" -> "7 days"
                            "30d" -> "30 days"
                            "month" -> "This month"
                            "custom" -> "Custom range"
                            else -> "Date"
                        },
                        isActive = viewModel.transactionsDatePreset != "all",
                        icon = Icons.Outlined.DateRange,
                        onClick = { activeBottomSheet = "date" },
                    )
                    FilterChipButton(
                        label = when (viewModel.transactionsStatusFilter) {
                            "BOOK" -> "Booked"
                            "PDNG" -> "Pending"
                            else -> "Status"
                        },
                        isActive = viewModel.transactionsStatusFilter != "all",
                        icon = Icons.Outlined.Rule,
                        onClick = { activeBottomSheet = "status" },
                    )
                }
            }

            // Mobile Bottom Sheet with 48dp touch targets
            if (activeBottomSheet != null) {
                ModalBottomSheet(
                    onDismissRequest = { activeBottomSheet = null },
                    sheetState = sheetState,
                ) {
                    // The sheet's content scrolls internally and is bounded to
                    // the sheet's own available height (§6.1.11 mobile
                    // baseline): without it, content taller than the sheet
                    // (a long bank list) was clipped and unreachable — banks
                    // and the "Local copies" group simply could not be
                    // reached, and the clipped overflow read as stacked,
                    // label-less checkboxes. One wrapper covers all three
                    // sheet bodies (account / date / status). The bound
                    // mirrors the established bounded-internal-scroll
                    // precedent (DashboardScreen's account-record list:
                    // heightIn(max) outside, verticalScroll inside) and is
                    // capped so a desktop-width sheet never fills the screen.
                    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                        val sheetMaxHeight = maxHeight.coerceAtMost(640.dp) * 0.85f
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = sheetMaxHeight)
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = Dimens.md, vertical = Dimens.sm),
                        ) {
                            when (activeBottomSheet) {
                                "account" -> AccountPickerContent(
                                    viewModel = viewModel,
                                    inBottomSheet = true,
                                )
                                "date" -> DateFilterMenuContent(
                                    viewModel = viewModel,
                                    todayStr = todayStr,
                                    nowMillis = nowMillis,
                                    onClose = { activeBottomSheet = null },
                                    onOpenCustomRange = { dateRangeDialogOpen = true },
                                )
                                "status" -> StatusFilterMenuContent(
                                    viewModel = viewModel,
                                    onClose = { activeBottomSheet = null },
                                )
                            }
                            Spacer(modifier = Modifier.height(Dimens.xl))
                        }
                    }
                }
            }
        }

        // Active Filter Pill Strip (§6.1.11)
        if (hasActiveFilters) {
            Spacer(modifier = Modifier.height(Dimens.sm))
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Dimens.xs),
                verticalArrangement = Arrangement.spacedBy(Dimens.xs),
            ) {
                if (viewModel.transactionsSearchQuery.isNotBlank()) {
                    ActiveFilterPill(
                        text = "\"${viewModel.transactionsSearchQuery}\"",
                        onRemove = { viewModel.updateTransactionsSearchQuery("") },
                        removeDescription = "Remove search filter",
                    )
                }
                if (isAccountFilterActive) {
                    ActiveFilterPill(
                        text = "${viewModel.effectiveSelectedAccountIds().size} accounts",
                        onRemove = { viewModel.resetTransactionsAccountFilter() },
                        removeDescription = "Reset account filter",
                    )
                }
                if (viewModel.transactionsDatePreset != "all") {
                    val dateLabel = when (viewModel.transactionsDatePreset) {
                        "today" -> "Today"
                        "7d" -> "Last 7 days"
                        "30d" -> "Last 30 days"
                        "month" -> "This month"
                        "custom" -> {
                            val fromLabel = TransactionsLogic
                                .formatIsoDateShort(viewModel.transactionsDateFrom, localeTag)
                                .ifBlank { "…" }
                            val toLabel = TransactionsLogic
                                .formatIsoDateShort(viewModel.transactionsDateTo, localeTag)
                                .ifBlank { "…" }
                            "From $fromLabel to $toLabel"
                        }
                        else -> "Date filter"
                    }
                    ActiveFilterPill(
                        text = dateLabel,
                        onRemove = { viewModel.updateTransactionsDatePreset("all") },
                        removeDescription = "Reset date filter",
                    )
                }
                if (viewModel.transactionsStatusFilter != "all") {
                    val statusLabel = if (viewModel.transactionsStatusFilter == "BOOK") "Booked" else "Pending"
                    ActiveFilterPill(
                        text = "Status: $statusLabel",
                        onRemove = { viewModel.updateTransactionsStatusFilter("all") },
                        removeDescription = "Reset status filter",
                    )
                }
                // Clear all button (Inline Text XS, §6.1.11)
                Text(
                    text = "Clear all",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                    color = MaterialTheme.colorScheme.primary,
                    textDecoration = TextDecoration.Underline,
                    modifier = Modifier
                        .clickable { viewModel.clearAllTransactionsFilters() }
                        .padding(horizontal = Dimens.xs, vertical = 4.dp),
                )
            }
        }

        // Custom range (ruling (f)): M3's DateRangePicker in a
        // DatePickerDialog — stable on wasmJs, browser-locale-native for the
        // calendar's own formats. The applied range flows through the existing
        // viewModel preset vocabulary unchanged. Cancel/dismiss leaves the
        // current filters untouched.
        //
        // 9.16 — edit in place: when the active date filter is already a
        // custom range, the dialog opens with that range pre-selected (the
        // stored ISO dates mapped back to the picker's UTC-midnight millis via
        // the inverse of epochMillisToIsoDate, [TransactionsLogic.isoDateToEpochMillisUtc]);
        // with no custom range active it starts empty.
        // 9.1 — title and headline are supplied as themed composables: the
        // app's dialog-title typography instead of M3's default label look,
        // and a range label constrained to ONE line (maxLines = 1, ellipsis)
        // so the German "Startdatum – Enddatum" / locale date range never
        // wraps word-by-word inside the header.
        if (dateRangeDialogOpen) {
            val customRangeActive = viewModel.transactionsDatePreset == "custom"
            // setSelection rejects an end date without a start date, so the
            // end seed exists only when the start seeded successfully.
            val (initialStart, initialEnd) = TransactionsLogic.initialDateRangeSelection(
                customRangeActive = customRangeActive,
                fromIso = viewModel.transactionsDateFrom,
                toIso = viewModel.transactionsDateTo,
            )
            val rangeState = rememberDateRangePickerState(
                initialSelectedStartDateMillis = initialStart,
                initialSelectedEndDateMillis = initialEnd,
            )
            // Shared with the custom headline so the label's date form is
            // exactly the picker's own (locale-native, UTC-midnight true).
            val rangeDateFormatter = remember { DatePickerDefaults.dateFormatter() }
            DatePickerDialog(
                onDismissRequest = { dateRangeDialogOpen = false },
                confirmButton = {
                    TextButton(
                        onClick = {
                            val start = rangeState.selectedStartDateMillis
                            val end = rangeState.selectedEndDateMillis
                            if (start != null && end != null) {
                                viewModel.updateTransactionsDatePreset(
                                    "custom",
                                    from = epochMillisToIsoDate(start),
                                    to = epochMillisToIsoDate(end),
                                )
                            }
                            dateRangeDialogOpen = false
                        },
                        enabled = rangeState.selectedStartDateMillis != null &&
                            rangeState.selectedEndDateMillis != null,
                    ) {
                        Text("Apply", style = MaterialTheme.typography.labelMedium)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { dateRangeDialogOpen = false }) {
                        Text("Cancel", style = MaterialTheme.typography.labelMedium)
                    }
                },
            ) {
                DateRangePicker(
                    state = rangeState,
                    modifier = Modifier.weight(1f),
                    dateFormatter = rangeDateFormatter,
                    title = {
                        // Keep M3's localized title copy, restyle it with the
                        // app's dialog-title role (the AlertDialog precedent)
                        // instead of the component's default label look.
                        // Paddings are M3's OWN DatePickerTitlePadding
                        // (start 24, top 16, end 12) — the custom composable
                        // replaces the default title content, so it carries
                        // the component's own header metrics (the review
                        // findings: the hand-picked start=64 wasted 40dp on
                        // a leading icon that does not exist, and the
                        // missing top inset sat the title flush at the
                        // dialog's top edge).
                        ProvideTextStyle(MaterialTheme.typography.headlineSmall) {
                            DateRangePickerDefaults.DateRangePickerTitle(
                                displayMode = rangeState.displayMode,
                                modifier = Modifier.padding(
                                    start = 24.dp,
                                    top = 16.dp,
                                    end = 12.dp,
                                ),
                                contentColor = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    },
                    headline = {
                        val startLabel = rangeDateFormatter.formatDate(
                            rangeState.selectedStartDateMillis,
                            rangeState.locale,
                        )
                        val endLabel = rangeDateFormatter.formatDate(
                            rangeState.selectedEndDateMillis,
                            rangeState.locale,
                        )
                        val rangeLabel = when {
                            startLabel == null && endLabel == null -> "Start date – End date"
                            else -> "${startLabel ?: "Start date"} – ${endLabel ?: "End date"}"
                        }
                        Text(
                            text = rangeLabel,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .fillMaxWidth()
                                // M3's OWN DatePickerHeadlinePadding (start
                                // 24, top 0, end 12, bottom 12) — start 24
                                // (not the former hand-picked 64) leaves the
                                // label the width it needs for two-digit date
                                // ranges ("10. Dez. 2026 – 31. Dez. 2026")
                                // beside the mode toggle without ellipsizing.
                                .padding(start = 24.dp, end = 12.dp, bottom = 12.dp)
                                .semantics { liveRegion = LiveRegionMode.Polite },
                        )
                    },
                )
            }
        }
    }
}

@Composable
private fun FilterChipButton(
    label: String,
    isActive: Boolean,
    icon: androidx.compose.ui.graphics.vector.ImageVector?,
    onClick: () -> Unit,
) {
    val borderColor = if (isActive) {
        MaterialTheme.colorScheme.primary
    } else {
        LocalBankTellerColors.current.hairline
    }
    val bg = if (isActive) {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.08f)
    } else {
        MaterialTheme.colorScheme.surface
    }

    Row(
        modifier = Modifier
            .background(bg, shape = BankTellerShapes.small)
            .border(1.dp, borderColor, shape = BankTellerShapes.small)
            .clickable(onClick = onClick)
            .padding(horizontal = Dimens.sm, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (icon != null) {
            Icon(
                icon,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
        )
        Icon(
            Icons.Outlined.ExpandMore,
            contentDescription = null,
            modifier = Modifier.size(14.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ActiveFilterPill(
    text: String,
    onRemove: () -> Unit,
    removeDescription: String,
) {
    Row(
        modifier = Modifier
            .background(
                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                shape = BankTellerShapes.small,
            )
            .padding(start = 8.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        IconButton(
            onClick = onRemove,
            modifier = Modifier
                .size(18.dp)
                .semanticIconAction(removeDescription),
        ) {
            Icon(
                Icons.Outlined.Close,
                contentDescription = removeDescription,
                modifier = Modifier.size(12.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun AccountPickerContent(
    viewModel: AppViewModel,
    inBottomSheet: Boolean = false,
) {
    val banks = viewModel.accountsData?.banks ?: emptyList()
    val selectedIds = viewModel.effectiveSelectedAccountIds()

    // Separate active live banks from local copies
    val liveBanks = remember(banks) {
        banks.mapNotNull { bank ->
            val liveAccounts = bank.accounts.filter { it.inConsent == 1L }
            if (liveAccounts.isNotEmpty()) bank.copy(accounts = liveAccounts) else null
        }
    }
    val localCopyAccounts = remember(banks) {
        banks.flatMap { it.accounts }.filter { it.inConsent == 0L }
    }

    var filterQuery by remember { mutableStateOf("") }

    // Client-side filter over the picker contents (§6.1.11): a bank header
    // survives on a bank-name match (then all its accounts) or on any
    // account-name/IBAN match below it (then only the matching accounts).
    val filteredLiveBanks = remember(liveBanks, filterQuery) {
        val query = filterQuery.trim()
        if (query.isEmpty()) {
            liveBanks
        } else {
            liveBanks.mapNotNull { bank ->
                val bankMatches = bank.bankName.contains(query, ignoreCase = true)
                val matchingAccounts = bank.accounts.filter { account ->
                    account.name.contains(query, ignoreCase = true) ||
                        account.iban?.contains(query, ignoreCase = true) == true
                }
                when {
                    bankMatches -> bank
                    matchingAccounts.isNotEmpty() -> bank.copy(accounts = matchingAccounts)
                    else -> null
                }
            }
        }
    }
    val filteredLocalCopies = remember(localCopyAccounts, filterQuery) {
        val query = filterQuery.trim()
        if (query.isEmpty()) {
            localCopyAccounts
        } else {
            localCopyAccounts.filter { account ->
                account.name.contains(query, ignoreCase = true) ||
                    account.iban?.contains(query, ignoreCase = true) == true
            }
        }
    }
    val noMatches = filterQuery.isNotBlank() &&
        filteredLiveBanks.isEmpty() && filteredLocalCopies.isEmpty()

    // Two containers render this picker (§6.1.11): the desktop filter-deck
    // dropdown (compact rows, fixed 280dp wide) and the phone-width bottom
    // sheet (full width, 48dp touch targets per the mobile baseline). The
    // checkbox glyph itself stays compact in both — the ROW is the target.
    val rowTouchTarget = if (inBottomSheet) Modifier.heightIn(min = 48.dp) else Modifier
    val rowVerticalPadding = if (inBottomSheet) 0.dp else 4.dp

    Column(
        modifier = if (inBottomSheet) {
            Modifier
                .fillMaxWidth()
                .padding(vertical = Dimens.sm)
        } else {
            Modifier
                .width(280.dp)
                .padding(Dimens.sm)
        },
    ) {
        // Compact filter field — same dense input tier as the filter deck (§6.1.11)
        DenseTextField(
            value = filterQuery,
            onValueChange = { filterQuery = it },
            label = "Filter accounts",
            placeholder = "Filter accounts…",
            leadingIcon = Icons.Outlined.Search,
            modifier = Modifier.fillMaxWidth(),
            trailingIcon = if (filterQuery.isNotEmpty()) {
                {
                    Box(
                        modifier = Modifier
                            .size(20.dp)
                            .clickable { filterQuery = "" }
                            .semanticIconAction("Clear account filter"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Outlined.Clear,
                            contentDescription = "Clear account filter",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }
            } else {
                null
            },
        )

        Spacer(modifier = Modifier.height(Dimens.sm))

        if (noMatches) {
            Text(
                text = "No matches",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 4.dp),
            )
        }

        // Bank groups in bank-connection ordering
        for (bank in filteredLiveBanks) {
            val bankAccountIds = bank.accounts.map { it.id }
            val allBankSelected = bankAccountIds.isNotEmpty() && bankAccountIds.all { selectedIds.contains(it) }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { viewModel.toggleTransactionBankGroup(bank.accounts) }
                    .then(rowTouchTarget)
                    .padding(vertical = rowVerticalPadding),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(
                    checked = allBankSelected,
                    onCheckedChange = { viewModel.toggleTransactionBankGroup(bank.accounts) },
                    modifier = Modifier.size(28.dp),
                )
                Spacer(modifier = Modifier.width(Dimens.xs))
                Text(
                    text = "${bank.bankName} (${bank.bankCountry})",
                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
                )
            }

            for (account in bank.accounts) {
                val ibanSuffix = account.iban?.takeLast(4)?.let { " (••• $it)" } ?: ""
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { viewModel.toggleTransactionAccount(account.id) }
                        .then(rowTouchTarget)
                        .padding(
                            start = 24.dp,
                            top = if (inBottomSheet) 0.dp else 2.dp,
                            bottom = if (inBottomSheet) 0.dp else 2.dp,
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(
                        checked = selectedIds.contains(account.id),
                        onCheckedChange = { viewModel.toggleTransactionAccount(account.id) },
                        modifier = Modifier.size(24.dp),
                    )
                    Spacer(modifier = Modifier.width(Dimens.xs))
                    Text(
                        text = "${account.name}$ibanSuffix",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }

        // Trailing "Local copies" group (§6.1.11, §6.1.15) — unchecked by default
        if (filteredLocalCopies.isNotEmpty()) {
            Spacer(modifier = Modifier.height(Dimens.sm))
            val localIds = filteredLocalCopies.map { it.id }
            val allLocalSelected = localIds.isNotEmpty() && localIds.all { selectedIds.contains(it) }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { viewModel.toggleTransactionLocalCopiesGroup(filteredLocalCopies) }
                    .then(rowTouchTarget)
                    .padding(vertical = rowVerticalPadding),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(
                    checked = allLocalSelected,
                    onCheckedChange = { viewModel.toggleTransactionLocalCopiesGroup(filteredLocalCopies) },
                    modifier = Modifier.size(28.dp),
                )
                Spacer(modifier = Modifier.width(Dimens.xs))
                Text(
                    text = "Local copies",
                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            for (account in filteredLocalCopies) {
                val localIbanSuffix = account.iban?.takeLast(4)?.let { " (••• $it)" } ?: ""
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { viewModel.toggleTransactionAccount(account.id) }
                        .then(rowTouchTarget)
                        .padding(
                            start = 24.dp,
                            top = if (inBottomSheet) 0.dp else 2.dp,
                            bottom = if (inBottomSheet) 0.dp else 2.dp,
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(
                        checked = selectedIds.contains(account.id),
                        onCheckedChange = { viewModel.toggleTransactionAccount(account.id) },
                        modifier = Modifier.size(24.dp),
                    )
                    Spacer(modifier = Modifier.width(Dimens.xs))
                    Text(
                        text = "${account.name}$localIbanSuffix",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun DateFilterMenuContent(
    viewModel: AppViewModel,
    todayStr: String,
    nowMillis: Long,
    onClose: () -> Unit,
    onOpenCustomRange: () -> Unit,
) {
    Column {
        DropdownMenuItem(
            text = { Text("All time") },
            onClick = {
                viewModel.updateTransactionsDatePreset("all")
                onClose()
            },
        )
        DropdownMenuItem(
            text = { Text("Today") },
            onClick = {
                viewModel.updateTransactionsDatePreset("today", from = todayStr, to = todayStr)
                onClose()
            },
        )
        DropdownMenuItem(
            text = { Text("Last 7 days") },
            onClick = {
                val sevenDaysAgo = epochMillisToIsoDate(nowMillis - 7 * 86400000L)
                viewModel.updateTransactionsDatePreset("7d", from = sevenDaysAgo, to = todayStr)
                onClose()
            },
        )
        DropdownMenuItem(
            text = { Text("Last 30 days") },
            onClick = {
                val thirtyDaysAgo = epochMillisToIsoDate(nowMillis - 30 * 86400000L)
                viewModel.updateTransactionsDatePreset("30d", from = thirtyDaysAgo, to = todayStr)
                onClose()
            },
        )
        DropdownMenuItem(
            text = { Text("This month") },
            onClick = {
                val firstOfMonth = todayStr.substring(0, 7) + "-01"
                viewModel.updateTransactionsDatePreset("month", from = firstOfMonth, to = todayStr)
                onClose()
            },
        )
        DropdownMenuItem(
            text = { Text("Custom range…") },
            onClick = {
                // The picker dialog is owned by the deck (it must survive
                // this menu/sheet dismissal) — close the menu, then open it.
                onOpenCustomRange()
                onClose()
            },
        )
    }
}

@Composable
private fun StatusFilterMenuContent(
    viewModel: AppViewModel,
    onClose: () -> Unit,
) {
    Column {
        DropdownMenuItem(
            text = { Text("All status") },
            onClick = {
                viewModel.updateTransactionsStatusFilter("all")
                onClose()
            },
        )
        DropdownMenuItem(
            text = { Text("Booked") },
            onClick = {
                viewModel.updateTransactionsStatusFilter("BOOK")
                onClose()
            },
        )
        DropdownMenuItem(
            text = { Text("Pending") },
            onClick = {
                viewModel.updateTransactionsStatusFilter("PDNG")
                onClose()
            },
        )
    }
}

/**
 * Sticky Date Section Header with the running-balance slot (§6.1.14).
 */
@Composable
fun TimelineSectionHeader(
    dateLabel: String,
    balanceSlot: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
            .padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = dateLabel,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (balanceSlot != null) {
            balanceSlot()
        }
    }
}

/**
 * The running-balance figures on a date header (§6.1.14, §6.1.15):
 * per-currency projected end-of-day balances, stacked and decimal-aligned
 * (`labelSmall` mono), never combined across currencies. Pure-local views
 * render every figure in `onSurfaceVariant` (the archived-record convention);
 * a mixed working set carries the info glyph with its persistent tooltip.
 *
 * Figure/code split (the dashboard hero's decimal-alignment convention,
 * task 13.7): the figures and the ISO codes render as SEPARATE elements —
 * the figure column right-aligned inside a measured IntrinsicSize.Min
 * block (its width IS the widest figure), so every row's decimal
 * separator lands in the same column and magnitudes compare at a glance
 * (the ISK row's zero-fraction figure no longer pushes the others out of
 * line — codes are labels, never width-shifting the figure alignment);
 * the codes trail as a second column beside their rows.
 */
@Composable
private fun RunningBalanceFigures(result: TransactionsLogic.RunningBalanceResult) {
    val colorScheme = MaterialTheme.colorScheme
    // Ruling (j): the header figure reads exactly like the dashboard hero —
    // the shared locale formatter, not the English fallback.
    val localeTag = remember { browserLocaleTag() }
    val figureColor = if (TransactionsLogic.runningBalanceFiguresMuted(result)) {
        colorScheme.onSurfaceVariant
    } else {
        colorScheme.onSurface
    }
    val ordered = result.balances.entries.sortedBy { it.key }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Dimens.sm),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Column(
                modifier = Modifier.width(IntrinsicSize.Min),
                horizontalAlignment = Alignment.End,
            ) {
                ordered.forEach { (currency, amount) ->
                    Text(
                        text = formatAmountNumberForLocale(amount.toString(), currency, localeTag),
                        // Bundled JetBrains Mono + tnum (the §2.2 guardrail bans
                        // platform-generic font constants — wasm's Monospace
                        // resolves to SansSerif; tabular figures keep the shared
                        // right edge and decimal column).
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = jetBrainsMonoFamily(),
                            fontFeatureSettings = "tnum",
                        ),
                        color = figureColor,
                        maxLines = 1,
                    )
                }
            }
            Column {
                ordered.forEach { (currency, _) ->
                    Text(
                        text = currency,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = jetBrainsMonoFamily(),
                            fontFeatureSettings = "tnum",
                        ),
                        color = figureColor,
                        maxLines = 1,
                        modifier = Modifier.padding(start = Dimens.xs),
                    )
                }
            }
        }
        if (TransactionsLogic.shouldShowMixedSetGlyph(result)) {
            MixedSetInfoGlyph(localCopyBalances = result.localCopyBalances)
        }
    }
}

/**
 * Mixed-set info glyph (§6.1.15.2): the hero freshness glyph's metrics — a
 * non-clickable 18dp outlined `Info` icon in `onSurfaceVariant` with a
 * PERSISTENT diagnostic tooltip naming the included frozen amounts per
 * currency (§6.1.2 diagnostic persistence). Hidden for live-only and
 * pure-local working sets.
 *
 * A pure indicator, so it declares no button role (§6.1.3: the glyph is
 * non-clickable); it still carries its disclosure as an accessible name —
 * a reader who cannot hover must hear what the figure includes.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MixedSetInfoGlyph(localCopyBalances: Map<String, Double>) {
    // Ruling (j): the tooltip's figures read like every other amount on the
    // surface — the shared locale formatter.
    val localeTag = remember { browserLocaleTag() }
    val tooltipText = TransactionsLogic.mixedSetTooltipText(localCopyBalances, localeTag)
    val tooltipState = rememberTooltipState(isPersistent = true)
    LaunchedEffect(tooltipState.isVisible) {
        diagnosticTooltipOpenState.value = tooltipState.isVisible
    }
    DisposableEffect(Unit) {
        onDispose { diagnosticTooltipOpenState.value = false }
    }
    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Below),
        tooltip = { PlainTooltip { Text(tooltipText) } },
        state = tooltipState,
    ) {
        Icon(
            imageVector = Icons.Outlined.Info,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .size(18.dp)
                .semantics { contentDescription = tooltipText },
        )
    }
}

/**
 * Jump-to-Today pill (§6.1.17): 32dp tall, flat (no elevation), brass accent
 * treatment, horizontally centered. The arrow points TOWARD today — up from
 * the past, down from the future zone. Tapping animates a smooth return; the
 * threshold fade-out happens when the anchor is reached.
 */
@Composable
private fun TodayPill(
    direction: TransactionsLogic.TodayPillDirection,
    onClick: () -> Unit,
) {
    val colors = LocalBankTellerColors.current
    // Hover/press feedback follows the pill's OWN rounded geometry (§6.1.17):
    // the default ripple's rectangular bounds read as a box under a circle.
    // The chain clips before the background/border/clickable so the indication
    // layer is clipped too, and the quiet wash deepens the pill's existing 12%
    // brass fill (18% hover / 22% press) — no ripple, no elevation.
    val interactionSource = remember { MutableInteractionSource() }
    var hovered by remember { mutableStateOf(false) }
    var pressed by remember { mutableStateOf(false) }
    LaunchedEffect(interactionSource) {
        interactionSource.interactions.collect { interaction ->
            when (interaction) {
                is HoverInteraction.Enter -> hovered = true
                is HoverInteraction.Exit -> hovered = false
                is PressInteraction.Press -> pressed = true
                is PressInteraction.Release, is PressInteraction.Cancel -> pressed = false
                else -> Unit
            }
        }
    }
    val pillFill by animateColorAsState(
        targetValue = colors.brass.copy(
            alpha = when {
                pressed -> 0.22f
                hovered -> 0.18f
                else -> 0.12f
            },
        ),
        animationSpec = tween(durationMillis = if (pressed) 80 else 150),
        label = "todayPillWash",
    )
    Row(
        modifier = Modifier
            .height(32.dp)
            .clip(CircleShape)
            .background(pillFill, shape = CircleShape)
            .border(1.dp, colors.brass, shape = CircleShape)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = Dimens.md)
            .semanticIconAction("Return to today"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(
            imageVector = when (direction) {
                TransactionsLogic.TodayPillDirection.Up -> Icons.Outlined.ArrowUpward
                TransactionsLogic.TodayPillDirection.Down -> Icons.Outlined.ArrowDownward
            },
            contentDescription = null,
            tint = colors.brassText,
            modifier = Modifier.size(16.dp),
        )
        Text(
            text = "Today",
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
            color = colors.brassText,
        )
    }
}

/**
 * The upcoming horizon divider (§6.1.16).
 * 36dp row, 12% brass wash, dashed hairline top+bottom, bronze label, trailing "View" (omitted on mobile).
 * Re-labeling by viewing direction ("Present timeline begins below" once scrolled into the future zone).
 */
@Composable
fun UpcomingHorizonDivider(
    upcomingCount: Int,
    isLookingFromPresent: Boolean,
    isCompact: Boolean,
    onClick: () -> Unit,
) {
    val brassColor = LocalBankTellerColors.current.brass
    val brassTextColor = LocalBankTellerColors.current.brassText
    val brassBorderColor = LocalBankTellerColors.current.brassText.copy(alpha = 0.55f)

    val label = TransactionsLogic.upcomingHorizonDividerLabel(upcomingCount, isLookingFromPresent)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(36.dp)
            .background(brassColor.copy(alpha = 0.12f))
            .dashedHairlineBorder(width = 1.dp, color = brassBorderColor)
            .clickable(onClick = onClick)
            .padding(horizontal = Dimens.md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = if (isLookingFromPresent) Icons.Outlined.North else Icons.Outlined.South,
                contentDescription = null,
                modifier = Modifier.size(14.dp),
                tint = brassTextColor,
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                color = brassTextColor,
            )
        }

        if (!isCompact) {
            Text(
                text = "View",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
                color = brassTextColor,
                textDecoration = TextDecoration.Underline,
            )
        }
    }
}

/** Corner radius of the quiet row wash (`shapes.small`, 3dp). */
private val RowWashCornerRadius = 3.dp

/**
 * Paints the quiet row wash as a BOUNDED rounded surface inset from the row's
 * outer bounds by the standard surface margin ([Dimens.sm]) on every side.
 * Drawn over the content (Material's state-layer convention), so the wash
 * never clips at the row edge beside the 32dp direction anchor.
 */
private fun Modifier.rowWash(color: Color): Modifier = drawWithContent {
    drawContent()
    if (color.alpha <= 0f) return@drawWithContent
    val inset = Dimens.sm.toPx()
    val corner = RowWashCornerRadius.toPx()
    if (size.width <= inset * 2f || size.height <= inset * 2f) return@drawWithContent
    drawRoundRect(
        color = color,
        topLeft = Offset(inset, inset),
        size = Size(size.width - inset * 2f, size.height - inset * 2f),
        cornerRadius = CornerRadius(corner, corner),
    )
}

/**
 * Transaction list item (§6.1.9, §6.1.10, §6.1.12, §6.1.15, §6.2.3):
 * - Two-line ledger row
 * - 32dp visual anchor
 * - Fallback headline chain
 * - Metadata subline with clean segment omission
 * - Right-aligned mono tabular figures with explicit + / - sign
 * - Pending pill and Local copy tag
 * - In-place read-only detail drawer with copy affordance
 * - Fixed row footprint (zero layout shift between pending and booked)
 */
@Composable
fun TransactionRow(item: TransactionItem) {
    var expanded by remember { mutableStateOf(false) }
    val localeTag = remember { browserLocaleTag() }
    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = tween(durationMillis = 200),
    )

    val isCredit = remember(item.creditDebitIndicator, item.amount) {
        TransactionsLogic.isCredit(item.creditDebitIndicator, item.amount)
    }
    val isPending = remember(item.status) {
        TransactionsLogic.isPending(item.status)
    }

    val headlineUsedRemittance = remember(item.counterpartyName, item.counterpartyIban, item.remittanceInformation) {
        TransactionsLogic.headlineUsedRemittance(
            item.counterpartyName,
            item.counterpartyIban,
            item.remittanceInformation,
        )
    }

    val headline = remember(item.counterpartyName, item.counterpartyIban, item.remittanceInformation) {
        TransactionsLogic.transactionHeadline(
            item.counterpartyName,
            item.counterpartyIban,
            item.remittanceInformation,
        )
    }

    val subline = remember(item.remittanceInformation, item.accountName, headlineUsedRemittance) {
        TransactionsLogic.metadataSubline(
            remittanceInformation = item.remittanceInformation,
            accountName = item.accountName,
            headlineUsedRemittance = headlineUsedRemittance,
        )
    }

    val amountText = remember(item.amount, item.currency, isCredit, localeTag) {
        TransactionsLogic.formatAmountText(item.amount, item.currency, isCredit, localeTag)
    }

    val colors = LocalBankTellerColors.current
    val colorScheme = MaterialTheme.colorScheme
    val amountColor = remember(isCredit, isPending, item.isLocalCopy, colors, colorScheme) {
        TransactionsLogic.amountColor(
            isCredit = isCredit,
            isPending = isPending,
            isLocalCopy = item.isLocalCopy,
            colors = colors,
            colorScheme = colorScheme,
        )
    }

    // Row hover/press feedback: the §6.1.7 nav-row precedent replaces the
    // default ripple. The wash is a bounded shapes.small surface inset Dimens.sm
    // from the row's OUTER bounds (the standard surface margin) and it spans
    // the WHOLE row — the 32dp direction anchor at the left and the mono
    // amount at the right both sit INSIDE it. The content carries a matching
    // Dimens.md inset (applied AFTER `rowWash`, so the wash still paints the
    // full row): because that inset is larger than the wash's own Dimens.sm
    // margin, the wash visibly floats 8dp clear of the content on ALL FOUR
    // sides — the equal vertical/horizontal margin every other shadowed
    // element carries (defect 9.11b: with the row's old 8dp vertical padding
    // the wash's inner band coincided with the text, so the top/bottom edges
    // read flush with the content while the 16dp horizontal padding left a
    // margin). The expanded drawer lives in the same padded Column and aligns
    // to that inset. Rows never lift or cast (§8.3).
    val washInteraction = remember { MutableInteractionSource() }
    var washHovered by remember { mutableStateOf(false) }
    var washPressed by remember { mutableStateOf(false) }
    LaunchedEffect(washInteraction) {
        washInteraction.interactions.collect { interaction ->
            when (interaction) {
                is HoverInteraction.Enter -> washHovered = true
                is HoverInteraction.Exit -> washHovered = false
                is PressInteraction.Press -> washPressed = true
                is PressInteraction.Release, is PressInteraction.Cancel -> washPressed = false
                else -> Unit
            }
        }
    }
    val rowWashColor by animateColorAsState(
        targetValue = when {
            washPressed -> MaterialTheme.colorScheme.onSurface.copy(alpha = WashScale.Row.pressAlpha)
            washHovered -> MaterialTheme.colorScheme.onSurface.copy(alpha = WashScale.Row.hoverAlpha)
            else -> Color.Transparent
        },
        animationSpec = tween(durationMillis = if (washPressed) 80 else 150),
        label = "transactionRowWash",
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .rowWash(rowWashColor)
            .clickable(
                interactionSource = washInteraction,
                indication = null,
            ) { expanded = !expanded }
            .padding(start = Dimens.md, end = Dimens.md, top = Dimens.md, bottom = Dimens.md),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // 32dp Visual Direction Anchor
            DirectionAnchor(
                isCredit = isCredit,
                isPending = isPending,
            )

            Spacer(modifier = Modifier.width(Dimens.sm))

            // Two-line headline and metadata subline
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.Center,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = headline,
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (isPending) {
                        PendingPill()
                    }
                    if (item.isLocalCopy) {
                        LocalCopyTag()
                    }
                }

                if (subline.isNotBlank()) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = subline,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Spacer(modifier = Modifier.width(Dimens.md))

            // Right-aligned mono tabular amount (§2.2, §6.1.10)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = amountText,
                    // Bundled JetBrains Mono + tnum (§2.2, §6.1.10 — the §2.2
                    // guardrail bans platform-generic font constants: wasm's
                    // Monospace resolves to SansSerif, not mono at all; tabular
                    // figures align the amount column down the stream).
                    style = MaterialTheme.typography.bodyLarge.copy(
                        fontFamily = jetBrainsMonoFamily(),
                        fontFeatureSettings = "tnum",
                        fontStyle = if (isPending) FontStyle.Italic else FontStyle.Normal,
                    ),
                    color = amountColor,
                )
                Icon(
                    imageVector = Icons.Outlined.ExpandMore,
                    contentDescription = null,
                    modifier = Modifier
                        .size(16.dp)
                        .rotate(chevronRotation),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        // In-place read-only detail drawer (§6.2.3)
        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically(tween(200)) + fadeIn(tween(200)),
            exit = shrinkVertically(tween(200)) + fadeOut(tween(200)),
        ) {
            TransactionDetailDrawer(item = item)
        }
    }
}

/**
 * 32dp Visual Anchor Box:
 * - Credit: 12% emerald wash, downward arrow in emerald
 * - Debit: surfaceContainer wash, upward arrow in onSurfaceVariant
 * - Pending: 12% brass wash, clock glyph in brassText
 */
@Composable
private fun DirectionAnchor(
    isCredit: Boolean,
    isPending: Boolean,
) {
    val colors = LocalBankTellerColors.current
    val (bg, iconColor, icon) = when {
        isPending -> Triple(
            colors.brass.copy(alpha = 0.12f),
            colors.brassText,
            Icons.Outlined.Schedule,
        )
        isCredit -> Triple(
            colors.emerald.copy(alpha = 0.12f),
            colors.emerald,
            Icons.Outlined.ArrowDownward,
        )
        else -> Triple(
            MaterialTheme.colorScheme.surfaceContainer,
            MaterialTheme.colorScheme.onSurfaceVariant,
            Icons.Outlined.ArrowUpward,
        )
    }

    Box(
        modifier = Modifier
            .size(32.dp)
            .background(bg, shape = BankTellerShapes.small),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(16.dp),
            tint = iconColor,
        )
    }
}

/**
 * Pending pill (§6.1.12):
 * - Outlined clock glyph ~13dp
 * - "Pending" in bronze brassText
 * - 12% brass opaque pill
 */
@Composable
private fun PendingPill() {
    val brassColor = LocalBankTellerColors.current.brass
    val brassTextColor = LocalBankTellerColors.current.brassText

    Row(
        modifier = Modifier
            .height(18.dp)
            .background(brassColor.copy(alpha = 0.12f), shape = BankTellerShapes.small)
            .padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(
            imageVector = Icons.Outlined.Schedule,
            contentDescription = null,
            modifier = Modifier.size(12.dp),
            tint = brassTextColor,
        )
        Text(
            text = "Pending",
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 10.sp,
                fontWeight = FontWeight.Medium,
            ),
            color = brassTextColor,
        )
    }
}

/**
 * Local copy tag (§6.1.15):
 * Frozen figures in onSurfaceVariant, surfaceContainer background.
 */
@Composable
private fun LocalCopyTag() {
    Box(
        modifier = Modifier
            .height(18.dp)
            .background(
                MaterialTheme.colorScheme.surfaceContainer,
                shape = BankTellerShapes.small,
            )
            .padding(horizontal = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "Local copy",
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 10.sp,
                fontWeight = FontWeight.Medium,
            ),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * In-place read-only detail drawer (§6.2.3) with copy affordance.
 */
@Composable
private fun TransactionDetailDrawer(item: TransactionItem) {
    var copiedConfirmation by remember { mutableStateOf(false) }
    val coroutineScope = rememberCoroutineScope()
    val localeTag = remember { browserLocaleTag() }
    val isCredit = remember(item.creditDebitIndicator, item.amount) {
        TransactionsLogic.isCredit(item.creditDebitIndicator, item.amount)
    }
    // Dynamic role labels (ruling (h)): a credit's counterparty is the
    // Sender (money-in), a debit's is the Receiver (money-out).
    val roleLabel = TransactionsLogic.counterpartyRoleLabel(isCredit)

    val formattedDetailsText = remember(item, localeTag, roleLabel) {
        buildString {
            appendLine("Transaction Details")
            appendLine("-------------------")
            if (!item.counterpartyName.isNullOrBlank()) appendLine("$roleLabel: ${item.counterpartyName}")
            if (!item.counterpartyIban.isNullOrBlank()) appendLine("$roleLabel IBAN: ${item.counterpartyIban}")
            appendLine("Amount: ${TransactionsLogic.formatAmountText(item.amount, item.currency, isCredit, localeTag)}")
            appendLine("Status: ${item.status}")
            if (!item.bookingDate.isNullOrBlank()) {
                appendLine("Booking date: ${TransactionsLogic.formatIsoDateLong(item.bookingDate, localeTag)}")
            }
            if (!item.valueDate.isNullOrBlank()) {
                appendLine("Value date: ${TransactionsLogic.formatIsoDateLong(item.valueDate, localeTag)}")
            }
            if (!item.transactionDate.isNullOrBlank()) {
                appendLine("Transaction date: ${TransactionsLogic.formatIsoDateLong(item.transactionDate, localeTag)}")
            }
            appendLine("Account: ${item.accountName} (${item.bankName})")
            if (item.remittanceInformation.isNotEmpty()) {
                appendLine("Payment reference:")
                item.remittanceInformation.forEach { appendLine("  $it") }
            }
        }
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = Dimens.sm),
        shape = BankTellerShapes.small,
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(modifier = Modifier.padding(Dimens.md)) {
            // Amount row (review-pass ruling, task 3.7): the drawer's primary
            // financial figure, rendered — previously the amount existed only
            // in the copy-export string. JetBrains Mono + tnum per §2.2's
            // financial-figures rule (the same mono ledger font as the
            // dashboard hero and the row amounts).
            DetailMetaRow(
                label = "Amount",
                value = TransactionsLogic.formatAmountText(item.amount, item.currency, isCredit, localeTag),
                valueStyle = MaterialTheme.typography.bodySmall.copy(
                    fontFamily = jetBrainsMonoFamily(),
                    fontFeatureSettings = "tnum",
                ),
            )
            Spacer(modifier = Modifier.height(Dimens.sm))

            // Remittance lines if present
            if (item.remittanceInformation.isNotEmpty()) {
                Text(
                    text = "Payment reference",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(2.dp))
                for (line in item.remittanceInformation) {
                    Text(
                        text = line,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                Spacer(modifier = Modifier.height(Dimens.sm))
            }

            // Key-value metadata rows
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    if (!item.bookingDate.isNullOrBlank()) {
                        DetailMetaRow(
                            label = "Booking date",
                            value = TransactionsLogic.formatIsoDateLong(item.bookingDate, localeTag),
                        )
                    }
                    if (!item.valueDate.isNullOrBlank()) {
                        DetailMetaRow(
                            label = "Value date",
                            value = TransactionsLogic.formatIsoDateLong(item.valueDate, localeTag),
                        )
                    }
                    if (!item.transactionDate.isNullOrBlank()) {
                        DetailMetaRow(
                            label = "Transaction date",
                            value = TransactionsLogic.formatIsoDateLong(item.transactionDate, localeTag),
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    DetailMetaRow(label = "Bank & Account", value = "${item.bankName} · ${item.accountName}")
                    if (!item.counterpartyIban.isNullOrBlank()) {
                        DetailMetaRow(label = "$roleLabel IBAN", value = item.counterpartyIban)
                    }
                }
            }

            Spacer(modifier = Modifier.height(Dimens.sm))

            // Copy Affordance (semanticIconAction named)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier
                        .clickable {
                            copyToClipboard(formattedDetailsText)
                            copiedConfirmation = true
                            coroutineScope.launch {
                                delay(2000)
                                copiedConfirmation = false
                            }
                        }
                        .semanticIconAction("Copy transaction details")
                        .padding(horizontal = Dimens.sm, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = if (copiedConfirmation) Icons.Outlined.Check else Icons.Outlined.ContentCopy,
                        contentDescription = "Copy transaction details",
                        modifier = Modifier.size(14.dp),
                        tint = if (copiedConfirmation) LocalBankTellerColors.current.emerald else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = if (copiedConfirmation) "Copied!" else "Copy details",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                        color = if (copiedConfirmation) LocalBankTellerColors.current.emerald else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun DetailMetaRow(label: String, value: String, valueStyle: TextStyle? = null) {
    Column(modifier = Modifier.padding(vertical = 2.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            // Default: the drawer's body style. The Amount row passes the
            // mono-ledger override (§2.2 financial figures, task 3.7).
            style = valueStyle ?: MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

/**
 * Dashed hairline border modifier for the upcoming horizon divider (§6.1.16).
 */
private fun Modifier.dashedHairlineBorder(width: Dp, color: Color) = drawBehind {
    val strokeWidthPx = width.toPx()
    val pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 6f), 0f)

    // Top border
    drawLine(
        color = color,
        start = Offset(0f, strokeWidthPx / 2),
        end = Offset(size.width, strokeWidthPx / 2),
        strokeWidth = strokeWidthPx,
        pathEffect = pathEffect,
    )
    // Bottom border
    drawLine(
        color = color,
        start = Offset(0f, size.height - strokeWidthPx / 2),
        end = Offset(size.width, size.height - strokeWidthPx / 2),
        strokeWidth = strokeWidthPx,
        pathEffect = pathEffect,
    )
}

/**
 * Hermetic calculation converting epoch milliseconds to "YYYY-MM-DD" ISO format.
 */
fun epochMillisToIsoDate(millis: Long): String {
    var days = (millis / (1000 * 60 * 60 * 24)).toInt()
    var y = 1970
    while (true) {
        val leap = (y % 4 == 0 && (y % 100 != 0 || y % 400 == 0))
        val daysInYear = if (leap) 366 else 365
        if (days < daysInYear) break
        days -= daysInYear
        y++
    }
    val leap = (y % 4 == 0 && (y % 100 != 0 || y % 400 == 0))
    val daysInMonth = intArrayOf(31, if (leap) 29 else 28, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31)
    var m = 1
    for (dim in daysInMonth) {
        if (days < dim) break
        days -= dim
        m++
    }
    val d = days + 1
    val mm = if (m < 10) "0$m" else "$m"
    val dd = if (d < 10) "0$d" else "$d"
    return "$y-$mm-$dd"
}
