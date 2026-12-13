package com.runner.ide.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.runner.ide.data.DisclosedContextItem
import com.runner.ide.data.InspectedApiExchange
import com.runner.ide.data.PrivacyAuditStore
import com.runner.ide.ui.components.RunnerIcons
import com.runner.ide.ui.theme.RunnerShapes
import com.runner.ide.ui.theme.StatusSuccess
import com.runner.ide.ui.theme.StatusWarning
import com.runner.ide.ui.theme.TypeScale
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Экран прозрачности и аудита приватности:
 * - Вкладка 0 («Панель приватности»): какие файлы, строки, вложения и объём контекста ушли провайдеру.
 * - Вкладка 1 («Инспектор запросов»): сырой JSON последних запросов и ответов с маскировкой ключей и заголовков.
 */
@Composable
fun PrivacyInspectorScreen(
    viewModel: MainViewModel,
    initialTab: Int = 0
) {
    var selectedTab by remember(initialTab) { mutableIntStateOf(initialTab.coerceIn(0, 1)) }
    val exchanges by PrivacyAuditStore.exchanges.collectAsState()
    val disclosures by PrivacyAuditStore.disclosures.collectAsState()
    val currentSessionId by viewModel.currentSessionId.collectAsState()
    val contextChars by viewModel.contextChars.collectAsState()

    val breakdown = remember(contextChars, disclosures, currentSessionId) {
        PrivacyAuditStore.analyzeConversationContext(viewModel.conversationJson, currentSessionId)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = selectedTab == 0,
                onClick = { selectedTab = 0 },
                label = { Text("Панель приватности (${disclosures.size})") },
                modifier = Modifier.weight(1f)
            )
            FilterChip(
                selected = selectedTab == 1,
                onClick = { selectedTab = 1 },
                label = { Text("Инспектор запросов (${exchanges.size})") },
                modifier = Modifier.weight(1f)
            )
        }

        if (selectedTab == 0) {
            PrivacyPanelTabContent(
                breakdown = breakdown,
                disclosures = disclosures,
                onClear = { PrivacyAuditStore.clearDisclosures() }
            )
        } else {
            RequestInspectorTabContent(
                exchanges = exchanges,
                onClear = { PrivacyAuditStore.clearExchanges() }
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PrivacyInspectorSheet(
    viewModel: MainViewModel,
    initialTab: Int = 0,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 640.dp)
                .navigationBarsPadding()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Приватность и инспектор API",
                    fontSize = TypeScale.title,
                    fontWeight = FontWeight.SemiBold
                )
                IconButton(onClick = onDismiss) {
                    Icon(RunnerIcons.Close, contentDescription = "Закрыть")
                }
            }
            PrivacyInspectorScreen(viewModel = viewModel, initialTab = initialTab)
        }
    }
}

@Composable
private fun PrivacyPanelTabContent(
    breakdown: com.runner.ide.data.ContextPrivacyBreakdown,
    disclosures: List<DisclosedContextItem>,
    onClear: () -> Unit
) {
    Surface(
        shape = RunnerShapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(0.7.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "Структура активного контекста",
                fontWeight = FontWeight.SemiBold,
                fontSize = TypeScale.body
            )
            Text(
                text = "Всего: ${breakdown.totalChars} симв. (≈ ${breakdown.estimatedTokens} токенов) · " +
                    "Файлов в журнале: ${breakdown.uniqueFilesCount}",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = TypeScale.caption
            )
            val denom = breakdown.totalChars.coerceAtLeast(1).toFloat()
            BreakdownBarRow("Системный промпт / RUNNER.md / Память", breakdown.systemChars, breakdown.systemChars / denom)
            BreakdownBarRow("Файлы, вложения и выводы тулов", breakdown.filesAndToolsChars, breakdown.filesAndToolsChars / denom)
            BreakdownBarRow("Реплики диалога", breakdown.dialogChars, breakdown.dialogChars / denom)

            if (breakdown.uniqueHosts.isNotEmpty()) {
                Text(
                    text = "Хосты получателей: ${breakdown.uniqueHosts.joinToString(", ")}",
                    color = MaterialTheme.colorScheme.primary,
                    fontSize = TypeScale.caption,
                    fontFamily = FontFamily.Monospace
                )
            }
        }
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "Отправленные файлы и ресурсы",
            fontWeight = FontWeight.SemiBold,
            fontSize = TypeScale.label
        )
        if (disclosures.isNotEmpty()) {
            TextButton(onClick = onClear) {
                Text("Очистить", fontSize = TypeScale.caption)
            }
        }
    }

    if (disclosures.isEmpty()) {
        EmptyAuditCard(
            title = "Файлы ещё не отправлялись провайдеру",
            subtitle = "Когда агент прочитает файл, диапазон строк, RUNNER.md или вы прикрепите документ, запись появится здесь."
        )
    } else {
        disclosures.forEach { item ->
            DisclosureCard(item)
        }
    }
}

@Composable
private fun BreakdownBarRow(label: String, chars: Int, fraction: Float) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(text = label, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(text = "$chars симв.", fontSize = 11.sp, fontFamily = FontFamily.Monospace)
        }
        LinearProgressIndicator(
            progress = { fraction.coerceIn(0f, 1f) },
            modifier = Modifier
                .fillMaxWidth()
                .height(5.dp)
        )
    }
}

