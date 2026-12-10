# Open-source release checklist

- [ ] Choose the project license and add its full license text.
- [ ] Add license/notice attribution for every dependency and bundled asset.
- [ ] Generate and commit the official Gradle wrapper (`gradlew`, `gradlew.bat`, wrapper JAR and properties).
- [ ] Run `testDebugUnitTest` and `assembleDebug` in CI.
- [ ] Run on physical devices covering at least API 26, a current Android release, and multiple document providers.
- [ ] Test read-only folders, provider revocation, renamed URIs, delete/create unsupported providers, low storage and large files.
- [ ] Add a privacy policy before adding telemetry, cloud AI or analytics.
- [ ] Add signed release process and document debug vs release builds.
- [ ] Publish changelog, known limitations and source attribution.
