package it.kapfer.bankteller.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import it.kapfer.bankteller.ui.theme.Dimens

/**
 * The standardized page structure for top-level surfaces (review-pass
 * ruling, DESIGN-LANGUAGE.md §2.2's heading-class system's page-
 * structure contract): ONE pinned inset contract for the title block
 * and content, so the title sits at the same top and leading offsets
 * on every tab surface — no visible shift on tab switch (the review
 * finding: the dashboard title sat flush at the zone top while
 * Transactions hand-composed a different padding stack; each surface
 * invented its own).
 *
 * The scaffold pins:
 *  - `Dimens.md` top inset before the title;
 *  - the title through the screen-title class ([ScreenTitle]);
 *  - `Dimens.md` title-to-content spacing.
 *
 * The horizontal inset is the shell's `screenPadding` zone padding —
 * the block fills the zone width and the title aligns at its leading
 * edge, identical across surfaces.
 *
 * Confined compositions keep their established layouts (wizard
 * overlay, login, legal — not top-level tab surfaces). Settings
 * composes with the master-detail structure: the compact drill list's
 * title follows this contract; the expanded two-pane follows the
 * panel's geometry (no screen-level title there).
 */
@Composable
fun TopLevelPage(
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier = modifier) {
        // The shared top inset before the title — identical on every
        // top-level surface.
        Spacer(modifier = Modifier.height(Dimens.md))
        ScreenTitle(title)
        // Title-to-content spacing (Dimens.md per the class contract).
        Spacer(modifier = Modifier.height(Dimens.md))
        content()
    }
}
