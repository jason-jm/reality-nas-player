package com.therealityteam.videoplayer

import androidx.test.platform.app.InstrumentationRegistry
import com.therealityteam.videoplayer.data.model.MediaSourceConfig
import com.therealityteam.videoplayer.data.model.SourceType
import com.therealityteam.videoplayer.data.repository.JsonSettingsRepository
import com.therealityteam.videoplayer.data.repository.SourceRepository
import com.therealityteam.videoplayer.data.source.JellyfinCatalog
import com.therealityteam.videoplayer.data.source.JellyfinClient
import com.therealityteam.videoplayer.data.source.JellyfinPlayback
import com.therealityteam.videoplayer.data.playback.LocalStreamServer
import com.therealityteam.videoplayer.data.source.RemoteSource
import com.therealityteam.videoplayer.data.source.SmbSource
import com.therealityteam.videoplayer.data.source.WebDavSource
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.koin.core.context.GlobalContext

/** Uses only the explicitly supplied loopback fixtures and a side-by-side test install. */
class ViewingFeaturesInstrumentedTest {
    private val args get() = InstrumentationRegistry.getArguments()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private fun fixture(key: String): String {
        val value = args.getString(key)
        assumeTrue("Supply the isolated " + key + " fixture", !value.isNullOrBlank())
        return requireNotNull(value)
    }
    private fun seed(source: MediaSourceConfig) {
        if (args.getString("prepareUi") == "true" && context.packageName.endsWith(".sixqa"))
            GlobalContext.get().get<SourceRepository>().upsert(source)
    }

    @Test fun mixedFileSharesIndexOnlyTheFilmAndServeTheOriginalVideoBytes() = runBlocking {
        val expected = fixture("videoSha256")
        for (type in listOf(SourceType.SMB, SourceType.WEBDAV, SourceType.FTP, SourceType.SFTP, SourceType.NFS)) {
            val key = type.name.lowercase()
            val base = fixture(key)
            val user = when (type) {
                SourceType.SMB -> "guest"
                SourceType.FTP, SourceType.SFTP -> fixture("fixtureUser")
                else -> null
            }
            val password = if (type == SourceType.FTP || type == SourceType.SFTP) fixture("fixturePass") else null
            val cfg = MediaSourceConfig("mixed-" + key, type, key, base, username = user, password = password)
            val provider = when (type) {
                SourceType.SMB -> SmbSource()
                SourceType.WEBDAV -> WebDavSource()
                else -> RemoteSource(type)
            }
            val film = provider.list(cfg).single()
            assertEquals(key, "演出 + Test.mkv", film.fileName)
            val streams = GlobalContext.get().get<LocalStreamServer>()
            val url = if (type == SourceType.WEBDAV) film.path else
                requireNotNull(streams.register(film.path, user, password, cfg.id))
            try {
                val connection = URL(url).openConnection() as HttpURLConnection
                try {
                    connection.connectTimeout = 8000
                    connection.readTimeout = 10000
                    assertEquals(key, 200, connection.responseCode)
                    val hash = MessageDigest.getInstance("SHA-256")
                    connection.inputStream.use { input ->
                        val buffer = ByteArray(65536)
                        while (true) {
                            val length = input.read(buffer)
                            if (length < 0) break
                            hash.update(buffer, 0, length)
                        }
                    }
                    assertEquals(key, expected, hash.digest().joinToString("") { "%02x".format(it) })
                } finally { connection.disconnect() }
            } finally { if (type != SourceType.WEBDAV) streams.unregister(cfg.id) }
        }
    }

