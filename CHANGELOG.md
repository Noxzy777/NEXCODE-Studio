# Changelog

This file records versions that have been published as GitHub releases. Internal development snapshots, candidates, and unfinished milestones are not listed as released versions.

## [1.0.0] — 2026-12-10

First public release of NEXCODE Studio.

### Included
- Android project workspace based on the Storage Access Framework.
- Multi-file code editor with syntax highlighting, search, undo/redo, and diagnostics.
- AI Control Center with configuration for OpenAI, Anthropic, OpenAI-compatible providers, and Ollama.
- Workspace-aware assistance, RepoMap, reviewable code-change proposals, and checkpoints.
- Integrated terminal, PTY support with a shell fallback, and Shizuku integration.
- Pocket Linux / PRoot and Android build-tooling components.
- APK Inspector.
- MCP Streamable HTTP client and optional loopback server.

### Distribution
- DEBUG APK for testing.
- Complete source-code archive.
- SHA-256 checksums for the published artifacts.

### Known limitations
- The distributed APK is a DEBUG build, not a production-signed APK.
- Physical-device validation is still pending.
- MCP stdio server launching is not available.
- Some terminal, Linux, and build workflows depend on device capabilities and a compatible local toolchain.
- Shell policy checks are best-effort; they are not a sandbox.

Previous 0.x numbers describe internal development snapshots, not separate public GitHub releases.
