package com.yubrae.app.capture

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import com.yubrae.app.core.model.CurrencyCatalog
import com.yubrae.app.core.model.MoneyAmount
import com.yubrae.app.data.db.TransactionType
import java.net.URLDecoder
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Currency
import java.util.Locale
import kotlin.math.abs

internal data class ExternalBillParams(
    val origAmountMicros: Long,
    val type: String,
    val categoryName: String?,
    val accountNameOrHint: String?,
    val merchant: String,
    val note: String,
    val timestamp: Long,
    val currency: String?,
    val showFloatingPrompt: Boolean,
    val tags: String = "",
    val shopItem: String = "",
    val toAccountName: String? = null,
    val externalOrderNo: String = "",
    val feeMicros: Long = 0L,
    val discountMicros: Long = 0L,
    val protocolSource: String = "yubrae"
)

/**
 * 统一解析外部自动记账广播 Intent 与 URI Scheme 参数：
 * - `yubrae://addbill|record?...`（原生）
 * - `kairoledger://addbill|record?...`（历史兼容）
 * - `autoaccounting://addbill|record|bill?...`（AutoAccounting / LSPosed 生态兼容）
 * - `qianji://publicapi/addbill?...` 及 `qianji://addbill?...`（钱迹生态兼容）
 * - 广播 `com.yubrae.app.ACTION_ADD_RECORD`（Tasker / MacroDroid / 自定义脚本）
 */
internal object ExternalBillProtocolParser {

    const val PROTOCOL_YUBRAE = "yubrae"
    const val PROTOCOL_KAIROLEDGER = "kairoledger"
    const val PROTOCOL_AUTOACCOUNTING = "autoaccounting"
    const val PROTOCOL_QIANJI = "qianji"
    const val PROTOCOL_BROADCAST = "broadcast"
    const val EXTRA_BROWSER_APPLICATION_ID = "com.android.browser.application_id"

    private const val MAX_MERCHANT_LENGTH = 40
    private const val MAX_SHOP_ITEM_LENGTH = 120
    private const val MAX_NOTE_LENGTH = 200
    private const val MAX_ORDER_NO_LENGTH = 64

    private val SUPPORTED_SCHEMES = setOf(
        PROTOCOL_YUBRAE,
        PROTOCOL_KAIROLEDGER,
        PROTOCOL_AUTOACCOUNTING,
        PROTOCOL_QIANJI
    )

    private val COMPAT_EXTERNAL_SCHEMES = setOf(
        PROTOCOL_AUTOACCOUNTING,
        PROTOCOL_QIANJI
    )

    private val TAG_SPLIT_REGEX = Regex("[,，;；|#\\s]+")
    private val WHITESPACE_COLLAPSE_REGEX = Regex("[\\r\\n\\t]+")
    private val ISO_CURRENCY_CODE_REGEX = Regex("^[A-Z]{3}$")

    private val EXCLUDED_PSEUDO_ISO_CODES = setOf("XXX", "XTS", "XAU", "XAG", "XPT", "XPD", "XDR")

    private val CATALOG_CURRENCY_CODES: Set<String> =
        CurrencyCatalog.all.mapTo(HashSet()) { it.code.uppercase(Locale.ROOT) }

    private val VALID_ISO_CURRENCY_CODES: Set<String> by lazy {
        val codes = HashSet<String>(CATALOG_CURRENCY_CODES)
        runCatching {
            for (cur in Currency.getAvailableCurrencies()) {
                val code = cur.currencyCode?.trim()?.uppercase(Locale.ROOT).orEmpty()
                if (ISO_CURRENCY_CODE_REGEX.matches(code) && code !in EXCLUDED_PSEUDO_ISO_CODES) {
                    codes.add(code)
                }
            }
        }
        codes
    }

