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



/**
 * Возврат удалённого из корзины.
 *
 * Стоит прямо в карточке операции, свёрнутой по умолчанию: смысл корзины в том,
 * чтобы исправление ошибки было в один тап, а не в три.
 */
@Composable
internal fun UndoTrashButton(label: String, onClick: () -> Unit) {
    val haptic = LocalHapticFeedback.current
    val shape = RunnerShapes.small
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.10f))
            .border(
                BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.30f)),
                shape
            )
            .clickable {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            }
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = RunnerIcons.Undo,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(14.dp)
            )
            Spacer(modifier = Modifier.width(7.dp))
            Text(
                text = label,
                color = MaterialTheme.colorScheme.primary,
                fontSize = TypeScale.label,
                fontWeight = FontWeight.Medium
            )
        }
    }
}

@Composable
internal fun ToolStatusIcon(message: ChatMessage) {
    // Компактный статус: маленькая точка вместо иконки 15dp.
    // Зелёная — успех, красная — ошибка, серая — отклонено/ожидание.
    when {
        message.isRunning -> CircularProgressIndicator(
            modifier = Modifier.size(11.dp),
            strokeWidth = 1.6.dp,
            color = MaterialTheme.colorScheme.primary
        )

        else -> {
            val dotColor = when {
                message.isDeclined -> MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)
                message.isError -> MaterialTheme.colorScheme.error
                else -> StatusSuccess
            }
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(dotColor)
            )
        }
    }
}

/** Баннер вместо текстовой ошибки: объясняет, что делать, и даёт кнопку. */
internal fun getErrorHint(text: String): String? {
    val lower = text.lowercase()
    return when {
        lower.contains("(400)") || lower.contains("400") ->
            "Провайдер отклонил запрос. Проверьте выбранную модель и параметры генерации."
        lower.contains("(401)") || lower.contains("401") || lower.contains("авторизац") ->
            "Ключ не подходит выбранному провайдеру. Проверьте, что он от этого сервиса и что Base URL совпадает. Заголовок Authorization, если он задан, заменяет ключ."
        lower.contains("(403)") || lower.contains("403") || lower.contains("доступ запрещ") ->
            "Провайдер запретил доступ: возможно, закончились средства, у ключа нет прав к этой модели или нужен VPN."
        lower.contains("(404)") || lower.contains("404") || lower.contains("не найден") ->
            "Проверьте Base URL: возможно, в адресе опечатка или провайдер убрал эту модель."
        lower.contains("(429)") || lower.contains("429") || lower.contains("лимит") ->
            "Превышен лимит запросов или исчерпан баланс. Подождите пару минут или смените модель."
        lower.contains("500") || lower.contains("502") || lower.contains("503") || lower.contains("504") || lower.contains("сервер") ->
            "Провайдер временно недоступен. Повторите запрос позже."
        lower.contains("таймаут") || lower.contains("timeout") || lower.contains("сеть") || lower.contains("connection") ->
            "Нет связи с провайдером. Проверьте интернет, VPN или настройки прокси-сервера."
        else -> null
    }
}

internal data class TransferredSummaryBannerData(
    val title: String,
    val markdownBody: String
)

/**
 * Распознаёт системное сообщение о переносе контекста в новый чат,
 * чтобы показать его сворачиваемой тональной карточкой с настоящим рендером Markdown.
 */
