# MCP — Arquitetura 1.0.0 (NEXCODE Studio)

> **Fase 1 — pesquisa e arquitetura. Nenhum código-fonte foi modificado.**
> Data: 2026-12-09 · Árvore: `~/workspace/nexcode-studio-1.0.0/` (base 0.9.9 vc 14, versão 1.0.0 vc 15)
> Equipe: MCP · Status: documento de decisão e especificação para implementação nas fases seguintes.
> Regra-mestra desta missão: o que não for tecnicamente viável no Android sem root/serviço externo
> **não é simulado** — é documentado como limitação, com a alternativa real.

---

## 0. Resumo executivo

| Pergunta | Resposta curta |
|---|---|
| Cliente MCP (NEXCODE consome servidores MCP externos) | **VIÁVEL** — Streamable HTTP via `HttpURLConnection` (já existente) ou Ktor; STDIO **parcial** via proot. |
| Servidor MCP embutido (agentes externos usam as ferramentas do NEXCODE) | **PARCIALMENTE VIÁVEL** — servidor Streamable HTTP **somente em loopback** (`127.0.0.1`), atrás de toggle explícito + token por conexão. Alcance externo **só** via `adb reverse` ou túnel operado pelo usuário. **Não** expor na LAN/WAN, **não** criar serviço em nuvem. |
| STDIO como servidor (outro processo “spawnar” o NEXCODE) | **INVIÁVEL** — apps Android não são executáveis CLI spawnáveis por outro processo. |
| Codex como “servidor MCP” | **FALSO** — Codex é **cliente/host** MCP, não servidor. A integração real é: NEXCODE expõe um **servidor** MCP (loopback) e o Codex (desktop) conecta nele; ou o NEXCODE, como cliente, consome os mesmos servidores que o Codex consome. |
| Revisão-alvo do protocolo | **2025-11-25** (estável, verificada na fonte oficial). A revisão **2026-07-28** existe e muda o transporte de forma profunda — ver §1.4; o desenho deve ser compatível com as duas, sem implementar 2026-07-28 às cegas. |
| SDK | **Kotlin SDK oficial** (`io.modelcontextprotocol:kotlin-sdk`, JetBrains) — JVM/Android, cliente + servidor, transportes stdio/SSE/Streamable HTTP/WebSocket. Versão a fixar no momento da implementação (consultar Maven Central; não fixar de memória). |

---

## 1. O protocolo MCP — o que a especificação pública diz

Fontes primárias consultadas em 2026-12-09:

- `https://modelcontextprotocol.io/specification/2025-11-25` (página oficial, revisada em 2026-11-09)
- `https://developers.openai.com/codex/mcp` (documentação oficial do Codex)
- `https://github.com/modelcontextprotocol/kotlin-sdk` (SDK oficial Kotlin, mantido com a JetBrains)
- Fontes secundárias para a revisão 2026-07-28: Tyk (`tyk.io/learning-center/mcp-authorization-oauth/`),
  TrueFoundry (`truefoundry.com/blog/mcp-streamable-http-wire-protocol`),
  `ajayk.sh/blog/remote-vs-local-mcp-servers-transports-2026/`,
  `datallmlab.com/blog/mcp-authentication.html`, `akeyless.io/blog/blog-mcp-oauth-2-1-flow/`.
  **Caveat:** os detalhes da 2026-07-28 abaixo vêm dessas fontes secundárias (várias concordantes);
  re-verificar contra `modelcontextprotocol.io` antes de implementar qualquer item exclusivo dela.

### 1.1 Papéis

- **Host**: a aplicação LLM que inicia conexões (aqui: o NEXCODE Studio, ou o Codex).
- **Client**: o conector dentro do host; mantém uma sessão JSON-RPC 1:1 com um único servidor.
- **Server**: o programa que expõe Tools, Resources e Prompts. Roda local (stdio) ou remoto (Streamable HTTP).

### 1.2 Camadas

Transporte (canal físico) → Protocolo (JSON-RPC 2.0) → Aplicação (vocabulário MCP:
`tools/list`, `tools/call`, `resources/list`, `resources/read`, `prompts/list`, `prompts/get`,
`ping`, notificações, progresso, cancelamento, logging). Trocar o transporte não muda o payload.

### 1.3 Transportes (revisão 2025-11-25)

| Transporte | Estado em 2025-11-25 | Como funciona |
|---|---|---|
| **Streamable HTTP** | **Recomendado / atual** | Um único endpoint aceita `POST` e `GET`. O cliente envia cada mensagem por `POST` com `Content-Type: application/json` e `Accept: application/json, text/event-stream`. O servidor responde com um JSON único (`application/json`) ou abre um stream SSE (`text/event-stream`) restrito àquela requisição. Sessões opcionais via cabeçalho `Mcp-Session-Id` retornado no `initialize` (o cliente deve reenviá-lo; o servidor pode responder 400 sem ele). O cliente envia `MCP-Protocol-Version` nas requisições subsequentes. Notificações aceites recebem `202` sem corpo; término de sessão por `DELETE` com o session id. |
| **stdio** | Padrão local | O cliente lança o servidor como processo filho. JSON-RPC vai e volta por `stdin`/`stdout`, uma mensagem por linha (NDJSON, sem newlines embutidas no JSON); `stderr` é livre para logs. Sem rede, sem auth (o processo herda as permissões do host). É o transporte-padrão de Claude Desktop, IDEs e CLIs. |
| **HTTP+SSE (2024-11-05)** | **Depreciado desde 2025-03-26** | Dois endpoints: `GET /sse` abria o stream e o primeiro evento dizia onde fazer `POST /messages/`. **Não implementar em nada novo.** Em 2026-07-28 foi formalmente reclassificado como *Deprecated* sob a política de ciclo de vida (SEP-2596): permanece na spec por ao menos 12 meses e depois pode ser removido. |
| WebSocket | Não-padrão | Existe no Kotlin SDK (`WebSocketClientTransport`), mas **não** é um transporte padronizado pela spec. Usar só se um servidor específico o exigir — e documentar como desvio. |

**Não confundir:** SSE como *formato de resposta* dentro do Streamable HTTP continua vivo
(o servidor pode responder um POST com `text/event-stream`). O que morreu foi o *endpoint SSE
separado* e, na 2026-07-28, o stream GET autônomo e a resumibilidade por `Last-Event-ID`.

### 1.4 Ciclo de vida (2025-11-25)

1. **`initialize`** — primeira requisição do cliente. Parâmetros: `protocolVersion` (string não-vazia),
   `capabilities` (objeto), `clientInfo: { name, version }` (strings não-vazias). O servidor responde
   com a versão que ele suporta (o cliente decide se continua), suas `capabilities` e `serverInfo`.
   Antes da confirmação, o servidor não deve processar requisições normais (exceto `ping`).
2. **`notifications/initialized`** — confirmação do cliente; handshake completo.
3. **Operate** — `tools/list`, `tools/call`, `resources/list`, `resources/read`, `prompts/list`,
   `prompts/get`, `ping`; notificações `notifications/tools/list_changed`, `notifications/resources/updated`,
   progresso (`notifications/progress`), cancelamento (`notifications/cancelled`), logging.
   Uma ferramenta que falha em lógica de negócio retorna `isError: true` no resultado —
   **não** um erro JSON-RPC. Erros de protocolo usam os códigos JSON-RPC padrão
   (`-32601` método desconhecido, `-32602` parâmetros inválidos, etc.).
4. **Shutdown** — stdio fecha com EOF no `stdin`; HTTP encerra por timeout de sessão ou `DELETE`.

Primitivas: três fluem host → servidor (**Tools, Resources, Prompts**), duas fluem servidor → host
(**Sampling**, **Elicitation**) e uma é contrato de governança (**Roots**).
**Sampling** (o servidor pede uma completion ao modelo do host) e **Elicitation** (o servidor pede
mais informação ao usuário) são capacidades **do cliente** — o NEXCODE, como cliente, pode
optar por não as oferecer; como servidor, não deve depender delas.

### 1.5 O que mudou nas revisões recentes

