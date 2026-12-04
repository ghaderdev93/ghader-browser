# Ghader Browser — Security & Privacy Requirements

**Status:** Initial security baseline (living document)  
**Repository:** `ghaderdev93/ghader-browser`  
**Default branch:** `main`

This document defines security requirements and acceptance tests for Ghader Browser. A feature is not considered secure merely because code exists; it must be tested on supported Android versions and documented with evidence.

## 1. Security goals

1. Protect browsing data, credentials, and proxy secrets at rest and in transit.
2. Prevent unintended network fallback and clearly report the actual connection state.
3. Keep browser profiles' cookies, site storage, history, and settings isolated.
4. Minimize tracking and unnecessary collection of user data.
5. Make security behavior understandable, testable, and fail-safe.
6. Respect website terms, account rules, and anti-abuse controls. Privacy protections must not be used to impersonate users, falsify device identity, rotate identities to evade bans, or bypass access restrictions.

## 2. Threat model

### Assets to protect
- Proxy endpoints, usernames, passwords, and authentication tokens.
- Cookies, login sessions, browsing history, downloads, and form data.
- Profile databases, preferences, and site permissions.
- Encryption keys and app-private files.
- Network metadata and DNS requests.
- Build signing material and release credentials.

### Threats considered
- Accidental direct-connection fallback when a proxy fails.
- DNS, WebRTC, IPv6, or other traffic escaping the intended network route.
- Cross-profile data leakage.
- Malicious websites, deceptive downloads, and abusive permission prompts.
- Device loss, unauthorized local access, insecure backups, and log leakage.
- Compromised dependencies, build workflows, or release artifacts.

### Out of scope
- Defeating a website's fraud detection, access controls, rate limits, or account bans.
- Spoofing or randomizing fingerprints to appear to be a different person/device.
- Rotating proxies or creating identities to evade a site's restrictions.
- Guaranteeing anonymity. A proxy or privacy setting alone cannot provide that guarantee.

## 3. Secure network and proxy behavior

- Use supported, well-maintained proxy protocols and validate endpoint configuration.
- Store proxy credentials only in app-private storage, protected with Android Keystore-backed encryption where appropriate.
- Never put credentials in URLs, source code, analytics, crash reports, logs, or Git history.
- Show whether the proxy is configured, connected, unavailable, or bypassed; do not label a connection protected unless verified.
- Implement a fail-closed policy where technically supported: if the selected profile requires a proxy and its route fails, block navigation/network access rather than silently using the direct connection.
- Make the kill-switch state explicit and provide a deliberate user-controlled recovery path.
- Verify how the chosen engine routes HTTP(S), DNS, WebSocket, WebRTC, IPv4, IPv6, downloads, and background requests. Do not assume that configuring a proxy covers every traffic type.
- Disable or constrain WebRTC when it cannot be safely routed or when the user chooses the strict privacy mode.
- Do not claim per-profile proxy isolation until the engine/network architecture proves that each profile's traffic is independently routed.
- Avoid storing full destination URLs in diagnostic logs by default.

## 4. Browser privacy and fingerprinting

- Prefer stable, documented privacy settings over random or deceptive fingerprint changes.
- Provide tracker protection using maintained blocklists or engine-supported protections; document list sources and update behavior.
- Minimize exposed APIs only where supported and compatible; do not inject brittle JavaScript intended to forge device identity.
- Explain that screen size, fonts, graphics, locale, time zone, browser version, and site behavior may contribute to fingerprinting.
- Provide a privacy status/report page that describes protections enabled and known limitations without claiming anonymity.
- Keep language, locale, and time-zone settings transparent and user-controlled.

## 5. Profile isolation and data lifecycle

Each profile must have independently scoped:
- Cookies and authentication sessions.
- HTTP cache and site storage (Local Storage, IndexedDB, service workers).
- History, bookmarks, downloads metadata, and permissions.
- Proxy configuration and privacy preferences.

