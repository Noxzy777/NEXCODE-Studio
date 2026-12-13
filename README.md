# NEXCODE Studio

![NEXCODE Studio](assets/branding/repository-banner.svg)

*Real in-app screenshots will be added after physical-device validation.*

NEXCODE Studio is a native Android workspace for working with software projects from a phone. It brings project files, code editing, terminal access, AI provider connections, MCP tools, and Android-focused development utilities into one app.

The idea is straightforward: make it more practical to inspect, edit, and work on real code projects while away from a desktop. NEXCODE is being built as a mobile development environment with its own workflow—not as a claim that every desktop IDE feature is already available on Android.

**Official website:** [NEXCODE Studio](https://noxzy777.github.io/NEXCODE-Studio/)

> **Current version:** [1.0.0](https://github.com/Noxzy777/NEXCODE-Studio/releases/tag/v1.0.0) · **Android:** 8.0+ (API 26) · **Source:** public for inspection and security audits · **Rights:** All Rights Reserved


> **Official download & safety notice**
>
> NEXCODE Studio is free to download and use. The project does **not** sell activation keys, unlock codes, subscriptions, paid downloads, or paid updates. Do not send money or Pix to anyone claiming to sell, activate, or unlock an official copy of NEXCODE.
>
> Download the APK only from the [official GitHub Releases page](https://github.com/Noxzy777/NEXCODE-Studio/releases). Reuploads, mirrors, direct messages, and modified APKs are not verified by the project. The optional AI providers you connect may charge separately under their own plans and billing terms; those charges are not payments to NEXCODE.
>
> The published 1.0.0 APK is a **DEBUG build**, not a production-signed build. Its SHA-256 is published in [SHA256SUMS.txt](SHA256SUMS.txt). Matching the hash confirms file identity/integrity against the published value; it is **not** a malware scan or a security certification. Read the [security and authenticity guide](docs/SECURITY_AND_AUTHENTICITY.md) before installing or using untrusted projects.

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
- [SHA-256 checksums](https://github.com/Noxzy777/NEXCODE-Studio/blob/main/SHA256SUMS.txt)
- [Release notes and all assets](https://github.com/Noxzy777/NEXCODE-Studio/releases/tag/v1.0.0)

The APK identifies itself as package `com.x4r.nexcode`, version `1.0.0` (versionCode `15`). A production-signed APK is not available yet.

## Current state

Version 1.0.0 is the first public milestone, not the end of development. The source includes the features described above, but some workflows still depend on the device, external services, installed Android build tools, and further physical-device testing.

Known gaps include the current ARM64 build-toolchain issue, three failing unit tests in the reported 1.0.0 test run, limited cross-device validation, and the lack of a production-signed APK. Initial hands-on testing has been completed on a physical Android device; broader compatibility across manufacturers, Android versions, screen sizes, and hardware configurations has not yet been established. The [engineering verification report](docs/validation-1.0.0.md) records the exact results; the [roadmap](docs/ROADMAP.md) lists the next priorities.

## Build from source

NEXCODE is an Android project built with Kotlin, Jetpack Compose, Gradle, and a small native C++ PTY component.

Start with the [build guide](docs/BUILD_GUIDE.md). It lists the pinned toolchain versions and the commands used to compile, test, lint, and assemble the app. A successful Kotlin compile does not by itself mean the native build or device runtime has been verified.

## Project inspirations and acknowledgements

NEXCODE is an independent project shaped by ideas from established developer tools and coding-agent projects. These references influenced different parts of the product; they do not imply partnership, sponsorship, or endorsement.

### AI coding agents and workflows
- [Hermes Agent](https://github.com/NousResearch/hermes-agent) — a reference for tool-using agent workflows, task orchestration, and extensible agent capabilities.
- [Claude Code](https://docs.anthropic.com/en/docs/claude-code/overview) — a reference for agent-assisted software development, repository context, and iterative code changes.
- [OpenAI Codex](https://github.com/openai/codex) — a reference for coding-agent workflows and tool-assisted work across real projects.

### Android terminal and technical foundation
- [Termux](https://github.com/termux/termux-app) — a reference for terminal and Linux command-line workflows on Android, including the package ecosystem relevant to Pocket Linux.
- [AndroidHarness](https://github.com/Sanuu7/AndroidHarness) — selected source components and implementation patterns were adapted for NEXCODE under the upstream MIT license. Attribution and license details are recorded in [Third-party notices](docs/THIRD_PARTY_NOTICES.md).

### IDEs and code editors
- [Visual Studio](https://visualstudio.microsoft.com/) — a reference for the full IDE model and integrated development tooling.
- [Visual Studio Code](https://code.visualstudio.com/) — a reference for editor-centered workspaces, project exploration, integrated terminal workflows, and extensibility.
- [Cursor](https://cursor.com/) — a reference for AI-assisted editing and contextual coding workflows.

These projects influenced NEXCODE in different ways and to different degrees. Except for the explicitly identified AndroidHarness source adaptation, this acknowledgement does not claim that NEXCODE contains code from these projects. All product names and trademarks belong to their respective owners.

## Documentation

- [Architecture](docs/ARCHITECTURE.md)
- [Build guide](docs/BUILD_GUIDE.md)
- [Testing and verification](docs/TESTING.md)
- [Security model](docs/SECURITY_MODEL.md)
- [MCP architecture](docs/mcp-architecture-1.0.0.md)
- [MCP setup with Codex](docs/mcp-codex-setup-1.0.0.md)
- [Roadmap](docs/ROADMAP.md)
- [Third-party notices](docs/THIRD_PARTY_NOTICES.md)
- [Release history](CHANGELOG.md)

## Feedback

Found a bug or have an idea? Open an [issue](https://github.com/Noxzy777/NEXCODE-Studio/issues) with the device model, Android version, steps to reproduce, and relevant logs. Please remove API keys, tokens, personal files, and other private data before sharing logs.

## Source transparency, audit, and reuse

The NEXCODE source repository is **publicly available so developers and security reviewers can read, inspect, analyze, and audit the code**, including checking how the app works and reporting potential vulnerabilities. This is source transparency for review and security research.

A clarification about terminology: the project may be described informally as having **open source code for inspection**, but it is not distributed under an OSI-approved Open Source license. In the formal licensing sense, “open source” grants rights to reuse and redistribute code; the current project terms do not grant those rights automatically.

The original NEXCODE code, documentation, logo, brand identity, illustrations, screenshots, UI assets, and other original project materials remain protected by **All Rights Reserved**. Reading or auditing them does not grant permission to copy them into another project, modify or adapt them, redistribute them, publish derivative works, or present them as your own. Such reuse requires prior express written permission from the rights holder.

This restriction does not cancel or replace licenses of third-party components. Those components remain governed by their own licenses. See [LICENSE](LICENSE) and [Third-party notices](docs/THIRD_PARTY_NOTICES.md).
