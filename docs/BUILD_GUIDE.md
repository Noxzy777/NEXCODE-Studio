# Build NEXCODE Studio from source

This guide describes the toolchain declared by the current `main` branch. It is not a claim that every host environment can complete the native build today.

## Requirements

| Tool | Project setting |
|---|---|
| JDK | 17 |
| Gradle | 9.6.0 through the included wrapper |
| Android Gradle Plugin | 9.5.0 |
| Kotlin | 2.5.0 |
| Android SDK Platform | 36 |
| Android Build Tools | 36.0.0 |
| Android NDK | 27.2.12479018 |
| CMake | 3.22.1 |
| Minimum Android version | Android 8.0 (API 26) |

The Android app uses Kotlin and Jetpack Compose. The terminal's PTY backend includes native C++ code, so the NDK and CMake are required for a complete native build.

## Get the source

```bash
git clone https://github.com/Noxzy777/NEXCODE-Studio.git
cd NEXCODE-Studio
```

On Linux or macOS, make the wrapper executable if needed:

```bash
chmod +x ./gradlew
```

## Install the Android SDK components

Make sure `ANDROID_HOME` or `ANDROID_SDK_ROOT` points to your SDK directory and that the SDK command-line tools are on your PATH. Install the versions used by this project:

```bash
sdkmanager "platforms;android-36" "build-tools;36.0.0" "ndk;27.2.12479018" "cmake;3.22.1"
```

Use a JDK 17 installation for Gradle. The wrapper downloads the project's pinned Gradle distribution when it is not already cached.

## Build and verify

Run each task separately so its exit code is clear:

```bash
./gradlew --version
./gradlew :app:compileDebugKotlin
./gradlew :app:testDebugUnitTest
./gradlew :app:lintDebug
./gradlew :app:assembleDebug
```

The Windows wrapper is `gradlew.bat`; use the same Gradle task names.

The expected output for a successful debug assembly is:

```
app/build/outputs/apk/debug/app-debug.apk
```

## Current 1.0.0 environment note

The latest reported ARM64 run completed Kotlin compilation and lint with zero lint errors. The unit-test task reported 581 test cases, with 3 failures and 3 skipped. Native APK assembly did not complete because the installed CMake 3.22.1 executable was an x86-64 ELF binary and the build host was ARM64.

A previously built DEBUG APK is attached to the [v1.0.0 GitHub Release](https://github.com/Noxzy777/NEXCODE-Studio/releases/tag/v1.0.0). That artifact was validated and uploaded separately; it should not be confused with a successful rebuild on the ARM64 host. See the [verification report](validation-1.0.0.md).

## Signing and distribution

- `assembleDebug` creates a debuggable development build. It is not a production release.
- A production build requires a release signing configuration and a protected keystore.
- Never put `keystore.properties`, signing keys, passwords, API keys, `local.properties`, or SDK paths into Git.
- The repository's `.gitignore` excludes common local secrets and generated build outputs. Check every release archive before publishing it.

## Notes

A successful Kotlin compilation does not prove that the native PTY library builds. A successful build does not prove runtime behavior on every Android device. Verify the APK metadata, install it on a physical device, and exercise the workflows that matter before calling a build production-ready.
