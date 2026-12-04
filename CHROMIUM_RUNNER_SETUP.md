# Dedicated Chromium build runner setup — Ghader Browser

Review date: 2026-12-04

## Why this is required

The normal GitHub-hosted Android CI runner is sufficient for this repository's current Gradle/WebView application, but it is not provisioned as a full Chromium source-build host. Chromium's Android build uses `autoninja -C out/Default chrome_public_apk`; Cromite additionally requires its exact Chromium base, ordered patch series, and matching build container.

The Redmi/Android handset is a test device, not the build host. Do not attempt to compile the full Chromium source tree on the phone.

Cromite's own build workflow also documents that its release action runs on a maintainer-controlled custom runner with Docker-in-Docker support. A normal GitHub-hosted Gradle runner is not interchangeable with that build environment. A self-hosted runner that merely passes the basic preflight still needs the exact upstream build container and source/patch pinning before any build can begin.

## Minimum host profile

The repository preflight workflow requires:

- Linux x86-64 host.
- 16 GiB RAM minimum; 24 GiB or more preferred.
- At least 120 GiB free workspace disk before checkout/build.
- Docker Engine with a working daemon.
- Stable network access and a persistent workspace.
- A separate Android arm64 device for runtime testing.

These are minimum gates, not a guarantee that every Chromium build will fit or finish. More disk and RAM may be needed depending on the exact Chromium revision and build configuration.

## No paid cloud is configured

Do not enable a cloud VM, paid runner, subscription, or billing account to satisfy this requirement. The project is configured to wait for a suitable machine owned or explicitly provided by the project owner. A blank payment card is not a spending limit or billing safeguard.

## Registering a trusted self-hosted runner

Only do this on a machine you control and trust.

1. Open the repository's **Settings → Actions → Runners → New self-hosted runner** page.
2. Select Linux and x64. Follow GitHub's current download and verification instructions exactly.
3. Download the runner to a dedicated directory on the host. Verify the checksum/signature using GitHub's displayed values.
4. Configure it with the repository URL and the short-lived registration token shown by GitHub. Apply the custom label `ghader-chromium` in addition to the standard labels.
5. Do not paste the registration token into chat, commit it, store it in a workflow file, or put it in a repository secret.
6. Run the runner under a dedicated unprivileged OS account. Do not use a personal daily-use workstation account.
7. Keep the host patched and restrict interactive access. Do not expose Docker socket access or the runner to untrusted users.
8. Run **Cromite build runner preflight** manually from Actions. It checks architecture, RAM, free disk, Docker, and workspace write access; it does not build or sign an APK.

## Workflow security

- The preflight workflow is manual-only and has read-only repository permissions.
- Never change a Chromium build workflow to run arbitrary fork pull requests on a persistent self-hosted runner.
- Do not expose signing keys, proxy credentials, personal files, or other secrets to build jobs.
- Prefer a disposable/ephemeral runner for actual source builds. If only a persistent runner is available, use a dedicated clean host and inspect every workflow change before running it.
- Pin actions to reviewed immutable commit SHAs before using a self-hosted runner for production builds.

## Current status

- No dedicated runner is registered with the required labels.
- No full Chromium/Cromite checkout or source build is running.
- No paid runner or cloud billing has been enabled.
- A successful hosted Gradle build remains a test of the current WebView baseline only.
