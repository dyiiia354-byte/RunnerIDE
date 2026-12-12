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


@Composable
internal fun AgentWorkspaceSettings(viewModel: MainViewModel) {
    val appSettings by viewModel.settings.collectAsState()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(Spacing.lg)
    ) {
        SettingsGroup {
            WorkingDirField(
                currentDir = appSettings.defaultWorkingDir,
                autoApprove = appSettings.autoApproveInWorkingDir,
                onDirChange = { viewModel.updateSettings(appSettings.copy(defaultWorkingDir = it)) },
                onAutoApproveChange = { viewModel.updateSettings(appSettings.copy(autoApproveInWorkingDir = it)) }
            )
        }
    }
}
@Composable
internal fun AgentToolsSettings(viewModel: MainViewModel, onNavigate: (SettingsRoute) -> Unit) {
    val appSettings by viewModel.settings.collectAsState()
    var showShellNoConfirmWarning by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var rootStatus by remember { mutableStateOf(RootChecker.lastStatus) }
    var rootChecking by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(Spacing.lg)
    ) {
        SettingsGroup {
            // Главный переключатель подтверждений. Выключение снимает диалог
            // для всех опасных действий, поэтому рядом предупреждение, а не
            // тихий тумблер.
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Спрашивать перед опасными действиями",
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = TypeScale.body
                    )
                    Text(
                        text = if (appSettings.confirmDangerous) {
                            "Удаление, запись, shell и запуск ждут подтверждения"
                        } else {
                            "Не спрашивает вообще: всё выполняется сразу"
                        },
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = TypeScale.caption
                    )
                }
                Switch(
                    checked = appSettings.confirmDangerous,
                    onCheckedChange = {
                        viewModel.updateSettings(appSettings.copy(confirmDangerous = it))
                    },
                    colors = runnerSwitchColors()
                )
            }
            if (!appSettings.confirmDangerous) {
                Surface(
                    color = StatusWarning.copy(alpha = 0.12f),
                    shape = RunnerShapes.small,
                    border = BorderStroke(1.dp, StatusWarning.copy(alpha = 0.35f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp, end = 14.dp, bottom = 12.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(11.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(
                            imageVector = RunnerIcons.Warning,
                            contentDescription = null,
                            tint = StatusWarning,
                            modifier = Modifier
                                .padding(top = 1.dp)
                                .size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(9.dp))
                        Text(
                            text = "Агент будет удалять и перезаписывать файлы, выполнять команды " +
                                    "оболочки и запускать приложения без вопросов. Удаление и " +
                                    "перемещение уходят в журнал и их можно вернуть, а перезапись, " +
                                    "копирование и команды отменить нечем.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = TypeScale.caption,
                            lineHeight = 16.sp
                        )
                    }
                }
            }

            SettingsDivider()

            // Режим «только чтение»: жёсткая блокировка вместо подтверждений.
            // Нужен, когда агент работает с недоверенными файлами или на модели,
            // которая обучается на промптах, - тогда менять данные нельзя вообще.
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Только чтение",
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = TypeScale.body
                    )
                    Text(
                        text = if (appSettings.readOnlyMode) {
                            "Агент только читает и анализирует: действия запрещены"
                        } else {
                            "Выключено: агент может менять файлы"
                        },
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = TypeScale.caption
                    )
                }
                Switch(
                    checked = appSettings.readOnlyMode,
                    onCheckedChange = {
                        viewModel.updateSettings(appSettings.copy(readOnlyMode = it))
                    },
                    colors = runnerSwitchColors()
                )
            }
            if (appSettings.readOnlyMode) {
                Text(
                    text = "Удаление, запись, перемещение, архивы, shell, буфер и запуск " +
                            "приложений будут отклоняться без диалога. Чтение, поиск и " +
                            "аналитика работают как обычно.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = TypeScale.caption,
                    modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 12.dp)
                )
            }

            SettingsDivider()

            // Сухой прогон: сначала показать, что будет сделано, и только потом
            // делать. Стоит второго прогона, поэтому включается осознанно.
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Сначала сухой прогон",
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = TypeScale.body
                    )
                    Text(
                        text = if (appSettings.dryRunFirst) {
                            "Рискованные задачи агент сначала только описывает"
                        } else {
                            "Выключено: агент выполняет задачу сразу"
                        },
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = TypeScale.caption
                    )
                }
                Switch(
                    checked = appSettings.dryRunFirst,
                    onCheckedChange = {
                        viewModel.updateSettings(appSettings.copy(dryRunFirst = it))
                    },
                    colors = runnerSwitchColors()
                )
            }
            if (appSettings.dryRunFirst) {
                Text(
                    text = "Агент прочитает и посчитает, но ничего не изменит, а затем " +
                            "предложит выполнить задачу. Касается только задач, меняющих " +
                            "данные: прогон удваивает расход запросов к провайдеру.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = TypeScale.caption,
                    modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 12.dp)
                )
            }

            SettingsDivider()

            // Экономия лимита токенов. Схемы всех инструментов уходят в каждом
            // запросе, поэтому набор можно сузить до нужного.
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Объявлять только нужные инструменты",
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = TypeScale.body
                    )
                    Text(
                        text = if (appSettings.pruneTools) {
                            "Набор сужается по плану, остальное подключается по ходу"
                        } else {
                            "Выключено: в каждом запросе уходят все схемы"
                        },
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = TypeScale.caption
                    )
                }
                Switch(
                    checked = appSettings.pruneTools,
                    onCheckedChange = {
                        viewModel.updateSettings(appSettings.copy(pruneTools = it))
                    },
                    colors = runnerSwitchColors()
                )
            }
            if (appSettings.pruneTools) {
                Text(
                    text = "Схемы инструментов занимают заметную часть запроса, поэтому " +
                            "их список сужается до чтения и того, что назвал утверждённый " +
                            "план. Если понадобится что-то ещё, агент подключит это сам. " +
                            "Без плана список не сужается, иначе инструмента может " +
                            "не оказаться в нужный момент.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = TypeScale.caption,
                    modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 12.dp)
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
                        text = "Спрашивать каждый шаг",
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = TypeScale.body
                    )
                    Text(
                        text = if (appSettings.confirmEveryStep) {
                            "Спрашивать каждый шаг"
                        } else {
                            "Только опасные действия"
                        },
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = TypeScale.caption
                    )
                }
                Switch(
                    checked = appSettings.confirmEveryStep,
                    onCheckedChange = {
                        viewModel.updateSettings(appSettings.copy(confirmEveryStep = it))
                    },
                    colors = runnerSwitchColors()
                )
            }
            if (appSettings.confirmEveryStep) {
                Text(
                    text = "Безопасные чтение и поиск тоже будут ждать подтверждения.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = TypeScale.caption,
                    modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 12.dp)
                )
            }

            if (appSettings.approvedOperationSignatures.isNotEmpty()) {
                SettingsDivider()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Запомненные разрешения",
                            color = MaterialTheme.colorScheme.onSurface,
                            fontSize = TypeScale.body
                        )
                        Text(
                            text = "Действий без повторного подтверждения: " +
                                    appSettings.approvedOperationSignatures.size,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = TypeScale.caption
                        )
                    }
                    TextButton(
                        onClick = {
                            viewModel.updateSettings(
                                appSettings.copy(approvedOperationSignatures = emptySet())
                            )
                        }
                    ) {
                        Text(
                            text = "Забыть",
                            color = MaterialTheme.colorScheme.error,
                            fontSize = TypeScale.label
                        )
                    }
                }
            }

            SettingsDivider()

            // Файловые инструменты заперты в /storage/emulated/0, а sh -c эту
            // песочницу обходит. По умолчанию обход выключен: команды вроде
            // df -h и ls /sdcard работают, а /data, /system и /proc - нет.
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Shell вне памяти",
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = TypeScale.body
                    )
                    Text(
                        text = if (appSettings.shellOutsideStorage) {
                            "Командам доступны любые пути"
                        } else {
                            "Только внутри /storage/emulated/0"
                        },
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = TypeScale.caption
                    )
                }
                Switch(
                    checked = appSettings.shellOutsideStorage,
                    onCheckedChange = {
                        viewModel.updateSettings(appSettings.copy(shellOutsideStorage = it))
                    },
                    colors = runnerSwitchColors()
                )
            }
            if (appSettings.shellOutsideStorage) {
                Text(
                    text = "Команды shell смогут читать системные разделы и данные других приложений. " +
                            "Включайте только для конкретной задачи.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = TypeScale.caption,
                    modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 12.dp)
                )
            }

            SettingsDivider()

            // Root - не «ещё один доступ», а принципиально другой уровень риска:
            // su обходит и песочницу путей, и права приложения, и именно так
            // произошёл инцидент со стиранием данных. Поэтому отдельный тумблер
            // и постоянная защита: pm clear, uninstall, wipe, mkfs и dd на
            // устройство запрещены даже при включённом root.
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Root-команды (su)",
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = TypeScale.body
                    )
                    Text(
                        text = if (appSettings.allowRootShell) {
                            "Каждое su-действие выполняется после подтверждения"
                        } else {
                            "Команды с su отклоняются"
                        },
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = TypeScale.caption
                    )
                }
                Switch(
                    checked = appSettings.allowRootShell,
                    onCheckedChange = {
                        viewModel.updateSettings(appSettings.copy(allowRootShell = it))
                    },
                    colors = runnerSwitchColors()
                )
            }
            if (appSettings.allowRootShell) {
                Text(
                    text = "Команды с su получат права суперпользователя и смогут менять систему. " +
                            "Катастрофические команды (pm clear, uninstall, wipe, mkfs, запись на диск) " +
                            "заблокированы навсегда и при этом тумблере. Выключайте, когда доступ не нужен.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = TypeScale.caption,
                    modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 4.dp)
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 14.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Статус root: $rootStatus",
                        color = when {
                            rootStatus.contains("uid=0") -> StatusSuccess
                            rootStatus != "не проверялся" -> StatusWarning
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        fontSize = TypeScale.caption
                    )
                    Text(
                        text = "Проверка запускает su -c id. Root-менеджер может показать запрос.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = TypeScale.micro
                    )
                }
                TextButton(
                    enabled = !rootChecking,
                    onClick = {
                        rootChecking = true
                        scope.launch {
                            rootStatus = RootChecker.check()
                            rootChecking = false
                        }
                    }
                ) {
                    Text(
                        text = if (rootChecking) "Проверяю…" else "Проверить root",
                        fontSize = TypeScale.caption
                    )
                }
            }

            SettingsDivider()

            // Shell без подтверждения: отдельный тумблер, чтобы можно было
            // доверять командам, но оставить вопросы для удаления и записи.
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Shell без подтверждения",
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = TypeScale.body
                    )
                    Text(
                        text = if (appSettings.shellNoConfirm) {
                            "Команды выполняются сразу"
                        } else {
                            "Каждая команда спрашивает разрешение"
                        },
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = TypeScale.caption
                    )
                }
                Switch(
                    checked = appSettings.shellNoConfirm,
                    onCheckedChange = { checked ->
                        if (checked) {
                            showShellNoConfirmWarning = true
                        } else {
                            viewModel.updateSettings(
                                appSettings.copy(shellNoConfirm = false)
                            )
                        }
                    },
                    colors = runnerSwitchColors()
                )
            }
            if (appSettings.shellNoConfirm) {
                Text(
                    text = "Команды shell запускаются сразу, без шторки подтверждения. " +
                            "Абсолютные запреты (pm clear, удаление данных приложений), root-гейт, " +
                            "режим «только чтение» и сухой прогон остаются. Включайте только " +
                            "если понимаете риск.",
                    color = StatusWarning,
                    fontSize = TypeScale.caption,
                    lineHeight = 16.sp,
                    modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 12.dp)
                )
            }

            SettingsDivider()

            // Журнал: что агент пытался выполнить в shell и чем это закончилось.
            // Нужен, чтобы разбирать инциденты по фактам, а не по памяти модели.
            SettingsRow(
                label = "Журнал команд",
                value = "выполненные и отклонённые",
                onClick = { onNavigate(SettingsRoute.ShellLog) },
                icon = RunnerIcons.Terminal
            )
        }

        BridgeSettings(viewModel, appSettings)

        WebSearchSettings(viewModel, appSettings)

        Spacer(modifier = Modifier.height(12.dp))
    }

    if (showShellNoConfirmWarning) {
        AlertDialog(
            onDismissRequest = { showShellNoConfirmWarning = false },
            title = { Text("Выполнять shell без подтверждения?") },
            text = {
                Text(
                    "Все shell-команды будут запускаться сразу. Запреты вроде pm clear " +
                            "и удаления данных приложений, root-команды, режим «только чтение» " +
                            "и сухой прогон остаются. Включайте, только если понимаете риск."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.updateSettings(appSettings.copy(shellNoConfirm = true))
                        showShellNoConfirmWarning = false
                    }
                ) {
                    Text("Включить", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showShellNoConfirmWarning = false }) {
                    Text("Отмена")
                }
            }
        )
    }
}
