package com.therealityteam.videoplayer

import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.therealityteam.videoplayer.data.model.MediaItem
import com.therealityteam.videoplayer.data.model.MediaKind
import com.therealityteam.videoplayer.data.model.ScrapeStatus
import com.therealityteam.videoplayer.ui.library.LibraryGrouping
import com.therealityteam.videoplayer.data.model.MediaSourceConfig
import com.therealityteam.videoplayer.data.model.SourceType
import com.therealityteam.videoplayer.data.playback.LocalStreamServer
import com.therealityteam.videoplayer.data.repository.JsonMediaRepository
import com.therealityteam.videoplayer.data.repository.JsonSourceRepository
import com.therealityteam.videoplayer.data.scrape.ArtworkCache
import com.therealityteam.videoplayer.data.source.JellyfinCatalog
import com.therealityteam.videoplayer.data.source.JellyfinClient
import com.therealityteam.videoplayer.data.source.JellyfinSource
import com.therealityteam.videoplayer.data.source.ServerArtwork
import com.therealityteam.videoplayer.data.source.SmbSource
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** A restricted Emby user and two live SMB shares. Expected IDs and byte hashes come from independent clients. */
@RunWith(AndroidJUnit4::class)
class NasInteropInstrumentedTest {
    private val cacheDir = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir
    @get:Rule val temp = TemporaryFolder(cacheDir)

    private fun oracle(): JSONObject {
        val filename = InstrumentationRegistry.getArguments().getString("nasOracle")
        assumeTrue("Supply a private fixture manifest in the target app cache", filename != null)
        return JSONObject(File(cacheDir, requireNotNull(filename)).readText())
    }

    private fun JSONObject.ids(key: String): List<String> = getJSONArray(key).let { arr ->
        (0 until arr.length()).map { arr.getString(it) }
    }

    private fun bytes(url: String, range: String? = null, headers: Map<String,String> = emptyMap()): ByteArray {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 4000
        c.readTimeout = 8000
        headers.forEach(c::setRequestProperty)
        if (range != null) c.setRequestProperty("Range", "bytes=$range")
        return try {
            assertEquals("HTTP media response", if (range == null) 200 else 206, c.responseCode)
            c.inputStream.use { it.readBytes() }
        } finally { c.disconnect() }
    }

