# Validação — NEXCODE Studio 1.0.0 (etapa final)

- **Data:** 2026-12-09
- **Versão validada:** `versionName=1.0.0`, `versionCode=15` (`app/build.gradle.kts:38-39`)
- **Árvore:** `~/workspace/nexcode-studio-1.0.0/` (base 0.9.9 vc 14 + QA)
- **Equipe:** Testes, Build e Empacotamento
- **Entregáveis:** `NEXCODE-1.0.0-DEBUG.apk` (+ `NEXCODE-1.0.0-DEBUG-SHA256.txt`),
  `NEXCODE-Studio-1.0.0-source.zip`, `NEXCODE-1.0.0-RELEASE-NOTES.md` (todos na
  raiz de `~/workspace/`)

## 1. Ambiente real

| Item | Valor real |
|---|---|
| JDK | Temurin 17.0.21.1 (`~/workspace/vyrax-build/jdk`) |
| Gradle | 9.6.0 via wrapper (em cache; o 8.14.3 local NÃO foi usado) |
| AGP / Kotlin | 9.5.0 / 2.5.0 |
| Android SDK | Platform 36, Build Tools 36.0.0, NDK 27.2.12479018 |
| Relay Maven | loopback porta 8899 — estava morto no início da missão; reiniciado com `run-relay.sh` (nohup) e confirmado em escuta antes dos builds |
| `JAVA_TOOL_OPTIONS` | `-Djava.net.preferIPv4Stack=true` (de `~/workspace/vyrax-build/env.sh`) |

Cada comando Gradle rodou sozinho, com saída em arquivo de log
(`logs/testDebugUnitTest-1.0.0-run*.log`, `logs/lintDebug-1.0.0.log`,
`logs/assembleDebug-1.0.0.log`) e `$?` conferido. Nenhum build foi pipado
por `tail`. Nenhum comando tocou as árvores 0.9.9, 0.9.9-qa ou 0.3.0 (hashes
de manifesto antes/depois conferidos — ver §6).

## 2. Testes — `testDebugUnitTest`: 581/581 aprovados

- **Resultado final (run 6): `BUILD SUCCESSFUL`, saída 0 — 581 testes, 0 falhas,
  0 erros, 0 pulados, 64 classes** (contagem real pelos XMLs em
  `app/build/test-results/testDebugUnitTest/`; `grep -c @Test` no fonte também
  dá 581). Esperado: 410 base + 48 AI Control Center + 81 MCP + 12 revisão +
  30 design = 581. Confere.
- **Lint (`lintDebug`): `BUILD SUCCESSFUL`, saída 0 — 0 erros, 67 warnings,
  2 hints.** Warnings pré-existentes (`UseKtx` 20, `SdCardPath` 19) + avisos de
  versão mais nova (Gradle 9.9.3, AGP 9.5.3, compileSdk 37, Compose BOM
  2026.12.00); 5 warnings de estilo nos arquivos novos 1.0.0
  (`ModifierParameter` em `AiControlCenterScreen`, `UseKtx` em
  `AiControlCenterSettings`/`McpAuditLog`/`McpServerStore`);
  `SetJavaScriptEnabled` é o preview HTML pré-existente (com CSP);
  `ExportedContentProvider`/`DataExtractionRules` são itens de manifesto
  pré-existentes. Nenhum erro; nenhum warning foi "corrigido" para o lint
  passar — nada foi enfraquecido.

### Problemas encontrados e correções (todas cirúrgicas; versão e proteções preservadas)

