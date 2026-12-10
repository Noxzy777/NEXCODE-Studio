# 05 — Dependências, Build e Varredura de Segredos

**Missão:** NEXCODE Studio 0.9.9 — Etapa 1 (auditoria)
**Árvore auditada:** `~/workspace/nexcode-studio-0.9.9/` (extraída do ZIP 0.9.3.1, 157 arquivos)
**Data:** 2026-12-09
**Auditor:** dependências / build / segredos (somente leitura; nenhum código-fonte modificado; `~/workspace/nexcode-studio/` não tocado; GitHub não usado)

## Resumo executivo

- **1 CVE confirmado** em dependência de build: Kotlin Gradle Plugin **2.2.10** → **CVE-2026-53914** (GHSA-r937-wjx7-w2jp), desserialização insegura no cache de build; correção em **2.4.20-Beta1** (a versão estável mais recente verificada é **2.5.0**).
- **Nenhum segredo real** encontrado em toda a árvore (código, recursos, docs, workflows). A única ocorrência com formato de chave privada é um fixture sintético de teste.
- **Baseline de build/testes NÃO executado** — não por falha do código, mas por **limitação do ambiente desta sessão**: o guard do sandbox bloqueia TCP direto de processos Java (`Other TCP connections is turned off for this assistant`), o que impede o Gradle de alcançar o relay Maven local; a rota direta via proxy de egress também falha (timeouts). **Nada é declarado aprovado.** Detalhes e evidências na §6.
- Todo o resto das dependências está **sem CVE conhecido no OSV**; os pins antigos de Compose/Activity/Lifecycle são **intencionais e documentados** (não negligência).
- Ausências estruturais relevantes: **nenhum `buildTypes`/`signingConfigs`/minify/R8/ProGuard/lint-config** em `app/build.gradle.kts` — só existe o buildType `debug` implícito, assinado com chave debug.

---

## 1. Inventário completo de dependências

Não existe `gradle/libs.versions.toml` — **todas as dependências estão hardcoded em `app/build.gradle.kts`** (ver achado F6). Versões "mais recentes" verificadas em 2026-12-09 via metadata do Maven Central / Google Maven, através do relay local (que respondeu 200).

### 1.1 Plugins (build.gradle.kts raiz, linhas 1–4)

| Plugin | Versão declarada | Mais recente verificada | OSV |
|---|---|---|---|
| `com.android.application` (AGP) | **9.5.0** | 9.6.0-alpha08 (alpha; nenhuma estável mais recente confirmada) | 0 vuln |
| `org.jetbrains.kotlin.plugin.compose` | **2.2.10** | **2.5.0** | **1 vuln — CVE-2026-53914** (ver F1) |

### 1.2 Dependências de runtime (`app/build.gradle.kts`)

| Artefato | Versão declarada | Mais recente verificada | OSV |
|---|---|---|---|
| `androidx.compose:compose-bom` (platform) | **2025.09.01** → Compose **1.9.2** / Material3 **1.4.0** | **2026.12.00** → Compose 1.13.1 / Material3 1.5.0 | 0 vuln |
| `androidx.activity:activity-compose` | **1.10.1** | 1.14.0-alpha03 (alpha); estável 1.13.0 citada no comentário do build file | 0 vuln |
| `androidx.activity:activity-ktx` | **1.10.1** | idem | 0 vuln |
| `androidx.compose.foundation:foundation` | via BOM (1.9.2) | 1.13.1 (via BOM 2026.12.00) | — |
| `androidx.compose.ui:ui` | via BOM (1.9.2) | 1.13.1 | 0 vuln |
| `androidx.compose.material3:material3` | via BOM (1.4.0) | 1.5.0 estável / 1.6.0-alpha02 | 0 vuln |
| `androidx.compose.ui:ui-tooling-preview` | via BOM (`debugImplementation`) | via BOM | — |
| `androidx.compose.ui:ui-tooling` | via BOM (`debugImplementation`) | via BOM | — |
| `androidx.lifecycle:lifecycle-runtime-compose` | **2.9.3** | 2.12.0-alpha07 (alpha); estável 2.11.1 citada no comentário | 0 vuln |
| `androidx.lifecycle:lifecycle-viewmodel-ktx` | **2.9.3** | idem | 0 vuln |
| `dev.rikka.shizuku:api` | **13.1.5** | **13.1.5 (atual)** | 0 vuln |
| `dev.rikka.shizuku:provider` | **13.1.5** | **13.1.5 (atual)** | 0 vuln |
| `org.tukaani:xz` | **1.10** | **1.12** | 0 vuln |

