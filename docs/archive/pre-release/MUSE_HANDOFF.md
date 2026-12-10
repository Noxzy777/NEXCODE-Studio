> Archived handoff note from the pre-release 0.2.0 stage. Its feature list and verification instructions describe that older snapshot only; they are not the current NEXCODE 1.0.0 status.

# Muse handoff — NEXCODE Studio MVP 0.2.0

This package is a source-code handoff, not a verified Android release. Please do not label it release-ready until the build, tests and device checks below have passed.

## What is implemented

- SAF project-folder selection with persisted read/write grants when the provider supports them.
- Workspace restore and explicit close/release of the persisted grant.
- Lazy file-tree browsing, refresh, file/folder creation, rename and delete where the provider advertises support.
- UTF-8 text editor with save/read-only state and unsaved-change prompts.
- SHA-256 pre-save content check to detect external edits. SAF does not provide atomic compare-and-swap, so a small race between check and write remains.
- Bounded project search by path/name and UTF-8 text content.
- Off-black / muted-terminal-green NEXCODE design baseline.
- Android CI workflow intended to run unit tests and assemble a debug APK after the repository is created.

## Not implemented — do not announce as working

- AI provider HTTP calls, model selection, streaming or credential vault.
- PTY terminal, long-running process manager or restored terminal sessions.
- Pocket Linux / PRoot installation and runtime.
- JDK / Gradle / Android SDK downloads and Android app compilation.
- Shizuku, APK inspection/decompilation, live preview or emulator.
- Production language services such as LSP, diagnostics, autocomplete or syntax highlighting.

## First build on a trusted machine or CI runner

Requirements for this 0.2.0 handoff: JDK 17, Gradle 9.6.0, Android SDK Platform 36 and Android Build Tools 36.0.0. The accompanying 2026-12-07 statement that API 37 did not exist is historical and superseded by the current Android 17/API-37 documentation; the 0.9.0 source remains pinned to API 36 pending a complete target-upgrade build. See `docs/BUILD_GUIDE.md`.

The wrapper properties point to Gradle 9.6.0, but wrapper launch scripts and `gradle-wrapper.jar` are intentionally absent from this source handoff. Generate them using a trusted local Gradle installation:

```bash
gradle wrapper --gradle-version 9.6.0 --distribution-type bin
./gradlew --version
./gradlew testDebugUnitTest
./gradlew assembleDebug
```

Expected debug APK path after a successful build:

```text
app/build/outputs/apk/debug/app-debug.apk
```

## Required verification before release

1. Verify dependency/plugin resolution and a clean `testDebugUnitTest` run.
2. Verify `assembleDebug` and install the APK on at least one physical API 26+ Android device.
3. Exercise workspace selection, app restart/permission restoration, read-only provider access, create/rename/delete, save, external-change conflict handling and search.
4. Test at least one provider that supports write operations and one that is read-only or rejects an optional operation.
5. Confirm the target SDK, privacy disclosures, backup policy and store requirements before distribution.
6. Review dependency licenses and select an actual project license. `LICENSE-DECISION.md` is intentionally unresolved; do not claim the project is open-source licensed until a license file is added.
7. Ensure no API keys, signing keys, local.properties, private workspace content or generated binaries are committed.

## CI

The `.github/workflows/android-ci.yml` workflow installs JDK 17, Gradle 9.6.0, Android SDK Platform 36 and Build Tools 36.0.0, then runs unit tests and builds a debug APK artifact. Verify the workflow's actual result on GitHub; its presence in source does not mean CI has passed.
