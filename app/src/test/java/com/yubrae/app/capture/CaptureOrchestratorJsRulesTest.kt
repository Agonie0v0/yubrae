package com.yubrae.app.capture

import com.yubrae.app.capture.rules.JsRuleBundleLoader
import com.yubrae.app.capture.rules.JsRuleSource
import com.yubrae.app.capture.rules.SandboxedJsRuleEngine
import com.yubrae.app.capture.screen.ScreenBillParser
import com.yubrae.app.capture.screen.ScreenSnapshot
import com.yubrae.app.core.contract.CaptureInput
import com.yubrae.app.core.model.MoneyAmount
import com.yubrae.app.data.db.AccountAliasEntity
import com.yubrae.app.data.db.AccountEntity
import com.yubrae.app.data.db.AccountGroup
import com.yubrae.app.data.db.AliasMatchType
import com.yubrae.app.data.db.CaptureChannel
import com.yubrae.app.data.db.DefaultSeedData
import com.yubrae.app.data.db.ParseRuleEntity
import com.yubrae.app.data.db.ParseStatus
import com.yubrae.app.data.db.TransactionType
import com.yubrae.app.data.prefs.AppSettings
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

class CaptureOrchestratorJsRulesTest {

    private lateinit var accountDao: FakeAccountDao
    private lateinit var aliasDao: FakeAccountAliasDao
    private lateinit var categoryDao: FakeCategoryDao
    private lateinit var ruleDao: FakeParseRuleDao
    private lateinit var transactionDao: FakeTransactionDao
    private lateinit var rawLogDao: FakeRawCaptureLogDao
    private lateinit var ledgerService: FakeLedgerService
    private lateinit var jsRuleEngine: SandboxedJsRuleEngine
    private var currentSettings = AppSettings(floatingConfirmEnabled = false)

    @Before
    fun setup() = runTest {
        accountDao = FakeAccountDao()
        aliasDao = FakeAccountAliasDao()
        categoryDao = FakeCategoryDao()
        ruleDao = FakeParseRuleDao()
        transactionDao = FakeTransactionDao()
        rawLogDao = FakeRawCaptureLogDao()
        ledgerService = FakeLedgerService(accountDao, transactionDao, categoryDao)
        currentSettings = AppSettings(
            floatingConfirmEnabled = false,
            jsRulesEnabled = true,
            jsOcrFallbackEnabled = true,
            jsCategoryFallbackEnabled = true
        )

        CaptureTestFixtures.seedFixtures(accountDao, aliasDao, categoryDao, ruleDao)
        DefaultSeedData.ensureAccountsAndTransitCard(accountDao, aliasDao)
        DefaultSeedData.ensurePresetCategories(categoryDao)

        val cmbDebitId = accountDao.insert(
            AccountEntity(name = "招商银行储蓄卡", groupType = AccountGroup.DEBIT, currencyCode = "CNY")
        )
        aliasDao.insert(
            AccountAliasEntity(
                accountId = cmbDebitId,
                matchType = AliasMatchType.CARD_LAST4,
                pattern = "1234",
                priority = 60
            )
        )

        val assetZip = locateProjectFile("app/src/main/assets/rules/builtin_rules.zip")
        val bundle = JsRuleBundleLoader.loadFromZipFile(
            file = assetZip,
            source = JsRuleSource.BUILTIN,
            version = "2026.11.26.1"
        ).getOrThrow()
        jsRuleEngine = SandboxedJsRuleEngine().apply { updateBundle(bundle) }
    }

    private fun buildOrchestrator(): CaptureOrchestrator {
        return CaptureOrchestrator(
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
            jsRuleEngine = jsRuleEngine
        )
    }

