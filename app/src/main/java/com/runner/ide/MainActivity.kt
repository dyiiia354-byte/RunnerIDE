package com.runner.ide

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import android.view.WindowManager
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Surface
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.runner.ide.ide.IdeViewModel
import com.runner.ide.ui.ChatScreen
import com.runner.ide.ui.MainViewModel
import com.runner.ide.ui.OnboardingWizard
import com.runner.ide.ui.SettingsScreen
import com.runner.ide.ui.components.AppDrawerContent
import com.runner.ide.ui.components.DisclaimerDialog
import com.runner.ide.ui.components.SupportSheet
import com.runner.ide.ui.components.WorkspaceTab
import com.runner.ide.ui.formatModelName
import com.runner.ide.ui.ide.IdeScreen
import com.runner.ide.ui.theme.ApplyAccessibilitySetting
import com.runner.ide.ui.theme.ApplyMotionSetting
import com.runner.ide.ui.theme.MotionTokens
import com.runner.ide.ui.theme.RunnerTheme
import com.runner.ide.ui.theme.closeRespectingMotion
import com.runner.ide.ui.theme.openRespectingMotion
import com.runner.ide.util.CrashReportManager
import com.runner.ide.util.LocaleHelper
import kotlinx.coroutines.launch

private enum class Screen {
    WORKSPACE,
    SETTINGS
}

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()
    private val ideViewModel: IdeViewModel by viewModels()
    private var showingCrashDialog: Boolean = false

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { _ ->
        if (!showingCrashDialog) {
            viewModel.checkAllPermissions()
        }
    }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(LocaleHelper.wrapContext(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CrashReportManager.init(applicationContext)

        // Если прошлый запуск упал, показываем стек нативным диалогом,
        // а не запускаем Compose и не трогаем ленивую MainViewModel: иначе
        // приложение повторно упадёт в onStart/onResume при сбое в init ViewModel.
        val pendingCrash = CrashReportManager.getPendingCrashReport(this)
        if (pendingCrash != null) {
            showingCrashDialog = true
            showCrashReportDialog(pendingCrash)
            return
        }

        handleIntent(intent)
        maybeRequestInitialPermissions()
        setContent {
            val themeConfig by viewModel.themeConfig.collectAsState()
            RunnerTheme(themeConfig = themeConfig) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    AppNavigation(viewModel = viewModel, ideViewModel = ideViewModel)
                }
            }
        }
    }

    private fun maybeRequestInitialPermissions() {
        val permissions = mutableListOf<String>()
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            permissions.add(Manifest.permission.RECORD_AUDIO)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                permissions.add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        val settingsStore = com.runner.ide.data.SettingsStore(this)
        val requestedOnce = settingsStore.isInitialPermissionsRequested()
        if (!requestedOnce && permissions.isNotEmpty()) {
            settingsStore.markInitialPermissionsRequested()
            permissionLauncher.launch(permissions.toTypedArray())
        }
    }

    override fun onStart() {
        super.onStart()
        if (showingCrashDialog) return
        viewModel.setAppInForeground(true)
    }

    override fun onStop() {
        super.onStop()
        if (showingCrashDialog) return
        viewModel.setAppInForeground(false)
    }

    override fun onDestroy() {
        if (!showingCrashDialog && isFinishing) {
            viewModel.cleanupIncognitoOnExit()
        }
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (showingCrashDialog) return
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent == null) return
        val sessionId = intent.getStringExtra("SESSION_ID")
        if (!sessionId.isNullOrBlank()) {
            viewModel.openSession(sessionId)
        }
        when (intent.action) {
            Intent.ACTION_SEND -> {
                val subject = intent.getStringExtra(Intent.EXTRA_SUBJECT)?.trim().orEmpty()
                val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)?.trim().orEmpty()
                @Suppress("DEPRECATION")
                val streamUri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM)
                }
                val combined = buildString {
                    if (subject.isNotEmpty()) appendLine(subject)
                    if (sharedText.isNotEmpty()) appendLine(sharedText)
                    if (streamUri != null) {
                        val name = resolveSharedDisplayName(streamUri)
                        appendLine("Вложение из Share: $name ($streamUri)")
                    }
                }.trim()
                if (combined.isNotEmpty()) {
                    viewModel.receiveSharedContent(combined)
                }
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                @Suppress("DEPRECATION")
                val uris: List<Uri> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
                } else {
                    intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM).orEmpty()
                }
                val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)?.trim().orEmpty()
                val combined = buildString {
                    if (sharedText.isNotEmpty()) appendLine(sharedText)
                    if (uris.isNotEmpty()) {
                        appendLine("Передано файлов (${uris.size}):")
                        uris.take(10).forEach { uri ->
                            appendLine("- ${resolveSharedDisplayName(uri)} ($uri)")
                        }
                    }
                }.trim()
                if (combined.isNotEmpty()) {
                    viewModel.receiveSharedContent(combined)
                }
            }
        }
    }

    private fun resolveSharedDisplayName(uri: Uri): String {
        return try {
            contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val idx = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && cursor.moveToFirst()) cursor.getString(idx) else null
            } ?: uri.lastPathSegment?.substringAfterLast('/') ?: "file"
        } catch (_: Exception) {
            uri.lastPathSegment?.substringAfterLast('/') ?: "file"
        }
    }

    override fun onResume() {
        super.onResume()
        if (showingCrashDialog) return
        // Пользователь мог вернуться с системного экрана выдачи прав
        viewModel.checkAllPermissions()
    }

    /**
     * Нативный диалог с прошлым стеком. Специально без Compose и без
     * кастомных шрифтов: если падение связано с ними, экран всё равно
     * должен открыться и дать скопировать отчёт.
     */
    private fun showCrashReportDialog(report: String) {
        val text = TextView(this).apply {
            text = report
            textSize = 11f
            typeface = Typeface.MONOSPACE
            setTextIsSelectable(true)
            setPadding(32, 24, 32, 24)
        }
        val scroll = ScrollView(this).apply { addView(text) }
        var finished = false

        val dialog = AlertDialog.Builder(this)
            .setTitle("Runner IDE упал в прошлый раз")
            .setView(scroll)
            .setPositiveButton("Скопировать") { _, _ ->
                finished = true
                val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("Runner IDE crash", report))
                CrashReportManager.clearPendingCrashReport(this)
                recreate()
            }
            .setNeutralButton("Поделиться") { _, _ ->
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, report)
                }
                startActivity(Intent.createChooser(send, "Отправить отчёт"))
            }
            .setNegativeButton("Продолжить") { _, _ ->
                finished = true
                CrashReportManager.clearPendingCrashReport(this)
                recreate()
            }
            .setOnCancelListener {
                finished = true
                CrashReportManager.clearPendingCrashReport(this)
                recreate()
            }
            .create()

        // «Поделиться» закрывает диалог, но приложение не должно остаться
        // на пустом экране: после отправки перезапускаем уже обычный UI.
        dialog.setOnDismissListener {
            if (!finished) {
                CrashReportManager.clearPendingCrashReport(this)
                recreate()
            }
        }
        dialog.show()
    }
}

