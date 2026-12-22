package com.wiperspace.maas.engine


import android.content.Context
import android.content.SharedPreferences
import com.wiperspace.maas.model.HttpRouteMock
import com.wiperspace.maas.model.LogEntry
import com.wiperspace.maas.model.LogLevel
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
import org.json.JSONArray
import org.json.JSONObject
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
    private val storageManager: MaaSStorageManager,
    val tunnelManager: CloudflareTunnelManager,
    private val logCallback: (LogEntry) -> Unit
) {
    private val scope = CoroutineScope(Dispatchers.IO)
    private val prefs: SharedPreferences = context.getSharedPreferences("maas_services_prefs", Context.MODE_PRIVATE)
    private val _services= MutableStateFlow<List<ServiceItem>>(emptyList())
    val services: StateFlow<List<ServiceItem>> = _services.asStateFlow()

    private val runningSockets = ConcurrentHashMap<String, ServerSocket> ()
    private val runningJobs = ConcurrentHashMap<String, Job> ()
    private val _initiallySavedOnlineIds = mutableSetOf<String>()
    val initiallySavedOnlineIds: Set<String>
        get() = _initiallySavedOnlineIds.toSet()
    var totalRequestsCount: Long =0L
        private set
    var onLaunchWorkload: ((ServiceItem) -> Unit)? = null
    var onStopWorkload: ((ServiceItem) -> Unit)? = null
    var onServiceStarted: ((ServiceItem) -> Unit)? = null
    var onServiceStopped: ((ServiceItem) -> Unit)? = null
    var onTunnelStarted: ((port: Int, serviceName: String, mode: TunnelMode, customDomain: String?) -> Unit)? = null

    init {
        val loaded = loadSavedServices()
        if (loaded != null) {
            _services.value = loaded
        } else {
            seedInitialService()
            _services.value.filter { it.status == ServiceStatus.ONLINE }.forEach {
                _initiallySavedOnlineIds.add(it.id)
            }
            persistServices()
        }
    }

    fun hasActiveSocket(id: String): Boolean {
        return runningSockets.containsKey(id) || runningJobs[id]?.isActive == true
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
        if (updated != _services.value) {
            _services.value = updated
            persistServices()
        }
    }

    private fun persistServices() {
        try {
            val arr = JSONArray()
            _services.value.forEach { s ->
                val routesArr = JSONArray().apply {
                    s.customRoutes.forEach { r ->
                        put(JSONObject().apply {
                            put("path", r.path)
                            put("method", r.method)
                            put("statusCode", r.statusCode)
                            put("responseBody", r.responseBody)
                            put("contentType", r.contentType)
                        })
                    }
                }
                arr.put(JSONObject().apply {
                    put("id", s.id)
                    put("name", s.name)
                    put("description", s.description)
                    put("type", s.type.name)
                    put("status", s.status.name)
                    put("port", s.port)
                    put("domain", s.domain ?: JSONObject.NULL)
                    put("isPublicTunnel", s.isPublicTunnel)
                    put("tunnelUrl", s.tunnelUrl ?: JSONObject.NULL)
                    put("directoryPath", s.directoryPath)
                    put("autoRestart", s.autoRestart)
                    put("createdAt", s.createdAt)
                    put("customRoutes", routesArr)
                })
            }
            prefs.edit().putString("saved_services_json", arr.toString()).apply()
        } catch (_: Exception) {}
    }

    private fun loadSavedServices(): List<ServiceItem>? {
        val raw = prefs.getString("saved_services_json", null) ?: return null
        return try {
            val arr = JSONArray(raw)
            if (arr.length() == 0) return null
            (0 until arr.length()).mapNotNull { i ->
                val obj = arr.optJSONObject(i) ?: return@mapNotNull null
                val port = obj.optInt("port", 0)
                val name = obj.optString("name", "").trim()
                if (port <= 0 || name.isBlank() || port == 41860 || name.contains("aapanel", ignoreCase = true)) {
                    return@mapNotNull null
                }
                val type = try { ServiceType.valueOf(obj.optString("type", ServiceType.CUSTOM.name)) } catch (_: Exception) { ServiceType.CUSTOM }
                val savedStatus = try { ServiceStatus.valueOf(obj.optString("status", ServiceStatus.STOPPED.name)) } catch (_: Exception) { ServiceStatus.STOPPED }
                val id = obj.optString("id", "srv_$port")
                if (savedStatus == ServiceStatus.ONLINE) {
                    _initiallySavedOnlineIds.add(id)
                }
                val effectiveStatus = if (savedStatus == ServiceStatus.ONLINE && isPortListening(port)) {
                    ServiceStatus.ONLINE
                } else {
                    ServiceStatus.STOPPED
                }
                val routes = obj.optJSONArray("customRoutes")?.let { rArr ->
                    (0 until rArr.length()).mapNotNull { j ->
                        val ro = rArr.optJSONObject(j) ?: return@mapNotNull null
                        HttpRouteMock(
                            path = ro.optString("path", "/"),
                            method = ro.optString("method", "GET"),
                            statusCode = ro.optInt("statusCode", 200),
                            responseBody = ro.optString("responseBody", "{\"status\":\"ok\"}"),
                            contentType = ro.optString("contentType", "application/json")
                        )
                    }
                } ?: emptyList()

                ServiceItem(
                    id = id,
                    name = name,
                    description = obj.optString("description", ""),
                    type = type,
                    status = effectiveStatus,
                    port = port,
                    domain = obj.optString("domain", "").takeIf { it.isNotBlank() && it != "null" },
                    isPublicTunnel = obj.optBoolean("isPublicTunnel", false),
                    tunnelUrl = obj.optString("tunnelUrl", "").takeIf { it.isNotBlank() && it != "null" },
                    directoryPath = obj.optString("directoryPath", ""),
                    autoRestart = obj.optBoolean("autoRestart", true),
                    createdAt = obj.optLong("createdAt", System.currentTimeMillis()),
                    customRoutes = routes
                )
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun seedInitialService() {
        val initialList = listOf(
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
                name = "microservice-api",
                description = "Node.js REST API with JSON response",
                type = ServiceType.NODE_API,
                status = ServiceStatus.STOPPED,
                port = 4000,
                domain = null,
                isPublicTunnel = false,
                customRoutes = listOf(
                    HttpRouteMock("/api/v1/health", "GET", 200, "{\"status\":\"healthy\",\"uptime\":\"99.9%\"}"),
                    HttpRouteMock("/api/v1/data", "GET", 200, "{\"node\":\"MaaS-Node-01\", \"workload\":\"active\"}")
                ),

                metrics = ServiceMetrics(requestsCount = 48, uptimeSeconds = 300, memoryUsageMb = 18.5f)
            ),

            ServiceItem(
                id = "srv_main_db",
                name = "sqlite-cluster-db",
                description = "Primary SQLite Database with Users & Deployments tables",
                type = ServiceType.SQLITE_DB,
                status = ServiceStatus.ONLINE,
                port = 5432,
                domain = null,
                isPublicTunnel = false,
                metrics = ServiceMetrics(requestsCount = 112, uptimeSeconds = 640 , memoryUsageMb = 8.1f)
            ),
            ServiceItem(
                id = "srv_redis_cache",
                name = "redis-cache-layer",
                description = "In-memory Key-Value Cache Store",
                type = ServiceType.REDIS_KV,
                status = ServiceStatus.ONLINE,
                port = 6379,
                domain = null,
                isPublicTunnel = false,
                metrics = ServiceMetrics(requestsCount = 205, uptimeSeconds = 640, memoryUsageMb = 6.4f)
            ),
            ServiceItem(
                id = "srv_mariadb_sql",
                name = "mariadb-server",
                description = "MariaDB 10.11 SQL Database (:3306)",
                type = ServiceType.MARIADB_SQL,
                status = ServiceStatus.ONLINE,
                port = 3306,
                domain = null,
                isPublicTunnel = false,
                directoryPath = "/var/lib/mysql",
                metrics = ServiceMetrics(requestsCount = 142, uptimeSeconds = 1200, memoryUsageMb = 48.0f)
            )
        ).filter { it.port != 41860 && !it.name.contains("aapanel", ignoreCase = true) }
        _services.value = initialList
    }

    fun getAllServices(): List<ServiceItem> = _services.value
    fun getRunningCount(): Int = _services.value.count {it.status == ServiceStatus.ONLINE }

    fun startService(id: String) {
        val current = _services.value.find { it.id == id } ?: return
        if (current.status == ServiceStatus.ONLINE) return

        updateServiceStatus(id, ServiceStatus.STARTING)
        onServiceStarted?.invoke(current)
        logCallback(LogEntry(serviceId = id, serviceName = current.name, level = LogLevel.INFO, message = "Starting service ${current.name} on port ${current.port}..."))

        var tunnelUrl: String? = current.tunnelUrl
        if (current.isPublicTunnel) {
            val cfg = tunnelManager.config.value
            val isCustom = cfg.mode == TunnelMode.CUSTOM_DOMAIN &&
                (cfg.customDomain.isNotBlank() || cfg.tunnelToken.isNotBlank())
            onTunnelStarted?.invoke(
                current.port,
                current.name,
                if (isCustom) TunnelMode.CUSTOM_DOMAIN else TunnelMode.QUICK_TUNNEL,
                if (isCustom) cfg.customDomain else null
            )
            tunnelUrl = if (isCustom) {
                tunnelManager.startCustomTunnel(current.port, current.name, logCallback = logCallback)
            } else {
                tunnelManager.startQuickTunnel(current.port, current.name, logCallback = logCallback)
            }
            logCallback(LogEntry(serviceId = id, serviceName = current.name, level = LogLevel.SUCCESS, message = "Cloudflare tunnel initiated -> $tunnelUrl"))
        }
        if (isPortListening(current.port)) {
            updateServiceStatus(id, ServiceStatus.ONLINE, tunnelUrl)
            logCallback(LogEntry(serviceId = id, serviceName = current.name, level = LogLevel.SUCCESS, message = "Service ${current.name} is ONLINE on port ${current.port} (managed container process)"))
            val watchdogJob = scope.launch {
                while (isActive) {
                    kotlinx.coroutines.delay(4000)
                    if (!isPortListening(current.port)) {
                        updateServiceStatus(id, ServiceStatus.STOPPED)
                        logCallback(LogEntry(serviceId = id, serviceName = current.name, level = LogLevel.WARN, message = "Service ${current.name} (:${current.port}) process terminated"))
                        break
                    }
                }
            }
            runningJobs[id] = watchdogJob
            return
        }

        val isManagedDaemon = current.type in listOf(ServiceType.PHP_APP, ServiceType.MARIADB_SQL,
            ServiceType.NODE_API, ServiceType.PYTHON_WORKER) ||
                current.port in listOf(8000, 3306)

        if (isManagedDaemon) {
            onLaunchWorkload?.invoke(current)
            val launchJob = scope.launch {
                var attempts = 0
                while (attempts < 16 && isActive) {
                    kotlinx.coroutines.delay(500)
                    if (isPortListening(current.port)) {
                        updateServiceStatus(id, ServiceStatus.ONLINE, tunnelUrl)
                        logCallback(LogEntry(serviceId = id, serviceName = current.name, level = LogLevel.SUCCESS, message = "Service ${current.name} is ONLINE on port ${current.port}"))
                        while (isActive) {
                            kotlinx.coroutines.delay(4000)
                            if (!isPortListening(current.port)) {
                                updateServiceStatus(id, ServiceStatus.STOPPED)
                                break
                            }
                        }
                        return@launch
                    }
                    attempts++
                }
                if (!isPortListening(current.port)) {
                    updateServiceStatus(id, ServiceStatus.STOPPED)
                    logCallback(LogEntry(serviceId = id, serviceName = current.name, level = LogLevel.WARN, message = "Service ${current.name} did not open port ${current.port}"))
                }
            }
            runningJobs[id] = launchJob
            return
        }

        val job = scope.launch {
            try {
                val serverSocket = ServerSocket(current.port).apply { reuseAddress = true }
                runningSockets[id] = serverSocket
                updateServiceStatus(id, ServiceStatus.ONLINE, tunnelUrl)
                logCallback(LogEntry(serviceId = id, serviceName = current.name, level = LogLevel.SUCCESS, message = "Service ${current.name} is ONLINE on port ${current.port}"))

                while (isActive) {
                    try {
                        val client = serverSocket.accept()
                        launch(Dispatchers.IO) {
                            handleServiceClient(id, current, client)
                        }
                    } catch (e: Exception) {
                        break
                    }
                }
            } catch (e: Exception) {
                if (isPortListening(current.port)) {
                    updateServiceStatus(id, ServiceStatus.ONLINE, tunnelUrl)
                    logCallback(LogEntry(serviceId = id, serviceName = current.name, level = LogLevel.SUCCESS, message = "Service ${current.name} is ONLINE on port ${current.port}"))
                } else {
                    updateServiceStatus(id, ServiceStatus.ERROR)
                    logCallback(LogEntry(serviceId = id, serviceName = current.name, level = LogLevel.ERROR, message = "Failed to bind port ${current.port}: ${e.message}"))
                }
            }
        }
        runningJobs[id] = job
    }

    fun stopService(id: String) {
        val current = _services.value.find { it.id == id } ?: return
        runningJobs[id]?.cancel()
        runningJobs.remove(id)
        try {
            runningSockets[id]?.close()
        } catch (_: Exception) {}
        runningSockets.remove(id)

        onStopWorkload?.invoke(current)
        onServiceStopped?.invoke(current)
        updateServiceStatus(id, ServiceStatus.STOPPED)
        logCallback(LogEntry(serviceId = id, serviceName = current.name, level = LogLevel.WARN, message = "Service ${current.name} stopped."))
    }

    fun restartService(id: String) {
        stopService(id)
        startService(id)
    }

    fun deleteService(id: String) {
        stopService(id)
        _services.value = _services.value.filter { it.id != id }
        persistServices()
        logCallback(LogEntry(serviceId = id, level = LogLevel.SYSTEM, message = "Service $id deleted"))
    }

    fun updateService(
        id: String,
        newName: String,
        newDescription: String,
        newPort: Int,
        newDomain: String? = null
    ) {
        _services.value = _services.value.map { item ->
            if (item.id == id) {
                item.copy(
                    name = newName.trim(),
                    description = newDescription.trim(),
                    port = newPort,
                    domain = newDomain?.trim()?.ifBlank { null } ?: item.domain
                )
            } else {
                item
            }
        }

        persistServices()
        logCallback(LogEntry(serviceId = id, serviceName = newName, level = LogLevel.INFO, message = "Service $id modified: $newName (port : $newPort)"))
    }

    fun deployService(
        name: String,
        type: ServiceType,
        port: Int,
        domain: String?,
        isPublicTunnel: Boolean,
        customCode: String? = null
    ): ServiceItem {
        val id = "srv_" + UUID.randomUUID().toString().substring(0, 8)
        val siteFolder = File(storageManager.sitesDir, name).apply { mkdirs() }

        if (type == ServiceType.STATIC_WEB) {
            val code = customCode ?: """
                <h1> deployed successfully on MaaS mobile !</h1>
            """.trimIndent()
            File(siteFolder, "index.html").writeText(code)
        } else if (type == ServiceType.PHP_APP) {
            val code = customCode ?: """
                <?php
                header('Content-Type: text/html; charset=utf-8');
                ?>
                <!DOCTYPE html>
                <html lang="en">
                <head>
                    <meta charset="UTF-8">
                    <meta name="viewport" content="width=device-width, initial-scale=1.0">
                    <title><?= htmlspecialchars('$name') ?> • MaaS Mobile</title>
                    <style>
                        body { background: #0A0F1D; color: #F1F5F9; font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif; padding: 32px 16px; margin: 0; }
                        .container { max-width: 580px; margin: 0 auto; background: #111827; border: 1px solid #1F2937; border-radius: 12px; padding: 24px; box-shadow: 0 10px 25px rgba(0,0,0,0.5); }
                        h1 { color: #10B981; margin: 8px 0 4px 0; font-size: 22px; font-weight: 700; }
                        .badge { display: inline-block; background: #064E3B; color: #34D399; font-size: 11px; font-weight: bold; padding: 4px 8px; border-radius: 4px; }
                        .card { background: #1F2937; border-radius: 8px; padding: 14px; margin-top: 14px; font-size: 13px; line-height: 1.6; }
                        .mono { font-family: monospace; color: #60A5FA; }
                        .status { font-weight: bold; color: #10B981; }
                    </style>
                </head>
                <body>
                    <div class="container">
                        <div class="badge">PHP <?= phpversion() ?> ACTIVE</div>
                        <h1><?= htmlspecialchars('$name') ?></h1>
                        <p style="color:#94A3B8; margin-top:0;">Hosted natively on MaaS Mobile Ubuntu Cloud (this is ganerated by ai)</p>
                        <div class="card">
                            <div><strong>Server Port:</strong> :<?= ${'$'}_SERVER['SERVER_PORT'] ?></div>
                            <div><strong>MariaDB / MySQL:</strong> <?= extension_loaded('mysqli') || extension_loaded('pdo_mysql') ? '<span class="status">Supported (pdo_mysql)</span>' : '<span style="color:#EF4444;">Not loaded</span>' ?></div>
                            <div><strong>Extensions:</strong> <?= extension_loaded('mbstring') ? 'mbstring ' : '' ?><?= extension_loaded('curl') ? 'curl ' : '' ?><?= extension_loaded('zip') ? 'zip ' : '' ?><?= extension_loaded('xml') ? 'xml' : '' ?></div>
                            <div><strong>Directory:</strong> <span class="mono"><?= __DIR__ ?></span></div>
                        </div>
                    </div>
                </body>
                </html>
            """.trimIndent()
            File(siteFolder, "index.php").writeText(code)
        }

        val item = ServiceItem(
            id = id,
            name = name,
            description = "Deployed ${type.displayName}",
            type = type,
            status = ServiceStatus.STOPPED,
            port = port,
            domain = domain,
            isPublicTunnel = isPublicTunnel,
            directoryPath = siteFolder.absolutePath,
            createdAt = System.currentTimeMillis()
        )

        _services.value = _services.value + item
        persistServices()
        logCallback(LogEntry(serviceId = id, serviceName = name, level = LogLevel.SUCCESS, message = "Provisioned new workload '$name' on port $port"))
        startService(id)
        return item
    }

    private fun handleServiceClient(serviceId: String, service: ServiceItem, socket: Socket) {
        try {
            socket.soTimeout = 8000
            val reader = BufferedReader(InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8))
            val output = socket.getOutputStream()

            val requestLine = reader.readLine() ?: return
            val parts = requestLine.split(" ")
            val uri = if (parts.size >= 2) parts[1] else "/"

            totalRequestsCount++
            incrementRequestMetric(serviceId)

            when (service.type) {
                ServiceType.STATIC_WEB -> {
                    serveStaticFile(service, uri, output)
                }
                ServiceType.NODE_API -> {
                    serveMockApi(service, uri, output)
                }
                else -> {
                    val resp = "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nConnection: close\r\n\r\n{\"service\":\"${service.name}\",\"status\":\"OK\",\"node\":\"Android-Maas\"}"
                    output.write(resp.toByteArray(StandardCharsets.UTF_8))
                }
            }
        } catch (_: Exception) {
        } finally {
            try {
                socket.close()
            } catch (_: Exception) {}
        }
    }

    private fun serveStaticFile(service: ServiceItem, uri: String, out: OutputStream) {
        val siteDir = File(service.directoryPath).canonicalFile
        val cleanPath = uri.substringBefore('?').trimStart('/')
        val safeRelPath = if (cleanPath.isEmpty()) "index.html" else cleanPath
        val file = File(siteDir, safeRelPath).canonicalFile

        if (!file.path.startsWith(siteDir.path + File.separator) && file != siteDir) {
            val forbidden = "HTTP/1.1 403 Forbidden\r\nContent-Type: text/plain\r\nConnection: close\r\n\r\n403 Forbidden: Access Denied"
            out.write(forbidden.toByteArray(StandardCharsets.UTF_8))
            return
        }

        if (file.exists() && !file.isDirectory) {
            val content = file.readBytes()
            val contentType = when (file.extension.lowercase()) {
                "html", "htm" -> "text/html"
                "css" -> "text/css"
                "js" -> "application/javascript"
                "json" -> "application/json"
                "png" -> "image/png"
                "jpg", "jpeg" -> "image/jpeg"
                else -> "text/plain"
            }
            val header =
                "HTTP/1.1 200 OK\r\nContent-Type: $contentType\r\nContent-Length: ${content.size}\r\nAccess-Control-Allow-Origin: *\r\nConnection: close\r\n\r\n"
            out.write(header.toByteArray(StandardCharsets.UTF_8))
            out.write(content)
        } else {
            val notFound = "HTTP/1.1 404 Not Found\r\nContent-Type: text/html\r\nConnection: close\r\n\r\n<h1>404 not found</h1>"
            out.write(notFound.toByteArray(StandardCharsets.UTF_8))
        }
    }

    private fun serveMockApi(service: ServiceItem, uri: String, out: OutputStream) {
        val matchedRoute = service.customRoutes.find { it.path == uri }
        val body = matchedRoute?.responseBody ?: """{"message":"Welcome to ${service.name}","endpoints":["/api/v1/health","/api/v1/data"],"timestamp":${System.currentTimeMillis()}}"""
        val status = matchedRoute?.statusCode ?: 200
        val contentType = matchedRoute?.contentType ?: "application/json"

        val bytes = body.toByteArray(StandardCharsets.UTF_8)
        val header = "HTTP/1.1 $status OK\r\nContent-Type: $contentType\r\nContent-Length: ${bytes.size}\r\nAccess-Control-Allow-Origin: *\r\nConnection: close\r\n\r\n"
        out.write(header.toByteArray(StandardCharsets.UTF_8))
        out.write(bytes)
    }

    private fun updateServiceStatus(id: String, status: ServiceStatus, tunnelUrl: String? = null) {
        _services.value = _services.value.map {
            if (it.id == id) {
                it.copy(
                    status = status,
                    tunnelUrl = if (tunnelUrl != null) tunnelUrl else it.tunnelUrl
                )
            } else it
        }
        persistServices()
    }

    fun updateTunnelUrlForPort(port: Int, tunnelUrl: String?) {
        val validUrl = if (!tunnelUrl.isNullOrBlank() && (tunnelUrl.startsWith("http://") || tunnelUrl.startsWith("https://"))) tunnelUrl else null
        _services.value = _services.value.map {
            if (it.port == port) {
                it.copy(tunnelUrl = validUrl, isPublicTunnel = validUrl != null)
            } else if (validUrl != null && it.tunnelUrl == validUrl) {
                it.copy(tunnelUrl = null, isPublicTunnel = false)
            } else it
        }
        persistServices()
    }

    fun clearAllTunnelUrls(clearPublicFlag: Boolean = true) {
        _services.value = _services.value.map {
            it.copy(
                tunnelUrl = null,
                isPublicTunnel = if (clearPublicFlag) false else it.isPublicTunnel
            )
        }
        persistServices()
    }

    fun updateCustomDomainForPort(port: Int, customDomain: String) {
        _services.value = _services.value.map {
            if (it.port == port) {
                it.copy(domain = customDomain)
            } else it
        }
        persistServices()
    }

    private fun incrementRequestMetric(id: String) {
        _services.value = _services.value.map {
            if (it.id == id) {
                it.copy(metrics = it.metrics.copy(requestsCount = it.metrics.requestsCount + 1))
            } else it
        }
    }

    fun registerCustomPortService(
        name: String = "",
        port: Int,
        description: String = "Ubuntu Service on :$port",
        startTunnelNow: Boolean = true
    ): ServiceItem {
        if (port == 41860 || name.contains("aapanel", ignoreCase = true)) {
            _services.value = _services.value.filter { it.port != 41860 && !it.name.contains("aapanel", ignoreCase = true) }
            return ServiceItem(id = "none", name = "blocked", type = ServiceType.CUSTOM, status = ServiceStatus.STOPPED, port = port)
        }
        val effectiveName = if (name.isNotBlank()) name.trim() else "ubuntu-$port"
        val cleanSubdomain = effectiveName.lowercase()
            .replace("[^a-z0-9-]".toRegex(), "-")
            .replace("-+".toRegex(), "-")
            .trim('-')
            .ifBlank { "srv-$port" }
        val existing = _services.value.find { it.port == port }
        val service = existing?.copy(
            name = if (name.isNotBlank()) effectiveName else existing.name,
            status = ServiceStatus.ONLINE,
            isPublicTunnel = startTunnelNow
        ) ?: ServiceItem(
            id = "srv_ubuntu_$port",
            name = effectiveName,
            description = description,
            type = ServiceType.NODE_API,
            status = ServiceStatus.ONLINE,
            port = port,
            domain = "$cleanSubdomain.maas.internal",
            isPublicTunnel = startTunnelNow,
            metrics = ServiceMetrics(requestsCount = 0, uptimeSeconds = 1, memoryUsageMb = 14.5f)
        )
        if (existing == null) {
            _services.value = _services.value + service
        } else {
            _services.value = _services.value.map { if (it.port == port) service else it }
        }
        persistServices()
        onServiceStarted?.invoke(service)
        logCallback(LogEntry(
            serviceId = service.id,
            serviceName = service.name,
            level = LogLevel.SUCCESS,
            message = "Service registered for port :$port ($effectiveName)"
        ))
        return service
    }
}