# Auditoria 0.9.9 — 03 · Rede, provedores de IA e superfície de plataforma

- **Árvore auditada:** `~/workspace/nexcode-studio-0.9.9/` (extraída do ZIP 0.9.3.1, 157 arquivos)
- **Versão:** `versionCode 13` / `versionName "0.9.3.1"`, pacote `com.x4r.nexcode`, AGP 9.5.0, Kotlin 2.2.10, `minSdk 26`, `targetSdk 36`, `compileSdk 36`
- **Etapa:** 1 — auditoria, **somente leitura**. Nenhum arquivo foi modificado. `~/workspace/nexcode-studio/` (0.3.0) não foi tocado. Sem GitHub.
- **Método:** leitura completa dos arquivos de rede/IA/WebView/manifest/serviço e rastreamento dos fluxos (quem chama quem, de onde vem cada valor, para onde vai cada segredo). `grep` foi usado só para localizar; cada conclusão abaixo cita o código lido.
- **Legenda:** **CONFIRMADA** = código lido e comportamento estabelecido pela leitura. **SUSPEITA** = a leitura aponta o risco, mas a explorabilidade real depende de teste em aparelho, de inspeção de um binário/biblioteca, ou de comportamento de runtime.

## 1. Inventário do que foi inspecionado

### 1.1 Clientes HTTP (toda a rede do app)

| Cliente | Arquivo | Destino | Biblioteca |
|---|---|---|---|
| Provedor de IA (chat/agente/teste) | `core/ai/HttpAiProvider.kt` | URL base configurável pelo usuário (padrões: `api.openai.com`, `api.anthropic.com`, `api.groq.com`, `localhost:11434`) | `java.net.HttpURLConnection` |
| Download do Android SDK (listing + platform zip) | `core/env/AndroidSdk.kt` | `https://dl.google.com/android/repository/` (constante) | `HttpURLConnection` |
| Download do índice + pacotes Termux (.deb) | `core/env/TermuxPackageInstaller.kt` | `https://packages.termux.dev/apt/termux-main` (constante) | `HttpURLConnection` |
| Download de rootfs OCI (Debian/Ubuntu) | `core/env/PocketLinuxDistroInstaller.kt` | via ferramenta externa `proot-distro` (Python, fora do app) — refs fixas `debian:trixie`, `ubuntu:26.04` | subprocesso, não HTTP do app |
| Preview HTML | `feature/editor/HtmlLivePreview.kt` | sem rede: origem falsa `https://preview.invalid`, recursos servidos de staging local | `WebView` |

Não existe OkHttp/Retrofit/DownloadManager/`Socket`/`DatagramSocket` no código (`grep` em `app/src/main` não retornou nenhuma outra ocorrência). Não há `Log.*` nem `println` em `app/src/main` — zero chamadas de log.

### 1.2 Arquivos lidos integralmente

- `app/src/main/AndroidManifest.xml` (inteiro, 33 linhas)
- `app/src/main/res/xml/network_security_config.xml` (inteiro)
- `app/build.gradle.kts` (dependências e SDKs)
- `core/ai/HttpAiProvider.kt`, `core/ai/AiProvider.kt`
- `core/providers/ProviderConfig.kt`
- `core/storage/KeystoreProviderKeyVault.kt`, `core/storage/ProviderConfigStore.kt`, `core/storage/SharedPreferencesChatSessionStore.kt`
- `core/tools/SecretRedactor.kt`, `core/tools/ShellPolicy.kt` (inteiro, ~600 linhas)
- `core/env/AndroidSdk.kt`, `core/env/TermuxPackageInstaller.kt`, `core/env/DebArchiveInstaller.kt`, `core/env/PocketLinuxDistroInstaller.kt`, `core/env/PocketLinuxDistribution.kt`
- `feature/editor/HtmlLivePreview.kt` (inteiro)
- `feature/settings/SettingsScreen.kt` (seção de provedor)
- `MainActivity.kt` (inteiro, 26 linhas)
- `ui/state/NexcodeViewModel.kt` — trechos: `providerContext()` (~285–322), `sendChatPrompt()` (~424–496), `saveProvider()`/`deleteProvider()`/`testProvider()` (~1157–1214), `startAgentRun()` (~1325–1420), constantes (~2395–2398)
- `feature/shizuku/NexcodeShizukuManager.kt`, `feature/shizuku/NexcodeUserService.kt`, `feature/shizuku/RootFileOperations.kt`, `INexcodeService.kt` (Stub/Proxy escritos à mão)
- `app/src/test/java/com/x4r/nexcode/core/providers/ProviderConfigTest.kt`

## 2. Tabela de achados

### F1 — ALTA — Editar um provedor sem redigitar a chave descarta o `keyRef` e orfana o ciphertext no vault

- **Arquivo:** `feature/settings/SettingsScreen.kt` (`ProviderSection`, `onSave`) + `ui/state/NexcodeViewModel.kt` (`saveProvider()`, ~1157–1176) — **CONFIRMADA**
- **Evidência:**
  ```kotlin
  // SettingsScreen.kt — o form SEMPRE cria o config com keyRef = null:
  val config = ProviderConfig(
      id = editingId ?: "prov-${kind.name.lowercase()}-${System.currentTimeMillis()}",
      kind = kind, displayName = displayName.ifBlank { kind.label },
      baseUrl = baseUrl.trim(), model = model.trim(),
      keyRef = null                    // <- o keyRef existente é descartado aqui
  )
  onSave(config, apiKey.ifBlank { null })

  // NexcodeViewModel.kt — saveProvider():
  var updated = config
  if (!apiKey.isNullOrBlank()) {
      val keyRef = config.keyRef ?: "key-${config.id}"
      keyVault.put(keyRef, apiKey.trim())
      updated = config.copy(keyRef = keyRef)
  }
  // se apiKey está em branco, `updated` continua com keyRef = null
  providerConfigStore.saveConfigs(configs, updated.id)
  ```
