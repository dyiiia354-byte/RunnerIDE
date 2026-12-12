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
internal fun TtsSettingsCard(
    viewModel: MainViewModel,
    appSettings: AppSettings
) {
    val availableVoices by viewModel.availableVoices.collectAsState()

    SettingsGroup("Озвучка и речь (TTS)") {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Озвучивать ответы голосом (TTS)",
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = TypeScale.body
                )
                Text(
                    text = if (appSettings.autoSpeakResponses) {
                        "Агент автоматически читает ответы вслух"
                    } else {
                        "Озвучка только по кнопке у сообщений"
                    },
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = TypeScale.caption
                )
            }
            Switch(
                checked = appSettings.autoSpeakResponses,
                onCheckedChange = {
                    viewModel.updateSettings(appSettings.copy(autoSpeakResponses = it))
                },
                colors = runnerSwitchColors()
            )
        }

        SettingsDivider()

        // Скорость речи
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = "Скорость речи",
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = TypeScale.body,
                fontWeight = FontWeight.Medium
            )
            Spacer(modifier = Modifier.height(10.dp))
            SegmentedChips(
                options = AppSettings.TTS_SPEED_PRESETS.map { speed ->
                    speed to "${speed}x"
                },
                selected = appSettings.ttsSpeed,
                onSelect = {
                    viewModel.updateSettings(appSettings.copy(ttsSpeed = it))
                }
            )
        }

        SettingsDivider()

        // Высота тона речи
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = "Высота тона речи",
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = TypeScale.body,
                fontWeight = FontWeight.Medium
            )
            Spacer(modifier = Modifier.height(10.dp))
            SegmentedChips(
                options = listOf(
                    0.8f to "Низкий",
                    1.0f to "Обычный",
                    1.2f to "Высокий"
                ),
                selected = appSettings.ttsPitch,
                onSelect = {
                    viewModel.updateSettings(appSettings.copy(ttsPitch = it))
                }
            )
        }

        // Выбор системного голоса (если доступен список)
        if (availableVoices.isNotEmpty()) {
            SettingsDivider()
            Column(modifier = Modifier.padding(14.dp)) {
                Text(
                    text = "Голос озвучки",
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = TypeScale.body,
                    fontWeight = FontWeight.Medium
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val isDefSelected = appSettings.ttsVoiceName.isBlank()
                    Surface(
                        shape = RunnerShapes.large,
                        color = if (isDefSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f) else MaterialTheme.colorScheme.surfaceContainerLowest,
                        border = if (isDefSelected) BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary) else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
                        modifier = Modifier.bounceClick { viewModel.updateSettings(appSettings.copy(ttsVoiceName = "")) }
                    ) {
                        Text(
                            text = "По умолчанию",
                            fontSize = TypeScale.caption,
                            color = if (isDefSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }

                    availableVoices.forEach { voice ->
                        val isSelected = appSettings.ttsVoiceName == voice.name
                        Surface(
                            shape = RunnerShapes.large,
                            color = if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f) else MaterialTheme.colorScheme.surfaceContainerLowest,
                            border = if (isSelected) BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary) else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
                            modifier = Modifier.bounceClick { viewModel.updateSettings(appSettings.copy(ttsVoiceName = voice.name)) }
                        ) {
                            Text(
                                text = voice.displayName,
                                fontSize = TypeScale.caption,
                                color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
            }
        }

        SettingsDivider()

        // Кнопка «Прослушать пример»
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "Проверить звучание",
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = TypeScale.label
            )
            val previewInteractionSource = remember { MutableInteractionSource() }
            OutlinedButton(
                onClick = { viewModel.previewTtsVoice() },
                interactionSource = previewInteractionSource,
                modifier = Modifier.bounceOnPress(previewInteractionSource),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Icon(
                    imageVector = RunnerIcons.VolumeUp,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("Слушать пример", fontSize = TypeScale.label)
            }
        }
    }
}

