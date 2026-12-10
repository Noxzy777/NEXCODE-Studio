# Build Guide — NEXCODE Studio

## 0.9.9 build rules (read first)

- **Only the coordinator runs Gradle.** Subagent sessions (depth 2) have
  Java TCP blocked in the sandbox, so `./gradlew` fails there with
  `Connection reset` to the Maven relay. Subagents verify with isolated
  `kotlinc` checks only; the coordinator runs `testDebugUnitTest`,
  `lintDebug`, `assembleDebug` and `assembleRelease`.
- **Canonical environment:** `JAVA_HOME=~/workspace/vyrax-build/jdk`,
  `ANDROID_HOME=~/workspace/android-sdk` (this is the SDK that has NDK
  27.2.12479018 — the vyrax-build SDK does NOT), `ANDROID_SDK_ROOT` equal
  to `ANDROID_HOME`, `GRADLE_USER_HOME=~/workspace/vyrax-build/gradle-home`.
  The Maven relay runs on `127.0.0.1:8899` and dies periodically — check
  `ss -ltn | grep 8899` and restart it with `~/workspace/vyrax-build/run-relay.sh`
  before every build.
- **One build at a time**, never in parallel, never pipe a build through
  `tail` when the exit code matters — redirect to a log file, check `$?`,
  then verify the artifact itself (timestamp, size, SHA-256, badging).
- **Release signing:** `keystore.properties` lives OUTSIDE the tree
  (`NEXCODE_KEYSTORE_PROPERTIES` env var, `../keystore.properties`, or the
  gitignored repo-root file). Never commit it. Without it `assembleRelease`
  is unsigned. Debug builds stay debuggable for development only.
- **Release hardening (0.9.9):** release builds run R8 (`isMinifyEnabled`,
  `isShrinkResources`) with `app/proguard-rules.pro`. After every release
  build, verify the APK with `jadx` (service, Binder Stub and JNI entry
  points must survive) — a missing `-keep` is a runtime crash, not a
  compile error.
- **Version catalog:** dependencies live in `gradle/libs.versions.toml`
  (mechanical move, no version changes). Edit versions there, not inline.

## Requirements (source-pinned 2026-12-09, 0.9.9)

| Component | Version | Notes |
|---|---|---|
| JDK | 17 (Temurin 17.0.21.1) | AGP 9.5.0 requires JDK 17 |
| Gradle | 9.6.0 | Via the official wrapper (`gradlew`) |
| Android SDK Platform | **android-36** | `compileSdk 36` / `targetSdk 36` are pinned for this 0.9.9 source snapshot |
| Android Build Tools | 36.0.0 | `build-tools;36.0.0` |
| Android NDK | 27.2.12479018 | Pinned in `app/build.gradle.kts` for the native PTY library |
| CMake | 3.22.1 | Pinned in `externalNativeBuild.cmake.version` |
| Kotlin / Compose compiler | 2.5.0 | H-11: fixes CVE-2026-53914 (Kotlin build-cache deserialization). Do not change independently |
| Compose BOM | 2025.09.01 | Pinned in `gradle/libs.versions.toml` — see note below |
| Activity / Lifecycle | 1.10.1 / 2.9.3 | Pinned to the SDK-36-compatible set (see note) |
| minSdk / targetSdk | 26 / 36 | Android 8.0+ |
| Version | 0.9.9 / versionCode 14 | `app/build.gradle.kts` (`BuildConfig.VERSION_NAME`) |

### SDK target policy for this snapshot

This 0.9.2 source intentionally remains on `compileSdk = 36` and
`targetSdk = 36`. The historical 2026-12-07 audit said that
`platforms;android-37` was unavailable in the SDK repository queried at that
time. That historical availability claim must not be treated as current:
Android's current platform documentation identifies API 37 as Android 17,
and AGP 9.5 supports API levels through 37. API support in AGP documentation
is not, by itself, proof that a particular SDK package is installed or that
the project's complete dependency set compiles against it.

