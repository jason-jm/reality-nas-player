package com.therealityteam.videoplayer.data.source

import com.therealityteam.videoplayer.data.model.MediaItem
import com.therealityteam.videoplayer.data.model.MediaSourceConfig
import com.therealityteam.videoplayer.data.repository.MediaRepository
import com.therealityteam.videoplayer.data.repository.SourceRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Browse a single configured server without adding its entire episode catalogue to the library. */
class JellyfinCatalog(
    private val client: JellyfinClient,
    private val sources: SourceRepository,
    private val media: MediaRepository,
) {
    suspend fun open(source: MediaSourceConfig): JellyfinClient.Session = client.open(source, sources)

    data class Results(val items: List<JellyfinClient.Item>, val next: Int?)

    suspend fun browse(session: JellyfinClient.Session, type: JellyfinClient.ItemType, term: String,
        showId: String?, seasonId: String?, start: Int, seen: Set<String>): Results {
        val expected = when {
            seasonId != null -> JellyfinClient.ItemType.EPISODE
            showId != null -> JellyfinClient.ItemType.SEASON
            else -> type
        }
        val page = when {
            showId != null && seasonId != null -> client.episodes(session, showId, seasonId, start)
            showId != null -> client.seasonsPage(session, showId, start)
            else -> client.titles(session, type, start, term = term)
        }
        val next = page.next(start)
        val unique = page.items.filter { it.type == expected && it.id !in seen }.distinctBy { it.id }
        if (page.rawCount > 0 && unique.isEmpty() && next != null)
            throw SourceException(SourceFault.SERVER, "The media server repeated a page")
        return Results(unique, next)
    }

    /** A direct mount has no implicit recursive listing. Only an explicit search crosses levels. */
    suspend fun browseDirect(session: JellyfinClient.Session, parent: JellyfinClient.Item?, seriesId: String?,
        term: String, start: Int, seen: Set<String>): Results {
        if (parent == null && term.isBlank()) {
            require(start == 0)
            return Results(client.views(session).distinctBy { it.id }, null)
        }
        val page = when {
            term.isNotBlank() -> client.children(session, parent?.id, start, term)
            parent?.type == JellyfinClient.ItemType.SERIES -> client.seasonsPage(session, parent.id, start)
            parent?.type == JellyfinClient.ItemType.SEASON && (parent.seriesId ?: seriesId) != null ->
                client.episodes(session, requireNotNull(parent.seriesId ?: seriesId), parent.id, start)
            else -> client.children(session, requireNotNull(parent).id, start, "")
        }
        val next = page.next(start)
        val unique = page.items.filterNot { it.id in seen }.distinctBy { it.id }
        if (unique.isEmpty() && page.items.isNotEmpty() && next != null)
            throw SourceException(SourceFault.SERVER, "The media server repeated a page")
        return Results(unique, next)
    }

    /** Save only a title the viewer opens. Its local id and resume position match an ordinary scan. */
    suspend fun openVideo(source: MediaSourceConfig, session: JellyfinClient.Session, video: JellyfinClient.Item,
        series: JellyfinClient.Item? = null): MediaItem =
        withContext(Dispatchers.IO) {
            require(video.isVideo && !video.isFolder)
            val current = sources.get(source.id)
            if (current == null || !current.enabled || current.type != source.type || current.uri != source.uri ||
                current.username != source.username || current.password != source.password) throw SourceException(SourceFault.AUTH)
            val identified = if (series == null || video.type != JellyfinClient.ItemType.EPISODE) video else video.copy(
                seriesId = video.seriesId ?: series.id, seriesName = video.seriesName ?: series.name,
                seriesPrimaryImageTag = video.seriesPrimaryImageTag ?: series.primaryImageTag,
            )
            val item = JellyfinSource.toMediaItem(source, session, identified, System.currentTimeMillis(), 0).first
            media.updateServerItems(source.id, listOf(item), complete = false, keepEpisodes = true)
            media.get(item.id) ?: item
        }
}