internal fun parseTransferredSummaryBanner(text: String): TransferredSummaryBannerData? {
    val trimmed = text.trim()
    val isKnownPrefix = trimmed.startsWith("Открыт новый чат со сводкой") ||
        trimmed.startsWith("Started a new chat with summary", ignoreCase = true) ||
        trimmed.startsWith("New chat with summary", ignoreCase = true)
    if (!isKnownPrefix) return null
    val splitIdx = trimmed.indexOf("\n\n")
    if (splitIdx <= 0) return null
    val headerLine = trimmed.substring(0, splitIdx).trim().removeSuffix(":")
    val body = trimmed.substring(splitIdx + 2).trim()
    if (body.isBlank()) return null
    val sourceName = (
        Regex("«([^»]+)»").find(headerLine)
            ?: Regex("\"([^\"]+)\"").find(headerLine)
            ?: Regex("“([^”]+)”").find(headerLine)
        )?.groupValues?.getOrNull(1)?.trim().orEmpty()
    val title = if (sourceName.isNotEmpty()) {
        "Контекст из «$sourceName»"
    } else {
        "Перенесённый контекст"
    }
    return TransferredSummaryBannerData(title = title, markdownBody = body)
}

@Composable
private fun TransferredSummaryCard(data: TransferredSummaryBannerData) {
    val haptic = LocalHapticFeedback.current
    var expanded by remember(data.markdownBody) { mutableStateOf(true) }
    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = MotionTokens.spatialFast(),
        label = "transferred_summary_chevron"
    )
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RunnerShapes.medium)
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .border(
                BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                RunnerShapes.medium
            )
            .animateContentSize(animationSpec = MotionTokens.spatialFast())
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    expanded = !expanded
                }
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = RunnerIcons.Article,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = data.title,
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = TypeScale.label,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Icon(
                imageVector = RunnerIcons.KeyboardArrowDown,
                contentDescription = if (expanded) "Свернуть" else "Развернуть",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .size(18.dp)
                    .graphicsLayer { rotationZ = chevronRotation }
            )
        }
        if (expanded) {
            HorizontalDivider(
                thickness = 0.5.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
            )
            Box(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                MarkdownView(
                    text = data.markdownBody,
                    isStreaming = false,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
internal fun NoticeBanner(
    text: String,
    isError: Boolean,
    action: MessageAction?,
    onAction: (MessageAction) -> Unit
) {
    if (!isError && action == null) {
        val summaryData = remember(text) { parseTransferredSummaryBanner(text) }
        if (summaryData != null) {
            TransferredSummaryCard(data = summaryData)
            return
        }
    }
    val accent = if (isError) MaterialTheme.colorScheme.error else StatusWarning
    val hint = if (isError) remember(text) { getErrorHint(text) } else null

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RunnerShapes.medium)
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .border(BorderStroke(1.dp, accent.copy(alpha = 0.35f)), RunnerShapes.medium)
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Icon(
                imageVector = if (isError) RunnerIcons.Error else RunnerIcons.Info,
                contentDescription = null,
                tint = accent,
                modifier = Modifier
                    .padding(top = 1.dp)
                    .size(15.dp)
            )
            Spacer(modifier = Modifier.width(9.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = text,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = TypeScale.label,
                    lineHeight = 18.sp
                )
                if (hint != null) {
                    Spacer(modifier = Modifier.height(5.dp))
                    Text(
                        text = hint,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                        fontSize = TypeScale.caption,
                        lineHeight = 16.sp
                    )
                }
            }
        }

        if (action != null || isError) {
            val context = LocalContext.current
            Row(
                modifier = Modifier.padding(start = 24.dp, top = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (action != null) {
                    val label = when (action) {
                        MessageAction.OPEN_SETTINGS -> "Открыть настройки"
                        MessageAction.OPEN_MODELS -> "Выбрать модель"
                        MessageAction.GRANT_STORAGE -> "Выдать доступ"
                        MessageAction.EXECUTE_DRY_RUN -> "Выполнить"
                        MessageAction.TEST_CONNECTION -> "Проверить соединение"
                    }
                    TextButton(onClick = { onAction(action) }) {
                        Text(label, color = MaterialTheme.colorScheme.primary, fontSize = TypeScale.label)
                    }
                    Spacer(modifier = Modifier.width(4.dp))
                }
                if (isError) {
                    TextButton(
                        onClick = { CrashReportManager.copyReport(context, "Системное уведомление: $text") }
                    ) {
                        Icon(
                            imageVector = RunnerIcons.ContentCopy,
                            contentDescription = null,
                            modifier = Modifier.size(13.dp),
                            tint = MaterialTheme.colorScheme.error
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Скопировать отчёт", color = MaterialTheme.colorScheme.error, fontSize = TypeScale.label)
                    }
                }
            }
        }
    }
}

@Composable
internal fun CrashReportBanner(onCopy: () -> Unit, onDismiss: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .clip(RunnerShapes.medium)
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .border(BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.45f)), RunnerShapes.medium)
            .padding(start = 12.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = RunnerIcons.BugReport,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.error,
            modifier = Modifier.size(18.dp)
        )
        Spacer(modifier = Modifier.width(9.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "Предыдущий запуск завершился сбоем",
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = TypeScale.label,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = "Скопируйте отчёт и передайте разработчику",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = TypeScale.caption
            )
        }
        TextButton(
            onClick = onCopy,
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
        ) {
            Icon(
                imageVector = RunnerIcons.ContentCopy,
                contentDescription = null,
                modifier = Modifier.size(13.dp),
                tint = MaterialTheme.colorScheme.primary
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text("Отчёт", fontSize = TypeScale.caption, color = MaterialTheme.colorScheme.primary)
        }
        IconButton(
            onClick = onDismiss,
            modifier = Modifier.size(28.dp)
        ) {
            Icon(
                imageVector = RunnerIcons.Close,
                contentDescription = "Закрыть",
                modifier = Modifier.size(14.dp),
                tint = MaterialTheme.colorScheme.outline
            )
        }
    }
}

