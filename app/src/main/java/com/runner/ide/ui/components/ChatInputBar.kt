package com.runner.ide.ui.components

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.core.content.FileProvider
import java.io.File
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.runner.ide.data.SelectedFile
import com.runner.ide.ui.commands.SlashCommand
import com.runner.ide.ui.commands.SlashCommandParser
import com.runner.ide.ui.commands.SlashCommands
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import com.runner.ide.ui.theme.MotionTokens
import com.runner.ide.ui.theme.RunnerShapes
import com.runner.ide.ui.theme.TypeScale
import com.runner.ide.ui.theme.accessibleTouchSize
import com.runner.ide.ui.theme.bounceClick
import com.runner.ide.util.DocumentExtractor
import com.runner.ide.ui.components.RunnerIcons

/**
 * Изолированное состояние поля ввода.
 *
 * Хранит TextFieldValue и прикреплённые изображения локально, чтобы изменения текста
 * не вызывали рекомпозицию родительского экрана чата или списка сообщений при каждом нажатии клавиши.
 */
@Stable
class ChatInputState(initialText: String = "") {
    var textFieldValue by mutableStateOf(
        TextFieldValue(
            text = initialText,
            selection = TextRange(initialText.length)
        )
    )

    var selectedImages by mutableStateOf<List<Uri>>(emptyList())

    /** Документы: PDF, DOCX, таблицы, текст и код. */
    var selectedFiles by mutableStateOf<List<SelectedFile>>(emptyList())

    /** Принудительный веб-поиск перед ответом. */
    var webSearch by mutableStateOf(false)

    /** Принудительно включить размышления модели, если провайдер это умеет. */
    var think by mutableStateOf(false)

    val text: String
        get() = textFieldValue.text

    fun setText(newText: String) {
        textFieldValue = TextFieldValue(
            text = newText,
            selection = TextRange(newText.length)
        )
    }

    fun addImages(uris: List<Uri>) {
        selectedImages = (selectedImages + uris).distinct().take(10)
    }

    fun removeImage(uri: Uri) {
        selectedImages = selectedImages.filter { it != uri }
    }

    fun addFiles(files: List<SelectedFile>) {
        selectedFiles = (selectedFiles + files).distinctBy { it.uri }.take(5)
    }

    fun removeFile(file: SelectedFile) {
        selectedFiles = selectedFiles.filter { it.uri != file.uri }
    }

    fun clear() {
        textFieldValue = TextFieldValue("")
        selectedImages = emptyList()
        selectedFiles = emptyList()
    }
}

@Composable
fun rememberChatInputState(initialText: String = ""): ChatInputState =
    remember { ChatInputState(initialText) }

/**
 * Полностью изолированный компонент панели ввода сообщений.
 *
 * 1. Локальный стейт ввода (не триггерит ререндер списка сообщений и родительского экрана).
 * 2. Кнопка «+»: быстрое прикрепление фото из галереи (Vision).
 * 3. Голосовой ввод речи через системный SpeechRecognizer (STT).
 * 4. Идеальное геометрическое выравнивание кнопки «+», поля ввода и микрофона.
 * 5. Многострочный ввод: Enter переносит строку (до 5 строк со скроллом),
 *    отправка — только кнопкой справа, imeAction = None.
 */