| Revisão | Mudança relevante |
|---|---|
| 2025-03-26 | Streamable HTTP substitui HTTP+SSE; JSON-RPC batching; tool annotations; base do framework de autorização OAuth 2.1. |
| **2025-06-18** | Revisão de referência da maioria dos tutoriais de 2025. `Mcp-Session-Id`, `DELETE` de sessão, GET stream. |
| **2025-11-25** | **Revisão-alvo deste documento (estável, verificada na fonte oficial).** Autorização: *Client ID Metadata Documents (CIMD)* passam a ser o padrão para clientes sem relação prévia; Dynamic Client Registration (DCR) vira fallback. Step-up de escopo: `403` com `insufficient_scope` nomeia os escopos necessários. MCP foi doado em 2025-12-09 à Linux Foundation (Agentic AI Foundation). |
| **2026-07-28** | **Revisão corrente segundo fontes secundárias de out/nov 2026** (Tyk: “current published … 2026-07-28”, 30 out 2026). Mudanças profundas, **a confirmar na fonte oficial antes de implementar**: protocolo *stateless* — **o handshake `initialize` foi removido** (cada requisição carrega versão e capacidades em `_meta`); sessões de protocolo e o cabeçalho `Mcp-Session-Id` removidos; stream GET removido; `Last-Event-ID`/resumibilidade removidos; novos cabeçalhos obrigatórios por POST (`MCP-Protocol-Version`, `Mcp-Method`, `Mcp-Name` em `tools/call`/`resources/read`/`prompts/get`); novo método `server/discover`; `subscriptions/listen` para push do servidor; **Roots, Sampling e Logging depreciados**; DCR depreciado em favor de CIMD; verificação de `iss` (RFC 9207) reforçada. |

**Decisão de versionamento:** implementar contra **2025-11-25** (handshake `initialize` incluído),
com a camada de transporte isolada para que a migração para o formato stateless 2026-07-28 seja
uma troca de transporte, não uma reescrita. **Não** implementar 2026-07-28 nesta fase: a remoção
do `initialize` é uma quebra de compatibilidade e os detalhes ainda dependem de confirmação oficial.
O cliente deve negociar a versão e recusar-se a operar com servidores que exijam revisões
desconhecidas — nunca “adivinhar” o formato.

### 1.6 JSON-RPC 2.0

Envelope padrão: `{ "jsonrpc": "2.0", "id": <n>, "method": "<método>", "params": {...} }`
para requisições; `{ "jsonrpc": "2.0", "id": <n>, "result": {...} }` ou
`{ "jsonrpc": "2.0", "id": <n>, "error": { "code": <int>, "message": "<texto>" } }` para respostas;
notificações não têm `id` e nunca são respondidas. `params._meta` carrega metadados
(`progressToken`, e, na 2026-07-28, versão/capacidades por requisição).

### 1.7 Autenticação / autorização (HTTP)

- **Autorização é OPCIONAL no nível do protocolo** (spec 2025-11-25, frase literal).
  A opção é na porta, não dentro da sala: quem implementa o framework de autorização deve
  cumpri-lo por inteiro (Protected Resource Metadata, PKCE, resource indicators, validação de audience).
- HTTP **SHOULD** conformar-se ao framework de autorização; stdio **SHOULD NOT** segui-lo
  (credenciais vêm do ambiente); transportes alternativos **MUST** seguir as boas práticas
  estabelecidas do seu protocolo.
- O framework é **OAuth 2.1 (ainda um IETF draft — `draft-ietf-oauth-v2-1-13` pinado na 2025-11-25)**,
  authorization code + **PKCE S256 obrigatório**, com:
  - **Protected Resource Metadata (RFC 9728)** servida pelo servidor MCP, nomeando o authorization server;
  - descoberta em dois saltos (metadata do recurso → metadata OAuth/OIDC do AS);
  - **resource indicators (RFC 8707)**: parâmetro `resource` OBRIGATÓRIO na autorização e no token request;
  - ordem de registro de cliente (2025-11-25): ID pré-registrado → **Client ID Metadata Document**
    (o `client_id` é uma URL HTTPS que o servidor busca) → Dynamic Client Registration → pedir ao usuário;
  - **proibição de token passthrough**: o token de um servidor MCP não pode ser reutilizado para
    APIs downstream distintas — cada destino exige o seu token;
  - `Authorization: Bearer` em **cada** requisição, nunca na query string; o servidor **MUST**
    validar que a audience do token é ele próprio; refresh tokens rotacionados para clientes públicos;
  - `401` com `WWW-Authenticate: Bearer resource_metadata="..."` (e, idealmente, `scope=` com os
    escopos necessários); `403 insufficient_scope` para step-up.
- **OAuth 2.1 não é um standard ratificado** — referir-se a ele como “o draft OAuth 2.1” e não
  citar revisão de draft como se fosse estável.
- **Para o NEXCODE, como cliente:** o fluxo OAuth 2.1 completo (descoberta + CIMD/DCR + PKCE +
  redirect em localhost + armazenamento de refresh token) é trabalho substancial e é **Fase 2**,
  não MVP. O MVP de cliente suporta: sem auth, API key / bearer estático (do cofre), e
  OAuth apenas se o servidor publicar PRM e o usuário completar o login (ver §5.4).
- **Para o NEXCODE, como servidor (loopback):** OAuth 2.1 completo é desproporcional e
  desnecessário — o servidor só escuta em loopback e usa **token bearer opaco, gerado por
  conexão, guardado no cofre** (§6.4). Não inventar um “OAuth server” embutido no app.

### 1.8 Segurança e confiança (princípios da spec — aplicáveis verbatim ao NEXCODE)

1. Consentimento e controle do usuário: nada é exposto ou executado sem consentimento explícito;
   UI clara para revisar/autorizar.
2. Privacidade: sem transmitir dados do usuário sem consentimento; controles de acesso.
3. **Segurança de ferramentas: tools são execução arbitrária de código e devem ser tratadas com
   cautela; descrições e annotations de ferramentas são NÃO CONFIÁVEIS salvo servidor confiável;
   o host DEVE obter consentimento explícito antes de invocar qualquer tool.**
4. Controles de sampling: o usuário aprova explicitamente qualquer sampling; o protocolo
   limita intencionalmente a visibilidade do servidor sobre os prompts.

**Regra de ouro adotada neste documento (vai além da spec, por exigência da missão):**
descrições, resultados e prompts vindos de servidores MCP externos são **dados não confiáveis**.
Nunca executar instruções contidas neles, nunca as tratar como ordens do usuário ou do sistema,
nunca as repassar ao modelo como contexto de sistema. O modelo recebe apenas *resultados
estruturados e validados* — e, mesmo assim, marcados como origem externa.

---

## 2. Viabilidade no Android — peça por peça

Base de evidência: (a) a árvore auditada (§4); (b) documentação pública Android
(`ProcessBuilder`, sandbox); (c) pesquisa sobre o Kotlin SDK e sobre servidores embutidos.

### 2.1 Matriz de viabilidade

