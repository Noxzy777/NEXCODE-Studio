# Síntese interna — NEXCODE Studio 0.9.9 (Etapa 2)

- **Base:** ZIP 0.9.3.1 (157 arquivos, SHA-256 verificado), árvore `~/workspace/nexcode-studio-0.9.9/`, versionCode 13 / versionName "0.9.3.1".
- **Alvo:** 0.9.9, versionCode **14**, versionName **"0.9.9"**. NÃO é 1.0.0, NÃO é release final, NÃO vai para o GitHub.
- **Auditoria:** 6 relatórios em `docs/audit-0.9.9/` (01–06), 2.014 linhas, ~5.800 linhas de código inspecionadas. Este documento é a consolidação interna (Etapa 2) — plano de execução, não relatório para o proprietário.
- **Baseline de build/testes (0.9.3.1, sem modificações — coordenador, sessão depth 1 com TCP liberado):**
  - **Testes: 240 executados, 238 passaram, 2 falharam** (`build-baseline-0.9.3.1-coordinator.log`, 8m13s). As 2 falhas são pré-existentes e AMBIENTAIS, não bugs de código: `LinuxEnvironmentTest` / `PocketLinuxDistroInstaller` — "validates the rootfs before reporting success" e "refuses a nonzero upstream installer exit" falham porque o instalador exige ≥512 MiB livres e o `java.io.tmpdir` é o tmpfs `/tmp` de 512 MB (512M total − 320K usados ≈ 511,7 MiB livres). Correção na Onda C: tornar a checagem de espaço livre injetável no instalador e ajustar o teste (não relaxar o requisito de espaço).
  - **Lint: BUILD SUCCESSFUL, 0 erros, 48 warnings, 1 hint** (`build-baseline-lint-0.9.3.1.log`, 5m56s).
  - Builds anteriores na sessão de subagente (depth 2) falharam por bloqueio de TCP Java no sandbox; o coordenador confirmou `RELAY-OK` e rodou o baseline diretamente. **Só o coordenador roda Gradle** — subagentes depth 2 têm TCP Java bloqueado.
- **Regra de build:** só o coordenador roda Gradle (subagentes depth 2 têm TCP Java bloqueado). Um build por vez, nunca em paralelo, nunca pipe por `tail`, verificar o artefato em si. Env canônico: `JAVA_HOME=~/workspace/vyrax-build/jdk`, `ANDROID_HOME=~/workspace/android-sdk` (tem NDK 27.2.12479018), `ANDROID_SDK_ROOT` igual ao `ANDROID_HOME`, `GRADLE_USER_HOME=~/workspace/vyrax-build/gradle-home`, relay em 8899 (morre periodicamente — verificar `ss -ltn | grep 8899` e reiniciar com `run-relay.sh` antes de cada build). CA Hatch atual já importada no cacerts do Temurin (alias `hatch-sandbox-egress-ca-2026-12-09`).

## 1. Achados consolidados (deduplicados)

Contagem: **2 críticos, 11 altos, 18 médios, 25 baixos + 4 INFO**. Referências: [01] segredos, [02] terminal/Shizuku, [03] rede/IA, [04] arquivos/anti-RE, [05] dependências/build, [06] ferramentas.

### Críticos
| ID | Achado | Fontes | Status |
|---|---|---|---|
| C-01 | `ShellPolicy` furada por construção: `sh -c 'rm -rf /'` passa (aspas quebram `isRmRoot`; `-c` só extrai caminhos absolutos reconhecíveis; `/` sozinho não casa). Vale para `bash -c`, `python3 -c`. Nenhum teste cobre `/` ou `/*` dentro de `-c`. | [02] T-01 | CONFIRMADA |
| C-02 | Serviço Shizuku sem nenhuma verificação de chamador: `Stub.onTransact` só faz `enforceInterface`; zero `getCallingUid`; `exec`/`spawnDetached`/`root*` sem `ShellPolicy` no servidor. Quem detiver o binder tem exec como shell/root. | [02] T-02, [03] F5, [04] F-05 | CONFIRMADA a ausência; explorabilidade por 3º app SUSPEITA (teste em aparelho) |

