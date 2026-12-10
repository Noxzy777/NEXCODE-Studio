# Auditoria 0.9.9 — Terminal, Shell e Shizuku

- **Missão:** NEXCODE Studio 0.9.9, Etapa 1 — auditoria, somente leitura.
- **Árvore auditada:** `~/workspace/nexcode-studio-0.9.9/` (extraída do ZIP 0.9.3.1, 157 arquivos).
- **Escopo deste relatório:** terminal/PTY, execução de comandos e processos, `ShellPolicy`, Pocket Linux (proot), Shizuku (`INexcodeService` / `NexcodeUserService`), permissões de shell, ciclo de vida de processos.
- **Método:** leitura estática do código com rastreamento de chamadas e fluxos (`grep` + leitura integral dos arquivos do escopo). Nenhum arquivo foi modificado, nenhum build foi executado, nenhum teste em aparelho.
- **Convenção:** cada conclusão é marcada **CONFIRMADA** (código lido e rastreado) ou **SUSPEITA** (depende de comportamento em aparelho, de componente fora da árvore, ou de execução para provar).
- **Arquivos fora do escopo** (rede/IA, editor, storage geral) não foram auditados aqui, exceto onde o fluxo de execução os toca.

## 0. Resumo executivo

O terminal em si (PTY nativo + `TerminalSession`/`TerminalManager`) é bem construído e honesto sobre seus limites. O problema central está nas **camadas de contenção, que são pré-voo estático sobre texto — e furáveis por construção**:

1. **`ShellPolicy` é contornável de forma trivial e confirmada por leitura de código:** `sh -c 'rm -rf /'` passa (T-01), e qualquer comando bloqueado cabe num arquivo de script (`sh script.sh`, `python3 script.py`) cujo conteúdo nunca é inspecionado (T-04). A política só existe em dois pontos de enforcement — e um deles (`runPrivileged`) é código morto.
2. **O serviço Shizuku não tem nenhuma verificação no lado servidor:** `exec`, `spawnDetached`, `rootRead`/`rootWrite`/`rootList`, `killProcess` não verificam UID/pacote do chamador nem aplicam `ShellPolicy` (T-02). Quem detiver o binder tem exec arbitrário como shell (UID 2000) ou root (Sui), e `spawnDetached` ainda permite criar/anexar a arquivo arbitrário como shell/root via `logPath` (T-03).
3. **A "workspace" da política é o `filesDir` inteiro do app**, não o projeto do usuário — o terminal pode apagar o prefixo Pocket Linux e o SDK e ler os blobs do cofre de chaves (T-05).
4. **Pocket Linux não é isolamento:** proot não é sandbox; o guest roda com o UID do app e o `--isolated` depende do script `proot-distro` baixado em runtime, que não está na árvore auditada (T-08). O Build Engine executa o `gradlew` do projeto sem sandbox e sem timeout (T-07).

Em compensação, os instaladores (`.deb`, SDK) e o `stageWorkspace` têm contenção de paths, verificação de hash e limites bem implementados (ver §4).

**Modelo de ameaça que calibra as severidades:** nesta build **não existe executor de comandos do agente de IA** — `ShellPolicy.grantKey`/`isGranted` são código morto e nenhum código executa comandos do agente. Os únicos pontos de entrada de shell são (a) o usuário digitando/colando no terminal e (b) o Build Engine executando o projeto. Ou seja: hoje o "atacante" da `ShellPolicy` é o próprio usuário (ou texto colado, ou um projeto malicioso aberto no IDE). As severidades críticas abaixo valem como **contenção furada + prontidão para o agente privilegiado**: se `runPrivileged` for ligado à UI ou ao agente sem corrigir T-01/T-02, o blast radius vira shell/root.

## 1. Inventário do que foi inspecionado

