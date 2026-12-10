# Third-Party Notices

NEXCODE Studio reuses code from other open-source projects. This file lists
them, with the full license text of each project whose license requires it.
Each adapted source file in this repository also carries a header naming its
origin.

## AndroidHarness 4.1 — MIT License

Code adapted from AndroidHarness 4.1 (ZIP `AndroidHarness-4.1-release`,
15 MB, SHA-256 `809b63435c1d346b12de94acc1ac7ea0769bd5110b761f5eccc5f1ea9f68ecc0`).
Only source code was ported; the project's dependency versions were NOT
adopted. The AndroidHarness Compose BOM 2026.08.00 / Material3 1.5.0-alpha26
require `minCompileSdk 37`, while the NEXCODE 0.9.0 dependency baseline remains
pinned to API 36 until a complete SDK-37 build has been verified. The older
statement that API 37 did not exist was based on a 2026-12-07 repository query
and is superseded; see `docs/BUILD_GUIDE.md`.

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
| `core/tools/ShellPolicy.kt` | `tools/ShellPolicy.kt` (TMP_ROOT rebranded to NEXCODE paths; `commandOf()` helper dropped — NEXCODE has no kotlinx-serialization) |
| `core/tools/UnifiedPatch.kt` | `tools/PatchTools.kt` (parse/apply logic; pure in-memory, no Tool/JSON envelope, no filesystem writes) |
| `core/repomap/RepoMapGenerator.kt` | `repomap/RepoMapGenerator.kt` |
| `core/repomap/RepoSymbolExtractor.kt` | `repomap/RepoSymbolExtractor.kt` |
| `core/repomap/RepoMapCache.kt` | `repomap/RepoMapCache.kt` (cache supplier replaces the harness WorkspaceFs) |
| `feature/terminal/Pty.kt` | `terminal/Pty.kt` (native lib renamed `harness_pty` → `nexcode_pty`) |
| `feature/terminal/TerminalEmulator.kt` | `terminal/TerminalEmulator.kt` |
| `feature/terminal/TerminalSession.kt` | `terminal/TerminalSession.kt` |
| `feature/terminal/KeyEncoder.kt` | `terminal/KeyEncoder.kt` |
| `feature/terminal/WcWidth.kt` | `terminal/WcWidth.kt` |
| `feature/terminal/CellStyle.kt` | `terminal/CellStyle.kt` |
| `core/env/AndroidBuildToolchain.kt` | `data/env/AndroidBuildToolchain.kt` |
| `core/env/AndroidSdk.kt` | `data/env/AndroidSdk.kt` (OkHttp replaced by `HttpURLConnection`) |
| `core/env/LinuxEnvironment.kt` | `data/env/LinuxEnvironment.kt` (`PackageIndex` + `TermuxLinkRewrite` only; the full 2,076-line installer was NOT ported — see ROADMAP) |
| `app/src/main/cpp/pty.cpp` | `app/src/main/cpp/pty.cpp` (JNI symbols renamed to `com.x4r.nexcode`) |
| `feature/shizuku/NexcodeUserService.kt` | `data/env/HarnessUserService.kt` |
| `feature/shizuku/RootFileOperations.kt` | `data/env/RootFileOperations.kt` (kotlinx-serialization replaced by hand-rolled JSON with the same field names/shapes — NEXCODE has no kotlinx-serialization) |
| `app/src/main/java/com/x4r/nexcode/INexcodeService.kt` | `app/src/main/aidl/.../IHarnessService.aidl` (hand-written Binder — AGP 9.5.0 no longer generates AIDL stubs, so the exact wire protocol is implemented directly in Kotlin; the `.aidl` file was removed) |

## Shizuku — Apache License 2.0

`dev.rikka.shizuku:api:13.1.5` and `dev.rikka.shizuku:provider:13.1.5`
(Apache-2.0). Used only for the privileged-shell detection/binding in
`feature/shizuku/`; no privileged command runs without the user's explicit
action. Full text: https://www.apache.org/licenses/LICENSE-2.0

## sora-editor — Apache License 2.0

`io.github.Rosemoe.sora-editor:editor:0.23.6` (Apache-2.0) — see
`docs/ROADMAP.md` for the spike outcome (adopted only if the integration
stayed clean). Full text: https://www.apache.org/licenses/LICENSE-2.0

## Not reused (documented in `docs/ANDROIDHARNESS-REUSE.md`)

- **CodeGraph binary** — not reusable (binary-only); replaced by the pure-Kotlin RepoMap above.
- **Local GPU / llama.cpp** — BLOCKED (needs NDK 27.2 + Vulkan + dynamic-feature module).
- **9Router, root helpers, full agent engine (~4,900 lines)** — not recommended to port; the NEXCODE agent is its own smaller design (`core/agent/AgentPlan.kt`).
- **browser-use / Eruda** — browser-use does not exist in the harness code (README mention only); Eruda is loaded from a CDN, not packaged.
