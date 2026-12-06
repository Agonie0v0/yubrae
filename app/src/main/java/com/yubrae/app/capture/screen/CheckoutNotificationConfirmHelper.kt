package com.yubrae.app.capture.screen

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.util.Locale

/**
 * 结账激活期（Stage 1 收银台 / Stage 0 同包名有效金额）的电商/外卖实时履约通知确认辅助工具（纯 JVM，无 android.* 依赖）。
 * - 支持常规通知（title + content）与小米澎湃超级岛 `miui.focus.param` JSON 文本提取；
 * - 严格前置禁止词拦截，杜绝待付款/取消/退款/优惠券/推广误触记账。
 */
object CheckoutNotificationConfirmHelper {

    val STAGE1_FULFILLMENT_PACKAGES = setOf(
        "com.taobao.taobao",
        "com.tmall.wireless",
        "com.sankuai.meituan",
        "com.sankuai.meituan.takeoutnew",
        "me.ele",
        "com.xunmeng.pinduoduo",
        "com.jingdong.app.mall",
        "com.ss.android.ugc.aweme",
        "com.ss.android.ugc.aweme.lite"
    )

    private val INDEPENDENT_WALLET_PACKAGES = setOf(
        "com.eg.android.alipaygphone",
        "com.tencent.mm",
        "com.unionpay"
    )

    private val STRICT_TAKEOUT_PACKAGES = setOf(
        "com.sankuai.meituan.takeoutnew",
        "me.ele"
    )

    private val TAKEOUT_KEYWORDS = listOf(
        "外卖",
        "淘宝闪购",
        "美团外卖",
        "饿了么",
        "京东秒送",
        "京东外卖",
        "餐盒",
        "打包费",
        "骑手",
        "骑士",
        "备餐",
        "出餐",
        "取餐",
        "商家已接单",
        "等待商家接单",
        "待商家接单"
    )

    private val FORBIDDEN_WORDS = listOf(
        "待付款",
        "未支付",
        "支付失败",
        "付款失败",
        "已取消",
        "取消订单",
        "退款",
        "退回",
        "优惠券",
        "领券",
        "立减",
        "满减",
        "广告",
        "活动",
        "红包来了",
        "降价",
        "秒杀",
        "购物车",
        "还差",
        "拼单未成",
        "如何",
        "怎么",
        "?",
        "？"
    )

    private val FULFILLMENT_PHRASES = listOf(
        "等待商家接单",
        "待商家接单",
        "商家已接单",
        "已接单",
        "备餐中",
        "正在备餐",
        "商品准备中",
        "商家备货中",
        "正在打包",
        "等待骑手接单",
        "待骑手接单",
        "等待骑士接单",
        "待骑士接单",
        "骑手已接单",
        "骑士已接单",
        "骑手正在赶往",
        "骑手正赶往",
        "骑士正赶往",
        "骑士正在赶往",
        "骑手已取货",
        "骑士已取餐",
        "骑手取餐中",
        "骑士取餐中",
        "骑手配送中",
        "骑士配送中",
        "正在配送",
        "配送中",
        "派送中",
        "商家已出餐",
        "正在出餐"
    )

    private val PAY_SUCCESS_WORDS = listOf(
        "支付成功",
        "付款成功",
        "下单成功"
    )

    private val EXTRA_PAID_WORDS = listOf(
        "已支付",
        "买家已付款"
    )

    private val ALL_CONFIRM_PHRASES = FULFILLMENT_PHRASES + PAY_SUCCESS_WORDS + EXTRA_PAID_WORDS

    private val ETA_DELIVERY_REGEX = Regex("预计.{0,12}送达")
    private val TIME_DELIVERY_REGEX = Regex("\\d{1,2}:\\d{2}\\s*送达")
    private val PURE_NUMBER_REGEX = Regex("^[+-]?\\d+(?:[.,]\\d+)?$")
    private val LOWERCASE_ASCII_TOKEN_REGEX = Regex("^[a-z][a-z0-9_-]{0,31}$")
    private val URI_SCHEME_REGEX = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*://")
    private val FILE_NAME_REGEX = Regex(
        "^[A-Za-z0-9_./-]+\\.(?:png|jpg|jpeg|webp|gif|svg|json|xml|pag|lottie|mp3|mp4)$",
        RegexOption.IGNORE_CASE
    )
    private val SNAKE_CASE_ID_REGEX = Regex("^[a-zA-Z0-9]+_[a-zA-Z0-9_]+$")
    private val PACKAGE_OR_RES_ID_REGEX = Regex("^[a-z][a-z0-9_]*(?:\\.[a-z0-9_]+){2,}$")
    private val STATUS_OR_ETA_NOISE_REGEX = Regex("(?:\\d{1,2}:\\d{2}|预计.{0,12}送达)")
    private val BRACKETED_ORDER_MERCHANT_REGEXES = listOf(
        Regex("您?【([^【】]{2,40})】的?订单"),
        Regex("您在【([^【】]{2,40})】")
    )

