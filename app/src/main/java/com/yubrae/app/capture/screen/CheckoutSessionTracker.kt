package com.yubrae.app.capture.screen

import com.yubrae.app.data.db.AccountAliasEntity
import com.yubrae.app.data.db.AccountEntity
import com.yubrae.app.data.db.CategoryEntity
import java.util.Locale

/**
 * 纯 JVM、线程安全的「电商/外卖提交订单(Stage 0) -> 支付收银台(Stage 1) -> 支付/履约确认」内存状态机。
 * - Stage 0 有效期 60 秒（用于衔接 Stage 1 保留真实门店/商品/外卖标记）；
 * - Stage 1 收银台有效期 35 秒（用于衔接付款成功无金额闪帧或跳回淘宝查看订单/外卖进度首屏）；
 * - 无 Stage 1 的免密支付 Stage 0 直接确认有效期 60 秒且仅限明确已付/接单强信号；
 * - 一旦用户取消支付退回待付款/失败页，或单帧解析已直接落账，或一次性消费完成，立即清空防止误触与重复记账。
 */
class CheckoutSessionTracker {

    private val lock = Any()
    private var pendingContext: PendingCheckoutContext? = null
    private var originEcommercePackage: String = ""

    fun recordCheckout(context: PendingCheckoutContext) {
        synchronized(lock) {
            val nowMillis = context.capturedAtMillis
            val existing = peekActiveLocked(nowMillis)

            if (context.isCashierStage) {
                val incoming = sanitizeIncomingContext(context)
                if (incoming.origAmountMicros <= 0L) return
                pendingContext = if (existing != null) {
                    if (!existing.isCashierStage && ScreenBillParser.isEcommerceOrDeliveryPackage(existing.sourcePackage)) {
                        originEcommercePackage = existing.sourcePackage
                    }
                    mergeIntoCashierContext(existing = existing, incoming = incoming)
                } else {
                    originEcommercePackage = if (ScreenBillParser.isEcommerceOrDeliveryPackage(incoming.sourcePackage)) {
                        incoming.sourcePackage
                    } else {
                        ""
                    }
                    incoming
                }
                return
            }

            // Stage 0（提交订单 / 确认订单）
            val incoming = sanitizeIncomingContext(context)
            if (existing != null && existing.isCashierStage) {
                // 收银台弹窗仍处于有效期内，防止底层电商页面内容刷新把 Stage 1 降级为 Stage 0；仅补充更具体的门店/商品/外卖线索
                if (originEcommercePackage.isBlank() && ScreenBillParser.isEcommerceOrDeliveryPackage(incoming.sourcePackage)) {
                    originEcommercePackage = incoming.sourcePackage
                }
                val enrichedMerchant = chooseEnrichedMerchantForActiveCashier(
                    existing = existing.merchant,
                    incomingStage0 = incoming.merchant
                )
                val enrichedGoods = ScreenBillParser.choosePreferredGoodsSummary(
                    existing = existing.goodsSummary,
                    incoming = incoming.goodsSummary
                )
                val enrichedTakeout = existing.isTakeout || incoming.isTakeout
                pendingContext = existing.copy(
                    merchant = enrichedMerchant,
                    goodsSummary = enrichedGoods,
                    isTakeout = enrichedTakeout
                )
                return
            }

            originEcommercePackage = incoming.sourcePackage
            pendingContext = if (existing != null &&
                !existing.isCashierStage &&
                existing.sourcePackage.equals(incoming.sourcePackage, ignoreCase = true) &&
                isSameOrRefiningMerchant(existing.merchant, incoming.merchant)
            ) {
                PendingCheckoutContext(
                    sourcePackage = incoming.sourcePackage,
                    merchant = choosePreferredMerchant(existing.merchant, incoming.merchant),
                    goodsSummary = ScreenBillParser.choosePreferredGoodsSummary(
                        existing = existing.goodsSummary,
                        incoming = incoming.goodsSummary
                    ),
                    origAmountMicros = if (incoming.origAmountMicros > 0L) incoming.origAmountMicros else existing.origAmountMicros,
                    origCurrency = incoming.origCurrency.ifBlank { existing.origCurrency },
                    discountAmountMicros = if (incoming.discountAmountMicros > 0L) {
                        incoming.discountAmountMicros
                    } else {
                        existing.discountAmountMicros
                    },
                    paymentMethodText = incoming.paymentMethodText.ifBlank { existing.paymentMethodText },
                    accountHint = if (incoming.paymentMethodText.isNotBlank()) {
                        incoming.accountHint
                    } else {
                        incoming.accountHint.ifBlank { existing.accountHint }
                    },
                    isTakeout = existing.isTakeout || incoming.isTakeout,
                    capturedAtMillis = incoming.capturedAtMillis,
                    isCashierStage = false
                )
            } else {
                incoming
            }
        }
    }

