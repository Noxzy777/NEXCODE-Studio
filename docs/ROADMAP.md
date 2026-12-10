# Roadmap — NEXCODE Studio

## 0.9.2 — shell sandbox boundary hardening (candidate)

- Fixed the Android canonical-path edge case that could treat `/etc` as an allowed `/system` read path when used as a `cd` destination or redirection target.
- Restricted directory changes to the active workspace and writes outside it to explicit NEXCODE staging/scratch roots.
- Fixed JUnit 4 return signatures in two Linux environment tests.
- Full Gradle/native build and device validation remain open; see `docs/STATUS-0.9.2.md`.

## 0.9.1 — independent-audit compile-blocker corrections (candidate)

- Corrected the SAF create-document API call in APK artifact persistence.
- Corrected nullable `AgentPlan` review-result handling.
- Added the `AndroidBuildToolchain` import in `NexcodeViewModel`.
- Re-inspected the two source files reported as `[redacted]`-corrupted; those exact corruptions were not present in the source ZIP used for this patch.
- **Gate still open:** full Gradle build/test/lint, APK assembly, and physical Redmi 13 verification are not complete. See `docs/STATUS-0.9.1.md`.


## 0.9.0 — stability and release hardening (source snapshot; not release-verified)

- Preserve the cumulative 0.3.0–0.8.0 workspace, editor, AI-agent, Pocket Linux, Build Engine and responsive Compose baseline.
- Bound APK archive inspection: maximum 100,000 ZIP entries, 1,024 characters per entry name, 8 Mi characters of aggregate entry-name metadata and 16 MiB for `AndroidManifest.xml`; reject duplicate ZIP entry names and sort multidex files numerically.
- Add focused tests for archive metadata limits, invalid/empty manifests and multidex ordering.
- Correct Android CI provisioning so it installs the exact pinned NDK `27.2.12479018` and CMake `3.22.1`, in addition to SDK Platform 36 and Build Tools 36.0.0.
- Record the complete native build toolchain and explicit 1.0.0 release gates.
- **Validation:** 128 focused Kotlin/JVM test cases passed across 20 pure-Kotlin test classes in a local compatibility runner. This is not the Android Gradle/JUnit task. Gradle could not start because `services.gradle.org` did not resolve; Compose compile, lint, APK assembly, remote CI and Redmi 13 verification remain NOT RUN. See `docs/STATUS-0.9.0.md`.

## 1.0.0 — release candidate gates (planned; not implemented)

- A clean, reproducible run of `testDebugUnitTest`, `lintDebug` and `assembleDebug` on the pinned JDK/Gradle/SDK/NDK/CMake toolchain.
- Resolve all error-level lint/build findings and document or explicitly accept remaining warnings.
- Install and exercise the generated APK on the Redmi 13, including workspace SAF permissions, editing/save/conflict behavior, keyboard/insets, compact layouts, terminal/PTy, Shizuku permission lifecycle, Pocket Linux and Build Engine prerequisites.
- Verify APK package/version metadata, ABI/native PTY libraries, artifact SHA-256 and exported artifact behavior.
- Complete privacy/security and third-party license review; choose a project license only with the maintainer's explicit decision.
- Prepare final release notes and publication artifacts. No GitHub repository, push, tag or release is created without explicit authorization.

Status legend: IMPLEMENTED (source exists) · TESTED (Gradle tests/lint green)
· VERIFIED ON DEVICE (ran on a real phone) · NOT IMPLEMENTED · BLOCKED.

## 0.8.0 — responsive IDE integration (source snapshot; not release-verified)

- Preserve the 0.7.0 agent, 0.6.0 Pocket Linux/Build Engine foundation and all existing native Compose/SAF features.
- Compact top bar under 400dp: command palette remains available in overflow; Build remains a 48dp target; the wide persistent-Explorer layout hides the inactive drawer trigger.
- Keep mode tabs, bottom tools, terminal sessions and Assistant quick actions reachable through horizontal scrolling.
- Compute the expanded bottom-panel content height from workspace constraints, cap the full panel at 40% of available height, and show a compact hint rather than clipped controls in very short windows.
- Selecting a Problems diagnostic now opens Código, collapses the bottom panel and moves the editor selection to the matching source line.
- Primary icon-only actions expose accessibility descriptions; the file-tab close target is 48dp.
- **Validation:** 58 existing focused Kotlin/JVM tests re-run and 8 new responsive/navigation tests pass. Gradle could not download the 9.6.0 distribution because `services.gradle.org` did not resolve. Compose compilation, Android lint, APK assembly and Redmi 13 runtime validation remain **NOT RUN**; see `docs/STATUS-0.8.0.md`.

