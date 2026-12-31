package net.digitalbc.leafreader.detection

import kotlin.math.ln
import org.junit.Assert.*
import org.junit.Test

class GuidedRecoveryTest {
    // Approximate normalized bounds transcribed from the Fold overlay, not raw model output.
    private val boxes = arrayOf(
        box(.034f,.012f,.961f,.298f), box(.372f,.306f,.961f,.505f),
        box(.034f,.303f,.365f,.506f), box(.651f,.79f,.981f,.981f),
        box(.036f,.512f,.231f,.979f), box(.652f,.512f,.98f,.692f),
        box(.651f,.694f,.98f,.787f), box(.155f,.507f,.749f,1f),
    )
    private val scores = floatArrayOf(.98f,.97f,.96f,.95f,.95f,.82f,.75f,.61f)
        .map { floatArrayOf(0f, ln(it / (1f - it))) }.toTypedArray()

    @Test fun godzillaReplayRecoversEightButStillRequiresOptionalPreview() {
        val trace = GuidedTrace(100, 160)
        val page = GuidedPreviewDecoder.decodePage(boxes.reversedArray(), scores.reversedArray(), trace)
        assertEquals("candidate_gap_recovery", trace.reason)
        assertEquals(8, page.panels.size)
        assertTrue(page.partial)
    }

    @Test fun weakWholePageAndDuplicateCannotBePromoted() {
        for (bad in listOf(box(0f,0f,1f,1f), boxes.first())) {
            val trace = GuidedTrace(100, 160)
            val page = GuidedPreviewDecoder.decodePage(
                arrayOf(*boxes, bad), arrayOf(*scores, floatArrayOf(0f, 1f)), trace,
            )
            assertEquals("candidate_confidence", trace.reason)
            assertEquals(5, page.panels.size)
            assertTrue(page.partial)
        }
    }

    private fun box(l: Float, t: Float, r: Float, b: Float) =
        floatArrayOf((l + r) / 2, (t + b) / 2, r - l, b - t)
}