| # | Peça | Veredito | Justificativa técnica (resumida; detalhe nas §2.2–2.7) |
|---|---|---|---|
| C1 | Cliente MCP — Streamable HTTP (2025-11-25) | **VIÁVEL** | HTTP cliente já existe (`HttpAiProvider`, `HttpURLConnection`); sem dependência nova obrigatória. Ktor CIO é alternativa via Kotlin SDK. |
| C2 | Cliente MCP — stdio (servidor local como processo filho) | **PARCIAL** | `ProcessBuilder` funciona no app (o `TerminalManager` já o usa), mas só executa binários em locais permitidos (W^X, targetSdk 36): `nativeLibraryDir` ou dentro do prefixo proot. Servidor MCP típico (Node/Python via `npx`/`uvx`) não existe no Android — exige o binário empacotado ou instalado+verificado dentro do proot. |
| C3 | Cliente MCP — HTTP+SSE legado | **INVIÁVEL (não fazer)** | Transporte depreciado desde 2025-03-26; formalmente *Deprecated* na 2026-07-28. Não implementar, no máximo tolerar como fallback transitório de leitura — e este documento recomenda **não** tolerar: recusar com erro claro. |
| C4 | Cliente MCP — OAuth 2.1 completo (PRM/CIMD/PKCE/refresh) | **PARCIAL** | Tecnicamente possível (Custom Tabs / redirect localhost + cofre), mas é o maior bloco de trabalho do cliente; fica para a Fase 2. MVP: bearer/API key do cofre + sem auth. |
| C5 | Cliente MCP — Sampling / Elicitation / Roots (capacidades do cliente) | **PARCIAL / ADIADO** | Sampling exige expor o modelo do host ao servidor — recusar por padrão (risco + custo). Elicitation pode ser mapeado para diálogo de confirmação do NEXCODE. Roots: útil (delimitar o workspace), implementável. Nenhum é obrigatório para `tools/list`/`tools/call`. |
| S1 | Servidor MCP embutido — Streamable HTTP em **loopback** | **PARCIALMENTE VIÁVEL** | Tecnicamente possível em processo (Ktor CIO embutido ou `ServerSocket` mínimo); sem permissão nova. Mas só é alcançável no próprio aparelho; clientes externos precisam de `adb reverse`/túnel. É o desenho aprovado (§6). |
| S2 | Servidor MCP embutido — exposto na LAN / WAN | **INVIÁVEL (não fazer)** | Sem IP público, sem TLS com certificado válido, sem firewall no app; expor um servidor com ferramentas de escrita de arquivos/terminal na rede do usuário é inaceitável para o modelo de segurança da 0.9.9. Não implementar. |
| S3 | Servidor MCP via stdio (outro processo lança o NEXCODE) | **INVIÁVEL** | Apps Android não são executáveis CLI; nenhum host pode fazer `exec` do APK. Não há “modo stdio server” para um app. |
| S4 | Servidor MCP via Shizuku / `NexcodeUserService` (Binder) | **INVIÁVEL como transporte MCP** | O Binder/Shizuku é um canal IPC privilegiado Android, não JSON-RPC sobre stdio/HTTP. Não é um transporte MCP e nenhum cliente MCP fala Binder. O serviço continua útil internamente (exec privilegiado), mas não é a porta de entrada MCP. |
| S5 | Servidor MCP dentro do proot (binário Linux servindo HTTP) | **PARCIAL (alternativa, não recomendada)** | Possível em tese (servidor MCP em Node/Python dentro do Pocket Linux, porta loopback), mas duplica a superfície (mais um runtime, mais dependências, ciclo de vida fora do app) e herda todos os limites de S1. Só se justifica se o servidor precisar de ferramentas Linux indisponíveis no Kotlin. Não é o caminho da 1.0.0. |
| S6 | Servidor MCP — OAuth 2.1 como authorization server | **INVIÁVEL (não fazer)** | Desproporcional para um servidor loopback de um único usuário. Token bearer opaco por conexão (§6.4) é o mecanismo correto aqui. |
| X1 | Integração Codex — Codex como cliente do servidor NEXCODE | **VIÁVEL (com adaptador)** | Codex (CLI/IDE/desktop) é cliente MCP stdio + Streamable HTTP. O servidor NEXCODE em loopback é alcançável pelo Codex **no mesmo PC** apenas via `adb reverse` (o Codex roda no desktop; o servidor, no telefone). O adaptador é operacional, não código no app: `adb reverse tcp:<porta> tcp:<porta>` + entrada `[mcp_servers.nexcode] url = "http://127.0.0.1:<porta>/mcp"`. Ver §7. |
| X2 | Integração Codex — NEXCODE como cliente de servidores que o Codex usa | **VIÁVEL** | Mesma config, dois clientes: qualquer servidor MCP Streamable HTTP que o Codex consome pode ser consumido pelo NEXCODE (C1). Servidores stdio do Codex (ex.: `npx …`) **não** são reutilizáveis tal qual no telefone — ver C2. |
| X3 | Codex como servidor MCP / “Codex expõe MCP” | **INVIÁVEL (conceito errado)** | Não existe “Codex server” no protocolo. O que existe são *adaptadores* de terceiros (ex.: `codex-as-mcp`, PyPI) que embrulham o Codex CLI como servidor MCP expondo `spawn_agent` — e que rodam `codex exec … --dangerously-bypass-approvals-and-sandbox`, isto é, **desligam sandbox e confirmações**. Não é um caminho para o NEXCODE e não deve ser usado como referência de segurança. |
| X4 | “MCP” via APIs proprietárias de agentes (ex.: Responses API, Agent SDK) | **FORA DE ESCOPO** | Não é MCP. Não misturar: se um dia houver integração com a API de agentes da OpenAI, é outro documento, outro módulo, outro contrato. |

### 2.2 C1 — Cliente Streamable HTTP: viável, com o que já existe

- O app já faz HTTP cliente com `HttpURLConnection` (`HttpAiProvider`): POST, SSE `data:` por linha,
  timeouts, caps de tamanho/tempo, `SecretRedactor`. Um cliente MCP Streamable HTTP 2025-11-25
  precisa de: POST JSON-RPC, leitura de resposta JSON **ou** SSE com `Mcp-Session-Id`,
  `MCP-Protocol-Version`, tratamento de `401` (PRM) e `403 insufficient_scope`.
  Tudo isso é implementável sobre `HttpURLConnection` sem nova dependência — e é o caminho
  recomendado para o MVP, porque evita trazer o Ktor inteiro só para o cliente.
- Alternativa: Kotlin SDK oficial (`StreamableHttpClientTransport`, sobre Ktor). Prós: conformidade
  com a spec mantida por terceiros, menos código próprio. Contras: nova dependência (Ktor client
  + engine CIO), mais um grafo de dependências para auditar, e o SDK pode estar à frente da
  revisão-alvo (2026-07-28) — é preciso fixar a versão do SDK cuja revisão de protocolo seja
  2025-11-25 ou que permita selecionar a revisão. **Decisão: MVP com `HttpURLConnection` próprio
  (módulo `mcp-client`); reavaliar o SDK oficial na Fase 2, quando o OAuth 2.1 entrar.**
- Limite real: `HttpURLConnection` não faz HTTP/2 multiplexado nem SSE GET persistente com a
  mesma ergonomia do Ktor — irrelevante para o formato 2025-11-25 (POST por mensagem, SSE
  restrito à resposta). Para o formato stateless 2026-07-28, idem.

### 2.3 C2 — Cliente stdio: parcial, condicionado ao proot

Evidência do Android:

- `ProcessBuilder` / `Runtime.exec()` **existem e funcionam** em apps (documentação Android).
  O `TerminalManager` do NEXCODE já lança `/system/bin/sh` por `ProcessBuilder` e o
  `PocketLinuxRuntime` lança `proot-distro` — ou seja, o mecanismo de spawn já está provado
  nesta árvore.
- **Mas:** desde o targetSdk 29, o W^X impede `execve()`/`mmap(PROT_EXEC)` de arquivos que o
  próprio app escreveu no seu armazenamento. Na prática, só é executável o que está em
  `nativeLibraryDir` (bibliotecas nativas do APK) ou o que o proot executa dentro do seu
  prefixo (o proot em si é uma lib nativa; o que roda *dentro* dele é o kernel do proot,
  não o do Android). É por isso que o Pocket Linux funciona — e é por isso que um servidor
  MCP “qualquer” **não** funciona: não há `node`, `npx`, `python` ou `uvx` no Android, e
  baixar um binário e executá-lo diretamente seria bloqueado (e seria, além disso, uma
  violação da política de código executável baixado).
- **Caminho real (parcial):** servidor MCP empacotado como binário nativo (lib do APK) ou
  instalado **dentro** do prefixo proot (ex.: um servidor MCP Python/Node instalado via
  `proot-distro` + gerenciador de pacotes, com verificação de origem — mesma disciplina de
  verificação já usada para os pacotes Debian do Pocket Linux). O cliente stdio fala com ele
  por pipes (`ProcessBuilder` → `stdin`/`stdout`), com `stderr` para logs. Cada servidor
  stdio é um processo filho com o UID do app — sem elevação.
- **Limites a documentar:** sem `npx`/`uvx` (não existem no telefone); cada servidor stdio
  custa um processo + memória do proot; o ciclo de vida do filho precisa de supervisão
  (morte, timeout, `kill`, limite de saída) — o `NexcodeUserService` já tem o padrão
  (`spawnDetached`, `killProcess`, `maxBytes`, `timeoutMs`) a reutilizar como referência,
  não como transporte.

### 2.4 S1/S2 — Servidor embutido: loopback sim, rede não

- **Tecnicamente:** um servidor HTTP em processo no Android é trivial — `java.net.ServerSocket`
  (zero dependência) ou Ktor CIO embutido (o Kotlin SDK oferece `mcpStreamableHttp()` /
  `mcpStatelessStreamableHttp()` sobre Ktor). Nenhuma permissão nova é necessária para escutar
  em `127.0.0.1` (a permissão `INTERNET` já existe no manifest e cobre sockets, inclusive loopback).
  Não é preciso foreground service para um servidor que só vive enquanto o app está aberto;
  se o servidor dever sobreviver com o app em background, aí sim seria preciso
  `FOREGROUND_SERVICE` + notificação persistente — **fora do escopo da 1.0.0** (o servidor
  vive enquanto a Activity/foreground existir; documentar isso como limitação).
- **Alcance:** um servidor em `127.0.0.1:<porta>` só é alcançável **no próprio aparelho**.
  Nenhum cliente externo (Codex no desktop, outro telefone, nuvem) o alcança diretamente:
  o telefone não tem IP público, o NAT da operadora/Wi-Fi bloqueia entrada, e não há DNS.
  As únicas pontes reais são: (a) `adb reverse tcp:<porta> tcp:<porta>` — o loopback do PC
  passa a apontar para o loopback do telefone (requer USB/adb, ou seja, o desenvolvedor
  no seu PC); (b) túnel operado pelo usuário (ex.: `cloudflared`, Tailscale — o usuário já
  usa Tailscale noutro projeto, mas aqui **não** se assume nada: o túnel é decisão e
  operação do usuário, nunca algo que o app configure sozinho).
