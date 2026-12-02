package com.yubrae.app.capture

import com.yubrae.app.core.contract.CaptureInput
import com.yubrae.app.core.model.MoneyAmount
import com.yubrae.app.data.db.AccountAliasEntity
import com.yubrae.app.data.db.AccountEntity
import com.yubrae.app.data.db.AccountGroup
import com.yubrae.app.data.db.AliasMatchType
import com.yubrae.app.data.db.CaptureChannel
import com.yubrae.app.data.db.DefaultSeedData
import com.yubrae.app.data.db.ParseStatus
import com.yubrae.app.data.prefs.AppSettings
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class SmsNotificationFallbackTest {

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
        DefaultSeedData.ensurePresetCategories(categoryDao)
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
            floatingPromptLauncher = { _, _, _, _ -> promptTriggerCount++ }
        )
    }

    @Test
    fun isSmsNotificationPackage_recognizesSystemSmsAppsAndRejectsOthers() {
        val expectedPackages = listOf(
            "com.android.mms",
            "com.google.android.apps.messaging",
            "com.samsung.android.messaging",
            "com.huawei.mms",
            "com.hihonor.mms",
            "com.oplus.mms",
            "com.vivo.mms",
            "com.meizu.mms",
            "com.sonyericsson.conversations",
            "com.asus.message"
        )
        expectedPackages.forEach { pkg ->
            assertTrue("Expected SMS package to match: $pkg", SmsNotificationFilter.isSmsNotificationPackage(pkg))
        }
        assertTrue(SmsNotificationFilter.isSmsNotificationPackage(" COM.ANDROID.MMS "))

        assertFalse(SmsNotificationFilter.isSmsNotificationPackage("com.tencent.mm"))
        assertFalse(SmsNotificationFilter.isSmsNotificationPackage("com.eg.android.AlipayGphone"))
        assertFalse(SmsNotificationFilter.isSmsNotificationPackage("com.spdb.mobilebank.per"))
        assertFalse(SmsNotificationFilter.isSmsNotificationPackage(""))
        assertFalse(SmsNotificationFilter.isSmsNotificationPackage("   "))
    }

    @Test
    fun isLikelyFinancialSmsNotification_allowsRealBankAndForeignCurrencySms() {
        val localRuleParser = LocalRuleParser()

        val validSamples = listOf(
            "95528" to "信用卡1277于12月2日2:11通过MASTER线路消费新加坡元0.38,记账金额以账单显示为准，详情 https://pf1.cn/A/DcU7Q【浦发银行】",
            "95555" to "【招商银行】您账户6688于12月02日入账工资人民币15000.00元，余额25000.00元。",
            "95588" to "您尾号1234卡12月2日10:00工商银行支出(消费)56.80元，余额1200.00元。",
            "Wise" to "You spent $12.50 at Starbucks using your Wise card ending in 4321.",
            "American Express" to "Amex Alert: Your card ending in 1008 was charged USD 49.99 at OPENAI on Dec 2.",
            "95555" to "【招商银行】您尾号6688信用卡退款人民币88.00元。"
        )

        validSamples.forEach { (title, content) ->
            assertTrue(
                "Expected financial SMS to be allowed: [$title] $content",
                SmsNotificationFilter.isLikelyFinancialSmsNotification(title, content, localRuleParser)
            )
        }
    }

    @Test
    fun isLikelyFinancialSmsNotification_blocksNoiseChatAndSummaryNotifications() {
        val localRuleParser = LocalRuleParser()

        val blockedSamples = listOf(
            "1069000" to "【招商银行】验证码849201，您正在登录手机银行，5分钟内有效。",
            "95528" to "【浦发银行】动态密码881234，您正在进行网银支付100.00元，切勿泄露给他人！",
            "10692345" to "【菜鸟驿站】您的包裹已到达菜鸟驿站，取件码6-2-108。",
            "10698765" to "【丰巢】您的快件已存入丰巢快递柜，取件码839201。",
            "95338" to "【顺丰速运】您的快件SF102938已签收，感谢使用顺丰。",
            "95508" to "【广发银行】恭喜您获得最高20万元分期额度，点击领取立减金，回TD退订。",
            "95528" to "【浦发银行】您获批20万元消费贷额度，立即支用，退订回N。",
            "95555" to "【招商银行】您的信用卡本期应还人民币3,450.00元，最后还款日每月23日。",
            "95528" to "【浦发银行】您尾号1277信用卡11月消费账单应还金额1,500.00元，请于12月15日前还款。",
            "张三" to "今天你付款了吗",
            "13800138000" to "你去银行付款100元了吗？",
            "李四" to "银行5点关门",
            "信息" to "3条新信息",
            "95528" to "3条新信息",
            "短信" to "[3条] 浦发银行信用卡1277消费10.00元",
            "95528" to "   "
        )

        blockedSamples.forEach { (title, content) ->
            assertFalse(
                "Expected non-financial/noise SMS to be blocked: [$title] $content",
                SmsNotificationFilter.isLikelyFinancialSmsNotification(title, content, localRuleParser)
            )
        }
    }

    @Test
    fun deduplicatesSmsAndSystemSmsNotificationWithin60Seconds() = runTest {
        val spdbCardId = accountDao.insert(
            AccountEntity(
                name = "浦发信用卡1277",
                groupType = AccountGroup.CREDIT,
                currencyCode = "CNY"
            )
        )
        aliasDao.insert(
            AccountAliasEntity(
                accountId = spdbCardId,
                matchType = AliasMatchType.CARD_LAST4,
                pattern = "1277",
                priority = 90
            )
        )

        val orchestrator = buildOrchestrator()
        val baseTime = 1_733_105_460_000L
        val spdbForeignSms =
            "信用卡1277于12月2日2:11通过MASTER线路消费新加坡元0.38,记账金额以账单显示为准，详情 https://pf1.cn/A/DcU7Q【浦发银行】"

        // 1. 先通过系统 SMS 广播接收
        val r1 = orchestrator.handleIncomingCapture(
            CaptureInput(
                channel = CaptureChannel.SMS,
                sourcePackage = "95528",
                title = "短信 (95528)",
                content = spdbForeignSms,
                timestamp = baseTime
            ),
            showFloatingPrompt = true
        )
        assertEquals(ParseStatus.MATCHED_LOCAL, r1.status)
        assertFalse(r1.mergedIntoExisting)
        assertNotNull(r1.transactionId)
        assertEquals(1, transactionDao.getAll().size)
        assertEquals(1, promptTriggerCount)

        // 2. 2 秒后通过系统短信通知栏兜底通道再次投递同一笔外币消费短信
        val r2 = orchestrator.handleIncomingCapture(
            CaptureInput(
                channel = CaptureChannel.NOTIFICATION,
                sourcePackage = "com.android.mms",
                title = "95528",
                content = spdbForeignSms,
                timestamp = baseTime + 2_000L
            ),
            showFloatingPrompt = true
        )
        assertEquals(ParseStatus.MERGED_DEDUP, r2.status)
        assertTrue(r2.mergedIntoExisting)
        assertEquals(r1.transactionId, r2.transactionId)
        assertEquals(1, transactionDao.getAll().size)
        assertEquals(1, promptTriggerCount)

        val savedTx = transactionDao.getById(r1.transactionId!!)!!
        assertEquals("SGD", savedTx.origCurrency)
        assertEquals(MoneyAmount.parseToMicros("0.38"), savedTx.origAmountMicros)
        assertEquals(spdbCardId, savedTx.accountId)
        assertEquals("浦发银行", savedTx.merchant)
    }

    @Test
    fun deduplicatesWithBuiltinSeedRulesWhenSystemNotificationMatchesSpdbForeignSms() = runTest {
        ruleDao.clearAll()
        DefaultSeedData.ensurePresetParseRules(ruleDao)
        val spdbCardId = accountDao.insert(
            AccountEntity(
                name = "浦发信用卡1277",
                groupType = AccountGroup.CREDIT,
                currencyCode = "CNY"
            )
        )
        aliasDao.insert(
            AccountAliasEntity(
                accountId = spdbCardId,
                matchType = AliasMatchType.CARD_LAST4,
                pattern = "1277",
                priority = 90
            )
        )

        val orchestrator = buildOrchestrator()
        val baseTime = 1_733_150_000_000L
        val spdbForeignSms =
            "信用卡1277于12月2日2:11通过MASTER线路消费新加坡元0.38,记账金额以账单显示为准，详情 https://pf1.cn/A/DcU7Q【浦发银行】"

        val r1 = orchestrator.handleIncomingCapture(
            CaptureInput(
                channel = CaptureChannel.SMS,
                sourcePackage = "95528",
                title = "短信 (95528)",
                content = spdbForeignSms,
                timestamp = baseTime
            ),
            showFloatingPrompt = true
        )
        assertEquals(ParseStatus.MATCHED_LOCAL, r1.status)
        assertFalse(r1.mergedIntoExisting)
        assertNotNull(r1.transactionId)

        val r2 = orchestrator.handleIncomingCapture(
            CaptureInput(
                channel = CaptureChannel.NOTIFICATION,
                sourcePackage = "com.android.mms",
                title = "95528",
                content = spdbForeignSms,
                timestamp = baseTime + 2_000L
            ),
            showFloatingPrompt = true
        )
        assertEquals(ParseStatus.MERGED_DEDUP, r2.status)
        assertTrue(r2.mergedIntoExisting)
        assertEquals(r1.transactionId, r2.transactionId)
        assertEquals(1, transactionDao.getAll().size)
        assertEquals(1, promptTriggerCount)

        val savedTx = transactionDao.getById(r1.transactionId!!)!!
        assertEquals("SGD", savedTx.origCurrency)
        assertEquals(MoneyAmount.parseToMicros("0.38"), savedTx.origAmountMicros)
        assertEquals(spdbCardId, savedTx.accountId)
        assertEquals("浦发银行", savedTx.merchant)
    }

    @Test
    fun deduplicatesWhenNotificationArrivesBeforeSmsWithin2Seconds() = runTest {
        val orchestrator = buildOrchestrator()
        val baseTime = 1_733_200_000_000L
        val cmbUsdSms = "【招商银行】您尾号6688信用卡03月15日消费USD 15.00（折合人民币108.68元），商户：OpenAI"

        val r1 = orchestrator.handleIncomingCapture(
            CaptureInput(
                channel = CaptureChannel.NOTIFICATION,
                sourcePackage = "com.android.mms",
                title = "95555",
                content = cmbUsdSms,
                timestamp = baseTime
            ),
            showFloatingPrompt = true
        )
        assertEquals(ParseStatus.MATCHED_LOCAL, r1.status)
        assertFalse(r1.mergedIntoExisting)
        assertNotNull(r1.transactionId)
        assertEquals(1, transactionDao.getAll().size)
        assertEquals(1, promptTriggerCount)

        val r2 = orchestrator.handleIncomingCapture(
            CaptureInput(
                channel = CaptureChannel.SMS,
                sourcePackage = "95555",
                title = "短信 (95555)",
                content = cmbUsdSms,
                timestamp = baseTime + 2_000L
            ),
            showFloatingPrompt = true
        )
        assertEquals(ParseStatus.MERGED_DEDUP, r2.status)
        assertTrue(r2.mergedIntoExisting)
        assertEquals(r1.transactionId, r2.transactionId)
        assertEquals(1, transactionDao.getAll().size)
        assertEquals(1, promptTriggerCount)

        val savedTx = transactionDao.getById(r1.transactionId!!)!!
        assertEquals("USD", savedTx.origCurrency)
        assertEquals(MoneyAmount.parseToMicros("15.00"), savedTx.origAmountMicros)
    }
}
