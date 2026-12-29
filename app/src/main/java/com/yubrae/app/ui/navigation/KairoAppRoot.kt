package com.yubrae.app.ui.navigation

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.view.inputmethod.InputMethodManager
import androidx.core.content.ContextCompat
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PieChart
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.FabPosition
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.yubrae.app.AppContainer
import com.yubrae.app.core.contract.ParsedBillDraft
import com.yubrae.app.data.db.AccountEntity
import com.yubrae.app.data.db.AccountGroup
import com.yubrae.app.data.db.TagEntity
import com.yubrae.app.data.db.TransactionEntity
import com.yubrae.app.data.db.TransactionType
import com.yubrae.app.data.prefs.AppSettings
import com.yubrae.app.ui.components.AppUpdateDialog
import com.yubrae.app.ui.components.LedgerManageSheet
import com.yubrae.app.ui.components.LocalPrivacyMasked
import com.yubrae.app.ui.components.LocalTodayDate
import com.yubrae.app.ui.components.QuickRecordSheet
import com.yubrae.app.ui.components.SmartInputSheet
import com.yubrae.app.ui.components.millisUntilNextMidnight
import kotlinx.coroutines.delay
import java.time.LocalDate
import com.yubrae.app.ui.screens.assets.AccountDetailScreen
import com.yubrae.app.ui.screens.assets.AssetsScreen
import com.yubrae.app.ui.screens.assets.HiddenAssetsScreen
import com.yubrae.app.ui.screens.categories.CategoryManageScreen
import com.yubrae.app.ui.screens.categories.TagManageScreen
import com.yubrae.app.ui.screens.finance.DebtCenterScreen
import com.yubrae.app.ui.screens.finance.ReimburseCenterScreen
import com.yubrae.app.ui.screens.settings.AppearanceSecurityScreen
import com.yubrae.app.ui.screens.settings.AutoCaptureSettingsScreen
import com.yubrae.app.ui.screens.settings.CaptureLogsScreen
import com.yubrae.app.ui.screens.settings.ExchangeRatesScreen
import com.yubrae.app.ui.screens.settings.ImportAndBackupScreen
import com.yubrae.app.ui.screens.settings.LlmSettingsScreen
import com.yubrae.app.ui.screens.settings.MineHubScreen
import com.yubrae.app.ui.screens.settings.RecurringRulesScreen
import com.yubrae.app.ui.screens.settings.RulesAndAliasesScreen
import com.yubrae.app.ui.screens.settings.SettingsRoutes
import com.yubrae.app.ui.screens.stats.StatsScreen
import com.yubrae.app.ui.screens.transactions.TransactionsScreen
import com.yubrae.app.ui.security.AppLockOverlay
import com.yubrae.app.ui.security.BiometricLockHelper
import com.yubrae.app.ui.theme.KairoTheme
import com.yubrae.app.ui.theme.LiquidGlassAmbientBackground
import com.yubrae.app.ui.theme.YubraeTheme
import com.yubrae.app.ui.theme.liquidGlassPress
import com.yubrae.app.ui.theme.rememberReducedMotion
import com.yubrae.app.ui.viewmodel.KairoMainViewModel
import com.yubrae.app.ui.viewmodel.KairoViewModelFactory
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

internal fun shouldDisplayInRootSnackbarHost(
    latestShowQuickRecord: Boolean,
    currentShowQuickRecord: Boolean
): Boolean = !(latestShowQuickRecord && currentShowQuickRecord)

private data class BottomTabItem(
    val index: Int,
    val label: String,
    val icon: ImageVector
)

private val bottomTabs = listOf(
    BottomTabItem(0, "明细", Icons.AutoMirrored.Rounded.ReceiptLong),
    BottomTabItem(1, "资产", Icons.Rounded.AccountBalanceWallet),
    BottomTabItem(2, "统计", Icons.Rounded.PieChart),
    BottomTabItem(3, "我的", Icons.Rounded.Person)
)

private val NavTabItemShape = RoundedCornerShape(12.dp)
private val NavTabPillShape = RoundedCornerShape(14.dp)

private object OverlayRouteKinds {
    const val NONE = "NONE"
    const val ACCOUNT_DETAIL = "ACCOUNT_DETAIL"
    const val HIDDEN_ASSETS = "HIDDEN_ASSETS"
    const val REIMBURSE = "REIMBURSE"
    const val DEBTS = "DEBTS"
    const val CATEGORIES = "CATEGORIES"
    const val TAGS = "TAGS"
}

private sealed interface RootLayer {
    data object MainTabs : RootLayer
    data class SettingsSub(val route: String) : RootLayer
    data class Overlay(val kind: String, val accountId: Long) : RootLayer
}

private data class PagerSyncSnapshot(
    val currentPage: Int,
    val settledPage: Int,
    val isScrollInProgress: Boolean,
    val programmaticTarget: Int?
)

