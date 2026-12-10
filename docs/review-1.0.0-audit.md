# Auditoria — NEXCODE Studio 1.0.0 (FASE 1, Revisão Geral)

- **Data:** 2026-12-09
- **Árvore auditada:** `~/workspace/nexcode-studio-1.0.0/` (base 0.9.9 vc 14 + QA, versão já bumpada para **1.0.0 vc 15**, `app/build.gradle.kts:38-39`)
- **Escopo:** somente leitura + especificação. **Nenhum arquivo de código-fonte foi modificado** nesta fase; este documento é o único artefato escrito.
- **Método:** leitura direta do código-fonte (`app/src/main`, 88 arquivos Kotlin + `pty.cpp`), rastreamento de chamadas de ponta a ponta (UI → ViewModel → motor → I/O), confronto com `docs/audit-0.9.9/` (7 arquivos), `RELATORIO_QA.md` e `AUDITORIA_FINAL.md`, e varredura textual de `TODO/FIXME/XXX/HACK/NotImplementedError` (0 ocorrências em `app/src/main` e `app/src/test`, confirmando o QA).
- **Limite desta auditoria:** análise **estática** apenas. Gradle, JUnit completo, lint, APK e aparelho (dispositivo Android físico) não foram executados aqui — subagente depth 2 tem TCP Java bloqueado e não há SDK nesta sessão. "Real" abaixo significa *implementado de ponta a ponta no código-fonte e rastreado até a chamada*; "verificado em aparelho" continua pendente para quase tudo (gates da 1.0.0 em `docs/ROADMAP.md`).
- **Ressalva de base:** os relatórios em `docs/audit-0.9.9/` declaram base de análise **0.9.3.1**, não o snapshot 0.9.9 (o próprio QA, §7, alerta isso). Onde este documento afirma que um achado 0.9.9 está corrigido, a afirmação vem do código atual lido aqui, não do relatório antigo.

## Resumo executivo

| Estado | Contagem |
|---|---|
| **Real** (implementado de ponta a ponta no código) | **16** |
| **Parcial** (existe e funciona, mas incompleto, limitado ou com resíduo documentado) | **14** |
| **Stub** (presente mas não executa / decorativo) | **2** |
| **Falso** (afirmação sem correspondência no código) | **0 no código** — ver §1.3 (2 ressalvas documentais) |
| **Total inventariado** | **32** |

Conclusões principais:

1. Os três itens "NÃO IMPLEMENTADOS" da 0.3.0 **existem de verdade na base 0.9.9**: Build Engine (executa o `gradlew` real), APK Inspector (PackageManager + ZipFile reais) e live preview (WebView real, **só HTML**). Nenhum dos três é stub. O que falta é acabamento/escopo, não existência.
2. **R-7: NÃO remover o fallback sem AAD na 1.0.0** (§2). A migração depende do próprio fallback para ler os ciphertexts legados; removê-lo orfanaria chaves de quem atualiza direto da 0.9.3.x. O marcador `aad_migrated` é *write-only* (nenhum código de produção o lê) e só foi testado na função pura de agregação.
3. **Achado novo desta auditoria (regressão de M-06):** `preparePreviewAssets()` cria um diretório novo por refresh e **não apaga o anterior** — a afirmação do CHANGELOG 0.9.9 ("o diretório de preview anterior é apagado quando o novo staging fica pronto") não corresponde ao código lido. A limpeza depende só do sweep de 24 h. Ver F-01 (§3).
4. Não há `TODO/FIXME`, mas há 3 `catch` vazios que engolem erros silenciosamente e 1 buraco de marcador obsoleto na migração AAD (§3).
5. Nenhuma proteção 0.9.9/QA foi enfraquecida nesta fase (nada foi alterado); §4 lista o que a implementação **não deve tocar**.

---

## 1. Inventário de pendências — estado real + viabilidade

Critério: **real** = cadeia completa rastreada (entrada de UI → ViewModel → motor → efeito observável); **parcial** = cadeia existe mas é limitada por desenho, escopo ou resíduo conhecido; **stub** = símbolo presente sem execução; **falso** = o código contradiz uma afirmação feita sobre ele. "Viável na 1.0.0" = completável sem inventar funcionalidade falsa e sem quebrar proteções 0.9.9/QA; "não viável" = exige aparelho, decisão do mantenedor ou escopo fora da missão.

### 1.1 Os três itens da 0.3.0 — veredito

