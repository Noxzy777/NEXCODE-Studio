# NEXCODE Studio 1.0.0 — Ligar o Codex ao servidor MCP do NEXCODE

> Codex é **cliente** MCP, não servidor. Não existe "Codex como servidor MCP"
> oficial, e não existe adaptador "codex-as-mcp" no NEXCODE (o adaptador de
> terceiros conhecido embrulha o Codex CLI com
> `--dangerously-bypass-approvals-and-sandbox` — anti-exemplo, ver
> `docs/mcp-architecture-1.0.0.md` §3.2). A integração real é: o NEXCODE expõe
> um **servidor MCP em loopback** no telefone e o Codex (no PC) liga-se a ele.

## Pré-requisitos

1. NEXCODE Studio 1.0.0 com um workspace aberto.
2. PC com `adb` (Android SDK platform-tools) e Codex CLI instalado.
3. Telefone ligado por USB (ou adb over Wi-Fi) com depuração USB ativa.

## Passo 1 — Ligar o servidor no telefone

Na tela **MCP** do NEXCODE (destino a ligar pela equipa de design — ver
`ui/screens/McpScreen.kt`, constante `MCP_SCREEN_ROUTE = "mcp"`):

1. Ative **Servidor MCP** (está desligado por omissão).
2. O servidor escuta em `http://127.0.0.1:8765/mcp` — **só loopback**, nunca na
   LAN/WAN. Não há opção de expor na rede.
3. Copie o **token** gerado (mostrado uma vez). Guarde-o fora do repo.
4. O servidor morre com o app em 1.0.0 (sem foreground service). Desligar o
   servidor revoga o token imediatamente; ao religar, gera-se um token novo.

## Passo 2 — Ponte adb reverse (obrigatória)

O Codex corre no PC; o servidor corre no telefone. Sem esta ponte não há
conexão — isto é uma limitação documentada, não um bug:

```bash
adb reverse tcp:8765 tcp:8765   # loopback do PC -> loopback do telefone
```

Verifique: `curl http://127.0.0.1:8765/mcp` no PC deve responder `401`
(sem token) — prova de que a ponte está de pé.

## Passo 3 — Registar no Codex

```bash
export NEXCODE_MCP_TOKEN='<token copiado do telefone>'
codex mcp add nexcode --url http://127.0.0.1:8765/mcp \
  --bearer-token-env-var NEXCODE_MCP_TOKEN
```

Ou em `~/.codex/config.toml`:

```toml
[mcp_servers.nexcode]
url = "http://127.0.0.1:8765/mcp"
bearer_token_env_var = "NEXCODE_MCP_TOKEN"
tool_timeout_sec = 120
```

Notas:

- `tool_timeout_sec = 120` (mínimo recomendado). O padrão do Codex é 60 s;
  insuficiente para `build_debug`/`run_tests` quando essas ferramentas
  existirem (Fase 2C).
- Aprovações do Codex (`default_tools_approval_mode`) são independentes das
  confirmações do NEXCODE: uma chamada aprovada no Codex pode ainda exigir
  confirmação no telefone — o NEXCODE é a última barreira. Recomenda-se
  `prompt` ou `writes` para as ferramentas do NEXCODE, nunca `auto` para
  `terminal_exec` (quando existir).
- A tela MCP do NEXCODE exporta este texto TOML e o equivalente JSON para o
  Claude (`{ "mcpServers": { ... } }`) — sem valores de segredos, só o nome
  da variável de ambiente.

## Passo 4 — Verificar

```bash
codex mcp list        # nexcode deve aparecer
```

Na TUI do Codex, `/mcp` lista os servidores. Uma chamada de ferramenta READ
(`list_files`, `read_file`) deve funcionar sem confirmação; `propose_diff`
devolve um diff validado e **nunca** aplica nada.

## O que o Codex NÃO pode fazer através do NEXCODE

- Aceder ao cofre (chaves de API), assinar releases, instalar APKs, ou
  executar fora do workspace. Se um fluxo precisar disso, o fluxo está
  errado — não o servidor.
- Ferramentas `apply_patch`, `run_tests`, `build_debug` e `terminal_exec`
  **não existem na 1.0.0** (Fase 2C, com confirmação por chamada no telefone;
  `terminal_exec` desativada por omissão mesmo nessa fase).

## Resolução de problemas

| Sintoma | Causa provável |
|---|---|
| `connection refused` no PC | `adb reverse` não está ativo, ou o servidor no telefone está desligado. |
| `401` | Token errado, revogado, ou o servidor foi reiniciado (novo token). Copie o token atual. |
| `429` | Limite de 10 `tools/call` por minuto por token. Aguarde 60 s. |
| Ferramenta desconhecida (`-32601`) | A ferramenta pedida não existe na 1.0.0 (ver lista acima). |
| Versão de protocolo recusada | O Codex exige uma revisão que o NEXCODE não fala (ex.: 2026-07-28 stateless). A negociação falha de forma explícita; a migração é trabalho da Fase 2D. |

## Direção inversa — NEXCODE como cliente dos servidores do Codex

Qualquer servidor MCP Streamable HTTP que o Codex consome pode ser registado
no NEXCODE (tela MCP → Adicionar servidor → URL + token do cofre). Servidores
stdio do Codex (ex.: `npx …`) **não** são reutilizáveis tal qual no telefone:
não há `npx`/`uvx` no Android e o W^X só permite executar binários de
`nativeLibraryDir` ou dentro do prefixo proot (caminho da Fase 2D).
