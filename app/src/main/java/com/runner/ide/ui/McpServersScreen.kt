package com.runner.ide.ui

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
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
import com.runner.ide.tools.McpClient
import com.runner.ide.tools.McpConnectLink
import com.runner.ide.ui.onboarding.readClipboardText
import com.runner.ide.tools.McpServerConfig
import com.runner.ide.ui.components.RunnerIcons
import com.runner.ide.ui.theme.RunnerShapes
import com.runner.ide.ui.theme.StatusSuccess
import com.runner.ide.ui.theme.TypeScale

/**
 * Экран управления внешними MCP-серверами (Streamable HTTP `2025-03-26` / SSE JSON-RPC 2.0):
 * сессии `Mcp-Session-Id`, кастомные заголовки (Cloudflare Access / прокси),
 * импорт инструментов (`tools`), ресурсов (`resources`) и промптов (`prompts`).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun McpServersScreen(viewModel: MainViewModel) {
    val servers by viewModel.mcpServers.collectAsState()
    val toolsCount by viewModel.mcpToolsCount.collectAsState()
    val context = LocalContext.current

    var showEditor by remember { mutableStateOf(false) }
    var showPcConnect by remember { mutableStateOf(false) }
    var pcConnectInput by remember { mutableStateOf("") }
    var pcConnectError by remember { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf<McpServerConfig?>(null) }
    var deleteTarget by remember { mutableStateOf<McpServerConfig?>(null) }
    var isSyncing by remember { mutableStateOf(false) }
    var syncEpoch by remember { mutableStateOf(0) }

    val cachedTools = remember(toolsCount, syncEpoch, servers) { McpClient.getCachedTools() }
    val cachedResources = remember(toolsCount, syncEpoch, servers) { McpClient.getCachedResources() }
    val cachedPrompts = remember(toolsCount, syncEpoch, servers) { McpClient.getCachedPrompts() }

    LaunchedEffect(Unit) {
        viewModel.refreshMcpServers()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = "Протокол MCP ${McpClient.PROTOCOL_VERSION} (Streamable HTTP с Mcp-Session-Id + SSE). " +
                "Поддерживаются tools, resources, prompts и кастомные HTTP-заголовки (Cloudflare Access / прокси).",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = TypeScale.label,
            lineHeight = 18.sp
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = {
                    editing = null
                    showEditor = true
                },
                modifier = Modifier.weight(1f)
            ) {
                Icon(RunnerIcons.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Добавить MCP")
            }
            OutlinedButton(
                onClick = {
                    isSyncing = true
                    viewModel.syncMcpTools { count, err ->
                        isSyncing = false
                        syncEpoch++
                        val resCount = McpClient.getCachedResources().size
                        val prmCount = McpClient.getCachedPrompts().size
                        val msg = if (err != null) {
                            "Синхронизация с ошибкой: $err (tools: $count)"
                        } else {
                            "MCP синхронизирован: tools=$count, resources=$resCount, prompts=$prmCount"
                        }
                        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                    }
                },
                enabled = !isSyncing && servers.isNotEmpty(),
                modifier = Modifier.weight(1f)
            ) {
                Icon(RunnerIcons.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    if (isSyncing) "Обновляю…"
                    else "Синхр. ($toolsCount / ${cachedResources.size} / ${cachedPrompts.size})"
                )
            }
        }

        OutlinedButton(
            onClick = {
                pcConnectInput = readClipboardText(context)
                    ?.takeIf { it.startsWith("${McpConnectLink.SCHEME}://", ignoreCase = true) || it.startsWith("{") }
                    .orEmpty()
                pcConnectError = null
                showPcConnect = true
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(RunnerIcons.Terminal, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text("Подключить ПК (QR / ссылка runner-mcp://)")
        }

        if (showPcConnect) {
            AlertDialog(
                onDismissRequest = { showPcConnect = false },
                title = { Text("Подключение ПК-моста MCP") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "Запустите на ПК: python3 tools/pc-mcp-bridge.py --root . — и вставьте ссылку runner-mcp://connect?... или JSON из QR-кода.",
                            fontSize = TypeScale.caption,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            lineHeight = 16.sp
                        )
                        OutlinedTextField(
                            value = pcConnectInput,
                            onValueChange = {
                                pcConnectInput = it
                                pcConnectError = null
                            },
                            label = { Text("Ссылка runner-mcp:// или JSON") },
                            singleLine = false,
                            maxLines = 4,
                            modifier = Modifier.fillMaxWidth()
                        )
                        pcConnectError?.let { err ->
                            Text(
                                text = err,
                                color = MaterialTheme.colorScheme.error,
                                fontSize = TypeScale.caption
                            )
                        }
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            val parsed = McpConnectLink.parse(pcConnectInput)
                            parsed.onSuccess { cfg ->
                                viewModel.saveMcpServer(
                                    config = McpServerConfig(
                                        name = cfg.name,
                                        url = cfg.url,
                                        enabled = true,
                                        hasAuthToken = !cfg.token.isNullOrBlank()
                                    ),
                                    authToken = cfg.token
                                )
                                showPcConnect = false
                                isSyncing = true
                                viewModel.syncMcpTools { count, err ->
                                    isSyncing = false
                                    syncEpoch++
                                    val msg = if (err != null) {
                                        "ПК добавлен, но синхронизация с ошибкой: $err"
                                    } else {
                                        "ПК «${cfg.name}» подключён (инструментов: $count)"
                                    }
                                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                }
                            }.onFailure { err ->
                                pcConnectError = err.message ?: "Не удалось разобрать ссылку"
                            }
                        }
                    ) {
                        Text("Подключить")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showPcConnect = false }) {
                        Text("Отмена")
                    }
                }
            )
        }

        if (servers.isEmpty()) {
            Surface(
                shape = RunnerShapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(0.7.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        imageVector = RunnerIcons.Public,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.outline,
                        modifier = Modifier.size(26.dp)
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "MCP-серверы не подключены",
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = TypeScale.label,
                        fontWeight = FontWeight.Medium
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Добавьте URL внешнего Streamable HTTP / SSE MCP-сервера, чтобы подключить инструменты, ресурсы и промпты.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = TypeScale.caption,
                        lineHeight = 16.sp
                    )
                }
            }
        } else {
            servers.forEach { server ->
                val serverTools = cachedTools.filter { it.serverId == server.id }
                val serverResources = cachedResources.filter { it.serverId == server.id }
                val serverPrompts = cachedPrompts.filter { it.serverId == server.id }
                val sessionId = remember(server.id, syncEpoch, toolsCount) {
                    McpClient.getSessionId(server.id)
                }

                Surface(
                    shape = RunnerShapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(0.7.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = server.name,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    fontSize = TypeScale.body,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = server.url,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontSize = TypeScale.caption,
                                    fontFamily = FontFamily.Monospace,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Switch(
                                checked = server.enabled,
                                onCheckedChange = { enabled ->
                                    viewModel.saveMcpServer(server.copy(enabled = enabled), authToken = null, customHeaders = null)
                                }
                            )
                        }

                        val badges = buildList {
                            add(if (server.hasAuthToken) "Bearer Keystore" else "Без токена")
                            if (server.hasCustomHeaders) add("Кастомные заголовки")
                            if (!sessionId.isNullOrBlank()) add("Session активна")
                        }.joinToString(" · ")

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = badges,
                                color = if (!sessionId.isNullOrBlank()) StatusSuccess else MaterialTheme.colorScheme.outline,
                                fontSize = 11.sp
                            )
                            Row {
                                IconButton(
                                    onClick = {
                                        editing = server
                                        showEditor = true
                                    },
                                    modifier = Modifier.size(34.dp)
                                ) {
                                    Icon(
                                        imageVector = RunnerIcons.Edit,
                                        contentDescription = "Изменить",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(17.dp)
                                    )
                                }
                                IconButton(
                                    onClick = { deleteTarget = server },
                                    modifier = Modifier.size(34.dp)
                                ) {
                                    Icon(
                                        imageVector = RunnerIcons.Delete,
                                        contentDescription = "Удалить",
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(17.dp)
                                    )
                                }
                            }
                        }

                        if (serverTools.isNotEmpty() || serverResources.isNotEmpty() || serverPrompts.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "Tools: ${serverTools.size} · Resources: ${serverResources.size} · Prompts: ${serverPrompts.size}",
                                color = MaterialTheme.colorScheme.primary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }
            }
        }

        McpCatalogSection(
            existingServers = servers,
            onQuickAdd = { preset ->
                viewModel.saveMcpServer(
                    config = McpServerConfig(
                        name = preset.name,
                        url = preset.url,
                        enabled = true
                    )
                )
                viewModel.syncMcpTools { count, err ->
                    val msg = if (err != null) {
                        "${preset.name}: $err"
                    } else {
                        "${preset.name} подключён (инструментов: $count)"
                    }
                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                }
            }
        )
    }

    if (showEditor) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        var name by remember(editing) { mutableStateOf(editing?.name.orEmpty()) }
        var url by remember(editing) { mutableStateOf(editing?.url.orEmpty()) }
        var token by remember(editing) { mutableStateOf("") }
        var customHeaders by remember(editing) {
            mutableStateOf(
                editing?.let { McpClient.getCustomHeadersRaw(context, it.id) }.orEmpty()
            )
        }
        var headersTouched by remember(editing) { mutableStateOf(false) }

        ModalBottomSheet(
            onDismissRequest = {
                showEditor = false
                editing = null
            },
            sheetState = sheetState
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = if (editing == null) "Новый MCP-сервер" else "Настройка MCP-сервера",
                    fontSize = TypeScale.title,
                    fontWeight = FontWeight.SemiBold
                )
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Название") },
                    placeholder = { Text("например: github-mcp") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text("URL (Streamable HTTP / SSE)") },
                    placeholder = { Text("https://example.com/mcp") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = token,
                    onValueChange = { token = it },
                    label = { Text("Bearer-токен (необязательно)") },
                    placeholder = {
                        Text(if (editing?.hasAuthToken == true) "Оставьте пустым, чтобы не менять" else "Токен авторизации")
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = customHeaders,
                    onValueChange = {
                        customHeaders = it
                        headersTouched = true
                    },
                    label = { Text("Кастомные HTTP-заголовки (Cloudflare Access / прокси)") },
                    placeholder = {
                        Text("CF-Access-Client-Id: ...\nCF-Access-Client-Secret: ...")
                    },
                    minLines = 2,
                    maxLines = 5,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = "Заголовки и токен шифруются через Android Keystore (AES-256-GCM).",
                    color = MaterialTheme.colorScheme.outline,
                    fontSize = TypeScale.caption
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = {
                        showEditor = false
                        editing = null
                    }) { Text("Отмена") }
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        enabled = name.isNotBlank() && (url.startsWith("http://") || url.startsWith("https://")),
                        onClick = {
                            val cfg = (editing ?: McpServerConfig(name = name, url = url)).copy(
                                name = name.trim(),
                                url = url.trim()
                            )
                            viewModel.saveMcpServer(
                                config = cfg,
                                authToken = token.takeIf { it.isNotBlank() },
                                customHeaders = if (headersTouched || editing == null) customHeaders else null
                            )
                            showEditor = false
                            editing = null
                            Toast.makeText(context, "MCP-сервер сохранён", Toast.LENGTH_SHORT).show()
                        }
                    ) { Text("Сохранить") }
                }
                Spacer(modifier = Modifier.height(8.dp))
            }
        }
    }

    deleteTarget?.let { server ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Удалить MCP-сервер?") },
            text = { Text("Сервер «${server.name}», его токен и заголовки будут удалены.") },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.deleteMcpServer(server.id)
                    deleteTarget = null
                }) {
                    Text("Удалить", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("Отмена") }
            }
        )
    }
}
