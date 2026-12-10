# NEXCODE Studio 1.0.0 — Engineering verification

**Report date:** December 10, 2026  
**Source version:** `versionName=1.0.0`, `versionCode=15`  
**Package:** `com.x4r.nexcode`

This page records the latest validation results reported for the published 1.0.0 source. It is an engineering record, not a product feature list.

## Environment and results

The validation was run on an Android ARM64 environment using Termux / AndroidHarness. The Android SDK's bundled CMake 3.22.1 executable was an x86-64 ELF binary and could not run on the ARM64 host.

| Task | Result | Details |
|---|---|---|
| `:app:compileDebugKotlin` | **Passed** | Build completed with zero Kotlin compilation errors. |
| `:app:testDebugUnitTest` | **Partial** | 581 test cases reported; 3 failed and 3 were skipped. |
| `:app:lintDebug` | **Passed** | Build completed with zero lint errors. |
| `:app:assembleDebug` | **Blocked** | Native build stopped because the bundled CMake executable targets x86-64, while the host is ARM64. |

### Failing tests

The report identified these failures in the 1.0.0 source snapshot:

1. `LinuxEnvironmentTest > Android Build Engine passes the native aapt2 override to Gradle` — `ComparisonFailure`.
2. `ShellPolicyHardeningTest > script reading an absolute path outside the workspace is blocked` — `AssertionError`.
3. `ShizukuServiceTest > exec identity probe is exempt from validation` — `AssertionError`.

The three skipped tests are not counted as passing. These failures should be investigated and fixed in a later source revision.

## Published DEBUG APK

A prebuilt DEBUG APK was located separately from the failed `assembleDebug` attempt and attached to the GitHub Release after its archive integrity and package metadata were checked.

| Item | Value |
|---|---|
| File | `NEXCODE-1.0.0-DEBUG.apk` |
| Package | `com.x4r.nexcode` |
| Version | `1.0.0` |
| Version code | `15` |
| Size | 12,991,550 bytes |
| SHA-256 | `11a2f0b098c56c9ffa44147cb6ba272642f52e64ec0a5fd93085c97639766e55` |
| Release asset | [Download DEBUG APK](https://github.com/Noxzy777/NEXCODE-Studio/releases/download/v1.0.0/NEXCODE-1.0.0-DEBUG.apk) |

**Important:** this confirms that a previously built APK is available for download. It does not mean the ARM64 validation environment successfully rebuilt it.

## Still to verify

- Broader compatibility testing on physical Android devices across manufacturers, Android versions, screen sizes, and hardware classes. Initial hands-on testing on one physical Android device has been reported as successful.
- Re-run the full unit-test suite after fixing the three failures.
- Re-run lint and native APK assembly in a compatible build environment.
- Verify PTY, Shizuku, Pocket Linux / PRoot, provider connections, MCP flows, and Android Build Engine behavior at runtime.
- Prepare and verify a production-signed APK separately from the DEBUG artifact.

## Interpretation

A successful Kotlin compilation and a lint run with zero errors are useful checks, but they do not establish that the complete application builds, installs, or works correctly on every device. The source, test report, prebuilt DEBUG APK, and physical-device validation are separate pieces of evidence and should be described separately.
