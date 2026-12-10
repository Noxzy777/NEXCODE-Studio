> **Historical design review:** this document was written for the 0.2.0 redesign. The feature status and build/test results quoted below describe that earlier source snapshot and are not the current 1.0.0 state. For the current interface direction, see [design-direction-1.0.0.md](design-direction-1.0.0.md).

# REDESIGN — NEXCODE Studio 0.2.0 → Direção Visual Nativa

**Escopo deste documento:** auditoria de design + especificação da direção visual do redesign nativo (Jetpack Compose, sem WebView). **Nenhum arquivo `.kt`, `.kts` ou XML foi modificado.** Este documento é análise e especificação apenas.

**Estado do código auditado:** build verde verificado (49/49 testes JUnit, lintDebug 0 erros / 19 warnings, `assembleDebug` OK), commit local `6a19fad`, sem GitHub. Fases B–H (AI, terminal, Pocket Linux, build, Shizuku, APK Inspector, live preview) seguem `NOT IMPLEMENTED`.

**Fontes:** skill Anti-Slop Design Director (`~/workspace/custom-skills/anti-slop-design-director/SKILL.md`); código em `app/src/main/java/com/x4r/nexcode/`; Design Freeze original (fundo off-black `#0F1115`/`#121212`, accent `#8FAF8A`, sem azul/roxo/gradiente, divisórias 1px, painéis planos); imagem de referência `~/workspace/user/files/1000244413_0_2gbo.jpg` (UI HTML feita pelo GPT como ilustração — princípios traduzidos, não cópia literal).

**Regra de linguagem deste documento:** "moderno", "limpo" e "minimalista" não aparecem como elogio. Cada decisão é concreta e verificável no código ou na especificação.

---

## 1. Red Ocean Protocol — IDE Android

Os 15 clichês mais usados em IDEs Android / editores mobile gerados por IA ou copiados do padrão estatístico:

1. Gradiente roxo/azul (`#6366f1 → #8b5cf6`) no fundo, no logo ou no botão principal.
2. Hero centralizado com slogan genérico ("Code anywhere") + três cards de features iguais.
3. Card soup: todo conteúdo dentro de cards com borda + sombra, inclusive listas que são só texto.
4. Accent azul genérico (`#3B82F6`) como cor primária.
5. Ícones Material padrão sem nenhuma customização, em tamanho e peso idênticos aos do template.
6. Drawer hambúrguer como única navegação, escondendo o explorador de arquivos.
7. Abas de arquivo como "pílulas" arredondadas coloridas.
8. Chat de IA ocupando metade da tela permanentemente, com avatar redondo e bolha de gradiente.
9. Botão "Build" como CTA gigante centralizado ou flutuante (FAB roxo).
10. Empty state com ilustração de foguete/nuvem e texto "Nothing here yet!".
11. Tipografia Inter/Roboto padrão em todos os tamanhos, só pesos 400/700, sem pairing.
12. Status em texto microscópico (7–8sp) cinza sobre cinza, ilegível sem zoom.
13. "Glassmorphism" / orbes brilhantes desfocados atrás de painéis.
14. Placeholders "NOT IMPLEMENTED" / "Coming soon" expostos como telas navegáveis.
15. Botões de ação como glifos Unicode soltos (`+`, `×`, `☰`, `›_`) sem rótulo, sem área de toque definida.

**The following will NOT be used: [gradiente roxo/azul em qualquer superfície; hero centralizado; card soup; accent azul genérico; ícones Material padrão sem customização; drawer hambúrguer como única navegação; abas-pílula arredondadas; chat de IA permanente ocupando metade da tela; CTA Build gigante ou FAB; empty state com ilustração genérica; tipografia padrão sem pairing; texto de status abaixo de 10sp; glassmorphism e orbes brilhantes; telas "NOT IMPLEMENTED" navegáveis; glifos Unicode como botões sem rótulo e sem área de toque de 48dp]. Any concept resembling these themes is rejected.**

---

## 2. AUDITORIA da UI atual

### 2.1 Anti-Slop Rubric (1–5; abaixo de 4 = corrigir antes de shippar)

