> Historical pre-1.0.0 engineering report. This file documents the 0.9.9 development snapshot and is retained for traceability. It is not a current test report or a description of the 1.0.0 release.

# RELATÓRIO QA — NEXCODE Studio 0.9.9 (versionCode 14)

**Tipo de entrega:** correções cirúrgicas sobre a fonte anexada; não é release nem 1.0.0.  
**Arquivo de entrada:** `NEXCODE-Studio-0.9.9-source.zip`  
**SHA-256 de entrada:** `ea70cc4c917153fba2e8015de3a24cb8835f9e3d170ad7f81bc392106b2fc18b`  
**Versão detectada:** `versionName=0.9.9`, `versionCode=14`. Ambos foram mantidos sem alteração.

## 1. Resumo técnico

A fonte recebida passou na integridade do ZIP e foi extraída com 185 arquivos. A iteração fez uma correção fail-closed no gate Binder, alinhou o diretório avaliado pelo preflight com o diretório usado na execução Shizuku e tornou a conclusão da migração AAD dependente da autenticação real de cada ciphertext. Foram alterados cinco arquivos existentes e adicionado um arquivo de teste, sem remoções, mudança de arquitetura ou dependências novas. O inventário após as correções contém 186 arquivos (antes dos dois relatórios de QA). A validação Android completa permanece bloqueada por falta de resolução DNS para `services.gradle.org` e ausência de Android SDK/NDK neste ambiente.

## 2. Entrada e integridade

- `unzip -t`: **PASS**, sem erro de CRC/estrutura.
- SHA-256 de entrada: confere exatamente com o valor acima.
- Arquivos da fonte original: **185**.
- Arquivos no projeto corrigido, sem os dois relatórios criados depois: **186**.
- Arquivos removidos: **0**.
- Arquivos existentes modificados: **5**.
- Arquivos novos: **1** (`AadMigrationStatusTest.kt`).
- Arquivos com build output, `*.jks`, `*.keystore`, `*.p12` ou `*.pfx` dentro da árvore: **nenhum encontrado**.

## 3. Ambiente e stack detectada

- Stack: Android nativo, Kotlin, Jetpack Compose, Gradle Kotlin DSL, C++/JNI para PTY.
- `versionName=0.9.9`; `versionCode=14`.
- `compileSdk=36`; `targetSdk=36`; `minSdk=26`.
- AGP `9.5.0`; wrapper `Gradle 9.6.0`; Kotlin `2.5.0`; JVM target `17`.
- NDK pinado `27.2.12479018`; CMake `3.22.1`.
- Host: OpenJDK `21.0.12.1`; Kotlin CLI instalado `1.9.0` (não é o compilador do projeto e não foi usado para declarar o app compilado).
- `ANDROID_HOME`/`ANDROID_SDK_ROOT` não configurados; SDK/NDK não encontrados nesta sessão.
- O wrapper tentou baixar `https://services.gradle.org/distributions/gradle-9.6.0-bin.zip` e falhou com `java.net.UnknownHostException: services.gradle.org`.

**Compatibilidade consultada externamente:** a documentação oficial do Android informa AGP 9.5 requer Gradle 9.6.0 e JDK 17; o wrapper do projeto está alinhado com o requisito declarado. A documentação oficial também lista Build Tools 36.0.0 para AGP 9.5.0. Isso é verificação de configuração, não prova de build bem-sucedido. Referências: https://developer.android.com/build/releases/about-agp e https://developer.android.com/build/releases/agp-9-5-0-release-notes

A versão Kotlin `2.5.0` está acima do patamar corrigido indicado pelo GitHub Advisory para CVE-2026-53914 (versões afetadas anteriores a `2.4.20-Beta1`). Essa checagem compara a versão declarada com o advisory; o OSV-Scanner não foi executado aqui. Referência: https://github.com/advisories/GHSA-r937-wjx7-w2jp

## 4. Correções aplicadas

### QA-01 — Gate Binder fail-closed

