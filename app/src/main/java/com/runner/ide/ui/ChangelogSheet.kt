package com.runner.ide.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.runner.ide.ui.theme.RunnerShapes
import com.runner.ide.ui.theme.TypeScale

private data class ChangelogRelease(
    val version: String,
    val subtitle: String,
    val items: List<String>
)

private val RUNNER_IDE_CHANGELOG = listOf(
    ChangelogRelease(
        version = "Последнее обновление",
        subtitle = "Каталоги, автотест WebPreview и звук ответа",
        items = listOf(
            "Каталог готовых скиллов с категориями и включением в один тап",
            "Готовые пресеты MCP-серверов (Context7, DeepWiki, Microsoft Learn, Hugging Face, Cloudflare)",
            "Кнопка «Автотест» в WebPreview: проверка DOM, битых картинок и автоклик кнопок с отправкой ошибок в AI",
            "Быстрые чипы продолжения под ответами ИИ включены по умолчанию",
            "Опциональный тихий звук завершения генерации в Настройках → Внешний вид"
        )
    ),
    ChangelogRelease(
        version = "Обновление IDE и стабильности",
        subtitle = "2-рядный тулбар, Redo и защита от потери правок",
        items = listOf(
            "Компактный 2-рядный тулбар IDE без обрезки кнопок и переключателя «Чат | Код»",
            "Диалог подтверждения при закрытии вкладки с несохранёнными правками",
            "Кнопка Redo (Ctrl+Y) и переключатель нумерации строк (#) в тулбаре",
            "Панель быстрых символов кода показывается только при открытой клавиатуре",
            "Исправлены краш вкладки Diff, сдвиг курсора на CRLF, зависания Git и .gitignore"
        )
    ),
    ChangelogRelease(
        version = "Обновление дизайна",
        subtitle = "Синхронизация с современным Runner UI",
        items = listOf(
            "Полноэкранный просмотр изображений (Lightbox) с зумом, свайпом и шарингом",
            "Тактильный слайдер уровня размышлений в bottom-sheet",
            "Markdown callout-блоки ([!NOTE], [!TIP], [!WARNING], [!CAUTION]) и сворачивание длинного кода",
            "Прозрачные системные бары edge-to-edge и ночной сплэш-экран"
        )
    )
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChangelogBottomSheet(onDismiss: () -> Unit) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RunnerShapes.sheet,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(
                text = "Что нового в Runner IDE",
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = TypeScale.title,
                fontWeight = FontWeight.SemiBold
            )

            RUNNER_IDE_CHANGELOG.forEachIndexed { index, release ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(top = 5.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(
                                    if (index == 0) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.outlineVariant
                                    }
                                )
                        )
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = release.version,
                            color = MaterialTheme.colorScheme.onSurface,
                            fontSize = TypeScale.body,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = release.subtitle,
                            color = MaterialTheme.colorScheme.primary,
                            fontSize = TypeScale.caption,
                            fontWeight = FontWeight.Medium
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        release.items.forEach { bullet ->
                            Text(
                                text = "• $bullet",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = TypeScale.caption,
                                lineHeight = 17.sp
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}
