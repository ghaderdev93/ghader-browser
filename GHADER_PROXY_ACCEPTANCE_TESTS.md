# Ghader Browser — Proxy and network security acceptance tests

Status: mandatory test plan for the current GeckoView browser and Android per-app SOCKS5 VPN integration. This document is a test plan, not evidence of passing tests. No network-security test is passed until automated results and physical-device evidence are attached.

## Core invariants
1. Direct mode uses the device network and does not retain a previous proxy.
2. Proxy-only mode sends every browser-originated request through the configured proxy or fails closed. DIRECT fallback is forbidden.
3. A status badge is not proof of routing; observe actual egress and network path.
4. SOCKS5 destination names must be resolved remotely. The proxy endpoint is the only narrowly scoped direct connection needed to establish the tunnel.
5. Credentials must never appear in logs, crash reports, URLs, diagnostics, analytics, or exported files.

## Automated acceptance matrix

| ID | Scenario | Required result |
|---|---|---|
| P-001 | SOCKS5 username/password success | Authentication succeeds; egress is proxy IP. |
| P-002 | Invalid credentials | Request fails; no direct retry. |
| P-003 | Proxy unreachable | Navigation and subresources fail closed. |
| P-004 | CONNECT refused | Clear error; no DIRECT fallback. |
| P-005 | Proxy-side DNS failure | Request fails; local destination DNS is not used. |
| P-006 | Remote hostname | SOCKS5 receives domain-name address type. |
| P-007 | IPv4 destination | No local bypass. |
| P-008 | IPv6 destination | Correct proxied handling or explicit block; never direct. |
| P-009 | HTTP-to-HTTPS redirect | Every hop follows Proxy-only policy. |
| P-010 | Cross-host redirect | New host remains proxied; DNS remains remote. |
| P-011 | Page resources | HTML, scripts, CSS, images, fonts, XHR and fetch obey policy. |
| P-012 | Workers/service workers | Background requests obey policy. |
| P-013 | Downloads | Download is proxied or explicitly blocked if unsupported. |
| P-014 | Browser-owned requests | Update, safe-browsing, components, captive portal and diagnostics are inventoried and controlled. |
| P-015 | QUIC/HTTP3 | Disabled or routed only through a supported proxy path. |
| P-016 | WebRTC | No undeclared address exposure; unsupported paths blocked. |
| P-017 | Authentication challenge | Credentials go only to configured proxy, never origins. |
| P-018 | Network transition | Wi-Fi/mobile change creates no direct window. |
| P-019 | Background/resume | Policy remains enforced before requests resume. |
| P-020 | Process or tunnel crash | Browser traffic stops; no direct fallback. |
| P-021 | Profile switch | Credentials/routes from prior profile are not reused. |
| P-022 | Switch to Direct | Proxy route and credentials are removed from active config. |
| P-023 | DNS leak | Authoritative logs show destination resolution only at proxy-side resolver. |
| P-024 | IPv4/IPv6 leak | External endpoints see expected egress or no connection. |
| P-025 | Secret redaction | Test credentials absent from logs, crash data and exports. |

## Physical-device test scenarios
- Record Android build, device, app commit, GeckoView/Gecko engine version, proxy type, and test timestamp.
- Start Proxy-only, load a controlled page, and record observed egress IP.
- Disable the proxy mid-navigation; verify no ISP/mobile/Wi-Fi egress appears.
- Toggle airplane mode, Wi-Fi, and mobile data while Proxy-only is active.
- Force-stop/relaunch, lock/unlock, background/resume, and verify no request starts before policy enforcement.
- Use controlled DNS logs to verify destination names are resolved remotely.
- Test IPv4-only, IPv6-only, and dual-stack endpoints.
- Test downloads, media streams, service workers, private mode, and profile switching.
- Switch to Direct only explicitly, then confirm device-network egress.

## Evidence and release gates
- Record test ID, pass/fail/inconclusive, device/OS, app commit and GeckoView/Gecko engine version, proxy type (never credentials), server logs, and redacted diagnostics.
- Mark inconclusive if the actual network path cannot be observed.
- Any DIRECT fallback, destination DNS leak, credential disclosure, unproxied download, unaccounted browser-owned request, or unverified network transition blocks release.
- Do not market Proxy-only as a system-wide VPN or leak-proof tunnel unless separate Android VPN routing and leak tests prove that claim.