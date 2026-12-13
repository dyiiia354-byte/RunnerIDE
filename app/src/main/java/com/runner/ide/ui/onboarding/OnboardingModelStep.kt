package com.runner.ide.ui.onboarding

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.runner.ide.data.ModelAccess
import com.runner.ide.data.ModelCatalog
import com.runner.ide.data.ModelInfo
import com.runner.ide.data.ModelRecommendations
import com.runner.ide.data.Provider
import com.runner.ide.ui.MainViewModel
import com.runner.ide.ui.TermuxSetupWizardSection
import com.runner.ide.ui.components.BrandLogoOrMonogram
import com.runner.ide.ui.components.ProviderLogos
import com.runner.ide.ui.components.RunnerIcons
import com.runner.ide.ui.theme.RunnerShapes
import com.runner.ide.ui.theme.SecondaryMint
import com.runner.ide.ui.theme.StatusSuccess
import com.runner.ide.ui.theme.StatusWarning
import com.runner.ide.ui.theme.TypeScale

private const val FREE_PREVIEW = 3
private const val PAID_PREVIEW = 4

/**
 * Шаг 3 (опциональный): смена автовыбранной модели с проверкой tool calling
 * и сворачиваемая настройка среды Termux.
 */
@Composable
internal fun OnboardingModelStep(
    viewModel: MainViewModel,
    provider: Provider?,
    selectedModel: String,
    onSelectModel: (String) -> Unit,
    isChecking: Boolean,
    error: String?,
    onOpenChat: () -> Unit
) {
    val models = remember(provider?.models) {
        val all = provider?.models.orEmpty()
        val toolModels = all.filter { ModelCatalog.isChatAndToolModel(it.id, it.name) }
        toolModels.ifEmpty { all }
    }
    val recommended = remember(provider?.id, models) {
        provider?.let { ModelRecommendations.preferred(it.id, it.models) }
    }
    val providerId = provider?.id.orEmpty()
    val providerName = provider?.name.orEmpty()
    val providerBaseUrl = provider?.baseUrl.orEmpty()

    var query by remember(providerId) { mutableStateOf("") }
    var showAll by remember(providerId) { mutableStateOf(false) }
    var showTermuxSetup by remember { mutableStateOf(false) }

    val freeModels = remember(models, providerId, recommended) {
        models
            .filter { ModelAccess.isFreeWithLimits(providerId, it.id) }
            .recommendedFirst(recommended)
    }
    val paidModels = remember(models, providerId, recommended) {
        models
            .filterNot { ModelAccess.isFreeWithLimits(providerId, it.id) }
            .recommendedFirst(recommended)
    }
    val isSearching = query.isNotBlank()
    val freeResults = if (isSearching) freeModels.filter { it.matches(query) } else freeModels
    val paidResults = if (isSearching) paidModels.filter { it.matches(query) } else paidModels
    val freeVisible = if (isSearching || showAll) freeResults else freeResults.take(FREE_PREVIEW)
    val paidVisible = if (isSearching || showAll) paidResults else paidResults.take(PAID_PREVIEW)
    val hiddenCount =
        (freeResults.size - freeVisible.size) + (paidResults.size - paidVisible.size)

    LaunchedEffect(models, recommended, selectedModel) {
        if (selectedModel.isBlank()) {
            onSelectModel(recommended ?: models.firstOrNull()?.id.orEmpty())
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = RunnerIcons.CheckCircle,
                    contentDescription = null,
                    tint = StatusSuccess,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Модели загружены (${models.size})",
                    color = StatusSuccess,
                    fontSize = TypeScale.body,
                    fontWeight = FontWeight.Medium
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "Рекомендуемая модель уже выбрана. При желании выберите другую или настройте Termux ниже.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = TypeScale.body,
                lineHeight = 19.sp
            )
            Spacer(modifier = Modifier.height(10.dp))
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("Поиск по названию или ID", fontSize = TypeScale.label) },
                leadingIcon = {
                    Icon(
                        imageVector = RunnerIcons.Search,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.outline,
                        modifier = Modifier.size(18.dp)
                    )
                },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = "" }, modifier = Modifier.size(36.dp)) {
                            Icon(
                                imageVector = RunnerIcons.Close,
                                contentDescription = "Очистить поиск",
                                tint = MaterialTheme.colorScheme.outline,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                },
                singleLine = true,
                shape = RunnerShapes.medium,
                textStyle = TextStyle(fontSize = TypeScale.label)
            )
        }

        if (models.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Провайдер не вернул ни одной модели. Вернитесь назад и проверьте ключ.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = TypeScale.label
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (freeVisible.isNotEmpty()) {
                    item(key = "free_header") {
                        WizardModelGroupHeader("Бесплатные с ограничениями", freeResults.size)
                    }
                    items(freeVisible, key = { "model_${it.id}" }) { model ->
                        WizardModelRow(
                            model = model,
                            providerId = providerId,
                            providerName = providerName,
                            providerBaseUrl = providerBaseUrl,
                            isSelected = model.id == selectedModel,
                            isRecommended = model.id == recommended,
                            onSelect = { onSelectModel(model.id) }
                        )
                    }
                }

                if (paidVisible.isNotEmpty()) {
                    item(key = "paid_header") {
                        WizardModelGroupHeader("Платные", paidResults.size)
                    }
                    items(paidVisible, key = { "model_${it.id}" }) { model ->
                        WizardModelRow(
                            model = model,
                            providerId = providerId,
                            providerName = providerName,
                            providerBaseUrl = providerBaseUrl,
                            isSelected = model.id == selectedModel,
                            isRecommended = model.id == recommended,
                            onSelect = { onSelectModel(model.id) }
                        )
                    }
                }

                if (freeResults.isEmpty() && paidResults.isEmpty()) {
                    item(key = "empty_search") {
                        Text(
                            text = "Ничего не нашлось. Попробуйте другое название или ID.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = TypeScale.label,
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 24.dp)
                        )
                    }
                }

                if (!isSearching && hiddenCount > 0) {
                    item(key = "toggle_all") {
                        TextButton(
                            onClick = { showAll = !showAll },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = if (showAll) "Свернуть список" else "Показать все ($hiddenCount)",
                                fontSize = TypeScale.label
                            )
                        }
                    }
                }

                if (!isSearching && showAll && hiddenCount == 0) {
                    item(key = "collapse_all") {
                        TextButton(
                            onClick = { showAll = false },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Свернуть список", fontSize = TypeScale.label)
                        }
                    }
                }

                item(key = "termux_optional") {
                    Spacer(modifier = Modifier.height(6.dp))
                    TextButton(
                        onClick = { showTermuxSetup = !showTermuxSetup },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = if (showTermuxSetup) {
                                "Скрыть настройку Termux"
                            } else {
                                "Настроить среду Termux (опционально)"
                            },
                            fontSize = TypeScale.label
                        )
                    }
                    if (showTermuxSetup) {
                        TermuxSetupWizardSection(viewModel = viewModel)
                    }
                }
            }
        }

        if (error != null) {
            Text(
                text = error,
                color = MaterialTheme.colorScheme.error,
                fontSize = TypeScale.caption,
                lineHeight = 17.sp,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)
            )
        }

        Button(
            onClick = onOpenChat,
            enabled = selectedModel.isNotBlank() && !isChecking,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp)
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
                Text("Проверяю модель…", fontSize = TypeScale.body)
            } else {
                Text("Проверить модель и открыть чат", fontSize = TypeScale.body, fontWeight = FontWeight.Medium)
            }
        }
    }
}

