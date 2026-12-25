package com.yubrae.app.capture.screen

import com.yubrae.app.capture.CaptureTestFixtures
import com.yubrae.app.capture.FakeAccountAliasDao
import com.yubrae.app.capture.FakeAccountDao
import com.yubrae.app.capture.FakeCategoryDao
import com.yubrae.app.capture.FakeParseRuleDao
import com.yubrae.app.core.model.MoneyAmount
import com.yubrae.app.data.db.AccountAliasEntity
import com.yubrae.app.data.db.AccountEntity
import com.yubrae.app.data.db.CategoryEntity
import com.yubrae.app.data.db.DefaultSeedData
import com.yubrae.app.data.db.TagTextCodec
import com.yubrae.app.data.db.TransactionType
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class ScreenBillParserTest {

    private val testZone = ZoneId.of("Asia/Shanghai")
    private val parser = ScreenBillParser(zoneId = testZone)

    private lateinit var accounts: List<AccountEntity>
    private lateinit var aliases: List<AccountAliasEntity>
    private lateinit var categories: List<CategoryEntity>

    @Before
    fun setup() = runTest {
        val accountDao = FakeAccountDao()
        val aliasDao = FakeAccountAliasDao()
        val categoryDao = FakeCategoryDao()
        val ruleDao = FakeParseRuleDao()
        CaptureTestFixtures.seedFixtures(accountDao, aliasDao, categoryDao, ruleDao)

        accounts = accountDao.getAll()
        aliases = aliasDao.getEnabled()
        categories = categoryDao.getAll()
    }

    @Test
    fun parsesWeChatPaySuccessPageWithSplitCurrencyNodesAndReceiptIncome() {
        val paySnapshot = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.plugin.wallet_core.ui.WalletPaidSuccessUI",
            texts = listOf("支付成功", "星巴克", "¥", "32.00", "完成"),
            capturedAtMillis = 1_710_500_000_000L
        )
        val outcome = parser.parse(paySnapshot, aliases, accounts, categories)
        assertEquals(ScreenPageKind.PAY_SUCCESS, outcome.pageKind)
        assertFalse(outcome.shouldFallbackToLlm)
        assertEquals("", outcome.ignoredReason)
        val draft = outcome.draft
        assertNotNull(draft)
        assertEquals(TransactionType.EXPENSE, draft!!.type)
        assertEquals(MoneyAmount.parseToMicros("32.00"), draft.origAmountMicros)
        assertEquals("CNY", draft.origCurrency)
        assertEquals("星巴克", draft.merchant)
        assertEquals("餐饮美食", draft.categoryName)
        assertEquals("微信零钱", accounts.first { it.id == draft.accountId }.name)
        assertTrue(outcome.dedupFingerprint.startsWith("SCREEN:com.tencent.mm:EXPENSE:CNY:"))

        val receiveSnapshot = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.plugin.remittance.ui.RemittanceResUI",
            texts = listOf("已收款", "已存入零钱", "¥88.00", "完成"),
            capturedAtMillis = 1_710_500_120_000L
        )
        val receiveOutcome = parser.parse(receiveSnapshot, aliases, accounts, categories)
        assertEquals(ScreenPageKind.PAY_SUCCESS, receiveOutcome.pageKind)
        assertNotNull(receiveOutcome.draft)
        assertEquals(TransactionType.INCOME, receiveOutcome.draft!!.type)
        assertEquals(MoneyAmount.parseToMicros("88.00"), receiveOutcome.draft!!.origAmountMicros)
    }

    @Test
    fun parsesWeChatBillDetailWithCardLast4HistoryTimeAndOrderNo() {
        val snapshot = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.plugin.wallet_core.ui.WalletOrderInfoNewUI",
            texts = listOf(
                "账单详情",
                "星巴克",
                "-45.50",
                "当前状态", "支付成功",
                "商品", "星巴克拿铁",
                "收款方全称", "上海星巴克咖啡经营有限公司",
                "支付时间", "2026-03-15 19:42:18",
                "支付方式", "招商银行信用卡(6688)",
                "交易单号", "42000021562026031599887766",
                "复制",
                "商户单号", "M202603150001",
                "申请退款",
                "对订单有疑惑"
            ),
            capturedAtMillis = 1_775_000_000_000L
        )

        val outcome = parser.parse(snapshot, aliases, accounts, categories)
        assertEquals(ScreenPageKind.BILL_DETAIL, outcome.pageKind)
        assertEquals("42000021562026031599887766", outcome.orderNo)
        assertEquals("ORDER:42000021562026031599887766", outcome.dedupFingerprint)

        val draft = outcome.draft
        assertNotNull(draft)
        assertEquals(TransactionType.EXPENSE, draft!!.type)
        assertEquals(MoneyAmount.parseToMicros("45.50"), draft.origAmountMicros)
        assertEquals("CNY", draft.origCurrency)
        assertEquals("6688", draft.accountHint)
        assertEquals("招商信用卡6688", accounts.first { it.id == draft.accountId }.name)
        assertEquals("星巴克", draft.merchant)
        assertEquals("餐饮美食", draft.categoryName)
        assertEquals("42000021562026031599887766", draft.externalOrderNo)

        val expectedMillis = LocalDateTime.of(2026, 3, 15, 19, 42, 18)
            .atZone(testZone)
            .toInstant()
            .toEpochMilli()
        assertEquals(expectedMillis, draft.timestamp)
    }

    @Test
    fun parsesHistoricalTimeFormatsAccurately() {
        val slashTimeSnapshot = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "BillDetailActivity",
            texts = listOf(
                "账单详情",
                "瑞幸咖啡",
                "-18.50",
                "当前状态：交易成功",
                "创建时间：2026年02月14日 08:30:05",
                "付款方式：花呗",
                "订单号：2026021400012345"
            )
        )
        val outcome1 = parser.parse(slashTimeSnapshot, aliases, accounts, categories)
        assertEquals(ScreenPageKind.BILL_DETAIL, outcome1.pageKind)
        assertEquals(
            LocalDateTime.of(2026, 2, 14, 8, 30, 5).atZone(testZone).toInstant().toEpochMilli(),
            outcome1.draft!!.timestamp
        )

        val noSecondsSnapshot = ScreenSnapshot(
            packageName = "com.cmbchina.ccd.pluto.cmbActivity",
            className = "OrderDetailActivity",
            texts = listOf(
                "交易详情",
                "滴滴出行",
                "¥28.60",
                "交易时间", "2026/01/20 21:15",
                "付款方式", "招商银行信用卡(6688)",
                "流水号", "CMB202601209988"
            )
        )
        val outcome2 = parser.parse(noSecondsSnapshot, aliases, accounts, categories)
        assertEquals(ScreenPageKind.BILL_DETAIL, outcome2.pageKind)
        assertEquals(
            LocalDateTime.of(2026, 1, 20, 21, 15, 0).atZone(testZone).toInstant().toEpochMilli(),
            outcome2.draft!!.timestamp
        )
        assertEquals("招商信用卡6688", accounts.first { it.id == outcome2.draft!!.accountId }.name)
    }

    @Test
    fun parsesAlipayPaySuccessEvenWhenBillDetailLinkIsPresent() {
        val snapshot = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "com.alipay.android.msp.ui.views.MspContainerActivity",
            texts = listOf(
                "支付成功",
                "账单详情",
                "滴滴出行",
                "¥28.60",
                "付款方式",
                "支付宝",
                "完成"
            )
        )
        val outcome = parser.parse(snapshot, aliases, accounts, categories)
        assertEquals(ScreenPageKind.PAY_SUCCESS, outcome.pageKind)
        val draft = outcome.draft
        assertNotNull(draft)
        assertEquals(TransactionType.EXPENSE, draft!!.type)
        assertEquals(MoneyAmount.parseToMicros("28.60"), draft.origAmountMicros)
        assertEquals("CNY", draft.origCurrency)
        assertEquals("滴滴出行", draft.merchant)
        assertEquals("交通出行", draft.categoryName)
        assertEquals("支付宝", accounts.first { it.id == draft.accountId }.name)
    }

    @Test
    fun parsesAlipayForeignCurrencyAndCnySettlementForFxLossReverseCalculation() {
        val snapshot = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "com.alipay.mobile.bill.detail.ui.BillDetailActivity",
            texts = listOf(
                "账单详情",
                "OpenAI",
                "-109.20",
                "消费金额 USD 15.00",
                "当前状态", "交易成功",
                "商品说明", "ChatGPT Plus Subscription",
                "参考汇率", "1 USD = 7.28 CNY",
                "付款方式", "招商银行信用卡(6688)",
                "创建时间", "2026-03-16 09:15:30",
                "订单号", "202603162200148899001122"
            )
        )
        val outcome = parser.parse(snapshot, aliases, accounts, categories)
        assertEquals(ScreenPageKind.BILL_DETAIL, outcome.pageKind)
        assertEquals("202603162200148899001122", outcome.orderNo)

        val draft = outcome.draft
        assertNotNull(draft)
        assertEquals(TransactionType.EXPENSE, draft!!.type)
        assertEquals("USD", draft.origCurrency)
        assertEquals(MoneyAmount.parseToMicros("15.00"), draft.origAmountMicros)
        assertEquals(1_092_000L, draft.manualAccountAmountMicros)
        assertEquals(7_280_000L, MoneyAmount.computeRate(draft.origAmountMicros, draft.manualAccountAmountMicros!!))
        assertEquals("招商信用卡6688", accounts.first { it.id == draft.accountId }.name)
        assertEquals("OpenAI", draft.merchant)
        assertEquals("数字订阅", draft.categoryName)

        // 单行格式美元符号 + 实付人民币
        val symbolSnapshot = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "BillDetailActivity",
            texts = listOf(
                "账单详情",
                "OpenAI",
                "-$15.00",
                "实付 ¥109.20",
                "当前状态：支付成功",
                "付款方式：支付宝",
                "交易单号：202603162200148899001199"
            )
        )
        val symbolOutcome = parser.parse(symbolSnapshot, aliases, accounts, categories)
        assertEquals("USD", symbolOutcome.draft!!.origCurrency)
        assertEquals(MoneyAmount.parseToMicros("15.00"), symbolOutcome.draft!!.origAmountMicros)
        assertEquals(1_092_000L, symbolOutcome.draft!!.manualAccountAmountMicros)
        assertEquals("支付宝", accounts.first { it.id == symbolOutcome.draft!!.accountId }.name)
    }

    @Test
    fun parsesRefundScreensAsIncome() {
        val refundDetail = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "BillDetailActivity",
            texts = listOf(
                "账单详情",
                "淘宝",
                "+59.90",
                "当前状态", "已退款",
                "退款时间", "2026-03-17 11:20:00",
                "退款去向", "招商银行信用卡(6688)",
                "交易单号", "REFUND202603170001"
            )
        )
        val outcome = parser.parse(refundDetail, aliases, accounts, categories)
        assertEquals(ScreenPageKind.BILL_DETAIL, outcome.pageKind)
        val draft = outcome.draft
        assertNotNull(draft)
        assertEquals(TransactionType.INCOME, draft!!.type)
        assertEquals(MoneyAmount.parseToMicros("59.90"), draft.origAmountMicros)
        assertEquals("报销退款", draft.categoryName)
        assertEquals("招商信用卡6688", accounts.first { it.id == draft.accountId }.name)

        val refundSuccess = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "WalletRefundSuccessUI",
            texts = listOf("退款成功", "退款到账", "京东商城", "¥128.00", "完成")
        )
        val successOutcome = parser.parse(refundSuccess, aliases, accounts, categories)
        assertEquals(ScreenPageKind.PAY_SUCCESS, successOutcome.pageKind)
        assertEquals(TransactionType.INCOME, successOutcome.draft!!.type)
        assertEquals(MoneyAmount.parseToMicros("128.00"), successOutcome.draft!!.origAmountMicros)
    }

    @Test
    fun incompleteRefundScreensBlockFallbackWithoutSuppressingAfterSalesButtons() {
        val detail = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "BillDetailActivity",
            texts = listOf("账单详情", "淘宝", "¥100.00", "当前状态", "支付成功", "付款方式", "花呗")
        )
        for (status in listOf("退款处理中", "退款失败", "退款审核中", "退款成功 预计3个工作日到账")) {
            val screen = detail.copy(texts = detail.texts + listOf("退款状态", status, "退款金额", "¥20.00"))
            val result = parser.parse(screen, aliases, accounts, categories)
            assertNull(status, result.draft)
            assertFalse(status, result.shouldFallbackToLlm)
            assertTrue(status, result.ignoredReason.isNotBlank())
            assertNull(status, parser.detectCheckoutCompletionSignal(screen))
        }
        val pending = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "WalletRefundSuccessUI",
            texts = listOf("退款成功", "京东商城", "¥20.00", "预计", "3个工作日到账", "完成")
        )
        val blocked = parser.parse(pending, aliases, accounts, categories)
        assertNull(blocked.draft)
        assertTrue(blocked.ignoredReason.isNotBlank())
        assertFalse(blocked.shouldFallbackToLlm)
        val paid = detail.copy(texts = detail.texts + listOf("申请退款", "申请售后", "退款失败怎么办？"))
        val expense = parser.parse(paid, aliases, accounts, categories)
        assertEquals(TransactionType.EXPENSE, expense.draft?.type)
        assertEquals(MoneyAmount.parseToMicros("100"), expense.draft?.origAmountMicros)
    }

    @Test
    fun settledRefundUsesItsLabeledAmountInsteadOfOriginalPayment() {
        val screen = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "BillDetailActivity",
            texts = listOf(
                "账单详情", "淘宝", "¥100.00", "当前状态", "退款成功", "实付金额", "¥100.00",
                "退款金额", "¥20.00", "退款去向", "招商银行信用卡(6688)", "退款时间", "2026-03-17 11:20:00"
            )
        )
        val draft = parser.parse(screen, aliases, accounts, categories).draft
        assertEquals(TransactionType.INCOME, draft?.type)
        assertEquals(MoneyAmount.parseToMicros("20"), draft?.origAmountMicros)
    }

    @Test
    fun ignoresClosedFailedCancelledAndPendingPaymentScreens() {
        val closedStatuses = listOf("交易关闭", "已关闭", "支付失败", "订单已取消", "等待付款", "待支付")
        for (status in closedStatuses) {
            val detail = ScreenSnapshot(
                packageName = "com.eg.android.AlipayGphone",
                className = "BillDetailActivity",
                texts = listOf(
                    "账单详情",
                    "星巴克",
                    "¥32.00",
                    "当前状态", status,
                    "创建时间", "2026-03-18 10:00:00",
                    "订单号", "2026031800001"
                )
            )
            val outcome = parser.parse(detail, aliases, accounts, categories)
            assertNull("Expected null draft for status=$status", outcome.draft)
            assertFalse(outcome.shouldFallbackToLlm)
            assertTrue("Expected ignoredReason for status=$status", outcome.ignoredReason.isNotBlank())
        }

        val checkoutPage = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "WalletPayUI",
            texts = listOf("确认付款", "待付款", "星巴克", "¥32.00", "立即支付")
        )
        val checkoutOutcome = parser.parse(checkoutPage, aliases, accounts, categories)
        assertEquals(ScreenPageKind.UNKNOWN, checkoutOutcome.pageKind)
        assertNull(checkoutOutcome.draft)
        assertFalse(checkoutOutcome.shouldFallbackToLlm)
    }

    @Test
    fun doesNotMisfireOnWeChatChatHomeBillListOrUnwatchedPackages() {
        val wechatChat = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.ui.LauncherUI",
            texts = listOf("张三", "按住 说话", "表情", "我刚向星巴克支付成功32.00元", "发送")
        )
        val chatOutcome = parser.parse(wechatChat, aliases, accounts, categories)
        assertEquals(ScreenPageKind.UNKNOWN, chatOutcome.pageKind)
        assertNull(chatOutcome.draft)
        assertFalse(chatOutcome.shouldFallbackToLlm)

        val wechatHome = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.ui.LauncherUI",
            texts = listOf("微信", "通讯录", "发现", "我", "微信支付", "付款32.00元")
        )
        val homeOutcome = parser.parse(wechatHome, aliases, accounts, categories)
        assertEquals(ScreenPageKind.UNKNOWN, homeOutcome.pageKind)
        assertNull(homeOutcome.draft)

        val billListOverview = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "BillListActivity",
            texts = listOf(
                "全部账单", "筛选", "2026年3月", "支出 ¥1,250.00", "收入 ¥8,000.00",
                "星巴克", "-32.00", "滴滴出行", "-28.60"
            )
        )
        val listOutcome = parser.parse(billListOverview, aliases, accounts, categories)
        assertEquals(ScreenPageKind.UNKNOWN, listOutcome.pageKind)
        assertNull(listOutcome.draft)

        val selfAppSnapshot = ScreenSnapshot(
            packageName = "com.yubrae.app",
            className = "MainActivity",
            texts = listOf("账单详情", "星巴克", "¥32.00", "当前状态", "支付成功", "交易单号", "420000123456")
        )
        val selfOutcome = parser.parse(selfAppSnapshot, aliases, accounts, categories)
        assertEquals(ScreenPageKind.UNKNOWN, selfOutcome.pageKind)
        assertNull(selfOutcome.draft)
    }

    @Test
    fun producesConsistentDedupFingerprintForSameOrderNoAcrossFormats() {
        val twoLineSnapshot = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "WalletOrderInfoNewUI",
            texts = listOf(
                "账单详情",
                "星巴克",
                "-32.00",
                "当前状态", "支付成功",
                "支付时间", "2026-03-15 10:00:00",
                "支付方式", "零钱",
                "交易单号", "42000099887766554433"
            ),
            capturedAtMillis = 1_710_000_000_000L
        )
        val inlineSnapshot = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "WalletOrderInfoNewUI",
            texts = listOf(
                "账单详情",
                "星巴克",
                "¥32.00",
                "当前状态：支付成功",
                "支付时间：2026-03-15 10:00:00",
                "支付方式：零钱",
                "交易单号：42000099887766554433 复制"
            ),
            capturedAtMillis = 1_710_999_999_999L
        )

        val outcome1 = parser.parse(twoLineSnapshot, aliases, accounts, categories)
        val outcome2 = parser.parse(inlineSnapshot, aliases, accounts, categories)

        assertEquals("42000099887766554433", outcome1.orderNo)
        assertEquals(outcome1.orderNo, outcome2.orderNo)
        assertEquals("ORDER:42000099887766554433", outcome1.dedupFingerprint)
        assertEquals(outcome1.dedupFingerprint, outcome2.dedupFingerprint)
        assertEquals(outcome1.draft!!.externalOrderNo, outcome2.draft!!.externalOrderNo)
    }

    @Test
    fun signalsLlmFallbackWhenConfirmedBillPageHasNoExtractableAmountAndChecksPackageWhitelist() {
        val noAmountPaySuccess = ScreenSnapshot(
            packageName = "com.cmbchina.ccd.pluto.cmbActivity",
            className = "PayResultActivity",
            texts = listOf("支付成功", "商户：星巴克", "支付方式：尾号6688", "金额已隐藏", "完成")
        )
        val llmOutcome = parser.parse(noAmountPaySuccess, aliases, accounts, categories)
        assertEquals(ScreenPageKind.PAY_SUCCESS, llmOutcome.pageKind)
        assertNull(llmOutcome.draft)
        assertTrue(llmOutcome.shouldFallbackToLlm)
        assertTrue(llmOutcome.summaryText.contains("星巴克"))

        assertTrue(ScreenBillParser.isWatchedPackage("com.tencent.mm"))
        assertTrue(ScreenBillParser.isWatchedPackage("com.eg.android.AlipayGphone"))
        assertTrue(ScreenBillParser.isWatchedPackage("com.unionpay"))
        assertTrue(ScreenBillParser.isWatchedPackage("com.cmbchina.ccd.pluto.cmbActivity"))
        assertTrue(ScreenBillParser.isWatchedPackage("com.icbc"))
        assertTrue(ScreenBillParser.isWatchedPackage("com.chinamworld.main"))
        assertTrue(ScreenBillParser.isWatchedPackage("com.android.bankabc"))
        assertTrue(ScreenBillParser.isWatchedPackage("com.pingan.paces.ccms"))
        assertTrue(ScreenBillParser.isWatchedPackage("com.wise.android"))
        assertTrue(ScreenBillParser.isWatchedPackage("com.paypal.android.p2pmobile"))

        assertFalse(ScreenBillParser.isWatchedPackage(""))
        assertFalse(ScreenBillParser.isWatchedPackage("com.yubrae.app"))
        assertFalse(ScreenBillParser.isWatchedPackage("com.android.settings"))
    }

    @Test
    fun parsesRealCapturedWeChatWebViewBillDetailPreferringHeroStoreNameAndIgnoringBottomAllBillsButton() {
        val realSnapshot = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.plugin.webview.ui.tools.MMWebViewUI",
            texts = listOf(
                "哆哆酸辣粉",
                "-16.00",
                "当前状态", "支付成功",
                "支付时间", "2026年11月18日 18:41:35",
                "商品", "嗨客多-单号：3012611181841252285688（哆哆酸辣粉）",
                "商户全称", "商户_王禹睿",
                "收单机构", "随行付支付有限公司",
                "支付方式", "零钱",
                "交易单号", "4500000576202611189062916577",
                "商户单号", "83620261118329900796",
                "账单服务", "发起群收款", "在此商户的交易", "申请电子凭证",
                "本服务由财付通提供",
                "全部账单"
            )
        )
        val outcome = parser.parse(realSnapshot, aliases, accounts, categories)
        assertEquals(ScreenPageKind.BILL_DETAIL, outcome.pageKind)
        val draft = outcome.draft
        assertNotNull(draft)
        assertEquals(TransactionType.EXPENSE, draft!!.type)
        assertEquals(MoneyAmount.parseToMicros("16.00"), draft.origAmountMicros)
        assertEquals("CNY", draft.origCurrency)
        assertEquals("哆哆酸辣粉", draft.merchant)
        assertEquals("餐饮美食", draft.categoryName)
        assertEquals("4500000576202611189062916577", draft.externalOrderNo)
        assertEquals("微信零钱", accounts.first { it.id == draft.accountId }.name)
    }

    @Test
    fun parsesWeChatPersonalTransferDetailWithCounterpartyReceivedAndBottomAllBills() {
        val transferSnapshot = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.plugin.webview.ui.tools.MMWebViewUI",
            texts = listOf(
                "向张三转账",
                "-200.00",
                "当前状态", "对方已收钱",
                "转账说明", "聚餐AA",
                "转账时间", "2026-11-20 20:10:00",
                "收钱时间", "2026-11-20 20:11:15",
                "支付方式", "招商银行信用卡(6688)",
                "转账单号", "1000050001202611200012345",
                "账单服务", "定位到聊天位置", "查看往来记录",
                "本服务由财付通提供",
                "全部账单"
            )
        )
        val outcome = parser.parse(transferSnapshot, aliases, accounts, categories)
        assertEquals(ScreenPageKind.BILL_DETAIL, outcome.pageKind)
        val draft = outcome.draft
        assertNotNull(draft)
        assertEquals(TransactionType.EXPENSE, draft!!.type)
        assertEquals(MoneyAmount.parseToMicros("200.00"), draft.origAmountMicros)
        assertEquals("招商信用卡6688", accounts.first { it.id == draft.accountId }.name)
        assertEquals("1000050001202611200012345", draft.externalOrderNo)
    }

    @Test
    fun parsesMinimalWeChatRedPacketOrMiniDetailWithServiceFooterAndBottomAllBills() {
        val redPacketSnapshot = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.plugin.webview.ui.tools.MMWebViewUI",
            texts = listOf(
                "微信红包",
                "66.66",
                "当前状态", "对方已领取",
                "本服务由财付通提供",
                "全部账单"
            )
        )
        val outcome = parser.parse(redPacketSnapshot, aliases, accounts, categories)
        assertEquals(ScreenPageKind.BILL_DETAIL, outcome.pageKind)
        val draft = outcome.draft
        assertNotNull(draft)
        assertEquals(TransactionType.EXPENSE, draft!!.type)
        assertEquals(MoneyAmount.parseToMicros("66.66"), draft.origAmountMicros)
    }

    @Test
    fun parsesWeChatWebViewBillDetailWhenTopToolbarNoisePushesHeroLinesBeyondIndex12() {
        val snapshot = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.plugin.webview.ui.tools.MMWebViewUI",
            texts = listOf(
                "返回",
                "关闭",
                "更多",
                "网页由 payapp.weixin.qq.com 提供",
                "分享",
                "复制链接",
                "在浏览器打开",
                "刷新",
                "搜索页面内容",
                "字体大小",
                "投诉",
                "微信支付",
                "哆哆酸辣粉",
                "-16.00",
                "当前状态", "支付完成",
                "支付时间", "2026-11-22 12:30:05",
                "商户全称", "商户_王禹睿",
                "支付方式", "零钱",
                "交易单号", "45000005762026112299990001",
                "本服务由财付通提供",
                "全部账单"
            )
        )
        val outcome = parser.parse(snapshot, aliases, accounts, categories)
        assertEquals(ScreenPageKind.BILL_DETAIL, outcome.pageKind)
        val draft = outcome.draft
        assertNotNull(draft)
        assertEquals(TransactionType.EXPENSE, draft!!.type)
        assertEquals(MoneyAmount.parseToMicros("16.00"), draft.origAmountMicros)
        assertEquals("CNY", draft.origCurrency)
        assertEquals("哆哆酸辣粉", draft.merchant)
        assertEquals("餐饮美食", draft.categoryName)
        assertEquals("45000005762026112299990001", draft.externalOrderNo)
        assertEquals("微信零钱", accounts.first { it.id == draft.accountId }.name)
    }

    @Test
    fun parsesWeChatRedPacketBillDetailWithIssuedTimeAndExhaustedStatus() {
        val snapshot = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.plugin.webview.ui.tools.MMWebViewUI",
            texts = listOf(
                "微信红包",
                "-20.00",
                "当前状态", "已被领完",
                "发出时间", "2026-11-22 15:18:22",
                "红包个数", "1个",
                "支付方式", "零钱",
                "交易单号", "10000399012026112200887766",
                "查看红包详情",
                "本服务由财付通提供"
            )
        )
        val outcome = parser.parse(snapshot, aliases, accounts, categories)
        assertEquals(ScreenPageKind.BILL_DETAIL, outcome.pageKind)
        val draft = outcome.draft
        assertNotNull(draft)
        assertEquals(TransactionType.EXPENSE, draft!!.type)
        assertEquals(MoneyAmount.parseToMicros("20.00"), draft.origAmountMicros)
        assertEquals("CNY", draft.origCurrency)
        assertEquals("微信红包", draft.merchant)
        assertEquals("10000399012026112200887766", draft.externalOrderNo)
        assertEquals("微信零钱", accounts.first { it.id == draft.accountId }.name)

        val expectedMillis = LocalDateTime.of(2026, 11, 22, 15, 18, 22)
            .atZone(testZone)
            .toInstant()
            .toEpochMilli()
        assertEquals(expectedMillis, draft.timestamp)
    }

    @Test
    fun blocksWeChatAndAlipayChatOrFeedWindowClassesWhileAllowingRealBillActivities() {
        // 微信聊天 / 公众号 / 服务号会话类拦截（含大小写变体）
        assertTrue(ScreenBillParser.isBlockedChatOrFeedWindow("com.tencent.mm", "com.tencent.mm.ui.LauncherUI"))
        assertTrue(ScreenBillParser.isBlockedChatOrFeedWindow("com.tencent.mm", "com.tencent.mm.ui.chatting.ChattingUI"))
        assertTrue(ScreenBillParser.isBlockedChatOrFeedWindow("com.tencent.mm", "com.tencent.mm.ui.bizchat.BizChatConversationUI"))
        assertTrue(ScreenBillParser.isBlockedChatOrFeedWindow("com.tencent.mm", "com.tencent.mm.plugin.brandservice.ui.timeline.BizTimeLineUI"))
        assertTrue(ScreenBillParser.isBlockedChatOrFeedWindow("com.tencent.mm", "com.tencent.mm.ui.conversation.MainConversationUI"))
        assertTrue(ScreenBillParser.isBlockedChatOrFeedWindow("com.tencent.mm", "launcherui"))

        // 支付宝聊天 / 登录 / 首页 Tab 拦截
        assertTrue(ScreenBillParser.isBlockedChatOrFeedWindow("com.eg.android.AlipayGphone", "com.alipay.mobile.chatapp.ui.ChatMessageActivity"))
        assertTrue(ScreenBillParser.isBlockedChatOrFeedWindow("com.eg.android.AlipayGphone", "com.alipay.mobile.social.SocialChatActivity"))
        assertTrue(ScreenBillParser.isBlockedChatOrFeedWindow("com.eg.android.AlipayGphone", "com.alipay.mobile.auth.AlipayLogin"))
        assertTrue(ScreenBillParser.isBlockedChatOrFeedWindow("com.eg.android.AlipayGphone", "com.eg.android.AlipayGphone.TabLauncher"))

        // 真实支付成功页与账单详情页绝不能被拦截
        assertFalse(ScreenBillParser.isBlockedChatOrFeedWindow("com.tencent.mm", "com.tencent.mm.plugin.webview.ui.tools.MMWebViewUI"))
        assertFalse(ScreenBillParser.isBlockedChatOrFeedWindow("com.tencent.mm", "com.tencent.mm.plugin.wallet_core.ui.WalletOrderInfoNewUI"))
        assertFalse(ScreenBillParser.isBlockedChatOrFeedWindow("com.tencent.mm", "com.tencent.mm.plugin.wallet_core.ui.WalletPaidSuccessUI"))
        assertFalse(ScreenBillParser.isBlockedChatOrFeedWindow("com.tencent.mm", "com.tencent.mm.plugin.mall.ui.MallOrderDetailInfoUI"))
        assertFalse(ScreenBillParser.isBlockedChatOrFeedWindow("com.tencent.mm", "com.tencent.mm.framework.app.UIPageFragmentActivity"))
        assertFalse(ScreenBillParser.isBlockedChatOrFeedWindow("com.tencent.mm", "com.tencent.mm.plugin.remittance.ui.RemittanceDetailUI"))
        assertFalse(ScreenBillParser.isBlockedChatOrFeedWindow("com.tencent.mm", ""))
    }

    @Test
    fun ignoresWeChatPayServiceAccountSingleVoucherCardInConversation() {
        val withWindowClass = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.ui.LauncherUI",
            texts = listOf(
                "返回",
                "微信支付",
                "14:25",
                "微信支付凭证",
                "付款金额", "¥38.50",
                "收款商户", "星巴克咖啡",
                "支付方式", "零钱",
                "查看账单详情",
                "我的账单",
                "支付服务"
            )
        )
        val outcome1 = parser.parse(withWindowClass, aliases, accounts, categories)
        assertEquals(ScreenPageKind.UNKNOWN, outcome1.pageKind)
        assertNull(outcome1.draft)
        assertFalse(outcome1.shouldFallbackToLlm)

        // 即使类名退化为空，仅凭服务号凭证卡片特征（查看账单详情/收款商户/付款金额）也绝不误触发
        val degradedClassSnapshot = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "",
            texts = listOf(
                "微信支付",
                "微信支付凭证",
                "付款金额", "¥38.50",
                "收款商户", "星巴克咖啡",
                "查看账单详情",
                "我的账单",
                "支付服务"
            )
        )
        val outcome2 = parser.parse(degradedClassSnapshot, aliases, accounts, categories)
        assertEquals(ScreenPageKind.UNKNOWN, outcome2.pageKind)
        assertNull(outcome2.draft)
        assertFalse(outcome2.shouldFallbackToLlm)

        // 标题滑出屏幕、只剩卡片正文与底部服务号菜单/跳详情按钮时仍拦截
        val scrolledCardOnly = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "android.widget.FrameLayout",
            texts = listOf(
                "付款金额", "¥38.50",
                "收款商户", "星巴克咖啡",
                "查看账单详情",
                "我的账单",
                "更多服务"
            )
        )
        val outcome3 = parser.parse(scrolledCardOnly, aliases, accounts, categories)
        assertEquals(ScreenPageKind.UNKNOWN, outcome3.pageKind)
        assertNull(outcome3.draft)
    }

    @Test
    fun ignoresWeChatPayServiceAccountScrollingMultiCardFeed() {
        val multiCardFeed = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "android.widget.FrameLayout",
            texts = listOf(
                "微信支付",
                "昨天 18:40",
                "付款成功通知",
                "付款金额", "¥16.00",
                "收款商户", "哆哆酸辣粉",
                "支付时间", "2026-11-21 18:40:12",
                "查看账单详情",
                "12:15",
                "付款金额", "¥28.00",
                "收款商户", "瑞幸咖啡",
                "支付时间", "2026-11-22 12:15:03",
                "查看账单详情"
            )
        )
        val outcome = parser.parse(multiCardFeed, aliases, accounts, categories)
        assertEquals(ScreenPageKind.UNKNOWN, outcome.pageKind)
        assertNull(outcome.draft)
        assertFalse(outcome.shouldFallbackToLlm)

        // 仅存在两个聊天时间分隔线 + 查看账单详情按钮（如顶部字段刚好滑出）同样拦截
        val multiTimeDividerFeed = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "",
            texts = listOf(
                "昨天 18:40",
                "星巴克",
                "¥32.00",
                "查看账单详情",
                "2026年11月22日",
                "滴滴出行",
                "¥24.50"
            )
        )
        val outcome2 = parser.parse(multiTimeDividerFeed, aliases, accounts, categories)
        assertEquals(ScreenPageKind.UNKNOWN, outcome2.pageKind)
        assertNull(outcome2.draft)
    }

    @Test
    fun ignoresWeChatChatWithRedPacketAndTransferBubbles() {
        val chattingWindow = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.ui.chatting.ChattingUI",
            texts = listOf(
                "返回",
                "张三",
                "昨天 20:10",
                "微信红包",
                "恭喜发财，大吉大利",
                "已被领完",
                "微信转账",
                "¥200.00",
                "对方已收钱"
            )
        )
        val outcome1 = parser.parse(chattingWindow, aliases, accounts, categories)
        assertEquals(ScreenPageKind.UNKNOWN, outcome1.pageKind)
        assertNull(outcome1.draft)

        // 类名退化为空时，聊天页面红包与转账消息气泡同样绝不误触发
        val degradedChatSnapshot = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "",
            texts = listOf(
                "返回",
                "张三",
                "14:20",
                "微信红包",
                "恭喜发财，大吉大利",
                "已被领完",
                "14:22",
                "微信转账",
                "¥200.00",
                "朋友已确认收钱"
            )
        )
        val outcome2 = parser.parse(degradedChatSnapshot, aliases, accounts, categories)
        assertEquals(ScreenPageKind.UNKNOWN, outcome2.pageKind)
        assertNull(outcome2.draft)
        assertFalse(outcome2.shouldFallbackToLlm)
    }

    @Test
    fun ignoresAlipayChatAndServiceFeedMessages() {
        val alipayChat = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "com.alipay.mobile.chatapp.ui.ChatMessageActivity",
            texts = listOf(
                "返回",
                "账单助手",
                "动账提醒",
                "付款金额", "¥19.80",
                "收款方", "美团外卖",
                "点击查看详情"
            )
        )
        val outcome1 = parser.parse(alipayChat, aliases, accounts, categories)
        assertEquals(ScreenPageKind.UNKNOWN, outcome1.pageKind)
        assertNull(outcome1.draft)

        val alipayFeedDegraded = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "",
            texts = listOf(
                "账单助手",
                "10:30",
                "付款金额", "¥19.80",
                "交易对方", "瑞幸咖啡",
                "查看消费明细",
                "11:45",
                "付款金额", "¥35.00",
                "查看账单详情"
            )
        )
        val outcome2 = parser.parse(alipayFeedDegraded, aliases, accounts, categories)
        assertEquals(ScreenPageKind.UNKNOWN, outcome2.pageKind)
        assertNull(outcome2.draft)
        assertFalse(outcome2.shouldFallbackToLlm)
    }

    @Test
    fun stillAccuratelyParsesRealWeChatMMWebViewBillDetailAndWalletPaidSuccessAfterChatGuards() {
        val realWebViewDetail = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.plugin.webview.ui.tools.MMWebViewUI",
            texts = listOf(
                "账单详情",
                "霸王茶姬",
                "-20.00",
                "当前状态", "支付成功",
                "支付时间", "2026-11-22 16:05:10",
                "商品", "伯牙绝弦大杯",
                "支付方式", "零钱",
                "交易单号", "42000099992026112212345678",
                "账单服务", "在此商户的交易",
                "本服务由财付通提供",
                "全部账单"
            )
        )
        val detailOutcome = parser.parse(realWebViewDetail, aliases, accounts, categories)
        assertEquals(ScreenPageKind.BILL_DETAIL, detailOutcome.pageKind)
        assertNotNull(detailOutcome.draft)
        assertEquals(MoneyAmount.parseToMicros("20.00"), detailOutcome.draft!!.origAmountMicros)
        assertEquals("霸王茶姬", detailOutcome.draft!!.merchant)
        assertEquals("42000099992026112212345678", detailOutcome.orderNo)

        val realPaySuccess = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.plugin.wallet_core.ui.WalletPaidSuccessUI",
            texts = listOf("支付成功", "霸王茶姬", "¥20.00", "支付方式", "零钱", "完成")
        )
        val payOutcome = parser.parse(realPaySuccess, aliases, accounts, categories)
        assertEquals(ScreenPageKind.PAY_SUCCESS, payOutcome.pageKind)
        assertNotNull(payOutcome.draft)
        assertEquals(MoneyAmount.parseToMicros("20.00"), payOutcome.draft!!.origAmountMicros)
        assertEquals("霸王茶姬", payOutcome.draft!!.merchant)
        assertEquals("微信零钱", accounts.first { it.id == payOutcome.draft!!.accountId }.name)
    }

    @Test
    fun ignoresPaymentDiscountLineAndPrefersTopBareNegativeHeroAmount() {
        val wechatInlineDiscount = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.plugin.webview.ui.tools.MMWebViewUI",
            texts = listOf(
                "账单详情",
                "瑞幸咖啡",
                "-15.80",
                "支付优惠 -¥3.00",
                "当前状态", "支付成功",
                "支付时间", "2026-11-22 09:15:00",
                "支付方式", "零钱",
                "交易单号", "420000112233445566"
            )
        )
        val outcome1 = parser.parse(wechatInlineDiscount, aliases, accounts, categories)
        assertEquals(ScreenPageKind.BILL_DETAIL, outcome1.pageKind)
        val draft1 = outcome1.draft
        assertNotNull(draft1)
        assertEquals(TransactionType.EXPENSE, draft1!!.type)
        assertEquals(MoneyAmount.parseToMicros("15.80"), draft1.origAmountMicros)
        assertEquals("CNY", draft1.origCurrency)
        assertEquals("瑞幸咖啡", draft1.merchant)

        // 即使顶部裸数字下方出现独立正数/无标签优惠金额，仍优先顶部带符号裸数字，且详情字段之后的独立行不得进入 HERO 区间
        val heroOrderingAndLowerDiscount = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.plugin.webview.ui.tools.MMWebViewUI",
            texts = listOf(
                "账单详情",
                "瑞幸咖啡",
                "-15.80",
                "当前状态", "支付成功",
                "支付优惠", "-¥3.00",
                "¥3.00",
                "支付方式", "零钱",
                "交易单号", "420000112233445567"
            )
        )
        val outcome2 = parser.parse(heroOrderingAndLowerDiscount, aliases, accounts, categories)
        assertEquals(ScreenPageKind.BILL_DETAIL, outcome2.pageKind)
        assertEquals(MoneyAmount.parseToMicros("15.80"), outcome2.draft!!.origAmountMicros)
    }

    @Test
    fun ignoresMultilineDiscountDescriptionAndSubItemsWithoutSwallowingNextFields() {
        val wechatCouponMultiline = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.plugin.webview.ui.tools.MMWebViewUI",
            texts = listOf(
                "账单详情",
                "美团外卖",
                "-25.00",
                "当前状态", "支付成功",
                "优惠说明",
                "微信立减金",
                "-¥5.00",
                "支付时间", "2026-11-22 12:00:00",
                "支付方式", "招商银行信用卡(6688)",
                "交易单号", "420000887766554433"
            )
        )
        val outcome1 = parser.parse(wechatCouponMultiline, aliases, accounts, categories)
        assertEquals(ScreenPageKind.BILL_DETAIL, outcome1.pageKind)
        val draft1 = outcome1.draft
        assertNotNull(draft1)
        assertEquals(MoneyAmount.parseToMicros("25.00"), draft1!!.origAmountMicros)
        assertEquals("美团外卖", draft1.merchant)
        assertEquals("6688", draft1.accountHint)
        assertEquals("招商信用卡6688", accounts.first { it.id == draft1.accountId }.name)
        assertEquals("420000887766554433", draft1.externalOrderNo)

        // 子描述为“满30减5”非字段标签，同样向后穿透跳过关联优惠金额且不吞并下方字段
        val fullReductionMultiline = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.plugin.wallet_core.ui.WalletPaidSuccessUI",
            texts = listOf(
                "支付成功",
                "美团外卖",
                "¥25.00",
                "优惠说明：",
                "满30减5",
                "-¥5.00",
                "支付方式", "招商银行信用卡(6688)",
                "完成"
            )
        )
        val outcome2 = parser.parse(fullReductionMultiline, aliases, accounts, categories)
        assertEquals(ScreenPageKind.PAY_SUCCESS, outcome2.pageKind)
        val draft2 = outcome2.draft
        assertNotNull(draft2)
        assertEquals(MoneyAmount.parseToMicros("25.00"), draft2!!.origAmountMicros)
        assertEquals("招商信用卡6688", accounts.first { it.id == draft2.accountId }.name)
    }

    @Test
    fun prefersActualPaidOverOrderAmountMerchantDiscountAndRedPacketInAlipayDetail() {
        val alipayDetail = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "com.alipay.mobile.bill.detail.ui.BillDetailActivity",
            texts = listOf(
                "账单详情",
                "盒马鲜生",
                "当前状态", "交易成功",
                "原价", "¥35.00",
                "商家优惠", "-¥5.00",
                "红包抵扣", "-¥2.00",
                "实付金额", "¥28.00",
                "付款方式", "花呗",
                "创建时间", "2026-11-22 18:30:00",
                "订单号", "202611222200148899112233"
            )
        )
        val outcome1 = parser.parse(alipayDetail, aliases, accounts, categories)
        assertEquals(ScreenPageKind.BILL_DETAIL, outcome1.pageKind)
        val draft1 = outcome1.draft
        assertNotNull(draft1)
        assertEquals(TransactionType.EXPENSE, draft1!!.type)
        assertEquals(MoneyAmount.parseToMicros("28.00"), draft1.origAmountMicros)
        assertEquals("CNY", draft1.origCurrency)
        assertEquals("盒马鲜生", draft1.merchant)
        assertEquals("支付宝", accounts.first { it.id == draft1.accountId }.name)

        // 含“订单金额”与各种券/补贴/集分宝抵扣共存时仍精确取实付
        val alipayOrderAmountSnapshot = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "BillDetailActivity",
            texts = listOf(
                "账单详情",
                "盒马鲜生",
                "-28.00",
                "当前状态", "交易成功",
                "订单金额", "¥35.00",
                "平台消费券", "-¥4.00",
                "集分宝抵扣", "-¥1.00",
                "商家券", "-¥2.00",
                "实付金额", "¥28.00",
                "付款方式", "支付宝",
                "订单号", "202611222200148899112244"
            )
        )
        val outcome2 = parser.parse(alipayOrderAmountSnapshot, aliases, accounts, categories)
        assertEquals(ScreenPageKind.BILL_DETAIL, outcome2.pageKind)
        assertEquals(MoneyAmount.parseToMicros("28.00"), outcome2.draft!!.origAmountMicros)
    }

    @Test
    fun ignoresInlineDiscountAttachedToPaymentMethodAndPreservesAccountRouting() {
        val twoLinePaymentDiscount = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.plugin.webview.ui.tools.MMWebViewUI",
            texts = listOf(
                "账单详情",
                "霸王茶姬",
                "-18.00",
                "当前状态", "支付成功",
                "支付方式", "招商银行信用卡(6688) (立减¥2.00)",
                "支付时间", "2026-11-22 14:20:00",
                "交易单号", "420000556677889900"
            )
        )
        val outcome1 = parser.parse(twoLinePaymentDiscount, aliases, accounts, categories)
        assertEquals(ScreenPageKind.BILL_DETAIL, outcome1.pageKind)
        val draft1 = outcome1.draft
        assertNotNull(draft1)
        assertEquals(MoneyAmount.parseToMicros("18.00"), draft1!!.origAmountMicros)
        assertEquals("6688", draft1.accountHint)
        assertEquals("招商信用卡6688", accounts.first { it.id == draft1.accountId }.name)

        val inlinePaySuccess = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.plugin.wallet_core.ui.WalletPaidSuccessUI",
            texts = listOf(
                "支付成功",
                "霸王茶姬",
                "¥18.00",
                "付款方式：零钱(立减¥2.00)",
                "完成"
            )
        )
        val outcome2 = parser.parse(inlinePaySuccess, aliases, accounts, categories)
        assertEquals(ScreenPageKind.PAY_SUCCESS, outcome2.pageKind)
        val draft2 = outcome2.draft
        assertNotNull(draft2)
        assertEquals(MoneyAmount.parseToMicros("18.00"), draft2!!.origAmountMicros)
        assertEquals("微信零钱", accounts.first { it.id == draft2.accountId }.name)
    }

    @Test
    fun ignoresInlineDiscountAndCouponTextsOnPaySuccessPage() {
        val paySuccessWithCoupon = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "com.alipay.android.msp.ui.views.MspContainerActivity",
            texts = listOf(
                "支付成功",
                "星巴克",
                "¥26.00 (已优惠¥4.00)",
                "已优惠¥4.00/5元立减金",
                "使用5元立减金",
                "付款方式", "支付宝",
                "完成"
            )
        )
        val outcome = parser.parse(paySuccessWithCoupon, aliases, accounts, categories)
        assertEquals(ScreenPageKind.PAY_SUCCESS, outcome.pageKind)
        val draft = outcome.draft
        assertNotNull(draft)
        assertEquals(TransactionType.EXPENSE, draft!!.type)
        assertEquals(MoneyAmount.parseToMicros("26.00"), draft.origAmountMicros)
        assertEquals("CNY", draft.origCurrency)
        assertEquals("星巴克", draft.merchant)
        assertEquals("餐饮美食", draft.categoryName)
        assertEquals("支付宝", accounts.first { it.id == draft.accountId }.name)
    }

    @Test
    fun resolvesForeignCurrencyWithCnySettlementWhenDiscountAmountAlsoPresent() {
        val foreignWithDiscount = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "com.alipay.mobile.bill.detail.ui.BillDetailActivity",
            texts = listOf(
                "账单详情",
                "OpenAI",
                "-$15.00",
                "实付 ¥102.00",
                "官方立减", "-¥7.20",
                "当前状态", "交易成功",
                "付款方式", "招商银行信用卡(6688)",
                "创建时间", "2026-11-22 10:00:00",
                "订单号", "202611229988776655"
            )
        )
        val outcome1 = parser.parse(foreignWithDiscount, aliases, accounts, categories)
        assertEquals(ScreenPageKind.BILL_DETAIL, outcome1.pageKind)
        val draft1 = outcome1.draft
        assertNotNull(draft1)
        assertEquals("USD", draft1!!.origCurrency)
        assertEquals(MoneyAmount.parseToMicros("15.00"), draft1.origAmountMicros)
        assertEquals(MoneyAmount.parseToMicros("102.00"), draft1.manualAccountAmountMicros)
        assertEquals("招商信用卡6688", accounts.first { it.id == draft1.accountId }.name)

        // 含外币消费金额 + CNY 英雄实付 + 多行立减金时，CNY 结算额仍取 102.00 而非 7.20
        val wechatForeignWithMultilineDiscount = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.plugin.webview.ui.tools.MMWebViewUI",
            texts = listOf(
                "账单详情",
                "OpenAI",
                "-102.00",
                "消费金额 USD 15.00",
                "优惠说明",
                "微信立减金",
                "-¥7.20",
                "当前状态", "支付成功",
                "支付方式", "招商银行信用卡(6688)",
                "交易单号", "420000123498765432"
            )
        )
        val outcome2 = parser.parse(wechatForeignWithMultilineDiscount, aliases, accounts, categories)
        assertEquals(ScreenPageKind.BILL_DETAIL, outcome2.pageKind)
        val draft2 = outcome2.draft
        assertNotNull(draft2)
        assertEquals("USD", draft2!!.origCurrency)
        assertEquals(MoneyAmount.parseToMicros("15.00"), draft2.origAmountMicros)
        assertEquals(MoneyAmount.parseToMicros("102.00"), draft2.manualAccountAmountMicros)
    }

    @Test
    fun doesNotFalseTriggerIgnoredAmountOnCoffeeMerchantProvinceOrYuEBao() {
        val coffeeAndYuEBao = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "BillDetailActivity",
            texts = listOf(
                "账单详情",
                "Starbucks Coffee",
                "-35.00",
                "当前状态", "交易成功",
                "付款方式", "余额宝",
                "创建时间", "2026-11-22 15:00:00",
                "订单号", "202611220000111122"
            )
        )
        val outcome1 = parser.parse(coffeeAndYuEBao, aliases, accounts, categories)
        assertEquals(ScreenPageKind.BILL_DETAIL, outcome1.pageKind)
        assertNotNull(outcome1.draft)
        assertEquals(MoneyAmount.parseToMicros("35.00"), outcome1.draft!!.origAmountMicros)
        assertEquals("Starbucks Coffee", outcome1.draft!!.merchant)

        val provinceMerchant = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.plugin.wallet_core.ui.WalletPaidSuccessUI",
            texts = listOf(
                "支付成功",
                "浙江省杭州市星巴克门店 ¥42.00",
                "完成"
            )
        )
        val outcome2 = parser.parse(provinceMerchant, aliases, accounts, categories)
        assertEquals(ScreenPageKind.PAY_SUCCESS, outcome2.pageKind)
        assertNotNull(outcome2.draft)
        assertEquals(MoneyAmount.parseToMicros("42.00"), outcome2.draft!!.origAmountMicros)
    }

    @Test
    fun parsesRealAlipayPasswordRedPacketIncomeDetailWithoutSwallowingFieldsOrAddPlaceholder() {
        val snapshot = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "com.alipay.mobile.bill.detail.ui.BillDetailActivity",
            texts = listOf(
                "账单详情",
                "阿麦",
                "15元",
                "交易成功",
                "创建时间", "2026-11-20 15:29:19",
                "收款方式", "账户余额",
                "红包说明", "收到口令红包",
                "账单分类", "红包",
                "对方账户", "138****1234",
                "订单号", "202611202200148899001122",
                "标签和备注",
                "备注…", "添加",
                "对此订单有疑问"
            )
        )

        val outcome = parser.parse(snapshot, aliases, accounts, categories)
        assertEquals(ScreenPageKind.BILL_DETAIL, outcome.pageKind)
        assertEquals("202611202200148899001122", outcome.orderNo)

        val draft = outcome.draft
        assertNotNull(draft)
        assertEquals(TransactionType.INCOME, draft!!.type)
        assertEquals(MoneyAmount.parseToMicros("15.00"), draft.origAmountMicros)
        assertEquals("CNY", draft.origCurrency)
        assertEquals("", draft.merchant)
        assertTrue("Expected note to contain 收到口令红包, got: ${draft.note}", draft.note.contains("收到口令红包"))
        assertTrue("Expected note to contain 账户余额, got: ${draft.note}", draft.note.contains("账户余额"))
        assertFalse("Expected note not to contain 添加, got: ${draft.note}", draft.note.contains("添加"))
        assertEquals("支付宝", accounts.first { it.id == draft.accountId }.name)

        val expectedMillis = LocalDateTime.of(2026, 11, 20, 15, 29, 19)
            .atZone(testZone)
            .toInstant()
            .toEpochMilli()
        assertEquals(expectedMillis, draft.timestamp)
    }

    @Test
    fun parsesAlipayQrExpenseWithCashbackAndArrivedKeywordsAsExpense() {
        val signedQrExpense = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "com.alipay.mobile.bill.detail.ui.BillDetailActivity",
            texts = listOf(
                "账单详情",
                "路边煎饼摊",
                "-25.80",
                "交易成功",
                "商品说明", "二维码收款",
                "笔笔返现", "+0.18",
                "已到账",
                "付款方式", "花呗",
                "创建时间", "2026-11-23 08:25:10",
                "订单号", "202611232200140000112233"
            )
        )
        val outcome1 = parser.parse(signedQrExpense, aliases, accounts, categories)
        assertEquals(ScreenPageKind.BILL_DETAIL, outcome1.pageKind)
        val draft1 = outcome1.draft
        assertNotNull(draft1)
        assertEquals(TransactionType.EXPENSE, draft1!!.type)
        assertEquals(MoneyAmount.parseToMicros("25.80"), draft1.origAmountMicros)
        assertEquals("CNY", draft1.origCurrency)
        assertEquals("路边煎饼摊", draft1.merchant)

        // 即使顶部金额不带负号且存在付款方式，二维码收款/笔笔返现/已到账也绝不误判为收入
        val unsignedQrExpense = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "BillDetailActivity",
            texts = listOf(
                "账单详情",
                "路边煎饼摊",
                "25.80",
                "当前状态", "已到账",
                "商品说明", "二维码收款",
                "笔笔返现", "0.18元",
                "到账成功",
                "付款方式", "余额宝",
                "创建时间", "2026-11-23 08:25:10",
                "订单号", "202611232200140000112234"
            )
        )
        val outcome2 = parser.parse(unsignedQrExpense, aliases, accounts, categories)
        assertEquals(ScreenPageKind.BILL_DETAIL, outcome2.pageKind)
        assertEquals(TransactionType.EXPENSE, outcome2.draft!!.type)
        assertEquals(MoneyAmount.parseToMicros("25.80"), outcome2.draft!!.origAmountMicros)
    }

    @Test
    fun mergesSplitDecimalAmountNodesAcrossFormatsAndPreservesGeometry() {
        val splitNegative = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "BillDetailActivity",
            texts = listOf("账单详情", "麦当劳", "-26", ".80", "交易成功", "创建时间", "2026-11-23 12:00:00", "付款方式", "支付宝")
        )
        val out1 = parser.parse(splitNegative, aliases, accounts, categories)
        assertEquals(TransactionType.EXPENSE, out1.draft!!.type)
        assertEquals(MoneyAmount.parseToMicros("26.80"), out1.draft!!.origAmountMicros)

        val splitSignAndDigits = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "BillDetailActivity",
            texts = listOf("账单详情", "麦当劳", "-", "26", ".80", "交易成功", "创建时间", "2026-11-23 12:00:00", "付款方式", "支付宝")
        )
        val out2 = parser.parse(splitSignAndDigits, aliases, accounts, categories)
        assertEquals(TransactionType.EXPENSE, out2.draft!!.type)
        assertEquals(MoneyAmount.parseToMicros("26.80"), out2.draft!!.origAmountMicros)

        val splitCurrencyAndDigits = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "WalletPaidSuccessUI",
            texts = listOf("支付成功", "麦当劳", "¥", "26", ".80", "完成")
        )
        val out3 = parser.parse(splitCurrencyAndDigits, aliases, accounts, categories)
        assertEquals(TransactionType.EXPENSE, out3.draft!!.type)
        assertEquals(MoneyAmount.parseToMicros("26.80"), out3.draft!!.origAmountMicros)

        val splitPositive = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "BillDetailActivity",
            texts = listOf("账单详情", "张三", "+15", ".00", "交易成功", "创建时间", "2026-11-23 12:00:00", "订单号", "2026112300015000")
        )
        val out4 = parser.parse(splitPositive, aliases, accounts, categories)
        assertEquals(TransactionType.INCOME, out4.draft!!.type)
        assertEquals(MoneyAmount.parseToMicros("15.00"), out4.draft!!.origAmountMicros)

        val splitTrailingDot = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "BillDetailActivity",
            texts = listOf("账单详情", "麦当劳", "26.", "80", "交易成功", "创建时间", "2026-11-23 12:00:00", "付款方式", "支付宝")
        )
        val out5 = parser.parse(splitTrailingDot, aliases, accounts, categories)
        assertEquals(TransactionType.EXPENSE, out5.draft!!.type)
        assertEquals(MoneyAmount.parseToMicros("26.80"), out5.draft!!.origAmountMicros)
    }

    @Test
    fun parsesSignedAndCurrencyIntegerAmountsInHeroZoneWhileIgnoringBareCounts() {
        val signedNegativeInt = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "BillDetailActivity",
            texts = listOf(
                "账单详情",
                "便利蜂",
                "-50",
                "交易成功",
                "创建时间", "2026-11-23 13:00:00",
                "付款方式", "花呗",
                "订单号", "2026112300050001"
            )
        )
        val out1 = parser.parse(signedNegativeInt, aliases, accounts, categories)
        assertEquals(TransactionType.EXPENSE, out1.draft!!.type)
        assertEquals(MoneyAmount.parseToMicros("50.00"), out1.draft!!.origAmountMicros)

        val signedPositiveInt = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "BillDetailActivity",
            texts = listOf(
                "账单详情",
                "李四",
                "+200",
                "交易成功",
                "创建时间", "2026-11-23 13:05:00",
                "收款方式", "余额宝",
                "订单号", "2026112300050002"
            )
        )
        val out2 = parser.parse(signedPositiveInt, aliases, accounts, categories)
        assertEquals(TransactionType.INCOME, out2.draft!!.type)
        assertEquals(MoneyAmount.parseToMicros("200.00"), out2.draft!!.origAmountMicros)

        val currencyIntAndStrayCounter = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "BillDetailActivity",
            texts = listOf(
                "账单详情",
                "3",
                "便利蜂",
                "¥15",
                "交易成功",
                "创建时间", "2026-11-23 13:10:00",
                "付款方式", "余额"
            )
        )
        val out3 = parser.parse(currencyIntAndStrayCounter, aliases, accounts, categories)
        assertEquals(TransactionType.EXPENSE, out3.draft!!.type)
        assertEquals(MoneyAmount.parseToMicros("15.00"), out3.draft!!.origAmountMicros)
    }

    @Test
    fun prefersUpperHalfHeroVisualWithLargerHeightPxOverSmallFontAmounts() {
        val nodes = listOf(
            ScreenTextNode("账单详情", topPx = 80, heightPx = 44),
            ScreenTextNode("喜茶", topPx = 200, heightPx = 48),
            // 即使小字金额出现在大字主金额之前（例如顶部小角标），仍应被 HERO_VISUAL 压倒
            ScreenTextNode("¥3.00", topPx = 280, heightPx = 36),
            ScreenTextNode("-48", topPx = 340, heightPx = 120),
            ScreenTextNode(".00", topPx = 390, heightPx = 64),
            ScreenTextNode("交易成功", topPx = 500, heightPx = 40),
            ScreenTextNode("创建时间", topPx = 640, heightPx = 40),
            ScreenTextNode("2026-11-23 15:00:00", topPx = 640, heightPx = 40),
            ScreenTextNode("付款方式", topPx = 720, heightPx = 40),
            ScreenTextNode("支付宝", topPx = 720, heightPx = 40),
            ScreenTextNode("订单号", topPx = 800, heightPx = 40),
            ScreenTextNode("2026112300048001", topPx = 800, heightPx = 40)
        )
        val snapshot = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "BillDetailActivity",
            texts = nodes.map { it.text },
            nodes = nodes,
            screenHeightPx = 2400
        )

        val outcome = parser.parse(snapshot, aliases, accounts, categories)
        assertEquals(ScreenPageKind.BILL_DETAIL, outcome.pageKind)
        val draft = outcome.draft
        assertNotNull(draft)
        assertEquals(TransactionType.EXPENSE, draft!!.type)
        assertEquals(MoneyAmount.parseToMicros("48.00"), draft.origAmountMicros)

        // 无正负号的几何大字 "15元" (heightPx=120) 同样压倒带负号的小字 "¥3.00" (heightPx=36)
        val incomeNodes = listOf(
            ScreenTextNode("账单详情", topPx = 80, heightPx = 42),
            ScreenTextNode("阿麦", topPx = 200, heightPx = 46),
            ScreenTextNode("-¥3.00", topPx = 270, heightPx = 36),
            ScreenTextNode("15元", topPx = 340, heightPx = 120),
            ScreenTextNode("交易成功", topPx = 500, heightPx = 40),
            ScreenTextNode("收款方式", topPx = 660, heightPx = 40),
            ScreenTextNode("账户余额", topPx = 660, heightPx = 40),
            ScreenTextNode("创建时间", topPx = 740, heightPx = 40),
            ScreenTextNode("2026-11-20 15:29:19", topPx = 740, heightPx = 40)
        )
        val incomeSnapshot = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "BillDetailActivity",
            texts = incomeNodes.map { it.text },
            nodes = incomeNodes,
            screenHeightPx = 2400
        )
        val incomeOutcome = parser.parse(incomeSnapshot, aliases, accounts, categories)
        assertEquals(TransactionType.INCOME, incomeOutcome.draft!!.type)
        assertEquals(MoneyAmount.parseToMicros("15.00"), incomeOutcome.draft!!.origAmountMicros)
    }

    @Test
    fun ignoresAlipayTouchPayDiscountConsumerGoldAndSavingsKeywords() {
        val snapshot = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "com.alipay.mobile.bill.detail.ui.BillDetailActivity",
            texts = listOf(
                "账单详情",
                "肯德基",
                "交易成功",
                "原价", "¥38.00",
                "商家优惠", "-¥5.00",
                "碰一下立减", "-¥3.00",
                "消费金", "-¥2.00",
                "花呗金", "-¥1.00",
                "鼓励金", "-¥0.50",
                "体验金", "-¥1.00",
                "淘金币", "-¥0.50",
                "共省13.00元",
                "笔笔攒 1.88元",
                "运费险 0.50元",
                "实付金额", "¥25.00",
                "付款方式", "花呗",
                "创建时间", "2026-11-23 12:10:00",
                "订单号", "202611232200148899007788"
            )
        )

        val outcome = parser.parse(snapshot, aliases, accounts, categories)
        assertEquals(ScreenPageKind.BILL_DETAIL, outcome.pageKind)
        val draft = outcome.draft
        assertNotNull(draft)
        assertEquals(TransactionType.EXPENSE, draft!!.type)
        assertEquals(MoneyAmount.parseToMicros("25.00"), draft.origAmountMicros)
        assertEquals("CNY", draft.origCurrency)
        assertEquals("肯德基", draft.merchant)
        assertEquals(MoneyAmount.parseToMicros("13.00"), outcome.discountAmountMicros)
    }

    @Test
    fun doesNotReverseExpenseWhenRefundDetailEntryOrPartialRefundAppears() {
        val partialRefundSigned = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "BillDetailActivity",
            texts = listOf(
                "账单详情",
                "优衣库",
                "-68.00",
                "当前状态", "部分已退",
                "付款方式", "招商银行信用卡(6688)",
                "创建时间", "2026-11-23 14:00:00",
                "订单号", "202611232200148899009900",
                "退款详情",
                "查看退款详情"
            )
        )
        val outcome1 = parser.parse(partialRefundSigned, aliases, accounts, categories)
        assertEquals(ScreenPageKind.BILL_DETAIL, outcome1.pageKind)
        assertEquals(TransactionType.EXPENSE, outcome1.draft!!.type)
        assertEquals(MoneyAmount.parseToMicros("68.00"), outcome1.draft!!.origAmountMicros)
        assertEquals("招商信用卡6688", accounts.first { it.id == outcome1.draft!!.accountId }.name)

        // 即使顶部金额无负号，仅有付款方式与部分已退/退款详情入口，仍保持 EXPENSE
        val partialRefundUnsigned = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "BillDetailActivity",
            texts = listOf(
                "账单详情",
                "优衣库",
                "¥68.00",
                "部分已退",
                "付款方式", "花呗",
                "创建时间", "2026-11-23 14:00:00",
                "订单号", "202611232200148899009901",
                "退款详情"
            )
        )
        val outcome2 = parser.parse(partialRefundUnsigned, aliases, accounts, categories)
        assertEquals(ScreenPageKind.BILL_DETAIL, outcome2.pageKind)
        assertEquals(TransactionType.EXPENSE, outcome2.draft!!.type)
        assertEquals(MoneyAmount.parseToMicros("68.00"), outcome2.draft!!.origAmountMicros)
    }

    @Test
    fun ignoresAlipayRedPacketAndMixedPaymentBreakdownWithoutLeakingSubAmounts() {
        val mixedPaymentSnapshot = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "BillDetailActivity",
            texts = listOf(
                "账单详情",
                "美团",
                "-18.00",
                "交易成功",
                "付款方式", "花呗 15.00 + 红包 3.00",
                "组合支付",
                "支付宝红包 3.00元",
                "支付宝红包",
                "3.00元",
                "创建时间", "2026-11-23 18:00:00",
                "订单号", "202611232200148899005566"
            )
        )

        val outcome = parser.parse(mixedPaymentSnapshot, aliases, accounts, categories)
        assertEquals(ScreenPageKind.BILL_DETAIL, outcome.pageKind)
        val draft = outcome.draft
        assertNotNull(draft)
        assertEquals(TransactionType.EXPENSE, draft!!.type)
        assertEquals(MoneyAmount.parseToMicros("18.00"), draft.origAmountMicros)
        assertEquals("美团", draft.merchant)
        assertFalse("Expected note not to contain discount sub-item 红包 3.00, got: ${draft.note}", draft.note.contains("红包 3.00"))
    }

    @Test
    fun preservesHeroBareDecimalWhenCategoryMerchantAndDiscountLikeGoodsAppearAboveIt() {
        val snapshot = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "BillDetailActivity",
            texts = listOf(
                "账单详情",
                "账单分类", "餐饮美食",
                "商户", "蓝蛙",
                "商品说明", "美团满30减5",
                "-25.80",
                "当前状态", "支付成功",
                "支付时间", "2026-11-23 19:00:00",
                "支付方式", "余额",
                "交易单号", "420000111122223333"
            )
        )

        val outcome = parser.parse(snapshot, aliases, accounts, categories)
        assertEquals(ScreenPageKind.BILL_DETAIL, outcome.pageKind)
        val draft = outcome.draft
        assertNotNull(draft)
        assertEquals(TransactionType.EXPENSE, draft!!.type)
        assertEquals(MoneyAmount.parseToMicros("25.80"), draft.origAmountMicros)
        assertEquals("蓝蛙", draft.merchant)
        assertTrue("Expected note to contain 美团满30减5, got: ${draft.note}", draft.note.contains("美团满30减5"))
        assertTrue("Expected note to contain 余额, got: ${draft.note}", draft.note.contains("余额"))
    }

    @Test
    fun filtersAllUiPlaceholdersAndAllowsWalletBalanceNamesInPaymentMethod() {
        val snapshot = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "BillDetailActivity",
            texts = listOf(
                "账单详情",
                "去添加",
                "全家便利店",
                "-12.50",
                "当前状态", "交易成功",
                "付款方式", "零钱通",
                "商品说明", "未设置",
                "备注...", "暂无",
                "创建时间", "2026-11-23 20:00:00",
                "订单号", "202611232200148899003344"
            )
        )

        val outcome = parser.parse(snapshot, aliases, accounts, categories)
        assertEquals(ScreenPageKind.BILL_DETAIL, outcome.pageKind)
        val draft = outcome.draft
        assertNotNull(draft)
        assertEquals(TransactionType.EXPENSE, draft!!.type)
        assertEquals(MoneyAmount.parseToMicros("12.50"), draft.origAmountMicros)
        assertEquals("全家便利店", draft.merchant)
        assertTrue("Expected note to contain 零钱通, got: ${draft.note}", draft.note.contains("零钱通"))
        assertFalse(draft.note.contains("未设置"))
        assertFalse(draft.note.contains("暂无"))
        assertFalse(draft.note.contains("去添加"))
    }

    @Test
    fun parsesAlipayDirectionalTakeoutDetailWithWelfareAndJianjiankaDiscounts() {
        // 原样复现用户提供的真实支付宝「淘宝闪购」详情页捕获报文
        val snapshot = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "com.alipay.mobile.bill.detail.ui.BillDetailActivity",
            texts = listOf(
                "淘宝闪购",
                "支出17.28元",
                "交易成功",
                "网商银行福利金抵扣",
                "-0.02",
                "支付宝减减卡",
                "-0.20",
                "支付时间",
                "2026-11-22 03:03:46",
                "付款方式",
                "网商银行储蓄卡(6978)",
                "商品说明",
                "享哆味汉堡炸鸡(蔡顺路店)外卖订单",
                "支付奖励",
                "立即领取2积分",
                "更多",
                "账单管理",
                "已解锁\"炸鸡汉堡\"贴纸，去兑换好礼",
                "账单分类",
                "餐饮美食",
                "标签",
                "为您推荐",
                "三餐",
                "计入收支",
                "备注",
                "联系商家",
                "查看往来记录",
                "AA收款",
                "往来流水证明",
                "申请电子回单"
            )
        )

        val outcome = parser.parse(snapshot, aliases, accounts, categories)
        assertEquals(ScreenPageKind.BILL_DETAIL, outcome.pageKind)
        assertFalse(outcome.shouldFallbackToLlm)
        val draft = outcome.draft
        assertNotNull(draft)
        assertEquals(TransactionType.EXPENSE, draft!!.type)
        assertEquals(MoneyAmount.parseToMicros("17.28"), draft.origAmountMicros)
        assertEquals("CNY", draft.origCurrency)
        assertEquals("淘宝闪购", draft.merchant)
        assertEquals("6978", draft.accountHint)
        assertTrue("Expected note to contain 享哆味汉堡炸鸡, got: ${draft.note}", draft.note.contains("享哆味汉堡炸鸡"))
        assertFalse(draft.note.contains("联系商家"))
        assertFalse(draft.note.contains("AA收款"))
    }

    @Test
    fun parsesAlipayRedPacketSendDetailWithDirectionalIntegerAmount() {
        // 原样复现用户提供的真实支付宝「支付宝红包」支出详情页捕获报文
        val snapshot = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "com.alipay.mobile.bill.detail.ui.BillDetailActivity",
            texts = listOf(
                "支付宝红包",
                "支出55元",
                "交易成功",
                "创建时间",
                "2026-11-20 14:27:31",
                "付款方式",
                "网商银行储蓄卡(6978)",
                "红包说明",
                "发口令红包",
                "服务详情",
                "红包",
                "进入小程序",
                "更多",
                "账单管理",
                "我的消费图鉴",
                "账单分类",
                "转账红包",
                "标签",
                "为您推荐",
                "发红包",
                "计入收支",
                "备注",
                "AA收款"
            )
        )

        val outcome = parser.parse(snapshot, aliases, accounts, categories)
        assertEquals(ScreenPageKind.BILL_DETAIL, outcome.pageKind)
        assertFalse(outcome.shouldFallbackToLlm)
        val draft = outcome.draft
        assertNotNull(draft)
        assertEquals(TransactionType.EXPENSE, draft!!.type)
        assertEquals(MoneyAmount.parseToMicros("55.00"), draft.origAmountMicros)
        assertEquals("CNY", draft.origCurrency)
        assertEquals("支付宝红包", draft.merchant)
        assertEquals("6978", draft.accountHint)
        assertTrue("Expected note to contain 发口令红包, got: ${draft.note}", draft.note.contains("发口令红包"))
        assertFalse(draft.note.contains("AA收款"))
    }

    @Test
    fun blocksUnknownDiscountCardBelowStatusLineFromOverridingTopHeroAmount() {
        // 结构性防卫测试：即使出现词典未收录的新名称优惠卡，只要位于“交易成功”之后且顶部已有主金额，也绝不能反杀主金额
        val snapshot = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "BillDetailActivity",
            texts = listOf(
                "喜茶",
                "支出28.50元",
                "交易成功",
                "神秘盲盒卡",
                "-1.50",
                "支付时间", "2026-11-23 15:00:00",
                "付款方式", "花呗",
                "商品说明", "多肉葡萄",
                "账单详情"
            )
        )

        val outcome = parser.parse(snapshot, aliases, accounts, categories)
        assertEquals(ScreenPageKind.BILL_DETAIL, outcome.pageKind)
        val draft = outcome.draft
        assertNotNull(draft)
        assertEquals(TransactionType.EXPENSE, draft!!.type)
        assertEquals(MoneyAmount.parseToMicros("28.50"), draft.origAmountMicros)
        assertEquals("喜茶", draft.merchant)
    }

    @Test
    fun parsesPinduoduoTaobaoAndJdPaidOrderDetailsWithRealStoreGoodsAndTags() = runTest {
        val fullAccDao = FakeAccountDao()
        val fullAliasDao = FakeAccountAliasDao()
        val fullCatDao = FakeCategoryDao()
        DefaultSeedData.ensureAccountsAndTransitCard(fullAccDao, fullAliasDao)
        DefaultSeedData.ensurePresetCategories(fullCatDao)
        val fullAccounts = fullAccDao.getAll()
        val fullAliases = fullAliasDao.getEnabled()
        val fullCategories = fullCatDao.getAll()

        val pddSnapshot = ScreenSnapshot(
            packageName = "com.xunmeng.pinduoduo",
            className = "com.xunmeng.pinduoduo.activity.NewPageActivity",
            texts = listOf(
                "订单详情",
                "买家已付款",
                "南极人家纺旗舰店 >",
                "纯棉四件套全棉床上用品被套床单",
                "2.0m床-水墨灰 x1",
                "¥109.00",
                "商品总价 ¥129.00",
                "百亿补贴 -¥20.00",
                "实付款 ¥99.00",
                "订单编号：241123-123456789012345",
                "付款时间：2026-11-23 14:20:10"
            )
        )
        val pddOutcome = parser.parse(pddSnapshot, fullAliases, fullAccounts, fullCategories)
        assertEquals(ScreenPageKind.ORDER_DETAIL, pddOutcome.pageKind)
        val pddDraft = pddOutcome.draft
        assertNotNull(pddDraft)
        assertEquals("SCREEN_ORDER_DETAIL", pddDraft!!.parserUsed)
        assertEquals(TransactionType.EXPENSE, pddDraft.type)
        assertEquals(MoneyAmount.parseToMicros("99.00"), pddDraft.origAmountMicros)
        assertEquals("南极人家纺旗舰店", pddDraft.merchant)
        assertEquals("家居日用", pddDraft.categoryName)
        assertTrue(pddDraft.note.contains("纯棉四件套"))
        assertEquals("241123-123456789012345", pddDraft.externalOrderNo)
        assertEquals(listOf("拼多多"), TagTextCodec.parse(pddDraft.tags))

        val taobaoSnapshot = ScreenSnapshot(
            packageName = "com.taobao.taobao",
            className = "com.taobao.order.detail.OrderDetailActivity",
            texts = listOf(
                "订单详情",
                "买家已付款",
                "收货人：张三 138****1234",
                "北京市朝阳区建国路88号",
                "优衣库官方旗舰店 >",
                "男装 法兰绒格子衬衫 长袖",
                "颜色:藏青;尺码:L x1",
                "¥149.00",
                "店铺优惠 -¥20.00",
                "实付款",
                "¥129.00",
                "订单编号",
                "394857102938475601",
                "成交时间",
                "2026-11-23 15:10:00"
            )
        )
        val tbOutcome = parser.parse(taobaoSnapshot, fullAliases, fullAccounts, fullCategories)
        assertEquals(ScreenPageKind.ORDER_DETAIL, tbOutcome.pageKind)
        val tbDraft = tbOutcome.draft!!
        assertEquals(MoneyAmount.parseToMicros("129.00"), tbDraft.origAmountMicros)
        assertEquals("优衣库官方旗舰店", tbDraft.merchant)
        assertEquals("服饰鞋包", tbDraft.categoryName)
        assertTrue(tbDraft.note.contains("法兰绒格子衬衫"))
        assertEquals("394857102938475601", tbDraft.externalOrderNo)
        assertEquals(listOf("淘宝"), TagTextCodec.parse(tbDraft.tags))

        val jdSnapshot = ScreenSnapshot(
            packageName = "com.jingdong.app.mall",
            className = "com.jd.lib.ordercenter.detail.OrderDetailActivity",
            texts = listOf(
                "订单详情",
                "已完成",
                "Logitech罗技京东自营旗舰店 >",
                "罗技 MX Master 3S 无线蓝牙鼠标",
                "石墨黑 x1",
                "商品总额 ¥599.00",
                "京豆 -¥10.00",
                "运费 ¥0.00",
                "实付款：¥549.00",
                "订单号：293847561029"
            )
        )
        val jdOutcome = parser.parse(jdSnapshot, fullAliases, fullAccounts, fullCategories)
        assertEquals(ScreenPageKind.ORDER_DETAIL, jdOutcome.pageKind)
        val jdDraft = jdOutcome.draft!!
        assertEquals(MoneyAmount.parseToMicros("549.00"), jdDraft.origAmountMicros)
        assertEquals("Logitech罗技京东自营旗舰店", jdDraft.merchant)
        assertEquals("数码配件", jdDraft.categoryName)
        assertTrue(jdDraft.note.contains("罗技 MX Master 3S"))
        assertEquals(listOf("京东"), TagTextCodec.parse(jdDraft.tags))
    }

    @Test
    fun parsesMeituanTakeoutAndElemeDeliveredOrderDetailsIgnoringFeesAndCoupons() = runTest {
        val fullAccDao = FakeAccountDao()
        val fullAliasDao = FakeAccountAliasDao()
        val fullCatDao = FakeCategoryDao()
        DefaultSeedData.ensureAccountsAndTransitCard(fullAccDao, fullAliasDao)
        DefaultSeedData.ensurePresetCategories(fullCatDao)
        val fullAccounts = fullAccDao.getAll()
        val fullAliases = fullAliasDao.getEnabled()
        val fullCategories = fullCatDao.getAll()

        val meituanSnapshot = ScreenSnapshot(
            packageName = "com.sankuai.meituan.takeoutnew",
            className = "com.sankuai.waimai.bussiness.order.detail.WMOrderDetailActivity",
            texts = listOf(
                "订单详情",
                "已送达",
                "蜜雪冰城(观音桥店) >",
                "冰鲜柠檬水",
                "正常冰/标准糖",
                "x1",
                "¥4.00",
                "满天星奶茶",
                "热/七分糖",
                "x1",
                "¥8.00",
                "打包费 ¥1.00",
                "配送费 ¥3.00",
                "美团红包 -¥3.00",
                "神券 -¥1.00",
                "实付 ¥12.00",
                "订单号码 10293847561029384"
            )
        )
        val mtOutcome = parser.parse(meituanSnapshot, fullAliases, fullAccounts, fullCategories)
        assertEquals(ScreenPageKind.ORDER_DETAIL, mtOutcome.pageKind)
        val mtDraft = mtOutcome.draft!!
        assertEquals(MoneyAmount.parseToMicros("12.00"), mtDraft.origAmountMicros)
        assertEquals("蜜雪冰城(观音桥店)", mtDraft.merchant)
        assertTrue(mtDraft.note.contains("冰鲜柠檬水"))
        assertTrue(mtDraft.note.contains("满天星奶茶"))
        assertEquals("外卖", mtDraft.categoryName)
        assertEquals(listOf("美团"), TagTextCodec.parse(mtDraft.tags))

        val elemeSnapshot = ScreenSnapshot(
            packageName = "me.ele",
            className = "me.ele.order.detail.OrderDetailActivity",
            texts = listOf(
                "订单详情",
                "商品已送达",
                "肯德基宅急送（中关村店）",
                "香辣鸡腿堡套餐 x1",
                "¥29.00",
                "上校鸡块 x1",
                "¥12.50",
                "餐盒费 ¥1.50",
                "餐具费 ¥0.00",
                "配送费 ¥5.00",
                "店铺立减 -¥5.00",
                "合计实付 ¥43.00",
                "订单号：8829103847561920"
            )
        )
        val eleOutcome = parser.parse(elemeSnapshot, fullAliases, fullAccounts, fullCategories)
        assertEquals(ScreenPageKind.ORDER_DETAIL, eleOutcome.pageKind)
        val eleDraft = eleOutcome.draft!!
        assertEquals(MoneyAmount.parseToMicros("43.00"), eleDraft.origAmountMicros)
        assertEquals("肯德基宅急送（中关村店）", eleDraft.merchant)
        assertTrue(eleDraft.note.contains("香辣鸡腿堡套餐"))
        assertTrue(eleDraft.note.contains("上校鸡块"))
        assertEquals("外卖", eleDraft.categoryName)
        assertEquals(listOf("饿了么"), TagTextCodec.parse(eleDraft.tags))
    }

    @Test
    fun doesNotMisfireOnEcommerceCartProductDetailPendingPaymentOrOrderList() {
        val productDetail = ScreenSnapshot(
            packageName = "com.taobao.taobao",
            className = "ProductDetailActivity",
            texts = listOf("优衣库男装法兰绒衬衫", "¥149.00", "加入购物车", "立即购买", "猜你喜欢")
        )
        val productOutcome = parser.parse(productDetail, aliases, accounts, categories)
        assertEquals(ScreenPageKind.UNKNOWN, productOutcome.pageKind)
        assertNull(productOutcome.draft)

        val cartCheckout = ScreenSnapshot(
            packageName = "com.xunmeng.pinduoduo",
            className = "CartActivity",
            texts = listOf("购物车", "纯棉四件套", "实付 ¥99.00", "去结算", "提交订单")
        )
        val cartOutcome = parser.parse(cartCheckout, aliases, accounts, categories)
        assertEquals(ScreenPageKind.UNKNOWN, cartOutcome.pageKind)
        assertNull(cartOutcome.draft)

        val unpaidOrder = ScreenSnapshot(
            packageName = "com.jingdong.app.mall",
            className = "OrderDetailActivity",
            texts = listOf("订单详情", "等待买家付款", "实付款 ¥299.00", "立即下单", "订单号：12345678", "待付款")
        )
        val unpaidOutcome = parser.parse(unpaidOrder, aliases, accounts, categories)
        assertEquals(ScreenPageKind.UNKNOWN, unpaidOutcome.pageKind)
        assertNull(unpaidOutcome.draft)

        val orderListWithHeader = ScreenSnapshot(
            packageName = "com.taobao.taobao",
            className = "OrderListActivity",
            texts = listOf(
                "全部订单",
                "交易成功", "南极人家纺旗舰店", "实付 ¥99.00", "订单号：11111111", "再来一单",
                "交易成功", "三只松鼠旗舰店", "实付 ¥49.00", "订单号：22222222", "再来一单",
                "猜你喜欢"
            )
        )
        val listOutcome = parser.parse(orderListWithHeader, aliases, accounts, categories)
        assertEquals(ScreenPageKind.UNKNOWN, listOutcome.pageKind)
        assertNull(listOutcome.draft)

        val scrolledMultiOrderCards = ScreenSnapshot(
            packageName = "com.xunmeng.pinduoduo",
            className = "OrderListActivity",
            texts = listOf(
                "交易成功", "店铺A", "实付 ¥99.00", "订单号：11111111",
                "交易成功", "店铺B", "实付 ¥49.00", "订单号：22222222"
            )
        )
        val multiOutcome = parser.parse(scrolledMultiOrderCards, aliases, accounts, categories)
        assertEquals(ScreenPageKind.UNKNOWN, multiOutcome.pageKind)
        assertNull(multiOutcome.draft)
    }

    @Test
    fun unpacksWeChatAndAlipayPlatformShellMerchantFromGoodsForAccurateSubcategory() = runTest {
        val fullAccDao = FakeAccountDao()
        val fullAliasDao = FakeAccountAliasDao()
        val fullCatDao = FakeCategoryDao()
        DefaultSeedData.ensureAccountsAndTransitCard(fullAccDao, fullAliasDao)
        DefaultSeedData.ensurePresetCategories(fullCatDao)
        val fullAccounts = fullAccDao.getAll()
        val fullAliases = fullAliasDao.getEnabled()
        val fullCategories = fullCatDao.getAll()

        val wechatPddCatFood = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.plugin.webview.ui.tools.MMWebViewUI",
            texts = listOf(
                "账单详情",
                "拼多多平台商户",
                "-59.90",
                "当前状态", "支付成功",
                "商品", "拼多多订单-241123998877665544-皇家猫粮全价成猫粮2kg",
                "商户全称", "上海寻梦信息技术有限公司",
                "支付方式", "零钱",
                "交易单号", "4200001234567890"
            )
        )
        val outcome1 = parser.parse(wechatPddCatFood, fullAliases, fullAccounts, fullCategories)
        assertEquals(ScreenPageKind.BILL_DETAIL, outcome1.pageKind)
        val draft1 = outcome1.draft!!
        assertEquals(MoneyAmount.parseToMicros("59.90"), draft1.origAmountMicros)
        assertEquals("宠物口粮", draft1.categoryName)
        assertTrue(draft1.merchant.contains("皇家猫粮"))
        assertTrue(draft1.note.contains("皇家猫粮"))
        assertEquals(listOf("拼多多"), TagTextCodec.parse(draft1.tags))

        val wechatPddShop = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.plugin.webview.ui.tools.MMWebViewUI",
            texts = listOf(
                "账单详情",
                "拼多多平台商户",
                "-99.00",
                "当前状态", "支付成功",
                "商品", "拼多多订单-南极人家纺旗舰店 纯棉四件套",
                "支付方式", "零钱",
                "交易单号", "4200001234567899"
            )
        )
        val outcome2 = parser.parse(wechatPddShop, fullAliases, fullAccounts, fullCategories)
        assertEquals(ScreenPageKind.BILL_DETAIL, outcome2.pageKind)
        val draft2 = outcome2.draft!!
        assertEquals("南极人家纺旗舰店", draft2.merchant)
        assertEquals("家居日用", draft2.categoryName)
        assertEquals(listOf("拼多多"), TagTextCodec.parse(draft2.tags))
    }

    @Test
    fun parsesXiaomiWalletTransitSwipeResultAndIgnoresEntryOnlyPage() = runTest {
        val fullAccDao = FakeAccountDao()
        val fullAliasDao = FakeAccountAliasDao()
        val fullCatDao = FakeCategoryDao()
        DefaultSeedData.ensureAccountsAndTransitCard(fullAccDao, fullAliasDao)
        DefaultSeedData.ensurePresetCategories(fullCatDao)
        val fullAccounts = fullAccDao.getAll()
        val fullAliases = fullAliasDao.getEnabled()
        val fullCategories = fullCatDao.getAll()

        val swipeResult = ScreenSnapshot(
            packageName = "com.miui.tsmclient",
            className = "com.miui.tsmclient.ui.QuickCardActivity",
            texts = listOf("重庆畅通卡", "刷卡成功", "-2.00", "卡内余额 38.50元")
        )
        val swipeOutcome = parser.parse(swipeResult, fullAliases, fullAccounts, fullCategories)
        assertEquals(ScreenPageKind.PAY_SUCCESS, swipeOutcome.pageKind)
        val swipeDraft = swipeOutcome.draft!!
        assertEquals(TransactionType.EXPENSE, swipeDraft.type)
        assertEquals(MoneyAmount.parseToMicros("2.00"), swipeDraft.origAmountMicros)
        assertEquals("重庆畅通卡", swipeDraft.merchant)
        assertEquals("地铁公交", swipeDraft.categoryName)
        assertEquals("公交卡", fullAccounts.first { it.id == swipeDraft.accountId }.name)
        assertEquals("通勤", swipeDraft.tags)

        val exitInteger = ScreenSnapshot(
            packageName = "com.mipay.wallet",
            className = "com.mipay.wallet.TransitResultActivity",
            texts = listOf("小米钱包", "重庆畅通卡", "出站扣费2元", "卡内余额38.50元")
        )
        val exitOutcome = parser.parse(exitInteger, fullAliases, fullAccounts, fullCategories)
        assertEquals(ScreenPageKind.PAY_SUCCESS, exitOutcome.pageKind)
        val exitDraft = exitOutcome.draft!!
        assertEquals(MoneyAmount.parseToMicros("2.00"), exitDraft.origAmountMicros)
        assertEquals("重庆畅通卡", exitDraft.merchant)
        assertEquals("地铁公交", exitDraft.categoryName)
        assertEquals("通勤", exitDraft.tags)

        val entryOnly = ScreenSnapshot(
            packageName = "com.miui.tsmclient",
            className = "com.miui.tsmclient.ui.QuickCardActivity",
            texts = listOf("重庆畅通卡", "进站成功", "闸机已开启", "卡内余额 38.50元")
        )
        val entryOutcome = parser.parse(entryOnly, fullAliases, fullAccounts, fullCategories)
        assertEquals(ScreenPageKind.UNKNOWN, entryOutcome.pageKind)
        assertNull(entryOutcome.draft)
    }

    @Test
    fun classifiesBreakfastPaySuccessAndIgnoresBottomPromoAdsWithoutTagOrCategoryHijack() = runTest {
        val fullAccDao = FakeAccountDao()
        val fullAliasDao = FakeAccountAliasDao()
        val fullCatDao = FakeCategoryDao()
        DefaultSeedData.ensureAccountsAndTransitCard(fullAccDao, fullAliasDao)
        DefaultSeedData.ensurePresetCategories(fullCatDao)
        val fullAccounts = fullAccDao.getAll()
        val fullAliases = fullAliasDao.getEnabled()
        val fullCategories = fullCatDao.getAll()

        // 1. 支付成功页 + 稍等一下过渡占位文案 -> 三餐外食（有自建“早餐”时命中“早餐”），无淘宝/网购标签
        val loadingPaySuccess = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.plugin.wallet_core.ui.WalletPaidSuccessUI",
            texts = listOf(
                "支付成功",
                "逍遥优质胡辣汤（**华）",
                "¥5.50",
                "稍等一下...",
                "完成"
            )
        )
        val loadingOutcome = parser.parse(loadingPaySuccess, fullAliases, fullAccounts, fullCategories)
        assertEquals(ScreenPageKind.PAY_SUCCESS, loadingOutcome.pageKind)
        val loadingDraft = loadingOutcome.draft!!
        assertEquals("逍遥优质胡辣汤", loadingDraft.merchant)
        assertEquals(MoneyAmount.parseToMicros("5.50"), loadingDraft.origAmountMicros)
        assertEquals("三餐外食", loadingDraft.categoryName)
        assertFalse(TagTextCodec.parse(loadingDraft.tags).contains("淘宝"))
        assertFalse(TagTextCodec.parse(loadingDraft.tags).contains("网购"))

        val categoriesWithBreakfast = fullCategories + CategoryEntity(
            id = 9999L,
            name = "早餐",
            type = TransactionType.EXPENSE
        )
        val customBreakfastOutcome = parser.parse(loadingPaySuccess, fullAliases, fullAccounts, categoriesWithBreakfast)
        assertEquals("早餐", customBreakfastOutcome.draft!!.categoryName)

        // 2. 支付成功页 + 底部摇一摇/淘宝闪购可叠加立减广告 -> 依然命中三餐外食，且 tags 不含淘宝/网购
        val promoHijackAttempt = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.plugin.wallet_core.ui.WalletPaidSuccessUI",
            texts = listOf(
                "支付成功",
                "逍遥优质胡辣汤（**华）",
                "¥5.50",
                "摇一摇有优惠",
                "淘宝闪购可叠加立减",
                "摇一摇有优惠,淘宝闪购可叠加立减,查看",
                "完成"
            )
        )
        val cleanOutcome = parser.parse(promoHijackAttempt, fullAliases, fullAccounts, fullCategories)
        assertEquals(ScreenPageKind.PAY_SUCCESS, cleanOutcome.pageKind)
        val cleanDraft = cleanOutcome.draft!!
        assertEquals("逍遥优质胡辣汤", cleanDraft.merchant)
        assertEquals("三餐外食", cleanDraft.categoryName)
        assertFalse(TagTextCodec.parse(cleanDraft.tags).contains("淘宝"))
        assertFalse(TagTextCodec.parse(cleanDraft.tags).contains("网购"))

        // 无餐饮字眼店名 + 相同淘宝闪购广告 -> 不被劫持为网购百货，tags 为空
        val neutralShopWithPromo = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.plugin.wallet_core.ui.WalletPaidSuccessUI",
            texts = listOf(
                "支付成功",
                "张记小铺（**张）",
                "¥12.00",
                "摇一摇有优惠",
                "淘宝闪购可叠加立减",
                "摇一摇有优惠,淘宝闪购可叠加立减,查看",
                "完成"
            )
        )
        val neutralOutcome = parser.parse(neutralShopWithPromo, fullAliases, fullAccounts, fullCategories)
        assertEquals(ScreenPageKind.PAY_SUCCESS, neutralOutcome.pageKind)
        val neutralDraft = neutralOutcome.draft!!
        assertEquals("张记小铺", neutralDraft.merchant)
        assertEquals("其他支出", neutralDraft.categoryName)
        assertEquals("", neutralDraft.tags)
    }

    @Test
    fun extractsRealMerchantFromWeChatPersonalQrBillDetailInsteadOfNicknameAndPhone() = runTest {
        val fullAccDao = FakeAccountDao()
        val fullAliasDao = FakeAccountAliasDao()
        val fullCatDao = FakeCategoryDao()
        DefaultSeedData.ensureAccountsAndTransitCard(fullAccDao, fullAliasDao)
        DefaultSeedData.ensurePresetCategories(fullCatDao)
        val fullAccounts = fullAccDao.getAll()
        val fullAliases = fullAliasDao.getEnabled()
        val fullCategories = fullCatDao.getAll()

        // 3. 微信个人码账单详情：顶部为个人昵称+手机号，正文为扫二维码付款-给逍遥优质胡辣汤
        val qrBillDetail = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.plugin.webview.ui.tools.MMWebViewUI",
            texts = listOf(
                "账单详情",
                "静涵18238949916",
                "-5.50",
                "当前状态", "支付成功",
                "支付时间", "2026-11-24 08:15:20",
                "商品", "扫二维码付款-给逍遥优质胡辣汤",
                "支付方式", "零钱",
                "交易单号", "42000021562026112412345678",
                "账单服务", "在此商户的交易",
                "本服务由财付通提供",
                "全部账单"
            )
        )
        val outcome = parser.parse(qrBillDetail, fullAliases, fullAccounts, fullCategories)
        assertEquals(ScreenPageKind.BILL_DETAIL, outcome.pageKind)
        val draft = outcome.draft!!
        assertEquals(TransactionType.EXPENSE, draft.type)
        assertEquals(MoneyAmount.parseToMicros("5.50"), draft.origAmountMicros)
        assertEquals("逍遥优质胡辣汤", draft.merchant)
        assertEquals("三餐外食", draft.categoryName)

        // 兼容“向商户付款-给XXX”及微信用户泛昵称、以及收款“二维码收款-来自XXX”
        val qrVariantDetail = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.plugin.webview.ui.tools.MMWebViewUI",
            texts = listOf(
                "账单详情",
                "微信用户",
                "-12.00",
                "当前状态", "支付成功",
                "商品", "向商户付款-给永和大王",
                "支付方式", "零钱",
                "交易单号", "42000021562026112412345679",
                "本服务由财付通提供"
            )
        )
        val variantOutcome = parser.parse(qrVariantDetail, fullAliases, fullAccounts, fullCategories)
        assertEquals("永和大王", variantOutcome.draft!!.merchant)
        assertEquals("三餐外食", variantOutcome.draft!!.categoryName)

        val qrIncomeDetail = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.plugin.webview.ui.tools.MMWebViewUI",
            texts = listOf(
                "账单详情",
                "微信用户",
                "+50.00",
                "当前状态", "已收款",
                "商品", "二维码收款-来自张三",
                "收款方式", "零钱",
                "交易单号", "42000021562026112412345680",
                "本服务由财付通提供"
            )
        )
        val incomeOutcome = parser.parse(qrIncomeDetail, fullAliases, fullAccounts, fullCategories)
        assertEquals(TransactionType.INCOME, incomeOutcome.draft!!.type)
        assertEquals("张三", incomeOutcome.draft!!.merchant)
    }

    @Test
    fun parsesWeChat8066LegacyBillDetailMultilineNodesPayScoreAndSingleJumpLink() {
        // 1. 微信 8.0.66 旧版账单详情：MallOrderTransactionInfoUI / WalletOrderInfoOldUI + 多行合并节点 + 空格分隔字段 + 微信支付分
        val nodes = listOf(
            ScreenTextNode("账单详情", topPx = 80, heightPx = 44),
            ScreenTextNode("星巴克", topPx = 180, heightPx = 48),
            ScreenTextNode("-38.00", topPx = 260, heightPx = 110),
            ScreenTextNode("当前状态\n支付成功", topPx = 420, heightPx = 42),
            ScreenTextNode("支付时间\n2026-11-26 08:15:20", topPx = 500, heightPx = 42),
            ScreenTextNode("商品 星巴克拿铁", topPx = 580, heightPx = 42),
            ScreenTextNode("收款方全称 上海星巴克咖啡经营有限公司", topPx = 660, heightPx = 42),
            ScreenTextNode("支付方式\n招商银行信用卡(6688)", topPx = 740, heightPx = 42),
            ScreenTextNode("交易单号\n4200008066202611260001", topPx = 820, heightPx = 42),
            ScreenTextNode("微信支付分先享后付已免押", topPx = 900, heightPx = 40),
            ScreenTextNode("申请转账电子凭证", topPx = 980, heightPx = 40),
            ScreenTextNode("查看往来转账", topPx = 1040, heightPx = 40),
            ScreenTextNode("对订单有疑问", topPx = 1100, heightPx = 40),
            ScreenTextNode("查看账单详情", topPx = 1160, heightPx = 40)
        )
        val oldUiSnapshot = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.plugin.wallet_core.ui.WalletOrderInfoOldUI",
            texts = nodes.map { it.text },
            nodes = nodes,
            screenHeightPx = 2400
        )
        val oldOutcome = parser.parse(oldUiSnapshot, aliases, accounts, categories)
        assertEquals(ScreenPageKind.BILL_DETAIL, oldOutcome.pageKind)
        assertEquals("4200008066202611260001", oldOutcome.orderNo)
        val oldDraft = oldOutcome.draft!!
        assertEquals(TransactionType.EXPENSE, oldDraft.type)
        assertEquals(MoneyAmount.parseToMicros("38.00"), oldDraft.origAmountMicros)
        assertEquals("星巴克", oldDraft.merchant)
        assertEquals("6688", oldDraft.accountHint)
        assertTrue(oldDraft.note.contains("星巴克拿铁"))
        val expectedMillis = LocalDateTime.of(2026, 11, 26, 8, 15, 20)
            .atZone(testZone)
            .toInstant()
            .toEpochMilli()
        assertEquals(expectedMillis, oldDraft.timestamp)

        // 2. MallOrderTransactionInfoUI + 申请转账电子凭证 锚点（无头部“账单详情”仍可识别）
        val mallOrderSnapshot = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.plugin.order.ui.MallOrderTransactionInfoUI",
            texts = listOf(
                "瑞幸咖啡",
                "-19.90",
                "当前状态 支付完成",
                "支付时间\r\n2026-11-26 09:05:10",
                "商户全称 瑞幸咖啡(北京)有限公司",
                "支付方式 零钱",
                "交易单号 4200008066202611260002",
                "申请转账电子凭证"
            )
        )
        val mallOutcome = parser.parse(mallOrderSnapshot, aliases, accounts, categories)
        assertEquals(ScreenPageKind.BILL_DETAIL, mallOutcome.pageKind)
        assertEquals("4200008066202611260002", mallOutcome.orderNo)
        assertEquals(MoneyAmount.parseToMicros("19.90"), mallOutcome.draft!!.origAmountMicros)
        assertEquals("瑞幸咖啡", mallOutcome.draft!!.merchant)

        // 3. 强账单锚点诊断识别（如关闭状态/无金额详情页触发，服务号卡片不触发）
        val closedBillDetail = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.plugin.wallet_core.ui.WalletOrderInfoOldUI",
            texts = listOf("账单详情", "星巴克", "当前状态", "交易关闭", "交易单号", "4200008066202611260003")
        )
        assertTrue(parser.hasStrongBillDetailAnchors(closedBillDetail))
        val serviceVoucherCard = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "android.widget.FrameLayout",
            texts = listOf("微信支付凭证", "付款金额", "¥38.50", "收款商户", "星巴克", "查看账单详情", "我的账单", "支付服务")
        )
        assertFalse(parser.hasStrongBillDetailAnchors(serviceVoucherCard))
    }

    @Test
    fun cleansBackHomeUiNoisePendingWrapperMaskedRealNameAndP2pCounterpartyNames() = runTest {
        val fullAccDao = FakeAccountDao()
        val fullAliasDao = FakeAccountAliasDao()
        val fullCatDao = FakeCategoryDao()
        DefaultSeedData.ensureAccountsAndTransitCard(fullAccDao, fullAliasDao)
        DefaultSeedData.ensurePresetCategories(fullCatDao)
        val fullAccounts = fullAccDao.getAll()
        val fullAliases = fullAliasDao.getEnabled()
        val fullCategories = fullCatDao.getAll()

        // 1. 支付宝支付成功页含「回首页」：仅回首页作完成按钮时仍可识别为 PAY_SUCCESS，且绝不把「回首页」当成商户
        val alipayBackHomeOnly = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "com.alipay.android.msp.ui.views.MspContainerActivity",
            texts = listOf("支付成功", "¥12.50", "回首页", "继续逛逛", "加载中...")
        )
        val backHomeOnlyOutcome = parser.parse(alipayBackHomeOnly, fullAliases, fullAccounts, fullCategories)
        assertEquals(ScreenPageKind.PAY_SUCCESS, backHomeOnlyOutcome.pageKind)
        assertEquals("", backHomeOnlyOutcome.draft!!.merchant)
        assertEquals(MoneyAmount.parseToMicros("12.50"), backHomeOnlyOutcome.draft!!.origAmountMicros)

        val alipayBackHomeWithMerchant = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "com.alipay.android.msp.ui.views.MspContainerActivity",
            texts = listOf("支付成功", "回首页", "沙县小吃", "¥15.00", "再来一单")
        )
        val backHomeMerchantOutcome = parser.parse(alipayBackHomeWithMerchant, fullAliases, fullAccounts, fullCategories)
        assertEquals(ScreenPageKind.PAY_SUCCESS, backHomeMerchantOutcome.pageKind)
        assertEquals("沙县小吃", backHomeMerchantOutcome.draft!!.merchant)
        assertEquals("三餐外食", backHomeMerchantOutcome.draft!!.categoryName)

        // 2. 「待...确认」/「待...确认收款」解包并保留店名括号
        val pendingConfirm1 = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "WalletOrderInfoOldUI",
            texts = listOf("账单详情", "待逸民超市(两江名居桶装水)确认", "-18.00", "当前状态", "支付成功", "交易单号", "4200001234560001")
        )
        assertEquals(
            "逸民超市(两江名居桶装水)",
            parser.parse(pendingConfirm1, fullAliases, fullAccounts, fullCategories).draft!!.merchant
        )
        val pendingConfirm2 = pendingConfirm1.copy(
            texts = listOf("账单详情", "待逸民超市(两江名居桶装水)确认收款", "-18.00", "当前状态", "支付成功", "交易单号", "4200001234560002")
        )
        assertEquals(
            "逸民超市(两江名居桶装水)",
            parser.parse(pendingConfirm2, fullAliases, fullAccounts, fullCategories).draft!!.merchant
        )
        val pendingConfirm3 = pendingConfirm1.copy(
            texts = listOf("账单详情", "等待逸民超市(两江名居桶装水)确认", "-18.00", "当前状态", "支付成功", "交易单号", "4200001234560003")
        )
        assertEquals(
            "逸民超市(两江名居桶装水)",
            parser.parse(pendingConfirm3, fullAliases, fullAccounts, fullCategories).draft!!.merchant
        )

        // 3. 商户末尾脱敏实名括号清洗
        val maskedSuffixDetail = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "WalletPaidSuccessUI",
            texts = listOf("支付成功", "逍遥优质胡辣汤(**华)", "¥5.50", "完成")
        )
        assertEquals(
            "逍遥优质胡辣汤",
            parser.parse(maskedSuffixDetail, fullAliases, fullAccounts, fullCategories).draft!!.merchant
        )

        // 4. 支付宝收到口令红包（对方 Cc）-> merchant=""，categoryName="收到红包"，note 含收到口令红包
        val alipayReceiveRedPacket = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "com.alipay.mobile.bill.detail.ui.BillDetailActivity",
            texts = listOf(
                "账单详情",
                "Cc",
                "18.88元",
                "交易成功",
                "创建时间", "2026-11-26 10:00:00",
                "收款方式", "账户余额",
                "红包说明", "收到口令红包",
                "账单分类", "红包",
                "订单号", "20261126220014000088"
            )
        )
        val receiveRedOutcome = parser.parse(alipayReceiveRedPacket, fullAliases, fullAccounts, fullCategories)
        assertEquals(ScreenPageKind.BILL_DETAIL, receiveRedOutcome.pageKind)
        val receiveRedDraft = receiveRedOutcome.draft!!
        assertEquals(TransactionType.INCOME, receiveRedDraft.type)
        assertEquals("", receiveRedDraft.merchant)
        assertEquals("收到红包", receiveRedDraft.categoryName)
        assertTrue(receiveRedDraft.note.contains("收到口令红包"))

        // 5. 支付宝发口令红包 -> categoryName="红包礼金"，且保留「支付宝红包」标签商户
        val alipaySendRedPacket = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "com.alipay.mobile.bill.detail.ui.BillDetailActivity",
            texts = listOf(
                "支付宝红包",
                "支出55元",
                "交易成功",
                "创建时间", "2026-11-26 11:00:00",
                "付款方式", "账户余额",
                "红包说明", "发口令红包",
                "订单号", "20261126220014000099"
            )
        )
        val sendRedDraft = parser.parse(alipaySendRedPacket, fullAliases, fullAccounts, fullCategories).draft!!
        assertEquals(TransactionType.EXPENSE, sendRedDraft.type)
        assertEquals("支付宝红包", sendRedDraft.merchant)
        assertEquals("红包礼金", sendRedDraft.categoryName)

        // 6. 微信 P2P 转账对象「张三」与红包对象「Cc」清洗为 ""，而商用扫码「扫二维码付款-给逍遥优质胡辣汤」保留店名
        val wechatP2pTransfer = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.plugin.remittance.ui.RemittanceDetailUI",
            texts = listOf(
                "向张三转账",
                "-200.00",
                "当前状态", "对方已收钱",
                "转账说明", "聚餐AA",
                "转账单号", "100005000120261126001"
            )
        )
        assertEquals("", parser.parse(wechatP2pTransfer, fullAliases, fullAccounts, fullCategories).draft!!.merchant)

        val wechatRedPacketPerson = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.plugin.webview.ui.tools.MMWebViewUI",
            texts = listOf(
                "Cc",
                "-20.00",
                "微信红包",
                "当前状态", "已被领完",
                "交易单号", "100003990120261126002"
            )
        )
        val wechatRedDraft = parser.parse(wechatRedPacketPerson, fullAliases, fullAccounts, fullCategories).draft!!
        assertEquals("", wechatRedDraft.merchant)
        assertEquals("红包礼金", wechatRedDraft.categoryName)

        val commercialQr = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.plugin.webview.ui.tools.MMWebViewUI",
            texts = listOf(
                "账单详情",
                "静涵18238949916",
                "-5.50",
                "当前状态", "支付成功",
                "商品", "扫二维码付款-给逍遥优质胡辣汤",
                "支付方式", "零钱",
                "交易单号", "420000215620261126999"
            )
        )
        assertEquals("逍遥优质胡辣汤", parser.parse(commercialQr, fullAliases, fullAccounts, fullCategories).draft!!.merchant)

        // 购物使用支付宝红包抵扣（带金额）不应误归「红包礼金」
        val meituanWithRedPacketDiscount = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "BillDetailActivity",
            texts = listOf(
                "账单详情",
                "美团",
                "-18.00",
                "交易成功",
                "组合支付",
                "支付宝红包 3.00元",
                "付款方式", "花呗",
                "订单号", "20261126220014000123"
            )
        )
        val meituanDraft = parser.parse(meituanWithRedPacketDiscount, fullAliases, fullAccounts, fullCategories).draft!!
        assertEquals("三餐外食", meituanDraft.categoryName)
    }

    @Test
    fun validatesWeChat8066SafeWindowClassesAndAccessibilityWindowCandidates() {
        val safeWeChatClasses = listOf(
            "com.tencent.mm.plugin.wallet_core.ui.WalletOrderInfoOldUI",
            "com.tencent.mm.plugin.order.ui.MallOrderTransactionInfoUI",
            "com.tencent.mm.plugin.lite.ui.WxaLiteAppTransparentUI",
            "com.tencent.mm.plugin.appbrand.ui.AppBrandUI",
            "com.tencent.mm.flutter.ui.FlutterActivity",
            "com.tencent.kinda.framework.widget.base.KindaActivity",
            "com.tencent.mm.plugin.wallet.pay.ui.WalletPayUI",
            "com.tencent.mm.plugin.luckymoney.ui.LuckyMoneyDetailUI",
            "com.tencent.mm.plugin.collect.ui.CollectMainUI"
        )
        for (cls in safeWeChatClasses) {
            assertFalse("Expected safe window class not blocked: $cls", ScreenBillParser.isBlockedChatOrFeedWindow("com.tencent.mm", cls))
        }
        assertTrue(ScreenBillParser.isBlockedChatOrFeedWindow("com.tencent.mm", "com.tencent.mm.ui.LauncherUI"))
        assertTrue(ScreenBillParser.isBlockedChatOrFeedWindow("com.tencent.mm", "com.tencent.mm.ui.chatting.ChattingUI"))

        assertTrue(KairoAccessibilityService.isWindowClassCandidate("androidx.appcompat.app.AppCompatActivity"))
        assertTrue(KairoAccessibilityService.isWindowClassCandidate("androidx.fragment.app.FragmentActivity"))
        assertTrue(KairoAccessibilityService.isWindowClassCandidate("com.tencent.mm.plugin.wallet_core.ui.WalletOrderInfoOldUI"))
        assertFalse(KairoAccessibilityService.isWindowClassCandidate("android.widget.FrameLayout"))
        assertFalse(KairoAccessibilityService.isWindowClassCandidate("android.view.View"))
        assertFalse(KairoAccessibilityService.isWindowClassCandidate("androidx.recyclerview.widget.RecyclerView"))
        assertFalse(KairoAccessibilityService.isWindowClassCandidate("androidx.viewpager2.widget.ViewPager2"))
        assertFalse(KairoAccessibilityService.isWindowClassCandidate("androidx.core.widget.NestedScrollView"))
        assertFalse(KairoAccessibilityService.isWindowClassCandidate("android.app.Dialog"))
        assertFalse(KairoAccessibilityService.isWindowClassCandidate("android.widget.Toast"))
        assertFalse(KairoAccessibilityService.isWindowClassCandidate("android.widget.PopupWindow"))
    }

    @Test
    fun parsesAlipayTransientPaySuccessOverlayWithoutDoneButtonAndBlocksCheckout() = runTest {
        val fullAccDao = FakeAccountDao()
        val fullAliasDao = FakeAccountAliasDao()
        val fullCatDao = FakeCategoryDao()
        DefaultSeedData.ensureAccountsAndTransitCard(fullAccDao, fullAliasDao)
        val mybankId = fullAccDao.insert(
            AccountEntity(
                name = "支付宝·网商银行",
                groupType = com.yubrae.app.data.db.AccountGroup.DEBIT,
                currencyCode = "CNY"
            )
        )
        DefaultSeedData.ensurePresetCategories(fullCatDao)
        val fullAccounts = fullAccDao.getAll()
        val fullAliases = fullAliasDao.getEnabled()
        val fullCategories = fullCatDao.getAll()

        // 1. 支付宝极速付款成功瞬态弹层（无“完成”按钮，仅“付款成功 + ¥12.66 + 淘宝闪购 + 网商银行”）
        val transientOverlay = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "com.alipay.android.msp.ui.views.MspContainerActivity",
            texts = listOf("付款成功", "¥12.66", "淘宝闪购", "网商银行")
        )
        val outcome = parser.parse(transientOverlay, fullAliases, fullAccounts, fullCategories)
        assertEquals(ScreenPageKind.PAY_SUCCESS, outcome.pageKind)
        assertFalse(outcome.shouldFallbackToLlm)
        val draft = outcome.draft
        assertNotNull(draft)
        assertEquals(TransactionType.EXPENSE, draft!!.type)
        assertEquals(MoneyAmount.parseToMicros("12.66"), draft.origAmountMicros)
        assertEquals("CNY", draft.origCurrency)
        assertEquals("淘宝闪购", draft.merchant)
        assertEquals(mybankId, draft.accountId)

        // 2. 拆分节点形式的支付宝瞬态付款成功弹层同样识别
        val splitTransient = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "",
            texts = listOf("支付成功", "¥", "12", ".66", "淘宝闪购")
        )
        val splitOutcome = parser.parse(splitTransient, fullAliases, fullAccounts, fullCategories)
        assertEquals(ScreenPageKind.PAY_SUCCESS, splitOutcome.pageKind)
        assertEquals(MoneyAmount.parseToMicros("12.66"), splitOutcome.draft!!.origAmountMicros)

        // 3. 含收银台待付款标记（即使有付款成功促销文案）绝不误触
        val prepayWithPromo = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "com.alipay.android.msp.ui.views.MspContainerActivity",
            texts = listOf("付款成功", "¥12.66", "确认付款", "立即支付")
        )
        val prepayOutcome = parser.parse(prepayWithPromo, fullAliases, fullAccounts, fullCategories)
        assertEquals(ScreenPageKind.UNKNOWN, prepayOutcome.pageKind)
        assertNull(prepayOutcome.draft)

        // 4. 仅含优惠/余额金额行（无有效独立正金额行）且无完成按钮不误触
        val discountOnly = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "",
            texts = listOf("付款成功", "已优惠¥5.00", "卡内余额 100.00元", "-¥2.00")
        )
        val discountOnlyOutcome = parser.parse(discountOnly, fullAliases, fullAccounts, fullCategories)
        assertEquals(ScreenPageKind.UNKNOWN, discountOnlyOutcome.pageKind)
        assertNull(discountOnlyOutcome.draft)
    }

    @Test
    fun parsesTaobaoPaySuccessWithBottomGuessYouLikeRecommendationFeedUnpolluted() = runTest {
        val fullAccDao = FakeAccountDao()
        val fullAliasDao = FakeAccountAliasDao()
        val fullCatDao = FakeCategoryDao()
        DefaultSeedData.ensureAccountsAndTransitCard(fullAccDao, fullAliasDao)
        DefaultSeedData.ensurePresetCategories(fullCatDao)
        val fullAccounts = fullAccDao.getAll()
        val fullAliases = fullAliasDao.getEnabled()
        val fullCategories = fullCatDao.getAll()

        val taobaoPaySuccessWithFeed = ScreenSnapshot(
            packageName = "com.taobao.taobao",
            className = "com.taobao.pay.PaySuccessActivity",
            texts = listOf(
                "支付成功",
                "淘宝闪购",
                "书亦烧仙草(蔡家店)",
                "¥12.66",
                "查看订单",
                "返回首页",
                "猜你喜欢",
                "推荐爆款猫粮2kg",
                "¥39.90",
                "加入购物车",
                "立即抢购",
                "领券购买"
            )
        )
        val outcome = parser.parse(taobaoPaySuccessWithFeed, fullAliases, fullAccounts, fullCategories)
        assertEquals(ScreenPageKind.PAY_SUCCESS, outcome.pageKind)
        val draft = outcome.draft
        assertNotNull(draft)
        assertEquals(TransactionType.EXPENSE, draft!!.type)
        assertEquals(MoneyAmount.parseToMicros("12.66"), draft.origAmountMicros)
        assertEquals("书亦烧仙草(蔡家店)", draft.merchant)
        assertEquals("外卖", draft.categoryName)
        assertFalse(draft.note.contains("猫粮"))

        // 极简淘宝支付成功页（无店名、带“为您推荐”和加购按钮）
        val minimalTaobaoPaySuccess = ScreenSnapshot(
            packageName = "com.taobao.taobao",
            className = "com.taobao.pay.PaySuccessActivity",
            texts = listOf(
                "付款成功",
                "¥28.50",
                "继续逛逛",
                "为您推荐",
                "网红保温杯",
                "¥99.00",
                "加入购物车"
            )
        )
        val minimalOutcome = parser.parse(minimalTaobaoPaySuccess, fullAliases, fullAccounts, fullCategories)
        assertEquals(ScreenPageKind.PAY_SUCCESS, minimalOutcome.pageKind)
        assertNotNull(minimalOutcome.draft)
        assertEquals(MoneyAmount.parseToMicros("28.50"), minimalOutcome.draft!!.origAmountMicros)
        assertFalse(minimalOutcome.draft!!.merchant.contains("保温杯"))
    }

    @Test
    fun parsesTaobaoFlashSaleTakeoutProgressAndOrderPagesWithRealStoreAndTakeoutCategory() = runTest {
        val fullAccDao = FakeAccountDao()
        val fullAliasDao = FakeAccountAliasDao()
        val fullCatDao = FakeCategoryDao()
        DefaultSeedData.ensureAccountsAndTransitCard(fullAccDao, fullAliasDao)
        DefaultSeedData.ensurePresetCategories(fullCatDao)
        val fullAccounts = fullAccDao.getAll()
        val fullAliases = fullAliasDao.getEnabled()
        val fullCategories = fullCatDao.getAll()

        // 1. 淘宝闪购外卖进度页（等待商家接单 + 预计21:28送达 + 实付 + 底部猜你喜欢）
        val waitingMerchantSnapshot = ScreenSnapshot(
            packageName = "com.taobao.taobao",
            className = "com.taobao.order.detail.OrderDetailActivity",
            texts = listOf(
                "淘宝闪购",
                "等待商家接单",
                "预计21:28送达",
                "催单",
                "修改地址",
                "取消订单",
                "联系商家",
                "联系骑士",
                "打赏骑士",
                "书亦烧仙草(蔡家店)",
                "烧仙草大杯 x1",
                "¥15.00",
                "打包费 ¥1.00",
                "配送费 ¥2.00",
                "实付 ¥12.66",
                "猜你喜欢",
                "蜜雪冰城(观音桥店)",
                "¥39.90",
                "加入购物车"
            )
        )
        val out1 = parser.parse(waitingMerchantSnapshot, fullAliases, fullAccounts, fullCategories)
        assertEquals(ScreenPageKind.ORDER_DETAIL, out1.pageKind)
        val draft1 = out1.draft
        assertNotNull(draft1)
        assertEquals(TransactionType.EXPENSE, draft1!!.type)
        assertEquals(MoneyAmount.parseToMicros("12.66"), draft1.origAmountMicros)
        assertEquals("书亦烧仙草(蔡家店)", draft1.merchant)
        assertEquals("外卖", draft1.categoryName)
        assertTrue(draft1.note.contains("烧仙草大杯"))

        // 2. 骑士到店 + 无显式“实付”仅“小计 ¥12.66” + 底部“附近好店”推荐流
        val riderArrivedSubtotalSnapshot = ScreenSnapshot(
            packageName = "com.taobao.taobao",
            className = "com.taobao.order.detail.OrderDetailActivity",
            texts = listOf(
                "淘宝闪购",
                "骑士到店",
                "预计21:28送达",
                "书亦烧仙草(蔡家店) >",
                "杨枝甘露 x1",
                "¥16.00",
                "打包费 ¥1.00",
                "商家优惠 -¥4.34",
                "小计 ¥12.66",
                "附近好店",
                "肯德基(蔡家店)",
                "¥49.00",
                "立即购买"
            )
        )
        val out2 = parser.parse(riderArrivedSubtotalSnapshot, fullAliases, fullAccounts, fullCategories)
        assertEquals(ScreenPageKind.ORDER_DETAIL, out2.pageKind)
        val draft2 = out2.draft
        assertNotNull(draft2)
        assertEquals(MoneyAmount.parseToMicros("12.66"), draft2!!.origAmountMicros)
        assertEquals("书亦烧仙草(蔡家店)", draft2.merchant)
        assertEquals("外卖", draft2.categoryName)

        // 3. 共支付 / 已支付 / 已付 写法 + 商家备餐中
        val paidVariantSnapshot = ScreenSnapshot(
            packageName = "com.taobao.taobao",
            className = "com.taobao.order.detail.OrderDetailActivity",
            texts = listOf(
                "淘宝闪购",
                "商家备餐中",
                "订单进度",
                "书亦烧仙草(蔡家店)",
                "共支付 ¥12.66",
                "联系商家"
            )
        )
        val out3 = parser.parse(paidVariantSnapshot, fullAliases, fullAccounts, fullCategories)
        assertEquals(ScreenPageKind.ORDER_DETAIL, out3.pageKind)
        assertEquals(MoneyAmount.parseToMicros("12.66"), out3.draft!!.origAmountMicros)
        assertEquals("书亦烧仙草(蔡家店)", out3.draft!!.merchant)
        assertEquals("外卖", out3.draft!!.categoryName)

        // 3b. 顶部纯状态行“已支付”位于门店之上时不触发元数据边界提前截断，且下方“已付 ¥12.66”正常解析
        val topStatusPaidOrder = ScreenSnapshot(
            packageName = "com.taobao.taobao",
            className = "com.taobao.order.detail.OrderDetailActivity",
            texts = listOf(
                "淘宝闪购",
                "已支付",
                "预计21:28送达",
                "书亦烧仙草(蔡家店) >",
                "烧仙草大杯 x1",
                "已付 ¥12.66",
                "联系商家"
            )
        )
        val out3b = parser.parse(topStatusPaidOrder, fullAliases, fullAccounts, fullCategories)
        assertEquals(ScreenPageKind.ORDER_DETAIL, out3b.pageKind)
        assertEquals(MoneyAmount.parseToMicros("12.66"), out3b.draft!!.origAmountMicros)
        assertEquals("书亦烧仙草(蔡家店)", out3b.draft!!.merchant)
        assertEquals("外卖", out3b.draft!!.categoryName)

        // 4. 核验“当前状态 -> 已支付”不会被误判为金额标签吞并下一行
        val statusPaidBill = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "BillDetailActivity",
            texts = listOf(
                "账单详情",
                "瑞幸咖啡",
                "-19.90",
                "当前状态", "已支付",
                "创建时间", "2026-11-27 10:00:00",
                "付款方式", "花呗",
                "订单号", "2026112700019900"
            )
        )
        val out4 = parser.parse(statusPaidBill, fullAliases, fullAccounts, fullCategories)
        assertEquals(ScreenPageKind.BILL_DETAIL, out4.pageKind)
        assertEquals(MoneyAmount.parseToMicros("19.90"), out4.draft!!.origAmountMicros)
        assertEquals("瑞幸咖啡", out4.draft!!.merchant)
    }

    @Test
    fun preservesStrictNonMisfireGuardsForTaobaoBrowseCartUnpaidListAlipayPromoAndChat() = runTest {
        val fullAccDao = FakeAccountDao()
        val fullAliasDao = FakeAccountAliasDao()
        val fullCatDao = FakeCategoryDao()
        DefaultSeedData.ensureAccountsAndTransitCard(fullAccDao, fullAliasDao)
        DefaultSeedData.ensurePresetCategories(fullCatDao)
        val fullAccounts = fullAccDao.getAll()
        val fullAliases = fullAliasDao.getEnabled()
        val fullCategories = fullCatDao.getAll()

        // 1. 淘宝商品详情页（正文区含加入购物车/立即购买）不误触
        val taobaoProduct = ScreenSnapshot(
            packageName = "com.taobao.taobao",
            className = "ProductDetailActivity",
            texts = listOf("书亦烧仙草团购券", "¥12.66", "预计21:28送达", "加入购物车", "立即购买", "猜你喜欢")
        )
        assertEquals(ScreenPageKind.UNKNOWN, parser.parse(taobaoProduct, fullAliases, fullAccounts, fullCategories).pageKind)

        // 2. 淘宝购物车（含小计/合计与去结算）不误触
        val taobaoCart = ScreenSnapshot(
            packageName = "com.taobao.taobao",
            className = "CartActivity",
            texts = listOf("购物车", "书亦烧仙草(蔡家店)", "小计 ¥12.66", "合计 ¥12.66", "去结算")
        )
        assertEquals(ScreenPageKind.UNKNOWN, parser.parse(taobaoCart, fullAliases, fullAccounts, fullCategories).pageKind)

        // 3. 淘宝待付款订单页不误触
        val taobaoUnpaid = ScreenSnapshot(
            packageName = "com.taobao.taobao",
            className = "OrderDetailActivity",
            texts = listOf("订单详情", "待付款", "等待买家付款", "书亦烧仙草(蔡家店)", "实付 ¥12.66", "去付款")
        )
        assertEquals(ScreenPageKind.UNKNOWN, parser.parse(taobaoUnpaid, fullAliases, fullAccounts, fullCategories).pageKind)

        // 4. 淘宝全部订单列表页不误触
        val taobaoOrderList = ScreenSnapshot(
            packageName = "com.taobao.taobao",
            className = "OrderListActivity",
            texts = listOf(
                "全部订单",
                "等待商家接单", "书亦烧仙草(蔡家店)", "实付 ¥12.66", "再来一单",
                "已送达", "蜜雪冰城(观音桥店)", "实付 ¥9.90", "再来一单",
                "猜你喜欢"
            )
        )
        assertEquals(ScreenPageKind.UNKNOWN, parser.parse(taobaoOrderList, fullAliases, fullAccounts, fullCategories).pageKind)

        // 5. 支付宝支付成功页底部含“淘宝闪购可叠加立减”广告，不劫持分类或标签
        val alipayPromoAd = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "com.alipay.android.msp.ui.views.MspContainerActivity",
            texts = listOf(
                "支付成功",
                "张记小铺",
                "¥12.00",
                "摇一摇有优惠",
                "淘宝闪购可叠加立减",
                "完成"
            )
        )
        val promoOutcome = parser.parse(alipayPromoAd, fullAliases, fullAccounts, fullCategories)
        assertEquals(ScreenPageKind.PAY_SUCCESS, promoOutcome.pageKind)
        assertEquals("张记小铺", promoOutcome.draft!!.merchant)
        assertEquals("其他支出", promoOutcome.draft!!.categoryName)
        assertEquals("", promoOutcome.draft!!.tags)

        // 6. 支付宝聊天/服务号通知流即便含“付款成功”+“¥12.66”仍严格拦截
        val alipayServiceFeed = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "",
            texts = listOf("账单助手", "动账提醒", "付款成功", "¥12.66", "查看账单详情")
        )
        val feedOutcome = parser.parse(alipayServiceFeed, fullAliases, fullAccounts, fullCategories)
        assertEquals(ScreenPageKind.UNKNOWN, feedOutcome.pageKind)
        assertNull(feedOutcome.draft)
    }

    @Test
    fun isolatesHiddenBackgroundBlockersWithoutBreakingWeChatWebView() = runTest {
        val fullAccDao = FakeAccountDao()
        val fullAliasDao = FakeAccountAliasDao()
        val fullCatDao = FakeCategoryDao()
        DefaultSeedData.ensureAccountsAndTransitCard(fullAccDao, fullAliasDao)
        DefaultSeedData.ensurePresetCategories(fullCatDao)
        val fullAccounts = fullAccDao.getAll()
        val fullAliases = fullAliasDao.getEnabled()
        val fullCategories = fullCatDao.getAll()

        // 1. 淘宝前景支付成功页，底层隐藏 Tab 栏含「购物车」及背景页「提交订单」「确认付款」「待付款」「¥99.00」
        val taobaoPayNodes = listOf(
            ScreenTextNode("购物车", topPx = 2200, heightPx = 60, isVisibleToUser = false),
            ScreenTextNode("提交订单", topPx = 2100, heightPx = 80, isVisibleToUser = false),
            ScreenTextNode("确认付款", topPx = 2000, heightPx = 80, isVisibleToUser = false),
            ScreenTextNode("待付款", topPx = 400, heightPx = 60, isVisibleToUser = false),
            ScreenTextNode("¥99.00", topPx = 500, heightPx = 90, isVisibleToUser = false),
            ScreenTextNode("支付成功", topPx = 220, heightPx = 72, isVisibleToUser = true),
            ScreenTextNode("淘宝闪购", topPx = 310, heightPx = 44, isVisibleToUser = true),
            ScreenTextNode("书亦烧仙草(蔡家店)", topPx = 370, heightPx = 48, isVisibleToUser = true),
            ScreenTextNode("¥", topPx = 450, heightPx = 96, isVisibleToUser = true),
            ScreenTextNode("12.66", topPx = 450, heightPx = 96, isVisibleToUser = false), // 合并片段任一可见即视为可见
            ScreenTextNode("查看订单", topPx = 620, heightPx = 70, isVisibleToUser = true),
            ScreenTextNode("返回首页", topPx = 620, heightPx = 70, isVisibleToUser = true)
        )
        val taobaoPaySnapshot = ScreenSnapshot(
            packageName = "com.taobao.taobao",
            className = "com.taobao.pay.PaySuccessActivity",
            texts = taobaoPayNodes.map { it.text },
            nodes = taobaoPayNodes,
            screenHeightPx = 2400
        )
        val taobaoPayOutcome = parser.parse(taobaoPaySnapshot, fullAliases, fullAccounts, fullCategories)
        assertEquals(ScreenPageKind.PAY_SUCCESS, taobaoPayOutcome.pageKind)
        assertNotNull(taobaoPayOutcome.draft)
        assertEquals(MoneyAmount.parseToMicros("12.66"), taobaoPayOutcome.draft!!.origAmountMicros)
        assertEquals("书亦烧仙草(蔡家店)", taobaoPayOutcome.draft!!.merchant)
        assertEquals("外卖", taobaoPayOutcome.draft!!.categoryName)

        // 2. 淘宝闪购外卖进度页 + 底层隐藏「购物车」/「提交订单」不再误杀
        val takeoutOrderNodes = listOf(
            ScreenTextNode("购物车", isVisibleToUser = false),
            ScreenTextNode("提交订单", isVisibleToUser = false),
            ScreenTextNode("淘宝闪购", isVisibleToUser = true),
            ScreenTextNode("等待商家接单", isVisibleToUser = true),
            ScreenTextNode("预计21:28送达", isVisibleToUser = true),
            ScreenTextNode("书亦烧仙草(蔡家店) >", isVisibleToUser = true),
            ScreenTextNode("烧仙草大杯 x1", isVisibleToUser = true),
            ScreenTextNode("实付 ¥12.66", isVisibleToUser = true),
            ScreenTextNode("催单", isVisibleToUser = true)
        )
        val takeoutOrderSnapshot = ScreenSnapshot(
            packageName = "com.taobao.taobao",
            className = "com.taobao.order.detail.OrderDetailActivity",
            texts = takeoutOrderNodes.map { it.text },
            nodes = takeoutOrderNodes
        )
        val takeoutOrderOutcome = parser.parse(takeoutOrderSnapshot, fullAliases, fullAccounts, fullCategories)
        assertEquals(ScreenPageKind.ORDER_DETAIL, takeoutOrderOutcome.pageKind)
        assertEquals(MoneyAmount.parseToMicros("12.66"), takeoutOrderOutcome.draft!!.origAmountMicros)
        assertEquals("书亦烧仙草(蔡家店)", takeoutOrderOutcome.draft!!.merchant)
        assertEquals("外卖", takeoutOrderOutcome.draft!!.categoryName)

        // 3. 支付宝前景付款成功 + 底层隐藏「确认付款」不再误杀
        val alipayOverlayNodes = listOf(
            ScreenTextNode("确认付款", isVisibleToUser = false),
            ScreenTextNode("立即支付", isVisibleToUser = false),
            ScreenTextNode("付款成功", isVisibleToUser = true),
            ScreenTextNode("¥12.66", isVisibleToUser = true),
            ScreenTextNode("淘宝闪购", isVisibleToUser = true)
        )
        val alipayOverlaySnapshot = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "com.alipay.android.msp.ui.views.MspContainerActivity",
            texts = alipayOverlayNodes.map { it.text },
            nodes = alipayOverlayNodes
        )
        val alipayOverlayOutcome = parser.parse(alipayOverlaySnapshot, fullAliases, fullAccounts, fullCategories)
        assertEquals(ScreenPageKind.PAY_SUCCESS, alipayOverlayOutcome.pageKind)
        assertEquals(MoneyAmount.parseToMicros("12.66"), alipayOverlayOutcome.draft!!.origAmountMicros)

        // 4. 微信 WebView 全树 isVisibleToUser=false 仍 100% 正常解析
        val allFalseWebViewNodes = listOf(
            ScreenTextNode("哆哆酸辣粉", isVisibleToUser = false),
            ScreenTextNode("-16.00", isVisibleToUser = false),
            ScreenTextNode("当前状态", isVisibleToUser = false),
            ScreenTextNode("支付成功", isVisibleToUser = false),
            ScreenTextNode("支付方式", isVisibleToUser = false),
            ScreenTextNode("零钱", isVisibleToUser = false),
            ScreenTextNode("交易单号", isVisibleToUser = false),
            ScreenTextNode("4500000576202611280001", isVisibleToUser = false),
            ScreenTextNode("本服务由财付通提供", isVisibleToUser = false)
        )
        val allFalseWebViewSnapshot = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.plugin.webview.ui.tools.MMWebViewUI",
            texts = allFalseWebViewNodes.map { it.text },
            nodes = allFalseWebViewNodes
        )
        val allFalseOutcome = parser.parse(allFalseWebViewSnapshot, fullAliases, fullAccounts, fullCategories)
        assertEquals(ScreenPageKind.BILL_DETAIL, allFalseOutcome.pageKind)
        assertEquals(MoneyAmount.parseToMicros("16.00"), allFalseOutcome.draft!!.origAmountMicros)
        assertEquals("哆哆酸辣粉", allFalseOutcome.draft!!.merchant)

        // 5. 微信 WebView 仅顶部原生标题栏可见、主体正文均为 isVisibleToUser=false 时仍 100% 回退全树解析
        val chromeVisibleWebViewNodes = listOf(
            ScreenTextNode("返回", isVisibleToUser = true),
            ScreenTextNode("账单详情", isVisibleToUser = true),
            ScreenTextNode("更多", isVisibleToUser = true)
        ) + allFalseWebViewNodes
        val chromeVisibleSnapshot = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.plugin.webview.ui.tools.MMWebViewUI",
            texts = chromeVisibleWebViewNodes.map { it.text },
            nodes = chromeVisibleWebViewNodes
        )
        val chromeVisibleOutcome = parser.parse(chromeVisibleSnapshot, fullAliases, fullAccounts, fullCategories)
        assertEquals(ScreenPageKind.BILL_DETAIL, chromeVisibleOutcome.pageKind)
        assertEquals(MoneyAmount.parseToMicros("16.00"), chromeVisibleOutcome.draft!!.origAmountMicros)
        assertEquals("哆哆酸辣粉", chromeVisibleOutcome.draft!!.merchant)
    }

    @Test
    fun extractsStage0AndStage1PendingCheckoutAndRejectsNonCheckoutPages() {
        val baseTime = 1_732_800_000_000L

        // 1. Stage 0：淘宝闪购确认订单页（提取真实门店、商品、实付、优惠、外卖标记）
        val stage0Snapshot = ScreenSnapshot(
            packageName = "com.taobao.taobao",
            className = "com.taobao.order.ConfirmOrderActivity",
            texts = listOf(
                "淘宝闪购",
                "确认订单",
                "立即送出",
                "预计21:28送达",
                "书亦烧仙草(蔡家店) >",
                "烧仙草大杯 x1",
                "¥15.00",
                "打包费 ¥1.00",
                "配送费 ¥2.00",
                "已优惠 ¥5.34",
                "实付 ¥12.66",
                "提交订单"
            ),
            capturedAtMillis = baseTime
        )
        val stage0 = parser.extractPendingCheckout(stage0Snapshot)
        assertNotNull(stage0)
        assertFalse(stage0!!.isCashierStage)
        assertEquals("com.taobao.taobao", stage0.sourcePackage)
        assertEquals("书亦烧仙草(蔡家店)", stage0.merchant)
        assertTrue(stage0.goodsSummary.contains("烧仙草大杯"))
        assertEquals(MoneyAmount.parseToMicros("12.66"), stage0.origAmountMicros)
        assertEquals(MoneyAmount.parseToMicros("5.34"), stage0.discountAmountMicros)
        assertTrue(stage0.isTakeout)

        // 2. Stage 1：支付宝收银台弹窗（精确金额、优惠、网商银行储蓄卡尾号）
        val stage1Alipay = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "com.alipay.android.msp.ui.views.MspContainerActivity",
            texts = listOf(
                "付款详情",
                "¥12.66",
                "淘宝闪购",
                "支付优惠", "-¥3.00",
                "付款方式", "网商银行储蓄卡(6978)",
                "确认付款"
            ),
            capturedAtMillis = baseTime + 3_000L
        )
        val cashier1 = parser.extractPendingCheckout(stage1Alipay)
        assertNotNull(cashier1)
        assertTrue(cashier1!!.isCashierStage)
        assertEquals("com.eg.android.AlipayGphone", cashier1.sourcePackage)
        assertEquals(MoneyAmount.parseToMicros("12.66"), cashier1.origAmountMicros)
        assertEquals(MoneyAmount.parseToMicros("3.00"), cashier1.discountAmountMicros)
        assertEquals("网商银行储蓄卡(6978)", cashier1.paymentMethodText)
        assertEquals("6978", cashier1.accountHint)
        assertTrue(cashier1.isTakeout)

        // 3. Stage 1：花呗带可用额度噪声 + 立即付款按钮金额，不被 5000.00 额度或未选中银行卡污染
        val stage1Huabei = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "com.alipay.android.msp.ui.views.MspContainerActivity",
            texts = listOf(
                "付款详情",
                "¥18.80",
                "红包抵扣 -¥2.00",
                "付款方式", "花呗(可用额度5000.00)",
                "招商银行信用卡(6688)",
                "立即付款 ¥18.80"
            ),
            capturedAtMillis = baseTime + 5_000L
        )
        val cashier2 = parser.extractPendingCheckout(stage1Huabei)
        assertNotNull(cashier2)
        assertTrue(cashier2!!.isCashierStage)
        assertEquals(MoneyAmount.parseToMicros("18.80"), cashier2.origAmountMicros)
        assertEquals(MoneyAmount.parseToMicros("2.00"), cashier2.discountAmountMicros)
        assertEquals("花呗", cashier2.paymentMethodText)
        assertEquals("", cashier2.accountHint)

        // 4. Stage 1：淘宝内嵌 MSP 弹窗浮在不可见的「提交订单」之上
        val embeddedMspNodes = listOf(
            ScreenTextNode("提交订单", isVisibleToUser = false),
            ScreenTextNode("确认订单", isVisibleToUser = false),
            ScreenTextNode("付款详情", isVisibleToUser = true),
            ScreenTextNode("¥12.66", isVisibleToUser = true),
            ScreenTextNode("付款方式", isVisibleToUser = true),
            ScreenTextNode("花呗", isVisibleToUser = true),
            ScreenTextNode("确认付款", isVisibleToUser = true)
        )
        val embeddedMspSnapshot = ScreenSnapshot(
            packageName = "com.taobao.taobao",
            className = "com.alipay.android.msp.ui.views.MspContainerActivity",
            texts = embeddedMspNodes.map { it.text },
            nodes = embeddedMspNodes,
            capturedAtMillis = baseTime + 6_000L
        )
        val cashier3 = parser.extractPendingCheckout(embeddedMspSnapshot)
        assertNotNull(cashier3)
        assertTrue(cashier3!!.isCashierStage)
        assertEquals(MoneyAmount.parseToMicros("12.66"), cashier3.origAmountMicros)
        assertEquals("花呗", cashier3.paymentMethodText)

        // 5. 账单详情页、购物车、失败页、无金额收银台、聊天窗口绝不误判为 PendingCheckout
        val billDetail = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "BillDetailActivity",
            texts = listOf("账单详情", "瑞幸咖啡", "-18.50", "当前状态", "交易成功", "付款方式", "花呗", "订单号", "202611280001")
        )
        assertNull(parser.extractPendingCheckout(billDetail))

        val cartSnapshot = ScreenSnapshot(
            packageName = "com.taobao.taobao",
            className = "CartActivity",
            texts = listOf("购物车", "书亦烧仙草", "合计 ¥12.66", "去结算")
        )
        assertNull(parser.extractPendingCheckout(cartSnapshot))

        val failedSnapshot = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "MspContainerActivity",
            texts = listOf("支付失败", "¥12.66", "确认付款", "付款方式", "花呗")
        )
        assertNull(parser.extractPendingCheckout(failedSnapshot))

        val zeroAmountSettings = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "PaySettingActivity",
            texts = listOf("付款方式", "花呗", "网商银行", "调整扣款顺序")
        )
        assertNull(parser.extractPendingCheckout(zeroAmountSettings))
    }

    @Test
    fun detectsUnpaidFailedCompletionSignalsAndDiagnosticLogEligibilityAccurately() {
        // 1. 待付款 / 失败 / 已取消判定
        val unpaidScreen = ScreenSnapshot(
            packageName = "com.taobao.taobao",
            className = "OrderDetailActivity",
            texts = listOf("订单详情", "待付款", "等待买家付款", "书亦烧仙草(蔡家店)", "去支付")
        )
        assertTrue(parser.isExplicitUnpaidOrFailedScreen(unpaidScreen))
        assertNull(parser.detectCheckoutCompletionSignal(unpaidScreen))

        val cancelledScreen = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "MspContainerActivity",
            texts = listOf("付款失败", "继续支付")
        )
        assertTrue(parser.isExplicitUnpaidOrFailedScreen(cancelledScreen))
        assertNull(parser.detectCheckoutCompletionSignal(cancelledScreen))

        // 2. 外卖进度页含「取消订单」按钮并非已取消，且无金额首屏应产出 ORDER_DETAIL 确认信号
        val takeoutMapNodes = listOf(
            ScreenTextNode("购物车", isVisibleToUser = false),
            ScreenTextNode("淘宝闪购", isVisibleToUser = true),
            ScreenTextNode("等待商家接单", isVisibleToUser = true),
            ScreenTextNode("预计21:28送达", isVisibleToUser = true),
            ScreenTextNode("书亦烧仙草(蔡家店) >", isVisibleToUser = true),
            ScreenTextNode("烧仙草大杯 x1", isVisibleToUser = true),
            ScreenTextNode("¥15.00", isVisibleToUser = true), // 仅单品原价，不应污染 confirmedAmountMicros
            ScreenTextNode("催单", isVisibleToUser = true),
            ScreenTextNode("联系商家", isVisibleToUser = true),
            ScreenTextNode("取消订单", isVisibleToUser = true)
        )
        val takeoutMapSnapshot = ScreenSnapshot(
            packageName = "com.taobao.taobao",
            className = "com.taobao.order.detail.OrderDetailActivity",
            texts = takeoutMapNodes.map { it.text },
            nodes = takeoutMapNodes
        )
        assertFalse(parser.isExplicitUnpaidOrFailedScreen(takeoutMapSnapshot))
        val takeoutSignal = parser.detectCheckoutCompletionSignal(takeoutMapSnapshot)
        assertNotNull(takeoutSignal)
        assertEquals(ScreenPageKind.ORDER_DETAIL, takeoutSignal!!.pageKind)
        assertEquals("书亦烧仙草(蔡家店)", takeoutSignal.merchantHint)
        assertTrue(takeoutSignal.isTakeout)
        assertTrue(takeoutSignal.isStrongPaidSignal)
        assertNull(takeoutSignal.confirmedAmountMicros)
        assertTrue(parser.shouldRecordDiagnosticLog(takeoutMapSnapshot))

        // 3. 支付宝无金额无「完成」按钮的瞬态付款成功闪帧
        val alipayFlashFrame = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "com.alipay.android.msp.ui.views.MspContainerActivity",
            texts = listOf("付款成功", "淘宝闪购")
        )
        val flashSignal = parser.detectCheckoutCompletionSignal(alipayFlashFrame)
        assertNotNull(flashSignal)
        assertEquals(ScreenPageKind.PAY_SUCCESS, flashSignal!!.pageKind)
        assertNull(flashSignal.confirmedAmountMicros)
        assertTrue(flashSignal.isStrongPaidSignal)
        assertTrue(parser.shouldRecordDiagnosticLog(alipayFlashFrame))

        // 4. 淘宝无金额「支付成功 + 查看订单」页 + 底层隐藏「购物车」
        val taobaoNoAmountNodes = listOf(
            ScreenTextNode("购物车", isVisibleToUser = false),
            ScreenTextNode("支付成功", isVisibleToUser = true),
            ScreenTextNode("查看订单", isVisibleToUser = true),
            ScreenTextNode("返回首页", isVisibleToUser = true)
        )
        val taobaoNoAmountSnapshot = ScreenSnapshot(
            packageName = "com.taobao.taobao",
            className = "com.taobao.pay.PaySuccessActivity",
            texts = taobaoNoAmountNodes.map { it.text },
            nodes = taobaoNoAmountNodes
        )
        val noAmountSignal = parser.detectCheckoutCompletionSignal(taobaoNoAmountSnapshot)
        assertNotNull(noAmountSignal)
        assertEquals(ScreenPageKind.PAY_SUCCESS, noAmountSignal!!.pageKind)
        assertNull(noAmountSignal.confirmedAmountMicros)
        assertTrue(noAmountSignal.isStrongPaidSignal)
        assertTrue(parser.shouldRecordDiagnosticLog(taobaoNoAmountSnapshot))

        // 5. 淘宝无「支付成功」文案仅「查看订单 + 返回首页」组合 -> 弱确认信号（供 Stage 1 消费，阻止 Stage 0 单独误触）
        val viewOrderOnly = ScreenSnapshot(
            packageName = "com.taobao.taobao",
            className = "com.taobao.pay.PaySuccessActivity",
            texts = listOf("淘宝闪购", "查看订单", "返回首页")
        )
        val weakSignal = parser.detectCheckoutCompletionSignal(viewOrderOnly)
        assertNotNull(weakSignal)
        assertEquals(ScreenPageKind.PAY_SUCCESS, weakSignal!!.pageKind)
        assertFalse(weakSignal.isStrongPaidSignal)

        // 6. 聊天窗口 / 服务号 / 账单助手 / 订单列表 / 普通浏览页：绝不产出确认信号且聊天/浏览不写诊断日志
        val wechatChat = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.ui.chatting.ChattingUI",
            texts = listOf("张三", "按住 说话", "付款成功", "查看订单", "发送")
        )
        assertNull(parser.detectCheckoutCompletionSignal(wechatChat))
        assertFalse(parser.shouldRecordDiagnosticLog(wechatChat))

        val alipayFeed = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "",
            texts = listOf("账单助手", "动账提醒", "付款成功", "查看账单详情")
        )
        assertNull(parser.detectCheckoutCompletionSignal(alipayFeed))
        assertFalse(parser.shouldRecordDiagnosticLog(alipayFeed))

        val orderList = ScreenSnapshot(
            packageName = "com.taobao.taobao",
            className = "OrderListActivity",
            texts = listOf("全部订单", "等待商家接单", "实付 ¥12.66", "再来一单", "已送达", "实付 ¥9.90", "再来一单")
        )
        assertNull(parser.detectCheckoutCompletionSignal(orderList))

        val taobaoHome = ScreenSnapshot(
            packageName = "com.taobao.taobao",
            className = "MainActivity",
            texts = listOf("推荐", "首页", "逛逛", "消息", "我的淘宝")
        )
        assertFalse(parser.shouldRecordDiagnosticLog(taobaoHome))
        assertFalse(parser.shouldRecordDiagnosticLog(alipayFlashFrame, parseIgnoredReason = "聊天或服务号对话框不触发"))
    }

    @Test
    fun parsesRealWeChatRemittanceDetailCounterpartyReceivedCommercialMerchantAsExpense() = runTest {
        val fullAccDao = FakeAccountDao()
        val fullAliasDao = FakeAccountAliasDao()
        val fullCatDao = FakeCategoryDao()
        DefaultSeedData.ensureAccountsAndTransitCard(fullAccDao, fullAliasDao)
        DefaultSeedData.ensurePresetCategories(fullCatDao)
        val fullAccounts = fullAccDao.getAll()
        val fullAliases = fullAliasDao.getEnabled()
        val fullCategories = fullCatDao.getAll()

        // 原样复现真实用户报文：逸民超市（两江名居桶装水）已收款 ¥16.00
        val snapshot = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.plugin.remittance.ui.RemittanceDetailUI",
            texts = listOf(
                "更多信息",
                "逸民超市（两江名居桶装水）已收款¥16.00",
                "逸民超市（两江名居桶装水）已收款",
                "¥16.00",
                "转账时间",
                "2026年11月02日 19:40:27",
                "转账时间, 2026年11月02日 19:40:27",
                "收款时间",
                "2026年11月02日 20:41:39",
                "收款时间, 2026年11月02日 20:41:39",
                "账单详情"
            ),
            capturedAtMillis = 1_795_900_000_000L
        )

        val fullOutcome = parser.parse(snapshot, fullAliases, fullAccounts, fullCategories)
        assertEquals(ScreenPageKind.BILL_DETAIL, fullOutcome.pageKind)
        assertFalse(fullOutcome.shouldFallbackToLlm)
        assertEquals("", fullOutcome.ignoredReason)
        assertTrue(fullOutcome.summaryText.contains("转账时间"))
        assertTrue(fullOutcome.summaryText.contains("2026年11月02日 19:40:27"))
        assertTrue(fullOutcome.summaryText.contains("收款时间"))
        assertTrue(fullOutcome.summaryText.contains("2026年11月02日 20:41:39"))

        val draft = fullOutcome.draft
        assertNotNull(draft)
        assertEquals(TransactionType.EXPENSE, draft!!.type)
        assertEquals(160_000L, draft.origAmountMicros)
        assertEquals("CNY", draft.origCurrency)
        assertEquals("逸民超市（两江名居桶装水）", draft.merchant)
        assertEquals("超市购物", draft.categoryName)
        assertFalse("Category must never be 门店营收", draft.categoryName == "门店营收")

        val expectedTransferMillis = LocalDateTime.of(2026, 11, 2, 19, 40, 27)
            .atZone(testZone)
            .toInstant()
            .toEpochMilli()
        assertEquals(expectedTransferMillis, draft.timestamp)

        // 基础分类集合同样命中支出消费类（日用购物），绝不是门店营收
        val basicOutcome = parser.parse(snapshot, aliases, accounts, categories)
        assertEquals(ScreenPageKind.BILL_DETAIL, basicOutcome.pageKind)
        assertEquals(TransactionType.EXPENSE, basicOutcome.draft!!.type)
        assertEquals(160_000L, basicOutcome.draft!!.origAmountMicros)
        assertEquals("逸民超市（两江名居桶装水）", basicOutcome.draft!!.merchant)
        assertEquals("日用购物", basicOutcome.draft!!.categoryName)
    }

    @Test
    fun parsesWeChatTransferPendingCounterpartyReceivedSelfReceivedAndBlocksPendingReceiverOrReturned() = runTest {
        val fullAccDao = FakeAccountDao()
        val fullAliasDao = FakeAccountAliasDao()
        val fullCatDao = FakeCategoryDao()
        DefaultSeedData.ensureAccountsAndTransitCard(fullAccDao, fullAliasDao)
        DefaultSeedData.ensurePresetCategories(fullCatDao)
        val fullAccounts = fullAccDao.getAll()
        val fullAliases = fullAliasDao.getEnabled()
        val fullCategories = fullCatDao.getAll()

        val expectedTransferMillis = LocalDateTime.of(2026, 11, 28, 12, 30, 15)
            .atZone(testZone)
            .toInstant()
            .toEpochMilli()

        // 1. 我发出、待具名对方确认收款（无「账单详情」，仅 1 个转账时间字段）-> EXPENSE + timestamp 取转账时间
        val pendingNamed = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.plugin.remittance.ui.RemittanceDetailUI",
            texts = listOf(
                "更多信息",
                "待张三确认收款",
                "¥200.00",
                "1天内朋友未确认，将退还给你",
                "重发转账消息",
                "转账时间",
                "2026年11月28日 12:30:15"
            )
        )
        val pendingNamedOutcome = parser.parse(pendingNamed, fullAliases, fullAccounts, fullCategories)
        assertEquals(ScreenPageKind.BILL_DETAIL, pendingNamedOutcome.pageKind)
        val pendingNamedDraft = pendingNamedOutcome.draft
        assertNotNull(pendingNamedDraft)
        assertEquals(TransactionType.EXPENSE, pendingNamedDraft!!.type)
        assertEquals(MoneyAmount.parseToMicros("200.00"), pendingNamedDraft.origAmountMicros)
        assertEquals("", pendingNamedDraft.merchant)
        assertEquals(expectedTransferMillis, pendingNamedDraft.timestamp)

        // 对方收款后再次打开同一笔转账，时间戳与指纹完全一致以便自动去重不记重
        val acceptedNamed = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.plugin.remittance.ui.RemittanceDetailUI",
            texts = listOf(
                "更多信息",
                "张三已收款",
                "¥200.00",
                "转账时间",
                "2026年11月28日 12:30:15",
                "收款时间",
                "2026年11月28日 13:15:00"
            )
        )
        val acceptedNamedOutcome = parser.parse(acceptedNamed, fullAliases, fullAccounts, fullCategories)
        assertEquals(ScreenPageKind.BILL_DETAIL, acceptedNamedOutcome.pageKind)
        assertEquals(TransactionType.EXPENSE, acceptedNamedOutcome.draft!!.type)
        assertEquals(expectedTransferMillis, acceptedNamedOutcome.draft!!.timestamp)
        assertEquals(pendingNamedOutcome.dedupFingerprint, acceptedNamedOutcome.dedupFingerprint)

        // 2. 类名退化为空的我方发出「待确认收款」（无确认收款按钮、无待你收款）-> 不被 CHAT_BUBBLE_MARKERS 误杀
        val pendingGenericDegraded = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "",
            texts = listOf(
                "更多信息",
                "待确认收款",
                "¥50.00",
                "重发转账消息",
                "转账时间",
                "2026年11月28日 12:30:15"
            )
        )
        val pendingGenericOutcome = parser.parse(pendingGenericDegraded, fullAliases, fullAccounts, fullCategories)
        assertEquals(ScreenPageKind.BILL_DETAIL, pendingGenericOutcome.pageKind)
        assertNotNull(pendingGenericOutcome.draft)
        assertEquals(TransactionType.EXPENSE, pendingGenericOutcome.draft!!.type)
        assertEquals(MoneyAmount.parseToMicros("50.00"), pendingGenericOutcome.draft!!.origAmountMicros)
        assertEquals(expectedTransferMillis, pendingGenericOutcome.draft!!.timestamp)

        // 3. 对方发给我、我已收款（你已收款 + 已存入零钱 + 转账时间 + 收款时间）-> INCOME + 微信零钱
        val selfReceived = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.plugin.remittance.ui.RemittanceDetailUI",
            texts = listOf(
                "更多信息",
                "你已收款",
                "¥88.00",
                "已存入零钱，可直接消费",
                "查看零钱明细",
                "转账时间",
                "2026年11月28日 12:30:15",
                "收款时间",
                "2026年11月28日 12:35:00"
            )
        )
        val selfReceivedOutcome = parser.parse(selfReceived, fullAliases, fullAccounts, fullCategories)
        assertEquals(ScreenPageKind.BILL_DETAIL, selfReceivedOutcome.pageKind)
        assertTrue(selfReceivedOutcome.summaryText.contains("转账时间"))
        assertTrue(selfReceivedOutcome.summaryText.contains("收款时间"))
        val selfReceivedDraft = selfReceivedOutcome.draft
        assertNotNull(selfReceivedDraft)
        assertEquals(TransactionType.INCOME, selfReceivedDraft!!.type)
        assertEquals(MoneyAmount.parseToMicros("88.00"), selfReceivedDraft.origAmountMicros)
        assertEquals("", selfReceivedDraft.merchant)
        assertEquals("微信零钱", fullAccounts.first { it.id == selfReceivedDraft.accountId }.name)

        // 4. 严防误触：对方发给我但我尚未点「确认收款」的待收款页 -> IGNORED（待确认收款，尚未入账）
        val receiverPending = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.plugin.remittance.ui.RemittanceDetailUI",
            texts = listOf(
                "更多信息",
                "待你收款",
                "¥168.00",
                "确认收款",
                "1天内未确认，将退还给对方",
                "立即退还",
                "转账时间",
                "2026年11月28日 14:00:00"
            )
        )
        val receiverPendingOutcome = parser.parse(receiverPending, fullAliases, fullAccounts, fullCategories)
        assertNull(receiverPendingOutcome.draft)
        assertFalse(receiverPendingOutcome.shouldFallbackToLlm)
        assertEquals("待确认收款，尚未入账", receiverPendingOutcome.ignoredReason)
        assertTrue(parser.shouldRecordDiagnosticLog(receiverPending, receiverPendingOutcome.ignoredReason))

        // 5. 严防误触：已退还 / 已过期转账页 -> IGNORED，不误记为新支出
        val returnedTransfer = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.plugin.remittance.ui.RemittanceDetailUI",
            texts = listOf(
                "更多信息",
                "已退还",
                "¥100.00",
                "转账时间",
                "2026年11月27日 10:00:00",
                "退还时间",
                "2026年11月28日 10:00:00"
            )
        )
        val returnedOutcome = parser.parse(returnedTransfer, fullAliases, fullAccounts, fullCategories)
        assertNull(returnedOutcome.draft)
        assertFalse(returnedOutcome.shouldFallbackToLlm)
        assertTrue(returnedOutcome.ignoredReason.isNotBlank())
        assertTrue(parser.shouldRecordDiagnosticLog(returnedTransfer, returnedOutcome.ignoredReason))
    }

    @Test
    fun parsesWeChatRedPacketReceivedSentTimestampsAndBlocksUnopenedOrOthersGroupDetails() = runTest {
        val fullAccDao = FakeAccountDao()
        val fullAliasDao = FakeAccountAliasDao()
        val fullCatDao = FakeCategoryDao()
        DefaultSeedData.ensureAccountsAndTransitCard(fullAccDao, fullAliasDao)
        DefaultSeedData.ensurePresetCategories(fullCatDao)
        val fullAccounts = fullAccDao.getAll()
        val fullAliases = fullAliasDao.getEnabled()
        val fullCategories = fullCatDao.getAll()

        val captureToday1900 = LocalDateTime.of(2026, 11, 29, 19, 0, 0)
            .atZone(testZone)
            .toInstant()
            .toEpochMilli()

        // 1. 收到的单聊红包（含独立 HH:mm 时间、无 yyyy-MM-dd）-> INCOME、8.88、微信零钱、merchant=张三、note=""
        val receivedSingle = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.plugin.luckymoney.ui.LuckyMoneyDetailUI",
            texts = listOf(
                "红包记录",
                "张三的红包",
                "恭喜发财，大吉大利",
                "8.88",
                "元",
                "已存入零钱，可直接消费",
                "1个红包共8.88元",
                "我",
                "18:20",
                "8.88元"
            ),
            capturedAtMillis = captureToday1900
        )
        val singleInOutcome = parser.parse(receivedSingle, fullAliases, fullAccounts, fullCategories)
        assertEquals(ScreenPageKind.BILL_DETAIL, singleInOutcome.pageKind)
        val singleInDraft = singleInOutcome.draft
        assertNotNull(singleInDraft)
        assertEquals(TransactionType.INCOME, singleInDraft!!.type)
        assertEquals(MoneyAmount.parseToMicros("8.88"), singleInDraft.origAmountMicros)
        assertEquals("张三", singleInDraft.merchant)
        assertEquals("收到红包", singleInDraft.categoryName)
        assertEquals("微信零钱", fullAccounts.first { it.id == singleInDraft.accountId }.name)
        assertEquals("", singleInDraft.note)
        val expectedToday1820 = LocalDateTime.of(2026, 11, 29, 18, 20, 0)
            .atZone(testZone)
            .toInstant()
            .toEpochMilli()
        assertEquals(expectedToday1820, singleInDraft.timestamp)

        // 2. 收到的群聊红包（含总额 50.00 与他人领取 22.00）-> 精准抓取 8.88，绝不误抓 50.00 / 22.00；跨午夜 HH:mm 自动回退昨天
        val captureMidnight0005 = LocalDateTime.of(2026, 11, 29, 0, 5, 0)
            .atZone(testZone)
            .toInstant()
            .toEpochMilli()
        val receivedGroup = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.plugin.luckymoney.ui.LuckyMoneyDetailUI",
            texts = listOf(
                "红包记录",
                "王五的红包",
                "恭喜发财，大吉大利",
                "8.88元",
                "已存入零钱，可直接消费",
                "已领取3/5个，共50.00元",
                "张三 22.00元",
                "23:50",
                "手气最佳",
                "我",
                "23:52",
                "8.88元"
            ),
            capturedAtMillis = captureMidnight0005
        )
        val groupInOutcome = parser.parse(receivedGroup, fullAliases, fullAccounts, fullCategories)
        assertEquals(ScreenPageKind.BILL_DETAIL, groupInOutcome.pageKind)
        val groupInDraft = groupInOutcome.draft
        assertNotNull(groupInDraft)
        assertEquals(TransactionType.INCOME, groupInDraft!!.type)
        assertEquals(MoneyAmount.parseToMicros("8.88"), groupInDraft.origAmountMicros)
        assertEquals("王五", groupInDraft.merchant)
        assertEquals("收到红包", groupInDraft.categoryName)
        assertEquals("微信零钱", fullAccounts.first { it.id == groupInDraft.accountId }.name)
        assertEquals("", groupInDraft.note)
        val expectedYesterday2352 = LocalDateTime.of(2026, 11, 28, 23, 52, 0)
            .atZone(testZone)
            .toInstant()
            .toEpochMilli()
        assertEquals(expectedYesterday2352, groupInDraft.timestamp)

        // 2b. 无任何时间线索的历史收到红包 -> 回退 capturedAtMillis，merchant="赵六" 且 note=""
        val receivedNoTime = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.plugin.luckymoney.ui.LuckyMoneyBeforeDetailUI",
            texts = listOf(
                "赵六的红包",
                "恭喜发财，大吉大利",
                "6.66元",
                "已存入零钱，可直接用于消费"
            ),
            capturedAtMillis = captureToday1900
        )
        val noTimeOutcome = parser.parse(receivedNoTime, fullAliases, fullAccounts, fullCategories)
        assertEquals(ScreenPageKind.BILL_DETAIL, noTimeOutcome.pageKind)
        val noTimeDraft = noTimeOutcome.draft!!
        assertEquals(TransactionType.INCOME, noTimeDraft.type)
        assertEquals(MoneyAmount.parseToMicros("6.66"), noTimeDraft.origAmountMicros)
        assertEquals("赵六", noTimeDraft.merchant)
        assertEquals("", noTimeDraft.note)
        assertEquals(captureToday1900, noTimeDraft.timestamp)

        // 3. 发出的单聊红包（1个红包共20.00元 / 已领取1/1个，共20.00元）-> EXPENSE、20.00、微信红包、红包礼金
        val sentSingle = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.plugin.luckymoney.ui.LuckyMoneyDetailUI",
            texts = listOf(
                "红包记录",
                "恭喜发财，大吉大利",
                "1个红包共20.00元",
                "张三",
                "18:10",
                "20.00元"
            ),
            capturedAtMillis = captureToday1900
        )
        val sentSingleOutcome = parser.parse(sentSingle, fullAliases, fullAccounts, fullCategories)
        assertEquals(ScreenPageKind.BILL_DETAIL, sentSingleOutcome.pageKind)
        val sentSingleDraft = sentSingleOutcome.draft!!
        assertEquals(TransactionType.EXPENSE, sentSingleDraft.type)
        assertEquals(MoneyAmount.parseToMicros("20.00"), sentSingleDraft.origAmountMicros)
        assertEquals("微信红包", sentSingleDraft.merchant)
        assertEquals("红包礼金", sentSingleDraft.categoryName)

        val sentSingleFraction = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "",
            texts = listOf(
                "恭喜发财，大吉大利",
                "已领取1/1个，共20.00元",
                "张三",
                "20.00元"
            ),
            capturedAtMillis = captureToday1900
        )
        val sentSingleFracOutcome = parser.parse(sentSingleFraction, fullAliases, fullAccounts, fullCategories)
        assertEquals(ScreenPageKind.BILL_DETAIL, sentSingleFracOutcome.pageKind)
        assertEquals(TransactionType.EXPENSE, sentSingleFracOutcome.draft!!.type)
        assertEquals(MoneyAmount.parseToMicros("20.00"), sentSingleFracOutcome.draft!!.origAmountMicros)

        // 4. 本人发出的群红包（含「未领取的红包，将于24小时后发起退款」+ 总额 50.00 + 部分领取 18.50/50.00）-> EXPENSE 50.00
        val sentGroup = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.plugin.luckymoney.ui.LuckyMoneyDetailUI",
            texts = listOf(
                "红包记录",
                "恭喜发财，大吉大利",
                "已领取2/5个，共50.00元",
                "张三", "18:20", "12.00元",
                "李四", "18:21", "6.50元",
                "未领取的红包，将于24小时后发起退款"
            ),
            capturedAtMillis = captureToday1900
        )
        val sentGroupOutcome = parser.parse(sentGroup, fullAliases, fullAccounts, fullCategories)
        assertEquals(ScreenPageKind.BILL_DETAIL, sentGroupOutcome.pageKind)
        assertEquals(TransactionType.EXPENSE, sentGroupOutcome.draft!!.type)
        assertEquals(MoneyAmount.parseToMicros("50.00"), sentGroupOutcome.draft!!.origAmountMicros)
        assertEquals("微信红包", sentGroupOutcome.draft!!.merchant)
        assertEquals("红包礼金", sentGroupOutcome.draft!!.categoryName)

        val sentGroupPartialRatio = sentGroup.copy(
            texts = listOf(
                "红包记录",
                "恭喜发财，大吉大利",
                "已领取2/5个，共18.50/50.00元",
                "张三", "18:20", "12.00元",
                "未领取的红包，将于24小时后发起退款"
            )
        )
        val sentGroupRatioOutcome = parser.parse(sentGroupPartialRatio, fullAliases, fullAccounts, fullCategories)
        assertEquals(TransactionType.EXPENSE, sentGroupRatioOutcome.draft!!.type)
        assertEquals(MoneyAmount.parseToMicros("50.00"), sentGroupRatioOutcome.draft!!.origAmountMicros)

        // 5. 严防误触：未拆开的红包封面（LuckyMoneyNotHookReceiveUI / 独立「開」按钮）-> 0 误触，不写诊断日志
        val unopenedCover = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.plugin.luckymoney.ui.LuckyMoneyNotHookReceiveUI",
            texts = listOf("张三的红包", "恭喜发财，大吉大利", "開")
        )
        val unopenedOutcome = parser.parse(unopenedCover, fullAliases, fullAccounts, fullCategories)
        assertEquals(ScreenPageKind.UNKNOWN, unopenedOutcome.pageKind)
        assertNull(unopenedOutcome.draft)
        assertFalse(unopenedOutcome.shouldFallbackToLlm)
        assertFalse(parser.shouldRecordDiagnosticLog(unopenedCover))

        // 6. 严防误触：别人群里抢完后点「查看领取详情」（5个红包共50.00元，无已存入零钱，无本人发出线索）-> IGNORED + 允许诊断日志
        val othersGroupDetail = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.plugin.luckymoney.ui.LuckyMoneyDetailUI",
            texts = listOf(
                "红包记录",
                "王五的红包",
                "恭喜发财，大吉大利",
                "5个红包共50.00元，12秒被抢光",
                "张三", "18:20", "22.00元", "手气最佳",
                "李四", "18:20", "15.00元"
            )
        )
        val othersGroupOutcome = parser.parse(othersGroupDetail, fullAliases, fullAccounts, fullCategories)
        assertNull(othersGroupOutcome.draft)
        assertFalse(othersGroupOutcome.shouldFallbackToLlm)
        assertEquals("群红包未领取且无法确认是否为本人发出，不自动记账", othersGroupOutcome.ignoredReason)
        assertTrue(parser.shouldRecordDiagnosticLog(othersGroupDetail, othersGroupOutcome.ignoredReason))

        // 7. 严防误触：手慢了红包派完了 / 已失效（含 1 个红包已超过24小时与 1 个红包手慢了）-> IGNORED
        val missedRedPacket = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.plugin.luckymoney.ui.LuckyMoneyDetailUI",
            texts = listOf("王五的红包", "手慢了，红包派完了", "查看领取详情")
        )
        val missedOutcome = parser.parse(missedRedPacket, fullAliases, fullAccounts, fullCategories)
        assertNull(missedOutcome.draft)
        assertFalse(missedOutcome.shouldFallbackToLlm)
        assertTrue(missedOutcome.ignoredReason.isNotBlank())
        assertTrue(parser.shouldRecordDiagnosticLog(missedRedPacket, missedOutcome.ignoredReason))

        val expiredSingleRedPacket = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.plugin.luckymoney.ui.LuckyMoneyDetailUI",
            texts = listOf("红包记录", "恭喜发财，大吉大利", "1个红包共20.00元", "该红包已超过24小时")
        )
        val expiredSingleOutcome = parser.parse(expiredSingleRedPacket, fullAliases, fullAccounts, fullCategories)
        assertNull(expiredSingleOutcome.draft)
        assertFalse(expiredSingleOutcome.shouldFallbackToLlm)
        assertEquals("红包已领完或已失效，不触发记账", expiredSingleOutcome.ignoredReason)

        val missedSingleRedPacket = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.plugin.luckymoney.ui.LuckyMoneyDetailUI",
            texts = listOf("王五的红包", "手慢了，红包派完了", "1个红包共20.00元", "张三", "18:20", "20.00元")
        )
        val missedSingleOutcome = parser.parse(missedSingleRedPacket, fullAliases, fullAccounts, fullCategories)
        assertNull(missedSingleOutcome.draft)
        assertFalse(missedSingleOutcome.shouldFallbackToLlm)
        assertEquals("红包已领完或已失效，不触发记账", missedSingleOutcome.ignoredReason)

        // 8. 诊断日志边界：微信转账/红包详情页放行，聊天窗口绝不记录
        val chattingWindow = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.ui.chatting.ChattingUI",
            texts = listOf("张三", "微信红包", "恭喜发财，大吉大利", "微信转账", "¥200.00")
        )
        assertFalse(parser.shouldRecordDiagnosticLog(chattingWindow))
        val launcherWindow = chattingWindow.copy(className = "com.tencent.mm.ui.LauncherUI")
        assertFalse(parser.shouldRecordDiagnosticLog(launcherWindow))
    }

    @Test
    fun parsesWeChat80xGroupRedPacketsWithMultipleClaimerDividersAndSplitDigits() = runTest {
        val fullAccDao = FakeAccountDao()
        val fullAliasDao = FakeAccountAliasDao()
        val fullCatDao = FakeCategoryDao()
        DefaultSeedData.ensureAccountsAndTransitCard(fullAccDao, fullAliasDao)
        DefaultSeedData.ensurePresetCategories(fullCatDao)
        val fullAccounts = fullAccDao.getAll()
        val fullAliases = fullAliasDao.getEnabled()
        val fullCategories = fullCatDao.getAll()

        val captureToday2000 = LocalDateTime.of(2026, 11, 29, 20, 0, 0)
            .atZone(testZone)
            .toInstant()
            .toEpochMilli()
        val expectedToday1941 = LocalDateTime.of(2026, 11, 29, 19, 41, 0)
            .atZone(testZone)
            .toInstant()
            .toEpochMilli()

        // 1. 微信 8.0.x LuckyMoneyNewDetailUI 抢到的群红包（4 个领取人各带独立 HH:mm、无「共XX元」摘要）
        val receivedGroup80x = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.plugin.luckymoney.ui.LuckyMoneyNewDetailUI",
            texts = listOf(
                "红包记录",
                "张三的拼手气红包",
                "恭喜发财，大吉大利",
                "8.88",
                "元",
                "已存入零钱，可直接消费",
                "5个红包，10秒被抢光",
                "李四", "19:40", "18.00元", "手气最佳",
                "王五", "19:40", "12.00元",
                "赵六", "19:41", "6.00元",
                "我", "19:41", "8.88元"
            ),
            capturedAtMillis = captureToday2000
        )
        val receivedOutcome = parser.parse(receivedGroup80x, fullAliases, fullAccounts, fullCategories)
        assertEquals(ScreenPageKind.BILL_DETAIL, receivedOutcome.pageKind)
        val receivedDraft = receivedOutcome.draft
        assertNotNull(receivedDraft)
        assertEquals(TransactionType.INCOME, receivedDraft!!.type)
        assertEquals(MoneyAmount.parseToMicros("8.88"), receivedDraft.origAmountMicros)
        assertEquals("微信零钱", fullAccounts.first { it.id == receivedDraft.accountId }.name)
        assertEquals("张三", receivedDraft.merchant)
        assertEquals("", receivedDraft.note)
        assertEquals(expectedToday1941, receivedDraft.timestamp)
        assertTrue(parser.shouldRecordDiagnosticLog(receivedGroup80x))

        // 2. 退化空 className 与 MMFlutterViewActivity 抢到的群红包（4 个领取人 + 拆分数字节点 ["1", "2", ".", "3", "4", "元"]）
        val splitDigitTexts = listOf(
            "红包记录",
            "张三的红包 拼",
            "恭喜发财，大吉大利",
            "1", "2", ".", "3", "4", "元",
            "已存入零钱，可直接用于消费",
            "5个红包，10秒被抢光",
            "李四", "19:40", "18.00元", "手气最佳",
            "王五", "19:40", "10.00元",
            "赵六", "19:41", "6.00元",
            "我", "19:41", "12.34元"
        )
        for (cls in listOf("", "com.tencent.mm.plugin.flutter.ui.MMFlutterViewActivity")) {
            val splitSnapshot = ScreenSnapshot(
                packageName = "com.tencent.mm",
                className = cls,
                texts = splitDigitTexts,
                capturedAtMillis = captureToday2000
            )
            val splitOutcome = parser.parse(splitSnapshot, fullAliases, fullAccounts, fullCategories)
            assertEquals("Failed for className=$cls", ScreenPageKind.BILL_DETAIL, splitOutcome.pageKind)
            val splitDraft = splitOutcome.draft
            assertNotNull("Draft was null for className=$cls", splitDraft)
            assertEquals(TransactionType.INCOME, splitDraft!!.type)
            assertEquals(MoneyAmount.parseToMicros("12.34"), splitDraft.origAmountMicros)
            assertEquals("微信零钱", fullAccounts.first { it.id == splitDraft.accountId }.name)
            assertEquals("张三", splitDraft.merchant)
            assertEquals("", splitDraft.note)
            assertEquals(expectedToday1941, splitDraft.timestamp)
            assertTrue(parser.shouldRecordDiagnosticLog(splitSnapshot))
        }

        // 3. LuckyMoneyNewDetailUI 本人发出的群红包（3 个领取人 + 已领取3/5个，共50.00元 + 未领取的红包，将于24小时后发起退款）
        val sentGroup80x = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.plugin.luckymoney.ui.LuckyMoneyNewDetailUI",
            texts = listOf(
                "红包记录",
                "恭喜发财，大吉大利",
                "已领取3/5个，共50.00元",
                "李四", "19:35", "18.00元",
                "王五", "19:36", "12.00元",
                "赵六", "19:37", "8.00元",
                "未领取的红包，将于24小时后发起退款"
            ),
            capturedAtMillis = captureToday2000
        )
        val sentOutcome = parser.parse(sentGroup80x, fullAliases, fullAccounts, fullCategories)
        assertEquals(ScreenPageKind.BILL_DETAIL, sentOutcome.pageKind)
        val sentDraft = sentOutcome.draft
        assertNotNull(sentDraft)
        assertEquals(TransactionType.EXPENSE, sentDraft!!.type)
        assertEquals(MoneyAmount.parseToMicros("50.00"), sentDraft.origAmountMicros)
        assertEquals("微信红包", sentDraft.merchant)
        assertEquals("红包礼金", sentDraft.categoryName)

        // 4. LuckyMoneyNewDetailUI / LuckyMoneyBusiDetailUI / LuckyMoneyNewYearDetailUI 及退化空类名下别人群里抢完后点「查看领取详情」
        val othersFinishedTexts = listOf(
            "王五的拼手气红包",
            "恭喜发财，大吉大利",
            "5个红包，10秒被抢光",
            "张三", "19:40", "18.00元", "手气最佳",
            "李四", "19:40", "12.00元",
            "赵六", "19:41", "11.00元",
            "钱七", "19:41", "9.00元"
        )
        for (cls in listOf(
            "com.tencent.mm.plugin.luckymoney.ui.LuckyMoneyNewDetailUI",
            "com.tencent.mm.plugin.luckymoney.ui.LuckyMoneyBusiDetailUI",
            "com.tencent.mm.plugin.luckymoney.ui.LuckyMoneyNewYearDetailUI",
            ""
        )) {
            val othersGroup = ScreenSnapshot(
                packageName = "com.tencent.mm",
                className = cls,
                texts = othersFinishedTexts,
                capturedAtMillis = captureToday2000
            )
            val othersOutcome = parser.parse(othersGroup, fullAliases, fullAccounts, fullCategories)
            assertNull("Expected null draft for className=$cls", othersOutcome.draft)
            assertFalse("Expected no LLM fallback for className=$cls", othersOutcome.shouldFallbackToLlm)
            assertTrue("Expected non-blank ignoredReason for className=$cls", othersOutcome.ignoredReason.isNotBlank())
            assertTrue(
                "Expected diagnostic log enabled for className=$cls",
                parser.shouldRecordDiagnosticLog(othersGroup, othersOutcome.ignoredReason)
            )
        }

        // 5. 未拆开封面与退化空类名聊天多气泡流 -> UNKNOWN、draft == null、shouldRecordDiagnosticLog == false
        val unopenedCovers = listOf(
            ScreenSnapshot(
                packageName = "com.tencent.mm",
                className = "com.tencent.mm.plugin.luckymoney.ui.LuckyMoneyNewReceiveUI",
                texts = listOf("张三发出的红包", "恭喜发财，大吉大利", "開")
            ),
            ScreenSnapshot(
                packageName = "com.tencent.mm",
                className = "com.tencent.mm.plugin.luckymoney.ui.LuckyMoneyNotHookReceiveUI",
                texts = listOf("张三的拼手气红包", "恭喜发财，大吉大利", "開")
            ),
            ScreenSnapshot(
                packageName = "com.tencent.mm",
                className = "",
                texts = listOf("张三的红包", "恭喜发财，大吉大利", "開")
            )
        )
        for (cover in unopenedCovers) {
            val coverOutcome = parser.parse(cover, fullAliases, fullAccounts, fullCategories)
            assertEquals(ScreenPageKind.UNKNOWN, coverOutcome.pageKind)
            assertNull(coverOutcome.draft)
            assertFalse(coverOutcome.shouldFallbackToLlm)
            assertFalse(parser.shouldRecordDiagnosticLog(cover, coverOutcome.ignoredReason))
            assertFalse(parser.shouldRecordDiagnosticLog(cover))
        }

        val degradedChatStream = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "",
            texts = listOf(
                "返回",
                "家庭群(12)",
                "14:20",
                "微信红包",
                "恭喜发财，大吉大利",
                "已被领完",
                "14:25",
                "微信红包",
                "恭喜发财，大吉大利",
                "领取红包"
            )
        )
        val degradedChatOutcome = parser.parse(degradedChatStream, fullAliases, fullAccounts, fullCategories)
        assertEquals(ScreenPageKind.UNKNOWN, degradedChatOutcome.pageKind)
        assertNull(degradedChatOutcome.draft)
        assertFalse(degradedChatOutcome.shouldFallbackToLlm)
        assertFalse(parser.shouldRecordDiagnosticLog(degradedChatStream, degradedChatOutcome.ignoredReason))
        assertFalse(parser.shouldRecordDiagnosticLog(degradedChatStream))
    }

    @Test
    fun blocksWeChatThirdPartyGroupTransfersAndPreventsAccidentalRecording() = runTest {
        val fullAccDao = FakeAccountDao()
        val fullAliasDao = FakeAccountAliasDao()
        val fullCatDao = FakeCategoryDao()
        DefaultSeedData.ensureAccountsAndTransitCard(fullAccDao, fullAliasDao)
        DefaultSeedData.ensurePresetCategories(fullCatDao)
        val fullAccounts = fullAccDao.getAll()
        val fullAliases = fullAliasDao.getEnabled()
        val fullCategories = fullCatDao.getAll()

        val thirdPartyReceivedTexts = listOf(
            "pizrik向不只是面筋（满15免费配送）发起的转账¥15.00",
            "pizrik向不只是面筋（满15免费配送）发起的转账",
            "¥15.00",
            "转账状态",
            "收款方已收款",
            "转账状态, 收款方已收款",
            "转账时间",
            "2026年11月28日 20:34:56",
            "转账时间, 2026年11月28日 20:34:56",
            "收款时间",
            "2026年11月29日 01:04:32",
            "收款时间, 2026年11月29日 01:04:32"
        )
        for (cls in listOf("com.tencent.mm.plugin.remittance.ui.RemittanceDetailUI", "")) {
            val snapshot = ScreenSnapshot(
                packageName = "com.tencent.mm",
                className = cls,
                texts = thirdPartyReceivedTexts
            )
            val outcome = parser.parse(snapshot, fullAliases, fullAccounts, fullCategories)
            assertNull("Expected null draft for 3rd-party transfer cls=$cls", outcome.draft)
            assertFalse(outcome.shouldFallbackToLlm)
            assertEquals("非本人收付款的微信群转账，不触发记账", outcome.ignoredReason)
            assertTrue(parser.shouldRecordDiagnosticLog(snapshot, outcome.ignoredReason))
        }

        val thirdPartyPending = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.plugin.remittance.ui.RemittanceDetailUI",
            texts = listOf(
                "pizrik向不只是面筋发起的转账",
                "¥15.00",
                "转账状态",
                "待收款方收款",
                "1天内未收款，将退还给发起方",
                "转账时间",
                "2026年11月29日 21:00:00"
            )
        )
        val pendingOutcome = parser.parse(thirdPartyPending, fullAliases, fullAccounts, fullCategories)
        assertNull(pendingOutcome.draft)
        assertFalse(pendingOutcome.shouldFallbackToLlm)
        assertEquals("非本人收付款的微信群转账，不触发记账", pendingOutcome.ignoredReason)
        assertTrue(parser.shouldRecordDiagnosticLog(thirdPartyPending, pendingOutcome.ignoredReason))
    }

    @Test
    fun prioritizesWeChatRedPacketCategoryDespiteNoisyNicknamesGreetingsOrLingqiantong() = runTest {
        val fullAccDao = FakeAccountDao()
        val fullAliasDao = FakeAccountAliasDao()
        val fullCatDao = FakeCategoryDao()
        DefaultSeedData.ensureAccountsAndTransitCard(fullAccDao, fullAliasDao)
        DefaultSeedData.ensurePresetCategories(fullCatDao)
        val fullAccounts = fullAccDao.getAll()
        val fullAliases = fullAliasDao.getEnabled()
        val fullCategories = fullCatDao.getAll()
        val expectedIncomeCat = fullCategories.first {
            it.type == TransactionType.INCOME && it.name == "收到红包"
        }

        val noisyGroupRedPacket = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.plugin.luckymoney.ui.LuckyMoneyNewDetailUI",
            texts = listOf(
                "红包记录",
                "张三的拼手气红包",
                "发福利啦，零钱通分红报销退款随便领",
                "8.88",
                "元",
                "已存入零钱，可直接消费",
                "5个红包，10秒被抢光",
                "门店营收小助手", "19:40", "18.00元", "手气最佳",
                "报销退款专员", "19:40", "12.00元",
                "我", "19:41", "8.88元"
            )
        )
        val groupOutcome = parser.parse(noisyGroupRedPacket, fullAliases, fullAccounts, fullCategories)
        assertEquals(ScreenPageKind.BILL_DETAIL, groupOutcome.pageKind)
        val groupDraft = groupOutcome.draft
        assertNotNull(groupDraft)
        assertEquals(TransactionType.INCOME, groupDraft!!.type)
        assertEquals("张三", groupDraft.merchant)
        assertEquals("收到红包", groupDraft.categoryName)
        assertEquals("", groupDraft.note)
        assertEquals(expectedIncomeCat.id, groupDraft.categoryId)

        val wechatBillDetailRedPacket = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.plugin.webview.ui.tools.MMWebViewUI",
            texts = listOf(
                "账单详情",
                "微信红包-来自群聊",
                "+8.88",
                "当前状态",
                "已存入零钱通",
                "收款方式",
                "零钱通",
                "收款时间",
                "2026年11月29日 19:45:00",
                "交易单号",
                "1000039901202611290001"
            )
        )
        val webViewOutcome = parser.parse(wechatBillDetailRedPacket, fullAliases, fullAccounts, fullCategories)
        assertEquals(ScreenPageKind.BILL_DETAIL, webViewOutcome.pageKind)
        val webViewDraft = webViewOutcome.draft
        assertNotNull(webViewDraft)
        assertEquals(TransactionType.INCOME, webViewDraft!!.type)
        assertEquals("收到红包", webViewDraft.categoryName)
        assertEquals(expectedIncomeCat.id, webViewDraft.categoryId)
    }

    @Test
    fun supportsTaobaoEmbeddedPopupIsolatedCartAndExplicitViewOrderDetailGuards() = runTest {
        val fullAccDao = FakeAccountDao()
        val fullAliasDao = FakeAccountAliasDao()
        val fullCatDao = FakeCategoryDao()
        DefaultSeedData.ensureAccountsAndTransitCard(fullAccDao, fullAliasDao)
        DefaultSeedData.ensurePresetCategories(fullCatDao)
        val fullAccounts = fullAccDao.getAll()
        val fullAliases = fullAliasDao.getEnabled()
        val fullCategories = fullCatDao.getAll()

        // 1. 淘宝同包名内嵌支付宝弹窗（含底层 提交订单/确认订单/孤立 购物车 图标 + 上层 ¥18.50、已优惠 ¥4.00、花呗、确认付款）
        val embeddedCashier = ScreenSnapshot(
            packageName = "com.taobao.taobao",
            className = "com.taobao.tao.TBMainActivity",
            texts = listOf(
                "提交订单",
                "确认订单",
                "购物车",
                "¥18.50",
                "已优惠 ¥4.00",
                "花呗",
                "确认付款"
            )
        )
        val stage1 = parser.extractPendingCheckout(embeddedCashier)
        assertNotNull(stage1)
        assertTrue(stage1!!.isCashierStage)
        assertEquals(MoneyAmount.parseToMicros("18.50"), stage1.origAmountMicros)
        assertEquals(MoneyAmount.parseToMicros("4.00"), stage1.discountAmountMicros)
        assertEquals("花呗", stage1.paymentMethodText)
        assertTrue(parser.shouldRecordDiagnosticLog(embeddedCashier))

        // 带角标的孤立购物车图标（如 购物车(2)）同样允许内嵌弹窗识别与软锚点+花呗识别
        val softEmbeddedWithBadge = ScreenSnapshot(
            packageName = "com.taobao.taobao",
            className = "com.taobao.tao.TBMainActivity",
            texts = listOf(
                "提交订单",
                "购物车(2)",
                "¥18.50",
                "扣款方式",
                "花呗"
            )
        )
        val softStage1 = parser.extractPendingCheckout(softEmbeddedWithBadge)
        assertNotNull(softStage1)
        assertTrue(softStage1!!.isCashierStage)
        assertEquals(MoneyAmount.parseToMicros("18.50"), softStage1.origAmountMicros)
        assertEquals("花呗", softStage1.paymentMethodText)
        assertFalse(softStage1.merchant.contains("购物车"))

        // 2. Stage 0：仅含孤立购物车图标且既无 提交订单/确认订单 又无外卖/结账线索时严格拦截；含 提交订单 则放行
        val bareCartWithTrigger = ScreenSnapshot(
            packageName = "com.taobao.taobao",
            className = "BrowseActivity",
            texts = listOf("购物车", "立即支付")
        )
        assertNull(parser.extractPendingCheckout(bareCartWithTrigger))

        val stage0WithIsolatedCart = ScreenSnapshot(
            packageName = "com.taobao.taobao",
            className = "ConfirmOrderActivity",
            texts = listOf("淘宝闪购", "确认订单", "书亦烧仙草(蔡家店) >", "实付 ¥18.50", "提交订单", "购物车")
        )
        val stage0 = parser.extractPendingCheckout(stage0WithIsolatedCart)
        assertNotNull(stage0)
        assertFalse(stage0!!.isCashierStage)
        assertEquals("书亦烧仙草(蔡家店)", stage0.merchant)

        // 3. 付款后淘宝闪购刷新为仅含「淘宝闪购 + 点击去查看订单详情 + 底部 为你推荐 / 加入购物车」-> 强完成信号且按钮文案不污染商户
        val postPayRefresh = ScreenSnapshot(
            packageName = "com.taobao.taobao",
            className = "PayResultActivity",
            texts = listOf(
                "淘宝闪购",
                "点击去查看订单详情",
                "购物车",
                "为你推荐",
                "蜜雪冰城(观音桥店)",
                "¥12.00",
                "加入购物车"
            )
        )
        val completionSignal = parser.detectCheckoutCompletionSignal(postPayRefresh)
        assertNotNull(completionSignal)
        assertTrue(completionSignal!!.isStrongPaidSignal)
        assertEquals(ScreenPageKind.PAY_SUCCESS, completionSignal.pageKind)
        assertTrue(completionSignal.isTakeout)
        assertFalse(completionSignal.merchantHint.contains("查看订单详情"))
        assertTrue(parser.shouldRecordDiagnosticLog(postPayRefresh))
        // 单独扫描该无金额页面不会误落账
        assertEquals(ScreenPageKind.UNKNOWN, parser.parse(postPayRefresh, fullAliases, fullAccounts, fullCategories).pageKind)

        // 4. 仅含孤立购物车图标 + 弱「查看订单 + 返回首页」不放行完成信号
        val isolatedCartWeakOnly = ScreenSnapshot(
            packageName = "com.taobao.taobao",
            className = "PayResultActivity",
            texts = listOf("淘宝闪购", "购物车", "查看订单", "返回首页")
        )
        assertNull(parser.detectCheckoutCompletionSignal(isolatedCartWeakOnly))

        // 5. 支付成功 + 点击去查看订单详情 + 金额 + 孤立购物车图标 -> classifyEcommerceOrTakeoutPage 正常识别 PAY_SUCCESS
        val paySuccessWithExplicitDetailBtn = ScreenSnapshot(
            packageName = "com.taobao.taobao",
            className = "PaySuccessActivity",
            texts = listOf("支付成功", "淘宝闪购", "书亦烧仙草(蔡家店)", "¥18.50", "点击去查看订单详情", "购物车")
        )
        val parsedPaySuccess = parser.parse(paySuccessWithExplicitDetailBtn, fullAliases, fullAccounts, fullCategories)
        assertEquals(ScreenPageKind.PAY_SUCCESS, parsedPaySuccess.pageKind)
        assertEquals(MoneyAmount.parseToMicros("18.50"), parsedPaySuccess.draft!!.origAmountMicros)
        assertEquals("书亦烧仙草(蔡家店)", parsedPaySuccess.draft!!.merchant)

        // 6. 反向防误触回归：真实购物车（购物车+全选+去结算）、商品详情（加入购物车+立即购买）、待付款（待付款+查看订单详情）、失败/取消
        val realCart = ScreenSnapshot(
            packageName = "com.taobao.taobao",
            className = "CartActivity",
            texts = listOf("购物车", "全选", "管理", "书亦烧仙草(蔡家店)", "¥18.50", "去结算")
        )
        assertNull(parser.extractPendingCheckout(realCart))
        assertNull(parser.detectCheckoutCompletionSignal(realCart))
        assertEquals(ScreenPageKind.UNKNOWN, parser.parse(realCart, fullAliases, fullAccounts, fullCategories).pageKind)

        val realProduct = ScreenSnapshot(
            packageName = "com.taobao.taobao",
            className = "ProductDetailActivity",
            texts = listOf("书亦烧仙草团购券", "¥18.50", "加入购物车", "立即购买", "点击去查看订单详情")
        )
        assertNull(parser.extractPendingCheckout(realProduct))
        assertNull(parser.detectCheckoutCompletionSignal(realProduct))
        assertEquals(ScreenPageKind.UNKNOWN, parser.parse(realProduct, fullAliases, fullAccounts, fullCategories).pageKind)

        val unpaidWithDetail = ScreenSnapshot(
            packageName = "com.taobao.taobao",
            className = "OrderDetailActivity",
            texts = listOf("待付款", "查看订单详情", "书亦烧仙草(蔡家店)", "实付 ¥18.50")
        )
        assertTrue(parser.isExplicitUnpaidOrFailedScreen(unpaidWithDetail))
        assertNull(parser.detectCheckoutCompletionSignal(unpaidWithDetail))
        assertEquals(ScreenPageKind.UNKNOWN, parser.parse(unpaidWithDetail, fullAliases, fullAccounts, fullCategories).pageKind)

        for (cancelWord in listOf("支付失败", "已取消")) {
            val cancelledPage = ScreenSnapshot(
                packageName = "com.taobao.taobao",
                className = "PayResultActivity",
                texts = listOf(cancelWord, "查看订单详情", "¥18.50")
            )
            assertNull(parser.extractPendingCheckout(cancelledPage))
            assertTrue(parser.isExplicitUnpaidOrFailedScreen(cancelledPage))
            assertNull(parser.detectCheckoutCompletionSignal(cancelledPage))
            assertEquals(ScreenPageKind.UNKNOWN, parser.parse(cancelledPage, fullAliases, fullAccounts, fullCategories).pageKind)
        }
    }

    @Test
    fun parsesTaobaoEmbeddedAlipayMsp28LineDumpChannelSwitchesAndStage0CartLeakProtection() = runTest {
        val mspRealLines = listOf(
            "关闭",
            "使用密码",
            "支付金额17.76元",
            "账号,151******48",
            "账号",
            "151******48",
            "订单金额,¥ 17.78",
            "订单金额",
            "¥ 17.78",
            "已选中,福利金200可抵¥0.02,",
            "福利金200可抵¥0.02",
            "已选中,网商银行储蓄卡,尾号(6978),支付渠道说明内容: 银行卡渠道,标签信息: 福利金抵0.02元,",
            "网商银行储蓄卡",
            "(6978)",
            "福利金抵0.02元",
            "银行卡",
            "未选中,花呗,支付渠道说明内容: 信贷 | 由中信信托信用购提供服务渠道,标签信息: 立减2.00元,",
            "花呗",
            "推荐",
            "立减2.00元",
            "信贷 | 由中信信托信用购提供服务",
            "未选中,招商银行信用卡,尾号(9299),支付渠道说明内容: 银行卡渠道",
            "招商银行信用卡",
            "(9299)",
            "银行卡",
            "查看全部",
            "付款,付款金额17.76元人民币",
            "付款"
        )

        // 1. 真实 28 行 MspContainerActivity 报文及退化空类名下均可精确提取 Stage 1
        for (cls in listOf("com.alipay.android.msp.ui.views.MspContainerActivity", "")) {
            val mspSnapshot = ScreenSnapshot(
                packageName = "com.taobao.taobao",
                className = cls,
                texts = mspRealLines
            )
            val pending = parser.extractPendingCheckout(mspSnapshot)
            assertNotNull("Expected Stage 1 for className=$cls", pending)
            assertTrue(pending!!.isCashierStage)
            assertEquals(MoneyAmount.parseToMicros("17.76"), pending.origAmountMicros)
            assertEquals(MoneyAmount.parseToMicros("0.02"), pending.discountAmountMicros)
            assertEquals("网商银行储蓄卡(6978)", pending.paymentMethodText)
            assertEquals("6978", pending.accountHint)
            assertFalse("Merchant must not be 使用密码, got ${pending.merchant}", pending.merchant.contains("使用密码"))
            assertFalse("Merchant must not be 账号, got ${pending.merchant}", pending.merchant.contains("账号"))
            assertTrue(parser.shouldRecordDiagnosticLog(mspSnapshot))
        }

        // 2. 切换选中花呗（排除未选中网商银行的福利金0.02元与无小数点积分200）
        val switchedToHuabei = ScreenSnapshot(
            packageName = "com.taobao.taobao",
            className = "com.alipay.android.msp.ui.views.MspContainerActivity",
            texts = listOf(
                "关闭",
                "使用密码",
                "支付金额15.78元",
                "订单金额",
                "¥ 17.78",
                "未选中,网商银行储蓄卡,尾号(6978),支付渠道说明内容: 银行卡渠道,标签信息: 福利金抵0.02元,",
                "网商银行储蓄卡",
                "(6978)",
                "福利金抵0.02元",
                "已选中,花呗,支付渠道说明内容: 信贷 | 由中信信托信用购提供服务渠道,标签信息: 立减2.00元,",
                "花呗",
                "立减2.00元",
                "信贷 | 由中信信托信用购提供服务",
                "未选中,招商银行信用卡,尾号(9299),支付渠道说明内容: 银行卡渠道",
                "招商银行信用卡",
                "(9299)",
                "查看全部",
                "付款,付款金额15.78元人民币",
                "付款"
            )
        )
        val huabeiPending = parser.extractPendingCheckout(switchedToHuabei)!!
        assertEquals(MoneyAmount.parseToMicros("15.78"), huabeiPending.origAmountMicros)
        assertEquals(MoneyAmount.parseToMicros("2.00"), huabeiPending.discountAmountMicros)
        assertEquals("花呗", huabeiPending.paymentMethodText)
        assertEquals("", huabeiPending.accountHint)
        assertFalse("Merchant must not leak credit subtitle, got ${huabeiPending.merchant}", huabeiPending.merchant.contains("信贷"))

        // 2b. 无福利金且无「订单金额」前置行时，「信贷 | 由中信信托信用购提供服务」落入前 20 行也绝不误抓为商户
        val noWelfareMspSnapshot = ScreenSnapshot(
            packageName = "com.taobao.taobao",
            className = "com.alipay.android.msp.ui.views.MspContainerActivity",
            texts = listOf(
                "关闭",
                "使用密码",
                "支付金额17.78元",
                "账号,151******48",
                "已选中,花呗,支付渠道说明内容: 信贷 | 由中信信托信用购提供服务渠道,标签信息: 立减2.00元,",
                "花呗",
                "推荐",
                "立减2.00元",
                "信贷 | 由中信信托信用购提供服务",
                "查看全部",
                "付款,付款金额17.78元人民币",
                "付款"
            )
        )
        val noWelfarePending = parser.extractPendingCheckout(noWelfareMspSnapshot)!!
        assertEquals("花呗", noWelfarePending.paymentMethodText)
        assertFalse("Merchant must not be 信贷 subtitle, got ${noWelfarePending.merchant}", noWelfarePending.merchant.contains("信贷"))
        assertFalse("Merchant must not contain 提供服务, got ${noWelfarePending.merchant}", noWelfarePending.merchant.contains("提供服务"))

        // 3. 切换选中招商银行信用卡(9299)（排除未选中花呗的立减2.00元）
        val switchedToCmb = ScreenSnapshot(
            packageName = "com.taobao.taobao",
            className = "com.alipay.android.msp.ui.views.MspContainerActivity",
            texts = listOf(
                "关闭",
                "使用密码",
                "支付金额17.78元",
                "订单金额",
                "¥ 17.78",
                "未选中,网商银行储蓄卡,尾号(6978),支付渠道说明内容: 银行卡渠道,标签信息: 福利金抵0.02元,",
                "网商银行储蓄卡",
                "(6978)",
                "未选中,花呗,支付渠道说明内容: 信贷 | 由中信信托信用购提供服务渠道,标签信息: 立减2.00元,",
                "花呗",
                "立减2.00元",
                "已选中,招商银行信用卡,尾号(9299),支付渠道说明内容: 银行卡渠道",
                "招商银行信用卡",
                "(9299)",
                "银行卡",
                "查看全部",
                "付款,付款金额17.78元人民币",
                "付款"
            )
        )
        val cmbPending = parser.extractPendingCheckout(switchedToCmb)!!
        assertEquals(MoneyAmount.parseToMicros("17.78"), cmbPending.origAmountMicros)
        assertEquals(0L, cmbPending.discountAmountMicros)
        assertEquals("招商银行信用卡(9299)", cmbPending.paymentMethodText)
        assertEquals("9299", cmbPending.accountHint)

        // 4. 兜底分支跨行拼接银行卡与 (6978)，同时跳过未选中区块
        val fallbackChannelSnapshot = ScreenSnapshot(
            packageName = "com.taobao.taobao",
            className = "com.alipay.android.msp.ui.views.MspContainerActivity",
            texts = listOf(
                "使用密码",
                "支付金额17.76元",
                "未选中,花呗",
                "花呗",
                "立减2.00元",
                "查看全部",
                "网商银行储蓄卡",
                "(6978)",
                "付款"
            )
        )
        val fallbackPending = parser.extractPendingCheckout(fallbackChannelSnapshot)!!
        assertEquals("网商银行储蓄卡(6978)", fallbackPending.paymentMethodText)
        assertEquals("6978", fallbackPending.accountHint)
        assertEquals(0L, fallbackPending.discountAmountMicros)

        // 5. Stage 0 恢复保护：命中 提交订单/确认订单 且无 购物车+全选/管理 时，不被底层外卖点餐页残留 加入购物车/去结算 误杀；购物车+全选/管理 仍硬拦截
        val stage0WithTakeoutMenuResidue = ScreenSnapshot(
            packageName = "com.taobao.taobao",
            className = "com.taobao.order.ConfirmOrderActivity",
            texts = listOf(
                "淘宝闪购",
                "确认订单",
                "书亦烧仙草(蔡家店) >",
                "烧仙草大杯 x1",
                "实付 ¥17.78",
                "提交订单",
                "加入购物车",
                "去结算"
            )
        )
        val recoveredStage0 = parser.extractPendingCheckout(stage0WithTakeoutMenuResidue)
        assertNotNull(recoveredStage0)
        assertFalse(recoveredStage0!!.isCashierStage)
        assertEquals("书亦烧仙草(蔡家店)", recoveredStage0.merchant)

        val realCartWithSubmitNoise = ScreenSnapshot(
            packageName = "com.taobao.taobao",
            className = "com.taobao.cart.CartActivity",
            texts = listOf("购物车", "全选", "管理", "书亦烧仙草(蔡家店)", "实付 ¥17.78", "去结算", "提交订单")
        )
        assertNull(parser.extractPendingCheckout(realCartWithSubmitNoise))
    }

    @Test
    fun filtersPinduoduoAddressCountdownColonAndPurifiesMerchantOrderNoInWeChatBillDetail() = runTest {
        val fullAccDao = FakeAccountDao()
        val fullAliasDao = FakeAccountAliasDao()
        val fullCatDao = FakeCategoryDao()
        DefaultSeedData.ensureAccountsAndTransitCard(fullAccDao, fullAliasDao)
        DefaultSeedData.ensurePresetCategories(fullCatDao)
        val fullAccounts = fullAccDao.getAll()
        val fullAliases = fullAliasDao.getEnabled()
        val fullCategories = fullCatDao.getAll()

        // 1. 拼多多 Stage 0：过滤无省市区前缀路/区/栋地址、包邮/发货/倒计时与孤立冒号
        val pddStage0Snapshot = ScreenSnapshot(
            packageName = "com.xunmeng.pinduoduo",
            className = "com.xunmeng.pinduoduo.activity.NewPageActivity",
            texts = listOf(
                "确认订单",
                "拼多多",
                "蔡顺路4号两江名居E区10栋",
                "已包邮，现在下单，预计15小时内发货",
                "，最后1小时",
                ":",
                "已优惠 ¥1.35",
                "实付 ¥7.67",
                "提交订单"
            )
        )
        val pddStage0 = parser.extractPendingCheckout(pddStage0Snapshot)
        assertNotNull(pddStage0)
        assertFalse(pddStage0!!.isCashierStage)
        assertEquals(MoneyAmount.parseToMicros("7.67"), pddStage0.origAmountMicros)
        assertEquals(MoneyAmount.parseToMicros("1.35"), pddStage0.discountAmountMicros)
        assertEquals("拼多多", pddStage0.merchant)
        assertEquals("", pddStage0.goodsSummary)

        // 2. 用例 3：微信账单详情页商品为「商户单号XP2126113016101580645375000548」时，商户净化为「拼多多」
        for (headerMerchant in listOf("拼多多", "拼多多平台商户")) {
            val wechatPddOrderNoGoods = ScreenSnapshot(
                packageName = "com.tencent.mm",
                className = "com.tencent.mm.plugin.webview.ui.tools.MMWebViewUI",
                texts = listOf(
                    "账单详情",
                    headerMerchant,
                    "-7.67",
                    "当前状态", "支付成功",
                    "商品", "商户单号XP2126113016101580645375000548",
                    "商户全称", "上海寻梦信息技术有限公司",
                    "支付方式", "零钱",
                    "交易单号", "4200001234567890"
                )
            )
            val outcome = parser.parse(wechatPddOrderNoGoods, fullAliases, fullAccounts, fullCategories)
            assertEquals(ScreenPageKind.BILL_DETAIL, outcome.pageKind)
            val draft = outcome.draft
            assertNotNull(draft)
            assertEquals(TransactionType.EXPENSE, draft!!.type)
            assertEquals(MoneyAmount.parseToMicros("7.67"), draft.origAmountMicros)
            assertEquals("拼多多", draft.merchant)
            assertFalse("Merchant must not contain 商户单号, got ${draft.merchant}", draft.merchant.contains("商户单号"))
            assertEquals(listOf("拼多多"), TagTextCodec.parse(draft.tags))
        }
    }

    private suspend fun loadFullSeedCatalog(): Triple<List<AccountAliasEntity>, List<AccountEntity>, List<CategoryEntity>> {
        val fullAccDao = FakeAccountDao()
        val fullAliasDao = FakeAccountAliasDao()
        val fullCatDao = FakeCategoryDao()
        DefaultSeedData.ensureAccountsAndTransitCard(fullAccDao, fullAliasDao)
        DefaultSeedData.ensurePresetCategories(fullCatDao)
        return Triple(fullAliasDao.getEnabled(), fullAccDao.getAll(), fullCatDao.getAll())
    }

    @Test
    fun parsesUnsignedAlipayXianyuSaleIncomeBillWithoutLeakingMetaOrDisclaimer() = runTest {
        val (fullAliases, fullAccounts, fullCategories) = loadFullSeedCatalog()

        // 1. 真实支付宝 80元 闲鱼出售商品账单（无符号金额 + 脱敏对手方 + 关联记录 + 账单分类: 收入 + 标签推广 + 备注免责声明）
        val nodeSplitSnapshot = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "com.alipay.mobile.bill.detail.ui.BillDetailActivity",
            texts = listOf(
                "****6",
                "80元",
                "交易成功",
                "关联记录",
                "查看关联记录",
                "创建时间", "2026-12-01 10:20:30",
                "商品说明", "一木记账永久会员",
                "账单分类", "收入",
                "标签", "开通记账本，自动生成标签统计报告",
                "备注", "此类交易实收金额请以资金实际到账情况为准"
            )
        )
        val inlineColonSnapshot = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "com.alipay.mobile.bill.detail.ui.BillDetailActivity",
            texts = listOf(
                "****6",
                "80元",
                "交易成功",
                "关联记录",
                "查看关联记录",
                "创建时间",
                "商品说明: 一木记账永久会员",
                "账单分类: 收入",
                "标签: 开通记账本，自动生成标签统计报告",
                "备注: 此类交易实收金额请以资金实际到账情况为准"
            )
        )

        for (snapshot in listOf(nodeSplitSnapshot, inlineColonSnapshot)) {
            val outcome = parser.parse(snapshot, fullAliases, fullAccounts, fullCategories)
            assertEquals(ScreenPageKind.BILL_DETAIL, outcome.pageKind)
            val draft = outcome.draft
            assertNotNull(draft)
            assertEquals(TransactionType.INCOME, draft!!.type)
            assertEquals(800_000L, draft.origAmountMicros)
            assertEquals("一木记账永久会员", draft.merchant)
            assertNotEquals("关联记录", draft.merchant)
            assertNotEquals("软件会员", draft.categoryName)
            val resolvedCat = fullCategories.firstOrNull { it.id == draft.categoryId }
            assertNotNull(resolvedCat)
            assertEquals(TransactionType.INCOME, resolvedCat!!.type)
            assertFalse("Note must not contain disclaimer, got: ${draft.note}", draft.note.contains("此类交易实收金额"))
            assertFalse("Note must not contain real-arrival disclaimer, got: ${draft.note}", draft.note.contains("实收金额请以资金实际到账"))
            assertFalse("Note must not contain promo text, got: ${draft.note}", draft.note.contains("开通记账本"))
        }
    }

    @Test
    fun parsesUnsignedPersonalAndQrCollectionIncomeViaUnilateralPayerOrReceiptFields() = runTest {
        val (fullAliases, fullAccounts, fullCategories) = loadFullSeedCatalog()

        // 2a. 通用个人/收钱码无符号收款：50元 + 付款方: 张三（单向付款方判定）+ 收款理由进入备注
        val payerOnlySnapshot = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "com.alipay.mobile.bill.detail.ui.BillDetailActivity",
            texts = listOf(
                "账单详情",
                "扫码收款",
                "50元",
                "交易成功",
                "付款方", "张三",
                "收款理由", "二手教材转让",
                "创建时间", "2026-12-01 11:00:00",
                "订单号", "20261201000201"
            )
        )
        val payerOutcome = parser.parse(payerOnlySnapshot, fullAliases, fullAccounts, fullCategories)
        assertEquals(ScreenPageKind.BILL_DETAIL, payerOutcome.pageKind)
        assertEquals(TransactionType.INCOME, payerOutcome.draft!!.type)
        assertEquals(MoneyAmount.parseToMicros("50.00"), payerOutcome.draft!!.origAmountMicros)
        assertTrue(payerOutcome.draft!!.note.contains("二手教材转让"))

        // 2b. 到账方式: 余额 + 到账时间
        val arrivalMethodSnapshot = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "com.alipay.mobile.bill.detail.ui.BillDetailActivity",
            texts = listOf(
                "账单详情",
                "收钱码收款",
                "50元",
                "交易成功",
                "到账方式", "余额",
                "到账时间", "2026-12-01 11:05:00",
                "订单号", "20261201000202"
            )
        )
        val methodOutcome = parser.parse(arrivalMethodSnapshot, fullAliases, fullAccounts, fullCategories)
        assertEquals(ScreenPageKind.BILL_DETAIL, methodOutcome.pageKind)
        assertEquals(TransactionType.INCOME, methodOutcome.draft!!.type)
        assertEquals(MoneyAmount.parseToMicros("50.00"), methodOutcome.draft!!.origAmountMicros)

        // 2c. 仅含 到账时间（验证 INCOME_TIME_KEYWORDS 同步生效）与 入账银行卡
        val arrivalTimeOnlySnapshot = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "com.alipay.mobile.bill.detail.ui.BillDetailActivity",
            texts = listOf(
                "账单详情",
                "收钱码收款",
                "50元",
                "交易成功",
                "到账时间", "2026-12-01 11:06:00",
                "订单号", "20261201000203"
            )
        )
        val timeOnlyOutcome = parser.parse(arrivalTimeOnlySnapshot, fullAliases, fullAccounts, fullCategories)
        assertEquals(TransactionType.INCOME, timeOnlyOutcome.draft!!.type)

        val bankCardMethodSnapshot = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "com.alipay.mobile.bill.detail.ui.BillDetailActivity",
            texts = listOf(
                "账单详情",
                "收钱码收款",
                "50元",
                "交易成功",
                "入账银行卡", "招商银行(6688)",
                "订单号", "20261201000204"
            )
        )
        val bankCardOutcome = parser.parse(bankCardMethodSnapshot, fullAliases, fullAccounts, fullCategories)
        assertEquals(TransactionType.INCOME, bankCardOutcome.draft!!.type)
    }

    @Test
    fun parsesUnsignedSalaryInvestmentAndReimbursementViaOfficialBillCategoryFields() = runTest {
        val (fullAliases, fullAccounts, fullCategories) = loadFullSeedCatalog()

        // 3. 通用无符号工资/理财收益/报销入账
        val categoryCases = listOf(
            listOf("账单详情", "余额宝", "1200元", "交易成功", "账单分类", "理财收益", "创建时间", "2026-12-01 09:00:00", "订单号", "20261201000301"),
            listOf("账单详情", "某科技有限公司", "1200元", "交易成功", "账单分类", "工资", "创建时间", "2026-12-01 09:05:00", "订单号", "20261201000302"),
            listOf("账单详情", "某公司财务", "1200元", "交易成功", "交易分类", "报销 >", "创建时间", "2026-12-01 09:10:00", "订单号", "20261201000303"),
            listOf("账单详情", "某基金", "1200元", "交易成功", "收支类型", "投资分红收益 ›", "创建时间", "2026-12-01 09:15:00", "订单号", "20261201000304")
        )

        for (caseLines in categoryCases) {
            val snapshot = ScreenSnapshot(
                packageName = "com.eg.android.AlipayGphone",
                className = "com.alipay.mobile.bill.detail.ui.BillDetailActivity",
                texts = caseLines
            )
            val outcome = parser.parse(snapshot, fullAliases, fullAccounts, fullCategories)
            assertEquals(ScreenPageKind.BILL_DETAIL, outcome.pageKind)
            assertNotNull(outcome.draft)
            assertEquals("Expected INCOME for $caseLines", TransactionType.INCOME, outcome.draft!!.type)
            assertEquals(MoneyAmount.parseToMicros("1200.00"), outcome.draft!!.origAmountMicros)
        }
    }

    @Test
    fun parsesUnsignedLatePageBalanceAndRedPacketIncomeBeyondLine12AndSkipsQuestions() = runTest {
        val (fullAliases, fullAccounts, fullCategories) = loadFullSeedCatalog()

        // 4. 通用无符号红包/余额入账（第 15 行以后出现 已存入余额 / 资金已到账）
        val commonHeader = listOf(
            "账单详情",
            "个人红包",
            "66.66元",
            "交易成功",
            "创建时间", "2026-12-01 12:00:00",
            "交易单号", "20261201000401",
            "账单服务", "查看往来记录",
            "对订单有疑问",
            "更多",
            "删除账单",
            "分类",
            "计入收支"
        )
        assertTrue(commonHeader.size >= 15)

        for (noticeLine in listOf("已存入余额", "资金已到账", "已转入余额宝", "入账成功")) {
            val snapshot = ScreenSnapshot(
                packageName = "com.eg.android.AlipayGphone",
                className = "com.alipay.mobile.bill.detail.ui.BillDetailActivity",
                texts = commonHeader + noticeLine
            )
            val outcome = parser.parse(snapshot, fullAliases, fullAccounts, fullCategories)
            assertEquals(ScreenPageKind.BILL_DETAIL, outcome.pageKind)
            assertEquals("Expected INCOME for late notice: $noticeLine", TransactionType.INCOME, outcome.draft!!.type)
            assertEquals(MoneyAmount.parseToMicros("66.66"), outcome.draft!!.origAmountMicros)
        }

        // 带问号的帮助文案绝不触发入账兜底
        val helpQuestionSnapshot = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "com.alipay.mobile.bill.detail.ui.BillDetailActivity",
            texts = commonHeader + "资金已到账了吗？"
        )
        val helpOutcome = parser.parse(helpQuestionSnapshot, fullAliases, fullAccounts, fullCategories)
        assertEquals(ScreenPageKind.BILL_DETAIL, helpOutcome.pageKind)
        assertEquals(TransactionType.EXPENSE, helpOutcome.draft!!.type)
    }

    @Test
    fun parsesUnsignedRefundIncomeViaCategoryAndReturnToFields() = runTest {
        val (fullAliases, fullAccounts, fullCategories) = loadFullSeedCatalog()

        // 5. 通用无符号退款入账：35.5元 + 账单分类: 退款 / 退回至: 余额宝 / 退回时间
        val categoryRefund = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "com.alipay.mobile.bill.detail.ui.BillDetailActivity",
            texts = listOf(
                "账单详情",
                "淘宝店铺",
                "35.5元",
                "交易成功",
                "账单分类", "退款",
                "创建时间", "2026-12-01 13:00:00",
                "订单号", "20261201000501"
            )
        )
        val out1 = parser.parse(categoryRefund, fullAliases, fullAccounts, fullCategories)
        assertEquals(TransactionType.INCOME, out1.draft!!.type)
        assertEquals(MoneyAmount.parseToMicros("35.50"), out1.draft!!.origAmountMicros)

        val returnToRefund = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "com.alipay.mobile.bill.detail.ui.BillDetailActivity",
            texts = listOf(
                "账单详情",
                "淘宝店铺",
                "35.5元",
                "退回至", "余额宝",
                "退回时间", "2026-12-01 13:05:00",
                "订单号", "20261201000502"
            )
        )
        val out2 = parser.parse(returnToRefund, fullAliases, fullAccounts, fullCategories)
        assertEquals(TransactionType.INCOME, out2.draft!!.type)
        assertEquals(MoneyAmount.parseToMicros("35.50"), out2.draft!!.origAmountMicros)
        assertTrue(out2.draft!!.note.contains("余额宝"))

        val returnTimeOnlyRefund = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "com.alipay.mobile.bill.detail.ui.BillDetailActivity",
            texts = listOf(
                "账单详情",
                "淘宝店铺",
                "35.5元",
                "退回时间", "2026-12-01 13:06:00",
                "订单号", "20261201000503"
            )
        )
        val out3 = parser.parse(returnTimeOnlyRefund, fullAliases, fullAccounts, fullCategories)
        assertEquals(TransactionType.INCOME, out3.draft!!.type)
    }

    @Test
    fun parsesAlipayXianyuSplitDeductionWithFeeDescriptionIntoNote() = runTest {
        val (fullAliases, fullAccounts, fullCategories) = loadFullSeedCatalog()

        // 6. 真实支付宝 支出0.48元 闲鱼分账扣款账单
        val maskedSplitSnapshot = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "com.alipay.mobile.bill.detail.ui.BillDetailActivity",
            texts = listOf(
                "****6",
                "支出0.48元",
                "交易成功",
                "关联记录",
                "查看关联记录",
                "创建时间", "2026-12-01 10:20:31",
                "付款方式", "支付宝余额",
                "分账说明", "基础软件服务费(3316597899024007575)扣款",
                "账单分类", "其他支出",
                "标签", "开通记账本，自动生成标签统计报告",
                "备注", "此类交易实收金额请以资金实际到账情况为准"
            )
        )
        val xianyuSplitSnapshot = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "com.alipay.mobile.bill.detail.ui.BillDetailActivity",
            texts = listOf(
                "账单详情",
                "闲鱼",
                "支出0.48元",
                "交易成功",
                "创建时间", "2026-12-01 10:20:31",
                "付款方式", "支付宝余额",
                "分账说明: 基础软件服务费(3316597899024007575)扣款",
                "订单号", "20261201000601"
            )
        )

        for (snapshot in listOf(maskedSplitSnapshot, xianyuSplitSnapshot)) {
            val outcome = parser.parse(snapshot, fullAliases, fullAccounts, fullCategories)
            assertEquals(ScreenPageKind.BILL_DETAIL, outcome.pageKind)
            val draft = outcome.draft
            assertNotNull(draft)
            assertEquals(TransactionType.EXPENSE, draft!!.type)
            assertEquals(4_800L, draft.origAmountMicros)
            assertTrue(
                "Expected note to contain 基础软件服务费(3316597899024007575)扣款, got: ${draft.note}",
                draft.note.contains("基础软件服务费(3316597899024007575)扣款")
            )
            assertFalse(draft.note.contains("此类交易实收金额"))
        }

        // 扣款说明同样进入备注
        val deductionDescSnapshot = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "com.alipay.mobile.bill.detail.ui.BillDetailActivity",
            texts = listOf(
                "账单详情",
                "闲鱼",
                "支出0.48元",
                "交易成功",
                "付款方式", "支付宝余额",
                "扣款说明", "平台技术服务费扣款",
                "订单号", "20261201000602"
            )
        )
        val deductOutcome = parser.parse(deductionDescSnapshot, fullAliases, fullAccounts, fullCategories)
        assertEquals(TransactionType.EXPENSE, deductOutcome.draft!!.type)
        assertTrue(deductOutcome.draft!!.note.contains("平台技术服务费扣款"))
    }

    @Test
    fun preventsFalseIncomeOnBankTransferReceiptPaymentMethodExpenseCategoryAndSignedExpense() = runTest {
        val (fullAliases, fullAccounts, fullCategories) = loadFullSeedCatalog()

        // 7a. 同时含 付款方 + 收款方 的银行转出回单 -> EXPENSE
        val bankTransferReceipt = ScreenSnapshot(
            packageName = "cmb.pb",
            className = "com.cmb.TransferReceiptActivity",
            texts = listOf(
                "电子回单",
                "转账金额", "¥500.00",
                "付款方", "张三",
                "收款方", "李四",
                "交易时间", "2026-12-01 14:00:00",
                "流水号", "CMB20261201000701"
            )
        )
        val bankOutcome = parser.parse(bankTransferReceipt, fullAliases, fullAccounts, fullCategories)
        assertEquals(ScreenPageKind.BILL_DETAIL, bankOutcome.pageKind)
        assertEquals(TransactionType.EXPENSE, bankOutcome.draft!!.type)

        // 7b. 含 付款方式 的无符号支出 -> EXPENSE
        val paymentMethodExpense = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "com.alipay.mobile.bill.detail.ui.BillDetailActivity",
            texts = listOf(
                "账单详情",
                "便利蜂",
                "25.00",
                "交易成功",
                "付款方式", "花呗",
                "创建时间", "2026-12-01 14:05:00",
                "订单号", "20261201000702"
            )
        )
        val pmOutcome = parser.parse(paymentMethodExpense, fullAliases, fullAccounts, fullCategories)
        assertEquals(TransactionType.EXPENSE, pmOutcome.draft!!.type)

        // 7c. 含 账单分类: 餐饮美食 的普通支出 -> EXPENSE
        val diningCategoryExpense = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "com.alipay.mobile.bill.detail.ui.BillDetailActivity",
            texts = listOf(
                "账单详情",
                "兰州拉面",
                "18元",
                "交易成功",
                "账单分类", "餐饮美食",
                "创建时间", "2026-12-01 14:10:00",
                "订单号", "20261201000703"
            )
        )
        val diningOutcome = parser.parse(diningCategoryExpense, fullAliases, fullAccounts, fullCategories)
        assertEquals(TransactionType.EXPENSE, diningOutcome.draft!!.type)

        // 7d. 含 支出80元 的账单（即使伴随收入字样）-> EXPENSE
        val signedExpense = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "com.alipay.mobile.bill.detail.ui.BillDetailActivity",
            texts = listOf(
                "账单详情",
                "某商户",
                "支出80元",
                "交易成功",
                "账单分类", "收入",
                "资金已到账",
                "创建时间", "2026-12-01 14:15:00",
                "订单号", "20261201000704"
            )
        )
        val signedOutcome = parser.parse(signedExpense, fullAliases, fullAccounts, fullCategories)
        assertEquals(TransactionType.EXPENSE, signedOutcome.draft!!.type)
        assertEquals(800_000L, signedOutcome.draft!!.origAmountMicros)
    }

    @Test
    fun excludesEmptyRemarkDisclaimerAndPromoFromMerchantNoteAndClassification() = runTest {
        val (fullAliases, fullAccounts, fullCategories) = loadFullSeedCatalog()

        // 8. 空备注紧跟免责声明与推广语：既不进 merchant 也不进 note
        val multiLineEmptyRemark = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "com.alipay.mobile.bill.detail.ui.BillDetailActivity",
            texts = listOf(
                "账单详情",
                "****6",
                "80元",
                "交易成功",
                "收款方式", "支付宝余额",
                "标签", "开通记账本，自动生成标签统计报告",
                "备注", "此类交易实收金额请以资金实际到账情况为准",
                "创建时间", "2026-12-01 15:00:00",
                "订单号", "20261201000801"
            )
        )
        val promoDirectlyAfterRemark = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "com.alipay.mobile.bill.detail.ui.BillDetailActivity",
            texts = listOf(
                "账单详情",
                "****6",
                "80元",
                "交易成功",
                "收款方式", "支付宝余额",
                "备注", "开通记账本，自动生成标签统计报告",
                "创建时间", "2026-12-01 15:05:00",
                "订单号", "20261201000802"
            )
        )
        val clickHintAndInlineDisclaimer = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "com.alipay.mobile.bill.detail.ui.BillDetailActivity",
            texts = listOf(
                "账单详情",
                "****6",
                "80元",
                "交易成功",
                "收款方式", "支付宝余额",
                "备注", "点击添加备注",
                "实收金额请以资金实际到账情况为准",
                "创建时间", "2026-12-01 15:10:00",
                "订单号", "20261201000803"
            )
        )
        val inlineColonRemark = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "com.alipay.mobile.bill.detail.ui.BillDetailActivity",
            texts = listOf(
                "账单详情",
                "****6",
                "80元",
                "交易成功",
                "收款方式", "支付宝余额",
                "备注: 此类交易实收金额请以资金实际到账情况为准",
                "标签: 自动生成标签统计报告",
                "创建时间", "2026-12-01 15:15:00",
                "订单号", "20261201000804"
            )
        )

        val forbiddenFragments = listOf(
            "此类交易实收金额",
            "实收金额请以资金实际到账",
            "开通记账本",
            "自动生成标签统计",
            "点击添加备注"
        )
        for (snapshot in listOf(multiLineEmptyRemark, promoDirectlyAfterRemark, clickHintAndInlineDisclaimer, inlineColonRemark)) {
            val outcome = parser.parse(snapshot, fullAliases, fullAccounts, fullCategories)
            assertEquals(ScreenPageKind.BILL_DETAIL, outcome.pageKind)
            val draft = outcome.draft
            assertNotNull(draft)
            assertEquals("", draft!!.merchant)
            for (fragment in forbiddenFragments) {
                assertFalse("Merchant leaked $fragment: ${draft.merchant}", draft.merchant.contains(fragment))
                assertFalse("Note leaked $fragment: ${draft.note}", draft.note.contains(fragment))
            }
        }
    }

    @Test
    fun blocksDouyinAndEcommerceFeedWindowsWhilePreservingCheckoutContainersAndExportsPackageSets() {
        val douyinBlocked = listOf(
            "com.ss.android.ugc.aweme.main.MainActivity",
            "com.ss.android.ugc.aweme.live.LivePlayActivity",
            "com.ss.android.ugc.aweme.detail.ui.DetailActivity",
            "com.ss.android.ugc.aweme.search.activity.SearchResultActivity",
            "com.ss.android.ugc.aweme.profile.ui.UserProfileActivity",
            "com.ss.android.ugc.aweme.im.sdk.chat.ChatRoomActivity"
        )
        for (cls in douyinBlocked) {
            assertTrue("Expected Douyin feed/chat window blocked: $cls", ScreenBillParser.isBlockedChatOrFeedWindow("com.ss.android.ugc.aweme", cls))
        }

        val douyinSafe = listOf(
            "com.android.bytedance.cjpay.CJPayCashierActivity",
            "com.ss.android.ugc.aweme.commerce.order.OrderDetailActivity",
            "com.ss.android.ugc.aweme.commerce.buynow.BuyNowActivity",
            "com.bytedance.ies.bullet.ui.common.BulletContainerActivity",
            "com.bytedance.hybrid.spark.page.SparkActivity",
            "com.ss.android.ugc.aweme.mall.MallMainActivity"
        )
        for (cls in douyinSafe) {
            assertFalse("Expected Douyin safe checkout/container window allowed: $cls", ScreenBillParser.isBlockedChatOrFeedWindow("com.ss.android.ugc.aweme", cls))
        }

        val taobaoBlocked = listOf(
            "com.taobao.taolive.room.TaoLiveVideoActivity",
            "com.taobao.search.sf.SearchDoorActivity",
            "com.taobao.cart.CartActivity"
        )
        val taobaoSafe = listOf(
            "com.taobao.tao.TBMainActivity",
            "com.alipay.android.msp.ui.views.MspContainerActivity",
            "com.taobao.themis.container.app.TMSActivity",
            "com.taobao.order.ConfirmOrderActivity",
            "com.taobao.order.detail.OrderDetailActivity"
        )
        for (pkg in listOf("com.taobao.taobao", "com.tmall.wireless")) {
            for (cls in taobaoBlocked) {
                assertTrue("Expected $pkg feed window blocked: $cls", ScreenBillParser.isBlockedChatOrFeedWindow(pkg, cls))
            }
            for (cls in taobaoSafe) {
                assertFalse("Expected $pkg safe window allowed: $cls", ScreenBillParser.isBlockedChatOrFeedWindow(pkg, cls))
            }
        }

        assertTrue(ScreenBillParser.isBlockedChatOrFeedWindow("com.xunmeng.pinduoduo", "com.xunmeng.pinduoduo.ui.activity.HomeActivity"))
        assertFalse(ScreenBillParser.isBlockedChatOrFeedWindow("com.xunmeng.pinduoduo", "com.xunmeng.pinduoduo.activity.NewPageActivity"))

        assertTrue(ScreenBillParser.isBlockedChatOrFeedWindow("com.jingdong.app.mall", "com.jingdong.app.mall.MainFrameActivity"))
        assertFalse(ScreenBillParser.isBlockedChatOrFeedWindow("com.jingdong.app.mall", "com.jd.lib.ordercenter.detail.OrderDetailActivity"))

        for (pkg in listOf("com.sankuai.meituan", "com.sankuai.meituan.takeoutnew", "me.ele")) {
            assertTrue("Expected $pkg MainActivity blocked", ScreenBillParser.isBlockedChatOrFeedWindow(pkg, "$pkg.MainActivity"))
            assertFalse("Expected $pkg PayActivity allowed", ScreenBillParser.isBlockedChatOrFeedWindow(pkg, "$pkg.PayActivity"))
            assertFalse("Expected $pkg OrderDetailActivity allowed", ScreenBillParser.isBlockedChatOrFeedWindow(pkg, "$pkg.OrderDetailActivity"))
        }

        val watchedExact = ScreenBillParser.watchedExactPackages()
        assertTrue(watchedExact.isNotEmpty())
        for (expectedPkg in listOf(
            "com.tencent.mm",
            "com.eg.android.AlipayGphone",
            "com.taobao.taobao",
            "com.ss.android.ugc.aweme",
            "com.cmbchina.pb",
            "com.wise.android",
            "com.monzo.android"
        )) {
            assertTrue("Missing expected watched exact package: $expectedPkg", expectedPkg in watchedExact)
        }

        val ecommerceOnly = ScreenBillParser.ecommerceOnlyPackages()
        assertTrue(ecommerceOnly.isNotEmpty())
        for (expectedPkg in listOf(
            "com.xunmeng.pinduoduo",
            "com.taobao.taobao",
            "com.tmall.wireless",
            "com.jingdong.app.mall",
            "com.sankuai.meituan",
            "com.sankuai.meituan.takeoutnew",
            "me.ele",
            "com.ss.android.ugc.aweme"
        )) {
            assertTrue("Missing expected ecommerce package: $expectedPkg", expectedPkg in ecommerceOnly)
        }
        assertFalse("com.tencent.mm" in ecommerceOnly)
        assertFalse("com.eg.android.AlipayGphone" in ecommerceOnly)
    }

    @Test
    fun filtersJdPaySuccessOnlinePayZeroPromoBannersAndCashierInactiveDiscountLookahead() = runTest {
        val (fullAliases, fullAccounts, fullCategories) = loadFullSeedCatalog()

        // 1 & 2. 真实用户上报的京东 PAY_SUCCESS 报文：不把「在线支付¥0」剥成「线」，不把领券/以旧换新横幅抓成商户或商品名
        val reportedJdPaySuccess = ScreenSnapshot(
            packageName = "com.jingdong.app.mall",
            className = "com.jd.lib.pay.PaySuccessActivity",
            texts = listOf(
                "支付成功",
                "在线支付¥0",
                "点击领百元券",
                "以旧换新",
                "本单可享以旧换新，最高补贴1000元",
                "立即领取"
            )
        )
        val signal = parser.detectCheckoutCompletionSignal(reportedJdPaySuccess)
        assertNotNull(signal)
        assertEquals(ScreenPageKind.PAY_SUCCESS, signal!!.pageKind)
        assertEquals("", signal.merchantHint)
        assertEquals("", signal.goodsHint)
        assertNull(signal.confirmedAmountMicros)
        assertEquals(ScreenPageKind.UNKNOWN, parser.parse(reportedJdPaySuccess, fullAliases, fullAccounts, fullCategories).pageKind)

        // 带正向实付金额与查看订单的京东 PAY_SUCCESS 与单字符前后缀剥离防护
        val jdPaySuccessWithAmount = ScreenSnapshot(
            packageName = "com.jingdong.app.mall",
            className = "com.jd.lib.pay.PaySuccessActivity",
            texts = listOf(
                "支付成功",
                "在线支付¥0",
                "点击领百元券",
                "以旧换新",
                "本单可享以旧换新，最高补贴1000元",
                "立即领取",
                "¥9.11",
                "查看订单"
            )
        )
        val parsedWithAmount = parser.parse(jdPaySuccessWithAmount, fullAliases, fullAccounts, fullCategories)
        assertEquals(ScreenPageKind.PAY_SUCCESS, parsedWithAmount.pageKind)
        assertNotNull(parsedWithAmount.draft)
        assertNotEquals("线", parsedWithAmount.draft!!.merchant)
        assertEquals("", parsedWithAmount.draft!!.merchant)
        assertFalse(parsedWithAmount.draft!!.note.contains("点击领百元券"))
        assertFalse(parsedWithAmount.draft!!.note.contains("以旧换新"))
        assertFalse(parsedWithAmount.draft!!.note.contains("立即领取"))

        val singleCharFragmentGuard = ScreenSnapshot(
            packageName = "com.jingdong.app.mall",
            className = "com.jd.lib.pay.PaySuccessActivity",
            texts = listOf("支付成功", "在X支付", "¥9.11", "查看订单")
        )
        val singleCharOutcome = parser.parse(singleCharFragmentGuard, fullAliases, fullAccounts, fullCategories)
        assertEquals(ScreenPageKind.PAY_SUCCESS, singleCharOutcome.pageKind)
        assertEquals("", singleCharOutcome.draft!!.merchant)
        assertEquals("", parser.detectCheckoutCompletionSignal(singleCharFragmentGuard)!!.merchantHint)

        // 3. 收银台未生效/推广优惠文案位于「立即支付 ¥9.11」或独立「¥9.11」上方时，discountAmountMicros 必须为 0L
        val inactiveOrPromoLines = listOf(
            "无可用优惠",
            "使用优惠",
            "浦发银行信用卡(1277) 享优惠",
            "本单可享以旧换新，最高补贴1000元"
        )
        for (noiseLine in inactiveOrPromoLines) {
            val abovePayBtn = ScreenSnapshot(
                packageName = "com.jingdong.app.mall",
                className = "com.jd.lib.pay.CashierActivity",
                texts = listOf(
                    "付款方式",
                    "浦发银行信用卡(1277)",
                    noiseLine,
                    "立即支付 ¥9.11"
                )
            )
            val pendingBtn = parser.extractPendingCheckout(abovePayBtn)
            assertNotNull("Expected Stage 1 for $noiseLine above pay button", pendingBtn)
            assertEquals(91100L, pendingBtn!!.origAmountMicros)
            assertEquals("Expected 0 discount for $noiseLine above pay button", 0L, pendingBtn.discountAmountMicros)

            val aboveStandalone = ScreenSnapshot(
                packageName = "com.jingdong.app.mall",
                className = "com.jd.lib.pay.CashierActivity",
                texts = listOf(
                    "付款方式",
                    "浦发银行信用卡(1277)",
                    noiseLine,
                    "¥9.11",
                    "确认付款"
                )
            )
            val pendingStandalone = parser.extractPendingCheckout(aboveStandalone)
            assertNotNull("Expected Stage 1 for $noiseLine above standalone amount", pendingStandalone)
            assertEquals(91100L, pendingStandalone!!.origAmountMicros)
            assertEquals("Expected 0 discount for $noiseLine above standalone amount", 0L, pendingStandalone.discountAmountMicros)
        }

        // 真实优惠（支付优惠/-¥3.00、微信立减金/-¥5.00、已优惠 ¥1.35）继续正常提取
        val realPayDiscount = parser.extractPendingCheckout(
            ScreenSnapshot(
                packageName = "com.eg.android.AlipayGphone",
                className = "com.alipay.android.msp.ui.views.MspContainerActivity",
                texts = listOf("付款详情", "¥12.66", "支付优惠", "-¥3.00", "付款方式", "花呗", "确认付款")
            )
        )
        assertEquals(MoneyAmount.parseToMicros("3.00"), realPayDiscount!!.discountAmountMicros)

        val realWeChatDiscount = parser.extractPendingCheckout(
            ScreenSnapshot(
                packageName = "com.tencent.mm",
                className = "com.tencent.mm.plugin.wallet.pay.ui.WalletPayUI",
                texts = listOf("付款方式", "零钱", "微信立减金", "-¥5.00", "¥20.00", "立即支付")
            )
        )
        assertEquals(MoneyAmount.parseToMicros("5.00"), realWeChatDiscount!!.discountAmountMicros)

        val realSummaryDiscount = parser.extractPendingCheckout(
            ScreenSnapshot(
                packageName = "com.jingdong.app.mall",
                className = "com.jd.lib.pay.CashierActivity",
                texts = listOf("付款方式", "浦发银行信用卡(1277)", "已优惠 ¥1.35", "立即支付 ¥9.11")
            )
        )
        assertEquals(MoneyAmount.parseToMicros("1.35"), realSummaryDiscount!!.discountAmountMicros)
    }

    @Test
    fun validatesGenericGoodsPlaceholderAndChoosePreferredGoodsSummaryContracts() {
        val genericSamples = listOf(
            "",
            "   ",
            "---",
            "京东商品",
            "京东订单",
            "淘宝订单",
            "淘宝商品",
            "拼多多订单",
            "拼多多商品",
            "抖音商城订单",
            "美团订单",
            "饿了么订单",
            "小红书订单",
            "得物订单",
            "唯品会订单",
            "盒马订单",
            "山姆订单",
            "线上购物订单",
            "在线支付",
            "在线下单",
            "购物车结算",
            "合并付款",
            "待付款订单",
            "商场订单",
            "购买商品",
            "12345678",
            "241123998877665544",
            "订单编号:394857102938475601",
            "商户单号XP2126113016101580645375000548",
            "SF1234567890123",
            "88VIP专享",
            "先鉴别后发货",
            "点击领百元券、以旧换新、立即领取",
            "7天无理由 · 运费险"
        )
        for (sample in genericSamples) {
            assertTrue("Expected placeholder for '$sample'", ScreenBillParser.isGenericGoodsPlaceholder(sample))
        }

        val realSamples = listOf(
            "绿联Type-C数据线 1米 x1",
            "皇家猫粮全价成猫粮2kg",
            "Member's Mark 原味瑞士卷 16枚",
            "Nike Dunk Low 熊猫配色",
            "一木记账永久会员",
            "基础软件服务费(3316597899024007575)扣款",
            "收到口令红包"
        )
        for (sample in realSamples) {
            assertFalse("Expected real goods for '$sample'", ScreenBillParser.isGenericGoodsPlaceholder(sample))
        }

        // Stage 0 已有真实商品时不被泛化壳词覆盖
        assertEquals(
            "绿联Type-C数据线 1米 x1",
            ScreenBillParser.choosePreferredGoodsSummary("绿联Type-C数据线 1米 x1", "京东订单")
        )
        assertEquals(
            "绿联Type-C数据线 1米 x1",
            ScreenBillParser.choosePreferredGoodsSummary("绿联Type-C数据线 1米 x1", "淘宝商品")
        )
        assertEquals(
            "绿联Type-C数据线 1米 x1",
            ScreenBillParser.choosePreferredGoodsSummary("绿联Type-C数据线 1米 x1", "在线支付")
        )
        assertEquals(
            "绿联Type-C数据线 1米 x1",
            ScreenBillParser.choosePreferredGoodsSummary("绿联Type-C数据线 1米 x1", "")
        )

        // existing 为空或泛化占位而 incoming 为真实商品 -> 返回 incoming
        assertEquals(
            "维达抽纸24包",
            ScreenBillParser.choosePreferredGoodsSummary("", "维达抽纸24包")
        )
        assertEquals(
            "维达抽纸24包",
            ScreenBillParser.choosePreferredGoodsSummary("京东商品", "维达抽纸24包")
        )

        // 两者均为真实商品 -> 保留更有信息量的非促销文本
        assertEquals(
            "优衣库男士法兰绒格子衬衫",
            ScreenBillParser.choosePreferredGoodsSummary("优衣库衬衫", "优衣库男士法兰绒格子衬衫")
        )
        assertEquals(
            "优衣库男士法兰绒格子衬衫",
            ScreenBillParser.choosePreferredGoodsSummary("优衣库男士法兰绒格子衬衫", "【百亿补贴】优衣库衬衫")
        )
        assertEquals(
            "",
            ScreenBillParser.choosePreferredGoodsSummary("京东订单", "在线支付")
        )
    }

    @Test
    fun coversFiveNewShoppingAppsPackagesPowerPolicyAndFeedWindowBlocking() {
        val blockedCases = mapOf(
            "com.xingin.xhs" to listOf(
                "com.xingin.xhs.index.v2.IndexActivityV2",
                "com.xingin.xhs.community.NoteDetailActivity",
                "com.xingin.xhs.search.SearchResultActivity",
                "com.xingin.xhs.goods.GoodsDetailActivity",
                "com.xingin.xhs.im.ChatActivity"
            ),
            "com.shizhuang.duapp" to listOf(
                "com.shizhuang.duapp.modules.home.ui.HomeActivity",
                "com.shizhuang.duapp.community.CommunityActivity",
                "com.shizhuang.duapp.modules.product.ProductDetailActivity",
                "com.shizhuang.duapp.trend.TrendDetailActivity",
                "com.shizhuang.duapp.identify.IdentifyActivity"
            ),
            "com.achievo.vipshop" to listOf(
                "com.achievo.vipshop.activity.MainActivity",
                "com.achievo.vipshop.brand.BrandDetailActivity",
                "com.achievo.vipshop.sale.SpecialSaleActivity",
                "com.achievo.vipshop.product.ProductDetailActivity",
                "com.achievo.vipshop.cart.CartActivity"
            ),
            "com.wudaokou.hippo" to listOf(
                "com.wudaokou.hippo.home.MainActivity",
                "com.wudaokou.hippo.category.CategoryActivity",
                "com.wudaokou.hippo.detail.GoodsDetailActivity",
                "com.wudaokou.hippo.cart.CartActivity"
            ),
            "cn.samsclub.app" to listOf(
                "cn.samsclub.app.ui.MainActivity",
                "cn.samsclub.app.product.ProductDetailActivity",
                "cn.samsclub.app.cart.CartActivity",
                "cn.samsclub.app.member.MemberCodeActivity"
            )
        )
        val allowedCases = mapOf(
            "com.xingin.xhs" to listOf(
                "com.xingin.xhs.order.ConfirmOrderActivity",
                "com.xingin.xhs.order.OrderDetailActivity",
                "com.xingin.xhs.pay.PaySuccessActivity",
                "com.xingin.xhs.cashier.XhsCashierActivity",
                "com.xingin.xhs.bill.BillDetailActivity"
            ),
            "com.shizhuang.duapp" to listOf(
                "com.shizhuang.duapp.trade.OrderDetailActivity",
                "com.shizhuang.duapp.order.ConfirmOrderActivity",
                "com.shizhuang.duapp.pay.PayActivity",
                "com.shizhuang.duapp.cashier.CashierActivity"
            ),
            "com.achievo.vipshop" to listOf(
                "com.achievo.vipshop.order.ConfirmOrderActivity",
                "com.achievo.vipshop.order.OrderDetailActivity",
                "com.achievo.vipshop.pay.PayResultActivity"
            ),
            "com.wudaokou.hippo" to listOf(
                "com.wudaokou.hippo.order.ConfirmOrderActivity",
                "com.wudaokou.hippo.order.OrderDetailActivity",
                "com.alipay.android.msp.ui.views.MspContainerActivity",
                "com.wudaokou.hippo.pay.PaySuccessActivity"
            ),
            "cn.samsclub.app" to listOf(
                "cn.samsclub.app.checkout.CheckoutActivity",
                "cn.samsclub.app.order.ConfirmOrderActivity",
                "cn.samsclub.app.order.OrderDetailActivity",
                "cn.samsclub.app.pay.PayActivity"
            )
        )

        val watchedExact = ScreenBillParser.watchedExactPackages()
        val ecommerceOnly = ScreenBillParser.ecommerceOnlyPackages()

        for ((pkg, blockedClasses) in blockedCases) {
            assertTrue("Missing $pkg in watchedExactPackages", pkg in watchedExact)
            assertTrue("Missing $pkg in ecommerceOnlyPackages", pkg in ecommerceOnly)
            assertTrue("Expected isEcommerceOrDeliveryPackage=true for $pkg", ScreenBillParser.isEcommerceOrDeliveryPackage(pkg))
            for (cls in blockedClasses) {
                assertTrue("Expected blocked window $pkg / $cls", ScreenBillParser.isBlockedChatOrFeedWindow(pkg, cls))
            }
            assertTrue(
                "Expected scroll event dropped for $pkg",
                KairoAccessibilityService.shouldDropNonStage1EcommerceEvent(
                    packageName = pkg,
                    eventType = android.view.accessibility.AccessibilityEvent.TYPE_VIEW_SCROLLED,
                    isStage1Active = false,
                    isDiagnosticCaptureEnabled = false,
                    nowMillis = 10_000L,
                    lastContentScanAtMillis = 0L
                )
            )
        }
        for ((pkg, allowedClasses) in allowedCases) {
            for (cls in allowedClasses) {
                assertFalse("Expected allowed window $pkg / $cls", ScreenBillParser.isBlockedChatOrFeedWindow(pkg, cls))
            }
        }
    }

    @Test
    fun purifiesNotesGoodsAndTagsAcrossTaobaoJdPddMeituanAndElemeWithAddressAndPromoNoise() = runTest {
        val (fullAliases, fullAccounts, fullCategories) = loadFullSeedCatalog()

        // 1. 淘宝：剥离 88VIP/售后贴片/收货地址/物流单号，截断 看了又看/发现更多好物 等推荐流，防地铁/机场地址误标通勤/差旅
        val taobaoNoisyOrder = ScreenSnapshot(
            packageName = "com.taobao.taobao",
            className = "com.taobao.order.detail.OrderDetailActivity",
            texts = listOf(
                "订单详情",
                "买家已付款",
                "默认地址",
                "收货人：张三 138****1234",
                "收货地址：上海市浦东新区地铁2号线张江高科站旁机场酒店88号",
                "包裹等待揽收",
                "物流单号：SF1234567890123",
                "优衣库官方旗舰店 >",
                "88VIP专享",
                "先用后付",
                "官方立减",
                "官方补贴",
                "跨店满减",
                "男装 法兰绒格子衬衫 长袖",
                "7天无理由",
                "退货宝 · 运费险 · 极速退款",
                "晚发必赔 · 晚到必赔 · 价保",
                "假一赔十 正品保障 公益宝贝",
                "破损包退 坏果包赔 过敏包退",
                "实付款 ¥129.00",
                "订单编号：394857102938475601",
                "看了又看",
                "发现更多好物",
                "直播间爆款",
                "同店推荐",
                "更多精选",
                "拼多多百亿补贴同款外套 ¥199.00"
            )
        )
        val tbOutcome = parser.parse(taobaoNoisyOrder, fullAliases, fullAccounts, fullCategories)
        assertEquals(ScreenPageKind.ORDER_DETAIL, tbOutcome.pageKind)
        val tbDraft = tbOutcome.draft!!
        assertEquals("优衣库官方旗舰店", tbDraft.merchant)
        assertEquals("服饰鞋包", tbDraft.categoryName)
        assertTrue(tbDraft.note.contains("男装 法兰绒格子衬衫 长袖"))
        for (noise in listOf(
            "88VIP专享", "先用后付", "官方立减", "官方补贴", "跨店满减", "7天无理由", "退货宝",
            "运费险", "极速退款", "晚发必赔", "晚到必赔", "价保", "假一赔十", "正品保障", "公益宝贝",
            "破损包退", "坏果包赔", "过敏包退", "收货地址", "默认地址", "包裹等待揽收", "SF1234567890123", "外套"
        )) {
            assertFalse("Taobao note leaked $noise: ${tbDraft.note}", tbDraft.note.contains(noise))
        }
        assertEquals(listOf("淘宝"), TagTextCodec.parse(tbDraft.tags))

        // 2a. 京东实测报错样本（ORDER_DETAIL 形态）：不产出「线」，不把领券/以旧换新抓入备注
        val jdReportedOrderDetail = ScreenSnapshot(
            packageName = "com.jingdong.app.mall",
            className = "com.jd.lib.ordercenter.detail.OrderDetailActivity",
            texts = listOf(
                "支付成功",
                "在线支付¥0",
                "点击领百元券",
                "以旧换新",
                "本单可享以旧换新，最高补贴1000元",
                "立即领取",
                "实付款 ¥199.00",
                "订单号：293847561029"
            )
        )
        val jdReportedOutcome = parser.parse(jdReportedOrderDetail, fullAliases, fullAccounts, fullCategories)
        assertEquals(ScreenPageKind.ORDER_DETAIL, jdReportedOutcome.pageKind)
        val jdReportedDraft = jdReportedOutcome.draft!!
        assertNotEquals("线", jdReportedDraft.merchant)
        assertEquals("", jdReportedDraft.merchant)
        assertEquals("单号:293847561029", jdReportedDraft.note)
        assertEquals(listOf("京东"), TagTextCodec.parse(jdReportedDraft.tags))

        // 2b. 京东正常订单过滤 211限时达/京东物流/京东自营/白条免息/白条分期/闪电退款/上门换新，同时保留自营旗舰店名
        val jdCleanOrder = ScreenSnapshot(
            packageName = "com.jingdong.app.mall",
            className = "com.jd.lib.ordercenter.detail.OrderDetailActivity",
            texts = listOf(
                "订单详情",
                "已完成",
                "Logitech罗技京东自营旗舰店 >",
                "京东自营 · 211限时达 · 京东物流",
                "白条免息",
                "白条分期",
                "闪电退款 · 上门换新",
                "点击领50元神券",
                "以旧换新",
                "立即领取",
                "罗技 MX Master 3S 无线蓝牙鼠标",
                "实付款：¥549.00",
                "订单号：293847561099",
                "猜你喜欢",
                "淘宝爆款鼠标 ¥99.00"
            )
        )
        val jdCleanDraft = parser.parse(jdCleanOrder, fullAliases, fullAccounts, fullCategories).draft!!
        assertEquals("Logitech罗技京东自营旗舰店", jdCleanDraft.merchant)
        assertTrue(jdCleanDraft.note.contains("罗技 MX Master 3S"))
        for (noise in listOf("211限时达", "京东物流", "白条免息", "白条分期", "闪电退款", "上门换新", "以旧换新", "立即领取", "神券")) {
            assertFalse("JD note leaked $noise: ${jdCleanDraft.note}", jdCleanDraft.note.contains(noise))
        }
        assertEquals(listOf("京东"), TagTextCodec.parse(jdCleanDraft.tags))

        // 3. 拼多多：过滤 百亿补贴/多多买菜/降价提醒/拼单成功/极速发货/顺丰包邮/坏了包赔 及 百亿补贴精选 推荐流
        val pddCleanOrder = ScreenSnapshot(
            packageName = "com.xunmeng.pinduoduo",
            className = "com.xunmeng.pinduoduo.activity.NewPageActivity",
            texts = listOf(
                "订单详情",
                "拼单成功",
                "南极人家纺旗舰店 >",
                "多多买菜",
                "降价提醒",
                "极速发货 · 顺丰包邮 · 坏了包赔",
                "【百亿补贴】纯棉四件套全棉床上用品",
                "实付款 ¥99.00",
                "订单编号：241123-123456789099999",
                "百亿补贴精选",
                "推荐商品 ¥19.90"
            )
        )
        val pddDraft = parser.parse(pddCleanOrder, fullAliases, fullAccounts, fullCategories).draft!!
        assertEquals("南极人家纺旗舰店", pddDraft.merchant)
        assertTrue(pddDraft.note.contains("纯棉四件套全棉床上用品"))
        for (noise in listOf("百亿补贴", "多多买菜", "降价提醒", "拼单成功", "极速发货", "顺丰包邮", "坏了包赔")) {
            assertFalse("PDD note leaked $noise: ${pddDraft.note}", pddDraft.note.contains(noise))
        }
        assertEquals(listOf("拼多多"), TagTextCodec.parse(pddDraft.tags))

        // 4. 美团 / 饿了么：过滤 放心吃/准时宝/准时达/骑手已接单/预计送达/商家配送/超时赔付/免配送费/会员专属
        val meituanOrder = ScreenSnapshot(
            packageName = "com.sankuai.meituan.takeoutnew",
            className = "com.sankuai.waimai.bussiness.order.detail.WMOrderDetailActivity",
            texts = listOf(
                "订单详情",
                "骑手已接单",
                "预计18:30-19:00送达",
                "放心吃 · 准时宝 · 准时达 · 超时赔付",
                "商家配送 · 免配送费 · 会员专属",
                "蜜雪冰城(观音桥店) >",
                "冰鲜柠檬水 x1",
                "实付 ¥8.00",
                "订单号：10293847561099",
                "今日必买",
                "推荐奶茶 ¥18.00"
            )
        )
        val mtDraft = parser.parse(meituanOrder, fullAliases, fullAccounts, fullCategories).draft!!
        assertEquals("蜜雪冰城(观音桥店)", mtDraft.merchant)
        assertEquals("外卖", mtDraft.categoryName)
        assertTrue(mtDraft.note.contains("冰鲜柠檬水"))
        for (noise in listOf("放心吃", "准时宝", "准时达", "骑手已接单", "预计", "商家配送", "超时赔付", "免配送费", "会员专属")) {
            assertFalse("Meituan note leaked $noise: ${mtDraft.note}", mtDraft.note.contains(noise))
        }
        assertEquals(listOf("美团"), TagTextCodec.parse(mtDraft.tags))

        val elemeOrder = ScreenSnapshot(
            packageName = "me.ele",
            className = "me.ele.order.detail.OrderDetailActivity",
            texts = listOf(
                "订单详情",
                "骑手已接单",
                "预计送达 12:15",
                "放心吃",
                "准时达",
                "超时赔付",
                "免配送费",
                "肯德基宅急送（中关村店）",
                "香辣鸡腿堡套餐 x1",
                "合计实付 ¥29.00",
                "订单号：8829103847560001"
            )
        )
        val eleDraft = parser.parse(elemeOrder, fullAliases, fullAccounts, fullCategories).draft!!
        assertEquals("肯德基宅急送（中关村店）", eleDraft.merchant)
        assertEquals("外卖", eleDraft.categoryName)
        assertTrue(eleDraft.note.contains("香辣鸡腿堡套餐"))
        assertFalse(eleDraft.note.contains("放心吃"))
        assertFalse(eleDraft.note.contains("骑手已接单"))
        assertEquals(listOf("饿了么"), TagTextCodec.parse(eleDraft.tags))
    }

    @Test
    fun parsesDouyinXhsDewuVipshopHemaAndSamsOrdersWithCleanGoodsNotesAndTruncation() = runTest {
        val (fullAliases, fullAccounts, fullCategories) = loadFullSeedCatalog()

        // 1. 抖音
        val douyinOrder = ScreenSnapshot(
            packageName = "com.ss.android.ugc.aweme",
            className = "com.ss.android.ugc.aweme.commerce.order.OrderDetailActivity",
            texts = listOf(
                "订单详情",
                "买家已付款",
                "三只松鼠官方旗舰店 >",
                "买手推荐",
                "达人推荐",
                "每日坚果大礼包 750g x1",
                "运费险",
                "实付款 ¥69.90",
                "订单编号：DY202612020001",
                "直播间爆款",
                "推荐零食 ¥29.90"
            )
        )
        val dyDraft = parser.parse(douyinOrder, fullAliases, fullAccounts, fullCategories).draft!!
        assertEquals("三只松鼠官方旗舰店", dyDraft.merchant)
        assertTrue(dyDraft.note.contains("每日坚果大礼包"))
        assertFalse(dyDraft.note.contains("买手推荐"))
        assertFalse(dyDraft.note.contains("达人推荐"))
        assertEquals(listOf("抖音"), TagTextCodec.parse(dyDraft.tags))

        // 2. 小红书
        val xhsOrder = ScreenSnapshot(
            packageName = "com.xingin.xhs",
            className = "com.xingin.xhs.order.OrderDetailActivity",
            texts = listOf(
                "订单详情",
                "买家已付款",
                "收货地址：上海市静安区地铁站旁100号",
                "兰蔻官方旗舰店 >",
                "买手推荐",
                "达人推荐",
                "兰蔻极光水精华 150ml",
                "7天无理由",
                "实付款 ¥420.00",
                "订单编号：XHS202612020002",
                "热卖推荐",
                "推荐面霜 ¥280.00"
            )
        )
        val xhsDraft = parser.parse(xhsOrder, fullAliases, fullAccounts, fullCategories).draft!!
        assertEquals("兰蔻官方旗舰店", xhsDraft.merchant)
        assertTrue(xhsDraft.note.contains("兰蔻极光水精华"))
        assertFalse(xhsDraft.note.contains("买手推荐"))
        assertFalse(xhsDraft.note.contains("达人推荐"))
        assertFalse(xhsDraft.note.contains("收货地址"))
        assertFalse(xhsDraft.note.contains("面霜"))
        assertEquals(listOf("小红书"), TagTextCodec.parse(xhsDraft.tags))

        // 3. 得物
        val dewuOrder = ScreenSnapshot(
            packageName = "com.shizhuang.duapp",
            className = "com.shizhuang.duapp.trade.OrderDetailActivity",
            texts = listOf(
                "订单详情",
                "已付款",
                "默认地址",
                "物流单号：YT9876543210",
                "得物",
                "先鉴别后发货 · 逐件查验 · 多重鉴别",
                "得物鉴别 · 官方保真 · 闪电直发 · 正品险",
                "Nike Dunk Low 熊猫配色",
                "尺码:42 x1",
                "实付款 ¥699.00",
                "订单号：DW202612020003",
                "大家都在买",
                "推荐潮鞋 ¥899.00"
            )
        )
        val dwDraft = parser.parse(dewuOrder, fullAliases, fullAccounts, fullCategories).draft!!
        assertEquals("得物", dwDraft.merchant)
        assertTrue(dwDraft.note.contains("Nike Dunk Low 熊猫配色"))
        for (noise in listOf("先鉴别后发货", "逐件查验", "多重鉴别", "得物鉴别", "官方保真", "闪电直发", "正品险", "默认地址", "YT9876543210")) {
            assertFalse("Dewu note leaked $noise: ${dwDraft.note}", dwDraft.note.contains(noise))
        }
        assertEquals(listOf("得物"), TagTextCodec.parse(dwDraft.tags))

        // 4. 唯品会
        val vipOrder = ScreenSnapshot(
            packageName = "com.achievo.vipshop",
            className = "com.achievo.vipshop.order.OrderDetailActivity",
            texts = listOf(
                "订单详情",
                "买家已付款",
                "波司登官方旗舰店 >",
                "品牌特卖",
                "限时特卖",
                "唯品快抢 · 正品险 · 极速退款",
                "波司登极寒鹅绒羽绒服",
                "实付款 ¥899.00",
                "订单号：VIP202612020004",
                "更多精选",
                "推荐大衣 ¥599.00"
            )
        )
        val vipDraft = parser.parse(vipOrder, fullAliases, fullAccounts, fullCategories).draft!!
        assertEquals("波司登官方旗舰店", vipDraft.merchant)
        assertEquals("服饰鞋包", vipDraft.categoryName)
        assertTrue(vipDraft.note.contains("波司登极寒鹅绒羽绒服"))
        for (noise in listOf("品牌特卖", "限时特卖", "唯品快抢", "正品险", "极速退款")) {
            assertFalse("Vipshop note leaked $noise: ${vipDraft.note}", vipDraft.note.contains(noise))
        }
        assertEquals(listOf("唯品会"), TagTextCodec.parse(vipDraft.tags))

        // 5. 盒马
        val hemaOrder = ScreenSnapshot(
            packageName = "com.wudaokou.hippo",
            className = "com.wudaokou.hippo.order.OrderDetailActivity",
            texts = listOf(
                "订单详情",
                "已付款",
                "盒马鲜生",
                "盒马日日鲜 · 小时达 · 冷链配送 · 免配送费",
                "预计12:30送达",
                "挪威三文鱼切片 200g x1",
                "配送费 ¥0.00",
                "实付款 ¥49.90",
                "订单号：HM202612020005",
                "今日必买",
                "推荐牛排 ¥79.00"
            )
        )
        val hmDraft = parser.parse(hemaOrder, fullAliases, fullAccounts, fullCategories).draft!!
        assertEquals("盒马鲜生", hmDraft.merchant)
        assertEquals("水果生鲜", hmDraft.categoryName)
        assertTrue(hmDraft.note.contains("挪威三文鱼切片 200g x1"))
        for (noise in listOf("盒马日日鲜", "小时达", "冷链配送", "免配送费", "预计")) {
            assertFalse("Hema note leaked $noise: ${hmDraft.note}", hmDraft.note.contains(noise))
        }
        assertEquals(listOf("盒马"), TagTextCodec.parse(hmDraft.tags))

        // 6. 山姆（同时验证 Stage 0 与 PAY_SUCCESS）
        val samsOrder = ScreenSnapshot(
            packageName = "cn.samsclub.app",
            className = "cn.samsclub.app.order.OrderDetailActivity",
            texts = listOf(
                "订单详情",
                "买家已付款",
                "山姆会员商店",
                "山姆极速达 · 半日达 · 次日达 · 会员专属 · 冷链配送",
                "Member's Mark 原味瑞士卷 16枚 x1",
                "实付款 ¥68.00",
                "订单号：SM202612020006",
                "逛逛更多",
                "推荐牛肉卷 ¥39.00"
            )
        )
        val smDraft = parser.parse(samsOrder, fullAliases, fullAccounts, fullCategories).draft!!
        assertEquals("山姆会员商店", smDraft.merchant)
        assertEquals("水果生鲜", smDraft.categoryName)
        assertTrue(smDraft.note.contains("Member's Mark 原味瑞士卷 16枚 x1"))
        for (noise in listOf("山姆极速达", "半日达", "次日达", "会员专属", "冷链配送")) {
            assertFalse("Sams note leaked $noise: ${smDraft.note}", smDraft.note.contains(noise))
        }
        assertEquals(listOf("山姆"), TagTextCodec.parse(smDraft.tags))

        val samsStage0 = parser.extractPendingCheckout(
            ScreenSnapshot(
                packageName = "cn.samsclub.app",
                className = "cn.samsclub.app.order.ConfirmOrderActivity",
                texts = listOf(
                    "确认订单",
                    "山姆会员商店",
                    "山姆极速达",
                    "Member's Mark 进口车厘子 2kg x1",
                    "配送费 ¥0.00",
                    "实付 ¥128.00",
                    "提交订单"
                )
            )
        )
        assertNotNull(samsStage0)
        assertFalse(samsStage0!!.isCashierStage)
        assertFalse(samsStage0.isTakeout)
        assertEquals("山姆会员商店", samsStage0.merchant)
        assertEquals("Member's Mark 进口车厘子 2kg x1", samsStage0.goodsSummary)

        val dewuPaySuccess = parser.parse(
            ScreenSnapshot(
                packageName = "com.shizhuang.duapp",
                className = "com.shizhuang.duapp.pay.PayActivity",
                texts = listOf("支付成功", "得物", "¥699.00", "查看订单")
            ),
            fullAliases,
            fullAccounts,
            fullCategories
        )
        assertEquals(ScreenPageKind.PAY_SUCCESS, dewuPaySuccess.pageKind)
        assertEquals(listOf("得物"), TagTextCodec.parse(dewuPaySuccess.draft!!.tags))
    }

    @Test
    fun supportsSpdbDualPackagesDouyinLiteIdlefishDianpingAndRemovesDeadPrefixFallback() {
        val watchedExact = ScreenBillParser.watchedExactPackages()
        val ecommerceOnly = ScreenBillParser.ecommerceOnlyPackages()

        // 浦发双包名 + 招行掌上生活精确包名与 isWatchedPackage 100% 一致
        for (bankPkg in listOf(
            "cn.com.spdb.mobilebank.per",
            "com.spdb.mobilebank.per",
            "com.cmbchina.ccd.pluto.cmbActivity",
            "com.icbc.elife"
        )) {
            assertTrue("Missing $bankPkg in watchedExactPackages", bankPkg in watchedExact)
            assertTrue("Expected isWatchedPackage=true for $bankPkg", ScreenBillParser.isWatchedPackage(bankPkg))
        }

        // 已清理失效前缀死代码：未知子包不再误命中 isWatchedPackage
        assertFalse(ScreenBillParser.isWatchedPackage("com.cmbchina.unknown.placeholder"))
        assertFalse(ScreenBillParser.isWatchedPackage("com.hsbc.unknown.placeholder"))

        // 抖音极速版 / 闲鱼 / 大众点评纳入精确白名单、电商集合与非结账窗口拦截规则
        val newApps = mapOf(
            "com.ss.android.ugc.aweme.lite" to (
                "com.ss.android.ugc.aweme.main.MainActivity" to "com.ss.android.ugc.aweme.commerce.order.OrderDetailActivity"
                ),
            "com.taobao.idlefish" to (
                "com.taobao.idlefish.maincontainer.activity.MainActivity" to "com.taobao.idlefish.order.OrderDetailActivity"
                ),
            "com.dianping.v1" to (
                "com.dianping.v1.NovaMainActivity" to "com.dianping.v1.order.OrderDetailActivity"
                )
        )
        for ((pkg, pair) in newApps) {
            val (blockedCls, safeCls) = pair
            assertTrue("Missing $pkg in watchedExactPackages", pkg in watchedExact)
            assertTrue("Expected isWatchedPackage=true for $pkg", ScreenBillParser.isWatchedPackage(pkg))
            assertTrue("Missing $pkg in ecommerceOnlyPackages", pkg in ecommerceOnly)
            assertTrue("Expected isEcommerceOrDeliveryPackage=true for $pkg", ScreenBillParser.isEcommerceOrDeliveryPackage(pkg))
            assertTrue("Expected blocked feed/home window for $pkg ($blockedCls)", ScreenBillParser.isBlockedChatOrFeedWindow(pkg, blockedCls))
            assertFalse("Expected safe order window for $pkg ($safeCls)", ScreenBillParser.isBlockedChatOrFeedWindow(pkg, safeCls))
        }

        // 抖音极速版订单详情正常解析并打「抖音」标签
        val douyinLiteOutcome = parser.parse(
            ScreenSnapshot(
                packageName = "com.ss.android.ugc.aweme.lite",
                className = "com.ss.android.ugc.aweme.commerce.order.OrderDetailActivity",
                texts = listOf(
                    "订单详情",
                    "买家已付款",
                    "良品铺子旗舰店 >",
                    "每日坚果礼盒 1kg x1",
                    "实付款 ¥59.90",
                    "订单编号 20261203009911",
                    "付款时间 2026-12-03 10:15:00"
                )
            )
        )
        assertEquals(ScreenPageKind.ORDER_DETAIL, douyinLiteOutcome.pageKind)
        assertEquals(MoneyAmount.parseToMicros("59.90"), douyinLiteOutcome.draft?.origAmountMicros)
        assertTrue(TagTextCodec.parse(douyinLiteOutcome.draft!!.tags).contains("抖音"))

        // 闲鱼订单详情正常解析并打「淘宝」标签
        val idlefishOutcome = parser.parse(
            ScreenSnapshot(
                packageName = "com.taobao.idlefish",
                className = "com.taobao.idlefish.order.OrderDetailActivity",
                texts = listOf(
                    "订单详情",
                    "买家已付款",
                    "数码二手工作室",
                    "索尼 WH-1000XM5 耳机 x1",
                    "实付款 ¥1280.00",
                    "订单编号 20261203009922",
                    "付款时间 2026-12-03 10:20:00"
                )
            )
        )
        assertEquals(ScreenPageKind.ORDER_DETAIL, idlefishOutcome.pageKind)
        assertEquals(MoneyAmount.parseToMicros("1280.00"), idlefishOutcome.draft?.origAmountMicros)
        assertTrue(TagTextCodec.parse(idlefishOutcome.draft!!.tags).contains("淘宝"))

        // 大众点评订单详情正常解析并打「美团」标签
        val dianpingOutcome = parser.parse(
            ScreenSnapshot(
                packageName = "com.dianping.v1",
                className = "com.dianping.v1.order.OrderDetailActivity",
                texts = listOf(
                    "订单详情",
                    "订单已完成",
                    "海底捞火锅(解放碑店) >",
                    "双人畅享套餐 x1",
                    "实付 ¥198.00",
                    "订单号 20261203009933",
                    "付款时间 2026-12-03 10:25:00"
                )
            )
        )
        assertEquals(ScreenPageKind.ORDER_DETAIL, dianpingOutcome.pageKind)
        assertEquals(MoneyAmount.parseToMicros("198.00"), dianpingOutcome.draft?.origAmountMicros)
        assertTrue(TagTextCodec.parse(dianpingOutcome.draft!!.tags).contains("美团"))
    }

    @Test
    fun supportsJdECardFullAndMixedPaymentsMiaosongStage0AndAccountRouting() = runTest {
        val (fullAliases, fullAccounts, fullCategories) = loadFullSeedCatalog()
        val eCardAccount = AccountEntity(
            id = 9101L,
            name = "京东E卡",
            groupType = "WALLET",
            currencyCode = "CNY",
            balanceMicros = 100_0000L,
            archived = false
        )
        val giftCardAccount = AccountEntity(
            id = 9102L,
            name = "礼品卡",
            groupType = "WALLET",
            currencyCode = "CNY",
            balanceMicros = 200_0000L,
            archived = false
        )
        val baitiaoAccount = AccountEntity(
            id = 9103L,
            name = "京东白条",
            groupType = "CREDIT",
            currencyCode = "CNY",
            balanceMicros = 0L,
            archived = false
        )
        val xjkAccount = AccountEntity(
            id = 9104L,
            name = "京东小金库",
            groupType = "WALLET",
            currencyCode = "CNY",
            balanceMicros = 500_0000L,
            archived = false
        )
        val giftCardAlias = AccountAliasEntity(
            id = 9201L,
            accountId = giftCardAccount.id,
            matchType = "KEYWORD",
            pattern = "礼品卡",
            priority = 90,
            enabled = true
        )

        // 1. 京东秒送下单页 Stage 0 选京东E卡全额抵扣（含凑单区「加入购物车」不误杀）
        val miaosongFullECardStage0 = ScreenSnapshot(
            packageName = "com.jingdong.app.mall",
            className = "com.jd.lib.settlement.SettlementActivity",
            texts = listOf(
                "京东秒送",
                "每味每客·麻辣烫（冒菜·两江名居店） >",
                "招牌麻辣烫单人套餐 x1",
                "商品总价 ¥17.40",
                "打包费 ¥1.00",
                "配送费 ¥2.00",
                "京东E卡 -¥17.40",
                "在线支付¥0",
                "0元下单",
                "可口可乐 330ml",
                "加入购物车"
            ),
            capturedAtMillis = 1_776_000_000_000L
        )
        val stage0Pending = parser.extractPendingCheckout(miaosongFullECardStage0)
        assertNotNull(stage0Pending)
        assertFalse(stage0Pending!!.isCashierStage)
        assertEquals(MoneyAmount.parseToMicros("17.40"), stage0Pending.origAmountMicros)
        assertEquals("京东E卡", stage0Pending.paymentMethodText)
        assertEquals("京东E卡", stage0Pending.accountHint)
        assertEquals(0L, stage0Pending.discountAmountMicros)
        assertTrue(stage0Pending.isTakeout)
        assertEquals("每味每客·麻辣烫（冒菜·两江名居店）", stage0Pending.merchant)

        // 兼容多种储值礼品卡写法（全角￥、抵扣、已选1张、分行、E卡支付、无货币符号负号）
        val eCardFormatVariants = listOf(
            listOf("京东秒送", "确认下单", "每味每客·麻辣烫 >", "京东E卡 -￥17.40", "在线支付¥0"),
            listOf("京东秒送", "使用E卡支付", "每味每客·麻辣烫 >", "京东E卡 抵扣¥17.40", "实付 ¥0.00"),
            listOf("京东秒送", "立即下单", "每味每客·麻辣烫 >", "京东E卡", "已选1张，抵扣¥17.40", "应付 ¥0"),
            listOf("京东秒送", "立即下单", "每味每客·麻辣烫 >", "E卡支付 ¥17.40", "在线支付¥0"),
            listOf("京东秒送", "立即下单", "每味每客·麻辣烫 >", "京东E卡 -17.40", "合计 ¥0.00")
        )
        for ((idx, lines) in eCardFormatVariants.withIndex()) {
            val variantPending = parser.extractPendingCheckout(
                ScreenSnapshot(
                    packageName = "com.jingdong.app.mall",
                    className = "com.jd.lib.settlement.SettlementActivity",
                    texts = lines
                )
            )
            assertNotNull("Expected Stage 0 for variant #$idx", variantPending)
            assertEquals("Amount mismatch for variant #$idx", MoneyAmount.parseToMicros("17.40"), variantPending!!.origAmountMicros)
            assertEquals("PaymentMethod mismatch for variant #$idx", "京东E卡", variantPending.paymentMethodText)
            assertEquals("Discount must be 0 for variant #$idx", 0L, variantPending.discountAmountMicros)
            assertTrue("Takeout expected for variant #$idx", variantPending.isTakeout)
        }

        // 忽略非实扣文案（可用余额/剩余余额/无可用/未选/0张可用/¥0）
        val nonDeductECardVariants = listOf(
            listOf("京东E卡 可用余额 ¥100.00"),
            listOf("京东E卡", "剩余余额 ¥82.60"),
            listOf("京东E卡 无可用"),
            listOf("京东E卡", "未选"),
            listOf("京东E卡 0张可用"),
            listOf("京东E卡 ¥0")
        )
        for ((idx, eCardLines) in nonDeductECardVariants.withIndex()) {
            val pendingNonDeduct = parser.extractPendingCheckout(
                ScreenSnapshot(
                    packageName = "com.jingdong.app.mall",
                    className = "com.jd.lib.settlement.SettlementActivity",
                    texts = listOf("京东外卖", "确认订单", "每味每客·麻辣烫 >") + eCardLines + listOf("在线支付¥0", "0元下单")
                )
            )
            assertNotNull("Expected Stage 0 shell for nonDeduct #$idx", pendingNonDeduct)
            assertEquals("Non-deduction E-card #$idx must not fabricate amount", 0L, pendingNonDeduct!!.origAmountMicros)
            assertEquals("Non-deduction E-card #$idx must not set paymentMethodText", "", pendingNonDeduct.paymentMethodText)
        }

        // 2. 京东混合支付保护：实付 ¥7.40 + 京东E卡 -¥10.00 -> 保持现金实付 7.40，且绝不把 E卡算成已优惠
        val mixedPaymentStage0 = ScreenSnapshot(
            packageName = "com.jingdong.app.mall",
            className = "com.jd.lib.settlement.SettlementActivity",
            texts = listOf(
                "京东秒送",
                "确认订单",
                "每味每客·麻辣烫（冒菜·两江名居店） >",
                "招牌麻辣烫单人套餐 x1",
                "商品总价 ¥17.40",
                "京东E卡 -¥10.00",
                "实付 ¥7.40",
                "立即下单"
            )
        )
        val mixedPending = parser.extractPendingCheckout(mixedPaymentStage0)
        assertNotNull(mixedPending)
        assertEquals(MoneyAmount.parseToMicros("7.40"), mixedPending!!.origAmountMicros)
        assertEquals(0L, mixedPending.discountAmountMicros)
        assertEquals("", mixedPending.paymentMethodText)

        // 混合支付订单详情同样保持现金实付 7.40
        val mixedOrderDetail = ScreenSnapshot(
            packageName = "com.jingdong.app.mall",
            className = "com.jd.lib.ordercenter.detail.OrderDetailActivity",
            texts = listOf(
                "订单详情",
                "已完成",
                "京东秒送",
                "每味每客·麻辣烫（冒菜·两江名居店） >",
                "招牌麻辣烫单人套餐 x1",
                "商品总价 ¥17.40",
                "京东E卡 -¥10.00",
                "实付款 ¥7.40",
                "订单编号：20261206000011"
            )
        )
        val mixedOrderOutcome = parser.parse(mixedOrderDetail, fullAliases, fullAccounts + eCardAccount, fullCategories)
        assertEquals(ScreenPageKind.ORDER_DETAIL, mixedOrderOutcome.pageKind)
        assertEquals(MoneyAmount.parseToMicros("7.40"), mixedOrderOutcome.draft!!.origAmountMicros)

        // 3. 京东订单详情页全额 E卡支付（实付款 ¥0.00 + 礼品卡和领货码 -¥17.40 -> 17.40 / 京东E卡 / 外卖 / 京东标签）
        val jdOrderDetailFullECard = ScreenSnapshot(
            packageName = "com.jingdong.app.mall",
            className = "com.jd.lib.ordercenter.detail.OrderDetailActivity",
            texts = listOf(
                "订单详情",
                "已完成",
                "京东秒送",
                "每味每客·麻辣烫（冒菜·两江名居店） >",
                "招牌麻辣烫单人套餐 x1",
                "商品总价 ¥22.40",
                "店铺优惠 -¥5.00",
                "礼品卡和领货码 -¥17.40",
                "实付款 ¥0.00",
                "支付方式：在线支付",
                "订单编号：20261206000022",
                "下单时间：2026-12-06 12:30:00"
            )
        )
        val orderDetailOutcome = parser.parse(
            jdOrderDetailFullECard,
            fullAliases,
            fullAccounts + eCardAccount,
            fullCategories
        )
        assertEquals(ScreenPageKind.ORDER_DETAIL, orderDetailOutcome.pageKind)
        val orderDraft = orderDetailOutcome.draft
        assertNotNull(orderDraft)
        assertEquals(MoneyAmount.parseToMicros("17.40"), orderDraft!!.origAmountMicros)
        assertEquals("每味每客·麻辣烫（冒菜·两江名居店）", orderDraft.merchant)
        assertEquals("外卖", orderDraft.categoryName)
        assertEquals("京东E卡", orderDraft.accountHint)
        assertEquals(eCardAccount.id, orderDraft.accountId)
        assertTrue(orderDraft.note.contains("京东E卡"))
        assertFalse(orderDraft.note.contains("礼品卡和领货码"))
        assertTrue(TagTextCodec.parse(orderDraft.tags).contains("京东"))

        // 仅存在自建「礼品卡」账户/别名时也能正确路由
        val giftCardRoutedOutcome = parser.parse(
            jdOrderDetailFullECard,
            fullAliases + giftCardAlias,
            fullAccounts + giftCardAccount,
            fullCategories
        )
        assertEquals(giftCardAccount.id, giftCardRoutedOutcome.draft!!.accountId)

        // 京东白条 / 京东小金库 / 京东礼品卡付款方式识别与路由
        val baitiaoOrder = ScreenSnapshot(
            packageName = "com.jingdong.app.mall",
            className = "com.jd.lib.ordercenter.detail.OrderDetailActivity",
            texts = listOf(
                "订单详情",
                "已完成",
                "京东自营旗舰店 >",
                "绿联数据线 x1",
                "实付款 ¥29.90",
                "支付方式：京东白条",
                "订单号：20261206000033"
            )
        )
        val baitiaoDraft = parser.parse(baitiaoOrder, fullAliases, fullAccounts + baitiaoAccount, fullCategories).draft!!
        assertEquals("京东白条", baitiaoDraft.accountHint)
        assertEquals(baitiaoAccount.id, baitiaoDraft.accountId)

        val xjkPaySuccess = ScreenSnapshot(
            packageName = "com.jingdong.app.mall",
            className = "com.jd.lib.pay.PaySuccessActivity",
            texts = listOf("支付成功", "京东小金库", "¥68.00", "查看订单")
        )
        val xjkDraft = parser.parse(xjkPaySuccess, fullAliases, fullAccounts + xjkAccount, fullCategories).draft!!
        assertEquals("京东小金库", xjkDraft.accountHint)
        assertEquals(xjkAccount.id, xjkDraft.accountId)

        // 防误放行：普通商品详情页（含立即购买+加入购物车）与购物车管理页仍严格拦截
        val normalProductDetail = ScreenSnapshot(
            packageName = "com.jingdong.app.mall",
            className = "com.jd.lib.productdetail.SomeContainerActivity",
            texts = listOf("每味每客麻辣烫自热锅", "配送费 ¥0", "立即下单", "加入购物车", "立即购买")
        )
        assertNull(parser.extractPendingCheckout(normalProductDetail))

        val normalCartPage = ScreenSnapshot(
            packageName = "com.jingdong.app.mall",
            className = "com.jd.lib.cart.SomeContainerActivity",
            texts = listOf("购物车", "全选", "管理", "合计 ¥17.40", "去结算", "立即下单")
        )
        assertNull(parser.extractPendingCheckout(normalCartPage))

        // log.txt 第 6-50 行真实京东支付方式选择弹窗（含「先享后付0元下单，体验满意再付」与「京东白条」）绝不误触发 Stage 0
        val realJdPaymentPicker = ScreenSnapshot(
            packageName = "com.jingdong.app.mall",
            className = "android.widget.FrameLayout",
            texts = listOf(
                "京东支付",
                "已选中浦发银行信用卡(1 2 7 7)",
                "浦发银行信用卡(1277)",
                "1880银行卡积分抵0.94元",
                "其他付款方式",
                "先享后付0元下单，体验满意再付立减￥0.5",
                "先享后付",
                "0元下单，体验满意再付",
                "立减￥0.5",
                "微信支付",
                "京东白条",
                "￥5.77 x 3期含服务费¥0.07/期服务费5折+减0.3元"
            )
        )
        assertNull(parser.extractPendingCheckout(realJdPaymentPicker))
        assertEquals(ScreenPageKind.UNKNOWN, parser.parse(realJdPaymentPicker, fullAliases, fullAccounts, fullCategories).pageKind)
    }

    @Test
    fun truncatesJdCashierUserContentCompleteFeedWithoutTitleAndBlocksWeChatBrandServiceTimeline() = runTest {
        val (fullAliases, fullAccounts, fullCategories) = loadFullSeedCatalog()
        val eCardAccount = AccountEntity(
            id = 9105L,
            name = "京东E卡",
            groupType = "WALLET",
            currencyCode = "CNY",
            balanceMicros = 100_0000L,
            archived = false
        )

        // 1. 真实 log.txt 第 84-128 行京东 CashierUserContentCompleteActivity 完整报文（无猜你喜欢标题，底部直接接推荐商品与加入购物车按钮）
        val realJdCashierComplete = ScreenSnapshot(
            packageName = "com.jingdong.app.mall",
            className = "com.jingdong.app.mall.bundle.cashierfinish.view.CashierUserContentCompleteActivity",
            texts = listOf(
                "支付成功",
                "在线支付¥0",
                "查看订单",
                "点击领百元券",
                "本单奖励",
                "分享得外卖券",
                "立即分享",
                "自己得",
                "21",
                "元",
                "限送好友",
                "21",
                "元",
                "￥",
                "3",
                "满3.01减",
                "品类专属券",
                "立即领取",
                "￥",
                "3",
                "满3.1减",
                "品类专属券",
                "立即领取",
                "德雷克金凯德旗下JE03智能防盗门智能门一体门人脸识别入户门一价全包 人民币4853.02 补贴到手价 已售100+",
                "\u200B\u200B 德\u200B雷\u200B克\u200B金\u200B凯\u200B德\u200B旗\u200B下\u200BJ\u200BE\u200B0\u200B3\u200B智\u200B能\u200B防\u200B盗\u200B门",
                "德雷克金凯德旗下JE03智能防盗门智能门一体门人脸识别入户门一价全包",
                "近期浏览过千",
                "人民币4853.02 补贴到手价 已售100+",
                "¥4853.02",
                "补贴到手价",
                "加入购物车按钮",
                "不感兴趣",
                "珀莱雅红宝石抗皱紧致水乳套装 人民币367.52 到手价 已售100万+",
                "珀莱雅红宝石抗皱紧致水乳套装",
                "超341万人在店内买过",
                "人民币367.52 到手价 已售100万+",
                "¥367.52",
                "到手价",
                "加入购物车按钮",
                "不感兴趣",
                "【京东自营】戴尔内存 人民币16831.47 到手价 已售3000+",
                "不感兴趣",
                "Apple/苹果 MacBook Air/Pro 2020/21/22/23/24款 二手苹果笔记本电脑 MacBook Pro 24年 16英寸 纳米纹理 人民币13069 已售1万+",
                "不感兴趣"
            ),
            capturedAtMillis = 1_776_000_010_000L
        )
        val completionSignal = parser.detectCheckoutCompletionSignal(realJdCashierComplete)
        assertNotNull("Expected PAY_SUCCESS completion signal for JD CashierUserContentCompleteActivity", completionSignal)
        assertEquals(ScreenPageKind.PAY_SUCCESS, completionSignal!!.pageKind)
        assertTrue(completionSignal.isStrongPaidSignal)
        assertNull(completionSignal.confirmedAmountMicros)
        assertEquals("", completionSignal.merchantHint)
        assertEquals("", completionSignal.goodsHint)
        assertFalse(completionSignal.isTakeout)

        // 无前置 Stage 0 时单独调用 parse()，绝不误抓 ¥4853.02 / ¥367.52 / ¥16831.47 / ¥13069 或券面额 ¥21 / ¥3
        val standaloneOutcome = parser.parse(realJdCashierComplete, fullAliases, fullAccounts + eCardAccount, fullCategories)
        assertNull("Standalone parse on ¥0 JD finish page must not create a false draft", standaloneOutcome.draft)
        assertFalse(standaloneOutcome.shouldFallbackToLlm)

        // log.txt 第 202-248 行带尾部「返回 / 回首页」的二次抓取同样准确命中强信号且不误抓
        val realJdCashierCompleteWithFooter = realJdCashierComplete.copy(
            texts = realJdCashierComplete.texts + listOf("返回", "回首页")
        )
        val footerSignal = parser.detectCheckoutCompletionSignal(realJdCashierCompleteWithFooter)
        assertNotNull(footerSignal)
        assertEquals(ScreenPageKind.PAY_SUCCESS, footerSignal!!.pageKind)
        assertTrue(footerSignal.isStrongPaidSignal)
        assertNull(footerSignal.confirmedAmountMicros)
        assertNull(parser.parse(realJdCashierCompleteWithFooter, fullAliases, fullAccounts, fullCategories).draft)

        // 无「点击领百元券 / 本单奖励」时，仅凭底部商品推荐卡特征（近期浏览过 / ¥4853.02 / 加入购物车按钮 / 不感兴趣）同样安全回溯截断
        val directProductFeedFinish = ScreenSnapshot(
            packageName = "com.jingdong.app.mall",
            className = "com.jingdong.app.mall.bundle.cashierfinish.view.CashierUserContentCompleteActivity",
            texts = listOf(
                "支付成功",
                "在线支付¥0",
                "查看订单",
                "德雷克金凯德旗下JE03智能防盗门智能门一体门人脸识别入户门一价全包",
                "近期浏览过千",
                "¥4853.02",
                "补贴到手价",
                "加入购物车按钮",
                "不感兴趣"
            )
        )
        val directFeedSignal = parser.detectCheckoutCompletionSignal(directProductFeedFinish)
        assertNotNull(directFeedSignal)
        assertEquals(ScreenPageKind.PAY_SUCCESS, directFeedSignal!!.pageKind)
        assertNull(directFeedSignal.confirmedAmountMicros)
        assertNull(parser.parse(directProductFeedFinish, fullAliases, fullAccounts, fullCategories).draft)

        // 端到端合成：Stage 0 京东秒送 E卡全额支付 + CashierUserContentCompleteActivity 强完成信号 -> 17.40 外卖账单
        val stage0Pending = parser.extractPendingCheckout(
            ScreenSnapshot(
                packageName = "com.jingdong.app.mall",
                className = "com.jd.lib.settlement.SettlementActivity",
                texts = listOf(
                    "京东秒送",
                    "每味每客·麻辣烫（冒菜·两江名居店） >",
                    "招牌麻辣烫单人套餐 x1",
                    "京东E卡 -¥17.40",
                    "在线支付¥0",
                    "0元下单"
                ),
                capturedAtMillis = 1_776_000_000_000L
            )
        )!!
        val confirmedOutcome = parser.buildCheckoutConfirmedOutcome(
            snapshot = realJdCashierComplete,
            pending = stage0Pending,
            signal = completionSignal,
            aliases = fullAliases,
            accounts = fullAccounts + eCardAccount,
            categories = fullCategories
        )
        assertNotNull(confirmedOutcome)
        val confirmedDraft = confirmedOutcome!!.draft!!
        assertEquals(MoneyAmount.parseToMicros("17.40"), confirmedDraft.origAmountMicros)
        assertEquals("每味每客·麻辣烫（冒菜·两江名居店）", confirmedDraft.merchant)
        assertEquals("外卖", confirmedDraft.categoryName)
        assertEquals(eCardAccount.id, confirmedDraft.accountId)
        assertEquals("京东E卡", confirmedDraft.accountHint)
        assertTrue(confirmedDraft.note.contains("京东E卡"))
        assertFalse(confirmedDraft.note.contains("已优惠"))
        assertTrue(TagTextCodec.parse(confirmedDraft.tags).contains("京东"))

        // 严守防误触：普通商品详情页顶部无已付锚点，绝不被误截断而绕过 ECOMMERCE_HARD_BLOCKERS
        val nonPaidJdProductPage = ScreenSnapshot(
            packageName = "com.jingdong.app.mall",
            className = "com.jd.lib.misc.SomeBrowseActivity",
            texts = listOf(
                "德雷克金凯德旗下JE03智能防盗门智能门一体门人脸识别入户门一价全包",
                "近期浏览过千",
                "¥4853.02",
                "补贴到手价",
                "已售100+",
                "加入购物车按钮",
                "立即购买",
                "不感兴趣"
            )
        )
        assertEquals(ScreenPageKind.UNKNOWN, parser.parse(nonPaidJdProductPage, fullAliases, fullAccounts, fullCategories).pageKind)
        assertNull(parser.detectCheckoutCompletionSignal(nonPaidJdProductPage))

        // 2. 真实 log.txt 第 136-153 行微信 BrandServiceTimelineUI 服务号消息流窗口屏蔽验证
        val brandServiceTimeline = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.ui.brandservice.BrandServiceTimelineUI",
            texts = listOf(
                "返回",
                "服务号",
                "搜索",
                "菜单",
                "1 条通知",
                "1 分钟前",
                "支付金额：",
                "￥17.40",
                "京东购物: 支付成功提醒",
                "全部通知",
                "NK影音问",
                "6小时前",
                "【音乐乌托邦】不错的音乐PT站开放注册",
                "【烧包PT】烧包pt站开放注册中",
                "余下1篇",
                "京东购物",
                "昨天",
                "家庭健康饮食这件事，京东帮你一步到位！"
            ),
            capturedAtMillis = 1_776_000_020_000L
        )
        assertTrue(
            ScreenBillParser.isBlockedChatOrFeedWindow(
                brandServiceTimeline.packageName,
                brandServiceTimeline.className
            )
        )
        assertNull(parser.extractPendingCheckout(brandServiceTimeline))
        assertNull(parser.detectCheckoutCompletionSignal(brandServiceTimeline))
        val brandServiceOutcome = parser.parse(brandServiceTimeline, fullAliases, fullAccounts, fullCategories)
        assertEquals(ScreenPageKind.UNKNOWN, brandServiceOutcome.pageKind)
        assertNull(brandServiceOutcome.draft)
        assertEquals("聊天或服务号对话框不触发", brandServiceOutcome.ignoredReason)
    }

    @Test
    fun marksPostFulfillmentAndStaleOrdersForReviewWhileKeepingFreshOrdersAndOrderDetailsIntact() = runTest {
        val capturedAtMillis = LocalDateTime.of(2026, 12, 8, 12, 5, 0)
            .atZone(testZone)
            .toInstant()
            .toEpochMilli()

        // 1. 卖家已发货 / 待收货 / 已签收 / 已完成 / 确认收货：照常产出 ORDER_DETAIL + draft，且 isPostFulfillmentReview == true
        val reviewStatuses = listOf("卖家已发货", "待收货", "已签收", "已完成")
        for (status in reviewStatuses) {
            val snapshot = ScreenSnapshot(
                packageName = "com.taobao.taobao",
                className = "com.taobao.order.detail.OrderDetailActivity",
                texts = listOf(
                    "订单详情",
                    status,
                    "优衣库官方旗舰店 >",
                    "男装 法兰绒格子衬衫 长袖 x1",
                    "实付款 ¥129.00",
                    "订单编号：394857102938475601"
                ),
                capturedAtMillis = capturedAtMillis
            )
            val outcome = parser.parse(snapshot, aliases, accounts, categories)
            assertEquals("status=$status should stay ORDER_DETAIL", ScreenPageKind.ORDER_DETAIL, outcome.pageKind)
            assertNotNull("status=$status should produce draft", outcome.draft)
            assertFalse(outcome.hasExplicitTimestamp)
            assertTrue("status=$status should mark isPostFulfillmentReview", outcome.isPostFulfillmentReview)
        }

        val confirmReceiptOrder = ScreenSnapshot(
            packageName = "com.xunmeng.pinduoduo",
            className = "com.xunmeng.pinduoduo.order.OrderDetailActivity",
            texts = listOf(
                "订单详情",
                "买家已付款",
                "南极人家纺旗舰店 >",
                "纯棉四件套 x1",
                "实付 ¥99.00",
                "订单编号：241123-123456789012345",
                "确认收货"
            ),
            capturedAtMillis = capturedAtMillis
        )
        val confirmReceiptOutcome = parser.parse(confirmReceiptOrder, aliases, accounts, categories)
        assertEquals(ScreenPageKind.ORDER_DETAIL, confirmReceiptOutcome.pageKind)
        assertNotNull(confirmReceiptOutcome.draft)
        assertTrue(confirmReceiptOutcome.isPostFulfillmentReview)

        // 2. 仅「买家已付款」但显式付款时间早于 15 分钟前 -> hasExplicitTimestamp == true && isPostFulfillmentReview == true
        val staleOrder = ScreenSnapshot(
            packageName = "com.xunmeng.pinduoduo",
            className = "com.xunmeng.pinduoduo.order.OrderDetailActivity",
            texts = listOf(
                "订单详情",
                "买家已付款",
                "南极人家纺旗舰店 >",
                "纯棉四件套 x1",
                "实付款 ¥99.00",
                "订单编号：241123-123456789012346",
                "付款时间：2026-12-08 11:45:00"
            ),
            capturedAtMillis = capturedAtMillis
        )
        val staleOutcome = parser.parse(staleOrder, aliases, accounts, categories)
        assertEquals(ScreenPageKind.ORDER_DETAIL, staleOutcome.pageKind)
        assertNotNull(staleOutcome.draft)
        assertTrue(staleOutcome.hasExplicitTimestamp)
        assertTrue(staleOutcome.isPostFulfillmentReview)

        // 3. 刚下单新单（无显式时间「买家已付款」或 5 分钟内「等待商家接单」）-> isPostFulfillmentReview == false
        val freshTimelessOrder = ScreenSnapshot(
            packageName = "com.xunmeng.pinduoduo",
            className = "com.xunmeng.pinduoduo.order.OrderDetailActivity",
            texts = listOf(
                "订单详情",
                "买家已付款",
                "南极人家纺旗舰店 >",
                "纯棉四件套 x1",
                "实付款 ¥99.00",
                "订单编号：241123-123456789012347"
            ),
            capturedAtMillis = capturedAtMillis
        )
        val freshTimelessOutcome = parser.parse(freshTimelessOrder, aliases, accounts, categories)
        assertEquals(ScreenPageKind.ORDER_DETAIL, freshTimelessOutcome.pageKind)
        assertNotNull(freshTimelessOutcome.draft)
        assertFalse(freshTimelessOutcome.hasExplicitTimestamp)
        assertFalse(freshTimelessOutcome.isPostFulfillmentReview)

        val freshTakeoutOrder = ScreenSnapshot(
            packageName = "com.sankuai.meituan.takeoutnew",
            className = "com.sankuai.waimai.bussiness.order.detail.WMOrderDetailActivity",
            texts = listOf(
                "订单详情",
                "等待商家接单",
                "蜜雪冰城(观音桥店) >",
                "冰鲜柠檬水 x1",
                "实付 ¥4.00",
                "订单号码 10293847561029385",
                "下单时间：2026-12-08 12:01:00"
            ),
            capturedAtMillis = capturedAtMillis
        )
        val freshTakeoutOutcome = parser.parse(freshTakeoutOrder, aliases, accounts, categories)
        assertEquals(ScreenPageKind.ORDER_DETAIL, freshTakeoutOutcome.pageKind)
        assertNotNull(freshTakeoutOutcome.draft)
        assertTrue(freshTakeoutOutcome.hasExplicitTimestamp)
        assertFalse(freshTakeoutOutcome.isPostFulfillmentReview)

        // 4. 非 ORDER_DETAIL（支付成功页/微信账单详情）不触发 isPostFulfillmentReview
        val alipayPaySuccess = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "com.alipay.android.msp.ui.views.MspContainerActivity",
            texts = listOf("交易成功", "星巴克", "¥32.00", "完成"),
            capturedAtMillis = capturedAtMillis
        )
        val paySuccessOutcome = parser.parse(alipayPaySuccess, aliases, accounts, categories)
        assertEquals(ScreenPageKind.PAY_SUCCESS, paySuccessOutcome.pageKind)
        assertFalse(paySuccessOutcome.isPostFulfillmentReview)
    }

    @Test
    fun blocksSingleCardOrderListByTabsOrSearchHeaderWithoutBlockingRealOrderDetail() = runTest {
        // 1. 单卡片「待收货」订单列表页（不含「全部订单/我的订单」与「待付款」，仅 4 个列表 Tab + 1 张卡片）
        val singleCardTabList = ScreenSnapshot(
            packageName = "com.taobao.taobao",
            className = "com.taobao.order.list.OrderListActivity",
            texts = listOf(
                "全部",
                "待发货",
                "待收货(1)",
                "待评价 2",
                "退款/售后",
                "优衣库官方旗舰店 >",
                "卖家已发货",
                "男装 法兰绒格子衬衫 长袖 x1",
                "实付款 ¥129.00",
                "订单编号：394857102938475601",
                "查看物流",
                "确认收货"
            )
        )
        val tabListOutcome = parser.parse(singleCardTabList, aliases, accounts, categories)
        assertEquals(ScreenPageKind.UNKNOWN, tabListOutcome.pageKind)
        assertNull(tabListOutcome.draft)
        assertEquals("订单列表页不触发", tabListOutcome.ignoredReason)
        assertNull(parser.detectCheckoutCompletionSignal(singleCardTabList))

        // 2. 单卡片订单列表页命中「搜索我的订单」列表页头
        val singleCardSearchList = ScreenSnapshot(
            packageName = "com.xunmeng.pinduoduo",
            className = "com.xunmeng.pinduoduo.order.OrderListActivity",
            texts = listOf(
                "搜索我的订单",
                "南极人家纺旗舰店 >",
                "待收货",
                "纯棉四件套 x1",
                "实付 ¥99.00",
                "订单号：241123-123456789012348"
            )
        )
        val searchListOutcome = parser.parse(singleCardSearchList, aliases, accounts, categories)
        assertEquals(ScreenPageKind.UNKNOWN, searchListOutcome.pageKind)
        assertNull(searchListOutcome.draft)
        assertEquals("订单列表页不触发", searchListOutcome.ignoredReason)
        assertNull(parser.detectCheckoutCompletionSignal(singleCardSearchList))

        // 3. 对照：正常单张订单详情页（状态为「待收货」，底部有「申请售后」）不误杀
        val normalDetail = ScreenSnapshot(
            packageName = "com.taobao.taobao",
            className = "com.taobao.order.detail.OrderDetailActivity",
            texts = listOf(
                "订单详情",
                "待收货",
                "优衣库官方旗舰店 >",
                "男装 法兰绒格子衬衫 长袖 x1",
                "实付款 ¥129.00",
                "订单编号：394857102938475601",
                "申请售后",
                "查看物流",
                "确认收货"
            )
        )
        val detailOutcome = parser.parse(normalDetail, aliases, accounts, categories)
        assertEquals(ScreenPageKind.ORDER_DETAIL, detailOutcome.pageKind)
        assertNotNull(detailOutcome.draft)
        assertTrue(detailOutcome.isPostFulfillmentReview)
    }

    @Test
    fun parsesAlipayPasswordRedPacketDetailScreenshotWithMixedVisibilityAndThankYouDistractors() = runTest {
        val (fullAliases, fullAccounts, fullCategories) = loadFullSeedCatalog()
        val capturedAtMillis = LocalDateTime.of(2026, 12, 19, 19, 31, 10)
            .atZone(testZone)
            .toInstant()
            .toEpochMilli()
        val expectedClaimMillis = LocalDateTime.of(2026, 12, 19, 19, 30, 57)
            .atZone(testZone)
            .toInstant()
            .toEpochMilli()

        // 完整复现支付宝口令红包详情页：原生小程序胶囊可见(isVisibleToUser=true)，WebView 正文不可见(isVisibleToUser=false)，
        // 主金额 30.00 + 元 分行，下方含红包答谢 0.01/0.07/0.04 元、发红包、24小时未领自动到账免责与 今天 19:30:57 领取记录
        val screenshotNodes = listOf(
            ScreenTextNode("下拉查看封面", topPx = 40, heightPx = 36, isVisibleToUser = true),
            ScreenTextNode("小程序菜单", topPx = 40, heightPx = 36, isContentDesc = true, isVisibleToUser = true),
            ScreenTextNode("关闭小程序", topPx = 40, heightPx = 36, isContentDesc = true, isVisibleToUser = true),
            ScreenTextNode("···", topPx = 40, heightPx = 36, isVisibleToUser = true),
            ScreenTextNode("19:31", topPx = 10, heightPx = 28, isVisibleToUser = false),
            ScreenTextNode("锅王胡师傅发的红包", topPx = 280, heightPx = 48, isVisibleToUser = false),
            ScreenTextNode("恭喜发财，大吉大利", topPx = 340, heightPx = 36, isVisibleToUser = false),
            ScreenTextNode("30.00", topPx = 440, heightPx = 110, isVisibleToUser = false),
            ScreenTextNode("元", topPx = 480, heightPx = 44, isVisibleToUser = false),
            ScreenTextNode("领取成功，已存入余额", topPx = 570, heightPx = 40, isVisibleToUser = false),
            ScreenTextNode("红包答谢", topPx = 700, heightPx = 40, isVisibleToUser = false),
            ScreenTextNode("0.01元", topPx = 760, heightPx = 44, isVisibleToUser = false),
            ScreenTextNode("0.07元", topPx = 760, heightPx = 44, isVisibleToUser = false),
            ScreenTextNode("0.04元", topPx = 760, heightPx = 44, isVisibleToUser = false),
            ScreenTextNode("发红包", topPx = 830, heightPx = 48, isVisibleToUser = false),
            ScreenTextNode("答谢红包若24小时内未被领，将自动到账收方账户余额", topPx = 900, heightPx = 32, isVisibleToUser = false),
            ScreenTextNode("已领取2/2个，共42.00元", topPx = 1020, heightPx = 36, isVisibleToUser = false),
            ScreenTextNode("张三", topPx = 1080, heightPx = 40, isVisibleToUser = false),
            ScreenTextNode("今天 19:30:10", topPx = 1125, heightPx = 32, isVisibleToUser = false),
            ScreenTextNode("12.00元", topPx = 1090, heightPx = 42, isVisibleToUser = false),
            ScreenTextNode("我", topPx = 1180, heightPx = 40, isVisibleToUser = false),
            ScreenTextNode("今天 19:30:57", topPx = 1228, heightPx = 32, isVisibleToUser = false),
            ScreenTextNode("30.00元", topPx = 1190, heightPx = 42, isVisibleToUser = false),
            ScreenTextNode("查看红包记录", topPx = 1800, heightPx = 40, isVisibleToUser = false)
        )
        val screenshot = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "com.alipay.mobile.nebulax.integration.mpaas.activity.NebulaActivity",
            texts = screenshotNodes.map { it.text },
            capturedAtMillis = capturedAtMillis,
            nodes = screenshotNodes,
            screenHeightPx = 2400
        )

        val outcome = parser.parse(screenshot, fullAliases, fullAccounts, fullCategories)
        assertEquals(ScreenPageKind.BILL_DETAIL, outcome.pageKind)
        assertFalse(outcome.shouldFallbackToLlm)
        assertEquals("", outcome.ignoredReason)
        assertTrue(parser.shouldRecordDiagnosticLog(screenshot))

        val draft = outcome.draft
        assertNotNull(draft)
        assertEquals(TransactionType.INCOME, draft!!.type)
        assertEquals(MoneyAmount.parseToMicros("30.00"), draft.origAmountMicros)
        assertEquals("CNY", draft.origCurrency)
        assertEquals("锅王胡师傅", draft.merchant)
        assertEquals("收到红包", draft.categoryName)
        assertEquals("", draft.note)
        assertEquals("支付宝", fullAccounts.first { it.id == draft.accountId }.name)
        assertEquals(expectedClaimMillis, draft.timestamp)
    }

    @Test
    fun parsesAlipayRedPacketInlineAndCharSplitAmountsAndRoutesBalanceVsYuebao() = runTest {
        val (_, fullAccounts, fullCategories) = loadFullSeedCatalog()
        val capturedAtMillis = LocalDateTime.of(2026, 12, 19, 19, 35, 0)
            .atZone(testZone)
            .toInstant()
            .toEpochMilli()
        val expectedClaimMillis = LocalDateTime.of(2026, 12, 19, 19, 30, 57)
            .atZone(testZone)
            .toInstant()
            .toEpochMilli()

        val alipayBalanceAcc = AccountEntity(
            id = 9301L,
            name = "支付宝余额",
            groupType = "WALLET",
            currencyCode = "CNY",
            balanceMicros = 0L,
            archived = false
        )
        val yuebaoAcc = AccountEntity(
            id = 9302L,
            name = "余额宝",
            groupType = "WALLET",
            currencyCode = "CNY",
            balanceMicros = 0L,
            archived = false
        )
        val customAccounts = fullAccounts + listOf(alipayBalanceAcc, yuebaoAcc)
        val customAliases = listOf(
            AccountAliasEntity(id = 9401L, accountId = alipayBalanceAcc.id, matchType = "KEYWORD", pattern = "支付宝余额", priority = 95, enabled = true),
            AccountAliasEntity(id = 9402L, accountId = yuebaoAcc.id, matchType = "KEYWORD", pattern = "余额宝", priority = 95, enabled = true)
        )

        // 1. 单行金额 30.00元 + 口令红包标题 + 手气最佳间隔领取时间 + 已存入支付宝余额路由（即便页尾提及余额宝也不串台）
        val inlineBalanceSnapshot = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "com.alipay.mobile.nebulacore.ui.H5Activity",
            texts = listOf(
                "锅王胡师傅的口令红包",
                "30.00元",
                "已存入支付宝余额",
                "转入余额宝赚收益",
                "我",
                "30.00",
                "手气最佳",
                "今天 19:30:57",
                "查看红包记录"
            ),
            capturedAtMillis = capturedAtMillis
        )
        val inlineOutcome = parser.parse(inlineBalanceSnapshot, customAliases, customAccounts, fullCategories)
        assertEquals(ScreenPageKind.BILL_DETAIL, inlineOutcome.pageKind)
        val inlineDraft = inlineOutcome.draft!!
        assertEquals(TransactionType.INCOME, inlineDraft.type)
        assertEquals(MoneyAmount.parseToMicros("30.00"), inlineDraft.origAmountMicros)
        assertEquals("锅王胡师傅", inlineDraft.merchant)
        assertEquals("收到红包", inlineDraft.categoryName)
        assertEquals("", inlineDraft.note)
        assertEquals(alipayBalanceAcc.id, inlineDraft.accountId)
        assertEquals(expectedClaimMillis, inlineDraft.timestamp)

        // 2. 已存入余额宝路由（含无别名最长账户名匹配验证）+ 分类保持「收到红包」不被余额宝理财规则劫持
        val yuebaoSnapshot = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "com.alipay.mobile.nebulacore.ui.H5Activity",
            texts = listOf(
                "锅王胡师傅发的口令红包",
                "30.00元",
                "领取成功，已存入余额宝",
                "我 今天 19:30:57 30.00元",
                "查看红包记录"
            ),
            capturedAtMillis = capturedAtMillis
        )
        val yuebaoOutcome = parser.parse(yuebaoSnapshot, emptyList(), customAccounts, fullCategories)
        assertEquals(ScreenPageKind.BILL_DETAIL, yuebaoOutcome.pageKind)
        val yuebaoDraft = yuebaoOutcome.draft!!
        assertEquals(TransactionType.INCOME, yuebaoDraft.type)
        assertEquals(MoneyAmount.parseToMicros("30.00"), yuebaoDraft.origAmountMicros)
        assertEquals("锅王胡师傅", yuebaoDraft.merchant)
        assertEquals("收到红包", yuebaoDraft.categoryName)
        assertEquals("", yuebaoDraft.note)
        assertEquals(yuebaoAcc.id, yuebaoDraft.accountId)
        assertEquals(expectedClaimMillis, yuebaoDraft.timestamp)

        // 无别名时「已转入余额 / 已入账余额」路由到「支付宝余额」而非更短的「支付宝」
        for (depositVariant in listOf("已存入余额", "已转入余额", "已入账余额")) {
            val variantSnapshot = ScreenSnapshot(
                packageName = "com.eg.android.AlipayGphone",
                className = "",
                texts = listOf("锅王胡师傅发的红包", "18.50元", depositVariant),
                capturedAtMillis = capturedAtMillis
            )
            val variantOutcome = parser.parse(variantSnapshot, emptyList(), customAccounts, fullCategories)
            assertEquals("Failed for depositVariant=$depositVariant", ScreenPageKind.BILL_DETAIL, variantOutcome.pageKind)
            assertEquals("Wrong amount for $depositVariant", MoneyAmount.parseToMicros("18.50"), variantOutcome.draft!!.origAmountMicros)
            assertEquals("Wrong account for $depositVariant", alipayBalanceAcc.id, variantOutcome.draft!!.accountId)
        }

        // 3. 逐字符拆分数字节点（含连续相同数字 30.00 / 8.88 / 100.00，不因去重折叠丢失位数）
        val charSplitCases = listOf(
            listOf("3", "0", ".", "0", "0", "元") to "30.00",
            listOf("3", "0", ".", "0", "0") to "30.00",
            listOf("8", ".", "8", "8", "元") to "8.88",
            listOf("1", "0", "0", ".", "0", "0", "元") to "100.00"
        )
        for ((digits, expectedAmount) in charSplitCases) {
            val charSplitSnapshot = ScreenSnapshot(
                packageName = "com.eg.android.AlipayGphone",
                className = "com.alipay.mobile.nebulacore.ui.H5Activity",
                texts = listOf("锅王胡师傅发的红包") + digits + listOf(
                    "领取成功，已存入余额",
                    "红包答谢",
                    "0.01元",
                    "0.07元"
                ),
                capturedAtMillis = capturedAtMillis
            )
            val splitOutcome = parser.parse(charSplitSnapshot, customAliases, customAccounts, fullCategories)
            assertEquals("Failed for charSplit=$digits", ScreenPageKind.BILL_DETAIL, splitOutcome.pageKind)
            assertEquals(
                "Wrong char-split amount for $digits",
                MoneyAmount.parseToMicros(expectedAmount),
                splitOutcome.draft!!.origAmountMicros
            )
            assertEquals("锅王胡师傅", splitOutcome.draft!!.merchant)
            assertEquals("", splitOutcome.draft!!.note)
        }

        // 4. 父节点 contentDescription + 子节点 text 重复单数字应合并去重（8 + 8 -> 8.50 而非 88.50），同源子节点重复数字保留（8.88）
        val parentDescChildTextNodes = listOf(
            ScreenTextNode("锅王胡师傅发的红包", isContentDesc = false),
            ScreenTextNode("8", isContentDesc = true),
            ScreenTextNode("8", isContentDesc = false),
            ScreenTextNode(".", isContentDesc = false),
            ScreenTextNode("5", isContentDesc = false),
            ScreenTextNode("0", isContentDesc = false),
            ScreenTextNode("元", isContentDesc = false),
            ScreenTextNode("领取成功，已存入余额", isContentDesc = false)
        )
        val parentDescSnapshot = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "com.alipay.mobile.nebulacore.ui.H5Activity",
            texts = parentDescChildTextNodes.map { it.text },
            nodes = parentDescChildTextNodes,
            capturedAtMillis = capturedAtMillis
        )
        val parentDescOutcome = parser.parse(parentDescSnapshot, customAliases, customAccounts, fullCategories)
        assertEquals(ScreenPageKind.BILL_DETAIL, parentDescOutcome.pageKind)
        assertEquals(MoneyAmount.parseToMicros("8.50"), parentDescOutcome.draft!!.origAmountMicros)

        val siblingRepeatedDigitNodes = listOf(
            ScreenTextNode("锅王胡师傅发的红包", isContentDesc = false),
            ScreenTextNode("8", isContentDesc = false),
            ScreenTextNode("8", isContentDesc = false),
            ScreenTextNode(".", isContentDesc = false),
            ScreenTextNode("5", isContentDesc = false),
            ScreenTextNode("0", isContentDesc = false),
            ScreenTextNode("元", isContentDesc = false),
            ScreenTextNode("领取成功，已存入余额", isContentDesc = false)
        )
        val siblingRepeatedSnapshot = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "com.alipay.mobile.nebulacore.ui.H5Activity",
            texts = siblingRepeatedDigitNodes.map { it.text },
            nodes = siblingRepeatedDigitNodes,
            capturedAtMillis = capturedAtMillis
        )
        val siblingRepeatedOutcome = parser.parse(siblingRepeatedSnapshot, customAliases, customAccounts, fullCategories)
        assertEquals(ScreenPageKind.BILL_DETAIL, siblingRepeatedOutcome.pageKind)
        assertEquals(MoneyAmount.parseToMicros("88.50"), siblingRepeatedOutcome.draft!!.origAmountMicros)

        // 5. 已入账的真实支付宝红包详情页底部携带「天天领红包」广告条时仍正常记账，不被营销页拦截误杀
        val claimedWithPromoBanner = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "com.alipay.mobile.nebulacore.ui.H5Activity",
            texts = listOf(
                "锅王胡师傅发的红包",
                "30.00",
                "元",
                "领取成功，已存入余额",
                "天天领红包",
                "查看红包记录"
            ),
            capturedAtMillis = capturedAtMillis
        )
        val claimedPromoOutcome = parser.parse(claimedWithPromoBanner, customAliases, customAccounts, fullCategories)
        assertEquals(ScreenPageKind.BILL_DETAIL, claimedPromoOutcome.pageKind)
        assertEquals(TransactionType.INCOME, claimedPromoOutcome.draft!!.type)
        assertEquals(MoneyAmount.parseToMicros("30.00"), claimedPromoOutcome.draft!!.origAmountMicros)
        assertTrue(parser.shouldRecordDiagnosticLog(claimedWithPromoBanner))
    }

    @Test
    fun guardsAlipayRedPacketSentExhaustedExpiredUnopenedMarketingAndFormalBillZeroRegression() = runTest {
        val (fullAliases, fullAccounts, fullCategories) = loadFullSeedCatalog()
        val capturedAtMillis = LocalDateTime.of(2026, 12, 19, 19, 40, 0)
            .atZone(testZone)
            .toInstant()
            .toEpochMilli()

        // 1. 明确本人发出的支付宝红包（即使页面包含「总金额」字段标签与「查看红包记录」底部链接）-> EXPENSE / 支付宝红包 / 红包礼金
        val selfSentSnapshot = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "com.alipay.mobile.nebulax.integration.mpaas.activity.NebulaActivity",
            texts = listOf(
                "我发出的红包",
                "总金额",
                "恭喜发财，大吉大利",
                "已领取2/5个，共50.00元",
                "张三", "今天 19:20:10", "12.00元",
                "李四", "今天 19:21:05", "8.00元",
                "未领取的红包，将于24小时后退回",
                "查看红包记录"
            ),
            capturedAtMillis = capturedAtMillis
        )
        val selfSentOutcome = parser.parse(selfSentSnapshot, fullAliases, fullAccounts, fullCategories)
        assertEquals(ScreenPageKind.BILL_DETAIL, selfSentOutcome.pageKind)
        val selfSentDraft = selfSentOutcome.draft!!
        assertEquals(TransactionType.EXPENSE, selfSentDraft.type)
        assertEquals(MoneyAmount.parseToMicros("50.00"), selfSentDraft.origAmountMicros)
        assertEquals("支付宝红包", selfSentDraft.merchant)
        assertEquals("红包礼金", selfSentDraft.categoryName)
        assertEquals("支付宝", fullAccounts.first { it.id == selfSentDraft.accountId }.name)

        // 2. 红包答谢 / 24小时未领免责 / 发红包 / 查看我的红包记录 绝不误记为支出或收入
        val falsePositiveCases = listOf(
            "他人标题+红包答谢无入账行" to listOf(
                "锅王胡师傅发的红包",
                "红包答谢",
                "0.01元",
                "0.07元",
                "0.04元",
                "发红包",
                "答谢红包若24小时内未被领，将自动到账收方账户余额",
                "查看红包记录"
            ),
            "滚动仅剩红包答谢区" to listOf(
                "红包答谢",
                "0.01元",
                "0.07元",
                "0.04元",
                "发红包",
                "答谢红包若24小时内未被领，将自动到账收方账户余额",
                "查看红包记录"
            ),
            "含查看我的红包记录但属他人红包" to listOf(
                "锅王胡师傅发的红包",
                "1个红包共30.00元",
                "张三", "今天 19:30:10", "30.00元",
                "查看我的红包记录"
            )
        )
        for ((label, texts) in falsePositiveCases) {
            val snapshot = ScreenSnapshot(
                packageName = "com.eg.android.AlipayGphone",
                className = "com.alipay.mobile.nebulacore.ui.H5Activity",
                texts = texts,
                capturedAtMillis = capturedAtMillis
            )
            val outcome = parser.parse(snapshot, fullAliases, fullAccounts, fullCategories)
            assertNull("Expected null draft for $label", outcome.draft)
            assertFalse("Expected no LLM fallback for $label", outcome.shouldFallbackToLlm)
            assertTrue("Expected clear ignoredReason for $label", outcome.ignoredReason.isNotBlank())
            assertTrue("Expected diagnostic log enabled for $label", parser.shouldRecordDiagnosticLog(snapshot, outcome.ignoredReason))
        }

        // 3. 手慢了 / 已领完 / 已过期 / 他人红包 -> 明确 ignoredReason，绝不误记，允许诊断日志
        val ignoredDetailCases = listOf(
            "手慢了" to listOf("锅王胡师傅发的红包", "手慢了，红包派完了", "查看红包记录"),
            "他人已领完含金额" to listOf("锅王胡师傅发的红包", "已领完", "张三", "30.00元", "查看红包记录"),
            "无标题已领完" to listOf("口令红包", "已领完", "张三", "30.00元", "查看红包记录"),
            "已过期24小时" to listOf("锅王胡师傅发的红包", "该红包已超过24小时", "已过期", "查看红包记录"),
            "他人群红包抢光" to listOf("锅王胡师傅发的红包", "5个红包共100.00元，12秒被抢光", "张三", "40.00元", "手气最佳")
        )
        for ((label, texts) in ignoredDetailCases) {
            val snapshot = ScreenSnapshot(
                packageName = "com.eg.android.AlipayGphone",
                className = "com.alipay.mobile.nebulacore.ui.H5Activity",
                texts = texts,
                capturedAtMillis = capturedAtMillis
            )
            val outcome = parser.parse(snapshot, fullAliases, fullAccounts, fullCategories)
            assertNull("Expected null draft for $label", outcome.draft)
            assertFalse("Expected no LLM fallback for $label", outcome.shouldFallbackToLlm)
            assertTrue("Expected non-blank ignoredReason for $label", outcome.ignoredReason.isNotBlank())
            assertTrue("Expected diagnostic log=true for $label", parser.shouldRecordDiagnosticLog(snapshot, outcome.ignoredReason))
        }

        // 4. 未拆开弹窗（開/开/拆红包/输入口令）、发红包准备页（塞钱进红包）、营销券页（天天领红包）-> UNKNOWN 且不写诊断日志
        val blockedWindowCases = listOf(
            "未拆開" to listOf("锅王胡师傅发的红包", "恭喜发财，大吉大利", "開"),
            "未拆开" to listOf("锅王胡师傅发的红包", "恭喜发财，大吉大利", "开"),
            "拆红包" to listOf("锅王胡师傅发的红包", "拆红包", "查看红包记录"),
            "输入口令" to listOf("口令红包", "输入口令", "确定", "查看红包记录"),
            "塞钱进红包" to listOf("发口令红包", "总金额", "30.00", "塞钱进红包"),
            "仅发红包总金额准备页" to listOf("发口令红包", "总金额", "30.00", "红包个数", "1"),
            "天天领红包营销页" to listOf("天天领红包", "消费红包", "0.58元", "已领取", "去使用", "有效期至2026-12-22")
        )
        for ((label, texts) in blockedWindowCases) {
            val snapshot = ScreenSnapshot(
                packageName = "com.eg.android.AlipayGphone",
                className = "com.alipay.mobile.nebulacore.ui.H5Activity",
                texts = texts,
                capturedAtMillis = capturedAtMillis
            )
            val outcome = parser.parse(snapshot, fullAliases, fullAccounts, fullCategories)
            assertEquals("Expected UNKNOWN for $label", ScreenPageKind.UNKNOWN, outcome.pageKind)
            assertNull("Expected null draft for $label", outcome.draft)
            assertFalse("Expected no LLM fallback for $label", outcome.shouldFallbackToLlm)
            assertFalse("Expected diagnostic log=false for $label", parser.shouldRecordDiagnosticLog(snapshot, outcome.ignoredReason))
        }

        // 对照：真实支付宝支付成功页底部含「天天领红包」广告条仍正常识别为 PAY_SUCCESS
        val realPaySuccessWithPromo = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "com.alipay.android.msp.ui.views.MspContainerActivity",
            texts = listOf("支付成功", "星巴克", "¥32.00", "天天领红包", "完成"),
            capturedAtMillis = capturedAtMillis
        )
        val paySuccessOutcome = parser.parse(realPaySuccessWithPromo, fullAliases, fullAccounts, fullCategories)
        assertEquals(ScreenPageKind.PAY_SUCCESS, paySuccessOutcome.pageKind)
        assertEquals(MoneyAmount.parseToMicros("32.00"), paySuccessOutcome.draft!!.origAmountMicros)

        // 5. 正式支付宝账单详情页（含交易单号/账单详情，以及不带账单详情的正式发口令红包账单）零回归，必须让渡给正式账单解析器
        val formalReceivedBill = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "",
            texts = listOf(
                "账单详情",
                "锅王胡师傅",
                "+30.00",
                "交易成功",
                "创建时间", "2026-12-19 19:30:57",
                "收款方式", "账户余额",
                "红包说明", "收到口令红包",
                "交易单号", "202612192200148899001122"
            )
        )
        val formalReceivedOutcome = parser.parse(formalReceivedBill, fullAliases, fullAccounts, fullCategories)
        assertEquals(ScreenPageKind.BILL_DETAIL, formalReceivedOutcome.pageKind)
        assertEquals("202612192200148899001122", formalReceivedOutcome.orderNo)
        assertEquals("ORDER:202612192200148899001122", formalReceivedOutcome.dedupFingerprint)
        assertEquals(TransactionType.INCOME, formalReceivedOutcome.draft!!.type)
        assertEquals(MoneyAmount.parseToMicros("30.00"), formalReceivedOutcome.draft!!.origAmountMicros)
        assertEquals("收到红包", formalReceivedOutcome.draft!!.categoryName)
        assertEquals("", formalReceivedOutcome.draft!!.merchant)

        val formalSentNoHeaderBill = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "",
            texts = listOf(
                "支付宝红包",
                "支出55元",
                "交易成功",
                "创建时间", "2026-12-19 14:27:31",
                "付款方式", "网商银行储蓄卡(6978)",
                "红包说明", "发口令红包",
                "账单分类", "转账红包",
                "发红包"
            )
        )
        val formalSentOutcome = parser.parse(formalSentNoHeaderBill, fullAliases, fullAccounts, fullCategories)
        assertEquals(ScreenPageKind.BILL_DETAIL, formalSentOutcome.pageKind)
        assertEquals(TransactionType.EXPENSE, formalSentOutcome.draft!!.type)
        assertEquals(MoneyAmount.parseToMicros("55.00"), formalSentOutcome.draft!!.origAmountMicros)
        assertEquals("支付宝红包", formalSentOutcome.draft!!.merchant)
        assertEquals("6978", formalSentOutcome.draft!!.accountHint)
        assertTrue(formalSentOutcome.draft!!.note.contains("发口令红包"))

        // 6. 诊断日志强线索（领取成功 / 已存入余额 / 查看红包记录）生效，同时严守聊天/服务号抑制
        val diagnosticOnlyCue = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "com.alipay.mobile.nebulacore.ui.H5Activity",
            texts = listOf("领取成功", "已存入余额", "查看红包记录")
        )
        assertTrue(parser.shouldRecordDiagnosticLog(diagnosticOnlyCue))

        val alipayChatWindow = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "com.alipay.mobile.chatapp.ui.ChatMessageActivity",
            texts = listOf("锅王胡师傅", "支付宝红包", "领取成功", "查看红包记录")
        )
        assertFalse(parser.shouldRecordDiagnosticLog(alipayChatWindow))

        val degradedAlipayFeed = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "",
            texts = listOf("账单助手", "动账提醒", "领取成功", "已存入余额", "查看红包记录")
        )
        assertFalse(parser.shouldRecordDiagnosticLog(degradedAlipayFeed))

        val degradedAlipayChatBubble = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "",
            texts = listOf("锅王胡师傅", "按住说话", "支付宝红包", "领取成功", "已存入余额")
        )
        assertFalse(parser.shouldRecordDiagnosticLog(degradedAlipayChatBubble))
    }

    @Test
    fun parsesNtqqAndTimRedPacketScreenshotAmountVariantsAccountRoutingAndTimestamps() = runTest {
        val (fullAliases, fullAccounts, fullCategories) = loadFullSeedCatalog()
        val capturedAtMillis = LocalDateTime.of(2026, 12, 19, 20, 25, 0)
            .atZone(testZone)
            .toInstant()
            .toEpochMilli()
        val expectedClaimMillis = LocalDateTime.of(2026, 12, 19, 20, 24, 32)
            .atZone(testZone)
            .toInstant()
            .toEpochMilli()

        val qqWalletAcc = AccountEntity(
            id = 9501L,
            name = "QQ钱包",
            groupType = "WALLET",
            currencyCode = "CNY",
            balanceMicros = 0L,
            archived = false
        )
        val qqBalanceAcc = AccountEntity(
            id = 9502L,
            name = "QQ余额",
            groupType = "WALLET",
            currencyCode = "CNY",
            balanceMicros = 0L,
            archived = false
        )
        val tenpayAcc = AccountEntity(
            id = 9503L,
            name = "财付通",
            groupType = "WALLET",
            currencyCode = "CNY",
            balanceMicros = 0L,
            archived = false
        )
        val qqChangeAcc = AccountEntity(
            id = 9504L,
            name = "QQ零钱",
            groupType = "WALLET",
            currencyCode = "CNY",
            balanceMicros = 0L,
            archived = false
        )

        // 1. 完整复现真实 NTQQ 红包详情截图（¥ + 0.01 分行与 ¥ 0.01 单行、QPublicFragmentActivity、混合可见 WebView）
        val splitNodes = listOf(
            ScreenTextNode("QQ红包", topPx = 40, heightPx = 44, isVisibleToUser = true),
            ScreenTextNode("红包记录", topPx = 40, heightPx = 44, isVisibleToUser = true),
            ScreenTextNode("20:25", topPx = 10, heightPx = 28, isVisibleToUser = false),
            ScreenTextNode("小香猪发送的红包", topPx = 260, heightPx = 48, isVisibleToUser = false),
            ScreenTextNode("恭喜发财", topPx = 320, heightPx = 36, isVisibleToUser = false),
            ScreenTextNode("¥", topPx = 420, heightPx = 96, isVisibleToUser = false),
            ScreenTextNode("0.01", topPx = 420, heightPx = 110, isVisibleToUser = false),
            ScreenTextNode("收到的红包已存入余额 >", topPx = 560, heightPx = 38, isVisibleToUser = false),
            ScreenTextNode("1个红包，已领完，共0.01元", topPx = 680, heightPx = 36, isVisibleToUser = false),
            ScreenTextNode("Agonie", topPx = 760, heightPx = 40, isVisibleToUser = false),
            ScreenTextNode("20:24:32", topPx = 808, heightPx = 32, isVisibleToUser = false),
            ScreenTextNode("0.01 元", topPx = 770, heightPx = 40, isVisibleToUser = false)
        )
        val ntqqSplitSnapshot = ScreenSnapshot(
            packageName = "com.tencent.mobileqq",
            className = "com.tencent.mobileqq.activity.QPublicFragmentActivity",
            texts = splitNodes.map { it.text },
            capturedAtMillis = capturedAtMillis,
            nodes = splitNodes,
            screenHeightPx = 2400
        )
        val ntqqSplitOutcome = parser.parse(ntqqSplitSnapshot, fullAliases, fullAccounts + qqWalletAcc, fullCategories)
        assertEquals(ScreenPageKind.BILL_DETAIL, ntqqSplitOutcome.pageKind)
        assertFalse(ntqqSplitOutcome.shouldFallbackToLlm)
        assertEquals("", ntqqSplitOutcome.ignoredReason)
        assertTrue(parser.shouldRecordDiagnosticLog(ntqqSplitSnapshot))

        val splitDraft = ntqqSplitOutcome.draft!!
        assertEquals(TransactionType.INCOME, splitDraft.type)
        assertEquals(MoneyAmount.parseToMicros("0.01"), splitDraft.origAmountMicros)
        assertEquals("CNY", splitDraft.origCurrency)
        assertEquals("小香猪", splitDraft.merchant)
        assertEquals("收到红包", splitDraft.categoryName)
        assertEquals("", splitDraft.note)
        assertEquals("QQ钱包", splitDraft.accountHint)
        assertEquals(qqWalletAcc.id, splitDraft.accountId)
        assertEquals(expectedClaimMillis, splitDraft.timestamp)

        // 单行 ¥ 0.01 + TIM 包名 + 各种金额/标题/存款行/行内领取时间变体
        val amountVariants = listOf(
            Triple("com.tencent.tim", "小香猪发送的红包", listOf("¥ 0.01")) to "0.01",
            Triple("com.tencent.mobileqq", "小香猪发送的口令红包", listOf("¥0.01")) to "0.01",
            Triple("com.tencent.mobileqq", "小香猪的专属红包", listOf("0.01", "元")) to "0.01",
            Triple("com.tencent.mobileqq", "小香猪的语音红包", listOf("0.01元")) to "0.01",
            Triple("com.tencent.mobileqq", "小香猪的拼手气红包", listOf("¥", "0", ".", "0", "1")) to "0.01"
        )
        for ((spec, expectedAmt) in amountVariants) {
            val (pkg, title, amtLines) = spec
            val snapshot = ScreenSnapshot(
                packageName = pkg,
                className = "com.tencent.mobileqq.qwallet.hb.detail.HbDetailActivity",
                texts = listOf("QQ红包", "红包记录", title, "恭喜发财") + amtLines + listOf(
                    "收到的红包已存入余额",
                    "1个红包，已领完，共0.01元",
                    "Agonie 20:24:32",
                    "0.01 元"
                ),
                capturedAtMillis = capturedAtMillis
            )
            val outcome = parser.parse(snapshot, fullAliases, fullAccounts + qqBalanceAcc, fullCategories)
            assertEquals("Failed for $spec", ScreenPageKind.BILL_DETAIL, outcome.pageKind)
            val draft = outcome.draft!!
            assertEquals(TransactionType.INCOME, draft.type)
            assertEquals(MoneyAmount.parseToMicros(expectedAmt), draft.origAmountMicros)
            assertEquals("小香猪", draft.merchant)
            assertEquals("收到红包", draft.categoryName)
            assertEquals("", draft.note)
            assertEquals(qqBalanceAcc.id, draft.accountId)
            assertEquals(expectedClaimMillis, draft.timestamp)
        }

        // 2. 账户路由优先级：QQ钱包 > QQ余额 > QQ零钱 > 财付通；无 QQ 账户时安全回退默认账户（不被微信「零钱」别名或干扰昵称劫持）
        val routingSnapshot = ScreenSnapshot(
            packageName = "com.tencent.mobileqq",
            className = "android.app.Dialog",
            texts = listOf(
                "QQ红包",
                "支付宝小助手(6688)发送的红包",
                "¥ 8.88",
                "已存入QQ钱包余额"
            ),
            capturedAtMillis = capturedAtMillis
        )
        assertEquals(
            qqWalletAcc.id,
            parser.parse(routingSnapshot, fullAliases, fullAccounts + listOf(tenpayAcc, qqBalanceAcc, qqWalletAcc), fullCategories).draft!!.accountId
        )
        assertEquals(
            qqBalanceAcc.id,
            parser.parse(routingSnapshot, fullAliases, fullAccounts + listOf(tenpayAcc, qqBalanceAcc), fullCategories).draft!!.accountId
        )
        assertEquals(
            qqChangeAcc.id,
            parser.parse(routingSnapshot, fullAliases, fullAccounts + listOf(tenpayAcc, qqChangeAcc), fullCategories).draft!!.accountId
        )
        assertEquals(
            tenpayAcc.id,
            parser.parse(routingSnapshot, fullAliases, fullAccounts + listOf(tenpayAcc), fullCategories).draft!!.accountId
        )
        val fallbackDraft = parser.parse(routingSnapshot, fullAliases, fullAccounts, fullCategories).draft!!
        assertNotNull(fallbackDraft.accountId)
        assertEquals("QQ钱包", fallbackDraft.accountHint)
        assertNotEquals("支付宝", fullAccounts.first { it.id == fallbackDraft.accountId }.name)
    }

    @Test
    fun guardsQqRedPacketSentExhaustedExpiredUnopenedFormalBillAndDiagnosticSuppression() = runTest {
        val (fullAliases, fullAccounts, fullCategories) = loadFullSeedCatalog()
        val capturedAtMillis = LocalDateTime.of(2026, 12, 19, 20, 30, 0)
            .atZone(testZone)
            .toInstant()
            .toEpochMilli()

        // 1. 明确本人发出的 QQ 红包 -> EXPENSE / QQ红包 / 红包礼金
        val selfSentSnapshot = ScreenSnapshot(
            packageName = "com.tencent.mobileqq",
            className = "com.tencent.mobileqq.activity.QPublicTransFragmentActivity",
            texts = listOf(
                "QQ红包",
                "红包记录",
                "我发送的红包",
                "恭喜发财",
                "1个红包，已领完，共20.00元",
                "小香猪", "20:20:00", "20.00 元"
            ),
            capturedAtMillis = capturedAtMillis
        )
        val selfSentOutcome = parser.parse(selfSentSnapshot, fullAliases, fullAccounts, fullCategories)
        assertEquals(ScreenPageKind.BILL_DETAIL, selfSentOutcome.pageKind)
        val selfSentDraft = selfSentOutcome.draft!!
        assertEquals(TransactionType.EXPENSE, selfSentDraft.type)
        assertEquals(MoneyAmount.parseToMicros("20.00"), selfSentDraft.origAmountMicros)
        assertEquals("QQ红包", selfSentDraft.merchant)
        assertEquals("红包礼金", selfSentDraft.categoryName)
        assertEquals("QQ钱包", selfSentDraft.accountHint)

        // 2. 手慢了 / 红包已被领完 / 已领完 / 已过期 / 他人红包 / 免责退回行 -> 明确 ignoredReason，绝不误记，允许诊断日志
        val ignoredCases = listOf(
            "手慢了" to listOf("QQ红包", "小香猪发送的红包", "手慢了，红包派完了", "红包记录"),
            "他人红包已被领完" to listOf("QQ红包", "小香猪发送的红包", "红包已被领完", "张三", "10.00 元", "红包记录"),
            "无标题已领完" to listOf("QQ红包", "已领完", "张三", "10.00 元", "红包记录"),
            "已过期" to listOf("QQ红包", "小香猪发送的红包", "该红包已超过24小时", "已过期", "红包记录"),
            "他人群红包含汇总" to listOf("QQ红包", "小香猪发送的红包", "5个红包，已领完，共50.00元", "张三", "20.00 元", "手气最佳"),
            "他人红包退回免责不视作入账" to listOf("QQ红包", "小香猪发送的红包", "未领取的红包，将于24小时后退回余额", "红包记录")
        )
        for ((label, texts) in ignoredCases) {
            val snapshot = ScreenSnapshot(
                packageName = "com.tencent.mobileqq",
                className = "com.tencent.mobileqq.activity.QPublicFragmentActivity",
                texts = texts,
                capturedAtMillis = capturedAtMillis
            )
            val outcome = parser.parse(snapshot, fullAliases, fullAccounts, fullCategories)
            assertNull("Expected null draft for $label", outcome.draft)
            assertFalse("Expected no LLM fallback for $label", outcome.shouldFallbackToLlm)
            assertTrue("Expected non-blank ignoredReason for $label", outcome.ignoredReason.isNotBlank())
            assertTrue("Expected diagnostic log=true for $label", parser.shouldRecordDiagnosticLog(snapshot, outcome.ignoredReason))
        }

        // 3. 未拆开弹窗（開/开/拆红包/输入口令/念口令/按住说口令）、发红包准备页（塞钱进红包/塞进红包/发红包+总金额）、红包记录列表页 -> UNKNOWN 且不写诊断日志
        val blockedCases = listOf(
            "未拆開" to listOf("QQ红包", "小香猪发送的红包", "恭喜发财", "開"),
            "未拆开" to listOf("QQ红包", "小香猪发送的红包", "恭喜发财", "开"),
            "拆红包" to listOf("QQ红包", "小香猪发送的红包", "拆红包", "红包记录"),
            "输入口令" to listOf("QQ红包", "小香猪发送的口令红包", "输入口令"),
            "念口令" to listOf("QQ红包", "小香猪发送的语音红包", "念口令"),
            "按住说口令" to listOf("QQ红包", "小香猪发送的语音红包", "按住说口令"),
            "塞钱进红包" to listOf("发红包", "总金额", "20.00", "塞钱进红包"),
            "塞进红包" to listOf("发红包", "单个金额", "20.00", "塞进红包"),
            "发红包准备页" to listOf("发红包", "拼手气红包", "总金额", "20.00", "红包个数", "1"),
            "红包记录列表页" to listOf("红包记录", "收到的红包", "发出的红包", "共收到 12.34元", "收到1个红包")
        )
        for ((label, texts) in blockedCases) {
            val snapshot = ScreenSnapshot(
                packageName = "com.tencent.mobileqq",
                className = "com.tencent.mobileqq.activity.QPublicFragmentActivity",
                texts = texts,
                capturedAtMillis = capturedAtMillis
            )
            val outcome = parser.parse(snapshot, fullAliases, fullAccounts, fullCategories)
            assertEquals("Expected UNKNOWN for $label", ScreenPageKind.UNKNOWN, outcome.pageKind)
            assertNull("Expected null draft for $label", outcome.draft)
            assertFalse("Expected no LLM fallback for $label", outcome.shouldFallbackToLlm)
            assertFalse("Expected diagnostic log=false for $label", parser.shouldRecordDiagnosticLog(snapshot, outcome.ignoredReason))
        }

        // 4. 正式 QQ 钱包账单详情页（交易单号 / 账单详情 / 收款方式）让渡给正式账单解析器
        val formalQqWalletBill = ScreenSnapshot(
            packageName = "com.tencent.mobileqq",
            className = "com.tencent.mobileqq.activity.QPublicFragmentActivity",
            texts = listOf(
                "账单详情",
                "QQ红包",
                "+0.01",
                "交易成功",
                "交易时间", "2026-12-19 20:24:32",
                "收款方式", "QQ钱包",
                "交易单号", "4200001234567890"
            ),
            capturedAtMillis = capturedAtMillis
        )
        val formalOutcome = parser.parse(formalQqWalletBill, fullAliases, fullAccounts, fullCategories)
        assertEquals(ScreenPageKind.BILL_DETAIL, formalOutcome.pageKind)
        assertEquals("4200001234567890", formalOutcome.orderNo)
        assertEquals("ORDER:4200001234567890", formalOutcome.dedupFingerprint)
        assertEquals(TransactionType.INCOME, formalOutcome.draft!!.type)
        assertEquals(MoneyAmount.parseToMicros("0.01"), formalOutcome.draft!!.origAmountMicros)
        assertEquals("QQ红包", formalOutcome.draft!!.merchant)
        assertEquals("收到红包", formalOutcome.draft!!.categoryName)

        // 5. 诊断日志强线索（收到的红包已存入余额 / 已存入QQ钱包）生效，聊天窗口 / 主 Tab / 聊天多气泡严守拦截
        assertTrue(
            parser.shouldRecordDiagnosticLog(
                ScreenSnapshot(
                    packageName = "com.tencent.mobileqq",
                    className = "com.tencent.mobileqq.activity.QPublicFragmentActivity",
                    texts = listOf("QQ红包", "收到的红包已存入余额")
                )
            )
        )
        assertTrue(
            parser.shouldRecordDiagnosticLog(
                ScreenSnapshot(
                    packageName = "com.tencent.tim",
                    className = "com.tencent.mobileqq.activity.QPublicFragmentActivity",
                    texts = listOf("已存入QQ钱包")
                )
            )
        )

        val blockedChatSnapshots = listOf(
            ScreenSnapshot(
                packageName = "com.tencent.mobileqq",
                className = "com.tencent.mobileqq.activity.ChatActivity",
                texts = listOf("小香猪", "QQ红包", "收到的红包已存入余额")
            ),
            ScreenSnapshot(
                packageName = "com.tencent.mobileqq",
                className = "com.tencent.qqnt.aio.activity.AIOActivity",
                texts = listOf("小香猪", "QQ红包", "收到的红包已存入余额")
            ),
            ScreenSnapshot(
                packageName = "com.tencent.mobileqq",
                className = "",
                texts = listOf("小香猪", "按住说话", "QQ红包", "收到的红包已存入余额")
            ),
            ScreenSnapshot(
                packageName = "com.tencent.mobileqq",
                className = "",
                texts = listOf("小香猪", "QQ红包", "恭喜发财", "领取红包")
            ),
            ScreenSnapshot(
                packageName = "com.tencent.mobileqq",
                className = "",
                texts = listOf("消息", "联系人", "动态", "QQ红包", "红包记录")
            )
        )
        for (chatSnap in blockedChatSnapshots) {
            assertFalse(
                "Expected diagnostic log=false for chat snapshot cls=${chatSnap.className} texts=${chatSnap.texts}",
                parser.shouldRecordDiagnosticLog(chatSnap)
            )
            assertEquals(
                ScreenPageKind.UNKNOWN,
                parser.parse(chatSnap, fullAliases, fullAccounts, fullCategories).pageKind
            )
        }
    }

    @Test
    fun parsesNtqqRealDeviceSplitLineSenderAsMerchantWithEmptyNoteAndCategoryIsolation() = runTest {
        val (fullAliases, fullAccounts, fullCategories) = loadFullSeedCatalog()
        val capturedAtMillis = LocalDateTime.of(2026, 12, 19, 20, 57, 0)
            .atZone(testZone)
            .toInstant()
            .toEpochMilli()
        val expectedClaimMillis = LocalDateTime.of(2026, 12, 19, 20, 56, 54)
            .atZone(testZone)
            .toInstant()
            .toEpochMilli()

        // 1. 原样复现真机 NTQQ 捕获日志（昵称与「发送的拼手气红包」拆分两行 + 头像节点 + 领取列表 0.01 元 / 20:56:54）
        val realDeviceLog = ScreenSnapshot(
            packageName = "com.tencent.mobileqq",
            className = "com.tencent.mobileqq.activity.QPublicFragmentActivity",
            texts = listOf(
                "QQ红包",
                "护士服用爽了的头像",
                "护士服用爽了",
                "发送的拼手气红包",
                "恭喜发财",
                "¥0.01",
                "收到的红包已存入余额",
                "已领取6/18个，共0.06/0.18元",
                "过客",
                "0.01 元",
                "20:56:54"
            ),
            capturedAtMillis = capturedAtMillis
        )
        val realOutcome = parser.parse(realDeviceLog, fullAliases, fullAccounts, fullCategories)
        assertEquals(ScreenPageKind.BILL_DETAIL, realOutcome.pageKind)
        assertFalse(realOutcome.shouldFallbackToLlm)
        assertEquals("", realOutcome.ignoredReason)
        assertTrue(parser.shouldRecordDiagnosticLog(realDeviceLog))

        val realDraft = realOutcome.draft!!
        assertEquals(TransactionType.INCOME, realDraft.type)
        assertEquals(100L, realDraft.origAmountMicros)
        assertEquals("CNY", realDraft.origCurrency)
        assertEquals("护士服用爽了", realDraft.merchant)
        assertEquals("", realDraft.note)
        assertEquals("收到红包", realDraft.categoryName)
        assertEquals("QQ钱包", realDraft.accountHint)
        assertEquals(expectedClaimMillis, realDraft.timestamp)

        // 2. 商户型 / 平台型 / 收入关键词型 QQ 昵称（如 麦当劳 / 拼多多 / 工资）绝不劫持「收到红包」分类或注入平台标签
        for (noisyNick in listOf("麦当劳", "拼多多", "工资")) {
            val noisySnap = ScreenSnapshot(
                packageName = "com.tencent.mobileqq",
                className = "com.tencent.mobileqq.activity.QPublicFragmentActivity",
                texts = listOf(
                    "QQ红包",
                    noisyNick,
                    "发送的拼手气红包",
                    "¥0.01",
                    "收到的红包已存入余额"
                ),
                capturedAtMillis = capturedAtMillis
            )
            val noisyDraft = parser.parse(noisySnap, fullAliases, fullAccounts, fullCategories).draft!!
            assertEquals("merchant mismatch for $noisyNick", noisyNick, noisyDraft.merchant)
            assertEquals("note must be empty for $noisyNick", "", noisyDraft.note)
            assertEquals("category hijacked by $noisyNick", "收到红包", noisyDraft.categoryName)
            assertEquals("tags polluted by $noisyNick", "", noisyDraft.tags)
        }

        // 3. 昵称节点缺失时的头像兜底（["小香猪的头像", "发送的红包"] -> merchant = "小香猪", note = ""）
        val avatarFallbackSnap = ScreenSnapshot(
            packageName = "com.tencent.mobileqq",
            className = "com.tencent.mobileqq.activity.QPublicFragmentActivity",
            texts = listOf(
                "QQ红包",
                "小香猪的头像",
                "发送的红包",
                "¥0.88",
                "收到的红包已存入余额"
            ),
            capturedAtMillis = capturedAtMillis
        )
        val avatarDraft = parser.parse(avatarFallbackSnap, fullAliases, fullAccounts, fullCategories).draft!!
        assertEquals("小香猪", avatarDraft.merchant)
        assertEquals("", avatarDraft.note)
        assertEquals("收到红包", avatarDraft.categoryName)

        // 4. 自己抢自己的拼手气红包（["我的头像", "我", "发送的拼手气红包"]）不回溯前一行，拒绝「我」作为发送者并回退 merchant="QQ红包"
        val selfGrabSnap = ScreenSnapshot(
            packageName = "com.tencent.mobileqq",
            className = "com.tencent.mobileqq.activity.QPublicFragmentActivity",
            texts = listOf(
                "QQ红包",
                "我的头像",
                "我",
                "发送的拼手气红包",
                "¥0.01",
                "收到的红包已存入余额"
            ),
            capturedAtMillis = capturedAtMillis
        )
        val selfGrabDraft = parser.parse(selfGrabSnap, fullAliases, fullAccounts, fullCategories).draft!!
        assertEquals("QQ红包", selfGrabDraft.merchant)
        assertEquals("", selfGrabDraft.note)
        assertEquals("收到红包", selfGrabDraft.categoryName)

        // 5. 拆行他人红包未抢到 / 已领完（["护士服用爽了", "发送的拼手气红包", "手慢了" / "已领完"]）明确返回 ignoredReason 不误记
        val splitIgnoredCases = listOf(
            "拆行手慢了" to listOf("QQ红包", "护士服用爽了", "发送的拼手气红包", "手慢了"),
            "拆行已领完无记录链接" to listOf("QQ红包", "护士服用爽了", "发送的拼手气红包", "已领完", "张三", "0.01 元")
        )
        for ((label, texts) in splitIgnoredCases) {
            val snap = ScreenSnapshot(
                packageName = "com.tencent.mobileqq",
                className = "com.tencent.mobileqq.activity.QPublicFragmentActivity",
                texts = texts,
                capturedAtMillis = capturedAtMillis
            )
            val outcome = parser.parse(snap, fullAliases, fullAccounts, fullCategories)
            assertNull("Expected null draft for $label", outcome.draft)
            assertFalse("Expected no LLM fallback for $label", outcome.shouldFallbackToLlm)
            assertTrue("Expected clear ignoredReason for $label", outcome.ignoredReason.isNotBlank())
            assertTrue("Expected diagnostic log=true for $label", parser.shouldRecordDiagnosticLog(snap, outcome.ignoredReason))
        }

        // 6. 拆行本人发出的 QQ 红包（["我", "发送的拼手气红包"] 无入账行 + 汇总）-> EXPENSE / merchant="QQ红包" / category="红包礼金"
        val splitSelfSentSnap = ScreenSnapshot(
            packageName = "com.tencent.mobileqq",
            className = "com.tencent.mobileqq.activity.QPublicFragmentActivity",
            texts = listOf(
                "QQ红包",
                "我",
                "发送的拼手气红包",
                "已领取2/5个，共50.00元",
                "张三", "20:20:00", "12.00 元"
            ),
            capturedAtMillis = capturedAtMillis
        )
        val splitSelfSentOutcome = parser.parse(splitSelfSentSnap, fullAliases, fullAccounts, fullCategories)
        assertEquals(ScreenPageKind.BILL_DETAIL, splitSelfSentOutcome.pageKind)
        val splitSelfSentDraft = splitSelfSentOutcome.draft!!
        assertEquals(TransactionType.EXPENSE, splitSelfSentDraft.type)
        assertEquals(MoneyAmount.parseToMicros("50.00"), splitSelfSentDraft.origAmountMicros)
        assertEquals("QQ红包", splitSelfSentDraft.merchant)
        assertEquals("红包礼金", splitSelfSentDraft.categoryName)
    }

    @Test
    fun isolatesWeChatAndAlipayRedPacketNicknamesAndFallsBackWhenSenderMissing() = runTest {
        val (fullAliases, fullAccounts, fullCategories) = loadFullSeedCatalog()
        val capturedAtMillis = LocalDateTime.of(2026, 12, 19, 20, 40, 0)
            .atZone(testZone)
            .toInstant()
            .toEpochMilli()

        // 1. 微信与支付宝：商户型 / 平台型 / 收入关键词型昵称（麦当劳 / 拼多多 / 工资）绝不劫持「收到红包」或污染标签
        for (noisyNick in listOf("麦当劳", "拼多多", "工资")) {
            val wechatSnap = ScreenSnapshot(
                packageName = "com.tencent.mm",
                className = "com.tencent.mm.plugin.luckymoney.ui.LuckyMoneyNewDetailUI",
                texts = listOf(
                    "红包记录",
                    "${noisyNick}的拼手气红包",
                    "恭喜发财，大吉大利",
                    "6.66",
                    "元",
                    "已存入零钱，可直接消费"
                ),
                capturedAtMillis = capturedAtMillis
            )
            val wechatDraft = parser.parse(wechatSnap, fullAliases, fullAccounts, fullCategories).draft!!
            assertEquals(TransactionType.INCOME, wechatDraft.type)
            assertEquals("WeChat merchant mismatch for $noisyNick", noisyNick, wechatDraft.merchant)
            assertEquals("WeChat note must be empty for $noisyNick", "", wechatDraft.note)
            assertEquals("WeChat category hijacked by $noisyNick", "收到红包", wechatDraft.categoryName)
            assertEquals("WeChat tags polluted by $noisyNick", "", wechatDraft.tags)

            val alipaySnap = ScreenSnapshot(
                packageName = "com.eg.android.AlipayGphone",
                className = "com.alipay.mobile.nebulacore.ui.H5Activity",
                texts = listOf(
                    "${noisyNick}发的红包",
                    "8.88元",
                    "领取成功，已存入余额",
                    "查看红包记录"
                ),
                capturedAtMillis = capturedAtMillis
            )
            val alipayDraft = parser.parse(alipaySnap, fullAliases, fullAccounts, fullCategories).draft!!
            assertEquals(TransactionType.INCOME, alipayDraft.type)
            assertEquals("Alipay merchant mismatch for $noisyNick", noisyNick, alipayDraft.merchant)
            assertEquals("Alipay note must be empty for $noisyNick", "", alipayDraft.note)
            assertEquals("Alipay category hijacked by $noisyNick", "收到红包", alipayDraft.categoryName)
            assertEquals("Alipay tags polluted by $noisyNick", "", alipayDraft.tags)
        }

        // 2. 无法提取发送者昵称时回退「微信红包」/「支付宝红包」，note 仍为空
        val wechatNoSender = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.plugin.luckymoney.ui.LuckyMoneyNewDetailUI",
            texts = listOf(
                "红包记录",
                "恭喜发财，大吉大利",
                "5.20",
                "元",
                "已存入零钱，可直接消费"
            ),
            capturedAtMillis = capturedAtMillis
        )
        val wechatFallbackDraft = parser.parse(wechatNoSender, fullAliases, fullAccounts, fullCategories).draft!!
        assertEquals(TransactionType.INCOME, wechatFallbackDraft.type)
        assertEquals("微信红包", wechatFallbackDraft.merchant)
        assertEquals("", wechatFallbackDraft.note)
        assertEquals("收到红包", wechatFallbackDraft.categoryName)

        val alipayNoSender = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "com.alipay.mobile.nebulacore.ui.H5Activity",
            texts = listOf(
                "恭喜发财，大吉大利",
                "5.20元",
                "领取成功，已存入余额",
                "查看红包记录"
            ),
            capturedAtMillis = capturedAtMillis
        )
        val alipayFallbackDraft = parser.parse(alipayNoSender, fullAliases, fullAccounts, fullCategories).draft!!
        assertEquals(TransactionType.INCOME, alipayFallbackDraft.type)
        assertEquals("支付宝红包", alipayFallbackDraft.merchant)
        assertEquals("", alipayFallbackDraft.note)
        assertEquals("收到红包", alipayFallbackDraft.categoryName)
    }

    @Test
    fun excludesBankAndPaymentAccountShellsFromGenericBillDetailMerchantWhileKeepingTransitCards() = runTest {
        val (fullAliases, fullAccounts, fullCategories) = loadFullSeedCatalog()

        // 1. 仅含银行发卡行或支付/账户/信贷壳名称的通用账单详情 -> merchant 必须为空字符串 ""
        val shellCases = listOf(
            "浦发银行",
            "招商银行信用卡(6688)",
            "花呗",
            "白条",
            "支付宝余额",
            "微信零钱",
            "银行信用卡中心"
        )
        for (shellName in shellCases) {
            val snap = ScreenSnapshot(
                packageName = "com.eg.android.AlipayGphone",
                className = "com.alipay.mobile.bill.detail.ui.BillDetailActivity",
                texts = listOf(
                    "账单详情",
                    shellName,
                    "-75.00",
                    "交易成功",
                    "创建时间", "2026-12-19 21:59:00",
                    "订单号", "2026121900001111"
                )
            )
            val outcome = parser.parse(snap, fullAliases, fullAccounts, fullCategories)
            assertEquals("Expected BILL_DETAIL for $shellName", ScreenPageKind.BILL_DETAIL, outcome.pageKind)
            assertEquals("Shell merchant must be stripped for $shellName", "", outcome.draft!!.merchant)
        }

        // 2. 顶部为银行壳名称但明确包含收款商户字段时仍保留真实收款方
        val realPayeeSnap = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "com.alipay.mobile.bill.detail.ui.BillDetailActivity",
            texts = listOf(
                "账单详情",
                "招商银行信用卡",
                "-38.00",
                "交易成功",
                "收款商户", "星巴克",
                "创建时间", "2026-12-19 22:00:00",
                "订单号", "2026121900002222"
            )
        )
        val realPayeeOutcome = parser.parse(realPayeeSnap, fullAliases, fullAccounts, fullCategories)
        assertEquals("星巴克", realPayeeOutcome.draft!!.merchant)

        // 3. 手机钱包交通卡刷卡仍保留交通卡名称，无具体卡名时仍回退「公交卡」
        val genericTransitSnap = ScreenSnapshot(
            packageName = "com.miui.tsmclient",
            className = "com.miui.tsmclient.ui.QuickCardActivity",
            texts = listOf("小米钱包", "刷卡成功", "-2.00", "卡内余额 38.50元")
        )
        val genericTransitOutcome = parser.parse(genericTransitSnap, fullAliases, fullAccounts, fullCategories)
        assertEquals(ScreenPageKind.PAY_SUCCESS, genericTransitOutcome.pageKind)
        assertEquals("公交卡", genericTransitOutcome.draft!!.merchant)
        assertEquals("地铁公交", genericTransitOutcome.draft!!.categoryName)
    }

    @Test
    fun parsesWeChatQrScanPaySuccessWithPromoBannersOrMissingDoneAndBlocksRealChatOrServiceCards() = runTest {
        val (fullAliases, fullAccounts, fullCategories) = loadFullSeedCatalog()

        // 1. 微信扫码支付成功页底部带「微信支付有优惠 · 点击领取」「领取红包」「微信支付分」「微信支付小助手」推广位
        val promoCases = listOf(
            Triple(
                "点击领取优惠卡",
                "com.tencent.mm.framework.app.UIPageFragmentActivity",
                listOf("支付成功", "全家便利店(江北店)", "¥12.50", "微信支付有优惠", "点击领取", "完成")
            ),
            Triple(
                "商户领券领取红包",
                "com.tencent.mm.plugin.remittance.ui.RemittanceBusiResultUI",
                listOf("支付成功", "蜜雪冰城", "¥7.00", "商户发福利", "领取红包", "完成")
            ),
            Triple(
                "底部微信支付分推荐",
                "com.tencent.mm.plugin.wallet_core.ui.WalletOrderInfoNewUI",
                listOf("支付成功", "瑞幸咖啡", "¥19.90", "微信支付分", "先享后付免押", "完成")
            ),
            Triple(
                "底部微信支付小助手推广",
                "com.tencent.mm.framework.app.UIPageFragmentActivity",
                listOf("支付成功", "霸王茶姬", "¥18.00", "微信支付小助手", "点击领取", "完成")
            ),
            Triple(
                "完成按钮在首屏外或未渲染的扫码支付成功页",
                "com.tencent.mm.plugin.remittance.ui.RemittanceBusiResultUI",
                listOf("支付成功", "罗森便利店", "¥15.80", "微信支付有优惠", "点击领取")
            )
        )
        for ((label, cls, texts) in promoCases) {
            val snap = ScreenSnapshot(
                packageName = "com.tencent.mm",
                className = cls,
                texts = texts
            )
            val outcome = parser.parse(snap, fullAliases, fullAccounts, fullCategories)
            assertEquals("Expected PAY_SUCCESS for $label", ScreenPageKind.PAY_SUCCESS, outcome.pageKind)
            assertNotNull("Expected non-null draft for $label", outcome.draft)
            assertEquals("Expected EXPENSE for $label", TransactionType.EXPENSE, outcome.draft!!.type)
            assertTrue("Expected positive amount for $label", outcome.draft!!.origAmountMicros > 0L)
            assertFalse(
                "Promo text must not leak into merchant for $label: ${outcome.draft!!.merchant}",
                outcome.draft!!.merchant.contains("点击领取") ||
                    outcome.draft!!.merchant.contains("领取红包") ||
                    outcome.draft!!.merchant.contains("微信支付分") ||
                    outcome.draft!!.merchant.contains("微信支付小助手") ||
                    outcome.draft!!.merchant.contains("有优惠")
            )
            val completionSignal = parser.detectCheckoutCompletionSignal(snap)
            assertNotNull("Expected completion signal for $label", completionSignal)
            assertTrue("Expected strong paid signal for $label", completionSignal!!.isStrongPaidSignal)
        }

        // 2. 微信扫码输金额页（付款给 xxx + 付款按钮 + 金额）不得触发 Stage 1 缓存，也不得误判为账单详情/支付成功
        val qrScanInputSnap = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.plugin.remittance.ui.RemittanceBusiUI",
            texts = listOf("向商家付款", "付款给 全家便利店", "金额", "¥12.50", "添加备注", "付款")
        )
        assertNull(parser.extractPendingCheckout(qrScanInputSnap))
        val qrScanInputOutcome = parser.parse(qrScanInputSnap, fullAliases, fullAccounts, fullCategories)
        assertEquals(ScreenPageKind.UNKNOWN, qrScanInputOutcome.pageKind)
        assertNull(qrScanInputOutcome.draft)

        // 我的付款码/收款码页面（含二维码收款）不得误触发 Stage 1
        val myPayCodeSnap = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.plugin.offline.ui.WalletOfflineCoinPurseUI",
            texts = listOf("收付款", "向商家付款", "二维码收款", "优先使用零钱付款", "付款")
        )
        assertNull(parser.extractPendingCheckout(myPayCodeSnap))

        // 3. 反向防误触回归：真实聊天红包气泡与微信支付服务号凭证消息流继续严格拦截
        val chatRedPacketBubble = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "",
            texts = listOf("微信红包", "恭喜发财，大吉大利", "领取红包")
        )
        val chatOutcome = parser.parse(chatRedPacketBubble, fullAliases, fullAccounts, fullCategories)
        assertEquals(ScreenPageKind.UNKNOWN, chatOutcome.pageKind)
        assertEquals("聊天或服务号对话框不触发", chatOutcome.ignoredReason)

        val chatFakeSuccessWithRedPacket = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "",
            texts = listOf("支付成功", "恭喜发财，大吉大利", "领取红包", "¥20.00")
        )
        val chatFakeOutcome = parser.parse(chatFakeSuccessWithRedPacket, fullAliases, fullAccounts, fullCategories)
        assertEquals(ScreenPageKind.UNKNOWN, chatFakeOutcome.pageKind)
        assertEquals("聊天或服务号对话框不触发", chatFakeOutcome.ignoredReason)

        val serviceAccountVoucherCard = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "",
            texts = listOf("微信支付凭证", "支付成功", "¥12.50", "微信支付分", "查看账单详情")
        )
        val serviceOutcome = parser.parse(serviceAccountVoucherCard, fullAliases, fullAccounts, fullCategories)
        assertEquals(ScreenPageKind.UNKNOWN, serviceOutcome.pageKind)
        assertEquals("聊天或服务号对话框不触发", serviceOutcome.ignoredReason)

        val serviceAccountBottomMenu = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "",
            texts = listOf("支付成功", "全家便利店", "¥12.50", "完成", "我的账单", "支付服务")
        )
        val menuOutcome = parser.parse(serviceAccountBottomMenu, fullAliases, fullAccounts, fullCategories)
        assertEquals(ScreenPageKind.UNKNOWN, menuOutcome.pageKind)
        assertEquals("聊天或服务号对话框不触发", menuOutcome.ignoredReason)

        // 4. 微信严格支付窗口白名单与诊断日志不再静默黑盒吞掉
        assertTrue(
            ScreenBillParser.isWeChatStrictPayWindowClass(
                "com.tencent.mm",
                "com.tencent.mm.plugin.remittance.ui.RemittanceBusiResultUI"
            )
        )
        assertFalse(
            ScreenBillParser.isWeChatStrictPayWindowClass(
                "com.tencent.mm",
                "com.tencent.mm.ui.LauncherUI"
            )
        )
        val strictPayDiagnosticSnap = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.plugin.remittance.ui.RemittanceBusiResultUI",
            texts = listOf("支付成功", "微信支付凭证", "查看账单详情")
        )
        assertTrue(
            parser.shouldRecordDiagnosticLog(strictPayDiagnosticSnap, "聊天或服务号对话框不触发")
        )
    }

    @Test
    fun blocksWeChatQrNumericKeypadAndPrepayScreensWithWeakDetailFieldsWhilePreservingRealPaySuccess() = runTest {
        val (fullAliases, fullAccounts, fullCategories) = loadFullSeedCatalog()

        // a) 真实用户日志：微信扫码输入金额第 1 帧（刚输入 1）含数字键盘 + 备注/添加备注信息 + 实付金额
        val keypadInputFrame1 = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.plugin.remittance.ui.RemittanceBusiUI",
            texts = listOf(
                "向商家付款",
                "重庆市李纯梅",
                "消费金额",
                "¥1",
                "备注",
                "添加备注信息",
                "实付金额：¥1",
                "1", "2", "3", "4", "5", "6", "7", "8", "9", "0", ".",
                "付款",
                "更多",
                "关闭"
            )
        )
        val outcome1 = parser.parse(keypadInputFrame1, fullAliases, fullAccounts, fullCategories)
        assertEquals(ScreenPageKind.UNKNOWN, outcome1.pageKind)
        assertNull(outcome1.draft)
        assertEquals("待付款/输入金额页面不触发", outcome1.ignoredReason)
        assertNull(parser.extractPendingCheckout(keypadInputFrame1))
        assertNull(parser.detectCheckoutCompletionSignal(keypadInputFrame1))

        // b) 同页面输入第 2 位数字变成 ¥18 -> 同样严格拦截
        val keypadInputFrame2 = keypadInputFrame1.copy(
            texts = listOf(
                "向商家付款",
                "重庆市李纯梅",
                "消费金额",
                "¥18",
                "备注",
                "添加备注信息",
                "实付金额：¥18",
                "1", "2", "3", "4", "5", "6", "7", "8", "9", "0", ".",
                "付款",
                "更多",
                "关闭"
            )
        )
        val outcome2 = parser.parse(keypadInputFrame2, fullAliases, fullAccounts, fullCategories)
        assertEquals(ScreenPageKind.UNKNOWN, outcome2.pageKind)
        assertNull(outcome2.draft)
        assertEquals("待付款/输入金额页面不触发", outcome2.ignoredReason)
        assertNull(parser.extractPendingCheckout(keypadInputFrame2))
        assertNull(parser.detectCheckoutCompletionSignal(keypadInputFrame2))

        // c) 无数字键盘的扫码输入页（含 向商家付款 + 消费金额 + 备注 + 添加备注信息 + 实付金额：¥18 + 付款）-> 仍判 UNKNOWN
        val qrInputWithoutKeypad = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.plugin.remittance.ui.RemittanceBusiUI",
            texts = listOf(
                "向商家付款",
                "重庆市李纯梅",
                "消费金额",
                "¥18",
                "备注",
                "添加备注信息",
                "实付金额：¥18",
                "付款",
                "更多",
                "关闭"
            )
        )
        val noKeypadOutcome = parser.parse(qrInputWithoutKeypad, fullAliases, fullAccounts, fullCategories)
        assertEquals(ScreenPageKind.UNKNOWN, noKeypadOutcome.pageKind)
        assertNull(noKeypadOutcome.draft)
        assertEquals("待付款/收银台页面不触发", noKeypadOutcome.ignoredReason)
        assertNull(parser.extractPendingCheckout(qrInputWithoutKeypad))

        // d) 带「确认付款」或「请输入支付密码」且同时有真实「备注」+「实付金额」（distinctDetailKeys >= 2 但 strongDetailOnlyCount == 0）
        val confirmPayWeakDetailSnap = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.plugin.wallet_core.ui.WalletPayUI",
            texts = listOf(
                "重庆市李纯梅",
                "备注",
                "打包带走",
                "实付金额：¥18.00",
                "付款方式",
                "零钱",
                "确认付款"
            )
        )
        val confirmPayOutcome = parser.parse(confirmPayWeakDetailSnap, fullAliases, fullAccounts, fullCategories)
        assertEquals(ScreenPageKind.UNKNOWN, confirmPayOutcome.pageKind)
        assertNull(confirmPayOutcome.draft)
        assertEquals("待付款/收银台页面不触发", confirmPayOutcome.ignoredReason)

        val passwordPayWeakDetailSnap = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.plugin.wallet_core.ui.WalletPwdConfirmUI",
            texts = listOf(
                "请输入支付密码",
                "重庆市李纯梅",
                "备注",
                "打包带走",
                "实付金额：¥18.00"
            )
        )
        val passwordPayOutcome = parser.parse(passwordPayWeakDetailSnap, fullAliases, fullAccounts, fullCategories)
        assertEquals(ScreenPageKind.UNKNOWN, passwordPayOutcome.pageKind)
        assertNull(passwordPayOutcome.draft)
        assertEquals("待付款/收银台页面不触发", passwordPayOutcome.ignoredReason)

        // e) 10 秒后真实支付成功页：必须准确命中 PAY_SUCCESS（18.00，重庆市李纯梅，note == ""）
        val realPaySuccessSnap = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.plugin.remittance.ui.RemittanceBusiResultUI",
            texts = listOf(
                "支付成功",
                "重庆市李纯梅",
                "￥18.00",
                "摇一摇，有优惠"
            )
        )
        val successOutcome = parser.parse(realPaySuccessSnap, fullAliases, fullAccounts, fullCategories)
        assertEquals(ScreenPageKind.PAY_SUCCESS, successOutcome.pageKind)
        val successDraft = successOutcome.draft
        assertNotNull(successDraft)
        assertEquals(TransactionType.EXPENSE, successDraft!!.type)
        assertEquals(MoneyAmount.parseToMicros("18.00"), successDraft.origAmountMicros)
        assertEquals("重庆市李纯梅", successDraft.merchant)
        assertEquals("", successDraft.note)
    }

    @Test
    fun parsesJdPaySuccessChannelPrefixedAmountAndTruncatesLotterySubsidyAndTreasureVoucherNoise() = runTest {
        val (fullAliases, fullAccounts, fullCategories) = loadFullSeedCatalog()
        val wechatAccount = fullAccounts.first { it.name == "微信零钱" }

        // 完整复现京东微信支付跳回后的支付成功页：
        // 顶部为「支付成功 / 回首页 / 微信支付¥14.31 / 查看订单 / ¥500大额补贴」，
        // 下方为「以旧换新 / 下单抽抽乐 / 恭喜你，抽中3项奖励 / 12元宝藏金券 / 推荐商品 ¥12.9」
        val jdPaySuccessSnap = ScreenSnapshot(
            packageName = "com.jingdong.app.mall",
            className = "com.jd.lib.cashier.complete.view.CashierCompleteActivity",
            texts = listOf(
                "支付成功",
                "回首页",
                "微信支付¥14.31",
                "查看订单",
                "¥500大额补贴",
                "以旧换新",
                "本单可享以旧换新，最高补贴1000元",
                "立即领取 >",
                "下单抽抽乐",
                "活动规则",
                "恭喜你，抽中3项奖励",
                "试用领取",
                "罗姿混搭色潮流机械键盘",
                "立即抢",
                "满3.01减3",
                "仅可购买部分商品",
                "立即使用",
                "满1500减150",
                "仅可购买部分商品",
                "立即使用",
                "可前往「我的-更多」，点击「奖品」查看领取详情 >",
                "12元宝藏金券",
                "¥12.00",
                "胜为USB多接口扩展器",
                "¥12.9",
                "¥9.96",
                "政府补贴价"
            ),
            nodes = listOf(
                ScreenTextNode("支付成功", topPx = 120, heightPx = 70),
                ScreenTextNode("回首页", topPx = 120, heightPx = 56),
                ScreenTextNode("微信支付¥14.31", topPx = 220, heightPx = 52),
                ScreenTextNode("查看订单", topPx = 310, heightPx = 64),
                ScreenTextNode("¥500大额补贴", topPx = 310, heightPx = 64),
                ScreenTextNode("以旧换新", topPx = 460, heightPx = 48),
                ScreenTextNode("本单可享以旧换新，最高补贴1000元", topPx = 520, heightPx = 44),
                ScreenTextNode("下单抽抽乐", topPx = 700, heightPx = 56),
                ScreenTextNode("恭喜你，抽中3项奖励", topPx = 800, heightPx = 52),
                ScreenTextNode("12元宝藏金券", topPx = 1480, heightPx = 88),
                ScreenTextNode("¥12.00", topPx = 1560, heightPx = 96),
                ScreenTextNode("胜为USB多接口扩展器", topPx = 1700, heightPx = 44),
                ScreenTextNode("¥12.9", topPx = 1760, heightPx = 64)
            ),
            screenHeightPx = 2400
        )

        val outcome = parser.parse(jdPaySuccessSnap, fullAliases, fullAccounts, fullCategories)
        assertEquals(ScreenPageKind.PAY_SUCCESS, outcome.pageKind)
        val draft = outcome.draft
        assertNotNull(draft)
        assertEquals(TransactionType.EXPENSE, draft!!.type)
        assertEquals(MoneyAmount.parseToMicros("14.31"), draft.origAmountMicros)
        assertEquals("CNY", draft.origCurrency)
        assertEquals(wechatAccount.id, draft.accountId)
        assertFalse(
            "Treasure voucher or promo text must not leak into merchant: ${draft.merchant}",
            draft.merchant.contains("宝藏金券") ||
                draft.merchant.contains("金券") ||
                draft.merchant.contains("大额补贴") ||
                draft.merchant.contains("抽抽乐") ||
                draft.merchant.contains("以旧换新") ||
                draft.merchant.contains("微信支付")
        )

        // 即使没有边界词截断，「12元宝藏金券」紧邻「微信支付¥14.31」时仍必须优先取 14.31 且不污染商户
        val inlineNoBoundarySnap = ScreenSnapshot(
            packageName = "com.jingdong.app.mall",
            className = "com.jd.lib.cashier.complete.view.CashierCompleteActivity",
            texts = listOf(
                "支付成功",
                "微信支付¥14.31",
                "12元宝藏金券",
                "查看订单"
            )
        )
        val inlineOutcome = parser.parse(inlineNoBoundarySnap, fullAliases, fullAccounts, fullCategories)
        assertEquals(ScreenPageKind.PAY_SUCCESS, inlineOutcome.pageKind)
        assertEquals(MoneyAmount.parseToMicros("14.31"), inlineOutcome.draft!!.origAmountMicros)
        assertEquals("", inlineOutcome.draft!!.merchant)
    }

    @Test
    fun parsesAlipayTouchPayTwoFramePaySuccessAndPropagatesDiscountAmount() {
        val frame1Snapshot = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "com.alipay.android.msp.ui.views.MspContainerActivity",
            texts = listOf(
                "支付成功",
                "钟大强猪脚饭（蔡家店）",
                "￥19.00",
                "完成"
            )
        )
        val frame1Outcome = parser.parse(frame1Snapshot, aliases, accounts, categories)
        assertEquals(ScreenPageKind.PAY_SUCCESS, frame1Outcome.pageKind)
        val frame1Draft = frame1Outcome.draft
        assertNotNull(frame1Draft)
        assertEquals(TransactionType.EXPENSE, frame1Draft!!.type)
        assertEquals(190000L, frame1Draft.origAmountMicros)
        assertEquals(0L, frame1Outcome.discountAmountMicros)
        assertEquals("钟大强猪脚饭（蔡家店）", frame1Draft.merchant)

        val frame2Snapshot = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "com.alipay.android.msp.ui.views.MspContainerActivity",
            texts = listOf(
                "支付成功",
                "￥15.24",
                "钟大强猪脚饭（蔡家店）",
                "￥19.00",
                "碰一下立减",
                "-￥3.76",
                "付款方式",
                "网商银行储蓄卡(6978)"
            )
        )
        val frame2Outcome = parser.parse(frame2Snapshot, aliases, accounts, categories)
        assertEquals(ScreenPageKind.PAY_SUCCESS, frame2Outcome.pageKind)
        val frame2Draft = frame2Outcome.draft
        assertNotNull(frame2Draft)
        assertEquals(TransactionType.EXPENSE, frame2Draft!!.type)
        assertEquals(152400L, frame2Draft.origAmountMicros)
        assertEquals(37600L, frame2Outcome.discountAmountMicros)
        assertEquals("6978", frame2Draft.accountHint)
        assertEquals("钟大强猪脚饭（蔡家店）", frame2Draft.merchant)
    }

    @Test
    fun accumulatesStackedDiscountsWithoutSummaryAndAvoidsDuplicateCounting() {
        val stackedSnapshot = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "com.alipay.android.msp.ui.views.MspContainerActivity",
            texts = listOf(
                "支付成功",
                "￥15.24",
                "钟大强猪脚饭（蔡家店）",
                "￥19.00",
                "碰一下立减",
                "-￥2.00",
                "消费金",
                "-￥1.76",
                "付款方式",
                "网商银行储蓄卡(6978)"
            )
        )
        val stackedOutcome = parser.parse(stackedSnapshot, aliases, accounts, categories)
        assertEquals(ScreenPageKind.PAY_SUCCESS, stackedOutcome.pageKind)
        val stackedDraft = stackedOutcome.draft
        assertNotNull(stackedDraft)
        assertEquals(TransactionType.EXPENSE, stackedDraft!!.type)
        assertEquals(152400L, stackedDraft.origAmountMicros)
        assertEquals(37600L, stackedOutcome.discountAmountMicros)
        assertEquals("6978", stackedDraft.accountHint)
        assertEquals("钟大强猪脚饭（蔡家店）", stackedDraft.merchant)
    }
}