    private val IGNORED_FOCUS_JSON_KEYS = setOf(
        "scene",
        "business",
        "biz",
        "biztype",
        "template",
        "type",
        "protocol",
        "version",
        "mode",
        "style",
        "layout",
        "align",
        "gravity",
        "color",
        "bgcolor",
        "textcolor",
        "colortitle",
        "colorcontent",
        "icon",
        "pic",
        "image",
        "badge",
        "avatar",
        "logo",
        "action",
        "actionintent",
        "intent",
        "deeplink",
        "url",
        "uri",
        "link",
        "id",
        "tag",
        "channel",
        "status",
        "state",
        "code",
        "key",
        "package",
        "packagename",
        "anim",
        "animation",
        "lottie",
        "pag",
        "sound",
        "vibration",
        "priority",
        "level",
        "category",
        "islandproperty",
        "updatable",
        "enablefloat",
        "hideicon",
        "showsmallicon",
        "tickericon",
        "webfallback",
        "alipaylink",
        "wechatlink"
    )

    private val IGNORED_FOCUS_JSON_KEY_SUFFIXES = listOf(
        "color",
        "icon",
        "pic",
        "url",
        "uri",
        "link",
        "intent"
    )

    private val PRIORITY_FOCUS_JSON_KEYS = listOf(
        "title",
        "subtitle",
        "content",
        "ticker",
        "desc",
        "summary",
        "aodtitle",
        "shopname",
        "merchantname",
        "storename"
    )

    private val PRIORITY_FOCUS_JSON_KEY_SET = PRIORITY_FOCUS_JSON_KEYS.toSet()

    private val GENERIC_NOTIFICATION_PLATFORM_TITLES = setOf(
        "淘宝",
        "淘宝闪购",
        "天猫",
        "美团",
        "美团外卖",
        "饿了么",
        "京东",
        "京东商城",
        "京东秒送",
        "京东外卖",
        "京东到家",
        "京东小时达",
        "拼多多",
        "抖音",
        "抖音极速版",
        "支付宝",
        "微信",
        "外卖"
    )

    private val NOTIFICATION_MERCHANT_BOILERPLATE_CUES = listOf(
        "，",
        "。",
        "！",
        "!",
        "？",
        "?",
        "请",
        "您的",
        "骑手",
        "骑士",
        "配送",
        "订单",
        "送达",
        "接单",
        "取餐",
        "出餐",
        "备餐",
        "点击",
        "查看",
        "已支付",
        "付款成功",
        "支付成功",
        "下单成功"
    )

    private val FOCUS_URL_SCHEMES = listOf(
        "http://",
        "https://",
        "tbopen://",
        "alipays://",
        "weixin://"
    )

    fun isEligibleStage1FulfillmentPackage(
        notificationPackage: String,
        pending: PendingCheckoutContext
    ): Boolean {
        val notifPkgLower = notificationPackage.trim().lowercase(Locale.ROOT)
        if (notifPkgLower !in STAGE1_FULFILLMENT_PACKAGES) return false

        val pendingPkgLower = pending.sourcePackage.trim().lowercase(Locale.ROOT)
        if (pending.isCashierStage) {
            return pendingPkgLower == notifPkgLower || pendingPkgLower in INDEPENDENT_WALLET_PACKAGES
        }
        return pending.origAmountMicros > 0L && pendingPkgLower == notifPkgLower
    }

    fun extractHyperOsFocusTexts(rawFocusParam: String?): List<String> {
        val raw = rawFocusParam?.trim().orEmpty()
        if (raw.isEmpty()) return emptyList()

        val root = runCatching { Json.parseToJsonElement(raw) }.getOrNull() ?: return emptyList()
        val collected = LinkedHashSet<String>()
        collectHyperOsFocusElement(root, collected)
        return collected.toList()
    }

    private fun isIgnoredFocusJsonKey(key: String): Boolean {
        val lower = key.trim().lowercase(Locale.ROOT)
        if (lower.isEmpty()) return false
        if (lower in IGNORED_FOCUS_JSON_KEYS) return true
        return IGNORED_FOCUS_JSON_KEY_SUFFIXES.any { lower.endsWith(it) }
    }

