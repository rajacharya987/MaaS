package com.wiperspace.maas.viewmodel

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.wiperspace.maas.engine.CloudflareConfig
import com.wiperspace.maas.engine.CloudflareDnsRecord
import com.wiperspace.maas.engine.CloudflareTunnelManager
import com.wiperspace.maas.engine.CloudflareZone
import com.wiperspace.maas.engine.DatabaseCredentials
import com.wiperspace.maas.engine.DirectTermuxSDK
import com.wiperspace.maas.engine.EC2EnvironmentStatus
import com.wiperspace.maas.engine.EmbeddedWebServer
import com.wiperspace.maas.engine.LocalDatabaseManager
import com.wiperspace.maas.engine.MaaSServiceManager
import com.wiperspace.maas.engine.MaaSStorageManager
import com.wiperspace.maas.engine.QueryResult
import com.wiperspace.maas.engine.RedisEntry
import com.wiperspace.maas.engine.StorageItem
import com.wiperspace.maas.engine.SystemMetricsCollector
import com.wiperspace.maas.engine.TermuxBridge
import com.wiperspace.maas.engine.TermuxCommandResult
import com.wiperspace.maas.engine.TermuxSDKState
import com.wiperspace.maas.engine.TunnelInfo
import com.wiperspace.maas.engine.TunnelMode
import com.wiperspace.maas.engine.TunnelStatus
import com.wiperspace.maas.engine.UbuntuContainerManager
import com.wiperspace.maas.engine.UbuntuState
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

class MaaSViewModel(application: Application) : AndroidViewModel(application) {

    val storageManager = MaaSStorageManager(application)
    val tunnelManager = CloudflareTunnelManager(application)
    val metricsCollector = SystemMetricsCollector(application)
    val dbManager = LocalDatabaseManager(application, storageManager)

    val cfConfig: StateFlow<CloudflareConfig> = tunnelManager.config
    val tunnelInfo: StateFlow<TunnelInfo> = tunnelManager.tunnelState
    val managedDnsRecords: StateFlow<List<CloudflareDnsRecord>> = tunnelManager.managedDnsRecords

    private val _logs = MutableStateFlow<List<LogEntry>>(emptyList())
    val logs: StateFlow<List<LogEntry>> = _logs.asStateFlow()

    val directTermuxSDK = DirectTermuxSDK(
        context = application,
        logCallback = { addLog(it) }
    )
    val sdkState: StateFlow<TermuxSDKState> = directTermuxSDK.sdkState

    val ubuntuManager = UbuntuContainerManager(
        context = application,
        directTermuxSDK = directTermuxSDK,
        logCallback = { addLog(it) }
    )
    val ubuntuState: StateFlow<UbuntuState> = ubuntuManager.ubuntuState

    val termuxBridge = TermuxBridge
    val ec2Status: StateFlow<EC2EnvironmentStatus> = TermuxBridge.envStatus

    private val _termuxResult = MutableStateFlow<TermuxCommandResult?>(null)
    val termuxResult: StateFlow<TermuxCommandResult?> = _termuxResult.asStateFlow()

    private val _isTermuxBusy = MutableStateFlow(false)
    val isTermuxBusy: StateFlow<Boolean> = _isTermuxBusy.asStateFlow()

    private val _terminalLines = MutableStateFlow(
        listOf(
            "MaaS Embedded Linux Subsystem [Termux Engine]",
            "Prefix: ${directTermuxSDK.usrDir.absolutePath}",
            "Arch: ${directTermuxSDK.getDeviceArch()} | Standalone Linux Userland",
            "Type shell commands below to execute directly on the phone.",
            ""
        )
    )
    val terminalLines: StateFlow<List<String>> = _terminalLines.asStateFlow()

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

    fun addTerminalTab(): String {
        val newTabId = "tab_ubuntu_${System.currentTimeMillis()}"
        val newTab = TerminalTab(
            id = newTabId,
            title = "Ubuntu #${terminalTabs.size + 1}"
        )
        terminalTabs = terminalTabs + newTab
        activeTerminalTabId = newTabId
        return newTabId
    }

    fun closeTerminalTab(tabId: String) {
        val tab = terminalTabs.find { it.id == tabId }
        tab?.session?.finishIfRunning()
        val remaining = terminalTabs.filter { it.id != tabId }
        if (remaining.isNotEmpty()) {
            terminalTabs = remaining
            if (activeTerminalTabId == tabId) {
                activeTerminalTabId = remaining.last().id
            }
        }
    }

    fun restartTerminalSession(tabId: String) {
        val tab = terminalTabs.find { it.id == tabId }
        tab?.session?.finishIfRunning()
        terminalTabs = terminalTabs.map {
            if (it.id == tabId) it.copy(session = null, sessionKey = it.sessionKey + 1) else it
        }
    }

    private val _isTerminalExecuting = MutableStateFlow(false)
    val isTerminalExecuting: StateFlow<Boolean> = _isTerminalExecuting.asStateFlow()

    private val _metrics = MutableStateFlow(SystemMetrics())
    val metrics: StateFlow<SystemMetrics> = _metrics.asStateFlow()

    private val _isDaemonRunning = MutableStateFlow(true)
    val isDaemonRunning: StateFlow<Boolean> = _isDaemonRunning.asStateFlow()

    private val _lastSqlResult = MutableStateFlow<QueryResult?>(null)
    val lastSqlResult: StateFlow<QueryResult?> = _lastSqlResult.asStateFlow()

    private val _redisEntries = MutableStateFlow<List<RedisEntry>>(emptyList())
    val redisEntries: StateFlow<List<RedisEntry>> = _redisEntries.asStateFlow()

    private val _storageItems = MutableStateFlow<List<StorageItem>>(emptyList())
    val storageItems: StateFlow<List<StorageItem>> = _storageItems.asStateFlow()

