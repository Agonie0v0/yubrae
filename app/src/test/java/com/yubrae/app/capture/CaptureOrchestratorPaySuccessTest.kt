package com.yubrae.app.capture

import com.yubrae.app.capture.screen.CheckoutSessionTracker
import com.yubrae.app.capture.screen.ScreenBillParser
import com.yubrae.app.capture.screen.ScreenPageKind
import com.yubrae.app.capture.screen.ScreenParseOutcome
import com.yubrae.app.capture.screen.ScreenSnapshot
import com.yubrae.app.capture.screen.ScreenTextNode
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
import com.yubrae.app.data.db.TransactionEntity
import com.yubrae.app.data.db.TransactionStatus
import com.yubrae.app.data.db.TransactionType
import com.yubrae.app.data.prefs.AppSettings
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
import java.time.LocalDateTime
import java.time.ZoneId

class CaptureOrchestratorPaySuccessTest {

    private lateinit var accountDao: FakeAccountDao
    private lateinit var aliasDao: FakeAccountAliasDao
    private lateinit var categoryDao: FakeCategoryDao
    private lateinit var ruleDao: FakeParseRuleDao
    private lateinit var transactionDao: FakeTransactionDao
    private lateinit var rawLogDao: FakeRawCaptureLogDao
    private lateinit var ledgerService: FakeLedgerService

    private var promptTriggerCount = 0
    private var lastPromptTxId: Long? = null
    private var lastPromptDraft: ParsedBillDraft? = null
    private var lastPromptAccountName: String? = null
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
        lastPromptTxId = null
        lastPromptDraft = null
        lastPromptAccountName = null
        currentSettings = AppSettings(floatingConfirmEnabled = true)

