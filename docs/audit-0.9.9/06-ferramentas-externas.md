# 06 — Ferramentas externas de segurança — pesquisa e avaliação

**Missão:** NEXCODE Studio 0.9.9 — Etapa 2 (pesquisa, antes da implementação)
**Data:** 2026-12-09
**Autor:** pesquisador de ferramentas externas (subagente)
**Escopo:** somente pesquisa e testes de instalação/execução. Nenhum código foi modificado. Nenhum dado do projeto, credencial ou arquivo sensível foi enviado a serviço externo. Toda a pesquisa usou documentação pública e downloads de binários oficiais de ferramentas (verificados por SHA-256 quando o publicador fornece checksums).

## 0. Honestidade metodológica — o que foi executado de fato

| Item | Status nesta sessão |
|---|---|
| Gitleaks 8.28.0 | ✅ Instalado (binário oficial, SHA-256 conferido) e **executado** na árvore 0.9.9 |
| OSV-Scanner 2.7.0 | ✅ Instalado (binário oficial, SHA-256 conferido) e **executado**; + consulta direta à API OSV das 6 dependências diretas |
| Semgrep 1.188.0 (CE) | ✅ Instalado via pip em venv e **executado** (`p/kotlin` + `p/java` + `p/secrets`, 82 arquivos) |
| mobsfscan 0.4.3 | ✅ Instalado via pip e **executado** em `app/src` |
| MobSF completo | ❌ Não executado — exige Docker (ausente nesta VM) ou `pip install mobsf` pesado; ver §5 |
| JADX 1.5.6 / APKTool 3.0.3 | ❌ Não executados — exigem Java; **não há JDK/JRE nesta sessão da VM** (ver §0.1); avaliados só por documentação |
| CodeQL CLI | ❌ Não executado — bundle de ~1 GB + base Kotlin exige build Gradle (JDK/SDK ausentes aqui) + questão de licença; ver §7 |
| OWASP Dependency-Check | ❌ Não executado — plugin Gradle, exige build (JDK/SDK); avaliado por documentação |
| Play Integrity API | ❌ Não testável sem Play Console / Google Cloud — avaliado por documentação |
| MASVS / MASTG / Android docs / Keystore | 📖 Avaliados por documentação oficial (não são ferramentas executáveis) |

### 0.1 Limitação do ambiente desta sessão (importante)

- **Não há Java nesta VM nesta sessão:** `java` não está no PATH, não há pacotes `openjdk/*` instalados (`dpkg -l`), não há `/usr/lib/jvm`, SDKMAN ou `ANDROID_HOME`/`ANDROID_SDK_ROOT`. Busca por binário `java` em `/usr`, `/opt` e `/home` (profundidade 5) não achou nada. Isso **não** significa que o projeto não possa ser compilado aqui em geral — o `AGENTS.md` registra uso de JDK Temurin em builds anteriores — mas **nesta sessão** qualquer ferramenta que dependa de JVM (JADX, APKTool, MobSF completo, CodeQL/Java-Kotlin, Dependency-Check) não pôde ser rodada. Elas devem ser re-testadas numa sessão com JDK (ver recomendação §13).
- **RAM apertada:** 8 GB totais, ~0,6–1,0 GB livres durante os testes. Ferramentas pesadas (MobSF/Django, CodeQL) são arriscadas aqui.
- **Sem Docker, sem Go** (`which docker`, `go version`: ausentes). Isso fecha a via Docker do MobSF e o `go install` do OSV-Scanner/Gitleaks — mas ambos têm binário pré-compilado, que foi o caminho usado.
- **Rede:** saída para PyPI e GitHub Releases funcionou (via proxy da sandbox).

### 0.2 Fatos do projeto que moldam a avaliação (verificados por leitura, não por memória)

- **Não existe `gradle/libs.versions.toml`** na árvore 0.9.9. As dependências são declaradas inline em `app/build.gradle.kts` (sem version catalog). Qualquer scanner que espere `gradle.lockfile`/`libs.versions.toml` precisa de adaptação (ver §8).
- **OkHttp NÃO é usado.** O código foi deliberadamente migrado para `java.net.HttpURLConnection` (comentário em `app/src/main/java/com/x4r/nexcode/core/env/AndroidSdk.kt`: *"OkHttp was replaced by java.net.HttpURLConnection"*; `HttpAiProvider.kt`: *"Streaming AI provider over plain HttpURLConnection (no new dependencies)"*). Portanto a documentação de segurança do OkHttp **não se aplica** a este projeto; o que vale é a doc de `HttpsURLConnection` + Network Security Config do Android.
- **Dependências reais** (`app/build.gradle.kts`): Compose BOM `2025.09.01` (Compose 1.9.2 / Material3 1.4.0), `androidx.activity:activity-compose:1.10.1`, `activity-ktx:1.10.1`, Lifecycle `2.9.3`, **Shizuku API + provider `13.1.5`**, `org.tukaani:xz:1.10`, JUnit `4.13.2` (teste). AGP `9.5.0`, Kotlin `2.2.10`, `compileSdk`/`targetSdk` 36, `minSdk` 26, NDK `27.2.12479018` (PTY nativo via CMake). Pacote `com.x4r.nexcode`.
- **Rede:** `network_security_config.xml` já bloqueia cleartext por padrão (`base-config cleartextTrafficPermitted="false"`), com **exceção só para `localhost`** (debug local). `AndroidManifest.xml`: `allowBackup="false"`, `INTERNET`, provider Shizuku exportado (exigência da API Shizuku).
- **A árvore 0.9.9 NÃO é um repositório git** (`git status` → `fatal: not a git repository`). Isso limita o Gitleaks ao modo `dir` (sem histórico) até o projeto ganhar versionamento.
- **Sem conta Play Console, sem publicação.** Qualquer ferramenta/serviço que exija Play Console está fora até a decisão de lançamento da 1.0.0.
- **Segredos no código:** o projeto já tem `SecretRedactor` e testes dedicados a ele; os 2 achados do Gitleaks foram falsos positivos em fixtures de teste (ver §6).

