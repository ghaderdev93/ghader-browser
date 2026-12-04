# GeckoView proxy feasibility — mandatory design gate

## Finding

GeckoView does not expose a first-class public Android API for setting a proxy directly on the runtime. A built-in WebExtension can be packaged in the APK and connected to native app code through GeckoView's WebExtension integration.

Mozilla's WebExtensions proxy API describes SOCKS5 fields including host, port, username, password and `proxyDNS: true`. However, this API must **not** currently be treated as a proven fail-closed transport for Ghader.

A relevant Mozilla issue, [Bug 2028103](https://bugzilla.mozilla.org/show_bug.cgi?id=2028103), remains open and documents proxy fallback after an extension-selected proxy fails. The discussion also questions whether returning `null` or an array ending in `null` actually aborts a request; the browser networking implementation may interpret it as direct. Therefore, the prototype's `[proxy, null]` return value is not sufficient evidence that Ghader can guarantee no direct fallback.

Sources:
- https://mozilla.github.io/geckoview/consumer/docs/web-extensions
- https://mozilla.github.io/geckoview/javadoc/mozilla-central/org/mozilla/geckoview/WebExtensionController.html
- https://developer.mozilla.org/en-US/docs/Mozilla/Add-ons/WebExtensions/API/proxy/ProxyInfo
- https://developer.mozilla.org/en-US/docs/Mozilla/Add-ons/WebExtensions/API/proxy/onRequest
- https://bugzilla.mozilla.org/show_bug.cgi?id=2028103

## Current extension prototype

The prototype under `app/src/main/assets/ghader_proxy/`:
- Implements a SOCKS5 proxy decision listener.
- Passes host, port, optional credentials and remote-DNS preference.
- Starts with a loopback proxy endpoint and restores that policy after invalid configuration or native bridge disconnect.
- Disables WebRTC peer connections and speculative network prediction while proxy mode is requested.
- Keeps the profile credentials in extension memory rather than extension storage.

The automated Node tests exercise the extension's JavaScript policy and native-message state transitions only. They do **not** execute GeckoView's real network stack, authenticate against a real SOCKS5 server, capture DNS, or prove that a failed proxy cannot fall back to direct networking.

## Safer candidate architecture to validate

The repository also contains `GhaderVpnService`, which uses Android `VpnService` with `addAllowedApplication(packageName)` and the Hev SOCKS5 tunnel engine. This is a candidate for routing all traffic belonging to the Ghader app package through a TUN while leaving unrelated Android apps outside that VPN. It is not yet certified: upstream socket protection, route exclusions, DNS mapping, UDP behavior, process death, and fail-closed behavior still require device-level testing. Do not mix this per-app VPN route with WebExtension proxy routing until their interaction is explicitly designed and tested.

## Audit of the current Ghader baseline

- `MainActivity` is still the launcher and uses Android WebView. The GeckoView activity is an isolated, non-launcher probe.
- The existing WebView proxy manager uses `ProxyController` and a local relay; that path does not automatically configure GeckoView.
- `LocalProxyRelay` currently accepts HTTP CONNECT only and returns 501 for other methods.
- MainActivity blocks Android DownloadManager downloads while proxy-required mode is enabled because DownloadManager does not inherit the browser's proxy route.

## Required acceptance tests

1. Confirm GeckoView 161 launches reliably on a physical Android ARM64 device.
2. Confirm SOCKS5 RFC 1929 username/password authentication with valid and invalid credentials.
3. Capture DNS traffic and prove remote names are resolved by the SOCKS server rather than locally.
4. Prove that proxy failure, timeout, invalid credentials, native bridge disconnect, extension restart and app process death never fall back to direct networking.
5. Test QUIC/UDP, WebRTC, WebSockets, workers, service workers, redirects, subresources, IPv4 and IPv6. Disable or block any traffic type that cannot be safely routed.
6. Verify downloads use the same protected route or are blocked while proxy-required mode is enabled.
7. Verify normal mode only becomes direct after explicit user selection.
8. Verify unrelated device apps remain unaffected by Ghader's per-app VPN.
9. Verify separate persistent/private profile storage and reliable Quick Wipe.

## Stop conditions

Do not release a proxy-required production mode if:
- SOCKS5 authentication or remote DNS cannot be proven on device;
- any direct fallback or DNS leak is observed;
- UDP/WebRTC or another browser-owned path can bypass the proxy and cannot be disabled safely;
- the VPN engine cannot protect its upstream sockets and retain its routes during failure;
- private browsing/profile storage cannot be reliably separated and wiped.

## Current status

The GeckoView engine probe remains isolated and non-launcher. The production launcher is still the WebView baseline. No production GeckoView proxy support is claimed. The current CI checks extension policy transitions and builds the probe APK; physical-device acceptance remains mandatory.
