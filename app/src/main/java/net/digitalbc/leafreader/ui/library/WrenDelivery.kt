package net.digitalbc.leafreader.ui.library

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import net.digitalbc.leafreader.R
import net.digitalbc.leafreader.ui.theme.*

/** One batch of comics on its way into the library. The wren's place on the card is [fraction] of the current comic. */
data class Delivery(
    val total: Int,
    /** 1-based place of the current comic in the batch. */
    val number: Int = 1,
    val title: String? = null,
    /** Null while the size is unknown. */
    val fraction: Float? = null,
    val detail: String? = null,
    val delivered: Int = 0,
    val failed: List<String> = emptyList(),
    val landed: Boolean = false,
)

private val CardWidth = 460.dp
private const val LANDED_MILLIS = 8_000L

/** Replaces the progress banner: a wren brings each comic across, then waits with the pile when the batch ends. */
@Composable
internal fun DeliveryCard(
    delivery: Delivery?,
    onCancel: () -> Unit,
    onShow: () -> Unit,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (delivery == null) return
    val lost = delivery.landed && delivery.failed.isNotEmpty()
    if (delivery.landed && !lost) {
        val accessibility = LocalAccessibilityManager.current
        val dismiss by rememberUpdatedState(onDismiss)
        LaunchedEffect(delivery) {
            delay(accessibility?.calculateRecommendedTimeoutMillis(LANDED_MILLIS, containsIcons = true,
                containsText = true, containsControls = true) ?: LANDED_MILLIS)
            dismiss()
        }
    }
    val wide = LocalConfiguration.current.screenWidthDp >= 600
    val shape = RoundedCornerShape(22.dp)
    val title = when {
        lost && delivery.failed.size == 1 -> stringResource(R.string.delivery_failed_one, delivery.failed.single())
        lost -> pluralStringResource(R.plurals.delivery_failed_many, delivery.failed.size, delivery.failed.size)
        delivery.landed -> pluralStringResource(R.plurals.delivery_done, delivery.delivered, delivery.delivered)
        delivery.title != null -> stringResource(R.string.delivery_bringing, delivery.title)
        else -> stringResource(R.string.importing)
    }
    val note = when {
        lost && delivery.delivered > 0 -> pluralStringResource(R.plurals.delivery_rest_safe, delivery.delivered, delivery.delivered)
        lost -> null
        delivery.landed -> stringResource(R.string.delivery_ready)
        else -> listOfNotNull(
            if (delivery.total > 1) stringResource(R.string.delivery_count, delivery.number, delivery.total) else null,
            delivery.detail).joinToString(" · ").ifEmpty { null }
    }
    Column(modifier
        .then(if (wide) Modifier.width(CardWidth) else Modifier.fillMaxWidth())
        .shadow(10.dp, shape).background(LeafPrimary)
        .border(1.dp, PaperWhite.copy(alpha = 0.16f), shape)
        .padding(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        WrenSky(delivery.fraction, delivery.number, delivery.delivered, delivery.landed)
        // Large text puts the buttons on their own line instead of squeezing the comic's name.
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            itemVerticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).widthIn(min = 150.dp)) {
                Text(title, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = PaperWhite,
                    fontFamily = LeafText, fontWeight = FontWeight.Bold, fontSize = 16.sp, lineHeight = 21.sp,
                    maxLines = if (lost) 3 else 2, overflow = TextOverflow.Ellipsis)
                note?.let { Text(it, color = Color(0xFFD5DDD7), fontFamily = LeafText, fontWeight = FontWeight.Medium,
                    fontSize = 13.sp, lineHeight = 18.sp, maxLines = 2, overflow = TextOverflow.Ellipsis) }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                when {
                    lost -> CardButton(stringResource(R.string.delivery_retry), true, onRetry)
                    delivery.landed -> CardButton(stringResource(R.string.delivery_show), true, onShow)
                    else -> CardButton(stringResource(R.string.cancel), false, onCancel)
                }
                if (delivery.landed) IconButton(onDismiss) {
                    Icon(Icons.Default.Close, stringResource(R.string.delivery_dismiss), tint = PaperWhite)
                }
            }
        }
    }
}

