# GeckoView proxy feasibility — mandatory design gate

## Finding

GeckoView does not expose a first-class public Android API for setting a proxy directly on the runtime. However, Mozilla documents an official GeckoView WebExtension integration path: a built-in extension can be packaged in the APK, installed with `WebExtensionController.ensureBuiltIn`, and connected to native app code through `WebExtension.MessageDelegate`.

The Firefox WebExtensions proxy API supports per-request SOCKS5 routing. A `proxy.ProxyInfo` can specify `type: "socks"`, host, port, username, password and `proxyDNS: true`. Firefox for Android documents full support for the proxy API from version 146. GeckoView 161 is newer, but this must still be verified inside the exact GeckoView build used by Ghader.

Sources:
- https://mozilla.github.io/geckoview/consumer/docs/web-extensions
- https://mozilla.github.io/geckoview/javadoc/mozilla-central/org/mozilla/geckoview/WebExtensionController.html
- https://developer.mozilla.org/en-US/docs/Mozilla/Add-ons/WebExtensions/API/proxy/ProxyInfo
- https://developer.mozilla.org/en-US/docs/Mozilla/Add-ons/WebExtensions/API/proxy/onRequest
- https://developer.mozilla.org/en-US/docs/Mozilla/Add-ons/WebExtensions/API/proxy

## Proposed SOCKS5 route

The current prototype packages a built-in extension under `app/src/main/assets/ghader_proxy/`.

- The extension handles browser proxy decisions using `browser.proxy.onRequest`.
- It returns a SOCKS5 ProxyInfo containing the endpoint, optional username/password, and `proxyDNS: true`.
- The trailing `null` in the returned proxy list explicitly prevents failover to the browser's default proxy.
- The app passes the active profile to the extension over GeckoView native messaging. The profile is read from Keystore-backed encrypted storage; the extension keeps credentials in memory only and does not write them to extension storage or logs.
- Required mode starts with a loopback blackhole proxy. If the native messaging port disconnects or the profile is invalid, the extension returns to blocked mode.
- In proxy-required mode, the extension also disables WebRTC peer connections and speculative network prediction/DNS pre-resolution through the WebExtensions privacy API. It captures and restores the previous settings only when the user explicitly selects normal mode.
- Normal mode is an explicit user-selected mode and is configured separately.

This route may eliminate the need for the local HTTP CONNECT relay for SOCKS5. It is still a prototype: the extension APIs, credential negotiation, proxy DNS behavior, and fail-closed behavior must be verified in GeckoView 161 on a physical Android device before relying on them.

Important: `webRequest.onAuthRequired` is not used for SOCKS5 credentials; Mozilla documents that it is only called for HTTP/HTTPS proxy authentication, not SOCKS proxy authentication.

## Audit of the current Ghader baseline

- `MainActivity` is still the launcher and uses Android WebView. The GeckoView activity is an isolated, non-launcher probe.
- `GhaderVpnService` installs default IPv4 and IPv6 TUN routes. It routes traffic from the device, not only Ghader Browser. It must not be presented or used as the requested browser-only proxy mode.
- `LocalProxyRelay` binds to loopback, but currently accepts HTTP `CONNECT` only and returns 501 for other methods. Plain HTTP proxy requests are not supported by this legacy WebView relay.
- MainActivity blocks DownloadManager downloads while proxy-required mode is enabled because Android DownloadManager does not inherit the WebView proxy route. This is safer than silently downloading outside the proxy, but downloads need a browser-owned proxied implementation before production.

## Required acceptance tests

1. Confirm `proxy.onRequest` runs in the exact GeckoView 161 Android build and that the built-in extension's `proxy` permission is honored.
2. Confirm SOCKS5 RFC 1929 username/password authentication with valid and invalid credentials.
3. Capture DNS traffic and prove that remote names are sent to the SOCKS server (domain-name ATYP) and not resolved locally.
4. Prove that proxy failure, timeout, invalid credentials, native bridge disconnect, extension restart and app process death never fall back to direct networking.
5. Verify that WebRTC peer connections and speculative DNS pre-resolution are disabled in proxy mode, then test QUIC/UDP, WebSockets, workers, service workers, redirects, subresources, IPv4 and IPv6. Disable or block any traffic type that cannot be safely proxied.
6. Verify downloads use the same browser proxy route or are blocked while proxy-required mode is enabled.
7. Verify normal mode only becomes direct after explicit user selection.
8. Verify unrelated device apps remain unaffected; do not use the device-wide `GhaderVpnService` for browser-only mode.
9. Verify separate persistent/private profile storage and reliable Quick Wipe.

## Stop conditions

Reject GeckoView as Ghader's production engine if:
- the built-in extension proxy API is unavailable or unreliable in the pinned GeckoView build;
- SOCKS5 authentication or remote DNS cannot be proven on device;
- any direct fallback or DNS leak is observed;
- WebRTC/UDP or another browser-owned path can bypass the proxy and cannot be disabled safely;
- GeckoView runtime traffic cannot be isolated from unrelated device traffic;
- private browsing/profile storage cannot be reliably separated and wiped.

## Current status

The GeckoView engine probe remains isolated and non-launcher. The existing launcher remains the WebView baseline. No production proxy support is claimed.

The build branch now pins GeckoView `161.0.20261130185826`, AGP 9.3.1, Gradle 9.5.0, JDK 17 and Android API 37.0. AGP 9 uses built-in Kotlin, so the external `org.jetbrains.kotlin.android` plugin remains removed. The Kotlin Gradle Plugin runtime is explicitly pinned to 2.4.21 to match current Kotlin metadata. GitHub Actions is checking the updated build and proxy extension. Physical-device acceptance tests remain mandatory.
