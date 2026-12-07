package net.digitalbc.leafreader.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import net.digitalbc.leafreader.R

/**
 * Fraunces (variable, SOFT 100 / WONK 0 baked in) — the display face: wordmark, screen and
 * dialog titles, comic titles. Use it at 15sp and up; smaller labels, chips, badges and button
 * text use Archivo Bold caps instead. Normal/Medium resolve to the 600 design weight so a bare
 * `fontFamily = Fraunces` (or the Material headline styles) reads as a title, not body text.
 */
val Fraunces = FontFamily(
    frauncesFont(FontWeight.Normal, 600),
    frauncesFont(FontWeight.Medium, 600),
    frauncesFont(FontWeight.SemiBold, 600),
    frauncesFont(FontWeight.Bold, 700),
    frauncesFont(FontWeight.ExtraBold, 800),
)

/** Archivo (variable) — UI labels, tags, body/metadata. Weights via font variation. */
val Archivo = FontFamily(
    archivoFont(FontWeight.Normal, 400),
    archivoFont(FontWeight.Medium, 500),
    archivoFont(FontWeight.SemiBold, 600),
    archivoFont(FontWeight.Bold, 700),
    archivoFont(FontWeight.ExtraBold, 800),
    archivoFont(FontWeight.Black, 900),
)

@OptIn(ExperimentalTextApi::class)
private fun archivoFont(weight: FontWeight, axis: Int): Font =
    Font(
        R.font.archivo_variable,
        weight = weight,
        variationSettings = FontVariation.Settings(FontVariation.weight(axis)),
    )

@OptIn(ExperimentalTextApi::class)
private fun frauncesFont(weight: FontWeight, axis: Int): Font =
    Font(
        R.font.fraunces_variable,
        weight = weight,
        variationSettings = FontVariation.Settings(FontVariation.weight(axis)),
    )

/** Base typography: Archivo everywhere by default; Fraunces is applied explicitly where it belongs. */
val LeafTypography = Typography().run {
    copy(
        displayLarge = displayLarge.copy(fontFamily = Fraunces),
        displayMedium = displayMedium.copy(fontFamily = Fraunces),
        displaySmall = displaySmall.copy(fontFamily = Fraunces),
        headlineLarge = headlineLarge.copy(fontFamily = Fraunces),
        headlineMedium = headlineMedium.copy(fontFamily = Fraunces),
        headlineSmall = headlineSmall.copy(fontFamily = Fraunces),
        titleLarge = titleLarge.copy(fontFamily = Archivo, fontWeight = FontWeight.ExtraBold),
        titleMedium = titleMedium.copy(fontFamily = Archivo, fontWeight = FontWeight.Bold),
        titleSmall = titleSmall.copy(fontFamily = Archivo, fontWeight = FontWeight.Bold),
        bodyLarge = bodyLarge.copy(fontFamily = Archivo),
        bodyMedium = bodyMedium.copy(fontFamily = Archivo),
        bodySmall = bodySmall.copy(fontFamily = Archivo),
        labelLarge = labelLarge.copy(fontFamily = Archivo, fontWeight = FontWeight.Bold),
        labelMedium = labelMedium.copy(fontFamily = Archivo, fontWeight = FontWeight.Bold),
        labelSmall = labelSmall.copy(fontFamily = Archivo, fontWeight = FontWeight.SemiBold),
    )
}