    @Test
    fun partialRefundUsesSettledAmountEvenWithJsEnabled() = runTest {
        val orchestrator = buildOrchestrator()
        val input = CaptureInput(
            channel = CaptureChannel.SMS, sourcePackage = "95555", title = "短信 (95555)",
            content = "【招商银行】您账户1234于03月15日12:30在星巴克支付100.00元，退款到账20.00元",
            timestamp = 1_773_550_000_000L
        )
        val refund = orchestrator.handleIncomingCapture(input, showFloatingPrompt = false)
        assertEquals(ParseStatus.MATCHED_LOCAL, refund.status)
        assertEquals(TransactionType.INCOME, refund.draft?.type)
        assertEquals(200_000L, refund.draft?.origAmountMicros)
        assertEquals("购物退款", refund.draft?.categoryName)
        val waiting = input.copy(content = "微信支付：退款成功 88.00元，预计3个工作日到账")
        assertEquals(ParseStatus.IGNORED, orchestrator.handleIncomingCapture(waiting, false).status)
        assertEquals(1, transactionDao.getAll().size)
    }

    @Test
    fun enforcesFourTierPriorityCustomRegexOverJsOverBuiltInRegexOverHeuristic() = runTest {
        val orchestrator = buildOrchestrator()
        val now = 1_773_550_000_000L

        val cmbSms = CaptureInput(
            channel = CaptureChannel.SMS,
            sourcePackage = "95555",
            title = "短信 (95555)",
            content = "【招商银行】您账户1234于03月15日12:30在星巴克支付35.00元",
            timestamp = now
        )
        // 为该短信补充一条匹配的内置规则，以验证优先级顺序
        val builtInSmsRuleId = ruleDao.insert(
            ParseRuleEntity(
                name = "内置招行消费补充正则",
                sourcePackage = "*",
                channelType = "SMS",
                regexPattern = "您账户(\\d{4})于.*?在(.*?)支付([0-9]+\\.[0-9]{2})元",
                transactionType = TransactionType.EXPENSE,
                amountGroup = 3,
                merchantGroup = 2,
                accountHintGroup = 1,
                defaultCurrency = "CNY",
                defaultCategoryName = "餐饮美食",
                priority = 95,
                isBuiltIn = true
            )
        )

        // 1. 用户自定义正则（即使 priority 更低）优先于 JS 规则与内置正则
        val customRuleId = ruleDao.insert(
            ParseRuleEntity(
                name = "用户自定义招行专享规则",
                sourcePackage = "*",
                channelType = "SMS",
                regexPattern = "您账户(\\d{4})于.*?在(.*?)支付([0-9]+\\.[0-9]{2})元",
                transactionType = TransactionType.EXPENSE,
                amountGroup = 3,
                merchantGroup = 2,
                accountHintGroup = 1,
                defaultCurrency = "CNY",
                defaultCategoryName = "咖啡茶饮",
                priority = 10,
                isBuiltIn = false
            )
        )
        val rCustom = orchestrator.handleIncomingCapture(cmbSms, showFloatingPrompt = false)
        assertEquals(ParseStatus.MATCHED_LOCAL, rCustom.status)
        assertEquals("LOCAL_RULE:用户自定义招行专享规则", rCustom.draft?.parserUsed)

        // 2. 删除用户自定义正则后，JS 规则优先于内置正则
        ruleDao.deleteById(customRuleId)
        val rJs = orchestrator.handleIncomingCapture(
            cmbSms.copy(timestamp = now + 120_000L),
            showFloatingPrompt = false
        )
        assertEquals(ParseStatus.MATCHED_LOCAL, rJs.status)
        assertTrue("Expected JS rule to win over built-in regex, got: ${rJs.draft?.parserUsed}", rJs.draft?.parserUsed?.startsWith("BUILTIN_JS:") == true)

        // 3. 关闭 JS 规则开关后，回退到内置正则
        currentSettings = currentSettings.copy(jsRulesEnabled = false)
        val rBuiltIn = orchestrator.handleIncomingCapture(
            cmbSms.copy(timestamp = now + 240_000L),
            showFloatingPrompt = false
        )
        assertEquals(ParseStatus.MATCHED_LOCAL, rBuiltIn.status)
        assertEquals("LOCAL_RULE:内置招行消费补充正则", rBuiltIn.draft?.parserUsed)

        // 4. 清除全部显式规则且 JS 关闭（或 JS 未命中）时，降级到本地启发式解析
        ruleDao.deleteById(builtInSmsRuleId)
        val heuristicInput = CaptureInput(
            channel = CaptureChannel.SHARE,
            sourcePackage = "share",
            title = "消费提醒",
            content = "刚刚在路口便利店扣款12.50元，余额80.00元",
            timestamp = now + 360_000L
        )
        val rHeuristic = orchestrator.handleIncomingCapture(heuristicInput, showFloatingPrompt = false)
        assertEquals(ParseStatus.MATCHED_LOCAL, rHeuristic.status)
        assertEquals("LOCAL_HEURISTIC", rHeuristic.draft?.parserUsed)
    }

