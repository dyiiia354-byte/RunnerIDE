package com.runner.ide

import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.view.View
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.runner.ide.data.FileChange
import com.runner.ide.data.FileChangeKind
import com.runner.ide.data.ModelInfo
import com.runner.ide.data.Provider
import com.runner.ide.data.ResolvedReasoningEffort
import com.runner.ide.data.SelectedFile
import com.runner.ide.data.db.ActiveAgentRunEntity
import com.runner.ide.ide.IdeBottomPanel
import com.runner.ide.ide.IdeTerminalMode
import com.runner.ide.tools.FileChangeTracker
import com.runner.ide.tools.TrashStore
import com.runner.ide.ui.AgentTurnView
import com.runner.ide.ui.ChatMessage
import com.runner.ide.ui.ChatTopBar
import com.runner.ide.ui.InterruptedTaskBanner
import com.runner.ide.ui.MessageRole
import com.runner.ide.ui.commands.SlashCommands
import com.runner.ide.ui.components.ChatInputBar
import com.runner.ide.ui.components.ChatInputState
import com.runner.ide.ui.ide.IdeBottomDock
import com.runner.ide.ui.theme.RunnerTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestWatcher
import org.junit.runner.Description
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileOutputStream

/**
 * Этап 2.4: Robolectric Compose UI-тесты критичных экранов и панелей
 * на двух ширинах — 360dp (компактный телефон) и 840dp (планшет / Split-view).
 *
 * При падении теста правило [screenshotOnFailureRule] сохраняет PNG-скриншот
 * корневого View в `app/build/outputs/test-screenshots/`, который загружается
 * артефактом в GitHub Actions.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class UiLayoutWidthRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    private var capturedRootView: View? = null

    @get:Rule
    val screenshotOnFailureRule = object : TestWatcher() {
        override fun failed(e: Throwable?, description: Description?) {
            val view = capturedRootView ?: return
            runCatching {
                val width = view.width.coerceAtLeast(1)
                val height = view.height.coerceAtLeast(1)
                val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(bitmap)
                view.draw(canvas)
                val outDir = File("build/outputs/test-screenshots").apply { mkdirs() }
                val safeName = (description?.methodName ?: "failed_ui_test")
                    .replace(Regex("[^A-Za-z0-9_.-]"), "_")
                val outFile = File(outDir, "$safeName.png")
                FileOutputStream(outFile).use { fos ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, fos)
                }
                bitmap.recycle()
            }
        }
    }

    // ─────────────────── 1. Верхняя панель «Чат | Код» ───────────────────

    @Test
    @Config(qualifiers = "w360dp-h800dp-xhdpi")
    fun chatTopBarModeSwitcherRendersCleanlyAt360dp() {
        verifyChatTopBarLayout()
    }

    @Test
    @Config(qualifiers = "w840dp-h900dp-xhdpi")
    fun chatTopBarModeSwitcherRendersCleanlyAt840dp() {
        verifyChatTopBarLayout()
    }

    private fun verifyChatTopBarLayout() {
        val provider = Provider(
            id = "openai",
            name = "OpenAI",
            baseUrl = "https://api.openai.com/v1",
            apiKey = "sk-test",
            models = listOf(ModelInfo(id = "gpt-4o", name = "GPT-4o")),
            selectedModel = "gpt-4o"
        )
        val effort = ResolvedReasoningEffort(
            supportedEfforts = emptyList(),
            activeEffort = null,
            defaultEffort = null,
            isMandatory = false
        )

        composeRule.setContent {
            capturedRootView = LocalView.current
            RunnerTheme {
                ChatTopBar(
                    provider = provider,
                    modelsLoadingFor = null,
                    effortState = effort,
                    showModeSwitcher = true,
                    readOnlyMode = false,
                    contextChars = 240_000,
                    contextBudgetChars = 300_000,
                    compressionThresholdPercent = 75,
                    lastUndoable = null,
                    onOpenDrawer = {},
                    onSelectEffort = {},
                    onOpenModelPicker = {},
                    onOpenIde = {},
                    onOpenUsageSheet = {},
                    onRequestUndo = {}
                )
            }
        }

        composeRule.onNodeWithText("80%").assertIsDisplayed()
        assertTrue((capturedRootView?.width ?: 0) > 0)
    }

    // ─────────────── 2. ChatInputBar с вложениями и slash-подсказками ───────────────

    @Test
    @Config(qualifiers = "w360dp-h800dp-xhdpi")
    fun chatInputBarWithAttachmentsAndSlashHintsRendersAt360dp() {
        verifyChatInputBarLayout()
    }

    @Test
    @Config(qualifiers = "w840dp-h900dp-xhdpi")
    fun chatInputBarWithAttachmentsAndSlashHintsRendersAt840dp() {
        verifyChatInputBarLayout()
    }

    private fun verifyChatInputBarLayout() {
        val inputState = ChatInputState(initialText = "/com").apply {
            addFiles(
                listOf(
                    SelectedFile(
                        uri = Uri.parse("content://com.runner.ide/files/roadmap.md"),
                        name = "roadmap.md",
                        mime = "text/markdown",
                        sizeBytes = 4096L
                    )
                )
            )
        }

        composeRule.setContent {
            capturedRootView = LocalView.current
            RunnerTheme {
                Box(modifier = Modifier.fillMaxWidth()) {
                    ChatInputBar(
                        inputState = inputState,
                        isRunning = false,
                        onSend = { _, _, _ -> },
                        onStop = {},
                        commands = SlashCommands.all,
                        onCommand = { _, _ -> true }
                    )
                }
            }
        }

        composeRule.onNodeWithText("roadmap.md", substring = true).assertIsDisplayed()
        assertTrue((capturedRootView?.width ?: 0) > 0)
    }

    // ─────────────────── 3. IdeBottomDock + IdeAiReviewBar ───────────────────

    @Test
    @Config(qualifiers = "w360dp-h800dp-xhdpi")
    fun ideBottomDockWithReviewBarRendersAt360dp() {
        verifyIdeBottomDockLayout()
    }

    @Test
    @Config(qualifiers = "w840dp-h900dp-xhdpi")
    fun ideBottomDockWithReviewBarRendersAt840dp() {
        verifyIdeBottomDockLayout()
    }

    private fun verifyIdeBottomDockLayout() {
        val checkpoint = FileChangeTracker.TaskCheckpoint(
            groupId = "task-ui-1",
            startedAt = 1000L,
            finishedAt = 2000L,
            changes = listOf(
                FileChange(FileChangeKind.MODIFIED, "/workspace/Main.kt", linesAdded = 14, linesRemoved = 3),
                FileChange(FileChangeKind.CREATED, "/workspace/Helper.kt", linesAdded = 42, linesRemoved = 0)
            ),
            trashEntryIds = listOf("e1", "e2"),
            status = FileChangeTracker.CheckpointStatus.PENDING_REVIEW
        )

        composeRule.setContent {
            capturedRootView = LocalView.current
            RunnerTheme {
                IdeBottomDock(
                    activePanel = IdeBottomPanel.TERMINAL,
                    terminalMode = IdeTerminalMode.ANDROID_SH,
                    terminalEntries = emptyList(),
                    terminalCwd = "/workspace",
                    isRunningCommand = false,
                    termuxEnabled = false,
                    searchQuery = "",
                    searchResults = emptyList(),
                    isSearching = false,
                    openTabs = emptyList(),
                    activeTab = null,
                    aiMessages = emptyList(),
                    aiStreamingText = "",
                    isAiRunning = false,
                    aiStatus = "",
                    aiPromptDraft = "",
                    aiPromptFocusRequestId = 0L,
                    reviewCheckpoint = checkpoint,
                    lastFailedCommand = null,
                    awaitingFixRerun = false,
                    onSelectPanel = {},
                    onSelectTerminalMode = {},
                    onRunCommand = {},
                    onStopCommand = {},
                    onClearTerminal = {},
                    onFixErrorInAi = {},
                    onSearchQueryChange = {},
                    onOpenSearchResult = {},
                    onSaveTab = {},
                    onRevertTab = {},
                    onAiPromptDraftChange = {},
                    onSendAiPrompt = { _, _ -> },
                    onStopAi = {},
                    onOpenFullChat = {},
                    onAcceptAiChanges = {},
                    onRollbackAiChanges = {},
                    onRerunFailedCommand = {},
                    onDismissRerunBanner = {}
                )
            }
        }

        composeRule.onNodeWithText("Откатить задачу").assertIsDisplayed()
        composeRule.onNodeWithText("Main.kt, Helper.kt").assertIsDisplayed()
        composeRule.onNodeWithText("Терминал").assertIsDisplayed()
        assertTrue((capturedRootView?.width ?: 0) > 0)
    }

    // ──────────── 4. AgentTurnTimeline + InterruptedTaskBanner ────────────

    @Test
    @Config(qualifiers = "w360dp-h800dp-xhdpi")
    fun agentTurnTimelineAndInterruptedBannerRenderAt360dp() {
        verifyAgentTurnTimelineLayout()
    }

    @Test
    @Config(qualifiers = "w840dp-h900dp-xhdpi")
    fun agentTurnTimelineAndInterruptedBannerRenderAt840dp() {
        verifyAgentTurnTimelineLayout()
    }

    private fun verifyAgentTurnTimelineLayout() {
        val messages = listOf(
            ChatMessage(
                id = "tool-1",
                role = MessageRole.TOOL_EXECUTION,
                content = "Отредактировал Main.kt",
                toolName = "edit_file",
                toolArgs = """{"path":"/workspace/Main.kt"}""",
                toolOutput = "resolved_path: /workspace/Main.kt\n${TrashStore.markerLine("20261213-000001-abcdef", TrashStore.EntryKind.OVERWRITE)}\nOK",
                fileChanges = listOf(
                    FileChange(FileChangeKind.MODIFIED, "/workspace/Main.kt", linesAdded = 12, linesRemoved = 4)
                )
            ),
            ChatMessage(
                id = "ans-1",
                role = MessageRole.ASSISTANT,
                content = "Обновил `Main.kt`."
            )
        )
        val interruptedRun = ActiveAgentRunEntity(
            sessionId = "sess-1",
            userPrompt = "Рефакторинг модуля хранения",
            stepIndex = 4,
            statusText = "Редактирует Store.kt",
            updatedAt = 1000L,
            turnId = "turn-4",
            completedToolCallsJson = """[{"tool":"edit_file","summary":"/workspace/Store.kt","ok":true,"at":1000}]""",
            currentPlanStep = "Обновление репозитория"
        )

        composeRule.setContent {
            capturedRootView = LocalView.current
            RunnerTheme {
                Column(modifier = Modifier.fillMaxWidth()) {
                    InterruptedTaskBanner(
                        run = interruptedRun,
                        onResume = {},
                        onDismiss = {}
                    )
                    AgentTurnView(
                        messages = messages,
                        showDetails = true,
                        showStats = false,
                        planAwaitingId = null,
                        isRunning = false,
                        isActiveTurn = false,
                        onUndoTrash = {},
                        onRollbackTurn = {},
                        onOpenPreview = {},
                        onOpenSources = {},
                        onOpenChanges = {},
                        onApprovePlan = {},
                        onRejectPlan = {}
                    )
                }
            }
        }

        composeRule.onNodeWithText("Откатить задачу").assertIsDisplayed()
        composeRule.onNodeWithText("+12 / −4").assertIsDisplayed()
        composeRule.onNodeWithText("Задача прервана системой", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("Продолжить").assertIsDisplayed()
        composeRule.onNodeWithText("Отменить").assertIsDisplayed()
        assertTrue((capturedRootView?.width ?: 0) > 0)
    }
}
