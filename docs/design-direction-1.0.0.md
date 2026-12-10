# Direção de Design — NEXCODE Studio 1.0.0

> **Equipe de Design — análise e especificação apenas. Nenhum código-fonte, recurso ou build foi modificado para produzir este documento.**
> Base: árvore `~/workspace/nexcode-studio-1.0.0/` (0.9.9 vc 14 validada, versão já em 1.0.0 vc 15).
> Metodologia: `design-refs/ANTI_AI_SLOP_DESIGN_MASTER_SKILL.md` (workflow fases A–E, checklist anti-pattern, tese, tokens semânticos, pre/post-flight checks).
> Data: 2026-12-09.

---

## 1. Tese de design

**NEXCODE Studio 1.0.0 é um IDE de PC que cabe no bolso: três painéis separados em formato de desktop — Workspace | Código | Agente — sobre um fundo escuro quase preto, com o verde-esmeralda do ícone oficial como único acento vivo e o Tux do Linux como marca d'água quase invisível no fundo.**

- **Promessa central da experiência:** abrir uma pasta real e estar codando, com terminal e IA ao lado, em segundos — sem telas de marketing, sem dashboards de mentira, sem esperar um "onboarding".
- **Caráter emocional e visual:** técnico, preciso, silencioso. Verde de terminal sobre preto de sala escura; nada brilha por brilhar. O único elemento "vivo" é o Tux ao fundo, e ele é deliberadamente quase invisível — é identidade, não decoração.
- **Hierarquia de informação:** 1º o código aberto; 2º o que o agente/terminal está fazendo agora; 3º a árvore do projeto; 4º tudo o mais (busca, mapa, APK, configurações) por trás de um botão de menu.
- **Modelo de interação:** painéis persistentes e separados (formato PC, conforme o sketch de referência), não abas que escondem o trabalho. No telefone estreito, os painéis viram camadas (drawer + modos) sem mudar de nome nem de ordem.
- **Três escolhas deliberadas que distinguem o produto de um template genérico:**
  1. **Cantos retos (0dp) e superfícies planas** — ferramenta de trabalho, não cartão de rede social. O único arredondamento permitido é o balão de chat (8dp), porque mensagem é conversa, não painel.
  2. **Um único acento verde, em dois registros** — verde-sálvia dessaturado (`#8FAF8A`) para texto/ícone de ação e verde-esmeralda do ícone (`#27CB8E`/`#3EF99E`) reservado para marca, Build e sucesso. Nada mais compete.
  3. **O Tux como marca d'água do fundo** — o Linux é o ambiente real do app (Pocket Linux/Termux/proot), então o mascote mora no fundo do editor, não num splash.
- **O que o design evita deliberadamente, e por quê:**
  - **Roxo/azul "de IA"** — foi acidente de geração, não é a marca; o verde é a cor do ícone oficial e do terminal Linux.
  - **Bottom navigation** — IDE não tem 4 destinos "pares"; tem um espaço de trabalho com painéis. Navegação inferior roubaria altura do editor.
  - **Card soup / dashboard de métricas** — o app não tem métricas para mostrar; inventá-las seria fingir capacidade.
  - **Copiar a IDE da referência 05** — a estrutura (explorer + editor + assistente + terminal) é padrão de IDE e pode ser aproveitada; a marca, os rótulos, o idioma e o visual não podem.

**Teste de intenção (skill §1):** cada decisão abaixo carrega o seu "porquê" explícito. Se uma decisão não passa no teste — *"escolhi X porque ajuda [usuário/tarefa] por [efeito específico]"* — ela não entra no plano.

---

## 2. Fase A — Entendimento (resumo do produto)

| Item | Fato confirmado |
|---|---|
| **Produto** | IDE Android nativa (Kotlin + Jetpack Compose) que roda no próprio telefone: editor de código, terminal Linux (proot/Termux), build Gradle no dispositivo, agente de IA com diffs aprovados, inspetor de APK. |
| **Usuário primário** | Desenvolvedores que desejam trabalhar em projetos diretamente no Android. Familiaridade com VS Code/Android Studio é uma hipótese de design, não um requisito. |
| **Trabalho principal** | Abrir um workspace real → editar código → rodar build → ver resultado, com a IA ao lado quando chamada. |
| **Fluxos centrais** | 1) Abrir workspace e arquivo; 2) Editar com undo/redo, busca, diagnósticos; 3) Build Gradle com confirmação; 4) Chat/agente com plano e diffs; 5) Terminal/saída/problemas. |
| **Contexto de uso** | Uso móvel em sessões focadas, ambiente escuro e recursos de hardware variáveis conforme o dispositivo. |
| **Plataforma** | Android (telefone; sem tablet/desktop como alvo). Adaptação por largura: persistente ≥840dp, drawer abaixo. |
| **Personalidade da marca** | Técnica, precisa, utilitária, verde-sobre-preto, Linux. Slogan existente: "Code. Build. Run." / "Develop Without Limits". |
| **Restrições** | Sem GitHub até a decisão de lançamento; só APK debug; sem keystore de produção; sem fontes empacotadas (sans/mono do sistema); sem inventar capacidades, dados ou estatísticas. |
| **Novidade da 1.0.0** | AI Control Center + MCP (integração Codex) + evolução de design. **Nenhuma UI de MCP, Control Center ou NEXCODEX existe hoje no código** (busca por `mcp|nexcodex|codex` em `app/src/main/java` e em `docs/` retorna zero ocorrências) — são telas **novas** a especificar, não restyles. |

**Suposições declaradas (não bloqueantes, registradas para confirmação do mantenedor):**

- S1. "NEXCODEX" (logo de diamante no sketch) é a identidade do agente/IA — distinta de "NEXCODE Studio" (o app) e de "Codex" (o painel central de código no sketch). Se NEXCODEX for outra coisa, só muda o rótulo, não a estrutura.
- S2. O painel central do sketch, rotulado "CODEX", é o editor de código (o sketch mostra código Kotlin dentro dele). Não confundir com MCP/Codex externo.
- S3. "MODELOS" no sketch é o seletor de modelo do provedor ativo no painel do Agente (a 1.0.0 fala em modelos; o seletor existe hoje só dentro de Configurações → Provedor de IA).
- S4. O Tux "bem transparente" do sketch vale para o fundo do **editor/welcome**, não para todas as telas — em telas de dados (busca, APK, configurações) ele atrapalharia a leitura.

---

## 3. Análise por referência (usado / descartado / motivo)

### 01 — `01-promo-v1.0.0-purple-LAYOUT-ONLY.png` (promo roxa, 4 telefones)

**USADO — só estrutura/layout:**
- Composição em 4 telas: **Agent (chat) | Settings | Home (welcome) | Drawer de navegação**. É exatamente o mapa de telas da 1.0.0 — valida a arquitetura atual (chat, configurações, home, menu).
- **Home com ação primária única ("New Project") + grade 2×2 de destinos reais** (Open Project, AI Assistant, Terminal, APK Inspector) + "Recent Projects". É o modelo para o WelcomePanel: uma ação, destinos reais, projetos recentes — nada de métricas inventadas.
- **Settings agrupada por seção** (Appearance / AI Configuration / Security) com linhas "rótulo à esquerda, controle à direita". É o modelo que a SettingsScreen atual já segue.
- **Drawer com destinos + seção "More" + ação de saída no rodapé** — modelo para o menu do sketch (ver §7).
- **Agent com chips de ação rápida** (Build Project, Analyze Code, Explain Code, Fix Issues) acima do campo de texto — modelo para os quick prompts do AssistantPanel (já existem como ações; manter como botões, não como decoração).