---

## 1. OWASP MASVS, MASTG e MASWE — o padrão de referência

**O que faz.** O projeto OWASP Mobile Application Security (MAS) é um tripé, não um documento só:

| Peça | Versão atual | Papel |
|---|---|---|
| **MASVS** (Mobile Application Security Verification Standard) | **v2.1.0** (jan/2024) | **O quê** verificar: 8 grupos de controles — STORAGE, CRYPTO, AUTH, NETWORK, PLATFORM, CODE, RESILIENCE, PRIVACY. Curto, lê-se numa tarde. |
| **MASWE** (Mobile Application Security Weakness Enumeration) | **v1.0.0** (ago/2026) | **Como falha**: catálogo de 78 fraquezas nomeadas (MASWE-0001 a MASWE-0078), a ponte entre o MASVS e o MASTG. |
| **MASTG** (Mobile Application Security Testing Guide) | **v2.0.0** (30/jun/2026) | **Como testar**: 193 testes (`MASTG-TEST-####`), 167 técnicas, 140 artigos de base, 72 boas práticas, 152 demos e 135 ferramentas indexadas. Cada teste tem Overview / Steps / Observation / Evaluation e link para o controle MASVS e a fraqueza MASWE correspondentes. |

Mudanças recentes relevantes: os perfis de verificação (L1, L2, R) **saíram do MASVS e hoje são definidos no MASTG** como "MAS profiles"; os checklists descarregáveis do MASVS foram **retirados em jul/2026** (o mapeamento controle → fraqueza → teste agora vive no MASTG). Site oficial: `mas.owasp.org`.

**Adequação ao NEXCODE.** Máxima — é o referencial que a própria Etapa 2 deveria usar como espinha dorsal da auditoria. Aplicação prática:
- **Perfil L1** (baseline, todo app) como meta do 0.9.9: controles de STORAGE (nada sensível em texto claro — o app já tem `SecretRedactor`; verificar SharedPreferences/`ProviderConfigStore`), CRYPTO (nada de SHA-1/MD5/ECB — ver achado §11), NETWORK (TLS + `network_security_config` já existente; pinning é L2), PLATFORM (componentes exportados — só o provider Shizuku, por exigência da API; `allowBackup=false` já ok), CODE (assinatura, `debuggable=false` no release).
- **Perfil L2/R** (RESILIENCE: root detection, anti-tamper, ofuscação) **não é meta realista agora**: o NEXCODE é um IDE local, sem backend próprio e sem dados de terceiros; o custo de implementar detecção de root/anti-repack supera o benefício. Registrar como decisão consciente, não como lacuna esquecida.
- Cada achado das ferramentas abaixo deve ser **mapeado para um MASVS-ID** no relatório de auditoria (ex.: SHA-1 → MASVS-CRYPTO / MASWE; cleartext localhost → MASVS-NETWORK-1).

**Limitações, custos e dependências.** Gratuito, aberto (CC BY-SA), sem instalação — é documentação. Limitação: é um guia, não um scanner; não gera achados sozinho. Exige julgamento humano para decidir o que é aplicável (ex.: controles de AUTH fazem pouco sentido num app sem contas de usuário — e o NEXCODE não tem login próprio).

**Funciona na VM?** Sim — é leitura. **Custo: R$ 0.**

---

## 2. Documentação oficial de segurança do Android + Android Keystore

**O que cobre.** `developer.android.com/privacy-and-security/`:
- **"Improve your app's security"** (best practices): TLS obrigatório, Network Security Config, permissões por assinatura, armazenamento, WebView, etc.
- **Páginas de risco** (ex.: *Cleartext communications*, categoria MASVS-NETWORK): HTTP é bloqueado por padrão desde API 28 para `URLConnection`/`OkHttp`/Cronet — o que cobre o `HttpURLConnection` do NEXCODE — e a doc recomenda o `NetworkSecurityConfig.xml` para exceções pontuais.
- **Android Keystore system** (`developer.android.com/privacy-and-security/keystore`): chaves geradas/armazenadas fora do processo do app, material nunca exportável, vínculo a TEE/StrongBox, restrição de uso (ex.: exigir autenticação do usuário). Verificação de hardware backing via `KeyInfo.getSecurityLevel()` (API 29+). **Atenção:** `EncryptedSharedPreferences` (Jetpack `security-crypto`) foi **descontinuada em abr/2025** — o caminho recomendado hoje é Keystore direto + AES-256-GCM manual.