    val serviceManager: MaaSServiceManager = MaaSServiceManager(
        context = application,
        storageManager = storageManager,
        tunnelManager = tunnelManager,
        logCallback = { addLog(it) }
    )
    val services: StateFlow<List<ServiceItem>> = serviceManager.services

    val embeddedWebServer = EmbeddedWebServer(
        port = 8080,
        serviceManager = serviceManager,
        metricsCollector = metricsCollector,
        dbManager = dbManager,
        storageManager = storageManager,
        logCallback = { addLog(it) }
    )

    private val _containerProcesses = MutableStateFlow<List<ContainerProcess>>(emptyList())
    val containerProcesses: StateFlow<List<ContainerProcess>> = _containerProcesses.asStateFlow()

    init {
        addLog(LogEntry(level = LogLevel.SYSTEM, message = "MaaS Cloud Control Plane initializing..."))
        serviceManager.onLaunchWorkload = { service -> launchWorkloadProcess(service) }
        serviceManager.onStopWorkload = { service -> stopWorkloadProcess(service) }

        cleanDumpFiles()
        startMetricsLoop()
        startProcessMonitoringLoop()

        viewModelScope.launch(Dispatchers.IO) {
            embeddedWebServer.start()
            refreshRedis()
            refreshStorage()
        }

        viewModelScope.launch {
            delay(350)
            startDaemon()
        }

        viewModelScope.launch {
            TermuxBridge.checkLocalEnvironment(getApplication())
            TermuxBridge.commandResults.collect { res ->
                _termuxResult.value = res
                _isTermuxBusy.value = false
                val text = when {
                    res.stdout.isNotBlank() -> res.stdout
                    res.stderr.isNotBlank() -> "STDERR: ${res.stderr}"
                    res.errmsg.isNotBlank() -> "ERR: ${res.errmsg}"
                    else -> "Exit code: ${res.exitCode}"
                }
                addLog(
                    LogEntry(
                        level = if (res.exitCode == 0) LogLevel.SUCCESS else LogLevel.ERROR,
                        message = text
                    )
                )
            }
        }

        viewModelScope.launch {
            tunnelManager.tunnelState.collect { info ->
                val isConn = info.status == TunnelStatus.CONNECTED && !info.publicUrl.isNullOrBlank()
                _metrics.value = _metrics.value.copy(
                    tunnelConnected = isConn,
                    tunnelPublicUrl = if (isConn) info.publicUrl else null
                )

                val port = if (info.targetPort > 0) {
                    info.targetPort
                } else {
                    services.value.firstOrNull { it.status == ServiceStatus.ONLINE }?.port ?: 3000
                }
                if (isConn) {
                    serviceManager.updateTunnelUrlForPort(port, info.publicUrl)
                } else if (info.status == TunnelStatus.DISCONNECTED || info.status == TunnelStatus.ERROR) {
                    serviceManager.clearAllTunnelUrls()
                }
            }
        }

        viewModelScope.launch(Dispatchers.IO) {
            delay(2500)
            try {
                val hasMariaDbScript = File(ubuntuManager.ubuntuDir, "root/start_mariadb.sh").exists()
                if (hasMariaDbScript && !serviceManager.isPortListening(3306)) {
                    addLog(LogEntry(level = LogLevel.INFO, message = "Autostarting MariaDB 10.11 SQL engine..."))
                    serviceManager.startService("srv_mariadb_sql")
                }
                serviceManager.syncRunningServices()
                refreshContainerProcessesSync()
            } catch (_: Exception) {}
        }
    }

    fun refreshContainerProcesses() {
        viewModelScope.launch(Dispatchers.IO) {
            refreshContainerProcessesSync()
        }
    }

    private fun refreshContainerProcessesSync() {
        val list = fetchActiveProcesses()
        if (list != _containerProcesses.value) {
            _containerProcesses.value = list
        }
    }

    fun cleanDumpFiles(onComplete: ((Int) -> Unit)? = null) {
        viewModelScope.launch(Dispatchers.IO) {
            var count = 0
            try {
                val rootDir = File(ubuntuManager.ubuntuDir, "root")
                if (rootDir.exists()) {
                    rootDir.listFiles()?.forEach { file ->
                        val n = file.name
                        if ((n.endsWith(".py") || n.endsWith(".sql") || n.endsWith(".zip") ||
                                (n.endsWith(".sh") && n != "start_mariadb.sh") ||
                                n == "init_db" || n == "temp-repo") && file.exists()
                        ) {
                            if (file.deleteRecursively()) count++
                        }
                    }
                }

                val tmpDir = File(ubuntuManager.ubuntuDir, "tmp")
                if (tmpDir.exists()) {
                    tmpDir.listFiles()?.forEach { file ->
                        val n = file.name
                        if (n.endsWith(".sh") || n.endsWith(".log") || n.endsWith(".pl") || n.endsWith(".deb") ||
                            n.startsWith("aapanel") || n.startsWith("bmac") || n.startsWith("apt-dpkg") ||
                            n.startsWith("pip-") || n.startsWith("show_pip")
                        ) {
                            if (file.deleteRecursively()) count++
                        }
                    }
                }
            } catch (_: Exception) {}
            if (count > 0) {
                addLog(LogEntry(level = LogLevel.INFO, message = "Purged $count dump and temporary file(s)"))
            }
            withContext(Dispatchers.Main) {
                onComplete?.invoke(count)
            }
        }
    }

    fun killProcess(pid: Int, onComplete: ((Boolean) -> Unit)? = null) {
        viewModelScope.launch(Dispatchers.IO) {
            val myPid = android.os.Process.myPid()
            if (pid == myPid) {
                withContext(Dispatchers.Main) { onComplete?.invoke(false) }
                return@launch
            }
            val success = terminatePid(pid)
            addLog(
                LogEntry(
                    level = if (success) LogLevel.WARN else LogLevel.ERROR,
                    message = "Process kill signal sent to PID $pid (success=$success)"
                )
            )
            delay(300)
            refreshContainerProcessesSync()
            serviceManager.syncRunningServices()
            withContext(Dispatchers.Main) {
                onComplete?.invoke(success)
            }
        }
    }

