package com.yubrae.app.capture

import com.yubrae.app.data.db.TransactionType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

class ExternalBillProtocolTest {

    private val shanghaiZone = ZoneId.of("Asia/Shanghai")
    private val fixedNow = 1_764_720_000_000L

    @Test
    fun parseYubraeAndKairoledgerSchemes_supportsCoreAndNewFields() {
        val yubrae = ExternalBillProtocolParser.fromUriString(
            "yubrae://addbill?money=15.50&currency=USD&type=EXPENSE&category=%E6%95%B0%E5%AD%97%E8%AE%A2%E9%98%85&account=%E7%BE%8E%E5%85%83%E8%B4%A6%E6%88%B7&merchant=OpenAI&shopItem=ChatGPT+Plus&remark=%E6%9C%88%E5%BA%A6%E7%BB%AD%E8%B4%B9&tags=%23AI%2C%E8%B7%A8%E5%A2%83%EF%BC%8C%23AI&orderNo=ORD-20261203-01&fee=0.50&discount=1.00&time=1764720000",
            nowMillis = fixedNow,
            zoneId = shanghaiZone
        )
        assertNotNull(yubrae)
        requireNotNull(yubrae)
        assertEquals(155_000L, yubrae.origAmountMicros)
        assertEquals(TransactionType.EXPENSE, yubrae.type)
        assertEquals("USD", yubrae.currency)
        assertEquals("数字订阅", yubrae.categoryName)
        assertEquals("美元账户", yubrae.accountNameOrHint)
        assertEquals("OpenAI", yubrae.merchant)
        assertEquals("ChatGPT Plus", yubrae.shopItem)
        assertEquals("月度续费", yubrae.note)
        assertEquals("AI,跨境", yubrae.tags)
        assertEquals("ORD-20261203-01", yubrae.externalOrderNo)
        assertEquals(5_000L, yubrae.feeMicros)
        assertEquals(10_000L, yubrae.discountMicros)
        assertEquals(1_764_720_000_000L, yubrae.timestamp)
        assertEquals("yubrae", yubrae.protocolSource)
        assertTrue(yubrae.showFloatingPrompt)

        val kairo = ExternalBillProtocolParser.fromUriString(
            "kairoledger://record?amount=28.8&type=0&accountName=%E5%BE%AE%E4%BF%A1%E9%9B%B6%E9%92%B1&showPrompt=0",
            nowMillis = fixedNow,
            zoneId = shanghaiZone
        )
        assertNotNull(kairo)
        requireNotNull(kairo)
        assertEquals(288_000L, kairo.origAmountMicros)
        assertEquals(TransactionType.EXPENSE, kairo.type)
        assertEquals("微信零钱", kairo.accountNameOrHint)
        assertEquals("kairoledger", kairo.protocolSource)
        assertFalse(kairo.showFloatingPrompt)
    }

    @Test
    fun parseAutoAccountingScheme_supportsAllHostsAndRichFields() {
        val bill = ExternalBillProtocolParser.fromUriString(
            "autoaccounting://bill?money=68.90&type=Expend&category=%E7%BD%91%E8%B4%AD%E7%99%BE%E8%B4%A7&accountNameFrom=%E6%8B%9B%E5%95%86%E9%93%B6%E8%A1%8C(1234)&shopName=%E4%BA%AC%E4%B8%9C%E8%87%AA%E8%90%A5&shopItem=%E7%BB%B4%E8%BE%BE%E6%8A%BD%E7%BA%B824%E5%8C%85&remark=%E5%AE%B6%E7%94%A8&note=%E4%BF%83%E9%94%80%E5%9B%A4%E8%B4%A7&tags=%E4%BA%AC%E4%B8%9C%EF%BC%8C%23%E5%88%9A%E9%9C%80%3B%E5%A4%A7%E4%BF%83%7C%E4%BA%AC%E4%B8%9C&tradeNo=JD99887766",
            nowMillis = fixedNow,
            zoneId = shanghaiZone
        )
        assertNotNull(bill)
        requireNotNull(bill)
        assertEquals(689_000L, bill.origAmountMicros)
        assertEquals(TransactionType.EXPENSE, bill.type)
        assertEquals("网购百货", bill.categoryName)
        assertEquals("招商银行(1234)", bill.accountNameOrHint)
        assertEquals("京东自营", bill.merchant)
        assertEquals("维达抽纸24包", bill.shopItem)
        assertEquals("家用 | 促销囤货", bill.note)
        assertEquals("京东,刚需,大促", bill.tags)
        assertEquals("JD99887766", bill.externalOrderNo)
        assertEquals("autoaccounting", bill.protocolSource)

        assertNotNull(
            ExternalBillProtocolParser.fromUriString("autoaccounting://addbill?money=12", nowMillis = fixedNow)
        )
        assertNotNull(
            ExternalBillProtocolParser.fromUriString("autoaccounting://record?money=12", nowMillis = fixedNow)
        )
        assertNull(
            ExternalBillProtocolParser.fromUriString("autoaccounting://unknown?money=12", nowMillis = fixedNow)
        )
    }