**Adequação ao NEXCODE.** Alta e imediata:
- O app já segue a maior parte: cleartext bloqueado (exceto localhost), `allowBackup=false`.
- **Keystore é o item de maior valor para o 0.9.9**: o app guarda configurações de provedores de IA (inclui chaves de API do usuário — Groq/OpenAI etc. — em `ProviderConfigStore`). Hoje essas chaves vivem em SharedPreferences; o padrão correto é **chave AES-256-GCM no Android Keystore + dados cifrados** (ou, no mínimo, documentar que ficam em armazenamento interno privado do app, com o risco em rooted). É decisão de implementação da Etapa 3, mas a doc oficial é a referência normativa.
- **Certificate pinning** (Network Security Config `<pin-set>`): possível sem custo, mas tem custo operacional (backup pin + expiração planejada). Como o app fala com provedores de IA de terceiros e baixa SDKs, pinning total é frágil; avaliar por domínio na Etapa 3.

**Limitações/custos.** Gratuito, sem instalação. Limitação: doc não audita nada — é referência para escrever e revisar código.

---

## 3. Google Play Integrity API — ❌ NÃO APLICÁVEL AGORA

**O que faz.** Substituta do SafetyNet (desligado em jan/2025). O app pede um token ao Google Play Services; o **backend** valida o token junto ao Google e recebe vereditos de integridade do app (assinatura/origem Play), do dispositivo (root/emulador, Play Protect) e da conta. Biblioteca atual `com.google.android.play:integrity:1.6.0`, minSdk 23. Limite padrão: 10.000 requisições/dia por Cloud Project.

**Por que NÃO é aplicável agora (3 motivos independentes, qualquer um bastaria):**
1. **Exige Google Cloud + vínculo no Play Console.** A doc oficial (`developer.android.com/google/play/integrity/setup`) diz: todo app precisa de um Google Cloud Project com a API habilitada; o vínculo do projeto no Play Console é necessário para configuração, testes, relatórios e aumento de cota; aumento de cota exige o app **publicado no Google Play**. O proprietário **não tem conta Play Console** e o projeto não será publicado antes da 1.0.0.
2. **Exige backend.** A verificação **deve** acontecer no servidor, nunca só no cliente ("never trust a check the app performs on itself"). O NEXCODE **não tem backend** — é um IDE 100% local. Não há servidor para validar o token.
3. **O veredito "instalado pela Play" seria falso por definição** hoje: o app é distribuído por APK direto (sideload). A própria doc de terceiros registra: *"The App needs to be distributed from Google Play for Play Integrity to function correctly."*

**Custo.** Gratuito dentro da cota (10k req/dia), mas irrelevante: o custo aqui é a conta Play Console (US$ 25, única) + a decisão de publicar — fora do escopo do 0.9.9.

**Veredito: NÃO ADOTAR.** Reavaliar somente se/when houver (a) conta Play Console, (b) publicação na Play e (c) um backend para validar tokens. Enquanto isso, a alternativa local honesta é **não prometer atestação**: nenhuma checagem client-side (root detection, SafetyNet) resiste a um atacante com o APK — e o mobsfscan já sinaliza a ausência dessas proteções como "ausência de hardening", não como vulnerabilidade (ver §11).

---

## 4. MobSF (Mobile Security Framework) — adotar a versão leve, não a completa

**O que faz.** Plataforma open-source (GPLv3) de análise de apps móveis: **análise estática** (APK/IPA/APPX ou código-fonte — manifest, permissões, certificado, segredos, cripto fraca, componentes exportados) e **análise dinâmica** (roda o app instrumentado com Frida: tráfego, API monitor, bypass de pinning), com UI web + REST API para CI. Versão recente: **v4.5.x** (imagem Docker `opensecurity/mobile-security-framework-mobsf`).

**Adequação ao NEXCODE.** A estática é exatamente o que a auditoria 0.9.9 precisa sobre o APK final; a dinâmica é útil mas secundária (o app não tem backend para observar).

**Limitações e por que o completo NÃO rodou aqui:**
- **Docker é o caminho recomendado — e não há Docker nesta VM.** Sem ele, a instalação é `pip install mobsf` (Django + dezenas de dependências) + Java embutido para apktool/jadx.
- **RAM:** a VM tinha ~0,6–1,0 GB livres; o MobSF (Django + análise de APK) é pesado para esse envelope.
- **Dinâmica exige alvo com root:** AVD rooteado (imagem sem Play Store, API ≤ 30 para suporte pleno) ou Genymotion ou dispositivo físico rooteado — nada disso existe aqui; não há um dispositivo de teste com root disponível nesta auditoria; a análise dinâmica deve ser feita em um ambiente de teste dedicado.
- **Falsos positivos:** a própria documentação da comunidade recomenda tratar achados como "leads" a confirmar manualmente.

**Custo:** gratuito (open-source). **Serviço externo:** não — roda local (ou num host próprio).

