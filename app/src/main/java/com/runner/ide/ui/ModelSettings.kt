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
internal fun AgentBehaviorSettings(viewModel: MainViewModel) {
    val appSettings by viewModel.settings.collectAsState()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(Spacing.lg)
    ) {
        SettingsGroup {
            InstructionProfilesField(
                viewModel = viewModel,
                appSettings = appSettings
            )

            SettingsDivider()


            Column(modifier = Modifier.padding(14.dp)) {
                Text(
                    text = "Температура",
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = TypeScale.body,
                    fontWeight = FontWeight.Medium
                )
                Spacer(modifier = Modifier.height(10.dp))
                SettingSlider(
                    value = appSettings.temperature,
                    onValueChange = {
                        // Округляем до десятых: 0.1 в float даёт хвост вида 0.30000000000000004
                        viewModel.updateSettings(
                            appSettings.copy(temperature = (it * 10).roundToInt() / 10f)
                        )
                    },
                    valueRange = AppSettings.TEMPERATURE_RANGE,
                    steps = 14,
                    valueLabel = { String.format(Locale.US, "%.1f", it) },
                    endDecimals = 1
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Ниже: предсказуемее. Выше: креативнее.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = TypeScale.caption
                )
            }

            SettingsDivider()

            Column(modifier = Modifier.padding(14.dp)) {
                Text(
                    text = "Лимит шагов",
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = TypeScale.body,
                    fontWeight = FontWeight.Medium
                )
                Spacer(modifier = Modifier.height(10.dp))
                SettingSlider(
                    value = appSettings.maxSteps.toFloat(),
                    onValueChange = {
                        viewModel.updateSettings(appSettings.copy(maxSteps = it.roundToInt()))
                    },
                    valueRange = AppSettings.STEPS_RANGE.first.toFloat()..
                            AppSettings.STEPS_RANGE.last.toFloat(),
                    // 12 значений = 11 интервалов, в терминах слайдера это steps = 10
                    steps = AppSettings.STEPS_RANGE.last - AppSettings.STEPS_RANGE.first - 1,
                    valueLabel = { PluralUtils.steps(it.roundToInt()) },
                    endDecimals = 0
                )
                Spacer(modifier = Modifier.height(10.dp))
                SegmentedChips(
                    options = AppSettings.STEPS_PRESETS.map { it to "$it" },
                    selected = appSettings.maxSteps,
                    onSelect = { viewModel.updateSettings(appSettings.copy(maxSteps = it)) }
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Сколько раз модель может вызвать инструменты в одной задаче.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = TypeScale.caption
                )
            }

            SettingsDivider()

            Column(modifier = Modifier.padding(14.dp)) {
                Text(
                    text = "Лимит токенов на ответ",
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = TypeScale.body,
                    fontWeight = FontWeight.Medium
                )
                Spacer(modifier = Modifier.height(10.dp))
                SegmentedChips(
                    options = AppSettings.MAX_OUTPUT_TOKENS_PRESETS.map { limit ->
                        limit to if (limit == 0) "Авто" else "${limit / 1024}K"
                    },
                    selected = appSettings.maxOutputTokens,
                    onSelect = { viewModel.updateSettings(appSettings.copy(maxOutputTokens = it)) }
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = if (appSettings.maxOutputTokens == 0) {
                        "Ограничение выключено: длина ответа определяется провайдером."
                    } else {
                        "Максимум ${appSettings.maxOutputTokens} токенов в одном ответе модели (max_tokens)."
                    },
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = TypeScale.caption
                )
            }

            SettingsDivider()

            Column(modifier = Modifier.padding(14.dp)) {
                Text(
                    text = "Лимит токенов на задачу",
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = TypeScale.body,
                    fontWeight = FontWeight.Medium
                )
                Spacer(modifier = Modifier.height(10.dp))
                SegmentedChips(
                    options = AppSettings.MAX_TASK_TOKENS_PRESETS.map { limit ->
                        limit to if (limit == 0) "Авто" else "${limit / 1000}K"
                    },
                    selected = appSettings.maxTaskTokens,
                    onSelect = { viewModel.updateSettings(appSettings.copy(maxTaskTokens = it)) }
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = if (appSettings.maxTaskTokens == 0) {
                        "Суммарный расход токенов не ограничен."
                    } else {
                        "Если шаги задачи суммарно превысят ${appSettings.maxTaskTokens} токенов, агент остановится для защиты баланса."
                    },
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = TypeScale.caption
                )
            }

            SettingsDivider()

            // Бюджет контекста: сколько истории реально уходит в запрос.
            // Старые реплики отбрасываются целиком, вместе с ответами инструментов.
            Column(modifier = Modifier.padding(14.dp)) {
                Text(
                    text = "Бюджет контекста",
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = TypeScale.body,
                    fontWeight = FontWeight.Medium
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Сколько истории диалога уходит в запрос. Старые шаги отбрасываются, " +
                            "хвост и системный промпт сохраняются.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = TypeScale.caption
                )
                Spacer(modifier = Modifier.height(10.dp))
                SegmentedChips(
                    options = AppSettings.CONTEXT_BUDGET_PRESETS.map { budget ->
                        budget to when {
                            budget >= 1_000_000 -> "${budget / 1_000_000}M"
                            else -> "${budget / 1000}K"
                        }
                    },
                    selected = appSettings.contextBudgetChars,
                    onSelect = { viewModel.updateSettings(appSettings.copy(contextBudgetChars = it)) }
                )
            }

            SettingsDivider()

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp)
            ) {
                Text(
                    text = "Порог сжатия контекста",
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = TypeScale.body,
                    fontWeight = FontWeight.Medium
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "При достижении этого процента заполнения агент сжимает старые выводы инструментов и резюмирует ранние шаги.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = TypeScale.caption
                )
                Spacer(modifier = Modifier.height(10.dp))
                SegmentedChips(
                    options = AppSettings.CONTEXT_COMPRESSION_THRESHOLD_PRESETS.map { pct ->
                        pct to "$pct%"
                    },
                    selected = appSettings.contextCompressionThresholdPercent,
                    onSelect = { viewModel.updateSettings(appSettings.copy(contextCompressionThresholdPercent = it)) }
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
                        text = "Планирование шагов",
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = TypeScale.body
                    )
                    Text(
                        text = if (appSettings.planningEnabled) {
                            "Модель сначала составляет план, исполнение после подтверждения"
                        } else {
                            "Выключено: агент выполняет задачу сразу"
                        },
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = TypeScale.caption
                    )
                }
                Switch(
                    checked = appSettings.planningEnabled,
                    onCheckedChange = {
                        viewModel.updateSettings(appSettings.copy(planningEnabled = it))
                    },
                    colors = runnerSwitchColors()
                )
            }
        }
    }
}

