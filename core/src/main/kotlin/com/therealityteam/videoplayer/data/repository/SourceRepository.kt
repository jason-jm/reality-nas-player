package com.therealityteam.videoplayer.data.repository

import com.therealityteam.videoplayer.data.model.MediaJson
import com.therealityteam.videoplayer.data.model.SourceType
import com.therealityteam.videoplayer.data.model.MediaSourceConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONTokener
import java.io.File

/** Reactive store of configured media sources (local folders, SMB/WebDAV/DLNA…). */
interface SourceRepository {
    val sources: StateFlow<List<MediaSourceConfig>>
    fun all(): List<MediaSourceConfig>
    fun get(id: String): MediaSourceConfig?
    fun upsert(source: MediaSourceConfig)
    fun updateSession(config: MediaSourceConfig, token: String, userId: String?): Boolean {
        val current = get(config.id) ?: return false
        if (!current.enabled || current.type != config.type || current.uri != config.uri ||
            current.username != config.username || current.password != config.password) return false
        if (current.token != token || (userId != null && current.serverUserId != userId))
            upsert(current.copy(token = token, serverUserId = userId ?: current.serverUserId))
        return true
    }
    fun setIncludeInLibrary(id: String, include: Boolean): MediaSourceConfig? {
        val current = get(id) ?: return null
        if (!current.type.hasServerLibraries || current.includeInLibrary == include) return null
        return current.copy(includeInLibrary = include).also(::upsert)
    }

    fun scanRevision(id: String): Long = 0L

    /** Serialize the final indexed write with a mode or account change. No network calls here. */
    fun finishScan(config: MediaSourceConfig, token: String, userId: String?, revision: Long, write: () -> Unit): Boolean {
        if (scanRevision(config.id) != revision || get(config.id)?.directEmby == true || !updateSession(config, token, userId)) return false
        write()
        return true
    }
    fun remove(id: String)
}

class JsonSourceRepository(filesDir: File) : SourceRepository {
    private val file = File(filesDir, "aura/sources.json").apply { parentFile?.mkdirs() }
    private val lock = Any()
    private val revisions = mutableMapOf<String, Long>()
    private val _sources = MutableStateFlow<List<MediaSourceConfig>>(emptyList())
    override val sources: StateFlow<List<MediaSourceConfig>> = _sources.asStateFlow()

    init {
        load()
    }

    private fun load() = synchronized(lock) {
        // A damaged file is set aside and the last whole one read instead (DurableFile): read as
        // "no sources", the next save would have written that over every share and its account.
        val text = com.therealityteam.videoplayer.util.DurableFile.read(file) { JSONTokener(it).nextValue() is JSONArray } ?: return
        runCatching {
            val arr = JSONTokener(text).nextValue() as? JSONArray ?: return
            val stored = (0 until arr.length()).map { MediaJson.source(arr.getJSONObject(it)) }
            _sources.value = stored.map {
                it.copy(
                    password = it.password?.let(CredentialCipher::reveal),
                    token = it.token?.let(CredentialCipher::reveal),
                )
            }
            // A file from before encryption holds credentials in the clear; rewrite it now.
            val hasPlain = stored.any { s ->
                !s.password.isNullOrEmpty() && !CredentialCipher.isProtected(s.password) ||
                    !s.token.isNullOrEmpty() && !CredentialCipher.isProtected(s.token)
            }
            if (hasPlain) persist()
        }
        Unit
    }

    private fun persist() {
        val arr = JSONArray()
        _sources.value.forEach {
            val onDisk = it.copy(
                password = it.password?.let(CredentialCipher::protect),
                token = it.token?.let(CredentialCipher::protect),
            )
            arr.put(MediaJson.source(onDisk))
        }
        com.therealityteam.videoplayer.util.DurableFile.write(file, arr.toString())
    }

    override fun all(): List<MediaSourceConfig> = _sources.value

    override fun get(id: String): MediaSourceConfig? = _sources.value.firstOrNull { it.id == id }

    override fun upsert(source: MediaSourceConfig) = synchronized(lock) {
        val list = _sources.value.toMutableList()
        val idx = list.indexOfFirst { it.id == source.id }
        if (idx >= 0) {
            val previous = list[idx]
            val accountChanged = previous.type != source.type || previous.uri != source.uri ||
                previous.username != source.username || previous.password != source.password
            if (accountChanged || previous.enabled != source.enabled || previous.directEmby != source.directEmby) {
                revisions[source.id] = scanRevision(source.id) + 1
            }
            list[idx] = if (accountChanged && source.type == SourceType.JELLYFIN && source.token == previous.token)
                source.copy(token = null, serverUserId = null) else source
        } else list.add(source)
        _sources.value = list
        persist()
    }

    override fun updateSession(config: MediaSourceConfig, token: String, userId: String?): Boolean =
        synchronized(lock) { super.updateSession(config, token, userId) }

    override fun setIncludeInLibrary(id: String, include: Boolean): MediaSourceConfig? =
        synchronized(lock) { super.setIncludeInLibrary(id, include) }

    override fun scanRevision(id: String): Long = synchronized(lock) { revisions[id] ?: 0L }

    override fun finishScan(config: MediaSourceConfig, token: String, userId: String?, revision: Long, write: () -> Unit): Boolean =
        synchronized(lock) { super.finishScan(config, token, userId, revision, write) }

    override fun remove(id: String) = synchronized(lock) {
        revisions[id] = scanRevision(id) + 1
        _sources.value = _sources.value.filterNot { it.id == id }
        persist()
    }
}
