package com.yubrae.app.ui.screens.settings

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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.EventRepeat
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yubrae.app.core.model.CurrencyCatalog
import com.yubrae.app.core.model.MoneyAmount
import com.yubrae.app.data.db.AccountEntity
import com.yubrae.app.data.db.CategoryEntity
import com.yubrae.app.data.db.ExchangeRateEntity
import com.yubrae.app.data.db.RecurringExecutionMode
import com.yubrae.app.data.db.RecurringRuleEntity
import com.yubrae.app.data.db.TagEntity
import com.yubrae.app.data.db.TagTextCodec
import com.yubrae.app.data.db.TransactionType
import com.yubrae.app.domain.RecurringScheduleCalculator
import com.yubrae.app.domain.SubscriptionAnalytics
import com.yubrae.app.domain.SubscriptionItemMetrics
import com.yubrae.app.domain.SubscriptionOverview
import com.yubrae.app.domain.SubscriptionUrgency
import com.yubrae.app.ui.components.CategoryIconBadge
import com.yubrae.app.ui.components.ConfirmActionDialog
import com.yubrae.app.ui.components.CurrencyPickerDialog
import com.yubrae.app.ui.components.EmptyStateCard
import com.yubrae.app.ui.components.GlassAdaptiveSurface
import com.yubrae.app.ui.components.KairoFormats
import com.yubrae.app.ui.components.LocalPrivacyMasked
import com.yubrae.app.ui.components.QuickCurrencySelectorRow
import com.yubrae.app.ui.components.TagBadgeChip
import com.yubrae.app.ui.components.YubraeCalendarDatePickerDialog
import com.yubrae.app.ui.components.YubraeDialog
import com.yubrae.app.ui.components.formatPrivacyAmount
import com.yubrae.app.ui.components.kairoFilterChipBorder
import com.yubrae.app.ui.components.kairoFilterChipColors
import com.yubrae.app.ui.components.kairoOutlinedTextFieldColors
import com.yubrae.app.ui.components.liquidGlassFabHighlight
import com.yubrae.app.ui.components.rememberLiquidGlassTopAppBarScrollBehavior
import com.yubrae.app.ui.components.transactionAmountColor
import com.yubrae.app.ui.theme.KairoTheme
import com.yubrae.app.ui.theme.liquidGlassTopAppBarColors
import com.yubrae.app.ui.theme.tabular
import com.yubrae.app.ui.viewmodel.KairoMainViewModel
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

private enum class SubscriptionFilterTab(val label: String) {
    ALL("全部"),
    WARNING("即将到期"),
    TRIAL("试用中"),
    ACTIVE("在订"),
    PAUSED("已停用")
}

