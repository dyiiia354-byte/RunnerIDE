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
internal fun ThemeSettingsContent(
    themeConfig: ThemeConfig,
    onModeChange: (AppThemeMode) -> Unit,
    onSourceChange: (ColorSource) -> Unit,
    onSeedColorChange: (Int) -> Unit,
    onAmoledChange: (Boolean) -> Unit
) {
    var showColorPicker by remember { mutableStateOf(false) }
    val isDynamicAvailable = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    Column(modifier = Modifier.padding(14.dp)) {
        // 1. Режим: Системная / Светлая / Тёмная
        Text(
            text = "Режим",
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = TypeScale.body,
            fontWeight = FontWeight.Medium
        )
        Spacer(modifier = Modifier.height(10.dp))
        SegmentedChips(
            options = listOf(
                AppThemeMode.SYSTEM to "Системная",
                AppThemeMode.LIGHT to "Светлая",
                AppThemeMode.DARK to "Тёмная"
            ),
            selected = themeConfig.themeMode,
            onSelect = onModeChange
        )

        Spacer(modifier = Modifier.height(14.dp))

        // 2. Источник цвета: Обои / Свой цвет
        Text(
            text = "Источник цвета",
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = TypeScale.body,
            fontWeight = FontWeight.Medium
        )
        Spacer(modifier = Modifier.height(10.dp))
        SegmentedChips(
            options = listOf(
                ColorSource.DYNAMIC to "Обои",
                ColorSource.CUSTOM to "Свой цвет"
            ),
            // Без Android 12+ «Обои» недоступны - показываем выбранным «Свой цвет».
            selected = if (isDynamicAvailable) themeConfig.colorSource else ColorSource.CUSTOM,
            onSelect = onSourceChange,
            isEnabled = { it != ColorSource.DYNAMIC || isDynamicAvailable }
        )

        if (!isDynamicAvailable) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "«Обои» недоступны: требуется Android 12+",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = TypeScale.caption
            )
        }

        // 3. Палитра из 10-12 цветов + кастомный пикер
        if (themeConfig.colorSource == ColorSource.CUSTOM || !isDynamicAvailable) {
            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = "Палитра акцента",
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = TypeScale.label,
                fontWeight = FontWeight.Medium
            )
            Spacer(modifier = Modifier.height(10.dp))

            val presets = ThemeConfig.PRESET_COLORS
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    presets.take(6).forEach { colorInt ->
                        ColorCircle(
                            colorInt = colorInt,
                            isSelected = themeConfig.colorSource == ColorSource.CUSTOM && themeConfig.customSeedColor == colorInt,
                            onClick = { onSeedColorChange(colorInt) }
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    presets.drop(6).take(5).forEach { colorInt ->
                        ColorCircle(
                            colorInt = colorInt,
                            isSelected = themeConfig.colorSource == ColorSource.CUSTOM && themeConfig.customSeedColor == colorInt,
                            onClick = { onSeedColorChange(colorInt) }
                        )
                    }
                    // Кнопка кастомного пикера (плюс / палитра)
                    val isCustomPickerActive = themeConfig.colorSource == ColorSource.CUSTOM &&
                            !presets.contains(themeConfig.customSeedColor)
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(
                                if (isCustomPickerActive) Color(themeConfig.customSeedColor)
                                else MaterialTheme.colorScheme.surfaceContainerHighest
                            )
                            .border(
                                BorderStroke(
                                    if (isCustomPickerActive) 2.dp else 1.dp,
                                    if (isCustomPickerActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                                ),
                                CircleShape
                            )
                            .clickable { showColorPicker = true },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = RunnerIcons.Add,
                            contentDescription = "Выбрать свой цвет",
                            tint = if (isCustomPickerActive) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }
    }

    SettingsDivider()

    // 4. Тумблер «AMOLED чёрный»
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "AMOLED чёрный",
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = TypeScale.body
            )
            Text(
                text = "В тёмной теме чистый чёрный фон (#000000)",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = TypeScale.caption
            )
        }
        Switch(
            checked = themeConfig.isAmoled,
            onCheckedChange = onAmoledChange,
            colors = runnerSwitchColors()
        )
    }

    if (showColorPicker) {
        CustomColorPickerDialog(
            initialColor = themeConfig.customSeedColor,
            onDismiss = { showColorPicker = false },
            onApply = {
                onSeedColorChange(it)
                showColorPicker = false
            }
        )
    }
}


/**
 * Управление пользовательскими быстрыми сценариями.
 */
@Composable
internal fun CustomSuggestionsManager(
    customSuggestions: List<String>,
    onAddSuggestion: (String) -> Unit,
    onRemoveSuggestion: (Int) -> Unit
) {
    var newPromptText by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 8.dp)
    ) {
        Text(
            text = "Пользовательские сценарии",
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = TypeScale.label,
            fontWeight = FontWeight.Medium
        )
        Spacer(modifier = Modifier.height(6.dp))

        if (customSuggestions.isNotEmpty()) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                customSuggestions.forEachIndexed { idx, item ->
                    Surface(
                        shape = RunnerShapes.small,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.5f),
                        border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = RunnerIcons.ChatBubble,
                                contentDescription = null,
                                tint = SecondaryMint,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = item,
                                color = MaterialTheme.colorScheme.onSurface,
                                fontSize = TypeScale.label,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            IconButton(
                                onClick = { onRemoveSuggestion(idx) },
                                modifier = Modifier.size(22.dp)
                            ) {
                                Icon(
                                    imageVector = RunnerIcons.Close,
                                    contentDescription = "Удалить сценарий",
                                    tint = MaterialTheme.colorScheme.outline,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
        }

        // Строка добавления нового сценария
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            BasicTextField(
                value = newPromptText,
                onValueChange = { newPromptText = it },
                singleLine = true,
                textStyle = TextStyle(
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = TypeScale.label
                ),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                modifier = Modifier
                    .weight(1f)
                    .clip(RunnerShapes.small)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.5f))
                    .border(
                        BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
                        RunnerShapes.small
                    )
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                decorationBox = { innerTextField ->
                    if (newPromptText.isEmpty()) {
                        Text(
                            text = "Например: Проверить заряд батареи",
                            color = MaterialTheme.colorScheme.outline,
                            fontSize = TypeScale.label
                        )
                    }
                    innerTextField()
                }
            )

            IconButton(
                onClick = {
                    val clean = newPromptText.trim()
                    if (clean.isNotBlank()) {
                        onAddSuggestion(clean)
                        newPromptText = ""
                    }
                },
                enabled = newPromptText.isNotBlank(),
                modifier = Modifier
                    .size(38.dp)
                    .clip(RunnerShapes.small)
                    .background(
                        if (newPromptText.isNotBlank()) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.surfaceContainerHigh
                    )
            ) {
                Icon(
                    imageVector = RunnerIcons.Add,
                    contentDescription = "Добавить",
                    tint = if (newPromptText.isNotBlank()) MaterialTheme.colorScheme.onPrimaryContainer
                    else MaterialTheme.colorScheme.outline,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}
