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

    @Test
    fun deduplicatesRepushedUnreadGoogleMessagesBankSmsAcrossHoursAndDays() = runTest {
        val orchestrator = buildOrchestrator()
        val baseTime = 1_733_200_000_000L
        val unreadBankSms = "【工商银行】您尾号8877借记卡03月15日10:00消费人民币68.50元，余额1200.00元。"

        // 1. 首次经 Google Messages 短信通知进入
        val first = orchestrator.handleIncomingCapture(
            CaptureInput(
                channel = CaptureChannel.NOTIFICATION,
                sourcePackage = "com.google.android.apps.messaging",
                title = "95588",
                content = unreadBankSms,
                timestamp = baseTime
            ),
            showFloatingPrompt = true
        )
        assertEquals(ParseStatus.MATCHED_LOCAL, first.status)
        assertFalse(first.mergedIntoExisting)
        assertEquals(1, transactionDao.getAll().size)
        assertEquals(1, promptTriggerCount)

        // 2. 3 小时后因新短信到达被 Google Messages 重推（即使 postTime 刷新为 +3h）-> 必须去重
        val repush3h = orchestrator.handleIncomingCapture(
            CaptureInput(
                channel = CaptureChannel.NOTIFICATION,
                sourcePackage = "com.google.android.apps.messaging",
                title = "95588",
                content = unreadBankSms,
                timestamp = baseTime + 3L * 3_600_000L
            ),
            showFloatingPrompt = true
        )
        assertEquals(ParseStatus.MERGED_DEDUP, repush3h.status)
        assertTrue(repush3h.mergedIntoExisting)
        assertEquals(first.transactionId, repush3h.transactionId)
        assertEquals(1, transactionDao.getAll().size)
        assertEquals(1, promptTriggerCount)

        // 3. 2 天后设备重启再次重推同一未读旧短信 -> 依然必须去重
        val repush2d = orchestrator.handleIncomingCapture(
            CaptureInput(
                channel = CaptureChannel.NOTIFICATION,
                sourcePackage = "com.google.android.apps.messaging",
                title = "95588",
                content = unreadBankSms,
                timestamp = baseTime + 2L * 86_400_000L
            ),
            showFloatingPrompt = true
        )
        assertEquals(ParseStatus.MERGED_DEDUP, repush2d.status)
        assertTrue(repush2d.mergedIntoExisting)
        assertEquals(first.transactionId, repush2d.transactionId)
        assertEquals(1, transactionDao.getAll().size)
        assertEquals(1, promptTriggerCount)

        // 4. 校验 resolveNotificationTimestamp 对短信通知优先取有效的 notification.when
        val origWhen = baseTime
        val refreshedPostTime = baseTime + 5L * 3_600_000L
        assertEquals(
            origWhen,
            KairoNotificationListenerService.resolveNotificationTimestamp(
                isSmsNotifPkg = true,
                notificationWhen = origWhen,
                postTime = refreshedPostTime,
                nowMillis = refreshedPostTime
            )
        )
        assertEquals(
            refreshedPostTime,
            KairoNotificationListenerService.resolveNotificationTimestamp(
                isSmsNotifPkg = false,
                notificationWhen = origWhen,
                postTime = refreshedPostTime,
                nowMillis = refreshedPostTime
            )
        )
        assertEquals(
            refreshedPostTime,
            KairoNotificationListenerService.resolveNotificationTimestamp(
                isSmsNotifPkg = true,
                notificationWhen = 0L,
                postTime = refreshedPostTime,
                nowMillis = refreshedPostTime
            )
        )
    }

    @Test
    fun smsNotificationFallbackWorksWhenOnlySmsCaptureEnabledAndRoutesToJsSmsRules() = runTest {
        val assetZip = listOf(
            java.io.File("app/src/main/assets/rules/builtin_rules.zip"),
            java.io.File("../app/src/main/assets/rules/builtin_rules.zip")
        ).first { it.exists() }
        val bundle = com.yubrae.app.capture.rules.JsRuleBundleLoader.loadFromZipFile(
            file = assetZip,
            source = com.yubrae.app.capture.rules.JsRuleSource.BUILTIN,
            version = "2026.11.26.1"
        ).getOrThrow()
        val jsEngine = com.yubrae.app.capture.rules.SandboxedJsRuleEngine().apply { updateBundle(bundle) }

        ruleDao.clearAll()
        DefaultSeedData.ensurePresetParseRules(ruleDao)
        // 仅开启 smsCaptureEnabled，关闭 notificationCaptureEnabled
        currentSettings = AppSettings(
            floatingConfirmEnabled = false,
            notificationCaptureEnabled = false,
            smsCaptureEnabled = true,
            jsRulesEnabled = true
        )
        val orchestrator = CaptureOrchestrator(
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
            jsRuleEngine = jsEngine
        )

        val baseTime = 1_733_250_000_000L
        val cmbNotifFallback = CaptureInput(
            channel = CaptureChannel.NOTIFICATION,
            sourcePackage = "com.android.mms",
            title = "95555",
            content = "【招商银行】您账户6688于03月15日12:30在星巴克支付35.00元，余额9965.00元。",
            timestamp = baseTime
        )
        val res = orchestrator.handleIncomingCapture(cmbNotifFallback, showFloatingPrompt = false)
        assertEquals(ParseStatus.MATCHED_LOCAL, res.status)
        assertTrue(
            "Expected SMS notification fallback to hit BUILTIN_JS SMS rule, got: ${res.draft?.parserUsed}",
            res.draft?.parserUsed?.startsWith("BUILTIN_JS:") == true
        )
        assertEquals("星巴克", res.draft?.merchant)
        assertEquals(MoneyAmount.parseToMicros("35.00"), res.draft?.origAmountMicros)
        assertFalse("Note must not leak balance: ${res.draft?.note}", res.draft?.note.orEmpty().contains("余额"))

        // 未命中 JS 的普通人民币短信通知绝不误归“数字订阅”
        val genericCnyNotif = CaptureInput(
            channel = CaptureChannel.NOTIFICATION,
            sourcePackage = "com.android.mms",
            title = "95511",
            content = "【平安银行】您尾号1234储蓄卡于03月15日消费RMB 45.00元，余额800.00元。"
        )
        val cnyRes = orchestrator.handleIncomingCapture(genericCnyNotif, showFloatingPrompt = false)
        assertEquals(ParseStatus.MATCHED_LOCAL, cnyRes.status)
        assertEquals("CNY", cnyRes.draft?.origCurrency)
        assertEquals("其他支出", cnyRes.draft?.categoryName)
    }

    @Test
    fun weChatStackedNotification_allowsPaymentTitlesStrippingPrefixAndBlocksGroupChats() {
        val (payAllowed, payCleaned) = KairoNotificationListenerService.evaluateWeChatNotification(
            title = "微信支付",
            content = "[2条]微信支付凭证：已支付¥32.00",
            isGroupConversation = false
        )
        assertTrue(payAllowed)
        assertEquals("微信支付凭证：已支付¥32.00", payCleaned)

        val (receiptAllowed, receiptCleaned) = KairoNotificationListenerService.evaluateWeChatNotification(
            title = "微信收款助手",
            content = "[3条] 微信支付收款18.00元",
            isGroupConversation = false
        )
        assertTrue(receiptAllowed)
        assertEquals("微信支付收款18.00元", receiptCleaned)

        val (chatBlocked, _) = KairoNotificationListenerService.evaluateWeChatNotification(
            title = "相亲相爱一家人",
            content = "[2条]张三: 你微信支付付款32.00元了吗",
            isGroupConversation = false
        )
        assertFalse(chatBlocked)

        val (groupFlagBlocked, _) = KairoNotificationListenerService.evaluateWeChatNotification(
            title = "微信支付",
            content = "已支付¥32.00",
            isGroupConversation = true
        )
        assertFalse(groupFlagBlocked)

        // 校验通知默认白名单包含补齐的包名
        val watched = KairoNotificationListenerService.DEFAULT_WATCHED_PACKAGES
        listOf(
            "cn.com.spdb.mobilebank.per",
            "com.spdb.mobilebank.per",
            "com.sankuai.meituan.takeoutnew",
            "com.jd.jrapp",
            "com.sdu.didi.psnger",
            "com.xunmeng.pinduoduo",
            "com.ss.android.ugc.aweme",
            "com.ss.android.ugc.aweme.lite",
            "me.ele",
            "com.taobao.idlefish",
            "com.dianping.v1"
        ).forEach { pkg ->
            assertTrue("Expected $pkg in DEFAULT_WATCHED_PACKAGES", pkg in watched)
        }
    }
}
