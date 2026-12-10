# Architecture

NEXCODE Studio is a native Android application built with Kotlin and Jetpack Compose. Its main layers are the Compose interface, a shared `NexcodeViewModel`, and focused components for workspace access, editing, AI providers, terminal sessions, project analysis, and Android tooling.

## Application flow

```text
MainActivity
  └── Compose application (NexcodeApp)
        ├── Project explorer and workspace navigation
        ├── Code editor and preview
        ├── Assistant and AI Control Center
        ├── Terminal, output, and problems panels
        ├── Project map and search
        └── Settings and integrations
              |
              v
        NexcodeViewModel
              |
      +-------+---------+------------------+
      |                 |                  |
WorkspaceRepository  AI/provider layer  TerminalManager
      |                 |                  |
Android SAF        Android Keystore    PTY / shell fallback
                    MCP client/server
                    agent and checkpoints
                    RepoMap
                    Linux/build services
```

## Main components

| Area | Responsibility |
|---|---|
| `ui/` | Compose application shell, navigation, shared UI components, screen state, and user actions. |
| `core/storage/` | SAF workspace access, provider configuration, encrypted credential storage, chat sessions, and file checkpoints. |
| `core/editor/` and `feature/editor/` | Editing behavior, syntax highlighting, autocomplete, find/replace, diagnostics, and preview. |
| `core/ai/` and `core/providers/` | Provider configuration, HTTP requests, streaming responses, context limits, and provider status. |
| `core/agent/` and `core/diff/` | Agent workflow state, proposed patches, review, application, checkpoints, and rewind. |
| `core/mcp/` | MCP protocol, Streamable HTTP transport, tool registry, invocation policy, and audit records. |
| `core/repomap/` | Project structure and symbol indexing used to provide bounded workspace context. |
| `feature/terminal/` | Terminal sessions, PTY integration through JNI, and shell fallback. |
| `feature/shizuku/` | Optional Shizuku connection and explicitly authorized operations. |
| `core/env/` | Android build tooling and Pocket Linux / PRoot integration. |
| `feature/apkinspector/` | Read-only APK metadata and archive inspection. |

## Important design boundaries

### Workspace access

Project files are selected by the user through Android's Storage Access Framework. A SAF `content://` URI is not a normal filesystem path; code that reads or writes project documents should go through `WorkspaceRepository` and respect the capabilities of the selected document provider.

Build and preview tools may need normal filesystem paths. Those workflows use an app-private staging area and must report synchronization conflicts rather than silently overwriting user files.

### AI and credentials

Provider credentials are stored through the Android Keystore-backed vault. UI state and chat history should contain references to credentials, not the credentials themselves.

Only the prompt and workspace context explicitly assembled for a request are sent to the configured AI provider. Requests can leave the device. Secret redaction is best-effort and is not a guarantee that every sensitive value will be detected.

### Agent changes

The agent workflow separates analysis, proposal, review, application, and verification. File changes must remain visible and subject to the approval/checkpoint flow. A tool or protocol response must not be treated as permission to write to the workspace.

The MCP server's `propose_diff` operation validates a proposed diff; it does not apply the patch automatically.

### Terminal and Linux

The terminal executes real processes. The native PTY backend is used when available; a shell fallback is labeled as such. `ShellPolicy` is a best-effort preflight check, not a shell parser or operating-system sandbox.

PRoot provides userspace compatibility. It is not kernel isolation and must not be treated as a security boundary. Shizuku operations require explicit user authorization and should be treated as privileged.

### Build system

The Android Build Engine stages project files and invokes build tools when the required JDK, Android SDK, NDK, CMake, and execution environment are available. A successful Kotlin compile is not proof that native assembly or on-device builds work.

## Current integration limits

- MCP stdio server launching is not available in the 1.0.0 release.
- The ARM64 build environment used for the latest validation attempt could not execute the installed x86-64 CMake binary.
- Physical-device runtime validation is still pending.
- Some integrations depend on external services, permissions, or locally installed toolchains.

For current test results, see [validation-1.0.0.md](validation-1.0.0.md). For security implications, see [SECURITY_MODEL.md](SECURITY_MODEL.md).
