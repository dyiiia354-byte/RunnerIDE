package com.runner.ide.ui

import android.Manifest
import android.app.role.RoleManager
import android.content.ComponentName
import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.text.selection.SelectionContainer
import com.runner.ide.util.CrashReportManager
import android.service.voice.VoiceInteractionService
import androidx.compose.runtime.DisposableEffect
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.Uri
import android.os.Build
import android.widget.Toast
import com.runner.ide.util.StoragePathUtils
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.runner.ide.data.AppSettings
import com.runner.ide.data.AppThemeMode
import com.runner.ide.data.ColorSource
import com.runner.ide.ui.theme.SecondaryMint
import com.runner.ide.data.ConnectionTestResult
import com.runner.ide.data.ConnectionDiagnosis
import com.runner.ide.data.Provider
import com.runner.ide.data.ProviderStore
import com.runner.ide.data.ThemeConfig
import com.runner.ide.tools.RootChecker
import com.runner.ide.tools.ShizukuBridge
import com.runner.ide.tools.ShellLog
import com.runner.ide.tools.TermuxBridge
import com.runner.ide.tools.ToolDispatcher
import com.runner.ide.tools.TrashStore
import com.runner.ide.ui.components.DONATE_GITHUB_REPO
import com.runner.ide.ui.components.DONATE_TG_CHANNEL
import com.runner.ide.ui.components.DONATE_TIKTOK
import com.runner.ide.ui.components.BrandLogoOrMonogram
import com.runner.ide.ui.components.ProviderLogos
import com.runner.ide.ui.components.RunnerIcons
import com.runner.ide.ui.components.openExternalUrl
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import com.runner.ide.ui.theme.MotionTokens
import com.runner.ide.ui.theme.StatusSuccess
import com.runner.ide.ui.theme.RunnerShapes
import com.runner.ide.ui.theme.Spacing
import com.runner.ide.ui.theme.StatusWarning
import com.runner.ide.ui.theme.TypeScale
import com.runner.ide.ui.theme.accessibleMinHeight
import com.runner.ide.ui.theme.bounceClick
import com.runner.ide.ui.theme.bounceOnPress
import com.runner.ide.util.PluralUtils
import kotlinx.coroutines.launch
import java.net.URI
import java.util.Locale
import kotlin.math.roundToInt


internal sealed interface SettingsRoute {
    data object Root : SettingsRoute
    data object Providers : SettingsRoute
    data class ProviderEdit(val providerId: String) : SettingsRoute
    data object AgentBehavior : SettingsRoute
    data object AgentTools : SettingsRoute
    data object AgentWorkspace : SettingsRoute
    data object Commands : SettingsRoute
    data object Skills : SettingsRoute
    data object Memory : SettingsRoute
    data object McpServers : SettingsRoute
    data object TermuxSetup : SettingsRoute
    data object Access : SettingsRoute
    data object Security : SettingsRoute
    data object Appearance : SettingsRoute
    data object Network : SettingsRoute
    data object Diagnostics : SettingsRoute
    data object Data : SettingsRoute
    data object Usage : SettingsRoute
    data object About : SettingsRoute

    /** Журнал обратимых операций: удаления и перемещения. */
    data object Trash : SettingsRoute

    /** Журнал shell-команд: выполненные и отклонённые. */
    data object ShellLog : SettingsRoute

