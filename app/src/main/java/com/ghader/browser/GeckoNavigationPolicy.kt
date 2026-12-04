package com.ghader.browser

import java.net.URI

/**
 * Restricts app-initiated GeckoView top-level navigation to secure web URLs.
 * This is defense in depth for calls through GeckoTabController; it is not a
 * substitute for a NavigationDelegate covering redirects and page-initiated links.
 */
internal object GeckoNavigationPolicy {
    fun isAllowed(target: String): Boolean {
        if (target == "about:blank") return true
        val uri = runCatching { URI(target) }.getOrNull() ?: return false
        val port = uri.port
        return uri.scheme.equals("https", ignoreCase = true) &&
            !uri.host.isNullOrBlank() &&
            uri.rawUserInfo == null &&
            (port == -1 || port in 1..65535)
    }
}
