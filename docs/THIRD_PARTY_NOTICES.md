# Third-party notices

NEXCODE Studio's original source, documentation, and original assets are covered by the repository's **All Rights Reserved** notice. That does not change the licenses of the third-party components used by the project. Each dependency remains governed by its own terms.

The list below reflects the dependencies declared for the 1.0.0 source. Transitive dependencies and Android platform components may have their own notices; this page is not a substitute for reviewing the metadata distributed with each component.

## Adapted source code

### AndroidHarness 4.1 — MIT License

Selected source components were adapted from AndroidHarness 4.1 (source archive SHA-256: `809b63435c1d346b12de94acc1ac7ea0769bd5110b761f5eccc5f1ea9f68ecc0`). The AndroidHarness dependency versions were not adopted.

```
MIT License

Copyright (c) 2026 Sanuu7

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
```

Adapted areas include selected text and patch utilities, RepoMap, terminal/PTY components, Android build-tool helpers, Linux package-index logic, and Shizuku-related service code. The exact source-file origins are documented in headers and in [the AndroidHarness reuse investigation](ANDROIDHARNESS-REUSE.md).

## Application dependencies

| Component | Declared version | License / notice |
|---|---:|---|
| AndroidX / Jetpack Compose (Activity, Foundation, UI, Material 3, Lifecycle) | Versions in `gradle/libs.versions.toml` | Apache License 2.0 |
| Kotlin and Kotlin Compose Gradle plugin | 2.5.0 | Apache License 2.0 |
| Shizuku API and provider | 13.1.5 | Apache License 2.0 |
| XZ for Java (`org.tukaani:xz`) | 1.12 | Zero-Clause BSD (0BSD) |
| JUnit | 4.13.2 (test scope) | Eclipse Public License 1.0 |
| JSON-java (`org.json:json`) | 20260719 (test scope) | Public Domain |

License references:
- [AndroidX source repository](https://github.com/androidx/androidx) — Apache-2.0.
- [Kotlin source repository](https://github.com/JetBrains/kotlin) — Apache-2.0.
- [Shizuku project](https://github.com/RikkaApps/Shizuku) — Apache-2.0.
- [XZ for Java licensing](https://tukaani.org/xz/java.html) — 0BSD from version 1.10 onward.
- [JUnit 4 project](https://github.com/junit-team/junit4) — EPL-1.0.
- [JSON-java project](https://github.com/stleary/JSON-java) — Public Domain.

## Components reviewed but not included

- **sora-editor:** reviewed during an editor integration spike, but it is not declared in the 1.0.0 dependency catalog and is not included as a dependency in this release.
- **CodeGraph binary:** not reused; NEXCODE uses its own pure-Kotlin RepoMap implementation.
- **Embedded llama.cpp / GGUF runtime:** not included. Ollama is configured as an external provider.

## Keep this list current

When adding, removing, or upgrading a dependency, update this document from the dependency's published license metadata and retain any required NOTICE or license text. Do not assume that the project's proprietary license replaces third-party terms.
