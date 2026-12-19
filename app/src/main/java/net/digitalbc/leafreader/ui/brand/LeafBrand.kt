package net.digitalbc.leafreader.ui.brand

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.res.painterResource
import net.digitalbc.leafreader.R
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.digitalbc.leafreader.ui.theme.LeafDisplay
import net.digitalbc.leafreader.ui.theme.LeafText
import net.digitalbc.leafreader.ui.theme.Cream
import net.digitalbc.leafreader.ui.theme.CreamMuted
import net.digitalbc.leafreader.ui.theme.Crimson
import net.digitalbc.leafreader.ui.theme.Ink
import net.digitalbc.leafreader.ui.theme.Ochre
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Book
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.Text

/* ---- Signature texture & motifs ------------------------------------------------ */

/** Low-opacity halftone dot wash drawn behind content. Keep [alpha] subtle (0.05–0.22). */
fun Modifier.halftone(
    color: Color,
    alpha: Float = 0.06f,
    spacing: Dp = 9.dp,
    radius: Dp = 1.6.dp,
): Modifier = drawBehind {
    val sp = spacing.toPx()
    val r = radius.toPx()
    var y = 0f
    while (y < size.height + sp) {
        var x = 0f
        while (x < size.width + sp) {
            drawCircle(color = color, radius = r, center = Offset(x, y), alpha = alpha)
            x += sp
        }
        y += sp
    }
}

/** Hard offset comic shadow (no blur) drawn behind the element, peeking bottom-right. */
fun Modifier.comicShadow(
    offset: Dp = 5.dp,
    color: Color = Color(0xB3000000),
): Modifier = drawBehind {
    val o = offset.toPx()
    drawRect(color = color, topLeft = Offset(o, o), size = size)
}

/** The 20-point comic action-burst, as a clip shape. */
val StarburstShape: Shape = androidx.compose.foundation.shape.GenericShape { size, _ ->
    val pts = STARBURST_POINTS
    moveTo(pts[0] * size.width, pts[1] * size.height)
    var i = 2
    while (i < pts.size) {
        lineTo(pts[i] * size.width, pts[i + 1] * size.height)
        i += 2
    }
    close()
}

private val STARBURST_POINTS = floatArrayOf(
    0.50f, 0.00f, 0.60f, 0.16f, 0.78f, 0.09f, 0.74f, 0.28f, 0.95f, 0.30f,
    0.80f, 0.46f, 0.98f, 0.62f, 0.77f, 0.64f, 0.80f, 0.86f, 0.60f, 0.74f,
    0.52f, 0.96f, 0.42f, 0.75f, 0.22f, 0.88f, 0.23f, 0.65f, 0.02f, 0.64f,
    0.18f, 0.46f, 0.04f, 0.30f, 0.25f, 0.28f, 0.21f, 0.09f, 0.40f, 0.16f,
)

/** Upright leaf shape (straight up and down), as a clip shape. */
val LeafShape: Shape = androidx.compose.foundation.shape.GenericShape { size, _ ->
    val pts = LEAF_POINTS
    moveTo(pts[0] * size.width, pts[1] * size.height)
    var i = 2
    while (i < pts.size) {
        lineTo(pts[i] * size.width, pts[i + 1] * size.height)
        i += 2
    }
    close()
}

private val LEAF_POINTS = floatArrayOf(
    0.441f, 0.047f, 0.432f, 0.100f, 0.400f, 0.166f, 0.244f, 0.391f,
    0.217f, 0.482f, 0.213f, 0.555f, 0.225f, 0.623f, 0.258f, 0.699f,
    0.393f, 0.836f, 0.451f, 0.949f, 0.455f, 0.932f, 0.432f, 0.875f,
    0.451f, 0.814f, 0.523f, 0.752f, 0.723f, 0.641f, 0.771f, 0.576f,
    0.783f, 0.490f, 0.770f, 0.439f, 0.730f, 0.375f,
)

/** Four L-shaped reticle corner brackets, drawn as an overlay (use with fillMaxSize/matchParentSize). */
@Composable
fun Reticle(
    modifier: Modifier = Modifier,
    color: Color = Cream,
    inset: Dp = 8.dp,
    length: Dp = 14.dp,
    stroke: Dp = 2.5.dp,
) {
    Canvas(modifier) {
        val i = inset.toPx()
        val l = length.toPx()
        val s = stroke.toPx()
        val w = size.width
        val h = size.height
        fun l2(a: Offset, b: Offset) = drawLine(color, a, b, strokeWidth = s, cap = StrokeCap.Square)
        // top-left
        l2(Offset(i, i + l), Offset(i, i)); l2(Offset(i, i), Offset(i + l, i))
        // top-right
        l2(Offset(w - i - l, i), Offset(w - i, i)); l2(Offset(w - i, i), Offset(w - i, i + l))
        // bottom-left
        l2(Offset(i, h - i - l), Offset(i, h - i)); l2(Offset(i, h - i), Offset(i + l, h - i))
        // bottom-right
        l2(Offset(w - i - l, h - i), Offset(w - i, h - i)); l2(Offset(w - i, h - i), Offset(w - i, h - i - l))
    }
}

/* ---- Logo system --------------------------------------------------------------- */

/** "Leaf" lockup (LeafDisplay in cream alongside Leaf icon, without kicker). */
@Composable
fun LeafWordmark(modifier: Modifier = Modifier) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Image(
            painter = painterResource(R.drawable.ic_leaf_logo),
            contentDescription = "Leaf",
            modifier = Modifier.size(36.dp),
        )
        Text(
            text = "Leaf",
            fontFamily = LeafDisplay,
            fontSize = 28.sp,
            letterSpacing = 0.sp,
            color = Cream,
        )
    }
}