    private val CURRENCY_ALIASES: Map<String, String> = mapOf(
        "CNY" to "CNY",
        "RMB" to "CNY",
        "CNH" to "CNY",
        "CN¥" to "CNY",
        "人民币" to "CNY",
        "元" to "CNY",
        "圆" to "CNY",
        "¥" to "CNY",
        "￥" to "CNY",
        "USD" to "USD",
        "US$" to "USD",
        "$" to "USD",
        "美元" to "USD",
        "美金" to "USD",
        "美刀" to "USD",
        "HKD" to "HKD",
        "HK$" to "HKD",
        "港币" to "HKD",
        "港元" to "HKD",
        "EUR" to "EUR",
        "€" to "EUR",
        "欧元" to "EUR",
        "GBP" to "GBP",
        "£" to "GBP",
        "英镑" to "GBP",
        "镑" to "GBP",
        "JPY" to "JPY",
        "JP¥" to "JPY",
        "日元" to "JPY",
        "日币" to "JPY",
        "円" to "JPY",
        "SGD" to "SGD",
        "S$" to "SGD",
        "SG$" to "SGD",
        "新元" to "SGD",
        "新加坡元" to "SGD",
        "坡币" to "SGD",
        "AUD" to "AUD",
        "A$" to "AUD",
        "AU$" to "AUD",
        "澳元" to "AUD",
        "澳币" to "AUD",
        "澳大利亚元" to "AUD",
        "CAD" to "CAD",
        "C$" to "CAD",
        "CA$" to "CAD",
        "加元" to "CAD",
        "加币" to "CAD",
        "加拿大元" to "CAD",
        "CHF" to "CHF",
        "瑞郎" to "CHF",
        "瑞士法郎" to "CHF",
        "TWD" to "TWD",
        "NT$" to "TWD",
        "台币" to "TWD",
        "新台币" to "TWD",
        "KRW" to "KRW",
        "₩" to "KRW",
        "韩元" to "KRW",
        "韩币" to "KRW"
    )

    private val LOCAL_DATE_TIME_FORMATTERS: List<DateTimeFormatter> = listOf(
        DateTimeFormatter.ofPattern("yyyy-M-d H:mm:ss", Locale.US),
        DateTimeFormatter.ofPattern("yyyy-M-d H:mm", Locale.US),
        DateTimeFormatter.ofPattern("yyyy/M/d H:mm:ss", Locale.US),
        DateTimeFormatter.ofPattern("yyyy/M/d H:mm", Locale.US),
        DateTimeFormatter.ofPattern("yyyy-M-d'T'H:mm:ss", Locale.US),
        DateTimeFormatter.ofPattern("yyyy-M-d'T'H:mm:ss.SSS", Locale.US),
        DateTimeFormatter.ofPattern("yyyy-M-d'T'H:mm", Locale.US)
    )

    private val LOCAL_DATE_FORMATTERS: List<DateTimeFormatter> = listOf(
        DateTimeFormatter.ofPattern("yyyy-M-d", Locale.US),
        DateTimeFormatter.ofPattern("yyyy/M/d", Locale.US)
    )

    fun fromIntent(intent: Intent): ExternalBillParams? {
        val extras = intent.extras ?: Bundle.EMPTY
        val getter: (String) -> String? = { key -> readExtraAsString(extras, key) }
        val multiGetter: (String) -> List<String> = { key -> listOfNotNull(readExtraAsString(extras, key)) }
        return parse(
            getParam = getter,
            getMultiParam = multiGetter,
            protocolSource = PROTOCOL_BROADCAST
        )
    }

    fun fromUri(uri: Uri): ExternalBillParams? {
        val scheme = uri.scheme?.trim()?.lowercase(Locale.ROOT).orEmpty()
        val host = uri.host?.trim()?.lowercase(Locale.ROOT).orEmpty()
        val path = uri.path.orEmpty().trim()
        if (!isSupportedUriRoute(scheme, host, path)) return null

        val getter: (String) -> String? = { key -> uri.getQueryParameter(key) }
        val multiGetter: (String) -> List<String> = { key ->
            runCatching { uri.getQueryParameters(key) }.getOrNull().orEmpty()
        }
        return parse(
            getParam = getter,
            getMultiParam = multiGetter,
            protocolSource = resolveProtocolSource(scheme)
        )
    }

