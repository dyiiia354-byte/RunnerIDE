package com.runner.ide.ui.onboarding

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.runner.ide.ui.components.RunnerIcons
import com.runner.ide.ui.theme.GoogleSansDisplay
import com.runner.ide.ui.theme.RunnerShapes
import com.runner.ide.ui.theme.TypeScale

/**
 * Шаг 1: Быстрый старт и выбор пресета провайдера.
 * Объединяет краткое представление приложения с карточками провайдеров,
 * сокращая путь до первого ответа модели на один экран.
 */
@Composable
internal fun OnboardingProviderStep(
    options: List<OnboardingProviderOption>,
    onSelect: (OnboardingProviderOption) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 12.dp)
    ) {
        Text(
            text = "Быстрый старт",
            fontFamily = GoogleSansDisplay,
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = 28.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = (-0.3).sp
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "Выберите провайдера — адрес API подставится сам, а ключ хранится только на этом устройстве в Android Keystore.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = TypeScale.body,
            lineHeight = 19.sp
        )
        Spacer(modifier = Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            QuickFeatureBadge(label = "Без бэкенда", modifier = Modifier.weight(1f))
            QuickFeatureBadge(label = "Чат | Код", modifier = Modifier.weight(1f))
            QuickFeatureBadge(label = "AES-256", modifier = Modifier.weight(1f))
        }

        Spacer(modifier = Modifier.height(16.dp))

        options.forEach { option ->
            ProviderOptionCard(option = option, onClick = { onSelect(option) })
            Spacer(modifier = Modifier.height(8.dp))
        }

        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = "Доступ к файлам попросим позже, когда он понадобится. Если ключа пока нет, нажмите «Пропустить» и добавьте его в настройках.",
            color = MaterialTheme.colorScheme.outline,
            fontSize = TypeScale.caption,
            lineHeight = 17.sp
        )
    }
}

@Composable
private fun QuickFeatureBadge(
    label: String,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(RunnerShapes.small)
            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.10f))
            .padding(horizontal = 8.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = MaterialTheme.colorScheme.primary,
            fontSize = TypeScale.micro,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun ProviderOptionCard(
    option: OnboardingProviderOption,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RunnerShapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(
            0.8.dp,
            if (option.badge == "Рекомендуем") {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
            } else {
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
            }
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RunnerShapes.small)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = option.icon ?: RunnerIcons.Settings,
                    contentDescription = null,
                    tint = if (option.badge == "Рекомендуем") {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.size(19.dp)
                )
            }
            Spacer(modifier = Modifier.width(11.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = option.title,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = TypeScale.body,
                        fontWeight = FontWeight.Medium
                    )
                    if (option.badge != null) {
                        Spacer(modifier = Modifier.width(7.dp))
                        Text(
                            text = option.badge,
                            color = if (option.badge == "Рекомендуем") {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.outline
                            },
                            fontSize = TypeScale.micro,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
                Text(
                    text = option.subtitle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = TypeScale.caption,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.width(6.dp))
            Icon(
                imageVector = RunnerIcons.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.outline,
                modifier = Modifier.size(17.dp)
            )
        }
    }
}
