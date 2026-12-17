package com.wiperspace.maas.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Binder
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import com.wiperspace.maas.MainActivity
import com.wiperspace.maas.engine.MaaSRuntimeHolder


class MaaSDaemonService : Service() {
    private val binder = LocalBinder()
    private var wakeLock: PowerManager.WakeLock? = null

    inner class LocalBinder : Binder() {
        fun getService(): MaaSDaemonService = this@MaaSDaemonService
    }

    override fun onCreate() {
        super.onCreate()
        MaaSRuntimeHolder.getInstance(applicationContext)
        acquireWakeLock()
        createNotificationChannel()
        val notification = buildNotification("MaaS Cloud Daemon Initialized", "Phone is operating as personal cloud server")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        if (action == ACTION_STOP) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder {
        return binder
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Keep foreground daemon, hosted workloads, tunnels, and terminal sessions alive when UI task is swiped away.
        super.onTaskRemoved(rootIntent)
    }

    fun updateStatusNotification(activeServiceCount: Int, cpuLoad: Int, tunnelActive: Boolean) {
        val tunnelStatus = if (tunnelActive) "Tunnel Connected" else "Local Only"
        val text = "$activeServiceCount services online • CPU $cpuLoad% • $tunnelStatus"
        val notification = buildNotification("MaaS Cloud Server Active", text)
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        manager?.notify(NOTIFICATION_ID, notification)
    }

    private fun buildNotification(title: String, text: String): Notification {
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(title)
            .setContentText(text)
            .setSmallIcon(android.R.drawable.stat_sys_upload)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()
    }

    private fun acquireWakeLock() {
        val powerManager = getSystemService(Context.POWER_SERVICE) as? PowerManager
        wakeLock = powerManager?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "MaaS:DaemonWakeLock")?.apply {
            setReferenceCounted(false)
            acquire()
        }
    }

    private fun releaseWakeLock() {
        try {
            if (wakeLock?.isHeld == true) {
                wakeLock?.release()
            }
        } catch (_: Exception) {}
        wakeLock = null
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "MaaS Cloud Server Daemon",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Keeps the phone cloud server running in background"
                setShowBadge(false)
            }
            val manager = getSystemService(NotificationManager::class.java)
            manager?.createNotificationChannel(channel)
        }
    }

    override fun onDestroy() {
        releaseWakeLock()
        super.onDestroy()
    }

    companion object {
        const val CHANNEL_ID = "maas_daemon_channel"
        const val NOTIFICATION_ID = 1001
        const val ACTION_STOP = "com.wiperspace.maas.STOP_DAEMON"

        fun start(context: Context) {
            val intent = Intent(context, MaaSDaemonService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, MaaSDaemonService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }
    }
}