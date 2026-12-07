package it.kapfer.bankteller.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import it.kapfer.bankteller.frauncesFamily
import it.kapfer.bankteller.ui.theme.Dimens

/**
 * The chrome wordmark's logotype composition (D12, designer-ruled,
 * user-ratified): Fraunces at 18sp, Medium, with -0.01em letterspacing.
 *
 * The constants are internal and exposed for the regression pins
 * (HeadingRegressionsTest): each value carries a ruling history —
 * the size is the physical-evidence ruling (Fraunces's B middle bar is
 * a sub-pixel stroke at 16sp in EVERY weight; 18sp crosses the
 * rasterization threshold and restores the lockup ramp's 4:3 ratio),
 * the weight is the follow-up boldness ruling (SemiBold read bolder
 * than every other wordmark; the public lockups compose Normal), and
 * the family is the 3.8 ruling (the wordmark is ALWAYS Fraunces — the
 * former Inter composition was the app's only sans-serif brand
 * occurrence).
 */
internal val wordmarkFontSize = 18.sp
internal val wordmarkLetterSpacing = (-0.01).em
internal val wordmarkWeight = FontWeight.Medium

/**
 * The wordmark's composed style, derived from the titleMedium role (the
 * chrome scale's baseline) with the D12 logotype treatment. Pure over the
 * role's style and family so the composition is unit-testable — the family
 * is passed in because the bundled families resolve in a composition
 * context (@Composable).
 */
internal fun wordmarkStyle(titleMedium: TextStyle, family: androidx.compose.ui.text.font.FontFamily): TextStyle =
    titleMedium.copy(
        fontSize = wordmarkFontSize,
        fontWeight = wordmarkWeight,
        fontFamily = family,
        letterSpacing = wordmarkLetterSpacing,
    )

/**
 * Lightweight app chrome (task 5.2, design D15) — NOT an M3 `TopAppBar` and NOT
 * wrapped in `Scaffold`. A simple `Row` with the theme-aware logo + "BankTeller"
 * wordmark on the left and an optional [actions] slot on the right. Transparent
 * background, no elevation, no shadow.
 *
 * The wordmark renders per [wordmarkStyle] — Fraunces 18sp Medium with
 * -0.01em tracking (D12). The utility controls (theme toggle, logout) keep
 * their smaller scales — the wordmark is the shell's dedicated logotype
 * anchor.
 */
@Composable
fun BrandedTopBar(
    modifier: Modifier = Modifier,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Dimens.sm),
        ) {
            BrandLogo(size = Dimens.lg)
            Text(
                text = "BankTeller",
                style = wordmarkStyle(
                    MaterialTheme.typography.titleMedium,
                    frauncesFamily(),
                ),
            )
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Dimens.xs),
        ) {
            actions()
        }
    }
}