| # | Dimensão | Score | Evidência |
|---|----------|-------|-----------|
| 1 | Specificity | **2** | Nada na UI pertence só ao NEXCODE: drawer genérico M3 (`NexcodeApp.kt:74–83`), `ModalNavigationDrawer` + `NavigationDrawerItem` padrão, diálogos `AlertDialog` M3 sem nenhuma assinatura própria. Troque "NEXCODE" por qualquer nome e a tela é um template de app de arquivos. O único elemento distintivo — o accent verde-sálvia `#8FAF8A` — é usado como cor de texto em tantos lugares que deixa de ser assinatura. |
| 2 | Hierarchy | **2** | O accent faz 7 trabalhos ao mesmo tempo: keyword de syntax highlighting, nome da aba ativa, "UNSAVED", botão SAVE, links, rótulos de seção (`SettingsScreen.kt:145`) e "NOT IMPLEMENTED" (`NexcodeApp.kt:795`). Não há nível dominante claro: o editor compete com o chat de IA (42% da altura, `NexcodeApp.kt:450`) e com a barra de contexto, tudo no mesmo peso visual. |
| 3 | Restraint | **3** | A paleta em si é contida (um accent, sem gradiente, sem azul/roxo — o Freeze foi respeitado). Mas há 3 modelos de elevação convivendo: `ModalDrawerSheet` M3 com sombra, `DropdownMenu` M3 com sombra (`ProjectExplorer.kt:264`), e painéis planos com divisor 1px. E o vermelho de erro padrão do Material (`MaterialTheme.colorScheme.error`, `ProjectExplorer.kt:220,331`) é um segundo accent não autorizado. |
| 4 | Typography | **2** | `NexcodeTheme.kt` não define `Typography` — o app inteiro usa o default do Material 3 (Roboto). Não há pairing: UI e código usam a mesma família do sistema (`FontFamily.Monospace` genérica no editor, `CodeEditor.kt:159`). Escala ad hoc: 8sp, 9sp, 10sp, 11sp, 12sp, 13sp, 14sp, 15sp, 16sp, 19sp, 20sp, 22sp espalhados sem escala. Pesos usados: 400/500/600 — o 500/600 existe, mas sem sistema. |
| 5 | Color Intent | **4** | Ponto forte. O verde-sálvia `#8FAF8A` sobre off-black `#0F1115` vem do mundo do sujeito (terminal, código, vegetação contida — não do default estatístico) e é aplicado com consistência nos tokens de `NexcodeTheme.kt`. Perde 1 ponto porque o erro usa o vermelho M3 padrão em vez de um vermelho derivado da paleta, e porque o comentário de código `#6E7A6E` (`CodeEditor.kt:67`) tem contraste insuficiente sobre `#111419`. |
| 6 | Motion Purpose | **2** | Não há animação nenhuma: nenhuma transição de aba, nenhum feedback de toque além do ripple padrão, nenhuma coreografia de abertura do drawer. Não é slop de movimento (não há "fade in from below" em tudo), mas também não há movimento que codifique significado — salvar, trocar de aba e abrir arquivo são instantâneos e indistinguíveis. |
| 7 | Platform Fit | **2** | Violações concretas: linhas do explorador com 38dp de altura (`ProjectExplorer.kt:239`); botão "···" com padding 7dp/4dp (`ProjectExplorer.kt:269–274`); fechar aba " ×" com padding de 4dp (`NexcodeApp.kt`, tabs); undo/redo/FIND/SAVE como `Text` clicável com padding 4dp (`NexcodeApp.kt:578–588, 633`); `ActionText` em Settings com padding vertical 7dp (`SettingsScreen.kt`, `ActionText`). O mínimo Android é 48×48dp. Textos de 8sp (`NexcodeApp.kt:482, 557, 708, 786`; `ProjectExplorer.kt:125`) estão abaixo de qualquer mínimo legível. |
| 8 | Global Coherence | **2** | As telas não formam um fluxo: Files, Search e Settings são destinos de drawer que substituem a tela inteira (`NexcodeApp.kt:200–232`), então abrir um arquivo exige sair do editor para o Files e voltar; o explorador não é um painel persistente, é uma tela separada. O estado de erro/aviso vive em 3 implementações diferentes (`WorkspaceFeedback`, `FeedbackLine`, `FeedbackRow`) com cores e tamanhos diferentes. PT e EN se misturam sem regra ("No workspace" / "Nenhum projeto aberto" / "SUPPORTED: Kotlin · Java…" / "Storage access" / "Read / write"). |

**Média: 2,4 / 5. Nenhuma dimensão acima de 4. O redesign não é polimento: é reestruturação.**

### 2.2 Nielsen — 10 heurísticas, violações numeradas

**H1 — Visibilidade do status do sistema**
- **V1.** O estado do workspace aparece como "LOCAL" 9sp sem nenhum indicador de saúde (`NexcodeApp.kt:321`): não diz se a permissão SAF ainda é válida, se houve erro de leitura, ou se o workspace é só-leitura. A referência resolve com "● Workspace local" — um ponto de estado + rótulo.
- **V2.** "SAVING / SAVED / MODIFIED" (`NexcodeApp.kt:542–560`) é texto 8sp no header do editor, sem spinner, sem timestamp, sem confirmação persistente. Salvar é a operação de maior risco do app e seu feedback é o menor texto da tela.
- **V3.** O carregamento de diretórios é um "·" no prefixo da linha (`ProjectExplorer.kt:240–244`): um ponto. Não há spinner, não há skeleton, não há progresso.

**H2 — Correspondência com o mundo real**
- **V4.** Destinos do drawer usam rótulos de produto ("Pocket Linux", "Android Build") que abrem um placeholder "NOT IMPLEMENTED" (`NexcodeApp.kt:226, 791–801`). O rótulo promete uma coisa do mundo real; a tela entrega um aviso de arquitetura.
- **V5.** O botão "+" 22sp no top bar (`NexcodeApp.kt:323`) abre o seletor de pasta. "+" no mundo real significa "criar/adicionar"; aqui significa "abrir workspace existente". Affordance errada.
- **V6.** Glifos Unicode como ícones (`⌘ ▤ ⌕ ›_ ◫ ⌁ ⚙`, `NexcodeApp.kt:77–83`; `⌂ ▰ K J X {}`, `ProjectExplorer.kt`) não correspondem a nenhum objeto real: "⌘" para Workspace é um símbolo de teclado Mac num app Android.

**H3 — Controle e liberdade do usuário**
- **V7.** Fechar aba com arquivo sujo é bloqueado com erro (`NexcodeViewModel.kt`, `closeTab`: "Salve … antes de fechar a aba") — não há "fechar sem salvar" com confirmação. O usuário fica preso até salvar.
- **V8.** Não há desfazer para operações destrutivas: renomear e excluir (`ProjectExplorer.kt`, diálogos de confirmação) não têm undo; excluir é "pode não ser reversível" por design, sem lixeira nem confirmação digitada.

