package com.ghader.browser

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProxyTrafficPolicyTest {
    @Test fun socks5RequiresLiveVpnEvenIfLegacyRelayLooksReady() {
        assertTrue(
            ProxyTrafficPolicy.isBlocked(
                proxyRequired = true,
                profileType = "SOCKS5",
                relayReady = true,
                vpnReady = false,
                unavailable = false
            )
        )
    }

    @Test fun socks5AllowsTrafficOnlyWhenVpnIsLive() {
        assertFalse(
            ProxyTrafficPolicy.isBlocked(
                proxyRequired = true,
                profileType = "SOCKS5",
                relayReady = false,
                vpnReady = true,
                unavailable = false
            )
        )
    }

    @Test fun legacyProxyCanUseItsRelayWithoutVpn() {
        assertFalse(
            ProxyTrafficPolicy.isBlocked(
                proxyRequired = true,
                profileType = "HTTP",
                relayReady = true,
                vpnReady = false,
                unavailable = false
            )
        )
    }

    @Test fun missingLegacyRelayAndVpnFailsClosed() {
        assertTrue(
            ProxyTrafficPolicy.isBlocked(
                proxyRequired = true,
                profileType = "HTTP",
                relayReady = false,
                vpnReady = false,
                unavailable = false
            )
        )
    }

    @Test fun missingRequiredProfileFailsClosedEvenIfLegacyRelayLooksReady() {
        assertTrue(
            ProxyTrafficPolicy.isBlocked(
                proxyRequired = true,
                profileType = null,
                relayReady = true,
                vpnReady = false,
                unavailable = false
            )
        )
    }

    @Test fun unsupportedRequiredProfileFailsClosed() {
        assertTrue(
            ProxyTrafficPolicy.isBlocked(
                proxyRequired = true,
                profileType = "UNKNOWN",
                relayReady = true,
                vpnReady = true,
                unavailable = false
            )
        )
    }

    @Test fun directModeIsAllowedUnlessExplicitlyUnavailable() {
        assertFalse(
            ProxyTrafficPolicy.isBlocked(
                proxyRequired = false,
                profileType = null,
                relayReady = false,
                vpnReady = false,
                unavailable = false
            )
        )
        assertTrue(
            ProxyTrafficPolicy.isBlocked(
                proxyRequired = false,
                profileType = null,
                relayReady = false,
                vpnReady = false,
                unavailable = true
            )
        )
    }
}