private enum class SubscriptionGroupMode(val label: String) {
    BY_DUE_DATE("按到期"),
    BY_CATEGORY("按分类")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecurringRulesScreen(
    viewModel: KairoMainViewModel,
    onBack: () -> Unit
) {
    val overview by viewModel.subscriptionOverview.collectAsStateWithLifecycle()
    val accounts by viewModel.activeAccounts.collectAsStateWithLifecycle()
    val allAccounts by viewModel.allAccounts.collectAsStateWithLifecycle()
    val categories by viewModel.categories.collectAsStateWithLifecycle()
    val tags by viewModel.tags.collectAsStateWithLifecycle()
    val exchangeRates by viewModel.exchangeRates.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val isBusy by viewModel.isBusy.collectAsStateWithLifecycle()
    val privacyMasked = LocalPrivacyMasked.current

    val accountMap = remember(allAccounts) { allAccounts.associateBy { it.id } }
    val categoryMap = remember(categories) { categories.associateBy { it.id } }
    val tagMap = remember(tags) { tags.associateBy { it.name } }

    var selectedTab by remember { mutableStateOf(SubscriptionFilterTab.ALL) }
    var selectedTag by remember { mutableStateOf<String?>(null) }
    var groupMode by remember { mutableStateOf(SubscriptionGroupMode.BY_DUE_DATE) }
    var searchQuery by remember { mutableStateOf("") }

    var editingRule by remember { mutableStateOf<RecurringRuleEntity?>(null) }
    var showCreateDialog by remember { mutableStateOf(false) }
    var deleteCandidate by remember { mutableStateOf<RecurringRuleEntity?>(null) }
    var cancelCandidate by remember { mutableStateOf<RecurringRuleEntity?>(null) }
    var changePriceCandidate by remember { mutableStateOf<SubscriptionItemMetrics?>(null) }
    var quickActionCandidate by remember { mutableStateOf<SubscriptionItemMetrics?>(null) }

    val filteredItems = remember(overview.items, selectedTab, selectedTag, searchQuery, accountMap, categoryMap) {
        val q = searchQuery.trim().lowercase()
        overview.items.filter { item ->
            val matchTab = when (selectedTab) {
                SubscriptionFilterTab.ALL -> true
                SubscriptionFilterTab.WARNING -> item.isUpcomingWarning
                SubscriptionFilterTab.TRIAL -> item.rule.enabled && item.rule.isTrial
                SubscriptionFilterTab.ACTIVE -> item.rule.enabled
                SubscriptionFilterTab.PAUSED -> !item.rule.enabled
            }
            val matchTag = selectedTag == null || selectedTag in item.parsedTags
            val matchQuery = if (q.isEmpty()) {
                true
            } else {
                val acctName = accountMap[item.rule.accountId]?.name.orEmpty().lowercase()
                val catName = item.rule.categoryId?.let { categoryMap[it]?.name }.orEmpty().lowercase()
                item.rule.name.lowercase().contains(q) ||
                    item.rule.merchant.lowercase().contains(q) ||
                    item.rule.note.lowercase().contains(q) ||
                    item.rule.tags.lowercase().contains(q) ||
                    acctName.contains(q) ||
                    catName.contains(q)
            }
            matchTab && matchTag && matchQuery
        }
    }

    val groupedByCategory = remember(filteredItems, categoryMap) {
        filteredItems
            .groupBy { item ->
                val cat = item.rule.categoryId?.let { categoryMap[it] }
                cat?.name ?: KairoFormats.transactionTypeLabel(item.rule.type)
            }
            .entries
            .sortedByDescending { (_, list) ->
                list.filter { it.rule.enabled && it.rule.type == TransactionType.EXPENSE }
                    .sumOf { it.monthlyBaseMicros }
            }
            .map { (groupName, list) ->
                val groupMonthlyExpense = list
                    .filter { it.rule.enabled && it.rule.type == TransactionType.EXPENSE }
                    .sumOf { it.monthlyBaseMicros }
                Triple(groupName, groupMonthlyExpense, list)
            }
    }

    val isGlass = KairoTheme.semantic.isLiquidGlass
    val topBarScrollBehavior = rememberLiquidGlassTopAppBarScrollBehavior()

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
                title = { Text("订阅与周期账单") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    if (overview.items.isNotEmpty()) {
                        IconButton(
                            onClick = { viewModel.runDueRecurringRules() },
                            enabled = !isBusy
                        ) {
                            if (isBusy) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.PlayArrow,
                                    contentDescription = "立即执行到期自动入账",
                                    tint = if (overview.dueAutoRecordCount > 0) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        LocalContentColor.current
                                    }
                                )
                            }
                        }
                    }
                },
                colors = liquidGlassTopAppBarColors(),
                scrollBehavior = topBarScrollBehavior
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showCreateDialog = true },
                containerColor = if (isGlass) {
                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.88f)
                } else {
                    FloatingActionButtonDefaults.containerColor
                },
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.liquidGlassFabHighlight(FloatingActionButtonDefaults.shape)
            ) {
                Icon(Icons.Rounded.Add, contentDescription = "新增订阅")
            }
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                top = innerPadding.calculateTopPadding() + 8.dp,
                bottom = innerPadding.calculateBottomPadding() + 88.dp,
                start = 16.dp,
                end = 16.dp
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 1. 订阅成本总览卡
            item(key = "subscription_overview_card") {
                SubscriptionOverviewCard(
                    overview = overview,
                    privacyMasked = privacyMasked,
                    selectedTab = selectedTab,
                    onSelectTab = { tab ->
                        selectedTab = if (selectedTab == tab) SubscriptionFilterTab.ALL else tab
                    }
                )
            }

            // 2. 即将到期与试用到期预警决策区
            if (overview.warningItems.isNotEmpty()) {
                item(key = "subscription_warning_banner") {
                    UpcomingWarningSection(
                        warnings = overview.warningItems,
                        accountMap = accountMap,
                        privacyMasked = privacyMasked,
                        onConfirmRenew = { item ->
                            viewModel.confirmRecurringRuleRenewed(
                                ruleId = item.rule.id,
                                recordTransaction = true
                            )
                        },
                        onSkipCycle = { item ->
                            viewModel.confirmRecurringRuleRenewed(
                                ruleId = item.rule.id,
                                recordTransaction = false
                            )
                        },
                        onChangePrice = { item -> changePriceCandidate = item },
                        onCancelSub = { item -> cancelCandidate = item.rule }
                    )
                }
            }

            // 3. 搜索、状态筛选、标签快筛与视图切换
            if (overview.items.isNotEmpty()) {
                item(key = "subscription_filter_controls") {
                    SubscriptionFilterBar(
                        overview = overview,
                        selectedTab = selectedTab,
                        onSelectTab = { selectedTab = it },
                        selectedTag = selectedTag,
                        onSelectTag = { tag ->
                            selectedTag = if (selectedTag == tag) null else tag
                        },
                        groupMode = groupMode,
                        onSelectGroupMode = { groupMode = it },
                        searchQuery = searchQuery,
                        onSearchQueryChange = { searchQuery = it }
                    )
                }
            }

            // 4. 订阅列表 / 空状态
            if (overview.items.isEmpty()) {
                item(key = "empty_recurring") {
                    EmptyStateCard(
                        icon = Icons.Rounded.EventRepeat,
                        title = "暂无周期订阅",
                        subtitle = "添加常用会员、云服务或周期账单，自动折算月均成本并在续费/试用到期前提醒你。",
                        actionLabel = "新增订阅",
                        onAction = { showCreateDialog = true }
                    )
                }
            } else if (filteredItems.isEmpty()) {
                item(key = "empty_filtered_recurring") {
                    EmptyStateCard(
                        icon = Icons.Rounded.Search,
                        title = "当前筛选下暂无匹配订阅",
                        actionLabel = "清除筛选",
                        onAction = {
                            selectedTab = SubscriptionFilterTab.ALL
                            selectedTag = null
                            searchQuery = ""
                        }
                    )
                }
            } else if (groupMode == SubscriptionGroupMode.BY_CATEGORY) {
                groupedByCategory.forEach { (groupName, groupMonthlyExpense, list) ->
                    item(key = "cat_header_$groupName") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp, vertical = 2.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "$groupName · ${list.size} 项",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (groupMonthlyExpense > 0L) {
                                val subTotalText = formatPrivacyAmount(
                                    masked = privacyMasked,
                                    raw = "${MoneyAmount.format(groupMonthlyExpense, overview.baseCurrency)}/月"
                                )
                                Text(
                                    text = subTotalText,
                                    style = MaterialTheme.typography.labelLarge.tabular(),
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                    items(list, key = { "cat_${groupName}_${it.rule.id}" }) { item ->
                        SubscriptionRuleCard(
                            item = item,
                            account = accountMap[item.rule.accountId],
                            category = item.rule.categoryId?.let { categoryMap[it] },
                            tagMap = tagMap,
                            privacyMasked = privacyMasked,
                            onCardClick = { quickActionCandidate = item },
                            onEdit = { editingRule = item.rule },
                            onDelete = { deleteCandidate = item.rule },
                            onToggleEnabled = { enabled ->
                                viewModel.saveRecurringRule(item.rule.copy(enabled = enabled))
                            }
                        )
                    }
                }
            } else {
                items(filteredItems, key = { it.rule.id }) { item ->
                    SubscriptionRuleCard(
                        item = item,
                        account = accountMap[item.rule.accountId],
                        category = item.rule.categoryId?.let { categoryMap[it] },
                        tagMap = tagMap,
                        privacyMasked = privacyMasked,
                        onCardClick = { quickActionCandidate = item },
                        onEdit = { editingRule = item.rule },
                        onDelete = { deleteCandidate = item.rule },
                        onToggleEnabled = { enabled ->
                            viewModel.saveRecurringRule(item.rule.copy(enabled = enabled))
                        }
                    )
                }
            }
        }
    }

    if (showCreateDialog || editingRule != null) {
        RecurringRuleEditorDialog(
            existing = editingRule,
            accounts = accounts.ifEmpty { allAccounts },
            categories = categories,
            tags = tags,
            exchangeRates = exchangeRates,
            pinnedCurrencies = settings.pinnedCurrencies,
            defaultCurrency = settings.baseCurrency,
            onSave = { rule ->
                viewModel.saveRecurringRule(rule) {
                    showCreateDialog = false
                    editingRule = null
                }
            },
            onDismiss = {
                showCreateDialog = false
                editingRule = null
            }
        )
    }

    changePriceCandidate?.let { item ->
        ChangePriceRenewDialog(
            item = item,
            onConfirm = { newAmountMicros, recordTx ->
                viewModel.confirmRecurringRuleRenewed(
                    ruleId = item.rule.id,
                    overrideAmountMicros = newAmountMicros,
                    recordTransaction = recordTx
                ) {
                    changePriceCandidate = null
                }
            },
            onDismiss = { changePriceCandidate = null }
        )
    }

    quickActionCandidate?.let { item ->
        QuickRenewDecisionDialog(
            item = item,
            account = accountMap[item.rule.accountId],
            privacyMasked = privacyMasked,
            onConfirmRenew = {
                viewModel.confirmRecurringRuleRenewed(ruleId = item.rule.id, recordTransaction = true) {
                    quickActionCandidate = null
                }
            },
            onSkipCycle = {
                viewModel.confirmRecurringRuleRenewed(ruleId = item.rule.id, recordTransaction = false) {
                    quickActionCandidate = null
                }
            },
            onChangePrice = {
                quickActionCandidate = null
                changePriceCandidate = item
            },
            onEdit = {
                quickActionCandidate = null
                editingRule = item.rule
            },
            onCancelSub = {
                quickActionCandidate = null
                cancelCandidate = item.rule
            },
            onDismiss = { quickActionCandidate = null }
        )
    }

    cancelCandidate?.let { rule ->
        ConfirmActionDialog(
            title = "不再续订「${rule.name}」？",
            message = "停用后将不再发送续费提醒与自动入账，已记录的历史流水不受影响，随时可在「已停用」中重新开启。",
            confirmText = "停用订阅",
            isDestructive = true,
            onConfirm = {
                viewModel.cancelRecurringRule(rule.id, rule.name)
                cancelCandidate = null
            },
            onDismiss = { cancelCandidate = null }
        )
    }

    deleteCandidate?.let { rule ->
        ConfirmActionDialog(
            title = "删除周期订阅「${rule.name}」？",
            message = "删除后不会影响已生成的历史流水，但该订阅配置会被永久移除。",
            confirmText = "删除",
            isDestructive = true,
            onConfirm = {
                viewModel.deleteRecurringRule(rule.id)
                deleteCandidate = null
            },
            onDismiss = { deleteCandidate = null }
        )
    }
}