Implementation requirements:
- Verify whether the selected browser engine supports genuinely separate storage contexts. If it does not, do not simulate isolation with labels or separate database rows alone.
- Prevent one profile from reading another profile's storage or credentials.
- Require explicit user confirmation before deleting a profile.
- Quick Wipe must clearly state what it removes and must remove the selected profile's supported site data, sessions, cache, and local records.
- Do not promise forensic-grade secure deletion on flash storage; explain the limits of storage wear-leveling and backups.
- Exclude secrets and sensitive browsing data from Android backups unless a reviewed, explicit backup design is introduced.

## 6. App and platform hardening

- Enforce HTTPS for app-owned services and avoid cleartext traffic; do not silently downgrade secure connections.
- Use Android Network Security Config and cleartext restrictions appropriate to the supported Android versions.
- Keep exported Android components disabled unless strictly required; protect required components with permissions.
- Request permissions only at the moment they are needed, with a clear explanation.
- Disable WebView/engine debugging interfaces in production builds.
- Do not expose JavaScript bridges to untrusted pages unless strictly necessary and narrowly scoped.
- Validate external intents and deep links; use safe browsing/navigation warnings where available.
- Treat downloads as untrusted: show filename, type, and size; never auto-execute or auto-open.
- Use secure random generation for security tokens and avoid custom cryptography.
- Keep dependencies updated and review security advisories before upgrades.

## 7. Secrets, logging, and telemetry

- No proxy passwords, tokens, cookies, authorization headers, or private keys in source control.
- No secrets in Gradle files, build output, screenshots, test fixtures, or CI logs.
- Use GitHub Actions Secrets for CI-only credentials; grant workflows the minimum permissions required.
- Avoid analytics by default. Any optional telemetry must be disclosed, minimized, and opt-in.
- Redact URLs, query parameters, headers, and identifiers from logs.
- Provide a user-accessible option to clear local diagnostic logs.

## 8. Build and supply-chain security

- Pin or constrain action and dependency versions; prefer immutable commit pins for third-party GitHub Actions in release workflows.
- Use least-privilege workflow permissions (default to read-only; grant contents write only to the job that needs it).
- Never expose signing keys to pull-request builds from untrusted forks.
- Keep Android signing keys and passwords outside the repository.
- Produce reproducible or at least traceable release builds where practical; record source commit and build workflow.
- Scan dependencies and inspect generated APK permissions before release.
- Protect the default branch and review changes to workflows and security-sensitive code.

## 9. Required verification plan

A release candidate must pass and record the following checks on real Android devices/emulators for every supported Android version:

### Network routing
- Proxy success: confirm traffic follows the configured proxy.
- Proxy failure: confirm fail-closed behavior; no silent direct fallback.
- DNS: verify resolver behavior and check for unintended DNS leakage.
- IPv4/IPv6: verify both address families follow the documented policy.
- WebRTC: verify behavior using a trusted test page and document limitations.
- Other traffic: check WebSocket, downloads, redirects, and background requests.
- Reconnect: test airplane mode, Wi-Fi/mobile transitions, proxy timeout, and app restart.

### Profile isolation
- Sign into distinct test accounts in two profiles and verify cookies/sessions do not cross.
- Verify Local Storage, IndexedDB, cache, service workers, history, downloads, and permissions are isolated.
- Change one profile's proxy/settings and verify other profiles are unaffected.
- Delete one profile and verify other profiles remain intact.

### Data protection
- Inspect logs for secrets and sensitive browsing data.
- Verify backups do not include protected data unexpectedly.
- Verify Quick Wipe behavior and clearly document what cannot be securely erased.
- Verify app lock/biometric behavior if implemented.

### App hardening
- Inspect APK manifest and exported components.
- Confirm production debugging is disabled.
- Confirm cleartext restrictions and certificate validation behavior.
- Review dependencies and CI permissions.

Record test date, app version, Android version, device, steps, expected result, actual result, and evidence. Never publish proxy credentials, personal account details, or sensitive browsing data in test evidence.

