package com.yubrae.app.ui.components

import android.Manifest
import android.app.Activity
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.view.inputmethod.InputMethodManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.SettingsVoice
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.yubrae.app.capture.DeviceRomProfile
import com.yubrae.app.capture.InAppAudioRecorder
import com.yubrae.app.capture.SpeechEngineCandidate
import com.yubrae.app.capture.SpeechEngineInfo
import com.yubrae.app.capture.SpeechErrorDiagnosis
import com.yubrae.app.capture.SpeechErrorKind
import com.yubrae.app.capture.SpeechInputHelper
import com.yubrae.app.core.contract.ParsedBillDraft
import com.yubrae.app.core.model.CurrencyCatalog
import com.yubrae.app.core.model.MoneyAmount
import com.yubrae.app.data.db.AccountEntity
import com.yubrae.app.data.db.CategoryEntity
import com.yubrae.app.data.db.LedgerEntity
import com.yubrae.app.data.db.TransactionType
import com.yubrae.app.ui.theme.KairoTheme
import com.yubrae.app.ui.theme.tabular
import com.yubrae.app.ui.viewmodel.smartInputError
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class VoiceCaptureMode {
    SYSTEM_ASR,
    AI_AUDIO,
    TRANSCRIBING
}

private sealed interface SpeechAttemptTarget {
    val engineInfo: SpeechEngineInfo

    data class ServiceCandidate(val candidate: SpeechEngineCandidate) : SpeechAttemptTarget {
        override val engineInfo: SpeechEngineInfo = candidate.toEngineInfo()
    }

    data object OnDevice : SpeechAttemptTarget {
        override val engineInfo: SpeechEngineInfo = SpeechEngineInfo(
            packageName = "android.speech.ondevice",
            label = "设备端离线语音"
        )
    }
}

private data class IndexedDraft(
    val uid: Long,
    val draft: ParsedBillDraft
)

