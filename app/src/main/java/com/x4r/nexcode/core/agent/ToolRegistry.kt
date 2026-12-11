package com.x4r.nexcode.core.agent

import com.x4r.nexcode.core.ai.AiToolDefinition
import kotlinx.coroutines.CancellationException
import org.json.JSONObject

class ToolRegistry internal constructor(private val tools: Map<String, ToolRegistration>) {

    val all: List<ToolRegistration> = tools.values.toList()
    val names: Set<String> = tools.keys

    fun find(name: String): ToolRegistration? = tools[name]
    fun definition(name: String): AiToolDefinition? = tools[name]?.definition
    fun definitions(): List<AiToolDefinition> = tools.values.map { it.definition }.toList()
}

data class ToolRegistration(
    val name: String,
    val description: String,
    val parametersJson: String,
    val execute: ToolExecutor,
    val requiresApproval: Boolean = false,
    val isDestructive: Boolean = false,
) {
    val definition: AiToolDefinition
        get() = AiToolDefinition(name, description, parametersJson)
}

typealias ToolExecutor = suspend (argumentsJson: String) -> ToolResult

sealed class ToolResult {
    data class Ok(val resultJson: String) : ToolResult()
    data class Error(val message: String) : ToolResult()
    data class Failure(val throwable: Throwable) : ToolResult()
}

fun workspaceToolRegistry(
    workspace: WorkspaceToolRouting,
    maxFileBytes: Long = 8 * 1024 * 1024,
): ToolRegistry {
    val tools = mutableMapOf<String, ToolRegistration>()

    tools["read_file"] = ToolRegistration(
        name = "read_file",
        description = "Lê o conteúdo de um arquivo de texto do workspace selecionado.",
        parametersJson = """{"type":"object","properties":{"path":{"type":"string","description":"Caminho relativo do arquivo no workspace"}},"required":["path"]}""",
        requiresApproval = false,
        isDestructive = false,
        execute = { args ->
            val path = parsePathArg(args)
            if (path.isNullOrBlank()) {
                ToolResult.Error("Parâmetro 'path' é obrigatório.")
            } else {
                try {
                    workspace.readFile(path!!, maxFileBytes).let { ToolResult.Ok(it) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    ToolResult.Error("Não foi possível ler o arquivo: ${e.message}")
                }
            }
        },
    )

    tools["list_files"] = ToolRegistration(
        name = "list_files",
        description = "Lista arquivos e diretórios de um caminho do workspace.",
        parametersJson = """{"type":"object","properties":{"path":{"type":"string","description":"Caminho relativo do diretório (opcional, raiz se omitido)"}}}""",
        requiresApproval = false,
        isDestructive = false,
        execute = { args ->
            val path = parseOptionalPathArg(args)
            try {
                val entries = workspace.listFiles(path)
                val json = entries.joinToString(separator = "\n") { entry ->
                    "${if (entry.isDirectory) "dir" else "file"} ${entry.name}"
                }
                ToolResult.Ok(if (json.isEmpty()) "(vazio)" else json)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ToolResult.Error("Não foi possível listar arquivos: ${e.message}")
            }
        },
    )

    tools["create_directory"] = ToolRegistration(
        name = "create_directory",
        description = "Cria um diretório dentro do workspace selecionado. Requer aprovação explícita.",
        parametersJson = """{"type":"object","properties":{"path":{"type":"string","description":"Caminho relativo do novo diretório"}},"required":["path"]}""",
        requiresApproval = true,
        isDestructive = true,
        execute = { args ->
            val path = parsePathArg(args)
            if (path.isNullOrBlank()) {
                ToolResult.Error("Parâmetro 'path' é obrigatório.")
            } else {
                try {
                    workspace.createDirectory(path)
                    ToolResult.Ok("Diretório criado: $path")
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    ToolResult.Error("Não foi possível criar o diretório: ${e.message}")
                }
            }
        },
    )

    tools["write_file"] = ToolRegistration(
        name = "write_file",
        description = "Cria ou sobrescreve um arquivo de texto no workspace.",
        parametersJson = """{"type":"object","properties":{"path":{"type":"string","description":"Caminho relativo do arquivo"},"content":{"type":"string","description":"Conteúdo do arquivo"}},"required":["path","content"]}""",
        requiresApproval = true,
        isDestructive = true,
        execute = { args ->
            val path = parsePathArg(args)
            if (path.isNullOrBlank()) {
                ToolResult.Error("Parâmetro 'path' é obrigatório.")
            } else {
                val content = parseContentArg(args)
                if (content == null) {
                    ToolResult.Error("Parâmetro 'content' é obrigatório.")
                } else {
                    try {
                        workspace.writeFile(path!!, content!!)
                        ToolResult.Ok("Arquivo gravado: $path")
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        ToolResult.Error("Não foi possível escrever o arquivo: ${e.message}")
                    }
                }
            }
        },
    )

    tools["rename_file"] = ToolRegistration(
        name = "rename_file",
        description = "Renomeia um arquivo dentro da mesma pasta do workspace. Mover entre pastas não é suportado.",
        parametersJson = """{"type":"object","properties":{"oldPath":{"type":"string","description":"Caminho atual do arquivo"},"newPath":{"type":"string","description":"Novo caminho do arquivo"}},"required":["oldPath","newPath"]}""",
        requiresApproval = true,
        isDestructive = true,
        execute = { args ->
            val oldPath = parsePathArg(args, "oldPath")
            if (oldPath.isNullOrBlank()) {
                ToolResult.Error("Parâmetro 'oldPath' é obrigatório.")
            } else {
                val newPath = parsePathArg(args, "newPath")
                if (newPath.isNullOrBlank()) {
                    ToolResult.Error("Parâmetro 'newPath' é obrigatório.")
                } else {
                    try {
                        workspace.renameFile(oldPath!!, newPath!!)
                        ToolResult.Ok("Arquivo renomeado: $oldPath -> $newPath")
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        ToolResult.Error("Não foi possível renomear o arquivo: ${e.message}")
                    }
                }
            }
        },
    )

    tools["delete_file"] = ToolRegistration(
        name = "delete_file",
        description = "Deleta um arquivo do workspace. Requer aprovação explícita.",
        parametersJson = """{"type":"object","properties":{"path":{"type":"string","description":"Caminho relativo do arquivo a deletar"}},"required":["path"]}""",
        requiresApproval = true,
        isDestructive = true,
        execute = { args ->
            val path = parsePathArg(args)
            if (path.isNullOrBlank()) {
                ToolResult.Error("Parâmetro 'path' é obrigatório.")
            } else {
                try {
                    workspace.deleteFile(path!!)
                    ToolResult.Ok("Arquivo deletado: $path")
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    ToolResult.Error("Não foi possível deletar o arquivo: ${e.message}")
                }
            }
        },
    )

    return ToolRegistry(tools)
}

private fun parsePathArg(args: String, key: String = "path"): String? {
    return try {
        JSONObject(args).optString(key).takeIf { it.isNotBlank() }
    } catch (_: Exception) {
        null
    }
}

private fun parseOptionalPathArg(args: String): String? {
    return try {
        val obj = JSONObject(args)
        obj.optString("path").takeIf { it.isNotBlank() }
    } catch (_: Exception) {
        null
    }
}

private fun parseContentArg(args: String): String? {
    return try {
        val obj = JSONObject(args)
        if (!obj.has("content") || obj.isNull("content")) null else obj.getString("content")
    } catch (_: Exception) {
        null
    }
}