    @Test
    fun persistsDualAccountTransferAndDegradesGracefullyWhenTargetMissingOrConflicting() = runTest {
        val orchestrator = buildOrchestrator()
        val now = 1_773_560_000_000L
        val cmbDebit = accountDao.getByName("招商银行储蓄卡")!!
        val cmbCredit = accountDao.getByName("招商信用卡6688")!!

        // 1. 双账户解析齐全：储蓄卡 1234 -> 信用卡 6688 正常落库为 TRANSFER
        val validTransferSms = CaptureInput(
            channel = CaptureChannel.SMS,
            sourcePackage = "95555",
            title = "短信 (95555)",
            content = "【招商银行】您账户1234于03月15日12:30向尾号为6688的信用卡还款人民币2000.00元，余额8000.00元。",
            timestamp = now
        )
        val validRes = orchestrator.handleIncomingCapture(validTransferSms, showFloatingPrompt = false)
        assertEquals(ParseStatus.MATCHED_LOCAL, validRes.status)
        val validTx = transactionDao.getById(validRes.transactionId!!)!!
        assertEquals(TransactionType.TRANSFER, validTx.type)
        assertEquals(cmbDebit.id, validTx.accountId)
        assertEquals(cmbCredit.id, validTx.toAccountId)
        assertEquals(MoneyAmount.parseToMicros("2000.00"), validTx.origAmountMicros)

        // 2. 目标账户缺失（不存在尾号 9999 与光大银行账户）-> 优雅降级为 EXPENSE 且附注 [转入:...]，不丢单
        val missingTargetSms = CaptureInput(
            channel = CaptureChannel.SMS,
            sourcePackage = "95595",
            title = "短信 (95595)",
            content = "【光大银行】光大卡尾号9999还款100.00美元，可用额度为4900.00美元，此卡本期美元账单已还清。",
            timestamp = now + 120_000L
        )
        val missingRes = orchestrator.handleIncomingCapture(missingTargetSms, showFloatingPrompt = false)
        assertEquals(ParseStatus.MATCHED_LOCAL, missingRes.status)
        val missingTx = transactionDao.getById(missingRes.transactionId!!)!!
        assertEquals(TransactionType.EXPENSE, missingTx.type)
        assertNull(missingTx.toAccountId)
        assertTrue(
            "Expected degraded note to contain [转入:光大银行信用卡(9999)], got: ${missingTx.note}",
            missingTx.note.contains("[转入:光大银行信用卡(9999)]")
        )

        // 3. 源账户与目标账户冲突（同一账户 6688 转 6688 且 accountHint 非空）-> 优雅降级为 EXPENSE 不丢单
        val conflictSms = CaptureInput(
            channel = CaptureChannel.SMS,
            sourcePackage = "95555",
            title = "短信 (95555)",
            content = "【招商银行】您账户6688于03月15日12:30向尾号为6688的信用卡还款人民币500.00元，余额1000.00元。",
            timestamp = now + 240_000L
        )
        val conflictRes = orchestrator.handleIncomingCapture(conflictSms, showFloatingPrompt = false)
        assertEquals(ParseStatus.MATCHED_LOCAL, conflictRes.status)
        val conflictTx = transactionDao.getById(conflictRes.transactionId!!)!!
        assertEquals(TransactionType.EXPENSE, conflictTx.type)
        assertNull(conflictTx.toAccountId)
        assertTrue(conflictTx.note.contains("[转入:招商银行信用卡(6688)]"))

        // 4. 目标账户已命中但仅存在单一账户（即使 accountHint 为空也无法选出第二账户）-> 优雅降级为 EXPENSE
        val singleAccountDao = FakeAccountDao()
        val onlyPocketId = singleAccountDao.insert(
            AccountEntity(name = "支付宝小荷包", groupType = AccountGroup.WALLET, currencyCode = "CNY")
        )
        val singleAliasDao = FakeAccountAliasDao().apply {
            insert(AccountAliasEntity(accountId = onlyPocketId, matchType = AliasMatchType.KEYWORD, pattern = "小荷包", priority = 80))
        }
        val singleTxDao = FakeTransactionDao()
        val singleOrchestrator = CaptureOrchestrator(
            rawCaptureLogDao = FakeRawCaptureLogDao(),
            accountAliasDao = singleAliasDao,
            parseRuleDao = FakeParseRuleDao(),
            accountDao = singleAccountDao,
            categoryDao = categoryDao,
            transactionDao = singleTxDao,
            ledgerService = FakeLedgerService(singleAccountDao, singleTxDao, categoryDao),
            settingsProvider = { currentSettings },
            jsRuleEngine = jsRuleEngine
        )
        val singleAccountNotice = CaptureInput(
            channel = CaptureChannel.NOTIFICATION,
            sourcePackage = "com.eg.android.AlipayGphone",
            title = "支付宝小荷包自动攒执行成功",
            content = "已从支付宝余额成功转入50.00元",
            timestamp = now + 360_000L
        )
        val singleRes = singleOrchestrator.handleIncomingCapture(singleAccountNotice, showFloatingPrompt = false)
        assertEquals(ParseStatus.MATCHED_LOCAL, singleRes.status)
        val singleTx = singleTxDao.getById(singleRes.transactionId!!)!!
        assertEquals(TransactionType.EXPENSE, singleTx.type)
        assertEquals(onlyPocketId, singleTx.accountId)
        assertNull(singleTx.toAccountId)
        assertTrue(singleTx.note.contains("[转入:支付宝小荷包]"))
    }