    /**
     * 纯 JVM 可测 URI 解析入口（与 Android `Uri` 行为一致）。
     */
    internal fun fromUriString(
        rawUri: String,
        nowMillis: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): ExternalBillParams? {
        val trimmed = rawUri.trim()
        val schemeSep = trimmed.indexOf("://")
        if (schemeSep <= 0) return null
        val scheme = trimmed.substring(0, schemeSep).trim().lowercase(Locale.ROOT)
        val afterScheme = trimmed.substring(schemeSep + 3)
        val queryIdx = afterScheme.indexOf('?')
        val authorityAndPath = if (queryIdx >= 0) afterScheme.substring(0, queryIdx) else afterScheme
        val rawQuery = if (queryIdx >= 0) afterScheme.substring(queryIdx + 1) else ""

        val slashIdx = authorityAndPath.indexOf('/')
        val host = (if (slashIdx >= 0) authorityAndPath.substring(0, slashIdx) else authorityAndPath)
            .trim()
            .lowercase(Locale.ROOT)
        val path = if (slashIdx >= 0) authorityAndPath.substring(slashIdx).trim() else ""
        if (!isSupportedUriRoute(scheme, host, path)) return null

        val queryMultiMap = parseQueryMultiMap(rawQuery)
        return parse(
            getParam = { key -> queryMultiMap[key]?.firstOrNull { it.isNotBlank() } },
            getMultiParam = { key -> queryMultiMap[key].orEmpty() },
            protocolSource = resolveProtocolSource(scheme),
            nowMillis = nowMillis,
            zoneId = zoneId
        )
    }

    /**
     * 纯 JVM 可测键值映射入口（模拟 Broadcast Intent extras）。
     */
    internal fun fromMap(
        params: Map<String, Any?>,
        protocolSource: String = PROTOCOL_BROADCAST,
        nowMillis: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): ExternalBillParams? {
        val normalized = LinkedHashMap<String, String>(params.size)
        for ((k, v) in params) {
            val formatted = formatExtraValue(v)
            if (formatted != null) {
                normalized[k] = formatted
            }
        }
        return parse(
            getParam = { key -> normalized[key] },
            getMultiParam = { key -> listOfNotNull(normalized[key]) },
            protocolSource = protocolSource,
            nowMillis = nowMillis,
            zoneId = zoneId
        )
    }

    fun isSupportedUriRoute(scheme: String?, host: String?, path: String?): Boolean {
        val normScheme = scheme?.trim()?.lowercase(Locale.ROOT).orEmpty()
        val normHost = host?.trim()?.lowercase(Locale.ROOT).orEmpty()
        val normPath = path?.trim()?.lowercase(Locale.ROOT)?.trimEnd('/').orEmpty()
        return when (normScheme) {
            PROTOCOL_YUBRAE, PROTOCOL_KAIROLEDGER ->
                normHost == "addbill" || normHost == "record"
            PROTOCOL_AUTOACCOUNTING ->
                normHost == "addbill" || normHost == "record" || normHost == "bill"
            PROTOCOL_QIANJI ->
                (normHost == "publicapi" && (normPath == "/addbill" || normPath.startsWith("/addbill/"))) ||
                    normHost == "addbill"
            else -> false
        }
    }

    fun resolveProtocolSource(scheme: String?): String {
        val norm = scheme?.trim()?.lowercase(Locale.ROOT).orEmpty()
        return when {
            norm in SUPPORTED_SCHEMES -> norm
            norm.isNotEmpty() -> norm
            else -> PROTOCOL_YUBRAE
        }
    }

    fun isCompatExternalProtocol(protocolSource: String?): Boolean =
        protocolSource?.trim()?.lowercase(Locale.ROOT) in COMPAT_EXTERNAL_SCHEMES

