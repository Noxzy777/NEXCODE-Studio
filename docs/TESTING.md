## 0.9.2 shell-sandbox audit candidate (2026-12-09)

The 0.9.2 source candidate tightens `ShellPolicy` for Android canonical paths, system-path and implicit directory changes, command chaining, embedded shell commands, redirection writes, and relative path containment. Two Linux environment test methods were changed to JUnit 4-compatible `Unit` return signatures. A standalone Kotlin/JVM probe compiled `ShellPolicy.kt` and passed 22 targeted policy cases. This is not the Android Gradle test suite. Full `:app:testDebugUnitTest`, lint, Compose/Android compilation, native CMake build, APK assembly and Redmi 13 validation remain pending. See `docs/STATUS-0.9.2.md`.

## 0.9.1 audit-correction candidate (2026-12-08)

The 0.9.1 source candidate includes three source fixes after an independent audit. The host Kotlin compiler smoke check compiled `SecretRedactor.kt`, `AndroidSdk.kt` and `AndroidBuildToolchain.kt` and ran three redaction checks; it is not the Android Gradle compile. The Gradle wrapper could not download Gradle 9.6.0 because `services.gradle.org` failed DNS resolution. The full Gradle unit-test task, lint, Compose/Android compile, APK assembly and Redmi 13 tests remain NOT RUN. See `docs/STATUS-0.9.1.md`.

---

# Testing — NEXCODE Studio

## Historical source snapshot — 0.9.0 (2026-12-08)

- **Executed:** 128 focused Kotlin/JVM test cases passed, 0 failed, across 20 pure-Kotlin test classes. The selection includes the APK archive, text-line navigation, responsive layout, AI plan/response parsing, diff/patch, editor state, workspace rules, provider config, RepoMap, shell policy and secret-redaction suites.
- Production and test sources were compiled with `kotlinc-jvm 1.9.0` and JUnit-style methods were run through a local compatibility adapter. The adapter is not Gradle's JUnit runtime and this result is not a substitute for `:app:testDebugUnitTest`.
- The full source tree declares 201 `@Test` methods across 26 test files; only the selected 128 tests were executed in this compatibility run. The others are not counted as passed or failed.
- **Attempted but blocked before Gradle startup:** `./gradlew --version --no-daemon`; the wrapper could not resolve `services.gradle.org` (`UnknownHostException`).
- **NOT RUN:** the complete Gradle unit-test task, full Kotlin/Compose Android compile, `lintDebug`, `assembleDebug`, remote GitHub Actions, APK installation, and Redmi 13 runtime checklist.
- See `docs/STATUS-0.9.0.md` for the implementation scope, pinned environment and release gates.

## Historical verification — previous baseline (2026-12-07)
## Verified run — 2026-12-07 (after Gabriel's explicit authorization to compile/test)

`./gradlew testDebugUnitTest --no-daemon`: **BUILD SUCCESSFUL** (1m 29s).
Counts taken from `app/build/test-results/testDebugUnitTest/*.xml`:

| Suite | Tests | Failures | Errors | Skipped |
|---|---|---|---|---|
| `WorkspaceFileRulesTest` | 12 | 0 | 0 | 0 |
| `ChatMessageTest` | 1 | 0 | 0 | 0 |
| `AutocompleteTest` | 6 | 0 | 0 | 0 |
| `EditHistoryTest` | 7 | 0 | 0 | 0 |
| `EditorDiagnosticsTest` | 7 | 0 | 0 | 0 |
| `FindReplaceTest` | 6 | 0 | 0 | 0 |
| `SyntaxHighlighterTest` | 10 | 0 | 0 | 0 |
| **Total** | **49** | **0** | **0** | **0** |

## Lint run — 2026-12-07

`./gradlew lintDebug --no-daemon`: **BUILD SUCCESSFUL** (3m 4s).
Report: `app/build/reports/lint-results-debug.html` (and `.sarif`).
**0 errors, 19 warnings**, by check:

| Check | Count | Disposition |
|---|---|---|
| `UseKtx` (prefer `String.toUri` / `SharedPreferences.edit`) | 6 | Style only; `WorkspaceRepository` keeps explicit calls for clarity — backlog, not a blocker |
| `GradleDependency` (newer `compileSdk` 37 / activity 1.13.0 / lifecycle 2.11.1 available) | 5 | Historical 2026-12-07 decision: not adopted because the API-37 SDK package was unavailable in the repository query at that time. This is not current availability guidance; see `docs/BUILD_GUIDE.md`. |
| `ObsoleteSdkInt` (SDK check always ≥ 26; `mipmap-anydpi-v26` folder) | 2 | Cosmetic; backlog |
| `MonochromeLauncherIcon` (adaptive icon missing monochrome tag) | 2 | Backlog: add a monochrome launcher asset before release |
| `ObsoleteLintCustomCheck`, `OldTargetApi`, `AndroidGradlePluginVersion` (Gradle 9.9.3 available), `DataExtractionRules` (`allowBackup` deprecated) | 1 each | Informational; versions are pinned deliberately, `allowBackup=false` stays |

## Verified run — 0.3.0 (REDESIGN + AndroidHarness reuse, 2026-12-07)

`./gradlew testDebugUnitTest --no-daemon`: **BUILD SUCCESSFUL** (1m 18s).
Counts taken from `app/build/test-results/testDebugUnitTest/*.xml`:

| Suite | Tests | Failures |
|---|---|---|
| `WorkspaceFileRulesTest` | 12 | 0 |
| `ChatMessageTest` | 1 | 0 |
| `AutocompleteTest` | 6 | 0 |
| `EditHistoryTest` | 7 | 0 |
| `EditorDiagnosticsTest` | 7 | 0 |
| `FindReplaceTest` | 6 | 0 |
| `SyntaxHighlighterTest` | 10 | 0 |
| `GutterWindowTest` | 5 | 0 |
| `AgentPlanTest` | 7 | 0 |
| `TextDiffTest` | 7 | 0 |
| `CommandPaletteTest` | 6 | 0 |
| `ProviderConfigTest` | 7 | 0 |
| `RepoMapTest` | 6 | 0 |
| `FileCheckpointStoreTest` | 5 | 0 |
| `LinuxEnvironmentTest` | 7 | 0 |
| `FuzzyEditTest` | 7 | 0 |
| `SecretRedactorTest` | 6 | 0 |
| `ShellPolicyTest` | 10 | 0 |
| `UnifiedPatchTest` | 8 | 0 |
| `KeyEncoderTest` | 4 | 0 |
| `TerminalEmulatorTest` | 6 | 0 |
| **Total** | **140** | **0** |

(49 in 0.2.0 + 91 new in 0.3.0.) Seven new tests failed on the first run and
were fixed with documented reasons, not by weakening the code: `TextDiffTest`
(hunk starts at line 1 with 3+3 context lines, not line 4 / 3 total);
`FuzzyEditTest` (two occurrences without replaceAll is Ambiguous by
contract); `ShellPolicyTest` (`echo ../hello` IS blocked by the ported
strict full-text scan — fail-closed); `KeyEncoderTest` (`assertEquals` on
`ByteArray` compares references — now `assertArrayEquals`); `RepoMapTest`
(maxChars=20 cannot name any file — the marker alone is 16 chars — now 30);
`LinuxEnvironmentTest` (an existing dir with no packages is NOT_INSTALLED,
not BROKEN). `RepoMapGenerator` truncation now computes the marker length
instead of hardcoding 20.

## Lint run — 0.3.0

`./gradlew lintDebug --no-daemon`: **BUILD SUCCESSFUL** (10m 5s).
Report: `app/build/reports/lint-results-debug.html` (and `.sarif`, `.xml`).
**0 errors, 39 warnings, 1 hint**, by check (run before the icon change;
the 2 `MonochromeLauncherIcon` warnings are resolved by the official icon
+ monochrome variant — confirmed in the post-icon re-run below):