    fun killAllWorkloads(onComplete: ((Int) -> Unit)? = null) {
        viewModelScope.launch(Dispatchers.IO) {
            val myPid = android.os.Process.myPid()
            val list = _containerProcesses.value.filter { it.isKillable && it.pid != myPid }
            var killed = 0
            list.forEach {
                if (terminatePid(it.pid)) killed++
            }
            addLog(LogEntry(level = LogLevel.WARN, message = "Terminated $killed container workload process(es)"))
            delay(400)
            refreshContainerProcessesSync()
            serviceManager.syncRunningServices()
            withContext(Dispatchers.Main) {
                onComplete?.invoke(killed)
            }
        }
    }

    private fun terminatePid(pid: Int): Boolean {
        val childPids = _containerProcesses.value.filter { it.ppid == pid }.map { it.pid }
        childPids.forEach { cPid ->
            try {
                android.os.Process.sendSignal(cPid, android.os.Process.SIGNAL_KILL)
            } catch (_: Exception) {
                try {
                    ProcessBuilder("kill", "-9", cPid.toString()).start().waitFor()
                } catch (_: Exception) {}
            }
        }
        return try {
            android.os.Process.sendSignal(pid, android.os.Process.SIGNAL_KILL)
            true
        } catch (_: Exception) {
            try {
                val p = ProcessBuilder("kill", "-9", pid.toString()).start()
                p.waitFor() == 0
            } catch (_: Exception) {
                false
            }
        }
    }

    private fun startProcessMonitoringLoop() {
        viewModelScope.launch(Dispatchers.IO) {
            while (isActive) {
                delay(6000)
                try {
                    refreshContainerProcessesSync()
                } catch (_: Exception) {}
            }
        }
    }

    private fun fetchActiveProcesses(): List<ContainerProcess> {
        val myPid = android.os.Process.myPid()
        val result = mutableListOf<ContainerProcess>()
        try {
            val proc = ProcessBuilder("sh", "-c", "ps -ef").start()
            val lines = proc.inputStream.bufferedReader().readLines()
            proc.waitFor()
            for (line in lines) {
                val trimmed = line.trim()
                if (trimmed.isEmpty() || trimmed.startsWith("UID")) continue
                val tokens = trimmed.split(Regex("\\s+"))
                if (tokens.size >= 8) {
                    val pid = tokens[1].toIntOrNull() ?: continue
                    val ppid = tokens[2].toIntOrNull() ?: 0
                    val time = tokens[6]
                    val cmd = tokens.subList(7, tokens.size).joinToString(" ")
                    if (cmd.startsWith("ps ") || cmd == "ps" || cmd.startsWith("sh -c ps")) continue

                    val (name, port) = parseProcessNameAndPort(cmd)
                    val isKillable = pid != myPid && name != "MaaS Mobile (Core App)"
                    result.add(
                        ContainerProcess(
                            pid = pid,
                            ppid = ppid,
                            name = name,
                            command = cmd,
                            port = port,
                            cpuTime = time,
                            isKillable = isKillable
                        )
                    )
                }
            }
        } catch (_: Exception) {}

        return result.sortedWith(
            compareBy<ContainerProcess> { if (it.port != null) 0 else 1 }
                .thenBy { if (it.isKillable) 0 else 1 }
                .thenBy { it.pid }
        )
    }

    private fun parseProcessNameAndPort(cmd: String): Pair<String, Int?> {
        return when {
            cmd.contains("php -S") -> {
                val port = Regex(""":(\d{2,5})""").find(cmd)?.groupValues?.get(1)?.toIntOrNull()
                Pair("PHP Web Server", port)
            }
            cmd.contains("mariadbd") || cmd.contains("mysqld") -> {
                val port = Regex("""--port=(\d+)""").find(cmd)?.groupValues?.get(1)?.toIntOrNull() ?: 3306
                Pair("MariaDB SQL Server", port)
            }
            cmd.contains("cloudflared") -> {
                val port = Regex("""127\.0\.0\.1:(\d+)""").find(cmd)?.groupValues?.get(1)?.toIntOrNull()
                Pair("Cloudflare Tunnel Daemon", port)
            }
            cmd.contains("node") -> {
                val port = Regex(""":(\d{2,5})""").find(cmd)?.groupValues?.get(1)?.toIntOrNull()
                Pair("Node.js API", port)
            }
            cmd.contains("python") -> {
                Pair("Python Worker", null)
            }
            cmd.contains("proot") -> {
                when {
                    cmd.contains("start_mariadb.sh") -> Pair("PRoot: MariaDB", 3306)
                    cmd.contains("--login") -> Pair("Ubuntu Container (Shell)", null)
                    else -> Pair("Ubuntu PRoot Guest", null)
                }
            }
            cmd.contains("bash") || cmd.contains("sh") -> {
                Pair("Terminal Shell", null)
            }
            cmd == "com.wiperspace.maas" || cmd.startsWith("com.wiperspace.maas ") -> {
                Pair("MaaS Mobile (Core App)", null)
            }
            else -> {
                val base = cmd.substringBefore(" ").substringAfterLast("/")
                Pair(if (base.isNotBlank()) base else "Container Daemon", null)
            }
        }
    }

    @Synchronized
    private fun addLog(entry: LogEntry) {
        android.util.Log.d("MaaS", "[${entry.level}] ${entry.message}")
        val current = _logs.value.toMutableList()
        if (current.size > 200) current.removeAt(0)
        current.add(entry)
        _logs.value = current
    }

