package com.ghader.browser

import java.io.ByteArrayOutputStream
import java.io.InputStream

/** Pure HTTP CONNECT parsing helpers, kept separate for JVM unit tests. */
internal object ProxyProtocol {
    fun parseAuthority(value: String): Pair<String, Int> {
        if (value.startsWith("[")) {
            val close = value.indexOf(']')
            require(close > 0 && value.getOrNull(close + 1) == ':') { "Invalid IPv6 CONNECT target" }
            val port = value.substring(close + 2).toIntOrNull()
                ?: throw IllegalArgumentException("Invalid CONNECT port")
            require(port in 1..65535) { "Invalid CONNECT port" }
            val host = value.substring(1, close)
            require(host.contains(':') && host.all { it.isLetterOrDigit() || it == ':' || it == '.' }) { "Invalid IPv6 CONNECT host" }
            return host to port
        }
        val colon = value.lastIndexOf(':')
        require(colon > 0 && value.indexOf(':') == colon) { "Invalid CONNECT target" }
        val port = value.substring(colon + 1).toIntOrNull()
            ?: throw IllegalArgumentException("Invalid CONNECT port")
        require(port in 1..65535) { "Invalid CONNECT port" }
        val host = value.substring(0, colon)
        require(host.isNotBlank() && host.all { it.isLetterOrDigit() || it == '.' || it == '-' || it == '_' }) { "Invalid CONNECT host" }
        return host to port
    }

    fun formatAuthority(host: String, port: Int): String {
        require(port in 1..65535) { "Invalid CONNECT port" }
        require(host.isNotBlank() && host.none { it.isWhitespace() || it.isISOControl() || it == '/' || it.code == 92 || it == '@' || it == '?' || it == '#' }) { "Invalid CONNECT host" }
        val formattedHost = if (host.contains(':') && !host.startsWith("[")) "[$host]" else host
        return "$formattedHost:$port"
    }

    fun readHeader(input: InputStream, maxBytes: Int = 65_536): ByteArray? {
        require(maxBytes >= 4)
        val out = ByteArrayOutputStream()
        var matched = 0
        while (out.size() < maxBytes) {
            val value = input.read()
            if (value < 0) {
                return if (out.size() == 0) null
                else throw IllegalStateException("Truncated HTTP header")
            }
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
}