@Composable
private fun CardButton(text: String, gold: Boolean, onClick: () -> Unit) = Button(onClick,
    Modifier.heightIn(min = 48.dp), shape = RoundedCornerShape(24.dp), contentPadding = PaddingValues(horizontal = 18.dp),
    colors = ButtonDefaults.buttonColors(containerColor = if (gold) LeafAccent else PaperWhite.copy(alpha = 0.14f),
        contentColor = if (gold) DeepInk else PaperWhite)) {
    Text(text, fontFamily = LeafText, fontWeight = FontWeight.Bold, fontSize = 14.sp)
}

/** The wren on its own, for screens that already show a download's name and Cancel. */
@Composable
internal fun WrenDownload(progress: Float?, modifier: Modifier = Modifier) = Box(modifier.fillMaxWidth()
    .clip(RoundedCornerShape(12.dp)).background(LeafPrimary).padding(horizontal = 10.dp)) {
    WrenSky(progress, number = 1, delivered = 0, landed = false, ground = false)
}

/**
 * The strip the wren crosses. With system animations off Compose finishes every animation at once, so the wren
 * holds still at the current progress.
 */
@Composable
private fun WrenSky(fraction: Float?, number: Int, delivered: Int, landed: Boolean, ground: Boolean = true) {
    val flight = remember { Animatable(0f) }
    LaunchedEffect(number) { flight.snapTo(0f) }
    LaunchedEffect(number, fraction, landed) {
        flight.animateTo(if (landed) 1f else fraction?.coerceIn(0f, 1f) ?: 0.4f, tween(600, easing = LinearOutSlowInEasing))
    }
    val hop = remember { Animatable(0f) }
    LaunchedEffect(landed) {
        if (landed) repeat(2) { hop.animateTo(1f, tween(180)); hop.animateTo(0f, tween(180)) }
    }
    val drop = remember { Animatable(1f) }
    LaunchedEffect(delivered) { if (delivered > 0) { drop.snapTo(0f); drop.animateTo(1f, tween(350, easing = FastOutLinearInEasing)) } }
    val semantics = Modifier.semantics {
        progressBarRangeInfo = if (fraction == null) ProgressBarRangeInfo.Indeterminate
            else ProgressBarRangeInfo(fraction.coerceIn(0f, 1f), 0f..1f)
    }
    val sky = Modifier.fillMaxWidth().height(84.dp).clipToBounds().then(if (landed) Modifier else semantics)
    if (landed) Canvas(sky) {
        ground(ground); pile(delivered, drop.value)
        wrenAt(size.width - 142.dp.toPx(), size.height - 47.dp.toPx() - 9.dp.toPx() * hop.value, sitting = true)
    } else {
        // Only a flying wren needs a clock.
        val clock = rememberInfiniteTransition(label = "wren")
        val wing by clock.animateFloat(1f, -0.55f, infiniteRepeatable(tween(240), RepeatMode.Reverse), label = "wing")
        val sway by clock.animateFloat(0f, 1f, infiniteRepeatable(tween(1_200, easing = LinearEasing), RepeatMode.Restart), label = "sway")
        Canvas(sky) {
            ground(ground); pile(delivered, drop.value)
            val end = size.width - 116.dp.toPx()
            val turn = kotlin.math.sin(sway * 2 * Math.PI).toFloat()
            wrenAt(end * flight.value, 6.dp.toPx() + 4.dp.toPx() * turn, sitting = false, wing = wing, swing = 8f * turn)
        }
    }
}

private fun path(data: String): Path = PathParser().parsePathString(data).toPath()

