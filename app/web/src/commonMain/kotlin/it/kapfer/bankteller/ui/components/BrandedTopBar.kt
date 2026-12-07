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
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import it.kapfer.bankteller.frauncesFamily
import it.kapfer.bankteller.ui.theme.Dimens

/**
 * Lightweight app chrome (task 5.2, design D15) — NOT an M3 `TopAppBar` and NOT
 * wrapped in `Scaffold`. A simple `Row` with the theme-aware logo + "BankTeller"
 * wordmark on the left and an optional [actions] slot on the right. Transparent
 * background, no elevation, no shadow.
 *
 * The wordmark renders in Fraunces at 18sp, SemiBold, with -0.01em letterspacing
 * (designer-ruled, user-ratified — design D12, superseding the earlier 16sp
 * titleMedium-scale clause on physical evidence): Fraunces's B middle bar is a
 * sub-pixel stroke at 16sp in EVERY weight (the FreeType weight sweeps saturate —
 * a weight change cannot fix a 1px stroke), while at 18sp the bar crosses the
 * rasterization threshold and renders solid. The 18sp step also restores the
 * lockup ramp's proportional logic — 48dp logo→28sp, 32dp→24sp, 24dp→18sp: the
 * two smaller lockups share the identical 4:3 logo-to-text ratio (the former
 * 16sp step was the ramp's outlier at 1.5). The wordmark is ALWAYS Fraunces per
 * §6.4's assets rule; the utility controls (theme toggle, logout) keep their
 * smaller scales — the wordmark is the shell's dedicated logotype anchor.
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
                // D12 (18sp ruling): the logotype composition — Fraunces at
                // 18sp with -0.01em tracking. Weight: Medium — the follow-up
                // user finding (the SemiBold read bolder than every other
                // wordmark; the login/legal lockups all compose Normal).
                // Medium keeps the B's middle bar above the faint class at
                // 18sp (the size ruling's decisive lever) while materially
                // lightening the wordmark toward the family's weight.
                style = MaterialTheme.typography.titleMedium.copy(
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Medium,
                    fontFamily = frauncesFamily(),
                    letterSpacing = (-0.01).em,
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
