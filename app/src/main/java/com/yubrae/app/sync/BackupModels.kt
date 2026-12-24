package com.yubrae.app.sync

import com.yubrae.app.core.model.CurrencyCatalog
import com.yubrae.app.data.db.AccountAliasEntity
import com.yubrae.app.data.db.AccountEntity
import com.yubrae.app.data.db.BudgetEntity
import com.yubrae.app.data.db.CaptureChannel
import com.yubrae.app.data.db.CategoryEntity
import com.yubrae.app.data.db.DebtRecordEntity
import com.yubrae.app.data.db.DebtStatus
import com.yubrae.app.data.db.ExchangeRateEntity
import com.yubrae.app.data.db.InstallmentPlanEntity
import com.yubrae.app.data.db.LedgerEntity
import com.yubrae.app.data.db.ParseRuleEntity
import com.yubrae.app.data.db.RawCaptureLogEntity
import com.yubrae.app.data.db.RecurringExecutionMode
import com.yubrae.app.data.db.RecurringRuleEntity
import com.yubrae.app.data.db.ReimburseStatus
import com.yubrae.app.data.db.TagEntity
import com.yubrae.app.data.db.TransactionEntity
import com.yubrae.app.data.db.TransactionStatus
import com.yubrae.app.data.db.TransactionType
import com.yubrae.app.data.prefs.AppSettings
import com.yubrae.app.data.prefs.CustomAssetGroup
import com.yubrae.app.data.prefs.ThemeMode
import com.yubrae.app.data.prefs.ThemeStyle
import com.yubrae.app.data.prefs.normalizeAccountAssetGroupOverrides
import com.yubrae.app.data.prefs.normalizeAssetGroupTitleOverrides
import com.yubrae.app.data.prefs.normalizeCustomAssetGroups
import kotlinx.serialization.Serializable

/**
 * 完整备份快照 DTO，覆盖全部 Room 数据表及关键 AppSettings。
 */
@Serializable
data class KairoBackupSnapshot(
    val formatVersion: Int = CURRENT_FORMAT_VERSION,
    val exportedAtMillis: Long = System.currentTimeMillis(),
    val appName: String = APP_NAME,
    val settings: SettingsSnapshotDto = SettingsSnapshotDto(),
    val accounts: List<AccountDto> = emptyList(),
    val categories: List<CategoryDto> = emptyList(),
    val transactions: List<TransactionDto> = emptyList(),
    val exchangeRates: List<ExchangeRateDto> = emptyList(),
    val accountAliases: List<AccountAliasDto> = emptyList(),
    val parseRules: List<ParseRuleDto> = emptyList(),
    val rawCaptureLogs: List<RawCaptureLogDto> = emptyList(),
    val budgets: List<BudgetDto> = emptyList(),
    val recurringRules: List<RecurringRuleDto> = emptyList(),
    val ledgers: List<LedgerDto> = emptyList(),
    val debts: List<DebtRecordDto> = emptyList(),
    val installments: List<InstallmentPlanDto> = emptyList(),
    val tags: List<TagDto> = emptyList()
) {
    companion object {
        const val CURRENT_FORMAT_VERSION = 3
        const val APP_NAME = "Yubrae"
        const val LEGACY_APP_NAME = "KairoLedger"
    }
}

