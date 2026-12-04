package com.ghader.browser

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.charset.StandardCharsets

/** SOCKS5 negotiation and CONNECT framing, isolated for deterministic JVM tests. */
internal object Socks5Protocol {
    fun connect(
        inputStream: InputStream,
        outputStream: OutputStream,
        host: String,
        port: Int,
        username: String = "",
        password: String = ""
    ) {
        require(port in 1..65535) { "Invalid SOCKS5 destination port" }
        val hostBytes = host.toByteArray(StandardCharsets.UTF_8)
        require(hostBytes.isNotEmpty() && hostBytes.size <= 255) { "Destination host is too long" }
        require(host.none { it.isISOControl() }) { "Invalid SOCKS5 destination host" }

        val input = DataInputStream(inputStream)
        val output = DataOutputStream(outputStream)
        val hasCredentials = username.isNotEmpty() || password.isNotEmpty()
        require(!hasCredentials || username.isNotEmpty()) { "SOCKS5 username is required when a password is supplied" }
        val user = username.toByteArray(StandardCharsets.UTF_8)
        val pass = password.toByteArray(StandardCharsets.UTF_8)
        if (hasCredentials) {
            require(user.size in 1..255 && pass.size <= 255) { "SOCKS5 credentials length invalid" }
        }

        output.write(byteArrayOf(5, 1, if (hasCredentials) 2 else 0))
        output.flush()
        val version = input.readUnsignedByte()
        val method = input.readUnsignedByte()
        val expectedMethod = if (hasCredentials) 2 else 0
        if (version != 5 || method != expectedMethod) {
            throw IllegalStateException("SOCKS5 authentication method rejected")
        }

        if (hasCredentials) {
            output.writeByte(1)
            output.writeByte(user.size)
            output.write(user)
            output.writeByte(pass.size)
            output.write(pass)
            output.flush()
            if (input.readUnsignedByte() != 1 || input.readUnsignedByte() != 0) {
                throw IllegalStateException("SOCKS5 username/password authentication failed")
            }
        }

        // ATYP=3 sends the hostname to the proxy for remote DNS resolution.
        output.writeByte(5)
        output.writeByte(1)
        output.writeByte(0)
        output.writeByte(3)
        output.writeByte(hostBytes.size)
        output.write(hostBytes)
        output.writeShort(port)
        output.flush()

        val replyVersion = input.readUnsignedByte()
        val reply = input.readUnsignedByte()
        val reserved = input.readUnsignedByte()
        val addressType = input.readUnsignedByte()
        if (reserved != 0) throw IllegalStateException("Invalid SOCKS5 reserved field")
        when (addressType) {
            1 -> skipFully(input, 4)
            3 -> skipFully(input, input.readUnsignedByte())
            4 -> skipFully(input, 16)
            else -> throw IllegalStateException("Invalid SOCKS5 address response")
        }
        input.readUnsignedShort()
        if (replyVersion != 5 || reply != 0) {
            throw IllegalStateException("SOCKS5 CONNECT failed with code $reply")
        }
    }

    private fun skipFully(input: DataInputStream, count: Int) {
        repeat(count) {
            if (input.read() < 0) throw IllegalStateException("Truncated SOCKS5 response")
        }
    }
}