    @Test fun stockServerKeepsTheLibraryNamesAndTheMovieAndEpisodeResumeSeparate() = runBlocking {
        val cfg = MediaSourceConfig("qa-jellyfin", SourceType.JELLYFIN, "Cinema Library", fixture("jellyfin"),
            username = fixture("fixtureUser"), password = fixture("fixturePass"))
        val client = JellyfinClient()
        val session = client.authenticate(cfg.uri, cfg.username!!, cfg.password!!)
        val connected = cfg.copy(token = session.token, serverUserId = session.userId)
        val catalog = GlobalContext.get().get<JellyfinCatalog>()
        val views = catalog.browseDirect(session, null, null, "", 0, emptySet()).items.associateBy { it.name }
        assertEquals(setOf("Animation films", "Animation series"), views.keys)
        val filmLibrary = views.getValue("Animation films")
        val tvLibrary = views.getValue("Animation series")
        val film = catalog.browseDirect(session, filmLibrary, null, "", 0, emptySet()).items.single()
        val show = catalog.browseDirect(session, tvLibrary, null, "", 0, emptySet()).items.single()
        assertEquals(JellyfinClient.ItemType.MOVIE, film.type)
        assertEquals(JellyfinClient.ItemType.SERIES, show.type)
        val season = catalog.browseDirect(session, show, show.id, "", 0, emptySet()).items.single()
        val episode = catalog.browseDirect(session, season, show.id, "", 0, emptySet()).items.single()
        assertEquals(JellyfinClient.ItemType.EPISODE, episode.type)
        fun playback(id: String) = JellyfinPlayback.forItem(connected, JellyfinClient.streamUrl(session, id))!!
        for ((index, item) in listOf(film, episode).withIndex()) {
            val play = playback(item.id)
            val ms = 420000L + index * 210000
            play.report(JellyfinPlayback.Event.START, 0, false)
            play.report(JellyfinPlayback.Event.PROGRESS, ms + 9000, false)
            play.report(JellyfinPlayback.Event.STOP, ms, true)
            assertEquals(ms, playback(item.id).resume()?.positionMs)
        }
        assertEquals(420000L, playback(film.id).resume()?.positionMs)
        seed(connected)
    }