    /**
     * 供接线层识别是否由浏览器 / WebView / BROWSABLE 外部网页拉起，便于强制弹出确认窗防止静默篡改账本。
     */
    fun isFromBrowserIntent(intent: Intent?): Boolean {
        if (intent == null) return false
        val hasBrowsable = runCatching { intent.hasCategory(Intent.CATEGORY_BROWSABLE) }.getOrDefault(false)
        val browserAppId = runCatching { intent.getStringExtra(EXTRA_BROWSER_APPLICATION_ID) }.getOrNull()
        @Suppress("DEPRECATION")
        val referrer = runCatching {
            intent.getParcelableExtra<Uri>(Intent.EXTRA_REFERRER)?.toString()
                ?: intent.getStringExtra(Intent.EXTRA_REFERRER_NAME)
        }.getOrNull()
        return isBrowserOrExternalWebLaunch(
            hasBrowsableCategory = hasBrowsable,
            referrer = referrer,
            browserAppId = browserAppId
        )
    }

    internal fun isBrowserOrExternalWebLaunch(
        hasBrowsableCategory: Boolean,
        referrer: String?,
        browserAppId: String?
    ): Boolean {
        if (hasBrowsableCategory) return true
        if (!browserAppId.isNullOrBlank()) return true
        val ref = referrer?.trim()?.lowercase(Locale.ROOT).orEmpty()
        if (ref.startsWith("http://") || ref.startsWith("https://")) return true
        if (ref.startsWith("android-app://")) {
            val refPkg = ref.removePrefix("android-app://").substringBefore('/')
            if (refPkg.contains("browser") ||
                refPkg.contains("chrome") ||
                refPkg.contains("firefox") ||
                refPkg.contains("edge") ||
                refPkg.contains("quark") ||
                refPkg.contains("ucmobile") ||
                refPkg.contains("via")
            ) {
                return true
            }
        }
        return false
    }

    /**
     * 浏览器 / 网页拉起外部 Scheme 时，即使参数携带 `showPrompt=false`，也建议强制走悬浮/通知确认。
     */
    fun shouldRequireConfirmationPrompt(
        params: ExternalBillParams,
        isFromBrowser: Boolean
    ): Boolean = params.showFloatingPrompt || isFromBrowser

    internal fun normalizeCurrency(raw: String?): String? {
        val cleaned = raw?.trim().orEmpty()
        if (cleaned.isEmpty()) return null

        CURRENCY_ALIASES[cleaned]?.let { return CurrencyCatalog.find(it).code }
        val upper = cleaned.uppercase(Locale.ROOT)
        CURRENCY_ALIASES[upper]?.let { return CurrencyCatalog.find(it).code }

        if (upper in CATALOG_CURRENCY_CODES) {
            return CurrencyCatalog.find(upper).code
        }
        if (ISO_CURRENCY_CODE_REGEX.matches(upper) && upper in VALID_ISO_CURRENCY_CODES) {
            return CurrencyCatalog.find(upper).code
        }
        return null
    }

    internal fun normalizeTags(rawValues: List<String>): String {
        if (rawValues.isEmpty()) return ""
        val result = LinkedHashSet<String>()
        for (raw in rawValues) {
            if (raw.isBlank()) continue
            for (token in raw.split(TAG_SPLIT_REGEX)) {
                val cleaned = token.trim().trimStart('#').trim()
                if (cleaned.isNotEmpty()) {
                    result.add(cleaned)
                }
            }
        }
        return result.joinToString(",")
    }

