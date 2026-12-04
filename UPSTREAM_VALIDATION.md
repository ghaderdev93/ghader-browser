# Upstream validation record — Ghader Browser

Review date: 2026-12-04

## Decision

**Do not start a production Chromium build from the currently inspected Cromite `master` snapshot.** The repository's own release marker and its recent Chromium-version issue are not aligned. A Chromium version announcement alone is not evidence that the corresponding Android Cromite patch stack and build image are available.

## Evidence checked

1. `uazo/cromite/build/RELEASE` on `master` currently contains `153.0.8010.37`.
2. `uazo/cromite/build/cromite.gn_args` is the upstream GN configuration inspected for that branch.
3. `uazo/cromite/docs/HOW_TO_BUILD.md` requires the matching Chromium base, ordered Cromite patches, and the corresponding `uazo/cromite-build:(VERSION)-(COMMIT)` Docker image.
4. Upstream issue #3144 (opened 2026-12-02 by the upstream GitHub Actions bot) announces Chromium `159.0.8154.59` for **Windows**. This is not proof of an Android-ready Cromite release.
5. Upstream issue #3143 (opened 2026-11-26) raises a community concern about maintenance and security lag. It remains an open discussion; its numerical CVE claim is not independently validated in this repository review.

## Required approval checks

Before choosing a source revision, a maintainer must verify all of the following against upstream release artifacts:

- Android arm64 Cromite release exists for the selected Chromium version.
- Exact Cromite commit and Chromium source commit are immutable and recorded.
- Ordered patch list is present and applies cleanly to that exact Chromium revision.
- Matching build container tag exists and its immutable digest is recorded.
- Security fixes between the candidate base and current stable Chromium have been reviewed; no unsupported claim of being current or secure.
- License notices, source correspondence, and build provenance can be supplied with the redistributed APK.

If any check fails, do not build or distribute from that candidate. Evaluate a maintained Chromium Android base/fork and port only reviewed Ghader patches; do not mix unrelated patch stacks.

## Ghader-specific integration remains mandatory

After the upstream base is approved, implement and test native Chromium integration for SOCKS5 username/password, remote DNS, proxy-only fail-closed behavior, browser-owned requests/downloads, diagnostics, profiles, private mode, Quick Wipe, and the Ghader-branded native Android UI. The old WebView implementation is not a substitute for these Chromium changes.

## Current repository status

- This document is a validation gate, not an APK or a completed engine migration.
- No Chromium source tree, Ghader Chromium patch series, or Cromite-based Ghader APK is present in this branch.
- The dedicated Linux x86-64 self-hosted runner is still a prerequisite for the full build.