    fun startDaemon() {
        _isDaemonRunning.value = true
        try {
            MaaSDaemonService.start(getApplication())
            addLog(LogEntry(level = LogLevel.SUCCESS, message = "MaaS 24/7 Cloud Daemon active with partial wake-lock"))
        } catch (e: Exception) {
            _isDaemonRunning.value = false
            addLog(LogEntry(level = LogLevel.WARN, message = "Background daemon deferred: ${e.message}"))
        }
    }

    fun stopDaemon() {
        _isDaemonRunning.value = false
        MaaSDaemonService.stop(getApplication())
        addLog(LogEntry(level = LogLevel.WARN, message = "MaaS Daemon halted. Hosted workloads may sleep when device locks."))
    }

    fun toggleDaemon() {
        if (_isDaemonRunning.value) stopDaemon() else startDaemon()
    }

    fun startService(id: String) {
        serviceManager.startService(id)
    }

    fun stopService(id: String) {
        serviceManager.stopService(id)
    }

    fun restartService(id: String) {
        serviceManager.restartService(id)
    }

    fun deleteService(id: String) {
        serviceManager.deleteService(id)
    }

    fun updateService(
        id: String,
        newName: String,
        newDescription: String,
        newPort: Int,
        newDomain: String? = null
    ) {
        serviceManager.updateService(id, newName, newDescription, newPort, newDomain)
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

    private fun dispatchTermuxBridgeCommand(command: String): Boolean {
        if (!TermuxBridge.isTermuxInstalled(getApplication())) return false
        _isTermuxBusy.value = true
        val dispatched = TermuxBridge.executeCommand(
            context = getApplication(),
            commandPath = "/data/data/com.termux/files/usr/bin/bash",
            args = arrayOf("-c", command)
        )
        if (!dispatched) {
            _isTermuxBusy.value = false
        }
        return dispatched
    }

    fun deployService(
        name: String,
        type: ServiceType,
        port: Int,
        domain: String?,
        isPublicTunnel: Boolean,
        customCode: String? = null
    ) {
        val item = serviceManager.deployService(name, type, port, domain, isPublicTunnel, customCode)
        refreshStorage()
        if (type == ServiceType.PHP_APP) {
            launchWorkloadProcess(item)
        } else if (type == ServiceType.NODE_API) {
            val siteDir = File(storageManager.sitesDir, name)
            val serverJs = File(siteDir, "server.js")
            if (!serverJs.exists()) {
                serverJs.writeText(
                    """
                    const http = require('http');
                    const server = http.createServer((req, res) => {
                        res.writeHead(200, {'Content-Type': 'application/json'});
                        res.end(JSON.stringify({service: '$name', port: $port, engine: 'Node.js on Termux Subsystem', timestamp: Date.now()}));
                    });
                    server.listen($port, () => console.log('Node.js server running on port $port'));
                    """.trimIndent()
                )
            }
            directTermuxSDK.execute("node \"${serverJs.absolutePath}\"")
            dispatchTermuxBridgeCommand("nohup node \"${serverJs.absolutePath}\" > node_${port}.log 2>&1 & echo 'Node server started on port $port (PID: \$!)'")
        } else if (type == ServiceType.PYTHON_WORKER) {
            val siteDir = File(storageManager.sitesDir, name)
            val appPy = File(siteDir, "app.py")
            if (!appPy.exists()) {
                appPy.writeText(
                    """
                    import http.server
                    import socketserver
                    import json
                    import time

                    PORT = $port
                    class Handler(http.server.SimpleHTTPRequestHandler):
                        def do_GET(self):
                            self.send_response(200)
                            self.send_header('Content-type', 'application/json')
                            self.end_headers()
                            self.wfile.write(json.dumps({'service': '$name', 'port': PORT, 'engine': 'Python 3 on Termux Subsystem', 'time': time.time()}).encode())

                    with socketserver.TCPServer(("", PORT), Handler) as httpd:
                        print(f"Serving Python worker at port {PORT}")
                        httpd.serve_forever()
                    """.trimIndent()
                )
            }
            directTermuxSDK.execute("python3 \"${appPy.absolutePath}\"")
            dispatchTermuxBridgeCommand("nohup python3 \"${appPy.absolutePath}\" > python_${port}.log 2>&1 & echo 'Python server started on port $port (PID: \$!)'")
        }
    }

    fun executeShell(cmd: String) {
        val trimmed = cmd.trim()
        if (trimmed.isEmpty()) return

        if (trimmed == "clear" || trimmed == "cls") {
            clearTerminal()
            return
        }

        _isTerminalExecuting.value = true
        val current = _terminalLines.value.toMutableList()
        current.add("$ $trimmed")
        _terminalLines.value = current

        directTermuxSDK.execute(
            command = trimmed,
            onOutputLine = { line ->
                val list = _terminalLines.value.toMutableList()
                list.add(line)
                if (list.size > 600) list.removeAt(0)
                _terminalLines.value = list
            },
            onComplete = { exitCode, _ ->
                _isTerminalExecuting.value = false
                val list = _terminalLines.value.toMutableList()
                list.add("[Process completed: exit code $exitCode]")
                list.add("")
                if (list.size > 600) list.removeAt(0)
                _terminalLines.value = list
                addLog(LogEntry(level = if (exitCode == 0) LogLevel.SUCCESS else LogLevel.WARN, message = "Executed: '$trimmed' (code $exitCode)"))
            }
        )

        dispatchTermuxBridgeCommand(trimmed)
    }

    fun clearTerminal() {
        _terminalLines.value = listOf(
            "MaaS Embedded Linux Subsystem [Termux Engine]",
            "Prefix: ${directTermuxSDK.usrDir.absolutePath}",
            ""
        )
    }

    fun installTermuxBootstrap() {
        directTermuxSDK.downloadAndInstallBootstrap()
    }

    fun installCloudflared() {
        viewModelScope.launch(Dispatchers.IO) {
            directTermuxSDK.installCloudflaredSync()
        }
    }

    fun bootstrapEC2() {
        viewModelScope.launch(Dispatchers.IO) {
            val rootfsOk = directTermuxSDK.downloadAndInstallBootstrapSync()
            directTermuxSDK.installCloudflaredSync()
            if (rootfsOk || directTermuxSDK.isBootstrapped()) {
                TermuxBridge.checkLocalEnvironment(getApplication())
                dispatchTermuxBridgeCommand("pkg update -y && pkg install -y nodejs python git cloudflared curl jq")
            }
        }
    }

    fun refreshEC2Status() {
        directTermuxSDK.refreshState()
        viewModelScope.launch {
            TermuxBridge.checkLocalEnvironment(getApplication())
        }
        ubuntuManager.refreshState()
    }

    fun installUbuntu(onFinished: (Boolean) -> Unit = {}) {
        ubuntuManager.installUbuntu(onFinished)
    }

    fun refreshUbuntuState() {
        ubuntuManager.refreshState()
    }

    fun getUbuntuShellPath(): String {
        return ubuntuManager.getUbuntuShellPath()
    }

    fun restartUbuntuMachine(onComplete: () -> Unit = {}) {
        viewModelScope.launch(Dispatchers.IO) {
            addLog(LogEntry(level = LogLevel.WARN, message = "Triggering Ubuntu Machine restart & lock purge..."))
            terminalTabs.forEach { tab ->
                try {
                    tab.session?.finishIfRunning()
                } catch (_: Exception) {}
            }
            ubuntuManager.restartContainer {
                viewModelScope.launch(Dispatchers.Main) {
                    terminalTabs = terminalTabs.map {
                        it.copy(session = null, sessionKey = it.sessionKey + 1)
                    }
                    onComplete()
                }
            }
        }
    }

    fun isUbuntuInstalled(): Boolean {
        return ubuntuManager.isUbuntuInstalled()
    }

    fun hasCloudflaredBinary(): Boolean {
        return directTermuxSDK.sdkState.value.hasCloudflared ||
            (File(directTermuxSDK.binDir, "cloudflared-real").exists() && File(directTermuxSDK.binDir, "cloudflared-real").length() > 500_000) ||
            (File(directTermuxSDK.binDir, "cloudflared").exists() && File(directTermuxSDK.binDir, "cloudflared").length() > 500_000) ||
            (File(ubuntuManager.ubuntuDir, "usr/local/bin/cloudflared").exists() && File(ubuntuManager.ubuntuDir, "usr/local/bin/cloudflared").length() > 500_000)
    }

    fun getConnectedZones(): List<CloudflareZone> {
        return tunnelManager.getAvailableZones()
    }

    fun updateCloudflareConfig(newConfig: CloudflareConfig) {
        tunnelManager.updateConfig(newConfig)
        addLog(LogEntry(level = LogLevel.INFO, message = "Cloudflare configuration updated (mode: ${newConfig.mode})"))
    }

    fun verifyCloudflareToken(token: String, onResult: (Boolean, String) -> Unit) {
        tunnelManager.verifyCloudflareToken(token, onResult)
    }

    fun startCloudflareTunnel(targetPort: Int? = null, serviceName: String? = null) {
        val effectivePort = targetPort ?: services.value.firstOrNull {
            it.status == ServiceStatus.ONLINE && (it.type == ServiceType.STATIC_WEB || it.type == ServiceType.NODE_API || it.port == 8080 || it.port == 3000)
        }?.port ?: 8080
        val effectiveName = serviceName ?: services.value.firstOrNull { it.port == effectivePort }?.name ?: "Web Engine"
        val cfg = tunnelManager.config.value
        val url = if (cfg.mode == TunnelMode.CUSTOM_DOMAIN &&
            (cfg.customDomain.isNotBlank() || cfg.tunnelToken.isNotBlank())
        ) {
            tunnelManager.startCustomTunnel(effectivePort, effectiveName, directTermuxSDK) { addLog(it) }
        } else {
            tunnelManager.startQuickTunnel(effectivePort, effectiveName, directTermuxSDK) { addLog(it) }
        }
        serviceManager.updateTunnelUrlForPort(effectivePort, url)
        addLog(LogEntry(level = LogLevel.SUCCESS, message = "Cloudflare tunnel initiated for $effectiveName (:$effectivePort): $url"))
    }

    /**
     * Starts a Cloudflare Quick Tunnel specifically for a given service port (*.trycloudflare.com).
     */
    fun startQuickTunnelForPort(targetPort: Int, serviceName: String? = null): String {
        val effectiveName = serviceName ?: services.value.firstOrNull { it.port == targetPort }?.name ?: "service-$targetPort"
        val url = tunnelManager.startQuickTunnel(targetPort, effectiveName, directTermuxSDK) { addLog(it) }
        serviceManager.updateTunnelUrlForPort(targetPort, url)
        addLog(LogEntry(level = LogLevel.SUCCESS, message = "Quick Tunnel initiated for $effectiveName (:$targetPort): $url"))
        return url
    }

    /**
     * Starts a Cloudflare Custom Domain tunnel specifically for a given service port.
     */
    fun startCustomTunnelForPort(targetPort: Int, serviceName: String? = null, domain: String? = null): String {
        val effectiveName = serviceName ?: services.value.firstOrNull { it.port == targetPort }?.name ?: "service-$targetPort"
        if (!domain.isNullOrBlank()) {
            serviceManager.updateCustomDomainForPort(targetPort, domain)
        }
        val url = tunnelManager.startCustomTunnel(targetPort, effectiveName, directTermuxSDK) { addLog(it) }
        val liveUrl = if (!domain.isNullOrBlank()) "https://$domain" else url
        serviceManager.updateTunnelUrlForPort(targetPort, liveUrl)
        addLog(LogEntry(level = LogLevel.SUCCESS, message = "Custom Domain Tunnel initiated for $effectiveName (:$targetPort): $liveUrl"))
        return liveUrl
    }

    /**
     * Registers any detected or custom Ubuntu localhost port as an active service
     * and automatically starts a Cloudflare tunnel directly to it.
     */
    fun addPortToServicesAndTunnel(port: Int, name: String? = null): ServiceItem {
        val effectiveName = if (!name.isNullOrBlank()) name.trim() else "ubuntu-$port"
        val service = serviceManager.registerCustomPortService(
            name = effectiveName,
            port = port,
            description = "Ubuntu script running on :$port",
            startTunnelNow = false
        )
        startCloudflareTunnel(targetPort = port, serviceName = effectiveName)
        return service
    }

    fun stopCloudflareTunnel() {
        tunnelManager.stopTunnel(directTermuxSDK) { addLog(it) }
        serviceManager.clearAllTunnelUrls()
        addLog(LogEntry(level = LogLevel.INFO, message = "Cloudflare tunnel stopped"))
    }

    fun refreshCloudflareZones(onResult: (Boolean, List<CloudflareZone>, String) -> Unit) {
        tunnelManager.refreshZones(onResult)
    }

    fun fetchDnsRecordsForZone(zoneId: String, onResult: (Boolean, List<CloudflareDnsRecord>, String) -> Unit) {
        tunnelManager.fetchDnsRecords(zoneId, onResult)
    }

    fun fetchDnsRecordsForDomain(domainName: String, onResult: (Boolean, List<CloudflareDnsRecord>, String) -> Unit) {
        tunnelManager.fetchDnsRecordsForDomain(domainName, onResult)
    }

    fun deployCustomDomainTunnel(
        zone: CloudflareZone,
        subdomain: String,
        targetPort: Int,
        serviceName: String? = null,
        onProgress: (String) -> Unit = {},
        onComplete: (Boolean, String?, String) -> Unit
    ) {
        tunnelManager.deployCustomDomainTunnel(
            zone = zone,
            subdomain = subdomain,
            targetPort = targetPort,
            serviceName = serviceName,
            directTermuxSDK = directTermuxSDK,
            logCallback = { addLog(it) },
            onProgress = onProgress,
            onComplete = { success, liveUrl, msg ->
                if (success && liveUrl != null) {
                    serviceManager.updateCustomDomainForPort(targetPort, liveUrl.removePrefix("https://"))
                    serviceManager.updateTunnelUrlForPort(targetPort, liveUrl)
                    addLog(LogEntry(level = LogLevel.SUCCESS, message = "Custom domain deployed & active: $liveUrl (Port :$targetPort)"))
                } else {
                    addLog(LogEntry(level = LogLevel.ERROR, message = "Custom domain deploy failed: $msg"))
                }
                onComplete(success, liveUrl, msg)
            }
        )
    }

    fun configureCloudflareSubdomain(
        zone: CloudflareZone,
        subdomain: String,
        recordType: String,
        targetPort: Int,
        serviceName: String?,
        proxied: Boolean,
        txtContent: String? = null,
        onComplete: (Boolean, String, String?) -> Unit
    ) {
        val cleanSub = subdomain.trim().lowercase().removePrefix(".").removeSuffix(".")
        val fullDomain = if (cleanSub.isEmpty() || cleanSub == "@") zone.name else "$cleanSub.${zone.name}"

        if (recordType.uppercase() == "TXT") {
            val content = txtContent?.trim() ?: "v=maas-mobile-verify"
            val record = CloudflareDnsRecord(
                zoneId = zone.id,
                zoneName = zone.name,
                type = "TXT",
                name = fullDomain,
                content = content,
                proxied = false,
                ttl = 1,
                comment = "Managed by MaaS Mobile",
                targetPort = targetPort,
                serviceName = serviceName
            )
            tunnelManager.createOrUpdateDnsRecord(zone.id, record) { success, _, msg ->
                if (success) {
                    addLog(LogEntry(level = LogLevel.SUCCESS, message = "Created Cloudflare TXT record: $fullDomain -> $content"))
                    onComplete(true, "Cloudflare TXT record created for $fullDomain", null)
                } else {
                    addLog(LogEntry(level = LogLevel.ERROR, message = "Failed to create Cloudflare TXT record: $msg"))
                    onComplete(false, msg, null)
                }
            }
            return
        }

        // CNAME record
        val currentTunnelUrl = tunnelManager.tunnelState.value.publicUrl
        val cnameTarget = if (!currentTunnelUrl.isNullOrBlank()) {
            currentTunnelUrl.removePrefix("https://").removePrefix("http://").substringBefore("/")
        } else {
            "tunnel.trycloudflare.com"
        }

        val record = CloudflareDnsRecord(
            zoneId = zone.id,
            zoneName = zone.name,
            type = "CNAME",
            name = fullDomain,
            content = cnameTarget,
            proxied = proxied,
            ttl = 1,
            comment = "Managed by MaaS Mobile",
            targetPort = targetPort,
            serviceName = serviceName
        )

        tunnelManager.createOrUpdateDnsRecord(zone.id, record) { success, _, msg ->
            if (success) {
                val liveUrl = "https://$fullDomain"
                serviceManager.updateCustomDomainForPort(targetPort, fullDomain)
                serviceManager.updateTunnelUrlForPort(targetPort, liveUrl)
                startCloudflareTunnel(targetPort = targetPort, serviceName = serviceName ?: fullDomain)
                addLog(LogEntry(level = LogLevel.SUCCESS, message = "Cloudflare CNAME active: $fullDomain -> $cnameTarget (Proxied: $proxied)"))
                onComplete(true, "Custom subdomain $fullDomain is now live on Cloudflare!", liveUrl)
            } else {
                addLog(LogEntry(level = LogLevel.ERROR, message = "Cloudflare DNS Error: $msg"))
                onComplete(false, msg, null)
            }
        }
    }

    fun deleteDnsRecord(zoneId: String, recordId: String, onResult: (Boolean, String) -> Unit) {
        tunnelManager.deleteDnsRecord(zoneId, recordId) { success, msg ->
            if (success) {
                addLog(LogEntry(level = LogLevel.INFO, message = "Cloudflare DNS record deleted"))
            } else {
                addLog(LogEntry(level = LogLevel.WARN, message = "Failed to delete Cloudflare DNS record: $msg"))
            }
            onResult(success, msg)
        }
    }

    fun getDatabaseCredentials(): DatabaseCredentials = dbManager.getDatabaseCredentials()

    fun regenerateDatabasePassword(): String {
        val pwd = dbManager.regenerateDatabasePassword()
        addLog(LogEntry(level = LogLevel.WARN, message = "Database secret token regenerated"))
        return pwd
    }

    fun getDbSnippet(type: String): String {
        val base = tunnelManager.tunnelState.value.publicUrl ?: "http://${metrics.value.localIpAddress}:8080"
        return when (type.lowercase()) {
            "php" -> dbManager.getPhpCurlSnippet(base)
            "python" -> dbManager.getPythonSnippet(base)
            else -> dbManager.getCurlSnippet(base)
        }
    }

    fun executeSql(sql: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val result = dbManager.executeSql("main.db", sql)
            _lastSqlResult.value = result
            if (result.success) {
                addLog(LogEntry(level = LogLevel.SUCCESS, message = "SQL query executed in ${result.executionTimeMs}ms (${result.affectedRows} rows)"))
            } else {
                addLog(LogEntry(level = LogLevel.ERROR, message = "SQL Error: ${result.errorMessage}"))
            }
        }
    }

