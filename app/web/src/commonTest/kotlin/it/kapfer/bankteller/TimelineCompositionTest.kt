package it.kapfer.bankteller

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Regression pins for the two composition rules extracted out of
 * `TransactionsScreen` into [TransactionsLogic]:
 *
 * - **9.14** — future-zone / timeline composition gating
 *   ([TransactionsLogic.timelineComposition]): the Upcoming Horizon Divider
 *   renders ONLY when settled rows exist alongside the future zone, and the
 *   Today pill's existence gate follows the same condition. A future-only
 *   filtered set has no settled zone to separate from, so neither the divider
 *   nor the pill may render over it (the shipped defect rendered the divider
 *   over a settled-less list and pointed the pill at a non-existent anchor).
 * - **9.16** — custom-range dialog pre-seed
 *   ([TransactionsLogic.initialDateRangeSelection]): with a custom preset
 *   active the dialog opens on the stored range, and an end seed NEVER rides
 *   without a successfully parsed start (M3's `setSelection` rejects
 *   end-without-start). With no custom preset it opens empty.
 *
 * Pure arithmetic with zero browser/ViewModel dependencies, so it runs in the
 * hermetic `:app:web:jvmTest` filter (the whitelist in build.gradle.kts).
 */
class TimelineCompositionTest {

    // -------------------------------------------------------------------------
    // 9.14 — future-zone / timeline composition gating
    // -------------------------------------------------------------------------

    @Test
    fun future_zone_with_settled_rows_renders_divider_after_future_zone() {
        val composition = TransactionsLogic.timelineComposition(
            futureItemsCount = 5,
            settledItemsCount = 3,
            hasUpcoming = true,
        )
        assertTrue(composition.dividerVisible)
        // future zone (5) + the divider row (1).
        assertEquals(6, composition.settledStartIndex)
        assertEquals(9, composition.contentRows)
        assertTrue(composition.hasTodayAnchor)
    }

    @Test
    fun future_zone_without_settled_rows_hides_divider_and_pill() {
        // The pinned defect: a future-only filtered set has nothing to
        // separate from — no divider row is composed and no today anchor
        // exists, so the settled stream starts at the future zone's end.
        val composition = TransactionsLogic.timelineComposition(
            futureItemsCount = 4,
            settledItemsCount = 0,
            hasUpcoming = true,
        )
        assertFalse(composition.dividerVisible)
        assertEquals(4, composition.settledStartIndex)
        assertEquals(4, composition.contentRows)
        assertFalse(composition.hasTodayAnchor)
    }

    @Test
    fun no_upcoming_with_settled_rows_hides_divider_but_keeps_anchor() {
        val composition = TransactionsLogic.timelineComposition(
            futureItemsCount = 0,
            settledItemsCount = 7,
            hasUpcoming = false,
        )
        assertFalse(composition.dividerVisible)
        assertEquals(0, composition.settledStartIndex)
        assertEquals(7, composition.contentRows)
        assertTrue(composition.hasTodayAnchor)
    }

    @Test
    fun empty_timeline_composes_nothing() {
        val composition = TransactionsLogic.timelineComposition(
            futureItemsCount = 0,
            settledItemsCount = 0,
            hasUpcoming = false,
        )
        assertFalse(composition.dividerVisible)
        assertEquals(0, composition.settledStartIndex)
        assertEquals(0, composition.contentRows)
        assertFalse(composition.hasTodayAnchor)
    }

    @Test
    fun composition_arithmetic_is_consistent_across_combinations() {
        for (future in 0..4) {
            for (settled in 0..4) {
                for (hasUpcoming in listOf(false, true)) {
                    val composition = TransactionsLogic.timelineComposition(
                        futureItemsCount = future,
                        settledItemsCount = settled,
                        hasUpcoming = hasUpcoming,
                    )
                    val expectedDivider = hasUpcoming && settled > 0
                    assertEquals(expectedDivider, composition.dividerVisible)
                    assertEquals(
                        future + (if (expectedDivider) 1 else 0),
                        composition.settledStartIndex,
                    )
                    // Content rows are exactly the stream: future zone, the
                    // divider when composed, then every settled row.
                    assertEquals(
                        composition.settledStartIndex + settled,
                        composition.contentRows,
                    )
                    assertEquals(settled > 0, composition.hasTodayAnchor)
                }
            }
        }
    }

    // -------------------------------------------------------------------------
    // 9.16 — custom-range dialog pre-seed
    // -------------------------------------------------------------------------

    @Test
    fun custom_range_with_valid_pair_seeds_both_sides() {
        // Hard-coded UTC midnights so a regression in the ISO→millis mapping
        // itself trips, not just a change in the seed rule:
        // 2026-11-08T00:00:00Z and 2026-11-15T00:00:00Z.
        val (start, end) = TransactionsLogic.initialDateRangeSelection(
            customRangeActive = true,
            fromIso = "2026-11-08",
            toIso = "2026-11-15",
        )
        assertEquals(1_794_096_000_000L, start)
        assertEquals(1_794_700_800_000L, end)
    }

    @Test
    fun custom_range_without_start_never_seeds_end() {
        // setSelection rejects an end without a start: a stored end alone must
        // not leak into the dialog.
        val (start, end) = TransactionsLogic.initialDateRangeSelection(
            customRangeActive = true,
            fromIso = null,
            toIso = "2026-11-15",
        )
        assertEquals(null, start)
        assertEquals(null, end)
    }

    @Test
    fun custom_range_with_invalid_start_seeds_nothing() {
        val (start, end) = TransactionsLogic.initialDateRangeSelection(
            customRangeActive = true,
            fromIso = "garbage",
            toIso = "2026-11-15",
        )
        assertEquals(null, start)
        assertEquals(null, end)
    }

    @Test
    fun custom_range_with_valid_start_and_invalid_end_seeds_start_only() {
        val (start, end) = TransactionsLogic.initialDateRangeSelection(
            customRangeActive = true,
            fromIso = "2026-11-08",
            toIso = "not-a-date",
        )
        assertEquals(1_794_096_000_000L, start)
        assertEquals(null, end)
    }

    @Test
    fun inactive_preset_opens_the_dialog_empty() {
        val (start, end) = TransactionsLogic.initialDateRangeSelection(
            customRangeActive = false,
            fromIso = "2026-11-08",
            toIso = "2026-11-15",
        )
        assertEquals(null, start)
        assertEquals(null, end)
    }
}
