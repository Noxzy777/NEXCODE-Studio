# Testing NEXCODE Studio

This page explains how to run the project's checks and how to interpret their results. The exact 1.0.0 results are recorded in [validation-1.0.0.md](validation-1.0.0.md).

## Automated checks

Run the tasks from the repository root, preferably one at a time:

```bash
./gradlew :app:compileDebugKotlin
./gradlew :app:testDebugUnitTest
./gradlew :app:lintDebug
./gradlew :app:assembleDebug
```

| Task | What it checks |
|---|---|
| `:app:compileDebugKotlin` | Kotlin compilation for the debug variant. |
| `:app:testDebugUnitTest` | Local unit tests. Skipped tests are not passes. |
| `:app:lintDebug` | Android lint findings for the debug variant. |
| `:app:assembleDebug` | Full debug APK assembly, including native build steps. |

A task is successful only when Gradle exits successfully. Do not infer that APK assembly passed from Kotlin compilation or lint results.

## Reported 1.0.0 results

The latest report records:

- Kotlin compilation: successful.
- Unit tests: 581 test cases reported; 3 failures and 3 skipped.
- Android lint: successful, with zero errors.
- Debug APK assembly: blocked on the ARM64 build host because the installed CMake 3.22.1 executable was built for x86-64.
- Physical-device testing: pending.

The 1.0.0 DEBUG APK available in the GitHub Release is a previously built artifact that was found and validated separately. Its availability does not change the result of the later ARM64 assembly attempt.

## Device verification checklist

Automated tests do not replace hands-on testing. Before treating a build as ready for wider distribution, test at least:

- Opening a workspace, changing folders, revoking permissions, and reopening the app.
- Editing, saving, undo/redo, and detecting external file changes.
- Large files, narrow screens, keyboard visibility, and system insets.
- Terminal startup, command cancellation, PTY behavior, and fallback labeling.
- Shizuku permission, connection, revocation, and explicit authorization.
- AI provider configuration, invalid credentials, network errors, cancellation, and secret redaction.
- MCP connection lifecycle, tool classification, and confirmation behavior.
- Pocket Linux / PRoot and Android Build Engine prerequisites on the target device.

Record the device model, Android version, exact steps, and outcome. Remove credentials and private project data from logs before sharing them.

## Test reporting rules

- Report the number of tests, failures, errors, and skipped tests separately.
- Keep results from isolated Kotlin checks separate from Gradle/JUnit results.
- Keep build-host failures separate from source compilation failures.
- Do not describe source inspection as runtime verification.
- Do not describe a prebuilt APK as the output of a build attempt that failed.
