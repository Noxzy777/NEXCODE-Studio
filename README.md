# NEXCODE Studio — 1.0.0 (AI Control Center + MCP + Design Evolution)

![NEXCODE Studio — promo](docs/assets/nexcode-promo.jpg)

*Imagem promocional gerada por IA para GitHub/Play Store futura — não é uma screenshot real do app.*

An Android-first code workspace and IDE foundation built with Kotlin and Jetpack Compose. This repository is being prepared for a possible open-source release; the project license has not yet been selected, and this is not a finished general-purpose IDE.

Official launcher icon (Gabriel, 2026-12-07): emerald ribbon "N" with gradient/glow on off-black — the gradient is brand identity of the supplied asset and lives in the launcher icon only; the UI stays flat (`#0F1115`, accent `#8FAF8A`). Original preserved in `docs/assets/nexcode-icon-official.jpg`. The Pocket Linux illustration (Tux) lives in `docs/assets/pocket-linux-tux.jpg` — docs-only, for the future Linux onboarding screen.

## Implemented in the 0.3.0 foundation

### Workspace and storage

- Open a project folder through Android's Storage Access Framework (SAF).
- Persist the user's folder permission across app restarts.
- Restore the last project on launch, and explicitly close/release its persisted permission in Settings.
- Browse folders and files in a tree, with lazy expansion and refresh.
- Create text files and folders, rename and delete supported items.
- Read and write UTF-8 text files directly through the selected document provider.
- Preserve the actual result-grant flags from the Android folder picker and respect provider-reported write, create, rename and delete capabilities.
- Disable create actions when the selected directory does not advertise child creation support or the workspace grant is read-only.
- Reject path separators and traversal-like names; reject known binary formats and malformed UTF-8 rather than silently corrupting them.
- Keep edits in memory until Save; warn before switching files or exiting with unsaved changes.
- Check a SHA-256 content snapshot before writing to detect external edits even when file size and modification time do not change.

### Editor and interface

- A real multiline editor bound to the active SAF document, with line-number gutter and read-only mode.
- Explicit save state and modified/saved indicators.
- A project explorer and workspace navigation shell.
- Project-wide search by filename and UTF-8 text content, with case-sensitive mode and explicit scan limits.
- Fase A editor: multi-document tabs (edits are kept per tab), undo/redo, syntax highlighting (Kotlin, Java, Gradle, XML, JSON, Markdown, shell), autocomplete from keywords and file identifiers, find & replace, go-to-line and bracket/line diagnostics. The line-number gutter shares the editor scroll state; large files render a bounded visible window.
- An AI panel and prompt composer that clearly report that no AI provider is connected. No fake model response or external request is made. The chat history now lives in the ViewModel and survives rotation.
- NEXCODE V2 design direction: off-black surfaces, restrained terminal-green accent, subtle dividers, flat IDE panels and left-aligned hierarchy.

## 1.0.0 implementation status — AI Control Center + MCP + Design Evolution (etapa final)

This snapshot builds on the 0.9.9 security hardening (audit reports in
`docs/audit-0.9.9/`, fixes listed in `CHANGELOG.md`) and adds the AI Control
Center (5 tabs: providers, model/context, availability, effort marker, honest
skills/plugins inventory), the MCP client (Streamable HTTP 2025-11-25) and
loopback server (127.0.0.1:8765, READ tools + `propose_diff`), and the design
evolution (semantic green tokens, no purple, 3-pane layout ≥840dp, Tux
watermark 6%, NEXCODEX panel with BUILD APP + MODELOS). Full detail in
`CHANGELOG.md` (section 1.0.0), `docs/validation-1.0.0.md` and
`NEXCODE-1.0.0-RELEASE-NOTES.md` (workspace root).
It is **not a release-ready build**: DEBUG APK only, no release APK, no
production keystore, no GitHub. The command preflight
helper is explicitly documented as best-effort validation, not a shell parser
or security sandbox; the Build Engine is explicitly not a sandbox (compiling
a project executes its code).