### 1.3 Dependências de teste

| Artefato | Versão declarada | Mais recente verificada | OSV |
|---|---|---|---|
| `junit:junit` (`testImplementation`) | **4.13.2** | **4.13.2 (atual)** | 0 vuln |

### 1.4 Ferramentas de build (não são dependências Maven, mas definem o baseline)

| Item | Valor declarado | Observação |
|---|---|---|
| Gradle wrapper | **9.6.0** (`gradle/wrapper/gradle-wrapper.properties`) | distribuição baixada com sucesso nesta sessão (ver §6) |
| Kotlin | 2.2.10 (via plugin Compose) | ver F1 |
| AGP | 9.5.0 | ver §1.1 |
| JDK | 17 (JavaVersion.VERSION_17; `jvmTarget` JVM_17) | Temurin 17.0.21.1 usado no ambiente |
| compileSdk / targetSdk / minSdk | **36 / 36 / 26** | `app/build.gradle.kts` linhas 8–16 |
| NDK | **27.2.12479018** (pin explícito) | ver F8 |
| CMake | **3.22.1** (`externalNativeBuild.cmake`) | `app/src/main/cpp/CMakeLists.txt`: C++17, lib `nexcode_pty`, `-Wl,-z,max-page-size=16384` |
| ABI filters | `arm64-v8a`, `x86_64` | `app/build.gradle.kts` linhas 17–20 |

Versões consultadas ao OSV (`POST https://api.osv.dev/v1/query`, somente leitura, sem envio de código): todas as listadas em §1.1–§1.3, com exceção das resolvidas via BOM (foundation, ui-tooling), que herdam a versão do BOM. As 5 primeiras consultas sofreram timeout de rede e foram repetidas com sucesso; resultado final: **0 vulns para todas, exceto Kotlin 2.2.10**.

---

## 2. Tabela de achados

Legenda: **CONFIRMADA** = evidência direta coletada nesta auditoria; **SUSPEITA** = indício que precisa de confirmação adicional (outro auditor ou build verde).

