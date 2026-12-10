# Release process

## Published version

NEXCODE Studio **1.0.0** is the first public GitHub release.

- [Release page](https://github.com/Noxzy777/NEXCODE-Studio/releases/tag/v1.0.0)
- [DEBUG APK](https://github.com/Noxzy777/NEXCODE-Studio/releases/download/v1.0.0/NEXCODE-1.0.0-DEBUG.apk)
- [Source archive](https://github.com/Noxzy777/NEXCODE-Studio/releases/download/v1.0.0/nexcode-1.0.0-source.zip)
- [SHA-256 checksums](https://github.com/Noxzy777/NEXCODE-Studio/releases/download/v1.0.0/SHA256SUMS.txt)

The APK is a DEBUG build for testing. It is not a production-signed release.

## Before publishing a later version

1. Confirm that the source version, tag, release notes, and downloadable artifacts all refer to the same version.
2. Run the complete unit-test task and resolve failures or explain any accepted exceptions.
3. Run lint and review warnings as well as errors.
4. Complete debug and release APK assembly in a compatible environment.
5. Install and exercise the APK on physical Android devices.
6. Check package name, version metadata, ABIs, native libraries, and SHA-256 hashes.
7. Review secrets, signing material, third-party notices, and the final source archive.
8. Publish only the artifacts that were actually generated and verified.

A debug APK must always be labeled DEBUG. A production APK requires a protected release keystore, a verified signing configuration, and installation testing. Never describe an unsigned or debuggable build as production-ready.

## Versioning

Use Git tags and GitHub Releases for versions that are actually published. Development snapshots and internal candidates do not belong in the public release changelog. Do not reserve version numbers for plans that have not shipped.

## Source availability and license

The repository makes the source code publicly viewable under the project's current **All Rights Reserved** license. It is not currently an open-source-licensed project. See [LICENSE](../LICENSE).
