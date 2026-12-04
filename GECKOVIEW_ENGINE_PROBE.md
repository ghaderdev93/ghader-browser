# GeckoView engine probe

## Decision

Evaluate Mozilla GeckoView as the embedded Android browser engine for Ghader Browser. GeckoView is distributed as a prebuilt Android library through Mozilla Maven, avoiding a local full Firefox/Chromium source build for this integration path.

Pinned dependency:
- Artifact: `org.mozilla.geckoview:geckoview`
- Version: `161.0.20261130185826`
- Channel: Stable
- Repository: `https://maven.mozilla.org/maven2/`

Build toolchain:
- Android Gradle Plugin: 9.1.1
- Kotlin Gradle Plugin: 2.4.21
- Gradle: 9.5.0
- Compile SDK: Android API 37.0
- JDK: 17

The engine and toolchain versions are pinned intentionally. Do not use floating/dynamic versions. Review Mozilla release notes and security advisories before updating them.

## What this change implements

- Adds Mozilla Maven to Gradle dependency resolution and pins the GeckoView stable AAR.
- Makes `MainActivity` the launcher browser and hosts the GeckoView-backed tab controller.
- Adds a separate non-exported engine probe activity for isolated runtime checks.
- Uses the Android per-app `VpnService` and Hev native SOCKS5 tunnel as a separate routing layer.
- Adds Android unit tests, lint, and an arm64 debug APK CI build.

## Latest CI evidence

- Workflow run: [Ghader GeckoView Browser Build #47416865771](https://github.com/ghaderdev93/ghader-browser/actions/runs/47416865771)
- Result: successful on 2026-12-04; unit tests, Android lint, and `:app:assembleDebug` completed successfully.
- Uploaded engineering artifact: [ghader-browser-geckoview-debug](https://github.com/ghaderdev93/ghader-browser/actions/runs/47416865771/artifacts/15883578744)
- Artifact ZIP SHA-256: `3c018390a4857cb361fec91bba6daac44a9905a3b45d8e03eda78f8277ed0840`
- Artifact retention expires 2026-12-11. This is an unsigned/debug engineering APK artifact, not a production release or a Cromite build.

## What remains incomplete and is NOT production-accepted

The GeckoView launcher migration is implemented in source, but the browser is still an engineering build, not a production-ready release.

The following are not yet proven to work end-to-end:
- SOCKS5 username/password authentication
- Remote DNS through SOCKS5
- Browser-only proxy routing or fail-closed/no-direct-fallback behavior
- Browser-owned request, download, worker, WebRTC, or IPv6 leak prevention
- Per-profile persistent isolation or private browsing
- Production tabs, history, bookmarks, downloads, or Quick Wipe integration
- Premium Ghader UI migration

The existing WebView proxy implementation does not control GeckoView traffic. GeckoView currently relies on the per-app Android SOCKS5 VPN; native Chromium proxy integration is not present. A separate engine-specific network design and acceptance tests are required before any production release.

## Acceptance gates

1. CI resolves the exact pinned GeckoView artifact and builds the probe APK.
2. Install on a physical Android ARM64 device and verify page rendering, navigation, lifecycle, and process recovery.
3. Design and implement GeckoView-specific proxy integration. If the required authenticated SOCKS5 behavior cannot be implemented and proven without a direct-network fallback, reject this engine for Ghader's proxy mode.
4. Port profile isolation, private mode, downloads, and browser UI with explicit tests.
5. Keep the GeckoView launcher only as an engineering migration until all critical acceptance tests pass; do not label the current APK production-ready.

## Cost and build model

This integration uses a prebuilt Maven dependency; it does not require a full local GeckoView source build. The repository workflow uses GitHub-hosted Actions and does not configure a paid cloud runner. GitHub usage limits and account quotas still apply; no paid billing is enabled by this change.
