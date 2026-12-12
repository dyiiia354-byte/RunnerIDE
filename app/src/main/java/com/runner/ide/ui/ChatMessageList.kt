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
 * Пустой чат: спокойная центрированная типографика и ряд подсказок
 * над полем ввода. Никаких случайных приветствий и градиентных
 * заставок, которые мешают начать работу.
 */
@Composable
internal fun EmptyChatState(
    settings: AppSettings,
    onSuggestion: (String) -> Unit,
    modifier: Modifier = Modifier
) {

    val defaultSuggestions = listOf(
        EmptyStateSuggestion(
            icon = RunnerIcons.Delete,
            title = "Найти мусор",
            prompt = "Найди мусор: кэш, пустые папки и временные файлы"
        ),
        EmptyStateSuggestion(
            icon = RunnerIcons.VideoLibrary,
            title = "Тяжёлые файлы",
            prompt = "Найди файлы тяжелее 50 МБ: видео, архивы и загрузки"
        ),
        EmptyStateSuggestion(
            icon = RunnerIcons.FolderOpen,
            title = "Разобрать Download",
            prompt = "Разбери папку Download: архивы и свежие файлы"
        ),
        EmptyStateSuggestion(
            icon = RunnerIcons.ContentPaste,
            title = "Буфер обмена",
            prompt = "Прочитай буфер обмена"
        )
    )

    val allSuggestions: List<EmptyStateSuggestion> = run {
        val custom = deduplicateCustomPrompts(
            defaultPrompts = defaultSuggestions.map { it.prompt },
            customPrompts = settings.customPromptSuggestions
        ).map { promptText ->
            EmptyStateSuggestion(
                icon = RunnerIcons.ChatBubble,
                title = if (promptText.length > 24) {
                    promptText.take(24).trimEnd() + "…"
                } else {
                    promptText
                },
                prompt = promptText
            )
        }
        (defaultSuggestions + custom).distinctBy {
            it.title.lowercase() + "_" + it.prompt.lowercase()
        }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(modifier = Modifier.weight(1f))

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Спокойный знак вместо крупного градиентного логотипа:
            // пустой чат не должен выглядеть как рекламный экран.
            Text(
                text = "RUNNER IDE",
                fontFamily = GoogleSans,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 4.sp
            )
            Spacer(modifier = Modifier.height(18.dp))
            Text(
                text = "Чем помочь?",
                fontFamily = GoogleSansDisplay,
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 28.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = (-0.4).sp,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "Код, файлы, терминал и AI-агент в одном месте",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = TypeScale.body,
                lineHeight = 20.sp,
                textAlign = TextAlign.Center
            )
        }

        Spacer(modifier = Modifier.weight(1f))

        if (settings.showPromptSuggestions && allSuggestions.isNotEmpty()) {
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                items(allSuggestions, key = { it.title + "_" + it.prompt }) { suggestion ->
                    EmptyStateChip(
                        suggestion = suggestion,
                        onClick = { onSuggestion(suggestion.prompt) }
                    )
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
        }
    }
}

/**
 * Прежний пустой экран. Включается тумблером «Классический вид чата»:
 * случайное приветствие, крупный знак и мягкое появление.
 */
internal val CLASSIC_GREETING_TEMPLATES = listOf(
    "Чем заняться?",
    "Готов к работе",
    "Что делаем сегодня?",
    "Жду задачу",
    "Готов выполнять",
    "Какой план?",
    "В вашем распоряжении",
    "Система в строю",
    "На связи",
    "Слушаю вас",
    "Что оптимизируем?",
    "Разберёмся с файлами?",
    "Готов к запуску",
    "Терминал наготове",
    "Что запустим?"
)

internal val CLASSIC_LIVE_GREETING_TEMPLATES = listOf(
    "Что сделать на экране?",
    "Автопилот наготове",
    "Какое приложение открыть?",
    "Что найти или нажать?",
    "Жду задачу по экрану",
    "Готов к действиям в системе"
)