- **Impacto real:** qualquer "EDITAR → SALVAR ALTERAÇÕES" sem redigitar a chave (o placeholder diz "Em branco = manter a chave atual", o que é falso) faz o provedor deixar de ser `isConfigured` (cloud kinds exigem `keyRef != null`, `ProviderConfig.kt:29`) — o chat/agente param de funcionar — e o ciphertext antigo fica órfão para sempre em `SharedPreferences "nexcode_provider_keys"`: nenhum código lista ou limpa entradas órfãs (`delete()` só é chamado por `deleteProvider()`, que já não encontra o `keyRef` perdido). É perda silenciosa de configuração + lixo criptográfico permanente, causada por uma promessa da UI que o código não cumpre.
- **Direção de correção:** preservar o `keyRef` existente no form de edição (carregá-lo em `loadIntoForm()` e incluí-lo no `ProviderConfig` salvo quando a chave está em branco); ou, no `saveProvider()`, reutilizar o `keyRef` do config armazenado com o mesmo `id`. Adicionar varredura de órfãos no vault (ou apagar o ciphertext ao sobrescrever o config sem `keyRef`). Teste de regressão: editar nome/modelo sem tocar na chave e verificar que `testProvider()` continua funcionando.

### F2 — MÉDIA — Resposta SSE sem limite de tamanho e sem deadline total: OOM / slow-drip

- **Arquivo:** `core/ai/HttpAiProvider.kt` (`readSse()`, ~195–212; `generate()`, ~46–57; `openConnection()`, ~59–73) + `ui/state/NexcodeViewModel.kt` (~469) — **CONFIRMADA**
- **Evidência:**
  ```kotlin
  // HttpAiProvider.kt
  connection.connectTimeout = 30_000
  connection.readTimeout = 120_000      // só cobre o intervalo ENTRE leituras
  // ...
  private suspend fun readSse(connection, onData) {
      check(connection.responseCode in 200..299) { ... }
      val reader = BufferedReader(InputStreamReader(connection.inputStream, Charsets.UTF_8))
      reader.useLines { lines ->
          for (line in lines) {          // sem limite de bytes, linhas ou tempo total
              currentCoroutineContext().ensureActive()
              if (line.startsWith("data:")) onData(line.removePrefix("data:").trim())
          }
      }
  }
  override suspend fun generate(request): AiResponse {
      val sb = StringBuilder()
      stream(request) { sb.append(it) }  // acumula a resposta inteira sem teto
      return AiResponse(text = SecretRedactor.redact(sb.toString()), model = config.model)
  }
  ```
  O `readTimeout` de 120 s é por leitura: um endpoint que pinga 1 byte a cada 119 s mantém a conexão (e o acúmulo) indefinidamente. O corpo de erro, por contraste, é corretamente limitado (`MAX_ERROR_CHARS = 400`, `readErrorBody()`), o que mostra que o limite no caminho feliz foi esquecido, não decidido.
- **Impacto real:** um endpoint customizado malicioso/comprometido (ver F3) ou um provedor com bug pode esgotar a memória do app com um stream infinito. Agravante de performance no caminho normal: o `ViewModel` re-executa `SecretRedactor.redact()` sobre **toda** a resposta acumulada a cada chunk (`NexcodeViewModel.kt:469`), ou seja O(n²) em regex sobre o texto — respostas longas ficam quadraticamente lentas.
- **Direção de correção:** teto de bytes/chars acumulados em `stream()`/`readSse()` (ex.: abortar acima de N MB com erro explícito) + deadline total da chamada (além dos timeouts por leitura) + redigir só o delta por chunk (ou redigir incrementalmente), mantendo a redação final completa.

### F3 — MÉDIA — Endpoint customizado sem aviso: chave de API + conteúdo do workspace vão para qualquer host que o usuário digitar

- **Arquivo:** `core/providers/ProviderConfig.kt` (`validate()`, ~32–56), `feature/settings/SettingsScreen.kt` (`ProviderField("URL base", …)`, ~372), `ui/state/NexcodeViewModel.kt` (`providerContext()`, ~285–322; `startAgentRun()`, ~1401) — **CONFIRMADA**
- **Evidência:**
  ```kotlin
  // ProviderConfig.kt — validate() aceita QUALQUER host https:
  if (!baseUrl.startsWith("http://") && !baseUrl.startsWith("https://"))
      return "A URL base precisa começar com http:// ou https://."
  // ... rejeita userInfo, query, fragment, http não-localhost — mas nenhum allowlist de host
  // HttpAiProvider.kt — a chave viaja no header para esse host:
  if (apiKey != null) connection.setRequestProperty("Authorization", "Bearer $apiKey")
  // NexcodeViewModel.kt — providerContext() envia até 12_000 chars por chat (MAX_AI_CONTEXT_CHARS)
  // e o agente até 44_000 chars de snapshot + 4_000 de repo map:
  state.tabs.asReversed().take(MAX_AI_CONTEXT_TABS).forEach { tab ->
      add("Arquivo aberto: $path ...", tab.content)   // conteúdo integral dos arquivos abertos
  }
  ```
- **Impacto real:** é o comportamento esperado de um provedor "OpenAI-compatível", mas a UI não marca a fronteira de confiança: nada distingue `api.groq.com` de `https://api-gratis.exemplo.ru/v1`, e nada avisa que a chave **e** o conteúdo dos arquivos abertos (chat) ou um snapshot do workspace (agente) serão POSTados para lá. Um usuário induzido a colar uma URL de "API grátis" (cenário comum de phishing de chave) entrega a chave e o código-fonte sem nenhum atrito. A validação impede os erros acidentais (credencial na URL, query, http remoto), mas não o erro de confiança.
- **Direção de correção:** ao salvar um `baseUrl` cujo host não está na lista de padrões conhecidos (`api.openai.com`, `api.anthropic.com`, `api.groq.com`, `localhost`), exibir confirmação explícita ("esta chave e o conteúdo dos arquivos serão enviados para <host>") e mostrar o host com destaque na lista de provedores. Considerar um modo "somente hosts conhecidos" opt-in. (Não quebrar o caso legítimo Ollama/custom — só torná-lo explícito.)