| Arquivo | Linhas | O que foi lido |
|---|---|---|
| `app/src/main/cpp/pty.cpp` | 177 | `nativeStart` (fork/execve), `closeInheritedFds`, `nativeResize`, `nativeWaitFor`, `nativeForegroundGroup` |
| `app/src/main/java/com/x4r/nexcode/feature/terminal/Pty.kt` | 81 | `start`, `write`, `resize`, `signal`, `close` |
| `.../feature/terminal/TerminalManager.kt` | 209 | `openSession`, `openCommandSession`, backend PTY e pipe, `PipeBuffer` |
| `.../feature/terminal/TerminalSession.kt` | 108 | reader thread, wait thread, `terminate`, `paste`, `resize` |
| `.../feature/terminal/TerminalEmulator.kt` | 1106 | parser de escapes, `oscDispatch` (OSC 0/2/7/10/11), `onReply` |
| `.../feature/terminal/KeyEncoder.kt` | 103 | `key`, `char`, `paste` (bracketed paste) |
| `.../core/tools/ShellPolicy.kt` | 979 | `denyReason`/`deny`, `checkSandbox`, `checkSubCommand`, `expandVariables`, `extractTokens`, regexes, `grantKey`/`isGranted`, `SkillFolders` |
| `app/src/main/java/com/x4r/nexcode/INexcodeService.kt` | 388 | interface, `Stub.onTransact` (16 transações), `Proxy` |
| `.../feature/shizuku/NexcodeUserService.kt` | 531 | `exec`/`executeTracked`, `spawnDetached`, `killProcess`, `killTrackedProcess`, `killGroup`, `cleanOrphanGroup`, `reapZombies`, `pidOf`, `rootList/Read/Write`, `registerCommand`/`execRegistered`, `destroy`/`exit` |
| `.../feature/shizuku/NexcodeShizukuManager.kt` | 237 | `bindUserService`, `runPrivileged`, `parseResult`, allowlist de env, `refresh` |
| `.../feature/shizuku/RootFileOperations.kt` | 120 | `requireRoot`, `list`, `read`, `write` |
| `.../core/env/PocketLinuxRuntime.kt` | 94 | `prepare` (args do `proot-distro login`), `prootDistroEnvironment` |
| `.../core/env/PocketLinuxDistribution.kt` | 123 | `validateRootfs`, `guestShell`, `rootfs` |
| `.../core/env/PocketLinuxDistroInstaller.kt` | 116 | `install` (ProcessBuilder do `proot-distro install`) |
| `.../core/env/AndroidOnDeviceBuildEngine.kt` | 112 | `build`, `buildCommand`, `cancel`, env do Gradle |
| `.../core/env/AndroidBuildToolchain.kt` | 190 | `configureBuildTools`, `rewriteLauncher`, `repairLaunchers`, `javaHome` |
| `.../core/env/TermuxPackageInstaller.kt` | 248 | download do índice, SHA-256, `mergeStagedPrefix` |
| `.../core/env/DebArchiveInstaller.kt` | 346 | extrator `.deb`/tar/xz com contenção |
| `.../core/env/LinuxEnvironment.kt` | 169 | `PackageIndex.parse/resolve`, `TermuxLinkRewrite`, `LocalLinuxEnvironment.status` |
| `.../core/env/AndroidSdk.kt` | 254 | `AndroidSdkInstaller.installPlatform/download/extractPlatformArchive` |
| `.../ui/state/NexcodeViewModel.kt` | ~2400 | `sendTerminalInput` (L1936–1978), `rewriteGuestPath` (L88–91), `openTerminalSession` (L1902), `closeTerminalSession` (L1910), `openLinuxTerminalSession` (L2179), Shizuku (L1981–2000) |
| `.../ui/components/TerminalPanel.kt` | ~380 | envio de input por linha (L250), sem teclas/paste na UI |
| `.../core/storage/WorkspaceRepository.kt` | ~640 | `stageWorkspace` (L157–230), `validateStageDestination` (L235+) |
| `.../core/storage/ProviderConfigStore.kt`, `KeystoreProviderKeyVault.kt` | — | onde vivem as chaves de provedor (relevante ao alcance do UID do app) |
| `app/src/main/AndroidManifest.xml` | — | componentes exportados e permissões |
| `app/src/test/java/com/x4r/nexcode/core/tools/PortedToolsTest.kt` | — | `ShellPolicyTest` (cobertura da política) |

**Buscas de rastreamento executadas:** todos os `ProcessBuilder` / `Runtime.exec` da árvore (só 4 sítios + o serviço Shizuku); todos os chamadores de `ShellPolicy`, `runPrivileged`, `openCommandSession`, `sendTerminalInput`, `rootRead/Write/List`, `spawnDetached`, `killProcess`, `grantKey/isGranted`, `paste`/`sendKeyTo`; qualquer ocorrência de `su`, `adb`, `getCallingUid`.

## 2. Tabela de achados

### T-01 — CRÍTICA — `ShellPolicy`: `sh -c 'rm -rf /'` passa; código inline só tem os caminhos absolutos inspecionados
- **Arquivo/classe/função:** `core/tools/ShellPolicy.kt` — `deny()` (L40–99), `checkSubCommand()` ramo de interpretador inline (L340–360), `isRmRoot()` (L886–894), regexes `RM`/`ROOT_PATH` (L904–907), `ABS_PATH_REGEX` (L896).
- **Evidência (trecho):**
  ```kotlin
  // L340-360: o -c só tem "caminhos embutidos" extraídos; o código em si nunca é analisado
  if (isScriptInterpreter && ((i > 0 && (sub[i - 1] == "-c" || sub[i - 1] == "-e")) || cmdName == "eval")) {
      val embedded = extractEmbeddedPaths(token)   // só casa /(storage|sdcard|data|etc|...)
      for (p in embedded) { /* checkAbsolutePath(p, ..., allowSystemPaths = false) */ }
      ...
      continue
  }
  // L904-907: os regexes de rm exigem que "rm" e "/" NÃO estejam entre aspas
  private val RM = Regex("""(^|[\s;&|])rm\b""")
  private val ROOT_PATH = Regex("""(^|[\s])/(?:\*+)?(?:\s|$)""")
  ```
- **Rastreamento (CONFIRMADA):** para `sh -c 'rm -rf /'`: `isRmRoot` falha porque o caractere antes de `rm` é `'` (não está em `[\s;&|]`); `extractTokens` junta o conteúdo citado num único token `"rm -rf /"`; `extractEmbeddedPaths` não casa `/` sozinho (`ABS_PATH_REGEX` exige um nome como `data|etc|sdcard` após a barra); `TRAVERSAL_REGEX` não casa; não há variável sem resolver; resultado `denyReason(...) == null` → **permitido**. O mesmo vale para `sh -c 'rm -rf /*'`, `bash -c 'rm -rf /'` e `python3 -c 'import os;os.system("rm -rf /")'`. Os testes existentes (`PortedToolsTest`, `sh -c 'touch /etc/passwd'` bloqueado) só cobrem o caso em que o alvo é um caminho absoluto reconhecível — nenhum teste cobre `/` ou `/*` dentro de `-c`.
- **Impacto real:** no terminal interativo (UID do app) o comando apaga tudo que o UID pode escrever: dados do app, prefixo Pocket Linux, SDK, workspaces em staging. Se `runPrivileged` for ligado, o mesmo comando roda como shell (UID 2000) ou root (Sui). É um bypass de uma linha, sem truque elaborado.
- **Direção de correção:** não tentar remendar com mais regex. Ou (a) proibir `sh/bash/python/node -c/-e` e `eval` por completo no caminho policiado (exigir arquivo de script revisado), ou (b) tokenizar e revalidar recursivamente o conteúdo do argumento `-c` com as mesmas regras do comando externo (incluindo `isRmRoot` sobre o conteúdo sem aspas). Adicionar testes de regressão para `sh -c 'rm -rf /'`, `sh -c 'rm -rf /*'`, `python3 -c '...rm -rf /...'`.

