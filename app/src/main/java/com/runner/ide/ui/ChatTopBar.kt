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
import com.runner.ide.data.Provider



@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChatTopBar(
    provider: Provider?,
    modelsLoadingFor: String?,
    effortState: ResolvedReasoningEffort,
    showModeSwitcher: Boolean,
    readOnlyMode: Boolean,
    contextChars: Int,
    contextBudgetChars: Int,
    compressionThresholdPercent: Int = com.runner.ide.data.AppSettings.DEFAULT_CONTEXT_COMPRESSION_THRESHOLD,
    lastUndoable: TrashStore.TrashEntry?,
    onOpenDrawer: () -> Unit,
    onSelectEffort: (ReasoningEffort) -> Unit,
    onOpenModelPicker: () -> Unit,
    onOpenIde: () -> Unit,
    onOpenUsageSheet: () -> Unit,
    onRequestUndo: (TrashStore.TrashEntry) -> Unit
) {
    TopAppBar(
        navigationIcon = {
            val drawerInteractionSource = remember { MutableInteractionSource() }
            IconButton(
                onClick = onOpenDrawer,
                interactionSource = drawerInteractionSource,
                modifier = Modifier.bounceOnPress(drawerInteractionSource)
            ) {
                Icon(
                    imageVector = RunnerIcons.Menu,
                    contentDescription = "Чаты",
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(20.dp)
                )
            }
        },
        title = {
            val activeModelId = provider?.activeModel.orEmpty()
            val activeModelLabel = provider?.models
                ?.firstOrNull { it.id == activeModelId }
                ?.label?.takeIf { it.isNotBlank() }
            ModelChip(
                providerId = provider?.id.orEmpty(),
                providerName = provider?.name ?: "Провайдер",
                providerBaseUrl = provider?.baseUrl.orEmpty(),
                modelName = activeModelId.ifBlank { "модель не выбрана" },
                displayName = activeModelLabel.orEmpty(),
                hasKey = provider?.apiKey?.isNotBlank() == true,
                isLoading = modelsLoadingFor != null,
                effortState = effortState,
                onSelectEffort = onSelectEffort,
                onClick = onOpenModelPicker
            )
        },
        actions = {
            if (showModeSwitcher) {
                WorkspaceModeSwitcher(
                    selectedTab = WorkspaceTab.CHAT,
                    onSelectChat = {},
                    onSelectCode = onOpenIde
                )
            }
            Spacer(modifier = Modifier.width(4.dp))
            if (readOnlyMode) {
                ReadOnlyBadge()
            }
            if (shouldShowContextBadge(contextChars, contextBudgetChars)) {
                ContextUsageRingButton(
                    contextChars = contextChars,
                    contextBudgetChars = contextBudgetChars,
                    compressionThresholdPercent = compressionThresholdPercent,
                    onClick = onOpenUsageSheet
                )
            }
            lastUndoable?.let { entry ->
                val undoInteractionSource = remember { MutableInteractionSource() }
                IconButton(
                    onClick = { onRequestUndo(entry) },
                    interactionSource = undoInteractionSource,
                    modifier = Modifier.bounceOnPress(undoInteractionSource)
                ) {
                    Icon(
                        imageVector = RunnerIcons.Undo,
                        contentDescription = "Отменить последнюю операцию",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.background,
            titleContentColor = MaterialTheme.colorScheme.onSurface
        )
    )
}


/** Человекочитаемое имя модели: отсекает префиксы models/, вендоров и технические суффиксы. */
fun formatModelName(raw: String): String {
    if (raw.isBlank() || raw == "модель не выбрана") return "Выбрать модель"
    var name = raw.trim()
    if (name.startsWith("models/")) {
        name = name.removePrefix("models/")
    }
    if (name.contains('/')) {
        name = name.substringAfter('/')
    }
    name = name.removeSuffix(":free")
    name = name.removeSuffix("-instruct")
    name = name.removeSuffix("-versatile")
    name = name.removeSuffix("-preview")
    name = name.removeSuffix("-latest")

    val parts = name.split('-', '_', ' ').filter { it.isNotBlank() }
    val formatted = parts.map { part ->
        when (part.lowercase()) {
            "gpt" -> "GPT"
            "llama" -> "Llama"
            "gemini" -> "Gemini"
            "claude" -> "Claude"
            "deepseek" -> "DeepSeek"
            "qwen" -> "Qwen"
            "mistral" -> "Mistral"
            "flash" -> "Flash"
            "lite" -> "Lite"
            "pro" -> "Pro"
            "mini" -> "Mini"
            "oss" -> "OSS"
            else -> {
                if (part.matches(Regex("^[0-9]+[bB]$"))) {
                    part.uppercase()
                } else if (part.matches(Regex("^[0-9]+o$"))) {
                    part
                } else {
                    part.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
                }
            }
        }
    }.joinToString(" ")

    return formatted.ifBlank { raw }
}

/**
 * Компактный чип-селектор модели в шапке в стиле Codex:
 * [логотип + имя модели ⌄] и (только если модель поддерживает Effort и уровень != None)
 * интегрированный правый сегмент [полоски + High] с быстрым меню уровней.
 */
@Composable
internal fun ModelChip(
    providerId: String,
    providerName: String,
    modelName: String,
    hasKey: Boolean,
    isLoading: Boolean,
    onClick: () -> Unit,
    /** Готовое название из списка провайдера; пусто — форматируем modelName. */
    displayName: String = "",
    providerBaseUrl: String = "",
    effortState: ResolvedReasoningEffort = ResolvedReasoningEffort.Unsupported,
    onSelectEffort: (ReasoningEffort) -> Unit = {}
) {
    val cleanModel = remember(displayName, modelName) {
        val raw = displayName.ifBlank { modelName }
        formatModelName(raw)
    }
    val brandLogo = remember(modelName, providerId, providerName, providerBaseUrl) {
        ProviderLogos.forModelOrProvider(
            modelId = modelName,
            providerId = providerId,
            providerName = providerName,
            baseUrl = providerBaseUrl
        )
    }
    val brandMonogram = remember(modelName, providerName, providerBaseUrl) {
        ProviderLogos.monogramFor(
            modelId = modelName,
            providerName = providerName,
            baseUrl = providerBaseUrl
        )
    }

    val showEffort = effortState.showPill
    var showEffortMenu by remember { mutableStateOf(false) }
    var lastVisibleEffort by remember { mutableStateOf<ReasoningEffort?>(null) }
    if (effortState.activeEffort != null && effortState.activeEffort != ReasoningEffort.NONE) {
        lastVisibleEffort = effortState.activeEffort
    }
    if (!showEffort && showEffortMenu) {
        showEffortMenu = false
    }

    Row(
        modifier = Modifier
            .clip(RunnerShapes.pill)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.72f))
            .heightIn(min = accessibleMinHeight())
            .animateContentSize(animationSpec = MotionTokens.spatialFast()),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier
                .weight(1f, fill = false)
                .semantics(mergeDescendants = true) { role = Role.Button }
                .bounceClick(scaleDown = 0.96f, onClick = onClick)
                .padding(
                    start = 11.dp,
                    end = if (showEffort) 7.dp else 11.dp,
                    top = 6.dp,
                    bottom = 6.dp
                ),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BrandLogoOrMonogram(
                logo = brandLogo,
                monogram = brandMonogram,
                tint = when {
                    !hasKey -> StatusWarning
                    brandLogo != null -> MaterialTheme.colorScheme.onSurface
                    else -> MaterialTheme.colorScheme.primary
                },
                iconSize = 15.dp,
                fontSize = 9.5.sp
            )
            Spacer(modifier = Modifier.width(6.dp))
            AnimatedContent(
                targetState = cleanModel,
                transitionSpec = { MotionTokens.sharedAxisTitleTransition(forward = true) },
                label = "model_chip_name",
                modifier = Modifier.weight(1f, fill = false)
            ) { animatedModel ->
                Text(
                    text = animatedModel,
                    color = if (hasKey) MaterialTheme.colorScheme.onSurface else StatusWarning,
                    fontSize = TypeScale.label,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.width(3.dp))
            AnimatedContent(
                targetState = isLoading,
                transitionSpec = { MotionTokens.iconSwapTransition() },
                label = "model_chip_loading"
            ) { loading ->
                if (loading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(12.dp),
                        strokeWidth = 1.6.dp,
                        color = MaterialTheme.colorScheme.primary
                    )
                } else {
                    Icon(
                        imageVector = RunnerIcons.KeyboardArrowDown,
                        contentDescription = "Выбрать модель",
                        tint = MaterialTheme.colorScheme.outline,
                        modifier = Modifier.size(15.dp)
                    )
                }
            }
        }

        androidx.compose.animation.AnimatedVisibility(
            visible = showEffort,
            enter = if (MotionSettings.enabled) {
                fadeIn(MotionTokens.effectsFast()) + expandHorizontally(MotionTokens.spatialFast())
            } else {
                EnterTransition.None
            },
            exit = if (MotionSettings.enabled) {
                fadeOut(MotionTokens.effectsFast()) + shrinkHorizontally(MotionTokens.spatialFast())
            } else {
                ExitTransition.None
            }
        ) {
            val effort = effortState.activeEffort?.takeIf { it.isActive }
                ?: lastVisibleEffort
                ?: return@AnimatedVisibility
            val effortTint = effortTintColor(effort)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .width(0.8.dp)
                        .height(14.dp)
                        .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
                )
                Box {
                    Row(
                        modifier = Modifier
                            .semantics(mergeDescendants = true) { role = Role.Button }
                            .clickable { showEffortMenu = true }
                            .padding(start = 8.dp, end = 10.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        EffortLevelBars(
                            activeBars = effort.bars,
                            activeColor = effortTint,
                            inactiveColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = effort.shortLabel,
                            color = effortTint,
                            fontSize = TypeScale.caption,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                    ReasoningEffortMenu(
                        expanded = showEffortMenu,
                        supportedEfforts = effortState.supportedEfforts,
                        activeEffort = effortState.activeEffort,
                        isMandatory = effortState.isMandatory,
                        onSelect = { selected ->
                            showEffortMenu = false
                            onSelectEffort(selected)
                        },
                        onDismiss = { showEffortMenu = false }
                    )
                }
            }
        }
    }
}



/**
 * Компактный индикатор режима «только чтение».
 *
 * Нужен именно в шапке: когда агент отказывается удалять или запускать,
 * без пометки это выглядит как поломка, а не как защита, которую включил сам
 * пользователь.
 */
/** Минимальный процент заполнения контекста, начиная с которого бейдж появляется в шапке. */
internal const val CONTEXT_BADGE_MIN_VISIBLE_PERCENT = 65

/** Показываем индикатор заполнения контекста в шапке только когда бюджет реально начинает расходоваться. */
internal fun shouldShowContextBadge(usedChars: Int, budgetChars: Int): Boolean {
    if (usedChars <= 0 || budgetChars <= 0) return false
    val percent = ((usedChars.toFloat() / budgetChars.toFloat()) * 100f).toInt()
    return percent >= CONTEXT_BADGE_MIN_VISIBLE_PERCENT
}

/** Форматирует объём контекста в русской нотации с десятичной запятой и разрядами. */
internal fun formatContextUsageSummary(usedChars: Int, budgetChars: Int): String {
    val safeUsed = usedChars.coerceAtLeast(0)
    val safeBudget = budgetChars.coerceAtLeast(1)
    val usedKb = safeUsed / 1024f
    val budgetKb = kotlin.math.round(safeBudget / 1024f).toInt().coerceAtLeast(1)
    val approxTokens = if (safeUsed > 0) (safeUsed / 4).coerceAtLeast(1) else 0
    val usedKbStr = String.format(java.util.Locale.US, "%.1f", usedKb).replace('.', ',')
    val budgetStr = formatGroupedInt(budgetKb)
    val tokensStr = formatGroupedInt(approxTokens)
    return "$usedKbStr КБ из $budgetStr КБ · ~$tokensStr ток."
}

internal fun formatGroupedInt(value: Int, separator: Char = '\u00A0'): String {
    val digits = value.coerceAtLeast(0).toString()
    if (digits.length <= 3) return digits
    val sb = StringBuilder(digits.length + digits.length / 3)
    val firstGroupLen = digits.length % 3
    var index = 0
    if (firstGroupLen > 0) {
        sb.append(digits, 0, firstGroupLen)
        index = firstGroupLen
    }
    while (index < digits.length) {
        if (sb.isNotEmpty()) sb.append(separator)
        sb.append(digits, index, index + 3)
        index += 3
    }
    return sb.toString()
}

/** Компактный кольцевой индикатор заполнения контекстного окна в шапке чата. */
@Composable
internal fun ContextUsageRingButton(
    contextChars: Int,
    contextBudgetChars: Int,
    compressionThresholdPercent: Int = com.runner.ide.data.AppSettings.DEFAULT_CONTEXT_COMPRESSION_THRESHOLD,
    onClick: () -> Unit
) {
    val budget = contextBudgetChars.coerceAtLeast(1)
    val fraction = (contextChars.toFloat() / budget.toFloat()).coerceIn(0f, 1f)
    val percent = (fraction * 100f).toInt()
    val thresholdFraction = compressionThresholdPercent.coerceIn(50, 95) / 100f
    val warnFraction = (thresholdFraction - 0.12f).coerceAtLeast(0.45f)
    val ringColor = when {
        fraction >= thresholdFraction -> MaterialTheme.colorScheme.error
        fraction >= warnFraction -> StatusWarning
        else -> MaterialTheme.colorScheme.primary
    }
    Row(
        modifier = Modifier
            .clip(RunnerShapes.small)
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(
            modifier = Modifier.size(18.dp),
            contentAlignment = Alignment.Center
        ) {
            CircularProgressIndicator(
                progress = { fraction.coerceAtLeast(0.05f) },
                modifier = Modifier.size(18.dp),
                strokeWidth = 2.2.dp,
                color = ringColor,
                trackColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
            )
        }
        Text(
            text = "$percent%",
            color = if (fraction >= warnFraction) ringColor else MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = TypeScale.micro,
            fontFamily = RobotoMono,
            maxLines = 1
        )
    }
}

@Composable
internal fun ReadOnlyBadge() {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f),
        shape = RunnerShapes.tiny,
        modifier = Modifier.padding(end = 2.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = RunnerIcons.Visibility,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.size(12.dp)
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = "чтение",
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                fontSize = TypeScale.micro,
                fontWeight = FontWeight.Medium
            )
        }
    }
}
