package net.digitalbc.leafreader.ui.onboarding

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import net.digitalbc.leafreader.R

/**
 * Three comic covers held like a hand of cards; the middle one lies on top.
 * Art: Pepper&Carrot by David Revoy, CC BY 4.0 (cropped). See THIRD_PARTY_NOTICES.md.
 */
@Composable
internal fun WelcomeCovers() {
    // The band is as wide as the turned covers reach, so the fan's edge lines up with the text below it.
    Box(Modifier.size(width = 214.dp, height = 180.dp)) {
        listOf(
            Triple(R.drawable.onboarding_cover_left, -17f, 14.dp),
            Triple(R.drawable.onboarding_cover_right, 17f, 14.dp),
            Triple(R.drawable.onboarding_cover_center, 0f, 10.dp),
        ).forEach { (cover, degrees, top) ->
            Image(painterResource(cover), null, contentScale = ContentScale.Crop,
                modifier = Modifier.offset(x = 55.dp, y = top).size(104.dp, 148.5.dp).graphicsLayer {
                    rotationZ = degrees
                    transformOrigin = TransformOrigin(0.5f, 1.3f)
                    shadowElevation = 8.dp.toPx()
                    shape = RoundedCornerShape(6.dp)
                    clip = true
                }.testTag("welcome-cover"))
        }
    }
}