@Serializable
data class SettingsSnapshotDto(
    val baseCurrency: String = CurrencyCatalog.DEFAULT_BASE_CURRENCY,
    val pinnedCurrencies: List<String> = CurrencyCatalog.PINNED_CURRENCIES,
    val themeMode: String = ThemeMode.SYSTEM.name,
    val dynamicColor: Boolean = false,
    val themeStyle: String = ThemeStyle.YIMU_FRESH,
    val activeLedgerId: Long = 0L,
    val privacyMaskEnabled: Boolean = false,
    val biometricLockEnabled: Boolean = false,
    val floatingRichEditorEnabled: Boolean = true,
    val notificationCaptureEnabled: Boolean = true,
    val smsCaptureEnabled: Boolean = true,
    val autoAccountingBridgeEnabled: Boolean = true,
    val floatingConfirmEnabled: Boolean = true,
    val floatingAutoConfirmSeconds: Int = 8,
    val defaultPendingWhenUncertain: Boolean = false,
    val llmEnabled: Boolean = false,
    val llmBaseUrl: String = "https://api.openai.com/v1",
    val llmModel: String = "gpt-4o-mini",
    val webDavRemoteDir: String = "/Yubrae",
    val autoBackupEnabled: Boolean = false,
    val oledPureBlack: Boolean = false,
    val greenExpenseMode: Boolean = false,
    val accessibilityOrderDetailEnabled: Boolean = true,
    val hiddenAssetAccountIds: List<Long> = emptyList(),
    val hiddenAssetModules: List<String> = emptyList(),
    val assetGroupOrder: List<String> = emptyList(),
    val collapsedAssetGroups: List<String> = emptyList(),
    val customAssetGroups: List<CustomAssetGroup> = emptyList(),
    val assetGroupTitleOverrides: Map<String, String> = emptyMap(),
    val accountAssetGroupOverrides: Map<Long, String> = emptyMap(),
    val liquidGlassTransparency: Int = 50,
    val dismissedPresetCategories: List<String> = emptyList(),
    val dismissedPresetTags: List<String> = emptyList()
)

@Serializable
data class AccountDto(
    val id: Long = 0L,
    val name: String,
    val groupType: String,
    val currencyCode: String,
    val balanceMicros: Long = 0L,
    val creditLimitMicros: Long = 0L,
    val billingDay: Int? = null,
    val repaymentDay: Int? = null,
    val icon: String = "wallet",
    val colorHex: Long = 0xFF0B57D0L,
    val includeInNetWorth: Boolean = true,
    val sortOrder: Int = 0,
    val archived: Boolean = false,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
    val note: String = ""
)

@Serializable
data class TransactionDto(
    val id: Long = 0L,
    val type: String,
    val timestamp: Long,
    val origAmountMicros: Long,
    val origCurrency: String,
    val accountId: Long,
    val accountAmountMicros: Long,
    val accountCurrency: String,
    val toAccountId: Long? = null,
    val toAmountMicros: Long? = null,
    val toCurrency: String? = null,
    val rateToAccountMicros: Long = 1_000_000L,
    val rateToBaseMicros: Long = 1_000_000L,
    val baseCurrency: String = "CNY",
    val categoryId: Long? = null,
    val merchant: String = "",
    val note: String = "",
    val tags: String = "",
    val reimburseStatus: String = ReimburseStatus.NONE,
    val sourceType: String = CaptureChannel.MANUAL,
    val rawEventId: Long? = null,
    val status: String = TransactionStatus.CONFIRMED,
    val ledgerId: Long = 1L,
    val excludeFromStats: Boolean = false,
    val excludeFromBudget: Boolean = false,
    val refundOfTxId: Long? = null,
    val attachmentPaths: String = "",
    val reimbursedTxId: Long? = null,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
    val discountAmountMicros: Long = 0L,
    val feeAmountMicros: Long = 0L
)

@Serializable
data class CategoryDto(
    val id: Long = 0L,
    val parentId: Long? = null,
    val name: String,
    val type: String,
    val icon: String = "category",
    val colorHex: Long = 0xFF0B57D0L,
    val sortOrder: Int = 0,
    val isSystem: Boolean = true
)

@Serializable
data class ExchangeRateDto(
    val id: Long = 0L,
    val baseCurrency: String,
    val targetCurrency: String,
    val rateMicros: Long,
    val date: String,
    val source: String,
    val updatedAt: Long = 0L
)

@Serializable
data class AccountAliasDto(
    val id: Long = 0L,
    val accountId: Long,
    val matchType: String,
    val pattern: String,
    val priority: Int = 50,
    val enabled: Boolean = true
)