| # | Sev. | Achado | Arquivo + linhas | Evidência | Impacto | Direção de correção |
|---|---|---|---|---|---|---|
| F1 | **ALTA** | Kotlin Gradle Plugin 2.2.10 vulnerável — **CVE-2026-53914** / GHSA-r937-wjx7-w2jp: "Unsafe Deserialization in Kotlin Build Cache Enables Code Execution" | `build.gradle.kts:3` (plugin `org.jetbrains.kotlin.plugin.compose` 2.2.10); `app/build.gradle.kts` usa o plugin | OSV: 1 vuln; range afetado `0`–`2.4.20-Beta1` (fix). NVD: CVSS:3.1 `AV:L/AC:H/PR:H/UI:N/S:C/C:H/I:L/A:L`, com **dois scores divergentes publicados: 6.7 MEDIUM e 9.8 CRITICAL** | Execução de código via cache de build envenenado. Pré-requisitos altos (acesso local + privilégios altos + cache compartilhado/envenenado); neste projeto o cache é local (`org.gradle.caching=true`, `gradle.properties:3`), o que reduz a exposição, mas qualquer CI com cache compartilhado eleva o risco | Subir Kotlin para **≥ 2.4.20** (estável mais recente verificada: **2.5.0**) e rebuildar; validar que o pin do BOM/Compose continua compatível com o novo Kotlin |
| F2 | MÉDIA | `org.tukaani:xz` **1.10** desatualizado | `app/build.gradle.kts` (`implementation("org.tukaani:xz:1.10")`) | Maven Central: `latest`/`release` = **1.12**; OSV 0 vuln para 1.10 | Baixo risco direto (sem CVE), mas a lib é usada para extração de pacotes Debian verificados no Pocket Linux — manter atualizada reduz superfície de parser | Subir para **1.12** e rodar os testes de `DebArchiveInstaller`/`PocketLinuxDistroInstaller` |
| F3 | BAIXA (débito documentado) | Compose BOM 2025.09.01, Activity 1.10.1, Lifecycle 2.9.3 atrás das estáveis (BOM 2026.12.00 / Compose 1.13.1 / Material3 1.5.0; Activity 1.13.0; Lifecycle 2.11.1) | `app/build.gradle.kts` (bloco `dependencies`, comentário linhas 51–59) | OSV 0 vuln para todas; o próprio build file documenta a tentativa de upgrade em 2026-12-07 (BOM 2026.12.00 + Activity 1.13.0 + Lifecycle 2.11.1 falharam no check de metadata AAR `minCompileSdk 35` no API 36) | Nenhum risco de segurança conhecido; débito técnico consciente. O pin é **intencional**, não negligência | Upgrade somente com build completo em SDK 37, como o comentário já orienta (`docs/BUILD_GUIDE.md`); não subir isoladamente |
| F4 | MÉDIA | **Nenhum `buildTypes`, `signingConfigs`, `minifyEnabled`, `shrinkResources`, ProGuard/R8, config de `lint` ou `testCoverage`** em todo o projeto | `app/build.gradle.kts` (arquivo inteiro, 83 linhas — verificado; `grep` por `debuggable\|minifyEnabled\|shrinkResources\|proguard\|signingConfig\|buildTypes\|testCoverage\|lint {` retorna vazio) | Ausência literal no arquivo; `build.gradle.kts` raiz também não define nada disso | Só existe o buildType `debug` implícito: todo APK (inclusive qualquer "release" futuro) sai **debuggable, sem R8/ofuscação, sem shrink, assinado com chave debug**; sem `lintOptions`/regras, o lint roda com defaults; sem cobertura, não há métrica de testes | Definir `buildTypes { release { minifyEnabled=true; shrinkResources=true; proguardFiles(...); signingConfig=... } }` + `lint { ... }` + `testCoverage` na 0.9.9; criar `keystore.properties` fora da árvore (já coberto pelo `.gitignore`) — nunca commitar chave |
| F5 | BAIXA (superfície a confirmar) | `ShizukuProvider` com `android:exported="true"` | `app/src/main/AndroidManifest.xml` (provider `rikka.shizuku.ShizukuProvider`, `authorities="${applicationId}.shizuku"`, `exported=true`, `multiprocess=false`) | Leitura direta do Manifest; o comentário no arquivo afirma que nenhuma ação privilegiada roda sem gesto explícito do usuário (`NexcodeShizukuManager`) | `exported=true` é **obrigatório** para o Shizuku funcionar; o risco efetivo depende do que o provider/manager expõe — fora do escopo deste auditor (ver relatório 02, terminal/Shizuku) | **SUSPEITA** quanto ao risco: confirmar no relatório 02 que nenhuma operação privilegiada é alcançável via provider sem gesto do usuário |
| F6 | INFO | Sem `gradle/libs.versions.toml` (catálogo de versões) | (ausência) `gradle/` contém só `wrapper/`; `settings.gradle.kts` não referencia catálogo | `ls gradle/` + leitura de `settings.gradle.kts` | Dependências hardcoded dificultam auditoria e upgrades atômicos; risco de divergência de versão entre módulos no futuro | Adotar version catalog na 0.9.9 (mecânico, sem mudar versões) |
| F7 | INFO | `org.gradle.parallel=true` + `org.gradle.caching=true`, sem configuration cache | `gradle.properties` | Leitura direta | Cache local ativo é o que torna F1 relevante em tese; sem configuration cache, builds são mais lentos mas sem risco adicional | Nenhuma ação obrigatória; avaliar configuration cache após o baseline verde |
| F8 | MÉDIA (ambiente) | NDK pin **27.2.12479018** ausente no SDK do vyrax-build | `app/build.gradle.kts:28` (`ndkVersion = "27.2.12479018"`) | `~/workspace/vyrax-build/android-sdk/ndk/` contém só `27.1.12297006`; o NDK correto existe em `~/workspace/android-sdk/ndk/27.2.12479018` (com `platforms/android-36`, `build-tools/36.0.0`, `cmake/3.22.1`) | Qualquer build com `ANDROID_HOME=~/workspace/vyrax-build/android-sdk` falharia por NDK ausente (o build falha explicitamente, por design — comentário linhas 13–16). Não é defeito do código; é armadilha de ambiente | Documentar no `docs/BUILD_GUIDE.md` que o SDK canônico para build local é `~/workspace/android-sdk` (ou instalar o NDK 27.2.12479018 no SDK do vyrax-build) |
| F9 | BAIXA | Workflow CI sem pin por SHA nas actions; `yes \| sdkmanager --licenses` | `.github/workflows/android-ci.yml` | `actions/checkout@v4`, `actions/setup-java@v4`, `gradle/actions/setup-gradle@v4`, `android-actions/setup-android@v3`, `actions/upload-artifact@v4` (tags major, não SHA); `permissions: contents: read` (bom); job roda `testDebugUnitTest` → `lintDebug` → `assembleDebug` com SDK pinado (platforms;android-36, build-tools;36.0.0, ndk;27.2.12479018, cmake;3.22.1) e JDK Temurin 17 + Gradle 9.6.0 — **consistente com o baseline local** | Supply-chain: tag major pode ser movida; risco baixo para este projeto, mas SHA pinning é o padrão | Pinar actions por SHA (com comentário da tag) na 0.9.9 |
| F10 | INFO | AGP 9.5.0 sem CVE; "última estável" não confirmada | `build.gradle.kts:2` | OSV 0 vuln; metadata Google (`com.android.tools.build:gradle`) traz `latest`/`release` = **9.6.0-alpha08** (alpha), o que é inconclusivo sobre existir estável > 9.5.0 | Nenhum | **SUSPEITA** (não confirmado): verificar no release notes do AGP se há 9.5.x/9.6 estável antes de afirmar que 9.5.0 é a última |

