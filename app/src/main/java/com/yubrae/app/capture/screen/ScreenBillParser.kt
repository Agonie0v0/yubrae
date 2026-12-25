package com.yubrae.app.capture.screen

import com.yubrae.app.capture.LocalRuleParser
import com.yubrae.app.capture.isBankIssuerShellMerchant
import com.yubrae.app.core.contract.CaptureInput
import com.yubrae.app.core.contract.ParsedBillDraft
import com.yubrae.app.core.model.CurrencyCatalog
import com.yubrae.app.core.model.MoneyAmount
import com.yubrae.app.data.db.AccountAliasEntity
import com.yubrae.app.data.db.AccountEntity
import com.yubrae.app.data.db.AliasMatchType
import com.yubrae.app.data.db.CaptureChannel
import com.yubrae.app.data.db.CategoryEntity
import com.yubrae.app.data.db.TransactionType
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Locale

/**
 * 无障碍屏幕账单页与支付成功页语义解析器（纯 JVM 可测，严禁依赖 android.*）。
 */
class ScreenBillParser(
    private val localRuleParser: LocalRuleParser = LocalRuleParser(),
    private val zoneId: ZoneId = ZoneId.systemDefault()
) {

    private enum class FieldKey {
        STATUS,
        TIME,
        PAYMENT_METHOD,
        ORDER_NO,
        MERCHANT,
        PAYEE,
        PAYER,
        GOODS,
        ACTUAL_AMOUNT,
        FOREIGN_AMOUNT,
        AMOUNT,
        ORDER_AMOUNT,
        IGNORED_AMOUNT,
        META
    }

    private data class ExtractedField(
        val key: FieldKey,
        val rawLabel: String,
        val value: String,
        val lineIndex: Int,
        val labelLineIndex: Int = lineIndex
    )

    private data class FieldExtractionResult(
        val fields: List<ExtractedField>,
        val ignoredLineIndices: Set<Int>
    )

    private data class NormalizedLine(
        val text: String,
        val topPx: Int = -1,
        val heightPx: Int = 0,
        val isContentDesc: Boolean = false,
        val isVisibleToUser: Boolean = true
    )

    private enum class AmountRole(val priority: Int) {
        HERO_VISUAL(5),
        HERO(4),
        ACTUAL_PAID(3),
        FOREIGN_ORIG(3),
        TRANSACTION_AMOUNT(2),
        ORDER_AMOUNT(1),
        GENERIC(0)
    }

    private data class AmountCandidate(
        val amountMicros: Long,
        val currency: String,
        val hasExplicitCurrency: Boolean,
        val role: AmountRole,
        val lineIndex: Int,
        val signHint: String?,
        val heightPx: Int = 0
    )

    private data class ResolvedAmountResult(
        val origAmountMicros: Long,
        val origCurrency: String,
        val cnySettlementMicros: Long?,
        val dominantSign: String?,
        val paidByStoredGiftCard: Boolean = false,
        val storedGiftCardMethod: String = ""
    )

    private data class StoredGiftCardPayment(
        val amountMicros: Long,
        val currency: String,
        val displayMethod: String,
        val lineIndex: Int
    )

    private data class SelectedDiscountEntry(
        val lineIndex: Int,
        val isChannelTagMirror: Boolean,
        val kind: String,
        val amountMicros: Long
    )

    fun classifyPage(snapshot: ScreenSnapshot): ScreenPageKind {
        if (!isWatchedPackage(snapshot.packageName)) return ScreenPageKind.UNKNOWN
        if (isBlockedChatOrFeedWindow(snapshot.packageName, snapshot.className)) {
            return ScreenPageKind.UNKNOWN
        }
        val rawNormalizedLines = normalizeLinesWithNodes(snapshot)
        if (rawNormalizedLines.isEmpty()) return ScreenPageKind.UNKNOWN
        val effectiveLines = selectEffectiveLinesForParse(snapshot, rawNormalizedLines)
        val normalizedLines = if (snapshot.packageName.lowercase(Locale.ROOT) in ECOMMERCE_AND_DELIVERY_PACKAGES) {
            truncateBottomRecommendationFeed(effectiveLines)
        } else {
            effectiveLines
        }
        val visibleLowerLines = selectVisibleLowerLines(snapshot, normalizedLines)
        val lines = normalizedLines.map { it.text }
        val fieldResult = extractFields(lines)
        return classifyPageInternal(
            packageName = snapshot.packageName,
            className = snapshot.className,
            lines = lines,
            visibleLowerLines = visibleLowerLines,
            fields = fieldResult.fields,
            ignoredLineIndices = fieldResult.ignoredLineIndices
        ).first
    }

    /**
     * 判断非聊天/非列表窗口是否呈现强账单详情特征，供无障碍服务末轮诊断抓取日志兜底使用。
     */
    internal fun hasStrongBillDetailAnchors(snapshot: ScreenSnapshot): Boolean {
        if (!isWatchedPackage(snapshot.packageName)) return false
        if (isBlockedChatOrFeedWindow(snapshot.packageName, snapshot.className)) return false
        val rawNormalizedLines = normalizeLinesWithNodes(snapshot)
        if (rawNormalizedLines.isEmpty()) return false
        val normalizedLines = selectEffectiveLinesForParse(snapshot, rawNormalizedLines)
        val lines = normalizedLines.map { it.text }
        val lowerLines = lines.map { it.lowercase(Locale.ROOT) }
        val lowerJoined = lowerLines.joinToString("\n")

        if (CHAT_STRONG_MARKERS.any { lowerJoined.contains(it) }) return false
        if (lowerLines.contains("表情") && lowerLines.contains("发送")) return false
        if ((lowerLines.contains("通讯录") && lowerLines.contains("发现")) ||
            (lowerLines.contains("首页") && lowerLines.contains("理财") && lowerLines.contains("我的")) ||
            (lowerLines.contains("消息") && lowerLines.contains("联系人") && lowerLines.contains("动态"))
        ) {
            return false
        }
        val hasServiceBottomMenu = (lowerLines.contains("我的账单") && lowerLines.contains("支付服务")) ||
            (lowerLines.contains("我的账单") && lowerLines.contains("更多服务")) ||
            (lowerLines.contains("账单") && lowerLines.contains("支付服务"))
        if (hasServiceBottomMenu) return false

        val cardJumpDetailCount = lowerLines.count { line ->
            CARD_JUMP_DETAIL_BUTTONS.any { btn -> line == btn || line.contains(btn) }
        }
        if (cardJumpDetailCount >= 2) return false

        val hasDetailHeader = lowerLines.any { line ->
            DETAIL_HEADER_KEYWORDS.any { line == it || line.startsWith("$it ") || line.startsWith("$it·") }
        }
        val hasDetailAnchorMarker = DETAIL_ANCHOR_MARKERS.any { marker ->
            lowerLines.any { it.contains(marker) }
        }
        if (!hasDetailHeader && !hasDetailAnchorMarker &&
            SERVICE_CARD_TITLES.any { title -> lowerLines.any { it.contains(title) } }
        ) {
            return false
        }
        if (!hasDetailAnchorMarker &&
            CHAT_BUBBLE_MARKERS.any { marker -> lowerLines.any { matchesChatBubbleMarker(it, marker) } }
        ) {
            return false
        }
        val fields = extractFields(lines).fields
        val distinctDetailKeys = fields.map { it.key }.filter { it in DETAIL_SIGNAL_KEYS }.toSet().size
        val topLines = lowerLines.take(6)
        val isBillListOverview = (BILL_LIST_MARKERS.any { marker -> topLines.any { it == marker || it.contains(marker) } } ||
            (topLines.any { it == "账单" || it == "我的账单" } &&
                lowerLines.any { it == "支出" || it.startsWith("支出 ") || it.startsWith("支出¥") } &&
                lowerLines.any { it == "收入" || it.startsWith("收入 ") || it.startsWith("收入¥") })) &&
            !hasDetailHeader &&
            !hasDetailAnchorMarker &&
            distinctDetailKeys < 2
        if (isBillListOverview) return false

        val matchedAnchorCount = STRONG_BILL_ANCHOR_KEYWORDS.count { anchor ->
            lowerLines.any { it.contains(anchor) }
        }
        return (hasDetailHeader && matchedAnchorCount >= 1) || matchedAnchorCount >= 2
    }

    /**
     * 提取前置收银台 / 提交订单待确认支付上下文（仅用于状态机短 TTL 记忆，绝不在收银台阶段落账）：
     * - Stage 1：支付宝/微信/云闪付/淘宝内嵌 MSP 支付收银台弹窗（需精确付款金额 > 0L，提取优惠、付款方式、卡尾号、商户）
     * - Stage 0：电商/外卖提交订单/确认订单页（提取真实门店名、商品摘要、实付/合计金额(可为0L)、优惠金额、外卖标记）
     */
    fun extractPendingCheckout(snapshot: ScreenSnapshot): PendingCheckoutContext? {
        if (!isWatchedPackage(snapshot.packageName)) return null
        if (isBlockedChatOrFeedWindow(snapshot.packageName, snapshot.className)) return null
        val rawNormalizedLines = normalizeLinesWithNodes(snapshot)
        if (rawNormalizedLines.isEmpty()) return null

        val pkgLower = snapshot.packageName.lowercase(Locale.ROOT)
        val visibleLines = selectVisibleLinesForState(snapshot, rawNormalizedLines)
        val effectiveLines = if (pkgLower in ECOMMERCE_AND_DELIVERY_PACKAGES) {
            truncateBottomRecommendationFeed(visibleLines)
        } else {
            visibleLines
        }
        if (effectiveLines.isEmpty()) return null

        val lines = effectiveLines.map { it.text }
        val lowerLines = lines.map { it.lowercase(Locale.ROOT) }
        if (hasNumericKeypadInputScreen(lowerLines)) return null
        val fieldResult = extractFields(lines)
        val fields = fieldResult.fields

        val isChatOrService = isChatOrServiceFeedContext(
            packageName = snapshot.packageName,
            className = snapshot.className,
            lines = lines,
            lowerLines = lowerLines,
            fields = fields,
            ignoredLineIndices = fieldResult.ignoredLineIndices
        )
        if (isChatOrService) return null
        if (hasExplicitFailureOrCancelMarker(lowerLines)) return null

        val hasDetailHeader = lowerLines.any { line ->
            DETAIL_HEADER_KEYWORDS.any { line == it || line.startsWith("$it ") || line.startsWith("$it·") }
        }
        val hasDetailAnchorMarker = DETAIL_ANCHOR_MARKERS.any { marker ->
            lowerLines.any { it.contains(marker) }
        }
        val strongDetailOnlyCount = fields
            .map { it.key }
            .filter { it == FieldKey.TIME || it == FieldKey.ORDER_NO || it == FieldKey.STATUS }
            .toSet()
            .size
        val hasPaidOrFulfillment = hasExplicitPaidOrFulfillmentStatus(lines, lowerLines, fields)
        val topLines = lowerLines.take(6)

        // 1. Stage 1：支付收银台弹窗（支付宝 / 微信 / 云闪付 / 淘宝内嵌 MSP 等）
        if (pkgLower in CASHIER_PACKAGES &&
            !hasDetailHeader &&
            !hasDetailAnchorMarker &&
            strongDetailOnlyCount < 2 &&
            !hasPaidOrFulfillment
        ) {
            val lowerCls = snapshot.className.trim().lowercase(Locale.ROOT)
            val isAlipayMspCashierClass = lowerCls.contains("mspcontaineractivity") ||
                lowerCls.contains("mspwebactivity") ||
                lowerCls.contains("flybird")
            val hasStage0SubmitOrConfirm = lowerLines.any { line ->
                line.length <= 24 && (line == "提交订单" || line.startsWith("提交订单") ||
                    line == "确认订单" || line.startsWith("确认订单"))
            }
            val hasStrongCashierAction = lowerLines.any { line ->
                line.length <= 28 && CASHIER_STRONG_ACTION_ANCHORS.any { anchor ->
                    line == anchor || line.startsWith(anchor) || line.contains(anchor)
                }
            }
            val hasSoftCashierAnchor = lowerLines.any { line ->
                line.length <= 28 && CASHIER_SOFT_ANCHORS.any { anchor ->
                    line == anchor || line.startsWith("$anchor:") || line.startsWith("$anchor：") ||
                        line.startsWith("$anchor ") || line.startsWith(anchor)
                }
            }
            val hasMspAmountAnchor = lowerLines.any { line ->
                line.length <= 28 && (line.startsWith("付款金额") || line.startsWith("支付金额"))
            }
            val hasAlipayMethodCue = lowerLines.any { line ->
                ALIPAY_FAMILY_METHOD_CUES.any { line.contains(it) }
            }
            val hasHardCartOrBrowseBlocker = hasHardCartOrShoppingBlocker(lowerLines) ||
                topLines.any { it == "全部订单" || it == "我的订单" }
            val hasStandaloneCartOnly = !hasHardCartOrBrowseBlocker &&
                lowerLines.any { it.contains("购物车") }
            val hasUnpaidOrderCue = lowerLines.any { line ->
                line.length <= 24 && (line == "待付款" || line == "等待买家付款" || line == "待支付" ||
                    line == "去支付" || line == "去付款")
            }

            val hasCashierAuthOrPopupAnchor = lowerLines.any { line ->
                (line.length <= 28 && CASHIER_AUTH_OR_POPUP_ANCHORS.any { anchor ->
                    line == anchor || line.startsWith(anchor) || line.contains(anchor)
                }) || line.contains("支付渠道说明")
            }
            val hasMspPayButton = lowerLines.any { line ->
                line == "付款" || line.startsWith("付款,") || line.startsWith("付款，")
            } && lowerLines.any { line ->
                line.contains("使用密码") ||
                    line.contains("支付渠道说明") ||
                    line.contains("支付金额") ||
                    line.contains("付款金额") ||
                    line.contains("订单金额") ||
                    line.startsWith("已选中,") ||
                    line.startsWith("已选中，")
            }
            val hasPopupCashierSignal = (isAlipayMspCashierClass && !hasHardCartOrBrowseBlocker) ||
                hasCashierAuthOrPopupAnchor ||
                hasStrongCashierAction ||
                hasMspPayButton ||
                (hasSoftCashierAnchor && hasAlipayMethodCue)
            val isStage1Cashier = when {
                hasHardCartOrBrowseBlocker -> false
                isAlipayMspCashierClass -> true
                hasStage0SubmitOrConfirm && pkgLower in ECOMMERCE_AND_DELIVERY_PACKAGES -> hasPopupCashierSignal
                hasStandaloneCartOnly -> hasPopupCashierSignal
                hasStrongCashierAction || hasMspPayButton -> true
                (hasSoftCashierAnchor || hasMspAmountAnchor) && !hasStage0SubmitOrConfirm && !hasUnpaidOrderCue -> true
                else -> false
            }

            if (isStage1Cashier) {
                val resolvedAmount = extractCheckoutAmount(
                    lines = lines,
                    normalizedLines = effectiveLines,
                    fields = fields,
                    ignoredLineIndices = fieldResult.ignoredLineIndices,
                    screenHeightPx = snapshot.screenHeightPx,
                    isCashierStage = true,
                    packageName = snapshot.packageName
                )
                if (resolvedAmount != null && resolvedAmount.origAmountMicros > 0L) {
                    val rawPaymentMethod = extractCashierPaymentMethod(lines, fields)
                    val paymentMethodText = resolvePaymentMethodWithGiftCard(
                        baseMethod = rawPaymentMethod,
                        resolvedAmount = resolvedAmount
                    )
                    val summaryText = buildSummaryText(lines)
                    val accountHint = if (paymentMethodText.isNotBlank()) {
                        extractAccountHint(paymentMethodText, "")
                    } else {
                        extractAccountHint("", summaryText)
                    }
                    val discountMicros = extractDiscountAmountMicros(lines, fields)
                    val merchant = resolveMerchant(lines, fields, TransactionType.EXPENSE, snapshot.packageName)
                    val goodsSummary = extractCashierGoodsSummary(lines, fields)
                    val isTakeout = pkgLower in TAKEOUT_PACKAGES || hasTakeoutCue(snapshot.packageName, lines)
                    return PendingCheckoutContext(
                        sourcePackage = snapshot.packageName,
                        merchant = merchant,
                        goodsSummary = goodsSummary,
                        origAmountMicros = resolvedAmount.origAmountMicros,
                        origCurrency = resolvedAmount.origCurrency,
                        discountAmountMicros = discountMicros,
                        paymentMethodText = paymentMethodText,
                        accountHint = accountHint,
                        isTakeout = isTakeout,
                        capturedAtMillis = snapshot.capturedAtMillis,
                        isCashierStage = true
                    )
                }
            }
        }

        // 2. Stage 0：电商 / 外卖提交订单、确认订单页
        if (pkgLower in ECOMMERCE_AND_DELIVERY_PACKAGES && !hasPaidOrFulfillment) {
            val hasStage0Trigger = lowerLines.any { line ->
                line.length <= 28 && STAGE0_CHECKOUT_TRIGGERS.any { trigger ->
                    val matched = line == trigger || line.startsWith(trigger) || line.contains(trigger)
                    matched && (
                        trigger != "0元下单" || (
                            !line.contains("先享后付") &&
                                !line.contains("先用后付") &&
                                !line.contains("满意再付")
                            )
                        )
                }
            }
            if (!hasStage0Trigger) return null

            val hasSubmitOrConfirm = lowerLines.any { line ->
                line.length <= 24 && (
                    line.contains("提交订单") ||
                        line.contains("确认订单") ||
                        line.contains("确认下单")
                    )
            }
            val hasTakeoutOrCheckoutCue = lowerLines.any { line ->
                line.contains("实付") || line.contains("合计") || line.contains("在线支付") ||
                    line.contains("配送费") || line.contains("打包费") || line.contains("餐盒费") ||
                    line.contains("淘宝闪购") || line.contains("京东秒送") || line.contains("京东外卖") ||
                    line.contains("京东e卡") || line.contains("礼品卡") ||
                    STORED_GIFT_CARD_LABEL_REGEX.containsMatchIn(line)
            }
            val hasExplicitPlaceOrderOrPayTrigger = hasSubmitOrConfirm || lowerLines.any { line ->
                line.length <= 24 && (
                    line.contains("立即下单") ||
                        line.contains("去支付") ||
                        line.contains("去付款") ||
                        line.contains("使用e卡支付") ||
                        (line.contains("0元下单") &&
                            !line.contains("先享后付") &&
                            !line.contains("先用后付") &&
                            !line.contains("满意再付"))
                    )
            }
            val isCartOrShoppingBlocked = when {
                hasSubmitOrConfirm -> hasCartManagementOrNonStandaloneCartBlocker(lowerLines)
                hasExplicitPlaceOrderOrPayTrigger && hasTakeoutOrCheckoutCue -> {
                    lowerLines.any { it.contains("立即购买") || it.contains("去结算") } ||
                        hasCartManagementOrNonStandaloneCartBlocker(lowerLines)
                }
                else -> hasHardCartOrShoppingBlocker(lowerLines)
            }
            if (isCartOrShoppingBlocked) return null
            val hasStandaloneCartOnly = lowerLines.any { it.contains("购物车") }
            if (hasStandaloneCartOnly && !hasSubmitOrConfirm && !hasTakeoutOrCheckoutCue) return null
            if (isMultiCardOrderList(lowerLines)) return null

            val orderInfo = extractOrderDetailMerchantAndGoods(lines, fields)
            val merchant = orderInfo.merchant.ifBlank {
                resolveMerchant(lines, fields, TransactionType.EXPENSE, snapshot.packageName)
            }
            val goodsSummary = cleanNonGenericGoodsSummary(
                orderInfo.goodsSummary.ifBlank { extractGoods(fields) }
            )
            val resolvedAmount = extractCheckoutAmount(
                lines = lines,
                normalizedLines = effectiveLines,
                fields = fields,
                ignoredLineIndices = fieldResult.ignoredLineIndices,
                screenHeightPx = snapshot.screenHeightPx,
                isCashierStage = false,
                packageName = snapshot.packageName
            )
            val discountMicros = extractDiscountAmountMicros(lines, fields)
            val rawPaymentMethod = extractCashierPaymentMethod(lines, fields)
            val paymentMethodText = resolvePaymentMethodWithGiftCard(
                baseMethod = rawPaymentMethod,
                resolvedAmount = resolvedAmount
            )
            val summaryText = buildSummaryText(lines)
            val accountHint = if (paymentMethodText.isNotBlank()) {
                extractAccountHint(paymentMethodText, "")
            } else {
                extractAccountHint("", summaryText)
            }
            val isTakeout = pkgLower in TAKEOUT_PACKAGES || hasTakeoutCue(snapshot.packageName, lines)

            return PendingCheckoutContext(
                sourcePackage = snapshot.packageName,
                merchant = merchant,
                goodsSummary = goodsSummary,
                origAmountMicros = resolvedAmount?.origAmountMicros ?: 0L,
                origCurrency = resolvedAmount?.origCurrency ?: CurrencyCatalog.DEFAULT_BASE_CURRENCY,
                discountAmountMicros = discountMicros,
                paymentMethodText = paymentMethodText,
                accountHint = accountHint,
                isTakeout = isTakeout,
                capturedAtMillis = snapshot.capturedAtMillis,
                isCashierStage = false
            )
        }

        return null
    }

    /**
     * 判断当前可见页面是否明确为待付款 / 支付失败 / 交易关闭 / 已取消页面（用于取消支付后清理待确认收银台上下文）。
     */
    fun isExplicitUnpaidOrFailedScreen(snapshot: ScreenSnapshot): Boolean {
        if (!isWatchedPackage(snapshot.packageName)) return false
        if (isBlockedChatOrFeedWindow(snapshot.packageName, snapshot.className)) return false
        val rawNormalizedLines = normalizeLinesWithNodes(snapshot)
        if (rawNormalizedLines.isEmpty()) return false

        val pkgLower = snapshot.packageName.lowercase(Locale.ROOT)
        val visibleLines = selectVisibleLinesForState(snapshot, rawNormalizedLines)
        val effectiveLines = if (pkgLower in ECOMMERCE_AND_DELIVERY_PACKAGES) {
            truncateBottomRecommendationFeed(visibleLines)
        } else {
            visibleLines
        }
        if (effectiveLines.isEmpty()) return false

        val lines = effectiveLines.map { it.text }
        val lowerLines = lines.map { it.lowercase(Locale.ROOT) }
        val lowerJoined = lowerLines.joinToString("\n")
        if (CHAT_STRONG_MARKERS.any { lowerJoined.contains(it) }) return false
        if (lowerLines.contains("表情") && lowerLines.contains("发送")) return false

        val hasUnpaidOrFailed = lowerLines.any { line ->
            line.length <= 28 &&
                !IGNORED_HELP_EXCLUSIONS.any { line.contains(it) } &&
                EXPLICIT_UNPAID_OR_FAILED_MARKERS.any { marker -> line.contains(marker) }
        }
        if (!hasUnpaidOrFailed) return false

        val fields = extractFields(lines).fields
        if (hasStrongPaidOrTakeoutAcceptedStatus(lines, lowerLines, fields)) {
            return false
        }
        return true
    }

    /**
     * 检测明确的支付完成或电商/外卖已付履约确认信号（即使页面无金额或无「完成」按钮，也可与前置收银台上下文合成记账）。
     */
    fun detectCheckoutCompletionSignal(snapshot: ScreenSnapshot): CheckoutCompletionSignal? {
        if (!isWatchedPackage(snapshot.packageName)) return null
        if (isBlockedChatOrFeedWindow(snapshot.packageName, snapshot.className)) return null
        val rawNormalizedLines = normalizeLinesWithNodes(snapshot)
        if (rawNormalizedLines.isEmpty()) return null

        val pkgLower = snapshot.packageName.lowercase(Locale.ROOT)
        val visibleLines = selectVisibleLinesForState(snapshot, rawNormalizedLines)
        val effectiveLines = if (pkgLower in ECOMMERCE_AND_DELIVERY_PACKAGES) {
            truncateBottomRecommendationFeed(visibleLines)
        } else {
            visibleLines
        }
        if (effectiveLines.isEmpty()) return null

        val lines = effectiveLines.map { it.text }
        val lowerLines = lines.map { it.lowercase(Locale.ROOT) }
        if (hasNumericKeypadInputScreen(lowerLines)) return null
        val fieldResult = extractFields(lines)
        val fields = fieldResult.fields

        // 严守防误触：可见行严禁出现任何待付款/收银台/失败/取消/加购词及非孤立购物车拦截词
        val hasForbiddenMarker = lowerLines.any { line ->
            !IGNORED_HELP_EXCLUSIONS.any { line.contains(it) } &&
                COMPLETION_FORBIDDEN_MARKERS.any { forbidden -> line.contains(forbidden) }
        }
        if (hasForbiddenMarker || hasHardCartOrShoppingBlocker(lowerLines)) return null
        val hasStandaloneCartIcon = lowerLines.any { it.contains("购物车") }

        // 严守防误触：排除聊天/服务号/账单列表/多卡片订单列表/已忽略状态
        val isChatOrService = isChatOrServiceFeedContext(
            packageName = snapshot.packageName,
            className = snapshot.className,
            lines = lines,
            lowerLines = lowerLines,
            fields = fields,
            ignoredLineIndices = fieldResult.ignoredLineIndices
        )
        if (isChatOrService) return null
        if (isBillListOverviewScreen(lowerLines, fields)) return null
        if (isMultiCardOrderList(lowerLines)) return null
        if (detectIgnoredStatus(lines, fields) != null) return null

        val hasWalletPaySuccessPhrase = hasCompletionPaySuccessPhrase(lines, lowerLines, fields)
        val isWalletOrEmbeddedMsp = snapshot.packageName.equals(PKG_ALIPAY, ignoreCase = true) ||
            pkgLower == PKG_WECHAT ||
            pkgLower == PKG_TAOBAO ||
            pkgLower == "com.unionpay" ||
            pkgLower == "com.tmall.wireless" ||
            pkgLower == "com.jd.jrapp"

        val isEcommerce = pkgLower in ECOMMERCE_AND_DELIVERY_PACKAGES
        val hasEcommercePayResult = isEcommerce && (
            hasWalletPaySuccessPhrase || lowerLines.any { line ->
                !line.contains('?') && !line.contains('？') &&
                    (line == "下单成功" || line.startsWith("下单成功 ") || line.startsWith("下单成功，") || line.startsWith("下单成功！"))
            }
            )
        val hasEcommerceFulfillment = isEcommerce && lowerLines.any { line ->
            COMPLETION_FULFILLMENT_KEYWORDS.any { line.contains(it) }
        }
        val hasViewOrderButton = isEcommerce && lowerLines.any { line ->
            line.length <= 16 && (line == "查看订单" || line.startsWith("查看订单") || line.contains("查看订单"))
        }
        val hasExplicitViewOrderDetailButton = isEcommerce && lowerLines.any { line ->
            line.length <= 20 &&
                !line.contains('?') && !line.contains('？') &&
                EXPLICIT_VIEW_ORDER_DETAIL_PHRASES.any { line.contains(it) }
        }
        val hasViewOrderPayCombo = hasViewOrderButton && lowerLines.any { line ->
            VIEW_ORDER_PAY_RESULT_COMPANIONS.any { line == it || line.startsWith(it) || line.contains(it) }
        }
        val hasViewOrderTakeoutCombo = hasViewOrderButton && (
            lowerLines.any { line ->
                VIEW_ORDER_TAKEOUT_COMPANIONS.any { line == it || line.startsWith(it) || line.contains(it) }
            } || lines.any { ETA_DELIVERY_ANCHOR_REGEX.containsMatchIn(it) }
            )

        if (hasStandaloneCartIcon &&
            !hasEcommerceFulfillment &&
            !hasEcommercePayResult &&
            !hasExplicitViewOrderDetailButton
        ) {
            return null
        }

        val resolvedKind: ScreenPageKind
        val isStrongPaidSignal: Boolean
        when {
            hasEcommerceFulfillment -> {
                resolvedKind = ScreenPageKind.ORDER_DETAIL
                isStrongPaidSignal = true
            }
            hasEcommercePayResult -> {
                resolvedKind = ScreenPageKind.PAY_SUCCESS
                isStrongPaidSignal = true
            }
            isWalletOrEmbeddedMsp && hasWalletPaySuccessPhrase -> {
                resolvedKind = ScreenPageKind.PAY_SUCCESS
                isStrongPaidSignal = true
            }
            hasExplicitViewOrderDetailButton -> {
                resolvedKind = if (hasViewOrderTakeoutCombo) {
                    ScreenPageKind.ORDER_DETAIL
                } else {
                    ScreenPageKind.PAY_SUCCESS
                }
                isStrongPaidSignal = true
            }
            hasViewOrderTakeoutCombo -> {
                resolvedKind = ScreenPageKind.ORDER_DETAIL
                isStrongPaidSignal = false
            }
            hasViewOrderPayCombo -> {
                resolvedKind = ScreenPageKind.PAY_SUCCESS
                isStrongPaidSignal = false
            }
            else -> return null
        }

        val orderNo = extractOrderNo(fields)
        val isTakeout = pkgLower in TAKEOUT_PACKAGES || hasTakeoutCue(snapshot.packageName, lines)
        val merchantHint: String
        val goodsHint: String
        if (isEcommerce && resolvedKind == ScreenPageKind.ORDER_DETAIL) {
            val orderInfo = extractOrderDetailMerchantAndGoods(lines, fields)
            merchantHint = orderInfo.merchant.ifBlank {
                resolveMerchant(lines, fields, TransactionType.EXPENSE, snapshot.packageName)
            }
            goodsHint = cleanNonGenericGoodsSummary(orderInfo.goodsSummary.ifBlank { extractGoods(fields) })
        } else {
            merchantHint = resolveMerchant(lines, fields, TransactionType.EXPENSE, snapshot.packageName)
            goodsHint = cleanNonGenericGoodsSummary(extractGoods(fields))
        }

        val confirmedAmountMicros = if (resolvedKind == ScreenPageKind.ORDER_DETAIL) {
            extractExplicitOrderActualOrSubtotalMicros(
                lines = lines,
                normalizedLines = effectiveLines,
                fields = fields,
                ignoredLineIndices = fieldResult.ignoredLineIndices,
                packageName = snapshot.packageName
            )
        } else {
            val resolved = resolveAmounts(
                lines = lines,
                normalizedLines = effectiveLines,
                fields = fields,
                ignoredLineIndices = fieldResult.ignoredLineIndices,
                screenHeightPx = snapshot.screenHeightPx,
                pageKind = resolvedKind,
                packageName = snapshot.packageName
            )
            resolved?.takeIf { it.origAmountMicros > 0L && it.dominantSign != "-" }?.origAmountMicros
        }

        return CheckoutCompletionSignal(
            pageKind = resolvedKind,
            merchantHint = merchantHint,
            goodsHint = goodsHint,
            orderNo = orderNo,
            isTakeout = isTakeout,
            confirmedAmountMicros = confirmedAmountMicros,
            summaryText = buildSummaryText(lines),
            isStrongPaidSignal = isStrongPaidSignal
        )
    }

    /**
     * 判断窗口类名是否明确属于微信转账详情页或已点开的微信红包详情页（排除未拆开红包封面弹窗与聊天窗口）。
     */
    internal fun isExplicitWeChatTransferOrRedPacketDetailWindow(
        packageName: String,
        className: String
    ): Boolean {
        if (!packageName.equals(PKG_WECHAT, ignoreCase = true)) return false
        val lowerCls = className.trim().lowercase(Locale.ROOT)
        if (lowerCls.isEmpty()) return false
        if (WECHAT_RED_PACKET_UNOPENED_CLASSES.any { lowerCls.contains(it) }) return false
        return WECHAT_TRANSFER_DETAIL_CLASSES.any { lowerCls.contains(it) } ||
            isWeChatRedPacketDetailClass(lowerCls)
    }

    /**
     * 判断末轮未落账快照是否具备强支付/订单/外卖/账单/微信转账红包详情诊断线索，供无障碍服务写入 IGNORED 诊断日志（消灭黑盒丢弃）。
     */
    fun shouldRecordDiagnosticLog(
        snapshot: ScreenSnapshot,
        parseIgnoredReason: String = ""
    ): Boolean {
        if (!isWatchedPackage(snapshot.packageName)) return false
        if (isBlockedChatOrFeedWindow(snapshot.packageName, snapshot.className)) return false
        val isWeChatStrictPayWindow = isWeChatStrictPayWindowClass(snapshot.packageName, snapshot.className)
        if (parseIgnoredReason == "聊天或服务号对话框不触发" && !isWeChatStrictPayWindow) return false
        if (isExplicitWeChatTransferOrRedPacketDetailWindow(snapshot.packageName, snapshot.className)) {
            return snapshot.texts.isNotEmpty() || snapshot.nodes.isNotEmpty()
        }
        if (hasStrongBillDetailAnchors(snapshot)) return true

        val rawNormalizedLines = normalizeLinesWithNodes(snapshot)
        if (rawNormalizedLines.isEmpty()) return false
        val effectiveLines = selectVisibleLinesForState(snapshot, rawNormalizedLines)
        val lines = effectiveLines.map { it.text }
        val lowerLines = lines.map { it.lowercase(Locale.ROOT) }
        if (isUnopenedWeChatRedPacketWindow(snapshot.packageName, snapshot.className, lines, lowerLines)) {
            return false
        }
        val fieldResult = extractFields(lines)
        val fields = fieldResult.fields
        if (isUnopenedAlipayRedPacketWindow(snapshot.packageName, snapshot.className, lines, lowerLines, fields) ||
            isAlipayMarketingRedPacketPage(snapshot.packageName, snapshot.className, lowerLines, fields) ||
            isUnopenedQqRedPacketWindow(snapshot.packageName, snapshot.className, lines, lowerLines, fields) ||
            (isQqPackage(snapshot.packageName) && isQqRedPacketHistoryList(lowerLines))
        ) {
            return false
        }

        if (isWeChatTransferDetailWindow(
                packageName = snapshot.packageName,
                className = snapshot.className,
                lines = lines,
                lowerLines = lowerLines,
                fields = fields,
                ignoredLineIndices = fieldResult.ignoredLineIndices
            ) || isWeChatRedPacketDetail(
                packageName = snapshot.packageName,
                className = snapshot.className,
                lines = lines,
                lowerLines = lowerLines,
                fields = fields
            ) || isAlipayRedPacketDetail(
                packageName = snapshot.packageName,
                className = snapshot.className,
                lines = lines,
                lowerLines = lowerLines,
                fields = fields
            ) || isQqRedPacketDetail(
                packageName = snapshot.packageName,
                className = snapshot.className,
                lines = lines,
                lowerLines = lowerLines,
                fields = fields
            )
        ) {
            return true
        }

        val isChatOrService = isChatOrServiceFeedContext(
            packageName = snapshot.packageName,
            className = snapshot.className,
            lines = lines,
            lowerLines = lowerLines,
            fields = fields,
            ignoredLineIndices = fieldResult.ignoredLineIndices
        )
        if (!isChatOrService &&
            isWeChatThirdPartyGroupTransfer(lines, lowerLines, fields)
        ) {
            return true
        }

        if (isChatOrService && !isWeChatStrictPayWindow) return false

        return lowerLines.any { line ->
            DIAGNOSTIC_STRONG_CUES.any { cue -> line.contains(cue) }
        } || lines.any { ETA_DELIVERY_ANCHOR_REGEX.containsMatchIn(it) }
    }

    /**
     * 将前置收银台/确认订单上下文与支付/履约完成信号合成为标准 ScreenParseOutcome，
     * 完整复用账户别名路由、分类归属、自动标签与去重指纹逻辑。
     */
    fun buildCheckoutConfirmedOutcome(
        snapshot: ScreenSnapshot,
        pending: PendingCheckoutContext,
        signal: CheckoutCompletionSignal,
        aliases: List<AccountAliasEntity> = emptyList(),
        accounts: List<AccountEntity> = emptyList(),
        categories: List<CategoryEntity> = emptyList(),
        originSourcePackage: String = ""
    ): ScreenParseOutcome? {
        val origAmountMicros = resolveConfirmedCheckoutAmountMicros(pending, signal)
        if (origAmountMicros <= 0L) return null

        val origCurrency = pending.origCurrency.ifBlank { CurrencyCatalog.DEFAULT_BASE_CURRENCY }
        val merchant = when {
            !isGenericCheckoutMerchant(signal.merchantHint) -> signal.merchantHint.trim()
            !isGenericCheckoutMerchant(pending.merchant) -> pending.merchant.trim()
            else -> signal.merchantHint.trim().ifBlank { pending.merchant.trim() }
        }
        val goodsDesc = choosePreferredGoodsSummary(pending.goodsSummary, signal.goodsHint)
        val orderNo = signal.orderNo.trim()
        val summaryText = signal.summaryText.ifBlank { buildSummaryText(snapshot.texts) }

        val paymentMethodText = sanitizeCashierPaymentMethod(pending.paymentMethodText)
        val accountHint = pending.accountHint.trim().ifBlank {
            if (paymentMethodText.isNotBlank()) {
                extractAccountHint(paymentMethodText, "")
            } else {
                extractAccountHint("", summaryText)
            }
        }
        val accountRoutingPackage = resolveCheckoutAccountRoutingPackage(
            snapshot = snapshot,
            pending = pending,
            paymentMethodText = paymentMethodText
        )
        val activeAccounts = accounts.filter { !it.archived }.ifEmpty { accounts }
        val accountSummaryContext = if (paymentMethodText.isNotBlank()) {
            paymentMethodText
        } else {
            summaryText
        }
        val accountId = resolveScreenAccountId(
            packageName = accountRoutingPackage,
            summaryText = accountSummaryContext,
            paymentMethodText = paymentMethodText,
            accountHint = accountHint,
            routingCurrency = origCurrency,
            aliases = aliases,
            accounts = activeAccounts
        )

        val pkgLower = snapshot.packageName.lowercase(Locale.ROOT)
        val originPkgLower = originSourcePackage.lowercase(Locale.ROOT)
        val pendingPkgLower = pending.sourcePackage.lowercase(Locale.ROOT)
        val isTakeout = pending.isTakeout ||
            signal.isTakeout ||
            pkgLower in TAKEOUT_PACKAGES ||
            originPkgLower in TAKEOUT_PACKAGES ||
            pendingPkgLower in TAKEOUT_PACKAGES

        val summaryLines = summaryText.split('\n').filter { it.isNotBlank() }
        val cleanSummary = buildCleanClassificationSummary(summaryLines, signal.pageKind, snapshot.packageName)
        val extraCategoryHints = if (isTakeout) "外卖" else ""
        val categoryMerchant = normalizeTextForCategoryLookup(merchant)
        val categoryContext = normalizeTextForCategoryLookup(
            listOf(categoryMerchant, goodsDesc, cleanSummary, extraCategoryHints)
                .filter { it.isNotBlank() }
                .joinToString(" ")
        )
        val defaultCategory = if (isTakeout) "外卖" else "其他支出"
        val resolvedCategory = localRuleParser.resolveCategory(
            type = TransactionType.EXPENSE,
            merchant = categoryMerchant,
            fullText = categoryContext,
            ruleDefaultCategoryName = defaultCategory,
            categories = categories
        )
        val resolvedCategoryName = resolvedCategory?.name ?: defaultCategory

        val tagSourcePackage = when {
            isEcommerceOrDeliveryPackage(snapshot.packageName) -> snapshot.packageName
            isEcommerceOrDeliveryPackage(originSourcePackage) -> originSourcePackage
            isEcommerceOrDeliveryPackage(pending.sourcePackage) -> pending.sourcePackage
            else -> snapshot.packageName
        }

        val timestamp = snapshot.capturedAtMillis
        val dedupFingerprint = if (orderNo.isNotBlank()) {
            "ORDER:$orderNo"
        } else {
            "SCREEN:${snapshot.packageName}:${TransactionType.EXPENSE}:$origCurrency:$origAmountMicros:${timestamp / 60_000L}:$merchant"
        }

        val baseNote = buildCompactNote(
            goodsDesc = goodsDesc,
            merchant = merchant,
            paymentMethodText = paymentMethodText,
            orderNo = orderNo,
            isOrderDetail = signal.pageKind == ScreenPageKind.ORDER_DETAIL
        )
        val discountSuffix = if (pending.discountAmountMicros > 0L) {
            "已优惠${MoneyAmount.formatPlain(pending.discountAmountMicros)}"
        } else {
            ""
        }
        val note = when {
            discountSuffix.isBlank() -> baseNote
            baseNote.isBlank() -> discountSuffix
            baseNote.length + discountSuffix.length + 3 <= 140 -> "$baseNote · $discountSuffix"
            else -> baseNote
        }

        val tagFullText = buildAutoTagContextText(
            packageName = tagSourcePackage,
            merchant = merchant,
            rawMerchant = "",
            goodsDesc = goodsDesc,
            rawGoods = "",
            note = note,
            extraHints = if (isTakeout) listOf("外卖") else emptyList()
        )
        val autoTags = localRuleParser.inferAutoTags(
            sourcePackage = tagSourcePackage,
            merchant = merchant,
            fullText = tagFullText,
            categoryName = resolvedCategoryName,
            currency = origCurrency
        )

        val draft = ParsedBillDraft(
            type = TransactionType.EXPENSE,
            origAmountMicros = origAmountMicros,
            origCurrency = origCurrency,
            accountId = accountId,
            accountHint = accountHint,
            categoryId = resolvedCategory?.id,
            categoryName = resolvedCategoryName,
            merchant = merchant,
            note = note,
            timestamp = timestamp,
            confidence = 0.91f,
            parserUsed = "SCREEN_CHECKOUT_CONFIRMED",
            externalOrderNo = orderNo,
            manualAccountAmountMicros = null,
            tags = autoTags
        )

        return ScreenParseOutcome(
            pageKind = signal.pageKind,
            draft = draft,
            orderNo = orderNo,
            dedupFingerprint = dedupFingerprint,
            summaryText = summaryText,
            shouldFallbackToLlm = false,
            ignoredReason = ""
        )
    }

    fun parse(
        snapshot: ScreenSnapshot,
        aliases: List<AccountAliasEntity> = emptyList(),
        accounts: List<AccountEntity> = emptyList(),
        categories: List<CategoryEntity> = emptyList()
    ): ScreenParseOutcome {
        if (!isWatchedPackage(snapshot.packageName)) {
            return ScreenParseOutcome(pageKind = ScreenPageKind.UNKNOWN, draft = null)
        }
        if (isBlockedChatOrFeedWindow(snapshot.packageName, snapshot.className)) {
            return ScreenParseOutcome(
                pageKind = ScreenPageKind.UNKNOWN,
                draft = null,
                ignoredReason = "聊天或服务号对话框不触发"
            )
        }

        val rawNormalizedLines = normalizeLinesWithNodes(snapshot)
        if (rawNormalizedLines.isEmpty()) {
            return ScreenParseOutcome(pageKind = ScreenPageKind.UNKNOWN, draft = null)
        }
        val effectiveLines = selectEffectiveLinesForParse(snapshot, rawNormalizedLines)
        val pkgLower = snapshot.packageName.lowercase(Locale.ROOT)
        val normalizedLines = if (pkgLower in ECOMMERCE_AND_DELIVERY_PACKAGES) {
            truncateBottomRecommendationFeed(effectiveLines)
        } else {
            effectiveLines
        }
        val visibleLowerLines = selectVisibleLowerLines(snapshot, normalizedLines)
        val lines = normalizedLines.map { it.text }

        val fieldResult = extractFields(lines)
        val fields = fieldResult.fields
        val (pageKind, prepayReason) = classifyPageInternal(
            packageName = snapshot.packageName,
            className = snapshot.className,
            lines = lines,
            visibleLowerLines = visibleLowerLines,
            fields = fields,
            ignoredLineIndices = fieldResult.ignoredLineIndices
        )
        val summaryText = buildSummaryText(lines)
        val orderNo = extractOrderNo(fields)

        if (pageKind == ScreenPageKind.UNKNOWN && prepayReason == "聊天或服务号对话框不触发") {
            return ScreenParseOutcome(
                pageKind = ScreenPageKind.UNKNOWN,
                draft = null,
                orderNo = "",
                dedupFingerprint = "",
                summaryText = "",
                shouldFallbackToLlm = false,
                ignoredReason = prepayReason
            )
        }

        val lowerLines = lines.map { it.lowercase(Locale.ROOT) }
        val isWeChatRedPacket = isWeChatRedPacketDetail(
            packageName = snapshot.packageName,
            className = snapshot.className,
            lines = lines,
            lowerLines = lowerLines,
            fields = fields
        )
        if (isWeChatRedPacket && pageKind == ScreenPageKind.BILL_DETAIL) {
            return parseWeChatRedPacketDetail(
                snapshot = snapshot,
                lines = lines,
                lowerLines = lowerLines,
                normalizedLines = normalizedLines,
                fields = fields,
                ignoredLineIndices = fieldResult.ignoredLineIndices,
                summaryText = summaryText,
                orderNo = orderNo,
                aliases = aliases,
                accounts = accounts,
                categories = categories
            )
        }

        val isAlipayRedPacket = isAlipayRedPacketDetail(
            packageName = snapshot.packageName,
            className = snapshot.className,
            lines = lines,
            lowerLines = lowerLines,
            fields = fields
        )
        if (isAlipayRedPacket && pageKind == ScreenPageKind.BILL_DETAIL) {
            return parseAlipayRedPacketDetail(
                snapshot = snapshot,
                lines = lines,
                lowerLines = lowerLines,
                normalizedLines = normalizedLines,
                fields = fields,
                ignoredLineIndices = fieldResult.ignoredLineIndices,
                summaryText = summaryText,
                orderNo = orderNo,
                aliases = aliases,
                accounts = accounts,
                categories = categories
            )
        }

        val isQqRedPacket = isQqRedPacketDetail(
            packageName = snapshot.packageName,
            className = snapshot.className,
            lines = lines,
            lowerLines = lowerLines,
            fields = fields
        )
        if (isQqRedPacket && pageKind == ScreenPageKind.BILL_DETAIL) {
            return parseQqRedPacketDetail(
                snapshot = snapshot,
                lines = lines,
                lowerLines = lowerLines,
                normalizedLines = normalizedLines,
                fields = fields,
                ignoredLineIndices = fieldResult.ignoredLineIndices,
                summaryText = summaryText,
                orderNo = orderNo,
                aliases = aliases,
                accounts = accounts,
                categories = categories
            )
        }

        val isWeChatTransfer = isWeChatTransferDetailWindow(
            packageName = snapshot.packageName,
            className = snapshot.className,
            lines = lines,
            lowerLines = lowerLines,
            fields = fields,
            ignoredLineIndices = fieldResult.ignoredLineIndices
        )
        if (snapshot.packageName.equals(PKG_WECHAT, ignoreCase = true) &&
            pageKind == ScreenPageKind.BILL_DETAIL &&
            (isWeChatTransfer || isWeChatThirdPartyGroupTransfer(lines, lowerLines, fields))
        ) {
            val transferIgnoredReason = detectWeChatTransferIgnoredReason(lines, lowerLines, fields)
            if (transferIgnoredReason != null) {
                return ScreenParseOutcome(
                    pageKind = pageKind,
                    draft = null,
                    orderNo = orderNo,
                    dedupFingerprint = "",
                    summaryText = summaryText,
                    shouldFallbackToLlm = false,
                    ignoredReason = transferIgnoredReason
                )
            }
        }

        val ignoredStatus = detectIgnoredStatus(lines, fields)
        if (ignoredStatus != null) {
            return ScreenParseOutcome(
                pageKind = pageKind,
                draft = null,
                orderNo = orderNo,
                dedupFingerprint = "",
                summaryText = summaryText,
                shouldFallbackToLlm = false,
                ignoredReason = "交易状态为「$ignoredStatus」，不触发记账"
            )
        }

        if (pageKind == ScreenPageKind.UNKNOWN) {
            return ScreenParseOutcome(
                pageKind = ScreenPageKind.UNKNOWN,
                draft = null,
                orderNo = "",
                dedupFingerprint = "",
                summaryText = "",
                shouldFallbackToLlm = false,
                ignoredReason = prepayReason
            )
        }

        val resolvedAmount = resolveAmounts(
            lines = lines,
            normalizedLines = normalizedLines,
            fields = fields,
            ignoredLineIndices = fieldResult.ignoredLineIndices,
            screenHeightPx = snapshot.screenHeightPx,
            pageKind = pageKind,
            packageName = snapshot.packageName
        )
        if (resolvedAmount == null || resolvedAmount.origAmountMicros <= 0L) {
            val isExplicitZeroWithoutGiftCard = hasExplicitZeroCashPayment(lines, fields) &&
                extractStoredGiftCardPayment(lines, snapshot.packageName) == null
            return ScreenParseOutcome(
                pageKind = pageKind,
                draft = null,
                orderNo = orderNo,
                dedupFingerprint = if (orderNo.isNotBlank()) "ORDER:$orderNo" else "",
                summaryText = summaryText,
                shouldFallbackToLlm = !isExplicitZeroWithoutGiftCard,
                ignoredReason = if (isExplicitZeroWithoutGiftCard) "零元支付结果页无有效正金额，不触发记账" else ""
            )
        }

        val txType = inferTransactionType(lines, fields, resolvedAmount.dominantSign, pageKind)
        val explicitTimestamp = extractExplicitTransactionTimestamp(fields, lines, snapshot.capturedAtMillis)
        val timestamp = explicitTimestamp ?: snapshot.capturedAtMillis
        val hasExplicitTimestamp = explicitTimestamp != null
        val isPostFulfillmentReview = computeIsPostFulfillmentReview(
            pageKind = pageKind,
            lowerLines = lowerLines,
            visibleLowerLines = visibleLowerLines,
            fields = fields,
            hasExplicitTimestamp = hasExplicitTimestamp,
            timestampMillis = timestamp,
            capturedAtMillis = snapshot.capturedAtMillis
        )
        val rawPaymentMethod = sanitizePaymentMethodText(extractFirstFieldValue(fields, FieldKey.PAYMENT_METHOD))
        val channelAmountPaymentMethod = fields
            .firstOrNull {
                it.key == FieldKey.ACTUAL_AMOUNT &&
                    CHANNEL_AMOUNT_LABEL_TO_PAYMENT_METHOD.containsKey(it.rawLabel.trim().lowercase(Locale.ROOT))
            }
            ?.let { CHANNEL_AMOUNT_LABEL_TO_PAYMENT_METHOD[it.rawLabel.trim().lowercase(Locale.ROOT)] }
            .orEmpty()
        val basePaymentMethodText = rawPaymentMethod
            .ifBlank { channelAmountPaymentMethod }
            .ifBlank {
                if (pageKind == ScreenPageKind.PAY_SUCCESS) extractStandalonePaymentMethodLine(lines) else ""
            }
        val paymentMethodText = resolvePaymentMethodWithGiftCard(
            baseMethod = basePaymentMethodText,
            resolvedAmount = resolvedAmount
        )
        val accountRoutingPaymentMethod = paymentMethodText.ifBlank {
            if (isWeChatTransfer && txType == TransactionType.INCOME && hasWeChatTransferSelfReceivedCue(lowerLines)) {
                "微信零钱"
            } else {
                ""
            }
        }
        val accountHint = extractAccountHint(accountRoutingPaymentMethod, summaryText)

        var merchant: String
        var goodsDesc: String
        var rawGoodsForTags = ""
        var rawMerchantForTags = ""
        if (pageKind == ScreenPageKind.ORDER_DETAIL) {
            val orderInfo = extractOrderDetailMerchantAndGoods(lines, fields)
            merchant = orderInfo.merchant.ifBlank { resolveMerchant(lines, fields, txType, snapshot.packageName) }
            goodsDesc = cleanNonGenericGoodsSummary(orderInfo.goodsSummary.ifBlank { extractGoods(fields) })
        } else {
            val baseMerchant = resolveMerchant(lines, fields, txType, snapshot.packageName)
            val baseGoods = extractGoods(fields)
            rawGoodsForTags = baseGoods
            if ((snapshot.packageName.equals(PKG_WECHAT, ignoreCase = true) ||
                    snapshot.packageName.equals(PKG_ALIPAY, ignoreCase = true)) &&
                baseGoods.isNotBlank() &&
                isPlatformShellMerchant(baseMerchant)
            ) {
                rawMerchantForTags = baseMerchant
                val unpacked = unpackPlatformShellGoods(baseMerchant, baseGoods)
                merchant = unpacked.first
                goodsDesc = unpacked.second
            } else {
                merchant = baseMerchant
                goodsDesc = baseGoods
            }
            if (pkgLower in PHONE_WALLET_PACKAGES &&
                (merchant.isBlank() || isGenericWalletBrand(merchant))
            ) {
                merchant = localRuleParser.extractTransitCardName(summaryText)
                    ?: merchant.ifBlank { "公交卡" }
            }
            if (merchant.isNotBlank() &&
                isP2pPersonalCounterpartyToClear(
                    merchant = merchant,
                    lines = lines,
                    ignoredLineIndices = fieldResult.ignoredLineIndices
                )
            ) {
                merchant = ""
            }
        }

        val activeAccounts = accounts.filter { !it.archived }.ifEmpty { accounts }
        val routingCurrency = if (resolvedAmount.cnySettlementMicros != null) {
            CurrencyCatalog.DEFAULT_BASE_CURRENCY
        } else {
            resolvedAmount.origCurrency
        }
        val accountId = resolveScreenAccountId(
            packageName = snapshot.packageName,
            summaryText = summaryText,
            paymentMethodText = accountRoutingPaymentMethod,
            accountHint = accountHint,
            routingCurrency = routingCurrency,
            aliases = aliases,
            accounts = activeAccounts
        )

        val resolvedAccount = activeAccounts.firstOrNull { it.id == accountId }
        val manualAccountAmountMicros = if (
            resolvedAmount.cnySettlementMicros != null &&
            !resolvedAmount.origCurrency.equals(CurrencyCatalog.DEFAULT_BASE_CURRENCY, ignoreCase = true) &&
            (resolvedAccount == null ||
                resolvedAccount.currencyCode.equals(CurrencyCatalog.DEFAULT_BASE_CURRENCY, ignoreCase = true))
        ) {
            resolvedAmount.cnySettlementMicros
        } else {
            null
        }

        val isTaobaoTakeout = pkgLower == PKG_TAOBAO && hasTaobaoTakeoutCue(lines)
        val isJdTakeout = pkgLower == PKG_JD && hasTakeoutCue(snapshot.packageName, lines)
        val isTakeoutPage = pkgLower in TAKEOUT_PACKAGES || isTaobaoTakeout || isJdTakeout
        val defaultCat = when {
            txType == TransactionType.INCOME -> "其他收入"
            isTakeoutPage -> "外卖"
            else -> "其他支出"
        }
        val extraCategoryHints = buildList {
            if (isTakeoutPage) add("外卖")
            if (pkgLower in PHONE_WALLET_PACKAGES &&
                TRANSIT_VOUCHER_CUES.any { summaryText.contains(it, ignoreCase = true) }
            ) {
                add("地铁公交")
            }
        }
        val cleanSummary = buildCleanClassificationSummary(lines, pageKind, snapshot.packageName)
        val isWeChatRedPacketBill = pkgLower == PKG_WECHAT &&
            (merchant.contains("红包") ||
                goodsDesc.contains("红包") ||
                rawGoodsForTags.contains("红包") ||
                lines.take(8).any { it.contains("微信红包") || it.contains("群红包") }) &&
            !FULL_REFUND_STATUS_KEYWORDS.any { cleanSummary.contains(it, ignoreCase = true) }
        val resolvedCategory = if (isWeChatRedPacketBill) {
            val redPacketDefaultCat = if (txType == TransactionType.INCOME) "收到红包" else "红包礼金"
            localRuleParser.resolveCategory(
                type = txType,
                merchant = "微信红包",
                fullText = "微信红包 $goodsDesc".trim(),
                ruleDefaultCategoryName = redPacketDefaultCat,
                categories = categories
            )
        } else {
            val categoryMerchant = normalizeTextForCategoryLookup(merchant)
            val categoryContext = normalizeTextForCategoryLookup(
                listOf(categoryMerchant, goodsDesc, rawGoodsForTags, cleanSummary, extraCategoryHints.joinToString(" "))
                    .filter { it.isNotBlank() }
                    .joinToString(" ")
            )
            localRuleParser.resolveCategory(
                type = txType,
                merchant = categoryMerchant,
                fullText = categoryContext,
                ruleDefaultCategoryName = defaultCat,
                categories = categories
            )
        }
        val resolvedCategoryName = resolvedCategory?.name ?: if (isWeChatRedPacketBill) {
            if (txType == TransactionType.INCOME) "收到红包" else "红包礼金"
        } else {
            defaultCat
        }

        val note = buildCompactNote(
            goodsDesc = goodsDesc,
            merchant = merchant,
            paymentMethodText = paymentMethodText,
            orderNo = orderNo,
            isOrderDetail = pageKind == ScreenPageKind.ORDER_DETAIL
        )

        val autoTags = localRuleParser.inferAutoTags(
            sourcePackage = snapshot.packageName,
            merchant = merchant,
            fullText = buildAutoTagContextText(
                packageName = snapshot.packageName,
                merchant = merchant,
                rawMerchant = rawMerchantForTags,
                goodsDesc = goodsDesc,
                rawGoods = rawGoodsForTags,
                note = note,
                extraHints = extraCategoryHints
            ),
            categoryName = resolvedCategoryName,
            currency = resolvedAmount.origCurrency
        )

        val dedupFingerprint = if (orderNo.isNotBlank()) {
            "ORDER:$orderNo"
        } else {
            "SCREEN:${snapshot.packageName}:$txType:${resolvedAmount.origCurrency}:${resolvedAmount.origAmountMicros}:${timestamp / 60_000L}:$merchant"
        }

        val parserUsed = when (pageKind) {
            ScreenPageKind.BILL_DETAIL -> "SCREEN_BILL_DETAIL"
            ScreenPageKind.ORDER_DETAIL -> "SCREEN_ORDER_DETAIL"
            else -> "SCREEN_PAY_SUCCESS"
        }
        val confidence = when (pageKind) {
            ScreenPageKind.BILL_DETAIL -> 0.95f
            ScreenPageKind.ORDER_DETAIL -> 0.93f
            else -> 0.92f
        }

        val draft = ParsedBillDraft(
            type = txType,
            origAmountMicros = resolvedAmount.origAmountMicros,
            origCurrency = resolvedAmount.origCurrency,
            accountId = accountId,
            accountHint = accountHint,
            categoryId = resolvedCategory?.id,
            categoryName = resolvedCategoryName,
            merchant = merchant,
            note = note,
            timestamp = timestamp,
            confidence = confidence,
            parserUsed = parserUsed,
            externalOrderNo = orderNo,
            manualAccountAmountMicros = manualAccountAmountMicros,
            tags = autoTags
        )

        val discountAmountMicros = if (
            txType == TransactionType.EXPENSE &&
            resolvedAmount.cnySettlementMicros == null &&
            manualAccountAmountMicros == null
        ) {
            extractDiscountAmountMicros(lines, fields).coerceAtLeast(0L)
        } else {
            0L
        }

        return ScreenParseOutcome(
            pageKind = pageKind,
            draft = draft,
            orderNo = orderNo,
            dedupFingerprint = dedupFingerprint,
            summaryText = summaryText,
            shouldFallbackToLlm = false,
            ignoredReason = "",
            hasExplicitTimestamp = hasExplicitTimestamp,
            isPostFulfillmentReview = isPostFulfillmentReview,
            discountAmountMicros = discountAmountMicros
        )
    }

    private fun isUnopenedWeChatRedPacketWindow(
        packageName: String,
        className: String,
        lines: List<String>,
        lowerLines: List<String>
    ): Boolean {
        if (!packageName.equals(PKG_WECHAT, ignoreCase = true)) return false
        val lowerCls = className.trim().lowercase(Locale.ROOT)
        if (WECHAT_RED_PACKET_UNOPENED_CLASSES.any { lowerCls.contains(it) }) return true
        return hasUnopenedRedPacketButton(lines) && lowerLines.any { line ->
            line.contains("红包") || line.contains("恭喜发财") || line.contains("大吉大利")
        }
    }

    private fun hasUnopenedRedPacketButton(lines: List<String>): Boolean =
        lines.any { line ->
            val trimmed = line.trim()
            trimmed == "開" || trimmed == "开"
        }

    private fun isWeChatTransferDetailWindow(
        packageName: String,
        className: String,
        lines: List<String>,
        lowerLines: List<String>,
        fields: List<ExtractedField>,
        ignoredLineIndices: Set<Int>
    ): Boolean {
        if (!packageName.equals(PKG_WECHAT, ignoreCase = true)) return false
        if (isBlockedChatOrFeedWindow(packageName, className)) return false
        val lowerJoined = lowerLines.joinToString("\n")
        if (CHAT_STRONG_MARKERS.any { lowerJoined.contains(it) }) return false
        if (lowerLines.contains("表情") && lowerLines.contains("发送")) return false
        if (lowerLines.contains("通讯录") && lowerLines.contains("发现")) return false

        val lowerCls = className.trim().lowercase(Locale.ROOT)
        val hasTransferTime = fields.any {
            it.key == FieldKey.TIME && it.rawLabel.contains("转账时间")
        } || lowerLines.any { it == "转账时间" || it.startsWith("转账时间") }
        val hasReceiptTime = fields.any {
            it.key == FieldKey.TIME && (it.rawLabel.contains("收款时间") || it.rawLabel.contains("收钱时间"))
        } || lowerLines.any { it.startsWith("收款时间") || it.startsWith("收钱时间") }
        val hasDetailHeader = lowerLines.any { line ->
            DETAIL_HEADER_KEYWORDS.any { line == it || line.startsWith("$it ") || line.startsWith("$it·") }
        }
        val hasTransferStatus = hasWeChatTransferStatusCue(lines, lowerLines)
        val hasDoneButton = lowerLines.any { it == "完成" || it == "done" }

        if (lowerCls.contains("remittancedetailui")) {
            return hasTransferTime || hasReceiptTime || hasTransferStatus || hasDetailHeader ||
                hasAnyPositiveAmountLine(lines, fields, ignoredLineIndices)
        }
        if (lowerCls.contains("remittanceresui")) {
            // 保留精简收款结果页（如“已收款 + 已存入零钱 + ¥88.00 + 完成”）归类为 PAY_SUCCESS
            if (hasDoneButton && !hasTransferTime && !hasReceiptTime && !hasDetailHeader) {
                return false
            }
            return hasTransferTime || hasReceiptTime || hasTransferStatus || hasDetailHeader
        }

        // 类名退化为空或通用容器时：严防聊天多气泡流与常规账单 WebView 误入
        if (lowerCls.contains("luckymoney") || lowerCls.contains("mmwebviewui") || lowerCls.contains("walletorderinfo")) {
            return false
        }
        val hasServiceBottomMenu = (lowerLines.contains("我的账单") && lowerLines.contains("支付服务")) ||
            (lowerLines.contains("我的账单") && lowerLines.contains("更多服务")) ||
            (lowerLines.contains("账单") && lowerLines.contains("支付服务"))
        if (hasServiceBottomMenu) return false
        if (CARD_JUMP_DETAIL_BUTTONS.any { btn -> lowerLines.any { it == btn || it.contains(btn) } }) return false
        if (lowerLines.any { it.contains("微信红包") } && lowerLines.any { it.contains("微信转账") }) return false
        if (lowerLines.count { it.contains("微信转账") } >= 2) return false

        val timeFieldValueLines = fields.asSequence().filter { it.key == FieldKey.TIME }.map { it.lineIndex }.toSet()
        val chatTimeDividerCount = lowerLines.withIndex().count { (idx, line) ->
            idx !in timeFieldValueLines && CHAT_TIME_DIVIDER_REGEX.matches(line)
        }
        if (chatTimeDividerCount >= 2) return false

        return hasTransferTime &&
            hasTransferStatus &&
            hasAnyPositiveAmountLine(lines, fields, ignoredLineIndices)
    }

    private fun hasWeChatTransferStatusCue(lines: List<String>, lowerLines: List<String>): Boolean {
        if (hasNamedCounterpartyReceivedOrPending(lines)) return true
        return lowerLines.any { line ->
            WECHAT_TRANSFER_STATUS_CUES.any { cue -> line.contains(cue) }
        }
    }

    private fun hasWeChatTransferSelfReceivedCue(lowerLines: List<String>): Boolean =
        lowerLines.any { line ->
            line.contains("你已收款") ||
                line.contains("你已收钱") ||
                line.contains("您已收款") ||
                line.contains("您已收钱") ||
                line.contains("我已收款") ||
                line.contains("我已收钱") ||
                line.contains("已存入零钱")
        }

    private fun isWeChatThirdPartyGroupTransfer(
        lines: List<String>,
        lowerLines: List<String>,
        fields: List<ExtractedField>
    ): Boolean {
        if (hasWeChatTransferSelfReceivedCue(lowerLines)) return false

        for (rawLine in lines.take(12)) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            val match = WECHAT_THIRD_PARTY_INITIATED_TRANSFER_REGEX.matchEntire(line) ?: continue
            val sender = match.groupValues.getOrNull(1)?.trim().orEmpty()
            val receiver = match.groupValues.getOrNull(2)?.trim().orEmpty()
            if (sender.isNotEmpty() &&
                receiver.isNotEmpty() &&
                sender !in WECHAT_TRANSFER_SELF_SUBJECTS &&
                receiver !in WECHAT_TRANSFER_SELF_SUBJECTS
            ) {
                return true
            }
        }

        val statusVal = extractFirstFieldValue(fields, FieldKey.STATUS).lowercase(Locale.ROOT)
        val hasThirdPartyStatusCue = WECHAT_THIRD_PARTY_TRANSFER_STATUS_CUES.any { cue ->
            statusVal.contains(cue) || lowerLines.take(14).any { it.contains(cue) }
        }
        if (!hasThirdPartyStatusCue) return false

        val hasSelfOutgoingAnchor = WECHAT_TRANSFER_SELF_OUTGOING_ANCHORS.any { anchor ->
            lowerLines.any { it.contains(anchor) }
        }
        return !hasSelfOutgoingAnchor
    }

    private fun detectWeChatTransferIgnoredReason(
        lines: List<String>,
        lowerLines: List<String>,
        fields: List<ExtractedField>
    ): String? {
        if (isWeChatThirdPartyGroupTransfer(lines, lowerLines, fields)) {
            return "非本人收付款的微信群转账，不触发记账"
        }
        val statusVal = extractFirstFieldValue(fields, FieldKey.STATUS).lowercase(Locale.ROOT)
        val hasExpiredOrReturned = WECHAT_TRANSFER_EXPIRED_OR_RETURNED_MARKERS.any { kw ->
            statusVal.contains(kw)
        } || lowerLines.take(12).any { line ->
            !IGNORED_HELP_EXCLUSIONS.any { line.contains(it) } &&
                !line.contains("将退还") &&
                line.length <= 40 &&
                WECHAT_TRANSFER_EXPIRED_OR_RETURNED_MARKERS.any { kw -> line.contains(kw) }
        }
        if (hasExpiredOrReturned) {
            return "转账已退还或已过期，不触发记账"
        }

        val hasSelfReceived = hasWeChatTransferSelfReceivedCue(lowerLines)
        val hasCounterpartyReceivedOrPending = hasNamedCounterpartyReceivedOrPending(lines) ||
            COUNTERPARTY_RECEIVED_KEYWORDS.any { kw ->
                lowerLines.any { it.contains(kw) }
            }
        if (!hasSelfReceived && !hasCounterpartyReceivedOrPending) {
            val hasPendingReceiverCue = lowerLines.any { line ->
                line.contains("待你收款") ||
                    line.contains("待你确认收款") ||
                    line.contains("待你收钱") ||
                    line.contains("待你确认收钱") ||
                    line.contains("待您收款") ||
                    line.contains("待您确认收款") ||
                    line.contains("将退还给对方") ||
                    line.contains("退还给对方") ||
                    line == "立即退还" ||
                    line == "确认收款" ||
                    line == "确认收钱" ||
                    line == "立即收款"
            }
            if (hasPendingReceiverCue) {
                return "待确认收款，尚未入账"
            }
        }
        return null
    }

    private fun isWeChatRedPacketDetailClass(lowerCls: String): Boolean {
        if (lowerCls.isEmpty()) return false
        if (WECHAT_RED_PACKET_UNOPENED_CLASSES.any { lowerCls.contains(it) }) return false
        return WECHAT_RED_PACKET_DETAIL_CLASSES.any { lowerCls.contains(it) } ||
            (lowerCls.contains("luckymoney") && lowerCls.contains("detail"))
    }

    private fun isWeChatRedPacketDepositLine(lowerLine: String): Boolean {
        if (lowerLine.contains("收款后存入零钱")) return false
        return WECHAT_RED_PACKET_DEPOSIT_CUES.any { lowerLine.contains(it) }
    }

    private fun isWeChatRedPacketDetail(
        packageName: String,
        className: String,
        lines: List<String>,
        lowerLines: List<String>,
        fields: List<ExtractedField>
    ): Boolean {
        if (!packageName.equals(PKG_WECHAT, ignoreCase = true)) return false
        if (isBlockedChatOrFeedWindow(packageName, className)) return false
        val lowerCls = className.trim().lowercase(Locale.ROOT)
        if (WECHAT_RED_PACKET_UNOPENED_CLASSES.any { lowerCls.contains(it) }) return false

        val lowerJoined = lowerLines.joinToString("\n")
        if (CHAT_STRONG_MARKERS.any { lowerJoined.contains(it) }) return false
        if (lowerLines.contains("表情") && lowerLines.contains("发送")) return false
        if (lowerLines.contains("通讯录") && lowerLines.contains("发现")) return false

        if (isWeChatRedPacketDetailClass(lowerCls)) {
            return true
        }

        if (lowerCls.contains("remittance") || lowerCls.contains("mmwebviewui") || lowerCls.contains("walletorderinfo")) {
            return false
        }
        val hasBillOrderNoOrServiceFooter = fields.any { it.key == FieldKey.ORDER_NO } ||
            lowerLines.any { it.contains("本服务由财付通提供") || it.contains("账单服务") || it.contains("交易单号") }
        if (hasBillOrderNoOrServiceFooter) return false

        val hasServiceBottomMenu = (lowerLines.contains("我的账单") && lowerLines.contains("支付服务")) ||
            (lowerLines.contains("我的账单") && lowerLines.contains("更多服务")) ||
            (lowerLines.contains("账单") && lowerLines.contains("支付服务"))
        if (hasServiceBottomMenu) return false
        if (lowerLines.any { it.contains("微信转账") }) return false
        if (CARD_JUMP_DETAIL_BUTTONS.any { btn -> lowerLines.any { it == btn || it.contains(btn) } }) return false

        val hasDepositLine = lowerLines.any { isWeChatRedPacketDepositLine(it) }
        val hasDepositedWithRedPacketCue = hasDepositLine &&
            lowerLines.any { line ->
                line.contains("红包") || line.contains("恭喜发财") || line.contains("大吉大利") ||
                    line.contains("手气最佳") || line.contains("拼手气") || line.contains("已领取") ||
                    line.contains("被抢光") || line.contains("被领完")
            }
        val hasRedPacketExclusiveCue = lowerLines.any { line ->
            RED_PACKET_DETAIL_EXCLUSIVE_CUES.any { line.contains(it) }
        }
        return hasDepositedWithRedPacketCue ||
            lines.any { line ->
                RED_PACKET_PROGRESS_REGEX.containsMatchIn(line) ||
                    RED_PACKET_COUNT_TOTAL_REGEX.containsMatchIn(line) ||
                    RED_PACKET_GROUP_SUMMARY_REGEX.containsMatchIn(line) ||
                    line.contains("未领取的红包")
            } ||
            (lines.any { RED_PACKET_TOTAL_COUNT_REGEX.containsMatchIn(it) } &&
                (hasRedPacketExclusiveCue || hasDepositLine))
    }

    private fun hasSubstantiveWeChatRedPacketDetailContent(
        lines: List<String>,
        lowerLines: List<String>,
        fields: List<ExtractedField>,
        ignoredLineIndices: Set<Int>
    ): Boolean {
        if (lowerLines.any { isWeChatRedPacketDepositLine(it) }) return true
        if (lowerLines.any { line -> WECHAT_RED_PACKET_EXPIRED_OR_MISSED_MARKERS.any { line.contains(it) } }) return true
        if (lowerLines.any { line -> WECHAT_RED_PACKET_SELF_SENT_CUES.any { line.contains(it) } }) return true
        if (lowerLines.any { it.contains("手气最佳") }) return true
        if (lines.any {
                RED_PACKET_PROGRESS_REGEX.containsMatchIn(it) ||
                    RED_PACKET_COUNT_TOTAL_REGEX.containsMatchIn(it) ||
                    RED_PACKET_GROUP_SUMMARY_REGEX.containsMatchIn(it)
            }
        ) {
            return true
        }
        return hasAnyPositiveAmountLine(lines, fields, ignoredLineIndices)
    }

    private fun parseWeChatRedPacketDetail(
        snapshot: ScreenSnapshot,
        lines: List<String>,
        lowerLines: List<String>,
        normalizedLines: List<NormalizedLine>,
        fields: List<ExtractedField>,
        ignoredLineIndices: Set<Int>,
        summaryText: String,
        orderNo: String,
        aliases: List<AccountAliasEntity>,
        accounts: List<AccountEntity>,
        categories: List<CategoryEntity>
    ): ScreenParseOutcome {
        if (hasUnopenedRedPacketButton(lines)) {
            return ScreenParseOutcome(
                pageKind = ScreenPageKind.UNKNOWN,
                draft = null,
                orderNo = orderNo,
                dedupFingerprint = "",
                summaryText = summaryText,
                shouldFallbackToLlm = false,
                ignoredReason = "未拆开的微信红包封面，不触发记账"
            )
        }

        val depositIdx = lowerLines.indexOfFirst { isWeChatRedPacketDepositLine(it) }
        val hasDepositedToChange = depositIdx >= 0
        val packetCount = extractWeChatRedPacketCount(lines, fields)
        val isSingleRedPacket = packetCount == 1
        val hasSelfSentCue = lowerLines.any { line ->
            WECHAT_RED_PACKET_SELF_SENT_CUES.any { line.contains(it) }
        } || fields.any {
            it.key == FieldKey.TIME && (it.rawLabel.contains("发出时间") || it.rawLabel.contains("发红包时间"))
        }
        val hasExpiredOrMissed = lowerLines.any { line ->
            WECHAT_RED_PACKET_EXPIRED_OR_MISSED_MARKERS.any { line.contains(it) }
        }

        val txType: String
        val amountMicros: Long?
        val merchant: String
        val goodsDesc: String
        val rawPaymentMethod = sanitizePaymentMethodText(extractFirstFieldValue(fields, FieldKey.PAYMENT_METHOD))
        val accountRoutingPaymentMethod: String

        if (hasDepositedToChange) {
            txType = TransactionType.INCOME
            amountMicros = extractReceivedWeChatRedPacketAmountMicros(lines, lowerLines, normalizedLines)
            val senderName = extractRedPacketSender(lines, maxScanLines = if (depositIdx > 0) depositIdx else 18)
            merchant = senderName.ifBlank { "微信红包" }
            goodsDesc = ""
            accountRoutingPaymentMethod = rawPaymentMethod.ifBlank { "微信零钱" }
        } else {
            if (hasExpiredOrMissed) {
                return ScreenParseOutcome(
                    pageKind = ScreenPageKind.BILL_DETAIL,
                    draft = null,
                    orderNo = orderNo,
                    dedupFingerprint = "",
                    summaryText = summaryText,
                    shouldFallbackToLlm = false,
                    ignoredReason = "红包已领完或已失效，不触发记账"
                )
            }
            if (!isSingleRedPacket && !hasSelfSentCue) {
                return ScreenParseOutcome(
                    pageKind = ScreenPageKind.BILL_DETAIL,
                    draft = null,
                    orderNo = orderNo,
                    dedupFingerprint = "",
                    summaryText = summaryText,
                    shouldFallbackToLlm = false,
                    ignoredReason = "群红包未领取且无法确认是否为本人发出，不自动记账"
                )
            }
            txType = TransactionType.EXPENSE
            amountMicros = extractSentRedPacketAmountMicros(lines, normalizedLines, fields, ignoredLineIndices)
            merchant = "微信红包"
            goodsDesc = extractGoods(fields)
            accountRoutingPaymentMethod = rawPaymentMethod
        }

        if (amountMicros == null || amountMicros <= 0L) {
            return ScreenParseOutcome(
                pageKind = ScreenPageKind.BILL_DETAIL,
                draft = null,
                orderNo = orderNo,
                dedupFingerprint = if (orderNo.isNotBlank()) "ORDER:$orderNo" else "",
                summaryText = summaryText,
                shouldFallbackToLlm = true,
                ignoredReason = ""
            )
        }

        val classificationMerchant = "微信红包"
        val origCurrency = CurrencyCatalog.DEFAULT_BASE_CURRENCY
        val timestamp = extractRedPacketTimestamp(
            fields = fields,
            lines = lines,
            preferredAmountMicros = if (txType == TransactionType.INCOME) amountMicros else null,
            fallbackMillis = snapshot.capturedAtMillis
        )
        val accountHint = extractAccountHint(accountRoutingPaymentMethod, summaryText)
        val activeAccounts = accounts.filter { !it.archived }.ifEmpty { accounts }
        val accountId = resolveScreenAccountId(
            packageName = snapshot.packageName,
            summaryText = summaryText,
            paymentMethodText = accountRoutingPaymentMethod,
            accountHint = accountHint,
            routingCurrency = origCurrency,
            aliases = aliases,
            accounts = activeAccounts
        )

        val preferredDefaultCat = if (txType == TransactionType.INCOME) "收到红包" else "红包礼金"
        val cleanSummary = buildCleanClassificationSummary(lines, ScreenPageKind.BILL_DETAIL, snapshot.packageName)
        val categoryContext = listOf(classificationMerchant, goodsDesc)
            .filter { it.isNotBlank() }
            .joinToString(" ")
        val resolvedCategory = localRuleParser.resolveCategory(
            type = txType,
            merchant = classificationMerchant,
            fullText = categoryContext,
            ruleDefaultCategoryName = preferredDefaultCat,
            categories = categories
        )
        val resolvedCategoryName = resolvedCategory?.name ?: preferredDefaultCat

        val note = buildCompactNote(
            goodsDesc = goodsDesc,
            merchant = merchant,
            paymentMethodText = rawPaymentMethod,
            orderNo = orderNo,
            isOrderDetail = false
        )

        val autoTags = localRuleParser.inferAutoTags(
            sourcePackage = snapshot.packageName,
            merchant = classificationMerchant,
            fullText = listOf(classificationMerchant, goodsDesc).filter { it.isNotBlank() }.distinct().joinToString(" "),
            categoryName = resolvedCategoryName,
            currency = origCurrency
        )

        val dedupFingerprint = if (orderNo.isNotBlank()) {
            "ORDER:$orderNo"
        } else {
            "SCREEN:${snapshot.packageName}:$txType:$origCurrency:$amountMicros:${timestamp / 60_000L}:$merchant"
        }

        val draft = ParsedBillDraft(
            type = txType,
            origAmountMicros = amountMicros,
            origCurrency = origCurrency,
            accountId = accountId,
            accountHint = accountHint,
            categoryId = resolvedCategory?.id,
            categoryName = resolvedCategoryName,
            merchant = merchant,
            note = note,
            timestamp = timestamp,
            confidence = 0.95f,
            parserUsed = "SCREEN_BILL_DETAIL",
            externalOrderNo = orderNo,
            manualAccountAmountMicros = null,
            tags = autoTags
        )

        return ScreenParseOutcome(
            pageKind = ScreenPageKind.BILL_DETAIL,
            draft = draft,
            orderNo = orderNo,
            dedupFingerprint = dedupFingerprint,
            summaryText = summaryText,
            shouldFallbackToLlm = false,
            ignoredReason = ""
        )
    }

    private fun hasFormalAlipayBillAnchors(
        className: String,
        lowerLines: List<String>,
        fields: List<ExtractedField>
    ): Boolean {
        val lowerCls = className.trim().lowercase(Locale.ROOT)
        if (lowerCls.contains("billdetail") || lowerCls.contains("bill.detail")) return true
        if (fields.any { it.key == FieldKey.ORDER_NO || it.key == FieldKey.PAYMENT_METHOD }) return true
        return lowerLines.any { line ->
            DETAIL_HEADER_KEYWORDS.any { line == it || line.startsWith("$it ") || line.startsWith("$it·") } ||
                DETAIL_ANCHOR_MARKERS.any { marker -> line.contains(marker) } ||
                ALIPAY_FORMAL_BILL_ANCHORS.any { anchor -> line.contains(anchor) }
        }
    }

    private fun isAlipayRedPacketDepositLine(lowerLine: String): Boolean {
        if (lowerLine.contains('?') || lowerLine.contains('？')) return false
        if (ALIPAY_RED_PACKET_DEPOSIT_EXCLUSIONS.any { lowerLine.contains(it) }) return false
        return ALIPAY_RED_PACKET_DEPOSIT_CUES.any { lowerLine.contains(it) }
    }

    private fun isUnopenedAlipayRedPacketWindow(
        packageName: String,
        className: String,
        lines: List<String>,
        lowerLines: List<String>,
        fields: List<ExtractedField> = emptyList()
    ): Boolean {
        if (!packageName.equals(PKG_ALIPAY, ignoreCase = true)) return false
        if (hasFormalAlipayBillAnchors(className, lowerLines, fields)) return false
        if (lowerLines.any { isAlipayRedPacketDepositLine(it) }) return false

        val hasRedPacketContext = lowerLines.any { line ->
            line.contains("红包") || line.contains("口令") || line.contains("恭喜发财") || line.contains("大吉大利")
        }
        if (!hasRedPacketContext) return false

        val hasUnopenedAction = hasUnopenedRedPacketButton(lines) || lowerLines.any { line ->
            val trimmed = line.trim()
            trimmed == "拆" ||
                ALIPAY_RED_PACKET_UNOPENED_MARKERS.any { marker -> trimmed.contains(marker) }
        }
        if (hasUnopenedAction) return true

        if (lowerLines.any { line ->
                ALIPAY_RED_PACKET_SEND_PREP_STRONG_MARKERS.any { marker -> line.contains(marker) }
            }
        ) {
            return true
        }

        val hasClaimOrSentDetailCue = hasAlipayRedPacketSelfSentCue(lowerLines, fields) ||
            lines.any { line ->
                RED_PACKET_PROGRESS_REGEX.containsMatchIn(line) ||
                    RED_PACKET_COUNT_TOTAL_REGEX.containsMatchIn(line) ||
                    RED_PACKET_GROUP_SUMMARY_REGEX.containsMatchIn(line)
            }
        if (hasClaimOrSentDetailCue) return false

        return lowerLines.any { line ->
            ALIPAY_RED_PACKET_SEND_PREP_SOFT_MARKERS.any { marker -> line.contains(marker) }
        }
    }

    private fun hasAlipayRedPacketSelfSentCue(
        lowerLines: List<String>,
        fields: List<ExtractedField>
    ): Boolean {
        if (fields.any {
                it.key == FieldKey.TIME && (it.rawLabel.contains("发出时间") || it.rawLabel.contains("发红包时间"))
            }
        ) {
            return true
        }
        return lowerLines.any { rawLine ->
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty() ||
                trimmed.contains("答谢") ||
                trimmed.contains("未被领") ||
                trimmed.contains("自动到账") ||
                trimmed.contains("记录")
            ) {
                false
            } else {
                trimmed == "我的红包" ||
                    ALIPAY_RED_PACKET_SELF_SENT_CUES.any { cue -> trimmed.contains(cue) }
            }
        }
    }

    private fun isAlipayMarketingRedPacketPage(
        packageName: String,
        className: String,
        lowerLines: List<String>,
        fields: List<ExtractedField>
    ): Boolean {
        if (!packageName.equals(PKG_ALIPAY, ignoreCase = true)) return false
        if (hasFormalAlipayBillAnchors(className, lowerLines, fields)) return false
        if (lowerLines.any { isAlipayRedPacketDepositLine(it) }) return false
        val hasRealPayResult = lowerLines.take(12).any { line ->
            line == "支付成功" || line == "付款成功" || line == "交易成功" || line == "免密支付成功"
        }
        if (hasRealPayResult) return false
        return lowerLines.any { line ->
            ALIPAY_RED_PACKET_MARKETING_MARKERS.any { marker -> line.contains(marker) }
        }
    }

    private fun isAlipayRedPacketDetail(
        packageName: String,
        className: String,
        lines: List<String>,
        lowerLines: List<String>,
        fields: List<ExtractedField>
    ): Boolean {
        if (!packageName.equals(PKG_ALIPAY, ignoreCase = true)) return false
        if (isBlockedChatOrFeedWindow(packageName, className)) return false

        val lowerJoined = lowerLines.joinToString("\n")
        if (CHAT_STRONG_MARKERS.any { lowerJoined.contains(it) }) return false
        if (lowerLines.contains("表情") && lowerLines.contains("发送")) return false
        if (lowerLines.contains("首页") && lowerLines.contains("理财") && lowerLines.contains("我的")) return false
        if (ALIPAY_FEED_CARD_MARKERS.any { marker -> lowerLines.any { it.contains(marker) } }) return false
        if (CARD_JUMP_DETAIL_BUTTONS.any { btn -> lowerLines.any { it == btn || it.contains(btn) } }) return false

        if (hasFormalAlipayBillAnchors(className, lowerLines, fields)) return false
        if (isUnopenedAlipayRedPacketWindow(packageName, className, lines, lowerLines, fields)) return false
        if (isAlipayMarketingRedPacketPage(packageName, className, lowerLines, fields)) return false

        val hasDepositLine = lowerLines.any { isAlipayRedPacketDepositLine(it) }
        val hasOwnerTitle = hasRedPacketOwnerTitle(lines)
        val hasRedPacketKeyword = lowerLines.any { line ->
            line.contains("红包") || line.contains("恭喜发财") || line.contains("大吉大利") ||
                line.contains("手气最佳") || line.contains("拼手气")
        }
        if (hasDepositLine && (hasRedPacketKeyword || hasOwnerTitle)) {
            return true
        }

        // 无本人入账行时，拦截聊天红包消息气泡（排除详情页底部的「查看红包记录」「查看红包详情」）
        if (lowerLines.any { line ->
                CHAT_BUBBLE_MARKERS.any { marker ->
                    marker != "恭喜发财" && marker != "大吉大利" && matchesChatBubbleMarker(line, marker)
                }
            }
        ) {
            return false
        }

        val hasProgressOrSummary = lines.any { line ->
            RED_PACKET_PROGRESS_REGEX.containsMatchIn(line) ||
                RED_PACKET_COUNT_TOTAL_REGEX.containsMatchIn(line) ||
                RED_PACKET_GROUP_SUMMARY_REGEX.containsMatchIn(line)
        }
        val hasDetailFooterOrExclusive = lowerLines.any { line ->
            ALIPAY_RED_PACKET_DETAIL_EXCLUSIVE_CUES.any { line.contains(it) }
        }
        if (hasProgressOrSummary && (hasRedPacketKeyword || hasOwnerTitle || hasDetailFooterOrExclusive)) {
            return true
        }

        val hasExpiredOrMissed = lowerLines.any { line ->
            ALIPAY_RED_PACKET_EXPIRED_OR_MISSED_MARKERS.any { line.contains(it) }
        }
        if (hasExpiredOrMissed && (
                hasOwnerTitle ||
                    hasDetailFooterOrExclusive ||
                    lowerLines.any {
                        it.contains("手慢了") ||
                            it.contains("红包派完了") ||
                            it.contains("超过24小时") ||
                            it.contains("口令红包")
                    }
                )
        ) {
            return true
        }

        val hasExhausted = lowerLines.any { line ->
            ALIPAY_RED_PACKET_EXHAUSTED_MARKERS.any { line.contains(it) }
        }
        if (hasExhausted && (hasOwnerTitle || hasDetailFooterOrExclusive)) {
            return true
        }

        if (hasAlipayRedPacketSelfSentCue(lowerLines, fields) && (
                hasOwnerTitle ||
                    hasDetailFooterOrExclusive ||
                    lowerLines.any { it.contains("口令红包") || it.contains("个红包") }
                )
        ) {
            return true
        }

        if ((hasOwnerTitle || lowerLines.any { it.contains("红包答谢") }) && hasDetailFooterOrExclusive) {
            return true
        }

        return lines.any { RED_PACKET_TOTAL_COUNT_REGEX.containsMatchIn(it) } &&
            (hasDetailFooterOrExclusive || hasOwnerTitle)
    }

    private fun hasSubstantiveAlipayRedPacketDetailContent(
        lines: List<String>,
        lowerLines: List<String>,
        fields: List<ExtractedField>,
        ignoredLineIndices: Set<Int>
    ): Boolean {
        if (lowerLines.any { isAlipayRedPacketDepositLine(it) }) return true
        if (lowerLines.any { line -> ALIPAY_RED_PACKET_EXPIRED_OR_MISSED_MARKERS.any { line.contains(it) } }) return true
        if (lowerLines.any { line -> ALIPAY_RED_PACKET_EXHAUSTED_MARKERS.any { line.contains(it) } }) return true
        if (hasAlipayRedPacketSelfSentCue(lowerLines, fields)) return true
        if (lowerLines.any { it.contains("手气最佳") }) return true
        if (lines.any {
                RED_PACKET_PROGRESS_REGEX.containsMatchIn(it) ||
                    RED_PACKET_COUNT_TOTAL_REGEX.containsMatchIn(it) ||
                    RED_PACKET_GROUP_SUMMARY_REGEX.containsMatchIn(it)
            }
        ) {
            return true
        }
        return hasAnyPositiveAmountLine(lines, fields, ignoredLineIndices)
    }

    private fun parseAlipayRedPacketDetail(
        snapshot: ScreenSnapshot,
        lines: List<String>,
        lowerLines: List<String>,
        normalizedLines: List<NormalizedLine>,
        fields: List<ExtractedField>,
        ignoredLineIndices: Set<Int>,
        summaryText: String,
        orderNo: String,
        aliases: List<AccountAliasEntity>,
        accounts: List<AccountEntity>,
        categories: List<CategoryEntity>
    ): ScreenParseOutcome {
        if (isUnopenedAlipayRedPacketWindow(snapshot.packageName, snapshot.className, lines, lowerLines, fields)) {
            return ScreenParseOutcome(
                pageKind = ScreenPageKind.UNKNOWN,
                draft = null,
                orderNo = orderNo,
                dedupFingerprint = "",
                summaryText = summaryText,
                shouldFallbackToLlm = false,
                ignoredReason = "未拆开或发红包准备弹窗，不触发记账"
            )
        }

        val depositIdx = lowerLines.indexOfFirst { isAlipayRedPacketDepositLine(it) }
        val hasDepositedToAlipay = depositIdx >= 0
        val rawPaymentMethod = sanitizePaymentMethodText(extractFirstFieldValue(fields, FieldKey.PAYMENT_METHOD))

        val txType: String
        val amountMicros: Long?
        val merchant: String
        val goodsDesc: String
        val accountRoutingPaymentMethod: String

        if (hasDepositedToAlipay) {
            txType = TransactionType.INCOME
            amountMicros = extractReceivedRedPacketAmountMicros(
                lines = lines,
                normalizedLines = normalizedLines,
                depositIdx = depositIdx,
                depositCues = ALIPAY_RED_PACKET_DEPOSIT_CUES
            )
            val senderName = extractRedPacketSender(lines, maxScanLines = if (depositIdx > 0) depositIdx else 18)
            merchant = senderName.ifBlank { "支付宝红包" }
            goodsDesc = ""
            val depositLine = lowerLines[depositIdx]
            val defaultAccountMethod = if (depositLine.contains("余额宝")) "余额宝" else "支付宝余额"
            accountRoutingPaymentMethod = rawPaymentMethod.ifBlank { defaultAccountMethod }
        } else {
            val hasExpiredOrMissed = lowerLines.any { line ->
                ALIPAY_RED_PACKET_EXPIRED_OR_MISSED_MARKERS.any { line.contains(it) }
            }
            if (hasExpiredOrMissed) {
                return ScreenParseOutcome(
                    pageKind = ScreenPageKind.BILL_DETAIL,
                    draft = null,
                    orderNo = orderNo,
                    dedupFingerprint = "",
                    summaryText = summaryText,
                    shouldFallbackToLlm = false,
                    ignoredReason = "支付宝红包已领完或已过期，不触发记账"
                )
            }

            val otherPersonSender = extractRedPacketSender(lines)
            if (otherPersonSender.isNotBlank()) {
                return ScreenParseOutcome(
                    pageKind = ScreenPageKind.BILL_DETAIL,
                    draft = null,
                    orderNo = orderNo,
                    dedupFingerprint = "",
                    summaryText = summaryText,
                    shouldFallbackToLlm = false,
                    ignoredReason = "他人支付宝红包未领取，不触发记账"
                )
            }

            val hasThankYouSection = lowerLines.any { line ->
                line.contains("红包答谢") || line.contains("答谢红包")
            }
            val hasSelfSentCue = hasAlipayRedPacketSelfSentCue(lowerLines, fields)
            if (hasThankYouSection || !hasSelfSentCue) {
                val hasExhaustedMarker = lowerLines.any { line ->
                    ALIPAY_RED_PACKET_EXHAUSTED_MARKERS.any { line.contains(it) }
                }
                val reason = if (hasExhaustedMarker) {
                    "支付宝红包已领完或已过期，不触发记账"
                } else {
                    "未确认本人发出的支付宝红包，不自动记账"
                }
                return ScreenParseOutcome(
                    pageKind = ScreenPageKind.BILL_DETAIL,
                    draft = null,
                    orderNo = orderNo,
                    dedupFingerprint = "",
                    summaryText = summaryText,
                    shouldFallbackToLlm = false,
                    ignoredReason = reason
                )
            }

            txType = TransactionType.EXPENSE
            amountMicros = extractSentRedPacketAmountMicros(lines, normalizedLines, fields, ignoredLineIndices)
            merchant = "支付宝红包"
            goodsDesc = extractGoods(fields)
            accountRoutingPaymentMethod = rawPaymentMethod
        }

        if (amountMicros == null || amountMicros <= 0L) {
            return ScreenParseOutcome(
                pageKind = ScreenPageKind.BILL_DETAIL,
                draft = null,
                orderNo = orderNo,
                dedupFingerprint = if (orderNo.isNotBlank()) "ORDER:$orderNo" else "",
                summaryText = summaryText,
                shouldFallbackToLlm = true,
                ignoredReason = ""
            )
        }

        val classificationMerchant = "支付宝红包"
        val origCurrency = CurrencyCatalog.DEFAULT_BASE_CURRENCY
        val timestamp = extractRedPacketTimestamp(
            fields = fields,
            lines = lines,
            preferredAmountMicros = if (txType == TransactionType.INCOME) amountMicros else null,
            fallbackMillis = snapshot.capturedAtMillis
        )
        val accountContextSummary = if (hasDepositedToAlipay && rawPaymentMethod.isBlank()) {
            accountRoutingPaymentMethod
        } else {
            summaryText
        }
        val accountHint = extractAccountHint(accountRoutingPaymentMethod, accountContextSummary)
        val activeAccounts = accounts.filter { !it.archived }.ifEmpty { accounts }
        val accountId = resolveScreenAccountId(
            packageName = snapshot.packageName,
            summaryText = accountContextSummary,
            paymentMethodText = accountRoutingPaymentMethod,
            accountHint = accountHint,
            routingCurrency = origCurrency,
            aliases = aliases,
            accounts = activeAccounts
        )

        val preferredDefaultCat = if (txType == TransactionType.INCOME) "收到红包" else "红包礼金"
        val categoryContext = listOf(classificationMerchant, goodsDesc)
            .filter { it.isNotBlank() }
            .joinToString(" ")
        val resolvedCategory = localRuleParser.resolveCategory(
            type = txType,
            merchant = classificationMerchant,
            fullText = categoryContext,
            ruleDefaultCategoryName = preferredDefaultCat,
            categories = categories
        )
        val resolvedCategoryName = resolvedCategory?.name ?: preferredDefaultCat

        val note = buildCompactNote(
            goodsDesc = goodsDesc,
            merchant = merchant,
            paymentMethodText = rawPaymentMethod,
            orderNo = orderNo,
            isOrderDetail = false
        )

        val autoTags = localRuleParser.inferAutoTags(
            sourcePackage = snapshot.packageName,
            merchant = classificationMerchant,
            fullText = listOf(classificationMerchant, goodsDesc).filter { it.isNotBlank() }.distinct().joinToString(" "),
            categoryName = resolvedCategoryName,
            currency = origCurrency
        )

        val dedupFingerprint = if (orderNo.isNotBlank()) {
            "ORDER:$orderNo"
        } else {
            "SCREEN:${snapshot.packageName}:$txType:$origCurrency:$amountMicros:${timestamp / 60_000L}:$merchant"
        }

        val draft = ParsedBillDraft(
            type = txType,
            origAmountMicros = amountMicros,
            origCurrency = origCurrency,
            accountId = accountId,
            accountHint = accountHint,
            categoryId = resolvedCategory?.id,
            categoryName = resolvedCategoryName,
            merchant = merchant,
            note = note,
            timestamp = timestamp,
            confidence = 0.95f,
            parserUsed = "SCREEN_BILL_DETAIL",
            externalOrderNo = orderNo,
            manualAccountAmountMicros = null,
            tags = autoTags
        )

        return ScreenParseOutcome(
            pageKind = ScreenPageKind.BILL_DETAIL,
            draft = draft,
            orderNo = orderNo,
            dedupFingerprint = dedupFingerprint,
            summaryText = summaryText,
            shouldFallbackToLlm = false,
            ignoredReason = ""
        )
    }

    private fun hasFormalQqBillAnchors(
        className: String,
        lowerLines: List<String>,
        fields: List<ExtractedField>
    ): Boolean {
        val lowerCls = className.trim().lowercase(Locale.ROOT)
        if (lowerCls.contains("billdetail") || lowerCls.contains("bill.detail") || lowerCls.contains("orderdetail")) {
            return true
        }
        if (fields.any { it.key == FieldKey.ORDER_NO || it.key == FieldKey.PAYMENT_METHOD }) return true
        return lowerLines.any { line ->
            DETAIL_HEADER_KEYWORDS.any { line == it || line.startsWith("$it ") || line.startsWith("$it·") } ||
                DETAIL_ANCHOR_MARKERS.any { marker -> line.contains(marker) } ||
                QQ_FORMAL_BILL_ANCHORS.any { anchor -> line.contains(anchor) }
        }
    }

    private fun isQqRedPacketDepositLine(lowerLine: String): Boolean {
        if (lowerLine.contains('?') || lowerLine.contains('？')) return false
        if (QQ_RED_PACKET_DEPOSIT_EXCLUSIONS.any { lowerLine.contains(it) }) return false
        return QQ_RED_PACKET_DEPOSIT_CUES.any { lowerLine.contains(it) }
    }

    private fun isQqRedPacketHistoryList(lowerLines: List<String>): Boolean {
        val hasHeader = lowerLines.take(6).any {
            it == "红包记录" || it == "我的红包记录" || it == "qq红包记录"
        }
        if (!hasHeader) return false
        val hasListTabs = (lowerLines.any { it.contains("收到的红包") } && lowerLines.any { it.contains("发出的红包") }) ||
            (lowerLines.any { it.contains("共收到") } && lowerLines.any { it.contains("共发出") }) ||
            (lowerLines.any { it == "收到红包" || it == "发出红包" } &&
                lowerLines.any { it.contains("共收到") || it.contains("共发出") })
        return hasListTabs && !lowerLines.any { isQqRedPacketDepositLine(it) }
    }

    private fun hasQqRedPacketSelfSentCue(
        lines: List<String>,
        lowerLines: List<String>,
        fields: List<ExtractedField>
    ): Boolean {
        if (fields.any {
                it.key == FieldKey.TIME && (it.rawLabel.contains("发出时间") || it.rawLabel.contains("发红包时间"))
            }
        ) {
            return true
        }
        val scanLimit = minOf(18, lines.size)
        for (i in 0 until (scanLimit - 1)) {
            val subject = lines[i].trim()
            if ((subject == "我" || subject == "本人") &&
                RED_PACKET_SPLIT_SUFFIX_REGEX.matches(lines[i + 1].trim())
            ) {
                return true
            }
        }
        return lowerLines.any { rawLine ->
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty() ||
                trimmed.contains("答谢") ||
                trimmed.contains("未被领") ||
                trimmed.contains("自动到账") ||
                trimmed.contains("记录")
            ) {
                false
            } else {
                trimmed == "我的红包" ||
                    QQ_RED_PACKET_SELF_SENT_CUES.any { cue -> trimmed.contains(cue) }
            }
        }
    }

    private fun isUnopenedQqRedPacketWindow(
        packageName: String,
        className: String,
        lines: List<String>,
        lowerLines: List<String>,
        fields: List<ExtractedField> = emptyList()
    ): Boolean {
        if (!isQqPackage(packageName)) return false
        if (hasFormalQqBillAnchors(className, lowerLines, fields)) return false
        if (lowerLines.any { isQqRedPacketDepositLine(it) }) return false

        val hasRedPacketContext = lowerLines.any { line ->
            line.contains("红包") || line.contains("口令") || line.contains("恭喜发财") || line.contains("大吉大利")
        }
        if (!hasRedPacketContext) return false

        val hasUnopenedAction = hasUnopenedRedPacketButton(lines) || lowerLines.any { line ->
            val trimmed = line.trim()
            trimmed == "拆" ||
                QQ_RED_PACKET_UNOPENED_MARKERS.any { marker -> trimmed.contains(marker) }
        }
        if (hasUnopenedAction) return true

        if (lowerLines.any { line ->
                QQ_RED_PACKET_SEND_PREP_STRONG_MARKERS.any { marker -> line.contains(marker) }
            }
        ) {
            return true
        }

        val hasDetailProgressOrStatusCue = hasQqRedPacketSelfSentCue(lines, lowerLines, fields) ||
            lowerLines.any { line ->
                QQ_RED_PACKET_EXPIRED_OR_MISSED_MARKERS.any { line.contains(it) } ||
                    QQ_RED_PACKET_EXHAUSTED_MARKERS.any { line.contains(it) }
            } ||
            lines.any { line ->
                RED_PACKET_PROGRESS_REGEX.containsMatchIn(line) ||
                    RED_PACKET_COUNT_TOTAL_REGEX.containsMatchIn(line) ||
                    RED_PACKET_GROUP_SUMMARY_REGEX.containsMatchIn(line)
            }
        if (hasDetailProgressOrStatusCue) return false

        return lowerLines.any { line ->
            QQ_RED_PACKET_SEND_PREP_SOFT_MARKERS.any { marker -> line.contains(marker) }
        }
    }

    private fun isQqRedPacketDetail(
        packageName: String,
        className: String,
        lines: List<String>,
        lowerLines: List<String>,
        fields: List<ExtractedField>
    ): Boolean {
        if (!isQqPackage(packageName)) return false
        if (isBlockedChatOrFeedWindow(packageName, className)) return false

        val lowerJoined = lowerLines.joinToString("\n")
        if (CHAT_STRONG_MARKERS.any { lowerJoined.contains(it) }) return false
        if (lowerLines.contains("表情") && lowerLines.contains("发送")) return false
        if (lowerLines.contains("消息") && lowerLines.contains("联系人") && lowerLines.contains("动态")) return false
        if (CARD_JUMP_DETAIL_BUTTONS.any { btn -> lowerLines.any { it == btn || it.contains(btn) } }) return false

        if (hasFormalQqBillAnchors(className, lowerLines, fields)) return false
        if (isUnopenedQqRedPacketWindow(packageName, className, lines, lowerLines, fields)) return false
        if (isQqRedPacketHistoryList(lowerLines)) return false

        val hasDepositLine = lowerLines.any { isQqRedPacketDepositLine(it) }
        val hasOwnerTitle = hasRedPacketOwnerTitle(lines)
        val hasRedPacketKeyword = lowerLines.any { line ->
            line.contains("红包") || line.contains("恭喜发财") || line.contains("大吉大利") ||
                line.contains("手气最佳") || line.contains("拼手气")
        }
        if (hasDepositLine && (hasRedPacketKeyword || hasOwnerTitle)) {
            return true
        }

        // 无本人入账行时，拦截聊天红包消息气泡及多气泡流
        if (lowerLines.count { it.trim() == "qq红包" } >= 2) return false
        if (lowerLines.any { line ->
                CHAT_BUBBLE_MARKERS.any { marker ->
                    marker != "恭喜发财" && marker != "大吉大利" && matchesChatBubbleMarker(line, marker)
                }
            }
        ) {
            return false
        }

        val hasProgressOrSummary = lines.any { line ->
            RED_PACKET_PROGRESS_REGEX.containsMatchIn(line) ||
                RED_PACKET_COUNT_TOTAL_REGEX.containsMatchIn(line) ||
                RED_PACKET_GROUP_SUMMARY_REGEX.containsMatchIn(line)
        }
        val hasDetailFooterOrExclusive = lowerLines.any { line ->
            QQ_RED_PACKET_DETAIL_EXCLUSIVE_CUES.any { line.contains(it) }
        }
        if (hasProgressOrSummary && (hasRedPacketKeyword || hasOwnerTitle || hasDetailFooterOrExclusive)) {
            return true
        }

        val hasExpiredOrMissed = lowerLines.any { line ->
            QQ_RED_PACKET_EXPIRED_OR_MISSED_MARKERS.any { line.contains(it) }
        }
        if (hasExpiredOrMissed && (
                hasOwnerTitle ||
                    hasDetailFooterOrExclusive ||
                    lowerLines.any {
                        it.contains("手慢了") ||
                            it.contains("红包派完了") ||
                            it.contains("超过24小时") ||
                            it.contains("qq红包")
                    }
                )
        ) {
            return true
        }

        val hasExhausted = lowerLines.any { line ->
            QQ_RED_PACKET_EXHAUSTED_MARKERS.any { line.contains(it) }
        }
        if (hasExhausted && (hasOwnerTitle || hasDetailFooterOrExclusive)) {
            return true
        }

        if (hasQqRedPacketSelfSentCue(lines, lowerLines, fields) && (
                hasOwnerTitle ||
                    hasDetailFooterOrExclusive ||
                    lowerLines.any { it.contains("qq红包") || it.contains("个红包") }
                )
        ) {
            return true
        }

        return lines.any { RED_PACKET_TOTAL_COUNT_REGEX.containsMatchIn(it) } &&
            (hasDetailFooterOrExclusive || hasOwnerTitle)
    }

    private fun hasSubstantiveQqRedPacketDetailContent(
        lines: List<String>,
        lowerLines: List<String>,
        fields: List<ExtractedField>,
        ignoredLineIndices: Set<Int>
    ): Boolean {
        if (lowerLines.any { isQqRedPacketDepositLine(it) }) return true
        if (lowerLines.any { line -> QQ_RED_PACKET_EXPIRED_OR_MISSED_MARKERS.any { line.contains(it) } }) return true
        if (lowerLines.any { line -> QQ_RED_PACKET_EXHAUSTED_MARKERS.any { line.contains(it) } }) return true
        if (hasQqRedPacketSelfSentCue(lines, lowerLines, fields)) return true
        if (lowerLines.any { it.contains("手气最佳") }) return true
        if (lines.any {
                RED_PACKET_PROGRESS_REGEX.containsMatchIn(it) ||
                    RED_PACKET_COUNT_TOTAL_REGEX.containsMatchIn(it) ||
                    RED_PACKET_GROUP_SUMMARY_REGEX.containsMatchIn(it)
            }
        ) {
            return true
        }
        return hasAnyPositiveAmountLine(lines, fields, ignoredLineIndices)
    }

    private fun parseQqRedPacketDetail(
        snapshot: ScreenSnapshot,
        lines: List<String>,
        lowerLines: List<String>,
        normalizedLines: List<NormalizedLine>,
        fields: List<ExtractedField>,
        ignoredLineIndices: Set<Int>,
        summaryText: String,
        orderNo: String,
        aliases: List<AccountAliasEntity>,
        accounts: List<AccountEntity>,
        categories: List<CategoryEntity>
    ): ScreenParseOutcome {
        if (isUnopenedQqRedPacketWindow(snapshot.packageName, snapshot.className, lines, lowerLines, fields)) {
            return ScreenParseOutcome(
                pageKind = ScreenPageKind.UNKNOWN,
                draft = null,
                orderNo = orderNo,
                dedupFingerprint = "",
                summaryText = summaryText,
                shouldFallbackToLlm = false,
                ignoredReason = "未拆开或发红包准备弹窗，不触发记账"
            )
        }

        val depositIdx = lowerLines.indexOfFirst { isQqRedPacketDepositLine(it) }
        val hasDepositedToQq = depositIdx >= 0
        val rawPaymentMethod = sanitizePaymentMethodText(extractFirstFieldValue(fields, FieldKey.PAYMENT_METHOD))

        val txType: String
        val amountMicros: Long?
        val merchant: String
        val goodsDesc: String
        val accountRoutingPaymentMethod: String

        if (hasDepositedToQq) {
            txType = TransactionType.INCOME
            amountMicros = extractReceivedRedPacketAmountMicros(
                lines = lines,
                normalizedLines = normalizedLines,
                depositIdx = depositIdx,
                depositCues = QQ_RED_PACKET_DEPOSIT_CUES
            )
            val senderName = extractRedPacketSender(lines, maxScanLines = if (depositIdx > 0) depositIdx else 18)
            merchant = senderName.ifBlank { "QQ红包" }
            goodsDesc = ""
            accountRoutingPaymentMethod = rawPaymentMethod.ifBlank { "QQ钱包" }
        } else {
            val hasExpiredOrMissed = lowerLines.any { line ->
                QQ_RED_PACKET_EXPIRED_OR_MISSED_MARKERS.any { line.contains(it) }
            }
            if (hasExpiredOrMissed) {
                return ScreenParseOutcome(
                    pageKind = ScreenPageKind.BILL_DETAIL,
                    draft = null,
                    orderNo = orderNo,
                    dedupFingerprint = "",
                    summaryText = summaryText,
                    shouldFallbackToLlm = false,
                    ignoredReason = "QQ红包已领完或已过期，不触发记账"
                )
            }

            val otherPersonSender = extractRedPacketSender(lines)
            if (otherPersonSender.isNotBlank()) {
                return ScreenParseOutcome(
                    pageKind = ScreenPageKind.BILL_DETAIL,
                    draft = null,
                    orderNo = orderNo,
                    dedupFingerprint = "",
                    summaryText = summaryText,
                    shouldFallbackToLlm = false,
                    ignoredReason = "他人QQ红包未领取，不触发记账"
                )
            }

            val hasSelfSentCue = hasQqRedPacketSelfSentCue(lines, lowerLines, fields)
            if (!hasSelfSentCue) {
                val hasExhaustedMarker = lowerLines.any { line ->
                    QQ_RED_PACKET_EXHAUSTED_MARKERS.any { line.contains(it) }
                }
                val reason = if (hasExhaustedMarker) {
                    "QQ红包已领完或已过期，不触发记账"
                } else {
                    "未确认本人发出的QQ红包，不自动记账"
                }
                return ScreenParseOutcome(
                    pageKind = ScreenPageKind.BILL_DETAIL,
                    draft = null,
                    orderNo = orderNo,
                    dedupFingerprint = "",
                    summaryText = summaryText,
                    shouldFallbackToLlm = false,
                    ignoredReason = reason
                )
            }

            txType = TransactionType.EXPENSE
            amountMicros = extractSentRedPacketAmountMicros(lines, normalizedLines, fields, ignoredLineIndices)
            merchant = "QQ红包"
            goodsDesc = extractGoods(fields)
            accountRoutingPaymentMethod = rawPaymentMethod.ifBlank { "QQ钱包" }
        }

        if (amountMicros == null || amountMicros <= 0L) {
            return ScreenParseOutcome(
                pageKind = ScreenPageKind.BILL_DETAIL,
                draft = null,
                orderNo = orderNo,
                dedupFingerprint = if (orderNo.isNotBlank()) "ORDER:$orderNo" else "",
                summaryText = summaryText,
                shouldFallbackToLlm = true,
                ignoredReason = ""
            )
        }

        val classificationMerchant = "QQ红包"
        val origCurrency = CurrencyCatalog.DEFAULT_BASE_CURRENCY
        val timestamp = extractRedPacketTimestamp(
            fields = fields,
            lines = lines,
            preferredAmountMicros = if (txType == TransactionType.INCOME) amountMicros else null,
            fallbackMillis = snapshot.capturedAtMillis
        )
        val accountContextSummary = if (rawPaymentMethod.isBlank()) {
            accountRoutingPaymentMethod
        } else {
            summaryText
        }
        val accountHint = extractAccountHint(accountRoutingPaymentMethod, accountContextSummary)
        val activeAccounts = accounts.filter { !it.archived }.ifEmpty { accounts }
        val accountId = resolveScreenAccountId(
            packageName = snapshot.packageName,
            summaryText = accountContextSummary,
            paymentMethodText = accountRoutingPaymentMethod,
            accountHint = accountHint,
            routingCurrency = origCurrency,
            aliases = aliases,
            accounts = activeAccounts
        )

        val preferredDefaultCat = if (txType == TransactionType.INCOME) "收到红包" else "红包礼金"
        val categoryContext = listOf(classificationMerchant, goodsDesc)
            .filter { it.isNotBlank() }
            .joinToString(" ")
        val resolvedCategory = localRuleParser.resolveCategory(
            type = txType,
            merchant = classificationMerchant,
            fullText = categoryContext,
            ruleDefaultCategoryName = preferredDefaultCat,
            categories = categories
        )
        val resolvedCategoryName = resolvedCategory?.name ?: preferredDefaultCat

        val note = buildCompactNote(
            goodsDesc = goodsDesc,
            merchant = merchant,
            paymentMethodText = rawPaymentMethod,
            orderNo = orderNo,
            isOrderDetail = false
        )

        val autoTags = localRuleParser.inferAutoTags(
            sourcePackage = snapshot.packageName,
            merchant = classificationMerchant,
            fullText = listOf(classificationMerchant, goodsDesc).filter { it.isNotBlank() }.distinct().joinToString(" "),
            categoryName = resolvedCategoryName,
            currency = origCurrency
        )

        val dedupFingerprint = if (orderNo.isNotBlank()) {
            "ORDER:$orderNo"
        } else {
            "SCREEN:${snapshot.packageName}:$txType:$origCurrency:$amountMicros:${timestamp / 60_000L}:$merchant"
        }

        val draft = ParsedBillDraft(
            type = txType,
            origAmountMicros = amountMicros,
            origCurrency = origCurrency,
            accountId = accountId,
            accountHint = accountHint,
            categoryId = resolvedCategory?.id,
            categoryName = resolvedCategoryName,
            merchant = merchant,
            note = note,
            timestamp = timestamp,
            confidence = 0.95f,
            parserUsed = "SCREEN_BILL_DETAIL",
            externalOrderNo = orderNo,
            manualAccountAmountMicros = null,
            tags = autoTags
        )

        return ScreenParseOutcome(
            pageKind = ScreenPageKind.BILL_DETAIL,
            draft = draft,
            orderNo = orderNo,
            dedupFingerprint = dedupFingerprint,
            summaryText = summaryText,
            shouldFallbackToLlm = false,
            ignoredReason = ""
        )
    }

    private fun extractWeChatRedPacketCount(
        lines: List<String>,
        fields: List<ExtractedField>
    ): Int? {
        for (line in lines) {
            RED_PACKET_PROGRESS_COUNT_REGEX.find(line)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let {
                if (it > 0) return it
            }
            RED_PACKET_TOTAL_COUNT_REGEX.find(line)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let {
                if (it > 0) return it
            }
        }
        val countField = fields.firstOrNull { it.key == FieldKey.META && it.rawLabel.contains("红包个数") }?.value
        if (!countField.isNullOrBlank()) {
            Regex("(\\d+)").find(countField)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let {
                if (it > 0) return it
            }
        }
        return null
    }

    private fun extractReceivedWeChatRedPacketAmountMicros(
        lines: List<String>,
        lowerLines: List<String>,
        normalizedLines: List<NormalizedLine>
    ): Long? {
        val depositIdx = lowerLines.indexOfFirst { isWeChatRedPacketDepositLine(it) }
        if (depositIdx < 0) return null
        return extractReceivedRedPacketAmountMicros(
            lines = lines,
            normalizedLines = normalizedLines,
            depositIdx = depositIdx,
            depositCues = WECHAT_RED_PACKET_DEPOSIT_CUES
        )
    }

    private fun extractReceivedRedPacketAmountMicros(
        lines: List<String>,
        normalizedLines: List<NormalizedLine>,
        depositIdx: Int,
        depositCues: List<String>
    ): Long? {
        if (depositIdx < 0 || depositIdx >= lines.size) return null

        val splitResult = extractSplitRedPacketAmountRun(lines, depositIdx)
        val splitRange = splitResult?.first

        val standaloneCandidates = mutableListOf<AmountCandidate>()
        val bareIntCandidates = mutableListOf<AmountCandidate>()
        val inlineCandidates = mutableListOf<AmountCandidate>()

        for (idx in 0 until depositIdx) {
            if (splitRange != null && idx in splitRange) continue
            val line = lines[idx].trim()
            if (line.isEmpty()) continue
            if (FULL_DATETIME_REGEX.containsMatchIn(line) ||
                MONTH_DAY_TIME_REGEX.containsMatchIn(line) ||
                TIME_ONLY_STRIP_REGEX.matches(line) ||
                TIME_ONLY_CAPTURE_REGEX.matches(line)
            ) {
                continue
            }
            if (RED_PACKET_PROGRESS_REGEX.containsMatchIn(line) ||
                RED_PACKET_COUNT_TOTAL_REGEX.containsMatchIn(line) ||
                RED_PACKET_TOTAL_AMOUNT_REGEX.containsMatchIn(line)
            ) {
                continue
            }
            val heightPx = normalizedLines.getOrNull(idx)?.heightPx ?: 0
            if (isStandaloneAmountLine(line)) {
                val found = extractCandidatesFromText(
                    text = line,
                    role = AmountRole.HERO,
                    lineIndex = idx,
                    allowBareDecimal = true,
                    allowBareInteger = false,
                    heightPx = heightPx
                )
                if (found.isNotEmpty()) {
                    standaloneCandidates += found
                } else {
                    bareIntCandidates += extractCandidatesFromText(
                        text = line,
                        role = AmountRole.GENERIC,
                        lineIndex = idx,
                        allowBareDecimal = true,
                        allowBareInteger = true,
                        heightPx = heightPx
                    )
                }
            } else {
                inlineCandidates += extractCandidatesFromText(
                    text = line,
                    role = AmountRole.GENERIC,
                    lineIndex = idx,
                    allowBareDecimal = false,
                    allowBareInteger = false,
                    heightPx = heightPx
                )
            }
        }

        val bestStandalone = standaloneCandidates.sortedWith(
            compareByDescending<AmountCandidate> { it.heightPx }
                .thenByDescending { it.hasExplicitCurrency }
                .thenByDescending { it.lineIndex }
        ).firstOrNull()
        if (bestStandalone != null && bestStandalone.amountMicros > 0L) {
            return bestStandalone.amountMicros
        }

        val bestBareInt = bareIntCandidates.sortedWith(
            compareByDescending<AmountCandidate> { it.heightPx }
                .thenByDescending { it.lineIndex }
        ).firstOrNull()
        if (bestBareInt != null && bestBareInt.amountMicros > 0L) {
            return bestBareInt.amountMicros
        }

        val bestInline = inlineCandidates.sortedByDescending { it.lineIndex }.firstOrNull()
        if (bestInline != null && bestInline.amountMicros > 0L) {
            return bestInline.amountMicros
        }

        val depositLine = lines[depositIdx]
        val matchedCueIdx = depositCues
            .mapNotNull { cue -> depositLine.indexOf(cue, ignoreCase = true).takeIf { it >= 0 } }
            .minOrNull()
        val beforeDepositOnSameLine = if (matchedCueIdx != null && matchedCueIdx > 0) {
            depositLine.substring(0, matchedCueIdx).trim()
        } else {
            ""
        }
        if (beforeDepositOnSameLine.isNotEmpty()) {
            val sameLineFound = extractCandidatesFromText(
                text = beforeDepositOnSameLine,
                role = AmountRole.HERO,
                lineIndex = depositIdx,
                allowBareDecimal = true,
                allowBareInteger = false
            )
            sameLineFound.lastOrNull { it.amountMicros > 0L }?.let { return it.amountMicros }
        }

        // 兜底：识别将金额拆成多个独立短文本节点（如 ["1","2",".","3","4","元"] 或 ["3","0",".","0","0","元"]）
        splitResult?.second?.takeIf { it > 0L }?.let { return it }
        return null
    }

    private fun extractSplitRedPacketAmountRun(
        lines: List<String>,
        depositIdx: Int
    ): Pair<IntRange, Long>? {
        if (depositIdx <= 1) return null
        val windowStart = (depositIdx - 10).coerceAtLeast(0)
        var endIdx = depositIdx - 1
        while (endIdx > windowStart) {
            val parts = mutableListOf<String>()
            var cursor = endIdx
            while (cursor >= windowStart) {
                val stripped = lines[cursor].replace(WHITESPACE_RUN_REGEX, "")
                if (stripped.isEmpty() ||
                    stripped.length > 8 ||
                    !SPLIT_RED_PACKET_NODE_REGEX.matches(stripped) ||
                    SPLIT_ALREADY_DECIMAL_REGEX.containsMatchIn(stripped)
                ) {
                    break
                }
                parts.add(stripped)
                cursor--
            }
            val startIdx = cursor + 1
            if (parts.size >= 2) {
                val ordered = parts.asReversed()
                val hasDotOrSingleChar = ordered.any { it == "." || it.length == 1 }
                val joined = ordered.joinToString("")
                if (hasDotOrSingleChar && joined.length <= 16 && isStandaloneAmountLine(joined)) {
                    val found = extractCandidatesFromText(
                        text = joined,
                        role = AmountRole.HERO,
                        lineIndex = startIdx,
                        allowBareDecimal = true,
                        allowBareInteger = true
                    )
                    val micros = found.firstOrNull { it.amountMicros > 0L }?.amountMicros
                    if (micros != null) {
                        return (startIdx..endIdx) to micros
                    }
                }
                endIdx = cursor - 1
            } else {
                endIdx--
            }
        }
        return null
    }

    private fun extractSentRedPacketAmountMicros(
        lines: List<String>,
        normalizedLines: List<NormalizedLine>,
        fields: List<ExtractedField>,
        ignoredLineIndices: Set<Int>
    ): Long? {
        for (line in lines) {
            val trimmed = line.trim()
            if (trimmed.isEmpty()) continue
            val isSummaryLine = RED_PACKET_PROGRESS_REGEX.containsMatchIn(trimmed) ||
                RED_PACKET_COUNT_TOTAL_REGEX.containsMatchIn(trimmed) ||
                trimmed.contains("个红包") ||
                trimmed.startsWith("共")
            if (!isSummaryLine) continue
            val m = RED_PACKET_TOTAL_AMOUNT_REGEX.find(trimmed) ?: continue
            val numStr = m.groupValues.getOrNull(1)?.trim().orEmpty()
            val micros = MoneyAmount.parseToMicros(numStr)
            if (micros != null && micros > 0L) {
                return micros
            }
        }

        // 无「共X.XX元」汇总行时，仅在领取记录列表之前提取顶部发出金额，严禁误抓下方单个领取人金额
        val claimListBoundaryIdx = lines.indexOfFirst { line ->
            val trimmed = line.trim()
            RED_PACKET_PROGRESS_REGEX.containsMatchIn(trimmed) ||
                RED_PACKET_COUNT_TOTAL_REGEX.containsMatchIn(trimmed) ||
                TIME_ONLY_CAPTURE_REGEX.matches(trimmed)
        }.let { if (it >= 0) it else lines.size }

        if (claimListBoundaryIdx <= 0) return null
        val topLines = lines.subList(0, claimListBoundaryIdx)
        val topNormalized = normalizedLines.take(claimListBoundaryIdx)
        val topFields = fields.filter { it.lineIndex < claimListBoundaryIdx }
        val topIgnored = ignoredLineIndices.filterTo(HashSet()) { it < claimListBoundaryIdx }
        return resolveAmounts(
            lines = topLines,
            normalizedLines = topNormalized,
            fields = topFields,
            ignoredLineIndices = topIgnored,
            screenHeightPx = 0,
            pageKind = ScreenPageKind.BILL_DETAIL
        )?.origAmountMicros
    }

    private fun hasRedPacketOwnerTitle(
        lines: List<String>,
        maxScanLines: Int = 18
    ): Boolean = extractRedPacketSender(lines, maxScanLines).isNotBlank()

    private fun extractRedPacketSender(
        lines: List<String>,
        maxScanLines: Int = 18
    ): String {
        val limit = maxScanLines.coerceAtMost(lines.size)
        if (limit <= 0) return ""

        // 1. 优先匹配单行标题（来自XXX的红包 / XXX发送的红包 / XXX发的红包 / XXX的拼手气红包）
        for (i in 0 until limit) {
            val line = lines[i].trim()
            if (line.isEmpty()) continue
            RED_PACKET_FROM_SENDER_REGEX.matchEntire(line)?.groupValues?.getOrNull(1)?.trim()?.let { name ->
                if (isValidRedPacketSenderName(name)) return name
            }
            if (RED_PACKET_SPLIT_SUFFIX_REGEX.matches(line)) continue
            RED_PACKET_OWNER_TITLE_REGEX.matchEntire(line)?.groupValues?.getOrNull(1)?.trim()?.let { name ->
                if (isValidRedPacketSenderName(name)) return name
            }
        }

        // 2. 兼容 NTQQ / 新版拆行标题（如 ["护士服用爽了", "发送的拼手气红包"] 或头像兜底 ["小香猪的头像", "发送的红包"]）
        for (i in 0 until (limit - 1)) {
            val suffix = lines[i + 1].trim()
            if (suffix.isEmpty() || !RED_PACKET_SPLIT_SUFFIX_REGEX.matches(suffix)) continue
            val rawCandidate = lines[i].trim()
            if (rawCandidate.isEmpty()) continue
            val candidate = if (rawCandidate.endsWith("的头像") && rawCandidate.length > 3) {
                rawCandidate.removeSuffix("的头像").trim()
            } else {
                rawCandidate
            }
            if (isValidRedPacketSenderName(candidate)) return candidate
        }

        return ""
    }

    private fun isValidRedPacketSenderName(name: String): Boolean {
        val cleaned = name.trim()
        if (cleaned.isEmpty() || cleaned.length > 24) return false
        val lower = cleaned.lowercase(Locale.ROOT)
        if (lower in INVALID_RED_PACKET_SENDER_NAMES) return false
        if (lower in UI_STOP_WORDS || UI_STOP_PREFIXES.any { lower.startsWith(it) }) return false
        if (isStandaloneAmountLine(cleaned) ||
            FULL_DATETIME_REGEX.containsMatchIn(cleaned) ||
            TIME_ONLY_CAPTURE_REGEX.matches(cleaned)
        ) {
            return false
        }
        return true
    }

    private fun extractRedPacketTimestamp(
        fields: List<ExtractedField>,
        lines: List<String>,
        preferredAmountMicros: Long?,
        fallbackMillis: Long
    ): Long {
        val timeFields = fields.filter { it.key == FieldKey.TIME }
        val sortedTimeValues = timeFields.sortedBy { timeLabelPriority(it.rawLabel) }.map { it.value }
        for (raw in sortedTimeValues) {
            parseDateTimeMillis(raw, fallbackMillis)?.let { return it }
        }

        val summaryIdx = lines.indexOfFirst { line ->
            val lower = line.lowercase(Locale.ROOT)
            isWeChatRedPacketDepositLine(lower) ||
                isAlipayRedPacketDepositLine(lower) ||
                isQqRedPacketDepositLine(lower) ||
                RED_PACKET_PROGRESS_REGEX.containsMatchIn(line) ||
                RED_PACKET_COUNT_TOTAL_REGEX.containsMatchIn(line) ||
                RED_PACKET_GROUP_SUMMARY_REGEX.containsMatchIn(line) ||
                RED_PACKET_TOTAL_COUNT_REGEX.containsMatchIn(line)
        }
        val listStartIdx = if (summaryIdx >= 0 && summaryIdx + 1 < lines.size) summaryIdx + 1 else 0

        // 收到红包场景优先匹配领取记录中与本人实得金额相邻的领取时间（含 今天/昨天 HH:mm(:ss) 与完整日期时间）
        if (preferredAmountMicros != null && preferredAmountMicros > 0L) {
            for (idx in listStartIdx until lines.size) {
                val trimmed = lines[idx].trim()
                if (!isStandaloneAmountLine(trimmed)) {
                    if (RED_PACKET_PROGRESS_REGEX.containsMatchIn(trimmed) ||
                        RED_PACKET_COUNT_TOTAL_REGEX.containsMatchIn(trimmed) ||
                        RED_PACKET_TOTAL_AMOUNT_REGEX.containsMatchIn(trimmed)
                    ) {
                        continue
                    }
                    val inlineCandidates = extractCandidatesFromText(
                        text = trimmed,
                        role = AmountRole.GENERIC,
                        lineIndex = idx,
                        allowBareDecimal = false,
                        allowBareInteger = false
                    )
                    if (inlineCandidates.any { it.amountMicros == preferredAmountMicros }) {
                        parseDateTimeMillis(trimmed, fallbackMillis)?.let { return it }
                        parseInlineTimeOnlyMillis(trimmed, fallbackMillis)?.let { return it }
                    }
                    continue
                }
                val found = extractCandidatesFromText(
                    text = trimmed,
                    role = AmountRole.GENERIC,
                    lineIndex = idx,
                    allowBareDecimal = true,
                    allowBareInteger = false
                )
                if (found.any { it.amountMicros == preferredAmountMicros }) {
                    val nextLine = lines.getOrNull(idx + 1)?.trim().orEmpty()
                    val offsets = if (nextLine.contains("手气最佳")) {
                        intArrayOf(-1, 1, 2, -2)
                    } else {
                        intArrayOf(-1, 1, -2, 2)
                    }
                    for (offset in offsets) {
                        val neighborIdx = idx + offset
                        if (neighborIdx in listStartIdx until lines.size) {
                            val neighbor = lines[neighborIdx].trim()
                            parseDateTimeMillis(neighbor, fallbackMillis)?.let { return it }
                            parseTimeOnlyMillis(neighbor, fallbackMillis)?.let { return it }
                            parseInlineTimeOnlyMillis(neighbor, fallbackMillis)?.let { return it }
                        }
                    }
                }
            }
        }

        for (idx in listStartIdx until lines.size) {
            parseDateTimeMillis(lines[idx], fallbackMillis)?.let { return it }
        }
        for (idx in 0 until listStartIdx) {
            parseDateTimeMillis(lines[idx], fallbackMillis)?.let { return it }
        }
        for (idx in listStartIdx until lines.size) {
            parseTimeOnlyMillis(lines[idx].trim(), fallbackMillis)?.let { return it }
        }
        for (idx in 0 until listStartIdx) {
            parseTimeOnlyMillis(lines[idx].trim(), fallbackMillis)?.let { return it }
        }
        return fallbackMillis
    }

    private fun parseTimeOnlyMillis(text: String, fallbackMillis: Long): Long? {
        val m = TIME_ONLY_CAPTURE_REGEX.matchEntire(text.trim()) ?: return null
        val dayPrefix = m.groupValues.getOrNull(1).orEmpty()
        val hour = m.groupValues.getOrNull(2)?.toIntOrNull() ?: return null
        val minute = m.groupValues.getOrNull(3)?.toIntOrNull() ?: return null
        val second = m.groupValues.getOrNull(4)?.toIntOrNull() ?: 0
        return resolveTimeOnlyMillis(dayPrefix, hour, minute, second, fallbackMillis)
    }

    private fun parseInlineTimeOnlyMillis(text: String, fallbackMillis: Long): Long? {
        val m = TIME_ONLY_INLINE_REGEX.find(text.trim()) ?: return null
        val dayPrefix = m.groupValues.getOrNull(1).orEmpty()
        val hour = m.groupValues.getOrNull(2)?.toIntOrNull() ?: return null
        val minute = m.groupValues.getOrNull(3)?.toIntOrNull() ?: return null
        val second = m.groupValues.getOrNull(4)?.toIntOrNull() ?: 0
        return resolveTimeOnlyMillis(dayPrefix, hour, minute, second, fallbackMillis)
    }

    private fun resolveTimeOnlyMillis(
        dayPrefix: String,
        hour: Int,
        minute: Int,
        second: Int,
        fallbackMillis: Long
    ): Long? {
        if (hour !in 0..23 || minute !in 0..59 || second !in 0..59) return null
        val fallbackDateTime = Instant.ofEpochMilli(fallbackMillis).atZone(zoneId).toLocalDateTime()
        if (dayPrefix == "昨天") {
            val yesterday = fallbackDateTime.minusDays(1)
            return toEpochMillis(yesterday.year, yesterday.monthValue, yesterday.dayOfMonth, hour, minute, second)
        }
        val sameDayMillis = toEpochMillis(
            fallbackDateTime.year,
            fallbackDateTime.monthValue,
            fallbackDateTime.dayOfMonth,
            hour,
            minute,
            second
        ) ?: return null
        if (dayPrefix == "今天") return sameDayMillis
        return if (sameDayMillis > fallbackMillis + 5 * 60_000L) {
            val yesterday = fallbackDateTime.minusDays(1)
            toEpochMillis(yesterday.year, yesterday.monthValue, yesterday.dayOfMonth, hour, minute, second)
                ?: sameDayMillis
        } else {
            sameDayMillis
        }
    }

    private fun hasNamedCounterpartyReceivedOrPending(lines: List<String>): Boolean {
        for (rawLine in lines.take(12)) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            NAMED_COUNTERPARTY_RECEIVED_REGEX.matchEntire(line)?.groupValues?.getOrNull(1)?.trim()?.let { subject ->
                if (isValidNamedCounterpartySubject(subject)) return true
            }
            NAMED_COUNTERPARTY_PENDING_REGEX.matchEntire(line)?.groupValues?.getOrNull(1)?.trim()?.let { subject ->
                if (isValidNamedCounterpartySubject(subject)) return true
            }
        }
        return false
    }

    private fun isValidNamedCounterpartySubject(subject: String): Boolean {
        val cleaned = subject.trim()
        if (cleaned.isEmpty()) return false
        if (cleaned.contains(':') || cleaned.contains('：')) return false
        if (matchStrictFieldKey(cleaned) != null) return false
        val lower = cleaned.lowercase(Locale.ROOT)
        if (lower in SELF_OR_SYSTEM_COUNTERPARTY_SUBJECTS) return false
        if (SELF_OR_SYSTEM_COUNTERPARTY_TRAILING_EXCLUSIONS.any { lower.endsWith(it) }) return false
        if (COUNT_PREFIX_SUBJECT_REGEX.matches(cleaned)) return false
        return true
    }

    private fun hasAnyPositiveAmountLine(
        lines: List<String>,
        fields: List<ExtractedField>,
        ignoredLineIndices: Set<Int>
    ): Boolean {
        if (fields.any { it.key in EXTRACTED_AMOUNT_KEYS && it.value.any(Char::isDigit) }) return true
        for ((idx, line) in lines.withIndex()) {
            if (idx in ignoredLineIndices) continue
            if (FULL_DATETIME_REGEX.containsMatchIn(line) || TIME_ONLY_STRIP_REGEX.matches(line.trim())) continue
            val cleaned = stripNonAmountClauses(line)
            if (cleaned.isBlank() || containsNoiseAmountKeyword(cleaned)) continue
            val standalone = isStandaloneAmountLine(cleaned.trim())
            val found = extractCandidatesFromText(
                text = cleaned,
                role = AmountRole.GENERIC,
                lineIndex = idx,
                allowBareDecimal = standalone,
                allowBareInteger = false
            )
            if (found.any { it.amountMicros > 0L }) return true
        }
        return false
    }

    private fun cleanLineText(text: String): String = text
        .replace('\u00A0', ' ')
        .replace("\u200B", "")
        .replace("\uFEFF", "")
        .replace(WHITESPACE_RUN_REGEX, " ")
        .trim()

    private fun normalizeLinesWithNodes(snapshot: ScreenSnapshot): List<NormalizedLine> {
        val raw = buildRawNormalizedLines(snapshot)
        if (raw.isEmpty()) return emptyList()

        // Pass 1：合并整数/小数点拆分节点，如 "-26"+".80"、"+15"+".00"、"26."+"80"
        val decimalMerged = ArrayList<NormalizedLine>(raw.size)
        var i = 0
        while (i < raw.size) {
            val curr = raw[i]
            val next = raw.getOrNull(i + 1)
            if (next != null &&
                ((SPLIT_INT_PART_REGEX.matches(curr.text) && SPLIT_DOT_DEC_REGEX.matches(next.text)) ||
                    (SPLIT_INT_DOT_REGEX.matches(curr.text) && SPLIT_DEC_DIGITS_REGEX.matches(next.text)))
            ) {
                decimalMerged.add(combineNormalizedLines("${curr.text}${next.text}", listOf(curr, next)))
                i += 2
                continue
            }
            decimalMerged.add(curr)
            i++
        }

        // Pass 2：合并正负号、货币符号与后缀币种单位，并保留几何边界
        val merged = ArrayList<NormalizedLine>(decimalMerged.size)
        i = 0
        while (i < decimalMerged.size) {
            val curr = decimalMerged[i]
            val next = decimalMerged.getOrNull(i + 1)
            val third = decimalMerged.getOrNull(i + 2)

            if (next != null && third != null &&
                (curr.text == "-" || curr.text == "+") &&
                SPLIT_CURRENCY_ONLY_REGEX.matches(next.text) &&
                SPLIT_NUMBER_REGEX.matches(third.text)
            ) {
                val combined = if (next.text.all { it.isLetter() }) {
                    "${curr.text}${next.text} ${third.text}"
                } else {
                    "${curr.text}${next.text}${third.text}"
                }
                addOrCoalesceLine(merged, combineNormalizedLines(combined, listOf(curr, next, third)))
                i += 3
                continue
            }

            if (next != null && SPLIT_PREFIX_REGEX.matches(curr.text) && SPLIT_NUMBER_REGEX.matches(next.text)) {
                val combined = if (curr.text.all { it.isLetter() }) {
                    "${curr.text} ${next.text}"
                } else {
                    "${curr.text}${next.text}"
                }
                addOrCoalesceLine(merged, combineNormalizedLines(combined, listOf(curr, next)))
                i += 2
                continue
            }

            if (next != null && SPLIT_SIGNED_NUMBER_REGEX.matches(curr.text) && SPLIT_SUFFIX_CURRENCY_REGEX.matches(next.text)) {
                val combined = "${curr.text} ${next.text}"
                addOrCoalesceLine(merged, combineNormalizedLines(combined, listOf(curr, next)))
                i += 2
                continue
            }

            addOrCoalesceLine(merged, curr)
            i++
        }
        return merged
    }

    private fun buildRawNormalizedLines(snapshot: ScreenSnapshot): List<NormalizedLine> {
        if (snapshot.texts.isEmpty()) {
            return snapshot.nodes.flatMap { node ->
                node.text.split('\n', '\r').mapNotNull { part ->
                    val cleaned = cleanLineText(part)
                    cleaned.takeIf { it.isNotEmpty() }?.let {
                        NormalizedLine(it, node.topPx, node.heightPx, node.isContentDesc, node.isVisibleToUser)
                    }
                }
            }
        }
        if (snapshot.nodes.isEmpty()) {
            return snapshot.texts.flatMap { text ->
                text.split('\n', '\r').mapNotNull { part ->
                    val cleaned = cleanLineText(part)
                    cleaned.takeIf { it.isNotEmpty() }?.let { NormalizedLine(it) }
                }
            }
        }

        val cleanedNodes = snapshot.nodes.flatMap { node ->
            node.text.split('\n', '\r').mapNotNull { part ->
                val cleaned = cleanLineText(part)
                cleaned.takeIf { it.isNotEmpty() }?.let {
                    NormalizedLine(it, node.topPx, node.heightPx, node.isContentDesc, node.isVisibleToUser)
                }
            }
        }
        var nodeCursor = 0
        return snapshot.texts.flatMap { rawText ->
            rawText.split('\n', '\r').mapNotNull { part ->
                val cleaned = cleanLineText(part)
                if (cleaned.isEmpty()) return@mapNotNull null
                var matched: NormalizedLine? = null
                val limit = minOf(nodeCursor + 6, cleanedNodes.size)
                for (k in nodeCursor until limit) {
                    if (cleanedNodes[k].text == cleaned) {
                        matched = cleanedNodes[k]
                        nodeCursor = k + 1
                        break
                    }
                }
                matched ?: NormalizedLine(cleaned)
            }
        }
    }

    private fun combineNormalizedLines(text: String, parts: List<NormalizedLine>): NormalizedLine {
        var minTop = Int.MAX_VALUE
        var maxHeight = 0
        var isDesc = false
        var anyVisible = false
        for (part in parts) {
            if (part.topPx >= 0 && part.topPx < minTop) minTop = part.topPx
            if (part.heightPx > maxHeight) maxHeight = part.heightPx
            if (part.isContentDesc) isDesc = true
            if (part.isVisibleToUser) anyVisible = true
        }
        return NormalizedLine(
            text = text,
            topPx = if (minTop == Int.MAX_VALUE) -1 else minTop,
            heightPx = maxHeight,
            isContentDesc = isDesc,
            isVisibleToUser = anyVisible
        )
    }

    private fun hasMixedVisibility(snapshot: ScreenSnapshot): Boolean {
        if (snapshot.nodes.isEmpty()) return false
        var hasVisible = false
        var hasInvisible = false
        for (node in snapshot.nodes) {
            if (node.isVisibleToUser) hasVisible = true else hasInvisible = true
            if (hasVisible && hasInvisible) return true
        }
        return false
    }

    /**
     * 当节点树同时包含可见与不可见节点时，仅当可见节点中存在非纯外壳(chrome)的真实前景内容时才隔离不可见背景行；
     * 若全树不可见或仅 Activity 顶部导航栏可见（典型微信 WebView/XWeb 场景），无条件回退全部行确保 0 退化。
     */
    private fun selectEffectiveLinesForParse(
        snapshot: ScreenSnapshot,
        normalizedLines: List<NormalizedLine>
    ): List<NormalizedLine> {
        if (!hasMixedVisibility(snapshot)) return normalizedLines
        val visibleOnly = normalizedLines.filter { it.isVisibleToUser }
        if (visibleOnly.isEmpty()) return normalizedLines
        val hasSubstantiveForeground = visibleOnly.any { !isChromeOnlyVisibleLine(it.text) }
        return if (hasSubstantiveForeground) visibleOnly else normalizedLines
    }

    private fun selectVisibleLinesForState(
        snapshot: ScreenSnapshot,
        normalizedLines: List<NormalizedLine>
    ): List<NormalizedLine> {
        if (!hasMixedVisibility(snapshot)) return normalizedLines
        val visibleOnly = normalizedLines.filter { it.isVisibleToUser }
        if (visibleOnly.isEmpty()) return normalizedLines
        val hasSubstantiveForeground = visibleOnly.any { !isChromeOnlyVisibleLine(it.text) }
        return if (hasSubstantiveForeground) visibleOnly else normalizedLines
    }

    private fun selectVisibleLowerLines(
        snapshot: ScreenSnapshot,
        normalizedLines: List<NormalizedLine>
    ): List<String> = selectEffectiveLinesForParse(snapshot, normalizedLines)
        .map { it.text.lowercase(Locale.ROOT) }

    private fun isChromeOnlyVisibleLine(text: String): Boolean {
        val lower = text.trim().lowercase(Locale.ROOT)
        if (lower.isEmpty()) return true
        if (lower in WEBVIEW_CHROME_ONLY_WORDS) return true
        return lower.startsWith("网页由") || lower.startsWith("该网页由") || lower.startsWith("此网页由")
    }

    private fun matchesChatBubbleMarker(lowerLine: String, marker: String): Boolean {
        if (!lowerLine.contains(marker)) return false
        if (marker == "查看红包" &&
            (lowerLine.contains("查看红包记录") || lowerLine.contains("查看红包详情"))
        ) {
            return false
        }
        return true
    }

    private fun addOrCoalesceLine(merged: MutableList<NormalizedLine>, item: NormalizedLine) {
        val last = merged.lastOrNull()
        val isSingleDigit = item.text.length == 1 && item.text[0].isDigit()
        if (last != null &&
            (!isSingleDigit || last.isContentDesc != item.isContentDesc) &&
            last.text == item.text
        ) {
            merged[merged.lastIndex] = combineNormalizedLines(item.text, listOf(last, item))
        } else {
            merged.add(item)
        }
    }

    private fun extractFields(lines: List<String>): FieldExtractionResult {
        val result = mutableListOf<ExtractedField>()
        val ignoredIndices = LinkedHashSet<Int>()
        var i = 0
        while (i < lines.size) {
            val line = lines[i]

            val colonIdx = findKeySeparatorIndex(line)
            if (colonIdx > 0) {
                val rawLabel = line.substring(0, colonIdx).trim()
                val key = matchFieldKey(rawLabel)
                if (key != null) {
                    val inlineVal = line.substring(colonIdx + 1).trim()
                    if (key == FieldKey.IGNORED_AMOUNT) {
                        if (inlineVal.isNotEmpty()) {
                            val inlineActual = INLINE_ACTUAL_PAID_REGEX.find(line)?.groupValues?.getOrNull(1)?.trim().orEmpty()
                            if (inlineActual.isNotEmpty()) {
                                result.add(ExtractedField(FieldKey.ACTUAL_AMOUNT, "实付", inlineActual, i, i))
                                i++
                                continue
                            }
                            ignoredIndices.add(i)
                            result.add(ExtractedField(key, rawLabel, inlineVal, i, i))
                            i = tryConsumeIgnoredNextLine(lines, i, rawLabel, inlineVal, result, ignoredIndices)
                            continue
                        } else {
                            i = consumeIgnoredTail(lines, i, rawLabel, result, ignoredIndices)
                            continue
                        }
                    }

                    if (inlineVal.isNotEmpty()) {
                        val isAmbiguousStatusAmount = key == FieldKey.ACTUAL_AMOUNT &&
                            (rawLabel == "已支付" || rawLabel == "已付")
                        if (!isPlaceholderFieldValue(inlineVal) &&
                            (!isAmbiguousStatusAmount || looksLikeAmountLineValue(inlineVal))
                        ) {
                            result.add(ExtractedField(key, rawLabel, inlineVal, i, i))
                        }
                        i++
                        continue
                    } else {
                        val nextLine = lines.getOrNull(i + 1)
                        val isAmbiguousStatusAmount = key == FieldKey.ACTUAL_AMOUNT &&
                            (rawLabel == "已支付" || rawLabel == "已付")
                        if (!isAmbiguousStatusAmount || looksLikeAmountLineValue(nextLine)) {
                            if (canConsumeNextLineValue(key, nextLine)) {
                                result.add(ExtractedField(key, rawLabel, nextLine!!, i + 1, i))
                                i += 2
                                continue
                            }
                            if (nextLine != null && isPlaceholderFieldValue(nextLine)) {
                                i += 2
                                continue
                            }
                        }
                    }
                }
            }

            val exactKey = matchFieldKey(line)
            if (exactKey != null) {
                if (exactKey == FieldKey.IGNORED_AMOUNT) {
                    val nextLine = lines.getOrNull(i + 1)
                    val isTopMerchantFollowedByHero = i <= 3 &&
                        nextLine != null &&
                        (isDirectionalHeroAmountLine(nextLine) ||
                            (isStandaloneAmountLine(nextLine) && !containsNoiseAmountKeyword(nextLine)))
                    if (isTopMerchantFollowedByHero) {
                        i++
                        continue
                    }
                    i = consumeIgnoredTail(lines, i, line, result, ignoredIndices)
                    continue
                }
                val nextLine = lines.getOrNull(i + 1)
                val trimmedLabel = line.trim().trimEnd(':', '：')
                val isStatusAmbiguousAmountLabel = exactKey == FieldKey.ACTUAL_AMOUNT &&
                    (trimmedLabel == "已支付" || trimmedLabel == "已付")
                if (isStatusAmbiguousAmountLabel && !looksLikeAmountLineValue(nextLine)) {
                    i++
                    continue
                }
                if (canConsumeNextLineValue(exactKey, nextLine)) {
                    result.add(ExtractedField(exactKey, line, nextLine!!, i + 1, i))
                    i += 2
                    continue
                }
                if (nextLine != null && isPlaceholderFieldValue(nextLine)) {
                    i += 2
                    continue
                }
            }

            val spaceField = matchSpaceSeparatedField(line)
            if (spaceField != null) {
                val (key, label, value) = spaceField
                if (key == FieldKey.IGNORED_AMOUNT) {
                    val inlineActual = INLINE_ACTUAL_PAID_REGEX.find(line)?.groupValues?.getOrNull(1)?.trim().orEmpty()
                    if (inlineActual.isNotEmpty()) {
                        result.add(ExtractedField(FieldKey.ACTUAL_AMOUNT, "实付", inlineActual, i, i))
                        i++
                        continue
                    }
                    result.add(ExtractedField(key, label, value, i, i))
                    ignoredIndices.add(i)
                    i = tryConsumeIgnoredNextLine(lines, i, label, value, result, ignoredIndices)
                    continue
                } else if (!isPlaceholderFieldValue(value)) {
                    val isAmbiguousStatusAmount = key == FieldKey.ACTUAL_AMOUNT &&
                        (label == "已支付" || label == "已付")
                    if (!isAmbiguousStatusAmount || looksLikeAmountLineValue(value)) {
                        result.add(ExtractedField(key, label, value, i, i))
                    }
                }
            } else {
                val inlineActual = INLINE_ACTUAL_PAID_REGEX.find(line)?.groupValues?.getOrNull(1)?.trim().orEmpty()
                if (inlineActual.isNotEmpty() && !line.contains("不实付") && !line.contains("非实付")) {
                    result.add(ExtractedField(FieldKey.ACTUAL_AMOUNT, "实付", inlineActual, i, i))
                } else if (!containsNoiseAmountKeyword(line) && !isMixedPaymentBreakdownLine(line)) {
                    val channelMatch = CHANNEL_PREFIXED_ACTUAL_PAID_REGEX.matchEntire(line.trim())
                    if (channelMatch != null) {
                        val channelLabel = channelMatch.groupValues[1].trim()
                        val amountText = channelMatch.groupValues[2].trim()
                        val compactAmount = amountText.replace(WHITESPACE_RUN_REGEX, "")
                        if (channelLabel.isNotEmpty() &&
                            amountText.isNotEmpty() &&
                            !ZERO_ONLY_AMOUNT_VALUE_REGEX.matches(compactAmount)
                        ) {
                            result.add(ExtractedField(FieldKey.ACTUAL_AMOUNT, channelLabel, amountText, i, i))
                        }
                    }
                }
            }

            i++
        }
        return FieldExtractionResult(result, ignoredIndices)
    }

    private fun tryConsumeIgnoredNextLine(
        lines: List<String>,
        labelLineIndex: Int,
        rawLabel: String,
        inlineVal: String,
        result: MutableList<ExtractedField>,
        ignoredIndices: MutableSet<Int>
    ): Int {
        val nextLine = lines.getOrNull(labelLineIndex + 1)
        if (!hasDecimalOrSymbolAmount(inlineVal) &&
            !isStandaloneAmountLine(inlineVal) &&
            nextLine != null &&
            !isDirectionalHeroAmountLine(nextLine) &&
            !isStrictFieldLabelLine(nextLine) &&
            !isActionButtonOnly(nextLine) &&
            !isPlaceholderFieldValue(nextLine) &&
            !CASHIER_PAY_BUTTON_AMOUNT_REGEX.containsMatchIn(nextLine) &&
            !(DISCOUNT_NEXT_LINE_PAYMENT_EXCLUSION_REGEX.containsMatchIn(nextLine) && !containsNoiseAmountKeyword(nextLine)) &&
            looksLikeDiscountAmountLine(nextLine)
        ) {
            ignoredIndices.add(labelLineIndex + 1)
            result.add(ExtractedField(FieldKey.IGNORED_AMOUNT, rawLabel, nextLine, labelLineIndex + 1, labelLineIndex))
            return labelLineIndex + 2
        }
        return labelLineIndex + 1
    }

    private fun canConsumeNextLineValue(key: FieldKey, nextLine: String?): Boolean {
        if (nextLine == null) return false
        if (isPlaceholderFieldValue(nextLine)) return false
        if (key == FieldKey.STATUS && isKnownStatusLine(nextLine)) {
            return true
        }
        if (isActionButtonOnly(nextLine)) {
            return false
        }
        val nextStrictKey = matchStrictFieldKeyInLine(nextLine)
        return when (key) {
            // 账户余额/余额/可用余额等在独立行时为忽略余额字段，但作为收付款方式的值时必须正常读取
            FieldKey.PAYMENT_METHOD -> nextStrictKey == null ||
                (nextStrictKey == FieldKey.IGNORED_AMOUNT && isValidPaymentMethodAccountName(nextLine))
            // 商品说明/商户/分类等绝不用模糊优惠正则拒绝正当描述值（如 "收到口令红包"、"美团满30减5"）
            FieldKey.GOODS,
            FieldKey.MERCHANT,
            FieldKey.PAYEE,
            FieldKey.PAYER,
            FieldKey.META -> nextStrictKey == null ||
                (nextStrictKey == FieldKey.IGNORED_AMOUNT &&
                    findKeySeparatorIndex(nextLine) <= 0 &&
                    matchSpaceSeparatedField(nextLine) == null)
            else -> nextStrictKey == null
        }
    }

    private fun consumeIgnoredTail(
        lines: List<String>,
        labelLineIndex: Int,
        rawLabel: String,
        result: MutableList<ExtractedField>,
        ignoredIndices: MutableSet<Int>
    ): Int {
        ignoredIndices.add(labelLineIndex)
        val line1 = lines.getOrNull(labelLineIndex + 1)
        if (line1 == null ||
            isDirectionalHeroAmountLine(line1) ||
            isStrictFieldLabelLine(line1) ||
            isActionButtonOnly(line1) ||
            isPlaceholderFieldValue(line1) ||
            CASHIER_PAY_BUTTON_AMOUNT_REGEX.containsMatchIn(line1) ||
            (DISCOUNT_NEXT_LINE_PAYMENT_EXCLUSION_REGEX.containsMatchIn(line1) && !containsNoiseAmountKeyword(line1))
        ) {
            return labelLineIndex + 1
        }

        ignoredIndices.add(labelLineIndex + 1)
        result.add(ExtractedField(FieldKey.IGNORED_AMOUNT, rawLabel, line1, labelLineIndex + 1, labelLineIndex))

        // 若第 1 行已经是独立金额行或自带明确币种符号/小数金额（如 "-¥3.00"、"已优惠¥4.00"），停止继续向后吞并
        if (isStandaloneAmountLine(line1) || hasDecimalOrSymbolAmount(line1)) {
            return labelLineIndex + 2
        }

        // 第 1 行为子描述（如 "满30减5"、"使用5元立减金"），向后最多再跳 1 行跳过关联金额值（共跳 2 行）
        val line2 = lines.getOrNull(labelLineIndex + 2)
        if (line2 != null &&
            !isDirectionalHeroAmountLine(line2) &&
            !isStrictFieldLabelLine(line2) &&
            !isActionButtonOnly(line2) &&
            !isPlaceholderFieldValue(line2) &&
            looksLikeDiscountAmountLine(line2)
        ) {
            ignoredIndices.add(labelLineIndex + 2)
            result.add(ExtractedField(FieldKey.IGNORED_AMOUNT, rawLabel, line2, labelLineIndex + 2, labelLineIndex))
            return labelLineIndex + 3
        }

        return labelLineIndex + 2
    }

    private fun hasDecimalOrSymbolAmount(text: String): Boolean =
        DECIMAL_OR_CURRENCY_SYMBOL_REGEX.containsMatchIn(text)

    private fun looksLikeDiscountAmountLine(line: String): Boolean {
        val trimmed = line.trim()
        if (trimmed.isEmpty()) return false
        if (FULL_DATETIME_REGEX.containsMatchIn(trimmed) || TIME_ONLY_STRIP_REGEX.matches(trimmed)) return false
        if (isStandaloneAmountLine(trimmed)) return true
        if (containsNoiseAmountKeyword(trimmed)) return true
        return AMOUNT_TOKEN_REGEX.findAll(trimmed).any { match ->
            val sign1 = match.groupValues.getOrNull(1).orEmpty()
            val prefixCur = match.groupValues.getOrNull(2).orEmpty()
            val sign2 = match.groupValues.getOrNull(3).orEmpty()
            val numStr = match.groupValues.getOrNull(4).orEmpty()
            val suffixCur = match.groupValues.getOrNull(5).orEmpty()
            prefixCur.isNotBlank() || suffixCur.isNotBlank() ||
                sign1.isNotBlank() || sign2.isNotBlank() || numStr.contains('.')
        }
    }

    private fun findKeySeparatorIndex(line: String): Int {
        val cnColon = line.indexOf('：')
        val enColon = line.indexOf(':')
        return when {
            cnColon > 0 && enColon > 0 -> minOf(cnColon, enColon)
            cnColon > 0 -> cnColon
            enColon > 0 -> enColon
            else -> -1
        }
    }

    private fun matchStrictFieldKey(rawLabel: String): FieldKey? {
        val normalized = rawLabel.trim().trimEnd(':', '：').lowercase(Locale.ROOT)
        if (normalized.isEmpty()) return null
        FIELD_KEY_MAP[normalized]?.let { return it }

        val normalizedWithoutUnit = UNIT_SUFFIX_STRIP_REGEX.replace(normalized, "").trim()
        FIELD_KEY_MAP[normalizedWithoutUnit]?.let { return it }

        if (normalizedWithoutUnit.isEmpty() || normalizedWithoutUnit.length > 24) return null
        if (LABEL_DISQUALIFIER_REGEX.containsMatchIn(normalizedWithoutUnit)) return null

        if (PRIMARY_ACTUAL_LABEL_HINTS.any { normalizedWithoutUnit.contains(it) }) {
            return FieldKey.ACTUAL_AMOUNT
        }
        if (PRIMARY_FOREIGN_LABEL_HINTS.any { normalizedWithoutUnit.contains(it) }) {
            return FieldKey.FOREIGN_AMOUNT
        }
        if (PRIMARY_ORDER_LABEL_HINTS.any { normalizedWithoutUnit.contains(it) }) {
            return FieldKey.ORDER_AMOUNT
        }
        if (PRIMARY_AMOUNT_LABEL_HINTS.any { normalizedWithoutUnit.contains(it) }) {
            return FieldKey.AMOUNT
        }
        return null
    }

    private fun matchFieldKey(rawLabel: String): FieldKey? {
        matchStrictFieldKey(rawLabel)?.let { return it }
        val normalized = rawLabel.trim().trimEnd(':', '：').lowercase(Locale.ROOT)
        val normalizedWithoutUnit = UNIT_SUFFIX_STRIP_REGEX.replace(normalized, "").trim()
        if (normalizedWithoutUnit.isEmpty() || normalizedWithoutUnit.length > 24) return null
        if (LABEL_DISQUALIFIER_REGEX.containsMatchIn(normalizedWithoutUnit)) return null
        if (isIgnoredAmountFieldLabel(normalizedWithoutUnit)) {
            return FieldKey.IGNORED_AMOUNT
        }
        return null
    }

    private fun matchStrictFieldKeyInLine(line: String): FieldKey? {
        matchStrictFieldKey(line)?.let { return it }
        val colonIdx = findKeySeparatorIndex(line)
        if (colonIdx > 0) {
            matchStrictFieldKey(line.substring(0, colonIdx))?.let { return it }
        }
        return matchSpaceSeparatedField(line)?.first
    }

    private fun isStrictFieldLabel(line: String): Boolean = matchStrictFieldKey(line) != null

    private fun isStrictFieldLabelLine(line: String): Boolean = matchStrictFieldKeyInLine(line) != null

    private fun isIgnoredAmountFieldLabel(normalized: String): Boolean {
        if (normalized.length > 12) return false
        if (LABEL_SENTENCE_PUNCT_REGEX.containsMatchIn(normalized)) return false
        if (NON_IGNORED_LABEL_PREFIXES.any { normalized.startsWith(it) }) return false
        if (normalized in NON_IGNORED_LABEL_EXCLUSIONS) return false
        if (normalized in VALID_ACCOUNT_METHOD_LABELS) return false
        if (normalized in UI_STOP_WORDS || UI_STOP_PREFIXES.any { normalized.startsWith(it) }) return false
        if (PAY_SUCCESS_PHRASES.any { normalized == it } || IGNORED_STATUS_KEYWORDS.any { normalized == it }) return false
        if (CHAT_BUBBLE_MARKERS.any { normalized.contains(it) }) return false
        if (RED_PACKET_OWNER_TITLE_REGEX.matches(normalized) ||
            RED_PACKET_FROM_SENDER_REGEX.matches(normalized) ||
            RED_PACKET_SPLIT_SUFFIX_REGEX.matches(normalized)
        ) {
            return false
        }
        if (INACTIVE_DISCOUNT_SELECTOR_FIELD_EXCLUSION_REGEX.containsMatchIn(normalized)) return false
        return IGNORED_FIELD_LABEL_REGEX.containsMatchIn(normalized)
    }

    private fun isValidPaymentMethodAccountName(line: String): Boolean =
        line.trim().lowercase(Locale.ROOT) in VALID_ACCOUNT_METHOD_LABELS

    private fun isPlaceholderFieldValue(value: String): Boolean {
        val lower = value.trim().lowercase(Locale.ROOT)
        return lower in PLACEHOLDER_FIELD_VALUES ||
            PLACEHOLDER_FIELD_PREFIXES.any { lower.startsWith(it) }
    }

    private fun isActionButtonOnly(line: String): Boolean =
        line.trim().lowercase(Locale.ROOT) in ACTION_ONLY_WORDS

    private fun isKnownStatusLine(line: String): Boolean {
        val lower = line.trim().lowercase(Locale.ROOT)
        return PAY_SUCCESS_PHRASES.any { lower == it } ||
            IGNORED_STATUS_KEYWORDS.any { lower == it } ||
            STATUS_ANCHOR_PHRASES.any { lower == it }
    }

    private fun matchSpaceSeparatedField(line: String): Triple<FieldKey, String, String>? {
        val lower = line.lowercase(Locale.ROOT)
        for ((prefix, key) in SPACE_SEPARATED_PREFIXES) {
            if (lower.startsWith(prefix) && line.length > prefix.length) {
                val nextChar = line[prefix.length]
                val isSpace = nextChar == ' ' || nextChar == '\t'
                val isCompactAmountOrOrder = key in COMPACT_PREFIX_KEYS &&
                    (nextChar.isDigit() || nextChar in COMPACT_AMOUNT_LEAD_CHARS)
                if (isSpace || isCompactAmountOrOrder) {
                    val value = line.substring(prefix.length).trim()
                    if (value.isNotEmpty()) {
                        return Triple(key, line.substring(0, prefix.length), value)
                    }
                }
            }
        }
        return null
    }

    private fun hasNumericKeypadInputScreen(lowerLines: List<String>): Boolean {
        val distinctDigits = lowerLines
            .asSequence()
            .map { it.trim() }
            .filter { it.length == 1 && it[0] in '0'..'9' }
            .toSet()
        return distinctDigits.size >= 8
    }

    private fun classifyPageInternal(
        packageName: String,
        className: String,
        lines: List<String>,
        visibleLowerLines: List<String> = lines.map { it.lowercase(Locale.ROOT) },
        fields: List<ExtractedField>,
        ignoredLineIndices: Set<Int> = emptySet()
    ): Pair<ScreenPageKind, String> {
        if (isBlockedChatOrFeedWindow(packageName, className)) {
            return ScreenPageKind.UNKNOWN to "聊天或服务号对话框不触发"
        }

        val lowerLines = lines.map { it.lowercase(Locale.ROOT) }
        val lowerJoined = lowerLines.joinToString("\n")

        if (CHAT_STRONG_MARKERS.any { lowerJoined.contains(it) }) {
            return ScreenPageKind.UNKNOWN to "聊天或服务号对话框不触发"
        }
        if (lowerLines.contains("表情") && lowerLines.contains("发送")) {
            return ScreenPageKind.UNKNOWN to "聊天或服务号对话框不触发"
        }
        if ((lowerLines.contains("通讯录") && lowerLines.contains("发现")) ||
            (lowerLines.contains("首页") && lowerLines.contains("理财") && lowerLines.contains("我的")) ||
            (lowerLines.contains("消息") && lowerLines.contains("联系人") && lowerLines.contains("动态"))
        ) {
            return ScreenPageKind.UNKNOWN to ""
        }

        val pkgLower = packageName.lowercase(Locale.ROOT)
        if (pkgLower in ECOMMERCE_AND_DELIVERY_PACKAGES) {
            return classifyEcommerceOrTakeoutPage(lines, lowerLines, visibleLowerLines, fields, ignoredLineIndices)
        }

        if (pkgLower in PHONE_WALLET_PACKAGES) {
            val hasTransitNoise = lowerLines.any { line ->
                TRANSIT_NON_PAYMENT_NOISE_KEYWORDS.any { line.contains(it) }
            }
            if (hasTransitNoise) {
                val hasExplicitDeductWithAmount = lines.any { line ->
                    val l = line.lowercase(Locale.ROOT)
                    !l.contains("失败") &&
                        !containsNoiseAmountKeyword(line) &&
                        TRANSIT_DEDUCT_PHRASES.any { l.contains(it) } &&
                        AMOUNT_TOKEN_REGEX.findAll(stripNonAmountClauses(line)).any { m ->
                            val num = m.groupValues.getOrNull(4).orEmpty()
                            (MoneyAmount.parseToMicros(num) ?: 0L) > 0L
                        }
                }
                if (!hasExplicitDeductWithAmount) {
                    return ScreenPageKind.UNKNOWN to "交通卡非扣费状态页面"
                }
            }

            val hasTransitCue = lowerLines.any { line ->
                TRANSIT_VOUCHER_CUES.any { line.contains(it) }
            }
            val hasTransitResultPhrase = lowerLines.any { line ->
                TRANSIT_RESULT_PHRASES.any { line.contains(it) }
            }
            val hasValidAmount = fields.any { it.key in EXTRACTED_AMOUNT_KEYS } ||
                lines.any { line ->
                    !containsNoiseAmountKeyword(line) &&
                        AMOUNT_TOKEN_REGEX.findAll(stripNonAmountClauses(line)).any { m ->
                            val num = m.groupValues.getOrNull(4).orEmpty()
                            val hasCur = m.groupValues.getOrNull(2).orEmpty().isNotBlank() ||
                                m.groupValues.getOrNull(5).orEmpty().isNotBlank()
                            val hasSign = m.groupValues.getOrNull(1).orEmpty().isNotBlank() ||
                                m.groupValues.getOrNull(3).orEmpty().isNotBlank()
                            (hasCur || hasSign || num.contains('.')) &&
                                (MoneyAmount.parseToMicros(num) ?: 0L) > 0L
                        }
                }
            val isPreRecharge = lowerLines.any { line ->
                line.contains("待充值") || line.contains("立即充值") ||
                    line.contains("确认充值") || line.contains("选择充值金额")
            }
            if (hasTransitCue && hasTransitResultPhrase && hasValidAmount && !isPreRecharge) {
                return ScreenPageKind.PAY_SUCCESS to ""
            }
        }

        if (isUnopenedWeChatRedPacketWindow(packageName, className, lines, lowerLines)) {
            return ScreenPageKind.UNKNOWN to "未拆开或发红包准备弹窗，不触发记账"
        }

        val isWeChatTransferDetail = isWeChatTransferDetailWindow(
            packageName = packageName,
            className = className,
            lines = lines,
            lowerLines = lowerLines,
            fields = fields,
            ignoredLineIndices = ignoredLineIndices
        )
        if (isWeChatTransferDetail) {
            return ScreenPageKind.BILL_DETAIL to ""
        }

        val isWeChatRedPacket = isWeChatRedPacketDetail(
            packageName = packageName,
            className = className,
            lines = lines,
            lowerLines = lowerLines,
            fields = fields
        )
        if (isWeChatRedPacket) {
            if (hasUnopenedRedPacketButton(lines)) {
                return ScreenPageKind.UNKNOWN to "未拆开的微信红包封面，不触发记账"
            }
            if (hasSubstantiveWeChatRedPacketDetailContent(lines, lowerLines, fields, ignoredLineIndices)) {
                return ScreenPageKind.BILL_DETAIL to ""
            }
            return ScreenPageKind.UNKNOWN to ""
        }

        if (isUnopenedAlipayRedPacketWindow(packageName, className, lines, lowerLines, fields)) {
            return ScreenPageKind.UNKNOWN to "未拆开或发红包准备弹窗，不触发记账"
        }

        if (isAlipayMarketingRedPacketPage(packageName, className, lowerLines, fields)) {
            return ScreenPageKind.UNKNOWN to "支付宝营销领券或活动红包页，不触发记账"
        }

        val isAlipayRedPacket = isAlipayRedPacketDetail(
            packageName = packageName,
            className = className,
            lines = lines,
            lowerLines = lowerLines,
            fields = fields
        )
        if (isAlipayRedPacket) {
            if (hasUnopenedRedPacketButton(lines)) {
                return ScreenPageKind.UNKNOWN to "未拆开的支付宝红包封面，不触发记账"
            }
            if (hasSubstantiveAlipayRedPacketDetailContent(lines, lowerLines, fields, ignoredLineIndices)) {
                return ScreenPageKind.BILL_DETAIL to ""
            }
            return ScreenPageKind.UNKNOWN to ""
        }

        if (isUnopenedQqRedPacketWindow(packageName, className, lines, lowerLines, fields)) {
            return ScreenPageKind.UNKNOWN to "未拆开或发红包准备弹窗，不触发记账"
        }

        val isQqRedPacket = isQqRedPacketDetail(
            packageName = packageName,
            className = className,
            lines = lines,
            lowerLines = lowerLines,
            fields = fields
        )
        if (isQqRedPacket) {
            if (hasUnopenedRedPacketButton(lines)) {
                return ScreenPageKind.UNKNOWN to "未拆开的QQ红包封面，不触发记账"
            }
            if (hasSubstantiveQqRedPacketDetailContent(lines, lowerLines, fields, ignoredLineIndices)) {
                return ScreenPageKind.BILL_DETAIL to ""
            }
            return ScreenPageKind.UNKNOWN to ""
        }

        val distinctDetailKeys = fields
            .map { it.key }
            .filter { it in DETAIL_SIGNAL_KEYS }
            .toSet()
            .size

        val hasDetailHeader = lowerLines.any { line ->
            DETAIL_HEADER_KEYWORDS.any { line == it || line.startsWith("$it ") || line.startsWith("$it·") }
        }
        val hasDetailAnchorMarker = DETAIL_ANCHOR_MARKERS.any { marker ->
            lowerLines.any { it.contains(marker) }
        }
        val strongDetailOnlyCount = fields
            .map { it.key }
            .filter { it == FieldKey.TIME || it == FieldKey.ORDER_NO || it == FieldKey.STATUS }
            .toSet()
            .size

        // 微信支付服务号对话框底部菜单特征（优先于任何支付成功短语，严格屏蔽服务号消息流）
        val hasServiceBottomMenu = (lowerLines.contains("我的账单") && lowerLines.contains("支付服务")) ||
            (lowerLines.contains("我的账单") && lowerLines.contains("更多服务")) ||
            (lowerLines.contains("账单") && lowerLines.contains("支付服务"))
        if (hasServiceBottomMenu) {
            return ScreenPageKind.UNKNOWN to "聊天或服务号对话框不触发"
        }

        // 同一屏幕重复出现 ≥ 2 次同种凭证字段键（服务号/消息流滑动多张卡片）
        val voucherKeyCounts = HashMap<String, Int>(4)
        for (line in lowerLines) {
            val matchedKey = matchRepeatedVoucherKey(line) ?: continue
            val nextCount = (voucherKeyCounts[matchedKey] ?: 0) + 1
            if (nextCount >= 2) {
                return ScreenPageKind.UNKNOWN to "聊天或服务号对话框不触发"
            }
            voucherKeyCounts[matchedKey] = nextCount
        }

        val hasStrictPaySuccessPhrase = hasStrictPaySuccessResultPhrase(lines, fields)
        val hasPrepayCheckoutMarker = visibleLowerLines.any { line ->
            PREPAY_CHECKOUT_MARKERS.any { line == it || line.startsWith(it) }
        }
        val isWeChatOrAlipay = packageName.equals(PKG_WECHAT, ignoreCase = true) ||
            packageName.equals(PKG_ALIPAY, ignoreCase = true)
        val doneKeywords = if (isWeChatOrAlipay) {
            WALLET_STRICT_DONE_ANCHOR_KEYWORDS
        } else {
            DONE_ANCHOR_KEYWORDS
        }
        val hasDoneAnchor = lowerLines.any { line ->
            doneKeywords.any { line == it || line.startsWith("$it(") || line.startsWith("$it（") }
        }
        val isLikelyRealPaySuccessWithPromo = hasStrictPaySuccessPhrase &&
            !hasPrepayCheckoutMarker &&
            (hasDoneAnchor ||
                isWeChatStrictPayWindowClass(packageName, className) ||
                hasValidStandalonePositiveAmountLine(lines, ignoredLineIndices))

        // 微信支付 / 支付宝服务号通知卡片标题（若已有账单详情头、详情锚点或 >=2 个强详情字段，避免误杀含「微信支付分」的真实账单；
        // 真实支付成功页底部常带「微信支付分 / 微信支付小助手」推广位，需避免误杀，但仍严格拦截「微信支付凭证 / 付款成功通知」等服务号卡片）
        val blockedServiceCardTitles = if (isLikelyRealPaySuccessWithPromo) {
            SERVICE_CARD_TITLES.filterNot { it in PAY_SUCCESS_PROMO_SERVICE_TITLES }
        } else {
            SERVICE_CARD_TITLES
        }
        if (!hasDetailHeader &&
            !hasDetailAnchorMarker &&
            strongDetailOnlyCount < 2 &&
            blockedServiceCardTitles.any { title -> lowerLines.any { it.contains(title) } }
        ) {
            return ScreenPageKind.UNKNOWN to "聊天或服务号对话框不触发"
        }

        // 聊天红包 / 转账消息气泡强特征（排除带完整账单服务锚点的真实详情页；
        // 真实支付成功页底部优惠卡片常带「点击领取 / 领取红包」，仅对这两项营销文案在强支付成功页上豁免，其余聊天红包/转账气泡词保持 100% 严格屏蔽）
        val blockedChatBubbleMarkers = if (isLikelyRealPaySuccessWithPromo) {
            CHAT_BUBBLE_MARKERS.filterNot { it in PAY_SUCCESS_PROMO_BUBBLE_MARKERS }
        } else {
            CHAT_BUBBLE_MARKERS
        }
        if (!hasDetailAnchorMarker &&
            strongDetailOnlyCount < 2 &&
            blockedChatBubbleMarkers.any { marker -> lowerLines.any { matchesChatBubbleMarker(it, marker) } }
        ) {
            return ScreenPageKind.UNKNOWN to "聊天或服务号对话框不触发"
        }

        // 支付宝服务号/聊天助手通知（无真实账单详情头与完整字段时屏蔽）
        if (packageName.equals(PKG_ALIPAY, ignoreCase = true) &&
            !hasDetailHeader &&
            strongDetailOnlyCount < 2 &&
            ALIPAY_FEED_CARD_MARKERS.any { marker -> lowerLines.any { it.contains(marker) } }
        ) {
            return ScreenPageKind.UNKNOWN to "聊天或服务号对话框不触发"
        }

        val timeFieldValueLines = fields
            .asSequence()
            .filter { it.key == FieldKey.TIME }
            .map { it.lineIndex }
            .toSet()
        val chatTimeDividerCount = lowerLines.withIndex().count { (idx, line) ->
            idx !in timeFieldValueLines && CHAT_TIME_DIVIDER_REGEX.matches(line)
        }
        val cardJumpDetailCount = lowerLines.count { line ->
            CARD_JUMP_DETAIL_BUTTONS.any { btn -> line == btn || line.contains(btn) }
        }
        val hasCardJumpDetailButton = cardJumpDetailCount > 0

        if (cardJumpDetailCount >= 2) {
            return ScreenPageKind.UNKNOWN to "聊天或服务号对话框不触发"
        }
        if (chatTimeDividerCount >= 2 && (hasCardJumpDetailButton || (!hasDetailHeader && !hasDetailAnchorMarker))) {
            return ScreenPageKind.UNKNOWN to "聊天或服务号对话框不触发"
        }

        // 仅当顶部 6 行内出现“全部账单/月账单/筛选”等列表页特征且不存在任何详情页锚点时，才判为账单列表页（避免微信详情页底部的“全部账单”按钮误杀）
        val topLines = lowerLines.take(6)
        val isBillListOverview = (BILL_LIST_MARKERS.any { marker -> topLines.any { it == marker || it.contains(marker) } } ||
            (topLines.any { it == "账单" || it == "我的账单" } &&
                lowerLines.any { it == "支出" || it.startsWith("支出 ") || it.startsWith("支出¥") } &&
                lowerLines.any { it == "收入" || it.startsWith("收入 ") || it.startsWith("收入¥") })) &&
            !hasDetailHeader &&
            !hasDetailAnchorMarker &&
            distinctDetailKeys < 2

        if (isBillListOverview) {
            return ScreenPageKind.UNKNOWN to ""
        }

        val hasPaySuccessPhrase = lines.take(16).any { line ->
            val lower = line.lowercase(Locale.ROOT)
            !lower.contains('?') && !lower.contains('？') &&
                PAY_SUCCESS_PHRASES.any { phrase ->
                    lower == phrase ||
                        lower.startsWith("$phrase ") ||
                        lower.startsWith("$phrase，") ||
                        lower.startsWith("$phrase!") ||
                        lower.startsWith("$phrase！")
                }
        } || fields.any { field ->
            field.key == FieldKey.STATUS && PAY_SUCCESS_PHRASES.any {
                field.value.lowercase(Locale.ROOT).contains(it)
            }
        }

        if (hasNumericKeypadInputScreen(lowerLines) &&
            !hasPaySuccessPhrase &&
            !hasDetailHeader &&
            !hasDetailAnchorMarker &&
            strongDetailOnlyCount < 2
        ) {
            return ScreenPageKind.UNKNOWN to "待付款/输入金额页面不触发"
        }

        val isQrAmountInputOrPrepayScreen = !hasPaySuccessPhrase &&
            !hasDetailHeader &&
            !hasDetailAnchorMarker &&
            strongDetailOnlyCount < 2 &&
            visibleLowerLines.any { line ->
                line == "付款" || line == "立即付款" || line == "确认付款" || line == "支付"
            } &&
            visibleLowerLines.any { line ->
                line.startsWith("付款给") ||
                    line.contains("向商家付款") ||
                    line.contains("向商户付款") ||
                    line.contains("给商户付款") ||
                    line == "消费金额" ||
                    line == "添加备注信息"
            }
        if (isQrAmountInputOrPrepayScreen) {
            return ScreenPageKind.UNKNOWN to "待付款/收银台页面不触发"
        }

        if (hasPrepayCheckoutMarker &&
            !hasPaySuccessPhrase &&
            !hasDetailHeader &&
            !hasDetailAnchorMarker &&
            strongDetailOnlyCount < 2
        ) {
            return ScreenPageKind.UNKNOWN to "待付款/收银台页面不触发"
        }

        val hasStrictResultDoneButton = lowerLines.any { line ->
            STRICT_PAY_RESULT_DONE_BUTTONS.any { line == it || line.startsWith("$it(") || line.startsWith("$it（") }
        }

        // 服务号消息卡片常包含“查看账单详情 / 点击查看详情 / 查看消费明细”按钮：
        // 仅当卡片跳转按钮是主体（>=2 个跳转按钮，或无详情头/锚点/强详情字段且非真实支付成功页）时才判为服务号卡片
        if (hasCardJumpDetailButton) {
            val isCardJumpMainBody = cardJumpDetailCount >= 2 ||
                (!hasDetailHeader && !hasDetailAnchorMarker && strongDetailOnlyCount == 0)
            val isRealPayResultWithJump = hasPaySuccessPhrase &&
                hasStrictResultDoneButton &&
                !hasDetailAnchorMarker &&
                strongDetailOnlyCount == 0 &&
                chatTimeDividerCount == 0
            if (isCardJumpMainBody && !isRealPayResultWithJump) {
                return ScreenPageKind.UNKNOWN to "聊天或服务号对话框不触发"
            }
        }

        // 支付结果页常伴随“支付成功 + 完成 + 商户/支付方式”，但不含时间/单号/状态或独立详情标题/详情服务锚点
        val isPaySuccessResultLayout = hasPaySuccessPhrase && hasDoneAnchor &&
            !hasStandaloneDetailTitleWithoutDone(lowerLines) &&
            !hasDetailAnchorMarker &&
            strongDetailOnlyCount == 0
        if (strongDetailOnlyCount >= 2 ||
            hasDetailAnchorMarker ||
            (distinctDetailKeys >= 2 && !isPaySuccessResultLayout) ||
            (hasDetailHeader && !isPaySuccessResultLayout)
        ) {
            return ScreenPageKind.BILL_DETAIL to ""
        }

        if (hasPaySuccessPhrase) {
            val isWeChat = packageName.equals(PKG_WECHAT, ignoreCase = true)
            val isAlipay = packageName.equals(PKG_ALIPAY, ignoreCase = true)
            val hasBankOrDetailAnchor = hasDoneAnchor || hasDetailHeader || distinctDetailKeys >= 1 ||
                lowerLines.any { line ->
                    BANK_RESULT_ANCHORS.any { line.contains(it) }
                }
            val matched = when {
                isWeChat -> hasDoneAnchor || hasDetailHeader || distinctDetailKeys >= 1 ||
                    (hasStrictPaySuccessPhrase &&
                        !hasPrepayCheckoutMarker &&
                        hasValidStandalonePositiveAmountLine(lines, ignoredLineIndices))
                isAlipay -> hasDoneAnchor || hasDetailHeader || distinctDetailKeys >= 1 ||
                    (!hasPrepayCheckoutMarker && hasValidStandalonePositiveAmountLine(lines, ignoredLineIndices))
                else -> hasBankOrDetailAnchor
            }
            if (matched) {
                return ScreenPageKind.PAY_SUCCESS to ""
            }
        }

        return ScreenPageKind.UNKNOWN to ""
    }

    private fun classifyEcommerceOrTakeoutPage(
        lines: List<String>,
        lowerLines: List<String>,
        visibleLowerLines: List<String>,
        fields: List<ExtractedField>,
        ignoredLineIndices: Set<Int>
    ): Pair<ScreenPageKind, String> {
        if (isOrderListTabsOrHeader(visibleLowerLines)) {
            return ScreenPageKind.UNKNOWN to "订单列表页不触发"
        }
        val visibleTopLines = visibleLowerLines.take(6)
        if (ECOMMERCE_HARD_BLOCKERS.any { blocker -> visibleLowerLines.any { it.contains(blocker) } } ||
            hasHardCartOrShoppingBlocker(visibleLowerLines) ||
            visibleTopLines.any { it == "我的订单" }
        ) {
            return ScreenPageKind.UNKNOWN to "电商非已支付订单页不触发"
        }

        // 订单列表多卡片防误触：出现 >= 2 次订单号 / 实付 / 再来一单 / 查看物流 / 确认收货
        val repeatedOrderNoCount = lowerLines.count { line ->
            REPEATED_ORDER_NO_LINE_REGEX.containsMatchIn(line)
        }
        val repeatedActualPaidCount = lowerLines.count { line ->
            REPEATED_ACTUAL_PAID_LINE_REGEX.containsMatchIn(line)
        }
        val repeatedAgainCount = lowerLines.count { it.contains("再来一单") }
        val repeatedLogisticsCount = lowerLines.count { it.contains("查看物流") }
        val repeatedConfirmReceiptCount = lowerLines.count { it.contains("确认收货") }
        if (repeatedOrderNoCount >= 2 ||
            repeatedActualPaidCount >= 2 ||
            repeatedAgainCount >= 2 ||
            repeatedLogisticsCount >= 2 ||
            repeatedConfirmReceiptCount >= 2
        ) {
            return ScreenPageKind.UNKNOWN to "订单列表多卡片页面不触发"
        }

        val hasPaidStatus = lowerLines.any { line ->
            ORDER_PAID_STATUS_KEYWORDS.any { line.contains(it) }
        } || fields.any { field ->
            field.key == FieldKey.STATUS && ORDER_PAID_STATUS_KEYWORDS.any {
                field.value.lowercase(Locale.ROOT).contains(it)
            }
        }

        val hasOrderAnchorOrNo = fields.any { it.key == FieldKey.ORDER_NO } ||
            lowerLines.any { line ->
                ORDER_DETAIL_ANCHORS.any { line.contains(it) } ||
                    ETA_DELIVERY_ANCHOR_REGEX.containsMatchIn(line)
            }

        val hasActualPaidAmount = fields.any {
            it.key == FieldKey.ACTUAL_AMOUNT && it.value.any(Char::isDigit)
        } || lowerLines.any { line ->
            ACTUAL_PAID_HINT_REGEX.containsMatchIn(line)
        }

        val hasSubtotalOrTotalAmount = !hasActualPaidAmount &&
            hasSubtotalOrTotalAmount(lines, ignoredLineIndices)
        val hasStoredGiftCardPayment = !hasActualPaidAmount &&
            !hasSubtotalOrTotalAmount &&
            extractStoredGiftCardPayment(lines) != null

        val hasPaySuccessPhrase = lowerLines.take(16).any { line ->
            !line.contains('?') && !line.contains('？') &&
                PAY_SUCCESS_PHRASES.any { phrase ->
                    line == phrase ||
                        line.startsWith("$phrase ") ||
                        line.startsWith("$phrase，") ||
                        line.startsWith("$phrase!") ||
                        line.startsWith("$phrase！")
                }
        }
        val hasStrictDone = lowerLines.any { line ->
            STRICT_PAY_RESULT_DONE_BUTTONS.any { line == it || line.startsWith("$it(") || line.startsWith("$it（") }
        }
        val hasEcommercePaySuccessAction = lowerLines.any { line ->
            ECOMMERCE_PAY_SUCCESS_ACTION_WORDS.any { line == it || line.startsWith("$it(") || line.startsWith("$it（") } ||
                (line.length <= 20 &&
                    !line.contains('?') && !line.contains('？') &&
                    EXPLICIT_VIEW_ORDER_DETAIL_PHRASES.any { line.contains(it) })
        }
        val hasFulfillmentStatus = lowerLines.any { line ->
            ORDER_FULFILLMENT_STATUS_KEYWORDS.any { line.contains(it) }
        }
        val isPurePaySuccessLayout = hasPaySuccessPhrase &&
            (hasStrictDone || lowerLines.any { line ->
                PURE_ECOMMERCE_PAY_RESULT_BUTTONS.any { line == it || line.startsWith("$it(") || line.startsWith("$it（") }
            }) &&
            fields.none { it.key == FieldKey.ORDER_NO } &&
            !hasFulfillmentStatus

        if (hasPaidStatus &&
            hasOrderAnchorOrNo &&
            (hasActualPaidAmount || hasSubtotalOrTotalAmount || hasStoredGiftCardPayment) &&
            !isPurePaySuccessLayout
        ) {
            return ScreenPageKind.ORDER_DETAIL to ""
        }

        if (hasPaySuccessPhrase && (
                hasStrictDone ||
                    hasEcommercePaySuccessAction ||
                    hasActualPaidAmount ||
                    hasValidStandalonePositiveAmountLine(lines, ignoredLineIndices)
                )
        ) {
            return ScreenPageKind.PAY_SUCCESS to ""
        }

        return ScreenPageKind.UNKNOWN to "电商非已支付订单页不触发"
    }

    private fun truncateBottomRecommendationFeed(normalizedLines: List<NormalizedLine>): List<NormalizedLine> {
        var cutIndex = normalizedLines.size
        for ((index, item) in normalizedLines.withIndex()) {
            if (index < 2) continue
            val trimmed = item.text.trim()
            if (trimmed.length > 20) continue
            val lower = trimmed.lowercase(Locale.ROOT)
            if (ECOMMERCE_RECOMMENDATION_BOUNDARY_KEYWORDS.any { lower.contains(it) }) {
                cutIndex = index
                break
            }
        }

        val working = if (cutIndex < normalizedLines.size) {
            normalizedLines.subList(0, cutIndex)
        } else {
            normalizedLines
        }

        if (!hasPaidResultTopAnchor(working)) {
            return working
        }

        for ((index, item) in working.withIndex()) {
            if (index < 2) continue
            val trimmed = item.text.trim()
            if (trimmed.isEmpty()) continue
            val lower = trimmed.lowercase(Locale.ROOT)

            if (trimmed.length <= 24 && PAY_RESULT_REWARD_BOUNDARY_KEYWORDS.any { lower.contains(it) }) {
                return working.subList(0, index)
            }
            if (trimmed.length <= 20 && PAY_RESULT_COUPON_CARD_BOUNDARY_KEYWORDS.any { lower.contains(it) }) {
                val start = backtrackCouponCardStart(working, index)
                return working.subList(0, start)
            }
            if (trimmed.length <= 24 &&
                PAY_RESULT_CONDITIONAL_BANNER_BOUNDARY_KEYWORDS.any { lower.contains(it) } &&
                !hasCoreOrderOrPayAnchorAfter(working, index)
            ) {
                return working.subList(0, index)
            }
            if (RECOMMENDATION_FEED_CARD_REGEX.containsMatchIn(trimmed)) {
                val start = backtrackRecommendationCardStart(working, index)
                return working.subList(0, start)
            }
        }
        return working
    }

    private fun hasPaidResultTopAnchor(normalizedLines: List<NormalizedLine>): Boolean {
        val topHeader = normalizedLines.take(6).map { it.text.trim().lowercase(Locale.ROOT) }
        if (topHeader.any { it == "全部订单" || it == "我的订单" }) return false
        val topWindow = normalizedLines.take(10)
        val firstPaidAnchorIndex = topWindow.indexOfFirst { item ->
            val trimmed = item.text.trim()
            if (trimmed.isEmpty() || trimmed.length > 24 || trimmed.contains('?') || trimmed.contains('？')) {
                false
            } else {
                val lower = trimmed.lowercase(Locale.ROOT)
                PAID_RESULT_TOP_ANCHOR_PHRASES.any { phrase ->
                    lower == phrase ||
                        lower.startsWith("$phrase ") ||
                        lower.startsWith("$phrase，") ||
                        lower.startsWith("$phrase!") ||
                        lower.startsWith("$phrase！")
                } || lower == "查看订单" ||
                    EXPLICIT_VIEW_ORDER_DETAIL_PHRASES.any { lower.contains(it) }
            }
        }
        if (firstPaidAnchorIndex < 0) return false
        val linesBeforeAnchor = topWindow.take(firstPaidAnchorIndex).map { it.text.trim().lowercase(Locale.ROOT) }
        if (linesBeforeAnchor.any { line -> ECOMMERCE_HARD_BLOCKERS.any { line.contains(it) } }) {
            return false
        }
        val topCheck = normalizedLines.take(8).map { it.text.trim().lowercase(Locale.ROOT) }
        if (topCheck.any { line ->
                line.contains("立即购买") ||
                    line.contains("去结算") ||
                    EXPLICIT_UNPAID_OR_FAILED_MARKERS.any { line.contains(it) }
            }
        ) {
            return false
        }
        return true
    }

    private fun hasCoreOrderOrPayAnchorAfter(
        normalizedLines: List<NormalizedLine>,
        boundaryIndex: Int
    ): Boolean {
        for (i in (boundaryIndex + 1) until normalizedLines.size) {
            val trimmed = normalizedLines[i].text.trim()
            if (trimmed.isEmpty()) continue
            val lower = trimmed.lowercase(Locale.ROOT)
            if (lower == "查看订单" ||
                lower == "完成" ||
                lower == "done" ||
                lower.startsWith("实付") ||
                lower.startsWith("订单号") ||
                lower.startsWith("订单编号") ||
                lower.startsWith("订单号码") ||
                lower.startsWith("付款时间") ||
                lower.startsWith("支付时间") ||
                lower.startsWith("成交时间") ||
                CHANNEL_PREFIXED_ACTUAL_PAID_REGEX.matches(trimmed) ||
                EXPLICIT_VIEW_ORDER_DETAIL_PHRASES.any { lower.contains(it) }
            ) {
                return true
            }
        }
        return false
    }

    private fun isCorePaidOrOrderBoundaryProtectedLine(trimmed: String): Boolean {
        if (trimmed.isEmpty()) return false
        val lower = trimmed.lowercase(Locale.ROOT)
        if (lower == "查看订单" ||
            lower == "完成" ||
            lower == "done" ||
            lower == "订单详情" ||
            lower == "回首页" ||
            lower == "返回首页" ||
            lower == "回到首页" ||
            lower.startsWith("在线支付") ||
            lower.startsWith("实付") ||
            lower.startsWith("合计") ||
            lower.startsWith("小计") ||
            lower.startsWith("应付") ||
            lower.startsWith("订单号") ||
            lower.startsWith("订单编号") ||
            lower.startsWith("付款时间") ||
            lower.startsWith("支付时间") ||
            lower.startsWith("下单时间") ||
            lower.startsWith("成交时间") ||
            CHANNEL_PREFIXED_ACTUAL_PAID_REGEX.matches(trimmed)
        ) {
            return true
        }
        if (STORED_GIFT_CARD_LABEL_REGEX.containsMatchIn(trimmed)) return true
        if (trimmed.length <= 24 && PAID_RESULT_TOP_ANCHOR_PHRASES.any { phrase ->
                lower == phrase ||
                    lower.startsWith("$phrase ") ||
                    lower.startsWith("$phrase，") ||
                    lower.startsWith("$phrase!") ||
                    lower.startsWith("$phrase！")
            }
        ) {
            return true
        }
        val strictKey = matchStrictFieldKeyInLine(trimmed)
        return strictKey == FieldKey.ACTUAL_AMOUNT ||
            strictKey == FieldKey.ORDER_NO ||
            strictKey == FieldKey.TIME ||
            strictKey == FieldKey.PAYMENT_METHOD ||
            strictKey == FieldKey.STATUS
    }

    private fun backtrackCouponCardStart(
        normalizedLines: List<NormalizedLine>,
        markerIndex: Int
    ): Int {
        var start = markerIndex
        while (start > 2 && markerIndex - start < 4) {
            val prev = normalizedLines[start - 1].text.trim()
            if (isCorePaidOrOrderBoundaryProtectedLine(prev)) break
            val lowerPrev = prev.lowercase(Locale.ROOT)
            val isCouponLine = isStandaloneAmountLine(prev) ||
                FULL_REDUCTION_REGEX.containsMatchIn(prev) ||
                lowerPrev.startsWith("满") && lowerPrev.contains("减") ||
                lowerPrev == "自己得" ||
                lowerPrev == "限送好友" ||
                lowerPrev == "立即领取" ||
                lowerPrev == "立即分享"
            if (!isCouponLine) break
            start--
        }
        return start
    }

    private fun backtrackRecommendationCardStart(
        normalizedLines: List<NormalizedLine>,
        markerIndex: Int
    ): Int {
        var start = markerIndex
        while (start > 2 && markerIndex - start < 6) {
            val prev = normalizedLines[start - 1].text.trim()
            if (isCorePaidOrOrderBoundaryProtectedLine(prev)) break
            val lowerPrev = prev.lowercase(Locale.ROOT)
            val isCardLine = RECOMMENDATION_FEED_CARD_REGEX.containsMatchIn(prev) ||
                RECOMMENDATION_PRICE_TAG_REGEX.containsMatchIn(prev) ||
                isStandaloneAmountLine(prev) ||
                lowerPrev.contains("人民币") ||
                lowerPrev.contains("加入购物车") ||
                prev.length >= 10
            if (!isCardLine) break
            start--
        }
        return start
    }

    private fun hasValidStandalonePositiveAmountLine(
        lines: List<String>,
        ignoredLineIndices: Set<Int>
    ): Boolean {
        for ((index, line) in lines.withIndex()) {
            if (index in ignoredLineIndices) continue
            if (matchFieldKey(line) != null) continue
            if (isMixedPaymentBreakdownLine(line)) continue
            val cleanedLine = stripNonAmountClauses(line)
            if (cleanedLine.isBlank() || containsNoiseAmountKeyword(cleanedLine)) continue
            val trimmed = cleanedLine.trim()
            if (!isStandaloneAmountLine(trimmed)) continue
            if (trimmed.contains('-')) continue
            val found = extractCandidatesFromText(
                text = trimmed,
                role = AmountRole.HERO,
                lineIndex = index,
                allowBareDecimal = true,
                allowBareInteger = false
            )
            if (found.any { it.amountMicros > 0L }) {
                return true
            }
        }
        return false
    }

    private fun looksLikeAmountLineValue(text: String?): Boolean {
        if (text.isNullOrBlank()) return false
        val trimmed = text.trim()
        if (FULL_DATETIME_REGEX.containsMatchIn(trimmed) ||
            MONTH_DAY_TIME_REGEX.containsMatchIn(trimmed) ||
            TIME_ONLY_STRIP_REGEX.matches(trimmed)
        ) {
            return false
        }
        val cleaned = stripNonAmountClauses(trimmed)
        if (cleaned.isBlank() || containsNoiseAmountKeyword(cleaned)) return false
        return extractCandidatesFromText(
            text = cleaned,
            role = AmountRole.ACTUAL_PAID,
            lineIndex = 0,
            allowBareDecimal = true,
            allowBareInteger = false
        ).isNotEmpty()
    }

    private fun hasSubtotalOrTotalAmount(
        lines: List<String>,
        ignoredLineIndices: Set<Int>
    ): Boolean = extractSubtotalOrTotalCandidates(lines, emptyList(), ignoredLineIndices).isNotEmpty()

    private fun extractSubtotalOrTotalCandidates(
        lines: List<String>,
        normalizedLines: List<NormalizedLine>,
        ignoredLineIndices: Set<Int>
    ): List<AmountCandidate> {
        val result = mutableListOf<AmountCandidate>()
        for ((index, line) in lines.withIndex()) {
            if (index in ignoredLineIndices) continue
            val trimmed = line.trim()
            if (trimmed.isEmpty() || containsNoiseAmountKeyword(trimmed)) continue

            val inlineMatch = SUBTOTAL_OR_TOTAL_AMOUNT_REGEX.find(trimmed)
            if (inlineMatch != null) {
                val amountPart = inlineMatch.groupValues.getOrNull(1)?.trim().orEmpty()
                if (amountPart.isNotEmpty() && !amountPart.contains('-')) {
                    val heightPx = normalizedLines.getOrNull(index)?.heightPx ?: 0
                    result += extractCandidatesFromText(
                        text = amountPart,
                        role = AmountRole.TRANSACTION_AMOUNT,
                        lineIndex = index,
                        allowBareDecimal = true,
                        allowBareInteger = false,
                        heightPx = heightPx
                    )
                }
                continue
            }

            if (SUBTOTAL_OR_TOTAL_LABEL_REGEX.matches(trimmed)) {
                val nextIndex = index + 1
                if (nextIndex in ignoredLineIndices) continue
                val nextLine = lines.getOrNull(nextIndex)?.trim() ?: continue
                if (nextLine.isEmpty() || containsNoiseAmountKeyword(nextLine)) continue
                val cleanedNext = stripNonAmountClauses(nextLine).trim()
                if (cleanedNext.isEmpty() || !isStandaloneAmountLine(cleanedNext) || cleanedNext.contains('-')) continue
                val heightPx = normalizedLines.getOrNull(nextIndex)?.heightPx ?: 0
                result += extractCandidatesFromText(
                    text = cleanedNext,
                    role = AmountRole.TRANSACTION_AMOUNT,
                    lineIndex = nextIndex,
                    allowBareDecimal = true,
                    allowBareInteger = false,
                    heightPx = heightPx
                )
            }
        }
        return result
    }

    private fun hasTaobaoTakeoutCue(lines: List<String>): Boolean = lines.any { line ->
        val lower = line.lowercase(Locale.ROOT)
        TAOBAO_TAKEOUT_CUES.any { lower.contains(it) } ||
            ETA_DELIVERY_ANCHOR_REGEX.containsMatchIn(line)
    }

    private fun hasTakeoutCue(packageName: String, lines: List<String>): Boolean {
        val pkgLower = packageName.trim().lowercase(Locale.ROOT)
        if (pkgLower in TAKEOUT_PACKAGES ||
            pkgLower == PKG_TAOBAO ||
            pkgLower == "com.sankuai.meituan" ||
            pkgLower == "com.dianping.v1"
        ) {
            return hasTaobaoTakeoutCue(lines)
        }
        if (pkgLower == PKG_JD) {
            return lines.any { line ->
                val lower = line.lowercase(Locale.ROOT)
                !lower.contains("外卖券") &&
                    !lower.contains("秒送支付券") &&
                    JD_TAKEOUT_CUES.any { lower.contains(it) }
            }
        }
        return lines.any { line ->
            val lower = line.lowercase(Locale.ROOT)
            !lower.contains("外卖券") && (
                lower.contains("外卖") ||
                    lower.contains("餐盒费") ||
                    lower.contains("淘宝闪购") ||
                    lower.contains("京东秒送") ||
                    lower.contains("京东外卖")
                )
        }
    }

    private fun hasStrictPaySuccessResultPhrase(
        lines: List<String>,
        fields: List<ExtractedField>
    ): Boolean = lines.take(16).any { line ->
        val lower = line.lowercase(Locale.ROOT)
        !lower.contains('?') && !lower.contains('？') &&
            STRICT_PAY_SUCCESS_RESULT_PHRASES.any { phrase ->
                lower == phrase ||
                    lower.startsWith("$phrase ") ||
                    lower.startsWith("$phrase，") ||
                    lower.startsWith("$phrase!") ||
                    lower.startsWith("$phrase！")
            }
    } || fields.any { field ->
        field.key == FieldKey.STATUS && STRICT_PAY_SUCCESS_RESULT_PHRASES.any {
            field.value.lowercase(Locale.ROOT).contains(it)
        }
    }

    private fun isChatOrServiceFeedContext(
        packageName: String,
        lowerLines: List<String>,
        fields: List<ExtractedField>,
        className: String = "",
        lines: List<String> = lowerLines,
        ignoredLineIndices: Set<Int> = emptySet()
    ): Boolean {
        val lowerJoined = lowerLines.joinToString("\n")
        if (CHAT_STRONG_MARKERS.any { lowerJoined.contains(it) }) return true
        if (lowerLines.contains("表情") && lowerLines.contains("发送")) return true
        if ((lowerLines.contains("通讯录") && lowerLines.contains("发现")) ||
            (lowerLines.contains("首页") && lowerLines.contains("理财") && lowerLines.contains("我的")) ||
            (lowerLines.contains("消息") && lowerLines.contains("联系人") && lowerLines.contains("动态"))
        ) {
            return true
        }
        val hasServiceBottomMenu = (lowerLines.contains("我的账单") && lowerLines.contains("支付服务")) ||
            (lowerLines.contains("我的账单") && lowerLines.contains("更多服务")) ||
            (lowerLines.contains("账单") && lowerLines.contains("支付服务"))
        if (hasServiceBottomMenu) return true

        val voucherKeyCounts = HashMap<String, Int>(4)
        for (line in lowerLines) {
            val matchedKey = matchRepeatedVoucherKey(line) ?: continue
            val nextCount = (voucherKeyCounts[matchedKey] ?: 0) + 1
            if (nextCount >= 2) return true
            voucherKeyCounts[matchedKey] = nextCount
        }

        val hasDetailHeader = lowerLines.any { line ->
            DETAIL_HEADER_KEYWORDS.any { line == it || line.startsWith("$it ") || line.startsWith("$it·") }
        }
        val hasDetailAnchorMarker = DETAIL_ANCHOR_MARKERS.any { marker ->
            lowerLines.any { it.contains(marker) }
        }
        val strongDetailOnlyCount = fields
            .map { it.key }
            .filter { it == FieldKey.TIME || it == FieldKey.ORDER_NO || it == FieldKey.STATUS }
            .toSet()
            .size

        val hasStrictPaySuccessPhrase = hasStrictPaySuccessResultPhrase(lines, fields)
        val hasPrepayCheckoutMarker = lowerLines.any { line ->
            PREPAY_CHECKOUT_MARKERS.any { line == it || line.startsWith(it) }
        }
        val isWeChatOrAlipay = packageName.equals(PKG_WECHAT, ignoreCase = true) ||
            packageName.equals(PKG_ALIPAY, ignoreCase = true)
        val doneKeywords = if (isWeChatOrAlipay) {
            WALLET_STRICT_DONE_ANCHOR_KEYWORDS
        } else {
            DONE_ANCHOR_KEYWORDS
        }
        val hasDoneAnchor = lowerLines.any { line ->
            doneKeywords.any { line == it || line.startsWith("$it(") || line.startsWith("$it（") }
        }
        val isLikelyRealPaySuccessWithPromo = hasStrictPaySuccessPhrase &&
            !hasPrepayCheckoutMarker &&
            (hasDoneAnchor ||
                isWeChatStrictPayWindowClass(packageName, className) ||
                hasValidStandalonePositiveAmountLine(lines, ignoredLineIndices))

        val blockedServiceCardTitles = if (isLikelyRealPaySuccessWithPromo) {
            SERVICE_CARD_TITLES.filterNot { it in PAY_SUCCESS_PROMO_SERVICE_TITLES }
        } else {
            SERVICE_CARD_TITLES
        }
        if (!hasDetailHeader && !hasDetailAnchorMarker && strongDetailOnlyCount < 2 &&
            blockedServiceCardTitles.any { title -> lowerLines.any { it.contains(title) } }
        ) {
            return true
        }
        val blockedChatBubbleMarkers = if (isLikelyRealPaySuccessWithPromo) {
            CHAT_BUBBLE_MARKERS.filterNot { it in PAY_SUCCESS_PROMO_BUBBLE_MARKERS }
        } else {
            CHAT_BUBBLE_MARKERS
        }
        if (!hasDetailAnchorMarker && strongDetailOnlyCount < 2 &&
            blockedChatBubbleMarkers.any { marker -> lowerLines.any { matchesChatBubbleMarker(it, marker) } }
        ) {
            return true
        }
        if (packageName.equals(PKG_ALIPAY, ignoreCase = true) &&
            !hasDetailHeader &&
            strongDetailOnlyCount < 2 &&
            ALIPAY_FEED_CARD_MARKERS.any { marker -> lowerLines.any { it.contains(marker) } }
        ) {
            return true
        }

        val cardJumpDetailCount = lowerLines.count { line ->
            CARD_JUMP_DETAIL_BUTTONS.any { btn -> line == btn || line.contains(btn) }
        }
        if (cardJumpDetailCount >= 2) return true

        val timeFieldValueLines = fields
            .asSequence()
            .filter { it.key == FieldKey.TIME }
            .map { it.lineIndex }
            .toSet()
        val chatTimeDividerCount = lowerLines.withIndex().count { (idx, line) ->
            idx !in timeFieldValueLines && CHAT_TIME_DIVIDER_REGEX.matches(line)
        }
        if (chatTimeDividerCount >= 2 && (cardJumpDetailCount > 0 || (!hasDetailHeader && !hasDetailAnchorMarker))) {
            return true
        }
        if (cardJumpDetailCount > 0 && !hasDetailHeader && !hasDetailAnchorMarker && strongDetailOnlyCount == 0) {
            val hasStrictDone = lowerLines.any { line ->
                STRICT_PAY_RESULT_DONE_BUTTONS.any { line == it || line.startsWith("$it(") || line.startsWith("$it（") }
            }
            if (!hasStrictDone) return true
        }
        return false
    }

    private fun isBillListOverviewScreen(
        lowerLines: List<String>,
        fields: List<ExtractedField>
    ): Boolean {
        val distinctDetailKeys = fields
            .map { it.key }
            .filter { it in DETAIL_SIGNAL_KEYS }
            .toSet()
            .size
        val hasDetailHeader = lowerLines.any { line ->
            DETAIL_HEADER_KEYWORDS.any { line == it || line.startsWith("$it ") || line.startsWith("$it·") }
        }
        val hasDetailAnchorMarker = DETAIL_ANCHOR_MARKERS.any { marker ->
            lowerLines.any { it.contains(marker) }
        }
        val topLines = lowerLines.take(6)
        return (BILL_LIST_MARKERS.any { marker -> topLines.any { it == marker || it.contains(marker) } } ||
            (topLines.any { it == "账单" || it == "我的账单" } &&
                lowerLines.any { it == "支出" || it.startsWith("支出 ") || it.startsWith("支出¥") } &&
                lowerLines.any { it == "收入" || it.startsWith("收入 ") || it.startsWith("收入¥") })) &&
            !hasDetailHeader &&
            !hasDetailAnchorMarker &&
            distinctDetailKeys < 2
    }

    private fun isOrderListTabsOrHeader(visibleLowerLines: List<String>): Boolean {
        if (visibleLowerLines.take(10).any { line ->
                ORDER_LIST_SEARCH_OR_HEADER_MARKERS.any { marker -> line.contains(marker) }
            }
        ) {
            return true
        }
        val matchedTabs = HashSet<String>(6)
        for (rawLine in visibleLowerLines.take(14)) {
            val normalizedTab = ORDER_LIST_TAB_BADGE_SUFFIX_REGEX.replace(rawLine.trim(), "").trim()
            if (normalizedTab in ORDER_LIST_TAB_KEYWORDS) {
                matchedTabs.add(normalizedTab)
                if (matchedTabs.size >= 3) return true
            }
        }
        return false
    }

    private fun isMultiCardOrderList(lowerLines: List<String>): Boolean {
        if (isOrderListTabsOrHeader(lowerLines)) return true
        val topLines = lowerLines.take(6)
        if (topLines.any { it == "全部订单" || it == "我的订单" }) return true
        val repeatedOrderNoCount = lowerLines.count { REPEATED_ORDER_NO_LINE_REGEX.containsMatchIn(it) }
        val repeatedActualPaidCount = lowerLines.count { REPEATED_ACTUAL_PAID_LINE_REGEX.containsMatchIn(it) }
        val repeatedAgainCount = lowerLines.count { it.contains("再来一单") }
        val repeatedLogisticsCount = lowerLines.count { it.contains("查看物流") }
        val repeatedConfirmReceiptCount = lowerLines.count { it.contains("确认收货") }
        val repeatedPayActionCount = lowerLines.count { it == "去支付" || it == "去付款" }
        return repeatedOrderNoCount >= 2 ||
            repeatedActualPaidCount >= 2 ||
            repeatedAgainCount >= 2 ||
            repeatedLogisticsCount >= 2 ||
            repeatedConfirmReceiptCount >= 2 ||
            repeatedPayActionCount >= 2
    }

    private fun hasExplicitFailureOrCancelMarker(lowerLines: List<String>): Boolean =
        lowerLines.any { line ->
            line.length <= 28 &&
                !IGNORED_HELP_EXCLUSIONS.any { line.contains(it) } &&
                EXPLICIT_FAILURE_OR_CANCEL_MARKERS.any { line.contains(it) }
        }

    private fun isStandaloneCartIconLine(lowerLine: String): Boolean {
        val trimmed = lowerLine.trim()
        return trimmed == "购物车" || STANDALONE_CART_ICON_REGEX.matches(trimmed)
    }

    private fun hasHardCartOrShoppingBlocker(lowerLines: List<String>): Boolean {
        if (lowerLines.any { line -> HARD_SHOPPING_CART_OR_PRODUCT_BLOCKERS.any { line.contains(it) } }) {
            return true
        }
        return hasCartManagementOrNonStandaloneCartBlocker(lowerLines)
    }

    private fun hasCartManagementOrNonStandaloneCartBlocker(lowerLines: List<String>): Boolean {
        var hasStandaloneCart = false
        var hasSelectAllOrManage = false
        for (line in lowerLines) {
            val trimmed = line.trim()
            if (trimmed.contains("购物车") && !trimmed.contains("加入购物车")) {
                if (!isStandaloneCartIconLine(trimmed)) {
                    return true
                }
                hasStandaloneCart = true
            }
            if (trimmed == "全选" ||
                trimmed.startsWith("全选") ||
                trimmed == "管理" ||
                trimmed == "批量管理"
            ) {
                hasSelectAllOrManage = true
            }
        }
        return hasStandaloneCart && hasSelectAllOrManage
    }

    private fun hasExplicitPaidOrFulfillmentStatus(
        lines: List<String>,
        lowerLines: List<String>,
        fields: List<ExtractedField>
    ): Boolean {
        if (hasCompletionPaySuccessPhrase(lines, lowerLines, fields)) return true
        if (lowerLines.any { line ->
                !line.contains('?') && !line.contains('？') &&
                    (line == "下单成功" || line.startsWith("下单成功 ") || line.startsWith("下单成功，") || line.startsWith("下单成功！"))
            }
        ) {
            return true
        }
        return lowerLines.any { line ->
            COMPLETION_FULFILLMENT_KEYWORDS.any { line.contains(it) }
        }
    }

    private fun hasStrongPaidOrTakeoutAcceptedStatus(
        lines: List<String>,
        lowerLines: List<String>,
        fields: List<ExtractedField>
    ): Boolean = hasExplicitPaidOrFulfillmentStatus(lines, lowerLines, fields)

    private fun hasCompletionPaySuccessPhrase(
        lines: List<String>,
        lowerLines: List<String>,
        fields: List<ExtractedField>
    ): Boolean {
        val inLines = lowerLines.any { line ->
            !line.contains('?') && !line.contains('？') &&
                COMPLETION_PAY_SUCCESS_PHRASES.any { phrase ->
                    line == phrase ||
                        line.startsWith("$phrase ") ||
                        line.startsWith("$phrase，") ||
                        line.startsWith("$phrase!") ||
                        line.startsWith("$phrase！")
                }
        }
        if (inLines) return true
        return fields.any { field ->
            field.key == FieldKey.STATUS && COMPLETION_PAY_SUCCESS_PHRASES.any {
                field.value.lowercase(Locale.ROOT).contains(it)
            }
        }
    }

    private fun extractCheckoutAmount(
        lines: List<String>,
        normalizedLines: List<NormalizedLine>,
        fields: List<ExtractedField>,
        ignoredLineIndices: Set<Int>,
        screenHeightPx: Int,
        isCashierStage: Boolean,
        packageName: String = ""
    ): ResolvedAmountResult? {
        val explicitCandidates = mutableListOf<AmountCandidate>()

        for ((index, line) in lines.withIndex()) {
            if (index in ignoredLineIndices) continue
            if (isCheckoutNoiseAmountLine(line)) continue
            val match = CASHIER_PAY_BUTTON_AMOUNT_REGEX.find(line) ?: continue
            val amountPart = match.groupValues.getOrNull(1)?.trim().orEmpty()
            if (amountPart.isEmpty() || amountPart.contains('-')) continue
            val heightPx = normalizedLines.getOrNull(index)?.heightPx ?: 0
            explicitCandidates += extractCandidatesFromText(
                text = amountPart,
                role = AmountRole.HERO_VISUAL,
                lineIndex = index,
                allowBareDecimal = true,
                allowBareInteger = true,
                heightPx = heightPx
            )
        }

        for (field in fields) {
            if (field.key != FieldKey.ACTUAL_AMOUNT) continue
            val lineText = lines.getOrNull(field.lineIndex).orEmpty()
            if (isCheckoutNoiseAmountLine(lineText) || field.value.trim().startsWith("-")) continue
            val heightPx = normalizedLines.getOrNull(field.lineIndex)?.heightPx ?: 0
            explicitCandidates += extractCandidatesFromText(
                text = field.value,
                role = AmountRole.ACTUAL_PAID,
                lineIndex = field.lineIndex,
                allowBareDecimal = true,
                allowBareInteger = true,
                heightPx = heightPx
            )
        }

        if (explicitCandidates.isNotEmpty()) {
            val best = pickBestCandidate(explicitCandidates)
            if (best != null && best.amountMicros > 0L) {
                return ResolvedAmountResult(
                    origAmountMicros = best.amountMicros,
                    origCurrency = best.currency,
                    cnySettlementMicros = null,
                    dominantSign = null
                )
            }
        }

        val storedGiftCard = extractStoredGiftCardPayment(lines, packageName)
        val hasZeroCashPayment = hasExplicitZeroCashPayment(lines, fields)
        val subtotalCandidates = extractSubtotalOrTotalCandidates(lines, normalizedLines, ignoredLineIndices)
        if (!isCashierStage) {
            if (hasZeroCashPayment && storedGiftCard != null && storedGiftCard.amountMicros > 0L) {
                return ResolvedAmountResult(
                    origAmountMicros = storedGiftCard.amountMicros,
                    origCurrency = storedGiftCard.currency,
                    cnySettlementMicros = null,
                    dominantSign = null,
                    paidByStoredGiftCard = true,
                    storedGiftCardMethod = storedGiftCard.displayMethod
                )
            }
            if (subtotalCandidates.isNotEmpty()) {
                val bestSub = pickBestCandidate(subtotalCandidates)
                if (bestSub != null && bestSub.amountMicros > 0L) {
                    return ResolvedAmountResult(
                        origAmountMicros = bestSub.amountMicros,
                        origCurrency = bestSub.currency,
                        cnySettlementMicros = null,
                        dominantSign = null
                    )
                }
            }
            if (storedGiftCard != null && storedGiftCard.amountMicros > 0L) {
                return ResolvedAmountResult(
                    origAmountMicros = storedGiftCard.amountMicros,
                    origCurrency = storedGiftCard.currency,
                    cnySettlementMicros = null,
                    dominantSign = null,
                    paidByStoredGiftCard = true,
                    storedGiftCardMethod = storedGiftCard.displayMethod
                )
            }
            val amountFields = fields.filter { it.key == FieldKey.AMOUNT || it.key == FieldKey.ORDER_AMOUNT }
            val fallbackCandidates = mutableListOf<AmountCandidate>()
            for (field in amountFields) {
                val role = if (field.key == FieldKey.AMOUNT) AmountRole.TRANSACTION_AMOUNT else AmountRole.ORDER_AMOUNT
                fallbackCandidates += extractCandidatesFromText(
                    text = field.value,
                    role = role,
                    lineIndex = field.lineIndex,
                    allowBareDecimal = true,
                    allowBareInteger = role == AmountRole.TRANSACTION_AMOUNT
                )
            }
            val bestField = pickBestCandidate(fallbackCandidates)
            if (bestField != null && bestField.amountMicros > 0L) {
                return ResolvedAmountResult(
                    origAmountMicros = bestField.amountMicros,
                    origCurrency = bestField.currency,
                    cnySettlementMicros = null,
                    dominantSign = null
                )
            }
            return null
        }

        // Stage 1 收银台：排除负号折扣行、额度/余额噪声行后复用大字/独立金额识别
        val extraIgnored = HashSet(ignoredLineIndices)
        for ((idx, line) in lines.withIndex()) {
            val trimmed = line.trim()
            if (isCheckoutNoiseAmountLine(trimmed) ||
                (isStandaloneAmountLine(trimmed) && trimmed.startsWith("-"))
            ) {
                extraIgnored.add(idx)
            }
        }
        val filteredFields = fields.filterNot { it.lineIndex in extraIgnored }
        val resolved = resolveAmounts(
            lines = lines,
            normalizedLines = normalizedLines,
            fields = filteredFields,
            ignoredLineIndices = extraIgnored,
            screenHeightPx = screenHeightPx,
            pageKind = ScreenPageKind.PAY_SUCCESS,
            packageName = packageName
        )
        if (resolved != null && resolved.origAmountMicros > 0L && resolved.dominantSign != "-") {
            return resolved
        }
        if (subtotalCandidates.isNotEmpty()) {
            val bestSub = pickBestCandidate(subtotalCandidates)
            if (bestSub != null && bestSub.amountMicros > 0L) {
                return ResolvedAmountResult(
                    origAmountMicros = bestSub.amountMicros,
                    origCurrency = bestSub.currency,
                    cnySettlementMicros = null,
                    dominantSign = null
                )
            }
        }
        if (storedGiftCard != null && storedGiftCard.amountMicros > 0L && hasZeroCashPayment) {
            return ResolvedAmountResult(
                origAmountMicros = storedGiftCard.amountMicros,
                origCurrency = storedGiftCard.currency,
                cnySettlementMicros = null,
                dominantSign = null,
                paidByStoredGiftCard = true,
                storedGiftCardMethod = storedGiftCard.displayMethod
            )
        }
        return null
    }

    private fun extractExplicitOrderActualOrSubtotalMicros(
        lines: List<String>,
        normalizedLines: List<NormalizedLine>,
        fields: List<ExtractedField>,
        ignoredLineIndices: Set<Int>,
        packageName: String = ""
    ): Long? {
        val candidates = mutableListOf<AmountCandidate>()
        for (field in fields) {
            if (field.key != FieldKey.ACTUAL_AMOUNT) continue
            val heightPx = normalizedLines.getOrNull(field.lineIndex)?.heightPx ?: 0
            candidates += extractCandidatesFromText(
                text = field.value,
                role = AmountRole.ACTUAL_PAID,
                lineIndex = field.lineIndex,
                allowBareDecimal = true,
                allowBareInteger = true,
                heightPx = heightPx
            )
        }
        val bestActual = pickBestCandidate(candidates)?.takeIf { it.amountMicros > 0L }
        if (bestActual != null) return bestActual.amountMicros

        val storedGiftCard = extractStoredGiftCardPayment(lines, packageName)
        if (hasExplicitZeroCashPayment(lines, fields) && storedGiftCard != null && storedGiftCard.amountMicros > 0L) {
            return storedGiftCard.amountMicros
        }
        val subtotalCandidates = extractSubtotalOrTotalCandidates(lines, normalizedLines, ignoredLineIndices)
        val bestSubtotal = pickBestCandidate(subtotalCandidates)?.takeIf { it.amountMicros > 0L }
        if (bestSubtotal != null) return bestSubtotal.amountMicros
        return storedGiftCard?.takeIf { it.amountMicros > 0L }?.amountMicros
    }

    private fun extractStoredGiftCardPayment(
        lines: List<String>,
        packageName: String = ""
    ): StoredGiftCardPayment? {
        val unselectedLineIndices = buildUnselectedChannelLineIndices(lines)
        for ((idx, rawLine) in lines.withIndex()) {
            if (idx in unselectedLineIndices) continue
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty() || trimmed.length > 64) continue
            if (!STORED_GIFT_CARD_LABEL_REGEX.containsMatchIn(trimmed)) continue
            if (STORED_GIFT_CARD_INACTIVE_REGEX.containsMatchIn(trimmed) ||
                STORED_GIFT_CARD_PROMO_OR_NON_DEDUCT_REGEX.containsMatchIn(trimmed)
            ) {
                continue
            }

            val displayMethod = normalizeStoredGiftCardDisplayMethod(trimmed, packageName)
            extractStoredGiftCardAmountFromText(trimmed, allowStandaloneUnsigned = false)?.let { (micros, currency) ->
                return StoredGiftCardPayment(
                    amountMicros = micros,
                    currency = currency,
                    displayMethod = displayMethod,
                    lineIndex = idx
                )
            }

            // 同行无正实扣金额：仅当当前行为短标签且不含本行零元金额时，才向紧邻下一行回溯
            val labelWithoutBalanceOrCount = trimmed
                .replace(STORED_GIFT_CARD_BALANCE_CLAUSE_REGEX, " ")
                .replace(STORED_GIFT_CARD_COUNT_CLAUSE_REGEX, " ")
            if (trimmed.length > 28 || AMOUNT_TOKEN_REGEX.containsMatchIn(labelWithoutBalanceOrCount)) {
                continue
            }
            val nextIdx = idx + 1
            if (nextIdx in unselectedLineIndices) continue
            val next = lines.getOrNull(nextIdx)?.trim().orEmpty()
            if (!isEligibleStoredGiftCardNextLine(trimmed, next)) continue
            val allowUnsigned = !trimmed.contains("余额") &&
                isStandaloneAmountLine(next.trimEnd('>', '›', '＞', ' '))
            extractStoredGiftCardAmountFromText(next, allowStandaloneUnsigned = allowUnsigned)?.let { (micros, currency) ->
                return StoredGiftCardPayment(
                    amountMicros = micros,
                    currency = currency,
                    displayMethod = displayMethod,
                    lineIndex = nextIdx
                )
            }
        }
        return null
    }

    private fun buildStoredGiftCardLineIndices(lines: List<String>): Set<Int> {
        val result = HashSet<Int>()
        for ((idx, rawLine) in lines.withIndex()) {
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty() || !STORED_GIFT_CARD_LABEL_REGEX.containsMatchIn(trimmed)) continue
            result.add(idx)
            val labelWithoutBalanceOrCount = trimmed
                .replace(STORED_GIFT_CARD_BALANCE_CLAUSE_REGEX, " ")
                .replace(STORED_GIFT_CARD_COUNT_CLAUSE_REGEX, " ")
            if (trimmed.length <= 28 && !AMOUNT_TOKEN_REGEX.containsMatchIn(labelWithoutBalanceOrCount)) {
                val next = lines.getOrNull(idx + 1)?.trim().orEmpty()
                if (isEligibleStoredGiftCardNextLine(trimmed, next)) {
                    result.add(idx + 1)
                }
            }
        }
        return result
    }

    private fun isEligibleStoredGiftCardNextLine(labelLine: String, nextLine: String): Boolean {
        if (nextLine.isEmpty()) return false
        if (STORED_GIFT_CARD_LABEL_REGEX.containsMatchIn(nextLine)) return false
        if (STORED_GIFT_CARD_INACTIVE_REGEX.containsMatchIn(nextLine)) return false
        if (STORED_GIFT_CARD_PROMO_OR_NON_DEDUCT_REGEX.containsMatchIn(nextLine)) return false
        if (STORED_GIFT_CARD_NEXT_LINE_EXCLUSION_REGEX.containsMatchIn(nextLine)) return false
        if (isStrictFieldLabelLine(nextLine) || CASHIER_PAY_BUTTON_AMOUNT_REGEX.containsMatchIn(nextLine)) {
            return false
        }
        if (labelLine.contains("余额") && !nextLine.contains('-') && !nextLine.contains("抵扣")) {
            return false
        }
        val trimmedNext = nextLine.trimEnd('>', '›', '＞', ' ')
        return isStandaloneAmountLine(trimmedNext) ||
            nextLine.contains('-') ||
            nextLine.contains("抵扣") ||
            nextLine.contains("已选") ||
            nextLine.contains("支付") ||
            nextLine.contains("实扣")
    }

    private fun extractStoredGiftCardAmountFromText(
        text: String,
        allowStandaloneUnsigned: Boolean
    ): Pair<Long, String>? {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return null
        if (STORED_GIFT_CARD_INACTIVE_REGEX.containsMatchIn(trimmed) ||
            STORED_GIFT_CARD_PROMO_OR_NON_DEDUCT_REGEX.containsMatchIn(trimmed)
        ) {
            return null
        }
        val cleaned = trimmed
            .replace(STORED_GIFT_CARD_BALANCE_CLAUSE_REGEX, " ")
            .replace(STORED_GIFT_CARD_COUNT_CLAUSE_REGEX, " ")
            .replace(DATETIME_STRIP_REGEX, " ")
            .replace(TIME_ONLY_STRIP_REGEX, " ")
            .replace(CARD_HINT_STRIP_REGEX, " ")
            .trim(' ', '\t', '>', '›', '＞', ',', '，', ':', '：')
        if (cleaned.isEmpty()) return null
        if (cleaned.contains("余额") &&
            !cleaned.contains('-') &&
            !cleaned.contains("抵扣") &&
            !cleaned.contains("支付") &&
            !cleaned.contains("实扣")
        ) {
            return null
        }
        val hasExplicitDeductionCue = cleaned.contains('-') ||
            cleaned.contains("抵扣") ||
            cleaned.contains("支付") ||
            cleaned.contains("实扣") ||
            cleaned.contains("已选") ||
            trimmed.contains("已选") ||
            allowStandaloneUnsigned
        if (!hasExplicitDeductionCue) return null

        for (match in AMOUNT_TOKEN_REGEX.findAll(cleaned)) {
            val sign1 = match.groupValues.getOrNull(1).orEmpty()
            val prefixCur = match.groupValues.getOrNull(2).orEmpty()
            val sign2 = match.groupValues.getOrNull(3).orEmpty()
            val numStr = match.groupValues.getOrNull(4).orEmpty()
            val suffixCur = match.groupValues.getOrNull(5).orEmpty()
            if (numStr.isBlank()) continue
            val afterChar = cleaned.getOrNull(match.range.last + 1)
            if (afterChar != null && afterChar in STORED_GIFT_CARD_COUNT_UNIT_CHARS) continue
            val hasMarker = sign1.isNotBlank() || sign2.isNotBlank() ||
                prefixCur.isNotBlank() || suffixCur.isNotBlank() || numStr.contains('.')
            if (!hasMarker) continue
            val micros = MoneyAmount.parseToMicros(numStr) ?: continue
            if (micros <= 0L) continue
            val rawCurrencyToken = prefixCur.ifBlank { suffixCur }
            val currency = if (rawCurrencyToken.isNotBlank()) {
                localRuleParser.normalizeCurrencyToken(rawCurrencyToken, CurrencyCatalog.DEFAULT_BASE_CURRENCY)
            } else {
                CurrencyCatalog.DEFAULT_BASE_CURRENCY
            }
            return micros to currency
        }
        return null
    }

    private fun normalizeStoredGiftCardDisplayMethod(labelLine: String, packageName: String): String {
        val isJd = packageName.equals(PKG_JD, ignoreCase = true) ||
            labelLine.contains("京东") ||
            labelLine.contains("E卡", ignoreCase = true) ||
            labelLine.contains("领货码")
        return if (isJd) "京东E卡" else "礼品卡"
    }

    private fun hasExplicitZeroCashPayment(lines: List<String>, fields: List<ExtractedField>): Boolean {
        if (fields.any { it.key == FieldKey.ACTUAL_AMOUNT && isZeroAmountValue(it.value) }) {
            return true
        }
        for ((idx, rawLine) in lines.withIndex()) {
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty()) continue
            if (trimmed.contains("先享后付") || trimmed.contains("先用后付") || trimmed.contains("满意再付")) {
                continue
            }
            if (EXPLICIT_ZERO_CASH_PAYMENT_REGEX.containsMatchIn(trimmed)) {
                return true
            }
            if (SUBTOTAL_OR_TOTAL_LABEL_REGEX.matches(trimmed)) {
                val next = lines.getOrNull(idx + 1)?.trim().orEmpty()
                if (isZeroAmountValue(next)) return true
            }
        }
        return false
    }

    private fun isZeroAmountValue(value: String): Boolean {
        val cleaned = value.trim().replace(WHITESPACE_RUN_REGEX, "")
        if (cleaned.isEmpty()) return false
        return ZERO_ONLY_AMOUNT_VALUE_REGEX.matches(cleaned)
    }

    private fun resolvePaymentMethodWithGiftCard(
        baseMethod: String,
        resolvedAmount: ResolvedAmountResult?
    ): String {
        if (resolvedAmount?.paidByStoredGiftCard == true &&
            resolvedAmount.storedGiftCardMethod.isNotBlank() &&
            (baseMethod.isBlank() || isGenericOnlinePaymentMethod(baseMethod))
        ) {
            return resolvedAmount.storedGiftCardMethod
        }
        return baseMethod
    }

    private fun isGenericOnlinePaymentMethod(method: String): Boolean =
        method.trim().lowercase(Locale.ROOT) in GENERIC_ONLINE_PAYMENT_METHODS

    private fun isStoredGiftCardMethod(method: String): Boolean =
        STORED_GIFT_CARD_LABEL_REGEX.containsMatchIn(method)

    private fun isStoredGiftCardMetadataLine(line: String): Boolean {
        val trimmed = line.trim()
        if (trimmed.isEmpty() || !STORED_GIFT_CARD_LABEL_REGEX.containsMatchIn(trimmed)) return false
        val lower = trimmed.lowercase(Locale.ROOT)
        if (lower in STORED_GIFT_CARD_EXACT_LABELS) return true
        if (extractStoredGiftCardAmountFromText(trimmed, allowStandaloneUnsigned = false) != null) return true
        return STORED_GIFT_CARD_INACTIVE_REGEX.containsMatchIn(trimmed) ||
            trimmed.contains("领货码") ||
            trimmed.contains("抵扣") ||
            trimmed.contains("余额") ||
            trimmed.contains('-')
    }

    private fun isCheckoutNoiseAmountLine(line: String): Boolean {
        val trimmed = line.trim()
        if (trimmed.isEmpty()) return false
        if (containsNoiseAmountKeyword(trimmed)) return true
        return CHECKOUT_QUOTA_NOISE_REGEX.containsMatchIn(trimmed)
    }

    private fun extractDiscountAmountMicros(
        lines: List<String>,
        fields: List<ExtractedField>
    ): Long {
        val unselectedLineIndices = buildUnselectedChannelLineIndices(lines)
        val storedGiftCardLineIndices = buildStoredGiftCardLineIndices(lines)

        // 1. 优先匹配汇总型优惠文案（如「已优惠 ¥5.34」「共优惠 3.00元」「已省¥3.00」「共省13.00元」），命中直接返回，绝不与明细重复叠加
        for ((idx, line) in lines.withIndex()) {
            if (idx in unselectedLineIndices || idx in storedGiftCardLineIndices) continue
            val trimmed = line.trim()
            if (trimmed.isEmpty() ||
                DISCOUNT_NON_DISCOUNT_EXCLUSION_REGEX.containsMatchIn(trimmed) ||
                DISCOUNT_PROMO_OR_INACTIVE_EXCLUSION_REGEX.containsMatchIn(trimmed)
            ) {
                continue
            }
            if (SUMMARY_DISCOUNT_LABEL_REGEX.containsMatchIn(trimmed)) {
                extractPositiveDiscountValueFromLine(trimmed)?.let { return it }
                if ((idx + 1) !in unselectedLineIndices && (idx + 1) !in storedGiftCardLineIndices) {
                    val next = lines.getOrNull(idx + 1)?.trim().orEmpty()
                    if (next.isNotEmpty() &&
                        !DISCOUNT_NON_DISCOUNT_EXCLUSION_REGEX.containsMatchIn(next) &&
                        !DISCOUNT_PROMO_OR_INACTIVE_EXCLUSION_REGEX.containsMatchIn(next) &&
                        !DISCOUNT_NEXT_LINE_PAYMENT_EXCLUSION_REGEX.containsMatchIn(next)
                    ) {
                        extractPositiveDiscountValueFromLine(next, allowStandalone = true)?.let { return it }
                    }
                }
            }
        }

        // 2. 优先扫描「已选中,」/「已选中，」优惠/抵扣行（如「已选中,福利金200可抵¥0.02,」），支持多条不同已选中优惠按行号去重累加并返回
        val selectedEntries = mutableListOf<SelectedDiscountEntry>()
        val selectedConsumedLineIndices = HashSet<Int>()
        for ((idx, line) in lines.withIndex()) {
            if (idx in unselectedLineIndices || idx in storedGiftCardLineIndices) continue
            if (idx in selectedConsumedLineIndices) continue
            val trimmed = line.trim()
            if (!trimmed.startsWith("已选中,") && !trimmed.startsWith("已选中，")) continue
            if (DISCOUNT_NON_DISCOUNT_EXCLUSION_REGEX.containsMatchIn(trimmed) ||
                DISCOUNT_PROMO_OR_INACTIVE_EXCLUSION_REGEX.containsMatchIn(trimmed)
            ) {
                continue
            }
            if (!EXPLICIT_DISCOUNT_KEYWORD_REGEX.containsMatchIn(trimmed)) continue
            if (FULL_REDUCTION_REGEX.containsMatchIn(trimmed) && !trimmed.contains('-')) continue
            val amountMicros = extractPositiveDiscountValueFromLine(trimmed) ?: continue
            selectedConsumedLineIndices.add(idx)
            val isChannelTagMirror = trimmed.contains("支付渠道说明内容") || trimmed.contains("标签信息")
            selectedEntries.add(
                SelectedDiscountEntry(
                    lineIndex = idx,
                    isChannelTagMirror = isChannelTagMirror,
                    kind = normalizeSelectedDiscountKind(trimmed),
                    amountMicros = amountMicros
                )
            )
        }
        if (selectedEntries.isNotEmpty()) {
            val standaloneSelectedKeys = selectedEntries
                .asSequence()
                .filter { !it.isChannelTagMirror && it.kind.isNotEmpty() }
                .map { it.kind to it.amountMicros }
                .toSet()
            var selectedTotalMicros = 0L
            for (entry in selectedEntries) {
                if (entry.isChannelTagMirror &&
                    entry.kind.isNotEmpty() &&
                    (entry.kind to entry.amountMicros) in standaloneSelectedKeys
                ) {
                    continue
                }
                selectedTotalMicros += entry.amountMicros
            }
            if (selectedTotalMicros > 0L) return selectedTotalMicros
        }

        // 3. 匹配明确优惠/立减/红包抵扣字段（FieldKey.IGNORED_AMOUNT）并按金额所在行号去重累加
        val consumedValueLineIndices = HashSet<Int>()
        var totalDiscountMicros = 0L
        for (field in fields) {
            if (field.key != FieldKey.IGNORED_AMOUNT) continue
            if (field.lineIndex in consumedValueLineIndices) continue
            if (field.lineIndex in unselectedLineIndices ||
                field.labelLineIndex in unselectedLineIndices ||
                field.lineIndex in storedGiftCardLineIndices ||
                field.labelLineIndex in storedGiftCardLineIndices
            ) {
                continue
            }
            val label = field.rawLabel.trim()
            val value = field.value.trim()
            if (DISCOUNT_NON_DISCOUNT_EXCLUSION_REGEX.containsMatchIn(label) ||
                DISCOUNT_NON_DISCOUNT_EXCLUSION_REGEX.containsMatchIn(value) ||
                DISCOUNT_PROMO_OR_INACTIVE_EXCLUSION_REGEX.containsMatchIn(label) ||
                DISCOUNT_PROMO_OR_INACTIVE_EXCLUSION_REGEX.containsMatchIn(value)
            ) {
                continue
            }
            if (!EXPLICIT_DISCOUNT_KEYWORD_REGEX.containsMatchIn(label)) continue
            if (FULL_REDUCTION_REGEX.containsMatchIn(value) && !value.contains('-')) continue
            if (field.lineIndex != field.labelLineIndex) {
                if (!canUseNextLineAsDiscountValue(label = label, next = value)) continue
            } else if (DISCOUNT_NEXT_LINE_PAYMENT_EXCLUSION_REGEX.containsMatchIn(value) &&
                !containsNoiseAmountKeyword(value)
            ) {
                continue
            }
            val amountMicros = extractPositiveDiscountValueFromLine(value, allowStandalone = true) ?: continue
            consumedValueLineIndices.add(field.lineIndex)
            if (field.lineIndex == field.labelLineIndex + 2) {
                consumedValueLineIndices.add(field.labelLineIndex + 1)
            }
            totalDiscountMicros += amountMicros
        }

        // 4. 逐行扫描明确优惠关键词并共享 consumedValueLineIndices 去重累加，避免与第 3 步重复计数
        for ((idx, line) in lines.withIndex()) {
            if (idx in unselectedLineIndices || idx in storedGiftCardLineIndices) continue
            if (idx in consumedValueLineIndices) continue
            val trimmed = line.trim()
            if (trimmed.isEmpty() ||
                DISCOUNT_NON_DISCOUNT_EXCLUSION_REGEX.containsMatchIn(trimmed) ||
                DISCOUNT_PROMO_OR_INACTIVE_EXCLUSION_REGEX.containsMatchIn(trimmed)
            ) {
                continue
            }
            if (!EXPLICIT_DISCOUNT_KEYWORD_REGEX.containsMatchIn(trimmed)) continue
            if (FULL_REDUCTION_REGEX.containsMatchIn(trimmed) && !trimmed.contains('-')) continue
            val inlineAmountMicros = extractPositiveDiscountValueFromLine(trimmed)
            if (inlineAmountMicros != null) {
                consumedValueLineIndices.add(idx)
                totalDiscountMicros += inlineAmountMicros
            } else if ((idx + 1) !in unselectedLineIndices &&
                (idx + 1) !in storedGiftCardLineIndices &&
                (idx + 1) !in consumedValueLineIndices
            ) {
                val next = lines.getOrNull(idx + 1)?.trim().orEmpty()
                if (canUseNextLineAsDiscountValue(label = trimmed, next = next)) {
                    val nextAmountMicros = extractPositiveDiscountValueFromLine(next, allowStandalone = true)
                    if (nextAmountMicros != null) {
                        consumedValueLineIndices.add(idx + 1)
                        totalDiscountMicros += nextAmountMicros
                    }
                }
            }
        }
        return totalDiscountMicros
    }

    private fun normalizeSelectedDiscountKind(text: String): String = when {
        text.contains("福利金") -> "福利金"
        text.contains("消费金") -> "消费金"
        text.contains("花呗金") -> "花呗金"
        text.contains("体验金") -> "体验金"
        text.contains("鼓励金") -> "鼓励金"
        text.contains("淘金币") -> "淘金币"
        text.contains("京豆") -> "京豆"
        text.contains("红包") -> "红包"
        text.contains("立减") -> "立减"
        text.contains("满减") -> "满减"
        text.contains("消费券") -> "消费券"
        text.contains("代金券") -> "代金券"
        text.contains("商家券") -> "商家券"
        text.contains("神券") -> "神券"
        text.contains("优惠券") -> "优惠券"
        text.contains("补贴") -> "补贴"
        else -> ""
    }

    private fun canUseNextLineAsDiscountValue(label: String, next: String): Boolean {
        if (next.isEmpty()) return false
        if (DISCOUNT_NON_DISCOUNT_EXCLUSION_REGEX.containsMatchIn(next)) return false
        if (DISCOUNT_PROMO_OR_INACTIVE_EXCLUSION_REGEX.containsMatchIn(next)) return false
        if (DISCOUNT_NEXT_LINE_PAYMENT_EXCLUSION_REGEX.containsMatchIn(next)) return false
        if (label.length > 14 || label.contains('(') || label.contains('（')) return false
        if (!next.contains('-')) {
            if (!isStandaloneAmountLine(next)) return false
            val normalizedLabel = label.trimEnd('>', '›', '＞', ':', '：', ' ')
            if (DISCOUNT_INACTIVE_SELECTOR_WITHOUT_SIGN_REGEX.containsMatchIn(normalizedLabel)) {
                return false
            }
            if (DISCOUNT_CHANNEL_CUE_REGEX.containsMatchIn(normalizedLabel) &&
                normalizedLabel.lowercase(Locale.ROOT) !in LABEL_ONLY_DISCOUNT_WORDS
            ) {
                return false
            }
        }
        return true
    }

    private fun buildUnselectedChannelLineIndices(lines: List<String>): Set<Int> {
        val result = HashSet<Int>()
        var inUnselected = false
        for ((idx, rawLine) in lines.withIndex()) {
            val trimmed = rawLine.trim()
            when {
                isUnselectedChannelStartLine(trimmed) -> {
                    inUnselected = true
                    result.add(idx)
                }
                isChannelBlockBoundaryResetLine(trimmed) -> {
                    inUnselected = false
                }
                inUnselected -> {
                    result.add(idx)
                }
            }
        }
        return result
    }

    private fun isUnselectedChannelStartLine(trimmed: String): Boolean =
        trimmed.startsWith("未选中,") || trimmed.startsWith("未选中，") || trimmed == "未选中"

    private fun isChannelBlockBoundaryResetLine(trimmed: String): Boolean =
        trimmed.startsWith("已选中,") ||
            trimmed.startsWith("已选中，") ||
            trimmed == "已选中" ||
            trimmed == "查看全部" ||
            trimmed == "付款" ||
            trimmed.startsWith("付款,") ||
            trimmed.startsWith("付款，") ||
            trimmed == "确认付款" ||
            trimmed.startsWith("确认付款") ||
            trimmed == "立即付款" ||
            trimmed.startsWith("立即付款")

    private fun extractPositiveDiscountValueFromLine(
        text: String,
        allowStandalone: Boolean = false
    ): Long? {
        val cleaned = text
            .replace(DATETIME_STRIP_REGEX, " ")
            .replace(TIME_ONLY_STRIP_REGEX, " ")
            .replace(CARD_HINT_STRIP_REGEX, " ")
            .trim()
        if (cleaned.isEmpty()) return null
        if (allowStandalone && isStandaloneAmountLine(cleaned)) {
            for (match in AMOUNT_TOKEN_REGEX.findAll(cleaned)) {
                val numStr = match.groupValues.getOrNull(4).orEmpty()
                val micros = MoneyAmount.parseToMicros(numStr) ?: continue
                if (micros > 0L) return micros
            }
        }
        for (match in AMOUNT_TOKEN_REGEX.findAll(cleaned)) {
            val sign1 = match.groupValues.getOrNull(1).orEmpty()
            val prefixCur = match.groupValues.getOrNull(2).orEmpty()
            val sign2 = match.groupValues.getOrNull(3).orEmpty()
            val numStr = match.groupValues.getOrNull(4).orEmpty()
            val suffixCur = match.groupValues.getOrNull(5).orEmpty()
            if (numStr.isBlank()) continue
            val hasMarker = sign1.isNotBlank() || sign2.isNotBlank() ||
                prefixCur.isNotBlank() || suffixCur.isNotBlank() || numStr.contains('.')
            if (!hasMarker) continue
            val micros = MoneyAmount.parseToMicros(numStr) ?: continue
            if (micros > 0L) return micros
        }
        return null
    }

    private fun extractCashierPaymentMethod(
        lines: List<String>,
        fields: List<ExtractedField>
    ): String {
        // 1. 最高优先级：解析「已选中,」/「已选中，」开头的支付渠道描述行（跳过福利金抵扣等非渠道选中行）
        for (rawLine in lines) {
            val trimmed = rawLine.trim()
            if (!trimmed.startsWith("已选中,") && !trimmed.startsWith("已选中，")) continue
            val parsed = parseSelectedCashierChannelLine(trimmed)
            if (parsed.isNotBlank()) {
                return parsed
            }
        }

        // 2. 结构化字段提取（支持紧邻下一行单独存放 (xxxx) / 尾号(xxxx) 时自动拼接）
        val paymentMethodField = fields.firstOrNull { it.key == FieldKey.PAYMENT_METHOD }
        if (paymentMethodField != null) {
            val fromField = sanitizeCashierPaymentMethod(paymentMethodField.value)
            if (fromField.isNotBlank() &&
                !isNonPaymentMethodPlaceholder(fromField) &&
                !isUnselectedChannelStartLine(paymentMethodField.value.trim())
            ) {
                return appendAdjacentCardLast4IfNeeded(fromField, lines, paymentMethodField.lineIndex)
            }
        }

        // 3. 查找「付款方式 / 支付方式 / 扣款方式」后 1~3 行内的真实支付方式（跳过「更换 / >」及未选中区块）
        for ((idx, line) in lines.withIndex()) {
            val trimmed = line.trim().trimEnd(':', '：')
            if (trimmed == "付款方式" || trimmed == "支付方式" || trimmed == "扣款方式" || trimmed == "选择付款方式") {
                var inUnselectedBlock = false
                for (offset in 1..3) {
                    val candidate = lines.getOrNull(idx + offset)?.trim() ?: break
                    if (isUnselectedChannelStartLine(candidate)) {
                        inUnselectedBlock = true
                        continue
                    }
                    if (isChannelBlockBoundaryResetLine(candidate)) {
                        inUnselectedBlock = false
                    }
                    if (inUnselectedBlock) continue
                    val cleaned = sanitizeCashierPaymentMethod(candidate)
                    if (cleaned.isBlank() || isNonPaymentMethodPlaceholder(cleaned)) continue
                    if (isStandalonePaymentInstrumentLine(cleaned)) {
                        return appendAdjacentCardLast4IfNeeded(cleaned, lines, idx + offset)
                    }
                }
            }
        }

        // 4. 兜底：维护 inUnselectedChannelBlock 状态跳过未选中区块，识别独立付款方式并自动拼接下一行尾号
        var inUnselectedChannelBlock = false
        for ((idx, line) in lines.withIndex()) {
            val trimmed = line.trim()
            if (isUnselectedChannelStartLine(trimmed)) {
                inUnselectedChannelBlock = true
                continue
            }
            if (isChannelBlockBoundaryResetLine(trimmed)) {
                inUnselectedChannelBlock = false
            }
            if (inUnselectedChannelBlock) continue
            if (CASHIER_PAYMENT_PROMO_EXCLUSION_REGEX.containsMatchIn(line)) continue
            val cleaned = sanitizeCashierPaymentMethod(line)
            if (cleaned.isBlank() || isNonPaymentMethodPlaceholder(cleaned)) continue
            if (isStandalonePaymentInstrumentLine(cleaned)) {
                if (isStoredGiftCardMethod(cleaned)) {
                    val nextLine = lines.getOrNull(idx + 1)?.trim().orEmpty()
                    if (STORED_GIFT_CARD_INACTIVE_REGEX.containsMatchIn(nextLine) ||
                        nextLine.contains("余额") ||
                        nextLine.contains("抵扣") ||
                        nextLine.contains("已选") ||
                        nextLine.startsWith("-") ||
                        isZeroAmountValue(nextLine)
                    ) {
                        continue
                    }
                }
                return appendAdjacentCardLast4IfNeeded(cleaned, lines, idx)
            }
        }
        return ""
    }

    private fun parseSelectedCashierChannelLine(trimmed: String): String {
        val tokens = trimmed.split(',', '，')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        if (tokens.size < 2) return ""

        var channelName = ""
        var cardLast4 = ""
        for (token in tokens.drop(1)) {
            if (cardLast4.isEmpty()) {
                val tailMatch = CASHIER_CHANNEL_TAIL4_REGEX.find(token)
                if (tailMatch != null) {
                    cardLast4 = tailMatch.groupValues.getOrNull(1)?.takeIf { it.isNotEmpty() }
                        ?: tailMatch.groupValues.getOrNull(2).orEmpty()
                }
            }
            if (channelName.isEmpty() && !CASHIER_PAYMENT_PROMO_EXCLUSION_REGEX.containsMatchIn(token)) {
                val cleaned = sanitizeCashierPaymentMethod(token)
                if (cleaned.isNotBlank() &&
                    !isNonPaymentMethodPlaceholder(cleaned) &&
                    isStandalonePaymentInstrumentLine(cleaned)
                ) {
                    channelName = cleaned
                }
            }
        }
        if (channelName.isEmpty()) return ""
        return if (cardLast4.isNotEmpty() && !CARD_LAST4_SCREEN_REGEX.containsMatchIn(channelName)) {
            "$channelName($cardLast4)"
        } else {
            channelName
        }
    }

    private fun appendAdjacentCardLast4IfNeeded(
        instrument: String,
        lines: List<String>,
        lineIndex: Int
    ): String {
        if (CARD_LAST4_SCREEN_REGEX.containsMatchIn(instrument)) return instrument
        if (!instrument.contains("银行") && !instrument.endsWith("卡")) return instrument
        val nextLine = lines.getOrNull(lineIndex + 1)?.trim() ?: return instrument
        val tailMatch = STANDALONE_CARD_LAST4_LINE_REGEX.matchEntire(nextLine) ?: return instrument
        val last4 = tailMatch.groupValues.getOrNull(1).orEmpty()
        return if (last4.isNotEmpty()) "$instrument($last4)" else instrument
    }

    private fun sanitizeCashierPaymentMethod(raw: String): String {
        if (raw.isBlank()) return ""
        return sanitizePaymentMethodText(raw)
            .replace(CASHIER_PAYMENT_QUOTA_PAREN_STRIP_REGEX, "")
            .replace(CASHIER_PAYMENT_TRAILING_NOISE_REGEX, "")
            .replace(WHITESPACE_RUN_REGEX, " ")
            .trim(' ', '\t', '>', '›', '＞', '·', '•', ',', '，', ':', '：')
    }

    private fun isNonPaymentMethodPlaceholder(text: String): Boolean {
        val lower = text.trim().lowercase(Locale.ROOT)
        return lower.isEmpty() ||
            isPlaceholderFieldValue(text) ||
            lower in CASHIER_PAYMENT_PLACEHOLDERS ||
            isStrictFieldLabel(text)
    }

    private fun isStandalonePaymentInstrumentLine(line: String): Boolean {
        val cleaned = sanitizeCashierPaymentMethod(line)
        if (cleaned.length !in 2..28) return false
        if (CASHIER_PAYMENT_PROMO_EXCLUSION_REGEX.containsMatchIn(line)) return false
        return STANDALONE_PAYMENT_METHOD_LINE_REGEX.matches(cleaned) ||
            CASHIER_EXTENDED_PAYMENT_METHOD_REGEX.matches(cleaned)
    }

    private fun extractCashierGoodsSummary(
        lines: List<String>,
        fields: List<ExtractedField>
    ): String {
        val fromField = cleanNonGenericGoodsSummary(extractGoods(fields))
        if (fromField.isNotBlank()) return fromField
        for ((idx, line) in lines.withIndex()) {
            val trimmed = line.trim()
            val colonIdx = findKeySeparatorIndex(trimmed)
            if (colonIdx > 0) {
                val label = trimmed.substring(0, colonIdx).trim()
                if (label == "订单信息" || label == "商品信息") {
                    val cleaned = cleanNonGenericGoodsSummary(trimmed.substring(colonIdx + 1).trim())
                    if (cleaned.isNotEmpty()) return cleaned
                }
            } else if (trimmed == "订单信息" || trimmed == "商品信息") {
                val next = lines.getOrNull(idx + 1)?.trim().orEmpty()
                if (next.isNotEmpty() &&
                    !isPlaceholderFieldValue(next) &&
                    !isStrictFieldLabelLine(next) &&
                    !isStandaloneAmountLine(next) &&
                    !isStandalonePaymentInstrumentLine(next) &&
                    !isNonMerchantUiText(next.lowercase(Locale.ROOT)) &&
                    !isOrderNoiseWord(next.lowercase(Locale.ROOT)) &&
                    !ORDER_ADDRESS_OR_LOGISTICS_REGEX.containsMatchIn(next)
                ) {
                    val cleaned = cleanNonGenericGoodsSummary(next)
                    if (cleaned.isNotEmpty()) return cleaned
                }
            }
        }
        return ""
    }

    private fun resolveCheckoutAccountRoutingPackage(
        snapshot: ScreenSnapshot,
        pending: PendingCheckoutContext,
        paymentMethodText: String
    ): String {
        val lowerMethod = paymentMethodText.lowercase(Locale.ROOT)
        if (ALIPAY_FAMILY_METHOD_CUES.any { lowerMethod.contains(it) }) {
            return PKG_ALIPAY
        }
        if (WECHAT_FAMILY_METHOD_CUES.any { lowerMethod.contains(it) }) {
            return PKG_WECHAT
        }
        if (pending.isCashierStage && pending.sourcePackage.isNotBlank()) {
            if (!isEcommerceOrDeliveryPackage(pending.sourcePackage)) {
                return pending.sourcePackage
            }
        }
        val lowerCls = snapshot.className.lowercase(Locale.ROOT)
        if (lowerCls.contains("alipay") || lowerCls.contains("msp")) {
            return PKG_ALIPAY
        }
        if (lowerCls.contains("tencent.mm") || lowerCls.contains("walletpaid")) {
            return PKG_WECHAT
        }
        return snapshot.packageName.ifBlank { pending.sourcePackage }
    }

    private fun extractStandalonePaymentMethodLine(lines: List<String>): String {
        for (line in lines) {
            val trimmed = line.trim()
            if (trimmed.length !in 2..24) continue
            if (STANDALONE_PAYMENT_METHOD_LINE_REGEX.matches(trimmed)) {
                return trimmed
            }
        }
        return ""
    }

    private fun matchRepeatedVoucherKey(lowerLine: String): String? {
        for (key in REPEATED_VOUCHER_KEYS) {
            if (lowerLine == key ||
                lowerLine.startsWith("$key:") ||
                lowerLine.startsWith("$key：") ||
                lowerLine.startsWith("$key ") ||
                lowerLine.startsWith("$key\t")
            ) {
                return key
            }
        }
        return null
    }

    private fun hasStandaloneDetailTitleWithoutDone(lowerLines: List<String>): Boolean {
        val hasDone = lowerLines.any { it == "完成" || it == "done" || it == "返回商家" }
        if (hasDone) return false
        return lowerLines.take(4).any { line ->
            DETAIL_HEADER_KEYWORDS.any { line == it }
        }
    }

    private fun detectIgnoredStatus(lines: List<String>, fields: List<ExtractedField>): String? {
        // 退款进度可能拆成多个无障碍节点。仅判断状态及到账提示，避开售后入口和帮助文案。
        if (lines.any { it.contains("退款") || it.contains("退回") }) {
            val refundStatus = lines.filterNot { line ->
                '?' in line || '？' in line || IGNORED_HELP_EXCLUSIONS.any { line.contains(it) }
            }.joinToString("\n") { REFUND_BUTTON_EXCLUSION_REGEX.replace(it, " ") }
            UNSETTLED_REFUND_STATUS.find(refundStatus)?.let { return it.value.trim() }
            if (REFUND_RECEIPT_STATUS.containsMatchIn(refundStatus) &&
                EXPECTED_REFUND_SETTLEMENT.containsMatchIn(refundStatus)
            ) return "退款尚未到账"
        }
        for (field in fields) {
            if (field.key == FieldKey.STATUS) {
                val lowerVal = field.value.lowercase(Locale.ROOT)
                IGNORED_STATUS_KEYWORDS.firstOrNull { lowerVal.contains(it) }?.let { return field.value }
            }
        }

        for (line in lines.take(12)) {
            val lower = line.lowercase(Locale.ROOT)
            if (IGNORED_HELP_EXCLUSIONS.any { lower.contains(it) }) continue
            if (line.length <= 24) {
                IGNORED_STATUS_KEYWORDS.firstOrNull { kw ->
                    lower == kw || lower.startsWith("$kw ") || lower.startsWith("$kw，") || lower.endsWith(kw)
                }?.let { return line }
            }
        }
        return null
    }

    private data class StandaloneAmountLineInfo(
        val index: Int,
        val cleanedLine: String,
        val topPx: Int,
        val heightPx: Int,
        val hasExplicitSign: Boolean,
        val directionalSign: String?,
        val hasCurrencyHint: Boolean
    )

    private fun resolveAmounts(
        lines: List<String>,
        normalizedLines: List<NormalizedLine>,
        fields: List<ExtractedField>,
        ignoredLineIndices: Set<Int>,
        screenHeightPx: Int,
        pageKind: ScreenPageKind = ScreenPageKind.UNKNOWN,
        packageName: String = ""
    ): ResolvedAmountResult? {
        val candidates = mutableListOf<AmountCandidate>()
        val fieldLinesByIndex = fields.associateBy { it.lineIndex }
        val storedGiftCard = extractStoredGiftCardPayment(lines, packageName)
        val storedGiftCardIndices = buildStoredGiftCardLineIndices(lines)
        val effectiveIgnoredIndices = if (storedGiftCardIndices.isEmpty()) {
            ignoredLineIndices
        } else {
            HashSet(ignoredLineIndices).apply { addAll(storedGiftCardIndices) }
        }

        for (field in fields) {
            val role = when (field.key) {
                FieldKey.ACTUAL_AMOUNT -> AmountRole.ACTUAL_PAID
                FieldKey.FOREIGN_AMOUNT -> AmountRole.FOREIGN_ORIG
                FieldKey.AMOUNT -> AmountRole.TRANSACTION_AMOUNT
                FieldKey.ORDER_AMOUNT -> AmountRole.ORDER_AMOUNT
                else -> continue
            }
            val allowBareInteger = role != AmountRole.ORDER_AMOUNT
            val heightPx = normalizedLines.getOrNull(field.lineIndex)?.heightPx ?: 0
            candidates += extractCandidatesFromText(
                text = field.value,
                role = role,
                lineIndex = field.lineIndex,
                allowBareDecimal = true,
                allowBareInteger = allowBareInteger,
                heightPx = heightPx
            )
        }

        // 退款成功页面可能同时显示大字原价和较小的实际退款。仅在退款金额唯一、方向明确时优先采用该字段。
        val refundField = fields.singleOrNull {
            it.key == FieldKey.AMOUNT && it.rawLabel.trimEnd('：', ':') in REFUND_AMOUNT_LABELS
        }
        if (refundField != null && pageKind in setOf(ScreenPageKind.BILL_DETAIL, ScreenPageKind.PAY_SUCCESS) &&
            (fields.any { it.key == FieldKey.STATUS && REFUND_RECEIPT_STATUS.matches(it.value) } ||
                lines.take(8).any { REFUND_RECEIPT_STATUS.matches(it) })
        ) {
            val refund = candidates.singleOrNull { it.lineIndex == refundField.lineIndex }
            if (refund != null && refund.signHint != "-" && candidates.all { it.currency == refund.currency }) {
                return ResolvedAmountResult(refund.amountMicros, refund.currency, cnySettlementMicros = null, dominantSign = "+")
            }
        }

        val hasPositiveActualPaid = candidates.any {
            it.role == AmountRole.ACTUAL_PAID && it.amountMicros > 0L
        }
        val hasZeroCashPayment = hasExplicitZeroCashPayment(lines, fields)

        // 零元现金实付 + 储值礼品卡实扣（如 实付款 ¥0.00 / 在线支付¥0 + 京东E卡/礼品卡和领货码 -¥17.40）直接采纳储值礼品卡实付金额
        if (!hasPositiveActualPaid &&
            hasZeroCashPayment &&
            storedGiftCard != null &&
            storedGiftCard.amountMicros > 0L
        ) {
            return ResolvedAmountResult(
                origAmountMicros = storedGiftCard.amountMicros,
                origCurrency = storedGiftCard.currency,
                cnySettlementMicros = null,
                dominantSign = null,
                paidByStoredGiftCard = true,
                storedGiftCardMethod = storedGiftCard.displayMethod
            )
        }

        // 已支付电商/外卖订单页无显式实付字段时，安全兜底识别「小计 / 合计」金额，优先于单品标价与商品总价
        if (pageKind == ScreenPageKind.ORDER_DETAIL && !hasPositiveActualPaid) {
            candidates += extractSubtotalOrTotalCandidates(
                lines = lines,
                normalizedLines = normalizedLines,
                ignoredLineIndices = effectiveIgnoredIndices
            )
        }

        // 计算有效几何信息与中位文本行高，用于识别上半屏大号主金额 HERO_VISUAL
        val validHeights = normalizedLines.asSequence()
            .map { it.heightPx }
            .filter { it > 0 }
            .sorted()
            .toList()
        val hasValidGeometry = screenHeightPx > 0 && validHeights.isNotEmpty()
        val medianHeight = if (hasValidGeometry) {
            val n = validHeights.size
            if (n % 2 == 1) validHeights[n / 2] else (validHeights[n / 2 - 1] + validHeights[n / 2]) / 2
        } else {
            0
        }
        val upperHalfLimitPx = (screenHeightPx * 0.50f).toInt()

        val firstAnchorFieldLineIndex = fields
            .asSequence()
            .filter {
                it.key == FieldKey.PAYMENT_METHOD ||
                    it.key == FieldKey.TIME ||
                    it.key == FieldKey.ORDER_NO
            }
            .minOfOrNull { it.labelLineIndex }
            ?: Int.MAX_VALUE

        val firstStatusLineIndex = lines.take(12).withIndex()
            .firstOrNull { (idx, rawLine) ->
                val trimmed = rawLine.trim()
                val lower = trimmed.lowercase(Locale.ROOT)
                fields.any { it.key == FieldKey.STATUS && it.labelLineIndex == idx } ||
                    (trimmed.length <= 16 &&
                        STATUS_ANCHOR_PHRASES.any { phrase ->
                            lower == phrase ||
                                lower.startsWith("$phrase ") ||
                                lower.startsWith("$phrase，")
                        })
            }?.index ?: -1

        val standaloneLines = mutableMapOf<Int, StandaloneAmountLineInfo>()
        val nonStandaloneCandidates = mutableListOf<Pair<Int, String>>()

        for ((index, line) in lines.withIndex()) {
            if (index in effectiveIgnoredIndices) continue
            val matchedField = fieldLinesByIndex[index]
            if (matchedField != null) {
                if (matchedField.key in SKIP_AMOUNT_SCAN_KEYS) continue
                if (matchedField.key in EXTRACTED_AMOUNT_KEYS) continue
            }
            if (matchFieldKey(line) != null) continue
            if (isMixedPaymentBreakdownLine(line)) continue

            val cleanedLine = stripNonAmountClauses(line)
            if (cleanedLine.isBlank()) continue
            if (containsNoiseAmountKeyword(cleanedLine)) continue

            val trimmedClean = cleanedLine.trim()
            if (isStandaloneAmountLine(trimmedClean)) {
                val node = normalizedLines.getOrNull(index)
                val directionalSign = extractDirectionalPrefixSign(trimmedClean)
                val hasExplicitSign = trimmedClean.startsWith("-") ||
                    trimmedClean.startsWith("+") ||
                    directionalSign != null
                standaloneLines[index] = StandaloneAmountLineInfo(
                    index = index,
                    cleanedLine = trimmedClean,
                    topPx = node?.topPx ?: -1,
                    heightPx = node?.heightPx ?: 0,
                    hasExplicitSign = hasExplicitSign,
                    directionalSign = directionalSign,
                    hasCurrencyHint = hasExplicitCurrencyHint(trimmedClean)
                )
            } else {
                nonStandaloneCandidates += index to cleanedLine
            }
        }

        val hasStandaloneAmountBeforeStatus = firstStatusLineIndex > 0 &&
            standaloneLines.values.any { it.index in 0 until firstStatusLineIndex }

        val firstSignedOrCurrencyStandaloneIndex = standaloneLines.values
            .asSequence()
            .filter {
                val allowedByStatus = !hasStandaloneAmountBeforeStatus || it.index < firstStatusLineIndex
                allowedByStatus && it.index < 12 && (it.hasExplicitSign || it.hasCurrencyHint)
            }
            .minOfOrNull { it.index }
            ?: -1

        val upperHalfHeights = if (hasValidGeometry) {
            standaloneLines.values
                .filter {
                    (!hasStandaloneAmountBeforeStatus || it.index < firstStatusLineIndex) &&
                        it.topPx in 0..upperHalfLimitPx &&
                        it.heightPx > 0
                }
                .map { it.heightPx }
        } else {
            emptyList()
        }
        val maxTopAmountHeight = upperHalfHeights.maxOrNull() ?: 0
        val secondTopAmountHeight = upperHalfHeights.filter { it < maxTopAmountHeight }.maxOrNull() ?: 0

        val allowHeroPromotion = pageKind != ScreenPageKind.ORDER_DETAIL
        for (info in standaloneLines.values) {
            val blockedByStatusBoundary = hasStandaloneAmountBeforeStatus && info.index > firstStatusLineIndex
            val isHeroVisual = allowHeroPromotion &&
                !blockedByStatusBoundary &&
                hasValidGeometry &&
                info.topPx in 0..upperHalfLimitPx &&
                info.heightPx > 0 &&
                (
                    (medianHeight > 0 &&
                        info.heightPx >= (medianHeight * 1.35f).toInt() &&
                        (maxTopAmountHeight <= 0 || info.heightPx >= (maxTopAmountHeight * 0.80f).toInt())) ||
                        (info.heightPx == maxTopAmountHeight &&
                            ((secondTopAmountHeight > 0 && info.heightPx >= (secondTopAmountHeight * 1.25f).toInt()) ||
                                (secondTopAmountHeight == 0 && medianHeight > 0 && info.heightPx > medianHeight)))
                    )

            val isTextHeroZone = allowHeroPromotion &&
                !blockedByStatusBoundary && (
                (info.index < 18 && info.index < firstAnchorFieldLineIndex) ||
                    (info.index < 12 && info.index == firstSignedOrCurrencyStandaloneIndex)
                )

            val role = when {
                isHeroVisual -> AmountRole.HERO_VISUAL
                isTextHeroZone -> AmountRole.HERO
                else -> AmountRole.GENERIC
            }
            val isHero = role == AmountRole.HERO_VISUAL || role == AmountRole.HERO
            candidates += extractCandidatesFromText(
                text = info.cleanedLine,
                role = role,
                lineIndex = info.index,
                allowBareDecimal = isHero,
                allowBareInteger = isHero && (info.hasExplicitSign || info.directionalSign != null),
                heightPx = info.heightPx,
                defaultSignHint = info.directionalSign
            )
        }

        for ((index, cleanedLine) in nonStandaloneCandidates) {
            val heightPx = normalizedLines.getOrNull(index)?.heightPx ?: 0
            candidates += extractCandidatesFromText(
                text = cleanedLine,
                role = AmountRole.GENERIC,
                lineIndex = index,
                allowBareDecimal = false,
                allowBareInteger = false,
                heightPx = heightPx
            )
        }

        if (storedGiftCard != null && storedGiftCard.amountMicros > 0L && !hasPositiveActualPaid) {
            val hasPositiveCashAlternative = candidates.any {
                it.amountMicros > 0L && (
                    it.role == AmountRole.HERO_VISUAL ||
                        it.role == AmountRole.HERO ||
                        it.role == AmountRole.TRANSACTION_AMOUNT
                    )
            }
            if (!hasPositiveCashAlternative) {
                return ResolvedAmountResult(
                    origAmountMicros = storedGiftCard.amountMicros,
                    origCurrency = storedGiftCard.currency,
                    cnySettlementMicros = null,
                    dominantSign = null,
                    paidByStoredGiftCard = true,
                    storedGiftCardMethod = storedGiftCard.displayMethod
                )
            }
        }

        if (candidates.isEmpty()) return null

        val foreignCandidates = candidates.filter {
            it.hasExplicitCurrency && !it.currency.equals(CurrencyCatalog.DEFAULT_BASE_CURRENCY, ignoreCase = true)
        }
        val cnyCandidates = candidates.filter {
            it.currency.equals(CurrencyCatalog.DEFAULT_BASE_CURRENCY, ignoreCase = true)
        }

        if (foreignCandidates.isNotEmpty() && cnyCandidates.isNotEmpty()) {
            val bestForeign = pickBestCandidate(foreignCandidates)
            val bestCny = pickBestCandidate(cnyCandidates)
            if (bestForeign != null && bestCny != null &&
                isPlausibleSettlementPair(bestForeign, bestCny)
            ) {
                return ResolvedAmountResult(
                    origAmountMicros = bestForeign.amountMicros,
                    origCurrency = bestForeign.currency,
                    cnySettlementMicros = bestCny.amountMicros,
                    dominantSign = bestCny.signHint ?: bestForeign.signHint
                )
            }
        }

        val bestSingle = pickBestCandidate(candidates) ?: return null
        return ResolvedAmountResult(
            origAmountMicros = bestSingle.amountMicros,
            origCurrency = bestSingle.currency,
            cnySettlementMicros = null,
            dominantSign = bestSingle.signHint
        )
    }

    private fun isPlausibleSettlementPair(foreign: AmountCandidate, cny: AmountCandidate): Boolean {
        if (cny.role == AmountRole.ACTUAL_PAID) return true
        val fallbackRate = CurrencyCatalog.find(foreign.currency).fallbackRateToCnyMicros
        val expectedCny = MoneyAmount.convert(foreign.amountMicros, fallbackRate)
        if (expectedCny <= 0L) return false
        // 允许 0.35x ~ 2.8x 弹性范围（覆盖实际汇率波动与手续费，同时排除极小优惠券误配）
        val minAllowed = (expectedCny * 35L) / 100L
        val maxAllowed = (expectedCny * 280L) / 100L
        return cny.amountMicros in minAllowed..maxAllowed
    }

    private fun pickBestCandidate(list: List<AmountCandidate>): AmountCandidate? =
        list.sortedWith { a, b ->
            val roleCmp = b.role.priority.compareTo(a.role.priority)
            if (roleCmp != 0) return@sortedWith roleCmp
            val signCmp = (b.signHint != null).compareTo(a.signHint != null)
            if (signCmp != 0) return@sortedWith signCmp
            val heightCmp = b.heightPx.compareTo(a.heightPx)
            if (heightCmp != 0) return@sortedWith heightCmp
            val lineCmp = a.lineIndex.compareTo(b.lineIndex)
            if (lineCmp != 0) return@sortedWith lineCmp
            b.hasExplicitCurrency.compareTo(a.hasExplicitCurrency)
        }.firstOrNull()

    private fun hasExplicitCurrencyHint(text: String): Boolean =
        AMOUNT_TOKEN_REGEX.findAll(text).any { match ->
            match.groupValues.getOrNull(2).orEmpty().isNotBlank() ||
                match.groupValues.getOrNull(5).orEmpty().isNotBlank()
        }

    private fun isMixedPaymentBreakdownLine(line: String): Boolean {
        if (!line.contains('+')) return false
        return MIXED_PAYMENT_NOISE_REGEX.containsMatchIn(line)
    }

    private fun extractCandidatesFromText(
        text: String,
        role: AmountRole,
        lineIndex: Int,
        allowBareDecimal: Boolean,
        allowBareInteger: Boolean,
        heightPx: Int = 0,
        defaultSignHint: String? = null
    ): List<AmountCandidate> {
        val result = mutableListOf<AmountCandidate>()
        val sanitized = stripNonAmountClauses(text)
        for (match in AMOUNT_TOKEN_REGEX.findAll(sanitized)) {
            val sign1 = match.groupValues.getOrNull(1).orEmpty()
            val prefixCur = match.groupValues.getOrNull(2).orEmpty()
            val sign2 = match.groupValues.getOrNull(3).orEmpty()
            val numStr = match.groupValues.getOrNull(4).orEmpty()
            val suffixCur = match.groupValues.getOrNull(5).orEmpty()

            if (numStr.isBlank()) continue
            val integerPart = numStr.substringBefore('.').replace(",", "")
            if (integerPart.length > 9) continue

            val hasCurrencyToken = prefixCur.isNotBlank() || suffixCur.isNotBlank()
            val hasDecimal = numStr.contains('.')
            if (!hasCurrencyToken) {
                if (hasDecimal && !allowBareDecimal) continue
                if (!hasDecimal && !allowBareInteger) continue
                if (!hasDecimal && integerPart.length == 4 && integerPart.toIntOrNull() in 1900..2100) continue
            }

            val micros = MoneyAmount.parseToMicros(numStr) ?: continue
            if (micros <= 0L) continue

            val currency = if (hasCurrencyToken) {
                val rawToken = prefixCur.ifBlank { suffixCur }
                localRuleParser.normalizeCurrencyToken(rawToken, CurrencyCatalog.DEFAULT_BASE_CURRENCY)
            } else {
                CurrencyCatalog.detectCurrencyFromText(text, CurrencyCatalog.DEFAULT_BASE_CURRENCY)
            }
            val sign = sign1.ifBlank { sign2 }.ifBlank { defaultSignHint ?: "" }.ifBlank { null }

            result.add(
                AmountCandidate(
                    amountMicros = micros,
                    currency = currency,
                    hasExplicitCurrency = hasCurrencyToken,
                    role = role,
                    lineIndex = lineIndex,
                    signHint = sign,
                    heightPx = heightPx
                )
            )
        }
        return result
    }

    private fun extractDirectionalPrefixSign(text: String): String? {
        val trimmed = text.trim()
        if (!isStandaloneAmountLine(trimmed)) return null
        return when {
            DIRECTIONAL_PREFIX_EXPENSE_REGEX.containsMatchIn(trimmed) -> "-"
            DIRECTIONAL_PREFIX_INCOME_REGEX.containsMatchIn(trimmed) -> "+"
            else -> null
        }
    }

    private fun isDirectionalHeroAmountLine(line: String): Boolean {
        val trimmed = line.trim()
        return DIRECTIONAL_HERO_PROTECT_REGEX.containsMatchIn(trimmed) && isStandaloneAmountLine(trimmed)
    }

    private fun isStandaloneAmountLine(line: String): Boolean {
        val stripped = line.replace(WHITESPACE_RUN_REGEX, "")
        return STANDALONE_HERO_AMOUNT_REGEX.matches(stripped)
    }

    private fun stripNonAmountClauses(text: String): String = text
        .replace(DATETIME_STRIP_REGEX, " ")
        .replace(TIME_ONLY_STRIP_REGEX, " ")
        .replace(CARD_HINT_STRIP_REGEX, " ")
        .replace(PARENTHESIZED_DISCOUNT_STRIP_REGEX, " ")
        .replace(USAGE_DISCOUNT_STRIP_REGEX, " ")
        .replace(MIXED_PAYMENT_DISCOUNT_SUFFIX_REGEX, " ")
        .replace(DISCOUNT_BALANCE_STRIP_REGEX, " ")
        .replace(WHITESPACE_RUN_REGEX, " ")
        .trim(' ', '\t', ',', '，', ';', '；', '、', '/', '|')
        .trimEnd('+', ' ')

    private fun sanitizePaymentMethodText(raw: String): String {
        if (raw.isBlank()) return ""
        return raw
            .replace(PARENTHESIZED_DISCOUNT_STRIP_REGEX, " ")
            .replace(MIXED_PAYMENT_DISCOUNT_SUFFIX_REGEX, " ")
            .replace(WHITESPACE_RUN_REGEX, " ")
            .trim(' ', '\t', ',', '，', ';', '；', '、', '/', '|', '+')
    }

    private fun containsNoiseAmountKeyword(text: String): Boolean =
        NOISE_AMOUNT_LINE_KEYWORDS.any { text.contains(it, ignoreCase = true) } ||
            SAVINGS_AMOUNT_REGEX.containsMatchIn(text) ||
            FULL_REDUCTION_REGEX.containsMatchIn(text) ||
            ENGLISH_NOISE_AMOUNT_REGEX.containsMatchIn(text)

    private fun inferTransactionType(
        lines: List<String>,
        fields: List<ExtractedField>,
        dominantSign: String?,
        pageKind: ScreenPageKind = ScreenPageKind.UNKNOWN
    ): String {
        if (pageKind == ScreenPageKind.ORDER_DETAIL && dominantSign != "+") {
            return TransactionType.EXPENSE
        }

        // 第 1 优先级（最高）：主金额本身带有明确正负号，绝不被下方优惠返现/二维码收款/退款详情反转
        if (dominantSign == "-") return TransactionType.EXPENSE
        if (dominantSign == "+") return TransactionType.INCOME

        val hasIncomePaymentField = fields.any {
            it.key == FieldKey.PAYMENT_METHOD && isIncomePaymentMethodLabel(it.rawLabel)
        }
        val hasExpensePaymentField = fields.any {
            it.key == FieldKey.PAYMENT_METHOD && isExpensePaymentMethodLabel(it.rawLabel)
        }
        val hasIncomeTimeField = fields.any {
            it.key == FieldKey.TIME && isIncomeTimeLabel(it.rawLabel)
        }
        val hasExpenseTimeField = fields.any {
            it.key == FieldKey.TIME && isExpenseTimeLabel(it.rawLabel)
        }

        val statusText = extractFirstFieldValue(fields, FieldKey.STATUS)
        val goodsText = extractGoods(fields)
        val headerSlice = lines.take(12).joinToString("\n")
        val checkSurface = "$statusText\n$goodsText\n$headerSlice"
        val sanitizedForRefund = REFUND_BUTTON_EXCLUSION_REGEX.replace(checkSurface, " ")
        val isExplicitFullRefundStatus = FULL_REFUND_STATUS_KEYWORDS.any { kw ->
            statusText.contains(kw, ignoreCase = true) ||
                lines.take(8).any { line ->
                    REFUND_BUTTON_EXCLUSION_REGEX.replace(line, " ").contains(kw, ignoreCase = true)
                }
        }

        // 第 2 优先级：强方向结构字段（如 "收款方式" -> INCOME，"付款方式" -> EXPENSE）
        if (hasIncomePaymentField && !hasExpensePaymentField) {
            return TransactionType.INCOME
        }
        if (hasExpensePaymentField || hasExpenseTimeField) {
            return if (isExplicitFullRefundStatus) TransactionType.INCOME else TransactionType.EXPENSE
        }

        // 第 3 优先级：转账对方已收款 / 待具名对方确认收款等我方支出信号（优先级严格高于分类/付款方/收款时间字段与收入兜底正则）
        if (COUNTERPARTY_RECEIVED_KEYWORDS.any { checkSurface.contains(it, ignoreCase = true) } ||
            hasNamedCounterpartyReceivedOrPending(lines)
        ) {
            return TransactionType.EXPENSE
        }

        if (hasIncomeBillCategoryField(fields)) {
            return TransactionType.INCOME
        }

        val hasUnilateralPayerField = fields.any {
            it.key == FieldKey.PAYER && it.value.isNotBlank() && !isPlaceholderFieldValue(it.value)
        } && fields.none { it.key == FieldKey.PAYEE }
        if (hasUnilateralPayerField) {
            return TransactionType.INCOME
        }

        val hasTransferTimeField = fields.any {
            it.key == FieldKey.TIME && it.rawLabel.contains("转账时间")
        }
        val hasNonTransferIncomeTimeField = hasIncomeTimeField && fields.any { field ->
            field.key == FieldKey.TIME &&
                isIncomeTimeLabel(field.rawLabel) &&
                !(hasTransferTimeField && (field.rawLabel.contains("收款") || field.rawLabel.contains("收钱")))
        }
        if (hasNonTransferIncomeTimeField) {
            return TransactionType.INCOME
        }

        // 第 4 优先级：无正负号且无支出字段时的通用入账/实收语义兜底（支持全页扫描并跳过带问号帮助文案）
        if (INCOME_CONFIRM_REGEX.containsMatchIn(sanitizedForRefund)) {
            return TransactionType.INCOME
        }
        val hasFullPageIncomeNotice = lines.any { rawLine ->
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty() || trimmed.contains('?') || trimmed.contains('？')) {
                false
            } else {
                val sanitizedLine = REFUND_BUTTON_EXCLUSION_REGEX.replace(trimmed, " ")
                FULL_PAGE_INCOME_NOTICE_REGEX.containsMatchIn(sanitizedLine)
            }
        }
        if (hasFullPageIncomeNotice) {
            return TransactionType.INCOME
        }

        return TransactionType.EXPENSE
    }

    private fun hasIncomeBillCategoryField(fields: List<ExtractedField>): Boolean {
        for (field in fields) {
            if (field.key != FieldKey.META) continue
            if (normalizeFieldLabelKey(field.rawLabel) !in BILL_CATEGORY_FIELD_LABELS) continue
            val normalizedValue = field.value
                .trim()
                .trimEnd('>', '›', '＞', ' ', '\t')
                .lowercase(Locale.ROOT)
            if (normalizedValue.isEmpty()) continue
            if (normalizedValue in INCOME_BILL_CATEGORY_VALUES) return true
            if (EXPENSE_CATEGORY_EXCLUSION_KEYWORDS.none { normalizedValue.contains(it) } &&
                INCOME_CATEGORY_SUFFIXES.any { normalizedValue.endsWith(it) }
            ) {
                return true
            }
        }
        return false
    }

    private fun isIncomePaymentMethodLabel(rawLabel: String): Boolean {
        val normalized = normalizeFieldLabelKey(rawLabel)
        return normalized in INCOME_PAYMENT_METHOD_LABELS
    }

    private fun isExpensePaymentMethodLabel(rawLabel: String): Boolean {
        val normalized = normalizeFieldLabelKey(rawLabel)
        return normalized in EXPENSE_PAYMENT_METHOD_LABELS
    }

    private fun isIncomeTimeLabel(rawLabel: String): Boolean {
        val lower = rawLabel.trim().lowercase(Locale.ROOT)
        return INCOME_TIME_KEYWORDS.any { lower.contains(it) }
    }

    private fun isExpenseTimeLabel(rawLabel: String): Boolean {
        val lower = rawLabel.trim().lowercase(Locale.ROOT)
        return EXPENSE_TIME_KEYWORDS.any { lower.contains(it) }
    }

    private fun normalizeFieldLabelKey(rawLabel: String): String {
        val normalized = rawLabel.trim().trimEnd(':', '：').lowercase(Locale.ROOT)
        return UNIT_SUFFIX_STRIP_REGEX.replace(normalized, "").trim()
    }

    private fun computeIsPostFulfillmentReview(
        pageKind: ScreenPageKind,
        lowerLines: List<String>,
        visibleLowerLines: List<String>,
        fields: List<ExtractedField>,
        hasExplicitTimestamp: Boolean,
        timestampMillis: Long,
        capturedAtMillis: Long
    ): Boolean {
        if (pageKind != ScreenPageKind.ORDER_DETAIL) return false
        if (hasExplicitTimestamp &&
            (capturedAtMillis - timestampMillis) > HISTORICAL_ORDER_REVIEW_THRESHOLD_MILLIS
        ) {
            return true
        }
        val statusValues = fields
            .asSequence()
            .filter { it.key == FieldKey.STATUS }
            .map { it.value.lowercase(Locale.ROOT) }
            .toList()
        val hasPostFulfillmentStatus = POST_FULFILLMENT_ORDER_STATUS_KEYWORDS.any { kw ->
            hasOrderReviewKeyword(lowerLines, visibleLowerLines, statusValues, kw)
        }
        if (hasPostFulfillmentStatus) return true

        val hasConfirmReceipt = hasOrderReviewKeyword(lowerLines, visibleLowerLines, statusValues, "确认收货")
        if (!hasConfirmReceipt) return false
        val hasFreshConfirmStrongCue = FRESH_ORDER_CONFIRM_STRONG_KEYWORDS.any { cue ->
            hasOrderReviewKeyword(lowerLines, visibleLowerLines, statusValues, cue)
        }
        return !hasFreshConfirmStrongCue
    }

    private fun hasOrderReviewKeyword(
        lowerLines: List<String>,
        visibleLowerLines: List<String>,
        statusValues: List<String>,
        keyword: String
    ): Boolean {
        val matchesText: (String) -> Boolean = { text ->
            if (keyword == "已完成") {
                val sanitized = text.replace("支付已完成", "").replace("付款已完成", "")
                sanitized.contains(keyword)
            } else {
                text.contains(keyword)
            }
        }
        return lowerLines.any(matchesText) ||
            visibleLowerLines.any(matchesText) ||
            statusValues.any(matchesText)
    }

    private fun extractExplicitTransactionTimestamp(
        fields: List<ExtractedField>,
        lines: List<String>,
        fallbackMillis: Long
    ): Long? {
        val timeFields = fields.filter { it.key == FieldKey.TIME }
        val sortedTimeValues = timeFields.sortedBy { timeLabelPriority(it.rawLabel) }.map { it.value }
        for (raw in sortedTimeValues) {
            parseDateTimeMillis(raw, fallbackMillis)?.let { return it }
        }
        for (line in lines) {
            parseDateTimeMillis(line, fallbackMillis)?.let { return it }
        }
        return null
    }

    private fun extractTransactionTimestamp(
        fields: List<ExtractedField>,
        lines: List<String>,
        fallbackMillis: Long
    ): Long = extractExplicitTransactionTimestamp(fields, lines, fallbackMillis) ?: fallbackMillis

    private fun timeLabelPriority(rawLabel: String): Int {
        val lower = rawLabel.lowercase(Locale.ROOT)
        return when {
            lower.contains("支付时间") || lower.contains("付款时间") || lower.contains("成交时间") ||
                lower.contains("交易时间") || lower.contains("转账时间") || lower.contains("退款时间") ||
                lower.contains("发出时间") || lower.contains("发红包时间") -> 0
            lower.contains("收款时间") || lower.contains("收钱时间") || lower.contains("领取时间") ||
                lower.contains("收红包时间") -> 1
            lower.contains("创建时间") || lower.contains("完成时间") || lower.contains("到账时间") -> 2
            else -> 3
        }
    }

    private fun parseDateTimeMillis(text: String, fallbackMillis: Long): Long? {
        FULL_DATETIME_REGEX.find(text)?.let { m ->
            val year = m.groupValues[1].toIntOrNull() ?: return@let null
            val month = m.groupValues[2].toIntOrNull() ?: return@let null
            val day = m.groupValues[3].toIntOrNull() ?: return@let null
            val hour = m.groupValues[4].toIntOrNull() ?: return@let null
            val minute = m.groupValues[5].toIntOrNull() ?: return@let null
            val second = m.groupValues[6].toIntOrNull() ?: 0
            return toEpochMillis(year, month, day, hour, minute, second)
        }

        MONTH_DAY_TIME_REGEX.find(text)?.let { m ->
            val month = m.groupValues[1].toIntOrNull() ?: return@let null
            val day = m.groupValues[2].toIntOrNull() ?: return@let null
            val hour = m.groupValues[3].toIntOrNull() ?: return@let null
            val minute = m.groupValues[4].toIntOrNull() ?: return@let null
            val second = m.groupValues[5].toIntOrNull() ?: 0
            val fallbackDate = Instant.ofEpochMilli(fallbackMillis).atZone(zoneId).toLocalDateTime()
            var millis = toEpochMillis(fallbackDate.year, month, day, hour, minute, second) ?: return null
            if (millis - fallbackMillis > 2 * 86_400_000L) {
                millis = toEpochMillis(fallbackDate.year - 1, month, day, hour, minute, second) ?: millis
            }
            return millis
        }
        return null
    }

    private fun toEpochMillis(
        year: Int,
        month: Int,
        day: Int,
        hour: Int,
        minute: Int,
        second: Int
    ): Long? = runCatching {
        LocalDateTime.of(year, month, day, hour, minute, second)
            .atZone(zoneId)
            .toInstant()
            .toEpochMilli()
    }.getOrNull()

    private fun extractOrderNo(fields: List<ExtractedField>): String {
        val orderFields = fields
            .filter { it.key == FieldKey.ORDER_NO }
            .sortedBy { orderLabelPriority(it.rawLabel) }
        for (field in orderFields) {
            val cleaned = cleanOrderNo(field.value)
            if (cleaned.isNotEmpty()) return cleaned
        }
        return ""
    }

    private fun orderLabelPriority(rawLabel: String): Int {
        val lower = rawLabel.lowercase(Locale.ROOT)
        return when {
            lower.contains("交易单号") || lower.contains("流水号") || lower.contains("转账单号") ||
                lower.contains("支付单号") || lower.contains("transaction") -> 0
            lower.contains("订单号") || lower.contains("订单编号") || lower.contains("order id") || lower.contains("order no") -> 1
            else -> 2
        }
    }

    private fun cleanOrderNo(raw: String): String {
        val stripped = raw
            .replace(ORDER_NO_ACTION_SUFFIX_REGEX, "")
            .replace(WHITESPACE_RUN_REGEX, "")
            .trim()
        if (stripped.length !in 6..64) return ""
        if (!ORDER_NO_VALID_REGEX.matches(stripped)) return ""
        if (!stripped.any { it.isDigit() }) return ""
        return stripped
    }

    private fun extractAccountHint(paymentMethodText: String, summaryText: String): String {
        val primary = CARD_LAST4_SCREEN_REGEX.find(paymentMethodText)?.groupValues?.getOrNull(1)?.trim().orEmpty()
        if (primary.isNotEmpty()) return primary
        val namedInstrumentHint = extractNamedInstrumentAccountHint(paymentMethodText)
        if (namedInstrumentHint.isNotEmpty()) return namedInstrumentHint
        val fallback = localRuleParser.extractAccountHint(paymentMethodText.ifBlank { summaryText })
        if (fallback.isNotEmpty()) return fallback
        return CARD_LAST4_SCREEN_REGEX.find(summaryText)?.groupValues?.getOrNull(1)?.trim().orEmpty()
    }

    private fun extractNamedInstrumentAccountHint(paymentMethodText: String): String {
        val cleaned = sanitizeCashierPaymentMethod(paymentMethodText)
        if (cleaned.isEmpty()) return ""
        return when {
            cleaned.contains("京东E卡", ignoreCase = true) ||
                cleaned.contains("礼品卡和领货码") ||
                STORED_GIFT_CARD_ECARD_EXACT_REGEX.matches(cleaned) -> "京东E卡"
            cleaned.contains("京东礼品卡") -> "京东礼品卡"
            cleaned == "礼品卡" -> "礼品卡"
            cleaned.contains("京东小金库") -> "京东小金库"
            cleaned.contains("京东白条") -> "京东白条"
            cleaned.contains("QQ钱包", ignoreCase = true) ||
                cleaned.contains("QQ余额", ignoreCase = true) -> "QQ钱包"
            else -> ""
        }
    }

    private fun resolveScreenAccountId(
        packageName: String,
        summaryText: String,
        paymentMethodText: String,
        accountHint: String,
        routingCurrency: String,
        aliases: List<AccountAliasEntity>,
        accounts: List<AccountEntity>
    ): Long? {
        if (accounts.isEmpty()) return null
        val activeIds = accounts.map { it.id }.toSet()
        val enabledAliases = aliases
            .filter { it.enabled && it.accountId in activeIds }
            .sortedWith(compareByDescending<AccountAliasEntity> { it.priority }.thenBy { it.id })

        val cardFullText = listOf(paymentMethodText, summaryText).filter { it.isNotBlank() }.joinToString("\n")

        // 1. 卡尾号（CARD_LAST4）最高优先级路由
        val cardMatches = enabledAliases.filter { alias ->
            alias.matchType.equals(AliasMatchType.CARD_LAST4, ignoreCase = true) &&
                matchesCardLast4(alias.pattern, accountHint, cardFullText)
        }
        if (cardMatches.isNotEmpty()) {
            return cardMatches.first().accountId
        }

        // 2. 若支付方式明确命中非 PACKAGE 别名或账户名，优先于通用应用包名路由
        if (paymentMethodText.isNotBlank()) {
            for (alias in enabledAliases) {
                if (alias.matchType.equals(AliasMatchType.PACKAGE, ignoreCase = true)) continue
                val matched = when (alias.matchType.uppercase(Locale.ROOT)) {
                    AliasMatchType.REGEX -> runCatching {
                        Regex(alias.pattern, RegexOption.IGNORE_CASE).containsMatchIn(paymentMethodText)
                    }.getOrDefault(false)
                    AliasMatchType.KEYWORD -> alias.pattern.isNotBlank() &&
                        paymentMethodText.contains(alias.pattern.trim(), ignoreCase = true)
                    else -> false
                }
                if (matched) return alias.accountId
            }

            accounts
                .filter { acc ->
                    acc.name.length >= 2 && paymentMethodText.contains(acc.name, ignoreCase = true)
                }
                .maxByOrNull { it.name.length }
                ?.let { return it.id }

            val instrumentCore = paymentMethodText
                .replace(PAYMENT_INSTRUMENT_SUFFIX_STRIP_REGEX, "")
                .trim()
            if ((instrumentCore.length >= 3 ||
                    instrumentCore == "花呗" ||
                    instrumentCore == "白条" ||
                    instrumentCore.equals("E卡", ignoreCase = true)) &&
                instrumentCore.lowercase(Locale.ROOT) !in GENERIC_PAYMENT_ACCOUNT_MATCH_EXCLUSIONS
            ) {
                accounts.firstOrNull { acc ->
                    acc.name.contains(instrumentCore, ignoreCase = true)
                }?.let { return it.id }
            }

            if (isQqWalletMethod(paymentMethodText)) {
                val qqWalletBaseMatchText = "$paymentMethodText QQ钱包 QQ余额 财付通"
                val qqWalletExtendedMatchText = "$qqWalletBaseMatchText QQ零钱"
                for (alias in enabledAliases) {
                    if (alias.matchType.equals(AliasMatchType.PACKAGE, ignoreCase = true)) continue
                    val pattern = alias.pattern.trim()
                    if (pattern.isEmpty()) continue
                    val candidateText = if (pattern.contains("qq", ignoreCase = true)) {
                        qqWalletExtendedMatchText
                    } else {
                        qqWalletBaseMatchText
                    }
                    val matched = when (alias.matchType.uppercase(Locale.ROOT)) {
                        AliasMatchType.REGEX -> runCatching {
                            Regex(pattern, RegexOption.IGNORE_CASE).containsMatchIn(candidateText)
                        }.getOrDefault(false)
                        AliasMatchType.KEYWORD -> candidateText.contains(pattern, ignoreCase = true)
                        else -> false
                    }
                    if (matched) return alias.accountId
                }
                for (kw in QQ_WALLET_ACCOUNT_NAME_KEYWORDS) {
                    accounts.firstOrNull { acc ->
                        acc.name.contains(kw, ignoreCase = true)
                    }?.let { return it.id }
                }
            }

            if (isStoredGiftCardMethod(paymentMethodText)) {
                val giftCardMatchText = "$paymentMethodText 京东E卡 京东礼品卡 礼品卡"
                for (alias in enabledAliases) {
                    if (alias.matchType.equals(AliasMatchType.PACKAGE, ignoreCase = true)) continue
                    val matched = when (alias.matchType.uppercase(Locale.ROOT)) {
                        AliasMatchType.REGEX -> runCatching {
                            Regex(alias.pattern, RegexOption.IGNORE_CASE).containsMatchIn(giftCardMatchText)
                        }.getOrDefault(false)
                        AliasMatchType.KEYWORD -> alias.pattern.isNotBlank() &&
                            giftCardMatchText.contains(alias.pattern.trim(), ignoreCase = true)
                        else -> false
                    }
                    if (matched) return alias.accountId
                }
                accounts.firstOrNull { acc ->
                    STORED_GIFT_CARD_ACCOUNT_NAME_KEYWORDS.any { kw ->
                        acc.name.contains(kw, ignoreCase = true)
                    }
                }?.let { return it.id }
            }
        }

        // 3. 手机钱包交通卡刷卡页面：若未命中显式别名，优先路由至公交卡/交通卡账户
        val isPhoneWallet = packageName.lowercase(Locale.ROOT) in PHONE_WALLET_PACKAGES
        if (isPhoneWallet) {
            val matchedByAlias = enabledAliases.any { alias ->
                when (alias.matchType.uppercase(Locale.ROOT)) {
                    AliasMatchType.REGEX -> runCatching {
                        Regex(alias.pattern, RegexOption.IGNORE_CASE).containsMatchIn(cardFullText)
                    }.getOrDefault(false)
                    AliasMatchType.KEYWORD -> alias.pattern.isNotBlank() &&
                        cardFullText.contains(alias.pattern.trim(), ignoreCase = true)
                    AliasMatchType.PACKAGE -> alias.pattern.trim().equals(packageName.trim(), ignoreCase = true)
                    else -> false
                }
            }
            if (!matchedByAlias) {
                accounts.firstOrNull { acc ->
                    TRANSIT_ACCOUNT_NAME_KEYWORDS.any { kw -> acc.name.contains(kw, ignoreCase = true) }
                }?.let { return it.id }
            }
        }

        // 4. 复用 LocalRuleParser 标准路由（REGEX -> KEYWORD -> PACKAGE -> 币种匹配 -> 默认账户）
        val input = CaptureInput(
            channel = CaptureChannel.SCREEN,
            sourcePackage = packageName,
            title = "",
            content = cardFullText
        )
        return localRuleParser.resolveAccountId(
            input = input,
            fullText = cardFullText,
            accountHint = accountHint,
            currency = routingCurrency,
            aliases = aliases,
            accounts = accounts
        )
    }

    private fun matchesCardLast4(pattern: String, accountHint: String, fullText: String): Boolean {
        val clean = pattern.trim()
        if (clean.isEmpty()) return false
        if (accountHint.isNotBlank() && accountHint.equals(clean, ignoreCase = true)) return true
        val escaped = Regex.escape(clean)
        val regex = Regex("(?:尾号|末四位|卡号[*xX]*|[*]{2,}|[(（]|ending\\s+in)\\s*$escaped\\b", RegexOption.IGNORE_CASE)
        return regex.containsMatchIn(fullText)
    }

    private fun resolveMerchant(
        lines: List<String>,
        fields: List<ExtractedField>,
        txType: String,
        packageName: String = ""
    ): String {
        val heroMerchant = extractHeroMerchant(lines, packageName)
            ?.takeIf { !isGenericChannelMerchant(it) }
        val explicitShort = fields
            .filter { it.key == FieldKey.MERCHANT }
            .mapNotNull { cleanMerchantCandidate(it.value) }
            .firstOrNull { !isGenericChannelMerchant(it) }
        val qrPayee = extractQrPayeeMerchant(lines, txType)
            ?.takeIf { !isGenericChannelMerchant(it) }

        if (!explicitShort.isNullOrBlank()) {
            // 若商户全称是结算主体（如“商户_王禹睿”、“个体户xxx”、“xx有限公司”），而顶部有更直观的店名（如“哆哆酸辣粉”），优先采用顶部直观店名
            if (!heroMerchant.isNullOrBlank() &&
                isSettlementEntityName(explicitShort) &&
                !isSettlementEntityName(heroMerchant)
            ) {
                return heroMerchant
            }
            if (!qrPayee.isNullOrBlank() &&
                looksLikePersonalNicknameOrPhone(explicitShort) &&
                !looksLikePersonalNicknameOrPhone(qrPayee)
            ) {
                return qrPayee
            }
            return explicitShort
        }

        if (!qrPayee.isNullOrBlank() &&
            (heroMerchant.isNullOrBlank() || looksLikePersonalNicknameOrPhone(heroMerchant))
        ) {
            return qrPayee
        }

        if (!heroMerchant.isNullOrBlank()) {
            return heroMerchant
        }

        val payee = fields
            .filter { it.key == FieldKey.PAYEE || (txType == TransactionType.INCOME && it.key == FieldKey.PAYER) }
            .mapNotNull { cleanMerchantCandidate(it.value) }
            .firstOrNull { !isGenericChannelMerchant(it) }
        if (!payee.isNullOrBlank()) return payee

        val goods = fields
            .filter {
                it.key == FieldKey.GOODS &&
                    normalizeFieldLabelKey(it.rawLabel) !in NOTE_ONLY_GOODS_LABELS
            }
            .mapNotNull { cleanMerchantCandidate(it.value) }
            .firstOrNull { !isGenericChannelMerchant(it) }
        if (!goods.isNullOrBlank()) return goods

        return ""
    }

    private fun extractQrPayeeMerchant(lines: List<String>, txType: String): String? {
        val pattern = if (txType == TransactionType.INCOME) {
            QR_INCOME_PAYER_REGEX
        } else {
            QR_EXPENSE_PAYEE_REGEX
        }
        for (line in lines) {
            val match = pattern.find(line) ?: continue
            val rawCandidate = match.groupValues.getOrNull(1)?.trim().orEmpty()
            val cleaned = cleanMerchantCandidate(rawCandidate) ?: continue
            if (cleaned.isNotBlank() && !isGenericChannelMerchant(cleaned)) {
                return cleaned
            }
        }
        return null
    }

    private fun looksLikePersonalNicknameOrPhone(name: String): Boolean {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return false
        if (LONG_DIGIT_RUN_REGEX.containsMatchIn(trimmed)) return true
        if (MASKED_PHONE_REGEX.containsMatchIn(trimmed)) return true
        val lower = trimmed.lowercase(Locale.ROOT)
        if (PERSONAL_NICKNAME_PREFIXES.any { lower.startsWith(it) }) return true
        return MASKED_PERSONAL_NAME_REGEX.matches(trimmed)
    }

    private fun isSettlementEntityName(name: String): Boolean {
        val trimmed = name.trim()
        return trimmed.startsWith("商户_") ||
            trimmed.startsWith("个体户") ||
            trimmed.endsWith("有限公司") ||
            trimmed.endsWith("有限责任公司") ||
            trimmed.endsWith("经营部") ||
            trimmed.endsWith("个体工商户") ||
            trimmed.endsWith("分公司")
    }

    private fun extractHeroMerchant(lines: List<String>, packageName: String = ""): String? {
        val topSlice = lines.take(20)
        val isTaobao = packageName.equals(PKG_TAOBAO, ignoreCase = true)
        var deferredShellMerchant: String? = null
        for ((index, line) in topSlice.withIndex()) {
            val lineKey = matchFieldKey(line)
            if (lineKey == FieldKey.IGNORED_AMOUNT) {
                val nextLine = topSlice.getOrNull(index + 1)
                val nextIsHeroAmount = index <= 2 &&
                    nextLine != null &&
                    isStandaloneAmountLine(nextLine) &&
                    !containsNoiseAmountKeyword(nextLine) &&
                    !STRICT_DISCOUNT_TITLE_REGEX.containsMatchIn(line)
                if (!nextIsHeroAmount) continue
            } else if (lineKey == FieldKey.ACTUAL_AMOUNT &&
                (line.trim() == "已支付" || line.trim() == "已付") &&
                !looksLikeAmountLineValue(topSlice.getOrNull(index + 1))
            ) {
                continue
            } else if (lineKey != null) {
                break
            }
            if (findKeySeparatorIndex(line) > 0) {
                val label = line.substring(0, findKeySeparatorIndex(line))
                val sepKey = matchFieldKey(label)
                if (sepKey == FieldKey.IGNORED_AMOUNT) continue
                if (sepKey != null) break
            }
            if (NOISE_MERCHANT_LINE_REGEX.containsMatchIn(line)) continue
            if (CHANNEL_PREFIXED_ACTUAL_PAID_REGEX.matches(line.trim())) continue
            if (ORDER_ADDRESS_OR_LOGISTICS_REGEX.containsMatchIn(line) && !STORE_NAME_SUFFIX_REGEX.containsMatchIn(line)) continue
            if (MASKED_PHONE_REGEX.containsMatchIn(line)) continue
            if (isStandaloneAmountLine(line)) continue
            if (isStandalonePaymentInstrumentLine(line)) continue
            if (FULL_DATETIME_REGEX.containsMatchIn(line) || TIME_ONLY_STRIP_REGEX.matches(line.trim())) continue

            val cleaned = cleanMerchantCandidate(line) ?: continue
            if (cleaned.isNotBlank()) {
                if (isTaobao && cleaned.lowercase(Locale.ROOT) in TAOBAO_SHELL_MERCHANTS_FOR_HERO) {
                    if (deferredShellMerchant == null) deferredShellMerchant = cleaned
                    continue
                }
                return cleaned
            }
        }
        return deferredShellMerchant
    }

    private fun isNonMerchantUiText(lower: String): Boolean {
        val normalized = lower.trim()
        if (normalized.isEmpty()) return true
        return normalized in UI_STOP_WORDS ||
            normalized in PLACEHOLDER_FIELD_VALUES ||
            PLACEHOLDER_FIELD_PREFIXES.any { normalized.startsWith(it) } ||
            UI_STOP_PREFIXES.any { normalized.startsWith(it) } ||
            PAY_SUCCESS_PHRASES.any { normalized == it } ||
            IGNORED_STATUS_KEYWORDS.any { normalized == it } ||
            matchesPaidOrFulfillmentPrefix(normalized, includeExclamation = true) ||
            COMPLETION_FULFILLMENT_KEYWORDS.any {
                normalized == it || normalized.startsWith("$it ") || normalized.startsWith("$it，")
            } ||
            ETA_DELIVERY_ANCHOR_REGEX.containsMatchIn(normalized) ||
            isStandaloneCartIconLine(normalized) ||
            isMarketingOrPromoNoiseLine(normalized)
    }

    private fun isOrderNoiseWord(lower: String): Boolean {
        val normalized = lower.trim()
        if (normalized.isEmpty()) return true
        return ORDER_NOISE_UI_WORDS.any {
            normalized == it || normalized.startsWith("$it ") || normalized.endsWith(it)
        }
    }

    private fun matchesPaidOrFulfillmentPrefix(lower: String, includeExclamation: Boolean): Boolean =
        ORDER_PAID_STATUS_KEYWORDS.any { kw ->
            lower == kw ||
                lower.startsWith("$kw ") ||
                lower.startsWith("$kw，") ||
                lower.startsWith("$kw,") ||
                lower.startsWith("$kw(") ||
                lower.startsWith("$kw（") ||
                (includeExclamation && (lower.startsWith("$kw!") || lower.startsWith("$kw！")))
        }

    private fun isMarketingOrPromoNoiseLine(lower: String): Boolean =
        isMarketingOrPromoNoiseLineStatic(lower)

    private data class OrderDetailExtractedInfo(
        val merchant: String,
        val goodsSummary: String
    )

    private fun extractOrderDetailMerchantAndGoods(
        lines: List<String>,
        fields: List<ExtractedField>
    ): OrderDetailExtractedInfo {
        var merchant = ""
        var merchantLineIndex = -1
        var fallbackPlatformShell: Pair<Int, String>? = null

        val explicitMerchant = fields
            .filter { it.key == FieldKey.MERCHANT }
            .mapNotNull { cleanOrderStoreName(it.value) }
            .firstOrNull { !isGenericChannelMerchant(it) && !isPlatformShellMerchant(it) }
        if (!explicitMerchant.isNullOrBlank()) {
            merchant = explicitMerchant
            merchantLineIndex = fields.firstOrNull { it.key == FieldKey.MERCHANT }?.lineIndex ?: -1
        }

        if (merchant.isBlank()) {
            var skipNextAddressOrTracking = false
            for ((index, rawLine) in lines.withIndex()) {
                val trimmed = rawLine.trim()
                if (trimmed.isEmpty()) continue
                if (isOrderMetadataBoundaryLine(trimmed)) break
                if (isStandaloneAddressOrTrackingLabel(trimmed)) {
                    skipNextAddressOrTracking = true
                    continue
                }
                if (skipNextAddressOrTracking) {
                    skipNextAddressOrTracking = false
                    if (looksLikeStandaloneAddressOrTrackingValue(trimmed)) continue
                }
                val shellCandidate = extractPlatformShellLineIfApplicable(trimmed)
                if (shellCandidate != null && fallbackPlatformShell == null) {
                    fallbackPlatformShell = index to shellCandidate
                }
                if (isIgnoredOrderCandidateLine(trimmed)) continue

                val hasStoreCue = trimmed.endsWith(">") ||
                    trimmed.endsWith("›") ||
                    trimmed.endsWith("＞") ||
                    STORE_NAME_SUFFIX_REGEX.containsMatchIn(trimmed)
                if (hasStoreCue) {
                    val cleaned = cleanOrderStoreName(trimmed)
                    if (!cleaned.isNullOrBlank()) {
                        merchant = cleaned
                        merchantLineIndex = index
                        break
                    }
                }
            }
        }

        if (merchant.isBlank()) {
            var skipNextAddressOrTracking = false
            val nonIgnoredCandidates = mutableListOf<Pair<Int, String>>()
            for ((index, rawLine) in lines.withIndex()) {
                val trimmed = rawLine.trim()
                if (trimmed.isEmpty()) continue
                if (isOrderMetadataBoundaryLine(trimmed)) break
                if (isStandaloneAddressOrTrackingLabel(trimmed)) {
                    skipNextAddressOrTracking = true
                    continue
                }
                if (skipNextAddressOrTracking) {
                    skipNextAddressOrTracking = false
                    if (looksLikeStandaloneAddressOrTrackingValue(trimmed)) continue
                }
                if (isIgnoredOrderCandidateLine(trimmed)) continue
                if (ORDER_QTY_ONLY_REGEX.matches(trimmed) ||
                    ORDER_SKU_PREFIX_REGEX.containsMatchIn(trimmed) ||
                    PURE_TRACKING_OR_ORDER_CODE_REGEX.matches(trimmed)
                ) {
                    continue
                }
                val cleaned = cleanOrderStoreName(trimmed)
                if (!cleaned.isNullOrBlank() && cleaned.length <= 28) {
                    nonIgnoredCandidates.add(index to cleaned)
                }
            }

            val firstCandidate = nonIgnoredCandidates.firstOrNull()
            if (firstCandidate != null) {
                val (firstIdx, firstText) = firstCandidate
                val firstRaw = lines[firstIdx].trim()
                val treatFirstAsProduct = fallbackPlatformShell != null && (
                    looksLikeOrderProductLine(firstRaw, lines, firstIdx) ||
                        (nonIgnoredCandidates.size == 1 && !hasCommercialEntityCue(firstText))
                    )
                if (treatFirstAsProduct) {
                    merchant = fallbackPlatformShell!!.second
                    merchantLineIndex = fallbackPlatformShell.first
                } else {
                    merchant = firstText
                    merchantLineIndex = firstIdx
                }
            } else if (fallbackPlatformShell != null) {
                merchant = fallbackPlatformShell.second
                merchantLineIndex = fallbackPlatformShell.first
            }
        }

        val itemEntries = mutableListOf<String>()
        var lastItemHasQtyOrPrice = false
        val startIdx = if (merchantLineIndex >= 0) merchantLineIndex + 1 else 0
        var skipNextAddressOrTracking = false

        for (index in startIdx until lines.size) {
            val trimmed = lines[index].trim()
            if (trimmed.isEmpty()) continue
            if (isOrderMetadataBoundaryLine(trimmed)) break
            if (isStandaloneAmountLine(trimmed) || AMOUNT_ONLY_LINE_REGEX.matches(trimmed.replace(" ", ""))) {
                if (itemEntries.isNotEmpty()) lastItemHasQtyOrPrice = true
                continue
            }
            if (isStandaloneAddressOrTrackingLabel(trimmed)) {
                skipNextAddressOrTracking = true
                continue
            }
            if (skipNextAddressOrTracking) {
                skipNextAddressOrTracking = false
                if (looksLikeStandaloneAddressOrTrackingValue(trimmed)) continue
            }

            if (ORDER_QTY_ONLY_REGEX.matches(trimmed)) {
                if (itemEntries.isNotEmpty()) {
                    itemEntries[itemEntries.lastIndex] = "${itemEntries.last()} $trimmed"
                    lastItemHasQtyOrPrice = true
                }
                continue
            }

            if (isOrderCandidateHardExcluded(trimmed, checkNoiseAmount = false)) continue

            val rawWithoutPrice = trimmed
                .replace(TRAILING_ITEM_PRICE_REGEX, "")
                .replace(WHITESPACE_RUN_REGEX, " ")
                .replace(ORDER_ITEM_EDGE_PUNCT_REGEX, "")
                .trim()
            if (rawWithoutPrice.isEmpty()) continue

            val cleanedItem = if (ORDER_SKU_PREFIX_REGEX.containsMatchIn(rawWithoutPrice)) {
                rawWithoutPrice
            } else {
                sanitizeGoodsSummaryText(rawWithoutPrice)
            }
            if (cleanedItem.length < 2 || !cleanedItem.any { it.isLetterOrDigit() }) continue
            if (merchant.isNotBlank() && cleanedItem.equals(merchant, ignoreCase = true)) continue
            if (!ORDER_SKU_PREFIX_REGEX.containsMatchIn(cleanedItem) &&
                (isIgnoredOrderCandidateLine(cleanedItem) || isGenericGoodsPlaceholder(cleanedItem))
            ) {
                continue
            }

            if (ORDER_QTY_ONLY_REGEX.matches(cleanedItem)) {
                if (itemEntries.isNotEmpty()) {
                    itemEntries[itemEntries.lastIndex] = "${itemEntries.last()} $cleanedItem"
                    lastItemHasQtyOrPrice = true
                }
                continue
            }

            val looksLikeSku = !lastItemHasQtyOrPrice &&
                itemEntries.isNotEmpty() &&
                (ORDER_SKU_PREFIX_REGEX.containsMatchIn(cleanedItem) ||
                    (cleanedItem.length <= 28 && !ITEM_TITLE_WITH_QTY_REGEX.containsMatchIn(cleanedItem) &&
                        (cleanedItem.contains('/') || cleanedItem.contains(';') || cleanedItem.contains('；') ||
                            cleanedItem.contains('-') || ITEM_QTY_SUFFIX_REGEX.containsMatchIn(cleanedItem))))

            if (looksLikeSku) {
                val qtyMatch = ITEM_QTY_SUFFIX_REGEX.find(cleanedItem)
                if (qtyMatch != null) {
                    val specOnly = cleanedItem.substring(0, qtyMatch.range.first).trim()
                    val qtyPart = qtyMatch.groupValues[1].trim()
                    val updated = if (specOnly.isNotEmpty()) {
                        "${itemEntries.last()} ($specOnly) $qtyPart"
                    } else {
                        "${itemEntries.last()} $qtyPart"
                    }
                    itemEntries[itemEntries.lastIndex] = updated
                    lastItemHasQtyOrPrice = true
                } else {
                    itemEntries[itemEntries.lastIndex] = "${itemEntries.last()} ($cleanedItem)"
                }
                continue
            }

            if (itemEntries.size < 4) {
                itemEntries.add(cleanedItem)
                lastItemHasQtyOrPrice = ITEM_QTY_SUFFIX_REGEX.containsMatchIn(cleanedItem)
            }
        }

        val fallbackGoods = cleanNonGenericGoodsSummary(extractGoods(fields))
        val goodsSummary = when {
            itemEntries.isNotEmpty() -> cleanNonGenericGoodsSummary(itemEntries.joinToString("、").take(110))
            else -> fallbackGoods
        }
        return OrderDetailExtractedInfo(merchant = merchant, goodsSummary = goodsSummary)
    }

    private fun isStandaloneAddressOrTrackingLabel(trimmed: String): Boolean {
        val normalized = trimmed.trim().trimEnd(':', '：', ' ').lowercase(Locale.ROOT)
        return normalized in STANDALONE_ADDRESS_OR_TRACKING_LABELS
    }

    private fun looksLikeStandaloneAddressOrTrackingValue(trimmed: String): Boolean {
        if (PURE_TRACKING_OR_ORDER_CODE_REGEX.matches(trimmed)) return true
        if (ORDER_ADDRESS_OR_LOGISTICS_REGEX.containsMatchIn(trimmed) && !STORE_NAME_SUFFIX_REGEX.containsMatchIn(trimmed)) {
            return true
        }
        return CHINESE_ADDRESS_FALLBACK_REGEX.containsMatchIn(trimmed) && !STORE_NAME_SUFFIX_REGEX.containsMatchIn(trimmed)
    }

    private fun extractPlatformShellLineIfApplicable(trimmed: String): String? {
        val cleanChevrons = trimmed.replace(Regex("[>›＞»]+\\s*$"), "").trim()
        val lower = cleanChevrons.lowercase(Locale.ROOT)
        if (lower in ORDER_PLATFORM_SHELL_LINES) {
            return cleanChevrons
        }
        return null
    }

    private fun looksLikeOrderProductLine(trimmed: String, lines: List<String>, lineIndex: Int): Boolean {
        if (ITEM_QTY_SUFFIX_REGEX.containsMatchIn(trimmed) ||
            ORDER_PRODUCT_UNIT_REGEX.containsMatchIn(trimmed)
        ) {
            return true
        }
        val next = lines.getOrNull(lineIndex + 1)?.trim().orEmpty()
        return next.isNotEmpty() &&
            (ORDER_QTY_ONLY_REGEX.matches(next) || ORDER_SKU_PREFIX_REGEX.containsMatchIn(next))
    }

    private fun isOrderCandidateHardExcluded(line: String, checkNoiseAmount: Boolean = true): Boolean {
        if (isStoredGiftCardMetadataLine(line)) return true
        if (isStrictFieldLabelLine(line) && !line.startsWith("商品") && !line.startsWith("店铺") && !line.startsWith("商家")) {
            return true
        }
        if (matchFieldKey(line) == FieldKey.IGNORED_AMOUNT) return true
        if (isMixedPaymentBreakdownLine(line)) return true
        if (containsNoiseAmountKeyword(line) && (checkNoiseAmount || hasDecimalOrSymbolAmount(line))) {
            return true
        }
        if (isStandaloneAmountLine(line) || AMOUNT_ONLY_LINE_REGEX.matches(line.replace(" ", ""))) return true
        if (FULL_DATETIME_REGEX.containsMatchIn(line) || MONTH_DAY_TIME_REGEX.containsMatchIn(line) ||
            TIME_ONLY_STRIP_REGEX.matches(line.trim())
        ) {
            return true
        }
        val trimmed = line.trim()
        if (PURE_TRACKING_OR_ORDER_CODE_REGEX.matches(trimmed)) return true
        if (ORDER_ADDRESS_OR_LOGISTICS_REGEX.containsMatchIn(trimmed) && !STORE_NAME_SUFFIX_REGEX.containsMatchIn(trimmed)) return true
        if (MASKED_PHONE_REGEX.containsMatchIn(trimmed)) return true
        return false
    }

    private fun normalizeTextForCategoryLookup(text: String): String =
        text.replace(SAMS_CLUB_CATEGORY_ALIAS_REGEX, "山姆")

    private fun isOrderMetadataBoundaryLine(line: String): Boolean {
        val trimmed = line.trim()
        if (trimmed.isNotEmpty() &&
            !containsNoiseAmountKeyword(trimmed) &&
            (SUBTOTAL_OR_TOTAL_LABEL_REGEX.matches(trimmed) || SUBTOTAL_OR_TOTAL_AMOUNT_REGEX.containsMatchIn(trimmed))
        ) {
            return true
        }
        val colonIdx = findKeySeparatorIndex(line)
        if (colonIdx <= 0 &&
            (trimmed == "已支付" || trimmed == "已付") &&
            matchSpaceSeparatedField(trimmed) == null
        ) {
            return false
        }
        val key = if (colonIdx > 0) {
            matchFieldKey(line.substring(0, colonIdx))
        } else {
            matchStrictFieldKeyInLine(line)
        }
        return key == FieldKey.ACTUAL_AMOUNT ||
            key == FieldKey.ORDER_AMOUNT ||
            key == FieldKey.ORDER_NO ||
            key == FieldKey.TIME ||
            key == FieldKey.PAYMENT_METHOD
    }

    private fun isIgnoredOrderCandidateLine(line: String): Boolean {
        if (isOrderCandidateHardExcluded(line)) return true
        val trimmed = line.trim()
        val lower = trimmed.lowercase(Locale.ROOT)
        if (isNonMerchantUiText(lower) ||
            isMarketingOrPromoNoiseLine(lower) ||
            isActionButtonOnly(line) ||
            isPlaceholderFieldValue(line)
        ) {
            return true
        }
        if (isOrderNoiseWord(lower)) return true
        val trimmedNoAmount = stripTrailingGluedOrParenAmount(trimmed)
        if (trimmedNoAmount.isNotEmpty() && trimmedNoAmount != trimmed) {
            val lowerNoAmount = trimmedNoAmount.lowercase(Locale.ROOT)
            if (isNonMerchantUiText(lowerNoAmount) ||
                isMarketingOrPromoNoiseLine(lowerNoAmount) ||
                isOrderNoiseWord(lowerNoAmount)
            ) {
                return true
            }
        }
        val lowerNoChevron = lower.trimEnd('>', '›', '＞', '»', ' ')
        if (matchesPaidOrFulfillmentPrefix(lowerNoChevron, includeExclamation = true)) {
            return true
        }
        return false
    }

    private fun cleanOrderStoreName(raw: String): String? {
        val cleanedChevrons = raw
            .replace(Regex("[>›＞»]+\\s*$"), "")
            .replace(Regex("\\s*(?:进店逛逛|进入店铺|进店|官方认证)$"), "")
            .trim()
        return cleanMerchantCandidate(cleanedChevrons)
    }

    private fun isPlatformShellMerchant(merchant: String): Boolean {
        val lower = merchant.trim().lowercase(Locale.ROOT)
        if (lower.isEmpty()) return false
        if (lower in PLATFORM_SHELL_MERCHANTS) return true
        return PLATFORM_SHELL_SUBSTRINGS.any { lower.contains(it) }
    }

    private fun isGenericWalletBrand(merchant: String): Boolean {
        val lower = merchant.trim().lowercase(Locale.ROOT)
        return lower in GENERIC_WALLET_BRANDS
    }

    private fun unpackPlatformShellGoods(shellMerchant: String, rawGoods: String): Pair<String, String> {
        var cleaned = rawGoods.trim()
        repeat(2) {
            cleaned = cleaned.replace(PLATFORM_GOODS_PREFIX_REGEX, "").trim()
            cleaned = cleaned.replace(PLATFORM_GOODS_ORDER_ID_PREFIX_REGEX, "").trim()
        }
        cleaned = cleaned.replace(PLATFORM_GOODS_EMBEDDED_ORDER_ID_REGEX, " ").trim()
        cleaned = cleaned.replace(Regex("^[\\-—:：/·|\\s]+|[\\-—:：/·|\\s]+$"), "").trim()

        val platformShort = resolvePlatformShortName(shellMerchant, rawGoods)
        if (cleaned.isEmpty()) {
            return platformShort.ifBlank { shellMerchant } to ""
        }

        val shopMatch = SHOP_NAME_FROM_GOODS_REGEX.find(cleaned)
        if (shopMatch != null) {
            val extractedShop = cleanOrderStoreName(shopMatch.groupValues[1])
            if (!extractedShop.isNullOrBlank() && !isPlatformShellMerchant(extractedShop)) {
                return extractedShop to cleaned
            }
        }

        val conciseGoods = cleaned.take(24).trim()
        val displayMerchant = if (platformShort.isNotBlank() && !conciseGoods.startsWith(platformShort)) {
            "$platformShort·$conciseGoods"
        } else {
            conciseGoods
        }
        return displayMerchant to cleaned
    }

    private fun resolvePlatformShortName(shellMerchant: String, rawGoods: String): String {
        val combined = "$shellMerchant $rawGoods".lowercase(Locale.ROOT)
        return when {
            combined.contains("拼多多") || combined.contains("寻梦") -> "拼多多"
            combined.contains("天猫") -> "天猫"
            combined.contains("淘宝") -> "淘宝"
            combined.contains("京东") -> "京东"
            combined.contains("美团") || combined.contains("三快在线") -> "美团"
            combined.contains("饿了么") || combined.contains("拉扎斯") -> "饿了么"
            combined.contains("抖音") || combined.contains("合众易宝") -> "抖音"
            combined.contains("小红书") || combined.contains("行吟信息") -> "小红书"
            combined.contains("得物") || combined.contains("识装信息") -> "得物"
            combined.contains("唯品会") -> "唯品会"
            combined.contains("盒马") -> "盒马"
            combined.contains("山姆") -> "山姆"
            else -> ""
        }
    }

    private fun stripTrailingGluedOrParenAmount(text: String): String = text
        .replace(TRAILING_PAREN_AMOUNT_REGEX, "")
        .replace(TRAILING_GLUED_AMOUNT_REGEX, "")
        .replace(Regex("[：:，,。\\-—>›＞\\s]+$"), "")
        .trim()

    private fun cleanMerchantCandidate(raw: String): String? {
        var s = raw.trim()
        if (s.isEmpty()) return null
        if (isStrictFieldLabel(s) || isPlaceholderFieldValue(s)) return null

        // 在剥离“向/给/在/付款/转账”等前后缀之前先检查原始文本，避免“在浏览器打开”或“在线支付：¥0”等绕过停用词表
        if (isNonMerchantUiText(s.lowercase(Locale.ROOT))) return null

        val withoutTrailingAmount = stripTrailingGluedOrParenAmount(s)
        if (withoutTrailingAmount.isNotEmpty() && withoutTrailingAmount != s) {
            s = withoutTrailingAmount
            if (isStrictFieldLabel(s) || isPlaceholderFieldValue(s)) return null
            if (isNonMerchantUiText(s.lowercase(Locale.ROOT))) return null
        }

        // 解包“待XXX确认/收款”及“来自XXX的转账/红包”包裹文案
        MERCHANT_PENDING_WRAPPER_REGEX.matchEntire(s)?.let { m ->
            val inner = m.groupValues[1].trim()
            if (inner.isNotEmpty()) s = inner
        }
        MERCHANT_FROM_WRAPPER_REGEX.matchEntire(s)?.let { m ->
            val inner = m.groupValues[1].trim()
            if (inner.isNotEmpty()) s = inner
        }

        s = s.replace(MERCHANT_ACTION_PREFIX_REGEX, "")
        repeat(2) {
            s = s.replace(MERCHANT_ACTION_SUFFIX_REGEX, "")
        }
        s = s.replace(Regex("^[：:，,。\\-—>›＞\\s]+|[：:，,。.;；>›＞\\s]+$"), "")
            .trim()

        val withoutMaskedRealName = s.replace(TRAILING_MASKED_REALNAME_PAREN_REGEX, "").trim()
        if (withoutMaskedRealName.isNotEmpty()) {
            s = withoutMaskedRealName
        }

        if (s.length < 2 || s.length > 40) return null
        if (isStrictFieldLabel(s) || isPlaceholderFieldValue(s)) return null

        val lower = s.lowercase(Locale.ROOT)
        if (isNonMerchantUiText(lower)) return null
        if (ORDER_ADDRESS_OR_LOGISTICS_REGEX.containsMatchIn(s) && !STORE_NAME_SUFFIX_REGEX.containsMatchIn(s)) return null
        if (PURE_NUMBER_OR_CARD_REGEX.matches(s) || PURE_TRACKING_OR_ORDER_CODE_REGEX.matches(s)) return null
        if (AMOUNT_ONLY_LINE_REGEX.matches(s.replace(" ", ""))) return null
        if (FULL_DATETIME_REGEX.containsMatchIn(s) || MONTH_DAY_TIME_REGEX.containsMatchIn(s)) return null
        return s
    }

    private fun isP2pPersonalCounterpartyToClear(
        merchant: String,
        lines: List<String>,
        ignoredLineIndices: Set<Int>
    ): Boolean {
        val trimmed = merchant.trim()
        if (trimmed.isEmpty()) return false
        if (trimmed.lowercase(Locale.ROOT) in P2P_PRESERVED_LABEL_MERCHANTS) return false
        if (hasCommercialEntityCue(trimmed)) return false
        if (!isP2pTransferOrRedPacketContext(lines, ignoredLineIndices)) return false
        return looksLikePersonalNicknameOrPhone(trimmed) ||
            trimmed.startsWith("wxid_", ignoreCase = true) ||
            trimmed.length <= 24
    }

    private fun isP2pTransferOrRedPacketContext(
        lines: List<String>,
        ignoredLineIndices: Set<Int>
    ): Boolean {
        val lowerNonNoiseLines = lines.withIndex()
            .filter { (_, line) -> line.trim().lowercase(Locale.ROOT) !in CHROME_NOISE_LINES }
        if (lowerNonNoiseLines.any { (_, line) ->
                val lower = line.lowercase(Locale.ROOT)
                P2P_COMMERCIAL_EXCLUSION_MARKERS.any { lower.contains(it) }
            }
        ) {
            return false
        }

        return lowerNonNoiseLines.any { (idx, line) ->
            if (idx in ignoredLineIndices) return@any false
            if (containsNoiseAmountKeyword(line) &&
                (AMOUNT_TOKEN_REGEX.containsMatchIn(line) || isStandaloneAmountLine(line))
            ) {
                return@any false
            }
            val lower = line.lowercase(Locale.ROOT)
            P2P_CONTEXT_MARKERS.any { lower.contains(it) } ||
                P2P_TRANSFER_LINE_REGEX.containsMatchIn(line)
        }
    }

    private fun hasCommercialEntityCue(name: String): Boolean {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return false
        val lower = trimmed.lowercase(Locale.ROOT)
        if (COMMERCIAL_ENTITY_KEYWORDS.any { lower.contains(it) }) return true
        return COMMERCIAL_STORE_SUFFIX_REGEX.containsMatchIn(trimmed)
    }

    private fun isGenericChannelMerchant(merchant: String): Boolean {
        val lower = merchant.trim().lowercase(Locale.ROOT)
        return lower in GENERIC_CHANNEL_MERCHANTS || isBankOrPaymentShellMerchant(merchant)
    }

    private fun extractFirstFieldValue(fields: List<ExtractedField>, key: FieldKey): String =
        fields.firstOrNull { it.key == key }?.value?.trim().orEmpty()

    private fun extractGoods(fields: List<ExtractedField>): String =
        fields.asSequence()
            .filter { it.key == FieldKey.GOODS }
            .map { it.value.trim() }
            .firstOrNull { value ->
                value.isNotEmpty() &&
                    !isPlaceholderFieldValue(value) &&
                    value.lowercase(Locale.ROOT) !in CHROME_NOISE_LINES
            }
            .orEmpty()

    private fun buildSummaryText(lines: List<String>): String {
        val filtered = lines.filterNot { line ->
            line.trim().lowercase(Locale.ROOT) in CHROME_NOISE_LINES
        }
        val joined = filtered.joinToString("\n")
        return if (joined.length <= 1200) joined else joined.take(1197) + "..."
    }

    private fun buildCleanClassificationSummary(
        lines: List<String>,
        pageKind: ScreenPageKind,
        packageName: String = ""
    ): String {
        val promoNoiseRegex = if (packageName.equals(PKG_TAOBAO, ignoreCase = true)) {
            TAOBAO_OWN_PAY_SUCCESS_PROMO_NOISE_REGEX
        } else {
            PAY_SUCCESS_PROMO_NOISE_REGEX
        }
        val filtered = lines.filterNot { line ->
            val trimmed = line.trim()
            val lower = trimmed.lowercase(Locale.ROOT)
            lower in CHROME_NOISE_LINES ||
                BILL_PROMO_AND_DISCLAIMER_REGEX.containsMatchIn(trimmed) ||
                DISCOUNT_BREAKDOWN_CLASSIFY_NOISE_REGEX.containsMatchIn(trimmed) ||
                isMarketingOrPromoNoiseLine(lower) ||
                (ORDER_ADDRESS_OR_LOGISTICS_REGEX.containsMatchIn(trimmed) && !STORE_NAME_SUFFIX_REGEX.containsMatchIn(trimmed)) ||
                MASKED_PHONE_REGEX.containsMatchIn(trimmed) ||
                (pageKind == ScreenPageKind.PAY_SUCCESS && promoNoiseRegex.containsMatchIn(trimmed))
        }
        val joined = filtered.joinToString("\n")
        return if (joined.length <= 1200) joined else joined.take(1197) + "..."
    }

    private fun buildCompactNote(
        goodsDesc: String,
        merchant: String,
        paymentMethodText: String,
        orderNo: String,
        isOrderDetail: Boolean = false
    ): String {
        val cleanGoods = cleanNonGenericGoodsSummary(goodsDesc)
        val maxGoodsLen = if (isOrderDetail) 96 else 48
        val maxTotalLen = if (isOrderDetail) 140 else 96
        val parts = buildList {
            if (cleanGoods.isNotBlank() && !cleanGoods.equals(merchant, ignoreCase = true)) {
                add(cleanGoods.take(maxGoodsLen))
            }
            if (paymentMethodText.isNotBlank()) {
                add(paymentMethodText.take(28))
            }
            if (orderNo.isNotBlank()) {
                add("单号:$orderNo")
            }
        }
        val joined = parts.joinToString(" · ")
        return if (joined.length <= maxTotalLen) joined else joined.take(maxTotalLen - 3) + "..."
    }

    private fun buildAutoTagContextText(
        packageName: String,
        merchant: String,
        rawMerchant: String,
        goodsDesc: String,
        rawGoods: String,
        note: String,
        extraHints: List<String>
    ): String {
        val pkgLower = packageName.trim().lowercase(Locale.ROOT)
        val cleanRawGoods = sanitizeGoodsSummaryText(rawGoods)
            .takeUnless {
                it.isBlank() ||
                    isMarketingOrPromoNoiseLine(it.lowercase(Locale.ROOT)) ||
                    ORDER_ADDRESS_OR_LOGISTICS_REGEX.containsMatchIn(it)
            }
            .orEmpty()
        val cleanGoods = cleanNonGenericGoodsSummary(goodsDesc)
        val phoneWalletTransitCue = if (
            pkgLower in PHONE_WALLET_PACKAGES &&
            extraHints.contains("地铁公交")
        ) {
            "刷卡 扣费"
        } else {
            ""
        }
        return listOf(
            merchant.trim(),
            rawMerchant.trim(),
            cleanGoods,
            cleanRawGoods,
            note.trim(),
            extraHints.joinToString(" "),
            phoneWalletTransitCue
        )
            .filter { it.isNotBlank() }
            .distinct()
            .joinToString(" ")
    }

    companion object {
        private const val PKG_WECHAT = "com.tencent.mm"
        private const val PKG_ALIPAY = "com.eg.android.AlipayGphone"
        private const val PKG_QQ = "com.tencent.mobileqq"
        private const val PKG_TIM = "com.tencent.tim"
        private const val PKG_TAOBAO = "com.taobao.taobao"
        private const val PKG_JD = "com.jingdong.app.mall"

        private fun isQqPackage(packageName: String): Boolean =
            packageName.equals(PKG_QQ, ignoreCase = true) ||
                packageName.equals(PKG_TIM, ignoreCase = true)

        private fun isQqWalletMethod(paymentMethodText: String): Boolean {
            val lower = paymentMethodText.trim().lowercase(Locale.ROOT)
            return lower.contains("qq钱包") ||
                lower.contains("qq余额") ||
                lower.contains("qq零钱") ||
                lower == "财付通"
        }

        private val WATCHED_EXACT_PACKAGES: Set<String> = hashSetOf(
            PKG_WECHAT,
            PKG_ALIPAY,
            PKG_QQ,
            PKG_TIM,
            "com.unionpay",
            "com.jd.jrapp",
            "com.sankuai.meituan",
            // 电商、外卖与本地生活平台
            "com.xunmeng.pinduoduo",
            "com.taobao.taobao",
            "com.tmall.wireless",
            "com.taobao.idlefish",
            "com.jingdong.app.mall",
            "com.sankuai.meituan.takeoutnew",
            "com.dianping.v1",
            "me.ele",
            "com.ss.android.ugc.aweme",
            "com.ss.android.ugc.aweme.lite",
            "com.xingin.xhs",
            "com.shizhuang.duapp",
            "com.achievo.vipshop",
            "com.wudaokou.hippo",
            "cn.samsclub.app",
            // 手机钱包与 NFC 交通卡服务
            "com.miui.tsmclient",
            "com.mipay.wallet",
            "com.xiaomi.pass",
            "com.huawei.wallet",
            "com.hihonor.wallet",
            "com.finshell.wallet",
            "com.coloros.wallet",
            "com.vivo.wallet",
            "com.samsung.android.spay",
            // 主流银行与境外支付（精确包名，与 KairoAccessibilityService.applyDynamicPackageFilter 保持 100% 一致）
            "cmb.pb",
            "com.cmbchina.pb",
            "com.cmbchina.ccd.pluto.cmbActivity",
            "com.icbc",
            "com.icbc.androidclient",
            "com.icbc.elife",
            "com.chinamworld.main",
            "com.ccb.longzhifu",
            "com.android.bankabc",
            "com.chinamworld.bocmbci",
            "com.boc.bocsoft.mobilebanking",
            "com.bankcomm.Bankcomm",
            "com.yitong.mbank.psbc",
            "com.ecitic.bank.mobile",
            "cn.com.spdb.mobilebank.per",
            "com.spdb.mobilebank.per",
            "com.cib.cibmb",
            "cn.com.cmbc.newmbank",
            "com.cebbank.mobile.cemb",
            "com.pingan.paces.ccms",
            "com.cgbchina.xpt",
            "com.hxb.mobile.client",
            "com.webank.wemoney",
            "com.mybank.android.phone",
            "com.transferwise.android",
            "com.wise.android",
            "com.revolut.revolut",
            "com.paypal.android.p2pmobile",
            "com.android.vending",
            "com.google.android.apps.walletnfcrel",
            "com.hsbc.hsbcchina",
            "uk.co.hsbc.hsbcukmobilebanking",
            "com.hk.hsbc.mobile",
            "com.citi.citimobile",
            "com.chase.sig.android",
            "co.uk.getmondo",
            "com.monzo.android",
            "de.number26.android",
            "hk.alipay.wallet",
            "com.octopuscards.nfc_reader",
            "com.starlingbank.android"
        )

        /** O(1) 精确包名白名单判断，零内存分配，与动态 packageNames 过滤器保持一致。 */
        fun isWatchedPackage(packageName: String): Boolean =
            packageName.isNotEmpty() && packageName in WATCHED_EXACT_PACKAGES

        fun watchedExactPackages(): Set<String> = WATCHED_EXACT_PACKAGES

        fun ecommerceOnlyPackages(): Set<String> = ECOMMERCE_AND_DELIVERY_PACKAGES

        fun isEcommerceOrDeliveryPackage(packageName: String): Boolean =
            packageName.trim().lowercase(Locale.ROOT) in ECOMMERCE_AND_DELIVERY_PACKAGES

        private fun isBankOrPaymentShellMerchant(merchant: String): Boolean {
            val trimmed = merchant.trim()
            if (trimmed.isEmpty()) return false
            val lower = trimmed.lowercase(Locale.ROOT)
            if (lower in PAYMENT_ACCOUNT_SHELL_MERCHANTS) return true
            val withoutLast4 = trimmed.replace(TRAILING_CARD_LAST4_PAREN_REGEX, "").trim()
            if (withoutLast4.isNotEmpty() && withoutLast4 != trimmed) {
                val lowerNoLast4 = withoutLast4.lowercase(Locale.ROOT)
                if (lowerNoLast4 in GENERIC_CHANNEL_MERCHANTS || lowerNoLast4 in PAYMENT_ACCOUNT_SHELL_MERCHANTS) {
                    return true
                }
            }
            return isBankIssuerShellMerchant(withoutLast4.ifBlank { trimmed })
        }

        internal fun isGenericCheckoutMerchant(merchant: String): Boolean {
            val trimmed = merchant.trim()
            val lower = trimmed.lowercase(Locale.ROOT)
            if (lower.length < 2) return true
            if (lower in GENERIC_CHANNEL_MERCHANTS) return true
            if (isBankOrPaymentShellMerchant(trimmed)) return true
            if (lower in TAOBAO_SHELL_MERCHANTS_FOR_HERO) return true
            if (lower in PLATFORM_SHELL_MERCHANTS) return true
            if (PLATFORM_SHELL_SUBSTRINGS.any { lower.contains(it) }) return true
            if (lower in UI_STOP_WORDS || lower in ORDER_NOISE_UI_WORDS) return true
            return isMarketingOrPromoNoiseLineStatic(lower)
        }

        internal fun isGenericGoodsPlaceholder(goods: String): Boolean {
            val trimmed = goods.trim()
            if (trimmed.isEmpty()) return true
            val collapsed = trimmed
                .replace(WHITESPACE_RUN_REGEX, " ")
                .replace(ORDER_ITEM_EDGE_PUNCT_REGEX, "")
                .trim()
            if (collapsed.isEmpty() || !collapsed.any { it.isLetterOrDigit() }) return true

            val lower = collapsed.lowercase(Locale.ROOT)
            if (lower in PLACEHOLDER_FIELD_VALUES ||
                PLACEHOLDER_FIELD_PREFIXES.any { lower.startsWith(it) } ||
                lower in GENERIC_GOODS_EXACT_PLACEHOLDERS ||
                lower in UI_STOP_WORDS ||
                lower in GENERIC_CHANNEL_MERCHANTS ||
                lower in ORDER_NOISE_UI_WORDS
            ) {
                return true
            }
            if (isPureOrderOrNumberPlaceholder(collapsed)) return true
            if (isMarketingOrPromoNoiseLineStatic(lower) ||
                (ORDER_ADDRESS_OR_LOGISTICS_REGEX.containsMatchIn(collapsed) && !STORE_NAME_SUFFIX_REGEX.containsMatchIn(collapsed))
            ) {
                return true
            }

            val withoutAmount = collapsed
                .replace(TRAILING_PAREN_AMOUNT_REGEX, "")
                .replace(TRAILING_GLUED_AMOUNT_REGEX, "")
                .replace(ORDER_ITEM_EDGE_PUNCT_REGEX, "")
                .trim()
            if (withoutAmount.isEmpty()) return true
            val lowerNoAmount = withoutAmount.lowercase(Locale.ROOT)
            if (lowerNoAmount != lower && (
                    lowerNoAmount in GENERIC_GOODS_EXACT_PLACEHOLDERS ||
                        lowerNoAmount in UI_STOP_WORDS ||
                        lowerNoAmount in GENERIC_CHANNEL_MERCHANTS ||
                        lowerNoAmount in ORDER_NOISE_UI_WORDS ||
                        isMarketingOrPromoNoiseLineStatic(lowerNoAmount)
                    )
            ) {
                return true
            }

            var strippedShell = withoutAmount
            repeat(2) {
                strippedShell = strippedShell.replace(PLATFORM_GOODS_PREFIX_REGEX, "").trim()
                strippedShell = strippedShell.replace(PLATFORM_GOODS_ORDER_ID_PREFIX_REGEX, "").trim()
            }
            strippedShell = strippedShell.replace(ORDER_ITEM_EDGE_PUNCT_REGEX, "").trim()
            if (strippedShell.isEmpty() || isPureOrderOrNumberPlaceholder(strippedShell)) return true

            if (GENERIC_GOODS_SHELL_REGEX.matches(lowerNoAmount)) return true

            val segments = collapsed.split(GOODS_SEGMENT_SPLIT_REGEX)
                .map { it.trim() }
                .filter { it.isNotEmpty() }
            if (segments.size > 1 && segments.all { isSingleSegmentGenericOrNoise(it) }) {
                return true
            }
            return false
        }

        internal fun choosePreferredGoodsSummary(existing: String, incoming: String): String {
            val cleanExisting = cleanNonGenericGoodsSummary(existing)
            val cleanIncoming = cleanNonGenericGoodsSummary(incoming)
            return when {
                cleanExisting.isNotEmpty() && cleanIncoming.isNotEmpty() ->
                    pickMoreInformativeGoods(cleanExisting, cleanIncoming)
                cleanIncoming.isNotEmpty() -> cleanIncoming
                cleanExisting.isNotEmpty() -> cleanExisting
                else -> ""
            }
        }

        private fun cleanNonGenericGoodsSummary(raw: String): String {
            val sanitized = sanitizeGoodsSummaryText(raw)
            if (sanitized.isEmpty() || isGenericGoodsPlaceholder(sanitized)) return ""
            return sanitized
        }

        private fun sanitizeGoodsSummaryText(raw: String): String {
            var cleaned = raw
                .replace(WHITESPACE_RUN_REGEX, " ")
                .replace(ORDER_ITEM_EDGE_PUNCT_REGEX, "")
                .trim()
            if (cleaned.isEmpty()) return ""

            cleaned = BRACKETED_PROMO_BADGE_REGEX.replace(cleaned) { match ->
                val inner = match.groupValues[1].trim()
                if (isPromoOrServiceBadgeContent(inner)) " " else match.value
            }
            cleaned = TRAILING_PAREN_PROMO_BADGE_REGEX.replace(cleaned) { match ->
                val inner = match.groupValues[1].trim()
                if (isPromoOrServiceBadgeContent(inner)) "" else match.value
            }
            cleaned = cleaned.replace(WHITESPACE_RUN_REGEX, " ").replace(ORDER_ITEM_EDGE_PUNCT_REGEX, "").trim()

            repeat(3) {
                val next = cleaned
                    .replace(LEADING_PROMO_BADGE_REGEX, "")
                    .replace(TRAILING_PROMO_BADGE_REGEX, "")
                    .replace(WHITESPACE_RUN_REGEX, " ")
                    .replace(ORDER_ITEM_EDGE_PUNCT_REGEX, "")
                    .trim()
                if (next == cleaned) return@repeat
                cleaned = next
            }
            if (cleaned.isEmpty()) return ""
            val lower = cleaned.lowercase(Locale.ROOT)
            if (isMarketingOrPromoNoiseLineStatic(lower)) return ""
            if (ORDER_ADDRESS_OR_LOGISTICS_REGEX.containsMatchIn(cleaned) && !STORE_NAME_SUFFIX_REGEX.containsMatchIn(cleaned)) {
                return ""
            }
            return cleaned
        }

        private fun isPromoOrServiceBadgeContent(inner: String): Boolean {
            if (inner.isBlank()) return true
            val lower = inner.trim().lowercase(Locale.ROOT)
            return isMarketingOrPromoNoiseLineStatic(lower) ||
                lower in SERVICE_BADGE_AND_PROMO_TOKENS
        }

        private fun isSingleSegmentGenericOrNoise(segment: String): Boolean {
            val cleaned = segment.replace(ORDER_ITEM_EDGE_PUNCT_REGEX, "").trim()
            if (cleaned.isEmpty()) return true
            val lower = cleaned.lowercase(Locale.ROOT)
            return lower in GENERIC_GOODS_EXACT_PLACEHOLDERS ||
                lower in UI_STOP_WORDS ||
                lower in ORDER_NOISE_UI_WORDS ||
                lower in SERVICE_BADGE_AND_PROMO_TOKENS ||
                isMarketingOrPromoNoiseLineStatic(lower) ||
                isPureOrderOrNumberPlaceholder(cleaned) ||
                GENERIC_GOODS_SHELL_REGEX.matches(lower)
        }

        private fun isPureOrderOrNumberPlaceholder(text: String): Boolean {
            val stripped = text.trim()
            if (stripped.isEmpty()) return true
            if (PURE_NUMBER_OR_CARD_REGEX.matches(stripped)) return true
            if (PURE_TRACKING_OR_ORDER_CODE_REGEX.matches(stripped)) return true
            if (ORDER_NO_PREFIXED_PLACEHOLDER_REGEX.matches(stripped)) return true
            val noSpace = stripped.replace(WHITESPACE_RUN_REGEX, "")
            if (STANDALONE_HERO_AMOUNT_REGEX.matches(noSpace)) return true
            return false
        }

        private fun pickMoreInformativeGoods(existing: String, incoming: String): String {
            if (existing.equals(incoming, ignoreCase = true)) return existing
            val existingScore = goodsInformativenessScore(existing)
            val incomingScore = goodsInformativenessScore(incoming)
            if (incomingScore != existingScore) {
                return if (incomingScore > existingScore) incoming else existing
            }
            val existingHasPromo = hasMarketingOrPromoFragment(existing)
            val incomingHasPromo = hasMarketingOrPromoFragment(incoming)
            if (existingHasPromo != incomingHasPromo) {
                return if (!incomingHasPromo) incoming else existing
            }
            return existing
        }

        private fun goodsInformativenessScore(text: String): Int {
            val withoutPromo = sanitizeGoodsSummaryText(text)
            val core = withoutPromo.ifBlank { text }
            return core.count { it.isLetterOrDigit() }
        }

        private fun hasMarketingOrPromoFragment(text: String): Boolean {
            val lower = text.trim().lowercase(Locale.ROOT)
            if (lower.isEmpty()) return false
            if (isMarketingOrPromoNoiseLineStatic(lower)) return true
            return SERVICE_BADGE_AND_PROMO_TOKENS.any { token ->
                token.length >= 3 && lower.contains(token)
            }
        }

        private fun isMarketingOrPromoNoiseLineStatic(lower: String): Boolean {
            val normalized = lower.trim()
            if (normalized.isEmpty()) return false
            if (MARKETING_PROMO_CONTAINS_KEYWORDS.any { normalized.contains(it) }) return true
            if (MARKETING_PROMO_NOISE_REGEX.containsMatchIn(normalized)) return true
            if (MARKETING_SHORT_CTA_BUTTONS.any { btn ->
                    normalized == btn || (normalized.length <= 10 && normalized.startsWith(btn))
                }
            ) {
                return true
            }
            return isPurePromoOrServiceBadgeLine(normalized)
        }

        private fun isPurePromoOrServiceBadgeLine(normalizedLower: String): Boolean {
            val tokens = normalizedLower.split(BADGE_TOKEN_SPLIT_REGEX)
                .map { it.trim('(', ')', '（', '）', '[', ']', '【', '】', ' ', '\t') }
                .filter { it.isNotEmpty() }
            if (tokens.isEmpty()) return false
            var substantiveCount = 0
            for (token in tokens) {
                if (STANDALONE_HERO_AMOUNT_REGEX.matches(token) || BADGE_OPTIONAL_COUNT_REGEX.matches(token)) {
                    continue
                }
                val isBadge = token in SERVICE_BADGE_AND_PROMO_TOKENS ||
                    MARKETING_PROMO_NOISE_REGEX.containsMatchIn(token) ||
                    token in MARKETING_SHORT_CTA_BUTTONS ||
                    MARKETING_PROMO_CONTAINS_KEYWORDS.any { token.contains(it) }
                if (!isBadge) return false
                substantiveCount++
            }
            return substantiveCount > 0
        }

        /**
         * 统一确认阶段金额解析优先级（供 CheckoutSessionTracker 与 buildCheckoutConfirmedOutcome 共用）：
         * 1. 若确认信号自带明确正向金额：PAY_SUCCESS 无条件采用；ORDER_DETAIL 仅在 Stage 1 有频道优惠且实付 < 订单价时保留 Stage 1 实付；
         * 2. 若确认信号无金额（如闪帧/「点击去查看订单详情」），回退使用前置挂起金额。
         */
        internal fun resolveConfirmedCheckoutAmountMicros(
            pending: PendingCheckoutContext,
            signal: CheckoutCompletionSignal
        ): Long {
            val confirmedAmount = signal.confirmedAmountMicros?.takeIf { it > 0L }
                ?: return pending.origAmountMicros
            return when {
                signal.pageKind == ScreenPageKind.PAY_SUCCESS -> confirmedAmount
                signal.pageKind == ScreenPageKind.ORDER_DETAIL &&
                    pending.isCashierStage &&
                    pending.origAmountMicros > 0L &&
                    pending.discountAmountMicros > 0L &&
                    pending.origAmountMicros < confirmedAmount -> pending.origAmountMicros
                else -> confirmedAmount
            }
        }

        /**
         * 拦截微信聊天与公众号/服务号消息流窗口、支付宝聊天/主 Tab/登录窗口，以及抖音/主流电商/外卖的信息流、搜索、聊天、购物车、商品详情等非结账窗口，避免滑动信息流时误触发扫描。
         * 明确放行真实支付成功页、收银台、订单详情页及内嵌支付容器（MMWebViewUI、WalletOrderInfoNewUI、TBMainActivity、NewPageActivity 等）。
         */
        fun isBlockedChatOrFeedWindow(packageName: String, className: String): Boolean {
            val pkg = packageName.trim()
            val lowerPkg = pkg.lowercase(Locale.ROOT)
            val lowerCls = className.trim().lowercase(Locale.ROOT)
            if (lowerPkg.isEmpty() || lowerCls.isEmpty()) return false
            return when {
                pkg.equals(PKG_WECHAT, ignoreCase = true) -> {
                    if (WECHAT_SAFE_WINDOW_CLASSES.any { lowerCls.contains(it) }) {
                        false
                    } else {
                        WECHAT_BLOCKED_WINDOW_TOKENS.any { lowerCls.contains(it) }
                    }
                }
                pkg.equals(PKG_ALIPAY, ignoreCase = true) -> {
                    ALIPAY_BLOCKED_WINDOW_TOKENS.any { lowerCls.contains(it) }
                }
                isQqPackage(pkg) -> {
                    if (QQ_SAFE_WINDOW_TOKENS.any { lowerCls.contains(it) }) {
                        false
                    } else {
                        QQ_BLOCKED_WINDOW_TOKENS.any { lowerCls.contains(it) }
                    }
                }
                else -> isBlockedEcommerceOrFeedWindow(lowerPkg, lowerCls)
            }
        }

        private fun isBlockedEcommerceOrFeedWindow(lowerPkg: String, lowerCls: String): Boolean {
            val rule = ECOMMERCE_WINDOW_BLOCK_RULES[lowerPkg] ?: return false
            if (ECOMMERCE_SAFE_WINDOW_TOKENS.any { lowerCls.contains(it) }) return false
            if (rule.extraSafeTokens.any { lowerCls.contains(it) }) return false
            return rule.blockedTokens.any { lowerCls.contains(it) }
        }

        fun isWeChatStrictPayWindowClass(packageName: String, className: String): Boolean {
            if (!packageName.equals(PKG_WECHAT, ignoreCase = true)) return false
            val lowerCls = className.trim().lowercase(Locale.ROOT)
            if (lowerCls.isEmpty()) return false
            return WECHAT_STRICT_PAY_WINDOW_CLASSES.any { lowerCls.contains(it) }
        }

        private val WECHAT_STRICT_PAY_WINDOW_CLASSES = listOf(
            "walletorderinfonewui",
            "walletorderinfo",
            "walletpaidsuccessui",
            "mallorderdetailinfoui",
            "mallorder",
            "uipagefragmentactivity",
            "remittancedetailui",
            "remittanceresui",
            "remittancebusi",
            "remittanceresult",
            "remittanceui",
            "walletrefundsuccessui",
            "kinda",
            "tenpay",
            "wallet",
            "collect"
        )

        private val WECHAT_SAFE_WINDOW_CLASSES = listOf(
            "mmwebviewui",
            "walletorderinfonewui",
            "walletorderinfo",
            "walletpaidsuccessui",
            "mallorderdetailinfoui",
            "mallorder",
            "uipagefragmentactivity",
            "remittancedetailui",
            "remittanceresui",
            "remittancebusi",
            "remittanceresult",
            "remittanceui",
            "walletrefundsuccessui",
            "wxliteapp",
            "liteapp",
            "appbrand",
            "flutter",
            "kinda",
            "tenpay",
            "wallet",
            "luckymoney",
            "collect"
        )

        private val WECHAT_TRANSFER_DETAIL_CLASSES = listOf(
            "remittancedetailui",
            "remittanceresui"
        )

        private val WECHAT_RED_PACKET_DETAIL_CLASSES = listOf(
            "luckymoneydetailui",
            "luckymoneynewdetailui",
            "luckymoneybeforedetailui",
            "luckymoneybusidetailui"
        )

        private val WECHAT_RED_PACKET_UNOPENED_CLASSES = listOf(
            "luckymoneynothookreceiveui",
            "luckymoneynewreceiveui",
            "luckymoneyreceiveui",
            "luckymoneyprepareui",
            "luckymoneynewyearreceiveui",
            "luckymoneynewyearsendui",
            "luckymoneypickui",
            "luckymoneysendui",
            "luckymoneymyrecordui"
        )

        private val WECHAT_RED_PACKET_DEPOSIT_CUES = listOf(
            "已存入零钱",
            "存入零钱",
            "已存至零钱",
            "已入账零钱"
        )

        private val WECHAT_TRANSFER_STATUS_CUES = listOf(
            "对方已收款", "对方已收钱", "朋友已确认收钱", "朋友已确认收款",
            "待确认收款", "待确认收钱", "待对方确认收款", "待对方确认收钱",
            "等待对方收款", "等待对方收钱", "等待对方确认收款", "等待对方确认收钱",
            "收款方已收款", "收款方已收钱", "待收款方收款", "待收款方确认收款",
            "你已收款", "你已收钱", "您已收款", "您已收钱", "已存入零钱",
            "待你收款", "待你确认收款", "待你收钱", "待你确认收钱",
            "待您收款", "待您确认收款", "确认收款", "确认收钱",
            "重发转账消息", "立即退还", "已退还", "已过期", "收款后存入零钱"
        )

        private val WECHAT_TRANSFER_SELF_SUBJECTS = setOf("你", "您", "我", "本人")

        private val WECHAT_THIRD_PARTY_INITIATED_TRANSFER_REGEX = Regex(
            "^(.{1,30}?)向(.{1,30}?)发起的?转账(?:[¥￥$\\s0-9.,元]*)$"
        )

        private val WECHAT_THIRD_PARTY_TRANSFER_STATUS_CUES = listOf(
            "收款方已收款", "收款方已收钱", "收款方待收款", "待收款方收款",
            "待收款方确认收款", "收款方未收款", "收款方已退还", "收款方已拒收",
            "退还给发起方", "退还给转账方", "仅收款人", "仅限收款人",
            "你不是收款人", "非本人无法领取"
        )

        private val WECHAT_TRANSFER_SELF_OUTGOING_ANCHORS = listOf(
            "账单详情", "查看账单详情", "重发转账消息", "退还给你", "退还给您",
            "申请转账电子凭证", "定位到聊天位置", "账单服务", "本服务由财付通提供",
            "交易单号", "转账单号", "付款方式", "支付方式", "支付成功"
        )

        private val WECHAT_TRANSFER_EXPIRED_OR_RETURNED_MARKERS = listOf(
            "已退还", "已过期", "已过期退还", "转账已退还"
        )

        private val WECHAT_RED_PACKET_SELF_SENT_CUES = listOf(
            "我的红包", "我发出的红包", "未领取的红包，将于24小时后", "未领取的红包,将于24小时后",
            "未领取的红包", "等待对方领取", "对方已领取", "发出时间", "发红包时间"
        )

        private val WECHAT_RED_PACKET_EXPIRED_OR_MISSED_MARKERS = listOf(
            "手慢了，红包派完了", "手慢了,红包派完了", "手慢了", "红包派完了",
            "该红包已超过24小时", "红包已超过24小时", "红包已失效"
        )

        private val RED_PACKET_PROGRESS_REGEX = Regex("(?:已?领取\\s*\\d+\\s*/\\s*\\d+\\s*个|\\b\\d+\\s*/\\s*\\d+\\s*个)")
        private val RED_PACKET_PROGRESS_COUNT_REGEX = Regex("(?:已?领取\\s*)?\\d+\\s*/\\s*(\\d+)\\s*个")
        private val RED_PACKET_COUNT_TOTAL_REGEX = Regex(
            "\\d+\\s*个红包(?:[,，\\s]*(?:已(?:领完|抢光|被领完|被抢光)|被(?:领完|抢光)))?[,，\\s]*共"
        )
        private val RED_PACKET_GROUP_SUMMARY_REGEX = Regex(
            "\\d+\\s*个红包(?:[,，\\s]*(?:共|\\d+\\s*(?:秒|分钟?|小时).*被(?:抢光|领完)|已(?:领完|抢光|领取)|被(?:抢光|领完)))"
        )
        private val RED_PACKET_TOTAL_COUNT_REGEX = Regex("(\\d+)\\s*个红包")
        private val RED_PACKET_TOTAL_AMOUNT_REGEX = Regex(
            "共\\s*(?:[¥￥]\\s*)?(?:[0-9]+(?:,[0-9]{3})*(?:\\.[0-9]{1,2})?\\s*/\\s*(?:[¥￥]\\s*)?)?([0-9]+(?:,[0-9]{3})*(?:\\.[0-9]{1,2})?)\\s*元?"
        )
        private val RED_PACKET_DETAIL_EXCLUSIVE_CUES = listOf(
            "手气最佳",
            "查看我的红包记录",
            "红包记录"
        )
        private val ALIPAY_RED_PACKET_DEPOSIT_CUES = listOf(
            "领取成功，已存入余额",
            "领取成功,已存入余额",
            "已存入余额",
            "已存入支付宝余额",
            "已存入余额宝",
            "已转入余额",
            "已转入支付宝余额",
            "已转入余额宝",
            "已入账余额",
            "已入账支付宝余额",
            "已入账余额宝"
        )

        private val ALIPAY_RED_PACKET_DEPOSIT_EXCLUSIONS = listOf(
            "未领",
            "未被领",
            "自动到账",
            "收款后",
            "退回",
            "退款",
            "将于",
            "若24小时",
            "24小时内"
        )

        private val ALIPAY_FORMAL_BILL_ANCHORS = listOf(
            "交易单号",
            "商户单号",
            "商家订单号",
            "订单号",
            "账单详情",
            "交易详情",
            "账单分类",
            "账单管理",
            "服务详情",
            "创建时间",
            "付款方式",
            "收款方式",
            "商品说明",
            "红包说明"
        )

        private val ALIPAY_RED_PACKET_UNOPENED_MARKERS = listOf(
            "拆红包",
            "开红包",
            "输入口令",
            "请输入口令",
            "输入红包口令",
            "复制口令",
            "立即领取红包",
            "马上抢"
        )

        private val ALIPAY_RED_PACKET_SEND_PREP_STRONG_MARKERS = listOf(
            "塞钱进红包",
            "塞入红包",
            "填写口令",
            "设置口令"
        )

        private val ALIPAY_RED_PACKET_SEND_PREP_SOFT_MARKERS = listOf(
            "总金额",
            "单个金额",
            "红包总金额"
        )

        private val ALIPAY_RED_PACKET_MARKETING_MARKERS = listOf(
            "天天领红包",
            "天天抢红包",
            "扫码领红包",
            "到店付款红包",
            "实体店红包",
            "线下消费红包",
            "通用消费红包",
            "余额宝消费红包",
            "消费红包",
            "红包码",
            "赚赏金",
            "邀好友领红包",
            "分享赚红包",
            "领红包抵现",
            "付款时抵扣",
            "到店付款可用",
            "消费抵扣",
            "满减红包",
            "扫一扫使用",
            "去使用红包",
            "有效期至"
        )

        private val ALIPAY_RED_PACKET_DETAIL_EXCLUSIVE_CUES = listOf(
            "查看红包记录",
            "查看我的红包记录",
            "红包记录",
            "手气最佳",
            "红包答谢",
            "未领取的红包",
            "查看领取详情"
        )

        private val ALIPAY_RED_PACKET_SELF_SENT_CUES = listOf(
            "我发出的红包",
            "我发的红包",
            "我发的口令红包",
            "我发出的口令红包",
            "未领取的红包，将于24小时后",
            "未领取的红包,将于24小时后",
            "未领取的红包将于24小时后",
            "未领取的红包",
            "等待对方领取",
            "对方已领取",
            "发出时间",
            "发红包时间"
        )

        private val ALIPAY_RED_PACKET_EXPIRED_OR_MISSED_MARKERS = listOf(
            "手慢了，红包派完了",
            "手慢了,红包派完了",
            "手慢了，红包已领完",
            "手慢了,红包已领完",
            "手慢了",
            "红包派完了",
            "该红包已超过24小时",
            "红包已超过24小时",
            "红包已过期",
            "已过期",
            "红包已失效",
            "已失效",
            "已退回"
        )

        private val ALIPAY_RED_PACKET_EXHAUSTED_MARKERS = listOf(
            "红包已领完",
            "红包已被领完",
            "已领完",
            "已被领完",
            "已被抢光",
            "已抢光"
        )

        private val QQ_RED_PACKET_DEPOSIT_CUES = listOf(
            "收到的红包已存入余额",
            "收到的红包已存入qq钱包",
            "已存入qq钱包余额",
            "已存入qq钱包",
            "已存入余额",
            "存入余额",
            "已入账余额",
            "已存入零钱"
        )

        private val QQ_RED_PACKET_DEPOSIT_EXCLUSIONS = listOf(
            "未领",
            "未被领",
            "自动到账",
            "收款后",
            "退回",
            "退款",
            "24小时",
            "将于"
        )

        private val QQ_FORMAL_BILL_ANCHORS = listOf(
            "交易单号",
            "交易订单号",
            "商户单号",
            "商家订单号",
            "订单号",
            "账单详情",
            "交易详情",
            "支付方式",
            "付款方式",
            "收款方式",
            "创建时间",
            "支付时间",
            "付款时间",
            "交易时间"
        )

        private val QQ_RED_PACKET_UNOPENED_MARKERS = listOf(
            "拆红包",
            "开红包",
            "输入口令",
            "请输入口令",
            "念口令",
            "按住说口令",
            "说口令领红包",
            "长按说口令",
            "输入红包口令",
            "立即领取红包",
            "马上抢"
        )

        private val QQ_RED_PACKET_SEND_PREP_STRONG_MARKERS = listOf(
            "塞钱进红包",
            "塞进红包",
            "塞入红包",
            "填写口令",
            "设置口令"
        )

        private val QQ_RED_PACKET_SEND_PREP_SOFT_MARKERS = listOf(
            "发红包",
            "发口令红包",
            "发拼手气红包",
            "发专属红包",
            "总金额",
            "单个金额",
            "红包总金额"
        )

        private val QQ_RED_PACKET_DETAIL_EXCLUSIVE_CUES = listOf(
            "查看红包记录",
            "查看我的红包记录",
            "红包记录",
            "手气最佳",
            "未领取的红包",
            "查看领取详情"
        )

        private val QQ_RED_PACKET_SELF_SENT_CUES = listOf(
            "我发出的红包",
            "我发送的红包",
            "我发的红包",
            "我发的口令红包",
            "我发送的口令红包",
            "我发出的口令红包",
            "未领取的红包，将于24小时后",
            "未领取的红包,将于24小时后",
            "未领取的红包将于24小时后",
            "未领取的红包",
            "等待对方领取",
            "对方已领取",
            "发出时间",
            "发红包时间"
        )

        private val QQ_RED_PACKET_EXPIRED_OR_MISSED_MARKERS = listOf(
            "手慢了，红包派完了",
            "手慢了,红包派完了",
            "手慢了，红包已领完",
            "手慢了,红包已领完",
            "手慢了",
            "红包派完了",
            "该红包已超过24小时",
            "红包已超过24小时",
            "红包已过期",
            "已过期",
            "红包已失效",
            "已失效",
            "已退回"
        )

        private val QQ_RED_PACKET_EXHAUSTED_MARKERS = listOf(
            "红包已被领完",
            "红包已领完",
            "已被领完",
            "已领完",
            "已被抢光",
            "已抢光"
        )

        private val QQ_WALLET_ACCOUNT_NAME_KEYWORDS = listOf(
            "qq钱包",
            "qq余额",
            "qq零钱",
            "财付通"
        )

        private val RED_PACKET_OWNER_TITLE_REGEX = Regex(
            "^(.{1,24}?)(?:发出的|发送的|发的|的)(?:微信|支付宝|qq)?(?:拼手气|普通|专属|拜年|群|口令|语音|画图|接龙|一笔画|k歌|现金)?红包(?:[,，\\s]*(?:拼手气红包|口令红包|专属红包|语音红包|画图红包|接龙红包|一笔画红包|k歌红包|现金红包|拼手气|口令|专属|语音|画图|接龙|一笔画|k歌|拼|专))?$",
            RegexOption.IGNORE_CASE
        )
        private val RED_PACKET_FROM_SENDER_REGEX = Regex(
            "^来自(.{1,24}?)的(?:微信|支付宝|qq)?(?:拼手气|普通|专属|拜年|群|口令|语音|画图|接龙|一笔画|k歌|现金)?红包$",
            RegexOption.IGNORE_CASE
        )
        private val RED_PACKET_SPLIT_SUFFIX_REGEX = Regex(
            "^(?:发出的|发送的|发的|的)(?:微信|支付宝|qq)?(?:拼手气|普通|专属|拜年|群|口令|语音|画图|接龙|一笔画|k歌|现金)?红包(?:[,，\\s]*(?:拼手气红包|口令红包|专属红包|语音红包|画图红包|接龙红包|一笔画红包|k歌红包|现金红包|拼手气|口令|专属|语音|画图|接龙|一笔画|k歌|拼|专))?$",
            RegexOption.IGNORE_CASE
        )
        private val SPLIT_RED_PACKET_NODE_REGEX = Regex("^[¥￥0-9.,元]+$")
        private val SPLIT_ALREADY_DECIMAL_REGEX = Regex("\\d+\\.\\d+")
        private val INVALID_RED_PACKET_SENDER_NAMES = setOf(
            "我", "本人", "未领取", "已领取", "收到", "发", "发出", "我发出", "发送",
            "微信", "支付宝", "qq", "qq红包", "拼手气", "普通", "专属", "拜年", "群",
            "口令", "语音", "画图", "接龙", "一笔画", "k歌", "现金", "答谢", "消费",
            "头像", "的头像"
        )
        private val TIME_ONLY_CAPTURE_REGEX = Regex("^(?:(昨天|今天)\\s*)?(\\d{1,2}):(\\d{2})(?::(\\d{2}))?$")
        private val TIME_ONLY_INLINE_REGEX = Regex("(?:^|\\s)(?:(昨天|今天)\\s*)?(\\d{1,2}):(\\d{2})(?::(\\d{2}))?(?=$|\\s)")

        private val WECHAT_BLOCKED_WINDOW_TOKENS = listOf(
            "launcherui",
            "chattingui",
            "bizchatconversationui",
            "biztimelineui",
            "brandservicetimelineui",
            "conversation"
        )

        private val ALIPAY_BLOCKED_WINDOW_TOKENS = listOf(
            "chatmessageactivity",
            "socialchatactivity",
            "alipaylogin",
            "tablauncher"
        )

        private val QQ_SAFE_WINDOW_TOKENS = listOf(
            "qwallet",
            "tenpay",
            "redpacket",
            "luckymoney",
            "qhb",
            "hbdetail",
            "qpay",
            "qqpay",
            "paybridge",
            "wallet",
            "qpublicfragment",
            "qpublictransfragment",
            "qqbrowser"
        )

        private val QQ_BLOCKED_WINDOW_TOKENS = listOf(
            "splashactivity",
            "chatactivity",
            "aioactivity",
            "multiforward",
            "qzone",
            "guild",
            "kandian",
            "shortvideo",
            "friendprofile",
            "troopinfo",
            "contact",
            "setting",
            "camera",
            "photo",
            "album",
            "scanner",
            "search",
            "emotion",
            "sticker",
            "feed"
        )

        private data class EcommerceWindowBlockRule(
            val blockedTokens: List<String>,
            val extraSafeTokens: List<String> = emptyList()
        )

        private val ECOMMERCE_SAFE_WINDOW_TOKENS = listOf(
            "pay",
            "cashier",
            "cjpay",
            "msp",
            "order",
            "checkout",
            "settlement",
            "buynow",
            "trade",
            "bill",
            "wallet",
            "refund",
            "confirm",
            "submit",
            "tms",
            "themis",
            "webview",
            "bullet",
            "spark",
            "crossplatform",
            "lynx",
            "purchase"
        )

        private val DOUYIN_BLOCKED_WINDOW_TOKENS = listOf(
            "mainactivity",
            "splashactivity",
            "liveplayactivity",
            "detailactivity",
            "userprofileactivity",
            "searchresultactivity",
            "chatroomactivity",
            "imchat",
            "shootactivity",
            "recordactivity",
            "publishactivity",
            "videorecord",
            "commentactivity",
            "followfeed",
            "nearbyactivity",
            "friendactivity",
            "awemefeed",
            "discoveractivity"
        )

        private val TAOBAO_BLOCKED_WINDOW_TOKENS = listOf(
            "taolive",
            "livevideo",
            "shortvideo",
            "guangguang",
            "searchdoor",
            "searchresult",
            "mainsearch",
            "wangxin",
            "msgcenter",
            "messageactivity",
            "cartactivity",
            "productdetailactivity"
        )

        private val PDD_BLOCKED_WINDOW_TOKENS = listOf(
            "homeactivity",
            "splashactivity",
            "moore",
            "liveactivity",
            "videoactivity",
            "chatactivity",
            "searchactivity"
        )

        private val JD_BLOCKED_WINDOW_TOKENS = listOf(
            "mainframeactivity",
            "splashactivity",
            "searchactivity",
            "productdetail",
            "liveactivity",
            "videoactivity",
            "imactivity",
            "chatactivity",
            "cartactivity"
        )

        private val DELIVERY_BLOCKED_WINDOW_TOKENS = listOf(
            "mainactivity",
            "splashactivity",
            "searchactivity",
            "imchat",
            "chatactivity",
            "liveactivity",
            "videoactivity",
            "discoveractivity"
        )

        private val COMMON_NEW_ECOMMERCE_BLOCKED_WINDOW_TOKENS = listOf(
            "mainactivity",
            "homeactivity",
            "splashactivity",
            "maintab",
            "indexactivity",
            "searchactivity",
            "searchresult",
            "searchdoor",
            "productdetail",
            "goodsdetail",
            "detailactivity",
            "spudetail",
            "itemdetail",
            "notedetail",
            "cartactivity",
            "shoppingcart",
            "shoppingbag",
            "basketactivity",
            "liveactivity",
            "liveroom",
            "videoactivity",
            "videofeed",
            "shortvideo",
            "chatactivity",
            "chatroom",
            "imchat",
            "imactivity",
            "messageactivity",
            "msgcenter",
            "userprofile",
            "profileactivity",
            "discoveractivity",
            "feedactivity",
            "community",
            "publishactivity",
            "cameraactivity",
            "galleryactivity"
        )

        private val XHS_BLOCKED_WINDOW_TOKENS = COMMON_NEW_ECOMMERCE_BLOCKED_WINDOW_TOKENS + listOf(
            "redshop",
            "mallhome",
            "notecomment",
            "matrixvideo"
        )

        private val DEWU_BLOCKED_WINDOW_TOKENS = COMMON_NEW_ECOMMERCE_BLOCKED_WINDOW_TOKENS + listOf(
            "trenddetail",
            "postdetail",
            "identify",
            "appraisal"
        )

        private val VIPSHOP_BLOCKED_WINDOW_TOKENS = COMMON_NEW_ECOMMERCE_BLOCKED_WINDOW_TOKENS + listOf(
            "brandlist",
            "branddetail",
            "specialsale",
            "flashsale",
            "channelactivity"
        )

        private val HEMA_BLOCKED_WINDOW_TOKENS = COMMON_NEW_ECOMMERCE_BLOCKED_WINDOW_TOKENS + listOf(
            "categoryactivity",
            "channelactivity",
            "tabactivity"
        )

        private val SAMS_BLOCKED_WINDOW_TOKENS = COMMON_NEW_ECOMMERCE_BLOCKED_WINDOW_TOKENS + listOf(
            "skudetail",
            "categoryactivity",
            "channelactivity",
            "memberactivity",
            "membercode",
            "membercard",
            "clubactivity"
        )

        private val ECOMMERCE_WINDOW_BLOCK_RULES: Map<String, EcommerceWindowBlockRule> = mapOf(
            "com.ss.android.ugc.aweme" to EcommerceWindowBlockRule(
                blockedTokens = DOUYIN_BLOCKED_WINDOW_TOKENS,
                extraSafeTokens = listOf("mall", "ecommerce")
            ),
            "com.ss.android.ugc.aweme.lite" to EcommerceWindowBlockRule(
                blockedTokens = DOUYIN_BLOCKED_WINDOW_TOKENS,
                extraSafeTokens = listOf("mall", "ecommerce")
            ),
            PKG_TAOBAO to EcommerceWindowBlockRule(
                blockedTokens = TAOBAO_BLOCKED_WINDOW_TOKENS,
                extraSafeTokens = listOf("tbmainactivity")
            ),
            "com.tmall.wireless" to EcommerceWindowBlockRule(
                blockedTokens = TAOBAO_BLOCKED_WINDOW_TOKENS,
                extraSafeTokens = listOf("tbmainactivity")
            ),
            "com.taobao.idlefish" to EcommerceWindowBlockRule(
                blockedTokens = COMMON_NEW_ECOMMERCE_BLOCKED_WINDOW_TOKENS
            ),
            "com.xunmeng.pinduoduo" to EcommerceWindowBlockRule(
                blockedTokens = PDD_BLOCKED_WINDOW_TOKENS,
                extraSafeTokens = listOf("newpageactivity")
            ),
            "com.jingdong.app.mall" to EcommerceWindowBlockRule(
                blockedTokens = JD_BLOCKED_WINDOW_TOKENS
            ),
            "com.sankuai.meituan" to EcommerceWindowBlockRule(
                blockedTokens = DELIVERY_BLOCKED_WINDOW_TOKENS
            ),
            "com.sankuai.meituan.takeoutnew" to EcommerceWindowBlockRule(
                blockedTokens = DELIVERY_BLOCKED_WINDOW_TOKENS
            ),
            "com.dianping.v1" to EcommerceWindowBlockRule(
                blockedTokens = DELIVERY_BLOCKED_WINDOW_TOKENS
            ),
            "me.ele" to EcommerceWindowBlockRule(
                blockedTokens = DELIVERY_BLOCKED_WINDOW_TOKENS
            ),
            "com.xingin.xhs" to EcommerceWindowBlockRule(
                blockedTokens = XHS_BLOCKED_WINDOW_TOKENS
            ),
            "com.shizhuang.duapp" to EcommerceWindowBlockRule(
                blockedTokens = DEWU_BLOCKED_WINDOW_TOKENS
            ),
            "com.achievo.vipshop" to EcommerceWindowBlockRule(
                blockedTokens = VIPSHOP_BLOCKED_WINDOW_TOKENS
            ),
            "com.wudaokou.hippo" to EcommerceWindowBlockRule(
                blockedTokens = HEMA_BLOCKED_WINDOW_TOKENS
            ),
            "cn.samsclub.app" to EcommerceWindowBlockRule(
                blockedTokens = SAMS_BLOCKED_WINDOW_TOKENS
            )
        )

        private val WHITESPACE_RUN_REGEX = Regex("\\s+")

        private val SPLIT_CURRENCY_ONLY_REGEX = Regex(
            "^(?:US\\$|HK\\$|NT\\$|S\\$|A\\$|C\\$|JP¥|USD|EUR|GBP|HKD|JPY|SGD|AUD|CAD|CHF|TWD|KRW|CNY|RMB|\\$|€|£|¥|￥|₩)$",
            RegexOption.IGNORE_CASE
        )

        private val SPLIT_PREFIX_REGEX = Regex(
            "^(?:[+-]|[+-]?(?:US\\$|HK\\$|NT\\$|S\\$|A\\$|C\\$|JP¥|USD|EUR|GBP|HKD|JPY|SGD|AUD|CAD|CHF|TWD|KRW|CNY|RMB|\\$|€|£|¥|￥|₩))$",
            RegexOption.IGNORE_CASE
        )

        private val SPLIT_INT_PART_REGEX = Regex(
            "^(?:(?:[+-]?(?:US\\$|HK\\$|NT\\$|S\\$|A\\$|C\\$|JP¥|\\$|€|£|¥|￥|₩)?[+-]?)|(?:[+-]?(?:USD|EUR|GBP|HKD|JPY|SGD|AUD|CAD|CHF|TWD|KRW|CNY|RMB)\\s+))?[0-9]{1,9}(?:,[0-9]{3})*$",
            RegexOption.IGNORE_CASE
        )
        private val SPLIT_DOT_DEC_REGEX = Regex(
            "^\\.[0-9]{1,2}(?:元|USD|EUR|GBP|HKD|JPY|SGD|AUD|CAD|CHF|TWD|KRW|CNY|RMB)?$",
            RegexOption.IGNORE_CASE
        )
        private val SPLIT_INT_DOT_REGEX = Regex(
            "^(?:(?:[+-]?(?:US\\$|HK\\$|NT\\$|S\\$|A\\$|C\\$|JP¥|\\$|€|£|¥|￥|₩)?[+-]?)|(?:[+-]?(?:USD|EUR|GBP|HKD|JPY|SGD|AUD|CAD|CHF|TWD|KRW|CNY|RMB)\\s+))?[0-9]{1,9}(?:,[0-9]{3})*\\.$",
            RegexOption.IGNORE_CASE
        )
        private val SPLIT_DEC_DIGITS_REGEX = Regex(
            "^[0-9]{1,2}(?:元|USD|EUR|GBP|HKD|JPY|SGD|AUD|CAD|CHF|TWD|KRW|CNY|RMB)?$",
            RegexOption.IGNORE_CASE
        )

        private val SPLIT_NUMBER_REGEX = Regex("^[0-9]+(?:,[0-9]{3})*(?:\\.[0-9]{1,2})?$")
        private val SPLIT_SIGNED_NUMBER_REGEX = Regex("^[+-]?[0-9]+(?:,[0-9]{3})*(?:\\.[0-9]{1,2})?$")
        private val SPLIT_SUFFIX_CURRENCY_REGEX = Regex(
            "^(?:USD|EUR|GBP|HKD|JPY|SGD|AUD|CAD|CHF|TWD|KRW|CNY|RMB|元|美元|美金|欧元|英镑|港币|港元|日元|新元|新加坡元|澳元|加元|瑞郎|新台币|韩元)$",
            RegexOption.IGNORE_CASE
        )

        private val FIELD_KEY_MAP: Map<String, FieldKey> = mapOf(
            "当前状态" to FieldKey.STATUS,
            "交易状态" to FieldKey.STATUS,
            "订单状态" to FieldKey.STATUS,
            "状态" to FieldKey.STATUS,
            "status" to FieldKey.STATUS,

            "支付时间" to FieldKey.TIME,
            "付款时间" to FieldKey.TIME,
            "交易时间" to FieldKey.TIME,
            "创建时间" to FieldKey.TIME,
            "交易创建时间" to FieldKey.TIME,
            "收款时间" to FieldKey.TIME,
            "收钱时间" to FieldKey.TIME,
            "转账时间" to FieldKey.TIME,
            "领取时间" to FieldKey.TIME,
            "提现时间" to FieldKey.TIME,
            "申请时间" to FieldKey.TIME,
            "还款时间" to FieldKey.TIME,
            "充值时间" to FieldKey.TIME,
            "转入时间" to FieldKey.TIME,
            "转出时间" to FieldKey.TIME,
            "出账时间" to FieldKey.TIME,
            "入账时间" to FieldKey.TIME,
            "下单时间" to FieldKey.TIME,
            "成交时间" to FieldKey.TIME,
            "退款时间" to FieldKey.TIME,
            "退回时间" to FieldKey.TIME,
            "到账时间" to FieldKey.TIME,
            "完成时间" to FieldKey.TIME,
            "发出时间" to FieldKey.TIME,
            "发红包时间" to FieldKey.TIME,
            "收红包时间" to FieldKey.TIME,
            "扣款时间" to FieldKey.TIME,
            "结算时间" to FieldKey.TIME,
            "账单时间" to FieldKey.TIME,
            "transaction time" to FieldKey.TIME,
            "payment time" to FieldKey.TIME,
            "date" to FieldKey.TIME,

            "支付方式" to FieldKey.PAYMENT_METHOD,
            "付款方式" to FieldKey.PAYMENT_METHOD,
            "扣款方式" to FieldKey.PAYMENT_METHOD,
            "收款方式" to FieldKey.PAYMENT_METHOD,
            "付款账号" to FieldKey.PAYMENT_METHOD,
            "付款卡号" to FieldKey.PAYMENT_METHOD,
            "扣款银行卡" to FieldKey.PAYMENT_METHOD,
            "转出账户" to FieldKey.PAYMENT_METHOD,
            "扣款账户" to FieldKey.PAYMENT_METHOD,
            "资金来源" to FieldKey.PAYMENT_METHOD,
            "提现银行" to FieldKey.PAYMENT_METHOD,
            "提现到" to FieldKey.PAYMENT_METHOD,
            "到账银行卡" to FieldKey.PAYMENT_METHOD,
            "转入至" to FieldKey.PAYMENT_METHOD,
            "还款银行卡" to FieldKey.PAYMENT_METHOD,
            "收款账户" to FieldKey.PAYMENT_METHOD,
            "存入账户" to FieldKey.PAYMENT_METHOD,
            "退款去向" to FieldKey.PAYMENT_METHOD,
            "退回账户" to FieldKey.PAYMENT_METHOD,
            "退回方式" to FieldKey.PAYMENT_METHOD,
            "入账方式" to FieldKey.PAYMENT_METHOD,
            "入账账户" to FieldKey.PAYMENT_METHOD,
            "到账方式" to FieldKey.PAYMENT_METHOD,
            "到账账户" to FieldKey.PAYMENT_METHOD,
            "收款卡号" to FieldKey.PAYMENT_METHOD,
            "入账银行卡" to FieldKey.PAYMENT_METHOD,
            "收款银行卡" to FieldKey.PAYMENT_METHOD,
            "退回至" to FieldKey.PAYMENT_METHOD,
            "退款至" to FieldKey.PAYMENT_METHOD,
            "payment method" to FieldKey.PAYMENT_METHOD,
            "paid with" to FieldKey.PAYMENT_METHOD,

            "交易单号" to FieldKey.ORDER_NO,
            "交易订单号" to FieldKey.ORDER_NO,
            "银行流水号" to FieldKey.ORDER_NO,
            "流水号" to FieldKey.ORDER_NO,
            "转账单号" to FieldKey.ORDER_NO,
            "支付单号" to FieldKey.ORDER_NO,
            "订单号" to FieldKey.ORDER_NO,
            "订单编号" to FieldKey.ORDER_NO,
            "订单号码" to FieldKey.ORDER_NO,
            "商户单号" to FieldKey.ORDER_NO,
            "商户订单号" to FieldKey.ORDER_NO,
            "商家订单号" to FieldKey.ORDER_NO,
            "transaction id" to FieldKey.ORDER_NO,
            "transaction no" to FieldKey.ORDER_NO,
            "order id" to FieldKey.ORDER_NO,
            "order no" to FieldKey.ORDER_NO,
            "merchant order no" to FieldKey.ORDER_NO,

            "商户" to FieldKey.MERCHANT,
            "商户名" to FieldKey.MERCHANT,
            "商户名称" to FieldKey.MERCHANT,
            "商户简称" to FieldKey.MERCHANT,
            "商户全称" to FieldKey.MERCHANT,
            "收款商户全称" to FieldKey.MERCHANT,
            "商家" to FieldKey.MERCHANT,
            "商家名称" to FieldKey.MERCHANT,
            "店铺" to FieldKey.MERCHANT,
            "店铺名称" to FieldKey.MERCHANT,
            "门店" to FieldKey.MERCHANT,
            "门店名称" to FieldKey.MERCHANT,
            "收款商户" to FieldKey.MERCHANT,
            "交易对方" to FieldKey.MERCHANT,
            "转账对象" to FieldKey.MERCHANT,
            "merchant" to FieldKey.MERCHANT,
            "payee" to FieldKey.MERCHANT,
            "recipient" to FieldKey.MERCHANT,

            "收款方全称" to FieldKey.PAYEE,
            "收款方" to FieldKey.PAYEE,
            "收款人" to FieldKey.PAYEE,
            "对方账户" to FieldKey.PAYEE,
            "对方户名" to FieldKey.PAYEE,

            "付款方" to FieldKey.PAYER,
            "转出方" to FieldKey.PAYER,

            "商品" to FieldKey.GOODS,
            "商品说明" to FieldKey.GOODS,
            "商品名称" to FieldKey.GOODS,
            "商品详情" to FieldKey.GOODS,
            "付款说明" to FieldKey.GOODS,
            "转账说明" to FieldKey.GOODS,
            "交易说明" to FieldKey.GOODS,
            "备注" to FieldKey.GOODS,
            "备注…" to FieldKey.GOODS,
            "备注..." to FieldKey.GOODS,
            "备注信息" to FieldKey.GOODS,
            "红包说明" to FieldKey.GOODS,
            "付款方留言" to FieldKey.GOODS,
            "转账备注" to FieldKey.GOODS,
            "分账说明" to FieldKey.GOODS,
            "扣款说明" to FieldKey.GOODS,
            "收款理由" to FieldKey.GOODS,
            "description" to FieldKey.GOODS,
            "item" to FieldKey.GOODS,

            "收单机构" to FieldKey.META,
            "清算机构" to FieldKey.META,
            "账单服务" to FieldKey.META,
            "账单分类" to FieldKey.META,
            "交易分类" to FieldKey.META,
            "交易类型" to FieldKey.META,
            "收支类型" to FieldKey.META,
            "关联记录" to FieldKey.META,
            "账单管理" to FieldKey.META,
            "标签" to FieldKey.META,
            "对方微信号" to FieldKey.META,
            "对方账号" to FieldKey.META,
            "收款方备注" to FieldKey.META,
            "红包个数" to FieldKey.META,

            "实付金额" to FieldKey.ACTUAL_AMOUNT,
            "实付款" to FieldKey.ACTUAL_AMOUNT,
            "合计实付" to FieldKey.ACTUAL_AMOUNT,
            "商品实付" to FieldKey.ACTUAL_AMOUNT,
            "实付总额" to FieldKey.ACTUAL_AMOUNT,
            "实际付款" to FieldKey.ACTUAL_AMOUNT,
            "实付" to FieldKey.ACTUAL_AMOUNT,
            "共支付" to FieldKey.ACTUAL_AMOUNT,
            "已支付" to FieldKey.ACTUAL_AMOUNT,
            "已付" to FieldKey.ACTUAL_AMOUNT,
            "付款金额" to FieldKey.ACTUAL_AMOUNT,
            "支付金额" to FieldKey.ACTUAL_AMOUNT,
            "扣款金额" to FieldKey.ACTUAL_AMOUNT,
            "本次扣费" to FieldKey.ACTUAL_AMOUNT,
            "出站扣费" to FieldKey.ACTUAL_AMOUNT,
            "刷卡扣费" to FieldKey.ACTUAL_AMOUNT,
            "乘车扣费" to FieldKey.ACTUAL_AMOUNT,
            "折算人民币" to FieldKey.ACTUAL_AMOUNT,
            "折合人民币" to FieldKey.ACTUAL_AMOUNT,
            "人民币金额" to FieldKey.ACTUAL_AMOUNT,
            "入账金额" to FieldKey.ACTUAL_AMOUNT,
            "paid amount" to FieldKey.ACTUAL_AMOUNT,
            "charged amount" to FieldKey.ACTUAL_AMOUNT,

            "原始金额" to FieldKey.FOREIGN_AMOUNT,
            "外币金额" to FieldKey.FOREIGN_AMOUNT,
            "原币金额" to FieldKey.FOREIGN_AMOUNT,
            "消费外币" to FieldKey.FOREIGN_AMOUNT,
            "交易币种金额" to FieldKey.FOREIGN_AMOUNT,
            "original amount" to FieldKey.FOREIGN_AMOUNT,

            "金额" to FieldKey.AMOUNT,
            "交易金额" to FieldKey.AMOUNT,
            "消费金额" to FieldKey.AMOUNT,
            "转账金额" to FieldKey.AMOUNT,
            "收款金额" to FieldKey.AMOUNT,
            "退款金额" to FieldKey.AMOUNT,
            "退回金额" to FieldKey.AMOUNT,
            "账单金额" to FieldKey.AMOUNT,
            "amount" to FieldKey.AMOUNT,

            "订单金额" to FieldKey.ORDER_AMOUNT,
            "商品总价" to FieldKey.ORDER_AMOUNT,
            "商品金额" to FieldKey.ORDER_AMOUNT,
            "订单总额" to FieldKey.ORDER_AMOUNT,
            "商品总额" to FieldKey.ORDER_AMOUNT,
            "原价" to FieldKey.ORDER_AMOUNT,

            "当前余额" to FieldKey.IGNORED_AMOUNT,
            "账户余额" to FieldKey.IGNORED_AMOUNT,
            "可用余额" to FieldKey.IGNORED_AMOUNT,
            "卡内余额" to FieldKey.IGNORED_AMOUNT,
            "卡余额" to FieldKey.IGNORED_AMOUNT,
            "卡上余额" to FieldKey.IGNORED_AMOUNT,
            "剩余金额" to FieldKey.IGNORED_AMOUNT,
            "剩余余额" to FieldKey.IGNORED_AMOUNT,
            "余额" to FieldKey.IGNORED_AMOUNT,
            "汇率" to FieldKey.IGNORED_AMOUNT,
            "参考汇率" to FieldKey.IGNORED_AMOUNT,
            "优惠" to FieldKey.IGNORED_AMOUNT,
            "优惠信息" to FieldKey.IGNORED_AMOUNT,
            "优惠金额" to FieldKey.IGNORED_AMOUNT,
            "支付优惠" to FieldKey.IGNORED_AMOUNT,
            "优惠说明" to FieldKey.IGNORED_AMOUNT,
            "优惠明细" to FieldKey.IGNORED_AMOUNT,
            "商家优惠" to FieldKey.IGNORED_AMOUNT,
            "平台优惠" to FieldKey.IGNORED_AMOUNT,
            "店铺优惠" to FieldKey.IGNORED_AMOUNT,
            "店铺立减" to FieldKey.IGNORED_AMOUNT,
            "跨店满减" to FieldKey.IGNORED_AMOUNT,
            "百亿补贴" to FieldKey.IGNORED_AMOUNT,
            "碰一下立减" to FieldKey.IGNORED_AMOUNT,
            "官方立减" to FieldKey.IGNORED_AMOUNT,
            "立减" to FieldKey.IGNORED_AMOUNT,
            "立减金额" to FieldKey.IGNORED_AMOUNT,
            "立减金" to FieldKey.IGNORED_AMOUNT,
            "微信立减金" to FieldKey.IGNORED_AMOUNT,
            "消费券" to FieldKey.IGNORED_AMOUNT,
            "代金券" to FieldKey.IGNORED_AMOUNT,
            "优惠券" to FieldKey.IGNORED_AMOUNT,
            "商家券" to FieldKey.IGNORED_AMOUNT,
            "消费金" to FieldKey.IGNORED_AMOUNT,
            "花呗金" to FieldKey.IGNORED_AMOUNT,
            "体验金" to FieldKey.IGNORED_AMOUNT,
            "鼓励金" to FieldKey.IGNORED_AMOUNT,
            "淘金币" to FieldKey.IGNORED_AMOUNT,
            "淘金币抵扣" to FieldKey.IGNORED_AMOUNT,
            "京豆" to FieldKey.IGNORED_AMOUNT,
            "京豆抵扣" to FieldKey.IGNORED_AMOUNT,
            "美团红包" to FieldKey.IGNORED_AMOUNT,
            "美团津贴" to FieldKey.IGNORED_AMOUNT,
            "美团神券" to FieldKey.IGNORED_AMOUNT,
            "下单返现" to FieldKey.IGNORED_AMOUNT,
            "满减" to FieldKey.IGNORED_AMOUNT,
            "抵扣" to FieldKey.IGNORED_AMOUNT,
            "抵用" to FieldKey.IGNORED_AMOUNT,
            "红包" to FieldKey.IGNORED_AMOUNT,
            "红包抵扣" to FieldKey.IGNORED_AMOUNT,
            "折扣" to FieldKey.IGNORED_AMOUNT,
            "补贴" to FieldKey.IGNORED_AMOUNT,
            "减免" to FieldKey.IGNORED_AMOUNT,
            "已减" to FieldKey.IGNORED_AMOUNT,
            "共减" to FieldKey.IGNORED_AMOUNT,
            "直降" to FieldKey.IGNORED_AMOUNT,
            "免单" to FieldKey.IGNORED_AMOUNT,
            "返现" to FieldKey.IGNORED_AMOUNT,
            "省钱" to FieldKey.IGNORED_AMOUNT,
            "减减卡" to FieldKey.IGNORED_AMOUNT,
            "支付宝减减卡" to FieldKey.IGNORED_AMOUNT,
            "省钱卡" to FieldKey.IGNORED_AMOUNT,
            "福利金" to FieldKey.IGNORED_AMOUNT,
            "福利金抵扣" to FieldKey.IGNORED_AMOUNT,
            "福利金优惠" to FieldKey.IGNORED_AMOUNT,
            "权益金" to FieldKey.IGNORED_AMOUNT,
            "膨胀金" to FieldKey.IGNORED_AMOUNT,
            "神券" to FieldKey.IGNORED_AMOUNT,
            "立减卡" to FieldKey.IGNORED_AMOUNT,
            "抵扣金" to FieldKey.IGNORED_AMOUNT,
            "支付奖励" to FieldKey.IGNORED_AMOUNT,
            "笔笔攒" to FieldKey.IGNORED_AMOUNT,
            "运费" to FieldKey.IGNORED_AMOUNT,
            "配送费" to FieldKey.IGNORED_AMOUNT,
            "打包费" to FieldKey.IGNORED_AMOUNT,
            "餐盒费" to FieldKey.IGNORED_AMOUNT,
            "餐具费" to FieldKey.IGNORED_AMOUNT,
            "运费险" to FieldKey.IGNORED_AMOUNT,
            "积分" to FieldKey.IGNORED_AMOUNT,
            "集分宝" to FieldKey.IGNORED_AMOUNT,
            "手续费" to FieldKey.IGNORED_AMOUNT,
            "服务费" to FieldKey.IGNORED_AMOUNT
        )

        private val UNIT_SUFFIX_STRIP_REGEX = Regex(
            "(?:[(（]\\s*(?:元|人民币|外币|原币|原币种|cny|rmb|usd|eur|gbp|hkd|jpy)\\s*[)）])+$",
            RegexOption.IGNORE_CASE
        )

        private val LABEL_DISQUALIFIER_REGEX = Regex("[0-9¥￥$€£₩()（）]")
        private val LABEL_SENTENCE_PUNCT_REGEX = Regex("[:：，,。.!！?？;；、…\"'“”‘’「」『』]")
        private val NON_IGNORED_LABEL_PREFIXES = listOf("收到", "领取", "发", "抢", "向", "给", "在", "含")

        private val DECIMAL_OR_CURRENCY_SYMBOL_REGEX = Regex("(?:[¥￥$€£₩]|\\d+\\.\\d{1,2})")

        private val PRIMARY_ACTUAL_LABEL_HINTS = listOf(
            "实付金额", "实付款", "合计实付", "商品实付", "实付总额", "实际付款", "共支付",
            "付款金额", "支付金额", "扣款金额",
            "本次扣费", "出站扣费", "刷卡扣费", "乘车扣费", "折算人民币", "折合人民币", "人民币金额", "入账金额"
        )

        private val PRIMARY_FOREIGN_LABEL_HINTS = listOf(
            "原始金额", "外币金额", "原币金额", "消费外币", "交易币种金额"
        )

        private val PRIMARY_ORDER_LABEL_HINTS = listOf(
            "订单金额", "商品总价", "商品金额", "订单总额", "商品总额", "原价"
        )

        private val PRIMARY_AMOUNT_LABEL_HINTS = listOf(
            "消费金额", "交易金额", "账单金额", "退款金额", "退回金额", "收款金额", "转账金额"
        )

        private val VALID_ACCOUNT_METHOD_LABELS = setOf(
            "账户余额", "余额", "可用余额", "当前余额",
            "余额宝", "余利宝", "零钱", "零钱通", "支付宝余额", "余额支付", "微信零钱"
        )

        private val PLACEHOLDER_FIELD_VALUES = setOf(
            "添加", "去添加", "点击添加", "请选择", "开关", "未设置", "暂无", "去设置"
        )

        private val PLACEHOLDER_FIELD_PREFIXES = listOf(
            "此类交易实收金额",
            "实收金额请以资金实际到账",
            "开通记账本",
            "自动生成标签统计",
            "点击添加备注",
            "添加备注信息",
            "添加备注"
        )

        private val NON_IGNORED_LABEL_EXCLUSIONS = setOf(
            "微信红包", "qq红包", "企业微信红包",
            "收到红包", "领取红包", "收到口令红包", "红包已领取", "发红包", "抢红包",
            "余额宝", "余利宝", "零钱", "零钱通", "余额支付", "返现成功", "返现到账"
        )

        private val IGNORED_FIELD_LABEL_REGEX = Regex(
            "(?:优惠信息|优惠|立减|红包|折扣|抵扣金|抵扣|抵用|满减|代金券|优惠券|消费券|商家券|减减卡|省钱卡|立减卡|福利金|权益金|膨胀金|神券|支付奖励|消费金|花呗金|体验金|鼓励金|淘金币|京豆|百亿补贴|美团津贴|下单返现|配送费|打包费|餐盒费|餐具费|运费|补贴|减免|已减|共减|直降|免单|返现|省钱|共省|已省|立省|省了|节省|碰一下|笔笔攒|运费险|组合支付|积分|集分宝|余额|汇率|手续费|服务费|\\bdiscounts?\\b|\\bcoupons?\\b|\\bvouchers?\\b|\\bcashback\\b|\\bbalances?\\b|\\bfees?\\b)",
            RegexOption.IGNORE_CASE
        )

        private val STRICT_DISCOUNT_TITLE_REGEX = Regex(
            "(?:优惠|抵扣|立减|满减|减减卡|省钱卡|立减卡|福利金|权益金|膨胀金|神券|消费券|代金券|优惠券|商家券|补贴|减免|返现|积分|支付奖励|配送费|打包费|餐盒费|餐具费|运费|京豆)"
        )

        private val SPACE_SEPARATED_PREFIXES: List<Pair<String, FieldKey>> = listOf(
            "消费金额" to FieldKey.AMOUNT,
            "交易金额" to FieldKey.AMOUNT,
            "转账金额" to FieldKey.AMOUNT,
            "收款金额" to FieldKey.AMOUNT,
            "退款金额" to FieldKey.AMOUNT,
            "外币金额" to FieldKey.FOREIGN_AMOUNT,
            "原币金额" to FieldKey.FOREIGN_AMOUNT,
            "原始金额" to FieldKey.FOREIGN_AMOUNT,
            "合计实付" to FieldKey.ACTUAL_AMOUNT,
            "商品实付" to FieldKey.ACTUAL_AMOUNT,
            "实付总额" to FieldKey.ACTUAL_AMOUNT,
            "实付金额" to FieldKey.ACTUAL_AMOUNT,
            "实付款" to FieldKey.ACTUAL_AMOUNT,
            "实际付款" to FieldKey.ACTUAL_AMOUNT,
            "付款金额" to FieldKey.ACTUAL_AMOUNT,
            "支付金额" to FieldKey.ACTUAL_AMOUNT,
            "本次扣费" to FieldKey.ACTUAL_AMOUNT,
            "出站扣费" to FieldKey.ACTUAL_AMOUNT,
            "刷卡扣费" to FieldKey.ACTUAL_AMOUNT,
            "乘车扣费" to FieldKey.ACTUAL_AMOUNT,
            "折算人民币" to FieldKey.ACTUAL_AMOUNT,
            "折合人民币" to FieldKey.ACTUAL_AMOUNT,
            "共支付" to FieldKey.ACTUAL_AMOUNT,
            "已支付" to FieldKey.ACTUAL_AMOUNT,
            "已付" to FieldKey.ACTUAL_AMOUNT,
            "实付" to FieldKey.ACTUAL_AMOUNT,
            "商品总价" to FieldKey.ORDER_AMOUNT,
            "商品金额" to FieldKey.ORDER_AMOUNT,
            "订单总额" to FieldKey.ORDER_AMOUNT,
            "商品总额" to FieldKey.ORDER_AMOUNT,
            "订单金额" to FieldKey.ORDER_AMOUNT,
            "卡内余额" to FieldKey.IGNORED_AMOUNT,
            "卡上余额" to FieldKey.IGNORED_AMOUNT,
            "卡余额" to FieldKey.IGNORED_AMOUNT,
            "剩余金额" to FieldKey.IGNORED_AMOUNT,
            "剩余余额" to FieldKey.IGNORED_AMOUNT,
            "当前余额" to FieldKey.IGNORED_AMOUNT,
            "可用余额" to FieldKey.IGNORED_AMOUNT,
            "账户余额" to FieldKey.IGNORED_AMOUNT,
            "支付优惠" to FieldKey.IGNORED_AMOUNT,
            "优惠信息" to FieldKey.IGNORED_AMOUNT,
            "优惠说明" to FieldKey.IGNORED_AMOUNT,
            "优惠明细" to FieldKey.IGNORED_AMOUNT,
            "优惠金额" to FieldKey.IGNORED_AMOUNT,
            "商家优惠" to FieldKey.IGNORED_AMOUNT,
            "平台优惠" to FieldKey.IGNORED_AMOUNT,
            "店铺优惠" to FieldKey.IGNORED_AMOUNT,
            "店铺立减" to FieldKey.IGNORED_AMOUNT,
            "跨店满减" to FieldKey.IGNORED_AMOUNT,
            "百亿补贴" to FieldKey.IGNORED_AMOUNT,
            "碰一下立减" to FieldKey.IGNORED_AMOUNT,
            "官方立减" to FieldKey.IGNORED_AMOUNT,
            "微信立减金" to FieldKey.IGNORED_AMOUNT,
            "立减金" to FieldKey.IGNORED_AMOUNT,
            "支付宝红包" to FieldKey.IGNORED_AMOUNT,
            "美团红包" to FieldKey.IGNORED_AMOUNT,
            "美团津贴" to FieldKey.IGNORED_AMOUNT,
            "美团神券" to FieldKey.IGNORED_AMOUNT,
            "神券" to FieldKey.IGNORED_AMOUNT,
            "红包抵扣" to FieldKey.IGNORED_AMOUNT,
            "消费券" to FieldKey.IGNORED_AMOUNT,
            "代金券" to FieldKey.IGNORED_AMOUNT,
            "优惠券" to FieldKey.IGNORED_AMOUNT,
            "商家券" to FieldKey.IGNORED_AMOUNT,
            "消费金" to FieldKey.IGNORED_AMOUNT,
            "花呗金" to FieldKey.IGNORED_AMOUNT,
            "体验金" to FieldKey.IGNORED_AMOUNT,
            "鼓励金" to FieldKey.IGNORED_AMOUNT,
            "淘金币抵扣" to FieldKey.IGNORED_AMOUNT,
            "淘金币" to FieldKey.IGNORED_AMOUNT,
            "京豆抵扣" to FieldKey.IGNORED_AMOUNT,
            "京豆" to FieldKey.IGNORED_AMOUNT,
            "下单返现" to FieldKey.IGNORED_AMOUNT,
            "笔笔攒" to FieldKey.IGNORED_AMOUNT,
            "运费险" to FieldKey.IGNORED_AMOUNT,
            "配送费" to FieldKey.IGNORED_AMOUNT,
            "打包费" to FieldKey.IGNORED_AMOUNT,
            "餐盒费" to FieldKey.IGNORED_AMOUNT,
            "餐具费" to FieldKey.IGNORED_AMOUNT,
            "运费" to FieldKey.IGNORED_AMOUNT,
            "组合支付" to FieldKey.IGNORED_AMOUNT,
            "支付方式" to FieldKey.PAYMENT_METHOD,
            "付款方式" to FieldKey.PAYMENT_METHOD,
            "收款方式" to FieldKey.PAYMENT_METHOD,
            "扣款方式" to FieldKey.PAYMENT_METHOD,
            "存入账户" to FieldKey.PAYMENT_METHOD,
            "入账方式" to FieldKey.PAYMENT_METHOD,
            "入账账户" to FieldKey.PAYMENT_METHOD,
            "到账方式" to FieldKey.PAYMENT_METHOD,
            "到账账户" to FieldKey.PAYMENT_METHOD,
            "收款账户" to FieldKey.PAYMENT_METHOD,
            "收款卡号" to FieldKey.PAYMENT_METHOD,
            "入账银行卡" to FieldKey.PAYMENT_METHOD,
            "收款银行卡" to FieldKey.PAYMENT_METHOD,
            "退款去向" to FieldKey.PAYMENT_METHOD,
            "退回账户" to FieldKey.PAYMENT_METHOD,
            "退回方式" to FieldKey.PAYMENT_METHOD,
            "退回至" to FieldKey.PAYMENT_METHOD,
            "退款至" to FieldKey.PAYMENT_METHOD,
            "提现银行" to FieldKey.PAYMENT_METHOD,
            "当前状态" to FieldKey.STATUS,
            "交易状态" to FieldKey.STATUS,
            "收款方全称" to FieldKey.PAYEE,
            "收款方" to FieldKey.PAYEE,
            "付款方" to FieldKey.PAYER,
            "商户全称" to FieldKey.MERCHANT,
            "商户名称" to FieldKey.MERCHANT,
            "店铺名称" to FieldKey.MERCHANT,
            "商家名称" to FieldKey.MERCHANT,
            "门店名称" to FieldKey.MERCHANT,
            "交易单号" to FieldKey.ORDER_NO,
            "转账单号" to FieldKey.ORDER_NO,
            "商家订单号" to FieldKey.ORDER_NO,
            "商户订单号" to FieldKey.ORDER_NO,
            "订单编号" to FieldKey.ORDER_NO,
            "订单号码" to FieldKey.ORDER_NO,
            "订单号" to FieldKey.ORDER_NO,
            "商户单号" to FieldKey.ORDER_NO,
            "支付时间" to FieldKey.TIME,
            "付款时间" to FieldKey.TIME,
            "成交时间" to FieldKey.TIME,
            "下单时间" to FieldKey.TIME,
            "交易时间" to FieldKey.TIME,
            "创建时间" to FieldKey.TIME,
            "收钱时间" to FieldKey.TIME,
            "转账时间" to FieldKey.TIME,
            "提现时间" to FieldKey.TIME,
            "到账时间" to FieldKey.TIME,
            "入账时间" to FieldKey.TIME,
            "退回时间" to FieldKey.TIME,
            "红包说明" to FieldKey.GOODS,
            "商品说明" to FieldKey.GOODS,
            "商品名称" to FieldKey.GOODS,
            "转账说明" to FieldKey.GOODS,
            "分账说明" to FieldKey.GOODS,
            "扣款说明" to FieldKey.GOODS,
            "收款理由" to FieldKey.GOODS,
            "商品" to FieldKey.GOODS,
            "账单分类" to FieldKey.META,
            "交易分类" to FieldKey.META,
            "交易类型" to FieldKey.META,
            "收支类型" to FieldKey.META,
            "收单机构" to FieldKey.META,
            "清算机构" to FieldKey.META
        )

        private val COMPACT_PREFIX_KEYS = setOf(
            FieldKey.ACTUAL_AMOUNT,
            FieldKey.AMOUNT,
            FieldKey.ORDER_AMOUNT,
            FieldKey.FOREIGN_AMOUNT,
            FieldKey.IGNORED_AMOUNT,
            FieldKey.ORDER_NO
        )

        private val COMPACT_AMOUNT_LEAD_CHARS = setOf('¥', '￥', '$', '€', '£', '₩', '+', '-')

        private val INLINE_ACTUAL_PAID_REGEX = Regex(
            "(?:合计实付|商品实付|实付总额|实付金额|实际付款|实付款|实付|共支付|已支付|已付)(?:金额)?(?:为|：|:|\\s)*([+-]?\\s*(?:US\\$|HK\\$|NT\\$|S\\$|A\\$|C\\$|JP¥|USD|EUR|GBP|HKD|JPY|SGD|CNY|RMB|[¥￥$€£₩])?\\s*[0-9]+(?:,[0-9]{3})*(?:\\.[0-9]{1,2})?(?!\\s*(?:件|笔|单|次|个|份|盒|杯|瓶|袋|包|人|天|小时|分钟|秒|年|月|日|号))\\s*(?:元|美元|USD|EUR|GBP|CNY|RMB)?)",
            RegexOption.IGNORE_CASE
        )

        private val CHANNEL_PREFIXED_ACTUAL_PAID_REGEX = Regex(
            "^(微信支付|支付宝支付|云闪付支付|京东支付|白条支付|在线支付|花呗支付|零钱支付|余额支付|银行卡支付|储蓄卡支付|信用卡支付)(?:[:：\\s]*)" +
                "((?:US\\$|HK\\$|NT\\$|S\\$|A\\$|C\\$|JP¥|USD|EUR|GBP|HKD|JPY|SGD|CNY|RMB|[¥￥$€£₩])\\s*[0-9]+(?:,[0-9]{3})*(?:\\.[0-9]{1,2})?|" +
                "[0-9]+(?:,[0-9]{3})*(?:\\.[0-9]{1,2})?\\s*(?:元|USD|EUR|GBP|CNY|RMB))$",
            RegexOption.IGNORE_CASE
        )

        private val CHANNEL_AMOUNT_LABEL_TO_PAYMENT_METHOD = mapOf(
            "微信支付" to "微信支付",
            "支付宝支付" to "支付宝",
            "云闪付支付" to "云闪付",
            "白条支付" to "京东白条",
            "花呗支付" to "花呗",
            "零钱支付" to "微信零钱",
            "银行卡支付" to "银行卡",
            "储蓄卡支付" to "储蓄卡",
            "信用卡支付" to "信用卡"
        )

        private val DETAIL_SIGNAL_KEYS = setOf(
            FieldKey.STATUS,
            FieldKey.TIME,
            FieldKey.PAYMENT_METHOD,
            FieldKey.ORDER_NO,
            FieldKey.GOODS,
            FieldKey.MERCHANT,
            FieldKey.PAYEE,
            FieldKey.ACTUAL_AMOUNT,
            FieldKey.FOREIGN_AMOUNT,
            FieldKey.META
        )

        private val EXTRACTED_AMOUNT_KEYS = setOf(
            FieldKey.ACTUAL_AMOUNT,
            FieldKey.FOREIGN_AMOUNT,
            FieldKey.AMOUNT,
            FieldKey.ORDER_AMOUNT
        )

        private val SKIP_AMOUNT_SCAN_KEYS = setOf(
            FieldKey.ORDER_NO,
            FieldKey.TIME,
            FieldKey.PAYMENT_METHOD,
            FieldKey.STATUS,
            FieldKey.IGNORED_AMOUNT,
            FieldKey.MERCHANT,
            FieldKey.PAYEE,
            FieldKey.PAYER,
            FieldKey.META
        )

        private val ACTION_ONLY_WORDS = setOf(
            "复制", "copy", "查看", "更多", "完成", "done", "返回", "关闭",
            "联系商家", "联系商户", "aa收款", "查看往来记录", "查看往来转账", "查看关联记录", "往来流水证明",
            "申请电子回单", "申请转账电子凭证", "对订单有疑问",
            "账单管理", "我的消费图鉴", "为您推荐", "服务详情", "进入小程序", "转账红包",
            "回首页", "返回首页", "回到首页", "去首页", "首页", "返回上一页", "返回应用", "返回app",
            "返回微信", "返回支付宝", "返回淘宝", "回到商家", "继续逛逛", "我知道了", "知道了", "好的", "跳过",
            "下一步", "立即体验", "去看看", "查看订单", "查看进度", "查看账单详情", "支付完成", "付款完成",
            "点击去查看订单详情", "点击查看订单详情", "去查看订单详情", "查看订单详情", "去查看订单",
            "返回闪购", "回到闪购", "继续点餐", "再逛一逛", "去逛逛",
            "已完成", "关闭页面", "收起", "展开", "分享给好友", "保存图片", "再来一单",
            "去评价", "立即评价", "开发中", "加载中", "加载中..."
        )

        private val STATUS_ANCHOR_PHRASES = listOf(
            "交易成功", "支付成功", "付款成功", "消费成功", "转账成功",
            "已收款", "收款成功", "对方已收钱", "对方已收款",
            "退款成功", "已全额退款", "已退款", "退款到账", "已退回",
            "已完成", "已支付", "已存入零钱"
        )

        private val CHAT_STRONG_MARKERS = listOf(
            "按住 说话", "按住说话", "切换到按住说话", "更多功能按钮", "语音输入", "聊天信息", "置顶聊天", "消息免打扰"
        )

        private val SERVICE_CARD_TITLES = listOf(
            "微信支付凭证", "付款成功通知", "收款到账通知", "零钱入账通知",
            "支付成功凭证", "转账过期退还通知", "微信支付分", "微信支付小助手"
        )

        private val PAY_SUCCESS_PROMO_SERVICE_TITLES = setOf(
            "微信支付分", "微信支付小助手"
        )

        private val CARD_JUMP_DETAIL_BUTTONS = listOf(
            "查看账单详情", "点击查看详情", "查看消费明细"
        )

        private val REPEATED_VOUCHER_KEYS = listOf(
            "付款金额", "交易单号", "支付时间", "交易时间"
        )

        private val CHAT_BUBBLE_MARKERS = listOf(
            "恭喜发财", "大吉大利", "领取红包", "查看红包", "发红包给你",
            "转账给你", "待确认收钱", "待确认收款", "朋友已确认收钱",
            "已被对方领取", "已被对方领完", "点击领取", "收款后存入零钱"
        )

        private val PAY_SUCCESS_PROMO_BUBBLE_MARKERS = setOf(
            "点击领取", "领取红包"
        )

        private val ALIPAY_FEED_CARD_MARKERS = listOf(
            "账单助手", "支付助手", "动账提醒", "交易提醒", "收款助手"
        )

        private val CHAT_TIME_DIVIDER_REGEX = Regex(
            "^(?:(?:今天|昨天|前天|上午|下午|晚上|凌晨|星期[一二三四五六日天]|周[一二三四五六日天])\\s*\\d{1,2}:\\d{2}|\\d{1,2}:\\d{2}|\\d{4}年\\d{1,2}月\\d{1,2}日(?:\\s*(?:今天|昨天|前天|上午|下午|晚上)?\\s*\\d{1,2}:\\d{2})?|\\d{1,2}月\\d{1,2}日(?:\\s*(?:上午|下午|晚上)?\\s*\\d{1,2}:\\d{2})?)$"
        )

        private val BILL_LIST_MARKERS = listOf(
            "全部账单", "月账单", "账单筛选", "收支分析", "账单统计", "筛选", "本月账单"
        )

        private val PREPAY_CHECKOUT_MARKERS = listOf(
            "确认付款", "确认支付", "立即支付", "立即付款", "去付款", "去支付",
            "选择付款方式", "请输入支付密码", "确认交易", "提交订单", "待付款"
        )

        private val DETAIL_HEADER_KEYWORDS = listOf(
            "账单详情", "交易详情", "收支详情", "转账详情", "收款详情",
            "退款详情", "订单详情", "交易明细", "账单明细", "电子回单",
            "transaction details", "payment details", "transfer details"
        )

        private val DETAIL_ANCHOR_MARKERS = listOf(
            "账单服务", "发起群收款", "申请电子凭证", "申请转账电子凭证", "本服务由财付通提供",
            "收单机构", "清算机构", "在此商户的交易", "在此商户的交易记录",
            "定位到聊天位置", "查看往来记录", "查看往来转账", "联系收款方", "联系商户",
            "对订单有疑惑", "对此订单有疑问", "对订单有疑问",
            "查看红包详情", "标签和备注", "申请开票", "电子凭证", "收款方备注"
        )

        private val STRONG_BILL_ANCHOR_KEYWORDS = listOf(
            "交易单号", "转账单号", "商户单号", "商户订单号", "订单号", "订单编号",
            "本服务由财付通提供", "账单服务", "发起群收款", "申请电子凭证", "申请转账电子凭证",
            "在此商户的交易", "查看往来记录", "查看往来转账", "对订单有疑惑", "对此订单有疑问", "对订单有疑问"
        )

        private val STRICT_PAY_SUCCESS_RESULT_PHRASES = listOf(
            "支付成功", "付款成功", "交易成功", "消费成功",
            "支付完成", "付款完成", "免密支付成功", "扣款成功",
            "payment successful", "transaction successful"
        )

        private val PAY_SUCCESS_PHRASES = listOf(
            "支付成功", "付款成功", "交易成功", "消费成功", "转账成功",
            "支付完成", "付款完成", "已支付",
            "汇款成功", "收款成功", "已收款", "已存入零钱", "已存入零钱通",
            "免密支付成功", "扣款成功", "退款成功", "已退款", "退款到账", "已退回",
            "对方已收钱", "对方已收款", "对方已领取", "已被领完", "已领完", "已领取", "已提现",
            "已转入", "已转出", "还款成功", "充值成功", "已完成", "已到账", "已入账",
            "payment successful", "transfer successful", "transaction successful", "money received"
        )

        private val DONE_ANCHOR_KEYWORDS = listOf(
            "完成", "返回商家", "查看账单", "查看零钱", "账单详情", "查看详情",
            "回首页", "返回首页", "回到首页",
            "done", "ok", "close", "返回", "电子回单"
        )

        private val WALLET_STRICT_DONE_ANCHOR_KEYWORDS = listOf(
            "完成", "返回商家", "查看账单", "查看零钱", "账单详情",
            "回首页", "返回首页", "回到首页",
            "done", "ok", "close", "电子回单"
        )

        private val STRICT_PAY_RESULT_DONE_BUTTONS = listOf(
            "完成", "返回商家", "done", "ok"
        )

        private val BANK_RESULT_ANCHORS = listOf(
            "电子回单", "转账回单", "交易回单", "付款账号", "收款方", "交易金额", "支付结果", "付款结果"
        )

        private val IGNORED_STATUS_KEYWORDS = listOf(
            "交易关闭", "已关闭", "支付失败", "付款失败", "交易失败", "扣款失败", "转账失败",
            "订单已取消", "已取消", "已撤单", "等待付款", "等待买家付款", "待支付", "待付款",
            "未支付", "已撤销", "已作废",
            "payment failed", "transaction failed", "order cancelled", "payment pending", "transaction closed"
        )

        private val IGNORED_HELP_EXCLUSIONS = listOf(
            "怎么办", "如何", "常见", "帮助", "疑问", "客服"
        )

        private val INCOME_PAYMENT_METHOD_LABELS = setOf(
            "收款方式", "收款账户", "存入账户", "入账方式", "入账账户", "退款去向", "退回账户", "退回方式",
            "到账方式", "到账账户", "收款卡号", "入账银行卡", "收款银行卡", "退回至", "退款至"
        )

        private val EXPENSE_PAYMENT_METHOD_LABELS = setOf(
            "付款方式", "支付方式", "扣款方式", "付款账号", "付款卡号", "扣款银行卡", "扣款账户", "资金来源", "还款银行卡"
        )

        private val INCOME_TIME_KEYWORDS = listOf("收款", "收钱", "退款", "入账", "到账", "退回", "收红包", "领取")
        private val EXPENSE_TIME_KEYWORDS = listOf("支付", "付款", "扣款", "发红包")

        private val BILL_CATEGORY_FIELD_LABELS = setOf(
            "账单分类", "交易分类", "交易类型", "收支类型"
        )

        private val INCOME_BILL_CATEGORY_VALUES = setOf(
            "收入", "其他收入", "退款", "转入", "收款", "工资", "薪资", "奖金", "报销",
            "理财收益", "投资收益", "收益", "分红", "利息", "红包收入", "转账收款",
            "经营收入", "经营所得", "二手闲置", "兼职", "兼职副业", "礼金", "礼金往来",
            "租金收入", "政策补贴", "个税退税", "公积金提取", "补贴退税", "公积金", "闲置转卖",
            "工作薪酬", "奖金福利", "费用报销", "收到礼金", "收到红包", "创作收入", "兼职接单"
        )

        private val EXPENSE_CATEGORY_EXCLUSION_KEYWORDS = listOf(
            "支出", "付款", "消费", "扣款", "还款"
        )

        private val INCOME_CATEGORY_SUFFIXES = listOf(
            "收入", "收益", "退款", "收款"
        )

        private val NOTE_ONLY_GOODS_LABELS = setOf(
            "分账说明", "扣款说明", "收款理由"
        )

        private val FULL_REFUND_STATUS_KEYWORDS = listOf(
            "退款成功", "已全额退款", "退款到账", "已退款", "refund successful", "refunded"
        )

        private val REFUND_BUTTON_EXCLUSION_REGEX = Regex("(?:申请退款|我要退款|申请售后|退款记录|退款详情|部分已退|极速退款|7天无理由|退换无忧|退换货|坏果包赔)")
        private val UNSETTLED_REFUND_STATUS = Regex(
            "退款(?:状态)?[\\s:：]*(?:处理中|失败|审核中|待审核|受理中|待到账|未到账|尚未到账)"
        )
        private val REFUND_RECEIPT_STATUS = Regex("退款(?:已)?(?:成功|到账|入账)|已退款|已全额退款|已退回|原路退回")
        private val EXPECTED_REFUND_SETTLEMENT = Regex("(?:预计|预估|等待|尚未|稍后|将于)[^，,。；;]{0,20}(?:到账|入账|退回)")
        private val REFUND_AMOUNT_LABELS = setOf("退款金额", "退回金额")

        private val COUNTERPARTY_RECEIVED_KEYWORDS = listOf(
            "对方已收款", "对方已收钱", "对方已领取", "朋友已确认收钱", "朋友已确认收款",
            "等待对方收款", "等待对方收钱", "等待对方确认收款", "等待对方确认收钱",
            "待对方收款", "待对方收钱", "待对方确认收款", "待对方确认收钱", "对方已领"
        )

        private val NAMED_COUNTERPARTY_RECEIVED_REGEX = Regex(
            "^(.{1,30}?)(?:已确认收[款钱]|已收[款钱]|已领取)(?:[¥￥$\\s0-9.,元]*)$"
        )

        private val NAMED_COUNTERPARTY_PENDING_REGEX = Regex(
            "^(?:请?待|请?等待)(.{1,30}?)(?:确认收[款钱]|收[款钱])(?:[¥￥$\\s0-9.,元]*)$"
        )

        private val SELF_OR_SYSTEM_COUNTERPARTY_SUBJECTS = setOf(
            "你", "您", "我", "本人", "账户", "系统", "银行",
            "红包", "转账", "款项", "资金", "余额", "零钱",
            "状态", "当前状态", "交易状态", "订单状态"
        )

        private val SELF_OR_SYSTEM_COUNTERPARTY_TRAILING_EXCLUSIONS = setOf(
            "状态", "红包", "账户", "系统", "银行", "本人"
        )

        private val COUNT_PREFIX_SUBJECT_REGEX = Regex("^\\d+(?:/\\d+)?个.*")

        private val INCOME_CONFIRM_REGEX = Regex(
            "(?:收到.{0,8}(?:红包|转账|款项|付款)|领到.{0,6}红包|[你您我]已收[款钱]|(?:^|[\\n\\r])\\s*已收[款钱](?:[¥￥$\\s0-9.,元]*)(?=$|[\\n\\r])|收款成功|已存入零钱通?|退款成功|已全额退款|已退款|退款到账|原路退回|已退回|工资|分红|you\\s+received|money\\s+received|refund\\s+successful)",
            RegexOption.IGNORE_CASE
        )

        private val FULL_PAGE_INCOME_NOTICE_REGEX = Regex(
            "(?:此类交易实收金额|实收金额请以资金实际到账|资金已到账|收款已到账|已存入余额|已转入余额宝?|入账成功)"
        )

        private val NOISE_AMOUNT_LINE_KEYWORDS = listOf(
            "支付优惠", "优惠信息", "优惠说明", "优惠明细", "商家优惠", "平台优惠", "店铺优惠", "店铺立减",
            "跨店满减", "百亿补贴", "官方立减", "立减金",
            "减减卡", "省钱卡", "立减卡", "福利金", "权益金", "膨胀金", "美团神券", "神券", "美团红包", "美团津贴",
            "抵扣金", "支付奖励", "贴纸", "兑换好礼", "下单返现", "宝藏金券", "金券", "大额补贴", "抽抽乐", "下单抽抽乐",
            "消费券", "代金券", "优惠券", "商家券", "消费金", "花呗金", "体验金", "鼓励金", "淘金币", "京豆",
            "满减", "抵扣", "抵用", "已优惠", "优惠了", "已减", "共减", "直降", "免单",
            "已省", "共省", "省了", "立省", "省钱", "节省", "返现", "补贴", "减免", "集分宝",
            "碰一下", "笔笔攒", "运费险", "运费", "配送费", "打包费", "餐盒费", "餐具费",
            "组合支付", "支付宝红包",
            "立减", "优惠", "红包", "折扣", "积分",
            "当前余额", "可用余额", "账户余额", "卡内余额", "卡余额", "卡上余额", "剩余金额", "剩余余额",
            "参考汇率", "汇率", "手续费", "服务费", "费率"
        )

        private val MIXED_PAYMENT_NOISE_REGEX = Regex(
            "(?:红包|优惠|立减|满减|代金券|优惠券|消费券|商家券|消费金|花呗金|体验金|鼓励金|淘金币|京豆|神券|百亿补贴|美团津贴|下单返现|配送费|打包费|餐盒费|餐具费|运费|集分宝|积分|抵扣|抵用|组合支付|补贴|减免|返现|碰一下)"
        )

        private val MIXED_PAYMENT_DISCOUNT_SUFFIX_REGEX = Regex(
            "\\s*[+/]\\s*(?:支付宝|美团)?(?:红包|立减金|消费券|优惠券|代金券|商家券|消费金|花呗金|体验金|鼓励金|淘金币|京豆|神券|美团津贴|集分宝|积分|抵扣|抵用|优惠|补贴|减免|运费|配送费|打包费|餐盒费)[^+/]*"
        )

        private val SAVINGS_AMOUNT_REGEX = Regex(
            "(?:(?<![\\u4e00-\\u9fa5])省\\s*(?:US\\$|HK\\$|NT\\$|S\\$|A\\$|C\\$|JP¥|USD|EUR|GBP|CNY|RMB|[¥￥$€£₩])?\\s*[0-9]+|省\\s*(?:[¥￥$€£₩]|USD|EUR|GBP|CNY|RMB)\\s*[0-9]+|省\\s*[0-9]+(?:\\.[0-9]{1,2})?\\s*(?:元|块))",
            RegexOption.IGNORE_CASE
        )

        private val FULL_REDUCTION_REGEX = Regex("满\\s*[0-9.]+\\s*减\\s*[0-9.]+")

        private val ENGLISH_NOISE_AMOUNT_REGEX = Regex(
            "\\b(?:discounts?|coupons?|vouchers?|cashback|balances?|(?:service\\s+)?fees?)\\b",
            RegexOption.IGNORE_CASE
        )

        private val AMOUNT_TOKEN_REGEX = Regex(
            "([+-])?\\s*" +
                "(US\\$|HK\\$|NT\\$|S\\$|A\\$|C\\$|JP¥|USD|EUR|GBP|HKD|JPY|SGD|AUD|CAD|CHF|TWD|KRW|CNY|RMB|人民币|美元|美金|欧元|英镑|港币|港元|日元|新元|新加坡元|澳元|加元|瑞郎|新台币|韩元|\\$|€|£|¥|￥|₩)?\\s*" +
                "([+-])?\\s*" +
                "([0-9]+(?:,[0-9]{3})*(?:\\.[0-9]{1,2})?)\\s*" +
                "(USD|EUR|GBP|HKD|JPY|SGD|AUD|CAD|CHF|TWD|KRW|CNY|RMB|元|美元|美金|欧元|英镑|港币|港元|日元|新元|新加坡元|澳元|加元|瑞郎|新台币|韩元)?",
            RegexOption.IGNORE_CASE
        )

        private val DIRECTIONAL_PREFIX_EXPENSE_REGEX = Regex("^(?:支出|付款|消费)\\s*")
        private val DIRECTIONAL_PREFIX_INCOME_REGEX = Regex("^(?:收入|收款|退款)\\s*")
        private val DIRECTIONAL_HERO_PROTECT_REGEX = Regex(
            "^(?:支出|付款|消费|收入|收款|退款)\\s*[+-]?(?:US\\$|HK\\$|NT\\$|S\\$|A\\$|C\\$|JP¥|USD|EUR|GBP|HKD|JPY|SGD|AUD|CAD|CHF|TWD|KRW|CNY|RMB|\\$|€|£|¥|￥|₩)?\\s*[0-9]+(?:,[0-9]{3})*(?:\\.[0-9]{1,2})?",
            RegexOption.IGNORE_CASE
        )

        private val STANDALONE_HERO_AMOUNT_REGEX = Regex(
            "^(?:支出|付款|消费|收入|收款|退款)?[+-]?(?:US\\$|HK\\$|NT\\$|S\\$|A\\$|C\\$|JP¥|USD|EUR|GBP|HKD|JPY|SGD|AUD|CAD|CHF|TWD|KRW|CNY|RMB|\\$|€|£|¥|￥|₩)?[+-]?[0-9]+(?:,[0-9]{3})*(?:\\.[0-9]{1,2})?(?:USD|EUR|GBP|HKD|JPY|SGD|AUD|CAD|CHF|TWD|KRW|CNY|RMB|元|美元|美金|欧元|英镑|港币|港元|日元|新元|新加坡元|澳元|加元|瑞郎|新台币|韩元)?$",
            RegexOption.IGNORE_CASE
        )

        private val AMOUNT_ONLY_LINE_REGEX = STANDALONE_HERO_AMOUNT_REGEX

        private val DATETIME_STRIP_REGEX = Regex(
            "\\b\\d{4}[-/.年]\\d{1,2}[-/.月]\\d{1,2}日?(?:\\s*\\d{1,2}:\\d{2}(?::\\d{2})?)?"
        )
        private val TIME_ONLY_STRIP_REGEX = Regex("^\\d{1,2}:\\d{2}(?::\\d{2})?$")
        private val CARD_HINT_STRIP_REGEX = Regex(
            "(?:尾号|末四位|卡号[*xX]*|[*]{2,}|[(（]|ending\\s+in)\\s*\\d{4}[)）]?",
            RegexOption.IGNORE_CASE
        )
        private val PARENTHESIZED_DISCOUNT_STRIP_REGEX = Regex(
            "[(（](?=[^()（）]*[0-9])[^()（）]*(?:优惠信息|优惠|立减|红包|折扣|抵扣|抵用|满减|满\\s*[0-9.]+\\s*减\\s*[0-9.]+|代金券|优惠券|消费券|商家券|消费金|花呗金|体验金|鼓励金|淘金币|补贴|减免|已减|共减|直降|免单|返现|已省|共省|立省|省了|省钱|节省|省\\s*(?:[¥￥$€£₩]|[0-9]+\\s*(?:元|块))|碰一下|笔笔攒|运费险|积分|集分宝|余额|汇率|手续费|服务费|discount|coupon|voucher|cashback|balance|fee)[^()（）]*[)）]",
            RegexOption.IGNORE_CASE
        )
        private val USAGE_DISCOUNT_STRIP_REGEX = Regex(
            "(?:已?使用|用了|使用|叠加|含|共)?\\s*[+-]?\\s*(?:US\\$|HK\\$|NT\\$|S\\$|A\\$|C\\$|JP¥|USD|EUR|GBP|HKD|JPY|SGD|AUD|CAD|CHF|TWD|KRW|CNY|RMB|[¥￥$€£₩])?\\s*[0-9]+(?:,[0-9]{3})*(?:\\.[0-9]{1,2})?\\s*(?:元|块|USD|EUR|GBP|CNY|RMB)?\\s*(?:的)?(?:立减金|代金券|优惠券|消费券|商家券|宝藏金券|金券|消费金|花呗金|体验金|鼓励金|淘金币|抵用券|红包|集分宝|积分|折扣券)",
            RegexOption.IGNORE_CASE
        )
        private val DISCOUNT_BALANCE_STRIP_REGEX = Regex(
            "(?:当前余额|可用余额|账户余额|卡内余额|卡余额|卡上余额|剩余金额|剩余余额|余额|参考汇率|汇率|支付优惠|优惠信息|优惠说明|优惠明细|商家优惠|平台优惠|店铺优惠|店铺立减|跨店满减|百亿补贴|大额补贴|碰一下立减|碰一下|官方立减|微信立减金|立减金|立减|已优惠|优惠了|优惠金额|优惠|支付宝红包|美团红包|美团津贴|美团神券|神券|红包抵扣|红包优惠|满减|代金券|优惠券|消费券|商家券|宝藏金券|金券|消费金|花呗金|体验金|鼓励金|淘金币抵扣|淘金币|京豆抵扣|京豆|下单返现|折扣|抵扣|抵用|补贴|减免|已减|共减|直降|免单|返现|笔笔攒|运费险|配送费|打包费|餐盒费|餐具费|运费|组合支付|集分宝|积分|手续费|服务费|费率|已省|共省|立省|省了|省钱|节省|(?<![\\u4e00-\\u9fa5])省|discount|coupon|voucher|cashback|balance|service\\s+fee|fee)(?:为|：|:|\\s)*[+-]?\\s*(?:US\\$|HK\\$|NT\\$|S\\$|A\\$|C\\$|JP¥|USD|EUR|GBP|HKD|JPY|SGD|AUD|CAD|CHF|TWD|KRW|CNY|RMB|[¥￥$€£₩])?\\s*[+-]?\\s*[0-9]+(?:,[0-9]{3})*(?:\\.[0-9]{1,2})?\\s*(?:元|块|USD|EUR|GBP|CNY|RMB)?",
            RegexOption.IGNORE_CASE
        )

        private val FULL_DATETIME_REGEX = Regex(
            "(\\d{4})[-/.年](\\d{1,2})[-/.月](\\d{1,2})日?\\s*(\\d{1,2}):(\\d{2})(?::(\\d{2}))?"
        )
        private val MONTH_DAY_TIME_REGEX = Regex(
            "(?<!\\d)(\\d{1,2})[-/.月](\\d{1,2})日?\\s*(\\d{1,2}):(\\d{2})(?::(\\d{2}))?"
        )

        private val CARD_LAST4_SCREEN_REGEX = Regex(
            "(?:尾号|末四位|卡号[*xX]*|[*]{2,}|[(（]|ending\\s+in)\\s*(\\d{4})\\b",
            RegexOption.IGNORE_CASE
        )

        private val ORDER_NO_ACTION_SUFFIX_REGEX = Regex("(?:复制|已复制|copy|查看)$", RegexOption.IGNORE_CASE)
        private val ORDER_NO_VALID_REGEX = Regex("^[A-Za-z0-9_-]{6,64}$")

        private val NOISE_MERCHANT_LINE_REGEX = Regex(
            "^(?:消费金额|外币金额|原币金额|原始金额|实付|实付款|合计实付|商品实付|实付总额|共支付|已支付|已付|商品总价|商品金额|订单总额|商品总额|付款金额|支付金额|折算人民币|折合人民币|支付优惠|优惠信息|优惠说明|优惠明细|商家优惠|平台优惠|店铺优惠|店铺立减|跨店满减|百亿补贴|碰一下立减|碰一下|官方立减|微信立减金|立减金|已优惠|优惠了|优惠|立减|满减|代金券|优惠券|消费券|商家券|消费金|花呗金|体验金|鼓励金|淘金币|京豆|美团红包|美团津贴|美团神券|神券|下单返现|配送费|打包费|餐盒费|餐具费|运费|折扣|抵扣|抵用|补贴|减免|已减|共减|直降|免单|返现|笔笔攒|运费险|组合支付|集分宝|已省|共省|立省|省了|省钱|节省|支付宝红包(?!$)|红包(?!$)|使用\\s*[0-9.]+\\s*元|满\\s*[0-9.]+\\s*减\\s*[0-9.]+|当前余额|可用余额|账户余额|卡内余额|卡余额|卡上余额|剩余金额|剩余余额|余额|尾号|卡号|信贷\\s*[|｜]|京东\\s*[Ee]卡|京东礼品卡|礼品卡和领货码|礼品卡|(?<![A-Za-z])[Ee]卡|京东小金库|京东白条|先享后付|[^\\n]*由.+提供服务)"
        )
        private val TRAILING_GLUED_AMOUNT_REGEX = Regex(
            "(?:\\s*[+-]?\\s*(?:US\\$|HK\\$|NT\\$|S\\$|A\\$|C\\$|JP¥|\\$|€|£|¥|￥|₩)\\s*[0-9]+(?:,[0-9]{3})*(?:\\.[0-9]{1,2})?\\s*元?|\\s+[+-]?[0-9]+(?:,[0-9]{3})*\\.[0-9]{1,2}\\s*元?|\\s*[+-]?[0-9]+(?:,[0-9]{3})*(?:\\.[0-9]{1,2})?\\s*元)$",
            RegexOption.IGNORE_CASE
        )
        private val TRAILING_PAREN_AMOUNT_REGEX = Regex(
            "\\s*[(（]\\s*[+-]?\\s*(?:US\\$|HK\\$|NT\\$|S\\$|A\\$|C\\$|JP¥|\\$|€|£|¥|￥|₩)?\\s*[0-9]+(?:,[0-9]{3})*(?:\\.[0-9]{1,2})?\\s*元?\\s*[)）]$",
            RegexOption.IGNORE_CASE
        )
        private val MERCHANT_ACTION_PREFIX_REGEX = Regex("^(?:向|给|付款给|转账给|转给|在)\\s*")
        private val MERCHANT_ACTION_SUFFIX_REGEX = Regex(
            "\\s*(?:待确认收款|待确认收钱|已确认收款|已确认收钱|确认收款|确认收钱|已收款|已收钱|已领取|待确认|待收款|待收钱|已退还|已过期|发红包|收红包|付款|支付|转账|消费|收款|确认|完成|复制|查看|详情)$"
        )
        private val MERCHANT_PENDING_WRAPPER_REGEX = Regex(
            "^(?:请?等待?|请?待)(.+?)(?:确认收款|确认收钱|确认领取|确认|收款|收钱|领取|查收)$"
        )
        private val MERCHANT_FROM_WRAPPER_REGEX = Regex(
            "^来自(.+?)的(?:转账|红包|收款|付款)$"
        )
        private val TRAILING_MASKED_REALNAME_PAREN_REGEX = Regex(
            "\\s*[(（]\\s*(?:[*＊]{1,4}[\\u4e00-\\u9fa5A-Za-z]{1,2}|[\\u4e00-\\u9fa5A-Za-z][*＊]{1,4})\\s*[)）]$"
        )
        private val PURE_NUMBER_OR_CARD_REGEX = Regex("^[\\d*xX()（）\\s-]+$")
        private val PURE_TRACKING_OR_ORDER_CODE_REGEX = Regex(
            "^(?:[A-Za-z]{0,6}\\d{6,}[A-Za-z0-9_-]*|\\d{4,}[-_]\\d{4,}[A-Za-z0-9_-]*)$"
        )

        private val UI_STOP_WORDS = setOf(
            "账单详情", "账单详情页", "交易详情", "收支详情", "转账详情", "收款详情", "退款详情", "订单详情",
            "交易明细", "账单明细", "电子回单", "支付结果", "付款结果", "交易结果",
            "支付成功", "付款成功", "交易成功", "消费成功", "转账成功", "汇款成功", "收款成功",
            "已收款", "已存入零钱", "退款成功", "已退款", "退款到账", "已退回",
            "完成", "返回", "关闭", "确定", "确认", "取消", "返回商家", "查看账单", "查看详情",
            "查看零钱", "复制", "分享", "截屏", "投诉", "联系客服", "联系收款方", "联系商户", "常见问题",
            "对订单有疑惑", "对此订单有疑问", "对订单有疑问", "申请退款", "申请售后", "申请开票", "在此商户的交易记录",
            "在此商户的交易", "账单服务", "发起群收款", "申请电子凭证", "申请转账电子凭证", "本服务由财付通提供",
            "定位到聊天位置", "查看往来记录", "查看往来转账", "全部账单", "查看红包详情", "红包详情",
            "复制链接", "在浏览器打开", "在默认浏览器打开", "刷新", "搜索页面内容", "字体大小", "调整字体", "浮窗",
            "发送给朋友", "分享到朋友圈",
            "更多", "更多信息", "删除账单", "标签和备注", "添加备注", "添加备注信息", "备注…", "备注...", "分类", "计入收支", "不计入收支",
            "红包记录", "查看红包记录", "重发转账消息", "立即退还", "查看零钱明细", "去零钱看看",
            "已存入零钱，可直接消费", "已存入零钱，可直接用于消费", "已存入零钱,可直接消费", "已存入零钱,可直接用于消费",
            "已存入零钱通", "已存入零钱通，可直接消费", "已存入零钱通，可直接用于消费",
            "你已收款", "你已收钱", "您已收款", "您已收钱", "对方已收款", "对方已收钱",
            "朋友已确认收钱", "朋友已确认收款", "微信转账", "确认收款", "确认收钱",
            "待你收款", "待你确认收款", "待你收钱", "待你确认收钱", "待您收款", "待您确认收款",
            "待对方确认收款", "待对方确认收钱", "等待对方收款", "等待对方收钱", "已退还", "已过期",
            "恭喜发财，大吉大利", "恭喜发财,大吉大利", "恭喜发财", "大吉大利",
            "零钱明细", "查看领取详情", "回复表情", "表情回复", "你", "您", "我", "本人",
            "联系商家", "aa收款", "往来流水证明", "申请电子回单",
            "关联记录", "查看关联记录", "账单分类", "账单管理", "我的消费图鉴", "标签",
            "分账说明", "扣款说明", "收款理由", "点击添加备注", "为您推荐", "服务详情", "进入小程序", "转账红包",
            "回首页", "返回首页", "回到首页", "去首页", "首页", "返回上一页", "返回应用", "返回app",
            "返回微信", "返回支付宝", "返回淘宝", "回到商家", "继续逛逛", "我知道了", "知道了", "好的", "跳过",
            "下一步", "立即体验", "去看看", "查看订单", "查看进度", "查看账单详情", "支付完成", "付款完成",
            "点击去查看订单详情", "点击查看订单详情", "去查看订单详情", "查看订单详情", "去查看订单",
            "返回闪购", "回到闪购", "继续点餐", "再逛一逛", "去逛逛", "下单完成", "订单已提交", "已下单",
            "已完成", "关闭页面", "收起", "展开", "分享给好友", "保存图片", "再来一单",
            "去评价", "立即评价", "开发中", "加载中", "加载中...",
            "待确认", "待收款", "待确认收款", "待确认收钱", "对方", "朋友", "发红包",
            "添加", "去添加", "点击添加", "请选择", "开关", "未设置", "暂无", "去设置",
            "付款详情", "支付详情", "订单信息", "确认付款", "确认支付", "立即付款", "立即支付",
            "去付款", "去支付", "去结算", "提交订单", "确认订单", "购物车", "加入购物车", "立即购买",
            "全部订单", "我的订单", "继续支付", "重新支付", "请输入支付密码", "输入支付密码",
            "指纹支付", "面容支付", "验证指纹", "刷脸支付", "支付宝安全支付", "安全支付",
            "免密支付", "立即免密支付", "扣款方式", "支付宝支付", "选择付款方式", "更换", "确认交易",
            "使用密码", "使用指纹", "使用面容", "密码支付", "验证密码", "刷脸验证", "验证面容",
            "切换支付方式", "查看全部", "银行卡", "信用卡", "储蓄卡", "推荐", "优先使用",
            "已选中", "未选中", "账号",
            "催单", "取消订单", "修改地址", "联系骑手", "联系骑士", "打赏骑手", "打赏骑士",
            "致电骑手", "致电骑士", "致电商家", "查看物流", "确认收货", "延长收货", "查看地图",
            "订单进度", "配送信息", "收货信息", "商品信息", "费用明细", "价格明细",
            "准时宝", "号码保护", "隐私保护中", "号码保护中", "匿名购买",
            "立即送出", "外卖配送", "到店自取", "餐具份数", "餐具数量", "订单备注",
            "花呗", "蚂蚁花呗", "余额宝", "余利宝", "零钱", "零钱通", "账户余额", "支付宝余额",
            "微信", "微信支付", "微信收款助手", "支付宝", "云闪付", "财付通",
            "小米钱包", "小米智能卡", "华为钱包", "荣耀钱包", "oppo钱包", "vivo钱包", "三星智付",
            "在线支付", "在线付款", "货到付款", "快捷支付", "扫码支付", "京东支付", "白条支付",
            "京东e卡", "京东礼品卡", "礼品卡和领货码", "礼品卡", "e卡", "京东小金库", "京东白条", "先享后付",
            "0元下单", "使用e卡支付", "确认下单", "本单奖励", "分享得外卖券", "立即分享", "品类专属券",
            "京东秒送", "京东外卖",
            "银行卡支付", "信用卡支付", "组合支付", "分期付款", "零钱支付", "余额支付",
            "网商银行", "招商银行", "工商银行", "建设银行",
            "农业银行", "中国银行", "交通银行", "平安银行", "wise", "paypal", "revolut",
            "支付", "收款", "转账", "付款", "人民币", "美元", "欧元", "英镑", "done", "ok", "close"
        )

        private val UI_STOP_PREFIXES = listOf(
            "对订单有疑", "对此订单有疑", "在此商户的", "联系收款方", "申请开票", "申请退款", "申请售后",
            "查看", "本服务由", "网页由", "该网页由", "此网页由", "页面由", "稍等一下",
            "已存入零钱", "未领取的红包", "1天内", "一天内", "24小时内", "重发转账", "去零钱", "恭喜发财",
            "已选中,", "已选中，", "未选中,", "未选中，", "支付渠道说明", "标签信息", "福利金",
            "账号,", "账号，", "订单金额", "支付金额", "付款,", "付款，",
            "在线支付", "在线付款", "线上支付", "线上付款", "在线下单", "合并付款", "购物车结算",
            "信贷 |", "信贷|", "信贷｜",
            "开通记账本", "自动生成标签统计", "此类交易实收金额", "实收金额请以资金实际到账"
        )

        private val GENERIC_CHANNEL_MERCHANTS = setOf(
            "微信支付", "支付宝", "云闪付", "扫二维码付款", "二维码付款", "扫码付款", "二维码收款", "扫码收款",
            "转账", "收款", "消费", "支付",
            "刷卡成功", "刷卡扣费", "出站扣费", "出站成功", "乘车扣费", "扣费成功"
        )

        private val TRAILING_CARD_LAST4_PAREN_REGEX = Regex("\\s*[(（]\\s*(?:尾号\\s*)?\\d{4}\\s*[)）]$")

        private val PAYMENT_ACCOUNT_SHELL_MERCHANTS = setOf(
            "微信", "微信支付", "微信零钱", "零钱", "零钱通",
            "支付宝", "支付宝余额", "余额宝", "余利宝", "账户余额", "余额",
            "云闪付", "银联", "银联云闪付", "财付通",
            "qq钱包", "qq余额", "qq零钱",
            "京东支付", "京东金融", "美团支付", "抖音支付",
            "apple pay", "华为钱包", "荣耀钱包", "小米钱包", "小米智能卡", "oppo钱包", "vivo钱包", "三星智付", "手机钱包",
            "花呗", "蚂蚁花呗", "花呗支付", "白条", "京东白条", "借呗", "月付", "分付", "先用后付", "信用购",
            "银行信用卡中心", "现金", "信用卡", "储蓄卡", "借记卡", "银行卡",
            "wise", "revolut", "paypal"
        )

        private val TAOBAO_SHELL_MERCHANTS_FOR_HERO = setOf(
            "淘宝闪购", "淘宝", "天猫"
        )

        private val PAYMENT_INSTRUMENT_SUFFIX_STRIP_REGEX = Regex(
            "(?:储蓄卡|借记卡|信用卡|快捷支付|支付)?\\s*(?:[(（]\\s*\\d{4}\\s*[)）])?$"
        )

        private val GENERIC_PAYMENT_ACCOUNT_MATCH_EXCLUSIONS = setOf(
            "支付宝", "微信", "微信支付", "零钱", "银行", "银行卡", "储蓄卡", "借记卡", "信用卡", "余额", "账户余额"
        )

        private val STANDALONE_PAYMENT_METHOD_LINE_REGEX = Regex(
            "^(?:京东[Ee]卡|京东礼品卡|京东小金库|京东白条|网商银行|花呗|余额宝|余利宝|零钱通|微众银行|招商银行|工商银行|建设银行|农业银行|中国银行|交通银行|平安银行|中信银行|浦发银行|兴业银行|光大银行|民生银行|广发银行|华夏银行|邮储银行)(?:储蓄卡|借记卡|信用卡)?(?:[(（]\\d{4}[)）])?$"
        )

        private val PAY_SUCCESS_PROMO_NOISE_REGEX = Regex(
            "(?:摇一摇|有优惠|可叠加|立减金|随机立减|最高立减|淘宝闪购|京东秒杀|百亿补贴|大额补贴|优惠券|代金券|宝藏金券|金券|领券|立即领取|点击领取|领取红包|去领取|去看看|去使用|去抽奖|抽奖|抽抽乐|下单抽抽乐|以旧换新|试用领取|活动规则|恭喜你|支付有礼|支付有优惠|天天领红包|免费领|稍等一下|微信支付分|微信支付小助手|本服务由财付通提供|猜你喜欢|广告|推广|赞助)",
            RegexOption.IGNORE_CASE
        )

        private val TAOBAO_OWN_PAY_SUCCESS_PROMO_NOISE_REGEX = Regex(
            "(?:摇一摇|有优惠|可叠加|立减金|随机立减|最高立减|京东秒杀|百亿补贴|大额补贴|优惠券|代金券|宝藏金券|金券|领券|立即领取|点击领取|领取红包|去领取|去看看|去使用|去抽奖|抽奖|抽抽乐|下单抽抽乐|以旧换新|试用领取|活动规则|恭喜你|支付有礼|支付有优惠|天天领红包|免费领|稍等一下|微信支付分|微信支付小助手|本服务由财付通提供|猜你喜欢|广告|推广|赞助)",
            RegexOption.IGNORE_CASE
        )

        private val DISCOUNT_BREAKDOWN_CLASSIFY_NOISE_REGEX = Regex(
            "(?:支付宝红包|美团红包|红包抵扣|红包优惠|立减金|微信立减金|碰一下立减|官方立减|店铺立减|跨店满减|满减|消费券|代金券|优惠券|商家券|组合支付|笔笔攒|抵扣金)\\s*(?:[+-]?\\s*[¥￥$€£₩]?\\s*[0-9]+(?:\\.[0-9]{1,2})?|[+-]\\s*[0-9]+)",
            RegexOption.IGNORE_CASE
        )

        private val BILL_PROMO_AND_DISCLAIMER_REGEX = Regex(
            "(?:开通记账本|自动生成标签统计|我的消费图鉴|此类交易实收金额|实收金额请以资金实际到账|查看关联记录)"
        )

        private val P2P_PRESERVED_LABEL_MERCHANTS = setOf(
            "支付宝红包", "微信红包", "qq红包", "企业微信红包"
        )

        private val P2P_COMMERCIAL_EXCLUSION_MARKERS = listOf(
            "扫二维码付款", "二维码付款", "扫码付款", "扫二维码收款", "二维码收款", "扫码收款",
            "向商户付款", "向商家付款", "收款商户", "收款商户全称", "收单机构", "清算机构",
            "在此商户的交易", "商户单号", "商户订单号", "商家订单号"
        )

        private val P2P_CONTEXT_MARKERS = listOf(
            "口令红包", "收到口令红包", "发口令红包", "支付宝红包", "微信红包", "qq红包", "企业微信红包",
            "转账给", "转账说明", "转账备注", "转账单号", "转账对象", "转账时间", "收钱时间",
            "微信转账", "支付宝转账", "个人转账", "好友转账", "面对面红包", "拼手气红包",
            "红包说明", "发红包时间", "收红包时间", "红包个数", "查看红包详情",
            "对方已收钱", "对方已收款", "对方已领取", "已被领完", "等待对方收钱", "等待对方收款",
            "待确认收钱", "待确认收款", "朋友已确认收钱",
            "查看往来转账", "申请转账电子凭证", "定位到聊天位置"
        )

        private val P2P_TRANSFER_LINE_REGEX = Regex(
            "(?:(?:向|给|来自).{1,24}(?:转账|红包)|(?:待|等待).{1,24}(?:确认收钱|确认收款|确认领取))"
        )

        private val COMMERCIAL_ENTITY_KEYWORDS = listOf(
            "餐饮", "餐馆", "餐厅", "饭店", "饭馆", "食堂", "面馆", "粉馆", "汤馆", "小馆", "小厨", "食府",
            "茶餐厅", "火锅", "烧烤", "烤肉", "烤鱼", "麻辣烫", "奶茶", "咖啡", "烘焙", "蛋糕", "面包",
            "小吃", "早餐", "夜宵", "大排档", "胡辣汤", "煎饼", "拉面", "米线", "酸辣粉",
            "商超", "超市", "便利店", "百货", "商场", "商店", "小店", "小铺", "店铺", "门店", "专柜",
            "旗舰店", "专卖店", "专营店", "官方店", "自营店", "自营",
            "大药房", "药房", "药店", "医院", "诊所", "口腔", "门诊",
            "公司", "有限公司", "有限责任公司", "经营部", "工作室", "个体户", "商户_",
            "银行", "酒店", "宾馆", "民宿", "客栈", "影城", "影院", "美容", "理发", "美发", "美甲",
            "健身", "宠物", "书店", "加油站", "停车场", "航空", "铁路", "外卖", "商城", "平台",
            "coffee", "cafe", "shop", "store", "mart", "market", "mall", "inc", "ltd", "llc",
            "corp", "studio", "hotel", "restaurant", "clinic", "hospital"
        )

        private val COMMERCIAL_STORE_SUFFIX_REGEX = Regex("店(?:[(（][^()（）]+[)）])?$")

        private val QR_EXPENSE_PAYEE_REGEX = Regex(
            "(?:扫二维码付款|二维码付款|扫码付款|向商户付款|向商家付款)\\s*(?:[-—–:：]\\s*)?给\\s*(.+)"
        )

        private val QR_INCOME_PAYER_REGEX = Regex(
            "(?:扫二维码收款|二维码收款|扫码收款|微信收款)\\s*(?:[-—–:：]\\s*)?来自\\s*(.+)"
        )

        private val LONG_DIGIT_RUN_REGEX = Regex("\\d{7,}")

        private val PERSONAL_NICKNAME_PREFIXES = listOf(
            "微信用户", "支付宝用户", "qq用户", "抖音用户"
        )

        private val MASKED_PERSONAL_NAME_REGEX = Regex(
            "^(?:[*＊]{1,4}[\\u4e00-\\u9fa5A-Za-z]{1,2}|[\\u4e00-\\u9fa5A-Za-z][*＊]{1,4}|[*＊]{2,4})$"
        )

        private val CHROME_NOISE_LINES = setOf(
            "返回", "复制", "已复制", "copy", "常见问题", "对订单有疑惑", "对此订单有疑问", "对订单有疑问",
            "在此商户的交易记录", "申请开票", "标签和备注", "添加备注", "添加备注信息", "点击添加备注", "备注…", "备注...",
            "联系商家", "联系商户", "aa收款", "查看往来记录", "查看往来转账", "查看关联记录", "往来流水证明",
            "申请电子回单", "申请转账电子凭证",
            "账单管理", "我的消费图鉴", "为您推荐", "服务详情", "进入小程序",
            "回首页", "返回首页", "回到首页", "去首页", "首页", "返回上一页", "返回应用", "返回app",
            "返回微信", "返回支付宝", "返回淘宝", "回到商家", "继续逛逛", "我知道了", "知道了", "好的", "跳过",
            "下一步", "立即体验", "去看看", "查看订单", "查看进度", "查看账单详情", "支付完成", "付款完成",
            "点击去查看订单详情", "点击查看订单详情", "去查看订单详情", "查看订单详情", "去查看订单",
            "返回闪购", "回到闪购", "继续点餐", "再逛一逛", "去逛逛",
            "已完成", "关闭页面", "收起", "展开", "分享给好友", "保存图片", "再来一单",
            "去评价", "立即评价", "开发中", "加载中", "加载中...",
            "添加", "去添加", "点击添加", "请选择", "开关", "未设置", "暂无", "去设置", "删除账单",
            "更多信息", "红包记录", "查看红包记录", "重发转账消息", "立即退还"
        )

        private val ECOMMERCE_AND_DELIVERY_PACKAGES = setOf(
            "com.xunmeng.pinduoduo",
            "com.taobao.taobao",
            "com.tmall.wireless",
            "com.taobao.idlefish",
            "com.jingdong.app.mall",
            "com.sankuai.meituan",
            "com.sankuai.meituan.takeoutnew",
            "com.dianping.v1",
            "me.ele",
            "com.ss.android.ugc.aweme",
            "com.ss.android.ugc.aweme.lite",
            "com.xingin.xhs",
            "com.shizhuang.duapp",
            "com.achievo.vipshop",
            "com.wudaokou.hippo",
            "cn.samsclub.app"
        )

        private val TAKEOUT_PACKAGES = setOf(
            "com.sankuai.meituan.takeoutnew",
            "me.ele"
        )

        private val PHONE_WALLET_PACKAGES = setOf(
            "com.miui.tsmclient",
            "com.mipay.wallet",
            "com.xiaomi.pass",
            "com.huawei.wallet",
            "com.hihonor.wallet",
            "com.finshell.wallet",
            "com.coloros.wallet",
            "com.vivo.wallet",
            "com.samsung.android.spay"
        )

        private val TRANSIT_ACCOUNT_NAME_KEYWORDS = listOf(
            "公交", "交通卡", "畅通卡", "一卡通", "通卡", "八达通", "地铁卡"
        )

        private val GENERIC_WALLET_BRANDS = setOf(
            "小米钱包", "小米智能卡", "华为钱包", "荣耀钱包", "oppo钱包", "vivo钱包", "三星智付", "钱包"
        )

        private val TRANSIT_NON_PAYMENT_NOISE_KEYWORDS = listOf(
            "进站成功", "已进站", "刷卡进站", "闸机已开启", "请刷卡出站",
            "余额不足", "请及时充值", "开卡成功", "nfc已开启", "nfc 已开启"
        )

        private val TRANSIT_DEDUCT_PHRASES = listOf(
            "出站扣费", "乘车扣费", "刷卡消费", "刷卡扣费", "本次消费", "本次扣费", "本次扣款",
            "扣费", "扣款", "消费", "实扣", "车费"
        )

        private val TRANSIT_VOUCHER_CUES = listOf(
            "刷卡成功", "刷卡扣费", "出站扣费", "出站成功", "乘车扣费",
            "重庆畅通卡", "畅通卡", "羊城通", "岭南通", "深圳通", "上海交通卡",
            "京津冀", "长安通", "天府通", "金陵通", "一卡通", "公交卡", "交通卡", "地铁卡"
        )

        private val TRANSIT_RESULT_PHRASES = listOf(
            "刷卡成功", "刷卡扣费", "出站扣费", "出站成功", "乘车扣费",
            "扣费", "扣款", "消费", "支付成功", "付款成功"
        )

        private val ECOMMERCE_HARD_BLOCKERS = listOf(
            "加入购物车", "立即购买", "去结算", "提交订单", "立即下单",
            "待付款", "等待买家付款", "全部订单",
            "待支付", "去支付", "去付款", "确认订单"
        )

        private val ECOMMERCE_RECOMMENDATION_BOUNDARY_KEYWORDS = listOf(
            "猜你喜欢", "为您推荐", "为你推荐", "更多推荐", "好物推荐", "附近好店", "周边推荐",
            "附近推荐", "周边好店", "热销推荐", "热卖推荐", "精选推荐", "同店推荐", "相关推荐",
            "更多精选", "看了又看", "大家都在买", "今日必买", "超值加购", "逛逛更多", "本店热销",
            "发现更多好物", "直播间爆款", "百亿补贴精选", "更多好物", "猜你还想买", "爆款推荐"
        )

        private val PAID_RESULT_TOP_ANCHOR_PHRASES = listOf(
            "支付成功", "付款成功", "下单成功", "交易成功", "支付完成", "付款完成", "免密支付成功"
        )

        private val PAY_RESULT_REWARD_BOUNDARY_KEYWORDS = listOf(
            "本单奖励", "分享得外卖券", "分享领外卖券", "分享领券", "邀请好友领券",
            "支付有礼", "下单奖励", "本单返现", "领券中心",
            "下单抽抽乐", "抽抽乐", "下单抽奖", "恭喜你，抽中", "恭喜你,抽中", "项奖励", "宝藏金券"
        )

        private val PAY_RESULT_COUPON_CARD_BOUNDARY_KEYWORDS = listOf(
            "品类专属券", "店铺专属券", "满减神券", "专享神券", "宝藏金券"
        )

        private val PAY_RESULT_CONDITIONAL_BANNER_BOUNDARY_KEYWORDS = listOf(
            "点击领百元券", "点击领券", "领百元券", "以旧换新", "本单可享以旧换新", "大额补贴", "政府补贴"
        )

        private val RECOMMENDATION_FEED_CARD_REGEX = Regex(
            "(?:已售\\s*\\d+|近期浏览过|超\\s*\\d+\\s*万?人在店内买过|加入购物车按钮|^不感兴趣$)"
        )

        private val RECOMMENDATION_PRICE_TAG_REGEX = Regex(
            "^(?:补贴到手价|到手价|券后价|预估到手)$"
        )

        private val JD_TAKEOUT_CUES = listOf(
            "京东秒送", "京东外卖", "外卖", "餐盒费", "打包费",
            "骑手", "骑士", "等待商家接单", "商家已接单", "待商家接单",
            "商家备餐中", "正在备餐", "商家已出餐", "催单"
        )

        private val ECOMMERCE_PAY_SUCCESS_ACTION_WORDS = listOf(
            "查看订单", "订单详情", "返回首页", "回到首页", "继续逛逛", "返回淘宝", "查看进度"
        )

        private val PURE_ECOMMERCE_PAY_RESULT_BUTTONS = listOf(
            "返回首页", "回到首页", "继续逛逛", "返回淘宝"
        )

        private val TAOBAO_TAKEOUT_CUES = listOf(
            "淘宝闪购", "外卖", "骑士", "骑手", "预计送达", "餐盒费", "打包费", "配送费",
            "等待商家接单", "商家已接单", "待商家接单", "商家备餐中", "正在备餐", "商家已出餐", "催单"
        )

        private val REPEATED_ORDER_NO_LINE_REGEX = Regex("^(?:订单编号|订单号|订单号码)(?:[:：\\s0-9A-Za-z]|$)")
        private val REPEATED_ACTUAL_PAID_LINE_REGEX = Regex("^(?:实付款|实付)(?:金额)?(?:[:：\\s¥￥$0-9]|$)")

        private val ORDER_FULFILLMENT_STATUS_KEYWORDS = listOf(
            "已付款", "买家已付款", "订单已完成",
            "已送达", "商品已送达", "商家已接单", "骑手已接单", "配送中",
            "待收货", "待发货", "已签收", "卖家已发货", "拼单成功",
            "等待商家接单", "待商家接单", "商家接单中", "等待接单",
            "商家备餐中", "正在备餐", "备餐中", "正在出餐", "商家已出餐",
            "等待骑手接单", "待骑手接单", "等待骑士接单", "待骑士接单",
            "骑士已接单", "骑士正赶往商家", "骑士赶往商家", "骑手正赶往商家", "骑手赶往商家",
            "骑士已到店", "骑士到店", "骑手已到店", "骑手到店",
            "骑士取餐中", "骑手取餐中", "骑士已取餐", "骑手已取餐",
            "骑士配送中", "骑手配送中", "正在配送"
        )

        private val ORDER_PAID_STATUS_KEYWORDS = ORDER_FULFILLMENT_STATUS_KEYWORDS + listOf(
            "交易成功", "已完成", "下单成功", "支付成功", "付款成功", "已支付"
        )

        private const val HISTORICAL_ORDER_REVIEW_THRESHOLD_MILLIS = 15 * 60_000L

        private val POST_FULFILLMENT_ORDER_STATUS_KEYWORDS = listOf(
            "卖家已发货", "商家已发货", "已发货",
            "运输中", "派送中", "待收货",
            "已签收", "包裹已签收", "快递已签收",
            "已送达", "商品已送达",
            "订单已完成", "交易成功", "交易完成", "已完成",
            "待评价", "已评价"
        )

        private val FRESH_ORDER_CONFIRM_STRONG_KEYWORDS = listOf(
            "支付成功", "付款成功", "下单成功",
            "等待商家接单", "商家已接单", "备餐中", "正在备餐"
        )

        private val ORDER_LIST_TAB_KEYWORDS = setOf(
            "全部", "待付款", "待发货", "待收货", "待评价", "待使用",
            "退款/售后", "退款售后", "售后"
        )

        private val ORDER_LIST_SEARCH_OR_HEADER_MARKERS = listOf(
            "搜索我的订单", "搜索订单", "搜索全部订单", "我的外卖订单"
        )

        private val ORDER_LIST_TAB_BADGE_SUFFIX_REGEX = Regex(
            "\\s*(?:[（(]\\s*\\d+\\+?\\s*[）)]|\\d+\\+?)$"
        )

        private val ORDER_DETAIL_ANCHORS = listOf(
            "订单详情", "订单信息", "订单编号", "订单号", "订单号码", "订单进度",
            "收货信息", "收货地址", "配送信息", "送达时间", "预计送达",
            "付款时间", "成交时间", "下单时间", "支付方式", "申请售后", "申请退款", "再来一单",
            "联系商家", "联系骑手", "联系骑士", "催单", "修改地址", "取消订单"
        )

        private val ETA_DELIVERY_ANCHOR_REGEX = Regex("预计.{0,18}送达")

        private val ACTUAL_PAID_HINT_REGEX = Regex(
            "(?:合计实付|商品实付|实付总额|实付金额|实际付款|实付款|实付|共支付|已支付|已付).*[0-9]"
        )

        private val SUBTOTAL_OR_TOTAL_AMOUNT_REGEX = Regex(
            "(?:小计|合计)(?:金额)?(?:为|：|:|\\s)*([+-]?\\s*(?:US\\$|HK\\$|NT\\$|S\\$|A\\$|C\\$|JP¥|USD|EUR|GBP|HKD|JPY|SGD|CNY|RMB|[¥￥$€£₩])?\\s*[0-9]+(?:,[0-9]{3})*(?:\\.[0-9]{1,2})?(?!\\s*(?:件|笔|单|次|个|份|盒|杯|瓶|袋|包|人|天|小时|分钟|秒|年|月|日|号))\\s*(?:元|美元|USD|EUR|GBP|CNY|RMB)?)",
            RegexOption.IGNORE_CASE
        )

        private val SUBTOTAL_OR_TOTAL_LABEL_REGEX = Regex("^(?:商品)?(?:小计|合计)(?:金额)?[:：]?$")

        private val STORE_NAME_SUFFIX_REGEX = Regex(
            "(?:旗舰店|专卖店|专营店|官方店|自营店|自营|大药房|便利店|餐饮店|专柜|门店|小店|店铺|店[(（][^()（）]{1,12}[)）]|店[)）]?)$"
        )

        private val ORDER_QTY_ONLY_REGEX = Regex("^(?:[xX×*]\\s*\\d+|\\d+\\s*[件份个盒杯瓶袋包]|共\\s*\\d+\\s*[件份])$")
        private val ITEM_QTY_SUFFIX_REGEX = Regex("([xX×*]\\s*\\d+|\\d+\\s*[件份])$")
        private val ITEM_TITLE_WITH_QTY_REGEX = Regex(".{2,}(?:[xX×*]\\s*\\d+|\\d+\\s*[件份])$")
        private val ORDER_SKU_PREFIX_REGEX = Regex("^(?:颜色|尺码|规格|款式|型号|口味|温度|甜度|份量|净含量|版本|套餐)[:：]")
        private val TRAILING_ITEM_PRICE_REGEX = Regex("\\s*[¥￥$]\\s*[0-9]+(?:,[0-9]{3})*(?:\\.[0-9]{1,2})?$")
        private val ORDER_ITEM_EDGE_PUNCT_REGEX = Regex("^[,，、:：;；·•\\-—\\s]+|[,，、:：;；·•\\-—\\s]+$")
        private val MASKED_PHONE_REGEX = Regex("1\\d{2}\\*{4}\\d{4}")
        private val ORDER_ADDRESS_OR_LOGISTICS_REGEX = Regex(
            "(?:收货人|收货地址|默认地址|配送地址|送达地址|送货至|送达至|送出|预计.*送达|预计.{0,16}(?:发货|到达|送达|揽收)|快递配送|商家配送|冷链配送|同城配送|骑手配送|包裹等待揽收|等待揽收|物流单号|运单号|快递单号|快递公司|快递已签收|已由.*签收|骑手.*(?:到店|取餐|配送|赶往|距)|骑士.*(?:到店|取餐|配送|赶往|距)|配送员|商家已出餐|号楼|单元|\\d+室|\\d+\\s*[栋幢]|[A-Za-z0-9]区\\s*\\d+\\s*[栋幢座]|[\\u4e00-\\u9fa5]{1,10}(?:路|街|道|巷)\\s*\\d+\\s*号|[省市区县].{1,12}(?:路|街|道|巷|号|大厦|小区|广场)|已包邮|免运费|包邮|现在下单|\\d+\\s*(?:小时|天)内发货|现货速发|极速发货|承诺.{0,8}发货|最后\\s*\\d+\\s*(?:小时|分钟|天)|仅剩\\s*\\d+\\s*(?:件|小时|分钟)|距结束|限时抢购|先用后付|退货包运费)"
        )

        private val STANDALONE_ADDRESS_OR_TRACKING_LABELS = setOf(
            "收货地址", "收货人", "默认地址", "配送地址", "送达地址",
            "收货信息", "配送信息", "物流单号", "运单号", "快递单号", "快递公司", "物流信息"
        )

        private val CHINESE_ADDRESS_FALLBACK_REGEX = Regex(
            "(?:^[\\u4e00-\\u9fa5]{2,8}(?:省|市|区|县|镇|乡|街道)|(?:路|街|道|巷|弄|村|社区|花园|小区|大厦|广场|写字楼|园区|号楼|栋|幢|单元|\\d+室)$)"
        )

        private val ORDER_PLATFORM_SHELL_LINES = setOf(
            "拼多多", "淘宝", "天猫", "闲鱼", "淘宝闪购", "京东", "京东自营", "京东秒送", "京东外卖",
            "美团", "美团外卖", "大众点评", "饿了么", "抖音", "抖音极速版", "抖音商城",
            "小红书", "得物", "唯品会", "盒马", "盒马鲜生", "山姆", "山姆会员商店", "山姆会员店"
        )

        private val SAMS_CLUB_CATEGORY_ALIAS_REGEX = Regex("山姆会员(?:商店|店)?")

        private val ORDER_PRODUCT_UNIT_REGEX = Regex(
            "\\d+\\s*(?:g|kg|ml|l|包|袋|盒|瓶|支|片|粒|枚|个|米|cm|mm|斤|两|片装|支装|盒装|瓶装)(?:\\b|$|\\s|x)",
            RegexOption.IGNORE_CASE
        )

        private val ORDER_NOISE_UI_WORDS = setOf(
            "订单详情", "订单信息", "订单进度", "商品信息", "费用明细", "价格明细", "配送信息", "收货信息",
            "隐私保护中", "号码保护中", "查看物流", "申请售后", "申请退款", "联系商家", "联系客服",
            "再来一单", "开发票", "申请开票", "追加评价", "去评价", "确认收货", "延长收货", "修改地址",
            "进店逛逛", "进入店铺", "联系骑手", "打赏骑手", "联系骑士", "打赏骑士",
            "致电骑手", "致电骑士", "致电商家", "催单", "取消订单", "查看进度", "查看地图",
            "返回首页", "回到首页", "继续逛逛", "返回淘宝", "查看订单",
            "点击去查看订单详情", "点击查看订单详情", "去查看订单详情", "查看订单详情", "去查看订单",
            "返回闪购", "回到闪购", "继续点餐", "再逛一逛", "去逛逛", "下单完成", "订单已提交", "已下单",
            "免密支付", "立即免密支付", "扣款方式", "支付宝支付",
            "在线支付", "在线付款", "在线下单", "货到付款", "快捷支付", "扫码支付", "京东支付", "白条支付",
            "京东e卡", "京东礼品卡", "礼品卡和领货码", "礼品卡", "e卡", "京东小金库", "京东白条", "先享后付",
            "0元下单", "使用e卡支付", "确认下单", "本单奖励", "分享得外卖券", "立即分享", "品类专属券",
            "京东秒送", "京东外卖",
            "微信支付", "银行卡支付", "信用卡支付", "组合支付", "分期付款", "零钱支付", "余额支付",
            "购物车结算", "合并付款", "待付款订单",
            "准时宝", "准时达", "放心吃", "号码保护", "匿名购买",
            "退换无忧", "极速退款", "7天无理由", "7天无理由退货", "七天无理由", "退货宝", "运费险",
            "晚发必赔", "晚到必赔", "价保", "假一赔十", "正品保障", "公益宝贝", "破损包退", "坏果包赔", "过敏包退",
            "正品险", "买贵必赔", "坏了包赔",
            "88vip专享", "先用后付", "官方立减", "官方补贴", "跨店满减",
            "211限时达", "京东物流", "京东自营", "白条免息", "白条分期", "以旧换新", "闪电退款", "上门换新", "立即领取",
            "百亿补贴", "多多买菜", "降价提醒", "拼单成功", "极速发货", "顺丰包邮",
            "骑手已接单", "预计送达", "商家配送", "超时赔付", "免配送费", "会员专属",
            "山姆极速达", "盒马日日鲜", "次日达", "半日达", "小时达", "冷链配送",
            "先鉴别后发货", "逐件查验", "多重鉴别", "得物鉴别", "官方保真", "买手推荐", "达人推荐",
            "品牌特卖", "限时特卖", "唯品快抢", "闪电直发",
            "收货地址", "收货人", "默认地址", "快递配送", "包裹等待揽收", "物流单号",
            "提交订单", "确认订单", "去支付", "去付款", "立即支付", "立即付款", "立即下单",
            "待付款", "等待买家付款", "立即送出", "外卖配送", "到店自取", "餐具份数", "餐具数量",
            "订单备注", "发票", "支付方式", "付款方式", "选择付款方式", "配送方式", "送达时间",
            "优惠明细", "实付明细", "需要餐具", "无需餐具", "按餐量提供",
            "复制单号", "淘宝闪购", "拼多多", "淘宝", "天猫", "闲鱼", "京东", "美团", "美团外卖", "大众点评", "饿了么",
            "抖音", "抖音极速版", "抖音商城", "小红书", "得物", "得物app", "唯品会", "盒马", "盒马鲜生",
            "山姆", "山姆会员商店", "山姆会员店"
        )

        private val MARKETING_PROMO_CONTAINS_KEYWORDS = listOf(
            "点击领", "立即领取", "去领取", "免费领", "马上领", "一键领取",
            "领百元券", "领神券", "领优惠券", "领券", "领红包", "立领",
            "膨胀券", "百元券", "神券", "优惠券", "代金券", "红包雨",
            "下单返", "返红包", "抽免单", "幸运抽奖", "赢免单", "惊喜福利",
            "以旧换新", "本单可享", "最高补贴", "国家补贴", "政府补贴", "换新补贴", "享补贴",
            "省钱卡", "开通plus", "开通省钱卡", "立即开通", "邀请好友", "分享领",
            "晚发必赔", "晚到必赔", "7天无理由", "七天无理由", "退货宝", "假一赔十", "正品保障", "公益宝贝",
            "破损包退", "坏果包赔", "过敏包退", "211限时达", "京东物流", "白条免息", "白条分期",
            "闪电退款", "上门换新", "多多买菜", "降价提醒", "坏了包赔",
            "放心吃", "准时宝", "超时赔付", "免配送费", "会员专属", "冷链配送",
            "先鉴别后发货", "逐件查验", "多重鉴别", "得物鉴别", "官方保真",
            "买手推荐", "达人推荐", "品牌特卖", "限时特卖", "唯品快抢", "闪电直发",
            "默认地址", "包裹等待揽收", "物流单号", "快递配送", "商家配送"
        )

        private val MARKETING_PROMO_NOISE_REGEX = Regex(
            "(?:点击领.{0,12}券|白条\\s*\\d*\\s*期?(?:免息|分期)|预计.{0,18}送达|^(?:\\d+|七|三十)?天?(?:价保|保价)(?:服务|保障)?$|^(?:收货地址|收货人|默认地址|物流单号|运单号|快递单号|包裹等待揽收)(?:[:：\\s]|$))",
            RegexOption.IGNORE_CASE
        )

        private val SERVICE_BADGE_AND_PROMO_TOKENS = setOf(
            "88vip专享", "先用后付", "官方立减", "官方补贴", "跨店满减", "极速退款", "晚发必赔", "晚到必赔",
            "价保", "价保服务", "支持价保", "7天无理由", "七天无理由", "7天无理由退货", "退货宝", "运费险",
            "假一赔十", "正品保障", "公益宝贝", "破损包退", "坏果包赔", "过敏包退",
            "211限时达", "京东物流", "京东自营", "白条免息", "白条分期", "以旧换新", "闪电退款", "上门换新", "立即领取",
            "百亿补贴", "多多买菜", "降价提醒", "拼单成功", "极速发货", "顺丰包邮", "坏了包赔",
            "放心吃", "准时宝", "准时达", "骑手已接单", "预计送达", "商家配送", "超时赔付", "免配送费", "会员专属",
            "山姆极速达", "盒马日日鲜", "次日达", "半日达", "小时达", "冷链配送",
            "先鉴别后发货", "逐件查验", "多重鉴别", "得物鉴别", "官方保真", "买手推荐", "达人推荐",
            "品牌特卖", "限时特卖", "唯品快抢", "正品险", "闪电直发", "退换无忧", "买贵必赔",
            "号码保护", "匿名购买", "在线支付", "在线下单"
        )

        private val GENERIC_GOODS_EXACT_PLACEHOLDERS = setOf(
            "无", "无商品", "暂无商品", "未知商品", "默认商品", "待确认", "商品", "订单", "购物", "消费", "网购",
            "商品购买", "购买商品", "在线支付", "在线下单", "在线付款", "线上支付", "线上付款", "线上购物",
            "购物车结算", "合并付款", "合并支付", "待付款订单", "待支付订单", "待确认订单", "商场订单", "平台订单",
            "淘宝", "天猫", "闲鱼", "拼多多", "多多买菜", "京东", "京东商城", "京东自营",
            "美团", "美团外卖", "大众点评", "饿了么", "抖音", "抖音极速版", "抖音商城", "抖音支付",
            "小红书", "得物", "得物app", "毒", "唯品会", "盒马", "盒马鲜生",
            "山姆", "山姆会员商店", "山姆会员店"
        )

        private val GENERIC_GOODS_SHELL_REGEX = Regex(
            "^(?:(?:淘宝|天猫|闲鱼|淘宝闪购|拼多多|多多|多多买菜|京东|京东商城|京东自营|京东到家|京东小时达|美团|美团外卖|美团买菜|美团优选|大众点评|饿了么|抖音|抖音商城|抖音支付|小红书|小红书商城|得物|得物app|毒|唯品会|盒马|盒马鲜生|山姆|山姆会员|山姆会员店|山姆会员商店|山姆极速达|线上购物|网上购物|网络购物|在线购物|网购|电商|平台|商场|商城|超市|便利店|门店|店铺|商家|商户|自营|特卖|闪购|生鲜|百货|外卖|普通|默认|购买|待付款|待支付|待确认|待收货|待发货|已付款|已支付|购物车|合并|多笔)?(?:平台|商城)?(?:订单|商品|订单商品|消费|购物|购买|账单|结算|交易)(?:信息|详情|明细|支付|付款|结算)?|(?:扫码|二维码|快捷|免密|白条|京东|支付宝|微信|银行卡|信用卡|组合|分期|零钱|余额|在线|线上)(?:支付|付款|下单|结算))$",
            RegexOption.IGNORE_CASE
        )

        private val ORDER_NO_PREFIXED_PLACEHOLDER_REGEX = Regex(
            "^(?:商户单号|交易单号|订单编号|订单号|订单号码|物流单号|运单号|快递单号|流水号|单号)[:：\\s]*[A-Za-z0-9_-]*$"
        )

        private val GOODS_SEGMENT_SPLIT_REGEX = Regex("[·•|/,，、;；]+")
        private val BADGE_TOKEN_SPLIT_REGEX = Regex("[\\s·•|/,，、;；]+")
        private val BADGE_OPTIONAL_COUNT_REGEX = Regex("^(?:\\d+天|\\d+小时|\\d+期(?:免息|分期)?|仅剩\\d+件)$")
        private val BRACKETED_PROMO_BADGE_REGEX = Regex("[\\[【]([^\\]】]{1,28})[\\]】]")
        private val TRAILING_PAREN_PROMO_BADGE_REGEX = Regex("\\s*[(（]([^()（）]{1,28})[)）]$")
        private val LEADING_PROMO_BADGE_REGEX = Regex(
            "^(?:88vip专享|先用后付|官方立减|官方补贴|跨店满减|百亿补贴|京东自营|京东物流|211限时达|极速发货|顺丰包邮|山姆极速达|盒马日日鲜|先鉴别后发货|得物鉴别|官方保真|唯品快抢|闪电直发|品牌特卖|限时特卖|买手推荐|达人推荐)(?:[\\s·•|/,，、\\-—:：]+)",
            RegexOption.IGNORE_CASE
        )
        private val TRAILING_PROMO_BADGE_REGEX = Regex(
            "(?:[\\s·•|/,，、\\-—]+)(?:88vip专享|先用后付|官方立减|官方补贴|跨店满减|极速退款|晚发必赔|晚到必赔|价保|(?:\\d+|七|三十)?天?(?:价保|保价)(?:服务|保障)?|7天无理由(?:退货|退换)?|七天无理由(?:退货|退换)?|退货宝|运费险|假一赔十|正品保障|公益宝贝|破损包退|坏果包赔|过敏包退|211限时达|京东物流|京东自营|白条(?:\\d*期)?(?:免息|分期)|以旧换新|闪电退款|上门换新|百亿补贴|降价提醒|极速发货|顺丰包邮|坏了包赔|放心吃|准时宝|准时达|超时赔付|免配送费|会员专属|山姆极速达|盒马日日鲜|次日达|半日达|小时达|冷链配送|先鉴别后发货|逐件查验|多重鉴别|得物鉴别|官方保真|买手推荐|达人推荐|品牌特卖|限时特卖|唯品快抢|正品险|闪电直发|退换无忧|买贵必赔)$",
            RegexOption.IGNORE_CASE
        )

        private val MARKETING_SHORT_CTA_BUTTONS = listOf(
            "立即查看", "立即使用", "立即抢购", "去使用", "点击查看", "查看权益", "继续购物"
        )

        private val WEBVIEW_CHROME_ONLY_WORDS = setOf(
            "返回", "关闭", "更多", "分享", "刷新", "投诉",
            "账单详情", "交易详情", "收支详情", "转账详情", "收款详情", "退款详情", "订单详情",
            "微信支付", "支付宝", "全部账单",
            "下拉查看封面", "关闭小程序", "退出小程序", "小程序菜单", "更多选项", "更多菜单", "菜单",
            "红包详情", "口令红包", "支付宝红包", "qq红包", "红包记录", "红包", "···", "..."
        )

        private val CASHIER_PACKAGES = setOf(
            PKG_ALIPAY.lowercase(Locale.ROOT),
            PKG_WECHAT,
            PKG_TAOBAO,
            "com.unionpay",
            "com.tmall.wireless",
            "com.taobao.idlefish",
            "com.jd.jrapp",
            "com.sankuai.meituan",
            "com.sankuai.meituan.takeoutnew",
            "com.dianping.v1",
            "me.ele",
            "com.xunmeng.pinduoduo",
            "com.jingdong.app.mall",
            "com.ss.android.ugc.aweme",
            "com.ss.android.ugc.aweme.lite",
            "com.xingin.xhs",
            "com.shizhuang.duapp",
            "com.achievo.vipshop",
            "com.wudaokou.hippo",
            "cn.samsclub.app"
        )

        private val CASHIER_STRONG_ACTION_ANCHORS = listOf(
            "确认付款", "立即付款", "确认支付", "请输入支付密码", "输入支付密码",
            "使用密码", "使用指纹", "使用面容", "密码支付", "验证密码", "刷脸验证", "验证面容",
            "指纹支付", "面容支付", "验证指纹", "刷脸支付", "指纹验证", "面容验证",
            "确认交易", "立即免密支付", "免密支付", "安全支付"
        )

        private val CASHIER_AUTH_OR_POPUP_ANCHORS = listOf(
            "请输入支付密码", "输入支付密码", "使用密码", "使用指纹", "使用面容",
            "密码支付", "验证密码", "刷脸验证", "验证面容",
            "指纹支付", "面容支付", "验证指纹", "刷脸支付",
            "指纹验证", "面容验证", "付款详情", "支付渠道说明",
            "确认付款", "立即付款", "确认支付", "免密支付", "立即免密支付", "安全支付", "扣款方式"
        )

        private val CASHIER_SOFT_ANCHORS = listOf(
            "立即支付", "付款方式", "支付方式", "选择付款方式", "扣款方式", "付款详情"
        )

        private val STAGE0_CHECKOUT_TRIGGERS = listOf(
            "提交订单", "确认订单", "确认下单", "去支付", "去付款", "立即支付", "立即付款",
            "待付款", "立即下单", "0元下单", "使用e卡支付"
        )

        private val HARD_SHOPPING_CART_OR_PRODUCT_BLOCKERS = listOf(
            "加入购物车", "立即购买", "去结算"
        )

        private val EXPLICIT_VIEW_ORDER_DETAIL_PHRASES = listOf(
            "点击去查看订单详情", "点击查看订单详情", "去查看订单详情", "查看订单详情", "去查看订单"
        )

        private val STANDALONE_CART_ICON_REGEX = Regex("^购物车\\s*[(（]?\\d+[)）]?$")

        private val EXPLICIT_FAILURE_OR_CANCEL_MARKERS = listOf(
            "支付失败", "付款失败", "交易失败", "扣款失败", "交易关闭", "订单已取消", "已取消", "已关闭"
        )

        private val EXPLICIT_UNPAID_OR_FAILED_MARKERS = listOf(
            "待付款", "等待买家付款", "待支付", "等待付款",
            "支付失败", "付款失败", "交易失败", "扣款失败",
            "交易关闭", "订单已取消", "已取消",
            "继续支付", "重新支付"
        )

        private val COMPLETION_FORBIDDEN_MARKERS = listOf(
            "待付款", "等待买家付款", "待支付", "等待付款",
            "去支付", "去付款", "立即支付", "立即付款", "确认付款", "确认支付",
            "提交订单", "确认订单",
            "支付失败", "付款失败", "交易失败", "扣款失败",
            "交易关闭", "订单已取消", "已取消",
            "继续支付", "重新支付", "请输入支付密码", "输入支付密码",
            "加入购物车", "立即购买", "去结算"
        )

        private val COMPLETION_PAY_SUCCESS_PHRASES = listOf(
            "付款成功", "支付成功", "交易成功", "免密支付成功", "扣款成功", "支付完成", "付款完成"
        )

        private val COMPLETION_FULFILLMENT_KEYWORDS = listOf(
            "买家已付款", "已付款",
            "等待商家接单", "待商家接单", "商家接单中", "等待接单",
            "商家已接单", "商家备餐中", "正在备餐", "备餐中", "正在出餐", "商家已出餐",
            "等待骑手接单", "待骑手接单", "等待骑士接单", "待骑士接单",
            "骑士已接单", "骑手已接单", "骑士正赶往商家", "骑士赶往商家", "骑手正赶往商家", "骑手赶往商家",
            "骑士到店", "骑士已到店", "骑手已到店", "骑手到店",
            "骑士取餐中", "骑手取餐中", "骑士已取餐", "骑手已取餐",
            "骑士配送中", "骑手配送中", "正在配送", "拼单成功"
        )

        private val VIEW_ORDER_PAY_RESULT_COMPANIONS = listOf(
            "返回首页", "回到首页", "继续逛逛", "返回淘宝",
            "返回闪购", "回到闪购", "继续点餐", "再逛一逛", "去逛逛",
            "下单完成", "订单已提交", "已下单", "淘宝闪购"
        )

        private val VIEW_ORDER_TAKEOUT_COMPANIONS = listOf(
            "催单", "联系商家", "联系骑士", "联系骑手", "修改地址"
        )

        private val DIAGNOSTIC_STRONG_CUES = listOf(
            "付款成功", "支付成功", "下单成功", "确认付款", "立即付款", "确认支付", "立即支付",
            "请输入支付密码", "使用密码", "付款金额", "支付金额", "支付渠道说明",
            "淘宝闪购", "等待商家接单", "待商家接单", "商家已接单", "商家备餐中",
            "骑士", "骑手", "预计送达", "查看订单", "订单详情", "实付", "实付款",
            "点击去查看订单详情", "查看订单详情", "去查看订单",
            "扣款方式", "付款方式", "花呗", "支付宝支付", "免密支付",
            "领取成功", "已存入余额", "已存入支付宝余额", "已存入余额宝", "查看红包记录",
            "收到的红包已存入余额", "已存入qq钱包"
        )

        private val CASHIER_PAY_BUTTON_AMOUNT_REGEX = Regex(
            "(?:付款金额|支付金额|在线支付|在线付款|确认付款|立即付款|确认支付|立即支付|去付款|去支付|提交订单|应付金额|应付|需付)(?:金额)?(?:为|：|:|\\s)*((?:US\\$|HK\\$|NT\\$|S\\$|A\\$|C\\$|JP¥|USD|EUR|GBP|HKD|JPY|SGD|CNY|RMB|[¥￥$€£₩])?\\s*[0-9]+(?:,[0-9]{3})*(?:\\.[0-9]{1,2})?(?!\\s*(?:件|笔|单|次|个|份|盒|杯|瓶|袋|包|人|天|小时|分钟|秒|年|月|日|号))\\s*(?:元|美元|USD|EUR|GBP|CNY|RMB)?)",
            RegexOption.IGNORE_CASE
        )

        private val CHECKOUT_QUOTA_NOISE_REGEX = Regex("(?:可用额度|剩余额度|信用额度|当前额度|授信额度)")

        private val SUMMARY_DISCOUNT_LABEL_REGEX = Regex("(?:已优惠|共优惠|总优惠|优惠合计|共减|已减|共省|已省|立省)")

        private val EXPLICIT_DISCOUNT_KEYWORD_REGEX = Regex(
            "(?:支付优惠|优惠金额|商家优惠|平台优惠|店铺优惠|优惠|官方立减|店铺立减|立减金|立减|红包抵扣|红包优惠|支付宝红包|美团红包|神券|消费券|代金券|优惠券|商家券|消费金(?!额)|花呗金|体验金|鼓励金|淘金币|京豆|跨店满减|满减|抵扣|减免|补贴|直降|福利金抵|(?<!不)可抵)"
        )

        private val DISCOUNT_NON_DISCOUNT_EXCLUSION_REGEX = Regex(
            "(?:余额|额度|配送费|打包费|餐盒费|餐具费|运费|手续费|服务费|汇率|积分|京东\\s*E卡|京东礼品卡|礼品卡和领货码|礼品卡|(?<![A-Za-z])E卡)",
            RegexOption.IGNORE_CASE
        )

        private val STORED_GIFT_CARD_LABEL_REGEX = Regex(
            "(?:京东\\s*E卡|京东礼品卡|礼品卡和领货码|礼品卡|(?<![A-Za-z])E卡)",
            RegexOption.IGNORE_CASE
        )

        private val STORED_GIFT_CARD_ECARD_EXACT_REGEX = Regex(
            "^(?:京东\\s*)?E卡(?:支付)?$",
            RegexOption.IGNORE_CASE
        )

        private val STORED_GIFT_CARD_INACTIVE_REGEX = Regex(
            "(?:无可用|暂无可用|不可用|未选|未使用|0\\s*张可用|去绑定|去购买|去充值|购买礼品卡|绑定新卡)"
        )

        private val STORED_GIFT_CARD_PROMO_OR_NON_DEDUCT_REGEX = Regex(
            "(?:充值|购买|买卡|办卡|领卡|开通|赠送|送\\s*\\d|返\\s*\\d|满\\s*[0-9.]+\\s*减|最高|立减|优惠券|代金券|活动|攻略|说明|介绍|常见问题)"
        )

        private val STORED_GIFT_CARD_BALANCE_CLAUSE_REGEX = Regex(
            "(?:可用余额|剩余余额|当前余额|卡内余额|卡余额|卡上余额|剩余金额|余额)(?:为|：|:|\\s)*[+-]?\\s*(?:[¥￥$]|CNY|RMB|人民币)?\\s*[0-9]+(?:,[0-9]{3})*(?:\\.[0-9]{1,2})?\\s*元?",
            RegexOption.IGNORE_CASE
        )

        private val STORED_GIFT_CARD_COUNT_CLAUSE_REGEX = Regex(
            "(?:已选|使用|可用)?\\s*\\d+\\s*张(?:可用)?"
        )

        private val STORED_GIFT_CARD_NEXT_LINE_EXCLUSION_REGEX = Regex(
            "(?:实付|合计|总计|小计|应付|需付|在线支付|立即下单|提交订单|确认订单|去支付|去付款|商品总价|商品金额|订单金额|原价|配送费|打包费|餐盒费|餐具费|运费|优惠|立减|满减|红包|京豆|淘金币|余额|额度)"
        )

        private val STORED_GIFT_CARD_COUNT_UNIT_CHARS = setOf('张', '份', '个', '笔', '次', '件', '期')

        private val STORED_GIFT_CARD_EXACT_LABELS = setOf(
            "京东e卡", "京东礼品卡", "礼品卡和领货码", "礼品卡", "e卡"
        )

        private val STORED_GIFT_CARD_ACCOUNT_NAME_KEYWORDS = listOf(
            "京东E卡", "京东礼品卡", "礼品卡", "E卡"
        )

        private val GENERIC_ONLINE_PAYMENT_METHODS = setOf(
            "在线支付", "在线付款", "线上支付", "线上付款", "京东支付", "组合支付"
        )

        private val EXPLICIT_ZERO_CASH_PAYMENT_REGEX = Regex(
            "(?:实付款?|合计实付|商品实付|实付金额|实付总额|实际付款|在线支付|在线付款|应付金额|应付|需付|还需支付|合计|总计|支付金额|付款金额)(?:金额)?(?:为|：|:|\\s)*(?:[¥￥$]|CNY|RMB|人民币)?\\s*0(?:\\.0{1,2})?(?![0-9.])\\s*元?|^(?:[¥￥]?0(?:\\.0{1,2})?元?\\s*下单|0元下单)(?:\\s*[>›＞])?$",
            RegexOption.IGNORE_CASE
        )

        private val ZERO_ONLY_AMOUNT_VALUE_REGEX = Regex(
            "^[+-]?(?:US\\$|HK\\$|NT\\$|S\\$|A\\$|C\\$|JP¥|USD|EUR|GBP|HKD|JPY|SGD|CNY|RMB|[¥￥$€£₩])?[+-]?0(?:\\.0{1,2})?(?:元|CNY|RMB|USD|EUR|GBP)?$",
            RegexOption.IGNORE_CASE
        )

        private val DISCOUNT_PROMO_OR_INACTIVE_EXCLUSION_REGEX = Regex(
            "(?:无可用|暂无优惠|未使用|未选|不可用|去领|点击领|立即领|查看优惠|优惠详情|最高补贴|最高立减|最高可省|最高优惠|以旧换新|本单可享|满减活动)"
        )

        private val INACTIVE_DISCOUNT_SELECTOR_FIELD_EXCLUSION_REGEX = Regex(
            "(?:无可用|暂无优惠|未使用|未选|不可用|^(?:去)?(?:使用|选择|可用)优惠$|去领|点击领|立即领|查看优惠|优惠详情|享优惠)"
        )

        private val DISCOUNT_INACTIVE_SELECTOR_WITHOUT_SIGN_REGEX = Regex(
            "(?:^(?:去)?(?:使用|选择|可用)优惠$|享优惠)"
        )

        private val DISCOUNT_NEXT_LINE_PAYMENT_EXCLUSION_REGEX = Regex(
            "(?:实付|合计|总计|小计|应付|需付|支付|付款|去支付|立即支付|确认付款|商品金额|订单金额|原价|待付|最高补贴|以旧换新)"
        )

        private val DISCOUNT_CHANNEL_CUE_REGEX = Regex(
            "(?:银行|卡|微信|支付宝|花呗|白条)"
        )

        private val LABEL_ONLY_DISCOUNT_WORDS = setOf(
            "优惠", "支付优惠", "优惠金额", "商家优惠", "平台优惠", "店铺优惠",
            "立减", "官方立减", "店铺立减", "立减金", "微信立减金",
            "红包", "支付宝红包", "美团红包", "红包抵扣", "红包优惠", "花呗金"
        )

        private val CASHIER_PAYMENT_QUOTA_PAREN_STRIP_REGEX = Regex(
            "\\s*[(（][^()（）]*(?:余额|剩余|可用|额度|优先|推荐|免密|默认|限额|立减|优惠)[^()（）]*[)）]"
        )

        private val CASHIER_PAYMENT_TRAILING_NOISE_REGEX = Regex(
            "\\s*(?:优先使用|推荐|默认|免密支付|快捷支付|更换|切换|>|›|＞)+$"
        )

        private val CASHIER_PAYMENT_PROMO_EXCLUSION_REGEX = Regex(
            "(?:开通|办卡|申请|办理|立减|满减|随机减|优惠券|领券|领红包|福利金|体验金|红包抵扣|支付优惠)"
        )

        private val CASHIER_PAYMENT_PLACEHOLDERS = setOf(
            "更换", "切换", "选择", "更多", "修改", ">", "›", "＞"
        )

        private val CASHIER_EXTENDED_PAYMENT_METHOD_REGEX = Regex(
            "^(?:京东[Ee]卡|京东礼品卡|京东小金库|京东白条|蚂蚁花呗|花呗支付|花呗|网商银行|余额宝|余利宝|支付宝余额|账户余额|微信零钱|零钱通|零钱|微众银行|[\\u4e00-\\u9fa5]{2,8}银行)(?:储蓄卡|借记卡|信用卡|快捷支付|支付)?(?:\\s*[(（](?:尾号)?\\d{4}[)）])?$"
        )

        private val CASHIER_CHANNEL_TAIL4_REGEX = Regex(
            "(?:尾号\\s*[(（]\\s*(\\d{4})\\s*[)）]|^[(（]\\s*(?:尾号)?\\s*(\\d{4})\\s*[)）]$)"
        )

        private val STANDALONE_CARD_LAST4_LINE_REGEX = Regex(
            "^[(（]\\s*(?:尾号)?(\\d{4})\\s*[)）]$"
        )

        private val ALIPAY_FAMILY_METHOD_CUES = listOf(
            "花呗", "余额宝", "余利宝", "支付宝", "网商银行"
        )

        private val WECHAT_FAMILY_METHOD_CUES = listOf(
            "零钱", "零钱通", "微信"
        )

        private val PLATFORM_SHELL_MERCHANTS = setOf(
            "拼多多平台商户", "上海寻梦信息技术有限公司", "寻梦信息技术", "拼多多",
            "淘宝平台商户", "天猫平台商户", "闲鱼平台商户", "淘宝网", "浙江淘宝网络有限公司", "浙江天猫技术有限公司", "淘宝", "天猫",
            "京东平台商户", "京东商城", "北京京东世纪信息技术有限公司", "网银在线", "京东",
            "美团平台商户", "大众点评平台商户", "北京三快在线科技有限公司", "三快在线", "美团", "美团外卖",
            "上海拉扎斯信息科技有限公司", "拉扎斯", "饿了么",
            "抖音支付", "抖音商城", "抖音极速版", "武汉合众易宝科技有限公司", "合众易宝",
            "小红书平台商户", "小红书商城", "行吟信息科技(上海)有限公司", "小红书",
            "得物平台商户", "得物app", "上海识装信息科技有限公司", "得物",
            "唯品会平台商户", "广州唯品会电子商务有限公司", "唯品会(中国)有限公司", "唯品会",
            "盒马平台商户", "上海盒马网络科技有限公司", "盒马鲜生", "盒马",
            "山姆平台商户", "山姆会员商店", "山姆会员店", "沃尔玛(中国)投资有限公司", "山姆"
        )

        private val PLATFORM_SHELL_SUBSTRINGS = listOf(
            "平台商户", "寻梦信息技术", "三快在线", "拉扎斯", "合众易宝", "网银在线",
            "浙江淘宝网络", "浙江天猫技术", "京东世纪信息",
            "行吟信息科技", "识装信息科技", "唯品会电子商务", "盒马网络科技"
        )

        private val PLATFORM_GOODS_PREFIX_REGEX = Regex(
            "^(?:拼多多平台商户|拼多多平台订单|拼多多订单|拼多多|淘宝网|淘宝平台订单|淘宝平台商户|淘宝订单|淘宝|天猫平台订单|天猫平台商户|天猫订单|天猫|闲鱼平台订单|闲鱼平台商户|闲鱼订单|闲鱼|京东平台订单|京东平台商户|京东商城订单|京东订单|京东|美团外卖订单|美团外卖|美团平台订单|美团订单|美团|大众点评平台订单|大众点评订单|大众点评|饿了么外卖订单|饿了么外卖|饿了么订单|饿了么|抖音商城订单|抖音极速版订单|抖音订单|抖音支付|抖音极速版|抖音|小红书平台订单|小红书平台商户|小红书商城订单|小红书商城|小红书订单|小红书|得物平台订单|得物平台商户|得物app订单|得物订单|得物app|得物|唯品会平台订单|唯品会平台商户|唯品会订单|唯品会|盒马鲜生订单|盒马鲜生|盒马平台订单|盒马平台商户|盒马订单|盒马|山姆会员商店订单|山姆会员商店|山姆会员店|山姆平台订单|山姆订单|山姆)(?:\\s*[-—:：/·|]\\s*|\\s+)",
            RegexOption.IGNORE_CASE
        )

        private val PLATFORM_GOODS_ORDER_ID_PREFIX_REGEX = Regex(
            "^(?:(?:商户单号|交易单号|订单编号|订单号|单号)\\s*[:：]?\\s*[A-Za-z0-9_-]{6,}(?:\\s*[-—:：/·|]\\s*|\\s+|$)|[A-Za-z0-9_-]{8,}(?:\\s*[-—:：/·|]\\s*|\\s+))"
        )

        private val PLATFORM_GOODS_EMBEDDED_ORDER_ID_REGEX = Regex(
            "\\s*[-—:：/·|]\\s*(?:订单编号|订单号|单号)?[:：]?\\s*[0-9]{8,}(?:\\s*[-—:：/·|]\\s*|\\s+)"
        )

        private val SHOP_NAME_FROM_GOODS_REGEX = Regex(
            "^([^\\s,，;；/·|-]{2,26}?(?:(?:旗舰店|专卖店|专营店|官方店|自营店|自营|大药房|便利店|餐饮店|超市|专柜|门店|店)(?:[(（][^()（）]{1,16}[)）])?|[(（][^()（）]{1,16}店[)）]))(?:\\s*[-—·|/]\\s*|\\s+|$)"
        )
    }
}
