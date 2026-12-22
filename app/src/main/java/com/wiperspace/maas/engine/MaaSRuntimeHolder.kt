package com.wiperspace.maas.engine

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.wiperspace.maas.model.ContainerProcess
import com.wiperspace.maas.model.LogEntry
import com.wiperspace.maas.model.LogLevel
import com.wiperspace.maas.model.ServiceItem
import com.wiperspace.maas.model.ServiceStatus
import com.wiperspace.maas.model.ServiceType
import com.wiperspace.maas.model.SystemMetrics
import com.wiperspace.maas.model.TerminalTab
import com.wiperspace.maas.service.MaaSDaemonService
import com.wiperspace.maas.ui.terminal.TerminalTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Process-scoped singleton holding the MaaS server runtime, services, tunnels,
 * and active terminal sessions so they survive Activity close / swipe-away while
 * [com.wiperspace.maas.service.MaaSDaemonService] keeps the process alive.
 */
class MaaSRuntimeHolder private constructor(private val appContext: Context) {

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val storageManager = MaaSStorageManager(appContext)
    val keepAliveManager = KeepAliveManager(appContext)
    val tunnelManager = CloudflareTunnelManager(appContext)
    val metricsCollector = SystemMetricsCollector(appContext)

    val dbManager = LocalDatabaseManager(appContext, storageManager)

    private var internetResumeJob: Job? = null
    private val serviceRestartTimestamps = ConcurrentHashMap<String, Long>()
    private val lastTunnelAttemptMs = AtomicLong(0L)
    private val lastDaemonRefreshMs = AtomicLong(0L)
    private val runtimeCreatedAtMs = System.currentTimeMillis()
    private val isResuming = AtomicBoolean(false)
    @Volatile
    private var wasInternetAvailable = false
    @Volatile
    private var networkCallbackRegistered = false
    @Volatile
    private var watchdogStarted = false

    private val _logs = MutableStateFlow<List<LogEntry>>(emptyList())
    val logs: StateFlow<List<LogEntry>> = _logs.asStateFlow()

    val directTermuxSDK = DirectTermuxSDK(
        context = appContext,
        logCallback = { addLog(it) }
    )

    val ubuntuManager = UbuntuContainerManager(
        context = appContext,
        directTermuxSDK = directTermuxSDK,
        logCallback = { addLog(it) }
    )

    val serviceManager = MaaSServiceManager(
        context = appContext,
        storageManager = storageManager,
        tunnelManager = tunnelManager,
        logCallback = { addLog(it) }
    )

    val embeddedWebServer = EmbeddedWebServer(
        port = 8080,
        serviceManager = serviceManager,
        metricsCollector = metricsCollector,
        dbManager = dbManager,
        storageManager = storageManager,
        logCallback = { addLog(it) }
    )

    val metrics = MutableStateFlow(SystemMetrics())
    val isDaemonRunning = MutableStateFlow(true)
    val containerProcesses = MutableStateFlow<List<ContainerProcess>>(emptyList())

    var terminalTabs by mutableStateOf(
        listOf(
            TerminalTab(
                id = "tab_ubuntu_1",
                title = "Ubuntu #1"
            )
        )
    )
    var activeTerminalTabId by mutableStateOf("tab_ubuntu_1")
    var terminalFontSize by mutableIntStateOf(13)
    var selectedTerminalTheme by mutableStateOf(TerminalTheme.CYBER_DARK)

    @Volatile
    var isInitializedOnce = false

