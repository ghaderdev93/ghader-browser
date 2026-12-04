# Ghader Browser — Native Chromium integration plan

## Architecture decision

The production browser must be built from one pinned Chromium/Cromite source tree and its matching Android toolchain. Ghader must not ship as a WebView wrapper around a separate Cromite app. The existing Kotlin WebView app is a reference for reviewed protocol and storage logic only.

## Ownership boundaries

**Upstream Chromium/Cromite:** Blink, V8, network service, browser process, native Android browser foundations, tabs/navigation, rendering, downloads, permissions, site isolation, storage partitioning, and reviewed Cromite privacy/ad-blocking patches.

**Ghader-owned changes:** brand, icons, launcher label, themes, Arabic/English localization, premium UI, proxy profile UX, secure credential handoff, Proxy-only policy, diagnostics, profile lifecycle, Quick Wipe UX, security tests, provenance, and license notices.

Keep Ghader changes small, separately reviewable, and rebaseable. Avoid replacing Chromium subsystems unnecessarily.

## Native proxy integration

1. Identify the exact upstream proxy configuration patch and Chromium revision before editing.
2. Trace Android UI to browser preferences, proxy resolution, and Chromium network service.
3. Define a typed validated proxy configuration. Never put credentials in URLs or command-line arguments.
4. Use Chromium's supported proxy authentication callback for SOCKS5 username/password; do not build a second browser-wide relay.
5. Configure SOCKS5 remote name resolution and verify destination hostnames are sent as domain names.
6. Model modes explicitly: DIRECT or PROXY_ONLY. In PROXY_ONLY, proxy resolution returns only the configured proxy or fails; it must never include DIRECT.
7. Apply policy to every NetworkContext and StoragePartition, including incognito, workers, service workers, downloads, and browser-owned contexts. Inventory and justify all exceptions.
8. Reapply policy atomically on profile switch, proxy edit, network change, and app resume. Never briefly enable direct mode during reconnect.
9. Ensure QUIC/UDP and WebRTC cannot bypass the selected policy. Disable unsupported transports rather than silently allowing direct traffic.
10. Scope any direct exception to the proxy endpoint required to establish the tunnel; do not broadly bypass private, loopback, or link-local destinations.

## Credential handling
- Store credentials encrypted at rest using Android Keystore-backed encryption.
- Decrypt only for the authenticated proxy connection flow.
- Pass credentials through the narrowest native API; avoid persistent prefs, URLs, intent extras, logs, crash keys, and command-line switches.
- Clear in-memory copies when profiles are removed or credentials are replaced where practical.
- Never export secrets in diagnostics or backups.

## Profiles and private mode
- Map each Ghader profile to a distinct Chromium profile/browser context with independent cookies, local storage, cache, permissions, history, and service workers.
- Private mode uses off-the-record contexts and does not write persistent history or page snapshots.
- Profile switching must not leak tabs, site data, or credentials across profiles.
- Quick Wipe lists exact data categories and clears them using Chromium native storage APIs. Do not claim secure erasure of flash storage.

## Premium native UI
- Start from actual Chromium Android browser UI components for address bar, tabs, menus, and navigation. Do not reproduce browser chrome as a crude HTML/WebView page.
- Create shared design tokens and reusable components for colors, typography, spacing, iconography, motion, controls, dialogs, sheets, and status indicators.
- Use restrained graphite/navy surfaces and a limited cool accent. Reserve semantic warning/success colors for real states.
- No emoji icons, clip-art, excessive glow, neon gradients, oversized tiles, or dashboard clutter.
- Keep page content dominant. Show proxy mode clearly but discreetly; put diagnostics on a separate screen.
- Review every Ghader-owned screen in Arabic RTL and English LTR, light and dark themes, and large font settings.
- Require physical-device screenshots and interaction review before accepting UI work.

## Porting order
1. Approve one upstream Cromite/Chromium source pair and matching build-container digest.
2. Build untouched upstream Android arm64 and archive provenance.
3. Inventory existing Kotlin code as reusable logic, UI-only reference, obsolete WebView integration, or unverified prototype.
4. Implement Ghader branding and native UI in a separate patch series.
5. Port proxy credentials and native SOCKS5 authentication; add tests.
6. Implement Proxy-only fail-closed policy across all contexts and transports.
7. Port diagnostics with explicit disclosure and no credential exposure.
8. Implement isolated profiles, private mode, and Quick Wipe.
9. Run GHADER_PROXY_ACCEPTANCE_TESTS.md in full.
10. Complete security review, fingerprint/leak testing, accessibility review, licensing, signing, and device QA.

## Stop conditions
Stop rather than ship if the Android base materially lags security fixes, source provenance is unclear, the matching build container cannot be pinned, patches do not apply cleanly, or any Proxy-only path can fall back to DIRECT. Do not merge experimental work into main or describe the existing WebView APK as Cromite.