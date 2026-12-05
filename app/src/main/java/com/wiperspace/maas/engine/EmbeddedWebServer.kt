package com.wiperspace.maas.engine

import com.wiperspace.maas.model.HttpRouteMock
import com.wiperspace.maas.model.LogLevel
import com.wiperspace.maas.model.LogEntry
import com.wiperspace.maas.model.ServiceItem
import com.wiperspace.maas.model.ServiceType
import com.wiperspace.maas.model.ServiceStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets

class EmbeddedWebServer(
    val port: Int = 8080,
    private val serviceManager: MaaSServiceManager,
    private val metricsCollector: SystemMetricsCollector,
    private val dbManager: LocalDatabaseManager,
    private val storageManager: MaaSStorageManager,
    private val logCallback: (LogEntry) -> Unit
) {
    private var serverSocket: ServerSocket? = null
    private var serverJob: Job? = null
    private val scope = CoroutineScope(Dispatchers.IO)
    var isRunning: Boolean = false
        private set

    fun start() {
        if (isRunning) return
        try {
            serverSocket = ServerSocket(port).apply {
                reuseAddress = true
            }
            isRunning = true
            logCallback(LogEntry(level = LogLevel.SYSTEM, message = "MaaS web engine listening on port $port"))
            serverJob = scope.launch {
                while (isActive && isRunning) {
                    try {
                        val client = serverSocket?.accept() ?: break
                        launch(Dispatchers.IO) {
                            handleClient(client)
                        }
                    } catch (e: Exception) {
                        if (!isRunning) break
                    }
                }
            }
        } catch (e: Exception) {
            logCallback(LogEntry(level = LogLevel.ERROR, message = "Failed to bind server on port $port: ${e.message}"))
        }
    }

    fun stop() {
        isRunning = false
        serverJob?.cancel()
        serverJob = null
        try {
            serverSocket?.close()
        } catch (_: Exception) {}
        serverSocket = null
        logCallback(LogEntry(level = LogLevel.SYSTEM, message = "MaaS web engine stopped on port $port"))
    }

    private fun handleClient(socket: Socket) {
        try {
            socket.soTimeout = 10000
            val reader = BufferedReader(InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8))
            val output = socket.getOutputStream()

            val requestLine = reader.readLine() ?: return
            val parts = requestLine.split(" ")
            if (parts.size < 2) return
            val method = parts[0].uppercase()
            val fullPath = parts[1]

            val headers = mutableMapOf<String, String>()
            var line: String?
            var contentLength = 0
            while (reader.readLine().also { line = it } != null) {
                if (line.isNullOrBlank()) break
                val colonIdx = line!!.indexOf(':')
                if (colonIdx > 0) {
                    val key = line!!.substring(0, colonIdx).trim().lowercase()
                    val value = line!!.substring(colonIdx + 1).trim()
                    headers[key] = value
                    if (key == "content-length") {
                        contentLength = value.toIntOrNull() ?: 0
                    }
                }
            }

            var body = ""
            if (contentLength > 0) {
                val charBuf = CharArray(contentLength)
                var totalRead = 0
                while (totalRead < contentLength) {
                    val read = reader.read(charBuf, totalRead, contentLength - totalRead)
                    if (read == -1) break
                    totalRead += read
                }
                body = String(charBuf, 0, totalRead)
            }
            routeRequest(method, fullPath, headers, body, output)
        } catch (_: Exception) {
        } finally {
            try {
                socket.close()
            } catch (_: Exception) {}
        }
    }

    private fun routeRequest(
        method: String,
        uri: String,
        headers: Map<String, String>,
        body: String,
        out: OutputStream
    ) {
        val path = if (uri.contains("?")) uri.substring(0, uri.indexOf("?")) else uri
        if (method == "OPTIONS") {
            sendResponse(out, 204, "No Content", "text/plain", "")
            return
        }

        when {
            path == "/" || path == "/index.html" -> {
                sendResponse(out, 200, "OK", "text/html", getWebDashboardHtml())
            }
            path == "/api/status" -> {
                val metrics = metricsCollector.collectMetrics(
                    serviceManager.getRunningCount(),
                    serviceManager.totalRequestsCount,
                    serviceManager.tunnelManager.tunnelState.value.publicUrl
                )

                val json = """
                    {
                    "status": "ONLINE",
                    "node": "Android-MaaS-01",
                    "cpu_percent": ${metrics.cpuLoadPercent},
                    "cpu_cores": ${metrics.cpuCores},
                    "ram_used_gb": ${String.format(java.util.Locale.US, "%.2f", metrics.ramUsedGb)},
                    "ram_total_gb": ${String.format(java.util.Locale.US, "%.2f", metrics.ramTotalGb)},
                    "storage_used_gb": ${String.format(java.util.Locale.US, "%.2f", metrics.storageUsedGb)},
                    "storage_total_gb": ${String.format(java.util.Locale.US, "%.2f", metrics.storageTotalGb)},
                    "network_rx_speed": "${metrics.formatSpeed(metrics.networkRxSpeedBytes)}",
                    "network_tx_speed": "${metrics.formatSpeed(metrics.networkTxSpeedBytes)}",
                    "battery_pct": ${metrics.batteryPercent},
                    "battery_temp": ${metrics.batteryTemperature},
                    "local_ip": "${metrics.localIpAddress}",
                    "tunnel_url": "${metrics.tunnelPublicUrl ?: ""}"
                    }
                """.trimIndent()
                sendResponse(out, 200, "OK", "application/json", json)
            }

            path == "/api/services" -> {
                val services = serviceManager.getAllServices()
                val jsonArray = services.joinToString(",", "[", "]") { s ->
                    """
                    {
                        "id": "${s.id}",
                        "name": "${s.name}",
                        "type": "${s.type.name}",
                        "status": "${s.status.name}",
                        "port": ${s.port},
                        "domain": "${s.domain ?: ""}",
                        "tunnel_url": "${s.tunnelUrl ?: ""}",
                        "requests": ${s.metrics.requestsCount},
                        "memory_mb": ${s.metrics.memoryUsageMb}
                    }
                    """.trimIndent()
                }
                sendResponse(out, 200, "OK", "application/json", jsonArray)
            }

            path.startsWith("/api/services/start") && method == "POST" -> {
                val authHeader = headers["authorization"]
                if (!dbManager.verifyAuthToken(authHeader)) {
                    val errJson = """{"success":false,"error":"Unauthorized. Header 'Authorization: Bearer <password>' required."}"""
                    sendResponse(out, 401, "Unauthorized", "application/json", errJson)
                    return
                }
                val id = path.substringAfterLast("/")
                serviceManager.startService(id)
                sendResponse(out, 200, "OK", "application/json", "{\"success\":true}")
            }
            path.startsWith("/api/services/stop") && method == "POST" -> {
                val authHeader = headers["authorization"]
                if (!dbManager.verifyAuthToken(authHeader)) {
                    val errJson = """{"success":false,"error":"Unauthorized. Header 'Authorization: Bearer <password>' required."}"""
                    sendResponse(out, 401, "Unauthorized", "application/json", errJson)
                    return
                }
                val id = path.substringAfterLast("/")
                serviceManager.stopService(id)
                sendResponse(out, 200, "OK", "application/json", "{\"success\":true}")
            }

            path.startsWith("/api/services/restart") && method == "POST" -> {
                val authHeader = headers["authorization"]
                if (!dbManager.verifyAuthToken(authHeader)) {
                    val errJson = """{"success":false,"error":"Unauthorized. Header 'Authorization: Bearer <password>' required."}"""
                    sendResponse(out, 401, "Unauthorized", "application/json", errJson)
                    return
                }
                val id = path.substringAfterLast("/")
                serviceManager.restartService(id)
                sendResponse(out, 200, "OK", "application/json", "{\"success\":true}")
            }
            (path == "/api/database/query" || path == "/api/v1/sql") && method == "POST" -> {
                val authHeader = headers["authorization"]

                if (!dbManager.verifyAuthToken(authHeader)) {
                    val errJson = """{"success":false,"error":"Unauthorized. Header 'Authorization: Bearer <password>' required."}"""
                    sendResponse(out, 401, "Unauthorized", "application/json", errJson)
                    return
                }

                var dbName = "main.db"
                var sql = "SELECT * FROM users;"

                if (body.isNotBlank()) {
                    try {
                        val jsonBody = org.json.JSONObject(body)
                        if (jsonBody.has("sql")) sql = jsonBody.getString("sql")
                        if (jsonBody.has("database")) dbName = jsonBody.getString("database")
                    } catch (_: Exception) {
                        sql = body.trim()
                    }
                }
                val result = dbManager.executeSql(dbName, sql)
                val cols = result.columns.joinToString(",", "[", "]") { "\"$it\"" }
                val rows = result.rows.joinToString(",", "[", "]") { row ->
                    row.joinToString(",", "[", "]") {
                        "\"${it.replace("\"", "\\\"").replace("\n", " ")}\""
                    }
                }
                val resp = """
                    {
                    "success": ${result.success},
                    "columns": $cols,
                    "rows": $rows,
                    "affected": ${result.affectedRows},
                    "time_ms": ${result.executionTimeMs},
                    "error": "${result.errorMessage ?: ""}"
                    }
                """.trimIndent()
                sendResponse(out, 200, "OK", "application/json", resp)
            }
            path == "/api/redis" -> {
                val entries = dbManager.redisGetAll()
                val json = entries.joinToString(",", "[", "]") { e ->
                    """{"key":"${e.key}","value":"${e.value.replace("\"", "\\\"")}","type":"${e.type}"}"""
                }
                sendResponse(out, 200, "OK", "application/json", json)
            } else -> {
                sendResponse(out, 404, "Not Found", "application/json", "{\"error\":\"Not found\"}")
            }
        }
    }

    private fun sendResponse(
        out: OutputStream,
        statusCode: Int,
        statusText: String,
        contentType: String,
        body: String,
        allowCors: Boolean = false
    ) {
        val bytes = body.toByteArray(StandardCharsets.UTF_8)
        val corsHeader = if (allowCors) {
            "Access-Control-Allow-Origin: *\r\n" +
            "Access-Control-Allow-Methods: GET, POST, OPTIONS\r\n" +
            "Access-Control-Allow-Headers: Content-Type, Authorization\r\n"
        } else ""
        val header = "HTTP/1.1 $statusCode $statusText\r\n" +
                "Content-Type: $contentType; charset=UTF-8\r\n" +
                "Content-Length: ${bytes.size}\r\n" + corsHeader + "Connection: close\r\n\r\n"
        out.write(header.toByteArray(StandardCharsets.UTF_8))
        out.write(bytes)
        out.flush()
    }

    private fun getWebDashboardHtml(): String {
        val adminToken = dbManager.getDatabaseCredentials().passwordToken
        return """
        <!DOCTYPE html>
        <html lang="en">
        <head>
            <meta charset="UTF-8">
            <meta name="viewport" content="width=device-width, initial-scale=1.0">
            <title>MaaS Cloud Console</title>
            <link rel="preconnect" href="https://fonts.googleapis.com">
            <link href="https://fonts.googleapis.com/css2?family=JetBrains+Mono:wght@400;600;700&family=Inter:wght@400;500;600;700;800&display=swap" rel="stylesheet">
            <style>
                :root {
                    --bg-dark: #090D16;
                    --card-bg: #111827;
                    --card-border: rgba(255,255,255,0.08);
                    --cyan: #00F0FF;
                    --emerald: #10B981;
                    --amber: #F59E0B;
                    --indigo: #6366F1;
                    --text: #F9FAFB;
                    --text-muted: #9CA3AF;
                }
                * { box-sizing: border-box; margin: 0; padding: 0; }
                body {
                    background-color: var(--bg-dark);
                    color: var(--text);
                    font-family: 'Inter', sans-serif;
                    padding: 24px;
                    min-height: 100vh;
                }
                .header {
                    display: flex;
                    justify-content: space-between;
                    align-items: center;
                    margin-bottom: 28px;
                    padding-bottom: 16px;
                    border-bottom: 1px solid var(--card-border);
                }
                .logo-area { display: flex; align-items: center; gap: 12px; }
                .logo-icon {
                    width: 36px; height: 36px; border-radius: 8px;
                    background: linear-gradient(135deg, var(--cyan), var(--indigo));
                    display: flex; align-items: center; justify-content: center;
                    font-weight: 800; font-size: 18px; color: #000;
                }
                .badge-live {
                    background: rgba(16, 185, 129, 0.15);
                    color: var(--emerald);
                    border: 1px solid rgba(16, 185, 129, 0.3);
                    padding: 4px 12px; border-radius: 20px;
                    font-size: 12px; font-weight: 700;
                }
                .grid-telemetry {
                    display: grid;
                    grid-template-columns: repeat(auto-fit, minmax(220px, 1fr));
                    gap: 16px;
                    margin-bottom: 28px;
                }
                .metric-card {
                    background: var(--card-bg);
                    border: 1px solid var(--card-border);
                    border-radius: 12px;
                    padding: 18px;
                    position: relative;
                }
                .metric-card h4 {
                    font-size: 12px;
                    text-transform: uppercase;
                    color: var(--text-muted);
                    margin-bottom: 8px;
                    letter-spacing: 0.5px;
                }
                .metric-val {
                    font-size: 26px;
                    font-weight: 800;
                    color: #fff;
                    font-family: 'JetBrains Mono', monospace;
                }
                .metric-sub {
                    font-size: 12px;
                    color: var(--cyan);
                    margin-top: 4px;
                }
                .card-container {
                    background: var(--card-bg);
                    border: 1px solid var(--card-border);
                    border-radius: 12px;
                    padding: 24px;
                    margin-bottom: 24px;
                }
                .card-container h3 {
                    font-size: 18px;
                    margin-bottom: 16px;
                    display: flex;
                    align-items: center;
                    justify-content: space-between;
                }
                table {
                    width: 100%;
                    border-collapse: collapse;
                    font-size: 14px;
                }
                th {
                    text-align: left;
                    padding: 10px 14px;
                    color: var(--text-muted);
                    font-weight: 600;
                    border-bottom: 1px solid var(--card-border);
                }
                td {
                    padding: 12px 14px;
                    border-bottom: 1px solid rgba(255,255,255,0.04);
                }
                .status-chip {
                    padding: 3px 8px; border-radius: 6px; font-size: 11px; font-weight: 700;
                }
                .status-online { background: rgba(16, 185, 129, 0.2); color: var(--emerald); }
                .status-stopped { background: rgba(239, 68, 68, 0.2); color: #EF4444; }
                .btn {
                    padding: 6px 12px;
                    border-radius: 6px;
                    border: 1px solid var(--card-border);
                    background: rgba(255,255,255,0.06);
                    color: #fff;
                    font-weight: 600;
                    cursor: pointer;
                    font-size: 12px;
                }
                .btn:hover { background: rgba(255,255,255,0.12); }
                .btn-primary { background: var(--cyan); color: #000; border: none; }
                .btn-primary:hover { opacity: 0.9; }
                .code-box {
                    background: #06090F;
                    border: 1px solid var(--card-border);
                    border-radius: 8px;
                    padding: 12px;
                    font-family: 'JetBrains Mono', monospace;
                    font-size: 13px;
                    color: #A5F3FC;
                    overflow-x: auto;
                    margin-top: 12px;
                }
            </style>
        </head>
        <body>
            <div class="header">
                <div class="logo-area">
                    <div class="logo-icon">M</div>
                    <div>
                        <h2>MaaS Cloud Console</h2>
                        <p style="font-size: 12px; color: var(--text-muted);">Mobile as a Service &bull; Hosted on Android Node</p>
                    </div>
                </div>
                <div>
                    <span class="badge-live">● PHONE INFRASTRUCTURE ONLINE</span>
                </div>
            </div>

            <div class="grid-telemetry">
                <div class="metric-card">
                    <h4>Compute (CPU)</h4>
                    <div class="metric-val" id="cpu-val">--%</div>
                    <div class="metric-sub" id="cpu-sub">8 Cores Active</div>
                </div>
                <div class="metric-card">
                    <h4>Memory (RAM)</h4>
                    <div class="metric-val" id="ram-val">-- GB</div>
                    <div class="metric-sub" id="ram-sub">--</div>
                </div>
                <div class="metric-card">
                    <h4>Internal Storage</h4>
                    <div class="metric-val" id="storage-val">-- GB</div>
                    <div class="metric-sub" id="storage-sub">Cloud Volume Pool</div>
                </div>
                <div class="metric-card">
                    <h4>Network Bandwidth</h4>
                    <div class="metric-val" id="net-val">--</div>
                    <div class="metric-sub" id="net-sub">↓ Rx / ↑ Tx</div>
                </div>
            </div>

            <div class="card-container">
                <h3>
                    <span>Managed Cloud Services</span>
                    <button class="btn btn-primary" onclick="refreshData()">Refresh</button>
                </h3>
                <table>
                    <thead>
                        <tr>
                            <th>Service</th>
                            <th>Type</th>
                            <th>Status</th>
                            <th>Port</th>
                            <th>Domain / Tunnel</th>
                            <th>Requests</th>
                            <th>Actions</th>
                        </tr>
                    </thead>
                    <tbody id="services-tbody">
                        <tr><td colspan="7" style="text-align: center; color: var(--text-muted);">Loading services from phone...</td></tr>
                    </tbody>
                </table>
            </div>

            <div class="card-container">
                <h3>SQLite Cloud Database Explorer</h3>
                <div style="display:flex; gap:8px; margin-bottom: 12px;">
                    <input id="sql-input" type="text" value="SELECT * FROM users;" style="flex:1; background: #06090F; border: 1px solid var(--card-border); color: #fff; padding: 10px 14px; border-radius: 8px; font-family:'JetBrains Mono', monospace;" />
                    <button class="btn btn-primary" onclick="runQuery()">Run SQL</button>
                </div>
                <div id="query-result" class="code-box">Ready to execute SQL query on phone's SQLite engine.</div>
            </div>

            <script>
                async function fetchStatus() {
                    try {
                        const res = await fetch('/api/status');
                        const data = await res.json();
                        document.getElementById('cpu-val').innerText = data.cpu_percent + '%';
                        document.getElementById('cpu-sub').innerText = data.cpu_cores + ' Cores Active';
                        document.getElementById('ram-val').innerText = data.ram_used_gb + ' GB';
                        document.getElementById('ram-sub').innerText = 'Total ' + data.ram_total_gb + ' GB';
                        document.getElementById('storage-val').innerText = data.storage_used_gb + ' GB';
                        document.getElementById('storage-sub').innerText = 'Total ' + data.storage_total_gb + ' GB';
                        document.getElementById('net-val').innerText = data.network_rx_speed;
                        document.getElementById('net-sub').innerText = 'Tx: ' + data.network_tx_speed;
                    } catch (e) {
                        console.error(e);
                    }
                }

                async function fetchServices() {
                    try {
                        const res = await fetch('/api/services');
                        const data = await res.json();
                        const tbody = document.getElementById('services-tbody');
                        if (data.length === 0) {
                            tbody.innerHTML = '<tr><td colspan="7" style="text-align: center; color: var(--text-muted);">No services running yet.</td></tr>';
                            return;
                        }
                        tbody.innerHTML = data.map(s => `
                            <tr>
                                <td><strong>` + s.name + `</strong></td>
                                <td>` + s.type + `</td>
                                <td><span class="status-chip ` + (s.status === 'ONLINE' ? 'status-online' : 'status-stopped') + `">` + s.status + `</span></td>
                                <td><code>:` + s.port + `</code></td>
                                <td><a href="` + (s.tunnel_url || ('http://' + window.location.hostname + ':' + s.port)) + `" target="_blank" style="color:var(--cyan); text-decoration:none;">` + (s.tunnel_url || 'Local :' + s.port) + `</a></td>
                                <td>` + s.requests + `</td>
                                <td>
                                    ` + (s.status === 'ONLINE' 
                                        ? `<button class="btn" onclick="toggleService('stop', '` + s.id + `')">Stop</button>` 
                                        : `<button class="btn btn-primary" onclick="toggleService('start', '` + s.id + `')">Start</button>`) + `
                                </td>
                            </tr>
                        `).join('');
                    } catch (e) {
                        console.error(e);
                    }
                }

                const sessionToken = "$adminToken";

                async function toggleService(action, id) {
                    await fetch('/api/services/' + action + '/' + id, {
                        method: 'POST',
                        headers: { 'Authorization': 'Bearer ' + sessionToken }
                    });
                    fetchServices();
                }

                async function runQuery() {
                    const sql = document.getElementById('sql-input').value;
                    const resBox = document.getElementById('query-result');
                    resBox.innerText = 'Executing query...';
                    try {
                        const res = await fetch('/api/database/query', {
                            method: 'POST',
                            headers: {
                                'Content-Type': 'application/json',
                                'Authorization': 'Bearer ' + sessionToken
                            },
                            body: JSON.stringify({ sql: sql })
                        });
                        const data = await res.json();
                        resBox.innerText = JSON.stringify(data, null, 2);
                    } catch (e) {
                        resBox.innerText = 'Error: ' + e.message;
                    }
                }

                function refreshData() {
                    fetchStatus();
                    fetchServices();
                }

                setInterval(fetchStatus, 3000);
                refreshData();
            </script>
        </body>
        </html>
        """.trimIndent()
    }
}