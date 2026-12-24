package net.digitalbc.leafreader.ui.reader

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Paint
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

/**
 * Renders synthetic edge-marked pages through the reader's single-page curl at many intermediate
 * progress values. Page A is a tall portrait (red family), B a wide spread (blue family) and C a
 * portrait (green family); each has distinct left/right edge stripes. The viewport matches the
 * 1080x1200 unfolded Fold.
 */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SinglePageCurlContinuityTest {
    private val viewW = 1080
    private val viewH = 1200
    private val rowY = viewH / 2
    private val fit = PageFitMode.FIT_PAGE

    private val pageA = marked(800, 1200, Color.rgb(200, 0, 0), Color.rgb(255, 140, 0), Color.rgb(255, 255, 0))
    private val pageB = marked(1800, 1000, Color.rgb(0, 0, 200), Color.rgb(0, 255, 255), Color.rgb(140, 0, 255))
    private val pageC = marked(780, 1200, Color.rgb(0, 160, 0), Color.rgb(160, 255, 0), Color.rgb(0, 255, 140))

    private fun marked(w: Int, h: Int, body: Int, left: Int, right: Int): Bitmap =
        Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
            eraseColor(body)
            val stripe = (w / 20).coerceAtLeast(4)
            for (y in 0 until h) for (i in 0 until stripe) { setPixel(i, y, left); setPixel(w - 1 - i, y, right) }
        }

    private fun draw(bitmap: Bitmap) = computePageDraw(
        net.digitalbc.leafreader.detection.Panel.FULL_PAGE, bitmap.width, bitmap.height,
        viewW.toFloat(), viewH.toFloat(), fitMode = fit)

    /** 0 = background, 1 = A (red), 2 = B (blue), 3 = C (green); shadows keep the hue dominant. */
    private fun family(c: Int): Int {
        val r = Color.red(c); val g = Color.green(c); val b = Color.blue(c)
        return when {
            r < 25 && g < 25 && b < 25 -> 0
            r > g + 20 && r > b + 20 -> 1
            b > r + 20 && b >= g -> 2
            g > r + 20 && g > b + 20 -> 3
            else -> 0
        }
    }

    private val mesh = FloatArray(37 * 5 * 2)
    private val backMesh = mesh.copyOf()
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)

    /** Renders exactly what the reader draws for [direction] with the given neighbours. */
    private fun frame(
        direction: CurlDirection, current: Bitmap, next: Bitmap?, prev: Bitmap?, curlProgress: Float,
        fromRight: Boolean = true,
    ): Bitmap? {
        val plan = planSingleCurl(direction, current, draw(current), next, prev, curlProgress,
            viewW.toFloat(), viewH.toFloat(), fit) ?: return null
        val target = Bitmap.createBitmap(viewW, viewH, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLACK) }
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(target.asImageBitmap()),
            Size(viewW.toFloat(), viewH.toFloat())) {
            drawCurlTurn(plan.top, plan.bottom, plan.topDraw, plan.bottomDraw, plan.progress, fromRight,
                mesh, backMesh, paint)
        }
        return target
    }

    private fun row(bitmap: Bitmap, y: Int = rowY) = IntArray(viewW) { family(bitmap.getPixel(it, y)) }

    /**
     * The revealed page must start exactly where the turning sheet ends: [revealStart] is the
     * first (peeling from the right) or last (peeling from the left) revealed pixel, and the sheet's
     * own pixels must not cross it. Blank margins on either page are legal and not counted.
     */
    private fun assertRevealMeetsSheet(
        label: String, top: Bitmap, bottom: Bitmap, topFamily: Int, bottomFamily: Int,
        sheetProgress: Float, fromRight: Boolean, frame: Bitmap,
    ) {
        val r = row(frame)
        val apex = computeSinglePageCurlX(if (fromRight) 1f else 0f, viewW.toFloat(), sheetProgress, fromRight, false)
        val bd = draw(bottom)
        val bLeft = bd.left; val bRight = bd.left + bd.scaledWidth
        val revealedXs = r.indices.filter { r[it] == bottomFamily }
        val sheetXs = r.indices.filter { r[it] == topFamily }
        val tol = 3f
        if (fromRight) {
            val expectedStart = maxOf(apex, bLeft)
            if (apex < bRight - tol) {
                assertTrue("$label p=$sheetProgress: revealed page missing right of the sheet apex=$apex",
                    revealedXs.isNotEmpty())
                assertEquals("$label p=$sheetProgress: reveal must start at the sheet apex",
                    expectedStart, revealedXs.first().toFloat(), tol + 8f)
                // The revealed page is one solid run: no stray strips or holes inside its art.
                val runEnd = minOf(bRight, viewW.toFloat()) - 1
                assertTrue("$label p=$sheetProgress: holes inside revealed page ${revealedXs.first()}..${revealedXs.last()}",
                    revealedXs.last() >= runEnd - tol - 8f)
            } else {
                assertTrue("$label p=$sheetProgress: page revealed before the sheet moved",
                    revealedXs.none { it > apex + tol })
            }
            assertTrue("$label p=$sheetProgress: sheet crosses its apex=$apex",
                sheetXs.none { it > apex + tol })
        } else {
            val expectedEnd = minOf(apex, bRight)
            if (apex > bLeft + tol) {
                assertTrue("$label p=$sheetProgress: revealed page missing left of the sheet apex=$apex",
                    revealedXs.isNotEmpty())
                assertEquals("$label p=$sheetProgress: reveal must end at the sheet apex",
                    expectedEnd, revealedXs.last().toFloat() + 1f, tol + 8f)
                assertTrue("$label p=$sheetProgress: holes inside revealed page",
                    revealedXs.first() <= maxOf(bLeft, 0f) + tol + 8f)
            } else {
                assertTrue("$label p=$sheetProgress: page revealed before the sheet moved",
                    revealedXs.none { it < apex - tol })
            }
            assertTrue("$label p=$sheetProgress: sheet crosses its apex=$apex",
                sheetXs.none { it < apex - tol })
        }
    }

    @Test
    fun revealEdgeFollowsTheSheetAtEveryProgress() {
        val steps = (1..49).map { it * 0.02f }
        for (fromRight in listOf(true, false)) {
            for (p in steps) {
                // Forward: A (portrait) lifts to reveal B (wide), then B lifts to reveal C (portrait).
                val ab = frame(CurlDirection.FORWARD, pageA, pageB, null, p, fromRight)!!
                assertRevealMeetsSheet("A->B right=$fromRight", pageA, pageB, 1, 2, p, fromRight, ab)
                val bc = frame(CurlDirection.FORWARD, pageB, pageC, null, p, fromRight)!!
                assertRevealMeetsSheet("B->C right=$fromRight", pageB, pageC, 2, 3, p, fromRight, bc)
                // Backward from B with A loaded: A lifts back over B (progress reversed).
                val ba = frame(CurlDirection.BACKWARD, pageB, null, pageA, p, fromRight)!!
                assertRevealMeetsSheet("B->A right=$fromRight", pageA, pageB, 1, 2, 1f - p, fromRight, ba)
                val cb = frame(CurlDirection.BACKWARD, pageC, null, pageB, p, fromRight)!!
                assertRevealMeetsSheet("C->B right=$fromRight", pageB, pageC, 2, 3, 1f - p, fromRight, cb)
            }
        }
    }

    @Test
    fun reverseCurlIsComplementaryToForwardNotAFallbackDraw() {
        for (c in listOf(0.2f, 0.35f, 0.5f, 0.8f)) {
            val back = frame(CurlDirection.BACKWARD, pageB, null, pageA, c)!!
            val forward = frame(CurlDirection.FORWARD, pageA, pageB, null, 1f - c)!!
            // Same sheet and same page below: pixel-identical frames.
            for (y in listOf(100, rowY, 1000)) assertTrue("complementary rows differ c=$c y=$y",
                row(back, y).contentEquals(row(forward, y)))
            // The previous page really lifted: its colours are on screen, which a missing-neighbour
            // fallback (current page only) could never produce.
            assertTrue("reverse curl c=$c shows no previous-page pixels", row(back).any { it == 1 })
        }
        // Fallback frame for comparison: only the current (wide) page, never the previous.
        val fallback = frame(CurlDirection.BACKWARD, pageB, null, null, 0.35f)
        assertNull("missing previous page must report a fallback, not a curl", fallback)
    }

    @Test
    fun planPicksTheRightSheetPerDirection() {
        val d = draw(pageB)
        val fwd = planSingleCurl(CurlDirection.FORWARD, pageB, d, pageC, pageA, 0.3f, viewW.toFloat(), viewH.toFloat(), fit)
        assertNotNull(fwd)
        assertSame(pageB, fwd!!.top); assertSame(pageC, fwd.bottom); assertEquals(0.3f, fwd.progress, 0f)
        val bwd = planSingleCurl(CurlDirection.BACKWARD, pageB, d, pageC, pageA, 0.3f, viewW.toFloat(), viewH.toFloat(), fit)
        assertNotNull(bwd)
        assertSame(pageA, bwd!!.top); assertSame(pageB, bwd.bottom); assertEquals(0.7f, bwd.progress, 1e-6f)
        assertEquals(d, bwd.bottomDraw)
        assertNull(planSingleCurl(CurlDirection.BACKWARD, pageB, d, pageC, null, 0.3f, viewW.toFloat(), viewH.toFloat(), fit))
    }

    @Test
    fun restingFramesKeepBothFitRectangles() {
        // Almost at rest: the turning page sits exactly in its fit rectangle, nothing else on screen.
        for (page in listOf(pageA, pageB)) {
            val other = if (page === pageA) pageB else pageA
            val f = frame(CurlDirection.FORWARD, page, other, null, 0.002f)!!
            val d = draw(page)
            val r = row(f)
            val fam = if (page === pageA) 1 else 2
            assertEquals(fam, r[(d.left + d.scaledWidth / 2).toInt()])
            assertTrue("other page visible at rest", r.none { it == (if (fam == 1) 2 else 1) })
            assertTrue("art left of its fit rect", r.indices.none { r[it] == fam && it < d.left.toInt() - 2 })
            assertTrue("art right of its fit rect", r.indices.none { r[it] == fam && it > (d.left + d.scaledWidth).toInt() + 2 })
        }
        // Fully turned: the page below fills exactly its own fit rectangle.
        val done = frame(CurlDirection.FORWARD, pageA, pageB, null, 0.999f)!!
        val bd = draw(pageB)
        val r = row(done)
        assertTrue("revealed wide page incomplete", r.indices.filter { r[it] == 2 }.let {
            it.isNotEmpty() && it.first() <= bd.left.toInt() + 6 && it.last() >= (bd.left + bd.scaledWidth).toInt() - 6 })
        assertTrue("sheet left on screen beyond the last pixels of the roll", r.indices.none { r[it] == 1 && it > 4 })
    }
}
