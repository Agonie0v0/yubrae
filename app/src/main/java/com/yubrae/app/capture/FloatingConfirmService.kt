package com.yubrae.app.capture

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.WindowInsets
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.Toast
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.yubrae.app.BuildConfig
import com.yubrae.app.MainActivity
import com.yubrae.app.R
import com.yubrae.app.core.contract.IntentConstants
import com.yubrae.app.core.contract.ParsedBillDraft
import com.yubrae.app.core.contract.RecordTransactionRequest
import com.yubrae.app.core.model.CurrencyCatalog
import com.yubrae.app.core.model.MoneyAmount
import com.yubrae.app.data.db.AccountEntity
import com.yubrae.app.data.db.CaptureChannel
import com.yubrae.app.data.db.CategoryEntity
import com.yubrae.app.data.db.LedgerEntity
import com.yubrae.app.data.db.ReimburseStatus
import com.yubrae.app.data.db.TagEntity
import com.yubrae.app.data.db.TagTextCodec
import com.yubrae.app.data.db.TransactionEntity
import com.yubrae.app.data.db.TransactionStatus
import com.yubrae.app.data.db.TransactionType
import com.yubrae.app.data.prefs.AppSettings
import com.yubrae.app.data.prefs.ThemeMode
import com.yubrae.app.ui.components.CartoonCategoryIcons
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 悬浮窗自动记账确认卡片服务（底部单手热区 Compose 重构版）：
 * - 默认贴合屏幕底部弹出（单手大拇指热区），支持精简确认态与完整编辑态自由切换；
 * - 复用手记同源多色卡通图标、智能常用分类推荐、搜索与就地新建分类、分组标签与搜索即新建；
 * - 全部钻取子视图在卡片内部完成（零系统 Dialog/DropdownMenu），彻底避免 Service Token 崩溃；
 * - 默认携带 FLAG_NOT_FOCUSABLE 不抢微信/支付宝焦点，点击输入时按需切焦点拉起软键盘，完成/点击外部/返回键自动归还焦点；
 * - 无悬浮窗权限或后台受限时自动优雅降级为系统通知。
 */
