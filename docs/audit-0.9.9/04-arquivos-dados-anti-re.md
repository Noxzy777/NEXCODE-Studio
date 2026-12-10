# Auditoria 0.9.9 — 04 · Arquivos, Dados e Resistência a Engenharia Reversa

- **Missão:** NEXCODE Studio 0.9.9 — Etapa 1 (auditoria, somente leitura)
- **Árvore auditada:** `~/workspace/nexcode-studio-0.9.9/` (extraída do ZIP 0.9.3.1, 157 arquivos;
  `versionCode 13` / `versionName "0.9.3.1"`, AGP 9.5.0, Kotlin 2.2.10, Gradle wrapper 9.6.0,
  pacote `com.x4r.nexcode`)
- **Escopo deste relatório:** importação/exportação/manipulação de arquivos (SAF, FileProvider,
  zip/tar, path traversal, symlink), banco de dados, logs, cache e temporários, tratamento de
  erros, resistência a engenharia reversa/adulteração, privacidade/telemetria, e riscos de
  vibe coding (proteções aparentes que não protegem de ponta a ponta).
- **Método:** leitura direta do código (73 arquivos `.kt` em `app/src/main/java`, `AndroidManifest.xml`,
  `app/build.gradle.kts`, `network_security_config.xml`, `res/`, `docs/SECURITY_MODEL.md`,
  `docs/STATUS-0.9.3.1.md`), rastreando chamadas e fluxos — não apenas grep. Nenhum arquivo foi
  modificado; nada foi compilado nem executado em aparelho. Conclusões marcadas **CONFIRMADA**
  (código lido) ou **SUSPEITA** (precisa de teste/aparelho/build).
- **Fora de escopo aqui (outros auditores):** política de comandos do terminal/shell (`ShellPolicy`,
  exceto onde toca arquivos), rede/IA em detalhe, permissões de runtime em geral.

## 1. Inventário do que foi inspecionado

| Área | Arquivos / pontos verificados | Linhas aprox. |
|---|---|---|
| Build / anti-RE | `app/build.gradle.kts` (inteiro), `build.gradle.kts`, `gradle.properties`, `settings.gradle.kts`, `AndroidManifest.xml`, `res/values/styles.xml`, `res/xml/network_security_config.xml` | — |
| Armazenamento SAF | `core/storage/WorkspaceRepository.kt` (746 l.), `WorkspaceFileRules.kt`, `WorkspaceModels.kt`, `ui/WorkspacePickerContract.kt` | ~900 |
| Cofre de chaves / configs | `core/storage/KeystoreProviderKeyVault.kt`, `ProviderConfigStore.kt`, `core/providers/ProviderConfig.kt` | ~290 |
| Sessões de chat | `core/storage/SharedPreferencesChatSessionStore.kt`, `ui/state/NexcodeViewModel.kt` (`sendChatPrompt`, `persistActiveSession`, `providerContext`) | ~240 |
| Checkpoints | `core/storage/FileCheckpointStore.kt` + `app/src/test/.../FileCheckpointStoreTest.kt` | 171 + testes |
| Arquivos zip/tar/deb | `core/env/AndroidSdk.kt` (ZipInputStream), `core/env/DebArchiveInstaller.kt` (ar/tar/xz), `core/env/TermuxPackageInstaller.kt`, `core/env/AndroidBuildToolchain.kt` (ZipFile só-leitura) | ~1.050 |
| APK Inspector | `feature/apkinspector/ApkArchiveReader.kt`, `ApkInspector.kt`, `ApkInspectorScreen.kt` | ~355 |
| Shizuku / root | `feature/shizuku/NexcodeUserService.kt` (531 l.), `RootFileOperations.kt`, `NexcodeShizukuManager.kt`, `INexcodeService.kt` (Binder manual) | ~1.020 |
| IA / rede / segredos | `core/ai/HttpAiProvider.kt`, `core/tools/SecretRedactor.kt`, `core/agent/AgentWorkspaceContext.kt`, `core/tools/UnifiedPatch.kt` | ~700 |
| Preview HTML | `feature/editor/HtmlLivePreview.kt`, `NexcodeViewModel.preparePreviewAssets()` | ~300 |
| Logs / erros / UI | grep `Log.`/`println`/`printStackTrace` em todo `main`; `NexcodeViewModel.handleError` e ~30 pontos `error.message` | — |
| Telemetria / segredos em claro | grep `firebase\|analytics\|crashlytics\|sentry\|telemetry`, `api[_-]?key\|sk-\|ghp_\|AKIA`, `http` em `main` + `res/` | — |
| Nativo | `app/src/main/cpp/pty.cpp` (177 l., só listado — PTY, sem parsing de arquivo) | — |

**Não existem no código:** Room/SQLite (`grep` só retorna `android.database.Cursor` do SAF e
`databaseEnabled = false` no WebView), `FileProvider`/`getUriForFile`, `MODE_WORLD_READABLE`,
`EncryptedSharedPreferences`, `WorkManager`/serviços de sincronização, `allowBackup=true`
(`allowBackup="false"`), `proguard-rules.pro` / qualquer arquivo `.pro`, bloco `buildTypes`,
`minifyEnabled`/`shrinkResources`, `FLAG_SECURE`, verificação de assinatura/root/debug/tamper,
`Log.*` (zero ocorrências em `main` — ver §4).

## 2. Tabela de achados

Severidades: **crítica** (exploração direta e provável) · **alta** (exposição real de dados ou
privilégio) · **média** (exposição condicional / defesa-em-profundidade) · **baixa** (higiene).

### F-01 — ALTA — Build sem nenhuma ofuscação/proteção: debug debuggable por padrão, release sem R8/ProGuard
- **Arquivo:** `app/build.gradle.kts` (arquivo inteiro,  ~90 linhas) — **não há bloco `buildTypes`**.
- **Evidência:** o arquivo só define `defaultConfig`, `ndkVersion`, `externalNativeBuild`,
  `buildFeatures { compose = true; buildConfig = true }`, `compileOptions` e `dependencies`.
  `grep minify|shrink|debuggable|proguard|R8` em `*.kts`/`*.xml`/`*.properties` retorna zero;
  `find . -name "*.pro"` retorna zero.
- **Impacto real (CONFIRMADA):** com os defaults do AGP, `assembleDebug` gera APK **debuggable**
  (debugger + `run-as` legíveis, inspeção de memória), e `assembleRelease` sai **sem
  ofuscação, sem shrinking e sem remoção de código morto**: nomes de classes/métodos/campos,
  strings (URLs de provedores, `https://dl.google.com/android/repository/`,
  `https://packages.termux.dev/apt/termux-main`, `https://api.groq.com/openai/v1`),
  e a lógica de `ShellPolicy`/`SecretRedactor` ficam legíveis após `jadx`/`apktool`.
  Nada aqui impede RE — e o `BuildConfig` gerado (`buildFeatures.buildConfig = true`) expõe
  `VERSION_NAME`/`APPLICATION_ID` em claro.