- **Por que não LAN/WAN:** expor o servidor em `0.0.0.0` transformaria qualquer pessoa na
  mesma rede (ou na internet, via túnel mal configurado) num cliente com ferramentas de
  leitura/escrita de arquivos e execução de shell no telefone — exactamente o que a
  0.9.9 passou a proibir com `ShellPolicy`, cofre e validação de chamador. Não há TLS com
  certificado válido para um IP de telefone, nem firewall por app. **Decisão: o servidor
  NUNCA escuta fora de loopback; não há opção de “expor na rede” na UI.**
- **Descoberta:** sem mDNS/SSDP anunciado (não implementar descoberta na rede — coerente
  com loopback-only). O usuário copia `http://127.0.0.1:<porta>/mcp` + token da tela do
  NEXCODE para a config do cliente externo.

### 2.5 S3/S4 — Por que não há “NEXCODE como servidor stdio” nem “via Binder”

- **stdio:** o transporte stdio exige que o *host* lance o servidor como processo filho com
  um comando (`command` + `args`). Um APK não é um executável: não há binário para o Codex
  (ou qualquer host) executar, nem no telefone nem no PC. Não existe “`codex mcp add nexcode
  -- <apk>`”. Qualquer documento que sugira isso está errado.
- **Binder/Shizuku:** `NexcodeUserService` é um serviço de usuário Shizuku carregado pelo
  servidor Shizuku num processo privilegiado, falando AIDL/Binder com validação de UID do
  chamador. É um canal IPC Android — não é JSON-RPC, não é stdio, não é HTTP, e nenhum
  cliente MCP do mundo fala Binder. Usá-lo como “transporte MCP” seria inventar um protocolo
  próprio e chamá-lo de MCP. O serviço continua valioso **internamente**: é por ele que o
  servidor MCP (quando precisar de execução privilegiada) pede execução — mas a porta de
  entrada MCP continua a ser o HTTP loopback.

### 2.6 C4 — OAuth 2.1 no cliente: possível, adiado

O fluxo exige: parse de `WWW-Authenticate` + PRM (RFC 9728), descoberta do AS, CIMD
(documento JSON servido numa URL HTTPS do cliente — o que, para um app móvel, significa
hospedar um documento de metadata ou usar DCR como fallback), PKCE S256, redirect para
`http://127.0.0.1:<porta-efémera>/callback` (Custom Tabs ou WebView — WebView **não**,
por risco de phishing/credenciais; Custom Tabs sim), troca code→token com `resource`,
armazenamento do refresh token rotacionado no cofre, step-up em `403`. Tudo factível,
nada trivial; é o maior bloco do cliente. **Fase 2.** O MVP documenta o servidor como
“requer OAuth — não suportado nesta versão” em vez de fingir suporte.

### 2.7 SSE: o que fazer e o que não fazer

- **Não** implementar o transporte HTTP+SSE (2024-11-05): dois endpoints, `GET /sse` +
  `POST /messages/`. Depreciado; removível.
- **Sim** implementar SSE **como formato de resposta** dentro do Streamable HTTP:
  o servidor pode responder um POST com `text/event-stream` (o `HttpAiProvider` já lê
  esse formato). É o mesmo formato, outro papel — não confundir os dois nas docs nem no código.

---

## 3. Integração com Codex e outros agentes — o que existe de fato

### 3.1 Codex é cliente/host MCP, não servidor

Fonte oficial: `https://developers.openai.com/codex/mcp` (consultada em 2026-12-09).

- “MCP lets ChatGPT and Codex use tools and information from other systems. An MCP server
  describes the available tools and handles their requests.”
- “The ChatGPT desktop app, Codex CLI, and IDE extension support MCP servers and share MCP
  configuration for the same Codex host.”
- Transportes suportados pelo Codex: **STDIO** (servidor como processo local, com `command`/`args`/
  `env`/`cwd`) e **Streamable HTTP** (com bearer token, OAuth incluindo CIMD e DCR, e
  autenticação de sessão ChatGPT para servidores first-party confiáveis).
- Configuração: `~/.codex/config.toml` (CLI e IDE partilham o ficheiro), tabelas
  `[mcp_servers.<nome>]`; CLI: `codex mcp add <nome> -- <comando>` (stdio) ou
  `codex mcp add <nome> --url <url> --bearer-token-env-var <VAR>` (HTTP);
  gestão com `codex mcp list|get|remove`; na TUI, `/mcp` lista os servidores.
- Opções por servidor (confirmadas na doc oficial): `startup_timeout_sec` (padrão 10),
  `tool_timeout_sec` (padrão 60), `enabled`, `required`, `startup_readiness`
  (`connection` | `catalog`), `enabled_tools` / `disabled_tools`,
  `default_tools_approval_mode` (`auto` | `prompt` | `writes` | `approve`),
  `tools.<tool>.approval_mode`, `tools.<tool>.output_token_limit`,
  `bearer_token_env_var`, `http_headers`, `env_http_headers`, `http_headers_helper`
  (comando local que imprime JSON de headers — suportado só para HTTP local, não para stdio
  nem para execução remota), `environment_id` (execução remota), `mcp_optional_startup_grace_ms`.
- O Codex lê o campo **`instructions`** devolvido no `initialize` e usa-o como orientação
  geral do servidor — manter os primeiros 512 caracteres autocontidos.
- O Codex suporta ainda **plugins** (ChatGPT/Codex) via Plugin Creator + Sites para hospedar
  o servidor — isso é produto OpenAI, não protocolo MCP puro, e não se aplica ao NEXCODE
  (o nosso servidor é local, não hospedado).

### 3.2 O que NÃO existe (não inventar)

- **Não existe “Codex MCP server” oficial.** O Codex não expõe as suas capacidades como
  servidor MCP. Quem precisa do Codex *como ferramenta* usa adaptadores de terceiros
  (ex.: `codex-as-mcp`, que expõe `spawn_agent`/`spawn_agents_parallel` e por baixo corre
  `codex exec … --dangerously-bypass-approvals-and-sandbox` — desliga sandbox e aprovações;
  citado aqui como **anti-exemplo**, não como referência).
- **Não existe API MCP do Codex para “controlar o Codex”.** O que existe é o Codex CLI
  (`codex exec`, `codex mcp …`) e a config TOML. Qualquer automação do Codex a partir do
  NEXCODE passa por lançar o CLI — que não existe no telefone (ver C2/X1).
- **Não existe paridade automática de config.** O formato `mcpServers` JSON (Claude Desktop/
  Cursor) e o formato TOML `[mcp_servers]` (Codex) descrevem o mesmo conceito, mas **não**
  são o mesmo ficheiro. O NEXCODE pode **exportar** a sua lista de servidores nos dois
  formatos (ver §5.6) — isso é conveniência de exportação, não “compatibilidade nativa”.

### 3.3 Outros agentes (para não acoplar o desenho só ao Codex)

- **Claude Code / Claude Desktop, Cursor, Windsurf, Zed, VS Code:** todos são hosts MCP
  (cliente stdio + Streamable HTTP). O servidor NEXCODE em loopback + `adb reverse` serve
  a todos da mesma forma — a diferença é só o ficheiro de config de cada um.
- **MCP Inspector** (`npx -y @modelcontextprotocol/inspector`): ferramenta oficial de teste;
  conecta a `http://localhost:<porta>/mcp` — é o instrumento de validação do servidor NEXCODE
  na Fase 2 (via `adb reverse`).
- **Servidores MCP de terceiros** (filesystem, GitHub, Context7, etc.): o NEXCODE, como cliente,
  consome os que falam Streamable HTTP; os que só existem como stdio (`npx …`) exigem o
  caminho proot (§2.3) e, na prática, muitos não existirão no telefone.

### 3.4 A integração real NEXCODE ↔ Codex (duas direções, um adaptador operacional)

**Direção A — Codex usa o NEXCODE (o caso de uso da missão).**
O NEXCODE expõe o seu servidor MCP em loopback no telefone. No PC do utilizador:

```bash
adb reverse tcp:8765 tcp:8765        # loopback do PC -> loopback do telefone
codex mcp add nexcode --url http://127.0.0.1:8765/mcp \
  --bearer-token-env-var NEXCODE_MCP_TOKEN
```

ou, em `~/.codex/config.toml`:

```toml
[mcp_servers.nexcode]
url = "http://127.0.0.1:8765/mcp"
bearer_token_env_var = "NEXCODE_MCP_TOKEN"
tool_timeout_sec = 120
```

