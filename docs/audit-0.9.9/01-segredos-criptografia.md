# Auditoria 0.9.9 — 01 · Segredos, credenciais e criptografia

- **Árvore auditada:** `~/workspace/nexcode-studio-0.9.9/` (extraída do ZIP 0.9.3.1, 157 arquivos)
- **Etapa:** 1 — auditoria, **somente leitura**. Nenhum arquivo-fonte foi modificado.
- **Data:** 2026-12-09
- **Escopo:** armazenamento de credenciais/API keys/tokens; Android Keystore; logs/erros/clipboard/cache/temporários; strings hardcoded; backup; sessões; WebView de preview; downloads (SDK/.deb); cobertura de testes do redator.
- **Método:** leitura integral dos arquivos-chave + rastreamento de chamadas/fluxos (quem produz, quem transporta, quem persiste e quem exibe cada segredo), não apenas grep. Verificado com `grep -rn` sobre `app/src/main` e `app/src/test`: 0 ocorrências de `Log.*`/`println`/`printStackTrace` no código principal; 0 usos de `ClipboardManager`; 0 `MODE_WORLD_*`; todos os `SharedPreferences` são `MODE_PRIVATE`.

## Resumo executivo

A arquitetura de segredos é **sólida no núcleo**: chave AES-256-GCM gerada dentro do Android Keystore, IV aleatório, AAD vinculado ao `keyRef`, ciphertext em `SharedPreferences` privado, `allowBackup=false`, cleartext proibido exceto `localhost`, e `SecretRedactor` aplicado em quase todos os caminhos que levam dados ao provedor ou à tela. **Não há segredo hardcoded, não há log de chave, não há vazamento de chave para a rede.**

Os problemas são de **borda e de consistência**, não do cofre em si. O mais grave é um bug funcional com consequência de segurança: **editar um provedor sem redigitar a chave apaga a referência (`keyRef`) e orfana o ciphertext no vault** (F1, alta). Em seguida: **segredos colados pelo usuário no chat são persistidos em claro** no `SharedPreferences` de sessões (F2, média), e o **contexto do chat envia abas abertas de qualquer tipo** (incluindo `.env`) dependendo só de redação por padrões, enquanto o caminho do agente exclui esses arquivos por completo (F3, média). O restante são endurecimentos de baixa severidade.

| # | Achado | Severidade | Status |
|---|--------|------------|--------|
| F1 | Editar provedor sem redigitar a chave apaga o `keyRef` e orfana o segredo cifrado | **Alta** | CONFIRMADA |
| F2 | Prompt do usuário (com segredos colados) persistido em claro nas sessões de chat | Média | CONFIRMADA |
| F3 | `providerContext()` envia qualquer aba aberta ao provedor; sem exclusão de arquivos sensíveis | Média | CONFIRMADA |
| F4 | `error.message` de falhas de provedor exibido e persistido sem redação | Média | CONFIRMADA |
| F5 | Chave do Keystore sem autenticação de usuário e sem StrongBox | Baixa | CONFIRMADA |
| F6 | Fallback legado aceita ciphertext 0.9.3 sem AAD (transplante entre `keyRef`s) | Baixa | CONFIRMADA |
| F7 | `maskApiKey()` é código morto — nunca chamado | Baixa | CONFIRMADA |
| F8 | Sem `FLAG_SECURE` — tela com chave/chat/terminal capturável por screenshot | Baixa | CONFIRMADA |
| F9 | `spawnDetached` (Shizuku) sem chamador no app, com `logPath` não validado e saída crua em disco | Baixa | CONFIRMADA |
| F10 | Testes do `SecretRedactor` não cobrem nenhuma regra de prefixo de vendor | Baixa | CONFIRMADA |
| F11 | Verificação de integridade do SDK Android usa SHA-1 (o que o Google publica) | Baixa | CONFIRMADA |
| F12 | `http://localhost` permitido para kinds cloud — chave pode ir em claro para loopback | Baixa | CONFIRMADA |

---

## Achados

### F1 — Editar provedor sem redigitar a chave apaga o `keyRef` e orfana o segredo cifrado
- **Severidade:** Alta · **Status:** CONFIRMADA (código lido)
- **Arquivos:**
  - `app/src/main/java/com/x4r/nexcode/feature/settings/SettingsScreen.kt` — `ProviderSection`, linhas 393–397
  - `app/src/main/java/com/x4r/nexcode/ui/state/NexcodeViewModel.kt` — `saveProvider()`, linhas 1157–1175
