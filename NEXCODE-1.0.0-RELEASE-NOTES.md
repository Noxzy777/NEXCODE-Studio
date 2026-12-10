# NEXCODE Studio 1.0.0

**The first public release · December 10, 2026**

NEXCODE Studio is a native Android workspace for developers who want to work with project files directly on a phone. The 1.0.0 release brings together a project explorer, code editor, terminal tools, optional AI assistance, MCP connectivity, and Android-focused utilities.

The goal is to make Android a more useful place to inspect and edit code, understand a project, and carry out development tasks when a desktop is not available. NEXCODE is still early in that direction; this release is a starting point, not a claim that every workflow is complete.

## What is in this release

- **Workspace:** open and manage project folders through Android's Storage Access Framework.
- **Editor:** multi-file tabs, syntax highlighting, search and replace, undo/redo, autocomplete, and diagnostics.
- **AI Control Center:** configure supported providers, adjust context settings, test connections, and review provider availability.
- **Code assistance:** project context, RepoMap, proposed diffs, approval steps, and checkpoints.
- **Terminal:** native PTY support when available, with a labeled shell fallback.
- **Linux and Android tools:** Pocket Linux / PRoot integration, Android Build Engine components, Shizuku integration, and APK Inspector.
- **MCP:** Streamable HTTP client and an optional local loopback server.

## Downloads

- [NEXCODE-1.0.0-DEBUG.apk](https://github.com/Noxzy777/NEXCODE-Studio/releases/download/v1.0.0/NEXCODE-1.0.0-DEBUG.apk)
- [Source code (ZIP)](https://github.com/Noxzy777/NEXCODE-Studio/archive/refs/tags/v1.0.0.zip)
- [Source code (tar.gz)](https://github.com/Noxzy777/NEXCODE-Studio/archive/refs/tags/v1.0.0.tar.gz)
- [SHA256SUMS.txt](https://github.com/Noxzy777/NEXCODE-Studio/blob/main/SHA256SUMS.txt)
- [GitHub Release page](https://github.com/Noxzy777/NEXCODE-Studio/releases/tag/v1.0.0)
- [Project inspirations and acknowledgements](https://github.com/Noxzy777/NEXCODE-Studio#project-inspirations-and-acknowledgements)

## Before installing

The APK is a **DEBUG build** intended for testing. It is not a production-signed distribution. The package is `com.x4r.nexcode`, versionName `1.0.0`, versionCode `15`.

Not every feature has been verified on a physical device. The Android build environment used for the latest validation attempt could not complete native APK assembly on ARM64, and three unit tests failed while three were skipped. The already-built DEBUG APK was found separately, validated, and attached to this release. Initial hands-on testing has been completed on a physical Android device; broader device compatibility remains to be established. See [the technical verification report](docs/validation-1.0.0.md) for the details.

## Known limitations

- MCP stdio server launching is not available in this release.
- The embedded MCP server is opt-in and loopback-only.
- The MCP `propose_diff` operation validates a proposed diff; it does not apply it automatically.
- ShellPolicy is a best-effort command preflight, not a shell parser or operating-system sandbox.
- PRoot is a userspace compatibility layer, not a security boundary.
- Building an untrusted project executes that project's build scripts.
- AI prompts and the workspace context selected for a request are sent to the configured provider.

## What comes next

The next work is focused on reliability before adding more surface area: fixing the failing tests, making the native build toolchain work in the supported environments, validating the app on physical devices, improving terminal and workspace behavior, and tightening the AI/MCP workflows. A production-signed build will follow when the signing and release process is ready.

There are no promised delivery dates. Progress will be recorded in the roadmap and in future tagged releases.