@Composable
internal fun ClassicEmptyChatState(
    settings: AppSettings,
    sessionId: String?,
    onSuggestion: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val greeting = remember(sessionId) {
        CLASSIC_GREETING_TEMPLATES.random()
    }

    val context = LocalContext.current
    var resumeTrigger by remember { mutableStateOf(0) }
    val activity = context as? androidx.activity.ComponentActivity
    DisposableEffect(activity) {
        if (activity == null) return@DisposableEffect onDispose {}
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_START) {
                resumeTrigger++
            }
        }
        activity.lifecycle.addObserver(observer)
        onDispose {
            activity.lifecycle.removeObserver(observer)
        }
    }

    val titleAlpha = remember { Animatable(0f) }
    val titleOffsetY = remember { Animatable(14f) }
    val titleScale = remember { Animatable(0.96f) }
    val greetingAlpha = remember { Animatable(0f) }
    val greetingOffsetY = remember { Animatable(10f) }

    LaunchedEffect(sessionId, resumeTrigger, MotionSettings.enabled) {
        if (!MotionSettings.enabled) {
            titleAlpha.snapTo(1f)
            titleOffsetY.snapTo(0f)
            titleScale.snapTo(1f)
            greetingAlpha.snapTo(1f)
            greetingOffsetY.snapTo(0f)
            return@LaunchedEffect
        }
        titleAlpha.snapTo(0f)
        titleOffsetY.snapTo(14f)
        titleScale.snapTo(0.96f)
        greetingAlpha.snapTo(0f)
        greetingOffsetY.snapTo(10f)
        launch {
            titleAlpha.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = 550,
                    easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)
                )
            )
        }
        launch {
            titleOffsetY.animateTo(
                targetValue = 0f,
                animationSpec = tween(
                    durationMillis = 650,
                    easing = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)
                )
            )
        }
        launch {
            titleScale.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = 650,
                    easing = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)
                )
            )
        }
        launch {
            kotlinx.coroutines.delay(80L)
            greetingAlpha.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = 500,
                    easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)
                )
            )
        }
        launch {
            kotlinx.coroutines.delay(80L)
            greetingOffsetY.animateTo(
                targetValue = 0f,
                animationSpec = tween(
                    durationMillis = 600,
                    easing = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)
                )
            )
        }
    }

    val defaultSuggestions = listOf(
        EmptyStateSuggestion(
            icon = RunnerIcons.Delete,
            title = "Очистить кэш",
            prompt = "Найди мусор: кэш, пустые папки и временные файлы",
            isMint = true
        ),
        EmptyStateSuggestion(
            icon = RunnerIcons.VideoLibrary,
            title = "Тяжёлые файлы",
            prompt = "Найди файлы тяжелее 50 МБ: видео, архивы и загрузки"
        ),
        EmptyStateSuggestion(
            icon = RunnerIcons.FolderOpen,
            title = "Разобрать Download",
            prompt = "Разбери папку Download: архивы и свежие файлы",
            isMint = true
        ),
        EmptyStateSuggestion(
            icon = RunnerIcons.ContentPaste,
            title = "Буфер обмена",
            prompt = "Прочитай буфер обмена"
        )
    )

    val allSuggestions: List<EmptyStateSuggestion> = run {
        val custom = deduplicateCustomPrompts(
            defaultPrompts = defaultSuggestions.map { it.prompt },
            customPrompts = settings.customPromptSuggestions
        ).mapIndexed { index, promptText ->
            EmptyStateSuggestion(
                icon = RunnerIcons.ChatBubble,
                title = promptText.take(24),
                prompt = promptText,
                isMint = index % 2 == 1
            )
        }
        (defaultSuggestions + custom).distinctBy {
            it.title.lowercase() + "_" + it.prompt.lowercase()
        }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(modifier = Modifier.weight(1f))

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            run {
                Text(
                    text = "RUNNER IDE",
                    fontFamily = GoogleSansDisplay,
                    fontSize = 32.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 6.sp,
                    modifier = Modifier.graphicsLayer {
                        alpha = titleAlpha.value
                        translationY = titleOffsetY.value * density
                        scaleX = titleScale.value
                        scaleY = titleScale.value
                    },
                    style = TextStyle(
                        brush = Brush.horizontalGradient(
                            colors = listOf(
                                MaterialTheme.colorScheme.primary,
                                MaterialTheme.colorScheme.onSurface.copy(alpha = 0.92f),
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.8f)
                            )
                        ),
                        textAlign = TextAlign.Center
                    )
                )
            }
            Spacer(modifier = Modifier.height(14.dp))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer {
                        alpha = greetingAlpha.value
                        translationY = greetingOffsetY.value * density
                    },
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = greeting,
                    fontFamily = GoogleSansDisplay,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = (-0.4).sp,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Спросите о проекте, коде, файлах или выберите сценарий",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = TypeScale.body,
                    lineHeight = 20.sp,
                    textAlign = TextAlign.Center
                )
            }
        }

        Spacer(modifier = Modifier.weight(1f))

        if (settings.showPromptSuggestions && allSuggestions.isNotEmpty()) {
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                items(allSuggestions, key = { it.title + "_" + it.prompt }) { suggestion ->
                    EmptyStateChip(
                        suggestion = suggestion,
                        onClick = { onSuggestion(suggestion.prompt) },
                        useMint = true
                    )
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
        }
    }
}

