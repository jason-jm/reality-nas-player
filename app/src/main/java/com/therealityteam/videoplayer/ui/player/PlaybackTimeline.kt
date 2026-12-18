package com.therealityteam.videoplayer.ui.player

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.foundation.hover.SpatialHoverEffectGroup
import com.pico.spatial.ui.foundation.hover.spatialHoverEffectGroup
import com.pico.spatial.ui.foundation.hover.spatialHoverEffect
import com.pico.spatial.ui.foundation.hover.tween
import com.therealityteam.videoplayer.R
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

internal val SEEK_INSET = 16.dp
private val RAIL_HEIGHT = 48.dp
private val PREVIEW_TO_RAIL_CENTER = 12.dp

private val seekBadgeHeight: Dp
    @Composable get() = with(LocalDensity.current) { maxOf(26.dp, 20.sp.toDp() + 6.dp) }

internal val timelineRailCenter: Dp
    @Composable get() = maxOf(RAIL_HEIGHT / 2, seekBadgeHeight + PREVIEW_TO_RAIL_CENTER)
private val THUMB_HIT_RADIUS = 32.dp
private val PREVIEW_SPACING = 10.dp

/** A gesture owns the duration it started with, including while a remote stream is buffering. */
internal class TimelineScrub {
    data class Point(val positionMs: Long, val durationMs: Long)

    var point by mutableStateOf<Point?>(null)
        private set

    fun move(fraction: Float, durationMs: Long): Long? {
        val length = point?.durationMs ?: durationMs
        if (length <= 0 || !fraction.isFinite()) return null
        val target = (fraction.coerceIn(0f, 1f).toDouble() * length).roundToLong()
        point = Point(target, length)
        return target
    }

    fun finish(): Long? {
        val target = point?.positionMs
        point = null
        return target
    }
}

/** Coordinates are relative to the stationary track, including when the ray passes the moving thumb. */
internal fun timelineFraction(x: Float, width: Float, inset: Float, rtl: Boolean): Float? {
    val span = width - 2 * inset
    if (!x.isFinite() || span <= 0f) return null
    val fraction = ((x - inset) / span).coerceIn(0f, 1f)
    return if (rtl) 1f - fraction else fraction
}

/** Physical screen positions are shared by the compositor targets and the press handler, including in RTL. */
internal class TimelineTrack(val width: Int, val inset: Float, val grabRadius: Float, spacing: Float, val rtl: Boolean) {
    val span = (width - 2 * inset).coerceAtLeast(0f)
    val intervals = (span / spacing).roundToInt().coerceIn(1, 128)
    fun x(fraction: Float): Float = inset + span * if (rtl) 1f - fraction else fraction
    fun stop(x: Float): Int {
        val fraction = timelineFraction(x, width.toFloat(), inset, rtl = false) ?: return 0
        val nearest = (fraction * intervals).roundToInt()
        // Compose lays out hit regions in whole pixels. Resolve the same boundary for a pinch.
        return when {
            nearest > 0 && x < boundary(nearest) -> nearest - 1
            nearest < intervals && x >= boundary(nearest + 1) -> nearest + 1
            else -> nearest
        }
    }
    fun stopX(index: Int): Float = inset + span * index / intervals
    fun stopFraction(index: Int): Float = if (rtl) 1f - index.toFloat() / intervals else index.toFloat() / intervals

    // Consecutive cells have the same boundary in the layout and in hit testing.
    fun boundary(index: Int): Int = when (index) {
        0 -> 0
        intervals + 1 -> width
        else -> (inset + (index - 0.5f) * span / intervals).roundToInt()
    }
}

internal class TimelinePress(
    private val track: TimelineTrack, private val downX: Float, private val downY: Float,
    val anchor: Float, private val slop: Float,
) {
    val grabbed = abs(downX - track.x(anchor)) <= track.grabRadius
    val stop = track.stop(downX)
    var tapValid by mutableStateOf(true)
        private set

    fun move(x: Float, y: Float): Float? {
        if (!x.isFinite() || !y.isFinite()) return null
        val dx = x - downX
        if (!grabbed) {
            if (abs(dx) > slop || abs(y - downY) > slop) tapValid = false
            return null
        }
        val delta = if (track.rtl) -dx else dx
        return (anchor + delta / track.span).coerceIn(0f, 1f)
    }
}

