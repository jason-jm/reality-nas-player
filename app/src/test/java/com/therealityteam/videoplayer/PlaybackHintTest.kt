package com.therealityteam.videoplayer

import com.therealityteam.videoplayer.ui.player.PlaybackHintState
import com.therealityteam.videoplayer.ui.player.PlaybackHintState.Input
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class PlaybackHintTest {
    private val hints = PlaybackHintState()
    private val play = Any()
    private val subtitles = Any()

    @Test fun restingPointerRevealsAfterDwellAndLeavingClearsImmediately() = runBlocking {
        assertNull(hints.current.value)
        assertNull(hints.text.value)
        hints.enter(play, "Play", Input.POINTER)
        val request = hints.current.value!!
        val timer = launch(start = CoroutineStart.UNDISPATCHED) { hints.present(request) }
        assertNull(hints.text.value)
        hints.enter(play, "Play", Input.POINTER)
        assertSame(request, hints.current.value)
        assertEquals("Play", withTimeout(5_000) { hints.text.first { it != null } })
        hints.leave(play, Input.POINTER)
        assertNull(hints.text.value)
        timer.cancelAndJoin()
    }

    @Test fun switchingButtonsIgnoresThePreviousDwellAndLateExit() = runBlocking {
        hints.enter(play, "Play", Input.POINTER)
        val previous = hints.current.value!!
        val timer = launch(start = CoroutineStart.UNDISPATCHED) { hints.present(previous) }
        hints.enter(subtitles, "Subtitles", Input.HOLD)
        hints.leave(play, Input.POINTER)
        timer.join()
        assertEquals("Subtitles", hints.text.value)
        hints.enter(play, "Play", Input.KEYBOARD)
        assertNull(hints.text.value)
        hints.leave(subtitles)
        assertSame(play, hints.current.value!!.owner)
    }

    @Test fun switchingInputOnOneButtonPreservesTheActiveInput() {
        hints.enter(play, "Play", Input.KEYBOARD)
        hints.enter(play, "Play", Input.HOLD)
        hints.leave(play, Input.KEYBOARD)
        hints.leave(play, Input.POINTER)
        assertEquals("Play", hints.text.value)
        hints.leave(play, Input.HOLD)
        assertNull(hints.text.value)
    }

    @Test fun disposalOrDisablingClearsOnlyTheControlThatWasRemoved() {
        hints.enter(play, "Reset", Input.HOLD)
        hints.enter(subtitles, "Reset", Input.HOLD)
        hints.leave(play)
        assertEquals("Reset", hints.text.value)
        hints.leave(subtitles)
        assertNull(hints.current.value)
        assertNull(hints.text.value)
    }

    @Test fun closedWindowAndNewVisitCannotReviveAnOldLabel() = runBlocking {
        hints.enter(play, "Play", Input.KEYBOARD)
        val previous = hints.current.value!!
        hints.dismiss()
        hints.enter(play, "Play", Input.KEYBOARD)
        assertNotSame(previous, hints.current.value)
        hints.present(previous)
        assertNull(hints.text.value)
        hints.dismiss()
        assertNull(hints.current.value)
    }

    @Test fun missingExitExpiresTheLabel() = runBlocking {
        hints.enter(play, "Play", Input.HOLD)
        assertEquals("Play", hints.text.value)
        withTimeout(10_000) { hints.present(hints.current.value!!) }
        assertNull(hints.text.value)
        assertNull(hints.current.value)
    }
}
