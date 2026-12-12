package com.runner.ide.tools

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.core.content.ContextCompat
import com.runner.ide.data.MemoryStore
import com.runner.ide.data.SkillScope
import com.runner.ide.data.SkillsStore
import com.runner.ide.data.WebSource
import com.runner.ide.util.CrashReportManager
import android.os.Build
import android.os.Environment
import android.os.StatFs
import java.io.File
import java.text.DecimalFormat
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.lingala.zip4j.ZipFile
import org.json.JSONArray
import org.json.JSONObject


/**
 * Доменный модуль агентских и IDE-инструментов (скиллы SKILL.md, постоянная память,
 * интерактивные вопросы ask_user и внешние MCP-инструменты).
 * Выделен из ToolDispatcher.kt в рамках Этапа 3.1.
 */
object IdeTools {

    fun useSkill(context: Context, args: JSONObject, workingDir: String): String {
        val skillName = args.optString("name", "").trim()
        if (skillName.isEmpty()) {
            return "Ошибка: укажите имя скилла (name)."
        }
        val skill = SkillsStore.findEnabledSkill(context, skillName, workingDir.ifBlank { null })
        return if (skill == null) {
            "Скилл «$skillName» не найден или отключён."
        } else {
            "Скилл «${skill.name}» (${skill.scope.label}, ${skill.filePath}):\n\n${skill.body}"
        }
    }

    fun createSkill(context: Context, args: JSONObject, workingDir: String): String {
        val name = args.optString("name", "").trim()
        val desc = args.optString("description", "").trim()
        val body = args.optString("body", "").trim()
        val scopeStr = args.optString("scope", "global").trim().lowercase()
        val scope = if (scopeStr == "project") SkillScope.PROJECT else SkillScope.GLOBAL
        val res = SkillsStore.saveSkill(
            context = context,
            name = name,
            description = desc,
            body = body,
            scope = scope,
            workspaceRoot = workingDir.ifBlank { null }
        )
        return res.fold(
            onSuccess = { saved ->
                "Скилл «${saved.name}» сохранён в ${saved.filePath} (вызов: /${saved.slashName})."
            },
            onFailure = { err ->
                "Не удалось сохранить скилл: ${err.message}"
            }
        )
    }

    fun askUser(args: JSONObject): String {
        val question = args.optString("question", "").trim()
        return if (question.isEmpty()) {
            "Ошибка: укажите текст вопроса (question)."
        } else {
            "Вопрос передан пользователю: $question"
        }
    }

    fun memorySave(context: Context, args: JSONObject): String {
        val topic = args.optString("topic", "").trim()
        val content = args.optString("content", "").trim()
        val append = args.optBoolean("append", false)
        val res = MemoryStore.saveTopic(context, topic, content, append)
        return res.fold(
            onSuccess = { saved ->
                "Память обновлена: ${saved.fileName} (${saved.sizeBytes} Б)."
            },
            onFailure = { err ->
                "Не удалось сохранить память: ${err.message}"
            }
        )
    }

    fun memoryRead(context: Context, args: JSONObject): String {
        val topic = args.optString("topic", "").trim()
        if (topic.isEmpty()) {
            val topics = MemoryStore.listTopics(context)
            return if (topics.isEmpty()) {
                "Постоянная память пока пуста."
            } else {
                "Сохранённые темы памяти:\n" + topics.joinToString("\n") {
                    "- ${it.topic} (${it.fileName}, ${it.sizeBytes} Б)"
                }
            }
        }
        val found = MemoryStore.readTopic(context, topic)
        return if (found == null) {
            "Тема памяти «$topic» не найдена."
        } else {
            "# ${found.fileName}\n\n${found.content}"
        }
    }

    suspend fun callMcpOrUnknown(context: Context, toolName: String, argumentsJson: String): String {
        return if (McpClient.isMcpToolName(toolName)) {
            McpClient.callTool(context, toolName, argumentsJson)
        } else {
            "Неизвестный инструмент: $toolName"
        }
    }
}
