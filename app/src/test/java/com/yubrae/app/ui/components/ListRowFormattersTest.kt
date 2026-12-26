package com.yubrae.app.ui.components

import com.yubrae.app.data.db.ExchangeRateEntity
import com.yubrae.app.data.db.TransactionEntity
import com.yubrae.app.data.db.TransactionStatus
import com.yubrae.app.data.db.TransactionType
import com.yubrae.app.ui.screens.transactions.HeaderFootnotePillSpec
import com.yubrae.app.ui.screens.transactions.HeaderForeignCurrencyPillModel
import com.yubrae.app.ui.screens.transactions.buildCompactRowDetail
import com.yubrae.app.ui.screens.transactions.buildHeaderForeignCurrencyPills
import com.yubrae.app.ui.screens.transactions.buildHeaderMetaFootnotePills
import com.yubrae.app.ui.screens.transactions.formatHeaderForeignSymbolAmount
import com.yubrae.app.ui.screens.transactions.formatRefundNetExpenseAmount
import com.yubrae.app.ui.screens.transactions.resolveVisibleForeignCurrencyPills
import com.yubrae.app.ui.viewmodel.aggregateForeignCurrencySummaries
import com.yubrae.app.ui.viewmodel.computeRefundedAmountByOrigTxId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class ListRowFormattersTest {

    @Test
    fun cleanListRowNote_stripsAutoNotificationBoilerplateToEmpty() {
        assertEquals("", KairoFormats.cleanListRowNote("刷卡完成，交易金额：1.80元"))
        assertEquals("", KairoFormats.cleanListRowNote("充值金额: 50.00元 · 卡内余额: 66.35元"))
        assertEquals("", KairoFormats.cleanListRowNote("支付成功，交易金额：12.50元"))
        assertEquals("", KairoFormats.cleanListRowNote("付款成功！消费金额：1,280.50元，账户余额：3,400.00元。"))
        assertEquals("", KairoFormats.cleanListRowNote("扣款成功 · 入账金额: $12.00 USD · 剩余余额: 100.00元"))
        assertEquals("", KairoFormats.cleanListRowNote("充值成功，交易金额：50.00元；卡内余额：66.35元"))
        assertEquals("", KairoFormats.cleanListRowNote("地址: 朝阳区 · 优惠 2.00元 · 交易单号：TX9988"))
        assertEquals("", KairoFormats.cleanListRowNote("   "))
    }

    @Test
    fun cleanListRowNote_preservesRealHumanNotesAndMixedSegments() {
        assertEquals("信用卡还款", KairoFormats.cleanListRowNote("信用卡还款"))
        assertEquals("午饭打包", KairoFormats.cleanListRowNote("午饭打包"))
        assertEquals("六婆辣椒面香辣蘸料", KairoFormats.cleanListRowNote("六婆辣椒面香辣蘸料"))
        assertEquals("重庆畅通卡", KairoFormats.cleanListRowNote("重庆畅通卡 · 刷卡完成，交易金额：1.80元"))
        assertEquals("重庆畅通卡", KairoFormats.cleanListRowNote("重庆畅通卡，刷卡完成，交易金额：1.80元"))
        assertEquals("和朋友聚餐，人均80", KairoFormats.cleanListRowNote("和朋友聚餐，人均80"))
        assertEquals("周末大采购！买了咖啡。", KairoFormats.cleanListRowNote("周末大采购！买了咖啡。"))
        assertEquals("午饭打包", KairoFormats.cleanListRowNote("午饭打包 · 优惠金额：2.00元 · 支付成功"))
    }

    @Test
    fun cleanListRowNote_stripsUnicodeInvisibleAndFullWidthWhitespace() {
        assertEquals("", KairoFormats.cleanListRowNote("\u00A0\u00A0\u3000\u200B\uFEFF"))
        assertEquals("信用卡还款", KairoFormats.cleanListRowNote("\u00A0\u3000 · 信用卡还款"))
        assertEquals("信用卡还款", KairoFormats.cleanListRowNote("信用卡还款 · \u00A0\u3000 · \u200B\uFEFF"))
        assertEquals("瑞幸 咖啡", KairoFormats.cleanListRowNote("\uFEFF\u00A0瑞幸\u3000咖啡\u200B"))
        assertEquals("重庆畅通卡", KairoFormats.cleanListRowNote("重庆畅通卡\u00A0·\u00A0刷卡完成，交易金额：1.80元"))
    }

    @Test
    fun buildCompactRowDetail_eliminatesInvisibleWhitespaceBlankDots() {
        assertEquals(
            "信用卡还款",
            buildCompactRowDetail(
                merchant = "\u00A0\u00A0\u00A0",
                rawNote = "信用卡还款",
                line1Title = "招商储蓄卡 → 招商信用卡",
                categoryName = null,
                parentCategoryName = null,
                accountName = "招商储蓄卡",
                toAccountName = "招商信用卡"
            )
        )
        assertEquals(
            "信用卡还款",
            buildCompactRowDetail(
                merchant = "\u3000\u3000",
                rawNote = "\u200B信用卡还款\uFEFF",
                line1Title = "还款",
                categoryName = "还款",
                parentCategoryName = null,
                accountName = "银行卡",
                toAccountName = null
            )
        )
        assertEquals(
            "",
            buildCompactRowDetail(
                merchant = "\u00A0\u3000\u200B",
                rawNote = "\u00A0\u3000\uFEFF",
                line1Title = "餐饮",
                categoryName = "餐饮",
                parentCategoryName = null,
                accountName = "零钱",
                toAccountName = null
            )
        )
        assertEquals(
            "招商银行 · 信用卡还款",
            buildCompactRowDetail(
                merchant = "\u00A0招商银行\u3000",
                rawNote = "\u00A0信用卡还款\u200B",
                line1Title = "转账",
                categoryName = null,
                parentCategoryName = null,
                accountName = "零钱",
                toAccountName = "信用卡"
            )
        )
        assertEquals(
            "信用卡还款",
            buildCompactRowDetail(
                merchant = " \u00A0·\u3000 ",
                rawNote = "信用卡还款",
                line1Title = "转账",
                categoryName = null,
                parentCategoryName = null,
                accountName = "零钱",
                toAccountName = "信用卡"
            )
        )
    }

    @Test
    fun formatDayHeaderParts_handlesTodayYesterdayNormalDayAndCrossYear() {
        val today = LocalDate.of(2026, 11, 27)

        assertEquals(
            "11月27日" to "今天",
            KairoFormats.formatDayHeaderParts(LocalDate.of(2026, 11, 27), today = today)
        )
        assertEquals(
            "11月26日" to "昨天",
            KairoFormats.formatDayHeaderParts(LocalDate.of(2026, 11, 26), today = today)
        )
        assertEquals(
            "11月25日" to "周三",
            KairoFormats.formatDayHeaderParts(LocalDate.of(2026, 11, 25), today = today)
        )
        assertEquals(
            "11月22日" to "周日",
            KairoFormats.formatDayHeaderParts(LocalDate.of(2026, 11, 22), today = today)
        )
        assertEquals(
            "2025年12月31日" to "周三",
            KairoFormats.formatDayHeaderParts(LocalDate.of(2025, 12, 31), today = today)
        )
        assertEquals(
            "2025年12月31日" to "昨天",
            KairoFormats.formatDayHeaderParts(
                date = LocalDate.of(2025, 12, 31),
                today = LocalDate.of(2026, 1, 1)
            )
        )
    }

    @Test
    fun formatPlainSignedAmount_alwaysIncludesCurrencySymbolOrCode() {
        assertEquals("-\u00A0¥\u20091.80", KairoFormats.formatPlainSignedAmount(-18_000L, "CNY", "CNY"))
        assertEquals("+\u00A0¥\u2009106.00", KairoFormats.formatPlainSignedAmount(1_060_000L, "CNY", "CNY"))
        assertEquals("¥\u200950.00", KairoFormats.formatPlainSignedAmount(500_000L, "CNY", "CNY", showSign = false))
        assertEquals("¥\u20091,280.50", KairoFormats.formatPlainSignedAmount(12_805_000L, "CNY", "CNY", showSign = false))
        assertEquals("¥\u20090.00", KairoFormats.formatPlainSignedAmount(0L, "CNY", "CNY", showSign = true))
        assertEquals("-\u00A0¥\u20090.00", formatRefundNetExpenseAmount(0L, "CNY", "CNY"))
        assertEquals("-\u00A00.00 CHF", formatRefundNetExpenseAmount(0L, "CHF", "CNY"))
        assertEquals("-\u00A0¥\u200912.66", formatRefundNetExpenseAmount(126_600L, "CNY", "CNY"))
        assertEquals("-\u00A0¥\u20091.80", KairoFormats.formatPlainSignedAmount(-18_000L, "cny", "CNY"))

        assertEquals("-\u00A0$\u200953.16", KairoFormats.formatPlainSignedAmount(-531_600L, "USD", "CNY"))
        assertEquals("+\u00A0$\u200912.00", KairoFormats.formatPlainSignedAmount(120_000L, "USD", "CNY"))
        assertEquals("$\u200912.00", KairoFormats.formatPlainSignedAmount(120_000L, "USD", "CNY", showSign = false))
        assertEquals("-\u00A0€\u200925.00", KairoFormats.formatPlainSignedAmount(-250_000L, "EUR", "CNY"))
        assertEquals("-\u00A0JP¥\u20091,200", KairoFormats.formatPlainSignedAmount(-12_000_000L, "JPY", "CNY"))
        assertEquals("-\u00A012.00 CHF", KairoFormats.formatPlainSignedAmount(-120_000L, "CHF", "CNY"))
        assertEquals("12.00 CHF", KairoFormats.formatPlainSignedAmount(120_000L, "CHF", "CNY", showSign = false))
        assertEquals("+\u00A0฿\u200950.00", KairoFormats.formatPlainSignedAmount(500_000L, "THB", "CNY"))
        assertEquals("+\u00A050.00 OMR", KairoFormats.formatPlainSignedAmount(500_000L, "OMR", "CNY"))

        assertEquals("-\u00A0$\u200910.00", KairoFormats.formatPlainSignedAmount(-100_000L, "USD", "USD"))
        assertEquals("+\u00A0$\u200910.00", KairoFormats.formatPlainSignedAmount(100_000L, "USD", "USD"))
        assertEquals("$\u20090.00", KairoFormats.formatPlainSignedAmount(0L, "USD", "USD", showSign = true))
        assertEquals("-\u00A012.00 CHF", KairoFormats.formatPlainSignedAmount(-120_000L, "CHF", "CHF"))
        assertEquals("-\u00A0¥\u200910.00", KairoFormats.formatPlainSignedAmount(-100_000L, "CNY", "USD"))
    }

    @Test
    fun buildHeaderForeignCurrencyPills_formatsFlagsAndCleanAmountsWithoutRedundantSymbols() {
        val pills = buildHeaderForeignCurrencyPills(
            foreignCurrencySummaries = listOf(
                Triple("USD", 531_600L, 120_000L),
                Triple("EUR", 148_000L, 0L),
                Triple("JPY", 14_400_000L, 0L),
                Triple("SGD", 0L, 3_800L),
                Triple("THB", 0L, 500_000L),
                Triple("OMR", 0L, 500_000L),
                Triple("GBP", 0L, 0L)
            ),
            privacyMasked = false
        )
        assertEquals(
            listOf(
                HeaderForeignCurrencyPillModel("USD", "🇺🇸", "-53.16", "+12.00", masked = false),
                HeaderForeignCurrencyPillModel("EUR", "🇪🇺", "-14.80", null, masked = false),
                HeaderForeignCurrencyPillModel("JPY", "🇯🇵", "-1,440", null, masked = false),
                HeaderForeignCurrencyPillModel("SGD", "🇸🇬", null, "+0.38", masked = false),
                HeaderForeignCurrencyPillModel("THB", "🇹🇭", null, "+50.00", masked = false),
                HeaderForeignCurrencyPillModel("OMR", "🌐", null, "+50.00", masked = false)
            ),
            pills
        )

        val maskedPills = buildHeaderForeignCurrencyPills(
            foreignCurrencySummaries = listOf(Triple("USD", 531_600L, 0L)),
            privacyMasked = true
        )
        assertEquals(
            listOf(HeaderForeignCurrencyPillModel("USD", "🇺🇸", null, null, masked = true)),
            maskedPills
        )
    }

    @Test
    fun formatHeaderForeignSymbolAmount_prefixesCurrencySymbolBeforeNumber() {
        assertEquals("+$280.39", formatHeaderForeignSymbolAmount("+280.39", "USD"))
        assertEquals("-€14.80", formatHeaderForeignSymbolAmount("-14.80", "EUR"))
        assertEquals("-¥2,160", formatHeaderForeignSymbolAmount("-2,160", "JPY"))
        assertEquals("-₺225.00", formatHeaderForeignSymbolAmount("-225.00", "TRY"))
        assertEquals("-S$0.38", formatHeaderForeignSymbolAmount("-0.38", "SGD"))
        assertEquals("-CHF\u200912.00", formatHeaderForeignSymbolAmount("-12.00", "CHF"))
    }

    @Test
    fun resolveVisibleForeignCurrencyPills_collapsesOverThresholdAndPromotesSelectedCurrency() {
        val allPills = listOf("USD", "EUR", "JPY", "SGD", "HKD", "GBP", "AUD", "CAD").map { code ->
            HeaderForeignCurrencyPillModel(code, "🌐", "-10.00", null, masked = false)
        }

        val (sixVisible, sixHidden) = resolveVisibleForeignCurrencyPills(allPills.take(6), expanded = false)
        assertEquals(6, sixVisible.size)
        assertEquals(0, sixHidden)

        val (collapsedVisible, collapsedHidden) = resolveVisibleForeignCurrencyPills(allPills, expanded = false)
        assertEquals(listOf("USD", "EUR", "JPY", "SGD", "HKD"), collapsedVisible.map { it.code })
        assertEquals(3, collapsedHidden)

        val (promotedVisible, promotedHidden) = resolveVisibleForeignCurrencyPills(
            pills = allPills,
            expanded = false,
            selectedCurrencyCode = "CAD"
        )
        assertEquals(listOf("USD", "EUR", "JPY", "SGD", "CAD"), promotedVisible.map { it.code })
        assertEquals(3, promotedHidden)

        val (expandedVisible, expandedHidden) = resolveVisibleForeignCurrencyPills(allPills, expanded = true)
        assertEquals(8, expandedVisible.size)
        assertEquals(0, expandedHidden)
    }

    @Test
    fun buildHeaderMetaFootnotePills_separatesDiscountAndFeeAndRespectsPrivacy() {
        assertEquals(
            listOf(
                HeaderFootnotePillSpec("本月已省", "¥\u20095.00", isDiscount = true),
                HeaderFootnotePillSpec("手续费", "¥\u20091.20", isDiscount = false)
            ),
            buildHeaderMetaFootnotePills(
                monthDiscountBaseMicros = 50_000L,
                monthFeeBaseMicros = 12_000L,
                baseCurrency = "CNY",
                privacyMasked = false
            )
        )
        assertEquals(
            listOf(HeaderFootnotePillSpec("本月已省", "****", isDiscount = true)),
            buildHeaderMetaFootnotePills(
                monthDiscountBaseMicros = 50_000L,
                monthFeeBaseMicros = 0L,
                baseCurrency = "CNY",
                privacyMasked = true
            )
        )
        assertTrue(
            buildHeaderMetaFootnotePills(0L, 0L, "CNY", privacyMasked = false).isEmpty()
        )
    }

    @Test
    fun aggregateForeignCurrencySummaries_sortsByBaseVolumeAndNetsOutOfOrderRefunds() {
        val jpyExpense = tx(
            id = 1L,
            type = TransactionType.EXPENSE,
            origAmountMicros = 14_400_000L, // 1,440 JPY
            origCurrency = "JPY"
        )
        val usdRefundBeforeExpense = tx(
            id = 2L,
            type = TransactionType.INCOME,
            origAmountMicros = 200_000L, // 20 USD refund appearing first
            origCurrency = "USD",
            refundOfTxId = 3L
        )
        val usdExpense = tx(
            id = 3L,
            type = TransactionType.EXPENSE,
            origAmountMicros = 1_000_000L, // 100 USD
            origCurrency = "USD"
        )
        val eurIncome = tx(
            id = 4L,
            type = TransactionType.INCOME,
            origAmountMicros = 500_000L, // 50 EUR
            origCurrency = "EUR"
        )
        val baseCnyExpense = tx(
            id = 5L,
            type = TransactionType.EXPENSE,
            origAmountMicros = 9_999_000L,
            origCurrency = "CNY"
        )
        val pendingGbp = tx(
            id = 6L,
            type = TransactionType.EXPENSE,
            origAmountMicros = 500_000L,
            origCurrency = "GBP",
            status = TransactionStatus.PENDING
        )
        val excludedSgd = tx(
            id = 7L,
            type = TransactionType.EXPENSE,
            origAmountMicros = 500_000L,
            origCurrency = "SGD",
            excludeFromStats = true
        )

        val baseAmountByTxId = mapOf(
            1L to 676_800L,   // ~67.68 CNY
            2L to 1_448_000L, // ~144.80 CNY refund
            3L to 7_240_000L, // ~724.00 CNY (net 579.20 CNY)
            4L to 3_810_000L  // ~381.00 CNY
        )

        val result = aggregateForeignCurrencySummaries(
            transactions = listOf(
                jpyExpense,
                usdRefundBeforeExpense,
                usdExpense,
                eurIncome,
                baseCnyExpense,
                pendingGbp,
                excludedSgd
            ),
            baseCurrency = "CNY",
            baseAmountByTxId = baseAmountByTxId
        )

        assertEquals(
            listOf(
                Triple("USD", 800_000L, 0L),
                Triple("EUR", 0L, 500_000L),
                Triple("JPY", 14_400_000L, 0L)
            ),
            result
        )
    }

    @Test
    fun computeRefundedAmountByOrigTxId_sumsMultipleSameCurrencyAndCrossMonthRefunds() {
        val novMillis = 1_795_000_000_000L
        val decMillis = 1_797_600_000_000L
        val origExpense = tx(
            id = 100L,
            type = TransactionType.EXPENSE,
            timestamp = novMillis,
            origAmountMicros = 1_000_000L,
            origCurrency = "CNY"
        )
        val refundSameMonth = tx(
            id = 101L,
            type = TransactionType.INCOME,
            timestamp = novMillis + 3_600_000L,
            origAmountMicros = 300_000L,
            origCurrency = "CNY",
            refundOfTxId = 100L,
            status = TransactionStatus.CONFIRMED
        )
        val refundNextMonth = tx(
            id = 102L,
            type = TransactionType.INCOME,
            timestamp = decMillis,
            origAmountMicros = 255_000L,
            origCurrency = "CNY",
            refundOfTxId = 100L,
            status = TransactionStatus.CONFIRMED
        )
        val pendingRefund = tx(
            id = 103L,
            type = TransactionType.INCOME,
            timestamp = decMillis + 1_000L,
            origAmountMicros = 100_000L,
            origCurrency = "CNY",
            refundOfTxId = 100L,
            status = TransactionStatus.PENDING
        )
        val regularIncome = tx(
            id = 104L,
            type = TransactionType.INCOME,
            timestamp = novMillis,
            origAmountMicros = 500_000L,
            origCurrency = "CNY",
            refundOfTxId = null
        )

        val result = computeRefundedAmountByOrigTxId(
            transactions = listOf(origExpense, refundSameMonth, refundNextMonth, pendingRefund, regularIncome),
            rates = emptyList()
        )

        assertEquals(1, result.size)
        assertEquals(555_000L, result[100L])
    }

    @Test
    fun computeRefundedAmountByOrigTxId_convertsCrossCurrencyRefundToOrigCurrency() {
        val usdToCnyRate = ExchangeRateEntity(
            baseCurrency = "USD",
            targetCurrency = "CNY",
            rateMicros = 7_200_000L,
            date = "2026-11-27",
            source = "TEST"
        )
        val usdExpense = tx(
            id = 200L,
            type = TransactionType.EXPENSE,
            origAmountMicros = 1_000_000L,
            origCurrency = "USD"
        )
        val cnyRefundForUsd = tx(
            id = 201L,
            type = TransactionType.INCOME,
            origAmountMicros = 720_000L,
            origCurrency = "CNY",
            refundOfTxId = 200L
        )
        val cnyExpense = tx(
            id = 300L,
            type = TransactionType.EXPENSE,
            origAmountMicros = 1_000_000L,
            origCurrency = "CNY"
        )
        val usdRefundForCny = tx(
            id = 301L,
            type = TransactionType.INCOME,
            origAmountMicros = 100_000L,
            origCurrency = "USD",
            refundOfTxId = 300L
        )

        val result = computeRefundedAmountByOrigTxId(
            transactions = listOf(usdExpense, cnyRefundForUsd, cnyExpense, usdRefundForCny),
            rates = listOf(usdToCnyRate)
        )

        assertEquals(100_000L, result[200L])
        assertEquals(720_000L, result[300L])
        assertTrue(computeRefundedAmountByOrigTxId(listOf(usdExpense), listOf(usdToCnyRate)).isEmpty())
    }

    @Test
    fun formatDayHeaderParts_updatesRelativeLabelsAcrossMidnightWithoutStaleToday() {
        val dec25 = LocalDate.of(2026, 12, 25)
        val dec26 = LocalDate.of(2026, 12, 26)
        val dec27 = LocalDate.of(2026, 12, 27)

        // 跨午夜前（12月26日）
        assertEquals("12月26日" to "今天", KairoFormats.formatDayHeaderParts(dec26, today = dec26))
        assertEquals("12月25日" to "昨天", KairoFormats.formatDayHeaderParts(dec25, today = dec26))

        // 跨午夜后（12月27日 02:38）：27日为今天，26日变为昨天，25日变为周五
        assertEquals("12月27日" to "今天", KairoFormats.formatDayHeaderParts(dec27, today = dec27))
        assertEquals("12月26日" to "昨天", KairoFormats.formatDayHeaderParts(dec26, today = dec27))
        assertEquals("12月25日" to "周五", KairoFormats.formatDayHeaderParts(dec25, today = dec27))

        // 跨年后（2027年1月1日）：2026年12月31日显示年份与“昨天”
        val jan01 = LocalDate.of(2027, 1, 1)
        val dec31 = LocalDate.of(2026, 12, 31)
        assertEquals("2026年12月31日" to "昨天", KairoFormats.formatDayHeaderParts(dec31, today = jan01))
    }

    @Test
    fun millisUntilNextMidnight_computesExactDelayAcrossRegularMidnightAndNewYear() {
        val shanghai = ZoneId.of("Asia/Shanghai")

        val beforeMidnight = LocalDateTime.of(2026, 12, 26, 23, 59, 55)
            .atZone(shanghai)
            .toInstant()
            .toEpochMilli()
        assertEquals(5_000L, millisUntilNextMidnight(beforeMidnight, shanghai))

        val exactMidnight = LocalDateTime.of(2026, 12, 27, 0, 0, 0)
            .atZone(shanghai)
            .toInstant()
            .toEpochMilli()
        assertEquals(86_400_000L, millisUntilNextMidnight(exactMidnight, shanghai))

        val subSecondBeforeNewYear = LocalDateTime.of(2026, 12, 31, 23, 59, 59, 800_000_000)
            .atZone(shanghai)
            .toInstant()
            .toEpochMilli()
        assertEquals(1_000L, millisUntilNextMidnight(subSecondBeforeNewYear, shanghai))
    }

    private fun tx(
        id: Long,
        type: String,
        timestamp: Long = 1_795_000_000_000L,
        origAmountMicros: Long,
        origCurrency: String = "CNY",
        refundOfTxId: Long? = null,
        status: String = TransactionStatus.CONFIRMED,
        excludeFromStats: Boolean = false
    ) = TransactionEntity(
        id = id,
        type = type,
        timestamp = timestamp,
        origAmountMicros = origAmountMicros,
        origCurrency = origCurrency,
        accountId = 1L,
        accountAmountMicros = origAmountMicros,
        accountCurrency = origCurrency,
        refundOfTxId = refundOfTxId,
        status = status,
        excludeFromStats = excludeFromStats
    )
}