    fun markExplicitCancelOrUnpaid(nowMillis: Long) {
        synchronized(lock) {
            pendingContext = null
            originEcommercePackage = ""
        }
    }

    fun clearOnDirectCapture(amountMicros: Long = 0L) {
        synchronized(lock) {
            pendingContext = null
            originEcommercePackage = ""
        }
    }

    fun reset() {
        synchronized(lock) {
            pendingContext = null
            originEcommercePackage = ""
        }
    }

    fun hasActivePendingCheckout(nowMillis: Long): Boolean = synchronized(lock) {
        peekActiveLocked(nowMillis) != null
    }

    fun peekActivePendingCheckout(nowMillis: Long): PendingCheckoutContext? = synchronized(lock) {
        peekActiveLocked(nowMillis)
    }

    fun consumeIfConfirmed(
        snapshot: ScreenSnapshot,
        signal: CheckoutCompletionSignal,
        parser: ScreenBillParser,
        aliases: List<AccountAliasEntity> = emptyList(),
        accounts: List<AccountEntity> = emptyList(),
        categories: List<CategoryEntity> = emptyList()
    ): ScreenParseOutcome? = synchronized(lock) {
        val nowMillis = snapshot.capturedAtMillis
        val current = peekActiveLocked(nowMillis) ?: return@synchronized null

        val elapsed = nowMillis - current.capturedAtMillis
        if (elapsed < -MAX_BACKWARD_CLOCK_SKEW_MILLIS) {
            return@synchronized null
        }

        if (current.isCashierStage) {
            if (elapsed > STAGE1_TTL_MILLIS) {
                pendingContext = null
                originEcommercePackage = ""
                return@synchronized null
            }
        } else {
            // 无 Stage 1 的免密 Stage 0 仅在 60 秒内且收到明确已付/接单强信号时放行
            if (elapsed > STAGE0_DIRECT_CONFIRM_TTL_MILLIS || !signal.isStrongPaidSignal) {
                return@synchronized null
            }
        }

        val resolvedAmountMicros = ScreenBillParser.resolveConfirmedCheckoutAmountMicros(current, signal)
        if (resolvedAmountMicros <= 0L) {
            return@synchronized null
        }

        val outcome = parser.buildCheckoutConfirmedOutcome(
            snapshot = snapshot,
            pending = current,
            signal = signal,
            aliases = aliases,
            accounts = accounts,
            categories = categories,
            originSourcePackage = originEcommercePackage
        ) ?: return@synchronized null

        if (outcome.draft == null || outcome.draft.origAmountMicros <= 0L) {
            return@synchronized null
        }

        // 一次性消费后立即清空，杜绝跨页/重绘重复触发
        pendingContext = null
        originEcommercePackage = ""
        outcome
    }

    private fun peekActiveLocked(nowMillis: Long): PendingCheckoutContext? {
        val current = pendingContext ?: return null
        val ttl = if (current.isCashierStage) STAGE1_TTL_MILLIS else STAGE0_TTL_MILLIS
        val elapsed = nowMillis - current.capturedAtMillis
        if (elapsed > ttl) {
            pendingContext = null
            originEcommercePackage = ""
            return null
        }
        return current
    }