**Veredito: ADOTAR PARCIALMENTE — via `mobsfscan` (§4.1), não o MobSF completo.** O MobSF completo fica como ferramenta de bancada opcional para quando houver Docker ou uma máquina com mais RAM + JDK; a análise dinâmica fica **diferida** (sem alvo rooteado disponível).

### 4.1 mobsfscan — a versão leve que FUNCIONOU (descoberta da pesquisa)

**O que faz.** CLI do mesmo projeto MobSF: aplica as regras de análise estática do MobSF ao **código-fonte** (Java, Kotlin, XML Android, Swift/Obj-C) usando Semgrep + `libsast`. Saídas: texto, JSON, SARIF, HTML. `pip install mobsfscan`, Python 3.10–3.14.

**Execução real nesta VM:** instalado **mobsfscan 0.4.3** no mesmo venv do Semgrep; scan de `app/src` concluído em <1 s, 10 grupos de regras (detalhes e triagem no §11).

**Adequação:** altíssima — é o MobSF estático sem Django, sem Docker, sem Java, sem APK. Ideal para rodar a cada auditoria e, se desejado, como gate manual antes de gerar o APK.

**Limitações:** só analisa fonte (não o APK compilado — não vê o que o build realmente empacota, nem o `.so` nativo do PTY); regras mais rasas que o MobSF completo; vários achados são "ausência de hardening" (informativos).

---

## 5. JADX e APKTool — úteis, mas bloqueados por falta de Java nesta sessão

| Ferramenta | O que faz | Versão recente |
|---|---|---|
| **JADX** (`jadx`, `jadx-gui`) | Descompila DEX → Java legível (+ recursos/manifest). `jadx -d out app.apk`. | **1.5.6** (jul/2026), Java 11+ 64-bit |
| **APKTool** | Decodifica APK → smali + recursos editáveis; **reconstrói** o APK (`apktool d` / `apktool b`). | **3.0.3** (jul/2026), Java 8+ |

**Adequação ao NEXCODE.** Alta para a auditoria do **artefato**: com o APK release em mãos, JADX mostra o que realmente foi empacotado (strings, chaves, endpoints, lógica de `SecretRedactor`, `HttpAiProvider`); APKTool mostra o manifest final e permite o ciclo patch-rebuild-resign para testar hipóteses (ex.: provar que um componente exportado é explorável). São as ferramentas que o MASTG lista no seu índice de ferramentas. Uso legítimo aqui: é o próprio app do projeto.

**Limitações:** ambas **exigem Java**; nenhuma das duas analisa `.so` nativo (o PTY do NEXCODE precisaria de Ghidra — fora do escopo); o Java do JADX é aproximado (não recompila); ofuscação (R8 — o projeto não indica usar) degradaria a leitura.

**Execução nesta VM: ❌ NÃO FOI POSSÍVEL.** Sem JDK/JRE (ver §0.1). Não é falha das ferramentas — é falta do pré-requisito no ambiente desta sessão.

**Custo:** gratuitas, open-source, locais. **Veredito: ADOTAR (condicional).** Instalar um JDK Temurin 17+ na VM (o mesmo usado nos builds Gradle) e rodar JADX sobre o APK 0.9.9 na Etapa 3. APKTool entra junto, no mesmo passo.

---

## 6. Semgrep — ✅ ADOTAR (executado com sucesso)

**O que faz.** SAST open-source (LGPL-2.1) por pattern-matching: 30+ linguagens, incluindo **Kotlin e Java**, regras da comunidade (3.000+) + regras próprias. Roda local, **por padrão o código nunca é enviado** (upload só na plataforma paga). `pip install semgrep` / `brew install semgrep`.

**Execução real nesta VM:** instalado **Semgrep 1.188.0** (venv `~/.venvs/semgrep`, ~389 MB com o mobsfscan junto). Scan de `app/src` (82 arquivos) com `--config=p/kotlin --config=p/java --config=p/secrets`: **45 regras, 1 achado** (o SHA-1 de `AndroidSdk.kt:129`, ver §11). Detalhe operacional: `--config=auto` **falha quando métricas estão desligadas** ("Cannot create auto config when metrics are off") — usar configs explícitas (`p/kotlin` etc.) com `--metrics=off`, que é o comportamento desejado para não enviar telemetria.

**Adequação ao NEXCODE.** Alta: é o SAST mais barato de operar aqui — sem Java, sem build, sem conta. Cobre o que o Android Lint não cobre (padrões de segurança genéricos em Kotlin) e complementa o mobsfscan (regras MobSF vs. regras Semgrep).

**Limitações:** a Community Edition faz análise **de um arquivo por vez** (sem dataflow entre arquivos); as regras Pro, a análise cross-file, SCA e segredos avançados são da plataforma paga (gratuita até 10 contribuidores, mas é serviço externo com conta — **não adotar a plataforma**; usar só o CLI local). Regras Kotlin são menos numerosas que as de Java/Python.

**Custo:** CLI gratuito, local. **Veredito: ✅ ADOTAR** como SAST padrão do fluxo (comando documentado no §13).

---

## 7. CodeQL e GitHub Code Scanning — ❌ NÃO ADOTAR AGORA (dois bloqueios)