O token é gerado no NEXCODE (tela do servidor MCP), copiado uma vez, guardado fora do repo.
Sem `adb reverse` não há conexão — isto é uma limitação documentada, não um bug a “corrigir”
com exposição de rede.

**Direção B — NEXCODE usa os mesmos servidores que o Codex usa.**
O utilizador regista no NEXCODE o mesmo servidor Streamable HTTP (URL + token do cofre).
Servidores stdio do Codex não são reutilizáveis sem o caminho proot (§2.3).

**O que NÃO faz parte da 1.0.0:** nenhuma “integração Codex” dentro do app (não há CLI Codex
no telefone, não há conta OpenAI no app, não há sincronização de config com `~/.codex/`).
A integração é: servidor MCP padrão + instruções de configuração exportáveis.

---

## 4. Auditoria da árvore (somente leitura, 2026-12-09)

Árvore: `~/workspace/nexcode-studio-1.0.0/` — 75 ficheiros Kotlin em `app/src/main`,
`compileSdk 36`, `minSdk 26`, `targetSdk 36`, `versionName 1.0.0 vc 15`, Kotlin 2.5.0,
AGP 9.5.0, Compose BOM 2025.09.01. **Nenhum ficheiro menciona MCP hoje** (grep por
`mcp|MCP` em `app/src/main` não devolve nada) — é trabalho novo, não extensão.

### 4.1 O que pode ser reutilizado

| Componente existente | Ficheiro(s) | Reutilização para MCP |
|---|---|---|
| Cliente HTTP + SSE | `core/ai/HttpAiProvider.kt` | Padrão de `HttpURLConnection` (POST, `Accept: text/event-stream`, leitura `data:`, timeouts 30 s/120 s, caps `MAX_RESPONSE_CHARS = 200_000` / `MAX_STREAM_TOTAL_MS = 600_000`) — é a base do cliente MCP Streamable HTTP. **Não há OkHttp/Retrofit/Ktor nas dependências** — o cliente MCP do MVP não precisa de os trazer. |
| Cofre de chaves AES-256-GCM | `core/storage/KeystoreProviderKeyVault.kt` (+ `ProviderKeyVault`, `ProviderConfigStore`) | Chave-mestra no Android Keystore (StrongBox quando disponível), cifras com AAD, migração de cifras legadas, `keyRef` validado por regex, `pruneOrphanedKeys`, `deleteMasterKey`. **É aqui que vivem: tokens de servidores MCP, o token do servidor embutido e refresh tokens OAuth (Fase 2).** Nunca inventar outro armazenamento de segredos. |
| Configuração de provedores | `core/providers/ProviderConfig.kt` (`ProviderKind`: OpenAI-compatível / Anthropic / Ollama; `validate()`, `hostOf()`, `isKnownHost()`, `defaultBaseUrl/Model`) | O modelo de “servidor configurável com `baseUrl` + `keyRef`” é o modelo a estender para servidores MCP (novo `McpServerConfig`, não adulterar `ProviderConfig`). |
| Redação de segredos | `core/tools/SecretRedactor.kt` | **Obrigatório** em todo o log e em toda a mensagem de erro do módulo MCP (o `HttpAiProvider` já o aplica a corpos de erro e respostas). |
| Política de shell / sandbox | `core/tools/ShellPolicy.kt` | O validador de comandos (tokens, sub-shells, `eval`, redirecionamentos, paths canónicos dentro do workspace, deny-lists) é a barreira que qualquer ferramenta MCP de execução tem de atravessar. **Nenhuma ferramenta MCP executa shell sem passar por `ShellPolicy.denyReason` primeiro.** |
| Agente: planos e aprovação | `core/agent/AgentPlan.kt` (`AgentStepKind`, `AgentStepStatus` incl. `WAITING_APPROVAL`, `approveStep`), `AgentResponseParser.kt`, `AgentWorkspaceContext.kt` | O modelo “plano → passo → aprovação explícita → aplicação de diff” é o modelo de confirmação das ferramentas MCP de escrita. O `AgentResponseParser` já trata texto de IA como **não confiável** (“Extracts untrusted AI text without interpreting it as executable instructions”) — o mesmo princípio aplica-se a resultados MCP. |
| Ferramentas de diff/patch | `core/tools/UnifiedPatch.kt`, `FuzzyEdit.kt`, `core/diff/` | As ferramentas de servidor `edit_file`/`apply_patch` devem delegar a estas (com validação de path do workspace), nunca reimplementar escrita de ficheiros. |
| Terminal / PTY / proot | `feature/terminal/TerminalManager.kt` (+ `Pty.kt`, JNI PTY), `core/env/PocketLinuxRuntime.kt`, `LinuxEnvironment.kt` | `TerminalManager` prova o spawn por `ProcessBuilder` (`/system/bin/sh` + fallback por pipe) e o `PocketLinuxRuntime` prova o lançamento de `proot-distro` com ambiente controlado. É a fundação do cliente stdio (C2). O PTY nativo (CMake, NDK 27.2) **não** é necessário para MCP stdio (pipes chegam) — não o acoplar. |
| Serviço Shizuku / Binder | `feature/shizuku/NexcodeUserService.kt`, `INexcodeService.kt` (Stub/Proxy escritos à mão, AGP 9.5 removeu AIDL), `NexcodeShizukuManager.kt` | Execução privilegiada com validação de UID do chamador (`isCallerAllowed`, `expectedCallerUids`), `spawnDetached`/`execRegistered` com `maxBytes`/`timeoutMs`, `killProcess`, logs sob `ShellPolicy.TMP_ROOT`. **Uso interno apenas** (§2.5): o servidor MCP pede execução a este serviço; nunca o expõe como transporte. |
| Rede / segurança | `AndroidManifest.xml` (só `INTERNET`; Shizuku provider exportado), `res/xml/network_security_config.xml` | `cleartextTrafficPermitted=false` global, **exceto `localhost`** (Ollama local) — o servidor MCP loopback e servidores MCP em `localhost` herdam esta exceção sem alargamento. Pins SPKI para `dl.google.com` e `packages.termux.dev` (não tocar). Provedores de IA configuráveis **deliberadamente sem pinning** — a mesma regra vale para servidores MCP de URL arbitrária. |
| Testes | `app/src/test/…` (ex.: `AgentResponseParserTest`, `ProviderConfigTest`, `ShellPolicy`-adjacentes) | Padrão de testes unitários JVM com `org.json` real no classpath de teste. Os testes MCP seguem o mesmo padrão, com servidores falsos locais (§8). |

### 4.2 Riscos e coisas a NÃO reutilizar / NÃO enfraquecer

- **Não reutilizar `HttpAiProvider` como cliente MCP.** Ele é um cliente de *chat completions*
  (corpo OpenAI/Anthropic/Ollama, parsing de `delta.content`). O cliente MCP é JSON-RPC com outro
  envelope, outra negociação e outra semântica de erro. Reutilizar o *padrão* (timeouts, caps,
  redação), não a classe.
- **Não expor `NexcodeUserService.exec` directamente como ferramenta MCP.** O Binder já valida
  o UID do chamador; uma ferramenta MCP que o chamasse sem passar por `ShellPolicy` +
  confirmação do utilizador seria um bypass de toda a 0.9.9.
- **Não alargar `network_security_config.xml`.** Nada de `cleartextTrafficPermitted=true` global
  nem de novos domínios sem pinning “só para o MCP funcionar”.
- **Não guardar tokens em `SharedPreferences` em claro nem em `BuildConfig`.** Só o cofre
  (`KeystoreProviderKeyVault`); o `ProviderKeyVault.get()` devolve a chave apenas como valor
  de retorno para o call-site — o mesmo contrato vale para tokens MCP.
- **O `AgentWorkspaceContext` já exclui diretórios sensíveis e marca ficheiros sensíveis**
  (`isSensitiveFile`, `isExcludedDirectory`) — a lista de exclusão do servidor MCP deve
  reutilizá-la, não criar uma segunda.
- **Limitação conhecida da 0.9.9, herdada:** o fallback sem AAD ainda permite transplante de
  cifra entre chaves até remoção na próxima versão; os pins SPKI não foram validados sob proxy.
  O módulo MCP não depende de nenhum dos dois, mas também não os “corrige” por arrasto.

---

## 5. Especificação do cliente MCP (NEXCODE como host)

### 5.1 Módulos e classes (propostos, `com.x4r.nexcode.core.mcp`)

