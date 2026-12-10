# Changelog

## 1.0.0 — AI Control Center + MCP + Design Evolution (etapa final) — 2026-12-09

> Version metadata: `versionName=1.0.0`, `versionCode=15`. Base: 0.9.9 vc 14 + QA
> (`RELATORIO_QA.md`, `AUDITORIA_FINAL.md`). Specs:
> `docs/ai-control-center-spec-1.0.0.md`, `docs/mcp-architecture-1.0.0.md`,
> `docs/mcp-codex-setup-1.0.0.md`, `docs/design-direction-1.0.0.md`.
> DEBUG APK only — no release APK, no production keystore, no GitHub.
> As seções de implementação abaixo são o texto original das equipes
> (AI Control Center / MCP); a verificação ao final é da Equipe Testes.

### AI Control Center — 5 abas em `ui/screens/AiControlCenterScreen.kt`

- **Provedores (§6.2):** `ProviderSection` movida verbatim de `SettingsScreen`
  para a aba Provedores (fase 1) — CRUD, teste do ativo, esquecer todas as
  chaves, confirmação de host desconhecido (M-02), blank-key mantém keyRef
  (H-01). Acréscimos: badge "não configurado" quando falta a chave e a linha
  de status do último teste por provedor. `SettingsScreen` agora só mostra a
  entrada "ABRIR AI CONTROL CENTER" (abre a tela in-place, sem tocar na
  navegação compartilhada); os callbacks de provedor da assinatura de
  `SettingsScreen` foram mantidos só porque `NexcodeApp.kt` ainda os passa —
  remover quando a equipe de design ligar a rota (`AiControlCenterRoute`,
  `Destination.AI_CONTROL_CENTER` em `NexcodeApp.kt`, e o "Conectar provedor"
  do `AssistantPanel` apontando para ela).
- **Modelo e contexto (§6.3):** preferências novas persistidas
  (`core/ai/AiControlCenterSettings.kt`, SharedPreferences
  `nexcode_ai_control_center`): system prompt do chat editável (em branco =
  sem system instruction), prefixo do system prompt do agente (as regras
  fixas de segurança são sempre concatenadas depois e não podem ser
  removidas), tetos de contexto do chat (1.000–100.000, default 12.000) e do
  agente (4.000–120.000, default 44.000), abas no contexto (0–10, default 6),
  máx. arquivos por execução (1–20, default 20), toggles de diagnósticos e de
  mapa do projeto. Valores fora do range são rejeitados com mensagem PT-BR e
  o valor anterior é mantido. Os prompts customizados passam por
  `SecretRedactor` antes de ir ao provedor. Bloco "o que será enviado"
  (histórico não enviado, sensíveis excluídos, redação sempre ligada, caps do
  provedor). Redação de segredos no fluxo de IA continua sem toggle (sempre
  ligada).
