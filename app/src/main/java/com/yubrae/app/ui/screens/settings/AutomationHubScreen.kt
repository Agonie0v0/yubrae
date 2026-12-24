package com.yubrae.app.ui.screens.settings

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.automirrored.rounded.Rule
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CurrencyExchange
import androidx.compose.material.icons.rounded.EventRepeat
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LocalOffer
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.SmartToy
import androidx.compose.material.icons.rounded.SystemUpdateAlt
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yubrae.app.BuildConfig
import com.yubrae.app.capture.AndroidPermissionHelper
import com.yubrae.app.capture.DeviceRomProfile
import com.yubrae.app.capture.FloatingConfirmService
import com.yubrae.app.core.contract.DevicePermissionReport
import com.yubrae.app.core.model.MoneyAmount
import com.yubrae.app.data.prefs.ThemeMode
import com.yubrae.app.data.prefs.ThemeStyle
import com.yubrae.app.ui.components.CompactHairlineDivider
import com.yubrae.app.ui.components.CompactSwitchRow
import com.yubrae.app.ui.components.CurrencyPickerDialog
import com.yubrae.app.ui.components.GlassAdaptivePill
import com.yubrae.app.ui.components.GlassAdaptiveSurface
import com.yubrae.app.ui.components.LocalPrivacyMasked
import com.yubrae.app.ui.components.QuickCurrencySelectorRow
import com.yubrae.app.ui.components.TopStatusBarScrim
import com.yubrae.app.ui.components.YimuCard
import com.yubrae.app.ui.components.YubraeBrandMark
import com.yubrae.app.ui.components.YubraeDialog
import com.yubrae.app.ui.components.kairoFilterChipBorder
import com.yubrae.app.ui.components.kairoFilterChipColors
import com.yubrae.app.ui.components.kairoOutlinedTextFieldColors
import com.yubrae.app.ui.components.rememberLiquidGlassTopAppBarScrollBehavior
import com.yubrae.app.ui.security.BiometricLockHelper
import com.yubrae.app.ui.theme.KairoTheme
import com.yubrae.app.ui.theme.KairoThemePreset
import com.yubrae.app.ui.theme.KairoThemePresets
import com.yubrae.app.ui.theme.LiquidGlassSegmentedControl
import com.yubrae.app.ui.theme.liquidGlassPress
import com.yubrae.app.ui.theme.liquidGlassTopAppBarColors
import com.yubrae.app.ui.theme.liquidGlassWithin
import com.yubrae.app.ui.theme.tabular
import com.yubrae.app.ui.viewmodel.KairoMainViewModel
import com.yubrae.app.update.AppUpdateManager
import com.yubrae.app.update.UpdateUiState
import java.time.Instant
import java.time.ZoneId
import kotlin.math.roundToInt

object SettingsRoutes {
    const val HUB = "settings_hub"
    const val AUTO_CAPTURE = "settings_auto_capture"
    const val APPEARANCE = "settings_appearance"
    const val LOGS = "settings_logs"
    const val RULES = "settings_rules"
    const val LLM = "settings_llm"
    const val RATES = "settings_rates"
    const val RECURRING = "settings_recurring"
    const val IMPORT_BACKUP = "settings_import_backup"
    const val CATEGORIES = "settings_categories"
    const val TAGS = "settings_tags"
    const val REIMBURSE = "settings_reimburse"
    const val DEBTS = "settings_debts"
}

/**
 * 兼容旧入口调用的适配器，直接委托至重构后的 [MineHubScreen]。
 */
@Composable
fun AutomationHubScreen(
    viewModel: KairoMainViewModel,
    onNavigate: (String) -> Unit,
    onOpenLedgerManager: () -> Unit = {},
    contentPadding: PaddingValues = PaddingValues(0.dp)
) {
    MineHubScreen(
        viewModel = viewModel,
        onNavigate = onNavigate,
        onOpenLedgerManager = onOpenLedgerManager,
        onTogglePrivacy = {
            viewModel.updateSettings { it.copy(privacyMaskEnabled = !it.privacyMaskEnabled) }
        },
        contentPadding = contentPadding
    )
}

/**
 * 第 4 Tab「我的」中心：品牌头卡 + 真实数据统计条 + 3 栏快捷宫格 + 平衡双组设置卡片。
 */
