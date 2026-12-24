package net.digitalbc.leafreader.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import net.digitalbc.leafreader.R

/**
 * Leaf uses one family, Schibsted Grotesk (variable, wght 400–900), everywhere.
 *
 * Resolve display styles to Bold even when the caller inherits a body weight.
 */
val LeafDisplay = FontFamily(
    leafFont(FontWeight.Normal, 700),
    leafFont(FontWeight.Medium, 700),
    leafFont(FontWeight.SemiBold, 700),
    leafFont(FontWeight.Bold, 700),
    leafFont(FontWeight.ExtraBold, 800),
)

/**
 * [LeafText] is the same family at its true weights: body, metadata, buttons, and small
 * labels, chips and badges (Bold caps).
 */
val LeafText = FontFamily(
    leafFont(FontWeight.Normal, 400),
    leafFont(FontWeight.Medium, 500),
    leafFont(FontWeight.SemiBold, 600),
    leafFont(FontWeight.Bold, 700),
    leafFont(FontWeight.ExtraBold, 800),
    leafFont(FontWeight.Black, 900),
)

@OptIn(ExperimentalTextApi::class)
private fun leafFont(weight: FontWeight, axis: Int): Font =
    Font(
        R.font.schibsted_grotesk_variable,
        weight = weight,
        variationSettings = FontVariation.Settings(FontVariation.weight(axis)),
    )

/** Base typography: LeafText everywhere by default; LeafDisplay for display and headline styles. */
val LeafTypography = Typography().run {
    copy(
        displayLarge = displayLarge.copy(fontFamily = LeafDisplay),
        displayMedium = displayMedium.copy(fontFamily = LeafDisplay),
        displaySmall = displaySmall.copy(fontFamily = LeafDisplay),
        headlineLarge = headlineLarge.copy(fontFamily = LeafDisplay),
        headlineMedium = headlineMedium.copy(fontFamily = LeafDisplay),
        headlineSmall = headlineSmall.copy(fontFamily = LeafDisplay),
        titleLarge = titleLarge.copy(fontFamily = LeafText, fontWeight = FontWeight.Bold),
        titleMedium = titleMedium.copy(fontFamily = LeafText, fontWeight = FontWeight.SemiBold),
        titleSmall = titleSmall.copy(fontFamily = LeafText, fontWeight = FontWeight.SemiBold),
        bodyLarge = bodyLarge.copy(fontFamily = LeafText, fontWeight = FontWeight.Normal),
        bodyMedium = bodyMedium.copy(fontFamily = LeafText, fontWeight = FontWeight.Normal),
        bodySmall = bodySmall.copy(fontFamily = LeafText, fontWeight = FontWeight.Normal),
        labelLarge = labelLarge.copy(fontFamily = LeafText, fontWeight = FontWeight.SemiBold),
        labelMedium = labelMedium.copy(fontFamily = LeafText, fontWeight = FontWeight.SemiBold),
        labelSmall = labelSmall.copy(fontFamily = LeafText, fontWeight = FontWeight.Medium),
    )
}
