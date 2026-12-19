package com.yubrae.app.capture

import com.yubrae.app.capture.screen.ScreenBillParser
import com.yubrae.app.capture.screen.ScreenPageKind
import com.yubrae.app.capture.screen.ScreenSnapshot
import com.yubrae.app.core.contract.CaptureInput
import com.yubrae.app.core.contract.ParsedBillDraft
import com.yubrae.app.core.model.MoneyAmount
import com.yubrae.app.data.db.AccountAliasEntity
import com.yubrae.app.data.db.AccountEntity
import com.yubrae.app.data.db.AccountGroup
import com.yubrae.app.data.db.AliasMatchType
import com.yubrae.app.data.db.CaptureChannel
import com.yubrae.app.data.db.DefaultSeedData
import com.yubrae.app.data.db.ParseStatus
import com.yubrae.app.data.db.RawCaptureLogEntity
import com.yubrae.app.data.db.TagTextCodec
import com.yubrae.app.data.db.TransactionEntity
import com.yubrae.app.data.db.TransactionStatus
import com.yubrae.app.data.db.TransactionType
import com.yubrae.app.data.prefs.AppSettings
import com.yubrae.app.testutil.TestHttpServer
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.InetSocketAddress
import java.nio.charset.StandardCharsets

class CaptureDeduplicatorTest {

    private lateinit var accountDao: FakeAccountDao
    private lateinit var aliasDao: FakeAccountAliasDao
    private lateinit var categoryDao: FakeCategoryDao
    private lateinit var ruleDao: FakeParseRuleDao
    private lateinit var transactionDao: FakeTransactionDao
    private lateinit var rawLogDao: FakeRawCaptureLogDao
    private lateinit var ledgerService: FakeLedgerService

    private var promptTriggerCount = 0
    private var currentSettings = AppSettings(floatingConfirmEnabled = true)

    @Before
    fun setup() = runTest {
        accountDao = FakeAccountDao()
        aliasDao = FakeAccountAliasDao()
        categoryDao = FakeCategoryDao()
        ruleDao = FakeParseRuleDao()
        transactionDao = FakeTransactionDao()
        rawLogDao = FakeRawCaptureLogDao()
        ledgerService = FakeLedgerService(accountDao, transactionDao, categoryDao)
        promptTriggerCount = 0
        currentSettings = AppSettings(floatingConfirmEnabled = true)

        CaptureTestFixtures.seedFixtures(accountDao, aliasDao, categoryDao, ruleDao)
    }

    private fun buildOrchestrator(llmClient: OkHttpClient = OkHttpClient()): CaptureOrchestrator {
        return CaptureOrchestrator(
            rawCaptureLogDao = rawLogDao,
            accountAliasDao = aliasDao,
            parseRuleDao = ruleDao,
            accountDao = accountDao,
            categoryDao = categoryDao,
            transactionDao = transactionDao,
            ledgerService = ledgerService,
            localRuleParser = LocalRuleParser(),
            llmBillParser = LlmBillParser(llmClient),
            deduplicator = CaptureDeduplicator(),
            settingsProvider = { currentSettings },
            floatingPromptLauncher = { _, _, _, _ -> promptTriggerCount++ }
        )
    }

    @Test
    fun mergesWeChatNotificationThenBankSmsWithin60SecondsAndMovesBalanceToRealCard() = runTest {
        val orchestrator = buildOrchestrator()
        val baseTime = 1_700_000_000_000L

        // 1. 先捕获微信通知：有商户“星巴克”，无银行卡尾号
        val r1 = orchestrator.handleIncomingCapture(
            CaptureInput(
                channel = CaptureChannel.NOTIFICATION,
                sourcePackage = "com.tencent.mm",
                title = "微信支付",
                content = "微信支付：向星巴克付款32.00元",
                timestamp = baseTime
            )
        )
        assertEquals(ParseStatus.MATCHED_LOCAL, r1.status)
        assertFalse(r1.mergedIntoExisting)
        assertNotNull(r1.transactionId)
        assertEquals(1, promptTriggerCount)

        // 2. 12秒后收到银行扣款短信：有卡尾号 6688，无商户
        val r2 = orchestrator.handleIncomingCapture(
            CaptureInput(
                channel = CaptureChannel.SMS,
                sourcePackage = "95555",
                title = "短信 (95555)",
                content = "【招商银行】您尾号6688信用卡消费人民币32.00元",
                timestamp = baseTime + 12_000L
            )
        )
        assertEquals(ParseStatus.MERGED_DEDUP, r2.status)
        assertTrue(r2.mergedIntoExisting)
        assertEquals(r1.transactionId, r2.transactionId)
        // 去重合并不会重复弹出悬浮确认框
        assertEquals(1, promptTriggerCount)

        val allTxs = transactionDao.getAll()
        assertEquals(1, allTxs.size)
        val mergedTx = allTxs.first()
        val cmbCard = accountDao.getByName("招商信用卡6688")!!
        val wechatWallet = accountDao.getByName("微信零钱")!!

        assertEquals(cmbCard.id, mergedTx.accountId)
        assertEquals("星巴克", mergedTx.merchant)
        assertEquals("餐饮美食", categoryDao.getById(mergedTx.categoryId!!)!!.name)
        assertEquals(TransactionStatus.PENDING, mergedTx.status)
        // 原先扣在微信零钱的 32 元已被原子回滚，并正确记入招商信用卡 6688
        assertEquals(0L, wechatWallet.balanceMicros)
        assertEquals(-320_000L, cmbCard.balanceMicros)

        val logs = rawLogDao.getAll()
        assertEquals(2, logs.size)
        val dedupLog = logs.first { it.id == r2.logId }
        assertEquals(ParseStatus.MERGED_DEDUP, dedupLog.parseStatus)
        assertEquals(mergedTx.id, dedupLog.linkedTransactionId)
    }

    @Test
    fun mergesBankSmsFirstThenWeChatNotificationAndEnrichesMerchantAndCategory() = runTest {
        val orchestrator = buildOrchestrator()
        val baseTime = 1_700_100_000_000L

        val r1 = orchestrator.handleIncomingCapture(
            CaptureInput(
                channel = CaptureChannel.SMS,
                sourcePackage = "95555",
                title = "短信 (95555)",
                content = "【招商银行】您尾号6688信用卡消费人民币45.80元",
                timestamp = baseTime
            )
        )
        assertEquals(ParseStatus.MATCHED_LOCAL, r1.status)

        val r2 = orchestrator.handleIncomingCapture(
            CaptureInput(
                channel = CaptureChannel.NOTIFICATION,
                sourcePackage = "com.tencent.mm",
                title = "微信支付",
                content = "微信支付：向美团外卖付款45.80元",
                timestamp = baseTime + 8_000L
            )
        )
        assertEquals(ParseStatus.MERGED_DEDUP, r2.status)
        assertTrue(r2.mergedIntoExisting)
        assertEquals(r1.transactionId, r2.transactionId)

        val tx = transactionDao.getById(r1.transactionId!!)!!
        val cmbCard = accountDao.getByName("招商信用卡6688")!!
        assertEquals(cmbCard.id, tx.accountId)
        assertEquals("美团外卖", tx.merchant)
        assertEquals("餐饮美食", categoryDao.getById(tx.categoryId!!)!!.name)
    }

    @Test
    fun mergesForeignCurrencyNotificationWithCnyBankSettlementSmsAndReverseComputesRate() = runTest {
        val orchestrator = buildOrchestrator()
        val baseTime = 1_700_200_000_000L

        // 1. 先捕获海外消费通知 $15.00 USD（参考汇率约 ¥108.60）
        val r1 = orchestrator.handleIncomingCapture(
            CaptureInput(
                channel = CaptureChannel.NOTIFICATION,
                sourcePackage = "com.apple.wallet",
                title = "Apple Pay",
                content = "You spent $15.00 at OpenAI",
                timestamp = baseTime
            )
        )
        assertEquals(ParseStatus.MATCHED_LOCAL, r1.status)

        // 2. 15秒后收到国内发卡行人民币入账/扣款短信 ¥109.20（含汇损，尾号6688）
        val r2 = orchestrator.handleIncomingCapture(
            CaptureInput(
                channel = CaptureChannel.SMS,
                sourcePackage = "95555",
                title = "短信 (95555)",
                content = "【招商银行】您尾号6688信用卡消费人民币109.20元",
                timestamp = baseTime + 15_000L
            )
        )
        assertEquals(ParseStatus.MERGED_DEDUP, r2.status)
        assertTrue(r2.mergedIntoExisting)
        assertEquals(r1.transactionId, r2.transactionId)

        val mergedTx = transactionDao.getById(r1.transactionId!!)!!
        val cmbCard = accountDao.getByName("招商信用卡6688")!!
        assertEquals(cmbCard.id, mergedTx.accountId)
        assertEquals("USD", mergedTx.origCurrency)
        assertEquals(MoneyAmount.parseToMicros("15.00"), mergedTx.origAmountMicros)
        // 真实人民币扣款额 109.20 与反算成交汇率 7.28 精准写入
        assertEquals(MoneyAmount.parseToMicros("109.20"), mergedTx.accountAmountMicros)
        assertEquals(7_280_000L, mergedTx.rateToAccountMicros)
        assertEquals("OpenAI", mergedTx.merchant)
        assertEquals("数字订阅", categoryDao.getById(mergedTx.categoryId!!)!!.name)
        assertEquals(0L, accountDao.getByName("美元账户 (USD)")!!.balanceMicros)
        assertEquals(-MoneyAmount.parseToMicros("109.20")!!, cmbCard.balanceMicros)
    }

    @Test
    fun doesNotMergeOutside60SecondWindowOrDifferentMerchants() = runTest {
        val orchestrator = buildOrchestrator()
        val baseTime = 1_700_300_000_000L

        orchestrator.handleIncomingCapture(
            CaptureInput(
                channel = CaptureChannel.NOTIFICATION,
                sourcePackage = "com.tencent.mm",
                title = "微信支付",
                content = "微信支付：向星巴克付款32.00元",
                timestamp = baseTime
            )
        )

        // 1. 60 秒内但跨渠道且明确商户不同（星巴克 vs 瑞幸咖啡），不应误合并
        val diffMerchant = orchestrator.handleIncomingCapture(
            CaptureInput(
                channel = CaptureChannel.NOTIFICATION,
                sourcePackage = "com.eg.android.AlipayGphone",
                title = "支付宝",
                content = "你向瑞幸咖啡付款32.00元",
                timestamp = baseTime + 10_000L
            )
        )
        assertEquals(ParseStatus.MATCHED_LOCAL, diffMerchant.status)
        assertFalse(diffMerchant.mergedIntoExisting)

        // 2. 超出 60 秒窗口（+120s，距前两笔均超过 60s）不应合并
        val outsideWindow = orchestrator.handleIncomingCapture(
            CaptureInput(
                channel = CaptureChannel.SMS,
                sourcePackage = "95555",
                title = "短信 (95555)",
                content = "【招商银行】您尾号6688信用卡消费人民币32.00元",
                timestamp = baseTime + 120_000L
            )
        )
        assertEquals(ParseStatus.MATCHED_LOCAL, outsideWindow.status)
        assertFalse(outsideWindow.mergedIntoExisting)

        assertEquals(3, transactionDao.getAll().size)
    }

