package com.ghader.browser

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.Closeable
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
import android.util.Base64
import java.util.concurrent.ExecutorService
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.Executors
import javax.net.ssl.SSLSocketFactory

/**
 * Local loopback relay: WebView connects to this HTTP proxy; this relay authenticates
 * to the configured upstream HTTP(S) or SOCKS5 proxy. No TLS interception is performed.
 */
internal class LocalProxyRelay(private val profile: ProxyProfile) : Closeable {
    private val server = ServerSocket(0, 64, InetAddress.getByName("127.0.0.1"))
    private val workers: ExecutorService = Executors.newCachedThreadPool()
    private val activeSockets = CopyOnWriteArraySet<Socket>()
    @Volatile private var closed = false
    val port: Int get() = server.localPort

    fun start() {
        Thread({
            while (!closed) {
                try {
                    val client = server.accept()
                    client.tcpNoDelay = true
                    activeSockets.add(client)
                    workers.execute { handle(client) }
                } catch (_: Exception) {
                    if (!closed) close()
                }
            }
        }, "ghader-proxy-accept").apply { isDaemon = true; start() }
    }

    private fun handle(client: Socket) {
        var upstream: Socket? = null
        try {
            client.soTimeout = 30_000
            val input = client.getInputStream()
            val output = BufferedOutputStream(client.getOutputStream())
            val header = readHeader(input) ?: return
            val requestLine = header.toString(StandardCharsets.ISO_8859_1).lineSequence().firstOrNull().orEmpty()
            val parts = requestLine.trim().split(Regex("\\s+"))
            if (parts.size < 3 || !parts[0].equals("CONNECT", true)) {
                output.write("HTTP/1.1 501 Not Implemented\r\nConnection: close\r\n\r\n".toByteArray(StandardCharsets.ISO_8859_1))
                output.flush()
                return
            }
            val target = ProxyProtocol.parseAuthority(parts[1])
            upstream = connectUpstream()
            activeSockets.add(upstream)
            upstream.tcpNoDelay = true
            upstream.soTimeout = 30_000
            when (profile.type) {
                "SOCKS5" -> Socks5Protocol.connect(upstream.getInputStream(), upstream.getOutputStream(), target.first, target.second, profile.username, profile.password)
                else -> httpConnect(upstream, target.first, target.second)
            }
            output.write("HTTP/1.1 200 Connection Established\r\nProxy-Agent: GhaderBrowser\r\n\r\n".toByteArray(StandardCharsets.ISO_8859_1))
            output.flush()
            client.soTimeout = 0
            upstream.soTimeout = 0
            tunnel(client, upstream)
        } catch (_: Exception) {
            runCatching {
                val out = BufferedOutputStream(client.getOutputStream())
                out.write("HTTP/1.1 502 Bad Gateway\r\nConnection: close\r\n\r\n".toByteArray(StandardCharsets.ISO_8859_1))
                out.flush()
            }
        } finally {
            upstream?.let { activeSockets.remove(it); runCatching { it.close() } }
            activeSockets.remove(client)
            runCatching { client.close() }
        }
    }

    private fun connectUpstream(): Socket {
        val socket = if (profile.type == "HTTPS") {
            SSLSocketFactory.getDefault().createSocket() as javax.net.ssl.SSLSocket
        } else {
            Socket()
        }
        try {
            socket.connect(java.net.InetSocketAddress(profile.host, profile.port), 12_000)
            socket.soTimeout = 12_000
            if (socket is javax.net.ssl.SSLSocket) {
                val parameters = socket.sslParameters
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.N) {
                    parameters.endpointIdentificationAlgorithm = "HTTPS"
                    if (profile.host.any { it.isLetter() } && !profile.host.contains(":")) {
                        parameters.serverNames = listOf(javax.net.ssl.SNIHostName(profile.host))
                    }
                    socket.sslParameters = parameters
                    socket.startHandshake()
                } else {
                    socket.startHandshake()
                    val verified = javax.net.ssl.HttpsURLConnection.getDefaultHostnameVerifier()
                        .verify(profile.host, socket.session)
                    if (!verified) throw javax.net.ssl.SSLPeerUnverifiedException("HTTPS proxy hostname verification failed")
                }
            }
            return socket
        } catch (error: Exception) {
            runCatching { socket.close() }
            throw error
        }
    }

    private fun httpConnect(socket: Socket, host: String, port: Int) {
        val out = BufferedOutputStream(socket.getOutputStream())
        val auth = if (profile.username.isNotEmpty()) {
            val token = Base64.encodeToString(
                (profile.username + ":" + profile.password).toByteArray(StandardCharsets.UTF_8), Base64.NO_WRAP
            )
            "Proxy-Authorization: Basic $token\r\n"
        } else ""
        val authority = ProxyProtocol.formatAuthority(host, port)
        val request = "CONNECT $authority HTTP/1.1\r\nHost: $authority\r\n${auth}Proxy-Connection: Keep-Alive\r\n\r\n"
        out.write(request.toByteArray(StandardCharsets.ISO_8859_1))
        out.flush()
        val response = readHeader(socket.getInputStream())
            ?: throw IllegalStateException("Empty upstream proxy response")
        val status = response.toString(StandardCharsets.ISO_8859_1).lineSequence().firstOrNull().orEmpty()
        if (!Regex("^HTTP/1\\.[01] 200(?:\\s|$)").containsMatchIn(status)) {
            throw IllegalStateException("Upstream proxy rejected CONNECT: $status")
        }
    }

    private fun tunnel(client: Socket, upstream: Socket) {
        val done = java.util.concurrent.CountDownLatch(2)
        fun pump(source: Socket, destination: Socket) {
            try {
                val input = source.getInputStream()
                val output = destination.getOutputStream()
                val buffer = ByteArray(16 * 1024)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    output.write(buffer, 0, count)
                    output.flush()
                }
            } catch (_: Exception) {
            } finally {
                done.countDown()
                runCatching { client.close() }
                runCatching { upstream.close() }
            }
        }
        workers.execute { pump(client, upstream) }
        workers.execute { pump(upstream, client) }
        done.await()
    }

    private fun readHeader(input: java.io.InputStream): ByteArray? = ProxyProtocol.readHeader(input)

    override fun close() {
        if (closed) return
        closed = true
        runCatching { server.close() }
        activeSockets.toList().forEach { runCatching { it.close() } }
        activeSockets.clear()
        workers.shutdownNow()
    }
}