    @Test
    fun parseQianjiPublicApiAndFallbackSchemes_supportsRepaymentTransferAndDateTimeFormats() {
        val repayment = ExternalBillProtocolParser.fromUriString(
            "qianji://publicapi/addbill?type=3&money=3200.50&accountname=%E6%8B%9B%E8%A1%8C%E5%82%A8%E8%93%84%E5%8D%A1&accountname2=%E6%8B%9B%E8%A1%8C%E4%BF%A1%E7%94%A8%E5%8D%A1&catename=%E4%BF%A1%E7%94%A8%E5%8D%A1%E8%BF%98%E6%AC%BE&remark=%E6%9C%AC%E6%9C%88%E8%B4%A6%E5%8D%95&time=2026-12-03%2014%3A30%3A05&fee=2.50",
            nowMillis = fixedNow,
            zoneId = shanghaiZone
        )
        assertNotNull(repayment)
        requireNotNull(repayment)
        assertEquals(32_005_000L, repayment.origAmountMicros)
        assertEquals(TransactionType.TRANSFER, repayment.type)
        assertEquals("招行储蓄卡", repayment.accountNameOrHint)
        assertEquals("招行信用卡", repayment.toAccountName)
        assertEquals("信用卡还款", repayment.categoryName)
        assertEquals("", repayment.merchant)
        assertEquals("本月账单", repayment.note)
        assertEquals(25_000L, repayment.feeMicros)
        assertEquals("qianji", repayment.protocolSource)

        val expectedMillis = LocalDateTime.of(2026, 12, 3, 14, 30, 5)
            .atZone(shanghaiZone)
            .toInstant()
            .toEpochMilli()
        assertEquals(expectedMillis, repayment.timestamp)

        val fallbackHost = ExternalBillProtocolParser.fromUriString(
            "qianji://addbill?type=2&money=500&accountname=%E6%94%AF%E4%BB%98%E5%AE%9D&account2=%E4%BD%99%E9%A2%9D%E5%AE%9D&time=2026%2F12%2F03%2009%3A15%3A00",
            nowMillis = fixedNow,
            zoneId = shanghaiZone
        )
        assertNotNull(fallbackHost)
        requireNotNull(fallbackHost)
        assertEquals(TransactionType.TRANSFER, fallbackHost.type)
        assertEquals("支付宝", fallbackHost.accountNameOrHint)
        assertEquals("余额宝", fallbackHost.toAccountName)
        assertEquals("qianji", fallbackHost.protocolSource)

        assertNull(
            ExternalBillProtocolParser.fromUriString("qianji://otherapi/addbill?money=10", nowMillis = fixedNow)
        )
    }

    @Test
    fun parseRefundAndNegativeAmounts_convertsRefundToPositiveIncomeAndRejectsNegativeExpense() {
        val negativeRefund = ExternalBillProtocolParser.fromUriString(
            "qianji://publicapi/addbill?type=5&money=-45.60&remark=%E6%B7%98%E5%AE%9D%E9%80%80%E6%AC%BE",
            nowMillis = fixedNow
        )
        assertNotNull(negativeRefund)
        requireNotNull(negativeRefund)
        assertEquals(TransactionType.INCOME, negativeRefund.type)
        assertEquals(456_000L, negativeRefund.origAmountMicros)

        val keywordRefund = ExternalBillProtocolParser.fromMap(
            mapOf("type" to "REFUND", "money" to "-19.9", "shop" to "拼多多")
        )
        assertNotNull(keywordRefund)
        requireNotNull(keywordRefund)
        assertEquals(TransactionType.INCOME, keywordRefund.type)
        assertEquals(199_000L, keywordRefund.origAmountMicros)
        assertEquals("拼多多", keywordRefund.merchant)

        val cnRefund = ExternalBillProtocolParser.fromMap(
            mapOf("type" to "退款", "amount" to "12.34")
        )
        assertNotNull(cnRefund)
        requireNotNull(cnRefund)
        assertEquals(TransactionType.INCOME, cnRefund.type)
        assertEquals(123_400L, cnRefund.origAmountMicros)

        assertNull(ExternalBillProtocolParser.fromMap(mapOf("type" to "0", "money" to "-10.00")))
        assertNull(ExternalBillProtocolParser.fromMap(mapOf("money" to "-5.00")))
        assertNull(ExternalBillProtocolParser.fromMap(mapOf("money" to "0")))
    }