- **Direção de correção:** adicionar `buildTypes { release { isMinifyEnabled = true; isShrinkResources = true; proguardFiles(...) } }`
  com regras mantendo `@Keep NexcodeUserService`, o `Stub` Binder e as classes reflexivas
  (`pid` em `ProcessImpl`); `debug { isDebuggable = false }` para builds distribuídos, ou
  documentar que debug é só para desenvolvimento. Validar com build real + `jadx` no APK.
- **Nota:** `debugImplementation("androidx.compose.ui:ui-tooling")` e `ui-tooling-preview`
  aumentam a superfície do APK debug — aceitável em debug, não em release distribuído.

### F-02 — ALTA — Nenhuma verificação de assinatura, integridade, root, debug ou tamper em runtime
- **Arquivo:** busca em todo `app/src/main/java` por
  `isRooted|Debug.isDebugger|BuildConfig.DEBUG|tamper|integrity|SafetyNet|PlayIntegrity|emulator|getCallingUid`
  — zero ocorrências relevantes (só `signature` de arquivos dex/APK no Inspector e
  `ShellPolicy.signature()` de comandos).
- **Evidência:** `MainActivity.kt` (26 linhas) só faz `setContent { ... }`; não há
  `Application.onCreate` com checagem; `NexcodeViewModel` não verifica nada na inicialização.
- **Impacto real (CONFIRMADA quanto à ausência; SUSPEITA quanto ao impacto prático):** qualquer APK
  reempacotado (mesmo código, outra assinatura) executa 100% das funções, incluindo vincular o
  Shizuku e ler o workspace SAF que o usuário conceder. **Atenuação real:** a chave do Keystore
  (`F-07`) é vinculada ao UID/pacote pelo AndroidKeyStore, então um reempacote **não** herda as
  API keys salvas; e o sandbox Android continua valendo. Ou seja: RE e clonagem são triviais,
  roubo de chaves via reempacote não é. Não prometer "anti-tamper" — no Android isso é no
  máximo detecção best-effort (Play Integrity / checagem de assinatura + `Debug.isDebuggerConnected()`).
- **Direção de correção:** decidir o objetivo (não é "impossibilitar RE"): no mínimo checagem de
  assinatura em runtime + `Debug.isDebuggerConnected()` com degradação graciosa (aviso, não
  bloqueio que quebre o uso legítimo), e documentar que é detecção, não prevenção. Se houver
  backend próprio no futuro, Play Integrity.

### F-03 — ALTA — Histórico de chat com conteúdo do usuário (incl. segredos colados) persistido em texto claro em SharedPreferences
- **Arquivo/função:** `core/storage/SharedPreferencesChatSessionStore.kt:19-20,29-48`
  (`saveSession`, `PREFS_NAME = "nexcode_chat_sessions"`, `Context.MODE_PRIVATE`) +
  `ui/state/NexcodeViewModel.kt:434-440` (`sendChatPrompt`).
- **Evidência:**
  ```kotlin
  // SharedPreferencesChatSessionStore.kt:29-40
  override fun saveSession(session: ChatSession) {
      val trimmed = session.copy(messages = session.messages.takeLast(MAX_MESSAGES)) // 200
      val json = JSONObject().apply { ... put("content", msg.content) ... }
      prefs.edit().putStringSet(SESSION_IDS, ids).putString(SESSION_PREFIX + trimmed.id, json.toString()).apply()
  }
  // NexcodeViewModel.kt — sendChatPrompt
  update { copy(chatMessages = chatMessages + ChatMessage(MessageRole.USER, trimmed)) }
  persistActiveSession()   // <-- salva o prompt ANTES de qualquer redação
  ```
  O prompt só é redigido depois, na hora de enviar ao provedor
  (`HttpAiProvider`, `prompt = SecretRedactor.redact(trimmed)`); a **cópia persistida nunca
  passa pelo `SecretRedactor`**. A resposta do assistente é redigida, mas o prompt do usuário não.
- **Impacto real (CONFIRMADA):** qualquer segredo que o usuário cole no chat (chave de API,
  token, senha, trecho de `.env`) fica em claro em
  `/data/data/com.x4r.nexcode/shared_prefs/nexcode_chat_sessions.xml`, até 200 mensagens por
  sessão, sem expiração. Legível por root, por backup físico/adb em aparelho desbloqueado e por
  qualquer processo com UID do app. `allowBackup="false"` mitiga backup via `adb backup`,
  mas não root nem extração física.
- **Direção de correção:** (a) redigir o prompt antes de persistir (mesma regra do envio) **ou**
  (b) cifrar o store de sessões com a mesma chave do Keystore (AES-GCM, envelope igual ao do
  cofre), (c) limitar retenção (ex.: 50 mensagens / expiração) e (d) apagar o XML antigo na
  migração. Testar: colar `sk-...` no chat, fechar o app, inspecionar o XML.

### F-04 — ALTA — Índice de pacotes Termux sem verificação de assinatura; verificação do SDK é só SHA-1
- **Arquivo/função:** `core/env/TermuxPackageInstaller.kt:43-49,199-214` (`downloadBytes`, `openHttps`)
  e `core/env/AndroidSdk.kt:20,96,124` (`BASE_URL`, `fetchText`, `download`).
- **Evidência:**
  ```kotlin
  // TermuxPackageInstaller.kt — o índice vem por HTTPS e nada mais o autentica
  val indexBytes = downloadBytes(indexUrl, MAX_INDEX_BYTES, installContext)
  val index = PackageIndex.parse(indexBytes.toString(Charsets.UTF_8))
  // ... depois, por pacote:
  require(archiveInstaller.verifySha256(archive, pkg.sha256)) // sha256 VEM DO MESMO ÍNDICE
  // openHttps: só checa responseCode 200..299 e protocol == "https"; sem pinning, sem GPG
  ```
  ```kotlin
  // AndroidSdk.kt — checksum do Google é SHA-1 (40 hex), sem SHA-256
  val sha1 = Regex("<checksum type=\"sha1\">([0-9a-fA-F]{40})</checksum>")...
  ```
- **Impacto real (CONFIRMADA):** o SHA-256 do `.deb` só prova que o arquivo é o que o índice
  diz — se o índice for trocado (repositório comprometido, espelho malicioso, MITM com CA
  confiável no aparelho — cenário plausível num aparelho com root/Shizuku), o app instala
  pacotes arbitrários **e os executa** (binários Termux no prefix, com `applyMode` preservando
  bit executável). HTTPS é a única barreira. O SHA-1 do SDK é criptograficamente fraco
  (colisão prática desde 2017), embora o ataque exija controlar `dl.google.com` ou o TLS.
