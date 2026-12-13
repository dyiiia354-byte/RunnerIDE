package com.runner.ide.ui.ide

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.runner.ide.ide.IdeArtifactItem
import com.runner.ide.ide.IdeArtifactType
import com.runner.ide.ide.IdeTab
import com.runner.ide.ui.ChatMessage
import com.runner.ide.ui.MessageRole
import com.runner.ide.ui.components.RunnerIcons
import com.runner.ide.ui.theme.RunnerShapes
import com.runner.ide.ui.theme.TypeScale

@Composable
internal fun IdeAiAssistantPanel(
    activeTab: IdeTab?,
    messages: List<ChatMessage>,
    streamingText: String,
    isRunning: Boolean,
    status: String,
    promptDraft: String,
    focusRequestId: Long,
    onPromptDraftChange: (String) -> Unit,
    onSendPrompt: (String, Boolean) -> Unit,
    onStop: () -> Unit,
    onOpenFullChat: () -> Unit
) {
    var fieldValue by remember {
        mutableStateOf(TextFieldValue(promptDraft, TextRange(promptDraft.length)))
    }
    val focusRequester = remember { FocusRequester() }

    LaunchedEffect(promptDraft) {
        if (fieldValue.text != promptDraft) {
            fieldValue = TextFieldValue(
                text = promptDraft,
                selection = TextRange(promptDraft.length)
            )
        }
    }

    LaunchedEffect(focusRequestId) {
        if (focusRequestId > 0L) {
            fieldValue = TextFieldValue(
                text = promptDraft,
                selection = TextRange(promptDraft.length)
            )
            try {
                focusRequester.requestFocus()
            } catch (_: Exception) {
                // Фокус может быть временно недоступен до первого layout
            }
        }
    }

    val visibleMessages = remember(messages) {
        messages
            .filter { it.role == MessageRole.USER || it.role == MessageRole.ASSISTANT || it.role == MessageRole.SYSTEM_INFO }
            .takeLast(12)
    }
    val listState = rememberLazyListState()

    LaunchedEffect(visibleMessages.size, streamingText.length) {
        val total = visibleMessages.size + if (streamingText.isNotBlank()) 1 else 0
        if (total > 0) {
            listState.animateScrollToItem(total - 1)
        }
    }

    fun sendWithFileContext(instruction: String, clearDraft: Boolean) {
        val tab = activeTab
        val fullPrompt = if (tab != null && tab.loadError == null) {
            val snippet = tab.content.take(12_000)
            buildString {
                appendLine(instruction)
                appendLine()
                appendLine("Открытый файл в IDE: `${tab.path}` (${tab.language})")
                appendLine("```${tab.language}")
                appendLine(snippet)
                append("```")
            }
        } else {
            instruction
        }
        onSendPrompt(fullPrompt, clearDraft)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
    ) {
        // Быстрые AI-действия для активного файла
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            val actions = listOf(
                "Объяснить код" to "Объясни подробно, как работает этот файл.",
                "Найти баги" to "Проведи код-ревью этого файла: найди потенциальные баги, утечки и узкие места.",
                "Рефакторинг" to "Предложи и внеси аккуратный рефакторинг этого файла, сохранив поведение.",
                "Тесты" to "Напиши модульные тесты для этого файла."
            )
            actions.forEach { (label, instruction) ->
                Surface(
                    onClick = { if (!isRunning) sendWithFileContext(instruction, clearDraft = false) },
                    shape = RunnerShapes.small,
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                ) {
                    Text(
                        text = label,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            Surface(
                onClick = onOpenFullChat,
                shape = RunnerShapes.small,
                color = MaterialTheme.colorScheme.surfaceContainerHigh
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = RunnerIcons.OpenInNew,
                        contentDescription = null,
                        modifier = Modifier.size(12.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "Полный чат",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Последние сообщения агента и стриминг
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (visibleMessages.isEmpty() && streamingText.isBlank()) {
                item {
                    Text(
                        text = if (activeTab != null) {
                            "AI-агент видит открытый файл ${activeTab.name} и рабочую папку проекта. Выберите быстрое действие выше или напишите задачу."
                        } else {
                            "Напишите задачу AI-агенту — он может создавать, править и анализировать файлы проекта."
                        },
                        fontSize = TypeScale.caption,
                        color = MaterialTheme.colorScheme.outline,
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                }
            }

            items(visibleMessages, key = { it.id }) { msg ->
                val isUser = msg.role == MessageRole.USER
                Surface(
                    shape = RunnerShapes.small,
                    color = if (isUser) {
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                    } else {
                        MaterialTheme.colorScheme.surfaceContainer
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(8.dp)) {
                        Text(
                            text = if (isUser) "Вы" else "Runner AI",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (isUser) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = msg.content.take(900),
                            fontSize = TypeScale.caption,
                            lineHeight = 16.sp,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            if (streamingText.isNotBlank() || isRunning) {
                item(key = "streaming") {
                    Surface(
                        shape = RunnerShapes.small,
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(8.dp)) {
                            Text(
                                text = status.ifBlank { "Runner AI думает..." },
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            if (streamingText.isNotBlank()) {
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = streamingText.takeLast(900),
                                    fontSize = TypeScale.caption,
                                    lineHeight = 16.sp,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
            }
        }

        HorizontalDivider(
            thickness = 0.5.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
        )

        // Поле ввода промпта AI
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            BasicTextField(
                value = fieldValue,
                onValueChange = { next ->
                    fieldValue = next
                    if (next.text != promptDraft) {
                        onPromptDraftChange(next.text)
                    }
                },
                singleLine = false,
                maxLines = 4,
                textStyle = TextStyle(
                    fontSize = TypeScale.label,
                    color = MaterialTheme.colorScheme.onSurface
                ),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Default),
                decorationBox = { inner ->
                    Box(modifier = Modifier.fillMaxWidth()) {
                        if (fieldValue.text.isEmpty()) {
                            Text(
                                text = if (activeTab != null) {
                                    "Задача для AI по ${activeTab.name}..."
                                } else {
                                    "Задача для AI-агента..."
                                },
                                fontSize = TypeScale.caption,
                                color = MaterialTheme.colorScheme.outline
                            )
                        }
                        inner()
                    }
                },
                modifier = Modifier
                    .weight(1f)
                    .focusRequester(focusRequester)
            )

            if (isRunning) {
                IconButton(onClick = onStop, modifier = Modifier.size(28.dp)) {
                    Icon(
                        imageVector = RunnerIcons.Stop,
                        contentDescription = "Остановить AI",
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(18.dp)
                    )
                }
            } else {
                IconButton(
                    enabled = fieldValue.text.isNotBlank(),
                    onClick = {
                        sendWithFileContext(fieldValue.text.trim(), clearDraft = true)
                    },
                    modifier = Modifier.size(28.dp)
                ) {
                    Icon(
                        imageVector = RunnerIcons.ArrowUpward,
                        contentDescription = "Отправить AI",
                        tint = if (fieldValue.text.isNotBlank()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
internal fun IdeArtifactsPanel(
    artifacts: List<IdeArtifactItem>,
    onRefresh: () -> Unit,
    onOpenArtifact: (IdeArtifactItem) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Артефакты (HTML / SVG / изображения)",
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = onRefresh, modifier = Modifier.size(28.dp)) {
                Icon(
                    imageVector = RunnerIcons.Refresh,
                    contentDescription = "Обновить артефакты",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
        HorizontalDivider(
            thickness = 0.5.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
        )
        if (artifacts.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Созданные HTML, SVG и изображения из рабочей папки появятся здесь с живым превью и автообновлением.",
                    fontSize = TypeScale.caption,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(artifacts, key = { it.path }) { item ->
                    Surface(
                        onClick = { onOpenArtifact(item) },
                        shape = RunnerShapes.small,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = when (item.type) {
                                    IdeArtifactType.IMAGE -> RunnerIcons.Image
                                    else -> RunnerIcons.PlayCircle
                                },
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.name,
                                    fontSize = TypeScale.label,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${item.type.label} · ${item.relativePath}",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Text(
                                text = "Открыть",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }
        }
    }
}