### Altos
| ID | Achado | Fontes | Status |
|---|---|---|---|
| H-01 | Editar provedor sem redigitar a chave descarta `keyRef` e orfana o ciphertext no vault; UI promete "Em branco = manter a chave atual". | [01] F1, [03] F1 | CONFIRMADA |
| H-02 | Sem `buildTypes`/R8/minify/shrink/`signingConfigs`: debug sai debuggable por padrão; release sai sem ofuscação, sem shrink, assinado com chave debug. | [04] F-01, [05] F4 | CONFIRMADA |
| H-03 | Histórico de chat persistido em claro em `SharedPreferences` (`nexcode_chat_sessions`, até 200 msgs/sessão); prompt é salvo ANTES da redação. | [01] F2, [03] F8, [04] F-03 | CONFIRMADA |
| H-04 | Índice Termux `Packages` sem assinatura GPG (SHA-256 do `.deb` vem do mesmo índice não autenticado); SDK verificado só com SHA-1. | [04] F-04, [03] F4(parte) | CONFIRMADA |
| H-05 | `spawnDetached`: `logPath`/`dir` arbitrários → `mkdirs()` + append de arquivo como shell/root. | [02] T-03, [04] F-06, [01] F9 | CONFIRMADA |
| H-06 | `ShellPolicy` nunca inspeciona conteúdo de arquivos de script (`sh script.sh`, `python3 script.py` — só o caminho é validado). | [02] T-04 | CONFIRMADA |
| H-07 | `workspaceRoot` do terminal = `filesDir` inteiro: `rm -rf ../linux`, `../android-sdk`, `cat ../shared_prefs/nexcode_provider_keys.xml` passam. | [02] T-05 | CONFIRMADA |
| H-08 | `runPrivileged` é código morto (sem chamador na UI); `grantKey`/`isGranted` mortos; não existe executor de comandos do agente nesta build — o caminho privilegiado documentado não existe. | [02] T-06 | CONFIRMADA |
| H-09 | Build Engine executa o `gradlew` do projeto sem sandbox e sem timeout; processo com UID do app, INTERNET e acesso a todo `filesDir`. | [02] T-07 | CONFIRMADA |
| H-10 | Pocket Linux (proot) não é isolamento; `--isolated` depende do script `proot-distro` baixado em runtime, fora da árvore. | [02] T-08 | SUSPEITA (config exata/escape precisam de aparelho) |
| H-11 | Kotlin Gradle Plugin 2.2.10 → **CVE-2026-53914** (GHSA-r937-wjx7-w2jp, desserialização insegura no cache de build). Fix ≥ 2.4.20-Beta1; estável mais recente 2.5.0. NVD publica 6.7 MEDIUM e 9.8 CRITICAL para o mesmo vetor. | [05] F1, [06] §9 | CONFIRMADA (OSV) |