### T-02 — CRÍTICA — Serviço Shizuku: nenhuma verificação de chamador e nenhuma `ShellPolicy` no lado servidor
- **Arquivo/classe/função:** `INexcodeService.kt` — `Stub.onTransact()` (L115–260); `feature/shizuku/NexcodeUserService.kt` — `exec()` (L362–374), `executeTracked()` (L375+), `spawnDetached()` (L79–127), `rootList/rootRead/rootWrite` (L344–353).
- **Evidência:** `onTransact` só faz `data.enforceInterface(DESCRIPTOR)` — não há `Binder.getCallingUid()`, checagem de pacote ou de permissão em nenhum método do serviço (busca por `getCallingUid|checkCalling|enforceCalling` retorna zero ocorrências). `exec()` aplica apenas o `acceptingCommands` e o probe de identidade (`id -u`); `spawnDetached()` não valida `cmd`, `dir` nem `logPath`.
- **Impacto real:** quem detiver o binder obtém execução arbitrária de argv como shell (UID 2000) ou root (via Sui), sem passar pela `ShellPolicy` — a política só existe no lado do app (`NexcodeShizukuManager.runPrivileged`, que hoje é código morto, ver T-06). O binder normalmente só é entregue a este app pelo Shizuku, então a exposição imediata depende de um terceiro conseguir o bind — **a ausência de defesa em profundidade é CONFIRMADA; a possibilidade de um terceiro app vincular o serviço é SUSPEITA** (precisa verificar no aparelho se o Shizuku permite `bindUserService` com `ComponentName` de outro pacote). Mesmo sem terceiro: qualquer código futuro dentro do app (ou um agente) que chame `svc.exec` direto herda esse poder sem policy.
- **Direção de correção:** no `Stub.onTransact` (ou no início de cada método do serviço), verificar `Binder.getCallingUid()` contra o UID do próprio app e rejeitar qualquer outro; aplicar `ShellPolicy.denyReason` (ou uma allowlist de argv) dentro de `exec()`/`spawnDetached()` no servidor, não só no cliente; registrar chamadas recusadas.

### T-03 — ALTA — `spawnDetached`: `logPath` arbitrário = criação/append de arquivo como shell/root
- **Arquivo/classe/função:** `feature/shizuku/NexcodeUserService.kt` — `spawnDetached()` (L79–127).
- **Evidência:**
  ```kotlin
  val log = File(logPath)
  log.parentFile?.mkdirs()          // cria diretórios arbitrários como shell/root
  log.createNewFile()
  pb.redirectOutput(ProcessBuilder.Redirect.appendTo(log))  // saída do comando anexada ao arquivo
  ```
- **Impacto real:** com o serviço como root (Sui), um chamador pode criar diretórios e anexar saída de comando a qualquer caminho (ex.: plantar arquivos em `/data/`, sobrescrever logs, encher disco). Como shell, o alcance é menor mas ainda inclui áreas fora do app. Nenhuma validação de `logPath` existe em nenhuma camada. **CONFIRMADA.**
- **Direção de correção:** restringir `logPath` a um diretório de logs do serviço (ex.: sob o tmp do app) com canonicalização e checagem de prefixo; recusar `..`, symlinks e caminhos absolutos fora da raiz; não criar `parentFile` fora dela.

### T-04 — ALTA — `ShellPolicy` nunca inspeciona o conteúdo de arquivos de script
- **Arquivo/classe/função:** `core/tools/ShellPolicy.kt` — `checkSubCommand()` (L200–360).
- **Evidência:** `sh script.sh`, `bash script.sh`, `python3 script.py`, `node app.js`, `perl script.pl` têm apenas o **caminho** do script validado (precisa estar no workspace); o conteúdo nunca é lido. `source`/`.` estão na lista de wrappers bloqueados (L925–933), mas `sh script.sh` não.
- **Impacto real:** qualquer comando que a política bloquear pode ser escrito num arquivo do workspace (que o usuário — e o editor do próprio IDE — pode criar) e executado por uma linha. Isso esvazia a política como contenção para o terminal e para um futuro agente. **CONFIRMADA.**
- **Direção de correção:** decidir o modelo de ameaça e documentá-lo: ou scripts do workspace passam por uma varredura de conteúdo antes da execução (mesmas regras da política, com limite de tamanho), ou a política assume explicitamente que só protege contra erro/cola acidental — e nesse caso não deve ser apresentada como barreira de segurança para execução privilegiada.