| Item (0.3.0: "NÃO IMPLEMENTADO") | Estado na base 0.9.9 | Evidência de ponta a ponta | Viabilidade na 1.0.0 |
|---|---|---|---|
| **Build Engine** | **REAL** (só debug) | `NexcodeViewModel.requestBuild()` (`ui/state/NexcodeViewModel.kt:1206-1271`) → `WorkspaceRepository.stageWorkspace()` (`core/storage/WorkspaceRepository.kt:208`, exclui sensíveis) → `AndroidOnDeviceBuildEngine.build()` (`core/env/AndroidOnDeviceBuildEngine.kt:50-160`) executa o `gradlew` real do projeto (`sh gradlew --no-daemon assembleDebug`, timeout 60 min, kill por grupo de processos, M-15) → APK copiado → `WorkspaceRepository.storeBuildArtifact()` (`core/storage/WorkspaceRepository.kt:325-360`, verificação SHA-256 da cópia, apaga em mismatch) → exportado ao workspace via SAF. Falha em vez de simular sucesso quando faltam JDK/SDK/Build Tools (linhas 60-79). | Completar **parcialmente**: build release / instalar / rodar APK são trabalho real viável, mas "instalar e rodar" exige decisão de UX + aparelho; ver P-01. |
| **APK Inspector** | **REAL** | `NexcodeApp.kt:160,176,315` (destino `APK_INSPECTOR` acessível do TopBar e da paleta) → `ApkInspectorScreen` → `ApkInspector.inspect()` (`feature/apkinspector/ApkInspector.kt:27-100`): cópia p/ temp privado com teto de 512 MiB, `ApkArchiveReader.read()` (limites: 100 mil entradas, nomes ≤1024 chars, manifesto ≤16 MiB, rejeita duplicados, multidex ordenado) + `PackageManager.getPackageArchiveInfo` (permissões, activities, services, receivers, providers, certificados SHA-256). Temp apagado em `finally`. | Viável: nada pendente no código; falta só validação em aparelho com APKs reais. |
| **Live preview além de Markdown** | **REAL para HTML; PARCIAL como "preview"** | Aba `PREVIEW` (`ui/NexcodeApp.kt:715-727,764`) → `PreviewPanel` (`ui/NexcodeApp.kt:1049-1075`) → `HtmlLivePreview` (`feature/editor/HtmlLivePreview.kt`) **somente se o arquivo termina em `.html`/`.htm`**; demais arquivos caem num painel informativo. WebView real com CSP injetada, `shouldOverrideUrlLoading → true`, assets servidos só de staging privado via `shouldInterceptRequest` + `PreviewAssetPolicy.isServableAsset` (M-07), console redigido (L-02), DOM storage limpo ao trocar arquivo/projeto (L-03). Texto é live (o `update` do `AndroidView` recarrega quando `html` muda); recursos exigem o botão "ATUALIZAR RECURSOS". | **Não viável completar "preview Compose/Android/Kotlin" nesta missão**: não existe renderizador nativo no app e inventar um seria funcionalidade falsa. O correto na 1.0.0 é documentar o escopo real (só HTML) e corrigir F-01. |

### 1.2 Inventário completo por superfície

#### REAL (16)

| # | Item | Evidência (cadeia completa) | Observação |
|---|---|---|---|
| R-01 | Build Engine — `assembleDebug` real | §1.1 | Só debug; ver P-01. |
| R-02 | APK Inspector | §1.1 | — |
| R-03 | Preview HTML | §1.1 | Só `.html/.htm`; ver P-02. |
| R-04 | Editor — abas, undo/redo, highlight, autocomplete, find/replace, salvar | `feature/editor/CodeEditor.kt` (267 L); `core/editor/Autocomplete.kt:12-76` (`suggest()` real, por linguagem); `EditHistory`, `FindReplace`, `OpenDocuments`; `NexcodeViewModel` `updateEditorText/saveCurrentFileInternal/undoEdit/redoEdit` (:928-1011); busca no editor ligada em `NexcodeApp.kt:887-950`. | — |
| R-05 | Terminal PTY nativo | `feature/terminal/TerminalEmulator.kt` (1106 L) + `app/src/main/cpp/pty.cpp` (rlimits NPROC 512 / AS 4 GiB / CPU 7200 s, M-10; `chdir` falho → `_exit(126)`, L-20); `TerminalManager.kt` (máx. 8 sessões); `TerminalSession.kt`. | Verificação em aparelho pendente. |
| R-06 | Pocket Linux — instalação + login proot reais | `PocketLinuxDistroInstaller.install()` (`core/env/PocketLinuxDistroInstaller.kt:38-131`): exige `python`/`proot`/`proot-distro` no prefixo, ≥512 MiB livres, `install --name … <tag>@<digest>`; `PocketLinuxDistribution` (`core/env/PocketLinuxDistribution.kt:8-52`) fixa digests OCI (Debian `sha256:3cda…afba2`, Ubuntu `sha256:a841…10edd`, M-03); `PocketLinuxRuntime.prepare()` (`core/env/PocketLinuxRuntime.kt:16-66`) roda `proot-distro login --isolated --bind <workspace>:/workspace`; `validateRootfs()` recusa symlinks e confere `etc/os-release` + manifesto. | Pin congelado em 2026-12-09; ver P-05. |
| R-07 | Instalação base Termux com GPG | `TermuxPackageInstaller.kt:52-76,291-419`: baixa `Release` + `Release.gpg`, `TermuxReleaseVerifier.verifyRelease()` verifica assinatura OpenPGP v4 RSA/SHA-256 contra chave fixada; `.deb` verificado por SHA-256 do índice autenticado (H-04). | GPG ao vivo nunca testado em aparelho (pendência QA §6.5). |
| R-08 | Instalação da plataforma Android SDK 36 | `core/env/AndroidSdk.kt`: parse de `repository2-3.xml`, download limitado, verificação de checksum, extração de `android.jar`; `AndroidBuildToolchain` (overlay de Build Tools nativo). | SHA-1 na prática; ver P-06. |
| R-09 | Agente — ciclo análise → proposta de diff → aprovação por hunk → checkpoint/rewind | `NexcodeViewModel.startAgentRun()` (:1486-1660): snapshot limitado do workspace (`collectAgentWorkspaceSnapshot`, :1380-1484) → `AgentWorkspaceContextBuilder` (exclui sensíveis, M-16) → `RepoMapGenerator` → chamada ao provedor (system prompt proíbe shell, :1570) → `AgentResponseParser.parse()` → `applyProposedDiff()` (:1698-1833, revalida hash do disco e workspace antes de aplicar, `UnifiedPatch`) → `rewindCheckpoint()` (:1880). Sem execução de shell no caminho do agente, por desenho. | Limites: ver P-04. |
| R-10 | Chat + provedores (SSE com tetos) | `core/ai/HttpAiProvider.kt:57-83`: `MAX_RESPONSE_CHARS = 200_000`, `MAX_STREAM_TOTAL_MS = 600_000` (M-01); erros centralizados e redigidos (`ProviderConfig.kt:38`, M-17); host desconhecido exige confirmação (M-02); HTTP só p/ Ollama localhost (L-11). | — |
| R-11 | Settings / provedores / vault | `feature/settings/SettingsScreen.kt` (647 L, todos os botões com ação — verificado: nenhum `onClick = {}` vazio fora de "Cancelar"/dismiss); `KeystoreProviderKeyVault` (AES-256-GCM + AAD em `put`, StrongBox-first com fallback TEE, M-05); `resolveSavedKeyRef` preserva `keyRef` na edição (H-01); `pruneOrphanedKeys`. | Ver §2 (R-7). |
| R-12 | Workspace SAF — abrir/CRUD/busca/staging | `WorkspaceRepository.kt` (988 L): `stageWorkspace` com filtro de sensíveis (M-06), `writeTextFile` com backup + re-leitura SHA-256 (M-08), `searchWorkspace`, `clearWorkspaceCaches`/`purgeExpiredStaging` (:137-156); `feature/explorer/ProjectExplorer.kt`, `feature/search/ProjectSearchScreen.kt` (busca real por nome/conteúdo). | — |
| R-13 | RepoMap / mapa do projeto (code graph) | `core/repomap/RepoMapGenerator.kt` + `RepoSymbolExtractor.kt` + `RepoMapCache.kt`; `NexcodeViewModel.buildCodeGraph/findUsages` (:1994-2059); `ui/components/CodeGraphPanel.kt`. | — |
| R-14 | Paleta de comandos | `core/palette/CommandPalette.kt:6` ("nenhum comando é placeholder") + lista (:19-42) e despacho em `NexcodeApp.kt:414` (`open-apk-inspector`, `build-project`, `agent-plan` etc., todos com executor). | — |
| R-15 | Execução privilegiada Shizuku | `INexcodeService.kt:124-134` (gate fail-closed, QA-01); `NexcodeUserService.kt` (`exec`/`spawnDetached` com cwd absoluto/canônico obrigatório, QA-02; `validateServerSide`; `ShellPolicy` com `scanScripts`, C-01/H-06); `NexcodeShizukuManager.kt:219-235` (preflight e execução usam o mesmo caminho canônico). | Bind por terceiro e UID real nunca testados em aparelho. |
| R-16 | Exportação do APK p/ o workspace | `storeBuildArtifact()` (`WorkspaceRepository.kt:325-360`) + `requestBuild()` (:1244). | Só APK de build; sem export de projeto; ver P-09. |

