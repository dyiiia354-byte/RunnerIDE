package com.runner.ide.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.runner.ide.data.ConnectionTestResult
import com.runner.ide.data.GitHubAuthManager
import com.runner.ide.data.ModelRecommendations
import com.runner.ide.data.Provider
import com.runner.ide.data.ProviderStore
import com.runner.ide.ui.components.RunnerIcons
import com.runner.ide.ui.onboarding.OnboardingKeyStep
import com.runner.ide.ui.onboarding.OnboardingModelStep
import com.runner.ide.ui.onboarding.OnboardingProviderOption
import com.runner.ide.ui.onboarding.OnboardingProviderStep
import com.runner.ide.ui.onboarding.OnboardingStep
import com.runner.ide.ui.onboarding.defaultOnboardingProviderOptions
import com.runner.ide.ui.onboarding.readClipboardText
import com.runner.ide.ui.theme.GoogleSansDisplay
import com.runner.ide.ui.theme.MotionTokens
import com.runner.ide.ui.theme.TypeScale

/**
 * Мастер первого запуска (координатор).
 * Показывается, когда в приложении ещё нет ни одного ключа.
 * Сокращённый путь до первого ответа: пресет провайдера → ключ + мгновенная
 * проверка [ConnectionTestResult] → автовыбор рекомендуемой модели → старт в чат.
 */