- **Evidência:**
  ```kotlin
  // SettingsScreen.kt:393 — o config construído na edição SEMPRE tem keyRef = null
  val config = ProviderConfig(
      id = editingId ?: "prov-${kind.name.lowercase()}-${System.currentTimeMillis()}",
      ...
      keyRef = null
  )
  onSave(config, apiKey.ifBlank { null })
  ```
  ```kotlin
  // NexcodeViewModel.kt:1157 — quando apiKey está em branco, `updated` mantém keyRef = null
  fun saveProvider(config: ProviderConfig, apiKey: String?) {
      ...
      var updated = config
      if (!apiKey.isNullOrBlank()) {
          val keyRef = config.keyRef ?: "key-${config.id}"
          keyVault.put(keyRef, apiKey.trim())
          updated = config.copy(keyRef = keyRef)
      }
      val configs = ... + updated
      providerConfigStore.saveConfigs(configs, updated.id)
  ```
  O placeholder da UI promete o contrário (`SettingsScreen.kt:379`: `"Em branco = manter a chave atual"`).
- **Impacto real:** qualquer edição de um provedor (ex.: trocar o modelo) sem redigitar a chave **desconfigura o provedor silenciosamente** (`isConfigured` passa a `false` para kinds cloud, `ProviderConfig.kt:35`) e deixa o **ciphertext órfão** em `SharedPreferences` (`nexcode_provider_keys`) sem nenhum caminho de limpeza — `deleteProvider()` só apaga a chave cujo `keyRef` ainda está no config. O usuário acredita que a chave continua guardada; na prática, perdeu o acesso e o material cifrado fica retido indefinidamente.
- **Direção de correção:** em `saveProvider()`, quando `apiKey` está em branco, preservar o `keyRef` do config existente (`configs.firstOrNull { it.id == config.id }?.keyRef`); em `SettingsScreen`, propagar o `keyRef` atual no config de edição. Adicionar varredura/limpeza de entradas órfãs do vault (ou apagar o ciphertext órfão no momento em que o `keyRef` é descartado). Não implementar nesta etapa.

### F2 — Prompt do usuário (com segredos colados) persistido em claro nas sessões de chat
- **Severidade:** Média · **Status:** CONFIRMADA (código lido)
- **Arquivos:**
  - `app/src/main/java/com/x4r/nexcode/ui/state/NexcodeViewModel.kt` — `sendChatPrompt()`, linhas 429–436; `persistActiveSession()`, linhas 506–519
  - `app/src/main/java/com/x4r/nexcode/core/storage/SharedPreferencesChatSessionStore.kt` — `saveSession()`, linhas 36–56
- **Evidência:**
  ```kotlin
  // NexcodeViewModel.kt:432-436 — a mensagem do usuário entra CRUA no estado…
  update {
      copy(chatMessages = chatMessages + ChatMessage(MessageRole.USER, trimmed))
  }
  persistActiveSession()
  // …enquanto só a cópia enviada ao provedor é redigida (linha 462):
  prompt = SecretRedactor.redact(trimmed),
  ```
  ```kotlin
  // SharedPreferencesChatSessionStore.kt:49-52 — persistência sem nenhuma redação
  messages.put(JSONObject().apply {
      put("role", msg.role.name)
      put("content", msg.content)   // texto claro, até 200 mensagens por sessão
  })
  ```
- **Impacto real:** se o usuário colar uma API key, token ou senha no chat (comportamento comum ao pedir ajuda com um erro de autenticação), o segredo fica **em texto claro em disco** (`nexcode_chat_sessions`), visível também no histórico da UI. Mitigantes reais: `MODE_PRIVATE` + `allowBackup=false` (sem backup na nuvem/adb), então a exposição exige acesso ao aparelho com root, extração física ou outro app com UID privilegiado — não é vazamento remoto. Mesmo assim, a proteção é **assimétrica**: a cópia que sai para o provedor é redigida, a cópia que fica em casa não é. O mesmo padrão aparece no plano do agente: `AgentPlanner.planForGoal(trimmed, …)` guarda o objetivo **cru** (`NexcodeViewModel.kt:1336`; só a cópia enviada ao provedor é redigida, linha 1333) — esse fica só em memória/UI, sem persistência em disco.
- **Direção de correção:** aplicar `SecretRedactor.redact()` à mensagem do usuário **antes** de inseri-la em `chatMessages`/persistir (aceitando que o usuário veja a versão redigida), ou persistir a versão redigida e manter a crua só em memória volátil; idem para o `goal` do plano do agente. Avisar o usuário quando uma redação ocorrer.

### F3 — `providerContext()` envia qualquer aba aberta ao provedor; sem exclusão de arquivos sensíveis
- **Severidade:** Média · **Status:** CONFIRMADA (código lido)
- **Arquivos:**
  - `app/src/main/java/com/x4r/nexcode/ui/state/NexcodeViewModel.kt` — `providerContext()`, linhas 286–324
  - `app/src/main/java/com/x4r/nexcode/core/agent/AgentWorkspaceContext.kt` — `isSensitiveFile()`, linhas 58–76 (o contraste)
