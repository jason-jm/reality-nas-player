package com.therealityteam.videoplayer

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.VideoComponent
import com.pico.spatial.core.ecs.VideoPlayerComponent
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.ui.platform.resize.SpatialContainerUtils
import com.therealityteam.videoplayer.di.AURA_SESSION_SCOPE_ID
import com.therealityteam.videoplayer.platform.LaunchActivity
import com.therealityteam.videoplayer.ui.player.PlaybackViewModel
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext
import java.io.File
import java.util.concurrent.FutureTask
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

@RunWith(AndroidJUnit4::class)
class SharedWindowResizeTest {
    private val instrument = InstrumentationRegistry.getInstrumentation()

    private fun <T> onMain(block: () -> T): T {
        val task = FutureTask(block)
        instrument.runOnMainSync(task)
        return task.get()
    }

    private fun waitFor(description: String, condition: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + 25_000
        while (SystemClock.elapsedRealtime() < deadline) {
            if (onMain(condition)) return
            SystemClock.sleep(100)
        }
        throw AssertionError(description)
    }

    @Test
    fun movieFollowsTheSystemWindowWhenEnlargedAndShrunk() {
        val context = instrument.targetContext
        val movie = File(context.cacheDir, "shared-window-resize.mp4")
        instrument.context.assets.open("timeline-120s.mp4").use { input ->
            movie.outputStream().use { input.copyTo(it) }
        }
        val uri = Uri.fromFile(movie)
        context.startActivity(Intent(context, LaunchActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            setDataAndType(uri, "video/mp4")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        })
        val vm = onMain { GlobalContext.get().getScope(AURA_SESSION_SCOPE_ID).get<PlaybackViewModel>() }
        val monitor = ActivityLifecycleMonitorRegistry.getInstance()
        fun host(): Activity? = monitor.getActivitiesInStage(Stage.RESUMED).firstOrNull {
            it !is LaunchActivity && it.packageName == context.packageName
        }
        waitFor("First film frame in the Shared Space player") {
            host() != null && vm.manager.hasFirstFrame.value && vm.manager.videoAspect.value > 0f
        }
        val activity = onMain { checkNotNull(host()) }
        // Retain the displayed entity before resizing; subsequent samples only read native bounds.
        val film: Entity = onMain { vm.ensurePanel() }
        fun filmBounds(): Vector3 {
            val mesh = film.components[VideoComponent::class.java]?.getMesh()
                ?: checkNotNull(film.components[VideoPlayerComponent::class.java]).getMesh()
            val size = mesh.getBoundingBox().size
            val scale = film.components[TransformComponent::class.java]?.scaleVector ?: Vector3(1f, 1f, 1f)
            return Vector3(size.x * scale.x, size.y * scale.y, size.z * scale.z)
        }
        waitFor("Nonempty video mesh") { filmBounds().x > 0f && filmBounds().y > 0f }
        val view = activity.window.decorView
        val density = activity.resources.displayMetrics.density
        val aspect = vm.manager.videoAspect.value
        val original = onMain { view.width to view.height }
        val startPosition = onMain { vm.manager.positionNow() }
        fun fittedWidth(width: Int, height: Int) = min(width.toFloat(), height * aspect)
        val metersPerPixel = onMain { filmBounds().x / fittedWidth(original.first, original.second) }
        try {
            for ((widthDp, heightDp) in listOf(2700 to 1800, 1080 to 960, 1600 to 640)) {
                val targetW = (widthDp * density).roundToInt()
                val targetH = (heightDp * density).roundToInt()
                assertTrue(onMain { SpatialContainerUtils.resizeCurrentWindowContainer(activity, targetW, targetH) })
                waitFor("System window requested at ${widthDp}x${heightDp} dp") {
                    abs(view.width - targetW) <= 4 && abs(view.height - targetH) <= 4
                }
                fun filmFits(): Boolean {
                    val bounds = filmBounds()
                    val expected = fittedWidth(view.width, view.height) * metersPerPixel
                    return abs(bounds.x - expected) < expected * 0.015f &&
                        abs(bounds.x / bounds.y - aspect) < 0.025f
                }
                waitFor("Displayed film fits the resized viewport at ${widthDp}x${heightDp} dp", ::filmFits)
                waitFor("Settled mesh still fits after the drag ends") {
                    val scale = film.components[TransformComponent::class.java]?.scaleVector
                    filmFits() && scale != null && abs(scale.x - 1f) < 0.001f && abs(scale.y - 1f) < 0.001f
                }
                onMain { Log.i("SharedWindowResizeTest", "window=${view.width}x${view.height}px film=${filmBounds()}") }
            }
            waitFor("Playback continues on the resized screen") { vm.manager.positionNow() > startPosition + 500 }
        } finally {
            onMain { SpatialContainerUtils.resizeCurrentWindowContainer(activity, original.first, original.second) }
        }
    }
}
