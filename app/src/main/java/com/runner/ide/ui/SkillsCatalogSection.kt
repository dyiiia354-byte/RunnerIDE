package com.runner.ide.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.runner.ide.data.SkillEntry
import com.runner.ide.data.SkillScope
import com.runner.ide.ui.theme.RunnerShapes
import com.runner.ide.ui.theme.TypeScale

internal data class BuiltInSkillPreset(
    val idName: String,
    val title: String,
    val category: String,
    val description: String,
    val body: String
)

internal val BUILT_IN_SKILL_PRESETS = listOf(
    BuiltInSkillPreset(
        idName = "anti-slop",
        title = "Антислоп",
        category = "Стиль ответов",
        description = "Убирает воду, канцелярит и шаблонные вступления из ответов и текстов.",
        body = "Пиши живо, конкретно и без шаблонных вводных фраз вроде «Конечно!», «Отличный вопрос!» или «В заключение». Каждый абзац должен нести смысл, факты или готовое решение."
    ),
    BuiltInSkillPreset(
        idName = "short-and-direct",
        title = "Коротко и по делу",
        category = "Стиль ответов",
        description = "Минималистичные ответы без лишних пояснений, когда нужен быстрый результат.",
        body = "Давай максимально компактный ответ: сразу суть, команда или готовый фрагмент кода. Не добавляй длинные вступления и очевидные оговорки, если пользователь не просил подробный разбор."
    ),
    BuiltInSkillPreset(
        idName = "clean-code",
        title = "Улучшенный код",
        category = "Код и IDE",
        description = "Пишет чистый, идиоматичный код с проверкой граничных случаев и без заглушек.",
        body = "При написании и правке кода всегда выдавай полную рабочую реализацию без TODO-заглушек, проверяй null/граничные случаи, сохраняй архитектуру проекта и избегай ненужных зависимостей."
    ),
    BuiltInSkillPreset(
        idName = "code-review",
        title = "Code Review",
        category = "Код и IDE",
        description = "Ищет реальные баги, гонки потоков, утечки памяти и проблемы безопасности.",
        body = "Проводя ревью кода, сначала указывай критические баги (краши, NPE, утечки, гонки, инъекции) с точными строками и причиной, затем проблемы производительности и UX. Предлагай конкретный патч."
    ),
    BuiltInSkillPreset(
        idName = "ui-craft",
        title = "Красивый UI",
        category = "Код и IDE",
        description = "Продумывает визуальную иерархию, отступы, адаптивность и микровзаимодействия.",
        body = "При создании интерфейсов (HTML/CSS/JS, Compose, React) избегай шаблонного вида: прорабатывай типографику, контраст, адаптивность под мобильные экраны, пустые состояния и плавные переходы."
    ),
    BuiltInSkillPreset(
        idName = "tutor",
        title = "Репетитор",
        category = "Учёба",
        description = "Объясняет сложные темы пошагово на понятных примерах и проверяет понимание.",
        body = "Объясняй тему от простого к сложному на конкретном примере. После объяснения предлагай короткую проверочную задачу, а если пользователь ошибся — мягко разбирай шаг ошибки."
    )
)

@Composable
internal fun SkillsCatalogSection(
    installedSkills: List<SkillEntry>,
    onInstallAndEnable: (BuiltInSkillPreset) -> Unit,
    onToggleInstalled: (skillId: String, enabled: Boolean) -> Unit
) {
    val categories = remember {
        listOf("Все") + BUILT_IN_SKILL_PRESETS.map { it.category }.distinct()
    }
    var selectedCategory by remember { mutableStateOf("Все") }

    val visiblePresets = remember(selectedCategory) {
        if (selectedCategory == "Все") {
            BUILT_IN_SKILL_PRESETS
        } else {
            BUILT_IN_SKILL_PRESETS.filter { it.category == selectedCategory }
        }
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = "Каталог готовых скиллов",
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = TypeScale.body,
            fontWeight = FontWeight.SemiBold
        )
        Text(
            text = "Включайте готовые инструкции в один тап — они сохраняются как обычные SKILL.md и доступны через /.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = TypeScale.caption,
            lineHeight = 16.sp
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            categories.forEach { category ->
                FilterChip(
                    selected = selectedCategory == category,
                    onClick = { selectedCategory = category },
                    label = { Text(category, fontSize = TypeScale.caption) }
                )
            }
        }

        visiblePresets.forEach { preset ->
            val installed = installedSkills.firstOrNull {
                it.name.equals(preset.idName, ignoreCase = true)
            }
            val isEnabled = installed?.enabled == true

            Surface(
                shape = RunnerShapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(
                    0.7.dp,
                    if (isEnabled) {
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                    } else {
                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                    }
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = preset.title,
                            color = MaterialTheme.colorScheme.onSurface,
                            fontSize = TypeScale.label,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = preset.description,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = TypeScale.caption,
                            lineHeight = 15.sp
                        )
                    }
                    Switch(
                        checked = isEnabled,
                        onCheckedChange = { checked ->
                            if (installed != null) {
                                onToggleInstalled(installed.id, checked)
                            } else if (checked) {
                                onInstallAndEnable(preset)
                            }
                        },
                        colors = runnerSwitchColors()
                    )
                }
            }
        }
    }
}
