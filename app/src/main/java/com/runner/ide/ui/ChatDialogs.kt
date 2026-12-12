package com.runner.ide.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import kotlinx.coroutines.launch
import androidx.compose.foundation.Image
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.runner.ide.data.AppSettings
import com.runner.ide.data.FileChange
import com.runner.ide.data.FileChangeKind
import com.runner.ide.data.ReasoningEffort
import com.runner.ide.data.ReasoningEffortPolicy
import com.runner.ide.data.ResolvedReasoningEffort
import com.runner.ide.data.WebSource
import com.runner.ide.tools.ToolDispatcher
import com.runner.ide.tools.TrashStore
import com.runner.ide.ui.commands.CommandStatusInfo
import com.runner.ide.ui.commands.CommandToolsInfo
import com.runner.ide.ui.commands.SlashCommand
import com.runner.ide.ui.commands.SlashCommandAgentRequest
import com.runner.ide.ui.commands.SlashCommandRequests
import com.runner.ide.ui.commands.SlashCommands
import com.runner.ide.ui.commands.toSlashCommand
import com.runner.ide.util.CrashReportManager
import com.runner.ide.data.ChatAttachment
import com.runner.ide.ui.components.AgentStatusIndicator
import com.runner.ide.ui.components.AttachmentBadge
import com.runner.ide.ui.components.AudioPreviewPlayer
import com.runner.ide.ui.components.ChatInputBar
import com.runner.ide.ui.components.CommandStatusSheet
import com.runner.ide.ui.components.CommandToolsSheet
import com.runner.ide.ui.components.ConnectionCheckDialog
import com.runner.ide.ui.components.MarkdownView
import com.runner.ide.ui.components.ModelPickerSheet
import com.runner.ide.ui.components.PreviewButton
import com.runner.ide.ui.components.BrandLogoOrMonogram
import com.runner.ide.ui.components.EffortLevelBars
import com.runner.ide.ui.components.ProviderLogos
import com.runner.ide.ui.components.ReasoningEffortMenu
import com.runner.ide.ui.components.effortTintColor
import com.runner.ide.ui.components.SlashCommandHelpSheet
import com.runner.ide.ui.components.StatusPulsingDot
import com.runner.ide.ui.components.ToolOutputView
import com.runner.ide.ui.components.WebPreviewDialog
import com.runner.ide.ui.components.WebPreviewSource
import com.runner.ide.ui.components.attachmentTypeName
import com.runner.ide.ui.components.findWebPreviewInMarkdown
import com.runner.ide.ui.components.findWebPreviewInToolCall
import com.runner.ide.ui.components.rememberChatInputState
import androidx.compose.ui.graphics.Brush
import com.runner.ide.ui.components.TerminalAmbientBackground
import com.runner.ide.ui.components.WorkspaceFolderBar
import com.runner.ide.ui.components.WorkspaceFolderSheet
import com.runner.ide.ui.theme.GoogleSans
import com.runner.ide.ui.theme.GoogleSansDisplay
import com.runner.ide.ui.theme.MotionTokens
import com.runner.ide.ui.theme.MotionSettings
import com.runner.ide.ui.theme.RobotoMono
import com.runner.ide.ui.theme.RunnerShapes
import com.runner.ide.ui.theme.SecondaryMint
import com.runner.ide.ui.theme.Spacing
import com.runner.ide.ui.theme.StatusSuccess
import com.runner.ide.ui.theme.StatusWarning
import com.runner.ide.ui.theme.TypeScale
import com.runner.ide.ui.theme.accessibleMinHeight
import com.runner.ide.ui.theme.accessibleTouchSize
import com.runner.ide.util.DocumentExtractor
import com.runner.ide.util.PrefatoryText
import com.runner.ide.ui.theme.bounceClick
import com.runner.ide.ui.theme.bounceOnPress
import com.runner.ide.ui.theme.scrollToItemRespectingMotion
import com.runner.ide.util.PluralUtils
import com.runner.ide.ui.components.RunnerIcons
import com.runner.ide.ui.components.WorkspaceModeSwitcher
import com.runner.ide.ui.components.WorkspaceTab