### F4 — MÉDIA — Rootfs OCI (Debian/Ubuntu) baixado pelo `proot-distro` sem verificação independente de hash/assinatura pelo app

- **Arquivo:** `core/env/PocketLinuxDistroInstaller.kt` (`install()`, ~25–66), `core/env/PocketLinuxDistribution.kt` (`validateRootfs()`, ~30–81) — **CONFIRMADA** (código lido); **SUSPEITA** quanto a exatamente qual registro/URLs o `proot-distro` usa — precisa de teste em aparelho/rede.
- **Evidência:**
  ```kotlin
  // PocketLinuxDistroInstaller.kt — delega TUDO ao binário Python externo:
  val command = listOf(python.absolutePath, cli.absolutePath, "install",
      "--name", distribution.containerName, "--architecture", architecture,
      distribution.imageReference)   // "debian:trixie" / "ubuntu:26.04"
  val builder = ProcessBuilder(command).directory(root)
      .redirectErrorStream(true).redirectOutput(logs)
  // ... nenhuma verificação de hash do rootfs baixado depois
  // PocketLinuxDistribution.kt — validateRootfs() só confere o que o próprio
  // artefato baixado afirma sobre si mesmo:
  val recordedImage = Regex("\"image_ref\"\\s*:\\s*\"([^\"]+)\"").find(manifestText)?.groupValues?.get(1)
  require(recordedImage == imageReference) { ... }   // manifest.json veio do download
  require(release["ID"] == expectedOsReleaseId) { ... } // /etc/os-release veio do download
  ```
- **Impacto real:** o rootfs é um sistema Linux inteiro que depois executa código (shell do convidado) no aparelho. Se o registro ou o transporte do `proot-distro` for comprometido, `image_ref` e `os-release` são forjados junto — a "validação" não detecta. Contraste gritante dentro do próprio app: pacotes Termux `.deb` têm SHA-256 verificado antes da extração (`TermuxPackageInstaller.kt:107`, `DebArchiveInstaller.verifySha256()`), e o platform zip do Android SDK tem SHA-1 verificado (`AndroidSdk.kt`). Só o artefato mais privilegiado (um SO inteiro) não tem verificação.
- **Direção de correção:** verificar o digest do manifesto/ camadas OCI (ou o checksum publicado pelo `proot-distro` para a release) antes do primeiro uso do rootfs; na falta de hash publicado, fixar a release/versão do `proot-distro` e documentar a cadeia de confiança (registro + TLS) como risco aceito. Registrar em log local qual digest foi instalado.

### F5 — MÉDIA — Serviço Shizuku expõe Binder com superfície muito maior que o uso real, sem verificação de chamador; `ShellPolicy` só existe no processo do app

- **Arquivo:** `INexcodeService.kt` (Stub, transações 1–16), `feature/shizuku/NexcodeUserService.kt` (`exec()`, `spawnDetached()`, `rootRead/rootWrite/rootList()`), `feature/shizuku/NexcodeShizukuManager.kt` (`runPrivileged()`, ~165–200; chamadas ao Binder ~159/197/206), `core/tools/ShellPolicy.kt` — **CONFIRMADA** (ausência de checagem lida no código); **SUSPEITA** quanto à explorabilidade por outro app (depende da mediação do servidor Shizuku — ver abaixo).
- **Evidência:**
  ```kotlin
  // NexcodeUserService.kt — nenhuma verificação de identidade em nenhum método:
  override fun exec(cmd: Array<String>, env: Array<String>?, dir: String?, maxBytes: Int, timeoutMs: Int): String { ... }
  override fun rootRead(path: String): String = synchronized(commandLock) {
      check(acceptingCommands) { ... }; RootFileOperations.read(path) }
  override fun rootWrite(path: String, expectedHash: String, text: String): String = ...
  // grep por getCallingUid / Binder.getCallingUid / checkCalling* em NexcodeUserService.kt
  // e INexcodeService.kt: ZERO ocorrências. O Stub só faz data.enforceInterface(DESCRIPTOR).
  // O app SÓ usa 3 métodos do Binder:
  service?.getUid()        // NexcodeShizukuManager.kt:159
  svc.exec(...)            // NexcodeShizukuManager.kt:197
  service?.cancelActive()  // NexcodeShizukuManager.kt:206
  // ...mas o Binder expõe também: spawnDetached, rootList, rootRead, rootWrite,
  // registerCommand, execRegistered, cancelCommand, killProcess, killTrackedProcess,
  // isProcessAlive, resumeCommands, exit, destroy — nenhum chamado pelo app.
  ```
  E a única barreira antes do `exec` vive no processo do app, sobre uma string:
  ```kotlin
  // NexcodeShizukuManager.kt — runPrivileged():
  val joined = cmd.joinToString(" ")
  val denied = ShellPolicy.denyReason(joined, root, cwd = workingDirectory)
  ```
  O próprio `ShellPolicy.kt` declara honestamente (linhas 7–15): "static preflight guard, NOT a shell parser and NOT an OS sandbox… cannot be exhaustively modeled… do not describe this helper as containing hostile code". O serviço, do outro lado do Binder, não revalida nada: analisa-se `argv` colado com espaços (a tokenização pode divergir do que o shell executa quando há aspas/escapes nos argumentos) e, se a análise falhar, não há segunda checagem.
