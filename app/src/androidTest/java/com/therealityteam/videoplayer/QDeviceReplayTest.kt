package com.therealityteam.videoplayer

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.therealityteam.videoplayer.data.model.MediaItem
import com.therealityteam.videoplayer.data.model.MediaKind
import com.therealityteam.videoplayer.data.repository.MediaRepository
import com.therealityteam.videoplayer.data.scrape.ScrapeEngine
import com.therealityteam.videoplayer.data.scrape.TmdbConfig
import com.therealityteam.videoplayer.util.TransientHttpException
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeNoException
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext

@RunWith(AndroidJUnit4::class)
class QDeviceReplayTest {
    @Test
    fun replayWithLiveProvider() {
        try {
            replayEpisode(offline = false)
        } catch (outage: TransientHttpException) {
            assumeNoException("Live metadata provider temporarily unavailable", outage)
        }
    }

    @Test
    fun replayAndPersistWithoutAProvider() = replayEpisode(offline = true)

    private fun replayEpisode(offline: Boolean): Unit = runBlocking {
        val koin = GlobalContext.get()
        val repo = koin.get<MediaRepository>()
        val engine = koin.get<ScrapeEngine>()
        val filename = "Gundam_0083_13.mkv"
        val item = MediaItem(
            id = UUID.randomUUID().toString(),
            sourceId = "test-replay",
            path = "/Movies/Gundam 0083/$filename",
            fileName = filename,
            title = filename.substringBeforeLast('.'),
            kind = MediaKind.EPISODE,
        )
        val originalOffline = TmdbConfig.offline
        try {
            TmdbConfig.offline = offline
            repo.upsert(item)
            engine.forget(listOf(item))
            val scraped = engine.scrape(requireNotNull(repo.get(item.id)))
            assertEquals(item.id, scraped.id)
            assertEquals(filename, scraped.fileName)
            assertTrue(scraped.title.isNotBlank())
            repo.upsert(scraped)
            assertEquals(scraped.title, requireNotNull(repo.get(item.id)).title)
        } finally {
            TmdbConfig.offline = originalOffline
            repo.remove(item.id)
        }
    }
}
