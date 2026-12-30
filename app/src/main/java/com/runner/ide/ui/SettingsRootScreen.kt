package com.runner.ide.ui

import android.Manifest
import android.app.role.RoleManager
import android.content.ComponentName
import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.text.selection.SelectionContainer
import com.runner.ide.util.CrashReportManager
import android.service.voice.VoiceInteractionService
import androidx.compose.runtime.DisposableEffect
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.Uri
import android.os.Build
import android.widget.Toast
import com.runner.ide.util.StoragePathUtils
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.runner.ide.data.AppSettings
import com.runner.ide.data.AppThemeMode
import com.runner.ide.data.ColorSource
import com.runner.ide.ui.theme.SecondaryMint
import com.runner.ide.data.ConnectionTestResult
import com.runner.ide.data.ConnectionDiagnosis
import com.runner.ide.data.Provider
import com.runner.ide.data.ProviderStore
import com.runner.ide.data.ThemeConfig
import com.runner.ide.tools.RootChecker
import com.runner.ide.tools.ShizukuBridge
import com.runner.ide.tools.ShellLog
import com.runner.ide.tools.TermuxBridge
import com.runner.ide.tools.ToolDispatcher
import com.runner.ide.tools.TrashStore
import com.runner.ide.ui.components.DONATE_GITHUB_REPO
import com.runner.ide.ui.components.DONATE_TG_CHANNEL
import com.runner.ide.ui.components.DONATE_TIKTOK
import com.runner.ide.ui.components.BrandLogoOrMonogram
import com.runner.ide.ui.components.ProviderLogos
import com.runner.ide.ui.components.RunnerIcons
import com.runner.ide.ui.components.openExternalUrl
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import com.runner.ide.ui.theme.MotionTokens
import com.runner.ide.ui.theme.StatusSuccess
import com.runner.ide.ui.theme.RunnerShapes
import com.runner.ide.ui.theme.Spacing
import com.runner.ide.ui.theme.StatusWarning
import com.runner.ide.ui.theme.TypeScale
import com.runner.ide.ui.theme.accessibleMinHeight
import com.runner.ide.ui.theme.bounceClick
import com.runner.ide.ui.theme.bounceOnPress
import com.runner.ide.util.PluralUtils
import kotlinx.coroutines.launch
import java.net.URI
import java.util.Locale
import kotlin.math.roundToInt


internal data class SearchableSetting(
    val title: String,
    val section: String,
    val description: String,
    val icon: ImageVector? = null,
    val route: SettingsRoute? = null,
    val onClick: (() -> Unit)? = null
)