@Composable
internal fun VibrationSettingsCard(
    viewModel: MainViewModel,
    appSettings: AppSettings
) {
    val context = LocalContext.current
    SettingsGroup("Вибрация и тактильный отклик") {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Тактильный отклик (вибрация)",
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = TypeScale.body
                )
                Text(
                    text = if (appSettings.hapticEnabled) "Вибрация включена для ключевых событий" else "Вибрация полностью отключена",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = TypeScale.caption
                )
            }
            Switch(
                checked = appSettings.hapticEnabled,
                onCheckedChange = {
                    viewModel.updateSettings(appSettings.copy(hapticEnabled = it))
                    if (it) viewModel.testHaptic(appSettings.hapticIntensity)
                },
                colors = runnerSwitchColors()
            )
        }

        SettingsDivider()
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = "Сила вибрации",
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = TypeScale.body,
                fontWeight = FontWeight.Medium
            )
            Spacer(modifier = Modifier.height(10.dp))
            SegmentedChips(
                options = listOf(
                    1 to "Слабая",
                    2 to "Средняя",
                    3 to "Сильная"
                ),
                selected = appSettings.hapticIntensity,
                onSelect = {
                    if (!appSettings.hapticEnabled) {
                        viewModel.updateSettings(appSettings.copy(hapticEnabled = true, hapticIntensity = it))
                    } else {
                        viewModel.updateSettings(appSettings.copy(hapticIntensity = it))
                    }
                    viewModel.testHaptic(it)
                }
            )
            Spacer(modifier = Modifier.height(12.dp))
            var isHapticTestRunning by remember { mutableStateOf(false) }
            LaunchedEffect(isHapticTestRunning) {
                if (isHapticTestRunning) {
                    kotlinx.coroutines.delay(3000L)
                    isHapticTestRunning = false
                }
            }
            Button(
                onClick = {
                    if (isHapticTestRunning) {
                        viewModel.stopHapticTest()
                        isHapticTestRunning = false
                    } else {
                        if (!appSettings.hapticEnabled) {
                            viewModel.updateSettings(appSettings.copy(hapticEnabled = true))
                        }
                        val hasVib = viewModel.hapticManager.hasVibrator()
                        if (hasVib) {
                            Toast.makeText(context, "Тест вибрации запущен (3 сек)…", Toast.LENGTH_SHORT).show()
                        } else {
                            Toast.makeText(context, "На устройстве нет вибромотора", Toast.LENGTH_LONG).show()
                        }
                        viewModel.testHaptic3Seconds(appSettings.hapticIntensity)
                        isHapticTestRunning = true
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                shape = RunnerShapes.small,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isHapticTestRunning) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = if (isHapticTestRunning) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.primary
                ),
                border = BorderStroke(0.6.dp, if (isHapticTestRunning) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
            ) {
                Text(
                    text = if (isHapticTestRunning) "Остановить тест вибрации" else "Тест вибрации (3 сек)",
                    fontSize = TypeScale.label,
                    fontWeight = FontWeight.Medium
                )
            }
        }

        if (appSettings.hapticEnabled) {
            SettingsDivider()

            Text(
                text = "События для вибрации",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = TypeScale.caption,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(start = 14.dp, top = 8.dp, bottom = 4.dp)
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Отправка сообщения",
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = TypeScale.label,
                    modifier = Modifier.weight(1f)
                )
                Switch(
                    checked = appSettings.hapticOnSend,
                    onCheckedChange = {
                        viewModel.updateSettings(appSettings.copy(hapticOnSend = it))
                        if (it) viewModel.testHaptic(appSettings.hapticIntensity)
                    },
                    colors = runnerSwitchColors()
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Завершение задачи",
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = TypeScale.label,
                    modifier = Modifier.weight(1f)
                )
                Switch(
                    checked = appSettings.hapticOnComplete,
                    onCheckedChange = {
                        viewModel.updateSettings(appSettings.copy(hapticOnComplete = it))
                        if (it) viewModel.testHaptic(appSettings.hapticIntensity)
                    },
                    colors = runnerSwitchColors()
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Запрос подтверждения (план или операция)",
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = TypeScale.label,
                    modifier = Modifier.weight(1f)
                )
                Switch(
                    checked = appSettings.hapticOnConfirm,
                    onCheckedChange = {
                        viewModel.updateSettings(appSettings.copy(hapticOnConfirm = it))
                        if (it) viewModel.testHaptic(appSettings.hapticIntensity)
                    },
                    colors = runnerSwitchColors()
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Ошибка при выполнении",
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = TypeScale.label,
                    modifier = Modifier.weight(1f)
                )
                Switch(
                    checked = appSettings.hapticOnError,
                    onCheckedChange = {
                        viewModel.updateSettings(appSettings.copy(hapticOnError = it))
                        if (it) viewModel.testHaptic(appSettings.hapticIntensity)
                    },
                    colors = runnerSwitchColors()
                )
            }
        }
    }
}
