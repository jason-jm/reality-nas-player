package com.therealityteam.videoplayer.data.source

import com.therealityteam.videoplayer.data.model.MediaSourceConfig
import com.therealityteam.videoplayer.data.model.SourceType
import com.therealityteam.videoplayer.data.scrape.ArtworkCache
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.net.URLDecoder
import java.util.UUID

/** An artwork locator can be persisted and synced without storing a server address or token. */
object ServerArtwork {
    private const val PREFIX = "nas-art:"
    private val gates = Array(32) { Mutex() }
    private val downloads = Semaphore(4)

    fun isReference(path: String?) = path?.startsWith(PREFIX) == true

    fun reference(sourceId: String, itemId: String, kind: String, tag: String?): String? {
        if (tag.isNullOrBlank()) return null
        return PREFIX + listOf(sourceId, itemId, kind, tag).joinToString("/") { JellyfinClient.encode(it) }
    }

    suspend fun resolve(ref: String, cache: ArtworkCache, source: (String) -> MediaSourceConfig?): String? {
        if (!isReference(ref)) return ref
        val parts = ref.removePrefix(PREFIX).split('/')
        if (parts.size != 4) return null
        val (sourceId, itemId, kind, tag) = try {
            parts.map { URLDecoder.decode(it, "UTF-8") }
        } catch (_: IllegalArgumentException) { return null }
        val image = when (kind) { "primary" -> "Primary"; "backdrop" -> "Backdrop/0"; else -> return null }
        val config = source(sourceId) ?: return null
        if (config.type != SourceType.EMBY && config.type != SourceType.JELLYFIN) return null
        val base = JellyfinClient.normalizeBaseUrl(config.uri)
        val width = if (kind == "backdrop") 1600 else 600
        val url = "$base/Items/${JellyfinClient.encode(itemId)}/Images/$image?Tag=${JellyfinClient.encode(tag)}&MaxWidth=$width&Quality=88"
        val identity = ref.substringBeforeLast('/')
        val key = "server_" + UUID.nameUUIDFromBytes(identity.toByteArray(Charsets.UTF_8))
        val gate = gates[(identity.hashCode() and Int.MAX_VALUE) % gates.size]
        return gate.withLock {
            downloads.withPermit { cache.cache(url, key, JellyfinClient.authHeaders(config.token)) }
        }
    }
}