- **Version metadata:** `versionName=1.0.0`, `versionCode=15`.
- **Verification (2026-12-09):** `testDebugUnitTest` 581/581 passed, `lintDebug`
  0 errors / 67 warnings / 2 hints, `assembleDebug` OK (see
  `docs/validation-1.0.0.md`). Device validation on the Redmi 13 is still pending.

## 0.9.9 implementation status — security hardening (deep audit + fixes)

This snapshot applies a deep security audit and hardening pass over the whole
project (audit reports in `docs/audit-0.9.9/`, fixes listed in `CHANGELOG.md`).
It is **not a release-ready build and not a 1.0.0**. The command preflight
helper is explicitly documented as best-effort validation, not a shell parser
or security sandbox; the Build Engine is explicitly not a sandbox (compiling
a project executes its code).

- **Version metadata:** `versionName=0.9.9`, `versionCode=14`.

## 0.9.3.1 implementation status — independent audit corrections

This maintenance snapshot applies targeted corrections after an independent review of 0.9.3. It is **not a release-ready build**. The command preflight helper is explicitly documented as best-effort validation, not a shell parser or security sandbox.

- **ShellPolicy:** `tee` is no longer misclassified as a redirection operator; known file writers (`tee`, `touch`, `mkdir`, `rm`, `mv`, `cp`, `install`, `ln`, `dd`, metadata writers, in-place `sed`/`awk`, archive tools, editors, downloaders, compiler output options and tar extraction destinations) receive write-target checks. Symlink creation is restricted to paths canonicalized inside one approved scratch root. Canonicalization failures are rejected rather than falling back to unchecked strings. Unknown environment variables, tilde expansion, process substitution, here-documents, brace list/range expansion, wildcard write targets, unsupported clobber redirection, stateful shell wrappers, inline interpreter code and `find` execution/deletion actions are rejected. Directory/output options for Git, build tools, package managers, downloaders, compilers and archive tools are checked. Broad system roots cannot be selected as the workspace boundary. Relative paths are canonicalized even without literal `..`; external symlinks and out-of-root working directories are blocked. Only standalone explicit `cd` is supported; terminal CWD is tracked between commands.
- **Workspace staging:** destructive staging destinations must be descendants of app-private files/cache directories; symlinked path components and app-root destinations are rejected before cleanup. Duplicate names from a document provider now abort staging rather than overwrite a staged file. Path containment uses normalized `Path.startsWith` semantics while tolerating Android data-root aliases.
- **AI networking and privacy:** blocking HTTP streaming is moved to `Dispatchers.IO`; redirects are disabled; connections are disconnected in `finally`; cancellation is checked while consuming streams; Ollama errors are checked before reading the success stream; provider error bodies and generated responses are passed through secret redaction. Open-file chat context and user prompts are redacted before provider transmission. Provider URLs reject embedded credentials/query strings and non-local cleartext HTTP.
- **Credential storage and Shizuku:** AES-GCM ciphertext now binds to the provider key reference with AAD and transparently migrates existing 0.9.3 ciphertext. Shizuku execution requires an absolute executable, non-empty arguments, an explicit workspace root and a working directory inside an allowed root; environment overrides are restricted to locale/terminal variables. Pocket Linux terminal tracks its actual host-side working directory; session workspaces are not deleted until the process exits (timed-out workspaces are retained).
- **Version metadata:** `versionName=0.9.3.1`, `versionCode=13`; Settings and app labels no longer show the stale 0.8.0 version. Pocket Linux environment metadata and package User-Agent use the generated app version. `gradlew` is executable in the distribution.
- **Tests added:** fourteen ShellPolicy regression methods and one provider-URL validation test were added. Source contains **240 `@Test` declarations** at this snapshot.
- **Validation actually performed here:** 61 focused JVM tests across ShellPolicy/FuzzyEdit/SecretRedactor passed after the final brace-range guard; 8 provider configuration tests passed; `HttpAiProvider.kt` and `KeystoreProviderKeyVault.kt` passed isolated Kotlin syntax checks against local stubs. After restoring the missing local OpenJDK security/crypto policy files for this check, the Gradle wrapper started but could not download Gradle 9.6.0: `UnknownHostException: services.gradle.org`. No Gradle task completed. Full Gradle suite, Android compile, lint, APK assembly, CMake/NDK and device validation remain **unverified**.
- **Known residual security limit:** a static text checker cannot prove safety for arbitrary shell programs, scripts, command substitutions, shell built-ins, races, or privileged Shizuku commands. Android's app UID sandbox and OS controls are the actual security boundary. Do not treat `ShellPolicy` as a sandbox or claim complete containment.