@Composable
fun ChatInputBar(
    inputState: ChatInputState,
    isRunning: Boolean,
    isListening: Boolean = false,
    rmsLevel: Float = 0f,
    sendOnEnter: Boolean = false,
    onSend: (String, List<Uri>, List<SelectedFile>) -> Unit,
    onStop: () -> Unit,
    /** Встроенные и свои команды. Свои приходят из Room и меняются на лету. */
    commands: List<SlashCommand> = SlashCommands.all,
    /** Возвращает true, если команда выполнена и текст можно очистить. */
    onCommand: ((SlashCommand, String) -> Boolean)? = null,
    onStartListening: (() -> Unit)? = null,
    onStopListening: (() -> Unit)? = null,
    placeholder: String? = null,
    isLiveMode: Boolean = false,
    /** Внешнее состояние кнопки «Думать» (при синхронизации с Reasoning Effort модели). */
    thinkActiveOverride: Boolean? = null,
    onToggleThinkOverride: (() -> Unit)? = null,
    onLongClickThink: (() -> Unit)? = null,
    thinkMenu: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val focusManager = LocalFocusManager.current
    val focusRequester = remember { FocusRequester() }
    val textValue = inputState.textFieldValue
    val rawText = textValue.text
    val selectedImages = inputState.selectedImages
    val selectedFiles = inputState.selectedFiles
    val hasContent = rawText.isNotBlank() ||
            selectedImages.isNotEmpty() ||
            selectedFiles.isNotEmpty()
    val canSend = canSendMessage(hasContent = hasContent, isRunning = isRunning, isListening = isListening)
    val canSubmit = canSubmitOnEnter(
        rawText = rawText,
        hasContent = hasContent,
        isRunning = isRunning,
        isListening = isListening,
        hasCommandHandler = onCommand != null,
        commands = commands
    )
    var isFocused by remember { mutableStateOf(false) }
    val isActive = isFocused || hasContent || isListening
    val paletteCommands = if (onCommand == null) {
        emptyList()
    } else {
        SlashCommandParser.paletteMatches(rawText, commands)
    }

    var showAttachMenu by remember { mutableStateOf(false) }
    var currentCameraUriString by rememberSaveable { mutableStateOf<String?>(null) }
    var currentCameraPath by rememberSaveable { mutableStateOf<String?>(null) }
    val attachAction = {
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        showAttachMenu = true
    }

    // Лаунчер галереи (фото): выбор существующих изображений
    val imagePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetMultipleContents()
    ) { uris ->
        if (uris.isNotEmpty()) {
            inputState.addImages(uris)
        }
    }

    // Документы: системный пикер отдаёт content:// URI. Сразу проверяем
    // формат и размер, чтобы не тащить в чат заведомо нечитаемый файл.
    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        val accepted = mutableListOf<SelectedFile>()
        var rejected = 0
        uris.forEach { uri ->
            val file = DocumentExtractor.readMeta(context, uri) ?: return@forEach
            val tooBig = file.sizeBytes > DocumentExtractor.MAX_FILE_BYTES
            if (tooBig || !DocumentExtractor.isSupported(file.name, file.mime)) {
                rejected++
            } else {
                accepted += file
            }
        }
        if (accepted.isNotEmpty()) {
            inputState.addFiles(accepted)
        }
        if (rejected > 0) {
            Toast.makeText(
                context,
                "Пропущено файлов: $rejected. Поддерживаются PDF, DOCX, XLSX, PPTX, текст и код до 25 МБ.",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    // Лаунчер камеры: запускает системную камеру и сохраняет результат во временный файл
    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success ->
        val savedUri = currentCameraUriString?.let { runCatching { Uri.parse(it) }.getOrNull() }
        val savedFile = currentCameraPath?.let { File(it) }
        if (success && savedUri != null) {
            if (savedFile == null || (savedFile.exists() && savedFile.length() > 0L)) {
                inputState.addImages(listOf(savedUri))
            } else {
                savedFile.delete()
            }
        } else {
            savedFile?.delete()
        }
        currentCameraUriString = null
        currentCameraPath = null
    }

    fun launchCamera() {
        var photoFile: File? = null
        try {
            val cameraDir = File(context.cacheDir, "camera").apply { mkdirs() }
            photoFile = File(cameraDir, "photo_${System.currentTimeMillis()}.jpg")
            val authority = "${context.packageName}.fileprovider"
            val uri = FileProvider.getUriForFile(context, authority, photoFile)
            currentCameraUriString = uri.toString()
            currentCameraPath = photoFile.absolutePath
            cameraLauncher.launch(uri)
        } catch (e: Exception) {
            photoFile?.delete()
            currentCameraUriString = null
            currentCameraPath = null
            Toast.makeText(context, "Не удалось открыть камеру: ${e.localizedMessage}", Toast.LENGTH_SHORT).show()
        }
    }

    val audioPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        if (isGranted) {
            onStartListening?.invoke()
        } else {
            Toast.makeText(context, "Для голосового ввода нужен доступ к микрофону", Toast.LENGTH_SHORT).show()
        }
    }

    val borderColor by animateColorAsState(
        targetValue = when {
            isRunning -> MaterialTheme.colorScheme.error.copy(alpha = 0.4f)
            isListening -> MaterialTheme.colorScheme.primary
            isActive -> MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
            isLiveMode -> MaterialTheme.colorScheme.primary.copy(alpha = 0.38f)
            else -> MaterialTheme.colorScheme.outlineVariant
        },
        animationSpec = MotionTokens.effectsFast(),
        label = "input_border"
    )

    /**
     * Выполняет команду через экран чата. Возвращает true, если текст можно
     * очистить. Изображения при этом остаются: команда не отправляет сообщение.
     */
    fun executeCommand(command: SlashCommand, args: String) {
        val handler = onCommand ?: return
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        if (handler(command, args)) {
            inputState.setText("")
            focusManager.clearFocus()
        }
    }

    fun pickPaletteCommand(command: SlashCommand) {
        if (isRunning && !command.availableWhileRunning) {
            executeCommand(command, "")
            return
        }
        if (command.takesArgs) {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            inputState.setText("${command.invocation} ")
            focusRequester.requestFocus()
        } else {
            executeCommand(command, "")
        }
    }

    fun handleSend() {
        val trimmed = inputState.text.trim()
        val images = inputState.selectedImages
        val files = inputState.selectedFiles

        // Команда перехватывается до отправки. Неизвестный слэш остаётся
        // обычным текстом, чтобы пути вида /storage/... не ломались.
        if (onCommand != null && trimmed.startsWith("/")) {
            val parsed = SlashCommandParser.parse(trimmed, commands)
            if (parsed != null) {
                executeCommand(parsed.command, parsed.args)
                return
            }

            // Неполное имя без пробелов: Enter не отправляет его модели.
            // Если подходит одна команда, выполняем её, иначе просим уточнить.
            if (trimmed.none { it.isWhitespace() }) {
                val partial = SlashCommandParser.paletteMatches(trimmed, commands)
                if (partial.size == 1) {
                    executeCommand(partial.first(), "")
                    return
                }
                if (partial.size > 1) {
                    Toast.makeText(
                        context,
                        "Уточните команду или выберите её из списка",
                        Toast.LENGTH_SHORT
                    ).show()
                    return
                }
            }
        }

        if ((trimmed.isNotEmpty() || images.isNotEmpty() || files.isNotEmpty()) && !isRunning) {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            inputState.clear()
            onSend(trimmed, images, files)
        }
    }

    fun handleMicClick() {
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        if (isListening) {
            onStopListening?.invoke()
        } else {
            val hasPermission = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED

            if (hasPermission) {
                onStartListening?.invoke()
            } else {
                audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
        }
    }

    fun handleStop() {
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        onStop()
    }

    val hasAttachments = selectedImages.isNotEmpty() || selectedFiles.isNotEmpty()
    val controlsEnabled = !isRunning

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 12.dp)
    ) {
        var lastPaletteCommands by remember { mutableStateOf(paletteCommands) }
        if (paletteCommands.isNotEmpty()) {
            lastPaletteCommands = paletteCommands
        }
        AnimatedVisibility(
            visible = paletteCommands.isNotEmpty(),
            enter = MotionTokens.expandSectionEnter(expandFrom = Alignment.Bottom),
            exit = MotionTokens.expandSectionExit(shrinkTowards = Alignment.Bottom)
        ) {
            SlashCommandPalette(
                commands = lastPaletteCommands,
                isRunning = isRunning,
                onPick = { pickPaletteCommand(it) },
                modifier = Modifier.padding(bottom = 7.dp)
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RunnerShapes.extraLarge)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.78f))
                .border(
                    BorderStroke(if (isLiveMode) 1.dp else 0.8.dp, borderColor),
                    RunnerShapes.extraLarge
                )
                .animateContentSize(animationSpec = MotionTokens.spatialFast())
        ) {
            // Прикреплённые фото и файлы — внутри верхней зоны композера
            AnimatedVisibility(
                visible = selectedImages.isNotEmpty(),
                enter = MotionTokens.expandSectionEnter(expandFrom = Alignment.Bottom),
                exit = MotionTokens.expandSectionExit(shrinkTowards = Alignment.Bottom)
            ) {
                LazyRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, end = 12.dp, top = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    items(selectedImages) { uri ->
                        SelectedImageThumbnail(
                            uri = uri,
                            onRemove = { inputState.removeImage(uri) }
                        )
                    }
                }
            }

            AnimatedVisibility(
                visible = selectedFiles.isNotEmpty(),
                enter = MotionTokens.expandSectionEnter(expandFrom = Alignment.Bottom),
                exit = MotionTokens.expandSectionExit(shrinkTowards = Alignment.Bottom)
            ) {
                LazyRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            start = 12.dp,
                            end = 12.dp,
                            top = if (selectedImages.isNotEmpty()) 6.dp else 10.dp
                        ),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    items(selectedFiles, key = { it.uri.toString() }) { file ->
                        SelectedFileChip(
                            file = file,
                            onRemove = { inputState.removeFile(file) }
                        )
                    }
                }
            }

            // Полноширинное поле ввода сверху (Material 3 Expressive композер оригинала)
            BasicTextField(
                value = textValue,
                onValueChange = { inputState.textFieldValue = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        start = 16.dp,
                        end = 16.dp,
                        top = if (hasAttachments) 8.dp else 13.dp,
                        bottom = 6.dp
                    )
                    .focusRequester(focusRequester)
                    .onFocusChanged { isFocused = it.isFocused }
                    .onKeyEvent { keyEvent ->
                        if (sendOnEnter && keyEvent.type == KeyEventType.KeyDown && keyEvent.key == Key.Enter && !keyEvent.isShiftPressed) {
                            if (canSubmit) {
                                handleSend()
                            }
                            true
                        } else {
                            false
                        }
                    },
                textStyle = TextStyle(
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = TypeScale.bodyLarge,
                    lineHeight = 22.sp
                ),
                maxLines = 6,
                minLines = 1,
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Sentences,
                    autoCorrect = true,
                    imeAction = if (sendOnEnter) ImeAction.Send else ImeAction.Default
                ),
                keyboardActions = KeyboardActions(
                    onSend = {
                        if (sendOnEnter && canSubmit) {
                            handleSend()
                        }
                    }
                ),
                decorationBox = { innerTextField ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (rawText.isEmpty()) {
                            val activePlaceholder = if (isListening) {
                                "Слушаю речь…"
                            } else {
                                placeholder ?: "Задать задачу…"
                            }
                            Crossfade(
                                targetState = activePlaceholder,
                                animationSpec = MotionTokens.fluidTween(MotionTokens.DurationFast),
                                label = "input_placeholder"
                            ) { labelText ->
                                Text(
                                    text = labelText,
                                    color = if (isListening) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f)
                                    },
                                    fontSize = TypeScale.bodyLarge,
                                    lineHeight = 22.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        innerTextField()
                    }
                }
            )

            // Нижний док инструментов: «+», переключатели режимов — и справа отправка/голос
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 8.dp, end = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Box(
                        modifier = Modifier.size(accessibleTouchSize(36.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(accessibleTouchSize(36.dp))
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.65f))
                                .semantics(mergeDescendants = true) {
                                    role = Role.Button
                                    onClick(label = "Прикрепить файл") {
                                        attachAction()
                                        true
                                    }
                                }
                                .bounceClick(enabled = controlsEnabled, scaleDown = 0.90f) {
                                    attachAction()
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = RunnerIcons.Add,
                                contentDescription = "Прикрепить файл, фото или сделать снимок",
                                tint = if (controlsEnabled) {
                                    MaterialTheme.colorScheme.onSurface.copy(alpha = 0.88f)
                                } else {
                                    MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
                                },
                                modifier = Modifier.size(19.dp)
                            )
                        }

                        DropdownMenu(
                            expanded = showAttachMenu,
                            onDismissRequest = { showAttachMenu = false },
                            modifier = Modifier.clip(RunnerShapes.large)
                        ) {
                            DropdownMenuItem(
                                text = {
                                    Column {
                                        Text("Файл", fontSize = TypeScale.body)
                                        Text(
                                            text = "PDF, DOCX, XLSX, PPTX, текст и код",
                                            fontSize = TypeScale.caption,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = RunnerIcons.Article,
                                        contentDescription = null,
                                        modifier = Modifier.size(20.dp),
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                },
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    showAttachMenu = false
                                    filePickerLauncher.launch(arrayOf("*/*"))
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Камера", fontSize = TypeScale.body) },
                                leadingIcon = {
                                    Icon(
                                        imageVector = RunnerIcons.CameraAlt,
                                        contentDescription = null,
                                        modifier = Modifier.size(20.dp),
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                },
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    showAttachMenu = false
                                    launchCamera()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Галерея", fontSize = TypeScale.body) },
                                leadingIcon = {
                                    Icon(
                                        imageVector = RunnerIcons.Image,
                                        contentDescription = null,
                                        modifier = Modifier.size(20.dp),
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                },
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    showAttachMenu = false
                                    imagePickerLauncher.launch("image/*")
                                }
                            )
                        }
                    }

                    InputModeChip(
                        label = "Поиск",
                        icon = RunnerIcons.Search,
                        active = inputState.webSearch,
                        enabled = controlsEnabled,
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            inputState.webSearch = !inputState.webSearch
                        }
                    )

                    Box {
                        InputModeChip(
                            label = "Думать",
                            icon = RunnerIcons.Lightbulb,
                            active = thinkActiveOverride ?: inputState.think,
                            enabled = controlsEnabled,
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                if (onToggleThinkOverride != null) {
                                    onToggleThinkOverride()
                                } else {
                                    inputState.think = !inputState.think
                                }
                            },
                            onLongClick = onLongClickThink?.let { handler ->
                                {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    handler()
                                }
                            }
                        )
                        thinkMenu?.invoke()
                    }
                }

                Spacer(modifier = Modifier.width(6.dp))

                SendMicStopButton(
                    isRunning = isRunning,
                    canSend = canSend,
                    isListening = isListening,
                    rmsLevel = rmsLevel,
                    onSend = { handleSend() },
                    onStop = { handleStop() },
                    onMicClick = { handleMicClick() }
                )
            }
        }
    }
}