/**
 * Профили системных инструкций: переключение между пресетами («Краткий», «Подробный», «Осторожный»)
 * в 1 тап, редактирование инструкций и создание собственных профилей.
 */
@Composable
internal fun InstructionProfilesField(
    viewModel: MainViewModel,
    appSettings: AppSettings
) {
    var showCreateDialog by remember { mutableStateOf(false) }
    var newProfileTitle by remember { mutableStateOf("") }
    var newProfileInstructions by remember { mutableStateOf("") }

    val activeProfile = appSettings.instructionProfiles.firstOrNull { it.id == appSettings.activeInstructionProfileId }
        ?: appSettings.instructionProfiles.firstOrNull()
        ?: AppSettings.DEFAULT_PROFILES.first()

    Column(modifier = Modifier.padding(14.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text(
                    text = "Профили инструкций",
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = TypeScale.body,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    text = "Быстрое переключение поведения агента",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = TypeScale.caption
                )
            }
            if (activeProfile.instructions.isNotBlank()) {
                TextButton(
                    onClick = { viewModel.updateActiveProfileInstructions("") },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = "Очистить",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = TypeScale.label
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Ряд профилей: чипы пресетов и кнопка создания
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            appSettings.instructionProfiles.forEach { profile ->
                val isSelected = profile.id == appSettings.activeInstructionProfileId
                val border = if (isSelected) {
                    BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
                } else {
                    BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                }
                val bgColor = if (isSelected) {
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                } else {
                    MaterialTheme.colorScheme.surfaceContainerLowest
                }
                val textColor = if (isSelected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurface
                }

                Surface(
                    shape = RunnerShapes.large,
                    color = bgColor,
                    border = border,
                    modifier = Modifier.bounceClick { viewModel.selectInstructionProfile(profile.id) }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = profile.title,
                            fontSize = TypeScale.label,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                            color = textColor
                        )
                        if (!profile.isBuiltIn && isSelected) {
                            Icon(
                                imageVector = RunnerIcons.Close,
                                contentDescription = "Удалить профиль",
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier
                                    .size(14.dp)
                                    .clickable { viewModel.deleteInstructionProfile(profile.id) }
                            )
                        }
                    }
                }
            }

            // Кнопка "+ Новый"
            Surface(
                shape = RunnerShapes.large,
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
                modifier = Modifier.bounceClick { showCreateDialog = true }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = RunnerIcons.Add,
                        contentDescription = "Новый профиль",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = "Новый",
                        fontSize = TypeScale.label,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Поле ввода инструкций активного профиля
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RunnerShapes.small)
                .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                .border(
                    BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
                    RunnerShapes.small
                )
        ) {
            BasicTextField(
                value = activeProfile.instructions,
                onValueChange = { viewModel.updateActiveProfileInstructions(it) },
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 96.dp)
                    .padding(12.dp),
                textStyle = TextStyle(
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = TypeScale.label,
                    lineHeight = 19.sp
                ),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                decorationBox = { innerTextField ->
                    if (activeProfile.instructions.isEmpty()) {
                        Text(
                            text = when (activeProfile.id) {
                                "standard" -> "Без дополнительных инструкций. Задайте свои правила, если нужно…"
                                "brief" -> "Отвечает коротко и по делу, без вступлений…"
                                "detailed" -> "Объясняет шаги и ход рассуждений…"
                                "cautious" -> "Переспрашивает перед действиями…"
                                else -> "Инструкции для профиля «${activeProfile.title}»…"
                            },
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                            fontSize = TypeScale.label,
                            lineHeight = 19.sp
                        )
                    }
                    innerTextField()
                }
            )
        }
    }

    if (showCreateDialog) {
        AlertDialog(
            onDismissRequest = {
                showCreateDialog = false
                newProfileTitle = ""
                newProfileInstructions = ""
            },
            title = { Text("Новый профиль инструкций") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = newProfileTitle,
                        onValueChange = { newProfileTitle = it },
                        label = { Text("Название профиля") },
                        placeholder = { Text("Например: Кодинг / Переводчик / Эксперт") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = newProfileInstructions,
                        onValueChange = { newProfileInstructions = it },
                        label = { Text("Инструкции") },
                        placeholder = { Text("Правила и стиль поведения агента…") },
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 80.dp),
                        maxLines = 6
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (newProfileTitle.isNotBlank()) {
                            viewModel.addInstructionProfile(newProfileTitle, newProfileInstructions)
                            showCreateDialog = false
                            newProfileTitle = ""
                            newProfileInstructions = ""
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                ) {
                    Text("Создать")
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    showCreateDialog = false
                    newProfileTitle = ""
                    newProfileInstructions = ""
                }) {
                    Text("Отмена")
                }
            }
        )
    }
}