**DESCARTADO — e por quê:**
- **TODA a cor roxa/azul-violeta** (`#7C3AED`-like, gradientes roxo→azul, glow neon roxo). Foi acidente do ChatGPT; a cor oficial é verde (imagem 06). Roxo é o anti-pattern §3.6 do skill ("gradiente roxo-azul-rosa porque parece moderno") — é o exemplo literal do que o skill proíbe sem razão de produto.
- **O robô mascote roxo do chat** — não é a identidade do produto; o mascote é o Tux (03) e a marca é o "N" verde (06).
- **Bottom navigation (Home / Projects / AI / Settings)** — descartada: IDE não tem 4 destinos pares; a navegação da 1.0.0 é drawer + top bar + modos (ver §7). A bottom bar atual só existe como PromptComposer no modo Chat, e deve continuar assim.
- **"Advanced AI Agent with MCP Support" como banner promocional** — MCP é funcionalidade real da 1.0.0, não slogan; entra como destino funcional (AI Control Center), nunca como banner.
- **"v1.0.0" como selo decorativo e a coroa dourada** — sem função; descartar. A versão aparece uma vez, em texto pequeno, no rodapé do drawer/configurações (já existe).
- **Glow/neon em tudo** — o skill §3.2 proíbe efeito competindo com o conteúdo; o brilho fica restrito ao ícone/marca.

### 02 — `02-workspace-layout-sketch.jpg` (sketch de referência — AUTORITATIVO)

**USADO — tudo, é a fonte da navegação 1.0.0:**
- **Três painéis separados, formato de PC, lado a lado: WORKSPACE | CODEX (código) | AGENT.** É a estrutura da tela principal em largura suficiente. Os nomes e a ordem definidos no sketch devem ser preservados.
- **"BOTÃO PRO MENU" no topo-esquerdo** — o menu é um botão explícito, não hamburger escondido nem gesto.
- **"BOTÃO PRA CONFIGURAÇÃO" (engrenagem) no rodapé do painel Workspace** — configurações têm botão próprio, fixo, sempre no mesmo lugar. Não enterrar configurações dentro de um menu genérico.
- **"LUGAR DO CODE" no centro** — o código é o centro físico da tela; os outros painéis orbitam.
- **Painel AGENT com: logo NEXCODEX, saudação, botão "BUILD APP", campo de texto com "+", seletor "MODELOS"** — é a especificação do painel do agente: Build e troca de modelo moram **no agente**, não só nas Configurações.
- **"BACKGROUND ESCURO COM UMA IMAGEM DO PENGUIM DO LINUX MAS BEEM TRANSPARENTE"** — Tux como marca d'água do fundo do editor, opacidade muito baixa. Regra operacional: visível o bastante para ser reconhecido num olhar parado, invisível o bastante para nunca competir com uma linha de código (alvo: 4–8% de opacidade, atrás do texto, sem parallax, sem animação).
- **"FOLDERS" / árvore no painel Workspace** — o explorador é árvore de pastas real (`APP / MAIN / SRC / GRADLE / BUILD / OPS…` no sketch), não lista de projetos decorativa.
- **Texto de código no painel central** — o sketch mostra código real com `if/else`, ou seja: o painel central é código de verdade, não mock.

**DESCARTADO — nada de estrutural.** Apenas ressalvas de interpretação:
- O sketch é **paisagem** (formato PC). No telefone em retrato, os três painéis **não cabem lado a lado** — a adaptação é por largura (§7), não uma compressão dos três painéis numa coluna (isso seria o anti-pattern §3.8 "desktop espremido no telefone").
- Os textos de código no sketch ("DOCTRO (HEM…)", "NEVER APPEAR MAIN SCREEN WHATEVER…") são rascunho presente no sketch, não conteúdo a reproduzir.
- O desenho do logo NEXCODEX no sketch (diamante com órbita) é um esboço, não o asset final — o asset de marca é o "N" verde da 06; o diamante só vira asset se o mantenedor fornecer/aprovar um arquivo.

### 03 — `03-tux-green-neon.png` (Tux verde neon sobre preto)

**USADO:**
- **Paleta verde-neon-sobre-preto** — confirma o registro visual: verde elétrico em fundo preto profundo, com o Tux como figura central. É a atmosfera da marca.
- **Os 4 cartões flutuantes ao redor do telefone** (terminal `> _`, lista de código, pastas `/home /projects /android /linux`, cubo de build) — são os **4 destinos reais** do produto (Terminal, Código, Workspace, Build) e podem virar os 4 ícones do menu principal. A lista `/home /projects /android /linux` é conteúdo real do ambiente Pocket Linux, não texto decorativo.
- **Circuitos/traços finos ao fundo** — textura técnica permitida **apenas** como fundo de marca (splash/welcome), nunca atrás de texto funcional.

**DESCARTADO:**
- **O Tux em tamanho grande e nítido como "herói"** — no app ele é marca d'água (sketch 02), não protagonista. Usar o Tux grande e nítido dentro da IDE seria decoração competindo com o trabalho (skill §3.5/§9).
- **Glow forte e vidro (glassmorphism) nos cartões** — o skill §3.2 veta vidro/neon sem motivo de legibilidade; dentro do app os painéis são planos e opacos.
- **O telefone em 3D e os cartões flutuantes** — linguagem de promo, não de interface.

### 04 — `04-promo-green-official.png` (promo verde oficial)

**USADO — é a referência visual mais próxima do produto final:**
- **Paleta oficial confirmada:** preto profundo + verde-esmeralda em gradiente no "N" + texto verde claro. É a fonte dos tokens de marca (§6).
- **A tela real do IDE no centro:** explorador à esquerda (`Project / app / src / main / java / com.x4r / nexcode / MainActivity.kt / NexcodeApp.kt / ui / theme / res / Gradle Scripts`), abas de arquivo (`MainActivity.kt ×`), editor com números de linha, terminal embaixo (`nexcode@android:~$`), **bottom bar com 5 destinos: Explorer / Editor / Terminal / Build / AI**. É a confirmação de que a estrutura atual do app (explorer + editor + terminal + build + AI) é a certa.
- **Coluna lateral de recursos** (Code. Build. Run. / Pocket Linux / Android Build Tools / NEXCODE AI / Powerful Terminal) — vocabulário real do produto, em PT-BR na UI final.
- **Cartões laterais "NEXCODE AI" e "Build Progress"** (com checklist real: Compiling sources… / Generating APK… / Signing… / Build successful! + tempo `00:42`) — modelo para o painel do agente e para o progresso de build: **mostrar etapas reais com tempo decorrido**, nunca barra genérica sem rótulo.
- **Slogan "DEVELOP WITHOUT LIMITS"** — pode permanecer como texto da tela de boas-vindas/splash, uma vez, pequeno.

**DESCARTADO:**
- **O gradiente verde "hero" atrás de tudo** — na promo ele é fundo de imagem; no app, gradiente só no ícone/marca, nunca como fundo de tela funcional.
- **Os cartões flutuantes com vidro** — mesma ressalva da 03: linguagem de promo.
- **A bottom bar de 5 destinos da promo** — na UI real os 5 destinos já existem distribuídos (explorer persistente/drawer, modos Código/Chat/Preview, painel inferior Terminal/Output/Problems, Build na top bar, AI no modo Chat). Não recriar uma bottom bar de 5 itens: ela roubaria altura do editor e duplicaria a navegação (anti-pattern §3.3).
- **O código da promo** (`package com.x4r.nexcode`, `MainActivity`) é ilustrativo; não é screenshot real do app — não usar como prova de comportamento.

### 05 — `05-mobile-ide-reference.jpg` (screenshot de outra IDE mobile)

**USADO — só princípios de estrutura (layout, nunca marca):**
- **Layout de IDE em 3 colunas + terminal embaixo:** explorer à esquerda (WORKSPACE / Editor / Projetos / Terminal / Assistente IA / EXPLORER com árvore / TOOLS com Android SDK / Pocket Linux / Configurações), editor no centro com abas (`MainActivity.kt ×`) e modos (Código / Chat / Preview), assistente à direita com contexto ("Contexto: MainActivity.kt · 18 linhas") e botões ("Explicar arquivo", "Revisar código"), terminal embaixo com abas (TERMINAL / OUTPUT / PROBLEMS) e comando real (`./gradlew assembleDebug` / "Starting Gradle Daemon…").
- **Top bar real:** nome do app, seletor de projeto (`mobile-ide`), status real ("Workspace local" com ponto verde), botão **Build** explícito, menu "···".
- **Detalhes honestos que a nossa UI já tem e deve manter:** contexto do arquivo no assistente, botões de ação sobre o arquivo aberto, terminal com comando real em execução.
- **Densidade alta com agrupamento forte** — o skill §5.4 permite densidade alta para IDE profissional; a 05 prova que funciona, desde que com seções rotuladas e divisórias de 1dp.

