package it.kapfer.bankteller.ui.theme

import androidx.compose.ui.unit.dp

object Dimens {
    // Spacing ladder
    val xs = 4.dp
    val sm = 8.dp
    val md = 16.dp
    val lg = 24.dp
    val xl = 32.dp
    val xxl = 48.dp

    // Layout tokens
    val contentMaxWidth = 720.dp
    val formMaxWidth = 400.dp
    // Legal letterhead pages — wider than forms, narrower than content
    // (task 1.6a; review-pass ruling D10: 600dp — the decisive 60dp inset
    // per side within the shared 720dp grid makes the letterhead sheet read
    // as a deliberate document, and Inter bodyLarge lands at the 62–68
    // characters-per-line reading sweet spot)
    val readingMaxWidth = 600.dp
    val screenPadding = 16.dp
    val screenPaddingCompact = 12.dp
    val screenPaddingMobile = 8.dp
}
