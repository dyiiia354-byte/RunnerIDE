package com.runner.ide.ui.ide

import android.util.Log
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.key
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.runner.ide.ide.IdeDeleteConfirmation
import com.runner.ide.ide.IdePendingAiSubmission
import com.runner.ide.ide.IdeQuickOpenItem
import com.runner.ide.ide.IdeWorkspaceManager
import com.runner.ide.ui.components.RunnerIcons
import com.runner.ide.ui.components.normalizeLocalPreviewUrl
import com.runner.ide.ui.theme.RobotoMono
import com.runner.ide.ui.theme.RunnerShapes
import com.runner.ide.ui.theme.TypeScale

@Composable
internal fun IdeLocalhostPreviewDialog(
    onOpenUrl: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var input by remember { mutableStateOf("http://localhost:3000") }
    var errorText by remember { mutableStateOf<String?>(null) }
    val quickPorts = remember { listOf("3000", "5173", "8000", "8080") }

    fun submit() {
        val normalized = normalizeLocalPreviewUrl(input)
        if (normalized == null) {
            errorText = "Укажите адрес вида http://localhost:3000 или http://127.0.0.1:8080"
        } else {
            errorText = null
            onOpenUrl(normalized)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Live Web Preview (localhost)") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Откройте локальный сервер разработки из Termux (поддерживаются http://localhost:... и http://127.0.0.1:...).",
                    fontSize = TypeScale.caption,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = input,
                    onValueChange = {
                        input = it
                        if (errorText != null) errorText = null
                    },
                    singleLine = true,
                    isError = errorText != null,
                    label = { Text("Локальный URL или порт") },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Go
                    ),
                    keyboardActions = KeyboardActions(onGo = { submit() }),
                    modifier = Modifier.fillMaxWidth()
                )
                if (errorText != null) {
                    Text(
                        text = errorText!!,
                        fontSize = TypeScale.caption,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    quickPorts.forEach { port ->
                        Surface(
                            onClick = {
                                input = "http://localhost:$port"
                                errorText = null
                            },
                            shape = RunnerShapes.small,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh
                        ) {
                            Text(
                                text = ":$port",
                                fontFamily = RobotoMono,
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { submit() }) {
                Text("Открыть", color = MaterialTheme.colorScheme.primary)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Отмена")
            }
        }
    )
}

@Composable
internal fun IdeUnsavedTabsBeforeAiDialog(
    submission: IdePendingAiSubmission,
    onSaveAndSend: () -> Unit,
    onSendWithoutSaving: () -> Unit,
    onDismiss: () -> Unit
) {
    val filesList = submission.dirtyTabNames.take(5).joinToString(", ") +
        if (submission.dirtyTabNames.size > 5) " и ещё ${submission.dirtyTabNames.size - 5}" else ""

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Сохранить несохранённые вкладки?") },
        text = {
            Text(
                text = "В редакторе есть несохранённые изменения ($filesList). " +
                    "Рекомендуется сохранить их перед запуском AI-правки, чтобы чекпоинт и правки агента опирались на актуальные файлы на диске.",
                fontSize = TypeScale.body
            )
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = onSendWithoutSaving) {
                    Text("Без сохранения")
                }
                TextButton(onClick = onSaveAndSend) {
                    Text("Сохранить и отправить", color = MaterialTheme.colorScheme.primary)
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Отмена")
            }
        }
    )
}

@Composable
internal fun IdeDeleteConfirmationDialog(
    confirmation: IdeDeleteConfirmation,
    onMoveToTrash: () -> Unit,
    onDeletePermanently: () -> Unit,
    onDismiss: () -> Unit
) {
    val node = confirmation.node
    if (confirmation.isHeavyDirectory) {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("Удалить тяжёлую папку «${node.name}»?") },
            text = {
                Text(
                    text = "Папка занимает более 50 МБ (обнаружено ${IdeWorkspaceManager.formatByteSize(confirmation.sizeBytes)}). " +
                        "Можно переместить её в локальную корзину с возможностью восстановления или удалить с диска навсегда.",
                    fontSize = TypeScale.body
                )
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = onMoveToTrash) {
                        Text("В корзину")
                    }
                    TextButton(onClick = onDeletePermanently) {
                        Text("Удалить навсегда", color = MaterialTheme.colorScheme.error)
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = onDismiss) {
                    Text("Отмена")
                }
            }
        )
    } else {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("Переместить «${node.name}» в корзину?") },
            text = {
                Text(
                    text = if (node.isDirectory) {
                        "Папка и всё её содержимое будут перемещены в локальную корзину — их можно будет восстановить."
                    } else {
                        "Файл будет перемещён в локальную корзину — его можно будет восстановить."
                    },
                    fontSize = TypeScale.body
                )
            },
            confirmButton = {
                TextButton(onClick = onMoveToTrash) {
                    Text("В корзину", color = MaterialTheme.colorScheme.primary)
                }
            },
            dismissButton = {
                TextButton(onClick = onDismiss) {
                    Text("Отмена")
                }
            }
        )
    }
}
@Composable
internal fun IdeQuickOpenDialog(
    query: String,
    results: List<IdeQuickOpenItem>,
    onQueryChange: (String) -> Unit,
    onSelectItem: (IdeQuickOpenItem) -> Unit,
    onDismiss: () -> Unit
) {
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        try {
            focusRequester.requestFocus()
        } catch (e: Exception) {
            // Поле поиска могло быть закрыто до завершения композиции
            Log.d("IdeScreen", "Не удалось запросить фокус для поля поиска", e)
        }
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RunnerShapes.large,
            color = MaterialTheme.colorScheme.surfaceContainer,
            tonalElevation = 6.dp,
            border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
            modifier = Modifier
                .fillMaxWidth()
                .height(420.dp)
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = RunnerIcons.Search,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    OutlinedTextField(
                        value = query,
                        onValueChange = onQueryChange,
                        singleLine = true,
                        placeholder = { Text("Перейти к файлу (Ctrl+P)...") },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                        keyboardActions = KeyboardActions(
                            onGo = {
                                results.firstOrNull()?.let(onSelectItem)
                            }
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .focusRequester(focusRequester)
                    )
                    IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
                        Icon(
                            imageVector = RunnerIcons.Close,
                            contentDescription = "Закрыть",
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                )

                if (results.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(16.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (query.isBlank()) "Файлы проекта не найдены" else "Ничего не найдено по запросу «$query»",
                            fontSize = TypeScale.caption,
                            color = MaterialTheme.colorScheme.outline
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                    ) {
                        items(results, key = { it.filePath }) { item ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onSelectItem(item) }
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                FileTypeBadge(fileName = item.fileName)
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.fileName,
                                        fontSize = TypeScale.caption,
                                        fontWeight = FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (item.relativePath != item.fileName) {
                                        Text(
                                            text = item.relativePath,
                                            fontFamily = RobotoMono,
                                            fontSize = 10.sp,
                                            color = MaterialTheme.colorScheme.outline,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