### T-05 — ALTA — A "workspace" da política é o `filesDir` inteiro: terminal pode destruir/ler infra privada do app
- **Arquivo/classe/função:** `ui/state/NexcodeViewModel.kt` — `sendTerminalInput()` (L1958–1964), `openTerminalSession()` (L1902–1908).
- **Evidência:**
  ```kotlin
  val denied = ShellPolicy.denyReason(policyCommand, workspaceRoot = application.filesDir, cwd = activeCwd)
  ```
  O workspace real do usuário é SAF (`content://`, sem caminho POSIX), então a política usa `filesDir` como raiz. `filesDir` contém `linux/` (prefixo Pocket Linux), `android-sdk/`, `linux-workspaces/` (staging), `terminal-cwd/` e os `shared_prefs` (incluindo os blobs cifrados do cofre de chaves).
- **Impacto real:** `rm -rf ../linux`, `rm -rf ../android-sdk` e `cat ../shared_prefs/nexcode_provider_keys.xml` passam na política (caminhos relativos que canonicalizam para dentro de `filesDir`). O usuário pode apagar o toolchain/SDK inteiro pelo terminal e ler material do cofre (cifrado com Keystore — a barreira restante é o Keystore, não a política). **CONFIRMADA.**
- **Direção de correção:** estreitar o `workspaceRoot` do terminal para um diretório dedicado (ex.: `filesDir/terminal-cwd` e, no máximo, o staging do workspace), ou manter `filesDir` como raiz mas bloquear explicitamente `linux/`, `android-sdk/`, `shared_prefs/` e outros diretórios de infra como `SkillFolders`-like denylist; documentar que o terminal não é contido ao projeto.

### T-06 — ALTA — O caminho privilegiado documentado não existe: `runPrivileged` é código morto; mecanismo de grant também é
- **Arquivo/classe/função:** `feature/shizuku/NexcodeShizukuManager.kt` — `runPrivileged()` (L167–210); `core/tools/ShellPolicy.kt` — `grantKey()`/`isGranted()` (L870–886).
- **Evidência:** busca por chamadores de `runPrivileged` retorna apenas a definição; a UI só usa `refreshShizuku` / `requestPermission` / `bindShizuku` / `privilegedUid` (`NexcodeViewModel` L1981–2000). Não há botão "Executar via Shizuku" apesar do comentário no `NexcodeShizukuManager` afirmar o contrário. `grantKey`/`isGranted` ("always allow" por assinatura de dois tokens) também não têm chamadores, e não existe executor de comandos do agente nesta build.
- **Impacto real:** a documentação interna promete um fluxo ("privileged exec gated by ShellPolicy", "nunca por padrão") que não existe; o risco é de integração futura ligar o agente ou a UI a `runPrivileged`/`svc.exec` acreditando que a contenção está pronta — ver T-01/T-02. **CONFIRMADA.**
- **Direção de correção:** ou remover o caminho morto e o mecanismo de grant até haver um chamador real, ou ligá-lo com testes e com a política aplicada nos dois lados (app + servidor). Não manter código privilegiado morto como "fundação".

### T-07 — ALTA — Build Engine executa o `gradlew` do projeto sem sandbox e sem timeout
- **Arquivo/classe/função:** `core/env/AndroidOnDeviceBuildEngine.kt` — `build()` (L38–112), `buildCommand()` (L106–111), `cancel()` (L27–36).
- **Evidência:** o comando é fixo (`/system/bin/sh <staging>/gradlew --no-daemon ... assembleDebug`), mas o `gradlew` e todos os scripts Gradle vêm do **projeto** (cópia em staging). O processo roda como UID do app, com `INTERNET`, acesso a todo `filesDir` (incluindo prefixo e blobs do cofre) e às variáveis `JAVA_HOME`/`ANDROID_HOME`/`PATH` do prefixo. Não há timeout global de build; `cancel()` faz `process.destroy()`/`destroyForcibly()` só no processo direto (ver T-15).
- **Impacto real:** abrir e compilar um projeto malicioso permite ler dados do app, exfiltrar pela rede e destruir o prefixo/SDK. O staging em cópia protege o workspace original (SAF), mas nada mais. **CONFIRMADA.**
- **Direção de correção:** documentar o risco ("compilar projeto não confiável executa código dele"); avaliar rodar o build sob o Pocket Linux (proot) ou com `timeout` + grupo de processos; adicionar timeout configurável e kill por grupo no `cancel()`; considerar bloquear rede durante o build, se viável.

### T-08 — ALTA — Pocket Linux não é isolamento: proot não é sandbox e o guest alcança o host
- **Arquivo/classe/função:** `core/env/PocketLinuxRuntime.kt` — `prepare()` (L17–72, args em L48–58).
- **Evidência:**
  ```kotlin
  val args = mutableListOf(prootDistro.absolutePath, "login", "--isolated",
      "--bind", "${workspace.absolutePath}:/workspace", "--work-dir", "/workspace",
      distribution.containerName, "--")
  ```
  O guest roda com o UID do app (o "root" dentro do guest é o `-0` fake do proot, não root Android — isso está correto e documentado no arquivo). Mas proot é ptrace, não sandbox: escapes conhecidos via `/proc/self/root`, `/proc/self/cwd`, `/proc/<pid>/...` permitem ao guest alcançar o host. O `--isolated` e os binds padrão (`/dev`, `/proc`, `/sys`) são definidos pelo script `proot-distro` **baixado em runtime, que não está na árvore auditada** — não foi possível verificar o que é montado de fato.