**DESCARTADO — e por quê (não copiar a outra IDE):**
- **Toda a marca alheia:** o nome/logo no topo, o nome "mobile-ide", o provedor "Nemotron 3.5" no assistente, a interface em português misturada com rótulos em inglês sem sistema. Nada disso é NEXCODE.
- **O chrome do navegador ao redor** (barra de URL `content://ru.zdevs.zarchiver.exter`, abas do browser, "Trabalhando" no Dynamic Island, bateria 13%) — é screenshot de um app rodando dentro de outro contexto; não é UI do produto.
- **A paleta cinza-azulada neutra e o assistente com texto cinza claro sobre cinza** — sem identidade; a nossa é verde-sobre-preto com hierarquia de texto definida.
- **O assistente sugerindo refatoração de componentes** (`StudioTopBar`, `ProjectExplorer`…) — é conteúdo da conversa alheia, não funcionalidade a copiar.
- **O menu "TOOLS" com itens genéricos** — as nossas ferramentas (Shizuku, Pocket Linux, Android SDK) já vivem em Configurações com estado real; não criar um segundo menu de ferramentas.

### 06 — `06-icon-green-official.jpg` (ícone oficial — FONTE DA COR)

**USADO — é a fonte de verdade da identidade:**
- **O "N" em fita dobrada, gradiente esmeralda sobre preto.** É o único asset de marca. Amostragem direta do arquivo (medição, não estimativa):
  - Verde-claro de destaque: `#3EF99E` / `#44FBA1`
  - Verde-médio: `#12EB9D` / `#27CB8E`
  - Verde-profundo (sombra da fita): `#019065` / `#018860`
  - Fundo: preto puro `#000000`–`#030408`
- **Regra de uso:** o gradiente do ícone é o gradiente da marca — ele aparece no ícone do app, na tela de boas-vindas e no botão Build (como preenchimento ou texto, nunca como fundo de tela inteira). O "N" não é redesenhado, recortado nem recolorido.

**DESCARTADO:** nada — mas o ícone **não** é fundo de tela, **não** é watermark (esse papel é do Tux, sketch 02) e **não** vira padrão repetido.

---

## 4. Auditoria da UI atual (somente leitura — nada foi alterado)

### 4.1 Arquitetura e navegação (o que existe)

- **Entry:** `MainActivity.kt` (51 linhas) → `NexcodeApp()` dentro de `NexcodeTheme`.
- **Shell único:** `ui/NexcodeApp.kt` — `Destination` enum com 5 destinos reais: `WORKSPACE, SEARCH, GRAPH, APK_INSPECTOR, SETTINGS`. Sem destino falso, sem dashboard.
- **Top bar** (`ui/components/StudioTopBar.kt`, 54dp): nome do projeto + ponto de estado real do workspace ("Workspace local" / "Sem workspace") + botão **Build** preenchido + paleta de comandos + menu "···" (Buscar, Mapa, Configurações, Inspecionar APK). Ações secundárias vão para o overflow abaixo de 400dp (`StudioLayoutPolicy.useCompactTopBar`).
- **Navegação adaptativa** (`ui/layout/StudioLayoutPolicy.kt`): explorador persistente (280dp) **≥840dp**; `ModalNavigationDrawer` abaixo disso. Painel inferior (Terminal/Output/Problems) colapsável, altura limitada a **40%** da área. Breakpoints corretos; preservar.
- **Modos do workspace:** abas `CÓDIGO / CHAT / PREVIEW` + linha de abas de arquivo (com `•` de não-salvo) + barra do editor (estado SALVO/MODIFICADO/SALVANDO/SOMENTE LEITURA/CARREGANDO, undo/redo, busca, salvar) + `PromptComposer` só no modo Chat.
- **Diálogos:** confirmação de Build (texto de segurança real sobre execução de scripts Gradle), iniciar agente (com objetivo), 3 diálogos de "alterações não salvas". Todos com texto específico — manter o padrão.
- **Paleta de comandos** (`ui/components/CommandPaletteDialog.kt` + `core/palette/CommandPalette.kt`): ações + arquivos abertos. É o "atalho de teclado" do app; manter.
- **Ícones:** `ui/icons/NexcodeIcons.kt` — ícones vetoriais próprios desenhados à mão (grade 24×24, stroke 1.5dp), família única e coerente. **Não trocar por pacote de ícones misto nem por emoji** (skill §8.1). Falta verificar se existem glifos para: AI Control Center, MCP/Codex, Modelos, Build App — se não existirem, desenhar no mesmo sistema (traço 1.5dp, grade 24) em vez de importar.

### 4.2 Tema e cores — onde está o roxo/azul hoje

**O tema principal já está correto — não há roxo no tema:**
- `ui/theme/NexcodeTheme.kt` (`NexcodePalette`): `Background #0F1115`, `Surface #14171C`, `SurfaceRaised #191D23`, `Divider #292E35`, `TextPrimary #E7EAE7`, `TextSecondary #929A94`, `Accent #8FAF8A` (verde-sálvia dessaturado), `AccentMuted #1D2A20`, `CodeBackground #111419`, `Error #C98A7A` (terracota), `Warning #D0B48C` (ocre), `Success = Accent`. `darkColorScheme` mapeado a partir da paleta; `styles.xml` espelha (`colorAccent #8FAF8A`, barras `#0F1115`). Tipografia: sans para UI, mono para código, sem fontes empacotadas; títulos de seção 11sp semibold uppercase + tracking; corpo 12sp; mínimo 10sp; código 13sp/20sp.
- **Contraste medido (WCAG, cálculo sobre os hex atuais):** `TextPrimary` sobre `Background` 15.59:1; `TextSecondary` sobre `Background` 6.54:1 e sobre `Surface` 6.22:1; `Accent #8FAF8A` sobre `Background` 7.80:1 e sobre `AccentMuted` 6.17:1; `Error` 6.66:1; `Warning` 9.53:1; comentário de código `#7E8C7E` 5.34:1. **Todos passam AA (4.5:1) para texto normal.** Nada aqui precisa mudar por contraste.

**O roxo/azul está escondido em UM lugar — e é o achado principal da auditoria:**
- `core/editor/SyntaxHighlighter.kt` — os **defaults de `HighlightColors`** ainda são a paleta Material "Palenight": `keyword 0xFFC792EA` (**roxo**), `annotation 0xFF82AAFF` (**azul**), `comment 0xFF697098` (cinza-azulado), `number 0xFFF78C6C` (laranja), `string 0xFFC3E88D`. O `CodeEditor.kt` **sobrescreve** esses defaults com a paleta Nexcode (keyword `#9DB89A`, comment `#7E8C7E`, annotation `#9DB89A`, string `#B8C4A8`, number `#D0B48C`), então **o editor em uso hoje não mostra roxo** — mas qualquer outro chamador (testes, preview, futuro Codex) que use o default recebe roxo/azul. **Ação: os defaults devem virar os tokens Nexcode; nenhum default pode conter roxo ou azul.**
- **Hex solto fora de tokens (dívida a consolidar):** `CodeEditor.kt` usa literais `0xFFB8C4A8L` (string) e `0xFFD0B48CL` (number) em vez de `NexcodePalette.CodeString/CodeNumber` — os tokens **existem** na paleta e não são usados. `feature/terminal/TerminalEmulator.kt` usa `defaultForegroundRgb 0xE6E1E5` / `defaultBackgroundRgb 0x1C1B1F` (cinza-violeta Material, fora da paleta) — o terminal precisa dos seus próprios tokens (ver §6.4).
- **Sem roxo/azul em nenhum outro arquivo:** busca por `0xFF…`/`#…` em `app/src/main/java` só retorna os arquivos acima e a paleta. Não há gradiente roxo, não há azul de "IA", não há cor de marca concorrente.

### 4.3 Forma, densidade e estados