    init {
        addLog(LogEntry(level = LogLevel.SYSTEM, message = "MaaS Cloud Control Plane initializing..."))

        if (keepAliveManager.getDesiredServiceIds().isEmpty()) {
            serviceManager.initiallySavedOnlineIds.forEach { id ->
                keepAliveManager.addDesiredService(id)
            }
        }

        serviceManager.onLaunchWorkload = { service -> launchWorkloadProcess(service) }
        serviceManager.onStopWorkload = { service -> stopWorkloadProcess(service) }
        serviceManager.onServiceStarted = { service ->
            keepAliveManager.addDesiredService(service.id)
            if (service.type in listOf(
                    ServiceType.STATIC_WEB,
                    ServiceType.PHP_APP,
                    ServiceType.NODE_API,
                    ServiceType.PYTHON_WORKER
                ) || service.isPublicTunnel
            ) {
                activateKeepAliveForProject(service.name)
            }
        }
        serviceManager.onServiceStopped = { service ->
            keepAliveManager.removeDesiredService(service.id)
        }
        serviceManager.onTunnelStarted = { port, serviceName, mode, customDomain ->
            recordTunnelIntent(port, serviceName, mode, customDomain)
        }

        registerNetworkMonitor()
        startKeepAliveWatchdog()

        scope.launch {
            embeddedWebServer.start()
        }
        scope.launch {
            tunnelManager.tunnelState.collect { info ->
                val isConn = info.status == TunnelStatus.CONNECTED && !info.publicUrl.isNullOrBlank()
                metrics.value = metrics.value.copy(
                    tunnelConnected = isConn,
                    tunnelPublicUrl = if (isConn) info.publicUrl else null
                )

                val port = if (info.targetPort > 0) {
                    info.targetPort
                } else {
                    serviceManager.services.value.firstOrNull { it.status == ServiceStatus.ONLINE }?.port ?: 3000
                }
                if (isConn) {
                    serviceManager.updateTunnelUrlForPort(port, info.publicUrl)
                } else if (info.status == TunnelStatus.DISCONNECTED || info.status == TunnelStatus.ERROR) {
                    serviceManager.clearAllTunnelUrls(clearPublicFlag = false)
                }
            }
        }
        scope.launch {
            var ticks = 0L
            while (isActive) {
                try {
                    val m = metricsCollector.collectMetrics(
                        activeServicesCount = serviceManager.getRunningCount(),
                        totalRequests = serviceManager.totalRequestsCount,
                        tunnelUrl = tunnelManager.tunnelState.value.publicUrl
                    ).copy(uptimeSeconds = ticks)
                    metrics.value = m
                } catch (_: Exception) {}
                delay(5000)
                ticks += 5
            }
        }
    }

    fun addLog(entry: LogEntry) {
        android.util.Log.d("MaaS", "[${entry.level}] ${entry.message}")
        synchronized(_logs) {
            val current = _logs.value.toMutableList()
            if (current.size > 200) current.removeAt(0)
            current.add(entry)
            _logs.value = current
        }
    }

    fun launchWorkloadProcess(service: ServiceItem) {
        val launcher = ubuntuManager.launcherScript.absolutePath
        when (service.type) {
            ServiceType.PHP_APP -> {
                val dir = if (service.directoryPath.isNotBlank()) service.directoryPath else "${storageManager.sitesDir.absolutePath}/${service.name}"
                val cmd = "nohup php -S 0.0.0.0:${service.port} -t \"$dir\" >/dev/null 2>&1 &"
                directTermuxSDK.execute("nohup $launcher -c '$cmd' >/dev/null 2>&1 &")
            }
            ServiceType.MARIADB_SQL -> {
                if (File(ubuntuManager.ubuntuDir, "root/start_mariadb.sh").exists()) {
                    directTermuxSDK.execute("nohup $launcher -c '/root/start_mariadb.sh' >/dev/null 2>&1 &")
                } else {
                    val cmd = "mkdir -p /run/mysqld /var/run/mysqld /tmp && chmod 777 /run/mysqld /var/run/mysqld /tmp && nohup mariadbd --user=mysql --datadir=/var/lib/mysql --port=3306 --skip-grant-tables >/dev/null 2>&1 &"
                    directTermuxSDK.execute("nohup $launcher -c '$cmd' >/dev/null 2>&1 &")
                }
            }
            ServiceType.NODE_API -> {
                val siteDir = File(service.directoryPath.ifBlank { "${storageManager.sitesDir.absolutePath}/${service.name}" })
                val serverJs = File(siteDir, "server.js")
                if (serverJs.exists()) {
                    directTermuxSDK.execute("nohup node \"${serverJs.absolutePath}\" >/dev/null 2>&1 &")
                }
            }
            ServiceType.PYTHON_WORKER -> {
                val siteDir = File(service.directoryPath.ifBlank { "${storageManager.sitesDir.absolutePath}/${service.name}" })
                val appPy = File(siteDir, "app.py")
                if (appPy.exists()) {
                    directTermuxSDK.execute("nohup python3 \"${appPy.absolutePath}\" >/dev/null 2>&1 &")
                }
            }
            else -> {
                if (service.port == 3306) {
                    val cmd = "mkdir -p /run/mysqld /var/run/mysqld /tmp && chmod 777 /run/mysqld /var/run/mysqld /tmp && nohup mariadbd --user=mysql --datadir=/var/lib/mysql --port=3306 --skip-grant-tables >/dev/null 2>&1 &"
                    directTermuxSDK.execute("$launcher -c '$cmd'")
                }
            }
        }
    }

