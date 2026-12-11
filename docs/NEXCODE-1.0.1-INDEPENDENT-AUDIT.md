# NEXCODE Studio 1.0.1 — Auditoria independente das etapas 1 a 7

**Data:** 11 de dezembro de 2026  
**Repositório:** https://github.com/Noxzy777/NEXCODE-Studio  
**Branch autorizada:** \`nexcodex/1.0.1-agent-foundation\`  
**Commit auditado:** \`bf2f3497ee9f03af2b53fb7a0d0bd72c4ba886bb\`  
**Pacote:** \`com.x4r.nexcode\` · **versionCode:** 16 · **versionName:** 1.0.1

> **Conclusão:** a branch tem CI verde, 607 testes automatizados aprovados e correções importantes no AgentEngine. Entretanto, as etapas 1, 2, 4 e parte da 6 estão validadas em código/CI; checkpoint/rollback do fluxo nativo de ferramentas, testes de integração SAF e cobertura completa de provedores permanecem incompletos. A versão 1.0.1 **não está aprovada para ser considerada finalizada** e a etapa 8 continua reservada.

## 1. Resumo executivo

A auditoria independente encontrou divergências entre as declarações do relatório AndroidHarness e o comportamento real do código. Foram corrigidos problemas no ciclo do agente, no histórico de tool calls, nas aprovações, nos limites e no workflow Android CI. Foram adicionados testes específicos e as duas pipelines terminaram com sucesso.

O relatório original do Harness declarou 595 testes, 0 falhas e 3 ignorados. A execução independente mais recente, com o commit auditado, produziu um relatório Gradle com **607 testes, 0 falhas e 0 ignorados**, duração de 24,814 segundos.

A compilação de debug foi executada em CI como verificação automatizada. Isso é permitido nesta etapa e **não** equivale à etapa 8: nenhum APK foi instalado em dispositivo físico nem houve teste final no Redmi 13.

## 2. Resultado por etapa

| Etapa | Resultado | Evidência e pendências |
|---|---|---|
| 1. Compilação e CI | **Validada em CI** | Android CI e Verify NEXCODE 1.0.1 passaram no commit auditado. O segundo workflow executou também \`:app:assembleDebug\`. |
| 2. Testes unitários | **Validada** | Relatório Gradle: 607 testes, 0 falhas, 0 ignorados. |
| 3. Checkpoints e recuperação | **Parcial** | FileCheckpointStore persiste snapshots, valida SHA-256 e protege contra traversal/symlink. O fluxo de diff revisável cria checkpoint antes de gravar e oferece rewind. O fluxo nativo de ferramentas do AgentEngine não está integrado ao mesmo mecanismo de rollback, especialmente para criação, renomeação e exclusão. |
| 4. AgentEngine e UI | **Integrada e testada parcialmente** | NexcodeViewModel inicia o fluxo nativo para provedores compatíveis; NexcodeApp exibe diálogo Compose de aprovação/recusa; execução aguarda decisão explícita. Foram adicionados testes de histórico e cancelamento. A experiência ainda não oferece ferramentas de build/teste/shell ao agente. |
| 5. Workspace SAF e editor | **Implementação existente; validação incompleta** | WorkspaceToolRouting trabalha com caminhos relativos e document IDs sob a tree URI selecionada, confere hashes e mudanças externas e protege abas sujas. Não foi encontrada uma suíte dedicada de integração de WorkspaceToolRouting com um provedor SAF de teste. Movimentação entre pastas e exclusão/renomeação de diretórios não estão implementadas. |
| 6. Aprovação, cancelamento e segurança | **Melhorada; limites documentados** | Toda ferramenta fora da lista explícita de leitura exige aprovação por padrão. O cancelamento agora atinge a coroutine que realmente executa o agente. ShellPolicy é uma política preventiva, não um sandbox do sistema operacional. |
| 7. Provedores de IA | **Parcial, com escopo explícito** | Tool calling nativo para OpenAI, endpoints OpenAI-compatíveis e Ollama via \`/v1\`. Anthropic nativo e Ollama \`/api/chat\` não implementam esse protocolo nesta versão. Os testes novos usam servidor HTTP local simulado, sem credenciais reais. |

## 3. Problemas encontrados e correções realizadas

### 3.1 Histórico de tool calls

**Problema confirmado:** a execução anterior não preservava corretamente a mensagem assistant com \`tool_calls\` e as respostas tool correspondentes nos turnos seguintes. Isso podia quebrar o protocolo e perder a associação entre chamada e resultado.

**Correção:** AgentEngine mantém o histórico por turno e anexa cada resposta com o \`tool_call_id\` da chamada original. Chamadas com ID vazio, duplicado, repetido em turnos anteriores ou argumentos que não sejam objeto JSON válido são rejeitadas. O serializador também passou a preservar mensagens \`system\` no histórico.

### 3.2 Cancelamento

**Problema confirmado:** o motor mantinha um Job destacado que não era o Job proprietário da execução suspensa. Cancelar esse objeto não garantia interromper a chamada HTTP, espera de aprovação ou ferramenta em andamento.

**Correção:** o motor guarda a coroutine que realmente executa \`run()\` e cancela esse Job. O teste novo suspende o provedor, cancela o agente e confirma que o provedor recebe cancelamento.

### 3.3 Limites e resultado de execução

**Problemas confirmados:** a resposta que excedia o limite de chamadas podia ter chamadas descartadas sem resultado correspondente; atingir o limite de turnos podia ser apresentado como conclusão.

**Correção:** exceder o limite de chamadas encerra a execução como falha, em vez de descartar silenciosamente; atingir o limite de turnos também retorna \`FAILED\`. Resultados das ferramentas têm limites de caracteres por chamada e por turno.

### 3.4 Aprovação

**Problema confirmado:** a aprovação dependia das flags de cada registro e de prefixos de nome de ferramenta. Uma ferramenta nova poderia ser registrada sem a flag e escapar do gate.

**Correção:** apenas \`read_file\` e \`list_files\` são explicitamente classificadas como somente leitura. Todas as outras ferramentas registradas exigem aprovação explícita por padrão, independentemente de flags ausentes. A recusa não executa a operação.

### 3.5 Protocolo e integração HTTP

Foi acrescentado teste local do endpoint OpenAI-compatível, cobrindo POST em \`/v1/chat/completions\`, esquema de ferramentas, extração de tool call, erro HTTP e limite de resposta. Isso valida o contrato local/mocado, não a compatibilidade de todos os serviços remotos existentes.

### 3.6 Android CI

O workflow genérico tentava instalar o pacote Android SDK obsoleto \`tools\`, falhando antes de executar Gradle. Foi atualizado para preparar \`platform-tools\`, aceitar licenças e instalar explicitamente platform/build-tools/NDK/CMake com versões fixadas. A pipeline passou no commit auditado.

## 4. Arquivos alterados por esta auditoria

1. \`app/src/main/java/com/x4r/nexcode/core/agent/AgentEngine.kt\`
2. \`app/src/test/java/com/x4r/nexcode/core/agent/AgentEngineTest.kt\`
3. \`app/src/main/java/com/x4r/nexcode/core/ai/AiToolCalling.kt\`
4. \`app/src/test/java/com/x4r/nexcode/core/ai/AiToolCallingTest.kt\`
5. \`app/src/test/java/com/x4r/nexcode/core/ai/HttpAiProviderToolCallingTest.kt\` (novo)
6. \`.github/workflows/android-ci.yml\`

O restante da implementação Harness já estava na branch antes desta auditoria e foi inspecionado sem ser reescrito desnecessariamente.

## 5. Commits desta auditoria

| Commit | Mensagem | Conteúdo |
|---|---|---|
| \`562119e133918e6f9dc2adf9998d838816904a60\` | \`fix(agent): preserve tool history and cancel active runs\` | Histórico, cancelamento, serialização de mensagens system, limites e workflow CI. |
| \`307ba0435baf44145f9ca7134de5e384107a0d57\` | \`fix(agent): default unknown tools to explicit approval\` | Aprovação fail-closed para ferramentas fora da allowlist somente leitura e teste de regressão. |
| \`fea2f1299c56cdc09d5b8deac28ed2ada7f4be18\` | \`test(ai): verify tool-call HTTP integration and response bounds\` | Testes HTTP locais para o provedor de tool calling. |
| \`bf2f3497ee9f03af2b53fb7a0d0bd72c4ba886bb\` | \`test(ai): decouple response cap test from private constant\` | Corrige o teste para não acessar constante privada do provedor. |

## 6. Testes e CI

### Relatório unitário do commit auditado

- **607 testes**
- **0 falhas**
- **0 ignorados**
- **24,814 s**
- Relatório gerado pelo Gradle e anexado ao workflow Android CI.

Alguns resultados relevantes:
- AgentEngineTest: 16/16
- AiToolCallingTest: 7/7
- HttpAiProviderToolCallingTest: 3/3
- WorkspaceFileRulesTest: 12/12
- WorkspaceStagingFilterTest: 10/10

### Pipelines GitHub Actions

- [Android CI — run #5](https://github.com/Noxzy777/NEXCODE-Studio/actions/runs/48840520955): **success**. Setup SDK, licenças, instalação de componentes, lint, compilação Kotlin, testes e upload do relatório passaram.
- [Verify NEXCODE 1.0.1 — run #25](https://github.com/Noxzy777/NEXCODE-Studio/actions/runs/48840521000): **success**. Compilação, testes, lint, \`:app:assembleDebug\` e upload do artefato debug passaram.

Uma execução anterior no commit \`fea2f12\` falhou porque o teste HTTP tentou acessar uma constante de companion object privado. O defeito estava no teste; foi corrigido em \`bf2f349\`. O commit auditado foi validado depois da correção.

## 7. Pendências técnicas reais antes de considerar as etapas 1–7 fechadas

1. **Rollback do fluxo nativo de ferramentas:** integrar snapshots/checkpoints duráveis às operações write/create/rename/delete executadas por WorkspaceToolRouting. O desenho precisa registrar também existência/tipo/identidade do documento para restaurar criação, exclusão e renomeação; um mapa simples de path → conteúdo não cobre todas essas operações.
2. **Testes de integração SAF:** criar testes com provedor/documentos SAF simulados que cubram leitura, escrita, criação, renomeação, exclusão, URIs/document IDs incorretos, conflito externo, abas sujas e cancelamento. Os 607 testes atuais não substituem esses testes de integração.
3. **Provedores:** implementar e testar Anthropic tool-use nativo e Ollama \`/api/chat\` caso a versão 1.0.1 deva oferecer tool calling nativo nesses provedores. Até lá, devem ser apresentados como não compatíveis com o caminho nativo e usar o fluxo de diff revisável existente quando aplicável.
4. **Ferramentas do agente:** a registry atual não expõe shell, build, test ou busca recursiva ao AgentEngine. Portanto, não declarar um ciclo autônomo de editar → compilar → testar. A ShellPolicy existente não substitui sandbox do SO.
5. **Recuperação SAF multi-arquivo:** mesmo o rewind do fluxo de diff precisa reconhecer que SAF não oferece transação atômica de múltiplos documentos; falha de I/O durante vários restores pode deixar restauração parcial. A preflight reduz conflitos evitáveis, mas não é atomicidade.

Esses pontos não foram “consertados” artificialmente nem classificados como concluídos. Exigem implementação e testes direcionados.

## 8. Preservação de branch e release

Na auditoria final:
- O trabalho foi enviado somente para \`nexcodex/1.0.1-agent-foundation\`.
- \`main\` permaneceu em \`114736f971f3bcfb3114a1ef94c3bb5fd61d646a\`.
- A tag \`v1.0.0\` permaneceu apontando para o objeto \`ad53ba301c56d4e9f0524833a581e86e066ddb07\`.
- Não foi criada nem alterada uma branch 1.0.2.
- Nenhuma release foi publicada ou modificada.

## 9. Etapa 8

**A etapa 8 NÃO foi executada.** Não houve instalação do APK em dispositivo físico, teste final no Redmi 13, validação de comportamento em dispositivo real ou aprovação de release.

O \`assembleDebug\` realizado pelo GitHub Actions foi uma verificação automatizada de compilação permitida pelo escopo da auditoria. O artefato de debug do CI não é uma release aprovada.

## 10. Decisão objetiva

**A NEXCODE Studio 1.0.1 ainda não deve ser declarada pronta para iniciar a etapa 8 como versão final.**

O código agora tem duas pipelines verdes e 607 testes aprovados, mas as lacunas de rollback nas mutações do agente e de integração SAF precisam ser tratadas antes da validação final. A cobertura nativa de provedores também deve corresponder claramente ao que a UI anuncia.

A próxima tarefa técnica deve permanecer na própria versão **1.0.1**, na branch autorizada, limitada a checkpoint/rollback das mutações SAF e testes de integração SAF. Não iniciar 1.0.2 e não executar a etapa 8 antes de fechar e revisar essas pendências.