- **Evidência:**
  ```kotlin
  // NexcodeViewModel.kt:303-306 — TODAS as abas abertas (até MAX_AI_CONTEXT_TABS), sem filtro por tipo
  state.tabs.asReversed().take(MAX_AI_CONTEXT_TABS).forEach { tab ->
      val path = tabRelativePaths[tab.documentId] ?: tab.name
      add("Arquivo aberto$activeMarker: $path (...)", tab.content)
  }
  ```
  A única proteção é a redação por padrões dentro de `add()` (`SecretRedactor.redact(content)`, linhas 292–294). O caminho do agente, em contraste, **exclui por completo** `.env*`, `.pem/.key/.p12/.jks`, `.ssh/`, `credentials.json`, `service-account.json`, `google-services.json`, etc. antes de qualquer envio (`AgentWorkspaceContext.kt:58-76, 90-96`).
- **Impacto real:** um `.env`, `local.properties` ou arquivo de chave aberto no editor vai para o provedor de nuvem (OpenAI/Anthropic/Groq) com apenas a redação heurística como defesa. Ela cobre bem os formatos conhecidos (`sk-…`, `gsk_…`, `KEY=valor`, JWT, PEM), mas **não detecta** segredos com nomes fora do dicionário (`X=7f3a9c…`, tokens hex sem prefixo, chaves em formatos proprietários) — limitação admitida pelo próprio `SecretRedactor` ("Match on a vendor prefix or a credential-ish name, never on entropy"). Inconsistência entre os dois caminhos de envio ao provedor: o chat é menos protegido que o agente.
- **Direção de correção:** reutilizar `AgentWorkspaceContext.isSensitiveFile()` em `providerContext()` para excluir arquivos sensíveis (ou, no mínimo, marcá-los como não-enviáveis com aviso), igual ao caminho do agente. Manter a redação por padrões como segunda camada.

### F4 — `error.message` de falhas de provedor exibido e persistido sem redação
- **Severidade:** Média · **Status:** CONFIRMADA (código lido)
- **Arquivos:**
  - `app/src/main/java/com/x4r/nexcode/ui/state/NexcodeViewModel.kt` — `sendChatPrompt()` catch, linhas 487–491; `testProvider()` catch, linhas 1211–1213
- **Evidência:**
  ```kotlin
  // NexcodeViewModel.kt:488-490 — mensagem de erro CRUA vai para o chat E para errorMessage…
  if (index == assistantIndex) message.copy(content = "(Falha ao chamar ${provider.displayName}: ${error.message ?: "erro desconhecido"})")
  ...
  errorMessage = "Falha ao chamar ${provider.displayName}: ${error.message ?: "erro desconhecido"}"
  // …e o finally chama persistActiveSession(), gravando-a no SharedPreferences de sessões.
  ```
- **Impacto real:** `HttpAiProvider` redige os corpos de erro que ele mesmo constrói (`HttpAiProvider.kt:159, 198`, máx. 400 chars), mas exceções de rede/IO fora desse caminho (`UnknownHostException`, `SSLException`, `IOException` de escrita, erros de proxy) chegam com `message` cru. Hoje nenhuma delas carrega a chave (a URL base é validada sem `userinfo`, `ProviderConfig.kt:44-51`), mas o caminho é **frágil por construção**: um proxy/middleware que ecoe o cabeçalho `Authorization` numa mensagem de erro, ou uma mudança futura no `HttpAiProvider`, vazaria a chave para a tela e para o disco sem nenhuma barreira. Defesa em profundidade ausente no último salto.
- **Direção de correção:** envolver com `SecretRedactor.redact(error.message ?: "…")` nos dois `catch` (chat e `testProvider`), e idealmente centralizar a formatação de erro de provedor num único ponto que sempre redige.

### F5 — Chave do Keystore sem autenticação de usuário e sem StrongBox
- **Severidade:** Baixa · **Status:** CONFIRMADA (código lido)
- **Arquivo:** `app/src/main/java/com/x4r/nexcode/core/storage/KeystoreProviderKeyVault.kt` — `getOrCreateKey()`, linhas 81–104
- **Evidência:**
  ```kotlin
  val spec = android.security.keystore.KeyGenParameterSpec.Builder(
      KEY_ALIAS, PURPOSE_ENCRYPT or PURPOSE_DECRYPT)
      .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
      .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
      .setKeySize(256)
      .build()
  // Ausentes: .setUserAuthenticationRequired(true),
  // .setIsStrongBoxBacked(true), .setInvalidatedByBiometricEnrollment(true)
  ```