**H4 — Consistência e padrões**
- **V9.** Três implementações de feedback erro/aviso com estilos diferentes: `WorkspaceFeedback` (`NexcodeApp.kt:460`, 9sp, erro = `TextPrimary`), `FeedbackLine` (`ProjectExplorer.kt:330`, 10sp, erro = vermelho M3), `FeedbackRow` (`SettingsScreen.kt`, 10sp, erro = `TextPrimary`). O mesmo evento (erro) tem 3 aparências.
- **V10.** Idioma inconsistente sem regra: "No workspace", "No file open", "UNSAVED", "SUPPORTED: …" em EN; "Nenhum arquivo aberto", "Pasta vazia", "Salvar" em PT; Settings mistura "WORKSPACE" com "Storage access" / "Read / write" (`SettingsScreen.kt:96–113`).
- **V11.** `AlertDialog` usa `RoundedCornerShape(0.dp)` e cor de superfície customizada, mas `DropdownMenu` (`ProjectExplorer.kt:264`) e `Checkbox` (`ProjectSearchScreen.kt`) usam os defaults M3 (cantos arredondados + sombra + cores padrão). Dois sistemas de componentes convivendo.

**H5 — Prevenção de erros**
- **V12.** "ALL" (substituir tudo) é um `Text` clicável 9sp ao lado do campo de busca (`NexcodeApp.kt:633`), sem confirmação, sem contagem de ocorrências afetadas, sem undo visível no mesmo gesto. É a ação mais destrutiva do editor com a menor affordance.
- **V13.** O diálogo de sair com alterações não salvas existe (`NexcodeApp.kt`, `showExitUnsavedDialog`), mas o `BackHandler` só dispara se `state.isDirty && !state.showUnsavedDialog && drawerState.isClosed` — se o drawer estiver aberto, o back fecha o drawer e o estado sujo fica invisível.

**H6 — Reconhecimento em vez de memorização**
- **V14.** Não há command palette, atalhos visíveis ou lista de comandos: o usuário precisa memorizar que FIND fica no header do editor, que Search é um destino de drawer, e que "＋F" cria arquivo. Nada disso é descobrível a partir do editor.
- **V15.** A barra de busca/substituir mostra apenas um número nu (`"$findCount"`, `NexcodeApp.kt:655`): "3" sem dizer "3 de 12" nem em qual linha está a ocorrência atual. O usuário precisa memorizar a posição.

**H7 — Flexibilidade e eficiência de uso**
- **V16.** Não há atalhos de teclado, não há command palette, não há ações rápidas no editor (a referência tem "Explicar arquivo" / "Revisar código" como botões de um toque). Toda ação exige navegação por drawer ou toque em texto 9sp.
- **V17.** Trocar de arquivo exige: abrir drawer → Files → rolar → tocar arquivo → voltar ao Workspace. São 4 gestos para a operação mais frequente de uma IDE. A referência resolve com explorer persistente à esquerda.

**H8 — Estética e design minimalista (aqui: ruído, não falta)**
- **V18.** O painel de IA ocupa 42% da altura (`NexcodeApp.kt:450`) permanentemente, exibindo "PROVIDER NOT CONNECTED" (`NexcodeApp.kt:708`) e uma mensagem de sistema fixa — ruído permanente por uma função que não funciona. Informação que não serve à tarefa atual e não pode ser dispensada.
- **V19.** O header do editor repete informação já presente na aba e na barra de contexto: "EDITOR" + nome do arquivo na aba + nome do arquivo na `ProjectContextBar` + status. Três representações do mesmo arquivo empilhadas.

**H9 — Ajudar a reconhecer, diagnosticar e recuperar-se de erros**
- **V20.** Erros chegam como texto cru de exceção (`NexcodeViewModel.kt`, `handleError`: `error.message ?: fallback`) numa faixa 9sp que some ao tocar "×" — sem código de erro, sem causa provável, sem ação de recuperação ("tentar de novo", "reabrir workspace", "ver permissões"). O erro de busca (`ProjectSearchScreen.kt`) é `TextPrimary` 11sp — visualmente idêntico a texto normal.
- **V21.** O diagnóstico de código mostra só o primeiro problema, truncado a 1 linha (`NexcodeApp.kt:675`): "Problemas: N erros · M avisos — linha X: …". Não há lista, não há navegação até a linha, não há distinção visual erro vs. aviso além da cor do texto.

**H10 — Ajuda e documentação**
- **V22.** Não há ajuda em lugar nenhum: nenhum "como abrir um projeto", nenhum guia de gestos, nenhum sobre. O `WelcomePanel` (`NexcodeApp.kt:487–509`) é o único texto de orientação e some assim que um workspace é aberto — depois disso, um usuário novo está sozinho.
- **V23.** A tela Settings expõe "RUNTIME STATUS" (`SettingsScreen.kt:96–113`) — uma lista de IMPLEMENTED / NOT IMPLEMENTED — que é documentação de arquitetura, não configuração. Ajuda o desenvolvedor, não o usuário.

### 2.3 Top 5 tells (os mais graves, em ordem)

