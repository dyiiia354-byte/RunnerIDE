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
 * Компактный сегментный переключатель: равные сегменты, выбранный залит
 * сплошным primary с текстом onPrimary. Раньше активный отличался только
 * тонкой рамкой и оттенком 14% - на свету было не понять, что включено.
 */
@Composable
internal fun <T> SegmentedChips(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    isEnabled: (T) -> Boolean = { true }
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        options.forEach { (value, label) ->
            val active = value == selected
            val enabled = isEnabled(value)
            val shape = RunnerShapes.small

            // Перетекание цвета вместо рывка: переключатель читается как один
            // контрол, а не как набор независимых кнопок
            val background by animateColorAsState(
                targetValue = when {
                    !enabled -> MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.3f)
                    active -> MaterialTheme.colorScheme.primary
                    else -> MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.55f)
                },
                animationSpec = MotionTokens.effectsFast(),
                label = "segment_background"
            )
            val labelColor by animateColorAsState(
                targetValue = when {
                    !enabled -> MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
                    active -> MaterialTheme.colorScheme.onPrimary
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                },
                animationSpec = MotionTokens.effectsFast(),
                label = "segment_label"
            )
            val borderColor by animateColorAsState(
                targetValue = when {
                    !enabled -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.2f)
                    active -> MaterialTheme.colorScheme.primary
                    else -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
                },
                animationSpec = MotionTokens.effectsFast(),
                label = "segment_border"
            )

            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = accessibleMinHeight())
                    .clip(shape)
                    .background(background)
                    .border(BorderStroke(1.dp, borderColor), shape)
                    .clickable(enabled = enabled) { onSelect(value) }
                    .padding(vertical = 7.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label,
                    color = labelColor,
                    fontSize = TypeScale.caption,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1,
                    textAlign = TextAlign.Center,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/**
 * Единый слайдер настроек: трек 3dp с засечками по шагам, бегунок 14dp
 * с кольцом цвета фона, снизу - границы диапазона и текущее значение по центру.
 *
 * Раньше температура и лимит шагов выглядели по-разному (гладкая полоска против
 * засечек, значение сбоку против подписи снизу), хотя это один и тот же контрол.
 */
@Composable
internal fun SettingSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    steps: Int,
    valueLabel: (Float) -> String,
    endDecimals: Int = 0
) {
    val span = (valueRange.endInclusive - valueRange.start).takeIf { it > 0f } ?: 1f
    val intervals = (steps + 1).coerceAtLeast(1)
    val stepSize = span / intervals
    val fraction = ((value - valueRange.start) / span).coerceIn(0f, 1f)
    val thumbSize = 14.dp
    val currentOnValueChange by rememberUpdatedState(onValueChange)

    fun snap(raw: Float): Float {
        val clamped = raw.coerceIn(valueRange.start, valueRange.endInclusive)
        val snapped = valueRange.start +
                Math.round((clamped - valueRange.start) / stepSize) * stepSize
        return snapped.coerceIn(valueRange.start, valueRange.endInclusive)
    }

    fun formatEnd(edge: Float): String =
        String.format(Locale.US, "%.${endDecimals}f", edge)

    Column(modifier = Modifier.fillMaxWidth()) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(30.dp)
                .pointerInput(valueRange, steps) {
                    val trackWidth = size.width.toFloat().coerceAtLeast(1f)
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        currentOnValueChange(
                            snap(valueRange.start + (down.position.x / trackWidth) * span)
                        )
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull() ?: break
                            if (!change.pressed) break
                            currentOnValueChange(
                                snap(valueRange.start + (change.position.x / trackWidth) * span)
                            )
                            change.consume()
                        }
                    }
                },
            contentAlignment = Alignment.CenterStart
        ) {
            val availableWidth = maxWidth - thumbSize

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            )

            Box(
                modifier = Modifier
                    .width(availableWidth * fraction + thumbSize / 2)
                    .height(3.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary)
            )

            // Засечки по шагам: для больших диапазонов прореживаем, чтобы не сливались
            val tickStep = when {
                intervals > 60 -> 10
                intervals > 30 -> 5
                else -> 1
            }
            for (index in 0..intervals) {
                if (index % tickStep != 0 && index != intervals) continue
                val tickFraction = index.toFloat() / intervals
                val isPassed = tickFraction <= fraction + 0.001f
                val isMajor = index == 0 || index == intervals || index % (tickStep * 2) == 0
                Box(
                    modifier = Modifier
                        .offset(x = availableWidth * tickFraction + (thumbSize - 2.dp) / 2)
                        .size(width = 2.dp, height = if (isMajor) 9.dp else 5.dp)
                        .clip(RoundedCornerShape(1.dp))
                        .background(
                            if (isPassed) {
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.85f)
                            } else {
                                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                            }
                        )
                )
            }

            Box(
                modifier = Modifier
                    .offset(x = availableWidth * fraction)
                    .size(thumbSize)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary)
                    .border(2.dp, MaterialTheme.colorScheme.surface, CircleShape)
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 2.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = formatEnd(valueRange.start),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = TypeScale.caption,
                fontFamily = FontFamily.Monospace
            )
            Text(
                text = valueLabel(value),
                color = MaterialTheme.colorScheme.primary,
                fontSize = TypeScale.caption,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = formatEnd(valueRange.endInclusive),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = TypeScale.caption,
                fontFamily = FontFamily.Monospace
            )
        }
    }
}


