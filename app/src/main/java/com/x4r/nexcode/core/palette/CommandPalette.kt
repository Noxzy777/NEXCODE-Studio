package com.x4r.nexcode.core.palette

/**
 * Command palette (own design): a flat registry of discoverable actions with
 * text search. Commands are data — the UI renders them, the ViewModel executes
 * them. No command is a placeholder: every registered command has an executor.
 */
data class PaletteCommand(
    val id: String,
    val title: String,
    val hint: String,
    val category: String
)

object CommandPalette {

    fun allCommands(hasWorkspace: Boolean, hasOpenFile: Boolean, hasProvider: Boolean): List<PaletteCommand> {
        val list = mutableListOf(
            PaletteCommand("open-workspace", "Abrir pasta de projeto", "Escolher pasta via SAF", "Projeto"),
            PaletteCommand("open-apk-inspector", "Inspecionar APK", "Manifest, permissões, DEX e certificado", "Android"),
            PaletteCommand("save", "Salvar arquivo", "Gravar o arquivo aberto", "Editor"),
            PaletteCommand("undo", "Desfazer", "Voltar uma edição", "Editor"),
            PaletteCommand("redo", "Refazer", "Reaplicar uma edição", "Editor"),
            PaletteCommand("find", "Buscar e substituir", "Abrir a barra de busca do editor", "Editor"),
            PaletteCommand("goto-line", "Ir para a linha", "Navegar para um número de linha", "Editor"),
            PaletteCommand("search-project", "Buscar no projeto", "Nome ou conteúdo em todos os arquivos", "Projeto"),
            PaletteCommand("codegraph", "Atualizar mapa do projeto", "Reindexar arquivos e símbolos", "Projeto"),
            PaletteCommand("new-terminal", "Novo terminal", "Abrir uma sessão de shell", "Terminal"),
            PaletteCommand("toggle-terminal", "Mostrar / ocultar terminal", "Painel inferior", "Terminal"),
            PaletteCommand("new-chat", "Nova conversa", "Começar uma sessão de chat", "IA"),
            PaletteCommand("connect-provider", "Conectar provedor de IA", "Configurar OpenAI, Anthropic, Groq ou Ollama", "IA"),
            PaletteCommand("ai-control-center", "Abrir AI Control Center", "Provedores, modelos, MCP/Codex e testes", "IA"),
            PaletteCommand("mcp", "NEXCODEX / MCP", "Servidores MCP e ferramentas", "IA"),
            PaletteCommand("switch-model", "Trocar modelo", "Trocar o modelo do provedor ativo", "IA"),
            PaletteCommand("settings", "Configurações", "Workspace, privacidade e provedor", "App")
        )
        if (hasWorkspace) {
            list += PaletteCommand("refresh", "Atualizar explorador", "Recarregar a árvore de arquivos", "Projeto")
            list += PaletteCommand("build-project", "Compilar projeto Android", "Executar Gradle Wrapper do workspace", "Build")
        }
        if (hasOpenFile) {
            list += PaletteCommand("explain", "Explicar arquivo", "Pedir ao agente um resumo do arquivo aberto", "IA")
            list += PaletteCommand("review", "Revisar código", "Pedir ao agente uma revisão do arquivo aberto", "IA")
        }
        if (hasProvider) list += PaletteCommand("agent-plan", "Criar plano do agente", "Plano de passos para a tarefa atual", "IA")
        return list
    }

    /**
     * Filters [commands] by [query]: substring matches on title/hint/category,
     * prefix matches on the title rank first, then earlier matches rank higher.
     * Empty query returns everything in registry order.
     */
    fun filter(commands: List<PaletteCommand>, query: String): List<PaletteCommand> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return commands
        return commands.mapNotNull { cmd ->
            val title = cmd.title.lowercase()
            val hay = "$title ${cmd.hint.lowercase()} ${cmd.category.lowercase()}"
            val pos = hay.indexOf(q)
            if (pos < 0) null else cmd to score(title, q, pos)
        }.sortedBy { it.second }.map { it.first }
    }

    private fun score(title: String, query: String, pos: Int): Int {
        var s = pos
        if (title.startsWith(query)) s -= 100
        else if (title.contains(" $query")) s -= 50
        return s
    }
}