@Serializable
data class ParseRuleDto(
    val id: Long = 0L,
    val name: String,
    val sourcePackage: String = "*",
    val channelType: String = "ANY",
    val regexPattern: String,
    val transactionType: String = TransactionType.EXPENSE,
    val amountGroup: Int = 1,
    val currencyGroup: Int = 0,
    val defaultCurrency: String = "CNY",
    val accountHintGroup: Int = 0,
    val merchantGroup: Int = 0,
    val defaultCategoryName: String = "其他支出",
    val priority: Int = 50,
    val enabled: Boolean = true,
    val isBuiltIn: Boolean = false
)

@Serializable
data class RawCaptureLogDto(
    val id: Long = 0L,
    val channel: String,
    val sourcePackage: String,
    val title: String,
    val content: String,
    val capturedAt: Long = 0L,
    val parseStatus: String,
    val parserUsed: String = "",
    val extractedJson: String = "",
    val linkedTransactionId: Long? = null,
    val errorMessage: String = ""
)

@Serializable
data class BudgetDto(
    val id: Long = 0L,
    val name: String,
    val categoryId: Long? = null,
    val period: String = "MONTHLY",
    val limitAmountMicros: Long,
    val currencyCode: String = "CNY",
    val enabled: Boolean = true,
    val ledgerId: Long = 1L,
    val rolloverEnabled: Boolean = false
)

@Serializable
data class LedgerDto(
    val id: Long = 0L,
    val name: String,
    val currencyCode: String = "CNY",
    val icon: String = "menu_book",
    val colorHex: Long = 0xFF2AA876L,
    val sortOrder: Int = 0,
    val archived: Boolean = false,
    val createdAt: Long = 0L
)

@Serializable
data class DebtRecordDto(
    val id: Long = 0L,
    val direction: String,
    val personName: String,
    val amountMicros: Long,
    val settledAmountMicros: Long = 0L,
    val currencyCode: String = "CNY",
    val accountId: Long? = null,
    val dueDateMillis: Long? = null,
    val note: String = "",
    val status: String = DebtStatus.OPEN,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
    val includeInNetWorth: Boolean = false
)

@Serializable
data class InstallmentPlanDto(
    val id: Long = 0L,
    val accountId: Long,
    val name: String,
    val totalAmountMicros: Long,
    val feePerPeriodMicros: Long = 0L,
    val currencyCode: String = "CNY",
    val totalPeriods: Int,
    val completedPeriods: Int = 0,
    val billingDay: Int = 5,
    val nextDueMillis: Long,
    val categoryId: Long? = null,
    val enabled: Boolean = true,
    val createdAt: Long = 0L
)

@Serializable
data class RecurringRuleDto(
    val id: Long = 0L,
    val name: String,
    val type: String = TransactionType.EXPENSE,
    val amountMicros: Long,
    val currencyCode: String,
    val accountId: Long,
    val toAccountId: Long? = null,
    val categoryId: Long? = null,
    val merchant: String = "",
    val note: String = "",
    val cycleType: String = "MONTHLY",
    val dayOfCycle: Int = 1,
    val nextRunEpochMillis: Long,
    val enabled: Boolean = true,
    val remindDaysBefore: Int = 3,
    val executionMode: String = RecurringExecutionMode.AUTO_RECORD,
    val isTrial: Boolean = false,
    val trialEndEpochMillis: Long? = null,
    val lastRemindedCycleMillis: Long = 0L,
    val tags: String = ""
)

@Serializable
data class TagDto(
    val id: Long = 0L,
    val name: String,
    val groupName: String = "常用",
    val colorHex: Long = 0xFF2AA876L,
    val sortOrder: Int = 0,
    val isSystem: Boolean = true,
    val icon: String = ""
)

