package com.ghader.browser

/**
 * Fail-closed decision for the GeckoView browser network.
 *
 * GeckoView traffic is protected only by the per-app SOCKS5 VPN. The legacy
 * WebView proxy relay does not configure GeckoView and must never be accepted
 * as evidence that browser traffic is proxied.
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

        // GeckoView currently supports proxy routing only through the SOCKS5 VPN.
        // Keep relayReady in the signature for compatibility, but never trust it.
        return profileType != "SOCKS5" || !vpnReady
    }
}
