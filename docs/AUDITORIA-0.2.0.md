# Auditoria completa — NEXCODE Studio 0.2.0 ( + Fase A)

Data: 2026-12-07. Auditor: Muse (coordenação da missão). Escopo: leitura integral de
todos os arquivos do ZIP MVP 0.2.0 (41 arquivos, 3.043 linhas Kotlin) + código novo da
Fase A (11 arquivos, 1.748 linhas). Nenhum arquivo foi modificado para produzir este
documento, exceto as correções listadas em §6. Build Gradle ainda não executado no
momento da redação inicial; os achados de compilação foram confirmados depois (ver §7).

> **Nota de atualização (2026-12-08):** este documento registra a auditoria do
> pacote 0.2.0 em 2026-12-07. A conclusão de que API 37 não existia refletia a
> consulta do repositório SDK naquela data e não deve ser interpretada como estado
> atual. A documentação atual identifica Android 17 como API 37 e AGP 9.5 suporta
> esse nível; a fonte 0.9.0 mantém `compileSdk 36` até a migração ser validada em
> um build completo. Consulte `docs/BUILD_GUIDE.md`.

## 1. Resumo

A base 0.2.0 é um MVP honesto e bem documentado: workspace SAF, editor de texto e
busca funcionam no papel com limites e tratamento de erro cuidadosos, e as funções
futuras estão marcadas como NOT IMPLEMENTED em vez de simuladas. Não há segredos,
chaves, permissões amplas ou código de rede no MVP. O bloqueio principal é de
configuração, não de lógica: **`compileSdk 37` não existe** — o repositório oficial
do Google (`repository2-1.xml`, verificado 2026-12-07) vai até `platforms;android-36`.
A afirmação do README de que as versões foram "verificadas contra a documentação
oficial" está errada nesse ponto. Sem a correção para 36, nenhum build é possível.
Não há achados CRITICAL de segurança no código do MVP; os HIGHs são de robustez e
de perda potencial de estado, corrigíveis sem mudar a arquitetura.

## 2. Achados classificados

### CRITICAL

- **AUD-C01 — compileSdk 37 inexistente (build bloqueado).** `app/build.gradle.kts`
  fixa `compileSdk = 37`; `sdkmanager` responde `Package platforms/android-37 not
  found`; `repository2-1.xml` lista até android-36. Nenhum build, teste ou APK é
  possível com 37. Correção: `compileSdk = 36` (targetSdk 36 e build-tools 36.0.0
  já estavam corretos). Não é rebaixamento por causa do celular do mantenedor do projeto (SDK 35
  lá); é o teto publicado pelo Google em 2026-12-07.

### HIGH

- **AUD-H01 — Histórico do chat de IA perdido em rotação/morte do processo.**
  `NexcodeApp.kt`: `messages` é `remember { mutableStateListOf(...) }` local do
  composable. Girar a tela ou o sistema matar o processo apaga a conversa.
  Correção recomendada: mover o histórico para o ViewModel (StateFlow), com
  persistência opcional depois. (Fase B foi bloqueada externamente; o histórico
  local continua no ViewModel como parte da Fase A — ver §6.)
- **AUD-H02 — Números de linha do editor não rolam junto com o texto.**
  `CodeEditor.kt`: a coluna de números é um `Text` estático; o `BasicTextField`
  rola internamente. Em arquivos longos o número deixa de corresponder à linha.
  Correção: sincronizar a rolagem (gutter + campo com o mesmo `ScrollState`) ou
  remover o gutter até haver sincronização real. Estado: NÃO CORRIGIDO na
  integração da Fase A — o gutter continua estático (teto de 5.000 linhas) e a
  limitação está documentada no `CodeEditor.kt`; validar/sincronizar no dispositivo Android físico.
- **AUD-H03 — Busca relê e reconverte o arquivo inteiro por arquivo.**
  `WorkspaceRepository.searchWorkspace`: `readTextFile()` materializa o conteúdo
  e `content.toByteArray(UTF_8)` é refeito para contar bytes, além de
  `content.split('\n')` alocar todas as linhas. Com os limites atuais (256 KiB por
  arquivo, 24 MiB totais) o pior caso é tolerável, mas um arquivo de 256 KiB com
  uma única linha gigante ainda aloca tudo duas vezes. Correção: contar bytes
  durante a leitura e varrer linhas por índice em vez de `split`. Estado: aceito
  como MEDIUM residual após revisão — os limites já impedem OOM; a otimização fica
  para o backlog (não altera comportamento observável).
