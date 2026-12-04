# Ghader Browser — Premium UI and UX specification

Status: mandatory product requirement for the native Cromite migration.

## Product direction

Ghader Browser must feel like a polished, technical, privacy-focused browser from a serious software company. It must not resemble a hobby project, generic WebView demo, gaming dashboard, or crowded settings utility. Cromite is the engine; Ghader owns the product identity and user experience.

## Visual language

- Premium technical minimalism: restrained surfaces, precise alignment, consistent spacing, strong typographic hierarchy, and purposeful negative space.
- Use a coherent design token system for colors, spacing, corner radii, elevation, typography, icon sizes, and motion. Avoid one-off styling.
- Prefer a deep graphite/navy foundation with restrained cool-blue or teal accents; reserve red/amber/green for meaningful security and connection states. Avoid neon overload, gradients everywhere, excessive glow, and childish saturated colors.
- Use a professional, consistent vector icon family. No emoji as interface icons, no clip-art, no mixed icon styles, and no oversized decorative buttons.
- Subtle transitions only; animations must be fast, purposeful, accessible, and respect reduced-motion settings.
- Support high contrast, readable text, scalable font sizes, and Android accessibility semantics.
- Light and dark themes must both be fully designed rather than simple color inversion.

## Main browser screen

- A clean browsing canvas with a compact, high-quality address/search field.
- Clear visual states for secure connection, page loading, offline state, and proxy-only mode.
- Essential navigation actions (back, forward, reload/stop, tabs, menu) use compact consistent controls and standard touch target sizes.
- Keep the page content dominant. Do not fill the screen with cards, status tiles, oversized labels, or permanent diagnostic panels.
- Tab switcher should be fast, visually clear, support many tabs, and distinguish private tabs without confusing them with normal tabs.
- Menus should be organized by task with concise labels and predictable placement.

## Proxy and security experience

- Proxy setup is a focused form with only the requested practical fields: protocol, host/IP, port, username, password, plus connect/disconnect.
- Show the active network mode persistently but discreetly: Direct or Proxy-only. Make the active mode unambiguous.
- Proxy-only status must be prominent enough to prevent accidental misunderstanding. On failure, show a clear blocked/offline state; never imply browsing is protected if direct fallback is possible.
- Connection diagnostics belong on a separate details screen, with readable values and clear labels for detected IP, country/region/city/postal (when available), ISP/ASN, timezone comparison, and indicative risk classifications.
- Distinguish observed facts from estimates. Never use fake scores, fake shields, or claims such as 100% anonymous/undetectable.
- Credentials must be masked by default and never displayed in logs or diagnostic screens.

## Settings architecture

- Organize settings into clear groups: Appearance, Search, Privacy & Security, Proxy & Network, Profiles, Downloads, Site Permissions, and About & Licenses.
- Use native Android interaction patterns for switches, dialogs, bottom sheets, forms, and navigation.
- Advanced settings should be discoverable but not dumped onto the main screen.
- Destructive actions such as Quick Wipe require a clear scope summary and confirmation.

## Localization

- Complete Arabic RTL and English LTR support, not just translated strings.
- Correctly mirror directional icons and layouts where appropriate, while keeping universal symbols consistent.
- Test mixed Arabic/English URLs, hostnames, usernames, numbers, IP addresses, and port fields.
- Ensure layouts do not clip or overlap at large font sizes or on narrow devices.

## Required screen set

1. First-run/onboarding and privacy explanation.
2. Main browser and address/search interaction.
3. Tab switcher and private tabs.
4. Bookmarks and history.
5. Downloads and download safety prompts.
6. Proxy setup, connection state, and advanced diagnostics.
7. Profiles and profile switching.
8. Privacy/security controls and site permissions.
9. Quick Wipe scope and confirmation.
10. Settings, About, and third-party licenses.

## Design QA release gates

- Review on real Android devices, including the target Redmi Note 14 Pro+ 5G form factor, and at least one smaller screen.
- Verify every required screen in Arabic RTL and English LTR, in light and dark themes.
- Check portrait/landscape behavior, keyboard interaction, safe areas, edge-to-edge insets, scrolling, dialogs, and large text.
- Verify touch targets, contrast, TalkBack labels/focus order, and reduced-motion behavior.
- No placeholder controls, dead buttons, fake connection states, sample data, debug text, or decorative security indicators.
- Capture screenshots of all required screens for review before calling the UI complete.
- The visual design is not accepted until it is implemented in the native Ghader browser UI and reviewed on-device. A written specification or static mockup alone does not satisfy this gate.

## Non-negotiable rule

Do not sacrifice clarity or trust for visual effects. The browser should look premium, technical, calm, and credible. Functional correctness and security remain higher priority than decoration.

## Current implementation status — 2026-12-04

This specification is a design requirement, not evidence that the current app already meets it. The existing `MainActivity.kt` still renders a WebView-based screen using text glyphs/emoji in several controls and AlertDialog-based menus. It does not yet satisfy the premium native Chromium UI requirements above. Do not label the current APK as the final Ghader Browser UI. The actual implementation must be built on the approved Chromium Android browser UI and reviewed with real device screenshots in Arabic/English and light/dark themes.
