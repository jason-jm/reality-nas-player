package com.therealityteam.videoplayer

import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.therealityteam.videoplayer.data.playback.FrameRect
import com.therealityteam.videoplayer.player.Environments
import com.therealityteam.videoplayer.player.ScreenPose
import com.therealityteam.videoplayer.player.SeatDistance
import com.therealityteam.videoplayer.ui.player.cinemaFilmEdge
import com.therealityteam.videoplayer.ui.player.filmBottomInset
import com.therealityteam.videoplayer.ui.player.playbackPlateHalfHeight
import com.therealityteam.videoplayer.ui.player.BAR_QUIET_MS
import com.therealityteam.videoplayer.ui.player.controlsCanExpire
import com.therealityteam.videoplayer.ui.player.controlsClipSize
import com.therealityteam.videoplayer.ui.player.controlsHoverDelay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackVisibilityTest {
    @Test fun theVisibleHalfExcludesTheTimePreview() {
        assertEquals(57.5.dp, playbackPlateHalfHeight(136.dp, 21.dp))
        assertEquals(57.5.dp, playbackPlateHalfHeight(150.dp, 35.dp))
        assertEquals(65.dp, playbackPlateHalfHeight(151.dp, 21.dp))
    }

    @Test fun letterboxMovesControlsToTheFilmButCroppingNeverDropsThemBelowTheWindow() {
        assertEquals(0f, filmBottomInset(FrameRect.FULL), 0f)
        assertEquals(0.125f, filmBottomInset(FrameRect(0f, 0.125f, 1f, 0.75f)), 0.0001f)
        assertEquals(0f, filmBottomInset(FrameRect(0f, -0.125f, 1f, 1.25f)), 0f)
    }

    @Test fun eachSeatUsesTheActualScreenAndKeepsControlsInView() {
        val privateTheater = requireNotNull(Environments.byId("private_theater"))
        val center = requireNotNull(privateTheater.screenPose())
        assertEquals(170f, cinemaFilmEdge(center, FrameRect.FULL).value, 1f)
        val letterbox = FrameRect(0f, 0.125f, 1f, 0.75f)
        assertTrue(cinemaFilmEdge(center, letterbox) < cinemaFilmEdge(center, FrameRect.FULL))
        val giant = ScreenPose(0f, 1.64f, -2f, 0f, 30f, 15f)
        assertEquals(316.dp, cinemaFilmEdge(giant, FrameRect.FULL))
        for (env in Environments.all + Environments.darkCinema) {
            for (seat in env.seatChoices) for (row in SeatDistance.entries) {
                val screen = env.screenPose(seat, row) ?: continue
                assertTrue(env.id, cinemaFilmEdge(screen, FrameRect.FULL).value in 4f..316f)
            }
        }
    }

    @Test fun onlyRunningPlaybackWithAutoHideGetsATimeout() {
        assertEquals(3_000L, BAR_QUIET_MS)
        assertTrue(controlsCanExpire(autoHide = true, playing = true, holds = 0, hovered = false))
        assertFalse(controlsCanExpire(autoHide = false, playing = true, holds = 0, hovered = false))
        assertFalse(controlsCanExpire(autoHide = true, playing = false, holds = 0, hovered = false))
    }

    @Test fun returningGazeCannotStartANewRevealAfterExpiry() {
        assertEquals(0, controlsHoverDelay(active = true, idle = false))
        assertEquals(Int.MAX_VALUE, controlsHoverDelay(active = true, idle = true))
        for (idle in listOf(false, true)) {
            assertEquals(3_000, controlsHoverDelay(active = false, idle = idle))
        }
    }

    @Test fun onlyTheExpiredExitClipsTheMenuAndBarOutOfHitTesting() {
        for (width in listOf(480, 640)) {
            val size = IntSize(width, 534)
            for (active in listOf(false, true)) {
                assertEquals(size, controlsClipSize(active = active, idle = false, size = size))
            }
            assertEquals(size, controlsClipSize(active = true, idle = true, size = size))
            assertEquals(IntSize.Zero, controlsClipSize(active = false, idle = true, size = size))
        }
    }

    @Test fun leavingThePanelWhileDraggingStillWaitsForTheLastRelease() {
        for (holds in 2 downTo 0) {
            assertFalse(controlsCanExpire(autoHide = true, playing = true, holds = holds, hovered = true))
            assertEquals(holds == 0, controlsCanExpire(autoHide = true, playing = true, holds = holds, hovered = false))
        }
    }
}