    fun refreshRedis() {
        _redisEntries.value = dbManager.redisGetAll()
    }

    fun setRedisKey(key: String, value: String, ttlSec: Long = 0) {
        dbManager.redisSet(key, value, ttlSec)
        refreshRedis()
        addLog(LogEntry(level = LogLevel.INFO, message = "Redis SET '$key' = '$value'"))
    }

    fun deleteRedisKey(key: String) {
        dbManager.redisDelete(key)
        refreshRedis()
        addLog(LogEntry(level = LogLevel.INFO, message = "Redis DEL '$key'"))
    }

    fun refreshStorage() {
        viewModelScope.launch(Dispatchers.IO) {
            _storageItems.value = storageManager.listDirectory(storageManager.sitesDir)
        }
    }

    fun createBackup(): String {
        val file = storageManager.createBackupSnapshot()
        addLog(LogEntry(level = LogLevel.SUCCESS, message = "Snapshot backup created: ${file.name} (${file.length() / 1024} KB)"))
        return file.name
    }

    /**
     * Unpacks a ZIP archive into a destination directory (e.g. for static websites).
     */
    fun extractZipToFolder(zipUri: android.net.Uri, destinationDir: File, context: android.content.Context): Int {
        var count = 0
        try {
            destinationDir.mkdirs()
            destinationDir.setReadable(true, true)
            destinationDir.setWritable(true, true)
            val inputStream = context.contentResolver.openInputStream(zipUri) ?: return 0
            java.util.zip.ZipInputStream(inputStream).use { zis ->
                var entry: java.util.zip.ZipEntry?
                val buffer = ByteArray(8192)
                while (zis.nextEntry.also { entry = it } != null) {
                    val entryName = entry!!.name
                    val target = File(destinationDir, entryName).canonicalFile
                    if (!target.path.startsWith(destinationDir.canonicalPath + File.separator) && target != destinationDir) {
                        zis.closeEntry()
                        continue
                    }
                    if (entry!!.isDirectory) {
                        target.mkdirs()
                        target.setReadable(true, true)
                        target.setWritable(true, true)
                    } else {
                        target.parentFile?.let { p ->
                            p.mkdirs()
                            p.setReadable(true, true)
                            p.setWritable(true, true)
                        }
                        FileOutputStream(target).use { fos ->
                            var len: Int
                            while (zis.read(buffer).also { len = it } > 0) {
                                fos.write(buffer, 0, len)
                            }
                        }
                        target.setReadable(true, true)
                        target.setWritable(true, true)
                        count++
                    }
                    zis.closeEntry()
                }
            }
            refreshStorage()
            addLog(LogEntry(level = LogLevel.SUCCESS, message = "Extracted $count files into Termux at ~/sites/${destinationDir.name}"))
        } catch (e: Exception) {
            addLog(LogEntry(level = LogLevel.ERROR, message = "Failed to extract ZIP: ${e.message}"))
        }
        return count
    }

