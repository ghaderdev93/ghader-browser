# GeckoView proxy feasibility — mandatory design gate

## Finding

GeckoView does not expose a first-class public Android API for setting an HTTP or SOCKS proxy on the runtime. Mozilla's GeckoView issue #206 records the maintainer response that there is no proxy API and points to Gecko preferences/configuration as a workaround.

GeckoView does expose `GeckoRuntimeSettings.Builder.configFilePath`, which can load a YAML file containing process arguments, environment variables, and preferences. Mozilla's automation documentation explicitly warns that custom configuration can compromise security and says it should only be allowed when the end user opts in. The existence of this configuration-file API does not make individual proxy preferences a supported public API contract.

Sources:
- https://github.com/mozilla/geckoview/issues/206
- https://firefox-source-docs.mozilla.org/mobile/android/geckoview/consumer/automation.html
- https://mozilla.github.io/geckoview/javadoc/mozilla-central/org/mozilla/geckoview/GeckoRuntimeSettings.Builder.html
- https://mozilla.github.io/geckoview/javadoc/mozilla-central/org/mozilla/geckoview/GeckoSession.PromptDelegate.AuthPrompt.html

## SOCKS5 authentication

GeckoView exposes an authentication prompt delegate, including a PROXY flag, for HTTP proxy authentication prompts. That must not be confused with SOCKS5 RFC 1929 username/password negotiation. A prompt delegate is not proof that SOCKS5 credentials are supported or transmitted correctly.

Firefox preference history and upstream bug discussion mention SOCKS username/password preference names, but that is not a supported GeckoView API contract. Do not put credentials in YAML, command-line arguments, URLs, logs, or exported files.

## Audit of the current Ghader baseline

- `MainActivity` is still the launcher and uses Android WebView. The GeckoView activity is an isolated, non-launcher probe.
- `GhaderVpnService` installs default IPv4 and IPv6 TUN routes. It routes traffic from the device, not only Ghader Browser. It must not be presented or used as the requested browser-only proxy mode.
- `LocalProxyRelay` binds to loopback, but currently accepts HTTP `CONNECT` only and returns 501 for other methods. Plain HTTP proxy requests are not supported yet.
- MainActivity blocks DownloadManager downloads while proxy-required mode is enabled because Android DownloadManager does not inherit the WebView proxy route. This is safer than silently downloading outside the proxy, but downloads need a browser-owned proxied implementation before production.

## Safe prototype direction

1. Keep upstream proxy credentials encrypted using Android Keystore-backed storage. The relay may read them in memory only while active.
2. Prototype a loopback-only HTTP proxy endpoint in Ghader that forwards to the selected upstream SOCKS5 proxy and performs RFC 1929 authentication itself. Reuse `Socks5Protocol` only after auditing it and adding integration tests.
3. Configure Gecko's profile to use the loopback HTTP proxy for both HTTP and HTTPS, with no bypass list except the loopback endpoint itself. Any preference-based configuration must be isolated, pinned to the exact GeckoView build, and regression-tested.
4. The relay must pass domain names to SOCKS5 using domain-name ATYP; it must never resolve destination hostnames locally.
5. Enforce fail-closed behavior: if the relay or upstream proxy is down, Gecko must fail navigation and must not fall back to direct connections.
6. Capture and test browser-owned traffic, downloads, workers, WebSockets, WebRTC, QUIC/UDP, IPv4, IPv6, redirects, subresources, DNS and proxy reconnection.
7. Do not call this browser-only isolation until tests prove that only Ghader's browser traffic is routed and unrelated device apps remain unaffected.

## Stop conditions

Reject GeckoView as Ghader's production engine if:
- the proxy configuration relies on undocumented preferences that cannot be safely pinned and regression-tested;
- SOCKS5 authentication or remote DNS cannot be proven on device;
- any direct fallback or DNS leak is observed;
- GeckoView runtime traffic cannot be isolated from unrelated device traffic;
- private browsing/profile storage cannot be reliably separated and wiped;
- the configuration-file mechanism cannot be safely constrained to app-private, non-secret preferences.

## Current status

The GeckoView engine probe remains isolated and non-launcher. The existing launcher remains the WebView baseline. No production proxy support is claimed.

The earlier GeckoView 161 build failed because the project used compileSdk 35 and AGP 8.7.3, below the dependency's declared requirements. The branch has now been updated to GeckoView `161.0.20261130185826`, AGP 9.1.1, Kotlin Gradle Plugin 2.2.10, Gradle 9.3.1, JDK 17 and compileSdk 37. A new GitHub Actions run is checking this supported toolchain. The engine migration and proxy implementation remain blocked on CI and physical-device acceptance tests.