#### PARCIAL (14)

| # | Item | Estado real | Evidência | Viável na 1.0.0? |
|---|---|---|---|---|
| P-01 | Build Engine — só `assembleDebug` | Engine hardcode `assembleDebug` (`AndroidOnDeviceBuildEngine.kt:178-186`); não há caminho de release, instalação ou execução do APK no aparelho; `signingConfig` existe no Gradle (H-02) mas nenhum código a usa. | `AndroidOnDeviceBuildEngine.kt:178-186`; `NexcodeViewModel.requestBuild()` não oferece variantes. | **Viável (médio):** `assembleRelease` + instalar via `PackageInstaller` é trabalho delimitado; exige aparelho p/ validar. Não prometer "rodar o app" sem isso. |
| P-02 | Preview — só HTML | `PreviewPanel` só renderiza `.html/.htm` (`NexcodeApp.kt:1058`); não existe preview Compose/Android/Kotlin/Markdown renderizado. Markdown nem sequer tem aba de preview (só texto). | `NexcodeApp.kt:1049-1075` | **Não viável** completar outros previews (não há motor); viável: documentar o escopo e, se desejado, preview Markdown (baixo custo, WebView já existe) — decisão do mantenedor do projeto. |
| P-03 | Diagnósticos do editor — heurísticos | `EditorDiagnostics.analyze()` (`core/editor/EditorDiagnostics.kt:43-60`): só checa brackets desbalanceados, linhas >200 chars, trailing whitespace e newline final — com limitações documentadas no próprio arquivo. Não há diagnósticos de compilador Kotlin/Java nem LSP. | `core/editor/EditorDiagnostics.kt:1-28` | **Não viável** (LSP/compilador on-device fora de escopo); viável: rotular a aba como "Problemas (estáticos)" p/ não sugerir compilação. |
| P-04 | Agente — sem criação/remoção de arquivos, sem shell, sem verificação pós-patch | System prompt proíbe renames/novos arquivos/exclusões (:1570); `applyProposedDiff` não roda build nem testes após aplicar; o ciclo é único (análise → 1 proposta → aprovação manual), sem loop autônomo de correção. | `NexcodeViewModel.kt:1570,1698-1833` | **Viável (médio):** oferecer "compilar após aplicar" (reusa `requestBuild`) é delimitado; criar/excluir arquivos pelo agente é decisão de segurança — **não** ampliar sem aprovação explícita. |
| P-05 | Pocket Linux — pin OCI congelado; proot não é sandbox | Digests fixados em 2026-12-09 (`PocketLinuxDistribution.kt:30-51`); guest precisa de `apt upgrade` pós-instalação (comentário no próprio arquivo); `rewriteGuestPath` é best-effort/advisory (M-14, `NexcodeViewModel.kt:89`); proot documentado como conveniência, não sandbox (H-10). | `PocketLinuxDistribution.kt:8-28`; `AndroidOnDeviceBuildEngine.kt:9-17` (mesmo aviso p/ build) | **Viável (baixo):** documentar o procedimento de refresh do pin; **não viável** "endurecer proot" — não existe sandbox real no desenho. |
| P-06 | SDK — verificação SHA-1 na prática | `AndroidSdk.kt:39-46`: SHA-256 preferido quando publicado, mas o `repository2-3.xml` verificado em 2026-12-09 publica **só** `sha1` (916 ocorrências, zero `sha256`); dependência de TLS + pin SPKI aceita e documentada. | `AndroidSdk.kt:39-64,152` | **Não viável** corrigir (lado do Google); viável: nada a fazer além de manter o código de preferência SHA-256. |
| P-07 | SPKI pins — presentes, nunca validados em conexão real | `app/src/main/res/xml/network_security_config.xml`: pins raiz GTS R1/R3/R4 (`dl.google.com`) e ISRG Root YR/X1 (`packages.termux.dev`), expiração 2036-06-22, verificação offline com openssl documentada no XML; QA §6.5 lista pins como pendentes de validação ao vivo (proxy). | `network_security_config.xml`; `RELATORIO_QA.md` §6.5 | **Viável só em aparelho** (download real atrás de proxy não valida pin). Não tocar nos pins sem re-verificação. |
| P-08 | Terminal Linux — política advisory | A política do terminal guest (`rewriteGuestPath`, `LinuxTerminalPolicy`, `NexcodeViewModel.kt:82-89`) não enxerga paths construídos em runtime e não restringe o guest; a fronteira é o proot (M-14). | `NexcodeViewModel.kt:82-89`; síntese 00 §M-14 | **Não viável** endurecer; viável: manter o aviso na UI (já existe na forma de texto do terminal pipe). |
| P-09 | Export/import de workspace — ausente | Nenhuma função de exportar (zip) ou importar projeto existe em `NexcodeViewModel`/`WorkspaceRepository` (varredura por `export|import|zip` só retorna `storeBuildArtifact`, o export de APK). Não é stub — simplesmente não existe. | grep `export\|import\|zip` em `ui/state/NexcodeViewModel.kt`, `core/storage/WorkspaceRepository.kt`, `ui/NexcodeApp.kt` | **Viável (médio):** export zip via SAF `ACTION_CREATE_DOCUMENT` + import via `ACTION_OPEN_DOCUMENT` é trabalho delimitado e é a maior lacuna de funcionalidade do usuário; exige decisão de escopo (o que entra no zip — excluir `.env`/segredos, reutilizar `isSensitiveFile`). |
| P-10 | IA local — sem runtime | Nenhum llama.cpp/GGUF/Vulkan/ONNX no código (varredura `llama|gguf|onnx|tflite|vulkan` em `app/src/main` só retorna o kind `OLLAMA` e defaults de modelo); `docs/LOCAL-AI-MODELS.md` é pesquisa; o único "local" real é Ollama via HTTP localhost (`ProviderConfig.kt:26,55-80`). | grep em `app/src/main`; `docs/LOCAL-AI-MODELS.md` | **Não viável** nesta missão (integrar llama.cpp é outro projeto). Não anunciar "IA local" além do Ollama. |
| P-11 | Shizuku — root file ops exigem UID 0; `/data/local/tmp` compartilhado | `RootFileOperations.requireRoot()` exige UID 0, mas o serviço roda como shell UID 2000 no caminho comum (M-04, documentado); `ShellPolicy.kt:57,815-816,1028-1035` usa `/data/local/tmp/nexcode` e `/data/local/tmp/nexcode-scratch` (compartilhados com outros UIDs shell, L-18, sem sítio de criação no código do app). | `feature/shizuku/RootFileOperations.kt`; `core/tools/ShellPolicy.kt:57,815-816` | **Viável só em aparelho** (confirmar quem cria os dirs e com que modo); não mudar paths sem teste. |
| P-12 | Histórico de chat — redigido, mas em XML sem cifragem adicional | `SharedPreferencesChatSessionStore.kt:32-95`: sessões persistidas em `SharedPreferences` (`nexcode_chat_sessions`); H-03 corrigiu a redação antes de persistir + migração `redactStoredSessions()`, mas o armazenamento continua texto claro no XML (protegido só pela criptografia do aparelho). | `core/storage/SharedPreferencesChatSessionStore.kt:32-95`; `NexcodeViewModel.kt:337-347` | **Viável (médio):** migrar p/ EncryptedSharedPreferences ou cifrar com a chave do vault — trabalho delimitado, mas toca no vault; avaliar custo/risco antes de prometer. |
| P-13 | StrongBox / autenticação de usuário | `KeystoreProviderKeyVault.kt:164-198`: `setIsStrongBoxBacked(true)` tentado primeiro, fallback TEE; `setUserAuthenticationRequired` deliberadamente NÃO imposto (decisão documentada, "modo paranoico" futuro). Presença de StrongBox nunca confirmada em aparelho. | `KeystoreProviderKeyVault.kt:10-22,164-198` | **Viável só em aparelho** (detecção); não impor user-auth sem decisão do mantenedor do projeto (quebra background). |
| P-14 | Escrita SAF — TOCTOU residual documentado | `writeTextFile` usa backup `.bak` + re-leitura SHA-256 + restore em falha (M-08), mas a janela crash-entre-write-e-restore permanece; documentada em `SECURITY.md` e no código. Temp-document + rename foi avaliado e rejeitado (sem API p/ rename preservando documentId na API 36). | `CHANGELOG.md` (M-08); `WorkspaceRepository.kt` | **Não viável** eliminar o resíduo com a API atual; viável: nada — manter documentado. |

