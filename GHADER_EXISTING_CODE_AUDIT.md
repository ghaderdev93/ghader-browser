# Audit of existing Ghader Android implementation before Cromite port

Audit basis: source files inspected on branch `cromite-engine-migration` on 2026-12-04. This is a source review, not a penetration test or physical-device verification.

## Executive decision

The current application is a WebView browser with a separate Android VpnService implementation. It is not a native Chromium/Cromite browser. Some protocol and encrypted-storage code may inform the migration, but the WebView-specific proxy path must not be copied as the production Chromium proxy architecture.

## Source inventory

| Component | Observed implementation | Migration decision |
|---|---|---|
| `MainActivity.kt` | Android Activity builds browser UI and hosts Android WebViews; tab objects each contain a WebView. | UI reference only. Replace browser engine surface with native Chromium Android browser UI and browser contexts. |
| `ProxyProfiles.kt` | Stores proxy profiles via `SecureStorage`; activates AndroidX WebView `ProxyController` process-wide; starts a loopback relay. | Preserve validated profile model concepts; replace WebView override and relay with native Chromium proxy configuration. |
| `LocalProxyRelay.kt` | Local HTTP proxy accepts CONNECT only and tunnels to HTTP/HTTPS/SOCKS5 upstream. | Do not use as Chromium network-service integration. It is not a general HTTP forward proxy and does not cover every Chromium-owned request. |
| `Socks5Protocol.kt` | SOCKS5 negotiation, optional RFC 1929 username/password, CONNECT, and domain-name ATYP for remote DNS. | Candidate for isolated protocol tests/reference only; native Chromium should use its supported proxy/authentication stack. |
| `SecureStorage.kt` | AES-GCM metadata encryption with an Android Keystore key; corrupted data is removed and defaults returned. | Reuse design principles; review key lifecycle, backup behavior, and secret-specific handling before port. |
| `GhaderVpnService.kt` | Android `VpnService` plus Hev SOCKS5 engine, TUN interface, foreground notification, health polling, and a temporary YAML config. | Separate feature from browser-only proxy. Review scope carefully; do not silently enable device-wide VPN for a browser-only choice. |
| `VpnRoutePlanner.kt` | Computes routes excluding the numeric SOCKS server endpoint for tunnel routing. | Keep as reference for separately approved system-VPN mode; add extensive route tests before reuse. |

## Important findings and boundaries

### 1. WebView proxy is not a Chromium proxy implementation
- `ProxyController` applies a WebView process-wide override, not an independent proxy per tab or browser profile.
- The relay accepts CONNECT requests only. Plain HTTP forward-proxy requests are returned as 501, so this path is not equivalent to Chromium's native proxy support.
- The browser's downloads and browser-owned traffic require separate verification; a page loading through WebView does not prove every network context follows the same route.
- Do not carry this relay into the native Chromium architecture as a substitute for network-service proxy support.

### 2. SOCKS5 implementation has useful protocol coverage, not browser-wide guarantees
- `Socks5Protocol.kt` negotiates no-auth or username/password and uses domain-name addressing for hostnames, which is the intended remote-DNS behavior.
- This unit does not prove Chromium uses it for every request, that all DNS is remote, or that QUIC/WebRTC/background contexts cannot bypass the proxy.
- The current relay resolves the configured upstream proxy hostname locally when opening its socket. The SOCKS5 remote-DNS property applies to destination hostnames, not necessarily the proxy endpoint hostname.

### 3. System VPN scope must be an explicit product choice
- `GhaderVpnService` installs default IPv4 and IPv6 routes in Android's VPN interface. This is device-level routing, not merely a proxy setting inside the browser.
- If the product requirement is browser-only proxying, this VPN service must not be started by that mode. Native Chromium proxy-only mode must be implemented separately.
- If a separate system-wide VPN mode is retained, it must be clearly named, opt-in, independently tested, and must explain Android's VPN consent and routing scope.

### 4. Credentials and temporary configuration
- Proxy profile JSON is stored through `SecureStorage`, which encrypts the serialized profile data with AES-GCM and an Android Keystore key.
- `GhaderVpnService` writes a temporary YAML file containing credentials for the native tunnel engine in app-private cache and attempts to restrict file permissions; the file lifecycle, crash cleanup, and secret exposure must be separately tested.
- The SOCKS5 username/password protocol itself does not encrypt credentials in transit. The upstream connection requires a trusted network or an encrypted transport to the proxy endpoint if that threat matters.
- Never place proxy credentials in Chromium command-line arguments, URLs, ordinary logs, diagnostics, or crash keys.

## Port requirements
1. Keep a strict separation between browser-only Proxy-only mode and any explicitly separate Android system-VPN mode.
2. Use Chromium's native proxy configuration and authentication path, not WebView `ProxyController` and not a loopback relay.
3. Prove that all NetworkContexts, profiles, private contexts, workers, service workers, downloads, and browser-owned requests follow the chosen policy.
4. Prove SOCKS5 remote DNS with server-side DNS logs; do not infer it from successful page loads.
5. Test process death, service death, Wi-Fi/mobile transitions, IPv4/IPv6, QUIC, WebRTC, and redirects for fail-closed behavior.
6. Treat existing source as implementation evidence only. No security property is marked passed without tests and observable evidence.

## Current verification status

- Android CI on the migration pull request completed successfully and uploaded the existing `ghader-browser-debug` artifact.
- That APK is still the current WebView application. It is not a Cromite build and must not be distributed as the completed native migration.
- No Chromium source checkout, Ghader Chromium patch series, native Cromite APK, physical-device leak test, or release signing has been completed.