# Release — NEXCODE Studio

## Current status

**No release has been published.** The first public release is planned as
**v0.2.0 (preview)**, not 1.0.0 — the scope of a 1.0 IDE is not implemented.

## Release gates (all must pass)

1. `./gradlew testDebugUnitTest` green.
2. `./gradlew lintDebug` — no new `Error` findings.
3. `./gradlew assembleDebug` green; APK hash recorded (SHA-256).
4. Device checklist in `docs/TESTING.md` executed on at least one physical
   API 26+ device (pending — Gabriel's Redmi 13).
5. License chosen by Gabriel and `LICENSE` added (see `LICENSE-DECISION.md`).
   **Do not publish as open source without a license file.**
6. No secrets in code or git history; no keystore, `local.properties`,
   tokens or private files committed.
7. `docs/OPEN_SOURCE_CHECKLIST.md` fully checked.
8. Gabriel's explicit authorization before any GitHub action (repo creation,
   push, release). **This mission stops before GitHub.**

## Release contents (v0.2.0 preview)

- Source code at the `v0.2.0` tag (project files at the repository root, no
  extra `nexcode-studio-mvp/` folder).
- Debug APK (`app-debug.apk`) + SHA-256.
- Release notes: what works (workspace SAF, editor, search, Fase A editor),
  what does not (AI, terminal, Pocket Linux, build engine, Shizuku, APK
  Inspector, live preview — see `docs/ROADMAP.md`), known limitations.
- `CHANGELOG.md` entry for the version.

## Signing

Debug builds use Gradle's debug signing. A signed release build requires a
real, protected keystore owned by Gabriel — never generate a throwaway
keystore, never commit one, never invent a signature. Release signing is
out of scope until Gabriel decides the signing process.

## Versioning

SemVer: `0.2.0` = workspace foundation + Fase A editor. Patch versions for
fixes; minor versions for each implemented phase (B–H) once validated.
