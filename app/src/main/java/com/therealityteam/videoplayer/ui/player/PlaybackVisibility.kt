package com.therealityteam.videoplayer.ui.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.therealityteam.videoplayer.data.playback.FrameRect
import com.therealityteam.videoplayer.player.ScreenPose
import com.pico.spatial.ui.foundation.hover.SpatialHoverEffectGroup
import com.pico.spatial.ui.foundation.hover.spatialHoverEffect
import com.pico.spatial.ui.foundation.hover.spatialHoverEffectGroup
import com.pico.spatial.ui.foundation.hover.tween
import kotlin.math.hypot

/** Center the painted plate on the film edge, excluding the timeline's transparent preview lane. */
internal fun playbackPlateHalfHeight(height: Dp, previewOverhang: Dp): Dp =
    (height - previewOverhang).coerceAtLeast(0.dp) / 2

internal fun filmBottomInset(frame: FrameRect): Float =
    (1f - frame.top - frame.height).coerceIn(0f, 0.5f)

/** Project the film bottom onto the front of the cinema's control window. The angular
 * scale and optical center are calibrated in the private theater at the default seat.
 * Keep the bar within reach even when the near seat puts the screen edge outside view. */
internal fun cinemaFilmEdge(screen: ScreenPose, frame: FrameRect): Dp {
    val foot = screen.y - screen.height * (0.5f - filmBottomInset(frame))
    val depth = hypot(screen.x, screen.z).coerceAtLeast(0.1f)
    val slope = ((ScreenPose.STANDING_EYE - foot) / depth).coerceIn(0.025f, 0.35f)
    return 960.dp * slope - 20.dp
}

internal const val BAR_QUIET_MS = 3_000L

// PICO keeps gaze private. Re-entry cancels the pending exit at its current
// opacity. Once idle, defer a new reveal for the lifetime of this layer using
// the maximum SDK delay. A visible layer stays visible and a hidden one stays
// hidden. The next picture tap replaces the layer and drops the deferred effect.
internal fun controlsHoverDelay(active: Boolean, idle: Boolean): Int = when {
    !active -> BAR_QUIET_MS.toInt()
    idle -> Int.MAX_VALUE
    else -> 0
}

// On PICO, alpha alone leaves buttons hittable. Apply the same delayed spatial
// animation to the clip, so the OS drops targets only when it hides the surface.
private val controlBounds = RoundedCornerShape(0.dp)
internal fun controlsClipSize(active: Boolean, idle: Boolean, size: IntSize): IntSize =
    if (idle && !active) IntSize.Zero else size

internal fun controlsCanExpire(autoHide: Boolean, playing: Boolean, holds: Int, hovered: Boolean) =
    autoHide && playing && holds == 0 && !hovered

/** Each bar places the open panel relative to the whole bar, regardless of the button
 * that owns it. Menu state and dismissal stay at the original call site. */
internal class ControlPanel {
    class Menu(val width: Dp, val onDismiss: () -> Unit, val content: @Composable () -> Unit)

    var menu by mutableStateOf<Menu?>(null)
        private set

    @Composable
    fun Show(width: Dp, onDismiss: () -> Unit, content: @Composable () -> Unit) {
        val dismiss by rememberUpdatedState(onDismiss)
        val latest by rememberUpdatedState(content)
        DisposableEffect(this, width) {
            val entry = Menu(width, { dismiss() }) { latest() }
            menu = entry
            onDispose { if (menu === entry) menu = null }
        }
    }
}

internal val LocalControlPanel = staticCompositionLocalOf<ControlPanel> { error("Missing playback menu host") }
private val LocalPictureTrigger = staticCompositionLocalOf<SpatialHoverEffectGroup?> { null }

/** The OS coordinates exit delays. Keep button labels and seek badges in their own groups. */
@Composable
internal fun Modifier.holdPictureDismissal(): Modifier {
    val trigger = LocalPictureTrigger.current ?: return this
    return spatialHoverEffectGroup(trigger).spatialHoverEffect()
}

internal val sharedMenuPadding = platePadding + controlRowPadding