### Médios
| ID | Achado | Fontes | Status |
|---|---|---|---|
| M-01 | Resposta SSE sem limite de tamanho nem deadline total (só timeout por leitura); `generate()` acumula sem teto; redação O(n²) da resposta inteira a cada chunk. | [03] F2 | CONFIRMADA |
| M-02 | Endpoint customizado sem aviso: chave + conteúdo do workspace vão para qualquer host https digitado, sem distinguir `api.groq.com` de host arbitrário. | [03] F3 | CONFIRMADA |
| M-03 | Rootfs OCI (Debian/Ubuntu) baixado pelo `proot-distro` sem verificação independente de hash; `validateRootfs()` só confere o que o artefato afirma sobre si. | [03] F4 | CONFIRMADA; registro exato SUSPEITA |
| M-04 | `RootFileOperations.requireRoot()` exige UID 0, mas o serviço roda como shell UID 2000 (file ops mortas no caminho comum); `exec()` do mesmo serviço contorna a "fronteira root". | [03] F6 | CONFIRMADA |
| M-05 | Chave do Keystore sem autenticação de usuário e sem StrongBox; fallback legado aceita ciphertext 0.9.3 sem AAD (transplante entre `keyRef`s). | [01] F5/F6, [03] F10, [04] F-07 | CONFIRMADA |
| M-06 | Staging copia o workspace inteiro (incl. `.env`/segredos — só 5 dirs ignorados) para `cacheDir`/`filesDir`; preview cria um dir novo por refresh e nunca apaga o antigo; sem `onCleared()`; `forgetWorkspace()` não apaga staging/preview/checkpoints. | [04] F-08 | CONFIRMADA |
| M-07 | Preview HTML serve qualquer arquivo staged (incl. segredos) ao JS do projeto via `fetch("https://preview.invalid/.env")`. | [04] F-09 | CONFIRMADA |
| M-08 | Escrita SAF não-atômica com TOCTOU entre verificação SHA-256 e gravação (admitida no próprio `SECURITY_MODEL.md`). | [04] F-10 | CONFIRMADA |
| M-09 | `.deb` `applyMode` replica todos os bits POSIX, inclusive `OTHERS_WRITE`/`OTHERS_EXECUTE`. | [04] F-11 | CONFIRMADA |
| M-10 | Sem `rlimit` no filho do PTY; fork-bomb por variantes passa (regex só casa a forma canônica). | [02] T-09 | CONFIRMADA |
| M-11 | `pidOf`/sub-reaper/`waitpid` por reflexão silenciosa; se `pidOf` falhar, `spawnDetached` retorna -1 com o processo já vivo e sem rastreio. | [02] T-11 | SUSPEITA |
| M-12 | `killGroup`/`cleanOrphanGroup` sem verificação de identidade (ao contrário de `killProcess`); mata jobs destacados deliberados após comando normal. | [02] T-12 | SUSPEITA (janela); matar jobs CONFIRMADO |
| M-13 | `exec()` sem teto de `timeoutMs` (até `Int.MAX_VALUE`) e sem limite de concorrência. | [02] T-13 | CONFIRMADA |
| M-14 | `rewriteGuestPath` é best-effort e diverge do que o guest executa (valida o texto reescrito, o guest executa o original). | [02] T-14 | CONFIRMADA |
| M-15 | `cancel()` do Build Engine e `terminate()` do pipe só matam o processo direto, não o grupo. | [02] T-15 | CONFIRMADA |
| M-16 | `providerContext()` envia qualquer aba aberta ao provedor (incl. `.env`), só com redação por padrões; caminho do agente exclui sensíveis por completo. Inconsistência entre os dois caminhos. | [01] F3 | CONFIRMADA |
| M-17 | `error.message` de falhas de provedor exibido e persistido sem redação (chat e `testProvider`). | [01] F4 | CONFIRMADA |
| M-18 | `org.tukaani:xz` 1.10 desatualizado (1.12 disponível); 0 vuln no OSV. | [05] F2 | CONFIRMADA |

