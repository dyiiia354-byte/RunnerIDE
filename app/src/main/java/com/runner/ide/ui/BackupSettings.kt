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
internal fun DataSettings(
    viewModel: MainViewModel,
    onNavigate: (SettingsRoute) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(Spacing.lg)
    ) {
        EncryptedBackupCard(viewModel)
        TrashSettings(viewModel, onNavigate)
        Spacer(modifier = Modifier.height(12.dp))
    }
}


@Composable
internal fun EncryptedBackupCard(viewModel: MainViewModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showExportDialog by remember { mutableStateOf(false) }
    var showImportDialog by remember { mutableStateOf(false) }
    var pendingImportUri by remember { mutableStateOf<android.net.Uri?>(null) }
    var exportPassword by remember { mutableStateOf("") }
    var exportPasswordConfirm by remember { mutableStateOf("") }
    var importPassword by remember { mutableStateOf("") }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var isError by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }

    val exportSuccessText = stringResource(R.string.backup_export_success)
    val errorPrefix = stringResource(R.string.backup_error_prefix, "%s")

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument(SettingsBackupManager.BACKUP_MIME_TYPE)
    ) { uri ->
        if (uri != null && exportPassword.length >= SettingsBackupManager.MIN_PASSWORD_LENGTH) {
            busy = true
            scope.launch {
                val res = SettingsBackupManager.exportToUri(context, uri, exportPassword)
                busy = false
                exportPassword = ""
                exportPasswordConfirm = ""
                res.fold(
                    onSuccess = {
                        isError = false
                        statusMessage = exportSuccessText
                    },
                    onFailure = { err ->
                        isError = true
                        statusMessage = errorPrefix.format(err.message ?: "unknown")
                    }
                )
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            pendingImportUri = uri
            importPassword = ""
            showImportDialog = true
        }
    }

    SettingsGroup(title = stringResource(R.string.backup_card_title)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = stringResource(R.string.backup_card_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = {
                        exportPassword = ""
                        exportPasswordConfirm = ""
                        showExportDialog = true
                    },
                    enabled = !busy,
                    modifier = Modifier.weight(1f)
                ) {
                    Text(stringResource(R.string.backup_export_button))
                }
                OutlinedButton(
                    onClick = { importLauncher.launch(arrayOf("*/*")) },
                    enabled = !busy,
                    modifier = Modifier.weight(1f)
                ) {
                    Text(stringResource(R.string.backup_import_button))
                }
            }
            if (!statusMessage.isNullOrBlank()) {
                Text(
                    text = statusMessage!!,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                )
            }
        }
    }

    if (showExportDialog) {
        val tooShort = exportPassword.length < SettingsBackupManager.MIN_PASSWORD_LENGTH
        val mismatch = exportPassword != exportPasswordConfirm
        AlertDialog(
            onDismissRequest = { showExportDialog = false },
            title = { Text(stringResource(R.string.backup_export_dialog_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = exportPassword,
                        onValueChange = { exportPassword = it },
                        label = { Text(stringResource(R.string.backup_password_label)) },
                        supportingText = {
                            Text(stringResource(R.string.backup_password_hint, SettingsBackupManager.MIN_PASSWORD_LENGTH))
                        },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = exportPasswordConfirm,
                        onValueChange = { exportPasswordConfirm = it },
                        label = { Text(stringResource(R.string.backup_password_confirm_label)) },
                        isError = exportPasswordConfirm.isNotEmpty() && mismatch,
                        supportingText = {
                            if (exportPasswordConfirm.isNotEmpty() && mismatch) {
                                Text(stringResource(R.string.backup_password_mismatch))
                            }
                        },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !tooShort && !mismatch,
                    onClick = {
                        showExportDialog = false
                        exportLauncher.launch("runner-ide-backup${SettingsBackupManager.BACKUP_FILE_EXTENSION}")
                    }
                ) {
                    Text(stringResource(R.string.action_export))
                }
            },
            dismissButton = {
                TextButton(onClick = { showExportDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    if (showImportDialog && pendingImportUri != null) {
        AlertDialog(
            onDismissRequest = {
                showImportDialog = false
                pendingImportUri = null
            },
            title = { Text(stringResource(R.string.backup_import_dialog_title)) },
            text = {
                OutlinedTextField(
                    value = importPassword,
                    onValueChange = { importPassword = it },
                    label = { Text(stringResource(R.string.backup_password_label)) },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    enabled = importPassword.isNotEmpty(),
                    onClick = {
                        val targetUri = pendingImportUri ?: return@TextButton
                        showImportDialog = false
                        busy = true
                        scope.launch {
                            val res = SettingsBackupManager.importFromUri(context, targetUri, importPassword)
                            busy = false
                            importPassword = ""
                            pendingImportUri = null
                            res.fold(
                                onSuccess = { summary ->
                                    isError = false
                                    statusMessage = context.getString(
                                        R.string.backup_import_success,
                                        summary.providersCount,
                                        summary.memoryTopicsCount,
                                        summary.customCommandsCount
                                    )
                                    viewModel.refreshMemoryTopics()
                                },
                                onFailure = { err ->
                                    isError = true
                                    statusMessage = context.getString(
                                        R.string.backup_error_prefix,
                                        err.message ?: "unknown"
                                    )
                                }
                            )
                        }
                    }
                ) {
                    Text(stringResource(R.string.action_import))
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    showImportDialog = false
                    pendingImportUri = null
                }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}


@Composable
internal fun DiagnosticsSettings(onNavigate: (SettingsRoute) -> Unit) {
    val context = LocalContext.current
    var showReportPreviewDialog by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(Spacing.lg)
    ) {
        SettingsGroup("Диагностика и отчёт о сбоях") {
            SettingsRow(
                label = "Отчёт о сбое и неполадках",
                value = "Скопировать в буфер",
                onClick = {
                    CrashReportManager.copyReport(context, "Отчёт вызван пользователем из настроек")
                },
                icon = RunnerIcons.BugReport
            )
            SettingsDivider()
            SettingsRow(
                label = "Просмотр отчёта",
                value = "Открыть текст",
                onClick = {
                    showReportPreviewDialog = true
                },
                icon = RunnerIcons.Article
            )
        }

        if (showReportPreviewDialog) {
            val reportText = remember { CrashReportManager.buildReport(context, "Диагностический отчёт") }
            AlertDialog(
                onDismissRequest = { showReportPreviewDialog = false },
                title = {
                    Text(
                        text = "Диагностический отчёт",
                        color = MaterialTheme.colorScheme.onSurface,
                        fontWeight = FontWeight.SemiBold
                    )
                },
                text = {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 380.dp)
                            .clip(RunnerShapes.small)
                            .background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.5f))
                            .padding(10.dp)
                            .verticalScroll(rememberScrollState())
                    ) {
                        SelectionContainer {
                            Text(
                                text = reportText,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = TypeScale.caption,
                                fontFamily = FontFamily.Monospace,
                                lineHeight = 16.sp
                            )
                        }
                    }
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            clipboard?.setPrimaryClip(ClipData.newPlainText("Отчёт о сбое Runner", reportText))
                            Toast.makeText(context, "Отчёт скопирован в буфер", Toast.LENGTH_SHORT).show()
                            showReportPreviewDialog = false
                        }
                    ) {
                        Text(
                            text = "Скопировать",
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showReportPreviewDialog = false }) {
                        Text(
                            text = "Закрыть",
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = RunnerShapes.large
            )
        }

        SettingsGroup("Журналы") {
            SettingsRow(
                label = "Журнал shell-команд",
                value = "выполненные и отклонённые",
                onClick = { onNavigate(SettingsRoute.ShellLog) },
                icon = RunnerIcons.Terminal
            )
        }
    }
}


@Composable
internal fun AboutSettings(viewModel: MainViewModel, onOpenSupport: () -> Unit) {
    val context = LocalContext.current

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(Spacing.lg)
    ) {
        AppUpdateSection()

        SettingsGroup("О проекте") {
            SettingsRow(
                label = "Runner IDE",
                value = "IDE-ответвление оригинального Runner (ArddMobX)",
                onClick = { openExternalUrl(context, DONATE_GITHUB_REPO) },
                icon = RunnerIcons.Info
            )
            SettingsDivider()
            SettingsRow(
                label = "Поддержать экосистему Runner",
                value = "TON · Telegram",
                onClick = onOpenSupport,
                icon = RunnerIcons.Favorite
            )
            SettingsDivider()
            SettingsRow(
                label = "Telegram-канал",
                value = "@runner_agent",
                onClick = { openExternalUrl(context, DONATE_TG_CHANNEL) },
                icon = RunnerIcons.Telegram
            )
            SettingsDivider()
            SettingsRow(
                label = "TikTok",
                value = "@runner_agent",
                onClick = { openExternalUrl(context, DONATE_TIKTOK) },
                icon = RunnerIcons.MusicNote
            )
            SettingsDivider()
            SettingsRow(
                label = "Оригинальный Runner на GitHub",
                value = "ArddMobX/Runner",
                onClick = { openExternalUrl(context, DONATE_GITHUB_REPO) },
                icon = RunnerIcons.Code
            )
        }

        SettingsGroup("Сброс") {
            var showResetDialog by remember { mutableStateOf(false) }

            SettingsRow(
                label = "Сбросить все настройки",
                value = "К заводским значениям",
                valueColor = MaterialTheme.colorScheme.error,
                onClick = { showResetDialog = true },
                icon = RunnerIcons.RestartAlt
            )

            if (showResetDialog) {
                AlertDialog(
                    onDismissRequest = { showResetDialog = false },
                    title = {
                        Text(
                            text = "Сбросить настройки?",
                            color = MaterialTheme.colorScheme.onSurface,
                            fontWeight = FontWeight.SemiBold
                        )
                    },
                    text = {
                        Text(
                            text = "Все параметры приложения вернутся к исходным заводским значениям. API-ключи провайдеров и история чатов не будут удалены.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = TypeScale.body
                        )
                    },
                    confirmButton = {
                        TextButton(
                            onClick = {
                                viewModel.resetSettingsToDefault()
                                showResetDialog = false
                            }
                        ) {
                            Text(
                                text = "Сбросить",
                                color = MaterialTheme.colorScheme.error,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { showResetDialog = false }) {
                            Text(
                                text = "Отмена",
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    },
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = RunnerShapes.large
                )
            }
        }
    }
}