    /**
     * Copies a single file from a Uri into the destination folder.
     */
    fun copyFileToFolder(fileUri: android.net.Uri, destinationDir: File, context: android.content.Context): String? {
        try {
            destinationDir.mkdirs()
            destinationDir.setReadable(true, true)
            destinationDir.setWritable(true, true)
            var rawFileName = "uploaded_file"
            context.contentResolver.query(fileUri, null, null, null, null)?.use { cursor ->
                val nameIndex = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                if (nameIndex != -1 && cursor.moveToFirst()) {
                    rawFileName = cursor.getString(nameIndex)
                }
            }
            val fileName = File(rawFileName).name.replace("[^a-zA-Z0-9._-]".toRegex(), "_")

            val targetFile = File(destinationDir, fileName).canonicalFile
            if (!targetFile.path.startsWith(destinationDir.canonicalPath + File.separator)) {
                return null
            }
            val inputStream = context.contentResolver.openInputStream(fileUri) ?: return null
            FileOutputStream(targetFile).use { fos ->
                inputStream.copyTo(fos)
            }
            inputStream.close()
            targetFile.setReadable(true, true)
            targetFile.setWritable(true, true)
            refreshStorage()
            addLog(LogEntry(level = LogLevel.SUCCESS, message = "Uploaded $fileName into Termux at ~/sites/${destinationDir.name}"))
            return fileName
        } catch (e: Exception) {
            addLog(LogEntry(level = LogLevel.ERROR, message = "Failed to copy file: ${e.message}"))
            return null
        }
    }

