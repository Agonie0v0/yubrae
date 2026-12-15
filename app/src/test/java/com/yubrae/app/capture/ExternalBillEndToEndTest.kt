package com.yubrae.app.capture

import com.yubrae.app.core.contract.ParsedBillDraft
import com.yubrae.app.core.model.MoneyAmount
import com.yubrae.app.data.db.AccountAliasEntity
import com.yubrae.app.data.db.AccountEntity
import com.yubrae.app.data.db.AccountGroup
import com.yubrae.app.data.db.AliasMatchType
import com.yubrae.app.data.db.CaptureChannel
import com.yubrae.app.data.db.DefaultSeedData
import com.yubrae.app.data.db.ExchangeRateEntity
import com.yubrae.app.data.db.ParseStatus
import com.yubrae.app.data.db.TagTextCodec
import com.yubrae.app.data.db.TransactionStatus
import com.yubrae.app.data.db.TransactionType
import com.yubrae.app.data.network.ExchangeRateApi
import com.yubrae.app.data.prefs.AppSettings
import com.yubrae.app.data.repository.ExchangeRateRepositoryImpl
import com.yubrae.app.data.repository.LedgerRepositoryImpl
import com.yubrae.app.domain.FakeBudgetDao
import com.yubrae.app.domain.FakeExchangeRateDao
import com.yubrae.app.domain.FakeLedgerDao
import com.yubrae.app.domain.FakeRecurringRuleDao
import com.yubrae.app.domain.FakeTagDao
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/**
 * 外部兼容记账协议端到端串联集成测试：
 * 覆盖 ExternalBillProtocolParser (yubrae:// / autoaccounting:// / qianji:// / Broadcast)
 * -> ExternalBillReceiver / AutoAccountingSchemeActivity 安全与溯源接线逻辑
 * -> CaptureOrchestrator.handleExternalBillRecord
 * -> LedgerRepositoryImpl (含真实余额结算与 TagEntity 自动注册)。
 */
class ExternalBillEndToEndTest {

    private data class PromptInvocation(
        val transactionId: Long,
        val draft: ParsedBillDraft,
        val accountName: String,
        val sourceBadge: String
    )

    private val shanghaiZone: ZoneId = ZoneId.of("Asia/Shanghai")
    private val fixedNow: Long = 1_764_720_000_000L

    private lateinit var accountDao: FakeAccountDao
    private lateinit var aliasDao: FakeAccountAliasDao
    private lateinit var categoryDao: FakeCategoryDao
    private lateinit var ruleDao: FakeParseRuleDao
    private lateinit var transactionDao: FakeTransactionDao
    private lateinit var rawLogDao: FakeRawCaptureLogDao
    private lateinit var tagDao: FakeTagDao
    private lateinit var exchangeRateDao: FakeExchangeRateDao
    private lateinit var ledgerService: LedgerRepositoryImpl
    private lateinit var orchestrator: CaptureOrchestrator

    private var currentSettings = AppSettings(
        autoAccountingBridgeEnabled = true,
        floatingConfirmEnabled = true
    )
    private val promptInvocations = mutableListOf<PromptInvocation>()

    private var cmbDebitId: Long = 0L
    private var cmbCreditId: Long = 0L
    private var usdAccountId: Long = 0L