- **Impacto real:** um guest (ou um comando dentro dele) pode ler/escrever arquivos privados do app que o UID alcança — incluindo `shared_prefs` e o prefixo — e sair do rootfs. `/workspace` é uma cópia (bom), mas a cópia não isola o resto. **SUSPEITA** (a mecânica do proot é conhecida; a configuração exata no aparelho e um escape demonstrado precisam de teste).
- **Direção de correção:** documentar explicitamente que Pocket Linux é conveniência, não sandbox; verificar no aparelho o `proot-distro login` instalado (binds reais com `--isolated`); se contenção for requisito, avaliar outra fronteira (ex.: rodar o guest com `LD_PRELOAD` restritivo não basta; considerar seccomp/SELinux fora do alcance do app) e, no mínimo, não apresentar o guest como isolado na UI.

### T-09 — MÉDIA — Terminal sem limites de recursos; fork-bomb por variantes passa
- **Arquivo/classe/função:** `app/src/main/cpp/pty.cpp` — `nativeStart` (L78–155); `feature/terminal/TerminalManager.kt` — `openPtySession`/`openPipeSession`.
- **Evidência:** o filho do PTY não recebe `setrlimit` (sem teto de processos, memória, CPU ou tempo); a única barreira é o regex `FORK_BOMB` (`ShellPolicy.kt` L911), que só casa a forma canônica `:(){ :|:& };:`. Variantes como `bomb(){ bomb|bomb& };bomb` ou `while true; do sh & done` não casam — e, dentro de `sh -c '...'`, nem a forma canônica é vista como comando (ver T-01). Não há limite de sessões simultâneas no `TerminalManager`.
- **Impacto real:** DoS do aparelho (exaustão de processos/memória) por comando digitado ou colado; o Android impõe limites por UID, mas eles são altos o suficiente para travar o aparelho antes. **CONFIRMADA** (ausência no código; o bypass de variante é por leitura).
- **Direção de correção:** aplicar `setrlimit` no filho do PTY (`RLIMIT_NPROC`, `RLIMIT_AS`/`RLIMIT_CPU`) antes do `execve`; limitar o número de sessões simultâneas; ampliar a detecção de fork-bomb para padrões estruturais (função que se chama em background) ou aceitar que só rlimit resolve.

### T-10 — MÉDIA — Índice de pacotes Termux sem verificação de assinatura (só HTTPS + SHA-256 do próprio índice)
- **Arquivo/classe/função:** `core/env/TermuxPackageInstaller.kt` — `install()` (L29–50), `downloadBytes()` (L197+), `openHttps()` (L225+).
- **Evidência:** o índice `Packages` é baixado por HTTPS e parseado sem verificação GPG (diferente do `apt` do Termux, que verifica assinatura). O SHA-256 de cada `.deb` vem do mesmo índice — ou seja, a integridade do pacote depende integralmente da confiança no índice. `instanceFollowRedirects = false` e checagem de `https` estão corretos.
- **Impacto real:** um espelho comprometido ou MITM com certificado válido para o domínio poderia servir índice + pacotes maliciosos com hashes "válidos", instalando binários arbitrários no prefixo privado (que depois são executados pelo terminal, pelo Pocket Linux e pelo build). **CONFIRMADA** (ausência no código).
- **Direção de correção:** fixar (pin) o hash do índice ou, preferencialmente, verificar assinatura GPG do índice como o `apt` faz; alternativamente fixar hashes esperados dos pacotes-base críticos.

### T-11 — MÉDIA — `pidOf`, sub-reaper e reaper de zumbis dependem de reflexão silenciosa; falha vira órfão sem rastreio
- **Arquivo/classe/função:** `feature/shizuku/NexcodeUserService.kt` — `init` (L48–78, `PR_SET_CHILD_SUBREAPER` via `Os.prctl` refletido), `reapZombies()` (L283–302, `Os.waitpid` refletido), `pidOf()` (L304–308, campo privado `pid` de `Process`).
- **Evidência:** as três dependências são obtidas por reflexão e qualquer falha é engolida por `runCatching` sem log. Se `pidOf` falhar, `spawnDetached` retorna `-1` **mas o processo já foi iniciado** (L108–125): ele fica destacado, vivo, sem entrada em `pidToLog`/`pidStart` e sem forma de ser morto pelo serviço. Se `waitpid` não existir, a thread `ZombieReaper` gira a cada 1 s sem fazer nada e os zumbis acumulam no processo do servidor Shizuku.
- **Impacto real:** processos destacados órfãos e sem kill; acúmulo de zumbis no processo do servidor. **SUSPEITA** (depende das APIs ocultas presentes na versão do Android do aparelho; precisa de teste).
- **Direção de correção:** logar a falha de reflexão na inicialização e expor o estado (ex.: `getUid` ou um `health()`); em `spawnDetached`, se `pidOf` falhar, matar o processo recém-criado em vez de retornar `-1` com ele vivo; preferir `Process.pid()` (API 26+, pública) a reflexão.

