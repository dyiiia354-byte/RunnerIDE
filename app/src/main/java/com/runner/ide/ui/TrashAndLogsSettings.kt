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
 * Журнал обратимых операций: что в нём лежит, сколько хранить и как откатить.
 *
 * Раздел появился вместе с обратимым удалением, а затем в него добавились
 * перемещения: у них файлы не теряются, но разложенное агентом по папкам
 * руками уже не собрать. Срок хранения - обещание, которое должно где-то
 * проверяться, а размер нужно видеть: иначе корзина тихо занимает память,
 * которую пользователь считает свободной.
 */
@Composable
internal fun TrashSettings(viewModel: MainViewModel, onNavigate: (SettingsRoute) -> Unit) {
    val trash by viewModel.trashState.collectAsState()
    val appSettings by viewModel.settings.collectAsState()
    var confirmEmpty by remember { mutableStateOf(false) }

    // Содержимое корзины меняется только действиями пользователя, поэтому
    // читаем его при входе на экран, а не держим в постоянном наблюдателе.
    LaunchedEffect(Unit) { viewModel.refreshTrash() }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Surface(
            color = StatusWarning.copy(alpha = 0.10f),
            shape = RunnerShapes.small,
            border = BorderStroke(1.dp, StatusWarning.copy(alpha = 0.30f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(modifier = Modifier.padding(11.dp), verticalAlignment = Alignment.Top) {
                Icon(
                    imageVector = RunnerIcons.Warning,
                    contentDescription = null,
                    tint = StatusWarning,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(9.dp))
                Text(
                    text = "Удаление и перемещение обратимы. Удалённое занимает место, " +
                            "пока его не вернут или не очистят; перемещённое просто лежит " +
                            "на новом месте.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = TypeScale.caption,
                    lineHeight = 16.sp
                )
            }
        }

        SettingsGroup {
            Column(modifier = Modifier.padding(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = RunnerIcons.Delete,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Корзина",
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = TypeScale.body,
                        fontWeight = FontWeight.Medium
                    )
                }
                Spacer(modifier = Modifier.height(5.dp))
                Text(
                    text = when {
                        trash.loading -> "Читаю журнал…"
                        trash.count == 0 ->
                            "Пусто. Здесь будут появляться удалённое, перемещённое и перезаписанное."
                        else -> buildString {
                            append("Удалено: ${trash.deletions.size}")
                            if (trash.totalBytes > 0) {
                                append(" (")
                                append(ToolDispatcher.formatFileSize(trash.totalBytes))
                                append(")")
                            }
                            append(" · Перемещено: ${trash.moves.size}")
                            if (trash.overwrites.isNotEmpty()) {
                                append(" · Перезаписано: ${trash.overwrites.size}")
                            }
                        }
                    },
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = TypeScale.caption,
                    lineHeight = 16.sp
                )
            }

            SettingsDivider()

            SettingsRow(
                label = "Список записей",
                value = if (trash.count == 0) {
                    "пусто"
                } else {
                    PluralUtils.pluralize(trash.count, "запись", "записи", "записей")
                },
                onClick = { onNavigate(SettingsRoute.Trash) },
                icon = RunnerIcons.Undo
            )

            SettingsDivider()

            Column(modifier = Modifier.padding(14.dp)) {
                Text(
                    text = "Хранить записи",
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = TypeScale.body,
                    fontWeight = FontWeight.Medium
                )
                Spacer(modifier = Modifier.height(10.dp))
                SegmentedChips(
                    options = AppSettings.TRASH_RETENTION_PRESETS.map { days ->
                        days to if (days == 0) "Всегда" else "$days д"
                    },
                    selected = appSettings.trashRetentionDays,
                    onSelect = { days ->
                        viewModel.updateSettings(appSettings.copy(trashRetentionDays = days))
                    }
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "По истечении срока записи исчезают при следующем запуске. " +
                            "Удалённое и перезаписанное стирается безвозвратно, " +
                            "а перемещённое теряет возможность откатить.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = TypeScale.caption
                )
            }

            SettingsDivider()

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TextButton(
                    onClick = { viewModel.restoreAllFromTrash() },
                    enabled = trash.count > 0,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = RunnerIcons.Undo,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Вернуть всё", fontSize = TypeScale.label)
                }
                TextButton(
                    onClick = { confirmEmpty = true },
                    enabled = trash.count > 0,
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = "Очистить",
                        fontSize = TypeScale.label,
                        color = if (trash.count > 0) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.outline
                        }
                    )
                }
            }
        }
    }

    // Очистка корзины - единственное безвозвратное действие в приложении,
    // поэтому спрашиваем подтверждение, а не делаем по одному тапу.
    if (confirmEmpty) {
        AlertDialog(
            onDismissRequest = { confirmEmpty = false },
            title = { Text("Очистить корзину?") },
            text = {
                Text(
                    "Удалённое и старые версии перезаписанных файлов будут стёрты навсегда, " +
                            "вернуть их больше не получится. " +
                            "Сейчас в корзине ${PluralUtils.files(trash.deletedFileCount)} " +
                            "общим размером ${ToolDispatcher.formatFileSize(trash.totalBytes)}.\n\n" +
                            "Файлы, которые агент переместил, останутся на своих новых " +
                            "местах, но откатить эти перемещения станет нельзя."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmEmpty = false
                        viewModel.emptyTrash()
                    }
                ) {
                    Text("Удалить навсегда", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmEmpty = false }) {
                    Text("Отмена")
                }
            }
        )
    }
}

