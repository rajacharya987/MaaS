package com.wiperspace.maas.engine


import android.content.Context
import com.wiperspace.maas.model.HttpRouteMock
import com.wiperspace.maas.model.LogEntry
import com.wiperspace.maas.model.ServiceItem
import com.wiperspace.maas.model.ServiceMetrics
import com.wiperspace.maas.model.ServiceStatus
import com.wiperspace.maas.model.ServiceType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap


class MaaSServiceManager (
    private val context: Context,
    private val storageManager: MaaSServiceManager,
    val tunnelManager: CloudflareTunnelManager,
    private val logCallback: (LogEntry) -> Unit
) {
    private val scope = CoroutineScope(Dispatchers.IO)
    private val _services= MutableStateFlow<List<ServiceItem>>(emptyList())
    val services: StateFlow<List<ServiceItem>> = _services.asStateFlow()

    private val runningSockets = ConcurrentHashMap<String, ServerSocket> ()
    private val runningJobs = ConcurrentHashMap<String, Job> ()
    var totalRequestsCount: Long =0L
        private set
    var onLaunchWorkload: ((ServiceItem) -> Unit)? = null
    var onStopworkload: ((ServiceItem) -> Unit)? = null

    init {
        seedInitialService()
    }
    fun  isPortListening(port: Int): Boolean{
        return try {
            Socket().use { s ->
                s.connect(java.net.InetSocketAddress("127.0.0.1", port), 300)
                true
            }
        } catch (_: Exception) {
            false
        }
    }

    fun syncRunningServices(){
        val updated = _services.value.map { item ->
            val listening = isPortListening(item.port)
            if (listening && item.status != ServiceStatus.ONLINE) {
                item.copy(status = ServiceStatus.ONLINE)
            } else if (!listening && item.status == ServiceStatus.ONLINE && runningSockets[item.id] == null) {
                item.copy(status = ServiceStatus.STOPPED)
            } else {
                item
            }
        }
        _services.value = updated
    }

    private fun seedInitialService() {
        val initialList = ListOf(
            ServiceItem(
                id = "srv_welcome_web",
                name = "welcome-portal",
                description = "Maas landing page & System intro",
                type = ServiceType.STATIC_WEB,
                status = ServiceStatus.ONLINE,
                port = 3000,
                domain = null,
                isPublicTunnel = false,
                directoryPath = File(storageManager.sitesDir, "welcome-app").absolutePath,
                metrics = ServiceMetrics(requestsCount = 14, uptimeSeconds = 120, memoryUsageMb = 14.2f)
            ),
            ServiceItem(
                id = "srv_products_api",
                name = "mircoservice-api",
                description = "Node.js REST API with JSON response",
                type = ServiceType.NODE_API,
                status = ServiceStatus.STOPPED,
                port = 4000,
                domain = null,
                isPublicTunnel = false,
                customRoutes = ListOf(
                    HttpRouteMock("/api/v1/health", "GET",  200, "{\"status\":\"healthy\",\"uptime\":\"99.9%\"}"),
                    HttpRouteMock("/api/v1/data", "GET", 200, "{\"node\":\"Cellix-Node-01\", \workload\":\"active\"}")
                ),

                metrics = ServiceMetrics(requestsCount = 48, uptimeSeconds = 300, memoryUsageMb = 18.5f)
            ),

            ServiceItem(
                if = "srv_main_db",
            )
        )
    }
}