### T-12 — MÉDIA — `killGroup`/`cleanOrphanGroup` não verificam identidade (ao contrário de `killProcess`) e matam jobs destacados após comando normal
- **Arquivo/classe/função:** `feature/shizuku/NexcodeUserService.kt` — `killGroup()` (L490–511), `cleanOrphanGroup()` (L513–530), `executeTracked()` (L440–455).
- **Evidência:** `killProcess()` verifica `processStart(pid)` (campo 21 de `/proc/<pid>/stat`) antes de sinalizar (L131–155) — bom. Mas `killGroup`/`cleanOrphanGroup` fazem `kill(-pid)`, `pkill -9 -s <pid>` e `pkill -9 -P <pid>` sem nenhuma checagem de identidade; `cleanOrphanGroup` é chamado após **todo** comando que termina normalmente, matando o grupo inteiro — incluindo `nohup ... &` / `setsid` que o comando iniciou de propósito.
- **Impacto real:** janela (pequena) de reuso de PID/sessão pode matar um grupo de processos alheio como shell/root; e jobs em background deliberados são mortos silenciosamente após o comando. **SUSPEITA** (a janela de reuso é estreita; o comportamento de matar jobs destacados é CONFIRMADO por leitura).
- **Direção de correção:** aplicar a mesma verificação de start-time antes dos kills por grupo; documentar (ou tornar opt-in) o extermínio de jobs destacados após término normal.

### T-13 — MÉDIA — `exec()` sem teto de `timeoutMs` e sem limite de concorrência
- **Arquivo/classe/função:** `feature/shizuku/NexcodeUserService.kt` — `exec()` (L362–374), `executeTracked()` (L375+).
- **Evidência:** `timeoutMs` vem do chamador sem teto superior (`Int.MAX_VALUE` ≈ 24 dias de execução); `maxBytes` é clampado para `[1024, 512000]` (bom), mas não há limite de comandos simultâneos — cada `exec` ocupa uma Binder thread + dois gobblers + um processo.
- **Impacto real:** um chamador pode prender threads do servidor Shizuku e manter processos privilegiados rodando por dias; N execuções simultâneas = N processos shell/root. **CONFIRMADA.**
- **Direção de correção:** clampar `timeoutMs` (ex.: máx. 10 min) e limitar comandos ativos simultâneos com rejeição explícita.

### T-14 — MÉDIA — `rewriteGuestPath`: tradução guest→host é best-effort e diverge do que o guest executa
- **Arquivo/classe/função:** `ui/state/NexcodeViewModel.kt` — `rewriteGuestPath()` (L88–91), `sendTerminalInput()` (L1936–1955).
- **Evidência:** a política valida o comando **reescrito** (ex.: `/workspace` → diretório de staging no host; `/etc` → `rootfs/etc`), mas o shell do guest executa o texto **original**. A regex de borda não cobre `//workspace`, caminhos via `/proc/self/root`, symlinks dentro do guest, nem variáveis definidas dentro do guest. A validação é feita contra `workspaceRoot = filesDir` com `cwd` = diretório de staging — um universo diferente do que o guest vê.
- **Impacto real:** a política pode aprovar o que o guest interpreta de outro jeito (e vice-versa); a contenção do terminal Pocket Linux é, na prática, a do proot — não a da política. **CONFIRMADA** (por leitura da mecânica; um escape concreto via guest é SUSPEITA e depende de T-08).
- **Direção de correção:** tratar a política do terminal Linux como indicativa e documentar; se for para conter de verdade, validar no lado do guest (ou aceitar o proot como fronteira e não prometer mais que isso).

### T-15 — MÉDIA — `cancel()` do Build Engine e `terminate()` do pipe só matam o processo direto, não o grupo
- **Arquivo/classe/função:** `core/env/AndroidOnDeviceBuildEngine.kt` — `cancel()` (L27–36); `feature/terminal/TerminalManager.kt` — pipe `terminate()` (L~175–185).
- **Evidência:** `cancel()` faz `process.destroy()` / `destroyForcibly()` no `Process` do Gradle; os workers do Gradle, `aapt2`, `java` filhos e eventuais daemons órfãos não são sinalizados. O `terminate()` do backend pipe tem o mesmo limite (no PTY, `Pty.signal()` mata o grupo — correto).
- **Impacto real:** build cancelado deixa processos filhos vivos consumindo CPU/memória e segurando locks do Gradle. **CONFIRMADA.**
- **Direção de correção:** matar por grupo de processos (guardar o pid e sinalizar `-pid`, como `Pty.signal()` já faz) no `cancel()` e no `terminate()` do pipe.

### T-16 — BAIXA — `pty.cpp`: `chdir()` falho cai silenciosamente para `/`
- **Arquivo/classe/função:** `app/src/main/cpp/pty.cpp` — filho do fork (L150): `if (chdir(cwd) != 0) chdir("/");`.
- **Impacto real:** se o cwd sumir (ex.: workspace de staging apagado), o shell abre em `/` enquanto a `ViewModel` continua achando que o cwd é o antigo — a `ShellPolicy` passa a validar contra um cwd errado. **CONFIRMADA.**
- **Direção de correção:** falhar a criação da sessão (`_exit(126)` com mensagem) em vez de cair para `/`; ou avisar a UI.

### T-17 — BAIXA — Jobs com `setsid` sobrevivem ao fim da sessão PTY; reader thread e fd mestre vazam
- **Arquivo/classe/função:** `feature/terminal/TerminalSession.kt` — wait thread (L64–74), `terminate()` (L100–107).
- **Evidência:** após `waitFor()`, a thread envia `SIGHUP` só ao grupo da sessão (`pty.signal(SIGHUP)` → `kill(-pid)`). Jobs que fizeram `setsid`/`nohup` sobrevivem segurando o escravo; a reader thread fica bloqueada em `read()` para sempre e `pty.close()` nunca é chamado nesse caminho.
- **Impacto real:** vazamento de thread + fd mestre por sessão encerrada com job destacado; processo órfão segue rodando. **CONFIRMADA** (por leitura; comportamento normal de terminal, mas sem limpeza).
- **Direção de correção:** fechar o mestre na wait thread após o `SIGHUP` (o `read` retorna EIO e a reader termina); opcionalmente oferecer "matar árvore" explícito.