### Baixos
| ID | Achado | Fontes |
|---|---|---|
| L-01 | Sem certificate pinning para provedores de IA e downloads. | [03] F7, [04] F-15 |
| L-02 | Console do preview sem redação. | [03] F8 (parte) |
| L-03 | WebView compartilha origem `preview.invalid` entre projetos (DOM storage/IndexedDB). | [03] F9 |
| L-04 | Verificação do platform zip do Android SDK usa SHA-1 (o que o Google publica). | [01] F11, [03] F11 |
| L-05 | `maskApiKey()` é código morto; comentário de garantia é falso. | [01] F7, [03] F12 |
| L-06 | Um item corrompido em `loadConfigs()` descarta TODOS os provedores. | [03] F13 |
| L-07 | `ShizukuProvider` exportado sem permissão; segurança delegada à lib (AAR não inspecionado). | [03] F14, [05] F5 — SUSPEITA |
| L-08 | Validação usa `java.net.URI`, conexão usa `java.net.URL`; `openConnection()` aceita `http` sem re-checar. | [03] F15 |
| L-09 | `parseResult()` do Shizuku assume formato rígido (primeira ocorrência de `exit=`/`timeout=`, `drop(2)`). | [03] F16 |
| L-10 | Testes do `SecretRedactor` não cobrem nenhuma regra de prefixo de vendor (`sk-`, `gsk_`, JWT, PEM…). | [01] F10 |
| L-11 | `http://localhost` permitido para kinds cloud (mensagem diz "somente Ollama"). | [01] F12 |
| L-12 | Mensagens de erro expõem caminhos internos absolutos na UI. | [04] F-12 |
| L-13 | Sem wipe seguro na exclusão (ciphertext/sessões/checkpoints só "removidos"; chave mestra do Keystore nunca apagada). | [04] F-13 |
| L-14 | Saída do terminal e do build não passa pelo `SecretRedactor`. | [04] F-16 |
| L-15 | Extração do SDK: checagem canônica só no destino final; pais intermediários sem verificação de symlink. | [04] F-17 — SUSPEITA |
| L-16 | `DebArchiveInstaller`: TOCTOU em symlinks/hardlinks. | [04] F-18 — SUSPEITA |
| L-17 | `User-Agent` e env do guest vazam versão exata do app. | [04] F-19 |
| L-18 | `/data/local/tmp/nexcode*` compartilhados, sem sítio de criação no código do app. | [04] F-20 — SUSPEITA |
| L-19 | Sem config de assinatura de release no Gradle. | [04] F-21 — SUSPEITA |
| L-20 | `pty.cpp`: `chdir()` falho cai silenciosamente para `/`. | [02] T-16 |
| L-21 | Jobs com `setsid` sobrevivem ao fim da sessão PTY; reader thread + fd mestre vazam. | [02] T-17 |
| L-22 | `destroy()`/`exit()` do serviço = `System.exit(0)` no processo do serviço Shizuku. | [02] T-18 |
| L-23 | `RootFileOperations.list()` materializa o diretório inteiro; `rootWrite` = escrita arbitrária ≤64 KB como root para quem tem o binder. | [02] T-19 |
| L-24 | Binder escrito à mão sem teste de wire protocol; `refresh()` retorna `GRANTED` nos dois ramos. | [02] T-20 |
| L-25 | Workflow CI sem pin por SHA nas actions; `yes | sdkmanager --licenses`. | [05] F9 |

### INFO (não são vulnerabilidades)
- Sem `gradle/libs.versions.toml` — deps hardcoded em `app/build.gradle.kts` ([05] F6).
- Compose BOM 2025.09.01 / Activity 1.10.1 / Lifecycle 2.9.3 atrás das estáveis — pin INTENCIONAL e documentado (upgrade falhou em 2026-12-07 no check AAR; só com SDK 37) ([05] F3).
- NDK pin 27.2.12479018 ausente no SDK do vyrax-build; SDK canônico é `~/workspace/android-sdk` ([05] F8).
- AGP 9.5.0 sem CVE; "última estável" não confirmada ([05] F10).

### Refutados / falsos positivos (não são achados)
- Gitleaks: 2 achados, ambos FPs (fixtures sintéticas de teste do `SecretRedactor` em `PortedToolsTest.kt:61,76`).
- mobsfscan `hardcoded` (nomes de chave SharedPreferences), `task-hijacking` (regra pressupõe targetSdk<29; projeto tem 36), `safetynet` (regra obsoleta).
- Semgrep: 1 achado real (SHA-1, L-04). OSV: 0 CVEs nas diretas exceto Kotlin (H-11); transitivas não cobertas sem lockfile/SBOM.

## 2. Causas-raiz
1. **Contenção é preflight estático sobre texto, não sandbox.** A `ShellPolicy` valida texto; o shell tem estado (funções, aliases, env, cwd real). O servidor Shizuku nunca revalida. TOCTOU é inerente ao desenho.
2. **Fronteira de confiança confusa.** Checagens client-side são apresentadas como segurança; o serviço privilegiado confia em qualquer portador do binder. `requireRoot()` sugere uma fronteira que o `exec()` ao lado contorna.
3. **Segredos tratados de forma inconsistente entre caminhos.** Chat persiste em claro enquanto o agente exclui; `providerContext()` envia qualquer aba enquanto o agente filtra; erros não redigidos no último salto.
4. **Cadeia de suprimento verificada de forma desigual.** `.deb` com SHA-256, SDK com SHA-1, índice Termux sem assinatura, rootfs OCI sem verificação — o artefato mais privilegiado (um SO inteiro) é o menos verificado.
5. **Build nunca teve um passo de hardening de release.** Sem `buildTypes`/R8/signing — todo APK sai debuggable e sem ofuscação.
6. **Código morto com promessas vivas.** `runPrivileged`, `grantKey`, `spawnDetached`, `maskApiKey` — documentados como proteções/fluxos que não executam.
7. **Deriva de vibe coding.** Proteções adicionadas camada por camada sem teste que atravesse todas elas; `SECURITY_MODEL.md` à frente do código em alguns pontos; testes cobrem componentes puros, não os fluxos integrados (Keystore real, SAF, Shizuku em UID privilegiado).