@Composable
internal fun ChatUndoConfirmDialog(
    entry: TrashStore.TrashEntry,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                when {
                    entry.isMove -> "Отменить перемещение?"
                    entry.isOverwrite -> "Вернуть прежнюю версию?"
                    else -> "Вернуть из корзины?"
                }
            )
        },
        text = {
            Text(
                buildString {
                    append(
                        if (entry.items.size == 1) {
                            entry.items.first().name
                        } else {
                            PluralUtils.pluralize(
                                entry.items.size, "объект", "объекта", "объектов"
                            )
                        }
                    )
                    append("\n\n")
                    when {
                        entry.isMove ->
                            append("Объекты вернутся туда, откуда их взяли. Если место занято, файл получит новое имя.")
                        entry.isOverwrite ->
                            append("Прежнее содержимое файла будет записано поверх текущего. Текущий текст будет потерян.")
                        else ->
                            append("Объекты вернутся на исходные места. Если место занято, файл получит новое имя.")
                    }
                }
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(entry.id) }) {
                Text("Отменить")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Оставить")
            }
        }
    )
}


/** Шторка изменений: по карточке на файл, внутри — построчный diff. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FileChangesSheet(
    changes: List<FileChange>,
    onOpenFile: (String) -> Unit = {},
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val totalFiles = changes.sumOf { it.itemCount }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        scrimColor = MaterialTheme.colorScheme.scrim.copy(alpha = 0.65f),
        shape = RunnerShapes.sheet,
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(vertical = 10.dp)
                    .width(32.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Изменения",
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = TypeScale.title,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = PluralUtils.files(totalFiles),
                    color = MaterialTheme.colorScheme.outline,
                    fontSize = TypeScale.caption,
                    fontFamily = FontFamily.Monospace
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Красным — удалённые строки, зелёным — добавленные.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = TypeScale.caption
            )
            Spacer(modifier = Modifier.height(10.dp))
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 560.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 20.dp)
            ) {
                items(changes) { change ->
                    FileChangeCard(
                        change = change,
                        onOpenFile = onOpenFile
                    )
                }
            }
        }
    }
}

@Composable
internal fun FileChangeCard(
    change: FileChange,
    onOpenFile: (String) -> Unit = {}
) {
    val canOpenInCode = change.kind != FileChangeKind.DELETED &&
            change.kind != FileChangeKind.DIR_CREATED &&
            change.path.isNotBlank()
    Surface(
        shape = RunnerShapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(
            0.7.dp,
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
        ),
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (canOpenInCode) {
                    Modifier.clickable { onOpenFile(change.path) }
                } else {
                    Modifier
                }
            )
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Icon(
                    imageVector = changeIcon(change.kind),
                    contentDescription = null,
                    tint = changeColor(change.kind),
                    modifier = Modifier
                        .padding(top = 1.dp)
                        .size(15.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = changeLabel(change),
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = TypeScale.label,
                        fontWeight = FontWeight.Medium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(3.dp))
                    if (change.itemCount > 1) {
                        Text(
                            text = change.displayPath,
                            color = MaterialTheme.colorScheme.outline,
                            fontSize = TypeScale.caption,
                            fontFamily = FontFamily.Monospace,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
            val diff = change.diff
            if (!diff.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(8.dp))
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    shape = RunnerShapes.small,
                    border = BorderStroke(
                        0.5.dp,
                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = diffAnnotated(diff),
                        fontFamily = FontFamily.Monospace,
                        fontSize = TypeScale.caption,
                        lineHeight = 15.sp,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            } else if (change.kind == FileChangeKind.MODIFIED) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Построчный diff недоступен: файл слишком большой или не читается.",
                    color = MaterialTheme.colorScheme.outline,
                    fontSize = TypeScale.caption,
                    lineHeight = 15.sp
                )
            }
        }
    }
}

@Composable
internal fun diffAnnotated(diff: String): AnnotatedString {
    val colors = MaterialTheme.colorScheme
    return remember(diff, colors) {
        buildAnnotatedString {
            val lines = diff.lines()
            lines.forEachIndexed { index, line ->
                val color = when {
                    line.startsWith("+") -> StatusSuccess
                    line.startsWith("-") -> colors.error
                    line.startsWith("…") -> colors.outline
                    else -> colors.onSurfaceVariant
                }
                withStyle(SpanStyle(color = color)) { append(line) }
                if (index != lines.lastIndex) append("\n")
            }
        }
    }
}

/**
 * Строка источников под карточкой веб-поиска: «5 источников · lenta.ru · habr.com».
 * Тап открывает шторку. Домены важнее номеров: человек узнаёт сайт до клика.
 */