@Composable
internal fun SettingsRoot(
    viewModel: MainViewModel,
    onNavigate: (SettingsRoute) -> Unit
) {
    val providers by viewModel.providers.collectAsState()
    val activeProvider by viewModel.activeProvider.collectAsState()
    val appSettings by viewModel.settings.collectAsState()
    val hasStorage by viewModel.hasStoragePermission.collectAsState()
    val hasAudio by viewModel.hasAudioPermission.collectAsState()
    var showChangelog by remember { mutableStateOf(false) }
    val allPermissionsGranted = hasStorage && hasAudio
    val securitySummary = when {
        appSettings.secureScreenMode && appSettings.hideNotificationPreviews ->
            "Экран и уведомления защищены"
        appSettings.secureScreenMode || appSettings.hideNotificationPreviews ->
            "Часть защиты включена"
        else -> "Всё выключено"
    }
    val customCommands by viewModel.customCommands.collectAsState()
    val context = LocalContext.current

    var searchQuery by remember { mutableStateOf("") }
    val activeModelLogo = remember(
        activeProvider?.activeModel,
        activeProvider?.id,
        activeProvider?.name,
        activeProvider?.baseUrl
    ) {
        activeProvider?.let { p ->
            ProviderLogos.forModelOrProvider(
                modelId = p.activeModel,
                providerId = p.id,
                providerName = p.name,
                baseUrl = p.baseUrl
            )
        }
    }

    val searchableItems = listOf(
        SearchableSetting(
            title = "Провайдеры и ключи",
            section = "Провайдеры",
            description = "Ключей: ${providers.count { it.apiKey.isNotBlank() }} · Активен: ${activeProvider?.name ?: "не выбран"}",
            icon = RunnerIcons.VpnKey,
            route = SettingsRoute.Providers
        ),
        SearchableSetting(
            title = "Модель",
            section = "Провайдеры",
            description = formatModelName(activeProvider?.activeModel.orEmpty()).ifEmpty { "Выбрать модель" },
            icon = activeModelLogo ?: RunnerIcons.Layers,
            route = SettingsRoute.Providers
        ),
        SearchableSetting(
            title = "Профили инструкций",
            section = "Агент · Поведение",
            description = "Пресеты системного промпта и свои инструкции",
            icon = RunnerIcons.Terminal,
            route = SettingsRoute.AgentBehavior
        ),
        SearchableSetting(
            title = "Температура и лимиты",
            section = "Агент · Поведение",
            description = "${appSettings.temperature} · ${if (appSettings.maxSteps == 0) "Без лимита" else PluralUtils.steps(appSettings.maxSteps)}",
            icon = RunnerIcons.Tune,
            route = SettingsRoute.AgentBehavior
        ),
        SearchableSetting(
            title = "Планирование шагов",
            section = "Агент · Поведение",
            description = if (appSettings.planningEnabled) "Включено" else "Выключено",
            icon = RunnerIcons.CheckCircle,
            route = SettingsRoute.AgentBehavior
        ),
        SearchableSetting(
            title = "Бюджет контекста",
            section = "Агент · Поведение",
            description = when {
                appSettings.contextBudgetChars >= 1_000_000 -> "${appSettings.contextBudgetChars / 1_000_000}M символов"
                else -> "${appSettings.contextBudgetChars / 1000}K символов"
            },
            icon = RunnerIcons.Tune,
            route = SettingsRoute.AgentBehavior
        ),
        SearchableSetting(
            title = "Рабочая папка проекта",
            section = "Агент · Рабочая папка",
            description = appSettings.defaultWorkingDir.takeIf { it.isNotBlank() } ?: "Вся память",
            icon = RunnerIcons.FolderSpecial,
            route = SettingsRoute.AgentWorkspace
        ),
        SearchableSetting(
            title = "Подтверждения и сухой прогон",
            section = "Агент · Инструменты",
            description = if (appSettings.confirmDangerous) "Подтверждение опасных действий" else "Без подтверждений",
            icon = RunnerIcons.Warning,
            route = SettingsRoute.AgentTools
        ),
        SearchableSetting(
            title = "Shell, root и мосты",
            section = "Агент · Инструменты",
            description = "Shell, root, Termux и Shizuku",
            icon = RunnerIcons.Terminal,
            route = SettingsRoute.AgentTools
        ),
        SearchableSetting(
            title = "Termux-мост",
            section = "Агент · Инструменты",
            description = TermuxBridge.status(context),
            icon = RunnerIcons.Terminal,
            route = SettingsRoute.AgentTools
        ),
        SearchableSetting(
            title = "Shizuku-мост",
            section = "Агент · Инструменты",
            description = if (ShizukuBridge.isInstalled(context)) "Установлен, работает через rish" else "Не установлен",
            icon = RunnerIcons.Terminal,
            route = SettingsRoute.AgentTools
        ),
        SearchableSetting(
            title = "Журнал shell-команд",
            section = "Агент · Инструменты",
            description = "Выполненные и отклонённые команды",
            icon = RunnerIcons.Terminal,
            route = SettingsRoute.ShellLog
        ),
        SearchableSetting(
            title = "Свои команды",
            section = "Агент",
            description = if (customCommands.isEmpty()) "Нет команд" else "Сохранено: ${PluralUtils.commands(customCommands.size)}",
            icon = RunnerIcons.Terminal,
            route = SettingsRoute.Commands
        ),
        SearchableSetting(
            title = "Разрешения и доступы",
            section = "Доступы",
            description = if (allPermissionsGranted) "Все разрешения выданы" else "Требуется настройка",
            icon = RunnerIcons.FolderOpen,
            route = SettingsRoute.Access
        ),
        SearchableSetting(
            title = "Безопасность",
            section = "Безопасность",
            description = securitySummary,
            icon = RunnerIcons.Security,
            route = SettingsRoute.Security
        ),
        SearchableSetting(
            title = "Скрывать в недавних (FLAG_SECURE)",
            section = "Безопасность",
            description = if (appSettings.secureScreenMode) "Включено" else "Выключено",
            icon = RunnerIcons.VisibilityOff,
            route = SettingsRoute.Security
        ),
        SearchableSetting(
            title = "Скрывать текст в уведомлениях",
            section = "Безопасность",
            description = if (appSettings.hideNotificationPreviews) "Включено" else "Выключено",
            icon = RunnerIcons.VisibilityOff,
            route = SettingsRoute.Security
        ),
        SearchableSetting(
            title = "Тема и AMOLED",
            section = "Внешний вид",
            description = "Тёмная/светлая тема, динамический цвет, чистый чёрный",
            icon = RunnerIcons.FormatPaint,
            route = SettingsRoute.Appearance
        ),
        SearchableSetting(
            title = "Масштаб текста",
            section = "Внешний вид",
            description = "${(appSettings.textScale * 100).roundToInt()}%",
            icon = RunnerIcons.Tune,
            route = SettingsRoute.Appearance
        ),
        SearchableSetting(
            title = "Детали вызовов инструментов",
            section = "Внешний вид",
            description = if (appSettings.showToolDetails) "Показываются" else "Скрыты",
            icon = RunnerIcons.Terminal,
            route = SettingsRoute.Appearance
        ),
        SearchableSetting(
            title = "Статистика ответов",
            section = "Внешний вид",
            description = if (appSettings.showStats) "Показывается" else "Скрыта",
            icon = RunnerIcons.Tune,
            route = SettingsRoute.Appearance
        ),
        SearchableSetting(
            title = "Плавные анимации",
            section = "Внешний вид",
            description = if (appSettings.motionEnabled) "Включены" else "Выключены",
            icon = RunnerIcons.PlayCircle,
            route = SettingsRoute.Appearance
        ),
        SearchableSetting(
            title = "Улучшенная доступность",
            section = "Внешний вид",
            description = if (appSettings.accessibilityEnhanced) "Крупные зоны нажатия включены" else "Выключена",
            icon = RunnerIcons.TouchApp,
            route = SettingsRoute.Appearance
        ),
        SearchableSetting(
            title = "Классический вид чата",
            section = "Внешний вид",
            description = if (appSettings.chatClassicLook) "Включён" else "Новый спокойный вид",
            icon = RunnerIcons.ChatBubble,
            route = SettingsRoute.Appearance
        ),
        SearchableSetting(
            title = "Не гасить экран во время работы",
            section = "Внешний вид",
            description = if (appSettings.keepScreenOnWhileRunning) "Включено" else "Стандартный таймаут",
            icon = RunnerIcons.Visibility,
            route = SettingsRoute.Appearance
        ),
        SearchableSetting(
            title = "Enter отправляет сообщение",
            section = "Внешний вид",
            description = if (appSettings.sendOnEnter) "Enter отправляет" else "Enter переносит строку",
            icon = RunnerIcons.Edit,
            route = SettingsRoute.Appearance
        ),
        SearchableSetting(
            title = "Уведомления о завершении задач",
            section = "Внешний вид",
            description = if (appSettings.notifyOnCompletion) "Включены" else "Выключены",
            icon = RunnerIcons.SmartToy,
            route = SettingsRoute.Appearance
        ),
        SearchableSetting(
            title = "Озвучка ответов (TTS)",
            section = "Внешний вид",
            description = if (appSettings.autoSpeakResponses) "Автоозвучка включена" else "Только по кнопке",
            icon = RunnerIcons.VolumeUp,
            route = SettingsRoute.Appearance
        ),
        SearchableSetting(
            title = "Вибрация и тактильный отклик",
            section = "Внешний вид",
            description = if (appSettings.hapticEnabled) "Включена" else "Выключена",
            icon = RunnerIcons.Tune,
            route = SettingsRoute.Appearance
        ),
        SearchableSetting(
            title = "Сеть и прокси",
            section = "Сеть",
            description = if (appSettings.reverseProxyUrl.isBlank()) "Прямое подключение" else appSettings.reverseProxyUrl,
            icon = RunnerIcons.Refresh,
            route = SettingsRoute.Network
        ),
        SearchableSetting(
            title = "Таймауты сети",
            section = "Сеть",
            description = "Подключение ${appSettings.connectTimeoutSeconds}с · Ответ ${appSettings.responseTimeoutSeconds}с",
            icon = RunnerIcons.Tune,
            route = SettingsRoute.Network
        ),
        SearchableSetting(
            title = "Кастомные заголовки",
            section = "Сеть",
            description = if (appSettings.customHeaders.isNotBlank()) "Заданы" else "Не заданы",
            icon = RunnerIcons.Terminal,
            route = SettingsRoute.Network
        ),
        SearchableSetting(
            title = "Диагностика и отчёт",
            section = "Диагностика",
            description = "Отчёт о сбое и журнал shell",
            icon = RunnerIcons.BugReport,
            route = SettingsRoute.Diagnostics
        ),
        SearchableSetting(
            title = "Корзина удалённых файлов",
            section = "Данные",
            description = "Восстановление файлов и очистка",
            icon = RunnerIcons.Undo,
            route = SettingsRoute.Data
        ),
        SearchableSetting(
            title = "Расход и лимиты",
            section = "Данные",
            description = "Токены, запросы и баланс провайдера",
            icon = RunnerIcons.NetworkCheck,
            route = SettingsRoute.Usage
        ),
        SearchableSetting(
            title = "Поддержать проект",
            section = "О приложении",
            description = "TON и Telegram Stars",
            icon = RunnerIcons.Favorite,
            route = SettingsRoute.About
        ),
        SearchableSetting(
            title = "Telegram-канал",
            section = "О приложении",
            description = "@runner_agent: новости разработки",
            icon = RunnerIcons.Telegram,
            onClick = { openExternalUrl(context, DONATE_TG_CHANNEL) }
        ),
        SearchableSetting(
            title = "TikTok",
            section = "О приложении",
            description = "@runner_agent",
            icon = RunnerIcons.MusicNote,
            onClick = { openExternalUrl(context, DONATE_TIKTOK) }
        ),
        SearchableSetting(
            title = "Сбросить все настройки",
            section = "О приложении",
            description = "К заводским значениям",
            icon = RunnerIcons.RestartAlt,
            route = SettingsRoute.About
        )
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(Spacing.lg)
    ) {
        // Поле поиска настроек
        BasicTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            modifier = Modifier
                .fillMaxWidth()
                .clip(RunnerShapes.medium)
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .border(
                    BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
                    RunnerShapes.medium
                ),
            textStyle = TextStyle(
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = TypeScale.label
            ),
            singleLine = true,
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            decorationBox = { innerTextField ->
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = RunnerIcons.Search,
                        contentDescription = "Поиск",
                        tint = MaterialTheme.colorScheme.outline,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Box(modifier = Modifier.weight(1f)) {
                        if (searchQuery.isEmpty()) {
                            Text(
                                text = "Поиск по настройкам…",
                                color = MaterialTheme.colorScheme.outline,
                                fontSize = TypeScale.label
                            )
                        }
                        innerTextField()
                    }
                    if (searchQuery.isNotEmpty()) {
                        IconButton(
                            onClick = { searchQuery = "" },
                            modifier = Modifier.size(24.dp)
                        ) {
                            Icon(
                                imageVector = RunnerIcons.Close,
                                contentDescription = "Очистить",
                                tint = MaterialTheme.colorScheme.outline,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }
        )

        val trimmedQuery = searchQuery.trim()
        if (trimmedQuery.isNotEmpty()) {
            val matches = remember(trimmedQuery, searchableItems) {
                searchableItems.filter {
                    it.title.contains(trimmedQuery, ignoreCase = true) ||
                    it.section.contains(trimmedQuery, ignoreCase = true) ||
                    it.description.contains(trimmedQuery, ignoreCase = true)
                }
            }

            if (matches.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Ничего не найдено по запросу «$trimmedQuery»",
                        color = MaterialTheme.colorScheme.outline,
                        fontSize = TypeScale.label
                    )
                }
            } else {
                SettingsGroup("Найдено (${matches.size})") {
                    matches.forEachIndexed { index, item ->
                        if (index > 0) SettingsDivider()
                        SettingsRow(
                            label = item.title,
                            value = "${item.section} · ${item.description}",
                            onClick = {
                                if (item.route != null) {
                                    onNavigate(item.route)
                                } else {
                                    item.onClick?.invoke()
                                    searchQuery = ""
                                }
                            },
                            icon = item.icon
                        )
                    }
                }
            }
        } else {
            // Обзор: только статусы и короткие переходы, без простыни тумблеров.
            SettingsGroup("Провайдеры") {
            val keysCount = providers.count { it.apiKey.isNotBlank() }
            SettingsRow(
                label = "Провайдеры и ключи",
                value = "Ключей: $keysCount · Активен: ${activeProvider?.name ?: "не выбран"}",
                onClick = { onNavigate(SettingsRoute.Providers) },
                icon = RunnerIcons.VpnKey
            )
            SettingsDivider()
            SettingsRow(
                label = "Модель",
                value = formatModelName(activeProvider?.activeModel.orEmpty()).ifEmpty { "Выбрать модель" },
                onClick = { onNavigate(SettingsRoute.Providers) },
                icon = activeModelLogo ?: RunnerIcons.Layers
            )
            SettingsDivider()
            SettingsRow(
                label = "Сеть и прокси",
                value = if (appSettings.reverseProxyUrl.isBlank()) {
                    "Прямое подключение · ${appSettings.connectTimeoutSeconds}/${appSettings.responseTimeoutSeconds} с"
                } else {
                    appSettings.reverseProxyUrl
                },
                onClick = { onNavigate(SettingsRoute.Network) },
                icon = RunnerIcons.Refresh
            )
        }

        SettingsGroup("Агент") {
            SettingsRow(
                label = "Поведение",
                value = "${appSettings.temperature} · " +
                        if (appSettings.maxSteps == 0) "Без лимита" else PluralUtils.steps(appSettings.maxSteps),
                onClick = { onNavigate(SettingsRoute.AgentBehavior) },
                icon = RunnerIcons.Tune
            )
            SettingsDivider()
            SettingsRow(
                label = "Инструменты и доступ",
                value = if (appSettings.readOnlyMode) {
                    "Только чтение"
                } else if (appSettings.confirmDangerous) {
                    "Подтверждения включены"
                } else {
                    "Без подтверждений"
                },
                onClick = { onNavigate(SettingsRoute.AgentTools) },
                icon = RunnerIcons.Terminal
            )
            SettingsDivider()
            SettingsRow(
                label = "Рабочая папка",
                value = appSettings.defaultWorkingDir
                    .takeIf { it.isNotBlank() }
                    ?.trimEnd('/')
                    ?.substringAfterLast('/')
                    ?.takeIf { it.isNotEmpty() }
                    ?: "Вся память",
                onClick = { onNavigate(SettingsRoute.AgentWorkspace) },
                icon = RunnerIcons.FolderSpecial
            )
            SettingsDivider()
            SettingsRow(
                label = "Свои команды",
                value = if (customCommands.isEmpty()) "Нет команд" else PluralUtils.commands(customCommands.size),
                onClick = { onNavigate(SettingsRoute.Commands) },
                icon = RunnerIcons.Terminal
            )
            SettingsDivider()
            SettingsRow(
                label = "Скиллы (SKILL.md)",
                value = "Claude / OpenCode",
                onClick = { onNavigate(SettingsRoute.Skills) },
                icon = RunnerIcons.Lightbulb
            )
            SettingsDivider()
            SettingsRow(
                label = "Постоянная память",
                value = "Markdown-темы",
                onClick = { onNavigate(SettingsRoute.Memory) },
                icon = RunnerIcons.Article
            )
            SettingsDivider()
            SettingsRow(
                label = "MCP-серверы",
                value = "Внешние инструменты",
                onClick = { onNavigate(SettingsRoute.McpServers) },
                icon = RunnerIcons.Public
            )
            SettingsDivider()
            SettingsRow(
                label = "Мастер Termux / Shizuku",
                value = "Подключение среды",
                onClick = { onNavigate(SettingsRoute.TermuxSetup) },
                icon = RunnerIcons.Code
            )
        }

        SettingsGroup("Доступы") {
            SettingsRow(
                label = "Разрешения и доступы",
                value = if (allPermissionsGranted) "все выданы" else "настроить",
                valueColor = if (allPermissionsGranted) StatusSuccess else StatusWarning,
                onClick = { onNavigate(SettingsRoute.Access) },
                icon = RunnerIcons.FolderOpen
            )
        }

        SettingsGroup("Безопасность") {
            SettingsRow(
                label = "Защита экрана и уведомлений",
                value = securitySummary,
                onClick = { onNavigate(SettingsRoute.Security) },
                icon = RunnerIcons.Security
            )
            SettingsDivider()
            SettingsRow(
                label = "Панель приватности и инспектор запросов",
                value = "Отправленные файлы и сырой JSON API",
                onClick = { onNavigate(SettingsRoute.PrivacyInspector) },
                icon = RunnerIcons.Visibility
            )
        }

        SettingsGroup("Внешний вид") {
            SettingsRow(
                label = "Тема, голос и интерфейс",
                value = "Тема, озвучка, вибрация, подсказки",
                onClick = { onNavigate(SettingsRoute.Appearance) },
                icon = RunnerIcons.FormatPaint
            )
        }

        SettingsGroup("Данные") {
            SettingsRow(
                label = "Расход и лимиты",
                value = "Токены, запросы и баланс",
                onClick = { onNavigate(SettingsRoute.Usage) },
                icon = RunnerIcons.NetworkCheck
            )
            SettingsDivider()
            SettingsRow(
                label = "Корзина файлов",
                value = "Восстановление и очистка",
                onClick = { onNavigate(SettingsRoute.Data) },
                icon = RunnerIcons.Undo
            )
        }

        SettingsGroup("Диагностика") {
            SettingsRow(
                label = "Диагностика и журналы",
                value = "Отчёт о сбое и журнал shell",
                onClick = { onNavigate(SettingsRoute.Diagnostics) },
                icon = RunnerIcons.BugReport
            )
        }

        SettingsGroup("О приложении") {
            SettingsRow(
                label = "Что нового",
                value = "История обновлений Runner IDE",
                onClick = { showChangelog = true },
                icon = RunnerIcons.Article
            )
            SettingsDivider()
            SettingsRow(
                label = "О проекте, атрибуция и сброс",
                value = "Runner IDE",
                onClick = { onNavigate(SettingsRoute.About) },
                icon = RunnerIcons.Info
            )
        }
        }

        Spacer(modifier = Modifier.height(12.dp))
    }
    if (showChangelog) {
        ChangelogBottomSheet(onDismiss = { showChangelog = false })
    }
}