    private fun collectHyperOsFocusElement(
        element: JsonElement,
        out: MutableSet<String>,
        parentKey: String = ""
    ) {
        if (parentKey.isNotEmpty() && isIgnoredFocusJsonKey(parentKey)) return
        when (element) {
            is JsonObject -> {
                val validEntries = element.entries.filter { !isIgnoredFocusJsonKey(it.key) }
                val priorityEntriesByKey = validEntries
                    .filter { it.key.trim().lowercase(Locale.ROOT) in PRIORITY_FOCUS_JSON_KEY_SET }
                    .groupBy { it.key.trim().lowercase(Locale.ROOT) }
                for (priorityKey in PRIORITY_FOCUS_JSON_KEYS) {
                    priorityEntriesByKey[priorityKey]?.forEach { (key, value) ->
                        collectHyperOsFocusElement(value, out, key)
                    }
                }
                for ((key, value) in validEntries) {
                    if (key.trim().lowercase(Locale.ROOT) !in PRIORITY_FOCUS_JSON_KEY_SET) {
                        collectHyperOsFocusElement(value, out, key)
                    }
                }
            }
            is JsonArray -> {
                for (item in element) {
                    collectHyperOsFocusElement(item, out, parentKey)
                }
            }
            is JsonPrimitive -> {
                if (!element.isString) return
                val text = element.content.trim()
                if (isValidFocusText(text)) {
                    out.add(text)
                }
            }
        }
    }

    private fun isValidFocusText(text: String): Boolean {
        if (text.isBlank() || text.length > 80) return false
        if (text.startsWith("#")) return false
        if (PURE_NUMBER_REGEX.matches(text)) return false
        if (LOWERCASE_ASCII_TOKEN_REGEX.matches(text)) return false

        val lower = text.lowercase(Locale.ROOT)
        if (lower == "true" || lower == "false" || lower == "null") return false
        if (FOCUS_URL_SCHEMES.any { lower.startsWith(it) } || URI_SCHEME_REGEX.containsMatchIn(lower)) {
            return false
        }
        if (lower.startsWith("res:") || lower.startsWith("miui.focus.") || FILE_NAME_REGEX.matches(text)) {
            return false
        }
        if (SNAKE_CASE_ID_REGEX.matches(text) || PACKAGE_OR_RES_ID_REGEX.matches(text)) {
            return false
        }
        return true
    }

    fun buildFulfillmentConfirmationSnapshot(
        pkg: String,
        title: String,
        content: String,
        focusTexts: List<String>,
        timestampMillis: Long
    ): ScreenSnapshot? {
        val lines = collectMergedLines(title, content, focusTexts)
        if (lines.isEmpty()) return null
        if (hasForbiddenLine(lines)) return null
        if (!hasConfirmationCue(lines)) return null

        return ScreenSnapshot(
            packageName = pkg,
            className = "NotificationFulfillment",
            texts = lines,
            capturedAtMillis = timestampMillis
        )
    }

    fun resolveNotificationCompletionSignal(
        snapshot: ScreenSnapshot,
        parser: ScreenBillParser
    ): CheckoutCompletionSignal? {
        val lines = snapshot.texts
            .asSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toList()
        if (lines.isEmpty() || hasForbiddenLine(lines)) return null

        val takeoutHint = isTakeoutNotification(snapshot.packageName, lines)
        val parserSignal = parser.detectCheckoutCompletionSignal(snapshot)
        if (parserSignal != null) {
            val bracketedMerchantHint = extractBracketedNotificationMerchantHint(lines)
            val cleanMerchantHint = when {
                bracketedMerchantHint.isNotEmpty() -> bracketedMerchantHint
                isInvalidNotificationMerchantHint(parserSignal.merchantHint) -> pickCleanNotificationMerchantHint(lines)
                else -> parserSignal.merchantHint.trim()
            }
            val cleanGoodsHint = if (isNotificationStatusOrEtaNoise(parserSignal.goodsHint)) {
                ""
            } else {
                parserSignal.goodsHint
            }
            return parserSignal.copy(
                merchantHint = cleanMerchantHint,
                goodsHint = cleanGoodsHint,
                isTakeout = parserSignal.isTakeout || takeoutHint
            )
        }

        if (!hasConfirmationCue(lines)) return null

        val hasPaySuccess = lines.any { line -> PAY_SUCCESS_WORDS.any { line.contains(it) } }
        val hasDeliveryOrFulfillment = lines.any { line ->
            FULFILLMENT_PHRASES.any { line.contains(it) } || ETA_DELIVERY_REGEX.containsMatchIn(line)
        }
        val pageKind = if (hasPaySuccess && !hasDeliveryOrFulfillment) {
            ScreenPageKind.PAY_SUCCESS
        } else {
            ScreenPageKind.ORDER_DETAIL
        }

        return CheckoutCompletionSignal(
            pageKind = pageKind,
            merchantHint = pickCleanNotificationMerchantHint(lines),
            isTakeout = takeoutHint,
            summaryText = lines.joinToString("\n"),
            isStrongPaidSignal = true
        )
    }