@Composable
internal fun WebSourcesRow(
    sources: List<WebSource>,
    onClick: () -> Unit
) {
    val domains = remember(sources) {
        sources.map { it.domain }.filter { it.isNotBlank() }.distinct().take(3)
    }
    val shape = RunnerShapes.small
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.55f))
            .border(
                BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                shape
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = RunnerIcons.Public,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(16.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = PluralUtils.sources(sources.size),
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = TypeScale.label,
            fontWeight = FontWeight.Medium
        )
        if (domains.isNotEmpty()) {
            Text(
                text = " · ${domains.joinToString(" · ")}",
                color = MaterialTheme.colorScheme.outline,
                fontSize = TypeScale.caption,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
        } else {
            Spacer(modifier = Modifier.weight(1f))
        }
        Spacer(modifier = Modifier.width(6.dp))
        Icon(
            imageVector = RunnerIcons.KeyboardArrowRight,
            contentDescription = "Открыть источники",
            tint = MaterialTheme.colorScheme.outline.copy(alpha = 0.8f),
            modifier = Modifier.size(15.dp)
        )
    }
}

/** Шторка источников: карточки с доменом, заголовком и сниппетом. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WebSourcesSheet(
    sources: List<WebSource>,
    onDismiss: () -> Unit,
    onOpenSource: (WebSource) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        scrimColor = MaterialTheme.colorScheme.scrim.copy(alpha = 0.65f),
        shape = RunnerShapes.sheet,
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(vertical = 10.dp)
                    .width(32.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Источники",
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = TypeScale.title,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = PluralUtils.sources(sources.size),
                    color = MaterialTheme.colorScheme.outline,
                    fontSize = TypeScale.caption,
                    fontFamily = FontFamily.Monospace
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Нажмите на карточку, чтобы открыть страницу в браузере.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = TypeScale.caption
            )
            Spacer(modifier = Modifier.height(10.dp))
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 520.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 20.dp)
            ) {
                items(sources) { source ->
                    WebSourceCard(
                        source = source,
                        onClick = { onOpenSource(source) }
                    )
                }
            }
        }
    }
}

@Composable
internal fun WebSourceCard(
    source: WebSource,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RunnerShapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(
            0.7.dp,
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.Top
        ) {
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = source.domain.take(1).uppercase(),
                    color = MaterialTheme.colorScheme.primary,
                    fontSize = TypeScale.caption,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = source.title.ifBlank { source.domain },
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = TypeScale.label,
                    fontWeight = FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = source.domain,
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f),
                    fontSize = TypeScale.caption,
                    fontFamily = FontFamily.Monospace
                )
                if (source.snippet.isNotBlank()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = source.snippet,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = TypeScale.caption,
                        lineHeight = 16.sp,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Spacer(modifier = Modifier.width(6.dp))
            Icon(
                imageVector = RunnerIcons.OpenInNew,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.outline,
                modifier = Modifier.size(15.dp)
            )
        }
    }
}


/**
 * Подтверждение деструктивной операции с превью того, что именно будет затронуто.
 */
/**
 * First-run плашка разрешений: один раз при входе без прав предлагаем выдать
 * «Доступ ко всем файлам» (системный экран — тумблер в приложении право не даёт).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun StoragePromptSheet(
    onGrant: () -> Unit,
    onLater: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onLater,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        scrimColor = MaterialTheme.colorScheme.scrim.copy(alpha = 0.65f),
        shape = RunnerShapes.sheet,
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(vertical = 10.dp)
                    .width(32.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(RunnerShapes.medium)
                        .background(StatusWarning.copy(alpha = 0.12f))
                        .border(
                            BorderStroke(1.dp, StatusWarning.copy(alpha = 0.30f)),
                            RunnerShapes.medium
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = RunnerIcons.Warning,
                        contentDescription = null,
                        tint = StatusWarning,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Доступ ко всем файлам",
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = TypeScale.title,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = "Нужен, чтобы агент читал и раскладывал файлы",
                        color = MaterialTheme.colorScheme.outline,
                        fontSize = TypeScale.label
                    )
                }
            }

            Text(
                text = "Без него файловые инструменты не сработают. Право выдаётся только в системных настройках. Кнопка ниже их откроет.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = TypeScale.label,
                lineHeight = 19.sp
            )

            Button(
                onClick = onGrant,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(46.dp),
                shape = RunnerShapes.medium
            ) {
                Text("Выдать доступ", fontSize = TypeScale.body, fontWeight = FontWeight.Medium)
            }

            TextButton(
                onClick = onLater,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Позже", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = TypeScale.label)
            }
        }
    }
}