/**
 * Список записей журнала: что именно удалено и перемещено, когда и откуда,
 * с возможностью вернуть по одной.
 *
 * Раньше в настройках был только счётчик - по нему нельзя понять, что лежит
 * в корзине, а значит и решить, возвращать ли.
 */
@Composable
internal fun TrashListScreen(viewModel: MainViewModel) {
    val trash by viewModel.trashState.collectAsState()
    var confirmEmpty by remember { mutableStateOf(false) }
    var confirmRestoreAll by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { viewModel.refreshTrash() }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        when {
            trash.loading -> Text(
                text = "Читаю журнал…",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = TypeScale.label
            )

            trash.count == 0 -> Text(
                text = "Журнал пуст. Удалённое, перемещённое и перезаписанное будет появляться здесь.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = TypeScale.label,
                lineHeight = 18.sp
            )

            else -> {
                Text(
                    text = buildString {
                        append("Удалено: ${trash.deletions.size}")
                        if (trash.totalBytes > 0) {
                            append(" (")
                            append(ToolDispatcher.formatFileSize(trash.totalBytes))
                            append(")")
                        }
                        append(" · Перемещено: ${trash.moves.size}")
                        if (trash.overwrites.isNotEmpty()) {
                            append(" · Перезаписано: ${trash.overwrites.size}")
                        }
                    },
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = TypeScale.caption
                )

                SettingsGroup {
                    trash.entries.forEachIndexed { index, entry ->
                        if (index > 0) SettingsDivider()
                        TrashEntryRow(entry) { viewModel.restoreFromTrash(entry.id) }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TextButton(
                        onClick = { confirmRestoreAll = true },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Вернуть всё", fontSize = TypeScale.label)
                    }
                    TextButton(
                        onClick = { confirmEmpty = true },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = "Очистить",
                            fontSize = TypeScale.label,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))
    }

    if (confirmRestoreAll) {
        AlertDialog(
            onDismissRequest = { confirmRestoreAll = false },
            title = { Text("Вернуть всё?") },
            text = {
                Text(
                    "Удалённое вернётся на исходные места, перемещённое отправится обратно туда, " +
                            "откуда его взяли, а файлы с перезаписью получат обратно прежнее " +
                            "содержимое. Если место занято, файл получит новое имя."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmRestoreAll = false
                        viewModel.restoreAllFromTrash()
                    }
                ) {
                    Text("Вернуть")
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmRestoreAll = false }) { Text("Отмена") }
            }
        )
    }

    if (confirmEmpty) {
        AlertDialog(
            onDismissRequest = { confirmEmpty = false },
            title = { Text("Очистить журнал?") },
            text = {
                Text(
                    "Удалённое и старые версии перезаписанных файлов будут стёрты " +
                            "навсегда, вернуть их больше не получится. Перемещённые файлы " +
                            "останутся на новых местах, но откатить эти перемещения станет нельзя."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmEmpty = false
                        viewModel.emptyTrash()
                    }
                ) {
                    Text("Удалить навсегда", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmEmpty = false }) { Text("Отмена") }
            }
        )
    }
}