@Composable
fun KairoAppRoot(
    container: AppContainer,
    initialOpenQuickRecord: Boolean = false,
    initialEditTransactionId: Long? = null,
    initialTab: Int? = null,
    initialOpenSmartInput: Boolean = false,
    initialReceiptImagePath: String? = null,
    initialOpenRecurring: Boolean = false,
    onConsumeLaunchArgs: () -> Unit = {}
) {
    val viewModel: KairoMainViewModel = viewModel(
        factory = remember(container) { KairoViewModelFactory(container) }
    )
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val hostView = LocalView.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val clearHostFocusAndHideIme: () -> Unit = {
        focusManager.clearFocus(force = true)
        keyboardController?.hide()
        runCatching {
            hostView.clearFocus()
            val imm = hostView.context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.hideSoftInputFromWindow(hostView.windowToken, 0)
        }
    }

    // 根组件仅订阅轻量全局元数据与角标计数，重数据流下沉到各子页面按需收集
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val pendingCount by viewModel.pendingCount.collectAsStateWithLifecycle()
    val pendingReimburseCount by viewModel.pendingReimburseCount.collectAsStateWithLifecycle()
    val openDebtCount by viewModel.openDebtCount.collectAsStateWithLifecycle()
    val hasAvailableUpdate by viewModel.hasAvailableUpdate.collectAsStateWithLifecycle()
    val upcomingRecurringCount by viewModel.upcomingRecurringCount.collectAsStateWithLifecycle()
    val showUpdateDialog by viewModel.showUpdateDialog.collectAsStateWithLifecycle()
    val updateState by viewModel.updateState.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        delay(1_500L)
        viewModel.checkForUpdates(manual = false)
    }

    // 为 4 个主 Tab 保留持久滚动位置
    val txListState = rememberLazyListState()
    val assetsListState = rememberLazyListState()
    val statsListState = rememberLazyListState()
    val mineListState = rememberLazyListState()

    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    val pagerState = rememberPagerState(initialPage = selectedTab.coerceIn(0, bottomTabs.lastIndex)) { bottomTabs.size }
    var programmaticTargetTab by remember { mutableStateOf<Int?>(null) }
    var tabScrollToken by remember { mutableIntStateOf(0) }
    var tabScrollJob by remember { mutableStateOf<Job?>(null) }
    val isPagerDragging by pagerState.interactionSource.collectIsDraggedAsState()
    var liveGlassTransparencyPreview by remember { mutableStateOf<Int?>(null) }
    var isTxMultiSelect by remember { mutableStateOf(false) }
    var settingsSubRoute by rememberSaveable { mutableStateOf(SettingsRoutes.HUB) }
    var overlayKind by rememberSaveable { mutableStateOf(OverlayRouteKinds.NONE) }
    var overlayAccountId by rememberSaveable { mutableLongStateOf(0L) }

    // 记账弹窗 / 账本管理弹窗 / 智能记账弹窗状态
    var showQuickRecord by remember { mutableStateOf(false) }
    var editingTransaction by remember { mutableStateOf<TransactionEntity?>(null) }
    var refundOriginTransaction by remember { mutableStateOf<TransactionEntity?>(null) }
    var quickRecordInitialType by remember { mutableStateOf(TransactionType.EXPENSE) }
    var quickRecordInitialAccountId by remember { mutableStateOf<Long?>(null) }
    var quickRecordInitialToAccountId by remember { mutableStateOf<Long?>(null) }
    var quickRecordInitialAmountMicros by remember { mutableStateOf<Long?>(null) }
    var showLedgerSheet by remember { mutableStateOf(false) }
    var showSmartInput by remember { mutableStateOf(false) }
    var smartInputImagePath by remember { mutableStateOf<String?>(null) }
    var smartInputInitialImageDrafts by remember { mutableStateOf<List<ParsedBillDraft>>(emptyList()) }

    // 应用锁（冷启动与前后台切换触发；设置页初次开启时不会立即锁死当前操作）
    var initialLockEvaluated by rememberSaveable { mutableStateOf(false) }
    var isAppLocked by rememberSaveable { mutableStateOf(false) }
    var wentBackground by rememberSaveable { mutableStateOf(false) }
    var lockError by remember { mutableStateOf<String?>(null) }
    val latestBiometricEnabled by rememberUpdatedState(settings.biometricLockEnabled)

    LaunchedEffect(Unit) {
        if (!initialLockEvaluated) {
            val snapshot = container.settingsStore.getSnapshot()
            if (snapshot.biometricLockEnabled) {
                isAppLocked = true
            }
            initialLockEvaluated = true
        }
    }

    LaunchedEffect(settings.biometricLockEnabled) {
        if (!settings.biometricLockEnabled) {
            isAppLocked = false
            lockError = null
            wentBackground = false
        }
    }

    // 全局响应式当前日期：覆盖后台回前台、系统时间/日期/时区变更广播与前台跨午夜切换
    var currentToday by remember { mutableStateOf(LocalDate.now()) }
    val refreshCurrentToday: () -> Unit = {
        val latest = LocalDate.now()
        if (latest != currentToday) {
            currentToday = latest
        }
    }

    LaunchedEffect(currentToday) {
        while (true) {
            delay(millisUntilNextMidnight())
            val latest = LocalDate.now()
            if (latest != currentToday) {
                currentToday = latest
                break
            }
        }
    }

    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                refreshCurrentToday()
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_DATE_CHANGED)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        }
        runCatching {
            ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        }
        onDispose {
            runCatching { context.unregisterReceiver(receiver) }
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> {
                    clearHostFocusAndHideIme()
                    if (latestBiometricEnabled) {
                        wentBackground = true
                    }
                }
                Lifecycle.Event.ON_START -> {
                    refreshCurrentToday()
                    if (wentBackground && latestBiometricEnabled) {
                        isAppLocked = true
                        lockError = null
                    }
                    wentBackground = false
                }
                Lifecycle.Event.ON_RESUME -> {
                    refreshCurrentToday()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // 监听 ViewModel 全局 SnackBar 提示（全屏记账页展示期间跳过底层重复弹窗）
    val latestShowQuickRecord by rememberUpdatedState(showQuickRecord)
    LaunchedEffect(viewModel) {
        viewModel.snackbarEvents.collect { msg ->
            if (shouldDisplayInRootSnackbarHost(latestShowQuickRecord, showQuickRecord)) {
                snackbarHostState.showSnackbar(msg)
            }
        }
    }

    // 手指横向拖拽 HorizontalPager 时立即取消残留程序化切页任务，确保页码与透镜无缝接管
    LaunchedEffect(isPagerDragging) {
        if (isPagerDragging) {
            tabScrollJob?.cancel()
            tabScrollJob = null
            tabScrollToken++
            programmaticTargetTab = null
        }
    }

    // 双向同步 HorizontalPager 与底栏选中状态（程序化滚动锁定目标页，避免途经页跳变）
    LaunchedEffect(pagerState) {
        snapshotFlow {
            PagerSyncSnapshot(
                currentPage = pagerState.currentPage,
                settledPage = pagerState.settledPage,
                isScrollInProgress = pagerState.isScrollInProgress,
                programmaticTarget = programmaticTargetTab
            )
        }
            .distinctUntilChanged()
            .collect { syncState ->
                val activeTarget = syncState.programmaticTarget
                if (activeTarget != null) {
                    if (!syncState.isScrollInProgress && syncState.currentPage == activeTarget) {
                        selectedTab = syncState.currentPage
                        if (syncState.currentPage != 0) {
                            isTxMultiSelect = false
                        }
                        if (syncState.currentPage != 3) {
                            settingsSubRoute = SettingsRoutes.HUB
                        }
                    }
                } else {
                    val syncedPage = if (!syncState.isScrollInProgress) {
                        syncState.settledPage
                    } else {
                        syncState.currentPage
                    }
                    selectedTab = syncedPage
                    if (syncedPage != 0) {
                        isTxMultiSelect = false
                    }
                    if (syncedPage != 3) {
                        settingsSubRoute = SettingsRoutes.HUB
                    }
                }
            }
    }

    // 处理桌面小组件 / 悬浮窗 / 外部协议 / 图片分享 / 订阅通知启动参数
    LaunchedEffect(
        initialOpenQuickRecord,
        initialEditTransactionId,
        initialTab,
        initialOpenSmartInput,
        initialReceiptImagePath,
        initialOpenRecurring
    ) {
        var consumed = false
        if (initialOpenRecurring) {
            tabScrollJob?.cancel()
            tabScrollJob = null
            tabScrollToken++
            programmaticTargetTab = null
            selectedTab = 3
            overlayKind = OverlayRouteKinds.NONE
            settingsSubRoute = SettingsRoutes.RECURRING
            pagerState.scrollToPage(3)
            consumed = true
        } else if (initialTab != null) {
            val targetTab = initialTab.coerceIn(0, 3)
            tabScrollJob?.cancel()
            tabScrollJob = null
            tabScrollToken++
            programmaticTargetTab = null
            selectedTab = targetTab
            settingsSubRoute = SettingsRoutes.HUB
            overlayKind = OverlayRouteKinds.NONE
            pagerState.scrollToPage(targetTab)
            consumed = true
        }
        if (initialEditTransactionId != null) {
            val found = viewModel.findTransactionById(initialEditTransactionId)
            if (found != null) {
                editingTransaction = found
                refundOriginTransaction = null
                quickRecordInitialToAccountId = null
                quickRecordInitialAmountMicros = null
                showQuickRecord = true
            } else {
                viewModel.showMessage("未找到指定交易 #$initialEditTransactionId")
            }
            consumed = true
        } else if (!initialReceiptImagePath.isNullOrBlank()) {
            smartInputImagePath = initialReceiptImagePath
            smartInputInitialImageDrafts = emptyList()
            showSmartInput = true
            consumed = true
        } else if (initialOpenSmartInput) {
            smartInputImagePath = null
            smartInputInitialImageDrafts = emptyList()
            showSmartInput = true
            consumed = true
        } else if (initialOpenQuickRecord) {
            editingTransaction = null
            refundOriginTransaction = null
            quickRecordInitialType = TransactionType.EXPENSE
            quickRecordInitialAccountId = null
            quickRecordInitialToAccountId = null
            quickRecordInitialAmountMicros = null
            showQuickRecord = true
            consumed = true
        }
        if (consumed) {
            onConsumeLaunchArgs()
        }
    }

    val hasOverlayScreen = overlayKind != OverlayRouteKinds.NONE
    val isInsideSettingsSubScreen = !hasOverlayScreen && selectedTab == 3 && settingsSubRoute != SettingsRoutes.HUB
    val currentLayer = when {
        hasOverlayScreen -> RootLayer.Overlay(overlayKind, overlayAccountId)
        isInsideSettingsSubScreen -> RootLayer.SettingsSub(settingsSubRoute)
        else -> RootLayer.MainTabs
    }

    // 切换主 Tab 或根层页面时统一清理残留输入焦点并收起软键盘，防止离屏页面残留 IME 会话
    LaunchedEffect(selectedTab, currentLayer) {
        clearHostFocusAndHideIme()
    }

    // 系统返回键：优先退出全屏二级中心，其次退出二级设置页
    BackHandler(enabled = hasOverlayScreen) {
        overlayKind = OverlayRouteKinds.NONE
    }
    BackHandler(enabled = isInsideSettingsSubScreen) {
        settingsSubRoute = SettingsRoutes.HUB
    }

    val onTogglePrivacy = remember(viewModel) {
        {
            viewModel.updateSettings { it.copy(privacyMaskEnabled = !it.privacyMaskEnabled) }
        }
    }

    val openCreditRepay: (AccountEntity) -> Unit = { creditAccount ->
        val candidates = viewModel.activeAccounts.value
            .ifEmpty { viewModel.allAccounts.value.filter { !it.archived } }
            .filter { it.id != creditAccount.id }
        val preferredPayer = candidates.firstOrNull {
            (it.groupType == AccountGroup.DEBIT || it.groupType == AccountGroup.WALLET) &&
                it.currencyCode.equals(creditAccount.currencyCode, ignoreCase = true)
        } ?: candidates.firstOrNull {
            it.groupType == AccountGroup.DEBIT || it.groupType == AccountGroup.WALLET
        } ?: candidates.firstOrNull {
            it.groupType != AccountGroup.CREDIT
        } ?: candidates.firstOrNull()

        editingTransaction = null
        refundOriginTransaction = null
        quickRecordInitialType = TransactionType.TRANSFER
        quickRecordInitialAccountId = preferredPayer?.id
        quickRecordInitialToAccountId = creditAccount.id
        quickRecordInitialAmountMicros = (-creditAccount.balanceMicros).takeIf { it > 0L }
        showQuickRecord = true
    }

    YubraeTheme(
        themeMode = settings.themeMode,
        dynamicColor = settings.dynamicColor,
        themeStyle = settings.themeStyle,
        oledPureBlack = settings.oledPureBlack,
        greenExpenseMode = settings.greenExpenseMode,
        liquidGlassTransparency = (liveGlassTransparencyPreview ?: settings.liquidGlassTransparency).coerceIn(0, 100)
    ) {
        CompositionLocalProvider(
            LocalPrivacyMasked provides settings.privacyMaskEnabled,
            LocalTodayDate provides currentToday
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                LiquidGlassAmbientBackground(modifier = Modifier.fillMaxSize())
                val reducedMotion = rememberReducedMotion()
                val isGlass = KairoTheme.semantic.isLiquidGlass
                val glassTokens = KairoTheme.semantic.glass
                AnimatedContent(
                    targetState = currentLayer,
                    transitionSpec = {
                        if (reducedMotion) {
                            (fadeIn(animationSpec = tween(durationMillis = 120)) togetherWith
                                fadeOut(animationSpec = tween(durationMillis = 100)))
                                .using(SizeTransform(clip = false))
                        } else if (isGlass) {
                            val enterEasing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)
                            when {
                                initialState is RootLayer.MainTabs && targetState !is RootLayer.MainTabs -> {
                                    ((slideInHorizontally(
                                        animationSpec = tween(durationMillis = 210, easing = enterEasing),
                                        initialOffsetX = { fullWidth -> fullWidth / 4 }
                                    ) + fadeIn(animationSpec = tween(durationMillis = 160))) togetherWith
                                        (slideOutHorizontally(
                                            animationSpec = tween(durationMillis = 150, easing = FastOutSlowInEasing),
                                            targetOffsetX = { fullWidth -> -fullWidth / 8 }
                                        ) + fadeOut(animationSpec = tween(durationMillis = 150))))
                                        .apply { targetContentZIndex = 1f }
                                        .using(SizeTransform(clip = false))
                                }
                                initialState !is RootLayer.MainTabs && targetState is RootLayer.MainTabs -> {
                                    ((slideInHorizontally(
                                        animationSpec = tween(durationMillis = 210, easing = enterEasing),
                                        initialOffsetX = { fullWidth -> -fullWidth / 8 }
                                    ) + fadeIn(animationSpec = tween(durationMillis = 160))) togetherWith
                                        (slideOutHorizontally(
                                            animationSpec = tween(durationMillis = 150, easing = FastOutSlowInEasing),
                                            targetOffsetX = { fullWidth -> fullWidth / 4 }
                                        ) + fadeOut(animationSpec = tween(durationMillis = 150))))
                                        .apply { targetContentZIndex = -1f }
                                        .using(SizeTransform(clip = false))
                                }
                                else -> {
                                    (fadeIn(animationSpec = tween(durationMillis = 210)) togetherWith
                                        fadeOut(animationSpec = tween(durationMillis = 150)))
                                        .using(SizeTransform(clip = false))
                                }
                            }
                        } else {
                            when {
                                initialState is RootLayer.MainTabs && targetState !is RootLayer.MainTabs -> {
                                    ((slideInHorizontally(
                                        animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing),
                                        initialOffsetX = { fullWidth -> fullWidth / 4 }
                                    ) + fadeIn(animationSpec = tween(durationMillis = 150))) togetherWith
                                        (slideOutHorizontally(
                                            animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing),
                                            targetOffsetX = { fullWidth -> -fullWidth / 8 }
                                        ) + fadeOut(animationSpec = tween(durationMillis = 120))))
                                        .apply { targetContentZIndex = 1f }
                                        .using(SizeTransform(clip = false))
                                }
                                initialState !is RootLayer.MainTabs && targetState is RootLayer.MainTabs -> {
                                    ((slideInHorizontally(
                                        animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing),
                                        initialOffsetX = { fullWidth -> -fullWidth / 8 }
                                    ) + fadeIn(animationSpec = tween(durationMillis = 150))) togetherWith
                                        (slideOutHorizontally(
                                            animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing),
                                            targetOffsetX = { fullWidth -> fullWidth / 4 }
                                        ) + fadeOut(animationSpec = tween(durationMillis = 150))))
                                        .apply { targetContentZIndex = -1f }
                                        .using(SizeTransform(clip = false))
                                }
                                else -> {
                                    (fadeIn(animationSpec = tween(durationMillis = 160)) togetherWith
                                        fadeOut(animationSpec = tween(durationMillis = 140)))
                                        .using(SizeTransform(clip = false))
                                }
                            }
                        }
                    },
                    label = "root_layer_transition"
                ) { layer ->
                    when (layer) {
                        is RootLayer.Overlay -> {
                            when (layer.kind) {
                                OverlayRouteKinds.ACCOUNT_DETAIL -> AccountDetailHost(
                                    viewModel = viewModel,
                                    accountId = layer.accountId,
                                    settings = settings,
                                    onBack = { overlayKind = OverlayRouteKinds.NONE },
                                    onQuickRecord = { accountId ->
                                        editingTransaction = null
                                        refundOriginTransaction = null
                                        quickRecordInitialType = TransactionType.EXPENSE
                                        quickRecordInitialAccountId = accountId
                                        quickRecordInitialToAccountId = null
                                        quickRecordInitialAmountMicros = null
                                        showQuickRecord = true
                                    },
                                    onQuickTransfer = { accountId ->
                                        editingTransaction = null
                                        refundOriginTransaction = null
                                        quickRecordInitialType = TransactionType.TRANSFER
                                        quickRecordInitialAccountId = accountId
                                        quickRecordInitialToAccountId = null
                                        quickRecordInitialAmountMicros = null
                                        showQuickRecord = true
                                    },
                                    onQuickRepayCredit = { creditAccount ->
                                        openCreditRepay(creditAccount)
                                    },
                                    onEditTransaction = { tx ->
                                        editingTransaction = tx
                                        refundOriginTransaction = null
                                        quickRecordInitialToAccountId = null
                                        quickRecordInitialAmountMicros = null
                                        showQuickRecord = true
                                    },
                                    onRefundTransaction = { tx ->
                                        editingTransaction = null
                                        refundOriginTransaction = tx
                                        quickRecordInitialType = TransactionType.INCOME
                                        quickRecordInitialAccountId = tx.accountId
                                        quickRecordInitialToAccountId = null
                                        quickRecordInitialAmountMicros = null
                                        showQuickRecord = true
                                    },
                                    onOpenAccountAliases = {
                                        tabScrollJob?.cancel()
                                        tabScrollJob = null
                                        tabScrollToken++
                                        programmaticTargetTab = null
                                        overlayKind = OverlayRouteKinds.NONE
                                        selectedTab = 3
                                        settingsSubRoute = SettingsRoutes.RULES
                                        scope.launch {
                                            pagerState.scrollToPage(3)
                                        }
                                    }
                                )
                                OverlayRouteKinds.HIDDEN_ASSETS -> HiddenAssetsScreen(
                                    viewModel = viewModel,
                                    onOpenAccountDetail = { account ->
                                        overlayAccountId = account.id
                                        overlayKind = OverlayRouteKinds.ACCOUNT_DETAIL
                                    },
                                    onBack = { overlayKind = OverlayRouteKinds.NONE }
                                )
                                OverlayRouteKinds.REIMBURSE -> ReimburseCenterHost(
                                    viewModel = viewModel,
                                    settings = settings,
                                    onBack = { overlayKind = OverlayRouteKinds.NONE },
                                    onClickTransaction = { tx ->
                                        editingTransaction = tx
                                        refundOriginTransaction = null
                                        quickRecordInitialToAccountId = null
                                        quickRecordInitialAmountMicros = null
                                        showQuickRecord = true
                                    }
                                )
                                OverlayRouteKinds.DEBTS -> DebtCenterHost(
                                    viewModel = viewModel,
                                    settings = settings,
                                    onBack = { overlayKind = OverlayRouteKinds.NONE }
                                )
                                OverlayRouteKinds.CATEGORIES -> CategoryManageHost(
                                    viewModel = viewModel,
                                    onBack = { overlayKind = OverlayRouteKinds.NONE }
                                )
                                OverlayRouteKinds.TAGS -> TagManageHost(
                                    viewModel = viewModel,
                                    onBack = { overlayKind = OverlayRouteKinds.NONE }
                                )
                            }
                        }

                        is RootLayer.SettingsSub -> {
                            when (layer.route) {
                                SettingsRoutes.AUTO_CAPTURE -> AutoCaptureSettingsScreen(
                                    viewModel = viewModel,
                                    onBack = { settingsSubRoute = SettingsRoutes.HUB }
                                )
                                SettingsRoutes.APPEARANCE -> AppearanceSecurityScreen(
                                    viewModel = viewModel,
                                    onBack = { settingsSubRoute = SettingsRoutes.HUB },
                                    liveGlassTransparencyPreview = liveGlassTransparencyPreview,
                                    onGlassTransparencyPreviewChange = { liveGlassTransparencyPreview = it }
                                )
                                SettingsRoutes.LOGS -> CaptureLogsScreen(
                                    viewModel = viewModel,
                                    onBack = { settingsSubRoute = SettingsRoutes.HUB },
                                    onOpenTransaction = { txId ->
                                        scope.launch {
                                            val found = viewModel.findTransactionById(txId)
                                            if (found != null) {
                                                editingTransaction = found
                                                refundOriginTransaction = null
                                                quickRecordInitialToAccountId = null
                                                quickRecordInitialAmountMicros = null
                                                showQuickRecord = true
                                            } else {
                                                viewModel.showMessage("未找到关联交易 #$txId")
                                            }
                                        }
                                    }
                                )
                                SettingsRoutes.RULES -> RulesAndAliasesScreen(
                                    viewModel = viewModel,
                                    onBack = { settingsSubRoute = SettingsRoutes.HUB }
                                )
                                SettingsRoutes.LLM -> LlmSettingsScreen(
                                    viewModel = viewModel,
                                    onBack = { settingsSubRoute = SettingsRoutes.HUB }
                                )
                                SettingsRoutes.RATES -> ExchangeRatesScreen(
                                    viewModel = viewModel,
                                    onBack = { settingsSubRoute = SettingsRoutes.HUB }
                                )
                                SettingsRoutes.RECURRING -> RecurringRulesScreen(
                                    viewModel = viewModel,
                                    onBack = { settingsSubRoute = SettingsRoutes.HUB }
                                )
                                SettingsRoutes.IMPORT_BACKUP -> ImportAndBackupScreen(
                                    viewModel = viewModel,
                                    onBack = { settingsSubRoute = SettingsRoutes.HUB }
                                )
                            }
                        }

                        RootLayer.MainTabs -> {
                            DisposableEffect(Unit) {
                                onDispose {
                                    tabScrollJob?.cancel()
                                    tabScrollJob = null
                                    tabScrollToken++
                                    programmaticTargetTab = null
                                }
                            }
                            Scaffold(
                                containerColor = KairoTheme.screenContainerColor,
                                contentColor = MaterialTheme.colorScheme.onBackground,
                                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                                floatingActionButtonPosition = FabPosition.End,
                                floatingActionButton = {
                                    AnimatedVisibility(
                                        visible = pagerState.currentPage == 0 && !isTxMultiSelect,
                                        enter = if (reducedMotion) {
                                            fadeIn(animationSpec = tween(durationMillis = 120))
                                        } else {
                                            fadeIn() + scaleIn(initialScale = 0.85f)
                                        },
                                        exit = if (reducedMotion) {
                                            fadeOut(animationSpec = tween(durationMillis = 100))
                                        } else {
                                            fadeOut() + scaleOut(targetScale = 0.85f)
                                        }
                                    ) {
                                        HomeAiRecordFab(
                                            onSmartInput = {
                                                smartInputImagePath = null
                                                smartInputInitialImageDrafts = emptyList()
                                                showSmartInput = true
                                            }
                                        )
                                    }
                                },
                                bottomBar = {
                                    YubraeBottomBar(
                                        selectedTab = selectedTab,
                                        pendingCount = pendingCount,
                                        hasUpdateBadge = hasAvailableUpdate || upcomingRecurringCount > 0,
                                        isPagerDragging = isPagerDragging,
                                        pagerOffsetProvider = {
                                            (pagerState.currentPage + pagerState.currentPageOffsetFraction)
                                                .coerceIn(0f, bottomTabs.lastIndex.toFloat())
                                        },
                                        onSelectTab = { index ->
                                            val targetTab = index.coerceIn(0, bottomTabs.lastIndex)
                                            val prevSelected = selectedTab
                                            val currentPage = pagerState.currentPage
                                            if (targetTab == 3 || targetTab != prevSelected || targetTab != currentPage) {
                                                settingsSubRoute = SettingsRoutes.HUB
                                            }
                                            if (targetTab != 0) {
                                                isTxMultiSelect = false
                                            }
                                            val alreadySettled = currentPage == targetTab &&
                                                abs(pagerState.currentPageOffsetFraction) < 0.001f &&
                                                !pagerState.isScrollInProgress
                                            selectedTab = targetTab
                                            tabScrollJob?.cancel()
                                            if (alreadySettled) {
                                                tabScrollJob = null
                                                tabScrollToken++
                                                programmaticTargetTab = null
                                            } else {
                                                val token = ++tabScrollToken
                                                val visualPage = (currentPage + pagerState.currentPageOffsetFraction)
                                                    .coerceIn(0f, bottomTabs.lastIndex.toFloat())
                                                val shouldAnimateAdjacent = !reducedMotion && (
                                                    abs(targetTab - currentPage) <= 1 ||
                                                        (abs(targetTab - prevSelected) <= 1 && abs(targetTab - visualPage) < 1.85f)
                                                    )
                                                programmaticTargetTab = targetTab
                                                tabScrollJob = scope.launch {
                                                    try {
                                                        if (shouldAnimateAdjacent) {
                                                            pagerState.animateScrollToPage(
                                                                page = targetTab,
                                                                animationSpec = tween(
                                                                    durationMillis = 180,
                                                                    easing = FastOutSlowInEasing
                                                                )
                                                            )
                                                        } else {
                                                            pagerState.scrollToPage(targetTab)
                                                        }
                                                    } finally {
                                                        if (tabScrollToken == token) {
                                                            programmaticTargetTab = null
                                                            tabScrollJob = null
                                                        }
                                                    }
                                                }
                                            }
                                        },
                                        onQuickRecord = {
                                            editingTransaction = null
                                            refundOriginTransaction = null
                                            quickRecordInitialType = TransactionType.EXPENSE
                                            quickRecordInitialAccountId = null
                                            quickRecordInitialToAccountId = null
                                            quickRecordInitialAmountMicros = null
                                            showQuickRecord = true
                                        },
                                        onSmartInput = {
                                            smartInputImagePath = null
                                            smartInputInitialImageDrafts = emptyList()
                                            showSmartInput = true
                                        }
                                    )
                                }
                            ) { innerPadding ->
                                HorizontalPager(
                                    state = pagerState,
                                    userScrollEnabled = !isTxMultiSelect,
                                    beyondViewportPageCount = 3,
                                    flingBehavior = PagerDefaults.flingBehavior(
                                        state = pagerState,
                                        snapPositionalThreshold = 0.25f
                                    ),
                                    modifier = Modifier.fillMaxSize()
                                ) { page ->
                                    Box(modifier = Modifier.fillMaxSize()) {
                                        when (page) {
                                            0 -> TransactionsScreen(
                                                viewModel = viewModel,
                                                onEditTransaction = { tx ->
                                                    editingTransaction = tx
                                                    refundOriginTransaction = null
                                                    quickRecordInitialToAccountId = null
                                                    quickRecordInitialAmountMicros = null
                                                    showQuickRecord = true
                                                },
                                                onOpenQuickRecord = {
                                                    editingTransaction = null
                                                    refundOriginTransaction = null
                                                    quickRecordInitialType = TransactionType.EXPENSE
                                                    quickRecordInitialAccountId = null
                                                    quickRecordInitialToAccountId = null
                                                    quickRecordInitialAmountMicros = null
                                                    showQuickRecord = true
                                                },
                                                contentPadding = innerPadding,
                                                onRefundTransaction = { tx ->
                                                    editingTransaction = null
                                                    refundOriginTransaction = tx
                                                    quickRecordInitialType = TransactionType.INCOME
                                                    quickRecordInitialAccountId = tx.accountId
                                                    quickRecordInitialToAccountId = null
                                                    quickRecordInitialAmountMicros = null
                                                    showQuickRecord = true
                                                },
                                                onBatchUpdateCategory = { ids, catId ->
                                                    viewModel.batchUpdateCategory(ids, catId)
                                                },
                                                onBatchDeleteTransactions = { ids ->
                                                    viewModel.batchDeleteTransactions(ids)
                                                },
                                                listState = txListState,
                                                onOpenLedgerManager = { showLedgerSheet = true },
                                                onTogglePrivacy = onTogglePrivacy,
                                                onMultiSelectModeChange = { isTxMultiSelect = it }
                                            )
                                            1 -> AssetsScreen(
                                                viewModel = viewModel,
                                                onOpenQuickTransfer = {
                                                    editingTransaction = null
                                                    refundOriginTransaction = null
                                                    quickRecordInitialType = TransactionType.TRANSFER
                                                    quickRecordInitialAccountId = null
                                                    quickRecordInitialToAccountId = null
                                                    quickRecordInitialAmountMicros = null
                                                    showQuickRecord = true
                                                },
                                                onOpenQuickRecordForAccount = { accId ->
                                                    editingTransaction = null
                                                    refundOriginTransaction = null
                                                    quickRecordInitialType = TransactionType.EXPENSE
                                                    quickRecordInitialAccountId = accId
                                                    quickRecordInitialToAccountId = null
                                                    quickRecordInitialAmountMicros = null
                                                    showQuickRecord = true
                                                },
                                                contentPadding = innerPadding,
                                                pendingReimburseCount = pendingReimburseCount,
                                                openDebtCount = openDebtCount,
                                                onOpenAccountDetail = { account ->
                                                    overlayAccountId = account.id
                                                    overlayKind = OverlayRouteKinds.ACCOUNT_DETAIL
                                                },
                                                onOpenReimburseCenter = {
                                                    overlayKind = OverlayRouteKinds.REIMBURSE
                                                },
                                                onOpenDebtCenter = {
                                                    overlayKind = OverlayRouteKinds.DEBTS
                                                },
                                                listState = assetsListState,
                                                onTogglePrivacy = onTogglePrivacy,
                                                onOpenExchangeRates = {
                                                    tabScrollJob?.cancel()
                                                    tabScrollJob = null
                                                    tabScrollToken++
                                                    programmaticTargetTab = null
                                                    selectedTab = 3
                                                    settingsSubRoute = SettingsRoutes.RATES
                                                    scope.launch {
                                                        pagerState.scrollToPage(3)
                                                    }
                                                },
                                                onOpenHiddenAssets = {
                                                    overlayKind = OverlayRouteKinds.HIDDEN_ASSETS
                                                },
                                                onOpenCreditRepay = { creditAccount ->
                                                    openCreditRepay(creditAccount)
                                                }
                                            )
                                            2 -> StatsScreen(
                                                viewModel = viewModel,
                                                contentPadding = innerPadding,
                                                onEditTransaction = { tx ->
                                                    editingTransaction = tx
                                                    refundOriginTransaction = null
                                                    quickRecordInitialToAccountId = null
                                                    quickRecordInitialAmountMicros = null
                                                    showQuickRecord = true
                                                },
                                                listState = statsListState,
                                                onOpenLedgerManager = { showLedgerSheet = true },
                                                onTogglePrivacy = onTogglePrivacy
                                            )
                                            else -> MineHubScreen(
                                                viewModel = viewModel,
                                                onNavigate = { route ->
                                                    when (route) {
                                                        SettingsRoutes.CATEGORIES -> overlayKind = OverlayRouteKinds.CATEGORIES
                                                        SettingsRoutes.TAGS -> overlayKind = OverlayRouteKinds.TAGS
                                                        SettingsRoutes.REIMBURSE -> overlayKind = OverlayRouteKinds.REIMBURSE
                                                        SettingsRoutes.DEBTS -> overlayKind = OverlayRouteKinds.DEBTS
                                                        else -> settingsSubRoute = route
                                                    }
                                                },
                                                onOpenLedgerManager = { showLedgerSheet = true },
                                                onTogglePrivacy = onTogglePrivacy,
                                                listState = mineListState,
                                                contentPadding = innerPadding
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // 全局 SnackBar 宿主（覆盖主 Tab、设置二级页与全屏业务中心；Tab 0 显示右下角 FAB 时抬高并避让 FAB）
                val showHomeFab = !hasOverlayScreen &&
                    !isInsideSettingsSubScreen &&
                    pagerState.currentPage == 0 &&
                    !isTxMultiSelect
                val snackbarBottomPadding = when {
                    hasOverlayScreen || isInsideSettingsSubScreen -> 16.dp
                    showHomeFab -> if (isGlass) 94.dp else 78.dp
                    else -> if (isGlass) 84.dp else 68.dp
                }
                SnackbarHost(
                    hostState = snackbarHostState,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .imePadding()
                        .padding(
                            end = if (showHomeFab) 66.dp else 0.dp,
                            bottom = snackbarBottomPadding
                        )
                ) { snackbarData ->
                    if (isGlass && glassTokens != null) {
                        Snackbar(
                            snackbarData = snackbarData,
                            shape = RoundedCornerShape(16.dp),
                            containerColor = glassTokens.dialogFill,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                            actionColor = MaterialTheme.colorScheme.primary
                        )
                    } else {
                        Snackbar(snackbarData = snackbarData)
                    }
                }

                val dismissQuickRecord = {
                    clearHostFocusAndHideIme()
                    showQuickRecord = false
                    editingTransaction = null
                    refundOriginTransaction = null
                    quickRecordInitialAccountId = null
                    quickRecordInitialToAccountId = null
                    quickRecordInitialAmountMicros = null
                }
                BackHandler(enabled = showQuickRecord) {
                    dismissQuickRecord()
                }

                if (showQuickRecord) {
                    val activeAccounts by viewModel.activeAccounts.collectAsStateWithLifecycle()
                    val categories by viewModel.categories.collectAsStateWithLifecycle()
                    val ledgers by viewModel.ledgers.collectAsStateWithLifecycle()
                    val tags by viewModel.tags.collectAsStateWithLifecycle()
                    val resolvedLedgerId = settings.activeLedgerId.takeIf { id ->
                        id > 0L && ledgers.any { it.id == id && !it.archived }
                    } ?: viewModel.firstActiveLedgerId(ledgers) ?: 0L
                    QuickRecordSheet(
                        viewModel = viewModel,
                        accounts = activeAccounts,
                        categories = categories,
                        pinnedCurrencies = settings.pinnedCurrencies,
                        baseCurrency = settings.baseCurrency,
                        existingTransaction = editingTransaction,
                        initialType = quickRecordInitialType,
                        initialAccountId = quickRecordInitialAccountId,
                        ledgers = ledgers,
                        initialLedgerId = resolvedLedgerId,
                        refundOfTransaction = refundOriginTransaction,
                        llmEnabled = settings.llmEnabled,
                        onAnalyzeReceiptImage = { path -> viewModel.parseReceiptImageBatch(path) },
                        onOpenMultiReceiptDrafts = { path, drafts ->
                            dismissQuickRecord()
                            smartInputImagePath = path
                            smartInputInitialImageDrafts = drafts
                            showSmartInput = true
                        },
                        onOpenCategoryManager = {
                            dismissQuickRecord()
                            overlayKind = OverlayRouteKinds.CATEGORIES
                        },
                        availableTags = tags,
                        onQuickCreateTag = { name, colorHex ->
                            viewModel.saveTag(
                                TagEntity(
                                    name = name,
                                    groupName = "自定义",
                                    colorHex = colorHex,
                                    sortOrder = 300,
                                    isSystem = false
                                )
                            )
                        },
                        onQuickCreateCategory = { category ->
                            viewModel.createCategoryAndReturnId(category)
                        },
                        initialToAccountId = quickRecordInitialToAccountId,
                        initialAmountMicros = quickRecordInitialAmountMicros,
                        onDismiss = dismissQuickRecord
                    )
                }

                // 隐私生物识别锁屏遮罩
                if (isAppLocked && settings.biometricLockEnabled) {
                    AppLockOverlay(
                        onRequestUnlock = {
                            val activity = context as? FragmentActivity
                            if (activity == null) {
                                isAppLocked = false
                            } else {
                                BiometricLockHelper.authenticate(
                                    activity = activity,
                                    onSuccess = {
                                        isAppLocked = false
                                        lockError = null
                                    },
                                    onFailure = { msg -> lockError = msg }
                                )
                            }
                        },
                        errorMessage = lockError
                    )
                }
            }

            if (showLedgerSheet) {
                val ledgers by viewModel.ledgers.collectAsStateWithLifecycle()
                val allTransactions by viewModel.allTransactions.collectAsStateWithLifecycle()
                val budgets by viewModel.budgets.collectAsStateWithLifecycle()
                LedgerManageSheet(
                    ledgers = ledgers,
                    activeLedgerId = settings.activeLedgerId,
                    pinnedCurrencies = settings.pinnedCurrencies,
                    onSelectLedger = { ledgerId -> viewModel.setActiveLedger(ledgerId) },
                    onSaveLedger = { ledger -> viewModel.saveLedger(ledger) },
                    onArchiveLedger = { ledgerId, archived ->
                        viewModel.archiveLedger(ledgerId, archived)
                    },
                    onDismiss = { showLedgerSheet = false },
                    transactions = allTransactions,
                    budgets = budgets,
                    onDeleteLedger = { ledgerId, migrateToLedgerId ->
                        viewModel.deleteLedger(ledgerId, migrateToLedgerId)
                    }
                )
            }

            if (showSmartInput) {
                val sheetScope = rememberCoroutineScope()
                val activeAccounts by viewModel.activeAccounts.collectAsStateWithLifecycle()
                val categories by viewModel.categories.collectAsStateWithLifecycle()
                val ledgers by viewModel.ledgers.collectAsStateWithLifecycle()
                val resolvedLedgerId = settings.activeLedgerId.takeIf { id ->
                    id > 0L && ledgers.any { it.id == id && !it.archived }
                } ?: viewModel.firstActiveLedgerId(ledgers) ?: 0L
                SmartInputSheet(
                    accounts = activeAccounts,
                    categories = categories,
                    ledgers = ledgers,
                    activeLedgerId = resolvedLedgerId,
                    baseCurrency = settings.baseCurrency,
                    llmEnabled = settings.llmEnabled,
                    initialImagePath = smartInputImagePath,
                    initialImageDrafts = smartInputInitialImageDrafts,
                    onParseText = { text -> viewModel.parseSmartInputText(text) },
                    onParseImage = { path -> viewModel.parseReceiptImageBatch(path) },
                    onSaveDrafts = { drafts, ledgerId, attachmentPath ->
                        viewModel.saveSmartDrafts(drafts, ledgerId, attachmentPath) {
                            // 只关闭发起本次保存的面板，保留用户随后新开的草稿。
                            sheetScope.launch {
                                showSmartInput = false
                                smartInputImagePath = null
                                smartInputInitialImageDrafts = emptyList()
                            }
                        }
                    },
                    onDismiss = {
                        showSmartInput = false
                        smartInputImagePath = null
                        smartInputInitialImageDrafts = emptyList()
                    },
                    isVoiceAiFallbackReady = viewModel.isVoiceAiFallbackReady(),
                    onTranscribeVoiceAudio = { wavBytes -> viewModel.transcribeVoiceAudio(wavBytes) }
                )
            }

            if (showUpdateDialog && !(isAppLocked && settings.biometricLockEnabled)) {
                AppUpdateDialog(
                    state = updateState,
                    mirrorPrefix = settings.updateMirrorPrefix,
                    canInstallPackages = { viewModel.canRequestPackageInstalls(context) },
                    onDismiss = { viewModel.dismissUpdateDialog() },
                    onRetryCheck = { viewModel.checkForUpdates(manual = true) },
                    onStartDownload = { info -> viewModel.startUpdateDownload(info) },
                    onCancelDownload = { viewModel.cancelUpdateDownload() },
                    onInstallReady = { viewModel.installReadyUpdate(context) },
                    onOpenUnknownSources = { viewModel.openUnknownAppSourcesSettings(context) },
                    onIgnoreVersion = { tag -> viewModel.ignoreUpdateVersion(tag) },
                    onOpenBrowser = { url -> viewModel.openUpdateReleasePage(context, url) },
                    onSaveMirrorPrefix = { prefix -> viewModel.saveUpdateMirrorPrefix(prefix) }
                )
            }
        }
    }
}

@Composable
private fun AccountDetailHost(
    viewModel: KairoMainViewModel,
    accountId: Long,
    settings: AppSettings,
    onBack: () -> Unit,
    onQuickRecord: (Long) -> Unit,
    onQuickTransfer: (Long) -> Unit,
    onQuickRepayCredit: (AccountEntity) -> Unit,
    onEditTransaction: (TransactionEntity) -> Unit,
    onRefundTransaction: (TransactionEntity) -> Unit,
    onOpenAccountAliases: () -> Unit
) {
    val allAccounts by viewModel.allAccounts.collectAsStateWithLifecycle()
    val allTransactions by viewModel.allTransactions.collectAsStateWithLifecycle()
    val categories by viewModel.categories.collectAsStateWithLifecycle()
    val installments by viewModel.installments.collectAsStateWithLifecycle()
    val assetsUiState by viewModel.assetsUiState.collectAsStateWithLifecycle()

    val targetAccount = allAccounts.firstOrNull { it.id == accountId }
    var seenTargetAccount by remember(accountId) { mutableStateOf(false) }
    LaunchedEffect(targetAccount != null) {
        if (targetAccount != null) {
            seenTargetAccount = true
        }
    }
    if (targetAccount == null) {
        LaunchedEffect(accountId, seenTargetAccount, allAccounts.size) {
            if (seenTargetAccount || allAccounts.isNotEmpty()) {
                onBack()
            }
        }
        return
    }

    AccountDetailScreen(
        account = targetAccount,
        allAccounts = allAccounts,
        transactions = allTransactions,
        categories = categories,
        installments = installments,
        displayCurrency = assetsUiState.displayCurrency,
        convertedBalanceMicros = assetsUiState.netWorth.accountConvertedBalances[targetAccount.id],
        onBack = onBack,
        onQuickRecord = { onQuickRecord(targetAccount.id) },
        onQuickTransfer = { onQuickTransfer(targetAccount.id) },
        onCalibrateBalance = { targetBalance, note, createRecord ->
            viewModel.calibrateAccountBalance(targetAccount.id, targetBalance, note, createRecord)
        },
        onEditAccount = { updated -> viewModel.saveAccount(updated) },
        onEditAccountWithGroup = { updated, groupOverride ->
            viewModel.saveAccount(
                account = updated,
                assetGroupOverride = groupOverride,
                updateAssetGroupOverride = true
            )
        },
        assetGroupOrder = settings.assetGroupOrder,
        customAssetGroups = settings.customAssetGroups,
        assetGroupTitleOverrides = settings.assetGroupTitleOverrides,
        currentAssetGroupOverride = settings.accountAssetGroupOverrides[targetAccount.id],
        onQuickCreateAssetGroup = { name, iconKey, colorHex, onCreated ->
            viewModel.saveCustomAssetGroup(
                id = null,
                name = name,
                icon = iconKey,
                colorHex = colorHex,
                memberAccountIds = null,
                onDone = onCreated
            )
        },
        onToggleArchive = { archived ->
            viewModel.archiveAccount(targetAccount.id, archived)
        },
        onDeleteAccount = { migrateToAccountId ->
            viewModel.deleteAccount(targetAccount.id, migrateToAccountId) {
                onBack()
            }
        },
        onEditTransaction = onEditTransaction,
        onSaveInstallment = { plan -> viewModel.saveInstallment(plan) },
        onRecordInstallmentPeriod = { planId -> viewModel.recordInstallmentPeriod(planId) },
        onDeleteInstallment = { planId -> viewModel.deleteInstallment(planId) },
        pinnedCurrencies = settings.pinnedCurrencies,
        onQuickRepayCredit = { onQuickRepayCredit(targetAccount) },
        onDeleteTransaction = { txId -> viewModel.deleteTransaction(txId) },
        onDuplicateTransaction = { tx -> viewModel.duplicateTransaction(tx) },
        onRefundTransaction = onRefundTransaction,
        onBatchUpdateCategory = { ids, catId -> viewModel.batchUpdateCategory(ids, catId) },
        onBatchMoveAccount = { ids, targetAccId -> viewModel.batchMoveTransactionsAccount(ids, targetAccId) },
        onBatchDeleteTransactions = { ids -> viewModel.batchDeleteTransactions(ids) },
        onOpenAccountAliases = onOpenAccountAliases
    )
}

@Composable
private fun ReimburseCenterHost(
    viewModel: KairoMainViewModel,
    settings: AppSettings,
    onBack: () -> Unit,
    onClickTransaction: (TransactionEntity) -> Unit
) {
    val allTransactions by viewModel.allTransactions.collectAsStateWithLifecycle()
    val activeAccounts by viewModel.activeAccounts.collectAsStateWithLifecycle()
    val categories by viewModel.categories.collectAsStateWithLifecycle()
    val exchangeRates by viewModel.exchangeRates.collectAsStateWithLifecycle()

    ReimburseCenterScreen(
        transactions = allTransactions,
        accounts = activeAccounts,
        categories = categories,
        baseCurrency = settings.baseCurrency,
        rates = exchangeRates,
        convertToBase = { tx ->
            viewModel.convertTxToDisplayBase(tx, settings.baseCurrency, exchangeRates)
        },
        onBack = onBack,
        onSettleReimbursements = { txIds, targetAccId, note ->
            viewModel.settleReimbursements(txIds, targetAccId, note)
        },
        onMarkStatusNone = { txId -> viewModel.clearTransactionReimburseFlag(txId) },
        onClickTransaction = onClickTransaction
    )
}

@Composable
private fun DebtCenterHost(
    viewModel: KairoMainViewModel,
    settings: AppSettings,
    onBack: () -> Unit
) {
    val debts by viewModel.debts.collectAsStateWithLifecycle()
    val activeAccounts by viewModel.activeAccounts.collectAsStateWithLifecycle()
    val exchangeRates by viewModel.exchangeRates.collectAsStateWithLifecycle()

    DebtCenterScreen(
        debts = debts,
        accounts = activeAccounts,
        baseCurrency = settings.baseCurrency,
        pinnedCurrencies = settings.pinnedCurrencies,
        onBack = onBack,
        onSaveDebt = { debt, sync -> viewModel.saveDebt(debt, sync) },
        onSettleDebt = { debtId, settleAmt, accId, note ->
            viewModel.settleDebt(debtId, settleAmt, accId, note)
        },
        onDeleteDebt = { debtId -> viewModel.deleteDebt(debtId) },
        rates = exchangeRates
    )
}

@Composable
private fun CategoryManageHost(
    viewModel: KairoMainViewModel,
    onBack: () -> Unit
) {
    val categories by viewModel.categories.collectAsStateWithLifecycle()

    CategoryManageScreen(
        categories = categories,
        onSaveCategory = { cat -> viewModel.saveCategory(cat) },
        onDeleteCategory = { catId -> viewModel.deleteCategory(catId) },
        onSeedPresets = { viewModel.seedPresetCategories() },
        onBack = onBack
    )
}

@Composable
private fun TagManageHost(
    viewModel: KairoMainViewModel,
    onBack: () -> Unit
) {
    val tags by viewModel.tags.collectAsStateWithLifecycle()
    val transactions by viewModel.allTransactions.collectAsStateWithLifecycle()

    TagManageScreen(
        tags = tags,
        transactions = transactions,
        onSaveTag = { tag -> viewModel.saveTag(tag) },
        onDeleteTag = { tagId -> viewModel.deleteTag(tagId) },
        onSeedPresets = { viewModel.seedPresetTags() },
        onBack = onBack
    )
}

@Composable
private fun HomeAiRecordFab(
    onSmartInput: () -> Unit
) {
    val semantic = KairoTheme.semantic
    val glass = semantic.glass
    if (semantic.isLiquidGlass && glass != null) {
        val glowColor = if (glass.isOledPureBlack) Color.Transparent else glass.accentColor.copy(alpha = 0.28f)
        Box(
            modifier = Modifier
                .size(52.dp)
                .drawWithCache {
                    val glowRadius = size.maxDimension * 0.72f
                    val glowBrush = if (!glass.isOledPureBlack) {
                        Brush.radialGradient(
                            colors = listOf(glowColor, Color.Transparent),
                            radius = glowRadius.coerceAtLeast(1f)
                        )
                    } else {
                        null
                    }
                    onDrawBehind {
                        if (glowBrush != null) {
                            drawCircle(brush = glowBrush, radius = glowRadius)
                        }
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .liquidGlassPress(
                        maxScale = 1.065f,
                        enableGlow = true,
                        enableStretch = true
                    )
                    .clip(CircleShape)
                    .drawWithCache {
                        val fabBgBrush = Brush.linearGradient(colors = glass.fabGradient)
                        val topHighlightBrush = Brush.verticalGradient(
                            0.0f to Color.White.copy(alpha = 0.32f),
                            0.52f to Color.Transparent
                        )
                        val rimBrush = Brush.linearGradient(colors = glass.chromaticRimColors)
                        val strokeWidth = 1.dp.toPx()
                        val halfStroke = strokeWidth * 0.5f
                        val circleRadius = (size.minDimension * 0.5f - halfStroke).coerceAtLeast(0f)
                        onDrawWithContent {
                            drawRect(brush = fabBgBrush)
                            drawContent()
                            drawCircle(brush = topHighlightBrush)
                            if (circleRadius > 0f) {
                                drawCircle(
                                    brush = rimBrush,
                                    radius = circleRadius,
                                    style = Stroke(width = strokeWidth)
                                )
                            }
                        }
                    }
                    .clickable(onClick = onSmartInput),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = "AI 快速记账",
                    tint = Color.White,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
        return
    }

    val primaryColor = MaterialTheme.colorScheme.primary
    Box(
        modifier = Modifier
            .size(50.dp)
            .shadow(
                elevation = 5.dp,
                shape = CircleShape,
                ambientColor = primaryColor.copy(alpha = 0.25f),
                spotColor = primaryColor.copy(alpha = 0.25f)
            )
            .clip(CircleShape)
            .background(primaryColor)
            .clickable(onClick = onSmartInput),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Rounded.AutoAwesome,
            contentDescription = "AI 快速记账",
            tint = MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier.size(22.dp)
        )
    }
}

private fun pageOffsetToPhysicalSlot(pageOffset: Float): Float {
    val p = pageOffset.coerceIn(0f, 3f)
    return when {
        p <= 1f -> p
        p < 2f -> 1f + (p - 1f) * 2f
        else -> 3f + (p - 2f)
    }
}

private fun tabToPhysicalSlot(tabIndex: Int): Float = when (tabIndex.coerceIn(0, 3)) {
    0 -> 0f
    1 -> 1f
    2 -> 3f
    else -> 4f
}

private fun dockRawSlotToTab(rawSlot: Float): Int = when {
    rawSlot < 1f -> 0
    rawSlot < 2.5f -> 1
    rawSlot < 4f -> 2
    else -> 3
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun YubraeBottomBar(
    selectedTab: Int,
    pendingCount: Int,
    hasUpdateBadge: Boolean = false,
    isPagerDragging: Boolean = false,
    pagerOffsetProvider: () -> Float = { selectedTab.toFloat() },
    onSelectTab: (Int) -> Unit,
    onQuickRecord: () -> Unit,
    onSmartInput: () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val semantic = KairoTheme.semantic
    val glass = semantic.glass
    if (semantic.isLiquidGlass && glass != null) {
        val dockShape = RoundedCornerShape(30.dp)
        val reducedMotion = rememberReducedMotion()
        val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
        val latestOnSelectTab by rememberUpdatedState(onSelectTab)

        var isFingerDragging by remember { mutableStateOf(false) }
        var isDockPressed by remember { mutableStateOf(false) }
        var isSlotSpringing by remember { mutableStateOf(false) }
        var slotAnimToken by remember { mutableIntStateOf(0) }
        var activeSpringToken by remember { mutableIntStateOf(0) }
        var completedSpringToken by remember { mutableIntStateOf(0) }
        var fingerDragSlot by remember { mutableFloatStateOf(tabToPhysicalSlot(selectedTab)) }
        var pendingReleaseFromSlot by remember { mutableStateOf<Float?>(null) }
        var releaseTrigger by remember { mutableIntStateOf(0) }

        var dockHoveredTab by remember { mutableIntStateOf(-1) }
        val dockSlotAnim = remember { Animatable(tabToPhysicalSlot(selectedTab)) }
        val dockLiftAnim = remember { Animatable(0f) }
        val dockInnerWidthHolder = remember { FloatArray(1) }
        var lastNonDragTab by remember { mutableIntStateOf(selectedTab) }

        // 声明式驱动透镜抬升膨胀，避免 scope.launch 并发竞态
        LaunchedEffect(isFingerDragging, isDockPressed, reducedMotion) {
            if (reducedMotion) {
                dockLiftAnim.snapTo(0f)
            } else if (isFingerDragging || isDockPressed) {
                dockLiftAnim.animateTo(
                    targetValue = 1f,
                    animationSpec = spring(
                        dampingRatio = 0.65f,
                        stiffness = Spring.StiffnessMedium
                    )
                )
            } else {
                dockLiftAnim.animateTo(
                    targetValue = 0f,
                    animationSpec = spring(
                        dampingRatio = 0.62f,
                        stiffness = Spring.StiffnessMedium
                    )
                )
            }
        }

        // 槽位弹簧动画：自增 token + try/finally 确保协程取消时绝不遗留死锁态
        LaunchedEffect(selectedTab, isFingerDragging, isPagerDragging, releaseTrigger, reducedMotion) {
            if (isFingerDragging) {
                return@LaunchedEffect
            }
            if (isPagerDragging) {
                val token = ++slotAnimToken
                activeSpringToken = token
                completedSpringToken = token
                isSlotSpringing = false
                pendingReleaseFromSlot = null
                lastNonDragTab = selectedTab
                return@LaunchedEffect
            }

            val prevTab = lastNonDragTab
            lastNonDragTab = selectedTab
            val releaseFrom = pendingReleaseFromSlot
            val wasSpringInterrupted = completedSpringToken != activeSpringToken

            if (reducedMotion) {
                val token = ++slotAnimToken
                activeSpringToken = token
                completedSpringToken = token
                isSlotSpringing = false
                pendingReleaseFromSlot = null
                dockSlotAnim.snapTo(tabToPhysicalSlot(selectedTab))
                return@LaunchedEffect
            }

            if (releaseFrom != null || wasSpringInterrupted || abs(selectedTab - prevTab) > 1) {
                val startSlot = releaseFrom
                    ?: if (wasSpringInterrupted) dockSlotAnim.value else tabToPhysicalSlot(prevTab)
                val targetSlot = tabToPhysicalSlot(selectedTab)
                val token = ++slotAnimToken
                activeSpringToken = token
                try {
                    isSlotSpringing = true
                    dockSlotAnim.snapTo(startSlot)
                    pendingReleaseFromSlot = null
                    dockSlotAnim.animateTo(
                        targetValue = targetSlot,
                        animationSpec = if (releaseFrom != null) {
                            spring(
                                dampingRatio = 0.68f,
                                stiffness = Spring.StiffnessMedium
                            )
                        } else {
                            spring(
                                dampingRatio = 0.78f,
                                stiffness = Spring.StiffnessMediumLow
                            )
                        }
                    )
                    completedSpringToken = token
                } finally {
                    if (slotAnimToken == token) {
                        isSlotSpringing = false
                    }
                }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 14.dp)
                .padding(bottom = 10.dp),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(60.dp)
                    .shadow(
                        elevation = if (glass.isOledPureBlack) 0.dp else 10.dp,
                        shape = dockShape,
                        ambientColor = if (glass.isDark) Color.Black.copy(alpha = 0.40f) else Color(0xFF0A3A70).copy(alpha = 0.16f),
                        spotColor = if (glass.isDark) Color.Black.copy(alpha = 0.40f) else Color(0xFF0A3A70).copy(alpha = 0.18f)
                    )
                    .clip(dockShape)
                    .background(glass.dockFill)
                    .drawWithCache {
                        val topSpecularBrush = Brush.verticalGradient(
                            0.0f to glass.cardSpecularTop.copy(alpha = if (glass.isDark) 0.18f else 0.55f),
                            0.48f to Color.Transparent
                        )
                        val rimBrush = Brush.linearGradient(
                            0.0f to glass.dockRim,
                            0.5f to glass.rimMid,
                            1.0f to glass.rimBottomEnd
                        )
                        val outerStroke = 0.5.dp.toPx()
                        val halfOuter = outerStroke * 0.5f
                        val outerRadius = CornerRadius((30.dp.toPx() - halfOuter).coerceAtLeast(0f))
                        val strokeWidth = 1.dp.toPx()
                        val halfStroke = strokeWidth * 0.5f
                        val rimInset = outerStroke * 0.55f + halfStroke
                        val rimDiameterInset = rimInset * 2f
                        val innerRadius = CornerRadius((30.dp.toPx() - rimInset).coerceAtLeast(0f))
                        onDrawWithContent {
                            drawRect(brush = topSpecularBrush)
                            drawContent()
                            if (size.width > rimDiameterInset && size.height > rimDiameterInset) {
                                drawRoundRect(
                                    brush = rimBrush,
                                    topLeft = Offset(rimInset, rimInset),
                                    size = Size(size.width - rimDiameterInset, size.height - rimDiameterInset),
                                    cornerRadius = innerRadius,
                                    style = Stroke(width = strokeWidth)
                                )
                            }
                            if (size.width > outerStroke && size.height > outerStroke) {
                                drawRoundRect(
                                    color = glass.outerHairline,
                                    topLeft = Offset(halfOuter, halfOuter),
                                    size = Size(size.width - outerStroke, size.height - outerStroke),
                                    cornerRadius = outerRadius,
                                    style = Stroke(width = outerStroke)
                                )
                            }
                        }
                    }
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 6.dp)
                        .onSizeChanged { dockInnerWidthHolder[0] = it.width.toFloat() }
                        .pointerInput(reducedMotion, isRtl) {
                            val touchSlop = viewConfiguration.touchSlop

                            fun rawXToSlotFloat(rawX: Float, innerWidth: Float): Float {
                                val slotWidth = innerWidth / 5f
                                val logicalX = if (isRtl) innerWidth - rawX else rawX
                                return (logicalX / slotWidth).coerceIn(0f, 5f)
                            }

                            awaitEachGesture {
                                val down = awaitFirstDown(
                                    requireUnconsumed = false,
                                    pass = PointerEventPass.Initial
                                )
                                val innerWidth = dockInnerWidthHolder[0]
                                if (innerWidth <= 0f) return@awaitEachGesture
                                val downSlotFloat = rawXToSlotFloat(down.position.x, innerWidth)
                                // 中央 '+' 槽位（slot 2，含微缓冲）严禁被底栏横向手势拦截，确保单击记账/长按 AI 速记 100% 灵敏
                                if (downSlotFloat in 1.92f..3.08f) {
                                    return@awaitEachGesture
                                }

                                var dragStarted = false
                                var finishedNormally = false
                                var pointerId = down.id
                                var totalDx = 0f
                                var totalDy = 0f
                                var lastHapticTab = -1
                                isDockPressed = true

                                try {
                                    while (true) {
                                        val event = awaitPointerEvent(PointerEventPass.Initial)
                                        val change = event.changes.firstOrNull { it.id == pointerId }
                                            ?: event.changes.firstOrNull()
                                            ?: break
                                        pointerId = change.id

                                        if (change.changedToUpIgnoreConsumed() || !change.pressed) {
                                            if (dragStarted) {
                                                change.consume()
                                                finishedNormally = true
                                                val rawSlot = rawXToSlotFloat(change.position.x, innerWidth)
                                                val targetTab = dockRawSlotToTab(rawSlot)
                                                val releaseSlot = (rawSlot - 0.5f).coerceIn(0f, 4f)
                                                fingerDragSlot = releaseSlot
                                                pendingReleaseFromSlot = releaseSlot
                                                releaseTrigger++
                                                latestOnSelectTab(targetTab)
                                            }
                                            break
                                        }

                                        val delta = change.positionChange()
                                        if (!dragStarted) {
                                            totalDx += delta.x
                                            totalDy += delta.y
                                            if (abs(totalDy) > touchSlop && abs(totalDy) > abs(totalDx)) {
                                                break
                                            }
                                            if (abs(totalDx) > touchSlop && abs(totalDx) >= abs(totalDy)) {
                                                dragStarted = true
                                                change.consume()
                                                val rawSlot = rawXToSlotFloat(change.position.x, innerWidth)
                                                val initialPhysical = (rawSlot - 0.5f).coerceIn(0f, 4f)
                                                val initialTab = dockRawSlotToTab(rawSlot)
                                                lastHapticTab = initialTab
                                                dockHoveredTab = initialTab
                                                val token = ++slotAnimToken
                                                activeSpringToken = token
                                                completedSpringToken = token
                                                isSlotSpringing = false
                                                pendingReleaseFromSlot = null
                                                fingerDragSlot = initialPhysical
                                                isFingerDragging = true
                                            }
                                        } else {
                                            change.consume()
                                            val rawSlot = rawXToSlotFloat(change.position.x, innerWidth)
                                            val physicalSlot = (rawSlot - 0.5f).coerceIn(0f, 4f)
                                            val hoveredTab = dockRawSlotToTab(rawSlot)
                                            if (hoveredTab != lastHapticTab) {
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                lastHapticTab = hoveredTab
                                                dockHoveredTab = hoveredTab
                                            }
                                            fingerDragSlot = physicalSlot
                                        }
                                    }
                                } finally {
                                    if (dragStarted && !finishedNormally) {
                                        pendingReleaseFromSlot = fingerDragSlot
                                        releaseTrigger++
                                    }
                                    isFingerDragging = false
                                    isDockPressed = false
                                    dockHoveredTab = -1
                                }
                            }
                        }
                ) {
                    // 单实例连续悬浮液态透镜胶囊：仅在 graphicsLayer Lambda 内读取 pagerOffsetProvider()，确保 Pager 滑动 0 次重组
                    Box(
                        modifier = Modifier
                            .layout { measurable, constraints ->
                                val slotWidth = (constraints.maxWidth / 5f).roundToInt().coerceAtLeast(1)
                                val vPad = 5.dp.roundToPx()
                                val lensHeight = (constraints.maxHeight - vPad * 2).coerceAtLeast(1)
                                val placeable = measurable.measure(
                                    Constraints.fixed(width = slotWidth, height = lensHeight)
                                )
                                layout(placeable.width, placeable.height) {
                                    placeable.placeRelative(0, vPad)
                                }
                            }
                            .graphicsLayer {
                                val slotStepPx = size.width
                                val rawPage = pagerOffsetProvider().coerceIn(0f, 3f)
                                val pendingRelease = pendingReleaseFromSlot
                                val physicalSlot = when {
                                    isFingerDragging -> fingerDragSlot.coerceIn(0f, 4f)
                                    pendingRelease != null -> pendingRelease.coerceIn(0f, 4f)
                                    isSlotSpringing && !isPagerDragging -> dockSlotAnim.value.coerceIn(0f, 4f)
                                    else -> pageOffsetToPhysicalSlot(rawPage)
                                }
                                val distFromCenter = abs(physicalSlot - 2f)
                                val passWeight = (1f - distFromCenter).coerceIn(0f, 1f)
                                val smoothPass = passWeight * passWeight * (3f - 2f * passWeight)
                                val lift = if (reducedMotion) 0f else dockLiftAnim.value
                                val dirSign = if (isRtl) -1f else 1f

                                translationX = physicalSlot * slotStepPx * dirSign
                                scaleX = if (reducedMotion) {
                                    1f
                                } else {
                                    (1f - 0.24f * smoothPass) * (1f + 0.08f * lift)
                                }
                                scaleY = if (reducedMotion) {
                                    1f
                                } else {
                                    (1f - 0.16f * smoothPass) * (1f + 0.08f * lift)
                                }
                                alpha = if (reducedMotion) {
                                    1f - 0.45f * smoothPass
                                } else {
                                    1f - 0.34f * smoothPass
                                }
                            }
                            .drawWithCache {
                                val cornerRadius = CornerRadius(22.dp.toPx())
                                val strokeWidth = 0.85.dp.toPx()
                                val halfStroke = strokeWidth * 0.5f
                                val liftStrokeWidth = 1.15.dp.toPx()
                                val halfLiftStroke = liftStrokeWidth * 0.5f
                                val innerRadius = CornerRadius((cornerRadius.x - halfStroke).coerceAtLeast(0f))
                                val liftInnerRadius = CornerRadius((cornerRadius.x - halfLiftStroke).coerceAtLeast(0f))

                                val specularBrush = Brush.verticalGradient(
                                    0.0f to glass.cardSpecularTop.copy(alpha = if (glass.isDark) 0.22f else 0.68f),
                                    0.55f to Color.Transparent
                                )
                                val restingRimBrush = Brush.linearGradient(
                                    0.0f to glass.rimTopStart.copy(alpha = 0.78f),
                                    0.55f to glass.rimMid,
                                    1.0f to Color.Transparent
                                )
                                val chromaticRimBrush = Brush.linearGradient(colors = glass.chromaticRimColors)
                                val lensLiftWash = if (glass.isDark) {
                                    Color.White.copy(alpha = 0.08f)
                                } else {
                                    Color.White.copy(alpha = 0.34f)
                                }

                                onDrawBehind {
                                    drawRoundRect(color = glass.dockPillActiveFill, cornerRadius = cornerRadius)
                                    val lift = if (reducedMotion) 0f else dockLiftAnim.value
                                    if (lift > 0.01f) {
                                        drawRoundRect(
                                            color = lensLiftWash,
                                            cornerRadius = cornerRadius,
                                            alpha = lift
                                        )
                                    }
                                    drawRoundRect(brush = specularBrush, cornerRadius = cornerRadius)
                                    if (size.width > strokeWidth && size.height > strokeWidth) {
                                        val restAlpha = (1f - lift * 0.85f).coerceIn(0f, 1f)
                                        if (restAlpha > 0.01f) {
                                            drawRoundRect(
                                                brush = restingRimBrush,
                                                topLeft = Offset(halfStroke, halfStroke),
                                                size = Size(size.width - strokeWidth, size.height - strokeWidth),
                                                cornerRadius = innerRadius,
                                                alpha = restAlpha,
                                                style = Stroke(width = strokeWidth)
                                            )
                                        }
                                    }
                                    if (lift > 0.01f && size.width > liftStrokeWidth && size.height > liftStrokeWidth) {
                                        drawRoundRect(
                                            brush = chromaticRimBrush,
                                            topLeft = Offset(halfLiftStroke, halfLiftStroke),
                                            size = Size(size.width - liftStrokeWidth, size.height - liftStrokeWidth),
                                            cornerRadius = liftInnerRadius,
                                            alpha = lift,
                                            style = Stroke(width = liftStrokeWidth)
                                        )
                                    }
                                }
                            }
                    )

                    Row(
                        modifier = Modifier.fillMaxSize(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val effectiveSelectedTab = if (dockHoveredTab in 0..3) dockHoveredTab else selectedTab
                        bottomTabs.take(2).forEach { tab ->
                            YubraeNavTabItem(
                                tab = tab,
                                selected = effectiveSelectedTab == tab.index,
                                pendingCount = if (tab.index == 0) pendingCount else 0,
                                showDotBadge = false,
                                onClick = { onSelectTab(tab.index) },
                                modifier = Modifier.weight(1f)
                            )
                        }

                        // 中央棱镜 + 记账按钮（单击手动记账，长按直达 AI 速记）
                        Box(
                            modifier = Modifier.weight(1f),
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(width = 50.dp, height = 42.dp)
                                    .liquidGlassPress(
                                        maxScale = 1.07f,
                                        enableGlow = true,
                                        enableStretch = true
                                    )
                                    .clip(CircleShape)
                                    .drawWithCache {
                                        val fabBgBrush = Brush.linearGradient(colors = glass.fabGradient)
                                        val topHighlightBrush = Brush.verticalGradient(
                                            0.0f to Color.White.copy(alpha = 0.34f),
                                            0.52f to Color.Transparent
                                        )
                                        val rimBrush = Brush.linearGradient(colors = glass.chromaticRimColors)
                                        val strokeWidth = 0.95.dp.toPx()
                                        val halfStroke = strokeWidth * 0.5f
                                        val innerRadius = CornerRadius((size.minDimension * 0.5f - halfStroke).coerceAtLeast(0f))
                                        onDrawWithContent {
                                            drawRect(brush = fabBgBrush)
                                            drawContent()
                                            drawRoundRect(
                                                brush = topHighlightBrush,
                                                cornerRadius = CornerRadius(size.minDimension * 0.5f)
                                            )
                                            if (size.width > strokeWidth && size.height > strokeWidth) {
                                                drawRoundRect(
                                                    brush = rimBrush,
                                                    topLeft = Offset(halfStroke, halfStroke),
                                                    size = Size(size.width - strokeWidth, size.height - strokeWidth),
                                                    cornerRadius = innerRadius,
                                                    style = Stroke(width = strokeWidth)
                                                )
                                            }
                                        }
                                    }
                                    .combinedClickable(
                                        onClick = onQuickRecord,
                                        onClickLabel = "手动记一笔",
                                        onLongClick = {
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            onSmartInput()
                                        },
                                        onLongClickLabel = "AI速记"
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Add,
                                    contentDescription = "记一笔",
                                    tint = Color.White,
                                    modifier = Modifier.size(23.dp)
                                )
                            }
                        }

                        bottomTabs.drop(2).forEach { tab ->
                            YubraeNavTabItem(
                                tab = tab,
                                selected = effectiveSelectedTab == tab.index,
                                pendingCount = 0,
                                showDotBadge = tab.index == 3 && hasUpdateBadge,
                                onClick = { onSelectTab(tab.index) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }
        return
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceContainerLowest
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
        ) {
            HorizontalDivider(
                thickness = 0.5.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                bottomTabs.take(2).forEach { tab ->
                    YubraeNavTabItem(
                        tab = tab,
                        selected = selectedTab == tab.index,
                        pendingCount = if (tab.index == 0) pendingCount else 0,
                        showDotBadge = false,
                        onClick = { onSelectTab(tab.index) },
                        modifier = Modifier.weight(1f)
                    )
                }

                // 中央手动 + 记账按钮（单击手动记账，长按可选直达 AI 速记）
                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary)
                            .combinedClickable(
                                onClick = onQuickRecord,
                                onClickLabel = "手动记一笔",
                                onLongClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    onSmartInput()
                                },
                                onLongClickLabel = "AI速记"
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = "记一笔",
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(23.dp)
                        )
                    }
                }

                bottomTabs.drop(2).forEach { tab ->
                    YubraeNavTabItem(
                        tab = tab,
                        selected = selectedTab == tab.index,
                        pendingCount = 0,
                        showDotBadge = tab.index == 3 && hasUpdateBadge,
                        onClick = { onSelectTab(tab.index) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@Composable
private fun YubraeNavTabItem(
    tab: BottomTabItem,
    selected: Boolean,
    pendingCount: Int,
    showDotBadge: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val semantic = KairoTheme.semantic
    val glass = semantic.glass
    val tint by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        animationSpec = tween(durationMillis = 140, easing = FastOutSlowInEasing),
        label = "nav_tab_tint"
    )

    if (semantic.isLiquidGlass && glass != null) {
        val interactionSource = remember { MutableInteractionSource() }
        Box(
            modifier = modifier
                .fillMaxHeight()
                .padding(vertical = 5.dp, horizontal = 2.dp)
                .clip(RoundedCornerShape(22.dp))
                .clickable(
                    interactionSource = interactionSource,
                    indication = null,
                    onClick = onClick
                ),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                YubraeNavTabIcon(
                    tab = tab,
                    tint = tint,
                    pendingCount = pendingCount,
                    showDotBadge = showDotBadge
                )
                Spacer(modifier = Modifier.height(1.dp))
                Text(
                    text = tab.label,
                    color = tint,
                    fontSize = 10.5.sp,
                    lineHeight = 13.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1
                )
            }
        }
        return
    }

    val pillProgressState = animateFloatAsState(
        targetValue = if (selected) 1f else 0f,
        animationSpec = tween(durationMillis = 140, easing = FastOutSlowInEasing),
        label = "nav_tab_pill"
    )

    val primaryContainer = MaterialTheme.colorScheme.primaryContainer
    val pillColor = remember(primaryContainer) { primaryContainer.copy(alpha = 0.65f) }

    Column(
        modifier = modifier
            .fillMaxHeight()
            .clip(NavTabItemShape)
            .clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .width(48.dp)
                .height(28.dp),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .graphicsLayer {
                        val progress = pillProgressState.value
                        alpha = progress
                        scaleX = 0.65f + 0.35f * progress
                        scaleY = 0.8f + 0.2f * progress
                    }
                    .clip(NavTabPillShape)
                    .background(pillColor)
            )
            YubraeNavTabIcon(
                tab = tab,
                tint = tint,
                pendingCount = pendingCount,
                showDotBadge = showDotBadge
            )
        }
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = tab.label,
            color = tint,
            fontSize = 10.5.sp,
            lineHeight = 13.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1
        )
    }
}

@Composable
private fun YubraeNavTabIcon(
    tab: BottomTabItem,
    tint: Color,
    pendingCount: Int,
    showDotBadge: Boolean
) {
    Box(
        modifier = Modifier.size(24.dp),
        contentAlignment = Alignment.Center
    ) {
        if (tab.index == 0 && pendingCount > 0) {
            BadgedBox(
                badge = {
                    Badge(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ) {
                        Text(
                            text = if (pendingCount > 99) "99+" else pendingCount.toString(),
                            fontSize = 9.sp,
                            lineHeight = 10.sp
                        )
                    }
                }
            ) {
                Icon(
                    imageVector = tab.icon,
                    contentDescription = tab.label,
                    tint = tint,
                    modifier = Modifier.size(21.dp)
                )
            }
        } else if (showDotBadge) {
            BadgedBox(
                badge = {
                    Badge(containerColor = MaterialTheme.colorScheme.error)
                }
            ) {
                Icon(
                    imageVector = tab.icon,
                    contentDescription = tab.label,
                    tint = tint,
                    modifier = Modifier.size(21.dp)
                )
            }
        } else {
            Icon(
                imageVector = tab.icon,
                contentDescription = tab.label,
                tint = tint,
                modifier = Modifier.size(21.dp)
            )
        }
    }
}