    fun stopWorkloadProcess(service: ServiceItem) {
        val launcher = ubuntuManager.launcherScript.absolutePath
        when (service.type) {
            ServiceType.PHP_APP -> {
                directTermuxSDK.execute("$launcher -c 'pkill -f \"php -S.*:${service.port}\"'")
            }
            ServiceType.MARIADB_SQL -> {
                directTermuxSDK.execute("$launcher -c 'pkill -f mariadbd'")
            }
            ServiceType.NODE_API -> {
                directTermuxSDK.execute("pkill -f \"node.*${service.name}\"")
            }
            ServiceType.PYTHON_WORKER -> {
                directTermuxSDK.execute("pkill -f \"python3.*${service.name}\"")
            }
            else -> {
                if (service.port == 3306) {
                    directTermuxSDK.execute("$launcher -c 'pkill -f mariadbd'")
                }
            }
        }
    }

    fun activateKeepAliveForProject(projectName: String) {
        val current = keepAliveManager.settings.value
        if (current.autoActivateOnProjectStart && !current.force24HourRun) {
            keepAliveManager.setForce24HourRun(true)
            addLog(
                LogEntry(
                    level = LogLevel.SUCCESS,
                    message = "24-hour continuous hosting auto-enabled for '$projectName'"
                )
            )
        }
        if (keepAliveManager.settings.value.force24HourRun) {
            ensureDaemonProtected()
        }
    }

    fun recordTunnelIntent(
        port: Int,
        serviceName: String,
        mode: TunnelMode,
        customDomain: String?
    ) {
        keepAliveManager.recordTunnelStarted(port, serviceName, mode, customDomain)
        activateKeepAliveForProject(serviceName)
    }

    fun clearTunnelIntent() {
        keepAliveManager.clearDesiredTunnel()
    }

    fun ensureDaemonProtected() {
        isDaemonRunning.value = true
        lastDaemonRefreshMs.set(System.currentTimeMillis())
        try {
            MaaSDaemonService.refresh(appContext)
        } catch (_: Exception) {
            try {
                MaaSDaemonService.start(appContext)
            } catch (_: Exception) {}
        }
    }

    fun onDaemonHeartbeat() {
        isDaemonRunning.value = true
        scope.launch {
            val elapsed = System.currentTimeMillis() - runtimeCreatedAtMs
            if (elapsed < 1_800L) {
                delay(1_800L - elapsed)
            }
            if (!embeddedWebServer.isRunning) {
                embeddedWebServer.start()
            }
            val online = checkCurrentInternetAvailable()
            keepAliveManager.setInternetAvailable(online)
            wasInternetAvailable = online
            ensureDesiredServicesRunning()
            ensureDesiredTunnelRunningIfOnline("daemon_heartbeat")
        }
    }

    fun scheduleResumeAfterBoot() {
        scope.launch {
            addLog(LogEntry(level = LogLevel.SYSTEM, message = "Device boot detected: resuming MaaS hosted websites & tunnels..."))
            delay(2_500L)
            val online = checkCurrentInternetAvailable()
            wasInternetAvailable = online
            keepAliveManager.setInternetAvailable(online)
            resumeDesiredRuntime("device_boot")
        }
    }