@Composable
private fun DisclosureCard(item: DisclosedContextItem) {
    val timeStr = remember(item.timestamp) { formatAuditTime(item.timestamp) }
    Surface(
        shape = RunnerShapes.small,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(11.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = item.pathOrName,
                    fontSize = TypeScale.label,
                    fontWeight = FontWeight.Medium,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = timeStr,
                    fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.outline
                )
            }
            val rangeNote = item.lineRange?.let { " · строки $it" }.orEmpty()
            val incogNote = if (item.isIncognito) " · Инкогнито" else ""
            Text(
                text = "${item.kind.label}$rangeNote · ${item.charsSent} симв. → ${item.providerName} (${item.endpointHost})$incogNote",
                fontSize = TypeScale.caption,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun RequestInspectorTabContent(
    exchanges: List<InspectedApiExchange>,
    onClear: () -> Unit
) {
    val context = LocalContext.current

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "Ключи и секретные заголовки замаскированы (in-memory)",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = TypeScale.caption,
            modifier = Modifier.weight(1f)
        )
        if (exchanges.isNotEmpty()) {
            TextButton(onClick = onClear) {
                Text("Очистить", fontSize = TypeScale.caption)
            }
        }
    }

    if (exchanges.isEmpty()) {
        EmptyAuditCard(
            title = "Запросов в текущей сессии пока нет",
            subtitle = "Отправьте сообщение агенту — здесь появятся замаскированные заголовки, JSON-тело запроса и сырой ответ сервера."
        )
    } else {
        exchanges.forEachIndexed { idx, ex ->
            ExchangeInspectorCard(
                exchange = ex,
                initiallyExpanded = idx == 0,
                onCopy = { label, text ->
                    copyToClipboard(context, label, text)
                }
            )
        }
    }
}

@Composable
private fun ExchangeInspectorCard(
    exchange: InspectedApiExchange,
    initiallyExpanded: Boolean,
    onCopy: (String, String) -> Unit
) {
    var expanded by remember(exchange.id) { mutableStateOf(initiallyExpanded) }
    val isOk = exchange.statusCode != null && exchange.statusCode in 200..299
    val statusColor = when {
        isOk -> StatusSuccess
        exchange.statusCode == null -> StatusWarning
        else -> MaterialTheme.colorScheme.error
    }
    val timeStr = remember(exchange.timestamp) { formatAuditTime(exchange.timestamp) }

    Surface(
        shape = RunnerShapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(0.7.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded },
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${exchange.providerName} · ${exchange.modelName}",
                        fontSize = TypeScale.label,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${exchange.protocol} · ${exchange.method} ${exchange.url}",
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "${exchange.statusCode ?: "ERR"} · ${exchange.durationMs} мс",
                    color = statusColor,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }

            val tokenParts = buildList {
                exchange.promptTokens?.let { add("in=$it") }
                exchange.completionTokens?.let { add("out=$it") }
                exchange.cacheReadTokens?.let { add("cache_hit=$it") }
                exchange.cacheWriteTokens?.let { add("cache_write=$it") }
                add(timeStr)
            }
            Text(
                text = tokenParts.joinToString(" · "),
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.outline,
                modifier = Modifier.padding(top = 3.dp)
            )

            if (expanded) {
                Spacer(modifier = Modifier.height(8.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                Spacer(modifier = Modifier.height(8.dp))

                val headersText = exchange.maskedRequestHeaders.entries.joinToString("\n") { "${it.key}: ${it.value}" }
                InspectorCodeBlock(
                    title = "Заголовки запроса (маскированные)",
                    code = headersText,
                    onCopy = { onCopy("Заголовки запроса", headersText) }
                )
                Spacer(modifier = Modifier.height(8.dp))
                InspectorCodeBlock(
                    title = "Тело запроса (JSON)",
                    code = exchange.maskedRequestBody,
                    onCopy = { onCopy("Тело запроса", exchange.maskedRequestBody) }
                )
                Spacer(modifier = Modifier.height(8.dp))
                InspectorCodeBlock(
                    title = "Сырой ответ сервера",
                    code = exchange.maskedRawResponse.ifBlank { "(пусто)" },
                    onCopy = { onCopy("Сырой ответ", exchange.maskedRawResponse) }
                )
            }
        }
    }
}

@Composable
private fun InspectorCodeBlock(
    title: String,
    code: String,
    onCopy: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(text = title, fontSize = 11.sp, fontWeight = FontWeight.Medium)
            OutlinedButton(
                onClick = onCopy,
                modifier = Modifier.height(28.dp)
            ) {
                Icon(RunnerIcons.ContentCopy, contentDescription = null, modifier = Modifier.size(13.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("Копировать", fontSize = 10.sp)
            }
        }
        Surface(
            shape = RunnerShapes.small,
            color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.55f),
            modifier = Modifier.fillMaxWidth()
        ) {
            SelectionContainer {
                Text(
                    text = code.take(12_000),
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.5.sp,
                    lineHeight = 14.sp,
                    modifier = Modifier
                        .horizontalScroll(rememberScrollState())
                        .padding(8.dp)
                )
            }
        }
    }
}

@Composable
private fun EmptyAuditCard(title: String, subtitle: String) {
    Surface(
        shape = RunnerShapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(0.7.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                imageVector = RunnerIcons.Security,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.outline,
                modifier = Modifier.size(24.dp)
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(text = title, fontWeight = FontWeight.Medium, fontSize = TypeScale.label)
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = subtitle,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = TypeScale.caption,
                lineHeight = 16.sp
            )
        }
    }
}

private fun formatAuditTime(millis: Long): String =
    SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(millis))

private fun copyToClipboard(context: Context, label: String, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    cm.setPrimaryClip(ClipData.newPlainText(label, text))
    Toast.makeText(context, "$label скопировано", Toast.LENGTH_SHORT).show()
}
