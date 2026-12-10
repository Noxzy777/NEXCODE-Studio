# NEXCODE Studio 0.9.3.1 — Independent correction status

Date: 2026-12-09  
Base: user-provided `NEXCODE-Studio-0.9.3-source.zip`  
Version: `0.9.3.1` / `versionCode=13`

## Executive status

**Correction snapshot prepared; not release-approved.** The 0.9.3.1 source incorporates targeted fixes from the independent audit and additional static review. The source package has not completed the full Android Gradle build, APK assembly, or physical physical Android device validation in this environment. Do not treat this snapshot as 1.0.0 or as a fully verified release.

## Confirmed source corrections

### Shell and terminal preflight

- `tee` is treated as a file writer, not a shell redirection operator.
- Added explicit write-target checks for common file-mutating commands: `tee`, `touch`, `mkdir`, `rmdir`, `rm`, `unlink`, `truncate`, `mv`, `cp`, `install`, `ln`, `dd`, metadata writers, in-place `sed`/`awk`, archive tools, editors, downloaders, compiler output options and tar extraction destinations.
- `find` actions that execute or modify files are rejected. Directory/output options for Git, build tools, package managers, downloaders, compilers, archive tools and output-producing commands are checked, including `git -C`, `make -C`, `cmake -B`, `npm --prefix`, `curl -o`, `wget -O`, `unzip -d`, `javac -d` and compiler `-o` paths.
- Symlink creation is accepted only when target and link canonicalize inside the same approved scratch root. System read roots such as `/tmp` and `/etc` cannot be used as symlink targets.
- Canonicalization errors fail closed; unsafe raw-string fallbacks were removed from path checks.
- Relative arguments are canonicalized even without literal `..`, catching existing symlinks that resolve outside the allowed root.
- An explicit workspace root and contained working directory are mandatory; broad roots such as `/`, `/data`, `/storage`, `/system`, `/proc`, `/dev` and common system directories are rejected as workspace boundaries. Unknown environment variables, tilde expansion, process substitution, here-documents, brace list/range expansion, wildcard write targets, unsupported clobber redirection, shell control/wrapper commands, state-mutating shell built-ins, and inline interpreter code are rejected.
- Only a standalone explicit `cd` is supported. Chained `cd`, `pushd`/`popd`, environment mutation, shell sourcing and wrappers are rejected so the app can track the terminal working directory between commands.
- The ViewModel now tracks each terminal session's host-side working directory. Pocket Linux guest paths are translated to their corresponding app-private rootfs/workspace paths before preflight checks. The mapping now includes `/usr`, `/bin`, `/sbin`, `/lib`, `/run` and `/mnt` as well as the prior paths.
- Shizuku execution requires an absolute executable, non-empty arguments, explicit workspace root and working directory validated against that root; arbitrary environment overrides are rejected before sending the command to the service.

### Workspace staging

- Destructive staging destinations are constrained to descendants of the app-private files/cache roots.
- Symlinked descendants and attempts to use the private root itself as a staging destination are rejected before cleanup.
- Android's possible `/data/data` versus `/data/user/0` root alias is accounted for without allowing symlinks below the private root.
- Duplicate names returned by a SAF document provider in one directory now abort staging rather than overwrite an earlier file.
- Path containment uses normalized `Path.startsWith` semantics.

### AI networking and secret handling

- Provider streaming runs on `Dispatchers.IO` instead of blocking the caller context.
- HTTP redirects are disabled for provider requests; non-HTTP(S) URL schemes are rejected.
- Connections are disconnected in `finally`, stream consumption checks coroutine cancellation, and Ollama non-2xx responses use the error stream rather than assuming a success stream.
- Provider errors and generated responses are passed through `SecretRedactor` before being surfaced.
- Open-file chat context and user prompts are redacted before being sent to an AI provider.
- Provider base URLs reject embedded user-info credentials, query strings, fragments, invalid ports and cleartext HTTP to non-local hosts.

### Credential storage and metadata

- AES-GCM ciphertext now uses the provider `keyRef` as associated authenticated data (AAD).
- Existing 0.9.3 ciphertext without AAD is decrypted through a compatibility path and migrated to AAD-protected storage, avoiding silent loss of existing API keys.
- Key references are validated and persistence uses synchronous commit checks for key writes.
- `versionName=0.9.3.1`, `versionCode=13`; visible version labels and Pocket Linux/package User-Agent metadata use the current version.
- `gradlew` has executable permission in the distribution.

### Process lifecycle

- Closing a Pocket Linux session no longer immediately deletes its working directory while the process may still be alive.
- Cleanup waits up to five seconds for process exit; if it does not exit, the staging directory is retained rather than racing a live process.
- Session workspace names include a UUID suffix to avoid same-millisecond collisions.

## Test inventory and validation performed

- Source contains **240 `@Test` declarations** across the test source tree.
- **61 focused JVM tests** across `FuzzyEditTest`, `PortedSecretRedactorTest` and `ShellPolicyTest` were re-run after the brace-range guard; all 61 passed.
- **8 `ProviderConfigTest` tests** were executed with the same lightweight runner; all 8 passed.
- `HttpAiProvider.kt` was compiled against local contract/JSON stubs and the installed coroutines library to check Kotlin syntax and suspend/cancellation integration. This is not a full Android module compile.
- `KeystoreProviderKeyVault.kt` was syntax-compiled against minimal Android API stubs; cryptographic behavior and migration were not exercised against a real Android Keystore.
- Additional source scan: zero `TODO`/`FIXME`/`NotImplementedError` markers, zero Kotlin `!!` force unwraps, zero `GlobalScope` references and zero symbolic links in the project tree. One credential-shaped string is a synthetic test fixture in the secret-redactor test, not a real key.
- ZIP integrity and SHA-256 were verified before modification; the new distribution checksum is recorded separately in `NEXCODE-Studio-0.9.3.1-SHA256SUMS.txt`.

## Not verified in this environment

- The full Gradle unit-test suite was not run.
- `:app:compileDebugKotlin`, Compose compilation, lint, Android resource processing and `:app:assembleDebug` were not run for 0.9.3.1.
- After restoring the missing local OpenJDK security/crypto policy files for this check, the Gradle wrapper started but could not download Gradle 9.6.0: `UnknownHostException: services.gradle.org`. No Gradle task completed in this session.
- No APK was generated.
- No install/runtime validation was performed on the physical Android device.
- The ARM64 CMake/NDK environment issue remains unresolved.
- The new Android-dependent changes in `WorkspaceRepository`, `NexcodeViewModel`, `TerminalManager`, `NexcodeShizukuManager` and `KeystoreProviderKeyVault` still require full Gradle compilation and device testing.

## Security limitations — explicit

`ShellPolicy` is a **best-effort static preflight guard**, not a complete shell parser and not a sandbox. It cannot prove safety for arbitrary scripts, every shell grammar feature, command-specific behavior, malicious binaries, races between validation and execution, or privileged code. PRoot is also not a kernel security sandbox. Android's app UID sandbox and platform controls are the actual boundary for ordinary app processes; Shizuku must be treated as privileged. No claim of complete terminal containment is made.

## Next required verification

1. Run `./gradlew --version` and the complete project Gradle checks in an ARM64-compatible Android build environment.
2. Resolve CMake/NDK for `arm64-v8a` and generate a debug APK.
3. Install and exercise the app on the physical Android device: normal terminal, Pocket Linux, workspace staging, SAF, Shizuku permission boundaries, AI provider streaming/cancellation, keyboard/insets, editor and APK Inspector.
4. Re-run the independent security regression suite against the final built source and review any new warnings before calling this release-ready.