#### STUB (2)

| # | Item | Estado real | Evidência |
|---|---|---|---|
| S-01 | `runPrivileged` — código morto | Função existe com validação real, mas **nenhum chamador de UI** nesta build; o próprio KDoc admite ("currently dead code (no UI caller in this build)"). Mantido deliberadamente na 0.9.9 (H-08) como fundação, com a ressalva de que o servidor (C-02) é a fronteira. | `feature/shizuku/NexcodeShizukuManager.kt:43-44,195` |
| S-02 | Item de menu desabilitado "Sem ações disponíveis" | `DropdownMenuItem(enabled = false, onClick = {})` — placeholder visual no menu do explorador quando não há ações. Cosmético. | `feature/explorer/ProjectExplorer.kt:316` |

#### FALSO (0 no código)

Nenhuma função no código afirma fazer algo que não faz — as limitações honestas estão documentadas nos próprios arquivos (ex.: `EditorDiagnostics`, `PocketLinuxDistribution`, `AndroidOnDeviceBuildEngine`). Duas **ressalvas documentais** (não são código falso, mas afirmações que a implementação deve corrigir ou re-verificar):

- **D-01 — CHANGELOG 0.9.9 (M-06) vs. código:** o CHANGELOG afirma que "o diretório de preview anterior é apagado quando o novo staging fica pronto". Em `preparePreviewAssets()` (`NexcodeViewModel.kt:2401-2432`) o diretório anterior (`existing`, :2404) é capturado mas **nunca apagado**; cada refresh cria `cacheDir/nexcode-preview-assets-<millis>` novo. A limpeza só ocorre no sweep de 24 h (`purgeExpiredStaging`, `WorkspaceRepository.kt:147-156`) ou em `clearWorkspaceCaches()` (:137-146, ao esquecer/trocar workspace). É o achado **F-01** (§3). A afirmação do CHANGELOG está errada para este caminho — ou o delete foi perdido na integração.
- **D-02 — contagem de testes 403/403 (agora 410 `@Test`):** `grep -c "@Test"` nesta árvore retorna **410**. O QA (§5) registra que 403/403 é evidência histórica do coordenador, não execução reproduzida (Gradle indisponível no QA); nenhum dos 410 foi executado nesta auditoria. Não citar "410/410 passam" como fato da 1.0.0 até o `testDebugUnitTest` rodar.

