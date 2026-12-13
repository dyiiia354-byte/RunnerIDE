package com.runner.ide.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.text.*

sealed class MarkdownElement {
    data class Header(val level: Int, val content: String) : MarkdownElement()
    data class CodeBlock(val language: String, val code: String) : MarkdownElement()
    data class MathBlock(val latex: String) : MarkdownElement()
    data class Table(
        val headers: List<String>,
        val rows: List<List<String>>,
        val alignments: List<TableAlignment> = emptyList()
    ) : MarkdownElement()
    data class ListBlock(val items: List<MarkdownElement>) : MarkdownElement()
    data class BulletItem(
        val text: String,
        val indentLevel: Int = 0,
        val checked: Boolean? = null
    ) : MarkdownElement()
    data class NumberedItem(
        val number: String,
        val text: String,
        val indentLevel: Int = 0
    ) : MarkdownElement()
    data class Blockquote(val text: String) : MarkdownElement()
    data object HorizontalRule : MarkdownElement()
    data class Paragraph(val text: String) : MarkdownElement()

    /**
     * Отдельная ссылка в тексте. Модель часто выдаёт голые URL строками:
     * длинная ссылка ломает вёрстку и не нажимается. Такая строка
     * превращается в скруглённую карточку и открывается в браузере.
     */
    data class LinkCard(
        val url: String,
        val title: String? = null,
        val isImage: Boolean = false
    ) : MarkdownElement()
}

enum class TableAlignment {
    START, CENTER, END
}

internal sealed interface InlineSegment {
    data class Plain(val value: String) : InlineSegment
    data class Code(val value: String) : InlineSegment
}

