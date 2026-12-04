package com.ghader.browser

import java.net.Inet6Address
import java.net.InetAddress

/**
 * Builds VPN routes that cover both IP families while excluding only the
 * numeric SOCKS5 server address. This lets the VPN process itself use its
 * upstream SOCKS socket without excluding the whole app UID from the VPN.
 */
internal data class VpnRoutePrefix(val address: InetAddress, val prefixLength: Int)

internal object VpnRoutePlanner {
    fun endpointPrefix(host: String): VpnRoutePrefix {
        val address = parseIpLiteral(host)
        return VpnRoutePrefix(address, address.address.size * 8)
    }

    fun routesExcluding(host: String): List<VpnRoutePrefix> {
        val excluded = endpointPrefix(host).address
        val ipv4Any = InetAddress.getByAddress(byteArrayOf(0, 0, 0, 0))
        val ipv6Any = InetAddress.getByAddress(ByteArray(16))
        return if (excluded.address.size == 4) {
            coveringAllExcept(excluded.address) + VpnRoutePrefix(ipv6Any, 0)
        } else {
            listOf(VpnRoutePrefix(ipv4Any, 0)) + coveringAllExcept(excluded.address)
        }
    }

    private fun parseIpLiteral(value: String): InetAddress {
        val host = value.trim()
        require(host.isNotEmpty() && !host.contains('%')) { "SOCKS server must be a plain IP literal" }
        if (!host.contains(':')) {
            val parts = host.split('.')
            require(parts.size == 4 && parts.all { part ->
                part.isNotEmpty() && part.length <= 3 && part.all { it in '0'..'9' } &&
                    (part.toIntOrNull() ?: -1) in 0..255
            }) { "SOCKS server must be an IPv4 or IPv6 literal" }
            return InetAddress.getByAddress(parts.map { it.toInt().toByte() }.toByteArray())
        }
        val parsed = InetAddress.getByName(host)
        require(parsed is Inet6Address) { "Invalid IPv6 SOCKS server address" }
        return parsed
    }

    /**
     * The prefixes are the disjoint sibling branches along the excluded
     * address's path in the binary address tree. Their union is every address
     * in that family except the one exact SOCKS server address.
     */
    private fun coveringAllExcept(excluded: ByteArray): List<VpnRoutePrefix> {
        val totalBits = excluded.size * 8
        return (0 until totalBits).map { bitIndex ->
            val prefixLength = bitIndex + 1
            val route = excluded.copyOf()
            val byteIndex = bitIndex / 8
            val bitInByte = 7 - (bitIndex % 8)
            route[byteIndex] = (route[byteIndex].toInt() xor (1 shl bitInByte)).toByte()

            val completeBytes = prefixLength / 8
            val remainingBits = prefixLength % 8
            val firstHostByte = if (remainingBits == 0) completeBytes else completeBytes + 1
            if (remainingBits != 0) {
                val mask = (0xff shl (8 - remainingBits)) and 0xff
                route[completeBytes] = (route[completeBytes].toInt() and mask).toByte()
            }
            for (index in firstHostByte until route.size) route[index] = 0

            VpnRoutePrefix(InetAddress.getByAddress(route), prefixLength)
        }
    }
}