    private fun parse(
        getParam: (String) -> String?,
        getMultiParam: (String) -> List<String>,
        protocolSource: String,
        nowMillis: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): ExternalBillParams? {
        val moneyRaw = firstNonBlank(getParam, "money", "amount") ?: return null
        val rawAmountMicros = MoneyAmount.parseToMicros(moneyRaw) ?: return null
        if (rawAmountMicros == 0L || rawAmountMicros == Long.MIN_VALUE) return null

        val rawType = getParam("type")
        val isRefund = isRefundType(rawType)
        val amountMicros = when {
            rawAmountMicros > 0L -> rawAmountMicros
            isRefund -> abs(rawAmountMicros)
            else -> return null
        }

        val type = parseType(rawType)
        val category = firstNonBlank(getParam, "category", "catename", "cateName")
        val account = firstNonBlank(getParam, "account", "accountName", "accountname", "accountNameFrom")
        val toAccount = firstNonBlank(
            getParam,
            "toAccount",
            "toAccountName",
            "account2",
            "accountName2",
            "accountNameTo",
            "accountname2"
        )
        val merchant = firstNonBlank(getParam, "merchant", "shopName", "shop")
            ?.let(::cleanSingleLine)
            ?.take(MAX_MERCHANT_LENGTH)
            .orEmpty()
        val shopItem = firstNonBlank(getParam, "shopItem", "goods", "item")
            ?.let(::cleanSingleLine)
            ?.take(MAX_SHOP_ITEM_LENGTH)
            .orEmpty()
        val note = mergeRemarkAndNote(getParam("remark"), getParam("note"))
        val tags = normalizeTags(buildList {
            addAll(getMultiParam("tags"))
            addAll(getMultiParam("tag"))
        })
        val orderNo = firstNonBlank(getParam, "orderNo", "orderId", "tradeNo")
            ?.let(::cleanSingleLine)
            ?.take(MAX_ORDER_NO_LENGTH)
            .orEmpty()
        val feeMicros = firstNonBlank(getParam, "fee")
            ?.let { MoneyAmount.parseToMicros(it) }
            ?.takeIf { it > 0L }
            ?: 0L
        val discountMicros = firstNonBlank(getParam, "discount")
            ?.let { MoneyAmount.parseToMicros(it) }
            ?.takeIf { it > 0L }
            ?: 0L

        val time = parseTimestamp(
            raw = firstNonBlank(getParam, "time", "date"),
            nowMillis = nowMillis,
            zoneId = zoneId
        )
        val currency = normalizeCurrency(getParam("currency"))
        val showPrompt = getParam("showPrompt")?.trim()?.lowercase(Locale.ROOT)?.let {
            it != "false" && it != "0"
        } ?: true

        return ExternalBillParams(
            origAmountMicros = amountMicros,
            type = type,
            categoryName = category,
            accountNameOrHint = account,
            merchant = merchant,
            note = note,
            timestamp = time,
            currency = currency,
            showFloatingPrompt = showPrompt,
            tags = tags,
            shopItem = shopItem,
            toAccountName = toAccount,
            externalOrderNo = orderNo,
            feeMicros = feeMicros,
            discountMicros = discountMicros,
            protocolSource = protocolSource
        )
    }

    private fun isRefundType(raw: String?): Boolean {
        val normalized = raw?.trim()?.uppercase(Locale.ROOT).orEmpty()
        if (normalized.isEmpty()) return false
        return normalized == "5" ||
            normalized == "REFUND" ||
            normalized == "退款" ||
            normalized == "EXPENDREFUND" ||
            normalized == "EXPEND_REFUND" ||
            normalized == "INCOMEREFUND" ||
            normalized == "INCOME_REFUND" ||
            normalized.contains("REFUND") ||
            normalized.contains("退款")
    }

    private fun parseType(raw: String?): String {
        val normalized = raw?.trim()?.uppercase(Locale.ROOT).orEmpty()
        return when {
            normalized in setOf("1", "INCOME", "IN", "收入") || isRefundType(normalized) ->
                TransactionType.INCOME
            normalized in setOf(
                "2", "TRANSFER", "转账",
                "3", "REPAYMENT", "还款", "信用卡还款",
                "EXPENDREPAYMENT", "EXPEND_REPAYMENT"
            ) -> TransactionType.TRANSFER
            normalized in setOf("0", "EXPENSE", "EXPEND", "OUT", "支出", "") ->
                TransactionType.EXPENSE
            else -> TransactionType.EXPENSE
        }
    }

