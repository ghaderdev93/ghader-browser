# GeckoView proxy feasibility — mandatory design gate

## Finding

GeckoView does not expose a first-class public Android API for setting an HTTP or SOCKS proxy on the runtime. Mozilla's own GeckoView issue #206 records the maintainer response that there is no proxy API and points to Gecko preferences/configuration as a workaround. The official automation documentation explains how an embedding app can load a YAML configuration file containing Gecko preferences, but explicitly warns that custom configuration can compromise security and is not intended for general use.

Sources:
- https://github.com/mozilla/geckoview/issues/206
- https://firefox-source-docs.mozilla.org/mobile/android/geckoview/consumer/automation.html
- https://mozilla.github.io/geckoview/javadoc/mozilla-central/org/mozilla/geckoview/GeckoSession.PromptDelegate.AuthPrompt.html

## SOCKS5 authentication

GeckoView exposes an authentication prompt delegate, including a PROXY flag, for HTTP proxy authentication prompts. That must not be confused with SOCKS5 RFC 1929 username/password negotiation. A prompt delegate is not proof that SOCKS5 credentials are supported or transmitted correctly.

Firefox preference history and upstream bug discussion mention SOCKS username/password preference names, but that is not a supported GeckoView API contract. Do not put credentials in YAML, command-line arguments, URLs, logs, or exported files.

## Safe prototype direction

1. Keep proxy configuration in app-private Gecko profile/config storage, generated only from encrypted Ghader credentials.
2. Prototype a loopback-only HTTP CONNECT proxy endpoint in Ghader that forwards to the selected upstream SOCKS5 proxy and performs RFC 1929 authentication itself. This reuses the existing SOCKS5 implementation only after its behavior is audited.
3. Configure Gecko's profile to use the loopback HTTP proxy for both HTTP and HTTPS, with no bypass list except the loopback endpoint itself.
4. Test remote DNS at the SOCKS layer, including domain-name ATYP; the local relay must never resolve destination hostnames.
5. Enforce fail-closed behavior: if relay/proxy is down, Gecko must fail navigation and must not fall back to direct connections.
6. Capture and test browser-owned traffic, downloads, workers, WebSockets, WebRTC, QUIC/UDP, IPv4, IPv6, redirects and subresources.
7. Do not call this browser-only isolation until tests prove that only Ghader's Gecko traffic is routed and unrelated device apps remain unaffected.

## Stop conditions

Reject GeckoView as Ghader's production engine if:
- the proxy configuration relies on undocumented preferences that cannot be safely pinned and regression-tested;
- SOCKS5 auth or remote DNS cannot be proven on device;
- any direct fallback or DNS leak is observed;
- GeckoView runtime traffic cannot be isolated from unrelated device traffic;
- private browsing/profile storage cannot be reliably separated and wiped.

## Current status

The GeckoView engine probe is isolated and non-launcher. The existing launcher remains the WebView baseline. No production proxy support is claimed. The first corrected CI attempt exposed an Android toolchain mismatch: GeckoView 161 required compileSdk 37 and AGP 9.1, while this project currently uses compileSdk 35 and AGP 8.7.3. The probe dependency has been pinned back to Mozilla's published `org.mozilla.geckoview:geckoview:140.0.20250707120347` to test compatibility with the existing toolchain. This older pin is a probe-only compromise, not an approved production security baseline; CI and a security-update policy must pass before any production decision.
