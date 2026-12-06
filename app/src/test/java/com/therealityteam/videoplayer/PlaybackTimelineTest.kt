package com.therealityteam.videoplayer

import com.therealityteam.videoplayer.ui.player.TimelineScrub
import com.therealityteam.videoplayer.ui.player.TimelinePress
import com.therealityteam.videoplayer.ui.player.TimelineTrack
import com.therealityteam.videoplayer.ui.player.timelineFraction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackTimelineTest {
    @Test
    fun grabbingInsideTheLargerTargetStartsFromThePlayheadAndKeepsItsOffset() {
        for (rtl in listOf(false, true)) {
            val track = TimelineTrack(432, 16f, 32f, 10f, rtl)
            val start = track.x(0.5f) + 30
            val press = TimelinePress(track, start, 24f, 0.5f, 8f)
            assertTrue(press.grabbed)
            assertEquals(0.5f, press.move(start, 24f)!!, 0.0001f)
            val direction = if (rtl) -1 else 1
            assertEquals(0.75f, press.move(start + direction * 100, -60f)!!, 0.0001f)
            assertEquals(0.25f, press.move(start - direction * 100, 100f)!!, 0.0001f)
            assertEquals(1f, press.move(start + direction * 600, 0f)!!, 0.0001f)
            assertEquals(0f, press.move(start - direction * 600, 0f)!!, 0.0001f)
        }
    }

    @Test
    fun aTrackTapPicksTheDisplayedTimeAndAMovingPinchStaysCancelled() {
        for (rtl in listOf(false, true)) {
            val track = TimelineTrack(432, 16f, 32f, 10f, rtl)
            for (i in 0..track.intervals) {
                val x = track.stopX(i)
                val farAnchor = if (track.stopFraction(i) < 0.5f) 1f else 0f
                val press = TimelinePress(track, x + 1, 24f, farAnchor, 8f)
                assertFalse(press.grabbed)
                assertEquals(i, press.stop)
                assertEquals(x, track.x(track.stopFraction(press.stop)), 0.0001f)
                assertNull(press.move(x + 4, 26f))
                assertTrue(press.tapValid)
                assertNull(press.move(x + 1, 34f))
                assertNull(press.move(x + 1, 24f))
                assertFalse(press.tapValid)
            }
            val pan = TimelinePress(track, 100f, 24f, 0.5f, 8f)
            assertNull(pan.move(160f, 24f))
            assertFalse(pan.tapValid)
        }
    }

    @Test
    fun theEndsOfTheRailPreviewTheStartAndEndInEitherReadingDirection() {
        for (rtl in listOf(false, true)) {
            val track = TimelineTrack(978, 16f, 32f, 10f, rtl)
            assertEquals(if (rtl) 1f else 0f, track.stopFraction(track.stop(0f)))
            assertEquals(if (rtl) 0f else 1f, track.stopFraction(track.stop(978f)))
            for (i in 0..track.intervals) {
                val left = track.boundary(i)
                val right = track.boundary(i + 1)
                assertEquals(i, track.stop((left + right) / 2f))
                assertEquals(i, track.stop(left.toFloat()))
                assertEquals(i, track.stop(right - 0.1f))
            }
        }
    }

    @Test
    fun movesUseTheStationaryTrackInBothDirections() {
        val scrub = TimelineScrub()
        fun at(x: Float) = scrub.move(timelineFraction(x, 232f, 16f, false)!!, 120_000)
        assertEquals(30_000L, at(66f))
        assertEquals(90_000L, at(166f))
        assertEquals(60_000L, at(116f))
        assertEquals(60_000L, scrub.finish())
        assertNull(scrub.finish())
    }

    @Test
    fun bufferingOrAnInvalidSampleCannotResetTheLastHeldTime() {
        val scrub = TimelineScrub()
        scrub.move(0.25f, 120_000)
        assertEquals(90_000L, scrub.move(0.75f, 0))
        assertNull(scrub.move(Float.NaN, 0))
        assertEquals(90_000L, scrub.finish())
        assertNull(scrub.move(0.8f, 0))
        assertEquals(5_000L, scrub.move(0.5f, 10_000))
    }

    @Test
    fun bothEndsAreReachableIncludingATapAtTheBeginning() {
        val scrub = TimelineScrub()
        assertEquals(0f, timelineFraction(-12f, 200f, 16f, false))
        assertEquals(1f, timelineFraction(-12f, 200f, 16f, true))
        assertEquals(1f, timelineFraction(235f, 200f, 16f, false))
        assertEquals(0f, timelineFraction(235f, 200f, 16f, true))
        assertNull(timelineFraction(Float.NaN, 200f, 16f, false))
        assertNull(timelineFraction(12f, 32f, 16f, false))
        scrub.move(0f, 120_000)
        assertEquals(0L, scrub.finish())
    }
}