### 1.3 O que é viável completar nesta missão (resumo)

- **Viável e recomendado:** F-01 (apagar preview anterior — 1 linha + teste), F-02/F-03 (§3), P-09 export/import de workspace (maior lacuna funcional), P-04 "compilar após aplicar patch", P-12 cifragem do histórico de chat (avaliar), P-03 rotular diagnósticos como estáticos.
- **Viável só em aparelho (não prometer sem dispositivo Android físico):** P-01 (release/install/run), P-07 (pins), P-11 (tmp), P-13 (StrongBox), e todos os itens "REAL" que ainda carecem de validação em aparelho.
- **Não viável / fora de escopo:** P-02 (previews não-HTML), P-06 (SHA-256 do Google), P-08/P-14 (limites de desenho), P-10 (llama.cpp), P-05 (sandbox de proot).

---

## 2. Avaliação R-7 — remoção do fallback sem AAD

**Pergunta:** remover, na 1.0.0, o fallback de leitura sem AAD em `KeystoreProviderKeyVault.get()` (ciphertexts 0.9.3 sem `updateAAD(keyRef)`), conforme prometido na 0.9.9 ("remoção documentada para a próxima versão")?

### 2.1 Como o mecanismo funciona hoje (evidência)

- `put()` sempre cifra **com** AAD (`cipher.updateAAD(keyRef)`, `KeystoreProviderKeyVault.kt:32-47`). Toda chave criada pela 0.9.9/1.0.0 já nasce vinculada ao `keyRef`.
- `get()` tenta primeiro AES-GCM **com** AAD; se falhar, tenta o fallback **sem** AAD e, se decifrar, **re-cifra com AAD** via `put()` (`KeystoreProviderKeyVault.kt:58-104`, comentário "DEPRECATED fallback, kept in 0.9.9 on purpose").
- Migração eager: `migrateLegacyCiphertexts()` (`KeystoreProviderKeyVault.kt:122-158`, corrigida pelo QA-03) limpa o marcador (`aad_migrated=false`, `commit()`), percorre `listKeyRefs()`, chama `get()` em cada uma (o que re-cifra legadas) e re-verifica cada ciphertext com AES-GCM+AAD (`isAadCiphertextAuthenticated()`); só grava `true` se **todas** autenticarem (`allAadMigrationsVerified()`, `KeystoreProviderKeyVault.kt:223`).
- Chamada: `NexcodeViewModel.restoreProviderState()` (`ui/state/NexcodeViewModel.kt:326-335`) roda `pruneOrphanedKeys()` e `migrateLegacyCiphertexts()` no `init` do ViewModel — ou seja, **a cada abertura do app**.
- Testes: `AadMigrationStatusTest.kt` (3 casos) testa **só** a função pura `allAadMigrationsVerified()` (lista vazia / uma falha / todas ok). Nenhum teste exercita o sweep, o Keystore real ou a persistência do marcador. O QA (§5) executou só a agregação isolada com Kotlin CLI; "Android Keystore real ainda exige aparelho" (`RELATORIO_QA.md` §4 QA-03).

### 2.2 Por que o marcador NÃO prova que é seguro remover

1. **A migração depende do próprio fallback para ler os legados.** `migrateLegacyCiphertexts()` chama `get()`, e `get()` só consegue decifrar um ciphertext 0.9.3 **através do fallback sem AAD**. Se o fallback for removido do código da 1.0.0, o sweep da 1.0.0 não consegue mais migrar nada: todo ciphertext legado passa a retornar `null` e o marcador fica `false` — mas a chave já está órfã (ilegível) nesse ponto. A remoção destrói exatamente os dados que a migração deveria salvar.
2. **O único cenário seguro seria "todo mundo já rodou a 0.9.9" — e ele não é garantível.** Quem atualiza **direto da 0.9.3.x para a 1.0.0** (sem nunca ter aberto a 0.9.9) tem ciphertexts legados que só a 1.0.0 poderia migrar — e só com o fallback presente. Não há como distinguir, em build-time, um aparelho migrado de um não-migrado.
3. **O marcador é *write-only*:** `hasCompletedAadMigration()` (`KeystoreProviderKeyVault.kt:154`) **não tem nenhum chamador em `app/src/main`** (varredura: só a definição; nenhum uso em ViewModel, Settings ou outro lugar). Nenhum código de produção decide nada com base nele. Ele é telemetria, não gate.
4. **Buraco de marcador obsoleto (F-02, §3):** se o `commit()` inicial (`putBoolean(false)`) falhar, `migrateLegacyCiphertexts()` retorna cedo **sem tocar no marcador** — um `true` anterior sobrevive mesmo havendo entrada legada nova (cenário: downgrade p/ 0.9.3 → salva chave → upgrade). O marcador pode mentir `true` com legado presente.
5. **Falhas são engolidas no caller:** `restoreProviderState()` envolve a migração em `runCatching` sem log (`NexcodeViewModel.kt:333-334`) — uma migração que nunca roda (exceção) é invisível.
6. **Nunca validado com dados legados reais:** QA §6.4 e `AUDITORIA_FINAL.md` §7.4 listam como pendente "migração AAD com dados legados reais e interrupção entre início e fim do sweep". O teste existente não cobre Keystore, SharedPreferences nem reinício no meio do sweep.