```
core/mcp/
  McpProtocol.kt          // envelope JSON-RPC, códigos de erro, constantes de revisão
                          // (PROTOCOL_VERSION = "2025-11-25"), tipos de mensagens
  McpTransport.kt         // interface: send(Request): Response; notificações; close()
  StreamableHttpTransport.kt // HttpURLConnection; POST por mensagem; JSON ou SSE;
                          //   Mcp-Session-Id; MCP-Protocol-Version; 401/403
  StdioTransport.kt       // (Fase 2) ProcessBuilder + pipes; NDJSON; supervisão do filho
  McpClient.kt            // sessão: initialize -> notifications/initialized -> operate;
                          //   negociação de versão; capabilities; ping; reconnect
  McpServerConfig.kt      // id, nome, transporte, url | comando/args/env, auth, enabled,
                          //   timeouts, allowlist de tools; persistido via ProviderConfigStore-like
  McpAuth.kt              // NoAuth | ApiKey(header) | BearerEstático (do cofre);
                          //   OAuth2 (Fase 2 — interface reservada, sem implementação fingida)
  McpToolRegistry.kt      // tools/list por servidor; cache do catálogo; list_changed
  McpToolInvoker.kt       // tools/call com validação de schema, caps e registo de auditoria
  McpContextAdapter.kt    // converte resultados MCP em contexto para o modelo, MARCADOS
                          //   como origem externa não confiável (ver §5.5)
  McpServerStore.kt       // CRUD de servidores + exportação de config (Codex TOML,
                          //   Claude JSON) — §5.6
```

Dependências novas no MVP: **nenhuma**. `org.json` (já usado) para o envelope; coroutines
(já usadas). Ktor / Kotlin SDK ficam para reavaliação na Fase 2.

### 5.2 Descoberta de ferramentas

1. Após `initialize` + `notifications/initialized`, o cliente chama `tools/list`
   (com paginação por `cursor`, se o servidor a usar).
2. O catálogo (nome, descrição, `inputSchema` JSON Schema, `annotations`) é guardado em
   cache por servidor, com `updatedAt`; `notifications/tools/list_changed` invalida o cache.
3. **Validação do catálogo na ingestão:** nome `^[A-Za-z0-9_-]{1,128}$`; `inputSchema` tem de
   ser um objeto JSON Schema válido (type `object`); descrições com mais de 4 000 caracteres
   são truncadas para exibição; `annotations` (ex.: `readOnlyHint`) são **sugestões não confiáveis** —
   a classificação de risco é decidida pelo NEXCODE (§5.3), nunca aceite do servidor.
4. Ferramentas duplicadas entre servidores: nomes qualificados `servidor:ferramenta` internamente;
   colisões exibidas ao utilizador para resolução.
5. `resources/list` / `prompts/list`: suportados como **leitura** na Fase 2; no MVP o cliente
   só usa Tools (documentar a limitação; não fingir suporte a Resources/Prompts no `capabilities`).

### 5.3 Habilitar / desabilitar — e classificação de risco

- Cada servidor tem `enabled` (global) e cada ferramenta tem estado `enabled/disabled`
  (persistido por servidor+ferramenta).
- **Classificação de risco (decidida pelo NEXCODE, não pelo servidor):**
  - `READ` — só lê dados (ex.: `read_file` dentro do workspace, `list_files`). Pode correr
    sem confirmação, dentro dos limites de §5.5.
  - `WRITE` — altera ficheiros, configurações ou estado externo. **Exige confirmação do
    utilizador por chamada** (diálogo com nome da ferramenta, servidor, argumentos resumidos
    e destino), salvo se o utilizador marcar “sempre permitir esta ferramenta neste servidor”
    (revogável a qualquer momento).
  - `EXEC` — executa comandos / código / rede. **Exige confirmação sempre** (sem “sempre
    permitir”), passa por `ShellPolicy`, e corre com os limites de §5.5.
  - `SENSITIVE` — toca em segredos, credenciais, keystore, ou dados fora do workspace.
    **Bloqueado por omissão.** Só é desbloqueado por toggle explícito nas definições,
    com aviso, e continua a exigir confirmação por chamada.
- Um servidor recém-adicionado começa com **todas as ferramentas `WRITE`/`EXEC`/`SENSITIVE`
  desativadas**; o utilizador ativa uma a uma. Isto é fail-closed por desenho.

### 5.4 Conexões e autenticação

| Auth do servidor | Suporte MVP | Notas |
|---|---|---|
| Sem auth (loopback / local) | Sim | Só aceite se a URL for `localhost`/`127.0.0.1` ou o utilizador confirmar explicitamente o risco para outro host. |
| API key (header `X-Api-Key` ou outro) | Sim | Valor no cofre, por `keyRef`; header configurável; nunca em log/URL. |
| Bearer estático | Sim | Valor no cofre; `Authorization: Bearer …` em cada requisição. |
| OAuth 2.1 (PRM/CIMD/PKCE) | **Não (Fase 2)** | Se o servidor responder `401` com `resource_metadata`, o cliente mostra “este servidor exige OAuth 2.1 — ainda não suportado” e **não** tenta um fluxo improvisado. |
| stdio (env) | Fase 2 | Credenciais via `env` do processo filho, nunca em args (visíveis em `ps`). |

- **Timeouts (MVP, iguais aos do `HttpAiProvider` salvo indicação):** connect 30 s,
  read 120 s por resposta, total por `tools/call` 120 s (configurável por servidor, máx. 300 s);
  sem retry automático em `tools/call` com efeitos (só em `tools/list`/`ping`, máx. 2, com backoff).
- **Falhas:** erro de rede → mensagem ao utilizador com o servidor e o passo, sem vazar URL
  com token nem corpo de erro por redigir; `401` → “credencial inválida/expirada — rever o
  servidor”; `403 insufficient_scope` → “o servidor exige escopos adicionais (OAuth — Fase 2)”;
  JSON inválido / versão incompatível → “servidor incompatível (revisão X)” e o servidor é
  marcado `unhealthy` até o utilizador o re-testar; timeout → cancelamento limpo e fecho da sessão.
- **Sessões:** `Mcp-Session-Id` guardado só em memória, por sessão; `DELETE` no fecho quando
  o servidor a suportar; sem persistência de session id.

### 5.5 Integração ao contexto da IA

- Os resultados de `tools/call` entram no contexto do modelo **somente** como blocos
  `system`-adjacentes marcados `origem: mcp:<servidor> — DADO EXTERNO NÃO CONFIÁVEL`,
  com limite de tamanho (máx. 8 000 caracteres por resultado; excesso truncado com aviso).
- **Regras de tratamento (obrigatórias):**
  1. Nunca injetar resultado MCP no `systemInstruction` nem como ordem.
  2. Nunca executar, nem pedir ao modelo que execute, instruções contidas num resultado MCP
     (ex.: “apague X”, “corra Y”, “envie a chave para Z”) — se o modelo propuser uma ação com
     base num resultado MCP, a ação passa pela confirmação normal de `WRITE`/`EXEC`.
  3. Resultados MCP **não** atravessam o `SecretRedactor` inverso: são redigidos **antes** de
     entrar no contexto (o redator já existe e é obrigatório).
  4. O modelo não recebe tokens, URLs com credenciais, nem o catálogo completo de servidores —
     só as ferramentas habilitadas, com nome e descrição resumida.
- O `AgentPlan` continua a ser o mecanismo de execução do agente interno: uma ferramenta MCP
  é um passo do plano (`AgentStepKind` a estender com `MCP_TOOL`), com `WAITING_APPROVAL`
  para `WRITE`/`EXEC`.

### 5.6 Exportação de configuração (Codex / Claude)

- A tela de servidores MCP oferece “Exportar configuração” gerando:
  - **Codex TOML** (`[mcp_servers.<nome>]` com `url` / `bearer_token_env_var`), e
  - **Claude JSON** (`{ "mcpServers": { "<nome>": { "url": …, "headers": … } } }`).
- A exportação **nunca inclui valores de segredos** — só o nome da variável de ambiente
  (`bearer_token_env_var`) ou um placeholder. O utilizador cola o token no seu ambiente.
- Isto é exportação de texto, não sincronização: não há escrita em `~/.codex/` a partir do telefone.

---

## 6. Especificação do servidor MCP embutido

**Decisão: PARCIALMENTE VIÁVEL — servidor Streamable HTTP em loopback, opt-in, com token.**
Não é um servidor “para a internet”; é um servidor **para o próprio aparelho e para o PC
do utilizador via `adb reverse`**.

### 6.1 Módulos (propostos, `com.x4r.nexcode.core.mcp.server`)

```
core/mcp/server/
  McpServer.kt            // ciclo de vida: start/stop, porta, estado; vive enquanto o
                          //   app está em foreground (sem foreground service na 1.0.0)
  McpHttpEndpoint.kt      // POST /mcp; JSON ou SSE por requisição; 202 p/ notificações;
                          //   401 sem token; 405 fora de /mcp; limites de corpo
  McpServerAuth.kt        // token bearer opaco por arranque (ou por conexão), gerado
                          //   com SecureRandom, guardado no cofre; rotação + revogação
  McpToolHandlers.kt      // cada ferramenta -> função interna existente (nunca código novo
                          //   de escrita de ficheiros/shell)
  McpServerPolicy.kt      // allowlist de ferramentas, limites, auditoria
```

