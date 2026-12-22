package com.wiperspace.maas.service

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Binder
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import com.wiperspace.maas.MainActivity
import com.wiperspace.maas.engine.MaaSRuntimeHolder
import com.wiperspace.maas.engine.TunnelStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class MaaSDaemonService : Service() {
    private val binder = LocalBinder()
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var heartbeatJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var userStopped = false

    inner class LocalBinder : Binder() {
        fun getService(): MaaSDaemonService = this@MaaSDaemonService
    }

    override fun onCreate() {
        super.onCreate()
        val runtime = MaaSRuntimeHolder.getInstance(applicationContext)
        acquireWakeLock()
        acquireWifiLock()
        createNotificationChannel()
        val notification = buildNotification(
            "MaaS Cloud Daemon Active",
            "24/7 continuous web & tunnel runtime protected"
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        startHeartbeat()
        if (runtime.keepAliveManager.settings.value.force24HourRun) {
            schedulePeriodicWatchdog()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val runtime = MaaSRuntimeHolder.getInstance(applicationContext)
        when (intent?.action) {
            ACTION_STOP -> {
                userStopped = true
                runtime.isDaemonRunning.value = false
                cancelPendingAlarm(RESTART_REQUEST_CODE, ACTION_REFRESH)
                cancelPendingAlarm(WATCHDOG_REQUEST_CODE, ACTION_WATCHDOG)
                releaseWifiLock()
                releaseWakeLock()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_WATCHDOG -> {
                userStopped = false
                acquireWakeLock()
                acquireWifiLock()
                runtime.onDaemonHeartbeat()
                pushCurrentStatusNotification()
                if (runtime.keepAliveManager.settings.value.force24HourRun) {
                    schedulePeriodicWatchdog()
                }
            }
            ACTION_REFRESH, null -> {
                userStopped = false
                acquireWakeLock()
                acquireWifiLock()
                runtime.onDaemonHeartbeat()
                pushCurrentStatusNotification()
                if (runtime.keepAliveManager.settings.value.force24HourRun) {
                    schedulePeriodicWatchdog()
                }
            }
            else -> {
                userStopped = false
                acquireWakeLock()
                acquireWifiLock()
                runtime.onDaemonHeartbeat()
                pushCurrentStatusNotification()
            }
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder {
        return binder
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Keep foreground daemon, hosted workloads, tunnels, and terminal sessions alive when UI task is swiped away.
        val runtime = MaaSRuntimeHolder.getInstance(applicationContext)
        if (!userStopped && runtime.keepAliveManager.settings.value.force24HourRun) {
            scheduleRestart(delayMs = 5_000L)
        }
        super.onTaskRemoved(rootIntent)
    }

    private fun startHeartbeat() {
        heartbeatJob?.cancel()
        heartbeatJob = serviceScope.launch {
            while (isActive) {
                try {
                    val runtime = MaaSRuntimeHolder.getInstance(applicationContext)
                    if (runtime.keepAliveManager.settings.value.force24HourRun) {
                        if (wakeLock?.isHeld != true) acquireWakeLock()
                        if (wifiLock?.isHeld != true) acquireWifiLock()
                    }
                    pushCurrentStatusNotification()
                } catch (_: Exception) {}
                delay(30_000L)
            }
        }
    }

    private fun pushCurrentStatusNotification() {
        val runtime = MaaSRuntimeHolder.getInstance(applicationContext)
        val settings = runtime.keepAliveManager.settings.value
        val activeCount = runtime.serviceManager.getRunningCount()
        val cpu = runtime.metrics.value.cpuLoadPercent
        val tunnelActive = runtime.tunnelManager.tunnelState.value.status == TunnelStatus.CONNECTED
        val modeTag = if (settings.force24HourRun) " • 24h Force" else ""
        val tunnelStatus = if (tunnelActive) "Tunnel Connected" else if (settings.desiredTunnelActive && !runtime.keepAliveManager.isInternetAvailable.value) "Waiting for Internet" else "Local Only"
        val title = if (settings.force24HourRun) "MaaS Protected (24h)" else "MaaS Cloud Server Active"
        val text = "$activeCount services online • CPU $cpu% • $tunnelStatus$modeTag"
        val notification = buildNotification(title, text)
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        manager?.notify(NOTIFICATION_ID, notification)
    }

    fun updateStatusNotification(activeServiceCount: Int, cpuLoad: Int, tunnelActive: Boolean) {
        val runtime = MaaSRuntimeHolder.getInstance(applicationContext)
        val settings = runtime.keepAliveManager.settings.value
        val modeTag = if (settings.force24HourRun) " • 24h Force" else ""
        val tunnelStatus = if (tunnelActive) "Tunnel Connected" else "Local Only"
        val text = "$activeServiceCount services online • CPU $cpuLoad% • $tunnelStatus$modeTag"
        val notification = buildNotification("MaaS Cloud Server Active", text)
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        manager?.notify(NOTIFICATION_ID, notification)
    }

    private fun scheduleRestart(delayMs: Long) {
        scheduleAlarm(RESTART_REQUEST_CODE, ACTION_REFRESH, delayMs)
    }

    private fun schedulePeriodicWatchdog() {
        scheduleAlarm(WATCHDOG_REQUEST_CODE, ACTION_WATCHDOG, WATCHDOG_INTERVAL_MS)
    }

    private fun scheduleAlarm(requestCode: Int, action: String, delayMs: Long) {
        try {
            val alarmIntent = Intent(applicationContext, MaaSDaemonService::class.java).apply {
                this.action = action
            }
            val pendingIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                PendingIntent.getForegroundService(
                    applicationContext,
                    requestCode,
                    alarmIntent,
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )
            } else {
                PendingIntent.getService(
                    applicationContext,
                    requestCode,
                    alarmIntent,
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )
            }
            val alarmManager = getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val triggerAt = SystemClock.elapsedRealtime() + delayMs
            try {
                alarmManager.setExactAndAllowWhileIdle(
                    AlarmManager.ELAPSED_REALTIME_WAKEUP,
                    triggerAt,
                    pendingIntent
                )
            } catch (_: SecurityException) {
                alarmManager.setAndAllowWhileIdle(
                    AlarmManager.ELAPSED_REALTIME_WAKEUP,
                    triggerAt,
                    pendingIntent
                )
            }
        } catch (_: Exception) {}
    }

    private fun cancelPendingAlarm(requestCode: Int, action: String) {
        try {
            val alarmIntent = Intent(applicationContext, MaaSDaemonService::class.java).apply {
                this.action = action
            }
            val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_NO_CREATE
            val pendingIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                PendingIntent.getForegroundService(applicationContext, requestCode, alarmIntent, flags)
            } else {
                PendingIntent.getService(applicationContext, requestCode, alarmIntent, flags)
            } ?: return
            val alarmManager = getSystemService(Context.ALARM_SERVICE) as? AlarmManager
            alarmManager?.cancel(pendingIntent)
            pendingIntent.cancel()
        } catch (_: Exception) {}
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
        try {
            if (wakeLock?.isHeld == true) return
            val powerManager = getSystemService(Context.POWER_SERVICE) as? PowerManager
            wakeLock = powerManager?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "MaaS:DaemonWakeLock")?.apply {
                setReferenceCounted(false)
                acquire()
            }
        } catch (_: Exception) {}
    }

    private fun releaseWakeLock() {
        try {
            if (wakeLock?.isHeld == true) {
                wakeLock?.release()
            }
        } catch (_: Exception) {}
        wakeLock = null
    }

    @Suppress("DEPRECATION")
    private fun acquireWifiLock() {
        try {
            if (wifiLock?.isHeld == true) return
            val wifiManager = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            val lockMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                WifiManager.WIFI_MODE_FULL_LOW_LATENCY
            } else {
                WifiManager.WIFI_MODE_FULL_HIGH_PERF
            }
            wifiLock = wifiManager?.createWifiLock(lockMode, "MaaS:DaemonWifiLock")?.apply {
                setReferenceCounted(false)
                acquire()
            }
        } catch (_: Exception) {}
    }

    private fun releaseWifiLock() {
        try {
            if (wifiLock?.isHeld == true) {
                wifiLock?.release()
            }
        } catch (_: Exception) {}
        wifiLock = null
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
        val runtime = MaaSRuntimeHolder.getInstance(applicationContext)
        if (!userStopped && runtime.keepAliveManager.settings.value.force24HourRun) {
            scheduleRestart(delayMs = 500L)
        }
        heartbeatJob?.cancel()
        serviceScope.cancel()
        releaseWifiLock()
        releaseWakeLock()
        super.onDestroy()
    }

    companion object {
        const val CHANNEL_ID = "maas_daemon_channel"
        const val NOTIFICATION_ID = 1001
        const val RESTART_REQUEST_CODE = 1002
        const val WATCHDOG_REQUEST_CODE = 1003
        private const val WATCHDOG_INTERVAL_MS = 5 * 60 * 1000L
        const val ACTION_STOP = "com.wiperspace.maas.STOP_DAEMON"
        const val ACTION_REFRESH = "com.wiperspace.maas.REFRESH_DAEMON"
        const val ACTION_WATCHDOG = "com.wiperspace.maas.WATCHDOG_DAEMON"

        fun start(context: Context) {
            val intent = Intent(context, MaaSDaemonService::class.java).apply {
                action = ACTION_REFRESH
            }
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            } catch (_: Exception) {}
        }

        fun refresh(context: Context) {
            start(context)
        }

        fun stop(context: Context) {
            val intent = Intent(context, MaaSDaemonService::class.java).apply {
                action = ACTION_STOP
            }
            try {
                context.startService(intent)
            } catch (_: Exception) {}
        }
    }
}