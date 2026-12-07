package it.kapfer.bankteller

import androidx.compose.runtime.Composable
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import bankteller.app.web.generated.resources.*
import org.jetbrains.compose.resources.Font

/**
 * The bundled variable-font families with EXPLICIT variation coordinates
 * (the review-pass font forensics, task 3.10's follow-up): the wasm text
 * stack renders a variable font's DEFAULT instance when weight coordinates
 * are not applied — variationSettings pins the coordinates per Font entry,
 * so every composed weight renders its TRUE cut (the SemiBold screen-title
 * ruling and the Medium wordmark become real at the raster, not just the
 * style layer).
 *
 * The variation coordinate is what the rasterizer applies; the weight/style
 * parameters remain the STYLE LAYER's matching keys (the style system picks
 * the entry, the variation settings shape the glyphs).
 */
@Composable
fun frauncesFamily(): FontFamily = FontFamily(
    Font(
        Res.font.Fraunces_Variable,
        weight = FontWeight.Normal,
        style = FontStyle.Normal,
        variationSettings = FontVariation.Settings(
            FontVariation.weight(400),
            // opsz is baked at the text cut (the bundled file carries no opsz
            // axis — the display-cut outlines whose B middle bar is a
            // sub-pixel wedge at 16sp are instanced out).
        ),
    ),
    Font(
        Res.font.Fraunces_Variable,
        weight = FontWeight.Medium,
        style = FontStyle.Normal,
        variationSettings = FontVariation.Settings(
            FontVariation.weight(500),
        ),
    ),
    Font(
        Res.font.Fraunces_Variable,
        weight = FontWeight.SemiBold,
        style = FontStyle.Normal,
        variationSettings = FontVariation.Settings(
            FontVariation.weight(600),
        ),
    ),
    Font(
        Res.font.Fraunces_Variable,
        weight = FontWeight.Bold,
        style = FontStyle.Normal,
        variationSettings = FontVariation.Settings(
            FontVariation.weight(700),
        ),
    ),
)

@Composable
fun interFamily(): FontFamily = FontFamily(
    Font(
        Res.font.Inter_Variable,
        weight = FontWeight.Normal,
        style = FontStyle.Normal,
        variationSettings = FontVariation.Settings(
            FontVariation.weight(400),
        ),
    ),
    Font(
        Res.font.Inter_Variable,
        weight = FontWeight.Medium,
        style = FontStyle.Normal,
        variationSettings = FontVariation.Settings(
            FontVariation.weight(500),
        ),
    ),
    Font(
        Res.font.Inter_Variable,
        weight = FontWeight.SemiBold,
        style = FontStyle.Normal,
        variationSettings = FontVariation.Settings(
            FontVariation.weight(600),
        ),
    ),
    Font(
        Res.font.Inter_Variable,
        weight = FontWeight.Bold,
        style = FontStyle.Normal,
        variationSettings = FontVariation.Settings(
            FontVariation.weight(700),
        ),
    ),
)

@Composable
fun jetBrainsMonoFamily(): FontFamily = FontFamily(
    Font(
        Res.font.JetBrainsMono,
        weight = FontWeight.Normal,
        style = FontStyle.Normal,
        variationSettings = FontVariation.Settings(
            FontVariation.weight(400),
        ),
    ),
    Font(
        Res.font.JetBrainsMono,
        weight = FontWeight.Medium,
        style = FontStyle.Normal,
        variationSettings = FontVariation.Settings(
            FontVariation.weight(500),
        ),
    ),
    Font(
        Res.font.JetBrainsMono,
        weight = FontWeight.Bold,
        style = FontStyle.Normal,
        variationSettings = FontVariation.Settings(
            FontVariation.weight(700),
        ),
    ),
)