## 10. Security acceptance criteria

A feature may be marked **implemented** only when code review is complete. It may be marked **verified** only when its acceptance tests pass on the supported platform matrix.

Do not advertise:
- “No IP leaks” without tests covering all relevant traffic paths.
- “Complete fingerprint protection” or “anonymous browsing.”
- “Independent profile proxies” until true routing and storage isolation are proven.
- “Secure deletion” beyond the documented capabilities of the device and storage layer.

## 11. Incident response

If a credential leak, unexpected direct connection, cross-profile data leak, or serious vulnerability is found:
1. Disable or hide the affected feature where practical.
2. Preserve only sanitized diagnostic information.
3. Revoke/rotate exposed credentials and signing secrets.
4. Fix the root cause and add a regression test.
5. Document affected versions and user actions required.

## 12. Current implementation status

The repository contains an Android WebView prototype with HTTPS-only top-level navigation checks, mixed-content blocking, local file/content access disabled, third-party cookies disabled, WebView debugging disabled, and Android app backups disabled. History, bookmarks, and saved proxy profiles use an AES-GCM encrypted metadata store with a key held by Android Keystore; this requires device-level testing and review. History and bookmarks are now preserved across app launches unless the user explicitly clears browsing data.

A local loopback relay is implemented for upstream HTTP, HTTPS, and SOCKS5 proxies. SOCKS5 supports username/password authentication, remote hostname resolution by sending domain names with ATYP=3, and correct IPv4/IPv6 literal address framing. HTTPS proxy TLS uses certificate validation and hostname verification. Automated JVM tests cover SOCKS5 negotiation, authentication, remote DNS framing, address parsing, error handling, and a local end-to-end authenticated SOCKS5 CONNECT tunnel that carries payload data. These tests do not establish that all WebView traffic is correctly routed on a physical device or with a real proxy provider.

When a proxy is required but cannot be activated, the app blocks its WebView navigation path rather than intentionally falling back to a direct connection. The experimental Hev-backed Android VpnService routes all device application UIDs through the TUN interface and excludes only the configured numeric SOCKS5 server IP to prevent the upstream connection from looping back into the tunnel. Android 13+ uses the platform route-exclusion API; Android 10-12 use a split-CIDR route plan that covers all other IPv4/IPv6 destinations. If the native engine fails after Android has established the TUN, the service now keeps the TUN interface open and leaves routed traffic blocked instead of closing the interface and allowing immediate direct fallback. This fail-closed behavior depends on the service and TUN remaining alive; it does not survive every process/service termination and is not a verified Android-wide kill switch. Android Always-on VPN with Block connections without VPN is the system-level control, but its compatibility with the excluded SOCKS server IP must be tested on the target device before enabling it.

The exact proxy-server IP is an intentional underlying-network exception. SOCKS5 username/password authentication is not encrypted by the SOCKS5 protocol itself, so credentials can be observed on an untrusted underlying network. The generated Hev YAML contains those credentials temporarily in the app-private cache with owner-only file permissions; stale copies are removed when the VPN service is recreated, and the active file is deleted on stop/failure. UDP and WebRTC traffic can enter the TUN, but UDP relay still depends on the provider supporting SOCKS5 UDP ASSOCIATE.

These routing changes have JVM route-planner tests and CI build coverage only; DNS leak behavior, WebRTC/UDP behavior, IPv6 routing on real networks, service-crash handling, Lockdown compatibility, reconnect transitions, and external provider interoperability have not yet been verified on a physical device. WebView proxy configuration is process-scoped, not isolated per tab/profile. There is no independently verified tracker blocker or true profile isolation; tabs share WebView app storage. The proxy check uses a WebView request to an external IP information service and its proxy/VPN/hosting flags are not a complete IP reputation assessment.

All remaining requirements in this document must be tested on supported physical Android devices and documented before the corresponding feature is described as verified. No anonymity, anti-detection, or zero-leak guarantee is made.
---
*This document is an engineering baseline, not a security certification or legal advice.*
