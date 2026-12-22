package com.yubrae.app.capture.screen

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import com.yubrae.app.AppContainer
import com.yubrae.app.BuildConfig
import com.yubrae.app.capture.CaptureRuntimeHelper
import com.yubrae.app.capture.normalizeMerchantForMatch
import com.yubrae.app.core.model.MoneyAmount
import com.yubrae.app.data.db.AccountAliasEntity
import com.yubrae.app.data.db.AccountEntity
import com.yubrae.app.data.db.CategoryEntity
import com.yubrae.app.data.db.ParseStatus
import com.yubrae.app.data.prefs.AppSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * 无障碍屏幕账单页与支付成功页监听服务：
 * - 入口 O(1) 检查包名白名单，非目标应用零 IPC / 零内存损耗立即返回；
 * - 针对微信 MMWebViewUI / 支付宝 H5 异步加载采用多点渐进重试扫描；
 * - 解除 WebView 容器剪枝并支持 windows 多窗口兜底遍历（上限 2500 节点 / 深度 48）；
 * - 遵循 SettingsStore 开关与内存 200 条 LRU 页面防重缓存，命中后交由 CaptureOrchestrator 落账并唤起悬浮窗。
 */
class KairoAccessibilityService : AccessibilityService() {

    private enum class ScanAttemptOutcome {
        DISPATCHED_OR_CACHED,
        EXPLICITLY_IGNORED,
        NOT_READY_OR_UNKNOWN
    }

    private data class SnapshotCaptureResult(
        val snapshot: ScreenSnapshot?,
        val failReason: String = "",
        val companionStage0Context: PendingCheckoutContext? = null,
        val nodeStats: String = ""
    )

    private data class RootExtractResult(
        val snapshot: ScreenSnapshot,
        val nodeStats: String
    )

    private data class EvaluatedSnapshot(
        val snapshot: ScreenSnapshot,
        val score: Int,
        val pendingContext: PendingCheckoutContext?,
        val nodeStats: String = ""
    )

    private data class PendingDiagnosticCandidate(
        val snapshot: ScreenSnapshot,
        val settings: AppSettings?,
        val outcome: ScreenParseOutcome?,
        val recordedPendingCheckout: PendingCheckoutContext?,
        val isExplicitUnpaidOrFailed: Boolean,
        val hasActivePending: Boolean = false,
        val nodeStats: String = ""
    )

    private data class PendingEmptyDiagnostic(
        val expectedPackage: String,
        val failReason: String,
        val capturedAtMillis: Long,
        val isDebugEnabled: Boolean
    )

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val screenBillParser = ScreenBillParser()
    private val fallbackCheckoutTracker = CheckoutSessionTracker()
    private val checkoutSessionTracker: CheckoutSessionTracker
        get() = cachedContainerOrNull()?.checkoutSessionTracker ?: fallbackCheckoutTracker

    private var scanJob: Job? = null
    private var settingsSyncJob: Job? = null
    private var pendingDiagAutoFlushJob: Job? = null
    private var idleWindowResetJob: Job? = null

    @Volatile
    private var latestSettings: AppSettings? = null

    @Volatile
    private var lastAppliedPackageNames: Set<String>? = null

    @Volatile
    private var desiredPackageNames: Set<String>? = null

    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var lastEcommerceContentScanAt: Long = 0L

    @Volatile
    private var lastWatchedEventAtMillis: Long = 0L

    @Volatile
    private var latestWindowPackage: String = ""

    @Volatile
    private var latestWindowClassName: String = ""

    @Volatile
    private var latestWindowId: Int = -1

    @Volatile
    private var activeScanPackage: String = ""

    @Volatile
    private var dirtyContentWhileScanning: Boolean = false

    @Volatile
    private var lastStage1ScanWasAuthOrCashier: Boolean = false

    @Volatile
    private var lastStage1ContentPokeAt: Long = 0L

    @Volatile
    private var cachedContainer: AppContainer? = null

    private val pendingDiagLock = Any()

    @Volatile
    private var pendingScanDiagnostic: PendingDiagnosticCandidate? = null

    @Volatile
    private var pendingEmptyDiagnostic: PendingEmptyDiagnostic? = null

