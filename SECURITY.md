# Security policy

NEXCODE Studio is an Android development workspace with a terminal, project build tools, optional AI providers, and local integrations. Opening a project or running its build scripts can execute code. Treat projects and commands from sources you do not trust with care.

## Official download and payment safety

NEXCODE Studio is free to download and use. The project does not request payment for downloads, activation, unlock codes, subscriptions, or updates. A request for Pix, a paid activation key, or payment to obtain an official copy is not an authorized NEXCODE payment channel.

Use only the APK attached to the [official GitHub Releases page](https://github.com/Noxzy777/NEXCODE-Studio/releases). Do not rely on APKs sent privately, reuploaded to file hosts, or modified by third parties.

Optional AI providers are separate services. Their own subscriptions, API usage charges, quotas, and data policies may apply when you configure them; those are not NEXCODE charges.

The currently published 1.0.0 APK is a DEBUG build, not a production-signed release. Compare its SHA-256 with [SHA256SUMS.txt](SHA256SUMS.txt). A matching hash helps confirm that the file matches the published artifact; it does not prove that the app is free of vulnerabilities or malware. No security certification is claimed.

See [the security and authenticity guide](docs/SECURITY_AND_AUTHENTICITY.md) for practical checks and the [security model](docs/SECURITY_MODEL.md) for implementation boundaries.

## Public source inspection and protected materials

The repository is public so developers and security reviewers can read,
inspect, analyze, and audit the source code and report potential issues.
This public visibility is intended to support transparency and independent
review.

Permission to inspect the source does not grant permission to copy, reuse,
incorporate, modify, adapt, or redistribute NEXCODE's original code,
documentation, name, logo, artwork, screenshots, UI assets, or other original
Project Materials. Such reuse requires prior express written permission.
Third-party components remain subject to their own licenses. See [LICENSE](LICENSE).

## Reporting a vulnerability

Please do not post API keys, passwords, signing keys, private source code, personal information, or full exploit details in a public issue.

If GitHub's private vulnerability reporting is enabled for this repository, use that channel. If it is not available, open a minimal issue asking for a private way to contact the maintainer; do not include sensitive details in the issue.

Include the affected NEXCODE version, Android version, device model, and a concise description of the security impact. Share reproduction steps only through a private channel.

## Security boundaries

- **Workspace access:** NEXCODE uses Android's Storage Access Framework. The user chooses the project folder and grants access to it.
- **Credentials:** configured provider keys are stored through an Android Keystore-backed encrypted vault. Secret redaction is heuristic and cannot guarantee that every sensitive value will be detected.
- **AI providers:** when the user sends a request, its prompt and selected workspace context may be transmitted to the configured provider. NEXCODE does not control that provider's retention or processing policies.
- **Terminal and builds:** terminal commands and project build scripts execute code. The Build Engine is not a sandbox.
- **ShellPolicy:** command checks are best-effort preflight checks. They are not a complete shell parser and do not replace Android's operating-system security boundaries.
- **Pocket Linux / PRoot:** PRoot provides userspace compatibility; it is not kernel isolation or a security boundary.
- **Shizuku:** operations that use Shizuku can have access beyond the app's normal permissions. Review and authorize each operation deliberately.
- **MCP:** the built-in server is opt-in and loopback-only. Treat connected tools and their input as untrusted unless you have reviewed them.

See [docs/SECURITY_MODEL.md](docs/SECURITY_MODEL.md) for the current implementation boundaries and known limitations.

## Release status

The public 1.0.0 download is a DEBUG APK, not a production-signed build. The app has not completed physical-device validation across supported Android devices. Do not treat the current release as security-certified or as a safe sandbox for untrusted code.
