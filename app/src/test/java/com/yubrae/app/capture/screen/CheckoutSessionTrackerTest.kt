package com.yubrae.app.capture.screen

import com.yubrae.app.capture.FakeAccountAliasDao
import com.yubrae.app.capture.FakeAccountDao
import com.yubrae.app.capture.FakeCategoryDao
import com.yubrae.app.core.model.MoneyAmount
import com.yubrae.app.data.db.AccountAliasEntity
import com.yubrae.app.data.db.AccountEntity
import com.yubrae.app.data.db.AccountGroup
import com.yubrae.app.data.db.AliasMatchType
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
import java.time.ZoneId
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

class CheckoutSessionTrackerTest {

    private val testZone = ZoneId.of("Asia/Shanghai")
    private val parser = ScreenBillParser(zoneId = testZone)

    private lateinit var accounts: List<AccountEntity>
    private lateinit var aliases: List<AccountAliasEntity>
    private lateinit var categories: List<CategoryEntity>

    private var mybankAccountId: Long = 0L
    private var huabeiAccountId: Long = 0L
    private var cmbCreditAccountId: Long = 0L
    private var alipayAccountId: Long = 0L

    @Before
    fun setup() = runTest {
        val accountDao = FakeAccountDao()
        val aliasDao = FakeAccountAliasDao()
        val categoryDao = FakeCategoryDao()
        DefaultSeedData.ensureAccountsAndTransitCard(accountDao, aliasDao)
        DefaultSeedData.ensurePresetCategories(categoryDao)

        alipayAccountId = accountDao.getByName("支付宝")!!.id
        mybankAccountId = accountDao.insert(
            AccountEntity(
                name = "支付宝·网商银行",
                groupType = AccountGroup.DEBIT,
                currencyCode = "CNY"
            )
        )
        huabeiAccountId = accountDao.insert(
            AccountEntity(
                name = "花呗",
                groupType = AccountGroup.CREDIT,
                currencyCode = "CNY"
            )
        )
        cmbCreditAccountId = accountDao.insert(
            AccountEntity(
                name = "招商信用卡6688",
                groupType = AccountGroup.CREDIT,
                currencyCode = "CNY"
            )
        )
        aliasDao.insertAll(
            listOf(
                AccountAliasEntity(
                    accountId = mybankAccountId,
                    matchType = AliasMatchType.CARD_LAST4,
                    pattern = "6978",
                    priority = 95
                ),
                AccountAliasEntity(
                    accountId = mybankAccountId,
                    matchType = AliasMatchType.KEYWORD,
                    pattern = "网商银行",
                    priority = 90
                ),
                AccountAliasEntity(
                    accountId = huabeiAccountId,
                    matchType = AliasMatchType.KEYWORD,
                    pattern = "花呗",
                    priority = 88
                ),
                AccountAliasEntity(
                    accountId = cmbCreditAccountId,
                    matchType = AliasMatchType.CARD_LAST4,
                    pattern = "6688",
                    priority = 95
                )
            )
        )

        accounts = accountDao.getAll()
        aliases = aliasDao.getEnabled()
        categories = categoryDao.getAll()
    }

    @Test
    fun completesTaobaoFlashSaleFlowAcrossAllThreeConfirmationVariantsAndConsumesOnce() {
        val baseTime = 1_732_810_000_000L

        val stage0Snapshot = ScreenSnapshot(
            packageName = "com.taobao.taobao",
            className = "com.taobao.order.ConfirmOrderActivity",
            texts = listOf(
                "淘宝闪购",
                "确认订单",
                "书亦烧仙草(蔡家店) >",
                "烧仙草大杯 x1",
                "打包费 ¥1.00",
                "配送费 ¥2.00",
                "已优惠 ¥3.00",
                "实付 ¥12.66",
                "提交订单"
            ),
            capturedAtMillis = baseTime
        )
        val stage1Snapshot = ScreenSnapshot(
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
            capturedAtMillis = baseTime + 4_000L
        )

        // 变体 A：支付宝无金额无「完成」按钮的付款成功闪帧 -> 立即合成完整账单并一次性消费
        run {
            val tracker = CheckoutSessionTracker()
            tracker.recordCheckout(parser.extractPendingCheckout(stage0Snapshot)!!)
            tracker.recordCheckout(parser.extractPendingCheckout(stage1Snapshot)!!)
            assertTrue(tracker.hasActivePendingCheckout(baseTime + 7_000L))

            val flashSnapshot = ScreenSnapshot(
                packageName = "com.eg.android.AlipayGphone",
                className = "com.alipay.android.msp.ui.views.MspContainerActivity",
                texts = listOf("付款成功", "淘宝闪购"),
                capturedAtMillis = baseTime + 7_000L
            )
            val signal = parser.detectCheckoutCompletionSignal(flashSnapshot)!!
            val outcome = tracker.consumeIfConfirmed(flashSnapshot, signal, parser, aliases, accounts, categories)
            assertNotNull(outcome)
            assertEquals(ScreenPageKind.PAY_SUCCESS, outcome!!.pageKind)
            val draft = outcome.draft!!
            assertEquals(TransactionType.EXPENSE, draft.type)
            assertEquals(MoneyAmount.parseToMicros("12.66"), draft.origAmountMicros)
            assertEquals("CNY", draft.origCurrency)
            assertEquals("书亦烧仙草(蔡家店)", draft.merchant)
            assertEquals("外卖", draft.categoryName)
            assertEquals(mybankAccountId, draft.accountId)
            assertEquals("6978", draft.accountHint)
            assertEquals("SCREEN_CHECKOUT_CONFIRMED", draft.parserUsed)
            assertTrue("Expected tag 淘宝, got ${draft.tags}", draft.tags.contains("淘宝"))
            assertTrue(draft.note.contains("烧仙草大杯"))
            assertTrue(draft.note.contains("网商银行"))

            // 一次性消费：回到淘宝「支付成功 + 查看订单」不再重复产出
            assertFalse(tracker.hasActivePendingCheckout(baseTime + 8_000L))
            val bounceBackSnapshot = ScreenSnapshot(
                packageName = "com.taobao.taobao",
                className = "com.taobao.pay.PaySuccessActivity",
                texts = listOf("支付成功", "查看订单", "返回首页"),
                capturedAtMillis = baseTime + 8_000L
            )
            val bounceSignal = parser.detectCheckoutCompletionSignal(bounceBackSnapshot)!!
            assertNull(tracker.consumeIfConfirmed(bounceBackSnapshot, bounceSignal, parser, aliases, accounts, categories))
        }

        // 变体 B：跳过支付宝闪帧，直接回到淘宝「支付成功 + 查看订单」无金额页（且底层带隐藏「购物车」）
        run {
            val tracker = CheckoutSessionTracker()
            tracker.recordCheckout(parser.extractPendingCheckout(stage0Snapshot)!!)
            tracker.recordCheckout(parser.extractPendingCheckout(stage1Snapshot)!!)

            val bounceNodes = listOf(
                ScreenTextNode("购物车", isVisibleToUser = false),
                ScreenTextNode("提交订单", isVisibleToUser = false),
                ScreenTextNode("支付成功", isVisibleToUser = true),
                ScreenTextNode("查看订单", isVisibleToUser = true),
                ScreenTextNode("返回首页", isVisibleToUser = true)
            )
            val bounceSnapshot = ScreenSnapshot(
                packageName = "com.taobao.taobao",
                className = "com.taobao.pay.PaySuccessActivity",
                texts = bounceNodes.map { it.text },
                nodes = bounceNodes,
                capturedAtMillis = baseTime + 9_000L
            )
            val signal = parser.detectCheckoutCompletionSignal(bounceSnapshot)!!
            val outcome = tracker.consumeIfConfirmed(bounceSnapshot, signal, parser, aliases, accounts, categories)
            assertNotNull(outcome)
            assertEquals(ScreenPageKind.PAY_SUCCESS, outcome!!.pageKind)
            val draft = outcome.draft!!
            assertEquals(MoneyAmount.parseToMicros("12.66"), draft.origAmountMicros)
            assertEquals("书亦烧仙草(蔡家店)", draft.merchant)
            assertEquals("外卖", draft.categoryName)
            assertEquals(mybankAccountId, draft.accountId)
            assertEquals("SCREEN_CHECKOUT_CONFIRMED", draft.parserUsed)
            assertTrue(draft.tags.contains("淘宝"))
            assertFalse(tracker.hasActivePendingCheckout(baseTime + 9_500L))
        }

        // 变体 C：直接跳入淘宝闪购外卖进度首屏（等待商家接单 + 地图，无金额 + 底层隐藏「购物车」）
        run {
            val tracker = CheckoutSessionTracker()
            tracker.recordCheckout(parser.extractPendingCheckout(stage0Snapshot)!!)
            tracker.recordCheckout(parser.extractPendingCheckout(stage1Snapshot)!!)

            val mapNodes = listOf(
                ScreenTextNode("购物车", isVisibleToUser = false),
                ScreenTextNode("淘宝闪购", isVisibleToUser = true),
                ScreenTextNode("等待商家接单", isVisibleToUser = true),
                ScreenTextNode("预计21:28送达", isVisibleToUser = true),
                ScreenTextNode("催单", isVisibleToUser = true),
                ScreenTextNode("联系商家", isVisibleToUser = true),
                ScreenTextNode("取消订单", isVisibleToUser = true)
            )
            val mapSnapshot = ScreenSnapshot(
                packageName = "com.taobao.taobao",
                className = "com.taobao.order.detail.OrderDetailActivity",
                texts = mapNodes.map { it.text },
                nodes = mapNodes,
                capturedAtMillis = baseTime + 10_000L
            )
            assertFalse(parser.isExplicitUnpaidOrFailedScreen(mapSnapshot))
            val signal = parser.detectCheckoutCompletionSignal(mapSnapshot)!!
            val outcome = tracker.consumeIfConfirmed(mapSnapshot, signal, parser, aliases, accounts, categories)
            assertNotNull(outcome)
            assertEquals(ScreenPageKind.ORDER_DETAIL, outcome!!.pageKind)
            val draft = outcome.draft!!
            assertEquals(MoneyAmount.parseToMicros("12.66"), draft.origAmountMicros)
            assertEquals("书亦烧仙草(蔡家店)", draft.merchant)
            assertEquals("外卖", draft.categoryName)
            assertEquals(mybankAccountId, draft.accountId)
            assertEquals("SCREEN_CHECKOUT_CONFIRMED", draft.parserUsed)
            assertTrue(draft.tags.contains("淘宝"))
        }
    }

    @Test
    fun tracksPaymentMethodAndAmountSwitchesInAlipayCashierUsingFinalSelection() {
        val baseTime = 1_732_820_000_000L
        val tracker = CheckoutSessionTracker()

        val stage0 = parser.extractPendingCheckout(
            ScreenSnapshot(
                packageName = "com.taobao.taobao",
                className = "ConfirmOrderActivity",
                texts = listOf("淘宝闪购", "确认订单", "霸王茶姬(光环店) >", "伯牙绝弦 x1", "配送费 ¥2.00", "实付 ¥18.80", "提交订单"),
                capturedAtMillis = baseTime
            )
        )!!
        tracker.recordCheckout(stage0)

        // 先选招商银行信用卡(6688) ¥18.80
        val stage1Cmb = parser.extractPendingCheckout(
            ScreenSnapshot(
                packageName = "com.eg.android.AlipayGphone",
                className = "MspContainerActivity",
                texts = listOf("付款详情", "¥18.80", "淘宝闪购", "付款方式", "招商银行信用卡(6688)", "确认付款"),
                capturedAtMillis = baseTime + 2_000L
            )
        )!!
        tracker.recordCheckout(stage1Cmb)

        // 再切换为花呗 ¥18.80（验证旧卡尾号 6688 被清理）
        val stage1Huabei = parser.extractPendingCheckout(
            ScreenSnapshot(
                packageName = "com.eg.android.AlipayGphone",
                className = "MspContainerActivity",
                texts = listOf("付款详情", "¥18.80", "淘宝闪购", "付款方式", "花呗", "确认付款"),
                capturedAtMillis = baseTime + 4_000L
            )
        )!!
        tracker.recordCheckout(stage1Huabei)
        val afterHuabei = tracker.peekActivePendingCheckout(baseTime + 4_500L)!!
        assertEquals("花呗", afterHuabei.paymentMethodText)
        assertEquals("", afterHuabei.accountHint)

        // 最后切换为网商银行（叠加立减后 ¥17.30）
        val stage1Mybank = parser.extractPendingCheckout(
            ScreenSnapshot(
                packageName = "com.eg.android.AlipayGphone",
                className = "MspContainerActivity",
                texts = listOf("付款详情", "¥17.30", "淘宝闪购", "支付优惠", "-¥1.50", "付款方式", "网商银行", "确认付款"),
                capturedAtMillis = baseTime + 6_000L
            )
        )!!
        tracker.recordCheckout(stage1Mybank)

        // 模拟收银台弹出期间底层淘宝刷新了一次 Stage 0，绝不覆盖或降级 Stage 1
        tracker.recordCheckout(stage0.copy(capturedAtMillis = baseTime + 6_500L))
        val activeBeforeConfirm = tracker.peekActivePendingCheckout(baseTime + 7_000L)!!
        assertTrue(activeBeforeConfirm.isCashierStage)
        assertEquals("网商银行", activeBeforeConfirm.paymentMethodText)
        assertEquals(MoneyAmount.parseToMicros("17.30"), activeBeforeConfirm.origAmountMicros)

        val confirmSnapshot = ScreenSnapshot(
            packageName = "com.taobao.taobao",
            className = "PaySuccessActivity",
            texts = listOf("支付成功", "查看订单", "返回首页"),
            capturedAtMillis = baseTime + 9_000L
        )
        val signal = parser.detectCheckoutCompletionSignal(confirmSnapshot)!!
        val outcome = tracker.consumeIfConfirmed(confirmSnapshot, signal, parser, aliases, accounts, categories)
        assertNotNull(outcome)
        val draft = outcome!!.draft!!
        assertEquals(MoneyAmount.parseToMicros("17.30"), draft.origAmountMicros)
        assertEquals("霸王茶姬(光环店)", draft.merchant)
        assertEquals("外卖", draft.categoryName)
        assertEquals(mybankAccountId, draft.accountId)
        assertEquals("", draft.accountHint)

        // 若账户列表中未单独创建「花呗」账户，淘宝内嵌 MSP 选择花呗应回落到「支付宝」而非「微信零钱」
        val accountsWithoutHuabei = accounts.filterNot { it.id == huabeiAccountId }
        val aliasesWithoutHuabei = aliases.filterNot { it.accountId == huabeiAccountId }
        val embeddedTracker = CheckoutSessionTracker()
        embeddedTracker.recordCheckout(
            PendingCheckoutContext(
                sourcePackage = "com.taobao.taobao",
                merchant = "书亦烧仙草(蔡家店)",
                origAmountMicros = MoneyAmount.parseToMicros("12.66")!!,
                paymentMethodText = "花呗",
                isTakeout = true,
                capturedAtMillis = baseTime + 20_000L,
                isCashierStage = true
            )
        )
        val embeddedConfirm = confirmSnapshot.copy(capturedAtMillis = baseTime + 22_000L)
        val embeddedOutcome = embeddedTracker.consumeIfConfirmed(
            embeddedConfirm,
            signal,
            parser,
            aliasesWithoutHuabei,
            accountsWithoutHuabei,
            categories
        )
        assertNotNull(embeddedOutcome)
        assertEquals(alipayAccountId, embeddedOutcome!!.draft!!.accountId)
    }

