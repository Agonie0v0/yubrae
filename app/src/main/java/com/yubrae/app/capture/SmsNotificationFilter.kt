package com.yubrae.app.capture

import java.util.Locale

/**
 * 系统短信通知栏金融动账兜底过滤器（纯 JVM 可测，不依赖 Android Framework）。
 * - 识别各主流 Android / ROM 系统短信应用包名；
 * - 拦截验证码、取件码、快递、营销退订、账单应还提醒、多条短信汇总及普通聊天；
 * - 仅当同时具备数字线索、动账动词与金融/银行/卡/货币线索时放行给自动记账引擎。
 */
object SmsNotificationFilter {

    val SMS_NOTIFICATION_PACKAGES = setOf(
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

    private val SUMMARY_LINE_REGEX = Regex(
        "^(?:(?:您有|共有?)?\\d+\\s*条(?:未读)?新?(?:信息|短信)[。！!]?|\\d+\\s+(?:new|unread)\\s+messages?)$",
        RegexOption.IGNORE_CASE
    )

    private val SUMMARY_BRACKET_PREFIX_REGEX = Regex("^\\[\\d+\\s*条(?:未读|新)?(?:信息|短信)?\\]")

    private val URL_REGEX = Regex("https?://\\S+", RegexOption.IGNORE_CASE)

    private val PURE_PHONE_OR_SHORTCODE_TITLE_REGEX = Regex("^\\+?[0-9\\s-]{3,20}$")

    private val CONVERSATIONAL_QUESTION_SUFFIX_REGEX = Regex(
        "(?:吗|了吗|了没|好吗|对吗|行吗|是吗)[？?]?$|呢[？?]$"
    )

    private val EXTRA_SMS_NOISE_REGEX = Regex(
        "(?:动态密码|随机密码|一次性校验码|切勿泄露|请勿泄露|切勿告知|请勿告知|回[复]?\\s*(?:td|t|n|r)\\s*退订|退订\\s*回[复]?\\s*(?:td|t|n|r)|拒收请回|消费贷|信用贷|借款额度|授信额度|贷款额度|可借额度|分期额度|\\botp\\b)",
        RegexOption.IGNORE_CASE
    )

    private val BILL_REMINDER_NOISE_REGEX = Regex(
        "(?:本期应还|应还金额|待还金额|最低还款|最后还款日|还款日|记得还款|请按时还款|请及时还款|以免逾期)"
    )

    private val BILL_PAID_CUE_REGEX = Regex(
        "(?:已扣款|还款成功|自动还款成功|扣款成功)"
    )

    private val TRANSACTION_VERB_CN_KEYWORDS = listOf(
        "消费", "支出", "扣款", "付款", "支付", "转出", "代扣", "已扣", "刷卡", "扣费", "实扣",
        "收入", "入账", "转入", "到账", "收款", "退款", "退回", "工资"
    )

    private val TRANSACTION_VERB_EN_REGEX = Regex(
        "\\b(?:spent|paid|charged|debited|credited|received|refund(?:ed|s|ing)?)\\b",
        RegexOption.IGNORE_CASE
    )

    private val FINANCIAL_CUE_SUBSTRINGS = listOf(
        "银行", "信用卡", "储蓄卡", "借记卡", "贷记卡", "尾号", "卡号", "账户", "账号", "余额", "额度", "账单",
        "运通", "银联", "云闪付", "支付宝", "微信支付", "财付通",
        "人民币", "美元", "美金", "欧元", "英镑", "港币", "港元", "日元",
        "新加坡元", "新元", "澳元", "加元", "瑞郎", "新台币", "韩元",
        "¥", "￥", "$", "€", "£", "元"
    )

    private val FINANCIAL_CUE_ASCII_REGEX = Regex(
        "(?<![a-z])(?:master(?:card)?|visa|jcb|amex|rmb|cny|usd|eur|gbp|hkd|jpy|sgd|aud|cad|chf|twd|krw)(?![a-z])",
        RegexOption.IGNORE_CASE
    )

    fun isSmsNotificationPackage(pkg: String): Boolean =
        pkg.trim().lowercase(Locale.ROOT) in SMS_NOTIFICATION_PACKAGES

    fun isLikelyFinancialSmsNotification(
        title: String,
        content: String,
        localRuleParser: LocalRuleParser = LocalRuleParser()
    ): Boolean {
        val normalizedTitle = title.trim()
        val normalizedContent = content.trim()
        if (normalizedContent.isEmpty()) return false

        val combined = if (normalizedTitle.isEmpty()) {
            normalizedContent
        } else {
            "$normalizedTitle\n$normalizedContent"
        }
        if (combined.isBlank()) return false

        if (localRuleParser.isNoise(title, content)) return false

        if (isSummaryNotification(normalizedTitle, normalizedContent)) return false

        if (EXTRA_SMS_NOISE_REGEX.containsMatchIn(combined)) return false

        if (BILL_REMINDER_NOISE_REGEX.containsMatchIn(combined) && !BILL_PAID_CUE_REGEX.containsMatchIn(combined)) {
            return false
        }

        if (isConversationalQuestion(normalizedContent)) return false

        val digitCheckTarget = if (PURE_PHONE_OR_SHORTCODE_TITLE_REGEX.matches(normalizedTitle)) {
            normalizedContent
        } else {
            combined
        }
        if (!digitCheckTarget.any(Char::isDigit)) return false

        val lower = combined.lowercase(Locale.ROOT)
        val hasTransactionVerb = TRANSACTION_VERB_CN_KEYWORDS.any { lower.contains(it) } ||
            TRANSACTION_VERB_EN_REGEX.containsMatchIn(lower)
        if (!hasTransactionVerb) return false

        return FINANCIAL_CUE_SUBSTRINGS.any { lower.contains(it) } ||
            FINANCIAL_CUE_ASCII_REGEX.containsMatchIn(lower)
    }

    private fun isSummaryNotification(normalizedTitle: String, normalizedContent: String): Boolean {
        if (SUMMARY_BRACKET_PREFIX_REGEX.containsMatchIn(normalizedContent) ||
            SUMMARY_BRACKET_PREFIX_REGEX.containsMatchIn(normalizedTitle)
        ) {
            return true
        }
        val contentLines = normalizedContent.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toList()
        if (contentLines.isEmpty()) return true
        return contentLines.any { SUMMARY_LINE_REGEX.matches(it) }
    }

    private fun isConversationalQuestion(normalizedContent: String): Boolean {
        val withoutUrls = URL_REGEX.replace(normalizedContent, " ").trim()
        if (withoutUrls.isEmpty()) return true
        if (withoutUrls.endsWith("?") || withoutUrls.endsWith("？")) return true
        return CONVERSATIONAL_QUESTION_SUFFIX_REGEX.containsMatchIn(withoutUrls)
    }
}