    @Before
    fun setup() = runTest {
        accountDao = FakeAccountDao()
        aliasDao = FakeAccountAliasDao()
        categoryDao = FakeCategoryDao()
        ruleDao = FakeParseRuleDao()
        transactionDao = FakeTransactionDao()
        rawLogDao = FakeRawCaptureLogDao()
        tagDao = FakeTagDao()
        exchangeRateDao = FakeExchangeRateDao()
        promptInvocations.clear()

        currentSettings = AppSettings(
            autoAccountingBridgeEnabled = true,
            floatingConfirmEnabled = true,
            baseCurrency = "CNY"
        )

        DefaultSeedData.ensureAccountsAndTransitCard(accountDao, aliasDao)
        DefaultSeedData.ensurePresetCategories(categoryDao)

        cmbDebitId = accountDao.insert(
            AccountEntity(
                name = "招商银行储蓄卡",
                groupType = AccountGroup.DEBIT,
                currencyCode = "CNY",
                balanceMicros = MoneyAmount.parseToMicros("10000.00")!!
            )
        )
        cmbCreditId = accountDao.insert(
            AccountEntity(
                name = "招商银行信用卡",
                groupType = AccountGroup.CREDIT,
                currencyCode = "CNY",
                balanceMicros = MoneyAmount.parseToMicros("-3000.00")!!
            )
        )
        usdAccountId = accountDao.insert(
            AccountEntity(
                name = "美元账户",
                groupType = AccountGroup.FOREIGN,
                currencyCode = "USD",
                balanceMicros = MoneyAmount.parseToMicros("500.00")!!
            )
        )
        aliasDao.insert(
            AccountAliasEntity(
                accountId = cmbDebitId,
                matchType = AliasMatchType.CARD_LAST4,
                pattern = "1234",
                priority = 60
            )
        )
        aliasDao.insert(
            AccountAliasEntity(
                accountId = cmbDebitId,
                matchType = AliasMatchType.KEYWORD,
                pattern = "招行储蓄卡",
                priority = 50
            )
        )
        aliasDao.insert(
            AccountAliasEntity(
                accountId = cmbCreditId,
                matchType = AliasMatchType.KEYWORD,
                pattern = "招行信用卡",
                priority = 50
            )
        )
        exchangeRateDao.upsert(
            ExchangeRateEntity(
                baseCurrency = "USD",
                targetCurrency = "CNY",
                rateMicros = 7_200_000L,
                date = "2026-12-03",
                source = "TEST"
            )
        )

        val rateProvider = ExchangeRateRepositoryImpl(
            exchangeRateDao = exchangeRateDao,
            exchangeRateApi = ExchangeRateApi(OkHttpClient()),
            currentDateProvider = { LocalDate.of(2026, 12, 3) },
            clockMillisProvider = { fixedNow }
        )
        ledgerService = LedgerRepositoryImpl(
            accountDao = accountDao,
            transactionDao = transactionDao,
            categoryDao = categoryDao,
            budgetDao = FakeBudgetDao(),
            recurringRuleDao = FakeRecurringRuleDao(),
            exchangeRateProvider = rateProvider,
            ledgerDao = FakeLedgerDao(),
            getSettings = { currentSettings },
            zoneId = shanghaiZone,
            clockMillisProvider = { fixedNow },
            tagDao = tagDao,
            accountAliasDao = aliasDao
        )

        orchestrator = CaptureOrchestrator(
            rawCaptureLogDao = rawLogDao,
            accountAliasDao = aliasDao,
            parseRuleDao = ruleDao,
            accountDao = accountDao,
            categoryDao = categoryDao,
            transactionDao = transactionDao,
            ledgerService = ledgerService,
            localRuleParser = LocalRuleParser(),
            llmBillParser = LlmBillParser(OkHttpClient()),
            deduplicator = CaptureDeduplicator(),
            settingsProvider = { currentSettings },
            richFloatingPromptLauncher = { txId, draft, accountName, _, _, sourceBadge, _ ->
                promptInvocations.add(
                    PromptInvocation(
                        transactionId = txId,
                        draft = draft,
                        accountName = accountName,
                        sourceBadge = sourceBadge
                    )
                )
            },
            zoneId = shanghaiZone
        )
    }

