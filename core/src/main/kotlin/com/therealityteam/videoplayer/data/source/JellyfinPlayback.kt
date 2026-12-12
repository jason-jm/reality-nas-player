package com.therealityteam.videoplayer.data.source

import com.therealityteam.videoplayer.data.model.MediaSourceConfig
import com.therealityteam.videoplayer.data.playback.Resume
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** One signed-in account playing one item. All three events use the same play session id. */
data class JellyfinPlayback(
    val sourceId: String, val session: JellyfinClient.Session, val itemId: String,
    val playSessionId: String = UUID.randomUUID().toString(),
) {
    enum class Event(val path: String) { START(""), PROGRESS("/Progress"), STOP("/Stopped") }

    suspend fun resume(): Resume.Start? = withContext(Dispatchers.IO) {
        val item = JellyfinClient.encode(itemId)
        val user = JellyfinClient.encode(session.userId)
        val modern = request("/Items/$item?UserId=$user")
        val response = if (modern.first == 404 || modern.first == 405) request("/Users/$user/Items/$item") else modern
        if (response.first !in 200..299) return@withContext null
        val body = JSONObject(response.second)
        val data = body.optJSONObject("UserData") ?: return@withContext null
        if (!data.has("PlaybackPositionTicks") || data.isNull("PlaybackPositionTicks")) return@withContext null
        val ticks = data.optLong("PlaybackPositionTicks", -1)
        if (ticks < 0) return@withContext null
        val duration = body.optLong("RunTimeTicks")
        val ms = (if (duration > 0 && ticks >= duration) 0L else ticks) / 10_000
        Resume.Start(ms, ms >= Resume.PROMPT_AFTER_MS)
    }

    suspend fun report(event: Event, positionMs: Long, paused: Boolean) = withContext(Dispatchers.IO) {
        val data = JSONObject().put("ItemId", itemId).put("PlaySessionId", playSessionId)
            .put("PositionTicks", positionMs.coerceIn(0, Long.MAX_VALUE / 10_000) * 10_000)
            .put("PlayMethod", "DirectPlay").put("CanSeek", true).put("IsPaused", paused)
        val (status, _) = request("/Sessions/Playing" + event.path, data)
        if (status !in 200..299) throw java.io.IOException("Jellyfin playback HTTP $status")
    }

    /** 标为已看/标为未看 by hand, not from watching it: PlayedItems, not a position report. */
    suspend fun setPlayed(played: Boolean) = withContext(Dispatchers.IO) {
        val user = JellyfinClient.encode(session.userId)
        val item = JellyfinClient.encode(itemId)
        val (status, _) = request("/Users/$user/PlayedItems/$item", method = if (played) "POST" else "DELETE")
        if (status !in 200..299) throw java.io.IOException("Jellyfin played-status HTTP $status")
    }

    /** Bounded best effort. A reverse proxy must not forward an account token to a different host. */
    private fun request(path: String, body: JSONObject? = null, method: String? = null): Pair<Int, String> {
        val connection = URL(session.baseUrl + path).openConnection() as HttpURLConnection
        return try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 1800
            connection.readTimeout = 2000
            JellyfinClient.authHeaders(session.token).forEach(connection::setRequestProperty)
            connection.setRequestProperty("Accept", "application/json")
            val verb = method ?: if (body != null) "POST" else "GET"
            connection.requestMethod = verb
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            }
            val status = connection.responseCode
            status to if (verb == "GET" && status in 200..299) connection.inputStream.bufferedReader().use { it.readText() } else ""
        } finally {
            connection.disconnect()
        }
    }

    fun belongsTo(source: MediaSourceConfig?): Boolean = source?.enabled == true && source.type.hasServerLibraries &&
        source.id == sourceId && source.serverUserId == session.userId && source.token == session.token &&
        JellyfinClient.normalizeBaseUrl(source.uri) == session.baseUrl

    companion object {
        fun forItem(source: MediaSourceConfig?, path: String): JellyfinPlayback? {
            if (source == null || !source.enabled || !source.type.hasServerLibraries) return null
            val base = JellyfinClient.normalizeBaseUrl(source.uri)
            if (!path.startsWith("$base/Videos/")) return null
            val item = JellyfinClient.itemIdOf(path) ?: return null
            val account = source.serverUserId?.takeIf { it.isNotBlank() } ?: return null
            val token = source.token?.takeIf { it.isNotBlank() } ?: return null
            return JellyfinPlayback(source.id, JellyfinClient.Session(base, account, token), item)
        }
    }
}