### 2.3 Recomendação

> **NÃO remover o fallback sem AAD na 1.0.0. Manter o fallback DEPRECADO por mais uma versão (até a 1.1.0, no mínimo), e nessa versão futura remover somente se (a) a 1.0.0 tiver rodado o sweep com sucesso no aparelho e (b) houver validação em aparelho com dados legados reais.**

Justificativa em uma linha: **a migração (eager e lazy) só consegue ler ciphertexts 0.9.3 através do próprio fallback, e o marcador `aad_migrated` é write-only e nunca foi validado com Keystore real — remover agora orfanaria as chaves de quem pula da 0.9.3.x direto para a 1.0.0.**

**Caminho viável na 1.0.0 (endurecimento sem remoção):**

1. **Gate em runtime (opcional, baixo risco):** em `get()`, tentar o fallback legado **somente quando `!hasCompletedAadMigration()`** — ou seja, o fallback deixa de existir *em efeito* em aparelhos já migrados, mas continua salvando chaves em aparelhos nunca migrados. Isso entrega o benefício de segurança da remoção sem o risco de orfanar dados.
2. **Corrigir F-02 primeiro** (sem ele o gate do item 1 pode ler um `true` obsoleto): se o `commit(false)` inicial falhar, forçar o marcador para `false` (ou tratar como "não migrado") em vez de retornar cedo com o valor antigo.
3. **Tornar a falha visível (F-03):** logar (sem segredo) quando `migrateLegacyCiphertexts()` ou `pruneOrphanedKeys()` falhar no `restoreProviderState()`.
4. **Validação em aparelho antes de qualquer remoção futura:** vault com chave 0.9.3 real → abrir 1.0.0 → confirmar re-cifragem + `aad_migrated=true`; ciphertext corrompido → marcador `false` e fallback preservado; interrupção/reinício no meio do sweep → marcador `false` (não `true` obsoleto).
5. **Documentar** em `SECURITY.md`/`CHANGELOG.md` que a remoção foi **adiada de 1.0.0 para 1.1.0+** e por quê (esta seção é a justificativa).

---

## 3. Erros restantes e regressões potenciais — lista priorizada p/ a equipe de implementação

### P0 — corrigir nesta missão

| # | Item | Evidência | Correção |
|---|---|---|---|
| F-01 | **Preview staging vaza: diretório anterior nunca apagado no refresh** (regressão de M-06; CHANGELOG afirma o contrário, D-01) | `NexcodeViewModel.preparePreviewAssets()` (:2401-2432): `existing` (:2404) nunca sofre `deleteRecursively()`; cada refresh cria `cacheDir/nexcode-preview-assets-<millis>` novo. Limpeza só via sweep 24 h (`WorkspaceRepository.kt:147-156`) ou `clearWorkspaceCaches()` (:137-146). Cada refresh = cópia integral do workspace em disco. | Apagar `existing` **depois** que o novo staging estiver pronto e o `previewAssetRoot` atualizado (nunca antes — a WebView pode estar servindo dele), + teste (`WorkspaceStagingFilterTest`-like) que prepara 2x e afirma 1 diretório. Corrigir o CHANGELOG se o comportamento for outro. |
| F-02 | **Marcador AAD pode ficar obsoleto `true`** | `KeystoreProviderKeyVault.kt:122-126`: `if (!prefs.edit().putBoolean(AAD_MIGRATION_DONE_KEY, false).commit()) return` — retorno cedo sem tocar no marcador. | Em falha do `commit` inicial, gravar `false` por outro caminho ou tratar o estado como desconhecido/não-migrado; nunca preservar `true` após sweep abortado. Teste: simular falha de `commit` (SharedPreferences mockada) e afirmar marcador `false`. Pré-requisito do gate R-7 (§2.3.1). |
| F-03 | **Falha de migração/prune invisível no startup** | `NexcodeViewModel.kt:333-334`: `runCatching { keyVault.pruneOrphanedKeys(...) }` e `runCatching { keyVault.migrateLegacyCiphertexts() }` sem log nem estado. | Logar (sem segredos, sem paths absolutos) e/ou expor `noticeMessage` genérica; nunca deixar o sweep falhar em silêncio. |

### P1 — corrigir nesta missão (baixo/médio custo)