@Composable
internal fun PlaybackTimeline(
    positionMs: Long,
    durationMs: Long,
    scrubbing: Boolean,
    onPreview: (fraction: Float, dragging: Boolean) -> Unit,
    onFinish: () -> Unit,
    modifier: Modifier = Modifier,
    marks: @Composable BoxScope.() -> Unit = {},
) {
    val enabled = durationMs > 0
    val fraction = if (enabled) (positionMs.toDouble() / durationMs).toFloat().coerceIn(0f, 1f) else 0f
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val preview by rememberUpdatedState(onPreview)
    val finish by rememberUpdatedState(onFinish)
    val currentHints by rememberUpdatedState(LocalPlaybackHint.current)
    val name = stringResource(R.string.pc_seek_bar)
    val inputMode = LocalInputModeManager.current.inputMode
    var focused by remember { mutableStateOf(false) }
    val colors = PicoTheme.colorScheme
    val density = LocalDensity.current
    val timeLane = seekBadgeHeight
    // The top of the 48dp touch target can share space with the time label. Its text stays
    // above the tick while the full height remains available to grab the handle.
    val railTop = timelineRailCenter - RAIL_HEIGHT / 2
    var press by remember { mutableStateOf<TimelinePress?>(null) }
    val liveFraction by rememberUpdatedState(fraction)
    BoxWithConstraints(
        modifier = modifier.height(railTop + RAIL_HEIGHT).clipToBounds(),
        contentAlignment = AbsoluteAlignment.TopLeft,
    ) {
        val track = remember(constraints.maxWidth, density.density, rtl) {
            with(density) { TimelineTrack(constraints.maxWidth, SEEK_INSET.toPx(), THUMB_HIT_RADIUS.toPx(), PREVIEW_SPACING.toPx(), rtl) }
        }
        val thumbX = track.x(fraction)
        Box(Modifier.fillMaxWidth().absoluteOffset(y = railTop).height(RAIL_HEIGHT)
            .semantics {
                contentDescription = name
                stateDescription = "${formatTime(positionMs)} / ${formatTime(durationMs)}"
                progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f)
                if (enabled) {
                    setProgress { target ->
                        if (!target.isFinite()) return@setProgress false
                        preview(target, false)
                        finish()
                        true
                    }
                } else disabled()
            }
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) currentHints?.dismiss()
            }
            .onKeyEvent {
                if (!enabled || it.type != KeyEventType.KeyDown) return@onKeyEvent false
                val step = if (rtl) -0.01f else 0.01f
                val target = when (it.key) {
                    Key.DirectionLeft -> fraction - step
                    Key.DirectionRight -> fraction + step
                    Key.MoveHome -> 0f
                    Key.MoveEnd -> 1f
                    else -> return@onKeyEvent false
                }
                preview(target, false)
                finish()
                true
            }
            .focusable(enabled)
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        if (event.type == PointerEventType.Enter || event.type == PointerEventType.Press) {
                            currentHints?.dismiss()
                        }
                    }
                }
            }
            .pointerInput(enabled, track) {
                if (!enabled || track.span <= 0f) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val gesture = TimelinePress(track, down.position.x, down.position.y, liveFraction, viewConfiguration.touchSlop)
                    down.consume()
                    press = gesture
                    if (gesture.grabbed) preview(gesture.anchor, false)
                    try {
                        while (true) {
                            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            if (change.isConsumed) break
                            if (!change.pressed) {
                                change.consume()
                                if (!gesture.grabbed && gesture.tapValid) {
                                    preview(track.stopFraction(gesture.stop), false)
                                    finish()
                                }
                                break
                            }
                            val target = gesture.move(change.position.x, change.position.y)
                            if (target != null && change.position.x != change.previousPosition.x) preview(target, true)
                            change.consume()
                        }
                    } finally {
                        // The ray may lose its coordinates on release. Commit the last held position.
                        if (gesture.grabbed) finish()
                        press = null
                    }
                }
            },
            contentAlignment = AbsoluteAlignment.TopLeft,
        ) {
            Canvas(Modifier.matchParentSize()) {
                val start = track.x(0f)
                val y = center.y
                drawLine(colors.labelPrimary.copy(alpha = 0.46f), Offset(start, y), Offset(track.x(1f), y), 6.dp.toPx(), StrokeCap.Round)
                if (fraction > 0f) drawLine(colors.labelSecondary, Offset(start, y), Offset(thumbX, y), 6.dp.toPx(), StrokeCap.Round)
            }
            marks()
            val left = (thumbX - track.grabRadius).roundToInt().coerceIn(0, track.width)
            val right = (thumbX + track.grabRadius).roundToInt().coerceIn(left, track.width)
            val pivot = if (right > left) ((thumbX - left) / (right - left)).coerceIn(0f, 1f) else 0.5f
            Canvas(Modifier.absoluteOffset { IntOffset(left, 0) }
                .size(with(density) { (right - left).toDp() }, RAIL_HEIGHT)
                .holdPictureDismissal().spatialHoverEffect { hover ->
                    val grow = enabled && (hover.isActive || scrubbing || (focused && inputMode == InputMode.Keyboard))
                    scale(if (grow) 1.5f else 1f, TransformOrigin(pivot, 0.5f))
                }) {
                drawCircle(colors.labelPrimaryLight, 7.dp.toPx(), Offset(thumbX - left, center.y))
            }
        }
        if (enabled && track.span > 0f) {
            val active = press
            when {
                scrubbing -> SeekTimeLabel(formatTime(positionMs), durationMs, thumbX, track.width, timeLane)
                active == null -> TrackHoverPreviews(track, thumbX, durationMs, timeLane, railTop)
                !active.grabbed && active.tapValid -> {
                    val x = track.stopX(active.stop)
                    val target = (track.stopFraction(active.stop) * durationMs.toDouble()).roundToLong()
                    SeekTimeLabel(formatTime(target), durationMs, x, track.width, timeLane)
                    Canvas(Modifier.fillMaxWidth().absoluteOffset(y = railTop).height(RAIL_HEIGHT)) { drawPreviewTick(x) }
                }
            }
        }
    }
}

