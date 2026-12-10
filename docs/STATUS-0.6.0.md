# NEXCODE Studio 0.6.0 — implementation and validation status

**Snapshot:** cumulative source based on 0.5.0. This is not a release candidate.  
**Version metadata:** `versionName=0.6.0`, `versionCode=6`.  
**Scope:** 0.6.0 only. No 0.7.0/0.8.0 work was started. No GitHub repository, branch, push, pull request, tag or release was created.

## 1. 0.6.0 implementation

| Area | Status in source | Notes |
|---|---|---|
| Existing IDE foundation | PRESERVED | SAF workspace/editor, tabs/history, project search, AI providers, RepoMap, approval-gated diffs/checkpoints, PTY terminal, Shizuku bridge, HTML Live Preview and APK Inspector remain in the project. |
| Termux-compatible host prefix | IMPROVED | Adds `proot-distro`, PRoot, Python/Python pip, CA certificates, JDK 21 and native Android build utilities. Package archive SHA-256 is checked against the HTTPS Termux `Packages` index. |
| Debian 13 Trixie | IMPLEMENTED IN SOURCE / NOT DEVICE-VERIFIED | Installs `debian:trixie` through the upstream `proot-distro` OCI workflow. |
| Ubuntu 26.04 LTS | IMPLEMENTED IN SOURCE / NOT DEVICE-VERIFIED | Installs `ubuntu:26.04` through the same OCI workflow. |
| OCI/rootfs validation | IMPLEMENTED IN SOURCE | Requires a matching PRoot-Distro `manifest.json`, matching `/etc/os-release` `ID`, executable guest shell, expected rootfs path and no symlink redirection in the path from the private prefix. |
| Linux terminal | IMPLEMENTED IN SOURCE / NOT DEVICE-VERIFIED | Calls `proot-distro login --isolated`, binds the staged project copy at `/workspace`, and enters the selected guest shell. PRoot does not grant Android root. |
| Workspace bridge | PARTIAL | `/workspace` is an app-private snapshot staged from SAF. Changes made inside the Linux guest are not automatically synchronized back to the original SAF directory. |
| Android SDK Platform 36 | IMPLEMENTED IN SOURCE / NOT DEVICE-VERIFIED | Downloads the Google platform archive, checks the repository listing's size and SHA-1, extracts the complete `android-36/` subtree with path and size limits, and requires `android.jar`, `framework.aidl` and matching `source.properties`. |
| Native Build-Tools overlay | IMPLEMENTED IN SOURCE / NOT DEVICE-VERIFIED | Creates an NEXCODE-managed `build-tools/37.0.0` overlay from Termux-native `aapt2`, `aidl`, `zipalign`, `d8`, `apksigner` and D8/apksigner JARs. It is not the official Google Build-Tools archive. The Termux `aapt` package provides `zipalign`; AAPT2 and AIDL are also requested as Termux subpackages. |
| Build Engine preflight | IMPLEMENTED IN SOURCE | Checks JDK 21, native tools, tool JARs and complete Android Platform 36 before invoking Gradle. Gradle receives `android.aapt2FromMavenOverride` pointing to the native Termux AAPT2 executable. |
| Full Android build | NOT VERIFIED | No successful Gradle build or APK creation is claimed. See validation below. |
| Local GGUF / llama.cpp / Vulkan | NOT IMPLEMENTED | No model runtime or GPU inference backend was added in 0.6.0. |
| Autonomous multi-file AI agent | NOT IMPLEMENTED | Existing plan/diff/checkpoint workflow is preserved; no complete autonomous agent was added in this version. |

## 2. Validation actually performed

### Focused Kotlin/JVM tests

- Compiled the focused Linux/runtime, SDK, Build-Toolchain and Build-Engine helper classes with Kotlin/JVM.
- The standalone runner executed `LinuxEnvironmentTest`: **24/24 passed**.
- Coverage includes package/index helpers, PRoot command preparation, Debian/Ubuntu identity and manifest validation, rejection of invalid/missing OCI rootfs, rejection of symlinked rootfs parents, distribution installer success/failure simulation, SDK completeness checks, SDK ZIP traversal rejection, Build-Tools prerequisite checks, and Gradle AAPT2 override construction.
- This runner used local stubs for Android `Build` and the XZ input stream, plus the available coroutines JAR. The XZ stub passes bytes through; this is not a real XZ decompression test. It is also not the Android Gradle/JUnit task.

### Android Gradle test/build attempt

Command attempted:

```bash
./gradlew :app:testDebugUnitTest --no-daemon
```

Result: **BLOCKED before Gradle started.** The wrapper attempted to download Gradle 9.6.0 and failed with `java.net.UnknownHostException: services.gradle.org`.

Consequently, these results are **NOT RUN** in this environment:

- Android Gradle unit-test task;
- full app/Compose compilation;
- Android lint;
- `assembleDebug`;
- APK SHA-256, install or runtime validation;
- physical Android device physical-device validation of package installation, OCI pull, PRoot login, SDK install, Build Engine or responsive Settings UI.

No APK is included in this source package.

## 3. Important technical boundaries

1. **Termux repository trust:** package archives are checked against SHA-256 values in the `Packages` index fetched over HTTPS. The APT `InRelease`/`Release.gpg` OpenPGP signature chain is not independently verified by this installer.
2. **Maintainer scripts:** the existing `.deb` installer does not execute package maintainer scripts (`postinst`, etc.). Packages that require those scripts may need extra setup or may not work completely.
3. **OCI pull:** NEXCODE delegates registry resolution, manifest/layer digest checks and OCI layer extraction to the upstream Termux PRoot-Distro tool. The real registry download and installation have not been exercised in this build environment or on the device.
4. **PRoot security:** PRoot is an unprivileged userspace environment. The guest shell does not gain Android root privileges.
5. **Storage:** distro installation consumes app-private storage. The installer refuses to begin when it can determine that less than 512 MiB is free; actual Debian/Ubuntu image size and free-space needs depend on the image and device.
6. **Workspace synchronization:** the Linux terminal sees a staged `/workspace` copy. Changes inside that copy are not written back to the selected SAF project automatically.
7. **Android SDK:** Platform 36 and the native Build-Tools overlay are separate components. The overlay is NEXCODE-generated and does not provide the full official Google Build-Tools package. Gradle compatibility with this overlay remains unverified until an actual Android build runs.
8. **Network-dependent first run:** OCI images, Termux packages, Google SDK platform files and Gradle/dependencies require working network access. This environment could not resolve `services.gradle.org`.

## 4. Version and publication controls

- `app/build.gradle.kts`: `versionName "0.6.0"`, `versionCode 6`.
- No source was uploaded to GitHub; no repository, push, PR, tag or release was created.
- The work stops at 0.6.0 as requested. No 0.7.0 or 0.8.0 implementation is included.
- A future device/Gradle verification must be recorded separately; it must not be inferred from the focused 24/24 Kotlin/JVM test result.