- **Impacto real:** qualquer código executando com o UID do app (ou com acesso ao processo) descriptografa as chaves sem biometria/PIN; em aparelhos sem StrongBox a chave vive no TEE (bom), mas não há exigência de hardware dedicado. Para chave de API de uso em background, esse é o trade-off padrão do Android — **não é bug**, é decisão de desenho não documentada. O risco concreto é baixo: o atacante já precisa ter comprometido o processo do app.
- **Direção de correção:** documentar a decisão; se um dia houver "modo paranoico", oferecer `setUserAuthenticationRequired(true)` com `setUserAuthenticationParameters(timeout)` para operações de leitura da chave (com custo de UX) e `setIsStrongBoxBacked(true)` com fallback quando indisponível.

### F6 — Fallback legado aceita ciphertext 0.9.3 sem AAD (transplante entre `keyRef`s)
- **Severidade:** Baixa · **Status:** CONFIRMADA (código lido)
- **Arquivo:** `app/src/main/java/com/x4r/nexcode/core/storage/KeystoreProviderKeyVault.kt` — `get()`, linhas 72–83
- **Evidência:**
  ```kotlin
  // Migrate ciphertext written by 0.9.3 (which did not bind the provider
  // reference as GCM AAD) without making existing saved API keys unusable.
  val legacy = runCatching {
      val cipher = Cipher.getInstance(TRANSFORMATION)
      cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
      String(cipher.doFinal(ciphertext), Charsets.UTF_8)   // sem updateAAD()
  }.getOrNull() ?: return null
  if (legacy.isNotBlank()) runCatching { put(keyRef, legacy) }  // re-cifra com AAD
  ```
- **Impacto real:** o AAD existe para vincular cada ciphertext ao seu `keyRef` (impedir que o ciphertext do provedor A seja apresentado como sendo do provedor B). O fallback aceita ciphertext antigo **sem** essa vinculação — um ciphertext legado transplantado entre `keyRef`s descriptografa. A janela é curta (o primeiro `get()` bem-sucedido re-cifra com AAD) e exige escrita no `SharedPreferences` privado do app, então o risco prático é mínimo. É uma migração legítima, mas sem data de expiração.
- **Direção de correção:** após um período de migração (ex.: 0.9.9), remover o fallback e invalidar ciphertexts legados restantes, pedindo que o usuário redigite a chave.

### F7 — `maskApiKey()` é código morto — nunca chamado
- **Severidade:** Baixa · **Status:** CONFIRMADA (grep em `app/src/main`)
- **Arquivo:** `app/src/main/java/com/x4r/nexcode/core/providers/ProviderConfig.kt`, linhas 14–16 e 84–87
- **Evidência:** o comentário de segurança afirma `"[maskApiKey] is the only way a key may appear in UI/logs"`, mas a função (que mostraria só os últimos 4 caracteres) **não tem nenhum chamador** — a UI nunca exibe a chave nem mascarada (mostra só `"chave guardada"`, `SettingsScreen.kt:330`). A alegação é vácua: nada impede que um futuro chamador exiba a chave crua, porque o "único caminho" não é imposto.
- **Impacto real:** nenhum vazamento hoje; é dívida de documentação/higiene que enfraquece a garantia declarada.
- **Direção de correção:** usar `maskApiKey()` onde algum dia a chave precisar aparecer (ou removê-la e ajustar o comentário para "a chave nunca aparece em UI/logs").

### F8 — Sem `FLAG_SECURE` — tela com chave/chat/terminal capturável por screenshot
- **Severidade:** Baixa · **Status:** CONFIRMADA (grep: 0 ocorrências em `app/src/main`)
- **Arquivo:** `app/src/main/java/com/x4r/nexcode/MainActivity.kt`, linhas 11–23 (`onCreate` sem flags de janela)
- **Impacto real:** capturas de tela e gravação de tela do sistema podem registrar o campo de chave (mitigado: `PasswordVisualTransformation` + `KeyboardType.Password`, `SettingsScreen.kt:380-381`), o chat (que pode conter segredos colados — ver F2) e o terminal (que pode exibir `env`, `cat .env`, etc.). Em aparelhos com apps de screenshot/gravação ou durante compartilhamento de tela, é exposição real, embora de baixo volume.
- **Direção de correção:** `window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, …)` na `MainActivity` (ou ao menos enquanto a tela de configurações estiver visível).

### F9 — `spawnDetached` (Shizuku) sem chamador no app, com `logPath` não validado e saída crua em disco
- **Severidade:** Baixa · **Status:** CONFIRMADA (código lido)
- **Arquivos:**
  - `app/src/main/java/com/x4r/nexcode/INexcodeService.kt`, linha 53 (declaração no Binder)
  - `app/src/main/java/com/x4r/nexcode/feature/shizuku/NexcodeUserService.kt` — `spawnDetached()`, linhas 79–127
