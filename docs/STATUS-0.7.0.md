# NEXCODE Studio 0.7.0 — implementation and validation status

**Snapshot:** cumulative source based on 0.6.0. This is not a release candidate.  
**Version metadata:** `versionName=0.7.0`, `versionCode=7`.  
**Scope:** 0.7.0 Agent Developer only. No 0.8.0 work is included. No GitHub repository, push, pull request, tag or release was created.

## 1. 0.7.0 implementation

| Area | Status in source | Notes |
|---|---|---|
| 0.6.0 foundation | PRESERVED | Pocket Linux/PRoot, SDK Platform 36 provisioning, build-toolchain preflight, workspace/editor/tabs, AI providers and Keystore, terminal, Shizuku bridge, Live Preview and APK Inspector source remain. |
| Agent lifecycle | IMPLEMENTED IN SOURCE | Explicit discover, plan, propose, review/apply and verify steps. Illegal transitions are rejected; cancellation is terminal; stale provider run completions are invalidated. |
| Workspace context | IMPLEMENTED IN SOURCE / BOUNDED | SAF scan capped at 1,200 entries, 250 per directory, depth 24, 100 eligible text files, 48 KiB per file, 512 KiB total file content and 44,000 context characters. Open tabs are prioritized and their in-memory content is used for context. |
| RepoMap | IMPLEMENTED IN SOURCE | Generated from the same bounded workspace snapshot, capped at 4,000 characters, with an already-existing RepoMap included as additional context when available. Extracted signatures and the additional map are run through secret redaction. |
| Multi-file diff parser | IMPLEMENTED IN SOURCE | Bounded response parser (160,000 characters, 4,000 summary characters, up to 100 parsed file sections); application layer further caps each proposal at 20 files. Requires a unified diff and rejects unsupported path structures. |
| Patch validation | IMPLEMENTED IN SOURCE | Rejects unsafe relative paths, traversal, absolute paths, control characters, Windows separators, duplicate paths and rename operations. The entire patch is applied in memory before any proposal is displayed. |
| Review and approval | IMPLEMENTED IN SOURCE | Every proposed file is shown separately; every hunk can be selected, applied or discarded. The agent never applies provider output automatically. Only existing, eligible, writable text files are accepted. |
| Workspace identity and conflict checks | IMPLEMENTED IN SOURCE | Agent scan/read/write operations are bound to the original selected SAF tree. File writes compare the SHA-256 snapshot and reject stale workspace or file content. |
| Checkpoints | IMPLEMENTED IN SOURCE | One checkpoint captures all proposed original contents before the first write. Checkpoint paths are validated, snapshot files are written without following symlinks, and restore verifies SHA-256 against the manifest. |
| Rewind | IMPLEMENTED IN SOURCE / PROVIDER-DEPENDENT | Rewind preflights the known target documents and restores sequentially. Progress is reflected after each confirmed provider write; a later failure is reported as partial rather than presented as an all-or-nothing transaction. SAF does not provide a multi-document transaction. |
| Credential privacy | IMPROVED IN SOURCE | Common credential stores and private-key files are excluded (including `.env*`, `.ssh`, `.aws/credentials`, `.docker/config.json`, `.kube/config`, key stores and similar files). Recognized credential values in included source/configuration are redacted in context and RepoMap. Files whose contents were redacted are marked read-only for the agent. |
| Unsaved editor changes | GUARDED | The agent may use open-tab contents as context, but applying a diff is blocked while the source tab is dirty. The user must save and run a fresh agent proposal so the approved diff does not silently persist unrelated unsaved edits. |
| Post-apply verification | IMPLEMENTED IN SOURCE / LIMITED | Uses the existing static editor diagnostics on updated file content. This is not a Gradle compile, unit-test run, lint or runtime test. |
| Arbitrary AI shell execution | NOT IMPLEMENTED | Provider output is never executed as shell commands. Existing terminal commands remain user-controlled and governed by the existing shell policy. |
| Create/delete/rename through agent patches | NOT IMPLEMENTED | 0.7.0 intentionally supports edits to existing eligible text files only. New-file, delete and rename patches are refused. |
| Embedded local model runtime | NOT IMPLEMENTED | No GGUF downloader, llama.cpp runtime, Vulkan or GPU inference backend is added. Existing configured providers and the existing local endpoint support remain preserved. |

## 2. Focused validation actually performed

The current focused test sources were compiled with Kotlin/JVM and executed through a local reflection runner using lightweight JUnit-compatible annotation/assertion stubs. This exercises the real pure-Kotlin production classes and the focused test methods, but it is **not** the Android Gradle/JUnit task.

**Result: 58 passed, 0 failed.**

The focused suite covers:

- Agent plan transitions, approval gates, cancellation and reopening after checkpoint rewind.
- Parsing a multi-file unified diff, including skipping an unrelated earlier fenced code block.
- Workspace relative paths, duplicate basenames, active-file priority, complete-file context budgets, generated/vendor exclusions and sensitive credential-file exclusion.
- Short and quoted credential redaction, including JSON-style values; ordinary non-credential assignments remain unchanged.
- Unsafe patch path rejection and unified-diff application behavior.
- Checkpoint creation, listing, restore, hash/tamper rejection, unsafe paths and symlink defenses.
- Open-document saved metadata, dirty state and document tabs.
- Existing TextDiff and RepoMap regression tests.

The test command compiled the selected production and test sources with `kotlinc`, then ran `/tmp/nexcode070-focused-tests.jar`. The runner and stubs live outside the source archive and are not shipped as product code.

## 3. Android build and device verification

The full Android build remains **BLOCKED / NOT RUN** in this environment:

- `ANDROID_HOME` and `ANDROID_SDK_ROOT` are not configured in this container.
- The Gradle Wrapper distribution `gradle-9.6.0` could not be downloaded because DNS resolution for `services.gradle.org` failed with `UnknownHostException`.
- Android Gradle unit tests, full Compose compilation, lint, `assembleDebug`, APK SHA-256/install and physical Android device physical-device validation were therefore not completed.

No APK is included or claimed. The 58 focused tests are not a substitute for the missing Android Gradle tasks.

## 4. Safety and behavior boundaries

1. **No autonomous command execution:** the agent can read bounded workspace context and propose patches only; it cannot run model-generated commands.
2. **Human approval before writes:** each file's hunks must be selected and explicitly applied. Discarded proposals are never written.
3. **No implicit save of dirty editor tabs:** applying a proposal is blocked until the dirty source tab is saved and context is regenerated.
4. **No atomic multi-document guarantee:** Android SAF providers do not expose a generic multi-file transaction. A checkpoint is created before writes, preflight checks reduce avoidable partial restores, and errors report actual progress. The user can request rewind from the checkpoint.
5. **Static verification only:** post-apply editor diagnostics do not prove a successful Android build or program correctness.
6. **Provider privacy:** common credential stores are not read into provider context; known secret values are redacted; redacted files cannot be patch targets. Redaction is defense in depth, not a guarantee that every proprietary or novel secret format is recognized.

## 5. Version / publication state

- `app/build.gradle.kts`: `versionName "0.7.0"`, `versionCode 7`.
- `README.md` and `CHANGELOG.md` describe the 0.7.0 agent milestone and validation boundaries.
- No GitHub repository, push, pull request, tag or release was created. Publication remains prohibited until the user explicitly authorizes the 1.0.0 launch.
- 0.8.0 is not included in this source snapshot.