@Composable
internal fun PermissionBanner(onOpenSettings: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .clip(RunnerShapes.medium)
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .border(BorderStroke(1.dp, StatusWarning.copy(alpha = 0.35f)), RunnerShapes.medium)
            .padding(start = 12.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = RunnerIcons.Warning,
            contentDescription = null,
            tint = StatusWarning,
            modifier = Modifier.size(15.dp)
        )
        Spacer(modifier = Modifier.width(9.dp))
        Text(
            text = "Нужен доступ ко всем файлам",
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = TypeScale.label,
            modifier = Modifier.weight(1f)
        )
        TextButton(onClick = onOpenSettings) {
            Text("Выдать доступ", color = MaterialTheme.colorScheme.primary, fontSize = TypeScale.label)
        }
    }
}


/**
 * Свёрнутое подтверждение: шторка ушла, но операция не отклонена.
 * Тап по плашке возвращает полную шторку.
 */
@Composable
internal fun PendingConfirmationBar(
    request: ConfirmationRequest,
    onExpand: () -> Unit,
    onConfirm: () -> Unit,
    onReject: () -> Unit
) {
    Surface(
        shape = RunnerShapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(0.6.dp, StatusWarning.copy(alpha = 0.55f)),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 3.dp)
            .clickable(onClick = onExpand)
    ) {
        Row(
            modifier = Modifier.padding(start = 10.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = RunnerIcons.Warning,
                contentDescription = null,
                tint = StatusWarning,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Ожидает подтверждения",
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = TypeScale.label,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    text = request.title,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = TypeScale.caption,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            TextButton(
                onClick = onReject,
                contentPadding = PaddingValues(horizontal = 8.dp)
            ) {
                Text(
                    text = "Отклонить",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = TypeScale.caption
                )
            }
            Button(
                // Если внутри список файлов с галочками, из компактной
                // плашки нельзя разрешать всё вслепую. Сначала раскрываем.
                onClick = { if (request.items.isNotEmpty()) onExpand() else onConfirm() },
                shape = RunnerShapes.medium,
                contentPadding = PaddingValues(horizontal = 12.dp),
                modifier = Modifier.height(34.dp)
            ) {
                Text(
                    text = if (request.items.isNotEmpty()) "Проверить" else "Разрешить",
                    fontSize = TypeScale.caption
                )
            }
        }
    }
}