    @Test
    fun zeroesMisfiresOnExplicitCancelDirectWeChatCaptureAndTtlExpiry() {
        val baseTime = 1_732_830_000_000L

        // 1. 取消支付退回「待付款 / 去支付」页 -> 立刻清空待确认上下文，0 误触
        run {
            val tracker = CheckoutSessionTracker()
            tracker.recordCheckout(
                PendingCheckoutContext(
                    sourcePackage = "com.eg.android.AlipayGphone",
                    merchant = "书亦烧仙草(蔡家店)",
                    origAmountMicros = MoneyAmount.parseToMicros("12.66")!!,
                    paymentMethodText = "花呗",
                    isTakeout = true,
                    capturedAtMillis = baseTime,
                    isCashierStage = true
                )
            )
            assertTrue(tracker.hasActivePendingCheckout(baseTime + 2_000L))

            val unpaidSnapshot = ScreenSnapshot(
                packageName = "com.taobao.taobao",
                className = "OrderDetailActivity",
                texts = listOf("订单详情", "待付款", "等待买家付款", "书亦烧仙草(蔡家店)", "去支付"),
                capturedAtMillis = baseTime + 3_000L
            )
            assertTrue(parser.isExplicitUnpaidOrFailedScreen(unpaidSnapshot))
            tracker.markExplicitCancelOrUnpaid(unpaidSnapshot.capturedAtMillis)
            assertFalse(tracker.hasActivePendingCheckout(baseTime + 3_500L))

            // 用户随后浏览另一笔历史已接单订单页 -> 绝不误触发
            val otherOrderSnapshot = ScreenSnapshot(
                packageName = "com.taobao.taobao",
                className = "OrderDetailActivity",
                texts = listOf("淘宝闪购", "商家已接单", "预计21:40送达", "联系商家"),
                capturedAtMillis = baseTime + 5_000L
            )
            val signal = parser.detectCheckoutCompletionSignal(otherOrderSnapshot)!!
            assertNull(tracker.consumeIfConfirmed(otherOrderSnapshot, signal, parser, aliases, accounts, categories))
        }

        // 2. 微信支付成功页直接命中单帧解析后清空状态，跳回淘宝 0 重复触发
        run {
            val tracker = CheckoutSessionTracker()
            tracker.recordCheckout(
                PendingCheckoutContext(
                    sourcePackage = "com.taobao.taobao",
                    merchant = "书亦烧仙草(蔡家店)",
                    origAmountMicros = MoneyAmount.parseToMicros("12.66")!!,
                    isTakeout = true,
                    capturedAtMillis = baseTime,
                    isCashierStage = false
                )
            )
            tracker.recordCheckout(
                PendingCheckoutContext(
                    sourcePackage = "com.tencent.mm",
                    merchant = "淘宝闪购",
                    origAmountMicros = MoneyAmount.parseToMicros("12.66")!!,
                    paymentMethodText = "零钱",
                    capturedAtMillis = baseTime + 2_000L,
                    isCashierStage = true
                )
            )
            // 微信支付成功页单帧解析成功 -> 清理状态机
            tracker.clearOnDirectCapture(MoneyAmount.parseToMicros("12.66")!!)
            assertFalse(tracker.hasActivePendingCheckout(baseTime + 3_000L))

            val backToTaobao = ScreenSnapshot(
                packageName = "com.taobao.taobao",
                className = "PaySuccessActivity",
                texts = listOf("支付成功", "查看订单", "返回首页"),
                capturedAtMillis = baseTime + 4_000L
            )
            val signal = parser.detectCheckoutCompletionSignal(backToTaobao)!!
            assertNull(tracker.consumeIfConfirmed(backToTaobao, signal, parser, aliases, accounts, categories))
        }

        // 3. Stage 1 超过 35 秒 TTL 自动失效
        run {
            val tracker = CheckoutSessionTracker()
            tracker.recordCheckout(
                PendingCheckoutContext(
                    sourcePackage = "com.eg.android.AlipayGphone",
                    merchant = "书亦烧仙草(蔡家店)",
                    origAmountMicros = MoneyAmount.parseToMicros("12.66")!!,
                    paymentMethodText = "花呗",
                    isTakeout = true,
                    capturedAtMillis = baseTime,
                    isCashierStage = true
                )
            )
            assertFalse(tracker.hasActivePendingCheckout(baseTime + 35_001L))
            val lateSnapshot = ScreenSnapshot(
                packageName = "com.taobao.taobao",
                className = "PaySuccessActivity",
                texts = listOf("支付成功", "查看订单", "返回首页"),
                capturedAtMillis = baseTime + 36_000L
            )
            val signal = parser.detectCheckoutCompletionSignal(lateSnapshot)!!
            assertNull(tracker.consumeIfConfirmed(lateSnapshot, signal, parser, aliases, accounts, categories))
        }

        // 4. 无 Stage 1 的免密 Stage 0：60 秒内且强信号放行；弱信号或超 60 秒均拦截
        run {
            val tracker = CheckoutSessionTracker()
            val stage0 = PendingCheckoutContext(
                sourcePackage = "com.taobao.taobao",
                merchant = "书亦烧仙草(蔡家店)",
                goodsSummary = "烧仙草大杯 x1",
                origAmountMicros = MoneyAmount.parseToMicros("12.66")!!,
                isTakeout = true,
                capturedAtMillis = baseTime,
                isCashierStage = false
            )
            tracker.recordCheckout(stage0)

            // 弱信号（仅「查看订单 + 返回首页」，无明确支付成功/接单文案）拦截
            val weakSnapshot = ScreenSnapshot(
                packageName = "com.taobao.taobao",
                className = "PaySuccessActivity",
                texts = listOf("淘宝闪购", "查看订单", "返回首页"),
                capturedAtMillis = baseTime + 5_000L
            )
            val weakSignal = parser.detectCheckoutCompletionSignal(weakSnapshot)!!
            assertFalse(weakSignal.isStrongPaidSignal)
            assertNull(tracker.consumeIfConfirmed(weakSnapshot, weakSignal, parser, aliases, accounts, categories))

            // 60 秒内（如 45 秒）+ 明确支付成功强信号 -> 正常免密确认
            val timelyStrongSnapshot = ScreenSnapshot(
                packageName = "com.taobao.taobao",
                className = "PaySuccessActivity",
                texts = listOf("支付成功", "查看订单", "返回首页"),
                capturedAtMillis = baseTime + 45_000L
            )
            val strongSignal = parser.detectCheckoutCompletionSignal(timelyStrongSnapshot)!!
            val outcome = tracker.consumeIfConfirmed(timelyStrongSnapshot, strongSignal, parser, aliases, accounts, categories)
            assertNotNull(outcome)
            assertEquals("书亦烧仙草(蔡家店)", outcome!!.draft!!.merchant)
            assertEquals("外卖", outcome.draft!!.categoryName)
            assertEquals(MoneyAmount.parseToMicros("12.66"), outcome.draft!!.origAmountMicros)

            // 超过 60 秒：超出 Stage 0 免密直接确认窗口（60s）
            val expiredTracker = CheckoutSessionTracker().apply { recordCheckout(stage0) }
            val expiredStrongSnapshot = timelyStrongSnapshot.copy(capturedAtMillis = baseTime + 60_001L)
            assertNull(expiredTracker.consumeIfConfirmed(expiredStrongSnapshot, strongSignal, parser, aliases, accounts, categories))
        }
    }

    @Test
    fun enforcesSingleConsumptionUnderConcurrentConfirmations() {
        val baseTime = 1_732_840_000_000L
        val tracker = CheckoutSessionTracker()
        tracker.recordCheckout(
            PendingCheckoutContext(
                sourcePackage = "com.eg.android.AlipayGphone",
                merchant = "书亦烧仙草(蔡家店)",
                origAmountMicros = MoneyAmount.parseToMicros("12.66")!!,
                paymentMethodText = "网商银行",
                isTakeout = true,
                capturedAtMillis = baseTime,
                isCashierStage = true
            )
        )
        val confirmSnapshot = ScreenSnapshot(
            packageName = "com.taobao.taobao",
            className = "PaySuccessActivity",
            texts = listOf("支付成功", "查看订单", "返回首页"),
            capturedAtMillis = baseTime + 2_000L
        )
        val signal = parser.detectCheckoutCompletionSignal(confirmSnapshot)!!

        val workers = 8
        val startLatch = CountDownLatch(1)
        val doneLatch = CountDownLatch(workers)
        val successCount = AtomicInteger(0)
        val pool = Executors.newFixedThreadPool(workers)
        try {
            repeat(workers) {
                pool.submit {
                    try {
                        startLatch.await()
                        val res = tracker.consumeIfConfirmed(confirmSnapshot, signal, parser, aliases, accounts, categories)
                        if (res != null) successCount.incrementAndGet()
                    } finally {
                        doneLatch.countDown()
                    }
                }
            }
            startLatch.countDown()
            doneLatch.await()
        } finally {
            pool.shutdownNow()
        }
        assertEquals(1, successCount.get())
        assertFalse(tracker.hasActivePendingCheckout(baseTime + 3_000L))
    }

    @Test
    fun completesTaobaoEmbeddedAlipayPopupWithIsolatedCartAndViewOrderDetailButton() {
        val baseTime = 1_732_850_000_000L
        val tracker = CheckoutSessionTracker()

        // 1. Stage 0：淘宝闪购确认订单页（含孤立购物车图标）
        val stage0Snapshot = ScreenSnapshot(
            packageName = "com.taobao.taobao",
            className = "com.taobao.order.ConfirmOrderActivity",
            texts = listOf(
                "淘宝闪购",
                "确认订单",
                "书亦烧仙草(蔡家店) >",
                "烧仙草大杯 x1",
                "打包费 ¥1.00",
                "配送费 ¥2.00",
                "实付 ¥22.50",
                "提交订单",
                "购物车"
            ),
            capturedAtMillis = baseTime
        )
        val stage0 = parser.extractPendingCheckout(stage0Snapshot)
        assertNotNull(stage0)
        assertFalse(stage0!!.isCashierStage)
        tracker.recordCheckout(stage0)

        // 2. Stage 1：淘宝同包名内嵌支付宝弹窗（含底层 提交订单/确认订单/孤立 购物车 + 上层弹窗 ¥18.50、已优惠 ¥4.00、花呗、确认付款）
        val embeddedStage1Snapshot = ScreenSnapshot(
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
            ),
            capturedAtMillis = baseTime + 3_000L
        )
        val stage1 = parser.extractPendingCheckout(embeddedStage1Snapshot)
        assertNotNull(stage1)
        assertTrue(stage1!!.isCashierStage)
        assertEquals(MoneyAmount.parseToMicros("18.50"), stage1.origAmountMicros)
        assertEquals(MoneyAmount.parseToMicros("4.00"), stage1.discountAmountMicros)
        assertEquals("花呗", stage1.paymentMethodText)
        tracker.recordCheckout(stage1)

        // 3. 付款后淘宝闪购刷新为仅含「淘宝闪购 + 点击去查看订单详情 + 底部 为你推荐 / 加入购物车」
        val postPaySnapshot = ScreenSnapshot(
            packageName = "com.taobao.taobao",
            className = "com.taobao.order.PayResultActivity",
            texts = listOf(
                "淘宝闪购",
                "点击去查看订单详情",
                "购物车",
                "为你推荐",
                "蜜雪冰城(观音桥店)",
                "¥12.00",
                "加入购物车"
            ),
            capturedAtMillis = baseTime + 7_000L
        )
        // 无活跃会话时单帧不独立落账
        assertEquals(ScreenPageKind.UNKNOWN, parser.parse(postPaySnapshot, aliases, accounts, categories).pageKind)

        val signal = parser.detectCheckoutCompletionSignal(postPaySnapshot)
        assertNotNull(signal)
        assertTrue(signal!!.isStrongPaidSignal)
        assertEquals(ScreenPageKind.PAY_SUCCESS, signal.pageKind)

