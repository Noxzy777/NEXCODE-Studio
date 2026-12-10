> Historical pre-1.0.0 engineering report. This file documents the 0.9.9 development snapshot and is retained for traceability. It is not a current test report or a description of the 1.0.0 release.

# AUDITORIA FINAL — NEXCODE Studio 0.9.9

### 1. RESUMO EXECUTIVO (5 linhas)
- Fonte de entrada íntegra: 185 arquivos; SHA-256 de origem conferido.
- Versão mantida exatamente em `0.9.9` (`versionCode=14`), sem bump.
- Três problemas de segurança/consistência foram corrigidos em cinco arquivos existentes.
- Um novo arquivo de teste foi adicionado; sete casos de teste novos no total.
- Build, JUnit completo, lint e validação no dispositivo Android físico permanecem pendentes por bloqueio de ambiente.

### 2. ✅ CONCLUÍDO (100%)

- `app/src/main/java/com/x4r/nexcode/INexcodeService.kt:124-134` — gate Binder passou a negar por padrão (`isCallerAllowed() = false`); a implementação produtiva continua fazendo sua comparação de UID.
- `app/src/main/java/com/x4r/nexcode/feature/shizuku/NexcodeUserService.kt:221-245, 353-382, 677-685` — cwd obrigatório para execução privilegiada normal; rejeita nulo/vazio/NUL/relativo; policy usa o caminho canônico; `ProcessBuilder` recebe o diretório canônico; a exceção para probe interno de identidade foi preservada.
- `app/src/main/java/com/x4r/nexcode/feature/shizuku/NexcodeShizukuManager.kt:219-235` — o caminho canônico usado no preflight é o mesmo passado ao Binder.
- `app/src/main/java/com/x4r/nexcode/core/storage/KeystoreProviderKeyVault.kt:122-158, 223` — o marcador AAD é limpo antes do sweep e só marca sucesso depois da verificação AES-GCM com AAD em todas as entradas; fallback legado mantido.
- `app/src/test/java/com/x4r/nexcode/feature/shizuku/ShizukuServiceTest.kt` — quatro regressões/casos ajustados para o gate padrão e cwd obrigatório/absoluto.
- `app/src/test/java/com/x4r/nexcode/core/storage/AadMigrationStatusTest.kt` — três casos adicionados para agregação do status de migração.
- Integridade do ZIP original, parse dos 7 XMLs, parse dos 2 TOMLs, sintaxe `bash -n` de `gradlew` e três casos isolados da agregação AAD verificados.
- Nenhuma dependência adicionada; nenhum arquivo original removido; README, changelog, roadmap e documentos históricos mantidos em leitura somente.

### 3. 🟡 PARCIALMENTE ADICIONADO

- **Build e validação Android** — arquivos: `gradlew`, `app/build.gradle.kts`, `gradle/libs.versions.toml`. A configuração foi inspecionada e o wrapper requer Gradle 9.6.0; falta baixar a distribuição e instalar SDK/NDK para executar build, lint e testes. Motivo: `UnknownHostException: services.gradle.org` e ausência de Android SDK/NDK. Recomendação: rodar `testDebugUnitTest`, `lintDebug`, `assembleDebug` e `assembleRelease` em ambiente compatível.
- **Regressões Shizuku** — arquivo: `app/src/test/java/com/x4r/nexcode/feature/shizuku/ShizukuServiceTest.kt`. Casos adicionados e inspecionados; falta executar JUnit e testar Binder/Shizuku real. Motivo: Gradle e aparelho não disponíveis. Recomendação: executar os casos em Gradle e no dispositivo Android físico.
- **Migração AAD** — arquivos: `KeystoreProviderKeyVault.kt` e `AadMigrationStatusTest.kt`. A verificação criptográfica por entrada está implementada e a agregação foi testada isoladamente; falta validar o Android Keystore, SharedPreferences e dados legados reais no dispositivo. Recomendação: testar chave AAD atual, entrada legada, falha de gravação, ciphertext corrompido e interrupção/reinício.
- **Ferramentas de análise** — Semgrep, Gitleaks, OSV-Scanner e mobsfscan não foram executados. A varredura heurística local encontrou somente canários sintéticos e fixtures de redaction; isso não substitui as ferramentas oficiais. Recomendação: executar as ferramentas em ambiente equipado e guardar os relatórios.
- **Dispositivo** — Shizuku/UID, PRoot, PID/reflection, StrongBox, GPG Termux, timeout/cancelamento de build, provider deadline e SPKI pins seguem pendentes. Recomendação: seguir os gates de 1.0.0 em `docs/ROADMAP.md`.