1. **Glifos Unicode como ícones** (`NexcodeApp.kt:77–83, 314, 323`; `ProjectExplorer.kt`) — o tell mais visível: "⌘", "›_", "◫", "+" como botões. Nenhum app real faz isso.
2. **Chat de IA morto ocupando 42% da tela** (`NexcodeApp.kt:450, 708`) — metade do workspace dedicada a "PROVIDER NOT CONNECTED".
3. **Destinos navegáveis que são placeholders** (`NexcodeApp.kt:226, 791`) — Terminal, Pocket Linux e Android Build no drawer abrem "NOT IMPLEMENTED".
4. **Tap targets de 38dp e textos de 8sp** (`ProjectExplorer.kt:239`; `NexcodeApp.kt:482, 708`) — abaixo do mínimo Android, em telas de toque.
5. **Tipografia default do Material 3** (`NexcodeTheme.kt` — sem `Typography`) — Roboto do sistema em todos os tamanhos, sem pairing, sem escala.

---

## 3. Extração da imagem de referência

Imagem: `~/workspace/user/files/1000244413_0_2gbo.jpg` — UI HTML (ilustração feita pelo GPT, não screenshot de app real). Extrair princípios, não copiar pixels.

**Paleta (lida da imagem).** Fundo quase-preto levemente quente, ~`#0D0E11`; painéis `#14161A`–`#17191E`; divisórias cinza-escuro ~`#23262C`; texto primário off-white `#E8E8E6`; texto secundário cinza `#8A8F98`; accent verde-sálvia dessaturado (o mesmo `#8FAF8A` do Freeze, confirmado visualmente); ponto de estado verde vivo só para "Workspace local". Syntax highlighting: keywords em verde-sálvia, strings em bege/ocre claro, comentários em verde-cinza apagado, números em ocre. **Nenhum azul, nenhum roxo, nenhum gradiente, nenhuma sombra.** A paleta da referência é compatível com o Freeze — é a mesma decisão, com painéis um tom mais quentes que `#14171C`.

**Tipografia (caráter, não fonte).** UI em sans de traço neutro, 11–12px, com rótulos de seção em caixa-alta com tracking largo (WORKSPACE / EXPLORER / TOOLS, ~10px). Código em monospace ~13px com line-height generoso (~1,6). O contraste tipográfico vem de **peso + tracking + caso**, não de tamanho: o título "NEXCODE STUDIO" é 12px SemiBold com tracking; o corpo é 11px Regular. Nada abaixo de 10px.

**Composição.** Três colunas fixas: sidebar (~200px) | editor (flexível) | AI (~300px). Top bar única de ~48px com marca à esquerda, seletor de projeto no centro-esquerda, status + Build à direita. Abaixo do editor, uma faixa de terminal (~120px) com abas TERMINAL / OUTPUT / PROBLEMS. O editor tem faixa de abas (Código / Chat / Preview) + aba de arquivo com ×. **A lógica composicional é: tudo visível ao mesmo tempo, nada escondido atrás de drawer; o editor é o centro e tudo o mais é satélite.**

**Material / textura.** Plano, 1px de divisor, cantos retos em painéis e abas. As únicas exceções de raio são funcionais: a bolha da mensagem do usuário no chat e as pílulas de ação ("Explicar arquivo", "Revisar código") e o botão Build. Nenhuma sombra, nenhum vidro, nenhum brilho. A textura vem do código em si (cores de syntax) e não de decoração.

**Spark (o distintivo).** Dois elementos: (1) o comentário no fim do código — `// Your workspace. Your tools. One device.` — o manifesto do produto escrito como comentário de código, dentro do artefato que o app edita; (2) o painel de IA que trata o arquivo como **contexto mensurável** ("Contexto: MainActivity.kt · 18 linhas") e responde com componentes nomeados (`StudioTopBar`, `ProjectExplorer`, `EditorWorkspace`, `AssistantPanel`) como chips de código clicáveis. O spark é: **a IDE fala de si mesma em código, e a IA responde em componentes, não em prosa.** Nada de avatar, nada de saudação genérica.

**Princípios traduzidos em restrições concretas.**
- R1. Três colunas em tela larga (≥840dp): explorer esquerda, editor centro, AI direita. Em tela estreita: explorer como drawer, AI como painel inferior (bottom sheet / aba), editor sempre visível.
- R2. Top bar única: marca | seletor de projeto (dropdown real) | status do workspace com ponto de estado | botão Build | menu "···".
- R3. Abas Código / Chat / Preview acima do editor; Chat é uma aba, não um painel permanente.
- R4. Terminal / Output / Problems como faixa inferior embutida, com abas, colapsável — nunca uma tela separada.
- R5. Chip de contexto da IA sempre visível quando houver arquivo aberto: "Contexto: <arquivo> · <N> linhas". Sem contexto, o painel de IA não abre — mostra o estado vazio com a ação de conectar provedor.
- R6. Raio 0 em painéis, abas e campos. Raio 8dp só em bolha de mensagem do usuário e pílulas de ação. Nenhuma sombra em nenhum painel; elevação só no drawer/modal.
- R7. Texto mínimo 10sp em UI; 8sp e 9sp proibidos. Rótulos de seção em caixa-alta com tracking 1,0–1,2sp, nunca abaixo de 10sp.
- R8. O manifesto ("Your workspace. Your tools. One device.") aparece uma única vez, como comentário no arquivo de boas-vindas / template de novo projeto — nunca como hero, nunca como slogan em tela.

---

## 4. DIREÇÃO VISUAL — implementação nativa (Jetpack Compose, sem WebView)

### 4.1 Tokens de paleta

Mantidos do Freeze e da referência (sem conflito — a referência confirma o Freeze):