## 0.9.2 implementation status — shell-sandbox audit candidate

## 0.9.0 implementation status

This cumulative source snapshot focuses on archive-input hardening and reproducible CI prerequisites. It is **not a release candidate** and does not include a verified APK.

- **APK archive inspection — HARDENED IN SOURCE:** ZIP entries are enumerated once without materializing an unbounded list. The reader rejects archives with more than 100,000 entries, individual entry names longer than 1,024 characters, aggregate entry-name metadata above 8 Mi characters, duplicate entry names, and missing/empty/oversized `AndroidManifest.xml` entries. Multidex entries are returned in numeric order.
- **Android CI — IMPROVED IN SOURCE:** workflow provisioning now installs the exact NDK `27.2.12479018` and CMake `3.22.1` versions declared by the app, alongside SDK Platform 36 and Build Tools 36.0.0. The workflow has not yet been run remotely.
- **Preserved:** the 0.8.0 responsive UI, 0.7.0 approval-gated multi-file agent, 0.6.0 Pocket Linux/Build Engine source and previous IDE features remain cumulative.
- **Validation:** 128 focused Kotlin/JVM cases passed across 20 pure-Kotlin test classes through a local compatibility runner, including the 7 APK archive tests. This does not replace the actual Gradle/JUnit task. The Gradle wrapper could not download Gradle 9.6.0 because `services.gradle.org` did not resolve. Compose compilation, Android lint, APK assembly, remote CI and Redmi 13 runtime validation are **NOT RUN**. See `docs/STATUS-0.9.0.md`.

## 0.8.0 implementation status

This cumulative source snapshot preserves the 0.7.0 agent and 0.6.0 Linux/build foundation, and hardens the native IDE shell for narrow and height-constrained Android windows.

- **Responsive navigation — IMPLEMENTED IN SOURCE:** the persistent Explorer breakpoint is centralized at 840dp; wide layouts no longer show a drawer button that cannot open a drawer. Narrow layouts retain the Explorer drawer and its Back behavior.
- **Compact top bar — IMPLEMENTED IN SOURCE:** below 400dp the command palette moves into the overflow menu; search/navigation actions remain available, and the Build control keeps a 48dp minimum touch height.
- **Workspace and bottom tools — IMPROVED:** editor mode tabs, bottom-panel tabs, terminal-session selectors and Assistant quick actions can scroll horizontally instead of clipping. The expanded bottom panel derives its content height from current workspace constraints and caps the full panel at 40% of the available height; in extremely short windows it shows a compact hint instead of clipping terminal controls.
- **Editor/navigation integration — IMPROVED:** selecting a diagnostic in Problems switches to Código, collapses the bottom panel and moves the editor selection to the reported line. Line offsets support LF, CRLF, blank lines and invalid line numbers.
- **Touch and accessibility — IMPROVED:** the tab close control uses a 48dp target; top-bar, build and bottom-panel icon-only controls expose content descriptions.
- **Preserved:** Jetpack Compose, SAF workspace model, editor and syntax tooling, AI providers, 0.7.0 multi-file agent approval/checkpoint/privacy safeguards, Pocket Linux, Build Engine source, Live Preview, Shizuku and APK Inspector. No editor/WebView rewrite was introduced.
- **Validation:** the existing 0.7.0 focused JVM suite was re-run (58/58) and 8 new 0.8.0 tests for responsive policy and line navigation passed. The Gradle test task could not start because the wrapper could not resolve `services.gradle.org`; full Compose compilation, lint, APK generation and Redmi 13 runtime validation are not claimed. See `docs/STATUS-0.8.0.md`.