/** The rotated ochre "kicker" banner (e.g. YOUR LIBRARY) with ink frame + hard shadow. */
@Composable
fun OchreBadge(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        fontFamily = LeafText, fontWeight = FontWeight.Bold,
        fontSize = 15.sp,
        letterSpacing = 0.6.sp,
        color = Ink,
        modifier = modifier
            .graphicsLayer { rotationZ = -1.5f }
            .comicShadow(offset = 3.dp, color = Color(0x99000000))
            .background(Ochre, RoundedCornerShape(4.dp))
            .border(2.5.dp, Ink, RoundedCornerShape(4.dp))
            .padding(horizontal = 16.dp, vertical = 6.dp),
    )
}

/** Dog-eared page-curl bookmark badge showing current page and total page count horizontally. */
@Composable
fun PageCoin(
    page: Int,
    total: Int,
    modifier: Modifier = Modifier,
    size: Dp = Dp.Unspecified,
) {
    PageCoin(
        pageLabel = "$page",
        total = total,
        modifier = modifier,
        size = size,
    )
}

/** Dog-eared page-curl bookmark badge showing current page label (e.g. "1" or "2-3") and total page count horizontally. */
@Composable
fun PageCoin(
    pageLabel: String,
    total: Int,
    modifier: Modifier = Modifier,
    size: Dp = Dp.Unspecified,
) {
    val cornerPx = with(androidx.compose.ui.platform.LocalDensity.current) { 10.dp.toPx() }
    val shadowOffsetPx = with(androidx.compose.ui.platform.LocalDensity.current) { 2.5.dp.toPx() }
    val strokeWidthPx = with(androidx.compose.ui.platform.LocalDensity.current) { 2.dp.toPx() }
    val foldColor = Color(0xFFB49128)

    Box(
        modifier = modifier
            .drawBehind {
                val w = this.size.width
                val h = this.size.height
                val c = cornerPx.coerceAtMost(h / 2f)

                // 1. Comic hard shadow
                val shadowPath = androidx.compose.ui.graphics.Path().apply {
                    val ox = shadowOffsetPx
                    val oy = shadowOffsetPx
                    moveTo(ox, oy)
                    lineTo(w - c + ox, oy)
                    lineTo(w + ox, c + oy)
                    lineTo(w + ox, h + oy)
                    lineTo(ox, h + oy)
                    close()
                }
                drawPath(shadowPath, color = Color(0x66000000))

                // 2. Main badge background
                val badgePath = androidx.compose.ui.graphics.Path().apply {
                    moveTo(0f, 0f)
                    lineTo(w - c, 0f)
                    lineTo(w, c)
                    lineTo(w, h)
                    lineTo(0f, h)
                    close()
                }
                drawPath(badgePath, color = Ochre)
                drawPath(
                    badgePath,
                    color = Ink,
                    style = androidx.compose.ui.graphics.drawscope.Stroke(width = strokeWidthPx),
                )

                // 3. Folded dog-ear corner
                val foldPath = androidx.compose.ui.graphics.Path().apply {
                    moveTo(w - c, 0f)
                    lineTo(w, c)
                    lineTo(w - c, c)
                    close()
                }
                drawPath(foldPath, color = foldColor)
                drawPath(
                    foldPath,
                    color = Ink,
                    style = androidx.compose.ui.graphics.drawscope.Stroke(width = strokeWidthPx * 0.75f),
                )
            }
            .padding(start = 11.dp, end = 15.dp, top = 4.dp, bottom = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = pageLabel,
                fontFamily = LeafText,
                fontWeight = FontWeight.Medium,
                fontSize = 15.sp,
                color = Ink,
            )
            Text(
                text = "/",
                fontFamily = LeafText,
                fontWeight = FontWeight.Normal,
                fontSize = 13.sp,
                color = Ink.copy(alpha = 0.55f),
            )
            Text(
                text = "$total",
                fontFamily = LeafText,
                fontWeight = FontWeight.Normal,
                fontSize = 14.sp,
                color = Ink.copy(alpha = 0.85f),
            )
        }
    }
}

/**
 * Custom book-themed status icon for "Mark All as Read" (open book with checkmark badge)
 * vs "Mark All as Unread" (closed book with minus/reset badge).
 */
@Composable
fun BookStatusBadgeIcon(
    isAllCompleted: Boolean,
    bookTint: Color,
    badgeColor: Color,
    badgeGlyphTint: Color,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier.size(22.dp),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = if (isAllCompleted) {
                Icons.Default.Book
            } else {
                Icons.AutoMirrored.Filled.MenuBook
            },
            contentDescription = if (isAllCompleted) "Mark all as unread" else "Mark all as read",
            tint = bookTint,
            modifier = Modifier
                .size(18.dp)
                .align(Alignment.TopStart)
                .offset(x = 1.dp, y = 1.dp),
        )
        Box(
            modifier = Modifier
                .size(11.5.dp)
                .align(Alignment.BottomEnd)
                .clip(CircleShape)
                .background(badgeColor)
                .border(1.dp, Ink, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (isAllCompleted) {
                    Icons.Default.Remove
                } else {
                    Icons.Default.Check
                },
                contentDescription = null,
                tint = badgeGlyphTint,
                modifier = Modifier.size(8.dp),
            )
        }
    }
}