| Token | Valor | Uso |
|---|---|---|
| `Background` | `#0F1115` | fundo da app |
| `CodeBackground` | `#111419` | superfície do editor |
| `Surface` | `#14171C` | painéis (explorer, AI, terminal) |
| `SurfaceRaised` | `#191D23` | campos, hover/seleção secundária |
| `Divider` | `#292E35` | divisórias 1px — único separador permitido |
| `TextPrimary` | `#E7EAE7` | texto primário (off-white levemente verde) |
| `TextSecondary` | `#929A94` | texto secundário — **nunca abaixo de 10sp e nunca para informação crítica** |
| `Accent` | `#8FAF8A` | **um único trabalho: ação primária e estado ativo.** Não é cor de keyword, não é cor de texto de status, não é cor de link |
| `AccentMuted` | `#1D2A20` | fundo de seleção/aba ativa |
| `Error` | `#C98A7A` | **novo** — erro derivado da paleta (terracota dessaturado), substitui `MaterialTheme.colorScheme.error` (vermelho padrão M3, proibido) |
| `Warning` | `#D0B48C` | **novo** — aviso; reutiliza o tom já usado para números no highlighting (`CodeEditor.kt:68`) |
| `Success` | `#8FAF8A` | estado "salvo / workspace OK" — o ponto de estado verde da referência |
| `CodeString` | `#B8C4A8` | strings (mantido) |
| `CodeComment` | `#7E8C7E` | **alterado de `#6E7A6E`** — contraste insuficiente sobre `#111419`; subir 1 tom |
| `CodeNumber` | `#D0B48C` | números (mantido; = `Warning`) |
| `CodeKeyword` | `#9DB89A` | **novo** — keyword dessaturada, distinta do `Accent` de ação; o accent de ação não pode ser cor de sintaxe |
| `CodeAnnotation` | `#9DB89A` | annotations (mesmo tom de keyword) |

Regras: um accent por viewport; erro/aviso/sucesso sempre nesses 3 tokens; nenhum azul, roxo, gradiente ou cor M3 padrão em nenhuma tela.

### 4.2 Escala tipográfica

Duas famílias, com pairing explícito (a definir na implementação — **não** Roboto/Inter padrão para ambas):

| Papel | Família | Tamanhos | Pesos |
|---|---|---|---|
| UI — títulos de seção | Sans (a escolher: ex. Sora, Space Grotesk ou IBM Plex Sans) | 11sp | 600, caixa-alta, tracking 1,1sp |
| UI — corpo | mesma sans | 12sp corpo, 11sp secundário | 400 / 500 |
| UI — rótulos de ação | mesma sans | 11sp | 600, caixa-alta, tracking 0,8sp |
| Código | Monospace (a escolher: ex. JetBrains Mono ou IBM Plex Mono) | 13sp, line-height 20sp | 400 / 500 |
| Números de linha | mesma mono | 11sp, line-height 20sp | 400, `TextSecondary` a 60% |

Regras: mínimo 10sp em UI; line-height de código 20sp (1,54×); largura de linha de texto corrido máx. 65 caracteres; pesos 500/600 obrigatórios nos níveis de hierarquia — 400/700 sozinhos são proibidos como sistema.

### 4.3 Layout — estrutura alvo

**Tela larga (≥840dp de largura, ex. tablet / fold aberto):**
```
┌──────────────────────────────────────────────────────────────────┐
│ TopBar: NEXCODE STUDIO │ [mobile-ide ▾] │ ● Workspace local │ Build │ ··· │
├──────────┬───────────────────────────────────────┬───────────────┤
│ EXPLORER │ Código | Chat | Preview               │ AI ASSISTANT  │
│ WORKSPACE│ ┌───────────────────────────────────┐ │ Provider: …   │
│ app      │ │ MainActivity.kt ×                 │ │ Contexto: …   │
│  src     │ │ 1  package …                      │ │ [mensagens]   │
│   Main…  │ │ 2  import …                       │ │ [Explicar]    │
│          │ └───────────────────────────────────┘ │ [Revisar]     │
├──────────┴───────────────────────────────────────┴───────────────┤
│ TERMINAL │ OUTPUT │ PROBLEMS              ./gradlew assembleDebug │
└──────────────────────────────────────────────────────────────────┘
```

**Tela estreita (<840dp, Redmi 13 — o dispositivo-alvo):**
- TopBar idêntica, com seletor de projeto compacto.
- Explorer vira drawer (gesto + botão), mas com **ícones vetoriais reais** e rótulos — nunca glifos Unicode.
- Editor ocupa a tela; abas Código / Chat / Preview no topo do editor. Chat é uma aba: quando selecionada, o editor dá lugar ao painel de IA; quando há provedor conectado, um botão "AI" na TopBar abre o painel como bottom sheet.
- Terminal / Output / Problems: faixa inferior colapsável (altura 40% quando aberta, 36dp de handle quando fechada), nunca tela separada.
- Command palette: gesto/botão dedicado na TopBar (ícone ⌘ vetorial, não texto) + atalho; lista comandos (abrir arquivo, buscar, salvar, build, trocar aba, ir para linha) com busca por texto. É o substituto do drawer como navegação principal.

**Componentes (nomes da referência, a implementar nativamente):** `StudioTopBar`, `ProjectExplorer`, `EditorWorkspace`, `AssistantPanel`, `TerminalPanel`, `CommandPalette`.