internal fun AppSettings.toSnapshotDto(): SettingsSnapshotDto = SettingsSnapshotDto(
    baseCurrency = baseCurrency,
    pinnedCurrencies = pinnedCurrencies,
    themeMode = themeMode.name,
    dynamicColor = dynamicColor,
    themeStyle = themeStyle,
    activeLedgerId = activeLedgerId,
    privacyMaskEnabled = privacyMaskEnabled,
    biometricLockEnabled = biometricLockEnabled,
    floatingRichEditorEnabled = floatingRichEditorEnabled,
    notificationCaptureEnabled = notificationCaptureEnabled,
    smsCaptureEnabled = smsCaptureEnabled,
    autoAccountingBridgeEnabled = autoAccountingBridgeEnabled,
    floatingConfirmEnabled = floatingConfirmEnabled,
    floatingAutoConfirmSeconds = floatingAutoConfirmSeconds,
    defaultPendingWhenUncertain = defaultPendingWhenUncertain,
    llmEnabled = llmEnabled,
    llmBaseUrl = llmBaseUrl,
    llmModel = llmModel,
    webDavRemoteDir = webDavRemoteDir,
    autoBackupEnabled = autoBackupEnabled,
    oledPureBlack = oledPureBlack,
    greenExpenseMode = greenExpenseMode,
    accessibilityOrderDetailEnabled = accessibilityOrderDetailEnabled,
    hiddenAssetAccountIds = hiddenAssetAccountIds.sorted(),
    hiddenAssetModules = hiddenAssetModules.sorted(),
    assetGroupOrder = assetGroupOrder.map { it.trim() }.filter { it.isNotEmpty() }.distinct(),
    collapsedAssetGroups = collapsedAssetGroups.map { it.trim() }.filter { it.isNotEmpty() }.sorted(),
    customAssetGroups = normalizeCustomAssetGroups(customAssetGroups),
    assetGroupTitleOverrides = normalizeAssetGroupTitleOverrides(assetGroupTitleOverrides),
    accountAssetGroupOverrides = normalizeAccountAssetGroupOverrides(accountAssetGroupOverrides),
    liquidGlassTransparency = liquidGlassTransparency.coerceIn(0, 100),
    dismissedPresetCategories = dismissedPresetCategories.map { it.trim() }.filter { it.isNotEmpty() }.distinct().sorted(),
    dismissedPresetTags = dismissedPresetTags.map { it.trim() }.filter { it.isNotEmpty() }.distinct().sorted()
)

internal fun SettingsSnapshotDto.applyOnto(current: AppSettings): AppSettings = current.copy(
    baseCurrency = baseCurrency.ifBlank { CurrencyCatalog.DEFAULT_BASE_CURRENCY },
    pinnedCurrencies = pinnedCurrencies.ifEmpty { CurrencyCatalog.PINNED_CURRENCIES },
    themeMode = runCatching { ThemeMode.valueOf(themeMode) }.getOrDefault(ThemeMode.SYSTEM),
    dynamicColor = dynamicColor,
    themeStyle = themeStyle.ifBlank { ThemeStyle.YIMU_FRESH },
    activeLedgerId = activeLedgerId,
    privacyMaskEnabled = privacyMaskEnabled,
    biometricLockEnabled = biometricLockEnabled,
    floatingRichEditorEnabled = floatingRichEditorEnabled,
    notificationCaptureEnabled = notificationCaptureEnabled,
    smsCaptureEnabled = smsCaptureEnabled,
    autoAccountingBridgeEnabled = autoAccountingBridgeEnabled,
    floatingConfirmEnabled = floatingConfirmEnabled,
    floatingAutoConfirmSeconds = floatingAutoConfirmSeconds,
    defaultPendingWhenUncertain = defaultPendingWhenUncertain,
    llmEnabled = llmEnabled,
    llmBaseUrl = llmBaseUrl.ifBlank { current.llmBaseUrl },
    llmModel = llmModel.ifBlank { current.llmModel },
    webDavRemoteDir = webDavRemoteDir.ifBlank { current.webDavRemoteDir },
    autoBackupEnabled = autoBackupEnabled,
    oledPureBlack = oledPureBlack,
    greenExpenseMode = greenExpenseMode,
    accessibilityOrderDetailEnabled = accessibilityOrderDetailEnabled,
    hiddenAssetAccountIds = hiddenAssetAccountIds.toSet(),
    hiddenAssetModules = hiddenAssetModules.map { it.trim() }.filter { it.isNotEmpty() }.toSet(),
    assetGroupOrder = assetGroupOrder.map { it.trim() }.filter { it.isNotEmpty() }.distinct(),
    collapsedAssetGroups = collapsedAssetGroups.map { it.trim() }.filter { it.isNotEmpty() }.toSet(),
    customAssetGroups = normalizeCustomAssetGroups(customAssetGroups),
    assetGroupTitleOverrides = normalizeAssetGroupTitleOverrides(assetGroupTitleOverrides),
    accountAssetGroupOverrides = normalizeAccountAssetGroupOverrides(accountAssetGroupOverrides),
    liquidGlassTransparency = liquidGlassTransparency.coerceIn(0, 100),
    dismissedPresetCategories = dismissedPresetCategories.map { it.trim() }.filter { it.isNotEmpty() }.toSet(),
    dismissedPresetTags = dismissedPresetTags.map { it.trim() }.filter { it.isNotEmpty() }.toSet()
)