- **Impacto real:** hoje o Binder só chega ao app via `Shizuku.bindUserService()` (que exige a permissão Shizuku concedida pelo usuário), então a explorabilidade por terceiros depende do servidor Shizuku — e é por isso que a severidade é MÉDIA e não ALTA. Mas o desenho viola defesa em profundidade: `spawnDetached` (processo destacado arbitrário + `logPath` arbitrário com `mkdirs()`/`createNewFile()` como shell), `rootWrite` (escrita como root, ver F6) e `exec` ficam a uma obtenção de Binder de distância, sem checagem de UID do chamador e sem revalidação no serviço. Superfície morta = superfície de ataque gratuita.
- **Direção de correção:** (1) no serviço, verificar `Binder.getCallingUid()` contra o UID do pacote do app (obtido via `PackageManager` no construtor com `Context`) e recusar qualquer outro chamador; (2) remover ou desativar transações não usadas pelo app (`spawnDetached`, `root*`, `registerCommand`/`execRegistered`, `kill*`) — ou guardá-las atrás de flag explícita; (3) revalidar no serviço, ao menos, as invariantes baratas (cwd dentro do workspace, `maxBytes`/`timeoutMs` dentro dos limites) em vez de confiar só no cliente. Confirmar em aparelho que outro app com permissão Shizuku não consegue vincular/obter este Binder.

### F6 — MÉDIA — `RootFileOperations.requireRoot()` (UID 0) vs. serviço rodando como shell (UID 2000): file ops mortas no caminho comum e a "fronteira root" é contornável pelo próprio `exec`

- **Arquivo:** `feature/shizuku/RootFileOperations.kt` (~17, `requireRoot()`), `feature/shizuku/NexcodeUserService.kt` (comentário de cabeçalho: "they run as shell uid only when bound via Shizuku"), `feature/shizuku/NexcodeShizukuManager.kt:157` ("UID the privileged service runs as (2000 = shell)") — **CONFIRMADA**
- **Evidência:**
  ```kotlin
  // RootFileOperations.kt
  private fun requireRoot() { check(android.os.Process.myUid() == 0) { "Root is required to browse protected files." } }
  private fun target(path: String): File {
      requireRoot()
      require(path.startsWith('/') && !path.contains('\u0000')) { "An absolute device path is required." }
      return File(path).canonicalFile
  }
  // ... list/read/write passam por target() — ou seja, exigem UID 0.
  // Mas o serviço Shizuku padrão roda como shell (UID 2000); UID 0 só existe com Sui/root.
  // E o MESMO serviço expõe exec() sem nenhuma checagem de UID (ver F5):
  override fun exec(cmd, env, dir, maxBytes, timeoutMs): String { ... executeTracked(...) ... }
  ```
- **Impacto real:** duplo. (1) Funcional: em aparelho com Shizuku sem root, `rootList`/`rootRead`/`rootWrite` sempre falham com "Root is required" — a funcionalidade de navegar/editar arquivos protegidos está morta no caminho comum, e nada na UI avisa isso. (2) Modelo de segurança incoerente: a checagem de root sugere uma fronteira de privilégio que não existe — o `exec()` do mesmo serviço executa comandos arbitrários como shell (UID 2000), que já lê a imensa maioria dos arquivos do aparelho; a "proteção" só barra o caminho `rootRead`, não o acesso. É o padrão "parece proteger, mas não protege de ponta a ponta": quem lê `requireRoot()` conclui que há um limite, mas o limite é furado pelo método ao lado.
- **Direção de correção:** decidir e documentar um modelo só: ou o serviço é "shell UID 2000" (e `root*` passa a exigir explicitamente Sui/root, com a UI refletindo indisponibilidade quando `getUid() != 0`, e o `exec` documentado como a verdadeira fronteira), ou remover `root*` do Binder até haver um desenho de autorização real. Não manter os dois modelos contraditórios.

### F7 — BAIXA — Sem certificate pinning para os provedores de IA

- **Arquivo:** `core/ai/HttpAiProvider.kt` (`openConnection()`), `app/src/main/res/xml/network_security_config.xml` — **CONFIRMADA**
- **Evidência:** nenhum `TrustManager`, `HostnameVerifier`, `SSLSocketFactory` ou `<pin-set>` em todo o `app/src/main` (`grep` zerado); a validação TLS é a padrão da plataforma. O `network_security_config.xml` não declara `<trust-anchors>` (bom: CAs instaladas pelo usuário **não** são confiáveis) nem pinning.
- **Impacto real:** baixo no modelo de ameaça atual — MITM exigiria CA do sistema comprometida ou mal emitida. Mas a chave de API e o código do usuário transitam por essas conexões; pinning é a defesa padrão para segredos de alto valor. Custo de manutenção (rotação de pins) é real; por isso BAIXA.
- **Direção de correção:** avaliar pinning com pins de backup para `api.openai.com`, `api.anthropic.com`, `api.groq.com` (não para hosts customizados/Ollama); se rejeitado, registrar a decisão. Ao menos documentar que a confiança é "sistema de CAs do Android".

### F8 — BAIXA — Redação de segredos é parcial: mensagem do usuário é persistida em texto claro e o console do preview não é redigido

- **Arquivo:** `ui/state/NexcodeViewModel.kt` (`sendChatPrompt()`, ~424–431), `core/storage/SharedPreferencesChatSessionStore.kt` (`saveSession()`, ~24–45), `feature/editor/HtmlLivePreview.kt` (`onConsoleMessage`, ~167–173) — **CONFIRMADA**
- **Evidência:**
  ```kotlin
  // NexcodeViewModel.kt — a mensagem do usuário é armazenada CRUA:
  fun sendChatPrompt(prompt: String) {
      val trimmed = prompt.trim()
      update { copy(chatMessages = chatMessages + ChatMessage(MessageRole.USER, trimmed)) }
      persistActiveSession()     // <- grava o texto cru em SharedPreferences
      // ...
      httpProvider.stream(AiRequest(prompt = SecretRedactor.redact(trimmed), ...))  // só o envio é redigido
  }
  // SharedPreferencesChatSessionStore.kt — JSON em claro, MODE_PRIVATE:
  messages.put(JSONObject().apply { put("role", msg.role.name); put("content", msg.content) })
  prefs.edit().putStringSet(SESSION_IDS, ids).putString(SESSION_PREFIX + trimmed.id, json.toString()).apply()
  // HtmlLivePreview.kt — console do preview sem redação:
  override fun onConsoleMessage(message: ConsoleMessage): Boolean {
      consoleLines.add("${message.messageLevel()}: ${message.message()} (${message.lineNumber()})")
  ```
