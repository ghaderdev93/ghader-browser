# Upstream validation record — Ghader Browser

Review date: 2026-12-04

## Decision

**The currently verified Cromite Android candidate is not approved for a Ghader security release yet.** An official arm64 APK exists for Cromite 153.0.8010.37, but inspected upstream activity also references Chromium 159.0.8154.59 for Windows. The Android artifact must not be described as current or security-approved until its Chromium base, patch stack, and security-fix gap are checked against the current Android stable baseline.

## Evidence checked

1. The official Cromite releases page exposes release v153.0.8010.37-11507ac1061b5ea227806f5e84db5a57df6ccf6a.
2. That release lists arm64_ChromePublic.apk, approximately 309 MB, dated 2026-09-15, with published SHA-256:
   9db12af1af021f42b4371e76d0e9fe476a7085bbbbc76bc410a538d028bf6071
3. The inspected upstream build/RELEASE marker records 153.0.8010.37.
4. Upstream build instructions require the matching Chromium base, ordered Cromite patches, and corresponding uazo/cromite-build:(VERSION)-(COMMIT) Docker image.
5. Upstream issue #3144 announces Chromium 159.0.8154.59 for Windows. This is not proof of an Android Cromite release based on that Chromium version.
6. Upstream issue #3143 raises a community concern about maintenance and security lag. It remains a discussion; its numerical CVE claim is not independently validated in this repository review.

## Required approval checks

Before choosing a source revision, a maintainer must verify all of the following against immutable upstream artifacts:

- Identify the exact Chromium source commit used by the arm64 release and compare it with current Android stable.
- Record the exact Cromite commit and release tag.
- Confirm the ordered patch list is present and applies cleanly to that exact Chromium revision.
- Confirm the matching build container tag exists and record its immutable image digest.
- Review security fixes between the candidate base and current Android stable; do not make unsupported claims that the candidate is current or secure.
- Verify the APK signature, source correspondence, license notices, and reproducible build/provenance path.

If any check fails, do not ship from that candidate. Evaluate a maintained Chromium Android base/fork and port only reviewed Ghader patches; do not mix unrelated patch stacks.

## Ghader-specific integration remains mandatory

After the upstream base is approved, implement and test native Chromium integration for SOCKS5 username/password, remote DNS, proxy-only fail-closed behavior, browser-owned requests/downloads, diagnostics, profiles, private mode, Quick Wipe, and the Ghader-branded native Android UI. The old WebView implementation is not a substitute for these Chromium changes.

## Current repository status

- This document is a validation gate, not an APK or a completed engine migration.
- No Chromium source tree, Ghader Chromium patch series, or Cromite-based Ghader APK is present in this branch.
- The official arm64 upstream APK artifact has been identified, but it has not been integrated, rebuilt, signature-checked, or tested as Ghader Browser.
- The dedicated Linux x86-64 self-hosted runner is still a prerequisite for a full source build.
