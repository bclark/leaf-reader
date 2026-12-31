package net.digitalbc.leafreader.ui.reader

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import net.digitalbc.leafreader.detection.Panel
import kotlin.math.ceil
import kotlin.math.floor

internal fun guidedPanelFramePaint() = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    color = android.graphics.Color.YELLOW
    style = Paint.Style.STROKE
}

/** Offer an optional contextual crop only when the detected areas stop well before the bottom. */
internal fun guidedLowerPage(partial: Boolean, panels: List<Panel>): Panel? {
    if (!partial || panels.isEmpty()) return null
    val bottom = panels.maxOf { it.bottom }
    if (bottom > .70f) return null
    // A short overlap with the preceding art gives orientation without defining a panel edge.
    return Panel(0f, (bottom - .04f).coerceAtLeast(0f), 1f, 1f)
}

/** Isolate once on selection so bitmap filtering cannot sample adjacent panels. */
internal fun guidedPanelBitmap(page: Bitmap, panel: Panel): Bitmap? {
    val source = guidedPanelSource(page.width, page.height, panel) ?: return null
    return Bitmap.createBitmap(page, source.left, source.top, source.width(), source.height())
}

/** The exact page pixels [guidedPanelBitmap] displays for [panel], or null when nothing is shown. */
internal fun guidedPanelSource(width: Int, height: Int, panel: Panel): Rect? {
    val bounds = panel.cropBounds ?: panel
    // Round outward to retain every pixel touched by the framed rectangle.
    val source = Rect(
        floor(bounds.left * width).toInt().coerceIn(0, width),
        floor(bounds.top * height).toInt().coerceIn(0, height),
        ceil(bounds.right * width).toInt().coerceIn(0, width),
        ceil(bounds.bottom * height).toInt().coerceIn(0, height),
    )
    return source.takeUnless { it.isEmpty }
}

internal fun drawGuidedPanel(
    canvas: Canvas,
    crop: Bitmap,
    viewportWidth: Float,
    viewportHeight: Float,
    artPaint: Paint,
    framePaint: Paint?,
) {
    if (viewportWidth <= 0f || viewportHeight <= 0f) return
    // Reserve only the outer stroke so it remains visible at the limiting viewport edge.
    val inset = (framePaint?.strokeWidth ?: 0f).coerceAtMost(minOf(viewportWidth, viewportHeight) / 4f)
    val fit = computePageDraw(
        Panel.FULL_PAGE, crop.width, crop.height, viewportWidth - 2 * inset, viewportHeight - 2 * inset,
        fill = 1f,
    )
    val dest = RectF(fit.left, fit.top, fit.left + fit.scaledWidth, fit.top + fit.scaledHeight).apply { offset(inset, inset) }
    canvas.drawBitmap(crop, null, dest, artPaint)
    // Offset the stroke by half its width so the frame never paints on top of the art.
    if (framePaint != null) {
        dest.inset(-framePaint.strokeWidth / 2f, -framePaint.strokeWidth / 2f)
        canvas.drawRect(dest, framePaint)
    }
}
