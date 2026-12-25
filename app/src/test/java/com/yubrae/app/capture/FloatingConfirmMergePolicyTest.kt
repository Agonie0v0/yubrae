package com.yubrae.app.capture

import com.yubrae.app.data.db.AccountEntity
import com.yubrae.app.data.db.AccountGroup
import com.yubrae.app.data.db.CaptureChannel
import com.yubrae.app.data.db.CategoryEntity
import com.yubrae.app.data.db.ReimburseStatus
import com.yubrae.app.data.db.TagTextCodec
import com.yubrae.app.data.db.TransactionEntity
import com.yubrae.app.data.db.TransactionStatus
import com.yubrae.app.data.db.TransactionType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FloatingConfirmMergePolicyTest {

    @Test
    fun pickerResolvesOldNamesWithoutGuessingTheFirstCategoryOrCrossingTypes() {
        val expense = TransactionType.EXPENSE
        val income = TransactionType.INCOME
        val categories = listOf(
            CategoryEntity(id = 1, name = "交通出行", type = expense),
            CategoryEntity(id = 2, name = "打车", parentId = 1, type = expense),
            CategoryEntity(id = 3, name = "其他收入", type = income)
        )
        assertEquals(2L, resolveOverlayCategoryId(expense, 99L, "交通出行/网约打车", categories))
        assertEquals(3L, resolveOverlayCategoryId(income, 2L, "打车", categories))
        assertNull(resolveOverlayCategoryId(expense, null, "未知", categories))
        assertNull(resolveOverlayCategoryId(TransactionType.TRANSFER, 2L, "打车", categories))
    }

    private val sampleAccounts = listOf(
        AccountEntity(id = 1L, name = "支付宝", groupType = AccountGroup.WALLET, currencyCode = "CNY"),
        AccountEntity(id = 2L, name = "招商信用卡6688", groupType = AccountGroup.CREDIT, currencyCode = "CNY"),
        AccountEntity(id = 3L, name = "招商双币卡8899", groupType = AccountGroup.CREDIT, currencyCode = "CNY"),
        AccountEntity(id = 4L, name = "Wise USD", groupType = AccountGroup.WALLET, currencyCode = "USD")
    )

    private fun payload(
        txId: Long,
        merchant: String = "商户$txId",
        autoConfirmSeconds: Int = 8,
        isPreviewMode: Boolean = false
    ): FloatingConfirmService.OverlayPayload = FloatingConfirmService.OverlayPayload(
        transactionId = txId,
        type = TransactionType.EXPENSE,
        origAmountMicros = 10_000_000L * txId.coerceAtLeast(1L),
        origCurrency = "CNY",
        merchant = merchant,
        categoryName = "餐饮美食",
        accountName = "支付宝",
        parserUsed = "LOCAL_RULE",
        autoConfirmSeconds = autoConfirmSeconds,
        isPreviewMode = isPreviewMode
    )

    @Test
    fun rapidFiveTransactionsWhenNotEditing_autoConfirmsEveryPreviousTxWithZeroPendingLeak() {
        val coordinator = FloatingConfirmQueueCoordinator()
        val confirmedIds = mutableListOf<Long>()

        for (txId in 1L..5L) {
            val decision = coordinator.onIncoming(
                incoming = payload(txId),
                isCurrentBeingEdited = false
            )
            assertEquals(FloatingConfirmIncomingAction.SHOW_IMMEDIATELY, decision.action)
            assertEquals(txId, decision.payloadToShow?.transactionId)
            confirmedIds.addAll(decision.txIdsToAutoConfirm)
        }

        // 前 4 笔在切换时已全部自动确认，当前活跃的是第 5 笔
        assertEquals(listOf(1L, 2L, 3L, 4L), confirmedIds)
        assertEquals(5L, coordinator.currentActivePayload()?.transactionId)
        assertTrue(coordinator.queuedPayloadsSnapshot().isEmpty())

        // 第 5 笔倒计时完成确认并结束
        val next = coordinator.onCurrentFinished()
        assertNull(next)
        assertFalse(coordinator.hasPendingWork())
    }

    @Test
    fun incomingTransactionsWhileEditing_enqueuesFifoDeduplicatesAndAdvancesAfterSave() {
        val coordinator = FloatingConfirmQueueCoordinator()

        val d1 = coordinator.onIncoming(payload(101L, merchant = "瑞幸咖啡"), isCurrentBeingEdited = false)
        assertEquals(FloatingConfirmIncomingAction.SHOW_IMMEDIATELY, d1.action)

        // 用户进入编辑态修改 101，期间连发 102、103 及 102 的合单更新
        val d2 = coordinator.onIncoming(payload(102L, merchant = "美团"), isCurrentBeingEdited = true)
        assertEquals(FloatingConfirmIncomingAction.ENQUEUE_WHILE_EDITING, d2.action)
        assertTrue(d2.txIdsToAutoConfirm.isEmpty())

        val d3 = coordinator.onIncoming(payload(103L, merchant = "京东"), isCurrentBeingEdited = true)
        assertEquals(FloatingConfirmIncomingAction.ENQUEUE_WHILE_EDITING, d3.action)

        // 102 更新不重复入队，原地替换 payload
        val d2Updated = coordinator.onIncoming(payload(102L, merchant = "美团·麦当劳"), isCurrentBeingEdited = true)
        assertEquals(FloatingConfirmIncomingAction.ENQUEUE_WHILE_EDITING, d2Updated.action)

        // 正在编辑的 101 自己又来一次后台合单重推 -> 忽略不打断编辑
        val d1Dup = coordinator.onIncoming(payload(101L, merchant = "瑞幸咖啡(旗舰店)"), isCurrentBeingEdited = true)
        assertEquals(FloatingConfirmIncomingAction.IGNORE_KEEP_CURRENT, d1Dup.action)
        assertTrue(d1Dup.txIdsToAutoConfirm.isEmpty())

        // 预览请求不打断正在编辑的真实账单
        val dPreview = coordinator.onIncoming(payload(-1L, isPreviewMode = true), isCurrentBeingEdited = true)
        assertEquals(FloatingConfirmIncomingAction.IGNORE_KEEP_CURRENT, dPreview.action)

        assertEquals(101L, coordinator.currentActivePayload()?.transactionId)
        assertEquals(listOf(102L, 103L), coordinator.queuedPayloadsSnapshot().map { it.transactionId })
        assertEquals("美团·麦当劳", coordinator.queuedPayloadsSnapshot().first().merchant)

        // 101 保存关闭 -> 顺延弹出 102
        val next1 = coordinator.onCurrentFinished()
        assertNotNull(next1)
        assertEquals(102L, next1!!.transactionId)
        assertEquals("美团·麦当劳", next1.merchant)

        // 102 未编辑时又来 104 -> 自动确认 102 并切到 104，103 仍安全留在队中
        val d4 = coordinator.onIncoming(payload(104L, merchant = "盒马"), isCurrentBeingEdited = false)
        assertEquals(FloatingConfirmIncomingAction.SHOW_IMMEDIATELY, d4.action)
        assertEquals(listOf(102L), d4.txIdsToAutoConfirm)
        assertEquals(104L, coordinator.currentActivePayload()?.transactionId)

        // 104 完成 -> 顺延弹出 103 -> 103 完成 -> 服务可退出
        val next2 = coordinator.onCurrentFinished()
        assertEquals(103L, next2?.transactionId)
        assertNull(coordinator.onCurrentFinished())
        assertFalse(coordinator.hasPendingWork())
    }

    @Test
    fun sameTxIdWhenNotEditing_refreshesOverlayWithoutAutoConfirmingItself() {
        val coordinator = FloatingConfirmQueueCoordinator()
        coordinator.onIncoming(payload(201L, merchant = "淘宝平台商户"), isCurrentBeingEdited = false)

        val refresh = coordinator.onIncoming(payload(201L, merchant = "罗技官方旗舰店"), isCurrentBeingEdited = false)
        assertEquals(FloatingConfirmIncomingAction.SHOW_IMMEDIATELY, refresh.action)
        assertTrue(refresh.txIdsToAutoConfirm.isEmpty())
        assertEquals("罗技官方旗舰店", refresh.payloadToShow?.merchant)
    }

    @Test
    fun queueOverflowWhileEditing_autoConfirmsOldestQueuedItemToPreventStuckPending() {
        val coordinator = FloatingConfirmQueueCoordinator(maxQueueSize = 2)
        coordinator.onIncoming(payload(1L), isCurrentBeingEdited = false)
        coordinator.onIncoming(payload(2L), isCurrentBeingEdited = true)
        coordinator.onIncoming(payload(3L), isCurrentBeingEdited = true)

        val overflow = coordinator.onIncoming(payload(4L), isCurrentBeingEdited = true)
        assertEquals(FloatingConfirmIncomingAction.ENQUEUE_WHILE_EDITING, overflow.action)
        assertEquals(listOf(2L), overflow.txIdsToAutoConfirm)
        assertEquals(listOf(3L, 4L), coordinator.queuedPayloadsSnapshot().map { it.transactionId })
    }

    @Test
    fun timeoutPlan_handlesCountdownEditingManualOnlyAndQueuedPayloadsGracefully() {
        // 1. 非编辑态倒计时中的当前账单 -> 自动确认；队列中未展示账单 -> 转通知
        run {
            val coordinator = FloatingConfirmQueueCoordinator()
            coordinator.onIncoming(payload(11L, autoConfirmSeconds = 8), isCurrentBeingEdited = false)
            coordinator.onIncoming(payload(12L, autoConfirmSeconds = 8), isCurrentBeingEdited = true)

            val plan = coordinator.drainForTimeout(isCurrentBeingEdited = false)
            assertEquals(listOf(11L), plan.payloadsToAutoConfirm.map { it.transactionId })
            assertEquals(listOf(12L), plan.payloadsToNotify.map { it.transactionId })
            assertFalse(coordinator.hasPendingWork())
        }

        // 2. 编辑态当前账单 + 队列账单 -> 全部转通知提醒，不静默确认或丢失
        run {
            val coordinator = FloatingConfirmQueueCoordinator()
            coordinator.onIncoming(payload(21L, autoConfirmSeconds = 8), isCurrentBeingEdited = false)
            coordinator.onIncoming(payload(22L, autoConfirmSeconds = 8), isCurrentBeingEdited = true)

            val plan = coordinator.drainForTimeout(isCurrentBeingEdited = true)
            assertTrue(plan.payloadsToAutoConfirm.isEmpty())
            assertEquals(listOf(21L, 22L), plan.payloadsToNotify.map { it.transactionId })
            assertFalse(coordinator.hasPendingWork())
        }

        // 3. autoConfirmSeconds == 0（用户关闭自动确认）-> 转通知而非自动确认
        run {
            val coordinator = FloatingConfirmQueueCoordinator()
            coordinator.onIncoming(payload(31L, autoConfirmSeconds = 0), isCurrentBeingEdited = false)

            val plan = coordinator.drainForTimeout(isCurrentBeingEdited = false)
            assertTrue(plan.payloadsToAutoConfirm.isEmpty())
            assertEquals(listOf(31L), plan.payloadsToNotify.map { it.transactionId })
        }
    }

    @Test
    fun mergeSaveRequest_userEditsOnlyCategory_preservesBackgroundCrossChannelEnrichments() {
        val initialSnapshot = FloatingEditSnapshot(
            type = TransactionType.EXPENSE,
            origAmountMicros = 10_000_000L, // $10.00
            origCurrency = "USD",
            accountId = 1L, // 初始为泛化支付宝账户
            toAccountId = null,
            categoryId = 99L, // 初始分类：其他支出
            ledgerId = 1L,
            merchant = "拼多多平台商户",
            note = "",
            tags = "",
            reimburseStatus = ReimburseStatus.NONE,
            excludeFromStats = false,
            excludeFromBudget = false,
            preserveInitialRate = true
        )

        // 用户在悬浮窗只改了分类（99 -> 12）
        val editedSnapshot = initialSnapshot.copy(categoryId = 12L)

        // 弹窗期间后台银行短信 + 账单详情跨通道合单补全了尾号账户、真实商户、商品名+单号、自动标签、真实人民币折算扣款额
        val latestDbTx = TransactionEntity(
            id = 500L,
            type = TransactionType.EXPENSE,
            timestamp = 1_733_000_000_000L,
            origAmountMicros = 10_000_000L,
            origCurrency = "USD",
            accountId = 3L, // 后台合单升级为招商双币卡8899
            accountAmountMicros = 72_580_000L, // 银行短信真实入账 CNY 72.58
            accountCurrency = "CNY",
            rateToAccountMicros = 7_258_000L,
            categoryId = 99L,
            merchant = "Apple Store",
            note = "iCloud+ 200GB · 单号:202612030001",
            tags = "跨境,拼多多",
            reimburseStatus = ReimburseStatus.NONE,
            sourceType = CaptureChannel.NOTIFICATION,
            rawEventId = 88L,
            status = TransactionStatus.PENDING,
            ledgerId = 1L,
            discountAmountMicros = 1_500_000L,
            feeAmountMicros = 200_000L
        )

        val request = FloatingConfirmMergePolicy.buildMergedSaveRequest(
            txId = 500L,
            initialSnapshot = initialSnapshot,
            editedSnapshot = editedSnapshot,
            latestDbTx = latestDbTx,
            accounts = sampleAccounts,
            fallbackTimestamp = 1_733_000_005_000L,
            fallbackSourceType = CaptureChannel.AUTO_ACCOUNTING,
            fallbackRawEventId = 77L,
            fallbackAttachmentPaths = "",
            fallbackRefundOfTxId = null,
            fallbackReimbursedTxId = null,
            initialAccountAmountMicros = 72_000_000L,
            initialRateToAccountMicros = 7_200_000L
        )

        assertNotNull(request)
        request!!
        // 用户改动的分类生效
        assertEquals(12L, request.categoryId)
        assertEquals(TransactionStatus.CONFIRMED, request.status)
        // 后台合单成果全部完整保留，绝不被旧快照覆写
        assertEquals(3L, request.accountId)
        assertEquals(72_580_000L, request.manualAccountAmountMicros)
        assertEquals("Apple Store", request.merchant)
        assertEquals("iCloud+ 200GB · 单号:202612030001", request.note)
        assertEquals(listOf("跨境", "拼多多"), TagTextCodec.parse(request.tags))
        assertEquals(1_733_000_000_000L, request.timestamp)
        assertEquals(88L, request.rawEventId)
        assertEquals(1_500_000L, request.discountAmountMicros)
        assertEquals(200_000L, request.feeAmountMicros)

        // 明确选回原分类时，即使 ID 没有变化，也应覆盖弹窗打开期间的新推断。
        val reselected = FloatingConfirmMergePolicy.buildMergedSaveRequest(
            txId = 500L, initialSnapshot = initialSnapshot,
            editedSnapshot = initialSnapshot.copy(categoryPicked = true),
            latestDbTx = latestDbTx.copy(categoryId = 12L), accounts = sampleAccounts,
            fallbackTimestamp = latestDbTx.timestamp, fallbackSourceType = CaptureChannel.NOTIFICATION,
            fallbackRawEventId = null, fallbackAttachmentPaths = "", fallbackRefundOfTxId = null,
            fallbackReimbursedTxId = null, initialAccountAmountMicros = 72_000_000L, initialRateToAccountMicros = null
        )
        assertEquals(99L, reselected?.categoryId)
        assertEquals("Apple Store", reselected?.merchant)
    }

    @Test
    fun mergeSaveRequest_threeWayTagMerge_combinesUserEditsWithBackgroundAutoTags() {
        val initial = FloatingEditSnapshot(
            type = TransactionType.EXPENSE,
            origAmountMicros = 35_000_000L,
            origCurrency = "CNY",
            accountId = 1L,
            toAccountId = null,
            categoryId = 10L,
            ledgerId = 1L,
            merchant = "霸王茶姬",
            note = "伯牙绝弦",
            tags = "美团,优惠立减",
            reimburseStatus = ReimburseStatus.NONE,
            excludeFromStats = false,
            excludeFromBudget = false,
            preserveInitialRate = true
        )
        // 用户删掉了「优惠立减」，新增了「刚需」，同时修改了商户名
        val edited = initial.copy(
            merchant = "霸王茶姬(光环店)",
            tags = "美团,刚需"
        )
        // 后台合单在此期间新增了「抖音」标签、更新了尾号账户与单号备注
        val latestDbTx = TransactionEntity(
            id = 501L,
            type = TransactionType.EXPENSE,
            timestamp = 1_733_000_010_000L,
            origAmountMicros = 35_000_000L,
            origCurrency = "CNY",
            accountId = 2L,
            accountAmountMicros = 35_000_000L,
            accountCurrency = "CNY",
            categoryId = 10L,
            merchant = "霸王茶姬",
            note = "伯牙绝弦 · 单号:99887766",
            tags = "美团,优惠立减,抖音",
            status = TransactionStatus.PENDING
        )

        val request = FloatingConfirmMergePolicy.buildMergedSaveRequest(
            txId = 501L,
            initialSnapshot = initial,
            editedSnapshot = edited,
            latestDbTx = latestDbTx,
            accounts = sampleAccounts,
            fallbackTimestamp = 1_733_000_010_000L,
            fallbackSourceType = CaptureChannel.SCREEN,
            fallbackRawEventId = null,
            fallbackAttachmentPaths = "",
            fallbackRefundOfTxId = null,
            fallbackReimbursedTxId = null,
            initialAccountAmountMicros = 35_000_000L,
            initialRateToAccountMicros = 1_000_000L
        )!!

        // 用户修改的商户生效；未改动的尾号账户和带单号备注保留
        assertEquals("霸王茶姬(光环店)", request.merchant)
        assertEquals(2L, request.accountId)
        assertEquals("伯牙绝弦 · 单号:99887766", request.note)
        // 标签三方合并：删掉「优惠立减」，保留「美团」与后台新增的「抖音」，并加入用户新增的「刚需」
        assertEquals(listOf("美团", "抖音", "刚需"), TagTextCodec.parse(request.tags))
    }

    @Test
    fun mergeSaveRequest_userChangesAmountOrAccount_clearsStaleManualConversionRate() {
        val initial = FloatingEditSnapshot(
            type = TransactionType.EXPENSE,
            origAmountMicros = 10_000_000L,
            origCurrency = "USD",
            accountId = 3L,
            toAccountId = null,
            categoryId = 10L,
            ledgerId = 1L,
            merchant = "OpenAI",
            note = "",
            tags = "跨境",
            reimburseStatus = ReimburseStatus.NONE,
            excludeFromStats = false,
            excludeFromBudget = false,
            preserveInitialRate = true
        )
        val edited = initial.copy(
            origAmountMicros = 20_000_000L,
            preserveInitialRate = false
        )
        val latestDbTx = TransactionEntity(
            id = 502L,
            type = TransactionType.EXPENSE,
            timestamp = 1_733_000_020_000L,
            origAmountMicros = 10_000_000L,
            origCurrency = "USD",
            accountId = 3L,
            accountAmountMicros = 72_580_000L,
            accountCurrency = "CNY",
            rateToAccountMicros = 7_258_000L,
            categoryId = 10L,
            merchant = "OpenAI",
            note = "ChatGPT Plus",
            tags = "跨境",
            status = TransactionStatus.PENDING
        )

        val request = FloatingConfirmMergePolicy.buildMergedSaveRequest(
            txId = 502L,
            initialSnapshot = initial,
            editedSnapshot = edited,
            latestDbTx = latestDbTx,
            accounts = sampleAccounts,
            fallbackTimestamp = 1_733_000_020_000L,
            fallbackSourceType = CaptureChannel.SMS,
            fallbackRawEventId = null,
            fallbackAttachmentPaths = "",
            fallbackRefundOfTxId = null,
            fallbackReimbursedTxId = null,
            initialAccountAmountMicros = 72_580_000L,
            initialRateToAccountMicros = 7_258_000L
        )!!

        assertEquals(20_000_000L, request.origAmountMicros)
        assertNull(request.manualAccountAmountMicros)
        assertNull(request.manualRateToAccountMicros)
        assertEquals("ChatGPT Plus", request.note)
    }

    @Test
    fun inPlaceRefreshPolicy_alipayNfcCorrectedToActualPaid_prefersLatestDbFields() {
        val accounts = sampleAccounts + AccountEntity(
            id = 5L,
            name = "网商银行储蓄卡(6978)",
            groupType = AccountGroup.DEBIT,
            currencyCode = "CNY"
        )
        val categories = listOf(
            CategoryEntity(id = 10L, name = "餐饮美食", type = TransactionType.EXPENSE),
            CategoryEntity(id = 11L, name = "购物消费", type = TransactionType.EXPENSE),
            CategoryEntity(id = 99L, name = "其他支出", type = TransactionType.EXPENSE)
        )

        // 首次碰一下弹出原价 ¥19.00（支付宝、空备注），随后后台原地更正 DB 为实付 ¥15.24 并再次通知刷新
        val incomingPayload = FloatingConfirmService.OverlayPayload(
            transactionId = 3448L,
            type = TransactionType.EXPENSE,
            origAmountMicros = 19_000_000L,
            origCurrency = "CNY",
            merchant = "美宜佳",
            categoryName = "其他支出",
            accountName = "支付宝",
            parserUsed = "ALIPAY_NFC",
            autoConfirmSeconds = 8
        )
        val latestDbTx = TransactionEntity(
            id = 3448L,
            type = TransactionType.EXPENSE,
            timestamp = 1_733_000_030_000L,
            origAmountMicros = 15_240_000L,
            origCurrency = "CNY",
            accountId = 5L,
            accountAmountMicros = 15_240_000L,
            accountCurrency = "CNY",
            rateToAccountMicros = 1_000_000L,
            categoryId = 10L,
            merchant = "美宜佳便利店",
            note = "网商银行储蓄卡(6978)",
            tags = "支付宝碰一下,立减优惠",
            reimburseStatus = ReimburseStatus.PENDING,
            sourceType = CaptureChannel.NOTIFICATION,
            status = TransactionStatus.PENDING,
            ledgerId = 2L,
            excludeFromStats = false,
            excludeFromBudget = true
        )

        val refreshed = FloatingConfirmInPlaceRefreshPolicy.resolveRefreshedFields(
            payload = incomingPayload,
            latestDbTx = latestDbTx,
            accounts = accounts,
            categories = categories,
            ledgerId = 1L
        )

        assertEquals(TransactionType.EXPENSE, refreshed.type)
        assertEquals(15_240_000L, refreshed.origAmountMicros)
        assertEquals("CNY", refreshed.origCurrency)
        assertEquals(5L, refreshed.accountId)
        assertEquals(10L, refreshed.categoryId)
        assertEquals(2L, refreshed.ledgerId)
        assertEquals("美宜佳便利店", refreshed.merchant)
        assertEquals("网商银行储蓄卡(6978)", refreshed.note)
        assertEquals("支付宝碰一下,立减优惠", refreshed.tags)
        assertEquals(ReimburseStatus.PENDING, refreshed.reimburseStatus)
        assertFalse(refreshed.excludeFromStats)
        assertTrue(refreshed.excludeFromBudget)
        assertTrue(refreshed.preserveInitialRate)
        assertEquals(15_240_000L, refreshed.accountAmountMicros)
        assertEquals("CNY", refreshed.accountCurrency)
        assertEquals(1_000_000L, refreshed.rateToAccountMicros)
    }

    @Test
    fun inPlaceRefreshPolicy_whenLatestDbTxIsNull_fallsBackSafelyToOverlayPayload() {
        val categories = listOf(
            CategoryEntity(id = 10L, name = "餐饮美食", type = TransactionType.EXPENSE),
            CategoryEntity(id = 99L, name = "其他支出", type = TransactionType.EXPENSE)
        )
        val payload = FloatingConfirmService.OverlayPayload(
            transactionId = 3449L,
            type = TransactionType.EXPENSE,
            origAmountMicros = 15_240_000L,
            origCurrency = "cny",
            merchant = "全家便利店",
            categoryName = "餐饮美食",
            accountName = "招商信用卡6688",
            parserUsed = "LOCAL_RULE",
            autoConfirmSeconds = 8,
            accountAmountMicros = 0L,
            accountCurrency = ""
        )

        val refreshed = FloatingConfirmInPlaceRefreshPolicy.resolveRefreshedFields(
            payload = payload,
            latestDbTx = null,
            accounts = sampleAccounts,
            categories = categories,
            ledgerId = 3L
        )

        assertEquals(TransactionType.EXPENSE, refreshed.type)
        assertEquals(15_240_000L, refreshed.origAmountMicros)
        assertEquals("CNY", refreshed.origCurrency)
        assertEquals(2L, refreshed.accountId)
        assertEquals(1L, refreshed.toAccountId)
        assertEquals(10L, refreshed.categoryId)
        assertEquals(3L, refreshed.ledgerId)
        assertEquals("全家便利店", refreshed.merchant)
        assertEquals("", refreshed.note)
        assertEquals("", refreshed.tags)
        assertEquals(ReimburseStatus.NONE, refreshed.reimburseStatus)
        assertFalse(refreshed.excludeFromStats)
        assertFalse(refreshed.excludeFromBudget)
        assertTrue(refreshed.preserveInitialRate)
        assertEquals(15_240_000L, refreshed.accountAmountMicros)
        assertEquals("CNY", refreshed.accountCurrency)
        assertEquals(1_000_000L, refreshed.rateToAccountMicros)
    }
}
