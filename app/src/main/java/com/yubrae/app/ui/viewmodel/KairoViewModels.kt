package com.yubrae.app.ui.viewmodel

import android.content.Context
import android.util.Base64
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.room.withTransaction
import com.yubrae.app.AppContainer
import com.yubrae.app.BuildConfig
import com.yubrae.app.capture.LlmBillParser
import com.yubrae.app.capture.SmartInputParser
import com.yubrae.app.capture.rules.CloudRuleStatus
import com.yubrae.app.capture.rules.CloudRuleUpdateResult
import com.yubrae.app.core.contract.BudgetProgress
import com.yubrae.app.core.contract.CategoryStat
import com.yubrae.app.core.contract.ConversionPreview
import com.yubrae.app.core.contract.DevicePermissionReport
import com.yubrae.app.core.contract.ImportPreview
import com.yubrae.app.core.contract.MonthlyPoint
import com.yubrae.app.core.contract.NetWorthPoint
import com.yubrae.app.core.contract.NetWorthSummary
import com.yubrae.app.core.contract.ParsedBillDraft
import com.yubrae.app.core.contract.RateQuote
import com.yubrae.app.core.contract.RecordTransactionRequest
import com.yubrae.app.core.contract.RemoteBackupFile
import com.yubrae.app.core.contract.TagStat
import com.yubrae.app.core.contract.TrendBucketPoint
import com.yubrae.app.core.model.CurrencyCatalog
import com.yubrae.app.core.model.MoneyAmount
import com.yubrae.app.data.db.AccountAliasEntity
import com.yubrae.app.data.db.AccountEntity
import com.yubrae.app.data.db.AccountGroup
import com.yubrae.app.data.db.BudgetEntity
import com.yubrae.app.data.db.CaptureChannel
import com.yubrae.app.data.db.CategoryEntity
import com.yubrae.app.data.db.DebtDirection
import com.yubrae.app.data.db.DebtRecordEntity
import com.yubrae.app.data.db.DebtStatus
import com.yubrae.app.data.db.ExchangeRateEntity
import com.yubrae.app.data.db.InstallmentPlanEntity
import com.yubrae.app.data.db.LedgerEntity
import com.yubrae.app.data.db.ParseRuleEntity
import com.yubrae.app.data.db.RawCaptureLogEntity
import com.yubrae.app.data.db.RecurringRuleEntity
import com.yubrae.app.data.db.ReimburseStatus
import com.yubrae.app.data.db.StatsGranularity
import com.yubrae.app.data.db.TagEntity
import com.yubrae.app.data.db.TagTextCodec
import com.yubrae.app.data.db.TransactionEntity
import com.yubrae.app.data.db.TransactionStatus
import com.yubrae.app.data.db.TransactionType
import com.yubrae.app.data.prefs.AppSettings
import com.yubrae.app.data.prefs.CustomAssetGroup
import com.yubrae.app.data.prefs.normalizeAccountAssetGroupOverrides
import com.yubrae.app.data.prefs.normalizeAssetGroupTitleOverrides
import com.yubrae.app.data.prefs.normalizeCustomAssetGroups
import com.yubrae.app.domain.LedgerAnalytics
import com.yubrae.app.domain.PresetCatalog
import com.yubrae.app.domain.RecurringScheduleCalculator
import com.yubrae.app.domain.SubscriptionAnalytics
import com.yubrae.app.domain.SubscriptionOverview
import com.yubrae.app.ui.components.KairoIcons
import com.yubrae.app.update.AppUpdateInfo
import com.yubrae.app.update.AppUpdateManager
import com.yubrae.app.update.UpdateCheckResult
import com.yubrae.app.update.UpdateUiState
import com.yubrae.app.widget.KairoWidgetUpdater
import java.io.File
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.DayOfWeek
import java.time.temporal.TemporalAdjusters
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import kotlin.math.abs

@Immutable
data class TransactionFilters(
    val yearMonth: YearMonth = YearMonth.now(),
    val query: String = "",
    val currencyFilter: String = "ALL",
    val accountIdFilter: Long? = null,
    val channelFilter: String = "ALL",
    val pendingExpanded: Boolean = false,
    val categoryIdFilter: Long? = null,
    val reimburseFilter: String = "ALL",
    val minAmountMicros: Long? = null,
    val maxAmountMicros: Long? = null,
    val tagFilter: String? = null
)

@Immutable
data class DayTransactionGroup(
    val date: LocalDate,
    val transactions: List<TransactionEntity>,
    val dayExpenseBaseMicros: Long,
    val dayIncomeBaseMicros: Long
)

@Immutable
data class TransactionsUiState(
    val filters: TransactionFilters = TransactionFilters(),
    val baseCurrency: String = CurrencyCatalog.DEFAULT_BASE_CURRENCY,
    val monthExpenseBaseMicros: Long = 0L,
    val monthIncomeBaseMicros: Long = 0L,
    val monthBalanceBaseMicros: Long = 0L,
    val monthForeignCurrencySummaries: List<Triple<String, Long, Long>> = emptyList(),
    val groupedDays: List<DayTransactionGroup> = emptyList(),
    val pendingTransactions: List<TransactionEntity> = emptyList(),
    val pendingCount: Int = 0,
    val baseAmountByTxId: Map<Long, Long> = emptyMap(),
    val monthDiscountBaseMicros: Long = 0L,
    val monthFeeBaseMicros: Long = 0L,
    val monthDiscountCount: Int = 0,
    val monthFeeCount: Int = 0,
    val refundedAmountByOrigTxId: Map<Long, Long> = emptyMap()
)

private class ForeignCurrencySummaryAcc(
    var expOrigMicros: Long = 0L,
    var incOrigMicros: Long = 0L,
    var expBaseMicros: Long = 0L,
    var incBaseMicros: Long = 0L
)

internal fun aggregateForeignCurrencySummaries(
    transactions: List<TransactionEntity>,
    baseCurrency: String,
    baseAmountByTxId: Map<Long, Long> = emptyMap(),
    rates: List<ExchangeRateEntity> = emptyList()
): List<Triple<String, Long, Long>> {
    val normalizedBase = LedgerAnalytics.normalizeCurrency(baseCurrency)
    val byCode = HashMap<String, ForeignCurrencySummaryAcc>()
    val rateCache = HashMap<String, Long>()
    for (tx in transactions) {
        if (tx.status != TransactionStatus.CONFIRMED || tx.excludeFromStats) continue
        val code = LedgerAnalytics.normalizeCurrency(tx.origCurrency)
        if (code == normalizedBase) continue
        val baseMicros = baseAmountByTxId[tx.id] ?: run {
            val rate = rateCache.getOrPut(code) {
                resolveExchangeRateFromList(code, normalizedBase, rates)
            }
            MoneyAmount.convert(tx.origAmountMicros, rate)
        }
        val acc = byCode.getOrPut(code) { ForeignCurrencySummaryAcc() }
        when {
            tx.type == TransactionType.EXPENSE -> {
                acc.expOrigMicros += tx.origAmountMicros
                acc.expBaseMicros += baseMicros
            }
            tx.type == TransactionType.INCOME && tx.refundOfTxId != null -> {
                acc.expOrigMicros -= tx.origAmountMicros
                acc.expBaseMicros -= baseMicros
            }
            tx.type == TransactionType.INCOME -> {
                acc.incOrigMicros += tx.origAmountMicros
                acc.incBaseMicros += baseMicros
            }
        }
    }
    return byCode.entries
        .mapNotNull { (code, acc) ->
            val finalExpOrig = acc.expOrigMicros.coerceAtLeast(0L)
            val finalIncOrig = acc.incOrigMicros.coerceAtLeast(0L)
            if (finalExpOrig == 0L && finalIncOrig == 0L) return@mapNotNull null
            val totalBaseVolume = acc.expBaseMicros.coerceAtLeast(0L) + acc.incBaseMicros.coerceAtLeast(0L)
            Triple(code, finalExpOrig, finalIncOrig) to totalBaseVolume
        }
        .sortedWith(
            compareByDescending<Pair<Triple<String, Long, Long>, Long>> { it.second }
                .thenByDescending { it.first.second + it.first.third }
                .thenBy { it.first.first }
        )
        .map { it.first }
}

internal fun resolveExchangeRateFromList(
    fromCurrency: String,
    toCurrency: String,
    rates: List<ExchangeRateEntity>
): Long {
    val from = LedgerAnalytics.normalizeCurrency(fromCurrency)
    val to = LedgerAnalytics.normalizeCurrency(toCurrency)
    if (from == to) return MoneyAmount.RATE_SCALE

    val direct = rates
        .filter { it.baseCurrency.equals(from, true) && it.targetCurrency.equals(to, true) }
        .maxByOrNull { it.date + "_" + it.updatedAt }
    if (direct != null) return direct.rateMicros

    val inverse = rates
        .filter { it.baseCurrency.equals(to, true) && it.targetCurrency.equals(from, true) }
        .maxByOrNull { it.date + "_" + it.updatedAt }
    if (inverse != null) return MoneyAmount.invertRate(inverse.rateMicros)

    val cny = CurrencyCatalog.DEFAULT_BASE_CURRENCY
    val fromToCny = if (from == cny) MoneyAmount.RATE_SCALE else {
        rates.filter { it.baseCurrency.equals(from, true) && it.targetCurrency.equals(cny, true) }
            .maxByOrNull { it.date + "_" + it.updatedAt }?.rateMicros
            ?: rates.filter { it.baseCurrency.equals(cny, true) && it.targetCurrency.equals(from, true) }
                .maxByOrNull { it.date + "_" + it.updatedAt }?.let { MoneyAmount.invertRate(it.rateMicros) }
            ?: CurrencyCatalog.find(from).fallbackRateToCnyMicros
    }
    val toToCny = if (to == cny) MoneyAmount.RATE_SCALE else {
        rates.filter { it.baseCurrency.equals(to, true) && it.targetCurrency.equals(cny, true) }
            .maxByOrNull { it.date + "_" + it.updatedAt }?.rateMicros
            ?: rates.filter { it.baseCurrency.equals(cny, true) && it.targetCurrency.equals(to, true) }
                .maxByOrNull { it.date + "_" + it.updatedAt }?.let { MoneyAmount.invertRate(it.rateMicros) }
            ?: CurrencyCatalog.find(to).fallbackRateToCnyMicros
    }
    return MoneyAmount.crossRate(fromToCny, toToCny)
}

internal fun computeRefundedAmountByOrigTxId(
    transactions: List<TransactionEntity>,
    rates: List<ExchangeRateEntity>
): Map<Long, Long> {
    if (transactions.isEmpty()) return emptyMap()
    val confirmedRefunds = transactions.filter { tx ->
        tx.type == TransactionType.INCOME &&
            tx.refundOfTxId != null &&
            tx.status == TransactionStatus.CONFIRMED &&
            tx.origAmountMicros > 0L
    }
    if (confirmedRefunds.isEmpty()) return emptyMap()

    val targetIds = confirmedRefunds.mapNotNullTo(HashSet(confirmedRefunds.size)) { it.refundOfTxId }
    val origCurrencyByTxId = HashMap<Long, String>(targetIds.size)
    for (tx in transactions) {
        if (tx.id in targetIds) {
            origCurrencyByTxId[tx.id] = tx.origCurrency
        }
    }

    val totals = HashMap<Long, Long>(targetIds.size)
    val rateCache = HashMap<Pair<String, String>, Long>()
    for (refundTx in confirmedRefunds) {
        val origTxId = refundTx.refundOfTxId ?: continue
        val refundOrigMicros = refundTx.origAmountMicros
        val origCurrencyRaw = origCurrencyByTxId[origTxId]
        val convertedMicros = if (origCurrencyRaw == null ||
            refundTx.origCurrency.equals(origCurrencyRaw, ignoreCase = true)
        ) {
            refundOrigMicros
        } else {
            val from = LedgerAnalytics.normalizeCurrency(refundTx.origCurrency)
            val to = LedgerAnalytics.normalizeCurrency(origCurrencyRaw)
            if (from == to) {
                refundOrigMicros
            } else {
                val rate = rateCache.getOrPut(from to to) {
                    resolveExchangeRateFromList(from, to, rates)
                }
                MoneyAmount.convert(refundOrigMicros, rate)
            }
        }
        if (convertedMicros > 0L) {
            totals[origTxId] = (totals[origTxId] ?: 0L) + convertedMicros
        }
    }
    return totals
}

internal fun matchesTransactionSearchQuery(
    tx: TransactionEntity,
    query: String,
    categoryById: Map<Long, CategoryEntity>,
    accountById: Map<Long, AccountEntity>
): Boolean {
    val queryLower = query.trim().lowercase()
    if (queryLower.isEmpty()) return true

    val category = tx.categoryId?.let { categoryById[it] }
    val parentCategory = category?.parentId?.let { categoryById[it] }
    val fallbackTypeLabel = if (tx.categoryId == null) {
        when (tx.type) {
            TransactionType.TRANSFER -> "转账"
            TransactionType.ADJUST -> "余额校准"
            else -> ""
        }
    } else {
        ""
    }
    val fromAccountName = accountById[tx.accountId]?.name
    val toAccountName = tx.toAccountId?.let { accountById[it]?.name }

    return tx.merchant.lowercase().contains(queryLower) ||
        tx.note.lowercase().contains(queryLower) ||
        tx.tags.lowercase().contains(queryLower) ||
        (category != null && PresetCatalog.matches(category, queryLower)) ||
        (parentCategory != null && PresetCatalog.matches(parentCategory, queryLower)) ||
        (fallbackTypeLabel.isNotEmpty() && fallbackTypeLabel.lowercase().contains(queryLower)) ||
        (fromAccountName?.lowercase()?.contains(queryLower) == true) ||
        (toAccountName?.lowercase()?.contains(queryLower) == true)
}

