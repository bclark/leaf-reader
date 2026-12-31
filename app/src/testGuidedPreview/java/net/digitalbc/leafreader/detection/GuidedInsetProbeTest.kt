package net.digitalbc.leafreader.detection

import kotlin.math.ln
import org.junit.Assert.*
import org.junit.Test

class GuidedInsetProbeTest {
    private val anchors = arrayOf(
        box(.496f,.028f,.974f,.298f), box(.437f,.616f,.966f,.725f),
        box(.376f,.731f,.965f,.966f),
    )
    private val background = box(.002f,.004f,.975f,1f)
    private val full = arrayOf(*anchors, background)
    private val confidence = scores(.979f,.962f,.949f,.866f)

    @Test fun confirmsOneInteriorInsetAndLeavesTheBackgroundOut() {
        val probe = GuidedPreviewDecoder.planInsetProbe(full, confidence)!!
        assertEquals(3, probe.anchors.size)
        val candidate = box(.19f,.21f,.95f,.80f)
        val clipped = box(0f,0f,.99f,.99f)
        val inset = GuidedPreviewDecoder.findInset(probe, arrayOf(candidate, clipped), scores(.988f,.995f))!!
        assertEquals(.495f, inset.left, .01f)
        assertEquals(.307f, inset.top, .01f)
        assertEquals(.612f, inset.bottom, .01f)
    }

    @Test fun declinesSplashNormalPagesAndAnAmbiguousCrop() {
        assertNull(GuidedPreviewDecoder.planInsetProbe(arrayOf(background), scores(.995f)))
        assertNull(GuidedPreviewDecoder.planInsetProbe(anchors, scores(.979f,.962f,.949f)))
        val probe = GuidedPreviewDecoder.planInsetProbe(full, confidence)!!
        val candidate = box(.19f,.21f,.95f,.80f)
        val second = box(.17f,.24f,.75f,.77f)
        assertNull(GuidedPreviewDecoder.findInset(probe, arrayOf(candidate, second), scores(.988f,.966f)))
        assertNull(GuidedPreviewDecoder.findInset(probe, arrayOf(candidate), scores(.635f)))
    }

    private fun scores(vararg probabilities: Float) =
        probabilities.map { floatArrayOf(0f, ln(it / (1f - it))) }.toTypedArray()

    private fun box(l: Float, t: Float, r: Float, b: Float) =
        floatArrayOf((l+r)/2, (t+b)/2, r-l, b-t)
}
