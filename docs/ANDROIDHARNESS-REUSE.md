> **Historical integration research:** this investigation records the AndroidHarness reuse study from the early NEXCODE development period. Its descriptions of the then-current NEXCODE feature set are historical, not a statement of the 1.0.0 implementation. Current dependency and license information is maintained in [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

# AndroidHarness 4.1 — Investigação de Reuso para o NEXCODE Studio

> **Escopo:** somente investigação + documentação. Nenhum arquivo `.kt`/`.kts`/XML do
> NEXCODE foi modificado. Este documento é a entrega da etapa de investigação de reuso
> do master prompt de REDESIGN & EVOLUTION (§3), com base no **código real** do
> AndroidHarness 4.1, não em screenshots ou descrições.
>
> **Data da investigação:** 2026-12-07 · **Investigador:** subagente de reuso (redesign NEXCODE)

---

## 0. Fontes e verificação

| Item | Valor verificado |
|---|---|
| ZIP original (não editado) | `~/workspace/user/files/AndroidHarness-4.1-release_1_yqa4.zip` — 15 MB, SHA-256 `809b63435c1d346b12de94acc1ac7ea0769bd5110b761f5eccc5f1ea9f68ecc0` |
| Cópia de leitura | `~/workspace/androidharness-4.1/AndroidHarness-4.1-release/` (release 2026-11-25) |
| **Contagem real de arquivos** | **2.677 arquivos + 269 diretórios = 2.946 entradas no ZIP** — a contagem informada (2.946) está **confirmada**, mas ela inclui diretórios: o número de **arquivos** é **2.677** |
| Arquivos Kotlin (`.kt`) no repo inteiro | **1.276** (main + testes + debug) |
| Arquivos Kotlin em `app/src/main/java` | **760** (ver §2 para a divisão por pacote) |
| Versão | **4.1** (versionCode 41), `CHANGELOG.md` datado de **2026-11-25** |
| Docs de arquitetura | `repowiki/` — **76 arquivos `.md`** descrevendo agente, providers, MCP, workspaces etc. |
| NEXCODE atual (referência) | `~/workspace/nexcode-studio/`, commit local `6a19fad`, sem remote; compileSdk/targetSdk **36**, minSdk **26**, Compose BOM **2025.09.01**, activity **1.10.1**, lifecycle **2.9.3**; workspace SAF; editor Fase A; AI/terminal/Linux/build só contratos `NOT IMPLEMENTED` (`core/runtime/RuntimeContracts.kt`) |

---

## 1. Licença — o que permite e o que exige

### 1.1 Licença do AndroidHarness (verificada no arquivo `LICENSE`)

**MIT License, Copyright (c) 2026 Sanuu7.** Texto integral conferido no arquivo
`LICENSE` da raiz do ZIP. A MIT permite, sem custo, **usar, copiar, modificar,
mesclar, publicar, distribuir, sublicenciar e/ou vender** cópias do software, com
uma única condição:

> **"The above copyright notice and this permission notice shall be included in all
> copies or substantial portions of the Software."**

### 1.2 O que isso exige na prática para o NEXCODE

1. **Toda vez que um arquivo ou trecho substancial do AndroidHarness for copiado
   (mesmo adaptado) para o NEXCODE**, o NEXCODE deve incluir, junto a esse código:
   - o aviso `Copyright (c) 2026 Sanuu7`, e
   - o texto da licença MIT (ou referência a ele).
2. **Prática recomendada (e a que o próprio AndroidHarness usa para terceiros):**
   - manter o cabeçalho de origem no topo de cada arquivo adaptado
     (`// Adapted from AndroidHarness 4.1 (MIT, Copyright (c) 2026 Sanuu7) — <caminho de origem>`);
   - criar `app/src/main/assets/licenses/androidharness.txt` (ou
     `docs/THIRD_PARTY_NOTICES.md`) com o texto integral da MIT + copyright;
   - registrar cada item reutilizado na tabela de reuso (§5) com sua origem.
3. **A MIT é compatível com qualquer licença que o NEXCODE venha a escolher**
   (MIT, Apache-2.0 ou outra permissiva). Atenção: o NEXCODE **ainda não tem licença
   escolhida** (`LICENSE-DECISION.md` — "No license has been selected … Do not publish
   … until the maintainer chooses a license"). A atribuição MIT continua obrigatória
   independentemente da licença final do NEXCODE, e o NEXCODE **não pode** escolher
   uma licença copyleft (GPL) para o conjunto sem revisar as dependências abaixo —
   hoje não há nenhuma dependência GPL no que foi mapeado.
4. **Não é necessário pedir permissão ao autor** — a MIT já concede. Atribuição é a
   única obrigação. (Recomenda-se, por cortesia, manter o crédito visível também na
   tela "Sobre" do app, como o AndroidHarness faz em `FEATURES.md`/README com seus
   próprios inspiradores.)

### 1.3 Licenças de terceiros embutidas no AndroidHarness

O AndroidHarness declara suas dependências de terceiros em
`app/src/main/assets/licenses/` e `app/src/main/assets/editor-tools/LICENSES.txt`.
Nenhuma delas é copyleft; todas são permissivas e compatíveis com reuso no NEXCODE,
desde que seus avisos sejam preservados quando o componente for reutilizado:

| Componente | Licença | Onde está declarado | Impacto no reuso |
|---|---|---|---|
| **llama.cpp / ggml** (inferência local, revisão fixada `19cce6919992fdffd92e0ac152caaf1e2b8f254e`) | MIT | `assets/licenses/llama.cpp.txt` | Livre; manter aviso se o código JNI for copiado |
| **Shizuku** (API + arquivos portados `adb_pairing.cpp`, `moe/shizuku/manager/adb/*`) | Apache-2.0 | `assets/licenses/shizuku.txt` | Livre; Apache exige aviso + nota de modificação nos arquivos alterados |
| **Dhizuku-API 2.6.0** (`io.github.iamr0s:Dhizuku-API`) | MIT | `assets/licenses/dhizuku-api.txt` (Copyright (c) 2023 R0S) | Livre |
| **sora-editor 0.23.6** (`io.github.Rosemoe.sora-editor:editor`) | Apache-2.0 (upstream) | dependência Maven, sem arquivo próprio em `assets/licenses/` | Livre; incluir aviso Apache + nota de alteração se modificado |
| **libsu 6.0.0** (`com.github.topjohnwu.libsu:core/service`, root) | Apache-2.0 (upstream) | dependência Maven | Livre; **só relevante se o NEXCODE adotar root — fora do escopo atual** |
| **Backdrop 2.0.1** (glass/liquid, Kyant0) | Apache-2.0 | `assets/licenses/backdrop.txt` | Livre; cosmético, não recomendado (§4) |
| **Lucide** (ícones) | ISC | `assets/licenses/lucide.txt` | Livre |
| **Noto Sans Mono** (fonte) | SIL OFL 1.1 | `assets/licenses/noto_sans_mono.txt` | Livre |
| **Vulkan-Headers 1.4.363** | Apache-2.0 | `assets/licenses/vulkan-headers.txt` | Livre; só para build GPU |
| **TypeScript 5.9.3** (embutido nas editor-tools offline) | Apache-2.0 | `assets/editor-tools/LICENSES.txt` | Livre |
| **Caveman** (regras de estilo, adaptado de JuliusBrussee/caveman) | MIT (upstream) | `assets/licenses/caveman.txt` | Livre; irrelevante para o NEXCODE |
| **BoringSSL** (prefab `io.github.vvb2060.ndk:boringssl:20250114`, p/ pairing ADB) | BSD/Apache mista (upstream) | dependência prefab | Livre; só se o pairing Wireless ADB for portado |
| **Termux packages** (bash, git, python, node, openjdk-21, d8, aapt2…) | variadas (GPL e outras, **por pacote**) | **não distribuídos no APK** — baixados em runtime do repositório Termux | **Ponto de atenção, não bloqueio:** o NEXCODE, como o AndroidHarness, não redistribui esses binários; apenas baixa e instala no aparelho do usuário. Não embutir os `.deb` no APK/repo. |

**Nenhuma dependência com licença que proíba o reuso foi encontrada.** Não há GPL/AGPL
no código-fonte do AndroidHarness nem nas suas dependências diretas declaradas em
`gradle/libs.versions.toml` e `app/build.gradle.kts`.

### 1.4 Nota de atribuição MIT exigida (texto a incluir no NEXCODE)

Incluir em `docs/THIRD_PARTY_NOTICES.md` (a criar na implementação) e/ou
`app/src/main/assets/licenses/androidharness.txt`:

```text
AndroidHarness — https://github.com/Sanuu7/AndroidHarness
MIT License, Copyright (c) 2026 Sanuu7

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

---

## 2. Mapa da arquitetura do AndroidHarness

App Kotlin + Jetpack Compose, um único módulo `:app` (+ módulo dinâmico `:local_gpu`
só na distribuição Play), `applicationId com.androidharness.app`, **minSdk 26**,
**targetSdk 36**, **compileSdk 37**, NDK fixado **27.2.12479018**, AGP 9.3.1,
Kotlin 2.4.10, Compose BOM **2026.08.00**, Material3 1.5.0-alpha26, Room 2.8.4,
KSP, kotlinx-serialization.

> ⚠️ **Incompatibilidade de toolchain a respeitar:** o AndroidHarness usa
> `compileSdk = 37` e um BOM Compose de 2026 que exige `minCompileSdk 37`. O NEXCODE
> está fixado em **compileSdk 36** como baseline da fonte 0.9.0. A afirmação da
> auditoria 0.2.0 de que `platforms;android-37` não existia foi baseada na consulta
> de 2026-12-07 e está supersedida pela documentação atual de Android 17/API 37.
> **Consequência para esta versão:** o NEXCODE ainda não adotou as dependências
> do AndroidHarness (BOM 2026.08.00, activity 1.12.4, lifecycle 2.9.4,
> Material3 1.5.0-alpha26), porque o projeto não passou por um build integral com
> API 37. O reuso permanece em **código-fonte Kotlin/C++ adaptado às dependências
> pinadas do NEXCODE** (BOM 2025.09.01, activity 1.10.1, lifecycle 2.9.3), com
> checagem das APIs Compose/Material3. O `minSdk 26` é idêntico nos dois projetos.

### 2.1 Pacotes `app/src/main/java/com/androidharness/app/` (760 arquivos `.kt`)

| Pacote | Arquivos | O que é |
|---|---|---|
| `ui/` (+ subpacotes chat, files, terminal, settings, projects, buildtest, subagent, theme…) | 325 | Toda a UI Compose: chat, editor, terminal, diff viewer, settings, etc. |
| `data/` (+ `env/`, `db/`, `storage/`, `transfer/`, `update/`, `audio/`) | 130 | Persistência (Room), repositórios, ambiente Linux/ADB/Shizuku, checkpoints, backup |
| `tools/` (+ `mcp/`) | 72 | Ferramentas do agente: shell, arquivos, git, patch, busca, MCP, redator de segredos |
| `agent/` | 47 | Motor do agente: `AgentEngine`, `RunManager`, planos, metas, subagentes, compactação |
| `llm/` | 37 | Contratos de LLM, providers (Anthropic, Gemini, OpenAI-compat, ChatGPT, keyless) |
| `core/` | 30 | Núcleo: modelos, streaming, respostas |
| `local/` | 21 | Modelos locais GGUF/llama.cpp, catálogo, download, benchmark, GPU |
| `workspace/` | 12 | Sistema de arquivos do workspace, `WorkspaceFs` |
| `plugins/` | 10 | Gerenciador de plugins (npm, GitHub, marketplaces, arquivos) |
| `telegram/` | 8 | Integração Telegram (bot) |
| `automation/` | 7 | Automações agendadas |
| `assistant/` | 7 | Assistente sobre outros apps (digital assistant) |
| `browser/` | 7 | Navegador WebView embutido/offscreen |
| `config/` | 7 | Configuração `harness.json`, schemas |
| `terminal/` | 7 | PTY real + emulador VT xterm |
| `skills/` | 6 | Loja de skills (Markdown) |
| `github/` | 5 | GitHub (Device Flow, import, PR) |
| `reminders/` | 5 | Lembretes/alarmes/timers |
| `artifacts/` | 5 | Artefatos/previews |
| `router/` | 4 | 9Router (roteador local de modelos) |
| `chatgpt/` | 4 | Contas ChatGPT |
| `repomap/` | 3 | Mapa do repositório (estilo Aider) |
| `caveman/` | 1 | Estilo de resposta conciso (irrelevante p/ NEXCODE) |

### 2.2 Código nativo (`app/src/main/cpp/`) e AIDL

| Arquivo | Papel |
|---|---|
| `pty.cpp` (174 linhas) + `CMakeLists.txt` | PTY real: `/dev/ptmx`, fork, sessão líder, `TIOCSWINSZ`, `waitpid` |
| `local_model.cpp` (167 linhas) + `local_chat.cpp` + `safetensors_import.cpp` | JNI sobre **llama.cpp** (baixado em build via `FetchContent`, revisão fixada `19cce6919992fdffd92e0ac152caaf1e2b8f254e`, SHA-256 verificado) — CPU + Vulkan |
| `adb_pairing.cpp` + `adb_logging.h` | Pairing Wireless ADB (SPAKE2 via BoringSSL prefab) |
| `device_info.cpp`, `gpu_unavailable.cpp`, `local_unavailable.cpp` | Stubs p/ ABIs sem suporte (32-bit não tem inferência local) |
| `app/src/main/aidl/com/androidharness/app/IHarnessService.aidl` | Serviço p/ execução privilegiada via Shizuku (UID shell) |

### 2.3 Assets relevantes

| Asset | Papel |
|---|---|
| `assets/skills/` (~20 skills em Markdown: `android-build`, `git`, `linux-env`, `plan`, `review`, `systematic-debugging`, `test-driven-development`, `web-design`…) | Prompts/skills empacotados, cada um com `SKILL.md`, referências, scripts e templates |
| `assets/editor-tools/` (`engine.js`, `host.js`, `index.html`, `LICENSES.txt`) | Ferramentas de linguagem **offline** (TypeScript 5.9.3 embutido): completion, outline, go-to-definition, rename, formatação p/ JS/TS/HTML/CSS/JSON/Markdown/YAML |
| `assets/learn/`, `assets/richtext/` (KaTeX, Mermaid) | Conteúdo de aprendizado e renderização rica |
| `assets/net/mozilla-ca-bundle.pem` | Bundle CA p/ TLS próprio |
| `local_gpu/` (módulo dynamic-feature, só distribuição Play) | Entrega on-demand do `libggml-vulkan.so` |

---

## 3. Veredito por módulo/capacidade

Legenda: ✅ **REUTILIZÁVEL** · 🔶 **ADAPTÁVEL** · ❌ **NÃO REUTILIZÁVEL** (nesta fase)
· 💡 **INSPIRAÇÃO** (ideia/contrato, não código).

| # | Módulo / capacidade (origem) | Veredito | Motivo resumido |
|---|---|---|---|
| 3.1 | **Terminal PTY real** — `terminal/Pty.kt`, `cpp/pty.cpp`, `terminal/TerminalEmulator.kt` (1.104 lin.), `TerminalSession.kt`, `KeyEncoder.kt`, `WcWidth.kt`, `CellStyle.kt` | ✅ REUTILIZÁVEL | PTY real via JNI, emulador VT xterm em Kotlin puro; minSdk-compatível; é exatamente o que a Fase C precisa |
| 3.2 | **UI do terminal** — `ui/terminal/TerminalScreen.kt`, `InteractiveTerminalPane.kt`, `TerminalCanvasView.kt`, `terminal/InteractiveTerminalManager.kt` | 🔶 ADAPTÁVEL | Acoplada a `RunManager` e `LinuxEnvironmentManager`; extrair o pane/canvas e religar ao `TerminalSessionManager` do NEXCODE |
| 3.3 | **Pocket Linux (Termux-prefix)** — `data/env/LinuxEnvironment.kt` (2.076 lin.) | 🔶 ADAPTÁVEL | Baixa pacotes Termux, extrai (commons-compress/xz), reescreve shebangs/symlinks; é o núcleo da Fase D, mas é grande e acoplado a OkHttp/Settings/WorkManager |
| 3.4 | **Roteador de tiers de shell** — `data/env/ShellTierRouter.kt`, `CompatProcess.kt`, `data/env/AgentDeviceEnvironment.kt` | 🔶 ADAPTÁVEL | Decide app-uid vs Shizuku vs root vs toybox por caminho; depende de ShizukuManager + LinuxEnvironment |
| 3.5 | **Build tools Android** — `data/env/AndroidBuildToolchain.kt`, `AndroidBuildToolsSetup.kt`, `AndroidSdk.kt` | ✅ REUTILIZÁVEL | Puro Kotlin + OkHttp; localiza JDK, repara launchers d8/r8/apksigner, baixa `android.jar` com SHA-1 verificado; `SUPPORTED_API = 26..36`, default 35 — casa com o NEXCODE |
| 3.6 | **Shizuku** — `data/env/ShizukuManager.kt` (751 lin.), `ShizukuCompatClient/Main/Protocol`, `ShizukuServiceBinding.kt`, `data/env/HarnessUserService.kt`, `aidl/IHarnessService.aidl`, `ShizukuConnectionFailure.kt` | 🔶 ADAPTÁVEL | API Shizuku 13.1.5 (Apache-2.0) compatível com compileSdk 36; mas o manager é grande e o serviço AIDL exige adaptação ao modelo de permissões do NEXCODE |
| 3.7 | **Wireless ADB pairing** — `data/env/adb/` (11 arquivos), `cpp/adb_pairing.cpp` | 🔶 ADAPTÁVEL | SPAKE2 + BoringSSL prefab; funciona sem Shizuku (UID 2000); esforço alto, mas é o caminho sem-root p/ shell privilegiado |
| 3.8 | **Dhizuku / Device Owner** — `data/env/DhizukuManager.kt` | ❌ NÃO REUTILIZÁVEL (agora) | Device Owner é nicho; fora do escopo do redesign; reavaliar só se o mantenedor do projeto pedir |
| 3.9 | **Root direto** — `data/env/RootManager.kt`, `RootProviders.kt`, `RootHarnessService.kt`, `RootFileOperations.kt`, libsu | ❌ NÃO REUTILIZÁVEL | Root é opt-in explícito no AndroidHarness e **não presumido** no NEXCODE; fora do escopo; não copiar |
| 3.10 | **Modelos locais GGUF/llama.cpp** — `local/` (21 arquivos), `LocalNative.kt`, `cpp/local_model.cpp`, `local_chat.cpp`, `safetensors_import.cpp` | 🔶 ADAPTÁVEL (CPU) / ❌ GPU por ora | CPU é implementável (llama.cpp via FetchContent, MIT); GPU exige NDK 27.2 + Vulkan + `glslc` + módulo dynamic-feature — **adiar** |
| 3.11 | **9Router** — `router/NineRouterManager.kt` etc. | ❌ NÃO REUTILIZÁVEL (agora) | Baixa em runtime o pacote npm `9router` de `registry.npmjs.org` e roda Node; NEXCODE não tem sistema de providers; é download de JS de terceiro em runtime — exige revisão de segurança própria; **deferir** |
| 3.12 | **CodeGraph (binário externo)** — `data/env/CodeGraphManager.kt`, `CodeGraphMcp.kt`, `CodeGraphPatches.kt`, `tools/CodeGraphTools.kt` | ❌ NÃO REUTILIZÁVEL (binário) / 💡 ideia | Invoca o CLI externo `codegraph` (não empacotado; licença do upstream não verificada aqui). O substituto reutilizável é o RepoMap (§3.13) |
| 3.13 | **RepoMap estilo Aider** — `repomap/RepoMapGenerator.kt`, `RepoSymbolExtractor.kt`, `RepoMapCache.kt` | ✅ REUTILIZÁVEL | Kotlin puro, sem dependências; gera outline do repo em 3 tiers com orçamento de caracteres — é o "grafo de projeto" do redesign, sem binário externo |
| 3.14 | **Diffs estilo Aider + FuzzyEdit** — `tools/PatchTools.kt` (`multi_edit`), `tools/FuzzyEdit.kt`, `ui/common/VisualDiffViewer.kt`, `ui/chat/ChatFileDiffSheet.kt`, `ui/files/ChangesScreen.kt` | ✅ REUTILIZÁVEL | Edição tolerante a drift de whitespace, viewer lado a lado/inline com gutters duplos — é o sistema de diffs do redesign |
| 3.15 | **Checkpoints / rewind** — `data/CheckpointStore.kt`, `data/WorkspaceFileHistory.kt`, `data/db/CheckpointEntity`, `tools/FileHistoryTools.kt` | 🔶 ADAPTÁVEL | Snapshots pré-edição por turno + rewind total/seletivo; acoplado ao Room deles — adaptar ao armazenamento do NEXCODE |
| 3.16 | **Política de shell + redator de segredos** — `tools/ShellPolicy.kt` (716 lin.), `tools/SecretRedactor.kt`, `data/env/PhoneCommandRisk.kt`, `PhoneControlGate.kt` | ✅ REUTILIZÁVEL | Lógica de confinamento ao workspace e redação de segredos; adaptar nomes de workspace/papéis ao NEXCODE |
| 3.17 | **Motor do agente** — `agent/AgentEngine.kt` (2.915 lin.), `RunManager.kt` (1.973 lin.), `tools/Tool.kt` + 72 ferramentas | 💡 INSPIRAÇÃO / ❌ porte direto | Profundamente acoplado a chat/LLM/Room/settings deles; **não portar**. Extrair padrões: `TodoStore.kt`, `GoalJudge.kt`, `SectionSteps.kt`, `ToolFailurePolicy.kt`, `RetryPolicy.kt`, `StreamRetrier.kt` |
| 3.18 | **Plan mode / subagentes / metas** — `agent/SubagentRuns.kt`, `SubagentConfiguration.kt`, `TodoStore.kt`, `GoalJudge.kt`, `agent/TaskControl.kt`, `Steering.kt`, `SideQuestions.kt` | 🔶 ADAPTÁVEL (padrões) | Conceitos (plano → passos → verificação → goal-judge) são o modelo do agente do redesign; implementar do zero no NEXCODE usando estes como referência de contrato |
| 3.19 | **Editor sora-editor** — `io.github.Rosemoe.sora-editor:editor:0.23.6` + `ui/files/CodeEditorScreen.kt`, `SmartEditorController.kt`, `CodeTokenizer.kt`, `BasicCodeLanguage.kt`, `MaterialCompletionAdapter.kt`, `EditorBufferViewModel.kt` | 🔶 ADAPTÁVEL | É o "editor de produção" previsto em `docs/ARCHITECTURE.md` (fronteira nº 2). sora-editor é **View**, não Compose — integrar via `AndroidView`. Apache-2.0. Não substitui o editor Fase A de imediato; avaliar lado a lado |
| 3.20 | **Ferramentas de linguagem offline** — `assets/editor-tools/` (`engine.js`, `host.js`, `index.html`) | 🔶 ADAPTÁVEL | Completion/outline/rename/formatação offline via WebView + TypeScript embutido; reutilizável como asset, mas exige a ponte WebView↔Kotlin deles (`ui/files/*`) |
| 3.21 | **Navegador / preview (Eruda)** — `browser/BrowserController.kt`, `OffscreenBrowserHost.kt`, `ui/chat/components/WebPreviewSheet.kt` (Eruda via CDN, lin. 142–155) | 🔶 ADAPTÁVEL | WebView + captura offscreen é a base da Fase H (live preview). **Eruda é carregado de CDN** (requer rede; MIT upstream) — para o NEXCODE, empacotar localmente em vez de CDN |
| 3.22 | **browser-use** | ❌ NÃO EXISTE no código | Só citado como inspiração no README ("Acknowledgements"). A automação real de navegador é WebView própria, não browser-use (Python). Não há o que portar |
| 3.23 | **Plugins** — `plugins/` (10 arquivos), `docs/configuration/plugin-manager.md` | 🔶 ADAPTÁVEL (deferir) | Instala de npm/GitHub/marketplaces/arquivo; exige registro de ferramentas que o NEXCODE não tem. **Fase posterior** ao agente mínimo |
| 3.24 | **Skills empacotadas** — `assets/skills/*` (~20 skills Markdown) | ✅ REUTILIZÁVEL (conteúdo) | `android-build`, `git`, `linux-env`, `plan`, `review`, `systematic-debugging`, `test-driven-development` etc. são texto MIT — adaptar nomes/caminhos e embutir como assets do NEXCODE |
| 3.25 | **GitHub** — `github/` (5 arquivos), `tools/GitTools.kt`, `GitHubTools.kt`, `GitHubPullRequestTool.kt` | 🔶 ADAPTÁVEL | Device Flow OAuth sem client secret + git via toolchain Linux; depende do Linux env (Fase D). Deferir até a Fase D estar funcional |
| 3.26 | **Provedores LLM / chat** — `llm/` (37 arquivos), `core/` (30) | ❌ NÃO REUTILIZÁVEL (agora) | O NEXCODE ainda não tem registro de providers nem cofre de credenciais (fronteira nº 3 da ARCHITECTURE.md). A Fase B precisa primeiro do desenho próprio (Groq etc.); o código deles é referência de contrato, não base |
| 3.27 | **UI de chat / rich responses / temas** — `ui/chat/` etc. (325 arquivos) | ❌ NÃO REUTILIZÁVEL | Escala errada: é um app de chat completo, não um IDE. Aproveitar só padrões visuais pontuais (ex.: `ui/common/VisualDiffViewer.kt`, cartões de ferramenta) |
| 3.28 | **Telegram / assistente sobre apps / automações / lembretes / voz** | ❌ NÃO REUTILIZÁVEL | Fora do escopo de um IDE; não copiar |
| 3.29 | **Backup/restore, memória, settings expressivas** | 💡 INSPIRAÇÃO | Conceitos úteis p/ Settings do NEXCODE, sem código a portar agora |

### 3.30 Regra geral de adaptação (vale para todos os itens ✅/🔶)

1. **SAF vs caminho real:** o AndroidHarness trabalha com `java.io.File` e caminhos
   reais; o NEXCODE trabalha com SAF (`content://`). Todo módulo reutilizado que toca
   em arquivos precisa passar pela **estratégia de staging** já definida em
   `docs/ARCHITECTURE.md` ("SAF to build tools"): copiar só os fontes necessários
   para armazenamento privado do app, preservar caminhos relativos, sincronizar
   saídas de volta, nunca sobrescrever silenciosamente.
2. **Sem root presumido:** nada do que for portado pode exigir root; Shizuku/ADB são
   opt-in, e o tier app-uid (toybox/Linux) é o fallback.
3. **Dependências novas no NEXCODE** (a avaliar na implementação, não aqui):
   OkHttp, kotlinx-serialization, commons-compress, xz, Shizuku API, sora-editor —
   todas permissivas, mas cada uma precisa de checagem `minCompileSdk` contra o
   compileSdk 36 do NEXCODE antes de entrar no `build.gradle.kts`.

---

## 4. Viabilidade das inspirações do master prompt (com base no código real)

| Inspiração | Veredito | Evidência (arquivo/módulo de origem) |
|---|---|---|
| **Terminal PTY real** | **IMPLEMENTABLE** | `terminal/Pty.kt` + `app/src/main/cpp/pty.cpp`: PTY de verdade (`/dev/ptmx`, fork, controlling terminal, `TIOCSWINSZ`, `waitpid`, Ctrl+C → SIGINT, SIGWINCH). `terminal/TerminalEmulator.kt` é um emulador VT xterm completo (grade, scrollback 3.000 linhas, cursor, modos mouse). `terminal/TerminalSession.kt` mantém a sessão viva fora da tela. Requer: NDK no build do NEXCODE (hoje inexistente) + `CMakeLists.txt` equivalente. |
| **Pocket Linux / PRoot** | **PARTIAL** | **Não existe PRoot neste código** (grep por `proot`: zero ocorrências). O que existe é o **prefix Termux**: `data/env/LinuxEnvironment.kt` baixa `.deb`s do repositório Termux, extrai com commons-compress, reescreve shebangs (`/data/data/com.termux/...` → prefix do app) e symlinks. É "Pocket Linux" funcional sem PRoot e sem root. Classificação: o redesign deve mirar **Termux-prefix (como o AndroidHarness)**, não PRoot — PRoot precisaria de outra fonte. |
| **Shizuku** | **IMPLEMENTABLE** | `data/env/ShizukuManager.kt` (751 lin.) + `ShizukuCompat*` + `data/env/HarnessUserService.kt` + `app/src/main/aidl/.../IHarnessService.aidl`; dep `dev.rikka.shizuku:api:provider:13.1.5` (Apache-2.0). Cobre detecção de estado, binding, execução privilegiada e fallback. É a Fase F do NEXCODE, desbloqueada por este código. |
| **Modelos locais (llama.cpp / GGUF)** | **PARTIAL** | `local/LocalNative.kt` + `cpp/local_model.cpp` + `cpp/local_chat.cpp` + `cpp/safetensors_import.cpp`; llama.cpp **não está vendado** — é baixado em build via `FetchContent` (`CMakeLists.txt`, revisão `19cce6919992fdffd92e0ac152caaf1e2b8f254e`, SHA-256 fixado). CPU: implementável. GPU (Vulkan): **BLOCKED por ora** — exige NDK 27.2.12479018, `glslc` no host, `libggml-vulkan.so` como módulo dynamic-feature (`local_gpu/`) e download verificado por hash; 32-bit recebe stub (`local_unavailable.cpp`). `local/LocalModelManager.kt` (811 lin.) é acoplado aos providers/settings deles — adaptar, não copiar. |
| **CodeGraph** | **PARTIAL** (via RepoMap, não via binário) | `data/env/CodeGraphManager.kt` invoca o CLI externo `codegraph --no-color init/sync/index` — binário **não empacotado** no repo, licença do upstream não verificada aqui. O que é reutilizável de verdade é o **RepoMap em Kotlin puro** (`repomap/*`, §3.13), que entrega o mesmo valor (outline de símbolos p/ contexto do agente) sem dependência externa. |
| **sora-editor** | **IMPLEMENTABLE** | Dep `io.github.Rosemoe.sora-editor:editor:0.23.6` (Apache-2.0) + integração em `ui/files/CodeEditorScreen.kt`, `SmartEditorController.kt`, `CodeTokenizer.kt`, `BasicCodeLanguage.kt`, `MaterialCompletionAdapter.kt`. Ressalva: é **View-based** — no NEXCODE (Compose) entra via `AndroidView`, e a API de Material3 1.5 deles não existe no BOM 2025.09.01 do NEXCODE. |
| **Eruda** | **PARTIAL** | `ui/chat/components/WebPreviewSheet.kt:142-155` injeta Eruda via **CDN** (requer rede; MIT upstream). Para o NEXCODE (Fase H), a ideia é válida, mas o correto é **empacotar o script localmente** em vez de CDN. |
| **browser-use** | **BLOCKED** (não existe no código) | Citado só nos "Acknowledgements" do README como inspiração. A automação real é WebView própria (`browser/BrowserController.kt`, `OffscreenBrowserHost.kt`) + fetch HTTP (`tools/*`). Não há código browser-use a portar; o redesign deve tratar "browser-use" como **inspiração de UX**, não como dependência. |
| **Agente com plano / passos / permissões / checkpoints** | **IMPLEMENTABLE** (como desenho; código parcial) | Plano/passos: `agent/TodoStore.kt`, `agent/TaskControl.kt`, `tools/SectionSteps.kt`; metas com juiz: `agent/GoalJudge.kt`; permissões: `agent/GrantPersistence.kt`, `RememberedGrants.kt`, `data/env/DeviceAccessPolicy.kt`, `tools/ShellPolicy.kt`; checkpoints/rewind: `data/CheckpointStore.kt`, `data/WorkspaceFileHistory.kt`, `tools/FileHistoryTools.kt`. O motor completo (`AgentEngine.kt` + `RunManager.kt`, ~4.900 linhas) **não** deve ser portado — implementar o agente do NEXCODE do zero usando estes arquivos como **referência de contrato**. |
| **Diffs estilo Aider** | **IMPLEMENTABLE** | `tools/PatchTools.kt` (`multi_edit` atômico, falha se `old_string` ausente/ambíguo) + `tools/FuzzyEdit.kt` (tolerante a drift de whitespace) + `ui/common/VisualDiffViewer.kt` (lado a lado/inline, gutters duplos) + `ui/files/ChangesScreen.kt` (tracking por chat + rewind). É o sistema de diffs do redesign, pronto para adaptar. |

---

## 5. Lista exata de reuso recomendado

Ordem de prioridade para o redesign. "Origem" é o caminho completo dentro de
`~/workspace/androidharness-4.1/AndroidHarness-4.1-release/`.

### 5.1 Terminal PTY real (Fase C — maior desbloqueio)

| Campo | Valor |
|---|---|
| **O quê** | PTY real + emulador VT xterm + sessão interativa |
| **Origem** | `app/src/main/java/com/androidharness/app/terminal/Pty.kt`, `app/src/main/java/com/androidharness/app/terminal/TerminalEmulator.kt`, `app/src/main/java/com/androidharness/app/terminal/TerminalSession.kt`, `app/src/main/java/com/androidharness/app/terminal/KeyEncoder.kt`, `app/src/main/java/com/androidharness/app/terminal/WcWidth.kt`, `app/src/main/java/com/androidharness/app/terminal/CellStyle.kt`, `app/src/main/cpp/pty.cpp`, `app/src/main/cpp/CMakeLists.txt` (só o alvo `harness_pty`) |
| **Como adaptar** | Copiar `Pty.kt`/`TerminalEmulator.kt`/`TerminalSession.kt`/`KeyEncoder.kt`/`WcWidth.kt`/`CellStyle.kt` quase sem alteração (Kotlin puro, exceto JNI). Criar no NEXCODE o bloco CMake + NDK (hoje inexistente) só com o alvo PTY; renomear a lib JNI (`harness_pty` → `nexcode_pty`) e ajustar o `System.loadLibrary`. Religar `TerminalSession` ao contrato `TerminalSessionManager` (`core/runtime/RuntimeContracts.kt`) em vez de `RunManager`/`LinuxEnvironmentManager`. UI: adaptar `ui/terminal/TerminalScreen.kt` + `TerminalCanvasView.kt` ao tema do NEXCODE. |
| **O que a implementação deve fazer** | (1) Adicionar NDK + CMake ao build; (2) portar os 6 arquivos Kotlin + `pty.cpp`; (3) implementar `TerminalSessionManager` sobre `Pty`; (4) teste: abrir shell, `Ctrl+C`, resize, comando interativo (ex.: `top`/`vim` mínimo) no dispositivo Android físico. |

### 5.2 Pocket Linux Termux-prefix (Fase D)

| Campo | Valor |
|---|---|
| **O quê** | Instalação do toolchain Linux (bash, git, python, node) via pacotes Termux |
| **Origem** | `app/src/main/java/com/androidharness/app/data/env/LinuxEnvironment.kt` (2.076 lin.), com `PackageIndex`/`TermuxLinkRewrite` no mesmo arquivo; `app/src/main/java/com/androidharness/app/data/env/PackageMirrors.kt`, `app/src/main/java/com/androidharness/app/data/env/PackageInstallStatus.kt` |
| **Como adaptar** | É o arquivo mais trabalhoso da lista: extrair `PackageIndex` (parser do índice Debian), `TermuxLinkRewrite` (reescrita de symlinks/shebangs) e o instalador, removendo dependências de `SettingsRepository`, `WorkManager` e do `ShellPolicy` deles; plugar no `PocketLinuxRuntime` (`core/runtime/RuntimeContracts.kt`). Deps novas: OkHttp, commons-compress, xz (todas Apache-2.0; checar `minCompileSdk` p/ compileSdk 36). Não embutir `.deb`s no repo/APK — download em runtime, como eles fazem. |
| **O que a implementação deve fazer** | (1) Portar em fatias testáveis (parser → extração → reescrita → instalação); (2) instalar `bash`, `git`, `python`, `node` no dispositivo Android físico e rodar `git --version`/`python3 --version` no prefix; (3) documentar mirrors e o tamanho do download. |

### 5.3 Build tools Android (Fase E)

| Campo | Valor |
|---|---|
| **O quê** | Localização de JDK, reparo de launchers d8/r8/apksigner, download verificado de `android.jar` |
| **Origem** | `app/src/main/java/com/androidharness/app/data/env/AndroidBuildToolchain.kt`, `app/src/main/java/com/androidharness/app/data/env/AndroidBuildToolsSetup.kt`, `app/src/main/java/com/androidharness/app/data/env/AndroidSdk.kt` |
| **Como adaptar** | Copiar quase direto: são `object`/`class` pequenos, Kotlin puro + OkHttp + `java.util.zip`. `AndroidSdkRepository.SUPPORTED_API = 26..36` (default 35) já casa com o NEXCODE. Ligar ao toolchain manager previsto na fronteira nº 5 de `docs/ARCHITECTURE.md` (downloads assinados/com checksum + manifesto de versões). Atenção: isto instala **só** `android.jar`; Gradle/JDK/d8/aapt2 vêm do pacote Termux (§5.2) — o build engine completo do NEXCODE precisa dos dois. |
| **O que a implementação deve fazer** | (1) Portar os 3 arquivos; (2) expor status (Java home, D8, apksigner) na UI; (3) teste: baixar `android.jar` API 35 com verificação SHA-1 no dispositivo Android físico. |

### 5.4 Shizuku (Fase F)

| Campo | Valor |
|---|---|
| **O quê** | Acesso shell privilegiado (UID shell) sem root, via app Shizuku |
| **Origem** | `app/src/main/java/com/androidharness/app/data/env/ShizukuManager.kt`, `app/src/main/java/com/androidharness/app/data/env/ShizukuCompatClient.kt`, `app/src/main/java/com/androidharness/app/data/env/ShizukuCompatMain.kt`, `app/src/main/java/com/androidharness/app/data/env/ShizukuCompatProtocol.kt`, `app/src/main/java/com/androidharness/app/data/env/ShizukuServiceBinding.kt`, `app/src/main/java/com/androidharness/app/data/env/HarnessUserService.kt`, `app/src/main/aidl/com/androidharness/app/IHarnessService.aidl`, `app/src/main/java/com/androidharness/app/data/env/ShizukuConnectionFailure.kt` |
| **Como adaptar** | Adicionar deps `dev.rikka.shizuku:api:provider:13.1.5` (Apache-2.0; checar `minCompileSdk`). Portar o manager e o serviço AIDL com o package do NEXCODE; simplificar o `ShizukuCompat*` (protocolo de compatibilidade) só se o NEXCODE precisar dele — avaliar na implementação. O fluxo de permissão/UX (Settings → Terminal & device) deve ser redesenhado para o NEXCODE, não copiado. |
| **O que a implementação deve fazer** | (1) Portar manager + AIDL; (2) teste no dispositivo Android físico com Shizuku instalado: `id -u` retornando `2000` (shell) via NEXCODE; (3) fallback documentado quando Shizuku não está instalado (tier app-uid). |

### 5.5 Diffs estilo Aider + rewind (transversal — agente e editor)

| Campo | Valor |
|---|---|
| **O quê** | Aplicação de edições multi-arquivo tolerante a drift + visualizador de diff + rewind |
| **Origem** | `app/src/main/java/com/androidharness/app/tools/PatchTools.kt` (`multi_edit`), `app/src/main/java/com/androidharness/app/tools/FuzzyEdit.kt`, `app/src/main/java/com/androidharness/app/ui/common/VisualDiffViewer.kt`, `app/src/main/java/com/androidharness/app/ui/chat/ChatFileDiffSheet.kt`, `app/src/main/java/com/androidharness/app/ui/files/ChangesScreen.kt`, `app/src/main/java/com/androidharness/app/data/CheckpointStore.kt`, `app/src/main/java/com/androidharness/app/data/WorkspaceFileHistory.kt`, `app/src/main/java/com/androidharness/app/tools/FileHistoryTools.kt` |
| **Como adaptar** | `FuzzyEdit.kt` e a lógica de `PatchTools.kt` são portáveis com pouca alteração (remover o envelope `Tool`/JSON Schema deles; expor como funções do NEXCODE). `VisualDiffViewer.kt` precisa de adaptação às APIs do Material3 1.4.0 do NEXCODE. `CheckpointStore.kt`/`WorkspaceFileHistory.kt` dependem do Room deles — reimplementar a persistência sobre o armazenamento do NEXCODE, mantendo o **contrato** (snapshot pré-edição por turno, rewind total/seletivo, verificação de preview antes do undo). Respeitar a regra SAF/staging (§3.30). |
| **O que a implementação deve fazer** | (1) Portar `FuzzyEdit` + `multi_edit` como núcleo de aplicação de diffs do agente; (2) portar/adaptar o diff viewer; (3) implementar checkpoints com rewind; (4) testes unitários de `FuzzyEdit` (ambíguo, ausente, drift de whitespace) — padrão já existente no NEXCODE (Fase A tem 7 arquivos de teste). |

### 5.6 RepoMap / grafo de projeto (Fase B — contexto do agente)

| Campo | Valor |
|---|---|
| **O quê** | Outline compacto do repositório (arquivos + símbolos) com orçamento de caracteres |
| **Origem** | `app/src/main/java/com/androidharness/app/repomap/RepoMapGenerator.kt`, `app/src/main/java/com/androidharness/app/repomap/RepoSymbolExtractor.kt`, `app/src/main/java/com/androidharness/app/repomap/RepoMapCache.kt` |
| **Como adaptar** | Copiar os 3 arquivos praticamente sem alteração (Kotlin puro, zero dependências Android). Estender o extrator p/ Kotlin/Java se necessário (o deles cobre as linguagens do agente). Alimentar o contexto do agente da Fase B e a tela de grafo de projeto do redesign. |
| **O que a implementação deve fazer** | (1) Portar os 3 arquivos; (2) teste unitário com o próprio repo do NEXCODE (tiers 1/2/3 + teto de caracteres); (3) plugar no prompt do agente. |

### 5.7 Política de shell + redator de segredos (Fase B/C/D — segurança)

| Campo | Valor |
|---|---|
| **O quê** | Confinamento do shell ao workspace + redação de segredos antes de enviar ao modelo |
| **Origem** | `app/src/main/java/com/androidharness/app/tools/ShellPolicy.kt` (716 lin.), `app/src/main/java/com/androidharness/app/tools/SecretRedactor.kt`, `app/src/main/java/com/androidharness/app/data/env/PhoneCommandRisk.kt`, `app/src/main/java/com/androidharness/app/data/env/DeviceAccessPolicy.kt` |
| **Como adaptar** | Portar a lógica de classificação de caminhos/comandos e o redator, trocando os conceitos de workspace deles (`WorkspaceFs`, tiers) pelos do NEXCODE (SAF + staging). Revisar contra `docs/SECURITY_MODEL.md` do NEXCODE antes de adotar — onde houver conflito, vale o SECURITY_MODEL do NEXCODE. |
| **O que a implementação deve fazer** | (1) Portar `ShellPolicy`/`SecretRedactor` como camada obrigatória sobre **todo** comando do agente/terminal; (2) testes unitários de negação (fora do workspace, segredo no output). |

### 5.8 Editor sora-editor (Fase A — hardening / editor de produção)

| Campo | Valor |
|---|---|
| **O quê** | Editor de código com gutter, undo/redo, busca, completion (View) |
| **Origem** | Dep `io.github.Rosemoe.sora-editor:editor:0.23.6` (Apache-2.0) + `app/src/main/java/com/androidharness/app/ui/files/CodeEditorScreen.kt`, `app/src/main/java/com/androidharness/app/ui/files/SmartEditorController.kt`, `app/src/main/java/com/androidharness/app/ui/files/CodeTokenizer.kt`, `app/src/main/java/com/androidharness/app/ui/files/BasicCodeLanguage.kt`, `app/src/main/java/com/androidharness/app/ui/files/MaterialCompletionAdapter.kt`, `app/src/main/java/com/androidharness/app/ui/files/EditorBufferViewModel.kt` |
| **Como adaptar** | Avaliar lado a lado com o editor Fase A do NEXCODE (que já tem abas, undo/redo, highlighting, autocomplete, busca/substituir, diagnósticos). sora-editor é View → `AndroidView` no Compose. Não substituir o editor atual sem uma decisão do mantenedor do projeto; o valor imediato é o **tokenizer/linguagens** e o **controller de edição** como referência. Checar `minCompileSdk` da 0.23.6 contra compileSdk 36. |
| **O que a implementação deve fazer** | (1) Spike: sora-editor em `AndroidView` abrindo um `.kt` do workspace SAF (via staging); (2) comparar memória/performance com o editor Fase A; (3) decisão documentada antes de adotar. |

### 5.9 Skills empacotadas (conteúdo — Fase B)

| Campo | Valor |
|---|---|
| **O quê** | Skills em Markdown prontas (build Android, git, linux-env, plan, review, debugging sistemático, TDD…) |
| **Origem** | `app/src/main/assets/skills/*` (ex.: `android-build/SKILL.md` + `references/` + `templates/`, `git/`, `linux-env/`, `plan/`, `review/`, `systematic-debugging/`, `test-driven-development/`) |
| **Como adaptar** | Copiar os arquivos `.md` relevantes como assets do NEXCODE, ajustando nomes de comandos/caminhos ao NEXCODE e removendo referências ao `harness.json`/comandos próprios deles. São texto sob MIT — incluir a atribuição (§1.4). |
| **O que a implementação deve fazer** | (1) Selecionar as skills úteis (começar por `android-build`, `plan`, `systematic-debugging`); (2) adaptar e embutir; (3) plugar no sistema de skills/slash commands do redesign. |

### 5.10 Referência de contrato do agente (Fase B — desenho, não porte)

| Campo | Valor |
|---|---|
| **O quê** | Contratos de plano/passos/metas/permissões/checkpoints como referência de desenho |
| **Origem** | `app/src/main/java/com/androidharness/app/agent/TodoStore.kt`, `app/src/main/java/com/androidharness/app/agent/GoalJudge.kt`, `app/src/main/java/com/androidharness/app/agent/TaskControl.kt`, `app/src/main/java/com/androidharness/app/agent/Steering.kt`, `app/src/main/java/com/androidharness/app/agent/SideQuestions.kt`, `app/src/main/java/com/androidharness/app/tools/SectionSteps.kt`, `app/src/main/java/com/androidharness/app/agent/GrantPersistence.kt`, `app/src/main/java/com/androidharness/app/agent/RememberedGrants.kt`, `app/src/main/java/com/androidharness/app/agent/RetryPolicy.kt`, `app/src/main/java/com/androidharness/app/agent/ToolFailurePolicy.kt`, `app/src/main/java/com/androidharness/app/agent/StreamRetrier.kt`, `app/src/main/java/com/androidharness/app/agent/SubagentRuns.kt`, `app/src/main/java/com/androidharness/app/agent/SubagentConfiguration.kt` (+ `repowiki/14-agent-execution-engine.md`, `15-run-lifecycle-recovery-and-verification.md`, `19-subagents.md`, `20-todos-steering-and-side-questions.md` como documentação) |
| **Como adaptar** | **Não copiar** `AgentEngine.kt`/`RunManager.kt`. Usar os arquivos pequenos acima como especificação de comportamento e implementar o agente do NEXCODE do zero sobre os contratos de `core/runtime/` + `core/ai/AiProvider.kt`. |
| **O que a implementação deve fazer** | (1) Escrever o desenho do agente do NEXCODE espelhando os estados (plano → passos → verificação → goal-judge → rewind); (2) implementar por fatias com testes. |

### Itens explicitamente fora desta lista (não reutilizar agora)

- **9Router** (`router/`): download de JS de terceiro em runtime + exige providers; deferir.
- **CodeGraph binário** (`data/env/CodeGraphManager.kt`): substituído pelo RepoMap (§5.6).
- **Root direto** (libsu, `RootManager.kt` etc.): fora do escopo, sem root presumido.
- **Dhizuku/Device Owner**: nicho; reavaliar só sob pedido.
- **GPU local** (`local_gpu/`, Vulkan): adiar para depois do CPU local funcionando.
- **Motor do agente completo, UI de chat, Telegram, voz, automações**: fora do escopo de um IDE.
- **browser-use**: não existe no código; só inspiração de UX.

---

## 6. Ordem sugerida de implementação (para o coordenador do redesign)

1. **Segurança primeiro** (§5.7 — `ShellPolicy`/`SecretRedactor`): é pré-requisito de tudo que executa comandos.
2. **Terminal PTY** (§5.1) + **RepoMap** (§5.6) + **diffs/rewind** (§5.5): desbloqueiam Fase C e o núcleo do agente.
3. **Pocket Linux** (§5.2) → **build tools** (§5.3): Fases D e E, nesta ordem (build tools dependem do prefix Linux).
4. **Shizuku** (§5.4) + **Wireless ADB** (opcional, §3.7): Fase F, depois do terminal funcionando no tier app-uid.
5. **sora-editor — spike** (§5.8) e **skills** (§5.9): em paralelo, sem bloquear o resto.
6. **Agente** (§5.10): por último, sobre todas as camadas acima, usando os contratos como referência.
7. **Deferidos**: 9Router, CodeGraph binário, GPU local, plugins, GitHub — só após o núcleo acima estar verde no dispositivo Android físico.

## 7. Riscos e ressalvas

- **compileSdk 37 vs 36 (§2):** nenhum arquivo portado pode trazer dependências do BOM 2026.08.00 / Material3 1.5.0-alpha26 / activity 1.12.4 / lifecycle 2.9.4. Checar cada import Compose/Material3 contra o BOM 2025.09.01 do NEXCODE.
- **NDK ausente no NEXCODE:** o PTY (§5.1) e a inferência local (§3.10) exigem NDK + CMake; o NEXCODE hoje não tem nenhum dos dois. O NDK fixado deles é o 27.2.12479018.
- **llama.cpp não está no ZIP:** é baixado em tempo de build via `FetchContent` (revisão + SHA-256 fixados no `CMakeLists.txt`). O build do NEXCODE precisará de rede na primeira compilação e do mesmo pin.
- **Termux packages são runtime, não bundle:** não commitar `.deb`s; o instalador baixa do repositório Termux. Verificar mirrors e licenças por pacote se o NEXCODE vier a redistribuir algo (hoje não é o caso).
- **SAF:** todo acesso a arquivo portado passa pelo staging (§3.30); nenhum código do AndroidHarness pode receber um `content://` URI diretamente.
- **NEXCODE sem licença:** antes de qualquer publicação, decidir a licença (`LICENSE-DECISION.md`) e incluir a atribuição MIT do AndroidHarness (§1.4) junto com os avisos das demais dependências.
- **O que esta investigação NÃO fez:** não compilou o AndroidHarness, não executou nenhum teste dele, não verificou em aparelho nenhum comportamento reutilizado. Todo item ✅/🔶 aqui é viabilidade **por leitura de código**, a confirmar na implementação com testes no dispositivo Android físico — como exige o padrão do projeto ("nunca afirmar correção sem prova no aparelho").

---

*Fim do relatório. Arquivo único entregue: `docs/ANDROIDHARNESS-REUSE.md`. Nenhum
arquivo do NEXCODE ou do AndroidHarness foi modificado.*
