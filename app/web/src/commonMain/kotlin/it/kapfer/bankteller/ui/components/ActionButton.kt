package it.kapfer.bankteller.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * True while any server-side request is in flight (design D1/D2/D3).
 *
 * Provided once at the app shell in `App.kt` as
 * `viewModel.isLoading || viewModel.linkStatusChecking`; every [ActionButton]
 * and [QuietActionButton] in the app reads it, so the busy state derives from
 * a single source of truth.
 */
val LocalActionBusy = staticCompositionLocalOf<Boolean> { false }

/**
 * Primary action button that triggers a server-side request.
 *
 * Global "one action at a time" semantic (design D2): while ANY server request
 * is in flight, ALL [ActionButton]s app-wide are disabled — the busy state is
 * derived from [LocalActionBusy], provided once at the app shell. The button
 * keeps its full footprint while disabled (design D6): it is never replaced by
 * a spinner or unmounted, so forms do not jump during submission.
 *
 * Convention (design D1, capability spec `action-busy-feedback`): every button
 * that fires a server-side request MUST use [ActionButton] (or
 * [QuietActionButton] for quiet-styled ones) instead of a raw Material
 * `Button`, so the in-flight disabling applies automatically.
 *
 * The optional [enabled] parameter carries domain-specific conditions (e.g.
 * "Continue with <bank>" requires `selectedPsuType.isNotEmpty()`). It is
 * ANDed with the busy state — effective enabled =
 * `[enabled] && !LocalActionBusy.current` — so a button can express both its
 * domain condition and the busy state through this single parameter without
 * falling back to a raw `Button`. Callers cannot override the busy state.
 *
 * Navigation-only controls (Back, Cancel, logout, in-wizard step navigation
 * without a server call) must NOT use [ActionButton] — they stay enabled while
 * requests are in flight. Controls that both navigate AND fire a server
 * request (e.g. "Restart onboarding" → POST reset) ARE server-action buttons
 * and use [ActionButton]/[QuietActionButton].
 *
 * Wait feedback (design D10 revision 2 — the single feedback location is the
 * button): [wait] prepends a 16dp brass [WaitingIndicator.Inline] ring inside
 * the mounted button with an 8dp gap before the label. This is the explicit
 * §8.5 carve-out (the rule forbids unmounting/collapsing/replacing a control,
 * never a leading indicator inside the mounted button): the label stays
 * visible, the button is never replaced by a spinner. The spinner renders only
 * while [wait] is true (a wait state — the button is disabled by the busy/domain
 * condition); an enabled button never shows it. [waitDescription] becomes the
 * disabled button's state description (and the caller typically mirrors it as a
 * tooltip). Both default off, so existing call sites are unchanged.
 */
@Composable
fun ActionButton(
    onClick: () -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    wait: Boolean = false,
    waitDescription: String? = null,
) {
    val semanticsModifier = if (wait && waitDescription != null) {
        modifier.semantics { stateDescription = waitDescription }
    } else {
        modifier
    }
    Button(
        onClick = onClick,
        modifier = semanticsModifier,
        enabled = enabled && !LocalActionBusy.current,
    ) {
        // D10 rev 2: leading wait ring inside the mounted button (~150ms
        // fade-in), label always visible. The ring carries the canonical
        // Compose progress semantics (Role.Progressbar has no member in this
        // Compose version; progressBarRangeInfo is what progressSemantics sets).
        AnimatedVisibility(
            visible = wait,
            enter = fadeIn(animationSpec = tween(durationMillis = 150)),
            exit = fadeOut(animationSpec = tween(durationMillis = 150)),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                WaitingIndicator.Inline(
                    modifier = Modifier.semantics {
                        progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate
                    },
                )
                Spacer(Modifier.width(8.dp))
            }
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            // Buttons never wrap (task 8.26 follow-up): a long dynamic
            // label (e.g. "Connect <very long bank name>") ellipsizes at
            // the available width instead of breaking into multiple lines.
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Quiet-styled server-action button: identical busy semantics to [ActionButton]
 * (effective enabled = `[enabled] && !LocalActionBusy.current`) with the quiet
 * visual treatment matching [QuietButton] (1dp outline, onSurface label,
 * labelLarge typography, small shape).
 *
 * For secondary/quiet server actions (e.g. "Re-open linking page") that need
 * busy disabling without changing visual hierarchy — use this instead of a raw
 * [QuietButton] with a manual `enabled = !isLoading` expression.
 */
@Composable
fun QuietActionButton(
    onClick: () -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    OutlinedButton(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled && !LocalActionBusy.current,
        shape = MaterialTheme.shapes.small,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        colors = ButtonDefaults.outlinedButtonColors(
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
        )
    }
}
