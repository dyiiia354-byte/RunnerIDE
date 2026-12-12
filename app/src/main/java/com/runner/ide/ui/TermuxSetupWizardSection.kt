package com.runner.ide.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.runner.ide.openAppSettings
import com.runner.ide.tools.ShizukuBridge
import com.runner.ide.tools.TermuxBridge
import com.runner.ide.ui.components.RunnerIcons
import com.runner.ide.ui.theme.RunnerShapes
import com.runner.ide.ui.theme.StatusSuccess
import com.runner.ide.ui.theme.StatusWarning
import com.runner.ide.ui.theme.TypeScale
import kotlinx.coroutines.launch

/**
 * Пошаговый мастер подключения среды выполнения (Termux / Shizuku).
 * Используется в OnboardingWizard и на отдельном экране в Настройках.
 */
@Composable
fun TermuxSetupWizardSection(
    viewModel: MainViewModel,
    onOpenAppSettings: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var refreshTick by remember { mutableStateOf(0) }
    var bootstrapRunning by remember { mutableStateOf(false) }
    var bootstrapOutput by remember { mutableStateOf<String?>(null) }

    val checklist = remember(refreshTick) { TermuxBridge.getSetupChecklist(context) }
    val shizukuStatus = remember(refreshTick) {
        if (ShizukuBridge.isInstalled(context)) "Установлен — доступен расширенный режим"
        else "Не установлен (необязательно)"
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = "Termux даёт агенту и встроенной IDE полноценные git, python, node и компиляторы. Выполните 3 шага ниже:",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = TypeScale.label,
            lineHeight = 18.sp
        )

        // Шаг 1: Установка Termux
        SetupStepCard(
            stepNumber = "1",
            title = "Установите Termux (F-Droid / GitHub)",
            subtitle = when {
                !checklist.installed -> "Termux не найден. Ставьте сборку с F-Droid или GitHub (не из Play Store)."
                !checklist.versionSupported -> "Установлен Termux v${checklist.version ?: "?"}, нужна версия 0.109+."
                else -> "Установлен Termux v${checklist.version ?: "?"}"
            },
            completed = checklist.installed && checklist.versionSupported
        ) {
            if (!checklist.installed) {
                OutlinedButton(
                    onClick = {
                        runCatching {
                            context.startActivity(
                                Intent(Intent.ACTION_VIEW, Uri.parse("https://f-droid.org/packages/com.termux/"))
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(RunnerIcons.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Скачать Termux (F-Droid)")
                }
            }
        }

        // Шаг 2: Разрешение RUN_COMMAND
        SetupStepCard(
            stepNumber = "2",
            title = "Выдайте разрешение RUN_COMMAND",
            subtitle = if (checklist.hasRunCommandPermission) {
                "Разрешение com.termux.permission.RUN_COMMAND выдано."
            } else {
                "Настройки Android → Приложения → Runner → Дополнительные разрешения → Run commands in Termux."
            },
            completed = checklist.hasRunCommandPermission
        ) {
            if (!checklist.hasRunCommandPermission) {
                OutlinedButton(
                    onClick = {
                        if (onOpenAppSettings != null) onOpenAppSettings() else openAppSettings(context)
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(RunnerIcons.Settings, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Открыть настройки Runner")
                }
            }
        }

        // Шаг 3: Установка git / python / node и allow-external-apps
        SetupStepCard(
            stepNumber = "3",
            title = "Настройте пакеты (git, python, nodejs)",
            subtitle = "Включает allow-external-apps=true и устанавливает базовый стек разработки.",
            completed = false
        ) {
            Surface(
                shape = RunnerShapes.small,
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = TermuxBridge.BOOTSTRAP_SCRIPT,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(10.dp)
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cb.setPrimaryClip(ClipData.newPlainText("Termux Setup", TermuxBridge.BOOTSTRAP_SCRIPT))
                        Toast.makeText(context, "Скрипт скопирован", Toast.LENGTH_SHORT).show()
                        TermuxBridge.buildLaunchIntent(context)?.let { runCatching { context.startActivity(it) } }
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(RunnerIcons.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.width(5.dp))
                    Text("Копировать")
                }
                Button(
                    enabled = checklist.isReady && !bootstrapRunning,
                    onClick = {
                        bootstrapRunning = true
                        bootstrapOutput = "Запускаю установку в Termux…"
                        viewModel.updateAppSettings { copy(termuxEnabled = true) }
                        scope.launch {
                            val res = TermuxBridge.run(
                                context = context,
                                command = TermuxBridge.BOOTSTRAP_SCRIPT,
                                timeoutSeconds = 180,
                                label = "Termux Setup"
                            )
                            bootstrapRunning = false
                            bootstrapOutput = res
                        }
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(RunnerIcons.PlayArrow, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(if (bootstrapRunning) "Установка…" else "Запустить")
                }
            }
            bootstrapOutput?.let { out ->
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = out.take(600),
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Статус Shizuku + кнопка перепроверки
        Surface(
            shape = RunnerShapes.medium,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(0.7.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Shizuku (опционально)",
                        fontSize = TypeScale.label,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = shizukuStatus,
                        fontSize = TypeScale.caption,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                OutlinedButton(onClick = {
                    refreshTick++
                    if (TermuxBridge.getSetupChecklist(context).isReady) {
                        viewModel.updateAppSettings { copy(termuxEnabled = true) }
                    }
                }) {
                    Icon(RunnerIcons.Refresh, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.width(5.dp))
                    Text("Проверить")
                }
            }
        }
    }
}

@Composable
private fun SetupStepCard(
    stepNumber: String,
    title: String,
    subtitle: String,
    completed: Boolean,
    content: @Composable () -> Unit
) {
    Surface(
        shape = RunnerShapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(
            0.8.dp,
            if (completed) StatusSuccess.copy(alpha = 0.45f)
            else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = if (completed) RunnerIcons.CheckCircle else RunnerIcons.Terminal,
                    contentDescription = null,
                    tint = if (completed) StatusSuccess else StatusWarning,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "$stepNumber. $title",
                    fontSize = TypeScale.label,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            Text(
                text = subtitle,
                fontSize = TypeScale.caption,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                lineHeight = 16.sp
            )
            content()
        }
    }
}
