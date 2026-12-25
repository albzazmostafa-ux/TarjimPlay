package tarjimplay.app.remoteplay

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import tarjimplay.app.AppLog

/**
 * Android requires a foreground service of type mediaProjection to be running before
 * MediaProjectionManager.getMediaProjection() may be called (apps targeting API 34 get a
 * SecurityException otherwise, which crashed the game screen in a real device log). This service
 * only exists to satisfy that rule and show the "capturing" notification Android requires.
 */
class ProjectionService : Service() {

    companion object {
        private const val CHANNEL_ID = "tarjimplay_capture"
        private const val NOTIFICATION_ID = 42

        /** Run once the service is foregrounded; the caller then calls getMediaProjection(). */
        @Volatile
        var onReady: (() -> Unit)? = null

        fun start(context: Context) {
            context.startForegroundService(Intent(context, ProjectionService::class.java))
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, ProjectionService::class.java))
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "TarjimPlay", NotificationManager.IMPORTANCE_LOW)
            )
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        val notification = builder
            .setContentTitle("TarjimPlay")
            .setContentText("قراءة الشاشة للترجمة")
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        AppLog.i("ProjectionService", "foreground service running")

        val ready = onReady
        onReady = null
        ready?.invoke()
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