- **Evidência:**
  ```kotlin
  // NexcodeUserService.kt:109-114 — logPath arbitrário, sem validação de raiz/destino
  val log = File(logPath)
  log.parentFile?.mkdirs()
  log.createNewFile()
  ...
  pb.redirectOutput(ProcessBuilder.Redirect.appendTo(log))
  pb.redirectErrorStream(true)
  ```
  Nenhum chamador em `app/src/main` (só a declaração e o `Stub`/`Proxy` do Binder). Em contraste, `exec()`/`execRegistered()` devolvem a saída em memória e `NexcodeShizukuManager.runPrivileged()` a redige (`NexcodeShizukuManager.kt:201`).
- **Impacto real:** superfície privilegiada (o serviço roda com UID shell via Shizuku) sem uso no app: se algum dia for chamada, grava **stdout/stderr crus e sem redação** num caminho escolhido pelo chamador — incluindo fora do diretório privado do app, sem checagem de symlink/traversal. Alcance prático hoje é limitado (só o próprio app vincula o serviço via Shizuku), por isso baixa.
- **Direção de correção:** remover `spawnDetached` da interface `INexcodeService` se não houver uso planejado; se houver, validar `logPath` contra um diretório privado do app (sem symlinks, sem `..`) e redigir o conteúdo ao ler (ou não persistir saída crua).

### F10 — Testes do `SecretRedactor` não cobrem nenhuma regra de prefixo de vendor
- **Severidade:** Baixa · **Status:** CONFIRMADA (código lido)
- **Arquivo:** `app/src/test/java/com/x4r/nexcode/core/tools/SecretRedactorTest.kt` (40 linhas, 4 testes)
- **Evidência:** os 4 testes cobrem apenas `ASSIGNMENT`/`SHORT_CREDENTIAL_ASSIGNMENT`/`PASSWORD` por nome de variável (`API_KEY=…`, `DB_PASSWORD="…"`, JSON). **Nenhum teste** cobre as regras que protegem as chaves reais dos provedores suportados: `sk-…`, `sk-proj-…`, `sk-ant-…`, `gsk_…` (Groq — o default, `ProviderConfig.kt:45`), JWT (`eyJ…`), `Bearer`, PEM, URL com `userinfo`, `x-api-key`.
- **Impacto real:** uma regressão numa dessas regexes (ex.: a que fez o `sk-` antigo "errar todos os hyphenated", comentário em `SecretRedactor.kt:24-26`) passaria silenciosamente nos testes e vazaria chaves para o provedor/tela. É o teste que guarda o mecanismo que guarda as chaves.
- **Direção de correção:** um teste por família de regra (prefixo OpenAI/Anthropic/Groq, JWT, Bearer, PEM, userinfo em URL, e um negativo por família para não engolir SHAs/base64 legítimos, conforme a filosofia documentada no arquivo).

### F11 — Verificação de integridade do SDK Android usa SHA-1
- **Severidade:** Baixa · **Status:** CONFIRMADA (código lido)
- **Arquivo:** `app/src/main/java/com/x4r/nexcode/core/env/AndroidSdk.kt`, linha 129
- **Evidência:** `val digest = MessageDigest.getInstance("SHA-1")` no `download()`; o checksum vem do listing do repositório do Google (`https://dl.google.com/android/repository/`, `AndroidSdk.kt:20`), que publica SHA-1. O download é HTTPS com checagem de redirect para HTTPS (`fetchText`, linhas 89–99; `download`, linhas 116–124) e checagem de `Content-Length`.
- **Impacto real:** baixo. SHA-1 é fraco para colisão, mas a verificação aqui é de integridade contra corrupção/ataque de rede, e o transporte é TLS para o repositório oficial — um atacante precisaria quebrar o TLS ou comprometer o repositório do Google, e ainda produzir colisão de pré-imagem (~2^160). Não é escolha do app, é o que o upstream publica.
- **Direção de correção:** documentar; preferir SHA-256 se o Google passar a publicá-lo no listing; manter o `.deb` já verificado por SHA-256 como referência (`TermuxPackageInstaller.kt:73-80`).

### F12 — `http://localhost` permitido para kinds cloud — chave pode ir em claro para loopback
- **Severidade:** Baixa · **Status:** CONFIRMADA (código lido)
- **Arquivos:**
  - `app/src/main/java/com/x4r/nexcode/core/providers/ProviderConfig.kt` — `validate()`, linhas 53–55
  - `app/src/main/java/com/x4r/nexcode/core/ai/HttpAiProvider.kt` — `openConnection()`, linhas 60–65
