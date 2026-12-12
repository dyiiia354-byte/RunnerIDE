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


/**
 * Мосты в Termux и Shizuku. Это отдельный уровень доступа: команды уходят
 * не в песочницу Android, а в полноценное окружение Termux.
 */
@Composable
internal fun BridgeSettings(
    viewModel: MainViewModel,
    appSettings: AppSettings
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var bridgeRefreshTick by remember { mutableStateOf(0) }
    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                bridgeRefreshTick++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val termuxInstalled = remember(context, bridgeRefreshTick) { TermuxBridge.isInstalled(context) }
    val termuxPermission = remember(context, bridgeRefreshTick) { TermuxBridge.hasRunCommandPermission(context) }
    val termuxStatusText = remember(context, bridgeRefreshTick) { TermuxBridge.status(context) }
    val shizukuInstalled = remember(context, bridgeRefreshTick) { ShizukuBridge.isInstalled(context) }
    var showTermuxWarning by remember { mutableStateOf(false) }
    var showShizukuWarning by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var termuxTesting by remember { mutableStateOf(false) }
    var shizukuTesting by remember { mutableStateOf(false) }

    fun launchPackage(packageName: String) {
        try {
            val intent = context.packageManager.getLaunchIntentForPackage(packageName)
            if (intent != null) {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
            } else {
                Toast.makeText(context, "Приложение не найдено", Toast.LENGTH_SHORT).show()
            }
        } catch (_: Exception) {
            Toast.makeText(context, "Не удалось открыть приложение", Toast.LENGTH_SHORT).show()
        }
    }

    SettingsGroup("Мосты и доступ") {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Termux-мост",
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = TypeScale.body,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = termuxStatusText,
                        color = if (termuxInstalled && termuxPermission) {
                            StatusSuccess
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        fontSize = TypeScale.caption
                    )
                }
                Switch(
                    checked = appSettings.termuxEnabled,
                    onCheckedChange = { checked ->
                        if (checked) {
                            showTermuxWarning = true
                        } else {
                            viewModel.updateSettings(
                                appSettings.copy(
                                    termuxEnabled = false,
                                    shizukuEnabled = false
                                )
                            )
                        }
                    },
                    colors = runnerSwitchColors()
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Даёт pkg, apt, python, ffmpeg и настоящий bash. Нужен Termux " +
                        "с F-Droid или GitHub, allow-external-apps=true в termux.properties " +
                        "и разрешение Runner «Run commands in Termux environment».",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = TypeScale.caption,
                lineHeight = 16.sp
            )
            if (appSettings.termuxEnabled) {
                Text(
                    text = "Команды Termux могут ставить пакеты и менять файлы Termux " +
                            "и общей памяти. Абсолютные запреты и защита данных приложений " +
                            "всё равно действуют.",
                    color = StatusWarning,
                    fontSize = TypeScale.caption,
                    lineHeight = 16.sp,
                    modifier = Modifier.padding(top = 6.dp)
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(
                    enabled = !termuxTesting,
                    onClick = {
                        termuxTesting = true
                        scope.launch {
                            val result = TermuxBridge.run(
                                context,
                                "echo RUNNER_TERMUX_OK",
                                timeoutSeconds = 15
                            )
                            termuxTesting = false
                            Toast.makeText(
                                context,
                                if (result.contains("RUNNER_TERMUX_OK")) {
                                    "Termux-мост работает"
                                } else {
                                    result.take(400)
                                },
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    }
                ) {
                    Text(
                        text = if (termuxTesting) "Проверяю…" else "Проверить",
                        fontSize = TypeScale.label
                    )
                }
                if (termuxInstalled) {
                    TextButton(onClick = { launchPackage(TermuxBridge.TERMUX_PACKAGE) }) {
                        Text("Открыть Termux", fontSize = TypeScale.label)
                    }
                }
                TextButton(
                    onClick = {
                        try {
                            context.startActivity(
                                Intent(
                                    android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    Uri.parse("package:${context.packageName}")
                                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        } catch (_: Exception) {
                            Toast.makeText(
                                context,
                                "Откройте настройки приложения вручную",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                ) {
                    Text("Разрешения Runner", fontSize = TypeScale.label)
                }
            }
        }

        SettingsDivider()

        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Shizuku-мост",
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = TypeScale.body,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = if (shizukuInstalled) {
                            "Shizuku установлен, работает через rish в Termux"
                        } else {
                            "Shizuku не установлен"
                        },
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = TypeScale.caption
                    )
                }
                Switch(
                    checked = appSettings.shizukuEnabled,
                    onCheckedChange = { checked ->
                        if (checked) {
                            showShizukuWarning = true
                        } else {
                            viewModel.updateSettings(
                                appSettings.copy(shizukuEnabled = false)
                            )
                        }
                    },
                    colors = runnerSwitchColors()
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "ADB-команды: pm, am, settings, cmd. Нужны Shizuku, Termux-мост " +
                        "и настроенный rish в домашней папке Termux.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = TypeScale.caption,
                lineHeight = 16.sp
            )
            if (appSettings.shizukuEnabled) {
                Text(
                    text = "Команды выполняются с ADB-правами и могут менять системные " +
                            "настройки и приложения. Включайте только для конкретной задачи.",
                    color = StatusWarning,
                    fontSize = TypeScale.caption,
                    lineHeight = 16.sp,
                    modifier = Modifier.padding(top = 6.dp)
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(
                    enabled = !shizukuTesting,
                    onClick = {
                        shizukuTesting = true
                        scope.launch {
                            val result = ShizukuBridge.run(
                                context,
                                "id",
                                timeoutSeconds = 20,
                                termuxEnabled = true
                            )
                            shizukuTesting = false
                            Toast.makeText(
                                context,
                                if (result.contains("uid=")) {
                                    "Shizuku-мост работает"
                                } else {
                                    result.take(400)
                                },
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    }
                ) {
                    Text(
                        text = if (shizukuTesting) "Проверяю…" else "Проверить",
                        fontSize = TypeScale.label
                    )
                }
                if (shizukuInstalled) {
                    TextButton(onClick = { launchPackage(ShizukuBridge.SHIZUKU_PACKAGE) }) {
                        Text("Открыть Shizuku", fontSize = TypeScale.label)
                    }
                }
            }
        }
    }

    if (showTermuxWarning) {
        AlertDialog(
            onDismissRequest = { showTermuxWarning = false },
            title = { Text("Включить Termux-мост?") },
            text = {
                Text(
                    "Runner сможет выполнять команды в окружении Termux: pkg, apt, python, " +
                            "ffmpeg. Это не песочница Android, поэтому команды видят пакеты " +
                            "и файлы Termux. Нужны Termux с F-Droid или GitHub, " +
                            "allow-external-apps=true и разрешение Runner " +
                            "«Run commands in Termux environment»."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.updateSettings(appSettings.copy(termuxEnabled = true))
                        showTermuxWarning = false
                    }
                ) {
                    Text("Включить", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showTermuxWarning = false }) {
                    Text("Отмена")
                }
            }
        )
    }

    if (showShizukuWarning) {
        AlertDialog(
            onDismissRequest = { showShizukuWarning = false },
            title = { Text("Включить Shizuku-мост?") },
            text = {
                Text(
                    "Команды будут выполняться с ADB-правами через Shizuku и rish. " +
                            "Нужны установленный Shizuku, Termux-мост и настроенный rish " +
                            "в Termux. Это даёт pm, am, settings и cmd."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.updateSettings(
                            appSettings.copy(
                                shizukuEnabled = true,
                                termuxEnabled = true
                            )
                        )
                        showShizukuWarning = false
                    }
                ) {
                    Text("Включить", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showShizukuWarning = false }) {
                    Text("Отмена")
                }
            }
        )
    }
}

/**
 * Настройка веб-поиска. Без ключа работает DuckDuckGo; ключ Tavily делает
 * результаты стабильнее. Ключ хранится в зашифрованном виде.
 */
@Composable
internal fun WebSearchSettings(
    viewModel: MainViewModel,
    appSettings: AppSettings
) {
    var keyDraft by remember(appSettings.webSearchApiKey) {
        mutableStateOf(appSettings.webSearchApiKey)
    }
    var keyVisible by remember { mutableStateOf(false) }
    val hasChanges = keyDraft.trim() != appSettings.webSearchApiKey

    SettingsGroup("Веб-поиск") {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = RunnerIcons.Public,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(17.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Поиск в интернете",
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = TypeScale.body,
                    fontWeight = FontWeight.Medium
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Агент ищет и читает страницы в интернете. " +
                        "Без настройки используется DuckDuckGo. Ключ Tavily (1000 запросов " +
                        "в месяц бесплатно) делает выдачу стабильнее.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = TypeScale.caption,
                lineHeight = 16.sp
            )
            Spacer(modifier = Modifier.height(10.dp))
            OutlinedTextField(
                value = keyDraft,
                onValueChange = { keyDraft = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Ключ Tavily (необязательно)", fontSize = TypeScale.label) },
                placeholder = { Text("tvly-…", fontSize = TypeScale.label) },
                singleLine = true,
                visualTransformation = if (keyVisible) {
                    VisualTransformation.None
                } else {
                    PasswordVisualTransformation()
                },
                trailingIcon = {
                    IconButton(onClick = { keyVisible = !keyVisible }) {
                        Icon(
                            imageVector = if (keyVisible) {
                                RunnerIcons.VisibilityOff
                            } else {
                                RunnerIcons.Visibility
                            },
                            contentDescription = if (keyVisible) "Скрыть ключ" else "Показать ключ",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(17.dp)
                        )
                    }
                },
                shape = RunnerShapes.small
            )
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Ключ шифруется на устройстве и никуда не уходит.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = TypeScale.caption,
                    modifier = Modifier.weight(1f)
                )
                if (appSettings.webSearchApiKey.isNotBlank()) {
                    TextButton(
                        onClick = {
                            keyDraft = ""
                            viewModel.updateSettings(
                                appSettings.copy(webSearchApiKey = "")
                            )
                        }
                    ) {
                        Text(
                            text = "Убрать",
                            color = MaterialTheme.colorScheme.error,
                            fontSize = TypeScale.label
                        )
                    }
                }
                TextButton(
                    onClick = {
                        viewModel.updateSettings(
                            appSettings.copy(webSearchApiKey = keyDraft.trim())
                        )
                    },
                    enabled = hasChanges
                ) {
                    Text("Сохранить", fontSize = TypeScale.label)
                }
            }
        }
    }
}


@Composable
internal fun WorkingDirField(
    currentDir: String,
    autoApprove: Boolean,
    onDirChange: (String) -> Unit,
    onAutoApproveChange: (Boolean) -> Unit
) {
    val context = LocalContext.current
    var showManualPathDialog by remember { mutableStateOf(false) }

    val folderPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            val resolved = StoragePathUtils.uriToStoragePath(uri)
            if (resolved != null) {
                onDirChange(resolved)
            } else {
                Toast.makeText(
                    context,
                    "Не удалось определить путь к папке. Выберите папку в основной памяти или введите путь вручную.",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    Column(modifier = Modifier.padding(14.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Рабочая папка проекта",
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = TypeScale.body,
                    fontWeight = FontWeight.Medium
                )
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = if (currentDir.isNotBlank()) currentDir else "Не выбрана (/storage/emulated/0)",
                    color = if (currentDir.isNotBlank()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = TypeScale.caption,
                    fontFamily = if (currentDir.isNotBlank()) FontFamily.Monospace else FontFamily.Default,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (currentDir.isNotBlank()) {
                IconButton(
                    onClick = { onDirChange("") },
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        imageVector = RunnerIcons.Close,
                        contentDescription = "Сбросить папку",
                        tint = MaterialTheme.colorScheme.outline,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = { folderPickerLauncher.launch(null) },
                modifier = Modifier.weight(1f),
                shape = RunnerShapes.small,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f))
            ) {
                Icon(
                    imageVector = RunnerIcons.FolderOpen,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Обзор…",
                    fontSize = TypeScale.label,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            OutlinedButton(
                onClick = { showManualPathDialog = true },
                modifier = Modifier.weight(1f),
                shape = RunnerShapes.small,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            ) {
                Icon(
                    imageVector = RunnerIcons.Edit,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Ввести путь",
                    fontSize = TypeScale.label,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "Агент считает эту папку корневой для проекта: относительные пути резолвятся от неё, а команды shell выполняются внутри неё.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = TypeScale.caption
        )

        if (currentDir.isNotBlank()) {
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RunnerShapes.medium)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.5f))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                    Text(
                        text = "Автономный режим в папке",
                        fontSize = TypeScale.label,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Не запрашивать подтверждения на операции внутри этой папки",
                        fontSize = TypeScale.caption,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = autoApprove,
                    onCheckedChange = onAutoApproveChange,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                        checkedTrackColor = MaterialTheme.colorScheme.primary
                    )
                )
            }
        }
    }

    if (showManualPathDialog) {
        var manualPath by remember { mutableStateOf(currentDir) }
        AlertDialog(
            onDismissRequest = { showManualPathDialog = false },
            title = {
                Text(
                    text = "Путь к рабочей папке",
                    color = MaterialTheme.colorScheme.onSurface,
                    fontWeight = FontWeight.SemiBold
                )
            },
            text = {
                Column {
                    Text(
                        text = "Укажите путь внутри /storage/emulated/0",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = TypeScale.label
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = manualPath,
                        onValueChange = { manualPath = it },
                        singleLine = true,
                        placeholder = { Text("/storage/emulated/0/Projects/MyApp", fontSize = TypeScale.caption) },
                        textStyle = TextStyle(fontSize = TypeScale.label, fontFamily = FontFamily.Monospace),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDirChange(manualPath.trim())
                        showManualPathDialog = false
                    }
                ) {
                    Text("Сохранить", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showManualPathDialog = false }) {
                    Text("Отмена", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            shape = RunnerShapes.large
        )
    }
}
