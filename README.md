# NEXCODE Studio

**A mobile-first Android IDE for building and working on software directly from an Android device.**

NEXCODE Studio is built with Kotlin and Jetpack Compose. The 1.0.0 source snapshot brings together a project workspace, code editor, terminal tooling, AI provider controls, and Model Context Protocol (MCP) integration in a focused developer environment.

![NEXCODE Studio](docs/assets/nexcode-promo.jpg)

<sub>The promotional image is illustrative, not a screenshot of the running application.</sub>

## Project snapshot

| Item | Value |
|---|---|
| Version | `1.0.0` |
| Version code | `15` |
| Application ID | `com.x4r.nexcode` |
| Minimum Android | API 26 |
| Target Android | API 36 |
| ABIs configured | `arm64-v8a`, `x86_64` |
| Main stack | Kotlin, Jetpack Compose, Android SDK |

This is a **development source snapshot**, not a production release. The available APK is a debug build; no production-signed release APK or production signing key is included. Physical-device validation is still pending. See [`docs/validation-1.0.0.md`](docs/validation-1.0.0.md) and [`NEXCODE-1.0.0-RELEASE-NOTES.md`](NEXCODE-1.0.0-RELEASE-NOTES.md) for the reported validation and known limitations.

## Included capabilities

- **Workspace and editor:** Android Storage Access Framework folder access, project tree, multi-document editing, syntax highlighting, search, undo/redo, and save-state handling.
- **Terminal and build tooling:** process-based terminal features, Pocket Linux/PRoot integration, Android build tooling, and optional Shizuku integration.
- **AI Control Center:** provider configuration, model/context preferences, and transparent status for capabilities that are not implemented or connected.
- **MCP:** Streamable HTTP client support and an opt-in loopback server. The 1.0.0 embedded server exposes workspace read tools and `propose_diff`; it does not apply proposed patches.
- **Project analysis:** repository map and workspace-aware context features.

See [`CHANGELOG.md`](CHANGELOG.md), [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md), and the versioned specifications in `docs/` for implementation details.

## Important security boundaries

NEXCODE is a local IDE, not a security sandbox. In particular:

- **Building a project executes its build scripts.** Treat untrusted projects as executable code.
- The terminal's `ShellPolicy` is a best-effort preflight check, not a complete shell parser or containment boundary.
- Pocket Linux uses PRoot for compatibility; PRoot is not a kernel security boundary.
- When a user configures and invokes an external AI provider, prompts and selected workspace context may be transmitted to that provider.
- MCP server access is loopback-only in this snapshot and requires explicit opt-in.

Read [`SECURITY.md`](SECURITY.md) and [`docs/SECURITY_MODEL.md`](docs/SECURITY_MODEL.md) before using the app with untrusted projects or private data.

## Build

The project uses the Gradle wrapper. The current build configuration expects a JDK 17 toolchain, Android SDK platform 36, NDK `27.2.12479018`, and CMake `3.22.1`.

```bash
./gradlew testDebugUnitTest
./gradlew lintDebug
./gradlew assembleDebug
```

See [`docs/BUILD_GUIDE.md`](docs/BUILD_GUIDE.md) for setup details. A release build requires a signing configuration stored outside the repository; never commit signing keys or passwords.

## License

NEXCODE Studio's original source code and project assets are proprietary and **All Rights Reserved**. No general permission to copy, modify, redistribute, sublicense, or commercially use the project is granted. See [`LICENSE`](LICENSE).

Third-party components and adapted code remain subject to their own license terms. Their notices are listed in [`docs/THIRD_PARTY_NOTICES.md`](docs/THIRD_PARTY_NOTICES.md); the proprietary notice does not override those separate terms.

## Contributions and security reports

Please read [`CONTRIBUTING.md`](CONTRIBUTING.md) before proposing changes. Do not include API keys, signing material, private source files, or personal data in public issues. See [`SECURITY.md`](SECURITY.md) for the current reporting guidance.