    fun resumeDesiredRuntime(reason: String) {
        if (!isResuming.compareAndSet(false, true)) return
        scope.launch {
            try {
                if (keepAliveManager.settings.value.force24HourRun) {
                    ensureDaemonProtected()
                }
                if (!embeddedWebServer.isRunning) {
                    embeddedWebServer.start()
                }
                ensureDesiredServicesRunning()
                val resumedTunnel = ensureDesiredTunnelRunningIfOnline(reason)
                if (resumedTunnel) {
                    keepAliveManager.recordResumeEvent()
                }
            } finally {
                isResuming.set(false)
            }
        }
    }

    private fun ensureDesiredServicesRunning() {
        val desiredIds = keepAliveManager.getDesiredServiceIds()
        if (desiredIds.isEmpty()) return
        val now = System.currentTimeMillis()
        val currentServices = serviceManager.services.value
        for (id in desiredIds) {
            val svc = currentServices.find { it.id == id } ?: continue
            if (svc.status == ServiceStatus.STARTING) continue
            if (serviceManager.isPortListening(svc.port) || serviceManager.hasActiveSocket(svc.id)) continue
            val lastAttempt = serviceRestartTimestamps[svc.id] ?: 0L
            if (now - lastAttempt < 20_000L) continue
            serviceRestartTimestamps[svc.id] = now
            addLog(
                LogEntry(
                    serviceId = svc.id,
                    serviceName = svc.name,
                    level = LogLevel.INFO,
                    message = "Auto-resuming workload '${svc.name}' on port :${svc.port}..."
                )
            )
            serviceManager.startService(svc.id)
        }
        serviceManager.syncRunningServices()
    }

    private fun ensureDesiredTunnelRunningIfOnline(reason: String): Boolean {
        val settings = keepAliveManager.settings.value
        if (!settings.desiredTunnelActive || settings.lastTunnelPort <= 0) return false
        if (!settings.resumeOnInternet && reason != "manual_resume") return false

        val online = checkCurrentInternetAvailable()
        keepAliveManager.setInternetAvailable(online)
        if (!online) return false

        val tunnelStatus = tunnelManager.tunnelState.value.status
        if (tunnelStatus == TunnelStatus.CONNECTED || tunnelStatus == TunnelStatus.CONNECTING) {
            return false
        }

        val now = System.currentTimeMillis()
        if (reason != "manual_resume" && reason != "internet_reconnected" &&
            now - lastTunnelAttemptMs.get() < 15_000L
        ) {
            return false
        }
        lastTunnelAttemptMs.set(now)

        val port = settings.lastTunnelPort
        val serviceName = settings.lastTunnelServiceName.ifBlank { "service-$port" }
        val mode = keepAliveManager.getLastTunnelMode()

        addLog(
            LogEntry(
                level = LogLevel.INFO,
                message = "Auto-resuming Cloudflare ${if (mode == TunnelMode.CUSTOM_DOMAIN) "Custom Domain" else "Quick"} tunnel on :$port ($reason)..."
            )
        )

        if (mode == TunnelMode.CUSTOM_DOMAIN && settings.lastTunnelCustomDomain.isNotBlank()) {
            val currentCfg = tunnelManager.config.value
            if (currentCfg.customDomain.isBlank()) {
                tunnelManager.updateConfig(
                    currentCfg.copy(
                        mode = TunnelMode.CUSTOM_DOMAIN,
                        customDomain = settings.lastTunnelCustomDomain
                    )
                )
            }
            val url = tunnelManager.startCustomTunnel(port, serviceName, directTermuxSDK) { addLog(it) }
            serviceManager.updateTunnelUrlForPort(port, url)
        } else {
            val url = tunnelManager.startQuickTunnel(port, serviceName, directTermuxSDK) { addLog(it) }
            serviceManager.updateTunnelUrlForPort(port, url)
        }
        return true
    }