    @Test
    fun fallsBackToJsOcrWhenScreenBillParserMissesAndRespectsFallbackToggle() = runTest {
        val orchestrator = buildOrchestrator()
        val now = 1_773_570_000_000L
        val screenLines = listOf(
            "交易详情",
            "瑞幸咖啡",
            "-19.90",
            "当前状态",
            "交易成功",
            "商户全称",
            "瑞幸咖啡有限公司",
            "交易时间",
            "2026-03-15 12:30:00",
            "付款方式",
            "数字人民币钱包(0012) ￥19.90",
            "查看更多"
        )
        val snapshot = ScreenSnapshot(
            packageName = "cn.gov.pbc.dcep",
            className = "com.dcep.wallet.TradeDetailActivity",
            texts = screenLines,
            capturedAtMillis = now
        )

        // 1. 确认原生 ScreenBillParser 未覆盖该包名（draft == null 且 ignoredReason 为空）
        val nativeOutcome = ScreenBillParser().parse(snapshot)
        assertNull(nativeOutcome.draft)
        assertEquals("", nativeOutcome.ignoredReason)

        // 2. CaptureOrchestrator 自动降级至 JS OCR 规则并落库
        val fallbackRes = orchestrator.handleScreenCapture(snapshot, nativeOutcome)
        assertEquals(ParseStatus.MATCHED_LOCAL, fallbackRes.status)
        assertNotNull(fallbackRes.transactionId)
        assertTrue(fallbackRes.draft?.parserUsed?.startsWith("BUILTIN_JS:") == true)
        val savedTx = transactionDao.getById(fallbackRes.transactionId!!)!!
        assertEquals(TransactionType.EXPENSE, savedTx.type)
        assertEquals(MoneyAmount.parseToMicros("19.90"), savedTx.origAmountMicros)
        assertEquals("瑞幸咖啡", savedTx.merchant)

        // 3. 关闭 jsOcrFallbackEnabled 后不再降级 JS OCR
        currentSettings = currentSettings.copy(jsOcrFallbackEnabled = false)
        val disabledRes = orchestrator.handleScreenCapture(
            snapshot.copy(capturedAtMillis = now + 180_000L),
            nativeOutcome
        )
        assertEquals(ParseStatus.IGNORED, disabledRes.status)
    }