**Arquivo:** `app/src/main/java/com/x4r/nexcode/INexcodeService.kt:124-134`  
**Severidade:** Alta.  
**Problema:** o `Stub` base aceitava transações se uma implementação futura esquecesse de sobrescrever `isCallerAllowed()`. A implementação produtiva sobrescrevia o método, mas o padrão permissivo era inseguro para subclasses futuras.  
**Correção:** padrão alterado de `true` para `false`; cada serviço precisa autorizar explicitamente seus callers. O `NexcodeUserService` existente mantém sua verificação real de UID.  
**Teste adicionado:** `stub rejects callers by default` em `ShizukuServiceTest.kt:112`.

Diff essencial:
```diff
- protected open fun isCallerAllowed(): Boolean = true
+ protected open fun isCallerAllowed(): Boolean = false
```

### QA-02 — Diretório de trabalho Shizuku obrigatório e consistente

**Arquivos:**
- `app/src/main/java/com/x4r/nexcode/feature/shizuku/NexcodeUserService.kt:221-245, 353-382, 677-685`
- `app/src/main/java/com/x4r/nexcode/feature/shizuku/NexcodeShizukuManager.kt:219-235`
- `app/src/test/java/com/x4r/nexcode/feature/shizuku/ShizukuServiceTest.kt:183-285`

**Severidade:** Alta.  
**Problema:** a validação aceitava `dir=null`; `ProcessBuilder.directory(null)` herda o diretório atual do processo Shizuku. A `ShellPolicy` calculava o cwd efetivo como o workspace, portanto podia validar um cwd diferente daquele em que o comando realmente executaria. O cliente também pré-validava `workingDirectory` mas transmitia o `dir` original, possivelmente nulo.  
**Correção:** comandos normais e `spawnDetached` exigem um cwd absoluto, não nulo, sem NUL e dentro do workspace ou scratch roots permitidos; a policy recebe o caminho canônico; `exec` e `spawnDetached` usam o caminho canônico validado. O cliente agora transmite `workingDirectory.path`, o mesmo caminho canônico usado no preflight. O probe interno de identidade continua sendo a única exceção que pode usar `dir=null`.  
**Testes adicionados/ajustados:** cwd ausente, cwd relativo, `spawnDetached` sem cwd, execução válida no workspace e os testes de rejeição de log passaram a fornecer cwd válido para realmente alcançar a validação do log.

Diff essencial:
```diff
- if (dir != null) { ... validar cwd ... }
+ if (dir.isNullOrBlank()) return "Working directory is required ..."
+ if (!File(dir).isAbsolute) return "Working directory must be an absolute path."
+ // canonicalize + apply allowlist / denylist
```

```diff
- pb.directory(dir?.let { File(it) })
+ pb.directory(workingDirectory)
```

```diff
- svc.exec(cmd, env, dir, maxBytes, timeoutMs)
+ svc.exec(cmd, env, workingDirectory.path, maxBytes, timeoutMs)
```

### QA-03 — Marcador confiável da migração AAD

**Arquivo:** `app/src/main/java/com/x4r/nexcode/core/storage/KeystoreProviderKeyVault.kt:122-158, 223`  
**Severidade:** Média.  
**Problema:** `migrateLegacyCiphertexts()` marcava `aad_migrated=true` depois de tentar ler todas as entradas, mesmo se uma chave estivesse corrompida, ilegível ou se o reciframento falhasse silenciosamente dentro de `get()`. Isso poderia registrar uma migração concluída sem que todos os ciphertexts estivessem vinculados ao `keyRef` por AAD.  
**Correção:** grava `false` antes do sweep para evitar marcador de sucesso obsoleto após interrupção; para cada entrada, lê e verifica novamente o ciphertext com AES-GCM + AAD; só grava `true` se todas as entradas forem autenticadas. A função pura `allAadMigrationsVerified` permite testar a agregação. O fallback antigo sem AAD foi **mantido**, conforme a decisão da 0.9.9 e a necessidade de preservar chaves legadas não lidas.

Diff essencial:
```diff
- listKeyRefs().forEach { runCatching { get(it) } }
- prefs.edit().putBoolean(AAD_MIGRATION_DONE_KEY, true).apply()
+ prefs.edit().putBoolean(AAD_MIGRATION_DONE_KEY, false).commit()
+ // get() + verificação AES-GCM usando updateAAD(keyRef)
+ prefs.edit().putBoolean(AAD_MIGRATION_DONE_KEY, allVerified).commit()
```

