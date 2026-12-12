package com.runner.ide.ui

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.runner.ide.data.MemoryStore
import com.runner.ide.data.MemoryTopic
import com.runner.ide.ui.components.RunnerIcons
import com.runner.ide.ui.theme.RunnerShapes
import com.runner.ide.ui.theme.TypeScale

/**
 * Экран просмотра и редактирования постоянной памяти агента по темам (`preferences.md`, `projects.md`, `environment.md`).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MemoryScreen(viewModel: MainViewModel) {
    val topics by viewModel.memoryTopics.collectAsState()
    val context = LocalContext.current

    var showEditor by remember { mutableStateOf(false) }
    var editingTopic by remember { mutableStateOf<MemoryTopic?>(null) }
    var presetTopicName by remember { mutableStateOf("") }
    var deleteTarget by remember { mutableStateOf<MemoryTopic?>(null) }

    LaunchedEffect(Unit) {
        viewModel.refreshMemoryTopics()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = "Постоянная память по темам (Markdown-файлы поверх RUNNER.md). Агент читает её между чатами и обновляет через memory_save / memory_read.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = TypeScale.label,
            lineHeight = 18.sp
        )

        OutlinedButton(
            onClick = {
                editingTopic = null
                presetTopicName = ""
                showEditor = true
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(RunnerIcons.Add, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text("Добавить тему памяти")
        }

        // Быстрые заготовки для базовых тем, если их ещё нет
        val existingNames = remember(topics) { topics.map { it.topic.lowercase() }.toSet() }
        val missingPresets = MemoryStore.DEFAULT_TOPICS.filter { it !in existingNames }
        if (missingPresets.isNotEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                missingPresets.forEach { preset ->
                    SuggestionChip(
                        onClick = {
                            editingTopic = null
                            presetTopicName = preset
                            showEditor = true
                        },
                        label = { Text("+ $preset.md", fontSize = TypeScale.caption) }
                    )
                }
            }
        }

        if (topics.isEmpty()) {
            Surface(
                shape = RunnerShapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(0.7.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        imageVector = RunnerIcons.Article,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.outline,
                        modifier = Modifier.size(26.dp)
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Память пока пуста",
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = TypeScale.label,
                        fontWeight = FontWeight.Medium
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Создайте preferences.md, projects.md или попросите агента запомнить ваши привычки.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = TypeScale.caption,
                        lineHeight = 16.sp
                    )
                }
            }
        } else {
            topics.forEach { item ->
                Surface(
                    shape = RunnerShapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(0.7.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = RunnerIcons.Article,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(17.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = item.fileName,
                                color = MaterialTheme.colorScheme.onSurface,
                                fontSize = TypeScale.body,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = FontFamily.Monospace,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                onClick = {
                                    editingTopic = item
                                    presetTopicName = item.topic
                                    showEditor = true
                                },
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(
                                    imageVector = RunnerIcons.Edit,
                                    contentDescription = "Редактировать",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(17.dp)
                                )
                            }
                            IconButton(
                                onClick = { deleteTarget = item },
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(
                                    imageVector = RunnerIcons.Delete,
                                    contentDescription = "Удалить",
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(17.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = item.content.trim(),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = TypeScale.caption,
                            lineHeight = 16.sp,
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))
    }

    if (showEditor) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        var topicName by remember(editingTopic, presetTopicName) {
            mutableStateOf(editingTopic?.topic ?: presetTopicName)
        }
        var content by remember(editingTopic) {
            mutableStateOf(editingTopic?.content.orEmpty())
        }

        ModalBottomSheet(
            onDismissRequest = {
                showEditor = false
                editingTopic = null
            },
            sheetState = sheetState
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .imePadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = if (editingTopic == null) "Новая тема памяти" else "Редактировать ${editingTopic!!.fileName}",
                    fontSize = TypeScale.title,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )

                OutlinedTextField(
                    value = topicName,
                    onValueChange = { topicName = it },
                    enabled = editingTopic == null,
                    label = { Text("Тема (имя файла .md)") },
                    placeholder = { Text("preferences, projects, environment") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = content,
                    onValueChange = { content = it },
                    label = { Text("Содержимое (Markdown)") },
                    placeholder = { Text("- Предпочитаю Kotlin и Compose\n- Сборка через Termux") },
                    minLines = 6,
                    maxLines = 14,
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = {
                        showEditor = false
                        editingTopic = null
                    }) {
                        Text("Отмена")
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        onClick = {
                            val res = viewModel.saveMemoryTopic(topicName, content)
                            res.onSuccess {
                                Toast.makeText(context, "Память сохранена", Toast.LENGTH_SHORT).show()
                                showEditor = false
                                editingTopic = null
                            }.onFailure { err ->
                                Toast.makeText(
                                    context,
                                    err.message ?: "Не удалось сохранить память",
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                        },
                        enabled = topicName.isNotBlank() && content.isNotBlank()
                    ) {
                        Text("Сохранить")
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
            }
        }
    }

    deleteTarget?.let { item ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Удалить тему памяти?") },
            text = { Text("Файл ${item.fileName} будет удалён без возможности восстановления.") },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.deleteMemoryTopic(item.topic)
                    deleteTarget = null
                    Toast.makeText(context, "Тема удалена", Toast.LENGTH_SHORT).show()
                }) {
                    Text("Удалить", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) {
                    Text("Отмена")
                }
            }
        )
    }
}