    fun buildCompactNotificationDiagSummary(
        pkg: String,
        isOngoing: Boolean,
        title: String,
        content: String,
        focusTexts: List<String>,
        extraKeys: Collection<String>
    ): String {
        val keysPart = extraKeys.asSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .sorted()
            .take(14)
            .joinToString(",")
        val focusPart = focusTexts.asSequence()
            .map { it.replace('\n', ' ').trim() }
            .filter { it.isNotEmpty() }
            .take(8)
            .joinToString(" | ")
        val cleanTitle = title.replace('\n', ' ').trim().take(80)
        val cleanContent = content.replace('\n', ' ').trim().take(180)
        return buildString {
            append("pkg=").append(pkg)
            append(" ongoing=").append(isOngoing)
            if (keysPart.isNotEmpty()) append(" keys=[").append(keysPart).append("]")
            if (cleanTitle.isNotEmpty()) append(" title=").append(cleanTitle)
            if (cleanContent.isNotEmpty()) append(" content=").append(cleanContent)
            if (focusPart.isNotEmpty()) append(" focus=[").append(focusPart).append("]")
        }.take(600)
    }

    private fun collectMergedLines(
        title: String,
        content: String,
        focusTexts: List<String>
    ): List<String> {
        val merged = LinkedHashSet<String>()
        title.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .forEach { merged.add(it) }
        content.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .forEach { merged.add(it) }
        for (item in focusTexts) {
            item.lineSequence()
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .forEach { merged.add(it) }
        }
        return merged.toList()
    }

    private fun hasForbiddenLine(lines: List<String>): Boolean =
        lines.any { line -> FORBIDDEN_WORDS.any { line.contains(it) } }

    private fun hasConfirmationCue(lines: List<String>): Boolean =
        lines.any { line ->
            ALL_CONFIRM_PHRASES.any { line.contains(it) } ||
                ETA_DELIVERY_REGEX.containsMatchIn(line)
        }

    private fun isTakeoutNotification(pkg: String, lines: List<String>): Boolean {
        if (pkg.trim().lowercase(Locale.ROOT) in STRICT_TAKEOUT_PACKAGES) return true
        return lines.any { line ->
            val lower = line.lowercase(Locale.ROOT)
            TAKEOUT_KEYWORDS.any { lower.contains(it) } ||
                ETA_DELIVERY_REGEX.containsMatchIn(line) ||
                TIME_DELIVERY_REGEX.containsMatchIn(line)
        }
    }

    private fun isNotificationStatusOrEtaNoise(text: String): Boolean {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return false
        return STATUS_OR_ETA_NOISE_REGEX.containsMatchIn(trimmed) ||
            ALL_CONFIRM_PHRASES.any { trimmed.contains(it) }
    }

    private fun isInvalidNotificationMerchantHint(text: String): Boolean {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return true
        if (isNotificationStatusOrEtaNoise(trimmed)) return true
        if (trimmed in GENERIC_NOTIFICATION_PLATFORM_TITLES) return true
        if (PURE_NUMBER_REGEX.matches(trimmed) || LOWERCASE_ASCII_TOKEN_REGEX.matches(trimmed)) return true
        return NOTIFICATION_MERCHANT_BOILERPLATE_CUES.any { trimmed.contains(it) }
    }

    private fun extractBracketedNotificationMerchantHint(lines: List<String>): String {
        for (regex in BRACKETED_ORDER_MERCHANT_REGEXES) {
            for (rawLine in lines) {
                val line = rawLine.trim()
                if (line.isEmpty()) continue
                for (match in regex.findAll(line)) {
                    val candidate = match.groupValues.getOrNull(1)?.trim().orEmpty()
                    if (candidate.length !in 2..40) continue
                    if (isInvalidNotificationMerchantHint(candidate)) continue
                    return candidate
                }
            }
        }
        return ""
    }

    private fun pickCleanNotificationMerchantHint(lines: List<String>): String {
        val bracketed = extractBracketedNotificationMerchantHint(lines)
        if (bracketed.isNotEmpty()) return bracketed
        for (rawLine in lines) {
            val line = rawLine.trim()
            if (line.length !in 2..40) continue
            if (isInvalidNotificationMerchantHint(line)) continue
            return line
        }
        return ""
    }
}