    @Test
    fun yubraeScheme_endToEnd_persistsUsdAliasShopItemTagsFeeDiscountAndAutoRegistersTags() = runTest {
        val rawUri = "yubrae://addbill?money=19.99&currency=%24&type=EXPENSE" +
            "&category=%E6%95%B0%E5%AD%97%E8%AE%A2%E9%98%85" +
            "&account=%E7%BE%8E%E5%85%83%E8%B4%A6%E6%88%B7" +
            "&merchant=OpenAI&shopItem=ChatGPT+Plus&remark=%E6%9C%88%E5%BA%A6%E4%BC%9A%E5%91%98" +
            "&tags=%23AI%2C%E6%B5%8B%E8%AF%95%E6%96%B0%E6%A0%87%E7%AD%BE" +
            "&orderNo=YUB-20261203-01&fee=0.50&discount=1.00&showPrompt=false"

        val params = ExternalBillProtocolParser.fromUriString(rawUri, nowMillis = fixedNow, zoneId = shanghaiZone)
        assertNotNull(params)
        requireNotNull(params)
        assertEquals("USD", params.currency)
        assertFalse(params.showFloatingPrompt)

        val effectivePrompt = ExternalBillProtocolParser.shouldRequireConfirmationPrompt(
            params = params,
            isFromBrowser = false
        )
        assertFalse(effectivePrompt)

        val result = orchestrator.handleExternalBillRecord(
            channel = CaptureChannel.AUTO_ACCOUNTING,
            sourcePackage = params.protocolSource,
            type = params.type,
            origAmountMicros = params.origAmountMicros,
            origCurrency = params.currency,
            accountNameOrHint = params.accountNameOrHint,
            categoryName = params.categoryName,
            merchant = params.merchant,
            note = params.note,
            timestamp = params.timestamp,
            showFloatingPrompt = effectivePrompt,
            tags = params.tags,
            shopItem = params.shopItem,
            toAccountNameOrHint = params.toAccountName,
            externalOrderNo = params.externalOrderNo,
            feeMicros = params.feeMicros,
            discountMicros = params.discountMicros,
            sourceBadge = params.protocolSource
        )

        assertEquals(ParseStatus.MATCHED_LOCAL, result.status)
        assertNotNull(result.transactionId)
        assertTrue(promptInvocations.isEmpty())

        val tx = transactionDao.getById(result.transactionId!!)!!
        assertEquals(TransactionStatus.CONFIRMED, tx.status)
        assertEquals(TransactionType.EXPENSE, tx.type)
        assertEquals("USD", tx.origCurrency)
        assertEquals(MoneyAmount.parseToMicros("19.99")!!, tx.origAmountMicros)
        assertEquals(usdAccountId, tx.accountId)
        assertEquals("数字服务", categoryDao.getById(tx.categoryId!!)!!.name)
        assertEquals("OpenAI", tx.merchant)
        assertEquals(MoneyAmount.parseToMicros("0.50")!!, tx.feeAmountMicros)
        assertEquals(MoneyAmount.parseToMicros("1.00")!!, tx.discountAmountMicros)
        assertTrue(tx.note.contains("ChatGPT Plus"))
        assertTrue(tx.note.contains("月度会员"))
        assertTrue(tx.note.contains("YUB-20261203-01"))

        val savedTags = TagTextCodec.parse(tx.tags)
        assertTrue(savedTags.contains("AI"))
        assertTrue(savedTags.contains("测试新标签"))
        assertTrue("USD 外币交易应自动附加跨境标签", savedTags.contains("跨境"))

        val registeredTagNames = tagDao.getAll().map { it.name }.toSet()
        assertTrue(registeredTagNames.containsAll(setOf("AI", "测试新标签", "跨境")))

        val toast = AutoAccountingSchemeActivity.buildSchemeResultToast(
            result = result,
            savedTxStatus = tx.status,
            pendingByFloatingPrompt = effectivePrompt
        )
        assertTrue(toast.startsWith("余白已自动入账"))
    }