## 3. Plano de correção (ondas)

### Onda A — críticos e altos (código)
- **C-01:** fechar o `-c`/`-e`/`eval` no caminho policiado — revalidar recursivamente o conteúdo do argumento com as mesmas regras do comando externo (incl. `isRmRoot` sobre o conteúdo sem aspas), OU proibir interpretador inline no caminho policiado. Testes de regressão: `sh -c 'rm -rf /'`, `sh -c 'rm -rf /*'`, `python3 -c '...rm -rf /...'`. Não remendar com mais regex.
- **C-02:** `Binder.getCallingUid()` no `Stub.onTransact` (ou no início de cada método sensível) contra o UID do próprio app; revalidar invariantes baratas no servidor (`exec`/`spawnDetached`: cwd dentro do workspace, `maxBytes`/`timeoutMs` nos limites); registrar recusas. NÃO remover transações (quebra wire protocol) — restringir.
- **H-01:** preservar o `keyRef` existente na edição (`saveProvider()` reutiliza o `keyRef` do config com o mesmo `id` quando a chave está em branco; `SettingsScreen` propaga o `keyRef` atual); varredura de órfãos no vault na inicialização (apagar ciphertexts sem config). Teste de regressão: editar nome/modelo sem tocar na chave e `testProvider()` continuar funcionando.
- **H-02:** `buildTypes { release { isMinifyEnabled=true; isShrinkResources=true; proguardFiles(...) } }` com `-keep` para `NexcodeUserService`, `Stub` Binder e classes reflexivas (`pid` em `ProcessImpl`); `signingConfig` lendo `keystore.properties` FORA da árvore (nunca commitar); `debug` permanece debuggable para desenvolvimento (documentar). Validar com build release real + jadx no APK.
- **H-03:** redigir o prompt com `SecretRedactor.redact()` ANTES de inserir em `chatMessages`/persistir (usuário vê a versão redigida + aviso quando houver redação); migrar/apagar o XML antigo de sessões. Teste: colar `sk-...` no chat, fechar, inspecionar o XML.
- **H-04:** verificar assinatura GPG do índice Termux (`Release.gpg`, chave fixada no app) antes de confiar em qualquer SHA-256; SDK: preferir SHA-256 do `repository2-3.xml` quando publicado, senão documentar a dependência do TLS. Teste: índice adulterado via MITM local deve ser recusado.
- **H-05 (C-02 cobre parte):** restringir `logPath`/`dir` do `spawnDetached` a diretório privado do serviço, com canonicalização e checagem de prefixo; recusar `..`/symlinks/caminhos fora da raiz; não criar `parentFile` fora dela.
- **H-06:** varredura de conteúdo de scripts do workspace antes da execução (mesmas regras da política, com limite de tamanho) OU documentar explicitamente que a política só protege contra erro/cola acidental — e nunca apresentá-la como barreira para execução privilegiada. Decisão: implementar a varredura para o caminho policiado (`runPrivileged`/terminal), com limite de tamanho.
- **H-07:** estreitar o `workspaceRoot` do terminal para diretório dedicado (`filesDir/terminal-cwd` + staging do workspace) e denylist explícita de `linux/`, `android-sdk/`, `shared_prefs/` e infra; documentar que o terminal não é contido ao projeto.
- **H-08:** manter `runPrivileged` (tem validação real no lado app) mas documentar que o caminho só é seguro após C-02; remover o mecanismo de grant morto (`grantKey`/`isGranted`) se não houver chamador real — ou ligá-lo com testes. Decisão: remover `grantKey`/`isGranted` (código morto privilegiado não fica como "fundação").
- **H-09:** documentar o risco ("compilar projeto não confiável executa código dele"); `timeout` configurável + kill por grupo no `cancel()`; avaliar rodar o build sob Pocket Linux (proot) como opção futura — NÃO prometer sandbox.
- **H-10:** documentar explicitamente que Pocket Linux é conveniência, não sandbox; verificar no aparelho os binds reais do `proot-distro login --isolated` (pendente de aparelho — registrar como pendência).
- **H-11:** subir Kotlin para **2.5.0** (estável mais recente verificada) e rebuildar; validar compatibilidade com o pin do BOM/Compose. Se 2.5.0 quebrar o build, cair para a menor estável ≥ 2.4.20 e documentar.