**Regras de layout.**
- Divisórias 1px `Divider`, nunca sombra, nunca borda dupla. Um nível de elevação por container: painéis planos; só drawer/modal têm elevação.
- Editor é o centro: em qualquer largura, o editor nunca é menor que 50% da área útil quando há painéis laterais abertos.
- Abas de arquivo: retangulares, raio 0, fundo `AccentMuted` na ativa, nome em `TextPrimary` (não em accent), "•" de sujo antes do nome, "×" com área de toque 48×48dp.
- Tap targets: **mínimo 48×48dp** em tudo que é tocável — linhas do explorer passam de 38dp para 48dp; "···", fechar aba, undo/redo, FIND/SAVE viram `IconButton`/botões com `Modifier.size(48.dp)` ou `heightIn(min = 48.dp)`.
- Ícones: vetores próprios, traço único 1,5dp, cor `TextSecondary`, `Accent` só quando ativo. Nenhum glifo Unicode como botão. Nenhum ícone M3 padrão sem revisão (o set padrão é permitido apenas se redesenhado para o traço da casa).
- Motion: uma única coreografia — transições de 120–180ms, `easeOut`, só para: abrir/fechar drawer, trocar de aba, abrir/fechar terminal. Nada de fade-in global. Respeitar `prefers-reduced-motion` (no Android: animator duration scale / `AccessibilityManager`).
- Estados reais, obrigatórios em cada tela: **vazio** (sem workspace / pasta vazia / sem resultados — com ação, não só texto), **erro** (com causa e ação de recuperação: "Tentar novamente", "Reabrir workspace"), **carregamento** (spinner + rótulo, nunca "·" nem texto estático). O estado de erro usa `Error` `#C98A7A` + ícone, nunca texto `TextPrimary` indistinguível do corpo.
- Feedback: um único componente `FeedbackBanner` (erro/aviso/sucesso) usado em Workspace, Explorer, Search e Settings — substitui as 3 implementações atuais. Erro nunca some sozinho; aviso expira em 5s; sucesso expira em 3s.
- Idioma: **PT-BR como padrão em toda a UI**; termos de código e de build (`Build`, `Terminal`, `Output`, `Problems`) ficam em EN por serem termos técnicos, com essa regra documentada — nunca mistura ad hoc por tela.
- Diagnósticos: lista real (não só o primeiro), com severidade por cor (`Error`/`Warning`), toque navega até a linha. A contagem "N erros · M avisos" vira um botão que abre a aba Problems.
- Find/replace: barra com rótulos visíveis ("Buscar", "Substituir"), contador "3 de 12", botões anterior/próximo 48dp, "Substituir tudo" com confirmação mostrando a contagem afetada.
- Gutter de linhas: **sincronizado com a rolagem** — o gutter estático documentado como limitação (`CodeEditor.kt`, AUD-H02) é corrigido no redesign, não documentado. Acima de 5.000 linhas, numeração por janela visível, nunca "5000+".

### 4.4 Conflitos Design Freeze × referência — decisões explícitas

| # | Conflito | Decisão | Justificativa |
|---|---|---|---|
| C1 | Freeze: painéis planos, raio 0 em tudo. Referência: bolha de chat e pílulas com raio. | **Referência vence, com limite:** raio 0 em painéis, abas, campos e botões; raio 8dp **só** na bolha da mensagem do usuário e nas pílulas de ação da IA. | O raio na referência marca "mensagem humana" vs. "interface" — é semântico, não decorativo. |
| C2 | Freeze: accent `#8FAF8A` como cor única de destaque. Referência: botão Build em pill clara (quase branca) com texto escuro. | **Referência vence:** Build é o único botão preenchido com `TextPrimary` `#E7EAE7` + texto `Background`. Accent fica para estado ativo e ações secundárias. | Build é a ação de maior consequência (compila, demora, pode falhar); precisa ser o elemento mais visível da TopBar. Accent verde em botão grande competiria com o highlighting. |
| C3 | Freeze: sem azul/roxo/gradiente. Referência: sem azul/roxo/gradiente. | **Sem conflito.** Mantido. | — |
| C4 | Freeze: fundo `#0F1115`/`#121212`. Referência: fundo ~`#0D0E11`, painéis ~`#14161A`. | **Freeze vence nos valores, referência vence na temperatura:** manter `#0F1115`/`#14171C`, sem clarear para `#0D0E11`. | Diferença imperceptível em tela; manter os tokens já testados evita retrabalho de contraste. |
| C5 | Freeze: divisórias 1px. Referência: divisórias 1px + chat com bolha preenchida. | **Sem conflito material:** divisor 1px em toda separação estrutural; preenchimento `SurfaceRaised` só na bolha da mensagem do usuário. | — |
| C6 | Referência: sidebar com seções WORKSPACE / EXPLORER / TOOLS (navegação por lista). Atual: drawer com 7 destinos. | **Referência vence:** explorer persistente à esquerda (tela larga) com seções WORKSPACE / EXPLORER / TOOLS; Terminal, Pocket Linux e Android Build **não aparecem** até existirem de verdade (Fases B–H) — nada de placeholder navegável. | Navegação que promete função inexistente é o tell nº 3 da auditoria. |
| C7 | Referência: tabs Código / Chat / Preview. Atual: Workspace único com editor + chat empilhados (58/42). | **Referência vence:** Chat vira aba; Preview vira aba reservada (estado vazio real até a Fase H, não placeholder navegável no drawer). Editor recupera 100% da altura quando Chat não está ativo. | O split 58/42 permanente é a causa direta da violação H8-V18. |
| C8 | Referência: AI com provider nomeado ("Nemotron 3.5") e contexto com contagem de linhas. Atual: "PROVIDER NOT CONNECTED" permanente. | **Referência vence como alvo, com estado honesto:** sem provedor, o painel de IA mostra estado vazio com **uma** ação ("Conectar provedor") e não ocupa espaço permanente; com provedor, mostra provider + chip de contexto "Arquivo · N linhas". | Estado vazio real > função morta permanente. |
| C9 | Referência: textos mínimos ~10–11px. Atual: 8sp em 6 lugares. | **Referência vence:** mínimo 10sp, sem exceção. | Legibilidade em telefone é requisito, não preferência. |
| C10 | Referência: ícones pequenos desenhados (grid, pasta, terminal). Atual: glifos Unicode. | **Referência vence:** ícones vetoriais próprios, traço 1,5dp. | Glifo Unicode é o tell nº 1 da auditoria. |

