package com.ghader.browser

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.DataInputStream
import java.io.DataOutputStream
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
            val target = parseAuthority(parts[1])
            upstream = connectUpstream()
            activeSockets.add(upstream)
            upstream.tcpNoDelay = true
            upstream.soTimeout = 30_000
            when (profile.type) {
                "SOCKS5" -> socksConnect(upstream, target.first, target.second)
                else -> httpConnect(upstream, target.first, target.second)
            }
            output.write("HTTP/1.1 200 Connection Established\r\nProxy-Agent: GhaderBrowser\r\n\r\n".toByteArray(StandardCharsets.ISO_8859_1))
            output.flush()
            client.soTimeout = 0
            upstream.soTimeout = 0
            tunnel(client, upstream)
            upstream = null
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
        socket.connect(java.net.InetSocketAddress(profile.host, profile.port), 12_000)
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
    }

    private fun httpConnect(socket: Socket, host: String, port: Int) {
        val out = BufferedOutputStream(socket.getOutputStream())
        val auth = if (profile.username.isNotEmpty()) {
            val token = Base64.encodeToString(
                (profile.username + ":" + profile.password).toByteArray(StandardCharsets.UTF_8), Base64.NO_WRAP
            )
            "Proxy-Authorization: Basic $token\r\n"
        } else ""
        val request = "CONNECT $host:$port HTTP/1.1\r\nHost: $host:$port\r\n${auth}Proxy-Connection: Keep-Alive\r\n\r\n"
        out.write(request.toByteArray(StandardCharsets.ISO_8859_1))
        out.flush()
        val response = readHeader(socket.getInputStream())
            ?: throw IllegalStateException("Empty upstream proxy response")
        val status = response.toString(StandardCharsets.ISO_8859_1).lineSequence().firstOrNull().orEmpty()
        if (!Regex("^HTTP/1\\.[01] 200(?:\\s|$)").containsMatchIn(status)) {
            throw IllegalStateException("Upstream proxy rejected CONNECT: $status")
        }
    }

    private fun socksConnect(socket: Socket, host: String, port: Int) {
        val input = DataInputStream(socket.getInputStream())
        val output = DataOutputStream(socket.getOutputStream())
        val hasAuth = profile.username.isNotEmpty()
        output.write(byteArrayOf(5, 1, if (hasAuth) 2 else 0))
        output.flush()
        val version = input.readUnsignedByte()
        val method = input.readUnsignedByte()
        if (version != 5 || method == 255) throw IllegalStateException("SOCKS5 authentication method rejected")
        if (method == 2) {
            val user = profile.username.toByteArray(StandardCharsets.UTF_8)
            val pass = profile.password.toByteArray(StandardCharsets.UTF_8)
            require(user.size in 1..255 && pass.size <= 255) { "SOCKS5 credentials length invalid" }
            output.writeByte(1); output.writeByte(user.size); output.write(user)
            output.writeByte(pass.size); output.write(pass); output.flush()
            if (input.readUnsignedByte() != 1 || input.readUnsignedByte() != 0) {
                throw IllegalStateException("SOCKS5 username/password authentication failed")
            }
        } else if (method != 0 || hasAuth) {
            throw IllegalStateException("SOCKS5 server did not accept requested authentication")
        }
        val hostBytes = host.toByteArray(StandardCharsets.UTF_8)
        require(hostBytes.size in 1..255) { "Destination host is too long" }
        output.writeByte(5); output.writeByte(1); output.writeByte(0)
        output.writeByte(3); output.writeByte(hostBytes.size); output.write(hostBytes)
        output.writeShort(port); output.flush()
        val replyVersion = input.readUnsignedByte()
        val reply = input.readUnsignedByte()
        input.readUnsignedByte()
        val addressType = input.readUnsignedByte()
        when (addressType) {
            1 -> skipFully(input, 4)
            3 -> skipFully(input, input.readUnsignedByte())
            4 -> skipFully(input, 16)
            else -> throw IllegalStateException("Invalid SOCKS5 address response")
        }
        input.readUnsignedShort()
        if (replyVersion != 5 || reply != 0) throw IllegalStateException("SOCKS5 CONNECT failed with code $reply")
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

    private fun skipFully(input: DataInputStream, count: Int) {
        repeat(count) {
            if (input.read() < 0) throw IllegalStateException("Truncated SOCKS5 response")
        }
    }

    private fun parseAuthority(value: String): Pair<String, Int> {
        if (value.startsWith("[")) {
            val close = value.indexOf(']')
            require(close > 0 && value.getOrNull(close + 1) == ':') { "Invalid IPv6 CONNECT target" }
            return value.substring(1, close) to (value.substring(close + 2).toIntOrNull() ?: 443)
        }
        val colon = value.lastIndexOf(':')
        require(colon > 0) { "Invalid CONNECT target" }
        return value.substring(0, colon) to (value.substring(colon + 1).toIntOrNull() ?: 443)
    }

    private fun readHeader(input: java.io.InputStream): ByteArray? {
        val out = ByteArrayOutputStream()
        var matched = 0
        while (out.size() < 65_536) {
            val value = input.read()
            if (value < 0) return if (out.size() == 0) null else throw IllegalStateException("Truncated HTTP header")
            out.write(value)
            matched = when {
                matched == 0 && value == 13 -> 1
                matched == 1 && value == 10 -> 2
                matched == 2 && value == 13 -> 3
                matched == 3 && value == 10 -> 4
                value == 13 -> 1
                else -> 0
            }
            if (matched == 4) return out.toByteArray()
        }
        throw IllegalStateException("HTTP header too large")
    }

    override fun close() {
        if (closed) return
        closed = true
        runCatching { server.close() }
        activeSockets.toList().forEach { runCatching { it.close() } }
        activeSockets.clear()
        workers.shutdownNow()
    }
}
