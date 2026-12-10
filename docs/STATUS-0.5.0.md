# NEXCODE Studio 0.5.0 — Implementation and validation status

Cumulative development snapshot based on 0.4.0. **Not a release candidate and no verified APK is included.** No GitHub repository, push, pull request, tag or release was created.

## Cumulative progression

| Area | 0.5.0 status | What is present / what remains |
|---|---|---|
| 0.3.0 / 0.4.0 foundation | PRESERVED | SAF workspace/editor, tabs/history, search, RepoMap, provider streaming, AI plan/diff approvals/checkpoints, PTY/pipe terminal, Shizuku bridge, Build Engine runner and APK Inspector source remain. |
| Pocket Linux package bootstrap | IMPLEMENTED IN SOURCE | Termux Packages index, dependency resolution (alternatives + `Provides`), bounded HTTPS downloads, package SHA-256 check, Debian ar + `data.tar.xz` extraction, private prefix manifest, staged package merge and cancellation. |
| Package installation hardening | IMPLEMENTED IN SOURCE / NOT SECURITY-AUDITED | TAR checksum, path boundary, relative/absolute symlink containment, hard-link checks, special-file rejection, 100,000-entry cap, per-package staging, download/expanded-size limits. Package maintainer scripts are never run. The APT `InRelease`/`Release.gpg` signature chain is **not** independently verified; SHA-256 is taken from the HTTPS `Packages` index. |
| PRoot terminal | IMPLEMENTED IN SOURCE / NOT VERIFIED ON DEVICE | Generalized terminal process sessions launch PRoot using PTY or pipe fallback, bind `/dev`, `/proc`, `/sys`, app-private Termux prefix and a staged `/workspace`. `-0` is fake guest UID/GID mapping only, not Android root. A complete Debian/Ubuntu rootfs and first-boot setup are not included. |
| Pocket Linux workspace | PARTIAL | `/workspace` is a per-session app-private copy made from SAF. Changes inside that copy are **not automatically written back** to the original project folder. Session close removes that snapshot. |
| HTML Live Preview | IMPROVED / PARTIAL | Local relative resources are served from a bounded cache copy of the workspace. Added mobile/desktop viewport, refresh, asset refresh, console clear, JS runtime errors/unhandled rejections and DOM outline. External network/navigation, file/content access remain blocked. Asset cache is a snapshot; refresh is manual after external project-file changes. |
| NEXCODE AI context | INCREMENTAL | Context now includes up to six open tabs, relative paths, bounded explorer snapshot, RepoMap and up to 30 static diagnostics under a strict character budget. AI edits still target an open file and require per-hunk approval/checkpoint. Full autonomous multi-file operation is not implemented. |
| Local AI / GGUF | NOT IMPLEMENTED | Existing Ollama/OpenAI-compatible provider can connect to a separately running local endpoint. No embedded llama.cpp runtime, model downloader, GGUF loader or GPU/Vulkan backend is included. See `docs/LOCAL-AI-MODELS.md` for research candidates only. |
| Android SDK Platform | PARTIAL | Settings can fetch Google's platform 36 package, compare archive size and SHA-1 from the Google repository listing, and extract `android.jar`. This does not install a complete SDK or Build Tools. |
| Android Build Engine | SOURCE PRESENT / BLOCKED | Workspace staging, Gradle Wrapper invocation, process output, cancellation, APK detection and SAF export remain. JDK, Android Build Tools, host-binary compatibility and a full runtime environment have not been verified. Do not assume Platform 36 `android.jar` alone is sufficient. |
| APK Inspector | IMPLEMENTED IN SOURCE | Read-only package/version/SDK metadata, permissions, component names, DEX entries, APK SHA-256 and signer certificate fingerprints. It does not independently verify v2/v3 signing schemes. |
| physical Android device layout and runtime | NOT VERIFIED ON DEVICE | Safe drawing bounds, responsive onboarding and navigation changes are in source. No physical device test was run. |
| GitHub publication | NOT PERFORMED | No repo, push, PR, tag or release. Publication remains blocked until the user expressly authorizes the 1.0.0 launch. |

## Important technical boundaries

- The Termux archive SHA-256 is compared to the SHA-256 field in the `Packages` index fetched over HTTPS. The repository index's OpenPGP/APT signature is not independently verified. Treat this bootstrap as experimental until repository signature verification is implemented.
- Package maintainer scripts are not executed. Packages relying on `postinst` or other scripts may need manual setup or may not function fully.
- The Debian extractor handles `data.tar.xz`; PAX metadata is skipped and unsupported special TAR entries fail closed. Archives depending on PAX path overrides or special filesystem nodes can fail.
- PRoot runs unprivileged. Its guest `-0` option emulates identity inside the guest and does not grant root privileges on Android.
- The current guest root is a minimal rootfs for running the Termux-compatible userland under PRoot. It is **not** a ready-made Debian/Ubuntu distribution.
- Preview resource staging and Pocket Linux workspace staging consume private storage. Preview cache contents are snapshots, and the shell's workspace copy is removed when its session closes.
- SDK Platform 36 install extracts only `android.jar`. It does not provide `aapt2`, `zipalign`, SDK Build Tools, a complete `cmdline-tools` tree, emulator or platform tools.
- Local GGUF candidates are documentation research only. Model files are not bundled or downloaded, and no native inference runtime is wired into the app.

## Validation actually performed in this environment

- **TESTED:** Kotlin/JVM compilation of `LinuxEnvironment.kt`, `DebArchiveInstaller.kt`, `TermuxPackageInstaller.kt`, `PocketLinuxRuntime.kt`, `AndroidSdk.kt`, `AndroidBuildToolchain.kt` and `AndroidOnDeviceBuildEngine.kt`. The smoke build used local API stubs for Android `Build.SUPPORTED_ABIS` and XZ stream class, plus the installed coroutines JAR. It verifies Kotlin syntax/type-checking only; the XZ stub does not decode compressed streams.
- **TESTED:** manual Kotlin assertions for CRLF package-index parsing, transitive dependency ordering, alternative dependencies, virtual `Provides`, dependency cycles and Termux symlink path rewriting.
- **TESTED:** PRoot launch-spec construction, guest root/home directories and private bind-path assertions.
- **TESTED:** `TerminalManager.kt` compilation against local terminal/JNI stubs; this is not proof of a working Android PTY.
- **TESTED:** synthetic Debian ar/TAR extraction, file mode and safe absolute Termux symlink; per-package staging merge; Android Platform ZIP `android.jar` extraction and placement. These focused tests use local fixtures and a pass-through XZ test stub. This validates ar/TAR handling but **not** real XZ decompression.
- **NOT RUN:** Android Gradle unit tests, Compose compilation, Android lint, `assembleDebug`, APK SHA-256, APK install/run or APK Inspector runtime.
- **NOT VERIFIED ON DEVICE:** actual Termux package downloads/index compatibility, actual XZ archive extraction with XZ for Java, package execution, PRoot startup, PTY, local Preview assets in WebView, Android SDK install, Build Engine, Shizuku, APK Inspector or physical Android device screen/insets.
- **Static count:** 151 methods annotated with `@Test` exist under `app/src/test`; this is not a count of passing tests.

## Version metadata

- `versionName`: `0.5.0`
- `versionCode`: `5`
