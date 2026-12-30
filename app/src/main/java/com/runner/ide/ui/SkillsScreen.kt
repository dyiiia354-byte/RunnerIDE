package com.runner.ide.ui

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import com.runner.ide.data.SkillEntry
import com.runner.ide.data.SkillScope
import com.runner.ide.ui.components.RunnerIcons
import com.runner.ide.ui.theme.RunnerShapes
import com.runner.ide.ui.theme.TypeScale

/**
 * Экран управления скиллами в формате `SKILL.md` (совместимость с Claude Code / OpenCode).
 *
 * Позволяет просматривать глобальные и проектные скиллы, включать/выключать их,
 * импортировать `.md` или `.zip` архивы и создавать новые скиллы.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SkillsScreen(viewModel: MainViewModel) {
    val skills by viewModel.skills.collectAsState()
    val settings by viewModel.settings.collectAsState()
    val context = LocalContext.current

    var showEditor by remember { mutableStateOf(false) }
    var editingSkill by remember { mutableStateOf<SkillEntry?>(null) }
    var deleteTarget by remember { mutableStateOf<SkillEntry?>(null) }

    LaunchedEffect(Unit) {
        viewModel.refreshSkills()
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            val result = viewModel.importSkillFromUri(uri)
            result.onSuccess { count ->
                Toast.makeText(
                    context,
                    if (count == 1) "Скилл импортирован" else "Импортировано скиллов: $count",
                    Toast.LENGTH_SHORT
                ).show()
            }.onFailure { err ->
                Toast.makeText(
                    context,
                    err.message ?: "Не удалось импортировать скилл",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = "Скиллы в формате SKILL.md (совместимы с Claude / OpenCode). Вызываются через «/» в чате или загружаются агентом автоматически через use_skill.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = TypeScale.label,
            lineHeight = 18.sp
        )
        Text(
            text = "Локальные скиллы читаются из .runner/skills, .claude/skills и .opencode/skills внутри рабочей папки.",
            color = MaterialTheme.colorScheme.outline,
            fontSize = TypeScale.caption,
            lineHeight = 16.sp
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = {
                    editingSkill = null
                    showEditor = true
                },
                modifier = Modifier.weight(1f)
            ) {
                Icon(RunnerIcons.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Новый скилл", maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            OutlinedButton(
                onClick = {
                    importLauncher.launch(
                        arrayOf("text/markdown", "text/plain", "application/zip", "application/octet-stream", "*/*")
                    )
                },
                modifier = Modifier.weight(1f)
            ) {
                Icon(RunnerIcons.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Импорт .md/.zip", maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }

        if (skills.isEmpty()) {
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
                        imageVector = RunnerIcons.Lightbulb,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.outline,
                        modifier = Modifier.size(26.dp)
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Скиллы ещё не добавлены",
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = TypeScale.label,
                        fontWeight = FontWeight.Medium
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Импортируйте готовый SKILL.md / ZIP или создайте свой — агент также может создавать скиллы сам.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = TypeScale.caption,
                        lineHeight = 16.sp
                    )
                }
            }
        } else {
            skills.forEach { skill ->
                SkillCard(
                    skill = skill,
                    onToggle = { enabled -> viewModel.setSkillEnabled(skill.id, enabled) },
                    onEdit = {
                        editingSkill = skill
                        showEditor = true
                    },
                    onDelete = { deleteTarget = skill }
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        SkillsCatalogSection(
            installedSkills = skills,
            onInstallAndEnable = { preset ->
                val res = viewModel.saveSkill(
                    name = preset.idName,
                    description = preset.description,
                    body = preset.body,
                    scope = SkillScope.GLOBAL
                )
                res.onSuccess {
                    Toast.makeText(context, "Скилл «${preset.title}» включён", Toast.LENGTH_SHORT).show()
                }.onFailure { err ->
                    Toast.makeText(context, err.message ?: "Не удалось сохранить скилл", Toast.LENGTH_SHORT).show()
                }
            },
            onToggleInstalled = { skillId, enabled ->
                viewModel.setSkillEnabled(skillId, enabled)
            }
        )

        Spacer(modifier = Modifier.height(14.dp))
    }

    if (showEditor) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        var name by remember(editingSkill) { mutableStateOf(editingSkill?.name.orEmpty()) }
        var description by remember(editingSkill) { mutableStateOf(editingSkill?.description.orEmpty()) }
        var body by remember(editingSkill) { mutableStateOf(editingSkill?.body.orEmpty()) }
        var scope by remember(editingSkill) {
            mutableStateOf(editingSkill?.scope ?: SkillScope.GLOBAL)
        }
        val hasWorkspace = settings.defaultWorkingDir.isNotBlank()

        ModalBottomSheet(
            onDismissRequest = {
                showEditor = false
                editingSkill = null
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
                    text = if (editingSkill == null) "Новый скилл (SKILL.md)" else "Редактировать скилл",
                    fontSize = TypeScale.title,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = scope == SkillScope.GLOBAL,
                        onClick = { scope = SkillScope.GLOBAL },
                        label = { Text("Глобальный") }
                    )
                    FilterChip(
                        selected = scope == SkillScope.PROJECT,
                        enabled = hasWorkspace,
                        onClick = { scope = SkillScope.PROJECT },
                        label = { Text("В проекте (.runner/skills)") }
                    )
                }

                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Имя скилла (name)") },
                    placeholder = { Text("например: code-review") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Описание (description)") },
                    placeholder = { Text("Когда агент должен использовать этот скилл") },
                    maxLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = body,
                    onValueChange = { body = it },
                    label = { Text("Инструкция (Markdown)") },
                    placeholder = { Text("# Шаги выполнения\n1. Проверь...") },
                    minLines = 6,
                    maxLines = 12,
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = {
                        showEditor = false
                        editingSkill = null
                    }) {
                        Text("Отмена")
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        onClick = {
                            val res = viewModel.saveSkill(
                                name = name,
                                description = description,
                                body = body,
                                scope = scope
                            )
                            res.onSuccess {
                                Toast.makeText(context, "Скилл сохранён", Toast.LENGTH_SHORT).show()
                                showEditor = false
                                editingSkill = null
                            }.onFailure { err ->
                                Toast.makeText(
                                    context,
                                    err.message ?: "Ошибка сохранения скилла",
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                        },
                        enabled = name.isNotBlank() && body.isNotBlank()
                    ) {
                        Text("Сохранить")
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
            }
        }
    }

    deleteTarget?.let { skill ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Удалить скилл?") },
            text = { Text("Скилл «${skill.name}» (${skill.filePath}) будет удалён с устройства.") },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.deleteSkill(skill)
                    deleteTarget = null
                    Toast.makeText(context, "Скилл удалён", Toast.LENGTH_SHORT).show()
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

@Composable
private fun SkillCard(
    skill: SkillEntry,
    onToggle: (Boolean) -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    Surface(
        shape = RunnerShapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(0.7.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "/${skill.slashName}",
                            color = MaterialTheme.colorScheme.tertiary,
                            fontSize = TypeScale.label,
                            fontWeight = FontWeight.SemiBold,
                            fontFamily = FontFamily.Monospace
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Surface(
                            shape = RunnerShapes.small,
                            color = MaterialTheme.colorScheme.surfaceContainerHighest
                        ) {
                            Text(
                                text = skill.scope.label,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 10.sp,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = skill.name,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = TypeScale.body,
                        fontWeight = FontWeight.Medium
                    )
                }
                Switch(
                    checked = skill.enabled,
                    onCheckedChange = onToggle
                )
            }

            if (skill.description.isNotBlank()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = skill.description,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = TypeScale.caption,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
                horizontalArrangement = Arrangement.End
            ) {
                IconButton(onClick = onEdit, modifier = Modifier.size(34.dp)) {
                    Icon(
                        imageVector = RunnerIcons.Edit,
                        contentDescription = "Редактировать",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(17.dp)
                    )
                }
                IconButton(onClick = onDelete, modifier = Modifier.size(34.dp)) {
                    Icon(
                        imageVector = RunnerIcons.Delete,
                        contentDescription = "Удалить",
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(17.dp)
                    )
                }
            }
        }
    }
}
