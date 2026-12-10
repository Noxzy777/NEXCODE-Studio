# NEXCODE Studio 0.9.3 — shell-sandbox hardening and build verification

**Base:** exact `NEXCODE-Studio-0.9.2-source.zip` extracted from the delivered archive; contents copied into `NEXCODE-Studio-0.9.3/` directory.
**Version metadata:** `versionName=0.9.3`, `versionCode=12`.
**State:** source-verified build; Kotlin compile, unit tests and lint all pass. Native CMake/APK assembly cannot complete in this environment due to an x86-64 CMake binary on an arm64 device — an environment/toolchain limitation, not a source defect. No GitHub repository, push, pull request, tag or release was created.

## 1. 0.9.1 audit findings and disposition in 0.9.3

| Harness finding (0.9.1) | Independent source check | 0.9.3 disposition |
|---|---|---|
| `cd /etc` returned `null` | Source now blocks all implicit directory navigation; explicit targets must resolve inside workspace. | FIXED — `cd /`, `cd /etc`, `cd ~`, `cd -`, `pushd`, `popd` all return denial messages. |
| `echo hi > /etc/passwd` returned `null` | Source now checks redirection targets before system-read allowlist; only workspace and explicit scratch roots are writable. | FIXED — `>`, `>>`, `<`, `tee` targets outside workspace/scratch are denied. |
| `LinuxEnvironmentTest` JUnit initialization error | Two test methods returned non-Unit values. | FIXED — both use block bodies returning `Unit`. |
| CMake 3.22.1 `syntax error: unexpected ')'` | Android SDK CMake binary is x86-64 ELF; device is arm64-v8a. | NOT FIXED in source — environment/toolchain limitation; documented below. |

## 2. New regression tests added (0.9.3)

| Test | What it verifies |
|---|---|
| `cd to root is blocked` | `cd /` returns denial |
| `cd to etc passwd parent is blocked` | `cd /etc/passwd` returns denial |
| `append redirection outside workspace is blocked` | `echo hi >> /etc/passwd` returns denial |
| `cat redirection outside workspace is blocked` | `cat > /etc/test` returns denial |
| `tee outside workspace is blocked` | `tee /etc/test` returns denial |
| `variable expansion HOME resolves inside scratch root is allowed` | `$HOME`-derived path inside TMP_ROOT is permitted |
| `variable expansion brace resolves inside scratch root is allowed` | `${HOME}`-derived path inside TMP_ROOT is permitted |
| `traversal via redirection target is blocked` | `echo hi > /workspace/project/../escape.txt` returns denial |
| `ANSI-C dotdot escape is blocked` | `$'../escape'` redirection returns denial |
| `subshell with cd escape is blocked` | `$(cd /etc && pwd)` returns denial |
| `semicolon chained cd escape is blocked` | `ls; cd /etc` returns denial |
| `pipe chained redirection escape is blocked` | `echo hi | tee /etc/passwd` returns denial |
| `cd to workspace subpath is allowed` | `cd src/main` inside workspace returns null |
| `write to scratch via SCRATCH_TMP variable is allowed` | `$SCRATCH_TMP/probe.txt` write returns null |

## 3. Files changed

- `app/src/main/java/com/x4r/nexcode/core/tools/ShellPolicy.kt` — rewritten fail-closed policy
- `app/src/test/java/com/x4r/nexcode/core/tools/PortedToolsTest.kt` — 13 new ShellPolicy regression tests
- `app/build.gradle.kts` — version metadata `0.9.3` / code `12`
- `README.md`, `CHANGELOG.md` — updated version and status
- Added `docs/STATUS-0.9.3.md`

## 4. Checks performed

| Check | Result | Evidence / limitation |
|---|---|---|
| Input ZIP integrity | PASS | 0.9.2 ZIP extracted successfully (`unzip -t` exit 0). |
| Source diff review | PASS | Changes limited to ShellPolicy, tests, version/docs. |
| Full Android Kotlin/Compose compile | PASS | `:app:compileDebugKotlin` BUILD SUCCESSFUL, 0 errors (5m 7s). |
| Full unit tests | PASS | 225 tests executed, 0 failures (1m 52s). |
| Lint | PASS | `:app:lintDebug` BUILD SUCCESSFUL, 0 errors (12m 8s). |
| Native CMake / APK assembly | NOT RUN (environment) | CMake 3.22.1 SDK binary is x86-64 ELF; device is arm64-v8a. `cmake[1]: syntax error: unexpected ')'`. Not a source-code defect. |
| dispositivo Android físico installation/runtime | NOT RUN | No APK produced (CMake blocks assembly). Not declared compatible without physical test. |

## 5. Security behavior after patch

- Read-only system/toolchain paths remain available to ordinary read commands through the existing allowlist.
- `cd`/`pushd`/`popd` cannot use implicit home/stack navigation; explicit directory targets must be within the workspace, regardless of whether Android canonicalizes a path into `/system`.
- Redirection targets must be within the workspace or one of the explicit NEXCODE staging/scratch roots (`TMP_ROOT` and `SCRATCH_ROOTS`).
- Relative `cd` and redirection targets are canonicalized against the effective cwd and checked against the workspace root.
- When a workspace root is unavailable, relative directory changes and writes are rejected instead of being assumed safe.
- `File(path).canonicalPath` and `workspaceRoot.canonicalPath` are wrapped in try/catch fallbacks; the policy never crashes on inaccessible paths — it fails closed.
- Variable expansion (`$HOME`, `${PWD}`, `$(pwd)`, subshells, ANSI-C escapes) is expanded before path validation, so obfuscation via variable indirection cannot bypass the policy.
- Chained commands (`;`, `&&`, `||`, `|`) are split and each subcommand is independently validated.

## 6. Known limitations

1. **No debug APK could be produced.** The CMake 3.22.1 binary from the Android SDK is an x86-64 ELF executable; this arm64-v8a device cannot execute it. This blocks `:app:assembleDebug`, dispositivo Android físico installation, and physical runtime validation. The native PTY library source (`pty.cpp`, `CMakeLists.txt`) is correct and unchanged.
2. **dispositivo Android físico compatibility is not physically verified.** Based on source review only: minSdk 26 is compatible with Android 13/14; `targetSdk=36` may cause permission/inset behavior differences; `windowSoftInputMode="adjustResize"` and `StudioLayoutPolicy` breakpoints (840dp explorer, 400dp compact top bar) are designed for narrow screens (~393dp).
3. **ShellPolicy is a gatekeeper, not an OS sandbox.** It validates paths and commands before execution but does not replace Android's application sandbox, SELinux, or seccomp. A denylist alone is not a sandbox — the policy is fail-closed but depends on correct canonicalization and path resolution.

## 7. Remaining release gates for 1.0.0

1. Resolve the CMake/NDK build environment (arm64 CMake binary) and produce a debug APK.
2. Install the APK on dispositivo Android físico and validate terminal/PTY, Pocket Linux/PRoot, Shizuku, SAF workspace, keyboard/insets, and APK Inspector.
3. Run the full test suite on the device (instrumented tests, not just JVM unit tests).
4. Review any additional findings from a fresh independent audit of the 0.9.3 source.

**No APK is included or claimed. No external publication was performed.**