- **Forma:** o sistema atual é **cantos retos** — `RoundedCornerShape(0.dp)` em drawer, dialogs e explorer; `2.dp` em botões e controles. **Exceção:** `AssistantPanel.kt` usa `RoundedCornerShape(8.dp)` nos balões de mensagem (linhas 132 e 210). É a única inconsistência de forma do app — resolver como regra explícita (§6.5), não como bug: balão de chat = 8dp, todo o resto = 0dp/2dp.
- **Densidade:** alta, com agrupamento forte — adequada para IDE profissional (skill §5.4). Alvos de toque de 48dp nos `IconButton`s, títulos de seção em caixa alta com tracking, divisórias de 1dp. Preservar. Ponto de atenção: o texto mínimo de 10sp é o piso do skill; não baixar disso e revisar os rótulos de 10sp em telas densas (drawer, status) no teste de dispositivo.
- **Estados (o que existe e o que falta):**
  - ✅ Loading: `isLoading` (explorer), `isSearching`, `isInspecting`, `isBuilding`, `isStreaming`, `isAgentRunning/Applying`, `isPreparingPreviewAssets`, progresso de download do Android SDK em MiB.
  - ✅ Empty: sem workspace (`WelcomePanel`), sem APK ("Nenhum APK analisado."), sem correspondências, sem provedor ("Conectar provedor" — uma única ação honesta), mapa ainda não gerado.
  - ✅ Error: `FeedbackBanner` (erro/sucesso) + detalhe técnico redigido atrás de "DETALHES" (padrão 0.9.9, replicado no workspace e nas Configurações).
  - ✅ Permission: Shizuku (atualizar/solicitar/vincular/testar UID) e workspace SAF em Configurações; Build com confirmação de segurança.
  - ⚠️ **Offline/sem rede: não há estado explícito.** O provedor de IA falha via `errorMessage` genérico. Especificar: estado "sem provedor / provedor inalcançável" no painel do Agente, com texto que diga o que aconteceu e a próxima ação (ver §8, AssistantPanel).
  - ⚠️ **Build sem workspace:** o botão Build existe mas desabilitado — correto; manter o estado desabilitado visível em vez de esconder o botão.
- **Acessibilidade (o que existe e o que falta):**
  - ✅ `contentDescription` nos botões de ícone (top bar, terminal, explorer); `semantics` no botão Build; alvos de 48dp; `safeDrawing` + `Scaffold` com insets zerados (edge-to-edge Android 15+); foco visível via `Accent` no cursor dos campos.
  - ⚠️ Verificar em dispositivo: foco por teclado/teclado físico em todos os painéis (o app é usado com teclado externo em alguns fluxos), escala de texto do sistema (o layout de 840dp/400dp é por largura, não por fonte — texto ampliado não pode sobrepor controles), e `prefers-reduced-motion` equivalente (o app hoje não tem animações decorativas — manter assim; qualquer animação nova precisa de alternativa estática).
  - ⚠️ O ponto de estado do workspace (verde/âmbar) comunica **só por cor** — o rótulo de texto ao lado ("Workspace local"/"Sem workspace") já resolve; manter o par ponto+texto em todo indicador de estado novo (build, agente, MCP, modelo).

### 4.4 O que a 1.0.0 acrescenta e ainda não tem UI

- **AI Control Center, MCP (integração Codex) e NEXCODEX:** zero UI hoje. São as telas novas do §5/§7. Não improvisar rótulos: os nomes definidos no sketch de referência ("AGENT", "NEXCODEX", "MODELOS", "BUILD APP") são os nomes da UI.
- **Evolução de design (este documento):** tokens esmeralda, Tux watermark, menus separados formato PC, revisão de telas abaixo.

---

## 5. Mapa de telas (1.0.0)

### 5.1 Tela principal — Workspace (a tela que importa)

```
┌──────────────────────────────────────────────────────────────────┐
│ TopBar: [☰ Menu]  NEXCODE STUDIO · projeto   [⌘] [▶ Build] [···] │
│         ● Workspace local  (ponto + texto, nunca só cor)         │
├──────────┬───────────────────────────────────┬───────────────────┤
│ WORKSPACE│  CODEX — abas de arquivo          │  AGENT            │
│ (árvore) │  ┌──────────────────────────────┐ │  NEXCODEX         │
│  app/    │  │ código · gutter · diagnóst. │ │  ┌─────────────┐  │
│  src/    │  └──────────────────────────────┘ │  │ chat/plano/ │  │
│  …       │  [Terminal | Output | Problems]   │  │ diffs       │  │
│ ⚙ Config │  (painel inferior colapsável)    │  │ [BUILD APP] │  │
│          │  Tux marca d'água atrás do código│  │ [Modelo ▾]  │  │
└──────────┴───────────────────────────────────┴───────────────────┘
```

- **Largo (≥840dp):** os três painéis lado a lado, como no sketch. Workspace 280dp fixo; Agent com largura própria (especificar em implementação: mesma ordem de grandeza do explorer, redimensionável só se a equipe de layout aprovar — sem redimensionamento arrastável na 1.0.0).
- **Estreito (<840dp):** Workspace vira drawer (como hoje); o centro vira **modos** `CÓDIGO / CHAT / PREVIEW` (como hoje); o Agente é o modo CHAT; o botão Build e o seletor de modelo continuam visíveis (top bar + rodapé do Chat). **A ordem dos painéis nunca muda** entre largo e estreito.
- **Regra de ouro:** nenhum painel some sem deixar um botão com o mesmo nome no lugar. Se o Agent está oculto no estreito, o modo CHAT é o botão.

### 5.2 Telas e destinos

| # | Tela / destino | Estado atual | Revisão 1.0.0 |
|---|---|---|---|
| 1 | **Workspace (principal)** | Existe; modos Código/Chat/Preview; drawer <840dp | Virar 3 painéis no largo (§7); Tux watermark no editor; Build + Modelos no Agent |
| 2 | **Welcome (sem workspace)** | `WelcomePanel`: título + texto + botão "Abrir pasta" + ir p/ configurações | Manter estrutura; aplicar tokens esmeralda; Tux watermark aqui também (é a tela de marca); mostrar "Projetos recentes" **só se houver dado real** (hoje não há — não inventar lista) |
| 3 | **Editor (Código)** | `CodeEditor`: gutter sincronizado, highlight, find/replace, go-to-line, diagnósticos | Tokens de highlight corrigidos (§6.4); Tux watermark; nada de mudança de layout |
| 4 | **Chat / Agent** | `AssistantPanel`: provedor+modelo, mensagens, streaming, plano do agente, diffs aprováveis, quick prompts | Virar painel AGENT persistente no largo; **BUILD APP + seletor MODELOS dentro do painel** (sketch); estado offline explícito; bolhas 8dp mantidas |
| 5 | **Preview (HTML)** | `PreviewPanel`/`HtmlLivePreview` | Só tokens; sem mudança de estrutura |
| 6 | **Terminal / Output / Problems** | `TerminalPanel`: abas, sessões, input, diagnósticos clicáveis | Tokens de terminal (§6.4); manter abas e altura máxima de 40% |
| 7 | **Buscar no projeto** | `ProjectSearchScreen`: query, match-case, resultados, empty/error/loading | Só tokens; manter rótulos específicos |
| 8 | **Mapa do projeto (Code Graph)** | `CodeGraphPanel`: status, repo map, find usages | Só tokens; manter |
| 9 | **Inspecionar APK** | `ApkInspectorScreen`: selecionar, analisando, erro, detalhes (package, DEX, components) | Só tokens; manter "Nenhum APK analisado." como empty state |
| 10 | **Configurações** | `SettingsScreen` (647 linhas): Workspace, Provedor de IA, Shizuku, Pocket Linux, Android SDK, segurança/redação, esquecer workspace/chaves | Reorganizar seções na ordem de uso (Workspace → IA → Build/SDK → Linux → Shizuku → Segurança); engrenagem fixa no Workspace (§7); tokens |
| 11 | **AI Control Center — NOVA** | Não existe | Destino novo no menu: provedores, modelos, MCP/Codex, estado de cada conexão (ver §7.3) |
| 12 | **NEXCODEX / MCP — NOVA** | Não existe | Painel/seção dentro do AI Control Center ou do Agent: servidores MCP, ferramentas, estado conectado/desconectado; **nada de lista inventada — só servidores reais configurados** |
| 13 | **Paleta de comandos** | Existe (ações + arquivos) | Adicionar comandos das telas novas (abrir AI Control Center, trocar modelo, Build); só tokens |
| 14 | **Diálogos** | Build, agente, não-salvo (3) | Só tokens; manter textos de segurança exatos |