## 0.7.0 implementation status

This is a **cumulative source snapshot**, not a release candidate. It preserves the 0.6.0 Linux/SDK/build-toolchain foundation and adds a workspace-aware AI Developer flow.

- **Workspace-aware agent — IMPLEMENTED IN SOURCE:** bounded SAF scan (up to 1,200 entries, depth 24, 100 eligible text files, 48 KiB per file, 512 KiB total file content and 44,000 context characters) with full relative paths, unsaved-tab awareness and an automatically generated RepoMap.
- **Multi-file proposals — IMPLEMENTED IN SOURCE:** one bounded unified diff can propose edits across up to 20 existing workspace files. Absolute, traversal, control-character, backslash, duplicate/unsafe and rename paths are rejected. The entire patch is validated in memory before a proposal is shown.
- **Review before writing — IMPLEMENTED IN SOURCE:** each file is displayed separately and every hunk can be selected, applied or discarded. The agent never applies model output automatically, and arbitrary AI-generated shell commands are not executed.
- **Checkpoints and conflict protection — IMPLEMENTED IN SOURCE:** one file-backed checkpoint captures all proposed originals before the first write; the store validates safe paths and SHA-256 on restore. Writes verify the selected workspace tree and the current file hash. Rewind preflights targets and reports partial provider failures rather than claiming an atomic multi-file transaction.
- **Credential privacy — IMPROVED:** common credential stores (`.env`, `.ssh`, `.aws/credentials`, `.docker/config.json`, `.kube/config`, key stores and similar) are excluded. Recognized credential values in included files and the RepoMap are redacted; redacted files are read-only to the agent. Files with unsaved editor changes must be saved and re-scanned before a proposed diff can be applied.
- **Verification — LIMITED:** after approved writes, built-in static editor diagnostics are run on changed files. This is not a Gradle compile, test run or runtime execution.
- **Not included in 0.7.0:** automatic shell-command execution, creating/deleting/renaming files through agent diffs, embedded GGUF/llama.cpp/Vulkan inference, and autonomous background edits.
- **Device/build validation:** focused Kotlin/JVM tests passed 58/58 in a local test harness. Android Gradle tasks, Compose build, lint, APK generation and Redmi 13 runtime validation were not completed here; see `docs/STATUS-0.7.0.md`.

## 0.6.0 implementation status

This is a **cumulative source snapshot**, not a release candidate. The 0.3.0–0.5.0 editor, workspace, AI-provider, terminal, Shizuku, Live Preview and APK Inspector foundations are preserved. Version metadata is `0.6.0` / `versionCode 6`.