- **Impacto real:** baixo-médio mitigado: o armazenamento é `MODE_PRIVATE`, `allowBackup="false"` e não há backup — um segredo colado no chat só é legível com root ou com o UID do app. Mas é exatamente a inconsistência que o escopo pediu para caçar: o prompt **enviado** ao provedor é redigido, a resposta **recebida** é redigida, e a cópia **armazenada/exibida** da mensagem do usuário não é. Se o usuário cola uma chave no chat para perguntar sobre ela, a chave fica em claro em `nexcode_chat_sessions` (até 200 mensagens por sessão). O console do preview tem o mesmo padrão: JS da página pode `console.log` um segredo e ele aparece sem redação (é código do próprio projeto do usuário — auto-exposição, não vazamento para terceiros).
- **Direção de correção:** aplicar `SecretRedactor.redact()` à mensagem do usuário antes de armazenar/exibir (ou, no mínimo, documentar que o histórico de chat persiste texto cru); aplicar a mesma redação às linhas de console do preview. Considerar não persistir mensagens que casem com padrões de segredo.

### F9 — BAIXA — WebView de preview compartilha a origem `https://preview.invalid` entre todos os projetos; DOM storage ligado e IndexedDB não desligado

- **Arquivo:** `feature/editor/HtmlLivePreview.kt` (settings ~134–150, `previewBaseUrl()` ~214–218) — **CONFIRMADA**
- **Evidência:**
  ```kotlin
  settings.javaScriptEnabled = true
  settings.domStorageEnabled = true
  settings.databaseEnabled = false      // só desliga WebSQL legado; IndexedDB continua ativo por padrão
  // ...
  private const val PREVIEW_BASE_URL = "https://preview.invalid/"
  private fun previewBaseUrl(relativePath: String): String { ... }  // mesma origem para todo arquivo/projeto
  ```
- **Impacto real:** baixo (mesmo usuário, mesmo aparelho): o JS do projeto A, ao ser pré-visualizado, pode ler/escrever `localStorage`/IndexedDB da origem `preview.invalid` deixado pelo projeto B pré-visualizado antes — vazamento de dados entre projetos dentro do app. Não há exfiltração para fora: `shouldInterceptRequest` bloqueia tudo exceto a origem do preview, `connect-src` do CSP restringe a ela, e navegação é bloqueada (`shouldOverrideUrlLoading` retorna `true` sempre).
- **Direção de correção:** limpar o DOM storage ao trocar de arquivo/projeto (`WebStorage.deleteAllData()` no `DisposableEffect`/troca de `relativePath`), ou usar uma origem distinta por arquivo, ou desligar `domStorageEnabled` se o preview não precisar dele. Documentar a decisão.

### F10 — BAIXA — Fallback legado sem AAD no vault permite descriptografia cross-provider de ciphertexts 0.9.3

- **Arquivo:** `core/storage/KeystoreProviderKeyVault.kt` (`get()`, ~43–84) — **CONFIRMADA**
- **Evidência:**
  ```kotlin
  val authenticated = runCatching {
      val cipher = Cipher.getInstance(TRANSFORMATION)
      cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
      cipher.updateAAD(keyRef.toByteArray(Charsets.UTF_8))   // AAD = keyRef (correto)
      String(cipher.doFinal(ciphertext), Charsets.UTF_8)
  }.getOrNull()
  if (authenticated != null) return authenticated
  // Migrate ciphertext written by 0.9.3 (which did not bind the provider
  // reference as GCM AAD) without making existing saved API keys unusable.
  val legacy = runCatching {
      val cipher = Cipher.getInstance(TRANSFORMATION)
      cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
      String(cipher.doFinal(ciphertext), Charsets.UTF_8)     // sem AAD
  }.getOrNull() ?: return null
  if (legacy.isNotBlank()) runCatching { put(keyRef, legacy) }  // re-cifra com AAD
  return legacy
  ```
- **Impacto real:** baixo e autolimitado: ciphertexts legados (0.9.3) não amarram o `keyRef` como AAD, então um ciphertext da entrada do provedor A descriptografaria também se copiado para a entrada do provedor B — a chave de A seria enviada ao endpoint de B. Mas isso exige escrita nas `SharedPreferences` privadas do app (root ou UID do app), e quem tem isso já tem as chaves; além disso, o primeiro uso legado re-cifra com AAD e fecha a janela. O desenho atual (AES-256-GCM, IV de 12 bytes, AAD = `keyRef`, `keyRef` validado por regex `^[A-Za-z0-9._-]{1,128}$`) está correto.
- **Direção de correção:** migração única com marcador (ex.: flag `aad_migrated` em prefs) e remoção do fallback após uma versão; ou manter e documentar como dívida temporária com data de remoção.

### F11 — BAIXA — Verificação do platform zip do Android SDK usa SHA-1 (legado)

- **Arquivo:** `core/env/AndroidSdk.kt` (`platformArchive()`, ~28–41; `download()`, ~113–151) — **CONFIRMADA**
- **Evidência:**
  ```kotlin
  val sha1 = Regex("<checksum type=\"sha1\">([0-9a-fA-F]{40})</checksum>").find(complete)?.groupValues?.get(1) ?: return null
  // ...
  val digest = MessageDigest.getInstance("SHA-1")
  // ...
  check(actual.equals(archive.sha1, ignoreCase = true)) { "Checksum mismatch for ${archive.file}. Nothing was installed." }
  ```