    private val cacheLock = Any()
    private val recentPageCache = object : LinkedHashMap<String, Long>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Long>?): Boolean =
            size > MAX_LRU_ENTRIES
    }
    private val recentDiagCache = object : LinkedHashMap<String, Long>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Long>?): Boolean =
            size > MAX_DIAG_CACHE_ENTRIES
    }
    private var lastActivePackage: String = ""
    private var lastActiveDedupKey: String = ""
    private var lastActiveRawKey: String = ""
    private var lastActiveRawAt: Long = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        cachedContainer = CaptureRuntimeHelper.containerOrNull(applicationContext)
        settingsSyncJob?.cancel()
        settingsSyncJob = null
        pendingDiagAutoFlushJob?.cancel()
        pendingDiagAutoFlushJob = null
        idleWindowResetJob?.cancel()
        idleWindowResetJob = null
        lastAppliedPackageNames = null
        desiredPackageNames = null
        lastEcommerceContentScanAt = 0L
        lastWatchedEventAtMillis = 0L
        checkoutSessionTracker.reset()
        latestWindowPackage = ""
        latestWindowClassName = ""
        latestWindowId = -1
        synchronized(cacheLock) {
            recentDiagCache.clear()
            lastActivePackage = ""
            lastActiveDedupKey = ""
            lastActiveRawKey = ""
            lastActiveRawAt = 0L
        }
        activeScanPackage = ""
        dirtyContentWhileScanning = false
        lastStage1ScanWasAuthOrCashier = false
        lastStage1ContentPokeAt = 0L
        clearPendingDiagnostics()
        val container = cachedContainerOrNull()
        applyDynamicPackageFilter(
            settings = latestSettings,
            dynamicOcrPackages = container?.cloudRuleRepository?.currentWatchedOcrPackages().orEmpty()
        )
        if (container != null) {
            settingsSyncJob = serviceScope.launch {
                combine(
                    container.settingsStore.settingsFlow,
                    container.cloudRuleRepository.status
                        .map { it.watchedOcrPackages }
                        .distinctUntilChanged()
                ) { s, pkgs -> s to pkgs }
                    .collect { (s, pkgs) ->
                        latestSettings = s
                        applyDynamicPackageFilter(s, pkgs)
                    }
            }
        }
        if (BuildConfig.DEBUG) {
            Log.i(TAG, "onServiceConnected: bound pkg=$packageName")
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val eventType = event.eventType
        if (eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            eventType != AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED &&
            eventType != AccessibilityEvent.TYPE_VIEW_SCROLLED &&
            eventType != AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED
        ) {
            return
        }
        if (latestSettings?.accessibilityCaptureEnabled == false) return

        val nowMillis = System.currentTimeMillis()
        if (eventType == AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED &&
            !checkoutSessionTracker.hasActivePendingCheckout(nowMillis)
        ) {
            return
        }

        val pkg = event.packageName?.toString()?.trim().orEmpty()
        if (pkg.isEmpty()) return
        if (pkg == packageName) {
            if (eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
                flushPendingScanDiagnosticIfNeeded()
            }
            return
        }
        if (!isWatchedScreenPackage(pkg)) {
            if (eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
                !pkg.contains("systemui") &&
                !pkg.contains("inputmethod") &&
                !pkg.contains("keyboard")
            ) {
                val cls = event.className?.toString()?.trim().orEmpty()
                if (isWindowClassCandidate(cls)) {
                    resetActiveWindowStateAndFlushDiagnostics()
                }
            }
            return
        }

        // 动态 packageNames 过滤已排除本 App 与桌面，不再依赖离场事件；
        // 每次白名单事件到来时检查是否跨越静默窗口或切换包名，并刷新延迟超时自复位任务。
        val prevWatchedEventAt = lastWatchedEventAtMillis
        lastWatchedEventAtMillis = nowMillis
        val staleByIdle = isActiveTrackingStale(prevWatchedEventAt, nowMillis)
        if (shouldResetActiveWindowOnEvent(
                lastWatchedEventAtMillis = prevWatchedEventAt,
                nowMillis = nowMillis,
                lastWindowPackage = latestWindowPackage,
                currentPackage = pkg
            )
        ) {
            flushPendingScanDiagnosticIfNeeded()
            if (staleByIdle) {
                latestWindowClassName = ""
                latestWindowId = -1
                lastStage1ScanWasAuthOrCashier = false
                lastEcommerceContentScanAt = 0L
            }
            clearAllLastActiveTracking()
        }
        scheduleIdleWindowReset()

        val activePending = checkoutSessionTracker.peekActivePendingCheckout(nowMillis)
        if (activePending != null && activePending.isCashierStage) {
            val strongTexts = extractStrongPaySuccessEventTexts(
                eventTexts = event.text?.mapNotNull { it?.toString() }.orEmpty(),
                contentDescription = event.contentDescription?.toString()
            )
            if (strongTexts.isNotEmpty()) {
                val eventCls = event.className?.toString()?.trim().orEmpty()
                val fastPathCls = when {
                    eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && isWindowClassCandidate(eventCls) -> eventCls
                    latestWindowPackage == pkg -> latestWindowClassName
                    else -> ""
                }
                if (!ScreenBillParser.isBlockedChatOrFeedWindow(pkg, fastPathCls)) {
                    tryConfirmFromEventTextsAsync(
                        pkg = pkg,
                        cls = fastPathCls,
                        strongTexts = strongTexts,
                        nowMillis = nowMillis
                    )
                }
            }
        }
        if (eventType == AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED) {
            return
        }

        val prevWindowId = latestWindowId
        val eventWindowId = event.windowId
        val pkgChanged = latestWindowPackage != pkg
        val windowChanged = eventWindowId != -1 && eventWindowId != prevWindowId
        if (pkgChanged) {
            latestWindowPackage = pkg
            latestWindowClassName = ""
            latestWindowId = eventWindowId
        } else if (windowChanged) {
            latestWindowId = eventWindowId
            latestWindowClassName = ""
        }
        if (pkgChanged || windowChanged || eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            lastEcommerceContentScanAt = 0L
        }

        if (eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            val cls = event.className?.toString()?.trim().orEmpty()
            latestWindowClassName = resolveNextTrackedWindowClass(
                packageName = pkg,
                currentTrackedClass = latestWindowClassName,
                eventClassName = cls,
                windowChanged = windowChanged,
                isFullScreen = event.isFullScreen
            )
            if (ScreenBillParser.isBlockedChatOrFeedWindow(pkg, latestWindowClassName)) {
                debugLog("event=WINDOW_STATE blocked pkg=$pkg cls=$latestWindowClassName")
                flushPendingScanDiagnosticIfNeeded()
                scanJob?.cancel()
                lastStage1ScanWasAuthOrCashier = false
                synchronized(cacheLock) {
                    if (lastActivePackage == pkg) {
                        lastActivePackage = ""
                        lastActiveDedupKey = ""
                        lastActiveRawKey = ""
                        lastActiveRawAt = 0L
                    }
                }
                activeScanPackage = ""
                dirtyContentWhileScanning = false
                return
            }
        } else if (ScreenBillParser.isBlockedChatOrFeedWindow(pkg, latestWindowClassName)) {
            return
        }

        val isStage1Active = activePending?.isCashierStage == true
        if (shouldDropNonStage1EcommerceEvent(
                packageName = pkg,
                eventType = eventType,
                isStage1Active = isStage1Active,
                isDiagnosticCaptureEnabled = latestSettings?.accessibilityDiagnosticCaptureEnabled == true,
                nowMillis = nowMillis,
                lastContentScanAtMillis = lastEcommerceContentScanAt
            )
        ) {
            return
        }

        val retryDelays = if (eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            debugLog("event=WINDOW_STATE pkg=$pkg winId=$latestWindowId cls=${event.className} tracked=$latestWindowClassName")
            if (isStage1Active) ACTIVE_STAGE1_RETRY_DELAYS else WINDOW_STATE_RETRY_DELAYS
        } else if (scanJob?.isActive == true && activeScanPackage == pkg) {
            // 正在针对同一应用等待/扫描时常规下不再 cancel 重建协程，防止 XWeb 高频内容刷新饿死扫描；
            // 仅在 Stage 1 认证/收银台激活期按 120ms 节流放行重扫，消除 900ms/1500ms 轮询盲区
            if (isStage1Active &&
                lastStage1ScanWasAuthOrCashier &&
                (nowMillis - lastStage1ContentPokeAt) >= STAGE1_CONTENT_POKE_THROTTLE_MS
            ) {
                lastStage1ContentPokeAt = nowMillis
                ACTIVE_STAGE1_RETRY_DELAYS
            } else {
                dirtyContentWhileScanning = true
                return
            }
        } else {
            if (isStage1Active && lastStage1ScanWasAuthOrCashier) {
                ACTIVE_STAGE1_RETRY_DELAYS
            } else {
                CONTENT_OR_SCROLL_RETRY_DELAYS
            }
        }

        if (eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED &&
            ScreenBillParser.isEcommerceOrDeliveryPackage(pkg)
        ) {
            lastEcommerceContentScanAt = nowMillis
        }

        flushPendingScanDiagnosticIfNeeded()
        scanJob?.cancel()
        activeScanPackage = pkg
        dirtyContentWhileScanning = false
        scanJob = serviceScope.launch {
            var lastOutcome = ScanAttemptOutcome.NOT_READY_OR_UNKNOWN
            for ((attemptIdx, waitMs) in retryDelays.withIndex()) {
                delay(waitMs)
                val isLastScheduled = attemptIdx == retryDelays.lastIndex
                lastOutcome = processActiveWindow(
                    expectedPackage = pkg,
                    attempt = attemptIdx + 1,
                    isFinalAttempt = isLastScheduled && !dirtyContentWhileScanning
                )
                if (lastOutcome != ScanAttemptOutcome.NOT_READY_OR_UNKNOWN) {
                    break
                }
            }
            if (lastOutcome == ScanAttemptOutcome.NOT_READY_OR_UNKNOWN && dirtyContentWhileScanning) {
                dirtyContentWhileScanning = false
                delay(TRAILING_RESCAN_DELAY_MS)
                processActiveWindow(
                    expectedPackage = pkg,
                    attempt = retryDelays.size + 1,
                    isFinalAttempt = true
                )
            }
        }
    }

    override fun onInterrupt() {
        scanJob?.cancel()
    }

    override fun onDestroy() {
        settingsSyncJob?.cancel()
        settingsSyncJob = null
        pendingDiagAutoFlushJob?.cancel()
        pendingDiagAutoFlushJob = null
        idleWindowResetJob?.cancel()
        idleWindowResetJob = null
        lastAppliedPackageNames = null
        desiredPackageNames = null
        lastEcommerceContentScanAt = 0L
        lastWatchedEventAtMillis = 0L
        mainHandler.removeCallbacksAndMessages(null)
        scanJob?.cancel()
        clearPendingDiagnostics()
        lastStage1ScanWasAuthOrCashier = false
        fallbackCheckoutTracker.reset()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun tryConfirmFromEventTextsAsync(
        pkg: String,
        cls: String,
        strongTexts: List<String>,
        nowMillis: Long
    ) {
        if (strongTexts.isEmpty()) return
        serviceScope.launch {
            val container = cachedContainerOrNull() ?: return@launch
            val settings = latestSettings ?: runSuspendCatching { container.settingsStore.getSnapshot() }.getOrNull()
            if (settings?.accessibilityCaptureEnabled == false) return@launch

            val snap = ScreenSnapshot(
                packageName = pkg,
                className = cls,
                texts = strongTexts,
                capturedAtMillis = nowMillis
            )
            val signal = screenBillParser.detectCheckoutCompletionSignal(snap) ?: return@launch
            if (!isPageKindEnabled(signal.pageKind, settings)) return@launch

            val db = container.database
            val allAccounts = runSuspendCatching { db.accountDao().getAll() }.getOrDefault(emptyList())
            val activeAccounts = allAccounts.filter { !it.archived }.ifEmpty { allAccounts }
            val aliases = runSuspendCatching { db.accountAliasDao().getEnabled() }.getOrDefault(emptyList())
            val categories = runSuspendCatching { db.categoryDao().getAll() }.getOrDefault(emptyList())

            val confirmedOutcome = checkoutSessionTracker.consumeIfConfirmed(
                snapshot = snap,
                signal = signal,
                parser = screenBillParser,
                aliases = aliases,
                accounts = activeAccounts,
                categories = categories
            ) ?: return@launch
            if (confirmedOutcome.draft == null) return@launch

            val dedupKey = buildServiceDedupKey(snap, confirmedOutcome)
            val rawKey = "${snap.packageName}|${confirmedOutcome.pageKind.name}|${snap.texts.joinToString("\u0001")}"
            val cooldownMillis = if (confirmedOutcome.pageKind == ScreenPageKind.PAY_SUCCESS) {
                PAY_SUCCESS_COOLDOWN_MILLIS
            } else {
                SAME_PAGE_COOLDOWN_MILLIS
            }
            if (!tryAcquireDispatchSlot(snap.packageName, dedupKey, rawKey, snap.capturedAtMillis, cooldownMillis)) {
                debugLog("event-fast-path pkg=$pkg kind=${confirmedOutcome.pageKind} -> CACHED($dedupKey)")
                return@launch
            }

            clearPendingDiagnostics()
            lastStage1ScanWasAuthOrCashier = false
            debugLog(
                "event-fast-path pkg=$pkg kind=${confirmedOutcome.pageKind} " +
                    "amount=${confirmedOutcome.draft.origAmountMicros} merchant=${confirmedOutcome.draft.merchant} -> DISPATCH"
            )
            try {
                val res = CaptureRuntimeHelper.orchestratorOrNull(applicationContext)
                    ?.handleScreenCapture(snap, confirmedOutcome)
                maybeExtendSuppressedOrderCooldown(
                    pageKind = confirmedOutcome.pageKind,
                    status = res?.status,
                    dedupKey = dedupKey,
                    capturedAtMillis = snap.capturedAtMillis
                )
                debugLog(
                    "event-fast-path dispatch result: pkg=$pkg status=${res?.status} " +
                        "tx=${res?.transactionId} merged=${res?.mergedIntoExisting} msg=${res?.message}"
                )
            } catch (ce: CancellationException) {
                releaseDispatchSlot(pkg, dedupKey)
                throw ce
            } catch (t: Throwable) {
                debugLog("event-fast-path dispatch error: pkg=$pkg err=${t.message}")
                releaseDispatchSlot(pkg, dedupKey)
            }
        }
    }

    private suspend fun processActiveWindow(
        expectedPackage: String,
        attempt: Int,
        isFinalAttempt: Boolean = false
    ): ScanAttemptOutcome {
        val container = CaptureRuntimeHelper.containerOrNull(applicationContext)
        if (container == null) {
            debugLog("attempt=$attempt pkg=$expectedPackage -> container null")
            return ScanAttemptOutcome.NOT_READY_OR_UNKNOWN
        }
        val settings = latestSettings ?: runSuspendCatching { container.settingsStore.getSnapshot() }.getOrNull()
        if (settings != null && !settings.accessibilityCaptureEnabled) {
            debugLog("attempt=$attempt pkg=$expectedPackage -> accessibilityCaptureEnabled=false")
            clearPendingDiagnostics()
            return ScanAttemptOutcome.EXPLICITLY_IGNORED
        }

        val captureResult = captureActiveSnapshot(expectedPackage, container)
        val snapshot = captureResult.snapshot
        if (snapshot == null) {
            debugLog("attempt=$attempt pkg=$expectedPackage -> snapshot null (${captureResult.failReason})")
            val nowMillis = System.currentTimeMillis()
            val isDebugEnabled = settings?.accessibilityDiagnosticCaptureEnabled == true
            val shouldTrackEmptyDiag = isDebugEnabled || (
                checkoutSessionTracker.hasActivePendingCheckout(nowMillis) &&
                    (expectedPackage == PKG_ALIPAY ||
                        expectedPackage == PKG_TAOBAO ||
                        expectedPackage == PKG_WECHAT)
                ) || (
                expectedPackage == PKG_WECHAT &&
                    latestWindowPackage == PKG_WECHAT &&
                    ScreenBillParser.isWeChatStrictPayWindowClass(expectedPackage, latestWindowClassName)
                )
            if (shouldTrackEmptyDiag) {
                if (isFinalAttempt) {
                    clearPendingEmptyDiagnostic()
                    dispatchEmptySnapshotDiagnosticLog(
                        expectedPackage = expectedPackage,
                        failReason = captureResult.failReason,
                        capturedAtMillis = nowMillis,
                        isDebugEnabled = isDebugEnabled
                    )
                    takePendingScanDiagnostic()?.let { dispatchPendingDiagnosticCandidate(it) }
                } else {
                    currentCoroutineContext().ensureActive()
                    synchronized(pendingDiagLock) {
                        pendingEmptyDiagnostic = PendingEmptyDiagnostic(
                            expectedPackage = expectedPackage,
                            failReason = captureResult.failReason,
                            capturedAtMillis = nowMillis,
                            isDebugEnabled = isDebugEnabled
                        )
                    }
                    schedulePendingDiagAutoFlush()
                }
            } else if (isFinalAttempt) {
                clearPendingEmptyDiagnostic()
                takePendingScanDiagnostic()?.let { dispatchPendingDiagnosticCandidate(it) }
            }
            return ScanAttemptOutcome.NOT_READY_OR_UNKNOWN
        }
        if (ScreenBillParser.isBlockedChatOrFeedWindow(snapshot.packageName, snapshot.className)) {
            debugLog("attempt=$attempt pkg=${snapshot.packageName} cls=${snapshot.className} -> blocked chat/feed window")
            lastStage1ScanWasAuthOrCashier = false
            clearPendingDiagnostics()
            return ScanAttemptOutcome.EXPLICITLY_IGNORED
        }
        clearPendingEmptyDiagnostic()

        // 1. 先更新「提交订单 / 收银台」状态机（绝不在收银台阶段落账）
        // 先提取收银台上下文；若命中 Stage 1 优先认定为活跃收银台，防止底层页面残留「待付款/继续支付」清空正在支付的弹窗上下文
        val extractedPending = screenBillParser.extractPendingCheckout(snapshot)
        var isExplicitUnpaidOrFailed = false
        var recordedPendingCheckout: PendingCheckoutContext? = null
        when {
            extractedPending != null && extractedPending.isCashierStage -> {
                if (captureResult.companionStage0Context != null) {
                    checkoutSessionTracker.recordCheckout(captureResult.companionStage0Context)
                }
                checkoutSessionTracker.recordCheckout(extractedPending)
                recordedPendingCheckout = extractedPending
                debugLog(
                    "attempt=$attempt pkg=${snapshot.packageName} -> recorded pending checkout " +
                        "stage=1 amount=${extractedPending.origAmountMicros} merchant=${extractedPending.merchant} " +
                        "pay=${extractedPending.paymentMethodText}"
                )
            }
            screenBillParser.isExplicitUnpaidOrFailedScreen(snapshot) -> {
                isExplicitUnpaidOrFailed = true
                checkoutSessionTracker.markExplicitCancelOrUnpaid(snapshot.capturedAtMillis)
                debugLog("attempt=$attempt pkg=${snapshot.packageName} -> explicit unpaid/failed, cleared pending checkout")
            }
            extractedPending != null -> {
                checkoutSessionTracker.recordCheckout(extractedPending)
                recordedPendingCheckout = extractedPending
                debugLog(
                    "attempt=$attempt pkg=${snapshot.packageName} -> recorded pending checkout " +
                        "stage=0 amount=${extractedPending.origAmountMicros} merchant=${extractedPending.merchant} " +
                        "pay=${extractedPending.paymentMethodText}"
                )
            }
        }

        lastStage1ScanWasAuthOrCashier = !isExplicitUnpaidOrFailed && (
            recordedPendingCheckout?.isCashierStage == true ||
                snapshot.className.contains("MspContainer", ignoreCase = true) ||
                snapshot.texts.any {
                    it.contains("校验指纹") ||
                        it.contains("验证指纹") ||
                        it.contains("使用密码") ||
                        it.contains("正在支付")
                }
            )

        val quickKind = screenBillParser.classifyPage(snapshot)
        val hasActivePending = checkoutSessionTracker.hasActivePendingCheckout(snapshot.capturedAtMillis)
        val pendingCompletionSignal = if (hasActivePending) {
            screenBillParser.detectCheckoutCompletionSignal(snapshot)
        } else {
            null
        }
        val canTryJsOcr = container.cloudRuleRepository.isWatchedOcrPackage(snapshot.packageName) &&
            settings?.jsRulesEnabled != false &&
            settings?.jsOcrFallbackEnabled != false

        if (quickKind == ScreenPageKind.UNKNOWN && pendingCompletionSignal == null && !canTryJsOcr) {
            val sample = snapshot.texts.take(8).joinToString(" | ") { it.take(24) }
            debugLog(
                "attempt=$attempt pkg=${snapshot.packageName} cls=${snapshot.className} " +
                    "lines=${snapshot.texts.size} -> UNKNOWN sample=[$sample]"
            )
            handleNotReadyDiagnostic(
                snapshot = snapshot,
                settings = settings,
                outcome = null,
                recordedPendingCheckout = recordedPendingCheckout,
                isExplicitUnpaidOrFailed = isExplicitUnpaidOrFailed,
                hasActivePending = hasActivePending,
                nodeStats = captureResult.nodeStats,
                isFinalAttempt = isFinalAttempt
            )
            clearLastActiveTracking(snapshot.packageName)
            return ScanAttemptOutcome.NOT_READY_OR_UNKNOWN
        }
        if (quickKind != ScreenPageKind.UNKNOWN &&
            !isPageKindEnabled(quickKind, settings) &&
            (pendingCompletionSignal == null || !isPageKindEnabled(pendingCompletionSignal.pageKind, settings))
        ) {
            debugLog("attempt=$attempt pkg=${snapshot.packageName} -> $quickKind disabled")
            clearPendingDiagnostics()
            return ScanAttemptOutcome.EXPLICITLY_IGNORED
        }

        val effectiveQuickKind = if (quickKind != ScreenPageKind.UNKNOWN) {
            quickKind
        } else {
            pendingCompletionSignal?.pageKind ?: ScreenPageKind.UNKNOWN
        }
        val rawKey = "${snapshot.packageName}|${effectiveQuickKind.name}|${snapshot.texts.joinToString("\u0001")}"
        val rawCooldownMillis = if (effectiveQuickKind == ScreenPageKind.PAY_SUCCESS) {
            PAY_SUCCESS_COOLDOWN_MILLIS
        } else {
            SAME_PAGE_COOLDOWN_MILLIS
        }
        if (pendingCompletionSignal == null) {
            val isRawCached = synchronized(cacheLock) {
                lastActivePackage == snapshot.packageName &&
                    lastActiveRawKey == rawKey &&
                    (snapshot.capturedAtMillis - lastActiveRawAt) < rawCooldownMillis
            }
            if (isRawCached) {
                debugLog("attempt=$attempt pkg=${snapshot.packageName} kind=$effectiveQuickKind -> RAW_CACHED")
                clearPendingDiagnostics()
                return ScanAttemptOutcome.DISPATCHED_OR_CACHED
            }
        }

        val db = container.database
        val allAccounts = runSuspendCatching { db.accountDao().getAll() }.getOrDefault(emptyList())
        val activeAccounts = allAccounts.filter { !it.archived }.ifEmpty { allAccounts }
        val aliases = runSuspendCatching { db.accountAliasDao().getEnabled() }.getOrDefault(emptyList())
        val categories = runSuspendCatching { db.categoryDao().getAll() }.getOrDefault(emptyList())

        var outcome = if (quickKind == ScreenPageKind.UNKNOWN || !isPageKindEnabled(quickKind, settings)) {
            ScreenParseOutcome(pageKind = ScreenPageKind.UNKNOWN, draft = null)
        } else {
            screenBillParser.parse(
                snapshot = snapshot,
                aliases = aliases,
                accounts = activeAccounts,
                categories = categories
            )
        }

        if (outcome.pageKind == ScreenPageKind.UNKNOWN &&
            outcome.ignoredReason.isBlank() &&
            canTryJsOcr
        ) {
            tryBuildJsOcrFallbackOutcome(
                snapshot = snapshot,
                container = container,
                settings = settings,
                aliases = aliases,
                accounts = activeAccounts,
                categories = categories
            )?.let { ocrOutcome ->
                outcome = ocrOutcome
            }
        }

        // 2. 单帧直捕命中则清空收银台状态机；未产出 draft 且命中支付/履约确认信号则用收银台上下文合成完整账单
        // 在变更 checkoutSessionTracker 前检查协程取消，确保一旦消费/清空阶段状态必继续完成派发，避免并发 scanJob.cancel() 导致静默丢账
        currentCoroutineContext().ensureActive()
        val directDraft = outcome.draft
        if (directDraft != null && directDraft.origAmountMicros > 0L) {
            checkoutSessionTracker.clearOnDirectCapture(directDraft.origAmountMicros)
            lastStage1ScanWasAuthOrCashier = false
        } else if ((outcome.pageKind == ScreenPageKind.UNKNOWN || outcome.draft == null) &&
            outcome.ignoredReason.isBlank() &&
            pendingCompletionSignal != null
        ) {
            if (!isPageKindEnabled(pendingCompletionSignal.pageKind, settings)) {
                debugLog(
                    "attempt=$attempt pkg=${snapshot.packageName} -> checkout completion " +
                        "${pendingCompletionSignal.pageKind} disabled"
                )
                clearPendingDiagnostics()
                return ScanAttemptOutcome.EXPLICITLY_IGNORED
            }
            val confirmedOutcome = checkoutSessionTracker.consumeIfConfirmed(
                snapshot = snapshot,
                signal = pendingCompletionSignal,
                parser = screenBillParser,
                aliases = aliases,
                accounts = activeAccounts,
                categories = categories
            )
            if (confirmedOutcome != null) {
                lastStage1ScanWasAuthOrCashier = false
                debugLog(
                    "attempt=$attempt pkg=${snapshot.packageName} kind=${confirmedOutcome.pageKind} " +
                        "amount=${confirmedOutcome.draft?.origAmountMicros} merchant=${confirmedOutcome.draft?.merchant} " +
                        "-> CHECKOUT_CONFIRMED"
                )
                outcome = confirmedOutcome
            }
        }

        if (outcome.pageKind == ScreenPageKind.UNKNOWN) {
            handleNotReadyDiagnostic(
                snapshot = snapshot,
                settings = settings,
                outcome = outcome,
                recordedPendingCheckout = recordedPendingCheckout,
                isExplicitUnpaidOrFailed = isExplicitUnpaidOrFailed,
                hasActivePending = hasActivePending,
                nodeStats = captureResult.nodeStats,
                isFinalAttempt = isFinalAttempt
            )
            if (quickKind == ScreenPageKind.UNKNOWN) {
                clearLastActiveTracking(snapshot.packageName)
            }
            debugLog("attempt=$attempt pkg=${snapshot.packageName} -> parse UNKNOWN (${outcome.ignoredReason})")
            return ScanAttemptOutcome.NOT_READY_OR_UNKNOWN
        }
        if (!isPageKindEnabled(outcome.pageKind, settings)) {
            debugLog("attempt=$attempt pkg=${snapshot.packageName} -> ${outcome.pageKind} disabled (post-parse)")
            clearPendingDiagnostics()
            return ScanAttemptOutcome.EXPLICITLY_IGNORED
        }
        if (outcome.ignoredReason.isNotBlank() && outcome.draft == null && !outcome.shouldFallbackToLlm) {
            debugLog("attempt=$attempt pkg=${snapshot.packageName} -> IGNORED: ${outcome.ignoredReason}")
            if (!shouldSuppressChatOrServiceIgnoredLog(snapshot, outcome.ignoredReason)) {
                recordExplicitlyIgnoredDiagnosticIfNeeded(
                    snapshot = snapshot,
                    settings = settings,
                    outcome = outcome,
                    nodeStats = captureResult.nodeStats
                )
            }
            clearPendingDiagnostics()
            return ScanAttemptOutcome.EXPLICITLY_IGNORED
        }
        if (outcome.draft == null && !outcome.shouldFallbackToLlm) {
            debugLog("attempt=$attempt pkg=${snapshot.packageName} kind=${outcome.pageKind} -> draft null")
            handleNotReadyDiagnostic(
                snapshot = snapshot,
                settings = settings,
                outcome = outcome,
                recordedPendingCheckout = recordedPendingCheckout,
                isExplicitUnpaidOrFailed = isExplicitUnpaidOrFailed,
                hasActivePending = hasActivePending,
                nodeStats = captureResult.nodeStats,
                isFinalAttempt = isFinalAttempt
            )
            return ScanAttemptOutcome.NOT_READY_OR_UNKNOWN
        }

        val dedupKey = buildServiceDedupKey(snapshot, outcome)
        val cooldownMillis = if (outcome.pageKind == ScreenPageKind.PAY_SUCCESS) {
            PAY_SUCCESS_COOLDOWN_MILLIS
        } else {
            SAME_PAGE_COOLDOWN_MILLIS
        }

        if (!tryAcquireDispatchSlot(snapshot.packageName, dedupKey, rawKey, snapshot.capturedAtMillis, cooldownMillis)) {
            debugLog("attempt=$attempt pkg=${snapshot.packageName} kind=${outcome.pageKind} -> CACHED($dedupKey)")
            clearPendingDiagnostics()
            return ScanAttemptOutcome.DISPATCHED_OR_CACHED
        }

        clearPendingDiagnostics()
        debugLog(
            "attempt=$attempt pkg=${snapshot.packageName} kind=${outcome.pageKind} " +
                "lines=${snapshot.texts.size} order=${outcome.orderNo} -> DISPATCH"
        )
        val dispatchPkg = snapshot.packageName
        // 使用独立协程执行落账与悬浮窗唤起，避免后续 scanJob 取消导致数据库事务或弹窗被中断
        serviceScope.launch {
            try {
                val res = CaptureRuntimeHelper.orchestratorOrNull(applicationContext)
                    ?.handleScreenCapture(snapshot, outcome)
                maybeExtendSuppressedOrderCooldown(
                    pageKind = outcome.pageKind,
                    status = res?.status,
                    dedupKey = dedupKey,
                    capturedAtMillis = snapshot.capturedAtMillis
                )
                debugLog(
                    "dispatch result: pkg=$dispatchPkg status=${res?.status} " +
                        "tx=${res?.transactionId} merged=${res?.mergedIntoExisting} msg=${res?.message}"
                )
            } catch (ce: CancellationException) {
                releaseDispatchSlot(dispatchPkg, dedupKey)
                throw ce
            } catch (t: Throwable) {
                debugLog("dispatch error: pkg=$dispatchPkg err=${t.message}")
                releaseDispatchSlot(dispatchPkg, dedupKey)
            }
        }
        return ScanAttemptOutcome.DISPATCHED_OR_CACHED
    }

    private suspend inline fun <T> runSuspendCatching(block: suspend () -> T): Result<T> =
        try {
            Result.success(block())
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Result.failure(t)
        }

    private fun cachedContainerOrNull(): AppContainer? {
        cachedContainer?.let { return it }
        return CaptureRuntimeHelper.containerOrNull(applicationContext)?.also { cachedContainer = it }
    }

    private fun applyDynamicPackageFilter(
        settings: AppSettings?,
        dynamicOcrPackages: Set<String>
    ) {
        val nextPackages = computeEffectiveWatchedPackages(
            selfPackageName = packageName,
            settings = settings,
            dynamicOcrPackages = dynamicOcrPackages
        )
        if (lastAppliedPackageNames == nextPackages && desiredPackageNames == nextPackages) return
        desiredPackageNames = nextPackages

        val applyBlock = {
            val targetPackages = desiredPackageNames
            if (targetPackages != null && lastAppliedPackageNames != targetPackages) {
                runCatching {
                    val currentInfo = serviceInfo ?: return@runCatching
                    currentInfo.packageNames = targetPackages.toTypedArray()
                    setServiceInfo(currentInfo)
                    lastAppliedPackageNames = targetPackages
                    debugLog("applyDynamicPackageFilter: applied ${targetPackages.size} packages")
                }.onFailure { err ->
                    debugLog("applyDynamicPackageFilter failed: ${err.message}")
                }
            }
        }

        if (Looper.myLooper() == Looper.getMainLooper()) {
            applyBlock()
        } else {
            mainHandler.post(applyBlock)
        }
    }

    private fun isWatchedScreenPackage(
        pkg: String,
        container: AppContainer? = cachedContainerOrNull()
    ): Boolean {
        if (pkg.isEmpty() || pkg == packageName) return false
        if (ScreenBillParser.isWatchedPackage(pkg)) return true
        return container?.cloudRuleRepository?.isWatchedOcrPackage(pkg) == true
    }

    private fun clearLastActiveTracking(pkg: String) {
        synchronized(cacheLock) {
            if (lastActivePackage == pkg) {
                lastActivePackage = ""
                lastActiveDedupKey = ""
                lastActiveRawKey = ""
                lastActiveRawAt = 0L
            }
        }
    }

    private fun clearAllLastActiveTracking() {
        synchronized(cacheLock) {
            lastActivePackage = ""
            lastActiveDedupKey = ""
            lastActiveRawKey = ""
            lastActiveRawAt = 0L
        }
    }

    private fun resetActiveWindowStateAndFlushDiagnostics() {
        flushPendingScanDiagnosticIfNeeded()
        latestWindowPackage = ""
        latestWindowClassName = ""
        latestWindowId = -1
        lastStage1ScanWasAuthOrCashier = false
        lastEcommerceContentScanAt = 0L
        clearAllLastActiveTracking()
        if (scanJob?.isActive != true) {
            activeScanPackage = ""
            dirtyContentWhileScanning = false
        }
    }

    private fun scheduleIdleWindowReset() {
        idleWindowResetJob?.cancel()
        idleWindowResetJob = serviceScope.launch {
            delay(ACTIVE_WINDOW_IDLE_RESET_MS)
            val nowMillis = System.currentTimeMillis()
            if (isActiveTrackingStale(lastWatchedEventAtMillis, nowMillis) && scanJob?.isActive != true) {
                resetActiveWindowStateAndFlushDiagnostics()
            }
        }
    }

    private fun schedulePendingDiagAutoFlush() {
        pendingDiagAutoFlushJob?.cancel()
        pendingDiagAutoFlushJob = serviceScope.launch {
            delay(PENDING_DIAG_AUTO_FLUSH_DELAY_MS)
            if (scanJob?.isActive == true) {
                delay(PENDING_DIAG_AUTO_FLUSH_DELAY_MS)
            }
            flushPendingScanDiagnosticIfNeeded()
        }
    }

    private fun cancelPendingDiagAutoFlushIfEmpty() {
        val isEmpty = synchronized(pendingDiagLock) {
            pendingScanDiagnostic == null && pendingEmptyDiagnostic == null
        }
        if (isEmpty) {
            pendingDiagAutoFlushJob?.cancel()
            pendingDiagAutoFlushJob = null
        }
    }

    private fun tryBuildJsOcrFallbackOutcome(
        snapshot: ScreenSnapshot,
        container: AppContainer,
        settings: AppSettings?,
        aliases: List<AccountAliasEntity>,
        accounts: List<AccountEntity>,
        categories: List<CategoryEntity>
    ): ScreenParseOutcome? {
        if (!container.cloudRuleRepository.isWatchedOcrPackage(snapshot.packageName)) return null
        if (settings?.jsRulesEnabled == false || settings?.jsOcrFallbackEnabled == false) return null

        val screenText = snapshot.texts.joinToString("\n").trim()
        if (screenText.isBlank()) return null

        val ocrDraft = runCatching {
            container.cloudRuleRepository.ruleEngine.parseScreenOcr(
                packageName = snapshot.packageName,
                screenText = screenText,
                timestampMillis = snapshot.capturedAtMillis,
                aliases = aliases,
                accounts = accounts,
                categories = categories,
                enableCategoryJs = settings?.jsCategoryFallbackEnabled != false
            )
        }.getOrNull() ?: return null

        val orderNo = ocrDraft.externalOrderNo.trim()
        val dedupFingerprint = if (orderNo.isNotBlank()) {
            "ORDER:$orderNo"
        } else {
            "JS_OCR:${snapshot.packageName}:${ocrDraft.type}:${ocrDraft.origCurrency}:${ocrDraft.origAmountMicros}:${ocrDraft.timestamp / 60_000L}:${ocrDraft.merchant}"
        }
        return ScreenParseOutcome(
            pageKind = ScreenPageKind.BILL_DETAIL,
            draft = ocrDraft,
            orderNo = orderNo,
            dedupFingerprint = dedupFingerprint,
            summaryText = screenText.take(1500),
            shouldFallbackToLlm = false,
            ignoredReason = ""
        )
    }

    private fun isPageKindEnabled(pageKind: ScreenPageKind, settings: AppSettings?): Boolean {
        if (settings == null) return true
        return when (pageKind) {
            ScreenPageKind.PAY_SUCCESS -> settings.accessibilityPaySuccessEnabled
            ScreenPageKind.BILL_DETAIL -> settings.accessibilityBillDetailEnabled
            ScreenPageKind.ORDER_DETAIL -> settings.accessibilityOrderDetailEnabled
            ScreenPageKind.UNKNOWN -> true
        }
    }

    private suspend fun handleNotReadyDiagnostic(
        snapshot: ScreenSnapshot,
        settings: AppSettings?,
        outcome: ScreenParseOutcome?,
        recordedPendingCheckout: PendingCheckoutContext?,
        isExplicitUnpaidOrFailed: Boolean,
        hasActivePending: Boolean = false,
        nodeStats: String = "",
        isFinalAttempt: Boolean
    ) {
        val baseReason = outcome?.ignoredReason.orEmpty().trim()
        if (shouldSuppressChatOrServiceIgnoredLog(snapshot, baseReason)) {
            clearPendingScanDiagnostic()
            return
        }
        if (isFinalAttempt || (recordedPendingCheckout != null && recordedPendingCheckout.isCashierStage)) {
            clearPendingScanDiagnostic()
            recordFinalDiagnosticLogsIfNeeded(
                snapshot = snapshot,
                settings = settings,
                outcome = outcome,
                recordedPendingCheckout = recordedPendingCheckout,
                isExplicitUnpaidOrFailed = isExplicitUnpaidOrFailed,
                hasActivePending = hasActivePending,
                nodeStats = nodeStats
            )
            return
        }
        val shouldStage = recordedPendingCheckout != null ||
            isExplicitUnpaidOrFailed ||
            hasActivePending ||
            settings?.accessibilityDiagnosticCaptureEnabled == true ||
            screenBillParser.shouldRecordDiagnosticLog(snapshot, baseReason)
        if (shouldStage) {
            currentCoroutineContext().ensureActive()
            synchronized(pendingDiagLock) {
                pendingScanDiagnostic = PendingDiagnosticCandidate(
                    snapshot = snapshot,
                    settings = settings,
                    outcome = outcome,
                    recordedPendingCheckout = recordedPendingCheckout,
                    isExplicitUnpaidOrFailed = isExplicitUnpaidOrFailed,
                    hasActivePending = hasActivePending,
                    nodeStats = nodeStats
                )
            }
            schedulePendingDiagAutoFlush()
        }
    }

    private fun clearPendingDiagnostics() {
        synchronized(pendingDiagLock) {
            pendingScanDiagnostic = null
            pendingEmptyDiagnostic = null
        }
        pendingDiagAutoFlushJob?.cancel()
        pendingDiagAutoFlushJob = null
    }

    private fun clearPendingScanDiagnostic() {
        synchronized(pendingDiagLock) {
            pendingScanDiagnostic = null
        }
        cancelPendingDiagAutoFlushIfEmpty()
    }

    private fun clearPendingEmptyDiagnostic() {
        synchronized(pendingDiagLock) {
            pendingEmptyDiagnostic = null
        }
        cancelPendingDiagAutoFlushIfEmpty()
    }

    private fun takePendingScanDiagnostic(): PendingDiagnosticCandidate? =
        synchronized(pendingDiagLock) {
            pendingScanDiagnostic.also { pendingScanDiagnostic = null }
        }.also {
            cancelPendingDiagAutoFlushIfEmpty()
        }

    private fun dispatchPendingDiagnosticCandidate(candidate: PendingDiagnosticCandidate) {
        recordFinalDiagnosticLogsIfNeeded(
            snapshot = candidate.snapshot,
            settings = candidate.settings,
            outcome = candidate.outcome,
            recordedPendingCheckout = candidate.recordedPendingCheckout,
            isExplicitUnpaidOrFailed = candidate.isExplicitUnpaidOrFailed,
            hasActivePending = candidate.hasActivePending,
            nodeStats = candidate.nodeStats
        )
    }

    private fun flushPendingScanDiagnosticIfNeeded() {
        val candidate: PendingDiagnosticCandidate?
        val emptyDiag: PendingEmptyDiagnostic?
        synchronized(pendingDiagLock) {
            candidate = pendingScanDiagnostic
            emptyDiag = pendingEmptyDiagnostic
            pendingScanDiagnostic = null
            pendingEmptyDiagnostic = null
        }
        pendingDiagAutoFlushJob?.cancel()
        pendingDiagAutoFlushJob = null
        if (candidate != null) {
            dispatchPendingDiagnosticCandidate(candidate)
        }
        if (emptyDiag != null) {
            dispatchEmptySnapshotDiagnosticLog(
                expectedPackage = emptyDiag.expectedPackage,
                failReason = emptyDiag.failReason,
                capturedAtMillis = emptyDiag.capturedAtMillis,
                isDebugEnabled = emptyDiag.isDebugEnabled
            )
        }
    }

    private fun recordFinalDiagnosticLogsIfNeeded(
        snapshot: ScreenSnapshot,
        settings: AppSettings?,
        outcome: ScreenParseOutcome?,
        recordedPendingCheckout: PendingCheckoutContext?,
        isExplicitUnpaidOrFailed: Boolean,
        hasActivePending: Boolean = false,
        nodeStats: String = ""
    ) {
        val baseReason = outcome?.ignoredReason.orEmpty().trim()
        if (shouldSuppressChatOrServiceIgnoredLog(snapshot, baseReason)) return

        val debugCaptureEnabled = settings?.accessibilityDiagnosticCaptureEnabled == true
        val isExplicitWeChatP2pDetail = screenBillParser.isExplicitWeChatTransferOrRedPacketDetailWindow(
            snapshot.packageName,
            snapshot.className
        )
        val shouldProbeDiagnosticReason = debugCaptureEnabled ||
            isExplicitWeChatP2pDetail ||
            hasActivePending ||
            screenBillParser.shouldRecordDiagnosticLog(snapshot, baseReason)
        val probeReason = if (baseReason.isNotBlank()) {
            baseReason
        } else if (shouldProbeDiagnosticReason) {
            runCatching { screenBillParser.parse(snapshot).ignoredReason.trim() }.getOrDefault("")
        } else {
            ""
        }
        if (shouldSuppressChatOrServiceIgnoredLog(snapshot, probeReason)) return

        val resolvedReason = when {
            isExplicitUnpaidOrFailed -> "待付款/支付失败/已取消页面，不触发记账"
            recordedPendingCheckout != null -> if (recordedPendingCheckout.isCashierStage) {
                "收银台待确认上下文已缓存(Stage1)，等待支付完成确认"
            } else {
                "提交/确认订单上下文已缓存(Stage0)，等待支付完成确认"
            }
            probeReason.isNotBlank() -> probeReason
            outcome != null && outcome.pageKind == ScreenPageKind.BILL_DETAIL && outcome.draft == null ->
                "账单详情未提取到有效金额且无法兜底"
            isExplicitWeChatP2pDetail ->
                "微信转账或红包详情页未识别出有效状态或金额"
            screenBillParser.hasStrongBillDetailAnchors(snapshot) ->
                "含账单详情锚点但未识别出有效状态或金额"
            hasActivePending -> "收银台激活期回跳页未命中完成信号"
            else -> "未命中支付或订单识别规则"
        }

        if (debugCaptureEnabled) {
            dispatchDebugDiagnosticLog(
                snapshot = snapshot,
                reason = resolvedReason,
                baseOutcome = outcome,
                nodeStats = nodeStats
            )
            return
        }

        if (recordedPendingCheckout != null ||
            isExplicitUnpaidOrFailed ||
            hasActivePending ||
            screenBillParser.shouldRecordDiagnosticLog(snapshot, probeReason)
        ) {
            val diagPageKind = if ((outcome?.pageKind == ScreenPageKind.BILL_DETAIL ||
                    isExplicitWeChatP2pDetail ||
                    screenBillParser.hasStrongBillDetailAnchors(snapshot)) &&
                settings?.accessibilityBillDetailEnabled != false
            ) {
                ScreenPageKind.BILL_DETAIL
            } else {
                ScreenPageKind.UNKNOWN
            }
            dispatchDiagnosticIgnoredLog(
                snapshot = snapshot,
                reason = resolvedReason,
                pageKind = diagPageKind,
                baseOutcome = outcome,
                nodeStats = nodeStats
            )
        }
    }

    private fun recordExplicitlyIgnoredDiagnosticIfNeeded(
        snapshot: ScreenSnapshot,
        settings: AppSettings?,
        outcome: ScreenParseOutcome,
        nodeStats: String = ""
    ) {
        if (settings?.accessibilityDiagnosticCaptureEnabled == true) {
            dispatchDebugDiagnosticLog(
                snapshot = snapshot,
                reason = outcome.ignoredReason,
                baseOutcome = outcome,
                nodeStats = nodeStats
            )
            return
        }
        val shouldRecordBill = (outcome.pageKind == ScreenPageKind.BILL_DETAIL ||
            screenBillParser.isExplicitWeChatTransferOrRedPacketDetailWindow(snapshot.packageName, snapshot.className)) &&
            settings?.accessibilityBillDetailEnabled != false
        if (shouldRecordBill || screenBillParser.shouldRecordDiagnosticLog(snapshot, outcome.ignoredReason)) {
            val diagPageKind = if (shouldRecordBill) ScreenPageKind.BILL_DETAIL else ScreenPageKind.UNKNOWN
            dispatchDiagnosticIgnoredLog(
                snapshot = snapshot,
                reason = outcome.ignoredReason,
                pageKind = diagPageKind,
                baseOutcome = outcome,
                nodeStats = nodeStats
            )
        }
    }

    private fun dispatchDebugDiagnosticLog(
        snapshot: ScreenSnapshot,
        reason: String,
        baseOutcome: ScreenParseOutcome? = null,
        nodeStats: String = ""
    ) {
        val clsLabel = snapshot.className.ifBlank { "<empty>" }
        val cleanReason = reason.trim().ifBlank { "页面未命中记账规则" }
        val visStats = formatVisibilityStats(snapshot)
        val pendingSummary = formatPendingCheckoutSummary(snapshot.capturedAtMillis)
        val body = buildDiagnosticBody(
            snapshot = snapshot,
            fallbackSummary = baseOutcome?.summaryText.orEmpty(),
            includeHiddenPreview = true
        )
        val diagSummary = buildString {
            append("[diag-debug pkg=").append(snapshot.packageName)
                .append(" cls=").append(clsLabel)
                .append(" vis=").append(visStats)
            if (nodeStats.isNotBlank()) {
                append(" nodes=").append(nodeStats)
            }
            append(" pending=").append(pendingSummary)
                .append(" reason=").append(cleanReason)
                .append("]\n")
            append(body)
        }.take(1200)
        val nodePart = if (nodeStats.isNotBlank()) ", nodes=$nodeStats" else ""
        val diagOutcome = ScreenParseOutcome(
            pageKind = ScreenPageKind.UNKNOWN,
            draft = null,
            orderNo = baseOutcome?.orderNo.orEmpty(),
            dedupFingerprint = "",
            summaryText = diagSummary,
            shouldFallbackToLlm = false,
            ignoredReason = "[diag-debug] $cleanReason (cls=$clsLabel, vis=$visStats$nodePart, pending=$pendingSummary)"
        )
        val dedupKey = "DIAG_DEBUG:${snapshot.packageName}:$clsLabel:${body.hashCode()}"
        if (!tryAcquireDiagnosticSlot(dedupKey, snapshot.capturedAtMillis, DIAG_DEBUG_COOLDOWN_MILLIS)) {
            debugLog("diag-debug log CACHED($dedupKey)")
            return
        }
        debugLog("diag-debug log DISPATCH pkg=${snapshot.packageName} cls=$clsLabel vis=$visStats$nodePart pending=$pendingSummary")
        val dispatchPkg = snapshot.packageName
        serviceScope.launch {
            try {
                CaptureRuntimeHelper.orchestratorOrNull(applicationContext)
                    ?.handleScreenCapture(snapshot, diagOutcome)
            } catch (ce: CancellationException) {
                releaseDiagnosticSlot(dedupKey)
                throw ce
            } catch (t: Throwable) {
                debugLog("diag-debug dispatch error: pkg=$dispatchPkg err=${t.message}")
                releaseDiagnosticSlot(dedupKey)
            }
        }
    }

    private fun dispatchEmptySnapshotDiagnosticLog(
        expectedPackage: String,
        failReason: String,
        capturedAtMillis: Long,
        isDebugEnabled: Boolean
    ) {
        val cleanFailReason = failReason.trim().ifBlank { "collected=0" }
        val clsLabel = if (latestWindowPackage == expectedPackage && latestWindowClassName.isNotBlank()) {
            latestWindowClassName
        } else {
            "<empty>"
        }
        val pendingSummary = formatPendingCheckoutSummary(capturedAtMillis)
        val cooldownMillis = if (isDebugEnabled) {
            DIAG_DEBUG_COOLDOWN_MILLIS
        } else {
            SAME_PAGE_COOLDOWN_MILLIS
        }
        val dedupKey = if (isDebugEnabled) {
            "DIAG_EMPTY:$expectedPackage:$clsLabel:$cleanFailReason"
        } else {
            "DIAG_EMPTY_AUTO:$expectedPackage:$clsLabel"
        }
        if (!tryAcquireDiagnosticSlot(dedupKey, capturedAtMillis, cooldownMillis)) {
            return
        }
        val diagSummary = if (isDebugEnabled) {
            buildString {
                append("[diag-debug pkg=").append(expectedPackage)
                    .append(" cls=").append(clsLabel)
                    .append(" vis=0/0 pending=").append(pendingSummary)
                    .append("]\n")
                append("无障碍未采集到有效节点（可能受安全窗口标记或延迟加载限制）：").append(cleanFailReason)
            }.take(1200)
        } else {
            buildString {
                append("[diag pkg=").append(expectedPackage)
                    .append(" cls=").append(clsLabel)
                    .append(" vis=0/0 pending=").append(pendingSummary)
                    .append(" reason=").append(EMPTY_SECURE_WINDOW_REASON)
                    .append("]\n")
                append(EMPTY_SECURE_WINDOW_REASON).append("：").append(cleanFailReason)
            }.take(1200)
        }
        val emptySnapshot = ScreenSnapshot(
            packageName = expectedPackage,
            className = clsLabel,
            texts = emptyList(),
            capturedAtMillis = capturedAtMillis
        )
        val ignoredReason = if (isDebugEnabled) {
            "[diag-debug] 节点采集为空 ($cleanFailReason, cls=$clsLabel, pending=$pendingSummary)"
        } else {
            "[diag] $EMPTY_SECURE_WINDOW_REASON ($cleanFailReason, pkg=$expectedPackage, cls=$clsLabel, pending=$pendingSummary)"
        }
        val diagOutcome = ScreenParseOutcome(
            pageKind = ScreenPageKind.UNKNOWN,
            draft = null,
            summaryText = diagSummary,
            shouldFallbackToLlm = false,
            ignoredReason = ignoredReason
        )
        debugLog("diag-empty log DISPATCH debug=$isDebugEnabled pkg=$expectedPackage cls=$clsLabel fail=$cleanFailReason")
        serviceScope.launch {
            try {
                CaptureRuntimeHelper.orchestratorOrNull(applicationContext)
                    ?.handleScreenCapture(emptySnapshot, diagOutcome)
            } catch (ce: CancellationException) {
                releaseDiagnosticSlot(dedupKey)
                throw ce
            } catch (t: Throwable) {
                debugLog("diag-empty dispatch error: pkg=$expectedPackage err=${t.message}")
                releaseDiagnosticSlot(dedupKey)
            }
        }
    }

    private fun dispatchDiagnosticIgnoredLog(
        snapshot: ScreenSnapshot,
        reason: String,
        pageKind: ScreenPageKind,
        baseOutcome: ScreenParseOutcome? = null,
        nodeStats: String = ""
    ) {
        val clsLabel = snapshot.className.ifBlank { "<empty>" }
        val cleanReason = reason.trim().ifBlank { "账单或支付页面未触发记账" }
        val visStats = formatVisibilityStats(snapshot)
        val pendingSummary = formatPendingCheckoutSummary(snapshot.capturedAtMillis)
        val nodePart = if (nodeStats.isNotBlank()) ", nodes=$nodeStats" else ""
        val fullReason = "$cleanReason (pkg=${snapshot.packageName}, cls=$clsLabel, vis=$visStats$nodePart, pending=$pendingSummary)"
        val baseSummary = buildDiagnosticBody(
            snapshot = snapshot,
            fallbackSummary = baseOutcome?.summaryText.orEmpty(),
            includeHiddenPreview = false
        )
        val diagSummary = buildString {
            append("[diag pkg=").append(snapshot.packageName)
                .append(" cls=").append(clsLabel)
                .append(" vis=").append(visStats)
            if (nodeStats.isNotBlank()) {
                append(" nodes=").append(nodeStats)
            }
            append(" pending=").append(pendingSummary)
                .append(" reason=").append(cleanReason)
                .append("]\n")
            append(baseSummary)
        }.take(1200)
        val diagOutcome = ScreenParseOutcome(
            pageKind = pageKind,
            draft = null,
            orderNo = baseOutcome?.orderNo.orEmpty(),
            dedupFingerprint = baseOutcome?.dedupFingerprint.orEmpty(),
            summaryText = diagSummary,
            shouldFallbackToLlm = false,
            ignoredReason = fullReason
        )
        val dedupKey = "DIAG:${snapshot.packageName}:${pageKind.name}:$clsLabel:$cleanReason:${baseSummary.hashCode()}"
        if (!tryAcquireDiagnosticSlot(dedupKey, snapshot.capturedAtMillis, SAME_PAGE_COOLDOWN_MILLIS)) {
            debugLog("diagnostic log CACHED($dedupKey)")
            return
        }
        debugLog("diagnostic log DISPATCH pkg=${snapshot.packageName} cls=$clsLabel vis=$visStats$nodePart pending=$pendingSummary reason=$cleanReason")
        val dispatchPkg = snapshot.packageName
        serviceScope.launch {
            try {
                CaptureRuntimeHelper.orchestratorOrNull(applicationContext)
                    ?.handleScreenCapture(snapshot, diagOutcome)
            } catch (ce: CancellationException) {
                releaseDiagnosticSlot(dedupKey)
                throw ce
            } catch (t: Throwable) {
                debugLog("diagnostic dispatch error: pkg=$dispatchPkg err=${t.message}")
                releaseDiagnosticSlot(dedupKey)
            }
        }
    }

    private fun formatVisibilityStats(snapshot: ScreenSnapshot): String {
        val total = if (snapshot.nodes.isNotEmpty()) snapshot.nodes.size else snapshot.texts.size
        val visible = if (snapshot.nodes.isNotEmpty()) {
            snapshot.nodes.count { it.isVisibleToUser }
        } else {
            snapshot.texts.size
        }
        return "$visible/$total"
    }

    private fun formatPendingCheckoutSummary(nowMillis: Long): String {
        val pending = checkoutSessionTracker.peekActivePendingCheckout(nowMillis) ?: return "none"
        val stage = if (pending.isCashierStage) "S1" else "S0"
        val amt = if (pending.origAmountMicros > 0L) {
            MoneyAmount.formatPlain(pending.origAmountMicros)
        } else {
            "0"
        }
        val merchant = pending.merchant.ifBlank { "-" }.take(18)
        val pay = pending.paymentMethodText.ifBlank { pending.accountHint.ifBlank { "-" } }.take(16)
        val ageSec = (nowMillis - pending.capturedAtMillis).coerceAtLeast(0L) / 1000L
        return "$stage($amt,$merchant,$pay,${ageSec}s)"
    }

    private fun buildDiagnosticBody(
        snapshot: ScreenSnapshot,
        fallbackSummary: String,
        includeHiddenPreview: Boolean
    ): String {
        val visibleLines = if (snapshot.nodes.isNotEmpty()) {
            snapshot.nodes.asSequence()
                .filter { it.isVisibleToUser }
                .map { it.text.trim() }
                .filter { it.isNotEmpty() }
                .toList()
        } else {
            snapshot.texts.asSequence()
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .toList()
        }
        val primaryBody = if (visibleLines.isNotEmpty()) {
            visibleLines.joinToString("\n")
        } else {
            fallbackSummary.trim().ifBlank {
                snapshot.texts.asSequence()
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .joinToString("\n")
            }
        }
        if (!includeHiddenPreview || snapshot.nodes.isEmpty()) {
            return primaryBody
        }
        val hiddenLines = snapshot.nodes.asSequence()
            .filter { !it.isVisibleToUser }
            .map { it.text.trim() }
            .filter { it.isNotEmpty() }
            .take(12)
            .toList()
        if (hiddenLines.isEmpty()) return primaryBody
        return buildString {
            append(primaryBody)
            append("\n[hidden] ")
            append(hiddenLines.joinToString(" | "))
        }
    }

    private fun captureActiveSnapshot(
        expectedPackage: String,
        container: AppContainer
    ): SnapshotCaptureResult {
        val activeRoot = runCatching { rootInActiveWindow }.getOrNull()
        val activePkg = activeRoot?.packageName?.toString()?.trim().orEmpty()
        val windowList = runCatching { windows }.getOrNull().orEmpty()
        val hasActivePending = checkoutSessionTracker.hasActivePendingCheckout(System.currentTimeMillis())

        var primaryWindowId = -1
        var primarySnapshot: ScreenSnapshot? = null
        var primaryNodeStats = ""
        var primaryBlocked = false
        var bestEval: EvaluatedSnapshot? = null
        var companionStage0: PendingCheckoutContext? = null

        if (activeRoot != null && (activePkg == expectedPackage || isWatchedScreenPackage(activePkg, container))) {
            primaryWindowId = runCatching { activeRoot.windowId }.getOrDefault(-1)
            val primaryExtract = try {
                extractSnapshotFromRoot(activeRoot, expectedPackage, container)
            } finally {
                activeRoot.safeRecycle()
            }
            if (primaryExtract != null) {
                primarySnapshot = primaryExtract.snapshot
                primaryNodeStats = primaryExtract.nodeStats
                primaryBlocked = ScreenBillParser.isBlockedChatOrFeedWindow(
                    primarySnapshot.packageName,
                    primarySnapshot.className
                )
                if (!primaryBlocked) {
                    val primaryEval = evaluateSnapshotCandidate(
                        snapshot = primarySnapshot,
                        hasActivePending = hasActivePending,
                        nodeStats = primaryNodeStats
                    )
                    if (primaryEval.score >= SCORE_CLASSIFIED_PAGE) {
                        return SnapshotCaptureResult(
                            snapshot = primaryEval.snapshot,
                            nodeStats = primaryEval.nodeStats
                        )
                    }
                    bestEval = primaryEval
                    if (primaryEval.pendingContext != null && !primaryEval.pendingContext.isCashierStage) {
                        companionStage0 = primaryEval.pendingContext
                    }
                }
            }
        } else {
            activeRoot?.safeRecycle()
        }

        val primaryScore = bestEval?.score

        // 多窗口并存选举（如支付宝弹窗浮在淘宝之上、淘宝内嵌 MSP 浮在确认订单之上、微信 :tools/:appbrand）
        val altRoots = collectWatchedWindowRoots(
            expectedPackage = expectedPackage,
            windowList = windowList,
            excludeWindowId = primaryWindowId,
            container = container
        )

        try {
            for (altRoot in altRoots) {
                val altExtract = extractSnapshotFromRoot(altRoot, expectedPackage, container) ?: continue
                val altSnapshot = altExtract.snapshot
                if (ScreenBillParser.isBlockedChatOrFeedWindow(altSnapshot.packageName, altSnapshot.className)) {
                    continue
                }
                val altEval = evaluateSnapshotCandidate(
                    snapshot = altSnapshot,
                    hasActivePending = hasActivePending,
                    nodeStats = altExtract.nodeStats
                )
                if (altEval.pendingContext != null && !altEval.pendingContext.isCashierStage && companionStage0 == null) {
                    companionStage0 = altEval.pendingContext
                }
                if (!shouldAllowAltWindowToPromoteOverPrimary(primaryScore, altEval.score)) {
                    continue
                }
                if (altEval.score >= SCORE_CLASSIFIED_PAGE) {
                    return SnapshotCaptureResult(
                        snapshot = altEval.snapshot,
                        nodeStats = altEval.nodeStats
                    )
                }
                if (bestEval == null || altEval.score > bestEval.score) {
                    bestEval = altEval
                }
            }
        } finally {
            altRoots.forEach { it.safeRecycle() }
        }

        val resolvedSnapshot = bestEval?.snapshot ?: primarySnapshot
        if (resolvedSnapshot != null) {
            val resolvedCompanionStage0 = if (bestEval?.score == SCORE_CASHIER_STAGE1) companionStage0 else null
            val resolvedNodeStats = bestEval?.nodeStats ?: primaryNodeStats
            return SnapshotCaptureResult(
                snapshot = resolvedSnapshot,
                companionStage0Context = resolvedCompanionStage0,
                nodeStats = resolvedNodeStats
            )
        }
        return SnapshotCaptureResult(
            snapshot = null,
            failReason = "collected=0, activePkg=$activePkg, windows=${windowList.size}"
        )
    }

    private fun evaluateSnapshotCandidate(
        snapshot: ScreenSnapshot,
        hasActivePending: Boolean,
        nodeStats: String = ""
    ): EvaluatedSnapshot {
        if (screenBillParser.classifyPage(snapshot) != ScreenPageKind.UNKNOWN) {
            return EvaluatedSnapshot(snapshot, SCORE_CLASSIFIED_PAGE, null, nodeStats)
        }
        if (hasActivePending && screenBillParser.detectCheckoutCompletionSignal(snapshot) != null) {
            return EvaluatedSnapshot(snapshot, SCORE_COMPLETION_SIGNAL, null, nodeStats)
        }
        val pendingCtx = screenBillParser.extractPendingCheckout(snapshot)
        if (pendingCtx != null) {
            val score = if (pendingCtx.isCashierStage) SCORE_CASHIER_STAGE1 else SCORE_CHECKOUT_STAGE0
            return EvaluatedSnapshot(snapshot, score, pendingCtx, nodeStats)
        }
        if (screenBillParser.isExplicitUnpaidOrFailedScreen(snapshot)) {
            return EvaluatedSnapshot(snapshot, SCORE_UNPAID_OR_FAILED, null, nodeStats)
        }
        if (screenBillParser.shouldRecordDiagnosticLog(snapshot)) {
            return EvaluatedSnapshot(snapshot, SCORE_DIAGNOSTIC_CUE, null, nodeStats)
        }
        return EvaluatedSnapshot(snapshot, SCORE_FALLBACK_WATCHED, null, nodeStats)
    }

    private fun extractSnapshotFromRoot(
        root: AccessibilityNodeInfo,
        expectedPackage: String,
        container: AppContainer
    ): RootExtractResult? {
        val resolvedPkg = root.packageName?.toString()?.takeIf { it.isNotBlank() } ?: expectedPackage
        if (resolvedPkg == packageName || !isWatchedScreenPackage(resolvedPkg, container)) {
            return null
        }
        val rootWindowId = runCatching { root.windowId }.getOrDefault(-1)
        val rootRect = Rect()
        root.getBoundsInScreen(rootRect)
        val displayMetrics = resources.displayMetrics
        val screenWidthPx = displayMetrics.widthPixels.takeIf { it > 0 } ?: rootRect.width()
        val screenHeightPx = displayMetrics.heightPixels.takeIf { it > 0 } ?: rootRect.height()
        val snapshotScreenHeightPx = rootRect.height().takeIf { it > 0 } ?: screenHeightPx

        val collected = ArrayList<String>(64)
        val collectedNodes = ArrayList<ScreenTextNode>(64)
        val counter = IntArray(2)
        collectVisibleTexts(
            node = root,
            depth = 0,
            visitedCounter = counter,
            out = collected,
            outNodes = collectedNodes,
            rect = rootRect,
            screenWidthPx = screenWidthPx,
            screenHeightPx = screenHeightPx
        )
        if (collected.isEmpty()) return null

        val cls = if (latestWindowPackage == resolvedPkg &&
            latestWindowClassName.isNotBlank() &&
            (latestWindowId == -1 || rootWindowId == latestWindowId)
        ) {
            latestWindowClassName
        } else {
            root.className?.toString().orEmpty()
        }
        val snapshot = ScreenSnapshot(
            packageName = resolvedPkg,
            className = cls,
            texts = collected,
            capturedAtMillis = System.currentTimeMillis(),
            nodes = collectedNodes,
            screenHeightPx = snapshotScreenHeightPx
        )
        val nodeStats = "visited=${counter[0]},offscreen=${counter[1]}"
        return RootExtractResult(snapshot = snapshot, nodeStats = nodeStats)
    }

    private fun collectWatchedWindowRoots(
        expectedPackage: String,
        windowList: List<AccessibilityWindowInfo>,
        excludeWindowId: Int = -1,
        container: AppContainer
    ): List<AccessibilityNodeInfo> {
        val orderedWindows = windowList.sortedByDescending { runCatching { it.layer }.getOrDefault(0) }
        val exactMatches = ArrayList<AccessibilityNodeInfo>(2)
        val otherMatches = ArrayList<AccessibilityNodeInfo>(2)
        for (window in orderedWindows) {
            if (window.type != AccessibilityWindowInfo.TYPE_APPLICATION) continue
            if (excludeWindowId != -1 && window.id == excludeWindowId) continue
            val root = runCatching { window.root }.getOrNull() ?: continue
            val pkg = root.packageName?.toString()?.trim().orEmpty()
            when {
                pkg == expectedPackage -> exactMatches.add(root)
                isWatchedScreenPackage(pkg, container) -> otherMatches.add(root)
                else -> root.safeRecycle()
            }
        }
        return exactMatches + otherMatches
    }

    private fun collectVisibleTexts(
        node: AccessibilityNodeInfo,
        depth: Int,
        visitedCounter: IntArray,
        out: MutableList<String>,
        outNodes: MutableList<ScreenTextNode>,
        rect: Rect,
        screenWidthPx: Int,
        screenHeightPx: Int
    ) {
        if (depth > MAX_TREE_DEPTH || visitedCounter[0] >= MAX_TREE_NODES) return
        visitedCounter[0]++

        // 仅跳过密码框；WebView/XWeb 容器常把父节点标为 isVisibleToUser=false，绝不能提前剪枝整棵子树
        if (node.isPassword) return

        val nodeText = node.text?.toString()?.trim().orEmpty()
        val nodeDesc = node.contentDescription?.toString()?.trim().orEmpty()
        if (nodeText.isNotEmpty() || nodeDesc.isNotEmpty()) {
            node.getBoundsInScreen(rect)
            val isOffscreenNode = screenWidthPx > 0 &&
                screenHeightPx > 0 &&
                rect.width() > 0 &&
                rect.height() > 0 &&
                (rect.right <= 0 ||
                    rect.left >= screenWidthPx ||
                    rect.bottom <= 0 ||
                    rect.top >= screenHeightPx * 2)
            if (isOffscreenNode) {
                visitedCounter[1]++
            } else {
                val visibleToUser = node.isVisibleToUser
                if (nodeText.isNotEmpty()) {
                    val lastNode = outNodes.lastOrNull()
                    if (lastNode != null && lastNode.text == nodeText) {
                        if (!lastNode.isVisibleToUser && visibleToUser) {
                            outNodes[outNodes.lastIndex] = lastNode.copy(
                                topPx = rect.top,
                                heightPx = rect.height().coerceAtLeast(0),
                                isContentDesc = false,
                                isVisibleToUser = true
                            )
                        }
                    } else {
                        out.add(nodeText)
                        outNodes.add(
                            ScreenTextNode(
                                text = nodeText,
                                topPx = rect.top,
                                heightPx = rect.height().coerceAtLeast(0),
                                isContentDesc = false,
                                isVisibleToUser = visibleToUser
                            )
                        )
                    }
                }
                if (nodeDesc.isNotEmpty() && nodeDesc != nodeText) {
                    val lastNode = outNodes.lastOrNull()
                    if (lastNode != null && lastNode.text == nodeDesc) {
                        if (!lastNode.isVisibleToUser && visibleToUser) {
                            outNodes[outNodes.lastIndex] = lastNode.copy(
                                topPx = rect.top,
                                heightPx = rect.height().coerceAtLeast(0),
                                isContentDesc = true,
                                isVisibleToUser = true
                            )
                        }
                    } else {
                        out.add(nodeDesc)
                        outNodes.add(
                            ScreenTextNode(
                                text = nodeDesc,
                                topPx = rect.top,
                                heightPx = rect.height().coerceAtLeast(0),
                                isContentDesc = true,
                                isVisibleToUser = visibleToUser
                            )
                        )
                    }
                }
            }
        }

        val childCount = node.childCount
        for (i in 0 until childCount) {
            if (visitedCounter[0] >= MAX_TREE_NODES) break
            val child = runCatching { node.getChild(i) }.getOrNull() ?: continue
            try {
                collectVisibleTexts(
                    node = child,
                    depth = depth + 1,
                    visitedCounter = visitedCounter,
                    out = out,
                    outNodes = outNodes,
                    rect = rect,
                    screenWidthPx = screenWidthPx,
                    screenHeightPx = screenHeightPx
                )
            } finally {
                child.safeRecycle()
            }
        }
    }

    private fun tryAcquireDispatchSlot(
        pkg: String,
        dedupKey: String,
        rawKey: String,
        nowMillis: Long,
        cooldownMillis: Long
    ): Boolean = synchronized(cacheLock) {
        if (lastActivePackage == pkg &&
            lastActiveDedupKey == dedupKey &&
            !isActiveTrackingStale(lastActiveRawAt, nowMillis)
        ) {
            lastActiveRawKey = rawKey
            lastActiveRawAt = nowMillis
            return false
        }
        val expiresAt = recentPageCache[dedupKey]
        if (expiresAt != null && nowMillis < expiresAt) {
            lastActivePackage = pkg
            lastActiveDedupKey = dedupKey
            lastActiveRawKey = rawKey
            lastActiveRawAt = nowMillis
            return false
        }
        recentPageCache[dedupKey] = nowMillis + cooldownMillis
        lastActivePackage = pkg
        lastActiveDedupKey = dedupKey
        lastActiveRawKey = rawKey
        lastActiveRawAt = nowMillis
        true
    }

    private fun maybeExtendSuppressedOrderCooldown(
        pageKind: ScreenPageKind,
        status: String?,
        dedupKey: String,
        capturedAtMillis: Long
    ) {
        if (pageKind == ScreenPageKind.ORDER_DETAIL &&
            (status == ParseStatus.MERGED_DEDUP || status == ParseStatus.IGNORED)
        ) {
            val targetExpiry = capturedAtMillis + ORDER_DETAIL_SUPPRESSED_COOLDOWN_MILLIS
            synchronized(cacheLock) {
                val currentExpiry = recentPageCache[dedupKey] ?: 0L
                if (targetExpiry > currentExpiry) {
                    recentPageCache[dedupKey] = targetExpiry
                }
            }
        }
    }

    private fun tryAcquireDiagnosticSlot(
        dedupKey: String,
        nowMillis: Long,
        cooldownMillis: Long
    ): Boolean = synchronized(cacheLock) {
        val prevAt = recentDiagCache[dedupKey]
        if (prevAt != null && (nowMillis - prevAt) < cooldownMillis) {
            return false
        }
        recentDiagCache[dedupKey] = nowMillis
        true
    }

    private fun releaseDiagnosticSlot(dedupKey: String) {
        synchronized(cacheLock) {
            recentDiagCache.remove(dedupKey)
        }
    }

    private fun releaseDispatchSlot(pkg: String, dedupKey: String) {
        synchronized(cacheLock) {
            recentPageCache.remove(dedupKey)
            if (lastActivePackage == pkg && lastActiveDedupKey == dedupKey) {
                lastActiveDedupKey = ""
                lastActiveRawKey = ""
                lastActiveRawAt = 0L
            }
        }
    }

    private fun buildServiceDedupKey(
        snapshot: ScreenSnapshot,
        outcome: ScreenParseOutcome
    ): String {
        val cleanOrderNo = outcome.orderNo.trim()
        if (cleanOrderNo.isNotBlank()) {
            return "ORDER:$cleanOrderNo"
        }
        val draft = outcome.draft
        if (draft != null &&
            (outcome.pageKind == ScreenPageKind.PAY_SUCCESS || outcome.pageKind == ScreenPageKind.ORDER_DETAIL)
        ) {
            val normalizedMerchant = normalizeMerchantForCooldown(draft.merchant)
            return "${outcome.pageKind.name}:${snapshot.packageName}:${draft.type}:${draft.origCurrency}:${draft.origAmountMicros}:$normalizedMerchant"
        }
        return outcome.dedupFingerprint.ifBlank {
            "${outcome.pageKind.name}|${snapshot.packageName}|${outcome.ignoredReason}|${outcome.summaryText.hashCode()}"
        }
    }

    private fun normalizeMerchantForCooldown(raw: String): String =
        normalizeMerchantForMatch(raw)

    @Suppress("DEPRECATION")
    private fun AccessibilityNodeInfo.safeRecycle() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            runCatching { recycle() }
        }
    }

    private fun shouldSuppressChatOrServiceIgnoredLog(
        snapshot: ScreenSnapshot,
        reason: String
    ): Boolean = reason == "聊天或服务号对话框不触发" &&
        !ScreenBillParser.isWeChatStrictPayWindowClass(snapshot.packageName, snapshot.className)

    private fun debugLog(msg: String) {
        if (BuildConfig.DEBUG) {
            Log.d(TAG, msg)
        }
    }

    companion object {
        private const val TAG = "KairoA11y"
        private const val PKG_ALIPAY = "com.eg.android.AlipayGphone"
        private const val PKG_TAOBAO = "com.taobao.taobao"
        private const val PKG_WECHAT = "com.tencent.mm"
        private const val EMPTY_SECURE_WINDOW_REASON =
            "支付或结账窗口节点采集为空（可能受系统安全窗口 FLAG_SECURE 限制）"
        private val WINDOW_STATE_RETRY_DELAYS = longArrayOf(60L, 220L, 500L, 900L, 1500L)
        private val CONTENT_OR_SCROLL_RETRY_DELAYS = longArrayOf(60L, 260L, 650L)
        private val ACTIVE_STAGE1_RETRY_DELAYS = longArrayOf(40L, 120L, 150L, 180L, 220L, 260L, 350L)
        private const val STAGE1_CONTENT_POKE_THROTTLE_MS = 120L
        private const val ECOMMERCE_CONTENT_THROTTLE_MS = 800L
        private const val TRAILING_RESCAN_DELAY_MS = 180L
        private const val MAX_TREE_NODES = 2500
        private const val MAX_TREE_DEPTH = 48
        private const val MAX_LRU_ENTRIES = 200
        private const val MAX_DIAG_CACHE_ENTRIES = 64
        private const val SAME_PAGE_COOLDOWN_MILLIS = 15_000L
        private const val PAY_SUCCESS_COOLDOWN_MILLIS = 120_000L
        private const val ORDER_DETAIL_SUPPRESSED_COOLDOWN_MILLIS = 300_000L
        private const val DIAG_DEBUG_COOLDOWN_MILLIS = 5_000L
        internal const val PENDING_DIAG_AUTO_FLUSH_DELAY_MS = 2_500L
        internal const val ACTIVE_WINDOW_IDLE_RESET_MS = 12_000L

        internal const val SCORE_CLASSIFIED_PAGE = 500
        internal const val SCORE_COMPLETION_SIGNAL = 400
        internal const val SCORE_CASHIER_STAGE1 = 300
        internal const val SCORE_CHECKOUT_STAGE0 = 200
        internal const val SCORE_UNPAID_OR_FAILED = 150
        internal const val SCORE_DIAGNOSTIC_CUE = 100
        internal const val SCORE_FALLBACK_WATCHED = 10

        internal fun shouldAllowAltWindowToPromoteOverPrimary(
            primaryScore: Int?,
            altScore: Int
        ): Boolean {
            if (primaryScore == SCORE_CASHIER_STAGE1) return false
            return primaryScore == null || altScore > primaryScore
        }

        private val FAST_PATH_PAY_SUCCESS_PHRASES = listOf(
            "付款成功", "支付成功", "支付已完成", "交易成功"
        )
        private val FAST_PATH_FORBIDDEN_PHRASES = listOf(
            "待付款", "未支付", "支付失败", "付款失败", "已取消", "取消",
            "重试", "校验指纹", "验证指纹", "?", "？", "如何", "怎么", "未完成"
        )

        internal fun extractStrongPaySuccessEventTexts(
            eventTexts: List<String>,
            contentDescription: String?
        ): List<String> {
            val lines = LinkedHashSet<String>()
            for (raw in eventTexts) {
                for (line in raw.lineSequence()) {
                    val trimmed = line.trim()
                    if (trimmed.isNotEmpty()) {
                        lines.add(trimmed)
                    }
                }
            }
            if (!contentDescription.isNullOrBlank()) {
                for (line in contentDescription.lineSequence()) {
                    val trimmed = line.trim()
                    if (trimmed.isNotEmpty()) {
                        lines.add(trimmed)
                    }
                }
            }
            if (lines.isEmpty()) return emptyList()
            val hasStrongSuccess = lines.any { line ->
                FAST_PATH_PAY_SUCCESS_PHRASES.any { phrase -> line.contains(phrase) }
            }
            if (!hasStrongSuccess) return emptyList()
            val hasForbidden = lines.any { line ->
                FAST_PATH_FORBIDDEN_PHRASES.any { forbidden -> line.contains(forbidden) }
            }
            if (hasForbidden) return emptyList()
            return lines.toList()
        }

        internal fun isFullScreenContainerSwitch(isFullScreen: Boolean, cls: String): Boolean {
            if (!isFullScreen || cls.isBlank()) return false
            return !cls.endsWith("Dialog", ignoreCase = true) &&
                !cls.endsWith("PopupWindow", ignoreCase = true) &&
                !cls.endsWith("Toast", ignoreCase = true)
        }

        internal fun resolveNextTrackedWindowClass(
            packageName: String,
            currentTrackedClass: String,
            eventClassName: String,
            windowChanged: Boolean,
            isFullScreen: Boolean
        ): String {
            val cls = eventClassName.trim()
            if (isWindowClassCandidate(cls) ||
                (packageName.equals(PKG_WECHAT, ignoreCase = true) &&
                    cls.endsWith("Dialog", ignoreCase = true) &&
                    ScreenBillParser.isWeChatStrictPayWindowClass(packageName, cls))
            ) {
                return cls
            }
            if (windowChanged || isFullScreenContainerSwitch(isFullScreen, cls)) {
                return ""
            }
            if (packageName.equals(PKG_WECHAT, ignoreCase = true) &&
                isFullScreen &&
                cls.endsWith("Dialog", ignoreCase = true) &&
                ScreenBillParser.isBlockedChatOrFeedWindow(packageName, currentTrackedClass)
            ) {
                return ""
            }
            return currentTrackedClass
        }

        internal fun isWindowClassCandidate(cls: String): Boolean {
            if (cls.isBlank()) return false
            if (cls.startsWith("android.widget.") ||
                cls.startsWith("android.view.")
            ) {
                return false
            }
            if (cls.startsWith("androidx.") && !cls.endsWith("Activity")) {
                return false
            }
            if (cls.endsWith("Dialog", ignoreCase = true) ||
                cls.endsWith("PopupWindow", ignoreCase = true) ||
                cls.endsWith("Toast", ignoreCase = true)
            ) {
                return false
            }
            return true
        }

        internal fun computeEffectiveWatchedPackages(
            selfPackageName: String,
            settings: AppSettings?,
            dynamicOcrPackages: Set<String>
        ): Set<String> {
            if (settings?.accessibilityCaptureEnabled == false) {
                return setOf(selfPackageName)
            }
            if (settings != null &&
                !settings.accessibilityPaySuccessEnabled &&
                !settings.accessibilityBillDetailEnabled &&
                !settings.accessibilityOrderDetailEnabled &&
                !settings.accessibilityDiagnosticCaptureEnabled
            ) {
                return setOf(selfPackageName)
            }
            val base = (ScreenBillParser.watchedExactPackages() + dynamicOcrPackages)
                .map { it.trim() }
                .filter { it.isNotEmpty() && !it.equals(selfPackageName, ignoreCase = true) }
                .toMutableSet()
            if (settings != null &&
                !settings.accessibilityOrderDetailEnabled &&
                !settings.accessibilityPaySuccessEnabled &&
                !settings.accessibilityDiagnosticCaptureEnabled
            ) {
                val ecommerceLower = ScreenBillParser.ecommerceOnlyPackages()
                    .map { it.trim().lowercase(Locale.ROOT) }
                    .toSet()
                base.removeAll { it.lowercase(Locale.ROOT) in ecommerceLower }
            }
            return if (base.isEmpty()) setOf(selfPackageName) else base.toSortedSet()
        }

        internal fun isActiveTrackingStale(
            lastActivityAtMillis: Long,
            nowMillis: Long,
            idleResetMillis: Long = ACTIVE_WINDOW_IDLE_RESET_MS
        ): Boolean = lastActivityAtMillis > 0L &&
            idleResetMillis > 0L &&
            (nowMillis - lastActivityAtMillis) >= idleResetMillis

        internal fun shouldResetActiveWindowOnEvent(
            lastWatchedEventAtMillis: Long,
            nowMillis: Long,
            lastWindowPackage: String,
            currentPackage: String,
            idleResetMillis: Long = ACTIVE_WINDOW_IDLE_RESET_MS
        ): Boolean {
            if (lastWindowPackage.isBlank()) return false
            if (lastWindowPackage != currentPackage) return true
            return isActiveTrackingStale(lastWatchedEventAtMillis, nowMillis, idleResetMillis)
        }

        internal fun shouldDropNonStage1EcommerceEvent(
            packageName: String,
            eventType: Int,
            isStage1Active: Boolean,
            isDiagnosticCaptureEnabled: Boolean,
            nowMillis: Long,
            lastContentScanAtMillis: Long
        ): Boolean {
            if (!ScreenBillParser.isEcommerceOrDeliveryPackage(packageName) ||
                isStage1Active ||
                isDiagnosticCaptureEnabled
            ) {
                return false
            }
            if (eventType == AccessibilityEvent.TYPE_VIEW_SCROLLED) {
                return true
            }
            if (eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED &&
                lastContentScanAtMillis > 0L &&
                (nowMillis - lastContentScanAtMillis) < ECOMMERCE_CONTENT_THROTTLE_MS
            ) {
                return true
            }
            return false
        }
    }
}