- **Evidência:**
  ```kotlin
  // ProviderConfig.kt:53 — a exceção de HTTP é por host, não por kind
  if (endpoint.scheme.equals("http", ignoreCase = true) && !endpoint.host.equals("localhost", ignoreCase = true)) {
      return "Conexões HTTP sem TLS são permitidas somente para o Ollama local em localhost."
  }
  ```
  Um provedor `OPENAI`/`OPENAI_COMPATIBLE` apontado para `http://localhost:PORTA` passa na validação e `HttpAiProvider` envia `Authorization: Bearer <chave>` em claro para o loopback.
- **Impacto real:** baixo — loopback não sai do aparelho; o atacante precisaria de um processo local escutando na porta (ou de DNS/roteamento local comprometido). Mas a mensagem de erro diz "somente para o Ollama local", enquanto a regra permite para qualquer kind.
- **Direção de correção:** restringir a exceção de HTTP a `ProviderKind.OLLAMA` (ou avisar explicitamente quando um kind cloud usar HTTP), alinhando regra e mensagem.

---

## O que foi verificado e está correto

### Cofre de chaves (Keystore)
- **AES-256-GCM** com chave **gerada dentro do Android Keystore** (`KeyGenerator.getInstance("AES", "AndroidKeyStore")`, `KeystoreProviderKeyVault.kt:87-103`); a chave nunca sai do Keystore e nunca é escrita em disco.
- **IV aleatório** por cifragem (`cipher.iv` após `init`, linha 33), 12 bytes, GCM tag de 128 bits, transformação `AES/GCM/NoPadding` — sem ECB, sem CBC, sem IV estático, sem chave hardcoded, sem derivação de senha.
- **AAD vincula o ciphertext ao `keyRef`** (`updateAAD(keyRef)`, linhas 34 e 58) — impede reuso de um ciphertext em outro provedor (ressalvado o fallback legado, F6).
- Armazenamento do ciphertext: `Base64(iv + ciphertext)` em `SharedPreferences` `MODE_PRIVATE` (`nexcode_provider_keys`); `put()` usa `commit()` síncrono com checagem de sucesso; `delete()` remove a entrada.
- `keyRef` validado por regex (`^[A-Za-z0-9._-]{1,128}$`, linha 79) antes de qualquer uso como chave de prefs.
- **Exclusão funciona:** `deleteProvider()` apaga a chave do vault junto com o config (`NexcodeViewModel.kt:1180-1182`).

### Validação de endpoint do provedor
- `ProviderConfig.validate()` (`ProviderConfig.kt:38-60`) rejeita: esquema diferente de http/https, host vazio, `userinfo` (credencial na URL), `query`, `fragment`, qualquer whitespace, porta fora de 1–65535; HTTP só para `localhost` exato (ressalvado F12).
- `saveProvider()` valida **antes** de salvar (`NexcodeViewModel.kt:1158-1162`).
- `HttpAiProvider.stream()` revalida antes de cada chamada (linha 46) — não há caminho de uso sem validação.
- **Sem redirects:** `instanceFollowRedirects = false` (`HttpAiProvider.kt:67`) — a chave nunca segue um 3xx para outro host. Timeouts definidos (30 s connect / 120 s read), `disconnect()` em `finally`.
- **Ollama nativo não recebe chave:** `Authorization` só é enviado no path `/v1` (`HttpAiProvider.kt:154`); no `/api/chat` local, nada é enviado.

### Redação de segredos — cobertura verificada
`SecretRedactor.redact()` é aplicado em **todos** os caminhos de ida ao provedor verificados:
- prompt do chat (`NexcodeViewModel.kt:462`) e chunks de streaming (redação cumulativa do buffer, linhas 467–472);
- contexto do chat — conteúdo das abas, labels, diagnósticos, repo map (`providerContext()`, linhas 292–294);
- contexto do agente — conteúdo dos arquivos, labels, repo map gerado e salvo (`AgentWorkspaceContext.kt:98`; `NexcodeViewModel.kt:1385, 1391, 1398`);
- resposta completa em `generate()` (`HttpAiProvider.kt:44`) e no teste de conexão (`NexcodeViewModel.kt:1208`);
- corpos de erro HTTP (`HttpAiProvider.kt:159, 198`, limitados a 400 chars);
- saída de comandos privilegiados Shizuku (`NexcodeShizukuManager.kt:201`).
- O agente **exclui arquivos sensíveis** do contexto por completo (`.env*`, `.pem/.key/.p12/.jks`, `.ssh/`, `credentials.json`, `service-account.json`, `google-services.json`, `.aws/credentials`, `.kube/config` etc. — `AgentWorkspaceContext.kt:58-76`) e marca arquivos redigidos como **somente-leitura e não-modificáveis** (`modifiablePaths` exclui o que foi redigido, linhas 100–108).
- O redator cobre: PEM, `sk-` (legacy + `proj`/`svcacct`/`admin`/`org`/`or-v1`), `sk-ant-`, Groq `gsk_`, xAI, Perplexity, Fireworks, Replicate, HF, Together, Tavily, Firecrawl, Jina, AWS `AKIA/ASIA`, Google `AIza`/`ya29.`, DigitalOcean, Supabase, GitHub/GitLab/npm/Docker/Notion/Linear, Stripe, SendGrid, Twilio, Slack, Telegram, JWT, `Bearer`, `Basic`, `userinfo` em URL e `NOME=valor` por palavra-credencial — com a filosofia documentada de não casar por entropia (não engole SHAs/base64 legítimos).