**O que faz.** CodeQL (GitHub) transforma o código num banco de dados e roda consultas de dataflow/taint tracking — a análise semântica mais profunda entre as ferramentas desta lista. Saída SARIF. O **GitHub Code Scanning** é a integração que roda isso no GitHub Actions e mostra alertas na UI do repositório.

**Bloqueio 1 — GitHub PROIBIDO.** O proprietário proibiu GitHub para este projeto até decidir lançar a 1.0.0 (sem repo, push, PR ou release). O Code Scanning **só existe dentro do GitHub**; sem repo, não há onde ligar. O fluxo "default setup" (ligar nas Settings) é impossível por definição.

**Bloqueio 2 — o CLI local também não é viável aqui, e tem custo de licença.** O CodeQL CLI *pode* rodar local (`codeql database create` + `database analyze`), e existe até um wrapper pip (`run-codeql`) que baixa o CLI. Mas: (a) o bundle tem ~1 GB e a base de dados Kotlin exige **observar o build Gradle** (JDK + Android SDK, ausentes nesta sessão; RAM livre ~0,6 GB); (b) **licença**: o CLI é gratuito só para pesquisa acadêmica e código open-source — rodar sobre código **privado** exige GitHub Code Security (US$ 30/committer/mês no Team/Enterprise). O NEXCODE é privado e sem GitHub: usar o CLI local sobre ele estaria fora da licença gratuita.

**Veredito: ❌ NÃO ADOTAR.** Reavaliar somente após a decisão de lançar a 1.0.0 (e, se o repo for público, o Code Scanning passa a ser gratuito e recomendado). Até lá, o Semgrep cobre o papel de SAST com profundidade menor, mas suficiente e legal.

---

## 8. Gitleaks — ✅ ADOTAR (executado com sucesso)

**O que faz.** Scanner de segredos open-source (Go): 200+ regras (AWS, GitHub tokens, Stripe, chaves genéricas, PEM...), varre **todo o histórico git** (um segredo commitado e apagado há um ano continua sendo achado), decodifica Base64/Hex, aceita regras TOML próprias, baseline e `.gitleaksignore`, saídas JSON/CSV/SARIF. Modos: `git` (histórico), `dir` (árvore), `stdin`, `protect --staged` (pre-commit).

**Execução real nesta VM:** binário oficial **8.28.0** baixado do GitHub Releases, **SHA-256 conferido** contra o `checksums.txt` oficial (`a65b5253…`), instalado em `~/.local/bin/gitleaks`. Scan `gitleaks dir .` na árvore 0.9.9: **1,22 MB varridos em 218 ms, 2 achados** — ambos `generic-api-key` em `app/src/test/java/com/x4r/nexcode/core/tools/PortedToolsTest.kt` (linhas 61 e 76). Triagem: são **falsos positivos** — fixtures sintéticas de teste do próprio `SecretRedactor` (strings de teste no formato de chave, usadas para provar que a redação funciona). Nenhum segredo real encontrado. Ação recomendada: adicionar `gitleaks:allow` nessas linhas ou um `.gitleaks.toml` com allowlist para o arquivo de teste, para o scan futuro ser limpo por padrão.

**Adequação.** Altíssima, e com um detalhe crítico para este projeto: o histórico do GIPSY mostrou que o ZIP-fonte completo já vazou chave de release em texto claro (`keystore.properties`) — o Gitleaks é exatamente a rede de proteção contra esse erro se repetir no NEXCODE. **Atenção:** a árvore 0.9.9 **não é um repo git**, então hoje só o modo `dir` funciona; o modo `git` (histórico) passa a valer quando o projeto ganhar versionamento — e é o modo mais importante, porque é o que pega segredos apagados depois.

**Limitações:** só acha segredos por padrão/regex — não acha vulnerabilidade de código nem dependência vulnerável; precisa de baseline/allowlist para não virar ruído (como os 2 FPs acima).

**Custo:** gratuito, local, binário único (~8 MB). **Veredito: ✅ ADOTAR** — rodar `gitleaks dir` a cada auditoria e, quando houver git, `gitleaks git` no histórico completo.

---

## 9. OSV-Scanner — ✅ ADOTAR com adaptação (executado com sucesso)

**O que faz.** CLI oficial do Google para o banco **OSV.dev** (agrega GHSA, PyPA, RustSec, Go vulndb, boletins de segurança Android, CVEs de distros, OSS-Fuzz...). Lê lockfiles/SBOMs (CycloneDX/SPDX) e imagens de container; saída SARIF. Instalação: binário, Homebrew ou `go install`.

**Execução real nesta VM:** binário oficial **2.7.0** (SHA-256 conferido: `160c6253…`), instalado em `~/.local/bin/osv-scanner`. Dois resultados:
1. `osv-scanner scan source -r .` na árvore → **"No package sources found"**. Esperado: o projeto **não tem lockfile** (sem `gradle.lockfile`, sem `libs.versions.toml`, sem SBOM). O OSV-Scanner **não lê `build.gradle.kts` solto** — ele precisa de lockfile/SBOM.
2. **Consulta direta à API OSV** (`api.osv.dev/v1/querybatch`, só nomes+versões públicos enviados) das 6 dependências diretas pinadas: **0 vulnerabilidades conhecidas** — `shizuku:api 13.1.5`, `xz 1.10`, `junit 4.13.2`, `activity-compose 1.10.1`, `compose-bom 2025.09.01`, `kotlin-stdlib 2.2.10`. **Caveat:** isso cobre só as diretas pinadas, não as transitivas (Compose traz dezenas de artefatos transitivos) — para as transitivas é preciso o grafo resolvido do Gradle.