**Não-achados confirmados (para constar):** `compileSdk`/`targetSdk` 36 e `minSdk` 26 coerentes com o pin documentado; `testInstrumentationRunner = AndroidJUnitRunner` presente; `buildFeatures { compose=true; buildConfig=true }`; `JavaVersion.VERSION_17` + `jvmTarget JVM_17` consistentes; Shizuku 13.1.5 e JUnit 4.13.2 são as versões mais recentes; sem dependências snapshot/dynamic (`+`, `latest.release`) em nenhum arquivo.

---

## 3. Build config — `app/build.gradle.kts` (leitura integral)

- `namespace`/`applicationId` = `com.x4r.nexcode`; `versionCode = 13`, `versionName = "0.9.3.1"` — confere com o enunciado da missão.
- **Não há `buildTypes` nem `signingConfigs`** (F4). O `debug` implícito é o único tipo de build.
- **Não há `minifyEnabled`, `shrinkResources`, arquivos ProGuard, `lint {}`, nem `testCoverage`** (F4).
- `testOptions { unitTests.isReturnDefaultValues = true }` — presente (evita crash de testes que tocam APIs Android não mockadas; comportamento conhecido, não é achado).
- Repositórios (`settings.gradle.kts`): `pluginManagement` e `dependencyResolutionManagement` com `google()` + `mavenCentral()` (+ `gradlePluginPortal()` só para plugins) e `RepositoriesMode.FAIL_ON_PROJECT_REPOS` — bom (impede repositórios ad-hoc por módulo).
- `gradle.properties`: `-Xmx3g`, `parallel=true`, `caching=true`, `android.useAndroidX=true`, `kotlin.code.style=official`. Sem `android.nonTransitiveRClass`, sem configuration cache, sem credenciais.

## 4. Manifest e rede

`app/src/main/AndroidManifest.xml` (lido integralmente):

| Item | Valor | Avaliação |
|---|---|---|
| `allowBackup` | `false` | Bom |
| `usesCleartextTraffic` | ausente (default `false` com `networkSecurityConfig`) | Bom |
| `networkSecurityConfig` | `@xml/network_security_config` | `base-config cleartextTrafficPermitted="false"`; única exceção: `localhost` sem subdomínios — **CONFIRMADA** como adequada (`app/src/main/res/xml/network_security_config.xml`) |
| `MainActivity` | `exported=true` + `MAIN`/`LAUNCHER` | Esperado para launcher |
| `ShizukuProvider` | `exported=true`, `multiprocess=false` | Obrigatório p/ Shizuku; ver F5 |
| Permissões | só `INTERNET` | Mínimo |