- **Direção de correção:** verificar assinatura GPG do índice Termux (`Release.gpg`, chave
  conhecida fixada no app) antes de confiar em qualquer SHA-256; para o SDK, preferir o
  checksum SHA-256 do `repository2-3.xml` quando disponível, ou ao menos documentar a
  dependência do TLS; considerar certificate pinning para os dois hosts (com rotação
  planejada). Teste: servir índice adulterado via MITM local e confirmar recusa.

### F-05 — ALTA — Serviço Shizuku (Binder) sem checagem de UID do chamador; `exec`/`spawnDetached`/`root*` confiam só no Shizuku
- **Arquivo/função:** `INexcodeService.kt:114-258` (`Stub.onTransact`) e
  `feature/shizuku/NexcodeUserService.kt:100-160,430-520` (`exec`, `executeTracked`, `spawnDetached`).
- **Evidência:** cada `case` faz apenas `data.enforceInterface(DESCRIPTOR)` e despacha —
  nenhum `Binder.getCallingUid()` / `checkCallingPermission`, nenhuma allowlist de UID.
  O lado app (`NexcodeShizukuManager.runPrivileged`) valida `ShellPolicy` + env allowlist,
  **mas o lado serviço não revalida nada**: `exec(cmd, env, dir, ...)` aceita `cmd`/`env`/`dir`
  arbitrários e `spawnDetached` aceita `logPath` arbitrário:
  ```kotlin
  // NexcodeUserService.kt: spawnDetached
  pb.directory(dir?.let { File(it) })          // sem validação de contenção
  val log = File(logPath); log.parentFile?.mkdirs(); log.createNewFile()  // escrita arbitrária
  pb.redirectOutput(ProcessBuilder.Redirect.appendTo(log))
  ```
- **Impacto real (CONFIRMADA a ausência de checagem; SUSPEITA a explorabilidade):** hoje a
  exposição depende do servidor Shizuku só entregar o binder ao app autorizado — o serviço
  **não é `exported` no Manifest** (só o `ShizukuProvider` é, por exigência do framework) e o
  bind passa por `Shizuku.bindUserService`. Se essa premissa falhar (outro app com permissão
  Shizuku, Shizuku mal configurado, ou binder vazado), qualquer chamador ganha **execução
  como shell (UID 2000) ou root (via Sui)**, leitura/escrita arbitrária de arquivos
  (`rootRead`/`rootWrite`, limitados a 64 KB mas sem restrição de caminho além de
  `requireRoot()`), e escrita de log em caminho arbitrário. É defesa-em-profundidade ausente
  num componente privilegiado — o lugar onde ela mais importa.
- **Direção de correção:** no `Stub.onTransact` (ou no início de cada método sensível),
  verificar `Binder.getCallingUid()` contra o UID do servidor Shizuku / UID esperado e
  recusar o resto; no serviço, revalidar `dir`/`logPath` contra o workspace/prefix permitido
  (nunca aceitar caminho absoluto arbitrário para log) e re-aplicar a allowlist de env.
  Teste: tentar bind/exec a partir de outro UID.

### F-06 — MÉDIA — `spawnDetached`: `logPath` e `dir` sem contenção permitem escrita fora do workspace (lado serviço)
- **Arquivo/função:** `feature/shizuku/NexcodeUserService.kt:100-135` (`spawnDetached`).
- **Evidência:** ver trecho em F-05. `log.parentFile?.mkdirs()` cria diretórios arbitrários
  como shell/root; `Redirect.appendTo(log)` escreve saída de comando lá. `dir` vira
  `pb.directory()` sem checagem.
- **Impacto real (CONFIRMADA):** mesmo com o app íntegro, um comando privilegiado pode ser
  instruído (via terminal Shizuku) a escrever logs em, ex., `/sdcard/...` ou sobrescrever
  arquivos via `appendTo` se o caminho existir. O `killTrackedProcess` ao menos verifica
  que o PID detém o fd do log antes de adotar o job — bom, mas não cobre a criação.
- **Direção de correção:** exigir que `logPath` e `dir` estejam sob o diretório de trabalho
  do app/serviço (`/data/local/tmp/nexcode/...` ou o workspace staged) e rejeitar o resto;
  criar o arquivo com `CREATE_NEW` já existe, mas sem contenção não basta.

### F-07 — MÉDIA — Cofre Keystore correto no básico, mas sem vínculo a autenticação/StrongBox e com fallback de migração sem AAD
- **Arquivo/função:** `core/storage/KeystoreProviderKeyVault.kt:23-107`
  (`put`/`get`/`delete`, `getOrCreateKey`).
- **Evidência:**
  ```kotlin
  val spec = KeyGenParameterSpec.Builder(KEY_ALIAS, PURPOSE_ENCRYPT or PURPOSE_DECRYPT)
      .setBlockModes(BLOCK_MODE_GCM).setEncryptionPaddings(ENCRYPTION_PADDING_NONE)
      .setKeySize(256).build()   // sem setUserAuthenticationRequired, sem StrongBox, sem setUnlockedDeviceRequired
  // get(): se a decriptação com AAD (keyRef) falhar, tenta SEM AAD (legado 0.9.3) e re-cifra:
  val legacy = runCatching { ... cipher.init(DECRYPT_MODE, key, GCMParameterSpec(...)) // sem updateAAD
      String(cipher.doFinal(ciphertext)) }.getOrNull() ?: return null
  if (legacy.isNotBlank()) runCatching { put(keyRef, legacy) }
  ```
  Pontos positivos confirmados: AES-256-GCM, IV aleatório de 12 bytes, AAD = `keyRef`,
  `keyRef` validado por regex `^[A-Za-z0-9._-]{1,128}$`, `MODE_PRIVATE`, chave nunca sai
  do Keystore, `delete()` remove o ciphertext.
- **Impacto real (CONFIRMADA):** a chave fica utilizável por **qualquer código no UID do app
  enquanto o aparelho está desbloqueado** — sem biometria/PIN por uso, sem StrongBox quando
  disponível. Um vazamento de execução no app (ex.: WebView, terminal) pode chamar
  `keyVault.get()` e exfiltrar a chave em claro (ela volta como `String`, ver F-08/F-16).
  O fallback sem AAD é um downgrade permanente de binding: ciphertexts antigos continuam
  aceitos e só são re-cifrados *após* uma leitura bem-sucedida.