    @Test
    fun testParseText_supportsNotificationSmsAndScreenChannels() = runTest {
        val orchestrator = buildOrchestrator()

        // 1. NOTIFICATION 通道
        val noticeResult = orchestrator.testParseText(
            title = "【美团月付】成功支付36.50元",
            content = "您在美团外卖下单消费36.50元",
            sourcePackage = "com.sankuai.meituan",
            allowLlm = false,
            channel = CaptureChannel.NOTIFICATION
        )
        assertTrue(noticeResult.isSuccess)
        val noticeDraft = noticeResult.getOrNull()
        assertNotNull(noticeDraft)
        assertEquals(MoneyAmount.parseToMicros("36.50"), noticeDraft!!.origAmountMicros)
        assertTrue(noticeDraft.parserUsed.startsWith("BUILTIN_JS:"))

        // 2. SMS 通道
        val smsResult = orchestrator.testParseText(
            title = "短信 (95555)",
            content = "【招商银行】您账户1234于03月15日12:30在星巴克支付35.00元",
            sourcePackage = "95555",
            allowLlm = false,
            channel = CaptureChannel.SMS
        )
        assertTrue(smsResult.isSuccess)
        val smsDraft = smsResult.getOrNull()
        assertNotNull(smsDraft)
        assertEquals(MoneyAmount.parseToMicros("35.00"), smsDraft!!.origAmountMicros)
        assertEquals("星巴克", smsDraft.merchant)
        assertTrue(smsDraft.parserUsed.startsWith("BUILTIN_JS:"))

        // 3. SCREEN 通道（原生 ScreenBillParser 未命中 -> 降级 JS OCR）
        val screenResult = orchestrator.testParseText(
            title = "数字人民币",
            content = """
                交易详情
                瑞幸咖啡
                -19.90
                当前状态
                交易成功
                商户全称
                瑞幸咖啡有限公司
                交易时间
                2026-03-15 12:30:00
                付款方式
                数字人民币钱包(0012) ￥19.90
                查看更多
            """.trimIndent(),
            sourcePackage = "cn.gov.pbc.dcep",
            allowLlm = false,
            channel = CaptureChannel.SCREEN
        )
        assertTrue(screenResult.isSuccess)
        val screenDraft = screenResult.getOrNull()
        assertNotNull(screenDraft)
        assertEquals(MoneyAmount.parseToMicros("19.90"), screenDraft!!.origAmountMicros)
        assertEquals("瑞幸咖啡", screenDraft.merchant)
        assertTrue(screenDraft.parserUsed.startsWith("BUILTIN_JS:"))
    }

