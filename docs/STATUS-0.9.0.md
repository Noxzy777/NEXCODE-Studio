# NEXCODE Studio 0.9.0 — implementation and validation status

**Snapshot:** cumulative source based on the verified-integrity 0.8.0 package.  
**Version metadata:** `versionName=0.9.0`, `versionCode=9`.  
**Scope:** archive-input hardening and release/build-pipeline preparation. This is **not** a release candidate. No GitHub repository, push, pull request, tag or release was created.

## 1. 0.9.0 implementation

| Area | Status in source | Notes |
|---|---|---|
| 0.8.0 IDE foundation | PRESERVED | Responsive Compose shell, workspace/editor, AI providers, approval-gated multi-file agent, Pocket Linux, Build Engine, Live Preview, Shizuku and prior features remain cumulative. |
| APK ZIP enumeration | HARDENED | The reader performs one bounded enumeration instead of materializing the entire central-directory name list. |
| APK entry budget | IMPLEMENTED | Maximum 100,000 entries; 1,024 UTF-16 characters per name; 8 Mi aggregate entry-name characters. Duplicate ZIP entry names are rejected. |
| Android manifest budget | IMPLEMENTED | `AndroidManifest.xml` must exist, be non-empty and report a known uncompressed size no greater than 16 MiB. |
| Multidex reporting | IMPROVED | DEX files are returned by numeric multidex suffix (`classes.dex`, `classes2.dex`, `classes10.dex`) rather than lexicographic order. |
| APK archive tests | ADDED | Tests cover manifest presence/emptiness/size, entry-count, per-entry path length, aggregate path metadata, v1 signature discovery and numeric multidex order. |
| Test source namespace | FIXED | Renamed a duplicate top-level `SecretRedactorTest` declaration in `PortedToolsTest.kt`, removing the test JVM class-name collision with the dedicated `SecretRedactorTest.kt`. |
| Android CI toolchain | IMPROVED IN SOURCE | Workflow now installs the pinned NDK `27.2.12479018` and CMake `3.22.1`, which the app's native PTY target declares, in addition to SDK Platform 36 and Build Tools 36.0.0. Remote workflow execution remains pending. |
| SDK target documentation | CORRECTED | Historical 2026-12-07 API-37 availability wording is marked historical; 0.9.0 remains intentionally pinned to API 36 pending full dependency/build verification. |
| Version metadata | UPDATED | `versionName=0.9.0`, `versionCode=9`. |

No new application dependency was added. The Design Freeze remains unchanged: off-black `#0F1115` / `#121212`, terminal accent `#8FAF8A` for actions/status only, subtle dividers and monochrome outline icons.

## 2. Focused validation performed

- The original 0.8.0 source ZIP SHA-256 matched the checksum supplied with the task: `65165de38c37c158c91b94d15cfe53531e33f38bd718860ffb475274b94edd01`.
- **128 focused Kotlin/JVM test cases passed, 0 failed** across 20 pure-Kotlin test classes in a local test harness. This includes `ApkArchiveReaderTest` (7), `AgentPlanTest`, `AgentResponseParserTest`, `TextDiffTest`, `DocumentTabsTest`, `EditHistoryTest`, `FindReplaceTest`, `GutterWindowTest`, `CommandPaletteTest`, `ProviderConfigTest`, `RepoMapTest`, `WorkspaceFileRulesTest`, `FuzzyEditTest`, both secret-redaction suites, `ShellPolicyTest`, `UnifiedPatchTest`, `TextLineNavigationTest` and `StudioLayoutPolicyTest`. JUnit-style methods were executed through a local compatibility shim; this is not the Android Gradle/JUnit task.
- The source tree has 201 `@Test` declarations across 26 test files; the 128 executed tests are a selected pure-Kotlin subset, not a claim that all tests passed.
- Kotlin compiler available in this environment: `kotlinc-jvm 1.9.0`; host JDK: `21.0.12.1`.
- The official Gradle wrapper launch was attempted with `./gradlew --version --no-daemon`. It stopped before Gradle startup while resolving `services.gradle.org`, with `UnknownHostException`.

The 128 selected tests cover the pure-Kotlin production/test pairs compiled in this host run. Compose/Android-framework-dependent suites and the remaining declared tests were not part of this compatibility run. These results do not establish Android framework, Compose, native NDK or APK correctness.

## 3. Not run / not verified

This execution environment has no installed Gradle distribution, Android SDK `sdkmanager`, or `adb`. The wrapper could not download Gradle 9.6.0 because DNS resolution for `services.gradle.org` failed. Therefore the following were **NOT RUN**:

- `:app:testDebugUnitTest` under the real Gradle/JUnit runtime.
- Full Android/Kotlin/Compose compilation and resource processing.
- `lintDebug`.
- `assembleDebug`, APK metadata inspection, APK hash or installation.
- GitHub Actions/remote CI execution.
- Physical physical Android device validation, including SAF, keyboard/insets, responsive panels, terminal/PTy, Shizuku, Pocket Linux and Build Engine behavior.

No APK is included or claimed. A successful checksum of the input source and passing focused JVM tests are not substitutes for an Android build or device test.

## 4. 1.0.0 release gates

1. Run the full Gradle unit-test, lint and debug-assembly tasks on the pinned toolchain (JDK 17, Gradle 9.6.0, Android SDK Platform 36, Build Tools 36.0.0, NDK 27.2.12479018 and CMake 3.22.1).
2. Verify the generated APK itself: package/version, target/min SDK, ABI contents, native `libnexcode_pty.so`, output size and SHA-256.
3. Install and exercise the APK on the physical Android device; record results instead of inferring runtime behavior from source.
4. Triage build/lint findings and complete privacy/security and third-party dependency license reviews.
5. Keep the project license decision explicit; no license has been selected here.
6. Prepare release notes and artifacts. Publishing remains gated on the maintainer's explicit authorization.

## 5. Publication controls

No GitHub repository, remote, push, pull request, tag, release, APK distribution or signing-key operation was created or performed. The project remains a source snapshot pending the 1.0.0 release gates.
