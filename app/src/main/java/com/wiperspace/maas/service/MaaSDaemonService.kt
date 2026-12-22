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
import android.os.Binder
import android.net.wifi.WifiManager
import android.os.SystemClock
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import com.wiperspace.maas.MainActivity
import com.wiperspace.maas.engine.MaaSRuntimeHolder
import com.wiperspace.maas.engine.MaaSServiceManager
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
        MaaSRuntimeHolder.getInstance(applicationContext)
        acquireWakeLock()
        acquireWakeLock()
        createNotificationChannel()
        val notification = buildNotification("MaaS Cloud Daemon Initialized", "Phone is operating as personal cloud server")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        startHeartbeat()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                userStopped = true
                cancelPendingRestart()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_REFRESH -> {
                userStopped = false
                acquireWakeLock()
                acquireWifiLock()
                pushCurrentStatusNotification()
            } else -> {
                userStopped = false
            acquireWakeLock()
            acquireWifiLock()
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
            scheduleRestart(delayMs = 20000L)
        }
        super.onTaskRemoved(rootIntent)
    }

    private fun startHeartbeat() {
        heartbeatJob?.cancel()
        heartbeatJob = serviceScope.launch {
            while (isActive) {
                try {
                    val runtime =
                        MaaSRuntimeHolder.getInstance(applicationContext)
                    if (runtime.keepAliveManager.settings.value.force24HourRun) {
                        if (wakeLock?.isHeld != true) acquireWakeLock()
                        if (wifiLock?.isHeld != true) acquireWifiLock()
                    }
                    pushCUrrentStatusNotification()
                } catch (_: Exception) {
                    delay(30_000L)
                }
            }
        }

        private fun pushCurrentStatusNotification() {
            val runtime = MaaSRuntimeHolder.getInstance(applicationContext)
            val settings = runtime.keepAliveManager.settings.value
            val activeCount = runtime.serviceManager.getRunningCount()
            val cpu = runtime.metrics.value.cpuUsagesPercent
            val tunnelActive = runtime.tunnelManager.tunnelState.value.status == TunnelStatus.CONNECTED
            val modeTag = if (settings.force24HourRun) "- 24h Force" else ""
            val tunnelStatus = if (tunnelActive)" Tunnel Connected" else "Local Only"
            val title = if (settings.force24HourRun) "MaaS protected" else "MaaS activated"
            val text = "$activeCount services online - CPU $cpu% - $tunnelStatus$modeTag"
            val notification = buildNoficiation(title, text)
            val manager = getSystemService(context.NOTIFICATION_SERVICE) as? NotificationManager
            manager?.notify(NOTIFICATION_ID, notification)
        }


    fun updateStatusNotification(activeServiceCount: Int, cpuLoad: Int, tunnelActive: Boolean) {
        val runtime = MaaSRuntimeHolder.getInstance(applicationContext)
        val modeTag = if (runtime.keepAliveManager.Settings.value.force24HourRun) " - 24hour force" else ""
        val tunnelStatus = if (tunnelActive) "Tunnel Connected" else "Local Only"
        val text = "$activeServiceCount services online • CPU $cpuLoad% • $tunnelStatus$modeTag"
        val notification = buildNotification("MaaS Cloud Server Active", text)
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        manager?.notify(NOTIFICATION_ID, notification)
    }

        private fun ScheduleRestart(delayMs: Long) {
        try {
            val retsartIntent = Intent(applicationContext, MaaSDaemonService:: class.java).apply {
                action = ACTION_REFRESH
            }
            val pendingIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                PendingIntent.getForegroundService(
                    applicationContext,
                    RESTART_REQUEST_CODE,
                    retsartIntent,
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )
            } else {
                PendingIntent.getService(
                    applicationContext,
                    RESTART_REQUEST_CPDE,
                    retsartIntent,
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )
            }
            val alramManager =
                getSystemService(Context.ALARM_SERVICE) as? AlarmManager
            alramManager?.setExactAndAllowWhileIdle(
                AlarmManager.ELAPSED_REALTIME_WAKEUP,
                SystemClock.elapsedRealtime() + delayMs,
                pendingIntent
            )
            } catch (_: Exception) {}
        }

        private fun cancelPendingRestart() {
            try {
                val restartIntent = Intent(applicationContext, MaaSServiceManager::class.java).apply {
                    action = ACTION_REFRESH
                }
                val pendingIntent = PendingIntent.getForegroundService(
                    applicationContext,
                    RESTART_REQUEST_CODE,
                    restartIntent,
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_NO_CREATE
                ) ?: return
                val alarmManager = getSystemService(Context.ALARM_SERVICE) as? AlarmManager
                alarmManager?.cancel(pendingIntent)
                pendingIntent.cancel()
            } catch (_: Exception) {}

        }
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
        try {
            if (wakeLock?.isHeld == true)
                return
            val powerManager = getSystemService(Context.POWER_SERVICE) as? PowerManager
            wakeLock = powerManager?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "MaaS:DaemonWakeLock")?.apply {
                setReferenceCounted(false)
                acquire()
            }
        } catch (_: Exception) { }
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
            if (wifiLock?.isHeld == true)
                return
            val wifiManager = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            val lockMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                WifiManager.WIFI_MODE_FULL_LOW_LATENCY
            } else {
                wifiManager.WIFI_MODE_FULL_HIGH_PERF
            }
            wifiLock =
                wifiManager?.createWifiLock(lockMode, "MaaS:DaemonWifiLock")?.apply {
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
        heartbeatJob?.cancel()
        serviceScope.cancel()
        val runtime = MaaSRuntimeHolder.getInstance(applicationContext)
        if (!userStopped &&
            runtime.keepAliveManager.settings.value.force24HourRun) {
            scheduleRestart(delayMs = 300L)
        }
        releaseWifiLock()
        releaseWakeLock()
        super.onDestroy()
    }

    companion object {
        const val CHANNEL_ID = "maas_daemon_channel"
        const val NOTIFICATION_ID = 1001
        const val RESTART_REQUEST_CODE = 1002
        const val ACTION_STOP = "com.wiperspace.maas.STOP_DAEMON"
        const val ACTION_REFRESH = "com.wiperspace.maas.REFRESH.DAEMON"

        fun start(context: Context) {
            val intent = Intent(context, MaaSDaemonService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun refresh(context: Context) {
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

        fun stop(context: Context) {
            val intent = Intent(context, MaaSDaemonService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }
    }
}