Rede no código (verificação cruzada, escopo parcial — o detalhe de rede é do relatório 03):
- `HttpAiProvider.kt:66-68`: `instanceFollowRedirects = false`, `connectTimeout = 30_000`, `readTimeout = 120_000` — **CONFIRMADO** (o README afirma redirects desabilitados e é verdade para o provider de IA).
- `AndroidSdk.kt:90-92,117-119`: downloads do SDK com `instanceFollowRedirects = true`, **mas** com `check(connection.url.protocol == "https")` pós-redirect — mitigação presente e legível.
- `TermuxPackageInstaller.kt:38,231-233`: repositório deve ser `https://`; timeouts 15s/30s; redirects desabilitados.
- `ProviderConfig.kt:41-63`: validação de `baseUrl` rejeita `userInfo`, `query`, `fragment`, whitespace e porta inválida; **HTTP sem TLS só para `localhost`** (Ollama); defaults `https://api.openai.com/v1`, `https://api.anthropic.com/v1`, `https://api.groq.com/openai/v1`, `http://localhost:11434/v1` — **CONFIRMADO**.
- Nenhum IP privado (`192.168.x`, `10.x`, `172.16-31.x`) hardcoded em código ou docs.

---

## 5. Varredura de segredos

### 5.1 Metodologia

- **Ferramentas dedicadas indisponíveis:** `gitleaks`, `semgrep` e `osv-scanner` **não estão instalados** nesta VM (`which` vazio) e não foram instalados (fora do escopo; instalação mudaria o ambiente). Varredura feita por **regex documentada** sobre os 157 arquivos (código, recursos, docs, workflows `.github/`), mais inspeção manual dos hits.
- **Limitação estrutural CONFIRMADA:** **não há histórico git na árvore** (`.git` ausente — `ls` + `git status` falham; o ZIP 0.9.3.1 não o inclui). A varredura cobre **somente o snapshot atual**; segredos apagados em versões anteriores não são detectáveis aqui.
- Padrões aplicados: `sk-[A-Za-z0-9]{20,}`, `sk-ant-…`, `ghp_…`, `AKIA…`, `AIza…`, `xox[baprs]-…`, `-----BEGIN … PRIVATE KEY-----`, JWT (`eyJ…`), atribuições literais `apiKey|password|secret|token = "…"`, strings com entropia ≥ 32 chars entre aspas, e busca case-insensitive por `api[_-]?key|secret|password|token|bearer|private[_-]?key` em `*.kt|*.kts|*.xml|*.yml|*.md|*.properties`.

### 5.2 Resultado: nenhum segredo real

| Ocorrência | Arquivo | Veredito |
|---|---|---|
| `-----BEGIN PRIVATE KEY-----\nMIIEvgIBADANBg==\n-----END PRIVATE KEY-----` | `app/src/test/java/com/x4r/nexcode/core/tools/PortedToolsTest.kt:71` | **Fixture sintético de teste** (base64 truncado, 16 chars, inválido como chave) dentro do teste `pem block is redacted` — não é segredo. **CONFIRMADO** |
| `gsk_abcdefghij1234567890` | `PortedToolsTest.kt` (teste `groq key is redacted`) | Placeholder sequencial, não é chave real. **CONFIRMADO** |
| `key=<redacted>`, `API_KEY=<redacted>`, `Bearer <redacted>` | `PortedToolsTest.kt` | Literais já redigidos, usados para testar o `SecretRedactor`. **CONFIRMADO** |
| `Authorization: Bearer $apiKey` / `x-api-key` | `app/src/main/java/com/x4r/nexcode/core/ai/HttpAiProvider.kt:91,120,154` | Uso legítimo: a chave vem do vault, nunca é literal no código. **CONFIRMADO** |
| `SecretKey`, `SecretRedactor`, `KeystoreProviderKeyVault` | vários | Referências a **mecanismos** de proteção, não a valores. **CONFIRMADO** |
| `sk-ant-…`, `sb_(publishable\|secret)_…`, `Bearer\s+\S+` | `app/src/main/java/com/x4r/nexcode/core/tools/SecretRedactor.kt:36,56,77` | Regexes de detecção do redator, não valores. **CONFIRMADO** |