    private fun mergeIntoCashierContext(
        existing: PendingCheckoutContext,
        incoming: PendingCheckoutContext
    ): PendingCheckoutContext {
        val mergedMerchant = choosePreferredMerchant(existing.merchant, incoming.merchant)
        val mergedGoods = ScreenBillParser.choosePreferredGoodsSummary(
            existing = existing.goodsSummary,
            incoming = incoming.goodsSummary
        )
        val mergedTakeout = existing.isTakeout || incoming.isTakeout
        val mergedDiscount = if (incoming.discountAmountMicros > 0L) {
            incoming.discountAmountMicros
        } else {
            existing.discountAmountMicros
        }
        val mergedPaymentMethod = if (incoming.paymentMethodText.isNotBlank()) {
            incoming.paymentMethodText
        } else {
            existing.paymentMethodText
        }
        // 用户切换付款方式（如银行卡6688 -> 花呗）时以新付款方式的 accountHint 为准，避免残留旧卡尾号
        val mergedAccountHint = if (incoming.paymentMethodText.isNotBlank()) {
            incoming.accountHint
        } else {
            incoming.accountHint.ifBlank { existing.accountHint }
        }
        return PendingCheckoutContext(
            sourcePackage = incoming.sourcePackage,
            merchant = mergedMerchant,
            goodsSummary = mergedGoods,
            origAmountMicros = incoming.origAmountMicros,
            origCurrency = incoming.origCurrency.ifBlank { existing.origCurrency },
            discountAmountMicros = mergedDiscount,
            paymentMethodText = mergedPaymentMethod,
            accountHint = mergedAccountHint,
            isTakeout = mergedTakeout,
            capturedAtMillis = incoming.capturedAtMillis,
            isCashierStage = true
        )
    }

    private fun sanitizeIncomingContext(context: PendingCheckoutContext): PendingCheckoutContext {
        val sanitizedMerchant = sanitizeCheckoutMerchant(context.merchant)
        val sanitizedGoods = ScreenBillParser.choosePreferredGoodsSummary("", context.goodsSummary)
        return if (sanitizedMerchant == context.merchant && sanitizedGoods == context.goodsSummary) {
            context
        } else {
            context.copy(
                merchant = sanitizedMerchant,
                goodsSummary = sanitizedGoods
            )
        }
    }

    private fun sanitizeCheckoutMerchant(merchant: String): String {
        val trimmed = merchant.trim()
        if (trimmed.isEmpty() || isMeaninglessCheckoutMerchant(trimmed)) return ""
        return trimmed
    }

    private fun chooseEnrichedMerchantForActiveCashier(existing: String, incomingStage0: String): String {
        val cleanExisting = sanitizeCheckoutMerchant(existing)
        val cleanIncoming = sanitizeCheckoutMerchant(incomingStage0)
        return if (merchantSpecificityTier(cleanIncoming) > merchantSpecificityTier(cleanExisting)) {
            cleanIncoming
        } else {
            cleanExisting
        }
    }

    private fun choosePreferredMerchant(existing: String, incoming: String): String {
        val cleanExisting = sanitizeCheckoutMerchant(existing)
        val cleanIncoming = sanitizeCheckoutMerchant(incoming)
        val existingTier = merchantSpecificityTier(cleanExisting)
        val incomingTier = merchantSpecificityTier(cleanIncoming)
        return when {
            incomingTier > existingTier -> cleanIncoming
            existingTier > incomingTier -> cleanExisting
            cleanIncoming.isNotBlank() -> cleanIncoming
            else -> cleanExisting
        }
    }

    private fun merchantSpecificityTier(merchant: String): Int {
        val trimmed = merchant.trim()
        if (trimmed.isEmpty() || isMeaninglessCheckoutMerchant(trimmed)) return 0
        if (ScreenBillParser.isGenericCheckoutMerchant(trimmed) ||
            PAYMENT_INSTRUMENT_MERCHANT_REGEX.matches(trimmed)
        ) {
            return 1
        }
        return 2
    }

