package com.therealityteam.videoplayer

import com.therealityteam.videoplayer.data.model.MediaItem
import com.therealityteam.videoplayer.data.model.MediaKind
import com.therealityteam.videoplayer.data.model.PlaybackProgress
import com.therealityteam.videoplayer.data.model.RatingScore
import com.therealityteam.videoplayer.data.model.RatingSource
import com.therealityteam.videoplayer.ui.library.*
import org.junit.Assert.*
import org.junit.Test

class FeaturedRankingTest {
    private val day = 20_000L
    private val now = day * 86_400_000L
    private val art = FeaturedPreset.ARTWORK.weights

    private fun card(
        key: String, genre: String = "Drama", age: Int = 200, rating: String? = null,
        favourite: Boolean = false, watched: Boolean = false, playing: Boolean = false,
    ): MediaGroup {
        val item = MediaItem(key, "src", "/$key.mkv", "$key.mkv", MediaKind.MOVIE, key,
            addedAt = now - age * 86_400_000L, genres = listOf(genre), favorite = favourite,
            progress = if (playing) PlaybackProgress(20_000, 80_000, updatedAt = now)
                else PlaybackProgress(watched = watched, updatedAt = if (watched) now else 0))
        val ratings = rating?.let { listOf(RatingScore(RatingSource.IMDB, it, 1200)) }.orEmpty()
        return MediaGroup(key, key, 2025, null, null, null, null, null, ratings,
            false, false, LibCategory.MOVIE, 1, listOf(item))
    }

    private fun rank(cards: List<MediaGroup>, weights: FeaturedWeights, hide: Boolean = false,
                     seen: Map<String, Int> = emptyMap()) =
        FeaturedLibrary.of(cards, day, false, FeaturedSettings(hideFinished = hide, weights = weights), seen)

    @Test fun modesAndCustomWeightsAreRecognised() {
        assertEquals(FeaturedPreset.FOR_YOU, FeaturedSettings().weights.preset)
        FeaturedPreset.entries.forEach { assertEquals(it, it.weights.preset) }
        assertNull(art.copy(history = 17).preset)
    }

    @Test fun eachChoiceChangesOnlyTheSpotlight() {
        val recent = card("new", age = 0, rating = "4.2")
        val highest = card("rated", rating = "9.6")
        val wide = card("wide").copy(backdropPath = "wall.jpg")
        val cards = listOf(highest, recent, wide)
        val original = rank(cards, art)
        assertEquals(wide, original.spotlight.first())
        for ((mode, expected) in listOf(FeaturedPreset.DISCOVER to recent, FeaturedPreset.TOP_RATED to highest)) {
            val result = rank(cards, mode.weights)
            assertEquals(expected, result.spotlight.first())
            assertEquals(original.shelves, result.shelves)
        }
    }

    @Test fun finishedTitlesInformGenreWithoutTakingUpSlots() {
        val donor = card("finished", watched = true)
        val similar = card("similar")
        val other = card("other", genre = "Adventure").copy(backdropPath = "wall.jpg")
        val cards = listOf(other, donor, similar)
        val picks = rank(cards, art.copy(history = 100), hide = true)
        assertEquals(listOf(similar, other), picks.spotlight)
        assertTrue(donor in picks.shelves.first().cards)
        assertEquals(other, rank(cards, art, hide = true).spotlight.first())
        assertEquals(donor, rank(cards, FeaturedWeights()).spotlight.last())
    }

    @Test fun favouritesPromoteRelatedTitlesEvenWhenTheFavouriteIsHidden() {
        val favourite = card("favourite", favourite = true, watched = true)
        val related = card("related")
        val cards = listOf(favourite, card("other", "Sport").copy(posterPath = "cover"), related)
        assertEquals(related, rank(cards, art.copy(favourites = 100), hide = true).spotlight.first())
        val unwatched = card("new", favourite = true)
        assertEquals(unwatched, rank(cards + unwatched, art.copy(favourites = 100)).spotlight.first())
    }

    @Test fun partialProgressIsStillEligibleAndAnEmptySpotlightKeepsShelves() {
        val finished = card("finished", watched = true)
        val partial = card("partial", playing = true)
        val cards = listOf(card("other"), finished, partial)
        val result = rank(cards, art.copy(history = 80), hide = true)
        assertEquals(partial, result.spotlight.first())
        val allDone = rank(listOf(finished), art, hide = true)
        assertTrue(allDone.spotlight.isEmpty())
        assertEquals(listOf(finished), allDone.shelves.first().cards)
    }

    @Test fun repeatPenaltyIsBoundedAndCanBeDisabled() {
        val wide = card("wide").copy(backdropPath = "wall.jpg")
        val cards = listOf(wide) + (0..8).map { card("film$it") }
        val previous = mapOf(wide.key to 3)
        assertEquals(wide, rank(cards, FeaturedWeights()).spotlight.first())
        assertFalse(wide in rank(cards, FeaturedWeights(), seen = previous).spotlight)
        assertEquals(wide, rank(cards, FeaturedWeights(repetition = 0), seen = previous).spotlight.first())
        val w = art.copy(repetition = 90)
        assertEquals(rank(cards, w, seen = previous).spotlight, rank(cards.reversed(), w, seen = previous).spotlight)
        assertEquals(rank(cards, w).spotlight, rank(cards, w, seen = mapOf("wide" to -1)).spotlight)
    }

    @Test fun excludedGroupsCannotInfluencePersonalisation() {
        val forbidden = card("secret", watched = true, favourite = true).copy(category = LibCategory.ADULT)
        val cards = listOf(card("related"), card("unrelated", "Sport").copy(posterPath = "p.jpg"))
        assertEquals(rank(cards, FeaturedWeights()), rank(cards + forbidden, FeaturedWeights()))
    }
}