## 0.7.0 — workspace-aware AI Developer (source snapshot; not release-verified)

- Bounded SAF workspace context with RepoMap, full relative paths and secret redaction.
- Multi-file unified diff proposals, per-hunk approval, workspace/hash conflict guards, checkpoints and rewind.
- No arbitrary AI shell execution, no file creation/deletion/rename through agent patches, and no embedded llama.cpp/GGUF/Vulkan runtime.
- **Validation:** 58 focused Kotlin/JVM tests passed; Android Gradle/Compose/lint/APK and physical-device validation remain unrun. See `docs/STATUS-0.7.0.md`.

## 0.6.0 — Pocket Linux and Android build-toolchain foundation (source snapshot; not release-verified)

- Added Debian/Ubuntu OCI distribution installation through upstream PRoot-Distro, real PRoot login and workspace snapshot bind.
- Expanded Android Platform 36 provisioning and added Termux-native Android build tools/preflight checks.
- **Validation:** 24 focused Kotlin/JVM tests passed during 0.6.0 work; Android Gradle/Compose/lint/APK and physical-device validation remain unrun. See `docs/STATUS-0.6.0.md`.

## 0.5.0 — cumulative integration wave (source snapshot; not release-verified)

- **Pocket Linux — IMPLEMENTED IN SOURCE / device pending:** Termux package index and dependency resolver (alternatives + `Provides`), bounded HTTPS download, SHA-256 validation against the fetched `Packages` index, staged `.deb` extraction (`data.tar.xz`), app-private Termux prefix, package manifest, cancellation and PRoot launch through the existing PTY/pipe terminal. Package maintainer scripts are not run. The APT repository signature chain is not independently checked.
- **PRoot distribution boundary:** the app creates a minimal guest root and exposes the Termux-compatible prefix. A ready-made Debian/Ubuntu rootfs and first-boot distribution installer are still **PARTIAL**. `-0` only fakes guest identity and does not grant Android root.
- **Pocket Linux workspace:** `/workspace` comes from a bounded private SAF staging copy. It does not auto-sync to the original folder and is removed when the session closes.
- **Live Preview — IMPROVED / partial:** local relative project assets are served from a private snapshot via a preview-only WebView origin; external network, navigation and file/content access stay blocked. Added mobile/desktop viewport, JS runtime diagnostics, console clear, DOM outline and asset refresh.
- **NEXCODE AI — incremental:** relative file paths, bounded explorer snapshot and static diagnostics join the existing tab/RepoMap context. Agent diff targets are path-aware; per-hunk approval and checkpoints remain. Multi-file autonomous agent is not complete.
- **SDK provisioning — PARTIAL:** Google Android Platform 36 metadata/archive SHA-1 check and extraction of `android.jar` added. Full SDK Build Tools and complete SDK manager tree are absent.
- **Build Engine — source retained / blocked:** Gradle Wrapper process runner, bounded workspace staging, cancellation and APK export remain. It is not considered ready until a compatible JDK/SDK/Build Tools toolchain passes on device.
- **AI local models — research only:** candidate GGUF repositories listed in `docs/LOCAL-AI-MODELS.md`; no native llama.cpp, model download or Vulkan/GPU inference is integrated.
- **Validation:** 151 JUnit methods exist statically. Kotlin/JVM smoke checks and manual assertions are recorded in `docs/STATUS-0.5.0.md`; Android Gradle tests/lint/APK assembly and physical-device tests were not run.


## 0.2.0 — Workspace foundation + Fase A editor

- IMPLEMENTED / TESTED (Gradle; device pending): SAF workspace, file tree,
  create/rename/delete, UTF-8 editor, SHA-256 external-change check, bounded
  project search, Settings, Design Freeze palette.
