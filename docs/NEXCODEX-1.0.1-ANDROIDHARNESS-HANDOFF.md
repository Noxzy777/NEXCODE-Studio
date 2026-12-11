# NexTcodeX 1.0.1 — AndroidHarness continuation handoff

**Purpose:** continue the 1.0.1 work from this branch. This is a factual handoff, not a release claim.

## Current branch status — 2026-12-10

This section supersedes older statements below where they say that the tool-calling agent is not yet integrated.

After the AndroidHarness commit `5d4886b`, the branch has been extended with the following work:

- Repaired the agent conversation loop so assistant tool calls and each matching tool result retain the original `tool_call_id`.
- Replaced the detached cancellation job with cancellation of the coroutine that owns the agent run.
- Changed mutation approval to a suspending decision and connected it to an explicit Compose approval dialog.
- Connected the native tool-calling path to `NexcodeViewModel` and the NEXCODEX panel for OpenAI, OpenAI-compatible providers, and Ollama configured with `/v1`. Providers without this protocol retain the existing reviewed-diff path.
- Added workspace tools for listing/reading files, writing files, creating directories, renaming files within the same directory, and deleting text files. Every mutating tool requires approval in the engine, even if its registry flag is accidentally omitted.
- Reworked SAF routing to use the selected workspace's actual root document ID and expected tree URI. File mutations re-read and compare SHA-256 snapshots to reject stale writes; direct reads/mutations are blocked for sensitive/excluded paths and likely-secret content.
- Added checks to avoid overwriting unsaved editor tabs; successful writes refresh clean open tabs.
- Added a total timeout and bounded response handling for native tool-call HTTP requests.
- Added focused AgentEngine and AI-protocol unit tests, plus a branch-scoped GitHub Actions verification workflow.

**Verification status:** GitHub Actions run #14 checked out commit `75dc3eaa7b21fd78c8a175683e14dc2401655594` and failed during Android SDK setup, before any Gradle command ran. The cause was the setup action requesting the removed SDK package `tools`. The workflow was corrected to request `platform-tools` only and install the pinned SDK packages explicitly. A new run for the corrected workflow and latest branch commit has not yet been observed through the connected GitHub Actions query. Therefore Kotlin compilation, unit tests, lint, APK assembly, installation, and physical-device behavior remain unverified by ChatGPT. The AndroidHarness report also contains inconsistent test totals; obtain the exact Gradle task output before treating its counts as definitive.

**Known 1.0.1 limitations that still need a decision or implementation:** no shell/command-execution tool is exposed to the agent; folder moves/renames and directory deletion are not supported; native function-calling is not implemented for Anthropic or Ollama's native `/api/chat`; tool-based file mutations do not yet have the same durable multi-file checkpoint/rewind experience as the reviewed-diff path. Do not describe these as implemented.

Do not create a 1.0.2 branch or publish a 1.0.1 release as part of this handoff. Finish and verify this branch first.


- Repository: https://github.com/Noxzy777/NEXCODE-Studio
- Working branch: `nexcodex/1.0.1-agent-foundation`
- Branch base: `main` at `114736f971f3bcfb3114a1ef94c3bb5fd61d646a`
- Upstream reference: https://github.com/Sanuu7/AndroidHarness
- AndroidHarness reference inspected: release `v4.1-release`, main commit `2fa9aa7f876a581df579b766f745e834241c54e9`

## 1. Work actually completed on this branch

### Reliability/test changes

1. `LinuxEnvironmentTest`: the Build Engine command assertion now calls `buildCommand(..., useSetsid = false)`. The test asserted that the first command is `/system/bin/sh`, but the production default conditionally wraps the command with `/system/bin/setsid`. The test now fixes that environmental variable instead of depending on the host.
2. `ShizukuServiceTest`: the identity-probe test now checks that the probe reaches the command executor (an `exit=` result) on either Android or a desktop JVM. It explicitly rejects ShellPolicy/cwd-denial responses while allowing platform-specific exit codes. This changes the test expectation, not the identity-probe implementation.
3. The reported ShellPolicy test failure named `script reading an absolute path outside the workspace is blocked` has **not** been fixed. Its behavior still needs reproduction and diagnosis with the actual Gradle/JUnit output.

### Tool-calling protocol foundation

Added:
- `core/ai/AiToolCalling.kt`
  - `AiToolDefinition`
  - `AiToolCall`
  - `AiToolMessage`
  - `AiToolTurnResponse`
  - `ToolCallingAiProvider`
  - `OpenAiToolProtocol` request builder and response parser
- `HttpAiProvider.generateToolTurn(...)`
  - non-streaming OpenAI Chat Completions-compatible tool-call request
  - tool schemas and prior assistant/tool messages
  - bounded response body
  - strict JSON-object validation for tool arguments
  - does not execute returned tool calls
- `AiToolCallingTest`
  - request schema/history serialization
  - tool-call response parsing
  - final text-only response
  - invalid argument-object rejection
  - tool-message call-id validation

