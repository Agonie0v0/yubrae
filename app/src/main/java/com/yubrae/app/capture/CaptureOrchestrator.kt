package com.yubrae.app.capture

import android.content.Context
import com.yubrae.app.capture.rules.JsCategoryMapper
import com.yubrae.app.capture.rules.SandboxedJsRuleEngine
import com.yubrae.app.capture.screen.ScreenBillParser
import com.yubrae.app.capture.screen.ScreenPageKind
import com.yubrae.app.capture.screen.ScreenParseOutcome
import com.yubrae.app.capture.screen.ScreenSnapshot
import com.yubrae.app.core.contract.CaptureEngine
import com.yubrae.app.core.contract.CaptureHandleResult
import com.yubrae.app.core.contract.CaptureInput
import com.yubrae.app.core.contract.DevicePermissionReport
import com.yubrae.app.core.contract.LedgerService
import com.yubrae.app.core.contract.ParsedBillDraft
import com.yubrae.app.core.contract.RecordTransactionRequest
import com.yubrae.app.core.model.CurrencyCatalog
import com.yubrae.app.data.db.AccountAliasDao
import com.yubrae.app.data.db.AccountAliasEntity
import com.yubrae.app.data.db.AccountDao
import com.yubrae.app.data.db.AccountEntity
import com.yubrae.app.data.db.AccountGroup
import com.yubrae.app.data.db.AliasMatchType
import com.yubrae.app.data.db.CaptureChannel
import com.yubrae.app.data.db.CategoryDao
import com.yubrae.app.data.db.CategoryEntity
import com.yubrae.app.data.db.KairoDatabase
import com.yubrae.app.data.db.ParseRuleDao
import com.yubrae.app.data.db.ParseRuleEntity
import com.yubrae.app.data.db.ParseStatus
import com.yubrae.app.data.db.RawCaptureLogDao
import com.yubrae.app.data.db.RawCaptureLogEntity
import com.yubrae.app.data.db.TagTextCodec
import com.yubrae.app.data.db.TransactionDao
import com.yubrae.app.data.db.TransactionEntity
import com.yubrae.app.data.db.TransactionStatus
import com.yubrae.app.data.db.TransactionType
import com.yubrae.app.data.prefs.AppSettings
import com.yubrae.app.data.prefs.SettingsStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Locale
import kotlin.math.abs

/**
 * 自动记账核心编排器：
 * 原始报文先入库 -> 噪声过滤 -> 本地规则 -> AI兜底 -> 60s跨渠道去重融合 -> LedgerService 事务落账 -> 悬浮确认弹窗/通知降级。
 * 主构造函数支持纯 JVM + Fake DAO 单元测试；次构造函数供 AppContainer 注入生产依赖。
 */