- IMPLEMENTED / TESTED (Gradle; device pending) — **Fase A**: multi-document
  tabs, undo/redo (bounded, coalesced), syntax highlighting (Kotlin, Java,
  Gradle, XML, JSON, Markdown, shell), autocomplete (keywords + file
  identifiers), find & replace, go-to-line, bracket/line diagnostics, AI
  chat history in the ViewModel (survives rotation).

## 0.3.0 — REDESIGN + reuse AndroidHarness (this mission, 2026-12-07)

Redesign per `docs/REDESIGN.md` (anti-slop audit avg 2.4/5): the 58/42
editor/chat split is gone — Chat is now a Código/Chat/Preview tab; the
explorer is a persistent panel on wide screens (≥840dp) and a drawer on
narrow ones; Terminal/Output/Problems live in a collapsible bottom panel;
own vector icons (no Unicode glyphs as buttons); real Typography
(sans UI / mono code, min 10sp); one accent `#8FAF8A`; 1px dividers;
only real destinations (Workspace, Buscar, Mapa do projeto, Configurações).

- **AUD-H02 FIXED (code; device pending):** the line-number gutter now
  shares the `BasicTextField`'s own `ScrollState`, so numbers move with the
  text; files > 5,000 lines render only the visible window (`GutterWindow`).
- **Fase B — NEXCODE AI — IMPLEMENTED (foundation; device pending):**
  provider architecture (OpenAI / Anthropic / OpenAI-compatible / Ollama),
  API keys in the Android Keystore (AES-256-GCM, never in plaintext or
  logs), persisted chat sessions, streaming (OpenAI-compat SSE, Anthropic
  SSE, Ollama NDJSON) with cancellation, project context (open file +
  repo map) in the system prompt. Without a configured provider the chat
  and the agent honestly report that nothing is sent.
- **Agente — IMPLEMENTED (foundation; device pending):** visible plan
  (ANALYZE → PROPOSE_DIFF → APPLY → VERIFY), step-by-step execution with
  approval before any write, file checkpoints (snapshot before apply,
  restore/rewind). The agent is BLOCKED (never faked) without a provider.
- **Diffs estilo Aider — IMPLEMENTED:** `TextDiff` (LCS line diff, hunks
  with 3 context lines) + `UnifiedPatch` (ported from AndroidHarness
  `PatchTools`) — proposed diffs reviewed per hunk, apply/discard per
  hunk, integrated into the editor via the Chat tab.
- **CodeGraph — IMPLEMENTED (foundation):** RepoMap ported from
  AndroidHarness (`RepoMapGenerator` + `RepoSymbolExtractor`, pure Kotlin,
  no deps) with hash-keyed cache and "onde é usado" navigation. The
  CodeGraph binary was NOT reused (binary-only).
- **Fase C — Terminal — IMPLEMENTED (foundation; device pending):** real
  PTY ported from AndroidHarness (`Pty.kt` + `pty.cpp` native lib +
  `TerminalEmulator.kt`, 1,104 lines) with sessions, history and a
  `/system/bin/sh` pipe fallback (labelled "pipe, sem PTY"). Commands are
  gated by `ShellPolicy` and output is redacted by `SecretRedactor`.
- **Fase D — Pocket Linux — PARTIAL:** `PackageIndex` + `TermuxLinkRewrite`
  ported from `LinuxEnvironment.kt`; real prefix-status detection
  (`LocalLinuxEnvironment`). The full installer was NOT ported; .deb/ar/tar.xz
  extraction and PRoot runtime remain missing — `install()` returns
  `EXTRACTION_BLOCKED` rather than simulating installation.
- **Fase E — Android Build Engine — IMPLEMENTED IN SOURCE / BLOCKED BY
  PREREQUISITES:** workspace staging, Gradle Wrapper process execution,
  output streaming, cancellation, APK discovery and SAF export were added in
  0.4.0. It still requires a working app-private JDK, complete Android SDK /
  Build Tools and an operational Linux execution environment; device build
  has not been validated.
- **Fase F — Shizuku — IMPLEMENTED (foundation; device pending):**
  `dev.rikka.shizuku:api:13.1.5` + `provider:13.1.5` (Apache-2.0),
  `NexcodeUserService` + `INexcodeService.aidl` ported, trimmed manager with
  state detection, permission request, user-service bind, privileged exec
  gated by `ShellPolicy` + redacted output, revocation handling (binder
  death / disconnect → REVOKED). No privileged execution without the
  user's explicit action; no root assumed.