**Adequação.** Alta, com uma adaptação obrigatória: gerar o inventário que ele consome. Opções (em ordem de preferência): (a) habilitar **Gradle lockfile** (`dependencyLocking`) e commitar o `gradle.lockfile` — aí o OSV-Scanner lê direto; (b) gerar **SBOM CycloneDX** no build (plugin `org.cyclonedx.bom`) e escanear com `osv-scanner --sbom`; (c) manter a consulta manual por API como foi feito aqui (frágil, só diretas). A opção (a) ou (b) é decisão da Etapa 3.

**Limitações:** precisa de rede para consultar `api.osv.dev` (envia nomes/versões de pacotes — metadados públicos, não código); sem lockfile/SBOM não acha nada sozinho; não avalia se a vulnerabilidade é alcançável no código (só lista a CVE).

**Custo:** gratuito, local (consulta a DB público). **Veredito: ✅ ADOTAR** (com lockfile ou SBOM — sem isso, o valor é parcial).

---

## 10. Documentação oficial das bibliotecas usadas

Como não há `libs.versions.toml` (ver §0.2), a tabela abaixo cobre as bibliotecas **reais** do `app/build.gradle.kts`. **OkHttp: não se aplica** (removido deliberadamente; ver §0.2).

| Biblioteca (versão pinada) | Doc oficial de segurança / notas | Relevância |
|---|---|---|
| **Jetpack Compose BOM 2025.09.01** (Compose 1.9.2, Material3 1.4.0) | Release notes AndroidX; sem guia de segurança próprio — o risco é CVE em artefato AndroidX (raro) | Baixa; cobrir via OSV-Scanner |
| **androidx.activity 1.10.1 / lifecycle 2.9.3** | Idem | Baixa; via OSV-Scanner |
| **Shizuku API/provider 13.1.5** (Apache-2.0) | `github.com/RikkaApps/Shizuku` — doc de uso; o ponto de segurança é o **provider exportado** (obrigatório) + o fato de que nenhuma ação privilegiada pode rodar sem gesto do usuário (já documentado no manifest) | **Média** — superfície IPC; revisar na auditoria de PLATFORM |
| **org.tukaani:xz 1.10** (Java) | Biblioteca XZ para Java. **Não confundir** com o xz Utils nativo (o backdoor XZ 5.6.0/5.6.1 foi no utilitário C, não nesta lib Java). Uso no NEXCODE: extração verificada de pacotes Debian no Pocket Linux | Baixa; 0 vulns no OSV (§9). Atenção: parsing de arquivos (zip-slip/path traversal) é o risco real — validar entradas |
| **JUnit 4.13.2** | Só em `testImplementation` — não vai para o APK | Irrelevante para o artefato |
| **Kotlin 2.2.10 / AGP 9.5.0 / Gradle 9.6.0** | Toolchain; manter atualizado é a mitigação (ex.: o build 0.3.0 já travou update de BOM por checagem de SDK — documentado em `BUILD_GUIDE.md`) | Via OSV/Dependency-Check |
| **NDK 27.2.12479018 + CMake 3.22.1 (PTY nativo)** | Código C/C++ portado do AndroidHarness — **não é coberto por Semgrep-Kotlin nem por mobsfscan-Kotlin**; precisaria de scanner C/C++ (Semgrep `p/c` cobre parcialmente; CodeQL C++ está fora pelo §7) | **Média** — anotar como lacuna de cobertura; revisão manual do `src/main/cpp` na auditoria |

---

## 11. Evidência consolidada dos scans executados (2026-12-09)

Ferramentas instaladas nesta sessão (persistem na VM): `~/.local/bin/gitleaks` (8.28.0), `~/.local/bin/osv-scanner` (2.7.0), venv `~/.venvs/semgrep/bin/{semgrep 1.188.0, mobsfscan 0.4.3}`. Relatórios brutos em `/tmp/` (`gitleaks-099.json`, `mobsfscan-099.json`, `semgrep-099.json`) — efêmeros; o conteúdo triado está abaixo.

### mobsfscan 0.4.3 em `app/src` — 10 grupos, 4 com arquivo