    @Test
    fun handleExternalBillRecord_supportsFullContractTransferCategoryMappingCurrencyTagsAndOrderDedup() = runTest {
        val recordedRequests = mutableListOf<com.yubrae.app.core.contract.RecordTransactionRequest>()
        var capturedSourceBadge = ""
        val recordingLedger = object : com.yubrae.app.core.contract.LedgerService by ledgerService {
            override suspend fun saveTransaction(
                request: com.yubrae.app.core.contract.RecordTransactionRequest
            ): Result<com.yubrae.app.data.db.TransactionEntity> {
                recordedRequests.add(request)
                return ledgerService.saveTransaction(request)
            }
        }
        val orchestrator = CaptureOrchestrator(
            rawCaptureLogDao = rawLogDao,
            accountAliasDao = aliasDao,
            parseRuleDao = ruleDao,
            accountDao = accountDao,
            categoryDao = categoryDao,
            transactionDao = transactionDao,
            ledgerService = recordingLedger,
            localRuleParser = LocalRuleParser(),
            llmBillParser = LlmBillParser(OkHttpClient()),
            deduplicator = CaptureDeduplicator(),
            settingsProvider = { currentSettings },
            richFloatingPromptLauncher = { _, _, _, _, _, badge, _ -> capturedSourceBadge = badge },
            jsRuleEngine = jsRuleEngine
        )
        val now = 1_773_600_000_000L
        val cmbDebit = accountDao.getByName("招商银行储蓄卡")!!
        val cmbCredit = accountDao.getByName("招商信用卡6688")!!

        // 1. 全字段支出：AutoAccounting 分类映射("早餐"->"三餐外食")、多分隔符 tags + 自动标签合并、币种别名规范化("RMB"->"CNY")、单号/优惠/手续费、不重复拼接备注
        currentSettings = currentSettings.copy(floatingConfirmEnabled = true)
        val expRes = orchestrator.handleExternalBillRecord(
            channel = CaptureChannel.AUTO_ACCOUNTING,
            sourcePackage = "com.jingdong.app.mall",
            type = TransactionType.EXPENSE,
            origAmountMicros = MoneyAmount.parseToMicros("38.50")!!,
            origCurrency = "RMB",
            accountNameOrHint = "招商银行储蓄卡(1234)",
            categoryName = "早餐",
            merchant = "京东自营早餐铺",
            note = "你有一笔38.50元的扣款，买豆浆油条 https://jd.cn/x",
            timestamp = now,
            showFloatingPrompt = true,
            tags = "#刚需 早餐打卡|报销",
            shopItem = "有机豆浆套餐",
            externalOrderNo = "EXT_ORDER_20261203_001",
            feeMicros = MoneyAmount.parseToMicros("1.00")!!,
            discountMicros = MoneyAmount.parseToMicros("3.50")!!,
            sourceBadge = "AutoAccounting"
        )
        assertEquals(ParseStatus.MATCHED_LOCAL, expRes.status)
        assertEquals("AutoAccounting", capturedSourceBadge)
        val expReq = recordedRequests.last()
        assertEquals(MoneyAmount.parseToMicros("1.00")!!, expReq.feeAmountMicros)
        assertEquals(MoneyAmount.parseToMicros("3.50")!!, expReq.discountAmountMicros)
        val expTx = transactionDao.getById(expRes.transactionId!!)!!
        assertEquals(TransactionType.EXPENSE, expTx.type)
        assertEquals("CNY", expTx.origCurrency)
        assertEquals(cmbDebit.id, expTx.accountId)
        assertEquals("三餐外食", categoryDao.getById(expTx.categoryId!!)!!.name)
        assertTrue("Expected shopItem in note: ${expTx.note}", expTx.note.contains("有机豆浆套餐"))
        assertTrue("Expected orderNo in note: ${expTx.note}", expTx.note.contains("EXT_ORDER_20261203_001"))
        assertTrue("Note must strip URL: ${expTx.note}", !expTx.note.contains("https://"))
        val expTags = com.yubrae.app.data.db.TagTextCodec.parse(expTx.tags)
        assertTrue("Expected user tags & auto 京东 tag, got $expTags", expTags.containsAll(listOf("刚需", "早餐打卡", "报销", "京东")))

        // 1b. 同外部单号重复推送 -> 强单号防重
        val dupRes = orchestrator.handleExternalBillRecord(
            channel = CaptureChannel.AUTO_ACCOUNTING,
            sourcePackage = "com.jingdong.app.mall",
            type = TransactionType.EXPENSE,
            origAmountMicros = MoneyAmount.parseToMicros("38.50")!!,
            origCurrency = "CNY",
            accountNameOrHint = "招商银行储蓄卡(1234)",
            categoryName = "早餐",
            merchant = "京东自营早餐铺",
            note = "重复推送",
            timestamp = now + 10_000L,
            showFloatingPrompt = false,
            externalOrderNo = "EXT_ORDER_20261203_001"
        )
        assertEquals(ParseStatus.MERGED_DEDUP, dupRes.status)
        assertEquals(expTx.id, dupRes.transactionId)

        // 2. 外部转账（双向包含 + CARD_LAST4）：保留 TRANSFER 语义不再降级为支出
        val transferRes = orchestrator.handleExternalBillRecord(
            channel = CaptureChannel.AUTO_ACCOUNTING,
            sourcePackage = "com.qianji.app",
            type = TransactionType.TRANSFER,
            origAmountMicros = MoneyAmount.parseToMicros("1500.00")!!,
            origCurrency = "人民币",
            accountNameOrHint = "招行尾号1234储蓄卡",
            toAccountNameOrHint = "招商银行信用卡(6688)",
            categoryName = "购物",
            merchant = "信用卡还款",
            note = "还本月账单",
            timestamp = now + 120_000L,
            showFloatingPrompt = false,
            sourceBadge = "钱迹协议"
        )
        assertEquals(ParseStatus.MATCHED_LOCAL, transferRes.status)
        val transferTx = transactionDao.getById(transferRes.transactionId!!)!!
        assertEquals(TransactionType.TRANSFER, transferTx.type)
        assertNull(transferTx.categoryId)
        assertEquals("", transferRes.draft?.categoryName)
        assertEquals(cmbDebit.id, transferTx.accountId)
        assertEquals(cmbCredit.id, transferTx.toAccountId)
        assertEquals("CNY", transferTx.origCurrency)

        // 3. 垃圾币种不造脏币种，优雅回退账户/本位币；AutoAccounting "公交地铁" 映射为 "地铁公交"
        val badCurRes = orchestrator.handleExternalBillRecord(
            channel = CaptureChannel.AUTO_ACCOUNTING,
            sourcePackage = "external",
            type = TransactionType.EXPENSE,
            origAmountMicros = MoneyAmount.parseToMicros("4.00")!!,
            origCurrency = "GARBAGE_COIN",
            accountNameOrHint = "微信零钱",
            categoryName = "公交地铁",
            merchant = "深圳地铁",
            note = "深圳地铁",
            timestamp = now + 240_000L,
            showFloatingPrompt = false
        )
        assertEquals(ParseStatus.MATCHED_LOCAL, badCurRes.status)
        val badCurTx = transactionDao.getById(badCurRes.transactionId!!)!!
        assertEquals("CNY", badCurTx.origCurrency)
        assertEquals("地铁公交", categoryDao.getById(badCurTx.categoryId!!)!!.name)
        assertEquals("Note must not mechanically duplicate merchant", "", badCurTx.note)
    }

