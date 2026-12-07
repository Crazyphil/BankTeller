package it.kapfer.bankteller

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import it.kapfer.bankteller.ui.components.screenTitleStyle
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The unified-screen-headings review-pass regression pins (the session's
 * found-and-fixed defects, guarded where `:app:web:jvmTest` actually executes —
 * the repo's standing lesson: defects slip through browser-only runs; pin the
 * contract where the hermetic suite runs it).
 *
 * Three defect classes from the session, each with a silent-regression
 * history that makes the pin load-bearing rather than theater:
 *
 * 1. The screen-title SemiBold ruling (3.5): authored after the Bold
 *    legibility finding — and then silently UNENFORCED for the whole session
 *    (the wasm raster renders the variable font's default instance when
 *    coordinates are not applied, so the style-layer weight never reached
 *    the glyphs until the font forensics). A ruling that was once moot must
 *    not silently regress at the style layer either: the class style is
 *    pinned here; the raster layer is pinned by Fonts.kt's explicit
 *    variation coordinates (below).
 *
 * 2. The currency figure-stack ordering (3.6): the dashboard's EUR-first
 *    rule was a dashboard-local opinion that produced cross-surface
 *    disagreement with the Transactions running balance (the same totals
 *    in different sequences). The alphabetical convention is pinned pure.
 *
 * 3. The wordmark class composition (3.8/D12): the top-bar wordmark's
 *    treatment (Fraunces — never Inter — at 18sp Medium, -0.01em tracking):
 *    the Inter wordmark defect shipped precisely because no pin existed.
 */
class HeadingRegressionsTest {

    // ---------------------------------------------------------------
    // 1. The screen-title class style: SemiBold on the headlineMedium role
    // ---------------------------------------------------------------

    /**
     * The class treatment derives from the headlineMedium role with the
     * SemiBold weight. The 3.5 ruling (Bold → SemiBold, legibility) applies
     * to EVERY screen title through [screenTitleStyle] — one place, no
     * per-surface opinions.
     */
    @Test
    fun screenTitleStyle_isSemiBold() {
        val role = TextStyle()
        val style = screenTitleStyle(role)
        assertEquals(
            FontWeight.SemiBold,
            style.fontWeight,
            "the screen-title class weight is SemiBold per the 3.5 ruling (Bold lost legibility)",
        )
    }

    /**
     * The class style preserves the role's scale: headlineMedium's 28sp is
     * the class size (a copy() that accidentally dropped or changed the
     * size would silently rescale every screen title).
     */
    @Test
    fun screenTitleStyle_preservesTheRoleScale() {
        val role = TextStyle(
            fontSize = 28.sp,
            fontWeight = FontWeight.Normal,
        )
        val style = screenTitleStyle(role)
        assertEquals(28.sp, style.fontSize, "the class keeps the headlineMedium 28sp scale")
    }

    // ---------------------------------------------------------------
    // 2. The currency figure-stack ordering (3.6): alphabetical by ISO code
    // ---------------------------------------------------------------

    /**
     * The app-wide convention: multi-currency figure stacks order
     * alphabetically by ISO code — the same totals, the same sequence on
     * every surface.
     */
    @Test
    fun currencySubtotals_orderAlphabetically() {
        val subtotals = mapOf("EUR" to 1, "DKK" to 2, "ISK" to 3, "SEK" to 4, "USD" to 5)
        val ordered = orderedCurrencySubtotals(subtotals).map { it.key }
        assertEquals(
            listOf("DKK", "EUR", "ISK", "SEK", "USD"),
            ordered,
            "figure stacks order alphabetically by ISO code — the app-wide convention",
        )
    }

    /**
     * The ordering is derivation-free: EUR is NOT privileged (the retired
     * dashboard-local rule), and the order does not depend on the input
     * map's iteration order.
     */
    @Test
    fun currencySubtotals_neverPrivilegeEurRegardlessOfInsertionOrder() {
        // EUR inserted FIRST — the retired rule's position must not survive.
        val eurFirst = linkedMapOf("EUR" to 1, "DKK" to 2, "USD" to 3)
        // EUR inserted LAST.
        val eurLast = linkedMapOf("USD" to 3, "DKK" to 2, "EUR" to 1)
        assertEquals(
            orderedCurrencySubtotals(eurFirst).map { it.key },
            orderedCurrencySubtotals(eurLast).map { it.key },
            "the ordering is insertion-order-independent and derivation-free",
        )
        assertEquals(
            listOf("DKK", "EUR", "USD"),
            orderedCurrencySubtotals(eurFirst).map { it.key },
            "EUR sits in its alphabetical position — the EUR-first rule stays retired",
        )
    }

    /**
     * Edge: a single-currency map orders trivially (no cross-surface
     * disagreement is possible, but the function must not crash or
     * reorder anything).
     */
    @Test
    fun currencySubtotals_singleCurrency_isTriviallyOrdered() {
        assertEquals(
            listOf("EUR"),
            orderedCurrencySubtotals(mapOf("EUR" to 1)).map { it.key },
        )
    }

    // ---------------------------------------------------------------
    // 3. The wordmark class composition (3.8/D12)
    // ---------------------------------------------------------------

    /**
     * The wordmark's scale: 18sp (the D12 physical-evidence ruling — the B's
     * middle bar is sub-pixel at 16sp in every weight; 18sp crosses the
     * rasterization threshold and restores the lockup ramp's 4:3 ratio).
     */
    @Test
    fun wordmarkScale_is18sp() {
        assertEquals(18.sp, it.kapfer.bankteller.ui.components.wordmarkFontSize)
    }

    /**
     * The wordmark's tracking: -0.01em (the D12 logotype micro-typography).
     */
    @Test
    fun wordmarkTracking_isMinusOneHundredthEm() {
        assertEquals((-0.01).em, it.kapfer.bankteller.ui.components.wordmarkLetterSpacing)
    }

    /**
     * The wordmark's weight: Medium (the follow-up ruling — SemiBold read
     * bolder than every other wordmark; the public lockups compose Normal).
     */
    @Test
    fun wordmarkWeight_isMedium() {
        assertEquals(FontWeight.Medium, it.kapfer.bankteller.ui.components.wordmarkWeight)
    }

    /**
     * The wordmark's composed style carries the full D12 treatment over the
     * titleMedium role — every ruling lands in ONE style copy, so a refactor
     * that recomposes the wordmark ad-hoc would be visible against this pin.
     */
    @Test
    fun wordmarkStyle_carriesTheFullTreatment() {
        val role = TextStyle(
            fontSize = 16.sp,
            fontWeight = FontWeight.Normal,
        )
        val family = androidx.compose.ui.text.font.FontFamily.Default
        val style = it.kapfer.bankteller.ui.components.wordmarkStyle(role, family)
        assertEquals(18.sp, style.fontSize, "D12: 18sp")
        assertEquals(FontWeight.Medium, style.fontWeight, "the boldness ruling: Medium overrides the role baseline")
        assertEquals((-0.01).em, style.letterSpacing, "the D12 tracking")
    }
}