    /** Панель приватности и инспектор сырых HTTP-запросов. */
    data object PrivacyInspector : SettingsRoute
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    viewModel: MainViewModel,
    onBackClick: () -> Unit,
    onOpenStorageSettings: () -> Unit,
    onOpenAppSettings: () -> Unit = {},
    onOpenSupport: () -> Unit = {}
) {
    var routeStack by remember { mutableStateOf<List<SettingsRoute>>(listOf(SettingsRoute.Root)) }
    val route = routeStack.lastOrNull() ?: SettingsRoute.Root

    fun navigateTo(target: SettingsRoute) {
        if (routeStack.lastOrNull() != target) {
            routeStack = routeStack + target
        }
    }

    val goBack: () -> Unit = {
        if (routeStack.size > 1) {
            routeStack = routeStack.dropLast(1)
        } else {
            onBackClick()
        }
    }

    BackHandler(enabled = routeStack.size > 1) { goBack() }

    val title = when (route) {
        SettingsRoute.Root -> "Настройки"
        SettingsRoute.Providers -> "Провайдеры"
        is SettingsRoute.ProviderEdit -> "Провайдер"
        SettingsRoute.AgentBehavior -> "Поведение"
        SettingsRoute.AgentTools -> "Инструменты и доступ"
        SettingsRoute.AgentWorkspace -> "Рабочая папка"
        SettingsRoute.Commands -> "Свои команды"
        SettingsRoute.Skills -> "Скиллы (SKILL.md)"
        SettingsRoute.Memory -> "Постоянная память"
        SettingsRoute.McpServers -> "MCP-серверы"
        SettingsRoute.TermuxSetup -> "Мастер Termux / Shizuku"
        SettingsRoute.Access -> "Доступы"
        SettingsRoute.Security -> "Безопасность"
        SettingsRoute.Appearance -> "Внешний вид"
        SettingsRoute.Network -> "Сеть и прокси"
        SettingsRoute.Diagnostics -> "Диагностика"
        SettingsRoute.Data -> "Данные"
        SettingsRoute.Usage -> "Расход и лимиты"
        SettingsRoute.About -> "О приложении"
        SettingsRoute.Trash -> "Корзина"
        SettingsRoute.ShellLog -> "Журнал команд"
        SettingsRoute.PrivacyInspector -> "Приватность и инспектор"
    }

    val backInteractionSource = remember { MutableInteractionSource() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    AnimatedContent(
                        targetState = title to routeStack.size,
                        transitionSpec = {
                            MotionTokens.sharedAxisTitleTransition(
                                forward = targetState.second >= initialState.second
                            )
                        },
                        contentKey = { it.first },
                        label = "settings_title"
                    ) { (animatedTitle, _) ->
                        Text(
                            text = animatedTitle,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                },
                navigationIcon = {
                    IconButton(
                        onClick = goBack,
                        interactionSource = backInteractionSource,
                        modifier = Modifier.bounceOnPress(backInteractionSource)
                    ) {
                        Icon(
                            imageVector = RunnerIcons.ArrowBack,
                            contentDescription = "Назад",
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface
                )
            )
        },
        containerColor = MaterialTheme.colorScheme.surface
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .consumeWindowInsets(paddingValues)
                .imePadding()
        ) {
            AnimatedContent(
                targetState = route to routeStack.size,
                transitionSpec = {
                    MotionTokens.sharedAxisXTransition(
                        forward = targetState.second >= initialState.second
                    )
                },
                contentKey = { it.first },
                modifier = Modifier.fillMaxSize(),
                label = "settings_route"
            ) { (current, _) ->
                when (current) {
                    SettingsRoute.Root -> SettingsRoot(viewModel) { navigateTo(it) }

                    SettingsRoute.Providers -> ProvidersList(viewModel) { navigateTo(SettingsRoute.ProviderEdit(it)) }

                    is SettingsRoute.ProviderEdit -> ProviderEditScreen(
                        viewModel = viewModel,
                        providerId = current.providerId,
                        onDeleted = {
                            routeStack = if (routeStack.size > 1) {
                                routeStack.dropLast(1)
                            } else {
                                listOf(SettingsRoute.Root, SettingsRoute.Providers)
                            }
                        }
                    )

                    SettingsRoute.AgentBehavior -> AgentBehaviorSettings(viewModel)
                    SettingsRoute.AgentTools -> AgentToolsSettings(viewModel) { navigateTo(it) }
                    SettingsRoute.AgentWorkspace -> AgentWorkspaceSettings(viewModel)

                    SettingsRoute.Commands -> CustomCommandsScreen(viewModel)
                    SettingsRoute.Skills -> SkillsScreen(viewModel)
                    SettingsRoute.Memory -> MemoryScreen(viewModel)
                    SettingsRoute.McpServers -> McpServersScreen(viewModel)
                    SettingsRoute.TermuxSetup -> Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                    ) {
                        TermuxSetupWizardSection(
                            viewModel = viewModel,
                            onOpenAppSettings = onOpenAppSettings
                        )
                    }

                    SettingsRoute.Access -> AccessSettings(viewModel, onOpenStorageSettings, onOpenAppSettings)

                    SettingsRoute.Security -> SecuritySettings(viewModel)

                    SettingsRoute.Appearance -> AppearanceSettings(viewModel)
                    SettingsRoute.Network -> NetworkSettings(viewModel)
                    SettingsRoute.Diagnostics -> DiagnosticsSettings { navigateTo(it) }
                    SettingsRoute.Data -> DataSettings(viewModel) { navigateTo(it) }
                    SettingsRoute.Usage -> UsageSettings(viewModel)
                    SettingsRoute.About -> AboutSettings(viewModel, onOpenSupport)

                    SettingsRoute.Trash -> TrashListScreen(viewModel)

                    SettingsRoute.ShellLog -> ShellLogScreen()

                    SettingsRoute.PrivacyInspector -> PrivacyInspectorScreen(viewModel)
                }
            }
        }
    }
}