### Onda B — médios
- **M-01:** teto de bytes/chars em `stream()`/`readSse()` + deadline total + redigir só o delta por chunk (manter redação final completa).
- **M-02:** confirmação explícita ao salvar `baseUrl` com host fora da lista conhecida + host em destaque na lista de provedores.
- **M-03:** verificar digest do manifesto/camadas OCI (ou checksum publicado pelo `proot-distro`) antes do primeiro uso; na falta, fixar a release do `proot-distro` e documentar a cadeia de confiança (registro + TLS) como risco aceito.
- **M-04:** um único modelo de privilégio documentado: serviço é "shell UID 2000"; `root*` exige Sui/root com UI refletindo indisponibilidade quando `getUid() != 0`.
- **M-05:** `setIsStrongBoxBacked(true)` quando disponível (com fallback); migração eager de ciphertexts legados (re-cifrar com AAD na inicialização, com marcador) e manter o fallback DEPRECADO nesta versão com remoção documentada para a próxima — NÃO remover agora (orfanaria chaves 0.9.3 nunca lidas). `setUserAuthenticationRequired` NÃO será imposto (quebra uso em background) — documentar como decisão e opção futura ("modo paranoico").
- **M-06:** excluir arquivos sensíveis do staging (reutilizar `isSensitiveFile()`); apagar o dir de preview anterior antes de criar o novo; `onCleared()` + limpeza ao trocar/esquecer workspace; varredura de expiração de staging na inicialização.
- **M-07:** servir ao preview só extensões de asset (`html/css/js/img/font/...`), nunca dotfiles nem `.env`/credenciais; limpar DOM storage ao trocar de arquivo/projeto.
- **M-08:** escrita SAF via documento temporário + rename quando o provider suportar; senão backup `.bak` + verificação pós-escrita (reler SHA-256, restaurar em falha). Documentar a limitação.
- **M-09:** mascarar bits de escrita/execução para grupo/outros na extração `.deb` (só owner + execução onde necessário).
- **M-10:** `setrlimit` no filho do PTY (`RLIMIT_NPROC`, `RLIMIT_AS`/`RLIMIT_CPU`) antes do `execve`; limitar sessões simultâneas.
- **M-11:** logar falha de reflexão na inicialização e expor estado; em `spawnDetached`, se `pidOf` falhar, matar o processo recém-criado em vez de retornar -1 com ele vivo; preferir `Process.pid()` (API 26+) a reflexão.
- **M-12:** mesma verificação de start-time antes dos kills por grupo; documentar o extermínio de jobs destacados (tornar opt-in se viável sem quebrar o fluxo).
- **M-13:** clampar `timeoutMs` (máx. 10 min) e limitar comandos ativos simultâneos com rejeição explícita.
- **M-14:** documentar a política do terminal Linux como indicativa; não prometer mais que o proot como fronteira.
- **M-15:** matar por grupo de processos no `cancel()` do Build Engine e no `terminate()` do pipe (guardar pid, sinalizar `-pid`).
- **M-16:** reutilizar `AgentWorkspaceContext.isSensitiveFile()` em `providerContext()`.
- **M-17:** `SecretRedactor.redact()` em `error.message` nos dois `catch` + centralizar formatação de erro de provedor.
- **M-18:** subir `org.tukaani:xz` para 1.12 e rodar os testes de `DebArchiveInstaller`.

