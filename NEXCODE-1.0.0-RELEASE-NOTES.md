# NEXCODE Studio 1.0.0 — Release notes

**Status: development snapshot. No production release is published by this document.**

## Highlights

- AI Control Center with provider management, model/context settings, capability status, effort settings, and an honest skills/plugins inventory.
- MCP Streamable HTTP client and opt-in loopback MCP server.
- Workspace and editor refinements, terminal integration, project analysis, and the NEXCODE V2 visual direction.
- The embedded MCP server exposes workspace read operations and `propose_diff`; proposed changes are not applied automatically.

## Build and validation status

The source snapshot records `versionName=1.0.0` and `versionCode=15`. The accompanying validation report records the test, lint, and debug-build results reported by the development process. See [docs/validation-1.0.0.md](docs/validation-1.0.0.md) for exact details.

The available APK is a **debug APK**. There is no production signing key or production-signed APK in this package. Physical-device validation remains pending.

## Important limitations

- MCP stdio server launching is not enabled in this build; the client reports it as unsupported.
- The embedded MCP server is loopback-only and requires explicit opt-in.
- `propose_diff` validates a diff but does not apply it.
- Shell policy checks are best-effort, not a shell parser or sandbox.
- Pocket Linux/PRoot is not a security boundary.
- Building untrusted projects executes their build scripts.
- AI prompts and selected workspace context may be sent to the provider selected by the user.

See [SECURITY.md](SECURITY.md), [docs/SECURITY_MODEL.md](docs/SECURITY_MODEL.md), and [CHANGELOG.md](CHANGELOG.md).