    /**
     * Returns the directory associated with a service name or ID.
     */
    fun getServiceDirectory(serviceIdOrName: String): File {
        val s = services.value.firstOrNull { it.id == serviceIdOrName || it.name == serviceIdOrName }
        val dir = if (s != null && s.directoryPath.isNotBlank()) {
            File(s.directoryPath)
        } else {
            File(storageManager.sitesDir, serviceIdOrName)
        }
        dir.mkdirs()
        return dir
    }

    fun listServiceFiles(serviceIdOrName: String): List<File> {
        val dir = getServiceDirectory(serviceIdOrName)
        return dir.listFiles()?.filter { it.isFile }?.toList() ?: emptyList()
    }

    fun readServiceFile(serviceIdOrName: String, fileName: String): String {
        val dir = getServiceDirectory(serviceIdOrName).canonicalFile
        val f = File(dir, File(fileName).name).canonicalFile
        if (!f.path.startsWith(dir.path + File.separator)) return ""
        return if (f.exists() && f.isFile) f.readText() else ""
    }

    fun writeServiceFile(serviceIdOrName: String, fileName: String, content: String): Boolean {
        return try {
            val dir = getServiceDirectory(serviceIdOrName).canonicalFile
            val f = File(dir, File(fileName).name).canonicalFile
            if (!f.path.startsWith(dir.path + File.separator)) return false
            f.writeText(content)
            f.setReadable(true, true)
            f.setWritable(true, true)
            addLog(LogEntry(level = LogLevel.INFO, message = "Saved ${f.name} in ${dir.name}"))
            true
        } catch (e: Exception) {
            addLog(LogEntry(level = LogLevel.ERROR, message = "Error writing file: ${e.message}"))
            false
        }
    }

