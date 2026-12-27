package com.therealityteam.videoplayer

import com.therealityteam.videoplayer.data.model.MediaItem
import com.therealityteam.videoplayer.data.model.MediaKind
import com.therealityteam.videoplayer.data.model.PlaybackProgress
import com.therealityteam.videoplayer.ui.library.FeaturedLibrary
import com.therealityteam.videoplayer.ui.library.LibCategory
import com.therealityteam.videoplayer.ui.library.LibSection
import com.therealityteam.videoplayer.ui.library.MediaGroup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FeaturedLibraryTest {
    private fun card(i: Int, category: LibCategory = LibCategory.MOVIE): MediaGroup {
        val item = MediaItem("$i", "source", "/$i.mkv", "$i.mkv", MediaKind.MOVIE, "Film $i",
            addedAt = i.toLong(), favorite = i == 2)
        return MediaGroup("g$i", item.title, 2025, null, if (i == 2) "wide.jpg" else null, null, null,
            null, emptyList(), false, false, category, 1, listOf(item))
    }

    @Test fun spotlightIsStableAndPrefersLocalArtwork() {
        val cards = (0..25).map { card(it) }
        val picks = FeaturedLibrary.of(cards + cards.first(), 100, false)
        assertEquals(picks, FeaturedLibrary.of(cards.reversed(), 100, false))
        assertEquals(5, picks.spotlight.size)
        assertEquals(cards[2], picks.spotlight.first())
        assertEquals(cards.takeLast(18).reversed(), picks.shelves.first().cards)
        assertEquals(listOf(cards[2]), picks.shelves.single { it.section == LibSection.FAVORITES }.cards)
    }

    @Test fun hiddenTitlesDoNotLeakIntoAnyRow() {
        val adult = card(2, LibCategory.ADULT)
        val cards = listOf(adult, card(1), card(3).copy(items = emptyList()))
        val picks = FeaturedLibrary.of(cards, 42, false)
        assertEquals(listOf(card(1)), picks.spotlight)
        assertFalse(picks.shelves.flatMap { it.cards }.contains(adult))
        assertTrue(FeaturedLibrary.of(listOf(adult), 42, false).shelves.isEmpty())
        assertTrue(FeaturedLibrary.of(emptyList(), 42, false).spotlight.isEmpty())
        val allowed = FeaturedLibrary.of(cards, 42, true)
        assertTrue(allowed.shelves.any { it.section == LibSection.ADULT })
        assertFalse(allowed.spotlight.contains(adult))
    }

    @Test fun playUsesTheSameResumeAndNextEpisodeRulesAsDetails() {
        fun ep(n: Int, progress: PlaybackProgress) = MediaItem(
            "e$n", "s", "/Show S01E0$n.mkv", "Show S01E0$n.mkv", MediaKind.EPISODE, "Show",
            showTitle = "Show", episode = n, season = 1, progress = progress,
        )
        val first = ep(1, PlaybackProgress(watched = true))
        val next = ep(2, PlaybackProgress())
        val third = ep(3, PlaybackProgress(15000, 60000, updatedAt = 50))
        val show = card(1, LibCategory.TV).copy(isSeries = true, seasonal = true, items = listOf(next, first))
        assertEquals(next, FeaturedLibrary.start(show))
        assertEquals(third, FeaturedLibrary.start(show.copy(items = listOf(first, third, next))))
    }
}