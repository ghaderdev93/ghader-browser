# Upstream validation record — Ghader Browser

Review date: 2026-12-04

## Decision

**NO-GO: the currently published Cromite Android candidate is not suitable as Ghader's production base.** The latest official Cromite Android release currently exposed by its releases API is based on Chromium 153.0.8010.37, while Chrome for Android Stable has reached 159.0.8154.58. That is a six-major-version gap. Do not build Ghader on this candidate or treat a successful APK build as security approval.

The Android Stable 159 announcement is an early Stable rollout to a small percentage of users as of 2026-12-02; Chrome 158.0.8127.107 was also announced on 2026-12-01. Use the current Android Stable version feed as the automated comparison baseline, not a manually frozen number.

## Evidence checked

1. Official Cromite release: [v153.0.8010.37-11507ac1061b5ea227806f5e84db5a57df6ccf6a](https://github.com/uazo/cromite/releases/tag/v153.0.8010.37-11507ac1061b5ea227806f5e84db5a57df6ccf6a).
2. The release includes `arm64_ChromePublic.apk`, size 323,809,949 bytes, with published SHA-256:
   `9db12af1af021f42b4371e76d0e9fe476a7085bbbbc76bc410a538d028bf6071`.
3. Its immutable tag suffix identifies Cromite commit `11507ac1061b5ea227806f5e84db5a57df6ccf6a`; the pinned `build/RELEASE` marker is `153.0.8010.37`.
4. Google Chrome Releases announced Chrome 159.0.8154.58 for Android on 2026-12-02 as an early Stable rollout. Chrome 158.0.8127.107 for Android was announced on 2026-12-01.
5. The currently published Cromite Android base therefore trails the announced Android Stable major version by six major versions. This is a clear release-freshness blocker; the exact CVE exposure and backport status still require a separate security-fix audit.
6. Cromite build instructions require the matching Chromium base, ordered Cromite patches, and corresponding `uazo/cromite-build:(VERSION)-(COMMIT)` Docker image.
7. Upstream issue #3144 references Chromium 159 for Windows. That does not prove an Android Cromite release exists on that base.
8. Upstream issue #3143 raises a community concern about maintenance and security lag. It is discussion, not independently verified CVE evidence.

## Automated release gate

The Android CI now queries Google's Chrome VersionHistory API for the latest Android Stable version and compares its major version with Cromite's pinned `build/RELEASE` marker. A gap greater than one major version fails the upstream audit. This is a conservative freshness gate, not a complete security audit.

## Required approval checks

Before selecting any source revision, verify all of the following against immutable upstream artifacts:

- Identify the exact Chromium source commit used by the arm64 release and compare it with current Android Stable.
- Record the exact Cromite commit and release tag.
- Confirm the ordered patch list is present and applies cleanly to that exact Chromium revision.
- Confirm the matching build container tag exists and record its immutable image digest.
- Review security fixes between the candidate base and current Android Stable; do not make unsupported claims that the candidate is current or secure.
- Verify APK signature, source correspondence, license notices, and reproducible build/provenance path.

If any check fails, do not ship from that candidate. Evaluate a maintained Chromium Android base/fork and port only reviewed Ghader patches; never mix unrelated patch stacks.

## Ghader-specific integration remains mandatory

After approving a current upstream base, implement and test native Chromium integration for SOCKS5 username/password, remote DNS, Proxy-only fail-closed behavior, browser-owned requests/downloads, diagnostics, isolated profiles, private mode, Quick Wipe, and the Ghader-branded native Android UI.

## Current repository status

- This document is a validation gate, not an APK or completed engine migration.
- No Chromium source tree, Ghader Chromium patch series, or Cromite-based Ghader APK is present in this branch.
- The official upstream arm64 APK has been identified but has not been integrated, rebuilt, signature-checked, or tested as Ghader Browser.
- A dedicated Linux x86-64 self-hosted runner remains a prerequisite for a full Chromium source build.
