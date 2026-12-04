package com.ghader.browser

import java.io.ByteArrayInputStream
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
        val bytes = "CONNECT example.com:443 HTTP/1.1\\r\\nHost: example.com\\r\\n\\r\\nTLS".toByteArray(StandardCharsets.ISO_8859_1)
        val input = ByteArrayInputStream(bytes)
        val header = ProxyProtocol.readHeader(input)
        assertArrayEquals("CONNECT example.com:443 HTTP/1.1\\r\\nHost: example.com\\r\\n\\r\\n".toByteArray(StandardCharsets.ISO_8859_1), header)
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
}