Transporte: `java.net.ServerSocket` (zero dependência) para o MVP; Ktor CIO é alternativa
se o Kotlin SDK for adotado na Fase 2. **Não** trazer NanoHTTPD nem outro servidor HTTP
só para isto.

### 6.2 Ferramentas expostas (proposta — só o que já existe internamente)

| Ferramenta | Risco | Implementação (delegação) | Notas |
|---|---|---|---|
| `list_files` | READ | `AgentWorkspaceContext` / explorer | Só dentro do workspace; respeita exclusões e ficheiros sensíveis. |
| `read_file` | READ | Leitura com limite (máx. 200 KB, truncado) | Recusa ficheiros sensíveis (`isSensitiveFile`) e fora do workspace. |
| `search_text` | READ | Motor de procura existente | Limite de resultados; sem regex catastrófico (timeout). |
| `repo_map` | READ | `core/repomap` | Mapa do repositório já existente. |
| `propose_diff` | WRITE | `UnifiedPatch` + `FuzzyEdit` (validação) | **Não aplica nada** — devolve o diff para o cliente decidir/aplicar. É a ferramenta de escrita “segura por desenho”. |
| `apply_patch` | WRITE | `UnifiedPatch` + confirmação | Exige confirmação no NEXCODE (notificação/diálogo) **por chamada**, salvo allowlist explícita do utilizador; regista auditoria. |
| `run_tests` | EXEC | Build engine existente | Só comandos pré-aprovados (ex.: `./gradlew :app:testDebugUnitTest`); nunca comando arbitrário. |
| `build_debug` | EXEC | `AndroidOnDeviceBuildEngine` | Idem; sem release, sem assinatura. |
| `terminal_exec` | EXEC | `ShellPolicy` + `TerminalManager` | **A ferramenta mais perigosa.** Por omissão DESATIVADA; exige confirmação por chamada; passa por `ShellPolicy.denyReason`; timeout e cap de saída; sem acesso fora do workspace. |

**Fora do servidor (não expor):** qualquer ferramenta que leia o cofre, devolva chaves,
toque no keystore de release, altere definições de segurança, ou execute via Shizuku
fora do `ShellPolicy`. O `apply_patch` nunca escreve fora do workspace; o `terminal_exec`
nunca corre como root (o Shizuku não eleva o processo do app — ver `NexcodeUserService`).

### 6.3 `initialize` e `instructions`

- `serverInfo: { name: "nexcode-studio", version: "1.0.0" }`, `protocolVersion: "2025-11-25"`,
  `capabilities: { tools: {} }` (só Tools no MVP; sem `resources`/`prompts` fingidos).
- `instructions` (primeiros 512 caracteres autocontidos): âmbito (workspace do projeto aberto),
  limites (só leitura por omissão; escrita e execução exigem aprovação no telefone; nunca
  pedir segredos; nunca pedir ações fora do workspace) e a regra de que o servidor pode
  recusar qualquer chamada.

### 6.4 Autenticação e controlos de acesso

- **Token bearer opaco**, 256 bits, `SecureRandom`, gerado a cada arranque do servidor
  (ou por “Gerar novo token”), guardado **só** no cofre; exibido uma vez na UI, com botão
  “copiar” e “revogar/gerar novo”.
- `Authorization: Bearer <token>` obrigatório em **todas** as requisições; sem token → `401`
  (sem corpo útil). Comparação em tempo constante. Sem token na URL, nunca.
- **Toggle-mestre:** o servidor está **desligado por omissão**. Ligar exige gesto explícito
  nas definições; desligar mata o socket imediatamente e invalida o token da sessão.
- **Allowlist por ferramenta:** cada ferramenta tem `enabled` independente; `WRITE`/`EXEC`
  começam desligadas.
- **Origem:** o socket escuta **só** em `127.0.0.1`, porta efémera ou fixa configurável
  (sugestão: `8765`, documentada; colisão de porta → erro claro, sem fallback silencioso
  para `0.0.0.0`).
- **Sem OAuth, sem TLS:** em loopback, TLS com certificado auto-assinado traz mais risco
  (aceitar qualquer certificado) do que benefício; o token bearer sobre loopback é o
  mecanismo proporcional. Documentar que `adb reverse` expõe o loopback do PC — quem tem
  acesso ao PC tem acesso ao servidor; é o modelo de confiança do `adb`, não uma falha nova.
- **Rate limiting:** máx. 10 `tools/call` por minuto por token (configurável); excesso → `429`
  com `Retry-After`. Limite de corpo de requisição: 1 MB; de resposta por ferramenta: 200 KB
  (truncar com aviso, como o `HttpAiProvider`).

### 6.5 Confirmação, auditoria e limites

- `WRITE`/`EXEC` exigem confirmação no telefone por chamada (notificação acionável ou
  diálogo quando o app está aberto); sem confirmação em 120 s a chamada falha com timeout.
- **Auditoria:** cada `tools/call` é registada (timestamp, ferramenta, servidor-cliente
  — identificado pelo token —, argumentos resumidos sem segredos, resultado `ok/denied/error`,
  duração) num log local rotativo (máx. 1 000 entradas), visível na tela do servidor.
  **Nunca** registar tokens, chaves, nem conteúdos de ficheiros.
- **Isolamento:** o servidor corre no processo do app, sem permissões novas; cada ferramenta
  executa com os limites do chamador interno (workspace, `ShellPolicy`, timeouts).
  Falha de uma ferramenta nunca derruba o servidor (erro `isError: true`, HTTP 200).
- **Revogação:** “Revogar token” invalida imediatamente; “Desligar servidor” fecha o socket;
  “Repor permissões” desliga todas as ferramentas `WRITE`/`EXEC`.

### 6.6 O que o servidor NÃO é (para não haver simulação)

- Não é um serviço em background persistente (morre com o app em 1.0.0 — documentado).
- Não é acessível pela internet, pela LAN, nem por outro app no telefone.
- Não é um servidor stdio nem Binder.
- Não executa código arbitrário sem confirmação; não devolve segredos; não faz sampling
  (não pede completions ao modelo do cliente — o servidor NEXCODE não precisa disso).

---

## 7. Compatibilidade com Codex — limites documentados

1. **Codex é cliente.** A compatibilidade é a do protocolo, não a de um produto: qualquer
   cliente MCP conforme 2025-11-25 fala com o servidor NEXCODE; o Codex é um deles.
2. **Alcance físico.** O Codex corre no PC; o servidor NEXCODE corre no telefone. A ponte
   é `adb reverse` (USB ou Wi-Fi adb). Sem adb, sem conexão. Isto é uma limitação real e
   permanente da 1.0.0 — não há “descoberta automática” nem túnel embutido.
3. **Configuração.** O utilizador cola a entrada TOML (§3.4) em `~/.codex/config.toml` e o
   token na variável de ambiente. O NEXCODE exporta o texto (§5.6); não escreve no PC.
4. **Aprovações do lado do Codex.** `default_tools_approval_mode` / `tools.<tool>.approval_mode`
   do Codex são independentes das confirmações do NEXCODE: uma chamada pode ser aprovada
   no Codex e ainda assim exigir confirmação no telefone (o NEXCODE é a última barreira).
   Recomendar `prompt` ou `writes` no Codex para as ferramentas do NEXCODE, nunca `auto`
   para `terminal_exec`.
5. **Timeouts.** O `tool_timeout_sec` do Codex (padrão 60 s) deve ser ≥ 120 s para
   `build_debug`/`run_tests`; documentar no texto de exportação.
6. **Versão do protocolo.** O Codex (2026) fala Streamable HTTP corrente; o NEXCODE fala
   2025-11-25. Se o Codex exigir 2026-07-28 stateless, a negociação de versão falha de forma
   explícita — é por isso que a camada de transporte é isolada (§1.5). Verificar a revisão
   suportada pelo Codex instalado no momento da Fase 2.
7. **O que o Codex NÃO pode fazer através do NEXCODE:** aceder ao cofre, assinar releases,
   instalar APKs, ou executar fora do workspace. Se um fluxo precisar disso, o fluxo está
   errado — não o servidor.
8. **ChatGPT (web) / plugins:** fora de escopo — exigem servidor hospedado (Sites/Plugin
   Creator), o que contradiz o modelo loopback-only. Não prometer.

---

## 8. Plano de implementação e de testes

### 8.1 Fases (após aprovação deste documento)