### 4. ⛔ NÃO TOCADO (e por quê)

- `versionName`, `versionCode`, `package.json`/equivalentes e qualquer identificador de versão — preservados por regra; `0.9.9`/`14` confirmado.
- Dependências, versões de dependências, wrapper Gradle e SDK pins — não alterados; não havia base de build executável para justificar upgrade.
- Arquitetura, navegação, telas, armazenamento, arquivos de UI, assets e estrutura preexistente — não modificados porque não eram necessários para os três defeitos identificados.
- `README.md`, `CHANGELOG.md`, `docs/ROADMAP.md`, `SECURITY.md` e demais documentação histórica — consultados e mantidos somente leitura.
- Os sete relatórios antigos em `docs/audit-0.9.9/` — preservados; parte do conteúdo refere-se a uma fonte base 0.9.3.1 e não foi reescrita para aparentar uma auditoria nova.
- APKs, assinatura e keystore — não gerados nem incluídos; build indisponível e nenhum segredo de assinatura fornecido dentro da árvore.
- Publicação, tags e push GitHub — nada publicado ou enviado.

### 5. 🔐 REGRAS RESPEITADAS

- **Versão inalterada:** `versionName=0.9.9`, `versionCode=14`.
- Estrutura de diretórios original preservada; zero remoções; cinco arquivos existentes modificados; um teste novo; dois relatórios QA adicionados na raiz conforme solicitado.
- Nenhuma dependência nova ou alteração de versão de dependência.
- Nenhum build output, APK, keystore ou arquivo de assinatura foi inserido no projeto/ZIP final.
- Alterações limitadas aos três problemas verificados e aos testes de regressão correspondentes.
- Nenhum push, tag, release ou publicação.

### 6. 📊 MÉTRICAS

- Arquivos da entrada varridos/inventariados: **185**.
- Arquivos do projeto após correção (antes dos dois relatórios): **186**.
- Arquivos existentes alterados: **5**.
- Arquivos de teste novos: **1**.
- Arquivos removidos: **0**.
- Problemas corrigidos: **3** (2 altos, 1 médio, classificação desta auditoria).
- Declarações `@Test` descobertas: **403** na entrada; **410** após adição de 7 casos.
- XML parse: **7/7**; TOML parse: **2/2**; `bash -n gradlew`: **PASS**; teste isolado de agregação AAD: **3/3 casos**.
- Gradle/JUnit, lint, APK e análise estática com Semgrep/Gitleaks/OSV/mobsfscan: **não executados**.
- Warnings de lint: **não mensuráveis nesta sessão**, pois Android Lint não iniciou.
- Tempo de execução: **aprox. 15–20 minutos**, estimativa operacional da sessão, sem telemetria precisa.

### 7. 🔮 PRÓXIMOS PASSOS RECOMENDADOS

1. Em host com internet, JDK compatível e Android SDK/NDK pinados, executar `./gradlew testDebugUnitTest lintDebug assembleDebug assembleRelease`; revisar e corrigir eventuais falhas sem alterar a versão.
2. Executar os 410 testes JUnit e confirmar que os novos testes passam na configuração real do Gradle.
3. Instalar o APK debug no dispositivo Android físico e validar Shizuku com cwd omitido, relativo, fora do workspace, permitido e scratch; confirmar que o probe de identidade continua funcionando.
4. Testar migração AAD com dados legados reais e interrupção entre o início e o fim do sweep; só considerar a futura remoção do fallback sem AAD depois de comprovação em dados reais.
5. Completar os testes de StrongBox, PRoot, PID/reflection, GPG Termux, cancelamento/timeout do build, provider deadline e pins SPKI.
6. Revisar os gates planejados para 1.0.0 no `docs/ROADMAP.md`. **Não aplicar bump de versão nesta iteração.**