| # | Problema | Correção |
|---|---|---|
| 1 | `StreamableHttpTransport.postConnected()` tinha `try {` sem `catch`/`finally` (erro de sintaxe, run 1) | `try` removido; o chamador `post()` já trata exceções e desconecta |
| 2 | `NexcodeApp.kt:372` usava `maxWidth` dentro do lambda do `Scaffold`, sem receiver `BoxWithConstraintsScope` (run 1) | Largura capturada em `shellWidthDp` no escopo `BoxWithConstraints` e reutilizada |
| 3 | `McpScreen.kt:280` chamava `McpToolInvoker.invoke()` sem o parâmetro `client` (run 1) | Passado o `client` já obtido logo acima |
| 4 | 4 nomes de teste com `;`/`:` — ilegais em nomes de método JVM no Kotlin 2.5 (run 2) | Renomeados (`;`→`and`, `:`→`-`); o que testam não mudou |
| 5 | `McpClient.listTools()` chamava `.ifBlank` sobre `optString("nextCursor", null)` nulo → NPE em 2 testes (runs 3–4) | `?.ifBlank { null }`; único local com esse padrão no código |
| 6 | **Deadlock real em `StdioTransport.close()`** (runs 3–4): `reader.close()` travava para sempre porque `readLine()` segura o lock do reader enquanto bloqueada; fechar o lado de leitura de um `PipedInputStream` não desbloqueia (`read()` só checa `closedByReader` na entrada). A suíte ficou 17 min travada; confirmado por `jstack` (thread `Test worker` BLOCKED em `BufferedReader.close`, thread `mcp-stdio-reader` TIMED_WAITING em `PipedInputStream.read`) | `close()` agora interrompe a thread leitora (`interrupt()` desbloqueia o `wait(1000)` do pipe), fecha o stream bruto e destrói o filho via `onClose()` — e nunca mais chama `reader.close()` de outra thread (o `BufferedReader` não guarda recurso além do stream bruto). Runs 5–6 passaram sem travar |
| 7 | `StreamableHttpTransportTest` ("malformed JSON…") retornava o resultado de `assertThrows` e o JUnit 4 rejeitou a classe inteira ("should be void", run 5: 570 testes, 1 erro de inicialização) | Método convertido para corpo de bloco; comportamento idêntico |

Nenhuma correção tocou proteções de segurança, vault, Shizuku, Binder ou o
gate R-7. Nenhum teste foi removido, pulado ou enfraquecido.

## 3. Build — `assembleDebug`: OK

- **`BUILD SUCCESSFUL` em 1m36s, saída 0** (`logs/assembleDebug-1.0.0.log`).
- APK: `app/build/outputs/apk/debug/app-debug.apk`, **12.991.550 bytes**.
- **Badging (`aapt2 dump badging`):** `package: name='com.x4r.nexcode'
  versionCode='15' versionName='1.0.0'`, `minSdkVersion:'26'`,
  `targetSdkVersion:'36'`, `compileSdkVersion:'36'`, label `NEXCODE Studio`.
- **Assinatura (`apksigner verify --verbose`):** esquema v2, 1 signer, certificado
  debug padrão (`C=US, O=Android, CN=Android Debug`; SHA-256 do certificado
  `c9f8de83…0b2ac2`). Sem keystore de produção — release APK não gerado, por decisão.
- **ABIs:** `arm64-v8a` + `x86_64` (`libnexcode_pty.so` + `libandroidx.graphics.path.so`).
- **Integridade:** `unzip -t` saída 0; 18 arquivos `classes*.dex`.
- **SHA-256 do APK:** `11a2f0b098c56c9ffa44147cb6ba272642f52e64ec0a5fd93085c97639766e55`.
- **Verificação do artefato em si (não de réplica):** classes novas confirmadas
  no DEX do APK — `AiControlCenterScreen` (411 ocorrências),
  `McpScreen` (498), `McpServer` (114), `StreamableHttpTransport` (32),
  `StdioTransport` (37), `NexcodeTokens`, `TuxWatermark` (13),
  `AssistantPanel` (234), `KeystoreProviderKeyVault` (49),
  `McpToolInvoker` (19). Zero literais roxos (`#C792EA`/`#82AAFF`) no
  DEX/recursos. `res/drawable-nodpi-v4/tux_watermark.png` presente.

Compilação não é validação funcional no aparelho: nada aqui prova comportamento
em runtime no Redmi 13 — ver §5.

## 4. Segunda auditoria (somente leitura do código final)

