# NEXCODE Studio

![NEXCODE Studio](assets/branding/repository-banner.svg)

*Real in-app screenshots will be added after physical-device validation.*

NEXCODE Studio is a native Android workspace for working with software projects from a phone. It brings project files, code editing, terminal access, AI provider connections, MCP tools, and Android-focused development utilities into one app.

The idea is straightforward: make it more practical to inspect, edit, and work on real code projects while away from a desktop. NEXCODE is being built as a mobile development environment with its own workflow—not as a claim that every desktop IDE feature is already available on Android.

> **Current version:** [1.0.0](https://github.com/Noxzy777/NEXCODE-Studio/releases/tag/v1.0.0) · **Android:** 8.0+ (API 26) · **License:** All Rights Reserved

## What NEXCODE is for

NEXCODE is aimed at developers who want to manage and edit project folders directly on Android, use a terminal when a task calls for it, connect their preferred AI service, and keep proposed code changes reviewable before they are applied.

The longer-term direction is a dependable mobile development workspace: a useful editor and project explorer, a terminal and Linux environment where the device supports them, optional AI assistance, and a build workflow that explains its requirements instead of hiding them.

## What is included

### Projects and files
- Open a project folder through Android's Storage Access Framework.
- Browse folders and files, create and manage supported items, and keep access to the selected workspace across launches.
- Search project names and text content.
- Detect external file changes before saving, where the document provider allows it.

### Code editor
- Multi-file tabs, save-state indicators, undo and redo.
- Syntax highlighting for Kotlin, Java, Gradle, XML, JSON, Markdown, and shell.
- Find and replace, go-to-line, autocomplete, and basic diagnostics.
- Diff and preview tools for supported content.

### AI-assisted development
- Configure OpenAI, Anthropic, OpenAI-compatible endpoints (including services such as Groq), or an external Ollama server.
- Control how much workspace context is included in requests.
- Inspect project structure through RepoMap.
- Review proposed code changes through an approval-oriented workflow with checkpoints.

AI use is optional. NEXCODE does not generate a pretend answer when no provider is configured. When a request is sent, the prompt and the context selected by the app are transmitted to the provider you configured.

### Terminal and Linux environment
- Integrated terminal with a native PTY backend when available and a clearly identified shell fallback otherwise.
- Pocket Linux / PRoot integration for supported workflows.
- Shizuku integration for actions that require the user's explicit authorization.

PRoot is not a security boundary, and terminal commands or project build scripts can execute code. See the [security model](docs/SECURITY_MODEL.md) before using untrusted projects.

### Android development tools
- Android Build Engine for project build workflows when a compatible toolchain is available.
- APK Inspector for metadata and archive inspection.
- MCP Streamable HTTP client and an optional loopback MCP server.

The built-in MCP server is local and opt-in. MCP stdio server launching is not available in this release. The server's `propose_diff` operation validates a proposed diff; it does not silently apply it.

## Download NEXCODE 1.0.0

The first public release is available on GitHub:

- **[Download the DEBUG APK](https://github.com/Noxzy777/NEXCODE-Studio/releases/download/v1.0.0/NEXCODE-1.0.0-DEBUG.apk)** — for testing; not a production-signed build.
- [Source code (ZIP)](https://github.com/Noxzy777/NEXCODE-Studio/archive/refs/tags/v1.0.0.zip)
- [Source code (tar.gz)](https://github.com/Noxzy777/NEXCODE-Studio/archive/refs/tags/v1.0.0.tar.gz)
- [SHA-256 checksums](https://github.com/Noxzy777/NEXCODE-Studio/releases/download/v1.0.0/SHA256SUMS.txt)
- [Release notes and all assets](https://github.com/Noxzy777/NEXCODE-Studio/releases/tag/v1.0.0)

The APK identifies itself as package `com.x4r.nexcode`, version `1.0.0` (versionCode `15`). A production-signed APK is not available yet.

## Current state

Version 1.0.0 is the first public milestone, not the end of development. The source includes the features described above, but some workflows still depend on the device, external services, installed Android build tools, and further physical-device testing.

Known gaps include the current ARM64 build-toolchain issue, three failing unit tests in the reported 1.0.0 test run, limited cross-device validation, and the lack of a production-signed APK. Initial hands-on testing has been completed on a physical Android device; broader compatibility across manufacturers, Android versions, screen sizes, and hardware configurations has not yet been established. The [engineering verification report](docs/validation-1.0.0.md) records the exact results; the [roadmap](docs/ROADMAP.md) lists the next priorities.

## Build from source

NEXCODE is an Android project built with Kotlin, Jetpack Compose, Gradle, and a small native C++ PTY component.

Start with the [build guide](docs/BUILD_GUIDE.md). It lists the pinned toolchain versions and the commands used to compile, test, lint, and assemble the app. A successful Kotlin compile does not by itself mean the native build or device runtime has been verified.

## Documentation

- [Architecture](docs/ARCHITECTURE.md)
- [Build guide](docs/BUILD_GUIDE.md)
- [Testing and verification](docs/TESTING.md)
- [Security model](docs/SECURITY_MODEL.md)
- [MCP architecture](docs/mcp-architecture-1.0.0.md)
- [MCP setup with Codex](docs/mcp-codex-setup-1.0.0.md)
- [Design inspirations and visual credits](docs/DESIGN_INSPIRATIONS.md)
- [Roadmap](docs/ROADMAP.md)
- [Third-party notices](docs/THIRD_PARTY_NOTICES.md)
- [Release history](CHANGELOG.md)

## Feedback

Found a bug or have an idea? Open an [issue](https://github.com/Noxzy777/NEXCODE-Studio/issues) with the device model, Android version, steps to reproduce, and relevant logs. Please remove API keys, tokens, personal files, and other private data before sharing logs.

## License

The source code is publicly visible, but NEXCODE Studio is **not currently released under an open-source license**. The project is marked **All Rights Reserved**. Viewing the repository does not grant permission to copy, redistribute, modify, or commercially use the code. See [LICENSE](LICENSE) for the terms.
