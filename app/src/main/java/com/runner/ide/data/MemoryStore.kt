package com.runner.ide.data

import android.content.Context
import java.io.File

/** Один тематический Markdown-файл постоянной памяти (preferences.md, projects.md, environment.md и т.д.). */
data class MemoryTopic(
    val topic: String,
    val fileName: String,
    val filePath: String,
    val content: String,
    val updatedAt: Long,
    val sizeBytes: Long
)

/**
 * Постоянная память агента по темам (Markdown-файлы поверх RUNNER.md).
 *
 * Глобальная память хранится в `<app filesDir>/memory/<topic>.md`.
 * Поддерживает чтение, запись (перезапись или дописывание), удаление и сбор
 * компактного контекста для системного промпта между чатами.
 */
object MemoryStore {

    private const val MAX_FILE_BYTES = 128 * 1024L
    private const val MAX_PROMPT_CHARS = 6_000

    val DEFAULT_TOPICS = listOf("preferences", "projects", "environment")

    fun memoryDir(context: Context): File =
        File(context.applicationContext.filesDir, "memory").apply { mkdirs() }

    /** Нормализует имя темы в безопасное имя файла без расширения. */
    fun normalizeTopicName(raw: String): String {
        val base = raw.trim()
            .removeSuffix(".md")
            .removeSuffix(".MD")
            .lowercase()
            .replace(Regex("[^a-z0-9а-яё_-]+"), "_")
            .replace(Regex("_{2,}"), "_")
            .trim('_', '-')
        return base.ifBlank { "notes" }.take(48)
    }

    fun listTopics(context: Context): List<MemoryTopic> =
        listTopicsInDir(memoryDir(context))

    fun listTopicsInDir(dir: File): List<MemoryTopic> {
        if (!dir.isDirectory) return emptyList()
        return dir.listFiles()
            .orEmpty()
            .filter { it.isFile && it.extension.equals("md", ignoreCase = true) && it.length() <= MAX_FILE_BYTES }
            .mapNotNull { file ->
                val content = runCatching { file.readText(Charsets.UTF_8) }.getOrNull() ?: return@mapNotNull null
                MemoryTopic(
                    topic = file.nameWithoutExtension,
                    fileName = file.name,
                    filePath = file.absolutePath,
                    content = content,
                    updatedAt = file.lastModified(),
                    sizeBytes = file.length()
                )
            }
            .sortedByDescending { it.updatedAt }
    }

    fun readTopic(context: Context, topic: String): MemoryTopic? =
        readTopicInDir(memoryDir(context), topic)

    fun readTopicInDir(dir: File, topic: String): MemoryTopic? {
        val slug = normalizeTopicName(topic)
        val file = File(dir, "$slug.md")
        if (!file.isFile || file.length() > MAX_FILE_BYTES) return null
        val content = runCatching { file.readText(Charsets.UTF_8) }.getOrNull() ?: return null
        return MemoryTopic(
            topic = slug,
            fileName = file.name,
            filePath = file.absolutePath,
            content = content,
            updatedAt = file.lastModified(),
            sizeBytes = file.length()
        )
    }

    /**
     * Сохраняет или дописывает Markdown-файл памяти по теме [topic].
     * При [append] = true добавляет блок в конец существующего файла.
     */
    fun saveTopic(
        context: Context,
        topic: String,
        content: String,
        append: Boolean = false
    ): Result<MemoryTopic> = saveTopicInDir(memoryDir(context), topic, content, append)

    fun saveTopicInDir(
        dir: File,
        topic: String,
        content: String,
        append: Boolean = false
    ): Result<MemoryTopic> = runCatching {
        val slug = normalizeTopicName(topic)
        val cleanContent = content.trim()
        require(cleanContent.isNotEmpty()) { "Содержимое памяти не может быть пустым" }
        if (!dir.exists()) dir.mkdirs()

        val file = File(dir, "$slug.md")
        val finalContent = if (append && file.isFile) {
            val existing = file.readText(Charsets.UTF_8).trimEnd()
            if (existing.isEmpty()) cleanContent else "$existing\n\n$cleanContent"
        } else {
            cleanContent
        }
        require(finalContent.toByteArray(Charsets.UTF_8).size <= MAX_FILE_BYTES) {
            "Файл памяти превышает лимит ${MAX_FILE_BYTES / 1024} КБ"
        }
        file.writeText(finalContent + "\n", Charsets.UTF_8)
        MemoryTopic(
            topic = slug,
            fileName = file.name,
            filePath = file.absolutePath,
            content = finalContent,
            updatedAt = file.lastModified(),
            sizeBytes = file.length()
        )
    }

    fun deleteTopic(context: Context, topic: String): Boolean =
        deleteTopicInDir(memoryDir(context), topic)

    fun deleteTopicInDir(dir: File, topic: String): Boolean {
        val slug = normalizeTopicName(topic)
        val file = File(dir, "$slug.md")
        return file.exists() && file.delete()
    }

    /**
     * Собирает сводку постоянной памяти для системного промпта (с ограничением по размеру).
     */
    fun buildMemoryPromptContext(topics: List<MemoryTopic>, maxChars: Int = MAX_PROMPT_CHARS): String {
        val nonEmpty = topics.filter { it.content.isNotBlank() }
        if (nonEmpty.isEmpty()) return ""
        val sb = StringBuilder()
        sb.appendLine("Постоянная память пользователя (Markdown-темы, доступны через memory_read / memory_save):")
        for (item in nonEmpty) {
            val header = "\n### ${item.fileName}\n"
            val remaining = maxChars - sb.length - header.length
            if (remaining <= 80) break
            sb.append(header)
            val body = item.content.trim()
            if (body.length <= remaining) {
                sb.appendLine(body)
            } else {
                sb.appendLine(body.take(remaining - 20).trimEnd())
                sb.appendLine("…(сокращено, читай через memory_read)")
            }
        }
        return sb.toString().trimEnd()
    }
}
