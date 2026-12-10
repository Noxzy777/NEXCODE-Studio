# Third-party notices

NEXCODE Studio includes code adapted from third-party projects and uses separately licensed dependencies. This document records the upstream licenses and the relevant source areas. Adapted source files also retain their origin notices where applicable.

NEXCODE Studio's own source is governed by the repository's **All Rights Reserved** license. That does not change the licenses that apply to third-party components: those components remain subject to their own terms.

## AndroidHarness 4.1 — MIT License

Code adapted from AndroidHarness 4.1 (ZIP `AndroidHarness-4.1-release`, SHA-256 `809b63435c1d346b12de94acc1ac7ea0769bd5110b761f5eccc5f1ea9f68ecc0`). Only the source components listed below were adapted. AndroidHarness dependency versions were not adopted; NEXCODE's current dependency and SDK pins are listed in `gradle/libs.versions.toml`, `app/build.gradle.kts`, and [the build guide](BUILD_GUIDE.md).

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

### Files adapted from AndroidHarness 4.1

| NEXCODE file | AndroidHarness origin |
|---|---|
| `core/text/TextLines.kt` | `core/text/TextLines.kt` (line model) |
| `core/tools/FuzzyEdit.kt` | `tools/FuzzyEdit.kt` |
| `core/tools/SecretRedactor.kt` | `tools/SecretRedactor.kt` |
| `core/tools/ShellPolicy.kt` | `tools/ShellPolicy.kt` (NEXCODE-specific path rules) |
| `core/tools/UnifiedPatch.kt` | `tools/PatchTools.kt` (in-memory patch parsing/application) |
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
| `core/env/AndroidSdk.kt` | `data/env/AndroidSdk.kt` (HTTP implementation adapted) |
| `core/env/LinuxEnvironment.kt` | `data/env/LinuxEnvironment.kt` (selected package-index and link-rewrite logic) |
| `app/src/main/cpp/pty.cpp` | `app/src/main/cpp/pty.cpp` (JNI symbols renamed for NEXCODE) |
| `feature/shizuku/NexcodeUserService.kt` | `data/env/HarnessUserService.kt` |
| `feature/shizuku/RootFileOperations.kt` | `data/env/RootFileOperations.kt` (JSON handling adapted) |
| `app/src/main/java/com/x4r/nexcode/INexcodeService.kt` | Hand-written Binder implementation adapted from the AndroidHarness service contract |

## Shizuku — Apache License 2.0

The project declares `dev.rikka.shizuku:api:13.1.5` and `dev.rikka.shizuku:provider:13.1.5`. See the upstream [Apache License 2.0](https://www.apache.org/licenses/LICENSE-2.0).

## Components researched but not included

- **sora-editor:** reviewed as a possible editor dependency, but it is not declared in the 1.0.0 Gradle dependency catalog and is not part of this release.
- **CodeGraph binary:** not reused; the project uses its own pure-Kotlin RepoMap components.
- **Embedded llama.cpp / GGUF runtime:** not included in this release. Ollama can be configured as an external provider.

For the full source-porting research notes, see [ANDROIDHARNESS-REUSE.md](ANDROIDHARNESS-REUSE.md).
