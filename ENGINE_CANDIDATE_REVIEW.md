# Chromium engine candidate review — Ghader Browser

Review date: 2026-12-04
Decision owner: Ghader Browser project

## Executive decision

No third-party engine candidate is approved for production integration yet. Keep the existing `main` branch unchanged. Continue the migration work on `cromite-engine-migration` and require an auditable source revision, Android build provenance, current security fixes, and real device tests before choosing an engine.

## Candidate A — official uazo/Cromite Android release

**Status: REJECTED for production base at this review.**

- Latest published Android ARM64 release observed: `v153.0.8010.37-11507ac1061b5ea227806f5e84db5a57df6ccf6a`.
- Release asset: `arm64_ChromePublic.apk`.
- Published SHA-256: `9db12af1af021f42b4371e76d0e9fe476a7085bbbbc76bc410a538d028bf6071`.
- Matching source `build/RELEASE` marker: `153.0.8010.37`.
- Chrome Android Stable feed reported `159.0.8154.58` in the latest verified CI run; the major-version gap is six.
- The APK is a real upstream Cromite artifact, but a verifiable checksum does not make an outdated engine safe or establish that the APK can be integrated into Ghader's source build.

### New upstream signal checked on 2026-12-04

- Upstream issue [#3144](https://github.com/uazo/cromite/issues/3144), opened 2026-12-02, is titled `159.0.8154.59: new chromium version`.
- Its body explicitly says **Using Windows Release** and records platform `Windows`; it is not evidence of an Android Cromite build or Android release.
- The issue is still open/backlog and has no comments at the time checked.
- Therefore it does not change the Android candidate decision. Re-check official Android releases and their source markers; do not infer Android availability from a Windows version-tracking issue.

Do not package this APK as Ghader Browser or use its patch stack on a different Chromium revision.

## Candidate B — qwez-dev/cromite continuation fork

**Status: NOT APPROVED; insufficient release and maintenance evidence.**

Observed repository facts:
- Repository: https://github.com/qwez-dev/cromite
- It is a fork of `uazo/cromite`, created 2026-08-24.
- The repository has no published GitHub releases or downloadable Android APK artifacts at this review.
- The repository's own commit history shows an initial README/motivation commit on 2026-08-24, with the other recent visible commits inherited from the upstream maintainer.
- Its README describes intended maintenance goals, but those statements are not evidence of a reproducible Android release, a maintained Chromium security rebase, or tested binaries.

A fork announcement and a branch list are not enough to approve a browser engine. Reconsider only after it publishes a current Android build, source-to-binary provenance, a maintained security-fix ledger, and reproducible build instructions that pass independent verification.

## Candidate C — official Chromium Android

**Status: TECHNICALLY VIABLE SOURCE FAMILY; NOT A DROP-IN CROMITE REPLACEMENT.**

- Chromium's official Android build documentation describes building `chrome_public_apk` with `autoninja`.
- A public Chromium Android build index listed Android build `160.0.8195.0` (Dec 1, 2026).
- A Chromium APK is not Cromite. It does not automatically contain Cromite's patch set, ad-blocking/privacy customizations, or Ghader's proxy and profile controls.
- Choosing this path means Ghader must maintain its own reviewed patch series and security-update process, or separately port selected privacy features. Never claim it is Cromite.

This path may be evaluated as an explicit alternative if a current, reproducible Cromite Android base remains unavailable. It is not silently substituted for the requested Cromite engine.

## Required evidence before any engine is approved

1. Immutable Chromium source revision and exact Android release version.
2. Exact patch series, order, patch application result, and review record.
3. Build container/toolchain identity and immutable image digest.
4. APK signature, SHA-256, source-to-binary provenance, and license notices.
5. Security-fix comparison against current Chrome Android Stable, including relevant CVEs and backports.
6. Reproducible arm64 build from source.
7. Device tests for startup, navigation, rendering, media, downloads, tabs, storage, updates, crashes, and memory.
8. Ghader tests for SOCKS5 authentication, remote DNS, proxy-only fail-closed routing, browser-owned traffic, profiles, private mode, Quick Wipe, and leak resistance.

## Build capacity constraint

A full Chromium Android build is not a normal Gradle build. The current hosted Android CI job successfully builds the existing WebView application, but it is not a Chromium source builder. No paid cloud resource or billing has been enabled, and no dedicated x86-64 self-hosted Chromium runner is registered. Do not claim a full Chromium build is underway until such a runner is actually available.

## Current CI interpretation

Latest observed PR run #173:
- Existing Android app unit tests, Lint, debug APK build, and artifact upload: **passed**.
- Cromite upstream release freshness gate: **failed intentionally**, because the published Android Cromite candidate is six major versions behind Chrome Android Stable.

The successful artifact is the existing WebView baseline, not a Cromite build. This is the desired safety outcome: the current app remains buildable while an outdated engine candidate is blocked.