- **Impacto real:** baixo: SHA-1 é fraco contra colisão, mas aqui é segunda camada — o listing e o zip vêm por TLS de `dl.google.com`, e a extração ainda valida `android.jar` (>1 MB), `framework.aidl` e `source.properties` com o `ApiLevel` esperado. Um atacante precisaria quebrar TLS **e** forjar um SHA-1.
- **Direção de correção:** preferir SHA-256 quando o `repository2-3.xml` o publicar (o esquema tem `<checksum type="sha256">` em versões recentes do listing); manter SHA-1 só como fallback documentado.

### F12 — BAIXA — `maskApiKey()` é dead code; o comentário que a apresenta como garantia está errado

- **Arquivo:** `core/providers/ProviderConfig.kt` (~14–16, ~84–87) — **CONFIRMADA**
- **Evidência:**
  ```kotlin
  // ProviderConfig.kt:16
  // * - [maskApiKey] is the only way a key may appear in UI/logs.
  fun maskApiKey(key: String): String {
      if (key.length <= 8) return "••••••••"
      return "••••••••" + key.takeLast(4)
  }
  // grep por "maskApiKey" em app/src/main: SÓ a definição e o comentário. Nenhuma chamada.
  ```
- **Impacto real:** nenhum direto — na prática a chave nunca aparece na UI (a lista mostra só "chave guardada"/"sem chave", `SettingsScreen.kt`, e o campo usa `PasswordVisualTransformation`). O problema é de confiança no código: um comentário de segurança afirma uma garantia que não é exercida por nenhum caminho de código. É o tipo de deriva doc/código que faz uma auditoria futura confiar no lugar errado.
- **Direção de correção:** ou usar `maskApiKey()` onde a chave puder aparecer (ex.: mensagens de erro futuras), ou remover a função e corrigir o comentário para "a chave nunca aparece em UI/logs".

### F13 — BAIXA — `ProviderConfigStore.loadConfigs()`: um único item corrompido descarta TODAS as configurações

- **Arquivo:** `core/storage/ProviderConfigStore.kt` (`loadConfigs()`, ~15–32) — **CONFIRMADA**
- **Evidência:**
  ```kotlin
  return runCatching {
      val array = JSONArray(raw)
      (0 until array.length()).mapNotNull { i ->
          val obj = array.getJSONObject(i)
          ProviderConfig(
              id = obj.optString("id"),
              kind = ProviderKind.valueOf(obj.optString("kind", ...)),  // lança se kind inválido
              ...
          )
      }
  }.getOrDefault(emptyList())   // qualquer exceção num item -> lista inteira vira emptyList()
  ```
- **Impacto real:** baixo (robustez, não segurança): uma única entrada corrompida/adulterada no JSON de `nexcode_provider_configs` faz o app "esquecer" todos os provedores (e `loadActiveId()` continua apontando para um id inexistente). `saveConfigs()` posterior pode ainda sobrescrever o JSON corrompido, tornando a perda permanente. Não há perda de chave (o vault é separado), mas há perda de configuração.
- **Direção de correção:** parse por item com `runCatching` individual dentro do `mapNotNull` (descartar só o item ruim e registrar), e validar `kind` com `runCatching { valueOf }` + fallback explícito.

### F14 — BAIXA — `ShizukuProvider` exportado sem proteção por permissão no manifest; segurança delegada à biblioteca

- **Arquivo:** `app/src/main/AndroidManifest.xml` (~26–31) — **SUSPEITA** (depende do código da biblioteca `dev.rikka.shizuku:provider:13.1.5`, não inspecionado aqui)
- **Evidência:**
  ```xml
  <provider
      android:name="rikka.shizuku.ShizukuProvider"
      android:authorities="${applicationId}.shizuku"
      android:enabled="true"
      android:exported="true"
      android:multiprocess="false" />
  ```
- **Impacto real:** `exported="true"` é o setup exigido pela documentação do Shizuku (o servidor Shizuku precisa alcançar o provider), e o comentário no manifest diz que nenhuma ação privilegiada roda sem gesto do usuário. Mas não há `android:permission` nem `android:readPermission` no componente: qualquer app no aparelho pode resolver/chamar o provider, e a proteção depende inteiramente das checagens internas da classe `ShizukuProvider` da biblioteca (que não está nesta árvore — é um AAR). Se a biblioteca confiar só no chamador ser o app Shizuku e essa checagem tiver brecha, o provider vira porta de entrada.
- **Direção de correção:** inspecionar o AAR `dev.rikka.shizuku:provider:13.1.5` (descompilar `ShizukuProvider`) e confirmar como ele autentica o chamador; se a checagem for só `callingPackage == "moe.shizuku.privileged.api"`, avaliar se basta e documentar. Não mudar o manifest sem confirmar o contrato da biblioteca.

### F15 — BAIXA — Validação da URL usa `java.net.URI`, mas a conexão usa `java.net.URL`; `openConnection()` aceita `http` sem re-checar

- **Arquivo:** `core/providers/ProviderConfig.kt` (`validate()`, ~36–56) + `core/ai/HttpAiProvider.kt` (`openConnection()`, ~59–73) — **CONFIRMADA** (fragilidade de camadas; nenhum bypass concreto encontrado)
- **Evidência:**
  ```kotlin
  // ProviderConfig.kt — validate():
  val endpoint = runCatching { URI(baseUrl) }.getOrNull()   // java.net.URI
  // HttpAiProvider.kt — openConnection():
  val parsed = URL(url)                                       // java.net.URL (!!)
  require(parsed.protocol.equals("https", ignoreCase = true) || parsed.protocol.equals("http", ignoreCase = true)) {
      "Protocolo de rede não suportado pelo provedor."
  }
  ```
  `URI` e `URL` têm parsers diferentes (tratamento de backslash, `@`, caracteres de controle, normalização). `validate()` é chamado em `stream()` antes de qualquer conexão, então no grafo de chamadas atual o `http` não-localhost nunca chega ao `openConnection()` — mas a invariante vive só no chamador: qualquer futuro chamador de `openConnection()` (ou de `stream*` sem `validate()`) herda um método que aceita `http://` para qualquer host e confia num parse diferente do validador.
