# NEXCODE Studio 0.9.2 — shell-sandbox audit candidate

**Base:** exact `NEXCODE-Studio-0.9.1-source.zip` extracted from the delivered archive; input SHA-256 `5908d52e6e74ee436cb09c25871e7908dae0168b66de2035398b2ff3dadf2560`.
**Version metadata:** `versionName=0.9.2`, `versionCode=11`.
**State:** source correction candidate; **not Android-build-verified and not release-ready**. No GitHub repository, push, pull request, tag or release was created.

## 1. Re-audit findings and disposition

| Harness finding | Independent source check | 0.9.2 disposition |
|---|---|---|
| `cd /etc` returned `null` | The exact source blocks it on this Linux host. The reported Android result is consistent with `/etc` canonicalizing to `/system/etc`, which the general system-read allowlist previously permitted. | Fixed: `cd`/`pushd`/`popd` targets bypass system-read exceptions; implicit home/stack navigation is rejected and explicit targets must resolve inside workspace. |
| `echo hi > /etc/passwd` returned `null` | The exact source blocks it on this Linux host. Android canonicalization can map `/etc/passwd` under `/system`, which was previously allowed before the redirection-specific denial. | Fixed: redirection is checked before system-read allowlist; only workspace and explicit NEXCODE staging/scratch roots are writable. |
| Relative redirection / `cd` paths | Prior implementation only checked relative paths containing traversal markers, leaving cwd containment assumptions implicit. | Fixed: relative `cd` and redirection targets are resolved against cwd and checked against workspace; fail closed if workspace root is absent. |
| `LinuxEnvironmentTest` JUnit initialization error | Two expression-bodied `runBlocking` methods returned the Boolean result of `deleteRecursively()`, not `Unit`. | Fixed: both test methods now use block bodies and return `Unit` to JUnit 4. |
| CMake 3.22.1 `syntax error: unexpected ')'` | Environment-specific native tool failure reported by Harness; cannot be diagnosed conclusively without its device/build environment and logs. | NOT FIXED in source; requires a compatible CMake/NDK environment or a separately verified build configuration. |

## 2. Files changed

- `app/src/main/java/com/x4r/nexcode/core/tools/ShellPolicy.kt`
- `app/src/test/java/com/x4r/nexcode/core/tools/PortedToolsTest.kt`
- `app/src/test/java/com/x4r/nexcode/core/env/LinuxEnvironmentTest.kt`
- `app/build.gradle.kts` — version metadata `0.9.2` / code `11`
- `README.md`, `CHANGELOG.md`, `docs/ROADMAP.md`, `docs/TESTING.md`
- Added `docs/STATUS-0.9.2.md`

## 3. Checks performed

| Check | Result | Evidence / limitation |
|---|---|---|
| Input ZIP integrity | PASS | 0.9.1 ZIP extracted successfully. |
| Source diff review | PASS | Changes limited to shell policy, related tests, test signatures, version/docs. |
| Standalone Kotlin compile | PASS | `ShellPolicy.kt` compiled with host `kotlinc-jvm` 1.9.0. |
| Targeted policy probe | PASS — 22/22 | Covered explicit and implicit directory changes (`cd`, `pushd`, `popd`), command chaining and newlines, embedded shell commands, `/etc` and `/system` targets, workspace paths, traversal, absolute and compact redirections, system-path writes, scratch writes, relative writes from inside/outside cwd, and system reads. |
| JUnit method signatures | SOURCE CHECK PASS | The two `runBlocking` tests now use block-bodied methods; Gradle/JUnit execution still required. |
| Full Android Kotlin/Compose compile | NOT RUN | No configured Android SDK/Gradle distribution in this container. |
| Full unit tests | NOT RUN | Requires Gradle/JUnit execution. |
| Lint | NOT RUN | Requires Android Gradle environment. |
| Native CMake / APK assembly | NOT RUN | Prior Harness reports CMake binary fails in its Shizuku/Termux environment; this session cannot reproduce that environment. |
| physical Android device installation/runtime | NOT RUN | No APK produced or installed. |

## 4. Security behavior after patch

- Read-only system/toolchain paths remain available to ordinary read commands through the existing allowlist.
- `cd`/`pushd`/`popd` cannot use implicit home/stack navigation; explicit directory targets must be within the workspace, regardless of whether Android canonicalizes a path into `/system`.
- Redirection targets must be within the workspace or one of the explicit NEXCODE staging/scratch roots (`TMP_ROOT` and `SCRATCH_ROOTS`).
- Relative `cd` and redirection targets are canonicalized against the effective cwd and checked against the workspace root.
- When a workspace root is unavailable, relative directory changes and writes are rejected instead of being assumed safe.

This is a targeted policy correction, not a proof that all shell syntax or all command behaviors are sandboxed. A fresh Harness audit is required, including broader tests for shell substitutions, symlinks, environment changes and cwd handling.

## 5. Remaining release gates

1. Run the complete `:app:testDebugUnitTest` suite and confirm the two Linux test methods initialize correctly.
2. Re-run the two original ShellPolicy tests on Android/Termux and verify `/etc` canonicalization no longer bypasses the policy.
3. Run lint and the full Kotlin/Compose compile.
4. Resolve the CMake 3.22.1 / NDK build environment and produce a debug APK.
5. Inspect APK metadata/native ABI contents and install on physical Android device.
6. Validate terminal, Pocket Linux, Shizuku, SAF, keyboard/insets, and APK Inspector physically.

**No APK is included or claimed. No external publication was performed.**