@Composable
private fun SubscriptionOverviewCard(
    overview: SubscriptionOverview,
    privacyMasked: Boolean,
    selectedTab: SubscriptionFilterTab,
    onSelectTab: (SubscriptionFilterTab) -> Unit
) {
    val semantic = KairoTheme.semantic
    val monthlyText = formatPrivacyAmount(
        masked = privacyMasked,
        raw = MoneyAmount.format(overview.monthlyExpenseBaseMicros, overview.baseCurrency)
    )
    val yearlyText = formatPrivacyAmount(
        masked = privacyMasked,
        raw = MoneyAmount.format(overview.yearlyExpenseBaseMicros, overview.baseCurrency)
    )
    val thisMonthText = formatPrivacyAmount(
        masked = privacyMasked,
        raw = MoneyAmount.format(overview.remainingThisMonthExpenseBaseMicros, overview.baseCurrency)
    )

    GlassAdaptiveSurface(
        shape = RoundedCornerShape(22.dp),
        elevated = true,
        tintColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
        fallbackColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        tonalElevation = 2.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "月均订阅支出",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                ) {
                    Text(
                        text = "${overview.baseCurrency} · 自动汇率折算",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = monthlyText,
                    style = MaterialTheme.typography.headlineMedium.tabular(),
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "/月",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 4.dp)
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = if (semantic.isLiquidGlass) 0.45f else 0.9f))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "年化预估",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = yearlyText,
                        style = MaterialTheme.typography.titleSmall.tabular(),
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.End
                ) {
                    Text(
                        text = "本月待付",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = thisMonthText,
                        style = MaterialTheme.typography.titleSmall.tabular(),
                        fontWeight = FontWeight.SemiBold,
                        color = if (overview.remainingThisMonthExpenseBaseMicros > 0L) {
                            semantic.expense
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OverviewStatPill(
                    label = "在订",
                    count = overview.activeExpenseCount + overview.activeOtherTypeCount,
                    accent = MaterialTheme.colorScheme.primary,
                    selected = selectedTab == SubscriptionFilterTab.ACTIVE,
                    onClick = { onSelectTab(SubscriptionFilterTab.ACTIVE) },
                    modifier = Modifier.weight(1f)
                )
                OverviewStatPill(
                    label = "试用中",
                    count = overview.trialCount,
                    accent = semantic.warning,
                    selected = selectedTab == SubscriptionFilterTab.TRIAL,
                    onClick = { onSelectTab(SubscriptionFilterTab.TRIAL) },
                    modifier = Modifier.weight(1f)
                )
                OverviewStatPill(
                    label = "近期到期",
                    count = overview.warningCount,
                    accent = MaterialTheme.colorScheme.error,
                    selected = selectedTab == SubscriptionFilterTab.WARNING,
                    onClick = { onSelectTab(SubscriptionFilterTab.WARNING) },
                    modifier = Modifier.weight(1f)
                )
            }

            if (overview.activeOtherTypeCount > 0) {
                Text(
                    text = "另有 ${overview.activeOtherTypeCount} 项周期收入/转账规则，不计入订阅支出统计",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun OverviewStatPill(
    label: String,
    count: Int,
    accent: Color,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val activeHighlight = count > 0 || selected
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        color = when {
            selected -> accent.copy(alpha = 0.18f)
            count > 0 -> accent.copy(alpha = 0.10f)
            else -> MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.55f)
        },
        border = if (selected) BorderStroke(1.dp, accent.copy(alpha = 0.7f)) else null
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = if (activeHighlight) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = count.toString(),
                style = MaterialTheme.typography.labelMedium.tabular(),
                fontWeight = FontWeight.Bold,
                color = if (activeHighlight) accent else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun UpcomingWarningSection(
    warnings: List<SubscriptionItemMetrics>,
    accountMap: Map<Long, AccountEntity>,
    privacyMasked: Boolean,
    onConfirmRenew: (SubscriptionItemMetrics) -> Unit,
    onSkipCycle: (SubscriptionItemMetrics) -> Unit,
    onChangePrice: (SubscriptionItemMetrics) -> Unit,
    onCancelSub: (SubscriptionItemMetrics) -> Unit
) {
    val semantic = KairoTheme.semantic
    val hasUrgent = warnings.any { it.daysUntilDue <= 1 || it.rule.isTrial }
    val accent = if (hasUrgent) MaterialTheme.colorScheme.error else semantic.warning

    GlassAdaptiveSurface(
        shape = RoundedCornerShape(20.dp),
        elevated = true,
        tintColor = accent.copy(alpha = 0.14f),
        fallbackColor = if (hasUrgent) {
            MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.42f)
        } else {
            semantic.warningContainer.copy(alpha = 0.52f)
        },
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.NotificationsActive,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "马上要续费了 · 先看看留不留",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = accent.copy(alpha = 0.16f)
                ) {
                    Text(
                        text = "${warnings.size} 项",
                        style = MaterialTheme.typography.labelSmall.tabular(),
                        fontWeight = FontWeight.Bold,
                        color = accent,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                }
            }

            warnings.forEachIndexed { index, item ->
                if (index > 0) {
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                    )
                }
                val rule = item.rule
                val acct = accountMap[rule.accountId]
                val origText = formatPrivacyAmount(
                    masked = privacyMasked,
                    raw = MoneyAmount.format(
                        rule.amountMicros,
                        rule.currencyCode,
                        showCurrencyCode = !rule.currencyCode.equals("CNY", ignoreCase = true)
                    ) + RecurringScheduleCalculator.cycleUnitLabel(rule.cycleType)
                )
                val baseHint = if (!rule.currencyCode.equals(item.baseCurrency, ignoreCase = true)) {
                    " ≈ " + formatPrivacyAmount(
                        masked = privacyMasked,
                        raw = MoneyAmount.format(item.singleBaseMicros, item.baseCurrency)
                    )
                } else {
                    ""
                }

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = rule.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                UrgencyBadge(item = item)
                            }
                            Text(
                                text = "${KairoFormats.formatDate(item.effectiveDueMillis)} · ${acct?.name ?: "账户"}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = origText,
                                style = MaterialTheme.typography.titleSmall.tabular(),
                                fontWeight = FontWeight.Bold,
                                color = transactionAmountColor(rule.type),
                                maxLines = 1,
                                softWrap = false
                            )
                            if (baseHint.isNotEmpty()) {
                                Text(
                                    text = baseHint.trim(),
                                    style = MaterialTheme.typography.labelSmall.tabular(),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1
                                )
                            }
                        }
                    }

                    if (rule.isTrial) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.error.copy(alpha = 0.12f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.WarningAmber,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = if (item.daysUntilDue <= 0) {
                                        "免费试用已到期，如未取消可能已自动扣费"
                                    } else {
                                        "距离试用期结束还有 ${item.daysUntilDue} 天，不取消将会自动扣费"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }

                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Button(
                            onClick = { onConfirmRenew(item) },
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier.height(34.dp)
                        ) {
                            Icon(Icons.Rounded.Check, null, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = if (rule.isTrial) "转正入账" else "已续费",
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                        FilledTonalButton(
                            onClick = { onSkipCycle(item) },
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            modifier = Modifier.height(34.dp)
                        ) {
                            Text("仅顺延", style = MaterialTheme.typography.labelMedium)
                        }
                        OutlinedButton(
                            onClick = { onChangePrice(item) },
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            modifier = Modifier.height(34.dp)
                        ) {
                            Text("改价", style = MaterialTheme.typography.labelMedium)
                        }
                        TextButton(
                            onClick = { onCancelSub(item) },
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.textButtonColors(
                                contentColor = MaterialTheme.colorScheme.error
                            ),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            modifier = Modifier.height(34.dp)
                        ) {
                            Text("不续了", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SubscriptionFilterBar(
    overview: SubscriptionOverview,
    selectedTab: SubscriptionFilterTab,
    onSelectTab: (SubscriptionFilterTab) -> Unit,
    selectedTag: String?,
    onSelectTag: (String) -> Unit,
    groupMode: SubscriptionGroupMode,
    onSelectGroupMode: (SubscriptionGroupMode) -> Unit,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = searchQuery,
            onValueChange = onSearchQueryChange,
            placeholder = { Text("搜索服务名、账户、标签或备注", maxLines = 1, overflow = TextOverflow.Ellipsis) },
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
            trailingIcon = if (searchQuery.isNotEmpty()) {
                {
                    IconButton(onClick = { onSearchQueryChange("") }) {
                        Icon(Icons.Rounded.Close, contentDescription = "清除搜索", modifier = Modifier.size(18.dp))
                    }
                }
            } else {
                null
            },
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
            colors = kairoOutlinedTextFieldColors(),
            modifier = Modifier.fillMaxWidth()
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            LazyRow(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(SubscriptionFilterTab.entries, key = { it.name }) { tab ->
                    val count = when (tab) {
                        SubscriptionFilterTab.ALL -> overview.items.size
                        SubscriptionFilterTab.WARNING -> overview.warningCount
                        SubscriptionFilterTab.TRIAL -> overview.trialCount
                        SubscriptionFilterTab.ACTIVE -> overview.activeExpenseCount + overview.activeOtherTypeCount
                        SubscriptionFilterTab.PAUSED -> overview.pausedCount
                    }
                    val isSelected = selectedTab == tab
                    FilterChip(
                        selected = isSelected,
                        onClick = { onSelectTab(tab) },
                        label = { Text("${tab.label}($count)", style = MaterialTheme.typography.labelMedium) },
                        colors = kairoFilterChipColors(),
                        border = kairoFilterChipBorder(selected = isSelected)
                    )
                }
            }
            Spacer(modifier = Modifier.width(6.dp))
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.7f),
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .clickable {
                        val next = if (groupMode == SubscriptionGroupMode.BY_DUE_DATE) {
                            SubscriptionGroupMode.BY_CATEGORY
                        } else {
                            SubscriptionGroupMode.BY_DUE_DATE
                        }
                        onSelectGroupMode(next)
                    }
            ) {
                Text(
                    text = groupMode.label,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                )
            }
        }

        if (overview.allTags.isNotEmpty()) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(overview.allTags, key = { it }) { tagName ->
                    val isSelected = selectedTag == tagName
                    FilterChip(
                        selected = isSelected,
                        onClick = { onSelectTag(tagName) },
                        label = { Text("#$tagName", style = MaterialTheme.typography.labelSmall) },
                        colors = kairoFilterChipColors(),
                        border = kairoFilterChipBorder(selected = isSelected)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SubscriptionRuleCard(
    item: SubscriptionItemMetrics,
    account: AccountEntity?,
    category: CategoryEntity?,
    tagMap: Map<String, TagEntity>,
    privacyMasked: Boolean,
    onCardClick: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onToggleEnabled: (Boolean) -> Unit
) {
    val rule = item.rule
    val cycleShort = RecurringScheduleCalculator.cycleShortLabel(rule.cycleType, rule.dayOfCycle)
    val origFormatted = formatPrivacyAmount(
        masked = privacyMasked,
        raw = MoneyAmount.format(
            rule.amountMicros,
            rule.currencyCode,
            showCurrencyCode = !rule.currencyCode.equals("CNY", ignoreCase = true)
        ) + RecurringScheduleCalculator.cycleUnitLabel(rule.cycleType)
    )
    val monthlyHint = if (item.needsBaseConversionHint) {
        "≈ " + formatPrivacyAmount(
            masked = privacyMasked,
            raw = MoneyAmount.format(item.monthlyBaseMicros, item.baseCurrency) + "/月"
        )
    } else {
        ""
    }
    val modeLabel = when {
        !rule.enabled -> "已停用"
        rule.isTrial -> "试用中"
        item.isAutoRecord -> "自动入账"
        else -> "到期提醒"
    }

    GlassAdaptiveSurface(
        shape = RoundedCornerShape(18.dp),
        fallbackColor = MaterialTheme.colorScheme.surfaceContainerLow,
        tonalElevation = 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onCardClick)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (category != null) {
                        CategoryIconBadge(
                            iconKey = category.icon,
                            colorHex = category.colorHex,
                            size = 38.dp,
                            iconSize = 20.dp
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.EventRepeat,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = rule.name,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = if (rule.enabled) {
                                    MaterialTheme.colorScheme.onSurface
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = when {
                                    !rule.enabled -> MaterialTheme.colorScheme.surfaceContainerHighest
                                    rule.isTrial -> MaterialTheme.colorScheme.error.copy(alpha = 0.14f)
                                    item.isAutoRecord -> MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                                    else -> KairoTheme.semantic.warning.copy(alpha = 0.14f)
                                }
                            ) {
                                Text(
                                    text = modeLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontSize = 10.sp,
                                    color = when {
                                        !rule.enabled -> MaterialTheme.colorScheme.onSurfaceVariant
                                        rule.isTrial -> MaterialTheme.colorScheme.error
                                        item.isAutoRecord -> MaterialTheme.colorScheme.primary
                                        else -> KairoTheme.semantic.warning
                                    },
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "$cycleShort · ${account?.name ?: "账户"}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Spacer(modifier = Modifier.width(8.dp))

                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = origFormatted,
                        style = MaterialTheme.typography.titleMedium.tabular(),
                        color = if (rule.enabled) {
                            transactionAmountColor(rule.type)
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false
                    )
                    if (monthlyHint.isNotEmpty()) {
                        Text(
                            text = monthlyHint,
                            style = MaterialTheme.typography.labelSmall.tabular(),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }

            if (item.parsedTags.isNotEmpty() || rule.note.isNotBlank()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    item.parsedTags.forEach { tagName ->
                        val known = tagMap[tagName]
                        TagBadgeChip(
                            name = tagName,
                            colorHex = known?.colorHex ?: 0xFF2AA876L,
                            compact = true,
                            iconKey = known?.icon.orEmpty()
                        )
                    }
                    if (rule.note.isNotBlank()) {
                        Text(
                            text = rule.note,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.align(Alignment.CenterVertically)
                        )
                    }
                }
            }

            if (rule.enabled && rule.isTrial) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.error.copy(alpha = 0.10f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "免费试用期至 ${KairoFormats.formatDate(item.effectiveDueMillis)}（到期前提醒，不静默扣款）",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    UrgencyBadge(item = item)
                    Text(
                        text = buildString {
                            append(KairoFormats.formatDate(item.effectiveDueMillis))
                            if (rule.enabled) {
                                append(" · ")
                                append(RecurringScheduleCalculator.remindOptionLabel(rule.remindDaysBefore))
                            }
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(modifier = Modifier.width(6.dp))

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onEdit, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Rounded.Edit, "编辑", modifier = Modifier.size(18.dp))
                    }
                    IconButton(onClick = onDelete, modifier = Modifier.size(34.dp)) {
                        Icon(
                            Icons.Rounded.Delete,
                            "删除",
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(4.dp))
                    Switch(
                        checked = rule.enabled,
                        onCheckedChange = onToggleEnabled
                    )
                }
            }
        }
    }
}

@Composable
private fun UrgencyBadge(item: SubscriptionItemMetrics) {
    val semantic = KairoTheme.semantic
    val (bgColor, fgColor, label) = when (item.urgency) {
        SubscriptionUrgency.PAUSED -> Triple(
            MaterialTheme.colorScheme.surfaceContainerHighest,
            MaterialTheme.colorScheme.onSurfaceVariant,
            "已停用"
        )
        SubscriptionUrgency.OVERDUE -> Triple(
            MaterialTheme.colorScheme.error.copy(alpha = 0.16f),
            MaterialTheme.colorScheme.error,
            RecurringScheduleCalculator.countdownLabel(item.daysUntilDue, item.rule.isTrial)
        )
        SubscriptionUrgency.DUE_TODAY -> Triple(
            MaterialTheme.colorScheme.error.copy(alpha = 0.16f),
            MaterialTheme.colorScheme.error,
            RecurringScheduleCalculator.countdownLabel(item.daysUntilDue, item.rule.isTrial)
        )
        SubscriptionUrgency.SOON -> Triple(
            semantic.warning.copy(alpha = 0.18f),
            semantic.warning,
            RecurringScheduleCalculator.countdownLabel(item.daysUntilDue, item.rule.isTrial)
        )
        SubscriptionUrgency.UPCOMING -> Triple(
            MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
            MaterialTheme.colorScheme.primary,
            RecurringScheduleCalculator.countdownLabel(item.daysUntilDue, item.rule.isTrial)
        )
        SubscriptionUrgency.NORMAL -> Triple(
            MaterialTheme.colorScheme.surfaceContainerHigh,
            MaterialTheme.colorScheme.onSurfaceVariant,
            RecurringScheduleCalculator.countdownLabel(item.daysUntilDue, item.rule.isTrial)
        )
    }

    Surface(
        shape = RoundedCornerShape(6.dp),
        color = bgColor
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.tabular(),
            fontWeight = FontWeight.SemiBold,
            color = fgColor,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}

@Composable
private fun QuickRenewDecisionDialog(
    item: SubscriptionItemMetrics,
    account: AccountEntity?,
    privacyMasked: Boolean,
    onConfirmRenew: () -> Unit,
    onSkipCycle: () -> Unit,
    onChangePrice: () -> Unit,
    onEdit: () -> Unit,
    onCancelSub: () -> Unit,
    onDismiss: () -> Unit
) {
    val rule = item.rule
    val origFormatted = formatPrivacyAmount(
        masked = privacyMasked,
        raw = MoneyAmount.format(
            rule.amountMicros,
            rule.currencyCode,
            showCurrencyCode = !rule.currencyCode.equals("CNY", ignoreCase = true)
        ) + RecurringScheduleCalculator.cycleUnitLabel(rule.cycleType)
    )

    YubraeDialog(
        onDismissRequest = onDismiss,
        title = rule.name,
        icon = Icons.Rounded.EventRepeat,
        confirmButton = {
            Button(onClick = onConfirmRenew, shape = RoundedCornerShape(12.dp)) {
                Text(if (rule.isTrial) "转正续费并入账" else "已续费并入账")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, shape = RoundedCornerShape(12.dp)) {
                Text("关闭")
            }
        }
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = "$origFormatted · ${account?.name ?: "账户"} · 下次日期 ${KairoFormats.formatDate(item.effectiveDueMillis)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = "若扣款已由自动记账录入，选「仅顺延一期」即可推进下期日期，不会重复记账。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(
                    onClick = onSkipCycle,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("仅顺延一期（不重复记账）")
                }
                OutlinedButton(
                    onClick = onChangePrice,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("改价并续费 / 顺延")
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onEdit,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("编辑规则")
                    }
                    if (rule.enabled) {
                        OutlinedButton(
                            onClick = onCancelSub,
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = MaterialTheme.colorScheme.error
                            ),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("不续了")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ChangePriceRenewDialog(
    item: SubscriptionItemMetrics,
    onConfirm: (newAmountMicros: Long, recordTransaction: Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val rule = item.rule
    val minorDigits = CurrencyCatalog.find(rule.currencyCode).minorDigits
    var amountInput by remember(rule.id, rule.amountMicros) {
        mutableStateOf(MoneyAmount.formatPlain(rule.amountMicros, minorDigits, false))
    }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    YubraeDialog(
        onDismissRequest = onDismiss,
        title = "改价续费 · ${rule.name}",
        icon = Icons.Rounded.Edit,
        confirmButton = {
            Button(
                onClick = {
                    val micros = MoneyAmount.parseToMicros(amountInput)
                    if (micros == null || micros <= 0L) {
                        errorMsg = "请输入有效的新金额"
                    } else {
                        onConfirm(micros, true)
                    }
                },
                shape = RoundedCornerShape(12.dp)
            ) {
                Text("改价并入账")
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(
                    onClick = {
                        val micros = MoneyAmount.parseToMicros(amountInput)
                        if (micros == null || micros <= 0L) {
                            errorMsg = "请输入有效的新金额"
                        } else {
                            onConfirm(micros, false)
                        }
                    },
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("仅改价顺延")
                }
                TextButton(onClick = onDismiss, shape = RoundedCornerShape(12.dp)) {
                    Text("取消")
                }
            }
        }
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "支持续费涨价、换区调价或活动价续订，确认后会同步更新后续周期金额并推进至下一周期。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlinedTextField(
                value = amountInput,
                onValueChange = {
                    amountInput = it
                    errorMsg = null
                },
                label = { Text("新周期金额 (${rule.currencyCode})") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = kairoOutlinedTextFieldColors(),
                modifier = Modifier.fillMaxWidth()
            )
            errorMsg?.let {
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun RecurringRuleEditorDialog(
    existing: RecurringRuleEntity?,
    accounts: List<AccountEntity>,
    categories: List<CategoryEntity>,
    tags: List<TagEntity>,
    exchangeRates: List<ExchangeRateEntity>,
    pinnedCurrencies: List<String>,
    defaultCurrency: String,
    onSave: (RecurringRuleEntity) -> Unit,
    onDismiss: () -> Unit
) {
    val zone = ZoneId.systemDefault()
    val initialAccount = accounts.firstOrNull { it.id == existing?.accountId } ?: accounts.firstOrNull()
    var name by remember { mutableStateOf(existing?.name ?: "") }
    var txType by remember { mutableStateOf(existing?.type ?: TransactionType.EXPENSE) }
    var selectedAccountId by remember { mutableLongStateOf(existing?.accountId ?: initialAccount?.id ?: 0L) }
    var toAccountId by remember {
        mutableStateOf(existing?.toAccountId ?: accounts.firstOrNull { it.id != selectedAccountId }?.id)
    }
    var currencyCode by remember {
        mutableStateOf(existing?.currencyCode ?: initialAccount?.currencyCode ?: defaultCurrency)
    }
    var amountInput by remember {
        mutableStateOf(
            if (existing != null) {
                MoneyAmount.formatPlain(
                    existing.amountMicros,
                    CurrencyCatalog.find(existing.currencyCode).minorDigits,
                    false
                )
            } else {
                "20.00"
            }
        )
    }
    var selectedCategoryId by remember {
        mutableStateOf(existing?.categoryId ?: categories.firstOrNull { it.type == txType && it.parentId == null }?.id)
    }
    var merchant by remember { mutableStateOf(existing?.merchant ?: "") }
    var note by remember { mutableStateOf(existing?.note ?: "") }
    var cycleType by remember { mutableStateOf(existing?.cycleType ?: RecurringScheduleCalculator.CYCLE_MONTHLY) }
    var dayOfCycleInput by remember { mutableStateOf((existing?.dayOfCycle ?: LocalDate.now().dayOfMonth).toString()) }
    var nextRunMillis by remember {
        mutableLongStateOf(
            existing?.nextRunEpochMillis
                ?: LocalDate.now().plusMonths(1).atTime(LocalTime.of(9, 0)).atZone(zone).toInstant().toEpochMilli()
        )
    }
    var executionMode by remember {
        mutableStateOf(
            existing?.executionMode ?: if (txType == TransactionType.EXPENSE) {
                RecurringExecutionMode.REMIND_ONLY
            } else {
                RecurringExecutionMode.AUTO_RECORD
            }
        )
    }
    var remindDaysBefore by remember { mutableIntStateOf(existing?.remindDaysBefore ?: 3) }
    var isTrial by remember { mutableStateOf(existing?.isTrial ?: false) }
    var trialEndMillis by remember {
        mutableLongStateOf(
            existing?.trialEndEpochMillis
                ?: LocalDate.now().plusDays(7).atTime(LocalTime.of(9, 0)).atZone(zone).toInstant().toEpochMilli()
        )
    }
    var tagsInput by remember { mutableStateOf(existing?.tags ?: "") }
    var enabled by remember { mutableStateOf(existing?.enabled ?: true) }
    var showMoreCurrencies by remember { mutableStateOf(false) }
    var showNextDatePicker by remember { mutableStateOf(false) }
    var showTrialDatePicker by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    val parsedPreviewMicros = remember(amountInput) { MoneyAmount.parseToMicros(amountInput) }
    val previewOverview = remember(parsedPreviewMicros, currencyCode, cycleType, defaultCurrency, exchangeRates) {
        if (parsedPreviewMicros != null && parsedPreviewMicros > 0L) {
            SubscriptionAnalytics.computeOverview(
                rules = listOf(
                    RecurringRuleEntity(
                        name = "preview",
                        type = TransactionType.EXPENSE,
                        amountMicros = parsedPreviewMicros,
                        currencyCode = currencyCode,
                        accountId = 1L,
                        cycleType = cycleType,
                        nextRunEpochMillis = System.currentTimeMillis()
                    )
                ),
                baseCurrency = defaultCurrency,
                rates = exchangeRates
            ).items.firstOrNull()
        } else {
            null
        }
    }

    YubraeDialog(
        onDismissRequest = onDismiss,
        title = if (existing == null) "新增周期订阅" else "编辑周期订阅",
        icon = Icons.Rounded.EventRepeat,
        confirmButton = {
            Button(
                onClick = {
                    val micros = MoneyAmount.parseToMicros(amountInput)
                    when {
                        name.trim().isEmpty() -> errorMsg = "请输入订阅名称"
                        selectedAccountId == 0L -> errorMsg = "请选择账户"
                        txType == TransactionType.TRANSFER && (toAccountId == null || toAccountId == selectedAccountId) ->
                            errorMsg = "请选择不同的转入账户"
                        micros == null || micros <= 0L -> errorMsg = "请输入有效金额"
                        else -> {
                            val effectiveTrial = isTrial && txType == TransactionType.EXPENSE
                            onSave(
                                RecurringRuleEntity(
                                    id = existing?.id ?: 0L,
                                    name = name.trim(),
                                    type = txType,
                                    amountMicros = micros,
                                    currencyCode = currencyCode,
                                    accountId = selectedAccountId,
                                    toAccountId = if (txType == TransactionType.TRANSFER) toAccountId else null,
                                    categoryId = if (txType == TransactionType.TRANSFER) null else selectedCategoryId,
                                    merchant = merchant.trim(),
                                    note = note.trim(),
                                    cycleType = cycleType,
                                    dayOfCycle = (dayOfCycleInput.toIntOrNull() ?: 1).coerceIn(1, 31),
                                    nextRunEpochMillis = nextRunMillis,
                                    enabled = enabled,
                                    remindDaysBefore = remindDaysBefore,
                                    executionMode = executionMode,
                                    isTrial = effectiveTrial,
                                    trialEndEpochMillis = if (effectiveTrial) trialEndMillis else null,
                                    lastRemindedCycleMillis = existing?.lastRemindedCycleMillis ?: 0L,
                                    tags = TagTextCodec.format(TagTextCodec.parse(tagsInput))
                                )
                            )
                        }
                    }
                },
                shape = RoundedCornerShape(12.dp)
            ) { Text("保存") }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                shape = RoundedCornerShape(12.dp)
            ) { Text("取消") }
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedTextField(
                value = name,
                onValueChange = {
                    name = it
                    errorMsg = null
                },
                label = { Text("订阅 / 账单名称") },
                placeholder = { Text("如 ChatGPT Plus、iCloud+ 2TB") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = kairoOutlinedTextFieldColors(),
                modifier = Modifier.fillMaxWidth()
            )

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(
                    TransactionType.EXPENSE to "支出",
                    TransactionType.INCOME to "收入",
                    TransactionType.TRANSFER to "转账"
                ).forEach { (type, label) ->
                    val isSelected = txType == type
                    FilterChip(
                        selected = isSelected,
                        onClick = {
                            txType = type
                            if (type != TransactionType.EXPENSE) {
                                isTrial = false
                            }
                            if (type != TransactionType.TRANSFER) {
                                selectedCategoryId = categories.firstOrNull { it.type == type && it.parentId == null }?.id
                            }
                        },
                        label = { Text(label) },
                        colors = kairoFilterChipColors(),
                        border = kairoFilterChipBorder(selected = isSelected)
                    )
                }
            }

            Text("扣款/入账账户", style = MaterialTheme.typography.labelMedium)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(accounts, key = { it.id }) { acc ->
                    val isSelected = selectedAccountId == acc.id
                    FilterChip(
                        selected = isSelected,
                        onClick = {
                            selectedAccountId = acc.id
                            currencyCode = acc.currencyCode
                        },
                        label = { Text("${acc.name}(${acc.currencyCode})") },
                        colors = kairoFilterChipColors(),
                        border = kairoFilterChipBorder(selected = isSelected)
                    )
                }
            }

            if (txType == TransactionType.TRANSFER) {
                Text("转入目标账户", style = MaterialTheme.typography.labelMedium)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(accounts.filter { it.id != selectedAccountId }, key = { it.id }) { acc ->
                        val isSelected = toAccountId == acc.id
                        FilterChip(
                            selected = isSelected,
                            onClick = { toAccountId = acc.id },
                            label = { Text("${acc.name}(${acc.currencyCode})") },
                            colors = kairoFilterChipColors(),
                            border = kairoFilterChipBorder(selected = isSelected)
                        )
                    }
                }
            }

            Text("订阅币种", style = MaterialTheme.typography.labelMedium)
            QuickCurrencySelectorRow(
                selectedCurrency = currencyCode,
                pinnedCurrencies = pinnedCurrencies,
                onSelectCurrency = { currencyCode = it },
                onOpenMore = { showMoreCurrencies = true }
            )

            OutlinedTextField(
                value = amountInput,
                onValueChange = {
                    amountInput = it
                    errorMsg = null
                },
                label = { Text("周期金额 ($currencyCode)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = kairoOutlinedTextFieldColors(),
                modifier = Modifier.fillMaxWidth()
            )

            if (previewOverview != null && previewOverview.needsBaseConversionHint) {
                Text(
                    text = "折合约 ${MoneyAmount.format(previewOverview.monthlyBaseMicros, defaultCurrency)}/月 · ${MoneyAmount.format(previewOverview.yearlyBaseMicros, defaultCurrency)}/年",
                    style = MaterialTheme.typography.labelSmall.tabular(),
                    color = MaterialTheme.colorScheme.primary
                )
            }

            if (txType != TransactionType.TRANSFER) {
                Text("分类", style = MaterialTheme.typography.labelMedium)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    categories.filter { it.type == txType && it.parentId == null }.forEach { cat ->
                        val isSelected = selectedCategoryId == cat.id
                        FilterChip(
                            selected = isSelected,
                            onClick = { selectedCategoryId = cat.id },
                            label = { Text(cat.name) },
                            colors = kairoFilterChipColors(),
                            border = kairoFilterChipBorder(selected = isSelected)
                        )
                    }
                }
            }

            Text("扣费周期", style = MaterialTheme.typography.labelMedium)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf(
                    RecurringScheduleCalculator.CYCLE_WEEKLY to "每周",
                    RecurringScheduleCalculator.CYCLE_MONTHLY to "每月",
                    RecurringScheduleCalculator.CYCLE_QUARTERLY to "每季度",
                    RecurringScheduleCalculator.CYCLE_SEMI_ANNUALLY to "每半年",
                    RecurringScheduleCalculator.CYCLE_YEARLY to "每年"
                ).forEach { (code, label) ->
                    val isSelected = cycleType == code
                    FilterChip(
                        selected = isSelected,
                        onClick = { cycleType = code },
                        label = { Text(label) },
                        colors = kairoFilterChipColors(),
                        border = kairoFilterChipBorder(selected = isSelected)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = dayOfCycleInput,
                    onValueChange = { dayOfCycleInput = it },
                    label = {
                        Text(
                            if (cycleType == RecurringScheduleCalculator.CYCLE_WEEKLY) "周几(1-7)" else "扣款日(1-31)"
                        )
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    colors = kairoOutlinedTextFieldColors(),
                    modifier = Modifier.weight(1f)
                )
                OutlinedButton(
                    onClick = { showNextDatePicker = true },
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                    modifier = Modifier
                        .weight(1.25f)
                        .padding(top = 6.dp)
                ) {
                    Icon(Icons.Rounded.CalendarMonth, null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = KairoFormats.formatDate(nextRunMillis),
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // 续费提醒与执行方式
            Text("到期处理方式", style = MaterialTheme.typography.labelMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(
                    RecurringExecutionMode.REMIND_ONLY to "仅提醒待确认",
                    RecurringExecutionMode.AUTO_RECORD to "到期自动入账"
                ).forEach { (mode, label) ->
                    val isSelected = executionMode == mode
                    FilterChip(
                        selected = isSelected,
                        onClick = { executionMode = mode },
                        label = { Text(label) },
                        colors = kairoFilterChipColors(),
                        border = kairoFilterChipBorder(selected = isSelected)
                    )
                }
            }
            Text(
                text = if (executionMode == RecurringExecutionMode.REMIND_ONLY) {
                    "推荐：避免与自动记账重复录单，到期后一键选择已续费、仅顺延或不续了。"
                } else {
                    "到期时后台自动生成一笔流水并推进下期（试用期内不会自动扣款）。"
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Text("提前预警通知", style = MaterialTheme.typography.labelMedium)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf(
                    RecurringScheduleCalculator.REMIND_DISABLED to "不提醒",
                    0 to "当天",
                    1 to "提前1天",
                    3 to "提前3天",
                    7 to "提前7天"
                ).forEach { (days, label) ->
                    val isSelected = remindDaysBefore == days
                    FilterChip(
                        selected = isSelected,
                        onClick = { remindDaysBefore = days },
                        label = { Text(label) },
                        leadingIcon = if (days == RecurringScheduleCalculator.REMIND_DISABLED) {
                            { Icon(Icons.Rounded.NotificationsOff, null, modifier = Modifier.size(15.dp)) }
                        } else {
                            null
                        },
                        colors = kairoFilterChipColors(),
                        border = kairoFilterChipBorder(selected = isSelected)
                    )
                }
            }

            if (txType == TransactionType.EXPENSE) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("正在免费试用", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            text = "试用到期前强预警，防止忘记取消被扣费",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(checked = isTrial, onCheckedChange = { isTrial = it })
                }

                if (isTrial) {
                    OutlinedButton(
                        onClick = { showTrialDatePicker = true },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.WarningAmber, null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("试用到期日：${KairoFormats.formatDate(trialEndMillis)}")
                    }
                }
            }

            // 标签与归属备注
            Text("标签 / 归属渠道（可选）", style = MaterialTheme.typography.labelMedium)
            if (tags.isNotEmpty()) {
                val selectedSet = remember(tagsInput) { TagTextCodec.parse(tagsInput).toSet() }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(tags.take(16), key = { it.id }) { tag ->
                        val active = tag.name in selectedSet
                        TagBadgeChip(
                            name = tag.name,
                            colorHex = tag.colorHex,
                            selected = active,
                            iconKey = tag.icon,
                            onClick = {
                                val updated = if (active) {
                                    TagTextCodec.parse(tagsInput).filterNot { it == tag.name }
                                } else {
                                    TagTextCodec.parse(tagsInput) + tag.name
                                }
                                tagsInput = TagTextCodec.format(updated)
                            }
                        )
                    }
                }
            }
            OutlinedTextField(
                value = tagsInput,
                onValueChange = { tagsInput = it },
                label = { Text("自定义标签（逗号分隔）") },
                placeholder = { Text("如 AI, 美区AppleID, 共享3人") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = kairoOutlinedTextFieldColors(),
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = merchant,
                onValueChange = { merchant = it },
                label = { Text("商户 / 平台（可选）") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = kairoOutlinedTextFieldColors(),
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = note,
                onValueChange = { note = it },
                label = { Text("备注 / 取消入口说明（可选）") },
                placeholder = { Text("如 App Store 订阅 / 支付宝免密代扣") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = kairoOutlinedTextFieldColors(),
                modifier = Modifier.fillMaxWidth()
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("启用该订阅", style = MaterialTheme.typography.bodyMedium)
                Switch(checked = enabled, onCheckedChange = { enabled = it })
            }

            errorMsg?.let {
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
        }
    }

    if (showMoreCurrencies) {
        CurrencyPickerDialog(
            selectedCode = currencyCode,
            pinnedCodes = pinnedCurrencies,
            onSelect = { currencyCode = it },
            onDismiss = { showMoreCurrencies = false }
        )
    }

    if (showNextDatePicker) {
        val currentLocal = Instant.ofEpochMilli(nextRunMillis).atZone(zone).toLocalDate()
        YubraeCalendarDatePickerDialog(
            initialDate = currentLocal,
            title = "选择下次扣款日期",
            onSelectDate = { pickedDate ->
                nextRunMillis = pickedDate.atTime(LocalTime.of(9, 0)).atZone(zone).toInstant().toEpochMilli()
                if (cycleType != RecurringScheduleCalculator.CYCLE_WEEKLY) {
                    dayOfCycleInput = pickedDate.dayOfMonth.toString()
                }
            },
            onDismiss = { showNextDatePicker = false }
        )
    }

    if (showTrialDatePicker) {
        val currentLocal = Instant.ofEpochMilli(trialEndMillis).atZone(zone).toLocalDate()
        YubraeCalendarDatePickerDialog(
            initialDate = currentLocal,
            title = "选择试用到期日期",
            onSelectDate = { pickedDate ->
                trialEndMillis = pickedDate.atTime(LocalTime.of(9, 0)).atZone(zone).toInstant().toEpochMilli()
            },
            onDismiss = { showTrialDatePicker = false }
        )
    }
}
