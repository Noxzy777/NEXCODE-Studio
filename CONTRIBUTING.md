# Contributing

Thanks for taking an interest in NEXCODE Studio.

The project is at its first public release. Bug reports, clear reproduction steps, and focused suggestions are useful. For substantial code changes, open an issue first so the proposed direction can be discussed before work begins.

## Reporting a bug

Include:
- Device model and Android version.
- NEXCODE version and build type.
- Steps to reproduce the problem.
- Expected behavior and what happened instead.
- Relevant logs, with API keys, tokens, personal data, and private project paths removed.

## Proposing a change

- Explain the user problem the change solves.
- Keep the interface aligned with the NEXCODE V2 design direction: off-black surfaces, restrained green accent, flat panels, and clear hierarchy.
- Keep document-provider access inside `WorkspaceRepository`.
- Do not add broad storage permissions as a shortcut.
- Do not describe a placeholder or interface contract as a working feature.
- Add or update tests for logic changes and record any device testing performed.
- Never commit credentials, signing keys, private project files, local SDK paths, or build outputs.

## Verification

Run the relevant tasks and report their actual results:

```bash
./gradlew :app:testDebugUnitTest
./gradlew :app:lintDebug
./gradlew :app:assembleDebug
```

See [the build guide](docs/BUILD_GUIDE.md) and [testing guide](docs/TESTING.md). If a task cannot run in your environment, include the exact blocker rather than reporting it as passed.

## Source review, reuse, and contributions

The repository is public so people can inspect and audit the source code and report issues. Public access is not a general license to copy, incorporate, modify, adapt, or redistribute NEXCODE's original code, documentation, brand identity, artwork, screenshots, UI assets, or other original materials. Those uses require prior written permission. Third-party components remain under their own licenses.

Discuss proposed code contributions with the maintainer before submitting them. A contribution is not automatically accepted or licensed for reuse until the maintainer confirms the arrangement.