/** Drawn on a 74 by 53 grid whose top edge is at -4, facing right. */
private object WrenArt {
    val tail = path("M16 28L3 9l8-4 13 18z")
    val body = path("M10 28c2-13 19-18 32-16 8-6 20-2 20 7 0 13-14 23-30 23-13 0-23-4-22-14z")
    val belly = path("M24 41c10-9 24-9 37-19-1 12-14 20-29 20z")
    val brow = path("M47 14.5q6-3.5 12 0")
    val beak = path("M61 17l11 3-11 3.5z")
    val openWing = path("M20 26C18 12 12 2 4-4c14 2 30 12 34 27-4 7-12 8-18 3z")
    val foldedWing = path("M18 25c9-6 24-4 28 3-7 8-20 8-28 2z")
    val legs = path("M32 41v7M40 40v8M28 48h8M37 48h8")
    val picture = path("M62 63l8-11 5 6 3-3 4 8z")
    val feather = Color(0xFFB57F3A)
    val wing = Color(0xFF76502A)
    val cream = Color(0xFFF4F0E6)
}

private fun DrawScope.ground(show: Boolean) {
    if (show) drawLine(LeafSecondary, Offset(0f, size.height - 1.dp.toPx()), Offset(size.width, size.height - 1.dp.toPx()), 2.dp.toPx())
}

/** Up to four delivered comics, the newest [drop]ping onto the top. */
private fun DrawScope.pile(count: Int, drop: Float) {
    val shown = count.coerceAtMost(4)
    val w = 28.dp.toPx(); val h = 38.dp.toPx()
    val tilt = floatArrayOf(-7f, 4f, -3f, 6f)
    repeat(shown) { i ->
        val lift = if (i == shown - 1) 26.dp.toPx() * (1f - drop) else 0f
        translate(size.width - w - (12 + 5 * i).dp.toPx(), size.height - h - (2 + 2 * i).dp.toPx() - lift) {
            rotate(tilt[i], Offset(w / 2, h / 2)) {
                val r = CornerRadius(2.dp.toPx())
                drawRoundRect(LeafPrimary, Offset(-1.dp.toPx(), -1.dp.toPx()), Size(w + 2.dp.toPx(), h + 2.dp.toPx()), r)
                drawRoundRect(WrenArt.cream, size = Size(w, h), cornerRadius = r)
                drawRect(LeafAccent, size = Size(w, 4.dp.toPx()))
            }
        }
    }
}

private fun DrawScope.wrenAt(x: Float, y: Float, sitting: Boolean, wing: Float = 1f, swing: Float = 0f) {
    val unit = 64.dp.toPx() / 74f
    withTransform({ translate(x, y + 4 * unit); scale(unit, unit, Offset.Zero) }) {
        if (sitting) drawPath(WrenArt.legs, LeafAccent, style = Stroke(2f, cap = StrokeCap.Round))
        drawPath(WrenArt.tail, WrenArt.wing)
        drawPath(WrenArt.body, WrenArt.feather)
        drawPath(WrenArt.belly, WrenArt.cream)
        drawPath(WrenArt.brow, WrenArt.cream, style = Stroke(2.4f, cap = StrokeCap.Round))
        drawCircle(DeepInk, 2.3f, Offset(54f, 18.5f))
        drawPath(WrenArt.beak, LeafAccent)
        if (sitting) drawPath(WrenArt.foldedWing, WrenArt.wing)
        else {
            scale(1f, wing, Offset(26f, 26f)) { drawPath(WrenArt.openWing, WrenArt.wing) }
            rotate(swing, Offset(70f, 20f)) {
                drawLine(WrenArt.cream, Offset(70f, 20f), Offset(70f, 31f), 2f)
                drawRoundRect(WrenArt.cream, Offset(56f, 30f), Size(29f, 39f), CornerRadius(2f))
                drawRect(LeafAccent, Offset(56f, 30f), Size(29f, 5f))
                drawLine(LeafPrimary, Offset(61f, 41f), Offset(80f, 41f), 2.4f)
                drawLine(LeafPrimary, Offset(61f, 46f), Offset(74f, 46f), 2.4f)
                drawPath(WrenArt.picture, LeafSecondary)
            }
        }
    }
}