Before changing this project's SDK target, install `platforms;android-37`
with `sdkmanager`, inspect every resolved AndroidX/Compose AAR's
`aar-metadata.properties` for `minCompileSdk`, then run the complete Gradle
test, lint and assemble tasks. Until that validation is performed, keep the
0.9.2 source pinned to API 36; do not infer an SDK upgrade from the API level
number alone. References: [Android 17 platform/API reference](https://developer.android.com/about/versions/17/reference) and [AGP 9.5.0 release notes](https://developer.android.com/build/releases/agp-9-5-0-release-notes).

### Why the current dependency set remains pinned

A 2026-12-07 attempt to use the newer Compose BOM 2026.12.00, Activity 1.13.0
and Lifecycle 2.11.1 failed the project's API-36 AAR metadata check because
those resolved artifacts required a higher compile SDK. The source was
returned to Compose BOM **2025.09.01**, Activity **1.10.1** and Lifecycle
**2.9.3**. This is the existing tested dependency baseline for `compileSdk
36`, not a claim that API 37 does not exist. Re-evaluate the dependency set
only alongside an actual SDK-37 build.

## Verified build results — 2026-12-07 (after Gabriel's explicit authorization to compile/test)

Environment: this VM, JDK Temurin 17.0.21.1, Gradle 9.6.0, SDK
`platforms;android-36` + `build-tools;36.0.0`, `./gradlew --no-daemon`,
one task at a time, logs redirected to files (exit codes checked, not
piped through `tail`).

| Command | Result |
|---|---|
| `./gradlew testDebugUnitTest` | **BUILD SUCCESSFUL** (1m 29s) — **49/49 tests passed, 0 failures, 0 errors, 0 skipped** (see `docs/TESTING.md` for the per-suite breakdown) |
| `./gradlew lintDebug` | **BUILD SUCCESSFUL** (3m 4s) — **0 errors, 19 warnings** (see `docs/TESTING.md`) |
| `./gradlew assembleDebug` | **BUILD SUCCESSFUL** (2m 53s) — APK below |

APK: `app/build/outputs/apk/debug/app-debug.apk` — **11,415,620 bytes**,
built 2026-12-07 23:06 UTC. Verified with `aapt2 dump badging`:
`com.x4r.nexcode`, `versionCode='2'`, `versionName='0.2.0'`,
`compileSdkVersion='36'`, `targetSdkVersion:'36'`, label
`NEXCODE Studio`.

SHA-256: `25b788c4f735f4be37d81bf5ce3c962b5226d5c56a8d3ca0602d12f0bbd15bf0`

Fixes required to reach green (all in this repo, committed locally):
- Dependency set aligned to SDK 36 (above) — first attempt failed at
  `checkDebugAarMetadata` with 14 `minCompileSdk` issues.
- `ProjectExplorer.kt`: unqualified enum references `CREATE_FILE` /
  `CREATE_FOLDER` (3 occurrences) — pre-existing MVP bug, never compiled
  before; fixed to `ExplorerDialogMode.CREATE_FILE` /
  `ExplorerDialogMode.CREATE_FOLDER`.

**Not verified:** device installation/runtime (`VERIFIED ON DEVICE`
remains pending on Gabriel's Redmi 13 — see `docs/TESTING.md`).

## First build

```bash
# Install the exact packages declared by app/build.gradle.kts.
sdkmanager --install \
  "platforms;android-36" \
  "build-tools;36.0.0" \
  "ndk;27.2.12479018" \
  "cmake;3.22.1"

# Canonical environment for this VM (see "0.9.9 build rules" above).
export JAVA_HOME=~/workspace/vyrax-build/jdk
export ANDROID_HOME=~/workspace/android-sdk
export ANDROID_SDK_ROOT=$ANDROID_HOME
export GRADLE_USER_HOME=~/workspace/vyrax-build/gradle-home
# Check the relay first: ss -ltn | grep 8899 (restart with run-relay.sh if dead).

./gradlew --version
./gradlew clean
./gradlew testDebugUnitTest
./gradlew lintDebug
./gradlew assembleDebug
# Release (minified, shrunk, signed when a keystore is configured — see
# "0.9.9 build rules" above; unsigned without one):
./gradlew assembleRelease
```

Expected APK: `app/build/outputs/apk/debug/app-debug.apk` (debug) or
`app/build/outputs/apk/release/app-release.apk` (release).

## Environment quirks (this VM)

- The VM routes egress through an authenticated proxy. Gradle needs the proxy
  as `systemProp.http(s).proxyHost/Port/User/Password` in
  `~/.gradle/gradle.properties` (local file, never committed; the password
  rotates per session — derive it from `$https_proxy` at build time).
- Gradle's daemon resolves `user.home` via `/etc/passwd` (root → `/root`),
  while the shell `$HOME` is `/home/hatch`. Keep `~/.gradle/gradle.properties`
  in sync in both homes, or set `GRADLE_USER_HOME` explicitly.
- The Gradle daemon needs `-Djava.net.preferIPv4Stack=true` here
  (`_JAVA_OPTIONS`), otherwise daemon communication fails in this sandbox.
- `gradle.properties` sets `-Xmx3g`; on memory-constrained machines pass
  `-Dorg.gradle.jvmargs="-Xmx1536m -Dfile.encoding=UTF-8"` instead.
- Run **one Gradle build at a time**, never in parallel, and never pipe a
  build through `tail` when the exit code matters — redirect to a log file,
  check `$?`, then verify the artifact itself (timestamp, size, SHA-256).

## Install on a device

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Then exercise: workspace selection, restart/permission restore, read-only
provider, create/rename/delete, save, external-change conflict, search.
See `docs/TESTING.md` for the checklist. No device test has been run in this
environment — device verification is explicitly pending on Gabriel's Redmi 13.

## CI

`.github/workflows/android-ci.yml` installs JDK 17, Gradle 9.6.0 and
`platforms;android-36` + `build-tools;36.0.0`, then runs
`testDebugUnitTest`, `lintDebug` and `assembleDebug` via `./gradlew` and
uploads the debug APK as an artifact. All actions are pinned by full commit
SHA (tag in the trailing comment, L-25); to upgrade one, resolve the new tag
to its commit SHA with
`git ls-remote https://github.com/<owner>/<repo>.git 'refs/tags/vX'` and
update the SHA and the comment together. CI passing does not replace a device
test.