internal fun deduplicateCustomPrompts(
    defaultPrompts: List<String>,
    customPrompts: List<String>
): List<String> {
    val seen = defaultPrompts
        .map { it.trim().lowercase() }
        .filter { it.isNotEmpty() }
        .toMutableSet()
    val result = mutableListOf<String>()
    for (raw in customPrompts) {
        val clean = raw.trim()
        if (clean.isEmpty()) continue
        if (seen.add(clean.lowercase())) {
            result += clean
        }
    }
    return result
}

internal data class EmptyStateSuggestion(
    val icon: ImageVector,
    val title: String,
    val prompt: String,
    val isMint: Boolean = false
)

/**
 * Лёгкая плавающая пилюля-подсказка (Pill Chip) с деликатным bounceClick
 * и фирменным акцентом.
 */
@Composable
internal fun EmptyStateChip(
    suggestion: EmptyStateSuggestion,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    useMint: Boolean = false
) {
    val haptic = LocalHapticFeedback.current
    val accent = if (useMint && suggestion.isMint) {
        SecondaryMint
    } else {
        MaterialTheme.colorScheme.primary
    }

    val handleClick = {
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        onClick()
    }

    Row(
        modifier = modifier
            .heightIn(min = accessibleMinHeight())
            .clip(RunnerShapes.pill)
            .bounceClick(scaleDown = 0.96f, onClick = handleClick)
            .semantics(mergeDescendants = true) {
                role = Role.Button
                onClick {
                    handleClick()
                    true
                }
            }
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .border(
                BorderStroke(
                    0.6.dp,
                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                ),
                RunnerShapes.pill
            )
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = suggestion.icon,
            contentDescription = null,
            tint = accent,
            modifier = Modifier.size(15.dp)
        )
        Spacer(modifier = Modifier.width(7.dp))
        Text(
            text = suggestion.title,
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = TypeScale.label,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
    }
}

/** Кнопка возврата к последнему сообщению, когда пользователь ушёл в историю. */
@Composable
internal fun ScrollToBottomButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        modifier = modifier.size(accessibleTouchSize(40.dp)),
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(
            0.6.dp,
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
        ),
        shadowElevation = 4.dp
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = RunnerIcons.KeyboardArrowDown,
                contentDescription = "К последнему сообщению",
                modifier = Modifier.size(20.dp)
            )
        }
    }
}
