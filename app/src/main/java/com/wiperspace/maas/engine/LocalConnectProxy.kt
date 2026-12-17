package com.wiperspace.maas.engine

import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.nio.charset.StandardCharsets
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.HttpsURLConnection


object LocalConnectProxy {
    private const val DEFAULT_PORT = 8999
    private var serverSocket: ServerSocket?=null
    private val isRunning = AtomicBoolean(false)
    private val threadPool = Executors.newCachedThreadPool { runnable ->
        Thread(runnable, "MaaS-HttpConnectProxy").apply { isDaemon = true }
    }
    var activePort: Int = DEFAULT_PORT
        private set
    @Synchronized
    fun start(): Int {
        if (isRunning.get() && serverSocket != null && !serverSocket!!.isClosed){
            return activePort
        }
        try {
            serverSocket = try {
                ServerSocket(DEFAULT_PORT, 50, InetAddress.getByName("127.0.0.1"))
            } catch (e: Exception) {
                ServerSocket (0, 50, InetAddress.getByName("127.0.0.1"))
            }
            activePort = serverSocket!!.localPort
            isRunning.set(true)
            threadPool.execute {
                while (isRunning.get()) {
                    try {
                        val client = serverSocket?.accept() ?: break
                        threadPool.execute { handleClient(client) }
                    } catch (e: Exception) {
                        if (!isRunning.get()) break
                    }
                }
            }
            return activePort
        } catch (e: Exception) {
            return DEFAULT_PORT
        }
    }

