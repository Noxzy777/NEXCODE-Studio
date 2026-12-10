# NEXCODE Studio 0.4.0 — Implementation status

This is a working source snapshot based on the supplied 0.3.0 project. It is not a release candidate and does not include a verified APK.

## Implementation matrix

| Area | Status | Evidence / boundary |
|---|---|---|
| Workspace onboarding | IMPLEMENTED | Full-width folder action, vertical scrolling, settings escape path and larger explorer action target. |
| Android safe drawing | IMPLEMENTED | `enableEdgeToEdge`, safe-drawing insets around the app, and `adjustResize`. |
| Back navigation | IMPLEMENTED | Back closes the drawer/palette/build confirmation and returns from secondary destinations to Workspace. |
| Android Build Engine | IMPLEMENTED (source) / BLOCKED | SAF staging, bounded copy, Gradle Wrapper process, streaming output, cancellation and APK export are in source. A complete Linux/JDK/SDK/Build Tools runtime is not provisioned here. |
| APK Inspector | IMPLEMENTED (source) | Read-only package metadata, permissions, components, DEX entries, APK SHA-256 and signer-certificate fingerprints. APK import capped at 512 MiB. Scheme-level v2/v3 verification is not claimed. |
| HTML Live Preview | PARTIAL | Inline HTML/CSS/JavaScript, editor-change refresh, manual refresh, console and a basic DOM element outline emitted to the console. Network/navigation and external resources blocked; SAF-relative assets and Eruda are absent. |
| Pocket Linux | NOT IMPLEMENTED / BLOCKED | Package-index and prefix-detection foundations exist from 0.3.0; complete .deb installer, PRoot runtime and distribution bootstrap are not implemented. |
| NEXCODE AI context | IMPLEMENTED (incremental) | Context includes up to six open tabs, workspace label and RepoMap within 12,000 characters. Existing provider/plan/diff/checkpoint foundation retained. Full autonomous project agent is not implemented. |
| Command Palette | IMPLEMENTED (incremental) | Added discoverable APK Inspector and Build commands. |
| Small-screen action wrapping | IMPLEMENTED | Settings and project-search actions use wrapping layouts instead of requiring a single horizontal row. |
| Shizuku / PTY / RepoMap / diff / checkpoints | PRESERVED | Existing 0.3.0 foundation retained; device behavior remains unverified in this environment. |
| GPU / Vulkan / llama.cpp | BLOCKED | No local GPU inference module or device validation is included. |
| GitHub publication | NOT PERFORMED | No repository, push, pull request or release was created. Publication remains prohibited until explicit authorization for 1.0.0. |

## Validation actually performed here

- **TESTED:** Kotlin/JVM smoke compile of `AndroidBuildToolchain.kt`, `AndroidSdk.kt`, `AndroidOnDeviceBuildEngine.kt` and `ApkArchiveReader.kt` using `kotlinc-jvm 1.9.0` — passed.
- **TESTED:** nine manual assertions covering missing Gradle Wrapper/JDK guards, SDK repository metadata parsing, Command Palette registration/availability, AndroidManifest entry detection, DEX enumeration, v1 signature-file enumeration and rejection of a non-APK archive — passed.
- **NOT RUN:** 146 JUnit test methods currently exist in the source tree; this count is static and does not mean they passed.
- **NOT RUN:** Android Gradle unit-test suite, lint, Compose compilation, APK assembly and APK SHA-256. The Gradle 9.6.0 wrapper could not download its distribution because network resolution is unavailable in this environment; no Android SDK / `ANDROID_HOME` is installed.
- **NOT VERIFIED ON DEVICE:** physical Android device layout, workspace picker flow, keyboard/insets, PTY, Shizuku, Build Engine and APK Inspector runtime.

## Known technical limits

1. Build Engine can stage and invoke Gradle, but this snapshot does not install PRoot, a complete JDK, the complete Android SDK or Build Tools. Expect an actionable prerequisite error until those are provisioned; no successful device build is claimed.
2. HTML preview runs inline JavaScript, but linked assets from other SAF documents are not resolved. External requests and navigation are intentionally blocked.
3. APK signer certificate fingerprints are reported from Android PackageManager. The Inspector does not claim independent cryptographic validation of every APK signature scheme.
4. The UI changes address concrete source-level layout and navigation problems, but only a physical Android device device run can establish actual device compatibility.

## Version metadata

- `versionName`: `0.4.0`
- `versionCode`: `4`
