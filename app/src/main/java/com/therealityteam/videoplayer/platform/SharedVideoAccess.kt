package com.therealityteam.videoplayer.platform

import android.app.Service
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.IBinder

/** Keeps an incoming file's temporary read grant with playback while PICO replaces the launch activity. */
class SharedVideoAccess : Service() {
    private var path: String? = null
    private var lastStart = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val uri = intent?.dataString
        if (uri == null || flags and START_FLAG_REDELIVERY != 0) {
            // Playback lived in the previous process. Discard its grant if the system restarts it.
            stopSelfResult(startId)
            return START_NOT_STICKY
        }
        val previous = lastStart
        path = uri
        lastStart = startId
        active = this
        // Android discards grants for older starts while the newest start keeps the service alive.
        if (previous != 0) stopSelfResult(previous)
        // Retain the start item (and its grant owner) until stopSelfResult releases it.
        return START_REDELIVER_INTENT
    }

    override fun onDestroy() {
        if (active === this) active = null
        super.onDestroy()
    }

    companion object {
        private var active: SharedVideoAccess? = null

        fun hold(context: Context, uri: Uri) {
            val intent = Intent(context, SharedVideoAccess::class.java)
                .setData(uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            context.startService(intent)
        }

        fun release(path: String?) {
            active?.let { if (it.path == path) it.stopSelfResult(it.lastStart) }
        }
    }
}
