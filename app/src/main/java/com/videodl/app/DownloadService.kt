package com.videodl.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.IBinder
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.yausername.youtubedl_android.YoutubeDL
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** Mantém o app em primeiro plano durante o download e mostra o progresso. */
class DownloadService : Service() {

    class Cancelled : Exception("cancelled")

    companion object {
        private const val CHANNEL = "downloads"
        private const val ID_PROGRESS = 1
        private const val ID_DONE = 2
        private const val ACTION_CANCEL = "com.videodl.app.CANCEL"

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

        @Volatile var busy = false
            private set
        @Volatile var cancelled = false
            private set

        // estado lido pela tela quando ela é recriada
        @Volatile var percent = 0
            private set
        @Volatile var text = ""
            private set
        var message = ""
            private set
        var file: Pair<String, String>? = null
            private set

        private var instance: DownloadService? = null
        private var lastUpdate = 0L

        fun checkCancelled() {
            if (cancelled) throw Cancelled()
        }

        fun start(context: Context) {
            busy = true
            percent = 0
            text = ""
            message = ""
            file = null
            cancelled = false
            manager(context).cancel(ID_DONE)
            runCatching {
                ContextCompat.startForegroundService(context, Intent(context, DownloadService::class.java))
            }
        }

        @Synchronized
        fun update(context: Context, percent: Int, text: String) {
            if (!busy || cancelled) return
            this.percent = percent
            this.text = text
            val now = SystemClock.elapsedRealtime()
            if (percent < 100 && now - lastUpdate < 500) return
            lastUpdate = now
            manager(context).notify(ID_PROGRESS, progressNotification(context, percent, text))
        }

        @Synchronized
        fun finish(context: Context, saved: Boolean, message: String, file: Pair<String, String>?) {
            busy = false
            this.message = message
            this.file = if (saved) file else null
            instance?.close()
            if (cancelled) return
            val open = if (saved && file != null) {
                Intent(Intent.ACTION_VIEW)
                    .setDataAndType(Uri.parse(file.first), file.second)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } else {
                context.packageManager.getLaunchIntentForPackage(context.packageName)
            }
            val done = builder(context)
                .setContentTitle(context.getString(if (saved) R.string.notif_done else R.string.notif_failed))
                .setContentText(message.substringBefore('\n'))
                .setAutoCancel(true)
            if (open != null) done.setContentIntent(
                PendingIntent.getActivity(context, 2, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            )
            manager(context).notify(ID_DONE, done.build())
        }

        private fun manager(context: Context): NotificationManager {
            val manager = context.getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL, context.getString(R.string.notif_channel), NotificationManager.IMPORTANCE_LOW)
            )
            return manager
        }

        private fun builder(context: Context) = Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_step_download)

        private fun progressNotification(context: Context, percent: Int, text: String): Notification {
            val app = context.packageManager.getLaunchIntentForPackage(context.packageName)
            val cancel = PendingIntent.getService(
                context, 1, Intent(context, DownloadService::class.java).setAction(ACTION_CANCEL),
                PendingIntent.FLAG_IMMUTABLE
            )
            val notification = builder(context)
                .setContentTitle(context.getString(R.string.notif_downloading))
                .setContentText(text)
                .setProgress(100, percent, percent <= 0 || percent >= 100)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .addAction(Notification.Action.Builder(null, context.getString(R.string.btn_cancel), cancel).build())
            if (app != null) notification.setContentIntent(
                PendingIntent.getActivity(context, 0, app, PendingIntent.FLAG_IMMUTABLE)
            )
            return notification.build()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_CANCEL) {
            cancelled = true
            runCatching { YoutubeDL.getInstance().destroyProcessById("dl") }
            if (!busy) close()
            return START_NOT_STICKY
        }
        instance = this
        manager(this)
        startForeground(ID_PROGRESS, progressNotification(this, 0, ""), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        // o download pode ter terminado antes de o serviço subir
        if (!busy) close()
        return START_NOT_STICKY
    }

    private fun close() {
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        instance = null
        super.onDestroy()
    }
}