    internal fun parseTimestamp(
        raw: String?,
        nowMillis: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): Long {
        val cleaned = raw?.trim().orEmpty()
        if (cleaned.isEmpty()) return nowMillis

        val numeric = cleaned.toLongOrNull()
        if (numeric != null) {
            return when {
                numeric in 1L..9_999_999_999L -> numeric * 1000L
                numeric > 9_999_999_999L -> numeric
                else -> nowMillis
            }
        }

        // ISO-8601 带时区偏移或 Z（如 2026-12-03T10:30:00+08:00 / 2026-12-03T02:30:00Z）
        runCatching { OffsetDateTime.parse(cleaned).toInstant().toEpochMilli() }.getOrNull()?.let { return it }
        runCatching { Instant.parse(cleaned).toEpochMilli() }.getOrNull()?.let { return it }

        // 常见本地日期时间字符串（兼容钱迹 yyyy-MM-dd HH:mm:ss 等）
        for (formatter in LOCAL_DATE_TIME_FORMATTERS) {
            val parsed = runCatching {
                LocalDateTime.parse(cleaned, formatter).atZone(zoneId).toInstant().toEpochMilli()
            }.getOrNull()
            if (parsed != null) return parsed
        }
        for (formatter in LOCAL_DATE_FORMATTERS) {
            val parsed = runCatching {
                LocalDate.parse(cleaned, formatter).atStartOfDay(zoneId).toInstant().toEpochMilli()
            }.getOrNull()
            if (parsed != null) return parsed
        }

        return nowMillis
    }

    private fun mergeRemarkAndNote(remark: String?, note: String?): String {
        val cleanRemark = cleanSingleLine(remark)
        val cleanNote = cleanSingleLine(note)
        val merged = when {
            cleanRemark.isEmpty() -> cleanNote
            cleanNote.isEmpty() -> cleanRemark
            cleanRemark.equals(cleanNote, ignoreCase = true) -> cleanRemark
            cleanRemark.contains(cleanNote, ignoreCase = true) -> cleanRemark
            cleanNote.contains(cleanRemark, ignoreCase = true) -> cleanNote
            else -> "$cleanRemark | $cleanNote"
        }
        return if (merged.length <= MAX_NOTE_LENGTH) merged else merged.take(MAX_NOTE_LENGTH - 3) + "..."
    }

    private fun cleanSingleLine(raw: String?): String =
        raw?.replace(WHITESPACE_COLLAPSE_REGEX, " ")?.trim().orEmpty()

    private fun firstNonBlank(getParam: (String) -> String?, vararg keys: String): String? {
        for (key in keys) {
            val value = getParam(key)?.trim()
            if (!value.isNullOrEmpty()) return value
        }
        return null
    }

    private fun parseQueryMultiMap(rawQuery: String): Map<String, List<String>> {
        if (rawQuery.isBlank()) return emptyMap()
        val result = LinkedHashMap<String, MutableList<String>>()
        for (pair in rawQuery.split('&')) {
            if (pair.isEmpty()) continue
            val eqIdx = pair.indexOf('=')
            val rawKey = if (eqIdx >= 0) pair.substring(0, eqIdx) else pair
            val rawVal = if (eqIdx >= 0) pair.substring(eqIdx + 1) else ""
            val key = decodeQueryComponent(rawKey)
            if (key.isEmpty()) continue
            val value = decodeQueryComponent(rawVal)
            result.getOrPut(key) { mutableListOf() }.add(value)
        }
        return result
    }

    private fun decodeQueryComponent(raw: String): String {
        if (raw.isEmpty()) return ""
        return runCatching { URLDecoder.decode(raw, "UTF-8") }.getOrDefault(raw)
    }

    @Suppress("DEPRECATION")
    private fun readExtraAsString(extras: Bundle, key: String): String? {
        if (!extras.containsKey(key)) return null
        return formatExtraValue(extras.get(key))
    }

    private fun formatExtraValue(value: Any?): String? {
        if (value == null) return null
        val text = when (value) {
            is Array<*> -> value.mapNotNull { it?.toString()?.trim()?.takeIf(String::isNotEmpty) }
                .joinToString(",")
            is Iterable<*> -> value.mapNotNull { it?.toString()?.trim()?.takeIf(String::isNotEmpty) }
                .joinToString(",")
            else -> value.toString().trim()
        }
        return text.takeIf { it.isNotEmpty() }
    }
}
