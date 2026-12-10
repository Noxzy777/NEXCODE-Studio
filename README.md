<p align="center">
  <img src="assets/branding/repository-banner.svg" alt="NEXCODE Studio — Code. Build. Run." width="100%" />
</p>

<p align="center"><strong>A focused Android development workspace.</strong><br/>Code · Build · Run — directly on Android.</p>

<p align="center">
  <img src="https://img.shields.io/badge/platform-Android-3DDC84?style=flat-square&logo=android&logoColor=white" alt="Android"/>
  <img src="https://img.shields.io/badge/language-Kotlin-8FAF8A?style=flat-square&logo=kotlin&logoColor=white" alt="Kotlin"/>
  <img src="https://img.shields.io/badge/UI-Jetpack%20Compose-8FAF8A?style=flat-square&logo=jetpackcompose&logoColor=white" alt="Jetpack Compose"/>
  <img src="https://img.shields.io/badge/license-Proprietary-lightgrey?style=flat-square" alt="Proprietary license"/>
</p>

---

## About

NEXCODE Studio is a mobile-first Android IDE designed for opening, editing, building, and working with software projects directly from an Android device. The project is built with Kotlin and Jetpack Compose.

> **Version 1.0.0 status:** development source snapshot, not a production release. The available APK is a debug build; no production-signed APK or production signing key is included. Physical-device validation remains a release gate.

## Project focus

- Workspace and multi-file code editing.
- Terminal and on-device Android build tooling.
- AI provider configuration and workspace-aware assistance.
- Model Context Protocol (MCP) client and opt-in local server.
- Linux-oriented development environment integrations.

The exact implementation status and limitations must be checked against the full source snapshot and validation report before treating any feature as production-ready.

## Visual identity

NEXCODE uses a restrained **off-black + sage + emerald** visual system. Its workspace concept follows the creator-provided arrangement **WORKSPACE → CODE → AGENT**. The repository banner and SVG icon pack are original documentation assets designed to match that direction.

- [Design inspirations and asset credits](docs/DESIGN_INSPIRATIONS.md)
- [Asset catalog](assets/README.md)
- [SVG icon set](assets/icons/README.md)

Promotional artwork and concept illustrations must be labelled as such; they are not application screenshots.

## Repository status

The repository currently contains its publication documentation and visual identity assets. The full Android source tree from the 1.0.0 source package has **not yet been committed to main**. Until that synchronization is complete, this repository should not be treated as a complete, buildable source checkout.

## License

NEXCODE Studio's original source code and original project assets are proprietary and **All Rights Reserved**. No general permission to copy, modify, redistribute, sublicense, or commercially use the project is granted. See [LICENSE](LICENSE).

Third-party components and adapted code remain subject to their own license terms. The proprietary notice does not override those separate terms; see [third-party notices](docs/THIRD_PARTY_NOTICES.md).

## Contributions & security reports

Do not include API keys, signing material, private source files, or personal data in public issues. See [SECURITY.md](SECURITY.md) for reporting guidance.