- **Nenhum** arquivo `.env`, `local.properties`, `*.jks`, `*.keystore`, `*.p12`, `*.pfx`, `*.pem` ou `secrets.properties` na árvore (busca por nome, zero hits).
- `.gitignore` cobre `.env`, `.env.*`, `*.jks`, `*.keystore`, `*.p12`, `*.pfx`, `secrets.properties`, `keystore.properties`, `local.properties`, `*.apk`, `*.aab` — **CONFIRMADO** como adequado.
- Armazenamento de chaves (verificação de design, não de runtime): `KeystoreProviderKeyVault.kt` usa Android Keystore **AES-256-GCM**, um alias, IV aleatório + `updateAAD(keyRef)`, ciphertext Base64 em `SharedPreferences` `MODE_PRIVATE`; a chave nunca é logada e `ProviderConfig` guarda só `keyRef`. `maskApiKey` expõe no máximo os últimos 4 caracteres. **CONFIRMADO** como desenho correto (a execução em device não foi testada aqui).
- `docs/` e `CHANGELOG.md` mencionam segredos apenas em prosa ("never commit API keys…", "redacted files are not writable") — sem valores.

### 5.3 Resíduo a notar (não é segredo, é higiene)

- O teste `commit sha is not redacted` (`PortedToolsTest.kt`) usa o SHA `25b788c4f735f4be37d81bf5ce3c962b5226d5c56a8d3ca0602d12f0bbd15bf0` como exemplo — é um hash público de exemplo, não credencial.

---

## 6. Baseline de build/testes — NÃO EXECUTADO (limitação de ambiente)

**Veredito: nenhum número de build/teste/lint foi obtido. Nada é aprovado.**

Testes existentes (contagem estática, sem execução): **240 anotações `@Test` em 26 arquivos** sob `app/src/test/java/` (27 arquivos de teste no total). O número real de testes que passam é **desconhecido** até o baseline rodar.

### 6.1 Ambiente preparado (o que funcionou)

- JDK Temurin **17.0.21.1** em `~/workspace/vyrax-build/jdk`; SDK canônico `~/workspace/android-sdk` (platform `android-36`, `build-tools/36.0.0`, `cmake/3.22.1`, **NDK 27.2.12479018** — o pin exigido).
- **Relay Maven estava MORTO** (sem processo; último log 2026-12-07 19:17; `curl 127.0.0.1:8899` → 000). Reiniciei o supervisor (`~/workspace/vyrax-build/run-relay.sh`, PID 3078, `python3 relay.py` PID 3080) — **deixado rodando** para a próxima tentativa. O relay responde 200 (verificado com `curl` e `urllib`, inclusive 16 requisições paralelas em 0,5 s, e o marker POM do AGP 9.5.0).
- **Download do wrapper falhou primeiro com PKIX** (`PKIX path building failed`, `gradle-9.6.0-bin.zip`). Causa: CA do egress rotativa (AGENTS.md). Re-extraí a CA atual via `openssl s_client -proxy hatch-egress-proxy:3128 -connect github.com:443 -showcerts`: o cert self-signed é `CN = Hatch Sandbox Egress CA, O = Hatch`, SHA-256 `F4:CA:DD:F5:AC:FE:77:E0:53:4F:EB:9D:C5:30:3F:D2:B2:84:7F:75:E6:E8:00:62:E7:82:F5:ED:41:CE:CB:E8`, importado no cacerts do Temurin como alias `hatch-sandbox-egress-ca-2026-12-09`. **Depois disso o Gradle 9.6.0 baixou 100%** (a senha do proxy nunca foi escrita em arquivo).
- Log da tentativa canônica preservado em `build-baseline-0.9.3.1-relay-failed.log`; log da tentativa direta em `build-baseline-0.9.3.1.log`.

### 6.2 As três tentativas (uma de cada vez, nunca em paralelo)

