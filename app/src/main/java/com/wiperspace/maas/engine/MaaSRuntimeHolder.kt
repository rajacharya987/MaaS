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
import com.wiperspace.maas.model.ServiceStatus
import com.wiperspace.maas.model.SystemMetrics
import com.wiperspace.maas.model.TerminalTab
import com.wiperspace.maas.service.MaaSDaemonService
import com.wiperspace.maas.ui.terminal.TerminalTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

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

    private val desiredOnlineServiceids = ConcurrentHashMap.newKeySet<String>()
    private var internetResumeJob: Job? = null
    private var wasInternetAvailable = false
    private var networkCallbackRegistered = false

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
        serviceManager.onServiceStarted = {
            service ->
            desiredOnlineServiceids.add(service.id)
        }
        serviceManager.onServiceStopped = {
            service ->
            desiredOnlineServiceids.remove(service.id)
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
                    serviceManager.clearAllTunnelUrls()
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

    fun activateKeepAliveForProject(projectName: String) {
        val current  = keepAliveManager.settings.value
        if (!current.autoActivateOnProjectStart) return
        if (!current.force24HourRun) {
            keepAliveManager.setForce24HourRun(true)
            addLog(
                LogEntry(
                    level = LogEntry.SUCCESS,
                    message = "Force 24h run auto-enabled for project '$projectName'"
                )
            )
        }
        ensureDaemonProtected()
    }

    fun ensureDaemonProtected() {
        isDaemonRunning.value = true
        try {
            MaaSDaemonService.refresh(appContext)
        } catch (_: Exception) {
            try {
                MaaSDaemonService.start(appContext)
            } catch (_: Exception) {}
        }
    }

    private fun checkCurrentInternetAvailable(): Boolean {
        return try {
            val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
            val activeNetwork = cm.getNetworkCapabilities(activeNetwork) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        } catch (_: Exception) {
            false
        }
    }

    private fun registerNetworkMonitor() {
        if (networkCallbackRegistered)
            return
        try {
            val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
            val initialOnline = checkCurrentInternetAvailable()
            wasInternetAvailable =
            initialOnline keepAliveManager.setIntervalAvailable(initialOnline)

            val request =
                NetworkRequest.Builder()
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    .build()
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
