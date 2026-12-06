package com.therealityteam.videoplayer

import com.therealityteam.videoplayer.data.model.MediaItem
import com.therealityteam.videoplayer.data.model.MediaKind
import com.therealityteam.videoplayer.data.model.ScrapeStatus
import com.therealityteam.videoplayer.ui.library.LibraryGrouping
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

class ServerStreamGroupingTest {
    private fun item(source: String, path: String, key: String? = null, episode: Int? = null): MediaItem {
        val name = if (episode == null) "Feature" else "Show S01E$episode"
        return MediaItem(
            id = MediaItem.idFor(source, path), sourceId = source, path = path, fileName = "$name.mkv",
            title = name, collectionKey = key, scrapeStatus = ScrapeStatus.MATCHED,
            kind = if (episode == null) MediaKind.MOVIE else MediaKind.EPISODE,
            showTitle = if (episode == null) null else "Show", season = episode?.let { 1 }, episode = episode,
        )
    }

    @Test
    fun conflictingSeriesIdsStayOnTheirServerAndKeepEpisodeOrder() {
        val a1 = item("nas-a", "https://a/emby/Videos/31/stream?static=true", "emby:42", 1)
        val a2 = item("nas-a", "https://a/emby/Videos/32/stream?static=true", "emby:42", 2)
        val b1 = item("nas-b", "https://b/emby/Videos/31/stream?static=true", "emby:42", 1)
        assertEquals("emby:42", LibraryGrouping.group(listOf(a2, a1)).single().key)

        val cards = LibraryGrouping.group(listOf(a2, b1, a1))
        assertEquals(2, cards.size)
        assertEquals(2, cards.map { it.key }.distinct().size)
        assertEquals(listOf(a1.id, a2.id), cards.single { it.items.first().sourceId == "nas-a" }.items.map { it.id })
        assertEquals(listOf(b1.id), cards.single { it.items.first().sourceId == "nas-b" }.items.map { it.id })
        assertEquals(cards.map { it.key }.toSet(), LibraryGrouping.group(listOf(b1, a1, a2)).map { it.key }.toSet())
    }

    @Test
    fun moviesAndShowsWithDistinctCardKeysKeepThoseKeysAcrossSources() {
        val film = item("nas-a", "https://a/Videos/7/stream", "jellyfin:7")
        val episode = item("nas-b", "https://b/Videos/8/stream", "jellyfin:7", 1)
        val plex = item("nas-c", "https://c/library/parts/9/495/file.mkv", "plex:9")
        assertEquals(listOf("jellyfin:7|movie", "jellyfin:7", "plex:9|movie"),
            LibraryGrouping.group(listOf(film, episode, plex)).map { it.key })
    }

    @Test
    fun moviesWithTheSameServerIdRetainTheirOwnMetadataAndMovieKeySuffix() {
        val a = item("nas-a", "https://a/Videos/9/stream", "emby:9").copy(title = "First", posterPath = "poster-a")
        val b = item("nas-b", "https://b/Videos/9/stream", "emby:9").copy(title = "Second", posterPath = "poster-b")
        val cards = LibraryGrouping.group(listOf(a, b))
        assertEquals(2, cards.size)
        assertTrue(cards.all { it.key.endsWith("|movie") })
        assertEquals(mapOf("First" to "poster-a", "Second" to "poster-b"), cards.associate { it.title to it.posterPath })
    }

    @Test
    fun aLibraryWith15753ServerMoviesKeepsEveryMovieIndividuallyAccessible() {
        val movies = (1..15_753).map { index ->
            val id = UUID.nameUUIDFromBytes("movie-$index".toByteArray()).toString().replace("-", "")
            val title = "Film $index"
            item("catalog", "https://media.example/emby/Videos/$id/stream?static=true", "emby:$id")
                .copy(title = title, fileName = "$title.mkv", addedAt = index.toLong(), year = 2020)
        }
        assertEquals(movies.asReversed().map { it.id }, LibraryGrouping.group(movies).map { it.items.single().id })
    }

    @Test
    fun opaqueStreamIdsAreNotSearchableReleaseFolderNames() {
        val remote = item("nas", "https://nas/emby/Videos/ghostcatalogue/stream", "emby:ghostcatalogue")
        val local = item("files", "/Movies/LegitimateFolder/video.mkv")
        val cards = LibraryGrouping.group(listOf(remote, local))
        assertTrue(cards.single { it.items.single().id == local.id }.searchKeys.any { "legitimatefolder" in it })
        assertTrue(cards.single { it.items.single().id == remote.id }.searchKeys.none { "ghostcatalogue" in it })
    }

    @Test
    fun streamsWithoutACatalogIdHaveAStablePerItemFallback() {
        val path = "http://nas/remote/Videos/item/stream?static=true"
        val a = item("first", path)
        val b = item("second", path)
        val c = item("first", "HTTPS://nas/remote/videos/next/STREAM#part")
        val cards = LibraryGrouping.group(listOf(a, b, c))
        assertEquals(3, cards.size)
        for (row in listOf(a, b, c)) {
            assertEquals(LibraryGrouping.group(listOf(row)).single().key, cards.single { it.items == listOf(row) }.key)
        }
    }

    @Test
    fun realDirectoriesStillGroupOnLocalSmbAndWebDavAlongsideStreams() {
        val film = item("emby", "https://nas/emby/Videos/1/stream", "emby:1")
        for (root in listOf("/storage/Movies", "smb://nas/video", "https://nas/dav/Videos")) {
            val folders = listOf("映像の世紀バタフライエフェクト「銀座 百年の記憶」", "映像の世紀バタフライエフェクト「ナチを支えた女性たち」")
            val files = folders.map { folder ->
                val path = "$root/$folder/stream.mkv"
                item("files", path).copy(fileName = "$folder.mkv", title = folder, scrapeStatus = ScrapeStatus.UNMATCHED)
            }
            val cards = LibraryGrouping.group(listOf(film) + files)
            assertEquals(root, 2, cards.size)
            assertEquals(root, "emby:1|movie", cards.first().key)
            assertTrue(root, cards.last().key.startsWith("dir:"))
            assertEquals(root, files.map { it.id }.toSet(), cards.last().items.map { it.id }.toSet())
        }
    }
}
