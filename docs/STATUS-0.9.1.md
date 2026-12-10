# NEXCODE Studio 0.9.1 — audit-correction candidate status

**Base:** exact `NEXCODE-Studio-0.9.0-source.zip` whose SHA-256 was `b77381fe22588ebb3dc078b1334fb8073781be229675ca57a1fc96610256d748`.  
**Version metadata:** `versionName=0.9.1`, `versionCode=10`.  
**State:** source patch candidate only; **not build-verified, not release-ready**. No GitHub repository, push, pull request, tag or release was created.

## 1. Independent audit findings and disposition

| Harness finding | Reinspection of the exact 0.9.0 ZIP | 0.9.1 change |
|---|---|---|
| `WorkspaceRepository.kt:234` — unresolved `resolver.createDocument` | CONFIRMED | Replaced with `DocumentsContract.createDocument(resolver, rootUri, mimeType, fileName)`, matching the existing SAF API use elsewhere in the same class. |
| `NexcodeViewModel.kt:1650` — nullable `AgentPlan?` assigned to non-null `AgentPlan` | CONFIRMED | Store the nullable `resolveAgentReview` result in `reviewedPlan`, then assign it to the nullable `NexcodeUiState.agentPlan` property. |
| `NexcodeViewModel.kt:2008, 2010` — unresolved `AndroidBuildToolchain` | CONFIRMED | Added `import com.x4r.nexcode.core.env.AndroidBuildToolchain`; its declaration is `internal` in the same app module, so cross-package use within that module is permitted. |
| `SecretRedactor.kt:99` — literal `[redacted]` replacing regex syntax | NOT REPRODUCED | The exact ZIP contains a complete `Regex(...)` declaration at this location. No source change needed. |
| `HttpAiProvider.kt:79, ~88` — broken Authorization string | NOT REPRODUCED | The exact ZIP contains `"Bearer $apiKey"` in the OpenAI-compatible route and has no corresponding malformed Ollama Authorization string. No source change needed. |

The string `[redacted]` appears intentionally throughout `SecretRedactor.kt` as a replacement value. It is not, in this archive, a Kotlin syntax token substituted for the regex declaration. The Harness report may have inspected a different extracted copy or encountered a redaction/reporting artifact; the available evidence does not establish the cause.

## 2. Files changed

- `app/src/main/java/com/x4r/nexcode/core/storage/WorkspaceRepository.kt`
- `app/src/main/java/com/x4r/nexcode/ui/state/NexcodeViewModel.kt`
- `app/build.gradle.kts` — patch version metadata only (`0.9.1` / code `10`)
- `README.md`, `CHANGELOG.md`, `docs/ROADMAP.md`, `docs/TESTING.md`, `docs/BUILD_GUIDE.md`
- Added this report as `docs/STATUS-0.9.1.md`

No changes were made to the product design system, dependency versions, compileSdk/targetSdk, NDK, CMake, or third-party code.

## 3. Checks performed

| Check | Result | Detail |
|---|---|---|
| Input ZIP integrity | PASS | Original archive passed ZIP listing; SHA-256 matched the prior 0.9.0 package checksum. |
| Three code fixes | SOURCE CHECK PASS | Exact target snippets and imports were re-inspected after editing. A separate static assertion script checked all nine expected/forbidden source patterns and version fields: 9/9 passed. |
| Redacted-file reinspection | PASS | `SecretRedactor.kt` and `HttpAiProvider.kt` contain valid-looking source in the exact archive; no malformed literal was found. |
| Kotlin compiler availability | PASS | Host compiler reports `kotlinc-jvm 1.9.0`; JDK is 21.0.12.1. |
| Standalone Kotlin smoke compile | PASS (3 smoke checks) | `SecretRedactor.kt`, `AndroidSdk.kt` and `AndroidBuildToolchain.kt` compiled together with host `kotlinc-jvm 1.9.0`; a small runtime smoke program confirmed API-key redaction, password redaction and preservation of `PWD` directory values. Two existing Java `URL(String)` deprecation warnings were emitted in `AndroidSdk.kt`. |
| Gradle wrapper | BLOCKED | `./gradlew --version --no-daemon` failed before Gradle startup with `UnknownHostException: services.gradle.org`. |

## 4. Explicitly not verified

- Full `:app:compileDebugKotlin` / Compose and Android resource compilation.
- `:app:testDebugUnitTest` under Gradle/JUnit.
- `:app:lintDebug`.
- `:app:assembleDebug` or any APK output.
- NDK 27.2.12479018 / CMake 3.22.1 integration.
- Installation or runtime behavior on the physical Android device.

The current container also has no configured `ANDROID_HOME` / `ANDROID_SDK_ROOT`, `sdkmanager` or `adb`. The Gradle wrapper could not fetch the pinned Gradle distribution because DNS resolution failed. Do not interpret standalone Kotlin compilation as proof that the Android application compiles.

## 5. Remaining release gates

1. Run a complete Android build on the pinned JDK/Gradle/SDK/NDK/CMake toolchain.
2. Run all Gradle unit tests and lint; triage every failure and warning.
3. Generate and inspect a debug APK, verify package/version/ABIs/native PTY library and SHA-256.
4. Install on the physical Android device and record hands-on checks for SAF, editor layout/insets, terminal/PTy, Pocket Linux, Build Engine and APK Inspector.
5. Only after those gates, decide whether a 1.0.0 release candidate is justified.

No APK is included or claimed. No external publication was performed.
