package com.therealityteam.videoplayer.ui.library

import com.therealityteam.videoplayer.data.model.MediaItem
import com.therealityteam.videoplayer.data.model.ScrapeStatus
import kotlin.math.pow

/** Each factor is independent. A zero weight disables that signal. */
data class FeaturedWeights(
    val history: Int = 35,
    val favourites: Int = 30,
    val rating: Int = 20,
    val freshness: Int = 25,
    val repetition: Int = 55,
) {
    val preset: FeaturedPreset? get() = FeaturedPreset.entries.firstOrNull { it.weights == this }
}

enum class FeaturedPreset(val weights: FeaturedWeights) {
    FOR_YOU(FeaturedWeights()),
    DISCOVER(FeaturedWeights(10, 10, 20, 85, 85)),
    TOP_RATED(FeaturedWeights(10, 10, 90, 10, 40)),
    ARTWORK(FeaturedWeights(0, 0, 0, 0, 0)),
}

data class FeaturedSettings(
    val startHere: Boolean = true,
    val hideFinished: Boolean = false,
    val weights: FeaturedWeights = FeaturedWeights(),
)

/** Learn genres and categories locally. A long series gets one vote, just like a film. */
private class Affinity {
    private val genres = mutableMapOf<String, Double>()
    private val categories = mutableMapOf<LibCategory, Double>()

    fun add(card: MediaGroup, vote: Double) {
        categories[card.category] = (categories[card.category] ?: 0.0) + vote
        for (tag in card.representative.genres.distinct()) genres[tag] = (genres[tag] ?: 0.0) + vote
    }

    fun score(card: MediaGroup): Double {
        val genre = card.representative.genres.maxOfOrNull { genres[it] ?: 0.0 } ?: 0.0
        val category = categories[card.category] ?: 0.0
        return .7 * genre / (genre + 1.0) + .3 * category / (category + 2.0)
    }
}

/** Score only the spotlight. Browsing, searching and Continue watching have their own ordering. */
internal object FeaturedRanking {
    private const val DAY_MS = 86_400_000L

    fun rank(
        visible: List<MediaGroup>, day: Long, settings: FeaturedSettings, recent: Map<String, Int>,
    ): List<MediaGroup> {
        val pool = visible.filterNot { it.category == LibCategory.ADULT || it.category == LibCategory.PERSONAL }
            .ifEmpty { visible }
        val w = settings.weights
        val watches = Affinity()
        val favourites = Affinity()
        for (card in pool) {
            if (w.favourites > 0 && card.items.any(MediaItem::favorite)) favourites.add(card, 1.0)
            if (w.history > 0) {
                val last = card.items.asSequence().map { it.progress }.filter { it.started || it.watched }
                    .maxOfOrNull { it.updatedAt } ?: continue
                watches.add(card, if (last > 0) decay(day, last, 120.0) else .5)
            }
        }
        val artworkOnly = w == FeaturedPreset.ARTWORK.weights
        val scale = w.history + w.favourites + w.rating + w.freshness
        val ranked = pool.mapNotNull { card ->
            val finished = card.watchedFraction >= 1f
            if (finished && settings.hideFinished) return@mapNotNull null
            val art = when {
                card.backdropPath != null -> 3.0
                card.posterPath != null -> 2.0
                card.representative.scrapeStatus == ScrapeStatus.MATCHED -> 1.0
                else -> 0.0
            }
            val score = if (artworkOnly) art else {
                val watching = !finished && card.items.any { it.progress.started && !it.progress.watched }
                val history = .65 * watches.score(card) + (if (watching) .35 else 0.0)
                val favourite = .5 * favourites.score(card) + (if (card.items.any(MediaItem::favorite)) .5 else 0.0)
                val rating = LibrarySort.ratingValue(card.ratings).takeIf { it > 0 } ?: 6.0
                val added = card.items.maxOf { it.addedAt }
                val fresh = if (added > 0) decay(day, added, 30.0) else 0.0
                val seen = (recent[card.key] ?: 0).coerceIn(0, FeaturedLibrary.HISTORY_DAYS)
                // Artwork is a small bonus. Recent repeat appearances have diminishing costs.
                w.history * history + w.favourites * favourite +
                    w.rating * (rating / 10).coerceIn(0.0, 1.0) + w.freshness * fresh +
                    scale * (.015 * art - (if (finished) .45 else 0.0)) -
                    w.repetition * seen / (seen + 1.0)
            }
            card to score
        }
        return ranked.sortedWith(compareByDescending<Pair<MediaGroup, Double>> { it.second }
            .thenBy { (it.first.key + "/" + day).hashCode() * -1640531527 }
            .thenBy { it.first.key }).take(5).map { it.first }
    }

    private fun decay(day: Long, timestamp: Long, halfLifeDays: Double) =
        .5.pow((day - timestamp / DAY_MS).coerceAtLeast(0) / halfLifeDays)
}