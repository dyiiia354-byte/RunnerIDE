package com.runner.ide.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.runner.ide.tools.McpServerConfig
import com.runner.ide.ui.components.RunnerIcons
import com.runner.ide.ui.theme.RunnerShapes
import com.runner.ide.ui.theme.StatusSuccess
import com.runner.ide.ui.theme.TypeScale

internal data class BuiltInMcpPreset(
    val name: String,
    val url: String,
    val description: String
)

internal val BUILT_IN_MCP_PRESETS = listOf(
    BuiltInMcpPreset(
        name = "Context7",
        url = "https://mcp.context7.com/mcp",
        description = "Свежая документация библиотек и фреймворков прямо в контекст агента"
    ),
    BuiltInMcpPreset(
        name = "DeepWiki",
        url = "https://mcp.deepwiki.com/mcp",
        description = "Архитектура и документация открытых репозиториев GitHub"
    ),
    BuiltInMcpPreset(
        name = "Microsoft Learn",
        url = "https://learn.microsoft.com/api/mcp",
        description = "Официальная справка по Windows, Azure, .NET и TypeScript"
    ),
    BuiltInMcpPreset(
        name = "Hugging Face",
        url = "https://huggingface.co/mcp",
        description = "Поиск моделей, датасетов и Spaces на Hugging Face"
    ),
    BuiltInMcpPreset(
        name = "Cloudflare Docs",
        url = "https://docs.mcp.cloudflare.com/mcp",
        description = "Документация по Workers, Pages, R2 и Zero Trust"
    )
)

@Composable
internal fun McpCatalogSection(
    existingServers: List<McpServerConfig>,
    onQuickAdd: (BuiltInMcpPreset) -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "Готовые MCP-серверы",
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = TypeScale.body,
            fontWeight = FontWeight.SemiBold
        )
        Text(
            text = "Подключайте популярные публичные серверы документации и разработки в один тап.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = TypeScale.caption,
            lineHeight = 16.sp
        )

        BUILT_IN_MCP_PRESETS.forEach { preset ->
            val alreadyAdded = existingServers.any {
                it.url.trimEnd('/').equals(preset.url.trimEnd('/'), ignoreCase = true) ||
                    it.name.equals(preset.name, ignoreCase = true)
            }

            Surface(
                shape = RunnerShapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(
                    0.7.dp,
                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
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
                            text = preset.name,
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

                    if (alreadyAdded) {
                        Surface(
                            shape = RunnerShapes.pill,
                            color = StatusSuccess.copy(alpha = 0.14f)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = RunnerIcons.Check,
                                    contentDescription = null,
                                    tint = StatusSuccess,
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = "Добавлен",
                                    color = StatusSuccess,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    } else {
                        Surface(
                            onClick = { onQuickAdd(preset) },
                            shape = RunnerShapes.pill,
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = RunnerIcons.Add,
                                    contentDescription = "Добавить ${preset.name}",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = "Добавить",
                                    color = MaterialTheme.colorScheme.primary,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
