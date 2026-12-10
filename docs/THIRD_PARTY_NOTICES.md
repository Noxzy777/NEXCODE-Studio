# Third-Party Notices

NEXCODE Studio is a proprietary project, but third-party software and adapted source code retain their original license terms. The root `LICENSE` does not override any third-party license.

## Adapted source: AndroidHarness 4.1 — MIT

NEXCODE includes source code adapted from AndroidHarness 4.1. The original MIT notice is reproduced below, and the adapted files are enumerated afterwards.

```text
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

### Files adapted from AndroidHarness 4.1

| NEXCODE file | AndroidHarness origin |
|---|---|
| `core/text/TextLines.kt` | `core/text/TextLines.kt` |
| `core/tools/FuzzyEdit.kt` | `tools/FuzzyEdit.kt` |
| `core/tools/SecretRedactor.kt` | `tools/SecretRedactor.kt` |
| `core/tools/ShellPolicy.kt` | `tools/ShellPolicy.kt` (NEXCODE path and policy changes) |
| `core/tools/UnifiedPatch.kt` | `tools/PatchTools.kt` (in-memory patch logic) |
| `core/repomap/RepoMapGenerator.kt` | `repomap/RepoMapGenerator.kt` |
| `core/repomap/RepoSymbolExtractor.kt` | `repomap/RepoSymbolExtractor.kt` |
| `core/repomap/RepoMapCache.kt` | `repomap/RepoMapCache.kt` |
| `feature/terminal/Pty.kt` | `terminal/Pty.kt` |
| `feature/terminal/TerminalEmulator.kt` | `terminal/TerminalEmulator.kt` |
| `feature/terminal/TerminalSession.kt` | `terminal/TerminalSession.kt` |
| `feature/terminal/KeyEncoder.kt` | `terminal/KeyEncoder.kt` |
| `feature/terminal/WcWidth.kt` | `terminal/WcWidth.kt` |
| `feature/terminal/CellStyle.kt` | `terminal/CellStyle.kt` |
| `core/env/AndroidBuildToolchain.kt` | `data/env/AndroidBuildToolchain.kt` |
| `core/env/AndroidSdk.kt` | `data/env/AndroidSdk.kt` |
| `core/env/LinuxEnvironment.kt` | `data/env/LinuxEnvironment.kt` (selected components only) |
| `app/src/main/cpp/pty.cpp` | `app/src/main/cpp/pty.cpp` |
| `feature/shizuku/NexcodeUserService.kt` | `data/env/HarnessUserService.kt` |
| `feature/shizuku/RootFileOperations.kt` | `data/env/RootFileOperations.kt` |
| `app/src/main/java/com/x4r/nexcode/INexcodeService.kt` | hand-written Binder adaptation of the AndroidHarness service interface |

## Gradle dependencies and tools

The following coordinates were checked against the project's Gradle version catalog and app build file in this snapshot. Transitive dependencies may carry additional notices; use the dependency reports from the exact build being distributed as the final inventory.

| Component | Declared version / scope | License information |
|---|---|---|
| AndroidX / Jetpack Compose, Activity, Lifecycle | Versions pinned in `gradle/libs.versions.toml` | Apache License 2.0; see AndroidX and artifact metadata |
| Shizuku API and provider (`dev.rikka.shizuku`) | `13.1.5`, app runtime | Apache License 2.0; https://www.apache.org/licenses/LICENSE-2.0 |
| XZ for Java (`org.tukaani:xz`) | `1.12`, app runtime | 0BSD; https://central.sonatype.com/artifact/org.tukaani/xz/1.12 |
| JUnit (`junit:junit`) | `4.13.2`, tests only | Eclipse Public License 1.0; https://github.com/junit-team/junit4/blob/main/LICENSE-junit.txt |
| JSON-java (`org.json:json`) | `20260719`, tests only | Public Domain, as declared in Maven metadata; https://central.sonatype.com/artifact/org.json/json/20260719 |
| Android Gradle Plugin and Kotlin Gradle plugin | Versions pinned in `gradle/libs.versions.toml` | Apache License 2.0 (build tooling) |

The current Gradle files do **not** declare `io.github.Rosemoe.sora-editor`; it is not listed as a dependency for this snapshot.

## Shizuku notice

Shizuku is a third-party dependency. Its Apache License 2.0 terms apply to the relevant dependency artifacts. The full license text is available at https://www.apache.org/licenses/LICENSE-2.0.

## Not reused

- The AndroidHarness CodeGraph binary was not reused.
- Local GPU / llama.cpp integration was not included in this snapshot.
- The full AndroidHarness Linux installer and unrelated components were not ported.

For project-specific source-port details, see [docs/ANDROIDHARNESS-REUSE.md](ANDROIDHARNESS-REUSE.md).
