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

import android.app.Activity
import androidx.compose.ui.res.stringResource
import com.runner.ide.R
import com.runner.ide.data.SettingsBackupManager
import com.runner.ide.util.LocaleHelper

@Composable
internal fun AppearanceSettings(viewModel: MainViewModel) {
    val appSettings by viewModel.settings.collectAsState()
    val themeConfig by viewModel.themeConfig.collectAsState()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var permissionRefreshTick by remember { mutableStateOf(0) }
    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                permissionRefreshTick++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        permissionRefreshTick++
        if (isGranted) {
            viewModel.updateSettings(appSettings.copy(notifyOnCompletion = true))
        } else {
            Toast.makeText(context, "Требуется разрешение на отправку уведомлений", Toast.LENGTH_SHORT).show()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(Spacing.lg)
    ) {
        SettingsGroup("Тема") {
            LanguageSwitcherCard()
        ThemeSettingsContent(
                themeConfig = themeConfig,
                onModeChange = { viewModel.setThemeMode(it) },
                onSourceChange = { viewModel.setColorSource(it) },
                onSeedColorChange = { viewModel.setCustomSeedColor(it) },
                onAmoledChange = { viewModel.setAmoled(it) }
            )
        }

        SettingsGroup("Интерфейс") {
            Column(modifier = Modifier.padding(14.dp)) {
                Text(
                    text = "Масштаб текста",
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = TypeScale.body,
                    fontWeight = FontWeight.Medium
                )
                Spacer(modifier = Modifier.height(10.dp))
                SegmentedChips(
                    options = AppSettings.TEXT_SCALES.map { scale ->
                        scale to "${(scale * 100).roundToInt()}%"
                    },
                    selected = appSettings.textScale,
                    onSelect = { viewModel.updateSettings(appSettings.copy(textScale = it)) }
                )
            }
            SettingsDivider()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Детали вызовов инструментов",
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = TypeScale.body
                    )
                    Text(
                        text = "Показывать аргументы и результат инструментов",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = TypeScale.caption
                    )
                }
                Switch(
                    checked = appSettings.showToolDetails,
                    onCheckedChange = {
                        viewModel.updateSettings(appSettings.copy(showToolDetails = it))
                    },
                    colors = runnerSwitchColors()
                )
            }

            SettingsDivider()

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Статистика ответов",
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = TypeScale.body
                    )
                    Text(
                        text = "Тайминги, токены и скорость ответа",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = TypeScale.caption
                    )
                }
                Switch(
                    checked = appSettings.showStats,
                    onCheckedChange = {
                        viewModel.updateSettings(appSettings.copy(showStats = it))
                    },
                    colors = runnerSwitchColors()
                )
            }

            SettingsDivider()

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Плавные анимации",
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = TypeScale.body
                    )
                    Text(
                        text = "Пружинные переходы экранов и карточек. Выключите для полного отключения",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = TypeScale.caption
                    )
                }
                Switch(
                    checked = appSettings.motionEnabled,
                    onCheckedChange = {
                        viewModel.updateSettings(appSettings.copy(motionEnabled = it))
                    },
                    colors = runnerSwitchColors()
                )
            }

            SettingsDivider()

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Улучшенная доступность",
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = TypeScale.body
                    )
                    Text(
                        text = "Крупные зоны нажатия и подсказки для TalkBack",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = TypeScale.caption
                    )
                }
                Switch(
                    checked = appSettings.accessibilityEnhanced,
                    onCheckedChange = {
                        viewModel.updateSettings(appSettings.copy(accessibilityEnhanced = it))
                    },
                    colors = runnerSwitchColors()
                )
            }

            SettingsDivider()

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Классический вид чата",
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = TypeScale.body
                    )
                    Text(
                        text = "Вернуть прежний пустой экран и оформление сообщений",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = TypeScale.caption
                    )
                }
                Switch(
                    checked = appSettings.chatClassicLook,
                    onCheckedChange = {
                        viewModel.updateSettings(appSettings.copy(chatClassicLook = it))
                    },
                    colors = runnerSwitchColors()
                )
            }

            SettingsDivider()

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Не гасить экран во время работы",
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = TypeScale.body
                    )
                    Text(
                        text = "Экран остаётся включённым, пока агент выполняет шаги задачи",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = TypeScale.caption
                    )
                }
                Switch(
                    checked = appSettings.keepScreenOnWhileRunning,
                    onCheckedChange = {
                        viewModel.updateSettings(appSettings.copy(keepScreenOnWhileRunning = it))
                    },
                    colors = runnerSwitchColors()
                )
            }

            SettingsDivider()

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Enter отправляет сообщение",
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = TypeScale.body
                    )
                    Text(
                        text = if (appSettings.sendOnEnter) {
                            "Enter отправляет запрос, Shift+Enter переносит строку"
                        } else {
                            "Enter переносит строку, отправка по кнопке со стрелкой"
                        },
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = TypeScale.caption
                    )
                }
                Switch(
                    checked = appSettings.sendOnEnter,
                    onCheckedChange = {
                        viewModel.updateSettings(appSettings.copy(sendOnEnter = it))
                    },
                    colors = runnerSwitchColors()
                )
            }

            SettingsDivider()

            val notificationsPermissionGranted = remember(context, permissionRefreshTick) {
                Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                        ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.POST_NOTIFICATIONS
                        ) == PackageManager.PERMISSION_GRANTED
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Уведомления о завершении задач",
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = TypeScale.body
                    )
                    Text(
                        text = when {
                            !appSettings.notifyOnCompletion -> "Уведомления выключены"
                            !notificationsPermissionGranted ->
                                "Включены, но разрешение не выдано: уведомления не придут"
                            else -> "Системное уведомление, если приложение свёрнуто или требуется подтверждение"
                        },
                        color = if (appSettings.notifyOnCompletion && !notificationsPermissionGranted) {
                            StatusWarning
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        fontSize = TypeScale.caption
                    )
                }
                Switch(
                    checked = appSettings.notifyOnCompletion,
                    onCheckedChange = { enabled ->
                        if (enabled) {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                val hasPermission = ContextCompat.checkSelfPermission(
                                    context,
                                    Manifest.permission.POST_NOTIFICATIONS
                                ) == PackageManager.PERMISSION_GRANTED
                                if (!hasPermission) {
                                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    return@Switch
                                }
                            }
                            viewModel.updateSettings(appSettings.copy(notifyOnCompletion = true))
                        } else {
                            viewModel.updateSettings(appSettings.copy(notifyOnCompletion = false))
                        }
                    },
                    colors = runnerSwitchColors()
                )
            }

            SettingsDivider()

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Терминальный фон",
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = TypeScale.body
                    )
                    Text(
                        text = "Символы кода и терминала мягко парят на фоне главного экрана",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = TypeScale.caption
                    )
                }
                Switch(
                    checked = appSettings.terminalAmbientEnabled,
                    onCheckedChange = {
                        viewModel.updateSettings(appSettings.copy(terminalAmbientEnabled = it))
                    },
                    colors = runnerSwitchColors()
                )
            }

            SettingsDivider()

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Подсказки сценариев",
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = TypeScale.body
                    )
                    Text(
                        text = "Отображать быстрые сценарии над полем ввода",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = TypeScale.caption
                    )
                }
                Switch(
                    checked = appSettings.showPromptSuggestions,
                    onCheckedChange = {
                        viewModel.updateSettings(appSettings.copy(showPromptSuggestions = it))
                    },
                    colors = runnerSwitchColors()
                )
            }

            SettingsDivider()

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Подсказки после ответа",
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = TypeScale.body
                    )
                    Text(
                        text = "Контекстные чипы продолжения под последним ответом ИИ.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = TypeScale.caption
                    )
                }
                Switch(
                    checked = appSettings.showFollowUpSuggestions,
                    onCheckedChange = {
                        viewModel.updateSettings(appSettings.copy(showFollowUpSuggestions = it))
                    },
                    colors = runnerSwitchColors()
                )
            }

            SettingsDivider()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Звук готовности ответа",
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = TypeScale.body
                    )
                    Text(
                        text = "Тихий сигнал, когда ИИ завершает генерацию или задачу агента.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = TypeScale.caption
                    )
                }
                Switch(
                    checked = appSettings.completionSoundEnabled,
                    onCheckedChange = {
                        viewModel.updateSettings(appSettings.copy(completionSoundEnabled = it))
                    },
                    colors = runnerSwitchColors()
                )
            }

            if (appSettings.showPromptSuggestions) {
                SettingsDivider()
                CustomSuggestionsManager(
                    customSuggestions = appSettings.customPromptSuggestions,
                    onAddSuggestion = { newSuggestion ->
                        val updated = mergeUniqueSuggestion(
                            existing = appSettings.customPromptSuggestions,
                            candidate = newSuggestion
                        )
                        if (updated.size == appSettings.customPromptSuggestions.size) {
                            Toast.makeText(context, "Такой сценарий уже добавлен", Toast.LENGTH_SHORT).show()
                        } else {
                            viewModel.updateSettings(appSettings.copy(customPromptSuggestions = updated))
                        }
                    },
                    onRemoveSuggestion = { indexToRemove ->
                        val updated = appSettings.customPromptSuggestions.toMutableList().apply {
                            if (indexToRemove in indices) removeAt(indexToRemove)
                        }
                        viewModel.updateSettings(appSettings.copy(customPromptSuggestions = updated))
                    }
                )
            }
        }

        TtsSettingsCard(viewModel = viewModel, appSettings = appSettings)

        VibrationSettingsCard(viewModel = viewModel, appSettings = appSettings)

    }
}

@Composable
internal fun LanguageSwitcherCard() {
    val context = LocalContext.current
    var currentLang by remember { mutableStateOf(LocaleHelper.getSavedLanguage(context)) }
    val options = listOf(
        LocaleHelper.LANG_SYSTEM to stringResource(R.string.settings_language_system),
        LocaleHelper.LANG_EN to stringResource(R.string.settings_language_en),
        LocaleHelper.LANG_RU to stringResource(R.string.settings_language_ru)
    )
    SettingsGroup(title = stringResource(R.string.settings_language_title)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = stringResource(R.string.settings_language_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            SegmentedChips(
                options = options,
                selected = currentLang,
                onSelect = { code ->
                    if (code != currentLang) {
                        currentLang = code
                        LocaleHelper.saveLanguage(context, code)
                        (context as? Activity)?.recreate()
                    }
                }
            )
        }
    }
}