- **Direção de correção:** `setUserAuthenticationRequired(true)` + timeout curto (ou por uso)
  para novas chaves, `setIsStrongBoxBacked(true)` quando disponível (com fallback),
  e remover o fallback sem AAD após uma janela de migração (ou exigir re-entrada da chave).
  Teste em aparelho: confirmar comportamento com tela bloqueada e após troca de biometria
  (invalidação por `setInvalidatedByBiometricEnrollment`).

### F-08 — MÉDIA — Cópias staged do workspace incluem segredos e nunca são limpas em vários fluxos (preview, Pocket Linux, checkpoints)
- **Arquivo/função:** `core/storage/WorkspaceRepository.kt:174-236` (`stageWorkspace`,
  `STAGE_IGNORED_DIRECTORIES = {".git",".gradle",".idea","build",".cxx"}`) +
  `ui/state/NexcodeViewModel.kt:2227-2244` (`preparePreviewAssets`), `2173-2210` (Pocket Linux),
  `1096-1141` (build).
- **Evidência:** o staging copia **tudo** exceto os 5 diretórios ignorados — `.env`,
  `secrets/`, `credentials/`, `.ssh/`, `*.keystore`, `google-services.json` vão para
  `cacheDir/nexcode-build-staging`, `cacheDir/nexcode-preview-assets-<millis>` e
  `filesDir/linux-workspaces/session-<millis>-<uuid>`. O preview cria um diretório novo a
  cada `refreshPreviewAssets()` e **o antigo nunca é apagado**; `NexcodeViewModel` não tem
  `onCleared()`; `forgetWorkspace()` (`WorkspaceRepository.kt:94-100`) só remove a URI e
  libera a permissão — não apaga staging, preview, checkpoints nem `terminal-cwd`.
  O build apaga o staging no `finally` (bom), o Pocket Linux só apaga se a sessão terminar
  e o processo tiver saído (se travar, fica — por desenho, comentado no código).
- **Impacto real (CONFIRMADA):** cópias completas do projeto — incluindo credenciais — ficam
  em `cacheDir`/`filesDir` sem expiração, legíveis por root e por qualquer processo do UID.
  O preview ainda **serve** esses arquivos ao WebView (F-09). Crescimento sem limite:
  cada refresh pode duplicar até 768 MB (limite `MAX_STAGE_TOTAL_BYTES`).
- **Direção de correção:** excluir do staging os mesmos arquivos sensíveis do
  `AgentWorkspaceContextBuilder.isSensitiveFile()` (ou lista explícita: `.env*`, `secrets/`,
  `.ssh/`, `*.pem/key/p12/jks/keystore`); apagar o diretório de preview anterior antes de
  criar o novo; implementar `onCleared()` + limpeza na troca/esquecimento de workspace;
  considerar `cacheDir` com varredura de expiração na inicialização.

### F-09 — MÉDIA — Preview HTML serve qualquer arquivo staged (incl. segredos) ao JavaScript do projeto
- **Arquivo/função:** `feature/editor/HtmlLivePreview.kt:140-180,228-260`
  (`shouldInterceptRequest`, `serveStagedAsset`) + `applyInlinePreviewPolicy` (CSP).
- **Evidência:**
  ```kotlin
  // shouldInterceptRequest: só aceita https://preview.invalid/*, resto bloqueado (bom)
  // serveStagedAsset:
  val candidate = File(root, decoded).canonicalFile
  if (!candidate.toPath().startsWith(root.toPath()) || !candidate.isFile) 404 else WebResourceResponse(mime, charset, candidate.inputStream())
  // CSP: script-src 'unsafe-inline' https://preview.invalid; connect-src https://preview.invalid
  // settings: javaScriptEnabled = true; domStorageEnabled = true; allowFileAccess = false
  ```
- **Impacto real (CONFIRMADA):** o isolamento de rede/navegação está bem feito (base
  `https://preview.invalid/`, `shouldOverrideUrlLoading → true`, `allowFileAccess=false`,
  `MIXED_CONTENT_NEVER_ALLOW`, `safeBrowsingEnabled`). O resíduo é que o **próprio HTML do
  projeto** (código não confiável por definição — é o que o usuário está editando) roda JS
  com acesso a **todos** os arquivos staged via `fetch("https://preview.invalid/.env")`
  (`connect-src` permite a origem) e pode exibir/encodar o conteúdo (ex.: em `data:`/`blob:`).
  Não há exfiltração externa direta (rede bloqueada), mas um HTML malicioso no projeto pode
  ler segredos staged e mostrá-los / embuti-los na própria página. Combinado com F-08, o
  vetor é real; sozinho, é contido.
- **Direção de correção:** servir ao preview só extensões de asset (`html/css/js/img/font/...`),
  nunca dotfiles nem `.env/.pem/.json` de credenciais (ou usar o staging filtrado de F-08);
  considerar `WebView` sem `domStorageEnabled` para o preview.

### F-10 — MÉDIA — Escrita SAF não-atômica com TOCTOU entre verificação SHA-256 e gravação (corrupção + condição de corrida)
- **Arquivo/função:** `core/storage/WorkspaceRepository.kt:470-515` (`writeTextFile`) e
  `274` (`storeBuildArtifact`).
- **Evidência:**
  ```kotlin
  val currentSha256 = readDocumentSha256(documentUri, MAX_ALLOWED_TEXT_BYTES)
  if (changedContent || ...) throw WorkspaceConflictException(...)
  resolver.openOutputStream(documentUri)?.use { output -> output.write(bytes); output.flush() }
  // modo "w" (trunca no local); sem arquivo temporário + rename
  ```
  O próprio `docs/SECURITY_MODEL.md` admite: "SAF writes use provider APIs and compare
  SHA-256 snapshots for optimistic conflict detection. This is not an atomic compare-and-swap
  operation; a race remains between verification and provider write."
- **Impacto real (CONFIRMADA):** janela entre leitura do hash e escrita permite que outro
  app/processo modifique o arquivo e tenha o conteúdo sobrescrito; interrupção (morte do
  processo, perda de permissão) deixa o arquivo **truncado/corrompido** — sem cópia de
  segurança automática (o checkpoint do agente só existe no fluxo do agente, não no save
  manual). Integridade, não confidencialidade.
- **Direção de correção:** escrever em documento temporário no mesmo diretório + renomear
  por cima quando o provider suportar, ou ao menos manter backup `.bak` + verificação pós-
  escrita (reler e comparar SHA-256, restaurar do checkpoint em caso de falha). Documentar
  a limitação ao usuário quando o provider não suportar rename.

### F-11 — MÉDIA — Índice Termux: `Packages` sem assinatura (detalhe de F-04) + `applyMode` preserva bits de escrita/execução para outros
- **Arquivo/função:** `core/env/DebArchiveInstaller.kt:242-255` (`applyMode`) e
  `core/env/TermuxPackageInstaller.kt:107-160` (`mergeStagedPrefix`).