@Immutable
data class AssetsUiState(
    val displayCurrency: String = CurrencyCatalog.DEFAULT_BASE_CURRENCY,
    val showArchived: Boolean = false,
    val netWorth: NetWorthSummary = NetWorthSummary(
        displayCurrency = CurrencyCatalog.DEFAULT_BASE_CURRENCY,
        totalAssetsMicros = 0L,
        totalLiabilitiesMicros = 0L,
        netWorthMicros = 0L,
        accountConvertedBalances = emptyMap()
    ),
    val groupedAccounts: Map<String, List<AccountEntity>> = emptyMap(),
    val pendingReimburseMicros: Long = 0L,
    val reimbursedMicros: Long = 0L,
    val debtPayableMicros: Long = 0L,
    val debtReceivableMicros: Long = 0L,
    val investTotalMicros: Long = 0L,
    val investProfitMicros: Long = 0L,
    val hiddenAccountIds: Set<Long> = emptySet(),
    val hiddenModules: Set<String> = emptySet(),
    val isLoading: Boolean = false,
    val debtReceivableIncludedMicros: Long = 0L,
    val debtPayableIncludedMicros: Long = 0L
)

private data class AssetsRawSources(
    val accounts: List<AccountEntity>,
    val transactions: List<TransactionEntity>,
    val debts: List<DebtRecordEntity>,
    val rates: List<ExchangeRateEntity>,
    val settings: AppSettings
)

@Immutable
data class StatsUiState(
    val selectedMonth: YearMonth = YearMonth.now(),
    val displayCurrency: String = CurrencyCatalog.DEFAULT_BASE_CURRENCY,
    val selectedType: String = TransactionType.EXPENSE,
    val granularity: String = StatsGranularity.MONTHLY,
    val anchorDateMillis: Long = System.currentTimeMillis(),
    val customStartMillis: Long? = null,
    val customEndMillis: Long? = null,
    val monthlyTrend: List<MonthlyPoint> = emptyList(),
    val trendBuckets: List<TrendBucketPoint> = emptyList(),
    val netWorthHistory: List<NetWorthPoint> = emptyList(),
    val categoryStats: List<CategoryStat> = emptyList(),
    val tagStats: List<TagStat> = emptyList(),
    val budgetProgressList: List<BudgetProgress> = emptyList(),
    val totalCategoryAmountMicros: Long = 0L,
    val isLoading: Boolean = false,
    val periodDiscountBaseMicros: Long = 0L,
    val periodFeeBaseMicros: Long = 0L,
    val periodDiscountCount: Int = 0,
    val periodFeeCount: Int = 0
)

private data class StatsInputSnapshot(
    val txs: List<TransactionEntity>,
    val tags: List<TagEntity>,
    val budgets: List<BudgetEntity>,
    val rates: List<ExchangeRateEntity>
)

private data class StatsQueryParams(
    val month: YearMonth,
    val displayCurrency: String,
    val type: String,
    val granularity: String,
    val anchorDateMillis: Long,
    val customStartMillis: Long?,
    val customEndMillis: Long?,
    val activeLedgerId: Long
)

data class SandboxTestUiState(
    val isRunning: Boolean = false,
    val hasResult: Boolean = false,
    val draft: ParsedBillDraft? = null,
    val errorMessage: String? = null
)

data class CsvImportDialogState(
    val fileName: String = "",
    val bytes: ByteArray? = null,
    val preview: ImportPreview? = null,
    val isProcessing: Boolean = false,
    val error: String? = null
)

internal fun ParsedBillDraft.smartInputError(accounts: List<AccountEntity>): String? {
    if (origAmountMicros <= 0L) return "请输入有效金额"
    if (type == TransactionType.TRANSFER) {
        if (accounts.count { !it.archived } < 2) return "转账需要两个可用账户"
        if (accounts.none { it.id == accountId && !it.archived }) return "请选择转出账户"
        if (accounts.none { it.id == toAccountId && !it.archived }) return "请选择转入账户"
        if (accountId == toAccountId) return "转入账户和转出账户不能相同"
    } else if (accounts.none { !it.archived && (accountId == null || it.id == accountId) }) {
        return "请选择可用账户"
    }
    return null
}

internal fun ParsedBillDraft.toSmartInputRequest(
    accounts: List<AccountEntity>,
    ledgerId: Long,
    attachmentPath: String?
): RecordTransactionRequest {
    smartInputError(accounts)?.let { throw IllegalArgumentException(it) }
    return RecordTransactionRequest(
        type = type,
        timestamp = timestamp,
        origAmountMicros = origAmountMicros,
        origCurrency = origCurrency,
        accountId = accountId ?: accounts.first { !it.archived }.id,
        manualAccountAmountMicros = manualAccountAmountMicros,
        toAccountId = toAccountId.takeIf { type == TransactionType.TRANSFER },
        categoryId = categoryId.takeUnless { type == TransactionType.TRANSFER },
        merchant = merchant,
        note = note,
        tags = tags,
        sourceType = if (attachmentPath != null) CaptureChannel.AI else CaptureChannel.MANUAL,
        status = TransactionStatus.CONFIRMED,
        ledgerId = ledgerId,
        attachmentPaths = attachmentPath.orEmpty()
    )
}