@Composable
fun MineHubScreen(
    viewModel: KairoMainViewModel,
    onNavigate: (String) -> Unit,
    onOpenLedgerManager: () -> Unit = {},
    onTogglePrivacy: () -> Unit = {
        viewModel.updateSettings { it.copy(privacyMaskEnabled = !it.privacyMaskEnabled) }
    },
    listState: LazyListState = rememberLazyListState(),
    contentPadding: PaddingValues = PaddingValues(0.dp)
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val report by viewModel.permissionReport.collectAsStateWithLifecycle()
    val logs by viewModel.captureLogs.collectAsStateWithLifecycle()
    val rules by viewModel.parseRules.collectAsStateWithLifecycle()
    val cloudRuleStatus by viewModel.cloudRuleStatus.collectAsStateWithLifecycle()
    val recurringRules by viewModel.recurringRules.collectAsStateWithLifecycle()
    val subscriptionOverview by viewModel.subscriptionOverview.collectAsStateWithLifecycle()
    val privacyMasked = LocalPrivacyMasked.current
    val transactions by viewModel.allTransactions.collectAsStateWithLifecycle()
    val ledgers by viewModel.ledgers.collectAsStateWithLifecycle()
    val categories by viewModel.categories.collectAsStateWithLifecycle()
    val tags by viewModel.tags.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        viewModel.ensurePermissionsLoaded()
    }

    val zone = remember { ZoneId.systemDefault() }
    val recordingDays = remember(transactions, zone) {
        transactions.asSequence()
            .map { Instant.ofEpochMilli(it.timestamp).atZone(zone).toLocalDate() }
            .distinct()
            .count()
    }
    val totalTransactionCount = transactions.size
    val activeLedgerCount = remember(ledgers) {
        ledgers.count { !it.archived }
    }

    val autoCaptureEnabled = settings.notificationCaptureEnabled ||
        settings.smsCaptureEnabled ||
        settings.accessibilityCaptureEnabled ||
        settings.autoAccountingBridgeEnabled

    val hasAvailableUpdate by viewModel.hasAvailableUpdate.collectAsStateWithLifecycle()
    val updateState by viewModel.updateState.collectAsStateWithLifecycle()

    val (readyCount, requiredCount) = remember(report, settings) {
        if (report == null) {
            null to 0
        } else {
            val r = report!!
            val checks = buildList {
                if (settings.notificationCaptureEnabled) add(r.notificationListenerEnabled)
                if (settings.accessibilityCaptureEnabled) {
                    add(r.accessibilityServiceEnabled && r.accessibilityServiceRunning)
                }
                if (settings.smsCaptureEnabled) add(r.smsPermissionGranted)
                if (settings.floatingConfirmEnabled) add(r.overlayPermissionGranted)
                add(r.ignoringBatteryOptimizations)
            }
            checks.count { it } to checks.size
        }
    }

    val styleLabel = if (settings.dynamicColor) {
        "动态取色"
    } else {
        KairoThemePresets.find(settings.themeStyle).nameZh
    }

    val showStatusBarScrim by remember(listState) {
        derivedStateOf {
            listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 40
        }
    }

    val isGlass = KairoTheme.semantic.isLiquidGlass

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                bottom = contentPadding.calculateBottomPadding() + if (isGlass) 36.dp else 28.dp
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 品牌抬头 + 真实记账统计条
            item(key = "mine_brand_hero") {
                MineBrandHeaderCard(
                    privacyMasked = settings.privacyMaskEnabled,
                    autoCaptureEnabled = autoCaptureEnabled,
                    readyCount = readyCount,
                    requiredCount = requiredCount,
                    recordingDays = recordingDays,
                    totalTransactions = totalTransactionCount,
                    ledgerCount = activeLedgerCount,
                    topInsetPadding = contentPadding.calculateTopPadding(),
                    onTogglePrivacy = onTogglePrivacy,
                    onOpenAutoCapture = { onNavigate(SettingsRoutes.AUTO_CAPTURE) }
                )
            }

            // 3 栏快捷工具宫格：账本 · 分类 · 标签
            item(key = "mine_finance_card") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    QuickToolCard(
                        icon = Icons.AutoMirrored.Rounded.MenuBook,
                        label = "账本",
                        countText = "$activeLedgerCount 个",
                        accentColor = Color(0xFF2AA876),
                        onClick = onOpenLedgerManager,
                        modifier = Modifier.weight(1f)
                    )
                    QuickToolCard(
                        icon = Icons.Rounded.Category,
                        label = "分类",
                        countText = "${categories.size} 项",
                        accentColor = Color(0xFF0284C7),
                        onClick = { onNavigate(SettingsRoutes.CATEGORIES) },
                        modifier = Modifier.weight(1f)
                    )
                    QuickToolCard(
                        icon = Icons.Rounded.LocalOffer,
                        label = "标签",
                        countText = "${tags.size} 个",
                        accentColor = Color(0xFF0D9488),
                        onClick = { onNavigate(SettingsRoutes.TAGS) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // 第一组（4 项）：自动记账与引擎
            item(key = "mine_automation_card") {
                Box(modifier = Modifier.padding(horizontal = 12.dp)) {
                    YimuCard(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest) {
                        Column(modifier = Modifier.padding(vertical = 6.dp)) {
                            Text(
                                text = "自动记账与引擎",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 4.dp)
                            )
                            HubNavRow(
                                icon = Icons.Rounded.Security,
                                title = "自动记账与权限",
                                subtitle = "通知监听、无障碍、短信、悬浮窗与外部协议",
                                statusText = when {
                                    !autoCaptureEnabled -> "已关闭"
                                    readyCount != null && requiredCount > 0 -> "$readyCount/$requiredCount"
                                    else -> null
                                },
                                onClick = { onNavigate(SettingsRoutes.AUTO_CAPTURE) }
                            )
                            CompactHairlineDivider(startIndent = 58.dp)
                            HubNavRow(
                                icon = Icons.AutoMirrored.Rounded.ReceiptLong,
                                title = "捕获日志",
                                subtitle = "自动捕获报文回溯与指纹沉淀",
                                statusText = "${logs.size} 条",
                                onClick = { onNavigate(SettingsRoutes.LOGS) }
                            )
                            CompactHairlineDivider(startIndent = 58.dp)
                            val enabledRuleTotal = remember(
                                rules,
                                settings.jsRulesEnabled,
                                cloudRuleStatus.totalCount
                            ) {
                                rules.count { it.enabled } +
                                    if (settings.jsRulesEnabled) cloudRuleStatus.totalCount else 0
                            }
                            HubNavRow(
                                icon = Icons.AutoMirrored.Rounded.Rule,
                                title = "指纹与规则",
                                subtitle = "云端规则库、文本沙盒、账户指纹与正则",
                                statusText = "$enabledRuleTotal 条",
                                onClick = { onNavigate(SettingsRoutes.RULES) }
                            )
                            CompactHairlineDivider(startIndent = 58.dp)
                            HubNavRow(
                                icon = Icons.Rounded.SmartToy,
                                title = "AI 大模型",
                                subtitle = "智能兜底解析与小票图像识别",
                                statusText = if (settings.llmEnabled) settings.llmModel.ifBlank { "已启用" } else "未启用",
                                onClick = { onNavigate(SettingsRoutes.LLM) }
                            )
                        }
                    }
                }
            }

            // 第二组（4 项）：数据与偏好
            item(key = "mine_preferences_card") {
                Box(modifier = Modifier.padding(horizontal = 12.dp)) {
                    YimuCard(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest) {
                        Column(modifier = Modifier.padding(vertical = 6.dp)) {
                            Text(
                                text = "数据与偏好",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 4.dp)
                            )
                            val subscriptionSubtitle = if (subscriptionOverview.monthlyExpenseBaseMicros > 0L) {
                                val monthlyText = if (privacyMasked) {
                                    "****"
                                } else {
                                    MoneyAmount.format(
                                        subscriptionOverview.monthlyExpenseBaseMicros,
                                        subscriptionOverview.baseCurrency
                                    )
                                }
                                "月均 $monthlyText · 续费预警与试用追踪"
                            } else {
                                "续费预警、试用追踪与定期自动入账"
                            }
                            val subscriptionStatus = when {
                                subscriptionOverview.warningCount > 0 -> "${subscriptionOverview.warningCount} 项待续费"
                                else -> "${recurringRules.count { it.enabled }} 条在订"
                            }
                            HubNavRow(
                                icon = Icons.Rounded.EventRepeat,
                                title = "订阅与周期账单",
                                subtitle = subscriptionSubtitle,
                                statusText = subscriptionStatus,
                                highlightStatus = subscriptionOverview.warningCount > 0,
                                onClick = { onNavigate(SettingsRoutes.RECURRING) }
                            )
                            CompactHairlineDivider(startIndent = 58.dp)
                            HubNavRow(
                                icon = Icons.Rounded.CurrencyExchange,
                                title = "汇率中心",
                                subtitle = "实时多币种换算与参考汇率",
                                statusText = settings.baseCurrency,
                                onClick = { onNavigate(SettingsRoutes.RATES) }
                            )
                            CompactHairlineDivider(startIndent = 58.dp)
                            HubNavRow(
                                icon = Icons.Rounded.Backup,
                                title = "导入与备份",
                                subtitle = "多格式账单导入、WebDAV 云同步与本地 .klbk",
                                statusText = if (settings.autoBackupEnabled) "自动备份" else "本地/云端",
                                onClick = { onNavigate(SettingsRoutes.IMPORT_BACKUP) }
                            )
                            CompactHairlineDivider(startIndent = 58.dp)
                            HubNavRow(
                                icon = Icons.Rounded.Palette,
                                title = "外观与隐私",
                                subtitle = "主题配色、隐私隐藏、生物锁与应用信息",
                                statusText = styleLabel,
                                onClick = { onNavigate(SettingsRoutes.APPEARANCE) }
                            )
                            CompactHairlineDivider(startIndent = 58.dp)
                            val updateStatusBadge = when {
                                hasAvailableUpdate -> {
                                    val ver = when (val st = updateState) {
                                        is UpdateUiState.Available -> "v${st.info.versionName}"
                                        is UpdateUiState.ReadyToInstall -> "待安装"
                                        else -> "有新版"
                                    }
                                    "发现新版 $ver"
                                }
                                else -> "v${BuildConfig.VERSION_NAME}"
                            }
                            HubNavRow(
                                icon = Icons.Rounded.SystemUpdateAlt,
                                title = "检查版本更新",
                                subtitle = "从 GitHub Releases 检查并下载安装新版本",
                                statusText = updateStatusBadge,
                                highlightStatus = hasAvailableUpdate,
                                onClick = {
                                    if (hasAvailableUpdate) {
                                        viewModel.openUpdateDialog(triggerCheckIfIdle = false)
                                    } else {
                                        viewModel.checkForUpdates(manual = true)
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }

        TopStatusBarScrim(
            visible = showStatusBarScrim,
            modifier = Modifier.align(Alignment.TopCenter)
        )
    }
}

@Composable
private fun MineBrandHeaderCard(
    privacyMasked: Boolean,
    autoCaptureEnabled: Boolean,
    readyCount: Int?,
    requiredCount: Int,
    recordingDays: Int,
    totalTransactions: Int,
    ledgerCount: Int,
    topInsetPadding: androidx.compose.ui.unit.Dp,
    onTogglePrivacy: () -> Unit,
    onOpenAutoCapture: () -> Unit
) {
    val semantic = KairoTheme.semantic
    val topModifier = if (topInsetPadding > 0.dp) {
        Modifier.padding(top = topInsetPadding + 6.dp)
    } else {
        Modifier
            .statusBarsPadding()
            .padding(top = 6.dp)
    }

    val allReady = autoCaptureEnabled && readyCount != null && requiredCount > 0 && readyCount == requiredCount
    val pillBg = when {
        !autoCaptureEnabled -> semantic.heroPillBg
        allReady -> semantic.incomeContainer.copy(alpha = 0.86f)
        readyCount != null -> semantic.warningContainer.copy(alpha = 0.86f)
        else -> semantic.heroPillBg
    }
    val pillFg = when {
        !autoCaptureEnabled -> semantic.heroOnSurface.copy(alpha = 0.78f)
        allReady -> semantic.income
        readyCount != null -> semantic.warning
        else -> MaterialTheme.colorScheme.primary
    }
    val pillLabel = when {
        !autoCaptureEnabled -> "自动记账 已关"
        allReady -> "自动记账 $readyCount/$requiredCount"
        readyCount != null && requiredCount > 0 -> "自动记账 $readyCount/$requiredCount"
        else -> "自动记账"
    }

    val glass = semantic.glass
    val heroShape = RoundedCornerShape(bottomStart = 20.dp, bottomEnd = 20.dp)
    val glassHeroOverlayModifier = if (glass != null) {
        val sheenAlphaTop = if (glass.isDark) 0.14f else 0.28f
        val sheenAlphaBottom = if (glass.isDark) 0.10f else 0.22f
        Modifier
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        glass.cardSpecularTop.copy(alpha = sheenAlphaTop),
                        Color.Transparent,
                        glass.cardSpecularBottom.copy(alpha = sheenAlphaBottom)
                    ),
                    start = Offset.Zero,
                    end = Offset(900f, 520f)
                )
            )
            .border(
                width = 0.85.dp,
                brush = Brush.linearGradient(
                    colors = listOf(
                        glass.rimTopStart.copy(alpha = 0.55f),
                        glass.rimMid.copy(alpha = 0.45f),
                        glass.rimBottomEnd.copy(alpha = 0.85f)
                    )
                ),
                shape = heroShape
            )
    } else {
        Modifier
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        // 全宽柔和渐变顶栏：右上角轻量状态与隐私开关，中央水平居中展示品牌徽标与「余白」
        Surface(
            shape = heroShape,
            color = Color.Transparent,
            contentColor = semantic.heroOnSurface,
            modifier = Modifier.fillMaxWidth()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Brush.linearGradient(colors = semantic.heroGradient))
                    .then(glassHeroOverlayModifier)
                    .then(topModifier)
                    .padding(start = 14.dp, end = 14.dp, bottom = 18.dp)
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        GlassAdaptivePill(
                            selected = autoCaptureEnabled && allReady,
                            accentTint = when {
                                !autoCaptureEnabled -> null
                                allReady -> semantic.income
                                else -> semantic.warning
                            },
                            modifier = Modifier.height(30.dp),
                            fallbackColor = pillBg,
                            onClick = onOpenAutoCapture
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = if (allReady) Icons.Rounded.CheckCircle else Icons.Rounded.AutoAwesome,
                                    contentDescription = null,
                                    tint = pillFg,
                                    modifier = Modifier.size(12.dp)
                                )
                                Text(
                                    text = pillLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = pillFg,
                                    maxLines = 1
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        GlassAdaptivePill(
                            fallbackColor = semantic.heroPillBg,
                            modifier = Modifier.size(30.dp),
                            onClick = onTogglePrivacy
                        ) {
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = if (privacyMasked) {
                                        Icons.Rounded.VisibilityOff
                                    } else {
                                        Icons.Rounded.Visibility
                                    },
                                    contentDescription = if (privacyMasked) "关闭隐私遮罩" else "开启隐私遮罩",
                                    tint = semantic.heroOnSurface.copy(alpha = 0.78f),
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))

                    YubraeBrandMark(size = 56.dp)

                    Spacer(modifier = Modifier.height(8.dp))

                    Text(
                        text = "余白",
                        style = MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp),
                        fontWeight = FontWeight.Bold,
                        color = semantic.heroOnSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        Box(modifier = Modifier.padding(horizontal = 12.dp)) {
            YimuCard(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    BrandStatMetricCell(
                        value = recordingDays.toString(),
                        label = "记账天数",
                        modifier = Modifier.weight(1f)
                    )
                    VerticalDivider(
                        modifier = Modifier.height(24.dp),
                        thickness = 0.5.dp,
                        color = glass?.hairline ?: MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                    )
                    BrandStatMetricCell(
                        value = totalTransactions.toString(),
                        label = "累计笔数",
                        modifier = Modifier.weight(1f)
                    )
                    VerticalDivider(
                        modifier = Modifier.height(24.dp),
                        thickness = 0.5.dp,
                        color = glass?.hairline ?: MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                    )
                    BrandStatMetricCell(
                        value = ledgerCount.toString(),
                        label = "账本数",
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@Composable
private fun BrandStatMetricCell(
    value: String,
    label: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium.tabular(),
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1
        )
    }
}

@Composable
private fun QuickToolCard(
    icon: ImageVector,
    label: String,
    countText: String,
    accentColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isGlass = KairoTheme.semantic.isLiquidGlass
    YimuCard(
        cornerRadius = 14.dp,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        onClick = onClick,
        modifier = modifier.liquidGlassPress(maxScale = 1.035f)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            val iconBox: @Composable () -> Unit = {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = label,
                        tint = accentColor,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            if (isGlass) {
                Surface(
                    shape = CircleShape,
                    color = Color.Transparent,
                    contentColor = accentColor,
                    modifier = Modifier
                        .size(40.dp)
                        .liquidGlassWithin(
                            shape = CircleShape,
                            active = true,
                            accentTint = accentColor
                        ),
                    content = iconBox
                )
            } else {
                GlassAdaptiveSurface(
                    shape = CircleShape,
                    tintColor = accentColor.copy(alpha = 0.18f),
                    fallbackColor = accentColor.copy(alpha = 0.13f),
                    modifier = Modifier.size(40.dp),
                    content = iconBox
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = countText,
                style = MaterialTheme.typography.labelSmall.tabular(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * 独立二级页：自动记账与权限中心。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AutoCaptureSettingsScreen(
    viewModel: KairoMainViewModel,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val report by viewModel.permissionReport.collectAsStateWithLifecycle()
    val isBusy by viewModel.isBusy.collectAsStateWithLifecycle()

    var showRomGuide by remember { mutableStateOf(false) }

    val activeRomFamily = remember(report?.romFamilyName) {
        DeviceRomProfile.byFamilyName(report?.romFamilyName ?: "AOSP")
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshPermissions()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val smsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        viewModel.refreshPermissions()
    }

    val postNotifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        viewModel.refreshPermissions()
    }

    val topBarScrollBehavior = rememberLiquidGlassTopAppBarScrollBehavior()
    val isLiquidGlass = KairoTheme.semantic.isLiquidGlass
    Scaffold(
        modifier = if (topBarScrollBehavior != null) {
            Modifier.nestedScroll(topBarScrollBehavior.nestedScrollConnection)
        } else {
            Modifier
        },
        containerColor = KairoTheme.screenContainerColor,
        contentColor = MaterialTheme.colorScheme.onBackground,
        topBar = {
            TopAppBar(
                title = { Text("自动记账与权限") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回")
                    }
                },
                colors = liquidGlassTopAppBarColors(),
                scrollBehavior = topBarScrollBehavior
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                top = innerPadding.calculateTopPadding() + 6.dp,
                bottom = innerPadding.calculateBottomPadding() + 28.dp,
                start = 12.dp,
                end = 12.dp
            ),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // 权限体检与分环境授权
            item(key = "permission_health") {
                PermissionHealthCard(
                    report = report,
                    isBusy = isBusy,
                    onOpenRomGuide = { showRomGuide = true },
                    onOpenOemBackgroundSettings = {
                        if (!DeviceRomProfile.openOemBackgroundSettings(context, activeRomFamily)) {
                            viewModel.showMessage("无法打开系统后台设置，请手动前往应用信息页设置")
                        }
                    },
                    onOpenAppDetails = {
                        if (!DeviceRomProfile.openAppDetails(context)) {
                            viewModel.showMessage("无法打开应用详情页，请前往系统设置手动查找「余白」")
                        }
                    },
                    onRefresh = {
                        AndroidPermissionHelper.invalidateRootProbeCache()
                        viewModel.refreshPermissions()
                    },
                    onRootGrant = { viewModel.tryRootGrantPermissions() },
                    onOpenNotificationListener = {
                        if (!safeStartActivity(context, Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))) {
                            viewModel.showMessage("无法打开通知使用权设置，请在系统设置中搜索「通知使用权」手动开启")
                        }
                    },
                    onOpenAccessibility = {
                        val isStale = report?.let { it.accessibilityServiceEnabled && !it.accessibilityServiceRunning } == true
                        if (!safeStartActivity(context, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))) {
                            viewModel.showMessage("无法打开无障碍设置，请在系统设置中搜索「无障碍」手动开启")
                        } else if (isStale) {
                            viewModel.showMessage("检测到无障碍开关已开但后台未运行，请尝试关闭后再重新打开「余白」")
                        }
                    },
                    onRequestSms = {
                        runCatching {
                            smsLauncher.launch(
                                arrayOf(
                                    Manifest.permission.RECEIVE_SMS,
                                    Manifest.permission.READ_SMS
                                )
                            )
                        }.onFailure {
                            viewModel.showMessage("无法发起短信权限请求，请在系统应用权限设置中手动开启")
                        }
                    },
                    onOpenOverlay = {
                        val opened = safeStartActivity(
                            context,
                            Intent(
                                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                Uri.parse("package:${context.packageName}")
                            )
                        ) || safeStartActivity(
                            context,
                            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION)
                        )
                        if (!opened) {
                            viewModel.showMessage("无法打开悬浮窗权限设置，请在系统应用权限管理中手动开启")
                        }
                    },
                    onRequestPostNotification = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            runCatching {
                                postNotifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }.onFailure {
                                viewModel.showMessage("无法发起通知权限请求，请在系统设置中手动开启通知权限")
                            }
                        } else {
                            val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                                putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                            }
                            val opened = safeStartActivity(context, intent) || DeviceRomProfile.openAppDetails(context)
                            if (!opened) {
                                viewModel.showMessage("无法打开系统通知设置，请在系统应用设置中手动开启通知权限")
                            }
                        }
                    },
                    onOpenBatteryWhitelist = {
                        if (!DeviceRomProfile.openBatteryWhitelist(context, activeRomFamily)) {
                            viewModel.showMessage("无法打开电池优化设置，请在系统设置中手动将「余白」设为无限制")
                        }
                    }
                )
            }

            // 自动记账核心开关
            item(key = "automation_switches") {
                YimuCard(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "自动记账开关",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )

                        CompactSwitchRow(
                            title = "通知监听自动记账",
                            checked = settings.notificationCaptureEnabled,
                            onCheckedChange = { checked ->
                                viewModel.updateSettings { it.copy(notificationCaptureEnabled = checked) }
                            }
                        )
                        CompactHairlineDivider(startIndent = 0.dp)

                        CompactSwitchRow(
                            title = "银行短信解析",
                            checked = settings.smsCaptureEnabled,
                            onCheckedChange = { checked ->
                                viewModel.updateSettings { it.copy(smsCaptureEnabled = checked) }
                            }
                        )
                        CompactHairlineDivider(startIndent = 0.dp)

                        CompactSwitchRow(
                            title = "无障碍屏幕识别",
                            checked = settings.accessibilityCaptureEnabled,
                            onCheckedChange = { checked ->
                                viewModel.updateSettings { it.copy(accessibilityCaptureEnabled = checked) }
                            }
                        )

                        AnimatedVisibility(visible = settings.accessibilityCaptureEnabled) {
                            Column(
                                modifier = Modifier.padding(start = 14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                CompactSwitchRow(
                                    title = "支付成功页识别",
                                    checked = settings.accessibilityPaySuccessEnabled,
                                    onCheckedChange = { checked ->
                                        viewModel.updateSettings { it.copy(accessibilityPaySuccessEnabled = checked) }
                                    }
                                )
                                CompactHairlineDivider(startIndent = 0.dp)
                                CompactSwitchRow(
                                    title = "历史账单页补记",
                                    checked = settings.accessibilityBillDetailEnabled,
                                    onCheckedChange = { checked ->
                                        viewModel.updateSettings { it.copy(accessibilityBillDetailEnabled = checked) }
                                    }
                                )
                                CompactHairlineDivider(startIndent = 0.dp)
                                CompactSwitchRow(
                                    title = "电商与外卖订单识别",
                                    detail = "仅对刚下单的新订单触发提醒；日常查物流与已记账订单自动静默去重不弹窗",
                                    checked = settings.accessibilityOrderDetailEnabled,
                                    onCheckedChange = { checked ->
                                        viewModel.updateSettings { it.copy(accessibilityOrderDetailEnabled = checked) }
                                    }
                                )
                                CompactHairlineDivider(startIndent = 0.dp)
                                CompactSwitchRow(
                                    title = "无障碍页面诊断抓包",
                                    detail = "排查未自动记账时开启，将受监控页面的节点快照写入捕获日志",
                                    checked = settings.accessibilityDiagnosticCaptureEnabled,
                                    onCheckedChange = { checked ->
                                        viewModel.updateSettings { it.copy(accessibilityDiagnosticCaptureEnabled = checked) }
                                    }
                                )
                            }
                        }
                        CompactHairlineDivider(startIndent = 0.dp)

                        CompactSwitchRow(
                            title = "外部记账协议兼容",
                            detail = "支持 yubrae://、autoaccounting://、qianji:// 与显式广播推送",
                            checked = settings.autoAccountingBridgeEnabled,
                            onCheckedChange = { checked ->
                                viewModel.updateSettings { it.copy(autoAccountingBridgeEnabled = checked) }
                            }
                        )

                        AnimatedVisibility(visible = settings.autoAccountingBridgeEnabled) {
                            GlassAdaptiveSurface(
                                shape = RoundedCornerShape(12.dp),
                                fallbackColor = MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = "已兼容 URL Scheme 与广播协议",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = "• yubrae://addbill?money=28.5&type=0&category=餐饮&account=微信零钱&tags=刚需\n" +
                                            "• autoaccounting://addbill?money=35&shopName=星巴克&shopItem=拿铁&tags=咖啡\n" +
                                            "• qianji://publicapi/addbill?type=2&money=1000&accountname=招行&accountname2=信用卡&time=2026-12-03%2012:00:00",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = "Android 8+ 外部广播须显式指定包名：\nam broadcast -a com.yubrae.app.ACTION_ADD_RECORD -p com.yubrae.app --es money 28.5 --es tags \"京东,刚需\"",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                        CompactHairlineDivider(startIndent = 0.dp)

                        CompactSwitchRow(
                            title = "自动记账悬浮窗",
                            checked = settings.floatingConfirmEnabled,
                            onCheckedChange = { checked ->
                                viewModel.updateSettings { it.copy(floatingConfirmEnabled = checked) }
                            }
                        )

                        AnimatedVisibility(visible = settings.floatingConfirmEnabled) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                CompactSwitchRow(
                                    title = "悬浮窗快捷编辑",
                                    checked = settings.floatingRichEditorEnabled,
                                    onCheckedChange = { checked ->
                                        viewModel.updateSettings { it.copy(floatingRichEditorEnabled = checked) }
                                    }
                                )
                                Text(
                                    text = "自动确认倒计时",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    listOf(3 to "3秒", 5 to "5秒", 8 to "8秒", 15 to "15秒", 0 to "不自动").forEach { (sec, label) ->
                                        val isSecSelected = settings.floatingAutoConfirmSeconds == sec
                                        FilterChip(
                                            selected = isSecSelected,
                                            onClick = {
                                                viewModel.updateSettings { it.copy(floatingAutoConfirmSeconds = sec) }
                                            },
                                            label = { Text(label) },
                                            colors = kairoFilterChipColors(),
                                            border = kairoFilterChipBorder(selected = isSecSelected)
                                        )
                                    }
                                }
                                FilledTonalButton(
                                    onClick = {
                                        if (!Settings.canDrawOverlays(context)) {
                                            viewModel.showMessage("请先开启悬浮窗权限后再预览")
                                            safeStartActivity(
                                                context,
                                                Intent(
                                                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                                    Uri.parse("package:${context.packageName}")
                                                )
                                            ) || safeStartActivity(
                                                context,
                                                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION)
                                            )
                                        } else if (!FloatingConfirmService.showPreviewOverlay(context)) {
                                            viewModel.showMessage("预览悬浮窗唤起失败，请检查悬浮窗权限")
                                        }
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("预览自动记账弹窗", fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }

                        CompactHairlineDivider(startIndent = 0.dp)
                        CompactSwitchRow(
                            title = "低置信度待核对",
                            checked = settings.defaultPendingWhenUncertain,
                            onCheckedChange = { checked ->
                                viewModel.updateSettings { it.copy(defaultPendingWhenUncertain = checked) }
                            }
                        )
                    }
                }
            }
        }
    }

    if (showRomGuide) {
        val (guideTitle, guideSteps) = remember(activeRomFamily) {
            DeviceRomProfile.guideForFamily(activeRomFamily)
        }
        YubraeDialog(
            onDismissRequest = { showRomGuide = false },
            title = guideTitle,
            icon = Icons.Rounded.Security,
            confirmButton = {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    TextButton(
                        onClick = {
                            showRomGuide = false
                            if (!DeviceRomProfile.openAppDetails(context)) {
                                viewModel.showMessage("无法打开应用详情页，请前往系统设置手动查找「余白」")
                            }
                        },
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(
                            if (DeviceRomProfile.needsRestrictedSettingsHint()) {
                                "应用信息(解除受限)"
                            } else {
                                "应用信息"
                            }
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            showRomGuide = false
                            if (!DeviceRomProfile.openOemBackgroundSettings(context, activeRomFamily)) {
                                viewModel.showMessage("无法打开系统后台设置，请手动前往应用信息页设置")
                            }
                        },
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("前往后台设置")
                    }
                    Button(
                        onClick = { showRomGuide = false },
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("知道了")
                    }
                }
            }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                guideSteps.forEach { step ->
                    Text(step, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

/**
 * 独立二级页：外观主题与安全隐私。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AppearanceSecurityScreen(
    viewModel: KairoMainViewModel,
    onBack: () -> Unit,
    liveGlassTransparencyPreview: Int? = null,
    onGlassTransparencyPreviewChange: (Int?) -> Unit = {}
) {
    val context = LocalContext.current
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    var showBaseCurrencyPicker by remember { mutableStateOf(false) }
    var pendingCommitTransparency by remember { mutableStateOf<Int?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            onGlassTransparencyPreviewChange(null)
        }
    }

    LaunchedEffect(settings.liquidGlassTransparency, pendingCommitTransparency) {
        val committed = pendingCommitTransparency
        if (committed != null && settings.liquidGlassTransparency == committed) {
            pendingCommitTransparency = null
            onGlassTransparencyPreviewChange(null)
        }
    }

    val topBarScrollBehavior = rememberLiquidGlassTopAppBarScrollBehavior()
    val isLiquidGlass = KairoTheme.semantic.isLiquidGlass

    Scaffold(
        modifier = if (topBarScrollBehavior != null) {
            Modifier.nestedScroll(topBarScrollBehavior.nestedScrollConnection)
        } else {
            Modifier
        },
        containerColor = KairoTheme.screenContainerColor,
        contentColor = MaterialTheme.colorScheme.onBackground,
        topBar = {
            TopAppBar(
                title = { Text("外观与隐私") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回")
                    }
                },
                colors = liquidGlassTopAppBarColors(),
                scrollBehavior = topBarScrollBehavior
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                top = innerPadding.calculateTopPadding() + 6.dp,
                bottom = innerPadding.calculateBottomPadding() + 28.dp,
                start = 12.dp,
                end = 12.dp
            ),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // 卡片 1：界面主题与主币种
            item(key = "theme_and_currency_card") {
                YimuCard(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Rounded.Palette, null, tint = MaterialTheme.colorScheme.primary)
                            Text(
                                text = "外观与币种",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "主题画廊",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (settings.dynamicColor) {
                                Text(
                                    text = "动态取色中",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            KairoThemePresets.all.chunked(2).forEach { rowPresets ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    rowPresets.forEach { preset ->
                                        val isSelected = !settings.dynamicColor &&
                                            preset.id.equals(settings.themeStyle, ignoreCase = true)
                                        ThemePresetGalleryCard(
                                            preset = preset,
                                            selected = isSelected,
                                            onClick = {
                                                if (!preset.id.equals(ThemeStyle.LIQUID_GLASS, ignoreCase = true)) {
                                                    pendingCommitTransparency = null
                                                    onGlassTransparencyPreviewChange(null)
                                                }
                                                viewModel.updateSettings {
                                                    it.copy(themeStyle = preset.id, dynamicColor = false)
                                                }
                                            },
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                    if (rowPresets.size == 1) {
                                        Spacer(modifier = Modifier.weight(1f))
                                    }
                                }
                            }
                        }

                        Text(
                            text = "深浅模式",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        val themeModes = remember {
                            listOf(
                                ThemeMode.SYSTEM to "跟随系统",
                                ThemeMode.LIGHT to "浅色",
                                ThemeMode.DARK to "深色"
                            )
                        }
                        if (KairoTheme.semantic.isLiquidGlass) {
                            val selectedModeIndex = themeModes.indexOfFirst { it.first == settings.themeMode }.coerceAtLeast(0)
                            LiquidGlassSegmentedControl(
                                items = themeModes,
                                selectedIndex = selectedModeIndex,
                                onSelect = { idx ->
                                    val mode = themeModes[idx].first
                                    viewModel.updateSettings { it.copy(themeMode = mode) }
                                },
                                itemLabel = { it.second },
                                accentColor = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.fillMaxWidth()
                            )
                        } else {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                themeModes.forEach { (mode, label) ->
                                    val isModeSelected = settings.themeMode == mode
                                    FilterChip(
                                        selected = isModeSelected,
                                        onClick = { viewModel.updateSettings { it.copy(themeMode = mode) } },
                                        label = { Text(label) },
                                        colors = kairoFilterChipColors(),
                                        border = kairoFilterChipBorder(selected = isModeSelected)
                                    )
                                }
                            }
                        }

                        CompactHairlineDivider(startIndent = 0.dp)

                        CompactSwitchRow(
                            title = "OLED 纯黑背景",
                            checked = settings.oledPureBlack,
                            onCheckedChange = { enabled ->
                                viewModel.updateSettings { it.copy(oledPureBlack = enabled) }
                            }
                        )

                        CompactHairlineDivider(startIndent = 0.dp)

                        CompactSwitchRow(
                            title = "壁纸动态取色",
                            checked = settings.dynamicColor,
                            onCheckedChange = { enabled ->
                                viewModel.updateSettings { it.copy(dynamicColor = enabled) }
                            }
                        )

                        CompactHairlineDivider(startIndent = 0.dp)

                        CompactSwitchRow(
                            title = "支出使用绿色",
                            checked = settings.greenExpenseMode,
                            onCheckedChange = { enabled ->
                                viewModel.updateSettings { it.copy(greenExpenseMode = enabled) }
                            }
                        )

                        CompactHairlineDivider(startIndent = 0.dp)

                        Text(
                            text = "默认主币种",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        QuickCurrencySelectorRow(
                            selectedCurrency = settings.baseCurrency,
                            pinnedCurrencies = settings.pinnedCurrencies,
                            onSelectCurrency = { code ->
                                viewModel.updateSettings { it.copy(baseCurrency = code) }
                            },
                            onOpenMore = { showBaseCurrencyPicker = true }
                        )
                    }
                }
            }

            if (isLiquidGlass) {
                item(key = "liquid_glass_transparency_card") {
                    val displayTransparency = (liveGlassTransparencyPreview ?: settings.liquidGlassTransparency)
                        .coerceIn(0, 100)
                    val transparencyLabel = when {
                        displayTransparency <= 33 -> "浓雾磨砂"
                        displayTransparency <= 66 -> "标准通透"
                        else -> "晶莹剔透"
                    }
                    YimuCard(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.AutoAwesome,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                    Text(
                                        text = "液态玻璃透明度",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                Row(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .liquidGlassWithin(
                                            shape = CircleShape,
                                            active = true,
                                            accentTint = MaterialTheme.colorScheme.primary
                                        )
                                        .padding(horizontal = 10.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = "${displayTransparency}%",
                                        style = MaterialTheme.typography.labelLarge.tabular(),
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Text(
                                        text = transparencyLabel,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }

                            Slider(
                                value = displayTransparency.toFloat(),
                                onValueChange = { raw ->
                                    val next = raw.roundToInt().coerceIn(0, 100)
                                    pendingCommitTransparency = null
                                    onGlassTransparencyPreviewChange(next)
                                },
                                valueRange = 0f..100f,
                                onValueChangeFinished = {
                                    val finalPercent = (liveGlassTransparencyPreview ?: settings.liquidGlassTransparency)
                                        .coerceIn(0, 100)
                                    if (finalPercent == settings.liquidGlassTransparency) {
                                        pendingCommitTransparency = null
                                        onGlassTransparencyPreviewChange(null)
                                    } else {
                                        pendingCommitTransparency = finalPercent
                                        onGlassTransparencyPreviewChange(finalPercent)
                                        viewModel.updateSettings {
                                            it.copy(liquidGlassTransparency = finalPercent)
                                        }
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "0% 浓雾磨砂",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = "50% 默认",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = "100% 晶莹剔透",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            CompactHairlineDivider(startIndent = 0.dp)

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "数值越大越通透，弹窗保持清晰可读底线",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(1f)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                TextButton(
                                    enabled = displayTransparency != 50,
                                    onClick = {
                                        if (settings.liquidGlassTransparency == 50) {
                                            pendingCommitTransparency = null
                                            onGlassTransparencyPreviewChange(null)
                                        } else {
                                            pendingCommitTransparency = 50
                                            onGlassTransparencyPreviewChange(50)
                                            viewModel.updateSettings {
                                                it.copy(liquidGlassTransparency = 50)
                                            }
                                        }
                                    }
                                ) {
                                    Text("恢复默认 (50%)")
                                }
                            }
                        }
                    }
                }
            }

            // 卡片 2：隐私与安全
            item(key = "privacy_and_security_card") {
                YimuCard(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Rounded.Security, null, tint = MaterialTheme.colorScheme.primary)
                            Text(
                                text = "隐私与安全",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                        }

                        CompactSwitchRow(
                            title = "隐藏全部金额",
                            checked = settings.privacyMaskEnabled,
                            onCheckedChange = { checked ->
                                viewModel.updateSettings { it.copy(privacyMaskEnabled = checked) }
                            }
                        )

                        CompactHairlineDivider(startIndent = 0.dp)

                        CompactSwitchRow(
                            title = "应用生物识别锁",
                            checked = settings.biometricLockEnabled,
                            onCheckedChange = { checked ->
                                if (checked && !BiometricLockHelper.canAuthenticate(context)) {
                                    viewModel.showMessage("当前设备未录入指纹/面容或锁屏密码，请先在系统设置中开启")
                                } else {
                                    viewModel.updateSettings { it.copy(biometricLockEnabled = checked) }
                                }
                            }
                        )
                    }
                }
            }

            // 卡片 3：应用信息与版本更新
            item(key = "app_info_card") {
                val hasAvailableUpdate by viewModel.hasAvailableUpdate.collectAsStateWithLifecycle()
                var mirrorInput by remember(settings.updateMirrorPrefix) {
                    mutableStateOf(settings.updateMirrorPrefix)
                }
                var mirrorInputError by remember(settings.updateMirrorPrefix) {
                    mutableStateOf<String?>(null)
                }
                YimuCard(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            YubraeBrandMark(size = 36.dp)
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "余白 · Yubrae",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "版本 ${BuildConfig.VERSION_NAME} (${BuildConfig.BUILD_TYPE})",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            OutlinedButton(
                                onClick = {
                                    if (hasAvailableUpdate) {
                                        viewModel.openUpdateDialog(triggerCheckIfIdle = false)
                                    } else {
                                        viewModel.checkForUpdates(manual = true)
                                    }
                                },
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text(if (hasAvailableUpdate) "立即更新" else "检查更新")
                            }
                        }
                        CompactHairlineDivider(startIndent = 0.dp)
                        CompactSwitchRow(
                            title = "启动时自动检查新版本",
                            checked = settings.autoCheckUpdateEnabled,
                            onCheckedChange = { enabled ->
                                viewModel.updateSettings { it.copy(autoCheckUpdateEnabled = enabled) }
                            }
                        )
                        OutlinedTextField(
                            value = mirrorInput,
                            onValueChange = {
                                mirrorInput = it
                                mirrorInputError = null
                            },
                            label = { Text("GitHub 更新加速镜像前缀（可选）") },
                            placeholder = { Text("例如 https://gh-proxy.com/") },
                            isError = mirrorInputError != null,
                            supportingText = mirrorInputError?.let { err -> { Text(err) } },
                            singleLine = true,
                            colors = kairoOutlinedTextFieldColors(),
                            trailingIcon = {
                                TextButton(onClick = {
                                    when (val validation = AppUpdateManager.validateMirrorPrefix(mirrorInput)) {
                                        is AppUpdateManager.MirrorPrefixValidation.Valid -> {
                                            mirrorInputError = null
                                            mirrorInput = validation.normalizedPrefix
                                            viewModel.saveUpdateMirrorPrefix(validation.normalizedPrefix)
                                        }
                                        is AppUpdateManager.MirrorPrefixValidation.Invalid -> {
                                            mirrorInputError = validation.reason
                                            viewModel.saveUpdateMirrorPrefix(mirrorInput)
                                        }
                                    }
                                }) {
                                    Text("保存")
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                        CompactHairlineDivider(startIndent = 0.dp)
                        Text(
                            text = "本地优先存储 · 支持 AES-256-GCM 加密备份与 yubrae:// / autoaccounting:// / qianji:// 外部协议记账",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }

    if (showBaseCurrencyPicker) {
        CurrencyPickerDialog(
            selectedCode = settings.baseCurrency,
            pinnedCodes = settings.pinnedCurrencies,
            onSelect = { code -> viewModel.updateSettings { it.copy(baseCurrency = code) } },
            onDismiss = { showBaseCurrencyPicker = false }
        )
    }
}

@Composable
private fun ThemePresetGalleryCard(
    preset: KairoThemePreset,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isGlassThemeActive = KairoTheme.semantic.isLiquidGlass
    val glass = KairoTheme.semantic.glass
    val isLiquidGlassPreset = preset.id.equals(ThemeStyle.LIQUID_GLASS, ignoreCase = true)
    val cardShape = RoundedCornerShape(16.dp)
    val chromaticColors = remember(glass) {
        glass?.chromaticRimColors ?: listOf(
            Color(0xC26EE2F5),
            Color(0xF5FFFFFF),
            Color(0xC2A3B2FF)
        )
    }
    val chromaticRimBrush = remember(chromaticColors) {
        Brush.linearGradient(colors = chromaticColors)
    }
    val border = when {
        selected -> BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
        isLiquidGlassPreset -> BorderStroke(1.25.dp, chromaticRimBrush)
        else -> BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
    }
    val containerColor = if (selected) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.28f)
    } else {
        MaterialTheme.colorScheme.surfaceContainerLow
    }

    GlassAdaptiveSurface(
        shape = cardShape,
        elevated = selected,
        tintColor = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.18f) else null,
        fallbackColor = containerColor,
        fallbackBorder = border,
        modifier = modifier
            .liquidGlassPress(maxScale = 1.045f)
            .then(
                when {
                    isGlassThemeActive && selected -> Modifier.border(2.dp, MaterialTheme.colorScheme.primary, cardShape)
                    isGlassThemeActive && isLiquidGlassPreset -> Modifier.border(1.25.dp, chromaticRimBrush, cardShape)
                    else -> Modifier
                }
            ),
        onClick = onClick
    ) {
        Column {
            if (isLiquidGlassPreset) {
                // 液态玻璃专属质感预览：渐变冰晶光晕底 + 对角镜面反光带 + 棱镜虹彩折光高亮边 + 通透微胶囊
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                        .background(Brush.linearGradient(colors = preset.previewGradient))
                        .background(
                            Brush.radialGradient(
                                colors = listOf(
                                    Color(0xFF7DD3FC).copy(alpha = 0.44f),
                                    Color.Transparent
                                ),
                                center = Offset(38f, 18f),
                                radius = 140f
                            )
                        )
                        .background(
                            Brush.radialGradient(
                                colors = listOf(
                                    Color(0xFFC4B5FD).copy(alpha = 0.36f),
                                    Color.Transparent
                                ),
                                center = Offset(260f, 100f),
                                radius = 160f
                            )
                        )
                        .background(
                            Brush.linearGradient(
                                colors = listOf(
                                    Color.Transparent,
                                    Color.White.copy(alpha = 0.52f),
                                    Color.White.copy(alpha = 0.14f),
                                    Color.Transparent
                                ),
                                start = Offset(10f, 0f),
                                end = Offset(210f, 110f)
                            )
                        )
                        .border(
                            width = 1.15.dp,
                            brush = chromaticRimBrush,
                            shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)
                        )
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = Color.White.copy(alpha = 0.44f),
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        border = BorderStroke(
                            width = 0.85.dp,
                            brush = chromaticRimBrush
                        ),
                        modifier = Modifier.align(Alignment.CenterStart)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(14.dp)
                                    .clip(CircleShape)
                                    .background(preset.previewPrimary)
                                    .border(1.2.dp, Color.White.copy(alpha = 0.95f), CircleShape)
                            )
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .clip(CircleShape)
                                    .background(preset.previewSecondary)
                                    .border(1.dp, Color.White.copy(alpha = 0.90f), CircleShape)
                            )
                        }
                    }
                    if (selected) {
                        Surface(
                            shape = CircleShape,
                            color = Color.White.copy(alpha = 0.94f),
                            contentColor = preset.previewPrimary,
                            modifier = Modifier
                                .align(Alignment.CenterEnd)
                                .size(20.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = "已选中",
                                    tint = preset.previewPrimary,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                        .background(Brush.linearGradient(colors = preset.previewGradient))
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                ) {
                    Row(
                        modifier = Modifier.align(Alignment.CenterStart),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(16.dp)
                                .clip(CircleShape)
                                .background(preset.previewPrimary)
                                .border(1.5.dp, Color.White.copy(alpha = 0.92f), CircleShape)
                        )
                        Box(
                            modifier = Modifier
                                .size(12.dp)
                                .clip(CircleShape)
                                .background(preset.previewSecondary)
                                .border(1.dp, Color.White.copy(alpha = 0.88f), CircleShape)
                        )
                    }
                    if (selected) {
                        Surface(
                            shape = CircleShape,
                            color = Color.White.copy(alpha = 0.94f),
                            contentColor = preset.previewPrimary,
                            modifier = Modifier
                                .align(Alignment.CenterEnd)
                                .size(20.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = "已选中",
                                    tint = preset.previewPrimary,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = preset.nameZh,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = preset.taglineZh,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun PermissionHealthCard(
    report: DevicePermissionReport?,
    isBusy: Boolean,
    onOpenRomGuide: () -> Unit,
    onOpenOemBackgroundSettings: () -> Unit,
    onOpenAppDetails: () -> Unit,
    onRefresh: () -> Unit,
    onRootGrant: () -> Unit,
    onOpenNotificationListener: () -> Unit,
    onOpenAccessibility: () -> Unit,
    onRequestSms: () -> Unit,
    onOpenOverlay: () -> Unit,
    onRequestPostNotification: () -> Unit,
    onOpenBatteryWhitelist: () -> Unit
) {
    val semantic = KairoTheme.semantic
    val romFamily = remember(report?.romFamilyName) {
        DeviceRomProfile.byFamilyName(report?.romFamilyName ?: "AOSP")
    }
    val guideTitle = remember(romFamily) {
        DeviceRomProfile.guideForFamily(romFamily).first
    }

    YimuCard(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Security,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "设备与权限体检",
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (report != null) "${report.manufacturer} · ${report.osDisplay}" else "检测中...",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                IconButton(onClick = onRefresh) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "刷新体检")
                }
            }

            if (report != null) {
                if (!report.isRooted) {
                    GlassAdaptiveSurface(
                        shape = RoundedCornerShape(12.dp),
                        tintColor = semantic.incomeContainer.copy(alpha = 0.45f),
                        fallbackColor = semantic.incomeContainer.copy(alpha = 0.55f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "标准免 Root 模式：无需 Root 权限即可使用通知监听、无障碍屏幕识别与悬浮窗记账。",
                            style = MaterialTheme.typography.bodySmall,
                            color = semantic.income,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                        )
                    }
                } else {
                    PermissionRow(
                        name = "Root 环境 (su)",
                        granted = true,
                        okLabel = if (report.rootGrantedConfirmed) "已获授权" else "已检测",
                        failLabel = "未检测",
                        onAction = null
                    )
                    if (report.hasLsposedHint) {
                        PermissionRow("外部 Hook 框架 (LSPosed)", true, "已检测", "未检测", null)
                        Text(
                            text = "外部 Hook 框架已检测，支持 autoaccounting:// / qianji:// / yubrae:// 协议推送（余白本身不含内置 Hook 模块）",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                PermissionRow("通知监听", report.notificationListenerEnabled, "已授权", "未开启", onOpenNotificationListener)

                val a11yStale = report.accessibilityServiceEnabled && !report.accessibilityServiceRunning
                PermissionRow(
                    name = "无障碍服务",
                    granted = report.accessibilityServiceEnabled && report.accessibilityServiceRunning,
                    okLabel = "运行中",
                    failLabel = if (a11yStale) "已开但未运行" else "未开启",
                    actionLabel = if (a11yStale) "去重启" else "去设置",
                    onAction = onOpenAccessibility
                )

                PermissionRow("短信权限", report.smsPermissionGranted, "已授权", "未授权", onRequestSms)
                PermissionRow("悬浮窗权限", report.overlayPermissionGranted, "已授权", "未授权", onOpenOverlay)
                PermissionRow("系统通知", report.postNotificationGranted, "已授权", "未授权", onRequestPostNotification)
                PermissionRow("电池无限制", report.ignoringBatteryOptimizations, "无限制", "受限制", onOpenBatteryWhitelist)

                val showRestrictedHint = DeviceRomProfile.needsRestrictedSettingsHint() &&
                    (!report.notificationListenerEnabled || !report.accessibilityServiceEnabled)
                if (showRestrictedHint) {
                    GlassAdaptiveSurface(
                        shape = RoundedCornerShape(12.dp),
                        tintColor = semantic.warningContainer.copy(alpha = 0.55f),
                        fallbackColor = semantic.warningContainer.copy(alpha = 0.65f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "Android 13+ 无法打开无障碍或通知监听？",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = semantic.warning
                            )
                            Text(
                                text = "侧载安装的应用默认受系统「受限设置」保护。请点下方进入「应用信息」→ 点击右上角 ⋮ 菜单 → 选择「允许受限设置」，验证锁屏密码后再返回开启。若应用信息右上角未出现该选项，请先点击一次无障碍或通知监听触发系统拦截后再返回。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            TextButton(
                                onClick = onOpenAppDetails,
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                                modifier = Modifier.height(28.dp)
                            ) {
                                Text("打开「余白」应用信息页")
                            }
                        }
                    }
                }

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (report.isRooted) {
                        Button(
                            onClick = onRootGrant,
                            enabled = !isBusy,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (isBusy) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                            } else {
                                Icon(Icons.Rounded.AdminPanelSettings, null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                            }
                            Text(
                                text = if (report.isXiaomiRom) {
                                    "Root 一键授权与 ${romFamily.displayName} 防冻结"
                                } else {
                                    "Root 一键授予权限（通用 Android）"
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        if (!report.isXiaomiRom || !report.rootGrantedConfirmed || !report.ignoringBatteryOptimizations) {
                            FilledTonalButton(
                                onClick = onOpenOemBackgroundSettings,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Rounded.Security, null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "前往 ${romFamily.displayName} 后台与自启动设置",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        OutlinedButton(
                            onClick = onOpenRomGuide,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Rounded.Info, null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = guideTitle,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    } else {
                        Button(
                            onClick = onOpenOemBackgroundSettings,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Rounded.Security, null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "前往 ${romFamily.displayName} 后台保活设置",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        OutlinedButton(
                            onClick = onOpenRomGuide,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Rounded.Info, null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = guideTitle,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        TextButton(
                            onClick = onRootGrant,
                            enabled = !isBusy,
                            modifier = Modifier.align(Alignment.CenterHorizontally)
                        ) {
                            Text(
                                text = if (isBusy) "正在请求 Root 授权..." else "已 Root（含隐藏环境）？尝试 Root 一键授权",
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PermissionRow(
    name: String,
    granted: Boolean,
    okLabel: String,
    failLabel: String,
    onAction: (() -> Unit)?,
    actionLabel: String = "去设置"
) {
    val semantic = KairoTheme.semantic
    val isGlass = semantic.isLiquidGlass
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(text = name, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            val statusTint = if (granted) semantic.income else semantic.warning
            val statusContent: @Composable () -> Unit = {
                Text(
                    text = if (granted) okLabel else failLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = statusTint,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                )
            }
            if (isGlass) {
                Surface(
                    shape = CircleShape,
                    color = Color.Transparent,
                    contentColor = statusTint,
                    modifier = Modifier.liquidGlassWithin(
                        shape = CircleShape,
                        active = true,
                        accentTint = statusTint
                    ),
                    content = statusContent
                )
            } else {
                GlassAdaptivePill(
                    selected = false,
                    accentTint = statusTint,
                    fallbackColor = if (granted) semantic.incomeContainer else semantic.warningContainer,
                    content = statusContent
                )
            }
            if (!granted && onAction != null) {
                TextButton(
                    onClick = onAction,
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                    modifier = Modifier.height(28.dp)
                ) {
                    Text(actionLabel, style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

@Composable
private fun HubNavRow(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    statusText: String? = null,
    highlightStatus: Boolean = false,
    onClick: () -> Unit
) {
    val isGlass = KairoTheme.semantic.isLiquidGlass
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 54.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val iconShape = RoundedCornerShape(10.dp)
        val iconBox: @Composable () -> Unit = {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
        if (isGlass) {
            Surface(
                shape = iconShape,
                color = Color.Transparent,
                contentColor = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .size(34.dp)
                    .liquidGlassWithin(
                        shape = iconShape,
                        active = true,
                        accentTint = MaterialTheme.colorScheme.primary
                    ),
                content = iconBox
            )
        } else {
            GlassAdaptiveSurface(
                shape = iconShape,
                tintColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                fallbackColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.10f),
                modifier = Modifier.size(34.dp),
                content = iconBox
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall.copy(
                    fontSize = 14.5.sp,
                    lineHeight = 19.sp
                ),
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontSize = 11.5.sp,
                        lineHeight = 15.sp
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (!statusText.isNullOrBlank()) {
            Spacer(modifier = Modifier.width(8.dp))
            val statusContent: @Composable () -> Unit = {
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 11.sp,
                        lineHeight = 14.sp
                    ),
                    color = if (highlightStatus) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    fontWeight = if (highlightStatus) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                )
            }
            if (isGlass) {
                Surface(
                    shape = CircleShape,
                    color = Color.Transparent,
                    contentColor = if (highlightStatus) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.liquidGlassWithin(
                        shape = CircleShape,
                        active = highlightStatus,
                        accentTint = if (highlightStatus) MaterialTheme.colorScheme.primary else null
                    ),
                    content = statusContent
                )
            } else {
                GlassAdaptivePill(
                    selected = highlightStatus,
                    accentTint = if (highlightStatus) MaterialTheme.colorScheme.primary else null,
                    fallbackColor = if (highlightStatus) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerLow
                    },
                    content = statusContent
                )
            }
        }
        Spacer(modifier = Modifier.width(4.dp))
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
            modifier = Modifier.size(16.dp)
        )
    }
}

private fun safeStartActivity(context: Context, intent: Intent): Boolean {
    return runCatching {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        true
    }.getOrDefault(false)
}
