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
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SinglePageCurlRendererTest {
    @Test
    fun mixedPageFramesRevealOnlyOnTheTurnedSide() {
        val target = bitmap(200, 300, Color.BLACK)
        val red = bitmap(120, 280, Color.RED)
        val green = bitmap(200, 100, Color.GREEN)
        val portrait = PageDraw(40f, 10f, 120f, 280f)
        val wide = PageDraw(0f, 100f, 200f, 100f)
        val mesh = FloatArray(37 * 5 * 2)
        val backMesh = mesh.copyOf()
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)

        // Use the same renderer as the reader. Swapping the two frames also covers backward turns.
        for (portraitOnTop in listOf(true, false)) {
            val top = if (portraitOnTop) red else green
            val bottom = if (portraitOnTop) green else red
            val bottomColor = if (portraitOnTop) Color.GREEN else Color.RED
            val leftX = if (portraitOnTop) 20 else 60
            val rightX = if (portraitOnTop) 180 else 140
            val y = if (portraitOnTop) 150 else 50
            for (fromRight in listOf(true, false)) {
                val hiddenX = if (fromRight) leftX else rightX
                val revealedX = if (fromRight) rightX else leftX
                for (progress in listOf(0f, 0.55f, 1f)) {
                    target.eraseColor(Color.BLACK)
                    CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr,
                        Canvas(target.asImageBitmap()), Size(200f, 300f)) {
                        drawCurlTurn(top, bottom, if (portraitOnTop) portrait else wide,
                            if (portraitOnTop) wide else portrait, progress, fromRight,
                            mesh, backMesh, paint)
                    }
                    assertEquals("hidden x=$hiddenX progress=$progress",
                        if (progress == 1f) bottomColor else Color.BLACK, target.getPixel(hiddenX, y))
                    assertEquals("revealed x=$revealedX progress=$progress",
                        if (progress == 0f) Color.BLACK else bottomColor, target.getPixel(revealedX, y))
                }
            }
        }
    }

    private fun bitmap(width: Int, height: Int, color: Int): Bitmap =
        Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }
}