    private fun isMeaninglessCheckoutMerchant(merchant: String): Boolean {
        val trimmed = merchant.trim()
        if (trimmed.length < 2) return true
        val lower = trimmed.lowercase(Locale.ROOT)
        if (lower in MEANINGLESS_CHECKOUT_MERCHANTS) return true
        if (GENERIC_ORDER_OR_GOODS_SHELL_MERCHANT_REGEX.matches(lower)) return true
        return PROMO_MERCHANT_NOISE_REGEX.containsMatchIn(lower)
    }

    private fun isSameOrRefiningMerchant(existing: String, incoming: String): Boolean {
        val cleanExisting = sanitizeCheckoutMerchant(existing)
        val cleanIncoming = sanitizeCheckoutMerchant(incoming)
        if (cleanExisting.isBlank() || cleanIncoming.isBlank()) return true
        if (ScreenBillParser.isGenericCheckoutMerchant(cleanExisting) ||
            ScreenBillParser.isGenericCheckoutMerchant(cleanIncoming) ||
            PAYMENT_INSTRUMENT_MERCHANT_REGEX.matches(cleanExisting) ||
            PAYMENT_INSTRUMENT_MERCHANT_REGEX.matches(cleanIncoming)
        ) {
            return true
        }
        return cleanExisting.equals(cleanIncoming, ignoreCase = true)
    }

    companion object {
        const val STAGE0_TTL_MILLIS: Long = 60_000L
        const val STAGE1_TTL_MILLIS: Long = 35_000L
        const val STAGE0_DIRECT_CONFIRM_TTL_MILLIS: Long = 60_000L
        private const val MAX_BACKWARD_CLOCK_SKEW_MILLIS: Long = 5_000L

        private val MEANINGLESS_CHECKOUT_MERCHANTS = setOf(
            "在线支付", "在线付款", "在线下单", "线上支付", "线上付款",
            "货到付款", "免密支付", "快捷支付", "扫码支付", "组合支付", "分期付款",
            "白条支付", "京东支付", "支付宝支付", "银行卡支付", "信用卡支付", "零钱支付", "余额支付",
            "京东e卡", "京东礼品卡", "礼品卡", "京东白条", "京东小金库", "先享后付",
            "支付成功", "付款成功", "下单成功", "交易成功", "交易完成", "支付完成", "付款完成",
            "确认付款", "确认支付", "立即支付", "立即付款", "去支付", "去付款",
            "付款详情", "收银台", "待付款", "等待买家付款", "确认订单", "提交订单",
            "使用密码", "无可用优惠", "享优惠", "购物车结算", "合并付款", "合并支付",
            "待付款订单", "待支付订单", "商场订单", "平台订单", "购买商品", "商品购买",
            "默认商品", "未知商品", "暂无商品", "无商品",
            "点击领百元券", "以旧换新", "立即领取"
        )

        private val GENERIC_ORDER_OR_GOODS_SHELL_MERCHANT_REGEX = Regex(
            "^(?:拼多多|淘宝|天猫|淘宝闪购|京东|京东商城|京东自营|美团|美团外卖|饿了么|抖音|抖音商城|小红书|得物|唯品会|盒马|山姆|线上购物|网上购物|在线购物|网购|普通|默认)?(?:平台|商城)?(?:订单|商品|订单商品|消费|结算)$",
            RegexOption.IGNORE_CASE
        )

        private val PROMO_MERCHANT_NOISE_REGEX = Regex(
            "(?:点击领|领百元券|立即领取|以旧换新|最高补贴|本单可享)"
        )

        private val PAYMENT_INSTRUMENT_MERCHANT_REGEX = Regex(
            "^(?:蚂蚁花呗|花呗支付|花呗|网商银行|余额宝|余利宝|支付宝余额|账户余额|微信零钱|零钱通|零钱|微众银行|京东E卡|京东礼品卡|礼品卡|京东白条|京东小金库|先享后付|(?:中国)?[\\u4e00-\\u9fa5]{2,8}银行)(?:储蓄卡|借记卡|信用卡|快捷支付|支付)?(?:\\s*[(（](?:尾号)?\\d{4}[)）])?$",
            RegexOption.IGNORE_CASE
        )
    }
}
