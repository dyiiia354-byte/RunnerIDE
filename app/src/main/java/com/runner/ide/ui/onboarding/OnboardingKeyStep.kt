package com.runner.ide.ui.onboarding

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.runner.ide.data.ConnectionTestResult
import com.runner.ide.data.isApiKeyOptional
import com.runner.ide.ui.components.RunnerIcons
import com.runner.ide.ui.components.openExternalUrl
import com.runner.ide.ui.theme.GoogleSansDisplay
import com.runner.ide.ui.theme.RunnerShapes
import com.runner.ide.ui.theme.StatusSuccess
import com.runner.ide.ui.theme.TypeScale

/**
 * Шаг 2: Вставка API-ключа, мгновенная проверка соединения ([ConnectionTestResult])
 * и автовыбор рекомендуемой модели. После успешной проверки пользователь может
 * сразу перейти в чат или при желании сменить модель.
 */
@Composable
internal fun OnboardingKeyStep(
    providerName: String,
    option: OnboardingProviderOption?,
    apiKey: String,
    onApiKeyChange: (String) -> Unit,
    baseUrl: String,
    onBaseUrlChange: (String) -> Unit,
    showBaseUrl: Boolean,
    onToggleBaseUrl: () -> Unit,
    isCustom: Boolean,
    isChecking: Boolean,
    connectionResult: ConnectionTestResult?,
    autoSelectedModel: String,
    error: String?,
    onPasteKey: () -> Unit,
    onCheck: () -> Unit,
    onStartChat: () -> Unit,
    onCustomizeModel: () -> Unit
) {
    val context = LocalContext.current
    var keyVisible by remember { mutableStateOf(false) }
    val keyOptional = option?.isLocal == true || isApiKeyOptional(baseUrl, option?.id.orEmpty())
    val readyToStart = connectionResult?.isSuccess == true && autoSelectedModel.isNotBlank() && error == null

    Column(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp)
        ) {
            Text(
                text = "Ключ $providerName",
                fontFamily = GoogleSansDisplay,
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 26.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = (-0.3).sp
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "Ключ хранится только на устройстве и отправляется напрямую провайдеру. После проверки мы автоматически выберем рекомендуемую модель.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = TypeScale.body,
                lineHeight = 19.sp
            )

            Spacer(modifier = Modifier.height(18.dp))

            OutlinedTextField(
                value = apiKey,
                onValueChange = onApiKeyChange,
                modifier = Modifier.fillMaxWidth(),
                label = { Text(if (keyOptional) "API-ключ (необязательно для локального сервера)" else "API-ключ") },
                placeholder = { Text(if (keyOptional) "Можно оставить пустым" else "Вставьте ключ") },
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
                            modifier = Modifier.size(19.dp)
                        )
                    }
                },
                shape = RunnerShapes.small
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onPasteKey) {
                    Text("Вставить из буфера", fontSize = TypeScale.label)
                }
                Spacer(modifier = Modifier.weight(1f))
                if (option?.keyUrl != null) {
                    TextButton(onClick = { openExternalUrl(context, option.keyUrl) }) {
                        Text("Где взять ключ", fontSize = TypeScale.label)
                    }
                }
            }

            if (!isCustom) {
                TextButton(onClick = onToggleBaseUrl) {
                    Text(
                        text = if (showBaseUrl) "Скрыть адрес API" else "Изменить адрес API",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = TypeScale.caption
                    )
                }
            }

            if (showBaseUrl || isCustom) {
                OutlinedTextField(
                    value = baseUrl,
                    onValueChange = onBaseUrlChange,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Base URL") },
                    placeholder = { Text("https://api.example.com/v1") },
                    singleLine = true,
                    textStyle = TextStyle(
                        fontSize = TypeScale.label,
                        fontFamily = FontFamily.Monospace
                    ),
                    shape = RunnerShapes.small
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Полный адрес OpenAI-совместимого API, обычно заканчивается на /v1.",
                    color = MaterialTheme.colorScheme.outline,
                    fontSize = TypeScale.caption
                )
            }

            if (connectionResult != null) {
                Spacer(modifier = Modifier.height(14.dp))
                ConnectionStatusCard(
                    result = connectionResult,
                    autoSelectedModel = autoSelectedModel
                )
            }

            if (error != null) {
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = error,
                    color = MaterialTheme.colorScheme.error,
                    fontSize = TypeScale.caption,
                    lineHeight = 17.sp
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (readyToStart) {
                Button(
                    onClick = onStartChat,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp),
                    shape = RunnerShapes.medium
                ) {
                    Text("Начать работу", fontSize = TypeScale.body, fontWeight = FontWeight.Medium)
                }
                OutlinedButton(
                    onClick = onCustomizeModel,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(46.dp),
                    shape = RunnerShapes.medium
                ) {
                    Text("Выбрать другую модель или настроить Termux", fontSize = TypeScale.label)
                }
            } else {
                Button(
                    onClick = onCheck,
                    enabled = !isChecking && baseUrl.isNotBlank() && (apiKey.isNotBlank() || keyOptional),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp),
                    shape = RunnerShapes.medium
                ) {
                    if (isChecking) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Проверяю подключение…", fontSize = TypeScale.body)
                    } else {
                        Text("Проверить ключ и подобрать модель", fontSize = TypeScale.body, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }
    }
}

@Composable
private fun ConnectionStatusCard(
    result: ConnectionTestResult,
    autoSelectedModel: String
) {
    val accent = if (result.isSuccess) StatusSuccess else MaterialTheme.colorScheme.error
    Surface(
        shape = RunnerShapes.medium,
        color = accent.copy(alpha = 0.10f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = if (result.isSuccess) RunnerIcons.CheckCircle else RunnerIcons.Error,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (result.isSuccess) {
                        "Подключено (${result.latencyMs} мс)"
                    } else {
                        result.statusCode?.let { "Ошибка HTTP $it" } ?: "Нет соединения"
                    },
                    color = accent,
                    fontSize = TypeScale.body,
                    fontWeight = FontWeight.SemiBold
                )
            }
            if (result.message.isNotBlank()) {
                Text(
                    text = result.message,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = TypeScale.caption,
                    lineHeight = 17.sp
                )
            }
            if (result.isSuccess && autoSelectedModel.isNotBlank()) {
                Text(
                    text = "Рекомендуемая модель: $autoSelectedModel",
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = TypeScale.caption,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