| Regra | Severidade | Triagem |
|---|---|---|
| `android_kotlin_hardcoded` (CWE-798) | WARNING | **Falso positivo.** Os 2 matches são chaves de SharedPreferences (`"configs"`, `"active_id"` em `ProviderConfigStore.kt:57-59`) — nomes de chave, não credenciais. |
| `android_kotlin_sha1` (CWE-327) | WARNING | **Real, mas contextualizado.** `AndroidSdk.kt:129`: `MessageDigest.getInstance("SHA-1")` para verificar o checksum do arquivo de SDK baixado (o repositório Google publica SHA-1), com HTTPS obrigatório + checagem de tamanho. SHA-1 é fraco contra colisão; o risco prático aqui é baixo (o atacante precisaria forjar um arquivo com o mesmo SHA-1 **e** passar pelo HTTPS), mas o ideal seria SHA-256 quando o repositório publicar — anotar como achado de baixa severidade / melhoria. |
| `android_manifest_domain_config_cleartext` (CWE-319) | INFO | **Conhecido e intencional.** Exceção de cleartext só para `localhost` no `network_security_config.xml`. Manter, documentado. |
| `android_task_hijacking2` (CWE-1021, StrandHogg 2.0) | — | **Provável falso positivo / regra desatualizada.** A regra dispara por "Activity exportada + targetSdk<29 + launchMode ≠ singleInstance". O NEXCODE tem `targetSdk 36` — a premissa da regra não se aplica. A `MainActivity` exportada é o launcher normal. Confirmar na revisão de PLATFORM, mas não tratar como vulnerabilidade. |
| `android_certificate_transparency`, `android_prevent_screenshot`, `android_root_detection`, `android_safetynet`, `android_ssl_pinning`, `android_tapjacking` | INFO (ausência) | **Ausências de hardening, não vulnerabilidades.** `safetynet` é regra obsoleta (SafetyNet desligado jan/2025; o substituto é Play Integrity — inaplicável, §3). As demais são perfil L2/R (RESILIENCE): fora da meta do 0.9.9 (ver §1). Pinning e anti-screenshot podem ser decididos na Etapa 3; root detection, não. |

### Semgrep 1.188.0 — 45 regras, 82 arquivos, 1 achado
- `kotlin.lang.security.use-of-sha1.use-of-sha1` (WARNING) em `AndroidSdk.kt:129` — **o mesmo SHA-1 do mobsfscan** (convergência entre ferramentas). Nenhum outro achado; `p/secrets` não sinalizou nada (os fixtures de teste que o Gitleaks marcou não são segredos para o Semgrep).

### Gitleaks 8.28.0 — 2 achados, ambos falsos positivos (fixtures de teste do `SecretRedactor`)
### OSV-Scanner / API OSV — 0 CVEs nas 6 dependências diretas pinadas (transitivas não cobertas — ver §9)

**Leitura geral:** o código-fonte não apresenta segredo real vazado nem dependência direta vulnerável conhecida; o único achado técnico repetido entre duas ferramentas é o SHA-1 de verificação de download — baixa severidade, com contexto atenuante. As demais sinalizações são falsos positivos ou ausências de hardening de perfil L2.

---

## 12. Tabela comparativa

| Ferramenta | O que faz | Adequação NEXCODE | Custo | Local? | Funciona nesta VM? | Veredito |
|---|---|---|---|---|---|---|
| **MASVS / MASTG / MASWE** | Padrão + guia de testes (o quê / como testar) | Espinha dorsal da auditoria; perfil L1 como meta | Grátis | Sim (docs) | ✅ | **ADOTAR** |
| **Docs oficiais Android + Keystore** | Referência normativa (TLS, NSC, Keystore, StrongBox) | Base para Keystore (chaves de API) e rede | Grátis | Sim | ✅ | **ADOTAR** |
| **Play Integrity API** | Atestação app+dispositivo via Google | Exige Play Console + backend — ambos inexistentes | Grátis na cota | Não (Google) | ❌ | **NÃO ADOTAR** |
| **MobSF completo** | SAST+DAST de APK, UI web, API REST | Estática ideal; dinâmica sem alvo rooteado | Grátis | Sim | ❌ (sem Docker; RAM) | **DIFERIR** (bancada futura) |
| **mobsfscan** | Regras MobSF sobre o fonte (CLI) | SAST leve, sem Docker/Java | Grátis | Sim | ✅ executado | **ADOTAR** |
| **JADX** | DEX → Java legível | Auditoria do APK final | Grátis | Sim | ❌ (sem Java) | **ADOTAR** (c/ JDK) |
| **APKTool** | APK → smali/recursos + rebuild | Manifest final, prova de explorabilidade | Grátis | Sim | ❌ (sem Java) | **ADOTAR** (c/ JDK) |
| **Semgrep CE** | SAST pattern-matching (Kotlin/Java/...) | SAST padrão, sem build | Grátis (CLI) | Sim | ✅ executado | **ADOTAR** |
| **CodeQL + Code Scanning** | SAST semântico (dataflow) | Profundo, mas exige GitHub + licença p/ código privado | US$ 30/committer/mês (privado) | CLI sim / Scanning não | ❌ (bundle+build) | **NÃO ADOTAR** |
| **Gitleaks** | Segredos no git / diretório | Rede contra vazamento de chave (lição GIPSY) | Grátis | Sim | ✅ executado | **ADOTAR** |
| **OSV-Scanner** | CVEs em dependências (DB OSV.dev) | SCA ideal, mas exige lockfile/SBOM | Grátis | Sim* | ✅ executado (parcial) | **ADOTAR** (c/ lockfile ou SBOM) |
| **OWASP Dependency-Check** (extra) | CVEs em dependências via plugin Gradle (DB NVD) | Alternativa/complemento ao OSV; precisa de NVD API key p/ não ser limitado | Grátis | Sim | ❌ (exige build) | **AVALIAR** na Etapa 3 (vs. OSV) |
| **Android Lint** (extra, já usado) | Lint oficial Android (segurança, manifest, WebView...) | Já é baseline: 0.3.0 teve 0 erros/37 warnings | Grátis | Sim | ✅ (via Gradle, c/ JDK) | **MANTER** |

