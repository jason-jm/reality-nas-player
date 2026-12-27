package com.therealityteam.videoplayer.ui.library

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.UUID

/**
 * One entry for each day a cover was visible. Read only previous days when ranking,
 * so returning from Details cannot move the picks around. Never persist a path or a title.
 */
internal object FeaturedHistory {
    private const val KEY = "exposures"
    private val lock = Mutex()
    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences("featured", Context.MODE_PRIVATE)
    private fun id(key: String) = UUID.nameUUIDFromBytes(key.toByteArray(Charsets.UTF_8)).toString()

    private fun recent(context: Context, day: Long): Set<String> {
        val store = prefs(context)
        val previous = store.getStringSet(KEY, emptySet()).orEmpty()
        val current = previous.filterTo(mutableSetOf()) {
            val then = it.substringBefore(':').toLongOrNull()
            then != null && then in (day - FeaturedLibrary.HISTORY_DAYS)..day
        }
        if (previous.size != current.size) store.edit().putStringSet(KEY, current).apply()
        return current
    }

    suspend fun counts(context: Context, day: Long, cards: List<MediaGroup>): Map<String, Int> =
        withContext(Dispatchers.IO) {
            val entries = lock.withLock { recent(context, day) }
            val seen = entries.filterNot { it.startsWith("$day:") }.groupingBy { it.substringAfter(':') }.eachCount()
            if (seen.isEmpty()) emptyMap() else buildMap {
                for (card in cards) seen[id(card.key)]?.let { put(card.key, it) }
            }
        }

    suspend fun record(context: Context, day: Long, keys: List<String>) = withContext(Dispatchers.IO) {
        lock.withLock {
            val entries = recent(context, day).toMutableSet()
            val added = entries.addAll(keys.map { "$day:" + id(it) })
            if (added) prefs(context).edit().putStringSet(KEY, entries).apply()
        }
    }

    suspend fun clear(context: Context) = withContext(Dispatchers.IO) {
        lock.withLock { prefs(context).edit().remove(KEY).apply() }
    }
}