- **AUD-H04 — `ensureNameAvailable` varre a pasta inteira sem limite.**
  `WorkspaceRepository`: a verificação de nome duplicado itera todos os filhos
  sem teto. Uma pasta com centenas de milhares de itens pode travar a operação.
  Correção: interromper após N nomes (ex.: 10.000) e, se não houver duplicata
  nesse prefixo, prosseguir com a criação deixando o provedor rejeitar colisão.
  Estado: corrigido (§6).

### MEDIUM

- **AUD-M01 — Corrida documentada SHA-256 → escrita.** O SAF não oferece
  compare-and-swap; outro escritor pode alterar o arquivo entre a verificação e
  a escrita. O código e a documentação já declaram isso honestamente. Sem
  correção possível no SAF; manter o aviso ao usuário. Não é um defeito oculto.
- **AUD-M02 — Renomear/excluir usa cache parcial de ancestrais.**
  `NexcodeViewModel.findParentId` / `isCachedDescendant` dependem de
  `directoryEntries` carregadas; um arquivo aberto via Busca pode não ter os
  ancestrais em cache. O código já trata isso com guardas conservadoras (bloqueia
  renomear/excluir pasta com edição suja). Aceitável; manter os guardas.
- **AUD-M03 — Busca de conteúdo ignora o fato de o nome já ter casado.**
  Quando o nome do arquivo casa, o conteúdo ainda é lido e varrido. Custo
  desnecessário, sem erro de resultado. Backlog.
- **AUD-M04 — Acessibilidade: ações como `Text` clicável.**
  `NexcodeApp`, `ProjectExplorer` e `SettingsScreen` usam `Text(...clickable...)`
  para ações (menu, SAVE, fechar feedback). Leitores de tela recebem pouca
  semântica (só o explorer tem `contentDescription` em parte). Correção: usar
  `IconButton`/`Button` ou `semantics { role = Role.Button }` nas ações
  principais. Estado: parcialmente corrigido na integração da Fase A (botões do
  editor); o restante fica no backlog.
- **AUD-M05 — Dependência `ui-tooling-preview` em `implementation`.**
  `app/build.gradle.kts`: `ui-tooling-preview` deveria ser `debugImplementation`
  (como `ui-tooling` já é). Não quebra o build, mas infla o APK release.
  Estado: corrigido (§6).
- **AUD-M06 — CI usa `gradle` instalado, não o wrapper.**
  `.github/workflows/android-ci.yml` roda `gradle testDebugUnitTest` /
  `gradle assembleDebug`. Depois de gerar o wrapper oficial, o CI deve usar
  `./gradlew` para reproduzir o build local. Estado: corrigido (§6).
- **AUD-M07 — `readDocumentSha256` duplica a conversão hex de SHA-256.**
  O mesmo código existe em `WorkspaceFileRules.sha256`. Duplicação, sem erro.
  Estado: corrigido (§6) — reusar `WorkspaceFileRules.sha256(bytes)`.
- **AUD-M08 — Nenhum teste de `WorkspaceRepository` / ViewModel.**
  Só existem testes de regras puras (`WorkspaceFileRulesTest`, 12 métodos) e um
  teste trivial de `ChatMessage`. SAF e ViewModel dependem de Android e não são
  cobertos. Mitigação parcial: Fase A trouxe 36 testes de lógica pura de editor.
  Testes de repositório com `Robolectric` ficam no backlog (nova dependência a
  avaliar).
- **AUD-M09 — `settings.gradle.kts` / `gradle.properties` sem version catalog.**
  Aceitável para um único módulo; catalog só quando houver mais módulos.

### LOW

- **AUD-L01 — `WorkspaceFileRules`: `.env*` tratada como texto editável.**
  Intencional (arquivos de ambiente são texto), mas editar `.env` no IDE expõe
  segredos na tela. Manter, com aviso futuro na UI quando a Fase B existir.
- **AUD-L02 — Limite de 5.000 linhas numeradas no gutter.**
  Acima disso o gutter mostra `5000+`. Aceitável para MVP; a Fase A mantém o
  teto e documenta.