- **Evidência:** `applyMode` replica **todos** os bits POSIX do tar, inclusive
  `OTHERS_WRITE`/`OTHERS_EXECUTE`/`GROUP_WRITE`; o fallback faz
  `setExecutable(mode and 0x49 != 0, false)` — `false` = para todos, não só owner.
  `mergeStagedPrefix` usa `ATOMIC_MOVE` com fallback não-atômico e `COPY_ATTRIBUTES`.
- **Impacto real (CONFIRMADA):** dentro do prefix privado (`filesDir/linux`, UID do app)
  o risco é baixo — outros apps não leem o diretório privado. O risco aparece se o prefix
  for copiado/compartilhado, ou se um pacote malicioso (F-04) marcar arquivos como
  world-writable para persistência. É endurecimento, não vulnerabilidade isolada.
- **Direção de correção:** mascarar bits de escrita/execução para grupo/outros na extração
  (manter só owner + execução onde necessário); zerar `OTHERS_WRITE` sempre.

### F-12 — BAIXA — Mensagens de erro expõem caminhos internos absolutos ao usuário (e ao output do build)
- **Arquivo/função:** `ui/state/NexcodeViewModel.kt:1131-1138` (`appendOutput("APK interno: ${apk.absolutePath}")`,
  `"BUILD FAILED: ${error.message}"`), `core/env/AndroidOnDeviceBuildEngine.kt:72-76`
  (`onLog("JDK: ${javaHome.path}")`, `"Android SDK: ..."`, `"Build Tools overlay: ..."`)
  e `handleError` (`NexcodeViewModel.kt:2387-2390`, `errorMessage = error.message` — ~30 pontos).
- **Evidência:** não há `Log.*` (ver §4), mas o erro **vai para a UI** verbatim, incluindo
  caminhos `/data/data/com.x4r.nexcode/...`, nomes de arquivos e `e.message` de exceções de
  rede/IO (`NexcodeUserService.kt: executeTracked` retorna `"failed to launch: ${e.message}"`).
- **Impacto real (CONFIRMADA):** exposição local ao próprio usuário — útil para depuração,
  mas vaza layout interno do app (nomes de diretórios, estrutura de staging) e, em
  screenshots/vídeos de suporte, vaza para terceiros. Não expõe credenciais (o corpo de erro
  HTTP é redigido, ver §4), mas expõe caminhos que ajudam RE.
- **Direção de correção:** mapear exceções para mensagens genéricas ao usuário e registrar o
  detalhe só em log interno opcional (ou atrás de "detalhes" expansível); nunca interpolar
  `absolutePath` em `noticeMessage`/`errorMessage`.

### F-13 — BAIXA — Nenhuma limpeza segura (wipe) na exclusão: chaves, sessões e checkpoints são só "removidos"
- **Arquivo/função:** `core/storage/KeystoreProviderKeyVault.kt:75-77` (`delete` = `prefs.edit().remove(...)`),
  `SharedPreferencesChatSessionStore.kt:52-57`, `FileCheckpointStore.kt:99-107`
  (`delete` = `deleteRecursively()`), `WorkspaceRepository.kt: delete()` (SAF).
- **Evidência:** nenhuma ocorrência de sobrescrita/wipe (`grep wipe|overwrite|Arrays.fill` —
  só `apk.copyTo(..., overwrite = true)` no build). `String` da chave em memória nunca é zerada
  (imutável por desenho).
- **Impacto real (CONFIRMADA a ausência; BAIXA o impacto):** o ciphertext/sessão/checkpoint
  apagado permanece recuperável em flash até ser sobrescrito (e em flash com wear-leveling o
  wipe por sobrescrita nem é confiável). Para o cofre, o risco é baixo porque o ciphertext sem
  a chave do Keystore é inútil — mas a chave do Keystore **não** é apagada junto quando o
  provedor é removido (a chave mestra `nexcode-provider-keys` é única e permanente).
  Para sessões/checkpoints em claro (F-03), a ausência de wipe agrava a retenção.
- **Direção de correção:** apagar a chave mestra do Keystore quando o último provedor for
  removido (ou oferecer "esquecer todas as chaves"); para arquivos sensíveis, sobrescrever
  antes de apagar quando o meio permitir, e documentar a limitação do flash.

### F-14 — BAIXA — Sem `FLAG_SECURE`: chaves, chat e código visíveis em screenshots/recents
- **Arquivo:** `MainActivity.kt` (26 linhas) e `ui/NexcodeApp.kt` — nenhum `FLAG_SECURE` /
  `WindowManager.LayoutParams` em todo o `main`.
- **Impacto real (CONFIRMADA):** a tela de configurações (que mostra a chave mascarada com
  últimos 4 dígitos, `ProviderConfig.maskApiKey`), o chat e o editor aparecem em screenshots,
  gravações de tela e no seletor de apps recentes. O mascaramento (`•••••••• + last4`) é bom,
  mas o restante do conteúdo (código, prompts) é exposto.
- **Direção de correção:** `FLAG_SECURE` na `MainActivity` (com opção de desligar, pois
  atrapalha screenshots legítimos de suporte); nunca exibir nem os últimos 4 dígitos sem
  ação explícita do usuário.

### F-15 — BAIXA — Sem certificate pinning; confiança total no trust store do sistema
- **Arquivo:** `res/xml/network_security_config.xml` (`base-config cleartextTrafficPermitted="false"`,
  `localhost` com cleartext permitido — correto) e `HttpAiProvider.kt:61`,
  `AndroidSdk.kt`, `TermuxPackageInstaller.kt:234` (HTTPS sem pinning).
- **Impacto real (CONFIRMADA):** num aparelho com CA de usuário instalada (cenário comum em
  aparelhos com root/Shizuku — o público deste app), um MITM pode interceptar downloads do
  SDK/pacotes e chamadas ao provedor de IA, capturando a **API key em `Authorization: Bearer`**
  (enviada a qualquer `baseUrl` que o usuário configurar, por desenho). Não há
  `debug-overrides` com CA de usuário (bom — `network_security_config` não tem
  `<debug-overrides>`), mas também não há pinning nem `cleartext` bloqueado para `baseUrl`
  arbitrária além da validação de `ProviderConfig.validate()` (que só permite `http` para
  `localhost` — bom).