| Item | Veredito | Evidência |
|---|---|---|
| QA-01 Binder fail-closed | PRESENTE | `INexcodeService.kt:134` — `isCallerAllowed() = false` por omissão; `onTransact` (:146–157) nega com `SecurityException` |
| QA-02 diretório Shizuku canônico | PRESENTE | `NexcodeShizukuManager.kt:221`, `NexcodeUserService.kt:198,221,262–272,313–321,358–359,435–437`, `RootFileOperations.kt:31` — `canonicalFile` + prefix check em todos os caminhos |
| QA-03 migração AAD sem falso marcador | PRESENTE | `KeystoreProviderKeyVault.kt:147–198` (F-02): marcador limpo antes do sweep, re-derivado da verificação por entrada; falha de escrita remove o marcador; nunca preserva `true` após sweep abortado |
| Proteções 0.9.9 intactas | PRESENTE | Nenhuma correção desta missão tocou vault/Shizuku/Binder/gate; grep por `TODO/FIXME` e por segredos em `app/src/main` sem ocorrências relevantes; logs usam `SecretRedactor` ou só a classe da exceção |
| Gate R-7 com fallback mantido | PRESENTE | `KeystoreProviderKeyVault.kt:76–87,107–111,179–183` — `legacyFallbackAllowed() = !hasCompletedAadMigration()`; remoção documentada para 1.1.0+ |
| Telas novas ligadas na navegação | PRESENTE | `NexcodeApp.kt:110` enum `Destination` com `AI_CONTROL_CENTER`/`MCP`; drawer (:295–296), paleta (`mcp`), `AssistantPanel`/`SettingsScreen`; `AiControlCenterScreen` (:433) e `McpScreen` (:438) renderizadas |
| Ausência de roxo | PRESENTE | Grep por `#C792EA`, `#82AAFF` e roxos/azuis saturados só retorna comentários que os citam como proibidos; `NexcodeTokens.kt` só tem verdes/cinzas/terracota; zero literais no APK |
| Nenhum segredo em log/código | PRESENTE | Grep por `sk-…`, `password = "…"`, `BEGIN PRIVATE KEY`, `ghp_`/`AKIA` em `app/src/main`: zero; token MCP 256 bits gerado por `SecureRandom` por start, só no cofre + memória (`McpServerAuth.kt`) |
| **Regressões encontradas** | **NENHUMA** | Além dos itens 1–7 do §2, todos corrigidos e re-testados |

## 5. Pendências que exigem testes físicos no Redmi 13

Nada abaixo foi validado aqui — só o aparelho do Gabriel prova:

1. **Instalação por cima:** instalar o 1.0.0 vc 15 sobre o 0.9.9 vc 14 (mesma
   assinatura debug) sem perder workspace/chaves de provedor; abrir e confirmar
   que as chaves migraram (sweep AAD) e continuam funcionando.
2. **AI Control Center:** abrir as 5 abas; conectar um provedor real (Groq);
   testar o ativo e ver latência; editar system prompt e tetos; confirmar que
   esforço segue "Não suportado" e que nada finge funcionar.
3. **MCP:** ligar o servidor embutido (127.0.0.1:8765), conectar o Codex via
   `adb reverse tcp:8765 tcp:8765` com o TOML exportado; chamar `list_files` /
   `read_file` / `propose_diff` e confirmar que `propose_diff` nunca aplica;
   confirmar 401 sem token e revogação ao desligar.
4. **Design no aparelho:** layout 3 painéis num ecrã ≥840dp (ou tablet/modo
   paisagem); Tux watermark visível a 6% sem atrapalhar a leitura; painel
   NEXCODEX com BUILD APP + MODELOS; confirmar que nada roxo aparece em
   nenhuma tela (o Redmi 13 já teve overflow de layout na 0.3.0 — conferir
   que os painéis cabem).
5. **Build Engine no aparelho:** build debug real de um projeto via BUILD APP;
   terminal PTY, Shizuku (bind por terceiro, UID real) e GPG ao vivo seguem
   pendentes desde o QA 0.9.9 (§6.5 do `RELATORIO_QA.md`).
6. **SPKI pins:** nunca validados numa conexão real (só verificação offline).
7. **Decisões do Gabriel ainda abertas (de `docs/review-1.0.0-audit.md` e
   `docs/ROADMAP.md`):** build release/instalar/rodar APK (P-01), preview
   Markdown (P-02), export/import de workspace em zip (P-09), migração do
   histórico de chat para armazenamento cifrado (P-12), remoção do fallback
   sem AAD (R-7, 1.1.0+).

## 6. Outras árvores — não tocadas

Manifesto (lista de arquivos + tamanho + mtime, SHA-256) gerado antes da
missão em `logs/other-trees-before.txt` e conferido ao final — hashes
idênticos para `nexcode-studio-0.9.9`, `nexcode-studio-0.9.9-qa` e
`nexcode-studio` (excluídos `build/`, `.gradle/`, `.cxx/`). ZIPs anteriores
em `~/workspace/` não foram tocados. Nada publicado no GitHub.
