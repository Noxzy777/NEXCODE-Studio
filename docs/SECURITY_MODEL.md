# Security model — current implementation

## Data access

- No `MANAGE_EXTERNAL_STORAGE` or broad shared-storage permission is requested.
- The user explicitly selects a workspace through Android Storage Access Framework (SAF). Persisted URI permissions are checked before access.
- The app stages workspace copies under app-private files/cache directories for build, preview and Pocket Linux workflows. Staging now validates its destination, rejects symlinked path components and aborts on duplicate child names.
- SAF writes use provider APIs and compare SHA-256 snapshots for optimistic conflict detection. This is not an atomic compare-and-swap operation; a race remains between verification and provider write.

## Process and terminal model

- The terminal starts real processes. Interactive shell commands and user-provided scripts are not safely containable by a static text policy.
- `ShellPolicy` checks known path/command patterns and rejects several unsupported shell expansions, but it is only a best-effort preflight guard. It is not a complete shell grammar, a sandbox, or a substitute for OS isolation.
- Android's per-UID app sandbox and SELinux are the actual boundaries for ordinary app processes.
- PRoot provides userspace path/identity emulation for Linux compatibility; it is not kernel isolation and must not be treated as protection against hostile code.
- Shizuku commands may run with the shell identity. Treat them as privileged operations; never rely solely on `ShellPolicy` for authorization.

## AI and credentials

- Configured AI providers receive prompts and the context explicitly assembled by NEXCODE when the user sends a request. The app cannot promise that provider-side data is not retained.
- Provider API keys are stored using Android Keystore-backed encryption. Secret redaction is best-effort and does not guarantee detection of every credential format.
- Network I/O is dispatched to `Dispatchers.IO`, connections are closed after streaming, cancellation is checked while reading, and error/test output is redacted before display.

## Archive and file handling

- APK/SDK/package archives use bounded entry/size checks and path validation. Archive extractors must reject traversal and unsafe link entries.
- File checkpoint snapshots use normalized relative paths, no-follow checks and SHA-256 verification.
- Build/staging directories are app-private and have explicit size/depth/entry limits.

## Known limitations

- Static command checking cannot fully model shell quoting, aliases, functions, arbitrary interpreters, scripts, environment behavior, filesystem races or command-specific side effects.
- PRoot is not a security sandbox.
- SAF providers do not offer a universal atomic write contract.
- Secret redaction is heuristic.
- APK build and physical-device runtime validation remain incomplete until a compatible ARM64 CMake/NDK build environment is available.