| # | Comando / rota | Resultado | Tempo |
|---|---|---|---|
| 1 | Comando canônico da missão (`./gradlew :app:testDebugUnitTest :app:lintDebug`, `GRADLE_USER_HOME=~/workspace/vyrax-build/gradle-home`, relay via `init.d/relay.gradle`) | **EXIT 1** — `Plugin [id: 'com.android.application', version: '9.5.0'] was not found` em todos os 6 repositórios (relay) | 2m20s |
| 2 | Mesmo comando + `--refresh-dependencies` (hipótese: cache negativo) | **EXIT 1** — mesmo erro | 6s (sem tráfego de rede) |
| 3 | Rota direta (novo `GRADLE_USER_HOME=~/workspace/nexcode-build-home`, sem `init.d` do relay, repos `https` via proxy de egress) | **EXIT 1** — mesmo erro, agora nos repos `Google` / `MavenRepo` / `Gradle Central Plugin Repository` diretos | 1m53s |

### 6.3 Causa raiz (CONFIRMADA, reproduzível)

O Gradle (Java) **não consegue falar com o relay**, embora o relay esteja vivo e servindo:

- `--info` (probe em `/tmp/gradle-probe.log`) mostra **11×** `I/O exception (java.net.SocketException) … ->http://127.0.0.1:8899: Connection reset` e o log do relay **não registra nenhuma requisição do Gradle** — as conexões morrem antes da request line chegar.
- Programa Java mínimo (`/tmp/JavaRelayTest.java`, `javac`/`java` do Temurin) reproduz o bloqueio em 3 APIs distintas (raw `Socket`, `HttpClient`, `HttpURLConnection`). O raw socket recebe, em vez da resposta do relay, a mensagem em texto puro:

  > `muse: Other TCP connections is turned off for this assistant. To allow it, ask the user to open Muse settings -> Permissions -> Direct network protocols and switch other_tcp from Deny to Ask.`

- No **mesmo instante**, `curl` e `python3 urllib` para a mesma URL retornam **200** — o bloqueio é específico a processos Java desta sessão de subagente.
- A tentativa 3 confirma o outro lado: Java via proxy de egress também não resolve artefatos Maven (1m53s de timeouts — o comportamento que o comentário do `relay.gradle` já previa: *"the build never needs Java TLS through the sandbox proxy (which resets it)"*). Só o download do wrapper (`services.gradle.org`) funciona via proxy.
- Conclusão: **o baseline exige uma sessão com `other_tcp` permitido** (o agente pai / sessão principal) ou que o mantenedor do projeto habilite `other_tcp` em *Muse settings → Permissions → Direct network protocols → Ask*. Nesta sessão, nenhuma variação de comando Gradle contorna o bloqueio — ele está abaixo do Gradle, no guard do sandbox.

### 6.4 O que falta para o baseline

Rodar, numa sessão com TCP direto liberado, exatamente:

```bash
cd ~/workspace/nexcode-studio-0.9.9 && ./gradlew :app:testDebugUnitTest :app:lintDebug --console=plain > ~/workspace/nexcode-studio-0.9.9/build-baseline-0.9.3.1.log 2>&1; echo "EXIT_CODE=$?"
```

com `JAVA_HOME=~/workspace/vyrax-build/jdk`, `ANDROID_HOME=~/workspace/android-sdk`, `GRADLE_USER_HOME=~/workspace/vyrax-build/gradle-home` (relay já rodando). Registrar: exit code real, nº de testes executados/passados/falhados, erros/warnings do lint, e hashes dos relatórios em `app/build/test-results/` e `app/build/reports/lint-results-debug.html`.

---

## 7. Notas de ambiente deixadas para a missão

- Relay Maven **reiniciado e deixado rodando** (supervisor PID 3078). Se cair, `~/workspace/vyrax-build/run-relay.sh` o revive; o cache de artefatos está em `~/workspace/vyrax-build/maven-relay-cache/` (o marker do AGP 9.5.0 já está cacheado).
- CA Hatch atual importada no cacerts do Temurin (`hatch-sandbox-egress-ca-2026-12-09`, fingerprint acima). Se a CA rotacionar de novo, repetir a extração via `openssl s_client` (AGENTS.md) — **nunca colar a senha do proxy em arquivos**.
- Daemons Gradle parados ao fim (`--stop` nos dois `GRADLE_USER_HOME`); nenhum build ficou rodando.
- `~/workspace/nexcode-build-home/` (GRADLE_USER_HOME da tentativa direta) pode ser apagado — contém só distribuição Gradle 9.6.0 + caches de uma tentativa falha.
- `/tmp` é tmpfs de 512 MB — nada grande foi staged lá (só scripts de consulta e o `JavaRelayTest`).