### T-18 — BAIXA — `destroy()`/`exit()` do serviço = `System.exit(0)` no processo do serviço Shizuku
- **Arquivo/classe/função:** `feature/shizuku/NexcodeUserService.kt` — `destroy()`/`exit()` (L310–318).
- **Evidência:** `override fun destroy() { System.exit(0) }`.
- **Impacto real:** qualquer portador do binder pode derrubar o processo do serviço (DoS; o Shizuku recria no próximo bind). Combinado com T-02, é um vetor trivial de negação de serviço do próprio serviço. **CONFIRMADA.**
- **Direção de correção:** remover o `System.exit(0)` ou restringir `destroy()` ao chamador verificado (ver T-02); o Shizuku já tem lifecycle próprio para parar o serviço.

### T-19 — BAIXA — `RootFileOperations.list()` carrega o diretório inteiro em memória; `rootWrite` é escrita arbitrária para quem tem o binder
- **Arquivo/classe/função:** `feature/shizuku/RootFileOperations.kt` — `list()` (L~60–90), `write()` (L~95–118).
- **Evidência:** `list()` materializa `all` (todos os entries, ordenados) antes de paginar 200; `write()` exige `expectedHash` com lock — bom —, mas quem tem o binder pode chamar `read()` antes e obter o hash, de modo que `rootWrite` equivale a escrita arbitrária de arquivo ≤64 KB como root.
- **Impacto real:** OOM no processo do servidor Shizuku ao listar diretório gigante; escrita arbitrária como root por portador do binder (by design do recurso, mas sem autenticação de chamador — ver T-02). **CONFIRMADA.**
- **Direção de correção:** paginar por streaming sem materializar tudo; manter o hash-check, mas somar a verificação de chamador (T-02).

### T-20 — BAIXA — Robustez do Binder escrito à mão e pequenos desvios de estado
- **Arquivo/classe/função:** `INexcodeService.kt` (todo); `feature/shizuku/NexcodeShizukuManager.kt` — `refresh()` (L~95–105).
- **Evidência:**
  - O protocolo Binder foi reescrito à mão (AGP 9.5.0 removeu o AIDL) e **não há nenhum teste do wire protocol na árvore** — divergência de códigos de transação/layout de Parcel falha silenciosamente no bind ou corrompe a chamada.
  - `refresh()` retorna `GRANTED` nos dois ramos (`if (service != null) GRANTED else GRANTED`) — a UI afirma "Shizuku pronto" sem serviço vinculado.
  - O backend pipe herda o ambiente do processo do app (`ProcessBuilder.environment()` + `putAll`), enquanto o PTY passa `envp` exato — inconsistência menor.
  - `Pty.write()` / escrita no pipe podem bloquear a thread chamadora (UI) se o buffer encher e o filho não ler.
- **Impacto real:** falha de integração Shizuku difícil de diagnosticar; estado enganoso na UI; risco de ANR em escrita bloqueante. **CONFIRMADA.**
- **Direção de correção:** adicionar teste de ida-e-volta do `Stub`/`Proxy` (transações, `enforceInterface`, códigos); corrigir o ramo do `refresh()`; padronizar env do pipe (limpar herdado); escrever no PTY/pipe fora da main thread ou com timeout.

## 3. O que a política NÃO cobre (lacunas estruturais, não bugs pontuais)

- **A política valida texto, o shell tem estado.** Funções, aliases, variáveis de ambiente do shell, `ENV`/`~/.mkshrc`, e o cwd real não são observados. `terminalWorkingDirectories` só é atualizado em `cd` standalone (`NexcodeViewModel` L1969–1975); qualquer divergência (script, `cd` com falha tratada, troca de diretório por outro mecanismo) deixa a validação contra um cwd errado. TOCTOU entre checagem e execução é inerente ao desenho — o próprio cabeçalho da `ShellPolicy` (L7–14) admite isso, corretamente.
- **O terminal é line-oriented na UI.** Não há envio de teclas (`sendKeyTo`/`writeKey` não têm chamadores fora do pacote terminal) nem paste (`TerminalSession.paste` sem chamadores) — o usuário não consegue Ctrl+C nem colar; `KeyEncoder.paste` (que remove `ESC[201~` dentro de bracketed paste) é código morto na prática. Isso limita a usabilidade, não a segurança.
- **Não há `su`, `adb` ou root no processo do app.** Busca confirma: nenhum uso de `su`/`adb`; `su` e `run-as` estão na lista de wrappers bloqueados da política. Root só existe via Shizuku+Sui, e `RootFileOperations.requireRoot()` recusa UID ≠ 0 — correto.
- **Recursos:** não há `setrlimit`, timeout de build, teto de `timeoutMs`, nem limite de sessões/comandos simultâneos (T-09, T-13, T-07).

## 4. Verificado e correto (não alterar sem motivo)