@Composable
fun OnboardingWizard(
    viewModel: MainViewModel,
    onDone: () -> Unit
) {
    val context = LocalContext.current
    val providers by viewModel.providers.collectAsState()
    val providerOptions = remember { defaultOnboardingProviderOptions() }

    var step by remember { mutableStateOf(OnboardingStep.PROVIDER) }
    var providerId by remember { mutableStateOf<String?>(null) }
    var providerName by remember { mutableStateOf("") }
    var baseUrl by remember { mutableStateOf("") }
    var apiKey by remember { mutableStateOf("") }
    var isCustom by remember { mutableStateOf(false) }
    var showBaseUrl by remember { mutableStateOf(false) }
    var isChecking by remember { mutableStateOf(false) }
    var connectionResult by remember { mutableStateOf<ConnectionTestResult?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var selectedModel by remember { mutableStateOf("") }
    var isTestingModel by remember { mutableStateOf(false) }
    var modelError by remember { mutableStateOf<String?>(null) }
    var requestGeneration by remember { mutableStateOf(0) }

    val currentOption = providerOptions.firstOrNull { it.id == providerId }
    val currentProvider = providers.firstOrNull { it.id == providerId }

    fun cancelPendingRequests() {
        requestGeneration++
        isChecking = false
        isTestingModel = false
    }

    fun finishWizard() {
        cancelPendingRequests()
        onDone()
    }

    fun goBack() {
        cancelPendingRequests()
        error = null
        modelError = null
        if (step == OnboardingStep.PROVIDER) {
            onDone()
        } else {
            step = step.previous()
        }
    }

    fun chooseProvider(option: OnboardingProviderOption) {
        cancelPendingRequests()
        providerId = option.id
        providerName = option.title
        isCustom = option.custom
        val existing = providers.firstOrNull { it.id == option.id }
        val preset = ProviderStore.PRESETS.firstOrNull { it.id == option.id }
        baseUrl = existing?.baseUrl?.takeIf { it.isNotBlank() }
            ?: preset?.baseUrl.orEmpty()
        apiKey = if (option.id == "github_models") GitHubAuthManager.getAccessToken(context).orEmpty() else ""
        connectionResult = null
        error = null
        selectedModel = ""
        modelError = null
        showBaseUrl = option.custom || option.isLocal
        step = OnboardingStep.KEY
    }

    BackHandler { goBack() }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
        ) {
            WizardHeader(
                step = step,
                onBack = ::goBack,
                onSkip = ::finishWizard
            )

            AnimatedContent(
                targetState = step,
                transitionSpec = {
                    MotionTokens.sharedAxisXTransition(
                        forward = targetState.ordinal >= initialState.ordinal
                    )
                },
                modifier = Modifier.weight(1f),
                label = "onboarding_step"
            ) { currentStep ->
                when (currentStep) {
                    OnboardingStep.PROVIDER -> OnboardingProviderStep(
                        options = providerOptions,
                        onSelect = ::chooseProvider
                    )

                    OnboardingStep.KEY -> OnboardingKeyStep(
                        providerName = currentProvider?.name ?: providerName,
                        option = currentOption,
                        apiKey = apiKey,
                        onApiKeyChange = {
                            apiKey = it
                            connectionResult = null
                            error = null
                        },
                        baseUrl = baseUrl,
                        onBaseUrlChange = {
                            baseUrl = it
                            connectionResult = null
                            error = null
                        },
                        showBaseUrl = showBaseUrl,
                        onToggleBaseUrl = { showBaseUrl = !showBaseUrl },
                        isCustom = isCustom,
                        isChecking = isChecking,
                        connectionResult = connectionResult,
                        autoSelectedModel = selectedModel,
                        error = error,
                        onPasteKey = {
                            readClipboardText(context)?.let {
                                apiKey = it
                                connectionResult = null
                                error = null
                            }
                        },
                        onCheck = {
                            if (isChecking) return@OnboardingKeyStep
                            val id = providerId ?: return@OnboardingKeyStep
                            val provider = currentProvider ?: Provider(
                                id = id,
                                name = providerName.ifBlank { "Провайдер" },
                                baseUrl = baseUrl.trim()
                            )
                            val reqGen = ++requestGeneration
                            isChecking = true
                            connectionResult = null
                            error = null
                            viewModel.testOnboardingConnection(
                                baseUrl = baseUrl,
                                apiKey = apiKey,
                                providerName = provider.name
                            ) { connResult ->
                                if (reqGen != requestGeneration || step != OnboardingStep.KEY) {
                                    return@testOnboardingConnection
                                }
                                connectionResult = connResult
                                if (!connResult.isSuccess) {
                                    isChecking = false
                                    error = connResult.message
                                    return@testOnboardingConnection
                                }
                                viewModel.connectProviderForOnboarding(
                                    provider = provider,
                                    baseUrl = baseUrl,
                                    apiKey = apiKey
                                ) { ok, message ->
                                    if (reqGen != requestGeneration || step != OnboardingStep.KEY) {
                                        return@connectProviderForOnboarding
                                    }
                                    isChecking = false
                                    if (!ok) {
                                        error = message
                                    } else {
                                        val updated = viewModel.providers.value
                                            .firstOrNull { it.id == id }
                                        val models = updated?.models.orEmpty()
                                        val recommended = ModelRecommendations
                                            .preferred(id, models)
                                            .orEmpty()
                                            .ifBlank { updated?.selectedModel.orEmpty() }
                                        selectedModel = recommended
                                        if (recommended.isNotBlank()) {
                                            viewModel.selectModel(id, recommended)
                                        }
                                        modelError = null
                                    }
                                }
                            }
                        },
                        onStartChat = ::finishWizard,
                        onCustomizeModel = { step = OnboardingStep.MODEL }
                    )

                    OnboardingStep.MODEL -> OnboardingModelStep(
                        viewModel = viewModel,
                        provider = currentProvider,
                        selectedModel = selectedModel,
                        onSelectModel = {
                            selectedModel = it
                            modelError = null
                        },
                        isChecking = isTestingModel,
                        error = modelError,
                        onOpenChat = {
                            if (isTestingModel) return@OnboardingModelStep
                            val id = providerId
                            val provider = currentProvider
                            val model = selectedModel.ifBlank {
                                ModelRecommendations
                                    .preferred(id.orEmpty(), provider?.models.orEmpty())
                                    .orEmpty()
                            }
                            if (id != null && provider != null && model.isNotBlank()) {
                                val reqGen = ++requestGeneration
                                isTestingModel = true
                                modelError = null
                                viewModel.testOnboardingModel(provider, model) { ok, message ->
                                    if (reqGen != requestGeneration || step != OnboardingStep.MODEL) {
                                        return@testOnboardingModel
                                    }
                                    isTestingModel = false
                                    if (ok) {
                                        viewModel.selectModel(id, model)
                                        finishWizard()
                                    } else {
                                        modelError = message
                                    }
                                }
                            }
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun WizardHeader(
    step: OnboardingStep,
    onBack: () -> Unit,
    onSkip: () -> Unit
) {
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 8.dp, end = 8.dp, top = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (step != OnboardingStep.PROVIDER) {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = RunnerIcons.ArrowBack,
                        contentDescription = "Назад",
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(20.dp)
                    )
                }
            } else {
                Spacer(modifier = Modifier.width(48.dp))
            }
            Text(
                text = "Runner IDE",
                fontFamily = GoogleSansDisplay,
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = TypeScale.title,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.weight(1f))
            TextButton(onClick = onSkip) {
                Text(
                    text = "Пропустить",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = TypeScale.label
                )
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            OnboardingStep.entries.forEach { item ->
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(3.dp)
                        .clip(CircleShape)
                        .background(
                            if (item.index <= step.index) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
                            }
                        )
                )
            }
        }
    }
}