    @Test
    fun autoAccountingScheme_endToEnd_mapsCategoryViaJsCategoryMapper_andAutoTagsPlatform() = runTest {
        val rawUri = "autoaccounting://bill?money=50.00&currency=RMB&type=Expend" +
            "&catename=%E8%AF%9D%E8%B4%B9%E7%BD%91%E8%B4%B9" +
            "&accountNameFrom=%E6%8B%9B%E5%95%86%E9%93%B6%E8%A1%8C(1234)" +
            "&shopName=%E6%8A%96%E9%9F%B3%E5%95%86%E5%9F%8E" +
            "&shopItem=%E4%B8%AD%E5%9B%BD%E7%A7%BB%E5%8A%A8%E8%AF%9D%E8%B4%B9%E7%9B%B4%E5%85%8550%E5%85%83" +
            "&remark=%E6%89%8B%E6%9C%BA%E5%85%85%E5%80%BC" +
            "&tags=%E5%88%9A%E9%9C%80%2C%E6%B5%8B%E8%AF%95%E8%AF%9D%E8%B4%B9%E6%A0%87%E7%AD%BE"

        val params = ExternalBillProtocolParser.fromUriString(rawUri, nowMillis = fixedNow, zoneId = shanghaiZone)
        assertNotNull(params)
        requireNotNull(params)
        assertEquals("CNY", params.currency)
        assertEquals("autoaccounting", params.protocolSource)

        val result = orchestrator.handleExternalBillRecord(
            channel = CaptureChannel.AUTO_ACCOUNTING,
            sourcePackage = params.protocolSource,
            type = params.type,
            origAmountMicros = params.origAmountMicros,
            origCurrency = params.currency,
            accountNameOrHint = params.accountNameOrHint,
            categoryName = params.categoryName,
            merchant = params.merchant,
            note = params.note,
            timestamp = params.timestamp,
            showFloatingPrompt = params.showFloatingPrompt,
            tags = params.tags,
            shopItem = params.shopItem,
            toAccountNameOrHint = params.toAccountName,
            externalOrderNo = params.externalOrderNo,
            feeMicros = params.feeMicros,
            discountMicros = params.discountMicros,
            sourceBadge = params.protocolSource
        )

        assertEquals(ParseStatus.MATCHED_LOCAL, result.status)
        assertEquals(1, promptInvocations.size)
        assertEquals("autoaccounting", promptInvocations.single().sourceBadge)

        val tx = transactionDao.getById(result.transactionId!!)!!
        assertEquals(TransactionStatus.PENDING, tx.status)
        assertEquals("CNY", tx.origCurrency)
        assertEquals(cmbDebitId, tx.accountId)

        val category = categoryDao.getAll().firstOrNull { it.id == tx.categoryId }
        assertNotNull(category)
        assertEquals("话费宽带", category!!.name)
        assertTrue(tx.note.contains("中国移动话费直充50元"))

        val savedTags = TagTextCodec.parse(tx.tags)
        assertTrue(savedTags.contains("刚需"))
        assertTrue(savedTags.contains("测试话费标签"))
        assertTrue("抖音商城应自动补充 抖音 标签", savedTags.contains("抖音"))

        val douyinTag = tagDao.getAll().firstOrNull { it.name == "抖音" }
        assertNotNull(douyinTag)
        assertEquals("渠道平台", douyinTag!!.groupName)
        val customTag = tagDao.getAll().firstOrNull { it.name == "测试话费标签" }
        assertNotNull(customTag)
        assertEquals("自定义", customTag!!.groupName)

        val toast = AutoAccountingSchemeActivity.buildSchemeResultToast(
            result = result,
            savedTxStatus = tx.status,
            pendingByFloatingPrompt = true
        )
        assertTrue(toast.startsWith("余白待确认入账"))
    }

    @Test
    fun qianjiPublicApi_type3TransferAndDedup_endToEnd_updatesBothAccountsAndFormatsDedupToast() = runTest {
        val rawUri = "qianji://publicapi/addbill?type=3&money=2500.00&currency=%E4%BA%BA%E6%B0%91%E5%B8%81" +
            "&accountname=%E6%8B%9B%E8%A1%8C%E5%82%A8%E8%93%84%E5%8D%A1" +
            "&accountname2=%E6%8B%9B%E8%A1%8C%E4%BF%A1%E7%94%A8%E5%8D%A1" +
            "&remark=12%E6%9C%88%E4%BF%A1%E7%94%A8%E5%8D%A1%E8%BF%98%E6%AC%BE" +
            "&tags=%E5%88%9A%E9%9C%80%2C%E6%B5%8B%E8%AF%95%E8%BF%98%E6%AC%BE%E6%A0%87%E7%AD%BE" +
            "&orderNo=QJ-REPAY-20261203&time=2026-12-03%2014%3A30%3A05"

        val params = ExternalBillProtocolParser.fromUriString(rawUri, nowMillis = fixedNow, zoneId = shanghaiZone)
        assertNotNull(params)
        requireNotNull(params)
        assertEquals(TransactionType.TRANSFER, params.type)
        assertEquals("CNY", params.currency)
        assertEquals("qianji", params.protocolSource)

        val first = orchestrator.handleExternalBillRecord(
            channel = CaptureChannel.AUTO_ACCOUNTING,
            sourcePackage = params.protocolSource,
            type = params.type,
            origAmountMicros = params.origAmountMicros,
            origCurrency = params.currency,
            accountNameOrHint = params.accountNameOrHint,
            categoryName = params.categoryName,
            merchant = params.merchant,
            note = params.note,
            timestamp = params.timestamp,
            showFloatingPrompt = params.showFloatingPrompt,
            tags = params.tags,
            shopItem = params.shopItem,
            toAccountNameOrHint = params.toAccountName,
            externalOrderNo = params.externalOrderNo,
            feeMicros = params.feeMicros,
            discountMicros = params.discountMicros,
            sourceBadge = params.protocolSource
        )
        assertEquals(ParseStatus.MATCHED_LOCAL, first.status)

        val tx = transactionDao.getById(first.transactionId!!)!!
        assertEquals(TransactionType.TRANSFER, tx.type)
        assertEquals(cmbDebitId, tx.accountId)
        assertEquals(cmbCreditId, tx.toAccountId)
        assertEquals(MoneyAmount.parseToMicros("7500.00")!!, accountDao.getById(cmbDebitId)!!.balanceMicros)
        assertEquals(MoneyAmount.parseToMicros("-500.00")!!, accountDao.getById(cmbCreditId)!!.balanceMicros)
        assertTrue(TagTextCodec.parse(tx.tags).containsAll(listOf("刚需", "测试还款标签")))
        assertTrue(tagDao.getAll().any { it.name == "测试还款标签" })

        // 同单号再次推送应命中 MERGED_DEDUP，不重复扣款且 Toast 文案准确区分
        val duplicate = orchestrator.handleExternalBillRecord(
            channel = CaptureChannel.AUTO_ACCOUNTING,
            sourcePackage = params.protocolSource,
            type = params.type,
            origAmountMicros = params.origAmountMicros,
            origCurrency = params.currency,
            accountNameOrHint = params.accountNameOrHint,
            categoryName = params.categoryName,
            merchant = params.merchant,
            note = params.note,
            timestamp = params.timestamp,
            showFloatingPrompt = params.showFloatingPrompt,
            tags = params.tags,
            shopItem = params.shopItem,
            toAccountNameOrHint = params.toAccountName,
            externalOrderNo = params.externalOrderNo,
            feeMicros = params.feeMicros,
            discountMicros = params.discountMicros,
            sourceBadge = params.protocolSource
        )
        assertEquals(ParseStatus.MERGED_DEDUP, duplicate.status)
        assertTrue(duplicate.mergedIntoExisting)
        assertEquals(1, transactionDao.getAll().size)

        val dedupToast = AutoAccountingSchemeActivity.buildSchemeResultToast(
            result = duplicate,
            savedTxStatus = null,
            pendingByFloatingPrompt = true
        )
        assertTrue(dedupToast.startsWith("余白已合并至已有账单"))
    }