- **Direção de correção:** pinning (SPKI) para `dl.google.com` e `packages.termux.dev` com
  rotação planejada; para provedores de IA configuráveis, avisar quando a `baseUrl` não for
  um host conhecido e nunca enviar a chave após redirect (já há `instanceFollowRedirects = false`
  no `HttpAiProvider` — bom — mas `AndroidSdk`/`TermuxPackageInstaller` usam
  `instanceFollowRedirects = true/false` misturados: SDK `true` com checagem pós-redirect de
  `https`, Termux `false`).

### F-16 — BAIXA — Saída do terminal e do build não passa pelo `SecretRedactor` (segredos em claro no transcript/output)
- **Arquivo/função:** `feature/terminal/*` (zero ocorrências de `SecretRedactor`) e
  `core/env/AndroidOnDeviceBuildEngine.kt:66-80` (`onLog(line)` repassa linhas do Gradle verbatim).
- **Evidência:** `grep SecretRedactor` cobre `HttpAiProvider`, `AgentWorkspaceContext`,
  `NexcodeShizukuManager.runPrivileged` e `providerContext` — mas **não** o terminal
  interativo, o output do build (`outputLines`, `takeLast(200)`, só em memória) nem o
  `TerminalSession.transcript()`.
- **Impacto real (CONFIRMADA a ausência; SUSPEITA a retenção):** `cat .env`, `env`, saída de
  Gradle com credenciais de signing e logs do Shizuku aparecem em claro na UI e ficam no
  transcript em memória. Não encontrei persistência do transcript/output em disco (só estado
  em memória do `ViewModel`), o que limita o impacto — mas um screenshot ou o próprio
  usuário pode expor. É inconsistência: o mesmo segredo é redigido no chat e exibido no terminal.
- **Direção de correção:** aplicar `SecretRedactor.redact()` às linhas de output do terminal
  e do build antes de exibir (com toggle "mostrar original" atrás de confirmação, pois
  redação pode quebrar hashes legítimos — o redator já documenta esse trade-off).