| Check | Count | Disposition |
|---|---|---|
| `SdCardPath` (hardcoded `/data/…` / `/sdcard/` paths) | 14 | Intentional: the ported `ShellPolicy` sandbox must name the device paths it gates (`/data/local/tmp/nexcode` et al.); `AndroidBuildToolchain`/`LinuxEnvironment` paths are device-side paths, not app storage. Not a blocker. |
| `UseKtx` (prefer `String.toUri` / `SharedPreferences.edit`) | 11 | Style only; explicit calls kept for clarity — backlog, not a blocker |
| `GradleDependency` (newer `compileSdk` 37 / activity 1.13.0 / lifecycle 2.11.1 available) | 5 | Historical 2026-12-07 decision: not adopted because the API-37 SDK package was unavailable in the repository query at that time. This is not current availability guidance; see `docs/BUILD_GUIDE.md`. |
| `ObsoleteSdkInt` (SDK check always ≥ 26; `mipmap-anydpi-v26` folder) | 2 | Cosmetic; backlog |
| `MonochromeLauncherIcon` (adaptive icon missing monochrome tag) | 2 | Resolved by the official icon + monochrome variant (2026-12-07) |
| `ExportedContentProvider` (Shizuku provider exported) | 1 | Required by Shizuku; intentional |
| `AutoboxingStateCreation` (`mutableStateOf(0)`) | 1 | Fixed: `mutableIntStateOf` in `NexcodeApp.kt` |
| `ObsoleteLintCustomCheck`, `OldTargetApi`, `AndroidGradlePluginVersion` (Gradle 9.9.3 available), `DataExtractionRules` (`allowBackup` deprecated) | 1 each | Informational; versions are pinned deliberately, `allowBackup=false` stays |
| (hint) | 1 | Informational |

## Lint re-run — post-icon (final tree, 2026-12-07)

`./gradlew lintDebug --no-daemon`: **BUILD SUCCESSFUL** (1m 25s).
**0 errors, 37 warnings, 0 hints** — down from 40 issues: the 2
`MonochromeLauncherIcon` warnings are gone (official icon + monochrome
variant) and `AutoboxingStateCreation` is gone (`mutableIntStateOf`).
Remaining warnings are the intentional/backlog items in the table above.

## Assemble — 0.3.0 (final tree, 2026-12-07)

`./gradlew assembleDebug --no-daemon`: **BUILD SUCCESSFUL** (3m 23s).
APK debug `app/build/outputs/apk/debug/app-debug.apk` — **11,944,800 bytes**,
SHA-256 `5fdda7aad2d0e969f2f5f4a5c76bcd8a6618bb6a9b3207775c828a0e55f15392`,
`com.x4r.nexcode` vc 2 / 0.2.0, compileSdk 36. Verified on the artifact
itself with `aapt2 dump badging` + `unzip -l`: the new launcher icon is
inside (`res/mipmap-xxxhdpi-v4/ic_launcher_foreground.png`, 67,792 bytes,
plus `ic_launcher_monochrome.xml` and both adaptive-icon XMLs), the
`nexcode_pty` native library is present for arm64-v8a and x86_64, and the
promo/Tux images are NOT in the APK (docs-only, as intended).

## Unit tests (run in CI and locally)

```bash
./gradlew testDebugUnitTest
```

Coverage (JUnit4, JVM, no Android framework):