---

## 5. Correções priorizadas (score < 4/5)

Ordem por impacto × esforço. Cada item cita o tell que corrige.

1. **P0 — Matar o split editor/chat 58/42 e o painel de IA morto.** Chat vira aba (Código/Chat/Preview); sem provedor, estado vazio com ação "Conectar provedor". Corrige H8-V18, Rubrica 2 e 8. *Maior alavancagem: uma mudança de layout que devolve 42% da tela ao editor e remove o elemento mais enganoso do app.*
2. **P0 — Substituir todos os glifos Unicode por ícones vetoriais + rótulos.** Drawer, top bar ("☰", "+"), explorer ("⌂ ▰ K J"), toolbar ("+F", "+D", "↻"), "···", undo/redo, enviar "↑". Corrige H2-V6, tell nº 1, Rubrica 1.
3. **P0 — Tap targets 48dp e texto mínimo 10sp em tudo.** Linhas do explorer 38dp → 48dp; fechar aba, "···", FIND/SAVE/undo/redo viram botões 48dp; eliminar todos os 8sp/9sp. Corrige H1-V2, Rubrica 7, tell nº 4.
4. **P0 — Remover destinos placeholder do drawer.** Terminal, Pocket Linux e Android Build somem da navegação até as Fases B–H existirem; Settings perde a lista "RUNTIME STATUS". Corrige H2-V4, H10-V23, tell nº 3.
5. **P1 — Definir `Typography` real no tema + pairing sans/mono + escala fixa.** Eliminar o default M3; pesos 500/600 nos níveis de hierarquia; mono 13sp/20sp no editor. Corrige Rubrica 4, tell nº 5.
6. **P1 — Unificar feedback num único `FeedbackBanner` + token `Error #C98A7A`.** Uma implementação, três severidades, erro com ação de recuperação. Corrige H4-V9, H9-V20, Rubrica 3.
7. **P1 — Explorer persistente à esquerda (≥840dp) + command palette.** Fim do fluxo drawer → Files → voltar (4 gestos para abrir arquivo). Corrige H7-V17, H6-V14, Rubrica 8.
8. **P1 — TopBar da referência:** seletor de projeto (dropdown real), "● Workspace local" com ponto de estado, botão Build preenchido, menu "···". Corrige H1-V1, H2-V5, Rubrica 2.
9. **P1 — Terminal / Output / Problems embutido embaixo, com abas, colapsável.** Diagnósticos viram lista navegável na aba Problems. Corrige H9-V21, R4.
10. **P2 — Gutter sincronizado com a rolagem + fim do "5000+".** Corrige a limitação documentada AUD-H02 em vez de documentá-la. Corrige H1 (status real da posição no arquivo).
11. **P2 — Find/replace com rótulos, contador "N de M" e confirmação em "substituir tudo".** Corrige H5-V12, H6-V15.
12. **P2 — Idioma único (PT-BR) + regra documentada para termos técnicos em EN.** Corrige H4-V10, Rubrica 8.
13. **P2 — Motion mínima com propósito:** 120–180ms easeOut só em drawer, troca de aba e terminal; respeitar reduced-motion. Corrige Rubrica 6.
14. **P2 — Fechar aba suja com diálogo de escolha (Salvar / Descartar / Cancelar) em vez de bloqueio por erro.** Corrige H3-V7.
15. **P3 — Keyword de sintaxe em `#9DB89A`, separada do `Accent` de ação; comentário em `#7E8C7E`.** Corrige Rubrica 2 (accent com um só trabalho) e Rubrica 5 (contraste).

**Maior alavancagem primeiro: matar o split editor/chat 58/42 e o painel de IA morto — Chat vira aba, e o editor recupera a tela inteira.**

## 6. Assets oficiais (Gabriel, 2026-12-07)

Os três arquivos chegaram com extensão `.png`, mas o conteúdo é JPEG
(verificado com `file`). Os originais foram copiados sem alteração para
`docs/assets/` com a extensão correta (`.jpg`); os hashes abaixo são dos
originais e das cópias (idênticos).

| Asset | Original | SHA-256 | Uso |
|---|---|---|---|
| Ícone oficial | `1000244429_0_sdku.png` (JPEG 1254×1254) | `7637be3d8535d1fb866b00429240ab005c8e702b78e2c93aaea447cdf1ef386b` | `docs/assets/nexcode-icon-official.jpg` → adaptive icon do app |
| Promo | `1000244430_1_k804.png` (JPEG 1672×941) | `9f7da10500c376a8a55233d16094b2ec1743bca0c3400f773707e5cc304dc58c` | `docs/assets/nexcode-promo.jpg` → hero do README (repo/loja) |
| Tux Pocket Linux | `1000244431_2_nydi.png` (JPEG 1312×1199) | `cf5d406f1d6045e012a02b130434ee70f0f1ef5541b4584c32de70449f33ef21` | `docs/assets/pocket-linux-tux.jpg` → onboarding/empty state do módulo Linux (quando existir) |

### 6.1 Ícone — decisão Anti-Slop / Design Freeze (exceção com escopo)