class CaptureOrchestrator(
    private val rawCaptureLogDao: RawCaptureLogDao,
    private val accountAliasDao: AccountAliasDao,
    private val parseRuleDao: ParseRuleDao,
    private val accountDao: AccountDao,
    private val categoryDao: CategoryDao,
    private val transactionDao: TransactionDao,
    private val ledgerService: LedgerService,
    private val localRuleParser: LocalRuleParser = LocalRuleParser(),
    private val llmBillParser: LlmBillParser = LlmBillParser(OkHttpClient()),
    private val deduplicator: CaptureDeduplicator = CaptureDeduplicator(),
    private val settingsProvider: suspend () -> AppSettings = { AppSettings() },
    private val floatingPromptLauncher: suspend (
        transactionId: Long,
        draft: ParsedBillDraft,
        accountName: String,
        settings: AppSettings
    ) -> Unit = { _, _, _, _ -> },
    private val permissionInspector: suspend () -> DevicePermissionReport = { defaultUnsupportedPermissionReport() },
    private val rootGranter: suspend () -> Result<String> = {
        Result.failure(UnsupportedOperationException("仅支持在 Android 设备执行 Root 授权"))
    },
    private val richFloatingPromptLauncher: (suspend (
        transactionId: Long,
        draft: ParsedBillDraft,
        accountName: String,
        accountAmountMicros: Long,
        accountCurrency: String,
        sourceBadge: String,
        settings: AppSettings
    ) -> Unit)? = null,
    private val jsRuleEngine: SandboxedJsRuleEngine? = null,
    private val zoneId: ZoneId = ZoneId.systemDefault()
) : CaptureEngine {

    constructor(
        context: Context,
        db: KairoDatabase,
        settingsStore: SettingsStore,
        okHttpClient: OkHttpClient,
        ledgerService: LedgerService,
        jsRuleEngine: SandboxedJsRuleEngine? = null
    ) : this(
        rawCaptureLogDao = db.rawCaptureLogDao(),
        accountAliasDao = db.accountAliasDao(),
        parseRuleDao = db.parseRuleDao(),
        accountDao = db.accountDao(),
        categoryDao = db.categoryDao(),
        transactionDao = db.transactionDao(),
        ledgerService = ledgerService,
        localRuleParser = LocalRuleParser(),
        llmBillParser = LlmBillParser(okHttpClient),
        deduplicator = CaptureDeduplicator(),
        settingsProvider = { settingsStore.getSnapshot() },
        floatingPromptLauncher = { txId, draft, accountName, settings ->
            FloatingConfirmService.showOrNotify(
                context = context.applicationContext,
                transactionId = txId,
                draft = draft,
                accountName = accountName,
                autoConfirmSeconds = settings.floatingAutoConfirmSeconds
            )
        },
        permissionInspector = { AndroidPermissionHelper.inspectPermissions(context.applicationContext) },
        rootGranter = { AndroidPermissionHelper.tryRootGrantPermissions(context.applicationContext) },
        richFloatingPromptLauncher = { txId, draft, accountName, accountAmountMicros, accountCurrency, sourceBadge, settings ->
            FloatingConfirmService.showOrNotify(
                context = context.applicationContext,
                transactionId = txId,
                draft = draft,
                accountName = accountName,
                autoConfirmSeconds = settings.floatingAutoConfirmSeconds,
                accountAmountMicros = accountAmountMicros,
                accountCurrency = accountCurrency,
                sourceBadge = sourceBadge
            )
        },
        jsRuleEngine = jsRuleEngine
    )

    private val captureMutex = Mutex()

    override fun observeCaptureLogs(limit: Int): Flow<List<RawCaptureLogEntity>> =
        rawCaptureLogDao.observeRecent(limit)

    override fun observeAccountAliases(): Flow<List<AccountAliasEntity>> =
        accountAliasDao.observeAll()

    override fun observeParseRules(): Flow<List<ParseRuleEntity>> =
        parseRuleDao.observeAll()

    override suspend fun handleIncomingCapture(
        input: CaptureInput,
        showFloatingPrompt: Boolean
    ): CaptureHandleResult {
        // 1. 原始报文永远先插入 raw_capture_logs
        val initialLog = RawCaptureLogEntity(
            channel = input.channel,
            sourcePackage = input.sourcePackage,
            title = input.title,
            content = input.content,
            capturedAt = input.timestamp,
            parseStatus = ParseStatus.FAILED
        )
        val logId = rawCaptureLogDao.insert(initialLog)

        val settings = runCatching { settingsProvider() }.getOrDefault(AppSettings())

        if (!isChannelEnabled(input, settings)) {
            val msg = "采集通道 ${input.channel} 已关闭"
            rawCaptureLogDao.update(
                initialLog.copy(
                    id = logId,
                    parseStatus = ParseStatus.IGNORED,
                    errorMessage = msg
                )
            )
            return CaptureHandleResult(logId = logId, status = ParseStatus.IGNORED, message = msg)
        }

        // 2. 噪声过滤
        if (localRuleParser.isNoise(input.title, input.content)) {
            val msg = "非动账噪声通知已过滤"
            rawCaptureLogDao.update(
                initialLog.copy(
                    id = logId,
                    parseStatus = ParseStatus.IGNORED,
                    errorMessage = msg
                )
            )
            return CaptureHandleResult(logId = logId, status = ParseStatus.IGNORED, message = msg)
        }

        // 3. 本地优先级：用户自定义正则 -> 明确的退款金额 -> JS 规则 -> 内置正则 -> 启发式兜底
        val rules = parseRuleDao.getEnabled()
        val aliases = accountAliasDao.getEnabled()
        val allAccounts = accountDao.getAll()
        val activeAccounts = allAccounts.filter { !it.archived }.ifEmpty { allAccounts }
        val categories = categoryDao.getAll()

        var draft = parseLocalDraft(
            input = input,
            rules = rules,
            aliases = aliases,
            activeAccounts = activeAccounts,
            categories = categories,
            settings = settings
        )
        var matchedStatus = ParseStatus.MATCHED_LOCAL
        var llmErrorMessage: String? = null

        // 4. LLM 兜底解析
        if (draft == null && settings.llmEnabled && settings.llmApiKey.isNotBlank()) {
            val llmResult = llmBillParser.parse(input, settings, activeAccounts, categories)
            llmResult.fold(
                onSuccess = { aiDraft ->
                    if (aiDraft != null) {
                        draft = enrichDraftAutoTags(
                            draft = aiDraft,
                            sourcePackage = input.sourcePackage,
                            rawContextText = "${input.title}\n${input.content}".trim()
                        )
                        matchedStatus = ParseStatus.MATCHED_AI
                    } else {
                        llmErrorMessage = "AI 判定非资金动账"
                    }
                },
                onFailure = { err ->
                    llmErrorMessage = "AI 解析失败: ${err.message ?: "未知错误"}"
                }
            )
        }

        val resolvedDraft = draft
        if (resolvedDraft == null) {
            val finalStatus = if (llmErrorMessage == "AI 判定非资金动账") ParseStatus.IGNORED else ParseStatus.FAILED
            val errorMsg = llmErrorMessage ?: "未命中本地解析规则"
            rawCaptureLogDao.update(
                initialLog.copy(
                    id = logId,
                    parseStatus = finalStatus,
                    errorMessage = errorMsg
                )
            )
            return CaptureHandleResult(logId = logId, status = finalStatus, message = errorMsg)
        }

        return persistDraftWithDeduplication(
            logId = logId,
            initialLog = initialLog,
            draft = resolvedDraft,
            matchedStatus = matchedStatus,
            channel = input.channel,
            sourcePackage = input.sourcePackage,
            rawText = "${input.title}\n${input.content}".trim(),
            activeAccounts = activeAccounts,
            categories = categories,
            settings = settings,
            showFloatingPrompt = showFloatingPrompt,
            aliases = aliases
        )
    }

    /**
     * 供 ExternalBillReceiver / AutoAccountingSchemeActivity 调用的结构化外部记账入口。
     */
    suspend fun handleExternalBillRecord(
        channel: String = CaptureChannel.AUTO_ACCOUNTING,
        sourcePackage: String = "external",
        type: String,
        origAmountMicros: Long,
        origCurrency: String?,
        accountNameOrHint: String?,
        categoryName: String?,
        merchant: String,
        note: String,
        timestamp: Long,
        showFloatingPrompt: Boolean = true,
        tags: String = "",
        shopItem: String = "",
        toAccountNameOrHint: String? = null,
        externalOrderNo: String = "",
        feeMicros: Long = 0L,
        discountMicros: Long = 0L,
        sourceBadge: String = "外部协议"
    ): CaptureHandleResult {
        val cleanMerchantInput = merchant.trim()
        val cleanShopItem = shopItem.trim()
        val cleanNoteInput = note.trim()
        val cleanToAccHint = toAccountNameOrHint?.trim().orEmpty()
        val cleanOrderNo = externalOrderNo.trim()
        val normalizedIncomingTags = normalizeExternalTags(tags)
        val rawSummary = buildString {
            append("type=$type amount=$origAmountMicros cur=${origCurrency.orEmpty()}")
            append(" acc=${accountNameOrHint.orEmpty()}")
            if (cleanToAccHint.isNotBlank()) append(" toAcc=$cleanToAccHint")
            append(" cat=${categoryName.orEmpty()}")
            if (cleanMerchantInput.isNotBlank()) append(" merchant=$cleanMerchantInput")
            if (cleanShopItem.isNotBlank()) append(" shopItem=$cleanShopItem")
            if (cleanNoteInput.isNotBlank()) append(" remark=$cleanNoteInput")
            if (normalizedIncomingTags.isNotBlank()) append(" tags=$normalizedIncomingTags")
            if (cleanOrderNo.isNotBlank()) append(" orderNo=$cleanOrderNo")
        }
        val initialLog = RawCaptureLogEntity(
            channel = channel,
            sourcePackage = sourcePackage,
            title = "外部记账协议",
            content = rawSummary,
            capturedAt = timestamp,
            parseStatus = ParseStatus.FAILED
        )
        val logId = rawCaptureLogDao.insert(initialLog)
        val settings = runCatching { settingsProvider() }.getOrDefault(AppSettings())

        if (channel == CaptureChannel.AUTO_ACCOUNTING && !settings.autoAccountingBridgeEnabled) {
            val msg = "AutoAccounting 外部协议接收开关已关闭"
            rawCaptureLogDao.update(initialLog.copy(id = logId, parseStatus = ParseStatus.IGNORED, errorMessage = msg))
            return CaptureHandleResult(logId = logId, status = ParseStatus.IGNORED, message = msg)
        }

        if (origAmountMicros <= 0L) {
            val msg = "外部记账金额必须大于 0"
            rawCaptureLogDao.update(initialLog.copy(id = logId, parseStatus = ParseStatus.FAILED, errorMessage = msg))
            return CaptureHandleResult(logId = logId, status = ParseStatus.FAILED, message = msg)
        }

        val allAccounts = accountDao.getAll()
        val activeAccounts = allAccounts.filter { !it.archived }.ifEmpty { allAccounts }
        val aliases = accountAliasDao.getEnabled()
        val categories = categoryDao.getAll()

        val normalizedOrigCurrency = localRuleParser.normalizeStrictCurrencyCode(origCurrency)
        val resolvedAccount = if (type.equals(TransactionType.TRANSFER, ignoreCase = true)) {
            val id = resolveStrictAccountByHint(accountNameOrHint.orEmpty(), activeAccounts, aliases)
            activeAccounts.firstOrNull { it.id == id }
        } else {
            resolveExternalAccount(accountNameOrHint, normalizedOrigCurrency, activeAccounts, aliases)
        }
        val finalCurrency = normalizedOrigCurrency
            ?: resolvedAccount?.currencyCode?.takeIf { it.isNotBlank() }
            ?: settings.baseCurrency

        val resolvedToAccountId = if (type.equals(TransactionType.TRANSFER, ignoreCase = true) && cleanToAccHint.isNotBlank()) {
            resolveStrictAccountByHint(cleanToAccHint, activeAccounts, aliases)
        } else {
            null
        }

        val cleanedShopItem = LocalRuleParser.cleanSingleChannelNote(
            rawNote = cleanShopItem,
            merchant = cleanMerchantInput,
            accountHint = accountNameOrHint.orEmpty(),
            maxLength = 80
        )
        val cleanedNote = LocalRuleParser.cleanSingleChannelNote(
            rawNote = cleanNoteInput,
            merchant = cleanMerchantInput,
            accountHint = accountNameOrHint.orEmpty(),
            maxLength = 120
        )
        val resolvedMerchant = cleanMerchantInput.ifBlank {
            cleanedShopItem.take(24).ifBlank { cleanedNote.take(24) }
        }
        val combinedExternalNote = buildExternalNote(
            merchant = resolvedMerchant,
            shopItem = cleanedShopItem,
            note = cleanedNote
        )

        val resolvedCategory = if (type.equals(TransactionType.TRANSFER, ignoreCase = true)) {
            null
        } else {
            resolveExternalCategory(
                type = type,
                categoryName = categoryName,
                merchant = resolvedMerchant,
                fullText = listOf(cleanMerchantInput, cleanShopItem, cleanNoteInput)
                    .filter { it.isNotBlank() }
                    .joinToString(" "),
                categories = categories
            )
        }

        val resolvedCategoryName = resolvedCategory?.name.orEmpty()
        val autoInferredTags = localRuleParser.inferAutoTags(
            sourcePackage = sourcePackage,
            merchant = resolvedMerchant,
            fullText = listOf(cleanMerchantInput, cleanShopItem, cleanNoteInput, normalizedIncomingTags)
                .filter { it.isNotBlank() }
                .joinToString(" "),
            categoryName = resolvedCategoryName,
            currency = finalCurrency
        )
        val mergedTags = TagTextCodec.merge(normalizedIncomingTags, autoInferredTags)

        val draft = ParsedBillDraft(
            type = type,
            origAmountMicros = origAmountMicros,
            origCurrency = finalCurrency,
            accountId = resolvedAccount?.id,
            accountHint = accountNameOrHint.orEmpty(),
            toAccountId = resolvedToAccountId,
            toAccountHint = cleanToAccHint,
            categoryId = resolvedCategory?.id,
            categoryName = resolvedCategoryName,
            merchant = resolvedMerchant,
            note = combinedExternalNote,
            timestamp = timestamp,
            confidence = 0.98f,
            parserUsed = "EXTERNAL_PROTOCOL",
            externalOrderNo = cleanOrderNo,
            tags = mergedTags
        )

        return persistDraftWithDeduplication(
            logId = logId,
            initialLog = initialLog,
            draft = draft,
            matchedStatus = ParseStatus.MATCHED_LOCAL,
            channel = channel,
            sourcePackage = sourcePackage,
            rawText = rawSummary,
            activeAccounts = activeAccounts,
            categories = categories,
            settings = settings,
            showFloatingPrompt = showFloatingPrompt,
            screenOrderNo = cleanOrderNo,
            sourceBadge = sourceBadge.trim().ifBlank { "外部协议" },
            aliases = aliases,
            feeAmountMicros = feeMicros.coerceAtLeast(0L),
            discountAmountMicros = discountMicros.coerceAtLeast(0L)
        )
    }

    /**
     * 供 KairoAccessibilityService 调用的屏幕账单页 / 支付成功页识别入口。
     */
    suspend fun handleScreenCapture(
        snapshot: ScreenSnapshot,
        outcome: ScreenParseOutcome
    ): CaptureHandleResult {
        val title = buildScreenLogTitle(snapshot.packageName, outcome.pageKind)
        val rawSummary = outcome.summaryText.trim().ifBlank {
            snapshot.texts.asSequence()
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .joinToString("\n")
                .take(1500)
        }
        val cleanOrderNo = outcome.orderNo.trim().ifBlank {
            outcome.draft?.externalOrderNo.orEmpty().trim()
        }
        val logContent = if (cleanOrderNo.isNotBlank() && !rawSummary.contains(cleanOrderNo)) {
            if (rawSummary.isBlank()) "单号: $cleanOrderNo" else "$rawSummary\n单号: $cleanOrderNo"
        } else {
            rawSummary
        }

        val initialLog = RawCaptureLogEntity(
            channel = CaptureChannel.SCREEN,
            sourcePackage = snapshot.packageName,
            title = title,
            content = logContent,
            capturedAt = snapshot.capturedAtMillis,
            parseStatus = ParseStatus.FAILED
        )
        val logId = rawCaptureLogDao.insert(initialLog)
        val settings = runCatching { settingsProvider() }.getOrDefault(AppSettings())

        if (!settings.accessibilityCaptureEnabled) {
            val msg = "采集通道 ${CaptureChannel.SCREEN} 已关闭"
            rawCaptureLogDao.update(initialLog.copy(id = logId, parseStatus = ParseStatus.IGNORED, errorMessage = msg))
            return CaptureHandleResult(logId = logId, status = ParseStatus.IGNORED, message = msg)
        }
        if (outcome.pageKind == ScreenPageKind.PAY_SUCCESS && !settings.accessibilityPaySuccessEnabled) {
            val msg = "支付成功页自动唤起开关已关闭"
            rawCaptureLogDao.update(initialLog.copy(id = logId, parseStatus = ParseStatus.IGNORED, errorMessage = msg))
            return CaptureHandleResult(logId = logId, status = ParseStatus.IGNORED, message = msg)
        }
        if (outcome.pageKind == ScreenPageKind.BILL_DETAIL && !settings.accessibilityBillDetailEnabled) {
            val msg = "历史账单详情页补记开关已关闭"
            rawCaptureLogDao.update(initialLog.copy(id = logId, parseStatus = ParseStatus.IGNORED, errorMessage = msg))
            return CaptureHandleResult(logId = logId, status = ParseStatus.IGNORED, message = msg)
        }
        if (outcome.pageKind == ScreenPageKind.ORDER_DETAIL && !settings.accessibilityOrderDetailEnabled) {
            val msg = "电商与外卖订单详情页识别开关已关闭"
            rawCaptureLogDao.update(initialLog.copy(id = logId, parseStatus = ParseStatus.IGNORED, errorMessage = msg))
            return CaptureHandleResult(logId = logId, status = ParseStatus.IGNORED, message = msg)
        }
        if (outcome.ignoredReason.isNotBlank()) {
            rawCaptureLogDao.update(
                initialLog.copy(
                    id = logId,
                    parseStatus = ParseStatus.IGNORED,
                    errorMessage = outcome.ignoredReason
                )
            )
            return CaptureHandleResult(
                logId = logId,
                status = ParseStatus.IGNORED,
                message = outcome.ignoredReason
            )
        }

        val allAccounts = accountDao.getAll()
        val activeAccounts = allAccounts.filter { !it.archived }.ifEmpty { allAccounts }
        val aliases = accountAliasDao.getEnabled()
        val categories = categoryDao.getAll()

        var draft = outcome.draft
        var matchedStatus = ParseStatus.MATCHED_LOCAL
        var llmErrorMessage: String? = null

        if (draft == null &&
            outcome.ignoredReason.isBlank() &&
            settings.jsRulesEnabled &&
            settings.jsOcrFallbackEnabled &&
            jsRuleEngine != null
        ) {
            val ocrText = snapshot.texts.joinToString("\n")
            if (ocrText.isNotBlank()) {
                jsRuleEngine.awaitReady()
                val ocrDraft = jsRuleEngine.parseScreenOcr(
                    packageName = snapshot.packageName,
                    screenText = ocrText,
                    timestampMillis = snapshot.capturedAtMillis,
                    aliases = aliases,
                    accounts = activeAccounts,
                    categories = categories,
                    enableCategoryJs = settings.jsCategoryFallbackEnabled
                )
                if (ocrDraft != null) {
                    draft = ocrDraft
                    matchedStatus = ParseStatus.MATCHED_LOCAL
                }
            }
        }

        if (draft == null && outcome.shouldFallbackToLlm && settings.llmEnabled && settings.llmApiKey.isNotBlank()) {
            val screenInput = CaptureInput(
                channel = CaptureChannel.SCREEN,
                sourcePackage = snapshot.packageName,
                title = title,
                content = logContent,
                timestamp = snapshot.capturedAtMillis
            )
            val llmResult = llmBillParser.parse(screenInput, settings, activeAccounts, categories)
            llmResult.fold(
                onSuccess = { aiDraft ->
                    if (aiDraft != null) {
                        draft = enrichDraftAutoTags(
                            draft = aiDraft,
                            sourcePackage = snapshot.packageName,
                            rawContextText = "$title\n$logContent".trim()
                        )
                        matchedStatus = ParseStatus.MATCHED_AI
                    } else {
                        llmErrorMessage = "AI 判定非资金动账"
                    }
                },
                onFailure = { err ->
                    llmErrorMessage = "AI 解析失败: ${err.message ?: "未知错误"}"
                }
            )
        }

        val rawDraft = draft
        if (rawDraft == null || rawDraft.origAmountMicros <= 0L) {
            val finalStatus = when {
                llmErrorMessage == "AI 判定非资金动账" -> ParseStatus.IGNORED
                outcome.pageKind == ScreenPageKind.UNKNOWN && rawDraft == null -> ParseStatus.IGNORED
                else -> ParseStatus.FAILED
            }
            val errorMsg = llmErrorMessage ?: when {
                rawDraft != null -> "屏幕识别金额无效"
                outcome.pageKind == ScreenPageKind.UNKNOWN -> "非支付或账单详情页面"
                else -> "未从屏幕页面识别到有效账单"
            }
            rawCaptureLogDao.update(
                initialLog.copy(
                    id = logId,
                    parseStatus = finalStatus,
                    errorMessage = errorMsg
                )
            )
            return CaptureHandleResult(logId = logId, status = finalStatus, message = errorMsg)
        }

        val resolvedDraft = if (cleanOrderNo.isNotBlank() && rawDraft.externalOrderNo.isBlank()) {
            rawDraft.copy(externalOrderNo = cleanOrderNo)
        } else {
            rawDraft
        }
        val sourceBadge = when (outcome.pageKind) {
            ScreenPageKind.PAY_SUCCESS -> "支付页识别"
            ScreenPageKind.BILL_DETAIL -> "账单详情识别"
            ScreenPageKind.ORDER_DETAIL -> "订单详情识别"
            ScreenPageKind.UNKNOWN -> "页面识别"
        }

        return persistDraftWithDeduplication(
            logId = logId,
            initialLog = initialLog,
            draft = resolvedDraft,
            matchedStatus = matchedStatus,
            channel = CaptureChannel.SCREEN,
            sourcePackage = snapshot.packageName,
            rawText = "$title\n$logContent".trim(),
            activeAccounts = activeAccounts,
            categories = categories,
            settings = settings,
            showFloatingPrompt = true,
            screenPageKind = outcome.pageKind,
            screenOrderNo = resolvedDraft.externalOrderNo.ifBlank { cleanOrderNo },
            screenDedupFingerprint = outcome.dedupFingerprint,
            capturedAtMillis = snapshot.capturedAtMillis,
            sourceBadge = sourceBadge,
            aliases = aliases,
            discountAmountMicros = outcome.discountAmountMicros.coerceAtLeast(0L),
            screenHasExplicitTimestamp = outcome.hasExplicitTimestamp,
            screenIsPostFulfillmentReview = outcome.isPostFulfillmentReview
        )
    }

    private suspend fun persistDraftWithDeduplication(
        logId: Long,
        initialLog: RawCaptureLogEntity,
        draft: ParsedBillDraft,
        matchedStatus: String,
        channel: String,
        sourcePackage: String,
        rawText: String,
        activeAccounts: List<AccountEntity>,
        categories: List<CategoryEntity>,
        settings: AppSettings,
        showFloatingPrompt: Boolean,
        screenPageKind: ScreenPageKind? = null,
        screenOrderNo: String = "",
        screenDedupFingerprint: String = "",
        capturedAtMillis: Long = initialLog.capturedAt,
        sourceBadge: String = "",
        aliases: List<AccountAliasEntity> = emptyList(),
        feeAmountMicros: Long = 0L,
        discountAmountMicros: Long = 0L,
        screenHasExplicitTimestamp: Boolean = false,
        screenIsPostFulfillmentReview: Boolean = false
    ): CaptureHandleResult {
        val accountsById = activeAccounts.associateBy { it.id }
        val categoriesById = categories.associateBy { it.id }

        // 后台 AI 和外部协议转账没有草稿编辑步骤，缺任一端都不能自动从默认账户扣款。
        val explicitTransfer = matchedStatus == ParseStatus.MATCHED_AI || draft.parserUsed == "EXTERNAL_PROTOCOL"
        if (explicitTransfer && draft.type == TransactionType.TRANSFER &&
            (draft.accountId == draft.toAccountId || accountsById[draft.accountId]?.archived != false ||
                accountsById[draft.toAccountId]?.archived != false)
        ) {
            val msg = "未识别出两个不同的有效转账账户，请核对后手动记账"
            rawCaptureLogDao.update(
                initialLog.copy(
                    id = logId,
                    parseStatus = ParseStatus.FAILED,
                    parserUsed = draft.parserUsed,
                    extractedJson = draftToJson(draft, screenOrderNo, screenDedupFingerprint, screenPageKind),
                    errorMessage = msg
                )
            )
            return CaptureHandleResult(logId = logId, status = ParseStatus.FAILED, draft = draft, message = msg)
        }

        val resolvedAccountId = draft.accountId?.takeIf { it in accountsById }
            ?: if (draft.manualAccountAmountMicros != null &&
                !draft.origCurrency.equals(settings.baseCurrency, ignoreCase = true)
            ) {
                activeAccounts.firstOrNull { it.currencyCode.equals(settings.baseCurrency, ignoreCase = true) }?.id
            } else {
                null
            }
            ?: activeAccounts.firstOrNull { it.currencyCode.equals(draft.origCurrency, ignoreCase = true) }?.id
            ?: activeAccounts.firstOrNull()?.id

        if (resolvedAccountId == null) {
            val msg = "未找到可用记账账户"
            rawCaptureLogDao.update(
                initialLog.copy(
                    id = logId,
                    parseStatus = ParseStatus.FAILED,
                    parserUsed = draft.parserUsed,
                    extractedJson = draftToJson(draft, screenOrderNo, screenDedupFingerprint, screenPageKind),
                    errorMessage = msg
                )
            )
            return CaptureHandleResult(logId = logId, status = ParseStatus.FAILED, draft = draft, message = msg)
        }

        val effectiveOrderNo = screenOrderNo.trim().ifBlank { draft.externalOrderNo.trim() }
        val effectiveAliases = if (aliases.isNotEmpty()) {
            aliases
        } else if (draft.type == TransactionType.TRANSFER && draft.toAccountId == null && draft.toAccountHint.isNotBlank()) {
            accountAliasDao.getEnabled()
        } else {
            emptyList()
        }
        val transferResolution = resolveTransferSemantics(
            draft = draft,
            resolvedFromId = resolvedAccountId,
            activeAccounts = activeAccounts,
            accountsById = accountsById,
            aliases = effectiveAliases
        )
        val resolvedFromAccountId = transferResolution.fromAccountId
        val category = resolveDraftCategory(draft, transferResolution.type, categoriesById, rawText)
        val finalDraft = draft.copy(
            type = transferResolution.type,
            accountId = resolvedFromAccountId,
            toAccountId = transferResolution.toAccountId,
            categoryId = category?.id,
            categoryName = category?.name.orEmpty(),
            externalOrderNo = effectiveOrderNo
        )
        val draftJson = draftToJson(finalDraft, effectiveOrderNo, screenDedupFingerprint, screenPageKind)

        return captureMutex.withLock {
            // 1. 强单号防重（若关联交易仍存在，绝不重复记账或弹窗；若用户已手工删掉则允许重新补记）
            if (effectiveOrderNo.isNotBlank()) {
                val recentAllLogs = rawCaptureLogDao.getAll().take(ORDER_DEDUP_SCAN_LIMIT)
                for (candidate in recentAllLogs) {
                    if (candidate.id == logId) continue
                    val linkedTxId = candidate.linkedTransactionId ?: continue
                    if (!logMatchesOrderNo(candidate, effectiveOrderNo)) continue
                    val existingTx = transactionDao.getById(linkedTxId)
                    if (existingTx != null && existingTx.type == finalDraft.type) {
                        val dedupMsg = "同单号已记账（交易 #${existingTx.id}），跳过重复记录"
                        return@withLock markLogMergedAndBuildResult(
                            logId = logId,
                            initialLog = initialLog,
                            finalDraft = finalDraft,
                            draftJson = draftJson,
                            transactionId = existingTx.id,
                            message = dedupMsg
                        )
                    }
                }
                if (effectiveOrderNo.length >= ORDER_DEDUP_TX_MIN_LENGTH) {
                    val existingByOrderNo = transactionDao.getAll()
                        .asSequence()
                        .take(ORDER_DEDUP_TX_SCAN_LIMIT)
                        .firstOrNull { tx ->
                            tx.type == finalDraft.type && (
                                extractOrderNoFromRecord(tx, emptyList()).equals(effectiveOrderNo, ignoreCase = true) ||
                                    (effectiveOrderNo.length >= 8 && containsOrderNo(tx.note, effectiveOrderNo))
                                )
                        }
                    if (existingByOrderNo != null) {
                        val dedupMsg = "同单号已记账（交易 #${existingByOrderNo.id}），跳过重复记录"
                        return@withLock markLogMergedAndBuildResult(
                            logId = logId,
                            initialLog = initialLog,
                            finalDraft = finalDraft,
                            draftJson = draftJson,
                            transactionId = existingByOrderNo.id,
                            message = dedupMsg
                        )
                    }
                }
            }

            // 1b. 短信 / 短信通知兜底持久化正文指纹防重（防止 Google Messages 等在重启或新短信到达时重推未读旧银行短信致无限重复记账）
            val incomingIsSmsFallback = isSmsNotificationFallback(channel, sourcePackage)
            val incomingIsSmsChannel = channel.equals(CaptureChannel.SMS, ignoreCase = true)
            if (incomingIsSmsFallback || incomingIsSmsChannel) {
                val normalizedSmsBody = normalizeSmsContentForDedup(initialLog.content)
                if (normalizedSmsBody.length >= SMS_CONTENT_DEDUP_MIN_LENGTH) {
                    val recentSmsLogs = rawCaptureLogDao.getAll().take(SMS_CONTENT_DEDUP_SCAN_LIMIT)
                    for (candidate in recentSmsLogs) {
                        if (candidate.id == logId) continue
                        val linkedTxId = candidate.linkedTransactionId ?: continue
                        if (!isSmsOrSmsNotification(candidate.channel, candidate.sourcePackage)) continue
                        if (normalizeSmsContentForDedup(candidate.content) != normalizedSmsBody) continue
                        val existingTx = transactionDao.getById(linkedTxId) ?: continue
                        if (existingTx.type != finalDraft.type ||
                            existingTx.origAmountMicros != finalDraft.origAmountMicros ||
                            !existingTx.origCurrency.equals(finalDraft.origCurrency, ignoreCase = true)
                        ) {
                            continue
                        }
                        val withinDedupWindow = if (incomingIsSmsFallback) {
                            abs(capturedAtMillis - candidate.capturedAt) <= SMS_NOTIFICATION_CONTENT_DEDUP_WINDOW_MILLIS ||
                                abs(finalDraft.timestamp - existingTx.timestamp) <= SMS_NOTIFICATION_CONTENT_DEDUP_WINDOW_MILLIS
                        } else {
                            abs(capturedAtMillis - candidate.capturedAt) <= SMS_BROADCAST_EXACT_DEDUP_WINDOW_MILLIS
                        }
                        if (!withinDedupWindow) continue

                        val dedupMsg = "同内容银行短信已记账（交易 #${existingTx.id}），跳过重复推送"
                        rawCaptureLogDao.update(
                            initialLog.copy(
                                id = logId,
                                parseStatus = ParseStatus.MERGED_DEDUP,
                                parserUsed = finalDraft.parserUsed,
                                extractedJson = draftJson,
                                linkedTransactionId = existingTx.id,
                                errorMessage = dedupMsg
                            )
                        )
                        return@withLock CaptureHandleResult(
                            logId = logId,
                            status = ParseStatus.MERGED_DEDUP,
                            transactionId = existingTx.id,
                            mergedIntoExisting = true,
                            draft = finalDraft,
                            message = dedupMsg
                        )
                    }
                }
            }

            // 2. 账单详情页全量历史账单匹配（不再受 >2min 限制，覆盖多时间锚点如转账时间+收款时间、全来源历史账单与无日期微信红包防重）
            val isHistoricalBillDetail = screenPageKind == ScreenPageKind.BILL_DETAIL &&
                abs(capturedAtMillis - finalDraft.timestamp) > HISTORICAL_BILL_THRESHOLD_MILLIS
            if (screenPageKind == ScreenPageKind.BILL_DETAIL) {
                val historicalMatch = findHistoricalBillDetailMatch(
                    finalDraft = finalDraft,
                    sourcePackage = sourcePackage,
                    rawText = rawText,
                    capturedAtMillis = capturedAtMillis,
                    excludeLogId = logId,
                    categoriesById = categoriesById,
                    accountsById = accountsById
                )
                if (historicalMatch != null) {
                    val existingHistoricalTx = historicalMatch.existingTx
                    val histLogsByTxId = historicalMatch.logsByTxId
                    val dedupIncomingDraft = finalDraft.copy(timestamp = historicalMatch.anchorTimestamp)
                    val histDedupMatch = deduplicator.findMatchAndMerge(
                        incomingDraft = dedupIncomingDraft,
                        incomingChannel = channel,
                        incomingSourcePackage = sourcePackage,
                        incomingRawText = rawText,
                        recentTransactions = listOf(existingHistoricalTx),
                        recentLogsByTxId = histLogsByTxId,
                        accountsById = accountsById,
                        categoriesById = categoriesById,
                        customWindowMillis = HISTORICAL_DEDUP_WINDOW_MILLIS,
                        allowPlatformShellMerge = true
                    )
                    if (histDedupMatch != null) {
                        val enrichedRequest = enrichMergedRequest(
                            base = histDedupMatch.mergedRequest,
                            incomingDraft = dedupIncomingDraft,
                            orderNo = effectiveOrderNo,
                            accountsById = accountsById,
                            incomingDiscountMicros = discountAmountMicros
                        )
                        val mergeResult = ledgerService.saveTransaction(enrichedRequest)
                        if (mergeResult.isSuccess) {
                            val updatedTx = mergeResult.getOrThrow()
                            rawCaptureLogDao.update(
                                initialLog.copy(
                                    id = logId,
                                    parseStatus = ParseStatus.MERGED_DEDUP,
                                    parserUsed = finalDraft.parserUsed,
                                    extractedJson = draftJson,
                                    linkedTransactionId = updatedTx.id,
                                    errorMessage = histDedupMatch.reason
                                )
                            )
                            return@withLock CaptureHandleResult(
                                logId = logId,
                                status = ParseStatus.MERGED_DEDUP,
                                transactionId = updatedTx.id,
                                mergedIntoExisting = true,
                                draft = finalDraft,
                                message = histDedupMatch.reason
                            )
                        }
                    }
                    val redPacketLabel = when {
                        sourcePackage.equals("com.eg.android.AlipayGphone", ignoreCase = true) -> "历史支付宝红包"
                        sourcePackage.equals("com.tencent.mm", ignoreCase = true) -> "历史微信红包"
                        sourcePackage.equals("com.tencent.mobileqq", ignoreCase = true) ||
                            sourcePackage.equals("com.tencent.tim", ignoreCase = true) -> "历史QQ红包"
                        else -> "历史红包"
                    }
                    val dedupMsg = if (historicalMatch.matchedByTimelessRedPacket) {
                        "${redPacketLabel}已存在相同记录（交易 #${existingHistoricalTx.id}），跳过重复补记"
                    } else {
                        "历史账单已存在相同金额/币种记录（交易 #${existingHistoricalTx.id}），跳过重复补记"
                    }
                    rawCaptureLogDao.update(
                        initialLog.copy(
                            id = logId,
                            parseStatus = ParseStatus.MERGED_DEDUP,
                            parserUsed = finalDraft.parserUsed,
                            extractedJson = draftJson,
                            linkedTransactionId = existingHistoricalTx.id,
                            errorMessage = dedupMsg
                        )
                    )
                    return@withLock CaptureHandleResult(
                        logId = logId,
                        status = ParseStatus.MERGED_DEDUP,
                        transactionId = existingHistoricalTx.id,
                        mergedIntoExisting = true,
                        draft = finalDraft,
                        message = dedupMsg
                    )
                }
            }

            // 2b. 电商/外卖订单详情页跨时段历史防重（显式时间 ±30 分钟；首屏无时间 30 天强关联回溯）
            if (screenPageKind == ScreenPageKind.ORDER_DETAIL &&
                finalDraft.parserUsed != "SCREEN_CHECKOUT_CONFIRMED"
            ) {
                val orderDetailMatch = findHistoricalOrderDetailMatch(
                    finalDraft = finalDraft,
                    sourcePackage = sourcePackage,
                    rawText = rawText,
                    capturedAtMillis = capturedAtMillis,
                    excludeLogId = logId,
                    screenHasExplicitTimestamp = screenHasExplicitTimestamp,
                    categoriesById = categoriesById,
                    accountsById = accountsById
                )
                if (orderDetailMatch != null) {
                    val existingOrderTx = orderDetailMatch.existingTx
                    if (orderDetailMatch.shouldEnrichExisting) {
                        val dedupIncomingDraft = finalDraft.copy(timestamp = orderDetailMatch.anchorTimestamp)
                        val dedupMatch = deduplicator.findMatchAndMerge(
                            incomingDraft = dedupIncomingDraft,
                            incomingChannel = channel,
                            incomingSourcePackage = sourcePackage,
                            incomingRawText = rawText,
                            recentTransactions = listOf(existingOrderTx),
                            recentLogsByTxId = orderDetailMatch.logsByTxId,
                            accountsById = accountsById,
                            categoriesById = categoriesById,
                            customWindowMillis = orderDetailMatch.mergeWindowMillis,
                            allowPlatformShellMerge = true
                        )
                        if (dedupMatch != null) {
                            val enrichedRequest = enrichMergedRequest(
                                base = dedupMatch.mergedRequest,
                                incomingDraft = dedupIncomingDraft,
                                orderNo = effectiveOrderNo,
                                accountsById = accountsById,
                                incomingDiscountMicros = discountAmountMicros
                            )
                            val mergeResult = ledgerService.saveTransaction(enrichedRequest)
                            if (mergeResult.isSuccess) {
                                val updatedTx = mergeResult.getOrThrow()
                                return@withLock markLogMergedAndBuildResult(
                                    logId = logId,
                                    initialLog = initialLog,
                                    finalDraft = finalDraft,
                                    draftJson = draftJson,
                                    transactionId = updatedTx.id,
                                    message = dedupMatch.reason
                                )
                            }
                        }
                    }
                    val dedupMsg = "历史订单已存在关联交易（交易 #${existingOrderTx.id}），跳过重复记录"
                    return@withLock markLogMergedAndBuildResult(
                        logId = logId,
                        initialLog = initialLog,
                        finalDraft = finalDraft,
                        draftJson = draftJson,
                        transactionId = existingOrderTx.id,
                        message = dedupMsg
                    )
                }
            }

            val isOrderDetail = screenPageKind == ScreenPageKind.ORDER_DETAIL
            val isPaySuccess = screenPageKind == ScreenPageKind.PAY_SUCCESS
            val isBillDetail = screenPageKind == ScreenPageKind.BILL_DETAIL
            val dedupWindowMillis = when {
                isOrderDetail -> CaptureDeduplicator.ORDER_DETAIL_WINDOW_MILLIS
                isPaySuccess || isBillDetail -> PAY_SUCCESS_DEDUP_WINDOW_MILLIS
                else -> CaptureDeduplicator.DEFAULT_WINDOW_MILLIS
            }
            val queryWindowMillis = dedupWindowMillis
            val primaryStart = finalDraft.timestamp - queryWindowMillis
            val primaryEnd = finalDraft.timestamp + queryWindowMillis
            val primaryTxs = transactionDao.getBetween(primaryStart, primaryEnd)
            val (step3bTxs, minWindowStart) = if (isOrderDetail && abs(capturedAtMillis - finalDraft.timestamp) > 0L) {
                val capStart = capturedAtMillis - queryWindowMillis
                val capEnd = capturedAtMillis + queryWindowMillis
                val capTxs = transactionDao.getBetween(capStart, capEnd)
                (primaryTxs + capTxs).distinctBy { it.id } to minOf(primaryStart, capStart)
            } else {
                primaryTxs to primaryStart
            }
            val recentTxs = if (queryWindowMillis == dedupWindowMillis) {
                step3bTxs
            } else {
                step3bTxs.filter { abs(it.timestamp - finalDraft.timestamp) <= dedupWindowMillis }
            }
            val recentLogs = rawCaptureLogDao.getSince(minWindowStart - 60_000L)
            val logsByTxId = recentLogs
                .filter { it.linkedTransactionId != null && it.id != logId }
                .associateBy { it.linkedTransactionId!! }
            val logsGroupedByTxId = recentLogs
                .filter { it.linkedTransactionId != null && it.id != logId }
                .groupBy { it.linkedTransactionId!! }

            val isEligibleScreenPaySuccessOrRealtimeBill =
                channel.equals(CaptureChannel.SCREEN, ignoreCase = true) &&
                    (isPaySuccess || (screenPageKind == ScreenPageKind.BILL_DETAIL && !isHistoricalBillDetail))

            // 3b. 同应用支付成功页重复刷新（如底部摇一摇/淘宝闪购广告刷新）或支付成功页后紧接点开账单详情页的实时去重
            if (isEligibleScreenPaySuccessOrRealtimeBill) {
                val existingPaySuccessTx = findRecentScreenPaySuccessMatch(
                    finalDraft = finalDraft,
                    sourcePackage = sourcePackage,
                    incomingOrderNo = effectiveOrderNo,
                    screenPageKind = screenPageKind,
                    recentTxs = step3bTxs,
                    logsGroupedByTxId = logsGroupedByTxId,
                    categoriesById = categoriesById,
                    accountsById = accountsById
                )
                if (existingPaySuccessTx != null) {
                    val allowRichEnrichment = screenPageKind == ScreenPageKind.BILL_DETAIL
                    val enrichedTxId = maybeEnrichPaySuccessTx(
                        existing = existingPaySuccessTx,
                        existingLog = logsByTxId[existingPaySuccessTx.id],
                        incomingDraft = finalDraft,
                        incomingChannel = channel,
                        incomingSourcePackage = sourcePackage,
                        orderNo = effectiveOrderNo,
                        accountsById = accountsById,
                        categoriesById = categoriesById,
                        allowRichEnrichment = allowRichEnrichment,
                        incomingDiscountMicros = discountAmountMicros
                    )
                    if (discountAmountMicros > 0L) {
                        cleanupShadowOriginalPricePaySuccessTx(
                            primaryTxId = enrichedTxId,
                            finalDraft = finalDraft,
                            sourcePackage = sourcePackage,
                            incomingOrderNo = effectiveOrderNo,
                            discountAmountMicros = discountAmountMicros,
                            step3bTxs = step3bTxs,
                            logsGroupedByTxId = logsGroupedByTxId,
                            categoriesById = categoriesById,
                            accountsById = accountsById
                        )
                    }
                    val dedupMessage = if (isPaySuccess) {
                        "同笔支付成功页重复刷新，已合并至交易 #$enrichedTxId"
                    } else {
                        "与刚捕获的支付成功页交易 #$enrichedTxId 自动融合"
                    }
                    rawCaptureLogDao.update(
                        initialLog.copy(
                            id = logId,
                            parseStatus = ParseStatus.MERGED_DEDUP,
                            parserUsed = finalDraft.parserUsed,
                            extractedJson = draftJson,
                            linkedTransactionId = enrichedTxId,
                            errorMessage = dedupMessage
                        )
                    )
                    return@withLock CaptureHandleResult(
                        logId = logId,
                        status = ParseStatus.MERGED_DEDUP,
                        transactionId = enrichedTxId,
                        mergedIntoExisting = true,
                        draft = finalDraft,
                        message = dedupMessage
                    )
                }
            }

            // 3. 跨渠道去重与信息融合（普通渠道 60s，支付成功页/账单详情 120s，电商/外卖订单详情 10 分钟窗口）
            val dedupMatch = deduplicator.findMatchAndMerge(
                incomingDraft = finalDraft,
                incomingChannel = channel,
                incomingSourcePackage = sourcePackage,
                incomingRawText = rawText,
                recentTransactions = recentTxs,
                recentLogsByTxId = logsByTxId,
                accountsById = accountsById,
                categoriesById = categoriesById,
                customWindowMillis = dedupWindowMillis,
                allowPlatformShellMerge = isOrderDetail || isBillDetail || isPaySuccess
            ) ?: if (isOrderDetail && abs(capturedAtMillis - finalDraft.timestamp) > 60_000L) {
                deduplicator.findMatchAndMerge(
                    incomingDraft = finalDraft.copy(timestamp = capturedAtMillis),
                    incomingChannel = channel,
                    incomingSourcePackage = sourcePackage,
                    incomingRawText = rawText,
                    recentTransactions = recentTxs,
                    recentLogsByTxId = logsByTxId,
                    accountsById = accountsById,
                    categoriesById = categoriesById,
                    customWindowMillis = dedupWindowMillis,
                    allowPlatformShellMerge = true
                )
            } else {
                null
            }

            if (dedupMatch != null) {
                val enrichedRequest = enrichMergedRequest(
                    base = dedupMatch.mergedRequest,
                    incomingDraft = finalDraft,
                    orderNo = effectiveOrderNo,
                    accountsById = accountsById,
                    incomingDiscountMicros = discountAmountMicros
                )
                val mergeResult = ledgerService.saveTransaction(enrichedRequest)
                return@withLock mergeResult.fold(
                    onSuccess = { updatedTx ->
                        if (isEligibleScreenPaySuccessOrRealtimeBill && discountAmountMicros > 0L) {
                            cleanupShadowOriginalPricePaySuccessTx(
                                primaryTxId = updatedTx.id,
                                finalDraft = finalDraft,
                                sourcePackage = sourcePackage,
                                incomingOrderNo = effectiveOrderNo,
                                discountAmountMicros = discountAmountMicros,
                                step3bTxs = step3bTxs,
                                logsGroupedByTxId = logsGroupedByTxId,
                                categoriesById = categoriesById,
                                accountsById = accountsById
                            )
                        }
                        rawCaptureLogDao.update(
                            initialLog.copy(
                                id = logId,
                                parseStatus = ParseStatus.MERGED_DEDUP,
                                parserUsed = finalDraft.parserUsed,
                                extractedJson = draftJson,
                                linkedTransactionId = updatedTx.id,
                                errorMessage = dedupMatch.reason
                            )
                        )
                        CaptureHandleResult(
                            logId = logId,
                            status = ParseStatus.MERGED_DEDUP,
                            transactionId = updatedTx.id,
                            mergedIntoExisting = true,
                            draft = finalDraft,
                            message = dedupMatch.reason
                        )
                    },
                    onFailure = { err ->
                        val errMsg = err.message ?: "融合更新交易失败"
                        rawCaptureLogDao.update(
                            initialLog.copy(
                                id = logId,
                                parseStatus = ParseStatus.FAILED,
                                parserUsed = finalDraft.parserUsed,
                                extractedJson = draftJson,
                                errorMessage = errMsg
                            )
                        )
                        CaptureHandleResult(
                            logId = logId,
                            status = ParseStatus.FAILED,
                            draft = finalDraft,
                            message = errMsg
                        )
                    }
                )
            }

            // 3b-discount. 短窗口（30s）同应用同商户「原价 → 实付+优惠」原地更正融合
            // 位于等额融合（步骤 3b/3）之后：并发实付短信已先到达时优先融合实付主单并删除原价影子单，未命中等额主单时再原地更正原价单。
            if (isEligibleScreenPaySuccessOrRealtimeBill && discountAmountMicros > 0L) {
                val discountCorrectionTx = findRecentScreenPaySuccessDiscountCorrectionMatch(
                    finalDraft = finalDraft,
                    sourcePackage = sourcePackage,
                    incomingOrderNo = effectiveOrderNo,
                    discountAmountMicros = discountAmountMicros,
                    recentTxs = step3bTxs,
                    logsGroupedByTxId = logsGroupedByTxId,
                    categoriesById = categoriesById,
                    accountsById = accountsById
                )
                if (discountCorrectionTx != null) {
                    val correctionResult = applyPaySuccessDiscountCorrection(
                        existing = discountCorrectionTx,
                        existingLog = logsByTxId[discountCorrectionTx.id],
                        finalDraft = finalDraft,
                        incomingChannel = channel,
                        incomingSourcePackage = sourcePackage,
                        orderNo = effectiveOrderNo,
                        discountAmountMicros = discountAmountMicros,
                        accountsById = accountsById,
                        categoriesById = categoriesById,
                        settings = settings,
                        showFloatingPrompt = showFloatingPrompt,
                        sourceBadge = sourceBadge
                    )
                    return@withLock correctionResult.fold(
                        onSuccess = { updatedTx ->
                            val correctionMsg = "同笔支付成功页优惠实付更新，已更正交易 #${updatedTx.id} 金额并合并"
                            markLogMergedAndBuildResult(
                                logId = logId,
                                initialLog = initialLog,
                                finalDraft = finalDraft,
                                draftJson = draftJson,
                                transactionId = updatedTx.id,
                                message = correctionMsg
                            )
                        },
                        onFailure = { err ->
                            val errMsg = err.message ?: "优惠实付更正交易失败"
                            rawCaptureLogDao.update(
                                initialLog.copy(
                                    id = logId,
                                    parseStatus = ParseStatus.FAILED,
                                    parserUsed = finalDraft.parserUsed,
                                    extractedJson = draftJson,
                                    errorMessage = errMsg
                                )
                            )
                            CaptureHandleResult(
                                logId = logId,
                                status = ParseStatus.FAILED,
                                draft = finalDraft,
                                message = errMsg
                            )
                        }
                    )
                }
            }

            // 3c. 策略 A：历史或已发货/已完成订单复查门控（未命中已有账单时跳过新建，避免查物流/拆单误报）
            val isHistoricalOrderReview = screenHasExplicitTimestamp &&
                (capturedAtMillis - finalDraft.timestamp) > ORDER_HISTORICAL_REVIEW_THRESHOLD_MILLIS
            if (screenPageKind == ScreenPageKind.ORDER_DETAIL &&
                finalDraft.parserUsed != "SCREEN_CHECKOUT_CONFIRMED" &&
                (screenIsPostFulfillmentReview || isHistoricalOrderReview)
            ) {
                val ignoreMsg = "历史或已发货/已完成订单复查，未命中已有账单，跳过新建避免误报"
                rawCaptureLogDao.update(
                    initialLog.copy(
                        id = logId,
                        parseStatus = ParseStatus.IGNORED,
                        parserUsed = finalDraft.parserUsed,
                        extractedJson = draftJson,
                        errorMessage = ignoreMsg
                    )
                )
                return@withLock CaptureHandleResult(
                    logId = logId,
                    status = ParseStatus.IGNORED,
                    draft = finalDraft,
                    message = ignoreMsg
                )
            }

            val effectiveDraft = if (finalDraft.type == TransactionType.TRANSFER) {
                finalDraft
            } else {
                applyHistoricalMerchantCategoryMemory(
                    draft = finalDraft,
                    categoriesById = categoriesById,
                    activeLedgerId = settings.activeLedgerId
                )
            }
            val effectiveDraftJson = if (effectiveDraft != finalDraft) {
                draftToJson(effectiveDraft, effectiveOrderNo, screenDedupFingerprint, screenPageKind)
            } else {
                draftJson
            }
            val noteWithOrder = appendOrderNoIfMissing(effectiveDraft.note, effectiveOrderNo)
            val finalNote = if (transferResolution.degradedToHintTag.isNotBlank() &&
                !noteWithOrder.contains(transferResolution.degradedToHintTag)
            ) {
                if (noteWithOrder.isBlank()) {
                    transferResolution.degradedToHintTag
                } else {
                    "$noteWithOrder ${transferResolution.degradedToHintTag}"
                }
            } else {
                noteWithOrder
            }

            val shouldPromptFloating = showFloatingPrompt && settings.floatingConfirmEnabled
            val initialTxStatus = if (shouldPromptFloating ||
                (settings.defaultPendingWhenUncertain && effectiveDraft.confidence < 0.8f)
            ) {
                TransactionStatus.PENDING
            } else {
                TransactionStatus.CONFIRMED
            }

            val saveReq = RecordTransactionRequest(
                type = effectiveDraft.type,
                timestamp = effectiveDraft.timestamp,
                origAmountMicros = effectiveDraft.origAmountMicros,
                origCurrency = effectiveDraft.origCurrency,
                accountId = resolvedFromAccountId,
                manualAccountAmountMicros = effectiveDraft.manualAccountAmountMicros,
                toAccountId = if (effectiveDraft.type == TransactionType.TRANSFER) effectiveDraft.toAccountId else null,
                categoryId = effectiveDraft.categoryId,
                merchant = effectiveDraft.merchant,
                note = finalNote,
                tags = effectiveDraft.tags,
                sourceType = channel,
                rawEventId = logId,
                status = initialTxStatus,
                discountAmountMicros = discountAmountMicros.coerceAtLeast(0L),
                feeAmountMicros = feeAmountMicros.coerceAtLeast(0L)
            )

            val saveResult = ledgerService.saveTransaction(saveReq)
            saveResult.fold(
                onSuccess = { savedTx ->
                    rawCaptureLogDao.update(
                        initialLog.copy(
                            id = logId,
                            parseStatus = matchedStatus,
                            parserUsed = effectiveDraft.parserUsed,
                            extractedJson = effectiveDraftJson,
                            linkedTransactionId = savedTx.id,
                            errorMessage = ""
                        )
                    )
                    if (shouldPromptFloating) {
                        val accountName = accountsById[resolvedFromAccountId]?.name.orEmpty()
                        runCatching {
                            if (richFloatingPromptLauncher != null) {
                                richFloatingPromptLauncher.invoke(
                                    savedTx.id,
                                    effectiveDraft,
                                    accountName,
                                    savedTx.accountAmountMicros,
                                    savedTx.accountCurrency,
                                    sourceBadge,
                                    settings
                                )
                            } else {
                                floatingPromptLauncher(savedTx.id, effectiveDraft, accountName, settings)
                            }
                        }
                    }
                    CaptureHandleResult(
                        logId = logId,
                        status = matchedStatus,
                        transactionId = savedTx.id,
                        mergedIntoExisting = false,
                        draft = effectiveDraft,
                        message = "自动记账成功"
                    )
                },
                onFailure = { err ->
                    val errMsg = err.message ?: "写入账单失败"
                    rawCaptureLogDao.update(
                        initialLog.copy(
                            id = logId,
                            parseStatus = ParseStatus.FAILED,
                            parserUsed = effectiveDraft.parserUsed,
                            extractedJson = effectiveDraftJson,
                            errorMessage = errMsg
                        )
                    )
                    CaptureHandleResult(
                        logId = logId,
                        status = ParseStatus.FAILED,
                        draft = effectiveDraft,
                        message = errMsg
                    )
                }
            )
        }
    }

    override suspend fun testParseText(
        title: String,
        content: String,
        sourcePackage: String,
        allowLlm: Boolean
    ): Result<ParsedBillDraft?> = testParseText(
        title = title,
        content = content,
        sourcePackage = sourcePackage,
        allowLlm = allowLlm,
        channel = CaptureChannel.NOTIFICATION
    )

    override suspend fun testParseText(
        title: String,
        content: String,
        sourcePackage: String,
        allowLlm: Boolean,
        channel: String
    ): Result<ParsedBillDraft?> {
        val settings = runCatching { settingsProvider() }.getOrDefault(AppSettings())
        val aliases = accountAliasDao.getEnabled()
        val allAccounts = accountDao.getAll()
        val activeAccounts = allAccounts.filter { !it.archived }.ifEmpty { allAccounts }
        val categories = categoryDao.getAll()
        val now = System.currentTimeMillis()

        // 规则测试与新账单共用分类校验和商户记忆，仅读取历史，不创建交易或采集日志。
        suspend fun preview(draft: ParsedBillDraft?): ParsedBillDraft? {
            if (draft == null) return null
            if (draft.type == TransactionType.TRANSFER) return draft.copy(categoryId = null, categoryName = "")
            val pool = categories.associateBy { it.id }
            val category = resolveDraftCategory(draft, draft.type, pool, "$title\n$content")
            return applyHistoricalMerchantCategoryMemory(
                draft.copy(categoryId = category?.id, categoryName = category?.name.orEmpty()),
                pool, settings.activeLedgerId
            )
        }

        if (channel.equals(CaptureChannel.SCREEN, ignoreCase = true)) {
            val contentLines = content.lines()
                .map { it.trim() }
                .filter { it.isNotEmpty() }
            val screenLines = contentLines.ifEmpty {
                title.trim().takeIf { it.isNotEmpty() }?.let { listOf(it) } ?: emptyList()
            }
            if (screenLines.isEmpty()) {
                return Result.success(null)
            }

            val screenParser = ScreenBillParser(localRuleParser)
            val snapshot = ScreenSnapshot(
                packageName = sourcePackage,
                className = "",
                texts = screenLines,
                capturedAtMillis = now
            )
            var outcome = screenParser.parse(
                snapshot = snapshot,
                aliases = aliases,
                accounts = activeAccounts,
                categories = categories
            )
            if (outcome.draft != null) {
                return Result.success(preview(outcome.draft))
            }

            val cleanTitle = title.trim()
            if (outcome.ignoredReason.isBlank() &&
                cleanTitle.isNotEmpty() &&
                contentLines.isNotEmpty() &&
                !contentLines.contains(cleanTitle)
            ) {
                val withTitleOutcome = screenParser.parse(
                    snapshot = snapshot.copy(texts = listOf(cleanTitle) + contentLines),
                    aliases = aliases,
                    accounts = activeAccounts,
                    categories = categories
                )
                if (withTitleOutcome.draft != null) {
                    return Result.success(preview(withTitleOutcome.draft))
                }
                if (withTitleOutcome.ignoredReason.isNotBlank()) {
                    outcome = withTitleOutcome
                }
            }

            if (outcome.ignoredReason.isBlank() &&
                settings.jsRulesEnabled &&
                settings.jsOcrFallbackEnabled &&
                jsRuleEngine != null
            ) {
                jsRuleEngine.awaitReady()
                val ocrDraft = jsRuleEngine.parseScreenOcr(
                    packageName = sourcePackage,
                    screenText = screenLines.joinToString("\n"),
                    timestampMillis = now,
                    aliases = aliases,
                    accounts = activeAccounts,
                    categories = categories,
                    enableCategoryJs = settings.jsCategoryFallbackEnabled
                )
                if (ocrDraft != null) {
                    return Result.success(preview(ocrDraft))
                }
            }

            if (!allowLlm || outcome.ignoredReason.isNotBlank()) {
                return Result.success(null)
            }
            val screenInput = CaptureInput(
                channel = CaptureChannel.SCREEN,
                sourcePackage = sourcePackage,
                title = title,
                content = screenLines.joinToString("\n"),
                timestamp = now
            )
            return llmBillParser.parse(screenInput, settings, activeAccounts, categories).map { aiDraft ->
                preview(aiDraft)?.let {
                    enrichDraftAutoTags(
                        draft = it,
                        sourcePackage = sourcePackage,
                        rawContextText = "$title\n${screenLines.joinToString("\n")}".trim()
                    )
                }
            }
        }

        if (localRuleParser.isNoise(title, content)) {
            return Result.success(null)
        }

        val rules = parseRuleDao.getEnabled()
        val input = CaptureInput(
            channel = channel,
            sourcePackage = sourcePackage,
            title = title,
            content = content,
            timestamp = now
        )

        val localDraft = parseLocalDraft(
            input = input,
            rules = rules,
            aliases = aliases,
            activeAccounts = activeAccounts,
            categories = categories,
            settings = settings
        )
        if (localDraft != null) {
            return Result.success(preview(localDraft))
        }

        if (!allowLlm) {
            return Result.success(null)
        }

        return llmBillParser.parse(input, settings, activeAccounts, categories).map { aiDraft ->
            preview(aiDraft)?.let {
                enrichDraftAutoTags(
                    draft = it,
                    sourcePackage = sourcePackage,
                    rawContextText = "$title\n$content".trim()
                )
            }
        }
    }

    override suspend fun testLlmConnection(): Result<String> {
        val settings = settingsProvider()
        return llmBillParser.testConnection(settings)
    }

    override suspend fun promoteLogToAliasOrRule(
        logId: Long,
        accountId: Long,
        matchPattern: String,
        matchType: String
    ): Result<Unit> = runCatching {
        val log = rawCaptureLogDao.getById(logId)
            ?: throw IllegalArgumentException("未找到捕获日志 #$logId")
        accountDao.getById(accountId)
            ?: throw IllegalArgumentException("未找到目标账户 #$accountId")

        val normalizedType = matchType.trim().uppercase(Locale.ROOT)
        require(normalizedType in VALID_ALIAS_TYPES) {
            "不支持的匹配类型: $matchType"
        }

        val effectivePattern = matchPattern.trim().ifBlank {
            if (normalizedType == AliasMatchType.PACKAGE) log.sourcePackage.trim() else ""
        }
        require(effectivePattern.isNotBlank()) { "匹配模式不能为空" }

        accountAliasDao.insert(
            AccountAliasEntity(
                accountId = accountId,
                matchType = normalizedType,
                pattern = effectivePattern,
                priority = 110,
                enabled = true
            )
        )
        Unit
    }

    override suspend fun saveAlias(alias: AccountAliasEntity): Long {
        return if (alias.id == 0L) {
            accountAliasDao.insert(alias)
        } else {
            accountAliasDao.update(alias)
            alias.id
        }
    }

    override suspend fun deleteAlias(aliasId: Long) {
        accountAliasDao.deleteById(aliasId)
    }

    override suspend fun saveRule(rule: ParseRuleEntity): Long {
        return if (rule.id == 0L) {
            parseRuleDao.insert(rule)
        } else {
            parseRuleDao.update(rule)
            rule.id
        }
    }

    override suspend fun deleteRule(ruleId: Long) {
        parseRuleDao.deleteById(ruleId)
    }

    override suspend fun inspectPermissions(): DevicePermissionReport = permissionInspector()

    override suspend fun tryRootGrantPermissions(): Result<String> = rootGranter()

    private suspend fun parseLocalDraft(
        input: CaptureInput,
        rules: List<ParseRuleEntity>,
        aliases: List<AccountAliasEntity>,
        activeAccounts: List<AccountEntity>,
        categories: List<CategoryEntity>,
        settings: AppSettings
    ): ParsedBillDraft? {
        val customRules = rules.filter { !it.isBuiltIn }
        if (customRules.isNotEmpty()) {
            localRuleParser.parseExplicitRules(
                input = input,
                rules = customRules,
                aliases = aliases,
                accounts = activeAccounts,
                categories = categories
            )?.let { return it }
        }

        // 同时出现消费和退款时，通用支付模板容易提取到原订单金额。
        if (localRuleParser.hasSettledRefundAmount("${input.title}\n${input.content}")) {
            localRuleParser.parseHeuristicallyOnly(input, aliases, activeAccounts, categories)?.let { return it }
        }

        if (settings.jsRulesEnabled && jsRuleEngine != null) {
            jsRuleEngine.awaitReady()
            jsRuleEngine.parseIncoming(
                input = input,
                aliases = aliases,
                accounts = activeAccounts,
                categories = categories,
                enableCategoryJs = settings.jsCategoryFallbackEnabled
            )?.let { return it }
        }

        val builtInRules = rules.filter { it.isBuiltIn }
        if (builtInRules.isNotEmpty()) {
            localRuleParser.parseExplicitRules(
                input = input,
                rules = builtInRules,
                aliases = aliases,
                accounts = activeAccounts,
                categories = categories
            )?.let { return it }
        }

        return localRuleParser.parseHeuristicallyOnly(
            input = input,
            aliases = aliases,
            accounts = activeAccounts,
            categories = categories
        )
    }

    private data class TransferResolution(
        val type: String,
        val fromAccountId: Long,
        val toAccountId: Long?,
        val degradedToHintTag: String = ""
    )

    private fun resolveTransferSemantics(
        draft: ParsedBillDraft,
        resolvedFromId: Long,
        activeAccounts: List<AccountEntity>,
        accountsById: Map<Long, AccountEntity>,
        aliases: List<AccountAliasEntity>
    ): TransferResolution {
        if (draft.type != TransactionType.TRANSFER) {
            return TransferResolution(
                type = draft.type,
                fromAccountId = resolvedFromId,
                toAccountId = null
            )
        }

        val resolvedToId = draft.toAccountId?.takeIf { it in accountsById }
            ?: draft.toAccountHint.takeIf { it.isNotBlank() }?.let { hint ->
                resolveStrictAccountByHint(hint, activeAccounts, aliases)
            }

        var fromId = resolvedFromId
        if (resolvedToId != null && resolvedToId == fromId && draft.accountHint.isBlank()) {
            val altFromId = activeAccounts.firstOrNull {
                it.id != resolvedToId && it.currencyCode.equals(draft.origCurrency, ignoreCase = true)
            }?.id ?: activeAccounts.firstOrNull { it.id != resolvedToId }?.id
            if (altFromId != null) {
                fromId = altFromId
            }
        }

        if (resolvedToId != null && fromId != resolvedToId) {
            return TransferResolution(
                type = TransactionType.TRANSFER,
                fromAccountId = fromId,
                toAccountId = resolvedToId
            )
        }

        val cleanHint = draft.toAccountHint.trim()
        val fallbackTag = if (cleanHint.isNotBlank()) "[转入:$cleanHint]" else ""
        return TransferResolution(
            type = TransactionType.EXPENSE,
            fromAccountId = resolvedFromId,
            toAccountId = null,
            degradedToHintTag = fallbackTag
        )
    }

    private fun resolveStrictAccountByHint(
        hint: String,
        accounts: List<AccountEntity>,
        aliases: List<AccountAliasEntity>
    ): Long? {
        val cleanHint = hint.trim()
        if (cleanHint.isEmpty() || accounts.isEmpty()) return null

        // 1. 精确匹配账户名
        accounts.firstOrNull { it.name.equals(cleanHint, ignoreCase = true) }?.let { return it.id }

        val isCreditHint = cleanHint.contains("信用卡") || cleanHint.contains("贷记卡")
        val isDebitHint = cleanHint.contains("储蓄卡") || cleanHint.contains("借记卡") || cleanHint.contains("一卡通")

        // 2. 账户名包含提示词（优先卡种一致与长名字）
        accounts.filter { it.name.contains(cleanHint, ignoreCase = true) }
            .sortedWith(
                compareByDescending<AccountEntity> { acc ->
                    when {
                        isCreditHint && acc.groupType == AccountGroup.CREDIT -> 2
                        isDebitHint && acc.groupType == AccountGroup.DEBIT -> 2
                        !isCreditHint && !isDebitHint && acc.groupType != AccountGroup.CREDIT -> 1
                        else -> 0
                    }
                }.thenByDescending { it.name.length }
            )
            .firstOrNull()
            ?.let { return it.id }

        // 3. 别名严格匹配（不回退到 accounts.firstOrNull()）
        val activeIds = accounts.map { it.id }.toSet()
        val enabledAliases = aliases
            .filter { it.enabled && it.accountId in activeIds }
            .sortedWith(compareByDescending<AccountAliasEntity> { it.priority }.thenBy { it.id })

        val cardLast4 = localRuleParser.extractAccountHint(cleanHint).ifBlank {
            if (cleanHint.length == 4 && cleanHint.all { it.isDigit() }) cleanHint else ""
        }
        if (cardLast4.isNotBlank()) {
            for (alias in enabledAliases) {
                if (!alias.matchType.equals(AliasMatchType.CARD_LAST4, ignoreCase = true)) continue
                val pattern = alias.pattern.trim()
                if (pattern.isNotEmpty() && cardLast4.equals(pattern, ignoreCase = true)) {
                    return alias.accountId
                }
            }
            val last4Regex = Regex("(?<!\\d)${Regex.escape(cardLast4)}(?!\\d)")
            accounts.firstOrNull { last4Regex.containsMatchIn(it.name) }?.let { return it.id }
        }

        matchBestExternalOrStrictAlias(
            hint = cleanHint,
            cardLast4 = cardLast4,
            enabledAliases = enabledAliases
        )?.let { return it.accountId }

        // 4. 提示词包含完整非泛化账户名（如 "光大银行信用卡(1234)" 匹配 "光大银行"）
        accounts.filter { acc ->
            acc.name.length >= 2 &&
                cleanHint.contains(acc.name, ignoreCase = true) &&
                !isGenericShellAccountKeyword(acc.name, cleanHint) &&
                acc.name.trim().lowercase(Locale.ROOT) !in GENERIC_CARD_GROUP_ALIAS_KEYWORDS
        }.sortedWith(
            compareByDescending<AccountEntity> { acc ->
                when {
                    isCreditHint && acc.groupType == AccountGroup.CREDIT -> 2
                    isDebitHint && acc.groupType == AccountGroup.DEBIT -> 2
                    !isCreditHint && !isDebitHint && acc.groupType != AccountGroup.CREDIT -> 1
                    else -> 0
                }
            }.thenByDescending { it.name.length }
        ).firstOrNull()?.let { return it.id }

        return null
    }

    private fun isGenericShellAccountKeyword(candidate: String, fullHint: String): Boolean {
        val normCandidate = candidate.trim().lowercase(Locale.ROOT)
        val normHint = fullHint.trim().lowercase(Locale.ROOT)
        if (normCandidate == normHint) return false
        return normCandidate in GENERIC_TRANSFER_SHELL_KEYWORDS
    }

    private fun isSmsNotificationFallback(channel: String, sourcePackage: String): Boolean =
        channel.equals(CaptureChannel.NOTIFICATION, ignoreCase = true) &&
            SmsNotificationFilter.isSmsNotificationPackage(sourcePackage)

    private fun isSmsOrSmsNotification(channel: String, sourcePackage: String): Boolean =
        channel.equals(CaptureChannel.SMS, ignoreCase = true) ||
            isSmsNotificationFallback(channel, sourcePackage)

    private fun normalizeSmsContentForDedup(rawContent: String): String {
        val trimmed = rawContent.trim()
        if (trimmed.isEmpty()) return ""
        return SMS_BRACKET_PREFIX_REGEX.replaceFirst(trimmed, "")
            .replace(Regex("\\s+"), " ")
            .trim()
            .lowercase(Locale.ROOT)
    }

    private fun isChannelEnabled(input: CaptureInput, settings: AppSettings): Boolean = when {
        isSmsNotificationFallback(input.channel, input.sourcePackage) -> settings.smsCaptureEnabled
        input.channel == CaptureChannel.NOTIFICATION -> settings.notificationCaptureEnabled
        input.channel == CaptureChannel.SMS -> settings.smsCaptureEnabled
        input.channel == CaptureChannel.SCREEN -> settings.accessibilityCaptureEnabled
        input.channel == CaptureChannel.AUTO_ACCOUNTING -> settings.autoAccountingBridgeEnabled
        else -> true
    }

    private fun enrichDraftAutoTags(
        draft: ParsedBillDraft,
        sourcePackage: String,
        rawContextText: String
    ): ParsedBillDraft {
        val inferred = localRuleParser.inferAutoTags(
            sourcePackage = sourcePackage,
            merchant = draft.merchant,
            fullText = listOf(rawContextText, draft.merchant, draft.note, draft.tags)
                .filter { it.isNotBlank() }
                .joinToString(" "),
            categoryName = draft.categoryName,
            currency = draft.origCurrency
        )
        val merged = TagTextCodec.merge(draft.tags, inferred)
        return if (merged == draft.tags) draft else draft.copy(tags = merged)
    }

    private fun normalizeExternalTags(raw: String): String {
        if (raw.isBlank()) return ""
        val parts = raw.split(EXTERNAL_TAG_SPLIT_REGEX)
            .asSequence()
            .map { it.trim().trimStart('#').trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .toList()
        return TagTextCodec.format(parts)
    }

    private fun buildExternalNote(
        merchant: String,
        shopItem: String,
        note: String
    ): String {
        val cleanMerchant = merchant.trim()
        val item = shopItem.trim().takeUnless {
            it.isEmpty() || (cleanMerchant.isNotEmpty() && it.equals(cleanMerchant, ignoreCase = true))
        }.orEmpty()
        val remark = note.trim().takeUnless {
            it.isEmpty() || (cleanMerchant.isNotEmpty() && it.equals(cleanMerchant, ignoreCase = true))
        }.orEmpty()

        return when {
            item.isEmpty() && remark.isEmpty() -> ""
            item.isEmpty() -> remark
            remark.isEmpty() -> item
            remark.contains(item, ignoreCase = true) -> remark
            item.contains(remark, ignoreCase = true) -> item
            else -> "$item · $remark"
        }
    }

    // 屏幕识别与保存之间可能删改了分类，转账还可能因缺少目标账户而降级为支出。
    private fun resolveDraftCategory(
        draft: ParsedBillDraft,
        type: String,
        categoriesById: Map<Long, CategoryEntity>,
        rawText: String
    ): CategoryEntity? {
        if (type == TransactionType.TRANSFER) return null
        val byId = draft.categoryId?.let { categoriesById[it] }
        if (byId != null && byId.type.equals(type, ignoreCase = true)) return byId
        val typedCategories = categoriesById.values.filter { it.type.equals(type, ignoreCase = true) }
        if (typedCategories.isEmpty()) return null
        val name = draft.categoryName.trim()
        if (name.isNotBlank() && name !in FALLBACK_CATEGORY_NAMES) {
            findExactCategoryMatch(name, typedCategories)?.let { return it }
        }
        return localRuleParser.resolveCategory(
            type = type,
            merchant = draft.merchant,
            fullText = listOf(draft.note, rawText).joinToString(" "),
            ruleDefaultCategoryName = "",
            categories = typedCategories
        )
    }

    private fun resolveExternalCategory(
        type: String,
        categoryName: String?,
        merchant: String,
        fullText: String,
        categories: List<CategoryEntity>
    ): CategoryEntity? {
        val typedCategories = categories.filter { it.type.equals(type, ignoreCase = true) }
        if (typedCategories.isEmpty()) return null
        val target = categoryName?.trim().orEmpty()
        if (target.isNotEmpty() && target !in FALLBACK_CATEGORY_NAMES) {
            findExactCategoryMatch(target, typedCategories)?.let { return it }
        }
        // 外部平台的“购物”等宽泛标签往往覆盖实际商品。具体的映射或自定义分类优先。
        val candidates = JsCategoryMapper.mapToYubraeCandidates(target, type)
            .filterNot { it in FALLBACK_CATEGORY_NAMES }
        val mapped = findBestCategoryMatch(candidates, typedCategories)
        if (mapped != null && !JsCategoryMapper.isBroadExpense(target, type)) return mapped
        val inferred = localRuleParser.resolveCategory(
            type = type,
            merchant = merchant,
            fullText = fullText,
            ruleDefaultCategoryName = "",
            categories = typedCategories
        )
        if (mapped == null || inferred?.parentId == mapped.id) return inferred
        return if (target == "购物" && inferred != null && inferred.name !in FALLBACK_CATEGORY_NAMES) inferred else mapped
    }

    private fun buildScreenLogTitle(packageName: String, pageKind: ScreenPageKind): String {
        val pkgLower = packageName.trim().lowercase(Locale.ROOT)
        val appLabel = when {
            pkgLower == "com.tencent.mm" -> "微信"
            pkgLower == "com.eg.android.alipaygphone" -> "支付宝"
            pkgLower == "com.tencent.mobileqq" -> "QQ"
            pkgLower == "com.tencent.tim" -> "TIM"
            pkgLower == "com.unionpay" -> "云闪付"
            pkgLower == "com.xunmeng.pinduoduo" -> "拼多多"
            pkgLower == "com.taobao.taobao" -> "淘宝"
            pkgLower == "com.tmall.wireless" -> "天猫"
            pkgLower == "com.jingdong.app.mall" -> "京东"
            pkgLower == "com.sankuai.meituan.takeoutnew" -> "美团外卖"
            pkgLower == "com.sankuai.meituan" -> "美团"
            pkgLower == "me.ele" -> "饿了么"
            pkgLower == "com.ss.android.ugc.aweme" -> "抖音"
            pkgLower == "com.xingin.xhs" -> "小红书"
            pkgLower == "com.shizhuang.duapp" -> "得物"
            pkgLower == "com.achievo.vipshop" -> "唯品会"
            pkgLower == "com.wudaokou.hippo" -> "盒马"
            pkgLower == "cn.samsclub.app" -> "山姆"
            pkgLower in setOf("com.miui.tsmclient", "com.mipay.wallet", "com.xiaomi.pass") -> "小米钱包"
            pkgLower == "com.huawei.wallet" -> "华为钱包"
            pkgLower == "com.hihonor.wallet" -> "荣耀钱包"
            pkgLower in setOf("com.finshell.wallet", "com.coloros.wallet") -> "OPPO钱包"
            pkgLower == "com.vivo.wallet" -> "vivo钱包"
            pkgLower == "com.samsung.android.spay" -> "Samsung Pay"
            pkgLower.contains("cmbchina") -> "招商银行"
            pkgLower.contains("icbc") -> "工商银行"
            pkgLower.contains("chinamworld") -> "建设银行"
            pkgLower.contains("bankabc") -> "农业银行"
            pkgLower.contains("pingan") -> "平安银行"
            pkgLower.contains("wise") -> "Wise"
            pkgLower.contains("paypal") -> "PayPal"
            pkgLower.contains("revolut") -> "Revolut"
            else -> ""
        }
        val pageLabel = when (pageKind) {
            ScreenPageKind.PAY_SUCCESS -> "支付成功页"
            ScreenPageKind.BILL_DETAIL -> "账单详情页"
            ScreenPageKind.ORDER_DETAIL -> "订单详情页"
            ScreenPageKind.UNKNOWN -> "屏幕页面"
        }
        return if (appLabel.isNotBlank()) "$appLabel$pageLabel" else pageLabel
    }

    private fun appendOrderNoIfMissing(note: String, orderNo: String): String {
        val cleanNote = note.trim()
        val cleanOrder = orderNo.trim()
        if (cleanOrder.isBlank() || containsOrderNo(cleanNote, cleanOrder)) return cleanNote
        return if (cleanNote.isBlank()) "单号:$cleanOrder" else "$cleanNote | 单号:$cleanOrder"
    }

    private fun logMatchesOrderNo(log: RawCaptureLogEntity, orderNo: String): Boolean {
        val extracted = extractOrderNoFromJson(log.extractedJson)
        if (extracted.isNotBlank()) return extracted.equals(orderNo, ignoreCase = true)
        return orderNo.length >= 8 && containsOrderNo(log.content, orderNo)
    }

    // 订单号可能只差末尾的分单后缀，子串相同不能作为强防重依据。
    private fun containsOrderNo(text: String, orderNo: String): Boolean =
        text.contains(orderNo, ignoreCase = true) && ORDER_NO_TOKEN.findAll(text).any {
            it.value.equals(orderNo, ignoreCase = true)
        }

    private fun enrichMergedRequest(
        base: RecordTransactionRequest,
        incomingDraft: ParsedBillDraft,
        orderNo: String,
        accountsById: Map<Long, AccountEntity>,
        incomingDiscountMicros: Long = 0L
    ): RecordTransactionRequest {
        val targetAccCurrency = accountsById[base.accountId]?.currencyCode.orEmpty()
        val enrichedManualAmount = if (
            base.manualAccountAmountMicros == null &&
            incomingDraft.manualAccountAmountMicros != null &&
            incomingDraft.manualAccountAmountMicros > 0L &&
            targetAccCurrency.isNotBlank() &&
            !targetAccCurrency.equals(base.origCurrency, ignoreCase = true)
        ) {
            incomingDraft.manualAccountAmountMicros
        } else {
            base.manualAccountAmountMicros
        }
        val enrichedNote = appendOrderNoIfMissing(base.note, orderNo)
        val enrichedDiscount = if (
            base.discountAmountMicros == 0L &&
            incomingDiscountMicros > 0L &&
            base.type == TransactionType.EXPENSE
        ) {
            incomingDiscountMicros
        } else {
            base.discountAmountMicros
        }
        return base.copy(
            manualAccountAmountMicros = enrichedManualAmount,
            note = enrichedNote,
            discountAmountMicros = enrichedDiscount
        )
    }

    private fun extractCardLast4ForMatch(text: String): String {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return ""
        if (trimmed.length == 4 && trimmed.all(Char::isDigit)) return trimmed
        localRuleParser.extractAccountHint(trimmed).takeIf { it.isNotBlank() }?.let { return it }
        return CARD_LAST4_EXTRACT_REGEX.find(trimmed)?.groupValues?.getOrNull(1).orEmpty()
    }

    private fun findRecentScreenPaySuccessDiscountCorrectionMatch(
        finalDraft: ParsedBillDraft,
        sourcePackage: String,
        incomingOrderNo: String,
        discountAmountMicros: Long,
        recentTxs: List<TransactionEntity>,
        logsGroupedByTxId: Map<Long, List<RawCaptureLogEntity>>,
        categoriesById: Map<Long, CategoryEntity> = emptyMap(),
        accountsById: Map<Long, AccountEntity> = emptyMap()
    ): TransactionEntity? {
        if (finalDraft.type != TransactionType.EXPENSE || discountAmountMicros <= 0L) return null
        if (finalDraft.origAmountMicros <= 0L) return null
        val incomingNormMerchant = normalizeMerchantForMatch(finalDraft.merchant)
        if (incomingNormMerchant.isBlank() ||
            CaptureDeduplicator.isGenericPlatformMerchant(incomingNormMerchant) ||
            isBankIssuerShellMerchant(incomingNormMerchant)
        ) {
            return null
        }

        val incomingCleanOrder = incomingOrderNo.trim()
        val incomingLast4 = extractCardLast4ForMatch(finalDraft.accountHint)
        val incomingAccountName = finalDraft.accountId?.let { accountsById[it]?.name }.orEmpty()
        val expectedOriginalMicros = finalDraft.origAmountMicros + discountAmountMicros

        return recentTxs
            .asSequence()
            .filter { tx ->
                if (tx.type != TransactionType.EXPENSE) return@filter false
                if (!tx.origCurrency.equals(finalDraft.origCurrency, ignoreCase = true)) return@filter false
                if (tx.discountAmountMicros != 0L) return@filter false
                if (abs(tx.timestamp - finalDraft.timestamp) > PAY_SUCCESS_DISCOUNT_CORRECTION_WINDOW_MILLIS) {
                    return@filter false
                }
                if (finalDraft.origAmountMicros >= tx.origAmountMicros) return@filter false
                if (!deduplicator.isSameCurrencyAmountClose(tx.origAmountMicros, expectedOriginalMicros)) {
                    return@filter false
                }

                val txLogs = logsGroupedByTxId[tx.id].orEmpty()
                val hasMatchingPaySuccessLog = txLogs.any { log ->
                    (tx.sourceType.equals(CaptureChannel.SCREEN, ignoreCase = true) ||
                        log.channel.equals(CaptureChannel.SCREEN, ignoreCase = true)) &&
                        log.sourcePackage.equals(sourcePackage, ignoreCase = true) &&
                        (log.title.contains("支付成功") || log.parserUsed == "SCREEN_PAY_SUCCESS")
                }
                if (!hasMatchingPaySuccessLog) return@filter false

                val existingOrderNo = extractOrderNoFromRecord(tx, txLogs)
                if (existingOrderNo.isNotBlank() &&
                    incomingCleanOrder.isNotBlank() &&
                    !existingOrderNo.equals(incomingCleanOrder, ignoreCase = true)
                ) {
                    return@filter false
                }

                if (incomingLast4.isNotBlank()) {
                    val existingLast4 = extractCardLast4ForMatch(tx.note).ifBlank {
                        txLogs.firstNotNullOfOrNull { log ->
                            extractCardLast4ForMatch("${log.title} ${log.content}").takeIf { it.isNotBlank() }
                        }.orEmpty()
                    }
                    if (existingLast4.isNotBlank() && existingLast4 != incomingLast4) {
                        return@filter false
                    }
                }

                val existingNormMerchant = normalizeMerchantForMatch(tx.merchant)
                if (existingNormMerchant.isBlank() ||
                    CaptureDeduplicator.isGenericPlatformMerchant(existingNormMerchant) ||
                    isBankIssuerShellMerchant(existingNormMerchant)
                ) {
                    return@filter false
                }
                val primaryLog = txLogs.firstOrNull()
                if (!deduplicator.isMerchantCompatible(
                        existing = tx,
                        incomingDraft = finalDraft,
                        allowPlatformShellMerge = false,
                        existingLog = primaryLog,
                        incomingRawText = "",
                        incomingSourcePackage = sourcePackage,
                        existingCategoryName = tx.categoryId?.let { categoriesById[it]?.name }.orEmpty(),
                        existingAccountName = accountsById[tx.accountId]?.name.orEmpty(),
                        incomingAccountName = incomingAccountName
                    )
                ) {
                    return@filter false
                }
                existingNormMerchant == incomingNormMerchant ||
                    existingNormMerchant.contains(incomingNormMerchant) ||
                    incomingNormMerchant.contains(existingNormMerchant)
            }
            .minByOrNull { abs(it.timestamp - finalDraft.timestamp) }
    }

    private suspend fun applyPaySuccessDiscountCorrection(
        existing: TransactionEntity,
        existingLog: RawCaptureLogEntity?,
        finalDraft: ParsedBillDraft,
        incomingChannel: String,
        incomingSourcePackage: String,
        orderNo: String,
        discountAmountMicros: Long,
        accountsById: Map<Long, AccountEntity>,
        categoriesById: Map<Long, CategoryEntity>,
        settings: AppSettings,
        showFloatingPrompt: Boolean,
        sourceBadge: String
    ): Result<TransactionEntity> {
        val existingAccName = accountsById[existing.accountId]?.name.orEmpty().trim()
        val incomingAccName = finalDraft.accountId?.let { accountsById[it]?.name.orEmpty().trim() }.orEmpty()
        val existingHasCardHint = CARD_LAST4_NOTE_REGEX.containsMatchIn(existing.note)
        val newAccountId = if (
            finalDraft.accountId != null &&
            finalDraft.accountId != existing.accountId &&
            (
                (finalDraft.accountHint.isNotBlank() && !existing.note.contains(finalDraft.accountHint)) ||
                    (!existingHasCardHint &&
                        existingAccName in GENERIC_WALLET_ACCOUNT_NAMES &&
                        incomingAccName.isNotBlank() &&
                        incomingAccName !in GENERIC_WALLET_ACCOUNT_NAMES)
                )
        ) {
            finalDraft.accountId
        } else {
            existing.accountId
        }

        val targetAccCurrency = accountsById[newAccountId]?.currencyCode ?: existing.accountCurrency
        val manualAccountAmount = if (
            !targetAccCurrency.equals(finalDraft.origCurrency, ignoreCase = true) &&
            finalDraft.manualAccountAmountMicros != null &&
            finalDraft.manualAccountAmountMicros > 0L
        ) {
            finalDraft.manualAccountAmountMicros
        } else {
            null
        }

        val betterMerchant = chooseUnmaskedMerchant(existing.merchant, finalDraft.merchant)
        val mergedNote = appendOrderNoIfMissing(
            deduplicator.mergeNotesForEnrichment(
                existingNote = existing.note,
                incomingAccountHint = finalDraft.accountHint,
                incomingNote = finalDraft.note
            ),
            orderNo
        )
        val mergedTags = deduplicator.mergeTagsForEnrichment(
            existingTags = existing.tags,
            incomingTags = finalDraft.tags,
            existing = existing,
            existingLog = existingLog,
            incomingDraft = finalDraft,
            incomingChannel = incomingChannel,
            incomingSourcePackage = incomingSourcePackage
        )
        val finalCategoryId = deduplicator.chooseBetterCategoryId(
            existing = existing,
            existingLog = existingLog,
            incomingCategoryId = finalDraft.categoryId,
            categoriesById = categoriesById
        )

        val req = RecordTransactionRequest(
            existingId = existing.id,
            type = existing.type,
            timestamp = minOf(existing.timestamp, finalDraft.timestamp),
            origAmountMicros = finalDraft.origAmountMicros,
            origCurrency = finalDraft.origCurrency,
            accountId = newAccountId,
            manualAccountAmountMicros = manualAccountAmount,
            toAccountId = existing.toAccountId,
            manualToAmountMicros = existing.toAmountMicros,
            categoryId = finalCategoryId,
            merchant = betterMerchant,
            note = mergedNote,
            tags = mergedTags,
            reimburseStatus = existing.reimburseStatus,
            sourceType = existing.sourceType,
            rawEventId = existing.rawEventId,
            status = existing.status
        ).preserveDetailsOf(existing).copy(
            discountAmountMicros = discountAmountMicros.coerceAtLeast(0L)
        )

        val saveResult = ledgerService.saveTransaction(req)
        saveResult.onSuccess { updatedTx ->
            if (updatedTx.status == TransactionStatus.PENDING &&
                showFloatingPrompt &&
                settings.floatingConfirmEnabled
            ) {
                val updatedCategoryName = updatedTx.categoryId?.let { categoriesById[it]?.name }.orEmpty()
                val updatedDraft = finalDraft.copy(
                    type = updatedTx.type,
                    origAmountMicros = updatedTx.origAmountMicros,
                    origCurrency = updatedTx.origCurrency,
                    accountId = updatedTx.accountId,
                    categoryId = updatedTx.categoryId,
                    categoryName = updatedCategoryName,
                    merchant = updatedTx.merchant,
                    note = updatedTx.note,
                    tags = updatedTx.tags,
                    timestamp = updatedTx.timestamp,
                    manualAccountAmountMicros = manualAccountAmount
                )
                val accountName = accountsById[updatedTx.accountId]?.name.orEmpty()
                runCatching {
                    if (richFloatingPromptLauncher != null) {
                        richFloatingPromptLauncher.invoke(
                            updatedTx.id,
                            updatedDraft,
                            accountName,
                            updatedTx.accountAmountMicros,
                            updatedTx.accountCurrency,
                            sourceBadge,
                            settings
                        )
                    } else {
                        floatingPromptLauncher(updatedTx.id, updatedDraft, accountName, settings)
                    }
                }
            }
        }
        return saveResult
    }

    private suspend fun cleanupShadowOriginalPricePaySuccessTx(
        primaryTxId: Long,
        finalDraft: ParsedBillDraft,
        sourcePackage: String,
        incomingOrderNo: String,
        discountAmountMicros: Long,
        step3bTxs: List<TransactionEntity>,
        logsGroupedByTxId: Map<Long, List<RawCaptureLogEntity>>,
        categoriesById: Map<Long, CategoryEntity>,
        accountsById: Map<Long, AccountEntity>
    ) {
        if (discountAmountMicros <= 0L) return
        val shadowCandidates = step3bTxs.filter {
            it.id != primaryTxId && !it.sourceType.equals(CaptureChannel.MANUAL, ignoreCase = true)
        }
        if (shadowCandidates.isEmpty()) return

        val shadowTx = findRecentScreenPaySuccessDiscountCorrectionMatch(
            finalDraft = finalDraft,
            sourcePackage = sourcePackage,
            incomingOrderNo = incomingOrderNo,
            discountAmountMicros = discountAmountMicros,
            recentTxs = shadowCandidates,
            logsGroupedByTxId = logsGroupedByTxId,
            categoriesById = categoriesById,
            accountsById = accountsById
        ) ?: return

        val shadowLogs = logsGroupedByTxId[shadowTx.id].orEmpty().ifEmpty {
            shadowTx.rawEventId?.let { rawCaptureLogDao.getById(it) }?.let(::listOf).orEmpty()
        }
        val deleteResult = ledgerService.deleteTransaction(shadowTx.id)
        if (deleteResult.isSuccess) {
            val shadowMsg = "原价过渡支付成功页已由实付交易 #$primaryTxId 替换并合并"
            for (shadowLog in shadowLogs) {
                rawCaptureLogDao.update(
                    shadowLog.copy(
                        parseStatus = ParseStatus.MERGED_DEDUP,
                        linkedTransactionId = primaryTxId,
                        errorMessage = shadowMsg
                    )
                )
            }
        }
    }

    private fun findRecentScreenPaySuccessMatch(
        finalDraft: ParsedBillDraft,
        sourcePackage: String,
        incomingOrderNo: String,
        screenPageKind: ScreenPageKind?,
        recentTxs: List<TransactionEntity>,
        logsGroupedByTxId: Map<Long, List<RawCaptureLogEntity>>,
        categoriesById: Map<Long, CategoryEntity> = emptyMap(),
        accountsById: Map<Long, AccountEntity> = emptyMap()
    ): TransactionEntity? {
        val incomingNormMerchant = normalizeMerchantForMatch(finalDraft.merchant)
        val incomingCleanOrder = incomingOrderNo.trim()
        val incomingAccountName = finalDraft.accountId?.let { accountsById[it]?.name }.orEmpty()
        return recentTxs
            .asSequence()
            .filter { tx ->
                if (tx.type != finalDraft.type) return@filter false
                if (!tx.origCurrency.equals(finalDraft.origCurrency, ignoreCase = true)) return@filter false
                if (tx.origAmountMicros != finalDraft.origAmountMicros) return@filter false

                val txLogs = logsGroupedByTxId[tx.id].orEmpty()
                val hasMatchingScreenLog = txLogs.any { log ->
                    (tx.sourceType.equals(CaptureChannel.SCREEN, ignoreCase = true) ||
                        log.channel.equals(CaptureChannel.SCREEN, ignoreCase = true)) &&
                        log.sourcePackage.equals(sourcePackage, ignoreCase = true) &&
                        when (screenPageKind) {
                            ScreenPageKind.PAY_SUCCESS ->
                                log.title.contains("支付成功") ||
                                    log.title.contains("账单详情") ||
                                    log.parserUsed == "SCREEN_PAY_SUCCESS" ||
                                    log.parserUsed == "SCREEN_BILL_DETAIL"
                            else ->
                                log.title.contains("支付成功") ||
                                    log.parserUsed == "SCREEN_PAY_SUCCESS"
                        }
                }
                if (!hasMatchingScreenLog) return@filter false

                val existingOrderNo = extractOrderNoFromRecord(tx, txLogs)
                if (existingOrderNo.isNotBlank() &&
                    incomingCleanOrder.isNotBlank() &&
                    !existingOrderNo.equals(incomingCleanOrder, ignoreCase = true)
                ) {
                    return@filter false
                }

                val existingNormMerchant = normalizeMerchantForMatch(tx.merchant)
                val primaryLog = txLogs.firstOrNull()
                if (!deduplicator.isMerchantCompatible(
                        existing = tx,
                        incomingDraft = finalDraft,
                        allowPlatformShellMerge = screenPageKind == ScreenPageKind.BILL_DETAIL,
                        existingLog = primaryLog,
                        incomingRawText = "",
                        incomingSourcePackage = sourcePackage,
                        existingCategoryName = tx.categoryId?.let { categoriesById[it]?.name }.orEmpty(),
                        existingAccountName = accountsById[tx.accountId]?.name.orEmpty(),
                        incomingAccountName = incomingAccountName
                    )
                ) {
                    return@filter false
                }
                existingNormMerchant.isBlank() ||
                    incomingNormMerchant.isBlank() ||
                    existingNormMerchant == incomingNormMerchant ||
                    existingNormMerchant.contains(incomingNormMerchant) ||
                    incomingNormMerchant.contains(existingNormMerchant) ||
                    CaptureDeduplicator.isGenericPlatformMerchant(existingNormMerchant) ||
                    CaptureDeduplicator.isGenericPlatformMerchant(incomingNormMerchant)
            }
            .minByOrNull { abs(it.timestamp - finalDraft.timestamp) }
    }

    private data class CandidateTimestampExtraction(
        val candidateTimestamps: List<Long>,
        val explicitTextTimestamps: List<Long>
    )

    private data class HistoricalBillMatch(
        val existingTx: TransactionEntity,
        val anchorTimestamp: Long,
        val logsByTxId: Map<Long, RawCaptureLogEntity>,
        val matchedByTimelessRedPacket: Boolean = false
    )

    private data class HistoricalOrderDetailMatch(
        val existingTx: TransactionEntity,
        val anchorTimestamp: Long,
        val logsByTxId: Map<Long, RawCaptureLogEntity>,
        val mergeWindowMillis: Long,
        val shouldEnrichExisting: Boolean
    )

    private suspend fun markLogMergedAndBuildResult(
        logId: Long,
        initialLog: RawCaptureLogEntity,
        finalDraft: ParsedBillDraft,
        draftJson: String,
        transactionId: Long,
        message: String
    ): CaptureHandleResult {
        rawCaptureLogDao.update(
            initialLog.copy(
                id = logId,
                parseStatus = ParseStatus.MERGED_DEDUP,
                parserUsed = finalDraft.parserUsed,
                extractedJson = draftJson,
                linkedTransactionId = transactionId,
                errorMessage = message
            )
        )
        return CaptureHandleResult(
            logId = logId,
            status = ParseStatus.MERGED_DEDUP,
            transactionId = transactionId,
            mergedIntoExisting = true,
            draft = finalDraft,
            message = message
        )
    }

    private suspend fun findHistoricalOrderDetailMatch(
        finalDraft: ParsedBillDraft,
        sourcePackage: String,
        rawText: String,
        capturedAtMillis: Long,
        excludeLogId: Long,
        screenHasExplicitTimestamp: Boolean,
        categoriesById: Map<Long, CategoryEntity> = emptyMap(),
        accountsById: Map<Long, AccountEntity> = emptyMap()
    ): HistoricalOrderDetailMatch? {
        val incomingAccountName = finalDraft.accountId?.let { accountsById[it]?.name }.orEmpty()
        val timestampInfo = extractCandidateTimestamps(
            primaryTimestamp = finalDraft.timestamp,
            rawText = rawText,
            fallbackMillis = capturedAtMillis
        )
        val explicitAnchors = LinkedHashSet<Long>().apply {
            addAll(timestampInfo.explicitTextTimestamps)
            if (screenHasExplicitTimestamp) {
                add(finalDraft.timestamp)
            }
        }.toList()

        // 分支 A：页面提取到显式时间（±30 分钟匹配）
        if (explicitAnchors.isNotEmpty()) {
            val bestAnchorByTxId = LinkedHashMap<Long, Pair<TransactionEntity, Long>>()
            for (anchorTs in explicitAnchors) {
                val windowTxs = transactionDao.getBetween(
                    anchorTs - ORDER_EXPLICIT_TIME_DEDUP_WINDOW_MILLIS,
                    anchorTs + ORDER_EXPLICIT_TIME_DEDUP_WINDOW_MILLIS
                )
                for (tx in windowTxs) {
                    if (tx.type != finalDraft.type) continue
                    if (!tx.origCurrency.equals(finalDraft.origCurrency, ignoreCase = true)) continue
                    if (!deduplicator.isSameCurrencyAmountClose(tx.origAmountMicros, finalDraft.origAmountMicros)) continue
                    val existingPair = bestAnchorByTxId[tx.id]
                    if (existingPair == null ||
                        abs(tx.timestamp - anchorTs) < abs(tx.timestamp - existingPair.second)
                    ) {
                        bestAnchorByTxId[tx.id] = tx to anchorTs
                    }
                }
            }
            val anchorCandidates = bestAnchorByTxId.values.toList()
            if (anchorCandidates.isEmpty()) return null

            val minAnchor = explicitAnchors.minOrNull() ?: finalDraft.timestamp
            val logsByTxId = loadLogsByTxIdForCandidates(
                candidates = anchorCandidates.map { it.first },
                sinceMillis = minAnchor - ORDER_EXPLICIT_TIME_DEDUP_WINDOW_MILLIS - 60_000L,
                excludeLogId = excludeLogId
            )
            val bestAnchorMatch = anchorCandidates
                .asSequence()
                .filter { (tx, _) ->
                    val existingLog = logsByTxId[tx.id]
                    if (deduplicator.hasConflictingOrderNo(tx, existingLog, finalDraft, sourcePackage)) {
                        return@filter false
                    }
                    deduplicator.isMerchantCompatible(
                        existing = tx,
                        incomingDraft = finalDraft,
                        allowPlatformShellMerge = true,
                        existingLog = existingLog,
                        incomingRawText = rawText,
                        incomingSourcePackage = sourcePackage,
                        existingCategoryName = tx.categoryId?.let { categoriesById[it]?.name }.orEmpty(),
                        existingAccountName = accountsById[tx.accountId]?.name.orEmpty(),
                        incomingAccountName = incomingAccountName
                    )
                }
                .minByOrNull { (tx, anchorTs) -> abs(tx.timestamp - anchorTs) }
                ?: return null

            return HistoricalOrderDetailMatch(
                existingTx = bestAnchorMatch.first,
                anchorTimestamp = bestAnchorMatch.second,
                logsByTxId = logsByTxId,
                mergeWindowMillis = ORDER_EXPLICIT_TIME_DEDUP_WINDOW_MILLIS,
                shouldEnrichExisting = true
            )
        }

        // 分支 B：首屏未显示时间（30 天强关联回溯）
        val lookbackStart = capturedAtMillis - ORDER_TIMELESS_LOOKBACK_MILLIS
        val lookbackEnd = capturedAtMillis + ORDER_EXPLICIT_TIME_DEDUP_WINDOW_MILLIS
        val candidates = transactionDao.getBetween(lookbackStart, lookbackEnd)
            .asSequence()
            .filter { tx ->
                tx.type == finalDraft.type &&
                    tx.origCurrency.equals(finalDraft.origCurrency, ignoreCase = true) &&
                    deduplicator.isSameCurrencyAmountClose(tx.origAmountMicros, finalDraft.origAmountMicros)
            }
            .sortedWith(compareByDescending<TransactionEntity> { it.timestamp }.thenByDescending { it.id })
            .toList()
        if (candidates.isEmpty()) return null

        val logsByTxId = loadLogsByTxIdForCandidates(
            candidates = candidates,
            sinceMillis = lookbackStart - 60_000L,
            excludeLogId = excludeLogId
        )
        val matchedTx = candidates
            .asSequence()
            .filter { tx ->
                val existingLog = logsByTxId[tx.id]
                if (deduplicator.hasConflictingOrderNo(tx, existingLog, finalDraft, sourcePackage)) {
                    return@filter false
                }
                deduplicator.hasStrongEcommerceOrderAssociation(
                    existing = tx,
                    existingLog = existingLog,
                    incomingDraft = finalDraft,
                    sourcePackage = sourcePackage,
                    incomingRawText = rawText,
                    existingCategoryName = tx.categoryId?.let { categoriesById[it]?.name }.orEmpty(),
                    existingAccountName = accountsById[tx.accountId]?.name.orEmpty(),
                    incomingAccountName = incomingAccountName
                )
            }
            .minByOrNull { abs(capturedAtMillis - it.timestamp) }
            ?: return null

        val withinEnrichWindow = abs(capturedAtMillis - matchedTx.timestamp) <= ORDER_TIMELESS_ENRICH_WINDOW_MILLIS
        return HistoricalOrderDetailMatch(
            existingTx = matchedTx,
            anchorTimestamp = matchedTx.timestamp,
            logsByTxId = logsByTxId,
            mergeWindowMillis = CaptureDeduplicator.DEFAULT_WINDOW_MILLIS,
            shouldEnrichExisting = withinEnrichWindow
        )
    }

    private fun extractCandidateTimestamps(
        primaryTimestamp: Long,
        rawText: String,
        fallbackMillis: Long
    ): CandidateTimestampExtraction {
        val explicitTimestamps = LinkedHashSet<Long>()
        if (rawText.isNotBlank()) {
            for (m in FULL_DATETIME_REGEX.findAll(rawText)) {
                val year = m.groupValues[1].toIntOrNull() ?: continue
                val month = m.groupValues[2].toIntOrNull() ?: continue
                val day = m.groupValues[3].toIntOrNull() ?: continue
                val hour = m.groupValues[4].toIntOrNull() ?: continue
                val minute = m.groupValues[5].toIntOrNull() ?: continue
                val second = m.groupValues[6].toIntOrNull() ?: 0
                toEpochMillis(year, month, day, hour, minute, second)?.let { explicitTimestamps.add(it) }
            }

            // 剥离完整日期时间后再匹配 MM月dd日 HH:mm，避免将非当年的完整日期误提取为当年日期
            val withoutFullDates = FULL_DATETIME_REGEX.replace(rawText, " ")
            val fallbackDate = Instant.ofEpochMilli(fallbackMillis).atZone(zoneId).toLocalDateTime()
            for (m in MONTH_DAY_TIME_REGEX.findAll(withoutFullDates)) {
                val month = m.groupValues[1].toIntOrNull() ?: continue
                val day = m.groupValues[2].toIntOrNull() ?: continue
                val hour = m.groupValues[3].toIntOrNull() ?: continue
                val minute = m.groupValues[4].toIntOrNull() ?: continue
                val second = m.groupValues[5].toIntOrNull() ?: 0
                var millis = toEpochMillis(fallbackDate.year, month, day, hour, minute, second) ?: continue
                if (millis - fallbackMillis > 2L * 86_400_000L) {
                    millis = toEpochMillis(fallbackDate.year - 1, month, day, hour, minute, second) ?: millis
                }
                explicitTimestamps.add(millis)
            }
        }

        val allCandidates = LinkedHashSet<Long>()
        allCandidates.add(primaryTimestamp)
        allCandidates.addAll(explicitTimestamps)
        return CandidateTimestampExtraction(
            candidateTimestamps = allCandidates.toList(),
            explicitTextTimestamps = explicitTimestamps.toList()
        )
    }

    private fun toEpochMillis(
        year: Int,
        month: Int,
        day: Int,
        hour: Int,
        minute: Int,
        second: Int
    ): Long? {
        if (year !in 2000..2100) return null
        return runCatching {
            LocalDateTime.of(year, month, day, hour, minute, second)
                .atZone(zoneId)
                .toInstant()
                .toEpochMilli()
        }.getOrNull()
    }

    private suspend fun findHistoricalBillDetailMatch(
        finalDraft: ParsedBillDraft,
        sourcePackage: String,
        rawText: String,
        capturedAtMillis: Long,
        excludeLogId: Long,
        categoriesById: Map<Long, CategoryEntity>,
        accountsById: Map<Long, AccountEntity> = emptyMap()
    ): HistoricalBillMatch? {
        val incomingAccountName = finalDraft.accountId?.let { accountsById[it]?.name }.orEmpty()
        val timestampInfo = extractCandidateTimestamps(
            primaryTimestamp = finalDraft.timestamp,
            rawText = rawText,
            fallbackMillis = capturedAtMillis
        )

        // a) 多时间锚点精确匹配（如微信转账同时覆盖 转账时间 与 收款时间，±3 分钟窗口）
        val bestAnchorByTxId = LinkedHashMap<Long, Pair<TransactionEntity, Long>>()
        for (anchorTs in timestampInfo.candidateTimestamps) {
            val windowTxs = transactionDao.getBetween(
                anchorTs - HISTORICAL_DEDUP_WINDOW_MILLIS,
                anchorTs + HISTORICAL_DEDUP_WINDOW_MILLIS
            )
            for (tx in windowTxs) {
                if (tx.type != finalDraft.type) continue
                if (!tx.origCurrency.equals(finalDraft.origCurrency, ignoreCase = true)) continue
                if (tx.origAmountMicros != finalDraft.origAmountMicros) continue
                val existingPair = bestAnchorByTxId[tx.id]
                if (existingPair == null ||
                    abs(tx.timestamp - anchorTs) < abs(tx.timestamp - existingPair.second)
                ) {
                    bestAnchorByTxId[tx.id] = tx to anchorTs
                }
            }
        }
        val anchorCandidates = bestAnchorByTxId.values.toList()

        if (anchorCandidates.isNotEmpty()) {
            val minAnchor = timestampInfo.candidateTimestamps.minOrNull() ?: finalDraft.timestamp
            val logsByTxId = loadLogsByTxIdForCandidates(
                candidates = anchorCandidates.map { it.first },
                sinceMillis = minAnchor - HISTORICAL_DEDUP_WINDOW_MILLIS - 60_000L,
                excludeLogId = excludeLogId
            )
            val bestAnchorMatch = anchorCandidates
                .asSequence()
                .filter { (tx, _) ->
                    val existingLog = logsByTxId[tx.id]
                    if (deduplicator.hasConflictingOrderNo(tx, existingLog, finalDraft, sourcePackage)) {
                        return@filter false
                    }
                    deduplicator.isMerchantCompatible(
                        existing = tx,
                        incomingDraft = finalDraft,
                        allowPlatformShellMerge = true,
                        existingLog = existingLog,
                        incomingRawText = rawText,
                        incomingSourcePackage = sourcePackage,
                        existingCategoryName = tx.categoryId?.let { categoriesById[it]?.name }.orEmpty(),
                        existingAccountName = accountsById[tx.accountId]?.name.orEmpty(),
                        incomingAccountName = incomingAccountName
                    )
                }
                .minByOrNull { (tx, anchorTs) -> abs(tx.timestamp - anchorTs) }

            if (bestAnchorMatch != null) {
                return HistoricalBillMatch(
                    existingTx = bestAnchorMatch.first,
                    anchorTimestamp = bestAnchorMatch.second,
                    logsByTxId = logsByTxId,
                    matchedByTimelessRedPacket = false
                )
            }
        }

        // d) 无明确日期线索的历史微信/支付宝/QQ红包防重匹配（覆盖无时间回退与仅含 HH:mm(:ss) 领取时间的历史红包）
        val isWalletRedPacket = (
            sourcePackage.equals("com.tencent.mm", ignoreCase = true) ||
                sourcePackage.equals("com.eg.android.AlipayGphone", ignoreCase = true) ||
                sourcePackage.equals("com.tencent.mobileqq", ignoreCase = true) ||
                sourcePackage.equals("com.tencent.tim", ignoreCase = true)
            ) && (
                finalDraft.merchant.contains("红包") ||
                    finalDraft.categoryName.contains("红包") ||
                    finalDraft.note.contains("红包") ||
                    rawText.contains("红包")
                )
        val deltaFromCapture = abs(capturedAtMillis - finalDraft.timestamp)
        val hasTimeOnlyLine = hasStandaloneTimeOfDayLine(rawText)
        val hasTodayTimeLine = hasTodayTimeOfDayLine(rawText)
        val hasYesterdayTimeLine = hasYesterdayTimeOfDayLine(rawText)
        val hasOnlyTimeOfDayHint = timestampInfo.explicitTextTimestamps.isEmpty() &&
            !hasTodayTimeLine &&
            !hasYesterdayTimeLine &&
            deltaFromCapture > HISTORICAL_BILL_THRESHOLD_MILLIS &&
            (hasTimeOnlyLine || deltaFromCapture <= RED_PACKET_TIME_ONLY_MAX_DELTA_MILLIS)
        val hasNoExplicitDateTime = timestampInfo.explicitTextTimestamps.isEmpty() &&
            !hasTimeOnlyLine &&
            !hasTodayTimeLine &&
            !hasYesterdayTimeLine &&
            deltaFromCapture <= HISTORICAL_BILL_THRESHOLD_MILLIS
        if (!isWalletRedPacket || (!hasNoExplicitDateTime && !hasOnlyTimeOfDayHint)) {
            return null
        }

        val incomingSender = extractRedPacketSender(finalDraft.note, rawText).ifBlank {
            if (finalDraft.merchant.isNotBlank() &&
                !CaptureDeduplicator.isGenericPlatformMerchant(finalDraft.merchant)
            ) {
                finalDraft.merchant.trim()
            } else {
                ""
            }
        }
        val incomingWallet = detectRedPacketWallet(
            finalDraft.merchant,
            sourcePackage,
            finalDraft.note,
            rawText,
            incomingAccountName
        )
        if (hasOnlyTimeOfDayHint && incomingSender.isBlank()) {
            return null
        }
        val lookbackStart = if (incomingSender.isNotBlank()) {
            capturedAtMillis - RED_PACKET_NAMED_LOOKBACK_MILLIS
        } else {
            Instant.ofEpochMilli(capturedAtMillis)
                .atZone(zoneId)
                .toLocalDate()
                .atStartOfDay(zoneId)
                .toInstant()
                .toEpochMilli()
        }
        val redPacketWindowTxs = transactionDao.getBetween(
            lookbackStart,
            capturedAtMillis + HISTORICAL_DEDUP_WINDOW_MILLIS
        ).filter { tx ->
            tx.type == finalDraft.type &&
                tx.origCurrency.equals(finalDraft.origCurrency, ignoreCase = true) &&
                tx.origAmountMicros == finalDraft.origAmountMicros
        }
        if (redPacketWindowTxs.isEmpty()) return null

        val redPacketLogsByTxId = loadLogsByTxIdForCandidates(
            candidates = redPacketWindowTxs,
            sinceMillis = lookbackStart - 60_000L,
            excludeLogId = excludeLogId
        )

        val matchedRedPacketTx = redPacketWindowTxs.firstOrNull { tx ->
            val existingLog = redPacketLogsByTxId[tx.id]
            if (deduplicator.hasConflictingOrderNo(tx, existingLog, finalDraft, sourcePackage)) {
                return@firstOrNull false
            }
            val existingWallet = detectRedPacketWallet(
                tx.merchant,
                existingLog?.sourcePackage.orEmpty(),
                tx.note,
                existingLog?.content.orEmpty(),
                accountsById[tx.accountId]?.name.orEmpty()
            )
            if (incomingWallet.isNotBlank() && existingWallet.isNotBlank() && incomingWallet != existingWallet) {
                return@firstOrNull false
            }
            if (existingLog != null && hasConflictingGroupRedPacketDetail(existingLog.content, rawText)) {
                return@firstOrNull false
            }
            if (hasOnlyTimeOfDayHint &&
                !isSameLocalTimeOfDayWithin(tx.timestamp, finalDraft.timestamp, HISTORICAL_DEDUP_WINDOW_MILLIS)
            ) {
                return@firstOrNull false
            }
            if (incomingSender.isNotBlank()) {
                val normIncoming = incomingSender.lowercase(Locale.ROOT)
                val existingSender = extractRedPacketSender(tx.note, existingLog?.content.orEmpty())
                if (existingSender.isNotBlank()) {
                    val normExisting = existingSender.lowercase(Locale.ROOT)
                    normExisting == normIncoming ||
                        normExisting.contains(normIncoming) ||
                        normIncoming.contains(normExisting)
                } else {
                    val existingMerchantNorm = normalizeMerchantForMatch(tx.merchant)
                    isRedPacketTransaction(tx, categoriesById, existingLog) && (
                        (existingMerchantNorm.isNotBlank() &&
                            !CaptureDeduplicator.isGenericPlatformMerchant(existingMerchantNorm) &&
                            (existingMerchantNorm == normIncoming ||
                                existingMerchantNorm.contains(normIncoming) ||
                                normIncoming.contains(existingMerchantNorm))) ||
                            tx.note.contains(incomingSender, ignoreCase = true)
                        )
                }
            } else {
                isRedPacketTransaction(tx, categoriesById, existingLog)
            }
        } ?: return null

        return HistoricalBillMatch(
            existingTx = matchedRedPacketTx,
            anchorTimestamp = matchedRedPacketTx.timestamp,
            logsByTxId = redPacketLogsByTxId,
            matchedByTimelessRedPacket = true
        )
    }

    private fun hasStandaloneTimeOfDayLine(rawText: String): Boolean {
        if (rawText.isBlank()) return false
        return rawText.lineSequence().any { line ->
            val trimmed = line.trim()
            if (trimmed.isEmpty()) return@any false
            val match = TIME_ONLY_LINE_REGEX.matchEntire(trimmed) ?: return@any false
            val hour = match.groupValues[1].toIntOrNull() ?: return@any false
            val minute = match.groupValues[2].toIntOrNull() ?: return@any false
            val second = match.groupValues[3].toIntOrNull() ?: 0
            hour in 0..23 && minute in 0..59 && second in 0..59
        }
    }

    private fun hasTodayTimeOfDayLine(rawText: String): Boolean {
        if (rawText.isBlank()) return false
        return rawText.lineSequence().any { line ->
            val trimmed = line.trim()
            if (trimmed.isEmpty()) return@any false
            val match = TODAY_TIME_LINE_REGEX.matchEntire(trimmed) ?: return@any false
            val hour = match.groupValues[1].toIntOrNull() ?: return@any false
            val minute = match.groupValues[2].toIntOrNull() ?: return@any false
            val second = match.groupValues[3].toIntOrNull() ?: 0
            hour in 0..23 && minute in 0..59 && second in 0..59
        }
    }

    private fun hasYesterdayTimeOfDayLine(rawText: String): Boolean {
        if (rawText.isBlank()) return false
        return rawText.lineSequence().any { line ->
            val trimmed = line.trim()
            if (trimmed.isEmpty()) return@any false
            val match = YESTERDAY_TIME_LINE_REGEX.matchEntire(trimmed) ?: return@any false
            val hour = match.groupValues[1].toIntOrNull() ?: return@any false
            val minute = match.groupValues[2].toIntOrNull() ?: return@any false
            val second = match.groupValues[3].toIntOrNull() ?: 0
            hour in 0..23 && minute in 0..59 && second in 0..59
        }
    }

    private fun isSameLocalTimeOfDayWithin(
        aMillis: Long,
        bMillis: Long,
        toleranceMillis: Long
    ): Boolean {
        val aSec = Instant.ofEpochMilli(aMillis).atZone(zoneId).toLocalTime().toSecondOfDay()
        val bSec = Instant.ofEpochMilli(bMillis).atZone(zoneId).toLocalTime().toSecondOfDay()
        val rawDiffSec = abs(aSec - bSec)
        val wrapDiffSec = minOf(rawDiffSec, 86_400 - rawDiffSec)
        return wrapDiffSec * 1_000L <= toleranceMillis
    }

    private suspend fun loadLogsByTxIdForCandidates(
        candidates: List<TransactionEntity>,
        sinceMillis: Long,
        excludeLogId: Long
    ): Map<Long, RawCaptureLogEntity> {
        val candidateIds = candidates.mapTo(HashSet()) { it.id }
        val result = LinkedHashMap<Long, RawCaptureLogEntity>()
        val recentLogs = rawCaptureLogDao.getSince(sinceMillis)
        for (log in recentLogs) {
            val linkedId = log.linkedTransactionId ?: continue
            if (log.id == excludeLogId || linkedId !in candidateIds) continue
            result.putIfAbsent(linkedId, log)
        }
        for (tx in candidates) {
            if (tx.id !in result) {
                val rawEventId = tx.rawEventId ?: continue
                if (rawEventId != excludeLogId) {
                    rawCaptureLogDao.getById(rawEventId)?.let { result[tx.id] = it }
                }
            }
        }
        return result
    }

    private fun isRedPacketTransaction(
        tx: TransactionEntity,
        categoriesById: Map<Long, CategoryEntity>,
        existingLog: RawCaptureLogEntity? = null
    ): Boolean {
        if (tx.merchant.contains("红包", ignoreCase = true)) return true
        if (tx.note.contains("红包", ignoreCase = true)) return true
        val categoryName = tx.categoryId?.let { categoriesById[it]?.name }.orEmpty()
        if (categoryName.contains("红包", ignoreCase = true)) return true
        return existingLog?.content?.contains("红包", ignoreCase = true) == true
    }

    private suspend fun maybeEnrichPaySuccessTx(
        existing: TransactionEntity,
        existingLog: RawCaptureLogEntity?,
        incomingDraft: ParsedBillDraft,
        incomingChannel: String,
        incomingSourcePackage: String,
        orderNo: String,
        accountsById: Map<Long, AccountEntity>,
        categoriesById: Map<Long, CategoryEntity>,
        allowRichEnrichment: Boolean,
        incomingDiscountMicros: Long = 0L
    ): Long {
        val mergedNoteBody = if (allowRichEnrichment) {
            deduplicator.mergeNotesForEnrichment(
                existingNote = existing.note,
                incomingAccountHint = incomingDraft.accountHint,
                incomingNote = incomingDraft.note
            )
        } else {
            existing.note
        }
        val updatedNote = appendOrderNoIfMissing(mergedNoteBody, orderNo)
        val existingAccName = accountsById[existing.accountId]?.name.orEmpty().trim()
        val incomingAccName = incomingDraft.accountId?.let { accountsById[it]?.name.orEmpty().trim() }.orEmpty()
        val existingHasCardHint = CARD_LAST4_NOTE_REGEX.containsMatchIn(existing.note)
        val newAccountId = if (allowRichEnrichment &&
            incomingDraft.accountId != null &&
            incomingDraft.accountId != existing.accountId &&
            (
                (incomingDraft.accountHint.isNotBlank() && !existing.note.contains(incomingDraft.accountHint)) ||
                    (!existingHasCardHint &&
                        existingAccName in GENERIC_WALLET_ACCOUNT_NAMES &&
                        incomingAccName.isNotBlank() &&
                        incomingAccName !in GENERIC_WALLET_ACCOUNT_NAMES)
                )
        ) {
            incomingDraft.accountId
        } else {
            existing.accountId
        }
        val targetAccCurrency = accountsById[newAccountId]?.currencyCode ?: existing.accountCurrency
        val newManualAccountAmount = if (allowRichEnrichment &&
            incomingDraft.manualAccountAmountMicros != null &&
            incomingDraft.manualAccountAmountMicros > 0L &&
            !targetAccCurrency.equals(existing.origCurrency, ignoreCase = true)
        ) {
            incomingDraft.manualAccountAmountMicros
        } else {
            null
        }
        val betterMerchant = chooseUnmaskedMerchant(existing.merchant, incomingDraft.merchant)
        val mergedTags = if (allowRichEnrichment) {
            deduplicator.mergeTagsForEnrichment(
                existingTags = existing.tags,
                incomingTags = incomingDraft.tags,
                existing = existing,
                existingLog = existingLog,
                incomingDraft = incomingDraft,
                incomingChannel = incomingChannel,
                incomingSourcePackage = incomingSourcePackage
            )
        } else {
            existing.tags
        }
        val finalCategoryId = if (allowRichEnrichment) {
            deduplicator.chooseBetterCategoryId(existing, existingLog, incomingDraft.categoryId, categoriesById)
        } else {
            existing.categoryId
        }
        val updatedDiscountMicros = if (
            existing.discountAmountMicros == 0L &&
            incomingDiscountMicros > 0L &&
            existing.type == TransactionType.EXPENSE
        ) {
            incomingDiscountMicros
        } else {
            existing.discountAmountMicros
        }
        val needsUpdate = updatedNote != existing.note ||
            newAccountId != existing.accountId ||
            newManualAccountAmount != null ||
            betterMerchant != existing.merchant ||
            mergedTags != existing.tags ||
            finalCategoryId != existing.categoryId ||
            updatedDiscountMicros != existing.discountAmountMicros
        if (!needsUpdate) return existing.id

        val req = RecordTransactionRequest(
            existingId = existing.id,
            type = existing.type,
            timestamp = minOf(existing.timestamp, incomingDraft.timestamp),
            origAmountMicros = existing.origAmountMicros,
            origCurrency = existing.origCurrency,
            accountId = newAccountId,
            manualAccountAmountMicros = newManualAccountAmount ?: if (
                existing.origCurrency != targetAccCurrency &&
                existing.accountCurrency == targetAccCurrency &&
                existing.accountAmountMicros > 0L
            ) {
                existing.accountAmountMicros
            } else {
                null
            },
            toAccountId = existing.toAccountId,
            manualToAmountMicros = existing.toAmountMicros,
            categoryId = finalCategoryId,
            merchant = betterMerchant,
            note = updatedNote,
            tags = mergedTags,
            reimburseStatus = existing.reimburseStatus,
            sourceType = existing.sourceType,
            rawEventId = existing.rawEventId,
            status = existing.status
        ).preserveDetailsOf(existing).copy(
            discountAmountMicros = updatedDiscountMicros
        )
        return ledgerService.saveTransaction(req).getOrNull()?.id ?: existing.id
    }

    private fun chooseUnmaskedMerchant(existingMerchant: String, incomingMerchant: String): String {
        val existingTrimmed = existingMerchant.trim()
        val incomingTrimmed = incomingMerchant.trim()
        if (existingTrimmed.isBlank() && incomingTrimmed.isNotBlank()) return incomingTrimmed
        if (incomingTrimmed.isBlank()) return existingTrimmed
        if ((CaptureDeduplicator.isGenericPlatformMerchant(existingTrimmed) || isBankIssuerShellMerchant(existingTrimmed)) &&
            !CaptureDeduplicator.isGenericPlatformMerchant(incomingTrimmed) &&
            !isBankIssuerShellMerchant(incomingTrimmed)
        ) {
            return incomingTrimmed
        }
        if (hasMaskedMerchantSuffix(existingTrimmed) && !hasMaskedMerchantSuffix(incomingTrimmed)) {
            val normExisting = normalizeMerchantForMatch(existingTrimmed)
            val normIncoming = normalizeMerchantForMatch(incomingTrimmed)
            if (normExisting.isNotBlank() &&
                (normExisting == normIncoming || normIncoming.contains(normExisting) || normExisting.contains(normIncoming))
            ) {
                return incomingTrimmed
            }
        }
        return existingTrimmed
    }

    private suspend fun applyHistoricalMerchantCategoryMemory(
        draft: ParsedBillDraft,
        categoriesById: Map<Long, CategoryEntity>,
        activeLedgerId: Long
    ): ParsedBillDraft {
        val currentCategoryName = draft.categoryId?.let { categoriesById[it]?.name?.trim() }
            ?: draft.categoryName.trim()
        val needsCategoryMemory = draft.categoryId == null ||
            currentCategoryName.isBlank() ||
            currentCategoryName in FALLBACK_CATEGORY_NAMES
        if (!needsCategoryMemory) return draft

        val normMerchant = normalizeMerchantForMatch(draft.merchant)
        if (normMerchant.length < 2 || isGenericMerchantForMemory(normMerchant)) {
            return draft
        }

        // “全部账本”下，新交易写入首个可用账本，商户记忆也限定在同一账本。
        val ledgers = ledgerService.observeLedgers().first()
        val ledgerId = ledgers.firstOrNull { it.id == activeLedgerId && !it.archived }?.id
            ?: ledgers.firstOrNull { !it.archived }?.id
            ?: ledgers.firstOrNull()?.id
            ?: activeLedgerId.takeIf { it > 0 } ?: 1L
        val incomingIsRedPacket = isRedPacketHintText(draft.merchant, draft.note, draft.categoryName)
        val recent = transactionDao.getRecentConfirmed(ledgerId, draft.timestamp, HISTORY_CATEGORY_SCAN_LIMIT)
            .asSequence()
            .mapNotNull { tx ->
                if (tx.type != draft.type) return@mapNotNull null
                val catId = tx.categoryId ?: return@mapNotNull null
                val cat = categoriesById[catId] ?: return@mapNotNull null
                val catName = cat.name.trim()
                if (cat.type != draft.type || catName in FALLBACK_CATEGORY_NAMES) return@mapNotNull null
                if (!incomingIsRedPacket && catName.contains("红包")) return@mapNotNull null
                if (normalizeMerchantForMatch(tx.merchant) != normMerchant) return@mapNotNull null
                cat
            }
            .take(5)
            .toList()
        // 只继承近期多数选择。商户有多种用途且票数相当时交给用户确认。
        val rememberedCategory = recent.groupingBy { it }.eachCount().entries
            .firstOrNull { it.value > recent.size / 2 }?.key
            ?: return draft

        return draft.copy(
            categoryId = rememberedCategory.id,
            categoryName = rememberedCategory.name
        )
    }

    private fun isGenericMerchantForMemory(normMerchant: String): Boolean {
        if (normMerchant in GENERIC_MERCHANT_MEMORY_EXCLUSIONS ||
            isBankIssuerShellMerchant(normMerchant) || CaptureDeduplicator.isGenericPlatformMerchant(normMerchant)
        ) return true
        return normMerchant.endsWith("平台商户") ||
            normMerchant.contains("信息技术有限公司") ||
            normMerchant.contains("网络有限公司") ||
            normMerchant.startsWith("商户_")
    }

    private fun resolveExternalAccount(
        accountNameOrHint: String?,
        origCurrency: String?,
        accounts: List<AccountEntity>,
        aliases: List<AccountAliasEntity>
    ): AccountEntity? {
        if (accounts.isEmpty()) return null
        val hint = accountNameOrHint?.trim().orEmpty()
        if (hint.isNotEmpty()) {
            // 1. 精确账户名匹配
            accounts.firstOrNull { it.name.equals(hint, ignoreCase = true) }?.let { return it }

            val activeIds = accounts.map { it.id }.toSet()
            val enabledAliases = aliases
                .filter { it.enabled && it.accountId in activeIds }
                .sortedWith(compareByDescending<AccountAliasEntity> { it.priority }.thenBy { it.id })

            // 2. 银行卡尾号 4 位提取与指纹匹配（优先级高于宽泛关键字）
            val cardLast4 = localRuleParser.extractAccountHint(hint).ifBlank {
                if (hint.length == 4 && hint.all { it.isDigit() }) hint else ""
            }
            if (cardLast4.isNotBlank()) {
                val last4Regex = Regex("(?<!\\d)${Regex.escape(cardLast4)}(?!\\d)")
                enabledAliases.firstOrNull { alias ->
                    alias.matchType.equals(AliasMatchType.CARD_LAST4, ignoreCase = true) &&
                        alias.pattern.trim().equals(cardLast4, ignoreCase = true)
                }?.let { alias ->
                    accounts.firstOrNull { it.id == alias.accountId }?.let { return it }
                }
                accounts.firstOrNull { last4Regex.containsMatchIn(it.name) }?.let { return it }
            }

            val isCreditHint = hint.contains("信用卡") || hint.contains("贷记卡")
            val isDebitHint = hint.contains("储蓄卡") || hint.contains("借记卡") || hint.contains("一卡通")

            // 3. 精确别名匹配（优先级高于模糊子串包含，避免默认高优先级的 "储蓄卡"/"信用卡" 截胡具体卡别名）
            enabledAliases.firstOrNull { alias ->
                val pattern = alias.pattern.trim()
                pattern.isNotEmpty() &&
                    (alias.matchType.equals(AliasMatchType.KEYWORD, ignoreCase = true) ||
                        alias.matchType.equals(AliasMatchType.PACKAGE, ignoreCase = true)) &&
                    pattern.equals(hint, ignoreCase = true)
            }?.let { alias ->
                accounts.firstOrNull { it.id == alias.accountId }?.let { return it }
            }

            // 4. 账户名包含提示词（按卡种倾向与名字长度择优）
            accounts
                .filter { acc ->
                    val accName = acc.name.trim()
                    accName.length >= 2 && accName.contains(hint, ignoreCase = true)
                }
                .sortedWith(
                    compareByDescending<AccountEntity> { acc ->
                        when {
                            isCreditHint && acc.groupType == AccountGroup.CREDIT -> 2
                            isDebitHint && acc.groupType == AccountGroup.DEBIT -> 2
                            !isCreditHint && !isDebitHint && acc.groupType != AccountGroup.CREDIT -> 1
                            else -> 0
                        }
                    }.thenByDescending { it.name.length }
                )
                .firstOrNull()
                ?.let { return it }

            // 5. 模糊/正则别名匹配（非泛化卡种词优先于默认 "储蓄卡"/"信用卡" 别名）
            matchBestExternalOrStrictAlias(
                hint = hint,
                cardLast4 = cardLast4,
                enabledAliases = enabledAliases
            )?.let { alias ->
                accounts.firstOrNull { it.id == alias.accountId }?.let { return it }
            }

            // 6. 提示词包含完整非泛化账户名（排除壳词及纯泛化卡种词）
            accounts
                .filter { acc ->
                    val accName = acc.name.trim()
                    accName.length >= 2 &&
                        hint.contains(accName, ignoreCase = true) &&
                        !isGenericShellAccountKeyword(accName, hint) &&
                        accName.lowercase(Locale.ROOT) !in GENERIC_CARD_GROUP_ALIAS_KEYWORDS
                }
                .sortedWith(
                    compareByDescending<AccountEntity> { acc ->
                        when {
                            isCreditHint && acc.groupType == AccountGroup.CREDIT -> 2
                            isDebitHint && acc.groupType == AccountGroup.DEBIT -> 2
                            !isCreditHint && !isDebitHint && acc.groupType != AccountGroup.CREDIT -> 1
                            else -> 0
                        }
                    }.thenByDescending { it.name.length }
                )
                .firstOrNull()
                ?.let { return it }

            // 7. 若提示词明确表明卡种但未命中具体卡名，按卡种组优先选择（银行信用卡排除白条/花呗等消费信贷）
            if (isCreditHint) {
                LocalRuleParser.pickBankFallbackAccount(accounts, preferCredit = true)?.let { return it }
            }
            if (isDebitHint) {
                LocalRuleParser.pickBankFallbackAccount(accounts, preferCredit = false)?.let { return it }
            }
        }

        if (!origCurrency.isNullOrBlank()) {
            accounts.firstOrNull { it.currencyCode.equals(origCurrency, ignoreCase = true) }?.let { return it }
        }
        return accounts.firstOrNull()
    }

    private fun matchBestExternalOrStrictAlias(
        hint: String,
        cardLast4: String,
        enabledAliases: List<AccountAliasEntity>
    ): AccountAliasEntity? {
        enabledAliases.firstOrNull { alias ->
            val pattern = alias.pattern.trim()
            pattern.isNotEmpty() &&
                (alias.matchType.equals(AliasMatchType.KEYWORD, ignoreCase = true) ||
                    alias.matchType.equals(AliasMatchType.PACKAGE, ignoreCase = true)) &&
                pattern.equals(hint, ignoreCase = true)
        }?.let { return it }

        return enabledAliases
            .filter { alias ->
                val pattern = alias.pattern.trim()
                if (pattern.isEmpty()) return@filter false
                when (alias.matchType.uppercase(Locale.ROOT)) {
                    AliasMatchType.REGEX -> runCatching {
                        Regex(pattern, RegexOption.IGNORE_CASE).containsMatchIn(hint)
                    }.getOrDefault(false)
                    AliasMatchType.CARD_LAST4 -> cardLast4.isNotBlank() && pattern.equals(cardLast4, ignoreCase = true)
                    AliasMatchType.KEYWORD -> hint.contains(pattern, ignoreCase = true) &&
                        !isGenericShellAccountKeyword(pattern, hint)
                    else -> false
                }
            }
            .sortedWith(
                compareByDescending<AccountAliasEntity> { alias ->
                    val norm = alias.pattern.trim().lowercase(Locale.ROOT)
                    if (alias.matchType.equals(AliasMatchType.KEYWORD, ignoreCase = true) &&
                        norm in GENERIC_CARD_GROUP_ALIAS_KEYWORDS
                    ) {
                        0
                    } else {
                        1
                    }
                }.thenByDescending { it.priority }
                    .thenByDescending { it.pattern.trim().length }
                    .thenBy { it.id }
            )
            .firstOrNull()
    }

    private fun draftToJson(
        draft: ParsedBillDraft,
        extraOrderNo: String = "",
        dedupFingerprint: String = "",
        pageKind: ScreenPageKind? = null
    ): String = buildJsonObject {
        put("type", draft.type)
        put("origAmountMicros", draft.origAmountMicros)
        put("origCurrency", draft.origCurrency)
        put("accountId", draft.accountId)
        put("accountHint", draft.accountHint)
        draft.toAccountId?.let {
            put("toAccountId", it)
        }
        if (draft.toAccountHint.isNotBlank()) {
            put("toAccountHint", draft.toAccountHint)
        }
        put("categoryId", draft.categoryId)
        put("categoryName", draft.categoryName)
        put("merchant", draft.merchant)
        put("note", draft.note)
        if (draft.tags.isNotBlank()) {
            put("tags", draft.tags)
        }
        put("timestamp", draft.timestamp)
        put("confidence", draft.confidence)
        put("parserUsed", draft.parserUsed)
        val effectiveOrderNo = draft.externalOrderNo.ifBlank { extraOrderNo }.trim()
        if (effectiveOrderNo.isNotBlank()) {
            put("externalOrderNo", effectiveOrderNo)
        }
        draft.manualAccountAmountMicros?.let {
            put("manualAccountAmountMicros", it)
        }
        if (dedupFingerprint.isNotBlank()) {
            put("dedupFingerprint", dedupFingerprint)
        }
        if (pageKind != null) {
            put("pageKind", pageKind.name)
        }
    }.toString()

    companion object {
        private const val ORDER_DEDUP_SCAN_LIMIT = 500
        private const val ORDER_DEDUP_TX_SCAN_LIMIT = 1000
        private const val ORDER_DEDUP_TX_MIN_LENGTH = 6
        private val ORDER_NO_TOKEN = Regex("[A-Za-z0-9_-]+")
        private const val ORDER_EXPLICIT_TIME_DEDUP_WINDOW_MILLIS = 1_800_000L
        private const val ORDER_TIMELESS_LOOKBACK_MILLIS = 30L * 86_400_000L
        private const val ORDER_TIMELESS_ENRICH_WINDOW_MILLIS = 86_400_000L
        private const val ORDER_HISTORICAL_REVIEW_THRESHOLD_MILLIS = 15 * 60_000L
        private const val SMS_CONTENT_DEDUP_SCAN_LIMIT = 200
        private const val SMS_CONTENT_DEDUP_MIN_LENGTH = 8
        private const val SMS_NOTIFICATION_CONTENT_DEDUP_WINDOW_MILLIS = 7L * 86_400_000L
        private const val SMS_BROADCAST_EXACT_DEDUP_WINDOW_MILLIS = 5_000L
        private const val HISTORY_CATEGORY_SCAN_LIMIT = 500
        private const val HISTORICAL_BILL_THRESHOLD_MILLIS = 120_000L
        private const val HISTORICAL_DEDUP_WINDOW_MILLIS = 180_000L
        private const val RED_PACKET_NAMED_LOOKBACK_MILLIS = 30L * 86_400_000L
        private const val RED_PACKET_TIME_ONLY_MAX_DELTA_MILLIS = 86_400_000L + 300_000L
        private const val PAY_SUCCESS_DEDUP_WINDOW_MILLIS = 120_000L
        private const val PAY_SUCCESS_DISCOUNT_CORRECTION_WINDOW_MILLIS = 30_000L

        private val SMS_BRACKET_PREFIX_REGEX = Regex("^\\[\\d+条\\]\\s*")
        private val EXTERNAL_TAG_SPLIT_REGEX = Regex("[,，;；|#\\s]+")

        private val FULL_DATETIME_REGEX = Regex(
            "(\\d{4})[-/.年](\\d{1,2})[-/.月](\\d{1,2})日?\\s*(\\d{1,2}):(\\d{2})(?::(\\d{2}))?"
        )
        private val MONTH_DAY_TIME_REGEX = Regex(
            "(?<!\\d)(\\d{1,2})[-/.月](\\d{1,2})日?\\s*(\\d{1,2}):(\\d{2})(?::(\\d{2}))?"
        )
        private val TIME_ONLY_LINE_REGEX = Regex(
            "^(?:(?:昨天|今天)\\s*)?(\\d{1,2}):(\\d{2})(?::(\\d{2}))?$"
        )
        private val TODAY_TIME_LINE_REGEX = Regex(
            "^今天\\s*(\\d{1,2}):(\\d{2})(?::(\\d{2}))?$"
        )
        private val YESTERDAY_TIME_LINE_REGEX = Regex(
            "^昨天\\s*(\\d{1,2}):(\\d{2})(?::(\\d{2}))?$"
        )

        private val FALLBACK_CATEGORY_NAMES = setOf("其他支出", "其他收入")

        private val GENERIC_WALLET_ACCOUNT_NAMES = setOf(
            "支付宝", "微信零钱", "微信", "微信支付"
        )

        private val CARD_LAST4_NOTE_REGEX = Regex("(?:尾号|末四位|[(（])\\s*\\d{4}")
        private val CARD_LAST4_EXTRACT_REGEX = Regex(
            "(?:尾号|末四位|ending\\s+in|(?:信用|储蓄|借记|贷记|银行)卡(?:尾号)?|(?:账户|账号)(?:尾号)?|银行)\\s*[(（]?\\s*(\\d{4})\\s*[)）]?(?!\\d|\\.|元|块|年)",
            RegexOption.IGNORE_CASE
        )

        private val GENERIC_MERCHANT_MEMORY_EXCLUSIONS = setOf(
            "微信支付", "微信红包", "微信转账", "支付宝", "支付宝红包", "qq红包", "qq钱包", "财付通", "银联", "云闪付",
            "网上消费", "银联消费", "快捷支付", "消费", "刷卡消费", "扫码付款", "二维码收款",
            "淘宝", "淘宝网", "淘宝闪购", "天猫", "京东", "京东商城", "拼多多", "美团", "美团外卖", "饿了么", "抖音", "抖音商城",
            "拼多多平台商户", "淘宝平台商户", "天猫平台商户", "京东平台商户", "美团平台商户",
            "北京三快在线", "三快在线", "上海拉扎斯", "拉扎斯", "合众易宝", "网银在线", "抖音支付",
            "公交卡", "交通卡", "小米钱包", "华为钱包", "荣耀钱包", "oppo钱包", "vivo钱包"
        )

        private val VALID_ALIAS_TYPES = setOf(
            AliasMatchType.PACKAGE,
            AliasMatchType.CARD_LAST4,
            AliasMatchType.KEYWORD,
            AliasMatchType.REGEX
        )

        private val GENERIC_TRANSFER_SHELL_KEYWORDS = setOf(
            "支付宝", "微信", "微信支付", "微信零钱", "云闪付", "银联", "银行", "钱包"
        )

        private val GENERIC_CARD_GROUP_ALIAS_KEYWORDS = setOf(
            "储蓄卡", "借记卡", "信用卡", "贷记卡"
        )

        fun defaultUnsupportedPermissionReport(): DevicePermissionReport = DevicePermissionReport(
            isRooted = false,
            hasLsposedHint = false,
            notificationListenerEnabled = false,
            smsPermissionGranted = false,
            overlayPermissionGranted = false,
            ignoringBatteryOptimizations = false,
            postNotificationGranted = false,
            manufacturer = "JVM",
            osDisplay = "JVM Test Environment",
            accessibilityServiceEnabled = false
        )
    }
}
