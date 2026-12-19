package com.yubrae.app.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MoneyAmountTest {

    @Test
    fun parseAndFormatMicros_handlesStandardDecimalsAndSymbols() {
        assertEquals(1_255_000L, MoneyAmount.parseToMicros("125.50"))
        assertEquals(1_255_000L, MoneyAmount.parseToMicros("$125.5"))
        assertEquals(10_000_000L, MoneyAmount.parseToMicros("1,000"))
        assertNull(MoneyAmount.parseToMicros(""))
        assertNull(MoneyAmount.parseToMicros("abc"))
    }

    @Test
    fun convertAndComputeRate_preservesPrecisionWithoutFloatingPointDrift() {
        // 15.00 USD at rate 7.2450 CNY/USD = 108.675 -> 108.68 CNY (1086750 micros)
        val origUsdMicros = MoneyAmount.parseToMicros("15.00")!!
        val rateMicros = MoneyAmount.parseRateToMicros("7.2450")!!
        val convertedCnyMicros = MoneyAmount.convert(origUsdMicros, rateMicros)
        assertEquals(1_086_750L, convertedCnyMicros)
        assertEquals("¥\u2009108.68", MoneyAmount.format(convertedCnyMicros, "CNY"))

        // Reverse rate calculation when bank settles 109.20 CNY for 15.00 USD
        val actualCnyMicros = MoneyAmount.parseToMicros("109.20")!!
        val impliedRate = MoneyAmount.computeRate(origUsdMicros, actualCnyMicros)
        assertEquals(7_280_000L, impliedRate)
        assertEquals("7.28", MoneyAmount.formatRate(impliedRate))
    }

    @Test
    fun format_appliesUnifiedSignAndSymbolSpacingWhileKeepingFormatPlainPure() {
        assertEquals("-\u00A0¥\u200912.66", MoneyAmount.format(-126_600L, "CNY"))
        assertEquals("+\u00A0¥\u2009563.35", MoneyAmount.format(5_633_500L, "CNY", showSign = true))
        assertEquals("¥\u20095,167.65", MoneyAmount.format(51_676_500L, "CNY", showSign = false))
        assertEquals("¥\u20090.00", MoneyAmount.format(0L, "CNY", showSign = true))
        assertEquals("-\u00A0$\u200953.16 USD", MoneyAmount.format(-531_600L, "USD", showCurrencyCode = true))
        assertEquals("JP¥\u20091,200", MoneyAmount.format(12_000_000L, "JPY"))

        // formatPlain 严禁混入空白或货币符号，确保输入框与 CSV 导出稳定
        assertEquals("-12.66", MoneyAmount.formatPlain(-126_600L, minorDigits = 2, grouping = false))
        assertEquals("5,167.65", MoneyAmount.formatPlain(51_676_500L, minorDigits = 2, grouping = true))
    }

    @Test
    fun parseToMicros_roundTripsFormattedAmountsAndUnicodeSpaces() {
        assertEquals(-126_600L, MoneyAmount.parseToMicros("-\u00A0¥\u200912.66"))
        assertEquals(5_633_500L, MoneyAmount.parseToMicros("+\u00A0¥\u2009563.35"))
        assertEquals(-531_600L, MoneyAmount.parseToMicros("-\u00A0$\u200953.16"))
        assertEquals(51_676_500L, MoneyAmount.parseToMicros("¥\u20095,167.65"))
        assertEquals(-250_000L, MoneyAmount.parseToMicros("-\u00A0€\u200925.00"))
        assertEquals(-12_000_000L, MoneyAmount.parseToMicros("-\u00A0JP¥\u20091,200"))
        assertEquals(12_505_000L, MoneyAmount.parseToMicros("\u3000\u200B¥\u202F1,250.50\u200A\uFEFF"))
        assertEquals(-126_600L, MoneyAmount.parseToMicros(MoneyAmount.format(-126_600L, "CNY")))
        assertEquals(5_633_500L, MoneyAmount.parseToMicros(MoneyAmount.format(5_633_500L, "CNY", showSign = true)))
        assertEquals(-531_600L, MoneyAmount.parseToMicros(MoneyAmount.format(-531_600L, "USD")))
        assertNull(MoneyAmount.parseToMicros("\u00A0\u2009\u202F\u200A\u3000\u200B\uFEFF"))
    }

    @Test
    fun detectCurrencyFromText_identifiesCnyUsdEurGbp() {
        assertEquals("USD", CurrencyCatalog.detectCurrencyFromText("You spent $12.99 at OpenAI"))
        assertEquals("EUR", CurrencyCatalog.detectCurrencyFromText("Payment of EUR 24.50 to Hetzner"))
        assertEquals("GBP", CurrencyCatalog.detectCurrencyFromText("Card charged £18.00 at Sainsbury"))
        assertEquals("CNY", CurrencyCatalog.detectCurrencyFromText("微信支付向星巴克付款32.00元"))
    }

    @Test
    fun currencyCatalog_coversGlobalCurrenciesNormalizesDetectsSafelyAndSupportsSearch() {
        // 原 12 币种顺序零回归，并扩展至 47 种常见国际币种
        assertEquals(47, CurrencyCatalog.all.size)
        assertEquals(
            listOf("CNY", "USD", "EUR", "GBP", "HKD", "JPY", "SGD", "AUD", "CAD", "CHF", "TWD", "KRW"),
            CurrencyCatalog.all.take(12).map { it.code }
        )
        assertTrue(CurrencyCatalog.all.all { it.fallbackRateToCnyMicros > 0L })
        assertTrue(
            CurrencyCatalog.KNOWN_CODES.containsAll(
                listOf(
                    "TRY", "THB", "MYR", "MOP", "NZD", "RUB", "INR", "VND", "IDR", "PHP",
                    "BRL", "MXN", "AED", "SAR", "PLN", "SEK", "NOK", "DKK", "ZAR", "ARS",
                    "NGN", "EGP", "UAH", "CZK", "HUF", "ILS", "CLP", "COP", "PEN", "PKR",
                    "KZT", "RON", "ISK", "QAR", "KWD"
                )
            )
        )
        val tryInfo = CurrencyCatalog.find("TRY")
        assertEquals("土耳其里拉", tryInfo.nameZh)
        assertEquals("₺", tryInfo.symbol)
        assertEquals("🇹🇷", tryInfo.flag)
        assertEquals(2, tryInfo.minorDigits)

        // normalizeCurrencyToken
        assertEquals("TRY", CurrencyCatalog.normalizeCurrencyToken("TRY"))
        assertEquals("TRY", CurrencyCatalog.normalizeCurrencyToken("try"))
        assertEquals("TRY", CurrencyCatalog.normalizeCurrencyToken("土耳其里拉"))
        assertEquals("TRY", CurrencyCatalog.normalizeCurrencyToken("新土耳其里拉"))
        assertEquals("TRY", CurrencyCatalog.normalizeCurrencyToken("里拉"))
        assertEquals("TRY", CurrencyCatalog.normalizeCurrencyToken("₺"))
        assertEquals("TRY", CurrencyCatalog.normalizeCurrencyToken("TL"))
        assertEquals("THB", CurrencyCatalog.normalizeCurrencyToken("泰铢"))
        assertEquals("THB", CurrencyCatalog.normalizeCurrencyToken("฿"))
        assertEquals("MYR", CurrencyCatalog.normalizeCurrencyToken("马来西亚林吉特"))
        assertEquals("MYR", CurrencyCatalog.normalizeCurrencyToken("RM"))
        assertEquals("IDR", CurrencyCatalog.normalizeCurrencyToken("印尼盾"))
        assertEquals("IDR", CurrencyCatalog.normalizeCurrencyToken("Rp"))
        assertEquals("PEN", CurrencyCatalog.normalizeCurrencyToken("S/"))
        assertEquals("HUF", CurrencyCatalog.normalizeCurrencyToken("Ft"))
        assertEquals("PLN", CurrencyCatalog.normalizeCurrencyToken("zł"))
        assertEquals("CZK", CurrencyCatalog.normalizeCurrencyToken("Kč"))
        assertEquals("MOP", CurrencyCatalog.normalizeCurrencyToken("MOP$"))

        // detectCurrencyFromText：真实外币样本
        assertEquals(
            "TRY",
            CurrencyCatalog.detectCurrencyFromText(
                "信用卡1277于12月19日21:59通过MASTER线路消费土耳其里拉75.00,记账金额以账单显示为准，详情 https://pf1.cn/A/DcU7Q【浦发银行】"
            )
        )
        assertEquals("TRY", CurrencyCatalog.detectCurrencyFromText("You spent TRY 75.00 at Istanbul"))
        assertEquals("TRY", CurrencyCatalog.detectCurrencyFromText("消费 75.00 TRY"))
        assertEquals("TRY", CurrencyCatalog.detectCurrencyFromText("花了 ₺75.00"))
        assertEquals("TRY", CurrencyCatalog.detectCurrencyFromText("土耳其消费 75 TL"))
        assertEquals("MYR", CurrencyCatalog.detectCurrencyFromText("马来西亚吃饭 RM 35.50"))
        assertEquals("IDR", CurrencyCatalog.detectCurrencyFromText("印尼买水 Rp 15,000"))
        assertEquals("PEN", CurrencyCatalog.detectCurrencyFromText("秘鲁买票 S/ 45.00"))
        assertEquals("HUF", CurrencyCatalog.detectCurrencyFromText("布达佩斯晚餐 2500 Ft"))
        assertEquals("SGD", CurrencyCatalog.detectCurrencyFromText("新加坡买水 S$3.50"))
        assertEquals("MOP", CurrencyCatalog.detectCurrencyFromText("澳门买蛋挞 MOP$28"))

        // detectCurrencyFromText：防短词/英文单词/URL 短链误判
        assertEquals("CNY", CurrencyCatalog.detectCurrencyFromText("Please try again later"))
        assertEquals("CNY", CurrencyCatalog.detectCurrencyFromText("try"))
        assertEquals("CNY", CurrencyCatalog.detectCurrencyFromText("Apple Pen 899元"))
        assertEquals("CNY", CurrencyCatalog.detectCurrencyFromText("PHP课程 99元"))
        assertEquals("CNY", CurrencyCatalog.detectCurrencyFromText("cop car 50元"))
        assertEquals("CNY", CurrencyCatalog.detectCurrencyFromText("Ron 咖啡 20元"))
        assertEquals("CNY", CurrencyCatalog.detectCurrencyFromText("rub 10元"))
        assertEquals("CNY", CurrencyCatalog.detectCurrencyFromText("mop 30元"))
        assertEquals("CNY", CurrencyCatalog.detectCurrencyFromText("rm -rf /tmp"))
        assertEquals("CNY", CurrencyCatalog.detectCurrencyFromText("gift 100元"))
        assertEquals("CNY", CurrencyCatalog.detectCurrencyFromText("详情 https://pf1.cn/A/TRY7Q 消费50元"))
        assertEquals("CNY", CurrencyCatalog.detectCurrencyFromText("详情 https://example.com/S/123 消费50元"))

        // search：空查询按置顶排序返回全量，按代码/中文名/别名/符号过滤
        val idle = CurrencyCatalog.search("")
        assertEquals(47, idle.size)
        assertEquals(listOf("CNY", "USD", "EUR", "GBP"), idle.take(4).map { it.code })
        assertTrue(CurrencyCatalog.search("TRY").any { it.code == "TRY" })
        assertTrue(CurrencyCatalog.search("土耳其").any { it.code == "TRY" })
        assertTrue(CurrencyCatalog.search("里拉").any { it.code == "TRY" })
        assertTrue(CurrencyCatalog.search("₺").any { it.code == "TRY" })
        assertTrue(CurrencyCatalog.search("林吉特").any { it.code == "MYR" })
        assertTrue(CurrencyCatalog.search("纽币").any { it.code == "NZD" })
        assertTrue(CurrencyCatalog.search("不存在的币种XYZ").isEmpty())
    }
}