**Current provider scope of this foundation:** OpenAI, OpenAI-compatible endpoints, and Ollama configured through its OpenAI-compatible `/v1` endpoint. Anthropic's native tool-use protocol and Ollama's native `/api/chat` tool format are not implemented here. The new method is non-streaming.

**Important:** `startAgentRun()` has not been wired to `generateToolTurn()`. The ordinary chat has not been given tool execution. No file tool has been connected to this protocol yet. This branch therefore does **not** yet contain a functioning tool-using coding agent.

No Gradle build, unit-test run, APK assembly, or on-device validation has been performed on this branch by this handoff author. Treat all branch changes as unverified until those checks run.

## 2. Confirmed NEXCODE architecture to preserve

The current NEXCODE workspace is Android Storage Access Framework (SAF), not a normal POSIX project directory. Do not bypass SAF by pretending a `content://` tree is a filesystem path.

Relevant existing code:
- `ui/state/NexcodeViewModel.kt`
  - `collectAgentWorkspaceSnapshot()` scans a bounded snapshot of the selected workspace.
  - `startAgentRun()` currently asks for one plan + one unified diff. It does not run an iterative tool loop.
  - `applyProposedDiff()` applies selected hunks only after review, checks the selected workspace and the base file hash, and uses a checkpoint.
  - `requestBuild()` starts the existing debug-only Build Engine.
- `core/ai/HttpAiProvider.kt`
  - existing text streaming for OpenAI-compatible, Anthropic and Ollama.
  - new non-streaming tool-call entry point is present but currently unused.
- `core/ai/AiToolCalling.kt`
  - protocol data models/codec only; no registry, policy or executor.
- `core/agent/AgentWorkspaceContext.kt`
  - bounded context, excludes sensitive files, redacts detected secrets and only marks complete/unredacted files as modifiable.
- `core/storage/WorkspaceRepository.kt`
  - `listChildren(parentDocumentId, maxEntries, expectedTreeUri)`
  - `readTextFile(documentId, maxBytes, expectedTreeUri)`
  - `writeTextFile(documentId, content, expectedLastModifiedMillis, expectedSizeBytes, expectedSha256, expectedTreeUri)`
  - `createTextFile(parentDocumentId, rawName)`
  - `createDirectory(parentDocumentId, rawName)`
  - `rename(documentId, parentDocumentId, rawNewName)`
  - `delete(documentId)`
  These methods check SAF permissions/capabilities. Writes perform conflict checks and a backup/re-read verification, but SAF does not provide an atomic compare-and-swap guarantee.

The current agent can read bounded workspace text files and propose edits to existing files. Its unified-diff flow does not support creating, deleting or renaming files. It does not execute shell commands or invoke build/test actions on the model's behalf. Its final verification is local editor diagnostics, not an actual compile/test run.

## 3. AndroidHarness architecture to adapt

The inspected AndroidHarness 4.1 code has:
- iterative `AgentEngine` tool-call/execute/result/model loop;
- `Tool` interface and `ToolRegistry`;
- concrete file tools in `tools/FileTools.kt`;
- patch/edit tools in `tools/PatchTools.kt`;
- `WorkspaceToolRouting` for selected-workspace permissions and routing;
- explicit permission modes and approval requests;
- run-scoped tool context, cancellation and failure handling.

Useful upstream source references:
- https://github.com/Sanuu7/AndroidHarness/blob/main/app/src/main/java/com/androidharness/app/agent/AgentEngine.kt
- https://github.com/Sanuu7/AndroidHarness/blob/main/app/src/main/java/com/androidharness/app/tools/Tool.kt
- https://github.com/Sanuu7/AndroidHarness/blob/main/app/src/main/java/com/androidharness/app/tools/FileTools.kt
- https://github.com/Sanuu7/AndroidHarness/blob/main/app/src/main/java/com/androidharness/app/tools/PatchTools.kt
- https://github.com/Sanuu7/AndroidHarness/blob/main/app/src/main/java/com/androidharness/app/tools/WorkspaceToolRouting.kt

NEXCODE already records selected AndroidHarness 4.1 source adaptations under `docs/THIRD_PARTY_NOTICES.md` and `docs/ANDROIDHARNESS-REUSE.md`. The upstream project is MIT-licensed. Preserve the copyright/license notice for every additional adapted source component and update third-party notices with exact adapted files. Do not copy the entire AndroidHarness application or assume its dependencies/configuration map directly to NEXCODE.

## 4. Required continuation work

### P0 — finish and verify the branch changes

- Run the full Gradle test suite and inspect every failure; do not assume the two test expectation fixes compile.
- Reproduce and fix the remaining ShellPolicy absolute-read-in-script test failure without weakening the guard for untrusted commands.
- Add a small HTTP-server test for `HttpAiProvider.generateToolTurn()` to verify request path, auth header, request schema, returned tool-call parsing, HTTP errors and response-size bound.
- Add timeout/cancellation behavior to the non-streaming tool-call request, matching the existing streaming provider's bounded behavior.
- Run Kotlin compile, lint, unit tests and native assemble on a compatible host; if the host blocks CMake/NDK, record that separately from source failures.