/** Gaze hover is rendered by PICO outside the app. Each rail cell reveals its own time and tick;
 * a tap uses the very same stop. No eye tracking permission or gaze samples are needed. */
@Composable
private fun TrackHoverPreviews(track: TimelineTrack, thumbX: Float, durationMs: Long, timeLane: Dp, railTop: Dp) {
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer(cacheSize = track.intervals + 1)
    val style = seekTimeStyle()
    val digits = remember(durationMs) { formatTime(durationMs).length }
    val stops = remember(track, durationMs, measurer, style) {
        List(track.intervals + 1) { i ->
            val target = (track.stopFraction(i) * durationMs.toDouble()).roundToLong()
            measurer.measure(formatTime(target), style, maxLines = 1)
        }
    }
    val handleLeft = (thumbX - track.grabRadius).roundToInt()
    val handleRight = (thumbX + track.grabRadius).roundToInt()
    val reveal = Modifier.spatialHoverEffect { hover ->
        animation(tween(durationMillis = 0)) { alpha(if (hover.isActive) 1f else 0f) }
    }
    for (i in stops.indices) {
        val x = track.stopX(i)
        var left = track.boundary(i)
        var right = track.boundary(i + 1)
        if (x < thumbX) right = minOf(right, handleLeft) else left = maxOf(left, handleRight)
        if (left >= right) continue
        key(i) {
            // Each narrow cell triggers its own badge. Giving the badge its real bounds keeps
            // the PICO compositor from cropping it to the width of the cell on first hover.
            val group = remember { SpatialHoverEffectGroup.obtain() }
            val responder = remember(group) { group.behavior(SpatialHoverEffectGroup.Behavior.Responder) }
            Canvas(Modifier.absoluteOffset { IntOffset(left, 0) }.absoluteOffset(y = railTop)
                .size(with(density) { (right - left).toDp() }, RAIL_HEIGHT)
                .holdPictureDismissal().spatialHoverEffectGroup(group).then(reveal)) {
                drawPreviewTick((x - left).coerceIn(0f, size.width))
            }
            SeekTimeBadge(stops[i], digits, x, track.width, timeLane, Modifier.spatialHoverEffectGroup(responder).then(reveal))
        }
    }
}

@Composable
private fun SeekTimeLabel(time: String, durationMs: Long, centerX: Float, trackWidth: Int, timeLane: Dp) {
    val measurer = rememberTextMeasurer()
    val style = seekTimeStyle()
    val layout = remember(time, measurer, style) { measurer.measure(time, style, maxLines = 1) }
    val digits = remember(durationMs) { formatTime(durationMs).length }
    SeekTimeBadge(layout, digits, centerX, trackWidth, timeLane)
}

@Composable
private fun seekTimeStyle(): TextStyle = PicoTheme.typography.bodyMedium.copy(
    color = Color.White, fontSize = 16.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum",
)

@Composable
private fun SeekTimeBadge(
    text: TextLayoutResult, digits: Int, centerX: Float, trackWidth: Int, height: Dp,
    effect: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val width = with(density) { maxOf((digits * 11 + 16).dp.roundToPx(), text.size.width + 16.dp.roundToPx()) }
        .coerceAtMost(trackWidth)
    val left = (centerX - width / 2f).roundToInt().coerceIn(0, trackWidth - width)
    Canvas(Modifier.absoluteOffset { IntOffset(left, 0) }.size(with(density) { width.toDp() }, height).then(effect)) {
        drawRoundRect(Color(0xED23272D), cornerRadius = CornerRadius(8.dp.toPx()))
        drawText(text, topLeft = Offset((size.width - text.size.width) / 2, (size.height - text.size.height) / 2))
    }
}

private fun DrawScope.drawPreviewTick(x: Float) {
    val y = center.y
    val dark = Color(0xFF272B32)
    drawLine(Color.White, Offset(x, y - 7.dp.toPx()), Offset(x, y + 6.dp.toPx()), 4.dp.toPx(), StrokeCap.Round)
    drawLine(dark, Offset(x, y - 7.dp.toPx()), Offset(x, y + 6.dp.toPx()), 1.5.dp.toPx(), StrokeCap.Round)
    val tip = Path().apply {
        moveTo(x - 3.5.dp.toPx(), y - 10.dp.toPx())
        lineTo(x + 3.5.dp.toPx(), y - 10.dp.toPx())
        lineTo(x, y - 5.dp.toPx())
        close()
    }
    drawPath(tip, dark)
}