- **`pty.cpp`**: `closeInheritedFds()` (via `close_range` ou `/proc/self/fd`); filho vira líder de sessão com o escravo como tty de controle; todos os sinais resetados para `SIG_DFL` e desbloqueados; `execve` com argv/envp construídos antes do fork; `_exit(126/127)` com mensagem em caso de falha; `waitpid` com retry em `EINTR`; termios UTF-8 sem flow control.
- **`Pty.kt` / `TerminalSession`**: `writeLock` na escrita; `signal()` mata o grupo (`-pid`) e o pid; `terminate()` faz SIGHUP e depois SIGKILL após 1,5 s; backend honesto (PTY vs "pipe (sem PTY)") e sem execução simulada; `TerminalManager.openCommandSession` exige executável absoluto e cwd existente.
- **`TerminalEmulator`**: OSC 0/2 limitam o título a 256 chars; OSC 7 só alimenta display (`workingDirectory` não é consumido pela política — verificado); OSC 10/11 respondem apenas as cores fixas do tema; buffer OSC limitado a 4096; sem OSC 52/clipboard; sem escrita em clipboard.
- **`ShellPolicy` (o que funciona):** cobertura testada com ~55 testes (`PortedToolsTest.ShellPolicyTest`): `rm -rf /` direto, `curl|sh`, fork-bomb canônica, `cd` fora do workspace, redirecionamentos, `tee`/`touch`/`chmod`/`chown` fora do workspace, symlinks (só dentro de um scratch), `find -exec/-delete`, wrappers (`env`, `su`, `run-as`, `command`, `if`), variáveis desconhecidas com fail-closed, expansões não suportadas (`$(`, backticks, `<(`, heredoc, brace expansion, `$'..'`), `git/make/cmake/npm/curl/wget/tar/unzip` com diretórios de saída fora do workspace, e checagem de symlink existente via canonicalização. O cabeçalho do arquivo declara honestamente que não é sandbox.
- **`NexcodeUserService.killProcess`**: verificação de start-time (`/proc/<pid>/stat`, campo 21) contra reuso de PID — inclusive recusa matar quando UID 0 e não há registro; kill em 4 camadas (grupo, `pkill -P`, descendentes por `/proc`, pid); `killTrackedProcess` só adota o job após confirmar que ele segura o fd do log.
- **`RootFileOperations`**: `requireRoot()` (UID 0); leitura/escrita limitadas a 64 KB, sem byte nulo, UTF-8 estrito; `write()` com lock, hash de antes/depois e escrita no mesmo inode (preserva dono/permissões/label).
- **`NexcodeShizukuManager.runPrivileged` (lado app):** exige executável absoluto e args não vazios; allowlist de env com só 5 chaves (`LANG`, `LC_ALL`, `LC_CTYPE`, `TERM`, `COLORTERM`) e rejeição de chave fora do padrão ou valor com NUL; exige `workspaceRoot`; saída passa por `SecretRedactor`; revogação move o estado para `REVOKED` sem retry silencioso.
- **Instaladores:** `TermuxPackageInstaller` (HTTPS sem redirect, SHA-256 por pacote, teto de 256 MiB/pacote e 2 GiB total, nome/versão/filename validados, staging + merge com contenção de symlink); `DebArchiveInstaller` (só `data.tar.xz`, sem scripts de maintainer, contenção de paths/symlinks/hardlinks, teto de entradas e bytes, checksum de header TAR); `AndroidSdkInstaller` (SHA-1 do repositório oficial, contenção anti-traversal no ZIP, staging + backup + rename atômico); `stageWorkspace` (destino restrito a `filesDir`/`cacheDir`, sem componentes symlink, limites de profundidade/entradas/tamanho, limpeza em caso de erro).
- **`AndroidBuildToolchain`**: `configureBuildTools` com staging + backup + rollback por rename; `rewriteLauncher` só reescreve launchers conhecidos e exige o caminho Termux esperado; `validJar` checa as classes esperadas dentro dos JARs.
- **Manifest:** só `MainActivity` exportada; o `ShizukuProvider` exportado é exigido pelo Shizuku; somente permissão `INTERNET`. Chaves de provedor ficam cifradas com Android Keystore (`KeystoreProviderKeyVault`), não em texto claro.
- **`NexcodeUserService.exec`**: `maxBytes` clampado para `[1024, 512000]`; gobblers com limite e threads daemon; timeout com kill de grupo; probe de identidade (`id -u`) liberado mesmo com execução pausada; `cancelActive` interrompe e pausa novas execuções.

## 5. Notas de escopo e próximos passos sugeridos (não implementados)

- **Para a Etapa 2 (hardening):** priorizar T-01 (fechar o `-c` ou proibi-lo), T-02 (auth de chamador + policy no servidor), T-03 (restringir `logPath`) e T-05 (estreitar o `workspaceRoot` do terminal) — são as que transformam contenção furada em contenção real. T-06 é pré-requisito de honestidade: decidir se `runPrivileged` vive ou morre antes de ligá-lo a qualquer UI/agente.
- **Itens que precisam de aparelho para confirmar:** possibilidade de app terceiro vincular o `NexcodeUserService` (T-02); binds reais do `proot-distro login --isolated` e escape do guest (T-08); `pidOf`/`waitpid`/`prctl` por reflexão (T-11); `sh -c 'rm -rf /'` end-to-end no terminal (T-01 — a leitura é conclusiva, mas a demonstração em aparelho fecha o ciclo).
- **Fora do escopo, registrado para outros auditores:** o cofre de chaves é Keystore-cifrado, mas qualquer código com o UID do app pode *usar* a chave via Keystore — a fronteira real é o UID, compartilhado por terminal, guest e builds; isso é uma consideração de modelo de ameaça, não um achado deste relatório.