    @Test
    fun externalBroadHintsUseItemDetailsAndKeepExplicitChoices() = runTest {
        val orchestrator = buildOrchestrator()
        var now = 1_773_600_000_000L
        suspend fun capture(category: String, merchant: String, item: String): String? {
            now += 180_000L
            val result = orchestrator.handleExternalBillRecord(
                type = TransactionType.EXPENSE, origAmountMicros = 100_000L, origCurrency = "CNY",
                accountNameOrHint = "微信零钱", categoryName = category, merchant = merchant,
                shopItem = item, note = "", timestamp = now
            )
            assertEquals(ParseStatus.MATCHED_LOCAL, result.status)
            return result.draft?.categoryName
        }
        assertEquals("宠物口粮", capture("购物", "淘宝", "幼猫粮"))
        assertEquals("药品保健", capture("医疗", "康健药房", "维生素"))
        assertEquals("数码家电", capture("电器数码", "优选店", ""))
        assertEquals("日用购物", capture("购物", "惠选门店", ""))
        assertEquals("网购百货", capture("日用购物/网购百货", "淘宝", "幼猫粮"))
        assertEquals("打车", capture("交通出行/网约打车", "淘宝", "网购"))
        categoryDao.clearAll()
        assertEquals("", capture("购物", "超市", ""))
    }

    @Test
    fun externalTransferRequiresTwoResolvedDistinctAccounts() = runTest {
        val orchestrator = buildOrchestrator()
        for ((source, target) in listOf(null to "支付宝", "未知账户" to "支付宝", "微信零钱" to "微信零钱", "支付宝" to null)) {
            val result = orchestrator.handleExternalBillRecord(
                type = TransactionType.TRANSFER, origAmountMicros = 200_000L, origCurrency = "CNY",
                accountNameOrHint = source, toAccountNameOrHint = target, categoryName = null,
                merchant = "", note = "", timestamp = 1_773_600_000_000L
            )
            assertEquals(ParseStatus.FAILED, result.status)
        }
        assertTrue(transactionDao.getAll().isEmpty())
    }