class FloatingConfirmService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var windowManager: WindowManager? = null
    private var overlayWrapper: OverlayWrapperLayout? = null
    private var overlayLayoutParams: WindowManager.LayoutParams? = null
    private var overlayComposeOwner: OverlayComposeOwner? = null
    private var loadJob: Job? = null
    private var countdownJob: Job? = null
    private var previewJob: Job? = null

    private var windowFocusableForIme: Boolean = false
    private var activeUiState: FloatingEditorUiState? = null
    private var activeInitialSnapshot: FloatingEditSnapshot? = null
    private var isSubmittingCurrentAction: Boolean = false
    private val queueCoordinator = FloatingConfirmQueueCoordinator()
    private val inFlightConfirmJobs = LinkedHashSet<Job>()

    private data class LoadedContext(
        val settings: AppSettings,
        val tx: TransactionEntity?,
        val accounts: List<AccountEntity>,
        val categories: List<CategoryEntity>,
        val ledgers: List<LedgerEntity>,
        val ledgerId: Long,
        val tags: List<TagEntity>,
        val recentTransactions: List<TransactionEntity>
    )

    private class OverlayComposeOwner :
        LifecycleOwner,
        SavedStateRegistryOwner,
        ViewModelStoreOwner {
        private val lifecycleRegistry = LifecycleRegistry(this)
        private val savedStateController = SavedStateRegistryController.create(this)
        private val store = ViewModelStore()

        override val lifecycle: Lifecycle
            get() = lifecycleRegistry

        override val savedStateRegistry: SavedStateRegistry
            get() = savedStateController.savedStateRegistry

        override val viewModelStore: ViewModelStore
            get() = store

        fun onAttach() {
            savedStateController.performAttach()
            savedStateController.performRestore(null)
            lifecycleRegistry.currentState = Lifecycle.State.CREATED
            lifecycleRegistry.currentState = Lifecycle.State.STARTED
            lifecycleRegistry.currentState = Lifecycle.State.RESUMED
        }

        fun onDetach() {
            runCatching {
                lifecycleRegistry.currentState = Lifecycle.State.DESTROYED
            }
            store.clear()
        }
    }

    private class OverlayWrapperLayout(
        context: Context,
        private val onOutsideTouch: () -> Unit,
        private val onBackPressedWhileFocusable: () -> Boolean,
        private val onWindowFocusGained: () -> Unit,
        private val onWindowFocusLost: () -> Unit
    ) : FrameLayout(context) {

        override fun onTouchEvent(event: MotionEvent?): Boolean {
            if (event?.action == MotionEvent.ACTION_OUTSIDE) {
                onOutsideTouch()
            }
            return super.onTouchEvent(event)
        }

        override fun dispatchKeyEvent(event: KeyEvent?): Boolean {
            if (event?.keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) {
                if (onBackPressedWhileFocusable()) {
                    return true
                }
            }
            return super.dispatchKeyEvent(event)
        }

        override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
            super.onWindowFocusChanged(hasWindowFocus)
            if (hasWindowFocus) {
                onWindowFocusGained()
            } else {
                onWindowFocusLost()
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        CaptureRuntimeHelper.ensureNotificationChannels(this)

        val asForeground = intent?.getBooleanExtra(EXTRA_AS_FOREGROUND, false) == true
        if (asForeground) {
            startSafeForeground()
        }

        val isPreview = intent?.getBooleanExtra(EXTRA_PREVIEW_MODE, false) == true
        val txId = intent?.getLongExtra(EXTRA_TX_ID, -1L) ?: -1L
        if (!isPreview && txId <= 0L) {
            debugWarn("onStartCommand: invalid txId=$txId")
            if (!queueCoordinator.hasPendingWork()) {
                stopSelfCleanly()
            }
            return START_NOT_STICKY
        }

        val payload = OverlayPayload(
            transactionId = txId,
            type = intent?.getStringExtra(EXTRA_TYPE) ?: TransactionType.EXPENSE,
            origAmountMicros = intent?.getLongExtra(EXTRA_AMOUNT_MICROS, 0L) ?: 0L,
            origCurrency = intent?.getStringExtra(EXTRA_CURRENCY) ?: "CNY",
            merchant = intent?.getStringExtra(EXTRA_MERCHANT).orEmpty(),
            categoryName = intent?.getStringExtra(EXTRA_CATEGORY).orEmpty(),
            accountName = intent?.getStringExtra(EXTRA_ACCOUNT_NAME).orEmpty(),
            parserUsed = intent?.getStringExtra(EXTRA_PARSER_USED).orEmpty(),
            autoConfirmSeconds = if (isPreview) 0 else (intent?.getIntExtra(EXTRA_AUTO_CONFIRM_SECONDS, 8) ?: 8),
            accountAmountMicros = intent?.getLongExtra(EXTRA_ACCOUNT_AMOUNT_MICROS, 0L) ?: 0L,
            accountCurrency = intent?.getStringExtra(EXTRA_ACCOUNT_CURRENCY).orEmpty(),
            sourceBadge = intent?.getStringExtra(EXTRA_SOURCE_BADGE).orEmpty(),
            isPreviewMode = isPreview
        )

        if (!Settings.canDrawOverlays(this)) {
            debugWarn("onStartCommand: overlay permission missing, fallback notif tx=$txId")
            if (!isPreview) {
                postFallbackNotification(this, payload)
            }
            val currentActive = queueCoordinator.currentActivePayload()
            if (currentActive != null && !currentActive.isPreviewMode && currentActive.transactionId > 0L && currentActive.transactionId != payload.transactionId) {
                postFallbackNotification(this, currentActive)
            }
            queueCoordinator.drainRemainingRealPayloadsExcludingActive()
                .filter { it.transactionId != payload.transactionId }
                .forEach { postFallbackNotification(this, it) }
            stopSelfCleanly()
            return START_NOT_STICKY
        }

        val decision = queueCoordinator.onIncoming(
            incoming = payload,
            isCurrentBeingEdited = isCurrentOverlayBeingEdited()
        )
        decision.txIdsToAutoConfirm.forEach { oldTxId ->
            debugLog("onStartCommand: auto-confirm superseded tx=$oldTxId before tx=$txId")
            autoConfirmInBackground(oldTxId)
        }

        when (decision.action) {
            FloatingConfirmIncomingAction.IGNORE_KEEP_CURRENT -> {
                debugLog("onStartCommand: keep current editing overlay, ignore incoming tx=$txId preview=$isPreview")
            }
            FloatingConfirmIncomingAction.ENQUEUE_WHILE_EDITING -> {
                debugLog("onStartCommand: enqueued tx=$txId while user is editing active overlay")
            }
            FloatingConfirmIncomingAction.SHOW_IMMEDIATELY -> {
                val target = decision.payloadToShow ?: payload
                loadAndShowPayload(target)
            }
        }

        return START_NOT_STICKY
    }

    /**
     * Android 15 (API 35) `dataSync` 前台服务超时回调：
     * 必须尽快清理悬浮窗、优雅处理待确认账单（自动确认或转系统通知）并立即调用 `stopSelf(startId)`，
     * 避免系统抛出 `RemoteServiceException`。
     * 不调用 `super.onTimeout` 以兼容 Android 8-14 运行时（父类 API < 35 无该重载）。
     */
    override fun onTimeout(startId: Int, fgsType: Int) {
        debugWarn("onTimeout: startId=$startId fgsType=$fgsType")
        loadJob?.cancel()
        countdownJob?.cancel()
        previewJob?.cancel()

        val plan = queueCoordinator.drainForTimeout(isCurrentBeingEdited = isCurrentOverlayBeingEdited())
        removeOverlayView()
        isSubmittingCurrentAction = false

        val appCtx = applicationContext
        plan.payloadsToNotify.forEach { payload ->
            postFallbackNotification(appCtx, payload)
        }
        if (plan.payloadsToAutoConfirm.isNotEmpty()) {
            val ledgerService = CaptureRuntimeHelper.ledgerServiceOrNull(appCtx)
            if (ledgerService != null) {
                // Service 即将立刻 stopSelf，独立短生命周期 IO 协程避免随 serviceScope 取消而丢失确认
                CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                    for (payload in plan.payloadsToAutoConfirm) {
                        val confirmed = runCatching {
                            ledgerService.confirmTransaction(payload.transactionId).isSuccess
                        }.getOrDefault(false)
                        if (!confirmed) {
                            debugWarn("onTimeout: auto-confirm failed tx=${payload.transactionId}, fallback notif")
                            postFallbackNotification(appCtx, payload)
                        }
                    }
                }
            } else {
                plan.payloadsToAutoConfirm.forEach { payload ->
                    postFallbackNotification(appCtx, payload)
                }
            }
        }

        runCatching { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE) }
        stopSelf(startId)
    }

    override fun onDestroy() {
        loadJob?.cancel()
        previewJob?.cancel()
        countdownJob?.cancel()
        queueCoordinator.clear()
        isSubmittingCurrentAction = false
        removeOverlayView()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun isCurrentOverlayBeingEdited(): Boolean {
        if (isSubmittingCurrentAction) return true
        val state = activeUiState ?: return false
        if (state.isPreviewMode) return false
        return state.countdownPaused ||
            state.imeFocused ||
            state.subPage != OverlaySubPage.MAIN ||
            (!state.initialExpanded && state.isExpanded)
    }

    private fun autoConfirmInBackground(txId: Long) {
        if (txId <= 0L) return
        val appCtx = applicationContext
        val job = serviceScope.launch(Dispatchers.IO) {
            withContext(NonCancellable) {
                runCatching {
                    CaptureRuntimeHelper.ledgerServiceOrNull(appCtx)?.confirmTransaction(txId)
                }.onFailure { err ->
                    debugWarn("autoConfirmInBackground failed tx=$txId: ${err.message}")
                }
            }
        }
        inFlightConfirmJobs.add(job)
        job.invokeOnCompletion { inFlightConfirmJobs.remove(job) }
    }

    private fun loadAndShowPayload(payload: OverlayPayload) {
        loadJob?.cancel()
        countdownJob?.cancel()
        previewJob?.cancel()
        isSubmittingCurrentAction = false

        val isPreview = payload.isPreviewMode
        val txId = payload.transactionId
        loadJob = serviceScope.launch {
            val loaded = withContext(Dispatchers.IO) {
                val container = CaptureRuntimeHelper.containerOrNull(applicationContext)
                val settings = runCatching { container?.settingsStore?.getSnapshot() }.getOrNull() ?: AppSettings()
                val db = container?.database
                val tx = if (isPreview) null else runCatching { db?.transactionDao()?.getById(txId) }.getOrNull()
                val allAccounts = runCatching { db?.accountDao()?.getAll() }.getOrNull().orEmpty()
                val activeAccounts = allAccounts.filter { !it.archived }.ifEmpty { allAccounts }
                val categories = runCatching { db?.categoryDao()?.getAll() }.getOrNull().orEmpty()
                val allLedgers = runCatching { db?.ledgerDao()?.getAll() }.getOrNull().orEmpty()
                val activeLedgers = allLedgers.filter { !it.archived }.ifEmpty { allLedgers }
                val tags = runCatching { db?.tagDao()?.getAll() }.getOrNull().orEmpty()
                val ledgerId = tx?.ledgerId?.takeIf { id -> activeLedgers.any { it.id == id } }
                    ?: settings.activeLedgerId.takeIf { id -> activeLedgers.any { it.id == id } }
                    ?: activeLedgers.firstOrNull()?.id ?: 1L
                val recentTxs = runCatching {
                    db?.transactionDao()?.getRecentConfirmed(ledgerId, System.currentTimeMillis(), 300)
                }.getOrNull().orEmpty()
                LoadedContext(settings, tx, activeAccounts, categories, activeLedgers, ledgerId, tags, recentTxs)
            }

            val currentState = activeUiState
            if (!isPreview &&
                overlayWrapper?.isAttachedToWindow == true &&
                currentState != null &&
                currentState.txId == txId
            ) {
                if (isCurrentOverlayBeingEdited()) {
                    debugLog("loadAndShowPayload: user entered editing during load, keep current overlay tx=$txId")
                    return@launch
                }
                val refreshed = FloatingConfirmInPlaceRefreshPolicy.resolveRefreshedFields(
                    payload = payload,
                    latestDbTx = loaded.tx,
                    accounts = loaded.accounts,
                    categories = loaded.categories,
                    ledgerId = loaded.ledgerId
                )
                currentState.type = refreshed.type
                currentState.origAmountMicros = refreshed.origAmountMicros
                currentState.origCurrency = refreshed.origCurrency
                currentState.accountId = refreshed.accountId
                currentState.toAccountId = refreshed.toAccountId
                currentState.categoryId = refreshed.categoryId
                currentState.ledgerId = refreshed.ledgerId.takeIf { id ->
                    loaded.ledgers.any { it.id == id }
                } ?: loaded.ledgerId
                currentState.merchant = refreshed.merchant
                currentState.note = refreshed.note
                currentState.tags = refreshed.tags
                currentState.reimburseStatus = refreshed.reimburseStatus
                currentState.excludeFromStats = refreshed.excludeFromStats
                currentState.excludeFromBudget = refreshed.excludeFromBudget
                currentState.preserveInitialRate = refreshed.preserveInitialRate
                currentState.previewAccountAmountMicros = refreshed.accountAmountMicros
                currentState.previewAccountCurrency = refreshed.accountCurrency
                currentState.previewRateToAccountMicros = refreshed.rateToAccountMicros
                currentState.accounts = loaded.accounts
                currentState.categories = loaded.categories
                currentState.ledgers = loaded.ledgers
                currentState.availableTags = loaded.tags
                currentState.recentTransactions = loaded.recentTransactions
                currentState.remainingSeconds = payload.autoConfirmSeconds.coerceAtLeast(0)

                activeInitialSnapshot = captureEditSnapshot(currentState)
                triggerPreviewConversion(currentState, loaded.settings)
                startCountdownIfNeeded(currentState, payload.autoConfirmSeconds)
                preloadOverlayIconsAsync(loaded)
                debugLog("loadAndShowPayload: refreshed overlay in-place tx=$txId amount=${currentState.origAmountMicros}")
                return@launch
            }

            val shown = showInteractiveOverlay(payload, loaded)
            if (!shown) {
                debugWarn("loadAndShowPayload: showInteractiveOverlay failed, fallback notif tx=$txId")
                if (!isPreview) {
                    postFallbackNotification(this@FloatingConfirmService, payload)
                }
                queueCoordinator.drainRemainingRealPayloadsExcludingActive()
                    .forEach { queued -> postFallbackNotification(this@FloatingConfirmService, queued) }
                stopSelfCleanly()
            } else {
                debugLog("loadAndShowPayload: compose overlay shown tx=$txId preview=$isPreview")
                preloadOverlayIconsAsync(loaded)
            }
        }
    }

    private fun preloadOverlayIconsAsync(loaded: LoadedContext) {
        val isDark = when (loaded.settings.themeMode) {
            ThemeMode.DARK -> true
            ThemeMode.LIGHT -> false
            ThemeMode.SYSTEM ->
                (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        }
        val iconKeys = buildList(loaded.categories.size + loaded.tags.size) {
            for (cat in loaded.categories) {
                if (cat.icon.isNotBlank()) add(cat.icon)
            }
            for (tag in loaded.tags) {
                if (tag.icon.isNotBlank()) add(tag.icon)
            }
        }
        if (iconKeys.isEmpty()) return
        serviceScope.launch(Dispatchers.Default) {
            runCatching { CartoonCategoryIcons.preload(iconKeys, isDark) }
        }
    }

    private fun advanceQueueOrStop() {
        isSubmittingCurrentAction = false
        val next = queueCoordinator.onCurrentFinished()
        if (next != null) {
            debugLog("advanceQueueOrStop: showing next queued tx=${next.transactionId}")
            loadAndShowPayload(next)
        } else {
            stopSelfCleanly()
        }
    }

    private fun startSafeForeground() {
        val notif = NotificationCompat.Builder(this, CaptureRuntimeHelper.CHANNEL_CAPTURE_FGS)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("余白自动记账")
            .setContentText("正在显示记账确认悬浮卡片")
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .build()

        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceCompat.startForeground(
                    this,
                    NOTIF_ID_FGS,
                    notif,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                )
            } else {
                startForeground(NOTIF_ID_FGS, notif)
            }
        }
    }

    private fun buildInitialUiState(payload: OverlayPayload, loaded: LoadedContext): FloatingEditorUiState {
        val tx = loaded.tx
        val resolved = FloatingConfirmInPlaceRefreshPolicy.resolveRefreshedFields(
            payload = payload,
            latestDbTx = tx,
            accounts = loaded.accounts,
            categories = loaded.categories,
            ledgerId = loaded.ledgerId
        )
        val resolvedLedgerId = resolved.ledgerId.takeIf { id ->
            loaded.ledgers.any { it.id == id }
        } ?: loaded.ledgerId

        return FloatingEditorUiState(
            txId = payload.transactionId,
            isPreviewMode = payload.isPreviewMode,
            sourceBadge = payload.sourceBadge,
            fallbackCategoryName = payload.categoryName,
            fallbackAccountName = payload.accountName,
            initialType = resolved.type,
            initialOrigAmountMicros = resolved.origAmountMicros,
            initialOrigCurrency = resolved.origCurrency,
            initialAccountId = resolved.accountId,
            initialToAccountId = resolved.toAccountId,
            initialCategoryId = resolved.categoryId,
            initialLedgerId = resolvedLedgerId,
            initialMerchant = resolved.merchant,
            initialNote = resolved.note,
            initialReimburseStatus = resolved.reimburseStatus,
            initialExcludeFromStats = resolved.excludeFromStats,
            initialExcludeFromBudget = resolved.excludeFromBudget,
            timestamp = tx?.timestamp ?: System.currentTimeMillis(),
            sourceType = tx?.sourceType ?: CaptureChannel.AUTO_ACCOUNTING,
            rawEventId = tx?.rawEventId,
            initialTags = resolved.tags,
            attachmentPaths = tx?.attachmentPaths.orEmpty(),
            refundOfTxId = tx?.refundOfTxId,
            reimbursedTxId = tx?.reimbursedTxId,
            initialPreserveRate = resolved.preserveInitialRate,
            initialAccountAmountMicros = resolved.accountAmountMicros,
            initialAccountCurrency = resolved.accountCurrency,
            initialRateToAccountMicros = tx?.rateToAccountMicros?.takeIf { it > 0L },
            initialPreviewAmountMicros = resolved.accountAmountMicros,
            initialPreviewCurrency = resolved.accountCurrency,
            initialPreviewRateMicros = resolved.rateToAccountMicros,
            initialExpanded = payload.isPreviewMode || loaded.settings.floatingRichEditorEnabled,
            initialRemainingSeconds = payload.autoConfirmSeconds,
            initialAccounts = loaded.accounts,
            initialCategories = loaded.categories,
            initialLedgers = loaded.ledgers,
            initialTagsList = loaded.tags,
            initialRecentTransactions = loaded.recentTransactions
        )
    }

    private fun showInteractiveOverlay(payload: OverlayPayload, loaded: LoadedContext): Boolean {
        removeOverlayView()
        val wm = getSystemService(Context.WINDOW_SERVICE) as? WindowManager
        if (wm == null) {
            debugWarn("showInteractiveOverlay: WindowManager is null tx=${payload.transactionId}")
            return false
        }
        windowManager = wm
        windowFocusableForIme = false

        val state = buildInitialUiState(payload, loaded)
        activeUiState = state
        activeInitialSnapshot = captureEditSnapshot(state)

        val owner = OverlayComposeOwner().apply { onAttach() }
        overlayComposeOwner = owner

        val composeView = ComposeView(this).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            setViewTreeLifecycleOwner(owner)
            setViewTreeSavedStateRegistryOwner(owner)
            setViewTreeViewModelStoreOwner(owner)
            setContent {
                FloatingConfirmOverlayRoot(
                    settings = loaded.settings,
                    state = state,
                    onUserInteracted = { pauseCountdownForUserInteraction(state) },
                    onRequestImeFocus = { setWindowFocusable(true) },
                    onReleaseImeFocus = { releaseImeFocus() },
                    onTypeOrAmountOrAccountChanged = { triggerPreviewConversion(state, loaded.settings) },
                    onCreateCategory = { entity -> createCategoryInOverlay(state, entity) },
                    onCreateTag = { name, groupName, colorHex, icon ->
                        createTagInOverlay(state, name, groupName, colorHex, icon)
                    },
                    onQuickConfirm = { performQuickConfirmAndDismiss(state) },
                    onSaveConfirm = { performSaveConfirmAndDismiss(state) },
                    onDelete = { performDeleteAndDismiss(state) },
                    onDismissOnly = {
                        countdownJob?.cancel()
                        advanceQueueOrStop()
                    }
                )
            }
        }

        lateinit var wrapper: OverlayWrapperLayout
        wrapper = OverlayWrapperLayout(
            context = this,
            onOutsideTouch = { releaseImeFocus() },
            onBackPressedWhileFocusable = {
                if (windowFocusableForIme) {
                    releaseImeFocus()
                    true
                } else {
                    false
                }
            },
            onWindowFocusGained = {
                if (windowFocusableForIme) {
                    // 动态去掉 FLAG_NOT_FOCUSABLE 后在真正拿到窗口焦点时重算 insets 并显式拉起软键盘
                    ViewCompat.requestApplyInsets(wrapper)
                    wrapper.post {
                        if (!windowFocusableForIme || !wrapper.isAttachedToWindow) return@post
                        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                        val target = wrapper.findFocus() ?: composeView
                        imm?.showSoftInput(target, InputMethodManager.SHOW_IMPLICIT)
                    }
                }
            },
            onWindowFocusLost = {
                if (windowFocusableForIme) {
                    releaseImeFocus()
                }
            }
        )
        wrapper.setViewTreeLifecycleOwner(owner)
        wrapper.setViewTreeSavedStateRegistryOwner(owner)
        wrapper.setViewTreeViewModelStoreOwner(owner)

        wrapper.addView(
            composeView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            )
        )

        @Suppress("DEPRECATION")
        val layoutParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            DEFAULT_WINDOW_FLAGS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = 0
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_STATE_UNCHANGED or
                WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
            applyOverlayInsetsConfig(this)
        }

        val attachResult = runCatching { wm.addView(wrapper, layoutParams) }
        if (attachResult.isFailure) {
            debugWarn("showInteractiveOverlay: wm.addView failed tx=${payload.transactionId}: ${attachResult.exceptionOrNull()?.message}")
            owner.onDetach()
            overlayComposeOwner = null
            activeUiState = null
            activeInitialSnapshot = null
            return false
        }

        overlayWrapper = wrapper
        overlayLayoutParams = layoutParams

        triggerPreviewConversion(state, loaded.settings)
        startCountdownIfNeeded(state, payload.autoConfirmSeconds)
        return true
    }

    private fun releaseImeFocus() {
        val state = activeUiState
        val hadImeFocus = windowFocusableForIme || state?.imeFocused == true
        state?.imeFocused = false
        if (!hadImeFocus) return
        val wrapper = overlayWrapper
        if (wrapper != null) {
            runCatching {
                val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                imm?.hideSoftInputFromWindow(wrapper.windowToken, 0)
                wrapper.clearFocus()
            }
        }
        setWindowFocusable(false)
    }

    /** 配置悬浮窗在 Android R+ 上的服务端避让区域，确保系统栏与软键盘可顶起窗口 */
    private fun applyOverlayInsetsConfig(lp: WindowManager.LayoutParams) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            lp.fitInsetsTypes = WindowInsets.Type.statusBars() or
                WindowInsets.Type.navigationBars() or
                WindowInsets.Type.ime()
            lp.isFitInsetsIgnoringVisibility = false
        }
    }

    @Suppress("DEPRECATION")
    private fun setWindowFocusable(focusable: Boolean) {
        val wm = windowManager ?: return
        val wrapper = overlayWrapper ?: return
        val lp = overlayLayoutParams ?: return

        val desiredFlags = if (focusable) {
            DEFAULT_WINDOW_FLAGS and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv()
        } else {
            DEFAULT_WINDOW_FLAGS
        }
        val desiredSoftInput = if (focusable) {
            WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE or WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        } else {
            WindowManager.LayoutParams.SOFT_INPUT_STATE_UNCHANGED or WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        }

        if (lp.flags == desiredFlags && lp.softInputMode == desiredSoftInput && windowFocusableForIme == focusable) {
            return
        }
        lp.flags = desiredFlags
        lp.softInputMode = desiredSoftInput
        applyOverlayInsetsConfig(lp)
        windowFocusableForIme = focusable
        val updated = runCatching { wm.updateViewLayout(wrapper, lp) }.isSuccess
        if (updated) {
            wrapper.post { ViewCompat.requestApplyInsets(wrapper) }
        }
    }

    private fun pauseCountdownForUserInteraction(state: FloatingEditorUiState) {
        if (state.countdownPaused) return
        state.countdownPaused = true
        countdownJob?.cancel()
    }

    private fun startCountdownIfNeeded(state: FloatingEditorUiState, seconds: Int) {
        countdownJob?.cancel()
        if (state.isPreviewMode || seconds <= 0 || state.countdownPaused) return

        countdownJob = serviceScope.launch {
            for (remaining in seconds downTo 1) {
                if (state.countdownPaused) return@launch
                state.remainingSeconds = remaining
                delay(1_000L)
            }
            if (state.countdownPaused) return@launch
            state.remainingSeconds = 0
            performQuickConfirmAndDismiss(state)
        }
    }

    private fun triggerPreviewConversion(state: FloatingEditorUiState, settings: AppSettings) {
        if (state.accountId <= 0L) return
        val selectedAcc = state.accounts.firstOrNull { it.id == state.accountId }
        if (selectedAcc != null && state.origCurrency.equals(selectedAcc.currencyCode, ignoreCase = true)) {
            state.previewAccountAmountMicros = state.origAmountMicros
            state.previewAccountCurrency = selectedAcc.currencyCode
            state.previewRateToAccountMicros = 1_000_000L
            return
        }
        if (state.preserveInitialRate && selectedAcc != null) {
            if (state.previewAccountAmountMicros > 0L &&
                state.previewAccountCurrency.equals(selectedAcc.currencyCode, ignoreCase = true)
            ) {
                return
            }
            if (state.initialAccountAmountMicros > 0L &&
                state.initialAccountCurrency.equals(selectedAcc.currencyCode, ignoreCase = true)
            ) {
                state.previewAccountAmountMicros = state.initialAccountAmountMicros
                state.previewAccountCurrency = state.initialAccountCurrency
                return
            }
        }

        previewJob?.cancel()
        val capturedOrigMicros = state.origAmountMicros
        val capturedOrigCurrency = state.origCurrency
        val capturedAccountId = state.accountId
        previewJob = serviceScope.launch {
            val preview = withContext(Dispatchers.IO) {
                val ledgerService = CaptureRuntimeHelper.ledgerServiceOrNull(applicationContext)
                    ?: return@withContext null
                runCatching {
                    ledgerService.previewConversion(
                        origAmountMicros = capturedOrigMicros,
                        origCurrency = capturedOrigCurrency,
                        accountId = capturedAccountId,
                        baseCurrency = settings.baseCurrency
                    )
                }.getOrNull()
            }
            if (preview != null &&
                state.origAmountMicros == capturedOrigMicros &&
                state.origCurrency == capturedOrigCurrency &&
                state.accountId == capturedAccountId
            ) {
                state.previewAccountAmountMicros = preview.accountAmountMicros
                state.previewAccountCurrency = preview.accountCurrency
                state.previewRateToAccountMicros = preview.rateToAccountMicros
            }
        }
    }

    private suspend fun createCategoryInOverlay(
        state: FloatingEditorUiState,
        entity: CategoryEntity
    ): Long? {
        val ledgerService = CaptureRuntimeHelper.ledgerServiceOrNull(applicationContext) ?: return null
        val savedId = withContext(Dispatchers.IO) {
            runCatching { ledgerService.saveCategory(entity) }.getOrNull()
        } ?: return null
        if (savedId > 0L) {
            val savedEntity = entity.copy(id = savedId)
            state.categories = (state.categories.filterNot { it.id == savedId } + savedEntity)
                .sortedWith(compareBy<CategoryEntity> { it.sortOrder }.thenBy { it.id })
            Toast.makeText(applicationContext, "已新建分类「${entity.name}」", Toast.LENGTH_SHORT).show()
        }
        return savedId
    }

    private suspend fun createTagInOverlay(
        state: FloatingEditorUiState,
        name: String,
        groupName: String,
        colorHex: Long,
        icon: String
    ) {
        val ledgerService = CaptureRuntimeHelper.ledgerServiceOrNull(applicationContext) ?: return
        val nextSort = (state.availableTags.maxOfOrNull { it.sortOrder } ?: 280) + 10
        val newTag = TagEntity(
            name = name.trim(),
            groupName = groupName,
            colorHex = colorHex,
            sortOrder = nextSort,
            isSystem = false,
            icon = icon
        )
        val savedId = withContext(Dispatchers.IO) {
            runCatching { ledgerService.saveTag(newTag) }.getOrNull()
        } ?: 0L
        if (savedId > 0L) {
            val persisted = newTag.copy(id = savedId)
            state.availableTags = (state.availableTags.filterNot {
                it.id == savedId || it.name.equals(persisted.name, ignoreCase = true)
            } + persisted).sortedWith(compareBy<TagEntity> { it.sortOrder }.thenBy { it.id })
            Toast.makeText(applicationContext, "已新建标签「${persisted.name}」", Toast.LENGTH_SHORT).show()
        }
    }

    private fun captureEditSnapshot(state: FloatingEditorUiState): FloatingEditSnapshot =
        FloatingEditSnapshot(
            type = state.type,
            origAmountMicros = state.origAmountMicros,
            origCurrency = state.origCurrency.trim().uppercase(),
            accountId = state.accountId,
            toAccountId = state.toAccountId,
            categoryId = state.categoryId,
            categoryPicked = state.categoryPicked,
            ledgerId = state.ledgerId,
            merchant = state.merchant.trim(),
            note = state.note.trim(),
            tags = TagTextCodec.format(TagTextCodec.parse(state.tags)),
            reimburseStatus = state.reimburseStatus,
            excludeFromStats = state.excludeFromStats,
            excludeFromBudget = state.excludeFromBudget,
            preserveInitialRate = state.preserveInitialRate
        )

    private fun performQuickConfirmAndDismiss(state: FloatingEditorUiState) {
        if (isSubmittingCurrentAction) return
        // 编辑后切回精简卡片，确认时也要保存用户的修改。
        if (activeInitialSnapshot != captureEditSnapshot(state)) {
            performSaveConfirmAndDismiss(state)
            return
        }
        countdownJob?.cancel()
        if (state.isPreviewMode) {
            Toast.makeText(applicationContext, "预览演示：已模拟确认入账（未写入真实账单）", Toast.LENGTH_SHORT).show()
            advanceQueueOrStop()
            return
        }
        isSubmittingCurrentAction = true
        serviceScope.launch {
            val confirmed = withContext(Dispatchers.IO) {
                CaptureRuntimeHelper.ledgerServiceOrNull(applicationContext)?.confirmTransaction(state.txId)?.isSuccess == true
            }
            if (!confirmed) {
                isSubmittingCurrentAction = false
                state.countdownPaused = true
                state.isExpanded = true
                Toast.makeText(applicationContext, "确认失败，已保留账单，请重试", Toast.LENGTH_SHORT).show()
                return@launch
            }
            advanceQueueOrStop()
        }
    }

    private fun performDeleteAndDismiss(state: FloatingEditorUiState) {
        if (isSubmittingCurrentAction) return
        countdownJob?.cancel()
        if (state.isPreviewMode) {
            advanceQueueOrStop()
            return
        }
        isSubmittingCurrentAction = true
        serviceScope.launch {
            withContext(Dispatchers.IO) {
                CaptureRuntimeHelper.ledgerServiceOrNull(applicationContext)?.deleteTransaction(state.txId)
            }
            advanceQueueOrStop()
        }
    }

    private fun performSaveConfirmAndDismiss(state: FloatingEditorUiState) {
        if (isSubmittingCurrentAction) return
        countdownJob?.cancel()
        if (state.isPreviewMode) {
            Toast.makeText(applicationContext, "预览演示：已模拟保存修改（未写入真实账单）", Toast.LENGTH_SHORT).show()
            advanceQueueOrStop()
            return
        }
        isSubmittingCurrentAction = true
        val initialSnapshot = activeInitialSnapshot ?: captureEditSnapshot(state)
        val editedSnapshot = captureEditSnapshot(state)
        val accounts = state.accounts
        serviceScope.launch {
            val saveSuccess = withContext(Dispatchers.IO) {
                val container = CaptureRuntimeHelper.containerOrNull(applicationContext)
                    ?: return@withContext false
                val ledgerService = container.ledgerService
                val latestDbTx = runCatching {
                    container.database.transactionDao().getById(state.txId)
                }.getOrNull()

                val request = FloatingConfirmMergePolicy.buildMergedSaveRequest(
                    txId = state.txId,
                    initialSnapshot = initialSnapshot,
                    editedSnapshot = editedSnapshot,
                    latestDbTx = latestDbTx,
                    accounts = accounts,
                    fallbackTimestamp = state.timestamp,
                    fallbackSourceType = state.sourceType,
                    fallbackRawEventId = state.rawEventId,
                    fallbackAttachmentPaths = state.attachmentPaths,
                    fallbackRefundOfTxId = state.refundOfTxId,
                    fallbackReimbursedTxId = state.reimbursedTxId,
                    initialAccountAmountMicros = state.initialAccountAmountMicros,
                    initialRateToAccountMicros = state.initialRateToAccountMicros
                ) ?: return@withContext false

                ledgerService.saveTransaction(request).isSuccess
            }
            if (!saveSuccess) {
                isSubmittingCurrentAction = false
                state.isExpanded = true
                Toast.makeText(applicationContext, "保存失败，已保留修改，请重试", Toast.LENGTH_SHORT).show()
                return@launch
            }
            advanceQueueOrStop()
        }
    }

    private fun removeOverlayView() {
        val wrapper = overlayWrapper
        if (wrapper != null) {
            runCatching { windowManager?.removeViewImmediate(wrapper) }
        }
        overlayComposeOwner?.onDetach()
        overlayComposeOwner = null
        overlayWrapper = null
        overlayLayoutParams = null
        activeUiState = null
        activeInitialSnapshot = null
        windowFocusableForIme = false
    }

    private fun stopSelfCleanly() {
        removeOverlayView()
        val pendingJobs = inFlightConfirmJobs.filter { it.isActive }
        if (pendingJobs.isEmpty()) {
            runCatching { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE) }
            stopSelf()
            return
        }
        serviceScope.launch {
            withTimeoutOrNull(2_000L) {
                pendingJobs.forEach { it.join() }
            }
            if (!queueCoordinator.hasPendingWork()) {
                runCatching { ServiceCompat.stopForeground(this@FloatingConfirmService, ServiceCompat.STOP_FOREGROUND_REMOVE) }
                stopSelf()
            }
        }
    }

    data class OverlayPayload(
        val transactionId: Long,
        val type: String,
        val origAmountMicros: Long,
        val origCurrency: String,
        val merchant: String,
        val categoryName: String,
        val accountName: String,
        val parserUsed: String,
        val autoConfirmSeconds: Int,
        val accountAmountMicros: Long = 0L,
        val accountCurrency: String = "",
        val sourceBadge: String = "",
        val isPreviewMode: Boolean = false
    )

    companion object {
        private const val EXTRA_TX_ID = "extra_tx_id"
        private const val EXTRA_TYPE = "extra_type"
        private const val EXTRA_AMOUNT_MICROS = "extra_amount_micros"
        private const val EXTRA_CURRENCY = "extra_currency"
        private const val EXTRA_MERCHANT = "extra_merchant"
        private const val EXTRA_CATEGORY = "extra_category"
        private const val EXTRA_ACCOUNT_NAME = "extra_account_name"
        private const val EXTRA_PARSER_USED = "extra_parser_used"
        private const val EXTRA_AUTO_CONFIRM_SECONDS = "extra_auto_confirm_seconds"
        private const val EXTRA_ACCOUNT_AMOUNT_MICROS = "extra_account_amount_micros"
        private const val EXTRA_ACCOUNT_CURRENCY = "extra_account_currency"
        private const val EXTRA_SOURCE_BADGE = "extra_source_badge"
        private const val EXTRA_AS_FOREGROUND = "extra_as_foreground"
        private const val EXTRA_PREVIEW_MODE = "extra_preview_mode"

        private const val NOTIF_ID_FGS = 9001
        private const val NOTIF_ID_CONFIRM_BASE = 9100

        private const val DEFAULT_WINDOW_FLAGS =
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED

        private fun formatConvertedAccountHint(
            origCurrency: String,
            accountAmountMicros: Long,
            accountCurrency: String
        ): String {
            val accCur = accountCurrency.trim()
            if (accCur.isBlank() ||
                origCurrency.equals(accCur, ignoreCase = true) ||
                accountAmountMicros <= 0L
            ) {
                return ""
            }
            return "≈ 账户实扣 ${MoneyAmount.format(accountAmountMicros, accCur, showCurrencyCode = true)}"
        }

        private fun formatConvertedAccountHint(payload: OverlayPayload): String =
            formatConvertedAccountHint(
                origCurrency = payload.origCurrency,
                accountAmountMicros = payload.accountAmountMicros,
                accountCurrency = payload.accountCurrency
            )

        fun showPreviewOverlay(context: Context): Boolean {
            val appContext = context.applicationContext
            if (!Settings.canDrawOverlays(appContext)) return false
            CaptureRuntimeHelper.ensureNotificationChannels(appContext)
            val intent = Intent(appContext, FloatingConfirmService::class.java).apply {
                putExtra(EXTRA_PREVIEW_MODE, true)
                putExtra(EXTRA_TX_ID, -1L)
                putExtra(EXTRA_TYPE, TransactionType.EXPENSE)
                putExtra(EXTRA_AMOUNT_MICROS, 368_000L)
                putExtra(EXTRA_CURRENCY, CurrencyCatalog.DEFAULT_BASE_CURRENCY)
                putExtra(EXTRA_MERCHANT, "瑞幸咖啡")
                putExtra(EXTRA_CATEGORY, "咖啡茶饮")
                putExtra(EXTRA_ACCOUNT_NAME, "微信零钱")
                putExtra(EXTRA_AUTO_CONFIRM_SECONDS, 0)
                putExtra(EXTRA_SOURCE_BADGE, "弹窗预览")
            }
            return runCatching {
                appContext.startService(intent)
                true
            }.getOrElse {
                runCatching {
                    intent.putExtra(EXTRA_AS_FOREGROUND, true)
                    ContextCompat.startForegroundService(appContext, intent)
                    true
                }.getOrDefault(false)
            }
        }

        fun showOrNotify(
            context: Context,
            transactionId: Long,
            draft: ParsedBillDraft,
            accountName: String = "",
            autoConfirmSeconds: Int = 8,
            accountAmountMicros: Long = 0L,
            accountCurrency: String = "",
            sourceBadge: String = ""
        ) {
            val appContext = context.applicationContext
            CaptureRuntimeHelper.ensureNotificationChannels(appContext)

            val payload = OverlayPayload(
                transactionId = transactionId,
                type = draft.type,
                origAmountMicros = draft.origAmountMicros,
                origCurrency = draft.origCurrency,
                merchant = draft.merchant,
                categoryName = draft.categoryName,
                accountName = accountName,
                parserUsed = draft.parserUsed,
                autoConfirmSeconds = autoConfirmSeconds,
                accountAmountMicros = accountAmountMicros,
                accountCurrency = accountCurrency,
                sourceBadge = sourceBadge
            )

            if (!Settings.canDrawOverlays(appContext)) {
                debugWarn("showOrNotify: canDrawOverlays=false, fallback notif tx=$transactionId")
                postFallbackNotification(appContext, payload)
                return
            }

            val intent = Intent(appContext, FloatingConfirmService::class.java).apply {
                putExtra(EXTRA_TX_ID, payload.transactionId)
                putExtra(EXTRA_TYPE, payload.type)
                putExtra(EXTRA_AMOUNT_MICROS, payload.origAmountMicros)
                putExtra(EXTRA_CURRENCY, payload.origCurrency)
                putExtra(EXTRA_MERCHANT, payload.merchant)
                putExtra(EXTRA_CATEGORY, payload.categoryName)
                putExtra(EXTRA_ACCOUNT_NAME, payload.accountName)
                putExtra(EXTRA_PARSER_USED, payload.parserUsed)
                putExtra(EXTRA_AUTO_CONFIRM_SECONDS, payload.autoConfirmSeconds)
                putExtra(EXTRA_ACCOUNT_AMOUNT_MICROS, payload.accountAmountMicros)
                putExtra(EXTRA_ACCOUNT_CURRENCY, payload.accountCurrency)
                putExtra(EXTRA_SOURCE_BADGE, payload.sourceBadge)
            }

            val directResult = runCatching {
                appContext.startService(intent)
            }
            if (directResult.isSuccess) {
                debugLog("showOrNotify: startService dispatched tx=$transactionId badge=$sourceBadge")
                return
            }
            debugWarn("showOrNotify: startService failed tx=$transactionId: ${directResult.exceptionOrNull()?.message}")

            val fgResult = runCatching {
                intent.putExtra(EXTRA_AS_FOREGROUND, true)
                ContextCompat.startForegroundService(appContext, intent)
            }
            if (fgResult.isSuccess) {
                debugLog("showOrNotify: startForegroundService dispatched tx=$transactionId badge=$sourceBadge")
                return
            }
            debugWarn("showOrNotify: startForegroundService failed tx=$transactionId: ${fgResult.exceptionOrNull()?.message}, fallback notif")
            postFallbackNotification(appContext, payload)
        }

        private const val TAG = "KairoOverlay"

        private fun debugLog(msg: String) {
            if (BuildConfig.DEBUG) {
                Log.d(TAG, msg)
            }
        }

        private fun debugWarn(msg: String) {
            if (BuildConfig.DEBUG) {
                Log.w(TAG, msg)
            }
        }

        @SuppressLint("MissingPermission")
        fun postFallbackNotification(context: Context, payload: OverlayPayload) {
            val appContext = context.applicationContext
            CaptureRuntimeHelper.ensureNotificationChannels(appContext)

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val granted = ContextCompat.checkSelfPermission(
                    appContext,
                    Manifest.permission.POST_NOTIFICATIONS
                ) == PackageManager.PERMISSION_GRANTED
                if (!granted) return
            }

            val notifId = NOTIF_ID_CONFIRM_BASE + (payload.transactionId % 10_000L).toInt()
            val signPrefix = when (payload.type) {
                TransactionType.INCOME -> "+"
                TransactionType.TRANSFER -> ""
                else -> "-"
            }
            val amountStr = signPrefix + MoneyAmount.format(
                amountMicros = payload.origAmountMicros,
                currencyCode = payload.origCurrency,
                showCurrencyCode = true
            )
            val convertedHint = formatConvertedAccountHint(payload)
            val detail = listOfNotNull(
                convertedHint.takeIf { it.isNotBlank() },
                payload.merchant.takeIf { it.isNotBlank() },
                payload.categoryName.takeIf { it.isNotBlank() },
                payload.accountName.takeIf { it.isNotBlank() }
            ).joinToString(" · ").ifBlank { "请核对自动识别账单" }
            val cleanBadge = payload.sourceBadge.trim()
            val notifTitle = if (cleanBadge.isNotEmpty()) {
                "余白 · $cleanBadge：$amountStr"
            } else {
                "余白自动记账：$amountStr"
            }

            val editIntent = Intent(appContext, MainActivity::class.java).apply {
                putExtra(IntentConstants.EXTRA_EDIT_TRANSACTION_ID, payload.transactionId)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
            val editPendingIntent = PendingIntent.getActivity(
                appContext,
                notifId * 10 + 1,
                editIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val confirmIntent = Intent(appContext, CaptureNotificationActionReceiver::class.java).apply {
                action = CaptureNotificationActionReceiver.ACTION_CONFIRM_TX
                putExtra(CaptureNotificationActionReceiver.EXTRA_TRANSACTION_ID, payload.transactionId)
                putExtra(CaptureNotificationActionReceiver.EXTRA_NOTIFICATION_ID, notifId)
            }
            val confirmPendingIntent = PendingIntent.getBroadcast(
                appContext,
                notifId * 10 + 2,
                confirmIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val deleteIntent = Intent(appContext, CaptureNotificationActionReceiver::class.java).apply {
                action = CaptureNotificationActionReceiver.ACTION_DELETE_TX
                putExtra(CaptureNotificationActionReceiver.EXTRA_TRANSACTION_ID, payload.transactionId)
                putExtra(CaptureNotificationActionReceiver.EXTRA_NOTIFICATION_ID, notifId)
            }
            val deletePendingIntent = PendingIntent.getBroadcast(
                appContext,
                notifId * 10 + 3,
                deleteIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val notification: Notification = NotificationCompat.Builder(
                appContext,
                CaptureRuntimeHelper.CHANNEL_CAPTURE_CONFIRM
            )
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle(notifTitle)
                .setContentText(detail)
                .setStyle(NotificationCompat.BigTextStyle().bigText(detail))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentIntent(editPendingIntent)
                .addAction(0, "确认", confirmPendingIntent)
                .addAction(0, "编辑", editPendingIntent)
                .addAction(0, "删除", deletePendingIntent)
                .build()

            runCatching {
                NotificationManagerCompat.from(appContext).notify(notifId, notification)
            }
        }
    }
}

internal fun resolveOverlayCategoryId(
    type: String,
    id: Long?,
    name: String,
    categories: List<CategoryEntity>
): Long? {
    if (type == TransactionType.TRANSFER) return null
    val typed = categories.filter { it.type.equals(type, ignoreCase = true) }
    return typed.firstOrNull { it.id == id }?.id
        ?: findExactCategoryMatch(name, typed)?.id
        ?: typed.firstOrNull { it.name == if (type == TransactionType.INCOME) "其他收入" else "其他支出" }?.id
}

internal data class FloatingEditSnapshot(
    val type: String,
    val origAmountMicros: Long,
    val origCurrency: String,
    val accountId: Long,
    val toAccountId: Long?,
    val categoryId: Long?,
    val ledgerId: Long,
    val merchant: String,
    val note: String,
    val tags: String,
    val reimburseStatus: String,
    val excludeFromStats: Boolean,
    val excludeFromBudget: Boolean,
    val preserveInitialRate: Boolean,
    val categoryPicked: Boolean = false
)

internal enum class FloatingConfirmIncomingAction {
    SHOW_IMMEDIATELY,
    ENQUEUE_WHILE_EDITING,
    IGNORE_KEEP_CURRENT
}

internal data class FloatingConfirmIncomingDecision(
    val action: FloatingConfirmIncomingAction,
    val txIdsToAutoConfirm: List<Long> = emptyList(),
    val payloadToShow: FloatingConfirmService.OverlayPayload? = null
)

internal data class FloatingConfirmTimeoutPlan(
    val payloadsToAutoConfirm: List<FloatingConfirmService.OverlayPayload>,
    val payloadsToNotify: List<FloatingConfirmService.OverlayPayload>
)

internal data class FloatingInPlaceRefreshResult(
    val type: String,
    val origAmountMicros: Long,
    val origCurrency: String,
    val accountId: Long,
    val toAccountId: Long?,
    val categoryId: Long?,
    val ledgerId: Long,
    val merchant: String,
    val note: String,
    val tags: String,
    val reimburseStatus: String,
    val excludeFromStats: Boolean,
    val excludeFromBudget: Boolean,
    val preserveInitialRate: Boolean,
    val accountAmountMicros: Long,
    val accountCurrency: String,
    val rateToAccountMicros: Long
)

/**
 * 悬浮确认窗同 txId 未编辑态原地刷新解析策略（纯 Kotlin，无 Android 依赖）：
 * 复用与首次弹窗一致的字段解析规则，优先读取最新落库的 TransactionEntity，
 * 在 DB 记录不可用时安全回退到 OverlayPayload 的最新值。
 */
internal object FloatingConfirmInPlaceRefreshPolicy {

    fun resolveRefreshedFields(
        payload: FloatingConfirmService.OverlayPayload,
        latestDbTx: TransactionEntity?,
        accounts: List<AccountEntity>,
        categories: List<CategoryEntity>,
        ledgerId: Long
    ): FloatingInPlaceRefreshResult {
        val rawType = latestDbTx?.type ?: payload.type
        val normalizedType = when (rawType) {
            TransactionType.INCOME -> TransactionType.INCOME
            TransactionType.TRANSFER -> TransactionType.TRANSFER
            else -> TransactionType.EXPENSE
        }
        val origAmount = latestDbTx?.origAmountMicros?.takeIf { it > 0L } ?: payload.origAmountMicros
        val origCur = (latestDbTx?.origCurrency ?: payload.origCurrency)
            .trim()
            .uppercase()
            .ifBlank { CurrencyCatalog.DEFAULT_BASE_CURRENCY }
        val trimmedAccountName = payload.accountName.trim()
        val resolvedAccountId = latestDbTx?.accountId?.takeIf { id -> accounts.any { it.id == id } }
            ?: trimmedAccountName.takeIf { it.isNotEmpty() }?.let { name ->
                accounts.firstOrNull { it.name == name }?.id
            }
            ?: accounts.firstOrNull()?.id
            ?: latestDbTx?.accountId
            ?: 0L
        val resolvedToAccountId = latestDbTx?.toAccountId?.takeIf { id ->
            accounts.any { it.id == id } && id != resolvedAccountId
        } ?: accounts.firstOrNull { it.id != resolvedAccountId }?.id
        val resolvedCategoryId = resolveOverlayCategoryId(
            normalizedType,
            latestDbTx?.categoryId,
            payload.categoryName,
            categories
        )
        val resolvedLedgerId = latestDbTx?.ledgerId?.takeIf { it > 0L } ?: ledgerId
        val resolvedAccountCurrency = latestDbTx?.accountCurrency?.trim()?.takeIf { it.isNotBlank() }?.uppercase()
            ?: payload.accountCurrency.trim().uppercase().ifBlank {
                accounts.firstOrNull { it.id == resolvedAccountId }?.currencyCode?.trim()?.uppercase().orEmpty()
            }
        val isSameCurrency = resolvedAccountCurrency.isNotBlank() &&
            origCur.equals(resolvedAccountCurrency, ignoreCase = true)
        val resolvedAccountAmount = if (isSameCurrency) {
            origAmount
        } else {
            latestDbTx?.accountAmountMicros?.takeIf { it > 0L } ?: payload.accountAmountMicros
        }
        val resolvedRateToAccount = if (isSameCurrency) {
            1_000_000L
        } else {
            latestDbTx?.rateToAccountMicros?.takeIf { it > 0L } ?: 1_000_000L
        }
        val preserveInitialRate = resolvedAccountAmount > 0L && resolvedAccountCurrency.isNotBlank()

        return FloatingInPlaceRefreshResult(
            type = normalizedType,
            origAmountMicros = origAmount,
            origCurrency = origCur,
            accountId = resolvedAccountId,
            toAccountId = resolvedToAccountId,
            categoryId = resolvedCategoryId,
            ledgerId = resolvedLedgerId,
            merchant = latestDbTx?.merchant?.takeIf { it.isNotBlank() } ?: payload.merchant,
            note = latestDbTx?.note.orEmpty(),
            tags = latestDbTx?.tags.orEmpty(),
            reimburseStatus = latestDbTx?.reimburseStatus ?: ReimburseStatus.NONE,
            excludeFromStats = latestDbTx?.excludeFromStats ?: false,
            excludeFromBudget = latestDbTx?.excludeFromBudget ?: false,
            preserveInitialRate = preserveInitialRate,
            accountAmountMicros = resolvedAccountAmount,
            accountCurrency = resolvedAccountCurrency,
            rateToAccountMicros = resolvedRateToAccount
        )
    }
}

/**
 * 悬浮确认窗编辑态保存合并策略（纯 Kotlin，无 Android 依赖）：
 * 对比打开时的初始快照与用户保存时的编辑快照，仅将用户显式改动的字段覆写到最新 DB 记录，
 * 完整保留弹窗打开期间后台跨通道合单补全的尾号账户、商户、商品名/单号备注、外币实扣额及自动标签。
 */
internal object FloatingConfirmMergePolicy {

    fun buildMergedSaveRequest(
        txId: Long,
        initialSnapshot: FloatingEditSnapshot,
        editedSnapshot: FloatingEditSnapshot,
        latestDbTx: TransactionEntity?,
        accounts: List<AccountEntity>,
        fallbackTimestamp: Long,
        fallbackSourceType: String,
        fallbackRawEventId: Long?,
        fallbackAttachmentPaths: String,
        fallbackRefundOfTxId: Long?,
        fallbackReimbursedTxId: Long?,
        initialAccountAmountMicros: Long,
        initialRateToAccountMicros: Long?
    ): RecordTransactionRequest? {
        val normInitial = normalizeSnapshot(initialSnapshot)
        val normEdited = normalizeSnapshot(editedSnapshot)

        val typeChanged = normEdited.type != normInitial.type
        val amountChanged = normEdited.origAmountMicros != normInitial.origAmountMicros
        val currencyChanged = !normEdited.origCurrency.equals(normInitial.origCurrency, ignoreCase = true)
        val accountChanged = normEdited.accountId != normInitial.accountId
        val toAccountChanged = normEdited.toAccountId != normInitial.toAccountId
        val categoryChanged = normEdited.categoryPicked || normEdited.categoryId != normInitial.categoryId
        val ledgerChanged = normEdited.ledgerId != normInitial.ledgerId
        val merchantChanged = normEdited.merchant != normInitial.merchant
        val noteChanged = normEdited.note != normInitial.note
        val reimburseChanged = normEdited.reimburseStatus != normInitial.reimburseStatus
        val excludeStatsChanged = normEdited.excludeFromStats != normInitial.excludeFromStats
        val excludeBudgetChanged = normEdited.excludeFromBudget != normInitial.excludeFromBudget

        val finalType = if (typeChanged) normEdited.type else (latestDbTx?.type ?: normEdited.type)
        val finalOrigAmountMicros = if (amountChanged) {
            normEdited.origAmountMicros
        } else {
            latestDbTx?.origAmountMicros?.takeIf { it > 0L } ?: normEdited.origAmountMicros
        }
        val finalOrigCurrency = if (currencyChanged) {
            normEdited.origCurrency
        } else {
            latestDbTx?.origCurrency?.trim()?.uppercase()?.ifBlank { normEdited.origCurrency }
                ?: normEdited.origCurrency
        }

        val candidateAccountId = if (accountChanged) {
            normEdited.accountId
        } else {
            latestDbTx?.accountId?.takeIf { it > 0L } ?: normEdited.accountId
        }
        val finalAccountId = candidateAccountId.takeIf { it > 0L }
            ?: accounts.firstOrNull()?.id
            ?: return null

        val selectedAccCurrency = accounts.firstOrNull { it.id == finalAccountId }?.currencyCode
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: latestDbTx?.takeIf { it.accountId == finalAccountId }?.accountCurrency.orEmpty().trim()

        val canPreserveConversion = !amountChanged &&
            !currencyChanged &&
            !accountChanged &&
            normEdited.preserveInitialRate &&
            selectedAccCurrency.isNotBlank() &&
            !finalOrigCurrency.equals(selectedAccCurrency, ignoreCase = true)

        val preservedManualAmount = if (canPreserveConversion) {
            when {
                latestDbTx != null &&
                    latestDbTx.accountAmountMicros > 0L &&
                    latestDbTx.accountCurrency.equals(selectedAccCurrency, ignoreCase = true) ->
                    latestDbTx.accountAmountMicros
                latestDbTx == null && initialAccountAmountMicros > 0L ->
                    initialAccountAmountMicros
                else -> null
            }
        } else {
            null
        }
        val preservedManualRate = if (canPreserveConversion && preservedManualAmount == null) {
            when {
                latestDbTx != null &&
                    latestDbTx.rateToAccountMicros > 0L &&
                    latestDbTx.accountCurrency.equals(selectedAccCurrency, ignoreCase = true) ->
                    latestDbTx.rateToAccountMicros
                latestDbTx == null && initialRateToAccountMicros != null && initialRateToAccountMicros > 0L ->
                    initialRateToAccountMicros
                else -> null
            }
        } else {
            null
        }

        val finalToAccountId = if (finalType == TransactionType.TRANSFER) {
            val candidateTo = if (toAccountChanged) {
                normEdited.toAccountId
            } else {
                latestDbTx?.toAccountId ?: normEdited.toAccountId
            }
            candidateTo?.takeIf { it != finalAccountId }
                ?: accounts.firstOrNull { it.id != finalAccountId }?.id
        } else {
            null
        }
        val finalManualToAmount = if (
            finalType == TransactionType.TRANSFER &&
            !typeChanged &&
            !amountChanged &&
            !currencyChanged &&
            !accountChanged &&
            !toAccountChanged &&
            latestDbTx != null &&
            latestDbTx.toAccountId == finalToAccountId
        ) {
            latestDbTx.toAmountMicros
        } else {
            null
        }

        val finalCategoryId = if (finalType == TransactionType.TRANSFER) {
            null
        } else if (typeChanged || categoryChanged) {
            normEdited.categoryId
        } else {
            latestDbTx?.categoryId ?: normEdited.categoryId
        }

        val finalMerchant = if (merchantChanged) {
            normEdited.merchant
        } else {
            latestDbTx?.merchant?.trim() ?: normEdited.merchant
        }

        val finalNote = if (noteChanged) {
            normEdited.note
        } else {
            latestDbTx?.note?.trim() ?: normEdited.note
        }

        val finalTags = mergeTagsThreeWay(
            initialTagsRaw = normInitial.tags,
            editedTagsRaw = normEdited.tags,
            latestDbTagsRaw = latestDbTx?.tags
        )

        val finalLedgerId = if (ledgerChanged) {
            normEdited.ledgerId
        } else {
            latestDbTx?.ledgerId?.takeIf { it > 0L } ?: normEdited.ledgerId
        }

        val finalReimburseStatus = if (finalType == TransactionType.EXPENSE) {
            if (reimburseChanged) {
                normEdited.reimburseStatus
            } else {
                latestDbTx?.reimburseStatus ?: normEdited.reimburseStatus
            }
        } else {
            ReimburseStatus.NONE
        }

        val finalExcludeFromStats = if (excludeStatsChanged) {
            normEdited.excludeFromStats
        } else {
            latestDbTx?.excludeFromStats ?: normEdited.excludeFromStats
        }
        val finalExcludeFromBudget = if (excludeBudgetChanged) {
            normEdited.excludeFromBudget
        } else {
            latestDbTx?.excludeFromBudget ?: normEdited.excludeFromBudget
        }

        return RecordTransactionRequest(
            existingId = txId,
            type = finalType,
            timestamp = latestDbTx?.timestamp ?: fallbackTimestamp,
            origAmountMicros = finalOrigAmountMicros,
            origCurrency = finalOrigCurrency,
            accountId = finalAccountId,
            manualAccountAmountMicros = preservedManualAmount,
            manualRateToAccountMicros = preservedManualRate,
            toAccountId = finalToAccountId,
            manualToAmountMicros = finalManualToAmount,
            categoryId = finalCategoryId,
            merchant = finalMerchant,
            note = finalNote,
            tags = finalTags,
            reimburseStatus = finalReimburseStatus,
            sourceType = latestDbTx?.sourceType ?: fallbackSourceType,
            rawEventId = latestDbTx?.rawEventId ?: fallbackRawEventId,
            status = TransactionStatus.CONFIRMED,
            ledgerId = finalLedgerId,
            excludeFromStats = finalExcludeFromStats,
            excludeFromBudget = finalExcludeFromBudget,
            refundOfTxId = latestDbTx?.refundOfTxId ?: fallbackRefundOfTxId,
            attachmentPaths = latestDbTx?.attachmentPaths ?: fallbackAttachmentPaths,
            reimbursedTxId = latestDbTx?.reimbursedTxId ?: fallbackReimbursedTxId,
            discountAmountMicros = latestDbTx?.discountAmountMicros ?: 0L,
            feeAmountMicros = latestDbTx?.feeAmountMicros ?: 0L
        )
    }

    internal fun mergeTagsThreeWay(
        initialTagsRaw: String,
        editedTagsRaw: String,
        latestDbTagsRaw: String?
    ): String {
        val initialTags = TagTextCodec.parse(initialTagsRaw)
        val editedTags = TagTextCodec.parse(editedTagsRaw)
        if (latestDbTagsRaw == null) {
            return TagTextCodec.format(editedTags)
        }
        val latestTags = TagTextCodec.parse(latestDbTagsRaw)
        if (editedTags == initialTags) {
            return TagTextCodec.format(latestTags)
        }
        val initialSet = initialTags.toSet()
        val editedSet = editedTags.toSet()
        val removedByUser = initialTags.filter { it !in editedSet }.toSet()
        val addedByUser = editedTags.filter { it !in initialSet }

        val merged = LinkedHashSet<String>()
        latestTags.forEach { tag ->
            if (tag !in removedByUser) merged.add(tag)
        }
        addedByUser.forEach { tag ->
            merged.add(tag)
        }
        return TagTextCodec.format(merged.toList())
    }

    private fun normalizeSnapshot(snapshot: FloatingEditSnapshot): FloatingEditSnapshot =
        snapshot.copy(
            origCurrency = snapshot.origCurrency.trim().uppercase(),
            merchant = snapshot.merchant.trim(),
            note = snapshot.note.trim(),
            tags = TagTextCodec.format(TagTextCodec.parse(snapshot.tags))
        )
}

/**
 * 悬浮确认窗连发队列与自动确认流转状态机（纯 Kotlin，无 Android 依赖）：
 * - 非编辑态收到新账单：自动确认前序待确认账单并立即切换展示新账单，杜绝前序滞留 PENDING；
 * - 编辑态收到新账单：按 FIFO 入队，待当前保存/确认/删除/收起后顺延弹出，绝不打断用户编辑；
 * - Android 15 FGS onTimeout：输出优雅收尾计划（自动确认倒计时中账单 + 通知提醒编辑态与排队账单）。
 */
internal class FloatingConfirmQueueCoordinator(
    private val maxQueueSize: Int = DEFAULT_MAX_QUEUE_SIZE
) {
    private var activePayload: FloatingConfirmService.OverlayPayload? = null
    private val pendingQueue: ArrayDeque<FloatingConfirmService.OverlayPayload> = ArrayDeque()

    fun currentActivePayload(): FloatingConfirmService.OverlayPayload? = activePayload

    fun queuedPayloadsSnapshot(): List<FloatingConfirmService.OverlayPayload> = pendingQueue.toList()

    fun hasPendingWork(): Boolean = activePayload != null || pendingQueue.isNotEmpty()

    fun onIncoming(
        incoming: FloatingConfirmService.OverlayPayload,
        isCurrentBeingEdited: Boolean
    ): FloatingConfirmIncomingDecision {
        val current = activePayload
        if (current == null) {
            activePayload = incoming
            return FloatingConfirmIncomingDecision(
                action = FloatingConfirmIncomingAction.SHOW_IMMEDIATELY,
                payloadToShow = incoming
            )
        }

        if (incoming.isPreviewMode) {
            if (!current.isPreviewMode && isCurrentBeingEdited) {
                return FloatingConfirmIncomingDecision(
                    action = FloatingConfirmIncomingAction.IGNORE_KEEP_CURRENT
                )
            }
            val autoConfirmIds = buildList {
                if (!current.isPreviewMode && current.transactionId > 0L) {
                    add(current.transactionId)
                }
            }
            activePayload = incoming
            return FloatingConfirmIncomingDecision(
                action = FloatingConfirmIncomingAction.SHOW_IMMEDIATELY,
                txIdsToAutoConfirm = autoConfirmIds,
                payloadToShow = incoming
            )
        }

        if (current.isPreviewMode) {
            activePayload = incoming
            return FloatingConfirmIncomingDecision(
                action = FloatingConfirmIncomingAction.SHOW_IMMEDIATELY,
                payloadToShow = incoming
            )
        }

        if (current.transactionId == incoming.transactionId) {
            return if (isCurrentBeingEdited) {
                FloatingConfirmIncomingDecision(
                    action = FloatingConfirmIncomingAction.IGNORE_KEEP_CURRENT
                )
            } else {
                activePayload = incoming
                FloatingConfirmIncomingDecision(
                    action = FloatingConfirmIncomingAction.SHOW_IMMEDIATELY,
                    payloadToShow = incoming
                )
            }
        }

        if (isCurrentBeingEdited) {
            val autoConfirmOverflow = mutableListOf<Long>()
            val existingIdx = pendingQueue.indexOfFirst { it.transactionId == incoming.transactionId }
            if (existingIdx >= 0) {
                pendingQueue[existingIdx] = incoming
            } else {
                if (pendingQueue.size >= maxQueueSize) {
                    val dropped = pendingQueue.removeFirst()
                    if (!dropped.isPreviewMode && dropped.transactionId > 0L) {
                        autoConfirmOverflow.add(dropped.transactionId)
                    }
                }
                pendingQueue.addLast(incoming)
            }
            return FloatingConfirmIncomingDecision(
                action = FloatingConfirmIncomingAction.ENQUEUE_WHILE_EDITING,
                txIdsToAutoConfirm = autoConfirmOverflow
            )
        }

        val autoConfirmIds = buildList {
            if (current.transactionId > 0L) {
                add(current.transactionId)
            }
        }
        pendingQueue.removeAll { it.transactionId == incoming.transactionId }
        activePayload = incoming
        return FloatingConfirmIncomingDecision(
            action = FloatingConfirmIncomingAction.SHOW_IMMEDIATELY,
            txIdsToAutoConfirm = autoConfirmIds,
            payloadToShow = incoming
        )
    }

    fun onCurrentFinished(): FloatingConfirmService.OverlayPayload? {
        if (pendingQueue.isEmpty()) {
            activePayload = null
            return null
        }
        val next = pendingQueue.removeFirst()
        activePayload = next
        return next
    }

    fun drainRemainingRealPayloadsExcludingActive(): List<FloatingConfirmService.OverlayPayload> {
        val remaining = pendingQueue.filter { !it.isPreviewMode && it.transactionId > 0L }
        pendingQueue.clear()
        activePayload = null
        return remaining
    }

    fun drainForTimeout(isCurrentBeingEdited: Boolean): FloatingConfirmTimeoutPlan {
        val toConfirm = mutableListOf<FloatingConfirmService.OverlayPayload>()
        val toNotify = mutableListOf<FloatingConfirmService.OverlayPayload>()

        val current = activePayload
        if (current != null && !current.isPreviewMode && current.transactionId > 0L) {
            if (!isCurrentBeingEdited && current.autoConfirmSeconds > 0) {
                toConfirm.add(current)
            } else {
                toNotify.add(current)
            }
        }
        for (queued in pendingQueue) {
            if (!queued.isPreviewMode && queued.transactionId > 0L) {
                toNotify.add(queued)
            }
        }

        activePayload = null
        pendingQueue.clear()
        return FloatingConfirmTimeoutPlan(
            payloadsToAutoConfirm = toConfirm,
            payloadsToNotify = toNotify
        )
    }

    fun clear() {
        activePayload = null
        pendingQueue.clear()
    }

    companion object {
        const val DEFAULT_MAX_QUEUE_SIZE = 20
    }
}