    @Test
    fun incompleteAiTransferKeepsLogAndLeavesBothBalancesAlone() = runTest {
        val server = TestHttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            val body = """
                {"choices":[{"message":{"role":"assistant","content":"{\"isTransaction\":true,\"type\":\"TRANSFER\",\"amount\":\"6.00\",\"toAccountName\":\"微信零钱\"}"}}]}
            """.trimIndent().toByteArray(StandardCharsets.UTF_8)
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        server.start()
        try {
            currentSettings = currentSettings.copy(
                llmEnabled = true, llmBaseUrl = "http://127.0.0.1:${server.address.port}/v1/", llmApiKey = "sk-demo"
            )
            val result = buildOrchestrator().handleIncomingCapture(
                CaptureInput(CaptureChannel.SHARE, "test", "操作完成", "账户调拨 6.00"), false
            )
            assertEquals(ParseStatus.FAILED, result.status)
            assertTrue(result.message.contains("转账账户"))
            assertEquals(ParseStatus.FAILED, rawLogDao.getAll().single().parseStatus)
            assertTrue(transactionDao.getAll().isEmpty())
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun testParseTextDoesNotPersistLogsAndLlmFallbackTriggersWhenLocalMisses() = runTest {
        val server = TestHttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            val body = """
                {
                  "choices": [{
                    "message": {
                      "role": "assistant",
                      "content": "```json\n{\"isTransaction\":true,\"type\":\"EXPENSE\",\"amount\":\"88.00\",\"currency\":\"CNY\",\"merchant\":\"盒马鲜生\",\"categoryName\":\"餐饮美食\",\"note\":\"生鲜采购\"}\n```"
                    }
                  }]
                }
            """.trimIndent().toByteArray(StandardCharsets.UTF_8)
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        server.start()

        try {
            currentSettings = AppSettings(
                floatingConfirmEnabled = false,
                llmEnabled = true,
                llmBaseUrl = "http://127.0.0.1:${server.address.port}/v1/",
                llmApiKey = "sk-demo"
            )
            val orchestrator = buildOrchestrator()

            // 1. testParseText 不写数据库日志与交易表
            val sandboxRes = orchestrator.testParseText(
                title = "微信支付",
                content = "微信支付：向星巴克付款32.00元",
                sourcePackage = "com.tencent.mm",
                allowLlm = false
            )
            assertTrue(sandboxRes.isSuccess)
            assertEquals("星巴克", sandboxRes.getOrNull()?.merchant)
            assertEquals(0, rawLogDao.getAll().size)
            assertEquals(0, transactionDao.getAll().size)

            // 2. 无明确本地规则与动词的非标准报文触发 AI 兜底
            val aiResult = orchestrator.handleIncomingCapture(
                CaptureInput(
                    channel = CaptureChannel.SHARE,
                    sourcePackage = "com.hema.app",
                    title = "订单完成",
                    content = "盒马门店自提订单总额 88.00 结算完成"
                ),
                showFloatingPrompt = false
            )
            assertEquals(ParseStatus.MATCHED_AI, aiResult.status)
            assertNotNull(aiResult.transactionId)
            assertEquals("盒马鲜生", transactionDao.getById(aiResult.transactionId!!)!!.merchant)
            assertEquals(TransactionStatus.CONFIRMED, transactionDao.getById(aiResult.transactionId!!)!!.status)

            // 3. 沉淀日志为账户指纹
            val cmbCard = accountDao.getByName("招商信用卡6688")!!
            val promoteRes = orchestrator.promoteLogToAliasOrRule(
                logId = aiResult.logId,
                accountId = cmbCard.id,
                matchPattern = "盒马",
                matchType = AliasMatchType.KEYWORD
            )
            assertTrue(promoteRes.isSuccess)
            assertTrue(aliasDao.getEnabled().any { it.accountId == cmbCard.id && it.pattern == "盒马" })
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun mergesWeChatPinduoduoShellNotificationWithOrderDetailWithin10MinutesEnrichingMerchantNoteCategoryAndTags() = runTest {
        // 先以旧泛化分类记录微信支付通知（拼多多平台商户 -> 日用购物）
        val orchestrator = buildOrchestrator()
        val baseTime = 1_700_500_000_000L

        val wechatResult = orchestrator.handleIncomingCapture(
            CaptureInput(
                channel = CaptureChannel.NOTIFICATION,
                sourcePackage = "com.tencent.mm",
                title = "微信支付",
                content = "微信支付：向拼多多平台商户付款99.00元",
                timestamp = baseTime
            )
        )
        assertEquals(ParseStatus.MATCHED_LOCAL, wechatResult.status)
        assertNotNull(wechatResult.transactionId)
        assertEquals(1, promptTriggerCount)

        val initialTx = transactionDao.getById(wechatResult.transactionId!!)!!
        assertEquals("拼多多平台商户", initialTx.merchant)
        assertEquals("日用购物", categoryDao.getById(initialTx.categoryId!!)!!.name)
        assertEquals(listOf("拼多多"), TagTextCodec.parse(initialTx.tags))

        // 补齐完整二级分类库（含 家居日用 / 网购百货 等），模拟 8 分钟后打开拼多多订单详情页
        DefaultSeedData.ensurePresetCategories(categoryDao)
        val screenParser = ScreenBillParser()
        val orderDetailSnapshot = ScreenSnapshot(
            packageName = "com.xunmeng.pinduoduo",
            className = "com.xunmeng.pinduoduo.activity.NewPageActivity",
            texts = listOf(
                "订单详情",
                "买家已付款",
                "南极人家纺旗舰店 >",
                "纯棉四件套全棉床上用品被套床单",
                "2.0m床-水墨灰 x1",
                "商品总价 ¥129.00",
                "百亿补贴 -¥30.00",
                "实付款 ¥99.00",
                "订单编号：241123-123456789012345"
            ),
            capturedAtMillis = baseTime + 480_000L
        )
        val outcome = screenParser.parse(
            snapshot = orderDetailSnapshot,
            aliases = aliasDao.getEnabled(),
            accounts = accountDao.getAll(),
            categories = categoryDao.getAll()
        )
        assertEquals(ScreenPageKind.ORDER_DETAIL, outcome.pageKind)

        val mergeResult = orchestrator.handleScreenCapture(orderDetailSnapshot, outcome)
        assertEquals(ParseStatus.MERGED_DEDUP, mergeResult.status)
        assertTrue(mergeResult.mergedIntoExisting)
        assertEquals(wechatResult.transactionId, mergeResult.transactionId)
        assertEquals(1, promptTriggerCount)
        assertEquals(1, transactionDao.getAll().size)

        val enrichedTx = transactionDao.getById(wechatResult.transactionId!!)!!
        assertEquals("南极人家纺旗舰店", enrichedTx.merchant)
        assertEquals("家居日用", categoryDao.getById(enrichedTx.categoryId!!)!!.name)
        assertTrue("Expected note to retain product details, got: ${enrichedTx.note}", enrichedTx.note.contains("纯棉四件套"))
        assertTrue("Expected note to retain order no, got: ${enrichedTx.note}", enrichedTx.note.contains("241123-123456789012345"))
        assertEquals(listOf("拼多多"), TagTextCodec.parse(enrichedTx.tags))

        // 超过 10 分钟窗口（+12 分钟）的另一笔同金额拼多多订单详情不应误融合到已有交易
        val outsideOrderSnapshot = orderDetailSnapshot.copy(
            texts = orderDetailSnapshot.texts.map {
                if (it.startsWith("订单编号")) "订单编号：241123-999999999999999" else it
            },
            capturedAtMillis = baseTime + 720_000L
        )
        val outsideOutcome = screenParser.parse(
            snapshot = outsideOrderSnapshot,
            aliases = aliasDao.getEnabled(),
            accounts = accountDao.getAll(),
            categories = categoryDao.getAll()
        )
        val outsideResult = orchestrator.handleScreenCapture(outsideOrderSnapshot, outsideOutcome)
        assertEquals(ParseStatus.MATCHED_LOCAL, outsideResult.status)
        assertFalse(outsideResult.mergedIntoExisting)
        assertEquals(2, transactionDao.getAll().size)

        // 当关闭订单详情识别开关时，CaptureOrchestrator 返回 IGNORED
        currentSettings = currentSettings.copy(accessibilityOrderDetailEnabled = false)
        val disabledResult = orchestrator.handleScreenCapture(outsideOrderSnapshot, outsideOutcome)
        assertEquals(ParseStatus.IGNORED, disabledResult.status)
        assertEquals(2, transactionDao.getAll().size)
    }

    @Test
    fun deduplicatesSamePackageWeChatPaySuccessAdRefreshAt17SecondsWithoutPollutingTagsOrCategory() = runTest {
        DefaultSeedData.ensurePresetCategories(categoryDao)
        val categoriesById = categoryDao.getAll().associateBy { it.id }
        val accountsById = accountDao.getAll().associateBy { it.id }
        val wechatWallet = accountDao.getByName("微信零钱")!!
        val threeMeals = categoryDao.findByNameAndType("三餐外食", TransactionType.EXPENSE)!!
        val onlineShopping = categoryDao.findByNameAndType("网购百货", TransactionType.EXPENSE)!!
        val deduplicator = CaptureDeduplicator()
        val baseTime = 1_732_500_000_370L

        val existingTx = TransactionEntity(
            id = 101L,
            type = TransactionType.EXPENSE,
            timestamp = baseTime,
            origAmountMicros = 5_500_000L,
            origCurrency = "CNY",
            accountId = wechatWallet.id,
            accountAmountMicros = 5_500_000L,
            accountCurrency = "CNY",
            categoryId = threeMeals.id,
            merchant = "逍遥优质胡辣汤（**华）",
            note = "零钱",
            tags = "早餐",
            sourceType = CaptureChannel.SCREEN,
            status = TransactionStatus.PENDING
        )
        val existingLog = RawCaptureLogEntity(
            id = 1L,
            channel = CaptureChannel.SCREEN,
            sourcePackage = "com.tencent.mm",
            title = "微信支付成功页",
            content = "支付成功\n逍遥优质胡辣汤（**华）\n¥5.50\n稍等一下...",
            capturedAt = baseTime,
            parseStatus = ParseStatus.MATCHED_LOCAL,
            parserUsed = "SCREEN_PAY_SUCCESS",
            linkedTransactionId = existingTx.id
        )

        val adRefreshDraft = ParsedBillDraft(
            type = TransactionType.EXPENSE,
            origAmountMicros = 5_500_000L,
            origCurrency = "CNY",
            accountId = wechatWallet.id,
            categoryId = onlineShopping.id,
            categoryName = onlineShopping.name,
            merchant = "逍遥优质胡辣汤（**华）",
            note = "摇一摇有优惠",
            timestamp = baseTime + 17_281L,
            parserUsed = "SCREEN_PAY_SUCCESS",
            tags = "淘宝,网购"
        )

        val match = deduplicator.findMatchAndMerge(
            incomingDraft = adRefreshDraft,
            incomingChannel = CaptureChannel.SCREEN,
            incomingSourcePackage = "com.tencent.mm",
            incomingRawText = "微信支付成功页\n支付成功\n逍遥优质胡辣汤（**华）\n¥5.50\n摇一摇有优惠\n淘宝闪购可叠加立减",
            recentTransactions = listOf(existingTx),
            recentLogsByTxId = mapOf(existingTx.id to existingLog),
            accountsById = accountsById,
            categoriesById = categoriesById,
            customWindowMillis = 120_000L
        )

        assertNotNull(match)
        assertEquals(existingTx.id, match!!.existingTransaction.id)
        assertEquals(threeMeals.id, match.mergedRequest.categoryId)
        assertEquals("早餐", match.mergedRequest.tags)
        assertEquals("零钱", match.mergedRequest.note)
    }

    @Test
    fun richerBillCanUpgradeAutomaticFallbackButPreservesCorrectedCategoryAndSavedDetails() = runTest {
        DefaultSeedData.ensurePresetCategories(categoryDao)
        val categories = categoryDao.getAll().associateBy { it.id }
        val other = categories.values.single { it.name == "其他支出" }
        val parent = categories.values.single { it.name == "交通出行" }
        val subway = categories.values.single { it.name == "地铁公交" }
        val wallet = accountDao.getByName("微信零钱")!!
        val tx = TransactionEntity(
            id = 21L, type = TransactionType.EXPENSE, timestamp = 1_796_000_000_000L,
            origAmountMicros = 100_000L, origCurrency = "CNY", accountId = wallet.id,
            accountAmountMicros = 100_000L, accountCurrency = "CNY", categoryId = other.id,
            merchant = "地铁", rawEventId = 9L, sourceType = CaptureChannel.NOTIFICATION,
            status = TransactionStatus.CONFIRMED, excludeFromBudget = true, excludeFromStats = true,
            attachmentPaths = "ticket.png", ledgerId = 12L, reimbursedTxId = 88L,
            feeAmountMicros = 2_000L, discountAmountMicros = 3_000L
        )
        val originalLog = RawCaptureLogEntity(
            id = 9L, channel = CaptureChannel.NOTIFICATION, sourcePackage = "com.tencent.mm",
            title = "支付成功", content = "地铁", parseStatus = ParseStatus.MATCHED_LOCAL,
            extractedJson = """{"categoryId":${other.id}}""", linkedTransactionId = tx.id
        )
        val incoming = ParsedBillDraft(
            type = tx.type, origAmountMicros = tx.origAmountMicros, origCurrency = tx.origCurrency,
            accountId = wallet.id, categoryId = subway.id, categoryName = subway.name,
            merchant = tx.merchant, timestamp = tx.timestamp + 12_000L, parserUsed = "SCREEN_BILL_DETAIL"
        )
        fun merge(existing: TransactionEntity) = requireNotNull(CaptureDeduplicator().findMatchAndMerge(
            incomingDraft = incoming, incomingChannel = CaptureChannel.SCREEN,
            incomingSourcePackage = "com.tencent.mm", incomingRawText = "地铁",
            recentTransactions = listOf(existing), recentLogsByTxId = mapOf(tx.id to originalLog),
            accountsById = mapOf(wallet.id to wallet), categoriesById = categories
        )).mergedRequest

        assertEquals(subway.id, merge(tx).categoryId)
        val corrected = merge(tx.copy(categoryId = parent.id))
        assertEquals(parent.id, corrected.categoryId)
        assertEquals(tx.ledgerId, corrected.ledgerId)
        assertTrue(corrected.excludeFromStats && corrected.excludeFromBudget)
        assertEquals(tx.attachmentPaths, corrected.attachmentPaths)
        assertEquals(tx.reimbursedTxId, corrected.reimbursedTxId)
        assertEquals(tx.discountAmountMicros, corrected.discountAmountMicros)
        assertEquals(tx.feeAmountMicros, corrected.feeAmountMicros)
    }

    @Test
    fun matchesMaskedAndUnmaskedMerchantNamesAndPreservesBranchParentheses() = runTest {
        assertEquals("逍遥优质胡辣汤", normalizeMerchantForMatch("逍遥优质胡辣汤（**华）"))
        assertEquals("逍遥优质胡辣汤", normalizeMerchantForMatch("逍遥优质胡辣汤(**华)"))
        assertEquals("星巴克（中山路店）", normalizeMerchantForMatch("星巴克（中山路店）"))

        DefaultSeedData.ensurePresetCategories(categoryDao)
        val categoriesById = categoryDao.getAll().associateBy { it.id }
        val accountsById = accountDao.getAll().associateBy { it.id }
        val wechatWallet = accountDao.getByName("微信零钱")!!
        val threeMeals = categoryDao.findByNameAndType("三餐外食", TransactionType.EXPENSE)!!
        val deduplicator = CaptureDeduplicator()
        val baseTime = 1_732_500_100_000L

        val maskedScreenTx = TransactionEntity(
            id = 201L,
            type = TransactionType.EXPENSE,
            timestamp = baseTime,
            origAmountMicros = 5_500_000L,
            origCurrency = "CNY",
            accountId = wechatWallet.id,
            accountAmountMicros = 5_500_000L,
            accountCurrency = "CNY",
            categoryId = threeMeals.id,
            merchant = "逍遥优质胡辣汤（**华）",
            note = "零钱",
            sourceType = CaptureChannel.SCREEN,
            status = TransactionStatus.PENDING
        )
        val screenLog = RawCaptureLogEntity(
            id = 11L,
            channel = CaptureChannel.SCREEN,
            sourcePackage = "com.tencent.mm",
            title = "微信支付成功页",
            content = "支付成功\n逍遥优质胡辣汤（**华）\n¥5.50",
            capturedAt = baseTime,
            parseStatus = ParseStatus.MATCHED_LOCAL,
            parserUsed = "SCREEN_PAY_SUCCESS",
            linkedTransactionId = maskedScreenTx.id
        )

        val unmaskedDraft = ParsedBillDraft(
            type = TransactionType.EXPENSE,
            origAmountMicros = 5_500_000L,
            origCurrency = "CNY",
            accountId = wechatWallet.id,
            categoryId = threeMeals.id,
            categoryName = threeMeals.name,
            merchant = "逍遥优质胡辣汤",
            note = "微信支付：向逍遥优质胡辣汤付款5.50元",
            timestamp = baseTime + 5_000L,
            parserUsed = "LOCAL_RULE"
        )

        val match = deduplicator.findMatchAndMerge(
            incomingDraft = unmaskedDraft,
            incomingChannel = CaptureChannel.NOTIFICATION,
            incomingSourcePackage = "com.tencent.mm",
            incomingRawText = "微信支付\n向逍遥优质胡辣汤付款5.50元",
            recentTransactions = listOf(maskedScreenTx),
            recentLogsByTxId = mapOf(maskedScreenTx.id to screenLog),
            accountsById = accountsById,
            categoriesById = categoriesById
        )

        assertNotNull(match)
        assertEquals(maskedScreenTx.id, match!!.existingTransaction.id)
        assertEquals("逍遥优质胡辣汤", match.mergedRequest.merchant)
    }

    @Test
    fun doesNotMergeTransactionsWithDifferentNonEmptyOrderNumbers() = runTest {
        DefaultSeedData.ensurePresetCategories(categoryDao)
        val categoriesById = categoryDao.getAll().associateBy { it.id }
        val accountsById = accountDao.getAll().associateBy { it.id }
        val wechatWallet = accountDao.getByName("微信零钱")!!
        val threeMeals = categoryDao.findByNameAndType("三餐外食", TransactionType.EXPENSE)!!
        val deduplicator = CaptureDeduplicator()
        val baseTime = 1_732_500_200_000L

        val txWithJsonOrder = TransactionEntity(
            id = 301L,
            type = TransactionType.EXPENSE,
            timestamp = baseTime,
            origAmountMicros = 5_500_000L,
            origCurrency = "CNY",
            accountId = wechatWallet.id,
            accountAmountMicros = 5_500_000L,
            accountCurrency = "CNY",
            categoryId = threeMeals.id,
            merchant = "逍遥优质胡辣汤",
            note = "零钱",
            sourceType = CaptureChannel.SCREEN,
            status = TransactionStatus.CONFIRMED
        )
        val logWithJsonOrder = RawCaptureLogEntity(
            id = 21L,
            channel = CaptureChannel.SCREEN,
            sourcePackage = "com.tencent.mm",
            title = "微信账单详情页",
            content = "账单详情\n逍遥优质胡辣汤\n-5.50",
            capturedAt = baseTime,
            parseStatus = ParseStatus.MATCHED_LOCAL,
            parserUsed = "SCREEN_BILL_DETAIL",
            extractedJson = """{"externalOrderNo":"42000011111111"}""",
            linkedTransactionId = txWithJsonOrder.id
        )

        val txWithNoteOrder = txWithJsonOrder.copy(
            id = 302L,
            note = "零钱 · 单号:42000033333333",
            sourceType = CaptureChannel.NOTIFICATION
        )

        val incomingDraft = ParsedBillDraft(
            type = TransactionType.EXPENSE,
            origAmountMicros = 5_500_000L,
            origCurrency = "CNY",
            accountId = wechatWallet.id,
            categoryId = threeMeals.id,
            categoryName = threeMeals.name,
            merchant = "逍遥优质胡辣汤",
            timestamp = baseTime + 10_000L,
            parserUsed = "SCREEN_PAY_SUCCESS",
            externalOrderNo = "42000022222222"
        )

        val matchFromJson = deduplicator.findMatchAndMerge(
            incomingDraft = incomingDraft,
            incomingChannel = CaptureChannel.SCREEN,
            incomingSourcePackage = "com.tencent.mm",
            incomingRawText = "支付成功\n逍遥优质胡辣汤\n¥5.50",
            recentTransactions = listOf(txWithJsonOrder),
            recentLogsByTxId = mapOf(txWithJsonOrder.id to logWithJsonOrder),
            accountsById = accountsById,
            categoriesById = categoriesById,
            customWindowMillis = 120_000L
        )
        assertNull(matchFromJson)

        val matchFromNote = deduplicator.findMatchAndMerge(
            incomingDraft = incomingDraft,
            incomingChannel = CaptureChannel.SCREEN,
            incomingSourcePackage = "com.tencent.mm",
            incomingRawText = "支付成功\n逍遥优质胡辣汤\n¥5.50",
            recentTransactions = listOf(txWithNoteOrder),
            recentLogsByTxId = emptyMap(),
            accountsById = accountsById,
            categoriesById = categoriesById,
            customWindowMillis = 120_000L
        )
        assertNull(matchFromNote)
    }

    @Test
    fun mergesSamePackageWeChatBillDetailUpgradeFromPendingTransferToConfirmedAndOfficialOrderNo() = runTest {
        DefaultSeedData.ensurePresetCategories(categoryDao)
        val categoriesById = categoryDao.getAll().associateBy { it.id }
        val accountsById = accountDao.getAll().associateBy { it.id }
        val wechatWallet = accountDao.getByName("微信零钱")!!
        val dailyShopping = categoryDao.findByNameAndType("日用购物", TransactionType.EXPENSE)!!
        val deduplicator = CaptureDeduplicator()
        val baseTime = 1_732_500_300_000L
        val amount16 = MoneyAmount.parseToMicros("16.00")!!

        val pendingTransferTx = TransactionEntity(
            id = 401L,
            type = TransactionType.EXPENSE,
            timestamp = baseTime,
            origAmountMicros = amount16,
            origCurrency = "CNY",
            accountId = wechatWallet.id,
            accountAmountMicros = amount16,
            accountCurrency = "CNY",
            categoryId = dailyShopping.id,
            merchant = "微信转账",
            note = "待对方确认收款",
            sourceType = CaptureChannel.SCREEN,
            status = TransactionStatus.PENDING
        )
        val pendingLog = RawCaptureLogEntity(
            id = 41L,
            channel = CaptureChannel.SCREEN,
            sourcePackage = "com.tencent.mm",
            title = "微信账单详情页",
            content = "待逸民超市（两江名居桶装水）确认收款\n¥16.00\n转账时间 2026年11月02日 19:40:27",
            capturedAt = baseTime + 5_000L,
            parseStatus = ParseStatus.MATCHED_LOCAL,
            parserUsed = "SCREEN_BILL_DETAIL",
            linkedTransactionId = pendingTransferTx.id
        )

        val confirmedOrderNo = "100005000120261102667788"
        val confirmedDraft = ParsedBillDraft(
            type = TransactionType.EXPENSE,
            origAmountMicros = amount16,
            origCurrency = "CNY",
            accountId = wechatWallet.id,
            categoryId = dailyShopping.id,
            categoryName = dailyShopping.name,
            merchant = "逸民超市（两江名居桶装水）",
            note = "对方已收款 · 单号:$confirmedOrderNo",
            timestamp = baseTime,
            parserUsed = "SCREEN_BILL_DETAIL",
            externalOrderNo = confirmedOrderNo
        )

        val match = deduplicator.findMatchAndMerge(
            incomingDraft = confirmedDraft,
            incomingChannel = CaptureChannel.SCREEN,
            incomingSourcePackage = "com.tencent.mm",
            incomingRawText = "微信账单详情页\n逸民超市（两江名居桶装水）已收款\n¥16.00\n转账单号 $confirmedOrderNo",
            recentTransactions = listOf(pendingTransferTx),
            recentLogsByTxId = mapOf(pendingTransferTx.id to pendingLog),
            accountsById = accountsById,
            categoriesById = categoriesById,
            customWindowMillis = 180_000L,
            allowPlatformShellMerge = true
        )

        assertNotNull(match)
        assertEquals(pendingTransferTx.id, match!!.existingTransaction.id)
        assertEquals("逸民超市（两江名居桶装水）", match.mergedRequest.merchant)
        assertTrue(match.mergedRequest.note.contains(confirmedOrderNo))
    }

    @Test
    fun supportsGenericP2pMerchantCompatibilityAndBlocksDistinctCommercialMerchantsOrRedPacketSenders() = runTest {
        DefaultSeedData.ensurePresetCategories(categoryDao)
        val categoriesById = categoryDao.getAll().associateBy { it.id }
        val accountsById = accountDao.getAll().associateBy { it.id }
        val wechatWallet = accountDao.getByName("微信零钱")!!
        val dailyShopping = categoryDao.findByNameAndType("日用购物", TransactionType.EXPENSE)!!
        val otherIncome = categoryDao.findByNameAndType("其他收入", TransactionType.INCOME)!!
        val deduplicator = CaptureDeduplicator()
        val baseTime = 1_732_500_400_000L
        val amount16 = MoneyAmount.parseToMicros("16.00")!!
        val amount888 = MoneyAmount.parseToMicros("8.88")!!

        // 1. 泛化商户（"" / "微信转账" / "转账" / "微信红包" / "红包"）与具体商户融合成功
        for (genericLabel in listOf("", "微信转账", "转账", "微信红包", "红包")) {
            val genericTx = TransactionEntity(
                id = 500L + genericLabel.length,
                type = TransactionType.EXPENSE,
                timestamp = baseTime,
                origAmountMicros = amount16,
                origCurrency = "CNY",
                accountId = wechatWallet.id,
                accountAmountMicros = amount16,
                accountCurrency = "CNY",
                categoryId = dailyShopping.id,
                merchant = genericLabel,
                sourceType = CaptureChannel.MANUAL,
                status = TransactionStatus.CONFIRMED
            )
            val detailDraft = ParsedBillDraft(
                type = TransactionType.EXPENSE,
                origAmountMicros = amount16,
                origCurrency = "CNY",
                accountId = wechatWallet.id,
                categoryId = dailyShopping.id,
                categoryName = dailyShopping.name,
                merchant = "逸民超市（两江名居桶装水）",
                timestamp = baseTime + 60_000L,
                parserUsed = "SCREEN_BILL_DETAIL"
            )
            val matched = deduplicator.findMatchAndMerge(
                incomingDraft = detailDraft,
                incomingChannel = CaptureChannel.SCREEN,
                incomingSourcePackage = "com.tencent.mm",
                incomingRawText = "微信账单详情页\n逸民超市（两江名居桶装水）已收款\n¥16.00",
                recentTransactions = listOf(genericTx),
                accountsById = accountsById,
                categoriesById = categoriesById,
                customWindowMillis = 180_000L,
                allowPlatformShellMerge = true
            )
            assertNotNull("Expected generic label '$genericLabel' to merge", matched)
            assertEquals("逸民超市（两江名居桶装水）", matched!!.mergedRequest.merchant)
        }

        // 2. 3 分钟内同金额但不同真实商业商户（星巴克 vs 瑞幸咖啡）绝不误合并
        val starbucksTx = TransactionEntity(
            id = 520L,
            type = TransactionType.EXPENSE,
            timestamp = baseTime,
            origAmountMicros = amount16,
            origCurrency = "CNY",
            accountId = wechatWallet.id,
            accountAmountMicros = amount16,
            accountCurrency = "CNY",
            categoryId = dailyShopping.id,
            merchant = "星巴克",
            sourceType = CaptureChannel.SCREEN,
            status = TransactionStatus.CONFIRMED
        )
        val starbucksLog = RawCaptureLogEntity(
            id = 52L,
            channel = CaptureChannel.SCREEN,
            sourcePackage = "com.tencent.mm",
            title = "微信账单详情页",
            content = "账单详情\n星巴克\n-16.00",
            capturedAt = baseTime,
            parseStatus = ParseStatus.MATCHED_LOCAL,
            parserUsed = "SCREEN_BILL_DETAIL",
            linkedTransactionId = starbucksTx.id
        )
        val luckinDraft = ParsedBillDraft(
            type = TransactionType.EXPENSE,
            origAmountMicros = amount16,
            origCurrency = "CNY",
            accountId = wechatWallet.id,
            categoryId = dailyShopping.id,
            categoryName = dailyShopping.name,
            merchant = "瑞幸咖啡",
            timestamp = baseTime + 45_000L,
            parserUsed = "SCREEN_BILL_DETAIL"
        )
        assertNull(
            deduplicator.findMatchAndMerge(
                incomingDraft = luckinDraft,
                incomingChannel = CaptureChannel.SCREEN,
                incomingSourcePackage = "com.tencent.mm",
                incomingRawText = "微信账单详情页\n瑞幸咖啡\n-16.00",
                recentTransactions = listOf(starbucksTx),
                recentLogsByTxId = mapOf(starbucksTx.id to starbucksLog),
                accountsById = accountsById,
                categoriesById = categoriesById,
                customWindowMillis = 180_000L,
                allowPlatformShellMerge = true
            )
        )

        // 3. 3 分钟内同金额微信红包：不同发送者（张三 vs 李四）绝不误合并，同发送者正常合并
        val zhangSanRedPacketTx = TransactionEntity(
            id = 530L,
            type = TransactionType.INCOME,
            timestamp = baseTime,
            origAmountMicros = amount888,
            origCurrency = "CNY",
            accountId = wechatWallet.id,
            accountAmountMicros = amount888,
            accountCurrency = "CNY",
            categoryId = otherIncome.id,
            merchant = "微信红包",
            note = "来自张三的红包",
            sourceType = CaptureChannel.SCREEN,
            status = TransactionStatus.CONFIRMED
        )
        val zhangSanLog = RawCaptureLogEntity(
            id = 53L,
            channel = CaptureChannel.SCREEN,
            sourcePackage = "com.tencent.mm",
            title = "微信账单详情页",
            content = "张三的红包\n8.88元\n已存入零钱",
            capturedAt = baseTime,
            parseStatus = ParseStatus.MATCHED_LOCAL,
            parserUsed = "SCREEN_BILL_DETAIL",
            linkedTransactionId = zhangSanRedPacketTx.id
        )
        val liSiDraft = ParsedBillDraft(
            type = TransactionType.INCOME,
            origAmountMicros = amount888,
            origCurrency = "CNY",
            accountId = wechatWallet.id,
            categoryId = otherIncome.id,
            categoryName = "微信红包",
            merchant = "微信红包",
            note = "来自李四的红包",
            timestamp = baseTime + 30_000L,
            parserUsed = "SCREEN_BILL_DETAIL"
        )
        assertNull(
            deduplicator.findMatchAndMerge(
                incomingDraft = liSiDraft,
                incomingChannel = CaptureChannel.SCREEN,
                incomingSourcePackage = "com.tencent.mm",
                incomingRawText = "微信账单详情页\n李四的红包\n8.88元\n已存入零钱",
                recentTransactions = listOf(zhangSanRedPacketTx),
                recentLogsByTxId = mapOf(zhangSanRedPacketTx.id to zhangSanLog),
                accountsById = accountsById,
                categoriesById = categoriesById,
                customWindowMillis = 180_000L,
                allowPlatformShellMerge = true
            )
        )

        val sameZhangSanDraft = liSiDraft.copy(note = "来自张三的红包")
        val sameSenderMatch = deduplicator.findMatchAndMerge(
            incomingDraft = sameZhangSanDraft,
            incomingChannel = CaptureChannel.SCREEN,
            incomingSourcePackage = "com.tencent.mm",
            incomingRawText = "微信账单详情页\n张三的红包\n8.88元\n已存入零钱，可直接消费",
            recentTransactions = listOf(zhangSanRedPacketTx),
            recentLogsByTxId = mapOf(zhangSanRedPacketTx.id to zhangSanLog),
            accountsById = accountsById,
            categoriesById = categoriesById,
            customWindowMillis = 180_000L,
            allowPlatformShellMerge = true
        )
        assertNotNull(sameSenderMatch)
        assertEquals(zhangSanRedPacketTx.id, sameSenderMatch!!.existingTransaction.id)
    }

    @Test
    fun detectsConflictingGroupRedPacketDetailAcrossLayoutsAndAllowsSamePacketScrollOrProgressUpgrade() {
        val baseSameLayout = """
            红包记录
            不只是面筋（满15免费配送）的拼手气红包
            恭喜发财，大吉大利
            0.01
            元
            已存入零钱，可直接消费
            回复表情到聊天
            70个红包，6秒被抢光
            永远快乐
            0.07元
            16:02
            手气最佳
            路人甲
            0.02元
            16:02
            我
            0.01元
        """.trimIndent()

        // 1. 同一群红包轻微滑动，末尾多出一行 16:02 -> 不冲突 (false)
        val scrolledSameLayout = "$baseSameLayout\n16:02"
        assertFalse(hasConflictingGroupRedPacketDetail(baseSameLayout, scrolledSameLayout))

        // 2. 兼容 (昵称, 时间, 金额[, 手气最佳]) 排版，且与 (昵称, 金额, 时间[, 手气最佳]) 同红包一致 -> 不冲突 (false)
        val timeBeforeAmountSamePacket = """
            微信账单详情页
            红包记录
            不只是面筋（满15免费配送）的拼手气红包
            恭喜发财，大吉大利
            0.01
            元
            已存入零钱，可直接消费
            70个红包，6秒被抢光
            永远快乐
            16:02
            0.07元
            手气最佳
            路人甲
            16:02
            0.02元
            我
            16:02
            0.01元
        """.trimIndent()
        assertFalse(hasConflictingGroupRedPacketDetail(baseSameLayout, timeBeforeAmountSamePacket))

        // 3. 领取中 vs 已抢光 -> 允许同红包状态演进融合 (false)
        val inProgressPacket = """
            红包记录
            不只是面筋（满15免费配送）的拼手气红包
            恭喜发财，大吉大利
            0.01元
            已存入零钱，可直接消费
            已领取 65/70个
            路人甲
            0.02元
            16:02
        """.trimIndent()
        assertFalse(hasConflictingGroupRedPacketDetail(inProgressPacket, baseSameLayout))
        assertFalse(hasConflictingGroupRedPacketDetail(baseSameLayout, inProgressPacket))

        // 4. 不同「秒被抢光」摘要 -> 冲突 (true)
        val diffDurationPacket = """
            红包记录
            不只是面筋（满15免费配送）的拼手气红包
            恭喜发财，大吉大利
            0.01元
            已存入零钱，可直接消费
            70个红包，9秒被抢光
            永远快乐
            0.07元
            16:02
            手气最佳
            我
            0.01元
            16:02
        """.trimIndent()
        assertTrue(hasConflictingGroupRedPacketDetail(diffDurationPacket, baseSameLayout))

        // 5. 相同「秒被抢光」但不同「手气最佳」（同时验证 (昵称, 时间, 金额) 排版）-> 冲突 (true)
        val diffBestLuckTimeBeforeAmount = """
            红包记录
            不只是面筋（满15免费配送）的拼手气红包
            恭喜发财，大吉大利
            0.01元
            已存入零钱，可直接消费
            70个红包，6秒被抢光
            幸运星
            16:02
            0.09元
            手气最佳
            路人甲
            16:02
            0.02元
        """.trimIndent()
        assertTrue(hasConflictingGroupRedPacketDetail(diffBestLuckTimeBeforeAmount, baseSameLayout))

        // 6. 相同「秒被抢光」且无手气最佳徽章，但各自 >=2 名领取人且列表无交集 -> 冲突 (true)
        val noBadgePacketA = """
            红包记录
            不只是面筋（满15免费配送）的拼手气红包
            0.01元
            已存入零钱，可直接消费
            70个红包，6秒被抢光
            张三
            0.05元
            16:02
            李四
            0.03元
            16:02
        """.trimIndent()
        val noBadgePacketB = """
            红包记录
            不只是面筋（满15免费配送）的拼手气红包
            0.01元
            已存入零钱，可直接消费
            70个红包，6秒被抢光
            王五
            16:02
            0.06元
            赵六
            16:02
            0.01元
        """.trimIndent()
        assertTrue(hasConflictingGroupRedPacketDetail(noBadgePacketA, noBadgePacketB))

        // 7. 无边界锚点时不误抓顶部本人实得金额作为领取人列表 -> 不判冲突 (false)
        val noBoundaryA = """
            不只是面筋的拼手气红包
            0.01元
            70个红包，6秒被抢光
        """.trimIndent().replace("70个红包，6秒被抢光", "详情")
        val noBoundaryB = """
            另一人
            0.05元
            详情
        """.trimIndent()
        assertFalse(hasConflictingGroupRedPacketDetail(noBoundaryA, noBoundaryB))
    }

    @Test
    fun doesNotMergeSmallGroupRedPacketsWithOneCentDifferenceWithinTwoMinutes() = runTest {
        DefaultSeedData.ensurePresetCategories(categoryDao)
        val categoriesById = categoryDao.getAll().associateBy { it.id }
        val accountsById = accountDao.getAll().associateBy { it.id }
        val wechatWallet = accountDao.getByName("微信零钱")!!
        val wechatRedPacketCat = categoryDao.findByNameAndType("收到红包", TransactionType.INCOME)!!
        val deduplicator = CaptureDeduplicator()
        val baseTime = 1_732_600_000_000L
        val amount002 = MoneyAmount.parseToMicros("0.02")!!
        val amount001 = MoneyAmount.parseToMicros("0.01")!!

        val firstTx = TransactionEntity(
            id = 601L,
            type = TransactionType.INCOME,
            timestamp = baseTime,
            origAmountMicros = amount002,
            origCurrency = "CNY",
            accountId = wechatWallet.id,
            accountAmountMicros = amount002,
            accountCurrency = "CNY",
            categoryId = wechatRedPacketCat.id,
            merchant = "微信红包",
            note = "来自不只是面筋（满15免费配送）的红包",
            sourceType = CaptureChannel.SCREEN,
            status = TransactionStatus.CONFIRMED
        )
        val firstLog = RawCaptureLogEntity(
            id = 601L,
            channel = CaptureChannel.SCREEN,
            sourcePackage = "com.tencent.mm",
            title = "微信账单详情页",
            content = "不只是面筋（满15免费配送）的拼手气红包\n0.02元\n已存入零钱，可直接消费\n已领取 35/70个\n张三\n0.02元\n16:01",
            capturedAt = baseTime,
            parseStatus = ParseStatus.MATCHED_LOCAL,
            parserUsed = "SCREEN_BILL_DETAIL",
            linkedTransactionId = firstTx.id
        )

        val secondDraft = ParsedBillDraft(
            type = TransactionType.INCOME,
            origAmountMicros = amount001,
            origCurrency = "CNY",
            accountId = wechatWallet.id,
            categoryId = wechatRedPacketCat.id,
            categoryName = "微信红包",
            merchant = "微信红包",
            note = "来自不只是面筋（满15免费配送）的红包",
            timestamp = baseTime + 30_000L,
            parserUsed = "SCREEN_BILL_DETAIL"
        )

        val match = deduplicator.findMatchAndMerge(
            incomingDraft = secondDraft,
            incomingChannel = CaptureChannel.SCREEN,
            incomingSourcePackage = "com.tencent.mm",
            incomingRawText = "微信账单详情页\n不只是面筋（满15免费配送）的拼手气红包\n0.01元\n已存入零钱，可直接消费\n已领取 40/70个\n我\n0.01元\n16:02",
            recentTransactions = listOf(firstTx),
            recentLogsByTxId = mapOf(firstTx.id to firstLog),
            accountsById = accountsById,
            categoriesById = categoriesById,
            customWindowMillis = 120_000L,
            allowPlatformShellMerge = true
        )

        assertNull(match)
    }

    @Test
    fun mergesBankIssuerFallbackWithConcreteAndPlatformMerchantsAndUpgradesMerchant() = runTest {
        assertTrue(isBankIssuerShellMerchant("招商银行"))
        assertTrue(isBankIssuerShellMerchant("浦发银行"))
        assertTrue(isBankIssuerShellMerchant("中国工商银行信用卡中心"))
        assertTrue(isBankIssuerShellMerchant("招行信用卡"))
        assertFalse(isBankIssuerShellMerchant("星巴克"))
        assertFalse(isBankIssuerShellMerchant("OpenAI"))
        assertFalse(isBankIssuerShellMerchant("美团外卖"))

        val orchestrator = buildOrchestrator()
        val baseTime = 1_733_000_000_000L
        val cmbCard = accountDao.getByName("招商信用卡6688")!!

        // 1. 银行外币短信（商户仅签名“招商银行”）先到，Apple Pay（商户“OpenAI”）后到 -> 合并并升级为 OpenAI
        val bankFirst = orchestrator.handleIncomingCapture(
            CaptureInput(
                channel = CaptureChannel.SMS,
                sourcePackage = "95555",
                title = "短信 (95555)",
                content = "【招商银行】您尾号6688信用卡消费USD 15.00",
                timestamp = baseTime
            )
        )
        assertEquals(ParseStatus.MATCHED_LOCAL, bankFirst.status)

        val openAiSecond = orchestrator.handleIncomingCapture(
            CaptureInput(
                channel = CaptureChannel.NOTIFICATION,
                sourcePackage = "com.apple.wallet",
                title = "Apple Pay",
                content = "You spent $15.00 at OpenAI",
                timestamp = baseTime + 10_000L
            )
        )
        assertEquals(ParseStatus.MERGED_DEDUP, openAiSecond.status)
        assertEquals(bankFirst.transactionId, openAiSecond.transactionId)
        val mergedOpenAiTx = transactionDao.getById(bankFirst.transactionId!!)!!
        assertEquals("OpenAI", mergedOpenAiTx.merchant)
        assertEquals(cmbCard.id, mergedOpenAiTx.accountId)

        // 2. 微信支付（商户“美团外卖”）先到，银行短信（“招商银行”）后到 -> 合并并保留“美团外卖”
        val wechatFirst = orchestrator.handleIncomingCapture(
            CaptureInput(
                channel = CaptureChannel.NOTIFICATION,
                sourcePackage = "com.tencent.mm",
                title = "微信支付",
                content = "微信支付：向美团外卖付款45.80元",
                timestamp = baseTime + 120_000L
            )
        )
        assertEquals(ParseStatus.MATCHED_LOCAL, wechatFirst.status)

        val bankSecond = orchestrator.handleIncomingCapture(
            CaptureInput(
                channel = CaptureChannel.SMS,
                sourcePackage = "95555",
                title = "短信 (95555)",
                content = "【招商银行】您尾号6688信用卡消费人民币45.80元",
                timestamp = baseTime + 128_000L
            )
        )
        assertEquals(ParseStatus.MERGED_DEDUP, bankSecond.status)
        assertEquals(wechatFirst.transactionId, bankSecond.transactionId)
        val mergedMeituanTx = transactionDao.getById(wechatFirst.transactionId!!)!!
        assertEquals("美团外卖", mergedMeituanTx.merchant)
        assertEquals(cmbCard.id, mergedMeituanTx.accountId)
    }

    @Test
    fun doesNotMergeDifferentBankIssuersWithSameAmountWithin60Seconds() = runTest {
        ruleDao.clearAll()
        DefaultSeedData.ensurePresetParseRules(ruleDao)
        val spdb1277Id = accountDao.insert(
            AccountEntity(name = "浦发信用卡1277", groupType = AccountGroup.CREDIT, currencyCode = "CNY")
        )
        aliasDao.insert(
            AccountAliasEntity(accountId = spdb1277Id, matchType = AliasMatchType.CARD_LAST4, pattern = "1277", priority = 60)
        )

        val orchestrator = buildOrchestrator()
        val baseTime = 1_733_010_000_000L

        val cmbRes = orchestrator.handleIncomingCapture(
            CaptureInput(
                channel = CaptureChannel.SMS,
                sourcePackage = "95555",
                title = "短信 (95555)",
                content = "【招商银行】您尾号6688信用卡消费人民币66.00元",
                timestamp = baseTime
            )
        )
        val spdbRes = orchestrator.handleIncomingCapture(
            CaptureInput(
                channel = CaptureChannel.SMS,
                sourcePackage = "95528",
                title = "短信 (95528)",
                content = "信用卡1277于12月2日消费人民币66.00元【浦发银行】",
                timestamp = baseTime + 10_000L
            )
        )

        assertEquals(ParseStatus.MATCHED_LOCAL, cmbRes.status)
        assertEquals(ParseStatus.MATCHED_LOCAL, spdbRes.status)
        assertFalse(spdbRes.mergedIntoExisting)

        val cmbCard = accountDao.getByName("招商信用卡6688")!!
        val txs = transactionDao.getAll()
        assertEquals(2, txs.size)
        assertEquals(setOf(cmbCard.id, spdb1277Id), txs.map { it.accountId }.toSet())
        assertTrue("Bank SMS without explicit payee should leave merchant blank: ${txs.map { it.merchant }}", txs.all { it.merchant.isEmpty() })
    }

    @Test
    fun upgradesWalletAccountToCreditCard1277WhenSmsUsesCreditCardLast4Prefix() = runTest {
        ruleDao.clearAll()
        DefaultSeedData.ensurePresetParseRules(ruleDao)
        val spdb1277Id = accountDao.insert(
            AccountEntity(name = "浦发信用卡1277", groupType = AccountGroup.CREDIT, currencyCode = "CNY")
        )
        aliasDao.insert(
            AccountAliasEntity(accountId = spdb1277Id, matchType = AliasMatchType.CARD_LAST4, pattern = "1277", priority = 60)
        )

        val orchestrator = buildOrchestrator()
        val baseTime = 1_733_020_000_000L

        // 1. 微信零钱先入账，8s 后收到“信用卡1277”短信 -> 升级账户至浦发信用卡1277，回滚微信零钱余额
        val r1 = orchestrator.handleIncomingCapture(
            CaptureInput(
                channel = CaptureChannel.NOTIFICATION,
                sourcePackage = "com.tencent.mm",
                title = "微信支付",
                content = "微信支付：向星巴克付款32.00元",
                timestamp = baseTime
            )
        )
        val r2 = orchestrator.handleIncomingCapture(
            CaptureInput(
                channel = CaptureChannel.SMS,
                sourcePackage = "95528",
                title = "短信 (95528)",
                content = "信用卡1277于12月2日2:11消费人民币32.00元【浦发银行】",
                timestamp = baseTime + 8_000L
            )
        )
        assertEquals(ParseStatus.MATCHED_LOCAL, r1.status)
        assertEquals(ParseStatus.MERGED_DEDUP, r2.status)
        assertEquals(r1.transactionId, r2.transactionId)

        val tx1 = transactionDao.getById(r1.transactionId!!)!!
        assertEquals(spdb1277Id, tx1.accountId)
        assertEquals("星巴克", tx1.merchant)
        assertEquals(0L, accountDao.getByName("微信零钱")!!.balanceMicros)
        assertEquals(-MoneyAmount.parseToMicros("32.00")!!, accountDao.getById(spdb1277Id)!!.balanceMicros)

        // 2. “信用卡1277”短信先入账，8s 后收到微信通知 -> CARD_HINT_REGEX 识别信用卡1277并锁定真实卡账户，同时升级商户为瑞幸咖啡
        val r3 = orchestrator.handleIncomingCapture(
            CaptureInput(
                channel = CaptureChannel.SMS,
                sourcePackage = "95528",
                title = "短信 (95528)",
                content = "信用卡1277于12月2日2:15消费人民币48.00元【浦发银行】",
                timestamp = baseTime + 120_000L
            )
        )
        val r4 = orchestrator.handleIncomingCapture(
            CaptureInput(
                channel = CaptureChannel.NOTIFICATION,
                sourcePackage = "com.tencent.mm",
                title = "微信支付",
                content = "微信支付：向瑞幸咖啡付款48.00元",
                timestamp = baseTime + 128_000L
            )
        )
        assertEquals(ParseStatus.MATCHED_LOCAL, r3.status)
        assertEquals(ParseStatus.MERGED_DEDUP, r4.status)
        assertEquals(r3.transactionId, r4.transactionId)

        val tx2 = transactionDao.getById(r3.transactionId!!)!!
        assertEquals(spdb1277Id, tx2.accountId)
        assertEquals("瑞幸咖啡", tx2.merchant)
        assertEquals(0L, accountDao.getByName("微信零钱")!!.balanceMicros)
        assertEquals(-MoneyAmount.parseToMicros("80.00")!!, accountDao.getById(spdb1277Id)!!.balanceMicros)
    }

    @Test
    fun preservesCleanShoppingNoteAgainstSmsAndScreenBoilerplateWhileKeepingP2pUpgradeContract() = runTest {
        DefaultSeedData.ensurePresetCategories(categoryDao)
        val categoriesById = categoryDao.getAll().associateBy { it.id }
        val accountsById = accountDao.getAll().associateBy { it.id }
        val wechatWallet = accountDao.getByName("微信零钱")!!
        val cmbCard = accountDao.getByName("招商信用卡6688")!!
        val dailyShopping = categoryDao.findByNameAndType("日用购物", TransactionType.EXPENSE)!!
        val deduplicator = CaptureDeduplicator()
        val baseTime = 1_733_050_000_000L
        val amount911 = MoneyAmount.parseToMicros("9.11")!!
        val amount4990 = MoneyAmount.parseToMicros("49.90")!!

        // 1. 干净购物商品备注在先，银行短信（含短链、免责声明、可用余额、您尾号）在后 -> 保留干净备注并仅干净补全尾号，绝不拼接短信网址/模板
        val cleanShoppingTx = TransactionEntity(
            id = 701L,
            type = TransactionType.EXPENSE,
            timestamp = baseTime,
            origAmountMicros = amount911,
            origCurrency = "CNY",
            accountId = wechatWallet.id,
            accountAmountMicros = amount911,
            accountCurrency = "CNY",
            categoryId = dailyShopping.id,
            merchant = "京东自营数码旗舰店",
            note = "绿联Type-C数据线 1米 x1",
            tags = "京东",
            sourceType = CaptureChannel.SCREEN,
            status = TransactionStatus.CONFIRMED
        )
        val cleanShoppingLog = RawCaptureLogEntity(
            id = 701L,
            channel = CaptureChannel.SCREEN,
            sourcePackage = "com.jingdong.app.mall",
            title = "京东支付成功页",
            content = "支付成功\n京东自营数码旗舰店\n绿联Type-C数据线 1米 x1\n¥9.11",
            capturedAt = baseTime,
            parseStatus = ParseStatus.MATCHED_LOCAL,
            parserUsed = "SCREEN_CHECKOUT_CONFIRMED",
            linkedTransactionId = cleanShoppingTx.id
        )
        val bankSmsDraft = ParsedBillDraft(
            type = TransactionType.EXPENSE,
            origAmountMicros = amount911,
            origCurrency = "CNY",
            accountId = cmbCard.id,
            accountHint = "6688",
            categoryId = dailyShopping.id,
            categoryName = dailyShopping.name,
            merchant = "招商银行",
            note = "【招商银行】您尾号6688信用卡消费人民币9.11元,记账金额以账单显示为准，可用余额8888.00元，详情 https://cmb.cn/A/DcU7Q",
            timestamp = baseTime + 10_000L,
            parserUsed = "LOCAL_RULE"
        )
        val smsAfterShopping = deduplicator.findMatchAndMerge(
            incomingDraft = bankSmsDraft,
            incomingChannel = CaptureChannel.SMS,
            incomingSourcePackage = "95555",
            incomingRawText = bankSmsDraft.note,
            recentTransactions = listOf(cleanShoppingTx),
            recentLogsByTxId = mapOf(cleanShoppingTx.id to cleanShoppingLog),
            accountsById = accountsById,
            categoriesById = categoriesById
        )!!
        assertEquals("绿联Type-C数据线 1米 x1 | 尾号6688", smsAfterShopping.mergedRequest.note)
        assertFalse(smsAfterShopping.mergedRequest.note.contains("https://"))
        assertFalse(smsAfterShopping.mergedRequest.note.contains("记账金额以账单显示为准"))
        assertFalse(smsAfterShopping.mergedRequest.note.contains("可用余额"))

        // 2. 银行短信先到（含短链/交易提醒/您尾号），干净购物备注后到 -> 干净备注替换短信模板并提取补全尾号
        val smsFirstTx = TransactionEntity(
            id = 702L,
            type = TransactionType.EXPENSE,
            timestamp = baseTime + 120_000L,
            origAmountMicros = amount4990,
            origCurrency = "CNY",
            accountId = cmbCard.id,
            accountAmountMicros = amount4990,
            accountCurrency = "CNY",
            categoryId = dailyShopping.id,
            merchant = "招商银行",
            note = "动账提醒：您尾号6688信用卡消费人民币49.90元，点击查看详情 https://cmb.cn/x9",
            sourceType = CaptureChannel.SMS,
            status = TransactionStatus.CONFIRMED
        )
        val smsFirstLog = RawCaptureLogEntity(
            id = 702L,
            channel = CaptureChannel.SMS,
            sourcePackage = "95555",
            title = "短信 (95555)",
            content = smsFirstTx.note,
            capturedAt = baseTime + 120_000L,
            parseStatus = ParseStatus.MATCHED_LOCAL,
            parserUsed = "LOCAL_RULE",
            linkedTransactionId = smsFirstTx.id
        )
        val cleanShoppingSecondDraft = ParsedBillDraft(
            type = TransactionType.EXPENSE,
            origAmountMicros = amount4990,
            origCurrency = "CNY",
            accountId = wechatWallet.id,
            categoryId = dailyShopping.id,
            categoryName = dailyShopping.name,
            merchant = "苹果官方旗舰店",
            note = "AirPods 保护壳 · 京东自营",
            timestamp = baseTime + 135_000L,
            parserUsed = "SCREEN_ORDER_DETAIL",
            tags = "京东"
        )
        val shoppingAfterSms = deduplicator.findMatchAndMerge(
            incomingDraft = cleanShoppingSecondDraft,
            incomingChannel = CaptureChannel.SCREEN,
            incomingSourcePackage = "com.jingdong.app.mall",
            incomingRawText = "订单详情\n苹果官方旗舰店\nAirPods 保护壳\n实付款 ¥49.90",
            recentTransactions = listOf(smsFirstTx),
            recentLogsByTxId = mapOf(smsFirstTx.id to smsFirstLog),
            accountsById = accountsById,
            categoriesById = categoriesById,
            allowPlatformShellMerge = true
        )!!
        assertEquals("AirPods 保护壳 · 京东自营 | 尾号6688", shoppingAfterSms.mergedRequest.note)
        assertFalse(shoppingAfterSms.mergedRequest.note.contains("https://"))
        assertFalse(shoppingAfterSms.mergedRequest.note.contains("动账提醒"))
        assertFalse(shoppingAfterSms.mergedRequest.note.contains("点击查看详情"))

        // 3. 干净购物备注（已含卡尾号）与泛化收银台促销垃圾合并 -> 不拼接促销语且不重复追加尾号
        val cleanWithCardTx = cleanShoppingTx.copy(
            id = 703L,
            note = "罗技 MX Master 3S 鼠标 · 招商银行信用卡(6688)"
        )
        val promoBoilerplateDraft = ParsedBillDraft(
            type = TransactionType.EXPENSE,
            origAmountMicros = amount911,
            origCurrency = "CNY",
            accountId = cmbCard.id,
            accountHint = "6688",
            categoryId = dailyShopping.id,
            categoryName = dailyShopping.name,
            merchant = "京东",
            note = "点击领百元券、以旧换新、立即领取 · 在线支付 · 支付成功",
            timestamp = baseTime + 5_000L,
            parserUsed = "SCREEN_PAY_SUCCESS"
        )
        val promoFilteredMerge = deduplicator.findMatchAndMerge(
            incomingDraft = promoBoilerplateDraft,
            incomingChannel = CaptureChannel.SCREEN,
            incomingSourcePackage = "com.eg.android.AlipayGphone",
            incomingRawText = promoBoilerplateDraft.note,
            recentTransactions = listOf(cleanWithCardTx),
            recentLogsByTxId = mapOf(cleanWithCardTx.id to cleanShoppingLog.copy(linkedTransactionId = cleanWithCardTx.id)),
            accountsById = accountsById,
            categoriesById = categoriesById
        )!!
        assertEquals("罗技 MX Master 3S 鼠标 · 招商银行信用卡(6688)", promoFilteredMerge.mergedRequest.note)

        // 4. 保留 P2P 转账备注升级契约（待对方确认收款 -> 对方已收款 · 单号:...）
        val p2pTx = TransactionEntity(
            id = 704L,
            type = TransactionType.EXPENSE,
            timestamp = baseTime + 240_000L,
            origAmountMicros = amount4990,
            origCurrency = "CNY",
            accountId = wechatWallet.id,
            accountAmountMicros = amount4990,
            accountCurrency = "CNY",
            categoryId = dailyShopping.id,
            merchant = "微信转账",
            note = "待对方确认收款",
            sourceType = CaptureChannel.SCREEN,
            status = TransactionStatus.PENDING
        )
        val p2pPendingLog = RawCaptureLogEntity(
            id = 704L,
            channel = CaptureChannel.SCREEN,
            sourcePackage = "com.tencent.mm",
            title = "微信账单详情页",
            content = "待逸民超市确认收款\n¥49.90",
            capturedAt = baseTime + 240_000L,
            parseStatus = ParseStatus.MATCHED_LOCAL,
            parserUsed = "SCREEN_BILL_DETAIL",
            linkedTransactionId = p2pTx.id
        )
        val p2pOrderNo = "100005000120261202112233"
        val p2pConfirmedDraft = ParsedBillDraft(
            type = TransactionType.EXPENSE,
            origAmountMicros = amount4990,
            origCurrency = "CNY",
            accountId = wechatWallet.id,
            categoryId = dailyShopping.id,
            categoryName = dailyShopping.name,
            merchant = "逸民超市",
            note = "对方已收款 · 单号:$p2pOrderNo",
            timestamp = baseTime + 240_000L,
            parserUsed = "SCREEN_BILL_DETAIL",
            externalOrderNo = p2pOrderNo
        )
        val p2pMerged = deduplicator.findMatchAndMerge(
            incomingDraft = p2pConfirmedDraft,
            incomingChannel = CaptureChannel.SCREEN,
            incomingSourcePackage = "com.tencent.mm",
            incomingRawText = "微信账单详情页\n逸民超市已收款\n¥49.90\n转账单号 $p2pOrderNo",
            recentTransactions = listOf(p2pTx),
            recentLogsByTxId = mapOf(p2pTx.id to p2pPendingLog),
            accountsById = accountsById,
            categoriesById = categoriesById,
            customWindowMillis = 180_000L,
            allowPlatformShellMerge = true
        )!!
        assertTrue(p2pMerged.mergedRequest.note.contains("待对方确认收款"))
        assertTrue(p2pMerged.mergedRequest.note.contains("对方已收款"))
        assertTrue(p2pMerged.mergedRequest.note.contains("单号:$p2pOrderNo"))
    }

    @Test
    fun enforcesExclusiveShoppingPlatformTagWithAuthorityPriorityAndPreservesNonPlatformTags() = runTest {
        DefaultSeedData.ensurePresetCategories(categoryDao)
        val categoriesById = categoryDao.getAll().associateBy { it.id }
        val accountsById = accountDao.getAll().associateBy { it.id }
        val wechatWallet = accountDao.getByName("微信零钱")!!
        val cmbCard = accountDao.getByName("招商信用卡6688")!!
        val dailyShopping = categoryDao.findByNameAndType("日用购物", TransactionType.EXPENSE)!!
        val deduplicator = CaptureDeduplicator()
        val baseTime = 1_733_060_000_000L
        val amount99 = MoneyAmount.parseToMicros("99.00")!!

        // 1. 原生拼多多订单（拼多多,网购）先入库，随后微信/短信误猜出（京东,数码） -> 必须只保留 拼多多，非平台标签 网购/数码 去重保留
        val pddNativeTx = TransactionEntity(
            id = 801L,
            type = TransactionType.EXPENSE,
            timestamp = baseTime,
            origAmountMicros = amount99,
            origCurrency = "CNY",
            accountId = wechatWallet.id,
            accountAmountMicros = amount99,
            accountCurrency = "CNY",
            categoryId = dailyShopping.id,
            merchant = "南极人家纺旗舰店",
            note = "纯棉四件套",
            tags = "拼多多,网购",
            sourceType = CaptureChannel.SCREEN,
            status = TransactionStatus.CONFIRMED
        )
        val pddNativeLog = RawCaptureLogEntity(
            id = 801L,
            channel = CaptureChannel.SCREEN,
            sourcePackage = "com.xunmeng.pinduoduo",
            title = "拼多多订单详情页",
            content = "订单详情\n南极人家纺旗舰店\n实付款 ¥99.00",
            capturedAt = baseTime,
            parseStatus = ParseStatus.MATCHED_LOCAL,
            parserUsed = "SCREEN_ORDER_DETAIL",
            linkedTransactionId = pddNativeTx.id
        )
        val smsMisguessDraft = ParsedBillDraft(
            type = TransactionType.EXPENSE,
            origAmountMicros = amount99,
            origCurrency = "CNY",
            accountId = cmbCard.id,
            accountHint = "6688",
            categoryId = dailyShopping.id,
            categoryName = dailyShopping.name,
            merchant = "招商银行",
            note = "【招商银行】您尾号6688信用卡消费人民币99.00元",
            timestamp = baseTime + 12_000L,
            parserUsed = "LOCAL_RULE",
            tags = "京东,数码,网购"
        )
        val mergeNativeFirst = deduplicator.findMatchAndMerge(
            incomingDraft = smsMisguessDraft,
            incomingChannel = CaptureChannel.SMS,
            incomingSourcePackage = "95555",
            incomingRawText = smsMisguessDraft.note,
            recentTransactions = listOf(pddNativeTx),
            recentLogsByTxId = mapOf(pddNativeTx.id to pddNativeLog),
            accountsById = accountsById,
            categoriesById = categoriesById
        )!!
        val tagsNativeFirst = TagTextCodec.parse(mergeNativeFirst.mergedRequest.tags)
        assertEquals(1, tagsNativeFirst.count { it in LocalRuleParser.SHOPPING_PLATFORM_TAGS })
        assertTrue(tagsNativeFirst.contains("拼多多"))
        assertFalse(tagsNativeFirst.contains("京东"))
        assertTrue(tagsNativeFirst.contains("网购"))
        assertTrue(tagsNativeFirst.contains("数码"))

        // 2. 反向顺序：银行短信/通用通知先误猜（京东,数码），原生拼多多 App（拼多多,网购）后到达 -> 原生购物平台优先替换误猜平台
        val smsMisguessTx = TransactionEntity(
            id = 802L,
            type = TransactionType.EXPENSE,
            timestamp = baseTime + 120_000L,
            origAmountMicros = amount99,
            origCurrency = "CNY",
            accountId = cmbCard.id,
            accountAmountMicros = amount99,
            accountCurrency = "CNY",
            categoryId = dailyShopping.id,
            merchant = "招商银行",
            note = "【招商银行】您尾号6688信用卡消费人民币99.00元",
            tags = "京东,数码",
            sourceType = CaptureChannel.SMS,
            status = TransactionStatus.CONFIRMED
        )
        val smsMisguessLog = RawCaptureLogEntity(
            id = 802L,
            channel = CaptureChannel.SMS,
            sourcePackage = "95555",
            title = "短信 (95555)",
            content = smsMisguessTx.note,
            capturedAt = baseTime + 120_000L,
            parseStatus = ParseStatus.MATCHED_LOCAL,
            parserUsed = "LOCAL_RULE",
            linkedTransactionId = smsMisguessTx.id
        )
        val pddNativeDraft = ParsedBillDraft(
            type = TransactionType.EXPENSE,
            origAmountMicros = amount99,
            origCurrency = "CNY",
            accountId = wechatWallet.id,
            categoryId = dailyShopping.id,
            categoryName = dailyShopping.name,
            merchant = "南极人家纺旗舰店",
            note = "纯棉四件套",
            timestamp = baseTime + 135_000L,
            parserUsed = "SCREEN_ORDER_DETAIL",
            tags = "拼多多,网购"
        )
        val mergeNativeSecond = deduplicator.findMatchAndMerge(
            incomingDraft = pddNativeDraft,
            incomingChannel = CaptureChannel.SCREEN,
            incomingSourcePackage = "com.xunmeng.pinduoduo",
            incomingRawText = "订单详情\n南极人家纺旗舰店\n实付款 ¥99.00",
            recentTransactions = listOf(smsMisguessTx),
            recentLogsByTxId = mapOf(smsMisguessTx.id to smsMisguessLog),
            accountsById = accountsById,
            categoriesById = categoriesById,
            allowPlatformShellMerge = true
        )!!
        val tagsNativeSecond = TagTextCodec.parse(mergeNativeSecond.mergedRequest.tags)
        assertEquals(1, tagsNativeSecond.count { it in LocalRuleParser.SHOPPING_PLATFORM_TAGS })
        assertTrue(tagsNativeSecond.contains("拼多多"))
        assertFalse(tagsNativeSecond.contains("京东"))
        assertTrue(tagsNativeSecond.contains("数码"))
        assertTrue(tagsNativeSecond.contains("网购"))

        // 3. 同等非原生来源（微信通知先定 拼多多 vs 支付宝通知后出 淘宝）-> 保留先确定的购物平台标签，非平台标签去重保留
        val wechatShellTx = TransactionEntity(
            id = 803L,
            type = TransactionType.EXPENSE,
            timestamp = baseTime + 240_000L,
            origAmountMicros = amount99,
            origCurrency = "CNY",
            accountId = wechatWallet.id,
            accountAmountMicros = amount99,
            accountCurrency = "CNY",
            categoryId = dailyShopping.id,
            merchant = "微信支付",
            note = "普通日用消费",
            tags = "拼多多,日用",
            sourceType = CaptureChannel.NOTIFICATION,
            status = TransactionStatus.CONFIRMED
        )
        val wechatShellLog = RawCaptureLogEntity(
            id = 803L,
            channel = CaptureChannel.NOTIFICATION,
            sourcePackage = "com.tencent.mm",
            title = "微信支付",
            content = "微信支付付款99.00元",
            capturedAt = baseTime + 240_000L,
            parseStatus = ParseStatus.MATCHED_LOCAL,
            parserUsed = "LOCAL_RULE",
            linkedTransactionId = wechatShellTx.id
        )
        val alipayConflictDraft = ParsedBillDraft(
            type = TransactionType.EXPENSE,
            origAmountMicros = amount99,
            origCurrency = "CNY",
            accountId = wechatWallet.id,
            categoryId = dailyShopping.id,
            categoryName = dailyShopping.name,
            merchant = "支付宝",
            note = "普通日用消费",
            timestamp = baseTime + 250_000L,
            parserUsed = "LOCAL_RULE",
            tags = "淘宝,日用,优惠"
        )
        val mergeEqualTie = deduplicator.findMatchAndMerge(
            incomingDraft = alipayConflictDraft,
            incomingChannel = CaptureChannel.NOTIFICATION,
            incomingSourcePackage = "com.eg.android.AlipayGphone",
            incomingRawText = "支付宝付款99.00元",
            recentTransactions = listOf(wechatShellTx),
            recentLogsByTxId = mapOf(wechatShellTx.id to wechatShellLog),
            accountsById = accountsById,
            categoriesById = categoriesById
        )!!
        val tagsEqualTie = TagTextCodec.parse(mergeEqualTie.mergedRequest.tags)
        assertEquals(listOf("拼多多", "日用", "优惠"), tagsEqualTie)
    }

    @Test
    fun matchesSamePackageOrderDetailAndChecksStrongEcommerceAssociationBoundaries() = runTest {
        DefaultSeedData.ensurePresetCategories(categoryDao)
        val categoriesById = categoryDao.getAll().associateBy { it.id }
        val accountsById = accountDao.getAll().associateBy { it.id }
        val wechatWallet = accountDao.getByName("微信零钱")!!
        val alipayWallet = accountDao.getByName("支付宝")!!
        val cmbCard = accountDao.getByName("招商信用卡6688")!!
        val dailyShopping = categoryDao.findByNameAndType("日用购物", TransactionType.EXPENSE)!!
        val deduplicator = CaptureDeduplicator()
        val baseTime = 1_733_100_000_000L

        // 1. 金额容差：< 1.00 元精确匹配，>= 1.00 元允许 <= 0.01 元误差
        assertTrue(deduplicator.isSameCurrencyAmountClose(9_900L, 9_900L))
        assertFalse(deduplicator.isSameCurrencyAmountClose(9_900L, 9_800L))
        assertTrue(deduplicator.isSameCurrencyAmountClose(264_900L, 265_000L))
        assertFalse(deduplicator.isSameCurrencyAmountClose(264_900L, 265_100L))

        // 2. 同包名 SCREEN_CHECKOUT_CONFIRMED / SCREEN_PAY_SUCCESS / SCREEN_ORDER_DETAIL 与再次打开 SCREEN_ORDER_DETAIL 匹配
        val checkoutTx = TransactionEntity(
            id = 901L,
            type = TransactionType.EXPENSE,
            timestamp = baseTime,
            origAmountMicros = MoneyAmount.parseToMicros("26.49")!!,
            origCurrency = "CNY",
            accountId = alipayWallet.id,
            accountAmountMicros = MoneyAmount.parseToMicros("26.49")!!,
            accountCurrency = "CNY",
            categoryId = dailyShopping.id,
            merchant = "南极人家纺旗舰店",
            note = "纯棉四件套",
            tags = "拼多多",
            sourceType = CaptureChannel.SCREEN,
            status = TransactionStatus.PENDING
        )
        val checkoutLog = RawCaptureLogEntity(
            id = 901L,
            channel = CaptureChannel.SCREEN,
            sourcePackage = "com.xunmeng.pinduoduo",
            title = "拼多多订单详情页",
            content = "确认收银台支付",
            capturedAt = baseTime,
            parseStatus = ParseStatus.MATCHED_LOCAL,
            parserUsed = "SCREEN_CHECKOUT_CONFIRMED",
            linkedTransactionId = checkoutTx.id
        )
        val reopenOrderDraft = ParsedBillDraft(
            type = TransactionType.EXPENSE,
            origAmountMicros = MoneyAmount.parseToMicros("26.49")!!,
            origCurrency = "CNY",
            accountId = wechatWallet.id,
            categoryId = dailyShopping.id,
            categoryName = dailyShopping.name,
            merchant = "南极人家纺旗舰店",
            note = "纯棉四件套 · 待收货",
            timestamp = baseTime + 1_200_000L, // 20 分钟后
            parserUsed = "SCREEN_ORDER_DETAIL",
            tags = "拼多多"
        )
        val samePackageMatch = deduplicator.findMatchAndMerge(
            incomingDraft = reopenOrderDraft,
            incomingChannel = CaptureChannel.SCREEN,
            incomingSourcePackage = "com.xunmeng.pinduoduo",
            incomingRawText = "订单详情\n待收货\n南极人家纺旗舰店\n实付款 ¥26.49",
            recentTransactions = listOf(checkoutTx),
            recentLogsByTxId = mapOf(checkoutTx.id to checkoutLog),
            accountsById = accountsById,
            categoriesById = categoriesById,
            customWindowMillis = 1_800_000L,
            allowPlatformShellMerge = true
        )
        assertNotNull(samePackageMatch)
        assertEquals(checkoutTx.id, samePackageMatch!!.existingTransaction.id)
        assertEquals(alipayWallet.id, samePackageMatch.mergedRequest.accountId)

        // 3. hasStrongEcommerceOrderAssociation 正例：平台壳商户（拼多多平台商户/北京京东世纪信息/网银在线/三快在线/拉扎斯）关联成立
        for ((shellMerchant, pkg, tag) in listOf(
            Triple("拼多多平台商户", "com.xunmeng.pinduoduo", "拼多多"),
            Triple("北京京东世纪信息", "com.jingdong.app.mall", "京东"),
            Triple("网银在线", "com.jingdong.app.mall", "京东"),
            Triple("三快在线", "com.sankuai.meituan", "美团"),
            Triple("拉扎斯", "me.ele", "饿了么")
        )) {
            val shellTx = checkoutTx.copy(
                id = 910L,
                merchant = shellMerchant,
                note = "第三方支付通知",
                tags = "",
                sourceType = CaptureChannel.NOTIFICATION
            )
            val shellLog = checkoutLog.copy(
                id = 910L,
                channel = CaptureChannel.NOTIFICATION,
                sourcePackage = "com.eg.android.alipaygphone",
                parserUsed = "LOCAL_RULE",
                linkedTransactionId = shellTx.id
            )
            val incomingStoreDraft = reopenOrderDraft.copy(
                merchant = "测试严选旗舰店",
                note = "测试商品一箱",
                tags = tag
            )
            assertTrue(
                "Expected strong association for shell merchant '$shellMerchant' on $pkg",
                deduplicator.hasStrongEcommerceOrderAssociation(
                    existing = shellTx,
                    existingLog = shellLog,
                    incomingDraft = incomingStoreDraft,
                    sourcePackage = pkg,
                    incomingRawText = "订单详情\n测试严选旗舰店\n¥26.49"
                )
            )
        }

        // 4. hasStrongEcommerceOrderAssociation 正例：备注包含具体店铺名或 >=3 字商品名
        val noteMatchedTx = checkoutTx.copy(
            id = 911L,
            merchant = "支付宝",
            note = "给家里买了索尼降噪耳机",
            tags = "",
            sourceType = CaptureChannel.MANUAL
        )
        assertTrue(
            deduplicator.hasStrongEcommerceOrderAssociation(
                existing = noteMatchedTx,
                existingLog = null,
                incomingDraft = reopenOrderDraft.copy(
                    merchant = "Sony官方旗舰店",
                    note = "索尼降噪耳机 WH-1000XM5",
                    tags = "淘宝"
                ),
                sourcePackage = "com.taobao.taobao",
                incomingRawText = ""
            )
        )

        // 5. hasStrongEcommerceOrderAssociation 反例：无平台标签的泛化银行短信严禁强行关联
        val taglessBankSmsTx = checkoutTx.copy(
            id = 912L,
            merchant = "招商银行",
            note = "【招商银行】您尾号6688信用卡消费人民币26.49元",
            tags = "",
            accountId = cmbCard.id,
            sourceType = CaptureChannel.SMS
        )
        val bankSmsLog = checkoutLog.copy(
            id = 912L,
            channel = CaptureChannel.SMS,
            sourcePackage = "95555",
            parserUsed = "LOCAL_RULE",
            linkedTransactionId = taglessBankSmsTx.id
        )
        assertFalse(
            deduplicator.hasStrongEcommerceOrderAssociation(
                existing = taglessBankSmsTx,
                existingLog = bankSmsLog,
                incomingDraft = reopenOrderDraft,
                sourcePackage = "com.xunmeng.pinduoduo",
                incomingRawText = "订单详情\n南极人家纺旗舰店\n实付款 ¥26.49"
            )
        )

        // 6. hasStrongEcommerceOrderAssociation 反例：同平台两个明确不同的具体店铺（A旗舰店 vs B旗舰店）及不同单号均不关联
        val distinctStoreTx = checkoutTx.copy(id = 913L, merchant = "小米官方旗舰店", note = "数据线", tags = "淘宝")
        val distinctStoreLog = checkoutLog.copy(id = 913L, sourcePackage = "com.taobao.taobao", linkedTransactionId = distinctStoreTx.id)
        assertFalse(
            deduplicator.hasStrongEcommerceOrderAssociation(
                existing = distinctStoreTx,
                existingLog = distinctStoreLog,
                incomingDraft = reopenOrderDraft.copy(merchant = "南极人家纺旗舰店", note = "四件套", tags = "淘宝"),
                sourcePackage = "com.taobao.taobao",
                incomingRawText = ""
            )
        )

        val orderNoTx = checkoutTx.copy(id = 914L, note = "纯棉四件套 | 单号:PDD11111111")
        assertFalse(
            deduplicator.hasStrongEcommerceOrderAssociation(
                existing = orderNoTx,
                existingLog = checkoutLog.copy(id = 914L, linkedTransactionId = orderNoTx.id),
                incomingDraft = reopenOrderDraft.copy(externalOrderNo = "PDD22222222"),
                sourcePackage = "com.xunmeng.pinduoduo",
                incomingRawText = ""
            )
        )
    }

    @Test
    fun deduplicatesOrderDetailAgainstBankTxNoteOrderNoFallbackWhenLogsAreEmpty() = runTest {
        val orchestrator = buildOrchestrator()
        val alipayWallet = accountDao.getByName("支付宝")!!
        val dailyShopping = categoryDao.findByNameAndType("日用购物", TransactionType.EXPENSE)!!
        val baseTime = 1_733_200_000_000L
        val orderNo = "TB2026120188997766"

        // 仅在 transactions 表写入含 单号:xxx 的存量交易，raw_capture_logs 保持为空
        val existingTxId = transactionDao.insert(
            TransactionEntity(
                type = TransactionType.EXPENSE,
                timestamp = baseTime - 5L * 86_400_000L,
                origAmountMicros = MoneyAmount.parseToMicros("88.00")!!,
                origCurrency = "CNY",
                accountId = alipayWallet.id,
                accountAmountMicros = MoneyAmount.parseToMicros("88.00")!!,
                accountCurrency = "CNY",
                categoryId = dailyShopping.id,
                merchant = "淘宝旗舰店",
                note = "机械键盘 | 单号:$orderNo",
                tags = "淘宝",
                sourceType = CaptureChannel.IMPORT,
                status = TransactionStatus.CONFIRMED
            )
        )
        assertEquals(0, rawLogDao.getAll().size)

        val screenParser = ScreenBillParser()
        val snap = ScreenSnapshot(
            packageName = "com.taobao.taobao",
            className = "com.taobao.order.detail.OrderDetailActivity",
            texts = listOf(
                "订单详情",
                "卖家已发货",
                "淘宝旗舰店 >",
                "机械键盘",
                "实付款 ¥88.00",
                "订单编号：$orderNo"
            ),
            capturedAtMillis = baseTime
        )
        val outcome = screenParser.parse(snap, aliasDao.getEnabled(), accountDao.getAll(), categoryDao.getAll())
        val result = orchestrator.handleScreenCapture(snap, outcome)

        assertEquals(ParseStatus.MERGED_DEDUP, result.status)
        assertTrue(result.mergedIntoExisting)
        assertEquals(existingTxId, result.transactionId)
        assertEquals(1, transactionDao.getAll().size)
        assertEquals(0, promptTriggerCount)
    }

    @Test
    fun extractsAlipayRedPacketSendersAndFiltersAlipayUiNoise() {
        // 1. 支付宝多种红包称谓均能准确提取发送者，且不破坏微信既有提取
        assertEquals("锅王胡师傅", extractRedPacketSender("锅王胡师傅发的红包"))
        assertEquals("锅王胡师傅", extractRedPacketSender("锅王胡师傅的口令红包"))
        assertEquals("锅王胡师傅", extractRedPacketSender("锅王胡师傅发的口令红包"))
        assertEquals("锅王胡师傅", extractRedPacketSender("来自锅王胡师傅的红包"))
        assertEquals("锅王胡师傅", extractRedPacketSender("来自锅王胡师傅的口令红包"))
        assertEquals("锅王胡师傅", extractRedPacketSender("来自锅王胡师傅的支付宝红包"))
        assertEquals("锅王胡师傅", extractRedPacketSender("你领取了锅王胡师傅发的红包，已存入余额"))
        assertEquals(
            "锅王胡师傅",
            extractRedPacketSender(
                """
                下拉查看封面
                锅王胡师傅发的红包
                口令红包
                30.00
                元
                领取成功，已存入余额
                红包答谢
                0.01元
                0.07元
                0.04元
                发红包
                答谢红包若24小时内未被领，将自动到账收方账户余额
                我
                今天 19:30:57
                30.00元
                查看红包记录
                """.trimIndent()
            )
        )
        assertEquals("张三", extractRedPacketSender("张三的红包"))
        assertEquals("张三", extractRedPacketSender("张三发出的红包"))
        assertEquals("不只是面筋（满15免费配送）", extractRedPacketSender("不只是面筋（满15免费配送）的拼手气红包"))
        assertEquals("张三", extractRedPacketSender("来自张三的微信拼手气红包"))

        // 2. 支付宝界面提示词/泛词/免责声明绝不误提取为发送者
        for (noise in listOf(
            "发的红包",
            "口令红包",
            "支付宝红包",
            "支付宝的红包",
            "答谢红包",
            "答谢的红包",
            "我发的红包",
            "领取成功，已存入余额",
            "查看红包记录",
            "答谢红包若24小时内未被领，将自动到账收方账户余额"
        )) {
            assertEquals("Expected blank sender for '$noise'", "", extractRedPacketSender(noise))
        }

        // 3. 支付宝红包 UI 噪声过滤（不误作群红包领取人昵称）
        for (uiWord in listOf(
            "领取成功，已存入余额",
            "领取成功",
            "已存入余额",
            "已存入支付宝余额",
            "已存入余额宝",
            "已转入余额",
            "已入账余额",
            "红包答谢",
            "发红包",
            "口令红包",
            "查看红包记录",
            "下拉查看封面",
            "关闭小程序",
            "小程序菜单",
            "答谢红包若24小时内未被领，将自动到账收方账户余额",
            "1个红包共30.00元"
        )) {
            assertFalse("Expected UI noise '$uiWord' to be filtered", isValidGroupRedPacketClaimerName(uiWord))
        }
        assertTrue(isValidGroupRedPacketClaimerName("锅王胡师傅"))
        assertTrue(isValidGroupRedPacketClaimerName("永远快乐"))

        // 4. 含「红包答谢」干扰项的支付宝群红包：同红包微滑动不判冲突，不同抢光耗时/手气最佳精准判冲突
        val alipayGroupBase = """
            下拉查看封面
            锅王胡师傅发的红包
            口令红包
            0.01
            元
            领取成功，已存入余额
            红包答谢
            0.01元
            0.07元
            0.04元
            发红包
            答谢红包若24小时内未被领，将自动到账收方账户余额
            50个红包，6秒被抢光
            永远快乐
            今天 19:30:57
            0.07元
            手气最佳
            我
            今天 19:30:57
            0.01元
        """.trimIndent()
        assertFalse(hasConflictingGroupRedPacketDetail(alipayGroupBase, "$alipayGroupBase\n查看红包记录"))

        val alipayGroupDifferentDuration = alipayGroupBase.replace("50个红包，6秒被抢光", "50个红包，9秒被抢光")
        assertTrue(hasConflictingGroupRedPacketDetail(alipayGroupBase, alipayGroupDifferentDuration))

        val alipayGroupDifferentWinner = alipayGroupBase.replace("永远快乐", "幸运星").replace("0.07元\n手气最佳", "0.09元\n手气最佳")
        assertTrue(hasConflictingGroupRedPacketDetail(alipayGroupBase, alipayGroupDifferentWinner))
    }

    @Test
    fun deduplicatesAlipayRedPacketWithFormalBillAndNotificationWhileBlockingDistinctSendersAmountsAndWallets() = runTest {
        DefaultSeedData.ensurePresetCategories(categoryDao)
        val yuebaoId = accountDao.insert(
            AccountEntity(name = "余额宝", groupType = AccountGroup.WALLET, currencyCode = "CNY")
        )
        val qqWalletId = accountDao.insert(
            AccountEntity(name = "QQ钱包", groupType = AccountGroup.WALLET, currencyCode = "CNY")
        )
        val categoriesById = categoryDao.getAll().associateBy { it.id }
        val accountsById = accountDao.getAll().associateBy { it.id }
        val alipayWallet = accountDao.getByName("支付宝")!!
        val wechatWallet = accountDao.getByName("微信零钱")!!
        val receivedRpCat = categoryDao.findByNameAndType("收到红包", TransactionType.INCOME)!!
        val otherIncome = categoryDao.findByNameAndType("其他收入", TransactionType.INCOME)!!
        val deduplicator = CaptureDeduplicator()
        val baseTime = 1_734_600_000_000L
        val amount30 = MoneyAmount.parseToMicros("30.00")!!
        val amount3001 = MoneyAmount.parseToMicros("30.01")!!

        // 1. 支付宝口令红包详情页（统一契约：merchant=发送者, note=""）+ 同包名支付宝正式账单详情页（merchant="支付宝红包", 补单号）-> 保留发送者商户与干净备注
        val rpTx = TransactionEntity(
            id = 950L,
            type = TransactionType.INCOME,
            timestamp = baseTime,
            origAmountMicros = amount30,
            origCurrency = "CNY",
            accountId = alipayWallet.id,
            accountAmountMicros = amount30,
            accountCurrency = "CNY",
            categoryId = receivedRpCat.id,
            merchant = "锅王胡师傅",
            note = "",
            sourceType = CaptureChannel.SCREEN,
            status = TransactionStatus.CONFIRMED
        )
        val rpLog = RawCaptureLogEntity(
            id = 950L,
            channel = CaptureChannel.SCREEN,
            sourcePackage = "com.eg.android.AlipayGphone",
            title = "支付宝账单详情页",
            content = "锅王胡师傅发的红包\n口令红包\n30.00\n元\n领取成功，已存入余额\n我\n今天 19:30:57\n30.00元",
            capturedAt = baseTime,
            parseStatus = ParseStatus.MATCHED_LOCAL,
            parserUsed = "SCREEN_BILL_DETAIL",
            linkedTransactionId = rpTx.id
        )
        val formalBillOrderNo = "202612192200148899001122"
        val formalBillDraft = ParsedBillDraft(
            type = TransactionType.INCOME,
            origAmountMicros = amount30,
            origCurrency = "CNY",
            accountId = alipayWallet.id,
            categoryId = otherIncome.id,
            categoryName = otherIncome.name,
            merchant = "支付宝红包",
            note = "单号:$formalBillOrderNo",
            timestamp = baseTime + 20_000L,
            parserUsed = "SCREEN_BILL_DETAIL",
            externalOrderNo = formalBillOrderNo
        )
        val formalMatch = deduplicator.findMatchAndMerge(
            incomingDraft = formalBillDraft,
            incomingChannel = CaptureChannel.SCREEN,
            incomingSourcePackage = "com.eg.android.AlipayGphone",
            incomingRawText = "支付宝账单详情页\n账单详情\n支付宝红包\n+30.00\n交易成功\n交易单号 $formalBillOrderNo",
            recentTransactions = listOf(rpTx),
            recentLogsByTxId = mapOf(rpTx.id to rpLog),
            accountsById = accountsById,
            categoriesById = categoriesById,
            customWindowMillis = 180_000L,
            allowPlatformShellMerge = true
        )
        assertNotNull(formalMatch)
        assertEquals(rpTx.id, formalMatch!!.existingTransaction.id)
        assertEquals("锅王胡师傅", formalMatch.mergedRequest.merchant)
        assertEquals(receivedRpCat.id, formalMatch.mergedRequest.categoryId)
        assertEquals("单号:$formalBillOrderNo", formalMatch.mergedRequest.note)
        assertFalse(formalMatch.mergedRequest.note.contains("来自"))
        assertFalse(formalMatch.mergedRequest.note.contains("尾号"))

        // 2. 支付宝推送通知（泛化账户「支付宝」，空商户）+ 支付宝红包详情页（具体账户「余额宝」，merchant=发送者, note=""）-> 跨渠道融合并升级账户与发送者商户
        val notifTx = TransactionEntity(
            id = 951L,
            type = TransactionType.INCOME,
            timestamp = baseTime + 300_000L,
            origAmountMicros = amount30,
            origCurrency = "CNY",
            accountId = alipayWallet.id,
            accountAmountMicros = amount30,
            accountCurrency = "CNY",
            categoryId = otherIncome.id,
            merchant = "",
            note = "支付宝交易提醒：收到红包30.00元",
            sourceType = CaptureChannel.NOTIFICATION,
            status = TransactionStatus.PENDING
        )
        val notifLog = RawCaptureLogEntity(
            id = 951L,
            channel = CaptureChannel.NOTIFICATION,
            sourcePackage = "com.eg.android.AlipayGphone",
            title = "支付宝",
            content = "支付宝交易提醒：收到红包30.00元",
            capturedAt = baseTime + 300_000L,
            parseStatus = ParseStatus.MATCHED_LOCAL,
            parserUsed = "LOCAL_RULE",
            linkedTransactionId = notifTx.id
        )
        val yuebaoRpDraft = ParsedBillDraft(
            type = TransactionType.INCOME,
            origAmountMicros = amount30,
            origCurrency = "CNY",
            accountId = yuebaoId,
            categoryId = receivedRpCat.id,
            categoryName = receivedRpCat.name,
            merchant = "锅王胡师傅",
            note = "",
            timestamp = baseTime + 310_000L,
            parserUsed = "SCREEN_BILL_DETAIL"
        )
        val crossChannelMatch = deduplicator.findMatchAndMerge(
            incomingDraft = yuebaoRpDraft,
            incomingChannel = CaptureChannel.SCREEN,
            incomingSourcePackage = "com.eg.android.AlipayGphone",
            incomingRawText = "支付宝账单详情页\n锅王胡师傅发的红包\n30.00元\n已存入余额宝",
            recentTransactions = listOf(notifTx),
            recentLogsByTxId = mapOf(notifTx.id to notifLog),
            accountsById = accountsById,
            categoriesById = categoriesById,
            customWindowMillis = 180_000L,
            allowPlatformShellMerge = true
        )
        assertNotNull(crossChannelMatch)
        assertEquals(notifTx.id, crossChannelMatch!!.existingTransaction.id)
        assertEquals(yuebaoId, crossChannelMatch.mergedRequest.accountId)
        assertEquals("锅王胡师傅", crossChannelMatch.mergedRequest.merchant)
        assertEquals(receivedRpCat.id, crossChannelMatch.mergedRequest.categoryId)
        assertEquals("支付宝交易提醒：收到红包30.00元", crossChannelMatch.mergedRequest.note)

        // 3. 不同发送者（李四 vs 锅王胡师傅，均 note=""，无论有无 existingLog）同金额 -> 绝不误合并
        val diffSenderDraft = yuebaoRpDraft.copy(
            merchant = "李四",
            note = "",
            timestamp = baseTime + 25_000L
        )
        assertNull(
            deduplicator.findMatchAndMerge(
                incomingDraft = diffSenderDraft,
                incomingChannel = CaptureChannel.SCREEN,
                incomingSourcePackage = "com.eg.android.AlipayGphone",
                incomingRawText = "支付宝账单详情页\n李四发的红包\n30.00元\n领取成功，已存入余额",
                recentTransactions = listOf(rpTx),
                recentLogsByTxId = mapOf(rpTx.id to rpLog),
                accountsById = accountsById,
                categoriesById = categoriesById,
                customWindowMillis = 180_000L,
                allowPlatformShellMerge = true
            )
        )
        assertNull(
            deduplicator.findMatchAndMerge(
                incomingDraft = diffSenderDraft,
                incomingChannel = CaptureChannel.SCREEN,
                incomingSourcePackage = "com.eg.android.AlipayGphone",
                incomingRawText = "支付宝账单详情页\n李四发的红包\n30.00元\n领取成功，已存入余额",
                recentTransactions = listOf(rpTx),
                recentLogsByTxId = emptyMap(),
                accountsById = accountsById,
                categoriesById = categoriesById,
                customWindowMillis = 180_000L,
                allowPlatformShellMerge = true
            )
        )

        // 4. 金额差 0.01 元（30.01 vs 30.00，红包须精确匹配）-> 绝不误合并
        val diffAmountDraft = yuebaoRpDraft.copy(
            origAmountMicros = amount3001,
            timestamp = baseTime + 25_000L
        )
        assertNull(
            deduplicator.findMatchAndMerge(
                incomingDraft = diffAmountDraft,
                incomingChannel = CaptureChannel.SCREEN,
                incomingSourcePackage = "com.eg.android.AlipayGphone",
                incomingRawText = "支付宝账单详情页\n锅王胡师傅发的红包\n30.01元\n领取成功，已存入余额",
                recentTransactions = listOf(rpTx),
                recentLogsByTxId = mapOf(rpTx.id to rpLog),
                accountsById = accountsById,
                categoriesById = categoriesById,
                customWindowMillis = 180_000L,
                allowPlatformShellMerge = true
            )
        )

        // 5. 跨钱包红包（微信/QQ vs 支付宝，即便均 merchant=发送者、note=""、existingLog==null）-> 绝不误合并
        val wechatSameSenderDraft = ParsedBillDraft(
            type = TransactionType.INCOME,
            origAmountMicros = amount30,
            origCurrency = "CNY",
            accountId = wechatWallet.id,
            categoryId = receivedRpCat.id,
            categoryName = receivedRpCat.name,
            merchant = "锅王胡师傅",
            note = "",
            timestamp = baseTime + 20_000L,
            parserUsed = "SCREEN_BILL_DETAIL"
        )
        assertNull(
            deduplicator.findMatchAndMerge(
                incomingDraft = wechatSameSenderDraft,
                incomingChannel = CaptureChannel.SCREEN,
                incomingSourcePackage = "com.tencent.mm",
                incomingRawText = "微信账单详情页\n锅王胡师傅的红包\n30.00元\n已存入零钱",
                recentTransactions = listOf(rpTx),
                recentLogsByTxId = mapOf(rpTx.id to rpLog),
                accountsById = accountsById,
                categoriesById = categoriesById,
                customWindowMillis = 180_000L,
                allowPlatformShellMerge = true
            )
        )
        assertNull(
            deduplicator.findMatchAndMerge(
                incomingDraft = wechatSameSenderDraft,
                incomingChannel = CaptureChannel.SCREEN,
                incomingSourcePackage = "com.tencent.mm",
                incomingRawText = "微信账单详情页\n锅王胡师傅的红包\n30.00元\n已存入零钱",
                recentTransactions = listOf(rpTx),
                recentLogsByTxId = emptyMap(),
                accountsById = accountsById,
                categoriesById = categoriesById,
                customWindowMillis = 180_000L,
                allowPlatformShellMerge = true
            )
        )
        assertNull(
            deduplicator.findMatchAndMerge(
                incomingDraft = wechatSameSenderDraft.copy(accountId = qqWalletId),
                incomingChannel = CaptureChannel.SCREEN,
                incomingSourcePackage = "com.tencent.mobileqq",
                incomingRawText = "QQ账单详情页\nQQ红包\n锅王胡师傅发送的红包\n¥30.00\n收到的红包已存入余额",
                recentTransactions = listOf(rpTx),
                recentLogsByTxId = emptyMap(),
                accountsById = accountsById,
                categoriesById = categoriesById,
                customWindowMillis = 180_000L,
                allowPlatformShellMerge = true
            )
        )
    }

    @Test
    fun extractsQqRedPacketSendersFiltersQqUiNoiseAndDetectsQqGroupSummaryBoundaries() {
        // 1. QQ 红包发送者提取（「发送的红包」必须提取小香猪而非小香猪发送，并覆盖多种 QQ 红包类型）
        assertEquals("小香猪", extractRedPacketSender("小香猪发送的红包"))
        assertEquals("小香猪", extractRedPacketSender("小香猪发送的口令红包"))
        assertEquals("小香猪", extractRedPacketSender("小香猪发送的专属红包"))
        assertEquals("小香猪", extractRedPacketSender("小香猪发送的拼手气红包"))
        assertEquals("小香猪", extractRedPacketSender("小香猪发送的语音红包"))
        assertEquals("小香猪", extractRedPacketSender("小香猪发送的QQ红包"))
        assertEquals("小香猪", extractRedPacketSender("小香猪的QQ红包"))
        assertEquals("小香猪", extractRedPacketSender("小香猪的qq红包"))
        assertEquals("小香猪", extractRedPacketSender("来自小香猪的红包"))
        assertEquals("小香猪", extractRedPacketSender("来自小香猪发送的红包"))
        assertEquals("小香猪", extractRedPacketSender("来自小香猪的QQ红包"))
        assertEquals("小香猪", extractRedPacketSender("来自小香猪的语音红包"))

        val ntqqScreenshotText = """
            QQ红包
            红包记录
            小香猪发送的红包
            恭喜发财
            ¥
            0.01
            收到的红包已存入余额 >
            1个红包，已领完，共0.01元
            Agonie
            20:24:32
            0.01 元
        """.trimIndent()
        assertEquals("小香猪", extractRedPacketSender(ntqqScreenshotText))

        // 1b. NTQQ 真实两行拆分日志（「护士服用爽了」+「发送的拼手气红包」）、头像兜底与画图/接龙等类型
        val realSplitNtqqLog = """
            QQ红包
            护士服用爽了的头像
            护士服用爽了
            发送的拼手气红包
            恭喜发财
            ¥0.01
            收到的红包已存入余额
            已领取6/18个，共0.06/0.18元
            过客
            0.01 元
            20:56:54
        """.trimIndent()
        assertEquals("护士服用爽了", extractRedPacketSender(realSplitNtqqLog))
        assertEquals("护士服用爽了", extractRedPacketSender("QQ红包\n护士服用爽了的头像\n发送的拼手气红包\n¥0.01"))
        assertEquals("小香猪", extractRedPacketSender("QQ红包\n小香猪\n发送的画图红包\n¥0.01"))
        assertEquals("", extractRedPacketSender("QQ红包\n我\n发送的拼手气红包\n¥0.01"))
        assertEquals("", extractRedPacketSender("QQ红包\n发送的拼手气红包\n¥0.01"))
        assertFalse(isValidGroupRedPacketClaimerName("护士服用爽了的头像"))
        assertFalse(isValidGroupRedPacketClaimerName("已领取6/18个，共0.06/0.18元"))

        // 2. QQ 泛词与界面提示词绝不误提取为发送者
        for (noise in listOf(
            "发送的红包",
            "QQ红包",
            "qq红包",
            "QQ的红包",
            "qq的红包",
            "专属的红包",
            "拼手气的红包",
            "语音的红包",
            "我发送的红包",
            "收到的红包已存入余额 >",
            "红包记录"
        )) {
            assertEquals("Expected blank sender for '$noise'", "", extractRedPacketSender(noise))
        }

        // 3. QQ 红包 UI 噪声与汇总行过滤
        for (uiWord in listOf(
            "QQ红包",
            "qq红包",
            "红包记录",
            "收到的红包已存入余额",
            "收到的红包已存入余额 >",
            "已存入QQ钱包",
            "已存入QQ钱包余额",
            "收到的红包已存入QQ钱包",
            "1个红包，已领完，共0.01元"
        )) {
            assertFalse("Expected QQ UI noise '$uiWord' to be filtered", isValidGroupRedPacketClaimerName(uiWord))
        }
        assertTrue(isValidGroupRedPacketClaimerName("Agonie"))
        assertTrue(isValidGroupRedPacketClaimerName("小香猪"))

        // 4. 跨钱包识别：QQ / TIM / QQ红包 / QQ钱包 / 收到的红包已存入余额 -> "QQ"，且不因昵称含 QQ 误伤微信/支付宝
        assertEquals("QQ", detectRedPacketWallet("QQ红包", "com.tencent.mobileqq"))
        assertEquals("QQ", detectRedPacketWallet("QQ红包", "com.tencent.tim"))
        assertEquals("QQ", detectRedPacketWallet("QQ红包", ""))
        assertEquals("QQ", detectRedPacketWallet("红包", "", "收到的红包已存入余额 >"))
        assertEquals("QQ", detectRedPacketWallet("红包", "", "已存入QQ钱包"))
        assertEquals("WECHAT", detectRedPacketWallet("微信红包", "com.tencent.mm", "来自QQ糖的红包"))
        assertEquals("ALIPAY", detectRedPacketWallet("支付宝红包", "com.eg.android.AlipayGphone"))

        // 5. QQ「N个红包，已领完，共X元」摘要边界与冲突检测
        assertFalse(hasConflictingGroupRedPacketDetail(ntqqScreenshotText, "$ntqqScreenshotText\n查看红包记录"))

        val qqGroupA = """
            QQ红包
            小香猪发送的红包
            0.20 元
            收到的红包已存入余额 >
            5个红包，已领完，共1.00元
            Agonie
            20:24:32
            0.50 元
            小橘
            20:24:33
            0.50 元
        """.trimIndent()
        val qqGroupDifferentCount = qqGroupA.replace("5个红包，已领完，共1.00元", "10个红包，已领完，共1.00元")
        assertTrue(hasConflictingGroupRedPacketDetail(qqGroupA, qqGroupDifferentCount))

        val qqGroupDifferentClaimers = """
            QQ红包
            小香猪发送的红包
            0.20 元
            收到的红包已存入余额 >
            5个红包，已领完，共1.00元
            张三
            20:24:32
            0.40 元
            李四
            20:24:33
            0.60 元
        """.trimIndent()
        assertTrue(hasConflictingGroupRedPacketDetail(qqGroupA, qqGroupDifferentClaimers))
    }

    @Test
    fun deduplicatesReopenedQqAndTimRedPacketsWhileIsolatingWeChatAlipayAndDistinctSenders() = runTest {
        DefaultSeedData.ensurePresetCategories(categoryDao)
        val qqWalletId = accountDao.insert(
            AccountEntity(name = "QQ钱包", groupType = AccountGroup.WALLET, currencyCode = "CNY")
        )
        val categoriesById = categoryDao.getAll().associateBy { it.id }
        val accountsById = accountDao.getAll().associateBy { it.id }
        val wechatWallet = accountDao.getByName("微信零钱")!!
        val alipayWallet = accountDao.getByName("支付宝")!!
        val receivedRpCat = categoryDao.findByNameAndType("收到红包", TransactionType.INCOME)!!
        val deduplicator = CaptureDeduplicator()
        val baseTime = 1_734_611_072_000L
        val amount001 = MoneyAmount.parseToMicros("0.01")!!
        val amount002 = MoneyAmount.parseToMicros("0.02")!!

        val qqTx = TransactionEntity(
            id = 960L,
            type = TransactionType.INCOME,
            timestamp = baseTime,
            origAmountMicros = amount001,
            origCurrency = "CNY",
            accountId = qqWalletId,
            accountAmountMicros = amount001,
            accountCurrency = "CNY",
            categoryId = receivedRpCat.id,
            merchant = "护士服用爽了",
            note = "",
            sourceType = CaptureChannel.SCREEN,
            status = TransactionStatus.CONFIRMED
        )
        val qqLog = RawCaptureLogEntity(
            id = 960L,
            channel = CaptureChannel.SCREEN,
            sourcePackage = "com.tencent.mobileqq",
            title = "QQ账单详情页",
            content = "QQ红包\n护士服用爽了的头像\n护士服用爽了\n发送的拼手气红包\n恭喜发财\n¥0.01\n收到的红包已存入余额\n已领取6/18个，共0.06/0.18元\n过客\n0.01 元\n20:56:54",
            capturedAt = baseTime,
            parseStatus = ParseStatus.MATCHED_LOCAL,
            parserUsed = "SCREEN_BILL_DETAIL",
            linkedTransactionId = qqTx.id
        )

        // 1. 同包名手机QQ重开（merchant=发送者, note=""，且 accountHint="QQ钱包"）-> 干净融合，不注入「来自...的红包」或「尾号QQ钱包」
        val qqReopenDraft = ParsedBillDraft(
            type = TransactionType.INCOME,
            origAmountMicros = amount001,
            origCurrency = "CNY",
            accountId = qqWalletId,
            accountHint = "QQ钱包",
            categoryId = receivedRpCat.id,
            categoryName = receivedRpCat.name,
            merchant = "护士服用爽了",
            note = "",
            timestamp = baseTime + 15_000L,
            parserUsed = "SCREEN_BILL_DETAIL"
        )
        val qqReopenMatch = deduplicator.findMatchAndMerge(
            incomingDraft = qqReopenDraft,
            incomingChannel = CaptureChannel.SCREEN,
            incomingSourcePackage = "com.tencent.mobileqq",
            incomingRawText = "QQ账单详情页\nQQ红包\n护士服用爽了\n发送的拼手气红包\n¥0.01\n收到的红包已存入余额\n已领取12/18个，共0.12/0.18元",
            recentTransactions = listOf(qqTx),
            recentLogsByTxId = mapOf(qqTx.id to qqLog),
            accountsById = accountsById,
            categoriesById = categoriesById,
            customWindowMillis = 180_000L,
            allowPlatformShellMerge = true
        )
        assertNotNull(qqReopenMatch)
        assertEquals(qqTx.id, qqReopenMatch!!.existingTransaction.id)
        assertEquals("护士服用爽了", qqReopenMatch.mergedRequest.merchant)
        assertEquals("", qqReopenMatch.mergedRequest.note)

        // 1b. QQ 红包（merchant=发送者, note=""）与正式 QQ 账单详情（merchant="QQ红包", 带单号）互融 -> 保留发送者商户，备注仅补单号不污染
        val qqOrderNo = "QQ202612192056540001"
        val formalQqBillDraft = ParsedBillDraft(
            type = TransactionType.INCOME,
            origAmountMicros = amount001,
            origCurrency = "CNY",
            accountId = qqWalletId,
            accountHint = "QQ钱包",
            categoryId = receivedRpCat.id,
            categoryName = receivedRpCat.name,
            merchant = "QQ红包",
            note = "单号:$qqOrderNo",
            timestamp = baseTime + 20_000L,
            parserUsed = "SCREEN_BILL_DETAIL",
            externalOrderNo = qqOrderNo
        )
        val formalMergeMatch = deduplicator.findMatchAndMerge(
            incomingDraft = formalQqBillDraft,
            incomingChannel = CaptureChannel.SCREEN,
            incomingSourcePackage = "com.tencent.mobileqq",
            incomingRawText = "QQ账单详情页\n账单详情\nQQ红包\n+0.01\n交易单号 $qqOrderNo",
            recentTransactions = listOf(qqTx),
            recentLogsByTxId = mapOf(qqTx.id to qqLog),
            accountsById = accountsById,
            categoriesById = categoriesById,
            customWindowMillis = 180_000L,
            allowPlatformShellMerge = true
        )
        assertNotNull(formalMergeMatch)
        assertEquals("护士服用爽了", formalMergeMatch!!.mergedRequest.merchant)
        assertTrue(formalMergeMatch.mergedRequest.note.contains(qqOrderNo))
        assertFalse(formalMergeMatch.mergedRequest.note.contains("来自"))
        assertFalse(formalMergeMatch.mergedRequest.note.contains("尾号"))

        // 2. 同包名 TIM 重开红包详情（merchant=发送者, note=""）-> 同样命中去重融合且备注保持空
        val timLog = qqLog.copy(id = 961L, sourcePackage = "com.tencent.tim", title = "TIM账单详情页")
        val timReopenMatch = deduplicator.findMatchAndMerge(
            incomingDraft = qqReopenDraft,
            incomingChannel = CaptureChannel.SCREEN,
            incomingSourcePackage = "com.tencent.tim",
            incomingRawText = "TIM账单详情页\nQQ红包\n护士服用爽了\n发送的拼手气红包\n¥0.01\n收到的红包已存入余额",
            recentTransactions = listOf(qqTx),
            recentLogsByTxId = mapOf(qqTx.id to timLog),
            accountsById = accountsById,
            categoriesById = categoriesById,
            customWindowMillis = 180_000L,
            allowPlatformShellMerge = true
        )
        assertNotNull(timReopenMatch)
        assertEquals(qqTx.id, timReopenMatch!!.existingTransaction.id)
        assertEquals("护士服用爽了", timReopenMatch.mergedRequest.merchant)
        assertEquals("", timReopenMatch.mergedRequest.note)

        // 3. 跨钱包隔离（merchant=发送者, note="" 无「红包」字样，无论有/无 existingLog）：微信/支付宝同发送者同金额红包绝不误合并
        val wechatDraft = ParsedBillDraft(
            type = TransactionType.INCOME,
            origAmountMicros = amount001,
            origCurrency = "CNY",
            accountId = wechatWallet.id,
            categoryId = receivedRpCat.id,
            categoryName = receivedRpCat.name,
            merchant = "微信红包",
            note = "来自护士服用爽了的红包",
            timestamp = baseTime + 10_000L,
            parserUsed = "SCREEN_BILL_DETAIL"
        )
        assertNull(
            deduplicator.findMatchAndMerge(
                incomingDraft = wechatDraft,
                incomingChannel = CaptureChannel.SCREEN,
                incomingSourcePackage = "com.tencent.mm",
                incomingRawText = "微信账单详情页\n护士服用爽了的红包\n0.01元\n已存入零钱",
                recentTransactions = listOf(qqTx),
                recentLogsByTxId = mapOf(qqTx.id to qqLog),
                accountsById = accountsById,
                categoriesById = categoriesById,
                customWindowMillis = 180_000L,
                allowPlatformShellMerge = true
            )
        )
        // 即使 existingLog == null（历史无日志记录，仅靠 category="收到红包" + account="QQ钱包"），仍严禁与微信红包跨钱包合并
        assertNull(
            deduplicator.findMatchAndMerge(
                incomingDraft = wechatDraft,
                incomingChannel = CaptureChannel.SCREEN,
                incomingSourcePackage = "com.tencent.mm",
                incomingRawText = "微信账单详情页\n护士服用爽了的红包\n0.01元\n已存入零钱",
                recentTransactions = listOf(qqTx),
                recentLogsByTxId = emptyMap(),
                accountsById = accountsById,
                categoriesById = categoriesById,
                customWindowMillis = 180_000L,
                allowPlatformShellMerge = true
            )
        )

        val alipayDraft = wechatDraft.copy(
            accountId = alipayWallet.id,
            merchant = "支付宝红包"
        )
        assertNull(
            deduplicator.findMatchAndMerge(
                incomingDraft = alipayDraft,
                incomingChannel = CaptureChannel.SCREEN,
                incomingSourcePackage = "com.eg.android.AlipayGphone",
                incomingRawText = "支付宝账单详情页\n护士服用爽了发的红包\n0.01元\n领取成功，已存入余额",
                recentTransactions = listOf(qqTx),
                recentLogsByTxId = mapOf(qqTx.id to qqLog),
                accountsById = accountsById,
                categoriesById = categoriesById,
                customWindowMillis = 180_000L,
                allowPlatformShellMerge = true
            )
        )

        // 4. 不同发送者（小香猪 vs 护士服用爽了，均 note=""）与不同金额（0.02 vs 0.01）绝不误合并
        assertNull(
            deduplicator.findMatchAndMerge(
                incomingDraft = qqReopenDraft.copy(merchant = "小香猪", note = ""),
                incomingChannel = CaptureChannel.SCREEN,
                incomingSourcePackage = "com.tencent.mobileqq",
                incomingRawText = "QQ账单详情页\nQQ红包\n小香猪\n发送的拼手气红包\n¥ 0.01\n收到的红包已存入余额 >",
                recentTransactions = listOf(qqTx),
                recentLogsByTxId = mapOf(qqTx.id to qqLog),
                accountsById = accountsById,
                categoriesById = categoriesById,
                customWindowMillis = 180_000L,
                allowPlatformShellMerge = true
            )
        )
        assertNull(
            deduplicator.findMatchAndMerge(
                incomingDraft = qqReopenDraft.copy(merchant = "小香猪", note = ""),
                incomingChannel = CaptureChannel.SCREEN,
                incomingSourcePackage = "com.tencent.mobileqq",
                incomingRawText = "QQ账单详情页\nQQ红包\n小香猪\n发送的拼手气红包\n¥ 0.01\n收到的红包已存入余额 >",
                recentTransactions = listOf(qqTx),
                recentLogsByTxId = emptyMap(),
                accountsById = accountsById,
                categoriesById = categoriesById,
                customWindowMillis = 180_000L,
                allowPlatformShellMerge = true
            )
        )
        assertNull(
            deduplicator.findMatchAndMerge(
                incomingDraft = qqReopenDraft.copy(origAmountMicros = amount002),
                incomingChannel = CaptureChannel.SCREEN,
                incomingSourcePackage = "com.tencent.mobileqq",
                incomingRawText = "QQ账单详情页\nQQ红包\n护士服用爽了\n发送的拼手气红包\n¥ 0.02\n收到的红包已存入余额",
                recentTransactions = listOf(qqTx),
                recentLogsByTxId = mapOf(qqTx.id to qqLog),
                accountsById = accountsById,
                categoriesById = categoriesById,
                customWindowMillis = 180_000L,
                allowPlatformShellMerge = true
            )
        )
    }

    @Test
    fun supportsUnifiedWeChatAlipayRedPacketSenderMerchantAndBlankMerchantSmsCrossChannelMerge() = runTest {
        DefaultSeedData.ensurePresetCategories(categoryDao)
        val qqWalletId = accountDao.insert(
            AccountEntity(name = "QQ钱包", groupType = AccountGroup.WALLET, currencyCode = "CNY")
        )
        val categoriesById = categoryDao.getAll().associateBy { it.id }
        val accountsById = accountDao.getAll().associateBy { it.id }
        val wechatWallet = accountDao.getByName("微信零钱")!!
        val alipayWallet = accountDao.getByName("支付宝")!!
        val cmbCard = accountDao.getByName("招商信用卡6688")!!
        val receivedRpCat = categoryDao.findByNameAndType("收到红包", TransactionType.INCOME)!!
        val diningCat = categoryDao.findByNameAndType("餐饮美食", TransactionType.EXPENSE)!!
        val otherExpense = categoryDao.findByNameAndType("其他支出", TransactionType.EXPENSE)!!
        val deduplicator = CaptureDeduplicator()
        val baseTime = 1_734_620_000_000L

        // 1. detectRedPacketWallet 覆盖账户名识别（无包名、无日志）且包名优先级最高（不被昵称干扰）
        assertEquals("WECHAT", detectRedPacketWallet("张三", "", "", "", "微信零钱"))
        assertEquals("WECHAT", detectRedPacketWallet("张三", "", "", "", "微信"))
        assertEquals("WECHAT", detectRedPacketWallet("张三", "", "", "", "零钱通"))
        assertEquals("ALIPAY", detectRedPacketWallet("锅王胡师傅", "", "", "", "支付宝"))
        assertEquals("ALIPAY", detectRedPacketWallet("锅王胡师傅", "", "", "", "余额宝"))
        assertEquals("ALIPAY", detectRedPacketWallet("锅王胡师傅", "", "", "", "花呗"))
        assertEquals("QQ", detectRedPacketWallet("小香猪", "", "", "", "QQ钱包"))
        assertEquals("QQ", detectRedPacketWallet("小香猪", "", "", "", "QQ余额"))
        assertEquals("QQ", detectRedPacketWallet("小香猪", "", "", "", "QQ零钱"))
        assertEquals("WECHAT", detectRedPacketWallet("支付宝小助手", "com.tencent.mm", "", "", "支付宝"))
        assertEquals("ALIPAY", detectRedPacketWallet("微信客服", "com.eg.android.AlipayGphone", "", "", "微信零钱"))
        assertEquals("QQ", detectRedPacketWallet("微信好友", "com.tencent.mobileqq", "", "", "微信零钱"))

        // 2. 微信收红包统一契约（merchant="张三", note=""）：正式微信红包账单互融保留发送者与干净备注，无日志下跨钱包/异发送者均严格隔离
        val amount888 = MoneyAmount.parseToMicros("8.88")!!
        val wechatRpTx = TransactionEntity(
            id = 970L,
            type = TransactionType.INCOME,
            timestamp = baseTime,
            origAmountMicros = amount888,
            origCurrency = "CNY",
            accountId = wechatWallet.id,
            accountAmountMicros = amount888,
            accountCurrency = "CNY",
            categoryId = receivedRpCat.id,
            merchant = "张三",
            note = "",
            sourceType = CaptureChannel.SCREEN,
            status = TransactionStatus.CONFIRMED
        )
        val wechatOrderNo = "42000020261220998877"
        val formalWeChatBill = ParsedBillDraft(
            type = TransactionType.INCOME,
            origAmountMicros = amount888,
            origCurrency = "CNY",
            accountId = wechatWallet.id,
            categoryId = receivedRpCat.id,
            categoryName = receivedRpCat.name,
            merchant = "微信红包",
            note = "单号:$wechatOrderNo",
            timestamp = baseTime + 20_000L,
            parserUsed = "SCREEN_BILL_DETAIL",
            externalOrderNo = wechatOrderNo
        )
        val formalWeChatMatch = deduplicator.findMatchAndMerge(
            incomingDraft = formalWeChatBill,
            incomingChannel = CaptureChannel.SCREEN,
            incomingSourcePackage = "com.tencent.mm",
            incomingRawText = "微信账单详情页\n账单详情\n微信红包\n+8.88\n交易单号 $wechatOrderNo",
            recentTransactions = listOf(wechatRpTx),
            recentLogsByTxId = emptyMap(),
            accountsById = accountsById,
            categoriesById = categoriesById,
            customWindowMillis = 180_000L,
            allowPlatformShellMerge = true
        )
        assertNotNull(formalWeChatMatch)
        assertEquals("张三", formalWeChatMatch!!.mergedRequest.merchant)
        assertEquals("单号:$wechatOrderNo", formalWeChatMatch.mergedRequest.note)
        assertFalse(formalWeChatMatch.mergedRequest.note.contains("来自"))
        assertFalse(formalWeChatMatch.mergedRequest.note.contains("尾号"))

        // 无日志下不同发送者（李四 vs 张三）与跨钱包（支付宝/QQ 同发送者张三）均严禁合并
        assertNull(
            deduplicator.findMatchAndMerge(
                incomingDraft = formalWeChatBill.copy(merchant = "李四", note = "", externalOrderNo = ""),
                incomingChannel = CaptureChannel.SCREEN,
                incomingSourcePackage = "com.tencent.mm",
                incomingRawText = "微信账单详情页\n李四的红包\n8.88元\n已存入零钱",
                recentTransactions = listOf(wechatRpTx),
                recentLogsByTxId = emptyMap(),
                accountsById = accountsById,
                categoriesById = categoriesById,
                customWindowMillis = 180_000L,
                allowPlatformShellMerge = true
            )
        )
        assertNull(
            deduplicator.findMatchAndMerge(
                incomingDraft = formalWeChatBill.copy(accountId = alipayWallet.id, merchant = "张三", note = "", externalOrderNo = ""),
                incomingChannel = CaptureChannel.SCREEN,
                incomingSourcePackage = "com.eg.android.AlipayGphone",
                incomingRawText = "支付宝账单详情页\n张三发的红包\n8.88元\n领取成功，已存入余额",
                recentTransactions = listOf(wechatRpTx),
                recentLogsByTxId = emptyMap(),
                accountsById = accountsById,
                categoriesById = categoriesById,
                customWindowMillis = 180_000L,
                allowPlatformShellMerge = true
            )
        )
        assertNull(
            deduplicator.findMatchAndMerge(
                incomingDraft = formalWeChatBill.copy(accountId = qqWalletId, merchant = "张三", note = "", externalOrderNo = ""),
                incomingChannel = CaptureChannel.SCREEN,
                incomingSourcePackage = "com.tencent.mobileqq",
                incomingRawText = "QQ账单详情页\nQQ红包\n张三发送的红包\n¥8.88\n收到的红包已存入余额",
                recentTransactions = listOf(wechatRpTx),
                recentLogsByTxId = emptyMap(),
                accountsById = accountsById,
                categoriesById = categoriesById,
                customWindowMillis = 180_000L,
                allowPlatformShellMerge = true
            )
        )

        // 3. 空商户银行短信（merchant=""）+ 具体商户屏幕/通知（"Apple" / "Starbucks"）双向跨渠道融合均正常升级真实商户与真实银行卡
        val amount38 = MoneyAmount.parseToMicros("38.00")!!
        val blankSmsTx = TransactionEntity(
            id = 971L,
            type = TransactionType.EXPENSE,
            timestamp = baseTime + 600_000L,
            origAmountMicros = amount38,
            origCurrency = "CNY",
            accountId = cmbCard.id,
            accountAmountMicros = amount38,
            accountCurrency = "CNY",
            categoryId = otherExpense.id,
            merchant = "",
            note = "【招商银行】您尾号6688信用卡消费人民币38.00元",
            sourceType = CaptureChannel.SMS,
            status = TransactionStatus.PENDING
        )
        val blankSmsLog = RawCaptureLogEntity(
            id = 971L,
            channel = CaptureChannel.SMS,
            sourcePackage = "95555",
            title = "短信 (95555)",
            content = "【招商银行】您尾号6688信用卡消费人民币38.00元",
            capturedAt = baseTime + 600_000L,
            parseStatus = ParseStatus.MATCHED_LOCAL,
            parserUsed = "LOCAL_RULE",
            linkedTransactionId = blankSmsTx.id
        )
        val starbucksScreenDraft = ParsedBillDraft(
            type = TransactionType.EXPENSE,
            origAmountMicros = amount38,
            origCurrency = "CNY",
            accountId = wechatWallet.id,
            categoryId = diningCat.id,
            categoryName = diningCat.name,
            merchant = "Starbucks",
            note = "拿铁",
            timestamp = baseTime + 610_000L,
            parserUsed = "SCREEN_PAY_SUCCESS"
        )
        val smsThenScreen = deduplicator.findMatchAndMerge(
            incomingDraft = starbucksScreenDraft,
            incomingChannel = CaptureChannel.SCREEN,
            incomingSourcePackage = "com.tencent.mm",
            incomingRawText = "微信支付成功页\n支付成功\nStarbucks\n¥38.00",
            recentTransactions = listOf(blankSmsTx),
            recentLogsByTxId = mapOf(blankSmsTx.id to blankSmsLog),
            accountsById = accountsById,
            categoriesById = categoriesById
        )
        assertNotNull(smsThenScreen)
        assertEquals("Starbucks", smsThenScreen!!.mergedRequest.merchant)
        assertEquals(cmbCard.id, smsThenScreen.mergedRequest.accountId)
        assertEquals(diningCat.id, smsThenScreen.mergedRequest.categoryId)

        // 反向：先有具体商户屏幕记录（"Apple"），后到空商户银行短信 -> 保留 "Apple" 且升级为招商信用卡6688
        val appleScreenTx = TransactionEntity(
            id = 972L,
            type = TransactionType.EXPENSE,
            timestamp = baseTime + 800_000L,
            origAmountMicros = amount38,
            origCurrency = "CNY",
            accountId = alipayWallet.id,
            accountAmountMicros = amount38,
            accountCurrency = "CNY",
            categoryId = diningCat.id,
            merchant = "Apple",
            note = "App Store",
            sourceType = CaptureChannel.SCREEN,
            status = TransactionStatus.PENDING
        )
        val blankSmsDraft = ParsedBillDraft(
            type = TransactionType.EXPENSE,
            origAmountMicros = amount38,
            origCurrency = "CNY",
            accountId = cmbCard.id,
            accountHint = "6688",
            categoryId = otherExpense.id,
            categoryName = otherExpense.name,
            merchant = "",
            note = "【招商银行】您尾号6688信用卡消费人民币38.00元",
            timestamp = baseTime + 808_000L,
            parserUsed = "LOCAL_RULE"
        )
        val screenThenSms = deduplicator.findMatchAndMerge(
            incomingDraft = blankSmsDraft,
            incomingChannel = CaptureChannel.SMS,
            incomingSourcePackage = "95555",
            incomingRawText = blankSmsDraft.note,
            recentTransactions = listOf(appleScreenTx),
            accountsById = accountsById,
            categoriesById = categoriesById
        )
        assertNotNull(screenThenSms)
        assertEquals("Apple", screenThenSms!!.mergedRequest.merchant)
        assertEquals(cmbCard.id, screenThenSms.mergedRequest.accountId)
    }
}