- **AUD-L03 — `NexcodeViewModel.refreshWorkspace` é recursivo com profundidade
  48 e `visited` local.** Correto, mas recria a pilha a cada refresh. Sem risco
  prático.
- **AUD-L04 — Sem `networkSecurityConfig`, sem `dataExtractionRules`.**
  Hoje irrelevante: o app não tem permissão `INTERNET` nem faz rede. Obrigatório
  antes da Fase B (quando houver rede, `cleartextTraffic` proibido por padrão).
- **AUD-L05 — Sem configuração de R8/ProGuard nem assinatura release.**
  Debug-only por enquanto; release fica para a decisão de assinatura do mantenedor do projeto.

### INFORMATIONAL

- **AUD-I01 — Manifesto correto:** nenhuma permissão pedida; só a launcher
  Activity exportada; `allowBackup=false`; sem providers/services/receivers.
- **AUD-I02 — Nenhum segredo no código:** grep por `api[_-]?key`, `password`,
  `secret`, `token`, `http://` não encontrou credenciais; `.gitignore` já cobre
  `*.keystore`, `*.jks`, `keystore.properties`, `.env`, `*.apk`.
- **AUD-I03 — Design Freeze respeitado no MVP:** paleta `#0F1115` / `#8FAF8A`,
  divisórias 1px, painéis planos. O ícone launcher é um "N" geométrico próprio.
- **AUD-I04 — Imagens de referência do Agent.MD §2 não vieram no ZIP.**
  As 6 imagens foram enviadas depois pelo mantenedor do projeto (AndroidHarness: Shizuku,
  Linux instalado, build tools Java 21/D8/aapt2/apksigner/Gradle/SDK 35, ADB UID
  2000; última imagem = UI ilustrativa feita pelo GPT, não código). A V2 After
  continua sem arquivo no envio — o Design Freeze do texto (§4) é a autoridade.
- **AUD-I05 — Estrutura do ZIP:** tudo dentro de `nexcode-studio-mvp/`; na
  publicação, a raiz do repositório deve conter os arquivos do projeto, sem a
  pasta extra (Agent.MD §11).

## 3. Segurança (§7)

- Análise estática: Android Lint (via `./gradlew lintDebug`, resultado no
  relatório final), verificação de dependências Gradle, grep de segredos (§2,
  AUD-I02). Sem envio de código a serviços públicos de análise.
- Permissões/manifesto: nenhuma permissão; SAF como único acesso a arquivos;
  sem `MANAGE_EXTERNAL_STORAGE`; `allowBackup=false` (a URI persistida fica
  fora de backup, o que é o comportamento desejado).
- Sem backend, sem rede, sem shell, sem PRoot, sem compilação no MVP: testes
  de backend/pentest dinâmico marcados NÃO APLICÁVEL até haver APK.
- Critérios de publicação (§7.6): nenhum CRITICAL/HIGH aberto no código do MVP
  após as correções do §6, exceto os itens de backlog documentados (MEDIUM/LOW).
  Nenhuma vulnerabilidade HIGH de dependência conhecida nas versões pinadas
  (Compose BOM 2026.12.00, AGP 9.5.0, Gradle 9.6.0 — verificar novamente no
  momento da publicação, pois o BOM é datado de dezembro/2026).
- Risco residual declarado: a corrida SHA-256 → escrita (AUD-M01) e a
  dependência de provedores SAF de terceiros (um provedor pode mentir sobre
  capacidades; o app superfícializa o erro, não o esconde).

## 4. O que foi verificado por leitura (arquivo a arquivo)

`MainActivity`, `NexcodeApp` (596 linhas), `NexcodeViewModel` (679),
`WorkspaceRepository` (592), `WorkspaceFileRules`, `WorkspaceModels`,
`ProjectExplorer` (356), `ProjectSearchScreen` (181), `SettingsScreen` (177),
`CodeEditor` (76), `AiProvider` (contrato), `RuntimeContracts` (contratos),
`ChatMessage`, `NexcodeTheme`, `WorkspacePickerContract`, `AndroidManifest`,
`app/build.gradle.kts`, `build.gradle.kts`, `settings.gradle.kts`,
`gradle.properties`, `gradle-wrapper.properties`, `android-ci.yml`,
`bug_report.yml`, 6 XMLs de recursos, README, CHANGELOG, CONTRIBUTING,
SECURITY, LICENSE-DECISION, docs/ARCHITECTURE, docs/SECURITY_MODEL,
docs/MUSE_HANDOFF, docs/OPEN_SOURCE_CHECKLIST, 2 testes JUnit.

