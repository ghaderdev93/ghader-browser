package com.ghader.browser

import java.net.InetAddress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test

class VpnRoutePlannerTest {
    private fun matches(route: VpnRoutePrefix, address: InetAddress): Boolean {
        val routeBytes = route.address.address
        val addressBytes = address.address
        if (routeBytes.size != addressBytes.size) return false
        val fullBytes = route.prefixLength / 8
        val remainingBits = route.prefixLength % 8
        for (index in 0 until fullBytes) {
            if (routeBytes[index] != addressBytes[index]) return false
        }
        if (remainingBits > 0) {
            val mask = (0xff shl (8 - remainingBits)) and 0xff
            if ((routeBytes[fullBytes].toInt() and mask) !=
                (addressBytes[fullBytes].toInt() and mask)) return false
        }
        return true
    }

    private fun assertExactlyOneRoute(routes: List<VpnRoutePrefix>, address: String) {
        val target = InetAddress.getByName(address)
        assertEquals(1, routes.count { matches(it, target) })
    }

    @Test fun ipv4EndpointIsTheOnlyIpv4AddressOutsideTunnel() {
        val routes = VpnRoutePlanner.routesExcluding("203.0.113.9")
        assertEquals(33, routes.size)
        assertTrue(routes.any { it.address.address.size == 16 && it.prefixLength == 0 })
        assertTrue(routes.none { matches(it, InetAddress.getByName("203.0.113.9")) })
        assertExactlyOneRoute(routes, "203.0.113.8")
        assertExactlyOneRoute(routes, "203.0.113.10")
        assertExactlyOneRoute(routes, "8.8.8.8")
        assertExactlyOneRoute(routes, "2001:db8::1")
    }

    @Test fun ipv6EndpointIsTheOnlyIpv6AddressOutsideTunnel() {
        val routes = VpnRoutePlanner.routesExcluding("2001:db8::9")
        assertEquals(129, routes.size)
        assertTrue(routes.any { it.address.address.size == 4 && it.prefixLength == 0 })
        assertTrue(routes.none { matches(it, InetAddress.getByName("2001:db8::9")) })
        assertExactlyOneRoute(routes, "2001:db8::8")
        assertExactlyOneRoute(routes, "2001:db8::a")
        assertExactlyOneRoute(routes, "2606:4700:4700::1111")
        assertExactlyOneRoute(routes, "8.8.8.8")
    }

    @Test fun endpointExclusionUsesExactHostPrefixForBothIpFamilies() {
        val ipv4 = VpnRoutePlanner.endpointPrefix("203.0.113.9")
        assertEquals(32, ipv4.prefixLength)
        assertTrue(matches(ipv4, InetAddress.getByName("203.0.113.9")))
        assertTrue(!matches(ipv4, InetAddress.getByName("203.0.113.8")))

        val ipv6 = VpnRoutePlanner.endpointPrefix("2001:db8::9")
        assertEquals(128, ipv6.prefixLength)
        assertTrue(matches(ipv6, InetAddress.getByName("2001:db8::9")))
        assertTrue(!matches(ipv6, InetAddress.getByName("2001:db8::8")))
    }

    @Test fun rejectsHostnamesAndMalformedAddresses() {
        assertThrows(IllegalArgumentException::class.java) {
            VpnRoutePlanner.routesExcluding("proxy.example.com")
        }
        assertThrows(IllegalArgumentException::class.java) {
            VpnRoutePlanner.routesExcluding("300.1.1.1")
        }
        assertThrows(IllegalArgumentException::class.java) {
            VpnRoutePlanner.routesExcluding("fe80::1%wlan0")
        }
    }
}