| # | Item | Evidência | Correção |
|---|---|---|---|
| F-04 | **`catch` vazios engolem erros** (3 locais) | `NexcodeUserService.kt:815-816` (`gobble()`: `catch (_: Exception) {}`); `TerminalManager.kt:180-181` (reader do pipe) e `:197-198` (`write()` do pipe). O do pipe é o pior: falha de escrita some e a sessão parece viva. | Logar (nível debug/warn, sem conteúdo do stream) ou sinalizar término da sessão; teste: escrever em processo morto e afirmar que a UI é notificada. |
| F-05 | **Sem export/import de workspace** (P-09) | Varredura `export\|import\|zip`: só `storeBuildArtifact` (APK). | Implementar export zip via SAF + import via `ACTION_OPEN_DOCUMENT`, excluindo sensíveis com `isSensitiveFile()`; teste de round-trip. Decisão de escopo do mantenedor do projeto antes (o que entra no zip). |
| F-06 | **Agente aplica patch sem verificar build** (P-04) | `applyProposedDiff()` (:1698-1833) não compila nem testa após aplicar. | Oferecer "Compilar após aplicar" (reusa `requestBuild()`); não auto-compilar sem consentimento (build é caro no aparelho). |
| F-07 | **Diagnósticos rotulados como se fossem de compilador** (P-03) | Aba "PROBLEMS" consome `EditorDiagnostics` (brackets/linhas); o texto da UI não diz que é estático-heurístico. | Renomear p/ "Problemas (estáticos)" ou adicionar subtítulo; custo zero. |
| F-08 | **Histórico de chat em XML sem cifragem adicional** (P-12) | `SharedPreferencesChatSessionStore.kt:32-95`. | Avaliar migração p/ EncryptedSharedPreferences ou cifragem com a chave do vault; se o custo/risco for alto, documentar explicitamente como risco aceito em `SECURITY.md` (hoje está implícito). |

### P2 — documentar / validar em aparelho (não bloquear a 1.0.0)

| # | Item | Evidência |
|---|---|---|
| F-09 | SPKI pins nunca validados em conexão real (P-07) | `RELATORIO_QA.md` §6.5; `network_security_config.xml`. Validar em aparelho: download Termux + SDK com pin ativo; registrar rotação antes de 2036-06-22. |
| F-10 | Bind Shizuku por terceiro / UID real / `pidOf`/`waitpid` por reflexão (T-02, T-11) | `AUDITORIA_FINAL.md` §3; síntese 00 §7. Só aparelho resolve. |
| F-11 | Escape do guest proot / binds reais do `--isolated` (T-08, H-10) | Síntese 00 §7. Documentar como limitação permanente, não como bug a fechar. |
| F-12 | StrongBox presente? Keystore hardware-backed? (P-13) | `KeystoreProviderKeyVault.kt:164-198`. Detectar em aparelho e registrar. |
| F-13 | GPG Termux ao vivo (H-04) | `TermuxPackageInstaller.kt:52-76`. Teste de instalação real em aparelho com índice adulterado (MITM local) deve ser recusado. |
| F-14 | `/data/local/tmp/nexcode*` — quem cria, com que modo (L-18) | `ShellPolicy.kt:57,815-816`; `NexcodeUserService.kt:68-71`. Confirmar em aparelho; preferir espelho privado se o compartilhamento se confirmar problemático. |
| F-15 | Contagem de testes 403/403 → 410 `@Test` não reproduzida (D-02) | `RELATORIO_QA.md` §5. Rodar `testDebugUnitTest` no ambiente canônico do coordenador antes de afirmar qualquer contagem na 1.0.0. |
| F-16 | `runPrivileged` morto (S-01) | `NexcodeShizukuManager.kt:43-44,195`. Decidir: ligar a um caller real (ex.: comando do agente, hoje proibido por desenho) ou remover; **não** deixar morto em 1.0.0 sem decisão registrada. |

### Regressões a vigiar durante a implementação (não são bugs hoje)

- **R-7 (acima):** qualquer toque em `KeystoreProviderKeyVault` precisa re-rodar `AadMigrationStatusTest` + teste de migração com dados legados; nunca renomear `AAD_MIGRATION_DONE_KEY` nem `ENTRY_PREFIX` (quebra vaults existentes).
- **Binder:** nunca renumerar códigos de transação (`INexcodeService.kt`); o gate fail-closed (QA-01) precisa do teste `stub rejects callers by default` verde.
- **ShellPolicy:** qualquer relaxamento precisa dos testes de regressão C-01 (`sh -c 'rm -rf /'` etc.); ~55 testes existentes devem continuar verdes.
- **R8/minify:** `-keep` p/ `NexcodeUserService`, `Stub`/`Proxy` Binder e reflexão (`Process.pid`) — validar com APK real + jadx.
- **Staging/preview:** o filtro de sensíveis (`isSensitiveFile`) é compartilhado por staging, agente e preview — mudar o predicado afeta os três; F-01 não pode reintroduzir o vazamento de `.env` p/ o preview (M-07).

---

## 4. O que NÃO deve ser tocado (proteções 0.9.9 / QA)

