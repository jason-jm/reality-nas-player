package com.therealityteam.videoplayer

import android.graphics.ImageFormat
import android.media.ImageReader
import android.os.Handler
import android.os.Looper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.therealityteam.videoplayer.data.playback.ExoPlaybackManager
import com.therealityteam.videoplayer.data.playback.PlaybackState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs

/**
 * The ExoPlayer engine against a real MKV on the device: two audio tracks (jpn/zho), two
 * embedded SRT subtitles (zho/eng). Proves decode, track enumeration, subtitle cue flow and
 * actual video frames delivered to an Android surface. ImageReader owns the surface for the
 * duration of the test, including in an instrumentation process with no spatial scene.
 *
 * The fixture is pushed by the harness first:
 *   ffmpeg-generated engine-test.mkv → run-as cp into files/engine-test.mkv
 */
@RunWith(AndroidJUnit4::class)
class ExoEngineSmokeTest {

    @Test
    fun theEngineDecodesEnumeratesTracksAndStreamsCues() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val ctx = inst.targetContext
        val fixture = File(ctx.filesDir, "engine-test.mkv")
        assumeTrue("fixture missing — push it first (see class doc)", fixture.exists())

        lateinit var engine: ExoPlaybackManager
        val decodedFrames = AtomicInteger()
        val frames = ImageReader.newInstance(1280, 720, ImageFormat.PRIVATE, 3)
        frames.setOnImageAvailableListener({ reader ->
            reader.acquireLatestImage()?.use { decodedFrames.incrementAndGet() }
        }, Handler(Looper.getMainLooper()))
        inst.runOnMainSync { engine = ExoPlaybackManager(ctx) }
        try {
            inst.runOnMainSync {
                engine.setVideoSurface(frames.surface)
                engine.setup("file://${fixture.absolutePath}")
            }

            // Decode pipeline reaches PLAYING.
            waitFor("engine reaches PLAYING") { engine.state.value == PlaybackState.PLAYING }

            // Both audio tracks and both embedded subtitles are enumerated.
            waitFor("2 audio tracks visible") { engine.audioTracks.value.size == 2 }
            waitFor("2 subtitle tracks visible") { engine.subtitleTracks.value.size >= 2 }
            val audio = engine.audioTracks.value
            assertTrue("audio languages jpn+zho, got $audio",
                audio.any { it.language in listOf("ja", "jpn") } &&
                    audio.any { it.language in listOf("zh", "zho") })
            assertEquals("exactly one audio track selected", 1, audio.count { it.selected })

            // Selecting the Chinese subtitle track makes Chinese text flow as cues.
            val zh = engine.subtitleTracks.value.first { it.language?.startsWith("zh") == true }
            inst.runOnMainSync { engine.selectSubtitleTrack(zh.id) }
            waitFor("chinese cue appears") {
                engine.activeCues.value.any { it.text?.contains("中文字幕") == true }
            }

            // Audio switch takes effect (selection flag moves).
            val other = engine.audioTracks.value.first { !it.selected }
            inst.runOnMainSync { engine.selectAudioTrack(other.id) }
            waitFor("audio selection moved") {
                engine.audioTracks.value.firstOrNull { it.id == other.id }?.selected == true
            }

            // Subtitles off drains the cue flow.
            inst.runOnMainSync { engine.selectSubtitleTrack(null) }
            waitFor("cues drained") { engine.activeCues.value.isEmpty() }

            waitFor("first video frame reached the test surface") {
                engine.hasFirstFrame.value && decodedFrames.get() > 0
            }
        } finally {
            inst.runOnMainSync {
                engine.release()
                frames.setOnImageAvailableListener(null, null)
                frames.close()
            }
        }
    }

    @Test
    fun draggingLandsOnADecodedFrameAndPreservesPlaybackIntent() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val ctx = inst.targetContext
        // Two minutes of synthetic H.264/AAC, 12 fps with one keyframe per second.
        val fixture = File.createTempFile("timeline-", ".mp4", ctx.cacheDir)
        inst.context.assets.open("timeline-120s.mp4").use { input ->
            fixture.outputStream().use { output -> input.copyTo(output) }
        }
        val frames = ImageReader.newInstance(96, 64, ImageFormat.PRIVATE, 3)
        frames.setOnImageAvailableListener({ it.acquireLatestImage()?.close() }, Handler(Looper.getMainLooper()))
        val frameMs = AtomicLong(-1)
        lateinit var engine: ExoPlaybackManager
        inst.runOnMainSync {
            engine = ExoPlaybackManager(ctx)
            engine.player.setVideoFrameMetadataListener { pts, _, _, _ -> frameMs.set(pts / 1000) }
            engine.setVideoSurface(frames.surface)
        }
        fun drag(vararg targets: Long) {
            inst.runOnMainSync { engine.beginScrub() }
            for (ms in targets) {
                inst.runOnMainSync { engine.scrubTo(ms) }
                Thread.sleep(85)
            }
            inst.runOnMainSync { engine.endScrub(targets.last()) }
        }
        try {
            inst.runOnMainSync { engine.setup(fixture.toURI().toString()) }
            waitFor("fixture is playing") { engine.state.value == PlaybackState.PLAYING && frameMs.get() >= 0 }
            inst.runOnMainSync { engine.pause() }
            drag(22_000, 44_000, 72_000, 94_650)
            waitFor("paused picture actually reaches 01:34") {
                abs(frameMs.get() - 94_650) < 200 && engine.state.value == PlaybackState.PAUSED
            }
            inst.runOnMainSync { engine.play() }
            waitFor("play resumes from the chosen frame") { frameMs.get() > 95_200 }
            drag(85_000, 55_000, 31_000, 30_250)
            waitFor("the picture plays on from the backward seek") {
                frameMs.get() in 30_900..34_000 && engine.state.value == PlaybackState.PLAYING
            }
        } finally {
            inst.runOnMainSync {
                engine.release()
                frames.setOnImageAvailableListener(null, null)
                frames.close()
            }
            fixture.delete()
        }
    }

    private fun waitFor(what: String, timeoutMs: Long = 20_000, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < end) {
            if (cond()) return
            Thread.sleep(100)
        }
        throw AssertionError("timed out waiting for: $what")
    }
}
