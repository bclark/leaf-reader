package net.digitalbc.leafreader.detection

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RfDetrPanelDetectorTest {
    private val top = floatArrayOf(.5f, .25f, .96f, .48f)
    private val bottom = floatArrayOf(.5f, .75f, .96f, .48f)
    private val strong = floatArrayOf(0f, 4f)

    @Test fun normalizedSeparatedBoxesCanBePreviewed() {
        val predictions = GuidedPreviewDecoder.decode(arrayOf(top, bottom), arrayOf(strong, strong))
        assertEquals(2, predictions.size)
        assertEquals(.25f, predictions.first().centerY, .001f)
        assertEquals(.75f, predictions.last().centerY, .001f)
    }

    @Test fun highConfidenceAloneDoesNotPermitOverlapOrLowCoverage() {
        assertTrue(GuidedPreviewDecoder.decode(arrayOf(top, top), arrayOf(strong, strong)).isEmpty())
        val small = floatArrayOf(.25f, .75f, .4f, .4f)
        assertTrue(GuidedPreviewDecoder.decode(arrayOf(top, small), arrayOf(strong, strong)).isEmpty())
    }

    @Test fun malformedLowConfidenceAndSinglePanelFallBack() {
        val invalid = floatArrayOf(Float.NaN, .75f, .96f, .48f)
        assertTrue(GuidedPreviewDecoder.decode(arrayOf(top, invalid), arrayOf(strong, strong)).isEmpty())
        assertTrue(GuidedPreviewDecoder.decode(arrayOf(top, bottom), arrayOf(strong, floatArrayOf(0f, 1f))).isEmpty())
        assertTrue(GuidedPreviewDecoder.decode(arrayOf(top), arrayOf(strong)).isEmpty())
    }
    @Test fun nearPageEdgesClipButOutOfRangeCentersReject() {
        val edge = floatArrayOf(.5f, .23f, 1f, .48f)
        val predictions = GuidedPreviewDecoder.decode(arrayOf(edge, bottom), arrayOf(strong, strong))
        assertEquals(2, predictions.size)
        assertEquals(0f, predictions.first().top, 0f)
        assertEquals(1f, predictions.first().right, 0f)

        val invalid = floatArrayOf(1.01f, .75f, .96f, .48f)
        assertTrue(GuidedPreviewDecoder.decode(arrayOf(top, invalid), arrayOf(strong, strong)).isEmpty())
    }
    private fun bounds(pixel: (Int, Int) -> Int): Panel =
        GuidedPreviewDecoder.exactWhiteContentBounds(200, 300) { y, row ->
            for (x in row.indices) row[x] = pixel(x, y)
        }

    @Test fun blankAndEdgeToEdgeRetainFullPage() {
        assertEquals(Panel.FULL_PAGE, bounds { _, _ -> -1 })
        assertEquals(Panel.FULL_PAGE, bounds { x, y ->
            if (x == 0 || x == 199 || y == 0 || y == 299) 0xff333333.toInt() else -1
        })
    }

    @Test fun perimeterIsCappedAndFaintFooterRetained() {
        assertEquals(Panel(.05f, .05f, .95f, .95f), bounds { x, y ->
            if (x in 70..130 && y in 100..200) 0xff333333.toInt() else -1
        })
        val footer = bounds { x, y ->
            if (x == 100 && y == 298) 0xfffefefe.toInt() else -1
        }
        assertEquals(1f, footer.bottom, 0f)
    }

    @Test fun whiteMarginsHelpCoverageWithoutChangingPanelCoordinates() {
        val wideTop = floatArrayOf(.5f, .245f, .95f, .44f)
        val wideBottom = floatArrayOf(.5f, .755f, .95f, .44f)
        val dets = arrayOf(wideTop, wideBottom)
        val scores = arrayOf(strong, strong)
        assertTrue(GuidedPreviewDecoder.decode(dets, scores).isEmpty())
        val candidates = GuidedPreviewDecoder.decode(dets, scores) { Panel(.03f, .03f, .97f, .97f) }
        assertEquals(2, candidates.size)
        assertEquals(.025f, candidates.first().left, .00001f)
        assertEquals(.975f, candidates.last().bottom, .00001f)
        // A larger interior white gutter continues to count against coverage.
        val shorter = arrayOf(floatArrayOf(.5f, .20f, .95f, .35f), floatArrayOf(.5f, .80f, .95f, .35f))
        assertTrue(GuidedPreviewDecoder.decode(shorter, scores) { Panel(.03f, .03f, .97f, .97f) }.isEmpty())
    }
}
