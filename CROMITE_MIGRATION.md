# Ghader Browser — Cromite engine migration

## Product goal

Replace the current Android WebView shell with a native Android browser built from the Cromite/Chromium source tree. Ghader must use the real Chromium engine and native browser architecture; it must not be a WebView imitation or a separate Cromite installation.

## Visual and interaction quality — release requirement

The interface must look and behave like a polished, production-grade modern mobile browser. The previous basic WebView UI is not an acceptable visual baseline.

- Use Cromite/Chromium's native Android browser UI as the foundation; customize it carefully for Ghader rather than rebuilding browser chrome as a crude collection of WebViews or oversized buttons.
- Deliver a restrained, premium visual system: consistent typography, spacing, iconography, color tokens, subtle motion, clear hierarchy, polished empty/loading/error states, and accessible touch targets.
- Support Arabic RTL and English LTR throughout Ghader-owned screens, including correct mirroring, text alignment, menus, dialogs, and form behavior.
- Provide light and dark themes, with a coherent Ghader brand identity that does not compromise the familiar browser interaction model.
- Keep the main browsing surface uncluttered: prominent address/search field, clear tab switcher, back/forward/reload controls, and a compact, well-organized menu.
- Use native-quality screens for tabs, bookmarks, history, downloads, settings, site permissions, privacy controls, and proxy management.
- The proxy experience should be simple and premium: host/IP, port, username, password, Connect/Disconnect, current mode, and a clear connection state. Advanced diagnostics belong on a separate details view.
- Do not ship placeholder pages, emoji-based navigation, inconsistent icon sets, debug-looking forms, or a visual mockup in place of working browser features.
- UI review on real Android phone sizes, both languages and themes, is a mandatory release gate.

## Pinned upstream starting point

- Upstream: https://github.com/uazo/cromite
- Upstream branch: master
- Cromite release base recorded in `build/RELEASE`: `153.0.8010.37`
- Build configuration: `build/cromite.gn_args`
- Patch order: `build/patches/cromite_patches_list.txt`
- Official build instructions: `docs/HOW_TO_BUILD.md`
- Official build workflow: `.github/workflows/build_cromite.yaml`

The upstream project already carries an Android proxy-configuration patch (`Add-a-proxy-configuration-page.patch`) exposing `chrome://proxy` and proxy settings. This is a useful native starting point, but it does not by itself satisfy Ghader's SOCKS5 authentication, connection diagnostics, or fail-closed requirements.

## Ghader browser features and security requirements

1. Native Cromite browser UI and navigation: tabs, address/search bar, bookmarks, history, downloads, settings, site permissions, and private/incognito browsing.
2. Google as the default search engine; keep the ability to change the search engine.
3. Arabic RTL and English LTR, with complete localization of Ghader-owned UI.
4. Per-profile browser data isolation. Profiles must not share cookies, local storage, cache, history, or site permissions. Persist profile data securely between launches, and make profile switching explicit.
5. Proxy screen with the practical fields: host/IP, port, username, password, and Connect/Disconnect.
6. SOCKS5 first, including username/password authentication and remote DNS. Retain HTTP/HTTPS proxy support only where it does not complicate the main flow.
7. Two explicit network modes:
   - Proxy-only: browser traffic must not silently fall back to direct connections when the proxy is unavailable.
   - Normal browsing: direct device network, with proxy disabled.
8. Enforce proxy-only at the Chromium network-service/proxy-resolution layer for main frames, subresources, workers, downloads, browser-owned requests, and DNS resolution. No hidden DIRECT fallback, including on proxy timeout, authentication failure, DNS failure, network changes, or app resume.
9. Connection test: observed public IP, country/region/city/postal code when available, ISP/ASN, timezone comparison, and VPN/proxy/Tor/hosting indicators. Third-party classification must be labeled indicative, not proof of anonymity.
10. Encrypt proxy credentials and sensitive profile metadata using Android Keystore-backed encryption. Never log credentials, authorization headers, or sensitive browsing data.
11. Preserve and validate Cromite's built-in ad/tracker blocking and privacy patches, including storage/network partitioning, reduced tracking surfaces, and hardened defaults. Keep blocklists updateable and show their update status.
12. Security hardening: HTTPS-only option/enforcement, valid certificate verification, strict origin/site isolation, secure DNS configuration, safe handling of downloads, blocked mixed content, and explicit permission prompts for camera/microphone/location/notifications.
13. Reduce fingerprinting surfaces carefully (including WebRTC, canvas/WebGL, user-agent/timezone controls where supported) without claiming complete fingerprint resistance. Avoid settings that make users uniquely identifiable.
14. Leak testing must separately cover DNS, IPv4/IPv6, WebRTC, UDP/QUIC, redirects, captive portals, downloads, background requests, and connectivity changes. Do not claim protection for a vector until verified.
15. Quick Wipe: a clearly accessible action to clear selected or all browsing data, cookies, cache, permissions, downloads metadata, and session artifacts. Confirm the scope before destructive actions.
16. Private mode must not persist browsing history or page snapshots. Explain any data that Android or the operating system may still retain.
17. Disable unnecessary telemetry, reporting, prefetching, speculative connections, and third-party integrations where compatible with the browser's function. Document any remaining outbound browser service requests.
18. Keep upstream security updates flowing; pin and record the exact Chromium/Cromite revision used for every build.

## Migration approach

- Treat Cromite's Chromium source and patch stack as the browser engine and browser UI baseline.
- Port Ghader's proxy profile model and SOCKS5 protocol logic into Chromium's native network/proxy layer; do not route browser traffic through an Android WebView or a separate app wrapper.
- Reconcile the existing Cromite proxy configuration patch with the Ghader UI and SOCKS5 authentication requirements instead of creating a second competing proxy settings page.
- Implement proxy-only mode at the network-service/proxy-resolution layer so every browser request obeys the same policy.
- Add explicit failure handling and automated tests proving that proxy failure never switches to DIRECT.
- Preserve Cromite privacy/ad-blocking patches and upstream security updates; record all Ghader patches separately and apply them after the upstream patch list.
- Build arm64 first, then add arm32/x64 only after arm64 passes.

## Build constraints and release gates

Cromite is a full Chromium source build, not a small Gradle dependency. Follow the upstream Docker/depot_tools build process and pin the upstream revision and container image. Do not attempt to compile Chromium inside the existing lightweight Android Gradle CI runner.

A release is not complete until:
- The native Cromite-based arm64 APK builds reproducibly.
- The visual design passes professional UI review on physical Android devices in Arabic/English and light/dark modes.
- Ghader branding, Google search, profiles, bookmarks/history/downloads, and site permissions work.
- SOCKS5 authenticated browsing and proxy diagnostics pass integration tests.
- Proxy outage tests confirm no direct fallback in proxy-only mode.
- Normal mode works after disconnecting the proxy.
- Profile isolation, private mode, Quick Wipe, and encrypted credential storage pass tests.
- DNS, IPv6, WebRTC/UDP, downloads, and background requests are separately tested and accurately documented.
- APK is signed and install-tested on a physical Android 10+ device.
- GPL-3.0 notices and corresponding source/build information are preserved for redistributed builds.

## Current status

This branch records the agreed migration target, product-quality UI requirements, security checklist, and verified upstream integration points. It does not yet contain the Chromium source tree, a Ghader Cromite patch series, or a Cromite-based APK. The existing WebView APK must not be described as Cromite.
