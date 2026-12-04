# Ghader Browser — Cromite build host

A native Chromium/Cromite Android build cannot run on the existing lightweight Android Gradle CI runner. Chromium's Android build documentation lists Linux x86-64, at least 8 GiB RAM (more than 16 GiB highly recommended), and at least 100 GiB free disk; Ghader sets a safer target of 24 GiB RAM and 120 GiB free disk.

## Required host

- Dedicated Linux x86-64 machine or server.
- 24 GiB RAM recommended; 16 GiB is the minimum accepted by the preflight.
- At least 120 GiB free disk available to the GitHub Actions workspace, preferably on persistent SSD storage.
- Docker Engine with a working daemon and permission for the runner account to use it.
- Stable high-bandwidth internet for Chromium source/depot_tools and build-image retrieval.
- Persistent cache/workspace between runs to avoid repeated multi-hour source downloads.
- GitHub Actions self-hosted runner registered on `ghaderdev93/ghader-browser` with labels: `self-hosted`, `linux`, `x64`, `ghader-chromium`.

## Preflight

After registering the runner, open **Actions → Cromite build runner preflight → Run workflow**. The workflow checks architecture, RAM, free disk, Docker daemon access, and workspace write access. It does not download Chromium, build an APK, access signing secrets, or publish artifacts.

## Security of the runner

- Use a dedicated machine/account, not a personal workstation containing unrelated private files.
- Do not store proxy credentials, browser profiles, or signing keys in the source tree or workflow logs.
- Signing material must be stored only as protected GitHub Actions secrets or a dedicated secret manager, and only exposed to a trusted release workflow.
- Restrict who can trigger release workflows and access signing secrets.
- Keep the runner patched; do not execute untrusted pull-request code on a runner that has release secrets.
- Preserve the Cromite/Chromium license notices and corresponding source/build information in redistributed builds.

## Build provenance

Every release must record the exact Cromite commit, Chromium base version, Ghader patch revision, build container digest, Android target ABI, build workflow run, and signing certificate fingerprint. A build is not a release until it passes the Ghader proxy fail-closed, privacy/fingerprint, profile isolation, leak, UI, and install tests.