### Onda C — baixos, higiene e testes
- L-01: pinning SPKI para `dl.google.com` e `packages.termux.dev` (com backup pin + rotação planejada); para provedores de IA, só documentar (hosts configuráveis).
- L-02: redigir linhas de console do preview.
- L-03: limpar DOM storage ao trocar de arquivo/projeto (ou origem distinta por arquivo).
- L-04: preferir SHA-256 no listing do SDK quando publicado (mesmo trabalho de H-04, parte SDK).
- L-05: usar `maskApiKey()` onde a chave puder aparecer OU remover a função e corrigir o comentário. Decisão: remover a função e corrigir o comentário ("a chave nunca aparece em UI/logs").
- L-06: parse por item com `runCatching` individual em `loadConfigs()` (descartar só o item ruim).
- L-07: inspecionar o AAR `dev.rikka.shizuku:provider:13.1.5` (descompilar `ShizukuProvider`) e documentar como ele autentica o chamador; não mudar o manifest sem confirmar o contrato.
- L-08: validar dentro de `openConnection()` com o mesmo `URI` (rejeitar `http` não-localhost e `userInfo`/query/fragment) ou construir a `URL` a partir do `URI` validado.
- L-09: parse posicional em `parseResult()` + teste com stdout contendo `exit=0`.
- L-10: um teste por família de regra do `SecretRedactor` (prefixos OpenAI/Anthropic/Groq, JWT, Bearer, PEM, userinfo, + negativos por família).
- L-11: restringir a exceção de HTTP a `ProviderKind.OLLAMA`.
- L-12: mapear exceções para mensagens genéricas na UI (detalhe atrás de "detalhes" expansível); nunca interpolar `absolutePath`.
- L-13: apagar a chave mestra do Keystore quando o último provedor for removido (oferecer "esquecer todas as chaves"); documentar a limitação do flash para wipe.
- L-14: aplicar `SecretRedactor.redact()` às linhas de output do terminal e do build antes de exibir (com toggle atrás de confirmação).
- L-15: verificar cada componente do caminho pai com `NOFOLLOW_LINKS` na extração do SDK.
- L-16: revalidar o canônico após a escrita no `DebArchiveInstaller` (ou proibir symlinks de diretório criados pelo próprio pacote).
- L-17: `User-Agent` genérico sem versão.
- L-18: confirmar em aparelho quem cria `/data/local/tmp/nexcode*` e com que modo; preferir o espelho privado; registrar como pendência de aparelho.
- L-19: `signingConfigs` lendo `keystore.properties` fora da árvore (mesmo trabalho de H-02, parte assinatura).
- L-20: falhar a criação da sessão PTY (`_exit(126)` com mensagem) se `chdir()` falhar, em vez de cair para `/`.
- L-21: fechar o mestre na wait thread após o `SIGHUP` (o `read` retorna EIO e a reader termina).
- L-22: remover o `System.exit(0)` de `destroy()` ou restringir ao chamador verificado (C-02).
- L-23: paginar `list()` por streaming sem materializar tudo; manter o hash-check + verificação de chamador (C-02).
- L-24: teste de ida-e-volta do `Stub`/`Proxy` (transações, `enforceInterface`, códigos); corrigir o ramo do `refresh()`; padronizar env do pipe.
- L-25: pinar actions do CI por SHA (com comentário da tag).
- Higiene: `gitleaks:allow` nos 2 fixtures de teste; version catalog (`libs.versions.toml`, mecânico, sem mudar versões); `SECURITY.md` e `CHANGELOG.md` atualizados para 0.9.9; mapeamento MASVS L1 de cada achado.

### Onda D — versão, docs e pacote
- versionCode 13 → **14**, versionName "0.9.9" (consistente em `app/build.gradle.kts`; verificar outros locais que referenciem a versão — `User-Agent` genérico remove a dependência).
- `CHANGELOG.md` (0.9.9) + `SECURITY.md` (modelo de ameaça atualizado: o que é protegido, o que NÃO é — RE não é impedido, proot não é sandbox, Play Integrity não aplicável).
- Relatório de dependências (pós-correção, com OSV re-rodado).
- Segunda auditoria independente + re-rodar Semgrep/mobsfscan/Gitleaks/OSV.
- ZIP final `~/workspace/NEXCODE-Studio-0.9.9-source.zip` sem build/, sem segredos, com SHA-256. NÃO gerar release final, NÃO publicar.

