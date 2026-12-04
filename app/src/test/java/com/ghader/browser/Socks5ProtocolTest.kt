package com.ghader.browser

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.nio.charset.StandardCharsets
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class Socks5ProtocolTest {
    private fun reply(method: Int, code: Int = 0): ByteArray =
        byteArrayOf(5, method.toByte(), 5, code.toByte(), 0, 1, 127, 0, 0, 1, 1, -69)

    @Test fun noAuthUsesRemoteDnsAndConnects() {
        val output = ByteArrayOutputStream()
        Socks5Protocol.connect(
            ByteArrayInputStream(reply(0)), output, "survey.example", 443
        )
        val sent = DataInputStream(ByteArrayInputStream(output.toByteArray()))
        assertEquals(5, sent.readUnsignedByte())
        assertEquals(1, sent.readUnsignedByte())
        assertEquals(0, sent.readUnsignedByte())
        assertEquals(5, sent.readUnsignedByte())
        assertEquals(1, sent.readUnsignedByte())
        assertEquals(0, sent.readUnsignedByte())
        assertEquals(3, sent.readUnsignedByte())
        val host = ByteArray(sent.readUnsignedByte())
        sent.readFully(host)
        assertEquals("survey.example", String(host, StandardCharsets.UTF_8))
        assertEquals(443, sent.readUnsignedShort())
    }

    @Test fun usernamePasswordAuthIsNegotiatedBeforeConnect() {
        val output = ByteArrayOutputStream()
        Socks5Protocol.connect(
            ByteArrayInputStream(byteArrayOf(5, 2, 1, 0) + reply(0).copyOfRange(2, 12)),
            output, "example.com", 443, "user", "pass"
        )
        val sent = DataInputStream(ByteArrayInputStream(output.toByteArray()))
        assertEquals(5, sent.readUnsignedByte())
        assertEquals(1, sent.readUnsignedByte())
        assertEquals(2, sent.readUnsignedByte())
        assertEquals(1, sent.readUnsignedByte())
        assertEquals(4, sent.readUnsignedByte())
        val user = ByteArray(4); sent.readFully(user)
        assertEquals("user", String(user, StandardCharsets.UTF_8))
        assertEquals(4, sent.readUnsignedByte())
        val pass = ByteArray(4); sent.readFully(pass)
        assertEquals("pass", String(pass, StandardCharsets.UTF_8))
        assertEquals(5, sent.readUnsignedByte())
    }

    @Test fun refusesNoAuthFallbackWhenCredentialsWereProvided() {
        assertThrows(IllegalStateException::class.java) {
            Socks5Protocol.connect(ByteArrayInputStream(reply(0)), ByteArrayOutputStream(),
                "example.com", 443, "user", "pass")
        }
    }

    @Test fun rejectsFailedUsernamePasswordAuthentication() {
        val response = byteArrayOf(5, 2, 1, 1)
        assertThrows(IllegalStateException::class.java) {
            Socks5Protocol.connect(ByteArrayInputStream(response), ByteArrayOutputStream(),
                "example.com", 443, "user", "pass")
        }
    }

    @Test fun rejectsUpstreamConnectFailure() {
        assertThrows(IllegalStateException::class.java) {
            Socks5Protocol.connect(ByteArrayInputStream(reply(0, 5)), ByteArrayOutputStream(),
                "example.com", 443)
        }
    }

    @Test fun rejectsUnpairedCredentialsAndInvalidPorts() {
        assertThrows(IllegalArgumentException::class.java) {
            Socks5Protocol.connect(ByteArrayInputStream(byteArrayOf()), ByteArrayOutputStream(),
                "example.com", 443, "", "password")
        }
        assertThrows(IllegalArgumentException::class.java) {
            Socks5Protocol.connect(ByteArrayInputStream(byteArrayOf()), ByteArrayOutputStream(),
                "example.com", 0)
        }
    }

    @Test fun sendsIpv4LiteralWithoutDomainDns() {
        val output = ByteArrayOutputStream()
        Socks5Protocol.connect(ByteArrayInputStream(reply(0)), output, "192.0.2.10", 8443)
        val sent = output.toByteArray()
        val connectOffset = 3
        assertArrayEquals(byteArrayOf(5, 1, 0, 5, 1, 0, 1, 192.toByte(), 0, 2, 10, 0x20, -5),
            sent.copyOfRange(0, connectOffset + 10))
    }
}
