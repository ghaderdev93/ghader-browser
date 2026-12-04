package com.ghader.browser

/**
 * Pure fail-closed decision for browser navigation.
 *
 * SOCKS5 is supported through the per-app VPN only. A leftover WebView relay
 * must not be treated as proof that the SOCKS5 tunnel is healthy.
 */
internal object ProxyTrafficPolicy {
    fun isBlocked(
        proxyRequired: Boolean,
        profileType: String?,
        relayReady: Boolean,
        vpnReady: Boolean,
        unavailable: Boolean
    ): Boolean {
        if (unavailable) return true
        if (!proxyRequired) return false

        return if (profileType == "SOCKS5") {
            !vpnReady
        } else {
            !relayReady && !vpnReady
        }
    }
}
