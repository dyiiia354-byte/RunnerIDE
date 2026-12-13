package com.runner.ide.tools

import org.json.JSONObject
import java.io.File

/** Результат проверки вызова инструмента относительно активного Scope задачи. */
sealed interface TaskScopeDecision {
    /** Scope выключен или инструмент не обращается к локальной файловой системе / shell. */
    data object NotScoped : TaskScopeDecision

    /** Все целевые пути гарантированно лежат внутри разрешённой папки Scope. */
    data object AllowedInScope : TaskScopeDecision

    /** Выход за пределы папки Scope — жёсткий отказ без диалога подтверждения. */
    data class DeniedOutsideScope(val message: String) : TaskScopeDecision
}

/**
 * Жёсткий контроллер области видимости задачи (Task Scope).
 *
 * Когда включён `strictTaskScope` и задана рабочая папка:
 * - Любое чтение, запись, удаление, архивация, поиск или shell-команда с путём вне папки
 *   мгновенно блокируется ([TaskScopeDecision.DeniedOutsideScope]).
 * - Файловые операции строго внутри папки получают [TaskScopeDecision.AllowedInScope],
 *   что снимает лишние запросы подтверждения (все изменения обратимы через [TrashStore]).
 */
object TaskScopeGuard {

    private val GLOBAL_STORAGE_TOOLS = setOf(
        "find_largest_files",
        "find_junk_files",
        "organize_downloads"
    )

    private val PATH_SCOPED_TOOLS = setOf(
        "list_dir",
        "read_file",
        "read_file_range",
        "write_file",
        "edit_file",
        "delete_file",
        "create_dir",
        "move_file",
        "copy_file",
        "search_files",
        "create_archive",
        "extract_archive",
        "get_folder_summary"
    )

    private val OPTIONAL_DEFAULT_DIR_TOOLS = setOf(
        "list_dir",
        "search_files",
        "get_folder_summary"
    )

    private val PARENT_SEGMENT_REGEX = Regex("""(?:^|[\s"'/\\])\.\.(?:$|[\s"'/\\])""")
    private val TILDE_PATH_REGEX = Regex("""(?:^|[\s"'=])~(?:/|$|\s)""")
    private val BARE_CD_REGEX = Regex("""(?:^|[;&|\n]\s*)cd\s*(?:$|[;&|\n])""")

    fun normalizePathForPrefix(file: File): String =
        file.canonicalPath.replace('\\', '/').trimEnd('/')

    fun isFileInsideScope(candidate: File, scopeRoot: File): Boolean {
        val rootNorm = normalizePathForPrefix(scopeRoot)
        if (rootNorm.isEmpty()) return false
        val targetNorm = normalizePathForPrefix(candidate)
        return targetNorm.equals(rootNorm, ignoreCase = File.separatorChar == '\\') ||
            targetNorm.startsWith(
                "$rootNorm/",
                ignoreCase = File.separatorChar == '\\'
            )
    }