private fun ModelInfo.matches(query: String): Boolean {
    val normalized = query.trim()
    if (normalized.isBlank()) return true
    return label.contains(normalized, ignoreCase = true) ||
        id.contains(normalized, ignoreCase = true)
}

private fun List<ModelInfo>.recommendedFirst(recommended: String?): List<ModelInfo> {
    if (recommended.isNullOrBlank()) return this
    val match = firstOrNull { it.id == recommended } ?: return this
    return listOf(match) + filterNot { it.id == recommended }
}

@Composable
private fun WizardModelGroupHeader(title: String, count: Int) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 10.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = TypeScale.caption,
            fontWeight = FontWeight.SemiBold
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = count.toString(),
            color = MaterialTheme.colorScheme.outline,
            fontSize = TypeScale.micro
        )
    }
}

@Composable
private fun WizardModelRow(
    model: ModelInfo,
    providerId: String,
    providerName: String,
    providerBaseUrl: String = "",
    isSelected: Boolean,
    isRecommended: Boolean,
    onSelect: () -> Unit
) {
    val modelLogo = remember(model.id, providerId, providerName, providerBaseUrl) {
        ProviderLogos.forModelOrProvider(
            modelId = model.id,
            providerId = providerId,
            providerName = providerName,
            baseUrl = providerBaseUrl
        )
    }

    Surface(
        onClick = onSelect,
        shape = RunnerShapes.medium,
        color = if (isSelected) {
            MaterialTheme.colorScheme.primary.copy(alpha = 0.10f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        border = BorderStroke(
            1.dp,
            if (isSelected) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
            } else {
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
            }
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ModelAvatar(
                modelId = model.id,
                providerName = providerName,
                providerBaseUrl = providerBaseUrl,
                logo = modelLogo
            )
            Spacer(modifier = Modifier.width(10.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = model.label,
                    color = if (isSelected) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    fontSize = TypeScale.body,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (isRecommended || model.id != model.label) {
                    Spacer(modifier = Modifier.height(3.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (isRecommended) {
                            Box(
                                modifier = Modifier
                                    .clip(RunnerShapes.pill)
                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f))
                                    .padding(horizontal = 6.dp, vertical = 1.dp)
                            ) {
                                Text(
                                    text = "Рекомендуем",
                                    color = MaterialTheme.colorScheme.primary,
                                    fontSize = TypeScale.micro,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                            Spacer(modifier = Modifier.width(6.dp))
                        }
                        if (model.id != model.label) {
                            Text(
                                text = model.id,
                                color = MaterialTheme.colorScheme.outline,
                                fontSize = TypeScale.micro,
                                fontFamily = FontFamily.Monospace,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                        }
                    }
                }
            }

            model.contextBadge?.let { badge ->
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = badge,
                    color = MaterialTheme.colorScheme.outline,
                    fontSize = TypeScale.micro,
                    fontFamily = FontFamily.Monospace
                )
            }

            Spacer(modifier = Modifier.width(8.dp))

            Box(
                modifier = Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(
                        if (isSelected) MaterialTheme.colorScheme.primary else Color.Transparent
                    )
                    .border(
                        1.dp,
                        if (isSelected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
                        },
                        CircleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                if (isSelected) {
                    Icon(
                        imageVector = RunnerIcons.Check,
                        contentDescription = "Выбрана",
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(13.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun ModelAvatar(
    modelId: String,
    providerName: String,
    providerBaseUrl: String,
    logo: ImageVector?
) {
    val tint = modelAvatarColor(modelId)
    val monogram = remember(modelId, providerName, providerBaseUrl) {
        ProviderLogos.monogramFor(
            modelId = modelId,
            providerName = providerName,
            baseUrl = providerBaseUrl
        )
    }

    Box(
        modifier = Modifier
            .size(34.dp)
            .clip(CircleShape)
            .background(tint.copy(alpha = 0.14f))
            .border(1.dp, tint.copy(alpha = 0.28f), CircleShape),
        contentAlignment = Alignment.Center
    ) {
        BrandLogoOrMonogram(
            logo = logo,
            monogram = monogram,
            tint = tint,
            iconSize = 18.dp,
            fontSize = 11.sp
        )
    }
}

@Composable
private fun modelAvatarColor(key: String): Color {
    val palette = listOf(
        MaterialTheme.colorScheme.primary,
        MaterialTheme.colorScheme.tertiary,
        SecondaryMint,
        StatusSuccess,
        StatusWarning,
        Color(0xFFB39DDB),
        Color(0xFFF48FB1),
        Color(0xFF4DD0E1)
    )
    return palette[key.hashCode().mod(palette.size)]
}