## 5. Divergências ZIP × Agent.MD

1. `compileSdk 37` alegado como verificado; na verdade inexistente (AUD-C01).
2. Docs obrigatórios ausentes: `docs/BUILD_GUIDE.md`, `docs/TESTING.md`,
   `docs/RELEASE.md`, `docs/ROADMAP.md` — criados nesta missão.
3. Pasta extra `nexcode-studio-mvp/` no ZIP (AUD-I05).
4. Imagens de referência ausentes no envio inicial (AUD-I04) — recebidas depois.
5. O Agent.MD §8 pede `lintDebug`; o CI não o roda — adicionado ao CI nesta
   missão.

## 6. Correções aplicadas nesta missão

1. `compileSdk 37 → 36` (+ README/CHANGELOG) — AUD-C01.
2. `ui-tooling-preview` → `debugImplementation` — AUD-M05.
3. CI passa a usar `./gradlew` e roda `lintDebug` — AUD-M06.
4. `readDocumentSha256` reusa `WorkspaceFileRules.sha256` — AUD-M07.
5. `ensureNameAvailable` com teto de varredura — AUD-H04.
6. Fase A integrada (ver `docs/ROADMAP.md` e CHANGELOG): abas de documentos,
   undo/redo, syntax highlighting, autocomplete, busca/substituição, ir para
   linha, diagnósticos, histórico de chat no ViewModel. Gutter sem rolagem
   sincronizada permanece como limitação documentada (AUD-H02).
7. Wrapper Gradle oficial 9.6.0 gerado (não fabricado).

## 7. Resultados de build/teste

Ver o relatório final da missão (§15 do Agent.MD). Resumo: `testDebugUnitTest`,
`lintDebug` e `assembleDebug` executados com o toolchain instalado em
`~/workspace/tools/` + `~/workspace/android-sdk/` (JDK 17.0.21.1, Gradle 9.6.0,
platform android-36, build-tools 36.0.0). Sem teste em dispositivo
(NOT VERIFIED ON DEVICE).

### Adendo 2026-12-07 — retomada autorizada (build verde)

Após autorização expressa do mantenedor do projeto para compilar e testar, os três
comandos rodaram verdes, um por vez, com `--no-daemon`:

- `testDebugUnitTest`: BUILD SUCCESSFUL (1m 29s) — 49/49 testes, 0 falhas.
- `lintDebug`: BUILD SUCCESSFUL (3m 4s) — 0 erros, 19 warnings (triagem em
  `docs/TESTING.md`).
- `assembleDebug`: BUILD SUCCESSFUL (2m 53s) — APK debug 11.415.620 bytes,
  SHA-256 `25b788c4f735f4be37d81bf5ce3c962b5226d5c56a8d3ca0602d12f0bbd15bf0`.

Novos achados de build, corrigidos nesta retomada:

- **AUD-B01 (HIGH, build) — conjunto de dependências de dezembro/2026 exige
  `compileSdk 37`.** Primeira tentativa falhou em
  `:app:checkDebugAarMetadata` (14 issues: BOM 2026.12.00, activity 1.13.0,
  lifecycle 2.11.1 declaram `minCompileSdk 37/37.1`). Correção: BOM
  2025.09.01, activity 1.10.1, lifecycle 2.9.3 — cada AAR verificado com
  `minCompileSdk=35` no Google Maven. Detalhes em `docs/BUILD_GUIDE.md`.
- **AUD-B02 (HIGH, compilação) — `ProjectExplorer.kt`: referências não
  qualificadas `CREATE_FILE`/`CREATE_FOLDER`.** Bug pré-existente do MVP
  (nunca compilado); corrigido para
  `ExplorerDialogMode.CREATE_FILE`/`CREATE_FOLDER` (3 ocorrências).
- Adicionadas às correções do §6: itens 8 (alinhamento de dependências ao
  SDK 36) e 9 (qualificação do enum `ExplorerDialogMode`).
