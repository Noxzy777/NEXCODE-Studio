# Contributing

Thanks for considering a contribution to NEXCODE Studio.

## Before opening a pull request

1. Describe the user problem and the behavior being changed.
2. Keep UI consistent with the NEXCODE V2 design direction: off-black surfaces, restrained green accent, flat panels and subtle dividers.
3. Keep storage access behind `WorkspaceRepository`; do not introduce broad storage permissions for convenience.
4. Do not mark a feature implemented while it is only a UI placeholder or interface contract.
5. Add or update tests for pure logic and document any manual Android/device tests performed.
6. Never commit API keys, signing keys, passwords, private project files, build outputs or local SDK paths.

## Verification

Run `./gradlew testDebugUnitTest` and `./gradlew assembleDebug` after generating the Gradle wrapper. Include the result and Android versions/devices used in the pull request description.

## Current project state

This is an early MVP. Large features such as terminal execution, Pocket Linux, AI providers and Android builds should be discussed before adding new dependencies or long-running background processes.