### 5.3 Fluxos que a direção precisa preservar (não redesenhar)

1. Abrir workspace → abrir arquivo → editar → salvar (com diálogo de não-salvo).
2. Build com confirmação → progresso com etapas reais → sucesso/erro com detalhe.
3. Agente: objetivo → plano → aprovar/pular passo → diff proposto → aplicar/descartar → checkpoint/rewind.
4. Terminal: nova sessão → comando → saída → problema clicável leva à linha.
5. Sem provedor → "Conectar provedor" leva a Configurações → Provedor de IA.

---

## 6. Sistema de tokens semânticos (1.0.0)

Princípio do skill §4.3: **papéis, não hex soltos.** Todo `Color(0xFF…)` fora de `NexcodeTheme.kt` é dívida. Os valores abaixo são a única fonte; telas referenciam o papel.

### 6.1 Fundos e superfícies (base existente — preservada)

| Papel | Valor | Uso |
|---|---|---|
| `Background` | `#0F1115` | Canvas do app, fundo do editor, fundo de dialogs de confirmação de ação destrutiva |
| `CodeBackground` | `#111419` | Área do editor (levemente distinta do canvas para separar código de chrome) |
| `Surface` | `#14171C` | Painéis (explorer, top bar, abas), drawer, menus |
| `SurfaceRaised` | `#191D23` | Elevado: balão de mensagem, dropdown, controles sobre superfície |
| `SurfaceMuted` | novo `#0C0E11` | Área "afundada": campo de texto do chat/agente, terminal (ver §6.4) |
| `Divider` | `#292E35` | Divisórias de 1dp entre painéis, bordas de seção |
| `BorderStrong` | novo `#343B44` | Borda de campo focado / item selecionado (só onde a borda comunica estado) |

Racional: pretos azulados já estabelecidos na 0.9.9, medidos com contraste AA. **Não** mudar os fundos para preto puro do ícone (`#000000`) — o preto puro achata a separação entre painéis; o ícone continua preto puro, é asset, não token.

### 6.2 Verde oficial — dois registros, sem roxo

Amostragem direta do ícone oficial 06 (medição do arquivo, não estimativa):

| Papel | Valor | Origem | Uso — e só esse uso |
|---|---|---|---|
| `BrandBright` | `#3EF99E` | Verde-claro do "N" | Marca: ícone, wordmark NEXCODE, selo de versão na welcome. **Nunca** texto corrido, nunca fundo grande. Contraste sobre `Background`: 13.72:1 |
| `Brand` | `#27CB8E` | Verde-médio do "N" | **Ação primária preenchida**: botão Build, botão "Abrir pasta"/"New Project", confirmação principal. Texto sobre ele: `Background #0F1115` (9.02:1). |
| `BrandDeep` | `#019065` | Verde-profundo da sombra do "N" | Preenchimento de estado selecionado escuro, trilha de progresso, gradiente do ícone. **Não** usar para texto normal (4.66:1 — passa AA por pouco; reservar para texto grande/ícone/preenchimento). |
| `Accent` | `#8FAF8A` (existente) | Verde-sálvia dessaturado da 0.9.9 | Texto/ícone de ação, links, estado ativo, cursor, foco. Sobre `Background`: 7.80:1. **É o acento de interface; o esmeralda é o acento de marca.** Não inverter os papéis. |
| `AccentMuted` | `#1D2A20` (existente) | — | Fundo de item selecionado/aba ativa. `Accent` sobre ele: 6.17:1. |
| `AccentMutedBrand` | novo `#0B2E21` | Derivado de `BrandDeep` | Fundo de item selecionado **quando a seleção é de marca** (botão Build ativo, modelo ativo). Não misturar com `AccentMuted`. |

**Regra de ouro:** verde-esmeralda (`Brand/Bright`) aparece **no máximo em um elemento por tela** além do logo — o botão Build (ou a ação primária da tela). Todo o resto usa `Accent` sálvia. Se dois verdes brilhantes competem, o sistema falhou.

### 6.3 Texto

| Papel | Valor | Uso |
|---|---|---|
| `TextPrimary` | `#E7EAE7` (existente) | Texto principal, títulos, código |
| `TextSecondary` | `#929A94` (existente) | Texto de apoio, metadados, rótulos de seção (6.54:1 sobre fundo — AA ok) |
| `TextMuted` | novo `#6E756F` | **Só** metadados não-essenciais e placeholders (nunca texto de ação; contraste ~3.9:1 — abaixo de AA para texto normal, por isso o uso é restrito a texto decorativo de apoio). Se um rótulo precisa ser lido, é `TextSecondary`. |
| `TextOnBrand` | `#0F1115` | Texto sobre botão `Brand` (9.02:1) e sobre `Accent` quando preenchido |

### 6.4 Estados semânticos e código/terminal

| Papel | Valor | Uso |
|---|---|---|
| `Success` | `Accent #8FAF8A` (existente) | Sucesso, ponto "workspace local", check de etapa de build. Sempre acompanhado de texto/ícone — nunca só cor. |
| `SuccessBrand` | `Brand #27CB8E` | Sucesso de **build concluído** (o momento de celebração discreta da 04: "Build successful!"). Só aí. |
| `Warning` | `#D0B48C` (existente) | Atenção, build em execução, "sem workspace" (9.53:1) |
| `Error` | `#C98A7A` (existente) | Erro, destrutivo (6.66:1). Nunca vermelho puro saturado. |
| `Info` | novo `#8FAF8A` (= `Accent`) | Informação usa o acento; **não** criar um azul de "info" — azul é cor proibida nesta identidade. |
| `CodeKeyword` | `#9DB89A` (existente) | Palavra-chave (8.78:1) |
| `CodeString` | `#B8C4A8` (existente) | String (10.35:1) |
| `CodeComment` | `#7E8C7E` (existente) | Comentário (5.34:1) |
| `CodeNumber` | `#D0B48C` (existente) | Número (= `Warning`, mesmo papel de "valor literal") |
| `CodeAnnotation` | `#9DB89A` (existente) | Anotação (= `CodeKeyword`) |
| `TerminalFg` | novo `#C9D1C9` | Texto do terminal — verde-acinzentado claro, distinto do `TextPrimary` para o terminal ter voz própria |
| `TerminalBg` | novo `SurfaceMuted #0C0E11` | Fundo do terminal |
| `TerminalCursor` | `Brand #27CB8E` | Cursor do terminal (o único brilho dentro do terminal) |
| `TerminalAnsi` | novo | Paleta ANSI de 16 cores remapeada para a identidade: pretos/cinzas da escala de fundo; vermelhos→`Error`; amarelos→`Warning`; verdes→`Accent`/`Brand`; **magenta/azul ANSI remapeados para verde-sálvia e ciano-esverdeado dessaturado** (nunca roxo/azul saturado — o terminal mostra saída de ferramentas reais, mas a identidade não abre exceção para roxo) |

### 6.5 Tipografia, espaçamento, forma, elevação, movimento