        CaptureTestFixtures.seedFixtures(accountDao, aliasDao, categoryDao, ruleDao)
        DefaultSeedData.ensurePresetCategories(categoryDao)
    }

    private fun buildOrchestrator(zoneId: ZoneId = ZoneId.systemDefault()): CaptureOrchestrator {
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
            floatingPromptLauncher = { txId, draft, accountName, _ ->
                promptTriggerCount++
                lastPromptTxId = txId
                lastPromptDraft = draft
                lastPromptAccountName = accountName
            },
            zoneId = zoneId
        )
    }

    @Test
    fun deduplicatesWeChatPaySuccessAdRefreshAfter17SecondsAndEnrichesFromBillDetail() = runTest {
        val orchestrator = buildOrchestrator()
        val baseTime = 1_732_500_050_370L // 模拟跨分钟边界（:50.370 -> +17.28s 后进入下一分钟 :07.651）
        val wechatWallet = accountDao.getByName("微信零钱")!!
        val threeMealsCategory = categoryDao.findByNameAndType("三餐外食", TransactionType.EXPENSE)!!
        val onlineShoppingCategory = categoryDao.findByNameAndType("网购百货", TransactionType.EXPENSE)!!
        val amountMicros = MoneyAmount.parseToMicros("5.50")!!

        // 1. 首次捕获微信支付成功页（逍遥优质胡辣汤（**华） / ¥5.50）
        val firstSnapshot = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.plugin.wallet_core.ui.WalletPaidSuccessUI",
            texts = listOf("支付成功", "逍遥优质胡辣汤（**华）", "¥5.50", "稍等一下...", "完成"),
            capturedAtMillis = baseTime
        )
        val firstOutcome = ScreenParseOutcome(
            pageKind = ScreenPageKind.PAY_SUCCESS,
            draft = ParsedBillDraft(
                type = TransactionType.EXPENSE,
                origAmountMicros = amountMicros,
                origCurrency = "CNY",
                accountId = wechatWallet.id,
                categoryId = threeMealsCategory.id,
                categoryName = threeMealsCategory.name,
                merchant = "逍遥优质胡辣汤（**华）",
                note = "零钱",
                timestamp = baseTime,
                confidence = 0.92f,
                parserUsed = "SCREEN_PAY_SUCCESS",
                tags = ""
            ),
            dedupFingerprint = "SCREEN:com.tencent.mm:EXPENSE:CNY:$amountMicros:${baseTime / 60_000L}:逍遥优质胡辣汤（**华）",
            summaryText = "支付成功\n逍遥优质胡辣汤（**华）\n¥5.50"
        )

        val r1 = orchestrator.handleScreenCapture(firstSnapshot, firstOutcome)
        assertEquals(ParseStatus.MATCHED_LOCAL, r1.status)
        assertFalse(r1.mergedIntoExisting)
        assertNotNull(r1.transactionId)
        assertEquals(1, promptTriggerCount)
        assertEquals(1, transactionDao.getAll().size)

        // 2. 17.28 秒后底部刷新“摇一摇有优惠 / 淘宝闪购可叠加立减”，即便带入误判标签/分类也不新建、不弹窗、不污染
        val adRefreshTime = baseTime + 17_281L
        val adSnapshot = firstSnapshot.copy(
            texts = listOf(
                "支付成功",
                "逍遥优质胡辣汤（**华）",
                "¥5.50",
                "摇一摇有优惠",
                "淘宝闪购可叠加立减",
                "摇一摇有优惠,淘宝闪购可叠加立减,查看",
                "完成"
            ),
            capturedAtMillis = adRefreshTime
        )
        val adOutcome = ScreenParseOutcome(
            pageKind = ScreenPageKind.PAY_SUCCESS,
            draft = ParsedBillDraft(
                type = TransactionType.EXPENSE,
                origAmountMicros = amountMicros,
                origCurrency = "CNY",
                accountId = wechatWallet.id,
                categoryId = onlineShoppingCategory.id,
                categoryName = onlineShoppingCategory.name,
                merchant = "逍遥优质胡辣汤（**华）",
                note = "摇一摇有优惠",
                timestamp = adRefreshTime,
                confidence = 0.92f,
                parserUsed = "SCREEN_PAY_SUCCESS",
                tags = "淘宝,网购"
            ),
            dedupFingerprint = "SCREEN:com.tencent.mm:EXPENSE:CNY:$amountMicros:${adRefreshTime / 60_000L}:逍遥优质胡辣汤（**华）",
            summaryText = "支付成功\n逍遥优质胡辣汤（**华）\n¥5.50\n摇一摇有优惠\n淘宝闪购可叠加立减"
        )

        val r2 = orchestrator.handleScreenCapture(adSnapshot, adOutcome)
        assertEquals(ParseStatus.MERGED_DEDUP, r2.status)
        assertTrue(r2.mergedIntoExisting)
        assertEquals(r1.transactionId, r2.transactionId)
        assertEquals(1, promptTriggerCount)
        assertEquals(1, transactionDao.getAll().size)

        val txAfterRefresh = transactionDao.getById(r1.transactionId!!)!!
        assertEquals(threeMealsCategory.id, txAfterRefresh.categoryId)
        assertEquals("", txAfterRefresh.tags)
        assertEquals("逍遥优质胡辣汤（**华）", txAfterRefresh.merchant)

        // 3. 35 秒后用户点开微信账单详情页（同店去脱敏 + 完整交易单号），合并到同一笔且补全单号与干净店名，不重复弹窗
        val detailTime = baseTime + 35_000L
        val detailOrderNo = "42000021562026112599887766"
        val detailSnapshot = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.plugin.webview.ui.tools.MMWebViewUI",
            texts = listOf(
                "账单详情",
                "逍遥优质胡辣汤",
                "-5.50",
                "当前状态", "支付成功",
                "支付方式", "零钱",
                "交易单号", detailOrderNo
            ),
            capturedAtMillis = detailTime
        )
        val detailOutcome = ScreenParseOutcome(
            pageKind = ScreenPageKind.BILL_DETAIL,
            orderNo = detailOrderNo,
            dedupFingerprint = "ORDER:$detailOrderNo",
            summaryText = "账单详情\n逍遥优质胡辣汤\n-5.50\n交易单号 $detailOrderNo",
            draft = ParsedBillDraft(
                type = TransactionType.EXPENSE,
                origAmountMicros = amountMicros,
                origCurrency = "CNY",
                accountId = wechatWallet.id,
                categoryId = threeMealsCategory.id,
                categoryName = threeMealsCategory.name,
                merchant = "逍遥优质胡辣汤",
                note = "零钱 · 单号:$detailOrderNo",
                timestamp = baseTime,
                confidence = 0.95f,
                parserUsed = "SCREEN_BILL_DETAIL",
                externalOrderNo = detailOrderNo
            )
        )

        val r3 = orchestrator.handleScreenCapture(detailSnapshot, detailOutcome)
        assertEquals(ParseStatus.MERGED_DEDUP, r3.status)
        assertTrue(r3.mergedIntoExisting)
        assertEquals(r1.transactionId, r3.transactionId)
        assertEquals(1, promptTriggerCount)
        assertEquals(1, transactionDao.getAll().size)

        val txAfterDetail = transactionDao.getById(r1.transactionId!!)!!
        assertEquals("逍遥优质胡辣汤", txAfterDetail.merchant)
        assertTrue(
            "Expected note to contain orderNo, got: ${txAfterDetail.note}",
            txAfterDetail.note.contains("单号:$detailOrderNo")
        )
        assertEquals(threeMealsCategory.id, txAfterDetail.categoryId)
        assertEquals("", txAfterDetail.tags)

        // 4. 再次进入同单号账单详情页，由强单号防重直接拦截
        val r4 = orchestrator.handleScreenCapture(
            detailSnapshot.copy(capturedAtMillis = detailTime + 15_000L),
            detailOutcome
        )
        assertEquals(ParseStatus.MERGED_DEDUP, r4.status)
        assertEquals(r1.transactionId, r4.transactionId)
        assertEquals(1, promptTriggerCount)
        assertEquals(1, transactionDao.getAll().size)
    }

    @Test
    fun doesNotMergePaySuccessOrBillDetailWithDifferentNonEmptyOrderNumbers() = runTest {
        val orchestrator = buildOrchestrator()
        val baseTime = 1_732_510_000_000L
        val wechatWallet = accountDao.getByName("微信零钱")!!
        val threeMealsCategory = categoryDao.findByNameAndType("三餐外食", TransactionType.EXPENSE)!!
        val amountMicros = MoneyAmount.parseToMicros("5.50")!!

        val firstSnapshot = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "WalletOrderInfoNewUI",
            texts = listOf("账单详情", "逍遥优质胡辣汤", "-5.50", "交易单号", "4200001111111111"),
            capturedAtMillis = baseTime
        )
        val firstOutcome = ScreenParseOutcome(
            pageKind = ScreenPageKind.BILL_DETAIL,
            orderNo = "4200001111111111",
            dedupFingerprint = "ORDER:4200001111111111",
            draft = ParsedBillDraft(
                type = TransactionType.EXPENSE,
                origAmountMicros = amountMicros,
                origCurrency = "CNY",
                accountId = wechatWallet.id,
                categoryId = threeMealsCategory.id,
                categoryName = threeMealsCategory.name,
                merchant = "逍遥优质胡辣汤",
                note = "零钱 · 单号:4200001111111111",
                timestamp = baseTime,
                parserUsed = "SCREEN_BILL_DETAIL",
                externalOrderNo = "4200001111111111"
            )
        )
        val r1 = orchestrator.handleScreenCapture(firstSnapshot, firstOutcome)
        assertEquals(ParseStatus.MATCHED_LOCAL, r1.status)

        val secondSnapshot = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "WalletPaidSuccessUI",
            texts = listOf("支付成功", "逍遥优质胡辣汤（**华）", "¥5.50", "交易单号", "4200002222222222"),
            capturedAtMillis = baseTime + 18_000L
        )
        val secondOutcome = ScreenParseOutcome(
            pageKind = ScreenPageKind.PAY_SUCCESS,
            orderNo = "4200002222222222",
            dedupFingerprint = "ORDER:4200002222222222",
            draft = ParsedBillDraft(
                type = TransactionType.EXPENSE,
                origAmountMicros = amountMicros,
                origCurrency = "CNY",
                accountId = wechatWallet.id,
                categoryId = threeMealsCategory.id,
                categoryName = threeMealsCategory.name,
                merchant = "逍遥优质胡辣汤（**华）",
                note = "零钱 · 单号:4200002222222222",
                timestamp = baseTime + 18_000L,
                parserUsed = "SCREEN_PAY_SUCCESS",
                externalOrderNo = "4200002222222222"
            )
        )
        val r2 = orchestrator.handleScreenCapture(secondSnapshot, secondOutcome)
        assertEquals(ParseStatus.MATCHED_LOCAL, r2.status)
        assertFalse(r2.mergedIntoExisting)
        assertNotEquals(r1.transactionId, r2.transactionId)
        assertEquals(2, transactionDao.getAll().size)
        assertEquals(2, promptTriggerCount)
    }

    @Test
    fun inheritsHistoricalConfirmedCategoryForSameNormalizedMerchantWhenCurrentIsFallback() = runTest {
        val orchestrator = buildOrchestrator()
        val baseTime = 1_732_520_000_000L
        val wechatWallet = accountDao.getByName("微信零钱")!!
        val threeMealsCategory = categoryDao.findByNameAndType("三餐外食", TransactionType.EXPENSE)!!
        val onlineShoppingCategory = categoryDao.findByNameAndType("网购百货", TransactionType.EXPENSE)!!
        val otherExpenseCategory = categoryDao.findByNameAndType("其他支出", TransactionType.EXPENSE)!!

        // 历史已确认交易：阿芳小店 -> 三餐外食；同时存在一条更新但未确认(PENDING)的错误分类记录应被忽略
        transactionDao.insert(
            TransactionEntity(
                type = TransactionType.EXPENSE,
                timestamp = baseTime - 86_400_000L,
                origAmountMicros = 1_200_000L,
                origCurrency = "CNY",
                accountId = wechatWallet.id,
                accountAmountMicros = 1_200_000L,
                accountCurrency = "CNY",
                categoryId = threeMealsCategory.id,
                merchant = "阿芳小店",
                sourceType = CaptureChannel.SCREEN,
                status = TransactionStatus.CONFIRMED
            )
        )
        transactionDao.insert(
            TransactionEntity(
                type = TransactionType.EXPENSE,
                timestamp = baseTime - 3_600_000L,
                origAmountMicros = 1_200_000L,
                origCurrency = "CNY",
                accountId = wechatWallet.id,
                accountAmountMicros = 1_200_000L,
                accountCurrency = "CNY",
                categoryId = onlineShoppingCategory.id,
                merchant = "阿芳小店",
                sourceType = CaptureChannel.SCREEN,
                status = TransactionStatus.PENDING
            )
        )
        // 为泛平台商户插一条已确认历史记录，验证不会触发错误记忆
        transactionDao.insert(
            TransactionEntity(
                type = TransactionType.EXPENSE,
                timestamp = baseTime - 7_200_000L,
                origAmountMicros = 2_000_000L,
                origCurrency = "CNY",
                accountId = wechatWallet.id,
                accountAmountMicros = 2_000_000L,
                accountCurrency = "CNY",
                categoryId = threeMealsCategory.id,
                merchant = "淘宝",
                sourceType = CaptureChannel.SCREEN,
                status = TransactionStatus.CONFIRMED
            )
        )

        // 1. 新捕获“阿芳小店（**芳）”，默认命中兜底分类“其他支出” -> 自动继承“三餐外食”
        val snapshot = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "WalletPaidSuccessUI",
            texts = listOf("支付成功", "阿芳小店（**芳）", "¥8.00", "完成"),
            capturedAtMillis = baseTime
        )
        val outcomeWithFallback = ScreenParseOutcome(
            pageKind = ScreenPageKind.PAY_SUCCESS,
            draft = ParsedBillDraft(
                type = TransactionType.EXPENSE,
                origAmountMicros = 8_000_000L,
                origCurrency = "CNY",
                accountId = wechatWallet.id,
                categoryId = otherExpenseCategory.id,
                categoryName = otherExpenseCategory.name,
                merchant = "阿芳小店（**芳）",
                timestamp = baseTime,
                parserUsed = "SCREEN_PAY_SUCCESS"
            )
        )
        val result = orchestrator.handleScreenCapture(snapshot, outcomeWithFallback)
        assertEquals(ParseStatus.MATCHED_LOCAL, result.status)
        assertNotNull(result.transactionId)
        assertEquals(threeMealsCategory.id, result.draft?.categoryId)
        assertEquals("三餐外食", result.draft?.categoryName)
        assertEquals("三餐外食", lastPromptDraft?.categoryName)

        val savedTx = transactionDao.getById(result.transactionId!!)!!
        assertEquals(threeMealsCategory.id, savedTx.categoryId)
        val savedLog = rawLogDao.getById(result.logId)!!
        assertTrue(savedLog.extractedJson.contains("三餐外食"))

        // 2. 新捕获“阿芳小店（**芳）”且分类为 null -> 同样自动继承“三餐外食”
        val outcomeWithNullCategory = ScreenParseOutcome(
            pageKind = ScreenPageKind.PAY_SUCCESS,
            draft = ParsedBillDraft(
                type = TransactionType.EXPENSE,
                origAmountMicros = 9_000_000L,
                origCurrency = "CNY",
                accountId = wechatWallet.id,
                categoryId = null,
                categoryName = "",
                merchant = "阿芳小店（**芳）",
                timestamp = baseTime + 150_000L,
                parserUsed = "SCREEN_PAY_SUCCESS"
            )
        )
        val nullCategoryResult = orchestrator.handleScreenCapture(
            snapshot.copy(
                texts = listOf("支付成功", "阿芳小店（**芳）", "¥9.00", "完成"),
                capturedAtMillis = baseTime + 150_000L
            ),
            outcomeWithNullCategory
        )
        assertEquals(threeMealsCategory.id, nullCategoryResult.draft?.categoryId)
        assertEquals("三餐外食", nullCategoryResult.draft?.categoryName)
        assertEquals(threeMealsCategory.id, transactionDao.getById(nullCategoryResult.transactionId!!)!!.categoryId)

        // 3. 新捕获泛平台商户“淘宝”且分类为“其他支出” -> 不继承历史“三餐外食”
        val genericOutcome = ScreenParseOutcome(
            pageKind = ScreenPageKind.PAY_SUCCESS,
            draft = ParsedBillDraft(
                type = TransactionType.EXPENSE,
                origAmountMicros = 19_900_000L,
                origCurrency = "CNY",
                accountId = wechatWallet.id,
                categoryId = otherExpenseCategory.id,
                categoryName = otherExpenseCategory.name,
                merchant = "淘宝",
                timestamp = baseTime + 200_000L,
                parserUsed = "SCREEN_PAY_SUCCESS"
            )
        )
        val genericResult = orchestrator.handleScreenCapture(
            snapshot.copy(
                texts = listOf("支付成功", "淘宝", "¥19.90", "完成"),
                capturedAtMillis = baseTime + 200_000L
            ),
            genericOutcome
        )
        assertEquals(otherExpenseCategory.id, genericResult.draft?.categoryId)
        assertEquals(otherExpenseCategory.id, transactionDao.getById(genericResult.transactionId!!)!!.categoryId)
    }

    @Test
    fun merchantHistoryUsesRecentConsensusInActiveLedgerAndValidDirectionOnly() = runTest {
        currentSettings = currentSettings.copy(activeLedgerId = 1L)
        val orchestrator = buildOrchestrator()
        val now = System.currentTimeMillis()
        val account = accountDao.getByName("微信零钱")!!
        val other = categoryDao.findByNameAndType("其他支出", TransactionType.EXPENSE)!!
        val meals = categoryDao.findByNameAndType("三餐外食", TransactionType.EXPENSE)!!
        val online = categoryDao.findByNameAndType("网购百货", TransactionType.EXPENSE)!!
        val salary = categoryDao.findByNameAndType("基本工资", TransactionType.INCOME)!!
        suspend fun history(name: String, id: Long, days: Int, ledger: Long = 1L) {
            transactionDao.insert(TransactionEntity(
                type = TransactionType.EXPENSE, timestamp = now - days * 86_400_000L,
                origAmountMicros = 100_000L, origCurrency = "CNY", accountId = account.id,
                accountAmountMicros = 100_000L, accountCurrency = "CNY", ledgerId = ledger,
                categoryId = id, merchant = name
            ))
        }
        var capturedAt = now
        suspend fun capture(name: String, id: Long = other.id, title: String = other.name): ParsedBillDraft {
            capturedAt += 180_000L
            val snapshot = ScreenSnapshot("com.tencent.mm", "WalletPaidSuccessUI", listOf(name), capturedAt)
            val draft = ParsedBillDraft(
                type = TransactionType.EXPENSE, origAmountMicros = 200_000L, origCurrency = "CNY",
                accountId = account.id, categoryId = id, categoryName = title, merchant = name,
                timestamp = capturedAt, parserUsed = "SCREEN_PAY_SUCCESS"
            )
            val result = orchestrator.handleScreenCapture(snapshot, ScreenParseOutcome(ScreenPageKind.PAY_SUCCESS, draft))
            assertEquals(ParseStatus.MATCHED_LOCAL, result.status)
            return requireNotNull(result.draft)
        }
        history("阿芳小店", meals.id, 5)
        history("阿芳小店", meals.id, 4)
        history("阿芳小店", online.id, 3)
        history("阿芳小店", online.id, 2, ledger = 2L)
        history("阿芳小店", salary.id, 1)
        history("阿芳小店", online.id, -1)
        assertEquals(meals.id, capture("阿芳小店").categoryId)
        history("光华商行", meals.id, 2)
        history("光华商行", online.id, 1)
        assertEquals(other.id, capture("光华商行").categoryId)
        history("招商银行", meals.id, 1)
        assertEquals(other.id, capture("招商银行").categoryId)
        currentSettings = currentSettings.copy(activeLedgerId = 0L)
        history("晚晴商行", online.id, 1, ledger = 2L)
        assertEquals(other.id, capture("晚晴商行").categoryId)
        history("青溪商行", meals.id, 1)
        assertEquals(meals.id, capture("青溪商行").categoryId)
        history("明光小铺", online.id, 1)
        val count = transactionDao.getAll().size
        val preview = orchestrator.testParseText("微信支付", "向明光小铺付款32.00元", "com.tencent.mm", false)
        assertEquals(online.id, preview.getOrNull()?.categoryId)
        assertEquals(count, transactionDao.getAll().size)
        assertEquals("打车", capture("城际专车", salary.id, "交通出行/网约打车").categoryName)
        categoryDao.clearAll()
        val missing = capture("晓晓书店", 999_999L, "书籍资料")
        assertNull(missing.categoryId)
        assertEquals("", missing.categoryName)
    }

    @Test
    fun mergesTaobaoFlashSaleOrderWithAlipayBillDetailPreservingStoreTakeoutAndUpgradingAccountAndOrderNo() = runTest {
        val mybankAccountId = accountDao.insert(
            AccountEntity(
                name = "支付宝·网商银行",
                groupType = AccountGroup.DEBIT,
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
                    priority = 110
                )
            )
        )

        val orchestrator = buildOrchestrator()
        val testZone = ZoneId.of("Asia/Shanghai")
        val screenParser = ScreenBillParser(zoneId = testZone)
        val accounts = accountDao.getAll()
        val aliases = aliasDao.getEnabled()
        val categories = categoryDao.getAll()
        val takeoutCategory = categoryDao.findByNameAndType("外卖", TransactionType.EXPENSE)!!

        val payTimeMillis = LocalDateTime.of(2026, 11, 27, 21, 5, 0)
            .atZone(testZone)
            .toInstant()
            .toEpochMilli()

        // 1. 先捕获淘宝闪购外卖进度页（真实门店 书亦烧仙草(蔡家店) + 外卖分类 + 无支付账户/单号）
        val taobaoOrderSnapshot = ScreenSnapshot(
            packageName = "com.taobao.taobao",
            className = "com.taobao.order.detail.OrderDetailActivity",
            texts = listOf(
                "淘宝闪购",
                "等待商家接单",
                "预计21:28送达",
                "书亦烧仙草(蔡家店) >",
                "烧仙草大杯 x1",
                "¥15.00",
                "打包费 ¥1.00",
                "实付 ¥12.66",
                "催单",
                "联系商家",
                "猜你喜欢",
                "蜜雪冰城(观音桥店)",
                "¥39.90",
                "加入购物车"
            ),
            capturedAtMillis = payTimeMillis
        )
        val taobaoOutcome = screenParser.parse(taobaoOrderSnapshot, aliases, accounts, categories)
        assertEquals(ScreenPageKind.ORDER_DETAIL, taobaoOutcome.pageKind)
        assertNotNull(taobaoOutcome.draft)
        assertEquals("书亦烧仙草(蔡家店)", taobaoOutcome.draft!!.merchant)
        assertEquals("外卖", taobaoOutcome.draft!!.categoryName)
        assertEquals(MoneyAmount.parseToMicros("12.66"), taobaoOutcome.draft!!.origAmountMicros)

        val r1 = orchestrator.handleScreenCapture(taobaoOrderSnapshot, taobaoOutcome)
        assertEquals(ParseStatus.MATCHED_LOCAL, r1.status)
        assertFalse(r1.mergedIntoExisting)
        assertNotNull(r1.transactionId)
        assertEquals(1, promptTriggerCount)
        assertEquals(1, transactionDao.getAll().size)

        // 2. 35 秒后用户点开支付宝账单详情（商户 淘宝闪购 + 支付宝·网商银行 + 单号）-> 自动融合升级不重复记账
        val alipayOrderNo = "202611272200148899001122"
        val alipayDetailSnapshot = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "com.alipay.mobile.bill.detail.ui.BillDetailActivity",
            texts = listOf(
                "账单详情",
                "淘宝闪购",
                "支出12.66元",
                "交易成功",
                "支付时间", "2026-11-27 21:05:00",
                "付款方式", "网商银行储蓄卡(6978)",
                "订单号", alipayOrderNo
            ),
            capturedAtMillis = payTimeMillis + 35_000L
        )
        val alipayOutcome = screenParser.parse(alipayDetailSnapshot, aliases, accounts, categories)
        assertEquals(ScreenPageKind.BILL_DETAIL, alipayOutcome.pageKind)
        assertEquals("淘宝闪购", alipayOutcome.draft!!.merchant)
        assertEquals(mybankAccountId, alipayOutcome.draft!!.accountId)
        assertEquals(alipayOrderNo, alipayOutcome.orderNo)

        val r2 = orchestrator.handleScreenCapture(alipayDetailSnapshot, alipayOutcome)
        assertEquals(ParseStatus.MERGED_DEDUP, r2.status)
        assertTrue(r2.mergedIntoExisting)
        assertEquals(r1.transactionId, r2.transactionId)
        assertEquals(1, promptTriggerCount)
        assertEquals(1, transactionDao.getAll().size)

        val mergedTx = transactionDao.getById(r1.transactionId!!)!!
        assertEquals("书亦烧仙草(蔡家店)", mergedTx.merchant)
        assertEquals(takeoutCategory.id, mergedTx.categoryId)
        assertEquals(mybankAccountId, mergedTx.accountId)
        assertTrue("Expected note to retain orderNo, got: ${mergedTx.note}", mergedTx.note.contains("单号:$alipayOrderNo"))
        assertEquals(0L, accountDao.getByName("微信零钱")!!.balanceMicros)
        assertEquals(-MoneyAmount.parseToMicros("12.66")!!, accountDao.getById(mybankAccountId)!!.balanceMicros)

        // 3. 超过 2 分钟后（+5 分钟历史视角）再点开另一笔同流程的支付宝账单详情（付款方式无尾号仅“网商银行”），同样融合升级账户与单号
        val secondPayTime = LocalDateTime.of(2026, 11, 27, 21, 30, 0)
            .atZone(testZone)
            .toInstant()
            .toEpochMilli()
        val secondTaobaoSnapshot = taobaoOrderSnapshot.copy(
            texts = listOf(
                "淘宝闪购",
                "骑士到店",
                "预计21:55送达",
                "霸王茶姬(光环店)",
                "伯牙绝弦 x1",
                "实付 ¥18.80",
                "联系骑士",
                "猜你喜欢",
                "¥59.90"
            ),
            capturedAtMillis = secondPayTime
        )
        val secondTaobaoOutcome = screenParser.parse(secondTaobaoSnapshot, aliases, accounts, categories)
        val r3 = orchestrator.handleScreenCapture(secondTaobaoSnapshot, secondTaobaoOutcome)
        assertEquals(ParseStatus.MATCHED_LOCAL, r3.status)
        assertEquals(2, transactionDao.getAll().size)

        val secondAlipayOrderNo = "202611272200148899002233"
        val secondAlipayHistorical = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "com.alipay.mobile.bill.detail.ui.BillDetailActivity",
            texts = listOf(
                "账单详情",
                "淘宝闪购",
                "支出18.80元",
                "交易成功",
                "支付时间", "2026-11-27 21:30:00",
                "付款方式", "网商银行",
                "订单号", secondAlipayOrderNo
            ),
            capturedAtMillis = secondPayTime + 300_000L
        )
        val secondAlipayOutcome = screenParser.parse(secondAlipayHistorical, aliases, accounts, categories)
        val r4 = orchestrator.handleScreenCapture(secondAlipayHistorical, secondAlipayOutcome)
        assertEquals(ParseStatus.MERGED_DEDUP, r4.status)
        assertTrue(r4.mergedIntoExisting)
        assertEquals(r3.transactionId, r4.transactionId)
        assertEquals(2, transactionDao.getAll().size)

        val secondMergedTx = transactionDao.getById(r3.transactionId!!)!!
        assertEquals("霸王茶姬(光环店)", secondMergedTx.merchant)
        assertEquals(takeoutCategory.id, secondMergedTx.categoryId)
        assertEquals(mybankAccountId, secondMergedTx.accountId)
        assertTrue(secondMergedTx.note.contains("单号:$secondAlipayOrderNo"))
    }

    @Test
    fun mergesAlipayTransientPaySuccessThenTaobaoFlashSaleAndAlipayBillDetailIntoSingleRecord() = runTest {
        val mybankAccountId = accountDao.insert(
            AccountEntity(
                name = "支付宝·网商银行",
                groupType = AccountGroup.DEBIT,
                currencyCode = "CNY"
            )
        )
        aliasDao.insert(
            AccountAliasEntity(
                accountId = mybankAccountId,
                matchType = AliasMatchType.CARD_LAST4,
                pattern = "6978",
                priority = 95
            )
        )

        val orchestrator = buildOrchestrator()
        val testZone = ZoneId.of("Asia/Shanghai")
        val screenParser = ScreenBillParser(zoneId = testZone)
        val accounts = accountDao.getAll()
        val aliases = aliasDao.getEnabled()
        val categories = categoryDao.getAll()
        val takeoutCategory = categoryDao.findByNameAndType("外卖", TransactionType.EXPENSE)!!

        val payTimeMillis = LocalDateTime.of(2026, 11, 27, 21, 5, 0)
            .atZone(testZone)
            .toInstant()
            .toEpochMilli()

        // 1. 先捕获支付宝瞬态付款成功弹层（无“完成”按钮，仅“付款成功 + ¥12.66 + 淘宝闪购 + 网商银行”）
        val alipayTransientSnapshot = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "com.alipay.android.msp.ui.views.MspContainerActivity",
            texts = listOf("付款成功", "¥12.66", "淘宝闪购", "网商银行"),
            capturedAtMillis = payTimeMillis
        )
        val transientOutcome = screenParser.parse(alipayTransientSnapshot, aliases, accounts, categories)
        assertEquals(ScreenPageKind.PAY_SUCCESS, transientOutcome.pageKind)
        assertEquals("淘宝闪购", transientOutcome.draft!!.merchant)
        assertEquals(mybankAccountId, transientOutcome.draft!!.accountId)

        val r1 = orchestrator.handleScreenCapture(alipayTransientSnapshot, transientOutcome)
        assertEquals(ParseStatus.MATCHED_LOCAL, r1.status)
        assertFalse(r1.mergedIntoExisting)
        assertEquals(1, promptTriggerCount)
        assertEquals(1, transactionDao.getAll().size)

        // 2. 1 秒后跳回淘宝闪购外卖进度页 -> 自动融合升级真实门店“书亦烧仙草(蔡家店)”与“外卖”分类，保留“支付宝·网商银行”
        val taobaoProgressSnapshot = ScreenSnapshot(
            packageName = "com.taobao.taobao",
            className = "com.taobao.order.detail.OrderDetailActivity",
            texts = listOf(
                "淘宝闪购",
                "等待商家接单",
                "预计21:28送达",
                "书亦烧仙草(蔡家店)",
                "烧仙草大杯 x1",
                "实付 ¥12.66",
                "催单",
                "猜你喜欢",
                "¥39.90",
                "加入购物车"
            ),
            capturedAtMillis = payTimeMillis + 1_000L
        )
        val progressOutcome = screenParser.parse(taobaoProgressSnapshot, aliases, accounts, categories)
        assertEquals(ScreenPageKind.ORDER_DETAIL, progressOutcome.pageKind)

        val r2 = orchestrator.handleScreenCapture(taobaoProgressSnapshot, progressOutcome)
        assertEquals(ParseStatus.MERGED_DEDUP, r2.status)
        assertTrue(r2.mergedIntoExisting)
        assertEquals(r1.transactionId, r2.transactionId)
        assertEquals(1, promptTriggerCount)
        assertEquals(1, transactionDao.getAll().size)

        val txAfterProgress = transactionDao.getById(r1.transactionId!!)!!
        assertEquals("书亦烧仙草(蔡家店)", txAfterProgress.merchant)
        assertEquals(takeoutCategory.id, txAfterProgress.categoryId)
        assertEquals(mybankAccountId, txAfterProgress.accountId)

        // 3. 30 秒后再点开支付宝账单详情 -> 依然合并到同一笔，补全单号且不丢失门店/外卖分类
        val alipayOrderNo = "202611272200148899009988"
        val alipayDetailSnapshot = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "com.alipay.mobile.bill.detail.ui.BillDetailActivity",
            texts = listOf(
                "账单详情",
                "淘宝闪购",
                "支出12.66元",
                "交易成功",
                "支付时间", "2026-11-27 21:05:00",
                "付款方式", "网商银行储蓄卡(6978)",
                "订单号", alipayOrderNo
            ),
            capturedAtMillis = payTimeMillis + 30_000L
        )
        val detailOutcome = screenParser.parse(alipayDetailSnapshot, aliases, accounts, categories)
        val r3 = orchestrator.handleScreenCapture(alipayDetailSnapshot, detailOutcome)
        assertEquals(ParseStatus.MERGED_DEDUP, r3.status)
        assertTrue(r3.mergedIntoExisting)
        assertEquals(r1.transactionId, r3.transactionId)
        assertEquals(1, promptTriggerCount)
        assertEquals(1, transactionDao.getAll().size)

        val finalTx = transactionDao.getById(r1.transactionId!!)!!
        assertEquals("书亦烧仙草(蔡家店)", finalTx.merchant)
        assertEquals(takeoutCategory.id, finalTx.categoryId)
        assertEquals(mybankAccountId, finalTx.accountId)
        assertTrue(finalTx.note.contains("单号:$alipayOrderNo"))
    }

    @Test
    fun mergesSamePackageTaobaoPaySuccessIntoTaobaoFlashSaleOrderDetail() = runTest {
        val orchestrator = buildOrchestrator()
        val screenParser = ScreenBillParser(zoneId = ZoneId.of("Asia/Shanghai"))
        val accounts = accountDao.getAll()
        val aliases = aliasDao.getEnabled()
        val categories = categoryDao.getAll()
        val takeoutCategory = categoryDao.findByNameAndType("外卖", TransactionType.EXPENSE)!!
        val baseTime = 1_732_712_700_000L

        val taobaoPaySuccess = ScreenSnapshot(
            packageName = "com.taobao.taobao",
            className = "com.taobao.pay.PaySuccessActivity",
            texts = listOf(
                "支付成功",
                "¥12.66",
                "查看订单",
                "返回首页",
                "猜你喜欢",
                "热门零食大礼包",
                "¥39.90",
                "加入购物车"
            ),
            capturedAtMillis = baseTime
        )
        val payOutcome = screenParser.parse(taobaoPaySuccess, aliases, accounts, categories)
        assertEquals(ScreenPageKind.PAY_SUCCESS, payOutcome.pageKind)
        val r1 = orchestrator.handleScreenCapture(taobaoPaySuccess, payOutcome)
        assertEquals(ParseStatus.MATCHED_LOCAL, r1.status)
        assertEquals(1, promptTriggerCount)

        val taobaoOrderDetail = ScreenSnapshot(
            packageName = "com.taobao.taobao",
            className = "com.taobao.order.detail.OrderDetailActivity",
            texts = listOf(
                "淘宝闪购",
                "骑士到店",
                "预计21:28送达",
                "书亦烧仙草(蔡家店)",
                "烧仙草大杯 x1",
                "实付 ¥12.66",
                "猜你喜欢",
                "¥39.90"
            ),
            capturedAtMillis = baseTime + 2_000L
        )
        val orderOutcome = screenParser.parse(taobaoOrderDetail, aliases, accounts, categories)
        assertEquals(ScreenPageKind.ORDER_DETAIL, orderOutcome.pageKind)
        val r2 = orchestrator.handleScreenCapture(taobaoOrderDetail, orderOutcome)
        assertEquals(ParseStatus.MERGED_DEDUP, r2.status)
        assertTrue(r2.mergedIntoExisting)
        assertEquals(r1.transactionId, r2.transactionId)
        assertEquals(1, promptTriggerCount)
        assertEquals(1, transactionDao.getAll().size)

        val upgraded = transactionDao.getById(r1.transactionId!!)!!
        assertEquals("书亦烧仙草(蔡家店)", upgraded.merchant)
        assertEquals(takeoutCategory.id, upgraded.categoryId)
    }

    @Test
    fun capturesTaobaoFlashSaleViaCheckoutFsmThenMergesAlipayBillDetailWithoutDuplicate() = runTest {
        val mybankAccountId = accountDao.insert(
            AccountEntity(
                name = "支付宝·网商银行",
                groupType = AccountGroup.DEBIT,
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
                    priority = 110
                )
            )
        )

        val orchestrator = buildOrchestrator()
        val testZone = ZoneId.of("Asia/Shanghai")
        val screenParser = ScreenBillParser(zoneId = testZone)
        val tracker = CheckoutSessionTracker()
        val accounts = accountDao.getAll()
        val aliases = aliasDao.getEnabled()
        val categories = categoryDao.getAll()
        val takeoutCategory = categoryDao.findByNameAndType("外卖", TransactionType.EXPENSE)!!

        val stage0TimeMillis = LocalDateTime.of(2026, 11, 28, 21, 5, 0)
            .atZone(testZone)
            .toInstant()
            .toEpochMilli()

        // 1. Stage 0：淘宝闪购确认订单页（记录真实门店、商品、外卖线索，绝不落账）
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
            capturedAtMillis = stage0TimeMillis
        )
        assertFalse(screenParser.isExplicitUnpaidOrFailedScreen(stage0Snapshot))
        assertEquals(ScreenPageKind.UNKNOWN, screenParser.classifyPage(stage0Snapshot))
        val stage0Ctx = screenParser.extractPendingCheckout(stage0Snapshot)
        assertNotNull(stage0Ctx)
        assertFalse(stage0Ctx!!.isCashierStage)
        assertTrue(stage0Ctx.isTakeout)
        assertEquals("书亦烧仙草(蔡家店)", stage0Ctx.merchant)
        tracker.recordCheckout(stage0Ctx)
        assertEquals(0, transactionDao.getAll().size)

        // 2. Stage 1：支付宝支付收银台弹窗（金额 + 优惠 + 网商银行，绝不落账）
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
            capturedAtMillis = stage0TimeMillis + 4_000L
        )
        assertFalse(screenParser.isExplicitUnpaidOrFailedScreen(stage1Snapshot))
        assertEquals(ScreenPageKind.UNKNOWN, screenParser.classifyPage(stage1Snapshot))
        assertTrue(screenParser.shouldRecordDiagnosticLog(stage1Snapshot))
        val stage1Ctx = screenParser.extractPendingCheckout(stage1Snapshot)
        assertNotNull(stage1Ctx)
        assertTrue(stage1Ctx!!.isCashierStage)
        assertEquals(MoneyAmount.parseToMicros("12.66"), stage1Ctx.origAmountMicros)
        assertEquals(MoneyAmount.parseToMicros("3.00"), stage1Ctx.discountAmountMicros)
        tracker.recordCheckout(stage1Ctx)
        assertEquals(0, transactionDao.getAll().size)

        // 3. 支付完成回到淘宝「支付成功 + 查看订单」（无金额 + 底层隐藏「购物车」节点）-> 状态机立即合成落账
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
            capturedAtMillis = stage0TimeMillis + 9_000L
        )
        assertFalse(screenParser.isExplicitUnpaidOrFailedScreen(bounceSnapshot))
        // 单帧常规解析因屏幕无金额产出 draft == null
        val directOutcome = screenParser.parse(bounceSnapshot, aliases, accounts, categories)
        assertNull(directOutcome.draft)
        assertTrue(tracker.hasActivePendingCheckout(bounceSnapshot.capturedAtMillis))

        val completionSignal = screenParser.detectCheckoutCompletionSignal(bounceSnapshot)
        assertNotNull(completionSignal)
        assertEquals(ScreenPageKind.PAY_SUCCESS, completionSignal!!.pageKind)

        val confirmedOutcome = tracker.consumeIfConfirmed(
            snapshot = bounceSnapshot,
            signal = completionSignal,
            parser = screenParser,
            aliases = aliases,
            accounts = accounts,
            categories = categories
        )
        assertNotNull(confirmedOutcome)
        assertFalse(tracker.hasActivePendingCheckout(bounceSnapshot.capturedAtMillis + 500L))

        val r1 = orchestrator.handleScreenCapture(bounceSnapshot, confirmedOutcome!!)
        assertEquals(ParseStatus.MATCHED_LOCAL, r1.status)
        assertFalse(r1.mergedIntoExisting)
        assertNotNull(r1.transactionId)
        assertEquals(1, promptTriggerCount)
        assertEquals(1, transactionDao.getAll().size)

        val createdTx = transactionDao.getById(r1.transactionId!!)!!
        assertEquals(MoneyAmount.parseToMicros("12.66"), createdTx.origAmountMicros)
        assertEquals("书亦烧仙草(蔡家店)", createdTx.merchant)
        assertEquals(takeoutCategory.id, createdTx.categoryId)
        assertEquals(mybankAccountId, createdTx.accountId)
        assertTrue("Expected discount note, got: ${createdTx.note}", createdTx.note.contains("已优惠3.00"))
        assertEquals(-MoneyAmount.parseToMicros("12.66")!!, accountDao.getById(mybankAccountId)!!.balanceMicros)

        // 4. 随后点开支付宝账单详情页 -> CaptureOrchestrator 自动融合为同一笔（补全单号，账单总数仍为 1，不重复弹窗）
        val alipayOrderNo = "202611282200148899006677"
        val alipayDetailSnapshot = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "com.alipay.mobile.bill.detail.ui.BillDetailActivity",
            texts = listOf(
                "账单详情",
                "淘宝闪购",
                "支出12.66元",
                "交易成功",
                "支付时间", "2026-11-28 21:05:08",
                "付款方式", "网商银行储蓄卡(6978)",
                "订单号", alipayOrderNo
            ),
            capturedAtMillis = stage0TimeMillis + 44_000L
        )
        val detailOutcome = screenParser.parse(alipayDetailSnapshot, aliases, accounts, categories)
        assertEquals(ScreenPageKind.BILL_DETAIL, detailOutcome.pageKind)
        assertNotNull(detailOutcome.draft)

        val r2 = orchestrator.handleScreenCapture(alipayDetailSnapshot, detailOutcome)
        assertEquals(ParseStatus.MERGED_DEDUP, r2.status)
        assertTrue(r2.mergedIntoExisting)
        assertEquals(r1.transactionId, r2.transactionId)
        assertEquals(1, transactionDao.getAll().size)
        assertEquals(1, promptTriggerCount)

        val mergedTx = transactionDao.getById(r1.transactionId!!)!!
        assertEquals(MoneyAmount.parseToMicros("12.66"), mergedTx.origAmountMicros)
        assertEquals("书亦烧仙草(蔡家店)", mergedTx.merchant)
        assertEquals(takeoutCategory.id, mergedTx.categoryId)
        assertEquals(mybankAccountId, mergedTx.accountId)
        assertTrue("Expected merged note to contain orderNo, got: ${mergedTx.note}", mergedTx.note.contains("单号:$alipayOrderNo"))
        assertEquals(-MoneyAmount.parseToMicros("12.66")!!, accountDao.getById(mybankAccountId)!!.balanceMicros)
    }

    @Test
    fun doesNotRecordTransactionWhenUserCancelsCheckoutAndReturnsToUnpaidScreen() = runTest {
        val orchestrator = buildOrchestrator()
        val testZone = ZoneId.of("Asia/Shanghai")
        val screenParser = ScreenBillParser(zoneId = testZone)
        val tracker = CheckoutSessionTracker()
        val accounts = accountDao.getAll()
        val aliases = aliasDao.getEnabled()
        val categories = categoryDao.getAll()
        val baseTime = 1_732_850_000_000L

        val stage0Snapshot = ScreenSnapshot(
            packageName = "com.taobao.taobao",
            className = "com.taobao.order.ConfirmOrderActivity",
            texts = listOf("淘宝闪购", "确认订单", "书亦烧仙草(蔡家店) >", "烧仙草大杯 x1", "实付 ¥12.66", "提交订单"),
            capturedAtMillis = baseTime
        )
        tracker.recordCheckout(screenParser.extractPendingCheckout(stage0Snapshot)!!)

        val stage1Snapshot = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "com.alipay.android.msp.ui.views.MspContainerActivity",
            texts = listOf("付款详情", "¥12.66", "淘宝闪购", "付款方式", "余额宝", "确认付款"),
            capturedAtMillis = baseTime + 3_000L
        )
        tracker.recordCheckout(screenParser.extractPendingCheckout(stage1Snapshot)!!)
        assertTrue(tracker.hasActivePendingCheckout(baseTime + 4_000L))

        // 用户取消支付退回「待付款」页 -> 立刻清空待确认上下文，0 落账
        val unpaidSnapshot = ScreenSnapshot(
            packageName = "com.taobao.taobao",
            className = "com.taobao.order.detail.OrderDetailActivity",
            texts = listOf("订单详情", "待付款", "等待买家付款", "书亦烧仙草(蔡家店)", "实付 ¥12.66", "去支付"),
            capturedAtMillis = baseTime + 6_000L
        )
        assertTrue(screenParser.isExplicitUnpaidOrFailedScreen(unpaidSnapshot))
        tracker.markExplicitCancelOrUnpaid(unpaidSnapshot.capturedAtMillis)
        assertFalse(tracker.hasActivePendingCheckout(baseTime + 6_500L))

        val unpaidOutcome = screenParser.parse(unpaidSnapshot, aliases, accounts, categories)
        assertNull(unpaidOutcome.draft)

        // 随后误入或浏览另一笔历史已接单页面（无金额）-> 因状态机已清空，绝不落账
        val otherOrderSnapshot = ScreenSnapshot(
            packageName = "com.taobao.taobao",
            className = "com.taobao.order.detail.OrderDetailActivity",
            texts = listOf("淘宝闪购", "商家已接单", "预计21:40送达", "催单", "联系商家"),
            capturedAtMillis = baseTime + 9_000L
        )
        val signal = screenParser.detectCheckoutCompletionSignal(otherOrderSnapshot)
        assertNotNull(signal)
        assertNull(tracker.consumeIfConfirmed(otherOrderSnapshot, signal!!, screenParser, aliases, accounts, categories))

        // 验证即使未命中的待付款页写入诊断日志，也绝不会新建交易或弹悬浮窗
        val diagOutcome = ScreenParseOutcome(
            pageKind = ScreenPageKind.UNKNOWN,
            draft = null,
            summaryText = unpaidSnapshot.texts.joinToString("\n"),
            ignoredReason = "待付款/支付失败/已取消页面，不触发记账"
        )
        val diagResult = orchestrator.handleScreenCapture(unpaidSnapshot, diagOutcome)
        assertEquals(ParseStatus.IGNORED, diagResult.status)
        assertNull(diagResult.transactionId)
        assertEquals(0, transactionDao.getAll().size)
        assertEquals(0, promptTriggerCount)
    }

    @Test
    fun deduplicatesHistoricalWeChatTransferByTransferTimeAgainstExistingManualImportAndNotificationBills() = runTest {
        val testZone = ZoneId.of("Asia/Shanghai")
        val orchestrator = buildOrchestrator(zoneId = testZone)
        val wechatWallet = accountDao.getByName("微信零钱")!!
        val dailyShopping = categoryDao.findByNameAndType("日用购物", TransactionType.EXPENSE)!!

        val transferTimeMillis = LocalDateTime.of(2026, 11, 2, 19, 40, 27)
            .atZone(testZone).toInstant().toEpochMilli()
        val capturedNowMillis = LocalDateTime.of(2026, 11, 29, 19, 0, 0)
            .atZone(testZone).toInstant().toEpochMilli()
        val amount16 = MoneyAmount.parseToMicros("16.00")!!

        // 1. 已有手工记账历史记录（11 月 2 日 19:40:00，与转账时间相差 27 秒，商户仅写“微信转账”）
        val existingManualId = transactionDao.insert(
            TransactionEntity(
                type = TransactionType.EXPENSE,
                timestamp = transferTimeMillis - 27_000L,
                origAmountMicros = amount16,
                origCurrency = "CNY",
                accountId = wechatWallet.id,
                accountAmountMicros = amount16,
                accountCurrency = "CNY",
                categoryId = dailyShopping.id,
                merchant = "微信转账",
                note = "买桶装水",
                sourceType = CaptureChannel.MANUAL,
                status = TransactionStatus.CONFIRMED
            )
        )

        val remittanceTexts = listOf(
            "更多信息",
            "逸民超市（两江名居桶装水）已收款¥16.00",
            "逸民超市（两江名居桶装水）已收款",
            "¥16.00",
            "转账时间",
            "2026年11月02日 19:40:27",
            "收款时间",
            "2026年11月02日 20:41:39",
            "账单详情"
        )
        val snapshot = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.plugin.remittance.ui.RemittanceDetailUI",
            texts = remittanceTexts,
            capturedAtMillis = capturedNowMillis
        )
        val outcome = ScreenParseOutcome(
            pageKind = ScreenPageKind.BILL_DETAIL,
            draft = ParsedBillDraft(
                type = TransactionType.EXPENSE,
                origAmountMicros = amount16,
                origCurrency = "CNY",
                accountId = wechatWallet.id,
                categoryId = dailyShopping.id,
                categoryName = dailyShopping.name,
                merchant = "逸民超市（两江名居桶装水）",
                note = "零钱",
                timestamp = transferTimeMillis,
                confidence = 0.94f,
                parserUsed = "SCREEN_BILL_DETAIL"
            ),
            summaryText = remittanceTexts.joinToString("\n")
        )

        val r1 = orchestrator.handleScreenCapture(snapshot, outcome)
        assertEquals(ParseStatus.MERGED_DEDUP, r1.status)
        assertTrue(r1.mergedIntoExisting)
        assertEquals(existingManualId, r1.transactionId)
        assertEquals(1, transactionDao.getAll().size)
        assertEquals(0, promptTriggerCount)
        assertEquals("逸民超市（两江名居桶装水）", transactionDao.getById(existingManualId)!!.merchant)

        // 2. 已有 CSV 导入 / 通知记账历史记录（距转账时间 +150 秒，仍在 ±3 分钟窗口内）同样精准防重
        val amount28 = MoneyAmount.parseToMicros("28.00")!!
        val importTransferMillis = LocalDateTime.of(2026, 11, 5, 10, 15, 0)
            .atZone(testZone).toInstant().toEpochMilli()
        val existingImportId = transactionDao.insert(
            TransactionEntity(
                type = TransactionType.EXPENSE,
                timestamp = importTransferMillis + 150_000L,
                origAmountMicros = amount28,
                origCurrency = "CNY",
                accountId = wechatWallet.id,
                accountAmountMicros = amount28,
                accountCurrency = "CNY",
                categoryId = dailyShopping.id,
                merchant = "",
                note = "CSV导入微信账单",
                sourceType = CaptureChannel.IMPORT,
                status = TransactionStatus.CONFIRMED
            )
        )
        val importSnap = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.plugin.remittance.ui.RemittanceDetailUI",
            texts = listOf("楼下水果店已收款", "¥28.00", "转账时间", "2026年11月05日 10:15:00"),
            capturedAtMillis = capturedNowMillis
        )
        val importOutcome = ScreenParseOutcome(
            pageKind = ScreenPageKind.BILL_DETAIL,
            draft = ParsedBillDraft(
                type = TransactionType.EXPENSE,
                origAmountMicros = amount28,
                origCurrency = "CNY",
                accountId = wechatWallet.id,
                categoryId = dailyShopping.id,
                categoryName = dailyShopping.name,
                merchant = "楼下水果店",
                timestamp = importTransferMillis,
                parserUsed = "SCREEN_BILL_DETAIL"
            ),
            summaryText = importSnap.texts.joinToString("\n")
        )
        val r2 = orchestrator.handleScreenCapture(importSnap, importOutcome)
        assertEquals(ParseStatus.MERGED_DEDUP, r2.status)
        assertTrue(r2.mergedIntoExisting)
        assertEquals(existingImportId, r2.transactionId)
        assertEquals(2, transactionDao.getAll().size)
        assertEquals(0, promptTriggerCount)
        assertEquals("楼下水果店", transactionDao.getById(existingImportId)!!.merchant)
    }

    @Test
    fun deduplicatesHistoricalWeChatTransferByReceiptTimeDualTimestampAnchor() = runTest {
        val testZone = ZoneId.of("Asia/Shanghai")
        val orchestrator = buildOrchestrator(zoneId = testZone)
        val wechatWallet = accountDao.getByName("微信零钱")!!
        val dailyShopping = categoryDao.findByNameAndType("日用购物", TransactionType.EXPENSE)!!

        val transferTimeMillis = LocalDateTime.of(2026, 11, 2, 19, 40, 27)
            .atZone(testZone).toInstant().toEpochMilli()
        val receiptTimeMillis = LocalDateTime.of(2026, 11, 2, 20, 41, 39)
            .atZone(testZone).toInstant().toEpochMilli()
        val capturedNowMillis = LocalDateTime.of(2026, 11, 29, 19, 5, 0)
            .atZone(testZone).toInstant().toEpochMilli()
        val amount16 = MoneyAmount.parseToMicros("16.00")!!

        // 历史账单记录在“收款时间” 20:41:39（与主提取时间“转账时间” 19:40:27 相差 1 小时 1 分 12 秒）
        val existingReceiptTxId = transactionDao.insert(
            TransactionEntity(
                type = TransactionType.EXPENSE,
                timestamp = receiptTimeMillis,
                origAmountMicros = amount16,
                origCurrency = "CNY",
                accountId = wechatWallet.id,
                accountAmountMicros = amount16,
                accountCurrency = "CNY",
                categoryId = dailyShopping.id,
                merchant = "微信转账",
                note = "微信收款通知补记",
                sourceType = CaptureChannel.NOTIFICATION,
                status = TransactionStatus.CONFIRMED
            )
        )

        val texts = listOf(
            "更多信息",
            "逸民超市（两江名居桶装水）已收款¥16.00",
            "逸民超市（两江名居桶装水）已收款",
            "¥16.00",
            "转账时间",
            "2026年11月02日 19:40:27",
            "收款时间",
            "2026年11月02日 20:41:39",
            "账单详情"
        )
        val snapshot = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.plugin.remittance.ui.RemittanceDetailUI",
            texts = texts,
            capturedAtMillis = capturedNowMillis
        )
        val outcome = ScreenParseOutcome(
            pageKind = ScreenPageKind.BILL_DETAIL,
            draft = ParsedBillDraft(
                type = TransactionType.EXPENSE,
                origAmountMicros = amount16,
                origCurrency = "CNY",
                accountId = wechatWallet.id,
                categoryId = dailyShopping.id,
                categoryName = dailyShopping.name,
                merchant = "逸民超市（两江名居桶装水）",
                timestamp = transferTimeMillis,
                parserUsed = "SCREEN_BILL_DETAIL"
            ),
            summaryText = texts.joinToString("\n")
        )

        val result = orchestrator.handleScreenCapture(snapshot, outcome)
        assertEquals(ParseStatus.MERGED_DEDUP, result.status)
        assertTrue(result.mergedIntoExisting)
        assertEquals(existingReceiptTxId, result.transactionId)
        assertEquals(1, transactionDao.getAll().size)
        assertEquals(0, promptTriggerCount)

        val merged = transactionDao.getById(existingReceiptTxId)!!
        assertEquals("逸民超市（两江名居桶装水）", merged.merchant)
        assertEquals(receiptTimeMillis, merged.timestamp)
    }

    @Test
    fun mergesSamePackageWeChatTransferPendingReceiptIntoConfirmedReceiptAndOfficialBillDetail() = runTest {
        val testZone = ZoneId.of("Asia/Shanghai")
        val orchestrator = buildOrchestrator(zoneId = testZone)
        val wechatWallet = accountDao.getByName("微信零钱")!!
        val dailyShopping = categoryDao.findByNameAndType("日用购物", TransactionType.EXPENSE)!!

        val transferTimeMillis = LocalDateTime.of(2026, 11, 29, 19, 40, 27)
            .atZone(testZone).toInstant().toEpochMilli()
        val amount16 = MoneyAmount.parseToMicros("16.00")!!

        // 1. 发出后 10 秒点开“待逸民超市确认收款”（无单号）-> 正常落账
        val pendingTexts = listOf(
            "待逸民超市（两江名居桶装水）确认收款",
            "¥16.00",
            "转账时间",
            "2026年11月29日 19:40:27"
        )
        val pendingSnapshot = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.plugin.remittance.ui.RemittanceDetailUI",
            texts = pendingTexts,
            capturedAtMillis = transferTimeMillis + 10_000L
        )
        val pendingOutcome = ScreenParseOutcome(
            pageKind = ScreenPageKind.BILL_DETAIL,
            draft = ParsedBillDraft(
                type = TransactionType.EXPENSE,
                origAmountMicros = amount16,
                origCurrency = "CNY",
                accountId = wechatWallet.id,
                categoryId = dailyShopping.id,
                categoryName = dailyShopping.name,
                merchant = "逸民超市（两江名居桶装水）",
                note = "待对方确认收款",
                timestamp = transferTimeMillis,
                parserUsed = "SCREEN_BILL_DETAIL"
            ),
            summaryText = pendingTexts.joinToString("\n")
        )
        val r1 = orchestrator.handleScreenCapture(pendingSnapshot, pendingOutcome)
        assertEquals(ParseStatus.MATCHED_LOCAL, r1.status)
        assertFalse(r1.mergedIntoExisting)
        assertNotNull(r1.transactionId)
        assertEquals(1, transactionDao.getAll().size)
        assertEquals(1, promptTriggerCount)

        // 2. 50 秒后（< 2 分钟内！）对方收款，再次点开 RemittanceDetailUI（文案变为“已收款”且新增收款时间）-> 融合不记重
        val confirmedTexts = listOf(
            "更多信息",
            "逸民超市（两江名居桶装水）已收款",
            "¥16.00",
            "转账时间",
            "2026年11月29日 19:40:27",
            "收款时间",
            "2026年11月29日 19:41:12",
            "账单详情"
        )
        val confirmedSnapshot = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.plugin.remittance.ui.RemittanceDetailUI",
            texts = confirmedTexts,
            capturedAtMillis = transferTimeMillis + 60_000L
        )
        val confirmedOutcome = ScreenParseOutcome(
            pageKind = ScreenPageKind.BILL_DETAIL,
            draft = ParsedBillDraft(
                type = TransactionType.EXPENSE,
                origAmountMicros = amount16,
                origCurrency = "CNY",
                accountId = wechatWallet.id,
                categoryId = dailyShopping.id,
                categoryName = dailyShopping.name,
                merchant = "逸民超市（两江名居桶装水）",
                note = "对方已收款",
                timestamp = transferTimeMillis,
                parserUsed = "SCREEN_BILL_DETAIL"
            ),
            summaryText = confirmedTexts.joinToString("\n")
        )
        val r2 = orchestrator.handleScreenCapture(confirmedSnapshot, confirmedOutcome)
        assertEquals(ParseStatus.MERGED_DEDUP, r2.status)
        assertTrue(r2.mergedIntoExisting)
        assertEquals(r1.transactionId, r2.transactionId)
        assertEquals(1, transactionDao.getAll().size)
        assertEquals(1, promptTriggerCount)

        // 3. 接着点击底部“账单详情”进入带转账单号的完整详情页 -> 合并补齐单号，仍仅 1 笔交易且不重复弹窗
        val transferOrderNo = "100005000120261129889900"
        val officialDetailTexts = listOf(
            "账单详情",
            "逸民超市（两江名居桶装水）",
            "-16.00",
            "当前状态", "对方已收钱",
            "转账时间", "2026-11-29 19:40:27",
            "支付方式", "零钱",
            "转账单号", transferOrderNo
        )
        val officialSnapshot = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.plugin.webview.ui.tools.MMWebViewUI",
            texts = officialDetailTexts,
            capturedAtMillis = transferTimeMillis + 80_000L
        )
        val officialOutcome = ScreenParseOutcome(
            pageKind = ScreenPageKind.BILL_DETAIL,
            orderNo = transferOrderNo,
            draft = ParsedBillDraft(
                type = TransactionType.EXPENSE,
                origAmountMicros = amount16,
                origCurrency = "CNY",
                accountId = wechatWallet.id,
                categoryId = dailyShopping.id,
                categoryName = dailyShopping.name,
                merchant = "逸民超市（两江名居桶装水）",
                note = "零钱 · 单号:$transferOrderNo",
                timestamp = transferTimeMillis,
                parserUsed = "SCREEN_BILL_DETAIL",
                externalOrderNo = transferOrderNo
            ),
            summaryText = officialDetailTexts.joinToString("\n")
        )
        val r3 = orchestrator.handleScreenCapture(officialSnapshot, officialOutcome)
        assertEquals(ParseStatus.MERGED_DEDUP, r3.status)
        assertTrue(r3.mergedIntoExisting)
        assertEquals(r1.transactionId, r3.transactionId)
        assertEquals(1, transactionDao.getAll().size)
        assertEquals(1, promptTriggerCount)
        assertTrue(transactionDao.getById(r1.transactionId!!)!!.note.contains("单号:$transferOrderNo"))
    }

    @Test
    fun deduplicatesHistoricalWeChatRedPacketsWithAndWithoutDateTimeAndDistinguishesDifferentSenders() = runTest {
        val testZone = ZoneId.of("Asia/Shanghai")
        val orchestrator = buildOrchestrator(zoneId = testZone)
        val wechatWallet = accountDao.getByName("微信零钱")!!
        val otherIncome = categoryDao.findByNameAndType("其他收入", TransactionType.INCOME)!!

        val nowMillis = LocalDateTime.of(2026, 11, 29, 19, 0, 0)
            .atZone(testZone).toInstant().toEpochMilli()
        val amount888 = MoneyAmount.parseToMicros("8.88")!!
        val amount1888 = MoneyAmount.parseToMicros("18.88")!!
        val amount666 = MoneyAmount.parseToMicros("6.66")!!

        // 1. 有完整日期时间的历史红包 -> 按时间戳精确命中历史账单防重
        val datedRedPacketMillis = LocalDateTime.of(2026, 11, 15, 12, 30, 0)
            .atZone(testZone).toInstant().toEpochMilli()
        val existingDatedId = transactionDao.insert(
            TransactionEntity(
                type = TransactionType.INCOME,
                timestamp = datedRedPacketMillis,
                origAmountMicros = amount888,
                origCurrency = "CNY",
                accountId = wechatWallet.id,
                accountAmountMicros = amount888,
                accountCurrency = "CNY",
                categoryId = otherIncome.id,
                merchant = "微信红包",
                note = "来自张三的红包",
                sourceType = CaptureChannel.MANUAL,
                status = TransactionStatus.CONFIRMED
            )
        )
        val datedSnap = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.plugin.luckymoney.ui.LuckyMoneyDetailUI",
            texts = listOf("张三的红包", "8.88元", "已存入零钱，可直接消费", "2026年11月15日 12:30:15"),
            capturedAtMillis = nowMillis
        )
        val datedOutcome = ScreenParseOutcome(
            pageKind = ScreenPageKind.BILL_DETAIL,
            draft = ParsedBillDraft(
                type = TransactionType.INCOME,
                origAmountMicros = amount888,
                origCurrency = "CNY",
                accountId = wechatWallet.id,
                categoryId = otherIncome.id,
                categoryName = "微信红包",
                merchant = "微信红包",
                note = "来自张三的红包",
                timestamp = datedRedPacketMillis + 15_000L,
                parserUsed = "SCREEN_BILL_DETAIL"
            ),
            summaryText = datedSnap.texts.joinToString("\n")
        )
        val rDated = orchestrator.handleScreenCapture(datedSnap, datedOutcome)
        assertEquals(ParseStatus.MERGED_DEDUP, rDated.status)
        assertTrue(rDated.mergedIntoExisting)
        assertEquals(existingDatedId, rDated.transactionId)
        assertEquals(1, transactionDao.getAll().size)
        assertEquals(0, promptTriggerCount)

        // 2. 无日期时间但含明确发送者“来自张三的红包”（历史记录在 9 天前）-> 30 天窗口内精准防重
        val nineDaysAgoMillis = LocalDateTime.of(2026, 11, 20, 10, 0, 0)
            .atZone(testZone).toInstant().toEpochMilli()
        val existingZhangSanId = transactionDao.insert(
            TransactionEntity(
                type = TransactionType.INCOME,
                timestamp = nineDaysAgoMillis,
                origAmountMicros = amount1888,
                origCurrency = "CNY",
                accountId = wechatWallet.id,
                accountAmountMicros = amount1888,
                accountCurrency = "CNY",
                categoryId = otherIncome.id,
                merchant = "微信红包",
                note = "来自张三的红包",
                sourceType = CaptureChannel.MANUAL,
                status = TransactionStatus.CONFIRMED
            )
        )
        val zhangSanNoDateSnap = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.plugin.luckymoney.ui.LuckyMoneyDetailUI",
            texts = listOf("张三的红包", "恭喜发财，大吉大利", "18.88元", "已存入零钱，可直接消费"),
            capturedAtMillis = nowMillis
        )
        val zhangSanNoDateOutcome = ScreenParseOutcome(
            pageKind = ScreenPageKind.BILL_DETAIL,
            draft = ParsedBillDraft(
                type = TransactionType.INCOME,
                origAmountMicros = amount1888,
                origCurrency = "CNY",
                accountId = wechatWallet.id,
                categoryId = otherIncome.id,
                categoryName = "微信红包",
                merchant = "微信红包",
                note = "来自张三的红包",
                timestamp = nowMillis,
                parserUsed = "SCREEN_BILL_DETAIL"
            ),
            summaryText = zhangSanNoDateSnap.texts.joinToString("\n")
        )
        val rZhangSan = orchestrator.handleScreenCapture(zhangSanNoDateSnap, zhangSanNoDateOutcome)
        assertEquals(ParseStatus.MERGED_DEDUP, rZhangSan.status)
        assertTrue(rZhangSan.mergedIntoExisting)
        assertEquals(existingZhangSanId, rZhangSan.transactionId)
        assertEquals(2, transactionDao.getAll().size)
        assertEquals(0, promptTriggerCount)
        // 原 9 天前的历史时间戳不被覆盖成今天
        assertEquals(nineDaysAgoMillis, transactionDao.getById(existingZhangSanId)!!.timestamp)

        // 2b. 仅含 HH:mm（无完整日期，如解析器映射为今天 10:00）的历史红包 -> 同发送者且同 HH:mm 精准防重
        val today10AmMillis = LocalDateTime.of(2026, 11, 29, 10, 0, 0)
            .atZone(testZone).toInstant().toEpochMilli()
        val timeOnlySnap = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.plugin.luckymoney.ui.LuckyMoneyDetailUI",
            texts = listOf("张三的红包", "恭喜发财，大吉大利", "18.88元", "已存入零钱，可直接消费", "10:00"),
            capturedAtMillis = nowMillis
        )
        val timeOnlyOutcome = ScreenParseOutcome(
            pageKind = ScreenPageKind.BILL_DETAIL,
            draft = ParsedBillDraft(
                type = TransactionType.INCOME,
                origAmountMicros = amount1888,
                origCurrency = "CNY",
                accountId = wechatWallet.id,
                categoryId = otherIncome.id,
                categoryName = "微信红包",
                merchant = "微信红包",
                note = "来自张三的红包",
                timestamp = today10AmMillis,
                parserUsed = "SCREEN_BILL_DETAIL"
            ),
            summaryText = timeOnlySnap.texts.joinToString("\n")
        )
        val rTimeOnly = orchestrator.handleScreenCapture(timeOnlySnap, timeOnlyOutcome)
        assertEquals(ParseStatus.MERGED_DEDUP, rTimeOnly.status)
        assertTrue(rTimeOnly.mergedIntoExisting)
        assertEquals(existingZhangSanId, rTimeOnly.transactionId)
        assertEquals(2, transactionDao.getAll().size)
        assertEquals(0, promptTriggerCount)

        // 3. 紧接着点开不同发送者“来自李四的红包”同金额 ¥18.88 -> 绝不误杀，正常记为新账单
        val liSiSnap = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.plugin.luckymoney.ui.LuckyMoneyDetailUI",
            texts = listOf("李四的红包", "恭喜发财，大吉大利", "18.88元", "已存入零钱，可直接消费"),
            capturedAtMillis = nowMillis + 20_000L
        )
        val liSiOutcome = ScreenParseOutcome(
            pageKind = ScreenPageKind.BILL_DETAIL,
            draft = ParsedBillDraft(
                type = TransactionType.INCOME,
                origAmountMicros = amount1888,
                origCurrency = "CNY",
                accountId = wechatWallet.id,
                categoryId = otherIncome.id,
                categoryName = "微信红包",
                merchant = "微信红包",
                note = "来自李四的红包",
                timestamp = nowMillis + 20_000L,
                parserUsed = "SCREEN_BILL_DETAIL"
            ),
            summaryText = liSiSnap.texts.joinToString("\n")
        )
        val rLiSi = orchestrator.handleScreenCapture(liSiSnap, liSiOutcome)
        assertEquals(ParseStatus.MATCHED_LOCAL, rLiSi.status)
        assertFalse(rLiSi.mergedIntoExisting)
        assertNotEquals(existingZhangSanId, rLiSi.transactionId)
        assertEquals(3, transactionDao.getAll().size)
        assertEquals(1, promptTriggerCount)

        // 4. 无发送者且无日期的匿名红包：昨天的不误并，当天的不重复
        val yesterdayMillis = LocalDateTime.of(2026, 11, 28, 21, 0, 0)
            .atZone(testZone).toInstant().toEpochMilli()
        transactionDao.insert(
            TransactionEntity(
                type = TransactionType.INCOME,
                timestamp = yesterdayMillis,
                origAmountMicros = amount666,
                origCurrency = "CNY",
                accountId = wechatWallet.id,
                accountAmountMicros = amount666,
                accountCurrency = "CNY",
                categoryId = otherIncome.id,
                merchant = "微信红包",
                note = "群红包",
                sourceType = CaptureChannel.MANUAL,
                status = TransactionStatus.CONFIRMED
            )
        )
        val todayMorningMillis = LocalDateTime.of(2026, 11, 29, 9, 0, 0)
            .atZone(testZone).toInstant().toEpochMilli()
        val anonSnap1 = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.plugin.luckymoney.ui.LuckyMoneyDetailUI",
            texts = listOf("恭喜发财，大吉大利", "6.66元", "已存入零钱，可直接消费"),
            capturedAtMillis = todayMorningMillis
        )
        val anonOutcome1 = ScreenParseOutcome(
            pageKind = ScreenPageKind.BILL_DETAIL,
            draft = ParsedBillDraft(
                type = TransactionType.INCOME,
                origAmountMicros = amount666,
                origCurrency = "CNY",
                accountId = wechatWallet.id,
                categoryId = otherIncome.id,
                categoryName = "微信红包",
                merchant = "微信红包",
                note = "",
                timestamp = todayMorningMillis,
                parserUsed = "SCREEN_BILL_DETAIL"
            ),
            summaryText = anonSnap1.texts.joinToString("\n")
        )
        val rAnonToday = orchestrator.handleScreenCapture(anonSnap1, anonOutcome1)
        assertEquals(ParseStatus.MATCHED_LOCAL, rAnonToday.status)
        assertFalse(rAnonToday.mergedIntoExisting)
        assertEquals(5, transactionDao.getAll().size)
        assertEquals(2, promptTriggerCount)

        // 当天下午再次点开同一无日期无发送者红包 -> 命中当天防重
        val todayAfternoonMillis = LocalDateTime.of(2026, 11, 29, 15, 0, 0)
            .atZone(testZone).toInstant().toEpochMilli()
        val rAnonAgain = orchestrator.handleScreenCapture(
            anonSnap1.copy(capturedAtMillis = todayAfternoonMillis),
            anonOutcome1.copy(draft = anonOutcome1.draft!!.copy(timestamp = todayAfternoonMillis))
        )
        assertEquals(ParseStatus.MERGED_DEDUP, rAnonAgain.status)
        assertTrue(rAnonAgain.mergedIntoExisting)
        assertEquals(rAnonToday.transactionId, rAnonAgain.transactionId)
        assertEquals(5, transactionDao.getAll().size)
        assertEquals(2, promptTriggerCount)
    }

    @Test
    fun allowsReRecordingHistoricalTransferAndRedPacketAfterUserDeletesExistingTransaction() = runTest {
        val testZone = ZoneId.of("Asia/Shanghai")
        val orchestrator = buildOrchestrator(zoneId = testZone)
        val wechatWallet = accountDao.getByName("微信零钱")!!
        val dailyShopping = categoryDao.findByNameAndType("日用购物", TransactionType.EXPENSE)!!

        val transferTimeMillis = LocalDateTime.of(2026, 11, 2, 19, 40, 27)
            .atZone(testZone).toInstant().toEpochMilli()
        val capturedNowMillis = LocalDateTime.of(2026, 11, 29, 19, 10, 0)
            .atZone(testZone).toInstant().toEpochMilli()
        val amount16 = MoneyAmount.parseToMicros("16.00")!!
        val orderNo = "100005000120261102776655"

        val snapshot = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.plugin.remittance.ui.RemittanceDetailUI",
            texts = listOf("逸民超市（两江名居桶装水）已收款", "¥16.00", "转账时间", "2026年11月02日 19:40:27", "转账单号", orderNo),
            capturedAtMillis = capturedNowMillis
        )
        val outcome = ScreenParseOutcome(
            pageKind = ScreenPageKind.BILL_DETAIL,
            orderNo = orderNo,
            draft = ParsedBillDraft(
                type = TransactionType.EXPENSE,
                origAmountMicros = amount16,
                origCurrency = "CNY",
                accountId = wechatWallet.id,
                categoryId = dailyShopping.id,
                categoryName = dailyShopping.name,
                merchant = "逸民超市（两江名居桶装水）",
                timestamp = transferTimeMillis,
                parserUsed = "SCREEN_BILL_DETAIL",
                externalOrderNo = orderNo
            ),
            summaryText = snapshot.texts.joinToString("\n")
        )

        // 1. 首次补记成功
        val r1 = orchestrator.handleScreenCapture(snapshot, outcome)
        assertEquals(ParseStatus.MATCHED_LOCAL, r1.status)
        assertNotNull(r1.transactionId)
        assertEquals(1, transactionDao.getAll().size)
        assertEquals(1, promptTriggerCount)

        // 2. 未删除前再次点开 -> 防重拦截
        val r2 = orchestrator.handleScreenCapture(snapshot.copy(capturedAtMillis = capturedNowMillis + 5_000L), outcome)
        assertEquals(ParseStatus.MERGED_DEDUP, r2.status)
        assertEquals(r1.transactionId, r2.transactionId)
        assertEquals(1, transactionDao.getAll().size)
        assertEquals(1, promptTriggerCount)

        // 3. 用户手动删除该笔账单后重新点开 -> 允许重新补记
        ledgerService.deleteTransaction(r1.transactionId!!)
        assertEquals(0, transactionDao.getAll().size)

        val r3 = orchestrator.handleScreenCapture(snapshot.copy(capturedAtMillis = capturedNowMillis + 15_000L), outcome)
        assertEquals(ParseStatus.MATCHED_LOCAL, r3.status)
        assertFalse(r3.mergedIntoExisting)
        assertNotNull(r3.transactionId)
        assertNotEquals(r1.transactionId, r3.transactionId)
        assertEquals(1, transactionDao.getAll().size)
        assertEquals(2, promptTriggerCount)
    }

    @Test
    fun doesNotMergeTwoDistinctCommercialMerchantsWithSameAmountWithinSameMinute() = runTest {
        val testZone = ZoneId.of("Asia/Shanghai")
        val orchestrator = buildOrchestrator(zoneId = testZone)
        val wechatWallet = accountDao.getByName("微信零钱")!!
        val diningCategory = categoryDao.findByNameAndType("餐饮美食", TransactionType.EXPENSE)!!

        val baseMillis = LocalDateTime.of(2026, 11, 29, 19, 40, 0)
            .atZone(testZone).toInstant().toEpochMilli()
        val amount16 = MoneyAmount.parseToMicros("16.00")!!

        // 1. 19:40:00 星巴克 ¥16.00（微信账单详情，无单号）
        val starbucksSnap = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.plugin.webview.ui.tools.MMWebViewUI",
            texts = listOf("账单详情", "星巴克", "-16.00", "支付时间", "2026-11-29 19:40:00", "支付方式", "零钱"),
            capturedAtMillis = baseMillis + 5_000L
        )
        val starbucksOutcome = ScreenParseOutcome(
            pageKind = ScreenPageKind.BILL_DETAIL,
            draft = ParsedBillDraft(
                type = TransactionType.EXPENSE,
                origAmountMicros = amount16,
                origCurrency = "CNY",
                accountId = wechatWallet.id,
                categoryId = diningCategory.id,
                categoryName = diningCategory.name,
                merchant = "星巴克",
                note = "零钱",
                timestamp = baseMillis,
                parserUsed = "SCREEN_BILL_DETAIL"
            ),
            summaryText = starbucksSnap.texts.joinToString("\n")
        )
        val r1 = orchestrator.handleScreenCapture(starbucksSnap, starbucksOutcome)
        assertEquals(ParseStatus.MATCHED_LOCAL, r1.status)
        assertFalse(r1.mergedIntoExisting)

        // 2. 30 秒后（同分钟内）瑞幸咖啡 ¥16.00（不同真实商业商户）-> 绝不误合并
        val luckinSnap = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.plugin.webview.ui.tools.MMWebViewUI",
            texts = listOf("账单详情", "瑞幸咖啡", "-16.00", "支付时间", "2026-11-29 19:40:30", "支付方式", "零钱"),
            capturedAtMillis = baseMillis + 35_000L
        )
        val luckinOutcome = ScreenParseOutcome(
            pageKind = ScreenPageKind.BILL_DETAIL,
            draft = ParsedBillDraft(
                type = TransactionType.EXPENSE,
                origAmountMicros = amount16,
                origCurrency = "CNY",
                accountId = wechatWallet.id,
                categoryId = diningCategory.id,
                categoryName = diningCategory.name,
                merchant = "瑞幸咖啡",
                note = "零钱",
                timestamp = baseMillis + 30_000L,
                parserUsed = "SCREEN_BILL_DETAIL"
            ),
            summaryText = luckinSnap.texts.joinToString("\n")
        )
        val r2 = orchestrator.handleScreenCapture(luckinSnap, luckinOutcome)
        assertEquals(ParseStatus.MATCHED_LOCAL, r2.status)
        assertFalse(r2.mergedIntoExisting)
        assertNotEquals(r1.transactionId, r2.transactionId)
        assertEquals(2, transactionDao.getAll().size)
        assertEquals(2, promptTriggerCount)
    }

    @Test
    fun doesNotSwallowNewRedPacketOpenedWithinTwoMinutesWhenStandaloneTimeOfDayLineDiffersFromHistory() = runTest {
        val testZone = ZoneId.of("Asia/Shanghai")
        val orchestrator = buildOrchestrator(zoneId = testZone)
        val wechatWallet = accountDao.getByName("微信零钱")!!
        val otherIncome = categoryDao.findByNameAndType("其他收入", TransactionType.INCOME)!!
        val amount888 = MoneyAmount.parseToMicros("8.88")!!

        // 历史记录：9 天前 10:00 收到过张三 ¥8.88 红包
        val nineDaysAgo10Am = LocalDateTime.of(2026, 11, 20, 10, 0, 0)
            .atZone(testZone).toInstant().toEpochMilli()
        val existingHistoricalId = transactionDao.insert(
            TransactionEntity(
                type = TransactionType.INCOME,
                timestamp = nineDaysAgo10Am,
                origAmountMicros = amount888,
                origCurrency = "CNY",
                accountId = wechatWallet.id,
                accountAmountMicros = amount888,
                accountCurrency = "CNY",
                categoryId = otherIncome.id,
                merchant = "微信红包",
                note = "来自张三的红包",
                sourceType = CaptureChannel.MANUAL,
                status = TransactionStatus.CONFIRMED
            )
        )

        // 今天 18:20 收到张三的新 ¥8.88 红包，并在 1 分钟后（18:21，delta <= 2min）即时点开，页面含独立时间行 "18:20"
        val today1820 = LocalDateTime.of(2026, 11, 29, 18, 20, 0)
            .atZone(testZone).toInstant().toEpochMilli()
        val today1821 = LocalDateTime.of(2026, 11, 29, 18, 21, 0)
            .atZone(testZone).toInstant().toEpochMilli()
        val newNamedSnap = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.plugin.luckymoney.ui.LuckyMoneyDetailUI",
            texts = listOf("张三的红包", "恭喜发财，大吉大利", "8.88元", "已存入零钱，可直接消费", "18:20"),
            capturedAtMillis = today1821
        )
        val newNamedOutcome = ScreenParseOutcome(
            pageKind = ScreenPageKind.BILL_DETAIL,
            draft = ParsedBillDraft(
                type = TransactionType.INCOME,
                origAmountMicros = amount888,
                origCurrency = "CNY",
                accountId = wechatWallet.id,
                categoryId = otherIncome.id,
                categoryName = "微信红包",
                merchant = "微信红包",
                note = "来自张三的红包",
                timestamp = today1820,
                parserUsed = "SCREEN_BILL_DETAIL"
            ),
            summaryText = newNamedSnap.texts.joinToString("\n")
        )

        val rNamed = orchestrator.handleScreenCapture(newNamedSnap, newNamedOutcome)
        assertEquals(ParseStatus.MATCHED_LOCAL, rNamed.status)
        assertFalse(rNamed.mergedIntoExisting)
        assertNotEquals(existingHistoricalId, rNamed.transactionId)
        assertEquals(2, transactionDao.getAll().size)
        assertEquals(1, promptTriggerCount)
    }

    @Test
    fun doesNotSwallowSecondSameDayAnonymousRedPacketWithDistinctStandaloneTimeOfDayLine() = runTest {
        val testZone = ZoneId.of("Asia/Shanghai")
        val orchestrator = buildOrchestrator(zoneId = testZone)
        val wechatWallet = accountDao.getByName("微信零钱")!!
        val otherExpense = categoryDao.findByNameAndType("其他支出", TransactionType.EXPENSE)!!
        val amount20 = MoneyAmount.parseToMicros("20.00")!!

        // 今天 09:00 已有一笔匿名微信红包支出 ¥20.00
        val today0900 = LocalDateTime.of(2026, 11, 29, 9, 0, 0)
            .atZone(testZone).toInstant().toEpochMilli()
        val morningRedPacketId = transactionDao.insert(
            TransactionEntity(
                type = TransactionType.EXPENSE,
                timestamp = today0900,
                origAmountMicros = amount20,
                origCurrency = "CNY",
                accountId = wechatWallet.id,
                accountAmountMicros = amount20,
                accountCurrency = "CNY",
                categoryId = otherExpense.id,
                merchant = "微信红包",
                note = "1个红包共20.00元",
                sourceType = CaptureChannel.SCREEN,
                status = TransactionStatus.CONFIRMED
            )
        )

        // 今天 18:20 又发一笔 ¥20.00 匿名红包，并在 1 分钟后（18:21）点开查看，页面含独立时间行 "18:20" -> 绝不误并到 09:00
        val today1820 = LocalDateTime.of(2026, 11, 29, 18, 20, 0)
            .atZone(testZone).toInstant().toEpochMilli()
        val today1821 = LocalDateTime.of(2026, 11, 29, 18, 21, 0)
            .atZone(testZone).toInstant().toEpochMilli()
        val eveningSnap = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.plugin.luckymoney.ui.LuckyMoneyDetailUI",
            texts = listOf("恭喜发财，大吉大利", "已领取1/1个，共20.00元", "18:20"),
            capturedAtMillis = today1821
        )
        val eveningOutcome = ScreenParseOutcome(
            pageKind = ScreenPageKind.BILL_DETAIL,
            draft = ParsedBillDraft(
                type = TransactionType.EXPENSE,
                origAmountMicros = amount20,
                origCurrency = "CNY",
                accountId = wechatWallet.id,
                categoryId = otherExpense.id,
                categoryName = "红包礼金",
                merchant = "微信红包",
                note = "1个红包共20.00元",
                timestamp = today1820,
                parserUsed = "SCREEN_BILL_DETAIL"
            ),
            summaryText = eveningSnap.texts.joinToString("\n")
        )

        val rEvening = orchestrator.handleScreenCapture(eveningSnap, eveningOutcome)
        assertEquals(ParseStatus.MATCHED_LOCAL, rEvening.status)
        assertFalse(rEvening.mergedIntoExisting)
        assertNotEquals(morningRedPacketId, rEvening.transactionId)
        assertEquals(2, transactionDao.getAll().size)
        assertEquals(1, promptTriggerCount)

        // 随后再次查看这笔 18:20 红包（即使 2 小时后查看，页面仍含 18:20）-> 步骤 a 的 ±3min 精准防重
        val today2020 = LocalDateTime.of(2026, 11, 29, 20, 20, 0)
            .atZone(testZone).toInstant().toEpochMilli()
        val rEveningAgain = orchestrator.handleScreenCapture(
            eveningSnap.copy(capturedAtMillis = today2020),
            eveningOutcome
        )
        assertEquals(ParseStatus.MERGED_DEDUP, rEveningAgain.status)
        assertTrue(rEveningAgain.mergedIntoExisting)
        assertEquals(rEvening.transactionId, rEveningAgain.transactionId)
        assertEquals(2, transactionDao.getAll().size)
        assertEquals(1, promptTriggerCount)
    }

    @Test
    fun backfillsMissingCategoryIdInOrchestratorWhenUpstreamOutcomeProvidesNullCategoryId() = runTest {
        val orchestrator = buildOrchestrator()
        val wechatWallet = accountDao.getByName("微信零钱")!!
        val wechatRedPacketCat = categoryDao.findByNameAndType("收到红包", TransactionType.INCOME)!!
        val amount1 = MoneyAmount.parseToMicros("8.88")!!
        val amount2 = MoneyAmount.parseToMicros("6.66")!!

        // 场景 1：上游携带 categoryName="微信红包" 但 categoryId=null -> 自动补全真实分类 ID
        val snap1 = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.plugin.luckymoney.ui.LuckyMoneyNewDetailUI",
            texts = listOf("张三的拼手气红包", "8.88元", "已存入零钱"),
            capturedAtMillis = 1_796_010_000_000L
        )
        val outcome1 = ScreenParseOutcome(
            pageKind = ScreenPageKind.BILL_DETAIL,
            draft = ParsedBillDraft(
                type = TransactionType.INCOME,
                origAmountMicros = amount1,
                origCurrency = "CNY",
                accountId = wechatWallet.id,
                categoryId = null,
                categoryName = "微信红包",
                merchant = "微信红包",
                note = "来自张三的红包",
                timestamp = 1_796_010_000_000L,
                parserUsed = "SCREEN_BILL_DETAIL"
            ),
            summaryText = snap1.texts.joinToString("\n")
        )
        val r1 = orchestrator.handleScreenCapture(snap1, outcome1)
        assertEquals(ParseStatus.MATCHED_LOCAL, r1.status)
        val saved1 = transactionDao.getById(r1.transactionId!!)!!
        assertEquals(wechatRedPacketCat.id, saved1.categoryId)

        // 场景 2：上游 categoryName="其他收入" 且 categoryId=null，仅凭 merchant/rawText="微信红包" 恢复为「收到红包」
        val snap2 = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.plugin.luckymoney.ui.LuckyMoneyNewDetailUI",
            texts = listOf("李四的拼手气红包", "6.66元", "已存入零钱"),
            capturedAtMillis = 1_796_010_600_000L
        )
        val outcome2 = ScreenParseOutcome(
            pageKind = ScreenPageKind.BILL_DETAIL,
            draft = ParsedBillDraft(
                type = TransactionType.INCOME,
                origAmountMicros = amount2,
                origCurrency = "CNY",
                accountId = wechatWallet.id,
                categoryId = null,
                categoryName = "其他收入",
                merchant = "微信红包",
                note = "来自李四的红包",
                timestamp = 1_796_010_600_000L,
                parserUsed = "SCREEN_BILL_DETAIL"
            ),
            summaryText = snap2.texts.joinToString("\n")
        )
        val r2 = orchestrator.handleScreenCapture(snap2, outcome2)
        assertEquals(ParseStatus.MATCHED_LOCAL, r2.status)
        val saved2 = transactionDao.getById(r2.transactionId!!)!!
        assertEquals(wechatRedPacketCat.id, saved2.categoryId)
    }

    @Test
    fun recordsNewSameTimeTodayGroupRedPacketAndDeduplicatesScrollRefreshWithPersistedReason() = runTest {
        val testZone = ZoneId.of("Asia/Shanghai")
        val orchestrator = buildOrchestrator(zoneId = testZone)
        val screenParser = ScreenBillParser(zoneId = testZone)
        val accounts = accountDao.getAll()
        val aliases = aliasDao.getEnabled()
        val categories = categoryDao.getAll()
        val wechatWallet = accountDao.getByName("微信零钱")!!
        val wechatRedPacketCat = categoryDao.findByNameAndType("收到红包", TransactionType.INCOME)!!
        val amount001 = MoneyAmount.parseToMicros("0.01")!!

        // 昨天 16:02 已存在同群「不只是面筋（满15免费配送）」的 0.01 元群红包
        val yesterday1602 = LocalDateTime.of(2026, 11, 30, 16, 2, 0)
            .atZone(testZone).toInstant().toEpochMilli()
        val yesterdayTxId = transactionDao.insert(
            TransactionEntity(
                type = TransactionType.INCOME,
                timestamp = yesterday1602,
                origAmountMicros = amount001,
                origCurrency = "CNY",
                accountId = wechatWallet.id,
                accountAmountMicros = amount001,
                accountCurrency = "CNY",
                categoryId = wechatRedPacketCat.id,
                merchant = "微信红包",
                note = "来自不只是面筋（满15免费配送）的红包",
                sourceType = CaptureChannel.MANUAL,
                status = TransactionStatus.CONFIRMED
            )
        )

        // 今天 16:02:15 实时新抢到同群 0.01 元群红包（真实报文结构）-> 绝不误并到昨天 16:02，新建今天交易
        val today160215 = LocalDateTime.of(2026, 12, 1, 16, 2, 15)
            .atZone(testZone).toInstant().toEpochMilli()
        val todayTexts = listOf(
            "红包记录",
            "不只是面筋（满15免费配送）的拼手气红包",
            "恭喜发财，大吉大利",
            "0.01",
            "元",
            "已存入零钱，可直接消费",
            "回复表情到聊天",
            "70个红包，6秒被抢光",
            "永远快乐",
            "0.07元",
            "16:02",
            "手气最佳",
            "路人甲",
            "0.02元",
            "16:02",
            "我",
            "0.01元"
        )
        val todaySnap = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.plugin.luckymoney.ui.LuckyMoneyNewDetailUI",
            texts = todayTexts,
            capturedAtMillis = today160215
        )
        val todayOutcome = screenParser.parse(todaySnap, aliases, accounts, categories)
        assertEquals(ScreenPageKind.BILL_DETAIL, todayOutcome.pageKind)
        assertNotNull(todayOutcome.draft)

        val rNew = orchestrator.handleScreenCapture(todaySnap, todayOutcome)
        assertEquals(ParseStatus.MATCHED_LOCAL, rNew.status)
        assertFalse(rNew.mergedIntoExisting)
        assertNotNull(rNew.transactionId)
        assertNotEquals(yesterdayTxId, rNew.transactionId)
        assertEquals(1, promptTriggerCount)
        assertEquals(2, transactionDao.getAll().size)

        // 紧接着轻微滑动页面再次捕获同一红包（末尾多出一行 16:02）-> MERGED_DEDUP、不重复弹窗且落库 errorMessage 非空
        val scrolledSnap = todaySnap.copy(
            texts = todayTexts + "16:02",
            capturedAtMillis = today160215 + 3_000L
        )
        val scrolledOutcome = screenParser.parse(scrolledSnap, aliases, accounts, categories)
        val rScroll = orchestrator.handleScreenCapture(scrolledSnap, scrolledOutcome)
        assertEquals(ParseStatus.MERGED_DEDUP, rScroll.status)
        assertTrue(rScroll.mergedIntoExisting)
        assertEquals(rNew.transactionId, rScroll.transactionId)
        assertEquals(1, promptTriggerCount)
        assertEquals(2, transactionDao.getAll().size)

        val dedupLog = rawLogDao.getById(rScroll.logId)!!
        assertEquals(ParseStatus.MERGED_DEDUP, dedupLog.parseStatus)
        assertTrue("Expected non-blank dedup errorMessage", dedupLog.errorMessage.isNotBlank())
    }

    @Test
    fun doesNotMergeTodaysGroupRedPacketIntoYesterdaysScreenPacketWhenViewedLaterToday() = runTest {
        val testZone = ZoneId.of("Asia/Shanghai")
        val orchestrator = buildOrchestrator(zoneId = testZone)
        val screenParser = ScreenBillParser(zoneId = testZone)
        val accounts = accountDao.getAll()
        val aliases = aliasDao.getEnabled()
        val categories = categoryDao.getAll()

        // 昨天 16:02 通过 SCREEN 捕获并入库的同群 0.01 元群红包（70个红包，9秒被抢光，手气最佳为另一人）
        val yesterday160210 = LocalDateTime.of(2026, 11, 30, 16, 2, 10)
            .atZone(testZone).toInstant().toEpochMilli()
        val yesterdaySnap = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.plugin.luckymoney.ui.LuckyMoneyNewDetailUI",
            texts = listOf(
                "红包记录",
                "不只是面筋（满15免费配送）的拼手气红包",
                "恭喜发财，大吉大利",
                "0.01",
                "元",
                "已存入零钱，可直接消费",
                "回复表情到聊天",
                "70个红包，9秒被抢光",
                "路人甲",
                "0.08元",
                "16:02",
                "手气最佳",
                "我",
                "0.01元",
                "16:02"
            ),
            capturedAtMillis = yesterday160210
        )
        val yesterdayOutcome = screenParser.parse(yesterdaySnap, aliases, accounts, categories)
        val rYesterday = orchestrator.handleScreenCapture(yesterdaySnap, yesterdayOutcome)
        assertEquals(ParseStatus.MATCHED_LOCAL, rYesterday.status)
        assertEquals(1, promptTriggerCount)

        // 今天 16:20（delta > 2 min）补看今天 16:02 抢到的新群红包（70个红包，6秒被抢光，手气最佳为 永远快乐）
        val today1620 = LocalDateTime.of(2026, 12, 1, 16, 20, 0)
            .atZone(testZone).toInstant().toEpochMilli()
        val todaySnap = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.plugin.luckymoney.ui.LuckyMoneyNewDetailUI",
            texts = listOf(
                "红包记录",
                "不只是面筋（满15免费配送）的拼手气红包",
                "恭喜发财，大吉大利",
                "0.01",
                "元",
                "已存入零钱，可直接消费",
                "回复表情到聊天",
                "70个红包，6秒被抢光",
                "永远快乐",
                "0.07元",
                "16:02",
                "手气最佳",
                "我",
                "0.01元",
                "16:02"
            ),
            capturedAtMillis = today1620
        )
        val todayOutcome = screenParser.parse(todaySnap, aliases, accounts, categories)
        val rToday = orchestrator.handleScreenCapture(todaySnap, todayOutcome)
        assertEquals(ParseStatus.MATCHED_LOCAL, rToday.status)
        assertFalse(rToday.mergedIntoExisting)
        assertNotEquals(rYesterday.transactionId, rToday.transactionId)
        assertEquals(2, transactionDao.getAll().size)
        assertEquals(2, promptTriggerCount)
    }

    @Test
    fun recordsDistinctGroupRedPacketsWithinTwoMinutesRegardlessOfSmallAmountOrSameAmount() = runTest {
        val testZone = ZoneId.of("Asia/Shanghai")
        val orchestrator = buildOrchestrator(zoneId = testZone)
        val screenParser = ScreenBillParser(zoneId = testZone)
        val accounts = accountDao.getAll()
        val aliases = aliasDao.getEnabled()
        val categories = categoryDao.getAll()

        // 1. 16:02:10 抢到第一笔 0.02 元群红包
        val t1 = LocalDateTime.of(2026, 12, 1, 16, 2, 10)
            .atZone(testZone).toInstant().toEpochMilli()
        val snap1 = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.plugin.luckymoney.ui.LuckyMoneyNewDetailUI",
            texts = listOf(
                "红包记录",
                "不只是面筋（满15免费配送）的拼手气红包",
                "恭喜发财，大吉大利",
                "0.02",
                "元",
                "已存入零钱，可直接消费",
                "70个红包，5秒被抢光",
                "路人甲",
                "0.09元",
                "16:02",
                "手气最佳",
                "我",
                "0.02元",
                "16:02"
            ),
            capturedAtMillis = t1
        )
        val r1 = orchestrator.handleScreenCapture(snap1, screenParser.parse(snap1, aliases, accounts, categories))
        assertEquals(ParseStatus.MATCHED_LOCAL, r1.status)
        assertFalse(r1.mergedIntoExisting)

        // 2. 30 秒后抢到第二笔 0.01 元群红包（仅差 0.01 元，绝不因同币种容差被吞并）
        val t2 = t1 + 30_000L
        val snap2 = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.plugin.luckymoney.ui.LuckyMoneyNewDetailUI",
            texts = listOf(
                "红包记录",
                "不只是面筋（满15免费配送）的拼手气红包",
                "恭喜发财，大吉大利",
                "0.01",
                "元",
                "已存入零钱，可直接消费",
                "70个红包，6秒被抢光",
                "永远快乐",
                "0.07元",
                "16:02",
                "手气最佳",
                "我",
                "0.01元",
                "16:02"
            ),
            capturedAtMillis = t2
        )
        val r2 = orchestrator.handleScreenCapture(snap2, screenParser.parse(snap2, aliases, accounts, categories))
        assertEquals(ParseStatus.MATCHED_LOCAL, r2.status)
        assertFalse(r2.mergedIntoExisting)
        assertNotEquals(r1.transactionId, r2.transactionId)

        // 3. 再过 35 秒抢到第三笔同样是 0.01 元但不同抢光耗时与手气最佳的群红包 -> 同样独立记账
        val t3 = t2 + 35_000L
        val snap3 = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.plugin.luckymoney.ui.LuckyMoneyNewDetailUI",
            texts = listOf(
                "红包记录",
                "不只是面筋（满15免费配送）的拼手气红包",
                "恭喜发财，大吉大利",
                "0.01",
                "元",
                "已存入零钱，可直接消费",
                "70个红包，8秒被抢光",
                "幸运星",
                "0.06元",
                "16:03",
                "手气最佳",
                "我",
                "0.01元",
                "16:03"
            ),
            capturedAtMillis = t3
        )
        val r3 = orchestrator.handleScreenCapture(snap3, screenParser.parse(snap3, aliases, accounts, categories))
        assertEquals(ParseStatus.MATCHED_LOCAL, r3.status)
        assertFalse(r3.mergedIntoExisting)
        assertNotEquals(r1.transactionId, r3.transactionId)
        assertNotEquals(r2.transactionId, r3.transactionId)

        assertEquals(3, transactionDao.getAll().size)
        assertEquals(3, promptTriggerCount)
    }

    @Test
    fun recordsClearScreenLogTitlesForFiveNewShoppingPlatforms() = runTest {
        val orchestrator = buildOrchestrator()
        val screenParser = ScreenBillParser()
        val accounts = accountDao.getAll()
        val aliases = aliasDao.getEnabled()
        val categories = categoryDao.getAll()
        val baseTime = 1_733_100_000_000L

        val samples = listOf(
            Triple("com.xingin.xhs", "com.xingin.xhs.order.OrderDetailActivity", "小红书订单详情页") to listOf(
                "订单详情", "买家已付款", "兰蔻官方旗舰店 >", "兰蔻极光水精华 150ml", "实付款 ¥420.00", "订单号：XHS001"
            ),
            Triple("com.shizhuang.duapp", "com.shizhuang.duapp.trade.OrderDetailActivity", "得物订单详情页") to listOf(
                "订单详情", "已付款", "得物", "Nike Dunk Low 熊猫配色", "实付款 ¥699.00", "订单号：DW001"
            ),
            Triple("com.achievo.vipshop", "com.achievo.vipshop.pay.PayResultActivity", "唯品会支付成功页") to listOf(
                "支付成功", "波司登官方旗舰店", "¥899.00", "查看订单"
            ),
            Triple("com.wudaokou.hippo", "com.wudaokou.hippo.order.OrderDetailActivity", "盒马订单详情页") to listOf(
                "订单详情", "已付款", "盒马鲜生", "挪威三文鱼切片 200g x1", "实付款 ¥49.90", "订单号：HM001"
            ),
            Triple("cn.samsclub.app", "cn.samsclub.app.pay.PayActivity", "山姆支付成功页") to listOf(
                "支付成功", "山姆会员商店", "¥68.00", "查看订单"
            )
        )

        samples.forEachIndexed { idx, (meta, texts) ->
            val (pkg, cls, expectedTitle) = meta
            val snapshot = ScreenSnapshot(
                packageName = pkg,
                className = cls,
                texts = texts,
                capturedAtMillis = baseTime + idx * 120_000L
            )
            val outcome = screenParser.parse(snapshot, aliases, accounts, categories)
            val result = orchestrator.handleScreenCapture(snapshot, outcome)
            val log = rawLogDao.getById(result.logId)!!
            assertEquals("Expected title for $pkg", expectedTitle, log.title)
        }
    }

    @Test
    fun billDetailEnrichingRecentPaySuccess_mergesGoodsNoteAndAppliesPlatformExclusiveTags() = runTest {
        val orchestrator = buildOrchestrator()
        val baseTime = 1_733_200_000_000L
        val wechatWallet = accountDao.getByName("微信零钱")!!
        val amountMicros = MoneyAmount.parseToMicros("89.00")!!

        // 1. 支付成功页先入库（空备注 + 泛化平台标签 淘宝）
        val paySnap = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "WalletPaidSuccessUI",
            texts = listOf("支付成功", "拼多多平台商户", "¥89.00", "完成"),
            capturedAtMillis = baseTime
        )
        val payOutcome = ScreenParseOutcome(
            pageKind = ScreenPageKind.PAY_SUCCESS,
            draft = ParsedBillDraft(
                type = TransactionType.EXPENSE,
                origAmountMicros = amountMicros,
                origCurrency = "CNY",
                accountId = wechatWallet.id,
                categoryId = null,
                merchant = "拼多多平台商户",
                note = "支付成功",
                timestamp = baseTime,
                confidence = 0.92f,
                parserUsed = "SCREEN_PAY_SUCCESS",
                tags = "拼多多"
            )
        )
        val r1 = orchestrator.handleScreenCapture(paySnap, payOutcome)
        assertEquals(ParseStatus.MATCHED_LOCAL, r1.status)

        // 2. 25 秒后进入账单详情页，补入商品名 + 单号 + 若带入冲突平台标签(如 淘宝)与非平台标签(如 刚需)
        val detailOrderNo = "420000999988887777"
        val detailSnap = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "MMWebViewUI",
            texts = listOf("账单详情", "拼多多平台商户", "-89.00", "商品", "纯棉床上四件套", "交易单号", detailOrderNo),
            capturedAtMillis = baseTime + 25_000L
        )
        val detailOutcome = ScreenParseOutcome(
            pageKind = ScreenPageKind.BILL_DETAIL,
            orderNo = detailOrderNo,
            draft = ParsedBillDraft(
                type = TransactionType.EXPENSE,
                origAmountMicros = amountMicros,
                origCurrency = "CNY",
                accountId = wechatWallet.id,
                categoryId = null,
                merchant = "拼多多平台商户",
                note = "纯棉床上四件套",
                timestamp = baseTime,
                confidence = 0.95f,
                parserUsed = "SCREEN_BILL_DETAIL",
                externalOrderNo = detailOrderNo,
                tags = "淘宝,刚需"
            )
        )
        val r2 = orchestrator.handleScreenCapture(detailSnap, detailOutcome)
        assertEquals(ParseStatus.MERGED_DEDUP, r2.status)
        assertEquals(r1.transactionId, r2.transactionId)

        val mergedTx = transactionDao.getById(r1.transactionId!!)!!
        assertTrue("Expected BILL_DETAIL goods note to be merged, got: ${mergedTx.note}", mergedTx.note.contains("纯棉床上四件套"))
        assertTrue("Expected orderNo in merged note, got: ${mergedTx.note}", mergedTx.note.contains(detailOrderNo))
        assertFalse("Generic PAY_SUCCESS boilerplate must be dropped: ${mergedTx.note}", mergedTx.note.contains("支付成功"))
        val mergedTags = com.yubrae.app.data.db.TagTextCodec.parse(mergedTx.tags)
        assertTrue("Non-platform tag 刚需 must be merged: $mergedTags", mergedTags.contains("刚需"))
        assertEquals(
            "Platform tags must remain mutually exclusive (only 1 platform tag): $mergedTags",
            1,
            mergedTags.count { it in LocalRuleParser.SHOPPING_PLATFORM_TAGS }
        )
        assertTrue("Original platform 拼多多 should win over conflicting 淘宝: $mergedTags", mergedTags.contains("拼多多"))
    }

    @Test
    fun deduplicatesPinduoduoOrderDetailWithinHoursAfterAlipayNotificationAndEnrichesSilently() = runTest {
        val orchestrator = buildOrchestrator()
        val testZone = ZoneId.of("Asia/Shanghai")
        val screenParser = ScreenBillParser(zoneId = testZone)
        val baseTime = LocalDateTime.of(2026, 12, 1, 14, 0, 0)
            .atZone(testZone).toInstant().toEpochMilli()

        // 1. 4 小时前通过支付宝通知记录「拼多多平台商户 ¥26.49」
        val notifResult = orchestrator.handleIncomingCapture(
            CaptureInput(
                channel = CaptureChannel.NOTIFICATION,
                sourcePackage = "com.eg.android.AlipayGphone",
                title = "支付宝",
                content = "你向拼多多平台商户付款26.49元",
                timestamp = baseTime
            )
        )
        assertEquals(ParseStatus.MATCHED_LOCAL, notifResult.status)
        assertEquals(1, promptTriggerCount)
        val initialTx = transactionDao.getById(notifResult.transactionId!!)!!
        assertEquals("拼多多平台商户", initialTx.merchant)

        // 2. 4 小时后打开拼多多订单详情（无显式时间、无单号、卖家已发货）-> MERGED_DEDUP、0 新弹窗、静默补全店铺与商品
        val pddSnap = ScreenSnapshot(
            packageName = "com.xunmeng.pinduoduo",
            className = "com.xunmeng.pinduoduo.activity.NewPageActivity",
            texts = listOf(
                "订单详情",
                "卖家已发货",
                "洁柔官方旗舰店 >",
                "洁柔抽纸整箱装 24包",
                "实付款 ¥26.49"
            ),
            capturedAtMillis = baseTime + 4L * 3_600_000L
        )
        val pddOutcome = screenParser.parse(pddSnap, aliasDao.getEnabled(), accountDao.getAll(), categoryDao.getAll())
        assertEquals(ScreenPageKind.ORDER_DETAIL, pddOutcome.pageKind)
        assertFalse(pddOutcome.hasExplicitTimestamp)
        assertTrue(pddOutcome.isPostFulfillmentReview)

        val mergeResult = orchestrator.handleScreenCapture(pddSnap, pddOutcome)
        assertEquals(ParseStatus.MERGED_DEDUP, mergeResult.status)
        assertTrue(mergeResult.mergedIntoExisting)
        assertEquals(notifResult.transactionId, mergeResult.transactionId)
        assertEquals(1, promptTriggerCount)
        assertEquals(1, transactionDao.getAll().size)

        val enrichedTx = transactionDao.getById(notifResult.transactionId!!)!!
        assertEquals("洁柔官方旗舰店", enrichedTx.merchant)
        assertTrue("Expected goods summary in note, got: ${enrichedTx.note}", enrichedTx.note.contains("洁柔抽纸整箱装"))
        assertEquals(baseTime, enrichedTx.timestamp)

        // 3. 同样验证「买家已付款」且无显式时间无单号在 6 小时后打开 -> 同样 MERGED_DEDUP 补全店铺与商品
        val notif2 = orchestrator.handleIncomingCapture(
            CaptureInput(
                channel = CaptureChannel.NOTIFICATION,
                sourcePackage = "com.eg.android.AlipayGphone",
                title = "支付宝",
                content = "你向拼多多平台商户付款39.90元",
                timestamp = baseTime + 60_000L
            )
        )
        assertEquals(ParseStatus.MATCHED_LOCAL, notif2.status)
        assertEquals(2, promptTriggerCount)

        val pddPaidSnap = ScreenSnapshot(
            packageName = "com.xunmeng.pinduoduo",
            className = "com.xunmeng.pinduoduo.activity.NewPageActivity",
            texts = listOf(
                "订单详情",
                "买家已付款",
                "南极人家纺旗舰店 >",
                "全棉枕套一对装",
                "实付款 ¥39.90"
            ),
            capturedAtMillis = baseTime + 6L * 3_600_000L
        )
        val pddPaidOutcome = screenParser.parse(pddPaidSnap, aliasDao.getEnabled(), accountDao.getAll(), categoryDao.getAll())
        assertEquals(ScreenPageKind.ORDER_DETAIL, pddPaidOutcome.pageKind)
        assertFalse(pddPaidOutcome.hasExplicitTimestamp)
        assertFalse(pddPaidOutcome.isPostFulfillmentReview)

        val mergePaidResult = orchestrator.handleScreenCapture(pddPaidSnap, pddPaidOutcome)
        assertEquals(ParseStatus.MERGED_DEDUP, mergePaidResult.status)
        assertTrue(mergePaidResult.mergedIntoExisting)
        assertEquals(notif2.transactionId, mergePaidResult.transactionId)
        assertEquals(2, promptTriggerCount)
        assertEquals(2, transactionDao.getAll().size)

        val enrichedPaidTx = transactionDao.getById(notif2.transactionId!!)!!
        assertEquals("南极人家纺旗舰店", enrichedPaidTx.merchant)
        assertTrue("Expected goods summary in note, got: ${enrichedPaidTx.note}", enrichedPaidTx.note.contains("全棉枕套"))
    }

    @Test
    fun deduplicatesTimelessTaobaoOrderDetailAgainstThreeDayOldRecordWithoutMutatingHistory() = runTest {
        val orchestrator = buildOrchestrator()
        val testZone = ZoneId.of("Asia/Shanghai")
        val screenParser = ScreenBillParser(zoneId = testZone)
        val alipayWallet = accountDao.getByName("支付宝")!!
        val dailyShopping = categoryDao.findByNameAndType("日用购物", TransactionType.EXPENSE)!!

        val threeDaysAgo = LocalDateTime.of(2026, 11, 28, 15, 20, 0)
            .atZone(testZone).toInstant().toEpochMilli()
        val nowMillis = LocalDateTime.of(2026, 12, 1, 18, 0, 0)
            .atZone(testZone).toInstant().toEpochMilli()

        val oldTxId = transactionDao.insert(
            TransactionEntity(
                type = TransactionType.EXPENSE,
                timestamp = threeDaysAgo,
                origAmountMicros = MoneyAmount.parseToMicros("79.90")!!,
                origCurrency = "CNY",
                accountId = alipayWallet.id,
                accountAmountMicros = MoneyAmount.parseToMicros("79.90")!!,
                accountCurrency = "CNY",
                categoryId = dailyShopping.id,
                merchant = "淘宝",
                note = "旧淘宝账单原备注",
                tags = "淘宝",
                sourceType = CaptureChannel.NOTIFICATION,
                status = TransactionStatus.CONFIRMED
            )
        )

        val taobaoSnap = ScreenSnapshot(
            packageName = "com.taobao.taobao",
            className = "com.taobao.order.detail.OrderDetailActivity",
            texts = listOf(
                "订单详情",
                "待收货",
                "三只松鼠官方旗舰店 >",
                "每日坚果大礼包 750g",
                "实付款 ¥79.90"
            ),
            capturedAtMillis = nowMillis
        )
        val outcome = screenParser.parse(taobaoSnap, aliasDao.getEnabled(), accountDao.getAll(), categoryDao.getAll())
        assertEquals(ScreenPageKind.ORDER_DETAIL, outcome.pageKind)
        assertFalse(outcome.hasExplicitTimestamp)

        val result = orchestrator.handleScreenCapture(taobaoSnap, outcome)
        assertEquals(ParseStatus.MERGED_DEDUP, result.status)
        assertTrue(result.mergedIntoExisting)
        assertEquals(oldTxId, result.transactionId)
        assertEquals(1, transactionDao.getAll().size)
        assertEquals(0, promptTriggerCount)

        // 超过 24 小时（3 天）历史交易的时间戳与内容必须保持原样
        val preserved = transactionDao.getById(oldTxId)!!
        assertEquals(threeDaysAgo, preserved.timestamp)
        assertEquals("淘宝", preserved.merchant)
        assertEquals("旧淘宝账单原备注", preserved.note)
    }

    @Test
    fun deduplicatesSamePackageReopenedOrderDetailAfter20MinutesFromCheckoutOrOrderDetail() = runTest {
        val orchestrator = buildOrchestrator()
        val testZone = ZoneId.of("Asia/Shanghai")
        val screenParser = ScreenBillParser(zoneId = testZone)
        val tracker = CheckoutSessionTracker()
        val accounts = accountDao.getAll()
        val aliases = aliasDao.getEnabled()
        val categories = categoryDao.getAll()

        val baseTime = LocalDateTime.of(2026, 12, 1, 12, 0, 0)
            .atZone(testZone).toInstant().toEpochMilli()

        // 1. 先由 CheckoutSessionTracker (SCREEN_CHECKOUT_CONFIRMED) 落账
        val stage0 = ScreenSnapshot(
            packageName = "com.xunmeng.pinduoduo",
            className = "com.xunmeng.pinduoduo.activity.ConfirmOrderActivity",
            texts = listOf("确认订单", "良品铺子旗舰店 >", "芒果干组合装 x1", "实付 ¥35.80", "立即支付"),
            capturedAtMillis = baseTime
        )
        tracker.recordCheckout(screenParser.extractPendingCheckout(stage0)!!)
        val confirmSnap = ScreenSnapshot(
            packageName = "com.xunmeng.pinduoduo",
            className = "com.xunmeng.pinduoduo.pay.PaySuccessActivity",
            texts = listOf("支付成功", "查看订单", "良品铺子旗舰店"),
            capturedAtMillis = baseTime + 5_000L
        )
        val signal = screenParser.detectCheckoutCompletionSignal(confirmSnap)!!
        val confirmedOutcome = tracker.consumeIfConfirmed(confirmSnap, signal, screenParser, aliases, accounts, categories)!!
        assertEquals("SCREEN_CHECKOUT_CONFIRMED", confirmedOutcome.draft!!.parserUsed)

        val r1 = orchestrator.handleScreenCapture(confirmSnap, confirmedOutcome)
        assertEquals(ParseStatus.MATCHED_LOCAL, r1.status)
        assertEquals(1, promptTriggerCount)
        assertEquals(1, transactionDao.getAll().size)

        // 2. 20 分钟后再次打开同一拼多多订单详情（无单号、待收货）-> MERGED_DEDUP、0 新弹窗
        val reopenSnap = ScreenSnapshot(
            packageName = "com.xunmeng.pinduoduo",
            className = "com.xunmeng.pinduoduo.activity.NewPageActivity",
            texts = listOf(
                "订单详情",
                "待收货",
                "良品铺子旗舰店 >",
                "芒果干组合装 x1",
                "实付款 ¥35.80"
            ),
            capturedAtMillis = baseTime + 20L * 60_000L
        )
        val reopenOutcome = screenParser.parse(reopenSnap, aliases, accounts, categories)
        assertEquals(ScreenPageKind.ORDER_DETAIL, reopenOutcome.pageKind)
        assertTrue(reopenOutcome.isPostFulfillmentReview)

        val r2 = orchestrator.handleScreenCapture(reopenSnap, reopenOutcome)
        assertEquals(ParseStatus.MERGED_DEDUP, r2.status)
        assertTrue(r2.mergedIntoExisting)
        assertEquals(r1.transactionId, r2.transactionId)
        assertEquals(1, promptTriggerCount)
        assertEquals(1, transactionDao.getAll().size)
    }

    @Test
    fun ignoresUnmatchedSplitSubOrderLogisticsReviewAndHistoricalOrderDetailWithoutCreatingOrPrompting() = runTest {
        val orchestrator = buildOrchestrator()
        val testZone = ZoneId.of("Asia/Shanghai")
        val screenParser = ScreenBillParser(zoneId = testZone)
        val alipayWallet = accountDao.getByName("支付宝")!!
        val dailyShopping = categoryDao.findByNameAndType("日用购物", TransactionType.EXPENSE)!!

        val nowMillis = LocalDateTime.of(2026, 12, 1, 18, 0, 0)
            .atZone(testZone).toInstant().toEpochMilli()

        // 1. 数据库已存在合并付款原单 ¥150.00
        transactionDao.insert(
            TransactionEntity(
                type = TransactionType.EXPENSE,
                timestamp = nowMillis - 3_600_000L,
                origAmountMicros = MoneyAmount.parseToMicros("150.00")!!,
                origCurrency = "CNY",
                accountId = alipayWallet.id,
                accountAmountMicros = MoneyAmount.parseToMicros("150.00")!!,
                accountCurrency = "CNY",
                categoryId = dailyShopping.id,
                merchant = "淘宝",
                tags = "淘宝",
                sourceType = CaptureChannel.NOTIFICATION,
                status = TransactionStatus.CONFIRMED
            )
        )

        // 2. 打开合并付款拆单子单 ¥68.00（卖家已发货 / 待收货 / 已签收 / 已完成）-> 均返回 IGNORED、0 新建、0 弹窗
        for (statusText in listOf("卖家已发货", "待收货", "已签收", "已完成")) {
            val splitSnap = ScreenSnapshot(
                packageName = "com.taobao.taobao",
                className = "com.taobao.order.detail.OrderDetailActivity",
                texts = listOf(
                    "订单详情",
                    statusText,
                    "品牌服饰旗舰店 >",
                    "纯棉卫衣",
                    "实付款 ¥68.00"
                ),
                capturedAtMillis = nowMillis + 60_000L
            )
            val outcome = screenParser.parse(splitSnap, aliasDao.getEnabled(), accountDao.getAll(), categoryDao.getAll())
            assertEquals(ScreenPageKind.ORDER_DETAIL, outcome.pageKind)
            assertTrue("Expected isPostFulfillmentReview=true for '$statusText'", outcome.isPostFulfillmentReview)

            val res = orchestrator.handleScreenCapture(splitSnap, outcome)
            assertEquals(ParseStatus.IGNORED, res.status)
            assertNull(res.transactionId)
            assertFalse(res.mergedIntoExisting)
        }

        // 3. 显式下单时间为 2 小时前（无同金额旧单）-> IGNORED、0 新建、0 弹窗
        val oldTimeSnap = ScreenSnapshot(
            packageName = "com.jingdong.app.mall",
            className = "com.jd.order.OrderDetailActivity",
            texts = listOf(
                "订单详情",
                "买家已付款",
                "罗技官方旗舰店 >",
                "无线鼠标",
                "下单时间", "2026-12-01 16:00:00",
                "实付款 ¥199.00"
            ),
            capturedAtMillis = nowMillis
        )
        val oldOutcome = screenParser.parse(oldTimeSnap, aliasDao.getEnabled(), accountDao.getAll(), categoryDao.getAll())
        assertEquals(ScreenPageKind.ORDER_DETAIL, oldOutcome.pageKind)
        assertTrue(oldOutcome.hasExplicitTimestamp)
        assertTrue(oldOutcome.isPostFulfillmentReview)

        val oldRes = orchestrator.handleScreenCapture(oldTimeSnap, oldOutcome)
        assertEquals(ParseStatus.IGNORED, oldRes.status)
        assertNull(oldRes.transactionId)
        assertEquals(1, transactionDao.getAll().size)
        assertEquals(0, promptTriggerCount)
    }

    @Test
    fun allowsNextDayCheckoutSessionPurchaseAtSameStoreAndPriceAndDistinctOrderNosAndIgnoresTaglessBankSms() = runTest {
        val orchestrator = buildOrchestrator()
        val testZone = ZoneId.of("Asia/Shanghai")
        val screenParser = ScreenBillParser(zoneId = testZone)
        val tracker = CheckoutSessionTracker()
        val accounts = accountDao.getAll()
        val aliases = aliasDao.getEnabled()
        val categories = categoryDao.getAll()
        val cmbCard = accountDao.getByName("招商信用卡6688")!!

        val day1Time = LocalDateTime.of(2026, 12, 1, 9, 0, 0)
            .atZone(testZone).toInstant().toEpochMilli()
        val day2Time = LocalDateTime.of(2026, 12, 2, 9, 5, 0)
            .atZone(testZone).toInstant().toEpochMilli()

        // 1. 第一天经过 CheckoutSessionTracker 购买 ¥12.98 饮品
        val stage0Day1 = ScreenSnapshot(
            packageName = "com.taobao.taobao",
            className = "com.taobao.order.ConfirmOrderActivity",
            texts = listOf("淘宝闪购", "确认订单", "瑞幸咖啡(观音桥店) >", "生椰拿铁 x1", "实付 ¥12.98", "提交订单"),
            capturedAtMillis = day1Time
        )
        tracker.recordCheckout(screenParser.extractPendingCheckout(stage0Day1)!!)
        val confirmDay1 = ScreenSnapshot(
            packageName = "com.taobao.taobao",
            className = "com.taobao.pay.PaySuccessActivity",
            texts = listOf("支付成功", "查看订单", "返回首页"),
            capturedAtMillis = day1Time + 6_000L
        )
        val outDay1 = tracker.consumeIfConfirmed(
            confirmDay1,
            screenParser.detectCheckoutCompletionSignal(confirmDay1)!!,
            screenParser, aliases, accounts, categories
        )!!
        val rDay1 = orchestrator.handleScreenCapture(confirmDay1, outDay1)
        assertEquals(ParseStatus.MATCHED_LOCAL, rDay1.status)
        assertEquals(1, promptTriggerCount)

        // 2. 次日经过 CheckoutSessionTracker 购买同店同价 ¥12.98 -> 正常记为第 2 笔并弹窗，绝不误吞
        val stage0Day2 = stage0Day1.copy(capturedAtMillis = day2Time)
        tracker.recordCheckout(screenParser.extractPendingCheckout(stage0Day2)!!)
        val confirmDay2 = confirmDay1.copy(capturedAtMillis = day2Time + 6_000L)
        val outDay2 = tracker.consumeIfConfirmed(
            confirmDay2,
            screenParser.detectCheckoutCompletionSignal(confirmDay2)!!,
            screenParser, aliases, accounts, categories
        )!!
        val rDay2 = orchestrator.handleScreenCapture(confirmDay2, outDay2)
        assertEquals(ParseStatus.MATCHED_LOCAL, rDay2.status)
        assertFalse(rDay2.mergedIntoExisting)
        assertNotEquals(rDay1.transactionId, rDay2.transactionId)
        assertEquals(2, promptTriggerCount)
        assertEquals(2, transactionDao.getAll().size)

        // 3. 同平台不同订单号的新单（¥49.90）不误合并
        val order1Snap = ScreenSnapshot(
            packageName = "com.xunmeng.pinduoduo",
            className = "com.xunmeng.pinduoduo.activity.NewPageActivity",
            texts = listOf("订单详情", "买家已付款", "严选好物旗舰店 >", "收纳箱 x1", "实付款 ¥49.90", "订单编号：PDD202612020001"),
            capturedAtMillis = day2Time + 60_000L
        )
        val rOrder1 = orchestrator.handleScreenCapture(
            order1Snap,
            screenParser.parse(order1Snap, aliases, accounts, categories)
        )
        assertEquals(ParseStatus.MATCHED_LOCAL, rOrder1.status)
        val order2Snap = order1Snap.copy(
            texts = listOf("订单详情", "买家已付款", "严选好物旗舰店 >", "收纳箱 x1", "实付款 ¥49.90", "订单编号：PDD202612020002"),
            capturedAtMillis = day2Time + 120_000L
        )
        val rOrder2 = orchestrator.handleScreenCapture(
            order2Snap,
            screenParser.parse(order2Snap, aliases, accounts, categories)
        )
        assertEquals(ParseStatus.MATCHED_LOCAL, rOrder2.status)
        assertFalse(rOrder2.mergedIntoExisting)
        assertNotEquals(rOrder1.transactionId, rOrder2.transactionId)
        assertEquals(4, transactionDao.getAll().size)

        // 4. 无任何平台标签的泛化银行短信（4 小时前 ¥66.60）不误吞刚下单的无单号拼多多新单
        val bankSmsRes = orchestrator.handleIncomingCapture(
            CaptureInput(
                channel = CaptureChannel.SMS,
                sourcePackage = "95555",
                title = "短信 (95555)",
                content = "【招商银行】您尾号6688信用卡消费人民币66.60元",
                timestamp = day2Time - 4L * 3_600_000L
            )
        )
        assertEquals(ParseStatus.MATCHED_LOCAL, bankSmsRes.status)
        assertEquals(cmbCard.id, transactionDao.getById(bankSmsRes.transactionId!!)!!.accountId)

        val freshPddNoOrderSnap = ScreenSnapshot(
            packageName = "com.xunmeng.pinduoduo",
            className = "com.xunmeng.pinduoduo.activity.NewPageActivity",
            texts = listOf("订单详情", "买家已付款", "家居精选旗舰店 >", "乳胶枕 x1", "实付款 ¥66.60"),
            capturedAtMillis = day2Time + 300_000L
        )
        val rFreshPdd = orchestrator.handleScreenCapture(
            freshPddNoOrderSnap,
            screenParser.parse(freshPddNoOrderSnap, aliases, accounts, categories)
        )
        assertEquals(ParseStatus.MATCHED_LOCAL, rFreshPdd.status)
        assertFalse(rFreshPdd.mergedIntoExisting)
        assertNotEquals(bankSmsRes.transactionId, rFreshPdd.transactionId)
        assertEquals(6, transactionDao.getAll().size)
    }

    @Test
    fun deduplicatesExplicitTimestampOrderDetailWithin30MinutesAgainstHistoricalTransaction() = runTest {
        val orchestrator = buildOrchestrator()
        val testZone = ZoneId.of("Asia/Shanghai")
        val screenParser = ScreenBillParser(zoneId = testZone)
        val alipayWallet = accountDao.getByName("支付宝")!!
        val dailyShopping = categoryDao.findByNameAndType("日用购物", TransactionType.EXPENSE)!!

        val orderPlacedTime = LocalDateTime.of(2026, 11, 25, 14, 20, 0)
            .atZone(testZone).toInstant().toEpochMilli()
        val paidTime = orderPlacedTime + 12L * 60_000L // 相差 12 分钟（在 ±30 分钟内）
        val nowMillis = LocalDateTime.of(2026, 12, 1, 18, 0, 0)
            .atZone(testZone).toInstant().toEpochMilli()

        val histTxId = transactionDao.insert(
            TransactionEntity(
                type = TransactionType.EXPENSE,
                timestamp = paidTime,
                origAmountMicros = MoneyAmount.parseToMicros("58.80")!!,
                origCurrency = "CNY",
                accountId = alipayWallet.id,
                accountAmountMicros = MoneyAmount.parseToMicros("58.80")!!,
                accountCurrency = "CNY",
                categoryId = dailyShopping.id,
                merchant = "淘宝",
                note = "支付宝付款58.80元",
                tags = "淘宝",
                sourceType = CaptureChannel.NOTIFICATION,
                status = TransactionStatus.CONFIRMED
            )
        )

        val snap = ScreenSnapshot(
            packageName = "com.taobao.taobao",
            className = "com.taobao.order.detail.OrderDetailActivity",
            texts = listOf(
                "订单详情",
                "已签收",
                "图灵图书旗舰店 >",
                "深入理解Kotlin协程",
                "下单时间", "2026-11-25 14:20:00",
                "实付款 ¥58.80"
            ),
            capturedAtMillis = nowMillis
        )
        val outcome = screenParser.parse(snap, aliasDao.getEnabled(), accountDao.getAll(), categoryDao.getAll())
        assertEquals(ScreenPageKind.ORDER_DETAIL, outcome.pageKind)
        assertTrue(outcome.hasExplicitTimestamp)
        assertTrue(outcome.isPostFulfillmentReview)

        val res = orchestrator.handleScreenCapture(snap, outcome)
        assertEquals(ParseStatus.MERGED_DEDUP, res.status)
        assertTrue(res.mergedIntoExisting)
        assertEquals(histTxId, res.transactionId)
        assertEquals(1, transactionDao.getAll().size)
        assertEquals(0, promptTriggerCount)

        val merged = transactionDao.getById(histTxId)!!
        assertEquals("图灵图书旗舰店", merged.merchant)
        assertTrue(merged.note.contains("深入理解Kotlin协程"))
        assertTrue(merged.timestamp <= paidTime)
    }

    @Test
    fun deduplicatesReopenedAndHistoricalAlipayRedPacketsAcrossTodayTimeOnlyDatelessAndFormalBill() = runTest {
        val testZone = ZoneId.of("Asia/Shanghai")
        val orchestrator = buildOrchestrator(zoneId = testZone)
        val alipayWallet = accountDao.getByName("支付宝")!!
        val yuebaoId = accountDao.insert(
            AccountEntity(name = "余额宝", groupType = AccountGroup.WALLET, currencyCode = "CNY")
        )
        val receivedRpCat = categoryDao.findByNameAndType("收到红包", TransactionType.INCOME)!!
        val otherIncome = categoryDao.findByNameAndType("其他收入", TransactionType.INCOME)!!
        val amount30 = MoneyAmount.parseToMicros("30.00")!!
        val amount1888 = MoneyAmount.parseToMicros("18.88")!!

        val claimTime = LocalDateTime.of(2026, 12, 19, 19, 30, 57)
            .atZone(testZone).toInstant().toEpochMilli()
        val initialCaptureTime = claimTime + 5_000L

        // 1. 首次捕获支付宝口令红包详情页（「今天 19:30:57」）-> 正常落账并弹一次确认
        val firstTexts = listOf(
            "下拉查看封面",
            "锅王胡师傅发的红包",
            "口令红包",
            "30.00",
            "元",
            "领取成功，已存入余额",
            "红包答谢",
            "0.01元",
            "0.07元",
            "0.04元",
            "发红包",
            "答谢红包若24小时内未被领，将自动到账收方账户余额",
            "我",
            "今天 19:30:57",
            "30.00元",
            "查看红包记录"
        )
        val firstSnap = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "com.alipay.mobile.nebulax.integration.mpaas.activity.NebulaActivity",
            texts = firstTexts,
            capturedAtMillis = initialCaptureTime
        )
        val firstOutcome = ScreenParseOutcome(
            pageKind = ScreenPageKind.BILL_DETAIL,
            draft = ParsedBillDraft(
                type = TransactionType.INCOME,
                origAmountMicros = amount30,
                origCurrency = "CNY",
                accountId = alipayWallet.id,
                categoryId = receivedRpCat.id,
                categoryName = receivedRpCat.name,
                merchant = "锅王胡师傅",
                note = "",
                timestamp = claimTime,
                parserUsed = "SCREEN_BILL_DETAIL"
            ),
            summaryText = firstTexts.joinToString("\n")
        )
        val r1 = orchestrator.handleScreenCapture(firstSnap, firstOutcome)
        assertEquals(ParseStatus.MATCHED_LOCAL, r1.status)
        assertFalse(r1.mergedIntoExisting)
        assertNotNull(r1.transactionId)
        assertEquals("锅王胡师傅", transactionDao.getById(r1.transactionId!!)!!.merchant)
        assertEquals("", transactionDao.getById(r1.transactionId!!)!!.note)
        assertEquals(1, transactionDao.getAll().size)
        assertEquals(1, promptTriggerCount)

        // 2. 当天 2 小时后再次重开同一红包详情页（仍显示「今天 19:30:57」）-> 防重不记重、不重复弹窗
        val reopenTodayTime = LocalDateTime.of(2026, 12, 19, 21, 30, 0)
            .atZone(testZone).toInstant().toEpochMilli()
        val r2 = orchestrator.handleScreenCapture(
            firstSnap.copy(capturedAtMillis = reopenTodayTime),
            firstOutcome
        )
        assertEquals(ParseStatus.MERGED_DEDUP, r2.status)
        assertTrue(r2.mergedIntoExisting)
        assertEquals(r1.transactionId, r2.transactionId)
        assertEquals("锅王胡师傅", transactionDao.getById(r1.transactionId!!)!!.merchant)
        assertEquals("", transactionDao.getById(r1.transactionId!!)!!.note)
        assertEquals(1, transactionDao.getAll().size)
        assertEquals(1, promptTriggerCount)

        // 3. 随后打开支付宝正式账单详情页（merchant="支付宝红包", 带交易单号、无发送者）-> 合并补齐单号并保留发送者商户与「收到红包」分类
        val formalOrderNo = "202612192200148899001122"
        val formalTexts = listOf(
            "账单详情",
            "支付宝红包",
            "+30.00",
            "交易成功",
            "创建时间", "2026-12-19 19:30:57",
            "收款方式", "支付宝余额",
            "红包说明", "收到口令红包",
            "交易单号", formalOrderNo
        )
        val formalSnap = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "com.alipay.mobile.bill.detail.ui.BillDetailActivity",
            texts = formalTexts,
            capturedAtMillis = reopenTodayTime + 60_000L
        )
        val formalOutcome = ScreenParseOutcome(
            pageKind = ScreenPageKind.BILL_DETAIL,
            orderNo = formalOrderNo,
            draft = ParsedBillDraft(
                type = TransactionType.INCOME,
                origAmountMicros = amount30,
                origCurrency = "CNY",
                accountId = alipayWallet.id,
                categoryId = otherIncome.id,
                categoryName = otherIncome.name,
                merchant = "支付宝红包",
                note = "",
                timestamp = claimTime,
                parserUsed = "SCREEN_BILL_DETAIL",
                externalOrderNo = formalOrderNo
            ),
            summaryText = formalTexts.joinToString("\n")
        )
        val r3 = orchestrator.handleScreenCapture(formalSnap, formalOutcome)
        assertEquals(ParseStatus.MERGED_DEDUP, r3.status)
        assertTrue(r3.mergedIntoExisting)
        assertEquals(r1.transactionId, r3.transactionId)
        assertEquals(1, transactionDao.getAll().size)
        assertEquals(1, promptTriggerCount)
        val txAfterFormal = transactionDao.getById(r1.transactionId!!)!!
        assertEquals("锅王胡师傅", txAfterFormal.merchant)
        assertEquals("单号:$formalOrderNo", txAfterFormal.note)
        assertEquals(receivedRpCat.id, txAfterFormal.categoryId)

        // 4. 5 天后重开该历史红包，页面仅含裸时间「19:30:57」（无日期）-> 30 天回溯按同发送者 + 同本地时间防重且保留原时间戳
        val fiveDaysLater10Am = LocalDateTime.of(2026, 12, 24, 10, 0, 0)
            .atZone(testZone).toInstant().toEpochMilli()
        val mappedYesterday193057 = LocalDateTime.of(2026, 12, 23, 19, 30, 57)
            .atZone(testZone).toInstant().toEpochMilli()
        val bareTimeTexts = listOf(
            "锅王胡师傅发的红包",
            "口令红包",
            "30.00",
            "元",
            "领取成功，已存入余额",
            "我",
            "19:30:57",
            "30.00元"
        )
        val r4 = orchestrator.handleScreenCapture(
            firstSnap.copy(texts = bareTimeTexts, capturedAtMillis = fiveDaysLater10Am),
            firstOutcome.copy(
                draft = firstOutcome.draft!!.copy(timestamp = mappedYesterday193057),
                summaryText = bareTimeTexts.joinToString("\n")
            )
        )
        assertEquals(ParseStatus.MERGED_DEDUP, r4.status)
        assertTrue(r4.mergedIntoExisting)
        assertEquals(r1.transactionId, r4.transactionId)
        assertEquals(1, transactionDao.getAll().size)
        assertEquals(1, promptTriggerCount)
        assertEquals(claimTime, transactionDao.getById(r1.transactionId!!)!!.timestamp)

        // 5. 6 天后重开该历史红包，首屏无任何时间行（领取列表在视口下方）-> 无日期历史支付宝红包 30 天防重且保留原时间戳
        val sixDaysLater14Pm = LocalDateTime.of(2026, 12, 25, 14, 0, 0)
            .atZone(testZone).toInstant().toEpochMilli()
        val datelessTexts = listOf(
            "下拉查看封面",
            "锅王胡师傅发的红包",
            "口令红包",
            "30.00",
            "元",
            "领取成功，已存入余额",
            "红包答谢",
            "0.01元",
            "发红包",
            "查看红包记录"
        )
        val r5 = orchestrator.handleScreenCapture(
            firstSnap.copy(texts = datelessTexts, capturedAtMillis = sixDaysLater14Pm),
            firstOutcome.copy(
                draft = firstOutcome.draft!!.copy(timestamp = sixDaysLater14Pm),
                summaryText = datelessTexts.joinToString("\n")
            )
        )
        assertEquals(ParseStatus.MERGED_DEDUP, r5.status)
        assertTrue(r5.mergedIntoExisting)
        assertEquals(r1.transactionId, r5.transactionId)
        assertEquals(1, transactionDao.getAll().size)
        assertEquals(1, promptTriggerCount)
        assertEquals(claimTime, transactionDao.getById(r1.transactionId!!)!!.timestamp)

        // 6. 支付宝通知先入账（泛化账户「支付宝」）+ 随后打开支付宝红包详情页（「已存入余额宝」）-> 跨渠道融合升级至余额宝
        val notifTime = LocalDateTime.of(2026, 12, 25, 20, 10, 0)
            .atZone(testZone).toInstant().toEpochMilli()
        val notifTxId = transactionDao.insert(
            TransactionEntity(
                type = TransactionType.INCOME,
                timestamp = notifTime,
                origAmountMicros = amount1888,
                origCurrency = "CNY",
                accountId = alipayWallet.id,
                accountAmountMicros = amount1888,
                accountCurrency = "CNY",
                categoryId = otherIncome.id,
                merchant = "支付宝",
                note = "支付宝交易提醒：收到红包18.88元",
                sourceType = CaptureChannel.NOTIFICATION,
                status = TransactionStatus.PENDING
            )
        )
        rawLogDao.insert(
            RawCaptureLogEntity(
                channel = CaptureChannel.NOTIFICATION,
                sourcePackage = "com.eg.android.AlipayGphone",
                title = "支付宝",
                content = "支付宝交易提醒：收到红包18.88元",
                capturedAt = notifTime,
                parseStatus = ParseStatus.MATCHED_LOCAL,
                parserUsed = "LOCAL_RULE",
                linkedTransactionId = notifTxId
            )
        )
        val yuebaoTexts = listOf(
            "王老板的口令红包",
            "18.88",
            "元",
            "已存入余额宝",
            "我",
            "今天 20:10:05",
            "18.88元"
        )
        val yuebaoSnap = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "com.alipay.mobile.nebulax.integration.mpaas.activity.NebulaActivity",
            texts = yuebaoTexts,
            capturedAtMillis = notifTime + 15_000L
        )
        val yuebaoOutcome = ScreenParseOutcome(
            pageKind = ScreenPageKind.BILL_DETAIL,
            draft = ParsedBillDraft(
                type = TransactionType.INCOME,
                origAmountMicros = amount1888,
                origCurrency = "CNY",
                accountId = yuebaoId,
                categoryId = receivedRpCat.id,
                categoryName = receivedRpCat.name,
                merchant = "王老板",
                note = "",
                timestamp = notifTime + 5_000L,
                parserUsed = "SCREEN_BILL_DETAIL"
            ),
            summaryText = yuebaoTexts.joinToString("\n")
        )
        val r6 = orchestrator.handleScreenCapture(yuebaoSnap, yuebaoOutcome)
        assertEquals(ParseStatus.MERGED_DEDUP, r6.status)
        assertTrue(r6.mergedIntoExisting)
        assertEquals(notifTxId, r6.transactionId)
        assertEquals(2, transactionDao.getAll().size)
        assertEquals(1, promptTriggerCount)
        val mergedYuebaoTx = transactionDao.getById(notifTxId)!!
        assertEquals(yuebaoId, mergedYuebaoTx.accountId)
        assertEquals("王老板", mergedYuebaoTx.merchant)
        assertEquals(receivedRpCat.id, mergedYuebaoTx.categoryId)
        assertFalse(mergedYuebaoTx.note.contains("来自"))
    }

    @Test
    fun doesNotFalselyDeduplicateDistinctAlipayRedPacketsBySenderAmountTimeOrWallet() = runTest {
        val testZone = ZoneId.of("Asia/Shanghai")
        val orchestrator = buildOrchestrator(zoneId = testZone)
        val alipayWallet = accountDao.getByName("支付宝")!!
        val wechatWallet = accountDao.getByName("微信零钱")!!
        val receivedRpCat = categoryDao.findByNameAndType("收到红包", TransactionType.INCOME)!!
        val amount30 = MoneyAmount.parseToMicros("30.00")!!
        val amount3001 = MoneyAmount.parseToMicros("30.01")!!

        val day1Claim = LocalDateTime.of(2026, 12, 19, 19, 30, 57)
            .atZone(testZone).toInstant().toEpochMilli()

        // 1. 基准支付宝红包：2026-12-19 19:30:57 锅王胡师傅 ¥30.00（统一契约：merchant=发送者, note=""）
        val baseTexts = listOf(
            "锅王胡师傅发的红包",
            "口令红包",
            "30.00",
            "元",
            "领取成功，已存入余额",
            "我",
            "今天 19:30:57",
            "30.00元"
        )
        val baseSnap = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "com.alipay.mobile.nebulax.integration.mpaas.activity.NebulaActivity",
            texts = baseTexts,
            capturedAtMillis = day1Claim + 3_000L
        )
        val baseOutcome = ScreenParseOutcome(
            pageKind = ScreenPageKind.BILL_DETAIL,
            draft = ParsedBillDraft(
                type = TransactionType.INCOME,
                origAmountMicros = amount30,
                origCurrency = "CNY",
                accountId = alipayWallet.id,
                categoryId = receivedRpCat.id,
                categoryName = receivedRpCat.name,
                merchant = "锅王胡师傅",
                note = "",
                timestamp = day1Claim,
                parserUsed = "SCREEN_BILL_DETAIL"
            ),
            summaryText = baseTexts.joinToString("\n")
        )
        val r1 = orchestrator.handleScreenCapture(baseSnap, baseOutcome)
        assertEquals(ParseStatus.MATCHED_LOCAL, r1.status)
        assertFalse(r1.mergedIntoExisting)

        // 2. 不同发送者（李师傅发的红包，同金额 ¥30.00，note=""，紧邻 15 秒，无时间行）-> 独立新记一笔
        val diffSenderTexts = listOf("李师傅发的红包", "口令红包", "30.00元", "领取成功，已存入余额")
        val r2 = orchestrator.handleScreenCapture(
            baseSnap.copy(texts = diffSenderTexts, capturedAtMillis = day1Claim + 15_000L),
            baseOutcome.copy(
                draft = baseOutcome.draft!!.copy(merchant = "李师傅", note = "", timestamp = day1Claim + 15_000L),
                summaryText = diffSenderTexts.joinToString("\n")
            )
        )
        assertEquals(ParseStatus.MATCHED_LOCAL, r2.status)
        assertFalse(r2.mergedIntoExisting)
        assertNotEquals(r1.transactionId, r2.transactionId)

        // 3. 不同金额（同发送者锅王胡师傅 ¥30.01，仅差 0.01 元）-> 独立新记一笔
        val diffAmountTexts = listOf("锅王胡师傅发的红包", "30.01元", "领取成功，已存入余额", "今天 19:31:20")
        val r3 = orchestrator.handleScreenCapture(
            baseSnap.copy(texts = diffAmountTexts, capturedAtMillis = day1Claim + 25_000L),
            baseOutcome.copy(
                draft = baseOutcome.draft!!.copy(origAmountMicros = amount3001, timestamp = day1Claim + 23_000L),
                summaryText = diffAmountTexts.joinToString("\n")
            )
        )
        assertEquals(ParseStatus.MATCHED_LOCAL, r3.status)
        assertFalse(r3.mergedIntoExisting)

        // 4. 同日不同时间（锅王胡师傅 ¥30.00，今天 21:05:10）-> 独立新记一笔
        val eveningClaim = LocalDateTime.of(2026, 12, 19, 21, 5, 10)
            .atZone(testZone).toInstant().toEpochMilli()
        val eveningTexts = listOf("锅王胡师傅发的红包", "30.00元", "领取成功，已存入余额", "今天 21:05:10")
        val r4 = orchestrator.handleScreenCapture(
            baseSnap.copy(texts = eveningTexts, capturedAtMillis = eveningClaim + 5_000L),
            baseOutcome.copy(
                draft = baseOutcome.draft!!.copy(timestamp = eveningClaim),
                summaryText = eveningTexts.joinToString("\n")
            )
        )
        assertEquals(ParseStatus.MATCHED_LOCAL, r4.status)
        assertFalse(r4.mergedIntoExisting)

        // 5. 不同日期但同 HH:mm:ss 且页面明确标明「今天 19:30:57」（5 天后 20:00 打开新红包）-> 绝不误并到 5 天前
        val day6Claim = LocalDateTime.of(2026, 12, 24, 19, 30, 57)
            .atZone(testZone).toInstant().toEpochMilli()
        val day6Capture = LocalDateTime.of(2026, 12, 24, 20, 0, 0)
            .atZone(testZone).toInstant().toEpochMilli()
        val r5 = orchestrator.handleScreenCapture(
            baseSnap.copy(capturedAtMillis = day6Capture),
            baseOutcome.copy(draft = baseOutcome.draft!!.copy(timestamp = day6Claim))
        )
        assertEquals(ParseStatus.MATCHED_LOCAL, r5.status)
        assertFalse(r5.mergedIntoExisting)
        assertNotEquals(r1.transactionId, r5.transactionId)

        // 6. 跨钱包红包（微信红包来自锅王胡师傅 ¥30.00，merchant=发送者, note=""，同分钟内）-> 绝不与支付宝红包误合并
        val wechatTexts = listOf("锅王胡师傅的红包", "30.00元", "已存入零钱，可直接消费", "19:31")
        val wechatSnap = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.plugin.luckymoney.ui.LuckyMoneyNewDetailUI",
            texts = wechatTexts,
            capturedAtMillis = day1Claim + 10_000L
        )
        val wechatOutcome = ScreenParseOutcome(
            pageKind = ScreenPageKind.BILL_DETAIL,
            draft = ParsedBillDraft(
                type = TransactionType.INCOME,
                origAmountMicros = amount30,
                origCurrency = "CNY",
                accountId = wechatWallet.id,
                categoryId = receivedRpCat.id,
                categoryName = receivedRpCat.name,
                merchant = "锅王胡师傅",
                note = "",
                timestamp = day1Claim + 5_000L,
                parserUsed = "SCREEN_BILL_DETAIL"
            ),
            summaryText = wechatTexts.joinToString("\n")
        )
        val r6 = orchestrator.handleScreenCapture(wechatSnap, wechatOutcome)
        assertEquals(ParseStatus.MATCHED_LOCAL, r6.status)
        assertFalse(r6.mergedIntoExisting)
        assertNotEquals(r1.transactionId, r6.transactionId)

        val allIds = listOf(r1, r2, r3, r4, r5, r6).mapNotNull { it.transactionId }.toSet()
        assertEquals(6, allIds.size)
        assertEquals(6, transactionDao.getAll().size)
        assertEquals(6, promptTriggerCount)
    }

    @Test
    fun deduplicatesReopenedAndHistoricalQqAndTimRedPacketsAcrossBareTimeDatelessTodayAndLogTitles() = runTest {
        val testZone = ZoneId.of("Asia/Shanghai")
        val orchestrator = buildOrchestrator(zoneId = testZone)
        val qqWalletId = accountDao.insert(
            AccountEntity(name = "QQ钱包", groupType = AccountGroup.WALLET, currencyCode = "CNY")
        )
        val receivedRpCat = categoryDao.findByNameAndType("收到红包", TransactionType.INCOME)!!
        val otherIncome = categoryDao.findByNameAndType("其他收入", TransactionType.INCOME)!!
        val amount001 = MoneyAmount.parseToMicros("0.01")!!
        val amount520 = MoneyAmount.parseToMicros("5.20")!!

        val claimTime = LocalDateTime.of(2026, 12, 19, 20, 56, 54)
            .atZone(testZone).toInstant().toEpochMilli()

        // 1. 首次捕获真实 NTQQ 两行拆分日志（merchant="护士服用爽了", note=""）-> 落账且日志标题为「QQ账单详情页」
        val ntqqTexts = listOf(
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
        )
        val ntqqSnap = ScreenSnapshot(
            packageName = "com.tencent.mobileqq",
            className = "com.tencent.mobileqq.activity.QPublicFragmentActivity",
            texts = ntqqTexts,
            capturedAtMillis = claimTime + 4_000L
        )
        val ntqqOutcome = ScreenParseOutcome(
            pageKind = ScreenPageKind.BILL_DETAIL,
            draft = ParsedBillDraft(
                type = TransactionType.INCOME,
                origAmountMicros = amount001,
                origCurrency = "CNY",
                accountId = qqWalletId,
                accountHint = "QQ钱包",
                categoryId = receivedRpCat.id,
                categoryName = receivedRpCat.name,
                merchant = "护士服用爽了",
                note = "",
                timestamp = claimTime,
                parserUsed = "SCREEN_BILL_DETAIL"
            ),
            summaryText = ntqqTexts.joinToString("\n")
        )
        val r1 = orchestrator.handleScreenCapture(ntqqSnap, ntqqOutcome)
        assertEquals(ParseStatus.MATCHED_LOCAL, r1.status)
        assertFalse(r1.mergedIntoExisting)
        assertNotNull(r1.transactionId)
        assertEquals("QQ账单详情页", rawLogDao.getById(r1.logId)!!.title)
        assertEquals("护士服用爽了", transactionDao.getById(r1.transactionId!!)!!.merchant)
        assertEquals("", transactionDao.getById(r1.transactionId!!)!!.note)
        assertEquals(1, transactionDao.getAll().size)
        assertEquals(1, promptTriggerCount)

        // 2. 10 秒后进度刷新（已领取12/18个）-> 同包名去重合并，保留发送者商户与空备注，不重复弹窗
        val progressedTexts = ntqqTexts.map {
            if (it.startsWith("已领取")) "已领取12/18个，共0.12/0.18元" else it
        }
        val r2 = orchestrator.handleScreenCapture(
            ntqqSnap.copy(texts = progressedTexts, capturedAtMillis = claimTime + 14_000L),
            ntqqOutcome.copy(summaryText = progressedTexts.joinToString("\n"))
        )
        assertEquals(ParseStatus.MERGED_DEDUP, r2.status)
        assertTrue(r2.mergedIntoExisting)
        assertEquals(r1.transactionId, r2.transactionId)
        assertEquals(1, transactionDao.getAll().size)
        assertEquals(1, promptTriggerCount)
        assertEquals("护士服用爽了", transactionDao.getById(r1.transactionId!!)!!.merchant)
        assertEquals("", transactionDao.getById(r1.transactionId!!)!!.note)

        // 3. 随后打开正式 QQ 账单详情（merchant="QQ红包", 带单号）-> 融合补单号，仍保留发送者商户且不注入「来自...」/「尾号QQ钱包」
        val formalQqOrderNo = "QQ202612192056549988"
        val formalQqTexts = listOf("账单详情", "QQ红包", "+0.01", "交易成功", "交易时间", "2026-12-19 20:56:54", "交易单号", formalQqOrderNo)
        val rFormal = orchestrator.handleScreenCapture(
            ntqqSnap.copy(texts = formalQqTexts, capturedAtMillis = claimTime + 45_000L),
            ScreenParseOutcome(
                pageKind = ScreenPageKind.BILL_DETAIL,
                orderNo = formalQqOrderNo,
                draft = ParsedBillDraft(
                    type = TransactionType.INCOME,
                    origAmountMicros = amount001,
                    origCurrency = "CNY",
                    accountId = qqWalletId,
                    accountHint = "QQ钱包",
                    categoryId = otherIncome.id,
                    categoryName = otherIncome.name,
                    merchant = "QQ红包",
                    note = "",
                    timestamp = claimTime,
                    parserUsed = "SCREEN_BILL_DETAIL",
                    externalOrderNo = formalQqOrderNo
                ),
                summaryText = formalQqTexts.joinToString("\n")
            )
        )
        assertEquals(ParseStatus.MERGED_DEDUP, rFormal.status)
        assertEquals(r1.transactionId, rFormal.transactionId)
        val txAfterFormal = transactionDao.getById(r1.transactionId!!)!!
        assertEquals("护士服用爽了", txAfterFormal.merchant)
        assertEquals("单号:$formalQqOrderNo", txAfterFormal.note)
        assertEquals(receivedRpCat.id, txAfterFormal.categoryId)

        // 4. 5 天后重开该历史 QQ 红包，仅含裸时间「20:56:54」（无日期）-> 30 天回溯按同发送者 + 同本地时间防重且保留原时间戳
        val fiveDaysLater10Am = LocalDateTime.of(2026, 12, 24, 10, 0, 0)
            .atZone(testZone).toInstant().toEpochMilli()
        val mappedYesterday205654 = LocalDateTime.of(2026, 12, 23, 20, 56, 54)
            .atZone(testZone).toInstant().toEpochMilli()
        val r4 = orchestrator.handleScreenCapture(
            ntqqSnap.copy(capturedAtMillis = fiveDaysLater10Am),
            ntqqOutcome.copy(draft = ntqqOutcome.draft!!.copy(timestamp = mappedYesterday205654))
        )
        assertEquals(ParseStatus.MERGED_DEDUP, r4.status)
        assertTrue(r4.mergedIntoExisting)
        assertEquals(r1.transactionId, r4.transactionId)
        assertEquals(1, transactionDao.getAll().size)
        assertEquals(1, promptTriggerCount)
        assertEquals(claimTime, transactionDao.getById(r1.transactionId!!)!!.timestamp)

        // 5. 历史无日志 DB 记录（仅 merchant="小香猪", note="", category="收到红包"）-> 6 天后无日期重开同样精准防重且不污染备注
        val sixDaysAgo = LocalDateTime.of(2026, 12, 19, 12, 0, 0)
            .atZone(testZone).toInstant().toEpochMilli()
        val loglessQqTxId = transactionDao.insert(
            TransactionEntity(
                type = TransactionType.INCOME,
                timestamp = sixDaysAgo,
                origAmountMicros = amount520,
                origCurrency = "CNY",
                accountId = qqWalletId,
                accountAmountMicros = amount520,
                accountCurrency = "CNY",
                categoryId = receivedRpCat.id,
                merchant = "小香猪",
                note = "",
                sourceType = CaptureChannel.SCREEN,
                status = TransactionStatus.CONFIRMED
            )
        )
        val sixDaysLater14Pm = LocalDateTime.of(2026, 12, 25, 14, 0, 0)
            .atZone(testZone).toInstant().toEpochMilli()
        val datelessTexts = listOf(
            "QQ红包",
            "红包记录",
            "小香猪发送的红包",
            "恭喜发财",
            "¥ 5.20",
            "收到的红包已存入余额 >"
        )
        val r5 = orchestrator.handleScreenCapture(
            ntqqSnap.copy(texts = datelessTexts, capturedAtMillis = sixDaysLater14Pm),
            ntqqOutcome.copy(
                draft = ntqqOutcome.draft!!.copy(
                    origAmountMicros = amount520,
                    merchant = "小香猪",
                    note = "",
                    timestamp = sixDaysLater14Pm
                ),
                summaryText = datelessTexts.joinToString("\n")
            )
        )
        assertEquals(ParseStatus.MERGED_DEDUP, r5.status)
        assertTrue(r5.mergedIntoExisting)
        assertEquals(loglessQqTxId, r5.transactionId)
        assertEquals(sixDaysAgo, transactionDao.getById(loglessQqTxId)!!.timestamp)
        assertEquals("小香猪", transactionDao.getById(loglessQqTxId)!!.merchant)
        assertEquals("", transactionDao.getById(loglessQqTxId)!!.note)

        // 6. TIM (`com.tencent.tim`) 红包详情（「今天 15:10:00」，merchant="大橘猫", note=""）：首次落账标题为「TIM账单详情页」，当天重开与 4 天后无日期重开均防重
        val timClaimTime = LocalDateTime.of(2026, 12, 25, 15, 10, 0)
            .atZone(testZone).toInstant().toEpochMilli()
        val amount888 = MoneyAmount.parseToMicros("8.88")!!
        val timTexts = listOf(
            "QQ红包",
            "大橘猫",
            "发送的拼手气红包",
            "¥ 8.88",
            "收到的红包已存入余额 >",
            "1个红包，已领完，共8.88元",
            "Agonie",
            "今天 15:10:00",
            "8.88 元"
        )
        val timSnap = ScreenSnapshot(
            packageName = "com.tencent.tim",
            className = "com.tencent.mobileqq.activity.QPublicFragmentActivity",
            texts = timTexts,
            capturedAtMillis = timClaimTime + 5_000L
        )
        val timOutcome = ScreenParseOutcome(
            pageKind = ScreenPageKind.BILL_DETAIL,
            draft = ParsedBillDraft(
                type = TransactionType.INCOME,
                origAmountMicros = amount888,
                origCurrency = "CNY",
                accountId = qqWalletId,
                accountHint = "QQ钱包",
                categoryId = receivedRpCat.id,
                categoryName = receivedRpCat.name,
                merchant = "大橘猫",
                note = "",
                timestamp = timClaimTime,
                parserUsed = "SCREEN_BILL_DETAIL"
            ),
            summaryText = timTexts.joinToString("\n")
        )
        val rTim1 = orchestrator.handleScreenCapture(timSnap, timOutcome)
        assertEquals(ParseStatus.MATCHED_LOCAL, rTim1.status)
        assertFalse(rTim1.mergedIntoExisting)
        assertEquals("TIM账单详情页", rawLogDao.getById(rTim1.logId)!!.title)
        assertEquals("大橘猫", transactionDao.getById(rTim1.transactionId!!)!!.merchant)
        assertEquals("", transactionDao.getById(rTim1.transactionId!!)!!.note)
        assertEquals(3, transactionDao.getAll().size)
        assertEquals(2, promptTriggerCount)

        // 当天 2 小时后重开 TIM 红包（「今天 15:10:00」）-> 防重
        val timReopenToday = timClaimTime + 2L * 3_600_000L
        val rTim2 = orchestrator.handleScreenCapture(
            timSnap.copy(capturedAtMillis = timReopenToday),
            timOutcome
        )
        assertEquals(ParseStatus.MERGED_DEDUP, rTim2.status)
        assertTrue(rTim2.mergedIntoExisting)
        assertEquals(rTim1.transactionId, rTim2.transactionId)

        // 4 天后无日期重开 TIM 红包 -> 防重并保留原时间戳与空备注
        val timFourDaysLater = timClaimTime + 4L * 86_400_000L
        val timDatelessTexts = listOf("QQ红包", "大橘猫", "发送的拼手气红包", "¥ 8.88", "收到的红包已存入余额 >")
        val rTim3 = orchestrator.handleScreenCapture(
            timSnap.copy(texts = timDatelessTexts, capturedAtMillis = timFourDaysLater),
            timOutcome.copy(
                draft = timOutcome.draft!!.copy(timestamp = timFourDaysLater),
                summaryText = timDatelessTexts.joinToString("\n")
            )
        )
        assertEquals(ParseStatus.MERGED_DEDUP, rTim3.status)
        assertTrue(rTim3.mergedIntoExisting)
        assertEquals(rTim1.transactionId, rTim3.transactionId)
        assertEquals(timClaimTime, transactionDao.getById(rTim1.transactionId!!)!!.timestamp)
        assertEquals("大橘猫", transactionDao.getById(rTim1.transactionId!!)!!.merchant)
        assertEquals("", transactionDao.getById(rTim1.transactionId!!)!!.note)
        assertEquals(3, transactionDao.getAll().size)
        assertEquals(2, promptTriggerCount)
    }

    @Test
    fun doesNotFalselyDeduplicateDistinctQqRedPacketsBySenderAmountTimeOrCrossWallet() = runTest {
        val testZone = ZoneId.of("Asia/Shanghai")
        val orchestrator = buildOrchestrator(zoneId = testZone)
        val qqWalletId = accountDao.insert(
            AccountEntity(name = "QQ钱包", groupType = AccountGroup.WALLET, currencyCode = "CNY")
        )
        val wechatWallet = accountDao.getByName("微信零钱")!!
        val alipayWallet = accountDao.getByName("支付宝")!!
        val receivedRpCat = categoryDao.findByNameAndType("收到红包", TransactionType.INCOME)!!
        val otherIncome = categoryDao.findByNameAndType("其他收入", TransactionType.INCOME)!!
        val amount001 = MoneyAmount.parseToMicros("0.01")!!
        val amount002 = MoneyAmount.parseToMicros("0.02")!!

        val day1Claim = LocalDateTime.of(2026, 12, 19, 20, 56, 54)
            .atZone(testZone).toInstant().toEpochMilli()

        // 1. 基准 QQ 红包：2026-12-19 20:56:54 护士服用爽了 ¥0.01（merchant=发送者, note=""）
        val baseTexts = listOf(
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
        )
        val baseSnap = ScreenSnapshot(
            packageName = "com.tencent.mobileqq",
            className = "com.tencent.mobileqq.activity.QPublicFragmentActivity",
            texts = baseTexts,
            capturedAtMillis = day1Claim + 4_000L
        )
        val baseOutcome = ScreenParseOutcome(
            pageKind = ScreenPageKind.BILL_DETAIL,
            draft = ParsedBillDraft(
                type = TransactionType.INCOME,
                origAmountMicros = amount001,
                origCurrency = "CNY",
                accountId = qqWalletId,
                accountHint = "QQ钱包",
                categoryId = receivedRpCat.id,
                categoryName = receivedRpCat.name,
                merchant = "护士服用爽了",
                note = "",
                timestamp = day1Claim,
                parserUsed = "SCREEN_BILL_DETAIL"
            ),
            summaryText = baseTexts.joinToString("\n")
        )
        val r1 = orchestrator.handleScreenCapture(baseSnap, baseOutcome)
        assertEquals(ParseStatus.MATCHED_LOCAL, r1.status)
        assertFalse(r1.mergedIntoExisting)

        // 2. 不同发送者（小香猪，同金额 ¥0.01，note=""，无时间行，紧邻 10 秒）-> 独立新记一笔
        val diffSenderTexts = listOf("QQ红包", "小香猪", "发送的拼手气红包", "¥ 0.01", "收到的红包已存入余额 >")
        val r2 = orchestrator.handleScreenCapture(
            baseSnap.copy(texts = diffSenderTexts, capturedAtMillis = day1Claim + 10_000L),
            baseOutcome.copy(
                draft = baseOutcome.draft!!.copy(merchant = "小香猪", note = "", timestamp = day1Claim + 10_000L),
                summaryText = diffSenderTexts.joinToString("\n")
            )
        )
        assertEquals(ParseStatus.MATCHED_LOCAL, r2.status)
        assertFalse(r2.mergedIntoExisting)

        // 3. 不同金额（同发送者护士服用爽了 ¥0.02，仅差 0.01 元）-> 独立新记一笔
        val diffAmountTexts = listOf("QQ红包", "护士服用爽了", "发送的拼手气红包", "¥ 0.02", "收到的红包已存入余额", "20:57:10")
        val r3 = orchestrator.handleScreenCapture(
            baseSnap.copy(texts = diffAmountTexts, capturedAtMillis = day1Claim + 20_000L),
            baseOutcome.copy(
                draft = baseOutcome.draft!!.copy(origAmountMicros = amount002, timestamp = day1Claim + 18_000L),
                summaryText = diffAmountTexts.joinToString("\n")
            )
        )
        assertEquals(ParseStatus.MATCHED_LOCAL, r3.status)
        assertFalse(r3.mergedIntoExisting)

        // 4. 同日不同时间（护士服用爽了 ¥0.01，今天 21:30:00）-> 独立新记一笔
        val eveningClaim = LocalDateTime.of(2026, 12, 19, 21, 30, 0)
            .atZone(testZone).toInstant().toEpochMilli()
        val eveningTexts = listOf("QQ红包", "护士服用爽了", "发送的拼手气红包", "¥ 0.01", "收到的红包已存入余额", "今天 21:30:00")
        val r4 = orchestrator.handleScreenCapture(
            baseSnap.copy(texts = eveningTexts, capturedAtMillis = eveningClaim + 5_000L),
            baseOutcome.copy(
                draft = baseOutcome.draft!!.copy(timestamp = eveningClaim),
                summaryText = eveningTexts.joinToString("\n")
            )
        )
        assertEquals(ParseStatus.MATCHED_LOCAL, r4.status)
        assertFalse(r4.mergedIntoExisting)

        // 5. 5 天后新红包但页面显式标明「今天 20:56:54」（21:30 打开）-> 绝不误并到 5 天前
        val day6Claim = LocalDateTime.of(2026, 12, 24, 20, 56, 54)
            .atZone(testZone).toInstant().toEpochMilli()
        val day6Capture = LocalDateTime.of(2026, 12, 24, 21, 30, 0)
            .atZone(testZone).toInstant().toEpochMilli()
        val day6Texts = listOf("QQ红包", "护士服用爽了", "发送的拼手气红包", "¥ 0.01", "收到的红包已存入余额", "今天 20:56:54")
        val r5 = orchestrator.handleScreenCapture(
            baseSnap.copy(texts = day6Texts, capturedAtMillis = day6Capture),
            baseOutcome.copy(
                draft = baseOutcome.draft!!.copy(timestamp = day6Claim),
                summaryText = day6Texts.joinToString("\n")
            )
        )
        assertEquals(ParseStatus.MATCHED_LOCAL, r5.status)
        assertFalse(r5.mergedIntoExisting)

        // 6. 同分钟同发送者同金额的微信红包 -> 跨钱包隔离（即便 QQ 红包 merchant=发送者, note=""），绝不误合并
        val wechatTexts = listOf("护士服用爽了的红包", "0.01元", "已存入零钱，可直接消费", "20:56")
        val wechatSnap = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.plugin.luckymoney.ui.LuckyMoneyNewDetailUI",
            texts = wechatTexts,
            capturedAtMillis = day1Claim + 12_000L
        )
        val wechatOutcome = ScreenParseOutcome(
            pageKind = ScreenPageKind.BILL_DETAIL,
            draft = ParsedBillDraft(
                type = TransactionType.INCOME,
                origAmountMicros = amount001,
                origCurrency = "CNY",
                accountId = wechatWallet.id,
                categoryId = receivedRpCat.id,
                categoryName = receivedRpCat.name,
                merchant = "微信红包",
                note = "来自护士服用爽了的红包",
                timestamp = day1Claim + 8_000L,
                parserUsed = "SCREEN_BILL_DETAIL"
            ),
            summaryText = wechatTexts.joinToString("\n")
        )
        val r6 = orchestrator.handleScreenCapture(wechatSnap, wechatOutcome)
        assertEquals(ParseStatus.MATCHED_LOCAL, r6.status)
        assertFalse(r6.mergedIntoExisting)

        // 7. 同分钟同发送者同金额的支付宝红包 -> 跨钱包隔离，绝不与 QQ 红包误合并
        val alipayTexts = listOf("护士服用爽了发的红包", "口令红包", "0.01元", "领取成功，已存入余额", "今天 20:57:02")
        val alipaySnap = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "com.alipay.mobile.nebulax.integration.mpaas.activity.NebulaActivity",
            texts = alipayTexts,
            capturedAtMillis = day1Claim + 14_000L
        )
        val alipayOutcome = ScreenParseOutcome(
            pageKind = ScreenPageKind.BILL_DETAIL,
            draft = ParsedBillDraft(
                type = TransactionType.INCOME,
                origAmountMicros = amount001,
                origCurrency = "CNY",
                accountId = alipayWallet.id,
                categoryId = receivedRpCat.id,
                categoryName = receivedRpCat.name,
                merchant = "支付宝红包",
                note = "来自护士服用爽了的红包",
                timestamp = day1Claim + 8_000L,
                parserUsed = "SCREEN_BILL_DETAIL"
            ),
            summaryText = alipayTexts.joinToString("\n")
        )
        val r7 = orchestrator.handleScreenCapture(alipaySnap, alipayOutcome)
        assertEquals(ParseStatus.MATCHED_LOCAL, r7.status)
        assertFalse(r7.mergedIntoExisting)

        // 8. 历史已确认 QQ 红包（昵称="麦当劳", 分类="收到红包"）不得污染后续非红包「麦当劳」退款/入账的商户分类记忆
        val mcdRpTime = day6Capture + 60_000L
        transactionDao.insert(
            TransactionEntity(
                type = TransactionType.INCOME,
                timestamp = mcdRpTime,
                origAmountMicros = MoneyAmount.parseToMicros("10.00")!!,
                origCurrency = "CNY",
                accountId = qqWalletId,
                accountAmountMicros = MoneyAmount.parseToMicros("10.00")!!,
                accountCurrency = "CNY",
                categoryId = receivedRpCat.id,
                merchant = "麦当劳",
                note = "",
                sourceType = CaptureChannel.SCREEN,
                status = TransactionStatus.CONFIRMED
            )
        )
        val mcdNonRpSnap = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "com.alipay.mobile.bill.detail.ui.BillDetailActivity",
            texts = listOf("账单详情", "麦当劳", "+25.00", "交易成功"),
            capturedAtMillis = mcdRpTime + 300_000L
        )
        val mcdNonRpOutcome = ScreenParseOutcome(
            pageKind = ScreenPageKind.BILL_DETAIL,
            draft = ParsedBillDraft(
                type = TransactionType.INCOME,
                origAmountMicros = MoneyAmount.parseToMicros("25.00")!!,
                origCurrency = "CNY",
                accountId = alipayWallet.id,
                categoryId = otherIncome.id,
                categoryName = otherIncome.name,
                merchant = "麦当劳",
                note = "入账",
                timestamp = mcdRpTime + 300_000L,
                parserUsed = "SCREEN_BILL_DETAIL"
            ),
            summaryText = mcdNonRpSnap.texts.joinToString("\n")
        )
        val r8 = orchestrator.handleScreenCapture(mcdNonRpSnap, mcdNonRpOutcome)
        assertEquals(ParseStatus.MATCHED_LOCAL, r8.status)
        assertEquals(otherIncome.id, transactionDao.getById(r8.transactionId!!)!!.categoryId)

        val allIds = listOf(r1, r2, r3, r4, r5, r6, r7, r8).mapNotNull { it.transactionId }.toSet()
        assertEquals(8, allIds.size)
        assertEquals(9, transactionDao.getAll().size)
        assertEquals(8, promptTriggerCount)
    }

    @Test
    fun supportsUnifiedWeChatAlipayRedPacketHistoryDedupAndBlankMerchantOrNicknameCategoryMemoryIsolation() = runTest {
        val testZone = ZoneId.of("Asia/Shanghai")
        val orchestrator = buildOrchestrator(zoneId = testZone)
        val wechatWallet = accountDao.getByName("微信零钱")!!
        val alipayWallet = accountDao.getByName("支付宝")!!
        val cmbCard = accountDao.getByName("招商信用卡6688")!!
        val receivedRpCat = categoryDao.findByNameAndType("收到红包", TransactionType.INCOME)!!
        val otherIncome = categoryDao.findByNameAndType("其他收入", TransactionType.INCOME)!!
        val threeMeals = categoryDao.findByNameAndType("三餐外食", TransactionType.EXPENSE)!!
        val otherExpense = categoryDao.findByNameAndType("其他支出", TransactionType.EXPENSE)!!

        val fiveDaysAgo = LocalDateTime.of(2026, 12, 15, 14, 20, 0)
            .atZone(testZone).toInstant().toEpochMilli()
        val nowMillis = LocalDateTime.of(2026, 12, 20, 14, 20, 0)
            .atZone(testZone).toInstant().toEpochMilli()
        val amount888 = MoneyAmount.parseToMicros("8.88")!!

        // 1. 历史无日志微信收红包（merchant="张三", note="", category="收到红包", account="微信零钱"）
        //    5 天后重开且页面文本缺失发送者行（仅依靠 4 钱包统一 incomingSender 回退到 finalDraft.merchant）-> 精准防重并保留原时间戳与空备注
        val loglessWeChatId = transactionDao.insert(
            TransactionEntity(
                type = TransactionType.INCOME,
                timestamp = fiveDaysAgo,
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
        )
        val truncatedWeChatTexts = listOf("微信红包", "8.88元", "已存入零钱")
        val wechatReopen = orchestrator.handleScreenCapture(
            ScreenSnapshot(
                packageName = "com.tencent.mm",
                className = "com.tencent.mm.plugin.luckymoney.ui.LuckyMoneyNewDetailUI",
                texts = truncatedWeChatTexts,
                capturedAtMillis = nowMillis
            ),
            ScreenParseOutcome(
                pageKind = ScreenPageKind.BILL_DETAIL,
                draft = ParsedBillDraft(
                    type = TransactionType.INCOME,
                    origAmountMicros = amount888,
                    origCurrency = "CNY",
                    accountId = wechatWallet.id,
                    categoryId = receivedRpCat.id,
                    categoryName = receivedRpCat.name,
                    merchant = "张三",
                    note = "",
                    timestamp = nowMillis,
                    parserUsed = "SCREEN_BILL_DETAIL"
                ),
                summaryText = truncatedWeChatTexts.joinToString("\n")
            )
        )
        assertEquals(ParseStatus.MERGED_DEDUP, wechatReopen.status)
        assertTrue(wechatReopen.mergedIntoExisting)
        assertEquals(loglessWeChatId, wechatReopen.transactionId)
        assertEquals(fiveDaysAgo, transactionDao.getById(loglessWeChatId)!!.timestamp)
        assertEquals("张三", transactionDao.getById(loglessWeChatId)!!.merchant)
        assertEquals("", transactionDao.getById(loglessWeChatId)!!.note)

        // 2. 跨钱包隔离（existingLog == null）：同发送者「张三」同金额支付宝红包（无日期）绝不与微信零钱历史记录误合并
        val alipaySameSender = orchestrator.handleScreenCapture(
            ScreenSnapshot(
                packageName = "com.eg.android.AlipayGphone",
                className = "com.alipay.mobile.nebulax.integration.mpaas.activity.NebulaActivity",
                texts = listOf("张三发的红包", "8.88元", "领取成功，已存入余额"),
                capturedAtMillis = nowMillis + 10_000L
            ),
            ScreenParseOutcome(
                pageKind = ScreenPageKind.BILL_DETAIL,
                draft = ParsedBillDraft(
                    type = TransactionType.INCOME,
                    origAmountMicros = amount888,
                    origCurrency = "CNY",
                    accountId = alipayWallet.id,
                    categoryId = receivedRpCat.id,
                    categoryName = receivedRpCat.name,
                    merchant = "张三",
                    note = "",
                    timestamp = nowMillis + 10_000L,
                    parserUsed = "SCREEN_BILL_DETAIL"
                ),
                summaryText = "张三发的红包\n8.88元\n领取成功，已存入余额"
            )
        )
        assertEquals(ParseStatus.MATCHED_LOCAL, alipaySameSender.status)
        assertFalse(alipaySameSender.mergedIntoExisting)
        assertNotEquals(loglessWeChatId, alipaySameSender.transactionId)

        // 3. 空商户（merchant=""）历史交易绝不触发错误的空商户分类记忆
        for (i in 1..2) {
            transactionDao.insert(
                TransactionEntity(
                    type = TransactionType.EXPENSE,
                    timestamp = nowMillis - i * 86_400_000L,
                    origAmountMicros = MoneyAmount.parseToMicros("15.00")!!,
                    origCurrency = "CNY",
                    accountId = cmbCard.id,
                    accountAmountMicros = MoneyAmount.parseToMicros("15.00")!!,
                    accountCurrency = "CNY",
                    categoryId = threeMeals.id,
                    merchant = "",
                    note = "手动记一笔",
                    sourceType = CaptureChannel.MANUAL,
                    status = TransactionStatus.CONFIRMED
                )
            )
        }
        val blankMerchantSms = orchestrator.handleIncomingCapture(
            CaptureInput(
                channel = CaptureChannel.SMS,
                sourcePackage = "95555",
                title = "短信 (95555)",
                content = "【招商银行】您尾号6688信用卡消费人民币99.00元",
                timestamp = nowMillis + 60_000L
            )
        )
        assertEquals(ParseStatus.MATCHED_LOCAL, blankMerchantSms.status)
        val savedBlankSms = transactionDao.getById(blankMerchantSms.transactionId!!)!!
        assertEquals("", savedBlankSms.merchant)
        assertEquals(otherExpense.id, savedBlankSms.categoryId)

        // 4. 微信与支付宝好友昵称「麦当劳」（merchant="麦当劳", note="", 分类="收到红包"）不得污染后续非红包「麦当劳」入账/退款的分类记忆
        transactionDao.insert(
            TransactionEntity(
                type = TransactionType.INCOME,
                timestamp = nowMillis - 2 * 86_400_000L,
                origAmountMicros = MoneyAmount.parseToMicros("6.66")!!,
                origCurrency = "CNY",
                accountId = wechatWallet.id,
                accountAmountMicros = MoneyAmount.parseToMicros("6.66")!!,
                accountCurrency = "CNY",
                categoryId = receivedRpCat.id,
                merchant = "麦当劳",
                note = "",
                sourceType = CaptureChannel.SCREEN,
                status = TransactionStatus.CONFIRMED
            )
        )
        transactionDao.insert(
            TransactionEntity(
                type = TransactionType.INCOME,
                timestamp = nowMillis - 86_400_000L,
                origAmountMicros = MoneyAmount.parseToMicros("8.88")!!,
                origCurrency = "CNY",
                accountId = alipayWallet.id,
                accountAmountMicros = MoneyAmount.parseToMicros("8.88")!!,
                accountCurrency = "CNY",
                categoryId = receivedRpCat.id,
                merchant = "麦当劳",
                note = "",
                sourceType = CaptureChannel.SCREEN,
                status = TransactionStatus.CONFIRMED
            )
        )
        val mcdRefundSnap = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "com.alipay.mobile.bill.detail.ui.BillDetailActivity",
            texts = listOf("账单详情", "麦当劳", "+32.00", "交易成功"),
            capturedAtMillis = nowMillis + 120_000L
        )
        val mcdRefundOutcome = ScreenParseOutcome(
            pageKind = ScreenPageKind.BILL_DETAIL,
            draft = ParsedBillDraft(
                type = TransactionType.INCOME,
                origAmountMicros = MoneyAmount.parseToMicros("32.00")!!,
                origCurrency = "CNY",
                accountId = alipayWallet.id,
                categoryId = otherIncome.id,
                categoryName = otherIncome.name,
                merchant = "麦当劳",
                note = "入账",
                timestamp = nowMillis + 120_000L,
                parserUsed = "SCREEN_BILL_DETAIL"
            ),
            summaryText = mcdRefundSnap.texts.joinToString("\n")
        )
        val mcdRefundRes = orchestrator.handleScreenCapture(mcdRefundSnap, mcdRefundOutcome)
        assertEquals(ParseStatus.MATCHED_LOCAL, mcdRefundRes.status)
        assertEquals(otherIncome.id, transactionDao.getById(mcdRefundRes.transactionId!!)!!.categoryId)
    }

    @Test
    fun deduplicatesJdPaySuccessReturnAfterWeChatPaySuccessEvenWithRealStoreMerchantAndPromoNoise() = runTest {
        val orchestrator = buildOrchestrator()
        val parser = ScreenBillParser()
        val aliases = aliasDao.getAll()
        val accounts = accountDao.getAll()
        val categories = categoryDao.getAll()
        val baseTime = 1_798_098_060_000L

        // 1. 微信支付成功页先触发自动记账（¥14.31，京东平台/自营商户）
        val wechatSnap = ScreenSnapshot(
            packageName = "com.tencent.mm",
            className = "com.tencent.mm.framework.app.UIPageFragmentActivity",
            texts = listOf("支付成功", "京东商城平台商户", "￥14.31", "完成"),
            capturedAtMillis = baseTime
        )
        val wechatOutcome = parser.parse(wechatSnap, aliases, accounts, categories)
        assertEquals(ScreenPageKind.PAY_SUCCESS, wechatOutcome.pageKind)
        assertEquals(MoneyAmount.parseToMicros("14.31"), wechatOutcome.draft!!.origAmountMicros)

        val firstRes = orchestrator.handleScreenCapture(wechatSnap, wechatOutcome)
        assertEquals(ParseStatus.MATCHED_LOCAL, firstRes.status)
        val firstTxId = requireNotNull(firstRes.transactionId)

        // 2. 4 秒后跳回京东支付成功页（微信支付¥14.31 + 下单抽抽乐 + 12元宝藏金券）-> 必须静默融合到第一笔交易
        val jdSnap = ScreenSnapshot(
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
                "下单抽抽乐",
                "恭喜你，抽中3项奖励",
                "12元宝藏金券",
                "¥12.00"
            ),
            capturedAtMillis = baseTime + 4_000L
        )
        val jdOutcome = parser.parse(jdSnap, aliases, accounts, categories)
        assertEquals(ScreenPageKind.PAY_SUCCESS, jdOutcome.pageKind)
        assertEquals(MoneyAmount.parseToMicros("14.31"), jdOutcome.draft!!.origAmountMicros)

        val secondRes = orchestrator.handleScreenCapture(jdSnap, jdOutcome)
        assertEquals(ParseStatus.MERGED_DEDUP, secondRes.status)
        assertTrue(secondRes.mergedIntoExisting)
        assertEquals(firstTxId, secondRes.transactionId)
        assertEquals(1, transactionDao.getAll().size)
        assertEquals(MoneyAmount.parseToMicros("14.31"), transactionDao.getById(firstTxId)!!.origAmountMicros)
    }

    @Test
    fun correctsAlipayNfcPaySuccessOriginalPriceToPaidAmountWithDiscountAndRefreshesFloatingPrompt() = runTest {
        val mybankAccountId = accountDao.insert(
            AccountEntity(
                name = "网商银行储蓄卡(6978)",
                groupType = AccountGroup.DEBIT,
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
                    priority = 110
                )
            )
        )

        val orchestrator = buildOrchestrator()
        val alipayWallet = accountDao.getByName("支付宝")!!
        val diningCategory = categoryDao.findByNameAndType("三餐外食", TransactionType.EXPENSE)!!
        val t0 = 1_798_100_000_000L
        val originalMicros = MoneyAmount.parseToMicros("19.00")!! // 190_000L
        val paidMicros = MoneyAmount.parseToMicros("15.24")!!     // 152_400L
        val discountMicros = MoneyAmount.parseToMicros("3.76")!!  // 37_600L

        // 第 1 帧（t0）：支付宝碰一下过渡帧（原价 ￥19.00，尚无立减与付款方式）
        val frame1Snap = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "com.alipay.android.msp.ui.views.MspContainerActivity",
            texts = listOf("支付成功", "钟大强猪脚饭（蔡家店）", "￥19.00", "完成"),
            capturedAtMillis = t0
        )
        val frame1Outcome = ScreenParseOutcome(
            pageKind = ScreenPageKind.PAY_SUCCESS,
            draft = ParsedBillDraft(
                type = TransactionType.EXPENSE,
                origAmountMicros = originalMicros,
                origCurrency = "CNY",
                accountId = alipayWallet.id,
                accountHint = "",
                categoryId = diningCategory.id,
                categoryName = diningCategory.name,
                merchant = "钟大强猪脚饭（蔡家店）",
                note = "",
                timestamp = t0,
                confidence = 0.92f,
                parserUsed = "SCREEN_PAY_SUCCESS"
            ),
            summaryText = frame1Snap.texts.joinToString("\n"),
            discountAmountMicros = 0L
        )
        val r1 = orchestrator.handleScreenCapture(frame1Snap, frame1Outcome)
        assertEquals(ParseStatus.MATCHED_LOCAL, r1.status)
        assertFalse(r1.mergedIntoExisting)
        val txId = requireNotNull(r1.transactionId)
        assertEquals(1, transactionDao.getAll().size)
        assertEquals(-originalMicros, accountDao.getById(alipayWallet.id)!!.balanceMicros)
        assertEquals(0L, accountDao.getById(mybankAccountId)!!.balanceMicros)
        assertEquals(1, promptTriggerCount)
        assertEquals(txId, lastPromptTxId)
        assertEquals(originalMicros, lastPromptDraft?.origAmountMicros)

        // 第 2 帧（t0 + 2253ms）：实付 ￥15.24 + 碰一下立减 ￥3.76 + 网商银行储蓄卡(6978)
        val t1 = t0 + 2_253L
        val frame2Snap = ScreenSnapshot(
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
            ),
            capturedAtMillis = t1
        )
        val frame2Outcome = ScreenParseOutcome(
            pageKind = ScreenPageKind.PAY_SUCCESS,
            draft = ParsedBillDraft(
                type = TransactionType.EXPENSE,
                origAmountMicros = paidMicros,
                origCurrency = "CNY",
                accountId = mybankAccountId,
                accountHint = "6978",
                categoryId = diningCategory.id,
                categoryName = diningCategory.name,
                merchant = "钟大强猪脚饭（蔡家店）",
                note = "网商银行储蓄卡(6978)",
                timestamp = t1,
                confidence = 0.95f,
                parserUsed = "SCREEN_PAY_SUCCESS"
            ),
            summaryText = frame2Snap.texts.joinToString("\n"),
            discountAmountMicros = discountMicros
        )
        val r2 = orchestrator.handleScreenCapture(frame2Snap, frame2Outcome)
        assertEquals(ParseStatus.MERGED_DEDUP, r2.status)
        assertTrue(r2.mergedIntoExisting)
        assertEquals(txId, r2.transactionId)
        assertEquals(1, transactionDao.getAll().size)

        val updatedTx = transactionDao.getById(txId)!!
        assertEquals(paidMicros, updatedTx.origAmountMicros)
        assertEquals(paidMicros, updatedTx.accountAmountMicros)
        assertEquals(discountMicros, updatedTx.discountAmountMicros)
        assertEquals(mybankAccountId, updatedTx.accountId)
        assertEquals("钟大强猪脚饭（蔡家店）", updatedTx.merchant)
        assertTrue("Expected note to include payment card, got: ${updatedTx.note}", updatedTx.note.contains("网商银行储蓄卡(6978)"))
        assertEquals(TransactionStatus.PENDING, updatedTx.status)

        // 原账户旧额（19.00）完全回滚，仅在新账户扣除实付金额（15.24）
        assertEquals(0L, accountDao.getById(alipayWallet.id)!!.balanceMicros)
        assertEquals(-paidMicros, accountDao.getById(mybankAccountId)!!.balanceMicros)

        val log2 = rawLogDao.getById(r2.logId)!!
        assertEquals(ParseStatus.MERGED_DEDUP, log2.parseStatus)
        assertEquals(txId, log2.linkedTransactionId)
        assertEquals("同笔支付成功页优惠实付更新，已更正交易 #$txId 金额并合并", log2.errorMessage)

        // 悬浮窗以同一个 txId 收到更新后的最新实付金额与账户
        assertEquals(2, promptTriggerCount)
        assertEquals(txId, lastPromptTxId)
        assertEquals(paidMicros, lastPromptDraft?.origAmountMicros)
        assertEquals("网商银行储蓄卡(6978)", lastPromptAccountName)
    }

    @Test
    fun silentlyCorrectsConfirmedPaySuccessDiscountWithoutRetriggeringFloatingPrompt() = runTest {
        val mybankAccountId = accountDao.insert(
            AccountEntity(
                name = "网商银行储蓄卡(6978)",
                groupType = AccountGroup.DEBIT,
                currencyCode = "CNY"
            )
        )
        val orchestrator = buildOrchestrator()
        val alipayWallet = accountDao.getByName("支付宝")!!
        val diningCategory = categoryDao.findByNameAndType("三餐外食", TransactionType.EXPENSE)!!
        val t0 = 1_798_101_000_000L
        val originalMicros = MoneyAmount.parseToMicros("19.00")!!
        val paidMicros = MoneyAmount.parseToMicros("15.24")!!
        val discountMicros = MoneyAmount.parseToMicros("3.76")!!

        val frame1Snap = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "com.alipay.android.msp.ui.views.MspContainerActivity",
            texts = listOf("支付成功", "钟大强猪脚饭（蔡家店）", "￥19.00", "完成"),
            capturedAtMillis = t0
        )
        val frame1Outcome = ScreenParseOutcome(
            pageKind = ScreenPageKind.PAY_SUCCESS,
            draft = ParsedBillDraft(
                type = TransactionType.EXPENSE,
                origAmountMicros = originalMicros,
                origCurrency = "CNY",
                accountId = alipayWallet.id,
                categoryId = diningCategory.id,
                categoryName = diningCategory.name,
                merchant = "钟大强猪脚饭（蔡家店）",
                note = "",
                timestamp = t0,
                parserUsed = "SCREEN_PAY_SUCCESS"
            ),
            summaryText = frame1Snap.texts.joinToString("\n"),
            discountAmountMicros = 0L
        )
        val r1 = orchestrator.handleScreenCapture(frame1Snap, frame1Outcome)
        val txId = requireNotNull(r1.transactionId)
        assertEquals(1, promptTriggerCount)

        // 用户已手动确认该笔交易
        ledgerService.confirmTransaction(txId)
        assertEquals(TransactionStatus.CONFIRMED, transactionDao.getById(txId)!!.status)

        // 第 2 帧到达：静默更正金额、优惠与余额，绝不再次唤起悬浮窗
        val t1 = t0 + 2_253L
        val frame2Snap = frame1Snap.copy(
            texts = listOf("支付成功", "￥15.24", "钟大强猪脚饭（蔡家店）", "￥19.00", "碰一下立减", "-￥3.76", "付款方式", "网商银行储蓄卡(6978)"),
            capturedAtMillis = t1
        )
        val frame2Outcome = ScreenParseOutcome(
            pageKind = ScreenPageKind.PAY_SUCCESS,
            draft = ParsedBillDraft(
                type = TransactionType.EXPENSE,
                origAmountMicros = paidMicros,
                origCurrency = "CNY",
                accountId = mybankAccountId,
                accountHint = "6978",
                categoryId = diningCategory.id,
                categoryName = diningCategory.name,
                merchant = "钟大强猪脚饭（蔡家店）",
                note = "网商银行储蓄卡(6978)",
                timestamp = t1,
                parserUsed = "SCREEN_PAY_SUCCESS"
            ),
            summaryText = frame2Snap.texts.joinToString("\n"),
            discountAmountMicros = discountMicros
        )
        val r2 = orchestrator.handleScreenCapture(frame2Snap, frame2Outcome)
        assertEquals(ParseStatus.MERGED_DEDUP, r2.status)
        assertTrue(r2.mergedIntoExisting)
        assertEquals(txId, r2.transactionId)
        assertEquals(1, transactionDao.getAll().size)

        val updatedTx = transactionDao.getById(txId)!!
        assertEquals(paidMicros, updatedTx.origAmountMicros)
        assertEquals(discountMicros, updatedTx.discountAmountMicros)
        assertEquals(mybankAccountId, updatedTx.accountId)
        assertEquals(TransactionStatus.CONFIRMED, updatedTx.status)
        assertEquals(0L, accountDao.getById(alipayWallet.id)!!.balanceMicros)
        assertEquals(-paidMicros, accountDao.getById(mybankAccountId)!!.balanceMicros)
        assertEquals(1, promptTriggerCount)
        assertEquals(originalMicros, lastPromptDraft?.origAmountMicros)
    }

    @Test
    fun cleansUpOriginalPriceShadowTransactionWhenBankSmsArrivesBeforeAlipayDiscountFrame() = runTest {
        val mybankAccountId = accountDao.insert(
            AccountEntity(
                name = "网商银行储蓄卡(6978)",
                groupType = AccountGroup.DEBIT,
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
                    priority = 110
                )
            )
        )

        val orchestrator = buildOrchestrator()
        val alipayWallet = accountDao.getByName("支付宝")!!
        val diningCategory = categoryDao.findByNameAndType("三餐外食", TransactionType.EXPENSE)!!
        val t0 = 1_798_102_000_000L
        val originalMicros = MoneyAmount.parseToMicros("19.00")!!
        val paidMicros = MoneyAmount.parseToMicros("15.24")!!
        val discountMicros = MoneyAmount.parseToMicros("3.76")!!

        // 1. t0：第 1 帧支付宝原价过渡页 ￥19.00 -> 先写入待确认影子单
        val frame1Snap = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "com.alipay.android.msp.ui.views.MspContainerActivity",
            texts = listOf("支付成功", "钟大强猪脚饭（蔡家店）", "￥19.00", "完成"),
            capturedAtMillis = t0
        )
        val frame1Outcome = ScreenParseOutcome(
            pageKind = ScreenPageKind.PAY_SUCCESS,
            draft = ParsedBillDraft(
                type = TransactionType.EXPENSE,
                origAmountMicros = originalMicros,
                origCurrency = "CNY",
                accountId = alipayWallet.id,
                categoryId = diningCategory.id,
                categoryName = diningCategory.name,
                merchant = "钟大强猪脚饭（蔡家店）",
                note = "",
                timestamp = t0,
                parserUsed = "SCREEN_PAY_SUCCESS"
            ),
            summaryText = frame1Snap.texts.joinToString("\n"),
            discountAmountMicros = 0L
        )
        val r1 = orchestrator.handleScreenCapture(frame1Snap, frame1Outcome)
        assertEquals(ParseStatus.MATCHED_LOCAL, r1.status)
        val shadowTxId = requireNotNull(r1.transactionId)

        // 2. t0 + 1000ms：并发到达银行实付短信 ￥15.24（尾号 6978）
        val rSms = orchestrator.handleIncomingCapture(
            CaptureInput(
                channel = CaptureChannel.SMS,
                sourcePackage = "95188",
                title = "短信 (95188)",
                content = "【网商银行】您尾号6978储蓄卡快捷支付支出人民币15.24元",
                timestamp = t0 + 1_000L
            )
        )
        assertEquals(ParseStatus.MATCHED_LOCAL, rSms.status)
        assertFalse(rSms.mergedIntoExisting)
        val smsTxId = requireNotNull(rSms.transactionId)
        assertNotEquals(shadowTxId, smsTxId)
        assertEquals(2, transactionDao.getAll().size)

        // 3. t0 + 2253ms：支付宝最终优惠帧 ￥15.24 + 优惠 ￥3.76 -> 融合入银行实付主单并删除原价影子单
        val t2 = t0 + 2_253L
        val frame2Snap = frame1Snap.copy(
            texts = listOf("支付成功", "￥15.24", "钟大强猪脚饭（蔡家店）", "￥19.00", "碰一下立减", "-￥3.76", "付款方式", "网商银行储蓄卡(6978)"),
            capturedAtMillis = t2
        )
        val frame2Outcome = ScreenParseOutcome(
            pageKind = ScreenPageKind.PAY_SUCCESS,
            draft = ParsedBillDraft(
                type = TransactionType.EXPENSE,
                origAmountMicros = paidMicros,
                origCurrency = "CNY",
                accountId = mybankAccountId,
                accountHint = "6978",
                categoryId = diningCategory.id,
                categoryName = diningCategory.name,
                merchant = "钟大强猪脚饭（蔡家店）",
                note = "网商银行储蓄卡(6978)",
                timestamp = t2,
                parserUsed = "SCREEN_PAY_SUCCESS"
            ),
            summaryText = frame2Snap.texts.joinToString("\n"),
            discountAmountMicros = discountMicros
        )
        val r2 = orchestrator.handleScreenCapture(frame2Snap, frame2Outcome)
        assertEquals(ParseStatus.MERGED_DEDUP, r2.status)
        assertTrue(r2.mergedIntoExisting)
        assertEquals(smsTxId, r2.transactionId)

        // 最终仅保留 1 笔实付交易，原价影子单已删除，两账户余额均准确
        assertEquals(1, transactionDao.getAll().size)
        assertNull(transactionDao.getById(shadowTxId))
        val finalTx = transactionDao.getById(smsTxId)!!
        assertEquals(paidMicros, finalTx.origAmountMicros)
        assertEquals(discountMicros, finalTx.discountAmountMicros)
        assertEquals("钟大强猪脚饭（蔡家店）", finalTx.merchant)
        assertEquals(mybankAccountId, finalTx.accountId)
        assertEquals(0L, accountDao.getById(alipayWallet.id)!!.balanceMicros)
        assertEquals(-paidMicros, accountDao.getById(mybankAccountId)!!.balanceMicros)

        val shadowLog = rawLogDao.getById(r1.logId)!!
        assertEquals(ParseStatus.MERGED_DEDUP, shadowLog.parseStatus)
        assertEquals(smsTxId, shadowLog.linkedTransactionId)
    }

    @Test
    fun doesNotFalselyApplyDiscountCorrectionWhenSumMismatchesWindowExceedsMerchantDiffersOrAlreadyDiscounted() = runTest {
        val orchestrator = buildOrchestrator()
        val alipayWallet = accountDao.getByName("支付宝")!!
        val diningCategory = categoryDao.findByNameAndType("三餐外食", TransactionType.EXPENSE)!!
        val originalMicros = MoneyAmount.parseToMicros("19.00")!!
        val paidMicros = MoneyAmount.parseToMicros("15.24")!!
        val discountMicros = MoneyAmount.parseToMicros("3.76")!!

        fun makePaySuccess(
            merchant: String,
            amountMicros: Long,
            timestamp: Long,
            discount: Long = 0L
        ): Pair<ScreenSnapshot, ScreenParseOutcome> {
            val snap = ScreenSnapshot(
                packageName = "com.eg.android.AlipayGphone",
                className = "com.alipay.android.msp.ui.views.MspContainerActivity",
                texts = listOf("支付成功", merchant, "￥${MoneyAmount.microsToBigDecimal(amountMicros)}", "完成"),
                capturedAtMillis = timestamp
            )
            val outcome = ScreenParseOutcome(
                pageKind = ScreenPageKind.PAY_SUCCESS,
                draft = ParsedBillDraft(
                    type = TransactionType.EXPENSE,
                    origAmountMicros = amountMicros,
                    origCurrency = "CNY",
                    accountId = alipayWallet.id,
                    categoryId = diningCategory.id,
                    categoryName = diningCategory.name,
                    merchant = merchant,
                    note = "",
                    timestamp = timestamp,
                    parserUsed = "SCREEN_PAY_SUCCESS"
                ),
                summaryText = snap.texts.joinToString("\n"),
                discountAmountMicros = discount
            )
            return snap to outcome
        }

        // 1. 30s 内同店但不满足 实付+优惠 == 原价（14.00 + 3.76 = 17.76 != 19.00）-> 不误合并
        val tA = 1_798_103_000_000L
        val (snapA1, outA1) = makePaySuccess("钟大强猪脚饭（蔡家店）", originalMicros, tA, discount = 0L)
        val (snapA2, outA2) = makePaySuccess("钟大强猪脚饭（蔡家店）", MoneyAmount.parseToMicros("14.00")!!, tA + 3_000L, discount = discountMicros)
        val rA1 = orchestrator.handleScreenCapture(snapA1, outA1)
        val rA2 = orchestrator.handleScreenCapture(snapA2, outA2)
        assertFalse(rA2.mergedIntoExisting)
        assertNotEquals(rA1.transactionId, rA2.transactionId)

        // 2. 超 30s 窗口（tB + 31_000L）-> 不误合并
        val tB = tA + 600_000L
        val (snapB1, outB1) = makePaySuccess("阿婆面馆（渝北店）", originalMicros, tB, discount = 0L)
        val (snapB2, outB2) = makePaySuccess("阿婆面馆（渝北店）", paidMicros, tB + 31_000L, discount = discountMicros)
        val rB1 = orchestrator.handleScreenCapture(snapB1, outB1)
        val rB2 = orchestrator.handleScreenCapture(snapB2, outB2)
        assertFalse(rB2.mergedIntoExisting)
        assertNotEquals(rB1.transactionId, rB2.transactionId)

        // 3. 30s 内不同商户但金额满足 实付+优惠 == 原价 -> 不误合并
        val tC = tB + 600_000L
        val (snapC1, outC1) = makePaySuccess("钟大强猪脚饭（蔡家店）", originalMicros, tC, discount = 0L)
        val (snapC2, outC2) = makePaySuccess("老乡鸡（蔡家店）", paidMicros, tC + 3_000L, discount = discountMicros)
        val rC1 = orchestrator.handleScreenCapture(snapC1, outC1)
        val rC2 = orchestrator.handleScreenCapture(snapC2, outC2)
        assertFalse(rC2.mergedIntoExisting)
        assertNotEquals(rC1.transactionId, rC2.transactionId)

        // 4. 30s 内同店且满足 实付+优惠 == 原价，但原交易已有优惠（discountAmountMicros > 0）-> 不误合并
        val tD = tC + 600_000L
        val (snapD1, outD1) = makePaySuccess("袁记云饺（蔡家店）", originalMicros, tD, discount = MoneyAmount.parseToMicros("1.00")!!)
        val (snapD2, outD2) = makePaySuccess("袁记云饺（蔡家店）", paidMicros, tD + 3_000L, discount = discountMicros)
        val rD1 = orchestrator.handleScreenCapture(snapD1, outD1)
        val rD2 = orchestrator.handleScreenCapture(snapD2, outD2)
        assertFalse(rD2.mergedIntoExisting)
        assertNotEquals(rD1.transactionId, rD2.transactionId)

        // 4 组场景各保留 2 笔，共 8 笔独立交易
        assertEquals(8, transactionDao.getAll().size)
    }

    @Test
    fun endToEndRealParserAlipayNfcTwoFramesAndAutoConfirmedShadowCleanup() = runTest {
        val orchestrator = buildOrchestrator()
        val parser = ScreenBillParser()
        val myBankCardId = accountDao.insert(
            AccountEntity(
                name = "网商银行储蓄卡(6978)",
                groupType = AccountGroup.DEBIT,
                currencyCode = "CNY",
                balanceMicros = MoneyAmount.parseToMicros("1000.00")!!
            )
        )
        aliasDao.insert(
            AccountAliasEntity(
                accountId = myBankCardId,
                matchType = AliasMatchType.CARD_LAST4,
                pattern = "6978",
                priority = 120,
                enabled = true
            )
        )
        val aliases = aliasDao.getAll()
        val accounts = accountDao.getAll()
        val categories = categoryDao.getAll()
        val alipayWallet = accountDao.getByName("支付宝")!!
        val initialAlipayBalance = alipayWallet.balanceMicros
        val initialMyBankBalance = accountDao.getById(myBankCardId)!!.balanceMicros

        // 1. 真实 ScreenBillParser + CaptureOrchestrator 端到端贯通用户两条真实支付宝碰一下报文
        val t0 = 1_798_193_766_623L
        val frame1Snap = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "com.alipay.android.msp.ui.views.MspContainerActivity",
            texts = listOf("支付成功", "钟大强猪脚饭（蔡家店）", "￥19.00", "完成"),
            capturedAtMillis = t0
        )
        val frame1Out = parser.parse(frame1Snap, aliases, accounts, categories)
        assertEquals(ScreenPageKind.PAY_SUCCESS, frame1Out.pageKind)
        assertEquals(MoneyAmount.parseToMicros("19.00"), frame1Out.draft!!.origAmountMicros)
        assertEquals(0L, frame1Out.discountAmountMicros)

        val res1 = orchestrator.handleScreenCapture(frame1Snap, frame1Out)
        assertEquals(ParseStatus.MATCHED_LOCAL, res1.status)
        val txId = requireNotNull(res1.transactionId)

        val frame2Snap = ScreenSnapshot(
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
            ),
            capturedAtMillis = t0 + 2_253L
        )
        val frame2Out = parser.parse(frame2Snap, aliases, accounts, categories)
        assertEquals(ScreenPageKind.PAY_SUCCESS, frame2Out.pageKind)
        assertEquals(MoneyAmount.parseToMicros("15.24"), frame2Out.draft!!.origAmountMicros)
        assertEquals(MoneyAmount.parseToMicros("3.76"), frame2Out.discountAmountMicros)

        val res2 = orchestrator.handleScreenCapture(frame2Snap, frame2Out)
        assertEquals(ParseStatus.MERGED_DEDUP, res2.status)
        assertTrue(res2.mergedIntoExisting)
        assertEquals(txId, res2.transactionId)
        assertEquals(1, transactionDao.getAll().size)

        val corrected = transactionDao.getById(txId)!!
        assertEquals(MoneyAmount.parseToMicros("15.24"), corrected.origAmountMicros)
        assertEquals(MoneyAmount.parseToMicros("3.76"), corrected.discountAmountMicros)
        assertEquals(myBankCardId, corrected.accountId)
        assertTrue(corrected.note.contains("网商银行储蓄卡(6978)"))
        assertEquals(initialAlipayBalance, accountDao.getById(alipayWallet.id)!!.balanceMicros)
        assertEquals(
            initialMyBankBalance - MoneyAmount.parseToMicros("15.24")!!,
            accountDao.getById(myBankCardId)!!.balanceMicros
        )

        // 2. 并发竞态下原价影子单被悬浮窗连发队列自动确认为 CONFIRMED 时，第 2 帧到来仍能将其清理
        val t1 = t0 + 600_000L
        val shadowSnap = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "com.alipay.android.msp.ui.views.MspContainerActivity",
            texts = listOf("支付成功", "老麻抄手（蔡家店）", "￥19.00", "完成"),
            capturedAtMillis = t1
        )
        val shadowRes = orchestrator.handleScreenCapture(
            shadowSnap,
            parser.parse(shadowSnap, aliases, accounts, categories)
        )
        val shadowTxId = requireNotNull(shadowRes.transactionId)
        // 模拟 1 秒后银行实付短信先到并导致悬浮窗队列自动确认了前序影子单
        val smsRes = orchestrator.handleIncomingCapture(
            CaptureInput(
                channel = CaptureChannel.SMS,
                sourcePackage = "95555",
                title = "网商银行",
                content = "【网商银行】您尾号6978储蓄卡消费人民币15.24元",
                timestamp = t1 + 1_000L
            )
        )
        val smsTxId = requireNotNull(smsRes.transactionId)
        ledgerService.confirmTransaction(shadowTxId)
        assertEquals(TransactionStatus.CONFIRMED, transactionDao.getById(shadowTxId)!!.status)

        val finalSnap = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "com.alipay.android.msp.ui.views.MspContainerActivity",
            texts = listOf(
                "支付成功",
                "￥15.24",
                "老麻抄手（蔡家店）",
                "￥19.00",
                "碰一下立减",
                "-￥3.76",
                "付款方式",
                "网商银行储蓄卡(6978)"
            ),
            capturedAtMillis = t1 + 2_200L
        )
        val finalRes = orchestrator.handleScreenCapture(
            finalSnap,
            parser.parse(finalSnap, aliases, accounts, categories)
        )
        assertEquals(ParseStatus.MERGED_DEDUP, finalRes.status)
        assertEquals(smsTxId, finalRes.transactionId)
        assertNull(transactionDao.getById(shadowTxId))
        val smsTx = transactionDao.getById(smsTxId)!!
        assertEquals(MoneyAmount.parseToMicros("15.24"), smsTx.origAmountMicros)
        assertEquals(MoneyAmount.parseToMicros("3.76"), smsTx.discountAmountMicros)
        assertEquals(2, transactionDao.getAll().size)
    }
}