O ícone oficial é um "N" em fita verde-esmeralda com gradiente e brilho
sobre um quadrado arredondado off-black. Ele **substitui** o "N" flat
(`ic_launcher_foreground.xml`, vetorial, removido). Derivados no APK:

- `res/mipmap-xxxhdpi/ic_launcher_foreground.png` (432×432): a arte
  original reduzida para 80% (346px) e centralizada sobre fundo `#0F1115`,
  para que o "N" inteiro fique dentro da zona segura de 66dp do adaptive
  icon em qualquer máscara de launcher (círculo, squircle, quadrado
  arredondado). Uma única densidade xxxhdpi — o sistema reduz para as
  demais; não há variantes por densidade.
- `res/drawable/ic_launcher_monochrome.xml`: silhueta monocromática do "N"
  (mesma geometria do antigo "N" flat, em branco — o launcher aplica a
  tinta). Resolve os 2 warnings `MonochromeLauncherIcon` do lint.
- `res/mipmap-anydpi-v26/ic_launcher.xml` e `ic_launcher_round.xml`:
  foreground → `@mipmap/ic_launcher_foreground`, background mantido
  (`#0F1115`), `<monochrome>` adicionado.

**Decisão registrada:** o gradiente/brilho do ícone é identidade de marca
do asset fornecido — ele é preservado **no ícone do launcher e só nele**.
É uma exceção com escopo à regra do Freeze ("sem gradiente", §4.1/C3): o
gradiente **não** se espalha para nenhuma tela da UI, que continua plana
(`#0F1115`, accent `#8FAF8A`, divisórias 1px). Se um dia o gradiente
aparecer em outro lugar, é regressão desta decisão, não evolução.

### 6.2 Promo — imagem promocional gerada por IA, NÃO é screenshot

`nexcode-promo.jpg` mostra um celular com o NEXCODE Studio e a lista
"Code. Build. Run. On Android. / Pocket Linux / Android Build Tools /
NEXCODE AI / Powerful Terminal", tagline "NEXCODE STUDIO — DEVELOP WITHOUT
LIMITS". É arte promocional gerada por IA para GitHub/Play Store futura.
**Não é screenshot real do app e nunca deve ser apresentada como tal.**
Por isso ela vive em `docs/assets/`, não em `res/` — não infla o APK e
não é recurso do app.

### 6.3 Tux — ilustração do Pocket Linux

`pocket-linux-tux.jpg`: Tux 3D verde-neon sobre celular, painéis de
terminal, pastas `/home /projects /android /linux`. É a ilustração de
onboarding/estado vazio do módulo Linux **quando ele existir como tela**
(hoje o Linux só tem status em Configurações). Referenciada no módulo em
`core/env/LinuxEnvironment.kt` (`LocalLinuxEnvironment`). Notas: Tux é o
mascote do Linux (uso livre com bom senso, sem reivindicar autoria); a
renderização é gerada por IA. Também é docs-only — fora de `res/` e do APK.

---

## 7. 1.0.0 — Design Evolution (implementado 2026-12-09; direção em `docs/design-direction-1.0.0.md`)

**O que mudou no código (verificado pela Equipe Testes contra o APK e o código final):**

- **Tokens semânticos (`ui/theme/NexcodeTokens.kt`):** paleta verde/sálvia sobre
  off-black (`Background #0F1115`, `Surface #14171C`, `Brand #27CB8E`,
  `BrandBright #3EF99E`, `Accent #8FAF8A`, `TextPrimary #E7EAE7`). Nenhum token
  roxo, violeta ou azul saturado.
- **Roxo eliminado:** `SyntaxHighlighter`, `CodeEditor`, `TerminalEmulator` e
  `TerminalAnsi` não usam mais os defaults Palenight (`#C792EA`/`#82AAFF`); os
  hexes só aparecem em comentários como valores proibidos. Grep no código +
  ausência dos literais no DEX/recursos do APK 1.0.0.
- **Layout 3 painéis (≥840dp):** Workspace | Codex | Agent lado a lado
  (`NexcodeApp.kt`, `StudioLayoutPolicy`: `THREE_PANE_MIN_WIDTH_DP = 840`,
  painel do agente 320dp quando ≥1100dp). Abaixo de 840dp o explorador é drawer.
- **Tux watermark 6%:** `TUX_WATERMARK_ALPHA = 0.06f`
  (`ui/components/TuxWatermark.kt`), atrás do código e da tela de boas-vindas;
  `res/drawable-nodpi-v4/tux_watermark.png` presente no APK.
- **Painel NEXCODEX (`ui/components/AssistantPanel.kt`):** cabeçalho NEXCODEX,
  botão BUILD APP (mesma ação do Build da top-bar) e linha MODELOS dentro do
  painel do agente persistente à direita.
- **Navegação:** `Destination.AI_CONTROL_CENTER` e `Destination.MCP` ligadas no
  drawer ("AI Control Center", "NEXCODEX / MCP"), na paleta de comandos, no
  `AssistantPanel` e em `SettingsScreen`.
- **Testes de design (30)** cobrindo tokens, layout policy e as novas rotas;
  incluídos nos 581 testes da 1.0.0 (ver `docs/validation-1.0.0.md`).

**O que NÃO mudou:** a direção visual da seção 1–6 continua valendo; a cor
oficial continua verde (o roxo do promo v1.0.0 era acidente do ChatGPT e foi
usado só como referência de layout). Nada de gradiente roxo/azul, card soup,
glassmorphism ou CTA gigante — ver o checklist anti-pattern da seção 2.