@Composable
internal fun PlaybackControlLayers(
    vm: PlaybackViewModel, idle: Boolean, barHeight: Dp,
    modifier: Modifier = Modifier, controls: @Composable () -> Unit,
) {
    val slot = remember { ControlPanel() }
    val menu = slot.menu.takeIf { barMenuOpen() }
    val barWidth = PLAYBACK_CONTROLS_WIDTH + platePadding * 2
    // Both panel widths fit inside the bar. Keep the Augment fixed so opening a
    // list cannot stretch the previous frame or move the bar under the pointer.
    val group = remember { SpatialHoverEffectGroup.obtain() }
    val trigger = remember(group) { group.behavior(SpatialHoverEffectGroup.Behavior.Trigger) }
    val follower = remember(group) { group.behavior(SpatialHoverEffectGroup.Behavior.Responder) }
    val picture = Modifier.spatialHoverEffectGroup(follower).controlsVisibility(idle)
        .playbackPictureInput(vm, dismissOnly = true)
    Box(modifier, contentAlignment = Alignment.BottomCenter) {
        // The picture follows the bar's clip but cannot trigger it. A tap reaches this
        // layer only while the controls are still visible, including their exit delay.
        if (menu != null) Spacer(Modifier.matchParentSize().then(picture))
        Box(Modifier.width(barWidth).height(barHeight + PANEL_MAX_HEIGHT), contentAlignment = Alignment.BottomCenter) {
            CompositionLocalProvider(LocalControlPanel provides slot, LocalPictureTrigger provides trigger.takeIf { menu != null }) {
                ControlSurfaces(vm, barHeight, menu, idle, picture, controls)
            }
        }
    }
}

@Composable
private fun ControlSurfaces(
    vm: PlaybackViewModel, barHeight: Dp, menu: ControlPanel.Menu?,
    idle: Boolean, picture: Modifier, controls: @Composable () -> Unit,
) {
    Box(Modifier.fillMaxWidth()) {
        // Share just the empty padding. The time badge still has its own lane above the rail.
        // A single parent effect preserves independent button hints and timeline previews.
        // PICO cancels the pending exit when gaze returns. The app gets no gaze callbacks.
        Column(
            modifier = Modifier.fillMaxWidth().controlsVisibility(idle),
            verticalArrangement = Arrangement.spacedBy(-sharedMenuPadding),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (menu != null) {
                // Expiry of the app timer says nothing about private gaze. Keep the
                // same input target while the system is still showing this menu.
                Box(Modifier.zIndex(1f).holdPictureDismissal().controlActivity(vm)) { menu.content() }
            }
            BarPlate(Modifier.controlActivity(vm), controls)
        }
        if (menu != null) {
            // Both sides belong to the movie. Leave the center clear for the menu.
            Row(Modifier.matchParentSize().padding(bottom = barHeight - sharedMenuPadding)) {
                Spacer(Modifier.weight(1f).fillMaxHeight().then(picture))
                Spacer(Modifier.width(menu.width))
                Spacer(Modifier.weight(1f).fillMaxHeight().then(picture))
            }
        }
    }
}

private fun Modifier.controlsVisibility(idle: Boolean) = spatialHoverEffect { hover ->
    val active = hover.isActive
    animation(tween(durationMillis = 0, delayMillis = controlsHoverDelay(active, idle))) {
        val bounds = controlsClipSize(active, idle, hover.size)
        clipShape(controlBounds, bounds)
        alpha(if (bounds == IntSize.Zero) 0f else 1f)
    }
}

/** Controller/mouse hover and presses reach Compose. A press holds the controls even
 * outside the surface, until release or cancellation, including a drag or menu scroll. */
internal fun Modifier.controlActivity(vm: PlaybackViewModel) = pointerInput(vm) {
    val owner = Any()
    var holding = false
    try {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val pressed = event.changes.any { it.pressed }
                if (pressed != holding) {
                    holding = pressed
                    vm.holdControls(holding)
                }
                when (event.type) {
                    PointerEventType.Enter -> vm.setControlsHovered(true, owner)
                    PointerEventType.Exit -> vm.setControlsHovered(false, owner)
                    PointerEventType.Press, PointerEventType.Release -> {
                        // PICO can end a gesture without sending a matching pointer Exit.
                        vm.setControlsHovered(false, owner)
                        vm.touchControls()
                    }
                    PointerEventType.Scroll -> vm.touchControls()
                    PointerEventType.Move -> if (pressed) vm.touchControls()
                }
            }
        }
    } finally {
        vm.setControlsHovered(false, owner)
        if (holding) vm.holdControls(false)
    }
}