### F-17 — BAIXA — Extração do SDK: checagem canônica só no destino final; pais intermediários sem verificação de symlink
- **Arquivo/função:** `core/env/AndroidSdk.kt:162-230` (`extractPlatformArchive`).
- **Evidência:** cada entrada tem `target = File(staging, relative).canonicalFile` e
  `check(target.path.startsWith(stagingRoot.path + File.separator))`, com rejeição de `..`,
  `\`, NUL e limite de 120.000 entradas / 2 GiB expandidos — bom. Mas os diretórios-pai são
  criados com `target.parentFile?.mkdirs()` sem checar se um componente intermediário é
  symlink; o staging é recriado do zero (`deleteRecursively()` + `mkdirs()`), o que reduz
  muito a janela.
- **Impacto real (SUSPEITA):** para explorar seria preciso pré-posicionar um symlink dentro
  do staging ou uma condição de corrida local — improvável sem outro comprometimento.
  `ZipInputStream` não interpreta symlinks (vira arquivo regular), o que ajuda.
- **Direção de correção:** verificar cada componente do caminho pai com `NOFOLLOW_LINKS`
  (mesmo padrão do `FileCheckpointStore.resolveSnapshotTarget`) antes de escrever.

### F-18 — BAIXA — `DebArchiveInstaller`: TOCTOU em symlinks e hardlinks; `ensureNoSymlinkParents` aceita symlinks "do pacote"
- **Arquivo/função:** `core/env/DebArchiveInstaller.kt:88-230` (`extractTar`, `ensureNoSymlinkParents`,
  `rewriteTermuxSymlink`) — o extrator em si é o mais cuidadoso da árvore (checksum de header
  TAR, `LimitedInputStream`, rejeição de tipos especiais, `data.tar.xz` obrigatório, scripts
  de mantenedor nunca executados).
- **Evidência:** `ensureNoSymlinkParents` aceita diretório-pai symlink **se** o canônico
  permanecer dentro da raiz; entre a checagem e a escrita há TOCTOU (outro processo/thread
  pode trocar o link). Hardlink exige `isRegularFile && !isSymbolicLink` no momento da
  checagem, mesma janela.
- **Impacto real (SUSPEITA):** exige atacante local concorrente durante a instalação de um
  pacote — improvável sem outro comprometimento; o dano seria escrita fora do prefix.
- **Direção de correção:** abrir com `O_NOFOLLOW` / revalidar o canônico após a escrita, ou
  proibir symlinks de diretório criados pelo próprio pacote (só permitir links para dentro
  de diretórios já materializados e verificados).

### F-19 — BAIXA — `User-Agent` e `BuildConfig.VERSION_NAME` vazam versão exata do app em cada download
- **Arquivo:** `core/env/TermuxPackageInstaller.kt:234`
  (`"NEXCODE-Studio/${BuildConfig.VERSION_NAME}"`) e `PocketLinuxRuntime.kt:84-85`
  (versão em variáveis de ambiente do guest).
- **Impacto real (CONFIRMADA, trivial):** fingerprinting do app/versão por qualquer observador
  de rede e por processos no guest Linux. Sem dados do usuário.
- **Direção de correção:** `User-Agent` genérico sem versão, ou só major version.

### F-20 — SUSPEITA (média/baixa) — Diretórios compartilhados `/data/local/tmp/nexcode` e `/data/local/tmp/nexcode-scratch` sem criação/permissão verificável no código do app
- **Arquivo:** `core/tools/ShellPolicy.kt:26,915-922,961-974` (`TMP_ROOT`, `SCRATCH_TMP`,
  `SCRATCH_APPDATA = "/data/data/com.x4r.nexcode/files/.harness-scratch"`) e
  `feature/shizuku/NexcodeUserService.kt:34-37` (defaults `NEXCODE_TMP_LIB/BIN`).
- **Evidência:** `/data/local/tmp` é world-writable por desenho do Android; o código **usa**
  esses caminhos (o serviço Shizuku exporta `LD_LIBRARY_PATH`/`PATH` apontando para eles) mas
  nenhum arquivo do app cria esses diretórios nem fixa permissões — a criação deve ocorrer
  no deploy via Shizuku (fora desta árvore / outro auditor).
- **Impacto real (SUSPEITA — precisa de teste em aparelho):** se o diretório for criado com
  permissões abertas e previsíveis, outro UID (shell/outro app) pode ler ou **substituir**
  binários/bibliotecas que o serviço privilegiado depois carrega/executa — escalonamento
  clássico via diretório compartilhado. O espelho privado `SCRATCH_APPDATA` (UID do app) é
  o caminho seguro e já existe como fallback.
- **Direção de correção:** confirmar em aparelho quem cria `/data/local/tmp/nexcode*` e com
  que modo; preferir sempre o espelho privado; se o compartilhado for necessário, criar com
  `mkdir` + `chmod 700` pelo UID do serviço e verificar dono/permissões antes de cada uso.

### F-21 — BAIXA — Sem config de assinatura de release no Gradle (release pode sair debug-signed ou falhar)
- **Arquivo:** `app/build.gradle.kts` — nenhum bloco `signingConfigs`.
- **Impacto real (SUSPEITA — precisa de build):** `assembleRelease` sem `signingConfigs`
  falha ou, em fluxos manuais, pode ser assinado com a chave debug. O `.gitignore` cobre
  `*.jks/*.keystore/keystore.properties` (bom — nada de material de assinatura na árvore),
  mas não há documentação de como a release 0.9.9 deve ser assinada.
- **Direção de correção:** definir `signingConfigs` lendo de `keystore.properties` fora do
  repo (ou via variáveis de ambiente), nunca commitar; documentar no `BUILD_GUIDE.md`.

## 3. Riscos de vibe coding (proteção aparente × proteção real)

| # | Padrão | Onde | Veredito |
|---|---|---|---|
| V-01 | "Tem Keystore, logo as chaves estão seguras" | `KeystoreProviderKeyVault` | **Parcialmente real.** A cifra é correta (AES-GCM + AAD), mas a chave é utilizável sem autenticação (F-07), a chave em claro circula como `String` no `ViewModel`/`HttpAiProvider`, e o fallback sem AAD enfraquece o binding. O cofre protege contra leitura de disco, não contra código no mesmo UID. |
| V-02 | "Tem `SecretRedactor`, logo segredos não vazam" | `SecretRedactor` + chamadores | **Heurístico, e com furos de cobertura.** O redator é bom (prefixos de ~20 vendors, PEM, JWT, `NAME=valor`), mas: (a) não cobre o prompt persistido no chat (F-03); (b) não cobre terminal/build (F-16); (c) não detecta tokens genéricos sem prefixo (por desenho documentado). O próprio `SECURITY_MODEL.md` admite "best-effort". |
| V-03 | "Tem `ShellPolicy`, logo o terminal é contido" | `ShellPolicy` (979 l.) | **Fora do escopo central aqui, mas registrado:** o próprio `SECURITY_MODEL.md` diz que é "best-effort preflight guard, not a sandbox". O risco de arquivo aqui é que o `ShellPolicy` é contornado pelo serviço Shizuku, que não o revalida (F-05). |
| V-04 | "Tem teste, logo está seguro" | `FileCheckpointStoreTest` (symlink, hash), `WorkspaceFileRulesTest`, `ApkArchiveReaderTest` | **Cobertura real mas parcial.** Os testes cobrem symlink/hash/traversal nos componentes puros; **não** cobrem `KeystoreProviderKeyVault` (o próprio `STATUS-0.9.3.1.md:63` admite: "cryptographic behavior and migration were not exercised against a real Android Keystore"), nem `WorkspaceRepository` (SAF, Android-dependente), nem `NexcodeUserService` em UID privilegiado. Nenhum teste de build/APK real. |
| V-05 | "Checkpoint com SHA-256, logo restauração é íntegra" | `FileCheckpointStore.restore` | **Real.** Manifest é autoritativo, hash verificado por arquivo, symlinks recusados em cada componente, `CREATE_NEW` evita sobrescrita. Um dos componentes mais sólidos da árvore. |
| V-06 | "SAF, logo o app só vê o workspace" | `WorkspaceRepository` | **Real, com duas exceções:** (a) o staging copia o workspace inteiro para dentro do app (F-08); (b) o serviço Shizuku/root lê qualquer caminho do aparelho (por desenho, com permissão do usuário). A permissão persistida é checada antes de cada acesso (`requiredTreeUri`, `hasWorkspaceWritePermission`) — bom. |
| V-07 | "Preview bloqueia rede, logo HTML do projeto é seguro" | `HtmlLivePreview` | **Parcialmente real.** Rede/navegação/arquivo bloqueados de fato; mas o JS do projeto lê os assets staged (F-09) e `domStorageEnabled=true` persiste dados do preview. |
| V-08 | "Sem `Log.*`, logo nada vaza em logcat" | todo `main` | **Real para logcat** (zero `Log.*`), mas o vazamento migrou para a **UI** (F-12) e para arquivos em claro (F-03). |
| V-09 | "Extrator `.deb` rejeita traversal" | `DebArchiveInstaller` | **Real no essencial** (prefixo Termux obrigatório, tipos especiais rejeitados, checksum TAR, limites de tamanho/entradas). Resíduos: TOCTOU de symlink (F-18) e bits POSIX (F-11). |
| V-10 | "`allowBackup=false` protege os dados" | `AndroidManifest.xml:5` | **Parcial.** Bloqueia `adb backup`/restauração, mas não root, não extração física, não outro app com o mesmo UID, e não apaga dados já copiados para staging/cache (F-08). |

## 4. O que foi verificado e está correto (não mexer sem motivo)

1. **SAF como único acesso ao workspace:** só a permissão `INTERNET` no Manifest; sem
   `READ/WRITE_EXTERNAL_STORAGE`, sem `MANAGE_EXTERNAL_STORAGE`. `WorkspacePickerContract`
   pede `ACTION_OPEN_DOCUMENT_TREE` com flags persistíveis; `attachWorkspace` exige tree URI,
   exige grant de leitura, aceita read-only com degradação graciosa, libera a permissão antiga
   ao trocar de workspace (`WorkspaceRepository.kt:36-100`).
2. **Validação de caminhos:** `WorkspaceFileRules.isSafeRelativePath` rejeita absoluto, `\`,
   NUL, controle, `//`, `.`/`..` por segmento; `validateName` rejeita `/\` e controle e limita
   a 180 chars. `UnifiedPatch.normalizePath` reutiliza a mesma regra — patch de agente não
   escapa do workspace por `--- a/../../etc/passwd`.
3. **Checkpoints:** ver V-05 — symlink checks com `NOFOLLOW_LINKS` em raiz, `files/`,
   manifest e cada snapshot; SHA-256 verificado no restore; `delete` recusa symlink;
   `create` limpa o diretório em caso de falha.
4. **Staging destrutivo contido:** `validateStageDestination` só aceita descendentes de
   `filesDir`/`cacheDir`, recusa a raiz privada, recusa symlinks nos componentes e lida com
   o alias `/data/data` × `/data/user/0` (`WorkspaceRepository.kt:230-260`).
5. **Limites anti-DoS em toda leitura de arquivo:** busca (2.500 arquivos / 24 MB / profundidade
   48), staging (15.000 itens / 768 MB / arquivo 128 MB), leitura de texto (2–8 MB, rejeita
   NUL/binário e UTF-8 inválido), APK Inspector (512 MB, 100.000 entradas), SDK (512 MB /
   120.000 entradas / 2 GiB expandidos), `.deb` (256 MB / 1 GiB / 100.000 entradas TAR),
   `RootFileOperations` (64 KB), Shizuku `exec` (`maxBytes` 1.024–512.000).
6. **APK Inspector seguro:** copia para `createTempFile` em `cacheDir` e apaga no `finally`
   em todos os caminhos; `ApkArchiveReader` enumera o ZIP sem extrair nada, rejeita entradas
   duplicadas e manifestes patológicos **antes** de chamar `PackageManager`; exibe
   SHA-256 do APK e dos certificados assinantes.
7. **Keystore — o básico certo:** AES-256-GCM, IV aleatório, AAD com `keyRef`, chave gerada
   no `AndroidKeyStore` (nunca sai dele), ciphertext em `MODE_PRIVATE`, `keyRef` validado,
   `maskApiKey` só mostra os últimos 4 dígitos.
8. **Rede:** `network_security_config` bloqueia cleartext exceto `localhost`; `ProviderConfig`
   rejeita `userinfo`/query/fragment e `http` fora de `localhost`; `HttpAiProvider` não segue
   redirects e redige o corpo de erro; `AndroidSdk`/`TermuxPackageInstaller` checam `https`
   após redirect; `SecretRedactor` aplicado a respostas e erros do provedor.
9. **Agente não exfiltra credenciais por desenho:** `AgentWorkspaceContextBuilder.isSensitiveFile`
   exclui `.env*`, `.ssh/`, `secrets/`, `credentials/`, `.aws/credentials`, `.kube/config`,
   `service-account.json`, `*.pem/key/p12/jks/keystore` e `firebase-adminsdk*.json`; arquivos
   redigidos viram read-only e não-modificáveis; contexto limitado (12.000 / 44.000 chars).
10. **Zero telemetria / zero logcat:** nenhum Firebase/Analytics/Crashlytics/Sentry, nenhum
    `Log.*`/`println`/`printStackTrace` em `main`; nenhum segredo em claro em `res/` (só
    `styles.xml` + ícones + `network_security_config.xml`; não há `strings.xml` com chaves);
    nenhuma URL de tracking; `ShizukuProvider exported=true` é exigência do framework Shizuku.
11. **Conflito de escrita detectado:** `writeTextFile` compara SHA-256 + mtime + tamanho antes
    de escrever e recusa com `WorkspaceConflictException` (limitação: não-atômico, F-10).
12. **Serviço Shizuku — pontos certos:** `killProcess` verifica `processStart` (PID reuse),
    `killTrackedProcess` verifica posse do fd de log, `registerCommand`/`cancelCommand` com
    reserva, `activeCommandCount`, `cancelActive` pausa novos comandos, env allowlist
    (`LANG/LC_*/TERM/COLORTERM`) no lado app, `RootFileOperations` com `requireRoot()` (UID 0)
    e limite de 64 KB.

## 5. Privacidade — o que sai do aparelho

| Fluxo | Destino | Conteúdo | Consentimento / nota |
|---|---|---|---|
| Chat do assistente | `baseUrl` do provedor configurado (OpenAI/Anthropic/Groq/Ollama) | prompt + até 6 abas abertas + diagnósticos + mapa do projeto (tudo redigido, limitado a 12.000 chars) | Explícito: só quando o usuário envia; sem provedor, nada é enviado. O provedor pode reter os dados — o `SECURITY_MODEL.md` admite. |
| Agente | mesmo provedor | até 100 arquivos / 512 KB, sem arquivos sensíveis (item 9 acima) | Explícito, por execução do agente. |
| Teste de provedor | mesmo provedor | `"Responda apenas: OK"` | Explícito, por toque no botão. |
| Download SDK | `dl.google.com` | nada do usuário; `User-Agent` ausente (HttpURLConnection default) | Implícito ao instalar a plataforma. |
| Download pacotes | `packages.termux.dev` | `User-Agent: NEXCODE-Studio/0.9.3.1` (F-19) | Implícito ao instalar pacotes. |
| Ollama local | `http://localhost:11434` | prompt/contexto — não sai do aparelho | Por configuração. |
| Telemetria / ads / crash reports | — | **nenhum** (verificado) | — |