    @Test
    fun orderIdsAreComparedAsWholeTokensAndRefundsStaySeparateFromPayments() = runTest {
        val orchestrator = buildOrchestrator()
        var now = 1_773_600_000_000L
        suspend fun capture(order: String, type: String) = orchestrator.handleExternalBillRecord(
            type = type, origAmountMicros = 230_000L, origCurrency = "CNY", accountNameOrHint = "微信零钱",
            categoryName = if (type == TransactionType.EXPENSE) "三餐外食" else "购物退款",
            merchant = "私房小馆", note = "", timestamp = now, externalOrderNo = order
        )
        val order = "BUY202603159987"
        val split = capture("$order-1", TransactionType.EXPENSE)
        now += 180_000L
        val payment = capture(order, TransactionType.EXPENSE)
        val refund = capture(order, TransactionType.INCOME)
        assertEquals(ParseStatus.MATCHED_LOCAL, split.status)
        assertEquals(ParseStatus.MATCHED_LOCAL, payment.status)
        assertEquals(ParseStatus.MATCHED_LOCAL, refund.status)
        assertEquals(payment.transactionId, capture(order, TransactionType.EXPENSE).transactionId)
        assertEquals(refund.transactionId, capture(order, TransactionType.INCOME).transactionId)
        assertEquals(3, transactionDao.getAll().size)
    }

    @Test
    fun awaitsColdStartCloudRuleRepositoryBeforeParsingAndSupportsShareChannelJs() = runTest {
        val assetZipBytes = locateProjectFile("app/src/main/assets/rules/builtin_rules.zip").readBytes()
        val tempDir = java.nio.file.Files.createTempDirectory("kairo-coldstart-test").toFile()
        try {
            // 构造尚未 initialize() 的冷启动 CloudRuleRepository
            val coldRepo = com.yubrae.app.capture.rules.CloudRuleRepository(
                storageDir = tempDir,
                okHttpClient = OkHttpClient(),
                builtinZipProvider = { assetZipBytes }
            )
            assertNull("Bundle should start null before cold-start await", coldRepo.ruleEngine.currentBundle())

            val coldOrchestrator = CaptureOrchestrator(
                rawCaptureLogDao = rawLogDao,
                accountAliasDao = aliasDao,
                parseRuleDao = ruleDao,
                accountDao = accountDao,
                categoryDao = categoryDao,
                transactionDao = transactionDao,
                ledgerService = ledgerService,
                settingsProvider = { currentSettings },
                jsRuleEngine = coldRepo.ruleEngine
            )

            // 1. 首次收到短信时自动等待初始化完成并直接命中 JS 规则
            val coldSms = CaptureInput(
                channel = CaptureChannel.SMS,
                sourcePackage = "95555",
                title = "短信 (95555)",
                content = "【招商银行】您账户1234于03月15日12:30在星巴克支付35.00元",
                timestamp = 1_773_650_000_000L
            )
            val coldRes = coldOrchestrator.handleIncomingCapture(coldSms, showFloatingPrompt = false)
            assertEquals(ParseStatus.MATCHED_LOCAL, coldRes.status)
            assertTrue("Expected cold-start JS match, got: ${coldRes.draft?.parserUsed}", coldRes.draft?.parserUsed?.startsWith("BUILTIN_JS:") == true)
            assertNotNull(coldRepo.ruleEngine.currentBundle())

            // 2. SHARE 分享文本也可按需命中 JS 短信规则
            val shareSms = CaptureInput(
                channel = CaptureChannel.SHARE,
                sourcePackage = "share",
                title = "分享账单",
                content = "【招商银行】您账户1234于03月15日18:30在瑞幸咖啡支付19.90元",
                timestamp = 1_773_650_200_000L
            )
            val shareRes = coldOrchestrator.handleIncomingCapture(shareSms, showFloatingPrompt = false)
            assertEquals(ParseStatus.MATCHED_LOCAL, shareRes.status)
            assertTrue("Expected SHARE text to match JS rule, got: ${shareRes.draft?.parserUsed}", shareRes.draft?.parserUsed?.startsWith("BUILTIN_JS:") == true)
            assertEquals("瑞幸咖啡", shareRes.draft?.merchant)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    private fun locateProjectFile(relativeFromRoot: String): File {
        val candidates = listOf(
            File(relativeFromRoot),
            File("..", relativeFromRoot),
            File("../..", relativeFromRoot)
        )
        return candidates.firstOrNull { it.exists() && it.isFile }
            ?: error("Cannot locate project test fixture file: $relativeFromRoot (user.dir=${System.getProperty("user.dir")})")
    }
}
