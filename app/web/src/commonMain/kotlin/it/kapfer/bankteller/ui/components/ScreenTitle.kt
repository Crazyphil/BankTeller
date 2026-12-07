package it.kapfer.bankteller.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import it.kapfer.bankteller.ui.components.semantics.screenHeading

/**
 * The screen-title class's style (DESIGN-LANGUAGE.md §2.2, heading classes),
 * derived from the headlineMedium role: Fraunces 28sp with the SemiBold
 * weight (the 3.5 review-pass ruling). Pure over the role's TextStyle so the
 * class treatment is unit-testable (HeadingRegressionsTest pins it — the
 * ruling was once silently unenforced at the raster and must not silently
 * regress at the style layer either).
 */
fun screenTitleStyle(headlineMedium: TextStyle): TextStyle = headlineMedium.copy(
    fontWeight = FontWeight.SemiBold,
)

/**
 * The single visual composer for the SCREEN-TITLE heading class
 * (DESIGN-LANGUAGE.md §2.2, heading classes): Fraunces `headlineMedium`
 * (28sp) SemiBold, left-aligned, `onBackground`, declaring
 * `screenHeading` semantics (WCAG 1.3.1 / 2.4.6) — the visual class
 * and the heading semantics from one call, so a surface cannot
 * render a semantically-correct but visually divergent title or vice
 * versa. (Weight per the review-pass ruling: Bold read too heavy —
 * the letters lost legibility; SemiBold is one step down the Fraunces
 * weight axis, keeping the title's dominance while restoring letter
 * clarity; pinned by the class, uniform across every screen title.)
 *
 * The component takes the title string only — no styling parameters.
 * The class is the contract: a title needing different styling is a
 * class change, not a parameter. Documented non-members keep their
 * direct compositions: the login/callback brand wordmark (§6.4 — brand
 * chrome, not a screen title) and the legal pages' `headlineLarge`
 * letterhead exception (§6.5 — the class's one documented size
 * exception).
 *
 * The wrapper column fills the available width so the title stays
 * LEFT-aligned even inside centering content zones (ScreenShell hosts
 * several): a wrap-content title would ride the parent's centering
 * and break the class's alignment contract — no screen title is
 * centered.
 */
@Composable
fun ScreenTitle(title: String) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = title,
            style = screenTitleStyle(MaterialTheme.typography.headlineMedium),
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.screenHeading,
        )
    }
}