**Não há** envio de dados do usuário sem ação dele, mas há **retenção local em claro** (F-03)
e **cópias staged** (F-08) que sobrevivem ao "esquecer workspace".

## 6. Recomendações priorizadas para a Etapa 2 (não implementadas aqui)

1. **Alta:** cifrar o store de sessões de chat (ou redigir antes de persistir) + migrar/apagar o XML antigo. (F-03)
2. **Alta:** verificar assinatura GPG do índice Termux; trocar SHA-1 por SHA-256 no SDK. (F-04)
3. **Alta:** checagem de UID do chamador no `Stub.onTransact` + contenção de `dir`/`logPath` no serviço Shizuku. (F-05, F-06)
4. **Alta:** `buildTypes` com R8/minify/shrink para release; `debuggable=false` em builds distribuídos. (F-01)
5. **Média:** filtrar arquivos sensíveis do staging; apagar preview anterior; `onCleared()` + limpeza ao esquecer workspace. (F-08, F-09)
6. **Média:** endurecer o Keystore (auth por uso / StrongBox quando disponível; remover fallback sem AAD após migração). (F-07)
7. **Média:** escrita SAF com temp + rename quando possível, ou backup + verificação pós-escrita. (F-10)
8. **Baixa:** `FLAG_SECURE`; pinning para os dois hosts de download; redigir output de terminal/build; mensagens de erro genéricas na UI; mascarar bits POSIX na extração `.deb`; `User-Agent` sem versão.
9. **Processo:** testes de integração para `KeystoreProviderKeyVault` (Keystore real), `WorkspaceRepository` (SAF) e `NexcodeUserService` (UID privilegiado) — hoje só os componentes puros têm testes; documentar que "sem teste em aparelho" ≠ "seguro".

## 7. Limites desta auditoria

- Somente leitura de código-fonte; **nenhum build, nenhum teste em aparelho, nenhum APK
  inspecionado** (`jadx`, `apksigcopier`, análise de `AndroidManifest.xml` binário e de
  permissões de `/data/local/tmp/nexcode*` ficam para a Etapa 2 / aparelho).
- `STATUS-0.9.3.1.md:63,75` já registra que o código Android-dependente (Keystore,
  `WorkspaceRepository`, `NexcodeViewModel`, Shizuku) não foi compilado nem testado em
  aparelho nesta base — várias conclusões acima dependem de o código compilar e se comportar
  como escrito.
- A análise de `ShellPolicy` como gramática de shell e do `pty.cpp` nativo ficou fora do
  escopo deste relatório (outros auditores / outro relatório).
