package com.therealityteam.videoplayer.ui.player

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateMapOf
import com.pico.spatial.ui.foundation.hover.SpatialHoverEffectGroup
import com.pico.spatial.ui.foundation.hover.spatialHoverEffectGroup
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isOutOfBounds
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest

/** The focused player window owns one label, including its menu controls. */
internal class PlaybackHintState {
    val toolbarLabels = mutableStateMapOf<SpatialHoverEffectGroup, String>()

    enum class Input { POINTER, KEYBOARD, HOLD }

    // Identity distinguishes a new visit to the same button from an old delay or late exit.
    class Request(val owner: Any, val text: String, val input: Input)

    private val target = MutableStateFlow<Request?>(null)
    private val label = MutableStateFlow<String?>(null)
    val current = target.asStateFlow()
    val text = label.asStateFlow()

    fun enter(owner: Any, text: String, input: Input) {
        val existing = target.value
        if (existing != null && existing.owner === owner && existing.input == input && existing.text == text) return
        label.value = if (input == Input.HOLD) text else null
        target.value = Request(owner, text, input)
    }

    suspend fun present(request: Request) {
        if (request.input != Input.HOLD) delay(1_500)
        if (target.value !== request) return
        label.value = request.text
        // Some devices omit Exit when their window changes. Avoid leaving a label over the film.
        delay(5_000)
        if (target.value === request) dismiss()
    }

    fun leave(owner: Any, input: Input? = null) {
        val current = target.value ?: return
        if (current.owner === owner && (input == null || current.input == input)) dismiss()
    }

    fun dismiss() {
        target.value = null
        label.value = null
    }
}

internal val LocalPlaybackHint = staticCompositionLocalOf<PlaybackHintState?> { null }

@Composable
internal fun rememberPlaybackHintState(vararg surfaceKeys: Any?): PlaybackHintState {
    val state = remember(*surfaceKeys) { PlaybackHintState() }
    LaunchedEffect(state) { state.current.collectLatest { request -> request?.let { state.present(it) } } }
    DisposableEffect(state) { onDispose { state.dismiss() } }
    return state
}

/** Route private gaze feedback from an individual button to the clock's second line. */
@Composable
internal fun Modifier.toolbarButtonHint(text: String, enabled: Boolean = true): Modifier {
    val state = LocalPlaybackHint.current ?: return this
    if (!enabled) return this
    val group = remember { SpatialHoverEffectGroup.obtain() }
    DisposableEffect(state, group, text) {
        state.toolbarLabels[group] = text
        onDispose { state.toolbarLabels.remove(group) }
    }
    return this.spatialHoverEffectGroup(group).playbackHint(text)
}

/**
 * Receives only ordinary pointer/focus events delivered to this control. The OS keeps gaze hover
 * private. Holding a control offers the same label on a controller without executing a short click.
 */
@Composable
internal fun Modifier.playbackHint(text: String, enabled: Boolean = true): Modifier {
    val state = LocalPlaybackHint.current ?: return this
    if (!enabled) return this
    val owner = remember(state, text) { Any() }
    val inputMode = LocalInputModeManager.current
    DisposableEffect(owner) { onDispose { state.leave(owner) } }
    return this
        .onFocusChanged {
            if (it.isFocused && inputMode.inputMode == InputMode.Keyboard) {
                state.enter(owner, text, PlaybackHintState.Input.KEYBOARD)
            } else {
                state.leave(owner, PlaybackHintState.Input.KEYBOARD)
            }
        }
        .pointerInput(owner) {
            awaitPointerEventScope {
                while (true) {
                    when (awaitPointerEvent(PointerEventPass.Initial).type) {
                        PointerEventType.Enter -> state.enter(owner, text, PlaybackHintState.Input.POINTER)
                        PointerEventType.Exit -> state.leave(owner, PlaybackHintState.Input.POINTER)
                        else -> Unit
                    }
                }
            }
        }
        .pointerInput(owner) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                state.dismiss()
                if (awaitLongPressOrCancellation(down.id) != null) {
                    state.enter(owner, text, PlaybackHintState.Input.HOLD)
                    // Handle the release before the existing clickable. A normal tap passes untouched.
                    do {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val movedOutside = event.changes.any { it.id == down.id && it.isOutOfBounds(size, extendedTouchPadding) }
                        if (event.type == PointerEventType.Exit || movedOutside) state.leave(owner, PlaybackHintState.Input.HOLD)
                        event.changes.forEach { if (it.previousPressed && !it.pressed) it.consume() }
                    } while (event.changes.any { it.pressed })
                    state.leave(owner, PlaybackHintState.Input.HOLD)
                }
            }
        }
        .semantics {
            onLongClick(label = text) {
                state.enter(owner, text, PlaybackHintState.Input.HOLD)
                true
            }
        }
}