@Composable
fun AppNavigation(viewModel: MainViewModel, ideViewModel: IdeViewModel) {
    var currentScreen by remember { mutableStateOf(Screen.WORKSPACE) }
    var activeTab by rememberSaveable { mutableStateOf(WorkspaceTab.CHAT) }
    var showSupportSheet by remember { mutableStateOf(false) }

    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    val sessions by viewModel.sessions.collectAsState()
    val currentSessionId by viewModel.currentSessionId.collectAsState()
    val sessionsQuery by viewModel.sessionsQuery.collectAsState()
    val searchSnippets by viewModel.searchSnippets.collectAsState()
    val drawerProvider by viewModel.activeProvider.collectAsState()
    val providers by viewModel.providers.collectAsState()
    val provider = drawerProvider
    val formattedModel = if (provider != null) formatModelName(provider.activeModel) else ""
    val drawerFooter = if (provider != null && provider.apiKey.isNotBlank()) {
        if (formattedModel.isNotBlank() && formattedModel != "Выбрать модель") {
            "${provider.name} · $formattedModel"
        } else {
            "${provider.name} · модель не выбрана"
        }
    } else {
        "Провайдер не настроен"
    }

    // Системный Back на экране настроек возвращает в рабочее пространство.
    BackHandler(enabled = currentScreen == Screen.SETTINGS) {
        currentScreen = Screen.WORKSPACE
    }

    // Предупреждение о рисках показываем один раз, до всего остального
    val appSettings by viewModel.settings.collectAsState()
    ApplyMotionSetting(appSettings.motionEnabled)
    ApplyAccessibilitySetting(appSettings.accessibilityEnhanced)
    if (!appSettings.disclaimerAccepted) {
        DisclaimerDialog(
            onAccept = {
                viewModel.updateSettings(appSettings.copy(disclaimerAccepted = true))
            }
        )
    }

    // Экран не гаснет во время выполнения задачи агентом
    val isRunning by viewModel.isRunning.collectAsState()
    val keepScreenOn = appSettings.keepScreenOnWhileRunning
    DisposableEffect(isRunning, keepScreenOn) {
        val window = (context as? Activity)?.window
        if (isRunning && keepScreenOn) {
            window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    // Скрытие в недавних задачах и блокировка скриншотов (FLAG_SECURE)
    val secureScreen = appSettings.secureScreenMode
    DisposableEffect(secureScreen) {
        val window = (context as? Activity)?.window
        if (secureScreen) {
            window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }

    // Мастер первого запуска: показываем только когда нет ни одного ключа.
    val hasConfiguredProvider = providers.any { it.apiKey.isNotBlank() }
    var onboardingVisible by remember { mutableStateOf(false) }
    LaunchedEffect(
        appSettings.disclaimerAccepted,
        appSettings.onboardingCompleted,
        hasConfiguredProvider
    ) {
        if (appSettings.onboardingCompleted) {
            onboardingVisible = false
        } else if (appSettings.disclaimerAccepted && !hasConfiguredProvider) {
            onboardingVisible = true
        }
    }
    if (onboardingVisible) {
        OnboardingWizard(
            viewModel = viewModel,
            onDone = {
                onboardingVisible = false
                viewModel.updateAppSettings { copy(onboardingCompleted = true) }
                if (providers.none { it.apiKey.isNotBlank() }) {
                    Toast.makeText(
                        context,
                        "Ключ можно добавить позже в настройках",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        )
        return
    }

    // Переход экранов по Material Shared Axis X на тягучей пружине.
    AnimatedContent(
        targetState = currentScreen,
        transitionSpec = {
            MotionTokens.sharedAxisXTransition(forward = targetState == Screen.SETTINGS)
        },
        label = "screen_shared_axis"
    ) { screen ->
        when (screen) {
            Screen.WORKSPACE -> ModalNavigationDrawer(
                drawerState = drawerState,
                scrimColor = Color.Black.copy(alpha = 0.72f),
                drawerContent = {
                    ModalDrawerSheet(
                        drawerContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                        drawerTonalElevation = 6.dp,
                        drawerShape = RoundedCornerShape(topEnd = 16.dp, bottomEnd = 16.dp),
                        modifier = Modifier
                            .width(310.dp)
                            .border(
                                BorderStroke(
                                    1.dp,
                                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                                ),
                                RoundedCornerShape(topEnd = 16.dp, bottomEnd = 16.dp)
                            )
                    ) {
                        AppDrawerContent(
                            sessions = sessions,
                            currentSessionId = currentSessionId,
                            query = sessionsQuery,
                            snippets = searchSnippets,
                            onQueryChange = { viewModel.setSessionsQuery(it) },
                            onNewChat = {
                                viewModel.startNewChat()
                                scope.launch { drawerState.closeRespectingMotion() }
                            },
                            onNewIncognitoChat = {
                                viewModel.startIncognitoChat()
                                scope.launch { drawerState.closeRespectingMotion() }
                            },
                            onOpenSession = { sessionId ->
                                viewModel.openSession(sessionId)
                                scope.launch { drawerState.closeRespectingMotion() }
                            },
                            onRenameSession = { sessionId, title ->
                                viewModel.renameSession(sessionId, title)
                            },
                            onDeleteSession = { viewModel.deleteSession(it) },
                            onTogglePinSession = { sessionId, pinned ->
                                viewModel.togglePinSession(sessionId, pinned)
                            },
                            appVersion = viewModel.appVersion,
                            footerLabel = drawerFooter,
                            onOpenIde = {
                                scope.launch { drawerState.closeRespectingMotion() }
                                activeTab = WorkspaceTab.CODE
                            },
                            onOpenSupport = {
                                scope.launch { drawerState.closeRespectingMotion() }
                                showSupportSheet = true
                            },
                            onOpenSettings = {
                                scope.launch { drawerState.closeRespectingMotion() }
                                currentScreen = Screen.SETTINGS
                            }
                        )
                    }
                }
            ) {
                // Адаптивный интерфейс в стиле Antigravity:
                // - Портрет (телефон): верхний переключатель «Чат | Код», старт в Чате;
                // - Альбом / планшет (широкий экран): Split-view (Чат слева, Код и терминал справа).
                BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                    val isSplitView = maxWidth >= 840.dp
                    val openFileInCode: (String) -> Unit = { filePath ->
                        ideViewModel.openFile(filePath, closeExplorerOnMobile = !isSplitView)
                        if (!isSplitView) {
                            activeTab = WorkspaceTab.CODE
                        }
                    }

                    if (isSplitView) {
                        Row(modifier = Modifier.fillMaxSize()) {
                            Box(
                                modifier = Modifier
                                    .weight(0.42f)
                                    .fillMaxHeight()
                            ) {
                                ChatScreen(
                                    viewModel = viewModel,
                                    onOpenDrawer = { scope.launch { drawerState.openRespectingMotion() } },
                                    onOpenIde = { activeTab = WorkspaceTab.CODE },
                                    onOpenFileInCode = openFileInCode,
                                    showModeSwitcher = false,
                                    onOpenSettings = { currentScreen = Screen.SETTINGS },
                                    onOpenStorageSettings = { openStorageSettings(context) }
                                )
                            }
                            VerticalDivider(
                                thickness = 0.7.dp,
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
                            )
                            Box(
                                modifier = Modifier
                                    .weight(0.58f)
                                    .fillMaxHeight()
                            ) {
                                IdeScreen(
                                    mainViewModel = viewModel,
                                    ideViewModel = ideViewModel,
                                    onOpenChat = { activeTab = WorkspaceTab.CHAT },
                                    onOpenSettings = { currentScreen = Screen.SETTINGS },
                                    onOpenStorageSettings = { openStorageSettings(context) },
                                    showModeSwitcher = false,
                                    isSplitView = true
                                )
                            }
                        }
                    } else {
                        AnimatedContent(
                            targetState = activeTab,
                            transitionSpec = {
                                MotionTokens.sharedAxisXTransition(forward = targetState == WorkspaceTab.CODE)
                            },
                            label = "chat_code_switch"
                        ) { tab ->
                            when (tab) {
                                WorkspaceTab.CHAT -> ChatScreen(
                                    viewModel = viewModel,
                                    onOpenDrawer = { scope.launch { drawerState.openRespectingMotion() } },
                                    onOpenIde = { activeTab = WorkspaceTab.CODE },
                                    onOpenFileInCode = openFileInCode,
                                    showModeSwitcher = true,
                                    onOpenSettings = { currentScreen = Screen.SETTINGS },
                                    onOpenStorageSettings = { openStorageSettings(context) }
                                )

                                WorkspaceTab.CODE -> IdeScreen(
                                    mainViewModel = viewModel,
                                    ideViewModel = ideViewModel,
                                    onOpenChat = { activeTab = WorkspaceTab.CHAT },
                                    onOpenSettings = { currentScreen = Screen.SETTINGS },
                                    onOpenStorageSettings = { openStorageSettings(context) },
                                    showModeSwitcher = true,
                                    isSplitView = false
                                )
                            }
                        }
                    }
                }
            }

            Screen.SETTINGS -> SettingsScreen(
                viewModel = viewModel,
                onBackClick = { currentScreen = Screen.WORKSPACE },
                onOpenStorageSettings = { openStorageSettings(context) },
                onOpenAppSettings = { openAppSettings(context) },
                onOpenSupport = { showSupportSheet = true }
            )
        }
    }

    if (showSupportSheet) {
        SupportSheet(onDismiss = { showSupportSheet = false })
    }
}

/**
 * Открывает системный экран настроек приложения (разрешения, микрофон, уведомления).
 */
fun openAppSettings(context: Context) {
    try {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.parse("package:${context.packageName}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    } catch (e: Exception) {
        Log.w("RunnerSettings", "не удалось открыть системные настройки", e)
    }
}

/**
 * Открывает системный экран «Доступ ко всем файлам».
 * Тумблер в приложении право не выдаёт — только этот экран.
 */
fun openStorageSettings(context: Context) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        try {
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                    data = Uri.parse("package:${context.packageName}")
                }
            )
        } catch (e: Exception) {
            context.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
        }
    } else {
        context.startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.parse("package:${context.packageName}")
            }
        )
    }
}