internal fun AccountEntity.toDto() = AccountDto(
    id, name, groupType, currencyCode, balanceMicros, creditLimitMicros,
    billingDay, repaymentDay, icon, colorHex, includeInNetWorth, sortOrder,
    archived, createdAt, updatedAt, note
)

internal fun AccountDto.toEntity() = AccountEntity(
    id, name, groupType, currencyCode, balanceMicros, creditLimitMicros,
    billingDay, repaymentDay, icon, colorHex, includeInNetWorth, sortOrder,
    archived, createdAt, updatedAt, note
)

internal fun TransactionEntity.toDto() = TransactionDto(
    id, type, timestamp, origAmountMicros, origCurrency, accountId,
    accountAmountMicros, accountCurrency, toAccountId, toAmountMicros, toCurrency,
    rateToAccountMicros, rateToBaseMicros, baseCurrency, categoryId, merchant,
    note, tags, reimburseStatus, sourceType, rawEventId, status,
    ledgerId, excludeFromStats, excludeFromBudget, refundOfTxId, attachmentPaths, reimbursedTxId,
    createdAt, updatedAt, discountAmountMicros, feeAmountMicros
)

internal fun TransactionDto.toEntity() = TransactionEntity(
    id, type, timestamp, origAmountMicros, origCurrency, accountId,
    accountAmountMicros, accountCurrency, toAccountId, toAmountMicros, toCurrency,
    rateToAccountMicros, rateToBaseMicros, baseCurrency, categoryId, merchant,
    note, tags, reimburseStatus, sourceType, rawEventId, status,
    ledgerId, excludeFromStats, excludeFromBudget, refundOfTxId, attachmentPaths, reimbursedTxId,
    createdAt, updatedAt, discountAmountMicros, feeAmountMicros
)

internal fun CategoryEntity.toDto() = CategoryDto(
    id, parentId, name, type, icon, colorHex, sortOrder, isSystem
)

internal fun CategoryDto.toEntity() = CategoryEntity(
    id, parentId, name, type, icon, colorHex, sortOrder, isSystem
)

internal fun ExchangeRateEntity.toDto() = ExchangeRateDto(
    id, baseCurrency, targetCurrency, rateMicros, date, source, updatedAt
)

internal fun ExchangeRateDto.toEntity() = ExchangeRateEntity(
    id, baseCurrency, targetCurrency, rateMicros, date, source, updatedAt
)

internal fun AccountAliasEntity.toDto() = AccountAliasDto(
    id, accountId, matchType, pattern, priority, enabled
)

internal fun AccountAliasDto.toEntity() = AccountAliasEntity(
    id, accountId, matchType, pattern, priority, enabled
)

internal fun ParseRuleEntity.toDto() = ParseRuleDto(
    id, name, sourcePackage, channelType, regexPattern, transactionType,
    amountGroup, currencyGroup, defaultCurrency, accountHintGroup,
    merchantGroup, defaultCategoryName, priority, enabled, isBuiltIn
)

internal fun ParseRuleDto.toEntity() = ParseRuleEntity(
    id, name, sourcePackage, channelType, regexPattern, transactionType,
    amountGroup, currencyGroup, defaultCurrency, accountHintGroup,
    merchantGroup, defaultCategoryName, priority, enabled, isBuiltIn
)

