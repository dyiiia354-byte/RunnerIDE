package com.runner.ide.ui.ide

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.runner.ide.ide.IdeBottomPanel
import com.runner.ide.ide.IdeSearchResult
import com.runner.ide.ide.IdeTab
import com.runner.ide.ide.IdeTerminalEntry
import com.runner.ide.ide.IdeTerminalMode
import com.runner.ide.ide.IdeWorkspaceManager
import com.runner.ide.ui.ChatMessage
import com.runner.ide.ui.MessageRole
import com.runner.ide.ui.components.RunnerIcons
import com.runner.ide.ui.components.highlightCodeSyntax
import com.runner.ide.ui.theme.RobotoMono
import com.runner.ide.ui.theme.RunnerShapes
import com.runner.ide.ui.theme.StatusSuccess
import com.runner.ide.ui.theme.TypeScale
import com.runner.ide.util.StoragePathUtils

/**
 * Нижняя док-панель IDE: Терминал, AI Ассистент, Поиск по проекту и Diff.
 */
@Composable
fun IdeBottomDock(
    activePanel: IdeBottomPanel,
    terminalMode: IdeTerminalMode,
    terminalEntries: List<IdeTerminalEntry>,
    terminalCwd: String,
    isRunningCommand: Boolean,
    termuxEnabled: Boolean,
    searchQuery: String,
    searchResults: List<IdeSearchResult>,
    isSearching: Boolean,
    openTabs: List<IdeTab>,
    activeTab: IdeTab?,
    aiMessages: List<ChatMessage>,
    aiStreamingText: String,
    isAiRunning: Boolean,
    aiStatus: String,
    onSelectPanel: (IdeBottomPanel) -> Unit,
    onSelectTerminalMode: (IdeTerminalMode) -> Unit,
    onRunCommand: (String) -> Unit,
    onStopCommand: () -> Unit,
    onClearTerminal: () -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onOpenSearchResult: (IdeSearchResult) -> Unit,
    onSaveTab: (String) -> Unit,
    onRevertTab: (String) -> Unit,
    onSendAiPrompt: (String) -> Unit,
    onStopAi: () -> Unit,
    onOpenFullChat: () -> Unit,
    modifier: Modifier = Modifier
) {
    val dirtyCount = remember(openTabs) { openTabs.count { it.isDirty } }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        HorizontalDivider(
            thickness = 1.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
        )

        // Заголовок вкладок нижней панели
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            BottomPanelTab(
                label = "Терминал",
                selected = activePanel == IdeBottomPanel.TERMINAL,
                badge = if (isRunningCommand) "…" else null,
                onClick = { onSelectPanel(IdeBottomPanel.TERMINAL) }
            )
            BottomPanelTab(
                label = "AI",
                selected = activePanel == IdeBottomPanel.AI_ASSISTANT,
                badge = if (isAiRunning) "…" else null,
                onClick = { onSelectPanel(IdeBottomPanel.AI_ASSISTANT) }
            )
            BottomPanelTab(
                label = "Поиск",
                selected = activePanel == IdeBottomPanel.SEARCH,
                badge = if (searchResults.isNotEmpty()) searchResults.size.toString() else null,
                onClick = { onSelectPanel(IdeBottomPanel.SEARCH) }
            )
            BottomPanelTab(
                label = "Diff",
                selected = activePanel == IdeBottomPanel.DIFF,
                badge = if (dirtyCount > 0) dirtyCount.toString() else null,
                onClick = { onSelectPanel(IdeBottomPanel.DIFF) }
            )

            Spacer(modifier = Modifier.weight(1f))

            if (activePanel != IdeBottomPanel.NONE) {
                IconButton(
                    onClick = { onSelectPanel(activePanel) },
                    modifier = Modifier.size(28.dp)
                ) {
                    Icon(
                        imageVector = RunnerIcons.KeyboardArrowDown,
                        contentDescription = "Свернуть панель",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        if (activePanel != IdeBottomPanel.NONE) {
            HorizontalDivider(
                thickness = 0.5.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(250.dp)
            ) {
                when (activePanel) {
                    IdeBottomPanel.TERMINAL -> IdeTerminalPanel(
                        mode = terminalMode,
                        entries = terminalEntries,
                        cwd = terminalCwd,
                        isRunning = isRunningCommand,
                        termuxEnabled = termuxEnabled,
                        onSelectMode = onSelectTerminalMode,
                        onRunCommand = onRunCommand,
                        onStopCommand = onStopCommand,
                        onClear = onClearTerminal
                    )
                    IdeBottomPanel.AI_ASSISTANT -> IdeAiAssistantPanel(
                        activeTab = activeTab,
                        messages = aiMessages,
                        streamingText = aiStreamingText,
                        isRunning = isAiRunning,
                        status = aiStatus,
                        onSendPrompt = onSendAiPrompt,
                        onStop = onStopAi,
                        onOpenFullChat = onOpenFullChat
                    )
                    IdeBottomPanel.SEARCH -> IdeProjectSearchPanel(
                        query = searchQuery,
                        results = searchResults,
                        isSearching = isSearching,
                        onQueryChange = onSearchQueryChange,
                        onOpenResult = onOpenSearchResult
                    )
                    IdeBottomPanel.DIFF -> IdeDiffPanel(
                        dirtyTabs = openTabs.filter { it.isDirty },
                        onSaveTab = onSaveTab,
                        onRevertTab = onRevertTab
                    )
                    IdeBottomPanel.NONE -> Unit
                }
            }
        }
    }
}

@Composable
private fun BottomPanelTab(
    label: String,
    selected: Boolean,
    badge: String?,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RunnerShapes.small,
        color = if (selected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f)
        } else {
            Color.Transparent
        }
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Text(
                text = label,
                fontSize = TypeScale.caption,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = if (selected) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
            )
            if (!badge.isNullOrBlank()) {
                Surface(
                    shape = RunnerShapes.pill,
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
                ) {
                    Text(
                        text = badge,
                        fontSize = 10.sp,
                        fontFamily = RobotoMono,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun IdeTerminalPanel(
    mode: IdeTerminalMode,
    entries: List<IdeTerminalEntry>,
    cwd: String,
    isRunning: Boolean,
    termuxEnabled: Boolean,
    onSelectMode: (IdeTerminalMode) -> Unit,
    onRunCommand: (String) -> Unit,
    onStopCommand: () -> Unit,
    onClear: () -> Unit
) {
    var input by remember { mutableStateOf("") }
    val listState = rememberLazyListState()
    val quickCommands = remember { listOf("ls -la", "git status", "pwd", "clear") }
    val lastOutputLen = entries.lastOrNull()?.output?.length ?: 0

    LaunchedEffect(entries.size, lastOutputLen) {
        if (entries.isNotEmpty()) {
            listState.scrollToItem(entries.lastIndex)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
    ) {
        // Переключатель режима (Авто | sh | Termux) и быстрые команды
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            TerminalModeSegmentedControl(
                selectedMode = mode,
                termuxEnabled = termuxEnabled,
                onSelectMode = onSelectMode
            )

            quickCommands.forEach { cmd ->
                Surface(
                    onClick = {
                        if (cmd == "clear") onClear() else onRunCommand(cmd)
                    },
                    shape = RunnerShapes.tiny,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                ) {
                    Text(
                        text = cmd,
                        fontSize = 11.sp,
                        fontFamily = RobotoMono,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                    )
                }
            }
        }

        // Лента вывода терминала
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 10.dp)
        ) {
            if (entries.isEmpty()) {
                item {
                    Text(
                        text = "Встроенный терминал Runner IDE · ${StoragePathUtils.getFolderDisplayName(cwd)}\nРежим: ${mode.label}. Введите команду ниже или нажмите ▶ в редакторе.",
                        fontFamily = RobotoMono,
                        fontSize = 11.sp,
                        lineHeight = 16.sp,
                        color = MaterialTheme.colorScheme.outline,
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                }
            }
            items(entries, key = { it.id }) { entry ->
                Column(modifier = Modifier.padding(vertical = 4.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "$ ${entry.command}",
                            fontFamily = RobotoMono,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Surface(
                            shape = RunnerShapes.tiny,
                            color = if (entry.usedTermux) {
                                StatusSuccess.copy(alpha = 0.14f)
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHigh
                            }
                        ) {
                            Text(
                                text = if (entry.usedTermux) "Termux" else "sh",
                                fontFamily = RobotoMono,
                                fontSize = 9.sp,
                                color = if (entry.usedTermux) StatusSuccess else MaterialTheme.colorScheme.outline,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                            )
                        }
                    }
                    if (entry.output.isNotEmpty() || !entry.isStreaming) {
                        Text(
                            text = entry.output,
                            fontFamily = RobotoMono,
                            fontSize = 11.sp,
                            lineHeight = 15.sp,
                            color = if (entry.isError) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            }
                        )
                    }
                }
            }
        }

        HorizontalDivider(
            thickness = 0.5.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
        )

        // Строка ввода команды
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "${StoragePathUtils.getFolderDisplayName(cwd)} $",
                fontFamily = RobotoMono,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1
            )
            BasicTextField(
                value = input,
                onValueChange = { input = it },
                singleLine = true,
                textStyle = TextStyle(
                    fontFamily = RobotoMono,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurface
                ),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(
                    onSend = {
                        if (input.isNotBlank() && !isRunning) {
                            onRunCommand(input)
                            input = ""
                        }
                    }
                ),
                decorationBox = { inner ->
                    Box(modifier = Modifier.fillMaxWidth()) {
                        if (input.isEmpty()) {
                            Text(
                                text = "Команда (python3, git, ls, sh...)",
                                fontFamily = RobotoMono,
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.outline
                            )
                        }
                        inner()
                    }
                },
                modifier = Modifier.weight(1f)
            )

            if (isRunning) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    CircularProgressIndicator(
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(14.dp)
                    )
                    IconButton(
                        onClick = onStopCommand,
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(
                            imageVector = RunnerIcons.Stop,
                            contentDescription = "Остановить процесс",
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            } else {
                IconButton(
                    enabled = input.isNotBlank(),
                    onClick = {
                        onRunCommand(input)
                        input = ""
                    },
                    modifier = Modifier.size(28.dp)
                ) {
                    Icon(
                        imageVector = RunnerIcons.PlayArrow,
                        contentDescription = "Выполнить",
                        tint = if (input.isNotBlank()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun TerminalModeSegmentedControl(
    selectedMode: IdeTerminalMode,
    termuxEnabled: Boolean,
    onSelectMode: (IdeTerminalMode) -> Unit
) {
    Surface(
        shape = RunnerShapes.small,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
    ) {
        Row(
            modifier = Modifier.padding(2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            IdeTerminalMode.entries.forEach { option ->
                val selected = option == selectedMode
                val isTermuxAccent = option == IdeTerminalMode.TERMUX && termuxEnabled
                val bg = when {
                    selected && isTermuxAccent -> StatusSuccess.copy(alpha = 0.22f)
                    selected -> MaterialTheme.colorScheme.primaryContainer
                    else -> Color.Transparent
                }
                val fg = when {
                    selected && isTermuxAccent -> StatusSuccess
                    selected -> MaterialTheme.colorScheme.onPrimaryContainer
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                }
                Surface(
                    onClick = { onSelectMode(option) },
                    shape = RunnerShapes.tiny,
                    color = bg
                ) {
                    Text(
                        text = option.label,
                        fontSize = 10.sp,
                        fontFamily = RobotoMono,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        color = fg,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun IdeAiAssistantPanel(
    activeTab: IdeTab?,
    messages: List<ChatMessage>,
    streamingText: String,
    isRunning: Boolean,
    status: String,
    onSendPrompt: (String) -> Unit,
    onStop: () -> Unit,
    onOpenFullChat: () -> Unit
) {
    var prompt by remember { mutableStateOf("") }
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

    fun sendWithFileContext(instruction: String) {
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
        onSendPrompt(fullPrompt)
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
                    onClick = { if (!isRunning) sendWithFileContext(instruction) },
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
                value = prompt,
                onValueChange = { prompt = it },
                singleLine = true,
                textStyle = TextStyle(
                    fontSize = TypeScale.label,
                    color = MaterialTheme.colorScheme.onSurface
                ),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(
                    onSend = {
                        if (prompt.isNotBlank() && !isRunning) {
                            sendWithFileContext(prompt.trim())
                            prompt = ""
                        }
                    }
                ),
                decorationBox = { inner ->
                    Box(modifier = Modifier.fillMaxWidth()) {
                        if (prompt.isEmpty()) {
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
                modifier = Modifier.weight(1f)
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
                    enabled = prompt.isNotBlank(),
                    onClick = {
                        sendWithFileContext(prompt.trim())
                        prompt = ""
                    },
                    modifier = Modifier.size(28.dp)
                ) {
                    Icon(
                        imageVector = RunnerIcons.ArrowUpward,
                        contentDescription = "Отправить AI",
                        tint = if (prompt.isNotBlank()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun IdeProjectSearchPanel(
    query: String,
    results: List<IdeSearchResult>,
    isSearching: Boolean,
    onQueryChange: (String) -> Unit,
    onOpenResult: (IdeSearchResult) -> Unit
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
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = RunnerIcons.Search,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.outline,
                modifier = Modifier.size(16.dp)
            )
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                singleLine = true,
                textStyle = TextStyle(
                    fontFamily = RobotoMono,
                    fontSize = TypeScale.label,
                    color = MaterialTheme.colorScheme.onSurface
                ),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                decorationBox = { inner ->
                    Box(modifier = Modifier.fillMaxWidth()) {
                        if (query.isEmpty()) {
                            Text(
                                text = "Поиск текста по всему проекту (от 2 символов)...",
                                fontSize = TypeScale.caption,
                                color = MaterialTheme.colorScheme.outline
                            )
                        }
                        inner()
                    }
                },
                modifier = Modifier.weight(1f)
            )
            if (isSearching) {
                CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
            } else if (query.isNotEmpty()) {
                IconButton(onClick = { onQueryChange("") }, modifier = Modifier.size(24.dp)) {
                    Icon(RunnerIcons.Close, contentDescription = "Очистить", modifier = Modifier.size(14.dp))
                }
            }
        }

        HorizontalDivider(
            thickness = 0.5.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
        )

        if (results.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (query.trim().length < 2) {
                        "Введите запрос для поиска по файлам проекта"
                    } else if (isSearching) {
                        "Ищу совпадения..."
                    } else {
                        "Ничего не найдено"
                    },
                    fontSize = TypeScale.caption,
                    color = MaterialTheme.colorScheme.outline
                )
            }
        } else {
            LazyColumn(modifier = Modifier.fillMaxSize()) {
                items(results, key = { "${it.filePath}:${it.lineNumber}:${it.matchStart}" }) { item ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenResult(item) }
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = item.relativePath,
                                fontSize = TypeScale.micro,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            Text(
                                text = ":${item.lineNumber}",
                                fontFamily = RobotoMono,
                                fontSize = TypeScale.micro,
                                color = MaterialTheme.colorScheme.outline
                            )
                        }
                        Text(
                            text = item.lineText,
                            fontFamily = RobotoMono,
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    HorizontalDivider(
                        thickness = 0.5.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f)
                    )
                }
            }
        }
    }
}

@Composable
private fun IdeDiffPanel(
    dirtyTabs: List<IdeTab>,
    onSaveTab: (String) -> Unit,
    onRevertTab: (String) -> Unit
) {
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f

    if (dirtyTabs.isEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.surfaceContainerLowest),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "Нет несохранённых изменений в открытых файлах",
                fontSize = TypeScale.caption,
                color = MaterialTheme.colorScheme.outline
            )
        }
        return
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(dirtyTabs, key = { it.path }) { tab ->
            val diffText = remember(tab.savedContent, tab.content, tab.name) {
                IdeWorkspaceManager.computeSimpleDiff(tab.savedContent, tab.content, tab.name)
            }
            val highlightedDiff = remember(diffText, isDark) {
                highlightCodeSyntax(diffText, language = "diff", isDarkTheme = isDark)
            }

            Surface(
                shape = RunnerShapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(10.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = tab.name,
                            fontSize = TypeScale.label,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                        Surface(
                            onClick = { onRevertTab(tab.path) },
                            shape = RunnerShapes.small,
                            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f)
                        ) {
                            Text(
                                text = "Откатить",
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                        Surface(
                            onClick = { onSaveTab(tab.path) },
                            shape = RunnerShapes.small,
                            color = MaterialTheme.colorScheme.primaryContainer
                        ) {
                            Text(
                                text = "Сохранить",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .verticalScroll(rememberScrollState())
                    ) {
                        Text(
                            text = highlightedDiff,
                            fontFamily = RobotoMono,
                            fontSize = 11.sp,
                            lineHeight = 15.sp
                        )
                    }
                }
            }
        }
    }
}