- **Tipografia (existente — preservar):** sans UI / mono código, sem fontes empacotadas. Escala: título de seção 11sp semibold uppercase + tracking 1.1sp; corpo 12sp/18sp; secundário 11sp/16sp; rótulo de ação 11sp semibold uppercase tracking 0.8sp; código 13sp/20sp mono; gutter 11sp/20sp. Piso 10sp. **Novo:** título de tela (welcome/AI Control Center) 20sp medium/28sp — só nessas telas, nunca em tela de trabalho.
- **Espaçamento (existente — formalizar):** base 4dp; 8dp entre controles relacionados; 12dp padding interno de painel; 16dp/24dp nas telas de entrada (welcome/configurações). Proximidade agrupa, separação hierarquiza (skill §5.3).
- **Forma (regra explícita — resolve a única inconsistência):** `0dp` painéis, drawer, dialogs, abas, campos; `2dp` botões e controles; **`8dp` só para balões de mensagem do chat** (conversa ≠ painel). Nada de `16dp+` nem de cantos arredondados em cards de conteúdo — não há cards de conteúdo.
- **Elevação:** sem sombras. Separação por **divisória de 1dp (`Divider`)** e por mudança de superfície (`Background` → `Surface` → `SurfaceRaised`). Dropdown/menu: `SurfaceRaised` + borda `Divider`, sem sombra. (Skill §3.2: elevação expressa relação real, não decora retângulo.)
- **Movimento:** **nenhuma animação decorativa.** Transições permitidas: abrir/fechar drawer e painel inferior (curta, interrompível), troca de modo, progresso de build/streaming (que é informação, não decoração). Sem entrada animada por elemento, sem pulso, sem shimmer, sem parallax no Tux. Respeitar preferência de movimento reduzido do sistema: com ela ativa, transições viram corte seco.
- **Ícones:** família própria `NexcodeIcons` (traço 1.5dp, grade 24×24, um estilo). Novos glifos (AI Control Center, MCP, Modelos, NEXCODEX) no mesmo sistema. Sem emoji como ícone. Ícone sem rótulo só quando o significado é universal (fechar, buscar); navegação principal sempre com rótulo de texto.

### 6.6 Imagem de marca (Tux)

- **Asset:** Tux da 03 (ou o asset oficial do pinguim fornecido/aprovado pelo mantenedor). Uso único: **marca d'água do fundo do editor e da tela de boas-vindas**.
- **Regras:** opacidade 4–8%; centrado atrás do código, sem repetir em mosaico; nunca atrás de texto de configurações, busca, APK ou dialogs; nunca animado; nunca com glow. Se em teste de dispositivo qualquer linha de código perder legibilidade, a opacidade desce — a legibilidade vence a marca.
- **O ícone "N" (06)** não é watermark: é launcher, welcome e top bar (pequeno).

---

## 7. Navegação proposta — menus separados, formato PC (sketch 02)

### 7.1 Princípio

O sketch de referência é a especificação: **menus separados, formato de PC**. Não é um menu único que esconde tudo, nem uma bottom bar. São **três painéis + dois botões fixos**:

| Elemento | Posição | Comportamento |
|---|---|---|
| **Botão pro Menu** (☰) | Topo-esquerdo da top bar | Abre o menu principal (drawer em estreito; painel/menu em largo). Contém os destinos secundários: Buscar, Mapa do projeto, Inspecionar APK, AI Control Center, Configurações. |
| **Painel Workspace** | Esquerda, persistente ≥840dp / drawer <840dp | Árvore de pastas real + **engrenagem de Configuração fixa no rodapé do painel** (sketch). A engrenagem não some: é o botão de configurações, sempre no mesmo lugar. |
| **Painel Codex (código)** | Centro, sempre visível | Editor + abas de arquivo + painel inferior (Terminal/Output/Problems). É o "lugar do code". |
| **Painel Agent** | Direita, persistente ≥840dp / modo CHAT <840dp | NEXCODEX: chat, plano, diffs, **BUILD APP** e **MODELOS** dentro do painel (sketch). |
| **Botão Build** | Top bar, sempre visível | Ação primária global; no largo, espelha o BUILD APP do painel Agent (mesma ação, dois acessos — um no topo, um no agente). |

### 7.2 Adaptação por largura (não é "espremer o desktop")

| Largura | Workspace | Codex | Agent | Menu |
|---|---|---|---|---|
| **≥840dp (largo)** | Painel persistente 280dp | Centro, com abas + terminal | Painel persistente à direita | Botão ☰ abre menu de destinos secundários (overlay, não rouba espaço) |
| **<840dp (estreito, dispositivo Android)** | Drawer (como hoje) | Modos CÓDIGO / CHAT / PREVIEW (como hoje) | Modo CHAT | Botão ☰ abre o drawer (explorer + destinos, como hoje) |
| **<400dp (compacto)** | Drawer | Modos | Modo CHAT | Ações secundárias da top bar vão para o "···" (como hoje) |

Regras: a **ordem** Workspace → Codex → Agent nunca muda; nenhum destino muda de nome entre largo e estreito; o estado (arquivo aberto, conversa, terminal) sobrevive à mudança de largura/rotação.

### 7.3 Destinos do menu principal (ordem de uso)

1. **Workspace** (voltar ao editor)
2. **Buscar no projeto**
3. **Mapa do projeto**
4. **Inspecionar APK**
5. **AI Control Center** — NOVO (provedores, modelos, MCP/Codex, estado de cada conexão)
6. **Configurações** — também acessível pela engrenagem fixa no rodapé do Workspace

**AI Control Center (especificação mínima, sem inventar funcionalidade):** uma tela, seções na ordem — **Provedor ativo** (nome + modelo, com o seletor MODELOS do sketch); **Modelos** (só os modelos do provedor configurado — sem catálogo inventado); **MCP / Codex** (servidores configurados, cada um com estado conectado/desconectado + última ação, sem lista de exemplo); **Chaves** (gerenciar/esquecer, reaproveitando o cofre existente). Cada linha mostra estado real (conectado, sem provedor, erro com detalhe redigido) — nunca um selo verde genérico.

### 7.4 O que NÃO é navegação

- **Build não é destino** — é ação, sempre visível, nunca dentro de menu.
- **Paleta de comandos não é navegação** — é atalho; ganha os comandos novos (AI Control Center, trocar modelo) mas não vira menu principal.
- **Terminal não é destino** — é painel inferior persistente do Codex, com abas Terminal/Output/Problems.
- **"Sair do app"** fica no rodapé do menu (modelo da 01), como ação destrutiva/secundária, nunca como destino principal.

---

## 8. Plano concreto de implementação (arquivo por arquivo)

> Ordem de execução: **tokens → highlight/terminal → painéis/navegação → telas novas → polimento**. Nada de redesenhar tela que só precisa de token. Nenhuma mudança de comportamento funcional — só apresentação e navegação.

### Fase 1 — Tokens (base de tudo)

| Arquivo | O que muda |
|---|---|
| `ui/theme/NexcodeTheme.kt` | Adicionar os papéis novos do §6 (`SurfaceMuted`, `BorderStrong`, `TextMuted`, `TextOnBrand`, `Brand`, `BrandBright`, `BrandDeep`, `AccentMutedBrand`, `SuccessBrand`, `Info`, `TerminalFg`, `TerminalBg`, `TerminalCursor`, `TerminalAnsi`). Nenhum valor existente muda. Adicionar `NexcodeShapes` (0dp painel / 2dp controle / 8dp balão de chat) e `NexcodeSpacing` (4/8/12/16/24). Manter `darkColorScheme` mapeado a partir dos papéis. |
| `app/src/main/res/values/styles.xml` | Nada muda (já espelha a paleta); só revisar se algum token novo precisar de espelho (ex.: `windowBackground` continua `#0F1115`). |
| `docs/REDESIGN.md` | Acrescentar seção "1.0.0 — tokens esmeralda e forma" documentando §6 (o REDESIGN.md é o registro vivo; não duplicar a especificação em dois lugares). |

### Fase 2 — Eliminar o roxo/azul e o hex solto

| Arquivo | O que muda |
|---|---|
| `core/editor/SyntaxHighlighter.kt` | **Defaults de `HighlightColors` passam a ser os tokens Nexcode** (keyword `#9DB89A`, string `#B8C4A8`, comment `#7E8C7E`, number `#D0B48C`, annotation `#9DB89A`, plain `#E7EAE7`). Nenhum default roxo/azul. O arquivo continua sem importar o tema (recebe os valores por parâmetro); os defaults passam a ser os valores Nexcode literais com comentário apontando para `NexcodePalette`. |
| `feature/editor/CodeEditor.kt` | Trocar os literais `0xFFB8C4A8L` e `0xFFD0B48CL` por `NexcodePalette.CodeString` / `CodeNumber`. Nenhuma mudança de comportamento. |
| `feature/terminal/TerminalEmulator.kt` | `defaultForegroundRgb`/`defaultBackgroundRgb` passam para `TerminalFg`/`TerminalBg`; paleta ANSI de 16 cores remapeada conforme §6.4 (magenta/azul → verde-sálvia/ciano-esverdeado dessaturado). Testar com saída real de `ls`, `gradlew` e erros de compilação antes de fechar. |