        val outcome = tracker.consumeIfConfirmed(postPaySnapshot, signal, parser, aliases, accounts, categories)
        assertNotNull(outcome)
        val draft = outcome!!.draft!!
        assertEquals(TransactionType.EXPENSE, draft.type)
        assertEquals(MoneyAmount.parseToMicros("18.50"), draft.origAmountMicros)
        assertEquals("书亦烧仙草(蔡家店)", draft.merchant)
        assertEquals("外卖", draft.categoryName)
        assertEquals(huabeiAccountId, draft.accountId)
        assertEquals("SCREEN_CHECKOUT_CONFIRMED", draft.parserUsed)
        assertTrue(draft.tags.contains("淘宝"))
        assertTrue("Expected goods in note, got: ${draft.note}", draft.note.contains("烧仙草大杯"))
        assertTrue("Expected 花呗 in note, got: ${draft.note}", draft.note.contains("花呗"))
        assertTrue("Expected 已优惠4.00 in note, got: ${draft.note}", draft.note.contains("已优惠4.00"))

        // 一次性消费验证：重复触发不再落账
        assertFalse(tracker.hasActivePendingCheckout(baseTime + 7_500L))
        assertNull(tracker.consumeIfConfirmed(postPaySnapshot.copy(capturedAtMillis = baseTime + 8_000L), signal, parser, aliases, accounts, categories))
    }

    @Test
    fun fallsBackSafelyOnStage0After25SecondsWhenCashierBlockedByFlagSecure() {
        val baseTime = 1_732_860_000_000L
        val tracker = CheckoutSessionTracker()

        val stage0Snapshot = ScreenSnapshot(
            packageName = "com.taobao.taobao",
            className = "com.taobao.order.ConfirmOrderActivity",
            texts = listOf(
                "淘宝闪购",
                "确认订单",
                "书亦烧仙草(蔡家店) >",
                "烧仙草大杯 x1",
                "打包费 ¥1.00",
                "配送费 ¥2.00",
                "已优惠 ¥4.00",
                "实付 ¥18.50",
                "提交订单"
            ),
            capturedAtMillis = baseTime
        )
        val stage0 = parser.extractPendingCheckout(stage0Snapshot)!!
        assertFalse(stage0.isCashierStage)
        tracker.recordCheckout(stage0)

        // 模拟支付宝收银台受 FLAG_SECURE 限制无 Stage 1，25 秒后回到仅含「点击去查看订单详情」的淘宝闪购页
        val returnSnapshot = ScreenSnapshot(
            packageName = "com.taobao.taobao",
            className = "com.taobao.order.PayResultActivity",
            texts = listOf(
                "淘宝闪购",
                "点击去查看订单详情",
                "为你推荐",
                "爆款零食大礼包",
                "¥29.90",
                "加入购物车"
            ),
            capturedAtMillis = baseTime + 25_000L
        )
        val signal = parser.detectCheckoutCompletionSignal(returnSnapshot)
        assertNotNull(signal)
        assertTrue(signal!!.isStrongPaidSignal)

        val outcome = tracker.consumeIfConfirmed(returnSnapshot, signal, parser, aliases, accounts, categories)
        assertNotNull(outcome)
        val draft = outcome!!.draft!!
        assertEquals(MoneyAmount.parseToMicros("18.50"), draft.origAmountMicros)
        assertEquals("书亦烧仙草(蔡家店)", draft.merchant)
        assertEquals("外卖", draft.categoryName)
        assertEquals("SCREEN_CHECKOUT_CONFIRMED", draft.parserUsed)
        assertTrue(draft.note.contains("烧仙草大杯"))
        assertTrue(draft.note.contains("已优惠4.00"))

        // 一次性消费且不再重复
        assertFalse(tracker.hasActivePendingCheckout(baseTime + 25_500L))
        assertNull(tracker.consumeIfConfirmed(returnSnapshot.copy(capturedAtMillis = baseTime + 26_000L), signal, parser, aliases, accounts, categories))
    }

    @Test
    fun blocksRealCartProductDetailUnpaidAndCancelledPagesWithZeroMisfires() {
        val baseTime = 1_732_870_000_000L

        val activeStage1 = PendingCheckoutContext(
            sourcePackage = "com.taobao.taobao",
            merchant = "书亦烧仙草(蔡家店)",
            origAmountMicros = MoneyAmount.parseToMicros("18.50")!!,
            paymentMethodText = "花呗",
            isTakeout = true,
            capturedAtMillis = baseTime,
            isCashierStage = true
        )

        // 1. 真实淘宝购物车页（购物车 + 全选 + 去结算）
        val cartSnapshot = ScreenSnapshot(
            packageName = "com.taobao.taobao",
            className = "com.taobao.cart.CartActivity",
            texts = listOf("购物车", "全选", "管理", "书亦烧仙草(蔡家店)", "实付 ¥18.50", "去结算"),
            capturedAtMillis = baseTime + 2_000L
        )
        assertNull(parser.extractPendingCheckout(cartSnapshot))
        assertNull(parser.detectCheckoutCompletionSignal(cartSnapshot))
        assertEquals(ScreenPageKind.UNKNOWN, parser.parse(cartSnapshot, aliases, accounts, categories).pageKind)

        // 2. 商品详情页（加入购物车 + 立即购买）
        val productSnapshot = ScreenSnapshot(
            packageName = "com.taobao.taobao",
            className = "com.taobao.detail.ProductDetailActivity",
            texts = listOf("书亦烧仙草团购券", "¥18.50", "加入购物车", "立即购买", "点击去查看订单详情"),
            capturedAtMillis = baseTime + 3_000L
        )
        assertNull(parser.extractPendingCheckout(productSnapshot))
        assertNull(parser.detectCheckoutCompletionSignal(productSnapshot))
        assertEquals(ScreenPageKind.UNKNOWN, parser.parse(productSnapshot, aliases, accounts, categories).pageKind)

        // 3. 待付款页（待付款 + 查看订单详情）-> 立即清空追踪状态，0 误触
        val unpaidTracker = CheckoutSessionTracker().apply { recordCheckout(activeStage1) }
        val unpaidSnapshot = ScreenSnapshot(
            packageName = "com.taobao.taobao",
            className = "com.taobao.order.OrderDetailActivity",
            texts = listOf("待付款", "查看订单详情", "书亦烧仙草(蔡家店)", "实付 ¥18.50"),
            capturedAtMillis = baseTime + 4_000L
        )
        assertTrue(parser.isExplicitUnpaidOrFailedScreen(unpaidSnapshot))
        unpaidTracker.markExplicitCancelOrUnpaid(unpaidSnapshot.capturedAtMillis)
        assertFalse(unpaidTracker.hasActivePendingCheckout(baseTime + 4_500L))
        assertNull(parser.detectCheckoutCompletionSignal(unpaidSnapshot))
        assertEquals(ScreenPageKind.UNKNOWN, parser.parse(unpaidSnapshot, aliases, accounts, categories).pageKind)

        // 4. 取消支付退回页（支付失败 / 已取消）-> 立即清空追踪状态，0 误触
        for (failedText in listOf("支付失败", "已取消")) {
            val failedTracker = CheckoutSessionTracker().apply { recordCheckout(activeStage1) }
            val failedSnapshot = ScreenSnapshot(
                packageName = "com.taobao.taobao",
                className = "com.taobao.pay.PayResultActivity",
                texts = listOf(failedText, "查看订单详情", "¥18.50"),
                capturedAtMillis = baseTime + 5_000L
            )
            assertNull(parser.extractPendingCheckout(failedSnapshot))
            assertTrue(parser.isExplicitUnpaidOrFailedScreen(failedSnapshot))
            failedTracker.markExplicitCancelOrUnpaid(failedSnapshot.capturedAtMillis)
            assertFalse(failedTracker.hasActivePendingCheckout(baseTime + 5_500L))
            assertNull(parser.detectCheckoutCompletionSignal(failedSnapshot))
            assertEquals(ScreenPageKind.UNKNOWN, parser.parse(failedSnapshot, aliases, accounts, categories).pageKind)
        }
    }

    @Test
    fun completesReal28LineTaobaoEmbeddedMspFlowChannelSwitchesAndFlashSaleBounceBack() {
        val baseTime = 1_732_880_000_000L

        val stage0Snapshot = ScreenSnapshot(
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
            ),
            capturedAtMillis = baseTime
        )
        val stage0 = parser.extractPendingCheckout(stage0Snapshot)
        assertNotNull(stage0)
        assertFalse(stage0!!.isCashierStage)
        assertEquals("书亦烧仙草(蔡家店)", stage0.merchant)

        val real28LineMsp = ScreenSnapshot(
            packageName = "com.taobao.taobao",
            className = "com.alipay.android.msp.ui.views.MspContainerActivity",
            texts = listOf(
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
            ),
            capturedAtMillis = baseTime + 3_000L
        )
        val stage1Mybank = parser.extractPendingCheckout(real28LineMsp)!!
        assertTrue(stage1Mybank.isCashierStage)
        assertEquals(MoneyAmount.parseToMicros("17.76"), stage1Mybank.origAmountMicros)
        assertEquals(MoneyAmount.parseToMicros("0.02"), stage1Mybank.discountAmountMicros)
        assertEquals("网商银行储蓄卡(6978)", stage1Mybank.paymentMethodText)
        assertEquals("6978", stage1Mybank.accountHint)
        assertFalse(stage1Mybank.merchant.contains("使用密码"))

        val flashBounceBack = ScreenSnapshot(
            packageName = "com.taobao.taobao",
            className = "com.taobao.order.PayResultActivity",
            texts = listOf(
                "淘宝闪购",
                "点击去查看订单详情",
                "为你推荐",
                "蜜雪冰城(观音桥店)",
                "¥12.00",
                "加入购物车"
            ),
            capturedAtMillis = baseTime + 7_000L
        )
        val bounceSignal = parser.detectCheckoutCompletionSignal(flashBounceBack)!!
        assertTrue(bounceSignal.isStrongPaidSignal)
        assertNull(bounceSignal.confirmedAmountMicros)

        // 1. 直接以默认选中的 网商银行储蓄卡(6978) 付款并跳回「点击去查看订单详情」成功落账
        run {
            val tracker = CheckoutSessionTracker()
            tracker.recordCheckout(stage0)
            tracker.recordCheckout(stage1Mybank)

            val outcome = tracker.consumeIfConfirmed(flashBounceBack, bounceSignal, parser, aliases, accounts, categories)
            assertNotNull(outcome)
            val draft = outcome!!.draft!!
            assertEquals(MoneyAmount.parseToMicros("17.76"), draft.origAmountMicros)
            assertEquals("书亦烧仙草(蔡家店)", draft.merchant)
            assertEquals("外卖", draft.categoryName)
            assertEquals(mybankAccountId, draft.accountId)
            assertEquals("6978", draft.accountHint)
            assertEquals("SCREEN_CHECKOUT_CONFIRMED", draft.parserUsed)
            assertTrue(draft.note.contains("烧仙草大杯"))
            assertTrue(draft.note.contains("网商银行储蓄卡(6978)"))
            assertTrue(draft.note.contains("已优惠0.02"))
            assertFalse(draft.note.contains("已优惠2.00"))
            assertFalse(tracker.hasActivePendingCheckout(baseTime + 7_500L))
        }

        // 2. 切换选中花呗后跳回淘宝闪购「点击去查看订单详情」成功落账
        run {
            val tracker = CheckoutSessionTracker()
            tracker.recordCheckout(stage0)
            tracker.recordCheckout(stage1Mybank)

            val switchToHuabei = parser.extractPendingCheckout(
                ScreenSnapshot(
                    packageName = "com.taobao.taobao",
                    className = "com.alipay.android.msp.ui.views.MspContainerActivity",
                    texts = listOf(
                        "关闭",
                        "使用密码",
                        "支付金额15.78元",
                        "订单金额", "¥ 17.78",
                        "未选中,网商银行储蓄卡,尾号(6978),支付渠道说明内容: 银行卡渠道,标签信息: 福利金抵0.02元,",
                        "网商银行储蓄卡", "(6978)",
                        "已选中,花呗,支付渠道说明内容: 信贷 | 由中信信托信用购提供服务渠道,标签信息: 立减2.00元,",
                        "花呗", "立减2.00元",
                        "未选中,招商银行信用卡,尾号(9299),支付渠道说明内容: 银行卡渠道",
                        "招商银行信用卡", "(9299)",
                        "查看全部",
                        "付款,付款金额15.78元人民币",
                        "付款"
                    ),
                    capturedAtMillis = baseTime + 5_000L
                )
            )!!
            assertEquals("花呗", switchToHuabei.paymentMethodText)
            assertEquals("", switchToHuabei.accountHint)
            assertEquals(MoneyAmount.parseToMicros("2.00"), switchToHuabei.discountAmountMicros)
            tracker.recordCheckout(switchToHuabei)

            val outcome = tracker.consumeIfConfirmed(flashBounceBack, bounceSignal, parser, aliases, accounts, categories)
            assertNotNull(outcome)
            val draft = outcome!!.draft!!
            assertEquals(MoneyAmount.parseToMicros("15.78"), draft.origAmountMicros)
            assertEquals(huabeiAccountId, draft.accountId)
            assertEquals("", draft.accountHint)
            assertTrue(draft.note.contains("花呗"))
            assertTrue(draft.note.contains("已优惠2.00"))
        }

        // 3. 切换选中招商银行信用卡(9299) 后跳回淘宝闪购「点击去查看订单详情」成功落账
        run {
            val cmb9299Id = (accounts.maxOfOrNull { it.id } ?: 100L) + 1L
            val accountsWith9299 = accounts + AccountEntity(
                id = cmb9299Id,
                name = "招商信用卡9299",
                groupType = AccountGroup.CREDIT,
                currencyCode = "CNY"
            )
            val aliasesWith9299 = aliases + AccountAliasEntity(
                id = (aliases.maxOfOrNull { it.id } ?: 100L) + 1L,
                accountId = cmb9299Id,
                matchType = AliasMatchType.CARD_LAST4,
                pattern = "9299",
                priority = 95
            )
            val tracker = CheckoutSessionTracker()
            tracker.recordCheckout(stage0)
            tracker.recordCheckout(stage1Mybank)

            val switchToCmb9299 = parser.extractPendingCheckout(
                ScreenSnapshot(
                    packageName = "com.taobao.taobao",
                    className = "com.alipay.android.msp.ui.views.MspContainerActivity",
                    texts = listOf(
                        "关闭",
                        "使用密码",
                        "支付金额17.78元",
                        "订单金额", "¥ 17.78",
                        "未选中,网商银行储蓄卡,尾号(6978),支付渠道说明内容: 银行卡渠道",
                        "未选中,花呗,支付渠道说明内容: 信贷 | 由中信信托信用购提供服务渠道,标签信息: 立减2.00元,",
                        "已选中,招商银行信用卡,尾号(9299),支付渠道说明内容: 银行卡渠道",
                        "招商银行信用卡", "(9299)",
                        "银行卡",
                        "查看全部",
                        "付款,付款金额17.78元人民币",
                        "付款"
                    ),
                    capturedAtMillis = baseTime + 5_500L
                )
            )!!
            assertEquals("招商银行信用卡(9299)", switchToCmb9299.paymentMethodText)
            assertEquals("9299", switchToCmb9299.accountHint)
            tracker.recordCheckout(switchToCmb9299)

            val outcome = tracker.consumeIfConfirmed(
                flashBounceBack,
                bounceSignal,
                parser,
                aliasesWith9299,
                accountsWith9299,
                categories
            )
            assertNotNull(outcome)
            val draft = outcome!!.draft!!
            assertEquals(MoneyAmount.parseToMicros("17.78"), draft.origAmountMicros)
            assertEquals(cmb9299Id, draft.accountId)
            assertEquals("9299", draft.accountHint)
            assertTrue(draft.note.contains("招商银行信用卡(9299)"))
        }

        // 4. ORDER_DETAIL 页面若展示渠道优惠前金额 17.78，而 Stage 1 已采集 17.76 且含渠道优惠 0.02，保留 Stage 1 实付 17.76
        run {
            val tracker = CheckoutSessionTracker()
            tracker.recordCheckout(stage0)
            tracker.recordCheckout(stage1Mybank)

            val orderDetailPreDiscount = ScreenSnapshot(
                packageName = "com.taobao.taobao",
                className = "com.taobao.order.detail.OrderDetailActivity",
                texts = listOf(
                    "淘宝闪购",
                    "等待商家接单",
                    "预计21:28送达",
                    "书亦烧仙草(蔡家店)",
                    "实付 ¥17.78",
                    "取消订单"
                ),
                capturedAtMillis = baseTime + 8_000L
            )
            val detailSignal = parser.detectCheckoutCompletionSignal(orderDetailPreDiscount)!!
            assertEquals(ScreenPageKind.ORDER_DETAIL, detailSignal.pageKind)
            assertEquals(MoneyAmount.parseToMicros("17.78"), detailSignal.confirmedAmountMicros)

            val outcome = tracker.consumeIfConfirmed(orderDetailPreDiscount, detailSignal, parser, aliases, accounts, categories)
            assertNotNull(outcome)
            assertEquals(MoneyAmount.parseToMicros("17.76"), outcome!!.draft!!.origAmountMicros)
        }
    }

    @Test
    fun fixesPinduoduoWeChatPayAmountPriorityMerchantStopWordAndAddressCountdownNote() {
        val baseTime = 1_732_890_000_000L
        val wechatAccountId = accounts.first { it.name == "微信零钱" }.id
        val tracker = CheckoutSessionTracker()

        // 1. Stage 0：拼多多确认订单页（含无省市区前缀地址、包邮/发货/倒计时与孤立冒号）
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
            ),
            capturedAtMillis = baseTime
        )
        val stage0 = parser.extractPendingCheckout(pddStage0Snapshot)!!
        assertFalse(stage0.isCashierStage)
        assertEquals("拼多多", stage0.merchant)
        assertEquals("", stage0.goodsSummary)
        assertEquals(MoneyAmount.parseToMicros("1.35"), stage0.discountAmountMicros)
        tracker.recordCheckout(stage0)

        // 2. Stage 1：微信支付弹窗含「使用密码」且误采 ¥7.00
        val wechatStage1Snapshot = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.plugin.wallet_core.ui.WalletPayUI",
            texts = listOf(
                "使用密码",
                "拼多多",
                "确认付款 ¥7.00",
                "零钱"
            ),
            capturedAtMillis = baseTime + 3_000L
        )
        val stage1 = parser.extractPendingCheckout(wechatStage1Snapshot)!!
        assertTrue(stage1.isCashierStage)
        assertEquals(MoneyAmount.parseToMicros("7.00"), stage1.origAmountMicros)
        assertFalse("Stage 1 merchant must not be 使用密码, got ${stage1.merchant}", stage1.merchant.contains("使用密码"))
        tracker.recordCheckout(stage1)

        // 3. 微信支付成功页（支付成功 / 拼多多 / ¥7.67，无「完成」按钮触发 SCREEN_CHECKOUT_CONFIRMED）
        val wechatPaySuccess = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.plugin.wallet_core.ui.WalletPaidSuccessUI",
            texts = listOf("支付成功", "拼多多", "¥7.67"),
            capturedAtMillis = baseTime + 6_000L
        )
        val signal = parser.detectCheckoutCompletionSignal(wechatPaySuccess)
        assertNotNull(signal)
        assertEquals(ScreenPageKind.PAY_SUCCESS, signal!!.pageKind)
        assertEquals(MoneyAmount.parseToMicros("7.67"), signal.confirmedAmountMicros)

        val outcome = tracker.consumeIfConfirmed(wechatPaySuccess, signal, parser, aliases, accounts, categories)
        assertNotNull(outcome)
        val draft = outcome!!.draft!!
        assertEquals(MoneyAmount.parseToMicros("7.67"), draft.origAmountMicros)
        assertEquals("拼多多", draft.merchant)
        assertEquals(wechatAccountId, draft.accountId)
        assertEquals("SCREEN_CHECKOUT_CONFIRMED", draft.parserUsed)
        assertTrue("Expected tag 拼多多, got ${draft.tags}", draft.tags.contains("拼多多"))
        assertTrue("Expected discount in note, got ${draft.note}", draft.note.contains("已优惠1.35"))
        assertFalse("Note leaked address: ${draft.note}", draft.note.contains("蔡顺路"))
        assertFalse("Note leaked address: ${draft.note}", draft.note.contains("两江名居"))
        assertFalse("Note leaked shipping: ${draft.note}", draft.note.contains("已包邮"))
        assertFalse("Note leaked countdown: ${draft.note}", draft.note.contains("最后1小时"))
        assertFalse("Note leaked isolated colon: ${draft.note}", draft.note.contains(":"))
    }

    @Test
    fun confirmsTaobaoEmbeddedMspStage1ViaOngoingNotificationAndHyperOsFocusParam() {
        val baseTime = 1_732_900_000_000L

        val realLogMspSnapshot = ScreenSnapshot(
            packageName = "com.taobao.taobao",
            className = "com.alipay.android.msp.ui.views.MspContainerActivity",
            texts = listOf(
                "关闭",
                "使用密码",
                "支付金额15.09元",
                "账号,151******48",
                "账号",
                "151******48",
                "订单金额,¥ 15.10",
                "订单金额",
                "¥ 15.10",
                "已选中,福利金100可抵¥0.01,",
                "福利金100可抵¥0.01",
                "已选中,网商银行储蓄卡,尾号(6978),支付渠道说明内容: 银行卡渠道,标签信息: 福利金抵0.01元,",
                "网商银行储蓄卡",
                "(6978)",
                "福利金抵0.01元",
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
                "付款,付款金额15.09元人民币",
                "付款"
            ),
            capturedAtMillis = baseTime
        )
        val stage1 = parser.extractPendingCheckout(realLogMspSnapshot)!!
        assertTrue(stage1.isCashierStage)
        assertEquals(MoneyAmount.parseToMicros("15.09"), stage1.origAmountMicros)
        assertEquals(MoneyAmount.parseToMicros("0.01"), stage1.discountAmountMicros)
        assertEquals("网商银行储蓄卡(6978)", stage1.paymentMethodText)
        assertEquals("6978", stage1.accountHint)

        // 跳回 TMSActivity 4 节点黑盒快照 -> 必须不识别出完成信号
        val tmsBlackboxSnapshot = ScreenSnapshot(
            packageName = "com.taobao.taobao",
            className = "com.taobao.themis.container.app.TMSActivity",
            texts = listOf("返回", "更多_细11 按钮", "ꁭ", "11"),
            capturedAtMillis = baseTime + 4_000L
        )
        assertNull(parser.detectCheckoutCompletionSignal(tmsBlackboxSnapshot))

        // 场景 A：淘宝常驻实时通知「淘宝闪购 / 商家已接单，预计19:40送达」
        run {
            val tracker = CheckoutSessionTracker()
            tracker.recordCheckout(stage1)
            assertNull(parser.detectCheckoutCompletionSignal(tmsBlackboxSnapshot))
            val activePending = tracker.peekActivePendingCheckout(baseTime + 8_000L)!!
            assertTrue(CheckoutNotificationConfirmHelper.isEligibleStage1FulfillmentPackage("com.taobao.taobao", activePending))

            val confirmSnapshot = CheckoutNotificationConfirmHelper.buildFulfillmentConfirmationSnapshot(
                pkg = "com.taobao.taobao",
                title = "淘宝闪购",
                content = "商家已接单，预计19:40送达",
                focusTexts = emptyList(),
                timestampMillis = baseTime + 8_000L
            )
            assertNotNull(confirmSnapshot)
            val signal = CheckoutNotificationConfirmHelper.resolveNotificationCompletionSignal(confirmSnapshot!!, parser)
            assertNotNull(signal)
            assertEquals(ScreenPageKind.ORDER_DETAIL, signal!!.pageKind)
            assertTrue(signal.isTakeout)
            assertTrue(signal.isStrongPaidSignal)

            val outcome = tracker.consumeIfConfirmed(confirmSnapshot, signal, parser, aliases, accounts, categories)
            assertNotNull(outcome)
            val draft = outcome!!.draft!!
            assertEquals(MoneyAmount.parseToMicros("15.09"), draft.origAmountMicros)
            assertEquals(mybankAccountId, draft.accountId)
            assertEquals("6978", draft.accountHint)
            assertEquals("外卖", draft.categoryName)
            assertTrue("Expected tag 淘宝, got ${draft.tags}", draft.tags.contains("淘宝"))
            assertTrue(draft.note.contains("网商银行储蓄卡(6978)"))
            assertTrue(draft.note.contains("已优惠0.01"))
            assertFalse(draft.note.contains("已优惠2.00"))

            // 一次性消费：清空 Stage 1，二次触发返回 null
            assertFalse(tracker.hasActivePendingCheckout(baseTime + 8_500L))
            assertNull(
                tracker.consumeIfConfirmed(
                    confirmSnapshot.copy(capturedAtMillis = baseTime + 9_000L),
                    signal,
                    parser,
                    aliases,
                    accounts,
                    categories
                )
            )
        }

        // 场景 B：澎湃超级岛 miui.focus.param JSON（含颜色/Scheme/res:/纯数字过滤与「正在配送」「19:40送达」提取）
        run {
            val tracker = CheckoutSessionTracker()
            tracker.recordCheckout(stage1)
            val activePending = tracker.peekActivePendingCheckout(baseTime + 10_000L)!!
            assertTrue(CheckoutNotificationConfirmHelper.isEligibleStage1FulfillmentPackage("com.taobao.taobao", activePending))

            val focusParam = """
                {
                  "param_v2": {
                    "business": "taobao_flash",
                    "protocol": 1,
                    "colorTitle": "#FF5500",
                    "pic": "res:ic_rider",
                    "badge": "rider_badge.png",
                    "progress": "60",
                    "actionIntent": "tbopen://m.taobao.com/wm/order?id=12345",
                    "webFallback": "https://h5.m.taobao.com/wm/order",
                    "alipayLink": "alipays://platformapi/startapp",
                    "wechatLink": "weixin://dl/business",
                    "longGarbage": "${"a".repeat(90)}",
                    "baseInfo": {
                      "title": "正在配送",
                      "content": "19:40送达"
                    },
                    "highlights": [
                      "正在配送",
                      "19:40送达"
                    ]
                  }
                }
            """.trimIndent()
            val focusTexts = CheckoutNotificationConfirmHelper.extractHyperOsFocusTexts(focusParam)
            assertEquals(listOf("正在配送", "19:40送达"), focusTexts)
            assertTrue(CheckoutNotificationConfirmHelper.extractHyperOsFocusTexts("{not-json").isEmpty())

            val confirmSnapshot = CheckoutNotificationConfirmHelper.buildFulfillmentConfirmationSnapshot(
                pkg = "com.taobao.taobao",
                title = "",
                content = "",
                focusTexts = focusTexts,
                timestampMillis = baseTime + 10_000L
            )
            assertNotNull(confirmSnapshot)
            val signal = CheckoutNotificationConfirmHelper.resolveNotificationCompletionSignal(confirmSnapshot!!, parser)
            assertNotNull(signal)
            assertEquals(ScreenPageKind.ORDER_DETAIL, signal!!.pageKind)
            assertTrue(signal.isTakeout)
            assertFalse("ETA must not leak as merchantHint: ${signal.merchantHint}", signal.merchantHint.contains("19:40"))

            val outcome = tracker.consumeIfConfirmed(confirmSnapshot, signal, parser, aliases, accounts, categories)
            assertNotNull(outcome)
            val draft = outcome!!.draft!!
            assertEquals(MoneyAmount.parseToMicros("15.09"), draft.origAmountMicros)
            assertEquals(mybankAccountId, draft.accountId)
            assertEquals("6978", draft.accountHint)
            assertEquals("外卖", draft.categoryName)
            assertTrue("Expected tag 淘宝, got ${draft.tags}", draft.tags.contains("淘宝"))
            assertFalse("ETA must not leak as merchant: ${draft.merchant}", draft.merchant.contains("19:40"))
            assertFalse(tracker.hasActivePendingCheckout(baseTime + 10_500L))
        }
    }

    @Test
    fun extractsHyperOsFocusMerchantWithoutMetadataTokensAndHandlesEtaBeforeStoreName() {
        val baseTime = 1_732_905_000_000L

        // a) 真实模拟器澎湃超级岛 miui.focus.param 载荷：剥离 scene/template/protocol 元数据与小写协议词，提取真实店铺名
        val emulatorFocusParam = """
            {"scene":"takeout","template":"progress","protocol":"v2","ticker":"19:40送达","title":"正在配送","subTitle":"淘宝闪购·霸王茶姬"}
        """.trimIndent()
        val focusTexts = CheckoutNotificationConfirmHelper.extractHyperOsFocusTexts(emulatorFocusParam)
        assertFalse(focusTexts.contains("takeout"))
        assertFalse(focusTexts.contains("progress"))
        assertFalse(focusTexts.contains("v2"))
        assertTrue(focusTexts.contains("正在配送"))
        assertTrue(focusTexts.contains("19:40送达"))
        assertTrue(focusTexts.contains("淘宝闪购·霸王茶姬"))

        val confirmSnapshot = CheckoutNotificationConfirmHelper.buildFulfillmentConfirmationSnapshot(
            pkg = "com.taobao.taobao",
            title = "",
            content = "",
            focusTexts = focusTexts,
            timestampMillis = baseTime + 6_000L
        )!!
        val signal = CheckoutNotificationConfirmHelper.resolveNotificationCompletionSignal(confirmSnapshot, parser)!!
        assertEquals("淘宝闪购·霸王茶姬", signal.merchantHint)

        // ETA / 状态行排在店铺名之前，以及 parserSignal == null 兜底分支，均应回退提取干净店铺名
        val etaFirstOrderVariants = listOf(
            listOf("正在配送", "19:40送达", "淘宝闪购·霸王茶姬"),
            listOf("19:40送达", "正在配送", "淘宝闪购·霸王茶姬")
        )
        for (variant in etaFirstOrderVariants) {
            val variantSnap = CheckoutNotificationConfirmHelper.buildFulfillmentConfirmationSnapshot(
                pkg = "com.taobao.taobao",
                title = "",
                content = "",
                focusTexts = variant,
                timestampMillis = baseTime + 6_500L
            )!!
            val variantSignal = CheckoutNotificationConfirmHelper.resolveNotificationCompletionSignal(variantSnap, parser)!!
            assertEquals("淘宝闪购·霸王茶姬", variantSignal.merchantHint)
        }
        val fallbackOnlySnap = CheckoutNotificationConfirmHelper.buildFulfillmentConfirmationSnapshot(
            pkg = "com.taobao.taobao",
            title = "",
            content = "配送中",
            focusTexts = listOf("19:40送达", "淘宝闪购·霸王茶姬"),
            timestampMillis = baseTime + 6_800L
        )!!
        val fallbackSignal = CheckoutNotificationConfirmHelper.resolveNotificationCompletionSignal(fallbackOnlySnap, parser)!!
        assertEquals("淘宝闪购·霸王茶姬", fallbackSignal.merchantHint)

        for (stage1Merchant in listOf("mock_taobao", "淘宝闪购")) {
            val tracker = CheckoutSessionTracker()
            tracker.recordCheckout(
                PendingCheckoutContext(
                    sourcePackage = "com.taobao.taobao",
                    merchant = stage1Merchant,
                    origAmountMicros = MoneyAmount.parseToMicros("15.09")!!,
                    paymentMethodText = "网商银行储蓄卡(6978)",
                    accountHint = "6978",
                    isTakeout = true,
                    capturedAtMillis = baseTime,
                    isCashierStage = true
                )
            )
            val outcome = tracker.consumeIfConfirmed(confirmSnapshot, signal, parser, aliases, accounts, categories)
            assertNotNull(outcome)
            val draft = outcome!!.draft!!
            assertEquals("淘宝闪购·霸王茶姬", draft.merchant)
            assertEquals(MoneyAmount.parseToMicros("15.09"), draft.origAmountMicros)
            assertEquals(mybankAccountId, draft.accountId)
            assertEquals("6978", draft.accountHint)
            assertEquals("外卖", draft.categoryName)
            assertTrue("Expected tag 淘宝, got ${draft.tags}", draft.tags.contains("淘宝"))
        }

        // b) 英文/中英混合真实品牌名不得被小写 token 过滤，同时小写协议枚举与忽略键子树应被剔除，shopName/merchantName/storeName 保留
        val starbucksFocus = CheckoutNotificationConfirmHelper.extractHyperOsFocusTexts(
            """{"scene":"takeout","mode":"delivery","style":"capsule","type":"island","category":"food","channel":"express","status":"normal","iconUrl":"https://img.example/a.png","titleColor":"#FF0000","ticker":"19:40送达","title":"正在配送","subTitle":"Starbucks 星巴克"}"""
        )
        assertTrue(starbucksFocus.contains("Starbucks 星巴克"))
        assertFalse(starbucksFocus.any { it in setOf("takeout", "delivery", "capsule", "island", "food", "express", "normal") })
        val starbucksSnap = CheckoutNotificationConfirmHelper.buildFulfillmentConfirmationSnapshot(
            pkg = "com.taobao.taobao",
            title = "",
            content = "",
            focusTexts = starbucksFocus,
            timestampMillis = baseTime + 7_000L
        )!!
        assertEquals(
            "Starbucks 星巴克",
            CheckoutNotificationConfirmHelper.resolveNotificationCompletionSignal(starbucksSnap, parser)!!.merchantHint
        )

        val kfcFocus = CheckoutNotificationConfirmHelper.extractHyperOsFocusTexts(
            """{"scene":"takeout","template":"progress","protocol":"v2","ticker":"19:40送达","title":"正在配送","subTitle":"KFC"}"""
        )
        assertTrue(kfcFocus.contains("KFC"))
        val kfcSnap = CheckoutNotificationConfirmHelper.buildFulfillmentConfirmationSnapshot(
            pkg = "com.taobao.taobao",
            title = "",
            content = "",
            focusTexts = kfcFocus,
            timestampMillis = baseTime + 7_200L
        )!!
        assertEquals(
            "KFC",
            CheckoutNotificationConfirmHelper.resolveNotificationCompletionSignal(kfcSnap, parser)!!.merchantHint
        )

        val luckinFocus = CheckoutNotificationConfirmHelper.extractHyperOsFocusTexts(
            """{"scene":"takeout","title":"正在配送","ticker":"19:40送达","shopName":"luckin coffee"}"""
        )
        assertTrue(luckinFocus.contains("luckin coffee"))
        val luckinSnap = CheckoutNotificationConfirmHelper.buildFulfillmentConfirmationSnapshot(
            pkg = "com.taobao.taobao",
            title = "",
            content = "",
            focusTexts = luckinFocus,
            timestampMillis = baseTime + 7_400L
        )!!
        assertEquals(
            "luckin coffee",
            CheckoutNotificationConfirmHelper.resolveNotificationCompletionSignal(luckinSnap, parser)!!.merchantHint
        )

        // 泛化平台通知标题「淘宝闪购」+「商家已接单，预计19:40送达」必须产出空 merchantHint，保留 Stage 1 真实门店
        val genericTitleSnap = CheckoutNotificationConfirmHelper.buildFulfillmentConfirmationSnapshot(
            pkg = "com.taobao.taobao",
            title = "淘宝闪购",
            content = "商家已接单，预计19:40送达",
            focusTexts = emptyList(),
            timestampMillis = baseTime + 8_000L
        )!!
        val genericTitleSignal = CheckoutNotificationConfirmHelper.resolveNotificationCompletionSignal(genericTitleSnap, parser)!!
        assertEquals("", genericTitleSignal.merchantHint)

        val trackerPreserveStage1 = CheckoutSessionTracker()
        trackerPreserveStage1.recordCheckout(
            PendingCheckoutContext(
                sourcePackage = "com.taobao.taobao",
                merchant = "书亦烧仙草(蔡家店)",
                origAmountMicros = MoneyAmount.parseToMicros("15.09")!!,
                paymentMethodText = "网商银行储蓄卡(6978)",
                accountHint = "6978",
                isTakeout = true,
                capturedAtMillis = baseTime,
                isCashierStage = true
            )
        )
        val preservedOutcome = trackerPreserveStage1.consumeIfConfirmed(
            genericTitleSnap,
            genericTitleSignal,
            parser,
            aliases,
            accounts,
            categories
        )!!
        assertEquals("书亦烧仙草(蔡家店)", preservedOutcome.draft!!.merchant)
    }

    @Test
    fun blocksInactiveStage1AndForbiddenFulfillmentNotifications() {
        val baseTime = 1_732_910_000_000L

        // 1. Stage 0（非收银台）仅允许同包名且有明确正金额放行，零金额或跨包名必须拦截
        val stage0Only = PendingCheckoutContext(
            sourcePackage = "com.taobao.taobao",
            merchant = "书亦烧仙草(蔡家店)",
            origAmountMicros = MoneyAmount.parseToMicros("15.09")!!,
            isTakeout = true,
            capturedAtMillis = baseTime,
            isCashierStage = false
        )
        assertTrue(CheckoutNotificationConfirmHelper.isEligibleStage1FulfillmentPackage("com.taobao.taobao", stage0Only))
        assertFalse(
            CheckoutNotificationConfirmHelper.isEligibleStage1FulfillmentPackage(
                "com.taobao.taobao",
                stage0Only.copy(origAmountMicros = 0L)
            )
        )
        assertFalse(CheckoutNotificationConfirmHelper.isEligibleStage1FulfillmentPackage("com.jingdong.app.mall", stage0Only))

        // 2. Stage 1 超过 35s 非激活期 -> 不得消费
        val tracker = CheckoutSessionTracker()
        val activeStage1 = PendingCheckoutContext(
            sourcePackage = "com.taobao.taobao",
            merchant = "书亦烧仙草(蔡家店)",
            origAmountMicros = MoneyAmount.parseToMicros("15.09")!!,
            paymentMethodText = "网商银行储蓄卡(6978)",
            accountHint = "6978",
            isTakeout = true,
            capturedAtMillis = baseTime,
            isCashierStage = true
        )
        tracker.recordCheckout(activeStage1)
        assertNull(tracker.peekActivePendingCheckout(baseTime + 35_001L))

        val lateSnap = CheckoutNotificationConfirmHelper.buildFulfillmentConfirmationSnapshot(
            pkg = "com.taobao.taobao",
            title = "淘宝闪购",
            content = "商家已接单，预计19:40送达",
            focusTexts = emptyList(),
            timestampMillis = baseTime + 36_000L
        )!!
        val lateSignal = CheckoutNotificationConfirmHelper.resolveNotificationCompletionSignal(lateSnap, parser)!!
        assertNull(tracker.consumeIfConfirmed(lateSnap, lateSignal, parser, aliases, accounts, categories))

        // 3. 禁止词拦截（待付款 / 取消订单 / 优惠券 等）-> buildFulfillmentConfirmationSnapshot 严格返回 null
        val freshTracker = CheckoutSessionTracker().apply { recordCheckout(activeStage1) }
        val forbiddenContents = listOf(
            "待付款，请尽快完成支付",
            "订单已申请取消订单",
            "正在配送，领一张外卖优惠券",
            "商家已接单？点击查看如何领红包来了",
            "下单成功满减立减5元"
        )
        for (badContent in forbiddenContents) {
            assertNull(
                "Expected null for forbidden content: $badContent",
                CheckoutNotificationConfirmHelper.buildFulfillmentConfirmationSnapshot(
                    pkg = "com.taobao.taobao",
                    title = "淘宝闪购",
                    content = badContent,
                    focusTexts = emptyList(),
                    timestampMillis = baseTime + 5_000L
                )
            )
        }

        // 4. 仅含屏幕未覆盖词（如「配送中」「预计19:40送达」「下单成功」）的兜底信号与紧凑诊断摘要
        val deliveryOnlySnap = CheckoutNotificationConfirmHelper.buildFulfillmentConfirmationSnapshot(
            pkg = "com.taobao.taobao",
            title = "",
            content = "配送中",
            focusTexts = emptyList(),
            timestampMillis = baseTime + 5_000L
        )!!
        val deliveryFallbackSignal = CheckoutNotificationConfirmHelper.resolveNotificationCompletionSignal(deliveryOnlySnap, parser)!!
        assertEquals(ScreenPageKind.ORDER_DETAIL, deliveryFallbackSignal.pageKind)
        assertTrue(deliveryFallbackSignal.isStrongPaidSignal)

        val paySuccessOnlySnap = CheckoutNotificationConfirmHelper.buildFulfillmentConfirmationSnapshot(
            pkg = "com.jingdong.app.mall",
            title = "京东",
            content = "您已下单成功",
            focusTexts = emptyList(),
            timestampMillis = baseTime + 5_000L
        )!!
        val paySuccessSignal = CheckoutNotificationConfirmHelper.resolveNotificationCompletionSignal(paySuccessOnlySnap, parser)!!
        assertEquals(ScreenPageKind.PAY_SUCCESS, paySuccessSignal.pageKind)
        assertFalse(paySuccessSignal.isTakeout)

        val diagSummary = CheckoutNotificationConfirmHelper.buildCompactNotificationDiagSummary(
            pkg = "com.taobao.taobao",
            isOngoing = true,
            title = "淘宝闪购",
            content = "进度更新".repeat(120),
            focusTexts = listOf("配送更新"),
            extraKeys = listOf("android.title", "miui.focus.param")
        )
        assertTrue(diagSummary.length <= 600)
        assertTrue(diagSummary.contains("pkg=com.taobao.taobao"))
        assertTrue(diagSummary.contains("ongoing=true"))
        assertTrue(diagSummary.contains("miui.focus.param"))
        assertTrue(freshTracker.hasActivePendingCheckout(baseTime + 5_000L))
    }

    @Test
    fun confirmsCrossPackageIndependentAlipayStage1WithTaobaoFulfillmentNotification() {
        val baseTime = 1_732_920_000_000L
        val tracker = CheckoutSessionTracker()

        val alipayStage1 = PendingCheckoutContext(
            sourcePackage = "com.eg.android.AlipayGphone",
            merchant = "书亦烧仙草(蔡家店)",
            goodsSummary = "烧仙草大杯 x1",
            origAmountMicros = MoneyAmount.parseToMicros("15.09")!!,
            discountAmountMicros = MoneyAmount.parseToMicros("0.01")!!,
            paymentMethodText = "网商银行储蓄卡(6978)",
            accountHint = "6978",
            isTakeout = true,
            capturedAtMillis = baseTime,
            isCashierStage = true
        )
        tracker.recordCheckout(alipayStage1)

        val activePending = tracker.peekActivePendingCheckout(baseTime + 6_000L)!!
        assertTrue(CheckoutNotificationConfirmHelper.isEligibleStage1FulfillmentPackage("com.taobao.taobao", activePending))
        assertFalse(CheckoutNotificationConfirmHelper.isEligibleStage1FulfillmentPackage("com.android.systemui", activePending))

        val confirmSnapshot = CheckoutNotificationConfirmHelper.buildFulfillmentConfirmationSnapshot(
            pkg = "com.taobao.taobao",
            title = "淘宝闪购",
            content = "预计19:40送达",
            focusTexts = emptyList(),
            timestampMillis = baseTime + 6_000L
        )!!
        val signal = CheckoutNotificationConfirmHelper.resolveNotificationCompletionSignal(confirmSnapshot, parser)!!
        assertEquals(ScreenPageKind.ORDER_DETAIL, signal.pageKind)
        assertTrue(signal.isTakeout)

        val outcome = tracker.consumeIfConfirmed(confirmSnapshot, signal, parser, aliases, accounts, categories)
        assertNotNull(outcome)
        val draft = outcome!!.draft!!
        assertEquals(MoneyAmount.parseToMicros("15.09"), draft.origAmountMicros)
        assertEquals("书亦烧仙草(蔡家店)", draft.merchant)
        assertEquals("外卖", draft.categoryName)
        assertEquals(mybankAccountId, draft.accountId)
        assertEquals("6978", draft.accountHint)
        assertTrue("Expected tag 淘宝, got ${draft.tags}", draft.tags.contains("淘宝"))
        assertFalse(tracker.hasActivePendingCheckout(baseTime + 6_500L))
    }

    @Test
    fun preservesJdStage0MerchantAndGoodsWhenPaySuccessShowsZeroAndPromoBanners() {
        val baseTime = 1_732_930_000_000L
        val spdb1277AccountId = (accounts.maxOfOrNull { it.id } ?: 100L) + 1L
        val accountsWithSpdb1277 = accounts + AccountEntity(
            id = spdb1277AccountId,
            name = "浦发信用卡1277",
            groupType = AccountGroup.CREDIT,
            currencyCode = "CNY"
        )
        val aliasesWithSpdb1277 = aliases + listOf(
            AccountAliasEntity(
                id = (aliases.maxOfOrNull { it.id } ?: 100L) + 1L,
                accountId = spdb1277AccountId,
                matchType = AliasMatchType.CARD_LAST4,
                pattern = "1277",
                priority = 95
            ),
            AccountAliasEntity(
                id = (aliases.maxOfOrNull { it.id } ?: 100L) + 2L,
                accountId = spdb1277AccountId,
                matchType = AliasMatchType.KEYWORD,
                pattern = "浦发银行信用卡",
                priority = 90
            )
        )

        val paySuccessSnapshot = ScreenSnapshot(
            packageName = "com.jingdong.app.mall",
            className = "com.jd.lib.pay.PaySuccessActivity",
            texts = listOf(
                "支付成功",
                "在线支付¥0",
                "点击领百元券",
                "以旧换新",
                "本单可享以旧换新，最高补贴1000元",
                "立即领取"
            ),
            capturedAtMillis = baseTime + 7_000L
        )

        // 场景 A：完整 Stage 0 确认订单 -> Stage 1 收银台 -> 真实用户上报 JD 支付成功页（含在线支付¥0与领券/以旧换新横幅）
        run {
            val tracker = CheckoutSessionTracker()

            val stage0Snapshot = ScreenSnapshot(
                packageName = "com.jingdong.app.mall",
                className = "com.jd.lib.settlement.ConfirmOrderActivity",
                texts = listOf(
                    "京东自营数码旗舰店 >",
                    "绿联Type-C数据线 1米 x1",
                    "实付 ¥9.11",
                    "提交订单"
                ),
                capturedAtMillis = baseTime
            )
            val stage0 = parser.extractPendingCheckout(stage0Snapshot)
            assertNotNull(stage0)
            assertFalse(stage0!!.isCashierStage)
            assertEquals("京东自营数码旗舰店", stage0.merchant)
            assertTrue(stage0.goodsSummary.contains("绿联Type-C数据线"))
            assertEquals(91100L, stage0.origAmountMicros)
            tracker.recordCheckout(stage0)

            val stage1Snapshot = ScreenSnapshot(
                packageName = "com.jingdong.app.mall",
                className = "com.jd.lib.pay.CashierActivity",
                texts = listOf(
                    "付款方式",
                    "浦发银行信用卡(1277)",
                    "无可用优惠",
                    "立即支付 ¥9.11"
                ),
                capturedAtMillis = baseTime + 3_000L
            )
            val stage1 = parser.extractPendingCheckout(stage1Snapshot)
            assertNotNull(stage1)
            assertTrue(stage1!!.isCashierStage)
            assertEquals(91100L, stage1.origAmountMicros)
            assertEquals("1277", stage1.accountHint)
            assertEquals(0L, stage1.discountAmountMicros)
            tracker.recordCheckout(stage1)

            val signal = parser.detectCheckoutCompletionSignal(paySuccessSnapshot)
            assertNotNull(signal)
            val outcome = tracker.consumeIfConfirmed(
                paySuccessSnapshot,
                signal!!,
                parser,
                aliasesWithSpdb1277,
                accountsWithSpdb1277,
                categories
            )
            assertTrue(outcome != null && outcome.pageKind == ScreenPageKind.PAY_SUCCESS)
            val draft = outcome!!.draft!!
            assertEquals(91100L, draft.origAmountMicros)
            assertEquals("京东自营数码旗舰店", draft.merchant)
            assertNotEquals("线", draft.merchant)
            assertEquals(spdb1277AccountId, draft.accountId)
            assertEquals("1277", draft.accountHint)
            assertEquals("SCREEN_CHECKOUT_CONFIRMED", draft.parserUsed)
            assertTrue("Expected goods in note, got: ${draft.note}", draft.note.contains("绿联Type-C数据线"))
            assertTrue("Expected payment method in note, got: ${draft.note}", draft.note.contains("浦发银行信用卡(1277)"))
            assertFalse("Promo leaked into note: ${draft.note}", draft.note.contains("点击领百元券"))
            assertFalse("Promo leaked into note: ${draft.note}", draft.note.contains("以旧换新"))
            assertFalse("Promo leaked into note: ${draft.note}", draft.note.contains("立即领取"))
            assertFalse("False discount leaked into note: ${draft.note}", draft.note.contains("已优惠"))
            assertTrue("Expected tag 京东, got: ${draft.tags}", draft.tags.contains("京东"))
            assertFalse(tracker.hasActivePendingCheckout(baseTime + 7_500L))
        }

        // 场景 B：仅 Stage 1 收银台（「浦发银行信用卡(1277) 享优惠」位于「立即支付 ¥9.11」上方）-> 真实用户上报 JD 支付成功页
        run {
            val tracker = CheckoutSessionTracker()

            val stage1OnlySnapshot = ScreenSnapshot(
                packageName = "com.jingdong.app.mall",
                className = "com.jd.lib.pay.CashierActivity",
                texts = listOf(
                    "付款方式",
                    "浦发银行信用卡(1277)",
                    "浦发银行信用卡(1277) 享优惠",
                    "立即支付 ¥9.11"
                ),
                capturedAtMillis = baseTime + 20_000L
            )
            val stage1 = parser.extractPendingCheckout(stage1OnlySnapshot)
            assertNotNull(stage1)
            assertTrue(stage1!!.isCashierStage)
            assertEquals(91100L, stage1.origAmountMicros)
            assertEquals("1277", stage1.accountHint)
            assertEquals(0L, stage1.discountAmountMicros)
            tracker.recordCheckout(stage1)

            val paySuccessOnlySnap = paySuccessSnapshot.copy(capturedAtMillis = baseTime + 24_000L)
            val signal = parser.detectCheckoutCompletionSignal(paySuccessOnlySnap)
            assertNotNull(signal)
            val outcome = tracker.consumeIfConfirmed(
                paySuccessOnlySnap,
                signal!!,
                parser,
                aliasesWithSpdb1277,
                accountsWithSpdb1277,
                categories
            )
            assertTrue(outcome != null && outcome.pageKind == ScreenPageKind.PAY_SUCCESS)
            val draft = outcome!!.draft!!
            assertEquals(91100L, draft.origAmountMicros)
            assertNotEquals("线", draft.merchant)
            assertFalse(
                "Promo leaked into merchant: ${draft.merchant}",
                draft.merchant.contains("点击领百元券") ||
                    draft.merchant.contains("以旧换新") ||
                    draft.merchant.contains("立即领取")
            )
            assertEquals(spdb1277AccountId, draft.accountId)
            assertEquals("1277", draft.accountHint)
            assertEquals("SCREEN_CHECKOUT_CONFIRMED", draft.parserUsed)
            assertTrue("Expected payment method in note, got: ${draft.note}", draft.note.contains("浦发银行信用卡(1277)"))
            assertFalse("Promo leaked into note: ${draft.note}", draft.note.contains("点击领百元券"))
            assertFalse("Promo leaked into note: ${draft.note}", draft.note.contains("以旧换新"))
            assertFalse("Promo leaked into note: ${draft.note}", draft.note.contains("立即领取"))
            assertFalse("False discount leaked into note: ${draft.note}", draft.note.contains("已优惠9.11"))
            assertFalse("False discount leaked into note: ${draft.note}", draft.note.contains("已优惠"))
            assertTrue("Expected tag 京东, got: ${draft.tags}", draft.tags.contains("京东"))
            assertFalse(tracker.hasActivePendingCheckout(baseTime + 24_500L))
        }
    }

    @Test
    fun protectsRealStage0GoodsAndMerchantFromStage1ShellsAndAllowsBlankGoodsCompletion() {
        val baseTime = 1_732_940_000_000L

        // 1. Stage 0 有真实商品与真实门店；Stage 1 与后续 Stage 0 刷新带有壳词（京东订单/淘宝商品/在线支付）与无意义商户（线/在线支付/支付成功）时，绝不覆盖
        run {
            val tracker = CheckoutSessionTracker()
            tracker.recordCheckout(
                PendingCheckoutContext(
                    sourcePackage = "com.jingdong.app.mall",
                    merchant = "京东自营数码旗舰店",
                    goodsSummary = "绿联Type-C数据线 1米 x1",
                    origAmountMicros = 91100L,
                    capturedAtMillis = baseTime,
                    isCashierStage = false
                )
            )
            tracker.recordCheckout(
                PendingCheckoutContext(
                    sourcePackage = "com.jingdong.app.mall",
                    merchant = "在线支付",
                    goodsSummary = "京东订单",
                    origAmountMicros = 91100L,
                    paymentMethodText = "花呗",
                    capturedAtMillis = baseTime + 2_000L,
                    isCashierStage = true
                )
            )
            tracker.recordCheckout(
                PendingCheckoutContext(
                    sourcePackage = "com.jingdong.app.mall",
                    merchant = "线",
                    goodsSummary = "淘宝商品",
                    origAmountMicros = 91100L,
                    paymentMethodText = "花呗",
                    capturedAtMillis = baseTime + 3_000L,
                    isCashierStage = true
                )
            )
            // 收银台活跃期间底层 Stage 0 刷新带来壳词也不破坏已有真实商品/商户
            tracker.recordCheckout(
                PendingCheckoutContext(
                    sourcePackage = "com.jingdong.app.mall",
                    merchant = "支付成功",
                    goodsSummary = "在线支付",
                    origAmountMicros = 91100L,
                    capturedAtMillis = baseTime + 3_500L,
                    isCashierStage = false
                )
            )

            val active = tracker.peekActivePendingCheckout(baseTime + 4_000L)!!
            assertTrue(active.isCashierStage)
            assertEquals("京东自营数码旗舰店", active.merchant)
            assertEquals("绿联Type-C数据线 1米 x1", active.goodsSummary)

            val paySuccessSnap = ScreenSnapshot(
                packageName = "com.jingdong.app.mall",
                className = "com.jd.lib.pay.PaySuccessActivity",
                texts = listOf("支付成功", "在线支付¥0", "点击领百元券", "以旧换新", "立即领取"),
                capturedAtMillis = baseTime + 5_000L
            )
            val signal = parser.detectCheckoutCompletionSignal(paySuccessSnap)!!
            val outcome = tracker.consumeIfConfirmed(paySuccessSnap, signal, parser, aliases, accounts, categories)
            assertNotNull(outcome)
            val draft = outcome!!.draft!!
            assertEquals("京东自营数码旗舰店", draft.merchant)
            assertTrue("Expected real goods in note, got: ${draft.note}", draft.note.contains("绿联Type-C数据线"))
            assertFalse("Placeholder leaked into note: ${draft.note}", draft.note.contains("京东订单"))
            assertFalse("Placeholder leaked into note: ${draft.note}", draft.note.contains("淘宝商品"))
            assertFalse("Placeholder leaked into note: ${draft.note}", draft.note.contains("在线支付"))
        }

        // 2. 空白或壳词 Stage 0 可被真实 Stage 1 商品补全；且 Stage 0 之间刷新亦保护真实商品与平台商户
        run {
            val tracker = CheckoutSessionTracker()
            tracker.recordCheckout(
                PendingCheckoutContext(
                    sourcePackage = "com.taobao.taobao",
                    merchant = "淘宝",
                    goodsSummary = "",
                    origAmountMicros = 29_900_000L,
                    capturedAtMillis = baseTime + 10_000L,
                    isCashierStage = false
                )
            )
            tracker.recordCheckout(
                PendingCheckoutContext(
                    sourcePackage = "com.eg.android.AlipayGphone",
                    merchant = "罗技官方旗舰店",
                    goodsSummary = "罗技 MX Master 3S 鼠标",
                    origAmountMicros = 29_900_000L,
                    paymentMethodText = "网商银行",
                    capturedAtMillis = baseTime + 12_000L,
                    isCashierStage = true
                )
            )
            val active = tracker.peekActivePendingCheckout(baseTime + 13_000L)!!
            assertEquals("罗技官方旗舰店", active.merchant)
            assertEquals("罗技 MX Master 3S 鼠标", active.goodsSummary)
        }

        // 3. Stage 1 先到但只有壳词商品，底层 Stage 0 随后补全真实商品与门店；以及 Stage 0 -> Stage 0 噪声防退化
        run {
            val tracker = CheckoutSessionTracker()
            tracker.recordCheckout(
                PendingCheckoutContext(
                    sourcePackage = "com.jingdong.app.mall",
                    merchant = "在线支付",
                    goodsSummary = "京东订单",
                    origAmountMicros = 19_900_000L,
                    paymentMethodText = "花呗",
                    capturedAtMillis = baseTime + 20_000L,
                    isCashierStage = true
                )
            )
            tracker.recordCheckout(
                PendingCheckoutContext(
                    sourcePackage = "com.jingdong.app.mall",
                    merchant = "京东自营文具旗舰店",
                    goodsSummary = "得力中性笔 12支装",
                    origAmountMicros = 19_900_000L,
                    capturedAtMillis = baseTime + 21_000L,
                    isCashierStage = false
                )
            )
            val active = tracker.peekActivePendingCheckout(baseTime + 22_000L)!!
            assertTrue(active.isCashierStage)
            assertEquals("京东自营文具旗舰店", active.merchant)
            assertEquals("得力中性笔 12支装", active.goodsSummary)

            val stage0OnlyTracker = CheckoutSessionTracker()
            stage0OnlyTracker.recordCheckout(
                PendingCheckoutContext(
                    sourcePackage = "com.taobao.taobao",
                    merchant = "淘宝闪购",
                    goodsSummary = "霸王茶姬伯牙绝弦 x1",
                    origAmountMicros = 18_800_000L,
                    capturedAtMillis = baseTime + 30_000L,
                    isCashierStage = false
                )
            )
            stage0OnlyTracker.recordCheckout(
                PendingCheckoutContext(
                    sourcePackage = "com.taobao.taobao",
                    merchant = "支付成功",
                    goodsSummary = "淘宝商品",
                    origAmountMicros = 18_800_000L,
                    capturedAtMillis = baseTime + 31_000L,
                    isCashierStage = false
                )
            )
            val stage0Active = stage0OnlyTracker.peekActivePendingCheckout(baseTime + 32_000L)!!
            assertEquals("淘宝闪购", stage0Active.merchant)
            assertEquals("霸王茶姬伯牙绝弦 x1", stage0Active.goodsSummary)
        }
    }

    @Test
    fun supportsStage1FulfillmentNotificationsForMeituanTakeoutStandaloneAndDouyinLite() {
        val baseTime = 1_732_950_000_000L
        assertTrue("com.sankuai.meituan.takeoutnew" in CheckoutNotificationConfirmHelper.STAGE1_FULFILLMENT_PACKAGES)
        assertTrue("com.ss.android.ugc.aweme.lite" in CheckoutNotificationConfirmHelper.STAGE1_FULFILLMENT_PACKAGES)

        // 1. 美团外卖独立版（com.sankuai.meituan.takeoutnew）+ 独立支付宝收银台 Stage 1 跨通道通知确认
        run {
            val tracker = CheckoutSessionTracker()
            val alipayStage1 = PendingCheckoutContext(
                sourcePackage = "com.eg.android.AlipayGphone",
                merchant = "喜茶(万象城店)",
                goodsSummary = "多肉葡萄 x1",
                origAmountMicros = MoneyAmount.parseToMicros("19.00")!!,
                paymentMethodText = "花呗",
                isTakeout = false,
                capturedAtMillis = baseTime,
                isCashierStage = true
            )
            tracker.recordCheckout(alipayStage1)

            val pending = tracker.peekActivePendingCheckout(baseTime + 4_000L)!!
            assertTrue(
                CheckoutNotificationConfirmHelper.isEligibleStage1FulfillmentPackage(
                    "com.sankuai.meituan.takeoutnew",
                    pending
                )
            )
            val snap = CheckoutNotificationConfirmHelper.buildFulfillmentConfirmationSnapshot(
                pkg = "com.sankuai.meituan.takeoutnew",
                title = "美团外卖",
                content = "商家已接单，预计12:30送达",
                focusTexts = emptyList(),
                timestampMillis = baseTime + 4_000L
            )!!
            val signal = CheckoutNotificationConfirmHelper.resolveNotificationCompletionSignal(snap, parser)!!
            assertTrue(signal.isTakeout)
            val outcome = tracker.consumeIfConfirmed(snap, signal, parser, aliases, accounts, categories)
            assertNotNull(outcome)
            assertEquals(MoneyAmount.parseToMicros("19.00"), outcome!!.draft!!.origAmountMicros)
            assertEquals("外卖", outcome.draft!!.categoryName)
            assertTrue("Expected tag 美团, got ${outcome.draft!!.tags}", outcome.draft!!.tags.contains("美团"))
        }

        // 2. 抖音极速版（com.ss.android.ugc.aweme.lite）同包名内嵌收银台 Stage 1 履约通知确认
        run {
            val tracker = CheckoutSessionTracker()
            val douyinLiteStage1 = PendingCheckoutContext(
                sourcePackage = "com.ss.android.ugc.aweme.lite",
                merchant = "三只松鼠官方旗舰店",
                goodsSummary = "每日坚果 750g x1",
                origAmountMicros = MoneyAmount.parseToMicros("49.90")!!,
                paymentMethodText = "网商银行",
                isTakeout = false,
                capturedAtMillis = baseTime + 20_000L,
                isCashierStage = true
            )
            tracker.recordCheckout(douyinLiteStage1)

            val pending = tracker.peekActivePendingCheckout(baseTime + 24_000L)!!
            assertTrue(
                CheckoutNotificationConfirmHelper.isEligibleStage1FulfillmentPackage(
                    "com.ss.android.ugc.aweme.lite",
                    pending
                )
            )
            val snap = CheckoutNotificationConfirmHelper.buildFulfillmentConfirmationSnapshot(
                pkg = "com.ss.android.ugc.aweme.lite",
                title = "抖音极速版",
                content = "下单成功，商家备货中",
                focusTexts = emptyList(),
                timestampMillis = baseTime + 24_000L
            )!!
            val signal = CheckoutNotificationConfirmHelper.resolveNotificationCompletionSignal(snap, parser)!!
            val outcome = tracker.consumeIfConfirmed(snap, signal, parser, aliases, accounts, categories)
            assertNotNull(outcome)
            assertEquals(MoneyAmount.parseToMicros("49.90"), outcome!!.draft!!.origAmountMicros)
            assertEquals("三只松鼠官方旗舰店", outcome.draft!!.merchant)
            assertTrue("Expected tag 抖音, got ${outcome.draft!!.tags}", outcome.draft!!.tags.contains("抖音"))
        }
    }

    @Test
    fun confirmsJdMiaosongStage0Within45sViaRealRiderAcceptedNotificationAndExtractsStoreName() {
        val baseTime = 1_732_960_000_000L
        val tracker = CheckoutSessionTracker()

        val stage0 = PendingCheckoutContext(
            sourcePackage = "com.jingdong.app.mall",
            merchant = "京东",
            origAmountMicros = MoneyAmount.parseToMicros("17.40")!!,
            paymentMethodText = "京东E卡",
            isTakeout = false,
            capturedAtMillis = baseTime,
            isCashierStage = false
        )
        tracker.recordCheckout(stage0)

        val confirmTime = baseTime + 45_000L
        val pending = tracker.peekActivePendingCheckout(confirmTime)
        assertNotNull(pending)
        assertTrue(CheckoutNotificationConfirmHelper.isEligibleStage1FulfillmentPackage("com.jingdong.app.mall", pending!!))

        val confirmSnapshot = CheckoutNotificationConfirmHelper.buildFulfillmentConfirmationSnapshot(
            pkg = "com.jingdong.app.mall",
            title = "骑手已接单",
            content = "您【每味每客·麻辣烫（冒菜·两江名居店）】的订单，骑手已接单，正在全力赶往商家，感谢您的等待，最新预计送达时间为...",
            focusTexts = emptyList(),
            timestampMillis = confirmTime
        )
        assertNotNull(confirmSnapshot)

        val signal = CheckoutNotificationConfirmHelper.resolveNotificationCompletionSignal(confirmSnapshot!!, parser)
        assertNotNull(signal)
        assertEquals("每味每客·麻辣烫（冒菜·两江名居店）", signal!!.merchantHint)
        assertTrue(signal.isTakeout)
        assertTrue(signal.isStrongPaidSignal)
        assertEquals(ScreenPageKind.ORDER_DETAIL, signal.pageKind)

        val outcome = tracker.consumeIfConfirmed(confirmSnapshot, signal, parser, aliases, accounts, categories)
        assertNotNull(outcome)
        val draft = outcome!!.draft!!
        assertEquals(TransactionType.EXPENSE, draft.type)
        assertEquals(MoneyAmount.parseToMicros("17.40"), draft.origAmountMicros)
        assertEquals("每味每客·麻辣烫（冒菜·两江名居店）", draft.merchant)
        assertEquals("外卖", draft.categoryName)
        assertTrue("Expected tag 京东, got ${draft.tags}", draft.tags.contains("京东"))
        assertEquals("SCREEN_CHECKOUT_CONFIRMED", draft.parserUsed)
        assertFalse(tracker.hasActivePendingCheckout(confirmTime + 500L))

        // 验证「京东秒送 / 京东外卖」关键词外卖识别与「您在【门店名】」及非法括号过滤
        val miaosongSnap = CheckoutNotificationConfirmHelper.buildFulfillmentConfirmationSnapshot(
            pkg = "com.jingdong.app.mall",
            title = "京东秒送",
            content = "您在【每味每客·麻辣烫（冒菜·两江名居店）】下单成功",
            focusTexts = emptyList(),
            timestampMillis = baseTime + 10_000L
        )!!
        val miaosongSignal = CheckoutNotificationConfirmHelper.resolveNotificationCompletionSignal(miaosongSnap, parser)!!
        assertEquals("每味每客·麻辣烫（冒菜·两江名居店）", miaosongSignal.merchantHint)
        assertTrue(miaosongSignal.isTakeout)

        val pureDigitBracketSnap = CheckoutNotificationConfirmHelper.buildFulfillmentConfirmationSnapshot(
            pkg = "com.jingdong.app.mall",
            title = "京东外卖",
            content = "您【123456】的订单，下单成功",
            focusTexts = emptyList(),
            timestampMillis = baseTime + 12_000L
        )!!
        val pureDigitSignal = CheckoutNotificationConfirmHelper.resolveNotificationCompletionSignal(pureDigitBracketSnap, parser)!!
        assertEquals("", pureDigitSignal.merchantHint)
        assertTrue(pureDigitSignal.isTakeout)

        val genericPlatformBracketSnap = CheckoutNotificationConfirmHelper.buildFulfillmentConfirmationSnapshot(
            pkg = "com.jingdong.app.mall",
            title = "京东秒送",
            content = "您【京东秒送】的订单，下单成功",
            focusTexts = emptyList(),
            timestampMillis = baseTime + 14_000L
        )!!
        val genericPlatformSignal = CheckoutNotificationConfirmHelper.resolveNotificationCompletionSignal(genericPlatformBracketSnap, parser)!!
        assertEquals("", genericPlatformSignal.merchantHint)
        assertTrue(genericPlatformSignal.isTakeout)
    }

    @Test
    fun blocksStage0FulfillmentNotificationOnZeroAmountCrossPackageOrWeakSignal() {
        val baseTime = 1_732_970_000_000L

        val stage0ZeroAmount = PendingCheckoutContext(
            sourcePackage = "com.jingdong.app.mall",
            merchant = "每味每客·麻辣烫",
            origAmountMicros = 0L,
            paymentMethodText = "京东E卡",
            isTakeout = true,
            capturedAtMillis = baseTime,
            isCashierStage = false
        )
        assertFalse(
            CheckoutNotificationConfirmHelper.isEligibleStage1FulfillmentPackage(
                "com.jingdong.app.mall",
                stage0ZeroAmount
            )
        )

        val stage0Taobao = PendingCheckoutContext(
            sourcePackage = "com.taobao.taobao",
            merchant = "书亦烧仙草(蔡家店)",
            origAmountMicros = MoneyAmount.parseToMicros("17.40")!!,
            isTakeout = true,
            capturedAtMillis = baseTime,
            isCashierStage = false
        )
        assertFalse(
            CheckoutNotificationConfirmHelper.isEligibleStage1FulfillmentPackage(
                "com.jingdong.app.mall",
                stage0Taobao
            )
        )

        val stage0Wallet = PendingCheckoutContext(
            sourcePackage = "com.eg.android.AlipayGphone",
            merchant = "京东",
            origAmountMicros = MoneyAmount.parseToMicros("17.40")!!,
            isTakeout = false,
            capturedAtMillis = baseTime,
            isCashierStage = false
        )
        assertFalse(
            CheckoutNotificationConfirmHelper.isEligibleStage1FulfillmentPackage(
                "com.jingdong.app.mall",
                stage0Wallet
            )
        )

        val tracker = CheckoutSessionTracker()
        val stage0Jd = PendingCheckoutContext(
            sourcePackage = "com.jingdong.app.mall",
            merchant = "每味每客·麻辣烫",
            origAmountMicros = MoneyAmount.parseToMicros("17.40")!!,
            paymentMethodText = "京东E卡",
            isTakeout = true,
            capturedAtMillis = baseTime,
            isCashierStage = false
        )
        tracker.recordCheckout(stage0Jd)
        val weakSignal = CheckoutCompletionSignal(
            pageKind = ScreenPageKind.ORDER_DETAIL,
            merchantHint = "每味每客·麻辣烫",
            isTakeout = true,
            summaryText = "查看订单",
            isStrongPaidSignal = false
        )
        val weakSnap = ScreenSnapshot(
            packageName = "com.jingdong.app.mall",
            className = "NotificationFulfillment",
            texts = listOf("查看订单"),
            capturedAtMillis = baseTime + 10_000L
        )
        assertNull(tracker.consumeIfConfirmed(weakSnap, weakSignal, parser, aliases, accounts, categories))
    }

    @Test
    fun protectsRealStoreNameFromJdPaymentInstrumentMerchants() {
        val baseTime = 1_732_980_000_000L
        val amount = MoneyAmount.parseToMicros("17.40")!!
        val instruments = listOf("京东E卡", "京东白条", "京东礼品卡", "礼品卡", "京东小金库", "先享后付")

        // 1. Stage 0 真实门店名绝不被后续 Stage 0 或 Stage 1 中的付款工具名覆盖
        val tracker = CheckoutSessionTracker()
        tracker.recordCheckout(
            PendingCheckoutContext(
                sourcePackage = "com.jingdong.app.mall",
                merchant = "每味每客·麻辣烫",
                origAmountMicros = amount,
                isTakeout = true,
                capturedAtMillis = baseTime,
                isCashierStage = false
            )
        )
        instruments.forEachIndexed { idx, instrument ->
            tracker.recordCheckout(
                PendingCheckoutContext(
                    sourcePackage = "com.jingdong.app.mall",
                    merchant = instrument,
                    origAmountMicros = amount,
                    paymentMethodText = instrument,
                    capturedAtMillis = baseTime + (idx + 1) * 1_000L,
                    isCashierStage = false
                )
            )
            assertEquals(
                "Stage 0 instrument $instrument overwrote real merchant",
                "每味每客·麻辣烫",
                tracker.peekActivePendingCheckout(baseTime + (idx + 1) * 1_000L + 100L)!!.merchant
            )
        }

        for (instrument in listOf("京东E卡", "京东白条")) {
            val stage1Tracker = CheckoutSessionTracker()
            stage1Tracker.recordCheckout(
                PendingCheckoutContext(
                    sourcePackage = "com.jingdong.app.mall",
                    merchant = "每味每客·麻辣烫",
                    origAmountMicros = amount,
                    isTakeout = true,
                    capturedAtMillis = baseTime,
                    isCashierStage = false
                )
            )
            stage1Tracker.recordCheckout(
                PendingCheckoutContext(
                    sourcePackage = "com.jingdong.app.mall",
                    merchant = instrument,
                    origAmountMicros = amount,
                    paymentMethodText = instrument,
                    capturedAtMillis = baseTime + 3_000L,
                    isCashierStage = true
                )
            )
            assertEquals(
                "Stage 1 instrument $instrument overwrote real merchant",
                "每味每客·麻辣烫",
                stage1Tracker.peekActivePendingCheckout(baseTime + 3_500L)!!.merchant
            )
        }

        // 2. 独立出现的付款工具名应被清洗为空，避免直接作为商户落账
        for (instrument in instruments) {
            val standaloneTracker = CheckoutSessionTracker()
            standaloneTracker.recordCheckout(
                PendingCheckoutContext(
                    sourcePackage = "com.jingdong.app.mall",
                    merchant = instrument,
                    origAmountMicros = amount,
                    paymentMethodText = instrument,
                    capturedAtMillis = baseTime,
                    isCashierStage = false
                )
            )
            assertEquals(
                "Standalone payment instrument $instrument should be sanitized",
                "",
                standaloneTracker.peekActivePendingCheckout(baseTime + 500L)!!.merchant
            )
        }
    }

    @Test
    fun endToEndJdMiaosongECardStage0ToCashierCompleteActivityConfirmsWithoutFeedPollution() {
        val baseTime = 1_776_100_000_000L
        val eCardAccountId = (accounts.maxOfOrNull { it.id } ?: 100L) + 1L
        val accountsWithECard = accounts + AccountEntity(
            id = eCardAccountId,
            name = "京东E卡",
            groupType = AccountGroup.WALLET,
            currencyCode = "CNY"
        )
        val tracker = CheckoutSessionTracker()

        // Stage 0：京东秒送下单页使用京东E卡全额抵扣（在线支付¥0 + 京东E卡 -¥17.40）
        val stage0Snapshot = ScreenSnapshot(
            packageName = "com.jingdong.app.mall",
            className = "com.jd.lib.settlement.SettlementActivity",
            texts = listOf(
                "京东秒送",
                "确认订单",
                "每味每客·麻辣烫（冒菜·两江名居店） >",
                "招牌麻辣烫单人套餐 x1",
                "配送费 ¥2.00",
                "打包费 ¥1.00",
                "京东E卡 -¥17.40",
                "在线支付¥0",
                "0元下单"
            ),
            capturedAtMillis = baseTime
        )
        val stage0 = parser.extractPendingCheckout(stage0Snapshot)
        assertNotNull("Expected JD Miaosong Stage 0 checkout context", stage0)
        assertFalse(stage0!!.isCashierStage)
        assertEquals(MoneyAmount.parseToMicros("17.40"), stage0.origAmountMicros)
        assertEquals("京东E卡", stage0.paymentMethodText)
        assertEquals("京东E卡", stage0.accountHint)
        assertEquals(0L, stage0.discountAmountMicros)
        assertTrue(stage0.isTakeout)
        tracker.recordCheckout(stage0)

        // 跳转 log.txt 第 84-128 行完整京东支付完成页（无「猜你喜欢」标题，含「加入购物车按钮」与 ¥4853.02 等推荐流）
        val cashierCompleteSnapshot = ScreenSnapshot(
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
                "\u200B\u200B\u200B\u200B\u200B\u200B\u200B\u200B\u200B\u200B\u200B\u200B\u200B\u200B 德\u200B雷\u200B克\u200B金\u200B凯\u200B德\u200B旗\u200B下\u200BJ\u200BE\u200B0\u200B3\u200B智\u200B能\u200B防\u200B盗\u200B门\u200B智\u200B能\u200B门\u200B一\u200B体\u200B门\u200B人\u200B脸\u200B识\u200B别\u200B入\u200B户\u200B门\u200B一\u200B价\u200B全\u200B包\u200B",
                "德雷克金凯德旗下JE03智能防盗门智能门一体门人脸识别入户门一价全包",
                "近期浏览过千",
                "人民币4853.02 补贴到手价 已售100+",
                "¥4853.02",
                "补贴到手价",
                "加入购物车按钮",
                "不感兴趣",
                "珀莱雅红宝石抗皱紧致水乳套装 人民币367.52 到手价 已售100万+",
                "\u200B\u200B\u200B\u200B\u200B\u200B\u200B\u200B\u200B\u200B\u200B\u200B\u200B\u200B 珀\u200B莱\u200B雅\u200B红\u200B宝\u200B石\u200B抗\u200B皱\u200B紧\u200B致\u200B水\u200B乳\u200B套\u200B装\u200B",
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
            capturedAtMillis = baseTime + 5_000L
        )
        val signal = parser.detectCheckoutCompletionSignal(cashierCompleteSnapshot)
        assertNotNull("Expected strong PAY_SUCCESS signal from CashierUserContentCompleteActivity", signal)
        assertEquals(ScreenPageKind.PAY_SUCCESS, signal!!.pageKind)
        assertTrue(signal.isStrongPaidSignal)
        assertNull(signal.confirmedAmountMicros)

        val outcome = tracker.consumeIfConfirmed(
            snapshot = cashierCompleteSnapshot,
            signal = signal,
            parser = parser,
            aliases = aliases,
            accounts = accountsWithECard,
            categories = categories
        )
        assertNotNull("Expected confirmed outcome from tracker.consumeIfConfirmed", outcome)
        val draft = outcome!!.draft!!
        assertEquals(TransactionType.EXPENSE, draft.type)
        assertEquals(MoneyAmount.parseToMicros("17.40"), draft.origAmountMicros)
        assertEquals("外卖", draft.categoryName)
        assertTrue("Expected tag 京东, got ${draft.tags}", TagTextCodec.parse(draft.tags).contains("京东"))
        assertEquals(eCardAccountId, draft.accountId)
        assertEquals("京东E卡", draft.accountHint)
        assertEquals("每味每客·麻辣烫（冒菜·两江名居店）", draft.merchant)
        assertEquals("SCREEN_CHECKOUT_CONFIRMED", draft.parserUsed)
        assertTrue(draft.note.contains("京东E卡"))
        assertFalse("Note must not treat E-card as discount: ${draft.note}", draft.note.contains("已优惠"))
        assertFalse("Note must not leak recommendation price: ${draft.note}", draft.note.contains("4853"))
        assertFalse(tracker.hasActivePendingCheckout(baseTime + 5_500L))
    }

    @Test
    fun endToEndJdMiaosongECardStage0ToRiderNotificationAfter45sConfirmsStoreAndECardAccount() {
        val baseTime = 1_776_200_000_000L
        val eCardAccountId = (accounts.maxOfOrNull { it.id } ?: 100L) + 1L
        val accountsWithECard = accounts + AccountEntity(
            id = eCardAccountId,
            name = "京东E卡",
            groupType = AccountGroup.WALLET,
            currencyCode = "CNY"
        )
        val tracker = CheckoutSessionTracker()

        // Stage 0：京东秒送下单页通过真实 ScreenBillParser 提取 17.40 与 京东E卡（无独立门店行，由后续通知补齐真实门店名）
        val stage0Snapshot = ScreenSnapshot(
            packageName = "com.jingdong.app.mall",
            className = "com.jd.lib.settlement.SettlementActivity",
            texts = listOf(
                "京东秒送",
                "确认订单",
                "配送费 ¥2.00",
                "京东E卡 -¥17.40",
                "在线支付¥0",
                "0元下单"
            ),
            capturedAtMillis = baseTime
        )
        val stage0 = parser.extractPendingCheckout(stage0Snapshot)
        assertNotNull("Expected Stage 0 context from real ScreenBillParser", stage0)
        assertFalse(stage0!!.isCashierStage)
        assertEquals(MoneyAmount.parseToMicros("17.40"), stage0.origAmountMicros)
        assertEquals("京东E卡", stage0.paymentMethodText)
        assertEquals("京东E卡", stage0.accountHint)
        tracker.recordCheckout(stage0)

        // 45s 后收到 log.txt 第 191-193 行真实京东秒送「骑手已接单」履约通知
        val notifyTime = baseTime + 45_000L
        val activePending = tracker.peekActivePendingCheckout(notifyTime)
        assertNotNull("Stage 0 context must still be active at +45s", activePending)
        assertTrue(
            CheckoutNotificationConfirmHelper.isEligibleStage1FulfillmentPackage(
                notificationPackage = "com.jingdong.app.mall",
                pending = activePending!!
            )
        )

        val confirmSnapshot = CheckoutNotificationConfirmHelper.buildFulfillmentConfirmationSnapshot(
            pkg = "com.jingdong.app.mall",
            title = "骑手已接单",
            content = "您【每味每客·麻辣烫（冒菜·两江名居店）】的订单，骑手已接单，正在全力赶往商家，感谢您的等待，最新预计送达时间为...",
            focusTexts = emptyList(),
            timestampMillis = notifyTime
        )
        assertNotNull(confirmSnapshot)

        val signal = CheckoutNotificationConfirmHelper.resolveNotificationCompletionSignal(confirmSnapshot!!, parser)
        assertNotNull(signal)
        assertEquals("每味每客·麻辣烫（冒菜·两江名居店）", signal!!.merchantHint)
        assertTrue(signal.isTakeout)
        assertTrue(signal.isStrongPaidSignal)

        val outcome = tracker.consumeIfConfirmed(
            snapshot = confirmSnapshot,
            signal = signal,
            parser = parser,
            aliases = aliases,
            accounts = accountsWithECard,
            categories = categories
        )
        assertNotNull("Expected confirmed outcome via rider notification at +45s", outcome)
        val draft = outcome!!.draft!!
        assertEquals(TransactionType.EXPENSE, draft.type)
        assertEquals(MoneyAmount.parseToMicros("17.40"), draft.origAmountMicros)
        assertEquals("每味每客·麻辣烫（冒菜·两江名居店）", draft.merchant)
        assertEquals("外卖", draft.categoryName)
        assertTrue("Expected tag 京东, got ${draft.tags}", TagTextCodec.parse(draft.tags).contains("京东"))
        assertEquals(eCardAccountId, draft.accountId)
        assertEquals("京东E卡", draft.accountHint)
        assertEquals("SCREEN_CHECKOUT_CONFIRMED", draft.parserUsed)
        assertFalse(tracker.hasActivePendingCheckout(notifyTime + 500L))
    }
}