### Logs, clipboard, cache e temporários
- **Zero** `Log.*`, `println`, `printStackTrace`, `System.out/err` em `app/src/main` (verificado por grep). Não há caminho de log que possa vazar segredo porque não há log.
- **Zero** uso de `ClipboardManager` — nada é copiado para a área de transferência pelo app.
- **Transcripts de terminal só em memória** (`TerminalManager.kt:130-131`, `snapshotLines()` a partir do emulador); nada de terminal é persistido em disco.
- **Repo map só em memória** (`RepoMapCache.kt` — cache em campos, sem escrita em disco; `codeGraphRepoMap` vive no estado da UI).
- **Checkpoints** em `filesDir/checkpoints` (privado), com verificação SHA-256 e checagens anti-symlink em todos os componentes do caminho (`FileCheckpointStore.kt`).
- **APK temporário do inspector é apagado em todos os caminhos de saída** (`ApkInspector.kt:36, 93`).
- **Build/staging** em `filesDir`/`cacheDir` privados (`NexcodeViewModel.kt:1096-1099`); staging valida destino e rejeita symlinks (conforme `SECURITY_MODEL.md`).

### Backup e manifesto
- `android:allowBackup="false"` (`AndroidManifest.xml:6`) — `SharedPreferences` (incluindo ciphertexts do vault e sessões de chat) e `filesDir` **não entram** em auto-backup. Não há `backupRules` nem `fullBackupContent` que reabram a porta.
- `network_security_config.xml`: `cleartextTrafficPermitted="false"` na base; exceção só para `localhost` (`includeSubdomains="false"`). Sem `usesCleartextTraffic` no manifesto.
- Sem permissão de armazenamento amplo (`MANAGE_EXTERNAL_STORAGE` não pedida); workspace via SAF com URI persistida e checada.

### UI de chave
- Campo de chave com `PasswordVisualTransformation()` + `KeyboardType.Password` (`SettingsScreen.kt:380-381`); o valor é **limpo do estado** após salvar ou cancelar (linhas 400, 405); a lista mostra só `"chave guardada"`, nunca o valor (linha 330).
- Sem segredos hardcoded: `res/values/` contém só `styles.xml`; `BuildConfig` é usado só para `VERSION_NAME`; `.gitignore` cobre `.env`, `*.jks`, `*.keystore`, `*.p12`, `*.pfx`, `secrets.properties`, `keystore.properties`. Nenhuma chave/token/senha de teste em `app/src/main`.

### Rede e downloads
- **SDK Android:** HTTPS para `dl.google.com`, checagem de redirect para HTTPS, `Content-Length` conferido, ZIP apagado após extração (`AndroidSdk.kt:89-149`) — ressalvado SHA-1 (F11).
- **Pacotes .deb (Termux):** HTTPS sem redirect, **SHA-256 verificado contra o índice** antes de instalar (`TermuxPackageInstaller.kt:73-80`; `DebArchiveInstaller.kt:32-41`).
- **WebView de preview travada:** JS ligado (necessário ao preview) mas `allowFileAccess=false`, `allowContentAccess=false`, `allowFileAccessFromFileURLs=false`, `allowUniversalAccessFromFileURLs=false`, `mixedContentMode=NEVER_ALLOW`, Safe Browsing ligado, navegação bloqueada (`shouldOverrideUrlLoading → true`) e só `https://PREVIEW_HOST` é interceptado para servir assets staged — resto bloqueado (`HtmlLivePreview.kt:136-166`).
- **Release:** sem `buildTypes` com `debuggable=true` e sem `signingConfig` no Gradle; `docs/RELEASE.md:35-38` deixa a assinatura a cargo de mantenedor do projeto, proibindo keystore improvisado ou commitado.

### Sessões e tokens
- Não há token de sessão do app: a autenticação com provedores é por **API key estática** do usuário, sem expiração/revogação gerenciada pelo app (é o modelo dos provedores — OpenAI/Anthropic/Groq; a revogação acontece no painel do provedor). Não há refresh token, OAuth ou escopo a gerenciar — nada a auditar nesse eixo além da guarda da chave, coberta acima.
- Não há expiração/rotatividade da chave do Keystore (chave simétrica de envelope, sem expiração configurada) — aceitável; rotação só faria sentido com migração de ciphertexts.