    @Test
    fun parseBroadcastMap_handlesListArrayTagsNoMerchantDuplicationAndNoteMerging() {
        val longRemark = "在公司楼下便利店买了两瓶矿泉水、一份三明治和一包纸巾，同时给交通卡充值"
        val parsed = ExternalBillProtocolParser.fromMap(
            mapOf(
                "money" to 38.5,
                "type" to "支出",
                "cateName" to "超市便利",
                "account" to "微信零钱",
                "remark" to longRemark,
                "goods" to "矿泉水+三明治",
                "tags" to listOf("#便利店", "刚需，通勤", "刚需"),
                "orderId" to "WX202612030001"
            ),
            nowMillis = fixedNow,
            zoneId = shanghaiZone
        )
        assertNotNull(parsed)
        requireNotNull(parsed)
        assertEquals("broadcast", parsed.protocolSource)
        assertEquals(385_000L, parsed.origAmountMicros)
        assertEquals("超市便利", parsed.categoryName)
        assertEquals("", parsed.merchant)
        assertEquals("矿泉水+三明治", parsed.shopItem)
        assertEquals(longRemark, parsed.note)
        assertEquals("便利店,刚需,通勤", parsed.tags)
        assertEquals("WX202612030001", parsed.externalOrderNo)

        val arrayTags = ExternalBillProtocolParser.fromMap(
            mapOf(
                "amount" to "10",
                "tags" to arrayOf("#京东", " 大促 ", "京东;分期")
            ),
            nowMillis = fixedNow
        )
        assertNotNull(arrayTags)
        assertEquals("京东,大促,分期", arrayTags!!.tags)

        val repeatedTagParams = ExternalBillProtocolParser.fromUriString(
            "yubrae://addbill?money=20&tag=%23%E6%B7%98%E5%AE%9D&tag=%E5%88%9A%E9%9C%80&tags=%E5%A4%A7%E4%BF%83%20%E5%88%9A%E9%9C%80",
            nowMillis = fixedNow
        )
        assertNotNull(repeatedTagParams)
        assertEquals("大促,刚需,淘宝", repeatedTagParams!!.tags)
    }

    @Test
    fun normalizeCurrency_mapsCommonAliasesAndRejectsGarbageCodes() {
        val cnyInputs = listOf("CNY", "cny", "RMB", "rmb", "人民币", "元", "¥", "￥")
        for (raw in cnyInputs) {
            assertEquals("Expected CNY for $raw", "CNY", ExternalBillProtocolParser.normalizeCurrency(raw))
        }

        assertEquals("USD", ExternalBillProtocolParser.normalizeCurrency("$"))
        assertEquals("USD", ExternalBillProtocolParser.normalizeCurrency("US$"))
        assertEquals("USD", ExternalBillProtocolParser.normalizeCurrency("美元"))
        assertEquals("USD", ExternalBillProtocolParser.normalizeCurrency("usd"))
        assertEquals("HKD", ExternalBillProtocolParser.normalizeCurrency("HK$"))
        assertEquals("HKD", ExternalBillProtocolParser.normalizeCurrency("港币"))
        assertEquals("HKD", ExternalBillProtocolParser.normalizeCurrency("港元"))
        assertEquals("EUR", ExternalBillProtocolParser.normalizeCurrency("€"))
        assertEquals("EUR", ExternalBillProtocolParser.normalizeCurrency("欧元"))
        assertEquals("GBP", ExternalBillProtocolParser.normalizeCurrency("£"))
        assertEquals("GBP", ExternalBillProtocolParser.normalizeCurrency("英镑"))
        assertEquals("JPY", ExternalBillProtocolParser.normalizeCurrency("日元"))
        assertEquals("JPY", ExternalBillProtocolParser.normalizeCurrency("JP¥"))
        assertEquals("SGD", ExternalBillProtocolParser.normalizeCurrency("新元"))
        assertEquals("SGD", ExternalBillProtocolParser.normalizeCurrency("S$"))
        assertEquals("AUD", ExternalBillProtocolParser.normalizeCurrency("澳元"))
        assertEquals("AUD", ExternalBillProtocolParser.normalizeCurrency("A$"))
        assertEquals("CAD", ExternalBillProtocolParser.normalizeCurrency("加元"))
        assertEquals("CAD", ExternalBillProtocolParser.normalizeCurrency("C$"))
        assertEquals("KRW", ExternalBillProtocolParser.normalizeCurrency("韩元"))
        assertEquals("KRW", ExternalBillProtocolParser.normalizeCurrency("₩"))
        assertEquals("TWD", ExternalBillProtocolParser.normalizeCurrency("台币"))
        assertEquals("TWD", ExternalBillProtocolParser.normalizeCurrency("NT$"))
        assertEquals("CHF", ExternalBillProtocolParser.normalizeCurrency("瑞郎"))
        assertEquals("THB", ExternalBillProtocolParser.normalizeCurrency("thb"))

        val invalidInputs = listOf("", "   ", "ABC", "XYZ", "火星币", "美元人民币", "123", "XXX", "XTS")
        for (raw in invalidInputs) {
            assertNull("Expected null for invalid currency '$raw'", ExternalBillProtocolParser.normalizeCurrency(raw))
        }

        val withGarbageCurrency = ExternalBillProtocolParser.fromUriString(
            "yubrae://addbill?money=99&currency=%E7%81%AB%E6%98%9F%E5%B8%81",
            nowMillis = fixedNow
        )
        assertNotNull(withGarbageCurrency)
        assertNull(withGarbageCurrency!!.currency)
    }

