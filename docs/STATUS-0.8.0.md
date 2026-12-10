# NEXCODE Studio 0.8.0 — implementation and validation status

**Snapshot:** cumulative source based on 0.7.0. This is not a release candidate.  
**Version metadata:** `versionName=0.8.0`, `versionCode=8`.  
**Scope:** responsive IDE integration only. No GitHub repository, push, pull request, tag or release was created.

## 1. 0.8.0 implementation

| Area | Status in source | Notes |
|---|---|---|
| 0.7.0 agent | PRESERVED | Bounded multi-file workspace context, RepoMap, explicit hunk approval, credential redaction, checkpoint and rewind behavior remain. |
| Layout policy | IMPLEMENTED | Shared pure-Kotlin policy centralizes the persistent Explorer threshold (840dp), compact top-bar threshold (below 400dp) and expanded bottom-panel content heights capped at 40% of workspace height (including the 48dp tab strip), with a compact hint instead of clipped controls in very short windows. |
| Wide navigation | IMPROVED | The persistent Explorer remains; the top-bar drawer button is hidden when no drawer exists, avoiding a no-op control. |
| Compact top bar | IMPLEMENTED | The command palette moves to the overflow menu under 400dp; search and navigation actions remain available. Build has a 48dp minimum target. |
| Editor mode tabs | IMPROVED | Código/Chat/Preview tabs can scroll horizontally rather than being clipped by a narrow window. |
| Bottom panel | IMPROVED | Terminal/Output/Problems tabs use a LazyRow; expanded content height is derived from current workspace constraints and caps the full panel at 40% of available height; very short windows show a compact hint instead of clipped controls. |
| Terminal sessions | IMPROVED | Session selector uses a horizontal LazyRow so multiple sessions do not force action buttons offscreen. |
| Assistant quick actions | IMPROVED | Quick actions use a horizontal LazyRow and preserve the established dark/green visual style. |
| Editor toolbar | IMPROVED | Toolbar controls are horizontally scrollable on narrow widths; close-tab control is 48dp. |
| Problems navigation | IMPLEMENTED | Selecting a diagnostic switches to Código, collapses the bottom panel and places the editor selection at the reported source line. LF, CRLF, blank-line and invalid line-number offsets are covered by tests. |
| Accessibility | IMPROVED | Primary icon-only top-bar and bottom-panel actions expose content descriptions. |
| Settings/onboarding | PRESERVED | Welcome screen remains scrollable with both folder selection and Settings actions; Settings remains vertically scrollable. |
| Design Freeze | PRESERVED | Off-black surfaces, `#8FAF8A` action/status accent, subtle dividers and monochrome outline icons retained; no generic blue/purple surfaces or WebView rewrite. |

## 2. Focused validation actually performed

Two separate local Kotlin/JVM validations were performed:

- **Existing 0.7.0 focused baseline:** 58 passed, 0 failed. The previously built focused runner was executed again; the 0.7.0 agent files were not modified by 0.8.0.
- **New 0.8.0 focused tests:** 8 passed, 0 failed. The responsive policy and line-navigation production sources were compiled with `kotlinc` against a local JUnit-compatible test runner. The test cases cover width thresholds, bounded heights, LF, CRLF, blank lines and invalid line numbers.

These are focused pure Kotlin tests. They do not compile the Compose UI or exercise Android framework behavior.

## 3. Android build and device verification

The command `./gradlew --offline :app:testDebugUnitTest --no-daemon` was attempted. It failed before Gradle started because the wrapper attempted to download `gradle-9.6.0-bin.zip` and DNS resolution for `services.gradle.org` failed with `UnknownHostException`.

Therefore the following remain **NOT RUN / NOT VERIFIED**:

- Android Gradle unit-test task and full Compose/Kotlin Android compilation.
- Android lint and `assembleDebug`.
- APK hash, installation and runtime checks.
- physical Android device validation of 320dp/short-height/landscape layouts, keyboard resizing, drawer/back behavior, terminal interaction and accessibility traversal.

No APK is included or claimed. Source-level layout improvements and focused JVM tests are not substitutes for a real Android build or physical-device test.

## 4. Scope and publication

- `app/build.gradle.kts`: `versionName "0.8.0"`, `versionCode 8`.
- README, CHANGELOG and ROADMAP now describe 0.8.0 and its validation boundaries.
- 0.6.0 and 0.7.0 historical status reports are preserved unchanged.
- No GitHub publication or release action was performed. Publication remains prohibited until the user explicitly authorizes the 1.0.0 launch.
- No work beyond 0.8.0 is included in this snapshot.
