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
import androidx.compose.ui.text.font.FontWeight
import it.kapfer.bankteller.frauncesFamily
import it.kapfer.bankteller.ui.theme.Dimens

/**
 * Lightweight app chrome (task 5.2, design D15) — NOT an M3 `TopAppBar` and NOT
 * wrapped in `Scaffold`. A simple `Row` with the theme-aware logo + "BankTeller"
 * wordmark on the left and an optional [actions] slot on the right. Transparent
 * background, no elevation, no shadow.
 *
 * The wordmark renders in Fraunces at the titleMedium scale (16sp, Medium via
 * the titleMedium style copy — review-pass ruling D9: §6.4's assets rule pins
 * the wordmark as ALWAYS Fraunces, and the former Inter titleMedium composition
 * was the one sans-serif occurrence; the lockup-size hierarchy reads as one
 * ramp — 48dp logo→28sp, 32dp→24sp, 24dp→16sp — one brand, one typeface,
 * three scales).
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
                // The wordmark is ALWAYS Fraunces (§6.4's assets rule) at the
                // titleMedium scale. Weight: SemiBold (user ruling on the B-bar
                // finding — at Medium, Fraunces designs the capital B's middle
                // bar thinner than the lowercase crossbars: measured 1px vs 2px
                // at 64px, sub-pixel at 16sp, reading as faint/absent. At
                // SemiBold the bar matches the crossbar thickness and renders
                // solid; the weight also matches the screen-title class,
                // unifying the brand serif.
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = frauncesFamily(),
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