\* OSV-Scanner consulta `api.osv.dev` (só nomes/versões de pacotes — metadados públicos, não código).

---

## 13. Recomendação final — o fluxo de segurança do NEXCODE

### Adotar agora (Etapa 2/3, sem custo, sem conta, sem GitHub)

1. **MASVS L1 como checklist da auditoria** — mapear cada achado para um MASVS-ID/MASWE-ID; declarar L2/R fora de escopo por decisão, não por omissão.
2. **Android Lint** (já usado) — manter como gate de build.
3. **Semgrep CE** — SAST padrão sobre o fonte:
   ```
   ~/.venvs/semgrep/bin/semgrep --config=p/kotlin --config=p/java --config=p/secrets --metrics=off --json -o <relatorio>.json app/src
   ```
   (Não usar `--config=auto` com métricas desligadas — falha; ver §6.)
4. **mobsfscan** — segunda opinião estática com as regras MobSF:
   ```
   ~/.venvs/semgrep/bin/mobsfscan app/src --json -o <relatorio>.json --type android
   ```
5. **Gitleaks** — segredos, a cada auditoria (e no histórico git quando houver):
   ```
   gitleaks dir . --report-format json --report-path <relatorio>.json
   ```
   + allowlist/`gitleaks:allow` nos 2 fixtures de teste do `SecretRedactor` para zerar o ruído.
6. **OSV-Scanner** — SCA, após gerar o inventário: habilitar Gradle lockfile **ou** SBOM CycloneDX no build; até lá, repetir a consulta manual à API OSV das dependências pinadas a cada auditoria (as transitivas ficam descobertas — registrar como lacuna conhecida).
7. **Docs Android + Keystore como referência normativa** da Etapa 3 — em especial: migrar as chaves de API dos provedores para **Keystore + AES-256-GCM** e decidir sobre pinning por domínio.

### Adotar com pré-requisito (próxima sessão com JDK Temurin 17+)

8. **JADX + APKTool sobre o APK 0.9.9 release** — a auditoria do artefato (não só do fonte): verificar o que realmente foi empacotado, o manifest final e a ausência de segredos no DEX. É o passo que falta para fechar o §11 com o binário.
9. **OWASP Dependency-Check** — avaliar contra o OSV-Scanner quando o build Gradle estiver disponível (um dos dois basta; o OSV já está instalado e é mais leve — o Dependency-Check só se justifica se trouxer cobertura que o OSV não der, e ele exige NVD API key para não ser estrangulado).

### NÃO adotar (com motivo)

- **Play Integrity API** — exige Play Console + backend; o NEXCODE não tem nenhum dos dois (§3). Reavaliar só na decisão de lançamento 1.0.0.
- **CodeQL / GitHub Code Scanning** — GitHub proibido + licença do CLI não cobre código privado sem Code Security pago (§7). Reavaliar se o repo for tornado público na 1.0.0.
- **MobSF completo (Docker) / análise dinâmica** — sem Docker, sem RAM folgada e sem alvo rooteado nesta VM; o `mobsfscan` cobre a parte estática. A dinâmica (Frida + emulador rooteado) fica como trabalho futuro explícito, não como promessa.
- **Plataforma paga do Semgrep** (conta em semgrep.dev) — o CLI local basta; nada de código em serviço externo.

### Pipeline mínimo reproduzível (ordem sugerida por auditoria)

```
1. ./gradlew lint                    # Android Lint (com JDK)
2. semgrep  (p/kotlin + p/java + p/secrets)   # SAST fonte
3. mobsfscan app/src                 # regras MobSF sobre o fonte
4. gitleaks dir .                    # segredos (git, quando houver)
5. osv-scanner (lockfile/SBOM)      # CVEs em dependências
6. jadx + apktool sobre o APK       # auditoria do artefato (com JDK)
7. Mapear tudo para MASVS/MASWE     # relatório final
```

### Pendências registradas (não são falhas desta pesquisa)

- JDK/SDK ausente **nesta sessão** da VM — re-testar JADX/APKTool/Dependency-Check numa sessão com o JDK Temurin dos builds.
- Sem lockfile/SBOM, a cobertura de CVEs é só das dependências diretas; transitivas descobertas até a Etapa 3 decidir o inventário.
- O código C/C++ do PTY (`src/main/cpp`) não é coberto por nenhuma ferramenta adotada acima — revisão manual na auditoria.
- O SHA-1 de `AndroidSdk.kt:129` é o único achado técnico repetido — decisão de correção/mitigação cabe à Etapa 3 (ideal: SHA-256 quando o repositório Google publicar; hoje o repositório publica SHA-1).
