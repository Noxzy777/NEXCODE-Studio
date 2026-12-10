# NEXCODE Studio 0.6.0 — Design

## Intent
Deliver the 0.6.0 Pocket Linux and Android Build Engine milestone on top of the actual 0.5.0 source. A user must be able to provision a real Debian or Ubuntu root filesystem in the app-private Termux-compatible prefix, open a PRoot shell inside that distribution with the selected workspace mounted at `/workspace`, and see honest readiness diagnostics for the Android build tools.

## Goals
- Preserve the 0.5.0 editor, SAF workspace, tabs, AI provider/context/diff/checkpoint system, terminal manager, Shizuku bridge, Preview and APK Inspector.
- Install Debian 13 Trixie and Ubuntu 26.04 LTS using Termux `proot-distro` and OCI registry downloads, not a fabricated empty root directory.
- Verify installed guest identity and executable shell before advertising a distribution as ready.
- Launch the distro using the app-private Termux prefix, `proot-distro login`, isolated host bindings, and an explicit `/workspace` bind.
- Make installation cancellable and report failures without claiming partial installs succeeded.
- Validate the Android build toolchain prerequisites and pass the native Termux `aapt2` path to Android Gradle Plugin when available.
- Increment app metadata to versionName 0.6.0 / versionCode 6.

## Non-goals
- No implementation work for 0.7.0 or 0.8.0.
- No new autonomous AI agent, multi-file AI editor, GGUF runtime, Vulkan/GPU work, extension marketplace, or editor redesign.
- No GitHub repository creation, push, PR, tag, or release.
- No promise of an APK or physical-device validation where the Android SDK/device is unavailable.

## Constraints
- Keep compileSdk/targetSdk at 36 and minSdk at 26; preserve current dependency compatibility.
- Do not bundle Debian/Ubuntu rootfs, Termux `.deb` archives, JDK or Android Build Tools in the APK. Download/install into app-private storage at runtime.
- PRoot's guest root identity is emulated and never grants Android root.
- Keep the existing SAF workspace contract; map its bounded staged copy into guest `/workspace`, and explain that synchronization is still snapshot-based if that remains true.
- Use `proot-distro`'s OCI installation path so image manifests/layers and digest verification are delegated to the upstream installer.
- Current Termux package bootstrap authenticates package archives against SHA-256 in the HTTPS Packages index; it does not yet independently verify signed APT repository metadata or run package maintainer scripts. Preserve this limitation in status documentation.

## Architecture / Approach
Use the existing `TermuxPackageInstaller` to bootstrap host prerequisites including Python, PRoot, `proot-distro`, and the Android build utilities. Invoke `proot-distro` through the app-private Python interpreter, with `TERMUX__PREFIX`, `TERMUX__HOME`, and Termux identity environment variables set to app-owned paths. Install one of the supported OCI image references into its normal private container store. Before enabling terminal launch, validate `/etc/os-release` against the selected distribution and require an executable guest shell. The terminal will call `proot-distro login <name> --isolated --bind <workspace>:/workspace --work-dir /workspace -- /bin/bash --login` (with a safe shell fallback if Bash is absent).

For Android builds, retain the existing Android SDK Platform installer, but don't mistake `android.jar` for complete Build Tools. Detect Java, D8/R8, apksigner, aapt2, and zipalign independently; fail early with a precise missing-tool list. When `aapt2` exists, pass `-Pandroid.aapt2FromMavenOverride=<prefix>/bin/aapt2` to the wrapper process so Gradle doesn't try to run a Linux-host binary on Android.

## Verification
- Add behavioral tests for distribution identity/architecture selection, refusing missing/empty/wrong-distro rootfs, constructing isolated PRoot-Distro login arguments/environment, and reporting missing build tools.
- Run available Kotlin/JVM smoke tests and static checks. Run the full Gradle test/build commands only if Gradle distribution and Android SDK can be obtained in this environment.
- No device verification is claimed unless a real Android device run occurs.