**Teste adicionado:** `AadMigrationStatusTest.kt` com 3 casos: lista vazia, presença de uma falha e todas as entradas aprovadas. O teste da agregação foi executado isoladamente; Android Keystore real ainda exige aparelho.

## 5. Validações executadas nesta sessão

| Verificação | Resultado | Observação |
|---|---|---|
| Integridade do ZIP original | ✅ PASS | `unzip -t` e SHA-256 conferidos |
| `bash -n gradlew` | ✅ PASS | Sintaxe do wrapper shell |
| Parse de XML | ✅ PASS | 7 arquivos XML |
| Parse de TOML | ✅ PASS | `.gitleaks.toml` e `gradle/libs.versions.toml` |
| Teste isolado de agregação AAD | ✅ PASS | 3 casos usando Kotlin CLI 1.9.0; não substitui JUnit/Gradle |
| Inventário de arquivos | ✅ PASS | 185 originais; 186 após 1 teste novo |
| Comparação de diffs | ✅ PASS | 5 arquivos existentes modificados; nenhum removido |
| Busca heurística de credenciais | ⚠️ Sem credencial real aparente | Correspondências somente em fixtures sintéticas de redaction e valores de exemplo em `.gitleaks.toml`; ferramenta Gitleaks não instalada |
| Varredura TODO/FIXME/XXX/HACK em `app/src/main` e `app/src/test` | ✅ 0 ocorrências | Busca textual, não substitui análise semântica |
| Gradle `--version` | ⛔ BLOQUEADO | `UnknownHostException: services.gradle.org` |
| `testDebugUnitTest` / JUnit | ⛔ NÃO EXECUTADO | Gradle indisponível; 410 declarações `@Test` detectadas no código após adicionar 7 casos |
| Android Lint | ⛔ NÃO EXECUTADO | Requer Gradle + SDK |
| `assembleDebug` / `assembleRelease` | ⛔ NÃO EXECUTADO | Requer Gradle + SDK + NDK; nenhum APK foi gerado aqui |
| Semgrep / Gitleaks / OSV-Scanner / mobsfscan | ⛔ NÃO EXECUTADOS | Binários não instalados nesta sessão |
| Teste no dispositivo Android físico | ⛔ PENDENTE | Requer o aparelho real |

**Importante sobre os 403 testes reportados antes:** a árvore original contém 403 declarações `@Test`. Esta iteração acrescentou 7 declarações de teste (4 em Shizuku e 3 no status AAD), totalizando **410** detectadas por busca textual. Nenhuma dessas 410 foi executada pela tarefa Gradle nesta sessão. O valor “403/403 passaram” continua sendo evidência histórica reportada pelo coordenador/Muse, não uma execução reproduzida aqui.

## 6. Pendências técnicas e riscos residuais

1. Rodar `testDebugUnitTest`, `lintDebug`, `assembleDebug` e `assembleRelease` com o wrapper Gradle 9.6.0, JDK compatível, Android SDK 36, Build Tools 36.0.0, NDK `27.2.12479018` e CMake `3.22.1`.
2. Rodar os 410 testes; corrigir qualquer regressão de compilação/teste antes de instalar APK.
3. No dispositivo Android físico, validar Shizuku com UID real (ADB shell e Sui/root, se configurado), bind de serviço, permissões, execução/cancelamento e cwd canônico; o teste JVM não substitui o wire protocol Binder real.
4. Validar AAD migration em aparelho com dados legados, incluindo chave válida, ciphertext corrompido, falha de persistência e reinício durante sweep; confirmar que `aad_migrated` só é true quando todas as entradas atuais autenticam.
5. Validar StrongBox presente/ausente; PRoot e limites de isolamento; `pidOf`, `waitpid`, reflexão/prctl; GPG Termux ao vivo; cancelamento e timeout do Build Engine; deadline do provedor; pins SPKI em conexão real.
6. O `ShellPolicy` continua sendo preflight estático, não sandbox de shell. PRoot também não é sandbox. O Build Engine executa scripts e código do projeto com o UID do app; timeout e kill-group controlam runaway, não isolam código hostil.
7. O relatório histórico em `docs/audit-0.9.9/` declara que parte da auditoria foi iniciada sobre uma base `0.9.3.1`. Esses arquivos foram preservados como histórico e não usados como prova independente de que cada achado antigo ainda se aplica ao snapshot 0.9.9.
8. A fonte ZIP não contém APKs; os hashes debug/release informados no relatório anterior não puderam ser re-hasheados nesta tarefa.
9. Não foi criada assinatura ou keystore. A release permanece unsigned por configuração quando não há segredo externo, como descrito no próprio Gradle.

