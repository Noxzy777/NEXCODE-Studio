# Architecture — NEXCODE Studio

## Current vertical slice

`MainActivity` hosts the Compose app. `NexcodeViewModel` owns screen state and coordinates UI actions. `WorkspaceRepository` owns all document-provider access and performs blocking I/O on `Dispatchers.IO`. `ProjectExplorer` renders the tree and requests file operations. `CodeEditor` edits the content of the currently opened document. `ProjectSearchScreen` searches names and bounded UTF-8 content through the repository; each result retains its parent document ID so it can be opened without reconstructing a local filesystem path.

```text
Compose UI (NexcodeApp — REDESIGN: StudioTopBar, mode tabs Código/Chat/Preview,
  explorer panel/drawer, bottom Terminal/Output/Problems panel, command palette)
  ├── ProjectExplorer ─────┐
  ├── CodeEditor ──────────┤
  ├── ProjectSearchScreen ┤
  ├── SettingsScreen ─────┤
  ├── AssistantPanel ─────┤  (chat + agent plan + per-hunk diff review)
  ├── TerminalPanel ──────┤  (PTY sessions / Output / Problems)
  └── CodeGraphScreen ────┤  (RepoMap index + "onde é usado")
                            v
                     NexcodeViewModel
                            |
        +-------------------+-------------------+
        |                   |                   |
  WorkspaceRepository  ProviderConfigStore  TerminalManager
  (SAF files)          KeystoreProviderKeyVault  (PTY / pipe)
                       SharedPreferencesChatSessionStore
                       FileCheckpointStore
                       LocalLinuxEnvironment
                       NexcodeShizukuManager
                       RepoMapCache
```

## Modules (0.3.0 redesign)

| Module | Role |
|---|---|
| `core/editor/` | Fase A editor logic: highlighting, autocomplete, diagnostics, find/replace, undo/redo history, `GutterWindow` (visible-range math). |
| `core/text/` | `TextLines` — POSIX line model (ported from AndroidHarness). |
| `core/diff/` | `TextDiff` — LCS line diff, hunks with 3 context lines, apply per hunk. |
| `core/tools/` | `FuzzyEdit`, `SecretRedactor`, `ShellPolicy`, `UnifiedPatch` (ported from AndroidHarness; see `docs/THIRD_PARTY_NOTICES.md`). |
| `core/repomap/` | `RepoMapGenerator`, `RepoSymbolExtractor`, `RepoMapCache` — project index + symbol search (ported from AndroidHarness, pure Kotlin). |
| `core/agent/` | `AgentPlan` — plan state machine (ANALYZE → PROPOSE_DIFF → APPLY → VERIFY), approvals gate writes, checkpoints. |
| `core/providers/` | `ProviderConfig` — OpenAI / Anthropic / OpenAI-compatible / Ollama; keys never stored in the model (only a `keyRef`). |
| `core/ai/` | `AiProvider` / `StreamingAiProvider` / `HttpAiProvider` — streaming over `HttpURLConnection` (OpenAI-compat SSE, Anthropic SSE, Ollama NDJSON), cancellation via coroutine `isActive`. |
| `core/storage/` | `KeystoreProviderKeyVault` (AES-256-GCM), `SharedPreferencesChatSessionStore` (max 200 msgs/session, never keys), `ProviderConfigStore`, `FileCheckpointStore` (path-validated snapshots). |
| `core/palette/` | `CommandPalette` — flat registry of actions + open files, text search. |
| `core/env/` | `AndroidBuildToolchain`, `AndroidSdk` (ported; listing parse + SHA-1 + atomic android.jar extraction), `LinuxEnvironment` (`PackageIndex` + `TermuxLinkRewrite` ported; full installer NOT ported — `EXTRACTION_BLOCKED`). |
| `feature/terminal/` | `Pty` (JNI, native lib `nexcode_pty`), `TerminalEmulator`, `TerminalSession`, `TerminalManager` (PTY when the native lib is present, else a real `/system/bin/sh` pipe fallback labelled as such). |
| `feature/shizuku/` | `NexcodeShizukuManager` (trimmed), `NexcodeUserService` + `INexcodeService.aidl` (ported from AndroidHarness). |
| `feature/editor/`, `feature/explorer/`, `feature/search/`, `feature/settings/` | UI for the editor, tree, project search and settings (incl. provider configuration). |
| `ui/` | `NexcodeApp` shell, `NexcodeViewModel`, theme, own vector icons (`NexcodeIcons`), shared components (`FeedbackBanner`, `TerminalPanel`, `AssistantPanel`, `StudioTopBar`, `CommandPaletteDialog`, `CodeGraphPanel`). |

## Important boundaries

- A `documentId` is only meaningful inside the active tree URI. Do not reuse it after changing workspaces.
- The repository must remain the only layer that calls `DocumentsContract` or the content resolver for project files.
- File I/O must stay off the main thread.
- The UI must not assume that every document provider implements optional operations.
- File writes must verify the current content snapshot before replacing it; provider metadata alone is insufficient for conflict detection.
- Every asynchronous operation must expose a loading or error state where the user needs feedback.
- Recursive search must enforce file, directory, depth, result and byte budgets, including a bounded child query so one unusually large directory cannot defeat the overall scan cap.
- Provider API keys live only in the Android Keystore (via `KeystoreProviderKeyVault`); the model stores only a `keyRef`. Keys never appear in logs, chat history, or commits.
- Terminal input is gated by `ShellPolicy` (denied commands surface an error and are never sent); terminal output is redacted by `SecretRedactor`.
- The agent never writes without an approval step and a checkpoint; without a configured provider it is BLOCKED, never faked.
- AI, terminal, Linux and build interfaces are contracts only until an implementation is integrated and tested.

## Next integration boundaries

1. A production code editor integration after license, maintenance and memory behavior review (sora-editor spike — see ROADMAP).
2. A toolchain manager with signed/checksummed downloads and version manifests before executing Gradle/JDK binaries.
3. Build and APK inspection workers with cancellation, resource limits and explicit output directories.

## SAF to build tools

A SAF `content://` URI is not a filesystem path. Build tools expect normal paths and may spawn subprocesses. The build subsystem must therefore define a workspace staging strategy (copy only required source files into app-private storage, preserve project-relative paths, and sync outputs back with provider APIs), report sync conflicts, and never silently overwrite newer user files.