private val SMART_INPUT_SAMPLES = listOf(
    "午饭 35 微信",
    "打车 18 支付宝",
    "USD 15 订阅 信用卡"
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SmartInputSheet(
    accounts: List<AccountEntity>,
    categories: List<CategoryEntity>,
    ledgers: List<LedgerEntity>,
    activeLedgerId: Long,
    baseCurrency: String,
    llmEnabled: Boolean,
    initialImagePath: String? = null,
    initialImageDrafts: List<ParsedBillDraft> = emptyList(),
    onParseText: suspend (String) -> List<ParsedBillDraft>,
    onParseImage: suspend (String) -> Result<List<ParsedBillDraft>>,
    onSaveDrafts: (List<ParsedBillDraft>, ledgerId: Long, attachmentPath: String?) -> Unit,
    onDismiss: () -> Unit,
    isVoiceAiFallbackReady: Boolean = false,
    onTranscribeVoiceAudio: suspend (ByteArray) -> Result<String> = {
        Result.failure(IllegalStateException("未配置 AI 语音转写能力"))
    }
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val isGlass = KairoTheme.semantic.isLiquidGlass
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    val hasInitialImage = !initialImagePath.isNullOrBlank() || initialImageDrafts.isNotEmpty()
    var selectedTab by remember(initialImagePath, initialImageDrafts) {
        mutableIntStateOf(if (hasInitialImage) 1 else 0)
    }

    val selectableLedgers = remember(ledgers) {
        ledgers.filter { !it.archived }.sortedWith(compareBy({ it.sortOrder }, { it.id }))
    }
    val fallbackLedgerId = remember(ledgers, selectableLedgers) {
        selectableLedgers.firstOrNull()?.id ?: ledgers.firstOrNull()?.id ?: 0L
    }
    var selectedLedgerId by remember(activeLedgerId) {
        val resolved = activeLedgerId.takeIf { id ->
            id > 0L && selectableLedgers.any { it.id == id }
        } ?: fallbackLedgerId
        mutableLongStateOf(resolved)
    }
    LaunchedEffect(selectableLedgers, activeLedgerId) {
        val valid = selectedLedgerId > 0L && selectableLedgers.any { it.id == selectedLedgerId }
        if (!valid && fallbackLedgerId > 0L) {
            selectedLedgerId = fallbackLedgerId
        }
    }

    // Tab 0 状态：一句话 / 语音速记
    var inputText by remember { mutableStateOf("") }
    var isParsingText by remember { mutableStateOf(false) }
    var textParseError by remember { mutableStateOf<String?>(null) }
    var nextDraftUid by remember { mutableLongStateOf(1L) }
    var textDrafts by remember { mutableStateOf<List<IndexedDraft>>(emptyList()) }
    val inputFocusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val hostView = LocalView.current
    DisposableEffect(Unit) {
        onDispose {
            focusManager.clearFocus(force = true)
            keyboardController?.hide()
            runCatching {
                hostView.clearFocus()
                val imm = hostView.context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                imm?.hideSoftInputFromWindow(hostView.windowToken, 0)
            }
        }
    }
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    val latestIsVoiceAiFallbackReady by rememberUpdatedState(isVoiceAiFallbackReady)
    val latestTranscribeVoiceAudio by rememberUpdatedState(onTranscribeVoiceAudio)
    val latestLlmEnabled by rememberUpdatedState(llmEnabled)

    // 语音识别 / AI 录音状态机
    val isXiaomiRom = remember { DeviceRomProfile.detectCurrent().isXiaomiFamily }
    var activeSpeechRecognizer by remember { mutableStateOf<SpeechRecognizer?>(null) }
    var activeAudioRecorder by remember { mutableStateOf<InAppAudioRecorder?>(null) }
    var activeTranscriptionJob by remember { mutableStateOf<Job?>(null) }
    var voiceSessionGen by remember { mutableIntStateOf(0) }
    var asrAttemptGen by remember { mutableIntStateOf(0) }
    var recorderSessionGen by remember { mutableIntStateOf(0) }
    var transcriptionHandledRecId by remember { mutableIntStateOf(0) }

    var isListeningDialogVisible by remember { mutableStateOf(false) }
    var voiceCaptureMode by remember { mutableStateOf(VoiceCaptureMode.SYSTEM_ASR) }
    var isFinishingSpeech by remember { mutableStateOf(false) }
    var userClickedFinishAsr by remember { mutableStateOf(false) }
    var listeningRmsDb by remember { mutableFloatStateOf(0f) }
    var listeningPartialText by remember { mutableStateOf("") }
    var aiElapsedMillis by remember { mutableLongStateOf(0L) }
    var activeSpeechEngine by remember { mutableStateOf<SpeechEngineInfo?>(null) }
    var lastFailedEngineForSettings by remember { mutableStateOf<SpeechEngineInfo?>(null) }
    var activeAiTriedEngines by remember { mutableStateOf<List<SpeechEngineInfo>>(emptyList()) }
    var activeAiLastAsrError by remember { mutableIntStateOf(SpeechRecognizer.ERROR_CLIENT) }
    var speechDiagnosis by remember { mutableStateOf<SpeechErrorDiagnosis?>(null) }
    var canReRequestMicPermission by remember { mutableStateOf(false) }
    var showKeyboardVoiceHint by remember { mutableStateOf(false) }
    var pendingKeyboardFocusSeq by remember { mutableIntStateOf(0) }

    // Tab 1 状态：小票拍照 / 选图识别（支持单笔小票与多笔账单流水截图）
    var currentImagePath by remember(initialImagePath) { mutableStateOf(initialImagePath) }
    var isParsingImage by remember { mutableStateOf(false) }
    var imageParseError by remember { mutableStateOf<String?>(null) }
    var imageParseGen by remember { mutableIntStateOf(0) }
    var imageDrafts by remember { mutableStateOf<List<IndexedDraft>>(emptyList()) }
    var zoomImagePath by remember { mutableStateOf<String?>(null) }

    var currencyPickerTargetUid by remember { mutableStateOf<Long?>(null) }

    val runImageAnalysis: (String) -> Unit = { path ->
        val reqGen = ++imageParseGen
        if (currentImagePath != path) {
            imageDrafts = emptyList()
        }
        currentImagePath = path
        isParsingImage = true
        imageParseError = null
        coroutineScope.launch {
            val res = runCatching { onParseImage(path) }.getOrElse { Result.failure(it) }
            if (reqGen != imageParseGen) return@launch
            isParsingImage = false
            res.onSuccess { drafts ->
                if (drafts.isNotEmpty()) {
                    imageParseGen++
                    imageDrafts = drafts.map { draft ->
                        IndexedDraft(uid = nextDraftUid++, draft = draft)
                    }
                } else {
                    imageDrafts = emptyList()
                    imageParseError = if (llmEnabled) {
                        "未识别出有效账单，可重试或手动建单"
                    } else {
                        "未启用 AI 识图，可直接「手动建单」"
                    }
                }
            }.onFailure { err ->
                imageParseError = "识图失败：${err.message ?: "请检查网络与 AI 配置"}"
            }
        }
    }

    LaunchedEffect(initialImagePath, initialImageDrafts) {
        if (initialImageDrafts.isNotEmpty()) {
            selectedTab = 1
            imageParseGen++
            currentImagePath = initialImagePath
            isParsingImage = false
            imageParseError = null
            imageDrafts = initialImageDrafts.map { draft ->
                IndexedDraft(uid = nextDraftUid++, draft = draft)
            }
        } else if (!initialImagePath.isNullOrBlank()) {
            selectedTab = 1
            runImageAnalysis(initialImagePath)
        }
    }

    LaunchedEffect(pendingKeyboardFocusSeq) {
        if (pendingKeyboardFocusSeq > 0) {
            delay(80L)
            runCatching { inputFocusRequester.requestFocus() }
            keyboardController?.show()
        }
    }

    val appendRecognizedSpeech: (String) -> Unit = { raw ->
        val spoken = raw.trim()
        if (spoken.isNotEmpty()) {
            inputText = if (inputText.isBlank()) spoken else "${inputText.trim()}，$spoken"
            textParseError = null
            speechDiagnosis = null
            canReRequestMicPermission = false
            showKeyboardVoiceHint = false
        }
    }

    val destroySpeechRecognizerOnly: (Boolean) -> Unit = { cancelActive ->
        asrAttemptGen++
        val recognizer = activeSpeechRecognizer
        activeSpeechRecognizer = null
        isFinishingSpeech = false
        userClickedFinishAsr = false
        listeningRmsDb = 0f
        if (recognizer != null) {
            runCatching {
                if (cancelActive) recognizer.cancel()
            }
            runCatching { recognizer.destroy() }
        }
    }

    val releaseAudioRecorderOnly: () -> Unit = {
        recorderSessionGen++
        val recorder = activeAudioRecorder
        activeAudioRecorder = null
        aiElapsedMillis = 0L
        listeningRmsDb = 0f
        if (recorder != null) {
            runCatching { recorder.cancel() }
        }
    }

    val cleanupAllVoiceResources: (Boolean) -> Unit = { cancelActive ->
        voiceSessionGen++
        activeTranscriptionJob?.cancel()
        activeTranscriptionJob = null
        destroySpeechRecognizerOnly(cancelActive)
        releaseAudioRecorderOnly()
        isListeningDialogVisible = false
        voiceCaptureMode = VoiceCaptureMode.SYSTEM_ASR
    }

    val switchToKeyboardVoice: () -> Unit = {
        cleanupAllVoiceResources(true)
        speechDiagnosis = null
        canReRequestMicPermission = false
        textParseError = null
        showKeyboardVoiceHint = true
        if (selectedTab != 0) {
            selectedTab = 0
        }
        pendingKeyboardFocusSeq++
    }

    DisposableEffect(selectedTab) {
        onDispose {
            cleanupAllVoiceResources(true)
        }
    }

    val speechLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val engine = SpeechInputHelper.resolveActiveSpeechEngine(context)
        activeSpeechEngine = engine
        lastFailedEngineForSettings = engine
        if (result.resultCode == Activity.RESULT_OK) {
            val spoken = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
                ?.trim()
            if (!spoken.isNullOrEmpty()) {
                appendRecognizedSpeech(spoken)
            } else {
                canReRequestMicPermission = false
                speechDiagnosis = SpeechInputHelper.diagnoseActivityResultError(
                    resultCode = RecognizerIntent.RESULT_NO_MATCH,
                    engine = engine,
                    isXiaomiRom = isXiaomiRom
                )
            }
        } else {
            canReRequestMicPermission = false
            speechDiagnosis = SpeechInputHelper.diagnoseActivityResultError(
                resultCode = result.resultCode,
                engine = engine,
                isXiaomiRom = isXiaomiRom
            )
        }
    }

    val launchSystemSpeechDialog: () -> Unit = {
        cleanupAllVoiceResources(true)
        val engine = SpeechInputHelper.resolveActiveSpeechEngine(context)
        activeSpeechEngine = engine
        lastFailedEngineForSettings = engine
        speechDiagnosis = null
        canReRequestMicPermission = false
        showKeyboardVoiceHint = false
        val intent = SpeechInputHelper.buildRecognitionIntent(callingPackage = context.packageName)
        runCatching {
            speechLauncher.launch(intent)
        }.onFailure {
            speechDiagnosis = SpeechInputHelper.diagnoseSpeechRecognizerError(
                errorCode = SpeechRecognizer.ERROR_CLIENT,
                engine = engine,
                isXiaomiRom = isXiaomiRom
            ).copy(
                title = "未找到可用的系统语音服务",
                message = "当前设备未检测到可用的系统语音识别弹窗或服务，推荐直接改用键盘语音输入。",
                showVoiceSettingsAction = true,
                showSystemDialogFallback = false
            )
        }
    }

    val beginAiTranscription: (ByteArray, Int, List<SpeechEngineInfo>, Int) -> Unit =
        { wavBytes, sessionId, triedEngines, lastAsrErrorCode ->
            if (sessionId == voiceSessionGen) {
                if (wavBytes.isEmpty()) {
                    cleanupAllVoiceResources(false)
                    speechDiagnosis = SpeechErrorDiagnosis(
                        kind = SpeechErrorKind.NO_SPEECH_OR_TIMEOUT,
                        title = "未采集到有效语音",
                        message = "本次录音时长过短或未采集到声音，请靠近麦克风重试或改用键盘语音。",
                        guideSteps = listOf(
                            "1. 点击「改用键盘语音」，使用系统输入法麦克风快速输入",
                            "2. 或重新点击「语音输入」并在说出账单后点击「说完了」"
                        )
                    )
                } else {
                    voiceCaptureMode = VoiceCaptureMode.TRANSCRIBING
                    activeSpeechEngine = null
                    activeTranscriptionJob?.cancel()
                    activeTranscriptionJob = coroutineScope.launch {
                        val res = runCatching { latestTranscribeVoiceAudio(wavBytes) }
                            .getOrElse { Result.failure(it) }
                        if (sessionId != voiceSessionGen) return@launch
                        activeTranscriptionJob = null
                        res.onSuccess { rawText ->
                            val spoken = rawText.trim()
                            cleanupAllVoiceResources(false)
                            if (spoken.isNotEmpty()) {
                                appendRecognizedSpeech(spoken)
                            } else {
                                speechDiagnosis = SpeechErrorDiagnosis(
                                    kind = SpeechErrorKind.NO_SPEECH_OR_TIMEOUT,
                                    title = "AI 未识别出有效文字",
                                    message = "本次语音转写结果为空，请靠近麦克风清晰说出金额与用途，或直接改用键盘语音。",
                                    guideSteps = listOf(
                                        "1. 试试说：「午饭花了35元，打车18元」",
                                        "2. 也可以点击下方「改用键盘语音」使用输入法语音输入"
                                    )
                                )
                            }
                        }.onFailure { err ->
                            cleanupAllVoiceResources(false)
                            val detail = err.message?.trim()?.takeIf { it.isNotEmpty() }
                                ?: "AI 语音转写服务暂不可用"
                            val baseDiagnosis = SpeechInputHelper.diagnoseAllEnginesFailed(
                                lastErrorCode = lastAsrErrorCode,
                                triedEngines = triedEngines,
                                isXiaomiRom = isXiaomiRom,
                                llmEnabled = latestLlmEnabled
                            )
                            textParseError = null
                            speechDiagnosis = SpeechErrorDiagnosis(
                                kind = SpeechErrorKind.NETWORK_OR_UNAVAILABLE,
                                title = "AI 语音转写失败",
                                message = detail,
                                guideSteps = listOf(
                                    "1. 推荐直接点击「改用键盘语音」，使用系统输入法自带麦克风听写",
                                    "2. 如需继续使用 AI 语音速记，请检查网络及「我的 → AI 大模型」中的模型是否支持音频/多模态输入"
                                ),
                                showAppPermissionAction = false,
                                showEngineSettingsAction = baseDiagnosis.showEngineSettingsAction,
                                showVoiceSettingsAction = baseDiagnosis.showVoiceSettingsAction,
                                showSystemDialogFallback = false
                            )
                        }
                    }
                }
            }
        }

    val startAiAudioCapture: (Int, List<SpeechEngineInfo>, Int) -> Unit =
        { sessionId, triedEngines, lastAsrErrorCode ->
            if (sessionId == voiceSessionGen) {
                destroySpeechRecognizerOnly(true)
                releaseAudioRecorderOnly()
                activeSpeechEngine = null
                activeAiTriedEngines = triedEngines
                activeAiLastAsrError = lastAsrErrorCode
                lastFailedEngineForSettings = triedEngines
                    .firstOrNull { it.packageName.isNotBlank() && it.packageName != "android.speech.ondevice" }
                    ?: triedEngines.firstOrNull()
                voiceCaptureMode = VoiceCaptureMode.AI_AUDIO
                aiElapsedMillis = 0L
                listeningRmsDb = -2f
                listeningPartialText = ""
                isListeningDialogVisible = true

                val recId = ++recorderSessionGen
                val recorder = InAppAudioRecorder(maxDurationMillis = 60_000L)
                activeAudioRecorder = recorder
                var syncErrorMessage: String? = null

                val started = runCatching {
                    recorder.start(
                        onRmsDb = { rmsDb ->
                            mainHandler.post {
                                if (sessionId == voiceSessionGen &&
                                    recId == recorderSessionGen &&
                                    voiceCaptureMode == VoiceCaptureMode.AI_AUDIO
                                ) {
                                    listeningRmsDb = if (rmsDb.isFinite()) rmsDb else 0f
                                }
                            }
                        },
                        onElapsedMillis = { elapsed ->
                            mainHandler.post {
                                if (sessionId == voiceSessionGen &&
                                    recId == recorderSessionGen &&
                                    voiceCaptureMode == VoiceCaptureMode.AI_AUDIO
                                ) {
                                    aiElapsedMillis = elapsed
                                }
                            }
                        },
                        onAutoStopped = { wavBytes ->
                            mainHandler.post {
                                if (sessionId != voiceSessionGen || recId != recorderSessionGen) return@post
                                if (transcriptionHandledRecId == recId) return@post
                                transcriptionHandledRecId = recId
                                activeAudioRecorder = null
                                beginAiTranscription(wavBytes, sessionId, triedEngines, lastAsrErrorCode)
                            }
                        },
                        onError = { msg ->
                            syncErrorMessage = msg
                            mainHandler.post {
                                if (sessionId != voiceSessionGen || recId != recorderSessionGen) return@post
                                if (transcriptionHandledRecId == recId) return@post
                                cleanupAllVoiceResources(true)
                                textParseError = "应用内录音异常：$msg"
                                speechDiagnosis = SpeechInputHelper.diagnoseAllEnginesFailed(
                                    lastErrorCode = lastAsrErrorCode,
                                    triedEngines = triedEngines,
                                    isXiaomiRom = isXiaomiRom,
                                    llmEnabled = latestLlmEnabled
                                )
                            }
                        }
                    )
                }.onFailure { err ->
                    syncErrorMessage = err.message
                }.getOrDefault(false)

                if (!started) {
                    activeAudioRecorder = null
                    runCatching { recorder.cancel() }
                    cleanupAllVoiceResources(false)
                    textParseError = syncErrorMessage?.trim()?.takeIf { it.isNotEmpty() }
                        ?.let { "无法启动应用内录音：$it" }
                    speechDiagnosis = SpeechInputHelper.diagnoseAllEnginesFailed(
                        lastErrorCode = lastAsrErrorCode,
                        triedEngines = triedEngines,
                        isXiaomiRom = isXiaomiRom,
                        llmEnabled = latestLlmEnabled
                    )
                }
            }
        }

    fun handleAllAsrEnginesExhausted(
        sessionId: Int,
        triedEngines: List<SpeechEngineInfo>,
        lastErrorCode: Int
    ) {
        if (sessionId == voiceSessionGen) {
            lastFailedEngineForSettings = triedEngines
                .firstOrNull { it.packageName.isNotBlank() && it.packageName != "android.speech.ondevice" }
                ?: triedEngines.firstOrNull()
            if (latestIsVoiceAiFallbackReady) {
                startAiAudioCapture(sessionId, triedEngines, lastErrorCode)
            } else {
                cleanupAllVoiceResources(false)
                activeSpeechEngine = triedEngines.singleOrNull()
                speechDiagnosis = SpeechInputHelper.diagnoseAllEnginesFailed(
                    lastErrorCode = lastErrorCode,
                    triedEngines = triedEngines,
                    isXiaomiRom = isXiaomiRom,
                    llmEnabled = latestLlmEnabled
                )
            }
        }
    }

    fun startAsrCandidate(
        sessionId: Int,
        targets: List<SpeechAttemptTarget>,
        index: Int,
        triedEngines: MutableList<SpeechEngineInfo>,
        lastErrorCode: Int
    ) {
        if (sessionId != voiceSessionGen) return
        if (index >= targets.size) {
            handleAllAsrEnginesExhausted(sessionId, triedEngines.toList(), lastErrorCode)
            return
        }

        val target = targets[index]
        val engineInfo = target.engineInfo
        destroySpeechRecognizerOnly(true)
        activeSpeechEngine = engineInfo
        listeningPartialText = ""
        listeningRmsDb = 0f
        isFinishingSpeech = false
        userClickedFinishAsr = false

        val attemptId = ++asrAttemptGen
        val createRes = runCatching {
            val recognizer = when (target) {
                is SpeechAttemptTarget.ServiceCandidate ->
                    SpeechInputHelper.createSpeechRecognizerForCandidate(context, target.candidate)
                SpeechAttemptTarget.OnDevice ->
                    SpeechInputHelper.createOnDeviceRecognizer(context)
                        ?: throw IllegalStateException("设备端离线语音识别不可用")
            }
            recognizer.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {}

                override fun onBeginningOfSpeech() {}

                override fun onRmsChanged(rmsdB: Float) {
                    if (sessionId == voiceSessionGen && attemptId == asrAttemptGen) {
                        listeningRmsDb = if (rmsdB.isFinite()) rmsdB else 0f
                    }
                }

                override fun onBufferReceived(buffer: ByteArray?) {}

                override fun onEndOfSpeech() {
                    if (sessionId == voiceSessionGen && attemptId == asrAttemptGen) {
                        isFinishingSpeech = true
                    }
                }

                override fun onError(error: Int) {
                    if (sessionId != voiceSessionGen || attemptId != asrAttemptGen) return
                    val partialFallback = listeningPartialText.trim()
                    val shouldRescuePartial = isFinishingSpeech &&
                        partialFallback.isNotEmpty() &&
                        (error == SpeechRecognizer.ERROR_NO_MATCH ||
                            error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT)
                    val shouldFailover = !userClickedFinishAsr &&
                        partialFallback.isEmpty() &&
                        SpeechInputHelper.isRetryableEngineBindingError(error)

                    if (shouldRescuePartial) {
                        cleanupAllVoiceResources(false)
                        appendRecognizedSpeech(partialFallback)
                    } else if (shouldFailover) {
                        destroySpeechRecognizerOnly(false)
                        if (triedEngines.none { it == engineInfo }) {
                            triedEngines.add(engineInfo)
                        }
                        startAsrCandidate(sessionId, targets, index + 1, triedEngines, error)
                    } else {
                        cleanupAllVoiceResources(false)
                        lastFailedEngineForSettings = engineInfo
                        activeSpeechEngine = engineInfo
                        speechDiagnosis = SpeechInputHelper.diagnoseSpeechRecognizerError(
                            errorCode = error,
                            engine = engineInfo,
                            isXiaomiRom = isXiaomiRom
                        )
                    }
                }

                override fun onResults(results: Bundle?) {
                    if (sessionId != voiceSessionGen || attemptId != asrAttemptGen) return
                    val spoken = results
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        ?.trim()
                        ?.takeIf { it.isNotEmpty() }
                        ?: listeningPartialText.trim()
                    cleanupAllVoiceResources(false)
                    if (spoken.isNotEmpty()) {
                        appendRecognizedSpeech(spoken)
                    } else {
                        lastFailedEngineForSettings = engineInfo
                        activeSpeechEngine = engineInfo
                        speechDiagnosis = SpeechInputHelper.diagnoseSpeechRecognizerError(
                            errorCode = SpeechRecognizer.ERROR_NO_MATCH,
                            engine = engineInfo,
                            isXiaomiRom = isXiaomiRom
                        )
                    }
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    if (sessionId != voiceSessionGen || attemptId != asrAttemptGen) return
                    val partial = partialResults
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        ?.trim()
                    if (!partial.isNullOrEmpty()) {
                        listeningPartialText = partial
                    }
                }

                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
            activeSpeechRecognizer = recognizer
            recognizer.startListening(
                SpeechInputHelper.buildRecognitionIntent(
                    callingPackage = context.packageName,
                    partialResults = true
                )
            )
        }
        createRes.onFailure {
            if (sessionId != voiceSessionGen || attemptId != asrAttemptGen) return@onFailure
            destroySpeechRecognizerOnly(true)
            if (triedEngines.none { it == engineInfo }) {
                triedEngines.add(engineInfo)
            }
            startAsrCandidate(
                sessionId = sessionId,
                targets = targets,
                index = index + 1,
                triedEngines = triedEngines,
                lastErrorCode = SpeechRecognizer.ERROR_CLIENT
            )
        }
    }

    val startInAppSpeechRecognition: () -> Unit = {
        cleanupAllVoiceResources(true)
        speechDiagnosis = null
        canReRequestMicPermission = false
        showKeyboardVoiceHint = false
        textParseError = null

        val sessionId = ++voiceSessionGen
        val candidates = SpeechInputHelper.resolveSpeechEngineCandidates(context, isXiaomiRom)
        val targets = buildList {
            candidates.forEach { add(SpeechAttemptTarget.ServiceCandidate(it)) }
            if (SpeechInputHelper.isOnDeviceSpeechAvailable(context)) {
                add(SpeechAttemptTarget.OnDevice)
            }
        }

        if (targets.isEmpty()) {
            handleAllAsrEnginesExhausted(
                sessionId = sessionId,
                triedEngines = emptyList(),
                lastErrorCode = SpeechRecognizer.ERROR_CLIENT
            )
        } else {
            voiceCaptureMode = VoiceCaptureMode.SYSTEM_ASR
            listeningPartialText = ""
            listeningRmsDb = 0f
            isFinishingSpeech = false
            userClickedFinishAsr = false
            isListeningDialogVisible = true
            startAsrCandidate(
                sessionId = sessionId,
                targets = targets,
                index = 0,
                triedEngines = mutableListOf(),
                lastErrorCode = SpeechRecognizer.ERROR_CLIENT
            )
        }
    }

    val recordAudioPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            canReRequestMicPermission = false
            speechDiagnosis = null
            startInAppSpeechRecognition()
        } else {
            val engine = SpeechInputHelper.resolveActiveSpeechEngine(context)
            activeSpeechEngine = engine
            lastFailedEngineForSettings = engine
            canReRequestMicPermission = true
            speechDiagnosis = SpeechErrorDiagnosis(
                kind = SpeechErrorKind.PERMISSION_DENIED,
                title = "需要麦克风录音权限",
                message = "未获得录音权限，无法启动应用内语音记账。你可以重新授权或直接改用键盘语音输入。",
                guideSteps = listOf(
                    "1. 点击下方「重新申请」，在系统权限弹窗中选择「仅在使用中允许」",
                    "2. 若系统已勾选不再询问，可点击「前往应用权限设置」开启权限，或点击「改用键盘语音」"
                ),
                showAppPermissionAction = true,
                showEngineSettingsAction = false,
                showVoiceSettingsAction = false,
                showSystemDialogFallback = false
            )
        }
    }

    val onVoiceInputClick: () -> Unit = {
        textParseError = null
        showKeyboardVoiceHint = false
        if (SpeechInputHelper.hasRecordAudioPermission(context)) {
            startInAppSpeechRecognition()
        } else {
            recordAudioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    val handlePickedReceiptUri: (Uri?) -> Unit = { uri ->
        if (uri != null) {
            coroutineScope.launch {
                val saved = ReceiptImageUtils.savePickedImageToReceipts(context, uri)
                if (saved != null) {
                    runImageAnalysis(saved)
                } else {
                    imageParseError = "读取所选图片失败，请重试"
                }
            }
        }
    }

    val pickReceiptLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
        onResult = handlePickedReceiptUri
    )

    val fallbackImageLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent(),
        onResult = handlePickedReceiptUri
    )

    val takePictureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicturePreview()
    ) { bitmap ->
        if (bitmap != null) {
            coroutineScope.launch {
                val saved = ReceiptImageUtils.saveBitmapToReceipts(context, bitmap)
                if (saved != null) {
                    runImageAnalysis(saved)
                } else {
                    imageParseError = "保存拍照图片失败，请重试"
                }
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = {
            cleanupAllVoiceResources(true)
            onDismiss()
        },
        sheetState = sheetState,
        dragHandle = null,
        shape = YubraeSheetShape,
        containerColor = KairoTheme.sheetContainerColor,
        contentColor = MaterialTheme.colorScheme.onSurface,
        tonalElevation = if (isGlass) 0.dp else BottomSheetDefaults.Elevation
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
        ) {
            // 顶部标题栏
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "AI / 语音速记",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (llmEnabled) {
                        GlassAdaptivePill(
                            selected = true,
                            accentTint = MaterialTheme.colorScheme.primary,
                            fallbackColor = MaterialTheme.colorScheme.primaryContainer
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.AutoAwesome,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.size(12.dp)
                                )
                                Text(
                                    text = "AI",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }
                }
                IconButton(
                    onClick = {
                        cleanupAllVoiceResources(true)
                        onDismiss()
                    }
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = "关闭")
                }
            }

            // Tab 切换
            TabRow(
                selectedTabIndex = selectedTab,
                containerColor = kairoTabContainerColor(),
                divider = { KairoTabDivider() }
            ) {
                Tab(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    text = {
                        Text(
                            text = "一句话 / 语音速记",
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                )
                Tab(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    text = {
                        Text(
                            text = "小票拍照 / 选图识别",
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                )
            }

            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // 多账本入账选择
                if (selectableLedgers.size > 1) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "账本",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false
                        )
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(selectableLedgers, key = { it.id }) { ledger ->
                                val selected = ledger.id == selectedLedgerId
                                FilterChip(
                                    selected = selected,
                                    onClick = { selectedLedgerId = ledger.id },
                                    colors = kairoFilterChipColors(),
                                    border = kairoFilterChipBorder(selected = selected),
                                    leadingIcon = {
                                        Icon(
                                            imageVector = KairoIcons.ledgerIcon(ledger.icon),
                                            contentDescription = null,
                                            tint = Color(ledger.colorHex),
                                            modifier = Modifier.size(14.dp)
                                        )
                                    },
                                    label = {
                                        Text(
                                            text = ledger.name,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                )
                            }
                        }
                    }
                }

                if (selectedTab == 0) {
                    // Tab 0: 一句话 / 语音速记
                    OutlinedTextField(
                        value = inputText,
                        onValueChange = {
                            inputText = it
                            textParseError = null
                        },
                        placeholder = { Text("如：午饭35、打车18") },
                        minLines = 3,
                        maxLines = 5,
                        shape = RoundedCornerShape(14.dp),
                        colors = kairoOutlinedTextFieldColors(),
                        trailingIcon = {
                            if (inputText.isNotEmpty()) {
                                IconButton(onClick = { inputText = "" }) {
                                    Icon(Icons.Rounded.Close, contentDescription = "清空")
                                }
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(inputFocusRequester)
                    )

                    if (showKeyboardVoiceHint) {
                        GlassAdaptiveSurface(
                            shape = RoundedCornerShape(12.dp),
                            tintColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.50f),
                            fallbackColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                            fallbackBorder = BorderStroke(
                                width = 0.6.dp,
                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Keyboard,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "已定位到输入框，请点击键盘工具栏的「麦克风」图标进行语音输入",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(
                                    onClick = { showKeyboardVoiceHint = false },
                                    modifier = Modifier.size(22.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = "关闭提示",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            }
                        }
                    }

                    if (textDrafts.isEmpty()) {
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            items(SMART_INPUT_SAMPLES, key = { it }) { sample ->
                                GlassAdaptivePill(
                                    selected = false,
                                    fallbackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    onClick = {
                                        inputText = sample
                                        textParseError = null
                                    }
                                ) {
                                    Text(
                                        text = sample,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                    )
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = onVoiceInputClick,
                            shape = RoundedCornerShape(14.dp),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
                        ) {
                            Icon(Icons.Rounded.Mic, null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "语音输入",
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Button(
                            onClick = {
                                val trimmed = inputText.trim()
                                if (trimmed.isEmpty()) {
                                    textParseError = "请先输入或语音录入口语账单内容"
                                    return@Button
                                }
                                showKeyboardVoiceHint = false
                                isParsingText = true
                                textParseError = null
                                coroutineScope.launch {
                                    val parsed = runCatching { onParseText(trimmed) }
                                        .onFailure { err ->
                                            textParseError = "解析异常：${err.message ?: "未知错误"}"
                                        }
                                        .getOrDefault(emptyList())
                                    isParsingText = false
                                    if (parsed.isEmpty() && textParseError == null) {
                                        textParseError = "未识别出有效金额，请补充金额（如：午饭 25）"
                                    } else if (parsed.isNotEmpty()) {
                                        var uid = nextDraftUid
                                        textDrafts = parsed.map { item ->
                                            IndexedDraft(uid++, item)
                                        }
                                        nextDraftUid = uid
                                    }
                                }
                            },
                            enabled = !isParsingText,
                            shape = RoundedCornerShape(14.dp),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            if (isParsingText) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                            } else {
                                Icon(Icons.Rounded.AutoAwesome, null, modifier = Modifier.size(18.dp))
                            }
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (isParsingText) "正在解析..." else "智能解析",
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    speechDiagnosis?.let { diagnosis ->
                        SpeechDiagnosisCard(
                            diagnosis = diagnosis,
                            engine = activeSpeechEngine,
                            showRequestPermission = canReRequestMicPermission &&
                                !SpeechInputHelper.hasRecordAudioPermission(context),
                            onDismiss = {
                                speechDiagnosis = null
                                canReRequestMicPermission = false
                            },
                            onSwitchToKeyboardVoice = switchToKeyboardVoice,
                            onRequestPermission = {
                                recordAudioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            },
                            onOpenAppPermission = {
                                SpeechInputHelper.openAppPermissionSettings(context)
                            },
                            onOpenEngineSettings = {
                                SpeechInputHelper.openSpeechEngineAppDetails(
                                    context = context,
                                    packageName = lastFailedEngineForSettings?.packageName
                                        ?: activeSpeechEngine?.packageName
                                )
                            },
                            onOpenVoiceSettings = {
                                SpeechInputHelper.openVoiceInputSettings(context)
                            },
                            onFallbackSystemDialog = launchSystemSpeechDialog
                        )
                    }

                    textParseError?.let { err ->
                        GlassAdaptiveSurface(
                            shape = RoundedCornerShape(12.dp),
                            tintColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.68f),
                            fallbackColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = err,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }

                    if (textDrafts.isNotEmpty()) {
                        CompactHairlineDivider(startIndent = 0.dp)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "已识别 ${textDrafts.size} 笔",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            TextButton(onClick = { textDrafts = emptyList() }) {
                                Text("清空草稿")
                            }
                        }

                        textDrafts.forEachIndexed { idx, item ->
                            key(item.uid) {
                                DraftEditorCard(
                                    draftKey = item.uid,
                                    indexLabel = "#${idx + 1}",
                                    draft = item.draft,
                                    accounts = accounts,
                                    categories = categories,
                                    baseCurrency = baseCurrency,
                                    onUpdate = { updated ->
                                        textDrafts = textDrafts.map { existing ->
                                            if (existing.uid == item.uid) existing.copy(draft = updated) else existing
                                        }
                                    },
                                    onPickCurrency = { currencyPickerTargetUid = item.uid },
                                    onRemove = {
                                        textDrafts = textDrafts.filterNot { it.uid == item.uid }
                                    }
                                )
                            }
                        }
                    }
                } else {
                    // Tab 1: 小票拍照 / 选图识别
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                runCatching {
                                    takePictureLauncher.launch(null)
                                }.onFailure {
                                    imageParseError = "无法启动系统相机，请尝试「相册选图」"
                                }
                            },
                            shape = RoundedCornerShape(14.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.CameraAlt, null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "拍照识图",
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Button(
                            onClick = {
                                runCatching {
                                    pickReceiptLauncher.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                }.onFailure {
                                    runCatching {
                                        fallbackImageLauncher.launch("image/*")
                                    }.onFailure {
                                        imageParseError = "无法打开系统相册，请检查存储或相册权限后重试"
                                    }
                                }
                            },
                            shape = RoundedCornerShape(14.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.PhotoLibrary, null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "相册选图",
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    currentImagePath?.let { path ->
                        YimuCard(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            cornerRadius = 16.dp
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                ReceiptThumbnailImage(
                                    path = path,
                                    modifier = Modifier
                                        .size(64.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable { zoomImagePath = path }
                                )
                                FlowRow(
                                    modifier = Modifier.weight(1f),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = { runImageAnalysis(path) },
                                        enabled = !isParsingImage,
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                        modifier = Modifier.height(34.dp)
                                    ) {
                                        if (isParsingImage) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(14.dp),
                                                strokeWidth = 2.dp
                                            )
                                        } else {
                                            Icon(Icons.Rounded.AutoAwesome, null, modifier = Modifier.size(15.dp))
                                        }
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(
                                            text = if (isParsingImage) "识别中..." else "识图解析",
                                            style = MaterialTheme.typography.labelMedium,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                    TextButton(
                                        onClick = {
                                            imageParseGen++
                                            currentImagePath = null
                                            imageDrafts = emptyList()
                                            imageParseError = null
                                            isParsingImage = false
                                        },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                        modifier = Modifier.height(34.dp)
                                    ) {
                                        Text(
                                            text = "移除",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.error,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                    if (imageDrafts.isEmpty() && !isParsingImage) {
                                        TextButton(
                                            onClick = {
                                                val defaultAcc = accounts.firstOrNull()
                                                val defaultCat = categories.firstOrNull {
                                                    it.type == TransactionType.EXPENSE && it.name == "其他支出"
                                                }
                                                imageParseGen++
                                                imageDrafts = listOf(
                                                    IndexedDraft(
                                                        uid = nextDraftUid++,
                                                        draft = ParsedBillDraft(
                                                            type = TransactionType.EXPENSE,
                                                            origAmountMicros = 0L,
                                                            origCurrency = defaultAcc?.currencyCode ?: baseCurrency,
                                                            accountId = defaultAcc?.id,
                                                            categoryId = defaultCat?.id,
                                                            categoryName = defaultCat?.name ?: "",
                                                            parserUsed = "RECEIPT_MANUAL"
                                                        )
                                                    )
                                                )
                                                imageParseError = null
                                            },
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                            modifier = Modifier.height(34.dp)
                                        ) {
                                            Text(
                                                text = "手动建单",
                                                style = MaterialTheme.typography.labelMedium,
                                                maxLines = 1,
                                                softWrap = false
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    imageParseError?.let { err ->
                        GlassAdaptiveSurface(
                            shape = RoundedCornerShape(12.dp),
                            tintColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.68f),
                            fallbackColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = err,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }

                    if (imageDrafts.isNotEmpty()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "识别出 ${imageDrafts.size} 笔账单（可逐笔编辑）",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                TextButton(
                                    onClick = {
                                        val defaultAcc = accounts.firstOrNull()
                                        val defaultCat = categories.firstOrNull {
                                            it.type == TransactionType.EXPENSE && it.name == "其他支出"
                                        }
                                        imageDrafts = imageDrafts + IndexedDraft(
                                            uid = nextDraftUid++,
                                            draft = ParsedBillDraft(
                                                type = TransactionType.EXPENSE,
                                                origAmountMicros = 0L,
                                                origCurrency = defaultAcc?.currencyCode ?: baseCurrency,
                                                accountId = defaultAcc?.id,
                                                categoryId = defaultCat?.id,
                                                categoryName = defaultCat?.name ?: "",
                                                parserUsed = "RECEIPT_MANUAL"
                                            )
                                        )
                                        imageParseError = null
                                    }
                                ) {
                                    Text("加一笔")
                                }
                                TextButton(onClick = { imageDrafts = emptyList() }) {
                                    Text("清空草稿")
                                }
                            }
                        }

                        imageDrafts.forEachIndexed { idx, item ->
                            key(item.uid) {
                                DraftEditorCard(
                                    draftKey = item.uid,
                                    indexLabel = if (imageDrafts.size > 1) "#${idx + 1}" else "识图结果",
                                    draft = item.draft,
                                    accounts = accounts,
                                    categories = categories,
                                    baseCurrency = baseCurrency,
                                    onUpdate = { updated ->
                                        imageDrafts = imageDrafts.map { existing ->
                                            if (existing.uid == item.uid) existing.copy(draft = updated) else existing
                                        }
                                    },
                                    onPickCurrency = { currencyPickerTargetUid = item.uid },
                                    onRemove = {
                                        imageDrafts = imageDrafts.filterNot { it.uid == item.uid }
                                    }
                                )
                            }
                        }
                    }
                }
            }

            // 底部确认入账按钮
            val submitDrafts = if (selectedTab == 0) textDrafts.map { it.draft } else imageDrafts.map { it.draft }
            val invalidIndex = submitDrafts.indexOfFirst { it.smartInputError(accounts) != null }
            val isParsing = if (selectedTab == 0) isParsingText else isParsingImage

            if (submitDrafts.isNotEmpty()) {
                CompactHairlineDivider(startIndent = 0.dp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        onClick = {
                            cleanupAllVoiceResources(true)
                            onDismiss()
                        }
                    ) {
                        Text("取消", maxLines = 1, softWrap = false)
                    }
                    Button(
                        onClick = {
                            val targetLedgerId = selectedLedgerId.takeIf { id ->
                                id > 0L && ledgers.any { it.id == id }
                            } ?: fallbackLedgerId
                            cleanupAllVoiceResources(true)
                            // 由保存成功回调关闭面板，失败时保留原草稿供修正。
                            onSaveDrafts(submitDrafts, targetLedgerId, currentImagePath.takeIf { selectedTab == 1 })
                        },
                        enabled = invalidIndex < 0 && !isParsing,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.Check, null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = when {
                                invalidIndex >= 0 && submitDrafts.size > 1 -> "请完善第 ${invalidIndex + 1} 笔"
                                submitDrafts.size > 1 -> "全部入账 (${submitDrafts.size} 笔)"
                                selectedTab == 0 -> "全部入账 (${submitDrafts.size} 笔)"
                                else -> "确认保存入账"
                            },
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }

    if (isListeningDialogVisible) {
        SpeechListeningDialog(
            mode = voiceCaptureMode,
            engineLabel = activeSpeechEngine?.label?.takeIf { it.isNotBlank() } ?: "系统语音引擎",
            rmsDb = listeningRmsDb,
            partialText = listeningPartialText,
            elapsedMillis = aiElapsedMillis,
            isFinishing = isFinishingSpeech,
            onCancel = { cleanupAllVoiceResources(true) },
            onFinish = {
                when (voiceCaptureMode) {
                    VoiceCaptureMode.SYSTEM_ASR -> {
                        val recognizer = activeSpeechRecognizer
                        if (recognizer == null) {
                            cleanupAllVoiceResources(false)
                        } else {
                            userClickedFinishAsr = true
                            isFinishingSpeech = true
                            runCatching { recognizer.stopListening() }
                                .onFailure {
                                    val rescued = listeningPartialText.trim()
                                    cleanupAllVoiceResources(true)
                                    if (rescued.isNotEmpty()) {
                                        appendRecognizedSpeech(rescued)
                                    }
                                }
                        }
                    }
                    VoiceCaptureMode.AI_AUDIO -> {
                        val recorder = activeAudioRecorder
                        val currentSessionId = voiceSessionGen
                        val currentRecId = recorderSessionGen
                        if (recorder == null) {
                            cleanupAllVoiceResources(false)
                        } else {
                            activeAudioRecorder = null
                            voiceCaptureMode = VoiceCaptureMode.TRANSCRIBING
                            coroutineScope.launch {
                                val wavBytes = withContext(Dispatchers.IO) {
                                    runCatching { recorder.stopAndBuildWav() }.getOrNull()
                                }
                                if (currentSessionId != voiceSessionGen || currentRecId != recorderSessionGen) {
                                    return@launch
                                }
                                if (transcriptionHandledRecId == currentRecId) {
                                    return@launch
                                }
                                if (wavBytes != null) {
                                    transcriptionHandledRecId = currentRecId
                                    beginAiTranscription(
                                        wavBytes,
                                        currentSessionId,
                                        activeAiTriedEngines,
                                        activeAiLastAsrError
                                    )
                                } else {
                                    cleanupAllVoiceResources(false)
                                    speechDiagnosis = SpeechErrorDiagnosis(
                                        kind = SpeechErrorKind.NO_SPEECH_OR_TIMEOUT,
                                        title = "未获取到有效录音",
                                        message = "未能生成有效音频数据，请重试或直接改用键盘语音。",
                                        guideSteps = listOf(
                                            "1. 点击「改用键盘语音」，使用系统输入法麦克风快速输入",
                                            "2. 或再次点击「语音输入」后清晰说出账单"
                                        )
                                    )
                                }
                            }
                        }
                    }
                    VoiceCaptureMode.TRANSCRIBING -> Unit
                }
            },
            onSwitchToKeyboardVoice = switchToKeyboardVoice,
            onDisposeRelease = {
                voiceSessionGen++
                activeTranscriptionJob?.cancel()
                activeTranscriptionJob = null
                destroySpeechRecognizerOnly(true)
                releaseAudioRecorderOnly()
            }
        )
    }

    zoomImagePath?.let { path ->
        ReceiptZoomPreviewDialog(
            imagePath = path,
            onDismiss = { zoomImagePath = null }
        )
    }

    currencyPickerTargetUid?.let { targetUid ->
        val selectedCode = textDrafts.firstOrNull { it.uid == targetUid }?.draft?.origCurrency
            ?: imageDrafts.firstOrNull { it.uid == targetUid }?.draft?.origCurrency
            ?: baseCurrency
        CurrencyPickerDialog(
            selectedCode = selectedCode,
            onSelect = { code ->
                textDrafts = textDrafts.map { item ->
                    if (item.uid == targetUid) {
                        item.copy(draft = item.draft.copy(origCurrency = code))
                    } else {
                        item
                    }
                }
                imageDrafts = imageDrafts.map { item ->
                    if (item.uid == targetUid) {
                        item.copy(draft = item.draft.copy(origCurrency = code))
                    } else {
                        item
                    }
                }
            },
            onDismiss = { currencyPickerTargetUid = null }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DraftEditorCard(
    draftKey: Any,
    indexLabel: String,
    draft: ParsedBillDraft,
    accounts: List<AccountEntity>,
    categories: List<CategoryEntity>,
    baseCurrency: String = CurrencyCatalog.DEFAULT_BASE_CURRENCY,
    onUpdate: (ParsedBillDraft) -> Unit,
    onPickCurrency: () -> Unit,
    onRemove: (() -> Unit)?
) {
    val semantic = KairoTheme.semantic
    var amountText by remember(draftKey) {
        mutableStateOf(
            if (draft.origAmountMicros > 0L) {
                val digits = CurrencyCatalog.find(draft.origCurrency).minorDigits
                MoneyAmount.formatPlain(draft.origAmountMicros, digits, grouping = false)
            } else {
                ""
            }
        )
    }
    var showCategoryMenu by remember(draftKey, draft.type) { mutableStateOf(false) }
    val categoryByType = remember(draftKey) { mutableMapOf<String, Long?>() }
    val transfer = draft.type == TransactionType.TRANSFER
    val selectedAccount = if (!transfer && draft.accountId == null) accounts.firstOrNull()
        else accounts.firstOrNull { it.id == draft.accountId }
    val selectedCategory = categories.firstOrNull { it.id == draft.categoryId && it.type == draft.type }
    val parent = selectedCategory?.parentId?.let { id -> categories.firstOrNull { it.id == id } }
    val validationError = draft.smartInputError(accounts)

    YimuCard(
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        cornerRadius = 16.dp
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // 头部：编号 + 类型切换（FlowRow 自适应换行防挤）+ 删除按钮
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FlowRow(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    GlassAdaptivePill(
                        selected = true,
                        accentTint = MaterialTheme.colorScheme.primary,
                        fallbackColor = MaterialTheme.colorScheme.primaryContainer
                    ) {
                        Text(
                            text = indexLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                    listOf(
                        TransactionType.EXPENSE to "支出",
                        TransactionType.INCOME to "收入",
                        TransactionType.TRANSFER to "转账"
                    ).forEach { (mode, label) ->
                        val selected = draft.type == mode
                        val modeAccent = when (mode) {
                            TransactionType.EXPENSE -> semantic.expense
                            TransactionType.INCOME -> semantic.income
                            else -> semantic.transfer
                        }
                        val pillColor = when {
                            !selected -> MaterialTheme.colorScheme.surfaceContainerHigh
                            mode == TransactionType.EXPENSE -> semantic.expenseContainer
                            mode == TransactionType.INCOME -> semantic.incomeContainer
                            else -> semantic.transferContainer
                        }
                        val txtColor = when {
                            !selected -> MaterialTheme.colorScheme.onSurfaceVariant
                            else -> modeAccent
                        }
                        GlassAdaptivePill(
                            selected = selected,
                            accentTint = if (selected) modeAccent else null,
                            fallbackColor = pillColor,
                            onClick = {
                                if (selected) return@GlassAdaptivePill
                                categoryByType[draft.type] = draft.categoryId
                                val defaultName = if (mode == TransactionType.INCOME) "其他收入" else "其他支出"
                                val nextCat = categories.firstOrNull { it.type == mode && it.id == categoryByType[mode] }
                                    ?: categories.firstOrNull { it.type == mode && it.name == defaultName }
                                onUpdate(
                                    draft.copy(
                                        type = mode,
                                        categoryId = nextCat?.id,
                                        categoryName = nextCat?.name.orEmpty(),
                                        toAccountId = null,
                                        toAccountHint = ""
                                    )
                                )
                            }
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelMedium,
                                color = txtColor,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }
                }

                if (onRemove != null) {
                    IconButton(onClick = onRemove, modifier = Modifier.size(28.dp)) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "移除此条",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }

            // 金额 + 币种
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CurrencyBadge(
                    currencyCode = draft.origCurrency,
                    selected = true,
                    onClick = onPickCurrency
                )
                OutlinedTextField(
                    value = amountText,
                    onValueChange = { input ->
                        amountText = input
                        val parsed = MoneyAmount.parseToMicros(input)?.takeIf { it > 0L } ?: 0L
                        onUpdate(draft.copy(origAmountMicros = parsed))
                    },
                    label = { Text("金额") },
                    isError = draft.origAmountMicros <= 0L && amountText.isNotEmpty(),
                    singleLine = true,
                    colors = kairoOutlinedTextFieldColors(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    textStyle = MaterialTheme.typography.titleMedium.tabular(),
                    modifier = Modifier.weight(1f)
                )
            }

            // 分类 + 账户（或转出 → 转入）单行等宽选择框，与下方「商户 | 备注」对齐
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (!transfer) {
                    val categoryLabel = when {
                        selectedCategory == null -> "选择分类"
                        parent != null -> "${parent.name}·${selectedCategory.name}"
                        else -> selectedCategory.name
                    }
                    DraftSelectorField(
                        label = categoryLabel,
                        selected = selectedCategory != null,
                        leadingIcon = {
                            CartoonCategoryIcon(
                                iconKey = selectedCategory?.icon ?: "category",
                                size = 18.dp,
                                fallbackColorHex = selectedCategory?.colorHex ?: 0xFF2AA876L
                            )
                        },
                        onClick = { showCategoryMenu = true },
                        modifier = Modifier.weight(1f)
                    )
                    if (showCategoryMenu) {
                        CaptureCategoryPickerDialog(
                            txType = draft.type,
                            categories = categories,
                            selectedCategoryId = draft.categoryId,
                            onSelect = { cat ->
                                onUpdate(draft.copy(categoryId = cat.id, categoryName = cat.name))
                                showCategoryMenu = false
                            },
                            onDismiss = { showCategoryMenu = false }
                        )
                    }
                    DraftAccountChip(
                        accounts = accounts,
                        selected = selectedAccount,
                        direction = "",
                        baseCurrency = baseCurrency,
                        modifier = Modifier.weight(1f)
                    ) { account ->
                        val sameTarget = account.id == draft.toAccountId
                        onUpdate(draft.copy(
                            accountId = account.id,
                            accountHint = account.name,
                            toAccountId = if (sameTarget) null else draft.toAccountId,
                            toAccountHint = if (sameTarget) "" else draft.toAccountHint
                        ))
                    }
                } else {
                    DraftAccountChip(
                        accounts = accounts,
                        selected = selectedAccount,
                        direction = "转出",
                        baseCurrency = baseCurrency,
                        modifier = Modifier.weight(1f)
                    ) { account ->
                        val sameTarget = account.id == draft.toAccountId
                        onUpdate(draft.copy(
                            accountId = account.id,
                            accountHint = account.name,
                            toAccountId = if (sameTarget) null else draft.toAccountId,
                            toAccountHint = if (sameTarget) "" else draft.toAccountHint
                        ))
                    }
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(14.dp)
                    )
                    val targets = accounts.filter { it.id != selectedAccount?.id }
                    val selectedTarget = targets.firstOrNull { it.id == draft.toAccountId }
                    DraftAccountChip(
                        accounts = targets,
                        selected = selectedTarget,
                        direction = "转入",
                        baseCurrency = baseCurrency,
                        modifier = Modifier.weight(1f)
                    ) { account ->
                        onUpdate(draft.copy(toAccountId = account.id, toAccountHint = account.name))
                    }
                }
            }
            if (validationError != null) {
                Text(validationError, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }

            // 商户 & 备注
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = draft.merchant,
                    onValueChange = { onUpdate(draft.copy(merchant = it)) },
                    label = { Text("商户") },
                    singleLine = true,
                    colors = kairoOutlinedTextFieldColors(),
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = draft.note,
                    onValueChange = { onUpdate(draft.copy(note = it)) },
                    label = { Text("备注") },
                    singleLine = true,
                    colors = kairoOutlinedTextFieldColors(),
                    modifier = Modifier.weight(1f)
                )
            }

            Text(
                text = KairoFormats.formatDateTime(draft.timestamp),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun DraftSelectorField(
    label: String,
    selected: Boolean,
    leadingIcon: @Composable () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val shape = RoundedCornerShape(12.dp)
    val contentAlpha = if (enabled) 1f else 0.45f
    val labelColor = (if (selected) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }).copy(alpha = contentAlpha)
    val trailingColor = (if (selected) {
        MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.78f)
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }).copy(alpha = contentAlpha)

    GlassAdaptiveSurface(
        shape = shape,
        elevated = selected,
        tintColor = if (selected) MaterialTheme.colorScheme.primaryContainer else null,
        fallbackColor = if (selected) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.65f)
        },
        fallbackBorder = if (selected) {
            BorderStroke(0.9.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f))
        } else {
            kairoFilterChipBorder(enabled = enabled, selected = false)
        },
        contentColor = labelColor,
        onClick = if (enabled) onClick else null,
        modifier = modifier.height(38.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier.size(18.dp),
                contentAlignment = Alignment.Center
            ) {
                leadingIcon()
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = labelColor,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Icon(
                imageVector = Icons.Rounded.ArrowDropDown,
                contentDescription = null,
                tint = trailingColor,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

@Composable
private fun DraftAccountChip(
    accounts: List<AccountEntity>,
    selected: AccountEntity?,
    direction: String,
    baseCurrency: String = CurrencyCatalog.DEFAULT_BASE_CURRENCY,
    modifier: Modifier = Modifier,
    onSelect: (AccountEntity) -> Unit
) {
    var showPicker by remember(direction) { mutableStateOf(false) }
    val label = if (selected == null) {
        "选择${direction}账户"
    } else if (selected.currencyCode.equals(baseCurrency, ignoreCase = true)) {
        selected.name
    } else {
        "${selected.name} (${selected.currencyCode})"
    }

    DraftSelectorField(
        label = label,
        selected = selected != null,
        leadingIcon = {
            if (selected != null) {
                CartoonAccountIcon(
                    iconKey = selected.icon,
                    accountName = selected.name,
                    colorHex = selected.colorHex,
                    size = 18.dp
                )
            } else {
                Icon(Icons.Rounded.AccountBalanceWallet, null, modifier = Modifier.size(16.dp))
            }
        },
        onClick = { showPicker = true },
        enabled = accounts.isNotEmpty(),
        modifier = modifier
    )
    if (showPicker) {
        CaptureAccountPickerDialog(
            accounts = accounts,
            selectedAccountId = selected?.id,
            title = if (direction.isEmpty()) "选择账户" else "选择${direction}账户",
            onSelect = { account ->
                onSelect(account)
                showPicker = false
            },
            onDismiss = { showPicker = false }
        )
    }
}

private fun formatElapsedMmSs(elapsedMillis: Long): String {
    val totalSeconds = elapsedMillis.coerceAtLeast(0L) / 1000L
    val minutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    return String.format(Locale.US, "%02d:%02d", minutes, seconds)
}

@Composable
private fun SpeechListeningDialog(
    mode: VoiceCaptureMode,
    engineLabel: String,
    rmsDb: Float,
    partialText: String,
    elapsedMillis: Long,
    isFinishing: Boolean,
    onCancel: () -> Unit,
    onFinish: () -> Unit,
    onSwitchToKeyboardVoice: () -> Unit,
    onDisposeRelease: () -> Unit
) {
    val latestOnDisposeRelease by rememberUpdatedState(onDisposeRelease)
    DisposableEffect(Unit) {
        onDispose {
            latestOnDisposeRelease()
        }
    }

    val infiniteTransition = rememberInfiniteTransition(label = "voice_pulse")
    val idleBreath by infiniteTransition.animateFloat(
        initialValue = 1.0f,
        targetValue = 1.12f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 950, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "voice_idle_breath"
    )
    val safeRms = if (rmsDb.isFinite()) rmsDb else -2f
    val normalizedRms = ((safeRms.coerceIn(-2f, 12f) + 2f) / 14f)
    val rmsScale by animateFloatAsState(
        targetValue = 1.0f + normalizedRms * 0.42f,
        animationSpec = tween(durationMillis = 120, easing = FastOutSlowInEasing),
        label = "voice_rms_scale"
    )
    val outerScale = maxOf(idleBreath, rmsScale)
    val innerScale = 1.0f + (outerScale - 1.0f) * 0.55f
    val formattedElapsed = formatElapsedMmSs(elapsedMillis)

    val dialogTitle = when (mode) {
        VoiceCaptureMode.SYSTEM_ASR -> "正在聆听语音记账"
        VoiceCaptureMode.AI_AUDIO -> "AI 语音速记"
        VoiceCaptureMode.TRANSCRIBING -> "AI 正在转写语音…"
    }
    val dialogSubtitle = when (mode) {
        VoiceCaptureMode.SYSTEM_ASR -> engineLabel
        VoiceCaptureMode.AI_AUDIO -> "本地语音服务不可用，已切换 AI 语音速记 · 正在录音 $formattedElapsed"
        VoiceCaptureMode.TRANSCRIBING -> "正在将录音识别为记账文本，请稍候"
    }
    val dialogIcon = when (mode) {
        VoiceCaptureMode.SYSTEM_ASR -> Icons.Rounded.Mic
        VoiceCaptureMode.AI_AUDIO, VoiceCaptureMode.TRANSCRIBING -> Icons.Rounded.AutoAwesome
    }

    YubraeDialog(
        onDismissRequest = onCancel,
        title = dialogTitle,
        subtitle = dialogSubtitle,
        icon = dialogIcon,
        dismissOnBackPress = true,
        dismissOnClickOutside = false,
        confirmButton = {
            Button(
                onClick = onFinish,
                enabled = mode != VoiceCaptureMode.TRANSCRIBING &&
                    !(mode == VoiceCaptureMode.SYSTEM_ASR && isFinishing),
                shape = RoundedCornerShape(12.dp)
            ) {
                if (mode == VoiceCaptureMode.TRANSCRIBING ||
                    (mode == VoiceCaptureMode.SYSTEM_ASR && isFinishing)
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(14.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                }
                Text(
                    when {
                        mode == VoiceCaptureMode.TRANSCRIBING -> "转写中..."
                        mode == VoiceCaptureMode.SYSTEM_ASR && isFinishing -> "识别中..."
                        else -> "说完了"
                    }
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onCancel,
                shape = RoundedCornerShape(12.dp)
            ) {
                Text("取消")
            }
        }
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (mode == VoiceCaptureMode.TRANSCRIBING) {
                Box(
                    modifier = Modifier.size(112.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Surface(
                        modifier = Modifier.size(72.dp),
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(32.dp),
                                strokeWidth = 3.dp,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }

                GlassAdaptiveSurface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    fallbackColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    fallbackBorder = BorderStroke(
                        width = 0.6.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
                    )
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "AI 正在转写语音…",
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            textAlign = TextAlign.Center
                        )
                        Text(
                            text = "识别完成后将自动填入上方输入框",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            } else {
                Box(
                    modifier = Modifier.size(112.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(84.dp)
                            .graphicsLayer {
                                scaleX = outerScale
                                scaleY = outerScale
                            }
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f))
                    )
                    Box(
                        modifier = Modifier
                            .size(68.dp)
                            .graphicsLayer {
                                scaleX = innerScale
                                scaleY = innerScale
                            }
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.24f))
                    )
                    Surface(
                        modifier = Modifier.size(54.dp),
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primary,
                        shadowElevation = 4.dp
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Mic,
                                contentDescription = "正在聆听",
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(28.dp)
                            )
                        }
                    }
                }

                GlassAdaptiveSurface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    fallbackColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    fallbackBorder = BorderStroke(
                        width = 0.6.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
                    )
                ) {
                    if (mode == VoiceCaptureMode.AI_AUDIO) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.error)
                                )
                                Text(
                                    text = "正在录音 $formattedElapsed",
                                    style = MaterialTheme.typography.titleMedium.tabular(),
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            Text(
                                text = "说完后点击「说完了」，AI 将自动转写为账单文本",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                        }
                    } else {
                        val hasText = partialText.isNotBlank()
                        Text(
                            text = if (hasText) {
                                partialText
                            } else {
                                "试试说：午饭花了35元，打车18元"
                            },
                            style = if (hasText) {
                                MaterialTheme.typography.bodyLarge
                            } else {
                                MaterialTheme.typography.bodyMedium
                            },
                            color = if (hasText) {
                                MaterialTheme.colorScheme.onSurface
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 14.dp)
                        )
                    }
                }

                OutlinedButton(
                    onClick = onSwitchToKeyboardVoice,
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                    modifier = Modifier.height(34.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Keyboard,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("改用键盘语音", style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SpeechDiagnosisCard(
    diagnosis: SpeechErrorDiagnosis,
    engine: SpeechEngineInfo?,
    showRequestPermission: Boolean,
    onDismiss: () -> Unit,
    onSwitchToKeyboardVoice: () -> Unit,
    onRequestPermission: () -> Unit,
    onOpenAppPermission: () -> Unit,
    onOpenEngineSettings: () -> Unit,
    onOpenVoiceSettings: () -> Unit,
    onFallbackSystemDialog: () -> Unit
) {
    val semantic = KairoTheme.semantic
    val isHintOnly = diagnosis.kind == SpeechErrorKind.NO_SPEECH_OR_TIMEOUT
    val isEngineAuth = diagnosis.kind == SpeechErrorKind.ENGINE_AUTHORIZATION_OR_SERVICE

    val containerColor = when {
        isHintOnly -> MaterialTheme.colorScheme.surfaceContainerLow
        isEngineAuth -> semantic.warningContainer.copy(alpha = 0.62f)
        else -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f)
    }
    val accentColor = when {
        isHintOnly -> MaterialTheme.colorScheme.primary
        isEngineAuth -> semantic.warning
        else -> MaterialTheme.colorScheme.error
    }
    val headerIcon = when (diagnosis.kind) {
        SpeechErrorKind.PERMISSION_DENIED -> Icons.Rounded.MicOff
        SpeechErrorKind.ENGINE_AUTHORIZATION_OR_SERVICE -> Icons.Rounded.WarningAmber
        SpeechErrorKind.NO_SPEECH_OR_TIMEOUT -> Icons.Rounded.Info
        SpeechErrorKind.NETWORK_OR_UNAVAILABLE -> Icons.Rounded.SettingsVoice
        SpeechErrorKind.UNKNOWN -> Icons.Rounded.WarningAmber
    }

    GlassAdaptiveSurface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        tintColor = if (isHintOnly) null else containerColor,
        fallbackColor = containerColor,
        fallbackBorder = BorderStroke(
            width = 0.6.dp,
            color = accentColor.copy(alpha = 0.30f)
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    modifier = Modifier.size(30.dp),
                    shape = RoundedCornerShape(9.dp),
                    color = accentColor.copy(alpha = 0.16f)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = headerIcon,
                            contentDescription = null,
                            tint = accentColor,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = diagnosis.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (engine != null && !isHintOnly) {
                        Text(
                            text = "当前引擎：${engine.label} (${engine.packageName})",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(26.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "关闭提示",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            Text(
                text = diagnosis.message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface
            )

            if (diagnosis.guideSteps.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    diagnosis.guideSteps.forEach { step ->
                        Text(
                            text = step,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (showRequestPermission) {
                    FilledTonalButton(
                        onClick = onRequestPermission,
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.height(34.dp)
                    ) {
                        Text("重新申请", style = MaterialTheme.typography.labelMedium)
                    }
                    OutlinedButton(
                        onClick = onSwitchToKeyboardVoice,
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.height(34.dp)
                    ) {
                        Icon(Icons.Rounded.Keyboard, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("改用键盘语音", style = MaterialTheme.typography.labelMedium)
                    }
                } else {
                    FilledTonalButton(
                        onClick = onSwitchToKeyboardVoice,
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.height(34.dp)
                    ) {
                        Icon(Icons.Rounded.Keyboard, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("改用键盘语音", style = MaterialTheme.typography.labelMedium)
                    }
                }
                if (diagnosis.showAppPermissionAction) {
                    OutlinedButton(
                        onClick = onOpenAppPermission,
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.height(34.dp)
                    ) {
                        Text("前往应用权限设置", style = MaterialTheme.typography.labelMedium)
                    }
                }
                if (diagnosis.showEngineSettingsAction) {
                    OutlinedButton(
                        onClick = onOpenEngineSettings,
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.height(34.dp)
                    ) {
                        Text("去授权语音引擎", style = MaterialTheme.typography.labelMedium)
                    }
                }
                if (diagnosis.showVoiceSettingsAction) {
                    OutlinedButton(
                        onClick = onOpenVoiceSettings,
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.height(34.dp)
                    ) {
                        Text("系统语音设置", style = MaterialTheme.typography.labelMedium)
                    }
                }
                if (diagnosis.showSystemDialogFallback) {
                    OutlinedButton(
                        onClick = onFallbackSystemDialog,
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.height(34.dp)
                    ) {
                        Text("系统语音弹窗", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }
}