    private fun startKeepAliveWatchdog() {
        if (watchdogStarted) return
        watchdogStarted = true
        scope.launch {
            delay(3_000L)
            while (isActive) {
                try {
                    val onlineNow = checkCurrentInternetAvailable()
                    if (onlineNow != wasInternetAvailable) {
                        wasInternetAvailable = onlineNow
                        keepAliveManager.setInternetAvailable(onlineNow)
                        if (onlineNow && keepAliveManager.settings.value.resumeOnInternet) {
                            resumeDesiredRuntime("watchdog_network_up")
                        }
                    }

                    if (!embeddedWebServer.isRunning) {
                        embeddedWebServer.start()
                    }

                    val settings = keepAliveManager.settings.value
                    if (settings.force24HourRun) {
                        val now = System.currentTimeMillis()
                        if (!isDaemonRunning.value || now - lastDaemonRefreshMs.get() >= 180_000L) {
                            ensureDaemonProtected()
                        }
                        ensureDesiredServicesRunning()
                    } else {
                        serviceManager.syncRunningServices()
                    }

                    if (onlineNow && settings.desiredTunnelActive &&
                        (settings.resumeOnInternet || settings.force24HourRun)
                    ) {
                        val tStatus = tunnelManager.tunnelState.value.status
                        if (tStatus == TunnelStatus.DISCONNECTED || tStatus == TunnelStatus.ERROR) {
                            val resumed = ensureDesiredTunnelRunningIfOnline("watchdog_tunnel_recovery")
                            if (resumed) {
                                keepAliveManager.recordResumeEvent()
                            }
                        }
                    }
                } catch (_: Exception) {}
                delay(15_000L)
            }
        }
    }

    private fun checkCurrentInternetAvailable(): Boolean {
        return try {
            val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
            val activeNetwork = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(activeNetwork) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        } catch (_: Exception) {
            false
        }
    }

    private fun registerNetworkMonitor() {
        if (networkCallbackRegistered) return
        try {
            val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
            val initialOnline = checkCurrentInternetAvailable()
            wasInternetAvailable = initialOnline
            keepAliveManager.setInternetAvailable(initialOnline)

            val callback = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    handleNetworkChange()
                }

                override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                    handleNetworkChange()
                }

                override fun onLost(network: Network) {
                    internetResumeJob?.cancel()
                    scope.launch {
                        delay(600L)
                        val stillOnline = checkCurrentInternetAvailable()
                        if (!stillOnline && wasInternetAvailable) {
                            wasInternetAvailable = false
                            keepAliveManager.setInternetAvailable(false)
                            addLog(
                                LogEntry(
                                    level = LogLevel.WARN,
                                    message = "Internet disconnected. Local services stay active; tunnel will auto-resume on reconnect."
                                )
                            )
                        }
                    }
                }
            }

            try {
                cm.registerDefaultNetworkCallback(callback)
            } catch (_: Exception) {
                val request = NetworkRequest.Builder()
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    .build()
                cm.registerNetworkCallback(request, callback)
            }
            networkCallbackRegistered = true
        } catch (_: Exception) {}
    }

    private fun handleNetworkChange() {
        val online = checkCurrentInternetAvailable()
        val previouslyOffline = !wasInternetAvailable
        wasInternetAvailable = online
        keepAliveManager.setInternetAvailable(online)
        if (!online) return

        val settings = keepAliveManager.settings.value
        val needsTunnelRecovery = settings.desiredTunnelActive &&
            tunnelManager.tunnelState.value.status != TunnelStatus.CONNECTED

        if ((previouslyOffline || needsTunnelRecovery) && settings.resumeOnInternet) {
            internetResumeJob?.cancel()
            internetResumeJob = scope.launch {
                delay(2_000L)
                if (checkCurrentInternetAvailable()) {
                    resumeDesiredRuntime("internet_reconnected")
                }
            }
        }
    }

    companion object {
        @Volatile
        private var instance: MaaSRuntimeHolder? = null

        fun getInstance(context: Context): MaaSRuntimeHolder {
            return instance ?: synchronized(this) {
                instance ?: MaaSRuntimeHolder(context.applicationContext).also { instance = it }
            }
        }
    }
}