/**
 * Журнал shell-команд: что агент пытался выполнить и чем это закончилось.
 *
 * Появился после инцидента со стиранием данных приложений: разбираться было
 * нечем - выполненные команды нигде не сохранялись. Показывает и отказы:
 * попытка опасной команды - такой же факт, как её выполнение.
 */
@Composable
internal fun ShellLogScreen() {
    val context = LocalContext.current
    // Читаем при входе и по кнопке обновления: изменения приходят от действий
    // агента, а наблюдателя за файлом в проекте нет.
    var entries by remember { mutableStateOf(ShellLog.read(context)) }
    var confirmClear by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "Что агент пытался выполнить в shell и чем это закончилось. " +
                    "Хранятся последние 100 записей; файл не покидает устройство.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = TypeScale.caption,
            lineHeight = 17.sp
        )

        if (entries.isEmpty()) {
            Text(
                text = "Журнал пуст.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = TypeScale.label
            )
        } else {
            SettingsGroup {
                entries.forEach { entry ->
                    Text(
                        text = entry,
                        color = if (entry.contains("ОТКАЗ")) {
                            StatusWarning
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                        fontSize = TypeScale.caption,
                        lineHeight = 16.sp,
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 9.dp)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TextButton(
                    onClick = { entries = ShellLog.read(context) },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Обновить", fontSize = TypeScale.label)
                }
                TextButton(
                    onClick = { confirmClear = true },
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = "Очистить",
                        fontSize = TypeScale.label,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Очистить журнал?") },
            text = {
                Text(
                    "Записи о командах будут стёрты. Это только следы выполнения: " +
                            "сами операции и корзина не затрагиваются."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmClear = false
                        ShellLog.clear(context)
                        entries = emptyList()
                    }
                ) {
                    Text("Очистить", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) { Text("Отмена") }
            }
        )
    }
}

/** Одна запись журнала: вид операции, имя объекта, когда и откуда. */
@Composable
internal fun TrashEntryRow(entry: TrashStore.TrashEntry, onRestore: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = when (entry.kind) {
                    TrashStore.EntryKind.MOVE -> "ПЕРЕМЕЩЕНИЕ"
                    TrashStore.EntryKind.OVERWRITE -> "ПЕРЕЗАПИСЬ"
                    TrashStore.EntryKind.CREATE -> "СОЗДАНИЕ"
                    TrashStore.EntryKind.DELETE -> "УДАЛЕНИЕ"
                },
                color = if (entry.isMove || entry.isCreate) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.error
                },
                fontSize = TypeScale.micro,
                fontWeight = FontWeight.Medium,
                letterSpacing = 0.4.sp
            )
            Spacer(modifier = Modifier.height(3.dp))
            Text(
                text = trashEntryTitle(entry),
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = TypeScale.label,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = trashEntrySubtitle(entry),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = TypeScale.caption,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        TextButton(onClick = onRestore) {
            Text("Вернуть", fontSize = TypeScale.label)
        }
    }
}

internal fun trashEntryTitle(entry: TrashStore.TrashEntry): String =
    if (entry.items.size == 1) {
        entry.items.first().name
    } else {
        PluralUtils.pluralize(entry.items.size, "объект", "объекта", "объектов")
    }

internal fun trashEntrySubtitle(entry: TrashStore.TrashEntry): String {
    val first = entry.items.firstOrNull() ?: return TrashStore.formatDate(entry.at)
    val date = TrashStore.formatDate(entry.at)

    if (entry.isOverwrite) {
        return if (entry.items.size == 1) {
            "$date · версия до перезаписи · ${folderOf(first.originalPath)}"
        } else {
            "$date · старые версии файлов"
        }
    }
    if (!entry.isMove) {
        return if (entry.items.size == 1) {
            "$date · из ${folderOf(first.originalPath)}"
        } else {
            "$date · из разных папок"
        }
    }
    return if (entry.items.size == 1) {
        "$date · ${folderOf(first.originalPath)} → ${folderOf(first.currentPath)}"
    } else {
        "$date · разложено по папкам"
    }
}

/** Папка пути без java.io.File: нужен только текст до последнего слэша. */
internal fun folderOf(path: String): String {
    val cut = path.lastIndexOf('/')
    if (cut <= 0) return path
    return path.substring(0, cut)
}