    @Test fun delayedGazeAndMenuDisposalCannotWakeTheDismissedControls() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val vm = GlobalContext.get().getScope(com.therealityteam.videoplayer.di.AURA_SESSION_SCOPE_ID)
                .get<com.therealityteam.videoplayer.ui.player.PlaybackViewModel>()
            vm.showControls()
            vm.holdControls(true)
            vm.setControlsHovered(true)
            assertTrue(vm.controlsHovered.value)
            vm.dismissControls()
            vm.touchControls()
            vm.setControlsHovered(true)
            vm.holdControls(false)
            assertTrue(vm.controlsHidden.value)
            assertFalse(vm.controlsHovered.value)
            assertEquals(0, vm.controlsHold.value)
            vm.showControls()
            assertFalse(vm.controlsHidden.value)
        }
    }

    @Test fun hoverFollowsTheLatestSurfaceAndATapWakesAnIdleBar() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val vm = GlobalContext.get().getScope(com.therealityteam.videoplayer.di.AURA_SESSION_SCOPE_ID)
                .get<com.therealityteam.videoplayer.ui.player.PlaybackViewModel>()
            val bar = Any()
            val panel = Any()
            vm.showControls()
            vm.setControlsHovered(true, bar)
            vm.setControlsHovered(true, panel)
            vm.setControlsHovered(false, bar)
            assertTrue(vm.controlsHovered.value)
            vm.setControlsHovered(true, bar)
            vm.setControlsHovered(false, panel)
            assertTrue(vm.controlsHovered.value)
            vm.setControlsHovered(false, bar)
            assertFalse(vm.controlsHovered.value)

            vm.setBarShown(false)
            assertTrue(vm.controlsAwaitingTap)
            vm.onPlaybackSurfaceTap()
            assertFalse(vm.controlsAwaitingTap)
            vm.onPlaybackSurfaceTap()
            assertTrue(vm.controlsHidden.value)
            vm.setControlsHovered(true, panel)
            assertFalse(vm.controlsHovered.value)
            vm.showControls()
        }
    }

    @Test fun pictureTapTogglesOncePerPressEvenWhenTwoSurfacesReceiveIt() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val vm = GlobalContext.get().getScope(com.therealityteam.videoplayer.di.AURA_SESSION_SCOPE_ID)
                .get<com.therealityteam.videoplayer.ui.player.PlaybackViewModel>()
            vm.showControls()
            vm.setBarShown(false)
            val session = vm.controlsSession.value
            val down = android.os.SystemClock.uptimeMillis()
            repeat(2) {
                vm.onPlaybackSurfaceTap(down)
                assertFalse(vm.controlsAwaitingTap)
                assertEquals(session + 1, vm.controlsSession.value)
            }
            repeat(2) {
                vm.onPlaybackSurfaceTap(down + 1)
                assertTrue(vm.controlsHidden.value)
                assertEquals(session + 1, vm.controlsSession.value)
            }
            vm.onPlaybackSurfaceTap(down + 2)
            assertFalse(vm.controlsAwaitingTap)
            assertEquals(session + 2, vm.controlsSession.value)
        }
    }

    @Test fun quickControlPressAfterTimeoutKeepsTheMenuSession() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val vm = GlobalContext.get().getScope(com.therealityteam.videoplayer.di.AURA_SESSION_SCOPE_ID)
                .get<com.therealityteam.videoplayer.ui.player.PlaybackViewModel>()
            vm.showControls()
            val session = vm.controlsSession.value
            val press = vm.controlsPress.value
            vm.setBarShown(false)
            vm.setControlsHovered(true)
            vm.touchControls()
            assertEquals(press, vm.controlsPress.value)
            // A whole tap fits in one frame. A nested hold (e.g. a slider) shares the press.
            vm.holdControls(true)
            vm.holdControls(true)
            vm.holdControls(false)
            vm.holdControls(false)
            assertEquals(0, vm.controlsHold.value)
            assertEquals(press + 1, vm.controlsPress.value)
            assertEquals(session, vm.controlsSession.value)
            vm.dismissControls()
            vm.holdControls(true)
            vm.holdControls(false)
            assertTrue(vm.controlsHidden.value)
            assertEquals(press + 1, vm.controlsPress.value)
            vm.showControls()
        }
    }

    @Test fun pictureTapDismissesPrivatelyHeldControlsAfterTheAppTimerExpires() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val vm = GlobalContext.get().getScope(com.therealityteam.videoplayer.di.AURA_SESSION_SCOPE_ID)
                .get<com.therealityteam.videoplayer.ui.player.PlaybackViewModel>()
            vm.showControls()
            val session = vm.controlsSession.value
            val down = 1_000L // Keep synthetic press IDs distinct across tests sharing the playback session.
            vm.setBarShown(false)
            assertTrue(vm.controlsAwaitingTap)
            // The visible controls' picture target is still present during the exit delay.
            vm.onPlaybackSurfaceTap(down, dismissOnly = true)
            vm.onPlaybackSurfaceTap(down)
            assertTrue(vm.controlsHidden.value)
            assertEquals(session, vm.controlsSession.value)

            vm.onPlaybackSurfaceTap(down + 1)
            assertFalse(vm.controlsAwaitingTap)
            assertEquals(session + 1, vm.controlsSession.value)
            // After actual expiry only the normal picture target is left.
            vm.setBarShown(false)
            vm.onPlaybackSurfaceTap(down + 2)
            assertFalse(vm.controlsAwaitingTap)
            assertEquals(session + 2, vm.controlsSession.value)
        }
    }

    @Test fun expiredControlsIgnoreLateHoverUntilANewPictureTap() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val vm = GlobalContext.get().getScope(com.therealityteam.videoplayer.di.AURA_SESSION_SCOPE_ID)
                .get<com.therealityteam.videoplayer.ui.player.PlaybackViewModel>()
            vm.showControls()
            repeat(2) {
                val session = vm.controlsSession.value
                val bar = Any()
                val menu = Any()
                vm.setBarShown(false)
                vm.setControlsHovered(true, menu)
                vm.setControlsHovered(true, bar)
                vm.setControlsHovered(false, menu)
                vm.touchControls()
                assertFalse(vm.controlsHovered.value)
                assertTrue(vm.controlsAwaitingTap)
                assertEquals(session, vm.controlsSession.value)
                vm.onPlaybackSurfaceTap()
                assertFalse(vm.controlsAwaitingTap)
                assertEquals(session + 1, vm.controlsSession.value)
                vm.setControlsHovered(true, bar)
                vm.setControlsHovered(false, menu)
                assertTrue(vm.controlsHovered.value)
                vm.setControlsHovered(false, bar)
            }
        }
    }

    @Test fun coldSettingsReadPreservesDefaultRoomAndPerRoomDistance() {
        assumeTrue(context.packageName.endsWith(".sixqa"))
        val storage = JsonSettingsRepository(context)
        val before = storage.get()
        try {
            storage.update(before.copy(defaultViewingSpace = "private_theater",
                environmentSeats = mapOf("private_theater" to "LEFT"), seatDistances = mapOf("private_theater" to "NEAR", "dark_cinema" to "FAR")))
            val read = JsonSettingsRepository(context).get()
            assertEquals("private_theater", read.defaultViewingSpace)
            assertEquals("LEFT", read.environmentSeats["private_theater"])
            assertEquals("NEAR", read.seatDistances["private_theater"])
            assertEquals("FAR", read.seatDistances["dark_cinema"])
        } finally { storage.update(before) }
    }
}
