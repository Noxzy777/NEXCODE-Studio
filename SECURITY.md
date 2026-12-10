# Security policy

NEXCODE Studio is an Android IDE with local execution tooling. It is not a security sandbox.

## Important boundaries

- Building or opening an untrusted software project can execute project-controlled code, including Gradle build scripts. Treat unknown projects as executable code.
- The terminal's ShellPolicy checks are best-effort preflight checks. They are not a complete shell parser or containment boundary.
- Pocket Linux uses PRoot for compatibility. PRoot is not a kernel security boundary and does not guarantee isolation from the Android host.
- Shizuku operations may run with privileges broader than the app's normal UID. Treat privileged actions with care.
- When an external AI provider is configured and invoked, prompts and selected workspace context may be transmitted to that provider.
- API keys, signing keys, keystores, passwords, and private project files must never be posted in public issues or pull requests.

Read the security model and validation notes in the full source package before relying on a control for a security-sensitive workflow.

## Reporting a security issue

Do not publish exploit details, credentials, private source, or personal data in a public issue. A dedicated private security contact has not been established in this repository yet. Until one is available, do not assume that a public issue or discussion is a secure reporting channel.

When reporting a non-sensitive reproducible bug, include the app version, Android version, expected behavior, observed behavior, and a minimal sanitized reproduction.