- **Pocket Linux — IMPLEMENTED IN SOURCE / NOT VERIFIED ON DEVICE:** the app-private Termux-compatible prefix can install the upstream `proot-distro` tool and request OCI images for Debian 13 Trixie (`debian:trixie`) or Ubuntu 26.04 LTS (`ubuntu:26.04`). The upstream installer resolves architecture-specific manifests and verifies OCI digests for layers. NEXCODE validates the resulting PRoot-Distro manifest, `/etc/os-release` identity and an executable guest shell before marking a distribution ready.
- **Linux terminal — IMPLEMENTED IN SOURCE / NOT VERIFIED ON DEVICE:** the terminal calls `proot-distro login` for the selected real distribution, uses isolated host bindings and mounts the staged project copy at `/workspace`. PRoot does not grant Android root. The workspace is still a private snapshot and does not automatically sync changes to the original SAF folder.
- **Termux host bootstrap — IMPROVED:** installs Python, Python pip, CA certificates, PRoot/PRoot-Distro, JDK 21 and native Android build utilities (`aapt`/`zipalign`, `aapt2`, `aidl`, D8 and apksigner). Existing package extraction, staging, cancellation and SHA-256 checks remain. The Termux `Packages` index is fetched over HTTPS; the APT Release/InRelease signature chain is not independently verified, and package maintainer scripts are not executed.
- **Android SDK Platform 36 — IMPROVED / IMPLEMENTED IN SOURCE:** the installer now retains the complete Google platform package tree instead of extracting only `android.jar`, verifies archive size and repository SHA-1, rejects unsafe ZIP paths, and installs through a staging swap. This is the SDK *platform* package, not the entire Android SDK or command-line tools.
- **Build Engine — IMPROVED / PREREQUISITES-GATED:** preflight checks JDK 21, D8/R8, apksigner, aapt2, aidl, zipalign and the complete API 36 platform. A custom SDK Build-Tools overlay links/copies native Termux tools and Java tool JARs; Gradle is passed the native `aapt2` override. This overlay is NEXCODE-generated and is **not** the official Google Build-Tools archive. Actual Gradle builds on Android are still unverified.
- **Preserved features:** SAF workspace/editor/tabs/history, provider integration and approval-gated diffs/checkpoints, RepoMap, Shizuku bridge, HTML Live Preview, APK Inspector and the V2 After design direction remain in the source tree.
- **Not included in 0.6.0:** autonomous multi-file AI agent, native GGUF/llama.cpp/Vulkan runtime, GPU inference, editor redesign or marketplace work.
- **Device/build validation:** no APK, Android Gradle test run, lint result or Redmi 13 runtime validation is claimed from this environment. See `docs/STATUS-0.6.0.md` for the exact checks and limitations.

The 0.5.0 historical implementation and validation record remains in `docs/STATUS-0.5.0.md`.

## Technical baseline

The project currently pins the following build configuration for the 0.9.0 source snapshot (2026-12-08):

- Android Gradle Plugin: 9.5.0
- Gradle distribution: 9.6.0
- Kotlin built-in support for AGP 9, Compose compiler plugin 2.2.10
- Compose BOM: 2025.09.01
- Activity Compose: 1.10.1
- Lifecycle: 2.9.3
- compileSdk: 36
- targetSdk: 36
- Android NDK: 27.2.12479018 (native PTY build)
- CMake: 3.22.1
- minSdk: 26 (Android 8.0)
- Java/Kotlin bytecode target: 17

Use JDK 17 for the most conservative Android Gradle setup. The source code uses Android platform APIs from API 26 onward.

## Build

The repository includes the Gradle Wrapper scripts and JAR. On a machine with network access for the Gradle distribution and Android SDK packages, run from the repository root:

```bash
./gradlew --version
./gradlew testDebugUnitTest
./gradlew lintDebug
./gradlew assembleDebug
```

Install Android SDK Platform 36, Build Tools 36.0.0, NDK 27.2.12479018 and CMake 3.22.1 through Android Studio SDK Manager (or `sdkmanager`) before building. `local.properties` should be generated locally by Android Studio and is intentionally ignored by Git.

> **Historical SDK note (2026-12-07):** the 0.2.0 audit recorded that
> `platforms;android-37` was unavailable from the SDK repository queried at
> that time. Current Android documentation identifies API 37 as Android 17,
> and AGP 9.5 supports API 37. This 0.9.0 source still pins `compileSdk 36`
> as its existing dependency baseline; an upgrade requires confirming the
> SDK package through `sdkmanager`, checking every dependency's AAR metadata,
> and running a full Gradle build. See `docs/BUILD_GUIDE.md`.

The repository contains a GitHub Actions workflow for a future CI run. No repository, push, pull request or release has been created or published as part of this 0.9.0 snapshot; GitHub publication remains prohibited until explicit authorization for 1.0.0.