## 4. Riscos de regressão
- **Kotlin 2.5.0:** compatibilidade com Compose BOM 1.9.2 pinado e AGP 9.5.0 — validar com build completo; fallback para menor estável ≥ 2.4.20.
- **R8/minify:** reflexão (Binder, `Process.pid`, Compose) — `-keep` cuidadoso + testes + verificação do APK com jadx.
- **ShellPolicy:** ~55 testes existentes devem continuar passando + novos testes de regressão (T-01/T-04).
- **Redação do chat antes de persistir:** muda o histórico visível (texto redigido) — documentar; não quebrar restore de sessão.
- **StrongBox:** fallback gracioso obrigatório em aparelhos sem StrongBox.
- **Filtro de staging:** não quebrar build/preview (assets necessários continuam; só sensíveis são excluídos).
- **Remoção do fallback sem AAD:** NÃO fazer nesta versão (ver M-05).
- **Mudanças no Binder:** NÃO renumerar transações; restringir sem remover.

## 5. Pontos que exigem decisão do proprietário — NENHUM bloqueia a 0.9.9
Por ordem do proprietário (execução autônoma, só interromper por bloqueio técnico real), as decisões abaixo foram resolvidas com o padrão seguro documentado; o proprietário pode revertê-las na 1.0.0:
- Play Integrity: NÃO aplicável (sem Play Console, sem backend) — documentado, não é lacuna esquecida.
- Root detection / anti-tamper / ofuscação pesada (MASVS L2/R): fora de escopo por decisão consciente — o NEXCODE é um IDE local sem backend; detecção client-side não resiste a atacante com o APK. Implementar checagem de assinatura em runtime + `Debug.isDebuggerConnected()` com degradação graciosa (aviso), sem prometer prevenção.
- `setUserAuthenticationRequired` no Keystore: NÃO imposto (quebra uso em background); documentado como "modo paranoico" futuro.
- `grantKey`/`isGranted`: removidos (código morto privilegiado).
- `spawnDetached`: restringido, não removido (preserva wire protocol).
- Fallback sem AAD: mantido DEPRECADO com migração eager; remoção documentada para a próxima versão.
- Pinning: só para os dois hosts de download; provedores de IA configuráveis ficam sem pinning (documentado).

## 6. Ferramentas (de [06])
**Adotar:** MASVS L1 como checklist (+ mapeamento MASVS/MASWE por achado), Android Lint (gate), Semgrep CE (`p/kotlin`+`p/java`+`p/secrets`, `--metrics=off`), mobsfscan, Gitleaks, OSV-Scanner (após lockfile/SBOM — sem isso, só diretas). **Adotar com JDK:** JADX + APKTool sobre o APK release. **NÃO adotar:** Play Integrity, CodeQL/Code Scanning (GitHub proibido + licença), MobSF completo/dinâmico (sem Docker/alvo rooteado), plataforma paga do Semgrep. Dependency-Check: avaliar vs OSV quando o build estiver disponível (um dos dois basta). Pipeline mínimo de 7 passos no relatório [06] §13.

## 7. Pendências de aparelho/rede (não verificáveis aqui — registrar no relatório final)
- T-02: outro app vincular o `NexcodeUserService` (bind por terceiro).
- T-08: binds reais do `proot-distro login --isolated` e escape do guest.
- T-11: `pidOf`/`waitpid`/`prctl` por reflexão.
- F-20/L-18: quem cria `/data/local/tmp/nexcode*` e com que modo.
- F4/M-03: registro/URLs exatos do `proot-distro`.
- F14/L-07: checagens internas do `ShizukuProvider` (AAR) — parcialmente verificável por descompilação na Onda C.
- Keystore hardware-backed vs software, StrongBox presente ou não, comportamento com tela bloqueada.
- Demonstração end-to-end de `sh -c 'rm -rf /'` no terminal (a leitura é conclusiva; a demonstração em aparelho fecha o ciclo — NÃO executar destrutivamente no aparelho do proprietário; testar em ambiente controlado ou não testar).
