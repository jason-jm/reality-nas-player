package com.therealityteam.videoplayer.platform

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.IBinder
import android.webkit.MimeTypeMap
import com.therealityteam.videoplayer.R
import com.therealityteam.videoplayer.data.disc.DiscImages
import com.therealityteam.videoplayer.data.model.MediaItem
import com.therealityteam.videoplayer.data.model.MediaSourceConfig
import com.therealityteam.videoplayer.data.model.SourceType
import com.therealityteam.videoplayer.data.playback.LocalStreamServer
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * PICO OS owns the playback window. Its ACTION_VIEW activity does not announce that it has
 * finished, and spatial windows can be visible together. Keep the URL valid across focus
 * changes and seek requests. The player never receives NAS credentials or a share path.
 */
class PicoStreamService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var timer: Job? = null
    private var owned: LocalStreamServer? = null
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) {
            stopSelfResult(startId)
            return START_NOT_STICKY
        }
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.set_pico_player), NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(this, 0, Intent(this, javaClass).setAction(STOP), PendingIntent.FLAG_IMMUTABLE)
        startForeground(42, Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_line_play)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(getString(R.string.pico_streaming))
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, getString(R.string.pico_stop_stream), stop).build())
            .build())
        owned = current
        timer?.cancel()
        timer = scope.launch {
            while (isActive) {
                delay(10_000)
                val live = current
                if (live == null || live.idleSeconds >= 900L) {
                    stopSelfResult(startId)
                    break
                }
                if (live.idleSeconds >= 30) withContext(Dispatchers.IO) { live.releaseIdleFiles() }
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        if (current === owned) release()
        super.onDestroy()
    }

    companion object {
        private const val PLAYER = "com.picoxr.videoplayer"
        private const val CHANNEL = "native_video"
        private const val STOP = "com.therealityteam.videoplayer.STOP_PICO_STREAM"
        private var current: LocalStreamServer? = null
        private val cleanup = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private val streaming = MutableStateFlow(false)
        val active = streaming.asStateFlow()
        private val preparing = MutableStateFlow(false)
        private fun release() {
            current?.let { old -> cleanup.launch { old.shutdown() } }
            current = null
            streaming.value = false
        }

        fun stop(context: Context) {
            if (current == null) return
            release()
            context.stopService(Intent(context, PicoStreamService::class.java))
        }

        // Discs, adaptive streams and signed catalogues use the original app's dedicated paths.
        fun supports(item: MediaItem, source: MediaSourceConfig?): Boolean {
            val path = item.path
            if (source?.type in setOf(SourceType.EMBY, SourceType.JELLYFIN, SourceType.PLEX, SourceType.DLNA)) return false
            if (DiscImages.isImage(path) || DiscImages.innerOf(path) != null || DiscImages.ripFolderOf(path, source?.type) != null) return false
            if (item.fileName.substringBefore('?').substringAfterLast('.', "").lowercase() in setOf("iso", "m3u8", "mpd")) return false
            return path.startsWith("smb://") || path.startsWith("/") || path.startsWith("file://") ||
                path.startsWith("content://") || LocalStreamServer.serves(path) ||
                (source?.type == SourceType.WEBDAV && (path.startsWith("https://") || path.startsWith("http://")))
        }

        /** Called on Main in response to an explicit tap. Old playback survives a failed preflight. */
        suspend fun open(context: Context, item: MediaItem, source: MediaSourceConfig?, localCopy: () -> String?): Boolean {
            if (!preparing.compareAndSet(false, true)) return true
            var candidate: LocalStreamServer? = null
            val app = context.applicationContext
            try {
                val uri = withContext(Dispatchers.IO) {
                    val path = localCopy() ?: item.path
                    if (path.startsWith("content://")) Uri.parse(path) else {
                        val bridge = LocalStreamServer(independent = true)
                        candidate = bridge
                        Uri.parse(bridge.externalUrl(path, item.fileName, source?.username, source?.password))
                    }
                }
                val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(item.fileName.substringAfterLast('.').lowercase())
                    ?.takeIf { it.startsWith("video/") } ?: "video/*"
                val view = Intent(Intent.ACTION_VIEW).setPackage(PLAYER).setDataAndType(uri, mime)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra(Intent.EXTRA_TITLE, item.fileName)
                if (uri.scheme == "content") view.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                if (view.resolveActivity(context.packageManager) == null) return false
                if (candidate != null && app.startForegroundService(Intent(app, PicoStreamService::class.java)) == null) return false
                context.startActivity(view)
                release()
                current = candidate
                candidate = null
                streaming.value = current != null
                if (current == null) app.stopService(Intent(app, PicoStreamService::class.java))
                return true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.w("PicoStream", "Native open failed (" + e.javaClass.simpleName + ")")
                return false
            } finally {
                candidate?.let { failed -> cleanup.launch { failed.shutdown() } }
                preparing.value = false
            }
        }
    }
}
