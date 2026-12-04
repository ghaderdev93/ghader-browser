# Ghader Browser — Cromite engine migration

## Goal

Replace the current Android WebView shell with a native Android browser built from the Cromite/Chromium source tree. Ghader must be a branded Cromite-based browser, not a WebView that imitates Cromite.

## Pinned upstream starting point

- Upstream: https://github.com/uazo/cromite
- Upstream branch: master
- Cromite release base recorded in `build/RELEASE`: `153.0.8010.37`
- Build configuration: `build/cromite.gn_args`
- Patch order: `build/patches/cromite_patches_list.txt`
- Official build instructions: `docs/HOW_TO_BUILD.md`
- Official build workflow: `.github/workflows/build_cromite.yaml`

The upstream project already carries an Android proxy-configuration patch (`Add-a-proxy-configuration-page.patch`) exposing `chrome://proxy` and proxy settings. This is a useful native starting point, but it does not by itself satisfy Ghader's SOCKS5 authentication, connection diagnostics, or fail-closed requirements.

## Ghader requirements to port into the Chromium browser

1. Native Cromite browser UI and navigation (tabs, address/search bar, bookmarks, history, downloads, settings).
2. Google as the default search engine; user-selectable search engine later.
3. Arabic RTL presentation for Ghader-owned UI, with English/Arabic language support.
4. Proxy screen with only the practical fields: host/IP, port, username, password, and Connect.
5. SOCKS5 first, including username/password authentication and remote DNS; retain HTTP/HTTPS proxy support only where it does not complicate the main flow.
6. Two explicit network modes:
   - Proxy-only: browser traffic must not silently fall back to direct connections when the proxy is unavailable.
   - Normal browsing: direct device network, with proxy disabled.
7. Connection test: observed IP, country/region/city/postal code when available, ISP/ASN, timezone comparison, and VPN/proxy/Tor/hosting indicators. Label third-party classification as indicative, not proof of anonymity.
8. Keep proxy credentials in Android Keystore-backed encrypted storage; never log credentials.
9. Do not claim DNS/WebRTC/UDP protection or system-wide kill-switch guarantees until independently tested on physical Android devices.

## Migration approach

- Treat Cromite's Chromium source and patch stack as the browser engine and browser UI baseline.
- Port Ghader's proxy profile model and SOCKS5 protocol logic into Chromium's native network/proxy layer; do not route browser traffic through an Android WebView or a separate app wrapper.
- Reconcile the existing Cromite proxy configuration patch with the Ghader UI and SOCKS5 authentication requirements instead of creating a second competing proxy settings page.
- Implement the proxy-only mode at the network-service/proxy-resolution layer so all browser requests (main frames, subresources, service workers, downloads, and browser-owned requests) obey the same policy.
- Add explicit failure handling and tests proving that proxy failure does not switch to DIRECT.
- Preserve Cromite privacy/ad-blocking patches and upstream security updates; record all Ghader patches separately and apply them after the upstream patch list.
- Build arm64 first, then add arm32/x64 only after arm64 passes.

## Build constraints and release gates

Cromite is a full Chromium source build, not a small Gradle dependency. Follow the upstream Docker/depot_tools build process and pin the upstream revision and container image. Do not attempt to compile Chromium inside the existing lightweight Android Gradle CI runner.

A release is not complete until:
- The native Cromite-based arm64 APK builds reproducibly.
- Ghader branding, Arabic UI, Google search, bookmarks/history/downloads work.
- SOCKS5 authenticated browsing and proxy diagnostics pass integration tests.
- Proxy outage tests confirm no direct fallback in proxy-only mode.
- Normal mode works after disconnecting the proxy.
- APK is signed and install-tested on a physical Android 10+ device.
- DNS, IPv6, WebRTC/UDP, downloads, and app-background behavior are separately tested and accurately documented.

## Current status

This branch records the agreed migration target and verified upstream integration points. It does not yet contain the Chromium source tree, a Ghader Cromite patch series, or a Cromite-based APK. The existing WebView APK must not be described as Cromite.