### Fase 3 — Tela principal: 3 painéis formato PC

| Arquivo | O que muda |
|---|---|
| `ui/NexcodeApp.kt` | **Maior mudança do release.** No largo (≥840dp): layout de 3 colunas — `ProjectExplorer` (280dp) \| `WorkspaceScreen` (centro) \| `AssistantPanel` persistente à direita — em vez de explorer + modos. No estreito: comportamento atual (drawer + modos CÓDIGO/CHAT/PREVIEW). `Destination` ganha `AI_CONTROL_CENTER`. Drawer passa a listar os 6 destinos do §7.3. Engrenagem de Configuração fixa no rodapé do painel Workspace (sketch). `WelcomePanel`: aplicar `Brand` no botão primário, título 20sp, Tux watermark ao fundo. |
| `ui/layout/StudioLayoutPolicy.kt` | Adicionar `useThreePaneLayout(widthDp)` (≥840dp) e `agentPanelWidthDp` (largura do painel Agent no largo); manter `usePersistentExplorer`, `useCompactTopBar` e o limite de 40% do painel inferior. |
| `ui/components/StudioTopBar.kt` | Botão ☰ sempre visível no largo (hoje só aparece com `showMenuButton = !wide` — no largo o menu some; o sketch exige o botão pro menu sempre). Manter Build + paleta + "···". Nada de novo no visual além dos tokens. |
| `feature/explorer/ProjectExplorer.kt` | Só tokens + engrenagem de Configuração no rodapé (recebe `onOpenSettings`). Manter árvore, estados de loading/erro e ações de arquivo. |

### Fase 4 — Painel Agent (o painel novo do sketch)

| Arquivo | O que muda |
|---|---|
| `ui/components/AssistantPanel.kt` | Ganhar, dentro do painel: botão **BUILD APP** (preenchido `Brand`, mesma ação do Build da top bar) e seletor **MODELOS** (dropdown com os modelos do provedor ativo; sem provedor → estado "Conectar provedor"). Manter balões 8dp, plano do agente, diffs, quick prompts, streaming. **Novo estado offline:** sem provedor ou provedor inalcançável → mensagem específica ("Sem conexão com o provedor X" + ação "Tentar novamente" / "Trocar provedor") em vez de erro genérico. |
| `ui/state/NexcodeViewModel.kt` + `ui/state/NexcodeUiState` (verificar nome do arquivo de estado) | Expor `availableModels` do provedor ativo e `agentConnectionState` (conectado/sem provedor/inalcançável) para o painel e o Control Center. Sem isso o seletor MODELOS não tem dado real — **não** popular com lista fixa. |

### Fase 5 — Telas novas da 1.0.0

| Arquivo | O que muda |
|---|---|
| `feature/aicontrol/AiControlCenterScreen.kt` — **novo** | Tela nova (§7.3): seções Provedor ativo / Modelos / MCP-Codex / Chaves, com estado real por linha. Reaproveitar `SectionLabel`, `ActionText` e o padrão de detalhe redigido de `SettingsScreen`. |
| `feature/settings/SettingsScreen.kt` | Reordenar seções: Workspace → Provedor de IA → Android SDK/Build → Pocket Linux → Shizuku → Segurança. Remover duplicação com o Control Center: Configurações guarda **ambiente e segurança**; Control Center guarda **IA e modelos**. Aplicar tokens; manter o padrão de "DETALHES" redigido. |
| `ui/components/CommandPaletteDialog.kt` + `core/palette/CommandPalette.kt` | Adicionar comandos: "Abrir AI Control Center", "Trocar modelo", "Build App". Sem mudança visual além de tokens. |

### Fase 6 — Revisão das demais telas (só tokens + estados)

| Arquivo | O que muda |
|---|---|
| `ui/components/TerminalPanel.kt` | Tokens de terminal (§6.4); manter abas, sessões, input, diagnósticos clicáveis; verificar `contentDescription` em todos os botões. |
| `ui/components/FeedbackBanner.kt` | Tokens; manter severidades erro/sucesso; erro sempre com texto específico + "DETALHES" quando houver detalhe técnico. |
| `ui/components/CodeGraphPanel.kt` | Só tokens. |
| `feature/search/ProjectSearchScreen.kt` | Só tokens; manter empty/error/loading. |
| `feature/apkinspector/ApkInspectorScreen.kt` | Só tokens; manter "Nenhum APK analisado." e detalhes reais. |
| `feature/editor/HtmlLivePreview.kt` | Só tokens no chrome do preview (o conteúdo HTML é do usuário — não reestilizar). |
| `ui/icons/NexcodeIcons.kt` | Novos glifos no mesmo sistema (traço 1.5dp, grade 24): AI Control Center, MCP/Codex, Modelos, NEXCODEX (diamante só se aprovado como asset). |
| `ui/components/CodeGraphPanel.kt`, `feature/editor/CodeEditor.kt` | Tux watermark: implementar como fundo do editor/welcome (opacidade 4–8%, atrás do texto). Arquivo de asset do Tux a ser fornecido/aprovado pelo mantenedor — **não** gerar um Tux novo por IA. |

### Fase 7 — Verificação (antes de entregar o APK)

1. **Varredura de cor:** `grep` por `0xFF`/`#` fora de `NexcodeTheme.kt` deve retornar zero (exceto defaults documentados do highlighter, que apontam para a paleta). Qualquer roxo/azul é regressão.
2. **Contraste:** re-medir os pares do §6 após a implementação (alvo: ≥4.5:1 texto normal, ≥3:1 texto grande/ícone).
3. **Dispositivo (dispositivo Android físico):** 3 painéis no largo (rotação paisagem/tablet se aplicável) e drawer+modos no estreito; Tux legível sem competir com código; Build e Modelos alcançáveis com o polegar no modo Chat; texto em escala ampliada sem sobreposição; foco por teclado externo percorrendo os 3 painéis.
4. **Estados:** percorrer a matriz loading/empty/error/success/permission/offline de cada tela do §5.2 e registrar o que foi visto em dispositivo.
5. **Anti-pattern:** reaplicar o checklist do §9.

---

## 9. Checklist anti-pattern aplicado (skill §3 — veredito por item)