internal fun RawCaptureLogEntity.toDto() = RawCaptureLogDto(
    id, channel, sourcePackage, title, content, capturedAt,
    parseStatus, parserUsed, extractedJson, linkedTransactionId, errorMessage
)

internal fun RawCaptureLogDto.toEntity() = RawCaptureLogEntity(
    id, channel, sourcePackage, title, content, capturedAt,
    parseStatus, parserUsed, extractedJson, linkedTransactionId, errorMessage
)

internal fun BudgetEntity.toDto() = BudgetDto(
    id, name, categoryId, period, limitAmountMicros, currencyCode, enabled, ledgerId, rolloverEnabled
)

internal fun BudgetDto.toEntity() = BudgetEntity(
    id, name, categoryId, period, limitAmountMicros, currencyCode, enabled, ledgerId, rolloverEnabled
)

internal fun LedgerEntity.toDto() = LedgerDto(
    id, name, currencyCode, icon, colorHex, sortOrder, archived, createdAt
)

internal fun LedgerDto.toEntity() = LedgerEntity(
    id, name, currencyCode, icon, colorHex, sortOrder, archived, createdAt
)

internal fun DebtRecordEntity.toDto() = DebtRecordDto(
    id, direction, personName, amountMicros, settledAmountMicros, currencyCode,
    accountId, dueDateMillis, note, status, createdAt, updatedAt, includeInNetWorth
)

internal fun DebtRecordDto.toEntity() = DebtRecordEntity(
    id, direction, personName, amountMicros, settledAmountMicros, currencyCode,
    accountId, dueDateMillis, note, status, createdAt, updatedAt, includeInNetWorth
)

internal fun InstallmentPlanEntity.toDto() = InstallmentPlanDto(
    id, accountId, name, totalAmountMicros, feePerPeriodMicros, currencyCode,
    totalPeriods, completedPeriods, billingDay, nextDueMillis, categoryId, enabled, createdAt
)

internal fun InstallmentPlanDto.toEntity() = InstallmentPlanEntity(
    id, accountId, name, totalAmountMicros, feePerPeriodMicros, currencyCode,
    totalPeriods, completedPeriods, billingDay, nextDueMillis, categoryId, enabled, createdAt
)

internal fun RecurringRuleEntity.toDto() = RecurringRuleDto(
    id = id,
    name = name,
    type = type,
    amountMicros = amountMicros,
    currencyCode = currencyCode,
    accountId = accountId,
    toAccountId = toAccountId,
    categoryId = categoryId,
    merchant = merchant,
    note = note,
    cycleType = cycleType,
    dayOfCycle = dayOfCycle,
    nextRunEpochMillis = nextRunEpochMillis,
    enabled = enabled,
    remindDaysBefore = remindDaysBefore,
    executionMode = executionMode,
    isTrial = isTrial,
    trialEndEpochMillis = trialEndEpochMillis,
    lastRemindedCycleMillis = lastRemindedCycleMillis,
    tags = tags
)

internal fun RecurringRuleDto.toEntity() = RecurringRuleEntity(
    id = id,
    name = name,
    type = type,
    amountMicros = amountMicros,
    currencyCode = currencyCode,
    accountId = accountId,
    toAccountId = toAccountId,
    categoryId = categoryId,
    merchant = merchant,
    note = note,
    cycleType = cycleType,
    dayOfCycle = dayOfCycle,
    nextRunEpochMillis = nextRunEpochMillis,
    enabled = enabled,
    remindDaysBefore = remindDaysBefore,
    executionMode = executionMode.ifBlank { RecurringExecutionMode.AUTO_RECORD },
    isTrial = isTrial,
    trialEndEpochMillis = trialEndEpochMillis,
    lastRemindedCycleMillis = lastRemindedCycleMillis,
    tags = tags
)

internal fun TagEntity.toDto() = TagDto(
    id, name, groupName, colorHex, sortOrder, isSystem, icon
)

internal fun TagDto.toEntity() = TagEntity(
    id, name, groupName, colorHex, sortOrder, isSystem, icon
)
