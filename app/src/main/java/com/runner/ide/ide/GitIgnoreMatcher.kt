package com.runner.ide.ide

import java.io.File

/**
 * Парсер и матчер правил `.gitignore` без внешних зависимостей.
 *
 * Поддерживает:
 * - комментарии (`#`) и экранирование (`\#`, `\!`);
 * - отрицания (`!pattern`);
 * - директории (`dir/`);
 * - привязку к корню `.gitignore` (`/pattern`, `a/b`);
 * - маски `*`, `**`, `?`, классы символов `[...]`;
 * - вложенные `.gitignore` в подкаталогах проекта.
 */
class GitIgnoreMatcher private constructor(
    private val rules: List<Rule>
) {
    internal data class Rule(
        val baseDirRelative: String,
        val rawPattern: String,
        val negated: Boolean,
        val dirOnly: Boolean,
        val anchored: Boolean,
        val regex: Regex
    )

    fun isIgnored(relativePath: String, isDirectory: Boolean): Boolean {
        val normPath = normalizeRelativePath(relativePath)
        if (normPath.isEmpty()) return false

        val segments = normPath.split('/')
        if (segments.any { it == ".git" || it == ".runner-trash" }) return true

        // Если любая родительская директория пути игнорируется, вложенный элемент тоже игнорируется
        if (segments.size > 1) {
            val prefixBuilder = StringBuilder()
            for (i in 0 until segments.lastIndex) {
                if (i > 0) prefixBuilder.append('/')
                prefixBuilder.append(segments[i])
                if (evaluatePath(prefixBuilder.toString(), isDirectory = true)) {
                    return true
                }
            }
        }

        return evaluatePath(normPath, isDirectory = isDirectory)
    }

    private fun evaluatePath(normPath: String, isDirectory: Boolean): Boolean {
        val fileName = normPath.substringAfterLast('/')
        var ignored = false
        for (rule in rules) {
            if (rule.dirOnly && !isDirectory) continue
            if (matchesRule(rule, normPath, fileName)) {
                ignored = !rule.negated
            }
        }
        return ignored
    }

    private fun matchesRule(rule: Rule, normPath: String, fileName: String): Boolean {
        val scopedPath = if (rule.baseDirRelative.isEmpty()) {
            normPath
        } else {
            val prefix = rule.baseDirRelative + "/"
            if (!normPath.startsWith(prefix)) return false
            normPath.removePrefix(prefix)
        }
        if (scopedPath.isEmpty()) return false

        return if (rule.anchored) {
            rule.regex.matches(scopedPath)
        } else {
            rule.regex.matches(fileName) || rule.regex.matches(scopedPath)
        }
    }

    fun childMatcher(dirRelativePath: String, gitIgnoreFile: File): GitIgnoreMatcher {
        if (!gitIgnoreFile.exists() || !gitIgnoreFile.isFile) return this
        val parsed = parseFile(gitIgnoreFile, normalizeRelativePath(dirRelativePath))
        if (parsed.isEmpty()) return this
        return GitIgnoreMatcher(rules + parsed)
    }

    companion object {
        private val DEFAULT_IGNORE_PATTERNS = listOf(
            ".git/",
            ".runner-trash/"
        )

        fun empty(): GitIgnoreMatcher = GitIgnoreMatcher(emptyList())

        fun fromRoot(rootDir: File): GitIgnoreMatcher {
            val baseRules = DEFAULT_IGNORE_PATTERNS.mapNotNull { parsePattern(it, "") }
            val rootIgnore = File(rootDir, ".gitignore")
            val rootRules = if (rootIgnore.exists() && rootIgnore.isFile) {
                parseFile(rootIgnore, "")
            } else {
                emptyList()
            }
            return GitIgnoreMatcher(baseRules + rootRules)
        }

        fun fromPatterns(patterns: List<String>, baseDirRelative: String = ""): GitIgnoreMatcher {
            val normBase = normalizeRelativePath(baseDirRelative)
            val parsed = patterns.mapNotNull { parsePattern(it, normBase) }
            return GitIgnoreMatcher(parsed)
        }

        internal fun parseFile(file: File, baseDirRelative: String): List<Rule> {
            return try {
                file.readLines(Charsets.UTF_8).mapNotNull { line ->
                    parsePattern(line, baseDirRelative)
                }
            } catch (_: Exception) {
                emptyList()
            }
        }

        internal fun parsePattern(rawLine: String, baseDirRelative: String): Rule? {
            var line = rawLine.trimEnd('\r')
            if (line.isBlank()) return null

            // Убираем неэкранированные хвостовые пробелы
            while (line.endsWith(" ") && !line.endsWith("\\ ")) {
                line = line.dropLast(1)
            }
            if (line.isEmpty()) return null
            if (line.startsWith("#")) return null

            var negated = false
            if (line.startsWith("!")) {
                negated = true
                line = line.drop(1)
            } else if (line.startsWith("\\#") || line.startsWith("\\!")) {
                line = line.drop(1)
            }
            if (line.isEmpty()) return null

            val dirOnly = line.endsWith("/")
            if (dirOnly) {
                line = line.dropLast(1)
            }
            if (line.isEmpty()) return null

            val leadingSlash = line.startsWith("/")
            if (leadingSlash) {
                line = line.drop(1)
            }
            if (line.isEmpty()) return null

            val anchored = leadingSlash || line.contains('/')
            val regex = globToRegex(line)
            return Rule(
                baseDirRelative = baseDirRelative,
                rawPattern = rawLine,
                negated = negated,
                dirOnly = dirOnly,
                anchored = anchored,
                regex = regex
            )
        }

        internal fun globToRegex(pattern: String): Regex {
            val sb = StringBuilder("^")
            var i = 0
            while (i < pattern.length) {
                val c = pattern[i]
                when {
                    c == '\\' && i + 1 < pattern.length -> {
                        sb.append(Regex.escape(pattern[i + 1].toString()))
                        i += 2
                    }
                    c == '*' -> {
                        if (i + 1 < pattern.length && pattern[i + 1] == '*') {
                            val afterDouble = i + 2
                            if (afterDouble < pattern.length && pattern[afterDouble] == '/') {
                                // `**/` сопоставляет ноль или более директорий
                                sb.append("(?:.*/)?")
                                i += 3
                            } else {
                                sb.append(".*")
                                i += 2
                            }
                        } else {
                            sb.append("[^/]*")
                            i++
                        }
                    }
                    c == '?' -> {
                        sb.append("[^/]")
                        i++
                    }
                    c == '[' -> {
                        val close = pattern.indexOf(']', startIndex = i + 1)
                        if (close > i + 1) {
                            val inside = pattern.substring(i + 1, close)
                            val body = if (inside.startsWith("!")) "^" + inside.drop(1) else inside
                            sb.append('[').append(body).append(']')
                            i = close + 1
                        } else {
                            sb.append("\\[")
                            i++
                        }
                    }
                    else -> {
                        sb.append(Regex.escape(c.toString()))
                        i++
                    }
                }
            }
            sb.append("$")
            return try {
                Regex(sb.toString())
            } catch (_: Exception) {
                Regex("^" + Regex.escape(pattern) + "$")
            }
        }

        private fun normalizeRelativePath(path: String): String =
            path.replace('\\', '/').trim('/')
    }
}