@OptIn(ExperimentalCoroutinesApi::class)
class KairoMainViewModel(
    private val container: AppContainer
) : ViewModel() {

    private val ledgerService = container.requireLedgerService()
    private val rateProvider = container.requireExchangeRateProvider()
    private val captureEngine = container.requireCaptureEngine()
    private val billImporter = container.requireBillImporter()
    private val cloudSyncService = container.requireCloudSyncService()
    private val cloudRuleRepository = container.cloudRuleRepository
    private val settingsStore = container.settingsStore
    private val llmBillParser = LlmBillParser(container.okHttpClient)
    private val smartInputParser = SmartInputParser(llmBillParser = llmBillParser)

    private val _snackbarEvents = MutableSharedFlow<String>(extraBufferCapacity = 24)
    val snackbarEvents: SharedFlow<String> = _snackbarEvents.asSharedFlow()

    val settings: StateFlow<AppSettings> = settingsStore.settingsFlow
        .stateIn(viewModelScope, SharingStarted.Lazily, AppSettings())

    val ledgers: StateFlow<List<LedgerEntity>> = ledgerService.observeLedgers()
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    val debts: StateFlow<List<DebtRecordEntity>> = ledgerService.observeDebts()
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    val installments: StateFlow<List<InstallmentPlanEntity>> = ledgerService.observeInstallments()
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    val pendingReimburseCount: StateFlow<Int> = ledgerService.observeTransactions()
        .map { txs -> txs.count { it.reimburseStatus == ReimburseStatus.PENDING } }
        .distinctUntilChanged()
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Lazily, 0)

    val openDebtCount: StateFlow<Int> = debts
        .map { list -> list.count { it.status == DebtStatus.OPEN } }
        .distinctUntilChanged()
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Lazily, 0)

    val activeAccounts: StateFlow<List<AccountEntity>> = ledgerService.observeActiveAccounts()
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    val allAccounts: StateFlow<List<AccountEntity>> = ledgerService.observeAllAccounts()
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    val categories: StateFlow<List<CategoryEntity>> = ledgerService.observeCategories()
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    val tags: StateFlow<List<TagEntity>> = ledgerService.observeTags()
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    val allTransactions: StateFlow<List<TransactionEntity>> = ledgerService.observeTransactions()
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    val pendingTransactions: StateFlow<List<TransactionEntity>> = ledgerService.observePendingTransactions()
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    val pendingCount: StateFlow<Int> = ledgerService.observePendingCount()
        .stateIn(viewModelScope, SharingStarted.Lazily, 0)

    val exchangeRates: StateFlow<List<ExchangeRateEntity>> = rateProvider.observeRates()
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    val accountAliases: StateFlow<List<AccountAliasEntity>> = captureEngine.observeAccountAliases()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val parseRules: StateFlow<List<ParseRuleEntity>> = captureEngine.observeParseRules()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val captureLogs: StateFlow<List<RawCaptureLogEntity>> = captureEngine.observeCaptureLogs(200)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val budgets: StateFlow<List<BudgetEntity>> = ledgerService.observeBudgets()
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    val recurringRules: StateFlow<List<RecurringRuleEntity>> = ledgerService.observeRecurringRules()
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    val subscriptionOverview: StateFlow<SubscriptionOverview> = combine(
        recurringRules,
        exchangeRates,
        settings
    ) { rules, rates, appSettings ->
        SubscriptionAnalytics.computeOverview(
            rules = rules,
            baseCurrency = appSettings.baseCurrency,
            rates = rates
        )
    }
        .flowOn(Dispatchers.Default)
        .stateIn(
            viewModelScope,
            SharingStarted.Lazily,
            SubscriptionOverview(
                baseCurrency = CurrencyCatalog.DEFAULT_BASE_CURRENCY,
                items = emptyList(),
                warningItems = emptyList(),
                monthlyExpenseBaseMicros = 0L,
                yearlyExpenseBaseMicros = 0L,
                remainingThisMonthExpenseBaseMicros = 0L,
                activeExpenseCount = 0,
                activeOtherTypeCount = 0,
                trialCount = 0,
                warningCount = 0,
                pausedCount = 0,
                dueAutoRecordCount = 0,
                allTags = emptyList()
            )
        )

    val upcomingRecurringCount: StateFlow<Int> = recurringRules
        .map { rules -> rules.count { RecurringScheduleCalculator.isUpcomingWarning(it) } }
        .distinctUntilChanged()
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Lazily, 0)

    // Tab 1: Transactions filters & derived state
    private val _txFilters = MutableStateFlow(TransactionFilters())

    val transactionsUiState: StateFlow<TransactionsUiState> = combine(
        allTransactions,
        pendingTransactions,
        combine(allAccounts, categories) { accs, cats -> accs to cats },
        exchangeRates,
        combine(_txFilters, settings) { filters, appSettings -> filters to appSettings }
    ) { transactions, pending, (accounts, allCategories), rates, (filters, appSettings) ->
        val categoryById = allCategories.associateBy { it.id }
        val accountById = accounts.associateBy { it.id }
        val base = appSettings.baseCurrency
        val zone = ZoneId.systemDefault()
        val monthStart = filters.yearMonth.atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val monthEnd = filters.yearMonth.plusMonths(1).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli() - 1L
        val ledgerFilterId = appSettings.activeLedgerId

        val childrenByParent = HashMap<Long, MutableSet<Long>>()
        for (cat in allCategories) {
            val pid = cat.parentId ?: continue
            childrenByParent.getOrPut(pid) { HashSet() }.add(cat.id)
        }
        val targetCatIds = filters.categoryIdFilter?.let { filterId ->
            HashSet<Long>().apply {
                add(filterId)
                childrenByParent[filterId]?.let { addAll(it) }
            }
        }

        val baseAmountByTxId = HashMap<Long, Long>(64)
        for (tx in pending) {
            baseAmountByTxId[tx.id] = convertTxToDisplayBase(tx, base, rates)
        }

        val inMonthLedger = transactions.filter { tx ->
            tx.timestamp in monthStart..monthEnd && (ledgerFilterId <= 0L || tx.ledgerId == ledgerFilterId)
        }
        var monthExpense = 0L
        var monthIncome = 0L
        var monthDiscount = 0L
        var monthFee = 0L
        var monthDiscountCount = 0
        var monthFeeCount = 0
        val origToBaseRateCache = HashMap<String, Long>()
        for (tx in inMonthLedger) {
            val baseMicros = baseAmountByTxId.getOrPut(tx.id) {
                convertTxToDisplayBase(tx, base, rates)
            }
            if (tx.status == TransactionStatus.CONFIRMED) {
                if (tx.discountAmountMicros > 0L) {
                    monthDiscount += convertOrigAmountToDisplay(
                        amountMicros = tx.discountAmountMicros,
                        origCurrency = tx.origCurrency,
                        displayCurrency = base,
                        rates = rates,
                        rateCache = origToBaseRateCache
                    )
                    monthDiscountCount++
                }
                if (tx.feeAmountMicros > 0L) {
                    monthFee += convertOrigAmountToDisplay(
                        amountMicros = tx.feeAmountMicros,
                        origCurrency = tx.origCurrency,
                        displayCurrency = base,
                        rates = rates,
                        rateCache = origToBaseRateCache
                    )
                    monthFeeCount++
                }
                if (!tx.excludeFromStats) {
                    when (tx.type) {
                        TransactionType.EXPENSE -> monthExpense += baseMicros
                        TransactionType.INCOME -> {
                            if (tx.refundOfTxId != null) {
                                monthExpense -= baseMicros
                            } else {
                                monthIncome += baseMicros
                            }
                        }
                    }
                }
            }
        }
        monthExpense = monthExpense.coerceAtLeast(0L)
        val monthForeignCurrencySummaries = aggregateForeignCurrencySummaries(
            transactions = inMonthLedger,
            baseCurrency = base,
            baseAmountByTxId = baseAmountByTxId,
            rates = rates
        )

        val filtered = inMonthLedger.filter { tx ->
            val matchCurrency = filters.currencyFilter == "ALL" ||
                tx.origCurrency.equals(filters.currencyFilter, ignoreCase = true) ||
                tx.accountCurrency.equals(filters.currencyFilter, ignoreCase = true)
            val matchAccount = filters.accountIdFilter == null ||
                tx.accountId == filters.accountIdFilter ||
                tx.toAccountId == filters.accountIdFilter
            val matchChannel = filters.channelFilter == "ALL" || tx.sourceType == filters.channelFilter
            val matchCat = targetCatIds == null || tx.categoryId in targetCatIds
            val matchReimburse = filters.reimburseFilter == "ALL" || tx.reimburseStatus == filters.reimburseFilter
            val matchAmount = if (filters.minAmountMicros != null || filters.maxAmountMicros != null) {
                val baseAmt = abs(baseAmountByTxId[tx.id] ?: convertTxToDisplayBase(tx, base, rates))
                (filters.minAmountMicros == null || baseAmt >= filters.minAmountMicros) &&
                    (filters.maxAmountMicros == null || baseAmt <= filters.maxAmountMicros)
            } else {
                true
            }
            val matchQuery = matchesTransactionSearchQuery(tx, filters.query, categoryById, accountById)
            val matchTag = filters.tagFilter == null || filters.tagFilter in TagTextCodec.parse(tx.tags)
            matchCurrency && matchAccount && matchChannel && matchCat && matchReimburse && matchAmount && matchQuery && matchTag
        }

        val groupedDays = filtered
            .groupBy { Instant.ofEpochMilli(it.timestamp).atZone(zone).toLocalDate() }
            .entries
            .sortedByDescending { it.key }
            .map { (date, dayTxs) ->
                var dayExp = 0L
                var dayInc = 0L
                dayTxs.forEach { tx ->
                    if (tx.status == TransactionStatus.CONFIRMED && !tx.excludeFromStats) {
                        val amt = baseAmountByTxId[tx.id] ?: convertTxToDisplayBase(tx, base, rates)
                        when {
                            tx.type == TransactionType.EXPENSE -> dayExp += amt
                            tx.type == TransactionType.INCOME && tx.refundOfTxId != null -> dayExp -= amt
                            tx.type == TransactionType.INCOME -> dayInc += amt
                        }
                    }
                }
                DayTransactionGroup(
                    date = date,
                    transactions = dayTxs.sortedByDescending { it.timestamp },
                    dayExpenseBaseMicros = dayExp.coerceAtLeast(0L),
                    dayIncomeBaseMicros = dayInc
                )
            }

        val refundedAmountByOrigTxId = computeRefundedAmountByOrigTxId(transactions, rates)

        TransactionsUiState(
            filters = filters,
            baseCurrency = base,
            monthExpenseBaseMicros = monthExpense,
            monthIncomeBaseMicros = monthIncome,
            monthBalanceBaseMicros = monthIncome - monthExpense,
            monthForeignCurrencySummaries = monthForeignCurrencySummaries,
            groupedDays = groupedDays,
            pendingTransactions = pending,
            pendingCount = pending.size,
            baseAmountByTxId = baseAmountByTxId,
            monthDiscountBaseMicros = monthDiscount,
            monthFeeBaseMicros = monthFee,
            monthDiscountCount = monthDiscountCount,
            monthFeeCount = monthFeeCount,
            refundedAmountByOrigTxId = refundedAmountByOrigTxId
        )
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Lazily, TransactionsUiState())

    // Tab 2: Assets state
    private val _assetsDisplayCurrency = MutableStateFlow<String?>(null)
    private val _showArchivedAccounts = MutableStateFlow(false)

    val assetsUiState: StateFlow<AssetsUiState> = combine(
        combine(
            allAccounts,
            allTransactions,
            debts,
            exchangeRates,
            settings,
            ::AssetsRawSources
        ),
        _assetsDisplayCurrency,
        _showArchivedAccounts
    ) { sources, chosenCurrency, showArchived ->
        Triple(sources, chosenCurrency ?: sources.settings.baseCurrency, showArchived)
    }
        .distinctUntilChanged()
        .flatMapLatest { (sources, displayCurrency, showArchived) ->
            flow {
                val summary = runCatching {
                    withContext(Dispatchers.IO) { ledgerService.computeNetWorth(displayCurrency) }
                }.getOrElse {
                    NetWorthSummary(displayCurrency, 0L, 0L, 0L, emptyMap())
                }
                val accounts = sources.accounts
                val rates = sources.rates
                val txs = sources.transactions
                val visible = if (showArchived) accounts else accounts.filter { !it.archived }
                val grouped = visible.groupBy { it.groupType }

                var pendingReimburse = 0L
                var reimbursed = 0L
                for (tx in txs) {
                    when (tx.reimburseStatus) {
                        ReimburseStatus.PENDING -> pendingReimburse += convertTxToDisplayBase(tx, displayCurrency, rates)
                        ReimburseStatus.REIMBURSED -> reimbursed += convertTxToDisplayBase(tx, displayCurrency, rates)
                    }
                }

                var debtPayable = 0L
                var debtReceivable = 0L
                var debtPayableIncluded = 0L
                var debtReceivableIncluded = 0L
                for (debt in sources.debts) {
                    if (debt.status != DebtStatus.OPEN) continue
                    val remaining = (debt.amountMicros - debt.settledAmountMicros).coerceAtLeast(0L)
                    if (remaining <= 0L) continue
                    val converted = MoneyAmount.convert(
                        remaining,
                        resolveRateFromList(debt.currencyCode, displayCurrency, rates)
                    )
                    when (debt.direction) {
                        DebtDirection.BORROW -> {
                            debtPayable += converted
                            if (debt.includeInNetWorth) {
                                debtPayableIncluded += converted
                            }
                        }
                        DebtDirection.LEND -> {
                            debtReceivable += converted
                            if (debt.includeInNetWorth) {
                                debtReceivableIncluded += converted
                            }
                        }
                    }
                }

                val investAccounts = accounts.filter { !it.archived && it.groupType == AccountGroup.INVEST }
                val investAccountIds = investAccounts.mapTo(HashSet()) { it.id }
                val investTotal = investAccounts.sumOf { acc ->
                    summary.accountConvertedBalances[acc.id] ?: MoneyAmount.convert(
                        acc.balanceMicros,
                        resolveRateFromList(acc.currencyCode, displayCurrency, rates)
                    )
                }
                var investProfit = 0L
                if (investAccountIds.isNotEmpty()) {
                    for (tx in txs) {
                        if (tx.status != TransactionStatus.CONFIRMED || tx.excludeFromStats) continue
                        if (tx.accountId !in investAccountIds) continue
                        val amountBase = convertTxToDisplayBase(tx, displayCurrency, rates)
                        when (tx.type) {
                            TransactionType.INCOME -> {
                                investProfit += if (tx.refundOfTxId == null) amountBase else -amountBase
                            }
                            TransactionType.EXPENSE -> investProfit -= amountBase
                        }
                    }
                }

                emit(
                    AssetsUiState(
                        displayCurrency = displayCurrency,
                        showArchived = showArchived,
                        netWorth = summary,
                        groupedAccounts = grouped,
                        pendingReimburseMicros = pendingReimburse,
                        reimbursedMicros = reimbursed,
                        debtPayableMicros = debtPayable,
                        debtReceivableMicros = debtReceivable,
                        investTotalMicros = investTotal,
                        investProfitMicros = investProfit,
                        hiddenAccountIds = sources.settings.hiddenAssetAccountIds,
                        hiddenModules = sources.settings.hiddenAssetModules,
                        isLoading = false,
                        debtReceivableIncludedMicros = debtReceivableIncluded,
                        debtPayableIncludedMicros = debtPayableIncluded
                    )
                )
            }
        }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Lazily, AssetsUiState(isLoading = true))

    // Tab 3: Stats state
    private val _statsMonth = MutableStateFlow(YearMonth.now())
    private val _statsCurrency = MutableStateFlow<String?>(null)
    private val _statsType = MutableStateFlow(TransactionType.EXPENSE)
    private val _statsGranularity = MutableStateFlow(StatsGranularity.MONTHLY)
    private val _statsAnchorMillis = MutableStateFlow(System.currentTimeMillis())
    private val _statsCustomStart = MutableStateFlow<Long?>(null)
    private val _statsCustomEnd = MutableStateFlow<Long?>(null)

    private val _statsTimeFlow = combine(
        _statsGranularity,
        _statsAnchorMillis,
        _statsCustomStart,
        _statsCustomEnd
    ) { gran, anchor, cStart, cEnd ->
        listOf(gran, anchor, cStart, cEnd)
    }

    val statsUiState: StateFlow<StatsUiState> = combine(
        combine(allTransactions, tags) { txs, tagList -> txs to tagList },
        budgets,
        exchangeRates,
        settings,
        combine(_statsMonth, _statsCurrency, _statsType, _statsTimeFlow) { m, c, t, timeArgs ->
            Triple(Triple(m, c, t), timeArgs[0] as String, Triple(timeArgs[1] as Long, timeArgs[2] as Long?, timeArgs[3] as Long?))
        }
    ) { (txs, tagList), bgs, rts, appSettings, (baseTriple, granularity, timeRange) ->
        StatsQueryParams(
            month = baseTriple.first,
            displayCurrency = baseTriple.second ?: appSettings.baseCurrency,
            type = baseTriple.third,
            granularity = granularity,
            anchorDateMillis = timeRange.first,
            customStartMillis = timeRange.second,
            customEndMillis = timeRange.third,
            activeLedgerId = appSettings.activeLedgerId
        ) to StatsInputSnapshot(
            txs = txs,
            tags = tagList,
            budgets = bgs,
            rates = rts
        )
    }
        .distinctUntilChanged()
        .flatMapLatest { (params, snapshot) ->
        flow {
            val zone = ZoneId.systemDefault()
            val (windowStart, windowEnd) = computeStatsWindowMillis(
                granularity = params.granularity,
                selectedMonth = params.month,
                anchorDateMillis = params.anchorDateMillis,
                customStartMillis = params.customStartMillis,
                customEndMillis = params.customEndMillis,
                zone = zone
            )
            val effectiveAnchorMillis = if (params.granularity == StatsGranularity.MONTHLY) {
                params.month.atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
            } else {
                params.anchorDateMillis
            }
            val result = withContext(Dispatchers.IO) {
                val t = runCatching { ledgerService.computeMonthlyTrend(6, params.displayCurrency) }.getOrDefault(emptyList())
                val buckets = runCatching {
                    ledgerService.computeTrendBuckets(
                        granularity = params.granularity,
                        anchorDateMillis = effectiveAnchorMillis,
                        customStartMillis = params.customStartMillis,
                        customEndMillis = params.customEndMillis,
                        ledgerId = params.activeLedgerId,
                        displayCurrency = params.displayCurrency
                    )
                }.getOrDefault(emptyList())
                val nwHistory = runCatching {
                    ledgerService.computeNetWorthHistory(6, params.displayCurrency)
                }.getOrDefault(emptyList())
                val c = runCatching {
                    ledgerService.computeCategoryStatsForLedger(
                        startMillis = windowStart,
                        endMillis = windowEnd,
                        type = params.type,
                        ledgerId = params.activeLedgerId,
                        displayCurrency = params.displayCurrency
                    )
                }.getOrDefault(emptyList())
                val b = runCatching {
                    ledgerService.computeBudgetProgressForLedger(
                        year = params.month.year,
                        month = params.month.monthValue,
                        ledgerId = params.activeLedgerId
                    )
                }.getOrDefault(emptyList())
                listOf(t, buckets, nwHistory, c, b)
            }
            @Suppress("UNCHECKED_CAST")
            val trend = result[0] as List<MonthlyPoint>
            @Suppress("UNCHECKED_CAST")
            val buckets = result[1] as List<TrendBucketPoint>
            @Suppress("UNCHECKED_CAST")
            val nwHistory = result[2] as List<NetWorthPoint>
            @Suppress("UNCHECKED_CAST")
            val catStats = result[3] as List<CategoryStat>
            @Suppress("UNCHECKED_CAST")
            val budgetProgress = result[4] as List<BudgetProgress>
            val tagStats = computeTagStats(
                transactions = snapshot.txs,
                tags = snapshot.tags,
                rates = snapshot.rates,
                startMillis = windowStart,
                endMillis = windowEnd,
                type = params.type,
                displayCurrency = params.displayCurrency,
                activeLedgerId = params.activeLedgerId
            )
            var periodDiscount = 0L
            var periodFee = 0L
            var periodDiscountCount = 0
            var periodFeeCount = 0
            val origToDisplayRateCache = HashMap<String, Long>()
            for (tx in snapshot.txs) {
                if (tx.status != TransactionStatus.CONFIRMED) continue
                if (params.activeLedgerId > 0L && tx.ledgerId != params.activeLedgerId) continue
                if (tx.timestamp !in windowStart..windowEnd) continue
                if (tx.discountAmountMicros > 0L) {
                    periodDiscount += convertOrigAmountToDisplay(
                        amountMicros = tx.discountAmountMicros,
                        origCurrency = tx.origCurrency,
                        displayCurrency = params.displayCurrency,
                        rates = snapshot.rates,
                        rateCache = origToDisplayRateCache
                    )
                    periodDiscountCount++
                }
                if (tx.feeAmountMicros > 0L) {
                    periodFee += convertOrigAmountToDisplay(
                        amountMicros = tx.feeAmountMicros,
                        origCurrency = tx.origCurrency,
                        displayCurrency = params.displayCurrency,
                        rates = snapshot.rates,
                        rateCache = origToDisplayRateCache
                    )
                    periodFeeCount++
                }
            }
            emit(
                StatsUiState(
                    selectedMonth = params.month,
                    displayCurrency = params.displayCurrency,
                    selectedType = params.type,
                    granularity = params.granularity,
                    anchorDateMillis = effectiveAnchorMillis,
                    customStartMillis = params.customStartMillis,
                    customEndMillis = params.customEndMillis,
                    monthlyTrend = trend,
                    trendBuckets = buckets,
                    netWorthHistory = nwHistory,
                    categoryStats = catStats,
                    tagStats = tagStats,
                    budgetProgressList = budgetProgress,
                    totalCategoryAmountMicros = catStats.sumOf { it.totalBaseMicros },
                    isLoading = false,
                    periodDiscountBaseMicros = periodDiscount,
                    periodFeeBaseMicros = periodFee,
                    periodDiscountCount = periodDiscountCount,
                    periodFeeCount = periodFeeCount
                )
            )
        }
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Lazily, StatsUiState(isLoading = true))

    private fun computeTagStats(
        transactions: List<TransactionEntity>,
        tags: List<TagEntity>,
        rates: List<ExchangeRateEntity>,
        startMillis: Long,
        endMillis: Long,
        type: String,
        displayCurrency: String,
        activeLedgerId: Long
    ): List<TagStat> {
        val colorMap = tags.associate { it.name to it.colorHex }
        val totalsByTag = LinkedHashMap<String, Long>()
        val countsByTag = LinkedHashMap<String, Int>()
        for (tx in transactions) {
            if (tx.status != TransactionStatus.CONFIRMED || tx.excludeFromStats) continue
            if (activeLedgerId > 0L && tx.ledgerId != activeLedgerId) continue
            if (tx.type != type || tx.refundOfTxId != null) continue
            if (tx.timestamp !in startMillis..endMillis) continue
            val parsedTags = TagTextCodec.parse(tx.tags)
            if (parsedTags.isEmpty()) continue
            val amountBaseMicros = convertTxToDisplayBase(tx, displayCurrency, rates).coerceAtLeast(0L)
            for (tagName in parsedTags) {
                totalsByTag[tagName] = (totalsByTag[tagName] ?: 0L) + amountBaseMicros
                countsByTag[tagName] = (countsByTag[tagName] ?: 0) + 1
            }
        }
        if (totalsByTag.isEmpty()) return emptyList()
        val totalTagSum = totalsByTag.values.sum()
        return totalsByTag.entries
            .sortedWith(
                compareByDescending<Map.Entry<String, Long>> { it.value }
                    .thenByDescending { countsByTag[it.key] ?: 0 }
                    .thenBy { it.key }
            )
            .map { (tagName, totalMicros) ->
                val ratio = if (totalTagSum > 0L) {
                    BigDecimal(totalMicros)
                        .divide(BigDecimal(totalTagSum), 6, RoundingMode.HALF_UP)
                        .toFloat()
                } else {
                    0f
                }
                TagStat(
                    tagName = tagName,
                    colorHex = colorMap[tagName] ?: KairoIcons.fallbackTagColorHex(tagName),
                    totalBaseMicros = totalMicros,
                    count = countsByTag[tagName] ?: 0,
                    percentage = ratio
                )
            }
    }

    private fun computeStatsWindowMillis(
        granularity: String,
        selectedMonth: YearMonth,
        anchorDateMillis: Long,
        customStartMillis: Long?,
        customEndMillis: Long?,
        zone: ZoneId
    ): Pair<Long, Long> {
        val anchorDate = Instant.ofEpochMilli(anchorDateMillis).atZone(zone).toLocalDate()
        return when (granularity) {
            StatsGranularity.WEEKLY -> {
                val sun = anchorDate.with(TemporalAdjusters.previousOrSame(DayOfWeek.SUNDAY))
                val sat = sun.plusDays(6)
                val s = sun.atStartOfDay(zone).toInstant().toEpochMilli()
                val e = sat.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() - 1L
                s to e
            }
            StatsGranularity.YEARLY -> LedgerAnalytics.yearRangeMillis(anchorDate.year, zone)
            StatsGranularity.CUSTOM -> {
                val sDate = Instant.ofEpochMilli(customStartMillis ?: anchorDateMillis).atZone(zone).toLocalDate()
                val eDate = Instant.ofEpochMilli(customEndMillis ?: anchorDateMillis).atZone(zone).toLocalDate()
                val safeS = if (sDate.isAfter(eDate)) eDate else sDate
                val safeE = if (sDate.isAfter(eDate)) sDate else eDate
                safeS.atStartOfDay(zone).toInstant().toEpochMilli() to
                    (safeE.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() - 1L)
            }
            else -> LedgerAnalytics.monthRangeMillis(selectedMonth.year, selectedMonth.monthValue, zone)
        }
    }

    // Tab 4: Automation & Settings state
    private val _permissionReport = MutableStateFlow<DevicePermissionReport?>(null)
    val permissionReport: StateFlow<DevicePermissionReport?> = _permissionReport.asStateFlow()

    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

    private val _sandboxState = MutableStateFlow(SandboxTestUiState())
    val sandboxState: StateFlow<SandboxTestUiState> = _sandboxState.asStateFlow()

    val cloudRuleStatus: StateFlow<CloudRuleStatus> = cloudRuleRepository.status
    private val _cloudRuleSyncing = MutableStateFlow(false)
    val cloudRuleSyncing: StateFlow<Boolean> = _cloudRuleSyncing.asStateFlow()
    private var pendingRuleUrlSaveJob: Job? = null

    private val _llmTestResult = MutableStateFlow<Result<String>?>(null)
    val llmTestResult: StateFlow<Result<String>?> = _llmTestResult.asStateFlow()

    private val _remoteBackups = MutableStateFlow<List<RemoteBackupFile>>(emptyList())
    val remoteBackups: StateFlow<List<RemoteBackupFile>> = _remoteBackups.asStateFlow()

    private val _webDavStatusMessage = MutableStateFlow<String?>(null)
    val webDavStatusMessage: StateFlow<String?> = _webDavStatusMessage.asStateFlow()

    private val _csvImportDialog = MutableStateFlow<CsvImportDialogState?>(null)
    val csvImportDialog: StateFlow<CsvImportDialogState?> = _csvImportDialog.asStateFlow()

    private val appUpdateManager: AppUpdateManager = container.appUpdateManager
    private val _updateState = MutableStateFlow<UpdateUiState>(UpdateUiState.Idle)
    val updateState: StateFlow<UpdateUiState> = _updateState.asStateFlow()
    private val _showUpdateDialog = MutableStateFlow(false)
    val showUpdateDialog: StateFlow<Boolean> = _showUpdateDialog.asStateFlow()
    private var updateCheckJob: Job? = null
    @Volatile
    private var updateCheckUpgradeToManual: Boolean = false
    private var updateDownloadJob: Job? = null
    @Volatile
    private var activeDownloadToken: Long = 0L
    private var pendingMirrorSaveJob: Job? = null

    val hasAvailableUpdate: StateFlow<Boolean> = combine(_updateState, settings) { state, appSettings ->
        when (state) {
            is UpdateUiState.Available ->
                !state.info.tagName.equals(appSettings.ignoredUpdateTag, ignoreCase = true)
            is UpdateUiState.ReadyToInstall -> true
            else -> false
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), false)

    init {
        refreshPermissions()
        viewModelScope.launch(Dispatchers.IO) {
            appUpdateManager.cleanupOldApks()
        }
        viewModelScope.launch {
            combine(settings, ledgers) { appSettings, ledgerList ->
                appSettings to ledgerList
            }.collect { (appSettings, ledgerList) ->
                if (ledgerList.isNotEmpty() &&
                    appSettings.activeLedgerId > 0L &&
                    ledgerList.none { it.id == appSettings.activeLedgerId }
                ) {
                    val fallbackId = firstActiveLedgerId(ledgerList) ?: 0L
                    withContext(Dispatchers.IO) {
                        settingsStore.update { cur ->
                            if (cur.activeLedgerId == appSettings.activeLedgerId) {
                                cur.copy(activeLedgerId = fallbackId)
                            } else {
                                cur
                            }
                        }
                    }
                }
            }
        }
    }

    fun firstActiveLedgerId(ledgerList: List<LedgerEntity> = ledgers.value): Long? =
        ledgerList.firstOrNull { !it.archived }?.id ?: ledgerList.firstOrNull()?.id

    fun showMessage(message: String) {
        _snackbarEvents.tryEmit(message)
    }

    // --- Transactions filter actions ---
    fun setTxMonth(month: YearMonth) {
        _txFilters.update { it.copy(yearMonth = month) }
    }

    fun shiftTxMonth(deltaMonths: Long) {
        _txFilters.update { it.copy(yearMonth = it.yearMonth.plusMonths(deltaMonths)) }
    }

    fun setTxQuery(query: String) {
        _txFilters.update { it.copy(query = query) }
    }

    fun setTxCurrencyFilter(currency: String) {
        _txFilters.update { it.copy(currencyFilter = currency) }
    }

    fun setTxAccountFilter(accountId: Long?) {
        _txFilters.update { it.copy(accountIdFilter = accountId) }
    }

    fun setTxChannelFilter(channel: String) {
        _txFilters.update { it.copy(channelFilter = channel) }
    }

    fun togglePendingExpanded() {
        _txFilters.update { it.copy(pendingExpanded = !it.pendingExpanded) }
    }

    fun setTxCategoryFilter(categoryId: Long?) {
        _txFilters.update { it.copy(categoryIdFilter = categoryId) }
    }

    fun setTxReimburseFilter(status: String) {
        _txFilters.update { it.copy(reimburseFilter = status) }
    }

    fun setTxAmountRangeFilter(minMicros: Long?, maxMicros: Long?) {
        _txFilters.update { it.copy(minAmountMicros = minMicros, maxAmountMicros = maxMicros) }
    }

    fun setTxTagFilter(tag: String?) {
        _txFilters.update { it.copy(tagFilter = tag?.trim()?.takeIf { s -> s.isNotEmpty() }) }
    }

    fun clearTxAdvancedFilters() {
        _txFilters.update {
            it.copy(
                categoryIdFilter = null,
                reimburseFilter = "ALL",
                minAmountMicros = null,
                maxAmountMicros = null,
                tagFilter = null
            )
        }
    }

    // --- Transactions CRUD & Pending ---
    suspend fun previewConversion(
        origAmountMicros: Long,
        origCurrency: String,
        accountId: Long,
        manualAccountAmountMicros: Long? = null,
        manualRateToAccountMicros: Long? = null,
        baseCurrency: String? = null
    ): ConversionPreview = withContext(Dispatchers.IO) {
        ledgerService.previewConversion(
            origAmountMicros = origAmountMicros,
            origCurrency = origCurrency,
            accountId = accountId,
            manualAccountAmountMicros = manualAccountAmountMicros,
            manualRateToAccountMicros = manualRateToAccountMicros,
            baseCurrency = baseCurrency
        )
    }

    suspend fun getRateQuote(fromCurrency: String, toCurrency: String): RateQuote =
        withContext(Dispatchers.IO) {
            rateProvider.getRate(fromCurrency, toCurrency)
        }

    fun saveTransaction(request: RecordTransactionRequest, onSuccess: () -> Unit = {}) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                ledgerService.saveTransaction(request)
            }
            result.onSuccess {
                showMessage(if (request.existingId != null) "交易已更新" else "已记一笔")
                onSuccess()
            }.onFailure { err ->
                showMessage("保存失败：${err.message ?: "未知错误"}")
            }
        }
    }

    fun deleteTransaction(transactionId: Long, onSuccess: () -> Unit = {}) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                ledgerService.deleteTransaction(transactionId)
            }
            result.onSuccess {
                showMessage("已删除交易")
                onSuccess()
            }.onFailure { err ->
                showMessage("删除失败：${err.message ?: "未知错误"}")
            }
        }
    }

    fun duplicateTransaction(tx: TransactionEntity) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                ledgerService.saveTransaction(
                    RecordTransactionRequest(
                        existingId = null,
                        type = tx.type,
                        timestamp = System.currentTimeMillis(),
                        origAmountMicros = tx.origAmountMicros,
                        origCurrency = tx.origCurrency,
                        accountId = tx.accountId,
                        toAccountId = tx.toAccountId,
                        categoryId = tx.categoryId,
                        merchant = tx.merchant,
                        note = tx.note,
                        tags = tx.tags,
                        reimburseStatus = if (tx.reimburseStatus == ReimburseStatus.REIMBURSED) {
                            ReimburseStatus.NONE
                        } else {
                            tx.reimburseStatus
                        },
                        sourceType = CaptureChannel.MANUAL,
                        rawEventId = null,
                        status = TransactionStatus.CONFIRMED,
                        ledgerId = tx.ledgerId,
                        excludeFromStats = tx.excludeFromStats,
                        excludeFromBudget = tx.excludeFromBudget,
                        refundOfTxId = null,
                        attachmentPaths = "",
                        reimbursedTxId = null,
                        discountAmountMicros = tx.discountAmountMicros,
                        feeAmountMicros = tx.feeAmountMicros
                    )
                )
            }
            result.onSuccess {
                showMessage("已再记一笔")
            }.onFailure { err ->
                showMessage("再记一笔失败：${err.message ?: "未知错误"}")
            }
        }
    }

    fun confirmTransaction(transactionId: Long) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { ledgerService.confirmTransaction(transactionId) }
                .onSuccess { showMessage("已确认入账") }
                .onFailure { showMessage("确认失败：${it.message}") }
        }
    }

    fun confirmAllPending() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { ledgerService.confirmAllPending() }
                .onSuccess { count -> showMessage("已一键确认 $count 笔待核对账单") }
                .onFailure { showMessage("批量确认失败：${it.message}") }
        }
    }

    suspend fun findTransactionById(id: Long): TransactionEntity? =
        allTransactions.value.firstOrNull { it.id == id }
            ?: ledgerService.observeTransactions().first().firstOrNull { it.id == id }

    suspend fun findCaptureLogById(id: Long): RawCaptureLogEntity? =
        captureLogs.value.firstOrNull { it.id == id }
            ?: captureEngine.observeCaptureLogs(500).first().firstOrNull { it.id == id }

    // --- Assets actions ---
    fun countLinkedTransactionsForAccount(accountId: Long): Int =
        allTransactions.value.count { it.accountId == accountId || it.toAccountId == accountId }

    fun setAssetsDisplayCurrency(currency: String) {
        _assetsDisplayCurrency.value = currency
    }

    fun setShowArchivedAccounts(show: Boolean) {
        _showArchivedAccounts.value = show
    }

    fun toggleAccountHidden(accountId: Long, accountName: String) {
        viewModelScope.launch {
            var nowHidden = false
            withContext(Dispatchers.IO) {
                settingsStore.update { cur ->
                    val next = if (accountId in cur.hiddenAssetAccountIds) {
                        nowHidden = false
                        cur.hiddenAssetAccountIds - accountId
                    } else {
                        nowHidden = true
                        cur.hiddenAssetAccountIds + accountId
                    }
                    cur.copy(hiddenAssetAccountIds = next)
                }
            }
            showMessage(if (nowHidden) "已隐藏「$accountName」" else "已恢复显示「$accountName」")
        }
    }

    fun toggleAssetModuleHidden(moduleCode: String, label: String) {
        viewModelScope.launch {
            var nowHidden = false
            withContext(Dispatchers.IO) {
                settingsStore.update { cur ->
                    val next = if (moduleCode in cur.hiddenAssetModules) {
                        nowHidden = false
                        cur.hiddenAssetModules - moduleCode
                    } else {
                        nowHidden = true
                        cur.hiddenAssetModules + moduleCode
                    }
                    cur.copy(hiddenAssetModules = next)
                }
            }
            showMessage(if (nowHidden) "已隐藏「$label」卡片" else "已恢复显示「$label」卡片")
        }
    }

    fun saveAccount(
        account: AccountEntity,
        assetGroupOverride: String? = null,
        updateAssetGroupOverride: Boolean = false,
        onDone: () -> Unit = {}
    ) {
        viewModelScope.launch {
            val savedId = withContext(Dispatchers.IO) {
                val id = ledgerService.saveAccount(account)
                if (updateAssetGroupOverride && id > 0L) {
                    val trimmedOverride = assetGroupOverride?.trim().orEmpty()
                    settingsStore.update { cur ->
                        val nextOverrides = cur.accountAssetGroupOverrides.toMutableMap()
                        if (trimmedOverride.isEmpty()) {
                            nextOverrides.remove(id)
                        } else {
                            nextOverrides[id] = trimmedOverride
                        }
                        cur.copy(accountAssetGroupOverrides = normalizeAccountAssetGroupOverrides(nextOverrides))
                    }
                }
                id
            }
            if (savedId > 0L) {
                showMessage(if (account.id == 0L) "已新增账户「${account.name}」" else "已更新账户「${account.name}」")
            }
            onDone()
        }
    }

    fun saveCustomAssetGroup(
        id: String? = null,
        name: String,
        icon: String = "folder",
        colorHex: Long = 0xFF2AA876L,
        memberAccountIds: Set<Long>? = null,
        onDone: (CustomAssetGroup) -> Unit = {}
    ) {
        val trimmedName = name.trim()
        if (trimmedName.isEmpty()) {
            showMessage("请输入分组名称")
            return
        }
        viewModelScope.launch {
            val saved = withContext(Dispatchers.IO) {
                var resultGroup: CustomAssetGroup? = null
                settingsStore.update { cur ->
                    val existingId = id?.trim()?.takeIf { it.isNotEmpty() }
                    val existingIds = cur.customAssetGroups.map { it.id }.toSet()
                    val resolvedId = existingId ?: run {
                        var candidate = "custom_${System.currentTimeMillis()}"
                        var seq = 1
                        while (candidate in existingIds) {
                            candidate = "custom_${System.currentTimeMillis()}_${seq++}"
                        }
                        candidate
                    }
                    val updatedGroup = CustomAssetGroup(
                        id = resolvedId,
                        name = trimmedName,
                        icon = icon.trim().ifEmpty { "folder" },
                        colorHex = colorHex
                    )
                    resultGroup = updatedGroup
                    val nextGroups = if (cur.customAssetGroups.any { it.id == resolvedId }) {
                        cur.customAssetGroups.map { if (it.id == resolvedId) updatedGroup else it }
                    } else {
                        cur.customAssetGroups + updatedGroup
                    }
                    val nextOrder = if (cur.assetGroupOrder.isNotEmpty() && resolvedId !in cur.assetGroupOrder) {
                        cur.assetGroupOrder + resolvedId
                    } else {
                        cur.assetGroupOrder
                    }
                    val nextOverrides = if (memberAccountIds != null) {
                        val map = cur.accountAssetGroupOverrides.toMutableMap()
                        map.entries.removeAll { it.value == resolvedId && it.key !in memberAccountIds }
                        memberAccountIds.forEach { accId ->
                            if (accId > 0L) {
                                map[accId] = resolvedId
                            }
                        }
                        normalizeAccountAssetGroupOverrides(map)
                    } else {
                        cur.accountAssetGroupOverrides
                    }
                    cur.copy(
                        customAssetGroups = normalizeCustomAssetGroups(nextGroups),
                        assetGroupOrder = nextOrder,
                        accountAssetGroupOverrides = nextOverrides
                    )
                }
                resultGroup!!
            }
            showMessage(if (id.isNullOrBlank()) "已新建分组「${saved.name}」" else "已更新分组「${saved.name}」")
            onDone(saved)
        }
    }

    fun renameBuiltinAssetGroup(
        sectionId: String,
        newTitle: String?,
        defaultTitle: String,
        memberAccountIds: Set<Long>? = null,
        accounts: List<AccountEntity> = emptyList(),
        defaultSectionIdResolver: ((AccountEntity) -> String)? = null,
        onDone: () -> Unit = {}
    ) {
        val key = sectionId.trim()
        if (key.isEmpty()) return
        val trimmed = newTitle?.trim().orEmpty()
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                settingsStore.update { cur ->
                    val nextTitles = cur.assetGroupTitleOverrides.toMutableMap()
                    if (trimmed.isEmpty() || trimmed == defaultTitle) {
                        nextTitles.remove(key)
                    } else {
                        nextTitles[key] = trimmed
                    }
                    val nextOverrides = if (memberAccountIds != null && defaultSectionIdResolver != null) {
                        val map = cur.accountAssetGroupOverrides.toMutableMap()
                        val accountById = accounts.associateBy { it.id }
                        // 取消勾选原本属于该分组的账户：仅对显式覆盖到此分组的移除覆盖（恢复默认归属）
                        map.entries.removeAll { it.value == key && it.key !in memberAccountIds }
                        // 勾选的账户：若本身自然归属该分组则无需覆盖，否则显式覆盖到该分组
                        memberAccountIds.forEach { accId ->
                            val acc = accountById[accId] ?: return@forEach
                            if (defaultSectionIdResolver(acc) == key) {
                                map.remove(accId)
                            } else {
                                map[accId] = key
                            }
                        }
                        normalizeAccountAssetGroupOverrides(map)
                    } else {
                        cur.accountAssetGroupOverrides
                    }
                    cur.copy(
                        assetGroupTitleOverrides = normalizeAssetGroupTitleOverrides(nextTitles),
                        accountAssetGroupOverrides = nextOverrides
                    )
                }
            }
            val displayName = if (trimmed.isEmpty()) defaultTitle else trimmed
            showMessage("已更新分组「$displayName」")
            onDone()
        }
    }

    fun deleteCustomAssetGroup(groupId: String, onDone: () -> Unit = {}) {
        val key = groupId.trim()
        if (key.isEmpty()) return
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                settingsStore.update { cur ->
                    val nextGroups = cur.customAssetGroups.filterNot { it.id == key }
                    val nextOrder = cur.assetGroupOrder.filterNot { it == key }
                    val nextCollapsed = cur.collapsedAssetGroups - key
                    val nextOverrides = cur.accountAssetGroupOverrides.filterValues { it != key }
                    cur.copy(
                        customAssetGroups = nextGroups,
                        assetGroupOrder = nextOrder,
                        collapsedAssetGroups = nextCollapsed,
                        accountAssetGroupOverrides = nextOverrides
                    )
                }
            }
            showMessage("已删除分组，组内账户已自动归回默认分组")
            onDone()
        }
    }

    fun reorderAccounts(orderedAccountIds: List<Long>, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                ledgerService.reorderAccounts(orderedAccountIds)
            }
            res.onSuccess {
                showMessage("账户排序已保存")
                onDone()
            }.onFailure { err ->
                showMessage("保存账户排序失败：${err.message ?: "未知错误"}")
            }
        }
    }

    fun updateAssetGroupOrder(groupOrder: List<String>) {
        val normalized = groupOrder.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                settingsStore.update { cur -> cur.copy(assetGroupOrder = normalized) }
            }
        }
    }

    fun toggleAssetGroupCollapsed(sectionId: String) {
        val key = sectionId.trim()
        if (key.isEmpty()) return
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                settingsStore.update { cur ->
                    val next = if (key in cur.collapsedAssetGroups) {
                        cur.collapsedAssetGroups - key
                    } else {
                        cur.collapsedAssetGroups + key
                    }
                    cur.copy(collapsedAssetGroups = next)
                }
            }
        }
    }

    fun archiveAccount(accountId: Long, archived: Boolean) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { ledgerService.archiveAccount(accountId, archived) }
            showMessage(if (archived) "账户已归档" else "账户已恢复")
        }
    }

    fun deleteAccount(
        accountId: Long,
        migrateToAccountId: Long? = null,
        onDone: () -> Unit = {}
    ) {
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                ledgerService.deleteAccount(accountId, migrateToAccountId)
            }
            res.onSuccess {
                withContext(Dispatchers.IO) {
                    settingsStore.update { cur ->
                        if (accountId in cur.accountAssetGroupOverrides || accountId in cur.hiddenAssetAccountIds) {
                            cur.copy(
                                accountAssetGroupOverrides = cur.accountAssetGroupOverrides - accountId,
                                hiddenAssetAccountIds = cur.hiddenAssetAccountIds - accountId
                            )
                        } else {
                            cur
                        }
                    }
                }
                showMessage(if (migrateToAccountId != null) "已迁移账单并删除账户" else "账户已删除")
                onDone()
            }.onFailure { err ->
                showMessage("删除账户失败：${err.message ?: "未知错误"}")
            }
        }
    }

    fun calibrateAccountBalance(
        accountId: Long,
        targetBalanceMicros: Long,
        note: String,
        createRecord: Boolean = true,
        onDone: () -> Unit = {}
    ) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                ledgerService.calibrateAccountBalance(accountId, targetBalanceMicros, note, createRecord)
            }.onSuccess {
                showMessage(if (createRecord) "余额已校准并生成记录" else "账户余额已直接更新")
                onDone()
            }.onFailure {
                showMessage("余额校准失败：${it.message}")
            }
        }
    }

    // --- Stats & Budgets actions ---
    fun shiftStatsMonth(deltaMonths: Long) {
        _statsMonth.update { it.plusMonths(deltaMonths) }
    }

    fun setStatsMonth(month: YearMonth) {
        _statsMonth.value = month
    }

    fun setStatsDisplayCurrency(currency: String) {
        _statsCurrency.value = currency
    }

    fun setStatsType(type: String) {
        _statsType.value = type
    }

    fun setStatsGranularity(granularity: String) {
        _statsGranularity.value = granularity
    }

    fun shiftStatsPeriod(delta: Int) {
        val zone = ZoneId.systemDefault()
        when (_statsGranularity.value) {
            StatsGranularity.WEEKLY -> {
                val cur = Instant.ofEpochMilli(_statsAnchorMillis.value).atZone(zone).toLocalDate()
                _statsAnchorMillis.value = cur.plusWeeks(delta.toLong()).atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
            }
            StatsGranularity.YEARLY -> {
                val cur = Instant.ofEpochMilli(_statsAnchorMillis.value).atZone(zone).toLocalDate()
                _statsAnchorMillis.value = cur.plusYears(delta.toLong()).atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
            }
            else -> shiftStatsMonth(delta.toLong())
        }
    }

    fun setStatsAnchorDate(date: LocalDate) {
        val zone = ZoneId.systemDefault()
        _statsAnchorMillis.value = date.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
        _statsMonth.value = YearMonth.from(date)
    }

    fun setStatsCustomRange(startMillis: Long, endMillis: Long) {
        _statsCustomStart.value = startMillis
        _statsCustomEnd.value = endMillis
    }

    // --- Ledger, Category, Batch, Reimburse, Debt, Installment, Smart Input actions ---
    fun setActiveLedger(ledgerId: Long) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                settingsStore.update { it.copy(activeLedgerId = ledgerId) }
                runCatching { KairoWidgetUpdater.updateAll(container.appContext) }
            }
        }
    }

    fun saveLedger(ledger: LedgerEntity, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                ledgerService.saveLedger(ledger)
                runCatching { KairoWidgetUpdater.updateAll(container.appContext) }
            }
            showMessage("已保存账本「${ledger.name}」")
            onDone()
        }
    }

    fun archiveLedger(ledgerId: Long, archived: Boolean) {
        viewModelScope.launch {
            val before = withContext(Dispatchers.IO) { ledgerService.observeLedgers().first() }
            if (archived && before.count { !it.archived && it.id != ledgerId } <= 0) {
                showMessage("至少保留一个活跃账本，无法归档最后一个活跃账本")
                return@launch
            }
            val after = withContext(Dispatchers.IO) {
                ledgerService.archiveLedger(ledgerId, archived)
                ledgerService.observeLedgers().first()
            }
            if (archived && settings.value.activeLedgerId == ledgerId) {
                val fallbackId = firstActiveLedgerId(after) ?: 0L
                withContext(Dispatchers.IO) {
                    settingsStore.update { cur ->
                        if (cur.activeLedgerId == ledgerId) cur.copy(activeLedgerId = fallbackId) else cur
                    }
                }
            }
            withContext(Dispatchers.IO) {
                runCatching { KairoWidgetUpdater.updateAll(container.appContext) }
            }
            showMessage(if (archived) "账本已归档" else "账本已恢复")
        }
    }

    fun deleteLedger(
        ledgerId: Long,
        migrateToLedgerId: Long? = null,
        onResult: (Result<Unit>) -> Unit = {}
    ) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                ledgerService.deleteLedger(ledgerId, migrateToLedgerId)
            }
            result.onSuccess {
                val afterLedgers = withContext(Dispatchers.IO) {
                    ledgerService.observeLedgers().first()
                }
                if (settings.value.activeLedgerId == ledgerId) {
                    val nextActiveId = migrateToLedgerId
                        ?.takeIf { targetId -> afterLedgers.any { it.id == targetId && !it.archived } }
                        ?: firstActiveLedgerId(afterLedgers)
                        ?: 0L
                    withContext(Dispatchers.IO) {
                        settingsStore.update { cur ->
                            if (cur.activeLedgerId == ledgerId) cur.copy(activeLedgerId = nextActiveId) else cur
                        }
                    }
                }
                withContext(Dispatchers.IO) {
                    runCatching { KairoWidgetUpdater.updateAll(container.appContext) }
                }
                showMessage(if (migrateToLedgerId != null) "已迁移流水并删除账本" else "已删除账本并回滚账户余额")
                onResult(Result.success(Unit))
            }.onFailure { err ->
                showMessage("删除账本失败：${err.message ?: "至少保留一个活跃账本"}")
                onResult(Result.failure(err))
            }
        }
    }

    fun saveCategory(category: CategoryEntity, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { ledgerService.saveCategory(category) }
            showMessage("已保存分类「${category.name}」")
            onDone()
        }
    }

    suspend fun createCategoryAndReturnId(category: CategoryEntity): Long {
        val savedId = withContext(Dispatchers.IO) { ledgerService.saveCategory(category) }
        showMessage("已新建分类「${category.name.trim()}」")
        return savedId
    }

    fun deleteCategory(categoryId: Long) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { ledgerService.deleteCategory(categoryId) }
            showMessage("分类已删除")
        }
    }

    fun saveTag(tag: TagEntity, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { ledgerService.saveTag(tag) }
            showMessage("已保存标签「${tag.name.trim()}」")
            onDone()
        }
    }

    suspend fun createTagSuspend(tag: TagEntity): Long {
        val savedId = withContext(Dispatchers.IO) { ledgerService.saveTag(tag) }
        showMessage("已新建标签「${tag.name.trim()}」")
        return savedId
    }

    fun deleteTag(tagId: Long) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { ledgerService.deleteTag(tagId) }
            showMessage("标签已删除")
        }
    }

    fun seedPresetCatalog() {
        viewModelScope.launch {
            val (catCount, tagCount) = withContext(Dispatchers.IO) {
                ledgerService.ensurePresetCatalogSeeded()
            }
            showMessage("已增量补全 $catCount 个预设分类、$tagCount 个预设标签")
        }
    }

    fun seedPresetCategories() {
        viewModelScope.launch {
            val count = withContext(Dispatchers.IO) {
                ledgerService.ensurePresetCategoriesSeeded()
            }
            showMessage(if (count > 0) "已导入 $count 个预设分类" else "当前已包含全部预设分类")
        }
    }

    fun seedPresetTags() {
        viewModelScope.launch {
            val count = withContext(Dispatchers.IO) {
                ledgerService.ensurePresetTagsSeeded()
            }
            showMessage(if (count > 0) "已导入 $count 个预设标签" else "当前已包含全部预设标签")
        }
    }

    fun batchUpdateCategory(txIds: List<Long>, categoryId: Long?) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { ledgerService.batchUpdateCategory(txIds, categoryId) }
                .onSuccess { count -> showMessage("已批量更新 $count 笔交易分类") }
                .onFailure { showMessage("批量改分类失败：${it.message}") }
        }
    }

    fun batchMoveTransactionsAccount(
        txIds: List<Long>,
        targetAccountId: Long,
        onDone: () -> Unit = {}
    ) {
        if (txIds.isEmpty()) return
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                ledgerService.batchMoveTransactionsAccount(txIds, targetAccountId)
            }.onSuccess { count ->
                showMessage(
                    if (count > 0) "已将 $count 笔交易迁移至目标账户并重算余额"
                    else "所选交易无需迁移（已在目标账户或存在自转冲突）"
                )
                onDone()
            }.onFailure { err ->
                showMessage("批量改账户失败：${err.message ?: "未知错误"}")
            }
        }
    }

    fun batchDeleteTransactions(txIds: List<Long>) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { ledgerService.batchDeleteTransactions(txIds) }
                .onSuccess { count -> showMessage("已批量删除 $count 笔交易并回滚余额") }
                .onFailure { showMessage("批量删除失败：${it.message}") }
        }
    }

    fun settleReimbursements(txIds: List<Long>, targetAccountId: Long, note: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                ledgerService.settleReimbursements(txIds, targetAccountId, System.currentTimeMillis(), note)
            }.onSuccess {
                showMessage("已完成 ${txIds.size} 笔报销入账核销")
            }.onFailure { err ->
                showMessage("报销核销失败：${err.message}")
            }
        }
    }

    fun clearTransactionReimburseFlag(txId: Long) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                val tx = container.database.transactionDao().getById(txId) ?: return@withContext
                ledgerService.saveTransaction(
                    RecordTransactionRequest(
                        existingId = tx.id,
                        type = tx.type,
                        timestamp = tx.timestamp,
                        origAmountMicros = tx.origAmountMicros,
                        origCurrency = tx.origCurrency,
                        accountId = tx.accountId,
                        manualAccountAmountMicros = tx.accountAmountMicros,
                        manualRateToAccountMicros = tx.rateToAccountMicros,
                        toAccountId = tx.toAccountId,
                        manualToAmountMicros = tx.toAmountMicros,
                        categoryId = tx.categoryId,
                        merchant = tx.merchant,
                        note = tx.note,
                        tags = tx.tags,
                        reimburseStatus = ReimburseStatus.NONE,
                        sourceType = tx.sourceType,
                        rawEventId = tx.rawEventId,
                        status = tx.status,
                        ledgerId = tx.ledgerId,
                        excludeFromStats = tx.excludeFromStats,
                        excludeFromBudget = tx.excludeFromBudget,
                        refundOfTxId = tx.refundOfTxId,
                        attachmentPaths = tx.attachmentPaths,
                        reimbursedTxId = tx.reimbursedTxId,
                        discountAmountMicros = tx.discountAmountMicros,
                        feeAmountMicros = tx.feeAmountMicros
                    )
                )
            }
            showMessage("已取消该笔账单待报销标记")
        }
    }

    fun saveDebt(debt: DebtRecordEntity, syncAccountBalance: Boolean) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { ledgerService.saveDebt(debt, syncAccountBalance) }
            showMessage(if (debt.id > 0L) "已更新借贷往来「${debt.personName}」" else "已保存借贷往来「${debt.personName}」")
        }
    }

    fun settleDebt(debtId: Long, settleAmountMicros: Long, accountId: Long?, note: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                ledgerService.settleDebt(debtId, settleAmountMicros, accountId, note)
            }.onSuccess { updated ->
                showMessage(if (updated.status == DebtStatus.SETTLED) "该笔往来已全部结清" else "已完成部分核销")
            }.onFailure {
                showMessage("核销失败：${it.message}")
            }
        }
    }

    fun deleteDebt(debtId: Long) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { ledgerService.deleteDebt(debtId) }
            showMessage("已删除借贷记录")
        }
    }

    fun saveInstallment(plan: InstallmentPlanEntity) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { ledgerService.saveInstallment(plan) }
            showMessage("已保存分期计划「${plan.name}」")
        }
    }

    fun recordInstallmentPeriod(planId: Long) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { ledgerService.recordInstallmentPeriod(planId) }
                .onSuccess { showMessage("已记入本期分期账单") }
                .onFailure { showMessage("分期记账失败：${it.message}") }
        }
    }

    fun deleteInstallment(planId: Long) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { ledgerService.deleteInstallment(planId) }
            showMessage("已删除分期计划")
        }
    }

    suspend fun parseSmartInputText(text: String): List<ParsedBillDraft> = withContext(Dispatchers.IO) {
        smartInputParser.parseSmartInput(
            text = text,
            settings = settingsStore.getSnapshot(),
            accounts = container.database.accountDao().getAll().filter { !it.archived },
            categories = container.database.categoryDao().getAll(),
            aliases = container.database.accountAliasDao().getEnabled()
        )
    }

    suspend fun parseReceiptImageBatch(imagePath: String): Result<List<ParsedBillDraft>> = withContext(Dispatchers.IO) {
        runCatching {
            val file = File(imagePath)
            require(file.exists() && file.length() > 0L) { "小票图片文件不存在" }
            val bytes = file.readBytes()
            val base64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
            val mimeType = when (file.extension.lowercase()) {
                "png" -> "image/png"
                "webp" -> "image/webp"
                else -> "image/jpeg"
            }
            val curSettings = settingsStore.getSnapshot()
            val accounts = container.database.accountDao().getAll().filter { !it.archived }
            val categories = container.database.categoryDao().getAll()
            llmBillParser.parseReceiptImageBatch(
                imageBase64 = base64,
                mimeType = mimeType,
                settings = curSettings,
                accounts = accounts,
                categories = categories
            ).getOrThrow()
        }
    }

    suspend fun parseReceiptImage(imagePath: String): Result<ParsedBillDraft?> =
        parseReceiptImageBatch(imagePath).map { it.firstOrNull() }

    fun isVoiceAiFallbackReady(): Boolean {
        val cur = settings.value
        return cur.llmEnabled && cur.llmApiKey.isNotBlank() && cur.llmBaseUrl.isNotBlank()
    }

    suspend fun transcribeVoiceAudio(wavBytes: ByteArray): Result<String> = withContext(Dispatchers.IO) {
        val curSettings = runCatching { settingsStore.getSnapshot() }
            .getOrElse { return@withContext Result.failure(it) }
        llmBillParser.transcribeAudioWav(wavBytes, curSettings)
    }

    private var smartSaveJob: Job? = null

    fun saveSmartDrafts(
        drafts: List<ParsedBillDraft>,
        ledgerId: Long,
        attachmentPath: String?,
        onDone: () -> Unit = {}
    ) {
        if (drafts.isEmpty() || smartSaveJob?.isActive == true) return
        smartSaveJob = viewModelScope.launch {
            try {
                val allLedgers = ledgerService.observeLedgers().first()
                val resolvedLedger = ledgerId.takeIf { id -> allLedgers.any { it.id == id && !it.archived } }
                    ?: firstActiveLedgerId(allLedgers)
                    ?: 0L
                // 整批校验后在同一个 Room 事务内入账，任一失败时可直接重试原草稿。
                container.database.withTransaction {
                    val accounts = container.database.accountDao().getAll()
                    val requests = drafts.map { it.toSmartInputRequest(accounts, resolvedLedger, attachmentPath) }
                    for (request in requests) ledgerService.saveTransaction(request).getOrThrow()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                showMessage("入账失败：${e.message ?: "请检查金额与账户设置"}")
                return@launch
            }
            showMessage("已成功记入 ${drafts.size} 笔账单")
            onDone()
        }
    }

    fun saveBudget(budget: BudgetEntity, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                ledgerService.saveBudget(budget)
                runCatching { KairoWidgetUpdater.updateAll(container.appContext) }
            }
            showMessage("预算已保存")
            onDone()
        }
    }

    fun deleteBudget(budgetId: Long) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                ledgerService.deleteBudget(budgetId)
                runCatching { KairoWidgetUpdater.updateAll(container.appContext) }
            }
            showMessage("预算已删除")
        }
    }

    // --- Settings & Automation actions ---
    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { settingsStore.update(transform) }
        }
    }

    fun ensurePermissionsLoaded() {
        if (_permissionReport.value == null) {
            refreshPermissions()
        }
    }

    fun refreshPermissions() {
        viewModelScope.launch {
            val report = withContext(Dispatchers.IO) {
                runCatching { captureEngine.inspectPermissions() }.getOrNull()
            }
            _permissionReport.value = report
        }
    }

    fun tryRootGrantPermissions() {
        viewModelScope.launch {
            _isBusy.value = true
            val result = withContext(Dispatchers.IO) { captureEngine.tryRootGrantPermissions() }
            _isBusy.value = false
            result.onSuccess { msg ->
                showMessage(msg)
                refreshPermissions()
            }.onFailure { err ->
                showMessage("Root 授权失败：${err.message ?: "请检查 su 权限"}")
            }
        }
    }

    fun promoteLogToAlias(logId: Long, accountId: Long, matchPattern: String, matchType: String, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                captureEngine.promoteLogToAliasOrRule(logId, accountId, matchPattern, matchType)
            }.onSuccess {
                showMessage("已沉淀为账户来源指纹")
                onDone()
            }.onFailure {
                showMessage("沉淀失败：${it.message}")
            }
        }
    }

    fun saveAlias(alias: AccountAliasEntity, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { captureEngine.saveAlias(alias) }
            showMessage("已保存账户指纹")
            onDone()
        }
    }

    fun deleteAlias(aliasId: Long) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { captureEngine.deleteAlias(aliasId) }
            showMessage("已删除账户指纹")
        }
    }

    fun saveRule(rule: ParseRuleEntity, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { captureEngine.saveRule(rule) }
            showMessage("已保存正则规则")
            onDone()
        }
    }

    fun deleteRule(ruleId: Long) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { captureEngine.deleteRule(ruleId) }
            showMessage("已删除正则规则")
        }
    }

    fun runSandboxTest(
        title: String,
        content: String,
        sourcePackage: String,
        allowLlm: Boolean,
        channel: String = CaptureChannel.NOTIFICATION
    ) {
        viewModelScope.launch {
            _sandboxState.value = SandboxTestUiState(isRunning = true)
            val result = withContext(Dispatchers.IO) {
                captureEngine.testParseText(
                    title = title,
                    content = content,
                    sourcePackage = sourcePackage.ifBlank { "*" },
                    allowLlm = allowLlm,
                    channel = channel
                )
            }
            _sandboxState.value = result.fold(
                onSuccess = { draft ->
                    SandboxTestUiState(
                        isRunning = false,
                        hasResult = true,
                        draft = draft,
                        errorMessage = if (draft == null) "未识别为动账消息（可能被噪声过滤或未命中任何规则）" else null
                    )
                },
                onFailure = { err ->
                    SandboxTestUiState(
                        isRunning = false,
                        hasResult = true,
                        draft = null,
                        errorMessage = err.message ?: "解析异常"
                    )
                }
            )
        }
    }

    fun checkAndUpdateCloudRules(force: Boolean = false) {
        if (_cloudRuleSyncing.value) return
        viewModelScope.launch {
            _cloudRuleSyncing.value = true
            try {
                pendingMirrorSaveJob?.join()
                pendingRuleUrlSaveJob?.join()
                val snapshot = withContext(Dispatchers.IO) { settingsStore.getSnapshot() }
                val result = withContext(Dispatchers.IO) {
                    cloudRuleRepository.checkAndUpdate(
                        manifestUrl = snapshot.cloudRuleManifestUrl,
                        mirrorPrefix = snapshot.updateMirrorPrefix,
                        force = force
                    )
                }
                when (result) {
                    is CloudRuleUpdateResult.Updated -> {
                        withContext(Dispatchers.IO) { settingsStore.markRuleSynced() }
                        showMessage("规则库已更新至 ${result.status.version}（共 ${result.status.totalCount} 条规则）")
                    }
                    is CloudRuleUpdateResult.UpToDate -> {
                        withContext(Dispatchers.IO) { settingsStore.markRuleSynced() }
                        showMessage("云端规则库已是最新 (${result.status.version})")
                    }
                    is CloudRuleUpdateResult.Failed -> {
                        showMessage("规则库检查更新失败：${result.reason}")
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Exception) {
                showMessage("规则库检查更新失败：${err.message ?: "未知错误"}")
            } finally {
                _cloudRuleSyncing.value = false
            }
        }
    }

    fun importLocalRuleZip(fileName: String, bytes: ByteArray) {
        if (_cloudRuleSyncing.value) {
            showMessage("规则库正在同步中，请稍候")
            return
        }
        viewModelScope.launch {
            _cloudRuleSyncing.value = true
            try {
                val result = withContext(Dispatchers.IO) {
                    cloudRuleRepository.importLocalZip(bytes = bytes, fileName = fileName)
                }
                result.onSuccess { status ->
                    withContext(Dispatchers.IO) { settingsStore.markRuleSynced() }
                    showMessage("已导入本地规则包「$fileName」，生效 ${status.totalCount} 条规则")
                }.onFailure { err ->
                    showMessage("导入规则包失败：${err.message ?: "请检查压缩包格式"}")
                }
            } catch (ce: CancellationException) {
                throw ce
            } finally {
                _cloudRuleSyncing.value = false
            }
        }
    }

    fun resetCloudRulesToBuiltin() {
        if (_cloudRuleSyncing.value) {
            showMessage("规则库正在同步中，请稍候")
            return
        }
        viewModelScope.launch {
            _cloudRuleSyncing.value = true
            try {
                val result = withContext(Dispatchers.IO) {
                    cloudRuleRepository.resetToBuiltin()
                }
                result.onSuccess { status ->
                    showMessage("已恢复内置基线规则库 (${status.version} · ${status.totalCount} 条)")
                }.onFailure { err ->
                    showMessage("恢复内置规则库失败：${err.message ?: "未知错误"}")
                }
            } catch (ce: CancellationException) {
                throw ce
            } finally {
                _cloudRuleSyncing.value = false
            }
        }
    }

    fun validateCloudRuleManifestUrl(rawUrl: String): String? =
        cloudRuleRepository.validateSubscriptionUrl(rawUrl)

    fun saveCloudRuleManifestUrl(rawUrl: String): Boolean {
        val cleaned = rawUrl.trim()
        val error = cloudRuleRepository.validateSubscriptionUrl(cleaned)
        if (error != null) {
            showMessage(error)
            return false
        }
        val prevSave = pendingRuleUrlSaveJob
        pendingRuleUrlSaveJob = viewModelScope.launch {
            prevSave?.join()
            withContext(Dispatchers.IO) {
                settingsStore.update { it.copy(cloudRuleManifestUrl = cleaned) }
            }
        }
        showMessage(
            if (cleaned.isEmpty()) "已恢复默认规则订阅地址" else "已保存自定义规则订阅地址"
        )
        return true
    }

    fun saveAndTestLlm(updatedSettings: AppSettings) {
        viewModelScope.launch {
            _isBusy.value = true
            _llmTestResult.value = null
            withContext(Dispatchers.IO) { settingsStore.saveAll(updatedSettings) }
            val result = withContext(Dispatchers.IO) { captureEngine.testLlmConnection() }
            _llmTestResult.value = result
            _isBusy.value = false
            result.onSuccess { showMessage("AI 连接测试成功") }
                .onFailure { showMessage("AI 连接失败：${it.message}") }
        }
    }

    // --- Exchange rates ---
    fun refreshNetworkRates(baseCurrency: String = "CNY") {
        viewModelScope.launch {
            _isBusy.value = true
            val result = withContext(Dispatchers.IO) { rateProvider.refreshFromNetwork(baseCurrency) }
            _isBusy.value = false
            result.onSuccess { count -> showMessage("已更新 $count 条实时汇率") }
                .onFailure { showMessage("汇率刷新失败：${it.message}") }
        }
    }

    fun saveCustomRate(fromCurrency: String, toCurrency: String, rateMicros: Long, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { rateProvider.saveCustomRate(fromCurrency, toCurrency, rateMicros) }
            showMessage("已覆盖自定义汇率：1 $fromCurrency = ${MoneyAmount.formatRate(rateMicros)} $toCurrency")
            onDone()
        }
    }

    // --- Recurring rules ---
    fun saveRecurringRule(rule: RecurringRuleEntity, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { ledgerService.saveRecurringRule(rule) }
            showMessage("已保存周期订阅「${rule.name}」")
            onDone()
        }
    }

    fun deleteRecurringRule(ruleId: Long) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { ledgerService.deleteRecurringRule(ruleId) }
            showMessage("已删除周期订阅")
        }
    }

    fun runDueRecurringRules() {
        viewModelScope.launch {
            _isBusy.value = true
            val count = withContext(Dispatchers.IO) {
                runCatching { ledgerService.processDueRecurringRules() }.getOrDefault(0)
            }
            _isBusy.value = false
            showMessage(if (count > 0) "已自动执行 $count 笔到期周期账单" else "当前暂无待自动入账的周期账单")
        }
    }

    fun confirmRecurringRuleRenewed(
        ruleId: Long,
        overrideAmountMicros: Long? = null,
        recordTransaction: Boolean = true,
        onDone: () -> Unit = {}
    ) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                ledgerService.confirmRecurringRuleRenewed(
                    ruleId = ruleId,
                    overrideAmountMicros = overrideAmountMicros,
                    recordTransaction = recordTransaction
                )
            }
            result.onSuccess { updated ->
                val msg = when {
                    overrideAmountMicros != null && recordTransaction -> "已改价续费「${updated.name}」并入账"
                    overrideAmountMicros != null -> "已更新「${updated.name}」价格并顺延至下期"
                    recordTransaction -> "已确认续费「${updated.name}」并生成流水"
                    else -> "已将「${updated.name}」顺延至下一周期"
                }
                showMessage(msg)
                onDone()
            }.onFailure { err ->
                showMessage("处理订阅失败：${err.message ?: "未知错误"}")
            }
        }
    }

    fun cancelRecurringRule(ruleId: Long, ruleName: String) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                ledgerService.cancelRecurringRule(ruleId)
            }
            result.onSuccess {
                showMessage("已停用「$ruleName」，可在「已停用」中随时恢复")
            }.onFailure { err ->
                showMessage("停用订阅失败：${err.message ?: "未知错误"}")
            }
        }
    }

    // --- Bill File Import ---
    fun previewCsvImport(fileName: String, bytes: ByteArray) {
        viewModelScope.launch {
            _csvImportDialog.value = CsvImportDialogState(fileName = fileName, bytes = bytes, isProcessing = true)
            val result = withContext(Dispatchers.IO) {
                billImporter.previewFile(fileName, ByteArrayInputStream(bytes))
            }
            _csvImportDialog.value = result.fold(
                onSuccess = { preview ->
                    CsvImportDialogState(fileName = fileName, bytes = bytes, preview = preview, isProcessing = false)
                },
                onFailure = { err ->
                    CsvImportDialogState(
                        fileName = fileName,
                        bytes = bytes,
                        isProcessing = false,
                        error = err.message ?: "账单文件解析失败"
                    )
                }
            )
        }
    }

    fun confirmCsvImport() {
        val current = _csvImportDialog.value ?: return
        val bytes = current.bytes ?: return
        viewModelScope.launch {
            _csvImportDialog.value = current.copy(isProcessing = true)
            val result = withContext(Dispatchers.IO) {
                billImporter.importFile(current.fileName, ByteArrayInputStream(bytes))
            }
            _csvImportDialog.value = null
            result.onSuccess { summary ->
                val extras = buildList {
                    if (summary.createdLedgers > 0) add("新建账本 ${summary.createdLedgers}")
                    if (summary.createdAccounts > 0) add("新建账户 ${summary.createdAccounts}")
                    if (summary.createdCategories > 0) add("新建分类 ${summary.createdCategories}")
                    if (summary.createdTags > 0) add("同步标签 ${summary.createdTags}")
                    if (summary.generatedRefundCount > 0) add("关联退款 ${summary.generatedRefundCount} 笔")
                    if (summary.attachedImageCount > 0) add("提取附件 ${summary.attachedImageCount} 张")
                }
                val detailSuffix = if (extras.isEmpty()) "" else "（${extras.joinToString(" · ")}）"
                showMessage(
                    "导入完成：新增 ${summary.importedCount} 笔，跳过重复 ${summary.skippedDuplicateCount} 笔$detailSuffix"
                )
            }.onFailure { err ->
                showMessage("导入失败：${err.message ?: "未知错误"}")
            }
        }
    }

    fun dismissCsvImportDialog() {
        _csvImportDialog.value = null
    }

    // --- WebDAV & Local Backup ---
    fun saveAndTestWebDav(updated: AppSettings) {
        viewModelScope.launch {
            _isBusy.value = true
            withContext(Dispatchers.IO) { settingsStore.saveAll(updated) }
            val result = withContext(Dispatchers.IO) { cloudSyncService.testWebDavConnection() }
            _isBusy.value = false
            result.onSuccess { msg ->
                _webDavStatusMessage.value = "连接成功：$msg"
                showMessage("WebDAV 连接成功")
                refreshRemoteBackups()
            }.onFailure { err ->
                _webDavStatusMessage.value = "连接失败：${err.message}"
                showMessage("WebDAV 连接失败：${err.message}")
            }
        }
    }

    fun uploadWebDavBackup(updated: AppSettings) {
        viewModelScope.launch {
            _isBusy.value = true
            withContext(Dispatchers.IO) { settingsStore.saveAll(updated) }
            val result = withContext(Dispatchers.IO) { cloudSyncService.uploadEncryptedBackup() }
            _isBusy.value = false
            result.onSuccess { file ->
                _webDavStatusMessage.value = "已上传：${file.name} (${file.sizeBytes / 1024} KB)"
                showMessage("加密备份已上传：${file.name}")
                refreshRemoteBackups()
            }.onFailure { err ->
                _webDavStatusMessage.value = "上传失败：${err.message}"
                showMessage("上传失败：${err.message}")
            }
        }
    }

    fun refreshRemoteBackups() {
        viewModelScope.launch {
            _isBusy.value = true
            val result = withContext(Dispatchers.IO) { cloudSyncService.listRemoteBackups() }
            _isBusy.value = false
            result.onSuccess { files ->
                _remoteBackups.value = files.sortedByDescending { it.modifiedAtMillis }
            }.onFailure { err ->
                _webDavStatusMessage.value = "拉取云端列表失败：${err.message}"
            }
        }
    }

    fun restoreRemoteBackup(remotePath: String) {
        viewModelScope.launch {
            _isBusy.value = true
            val result = withContext(Dispatchers.IO) { cloudSyncService.restoreEncryptedBackup(remotePath) }
            _isBusy.value = false
            result.onSuccess { msg ->
                _webDavStatusMessage.value = msg
                showMessage(msg)
            }.onFailure { err ->
                _webDavStatusMessage.value = "恢复失败：${err.message}"
                showMessage("恢复失败：${err.message}")
            }
        }
    }

    fun exportLocalBackup(passphrase: String, onBytesReady: (ByteArray) -> Unit) {
        viewModelScope.launch {
            _isBusy.value = true
            val result = withContext(Dispatchers.IO) {
                cloudSyncService.exportLocalEncryptedBytes(passphrase)
            }
            _isBusy.value = false
            result.onSuccess { bytes ->
                onBytesReady(bytes)
            }.onFailure { err ->
                showMessage("导出失败：${err.message ?: "请检查加密口令"}")
            }
        }
    }

    fun importLocalBackup(bytes: ByteArray, passphrase: String) {
        viewModelScope.launch {
            _isBusy.value = true
            val result = withContext(Dispatchers.IO) {
                cloudSyncService.importLocalEncryptedBytes(bytes, passphrase)
            }
            _isBusy.value = false
            result.onSuccess { msg ->
                showMessage(msg)
            }.onFailure { err ->
                showMessage("本地恢复失败：${err.message ?: "口令错误或文件已损坏"}")
            }
        }
    }

    /**
     * 先还原记录时冻结的主币种金额，仅当全局主币种切换为与 tx.baseCurrency 不同时再折算。
     */
    fun convertTxToDisplayBase(
        tx: TransactionEntity,
        displayBaseCurrency: String,
        rates: List<ExchangeRateEntity>
    ): Long {
        val frozenBaseAmount = MoneyAmount.convert(tx.origAmountMicros, tx.rateToBaseMicros)
        if (tx.baseCurrency.equals(displayBaseCurrency, ignoreCase = true)) {
            return frozenBaseAmount
        }
        val rate = resolveRateFromList(tx.baseCurrency, displayBaseCurrency, rates)
        return MoneyAmount.convert(frozenBaseAmount, rate)
    }

    private fun convertOrigAmountToDisplay(
        amountMicros: Long,
        origCurrency: String,
        displayCurrency: String,
        rates: List<ExchangeRateEntity>,
        rateCache: MutableMap<String, Long>
    ): Long {
        if (amountMicros <= 0L) return 0L
        val from = LedgerAnalytics.normalizeCurrency(origCurrency)
        val to = LedgerAnalytics.normalizeCurrency(displayCurrency)
        if (from == to) return amountMicros
        val rate = rateCache.getOrPut(from) { resolveRateFromList(from, to, rates) }
        return MoneyAmount.convert(amountMicros, rate)
    }

    fun resolveRateFromList(
        fromCurrency: String,
        toCurrency: String,
        rates: List<ExchangeRateEntity>
    ): Long = resolveExchangeRateFromList(fromCurrency, toCurrency, rates)

    // --- In-App Update actions ---
    fun openUpdateDialog(triggerCheckIfIdle: Boolean = true) {
        _showUpdateDialog.value = true
        if (triggerCheckIfIdle &&
            (_updateState.value is UpdateUiState.Idle || _updateState.value is UpdateUiState.Error)
        ) {
            checkForUpdates(manual = true)
        }
    }

    fun dismissUpdateDialog() {
        _showUpdateDialog.value = false
    }

    fun checkForUpdates(manual: Boolean) {
        if (_updateState.value is UpdateUiState.Downloading ||
            _updateState.value is UpdateUiState.Verifying
        ) {
            if (manual) _showUpdateDialog.value = true
            return
        }
        if (updateCheckJob?.isActive == true) {
            if (manual) {
                updateCheckUpgradeToManual = true
                _showUpdateDialog.value = true
                _updateState.value = UpdateUiState.Checking
            }
            return
        }

        updateCheckUpgradeToManual = manual
        updateCheckJob = viewModelScope.launch {
            try {
                pendingMirrorSaveJob?.join()
                val currentSettings = withContext(Dispatchers.IO) { settingsStore.getSnapshot() }
                if (!manual && !updateCheckUpgradeToManual) {
                    if (!currentSettings.autoCheckUpdateEnabled) return@launch
                    val now = System.currentTimeMillis()
                    val elapsed = now - currentSettings.lastUpdateCheckMillis
                    if (elapsed in 0L until UPDATE_CHECK_INTERVAL_MILLIS) return@launch
                } else {
                    _showUpdateDialog.value = true
                    _updateState.value = UpdateUiState.Checking
                }

                val result = withContext(Dispatchers.IO) {
                    appUpdateManager.checkLatestRelease(
                        currentVersionName = BuildConfig.VERSION_NAME,
                        buildType = BuildConfig.BUILD_TYPE,
                        mirrorPrefix = currentSettings.updateMirrorPrefix
                    )
                }

                if (result is UpdateCheckResult.UpdateAvailable || result is UpdateCheckResult.UpToDate) {
                    withContext(Dispatchers.IO) {
                        settingsStore.markUpdateChecked()
                    }
                }

                val reportToUser = manual || updateCheckUpgradeToManual
                when (result) {
                    is UpdateCheckResult.UpdateAvailable -> {
                        _updateState.value = UpdateUiState.Available(result.info)
                        if (reportToUser) {
                            _showUpdateDialog.value = true
                        }
                    }
                    is UpdateCheckResult.UpToDate -> {
                        if (reportToUser) {
                            _updateState.value = UpdateUiState.UpToDate(
                                currentVersion = result.currentVersion,
                                latestTag = result.latestTag
                            )
                        }
                    }
                    is UpdateCheckResult.Failed -> {
                        if (reportToUser) {
                            _updateState.value = UpdateUiState.Error(
                                message = result.reason,
                                fallbackUrl = result.fallbackUrl
                            )
                        }
                    }
                }
            } finally {
                updateCheckUpgradeToManual = false
            }
        }
    }

    fun startUpdateDownload(info: AppUpdateInfo) {
        val currentState = _updateState.value
        if (updateDownloadJob?.isActive == true &&
            (currentState is UpdateUiState.Downloading || currentState is UpdateUiState.Verifying)
        ) {
            return
        }

        val previousJob = updateDownloadJob
        val downloadToken = activeDownloadToken + 1L
        activeDownloadToken = downloadToken

        _updateState.value = UpdateUiState.Downloading(
            info = info,
            downloadedBytes = 0L,
            totalBytes = info.assetSizeBytes
        )

        updateDownloadJob = viewModelScope.launch {
            try {
                if (previousJob != null && previousJob.isActive) {
                    previousJob.cancelAndJoin()
                }
                if (activeDownloadToken != downloadToken) return@launch

                pendingMirrorSaveJob?.join()
                val mirror = withContext(Dispatchers.IO) { settingsStore.getSnapshot().updateMirrorPrefix }
                if (activeDownloadToken != downloadToken) return@launch

                val res = withContext(Dispatchers.IO) {
                    appUpdateManager.downloadAndVerify(
                        info = info,
                        mirrorPrefix = mirror,
                        onVerifying = {
                            if (activeDownloadToken == downloadToken) {
                                _updateState.value = UpdateUiState.Verifying(info)
                            }
                        },
                        onProgress = { downloaded, total ->
                            if (activeDownloadToken == downloadToken) {
                                _updateState.value = UpdateUiState.Downloading(
                                    info = info,
                                    downloadedBytes = downloaded,
                                    totalBytes = if (total > 0L) total else info.assetSizeBytes
                                )
                            }
                        }
                    )
                }
                if (activeDownloadToken != downloadToken) return@launch

                res.onSuccess { verified ->
                    if (activeDownloadToken == downloadToken) {
                        _updateState.value = UpdateUiState.ReadyToInstall(
                            info = info,
                            apkFile = verified.file,
                            sha256Verified = verified.sha256Verified
                        )
                    }
                }.onFailure { err ->
                    if (activeDownloadToken != downloadToken) return@onFailure
                    if (err is CancellationException) {
                        _updateState.value = UpdateUiState.Available(info)
                    } else {
                        _updateState.value = UpdateUiState.Error(
                            message = err.message ?: "下载或校验失败",
                            fallbackUrl = info.htmlUrl,
                            info = info
                        )
                    }
                }
            } catch (_: CancellationException) {
                if (activeDownloadToken == downloadToken) {
                    _updateState.value = UpdateUiState.Available(info)
                }
            }
        }
    }

    fun cancelUpdateDownload() {
        val cur = _updateState.value
        if (cur !is UpdateUiState.Downloading && cur !is UpdateUiState.Verifying) {
            return
        }
        activeDownloadToken += 1L
        updateDownloadJob?.cancel()
        val info = when (cur) {
            is UpdateUiState.Downloading -> cur.info
            is UpdateUiState.Verifying -> cur.info
            else -> null
        }
        if (info != null) {
            _updateState.value = UpdateUiState.Available(info)
        }
        showMessage("已取消下载")
    }

    fun ignoreUpdateVersion(tagName: String) {
        updateSettings { it.copy(ignoredUpdateTag = tagName) }
        _showUpdateDialog.value = false
        showMessage("已忽略 $tagName 的新版本提醒，可随时在「检查更新」中手动升级")
    }

    fun saveUpdateMirrorPrefix(prefix: String): Boolean {
        return when (val validation = AppUpdateManager.validateMirrorPrefix(prefix)) {
            is AppUpdateManager.MirrorPrefixValidation.Invalid -> {
                showMessage(validation.reason)
                false
            }
            is AppUpdateManager.MirrorPrefixValidation.Valid -> {
                val normalized = validation.normalizedPrefix
                val prevSave = pendingMirrorSaveJob
                pendingMirrorSaveJob = viewModelScope.launch {
                    prevSave?.join()
                    withContext(Dispatchers.IO) {
                        settingsStore.update { it.copy(updateMirrorPrefix = normalized) }
                    }
                }
                showMessage(
                    if (normalized.isEmpty()) "已清除下载镜像加速前缀" else "已保存下载镜像加速前缀"
                )
                true
            }
        }
    }

    fun canRequestPackageInstalls(context: Context): Boolean =
        appUpdateManager.canRequestPackageInstalls(context)

    fun openUnknownAppSourcesSettings(context: Context) {
        runCatching {
            context.startActivity(appUpdateManager.createUnknownAppSourcesIntent(context))
        }.onFailure {
            showMessage("无法直接跳转安装权限页，请在系统设置中搜索「安装未知应用」")
        }
    }

    fun installReadyUpdate(context: Context) {
        val ready = _updateState.value as? UpdateUiState.ReadyToInstall ?: return
        if (!ready.apkFile.exists() || ready.apkFile.length() <= 0L) {
            _updateState.value = UpdateUiState.Available(ready.info)
            showMessage("安装包缓存已被系统清理，请重新下载")
            return
        }
        if (!appUpdateManager.canRequestPackageInstalls(context)) {
            openUnknownAppSourcesSettings(context)
            showMessage("请先开启「允许安装未知应用」，返回后即可一键安装")
            return
        }
        appUpdateManager.launchApkInstaller(context, ready.apkFile)
            .onFailure { err ->
                if (!ready.apkFile.exists() || ready.apkFile.length() <= 0L) {
                    _updateState.value = UpdateUiState.Available(ready.info)
                    showMessage("安装包缓存已失效，请重新下载")
                } else {
                    showMessage("拉起系统安装器失败：${err.message ?: "请尝试用浏览器下载安装"}")
                }
            }
    }

    fun openUpdateReleasePage(context: Context, url: String = AppUpdateManager.DEFAULT_RELEASE_PAGE_URL) {
        if (!appUpdateManager.openReleaseInBrowser(context, url)) {
            showMessage("未找到可用的浏览器应用，请手动前往 GitHub Releases 下载")
        }
    }

    companion object {
        private const val UPDATE_CHECK_INTERVAL_MILLIS = 24L * 60L * 60L * 1000L
    }
}

class KairoViewModelFactory(
    private val container: AppContainer
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(KairoMainViewModel::class.java)) {
            return KairoMainViewModel(container) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
    }
}