- **Disponibilidade e testes (§6.4):** `testProvider()` generalizado —
  `testProviderById()` (qualquer provedor configurado) e `testAllProviders()`
  (um por vez; uma falha não interrompe os demais). Cada probe mede latência
  (`SystemClock.elapsedRealtime()` ao redor do `generate()`) e grava o
  resultado por provedor (`core/ai/ProviderTestStatus.kt`, SharedPreferences
  `nexcode_provider_test_status`, local, sem telemetria): `Nunca testado` /
  `OK · <latência>ms · <data>` / `Falhou · <causa classificada> · <data>`.
  Causa classificada do erro já existente: offline/DNS
  (`UnknownHostException`), timeout (`SocketTimeoutException` / "tempo
  máximo"), 401 chave inválida, 400/404 modelo/endpoint, 429 rate limit,
  outro (detalhe redigido, ≤300 chars). Provedor não configurado não é
  probado (nada a medir sem chave) e não ganha status. Remover um provedor
  apaga seu status.
- **Esforço (§6.5):** marcador honesto — nenhum controle habilitado.
  `reasoning_effort`/`thinking`, temperatura, `top_p`/`top_k` e `max_tokens`
  configurável estão como "Não suportado" com o motivo; só leitura: "Anthropic:
  resposta limitada a 4096 tokens (fixo nesta versão)".
- **Skills e plugins (§6.6):** inventário honesto, sem toggles — 6 ativos
  (agente 5 passos, parser de diff, contexto, RepoMap, redator, checkpoints)
  e 8 não suportados com motivo (shell pelo agente, criar/excluir/renomear,
  sistema de Skills, plugins, MCP, GGUF embutido, function calling, build
  como verificação).

### VERIFY — observação da spec verificada: NÃO é bug

- A spec (§2, Apêndice A) pedia verificar se `resolveAgentReview()`
  diagnosticava o conteúdo antigo (`it.oldContent`). Verificado no código:
  **não é bug** — `applyProposedDiff()` reatribui `oldContent = newContent`
  (conteúdo recém-gravado) antes de chamar a revisão, e
  `checkpointContent` guarda o original; o filtro
  `oldContent != checkpointContent` seleciona os arquivos alterados e o
  diagnóstico roda sobre o código APLICADO. O nome do campo é enganoso, por
  isso a regra foi extraída para a função pura e testada
  `countVerifyDiagnosticsErrors()` (usada por `resolveAgentReview()`), com
  comentário documentando o invariante. Nenhum comportamento alterado.

### Testes novos (48, sem execução Gradle nesta etapa)

- `core/ai/ProviderTestStatusTest` (17): classificação 401/400/404/429/500,
  `UnknownHostException`, `SocketTimeoutException`, "tempo máximo",
  `ConnectException` → outro, erro nulo; detalhe redigido e truncado; round-trip
  JSON, item corrompido descartado, documento inválido, entrada sem timestamp.
- `core/ai/AiControlCenterSettingsTest` (16): defaults = comportamento antigo,
  ranges rejeitados/aceitos nos limites, erro PT-BR, prompt de chat em branco =
  sem system, prefixo do agente + regras fixas sempre presentes, round-trip
  JSON, JSON corrompido → defaults, valor fora do range → default por campo.
- `ui/state/AgentVerifyDiagnosticsTest` (6): conteúdo aplicado limpo/com erro,
  diff inalterado nunca diagnosticado, só WARNING não falha, mistura, contagem
  em vários arquivos.
- `core/providers/ProviderConfigInvalidInputTest` (9, matriz §8.3): `ftp://`,
  baseUrl em branco/com whitespace/com fragmento, porta 0/70000, nome em
  branco, `http://localhost` em kind cloud, `http://` não-localhost p/ Ollama.

### Não suportado na 1.0.0 (lista consolidada, spec §9)

1. Seletor de esforço / temperatura / `top_p` / `max_tokens` funcionais.
2. Lista/catálogo de modelos (`/models`) — modelo é texto livre.
3. Histórico multi-turno enviado ao modelo.
4. Inferência local embutida (GGUF/llama.cpp) — só via Ollama externo.
5. MCP (cliente/servidor) — outra equipe; a aba Skills marca como não suportado.
6. Sistema de Skills / ativação de skills; 7. Plugins; 8. Function/tool calling.
9. Shell / build / testes executados pelo agente. 10. Criar/excluir/renomear arquivos pelo agente.
11. Exibir chave (mesmo parcial) / exportar chave. 12. Indicador online/offline sem probe.
13. Compatibilidade modelo × kind sem teste. 14. Provedores além dos 4 kinds como kind próprio.
15. Desligar a redação de segredos no fluxo de IA.


### MCP — cliente Streamable HTTP + servidor loopback (Equipe Implementação MCP)

- **Cliente MCP (Fase 2A, `core/mcp/`) — sem dependência nova, sem SDK oficial.**
  `McpProtocol` (JSON-RPC 2.0, revisão-alvo `2025-11-25`), `StreamableHttpTransport`
  (`HttpURLConnection`: POST por mensagem, resposta JSON ou SSE, `Mcp-Session-Id`,
  `MCP-Protocol-Version`, 401/403 com deteção de desafio OAuth, timeouts 30 s/120 s,
  caps 1 MB / 200 000 chars), `McpClient` (`initialize` → `notifications/initialized` →
  `tools/list` com paginação, `tools/call` com timeout por chamada sem retry,
  `ping`, `DELETE` de sessão), `McpServerConfig` + `McpServerStore` (SharedPreferences,
  só metadados; segredos no cofre por `keyRef`), `McpToolRegistry` (validação na
  ingestão: nome, schema objeto, descrição truncada a 4 000 chars; annotations do
  servidor ignoradas), `McpToolClassifier` (risco decidido pelo NEXCODE por nome;
  desconhecido falha fechado para WRITE), `McpToolInvoker` (confirmação por chamada
  para WRITE/EXEC, EXEC nunca "sempre permitir", SENSITIVE bloqueado por omissão,
  fail-closed para servidor novo), `McpContextAdapter` (resultados marcados como
  dado externo não confiável, redigidos, máx. 8 000 chars) e `McpAuditLog`/`McpAuditStore`
  (anel de 1 000 entradas, sem segredos). Exportação Codex TOML / Claude JSON sem
  valores de segredos (só `bearer_token_env_var`); `tool_timeout_sec` ≥ 120.
- **SDK oficial verificado, NÃO adotado:** `io.modelcontextprotocol:kotlin-sdk`
  **0.16.0** (2026-10-27, Maven Central; newest protocol version também 2025-11-25).
  Adotá-lo traria Ktor + novo grafo de dependências só para reimplementar o que o
  `HttpURLConnection` já prova. Reavaliar na Fase 2D (OAuth 2.1). A camada de
  transporte (`McpTransport`) está isolada para a migração stateless 2026-07-28.
- **Cliente stdio — PARCIAL, sem simulação.** `StdioTransport` implementa NDJSON real
  sobre pipes (timeouts, caps, supervisão do filho) e é testado sobre streams e com
  processo `cat` no host JVM. Mas `StdioServerLauncher` **recusa sempre** lançar
  servidores no telefone (não há `npx`/`uvx`; W^X targetSdk 36 só permite
  `nativeLibraryDir`/proot; o caminho proot é Fase 2D). `McpToolInvoker` recusa
  configs stdio com o motivo.
- **Servidor MCP embutido (`core/mcp/server/`) — loopback-only, opt-in, foreground-only.**
  `McpServer` (bind explícito `127.0.0.1`, porta 8765 por omissão, colisão = erro claro;
  `stop()` fecha o socket e revoga o token), `McpHttpEndpoint` (`ServerSocket`, zero
  dependência; POST `/mcp`, 401 sem token, 404 fora de `/mcp`, 405 para GET,
  corpo máx. 1 MB → 413, rate limit 10 `tools/call`/min → 429, sessão por
  `Mcp-Session-Id`), `McpServerAuth` (bearer opaco 256 bits `SecureRandom`, só no
  cofre + memória, comparação em tempo constante, revogação imediata),
  `McpServerPolicy` (allowlist MVP) e `McpToolHandlers`/`FileMcpWorkspace`
  (delegação a código existente: `WorkspaceFileRules`, `AgentWorkspaceContextBuilder`,
  `RepoMapGenerator`, `UnifiedPatch.parsePatch`).
- **Ferramentas do servidor (MVP): SÓ `list_files`, `read_file`, `search_text`,
  `repo_map` (READ) + `propose_diff` (valida o diff, NUNCA aplica).**
  `apply_patch`, `run_tests`, `build_debug` e `terminal_exec` **não existem** nesta
  versão (Fase 2C, com confirmação por chamada; `terminal_exec` desativada por
  omissão mesmo nessa fase). O servidor nunca expõe LAN/WAN, nunca faz túnel, não é
  stdio nem Binder, morre com o app, não devolve segredos, não faz sampling.
- **Codex:** Codex é CLIENTE, não servidor. Documentado em
  `docs/mcp-codex-setup-1.0.0.md`: `adb reverse tcp:8765 tcp:8765` + entrada TOML com
  `bearer_token_env_var` + `tool_timeout_sec = 120`. Nenhum adaptador "codex-as-mcp"
  (anti-exemplo: desliga sandbox/aprovações). Sem OAuth 2.1 no cliente (Fase 2):
  servidor que exige OAuth é reportado como não suportado, nunca improvisado.
- **UI:** `ui/screens/McpScreen.kt` (novo; rota `MCP_SCREEN_ROUTE = "mcp"`):
  servidores cliente (adicionar/testar/habilitar por ferramenta/executar com diálogo
  de confirmação real/exportar), servidor embutido (ligar/desligar, token único
  mascarado, URL local, auditoria) — **não ligada à navegação**: a equipa de design
  adiciona `MCP` ao enum `Destination` em `NexcodeApp.kt` (ver cabeçalho do ficheiro).
- **Testes criados (7 ficheiros, 81 testes, servidor falso local, sem rede externa):**
  `FakeMcpServer` (JDK HttpServer em loopback) + `StreamableHttpTransportTest` (12),
  `McpClientTest` (9), `McpToolClassifierTest` incl. `McpToolRegistryTest` (13),
  `McpToolInvokerTest` (11), `McpContextAdapterTest` incl. `McpServerConfigTest` (11),
  `StdioTransportTest` (6), `McpServerTest` (19, servidor embutido real sobre
  workspace temporário: 401, handshake, READ, `propose_diff` sem aplicar, -32601
  para as ferramentas 2C, sessão, 413, 429, revogação, colisão de porta).
- **Limites conhecidos desta entrega:** nada foi compilado/executado aqui (sem Gradle
  nesta etapa, sem JDK no VM); Resources/Prompts não são anunciados nem usados no
  MVP; sem foreground service (servidor morre com o app); sem persistência de
  `Mcp-Session-Id`; `repo_map` do servidor lista caminhos (sem extração de símbolos).

### Design 1.0.0 — tokens, layout 3 painéis, NEXCODEX (Equipe Design)

- **Tokens (`ui/theme/NexcodeTokens.kt`):** paleta semântica verde/sálvia sobre
  off-black (`#0F1115`/`#14171C`); sem roxo, violeta ou azul saturado em nenhum
  token. `SyntaxHighlighter`, `CodeEditor`, `TerminalEmulator` e `TerminalAnsi`
  tiveram o roxo eliminado (os defaults Palenight `#C792EA`/`#82AAFF` só restam
  citados em comentários como proibidos). Verificado por grep + ausência dos
  literais no DEX/recursos do APK.
- **Layout 3 painéis (≥840dp):** Workspace | Codex | Agent lado a lado
  (`NexcodeApp.kt`, `StudioLayoutPolicy`: `THREE_PANE_MIN_WIDTH_DP = 840`,
  painel do agente 320dp ≥1100dp); abaixo de 840dp o explorador vira drawer.
- **Tux watermark 6%** (`TUX_WATERMARK_ALPHA = 0.06f`, `ui/components/TuxWatermark.kt`)
  atrás do código e da tela de boas-vindas; drawable `tux_watermark.png` no APK.
- **Painel NEXCODEX (`ui/components/AssistantPanel.kt`):** cabeçalho NEXCODEX, botão
  BUILD APP (mesma ação do Build da top-bar) e linha MODELOS dentro do painel do agente.
- **Navegação ligada:** `Destination.AI_CONTROL_CENTER` e `Destination.MCP` no enum
  de `NexcodeApp.kt`, itens no drawer ("AI Control Center", "NEXCODEX / MCP"),
  paleta de comandos (`mcp`, `ai-control-center`), `AssistantPanel` e `SettingsScreen`
  apontando para as rotas. A ressalva do CHANGELOG da equipe MCP ("não ligada à
  navegação") e da equipe AI Control Center ("remover quando a equipe de design ligar
  a rota") está superada: as duas telas estão ligadas.
- **Testes de design (30):** tokens, layout policy, navegação das novas rotas.

### Revisão geral — correções F-01–F-04 e gate R-7 (docs/review-1.0.0-audit.md)

- **F-01:** limpeza determinística do staging de preview anterior em
  `WorkspaceRepository`/`NexcodeViewModel` (o diretório anterior é apagado quando
  o novo staging fica pronto, com log) — corrige a regressão de M-06 encontrada
  na revisão.
- **F-02:** marcador AAD re-derivado em `KeystoreProviderKeyVault.migrateLegacyCiphertexts()`:
  o marcador nunca é preservado após um sweep abortado; se a limpeza inicial ou a
  escrita final falhar, o marcador é re-derivado da verificação por entrada (ou
  removido), nunca afirmando sucesso falso.
- **F-03:** logs de sweep no startup (`NexcodeViewModel`): falha de sweep/prune/delete
  do cofre é visível em logcat (só a classe da exceção, sem segredo).
- **F-04:** 3 catches vazios eliminados (`NexcodeUserService`, `TerminalManager`,
  `WorkspaceRepository`): erros de stream/escrita/cancelamento agora são logados.
- **R-7 (gate implementado, fallback MANTIDO):** o fallback de leitura sem AAD só é
  tentado enquanto a migração não completou (`legacyFallbackAllowed() =
  !hasCompletedAadMigration()`). A remoção do fallback fica adiada para 1.1.0+ —
  removê-lo agora orfanaria as chaves de quem atualiza direto da 0.9.3.x, pois a
  própria migração depende dele para ler os ciphertexts legados.
- **Segunda auditoria (Equipe Testes, 2026-12-09, somente leitura do código final):**
  as 3 correções do QA estão presentes — Binder fail-closed
  (`INexcodeService.Stub.isCallerAllowed() = false` por omissão, `onTransact` nega
  com `SecurityException`); diretório Shizuku canônico (`canonicalFile` + prefix
  check em `NexcodeShizukuManager`/`NexcodeUserService`/`RootFileOperations`);
  migração AAD sem falso marcador (F-02 acima). Proteções 0.9.9 intactas; gate R-7
  com fallback mantido (acima); telas novas ligadas na navegação (acima); nenhum
  roxo fora de `NexcodeTokens`; nenhum segredo em log/código (logs usam
  `SecretRedactor` ou só a classe da exceção). **Regressões encontradas: nenhuma**
  além dos 3 erros de compilação e 2 falhas de teste da 1.0.0, todos corrigidos
  abaixo — nenhum deles tocou proteções.

### Verificação — testes, lint e build (Equipe Testes, Build e Empacotamento — 2026-12-09)

- **Ambiente:** Temurin JDK 17.0.21.1, Gradle 9.6.0 (wrapper, em cache), AGP 9.5.0,
  Kotlin 2.5.0, NDK 27.2.12479018, SDK Platform 36 / Build Tools 36.0.0, relay
  Maven local porta 8899 (reiniciado no início da missão — estava morto).
- **Testes unitários (`testDebugUnitTest`): 581/581 aprovados, 0 falhas, 0 pulados,
  64 classes** (contagem real pelos XMLs de resultado; 410 base + 48 AI Control
  Center + 81 MCP + 12 revisão + 30 design). `BUILD SUCCESSFUL`, saída 0.
- **Lint (`lintDebug`): 0 erros, 67 warnings, 2 hints** (`BUILD SUCCESSFUL`).
  Warnings pré-existentes (`UseKtx`, `SdCardPath`) + avisos de versão mais nova;
  5 warnings de estilo nos arquivos novos 1.0.0 (`ModifierParameter`, `UseKtx`);
  `SetJavaScriptEnabled` é o preview HTML pré-existente (CSP). Nenhum erro.
- **Build debug (`assembleDebug`): `BUILD SUCCESSFUL`.** APK 12.991.550 bytes,
  SHA-256 `11a2f0b098c56c9ffa44147cb6ba272642f52e64ec0a5fd93085c97639766e55`,
  `com.x4r.nexcode` versionName 1.0.0 versionCode 15, minSdk 26, targetSdk 36,
  assinatura debug padrão (`CN=Android Debug`, esquema v2), ABIs arm64-v8a + x86_64,
  `unzip -t` íntegro. Classes novas confirmadas no DEX do APK (`AiControlCenterScreen`,
  `McpScreen`, `McpServer`, `StreamableHttpTransport`, `StdioTransport`,
  `NexcodeTokens`, `TuxWatermark`, `AssistantPanel`); zero literais roxos
  (`#C792EA`/`#82AAFF`) no DEX/recursos; `tux_watermark.png` presente.
- **Problemas encontrados durante testes/build e correções (cirúrgicas, sem tocar
  proteções nem mudar a versão):**
  1. `StreamableHttpTransport.postConnected()` tinha um `try {` sem `catch`/`finally`
     (erro de sintaxe) — `try` removido; o chamador `post()` já trata exceções e
     desconecta.
  2. `NexcodeApp.kt:372` usava `maxWidth` dentro do lambda de conteúdo do `Scaffold`,
     sem receiver `BoxWithConstraintsScope` — largura capturada em `shellWidthDp` no
     escopo `BoxWithConstraints` e reutilizada.
  3. `McpScreen.kt:280` chamava `McpToolInvoker.invoke()` sem o parâmetro `client` —
     passado o `client` já obtido logo acima.
  4. 4 nomes de teste com `;`/`:` (ilegais em nomes de método JVM no Kotlin 2.5):
     renomeados (`;`→`and`, `:`→`-`), sem mudar o que testam.
  5. `McpClient.listTools()` chamava `.ifBlank` sobre `optString("nextCursor", null)`
     nulo → NPE em 2 testes — `?.ifBlank { null }`.
  6. **Deadlock real em `StdioTransport.close()`:** `reader.close()` travava para sempre
     porque `readLine()` segura o lock do reader enquanto bloqueada, e fechar o lado
     de leitura de um `PipedInputStream` não a desbloqueia (`read()` só checa
     `closedByReader` na entrada; a suíte ficou 17 min travada). Correção: `close()`
     agora interrompe a thread leitora (`interrupt()` desbloqueia o `wait(1000)` do
     pipe), fecha o stream bruto e destrói o filho via `onClose()` — e nunca mais
     chama `reader.close()` de outra thread (o `BufferedReader` não guarda recurso
     além do stream bruto).
  7. `StreamableHttpTransportTest` (`malformed JSON...`) retornava o resultado de
     `assertThrows` e o JUnit 4 rejeitou a classe ("should be void") — método
     convertido para corpo de bloco, comportamento idêntico.
- **Entregáveis desta versão:** `NEXCODE-1.0.0-DEBUG.apk` (+ SHA-256),
  `NEXCODE-Studio-1.0.0-source.zip`, `NEXCODE-1.0.0-RELEASE-NOTES.md`,
  `docs/validation-1.0.0.md`. Validação em aparelho (Redmi 13) pendente — ver
  `docs/validation-1.0.0.md` e as release notes.

## 0.9.9 — security hardening (deep audit + fixes, Etapa 3) — 2026-12-09

> Version metadata: `versionName=0.9.9`, `versionCode=14`. Full audit in
> `docs/audit-0.9.9/` (synthesis `00-sintese-0.9.9.md` + reports 01–06).
> Fixes below are grouped by correction team (A: vault/providers/chat;
> B: terminal/shell/Shizuku/native; C: installers/Pocket Linux/Build Engine;
> D: files/SAF/preview/build config/docs) and by the coordinator's
> integration patches. IDs refer to the audit synthesis. No Gradle task
> completed in the teams' sessions (subagent TCP block — the coordinator
> runs all builds/tests); Equipe D's 24 new tests were compiled and executed
> standalone on the JVM with kotlinc 2.2.10 + JUnit 4.13.2 (24/24 passed),
> Equipe C type-checked its 9 main + 5 test files offline with kotlinc
> 2.2.10 (exit 0). Full Gradle verification by the coordinator is recorded
> in "Verificação final (coordenador)" below.

### Equipe D — files, SAF, preview, build config, docs

- **H-02 — release hardening:** `buildTypes { release { isMinifyEnabled=true; isShrinkResources=true; proguardFiles(...) } }` with `app/proguard-rules.pro` keeping `NexcodeUserService`, the hand-written Binder `INexcodeService.Stub`/`Proxy` (transaction codes unchanged) and the JNI PTY bridge. `signingConfig` reads `keystore.properties` from outside the tree (`NEXCODE_KEYSTORE_PROPERTIES` env var, `../keystore.properties`, or the gitignored repo-root file — never committed); without it `assembleRelease` is unsigned by design and warns at configuration time. `debug` stays explicitly debuggable for development only.
- **H-11 — Kotlin 2.2.10 → 2.5.0** (root `build.gradle.kts` / version catalog): fixes CVE-2026-53914 / GHSA-r937-wjx7-w2jp (unsafe deserialization in the Kotlin build cache). Compose BOM stays pinned at 2025.09.01 — intentional, documented; upgrade only with an SDK-37 build.
- **M-18 — `org.tukaani:xz` 1.10 → 1.12.**
- **M-06 — staging hygiene:** `stageWorkspace` now excludes sensitive files using the same `AgentWorkspaceContextBuilder.isSensitiveFile()` predicate the agent uses (`.env*`, `.ssh/`, `secrets/`, `credentials/`, `*.pem/key/p12/jks/keystore`, `service-account.json`, `google-services.json`, …), plus credential-only directories wholesale. The previous preview directory is deleted once the new staging is ready (never before — the WebView may still be serving from it). New `WorkspaceRepository.clearWorkspaceCaches()` (preview + build staging + SAF backups + checkpoints) runs when a workspace is forgotten or replaced; `purgeExpiredStaging()` (24h) runs on attach and on restore/startup. Pocket Linux session directories are intentionally not deleted (live-session lifecycle belongs to the session owner).
- **M-07 / L-03 — preview:** new `PreviewAssetPolicy` — the WebView is served only real web-asset extensions (`html/css/js/img/font/media/wasm/…`); dotfiles and credential files (including `.json` credential files, via the sensitive-file predicate) get 404. DOM storage is wiped whenever the file or the project changes (the `preview.invalid` origin is shared across files/projects) and when the preview is disposed.
- **M-08 — SAF writes:** `writeTextFile` now snapshots the current bytes into an app-private backup (`filesDir/saf-write-backups/saf-<sha256(documentId)>.bak`), overwrites, then re-reads and compares SHA-256; on any mismatch the backup is written back and verified, and the error says so. The backup is deleted on success so previous content never lingers; a backup that survives a failed restore is pruned by the 24h sweep. `storeBuildArtifact` verifies the exported APK copy by SHA-256 and deletes it on mismatch. Temp-document + rename was evaluated and REJECTED (documented in code): API 36 has no `buildParentDocumentUriUsingTree`, and replacing the document changes its documentId on path-based providers while the editor keeps the original id. Residual risk (crash between provider write and restore) is documented in `SECURITY.md`.
- **L-01 — certificate pinning:** SPKI pin-sets in `network_security_config.xml` for `dl.google.com` (GTS Root R1 primary + R3/R4 ECDSA backups, exp. 2036-06-22) and `packages.termux.dev` (ISRG Root YR primary + ISRG Root X1 backup, exp. 2032-09-02). Pins are root keys on purpose (leaves rotate every 30–90 days); every pin was verified from two independent sources and the Termux chain was verified with openssl (`leaf <- YR1 <- Root YR <- ISRG Root X1: OK`). Rotation procedure documented in the XML and `SECURITY.md`. Configurable AI providers are deliberately NOT pinned (arbitrary user-configured hosts) — documented only.
- **L-02 — preview console redaction:** console lines now pass through `SecretRedactor.redact()` before reaching the visible log.
- **L-25 — CI SHA pinning:** all five actions in `.github/workflows/android-ci.yml` pinned by full commit SHA with the tag in the comment (checkout v4.4.0, setup-java v4.9.1, setup-gradle v4.4.3, setup-android v3.2.2, upload-artifact v4.6.2 — SHAs resolved via `git ls-remote`).
- **FLAG_SECURE (F-14):** `MainActivity` sets `FLAG_SECURE` by default, with a documented `ALLOW_SCREEN_CAPTURE = false` constant to switch it off for support screenshots.
- **Version catalog (INFO F6):** `gradle/libs.versions.toml` adopted — mechanical move, no version changed; `build.gradle.kts` and `app/build.gradle.kts` now use `libs.*` accessors.
- **Gitleaks hygiene:** new `.gitleaks.toml` with `[extend] useDefault = true` (all default rules kept) and an allowlist for the two synthetic `SecretRedactor` test fixtures in `PortedToolsTest.kt` (sequential `gsk_…` placeholder and truncated PEM block) — no real secret allowlisted.
- **L-12 (applied by the coordinator at integration):** `NexcodeViewModel.handleError`/`reportError` now map every error to a generic message plus a redacted `errorDetail` (absolute paths stripped, 300-char cap) shown behind "DETALHES" in Settings and under the main error banner; the 10 remaining raw `error.message` sites (apply proposal, checkpoint restore, code-graph index, base install, distro install, SDK install, Pocket Linux start, preview assets, project search, APK inspector) were converted to generic messages with `errorDetail` where the UI has a detail slot.
- **Tests added (24 new, all passing standalone on JVM):** `WorkspaceStagingFilterTest` (10), `FileCheckpointStoreCleanupTest` (5), `SafWriteBackupTest` (4), `PreviewAssetPolicyTest` (5). `FileCheckpointStore` gained `deleteAll()` and `purgeExpired()`; `WorkspaceFileRules` gained `bytesToHex()`.
- **Docs:** `SECURITY.md` rewritten with the updated threat model (what is protected, what is NOT — RE is not prevented, proot is not a sandbox, Play Integrity N/A, MASVS L2/R out of scope by decision); `docs/BUILD_GUIDE.md` updated with the canonical SDK (`~/workspace/android-sdk`, NDK 27.2.12479018), the coordinator-only Gradle rule and the 8899 relay, release signing and the version catalog.

### Equipe A — vault, providers, chat

- **H-01 — provider keyRef preserved:** editing a provider without retyping the key no longer discards `keyRef` and orphans the ciphertext (`resolveSavedKeyRef()`); orphaned vault entries are swept (`pruneOrphanedKeyRefs()`).
- **H-03 — chat history redaction:** prompts are redacted before persistence and stored sessions are migrated (`redactStoredSessions()`).
- **M-02 — known-hosts confirmation:** connecting to an unknown host now asks for confirmation.
- **M-05 — StrongBox-first Keystore:** StrongBox preferred with TEE fallback; legacy no-AAD ciphertexts are migrated eagerly (marked `aad_migrated`); the legacy no-AAD fallback is kept DEPRECATED for one more version.
- **M-16 — provider context exclusion:** sensitive files are excluded from the context sent to providers.
- **M-17 — provider errors:** centralized redacted provider error formatting.
- **L-05 — dead `maskApiKey()` removed; L-06 — per-item parse; L-10 — 14 SecretRedactor prefix tests; L-11 — HTTP exception restricted to Ollama; L-13 — the master Keystore key is deleted when the last provider is removed (`forgetAllProviderKeys()`); L-14 — build-output redaction with a toggle; L-12 (core) — generic `handleError()` + `errorDetail` field.**
- **Tests added (41 new):** `SecretRedactorPrefixesTest` (14), `ProviderKeyRefTest` (17), `ChatSessionRedactionTest` (10). `ProviderConfigTest.kt` was edited minimally (2 assertions changed by construction for L-05/L-11).

### Equipe B — terminal, shell, Shizuku, native

- **C-01 — inline interpreter code closed:** a per-interpreter option parser (`parseInterpreterArgs` + `INLINE_CODE_FLAG_TABLE` for sh/bash/dash/zsh, python, node, perl, ruby, php) blocks glued/grouped/long inline-code flags (`sh -c'…'`, `sh -ec`, `node --eval`, `php -r`, `perl -E`) and stdin-fed interpreters (`echo … | sh`). Divergence correction (second audit, 2026-12-09): the earlier note claiming the canonical `sh -c 'rm -rf /'` was already blocked in 0.9.3.1 was WRONG — traced against the extracted base, the quoted form passed there (`isRmRoot` failed on the quote-prefixed `rm`, the quote-aware tokenizer produced one token, and the interpreter branch skipped the path check); only the unquoted form was blocked. C-01 was genuinely open in 0.9.3.1 and is genuinely closed now (total inline-code prohibition).
- **C-02 — Shizuku caller verification:** `Stub.onTransact` checks `isCallerAllowed()` before reading any argument (except the public `INTERFACE_TRANSACTION`); the service allows only its own process UID or the app UID resolved via PackageManager, failing closed without a Context; the server revalidates argv/env/dir (`validateServerSide`); transaction codes frozen (no renumbering).
- **H-05 — `spawnDetached` containment:** detached log root is `/data/local/tmp/service-logs`; log paths are canonicalized and prefix-checked (blank/NUL/`..`/symlink/out-of-root rejected, re-checked after creation).
- **H-06 — script content scanning:** `scanScripts`/`scanScriptFile` (256 KiB/file, 1 MiB/command, depth 2, 4 candidates); comments stripped quote-aware; danger patterns checked on de-commented text; missing/oversized/over-budget scripts fail closed.
- **H-07 — terminal denied roots (mechanism):** `denyReason()` accepts opt-in `deniedRoots`/`allowedRoots`; `infraDeniedRoots()` blocks `linux/`, `android-sdk/`, `linux-workspaces/`, `checkpoints/`, `shared_prefs/`, `databases/`; Linux sessions use `linuxTerminalDeniedRoots()` (drops `linux/`) with the session staging directory as `allowedRoot` carve-out. Call-site applied by the coordinator at integration.
- **H-08 — dead privileged code removed:** `grantKey`/`isGranted`/`isShellTool` deleted; `runPrivileged` kept with a KDoc stating the server-side validation (C-02) is the boundary.
- **M-04 — privilege model documented:** the service runs as the Shizuku server UID (shell 2000 or root 0 via Sui); `privilegedUid()` is a capability probe (0 = root file ops available, 2000 = shell only) and the UI must reflect `getUid() != 0` as root browsing unavailable; Settings text updated at integration.
- **M-10 — PTY resource limits:** `setChildRlimits()` in `pty.cpp` (NPROC 512, AS 4 GiB, CPU 7200 s, best-effort); `MAX_SIMULTANEOUS_SESSIONS = 8`; the ViewModel now surfaces the 9th-session refusal as a notice instead of crashing (integration).
- **M-11 — reflection health:** reflection failures log and feed `reflectionHealth`; `pidOf()` uses `Process.pid()` (API 26+); a null pid in `spawnDetached` kills the just-started process instead of returning -1 with it alive.
- **M-12 — process-group identity:** `killGroup`/`cleanOrphanGroup` verify the recorded start-time (refuses on pid reuse) and only signal a group with live members; detached jobs are killed on completion by design — `spawnDetached` is the only surviving-job path (opt-in would need a wire-protocol change).
- **M-13 — timeouts and concurrency:** `timeoutMs` clamped to 600_000 ms; max 8 concurrent privileged commands with explicit rejection.
- **M-14 — Linux terminal policy is advisory:** the guest→host rewrite does not see runtime-built paths and does not restrict the guest; the boundary is proot.
- **M-15 — pipe termination kills the tree:** `terminate()` kills `-pid`, sweeps `/proc` descendants and `destroyForcibly()` as fallback.
- **L-14 — terminal snapshot redaction:** `SecretRedactor` applied in `snapshotLines()` (display only; the raw transcript stays in memory).
- **L-20 — PTY chdir failure:** the child writes the error to fd 2 and `_exit(126)` instead of falling through to `/`.
- **L-21 — PTY fd leak:** the wait thread closes the master fd after SIGHUP so the blocked reader terminates.
- **L-22 — service `destroy()` no longer calls `System.exit(0)`; L-23 — `RootFileOperations.list()` streams with per-page ordering (was global); L-24 — `refresh()` returns `NOT_BOUND` (not `GRANTED`) when the permission exists but the service is unbound; pipe env is cleared before `putAll`, `TERM` defaults to `dumb`.**
- **Tests added (56 new, none run by the team):** `ShellPolicyHardeningTest` (34), `ShizukuServiceTest` (17), `TerminalHardeningTest` (5). Full Parcel round-trip testing needs an instrumented device test (L-24a).

### Equipe C — installers, Pocket Linux, Build Engine

- **H-04 — real GPG verification for Termux:** `install()` downloads `Release` (≤1 MiB) + `Release.gpg` (≤64 KiB), verifies the signature with JDK-only crypto against the pinned Termux RSA-4096 key (fingerprint `CC72CF8B…57CF20C`), then checks the downloaded `Packages` bytes against the SHA-256 from the signed `Release` before any `.deb` download; any failure fails closed. SDK side: `platformArchive()` reads `<checksum type="sha256">` when published — verified 2026-12-09 that `repository2-3.xml` publishes only SHA-1 (916 occurrences, zero SHA-256), so the SHA-1 + TLS fallback stays, documented as a TLS dependency, not a silent downgrade.
- **M-03 — OCI digest pinning for Pocket Linux:** `pinnedDigest` + `installReference()` (`tag@digest`): debian:trixie `sha256:3cda3c…dafba2`, ubuntu:26.04 `sha256:a8417d…10edd` (Docker Hub index digests, 2026-12-09); proot-distro verifies the whole pull chain by digest; pre-0.9.9 manifests with the plain tag still validate as a migration path; any other digest/tag is refused. Stronger than the synthesis fallback (tag pin + TLS).
- **H-09 — Build Engine timeout:** `buildTimeoutMs` (default 60 min), daemon watchdog kills the build group on expiry, `build()` fails with `IllegalStateException` on timeout.
- **M-15 — build process-group kill:** builds run via `/system/bin/setsid` when present; `cancel()` and the watchdog use `killProcessTree` (SIGKILL to the group, `kill -9 -pid`, `pkill` fallbacks, `destroyForcibly()`); never signals PID 0/1; the start/`activeProcess` race is closed (a `cancel()` in that window kills the process and throws `CancellationException`).
- **M-09 — .deb modes masked** to owner-only + execution where needed (0777 → 0744, …); **L-04 — SDK checksum** (see H-04); **L-15 — `verifyNoSymlinkParents`** (NOFOLLOW per-component check before/after `mkdirs` in SDK extraction); **L-16 — .deb symlink handling:** a symlink destination is deleted before writing (never written through), post-write canonical-path proof, files under package-created directory symlinks refused fail-closed; **L-17 — generic User-Agent** `"NEXCODE-Studio"` (no app version) and `TERMUX_VERSION`/`TERMUX_APP__APP_VERSION_NAME` removed from the guest environment.
- **BASELINE — injectable free-space check:** `freeSpaceBytes: (File) -> Long` (default `usableSpace`); the 512 MiB production requirement is unchanged; the two pre-existing `LinuxEnvironmentTest` failures are now testable by injecting space.
- **Tests added/adjusted:** new `TermuxReleaseVerifierTest` (real `Release` + `Release.gpg` fixtures from `packages.termux.dev`, 2026-12-09), `DebArchiveInstallerTest`, `AndroidSdkSecurityTest`; `LinuxEnvironmentTest` adjusted for injected space + digest assertions; `AndroidOnDeviceBuildEngineTest` extended (timeout, setsid, watchdog kill). Offline kotlinc type-check of the 9 main + 5 test files: exit 0 (caught and fixed 2 real `0xFF` byte-literal errors).

### Integração (coordenador)

- Applied the Equipe B H-07 call-site patch in `NexcodeViewModel.sendTerminalInput` and the NOT_BOUND patch in `SettingsScreen` (both anchors verified verbatim before applying).
- Applied the Equipe D L-12 residual patch (10 sites: ViewModel 1016/1810/1965–1966/2016/2206/2254/2296/2353/2386 + `NexcodeApp.kt:164`).
- Wired the Equipe A gap in `NexcodeApp.kt`: `SettingsScreen` now receives `errorDetail`, `onForgetAllKeys`, `outputRedactionEnabled`, `onToggleOutputRedaction`; the main error banner renders `errorDetail` behind an expandable "DETALHES" (same pattern as Settings).
- Updated the outdated Shizuku UID text in Settings (M-04) and made `openTerminalSession()` surface the 8-session limit as a notice (M-10).
- **mobsfscan follow-up (coordinator):** mobsfscan 1.2.0 flagged `Runtime.exec` kill fallbacks (reviewed: fixed binaries + integer pids only — not user-controlled, false positive) and 18 `Log.*` calls in `NexcodeUserService` (the audit synthesis claim of "zero Log.* in main code" was wrong — the service logs rejections by design). Two of those logs echoed raw ShellPolicy denial reasons, which can embed user-controlled values (env var contents, paths); they are now passed through `SecretRedactor.redact()` before logcat (the caller still receives the full denial). Added `core/tools/ProcessPid.kt` (`pidOfProcess`) after proving `Process.pid()`/`ProcessHandle` do not exist in the compile-time android.jar — see "Verification" below.
- `README.md` version updated to 0.9.9; `SECURITY.md` consolidated with the H-09 build-executes-code warning, GPG/digest download verification, H-07 denied roots, C-02 caller verification and the L-14 coverage update.

### Segunda auditoria independente (coordenador, 2026-12-09)

A read-only second audit verified every critical/high fix in the current code, hunted regressions, and cross-checked the changelog against the code. Verdict: the central security work is confirmed (C-01, C-02, H-01–H-05, H-07–H-11); it found 1 medium silently unimplemented (M-01), 1 partial high (H-06, specific hole), and 4 low residuals. All were fixed below except the items explicitly noted as documented residuals.

- **M-01 — provider response unbounded (medium, was NOT implemented):** `HttpAiProvider` read streams with no byte cap and no total deadline (the 120 s per-read timeout bounds neither), and `NexcodeViewModel.sendChatPrompt` accumulated the response in a `StringBuilder` and redacted the whole accumulated string per chunk (O(n²)). Fixed: the provider now caps one streamed response at 200 000 chars (~50k tokens) and the total stream time at 10 minutes, enforced at the provider boundary so `stream()` and `generate()` are both covered; the guarded callback throws a plain `IllegalStateException` (never swallowed — every `onChunk` call site now runs outside its `runCatching`); the ViewModel redacts only the delta per chunk and runs one final full redaction before persisting (catches secrets split across chunk boundaries). New tests: `HttpAiProviderCapTest` (3 tests, local JDK HttpServer, no network). The 10-minute deadline itself is NOT covered by a test (not exercisable in reasonable time); only the char cap is executed.
- **H-06 — `eval`/`source` inside scanned scripts (partial, hole closed):** in script mode the wrapper block did not apply, so `eval 'rm -rf /'` and `source ./evil.sh` escaped the scan entirely. Fixed in `checkSubCommand`: in script mode, literal `eval` arguments are re-checked by recursive `deny()` (dynamic content is blocked; recursion is depth-capped at `MAX_SCRIPT_SCAN_DEPTH` — an unbounded `eval eval …` chain cannot overflow the stack), and `source`/`.` targets are scanned as required script candidates. New tests: 7 R-2 cases in `ShellPolicyHardeningTest`.
- **R-3 — unredacted log path:** `NexcodeUserService` had a 4th denial log (`spawnDetached` post-creation re-check) echoing the raw caller-controlled `logPath`; now `SecretRedactor.redact()` like the other three.
- **R-4 — server-side revalidation without the H-07 denylist:** `validateServerSide` and the `runPrivileged` preflight called `denyReason` without `deniedRoots`; both now pass `ShellPolicy.infraDeniedRoots(root)` (a direct binder caller can no longer reach `filesDir/checkpoints/`, `filesDir/linux/`, etc. via `exec` arguments; the cwd was already guarded).
- **R-5 — TOCTOU in detached-log `mkdirs`:** the canonical parent is now re-checked right after `mkdirs()` (before `createNewFile()`), so a symlink swap in that window cannot make `mkdirs` create directories outside the service log root.
- **R-6 — L-12 residual (2 sites):** `refreshLinuxStatus` no longer embeds `validateRootfs`'s message (may contain absolute paths) — it now reports a generic "Instalação inválida."; `PocketLinuxDistroInstaller` no longer embeds the nested exception's raw message in the rethrown exception (the proot output tail stays — it is redacted + path-stripped downstream by `errorDetailFor`).
- **C-01 — changelog correction:** the earlier note claiming the canonical `sh -c 'rm -rf /'` was already blocked in 0.9.3.1 was wrong (see the C-01 entry above, corrected). The test-file comment in `ShellPolicyHardeningTest.kt` was corrected the same way.
- **Documented residuals from the second audit:** the no-AAD legacy fallback still allows ciphertext transplant between `keyRef`s until its scheduled removal in the next version (R-7, decision documented in `KeystoreProviderKeyVault.kt`); Google SPKI pins (L-01) could not be verified from this sandbox (egress MITM) and must be validated in an environment without MITM before trusting `dl.google.com` pinning in production — the Termux pins were verified live and are correct.
- **Test dependency `org.json:json` 20260719 (test-only):** unit tests run against android.jar with `isReturnDefaultValues=true`, so `JSONObject.toString()` returns null there and the new `HttpAiProviderCapTest` could not execute the provider at all (all 3 tests failed with NPE at `body.toString()`). The real org.json on the test classpath shadows the stub. 20260719 was chosen because 20180813 has 3 OSV vulnerabilities and 20240303/20250517 still have 1 (GHSA-ghc9-756g-vrcv, fixed in 20260719; verified 0 vulns via OSV API). Test scope only — it never ships in the APK.

### Verificação final (coordenador, 2026-12-09)

- **Unit tests:** `:app:testDebugUnitTest` — **403 tests, 0 failures, 0 errors, 0 skipped** (43 XML result files). Baseline 0.9.3.1 was 240 tests (238 passed, 2 environmental failures — both fixed by the injectable free-space check). New test files added during 0.9.9 account for 161 tests (42 Equipe A + 63 Equipe B + 22 Equipe C + 24 Equipe D + 10 second-audit R-2/M-01); the other 2 are tests the teams added to pre-existing suites (240 + 161 + 2 = 403). Log: `build-0.9.9-test5.log`.
- **Lint:** `:app:lintDebug` — **0 errors, 53 warnings, 1 hint** (baseline: 0 errors, 48 warnings, 1 hint; the +5 are the same pre-existing categories plus one `NewerVersionAvailable` for the test-only org.json pin). Log: `build-0.9.9-test5.log`.
- **Debug APK:** `app/build/outputs/apk/debug/app-debug.apk` — 12,422,629 B, badging vc 14 / 0.9.9, SHA-256 `3e75269b622fabf5e35011e537daf9759e574cfc00b35c4d4f6ae40b2056cf6a`, apksigner verify OK (v2, debug-signed).
- **Release APK:** `app/build/outputs/apk/release/app-release-unsigned.apk` — 1,690,193 B, badging vc 14 / 0.9.9, SHA-256 `8808e9b4dab582c55c5390fc7cc6252a2d13eacdee059ffca006d28d1be9e965`, **unsigned by design** (no keystore configured). R8 mapping (38 MB) keeps `NexcodeUserService`, `INexcodeService`/`$Stub`/`$Proxy`, `Pty` unobfuscated (verified in `mapping.txt`). No keystore/properties/pem/key files inside the APK (listing checked).
- **Static tools (final tree):** Gitleaks 8.28.0 — no leaks; Semgrep CE (`--config auto`) on the 6 second-audit files — 0 findings (full-tree run earlier: 2 findings, both reviewed false positives — GCM IV generated fresh per encryption); mobsfscan 1.2.0 — 5 `Runtime.exec` findings (reviewed: fixed binaries + integer pids, false positive), 19 `Log.*` findings in `NexcodeUserService` (all reviewed: fixed strings, integer UIDs/pids, package names, or `SecretRedactor.redact()` — including the 2 new R-3/R-5 logs), 1 cleartext-config finding (localhost-only Ollama, L-11 by design), 1 task-hijacking heuristic (stale: targetSdk is 36, not <29); JADX 1.5.3 on the earlier release APK confirmed the C-02 gate and StrongBox guard in shipped code (16 decompile errors, typical for R8'd code); OSV-Scanner + OSV API on resolved dependencies — all clean, including Kotlin 2.5.0 and org.json 20260719.
- **Build incidents:** the final `assembleDebug+assembleRelease` run died mid-release when the Gradle daemon disappeared unexpectedly (environment flake, no code error); debug had already completed and the release was rebuilt alone afterwards (`build-0.9.9-assemble-release2.log`, BUILD SUCCESSFUL in 5m 8s). One earlier full-build attempt was interrupted by a runtime restart (debug completed, release did not) and was redone.
- **NOT verified here (device-only):** third-app binding of `NexcodeUserService`; real `proot-distro login --isolated` binds and guest escape; `pidOf`/`waitpid`/`prctl` reflection on device; who creates `/data/local/tmp/nexcode*` and with what mode; Keystore hardware backing / StrongBox presence / locked-screen behavior on the Redmi 13; full Parcel round-trip (needs instrumented test); Termux GPG flow, digest-pinned installs, build cancel/timeout on device; the 10-minute provider deadline (code-reviewed only — not exercisable in a unit test in reasonable time); Google SPKI pins (egress MITM in this sandbox).

## 0.9.3.1 — independent audit corrections (2026-12-09)

- Fixed the `tee` classification bug and added explicit write-target validation for common file-mutating commands, including `touch`, `mkdir`, `rm`, `mv`, `cp`, `install`, `ln`, `dd`, metadata writers, in-place stream editors, archive/download tools, editor targets and compiler output options.
- Restricted symlink creation to canonical target/link paths within one approved scratch root; system read paths such as `/tmp` and `/etc` are no longer accepted as symlink targets.
- Removed unsafe canonicalization fallbacks. Unresolvable paths, unknown environment variables, tilde expansion, process substitution, here-documents, brace expansion and unsupported clobber redirection now fail closed in the preflight checker.
- Hardened workspace staging: validate destination under app-private files/cache roots before deleting it, reject symlinked path components and duplicate provider names, and use path-aware containment.
- Moved AI provider network I/O to `Dispatchers.IO`, disabled redirects, added deterministic connection cleanup and cancellation checks, corrected Ollama non-2xx handling, and redacted provider errors/generated output. Redacted open-file context and user prompts before provider transmission; reject provider URLs containing credentials/query strings or non-local HTTP.
- Updated stale visible/runtime version strings; set `versionName=0.9.3.1`, `versionCode=13`; restored executable permission on `gradlew` in the distribution.
- Added fourteen ShellPolicy regression methods and one provider-URL validation test; source now contains 240 `@Test` declarations.
- Validation in this environment: ZIP integrity/hash verified; 61 focused ShellPolicy/FuzzyEdit/SecretRedactor tests and 8 ProviderConfig tests passed after the final targeted changes. `HttpAiProvider.kt` and `KeystoreProviderKeyVault.kt` passed isolated Kotlin syntax checks against local stubs. After restoring the missing local OpenJDK security/crypto policy files for this check, the Gradle wrapper started but could not download Gradle 9.6.0 (`UnknownHostException: services.gradle.org`). No Gradle task completed. No APK or physical-device validation is claimed.
- Added tracked terminal working directories, rejected chained/state-mutating shell commands and inline interpreter code, required Shizuku absolute executable, workspace/cwd and allowlisted-environment validation, and delayed Linux staging cleanup until the process exits.
- Bound AES-GCM ciphertext to provider key references with AAD and added transparent migration for existing 0.9.3 key ciphertext.
- Security note: ShellPolicy remains best-effort preflight validation, not a complete parser or sandbox. The Android OS app sandbox is the real security boundary.

## 0.9.3 — Harness-reported shell-policy hardening and build verification (2026-12-09)

> Historical note: the 0.9.3 section below records the Harness report at that time. The later independent 0.9.3.1 audit found additional bypasses and corrected known cases. These historical claims are not evidence that ShellPolicy is a complete shell parser or security sandbox.

- Reworked `ShellPolicy.kt` as a static preflight checker (not a complete shell parser or OS sandbox): canonicalization (`File.canonicalPath`) is used to defeat symlink/traversal tricks; `cd`/`pushd`/`popd` cannot use implicit home/stack navigation (`cd /`, `cd /etc`, `cd ~`, `cd -`, `pushd`, `popd`); explicit directory targets must resolve inside the active workspace; redirection targets (`>`, `>>`, `<`) outside the workspace are denied; only explicit NEXCODE staging/scratch roots remain writable outside the workspace; relative paths are resolved against the active cwd and checked for workspace containment; chained commands (`;`, `&&`, `||`, `|`), embedded shell commands (`sh -c`, `python3 -c`), variable expansion (`$HOME`, `${PWD}`, `$(pwd)`), subshells (`$(...)`), ANSI-C escapes (`$'..'`) and special characters are all validated before execution.
- Added 13 new ShellPolicy regression tests covering root escape, system-path cd, append redirection, cat/tee outside workspace, HOME variable expansion, traversal via redirection target, ANSI-C dotdot escape, subshell escape, semicolon/pipe chaining, and scratch-root writes. Full suite: 225 tests, 0 failures.
- Fixed two `LinuxEnvironmentTest` methods to have JUnit 4-compatible `void`/`Unit` signatures instead of returning the Boolean result of `deleteRecursively()`.
- Fixed `checkRelativePath` to fall back to `absoluteFile` when `canonicalFile` is unavailable, preventing false positives when workspace directories do not exist on the test host.
- Wrapped `workspaceRoot.canonicalPath` and `File(path).canonicalPath` in try/catch fallbacks so the policy never crashes on inaccessible paths — it fails closed instead.
- `isAllowedWritePath` now explicitly includes all three exec-capable scratch roots (`/data/local/tmp/nexcode`, `/data/local/tmp/nexcode-scratch`, app-private mirrors) so legitimate scratch writes are never rejected.
- Updated `versionName` to `0.9.3` and `versionCode` to `12`.
- Verified build results: `:app:compileDebugKotlin` BUILD SUCCESSFUL (0 errors); `:app:testDebugUnitTest` BUILD SUCCESSFUL (225 tests, 0 failures); `:app:lintDebug` BUILD SUCCESSFUL (0 errors). `:app:assembleDebug` cannot complete in this environment because the Android SDK ships CMake 3.22.1 as an **x86-64 ELF binary** (`cmake[1]: syntax error: unexpected ')'`) while the device is **arm64-v8a** — this is an environment/toolchain limitation, not a source-code defect. The native PTY library (`pty.cpp`) source is unchanged and correct.

## 0.9.2 — shell sandbox boundary hardening (audit-correction candidate)

- Tightened `ShellPolicy` so directory changes cannot rely on the read-only system-path allowlist; `cd`/`pushd`/`popd` cannot use implicit home/stack navigation, and explicit directory targets must resolve inside the active workspace.
- Redirection targets outside the workspace are now denied even when Android canonicalizes aliases such as `/etc` into a system path. Only the explicit NEXCODE staging/scratch roots remain writable outside the workspace.
- Relative `cd` and redirection paths are resolved against the active working directory and checked for workspace containment; validation fails closed when no workspace root is available.
- Added regression coverage for system-path and implicit directory changes, command chaining/newlines, embedded shell commands, system-path redirection, scratch-root writes, and relative paths from outside the workspace.
- Fixed two `LinuxEnvironmentTest` methods to have JUnit 4-compatible `void`/`Unit` signatures instead of returning the Boolean result of `deleteRecursively()`.
- Standalone Kotlin/JVM policy probe: 22/22 cases passed. Full Android Gradle tests, lint, native CMake build, APK assembly and Redmi 13 validation remain pending.

## 0.9.1 — independent-audit compile-blocker corrections (not build-verified)

- Fixed SAF APK creation to call `DocumentsContract.createDocument` with the active `ContentResolver`.
- Fixed nullable agent-review result handling in `NexcodeViewModel`.
- Imported the same-module `AndroidBuildToolchain` object where its launcher repair and Build Tools setup are called.
- Re-inspected `SecretRedactor.kt` and `HttpAiProvider.kt`: the alleged `[redacted]` source corruption was not present in the audited 0.9.0 archive; their intentional redaction strings and Authorization headers remain unchanged.
- Gradle/Android compilation, full tests, lint, APK assembly and Redmi 13 runtime validation remain NOT RUN because the Gradle distribution host could not be resolved from the current environment.


## 0.9.0 — stability and release hardening (source snapshot; not release-verified)

- Hardened APK ZIP metadata inspection with a single-pass bounded scan, duplicate-entry rejection, per-entry and aggregate path-name budgets, a manifest size limit, and numeric multidex ordering.
- Added focused archive-reader tests for entry-count, path-length and manifest-size boundaries, plus empty-manifest rejection.
- Fixed Android CI provisioning to install the project's pinned NDK `27.2.12479018` and CMake `3.22.1`; the previous workflow omitted both despite the native PTY build requiring them.
- Removed a duplicate test JVM class name between `PortedToolsTest.kt` and `SecretRedactorTest.kt`, so the full test source set no longer declares the same fully qualified test class twice.
- Documented the complete SDK/NDK/CMake toolchain and separated implementation evidence from actual Gradle/device verification.
- Version metadata: 0.9.0 / versionCode 9.
- Focused local JVM tests: 128 passed, 0 failed across 20 pure-Kotlin test classes, including APK archive hardening, line navigation, responsive layout, agent state/parser, editor state, diff/patch, workspace rules, provider config, RepoMap and shell/privacy helpers. The official Gradle test task, Compose compilation, lint, APK build, remote CI and physical-device validation remain NOT RUN because this environment cannot resolve `services.gradle.org` and has no Android SDK/ADB.

## 0.8.0 — responsive IDE integration

- Centralized responsive layout decisions for the persistent Explorer breakpoint, compact top bar and expanded bottom-panel sizing.
- Moved the command palette into the top-bar overflow on narrow windows while preserving the action; removed the non-functional drawer trigger from wide layouts.
- Made editor modes, bottom-panel tabs, terminal sessions and Assistant quick actions horizontally scrollable instead of clipping their controls.
- Sized the expanded bottom panel from current workspace Compose constraints, capped the whole panel at 40% of available height and added a compact low-height hint instead of clipping terminal controls.
- Connected Problems navigation to the editor: choosing a diagnostic opens Código, collapses the bottom panel and positions the selection at its line; LF/CRLF and blank-line offsets are covered.
- Raised the file-tab close target to 48dp and added accessibility descriptions to primary icon-only controls.
- Preserved Jetpack Compose, SAF, the 0.7.0 AI agent, Linux/Build Engine, Preview, Shizuku and APK Inspector.
- Version metadata: 0.8.0 / versionCode 8.
- Focused tests: 58/58 existing 0.7 baseline and 8/8 new responsive/navigation tests. Gradle, Compose, lint, APK and physical-device verification remain blocked/not run; see `docs/STATUS-0.8.0.md`.

## 0.7.0 — workspace-aware AI Developer

- Replaced the single-open-file agent proposal with a bounded SAF workspace scan and automatic RepoMap generation, preserving full workspace-relative paths and open-tab context.
- Added a guarded agent lifecycle for discover, plan, propose, review/apply and static verification; cancellation invalidates stale provider runs.
- Added a bounded unified-diff response parser and safe multi-file validation; proposals are restricted to up to 20 existing writable files and are reviewed per hunk before writing.
- Added workspace identity and SHA-256 conflict checks to agent read/write operations, plus path hardening and SHA-256-verified checkpoint snapshots.
- Added checkpoint rewind across proposed files, per-file application state and progress/error reporting for SAF providers.
- Added credential-store exclusions and secret redaction in provider context and RepoMap; redacted files are not writable by the agent.
- Added a guard that requires unsaved editor files to be saved and re-scanned before an agent diff can be applied.
- Version metadata: 0.7.0 / versionCode 7.
- No arbitrary AI shell execution, no agent-created/deleted/renamed files, and no embedded GGUF/llama.cpp/Vulkan runtime are included.
- Focused Kotlin/JVM tests: 58/58 passed in a local harness. Android Gradle, Compose, lint, APK and device verification remain unrun; see `docs/STATUS-0.7.0.md`.

## 0.6.0 — real PRoot distributions and build-toolchain checks

- Added Debian 13 Trixie (`debian:trixie`) and Ubuntu 26.04 LTS (`ubuntu:26.04`) OCI distribution options through the upstream Termux `proot-distro` installer.
- Added app-private install orchestration, architecture selection, cancellation/log streaming, PRoot-Distro manifest validation, `/etc/os-release` identity validation and executable-shell validation.
- Replaced the fabricated empty Linux guest launch with a real `proot-distro login` session. The terminal uses isolated host bindings and mounts the staged workspace at `/workspace`; edits remain a private snapshot and do not sync automatically to SAF.
- Added `ca-certificates` to the Termux bootstrap and included the native `aapt` package (which provides `zipalign`), plus the `aapt2` and `aidl` subpackages, with JDK 21, D8/R8 and apksigner.
- Expanded Android SDK Platform 36 extraction to preserve the entire verified `android-36/` package tree, with SHA-1 verification, traversal checks, size/entry limits and staging/rollback.
- Added a NEXCODE-managed Build-Tools overlay from native Termux tools and Java tool JARs, and early Build Engine diagnostics for missing JDK, platform and tool binaries. Gradle receives the native `aapt2` override.
- Preserved the 0.3.0–0.5.0 editor, workspace, AI-provider, terminal, Shizuku, Preview and APK Inspector features and the V2 After visual direction.
- Version metadata: 0.6.0 / versionCode 6.
- Gradle/Compose/lint/APK and physical-device verification remain unrun in this environment; details are in `docs/STATUS-0.6.0.md`.

## 0.5.0 — Pocket Linux foundation and workflow improvements

- Added a Termux package bootstrapper with bounded HTTPS downloads, dependency alternatives/virtual `Provides`, SHA-256 checks against the fetched index, cancellation and per-package staging.
- Added a constrained Debian `.deb` extractor for `data.tar.xz`, with prefix-only extraction, TAR checksums, path/symlink/hard-link checks, size limits and no maintainer-script execution.
- Added a PRoot launch path and generalized terminal process sessions for arbitrary absolute executables using existing PTY/pipe backends; `/workspace` is a private snapshot rather than a live SAF mount.
- Added Settings actions for Pocket Linux and Android SDK Platform 36 (`android.jar`) download/verification. Complete Android Build Tools and a full Debian/Ubuntu rootfs are still missing.
- Improved HTML Preview with cached relative project assets, mobile/desktop viewport, refresh controls, console clear, JS runtime diagnostics and DOM outline.
- Extended AI context with relative paths, bounded explorer snapshot and static diagnostics; made agent diff targets path-aware while retaining approval and checkpoints.
- Recorded local GGUF model research candidates; no GGUF files, llama.cpp runtime or GPU/Vulkan backend are integrated.
- Preserved the 0.3.0/0.4.0 feature baseline and V2 After design direction.
- Version metadata: 0.5.0 / versionCode 5.
- Validation limitations and remaining blocked work are documented in `docs/STATUS-0.5.0.md`.

## 0.4.0 — IDE runtime wave (working source snapshot; not release-verified)

- **CRITICAL UI hardening:** explicit edge-to-edge safe drawing bounds, predictable Back handling for drawer/palette/destinations, scrollable workspace onboarding, full-width accessible folder-selection actions, and full touch target for Build. The Redmi 13 is **not yet verified on device**.
- **Workspace staging — IMPLEMENTED in source:** recursively copies the selected SAF tree into a private temporary directory for POSIX build tools; rejects traversal-like names, caps depth/entry/file/total-byte limits, ignores generated VCS/Gradle/build folders, and removes partial staging on failure.
- **Android Build Engine — IMPLEMENTED in source / BLOCKED by environment prerequisites:** invokes the project's Gradle Wrapper with a detected app-private JDK and Android SDK platform 36, captures process output, supports cancellation, copies the generated debug APK into app-private output storage, and exports it back into a writable SAF workspace. It deliberately fails early when Gradle Wrapper, JDK, or SDK prerequisites are missing. It has **not** been run on an Android device.
- **APK Inspector — IMPLEMENTED in source:** read-only package metadata from Android `PackageManager`; SHA-256 for the APK and signer certificates; manifest byte size; requested permissions; activities/services/receivers/providers; DEX entries; and legacy v1 signature-file presence. v2/v3 scheme identification and cryptographic independent verification are not claimed.
- **Live Preview — PARTIAL:** self-contained HTML/HTM preview with inline JavaScript, automatic refresh on edits, manual refresh, console output and a DOM element count. WebView network/navigation requests are blocked; a restrictive inline-only CSP is applied. Relative CSS/JS/assets from other SAF files are not yet resolved; Eruda is not bundled.
- **NEXCODE AI context — IMPROVED:** sends up to six open tabs plus RepoMap and workspace label, with a strict 12,000-character context cap.
- App metadata updated to `versionName 0.4.0` and `versionCode 4`.
- **Still BLOCKED / NOT IMPLEMENTED:** full Termux package installer, PRoot distribution/runtime, complete Android SDK/Build Tools provisioning, GPU/Vulkan/llama.cpp inference, GPU device verification, full Eruda/DOM inspector, full project-wide autonomous agent and on-device device verification.
- Declared `INTERNET` for configured AI providers; cleartext HTTP is restricted by network security config to `localhost` for local Ollama only.
- **Validation in this environment:** pure Kotlin engine/archive/palette sources compile with Kotlin/JVM 1.9.0; nine manual smoke assertions passed for build prerequisite guards, SDK index parsing, command registration and APK ZIP metadata. The tree contains 146 JUnit methods, but Android Gradle tests, lint, APK build and Redmi 13 runtime were **not executed** because Gradle 9.6.0 could not be fetched (network unavailable) and no Android SDK/platform was installed in this environment.

## 0.3.0 — REDESIGN + AndroidHarness reuse (unreleased, in progress)

- REDESIGN (per `docs/REDESIGN.md`): 58/42 editor/chat split removed — Chat is now a Código/Chat/Preview tab; explorer persistent on wide screens (≥840dp), drawer on narrow; Terminal/Output/Problems in a collapsible bottom panel; own vector icons (no Unicode glyphs as buttons); real Typography (sans/mono, min 10sp); one accent `#8FAF8A`; only real destinations (Workspace, Buscar, Mapa do projeto, Configurações); RUNTIME STATUS section removed from Settings.
- AUD-H02 fixed in code: line-number gutter shares the editor's `BasicTextField` scroll state; files > 5,000 lines render only the visible window (`GutterWindow`).
- Fase B (foundation): provider architecture (OpenAI / Anthropic / OpenAI-compatible / Ollama), keys in Android Keystore (AES-256-GCM), persisted sessions, streaming + cancellation, project context in prompts.
- Agent (foundation): visible plan, approval-gated writes, file checkpoints with rewind. Diffs estilo Aider: `TextDiff` + ported `UnifiedPatch`, per-hunk review/apply/discard.
- CodeGraph (foundation): RepoMap ported from AndroidHarness (pure Kotlin) + "onde é usado" navigation.
- Fase C (foundation): real PTY ported from AndroidHarness (`Pty.kt` + `pty.cpp` + `TerminalEmulator.kt`) with `/system/bin/sh` pipe fallback; ShellPolicy + SecretRedactor.
- Fase D (partial): Termux-prefix status detection ported; full installer NOT ported (`EXTRACTION_BLOCKED`).
- Fase E (partial): `AndroidBuildToolchain` + `AndroidSdk` ported; build engine NOT IMPLEMENTED (honest Output message).
- Fase F (foundation): Shizuku 13.1.5 (Apache-2.0), user service + AIDL ported, trimmed manager with revocation handling.
- Command palette, provider configuration in Settings, Markdown preview in the Preview tab, find/replace "N de M" + replace-all confirmation, close-dirty-tab dialog (Salvar/Descartar/Cancelar).
- Attribution: `docs/THIRD_PARTY_NOTICES.md` (MIT AndroidHarness + Apache-2.0 Shizuku/sora-editor) and per-file headers.
- sora-editor spike: 0.23.6 resolves from Maven Central (POM + AAR HTTP 200), NOT adopted this mission — replacing the working Fase A editor without device validation was not a clean integration (see `docs/ROADMAP.md`).
- Official brand assets (Gabriel, 2026-12-07; originals preserved in `docs/assets/` with correct `.jpg` extensions, hashes in `docs/REDESIGN.md` §6): launcher icon replaced by the official emerald ribbon "N" (`mipmap-xxxhdpi/ic_launcher_foreground.png`, 432×432, artwork at 80% so the "N" stays inside the 66dp safe zone) + monochrome "N" variant (`drawable/ic_launcher_monochrome.xml`, resolves the 2 `MonochromeLauncherIcon` lint warnings); promo art as README hero (`docs/assets/nexcode-promo.jpg` — AI-generated promo, NOT a real screenshot); Tux illustration for the future Linux onboarding (`docs/assets/pocket-linux-tux.jpg`, referenced in `LocalLinuxEnvironment`). None of the promo/Tux images are in `res/` or the APK. Gradient/glow is brand identity of the supplied icon only — the UI stays flat (decision recorded in `docs/REDESIGN.md` §6.1).
- Build results for 0.3.0 (final tree, 2026-12-07): `testDebugUnitTest` BUILD SUCCESSFUL — 140/140 testes, 0 falhas (49 de 0.2.0 + 91 novos); `lintDebug` BUILD SUCCESSFUL — 0 erros, 37 warnings (MonochromeLauncherIcon e Autoboxing resolvidos); `assembleDebug` BUILD SUCCESSFUL — APK debug 11.944.800 bytes, SHA-256 `5fdda7aad2d0e969f2f5f4a5c76bcd8a6618bb6a9b3207775c828a0e55f15392`, com.x4r.nexcode vc2 / 0.2.0, compileSdk 36 (verificado no artefato com aapt2/unzip -l).


## 0.2.0 — Workspace foundation + Fase A editor (unreleased, in progress)

- **Build verificado em 2026-12-07 (após autorização expressa do Gabriel para compilar/testar): `testDebugUnitTest` BUILD SUCCESSFUL — 49/49 testes, 0 falhas; `lintDebug` BUILD SUCCESSFUL — 0 erros, 19 warnings documentados; `assembleDebug` BUILD SUCCESSFUL — APK debug `app-debug.apk` (11.415.620 bytes, vc 2, 0.2.0), SHA-256 `25b788c4f735f4be37d81bf5ce3c962b5226d5c56a8d3ca0602d12f0bbd15bf0`. Detalhes em `docs/BUILD_GUIDE.md` e `docs/TESTING.md`.**
- Correção de build registrada em 2026-12-07: conjunto de dependências alinhado ao baseline SDK 36 — Compose BOM 2026.12.00 → 2025.09.01, activity 1.13.0 → 1.10.1, lifecycle 2.11.1 → 2.9.3 (os AARs então resolvidos exigiam nível de compilação superior ao SDK 36). Consulte a política de SDK atual em `docs/BUILD_GUIDE.md`; a afirmação histórica de que API 37 não existia não deve ser usada como estado atual.
- Correção de compilação: referências não qualificadas `CREATE_FILE`/`CREATE_FOLDER` em `ProjectExplorer.kt` (bug pré-existente do MVP, nunca compilado) → `ExplorerDialogMode.CREATE_FILE`/`CREATE_FOLDER`.
- Fase A: multi-document tabs, undo/redo, syntax highlighting, autocomplete, find & replace, go-to-line, bracket/line diagnostics; AI chat history moved to the ViewModel (survives rotation).
- Auditoria completa em `docs/AUDITORIA-0.2.0.md`: correção CRITICAL histórica `compileSdk 37 → 36` com base na disponibilidade observada na consulta de 2026-12-07; CI passa a usar `./gradlew` e roda `lintDebug`; `ui-tooling-preview` movido para `debugImplementation`; teto de varredura em `ensureNameAvailable`. Consulte `docs/BUILD_GUIDE.md` para a política atual de SDK.
- Docs criados: `docs/BUILD_GUIDE.md`, `docs/TESTING.md`, `docs/RELEASE.md`, `docs/ROADMAP.md`.
- Gradle wrapper oficial 9.6.0 gerado; toolchain instalado (JDK 17.0.21.1, Gradle 9.6.0, platform android-36, build-tools 36.0.0).
- Fases B–H: NOT IMPLEMENTED. Fases B, C, D, E, G e H ficaram BLOCKED nesta missão (ver `docs/ROADMAP.md`); Fase F (Shizuku) segue NOT IMPLEMENTED.
- AI, terminal, Pocket Linux, toolchain/build, Shizuku, APK inspection e live preview permanecem não implementados.

## 0.2.0 — Workspace foundation

- Replaced the in-memory editor demo with a SAF-backed workspace repository.
- Added persistent selected-folder access and workspace restore/close actions.
- Added hierarchical project explorer with create, rename, delete and refresh.
- Added bounded project search by path, filename and UTF-8 content.
- Connected a UTF-8 text editor to real document-provider files.
- Added dirty-state tracking, save/discard/cancel switching flow and unsaved-exit guard.
- Added capability-aware operations, read-only support, SHA-256 external-change detection, file-size limits and binary/encoding rejection.
- Added Settings, architecture/security docs, contribution guidance, issue template, editor configuration and Android CI workflow.
- Added a detailed Muse handoff with exact build and device-verification gates.
- Aligned `compileSdk` to API 37 for the December 2026 Compose BOM while retaining targetSdk 36.
- AI, terminal, Pocket Linux, toolchain/build, Shizuku, APK inspection and live preview remain unimplemented.