    @Test
    fun broadcastProtocol_endToEnd_resolvesSourcePackageCleanly_andPersistsAllExtendedFields() = runTest {
        assertEquals(
            "broadcast",
            ExternalBillReceiver.resolveBroadcastSourcePackage(source = null, sourcePackage = "  ", fromApp = "")
        )
        assertEquals(
            "tasker",
            ExternalBillReceiver.resolveBroadcastSourcePackage(source = "tasker", sourcePackage = "com.other", fromApp = "macro")
        )
        assertEquals(
            "net.dinglisch.android.taskerm",
            ExternalBillReceiver.resolveBroadcastSourcePackage(source = null, sourcePackage = "net.dinglisch.android.taskerm", fromApp = "macro")
        )
        assertEquals(
            "macrodroid",
            ExternalBillReceiver.resolveBroadcastSourcePackage(source = null, sourcePackage = null, fromApp = "macrodroid")
        )

        val extras = mapOf<String, Any?>(
            "money" to "36.80",
            "currency" to "RMB",
            "type" to "EXPENSE",
            "catename" to "话费网费",
            "account" to "招行储蓄卡",
            "merchant" to "饿了么外卖",
            "shopItem" to "轻食鸡胸肉沙拉",
            "remark" to "工作日午餐",
            "tags" to "#午餐，刚需",
            "orderNo" to "BC-20261203-99",
            "fee" to "1.20",
            "discount" to "5.00"
        )
        val params = ExternalBillProtocolParser.fromMap(extras, nowMillis = fixedNow, zoneId = shanghaiZone)
        assertNotNull(params)
        requireNotNull(params)

        val sourcePkg = ExternalBillReceiver.resolveBroadcastSourcePackage(
            source = null,
            sourcePackage = "net.dinglisch.android.taskerm",
            fromApp = null
        )
        val result = orchestrator.handleExternalBillRecord(
            channel = CaptureChannel.AUTO_ACCOUNTING,
            sourcePackage = sourcePkg,
            type = params.type,
            origAmountMicros = params.origAmountMicros,
            origCurrency = params.currency,
            accountNameOrHint = params.accountNameOrHint,
            categoryName = params.categoryName,
            merchant = params.merchant,
            note = params.note,
            timestamp = params.timestamp,
            showFloatingPrompt = params.showFloatingPrompt,
            tags = params.tags,
            shopItem = params.shopItem,
            toAccountNameOrHint = params.toAccountName,
            externalOrderNo = params.externalOrderNo,
            feeMicros = params.feeMicros,
            discountMicros = params.discountMicros,
            sourceBadge = ExternalBillReceiver.SOURCE_BADGE_BROADCAST
        )

        assertEquals(ParseStatus.MATCHED_LOCAL, result.status)
        assertEquals(1, promptInvocations.size)
        assertEquals("外部广播", promptInvocations.single().sourceBadge)

        val log = rawLogDao.getAll().first { it.id == result.logId }
        assertEquals("net.dinglisch.android.taskerm", log.sourcePackage)

        val tx = transactionDao.getById(result.transactionId!!)!!
        assertEquals("CNY", tx.origCurrency)
        assertEquals(MoneyAmount.parseToMicros("1.20")!!, tx.feeAmountMicros)
        assertEquals(MoneyAmount.parseToMicros("5.00")!!, tx.discountAmountMicros)
        assertTrue(tx.note.contains("轻食鸡胸肉沙拉"))
        assertTrue(tx.note.contains("工作日午餐"))
        assertTrue(tx.note.contains("BC-20261203-99"))

        val category = categoryDao.getAll().firstOrNull { it.id == tx.categoryId }
        assertEquals("话费宽带", category?.name)

        val savedTags = TagTextCodec.parse(tx.tags)
        assertTrue(savedTags.containsAll(listOf("午餐", "刚需", "饿了么")))
        val eleTag = tagDao.getAll().firstOrNull { it.name == "饿了么" }
        assertNotNull(eleTag)
        assertEquals("渠道平台", eleTag!!.groupName)
    }

