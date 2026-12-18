package com.therealityteam.videoplayer

import android.content.Intent
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.pico.spatial.core.ecs.VideoComponent
import com.therealityteam.videoplayer.data.model.ProjectionMode
import com.therealityteam.videoplayer.data.model.StereoMode
import com.therealityteam.videoplayer.di.AURA_SESSION_SCOPE_ID
import com.therealityteam.videoplayer.platform.LaunchActivity
import com.therealityteam.videoplayer.ui.player.PlaybackViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext
import java.io.File
import java.util.concurrent.FutureTask

@RunWith(AndroidJUnit4::class)
class PanoramaSwitchTest {
    private val instrument = InstrumentationRegistry.getInstrumentation()

    private fun <T> main(block: () -> T): T {
        val task = FutureTask(block)
        instrument.runOnMainSync(task)
        return task.get()
    }

    private fun await(description: String, ready: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + 25_000
        while (SystemClock.elapsedRealtime() < deadline) {
            if (main(ready)) return
            SystemClock.sleep(50)
        }
        throw AssertionError(description)
    }

    @Test
    fun returningToTheVisibleFormatCancelsBothPendingReplacements() {
        val context = instrument.targetContext
        val movie = File(context.cacheDir, "format-switch_VR_360.mp4")
        instrument.context.assets.open("timeline-120s.mp4").use { input ->
            movie.outputStream().use { input.copyTo(it) }
        }
        context.startActivity(Intent(context, LaunchActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            putExtra("aura.play_uri", movie.absolutePath)
            putExtra("aura.seek_ms", "25000")
        })
        val vm = main { GlobalContext.get().getScope(AURA_SESSION_SCOPE_ID).get<PlaybackViewModel>() }
        await("Start a 360 video well past its first frame") {
            vm.immersive.value && vm.manager.hasFirstFrame.value && vm.manager.positionNow() > 25_000
        }
        val sphere = main { vm.ensureSphere() }
        fun component() = sphere.components[VideoComponent::class.java]
        await("The sphere is visible") { sphere.enabled && component() != null }
        val original = main { checkNotNull(component()).getMesh() }
        for ((stereo, projection) in listOf(
            StereoMode.SBS to ProjectionMode.EQ360,
            StereoMode.MONO to ProjectionMode.EQ180,
        )) {
            // Both choices in one UI turn: the pending mesh cannot have been installed yet.
            val start = main {
                val position = vm.manager.positionNow()
                vm.setVideoMode(stereo, projection)
                vm.setVideoMode(StereoMode.MONO, ProjectionMode.EQ360)
                position
            }
            // Observe the actual SDK entity after async completion, not just the selected buttons.
            val until = SystemClock.elapsedRealtime() + 1_500
            while (SystemClock.elapsedRealtime() < until) {
                SystemClock.sleep(60)
                main {
                    assertTrue("Sphere hidden during a switch", sphere.enabled)
                    assertEquals("Stale $projection/$stereo mesh replaced the active one", original, component()?.getMesh())
                    assertTrue("Playback moved backwards", vm.manager.positionNow() >= start)
                }
            }
            assertTrue("Playback stalled", main { vm.manager.positionNow() } > start + 500)
        }
    }
}
