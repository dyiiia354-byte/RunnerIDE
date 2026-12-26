package com.runner.ide.ui.ide

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.runner.ide.ide.IdeTab
import com.runner.ide.ide.IdeWorkspaceManager
import com.runner.ide.ui.components.RunnerIcons
import com.runner.ide.ui.components.WorkspaceModeSwitcher
import com.runner.ide.ui.components.WorkspaceTab
import com.runner.ide.ui.theme.RobotoMono
import com.runner.ide.ui.theme.RunnerShapes
import com.runner.ide.ui.theme.TypeScale
import com.runner.ide.util.StoragePathUtils

@Composable
internal fun IdeTopToolbar(
    workspaceRoot: String,
    activeTab: IdeTab?,
    showExplorer: Boolean,
    dirtyCount: Int,
    showLineNumbers: Boolean = true,
    onToggleExplorer: () -> Unit,
    onOpenWorkspaceSheet: () -> Unit,
    onOpenQuickOpen: () -> Unit,
    onOpenLocalhostPreview: () -> Unit,
    onRun: () -> Unit,
    onSave: () -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit = {},
    onToggleFind: () -> Unit,
    onToggleLineNumbers: () -> Unit = {},
    onOpenChat: () -> Unit,
    onOpenSettings: () -> Unit,
    showModeSwitcher: Boolean = false
) {
    val canPreview = activeTab != null && IdeWorkspaceManager.isWebPreviewable(activeTab.name)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
    ) {
        // Верхний ряд: проводник, название проекта, переключатель Чат/Код и настройки
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            IconButton(onClick = onToggleExplorer, modifier = Modifier.size(36.dp)) {
                Icon(
                    imageVector = if (showExplorer) RunnerIcons.FolderOpen else RunnerIcons.Folder,
                    contentDescription = "Проводник файлов",
                    tint = if (showExplorer) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(20.dp)
                )
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .clickable(onClick = onOpenWorkspaceSheet)
                    .padding(horizontal = 4.dp)
            ) {
                Text(
                    text = "Runner IDE",
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = StoragePathUtils.getFolderDisplayName(workspaceRoot),
                    fontSize = TypeScale.label,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (showModeSwitcher) {
                WorkspaceModeSwitcher(
                    selectedTab = WorkspaceTab.CODE,
                    onSelectChat = onOpenChat,
                    onSelectCode = {}
                )
            }

            IconButton(onClick = onOpenSettings, modifier = Modifier.size(34.dp)) {
                Icon(
                    imageVector = RunnerIcons.Settings,
                    contentDescription = "Настройки",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        // Второй компактный ряд действий (горизонтальный скролл исключает обрезку на узких экранах)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 6.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            IconButton(onClick = onOpenQuickOpen, modifier = Modifier.size(32.dp)) {
                Icon(
                    imageVector = RunnerIcons.FolderSpecial,
                    contentDescription = "Быстрый переход к файлу (Ctrl+P)",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }

            IconButton(onClick = onOpenLocalhostPreview, modifier = Modifier.size(32.dp)) {
                Icon(
                    imageVector = RunnerIcons.Public,
                    contentDescription = "Live Web Preview (localhost)",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }

            if (activeTab != null && activeTab.loadError == null) {
                IconButton(onClick = onRun, modifier = Modifier.size(32.dp)) {
                    Icon(
                        imageVector = if (canPreview) RunnerIcons.Visibility else RunnerIcons.PlayArrow,
                        contentDescription = if (canPreview) "Предпросмотр" else "Запустить файл",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(19.dp)
                    )
                }

                IconButton(
                    enabled = activeTab.canUndo,
                    onClick = onUndo,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        imageVector = RunnerIcons.Undo,
                        contentDescription = "Отменить",
                        tint = if (activeTab.canUndo) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f),
                        modifier = Modifier.size(18.dp)
                    )
                }

                IconButton(
                    enabled = activeTab.canRedo,
                    onClick = onRedo,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        imageVector = RunnerIcons.Undo,
                        contentDescription = "Повторить",
                        tint = if (activeTab.canRedo) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f),
                        modifier = Modifier
                            .size(18.dp)
                            .graphicsLayer { scaleX = -1f }
                    )
                }

                IconButton(onClick = onToggleFind, modifier = Modifier.size(32.dp)) {
                    Icon(
                        imageVector = RunnerIcons.Search,
                        contentDescription = "Поиск в файле",
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(18.dp)
                    )
                }

                IconButton(
                    enabled = activeTab.isDirty && !activeTab.isReadOnly,
                    onClick = onSave,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        imageVector = RunnerIcons.Check,
                        contentDescription = "Сохранить",
                        tint = if (activeTab.isDirty) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
                        },
                        modifier = Modifier.size(19.dp)
                    )
                }

                Surface(
                    onClick = onToggleLineNumbers,
                    shape = RunnerShapes.small,
                    color = if (showLineNumbers) {
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                    } else {
                        Color.Transparent
                    }
                ) {
                    Text(
                        text = "#",
                        fontFamily = RobotoMono,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (showLineNumbers) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            if (dirtyCount > 0) {
                Surface(
                    shape = RunnerShapes.pill,
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                    modifier = Modifier.padding(start = 4.dp)
                ) {
                    Text(
                        text = "• $dirtyCount",
                        fontFamily = RobotoMono,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
        }
    }
}

@Composable
internal fun IdeTabStrip(
    tabs: List<IdeTab>,
    activePath: String?,
    onSelectTab: (String) -> Unit,
    onCloseTab: (String) -> Unit
) {
    val listState = rememberLazyListState()
    LaunchedEffect(activePath, tabs.size) {
        val activeIndex = tabs.indexOfFirst { it.path == activePath }
        if (activeIndex >= 0) {
            listState.animateScrollToItem(activeIndex)
        }
    }

    LazyRow(
        state = listState,
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainerLow),
        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        items(tabs, key = { it.path }) { tab ->
            val selected = tab.path == activePath
            Surface(
                onClick = { onSelectTab(tab.path) },
                shape = RunnerShapes.small,
                color = if (selected) {
                    MaterialTheme.colorScheme.surfaceContainerHighest
                } else {
                    Color.Transparent
                },
                border = if (selected) {
                    BorderStroke(0.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f))
                } else null
            ) {
                Row(
                    modifier = Modifier.padding(start = 8.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    FileTypeBadge(fileName = tab.name)
                    Text(
                        text = if (tab.isDirty) "${tab.name} •" else tab.name,
                        fontSize = TypeScale.caption,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (selected) {
                            MaterialTheme.colorScheme.onSurface
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1,
                        softWrap = false
                    )
                    IconButton(
                        onClick = { onCloseTab(tab.path) },
                        modifier = Modifier.size(18.dp)
                    ) {
                        Icon(
                            imageVector = RunnerIcons.Close,
                            contentDescription = "Закрыть вкладку",
                            tint = MaterialTheme.colorScheme.outline,
                            modifier = Modifier.size(12.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun IdeEmptyWorkspaceState(
    workspaceRoot: String,
    onOpenExplorer: () -> Unit,
    onChooseFolder: () -> Unit,
    onOpenTerminal: () -> Unit,
    onOpenAi: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = RunnerIcons.Code,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(40.dp)
            )
            Text(
                text = "Runner IDE",
                fontSize = TypeScale.headline,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "Проект: ${StoragePathUtils.getFolderDisplayName(workspaceRoot)}",
                fontSize = TypeScale.caption,
                fontFamily = RobotoMono,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(4.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                QuickWelcomeChip("Файлы", RunnerIcons.FolderOpen, onOpenExplorer)
                QuickWelcomeChip("Папка", RunnerIcons.Folder, onChooseFolder)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                QuickWelcomeChip("Терминал", RunnerIcons.Terminal, onOpenTerminal)
                QuickWelcomeChip("AI Ассистент", RunnerIcons.SmartToy, onOpenAi)
            }
        }
    }
}

@Composable
private fun QuickWelcomeChip(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RunnerShapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = label,
                fontSize = TypeScale.caption,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
internal fun IdeStatusBar(
    activeTab: IdeTab?,
    gitBranch: String?,
    fontSizeSp: Int,
    wordWrap: Boolean,
    onClickGitBranch: () -> Unit,
    onDecreaseFont: () -> Unit,
    onIncreaseFont: () -> Unit,
    onToggleWrap: () -> Unit
) {
    HorizontalDivider(
        thickness = 0.5.dp,
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(horizontal = 10.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (!gitBranch.isNullOrBlank()) {
                Text(
                    text = "⎇ $gitBranch",
                    fontFamily = RobotoMono,
                    fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .widthIn(max = 120.dp)
                        .clickable(onClick = onClickGitBranch)
                        .padding(horizontal = 3.dp, vertical = 1.dp)
                )
            }

            if (activeTab != null) {
                Text(
                    text = "Ln ${activeTab.cursorLine}, Col ${activeTab.cursorColumn}",
                    fontFamily = RobotoMono,
                    fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false
                )
                Text(
                    text = activeTab.language.uppercase(),
                    fontFamily = RobotoMono,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false
                )
                Text(
                    text = "UTF-8",
                    fontFamily = RobotoMono,
                    fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.outline,
                    maxLines = 1,
                    softWrap = false
                )
            } else {
                Text(
                    text = "Готово",
                    fontFamily = RobotoMono,
                    fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.outline,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }

        Text(
            text = if (wordWrap) "Wrap: ON" else "Wrap: OFF",
            fontFamily = RobotoMono,
            fontSize = 10.sp,
            color = if (wordWrap) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier
                .clickable(onClick = onToggleWrap)
                .padding(horizontal = 4.dp, vertical = 1.dp)
        )

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = "A−",
                fontFamily = RobotoMono,
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier
                    .clickable(onClick = onDecreaseFont)
                    .padding(horizontal = 3.dp)
            )
            Text(
                text = "${fontSizeSp}sp",
                fontFamily = RobotoMono,
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.outline,
                maxLines = 1,
                softWrap = false
            )
            Text(
                text = "A+",
                fontFamily = RobotoMono,
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier
                    .clickable(onClick = onIncreaseFont)
                    .padding(horizontal = 3.dp)
            )
        }
    }
}
