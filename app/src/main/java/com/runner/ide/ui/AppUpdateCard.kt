package com.runner.ide.ui

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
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
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.runner.ide.data.AppReleaseInfo
import com.runner.ide.data.AppUpdater
import com.runner.ide.data.UpdateCheckResult
import com.runner.ide.ui.components.RunnerIcons
import com.runner.ide.ui.theme.StatusSuccess
import com.runner.ide.ui.theme.TypeScale
import kotlinx.coroutines.launch
import java.io.File

/**
 * Секция проверки и установки обновлений Runner IDE через GitHub Releases
 * с верификацией SHA-256.
 */
@Composable
internal fun AppUpdateSection() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val currentVersion = remember { AppUpdater.currentVersionName(context) }

    var isChecking by remember { mutableStateOf(false) }
    var isDownloading by remember { mutableStateOf(false) }
    var downloadProgress by remember { mutableFloatStateOf(0f) }
    var statusText by remember { mutableStateOf("Текущая версия: v$currentVersion") }
    var statusError by remember { mutableStateOf<String?>(null) }
    var availableRelease by remember { mutableStateOf<AppReleaseInfo?>(null) }
    var verifiedApk by remember { mutableStateOf<File?>(null) }

    fun launchInstall(apk: File) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !context.packageManager.canRequestPackageInstalls()
        ) {
            Toast.makeText(
                context,
                "Разрешите установку из этого источника для Runner IDE",
                Toast.LENGTH_LONG
            ).show()
            val permIntent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { context.startActivity(permIntent) }
            return
        }
        runCatching {
            context.startActivity(AppUpdater.buildInstallIntent(context, apk))
        }.onFailure { err ->
            statusError = "Не удалось открыть установщик: ${err.message}"
        }
    }

    SettingsGroup("Обновления") {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = statusText,
                color = if (availableRelease != null) StatusSuccess else MaterialTheme.colorScheme.onSurface,
                fontSize = TypeScale.body,
                fontWeight = FontWeight.Medium
            )

            statusError?.let { err ->
                Text(
                    text = err,
                    color = MaterialTheme.colorScheme.error,
                    fontSize = TypeScale.caption,
                    lineHeight = 16.sp
                )
            }

            availableRelease?.let { release ->
                if (release.notes.isNotBlank()) {
                    Text(
                        text = release.notes.take(400),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = TypeScale.caption,
                        lineHeight = 16.sp,
                        maxLines = 6,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                val sizeMb = if (release.apkSizeBytes > 0L) {
                    "%.1f МБ".format(release.apkSizeBytes / (1024.0 * 1024.0))
                } else ""
                val shaNote = if (release.sha256Url != null) "SHA-256 проверка включена" else "без .sha256"
                Text(
                    text = listOf(release.apkName, sizeMb, shaNote).filter { it.isNotBlank() }.joinToString(" · "),
                    color = MaterialTheme.colorScheme.outline,
                    fontSize = TypeScale.micro
                )
            }

            if (isDownloading) {
                LinearProgressIndicator(
                    progress = { downloadProgress },
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Spacer(modifier = Modifier.height(2.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        isChecking = true
                        statusError = null
                        verifiedApk = null
                        scope.launch {
                            when (val res = AppUpdater.checkForUpdate(context)) {
                                is UpdateCheckResult.UpToDate -> {
                                    availableRelease = null
                                    statusText = "Установлена актуальная версия (v${res.currentVersion})"
                                }
                                is UpdateCheckResult.Available -> {
                                    availableRelease = res.release
                                    statusText = "Доступна версия ${res.release.tagName} (сейчас v${res.currentVersion})"
                                }
                                is UpdateCheckResult.Error -> {
                                    statusError = res.message
                                }
                            }
                            isChecking = false
                        }
                    },
                    enabled = !isChecking && !isDownloading,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(RunnerIcons.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (isChecking) "Проверяю…" else "Проверить")
                }

                val rel = availableRelease
                if (rel != null) {
                    Button(
                        onClick = {
                            val readyApk = verifiedApk
                            if (readyApk != null && readyApk.exists()) {
                                launchInstall(readyApk)
                                return@Button
                            }
                            isDownloading = true
                            downloadProgress = 0f
                            statusError = null
                            scope.launch {
                                val res = AppUpdater.downloadAndVerifyApk(context, rel) { p ->
                                    downloadProgress = p
                                }
                                isDownloading = false
                                res.onSuccess { file ->
                                    verifiedApk = file
                                    statusText = "APK проверен (SHA-256 OK) и готов к установке"
                                    launchInstall(file)
                                }.onFailure { err ->
                                    statusError = err.message ?: "Ошибка загрузки обновления"
                                }
                            }
                        },
                        enabled = !isDownloading,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            when {
                                isDownloading -> "${(downloadProgress * 100).toInt()}%"
                                verifiedApk != null -> "Установить"
                                else -> "Скачать APK"
                            }
                        )
                    }
                }
            }
        }
    }
}
