package com.runner.ide.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import kotlinx.coroutines.launch
import androidx.compose.foundation.Image
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.runner.ide.data.AppSettings
import com.runner.ide.data.FileChange
import com.runner.ide.data.FileChangeKind
import com.runner.ide.data.ReasoningEffort
import com.runner.ide.data.ReasoningEffortPolicy
import com.runner.ide.data.ResolvedReasoningEffort
import com.runner.ide.data.WebSource
import com.runner.ide.tools.ToolDispatcher
import com.runner.ide.tools.TrashStore
import com.runner.ide.ui.commands.CommandStatusInfo
import com.runner.ide.ui.commands.CommandToolsInfo
import com.runner.ide.ui.commands.SlashCommand
import com.runner.ide.ui.commands.SlashCommandAgentRequest
import com.runner.ide.ui.commands.SlashCommandRequests
import com.runner.ide.ui.commands.SlashCommands
import com.runner.ide.ui.commands.toSlashCommand
import com.runner.ide.util.CrashReportManager
import com.runner.ide.data.ChatAttachment
import com.runner.ide.ui.components.AgentStatusIndicator
import com.runner.ide.ui.components.AttachmentBadge
import com.runner.ide.ui.components.AudioPreviewPlayer
import com.runner.ide.ui.components.ChatInputBar
import com.runner.ide.ui.components.CommandStatusSheet
import com.runner.ide.ui.components.CommandToolsSheet
import com.runner.ide.ui.components.ConnectionCheckDialog
import com.runner.ide.ui.components.MarkdownView
import com.runner.ide.ui.components.ModelPickerSheet
import com.runner.ide.ui.components.PreviewButton
import com.runner.ide.ui.components.BrandLogoOrMonogram
import com.runner.ide.ui.components.EffortLevelBars
import com.runner.ide.ui.components.ProviderLogos
import com.runner.ide.ui.components.ReasoningEffortMenu
import com.runner.ide.ui.components.effortTintColor
import com.runner.ide.ui.components.SlashCommandHelpSheet
import com.runner.ide.ui.components.StatusPulsingDot
import com.runner.ide.ui.components.ToolOutputView
import com.runner.ide.ui.components.WebPreviewDialog
import com.runner.ide.ui.components.WebPreviewSource
import com.runner.ide.ui.components.attachmentTypeName
import com.runner.ide.ui.components.findWebPreviewInMarkdown
import com.runner.ide.ui.components.findWebPreviewInToolCall
import com.runner.ide.ui.components.rememberChatInputState
import androidx.compose.ui.graphics.Brush
import com.runner.ide.ui.components.TerminalAmbientBackground
import com.runner.ide.ui.components.WorkspaceFolderBar
import com.runner.ide.ui.components.WorkspaceFolderSheet
import com.runner.ide.ui.theme.GoogleSans
import com.runner.ide.ui.theme.GoogleSansDisplay
import com.runner.ide.ui.theme.MotionTokens
import com.runner.ide.ui.theme.MotionSettings
import com.runner.ide.ui.theme.RobotoMono
import com.runner.ide.ui.theme.RunnerShapes
import com.runner.ide.ui.theme.SecondaryMint
import com.runner.ide.ui.theme.Spacing
import com.runner.ide.ui.theme.StatusSuccess
import com.runner.ide.ui.theme.StatusWarning
import com.runner.ide.ui.theme.TypeScale
import com.runner.ide.ui.theme.accessibleMinHeight
import com.runner.ide.ui.theme.accessibleTouchSize
import com.runner.ide.util.DocumentExtractor
import com.runner.ide.util.PrefatoryText
import com.runner.ide.ui.theme.bounceClick
import com.runner.ide.ui.theme.bounceOnPress
import com.runner.ide.ui.theme.scrollToItemRespectingMotion
import com.runner.ide.util.PluralUtils
import com.runner.ide.ui.components.RunnerIcons
import com.runner.ide.ui.components.WorkspaceModeSwitcher
import com.runner.ide.ui.components.WorkspaceTab
import com.runner.ide.data.Provider
import com.runner.ide.ui.components.ChatInputState



