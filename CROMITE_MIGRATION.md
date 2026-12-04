# Ghader Browser — Cromite engine migration

## Product identity and branding

- The shipped application name, launcher label, splash screen, browser chrome, settings, notifications, and user-facing About heading must identify the product as **Ghader Browser** only.
- Do not show Cromite as the app name, launcher name, product title, or default browser branding. Cromite/Chromium attribution and required GPL-3.0 notices must remain available in the open-source licenses/legal notices screen and distributed source materials.
- Keep a Ghader-owned application ID, signing identity, icons, colors, and update channel. Final Android application ID must be selected and checked before the first signed release; do not inherit Cromite's package ID.
- Google is the default search engine. The user may change it in settings.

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

## Provisional upstream candidate — NOT APPROVED FOR A SECURITY RELEASE

- Upstream: https://github.com/uazo/cromite
- Upstream branch inspected: `master`
- The upstream `build/RELEASE` file currently records `153.0.8010.37`.
- Upstream issue #3144 reports Chromium `159.0.8154.59`, but its report is for a Windows release and does not prove that a matching Android Cromite patch set/build image is ready.
- Upstream issue #3143 is an open community-maintenance/security concern. Its claims are not independently verified here, but they are a reason not to treat the old base as security-approved.
- Build configuration: `build/cromite.gn_args`
- Official build instructions: `docs/HOW_TO_BUILD.md`

**Gate:** before importing Chromium or producing an APK, verify an Android-compatible Cromite release, its exact Chromium commit, ordered patch list, matching Docker image and digest, and current security-fix status. Do not silently combine the 153 patch stack with Chromium 159 or call that build current/secure. If upstream cannot supply a maintained Android base, stop and evaluate a maintained Chromium base/fork rather than shipping stale Chromium.

The upstream project carries an Android proxy-configuration patch exposing `chrome://proxy`; it does not by itself satisfy Ghader's SOCKS5 authentication, diagnostics, or fail-closed requirements.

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
13. Reduce fingerprinting surfaces carefully. Start by preserving Cromite's upstream mitigations and verify them against the exact pinned revision. Areas to audit include:
   - Canvas and client-rectangle readout protections; audio fingerprinting mitigations.
   - WebGL and WebRTC exposure, including local IP address disclosure; default-deny or restricted behavior with per-site exceptions where required for compatibility.
   - Frozen/common User-Agent and Client Hints reduction; do not expose the exact device model/build unnecessarily.
   - Standardized handling of language, timezone, device memory/CPU, viewport, fonts, media-device identifiers, sensors, battery, and network information APIs.
   - Permission-gate camera/microphone/device enumeration and other high-entropy APIs; partition identifiers and site storage by top-level site/profile.
   - Reduce passive fingerprinting through unnecessary request headers, referrer detail, speculative requests, and stable cross-site state.
   - Do not randomly rotate dozens of device attributes or invent inconsistent hardware values. Prefer a small, internally consistent, widely shared browser configuration to avoid making Ghader users more unique.
   - Offer understandable per-site compatibility exceptions, with clear warnings when enabling a feature increases fingerprinting exposure.
14. Leak testing must separately cover DNS, IPv4/IPv6, WebRTC, UDP/QUIC, redirects, captive portals, downloads, background requests, and connectivity changes. Do not claim protection for a vector until verified.
15. Quick Wipe: a clearly accessible action to clear selected or all browsing data, cookies, cache, permissions, downloads metadata, and session artifacts. Confirm the scope before destructive actions.
16. Private mode must not persist browsing history or page snapshots. Explain any data that Android or the operating system may still retain.
17. Disable unnecessary telemetry, reporting, prefetching, speculative connections, and third-party integrations where compatible with the browser's function. Document any remaining outbound browser service requests.
18. Keep upstream security updates flowing; pin and record the exact Chromium/Cromite revision used for every build.
19. Fingerprint QA is a release gate: compare the browser's exposed attributes across launches, profiles, and sites; test Canvas, WebGL, Audio, Client Hints, WebRTC, fonts, timezone, locale, viewport, media devices, and network identifiers. Document both mitigations and unavoidable residual signals. Never advertise complete anonymity or undetectability.

## Migration approach

- Treat Cromite's Chromium source and patch stack as the browser engine and browser UI baseline.
- Port Ghader's proxy profile model and SOCKS5 protocol logic into Chromium's native network/proxy layer; do not route browser traffic through an Android WebView or a separate app wrapper.
- Reconcile the existing Cromite proxy configuration patch with the Ghader UI and SOCKS5 authentication requirements instead of creating a second competing proxy settings page.
- Implement proxy-only mode at the network-service/proxy-resolution layer so every browser request obeys the same policy.
- Add explicit failure handling and automated tests proving that proxy failure never switches to DIRECT.
- Preserve Cromite privacy/ad-blocking patches and upstream security updates; record all Ghader patches separately and apply them after the upstream patch list.
- Keep all user-visible product branding as Ghader Browser while retaining legally required third-party license notices.
- Build arm64 first, then add arm32/x64 only after arm64 passes.

## Build constraints and release gates

Cromite is a full Chromium source build, not a small Gradle dependency. Follow the upstream Docker/depot_tools build process and pin the upstream revision and container image. Do not attempt to compile Chromium inside the existing lightweight Android Gradle CI runner.

A release is not complete until:
- The native Cromite-based arm64 APK builds reproducibly.
- The visual design passes professional UI review on physical Android devices in Arabic/English and light/dark modes.
- The launcher/app identity is Ghader Browser, with no Cromite product naming in normal user-facing UI; required license attribution remains accessible.
- Ghader branding, Google search, profiles, bookmarks/history/downloads, and site permissions work.
- SOCKS5 authenticated browsing and proxy diagnostics pass integration tests.
- Proxy outage tests confirm no direct fallback in proxy-only mode.
- Normal mode works after disconnecting the proxy.
- Profile isolation, private mode, Quick Wipe, and encrypted credential storage pass tests.
- DNS, IPv6, WebRTC/UDP, downloads, and background requests are separately tested and accurately documented.
- Fingerprint mitigations are verified against the pinned build and compatibility regressions are tested; residual fingerprintability is documented honestly.
- APK is signed and install-tested on a physical Android 10+ device.
- GPL-3.0 notices and corresponding source/build information are preserved for redistributed builds.

## Current status

This branch records the agreed migration target, Ghader branding rules, fingerprinting requirements, security checklist, and verified upstream integration points. It does not yet contain the Chromium source tree, a Ghader Cromite patch series, or a Cromite-based APK. The existing WebView APK must not be described as Cromite.