## Storage model and limitations

The project uses SAF intentionally instead of requesting broad file-system access. Access is limited to the folder the user selects and descendants exposed by that document provider. Providers differ: some do not implement create, rename or delete; the UI only exposes operations reported as supported. A provider can still fail an operation after reporting support, and the app surfaces that error.

The basic editor opens UTF-8 text up to 2 MiB by default and refuses to load a file above that size. Saving is capped at 8 MiB. This is a deliberate safety/performance limit for the initial mobile editor, not a permanent product limit. Before saving, the repository re-reads and hashes the current provider document. This catches ordinary external edits, including same-size edits, but SAF has no general atomic compare-and-swap operation: another writer could still change the file between the hash check and the write. Providers that cannot reliably stream or truncate files may reject writes; the app surfaces that failure. Project search is intentionally bounded to 2,500 files, 1,500 directories, 12,000 entries, 24 MiB of source text and 200 results. Individual files above 256 KiB are skipped for content search; common dependency/build output directories such as `.git`, `build`, `.gradle` and `node_modules` are excluded to avoid spending the device's resources on generated trees.

SAF URIs and document IDs are provider-managed references, not ordinary Linux filesystem paths. The Build Engine and Pocket Linux stage explicitly bounded app-private copies before invoking POSIX tools; they do not treat `content://` URIs as filesystem paths. A Pocket Linux shell's `/workspace` is a separate copy and does not automatically sync changes back to the original SAF folder. Preview assets are also staged copies and require manual refresh.

## Tests and verification

- **Current 0.9.0 focused source run:** 128 Kotlin/JVM cases passed, 0 failed, across 20 pure-Kotlin test classes using a local JUnit-compatible adapter. The source tree declares 201 `@Test` methods across 26 test files; the other declarations were not executed in this compatibility run. See `docs/TESTING.md` for the distinction.
- **Historical 0.6.0 Linux suite:** `LinuxEnvironmentTest` had 24/24 focused cases pass in its own local runner with Android `Build` and XZ stubs. Its XZ stub was pass-through and did not verify real `.deb` XZ decompression; see `docs/STATUS-0.6.0.md`.
- The current Gradle wrapper attempt stopped before Gradle startup because DNS could not resolve `services.gradle.org` while trying to obtain Gradle 9.6.0.
- Android Gradle's full test suite, Compose compilation, lint, `assembleDebug`, APK SHA-256/install and Redmi 13 runtime validation remain **NOT RUN**. No 0.9.0 APK is included or claimed.
- CI is configured for a future repository run; no repository, push, pull request, tag or release was made.

## Open-source publication checklist

Before the first public release, choose and add a real open-source license (for example MIT or Apache-2.0), review third-party dependency licenses, generate the standard Gradle wrapper, run CI on GitHub, test on physical Android devices, and publish release notes. No license has been silently selected on the project's behalf.

## Project structure

```text
NEXCODE-Studio/
├── .github/
│   ├── workflows/android-ci.yml
│   └── ISSUE_TEMPLATE/bug_report.yml
├── app/
│   └── src/
│       ├── main/java/com/x4r/nexcode/
│       │   ├── core/          # AI/build contracts, models, runtime contracts, SAF storage
│       │   ├── feature/       # editor, explorer, project search, settings
│       │   └── ui/            # app shell, workspace picker, state, theme
│       └── test/              # JVM unit tests
├── docs/                      # architecture, security, release and Muse handoff notes
├── gradle/wrapper/
└── README.md
```

## Status discipline

`IMPLEMENTED IN SOURCE` means the described code path exists. It does not mean that every Android device/provider combination has been tested. Use `docs/STATUS-0.9.0.md` for the current stability milestone and `docs/STATUS-0.8.0.md` for the responsive IDE milestone, `docs/STATUS-0.7.0.md` for the agent milestone and `docs/STATUS-0.6.0.md` for the Linux/build-toolchain milestone to distinguish source completion from runtime verification.