| # | Anti-pattern | Veredito na direção 1.0.0 |
|---|---|---|
| 3.1 | Card soup | ✅ **Passa.** Não há cards de conteúdo. Painéis planos separados por divisória de 1dp; balão só para mensagem de chat. |
| 3.1 | Nested cards | ✅ **Passa.** Uma camada de superfície por região; sem cartão dentro de cartão. |
| 3.1 | Tudo centralizado | ✅ **Passa.** Alinhamento à esquerda em todo conteúdo de trabalho; centro só na welcome (mensagem curta) e em empty states. |
| 3.1 | Fórmula de seção repetida | ✅ **Passa.** Cada tela tem a estrutura do seu conteúdo (editor ≠ busca ≠ APK ≠ configurações). |
| 3.1 | Hero decorativo sem função | ⚠️ **Vigiado.** A welcome tem título grande + Tux — justificado como tela de entrada/marca, com a ação "Abrir pasta" logo abaixo. Se a welcome ganhar mais de uma tela de rolagem, cortar. |
| 3.1 | Fake dashboard density | ✅ **Passa.** Zero métricas inventadas. "Projetos recentes" só com dado real; sem contadores, sem feed de atividade. |
| 3.2 | Forma/efeito em tudo | ✅ **Passa.** Forma 0/2/8dp com regra explícita; sem sombras, sem glow, sem vidro dentro do app. |
| 3.2 | Controles indistinguíveis de conteúdo | ⚠️ **Vigiado.** Revisar na implementação: todo controle tem rótulo ou `contentDescription`; estado desabilitado (Build sem workspace) visível, não invisível. |
| 3.3 | Hamburger automático / bottom nav em tudo | ✅ **Passa (com decisão explícita).** Menu ☰ existe porque há 6 destinos e o sketch o exige; bottom nav **rejeitada** com motivo (§7). Sidebar só ≥840dp, onde há espaço. |
| 3.3 | Ação importante escondida | ✅ **Passa.** Build sempre visível (top bar + Agent); configurações com botão fixo; modelos no Agent. |
| 3.4 | Tipografia genérica | ✅ **Passa.** Escala pequena e semântica, piso 10sp, mono só para código/dados. |
| 3.4 | Rótulos vagos ("Overview", "Explore") | ✅ **Passa.** Rótulos são tarefas: "Buscar no projeto", "Inspecionar APK", "Mapa do projeto", "Build App". |
| 3.4 | Placeholder/lorem/fake | ✅ **Passa.** Sem lorem, sem depoimentos, sem números inventados. Placeholders de campo são instruções ("Buscar…", "Objetivo do agente…"). |
| 3.5 | Ícone acima de tudo / emoji | ✅ **Passa.** Ícones só onde ajudam varredura; família única própria; sem emoji. |
| 3.5 | Imagem atrás de texto sem checar legibilidade | ⚠️ **Vigiado.** O Tux atrás do código é o risco deliberado — opacidade 4–8% + verificação em dispositivo (§8 fase 7). |
| 3.6 | Gradiente roxo-azul-rosa "moderno" | ✅ **Passa — é o ponto central.** Roxo eliminado; verde com razão de marca (ícone oficial + terminal Linux). |
| 3.6 | Muitos acentos competindo | ✅ **Passa.** Um acento de interface (sálvia) + um de marca (esmeralda), com regra de um elemento brilhante por tela. |
| 3.6 | Cor como único meio | ⚠️ **Vigiado.** Todo estado tem texto/ícone junto (ponto + rótulo; erro + mensagem; sucesso + check). Verificar nos estados novos (MCP, modelo). |
| 3.7 | Animação em tudo / sem feedback | ✅ **Passa.** Zero animação decorativa; feedback obrigatório em toda ação (loading, streaming, progresso de build com etapas reais). |
| 3.8 | Desktop espremido / mobile esticado | ✅ **Passa.** Adaptação por largura com mudança estrutural (3 painéis → drawer+modos), mesma ordem e mesmos nomes. |
| 3.8 | Safe areas / teclado / rotação ignorados | ⚠️ **Vigiado.** `safeDrawing` já existe; testar teclado aberto sobre o Chat e rotação no dispositivo Android físico. |

---

## 10. O que NÃO fazer (lista de proibição da 1.0.0)

1. **Não usar roxo, violeta, lilás ou azul saturado em nenhum lugar** — nem em highlight, nem em ícone, nem em gradiente, nem em "toque de IA". O roxo da 01 foi acidente; reintroduzi-lo é regressão de marca.
2. **Não copiar a IDE da 05** — estrutura de IDE é padrão e pode ser aproveitada; marca, nome, provedor, idioma e visual da outra IDE não entram. Se um elemento só existe porque "a 05 tem", ele não entra.
3. **Não criar bottom navigation** — a 01 sugere, a 04 sugere; a direção rejeita com motivo (§7). A barra inferior é só o `PromptComposer` no modo Chat.
4. **Não criar dashboard, métricas, contadores ou feed de atividade** — o app não tem esses dados; inventá-los viola o contrato de honestidade do projeto.
5. **Não transformar o Tux em mascote animado, grande ou nítido dentro da IDE** — ele é marca d'água de 4–8% no fundo do editor/welcome. Sem animação, sem glow, sem versão "fofa" redesenhada.
6. **Não redesenhar o "N" verde** — o ícone oficial (06) é usado como fornecido. Não recolorir, não trocar o gradiente, não usar roxo nele.
7. **Não inventar modelos, servidores MCP, projetos recentes ou status** — todo conteúdo de lista vem de dado real; vazio mostra empty state honesto.
8. **Não arredondar painéis nem usar vidro/sombra/glow** — forma 0/2/8dp, superfícies planas, divisória de 1dp. A única exceção de 8dp é o balão de chat.
9. **Não esconder Build, Configurações ou Modelos dentro de menu** — Build na top bar e no Agent; engrenagem fixa no Workspace; Modelos no Agent e no Control Center.
10. **Não mudar comportamento funcional nesta missão de design** — a 1.0.0 evolui apresentação e navegação e acrescenta as telas de IA; não reescrever editor, terminal, build ou agente por motivo estético.
11. **Não usar emoji como ícone nem misturar famílias de ícones** — novos glifos no sistema `NexcodeIcons` (traço 1.5dp, grade 24).
12. **Não aplicar gradiente esmeralda como fundo de tela** — gradiente só no ícone/marca. Fundo de tela funcional é plano (`Background`/`Surface`).

---

## 11. Pre-flight check (skill §15 — antes de implementar)

- [x] Entendo o produto e o trabalho principal (IDE no telefone: workspace → código → build → agente).
- [x] Sei as plataformas e entradas (Android telefone, toque + teclado externo; largo ≥840dp / estreito <840dp).
- [x] Identifiquei o fluxo central e a hierarquia (código → agente/terminal → árvore → resto).
- [x] A direção visual é específica (verde-esmeralda do ícone oficial + Tux watermark + 3 painéis PC do sketch).
- [x] As cores têm razão além de tendência (ícone oficial medido + terminal Linux + contraste AA medido).
- [x] Sei qual navegação cabe e por quê (menus separados formato PC do sketch; sem bottom nav, com motivo).
- [x] Os layouts seguem o conteúdo (painéis de IDE, não grade de cards).
- [x] Há plano para tipografia, ícones, imagem e estados (seção 6; estados mapeados no §4.3).
- [x] Acessibilidade, responsividade e convenções foram consideradas (§4.3, §6, §9).
- [x] Nada de funcionalidade, conteúdo ou dado inventado (suposições S1–S4 declaradas no §2).

## 12. Post-flight check (skill §16 — após a implementação, a preencher pela equipe)

- [ ] A primeira tela comunica o propósito (abrir pasta → codar) sem texto de marketing.
- [ ] A ação primária (Build / Abrir pasta) é identificável em cada tela.
- [ ] A navegação reflete a arquitetura real (6 destinos, nomes do sketch).
- [ ] Rótulos e conteúdos são específicos; nada duplicado.
- [ ] Estados loading/empty/error/success/permission/offline representados em cada tela.
- [ ] Identidade reconhecível sem efeitos genéricos; tipografia hierárquica e legível.
- [ ] Papéis de cor consistentes e acessíveis (re-medir contraste após implementar).
- [ ] Espaçamento e alinhamento explicam relações; superfícies e raios com propósito.
- [ ] Ícones coerentes; Tux legível sem competir com código.
- [ ] Adaptação largo/estreito, foco por teclado, escala de texto e movimento reduzido verificados em dispositivo.
- [ ] Nenhum dado falso, nenhuma capacidade imaginária, nenhum teste alegado sem ter sido feito.
- [ ] Limitações restantes documentadas (ex.: asset do Tux pendente de aprovação; largura do painel Agent a confirmar).

---

## 13. Itens em aberto para o mantenedor (não bloqueiam o início)

1. **Asset do Tux:** usar a imagem 03 recortada como marca d'água, ou o mantenedor fornece outro arquivo do pinguim? (Não gerar um Tux novo por IA.)
2. **Largura do painel Agent no largo:** confirmar se pode ser igual à do explorer (280dp) ou se prefere outra medida.
3. **NEXCODEX:** confirmar que é o nome da identidade do agente (S1) e se o diamante do sketch vira asset ou se o agente usa só o "N" verde.
4. **Ordem das seções de Configurações vs. AI Control Center:** a divisão proposta (§8 fase 5) está ok, ou prefere tudo num só lugar?
5. **"Projetos recentes" na welcome:** hoje não há dado — manter a welcome sem a lista, ou a equipe de dados expõe os workspaces recentes reais?

---

*Documento de especificação — EQUIPE DE DESIGN, missão NEXCODE Studio 1.0.0. Nenhum arquivo de código, recurso ou build foi modificado. Referências: `design-refs/01` a `06` + `ANTI_AI_SLOP_DESIGN_MASTER_SKILL.md`. Base de código auditada por leitura em 2026-12-09 (árvore 1.0.0, vc 15).*
