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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.runner.ide.ide.IdeTerminalEntry
import com.runner.ide.ide.IdeTerminalMode
import com.runner.ide.ui.components.RunnerIcons
import com.runner.ide.ui.components.extractLocalPreviewUrls
import com.runner.ide.ui.theme.RobotoMono
import com.runner.ide.ui.theme.RunnerShapes
import com.runner.ide.ui.theme.StatusSuccess
import com.runner.ide.util.StoragePathUtils

@Composable
internal fun IdeTerminalPanel(
    mode: IdeTerminalMode,
    entries: List<IdeTerminalEntry>,
    cwd: String,
    isRunning: Boolean,
    termuxEnabled: Boolean,
    onSelectMode: (IdeTerminalMode) -> Unit,
    onRunCommand: (String) -> Unit,
    onStopCommand: () -> Unit,
    onClear: () -> Unit,
    onFixErrorInAi: (IdeTerminalEntry) -> Unit,
    onOpenLocalhostPreview: (String) -> Unit = {}
) {
    var input by remember { mutableStateOf("") }
    val listState = rememberLazyListState()
    val quickCommands = remember { listOf("ls -la", "git status", "pwd", "clear") }
    val lastOutputLen = entries.lastOrNull()?.output?.length ?: 0

    LaunchedEffect(entries.size, lastOutputLen) {
        if (entries.isNotEmpty()) {
            val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
            val nearBottom = entries.size <= 1 || lastVisible < 0 || lastVisible >= entries.lastIndex - 1
            if (nearBottom) {
                listState.scrollToItem(entries.lastIndex)
            }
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
                val enabled = cmd == "clear" || !isRunning
                Surface(
                    enabled = enabled,
                    onClick = {
                        if (cmd == "clear") onClear() else onRunCommand(cmd)
                    },
                    shape = RunnerShapes.tiny,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = if (enabled) 1f else 0.45f),
                    border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                ) {
                    Text(
                        text = cmd,
                        fontSize = 11.sp,
                        fontFamily = RobotoMono,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (enabled) 1f else 0.45f),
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
                    val localUrls = remember(entry.output) { extractLocalPreviewUrls(entry.output) }
                    if (localUrls.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            localUrls.take(3).forEach { localUrl ->
                                Surface(
                                    onClick = { onOpenLocalhostPreview(localUrl) },
                                    shape = RunnerShapes.small,
                                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                                    border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f))
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        Icon(
                                            imageVector = RunnerIcons.Public,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                            modifier = Modifier.size(13.dp)
                                        )
                                        Text(
                                            text = "Превью ${localUrl.removePrefix("http://").removePrefix("https://")}",
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer
                                        )
                                    }
                                }
                            }
                        }
                    }
                    if (entry.isError && !entry.isStreaming) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Surface(
                            onClick = { onFixErrorInAi(entry) },
                            shape = RunnerShapes.small,
                            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.78f),
                            border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.45f))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(
                                    imageVector = RunnerIcons.BugReport,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = "Починить в AI",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onErrorContainer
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
internal fun TerminalModeSegmentedControl(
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