@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChatModalSheetsHost(
    viewModel: MainViewModel,
    providers: List<Provider>,
    activeProviderId: String,
    provider: Provider?,
    modelsLoadingFor: String?,
    appSettings: AppSettings,
    connectionState: ConnectionTestState,
    allCommands: List<SlashCommand>,
    inputState: ChatInputState,
    pendingConfirmation: ConfirmationRequest?,
    confirmationCollapsed: Boolean,
    onCollapseConfirmation: () -> Unit,
    showModelPicker: Boolean,
    onDismissModelPicker: () -> Unit,
    showFolderSheet: Boolean,
    onDismissFolderSheet: () -> Unit,
    previewSource: WebPreviewSource?,
    onDismissPreview: () -> Unit,
    sourcesSheet: List<WebSource>?,
    onDismissSources: () -> Unit,
    changesSheet: List<FileChange>?,
    onDismissChanges: () -> Unit,
    showCommandHelp: Boolean,
    onDismissCommandHelp: () -> Unit,
    statusSheet: CommandStatusInfo?,
    onDismissStatus: () -> Unit,
    toolsSheet: CommandToolsInfo?,
    onDismissTools: () -> Unit,
    showConnectionCheck: Boolean,
    onDismissConnectionCheck: () -> Unit,
    undoCandidate: TrashStore.TrashEntry?,
    onDismissUndo: () -> Unit,
    showUsageSheet: Boolean,
    onDismissUsageSheet: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenStorageSettings: () -> Unit,
    onOpenFileInCode: (String) -> Unit
) {
    val context = LocalContext.current
    if (showModelPicker && pendingConfirmation == null) {
        ModelPickerSheet(
            providers = providers,
            activeProviderId = activeProviderId,
            loadingProviderId = modelsLoadingFor,
            favoriteModels = appSettings.favoriteModels,
            onToggleFavorite = { providerId, model ->
                viewModel.toggleFavoriteModel(providerId, model)
            },
            onSelectModel = { providerId, model ->
                viewModel.selectModel(providerId, model)
                onDismissModelPicker()
            },
            onRefresh = { providerId -> viewModel.refreshModels(providerId) },
            onOpenProviderSettings = {
                onDismissModelPicker()
                onOpenSettings()
            },
            onDismiss = onDismissModelPicker,
            reasoningEffort = appSettings.reasoningEffort,
            onSelectReasoningEffort = { viewModel.setReasoningEffort(it) }
        )
    }

    if (showFolderSheet && pendingConfirmation == null) {
        WorkspaceFolderSheet(
            workingDir = appSettings.defaultWorkingDir,
            autoApprove = appSettings.autoApproveInWorkingDir,
            strictTaskScope = appSettings.strictTaskScope,
            onWorkingDirChange = { viewModel.updateSettings(appSettings.copy(defaultWorkingDir = it)) },
            onAutoApproveChange = { viewModel.updateSettings(appSettings.copy(autoApproveInWorkingDir = it)) },
            onStrictTaskScopeChange = { viewModel.updateSettings(appSettings.copy(strictTaskScope = it)) },
            onDismiss = onDismissFolderSheet
        )
    }

    pendingConfirmation?.let { request ->
        if (!confirmationCollapsed) {
            ConfirmationBottomSheet(
                request = request,
                classicLook = appSettings.chatClassicLook,
                onCollapse = onCollapseConfirmation,
                onConfirm = { selected, remember ->
                    viewModel.resolveConfirmation(true, selected, remember)
                },
                onReject = { viewModel.resolveConfirmation(false) }
            )
        }
    }

    val showStoragePrompt by viewModel.showStoragePrompt.collectAsState()
    if (showStoragePrompt) {
        StoragePromptSheet(
            onGrant = {
                onOpenStorageSettings()
                viewModel.dismissStoragePrompt()
            },
            onLater = { viewModel.dismissStoragePrompt() }
        )
    }

    previewSource?.let { source ->
        WebPreviewDialog(
            source = source,
            onSendErrorToAi = { prompt ->
                onDismissPreview()
                inputState.setText(prompt)
            },
            onDismiss = onDismissPreview
        )
    }

    sourcesSheet?.let { sources ->
        WebSourcesSheet(
            sources = sources,
            onDismiss = onDismissSources,
            onOpenSource = { source ->
                onDismissSources()
                try {
                    val uri = Uri.parse(source.url.trim())
                    val scheme = uri.scheme?.lowercase()
                    if ((scheme == "http" || scheme == "https") && !uri.host.isNullOrBlank()) {
                        val intent = Intent(Intent.ACTION_VIEW, uri)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        context.startActivity(intent)
                    } else {
                        Toast.makeText(context, "Недопустимая ссылка", Toast.LENGTH_SHORT).show()
                    }
                } catch (_: Exception) {
                    Toast.makeText(context, "Не удалось открыть ссылку", Toast.LENGTH_SHORT).show()
                }
            }
        )
    }

    changesSheet?.let { changes ->
        FileChangesSheet(
            changes = changes,
            onOpenFile = { path ->
                onDismissChanges()
                onOpenFileInCode(path)
            },
            onDismiss = onDismissChanges
        )
    }

    if (showCommandHelp) {
        SlashCommandHelpSheet(
            commands = allCommands,
            onDismiss = onDismissCommandHelp
        )
    }

    statusSheet?.let { info ->
        CommandStatusSheet(
            info = info,
            onDismiss = onDismissStatus
        )
    }

    toolsSheet?.let { info ->
        CommandToolsSheet(
            info = info,
            onDismiss = onDismissTools
        )
    }

    if (showConnectionCheck) {
        ConnectionCheckDialog(
            providerName = provider?.name ?: "Провайдер не настроен",
            state = connectionState,
            onCheck = { viewModel.testConnection() },
            onOpenSettings = {
                onDismissConnectionCheck()
                onOpenSettings()
            },
            onDismiss = onDismissConnectionCheck
        )
    }

    undoCandidate?.let { entry ->
        ChatUndoConfirmDialog(
            entry = entry,
            onConfirm = { id ->
                onDismissUndo()
                viewModel.restoreFromTrash(id)
            },
            onDismiss = onDismissUndo
        )
    }

    if (showUsageSheet) {
        val usageSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = onDismissUsageSheet,
            sheetState = usageSheetState,
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ) {
            UsageSettings(viewModel = viewModel)
        }
    }
}