    private fun handleClient(client: Socket) {
        try {
            client.soTimeout = 30000
            val clientIn = client.getInputStream()
            val clientOut = client.getOutputStream()
            val requestLine = readLine(clientIn) ?: run { client.close(); return}
            val parts = requestLine.trim().split(" ")
            if (parts.size < 2) {
                client.close()
                return
            }
            val method = parts[0].uppercase()
            val target = parts[1]
            if (method == "CONNECT") {
                while (true) {
                    val header = readLine(clientIn) ?: break
                    if (header.isEmpty()) break
                }
                val host : String
                val port : Int
                if (target.contains(":")) {
                    val idx = target.lastIndexOf(':')
                    host = target.substring(0, idx).removePrefix("[").removeSuffix("]")
                    port = target.substring(idx +1).toIntOrNull() ?: 443
                } else {
                    host = target
                    port = 443
                }
                val remote = Socket()
                try {
                    val resolvedAddr = try {
                        val all = InetAddress.getAllByName(host)
                        all.firstOrNull { it is Inet4Address } ?: all.first()
                    } catch (_: Exception) {
                        InetAddress.getByName(host)
                    }
                    remote.connect(InetSocketAddress(resolvedAddr, port), 15000)
                    remote.tcpNoDelay = true
                    client.tcpNoDelay = true
                    client.soTimeout = 0
                    remote.soTimeout = 0
                    clientOut.write("HTTP/1.1 200 Connection Established\r\n\r\n".toByteArray(
                        StandardCharsets.ISO_8859_1))
                    clientOut.flush()
                } catch (e: Exception) {
                    try {
                        clientOut.write("HTTP/1.1 502 Bad Gateway\r\n\r\n".toByteArray(
                            StandardCharsets.ISO_8859_1))
                        clientOut.flush()
                    } catch (ex: Exception) {}
                    try { remote.close() } catch (_: Exception) {}
                    client.close()
                    return
                }
                pipeSockets(client, remote)
            } else if (method == "POST" && (target == "/tunnel" || target.endsWith("/tunnel"))) {
                handleQuickTunnelProvision(client, clientIn, clientOut)
            } else {
                clientOut.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray(StandardCharsets.ISO_8859_1))
                clientOut.flush()
                client.close()
            }
        } catch (e: Exception) {
            try {
                client.close() }
            catch (ignored: Exception) {}
            }
    }

    /**
     * Forwards `cloudflared` quick tunnel provisioning requests (`POST /tunnel`) through
     * Android's native HTTPS stack so Go does not require `/etc/resolv.conf` or host CA files.
     */
    private fun handleQuickTunnelProvision(
        client: Socket,
        clientIn: InputStream,
        clientOut: OutputStream
    ) {
        try {
            var contentLength = 0
            var contentType = "application/json"
            var userAgent = "cloudflared/2026.12.1"

            while (true) {
                val header = readLine(clientIn) ?: break
                if (header.isEmpty()) break
                val colon = header.indexOf(':')
                if (colon > 0) {
                    val key = header.substring(0, colon).trim().lowercase()
                    val value = header.substring(colon + 1).trim()
                    when (key) {
                        "content-length" -> contentLength = (value.toIntOrNull() ?: 0).coerceIn(0, 65536)
                        "content-type" -> if (value.isNotBlank()) contentType = value
                        "user-agent" -> if (value.isNotBlank()) userAgent = value
                    }
                }
            }

            val reqBody = if (contentLength > 0) {
                val buf = ByteArray(contentLength)
                var total = 0
                while (total < contentLength) {
                    val n = clientIn.read(buf, total, contentLength - total)
                    if (n <= 0) break
                    total += n
                }
                if (total == contentLength) buf else buf.copyOf(total)
            } else {
                ByteArray(0)
            }

            val conn = (URL("https://api.trycloudflare.com/tunnel").openConnection() as HttpsURLConnection).apply {
                requestMethod = "POST"
                sslSocketFactory = IPv4SSLSocketFactory()
                connectTimeout = 15000
                readTimeout = 15000
                instanceFollowRedirects = false
                setRequestProperty("Content-Type", contentType)
                setRequestProperty("User-Agent", userAgent)
                setRequestProperty("Accept", "application/json")
                setRequestProperty("Connection", "close")
                doOutput = true
                if (reqBody.isEmpty()) {
                    setFixedLengthStreamingMode(0)
                } else {
                    setFixedLengthStreamingMode(reqBody.size)
                }
            }

            conn.outputStream.use { out ->
                if (reqBody.isNotEmpty()) out.write(reqBody)
            }

            val code = conn.responseCode
            val respContentType = conn.contentType ?: "application/json"
            val respBytes = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.use { it.readBytes() } ?: ByteArray(0)
            conn.disconnect()

            val headerBytes = (
                "HTTP/1.1 $code ${conn.responseMessage ?: "OK"}\r\n" +
                    "Content-Type: $respContentType\r\n" +
                    "Content-Length: ${respBytes.size}\r\n" +
                    "Connection: close\r\n\r\n"
                ).toByteArray(StandardCharsets.ISO_8859_1)
            clientOut.write(headerBytes)
            if (respBytes.isNotEmpty()) clientOut.write(respBytes)
            clientOut.flush()
        } catch (e: Exception) {
            try {
                val errBody = """{"success":false,"errors":[{"code":502,"message":"${(e.message ?: "Upstream error").replace("\"", "'")}"}]}"""
                    .toByteArray(StandardCharsets.UTF_8)
                val header = (
                    "HTTP/1.1 502 Bad Gateway\r\n" +
                        "Content-Type: application/json\r\n" +
                        "Content-Length: ${errBody.size}\r\n" +
                        "Connection: close\r\n\r\n"
                    ).toByteArray(StandardCharsets.ISO_8859_1)
                clientOut.write(header)
                clientOut.write(errBody)
                clientOut.flush()
            } catch (_: Exception) {}
        } finally {
            try { client.close() } catch (_: Exception) {}
        }
    }

    private fun pipeSockets(a: Socket, b : Socket) {
        val forward = Runnable{
            try {
                transferStream(a.getInputStream(), b.getOutputStream())
            } catch (ignored: Exception) {} finally {
            try { b.shutdownOutput() } catch (ignored: Exception) {} finally {
                try {
                    a.shutdownOutput()} catch (ignored: Exception) {}
                }
            }
        }
        val backward = Runnable {
            try {
                transferStream(b.getInputStream(), a.getOutputStream())
            } catch (ignored: Exception) {} finally {
                try {a.shutdownOutput() } catch (ignored : Exception) {}
             }
        }
        threadPool.execute(forward)
        threadPool.execute(backward)
    }

    private fun transferStream(input: InputStream, output: OutputStream) {
    val buffer = ByteArray(16384)
        var read : Int
        while (input.read(buffer).also {read = it} != -1) {
            output.write(buffer,0,read)
            output.flush()
        }
    }

    private fun readLine(input : InputStream) : String? {
        val sb = StringBuilder()
        var c: Int
        while (input.read().also { c = it} != -1) {
            if (c == '\n'.code) break
            if (c != '\r'.code) sb.append(c.toChar())
        }
        return if (sb.isEmpty() && c == -1) null else sb.toString()
    }
    fun stop(){
        isRunning.set(false)
        try {serverSocket?.close() } catch (ignored: Exception) {}
    }
}


