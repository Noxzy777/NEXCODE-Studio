# Contributing

Thanks for your interest in NEXCODE Studio.

## Before proposing a change

1. Explain the user problem and the behavior being changed.
2. Keep the visual direction consistent: off-black surfaces, restrained sage actions, flat panels, and subtle dividers.
3. Keep workspace access user-granted; do not add broad storage permissions for convenience.
4. Do not describe a feature as implemented when it is only a placeholder or interface contract.
5. Add or update tests for pure logic and clearly describe any manual Android/device validation.
6. Never commit API keys, signing keys, passwords, private project files, build outputs, or local SDK paths.

## Verification

When the complete Android source tree is present, run:

- ./gradlew testDebugUnitTest
- ./gradlew lintDebug
- ./gradlew assembleDebug

Include the result and the Android versions/devices used in the pull request description.

## Current publication state

The repository's visual identity and publication documentation are present, but the complete Android source tree for version 1.0.0 has not yet been synchronized to the main branch. Please do not treat the current main branch as a complete buildable checkout.