1. **Gate Binder fail-closed** (`INexcodeService.kt:124-134`, QA-01): `isCallerAllowed() = false` por padrão. Não reverter p/ `true`.
2. **Cwd canônico obrigatório no Shizuku** (QA-02): `exec`/`spawnDetached` exigem cwd absoluto, não-nulo, dentro do workspace/scratch; cliente transmite o mesmo caminho canônico do preflight (`NexcodeUserService.kt:221-245,353-382,677-685`; `NexcodeShizukuManager.kt:219-235`). Não reintroduzir `dir=null`.
3. **Marcador AAD confiável** (QA-03): `migrateLegacyCiphertexts()` limpa o marcador antes do sweep e só grava `true` após verificação AES-GCM+AAD de **todas** as entradas. Não voltar a marcar `true` após `runCatching { get(it) }` sem verificação. (E, por §2, **não remover o fallback** nesta versão.)
4. **Vault:** AES-256-GCM + AAD por `keyRef` em `put()`; StrongBox-first com fallback TEE; nunca impor `setUserAuthenticationRequired` sem decisão do mantenedor do projeto; nunca commitar `keystore.properties` (fora da árvore, H-02).
5. **ShellPolicy / `scanScripts` / `parseInterpreterArgs`** (C-01, H-06): proibição total de código inline (`sh -c`, `python -c`, `node --eval`, stdin-fed interpreters). Não afrouxar com regex.
6. **Staging/preview:** filtro de sensíveis compartilhado (`isSensitiveFile`) em staging, agente e preview; `PreviewAssetPolicy` (só extensões de asset, nunca dotfiles/credenciais, M-07); limpeza de DOM storage ao trocar arquivo/projeto (L-03); console redigido (L-02).
7. **Build:** `buildTypes.release` com minify/shrink + `signingConfig` fora da árvore (H-02); engine com timeout 60 min + kill por grupo (H-09/M-15); nunca apresentar build ou proot como sandbox.
8. **Rede/IA:** tetos de resposta/deadline (`HttpAiProvider.kt:254-258`, M-01); confirmação de host desconhecido (M-02); HTTP só p/ Ollama localhost (L-11); pins SPKI p/ `dl.google.com` e `packages.termux.dev` (L-01) — não remover nem afrouxar sem re-verificação; provedores de IA configuráveis seguem **sem** pinning por decisão documentada.
9. **Termux/SDK:** verificação GPG do `Release` (H-04); digest pin OCI Debian/Ubuntu (M-03) — nunca "refrescar" o pin removendo-o; SHA-256 preferido no SDK quando publicado (L-04).
10. **Chat/sessões:** redação do prompt **antes** de persistir (H-03); erros de provedor centralizados e redigidos (M-17); `maskApiKey()` removido (L-05) — não reintroduzir função morta com garantia falsa.
11. **Código morto removido na 0.9.9:** `grantKey`/`isGranted`/`isShellTool` (H-08) — não ressuscitar.
12. **Versão/licença/GitHub:** `versionName=1.0.0` / `versionCode=15` já bumpados; não alterar sem ordem; esta auditoria antecede a publicação pública; o repositório foi posteriormente publicado na release 1.0.0; não gerar release final nem keystore de produção nesta missão (DEBUG APK apenas, conforme missão 1.0.0).
13. **Docs históricos:** `docs/audit-0.9.9/`, `RELATORIO_QA.md`, `AUDITORIA_FINAL.md` — preservar como estão; corrigir afirmações erradas (D-01) em documento novo, não reescrevendo o histórico.

---

## Apêndice — índice de evidências (arquivo:linha)

- Versão: `app/build.gradle.kts:38-39` (1.0.0 vc 15).
- Build Engine: `core/env/AndroidOnDeviceBuildEngine.kt:50-160` (build), `:178-186` (`assembleDebug`), `:9-17` (aviso não-sandbox); `ui/state/NexcodeViewModel.kt:1206-1271` (`requestBuild`); `core/storage/WorkspaceRepository.kt:208` (staging), `:325-360` (export SHA-256).
- APK Inspector: `feature/apkinspector/ApkInspector.kt:27-100`; `feature/apkinspector/ApkArchiveReader.kt`; `ui/NexcodeApp.kt:160,176,315,414`.
- Preview: `feature/editor/HtmlLivePreview.kt` (inteiro, 318 L); `feature/editor/PreviewAssetPolicy.kt`; `ui/NexcodeApp.kt:715-727,764,1049-1075`; `ui/state/NexcodeViewModel.kt:2401-2432` (`preparePreviewAssets` — F-01).
- Editor/diagnóstico: `core/editor/EditorDiagnostics.kt:1-28,43-60`; `core/editor/Autocomplete.kt:12-76`.
- Terminal/PTY: `app/src/main/cpp/pty.cpp:81-98,152-176`; `feature/terminal/TerminalManager.kt:180-198` (F-04).
- Pocket Linux: `core/env/PocketLinuxDistribution.kt:8-52,120-152`; `core/env/PocketLinuxDistroInstaller.kt:38-131`; `core/env/PocketLinuxRuntime.kt:16-66`.
- Termux/SDK: `core/env/TermuxPackageInstaller.kt:52-76,291-419`; `core/env/AndroidSdk.kt:39-64,152`; `app/src/main/res/xml/network_security_config.xml`.
- Agente: `ui/state/NexcodeViewModel.kt:1380-1484` (snapshot), `:1486-1660` (run), `:1570` (system prompt), `:1698-1833` (apply), `:1880` (rewind); `core/agent/AgentPlan.kt`, `core/agent/AgentResponseParser.kt`, `core/agent/AgentWorkspaceContext.kt:61` (`isSensitiveFile`).
- Vault/AAD (R-7): `core/storage/KeystoreProviderKeyVault.kt:32-47` (put c/ AAD), `:58-104` (get + fallback), `:122-158` (sweep), `:154` (marcador write-only), `:223` (agregação); `ui/state/NexcodeViewModel.kt:326-335` (chamada no init); `app/src/test/java/com/x4r/nexcode/core/storage/AadMigrationStatusTest.kt` (3 casos, só agregação).
- Shizuku: `INexcodeService.kt:124-134`; `feature/shizuku/NexcodeUserService.kt:221-245,353-382,677-685,815-816`; `feature/shizuku/NexcodeShizukuManager.kt:43-44,93-105,195,219-235`; `feature/shizuku/RootFileOperations.kt`.
- Chat/sessões: `core/ai/HttpAiProvider.kt:57-83,223-258`; `core/storage/SharedPreferencesChatSessionStore.kt:32-95`; `core/providers/ProviderConfig.kt:26,55-80`.
- Staging/SAF: `core/storage/WorkspaceRepository.kt:75-78,97-112,137-156,208,289,325-360,917-923,943-963`.
- Base 0.9.9: `docs/audit-0.9.9/00-sintese-0.9.9.md` (2 críticos, 11 altos, 18 médios, 25 baixos + 4 INFO); `RELATORIO_QA.md` §4-6; `AUDITORIA_FINAL.md`; `CHANGELOG.md` (0.9.9); `docs/ROADMAP.md` (gates 1.0.0, "planned; not implemented").