---

## Inventário do que foi inspecionado

| Arquivo | O que foi verificado |
|---|---|
| `core/storage/KeystoreProviderKeyVault.kt` (107 linhas, integral) | Geração da chave, AES-GCM, IV, AAD, migração legada, validação de `keyRef` |
| `core/tools/SecretRedactor.kt` (165 linhas, integral) | Todas as regras, filosofia por prefixo/nome, limites |
| `core/ai/HttpAiProvider.kt` (212 linhas, integral) | Headers de auth, redirects, timeouts, redação de erro, Ollama |
| `core/ai/AiProvider.kt` (integral) | Contratos `AiProvider`/`StreamingAiProvider` |
| `core/providers/ProviderConfig.kt` (127 linhas, integral) | `validate()`, `maskApiKey()`, `isConfigured`, defaults de URL/modelo |
| `core/storage/ProviderConfigStore.kt` (integral) | Só metadados + `keyRef`; sem chave |
| `core/storage/SharedPreferencesChatSessionStore.kt` (integral) | Persistência de mensagens em claro (F2) |
| `core/storage/FileCheckpointStore.kt` (integral) | Snapshots em `filesDir`, anti-symlink, SHA-256 |
| `core/agent/AgentWorkspaceContext.kt` (integral) | `isSensitiveFile()`, redação, `modifiablePaths` |
| `core/repomap/RepoMapCache.kt` (integral) | Cache só em memória |
| `ui/state/NexcodeViewModel.kt` (parcial focado: 280–330, 429–520, 1157–1215, 1330–1440, 1860–1875) | `providerContext`, chat/streaming, `saveProvider`, agente, erros |
| `feature/settings/SettingsScreen.kt` (280–420) | Campo de chave, edição, `keyRef=null` (F1) |
| `feature/shizuku/NexcodeShizukuManager.kt` (120–230) | Redação de saída, allowlist de env |
| `feature/shizuku/NexcodeUserService.kt` (60–160, 331–400) | `spawnDetached`/`exec`, logs em disco |
| `INexcodeService.kt` (53, 144–150, 288–297) | Superfície Binder |
| `feature/terminal/TerminalManager.kt` (60–170) | Transcript em memória, sem persistência |
| `feature/editor/HtmlLivePreview.kt` (60–210) | Travas do WebView |
| `core/env/AndroidSdk.kt` (60–150) | Download HTTPS, SHA-1 |
| `core/env/TermuxPackageInstaller.kt` (70–85, 200–250) | HTTPS, SHA-256 de .deb |
| `core/env/DebArchiveInstaller.kt` (parcial) | Verificação SHA-256, checksums TAR/XZ |
| `MainActivity.kt` (integral) | Sem `FLAG_SECURE` (F8) |
| `AndroidManifest.xml` (integral) | `allowBackup=false`, networkSecurityConfig |
| `res/xml/network_security_config.xml` (integral) | Cleartext só localhost |
| `app/build.gradle.kts` (integral) | Sem `debuggable`, sem `signingConfig`, deps |
| `gradle.properties`, `settings.gradle.kts`, `.gitignore` | Sem segredos; gitignore cobre keystores/`.env` |
| `res/values/` | Só `styles.xml`; sem strings de segredo |
| `docs/SECURITY_MODEL.md`, `docs/RELEASE.md` (parcial) | Alegações confrontadas com o código |
| `app/src/test/.../SecretRedactorTest.kt` (integral) | Cobertura (F10) |
| Greps em `app/src/main` + `app/src/test` | `Log.*`/`println`/`printStackTrace` (0), `ClipboardManager` (0), `MODE_WORLD_*` (0), `Cipher`/`KeyStore` (só no vault), `HttpURLConnection` (3 usos, todos HTTPS/restritos), `maskApiKey` (0 chamadores), `spawnDetached` (0 chamadores no app), `FLAG_SECURE` (0), `http://` (só validação + `localhost`) |

### Fora do escopo desta etapa (não verificado aqui)
- `ShellPolicy` e contenção de comandos (outro auditor / outra etapa).
- Comportamento em aparelho (Keystore hardware-backed vs. software, StrongBox presente ou não, descriptografia após troca de lockscreen) — requer teste em dispositivo; marcado como SUSPEITA onde aplicável (nenhum achado depende disso).
- Eficácia real das regexes do `SecretRedactor` contra amostras adversariais — coberto por F10 como lacuna de teste; nenhuma regra foi considerada quebrada sem evidência.
- `PocketLinuxDistroInstaller`/`PocketLinuxRuntime`: sem URLs nem downloads no código lido (distros sem origem de rede aparente nesta árvore); integridade de imagem de distro não avaliada.