- **Impacto real:** baixo hoje; é dívida de defesa em profundidade, não vulnerabilidade demonstrada. Nenhum bypass concreto foi encontrado nas entradas testadas mentalmente (`@` em path, fragmento, `userInfo`, porta 0, `localhost.` com ponto final — todos rejeitados pelo `validate()`).
- **Direção de correção:** validar dentro de `openConnection()` com o mesmo `URI` (rejeitar `http` não-localhost e qualquer `userInfo`/query/fragment), ou construir a `URL` a partir do `URI` já validado (`endpoint.toURL()`), eliminando o segundo parser.

### F16 — BAIXA (robustez) — `parseResult()` do Shizuku assume formato rígido da resposta do serviço

- **Arquivo:** `feature/shizuku/NexcodeShizukuManager.kt` (`parseResult()`, ~207–212) — **CONFIRMADA**
- **Evidência:**
  ```kotlin
  private fun parseResult(raw: String): PrivilegedResult {
      val lines = raw.lines()
      val exit = lines.firstOrNull { it.startsWith("exit=") }?.removePrefix("exit=")?.toIntOrNull() ?: -1
      val timedOut = lines.firstOrNull { it.startsWith("timeout=") }?.removePrefix("timeout=") == "1"
      val output = lines.drop(2).joinToString("\n")   // assume exit/timeout nas 2 primeiras linhas
      return PrivilegedResult(exit, timedOut, output)
  }
  ```
- **Impacto real:** baixo: o serviço monta a resposta como `"exit=..\ntimeout=..\n<stdout>\n---STDERR---\n<stderr>"` (`NexcodeUserService.executeTracked()`), então `drop(2)` funciona hoje — mas se a saída do comando contiver linhas `exit=`/`timeout=` antes do fim, o parse pega a primeira ocorrência (a do stdout, não a do cabeçalho), e `drop(2)` não é posicional. É parsing frágil de um protocolo interno sem delimitador.
- **Direção de correção:** parse posicional (`lines[0]`/`lines[1]` com validação de prefixo) ou protocolo com delimitador inequívoco; teste unitário com stdout contendo `exit=0`.

## 3. Verificado e correto (não é achado)

1. **Network security config** (`res/xml/network_security_config.xml`): `base-config cleartextTrafficPermitted="false"`; única exceção é `localhost` sem subdomínios. Sem `<trust-anchors>` — CAs instaladas pelo usuário **não** são confiáveis. Sem `debug-overrides`. Coerente com `ProviderConfig.validate()`, que só admite `http` para `localhost` exato.
2. **Sem redirects com credencial no provedor de IA:** `HttpAiProvider.openConnection()` fixa `instanceFollowRedirects = false`; um 3xx vira erro com corpo limitado e redigido. A chave nunca viaja em query/body — `Authorization: Bearer` (OpenAI/Ollama-v1) ou `x-api-key` (Anthropic).
3. **Sem retry com credenciais** e sem reenvio: nenhuma lógica de retry em nenhum cliente HTTP.
4. **Downloads com verificação:** Termux `.deb` — SHA-256 do índice verificado antes da extração, nome/versão/filename validados por regex, limites de tamanho (32 MiB índice, 256 MiB pacote, 2 GiB expandido), extração com contenção de path/symlink e sem execução de maintainer scripts (`DebArchiveInstaller.kt`, verificado integralmente). Android SDK — listing com teto de 16 MiB, redirect final obrigatoriamente `https`, SHA-1 + checagens pós-extração (`android.jar`, `framework.aidl`, `ApiLevel`).
5. **Validação da URL do provedor** (`ProviderConfig.validate()`): rejeita `userInfo`, query, fragment, whitespace, porta fora de 1–65535, host vazio e `http` não-localhost; testada em `ProviderConfigTest.kt` (credencial embutida, query, `http://example.com`, `http://localhost` OK).
6. **Vault de chaves** (`KeystoreProviderKeyVault.kt`): AES-256-GCM via Android Keystore, IV aleatório de 12 bytes, tag de 128 bits, AAD = `keyRef`, `keyRef` validado por regex, ciphertext em `SharedPreferences` privada como Base64(iv+ciphertext), chave crua nunca logada nem persistida. `deleteProvider()` apaga o ciphertext junto com o config.
7. **Manifest — superfície mínima:** única permissão é `INTERNET`. Sem permissões perigosas, sem `MANAGE_EXTERNAL_STORAGE`, sem `FileProvider`, sem receivers/services exportados próprios, sem deep links, sem intent-filters além de `MAIN`/`LAUNCHER`. `MainActivity` não lê `Intent` nenhum (não consome extras nem `data`). `allowBackup="false"`. Nenhuma permissão customizada — e nenhuma era necessária.
8. **WebView de preview — contenção forte** (`HtmlLivePreview.kt`): `allowFileAccess=false`, `allowContentAccess=false`, `allowFileAccessFromFileURLs=false`, `allowUniversalAccessFromFileURLs=false`, `mixedContentMode=MIXED_CONTENT_NEVER_ALLOW`, `safeBrowsingEnabled=true`, `javaScriptCanOpenWindowsAutomatically=false`, `setSupportMultipleWindows(false)`, sem `addJavascriptInterface`. `shouldOverrideUrlLoading` bloqueia toda navegação; `shouldInterceptRequest` só serve `https://preview.invalid` a partir de staging canônico com checagem `startsWith(root)` — traversal testado pelo desenho (decode `%2F`, `..`, `+`). CSP injetada (`default-src 'none'`, `frame-src 'none'`, `object-src 'none'`, `form-action 'none'`, `base-uri 'none'`, `connect-src https://preview.invalid`). `previewBaseUrl()` descarta `..`/`.` e codifica segmentos. `consoleLines` limitado a 100. `WebView.destroy()` no `DisposableEffect`.
9. **Redação de segredos no caminho de ida e volta da IA:** prompt enviado e resposta recebida passam por `SecretRedactor.redact()` (prefixos de OpenAI/Anthropic/Groq/OpenRouter/Google/GitHub/Stripe/JWT/`Bearer`/`Basic`/userinfo em URL, e atribuições `NOME=valor` com palavras de credencial). Corpos de erro HTTP são redigidos e limitados a 400 chars antes de chegar à UI. `testProvider()` redige a resposta antes de exibir.
10. **Limites no caminho de saída:** contexto do chat limitado a 12 000 chars e N abas (`MAX_AI_CONTEXT_CHARS`); contexto do agente a 44 000 + repo map 4 000; `providerContext()` redige rótulos e conteúdo.
11. **Shizuku — o lado do app é honesto sobre seus limites:** `NexcodeShizukuManager.runPrivileged()` exige executável absoluto, workspace root obrigatório, cwd dentro do workspace, env restrito a 5 chaves (`LANG`, `LC_ALL`, `LC_CTYPE`, `TERM`, `COLORTERM`) com nome validado por regex; saída redigida; revogação/morte do Binder leva a `REVOKED` e derruba a referência (sem retry silencioso). `ShellPolicy` documenta explicitamente que é preflight best-effort, não sandbox — e o `SECURITY_MODEL.md` do repo diz o mesmo.
12. **Timeouts e cancelamento:** IA 30 s connect / 120 s read, checagem de cancelamento da coroutine entre chunks, `disconnect()` em `finally`; SDK 20 s/60 s; Termux 15 s/30 s.
13. **Dependências:** nenhuma lib de rede de terceiros (sem OkHttp); Shizuku 13.1.5 e `org.tukaani:xz:1.10` são as únicas dependências além de Compose/Activity/Lifecycle. `targetSdk 36` / `minSdk 26`.