- **Command palette — IMPLEMENTED:** `CommandPalette` (actions + open
  files, text search) with a dialog UI.
- **Ícone oficial — IMPLEMENTED:** o "N" flat foi substituído pelo ícone oficial do Gabriel (fita verde-esmeralda com gradiente/brilho, `docs/assets/nexcode-icon-official.jpg` → foreground 432×432 em `mipmap-xxxhdpi` + variante monocromática; decisão de escopo do gradiente em `docs/REDESIGN.md` §6.1). Promo (`docs/assets/nexcode-promo.jpg`) é hero do README; Tux (`docs/assets/pocket-linux-tux.jpg`) é a ilustração do onboarding Linux futuro.
- **sora-editor spike — RESOLVES, NOT ADOPTED this mission:** `io.github.Rosemoe.sora-editor:editor:0.23.6` POM + AAR both return HTTP 200 from Maven Central (checked 2026-12-07 via the egress proxy). Adoption would replace the working Fase A editor (BasicTextField + gutter + highlighting + autocomplete + diagnostics) mid-mission with no device validation available here; the current editor already satisfies the redesign (AUD-H02 fixed). Re-evaluate as a dedicated spike with a device test before swapping.
- **Fase G — APK Inspector — IMPLEMENTED IN SOURCE:** read-only inspection via PackageManager + ZipFile: package/version/SDK, permissions, component names, DEX entries, APK SHA-256, signer certificate fingerprints and detection of legacy v1 signature files. The tool does not identify v2/v3 scheme variants independently or decompile code.
- **Fase H — Live Preview — PARTIAL:** self-contained HTML/HTM with inline JavaScript, automatic refresh on editor changes, manual refresh, console messages and DOM element count. File/content access, network requests and navigation are blocked by the WebView client and an inline-only CSP. SAF-relative CSS/JS/assets and Eruda are not yet included.
- **NOT IMPLEMENTED / BLOCKED:** local GPU (NDK 27.2 + Vulkan + dynamic-feature + device validation); PRoot and the full Termux installer; complete SDK/Build Tools provisioning; full autonomous agent engine; browser-use (no upstream code was present to port); Eruda (not packaged).

## Next — hardening (before the next feature wave)

- Gutter scroll sync (AUD-H02) validated on device (Redmi 13).
- PTY terminal validated on device (interactive programs, Ctrl+C).
- Shizuku flow validated on device (permission, bind, UID 2000 exec, revoke).
- `Robolectric` evaluation for `WorkspaceRepository`/`ViewModel` tests.
- Search optimisation (AUD-H03/M03): avoid re-reading files whose name
  already matched; stream lines instead of `split`.
- Linux installer: port the .deb extraction (commons-compress/xz) or adopt
  the Termux bootstrap another way; until then `EXTRACTION_BLOCKED` stays.
  When the Linux module gets a screen, its onboarding/empty state uses the
  Tux illustration in `docs/assets/pocket-linux-tux.jpg` (referenced in
  `LocalLinuxEnvironment`).
- Fase E hardening: validate Gradle staging with real SAF providers; complete SDK/build-tools and PRoot provisioning; add artifact export conflict handling and on-device cancellation tests.

## 0.4.0 hardening status

- Responsive welcome flow now uses a full-width action and a scrollable layout; Android safe drawing bounds are applied and Back returns from secondary destinations. **NOT VERIFIED ON DEVICE** on the Redmi 13.
- Build engine, APK Inspector and HTML preview are present in source as detailed above. Device execution and complete Gradle validation remain pending.
- AI context is now bounded to six open tabs plus workspace label and RepoMap (12,000 characters total); `INTERNET` permission is declared for configured providers, while cleartext HTTP is limited to the local `localhost` endpoint.

## Publication

- License decision (MIT vs Apache-2.0 vs GPL) — pending user decision.
- GitHub repo, CI, Dependabot, Code Scanning and public release — prohibited
  until the user explicitly authorizes the 1.0.0 launch.
- Release v0.4.0 preview — after the device checklist in
  `docs/TESTING.md`.