    @Test
    fun parseTimestamp_supportsEpochSecondsMillisAndAllStandardDateTimeStrings() {
        assertEquals(1_764_720_000_000L, ExternalBillProtocolParser.parseTimestamp("1764720000", fixedNow, shanghaiZone))
        assertEquals(1_764_720_000_123L, ExternalBillProtocolParser.parseTimestamp("1764720000123", fixedNow, shanghaiZone))

        val expectedFull = LocalDateTime.of(2026, 12, 3, 14, 30, 5)
            .atZone(shanghaiZone).toInstant().toEpochMilli()
        assertEquals(expectedFull, ExternalBillProtocolParser.parseTimestamp("2026-12-03 14:30:05", fixedNow, shanghaiZone))
        assertEquals(expectedFull, ExternalBillProtocolParser.parseTimestamp("2026/12/03 14:30:05", fixedNow, shanghaiZone))
        assertEquals(expectedFull, ExternalBillProtocolParser.parseTimestamp("2026-12-03T14:30:05", fixedNow, shanghaiZone))

        val expectedMinute = LocalDateTime.of(2026, 12, 3, 14, 30, 0)
            .atZone(shanghaiZone).toInstant().toEpochMilli()
        assertEquals(expectedMinute, ExternalBillProtocolParser.parseTimestamp("2026-12-03 14:30", fixedNow, shanghaiZone))

        val expectedUtcOffset = LocalDateTime.of(2026, 12, 3, 6, 30, 5)
            .toInstant(ZoneOffset.UTC).toEpochMilli()
        assertEquals(expectedUtcOffset, ExternalBillProtocolParser.parseTimestamp("2026-12-03T14:30:05+08:00", fixedNow, shanghaiZone))

        assertEquals(fixedNow, ExternalBillProtocolParser.parseTimestamp("not-a-date", fixedNow, shanghaiZone))
    }

    @Test
    fun securityHelpers_detectBrowserLaunchAndForceConfirmationPrompt() {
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
                referrer = "https://evil.example/pay",
                browserAppId = null
            )
        )
        assertTrue(
            ExternalBillProtocolParser.isBrowserOrExternalWebLaunch(
                hasBrowsableCategory = false,
                referrer = "android-app://com.android.chrome",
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
        assertFalse(
            ExternalBillProtocolParser.isBrowserOrExternalWebLaunch(
                hasBrowsableCategory = false,
                referrer = "android-app://net.dinglisch.android.taskerm",
                browserAppId = null
            )
        )

        val silentParams = ExternalBillProtocolParser.fromUriString(
            "yubrae://addbill?money=999&showPrompt=false",
            nowMillis = fixedNow
        )!!
        assertFalse(silentParams.showFloatingPrompt)
        assertTrue(ExternalBillProtocolParser.shouldRequireConfirmationPrompt(silentParams, isFromBrowser = true))
        assertFalse(ExternalBillProtocolParser.shouldRequireConfirmationPrompt(silentParams, isFromBrowser = false))
    }
}
