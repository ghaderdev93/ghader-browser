package com.ghader.browser

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.nio.charset.StandardCharsets
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class ProxyProtocolTest {
    @Test fun parsesHostnameAuthority() {
        assertEquals("example.com" to 443, ProxyProtocol.parseAuthority("example.com:443"))
    }

    @Test fun parsesBracketedIpv6Authority() {
        assertEquals("2001:db8::1" to 8443, ProxyProtocol.parseAuthority("[2001:db8::1]:8443"))
    }

    @Test fun formatsIpv6AuthorityWithBrackets() {
        assertEquals("[2001:db8::1]:443", ProxyProtocol.formatAuthority("2001:db8::1", 443))
    }

    @Test fun rejectsInvalidPortsAndUnbracketedIpv6() {
        assertThrows(IllegalArgumentException::class.java) {
            ProxyProtocol.parseAuthority("example.com:70000")
        }
        assertThrows(IllegalArgumentException::class.java) {
            ProxyProtocol.parseAuthority("2001:db8::1:443")
        }
    }

    @Test fun rejectsHeaderInjectionInConnectAuthority() {
        val crlfHost = "example.com" + 13.toChar() + 10.toChar() + "X-Evil"
        assertThrows(IllegalArgumentException::class.java) {
            ProxyProtocol.parseAuthority("$crlfHost:443")
        }
        assertThrows(IllegalArgumentException::class.java) {
            ProxyProtocol.formatAuthority(crlfHost, 443)
        }
        assertThrows(IllegalArgumentException::class.java) {
            ProxyProtocol.formatAuthority("proxy.example/path", 443)
        }
    }

    @Test fun readsOnlyThroughHeaderTerminatorAndLeavesTunnelBytes() {
        val bytes = "CONNECT example.com:443 HTTP/1.1\r\nHost: example.com\r\n\r\nTLS".toByteArray(StandardCharsets.ISO_8859_1)
        val input = ByteArrayInputStream(bytes)
        val header = ProxyProtocol.readHeader(input)
        assertArrayEquals("CONNECT example.com:443 HTTP/1.1\r\nHost: example.com\r\n\r\n".toByteArray(StandardCharsets.ISO_8859_1), header)
        assertEquals('T'.code, input.read())
    }

    @Test fun returnsNullForEmptyStream() {
        assertNull(ProxyProtocol.readHeader(ByteArrayInputStream(byteArrayOf())))
    }

    @Test fun rejectsTruncatedHeader() {
        assertThrows(IllegalStateException::class.java) {
            ProxyProtocol.readHeader(ByteArrayInputStream("GET /".toByteArray(StandardCharsets.ISO_8859_1)))
        }
    }
    private fun socksReply(reply: Int = 0): ByteArray {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).apply {
            writeByte(5); writeByte(reply); writeByte(0)
            writeByte(3); writeByte(1); writeByte('x'.code)
            writeShort(1080)
        }
        return bytes.toByteArray()
    }

    @Test fun socks5UsesRemoteDnsForHostnameWithoutCredentials() {
        val serverResponse = byteArrayOf(5, 0) + socksReply()
        val output = ByteArrayOutputStream()
        Socks5Protocol.connect(ByteArrayInputStream(serverResponse), output, "example.com", 443)

        val expected = byteArrayOf(
            5, 1, 0,
            5, 1, 0, 3, 11,
            101, 120, 97, 109, 112, 108, 101, 46, 99, 111, 109,
            1, -69
        )
        assertArrayEquals(expected, output.toByteArray())
    }

    @Test fun socks5AuthenticatesAndSendsConnectRequest() {
        val serverResponse = byteArrayOf(5, 2, 1, 0) + socksReply()
        val output = ByteArrayOutputStream()
        Socks5Protocol.connect(ByteArrayInputStream(serverResponse), output, "example.com", 443, "user", "pass")

        val expected = byteArrayOf(
            5, 1, 2,
            1, 4, 117, 115, 101, 114, 4, 112, 97, 115, 115,
            5, 1, 0, 3, 11,
            101, 120, 97, 109, 112, 108, 101, 46, 99, 111, 109,
            1, -69
        )
        assertArrayEquals(expected, output.toByteArray())
    }

    @Test fun socks5AcceptsIpv4AndIpv6BoundAddresses() {
        val ipv4Reply = byteArrayOf(5, 0, 0, 1, 127, 0, 0, 1, 4, 56)
        Socks5Protocol.connect(
            ByteArrayInputStream(byteArrayOf(5, 0) + ipv4Reply),
            ByteArrayOutputStream(), "example.com", 443
        )

        val ipv6Reply = byteArrayOf(5, 0, 0, 4) + ByteArray(16) + byteArrayOf(4, 56)
        Socks5Protocol.connect(
            ByteArrayInputStream(byteArrayOf(5, 0) + ipv6Reply),
            ByteArrayOutputStream(), "example.com", 443
        )
    }

    @Test fun socks5RejectsNonzeroReservedReplyField() {
        val invalidReply = byteArrayOf(5, 0, 5, 1, 127, 0, 0, 1, 4, 56)
        assertThrows(IllegalStateException::class.java) {
            Socks5Protocol.connect(
                ByteArrayInputStream(invalidReply),
                ByteArrayOutputStream(), "example.com", 443
            )
        }
    }

    @Test fun socks5RejectsUnexpectedAuthenticationMethod() {
        assertThrows(IllegalStateException::class.java) {
            Socks5Protocol.connect(ByteArrayInputStream(byteArrayOf(5, 2)), ByteArrayOutputStream(), "example.com", 443)
        }
    }

    @Test fun socks5RejectsBadUsernamePasswordAuthentication() {
        val response = byteArrayOf(5, 2, 1, 1)
        assertThrows(IllegalStateException::class.java) {
            Socks5Protocol.connect(ByteArrayInputStream(response), ByteArrayOutputStream(), "example.com", 443, "user", "wrong")
        }
    }

    @Test fun socks5RejectsFailedConnectAndTruncatedReply() {
        assertThrows(IllegalStateException::class.java) {
            Socks5Protocol.connect(ByteArrayInputStream(byteArrayOf(5, 0) + socksReply(5)), ByteArrayOutputStream(), "example.com", 443)
        }
        assertThrows(java.io.EOFException::class.java) {
            Socks5Protocol.connect(ByteArrayInputStream(byteArrayOf(5, 0, 5, 0)), ByteArrayOutputStream(), "example.com", 443)
        }
    }

    @Test fun socks5RejectsUnknownBoundAddressType() {
        val invalidReply = byteArrayOf(5, 0, 0, 9)
        assertThrows(IllegalStateException::class.java) {
            Socks5Protocol.connect(
                ByteArrayInputStream(byteArrayOf(5, 0) + invalidReply),
                ByteArrayOutputStream(), "example.com", 443
            )
        }
    }

    @Test fun socks5RejectsWrongReplyVersion() {
        val invalidReply = byteArrayOf(4, 0, 0, 1, 127, 0, 0, 1, 4, 56)
        assertThrows(IllegalStateException::class.java) {
            Socks5Protocol.connect(
                ByteArrayInputStream(byteArrayOf(5, 0) + invalidReply),
                ByteArrayOutputStream(), "example.com", 443
            )
        }
    }

    @Test fun socks5EncodesIpv4AndIpv6LiteralDestinations() {
        val ipv4Output = ByteArrayOutputStream()
        Socks5Protocol.connect(
            ByteArrayInputStream(byteArrayOf(5, 0) + socksReply()),
            ipv4Output, "192.0.2.10", 443
        )
        assertArrayEquals(
            byteArrayOf(5, 1, 0, 5, 1, 0, 1, -64, 0, 2, 10, 1, -69),
            ipv4Output.toByteArray()
        )

        val ipv6Output = ByteArrayOutputStream()
        Socks5Protocol.connect(
            ByteArrayInputStream(byteArrayOf(5, 0) + socksReply()),
            ipv6Output, "2001:db8::1", 443
        )
        val request = ipv6Output.toByteArray()
        assertArrayEquals(java.net.InetAddress.getByName("2001:db8::1").address, request.copyOfRange(7, 23))
        assertEquals(4, request[6].toInt())
        assertEquals(1, request[23].toInt())
        assertEquals(0xBB, request[24].toInt() and 0xff)
    }

    @Test fun socks5RejectsIncompleteOrEmptyUsernamePasswordCredentials() {
        assertThrows(IllegalArgumentException::class.java) {
            Socks5Protocol.connect(ByteArrayInputStream(byteArrayOf()), ByteArrayOutputStream(),
                "example.com", 443, "user", "")
        }
        assertThrows(IllegalArgumentException::class.java) {
            Socks5Protocol.connect(ByteArrayInputStream(byteArrayOf()), ByteArrayOutputStream(),
                "example.com", 443, "", "password")
        }
    }

}