### P1 — implement the actual coding-agent loop

Build an NEXCODE-native tool architecture; adapt the patterns from AndroidHarness rather than importing its entire app:
1. Create a bounded `AgentTool` contract, registry and executor. Tool names must be allowlisted; unknown tools fail closed.
2. Implement the model → tool calls → execution → tool results → next model turn loop with a strict maximum iteration/call budget, cancellation, response bounds, and explicit final-answer handling.
3. Keep tool history grouped by provider call ID. Do not lose assistant tool-call messages when constructing the next provider request.
4. Do not put a general tool-enabled agent inside ordinary chat. Wire the new loop to the coding-agent action/mode, with an explicit selected workspace.
5. Add activity/tool-call records to the UI, showing tool name, safe arguments, running/completed/failed state and result. Redact secrets in display/logging without mutating the actual source text passed to a file write.
6. Provide meaningful provider capability reporting. For providers without native tool calls, either keep the current diff workflow with an explicit label or return a clear unsupported notice. Never pretend the tool loop is active.

### P1 — workspace tools using SAF

Minimum read tools:
- `list_dir`
- `read_file`
- `file_info`
- `search_files`
- `grep`

Mutation tools:
- `write_file`
- `edit_file`
- `multi_edit`
- `apply_patch`
- `create_dir`
- `delete_file`
- `move_file` / rename

Requirements:
- Resolve every relative path from the selected SAF tree using document IDs. Reject absolute paths, traversal, invalid names, duplicated/ambiguous resolution and paths outside the selected tree.
- Use the current workspace URI/document IDs in every repository operation and reject workspace switching during a run.
- Enforce provider capability flags (`canWrite`, `canDelete`, `canRename`, `canCreateChildren`).
- Exclude credential-bearing files from provider context. Never include API keys, signing material, private keys, `.env` files or sensitive provider/config files in tool results unless the user explicitly selects a safe, narrowly scoped operation.
- Read-only tools may run without a write approval. Every mutating operation must produce a preview/change record and require explicit user approval before committing to SAF.
- For writes, retain conflict checks against the latest document state. Do not silently overwrite unsaved editor tabs or external changes.
- Implement create/delete/rename approval and rollback/checkpoint handling; the existing diff UI only handles hunks in existing text files.

### P1 — command/build/test tools

- Do not treat `ShellPolicy` as a sandbox. It is a best-effort preflight check, not full command containment.
- Reuse the existing NEXCODE terminal/build services only after a separate execution permission and workspace/working-directory check.
- Shell and build scripts execute real code with the app's permissions. Explain this in the approval UI.
- Start with a small allowlisted set of project-inspection/build/test commands, with explicit approval for commands that execute scripts or modify the workspace.
- The current Build Engine supports only `assembleDebug`; do not advertise release assembly, APK installation or APK execution until implemented and verified.
- Build/test verification must report the actual exit code and output. Do not mark a task complete merely because a tool call returned.

### P2 — provider coverage and advanced orchestration

- Add Anthropic native tool-use blocks and native Ollama `/api/chat` tool calls, with correct round-trip history formats.
- Add retry/backoff, provider-specific tool compatibility probing and clear context/token budgeting.
- Consider subagents only after single-agent tool execution, cancellation, tool approvals and workspace routing are reliable.

## 5. Acceptance criteria for calling this a usable coding agent

Do not close the work until tests demonstrate all of the following on an actual Android runtime:
1. Agent lists and reads files from a user-selected SAF workspace.
2. Agent can inspect multiple files and ask for additional reads through tool calls.
3. Agent proposes an edit; user can inspect the diff; nothing is written before approval.
4. Agent can create a new file only after an explicit approval.
5. Agent can rename/delete only after explicit approval and with a recoverable change record.
6. An external file modification between read and approval blocks the stale change.
7. The agent can run an approved build/test action where the local toolchain supports it and accurately report unavailable tools/failures.
8. Cancellation stops further model/tool turns and leaves no untracked operation running.
9. Ordinary chat cannot invoke workspace mutation or shell tools by accident.
10. Provider/tool errors, missing permissions, unsupported file types and context truncation are visible to the user rather than hidden.

## 6. Reporting instructions

When continuing, first inspect this branch and retain the completed commits. Then implement the remaining items in small, reviewable commits. At the end, report:
- exact files changed;
- exact tests/build tasks run and their outcomes;
- features that are implemented, partial, unsupported or unverified;
- any remaining blockers;
- whether the APK was rebuilt from this branch (do not reuse the 1.0.0 APK and claim it came from 1.0.1).

Do not push changes to `main`, move the `v1.0.0` tag, alter the existing 1.0.0 Release, or publish a 1.0.1 Release until the owner explicitly authorizes that release action.