## 7. Inventário completo dos arquivos (status)

**Regra de leitura do status:** `✅` significa a tarefa específica indicada na coluna foi confirmada (correção aplicada, integridade verificada ou documento preservado); `⚠️` significa revisão estática/inventário feito, mas build/teste de plataforma não confirmado; relatórios `docs/audit-0.9.9/` são assinalados como históricos. Nenhum item recebe `❌` porque os defeitos encontrados nesta iteração foram corrigidos no código — isso não significa que o projeto inteiro esteja liberado.

| Arquivo | Status nesta auditoria |
|---|---|
| `.editorconfig` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `.github/ISSUE_TEMPLATE/bug_report.yml` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `.github/workflows/android-ci.yml` | ⚠️ Configuração inspecionada estaticamente; build Android não executado neste host. |
| `.gitignore` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `.gitleaks.toml` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `CHANGELOG.md` | ✅ Consultado como referência/read-only; não alterado. |
| `CONTRIBUTING.md` | ⚠️ Documentação inventariada e preservada; conteúdo não modificado nesta iteração. |
| `LICENSE-DECISION.md` | ⚠️ Documentação inventariada e preservada; conteúdo não modificado nesta iteração. |
| `README.md` | ✅ Consultado como referência/read-only; não alterado. |
| `SECURITY.md` | ✅ Consultado como referência/read-only; não alterado. |
| `app/build.gradle.kts` | ⚠️ Configuração inspecionada estaticamente; build Android não executado neste host. |
| `app/proguard-rules.pro` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/main/AndroidManifest.xml` | ⚠️ Configuração inspecionada estaticamente; build Android não executado neste host. |
| `app/src/main/cpp/CMakeLists.txt` | ⚠️ Documentação inventariada e preservada; conteúdo não modificado nesta iteração. |
| `app/src/main/cpp/pty.cpp` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/main/java/com/x4r/nexcode/INexcodeService.kt` | ✅ Corrigido — gate Binder agora nega por padrão; Gradle ainda não executado. |
| `app/src/main/java/com/x4r/nexcode/MainActivity.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/main/java/com/x4r/nexcode/core/agent/AgentPlan.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/main/java/com/x4r/nexcode/core/agent/AgentResponseParser.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/main/java/com/x4r/nexcode/core/agent/AgentWorkspaceContext.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/main/java/com/x4r/nexcode/core/ai/AiProvider.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/main/java/com/x4r/nexcode/core/ai/HttpAiProvider.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/main/java/com/x4r/nexcode/core/diff/TextDiff.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/main/java/com/x4r/nexcode/core/editor/Autocomplete.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/main/java/com/x4r/nexcode/core/editor/EditHistory.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/main/java/com/x4r/nexcode/core/editor/EditorDiagnostics.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/main/java/com/x4r/nexcode/core/editor/FindReplace.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/main/java/com/x4r/nexcode/core/editor/GutterWindow.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/main/java/com/x4r/nexcode/core/editor/OpenDocuments.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/main/java/com/x4r/nexcode/core/editor/SyntaxHighlighter.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/main/java/com/x4r/nexcode/core/env/AndroidBuildToolchain.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/main/java/com/x4r/nexcode/core/env/AndroidOnDeviceBuildEngine.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/main/java/com/x4r/nexcode/core/env/AndroidSdk.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/main/java/com/x4r/nexcode/core/env/DebArchiveInstaller.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/main/java/com/x4r/nexcode/core/env/LinuxEnvironment.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/main/java/com/x4r/nexcode/core/env/PocketLinuxDistribution.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/main/java/com/x4r/nexcode/core/env/PocketLinuxDistroInstaller.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/main/java/com/x4r/nexcode/core/env/PocketLinuxRuntime.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/main/java/com/x4r/nexcode/core/env/TermuxPackageInstaller.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/main/java/com/x4r/nexcode/core/model/ChatMessage.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/main/java/com/x4r/nexcode/core/palette/CommandPalette.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/main/java/com/x4r/nexcode/core/providers/ProviderConfig.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/main/java/com/x4r/nexcode/core/repomap/RepoMapCache.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/main/java/com/x4r/nexcode/core/repomap/RepoMapGenerator.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/main/java/com/x4r/nexcode/core/repomap/RepoSymbolExtractor.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/main/java/com/x4r/nexcode/core/runtime/RuntimeContracts.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/main/java/com/x4r/nexcode/core/storage/FileCheckpointStore.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/main/java/com/x4r/nexcode/core/storage/KeystoreProviderKeyVault.kt` | ✅ Corrigido — marcador AAD agora depende da verificação criptográfica de cada entrada; teste de hardware pendente. |
| `app/src/main/java/com/x4r/nexcode/core/storage/ProviderConfigStore.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/main/java/com/x4r/nexcode/core/storage/SharedPreferencesChatSessionStore.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/main/java/com/x4r/nexcode/core/storage/WorkspaceFileRules.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/main/java/com/x4r/nexcode/core/storage/WorkspaceModels.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/main/java/com/x4r/nexcode/core/storage/WorkspaceRepository.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/main/java/com/x4r/nexcode/core/text/TextLines.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/main/java/com/x4r/nexcode/core/tools/FuzzyEdit.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/main/java/com/x4r/nexcode/core/tools/ProcessPid.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/main/java/com/x4r/nexcode/core/tools/SecretRedactor.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/main/java/com/x4r/nexcode/core/tools/ShellPolicy.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/main/java/com/x4r/nexcode/core/tools/UnifiedPatch.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/main/java/com/x4r/nexcode/feature/apkinspector/ApkArchiveReader.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/main/java/com/x4r/nexcode/feature/apkinspector/ApkInspector.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/main/java/com/x4r/nexcode/feature/apkinspector/ApkInspectorScreen.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/main/java/com/x4r/nexcode/feature/editor/CodeEditor.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/main/java/com/x4r/nexcode/feature/editor/HtmlLivePreview.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/main/java/com/x4r/nexcode/feature/editor/PreviewAssetPolicy.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/main/java/com/x4r/nexcode/feature/explorer/ProjectExplorer.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/main/java/com/x4r/nexcode/feature/search/ProjectSearchScreen.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/main/java/com/x4r/nexcode/feature/settings/SettingsScreen.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/main/java/com/x4r/nexcode/feature/shizuku/NexcodeShizukuManager.kt` | ✅ Corrigido — preflight e execução passam o mesmo diretório canônico. |
| `app/src/main/java/com/x4r/nexcode/feature/shizuku/NexcodeUserService.kt` | ✅ Corrigido — servidor exige cwd absoluto, não nulo, permitido e executa no caminho canônico. |
| `app/src/main/java/com/x4r/nexcode/feature/shizuku/RootFileOperations.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/main/java/com/x4r/nexcode/feature/terminal/CellStyle.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/main/java/com/x4r/nexcode/feature/terminal/KeyEncoder.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/main/java/com/x4r/nexcode/feature/terminal/Pty.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/main/java/com/x4r/nexcode/feature/terminal/TerminalEmulator.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/main/java/com/x4r/nexcode/feature/terminal/TerminalManager.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/main/java/com/x4r/nexcode/feature/terminal/TerminalSession.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/main/java/com/x4r/nexcode/feature/terminal/WcWidth.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/main/java/com/x4r/nexcode/ui/NexcodeApp.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/main/java/com/x4r/nexcode/ui/WorkspacePickerContract.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/main/java/com/x4r/nexcode/ui/components/AssistantPanel.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/main/java/com/x4r/nexcode/ui/components/CodeGraphPanel.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/main/java/com/x4r/nexcode/ui/components/CommandPaletteDialog.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/main/java/com/x4r/nexcode/ui/components/FeedbackBanner.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/main/java/com/x4r/nexcode/ui/components/StudioTopBar.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/main/java/com/x4r/nexcode/ui/components/TerminalPanel.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/main/java/com/x4r/nexcode/ui/icons/NexcodeIcons.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/main/java/com/x4r/nexcode/ui/layout/StudioLayoutPolicy.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/main/java/com/x4r/nexcode/ui/state/NexcodeViewModel.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/main/java/com/x4r/nexcode/ui/theme/NexcodeTheme.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/main/res/drawable/ic_launcher_background.xml` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/main/res/drawable/ic_launcher_monochrome.xml` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/main/res/mipmap-anydpi-v26/ic_launcher.xml` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/main/res/mipmap-anydpi-v26/ic_launcher_round.xml` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/main/res/mipmap-xxxhdpi/ic_launcher_foreground.png` | ✅ Integridade do ZIP verificada; conteúdo binário não submetido a revisão semântica. |
| `app/src/main/res/values/styles.xml` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/main/res/xml/network_security_config.xml` | ⚠️ Configuração inspecionada estaticamente; build Android não executado neste host. |
| `app/src/test/java/com/x4r/nexcode/core/ChatMessageTest.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/test/java/com/x4r/nexcode/core/agent/AgentPlanTest.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/test/java/com/x4r/nexcode/core/agent/AgentResponseParserTest.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/test/java/com/x4r/nexcode/core/agent/AgentWorkspaceContextTest.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/test/java/com/x4r/nexcode/core/ai/HttpAiProviderCapTest.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/test/java/com/x4r/nexcode/core/diff/TextDiffTest.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/test/java/com/x4r/nexcode/core/editor/AutocompleteTest.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/test/java/com/x4r/nexcode/core/editor/DocumentTabsTest.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/test/java/com/x4r/nexcode/core/editor/EditHistoryTest.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/test/java/com/x4r/nexcode/core/editor/EditorDiagnosticsTest.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/test/java/com/x4r/nexcode/core/editor/FindReplaceTest.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/test/java/com/x4r/nexcode/core/editor/GutterWindowTest.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/test/java/com/x4r/nexcode/core/editor/SyntaxHighlighterTest.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/test/java/com/x4r/nexcode/core/env/AndroidOnDeviceBuildEngineTest.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/test/java/com/x4r/nexcode/core/env/AndroidSdkSecurityTest.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/test/java/com/x4r/nexcode/core/env/DebArchiveInstallerTest.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/test/java/com/x4r/nexcode/core/env/LinuxEnvironmentTest.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/test/java/com/x4r/nexcode/core/env/TermuxReleaseVerifierTest.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/test/java/com/x4r/nexcode/core/palette/CommandPaletteTest.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/test/java/com/x4r/nexcode/core/providers/ProviderConfigTest.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/test/java/com/x4r/nexcode/core/providers/ProviderKeyRefTest.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/test/java/com/x4r/nexcode/core/repomap/RepoMapTest.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/test/java/com/x4r/nexcode/core/storage/AadMigrationStatusTest.kt` | ⚠️ Novo teste puro adicionado (3 casos); validação isolada da lógica passou, Gradle não executado. |
| `app/src/test/java/com/x4r/nexcode/core/storage/FileCheckpointStoreCleanupTest.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/test/java/com/x4r/nexcode/core/storage/FileCheckpointStoreTest.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/test/java/com/x4r/nexcode/core/storage/SafWriteBackupTest.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/test/java/com/x4r/nexcode/core/storage/WorkspaceFileRulesTest.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/test/java/com/x4r/nexcode/core/storage/WorkspaceStagingFilterTest.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/test/java/com/x4r/nexcode/core/text/TextLineNavigationTest.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/test/java/com/x4r/nexcode/core/tools/PortedToolsTest.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/test/java/com/x4r/nexcode/core/tools/SecretRedactorPrefixesTest.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/test/java/com/x4r/nexcode/core/tools/SecretRedactorTest.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/test/java/com/x4r/nexcode/core/tools/ShellPolicyHardeningTest.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/test/java/com/x4r/nexcode/core/tools/UnifiedPatchTest.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/test/java/com/x4r/nexcode/feature/apkinspector/ApkArchiveReaderTest.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/test/java/com/x4r/nexcode/feature/editor/PreviewAssetPolicyTest.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/test/java/com/x4r/nexcode/feature/shizuku/ShizukuServiceTest.kt` | ⚠️ Testes de regressão adicionados/ajustados; execução Gradle bloqueada nesta sessão. |
| `app/src/test/java/com/x4r/nexcode/feature/terminal/TerminalEmulatorTest.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/test/java/com/x4r/nexcode/feature/terminal/TerminalHardeningTest.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/test/java/com/x4r/nexcode/ui/layout/StudioLayoutPolicyTest.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/test/java/com/x4r/nexcode/ui/state/ChatSessionRedactionTest.kt` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/test/resources/termux/Release` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `app/src/test/resources/termux/Release.gpg` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `build.gradle.kts` | ⚠️ Configuração inspecionada estaticamente; build Android não executado neste host. |
| `docs/ANDROIDHARNESS-REUSE.md` | ⚠️ Documentação inventariada e preservada; conteúdo não modificado nesta iteração. |
| `docs/ARCHITECTURE.md` | ⚠️ Documentação inventariada e preservada; conteúdo não modificado nesta iteração. |
| `docs/AUDITORIA-0.2.0.md` | ⚠️ Documentação inventariada e preservada; conteúdo não modificado nesta iteração. |
| `docs/BUILD_GUIDE.md` | ⚠️ Documentação inventariada e preservada; conteúdo não modificado nesta iteração. |
| `docs/LOCAL-AI-MODELS.md` | ⚠️ Documentação inventariada e preservada; conteúdo não modificado nesta iteração. |
| `docs/MUSE_HANDOFF.md` | ⚠️ Documentação inventariada e preservada; conteúdo não modificado nesta iteração. |
| `docs/OPEN_SOURCE_CHECKLIST.md` | ⚠️ Documentação inventariada e preservada; conteúdo não modificado nesta iteração. |
| `docs/REDESIGN.md` | ⚠️ Documentação inventariada e preservada; conteúdo não modificado nesta iteração. |
| `docs/RELEASE.md` | ⚠️ Documentação inventariada e preservada; conteúdo não modificado nesta iteração. |
| `docs/ROADMAP.md` | ✅ Consultado como referência/read-only; não alterado. |
| `docs/SECURITY_MODEL.md` | ⚠️ Documentação inventariada e preservada; conteúdo não modificado nesta iteração. |
| `docs/STATUS-0.4.0.md` | ⚠️ Documentação inventariada e preservada; conteúdo não modificado nesta iteração. |
| `docs/STATUS-0.5.0.md` | ⚠️ Documentação inventariada e preservada; conteúdo não modificado nesta iteração. |
| `docs/STATUS-0.6.0.md` | ⚠️ Documentação inventariada e preservada; conteúdo não modificado nesta iteração. |
| `docs/STATUS-0.7.0.md` | ⚠️ Documentação inventariada e preservada; conteúdo não modificado nesta iteração. |
| `docs/STATUS-0.8.0.md` | ⚠️ Documentação inventariada e preservada; conteúdo não modificado nesta iteração. |
| `docs/STATUS-0.9.0.md` | ⚠️ Documentação inventariada e preservada; conteúdo não modificado nesta iteração. |
| `docs/STATUS-0.9.1.md` | ⚠️ Documentação inventariada e preservada; conteúdo não modificado nesta iteração. |
| `docs/STATUS-0.9.2.md` | ⚠️ Documentação inventariada e preservada; conteúdo não modificado nesta iteração. |
| `docs/STATUS-0.9.3.1.md` | ⚠️ Documentação inventariada e preservada; conteúdo não modificado nesta iteração. |
| `docs/STATUS-0.9.3.md` | ⚠️ Documentação inventariada e preservada; conteúdo não modificado nesta iteração. |
| `docs/TESTING.md` | ⚠️ Documentação inventariada e preservada; conteúdo não modificado nesta iteração. |
| `docs/THIRD_PARTY_NOTICES.md` | ⚠️ Documentação inventariada e preservada; conteúdo não modificado nesta iteração. |
| `docs/assets/nexcode-icon-official.jpg` | ✅ Integridade do ZIP verificada; conteúdo binário não submetido a revisão semântica. |
| `docs/assets/nexcode-promo.jpg` | ✅ Integridade do ZIP verificada; conteúdo binário não submetido a revisão semântica. |
| `docs/assets/pocket-linux-tux.jpg` | ✅ Integridade do ZIP verificada; conteúdo binário não submetido a revisão semântica. |
| `docs/audit-0.9.9/00-sintese-0.9.9.md` | ⚠️ Relatório histórico; declara base de análise 0.9.3.1 e não comprova sozinho o código 0.9.9. |
| `docs/audit-0.9.9/01-segredos-criptografia.md` | ⚠️ Relatório histórico; declara base de análise 0.9.3.1 e não comprova sozinho o código 0.9.9. |
| `docs/audit-0.9.9/02-terminal-shell-shizuku.md` | ⚠️ Relatório histórico; declara base de análise 0.9.3.1 e não comprova sozinho o código 0.9.9. |
| `docs/audit-0.9.9/03-rede-ia-plataforma.md` | ⚠️ Relatório histórico; declara base de análise 0.9.3.1 e não comprova sozinho o código 0.9.9. |
| `docs/audit-0.9.9/04-arquivos-dados-anti-re.md` | ⚠️ Relatório histórico; declara base de análise 0.9.3.1 e não comprova sozinho o código 0.9.9. |
| `docs/audit-0.9.9/05-dependencias-build-segredos.md` | ⚠️ Relatório histórico; declara base de análise 0.9.3.1 e não comprova sozinho o código 0.9.9. |
| `docs/audit-0.9.9/06-ferramentas-externas.md` | ⚠️ Relatório histórico; declara base de análise 0.9.3.1 e não comprova sozinho o código 0.9.9. |
| `docs/superpowers/plans/2026-12-08-agent-07.md` | ⚠️ Documentação inventariada e preservada; conteúdo não modificado nesta iteração. |
| `docs/superpowers/plans/2026-12-08-nexcode-060.md` | ⚠️ Documentação inventariada e preservada; conteúdo não modificado nesta iteração. |
| `docs/superpowers/plans/2026-12-08-nexcode-080.md` | ⚠️ Documentação inventariada e preservada; conteúdo não modificado nesta iteração. |
| `docs/superpowers/specs/2026-12-08-nexcode-060-design.md` | ⚠️ Documentação inventariada e preservada; conteúdo não modificado nesta iteração. |
| `docs/superpowers/specs/2026-12-08-nexcode-080-design.md` | ⚠️ Documentação inventariada e preservada; conteúdo não modificado nesta iteração. |
| `gradle/libs.versions.toml` | ⚠️ Configuração inspecionada estaticamente; build Android não executado neste host. |
| `gradle/wrapper/gradle-wrapper.jar` | ✅ Integridade do ZIP verificada; conteúdo binário não submetido a revisão semântica. |
| `gradle/wrapper/gradle-wrapper.properties` | ⚠️ Configuração inspecionada estaticamente; build Android não executado neste host. |
| `gradle.properties` | ⚠️ Configuração inspecionada estaticamente; build Android não executado neste host. |
| `gradlew` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `gradlew.bat` | ⚠️ Inventariado e incluído nas varreduras estáticas; compilação/testes completos não disponíveis. |
| `settings.gradle.kts` | ⚠️ Configuração inspecionada estaticamente; build Android não executado neste host. |

## 8. Recomendações de continuidade

1. Executar primeiro o build/teste completo em ambiente com Gradle 9.6.0 e Android SDK/NDK corretos.
2. Validar o novo comportamento Shizuku, principalmente chamadas com cwd nulo/relativo e os fluxos de identidade.
3. Validar a migração AAD com vault contendo dados históricos reais e persistência reiniciada entre tentativas.
4. Somente depois marcar a validação de dispositivo e rever os gates da 1.0.0 em `docs/ROADMAP.md`. Não fazer bump de versão nesta etapa.
