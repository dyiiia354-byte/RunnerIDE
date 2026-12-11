package com.runner.ide.ui.ide

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.runner.ide.ide.IdeFileNode
import com.runner.ide.ide.IdeWorkspaceManager
import com.runner.ide.ui.components.RunnerIcons
import com.runner.ide.ui.theme.RobotoMono
import com.runner.ide.ui.theme.RunnerShapes
import com.runner.ide.ui.theme.TypeScale
import com.runner.ide.util.StoragePathUtils
import java.io.File

/**
 * Проводник файлов проекта в Runner IDE.
 */
@Composable
fun IdeFileExplorer(
    workspaceRoot: String,
    gitBranch: String?,
    fileTree: List<IdeFileNode>,
    activeTabPath: String?,
    dirtyPaths: Set<String>,
    showHiddenFiles: Boolean,
    onToggleDirectory: (String) -> Unit,
    onOpenFile: (String) -> Unit,
    onCreateFile: (parentDirPath: String, name: String) -> Unit,
    onCreateFolder: (parentDirPath: String, name: String) -> Unit,
    onRenameNode: (targetPath: String, newName: String) -> Unit,
    onDeleteNode: (targetPath: String) -> Unit,
    onAskAiAboutFile: (filePath: String) -> Unit,
    onRefresh: () -> Unit,
    onToggleHidden: () -> Unit,
    onChangeWorkspace: () -> Unit,
    modifier: Modifier = Modifier
) {
    var createFileParent by remember { mutableStateOf<String?>(null) }
    var createFolderParent by remember { mutableStateOf<String?>(null) }
    var renameTarget by remember { mutableStateOf<IdeFileNode?>(null) }
    var deleteTarget by remember { mutableStateOf<IdeFileNode?>(null) }

    Column(
        modifier = modifier
            .fillMaxHeight()
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        // Шапка проводника: папка проекта + действия
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(RunnerShapes.small)
                    .clickable(onClick = onChangeWorkspace)
                    .padding(horizontal = 4.dp, vertical = 2.dp)
            ) {
                Text(
                    text = StoragePathUtils.getFolderDisplayName(workspaceRoot).uppercase(),
                    fontSize = TypeScale.micro,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.6.sp,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!gitBranch.isNullOrBlank()) {
                    Text(
                        text = "git:$gitBranch",
                        fontSize = 10.sp,
                        fontFamily = RobotoMono,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            IconButton(
                onClick = { createFileParent = workspaceRoot },
                modifier = Modifier.size(28.dp)
            ) {
                Icon(
                    imageVector = RunnerIcons.Add,
                    contentDescription = "Новый файл",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
            }

            IconButton(
                onClick = { createFolderParent = workspaceRoot },
                modifier = Modifier.size(28.dp)
            ) {
                Icon(
                    imageVector = RunnerIcons.FolderOpen,
                    contentDescription = "Новая папка",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
            }

            IconButton(
                onClick = onToggleHidden,
                modifier = Modifier.size(28.dp)
            ) {
                Icon(
                    imageVector = if (showHiddenFiles) RunnerIcons.Visibility else RunnerIcons.VisibilityOff,
                    contentDescription = "Скрытые файлы",
                    tint = if (showHiddenFiles) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                    modifier = Modifier.size(15.dp)
                )
            }

            IconButton(
                onClick = onRefresh,
                modifier = Modifier.size(28.dp)
            ) {
                Icon(
                    imageVector = RunnerIcons.Refresh,
                    contentDescription = "Обновить дерево",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(15.dp)
                )
            }
        }

        HorizontalDivider(
            thickness = 0.5.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
        )

        if (fileTree.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(16.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Папка пуста или нет доступа",
                        fontSize = TypeScale.caption,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Surface(
                        onClick = onChangeWorkspace,
                        shape = RunnerShapes.small,
                        color = MaterialTheme.colorScheme.primaryContainer
                    ) {
                        Text(
                            text = "Выбрать папку",
                            fontSize = TypeScale.caption,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                items(fileTree, key = { it.path }) { node ->
                    FileTreeRow(
                        node = node,
                        isActive = node.path == activeTabPath,
                        isDirty = node.path in dirtyPaths,
                        onClick = {
                            if (node.isDirectory) onToggleDirectory(node.path)
                            else onOpenFile(node.path)
                        },
                        onCreateFileInside = { createFileParent = node.path },
                        onCreateFolderInside = { createFolderParent = node.path },
                        onRename = { renameTarget = node },
                        onDelete = { deleteTarget = node },
                        onAskAi = { onAskAiAboutFile(node.path) }
                    )
                }
            }
        }
    }

    // Диалог создания файла
    createFileParent?.let { parentPath ->
        NameInputDialog(
            title = "Новый файл",
            placeholder = "Main.kt, app.py, index.html...",
            initialValue = "",
            confirmLabel = "Создать",
            onConfirm = { name ->
                onCreateFile(parentPath, name)
                createFileParent = null
            },
            onDismiss = { createFileParent = null }
        )
    }

    // Диалог создания папки
    createFolderParent?.let { parentPath ->
        NameInputDialog(
            title = "Новая папка",
            placeholder = "src, components...",
            initialValue = "",
            confirmLabel = "Создать",
            onConfirm = { name ->
                onCreateFolder(parentPath, name)
                createFolderParent = null
            },
            onDismiss = { createFolderParent = null }
        )
    }

    // Диалог переименования
    renameTarget?.let { target ->
        NameInputDialog(
            title = "Переименовать",
            placeholder = target.name,
            initialValue = target.name,
            confirmLabel = "Сохранить",
            onConfirm = { newName ->
                onRenameNode(target.path, newName)
                renameTarget = null
            },
            onDismiss = { renameTarget = null }
        )
    }

    // Подтверждение удаления
    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Удалить «${target.name}»?") },
            text = {
                Text(
                    text = if (target.isDirectory) {
                        "Папка и всё её содержимое будут удалены с диска."
                    } else {
                        "Файл будет удалён с диска."
                    },
                    fontSize = TypeScale.body
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteNode(target.path)
                        deleteTarget = null
                    }
                ) {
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
private fun FileTreeRow(
    node: IdeFileNode,
    isActive: Boolean,
    isDirty: Boolean,
    onClick: () -> Unit,
    onCreateFileInside: () -> Unit,
    onCreateFolderInside: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    onAskAi: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val bg = if (isActive) {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
    } else {
        Color.Transparent
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(bg)
            .clickable(onClick = onClick)
            .padding(
                start = (8 + node.depth * 14).dp,
                end = 4.dp,
                top = 5.dp,
                bottom = 5.dp
            ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (node.isDirectory) {
            Icon(
                imageVector = if (node.isExpanded) {
                    RunnerIcons.KeyboardArrowDown
                } else {
                    RunnerIcons.KeyboardArrowRight
                },
                contentDescription = null,
                tint = MaterialTheme.colorScheme.outline,
                modifier = Modifier.size(15.dp)
            )
            Spacer(modifier = Modifier.width(3.dp))
            Icon(
                imageVector = if (node.isExpanded) RunnerIcons.FolderOpen else RunnerIcons.Folder,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f),
                modifier = Modifier.size(16.dp)
            )
        } else {
            Spacer(modifier = Modifier.width(12.dp))
            FileTypeBadge(fileName = node.name)
        }

        Spacer(modifier = Modifier.width(7.dp))

        Text(
            text = if (isDirty) "${node.name} •" else node.name,
            fontSize = TypeScale.caption,
            fontWeight = if (isActive || node.isDirectory) FontWeight.Medium else FontWeight.Normal,
            color = when {
                isDirty -> MaterialTheme.colorScheme.primary
                isActive -> MaterialTheme.colorScheme.onSurface
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )

        Box {
            IconButton(
                onClick = { menuExpanded = true },
                modifier = Modifier.size(24.dp)
            ) {
                Icon(
                    imageVector = RunnerIcons.MoreVert,
                    contentDescription = "Действия",
                    tint = MaterialTheme.colorScheme.outline.copy(alpha = 0.7f),
                    modifier = Modifier.size(14.dp)
                )
            }

            DropdownMenu(
                expanded = menuExpanded,
                onDismissRequest = { menuExpanded = false }
            ) {
                if (node.isDirectory) {
                    DropdownMenuItem(
                        text = { Text("Новый файл здесь") },
                        leadingIcon = { Icon(RunnerIcons.Add, null, modifier = Modifier.size(16.dp)) },
                        onClick = {
                            menuExpanded = false
                            onCreateFileInside()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Новая папка здесь") },
                        leadingIcon = { Icon(RunnerIcons.FolderOpen, null, modifier = Modifier.size(16.dp)) },
                        onClick = {
                            menuExpanded = false
                            onCreateFolderInside()
                        }
                    )
                } else {
                    DropdownMenuItem(
                        text = { Text("Спросить AI о файле") },
                        leadingIcon = { Icon(RunnerIcons.SmartToy, null, modifier = Modifier.size(16.dp)) },
                        onClick = {
                            menuExpanded = false
                            onAskAi()
                        }
                    )
                }
                DropdownMenuItem(
                    text = { Text("Переименовать") },
                    leadingIcon = { Icon(RunnerIcons.Edit, null, modifier = Modifier.size(16.dp)) },
                    onClick = {
                        menuExpanded = false
                        onRename()
                    }
                )
                DropdownMenuItem(
                    text = { Text("Удалить", color = MaterialTheme.colorScheme.error) },
                    leadingIcon = {
                        Icon(
                            RunnerIcons.Delete,
                            null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    onClick = {
                        menuExpanded = false
                        onDelete()
                    }
                )
            }
        }
    }
}

@Composable
internal fun FileTypeBadge(fileName: String) {
    val label = remember(fileName) { IdeWorkspaceManager.fileBadgeLabel(fileName) }
    val tint = remember(label) {
        when (label) {
            "KT" -> Color(0xFFA97BFF)
            "JV" -> Color(0xFFE07A5F)
            "PY" -> Color(0xFF4B8BBE)
            "JS", "JSX" -> Color(0xFFE5C07B)
            "TS", "TSX" -> Color(0xFF3178C6)
            "HTM", "XML", "SVG" -> Color(0xFFE06C75)
            "CSS" -> Color(0xFF56B6C2)
            "JSN", "YML", "TML" -> Color(0xFF98C379)
            "SH" -> Color(0xFF61AFEF)
            "MD" -> Color(0xFF8E9AAF)
            "RS" -> Color(0xFFDEA584)
            "GO" -> Color(0xFF00ADD8)
            "SQL" -> Color(0xFFD19A66)
            else -> Color(0xFF9E9E9E)
        }
    }

    Surface(
        shape = RunnerShapes.tiny,
        color = tint.copy(alpha = 0.16f),
        border = BorderStroke(0.5.dp, tint.copy(alpha = 0.4f))
    ) {
        Text(
            text = label,
            fontFamily = RobotoMono,
            fontSize = 8.sp,
            fontWeight = FontWeight.Bold,
            color = tint,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
        )
    }
}

@Composable
private fun NameInputDialog(
    title: String,
    placeholder: String,
    initialValue: String,
    confirmLabel: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var value by remember(initialValue) { mutableStateOf(initialValue) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = { value = it },
                singleLine = true,
                placeholder = { Text(placeholder) },
                textStyle = TextStyle(fontFamily = RobotoMono, fontSize = TypeScale.body),
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            TextButton(
                enabled = value.trim().isNotEmpty(),
                onClick = { onConfirm(value.trim()) }
            ) {
                Text(confirmLabel)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Отмена")
            }
        }
    )
}
