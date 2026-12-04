# CI verification status — 2026-12-04

Repository: `ghaderdev93/ghader-browser`
Branch: `cromite-engine-migration`
Pull request: #1 (draft; not merged)
Verified head commit: `87e5d38c931faf1561ac0df21287f5e44eacfabc`

## Latest Android build

Workflow run #172 completed. The job **Build current WebView baseline (not Cromite)** succeeded, including the debug APK build and artifact upload.

Artifact:
- Name: `ghader-browser-webview-baseline-debug`
- Artifact ID: `15834978298`
- Size: 1,839,845 bytes
- Not expired at the time of this check.

This is the existing Android WebView application. It is not a Cromite/Chromium-engine Ghader build and must not be described or distributed as the completed migration.

## Upstream Cromite gate

The separate metadata audit ran and failed intentionally. Its live checks reported:
- Chrome Android Stable: `159.0.8154.58`
- Latest Cromite Android base: `153.0.8010.37`
- Major-version gap: 6

The workflow blocks candidates more than one major version behind. The failure is an upstream release-freshness gate, not an Android Gradle compilation failure. Do not weaken this gate just to obtain a green overall workflow.

## What is not verified or complete

- No trusted self-hosted Chromium build runner is registered.
- No full Chromium/Cromite source checkout or Ghader Chromium patch series has been built.
- No native Cromite-based Ghader APK exists yet.
- No physical-device proxy leak, DNS, WebRTC, QUIC, download, crash, or fail-closed acceptance suite has passed.
- No production signing or release approval has occurred.

## Next engineering gate

Provision a trusted x86-64 Linux build host meeting `CHROMIUM_RUNNER_SETUP.md`, then validate an exact current upstream Chromium/Cromite source revision and matching build environment before attempting the native engine port. Keep the pull request in draft and keep `main` unchanged until the native build and security acceptance tests pass.
