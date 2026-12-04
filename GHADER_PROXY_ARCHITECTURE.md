# Ghader browser engine and proxy architecture decision

Status: implementation plan; not a production approval.

## Decision

Use GeckoView as the browser rendering engine, but do not rely on the WebExtension proxy API as the only fail-closed boundary.

The candidate proxy-required architecture is:

1. The Android app owns a per-app VpnService TUN.
2. VpnService.Builder.addAllowedApplication(packageName) limits the VPN route to the Ghader Browser package. Other Android apps must not be added.
3. The TUN is consumed by the pinned Hev SOCKS5 tunnel engine.
4. The SOCKS5 endpoint is excluded as an exact IP host route so the tunnel's own upstream connection does not recurse into its TUN.
5. Both IPv4 and IPv6 must be covered, except for the exact upstream SOCKS5 endpoint.
6. Hev receives the configured username/password and maps DNS through its remote SOCKS5 path.
7. If the TUN is established but Hev fails or stops, keep the TUN installed and do not clear routes or return the app to direct networking. A user-requested switch to direct mode must be an explicit stop action.
8. GeckoView uses the app's normal Android network stack; the per-app VPN is the single routing boundary. Do not simultaneously configure a second independent GeckoView WebExtension proxy unless a tested design requires it.

## Why not WebExtension proxy alone?

Mozilla Bug 2028103 documents a case where an extension-selected proxy can fall back to the browser's default proxy after failure. The issue is still open. Although MDN documents a null terminator for proxy failover lists, the bug discussion shows that null is not a dependable request-cancellation mechanism. Therefore the current extension prototype is not accepted as the security boundary.

References:
- https://bugzilla.mozilla.org/show_bug.cgi?id=2028103
- https://developer.mozilla.org/en-US/docs/Mozilla/Add-ons/WebExtensions/API/proxy/onRequest
- https://developer.android.com/reference/android/net/VpnService
- https://github.com/heiher/hev-socks5-tunnel

## Current repository facts

- MainActivity remains the launcher and still renders pages with Android WebView; GeckoViewEngineProbeActivity is a separate non-launcher probe.
- The MainActivity SOCKS5 selection flow is now connected to activateForVpn() and GhaderVpnService rather than installing the legacy WebView relay for normal proxy activation.
- Startup clears any persisted active bit and waits for a fresh service health signal before allowing proxy-required browsing.
- GhaderVpnService calls addAllowedApplication(packageName), installs dual-stack routes, and excludes the numeric SOCKS5 endpoint.
- VpnRoutePlannerTest checks exact endpoint exclusion and route coverage for both IP families.
- Socks5ProtocolTest checks SOCKS5 authentication negotiation, remote-domain ATYP, and failure cases.
- The JavaScript extension tests validate policy state only; they do not prove GeckoView networking or fail-closed behavior.
- No production GeckoView migration or device-level VPN acceptance is complete.

## Required implementation sequence

1. Build the GeckoView browser activity using the existing professional browser controls, then migrate the launcher only after engine/network acceptance.
2. The saved encrypted SOCKS5 profile is now connected to the per-app VPN service; keep credentials out of WebExtension messages and logs.
3. The app now clears stale persisted VPN-active state and waits for a fresh service health signal before allowing proxy-required browsing. Verify this lifecycle on device.
4. In direct mode, start browsing only after the user explicitly selects direct mode and the VPN has been stopped.
5. Move tabs, navigation, history, bookmarks, downloads and clear-data behavior to GeckoView APIs. Block downloads until they can use the same protected app route.
6. Implement profile separation and private-session lifecycle; do not claim isolation until storage/cookie/cache separation and Quick Wipe are tested.
7. Run automated unit tests and CI build after every change.

## Device acceptance gate

Do not release a final APK until all of these pass on a physical Android device and with a real SOCKS5 account:

- Valid and invalid SOCKS5 authentication.
- Proxy server hostname/IP reachability and IPv4/IPv6 endpoint exclusion.
- DNS capture proving remote name resolution; no direct DNS query from the device.
- TCP, UDP, QUIC, WebRTC, WebSocket, workers, redirects, subresources and IPv6 route checks.
- Kill the proxy, block its endpoint, revoke VPN permission, stop the native engine, force-stop the app, reboot the device and toggle Wi-Fi/mobile data; in proxy-required mode no Ghader request may escape directly.
- Verify other installed apps retain their normal route and do not enter Ghader's TUN.
- Verify Android VPN lifecycle, service restart and notification behavior on Android 10+.
- Verify downloads are proxied or deliberately blocked.
- Verify normal mode is only enabled by explicit user choice.
- Verify private mode and separate profiles do not share cookies, cache, history or storage; verify Quick Wipe.
- Inspect packet captures and server-side logs for leaks and unexpected destinations.

Passing CI is not a substitute for these device tests.