    fun evaluate(
        toolName: String,
        argumentsJson: String,
        scopeDirPath: String
    ): TaskScopeDecision {
        val trimmedScope = scopeDirPath.trim()
        if (trimmedScope.isEmpty()) return TaskScopeDecision.NotScoped

        val scopeRoot = try {
            File(trimmedScope).canonicalFile
        } catch (_: Exception) {
            return TaskScopeDecision.DeniedOutsideScope(
                "Жёсткий отказ Scope задачи: некорректный путь рабочей папки '$trimmedScope'."
            )
        }
        val rootNorm = normalizePathForPrefix(scopeRoot)
        if (rootNorm.isEmpty() || (scopeRoot.exists() && !scopeRoot.isDirectory)) {
            return TaskScopeDecision.DeniedOutsideScope(
                "Жёсткий отказ Scope задачи: рабочая папка '$trimmedScope' недоступна или не является каталогом."
            )
        }

        val cleanTool = toolName.substringAfterLast(":")
        if (cleanTool in GLOBAL_STORAGE_TOOLS) {
            return TaskScopeDecision.DeniedOutsideScope(
                "Жёсткий отказ Scope задачи: инструмент '$cleanTool' обращается ко всей памяти устройства " +
                    "вне разрешённой папки '${scopeRoot.path}'. Используй list_dir / search_files внутри Scope."
            )
        }

        val args = try {
            if (argumentsJson.isBlank()) JSONObject() else JSONObject(argumentsJson)
        } catch (_: Exception) {
            JSONObject()
        }

        if (cleanTool in PATH_SCOPED_TOOLS) {
            val rawPaths = extractToolPaths(args)
            if (rawPaths.isEmpty()) {
                return if (cleanTool in OPTIONAL_DEFAULT_DIR_TOOLS) {
                    TaskScopeDecision.AllowedInScope
                } else {
                    TaskScopeDecision.NotScoped
                }
            }
            for (rawP in rawPaths) {
                val p = rawP.trim()
                if (p.isEmpty()) continue
                val candidate = try {
                    val f = File(p)
                    if (f.isAbsolute || p.startsWith("/")) {
                        f.canonicalFile
                    } else {
                        File(scopeRoot, p).canonicalFile
                    }
                } catch (_: Exception) {
                    return TaskScopeDecision.DeniedOutsideScope(
                        "Жёсткий отказ Scope задачи: не удалось разобрать путь '$rawP'."
                    )
                }
                if (!isFileInsideScope(candidate, scopeRoot)) {
                    return TaskScopeDecision.DeniedOutsideScope(
                        "Жёсткий отказ Scope задачи: путь '$rawP' выходит за пределы разрешённой папки '${scopeRoot.path}'."
                    )
                }
            }
            return TaskScopeDecision.AllowedInScope
        }

        if (cleanTool == "shizuku_run") {
            return TaskScopeDecision.DeniedOutsideScope(
                "Жёсткий отказ Scope задачи: системные ADB-команды shizuku_run запрещены при активном Scope папки '${scopeRoot.path}'."
            )
        }

        if (cleanTool == "run_shell_command" || cleanTool == "termux_run") {
            val command = args.optString("command", "").trim()
            if (command.isEmpty()) return TaskScopeDecision.NotScoped

            if (PARENT_SEGMENT_REGEX.containsMatchIn(command)) {
                return TaskScopeDecision.DeniedOutsideScope(
                    "Жёсткий отказ Scope задачи: переходы '..' в shell запрещены при активном Scope папки '${scopeRoot.path}'."
                )
            }
            if (TILDE_PATH_REGEX.containsMatchIn(command) || BARE_CD_REGEX.containsMatchIn(command)) {
                return TaskScopeDecision.DeniedOutsideScope(
                    "Жёсткий отказ Scope задачи: выход в домашний каталог ('~' или 'cd') запрещён при активном Scope '${scopeRoot.path}'."
                )
            }

            val tokens = ShellPathParser.pathTokens(command)
            for (token in tokens) {
                val cleanToken = token.trim()
                if (cleanToken.isEmpty() || cleanToken == "/dev/null") continue
                val resolved = try {
                    val tf = File(cleanToken)
                    if (tf.isAbsolute || cleanToken.startsWith("/")) tf.canonicalFile
                    else File(scopeRoot, cleanToken).canonicalFile
                } catch (_: Exception) {
                    return TaskScopeDecision.DeniedOutsideScope(
                        "Жёсткий отказ Scope задачи: недопустимый путь '$cleanToken' в shell-команде."
                    )
                }
                if (!isFileInsideScope(resolved, scopeRoot)) {
                    return TaskScopeDecision.DeniedOutsideScope(
                        "Жёсткий отказ Scope задачи: shell-команда обращается к пути '$cleanToken' вне разрешённой папки '${scopeRoot.path}'."
                    )
                }
            }
            return TaskScopeDecision.AllowedInScope
        }

        return TaskScopeDecision.NotScoped
    }

    internal fun extractToolPaths(args: JSONObject): List<String> {
        val out = mutableListOf<String>()
        val singleKeys = listOf(
            "path",
            "src",
            "dir",
            "archive_path",
            "destination",
            "source_path",
            "destination_path",
            "target_dir",
            "zip_path"
        )
        for (key in singleKeys) {
            args.optString(key, "").trim().takeIf { it.isNotEmpty() }?.let { out += it }
        }
        val arr = args.optJSONArray("source_paths")
        if (arr != null) {
            for (i in 0 until arr.length()) {
                arr.optString(i, "").trim().takeIf { it.isNotEmpty() }?.let { out += it }
            }
        }
        return out
    }
}
