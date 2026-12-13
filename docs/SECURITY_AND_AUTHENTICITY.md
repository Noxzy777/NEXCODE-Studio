# Security, authenticity, and safe use

This page explains how to identify official NEXCODE Studio downloads and understand the project's current security boundaries. It is not a security certification or a promise that every device, project, provider, or workflow is risk-free.

## 1. Official project locations

- **Official repository:** https://github.com/Noxzy777/NEXCODE-Studio
- **Official releases and APK downloads:** https://github.com/Noxzy777/NEXCODE-Studio/releases
- **Official issue tracker:** https://github.com/Noxzy777/NEXCODE-Studio/issues

Treat these GitHub pages as the authoritative locations for project releases, checksums, release notes, and public support. Do not trust an APK merely because its filename, icon, screenshots, or package name resembles NEXCODE.

Do not install APKs received through unsolicited messages, unofficial mirrors, file-sharing links, or third-party pages claiming to be an authorized reseller. The project does not designate paid resellers or third-party activation services.

## 2. No NEXCODE download or activation payments

NEXCODE Studio is free to download and use. The project does not charge for downloads, activation, unlocking, subscriptions, or updates. The project does not ask users to send Pix or pay an individual to receive an official APK.

Optional AI providers are external services. When you configure one, that provider may have its own paid plans, usage-based charges, quotas, or billing terms. Those arrangements are between the user and the provider, not payments to the NEXCODE project. Check the provider's own terms before enabling paid usage.

## 3. Verify the published APK

The official 1.0.0 release currently provides a DEBUG APK, not a production-signed APK.

1. Download the APK from the [official v1.0.0 release](https://github.com/Noxzy777/NEXCODE-Studio/releases/tag/v1.0.0).
2. Read the published [SHA256SUMS.txt](https://github.com/Noxzy777/NEXCODE-Studio/blob/main/SHA256SUMS.txt).
3. Calculate the SHA-256 hash of the APK you downloaded.
4. Compare the full hash character-for-character with the published value. Do not install the file if it differs; delete it and download the release again from the official page.

Published 1.0.0 DEBUG APK SHA-256:

`11a2f0b098c56c9ffa44147cb6ba272642f52e64ec0a5fd93085c97639766e55`

A matching SHA-256 is an integrity check: it indicates that your file matches the published file fingerprint. It does not establish that the APK is vulnerability-free, malware-free, or security-certified. A DEBUG build is not the same as a production-signed build.

Only link an independent antivirus scan report after the exact APK has actually been scanned and the report's file hash has been checked against the release asset. Do not use a generic badge, an unrelated scan, or an unverified report as proof of safety.

## 4. Understand what the app can access and execute

- **Workspace folders:** the user selects a folder through Android's Storage Access Framework and grants access to it.
- **Terminal and build scripts:** terminal commands and project build scripts execute code with the permissions available to the app. Do not run commands or build projects from sources you do not trust.
- **PRoot / Pocket Linux:** PRoot provides userspace compatibility; it is not a kernel security boundary or a sandbox.
- **ShellPolicy:** command checks are best-effort preflight checks. They are not a complete shell parser and cannot guarantee that every harmful command is blocked.
- **Shizuku:** operations using Shizuku may run with elevated shell identity. Review each requested action and grant only access you understand.
- **AI providers:** when you send a prompt, the prompt and the workspace context selected by the app are transmitted to the provider you configured. NEXCODE cannot control that provider's retention, processing, or privacy practices.
- **API keys:** configured provider credentials are stored with Android Keystore-backed encryption. Secret redaction is heuristic; never paste credentials into public issues, screenshots, or logs.
- **MCP tools:** the built-in server is opt-in and loopback-only. Review connected tools and their permissions before use.

For the exact current implementation and known limitations, see [SECURITY_MODEL.md](SECURITY_MODEL.md).

## 5. Reporting a security issue

Do not publish API keys, passwords, signing keys, personal data, private project files, or a full exploit in a public issue.

If GitHub's private vulnerability reporting is enabled, use it. Otherwise, open a minimal issue asking for a private contact method and omit sensitive details. Include the NEXCODE version, Android version, device model, and concise impact description. See [SECURITY.md](../SECURITY.md).

## 6. Public source inspection and protected materials

The repository is public so developers and security reviewers can read, inspect, analyze, and audit the source, including checking implementation details and reporting possible vulnerabilities.

The phrase “open source for inspection” may be used informally to describe this transparency goal. However, it is important to distinguish public source access from a formal OSI-approved Open Source license: the current terms allow inspection and security review, but do not grant general rights to reuse or redistribute original NEXCODE materials.

NEXCODE's original code, documentation, name, logo, brand identity, illustrations, screenshots, UI graphics, and other original project assets are protected by **All Rights Reserved**. Do not copy them into another project, modify or adapt them, redistribute them, or publish derivative works without the rights holder's prior express written permission.

Third-party components remain governed by their own licenses. See [LICENSE](../LICENSE) and [Third-party notices](THIRD_PARTY_NOTICES.md).

## 7. Reported support and updates

Use the [official GitHub issue tracker](https://github.com/Noxzy777/NEXCODE-Studio/issues) for bug reports and suggestions. Never include secrets or private project data in a public report. Official release announcements and downloads are published through the repository's GitHub Releases page.