@Composable
internal fun SettingsGroup(
    title: String? = null,
    badgeText: String? = null,
    badgeColor: Color = MaterialTheme.colorScheme.primary,
    badgeContainerColor: Color = MaterialTheme.colorScheme.primary.copy(alpha = 0.15f),
    titleIcon: ImageVector? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    Column {
        if (title != null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(start = Spacing.xs, bottom = Spacing.sm)
            ) {
                if (titleIcon != null) {
                    Icon(
                        imageVector = titleIcon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(modifier = Modifier.width(Spacing.xs))
                }
                Text(
                    text = title,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = TypeScale.caption,
                    fontWeight = FontWeight.Medium,
                    letterSpacing = 0.2.sp,
                    modifier = Modifier.semantics { heading() }
                )
                if (badgeText != null) {
                    Spacer(modifier = Modifier.width(Spacing.sm))
                    Surface(
                        shape = RunnerShapes.tiny,
                        color = badgeContainerColor,
                        border = BorderStroke(0.5.dp, badgeColor.copy(alpha = 0.45f))
                    ) {
                        Text(
                            text = badgeText,
                            color = badgeColor,
                            fontSize = TypeScale.micro,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(
                                horizontal = Spacing.xs + 2.dp,
                                vertical = 2.dp
                            )
                        )
                    }
                }
            }
        }
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            border = BorderStroke(
                0.6.dp,
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
            ),
            shape = RunnerShapes.medium,
            modifier = Modifier.fillMaxWidth()
        ) {
            content()
        }
    }
}

@Composable
internal fun SettingsRow(
    label: String,
    value: String,
    onClick: () -> Unit,
    mono: Boolean = false,
    valueColor: Color = Color.Unspecified,
    icon: ImageVector? = null
) {
    val resolvedValueColor = if (valueColor != Color.Unspecified) valueColor else MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) { role = Role.Button }
            .clickable { onClick() }
            .padding(horizontal = Spacing.lg, vertical = Spacing.md),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RunnerShapes.small)
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.10f))
                    .border(
                        BorderStroke(
                            0.6.dp,
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
                        ),
                        RunnerShapes.small
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
            }
            Spacer(modifier = Modifier.width(Spacing.md))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = TypeScale.body
            )
            Spacer(modifier = Modifier.height(Spacing.xxs))
            Text(
                text = value,
                color = resolvedValueColor,
                fontSize = TypeScale.caption,
                fontFamily = if (mono) FontFamily.Monospace else FontFamily.Default,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Icon(
            imageVector = RunnerIcons.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.outline,
            modifier = Modifier.size(17.dp)
        )
    }
}

@Composable
internal fun SettingsDivider() {
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f), thickness = 0.5.dp)
}

/**
 * Статус проверки связи + триггер в одном виджете: тап по плашке запускает
 * проверку заново. Состояния: ожидание (приглашение), тест (спиннер),
 * результат (цветной бейдж - успех/доступен/ошибка вроде 403).
 */
