# NEXCODE Studio 0.8.0 — Design

## Intent
Make the cumulative NEXCODE Studio workspace feel like one usable Android IDE across narrow phones, short/landscape windows and wider displays. Improve integration and accessibility without replacing the existing native Jetpack Compose UI, SAF workspace model, editor, or feature modules.

## Goals
- Preserve the 0.7.0 multi-file AI agent, approvals, checkpoint and secret-redaction behavior.
- Keep Explorer persistent on wide layouts and drawer-based on narrow layouts; remove controls that have no action in the active layout.
- Prevent top-bar, bottom-panel tabs, terminal-session controls and workspace controls from overflowing narrow widths.
- Adapt expanded bottom-panel content height to the actual available workspace height, including keyboard-resized windows; cap the entire panel at 40% of the available workspace height and show a compact hint rather than clipped controls when the body is too short.
- Keep Welcome/Settings/navigation reachable on small screens and maintain minimum touch targets of 48dp for primary controls.
- Make version metadata `0.8.0` / `versionCode 8`; record exact validation truthfully.

## Non-goals
- No Compose-to-WebView rewrite and no editor replacement.
- No new cloud dependencies, analytics or external services.
- No GitHub publication, APK release or claims of physical-device validation.
- No expansion of 0.7.0 agent authority or removal of approval gates.

## Approaches
1. Replace the UI stack: rejected because it risks regressions to the working editor, SAF flows and terminal integration.
2. Patch individual fixed widths/heights without a shared policy: rejected because behavior would drift across screens and become difficult to test.
3. Keep Compose and add a small pure responsive-layout policy used by the top bar, workspace and bottom panel, then harden scrollable control rows and navigation: selected because it preserves the app architecture and makes responsive decisions testable without an Android device.

## Constraints and implementation calls
- Preserve Design Freeze: off-black `#0F1115` / `#121212`, soft terminal green `#8FAF8A` only for action/status, no generic blue/purple/gradients, subtle dividers, monochrome outline icons, no card soup.
- Preserve SAF and existing module contracts.
- Keep all existing top-bar actions available; compact layouts may move the command-palette action into the overflow menu, not remove it.
- Keep Terminal/Output/Problems available; use horizontal scrolling and short-width panel sizing instead of dropping tabs.
- Responsive decisions must use the actual Compose constraints where possible so keyboard `adjustResize` changes can affect the layout.
- Wide layout retains the persistent Explorer and must not display a dead drawer button.

## Builder scope
Audit and update `NexcodeApp`, `StudioTopBar`, `TerminalPanel`, and related responsive helpers/tests. Verify navigation/back behavior, scroll reachability, target sizes and version metadata. Preserve existing behavior outside these targeted layout changes.
