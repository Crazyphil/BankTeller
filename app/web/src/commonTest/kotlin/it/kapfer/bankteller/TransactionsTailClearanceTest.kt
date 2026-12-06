package it.kapfer.bankteller

import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Tail-clearance arithmetic (transaction-sync task 9.10): the spacer below the
 * end-of-stream stamp is exactly the deficit that lets the earliest day's
 * sticky header reach the top of the viewport — never gratuitous blank — and
 * never less than the floating Today pill's occlusion zone, so the stamp and
 * the earliest rows scroll fully clear of the pill (amended spec). Also pins
 * the occlusion floor's rendering-site contract and the Today pill's landing
 * anchor (both scroll-affordance wirings).
 *
 * Pure arithmetic with zero browser/ViewModel dependencies, so it runs in the
 * hermetic `:app:web:jvmTest` filter (the whitelist in build.gradle.kts).
 */
class TransactionsTailClearanceTest {

    /** The floated pill zone: 32dp pill + 8dp tab-bar offset + 8dp cushion. */
    private val pillZonePx = 48

    @Test
    fun clearance_is_the_exact_deficit() {
        // 800px viewport, 544px earliest group (header + rows), 56px stamp
        // → a 200px deficit, which already exceeds the 48px pill zone.
        assertEquals(
            200,
            TransactionsLogic.tailClearance(
                viewportPx = 800,
                lastGroupContentPx = 544,
                stampPx = 56,
                pillZonePx = pillZonePx,
            ),
        )
    }

    @Test
    fun clearance_is_the_pill_zone_when_group_and_stamp_fill_the_viewport() {
        // 600 - 544 - 56 = 0: the deficit floor is zero, but the pill's
        // 48px occlusion zone is the real floor — the stamp must never be
        // permanently occluded.
        assertEquals(
            48,
            TransactionsLogic.tailClearance(
                viewportPx = 600,
                lastGroupContentPx = 544,
                stampPx = 56,
                pillZonePx = pillZonePx,
            ),
        )
    }

    @Test
    fun clearance_never_goes_negative_and_never_below_the_pill_zone() {
        // A tall earliest group plus the stamp exceeds the viewport.
        assertEquals(
            48,
            TransactionsLogic.tailClearance(
                viewportPx = 400,
                lastGroupContentPx = 544,
                stampPx = 56,
                pillZonePx = pillZonePx,
            ),
        )
    }

    @Test
    fun clearance_floor_matches_the_pill_occlusion_constant() {
        // The pure function's floor and the shared constant cannot drift.
        assertEquals(48f, TransactionsLogic.TODAY_PILL_OCCLUSION_ZONE.value)
    }

    @Test
    fun effective_clearance_is_the_pill_zone_when_the_deficit_is_uncomputable() {
        // The regression this pins (third manual-verification round): when the
        // earliest group is taller than the viewport it can never be fully
        // visible, so the measured deficit is 0 — an uncomputable path, not a
        // "no clearance needed" answer. The rendering site must still emit the
        // pill zone, otherwise the spacer never renders and the end-of-stream
        // stamp pins permanently under the floating Today pill.
        assertEquals(
            48,
            TransactionsLogic.effectiveTailClearance(
                measuredPx = 0,
                pillZonePx = pillZonePx,
            ),
        )
    }

    @Test
    fun effective_clearance_keeps_the_larger_measured_deficit() {
        // A computable deficit above the pill zone is never shrunk by the
        // floor.
        assertEquals(
            200,
            TransactionsLogic.effectiveTailClearance(
                measuredPx = 200,
                pillZonePx = pillZonePx,
            ),
        )
    }

    @Test
    fun today_pill_lands_on_the_tab_open_anchor() {
        // User ruling (third manual-verification round): the pill's tap lands
        // at the divider with the future zone's rows above it — the same index
        // as a fresh tab open — not on today's section header further down.
        assertEquals(
            5,
            TransactionsLogic.todayPillTargetIndex(hasDivider = true, dividerIndex = 5),
        )
    }

    @Test
    fun today_pill_lands_at_the_stream_top_without_a_future_zone() {
        // No divider exists, so the tab-open anchor is the list's first item —
        // never a stale divider index.
        assertEquals(
            0,
            TransactionsLogic.todayPillTargetIndex(hasDivider = false, dividerIndex = 5),
        )
    }
}