    @Test
    fun browsableWebLaunch_blocksSilentWriteEvenWhenShowPromptFalse() = runTest {
        val rawUri = "qianji://publicapi/addbill?money=999.00&currency=CNY" +
            "&remark=%E5%A4%96%E9%83%A8%E7%BD%91%E9%A1%B5%E9%93%BE%E6%8E%A5&showPrompt=false"

        val params = ExternalBillProtocolParser.fromUriString(rawUri, nowMillis = fixedNow, zoneId = shanghaiZone)
        assertNotNull(params)
        requireNotNull(params)
        assertFalse(params.showFloatingPrompt)

        assertTrue(
            ExternalBillProtocolParser.isBrowserOrExternalWebLaunch(
                hasBrowsableCategory = true,
                referrer = null,
                browserAppId = null
            )
        )
        assertTrue(
            ExternalBillProtocolParser.isBrowserOrExternalWebLaunch(
                hasBrowsableCategory = false,
                referrer = "https://untrusted.example/promo",
                browserAppId = null
            )
        )
        assertTrue(
            ExternalBillProtocolParser.isBrowserOrExternalWebLaunch(
                hasBrowsableCategory = false,
                referrer = null,
                browserAppId = "com.android.chrome"
            )
        )

        val effectivePrompt = ExternalBillProtocolParser.shouldRequireConfirmationPrompt(
            params = params,
            isFromBrowser = true
        )
        assertTrue("浏览器/BROWSABLE 拉起必须强制弹窗确认", effectivePrompt)

        val result = orchestrator.handleExternalBillRecord(
            channel = CaptureChannel.AUTO_ACCOUNTING,
            sourcePackage = params.protocolSource,
            type = params.type,
            origAmountMicros = params.origAmountMicros,
            origCurrency = params.currency,
            accountNameOrHint = params.accountNameOrHint,
            categoryName = params.categoryName,
            merchant = params.merchant,
            note = params.note,
            timestamp = params.timestamp,
            showFloatingPrompt = effectivePrompt,
            tags = params.tags,
            shopItem = params.shopItem,
            toAccountNameOrHint = params.toAccountName,
            externalOrderNo = params.externalOrderNo,
            feeMicros = params.feeMicros,
            discountMicros = params.discountMicros,
            sourceBadge = params.protocolSource
        )

        assertEquals(ParseStatus.MATCHED_LOCAL, result.status)
        assertEquals("必须弹出悬浮确认窗防止静默篡改账本", 1, promptInvocations.size)
        val tx = transactionDao.getById(result.transactionId!!)!!
        assertEquals(TransactionStatus.PENDING, tx.status)

        val toast = AutoAccountingSchemeActivity.buildSchemeResultToast(
            result = result,
            savedTxStatus = tx.status,
            pendingByFloatingPrompt = effectivePrompt
        )
        assertTrue(toast.startsWith("余白待确认入账"))
    }
}
