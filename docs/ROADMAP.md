# Roadmap

NEXCODE Studio is being developed toward a more dependable Android-first workspace for software projects. The order below reflects current priorities, not promised delivery dates or assigned release numbers.

## Current priorities

### 1. Make builds repeatable
- Resolve the native CMake/toolchain problem on ARM64 build hosts.
- Make the required JDK, Android SDK, NDK, and CMake setup easier to detect and explain.
- Verify that a clean checkout can produce the same debug artifact.

### 2. Improve reliability
- Investigate and fix the three failing unit tests reported for 1.0.0.
- Expand regression coverage around workspace permissions, shell policy, Shizuku, and native terminal behavior.
- Keep errors, unsupported operations, and fallback modes visible to the user.

### 3. Validate on real devices
- Complete installation and runtime testing on the target dispositivo Android físico.
- Test storage providers, keyboard/insets, compact layouts, terminal sessions, and permission changes.
- Record which features work on which Android/device combinations.

### 4. Refine the development workflow
- Improve editor navigation and large-project responsiveness.
- Make terminal sessions and process cancellation more predictable.
- Improve Android SDK/build-tool detection and actionable build errors.
- Continue refining project context, diff review, checkpoints, and agent approval steps.

### 5. Complete integrations carefully
- Improve provider setup and error reporting for AI services.
- Expand MCP interoperability while keeping local-server access opt-in and tool permissions explicit.
- Clearly distinguish supported integrations from research or unsupported protocols.

### 6. Prepare production distribution
- Define and protect the release-signing process.
- Produce a non-debuggable, production-signed APK.
- Validate the production artifact and publish it separately from DEBUG builds.

## Longer-term direction

The goal is not to recreate every desktop IDE feature on a phone. NEXCODE should focus on workflows that make sense on Android: opening and understanding a project, making focused edits, using available local tools, connecting optional AI services, reviewing changes, and building when the device and toolchain can support it.

## How progress is tracked

Only tagged GitHub releases represent published versions. Roadmap items are areas of work, not claims that a feature already exists and not promises for a specific version or date. Completed work will be described in the changelog after it ships.