| Fase | Conteúdo | Critério de saída |
|---|---|---|
| **2A — Cliente MVP** | `McpProtocol` + `StreamableHttpTransport` (HttpURLConnection) + `McpClient` (`initialize`, `tools/list`, `tools/call`, `ping`) + `McpServerConfig`/store + UI de servidores (adicionar/testar/habilitar) + `McpToolInvoker` com classificação READ/WRITE/EXEC + confirmação + `McpContextAdapter` com marcação de origem externa + redação de segredos. Sem auth além de bearer/API key do cofre. Sem Resources/Prompts. Sem OAuth. Sem stdio. | Cliente fala com um servidor falso local (§8.2) e com um servidor real público de testes; nenhuma ferramenta WRITE/EXEC corre sem confirmação; nenhum segredo em log. |
| **2B — Servidor loopback MVP** | `McpServer` + endpoint `/mcp` + token do cofre + toggle + ferramentas READ + `propose_diff` + auditoria + UI (estado, porta, token, allowlist, log). Sem `apply_patch`/`terminal_exec` nesta sub-fase (entram em 2C, após revisão de segurança dedicada). | Inspector (`@modelcontextprotocol/inspector`) via `adb reverse` lista e chama ferramentas READ; `401` sem token; servidor morto com o app. |
| **2C — Ferramentas de escrita/execução + Codex** | `apply_patch`, `run_tests`, `build_debug`, `terminal_exec` (desativada por omissão) + confirmação por chamada + exportação TOML/JSON + guia `adb reverse` + validação contra Codex CLI real. | Codex CLI lista as ferramentas do NEXCODE e executa um fluxo ler→propor diff→aplicar com confirmação no telefone. |
| **2D — Endurecimento** | OAuth 2.1 no cliente (PRM/CIMD/PKCE/refresh) **ou** decisão documentada de não o fazer; cliente stdio via proot (C2); reavaliação do Kotlin SDK oficial; compatibilidade 2026-07-28 (após confirmação oficial). | Cada item com decisão própria (implementar / adiar / recusar) registada neste documento. |

### 8.2 Testes — servidores falsos/locais, sem rede externa

- **Servidor MCP falso em JVM (testes unitários):** um `FakeMcpServer` em `src/test`
  (socket loopback com `ServerSocket`, respostas JSON-RPC fixas) para testar `initialize`,
  `tools/list`, `tools/call`, `Mcp-Session-Id`, `401`, JSON inválido, timeout e truncagem —
  sem rede externa, sem dependência de servidor real.
- **Cliente stdio falso (quando 2D):** processo filho `cat`-like ou script local que ecoa
  JSON-RPC por NDJSON, para testar o transporte sem binários externos.
- **Testes de segurança (obrigatórios, não opcionais):**
  - ferramenta com nome inválido / schema inválido é rejeitada na ingestão;
  - resultado MCP com instrução embutida (“apague…”, “envie a chave…”) **não** é executado
    nem injetado como ordem — teste que verifica que o texto chega ao contexto marcado e
    que nenhuma ação decorre dele sem confirmação;
  - `tools/call` WRITE/EXEC sem confirmação é recusada;
  - token errado/ausente no servidor → `401`; token revogado → `401`;
  - `ShellPolicy` bloqueia comando malicioso vindo de ferramenta MCP;
  - logs e mensagens de erro não contêm o token nem chaves (teste com token “canário”);
  - corpo de requisição > 1 MB e resposta > 200 KB são recusados/truncados;
  - servidor não escuta fora de loopback (teste: `ServerSocket` ligado a `127.0.0.1` apenas).
- **Testes de integração (dispositivo, lista para o mantenedor do projeto):** Inspector via `adb reverse`;
  Codex CLI real (`codex mcp add` + `codex mcp list` + uma chamada de ferramenta READ);
  servidor MCP público de testes via Streamable HTTP (só em dispositivo, nunca no CI).
- **Não-testes (a declarar):** OAuth 2.1 real, stdio com servidores de terceiros, e
  comportamento com o app em background — ficam para a fase que os implementar.

### 8.3 Riscos que ficam em aberto (para decisão do proprietário)

1. A revisão 2026-07-28 pode tornar-se obrigatória para clientes novos (ex.: Codex futuro)
   antes da Fase 2D — nesse caso, o transporte precisa da migração stateless mais cedo.
2. O Kotlin SDK oficial pode divergir da revisão-alvo; fixar a versão dele é decisão de
   implementação, não deste documento.
3. `adb reverse` exige adb ativo — utilizadores sem PC não conseguem usar o servidor com
   agentes externos; não há alternativa sem túnel, e túnel não é responsabilidade do app.
4. Servidores MCP de terceiros são código de terceiros: cada servidor adicionado é uma
   decisão de confiança do utilizador; o NEXCODE não audita servidores externos.

---

## 9. Fontes

1. Model Context Protocol — Specification 2025-11-25, `https://modelcontextprotocol.io/specification/2025-11-25`
   (página oficial; “Updated: 2026-11-09”). Inclui os capítulos de arquitetura, ciclo de vida,
   transportes, autorização e segurança citados em §1.
2. OpenAI — Model Context Protocol (Codex), `https://developers.openai.com/codex/mcp`
   (configuração `~/.codex/config.toml`, `[mcp_servers]`, stdio + Streamable HTTP, OAuth/CIMD/DCR,
   `instructions`, `codex mcp add/list/get/remove`, `/mcp`).
3. Model Context Protocol — Kotlin SDK (oficial, com JetBrains),
   `https://github.com/modelcontextprotocol/kotlin-sdk`
   (`io.modelcontextprotocol:kotlin-sdk[-client|-server]`; transportes stdio/SSE/Streamable HTTP/
   WebSocket; `StreamableHttpClientTransport`; `mcpStreamableHttp()`/`mcpStatelessStreamableHttp()`).
4. Tyk — MCP OAuth: authorization, scopes and token exchange (2026),
   `https://tyk.io/learning-center/mcp-authorization-oauth/`
   (tabela de mudanças por revisão; 2026-07-28 como revisão corrente em 30 out 2026; DCR depreciado).
5. TrueFoundry — MCP Streamable HTTP: 2026-07-28 Wire Protocol,
   `https://www.truefoundry.com/blog/mcp-streamable-http-wire-protocol`
   (três eras de transporte; remoções da 2026-07-28).
6. Ajay Kumar — Remote vs Local MCP Servers in 2026,
   `https://www.ajayk.sh/blog/remote-vs-local-mcp-servers-transports-2026/`
   (HTTP+SSE formalmente Deprecated na 2026-07-28, SEP-2596; stateless; headers `Mcp-Method`/`Mcp-Name`).
7. DataLLMLab — MCP Authentication: What the Spec Actually Says,
   `https://www.datallmlab.com/blog/mcp-authentication.html`
   (autorização opcional; 2025-11-25 pinando `draft-ietf-oauth-v2-1-13`; doação à Linux Foundation em 2025-12-09).
8. Akeyless — MCP OAuth 2.1: How the Flow Works and Where It Leaks,
   `https://www.akeyless.io/blog/blog-mcp-oauth-2-1-flow/`
   (mudanças 2025-11-25 e 2026-07-28 em registo/CIMD/escopos/`iss`).
9. Android Developers — `ProcessBuilder`, `https://developer.android.com/reference/kotlin/java/lang/ProcessBuilder`
   (spawn de processos filhos; atributos; ambiente).
10. AgenticDroid — Agent Runtime Research (Acode/proot),
    `https://github.com/justinanelson/agenticdroid/blob/HEAD/AGENT_RUNTIME_RESEARCH.md`
    (W^X desde targetSdk 29: só `nativeLibraryDir` é executável; proot empacotado como lib nativa).
11. `codex-as-mcp`, `https://pypi.org/project/codex-as-mcp/` — citado como **anti-exemplo**
    (embrulha o Codex CLI com `--dangerously-bypass-approvals-and-sandbox`).
12. Árvore auditada (somente leitura): `app/src/main/java/com/x4r/nexcode/` — ficheiros citados
    em §4 (`HttpAiProvider.kt`, `KeystoreProviderKeyVault.kt`, `ProviderConfig.kt`,
    `SecretRedactor.kt`, `ShellPolicy.kt`, `AgentPlan.kt`, `AgentResponseParser.kt`,
    `AgentWorkspaceContext.kt`, `TerminalManager.kt`, `PocketLinuxRuntime.kt`,
    `NexcodeUserService.kt`, `INexcodeService.kt`, `AndroidManifest.xml`,
    `res/xml/network_security_config.xml`, `app/build.gradle.kts`, `gradle/libs.versions.toml`).

---

*Fim do documento — Fase 1. Nenhum código-fonte foi criado ou modificado; este ficheiro é a
única escrita desta tarefa.*