## 4. Notas de escopo e o que NÃO foi verificado aqui

- **Não testado em aparelho:** comportamento real do `ShizukuProvider` exportado (F14), URLs efetivamente acessadas pelo `proot-distro` (F4), e se o Binder do serviço pode ser obtido por outro app (F5). Tudo marcado **SUSPEITA** onde aplicável.
- **Fora deste relatório (outros auditores):** segurança de arquivos/workspace (SAF, `WorkspaceFileRules`), execução de comandos no terminal local, `AndroidOnDeviceBuildEngine`/Gradle, e o conteúdo dos testes unitários em geral — exceto onde cruzam com rede/IA (citado acima).
- **Falso positivo descartado:** `TermuxPackageInstaller.openHttps()` checa `connection.url.protocol == "https"` depois de exigir 2xx com redirects desligados — redundante, mas inofensivo, não é achado. `AndroidSdk.fetchText/download` seguem redirects mas verificam o protocolo final — correto.
- **Observação (não é achado):** `http://127.0.0.1` e `http://[::1]` são rejeitados por `validate()` (só `localhost` literal passa) e bloqueados pelo network security config — comportamento conservador e consistente entre as duas camadas.

## 5. Resumo

| # | Severidade | Achado | Status |
|---|---|---|---|
| F1 | **ALTA** | Editar provedor sem redigitar a chave descarta `keyRef` e orfana ciphertext | CONFIRMADA |
| F2 | MÉDIA | Resposta SSE sem limite de tamanho/deadline total (OOM/slow-drip) + redação O(n²) | CONFIRMADA |
| F3 | MÉDIA | Endpoint customizado sem aviso: chave + workspace para host arbitrário | CONFIRMADA |
| F4 | MÉDIA | Rootfs OCI sem verificação independente de hash (proot-distro) | CONFIRMADA / SUSPEITA (registro exato) |
| F5 | MÉDIA | Binder Shizuku com superfície morta e sem verificação de chamador; `ShellPolicy` só no app | CONFIRMADA / SUSPEITA (explorabilidade) |
| F6 | MÉDIA | `requireRoot()` UID 0 vs. serviço UID 2000; `exec` contorna a "fronteira root" | CONFIRMADA |
| F7 | BAIXA | Sem certificate pinning nos provedores | CONFIRMADA |
| F8 | BAIXA | Mensagem do usuário persistida em claro; console do preview sem redação | CONFIRMADA |
| F9 | BAIXA | WebView compartilha origem `preview.invalid` entre projetos (DOM storage/IndexedDB) | CONFIRMADA |
| F10 | BAIXA | Fallback legado sem AAD permite confusão cross-provider de ciphertexts 0.9.3 | CONFIRMADA |
| F11 | BAIXA | SHA-1 na verificação do platform zip do Android SDK | CONFIRMADA |
| F12 | BAIXA | `maskApiKey()` é dead code; comentário de garantia incorreto | CONFIRMADA |
| F13 | BAIXA | Um item corrompido em `loadConfigs()` descarta todos os provedores | CONFIRMADA |
| F14 | BAIXA | `ShizukuProvider` exportado sem permissão; depende de checks da lib | SUSPEITA (inspecionar AAR) |
| F15 | BAIXA | Parser `URI` (validação) vs `URL` (conexão); `openConnection()` aceita `http` | CONFIRMADA |
| F16 | BAIXA | `parseResult()` assume formato rígido do protocolo interno | CONFIRMADA |

**Impressão geral:** a camada de rede/IA é a parte mais bem cuidada da árvore — TLS padrão sem atalhos, cleartext proibido exceto `localhost`, redirects desligados no caminho da chave, vault AES-GCM com AAD, WebView de preview fortemente contido, e os downloads de Termux/SDK com verificação de hash. Os problemas são de acabamento e de modelo, não de negligência grosseira: um bug funcional grave e silencioso no ciclo de vida da chave (F1), três fronteiras de confiança que existem no papel mas não de ponta a ponta (F2/F3/F5/F6), uma cadeia de suprimento sem verificação (F4), e uma série de inconsistências pequenas (F8–F16) típicas de vibe coding — cada uma inofensiva sozinha, mas que juntas mostram que as proteções foram escritas camada por camada sem um teste que atravessasse todas elas.