@Composable
internal fun ConnectionStatusWidget(
    isTesting: Boolean,
    result: ConnectionTestResult?,
    onCheck: () -> Unit
) {
    val diagnosis = remember(result) { ConnectionDiagnosis.of(result) }
    val errorColor = MaterialTheme.colorScheme.error
    val bg = when {
        isTesting -> MaterialTheme.colorScheme.surfaceContainerHighest
        result == null -> MaterialTheme.colorScheme.primary.copy(alpha = 0.10f)
        result.isSuccess -> StatusSuccess.copy(alpha = 0.12f)
        result.isReachable -> StatusWarning.copy(alpha = 0.12f)
        else -> errorColor.copy(alpha = 0.12f)
    }
    val border = when {
        isTesting -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
        result == null -> MaterialTheme.colorScheme.primary.copy(alpha = 0.30f)
        result.isSuccess -> StatusSuccess.copy(alpha = 0.35f)
        result.isReachable -> StatusWarning.copy(alpha = 0.35f)
        else -> errorColor.copy(alpha = 0.35f)
    }
    val accent = when {
        isTesting -> MaterialTheme.colorScheme.outline
        result == null -> MaterialTheme.colorScheme.primary
        result.isSuccess -> StatusSuccess
        result.isReachable -> StatusWarning
        else -> errorColor
    }
    val shape = RunnerShapes.small

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(bg)
            .border(BorderStroke(1.dp, border), shape)
            .clickable(enabled = !isTesting) { onCheck() }
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            when {
                isTesting -> CircularProgressIndicator(
                    modifier = Modifier.size(14.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.primary
                )

                result == null -> Icon(
                    imageVector = RunnerIcons.NetworkCheck,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(15.dp)
                )

                else -> Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(accent)
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = when {
                        isTesting -> "Проверка…"
                        result == null -> "Проверить соединение"
                        result.isSuccess -> result.message
                        else -> diagnosis?.title ?: result.message
                    },
                    color = if (result == null && !isTesting) MaterialTheme.colorScheme.onSurface else accent,
                    fontSize = TypeScale.label,
                    fontWeight = FontWeight.Medium,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
                if (!isTesting && result == null) {
                    Text(
                        text = "Нажмите, чтобы запустить проверку соединения",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = TypeScale.caption
                    )
                } else if (!isTesting && diagnosis != null) {
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(
                        text = diagnosis.detail,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = TypeScale.caption,
                        lineHeight = 16.sp
                    )
                }
            }

            if (!isTesting) {
                Icon(
                    imageVector = RunnerIcons.Refresh,
                    contentDescription = if (result == null) null else "Проверить заново",
                    tint = accent.copy(alpha = 0.75f),
                    modifier = Modifier.size(15.dp)
                )
            }
        }
    }
}

internal fun isValidHttpUrl(value: String): Boolean {
    val trimmed = value.trim()
    if (trimmed.isBlank()) return false
    return try {
        val uri = URI(trimmed)
        val scheme = uri.scheme?.lowercase()
        (scheme == "http" || scheme == "https") && !uri.host.isNullOrBlank()
    } catch (e: Exception) {
        false
    }
}

internal fun isPersistableReverseProxyUrl(value: String): Boolean {
    val trimmed = value.trim()
    return trimmed.isEmpty() || isValidHttpUrl(trimmed)
}

internal fun mergeUniqueSuggestion(existing: List<String>, candidate: String): List<String> {
    val clean = candidate.trim()
    if (clean.isEmpty()) return existing
    val normalizedExisting = existing.map { it.trim().lowercase(Locale.ROOT) }.toSet()
    if (clean.lowercase(Locale.ROOT) in normalizedExisting) return existing
    return existing + clean
}

internal fun readClipboard(context: Context): String {
    val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return ""
    val clip = manager.primaryClip ?: return ""
    if (clip.itemCount <= 0) return ""
    return clip.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
}

@Composable
internal fun runnerSwitchColors() = SwitchDefaults.colors(
    checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
    checkedTrackColor = MaterialTheme.colorScheme.primary,
    uncheckedThumbColor = MaterialTheme.colorScheme.outline,
    uncheckedTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest
)
