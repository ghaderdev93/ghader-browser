package com.ghader.browser

import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalProxyRelayTest {
    @Test fun httpConnectRelayEstablishesAndCarriesTunnelData() {
        val upstreamServer = ServerSocket(0)
        val upstreamFailure = AtomicReference<Throwable?>(null)
        val upstreamThread = Thread {
            try {
                upstreamServer.accept().use { upstream ->
                    val request = ProxyProtocol.readHeader(upstream.getInputStream())!!
                        .toString(StandardCharsets.ISO_8859_1)
                    check(request.startsWith("CONNECT example.com:443 HTTP/1.1"))
                    upstream.getOutputStream().write(
                        "HTTP/1.1 200 Connection Established\r\n\r\n"
                            .toByteArray(StandardCharsets.ISO_8859_1)
                    )
                    upstream.getOutputStream().flush()
                    val echoed = ByteArray(4)
                    java.io.DataInputStream(upstream.getInputStream()).readFully(echoed)
                    upstream.getOutputStream().write(echoed)
                    upstream.getOutputStream().flush()
                }
            } catch (error: Throwable) {
                upstreamFailure.set(error)
            }
        }
        upstreamThread.start()

        val relay = LocalProxyRelay(
            ProxyProfile("test", "127.0.0.1", upstreamServer.localPort, "HTTP", "", "")
        )
        relay.start()
        try {
            Socket("127.0.0.1", relay.port).use { client ->
                client.soTimeout = 5_000
                client.getOutputStream().write(
                    "CONNECT example.com:443 HTTP/1.1\r\nHost: example.com:443\r\n\r\n"
                        .toByteArray(StandardCharsets.ISO_8859_1)
                )
                client.getOutputStream().flush()
                val response = ProxyProtocol.readHeader(client.getInputStream())!!
                    .toString(StandardCharsets.ISO_8859_1)
                assertTrue(response.startsWith("HTTP/1.1 200 Connection Established"))
                client.getOutputStream().write("ping".toByteArray(StandardCharsets.US_ASCII))
                client.getOutputStream().flush()
                val echoed = ByteArray(4)
                java.io.DataInputStream(client.getInputStream()).readFully(echoed)
                assertEquals("ping", String(echoed, StandardCharsets.US_ASCII))
            }
        } finally {
            relay.close()
            upstreamServer.close()
            upstreamThread.join(5_000)
        }
        assertEquals(null, upstreamFailure.get())
    }

    @Test fun rejectedUpstreamConnectReturnsBadGatewayToClient() {
        val upstreamServer = ServerSocket(0)
        val upstreamThread = Thread {
            upstreamServer.accept().use { upstream ->
                ProxyProtocol.readHeader(upstream.getInputStream())
                upstream.getOutputStream().write(
                    "HTTP/1.1 407 Proxy Authentication Required\r\nConnection: close\r\n\r\n"
                        .toByteArray(StandardCharsets.ISO_8859_1)
                )
                upstream.getOutputStream().flush()
            }
        }
        upstreamThread.start()

        val relay = LocalProxyRelay(
            ProxyProfile("test", "127.0.0.1", upstreamServer.localPort, "HTTP", "", "")
        )
        relay.start()
        try {
            Socket("127.0.0.1", relay.port).use { client ->
                client.soTimeout = 5_000
                client.getOutputStream().write(
                    "CONNECT example.com:443 HTTP/1.1\r\nHost: example.com:443\r\n\r\n"
                        .toByteArray(StandardCharsets.ISO_8859_1)
                )
                client.getOutputStream().flush()
                val response = ProxyProtocol.readHeader(client.getInputStream())!!
                    .toString(StandardCharsets.ISO_8859_1)
                assertTrue(response.startsWith("HTTP/1.1 502 Bad Gateway"))
            }
        } finally {
            relay.close()
            upstreamServer.close()
            upstreamThread.join(5_000)
        }
    }
    @Test fun httpConnectRelaySendsBasicCredentialsOnlyToUpstreamProxy() {
        val upstreamServer = ServerSocket(0)
        val capturedRequest = AtomicReference<String?>(null)
        val upstreamThread = Thread {
            upstreamServer.accept().use { upstream ->
                capturedRequest.set(
                    ProxyProtocol.readHeader(upstream.getInputStream())!!
                        .toString(StandardCharsets.ISO_8859_1)
                )
                upstream.getOutputStream().write(
                    "HTTP/1.1 200 Connection Established\r\n\r\n"
                        .toByteArray(StandardCharsets.ISO_8859_1)
                )
                upstream.getOutputStream().flush()
                // Keep the tunnel open until the client closes it.
                runCatching { upstream.getInputStream().read() }
            }
        }
        upstreamThread.start()

        val relay = LocalProxyRelay(
            ProxyProfile("auth-test", "127.0.0.1", upstreamServer.localPort, "HTTP", "alice", "secret")
        )
        relay.start()
        try {
            Socket("127.0.0.1", relay.port).use { client ->
                client.soTimeout = 5_000
                client.getOutputStream().write(
                    "CONNECT example.com:443 HTTP/1.1\r\nHost: example.com:443\r\n\r\n"
                        .toByteArray(StandardCharsets.ISO_8859_1)
                )
                client.getOutputStream().flush()
                val response = ProxyProtocol.readHeader(client.getInputStream())!!
                    .toString(StandardCharsets.ISO_8859_1)
                assertTrue(response.startsWith("HTTP/1.1 200 Connection Established"))
            }
        } finally {
            relay.close()
            upstreamServer.close()
            upstreamThread.join(5_000)
        }

        val expected = java.util.Base64.getEncoder().encodeToString("alice:secret".toByteArray(StandardCharsets.UTF_8))
        assertTrue(capturedRequest.get().orEmpty().contains("Proxy-Authorization: Basic $expected"))
    }

    @Test fun socks5RelayAuthenticatesUsesRemoteDnsAndCarriesTunnelData() {
        val upstreamServer = ServerSocket(0)
        val capturedTarget = AtomicReference<String?>(null)
        val capturedCredentials = AtomicReference<Pair<String, String>?>(null)
        val upstreamFailure = AtomicReference<Throwable?>(null)
        val upstreamThread = Thread {
            try {
                upstreamServer.accept().use { upstream ->
                    val input = java.io.DataInputStream(upstream.getInputStream())
                    val output = java.io.DataOutputStream(upstream.getOutputStream())
                    assertEquals(5, input.readUnsignedByte())
                    val methods = ByteArray(input.readUnsignedByte())
                    input.readFully(methods)
                    assertTrue(methods.contains(2.toByte()))
                    output.write(byteArrayOf(5, 2)); output.flush()
                    assertEquals(1, input.readUnsignedByte())
                    val user = ByteArray(input.readUnsignedByte()); input.readFully(user)
                    val pass = ByteArray(input.readUnsignedByte()); input.readFully(pass)
                    capturedCredentials.set(String(user, StandardCharsets.UTF_8) to String(pass, StandardCharsets.UTF_8))
                    output.write(byteArrayOf(1, 0)); output.flush()
                    assertEquals(5, input.readUnsignedByte())
                    assertEquals(1, input.readUnsignedByte())
                    assertEquals(0, input.readUnsignedByte())
                    assertEquals(3, input.readUnsignedByte())
                    val host = ByteArray(input.readUnsignedByte()); input.readFully(host)
                    val port = input.readUnsignedShort()
                    capturedTarget.set(String(host, StandardCharsets.UTF_8) + ":" + port)
                    output.write(byteArrayOf(5, 0, 0, 1, 127, 0, 0, 1, 0x10, 0x10))
                    output.flush()
                    val payload = ByteArray(4); input.readFully(payload)
                    output.write(payload); output.flush()
                }
            } catch (error: Throwable) {
                upstreamFailure.set(error)
            }
        }
        upstreamThread.start()
        val relay = LocalProxyRelay(
            ProxyProfile("socks-test", "127.0.0.1", upstreamServer.localPort, "SOCKS5", "proxy-user", "proxy-pass")
        )
        relay.start()
        try {
            Socket("127.0.0.1", relay.port).use { client ->
                client.soTimeout = 5_000
                client.getOutputStream().write(
                    "CONNECT dns-only.example:443 HTTP/1.1\r\nHost: dns-only.example:443\r\n\r\n"
                        .toByteArray(StandardCharsets.ISO_8859_1)
                )
                client.getOutputStream().flush()
                val response = ProxyProtocol.readHeader(client.getInputStream())!!
                    .toString(StandardCharsets.ISO_8859_1)
                assertTrue(response.startsWith("HTTP/1.1 200 Connection Established"))
                client.getOutputStream().write("ping".toByteArray(StandardCharsets.US_ASCII))
                client.getOutputStream().flush()
                val echoed = ByteArray(4)
                java.io.DataInputStream(client.getInputStream()).readFully(echoed)
                assertEquals("ping", String(echoed, StandardCharsets.US_ASCII))
            }
        } finally {
            relay.close()
            upstreamServer.close()
            upstreamThread.join(5_000)
        }
        assertEquals("proxy-user" to "proxy-pass", capturedCredentials.get())
        assertEquals("dns-only.example:443", capturedTarget.get())
        assertEquals(null, upstreamFailure.get())
    }

    @Test fun socks5ConnectRejectionReturnsBadGatewayWithoutDirectFallback() {
        val upstreamServer = ServerSocket(0)
        val upstreamFailure = AtomicReference<Throwable?>(null)
        val upstreamThread = Thread {
            try {
                upstreamServer.accept().use { upstream ->
                    val input = java.io.DataInputStream(upstream.getInputStream())
                    val output = java.io.DataOutputStream(upstream.getOutputStream())
                    assertEquals(5, input.readUnsignedByte())
                    val methods = ByteArray(input.readUnsignedByte()); input.readFully(methods)
                    output.write(byteArrayOf(5, 0)); output.flush()
                    assertEquals(5, input.readUnsignedByte())
                    assertEquals(1, input.readUnsignedByte())
                    assertEquals(0, input.readUnsignedByte())
                    assertEquals(3, input.readUnsignedByte())
                    val host = ByteArray(input.readUnsignedByte()); input.readFully(host)
                    input.readUnsignedShort()
                    output.write(byteArrayOf(5, 5, 0, 1, 0, 0, 0, 0, 0, 0))
                    output.flush()
                }
            } catch (error: Throwable) {
                upstreamFailure.set(error)
            }
        }
        upstreamThread.start()
        val relay = LocalProxyRelay(
            ProxyProfile("socks-reject", "127.0.0.1", upstreamServer.localPort, "SOCKS5", "", "")
        )
        relay.start()
        try {
            Socket("127.0.0.1", relay.port).use { client ->
                client.soTimeout = 5_000
                client.getOutputStream().write(
                    "CONNECT reject.example:443 HTTP/1.1\\r\\nHost: reject.example:443\\r\\n\\r\\n"
                        .toByteArray(StandardCharsets.ISO_8859_1)
                )
                client.getOutputStream().flush()
                val response = ProxyProtocol.readHeader(client.getInputStream())!!
                    .toString(StandardCharsets.ISO_8859_1)
                assertTrue(response.startsWith("HTTP/1.1 502 Bad Gateway"))
            }
        } finally {
            relay.close()
            upstreamServer.close()
            upstreamThread.join(5_000)
        }
        assertEquals(null, upstreamFailure.get())
    }

}