    /**
     * Exports full debug logs and diagnostics to a file and returns (file, text).
     */
    fun exportLogs(context: android.content.Context): Pair<File?, String> {
        val sdf = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US)
        val sb = StringBuilder()
        sb.append("====================================================\n")
        sb.append("  MaaS Mobile Cloud Platform - Telemetry & Diagnostic Report\n")
        sb.append("  Generated: ${sdf.format(java.util.Date())}\n")
        sb.append("====================================================\n\n")

        sb.append("[SYSTEM ENVIRONMENT]\n")
        sb.append("Device: ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL} (${android.os.Build.DEVICE})\n")
        sb.append("Android OS: ${android.os.Build.VERSION.RELEASE} (SDK ${android.os.Build.VERSION.SDK_INT})\n")
        sb.append("Architecture: ${directTermuxSDK.getDeviceArch()}\n")
        sb.append("Daemon Running: ${_isDaemonRunning.value}\n")
        sb.append("Termux Bootstrapped: ${sdkState.value.isBootstrapped}\n")
        sb.append("Termux Prefix: ${directTermuxSDK.usrDir.absolutePath}\n")
        sb.append("Available Tools: ${sdkState.value.availableTools.joinToString(", ")}\n\n")

        sb.append("[CLOUDFLARE TUNNEL]\n")
        sb.append("Status: ${tunnelInfo.value.status.name}\n")
        sb.append("Mode: ${tunnelInfo.value.mode.name}\n")
        sb.append("Public URL: ${tunnelInfo.value.publicUrl ?: "None"}\n")
        sb.append("Status Message: ${tunnelInfo.value.statusMessage}\n")
        sb.append("Last Error: ${tunnelInfo.value.error ?: "None"}\n\n")

        sb.append("[ACTIVE SERVICES (${services.value.size})]\n")
        services.value.forEach { s ->
            sb.append("- ${s.name} [${s.type.name}] Port :${s.port} Status: ${s.status.name} Path: ${s.directoryPath}\n")
        }
        sb.append("\n")

        sb.append("[TELEMETRY LOGS (${_logs.value.size} entries)]\n")
        _logs.value.forEach { log ->
            sb.append("[${sdf.format(java.util.Date(log.timestamp))}] [${log.level.name}] ${if (log.serviceName != null) "[${log.serviceName}] " else ""}${log.message}\n")
        }
        sb.append("====================================================\n")

        val reportText = sb.toString()
        var exportedFile: File? = null

        try {
            val logFile = File(context.getExternalFilesDir(null) ?: context.filesDir, "maas_debug_log_${System.currentTimeMillis()}.txt")
            logFile.writeText(reportText)
            exportedFile = logFile

            try {
                val downloadsDir = android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS)
                if (downloadsDir.exists() || downloadsDir.mkdirs()) {
                    val pubLog = File(downloadsDir, "maas_debug_log.txt")
                    pubLog.writeText(reportText)
                    exportedFile = pubLog
                }
            } catch (_: Exception) {}

            addLog(LogEntry(level = LogLevel.SUCCESS, message = "Logs exported to ${exportedFile?.name ?: "storage"}"))
        } catch (e: Exception) {
            addLog(LogEntry(level = LogLevel.ERROR, message = "Failed to export logs: ${e.message}"))
        }

        return Pair(exportedFile, reportText)
    }

    private fun startMetricsLoop() {
        viewModelScope.launch(Dispatchers.IO) {
            var ticks = 0L
            while (isActive) {
                try {
                    val m = metricsCollector.collectMetrics(
                        activeServicesCount = serviceManager.getRunningCount(),
                        totalRequests = serviceManager.totalRequestsCount,
                        tunnelUrl = tunnelManager.tunnelState.value.publicUrl
                    ).copy(uptimeSeconds = ticks)
                    _metrics.value = m
                } catch (_: Exception) {}
                delay(5000)
                ticks += 5
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        directTermuxSDK.killAllProcesses()
        embeddedWebServer.stop()
    }
}