| Suite | What it covers |
|---|---|
| `WorkspaceFileRulesTest` (12) | Filename validation, traversal rejection, text/binary classification, SHA-256 |
| `ChatMessageTest` (1) | Message model |
| `core/editor/*Test` (36) | Syntax highlighting spans, undo/redo + coalescing, bracket/line diagnostics, find/replace, autocomplete |
| `PortedToolsTest` | FuzzyEdit, SecretRedactor, ShellPolicy (ported from AndroidHarness) |
| `UnifiedPatchTest` | Unified-diff parse/apply, atomic failure |
| `TextDiffTest` | LCS line diff, hunks, apply per hunk |
| `AgentPlanTest` | Plan state machine, approvals, checkpoints |
| `ProviderConfigTest` | Provider defaults, key masking |
| `CommandPaletteTest` | Palette search/ranking |
| `GutterWindowTest` | Visible-range math, `lineStarts`/`lineForOffset` |
| `RepoMapTest` | RepoMap generation, `findUsages` |
| `LinuxEnvironmentTest` | PackageIndex, TermuxLinkRewrite, prefix status |
| `FileCheckpointStoreTest` | Checkpoint snapshots, path validation |
| `TerminalEmulatorTest` + `KeyEncoderTest` | Terminal emulation, key encoding |

Total: **49 test methods in 0.2.0** — verified green on 2026-12-07 (see "Verified run"
above); the 0.3.0 suites above are counted in the new verified run below.
The Gradle run is the authority, not this document.

Not covered (backlog): `WorkspaceRepository` and `NexcodeViewModel` depend on
Android SAF/lifecycle and have no tests yet. `Robolectric` is the candidate
for covering them — evaluate its version/maintenance before adding it.

## Lint

```bash
./gradlew lintDebug
```

Lint results are in `app/build/reports/lint-results-debug.html`. Treat new
`Error`-level findings as build blockers; `Warning`s are triaged in
`docs/AUDITORIA-0.2.0.md`.

## Manual device checklist (pending — Redmi 13, Gabriel)

No device test has been executed in this environment. Before any release,
run this on at least one physical API 26+ device:

1. Open a workspace folder (SAF picker); close and reopen the app — the
   workspace must restore without re-picking.
2. Open a text file, edit, save; reopen — content must match.
3. Edit a file externally (another app), then save from NEXCODE — the
   external-change warning must appear and nothing may be silently overwritten.
4. Create / rename / delete a file and a folder.
5. Open a read-only provider folder — create/save actions must be disabled,
   not crash.
6. Revoke the folder permission in Android Settings — the app must ask to
   pick the folder again, not crash.
7. Search by filename and by content (case-sensitive on/off); confirm the
   truncation notice appears on a large tree.
8. Open two files (tabs), edit both without saving, switch tabs — no edit
   may be lost; close a dirty tab — it must refuse until saved.
9. Undo/redo, autocomplete popup, find & replace-all, go-to-line.
10. Rotate the device with the AI panel open — the chat history must survive.
11. Open a file > 2 MiB — it must refuse with a clear message, not OOM.
12. Open a binary file (APK/PNG) — it must refuse, not corrupt it.
13. Terminal: open a session, run `ls`, run an interactive program (e.g. `sh` prompt), Ctrl+C — output must be real; if PTY is unavailable the label must say "pipe, sem PTY".
14. Shizuku: with Shizuku installed and permission granted, bind the service and run a privileged `id` — UID must be 2000; revoke the permission — the state must become REVOKED, not crash.
15. Provider: configure Groq (OpenAI-compatible) with a key, send a chat message — a streamed answer must arrive; cancel mid-stream — the stream must stop. Remove the key — the chat must honestly report no provider.
16. Agent: start an agent run on a file with a provider — the plan must show steps, approval must gate the apply, and the checkpoint restore must bring the file back.
17. Rotate the device with the Chat tab open and a diff pending review — nothing may be lost.

## What "tested" means here

- `IMPLEMENTED` — source exists for the slice.
- `TESTED` — the Gradle test/lint tasks above ran green on that code.
- `VERIFIED ON DEVICE` — only after the checklist above ran on a real
  device. Nothing in this repo claims that status yet.
- `NOT IMPLEMENTED` — contracts/placeholders only; the UI says so.
- `BLOCKED` — externally blocked (see `docs/ROADMAP.md`).