    private fun hash(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    @Test fun officialEmbyRestrictedUserMatchesNativeViewsPagesSeasonsAndMediaBytes() = runBlocking {
        val o = oracle()
        val cfg = MediaSourceConfig("interop", SourceType.EMBY, "QA", o.getString("base"),
            o.getString("viewer"), o.getString("password"))
        val db = JsonMediaRepository(temp.root)
        val sources = JsonSourceRepository(temp.root).apply { upsert(cfg) }
        val client = JellyfinClient()
        val catalog = JellyfinCatalog(client, sources, db)
        val session = catalog.open(cfg)
        val seen = mutableSetOf<String>()
        val root = catalog.browseDirect(session, null, null, "", 0, seen)
        assertEquals(o.ids("viewIds"), root.items.map { it.id })
        assertNull(root.next)
        val concert = root.items.single { it.id == o.getString("concert") }
        val first = catalog.browseDirect(session, concert, null, "", 0, seen)
        assertEquals(40, first.items.size)
        seen += first.items.map { it.id }
        val more = catalog.browseDirect(session, concert, null, "", requireNotNull(first.next), seen)
        assertEquals(o.ids("films"), (first.items + more.items).map { it.id })
        assertNull(more.next)
        val search = catalog.browseDirect(session, concert, null, "Festival 44", 0, emptySet())
        assertTrue(search.items.any { it.name == "Festival 44" })
        assertTrue(catalog.browseDirect(session, null, null, "Private Exclusive", 0, emptySet()).items.isEmpty())
        val tv = root.items.single { it.id == o.getString("series") }
        val show = catalog.browseDirect(session, tv, null, "", 0, emptySet()).items.single()
        assertEquals(o.getString("show"), show.id)
        val seasons = catalog.browseDirect(session, show, show.id, "", 0, emptySet()).items
        assertEquals(o.ids("seasons"), seasons.map { it.id })
        val episodes = catalog.browseDirect(session, seasons.last(), show.id, "", 0, emptySet()).items
        assertEquals(o.ids("episodes"), episodes.map { it.id })
        assertTrue(db.all().isEmpty())
        val art = ArtworkCache(temp.root) { _, _, _ -> null }
        val folder = first.items.first()
        assertTrue(folder.isFolder)
        val movie = catalog.browseDirect(session, folder, null, "", 0, emptySet()).items.single()
        assertEquals(o.ids("indexMovies").first(), movie.id)
        val ref = requireNotNull(ServerArtwork.reference(cfg.id, movie.id, "primary", movie.primaryImageTag))
        val cover = requireNotNull(ServerArtwork.resolve(ref, art, sources::get))
        assertNotNull(BitmapFactory.decodeFile(cover))
        assertEquals(cover, ServerArtwork.resolve(ref, art, sources::get))
        val entry = catalog.openVideo(cfg, session, episodes.last(), show)
        val headers = JellyfinClient.authHeaders(session.token)
        assertEquals(o.getString("movieHash"), hash(bytes(entry.path, headers = headers)))
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(entry.path, headers)
            val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong()
            assertTrue(duration in 95_000..97_000)
            for (second in listOf(73L, 12L)) {
                val frame = retriever.getFrameAtTime(second * 1_000_000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                assertNotNull("The device must decode the requested video", frame)
                frame!!.recycle()
            }
        } finally { retriever.release() }
        db.setFavorite(entry.id, true)
        db.updateProgress(entry.id, 42_500, 96_000)
        db.flush()
        sources.setIncludeInLibrary(cfg.id, true)
        val indexed = JellyfinSource(client).listMatched(requireNotNull(sources.get(cfg.id)))
        assertEquals(o.ids("indexMovies").toSet(), indexed.items.map { JellyfinClient.itemIdOf(it.path) }.toSet())
        db.updateServerItems(cfg.id, indexed.items, complete = true, keepEpisodes = true, keepPersonal = true)
        db.flush()
        sources.setIncludeInLibrary(cfg.id, false)
        val reopened = JsonMediaRepository(temp.root)
        withTimeout(5_000) { reopened.loaded.first { it } }
        val restored = requireNotNull(reopened.get(entry.id))
        assertTrue(restored.favorite)
        assertEquals(42_500L, restored.progress.positionMs)
        assertTrue(requireNotNull(JsonSourceRepository(temp.root).get(cfg.id)).directEmby)
    }

    @Test fun jellyfinIndexSearchSeasonsAndPlaybackMatchTheNativeServer() = runBlocking {
        val manifest = oracle()
        val o = manifest.getJSONObject("jelly")
        val cfg = MediaSourceConfig("live-jelly", SourceType.JELLYFIN, "QA", o.getString("base"),
            o.getString("user"), o.getString("password"))
        val client = JellyfinClient()
        val db = JsonMediaRepository(temp.root)
        val sources = JsonSourceRepository(temp.root).apply { upsert(cfg) }
        val catalog = JellyfinCatalog(client, sources, db)
        val session = catalog.open(cfg)
        val index = JellyfinSource(client).listMatched(cfg, sources)
        assertEquals(o.ids("movies"), index.items.map { JellyfinClient.itemIdOf(it.path) })
        val show = catalog.browse(session, JellyfinClient.ItemType.SERIES, o.getString("title"), null,
            null, 0, emptySet()).items.single()
        assertEquals(o.getString("series"), show.id)
        val seasons = catalog.browse(session, JellyfinClient.ItemType.SERIES, "", show.id, null, 0, emptySet())
        assertEquals(o.ids("seasons"), seasons.items.map { it.id })
        val episodes = catalog.browse(session, JellyfinClient.ItemType.EPISODE, "", show.id,
            seasons.items.last().id, 0, emptySet())
        assertEquals(o.ids("episodes"), episodes.items.map { it.id })
        val entry = catalog.openVideo(cfg, session, episodes.items.last(), show)
        assertEquals(manifest.getString("movieHash"), hash(bytes(entry.path, headers = JellyfinClient.authHeaders(session.token))))
        assertEquals(listOf(entry.id), db.all().map { it.id })
    }

    @Test fun largeWallKeepsFilmsFromTwoServersWithOverlappingIdsDistinctOnDevice() {
        val movies = (0 until 15_753).map { index ->
            val source = if (index % 2 == 0) "first" else "second"
            val key = index / 2
            val path = "https://$source.invalid/emby/Videos/$key/stream?static=true"
            MediaItem(id = MediaItem.idFor(source, path), sourceId = source, path = path,
                fileName = "Live $key.mkv", title = "Live $key", kind = MediaKind.MOVIE,
                collectionKey = "emby:$key", scrapeStatus = ScrapeStatus.MATCHED)
        }.shuffled(kotlin.random.Random(631))
        val start = android.os.SystemClock.elapsedRealtime()
        val cards = LibraryGrouping.group(movies)
        val elapsed = android.os.SystemClock.elapsedRealtime() - start
        assertEquals(movies.size, cards.size)
        assertEquals(movies.map { it.id }.toSet(), cards.map { it.items.single().id }.toSet())
        assertEquals(cards.size, cards.map { it.key }.distinct().size)
        android.util.Log.i("NasInterop", "Grouped ${movies.size} remote movies into ${cards.size} cards in ${elapsed}ms")
    }

    @Test fun signedAndGuestSharesSupplyTheSameBytesAsTheReferenceSmbClient() = runBlocking {
        val o = oracle()
        val smb = SmbSource()
        val server = LocalStreamServer()
        suspend fun readShare(host: String, user: String?, pass: String?, filename: String, expected: String) {
            assertTrue("Share listing", smb.listShares(host,user,pass).any { it.name == "StageMedia" })
            assertTrue(smb.browse(host,"StageMedia","",user,pass).any { it.name == filename })
            val uri = "smb://$host/StageMedia/$filename"
            val local = requireNotNull(server.register(uri,user,pass))
            try {
                val full = bytes(local)
                assertEquals(expected, hash(full))
                for (start in listOf(full.size - 11, 0, full.size / 2)) {
                    assertArrayEquals(full.copyOfRange(start,start + 10), bytes(local, "$start-${start + 9}"))
                }
            } finally { server.unregister(uri) }
        }
        val locked = o.getString("smb")
        assertTrue(runCatching { smb.browse(locked, "StageMedia", "", o.getString("smbUser"), "invalid-fixture-password") }.isFailure)
        assertTrue(runCatching { smb.browse(locked, "StageMedia", "", null, null) }.isFailure)
        readShare(locked, o.getString("smbUser"),o.getString("smbPassword"), "校验片段 [01].mp4",o.getString("signedHash"))
        readShare(o.getString("guest"),null,null,"Guest reference.mp4",o.getString("guestHash"))
    }
}
