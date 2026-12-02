package com.yubrae.app.capture

import com.yubrae.app.core.contract.ParsedBillDraft
import com.yubrae.app.core.contract.RecordTransactionRequest
import com.yubrae.app.core.model.CurrencyCatalog
import com.yubrae.app.core.model.MoneyAmount
import com.yubrae.app.data.db.AccountEntity
import com.yubrae.app.data.db.CaptureChannel
import com.yubrae.app.data.db.CategoryEntity
import com.yubrae.app.data.db.RawCaptureLogEntity
import com.yubrae.app.data.db.TagTextCodec
import com.yubrae.app.data.db.TransactionEntity
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.util.Locale
import kotlin.math.abs

private val TRAILING_MASKED_MERCHANT_SUFFIX_REGEX =
    Regex("(?:\\s*[（(][^()（）]*[*＊][^()（）]*[）)])+\\s*$")

private val BANK_ISSUER_SHELL_REGEX = Regex(
    "^(?:中国)?[\\u4e00-\\u9fa5]{2,8}(?:银行|信用社|农信社)(?:信用卡|储蓄卡|借记卡|贷记卡|信用卡中心|账单|通知|电子银行)?$|^(?:工行|农行|中行|建行|交行|招行|浦发|中信|兴业|光大|民生|广发|平安|华夏|邮储)(?:信用卡|储蓄卡|借记卡|银行)?$"
)

private val RED_PACKET_SEGMENT_SPLIT_REGEX = Regex("[\\n\\r|·,，;；]+")
private val RED_PACKET_FROM_SENDER_REGEX =
    Regex("来自\\s*([^\\s|·,，;；:：]{1,24}?)\\s*的(?:微信)?(?:拼手气|专属|拜年|普通)?红包")
private val RED_PACKET_OWNER_PREFIX_REGEX =
    Regex("^(.{1,24}?)\\s*(?:发出)?的(?:微信)?(?:拼手气|专属|拜年|普通)?红包$")
private val RED_PACKET_SENDER_LEADING_VERB_REGEX = Regex("^(?:来自|收到|领取)\\s*")
private val PURE_NUMBER_REGEX = Regex("^\\d+(?:\\.\\d+)?$")
private val GROUP_RP_FINISHED_SUMMARY_REGEX =
    Regex("(\\d+)个红包[，,\\s]*(\\d+(?:\\.\\d+)?(?:秒|分钟|分|小时)被抢光)")
private val GROUP_RP_IN_PROGRESS_REGEX =
    Regex("(?:已领取|领取)\\s*\\d+\\s*/\\s*\\d+\\s*个")
private val GROUP_RP_CLAIM_DECIMAL_AMOUNT_REGEX =
    Regex("^(?:[¥￥]\\s*)?(\\d+\\.\\d{1,2})\\s*元?$")
private val GROUP_RP_CLAIM_YUAN_AMOUNT_REGEX =
    Regex("^(?:[¥￥]\\s*)?(\\d+(?:\\.\\d{1,2})?)\\s*元$")
private val GROUP_RP_TIME_ONLY_LINE_REGEX =
    Regex("^(?:(?:昨天|今天)\\s*)?\\d{1,2}:\\d{2}(?::\\d{2})?$")
private val GROUP_RP_DATE_TIME_LINE_REGEX =
    Regex("^\\d{1,2}[-/.月]\\d{1,2}日?\\s*\\d{1,2}:\\d{2}(?::\\d{2})?$")
private val GROUP_RP_CLAIM_UI_WORDS = setOf(
    "手气最佳",
    "回复表情到聊天",
    "查看零钱明细",
    "查看红包记录",
    "红包记录",
    "查看领取详情",
    "已存入零钱",
    "已存入零钱，可直接消费",
    "已存入零钱，可直接用于消费",
    "已存入零钱通",
    "未领取的红包，将于24小时后发起退款"
)
private val RED_PACKET_SENDER_EXCLUSIONS = setOf(
    "微信", "我", "本人", "自己", "他", "她", "ta", "对方", "朋友", "好友",
    "群", "群里", "未领取", "已领取", "收到", "发出", "一个", "1个", "来自", "该红包", "查看"
)

internal fun isRedPacketHintText(vararg texts: String): Boolean =
    texts.any { it.contains("红包", ignoreCase = true) }

internal fun extractRedPacketSender(vararg texts: String): String {
    for (text in texts) {
        if (text.isBlank() || !text.contains("红包")) continue
        val segments = text.split(RED_PACKET_SEGMENT_SPLIT_REGEX)
        for (rawSegment in segments) {
            val segment = rawSegment.trim()
            if (segment.isEmpty() || !segment.contains("红包")) continue
            RED_PACKET_FROM_SENDER_REGEX.find(segment)?.groupValues?.getOrNull(1)?.trim()?.let { candidate ->
                if (isValidRedPacketSender(candidate)) return candidate
            }
            RED_PACKET_OWNER_PREFIX_REGEX.matchEntire(segment)?.groupValues?.getOrNull(1)?.trim()?.let { rawCandidate ->
                val candidate = RED_PACKET_SENDER_LEADING_VERB_REGEX.replace(rawCandidate, "").trim()
                if (isValidRedPacketSender(candidate)) return candidate
            }
        }
    }
    return ""
}

private data class GroupRedPacketIdentity(
    val finishedSummary: String,
    val isInProgress: Boolean,
    val bestLuckWinner: Pair<String, Long>?,
    val claimers: Set<Pair<String, Long>>
)

private fun parseGroupRedPacketClaimAmountMicros(line: String): Long? {
    val trimmed = line.trim()
    val match = GROUP_RP_CLAIM_DECIMAL_AMOUNT_REGEX.matchEntire(trimmed)
        ?: GROUP_RP_CLAIM_YUAN_AMOUNT_REGEX.matchEntire(trimmed)
        ?: return null
    val numText = match.groupValues.getOrNull(1)?.trim().orEmpty()
    val micros = MoneyAmount.parseToMicros(numText) ?: return null
    return micros.takeIf { it > 0L }
}

private fun isGroupRedPacketTimeLine(line: String): Boolean {
    val trimmed = line.trim()
    return GROUP_RP_TIME_ONLY_LINE_REGEX.matches(trimmed) ||
        GROUP_RP_DATE_TIME_LINE_REGEX.matches(trimmed)
}

private fun isValidGroupRedPacketClaimerName(line: String): Boolean {
    val trimmed = line.trim()
    if (trimmed.isEmpty()) return false
    if (trimmed in GROUP_RP_CLAIM_UI_WORDS) return false
    if (trimmed.contains("已存入零钱") ||
        trimmed.contains("回复表情到聊天") ||
        trimmed.contains("查看零钱明细")
    ) {
        return false
    }
    if (GROUP_RP_FINISHED_SUMMARY_REGEX.containsMatchIn(trimmed) ||
        GROUP_RP_IN_PROGRESS_REGEX.containsMatchIn(trimmed)
    ) {
        return false
    }
    if (isGroupRedPacketTimeLine(trimmed)) return false
    if (parseGroupRedPacketClaimAmountMicros(trimmed) != null) return false
    return true
}

private fun parseGroupRedPacketIdentity(rawText: String): GroupRedPacketIdentity {
    if (rawText.isBlank()) {
        return GroupRedPacketIdentity(
            finishedSummary = "",
            isInProgress = false,
            bestLuckWinner = null,
            claimers = emptySet()
        )
    }
    val finishedMatch = GROUP_RP_FINISHED_SUMMARY_REGEX.find(rawText)
    val finishedSummary = if (finishedMatch != null) {
        "${finishedMatch.groupValues[1]}|${finishedMatch.groupValues[2]}"
    } else {
        ""
    }
    val isInProgress = finishedSummary.isBlank() && GROUP_RP_IN_PROGRESS_REGEX.containsMatchIn(rawText)

    val lines = rawText.lineSequence()
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .toList()
    val headerLimit = minOf(12, lines.size)
    var boundaryIdx = -1
    for (idx in 0 until headerLimit) {
        val line = lines[idx]
        if (GROUP_RP_FINISHED_SUMMARY_REGEX.containsMatchIn(line) ||
            GROUP_RP_IN_PROGRESS_REGEX.containsMatchIn(line) ||
            line.contains("已存入零钱") ||
            line.contains("回复表情到聊天")
        ) {
            boundaryIdx = idx
        }
    }
    if (boundaryIdx < 0 || boundaryIdx + 1 >= lines.size) {
        return GroupRedPacketIdentity(
            finishedSummary = finishedSummary,
            isInProgress = isInProgress,
            bestLuckWinner = null,
            claimers = emptySet()
        )
    }

    val claimers = LinkedHashSet<Pair<String, Long>>()
    var bestLuckWinner: Pair<String, Long>? = null
    for (idx in (boundaryIdx + 1) until lines.size) {
        val amountMicros = parseGroupRedPacketClaimAmountMicros(lines[idx]) ?: continue
        val prev1Idx = idx - 1
        val prev2Idx = idx - 2
        val rawName = when {
            prev1Idx > boundaryIdx && isValidGroupRedPacketClaimerName(lines[prev1Idx]) -> lines[prev1Idx]
            prev1Idx > boundaryIdx &&
                isGroupRedPacketTimeLine(lines[prev1Idx]) &&
                prev2Idx > boundaryIdx &&
                isValidGroupRedPacketClaimerName(lines[prev2Idx]) -> lines[prev2Idx]
            else -> continue
        }
        val normalizedName = rawName.trim().lowercase(Locale.ROOT)
        val next1 = lines.getOrNull(idx + 1)
        val next2 = lines.getOrNull(idx + 2)
        val isBestLuck = next1 == "手气最佳" ||
            (next1 != null && parseGroupRedPacketClaimAmountMicros(next1) == null && next2 == "手气最佳")
        val entry = normalizedName to amountMicros
        claimers.add(entry)
        if (isBestLuck) {
            bestLuckWinner = entry
        }
    }

    return GroupRedPacketIdentity(
        finishedSummary = finishedSummary,
        isInProgress = isInProgress,
        bestLuckWinner = bestLuckWinner,
        claimers = claimers
    )
}

/**
 * 检测两条群红包明细截图是否明确属于不同群红包（不同抢光耗时、不同手气最佳或领取人完全无交集）。
 */
internal fun hasConflictingGroupRedPacketDetail(
    existingRawText: String,
    incomingRawText: String
): Boolean {
    val a = parseGroupRedPacketIdentity(existingRawText)
    val b = parseGroupRedPacketIdentity(incomingRawText)

    if (a.isInProgress || b.isInProgress) return false
    if (a.finishedSummary.isBlank() && b.finishedSummary.isBlank() &&
        (a.claimers.size < 2 || b.claimers.size < 2)
    ) {
        return false
    }
    if (a.finishedSummary.isNotBlank() && b.finishedSummary.isNotBlank() &&
        a.finishedSummary != b.finishedSummary
    ) {
        return true
    }
    if (a.bestLuckWinner != null && b.bestLuckWinner != null &&
        a.bestLuckWinner != b.bestLuckWinner
    ) {
        return true
    }
    if (a.finishedSummary.isNotBlank() && b.finishedSummary.isNotBlank() &&
        a.claimers.size >= 2 && b.claimers.size >= 2 &&
        (a.claimers intersect b.claimers).isEmpty()
    ) {
        return true
    }
    return false
}

private fun isValidRedPacketSender(candidate: String): Boolean {
    val trimmed = candidate.trim()
    if (trimmed.isEmpty() || trimmed.length > 24) return false
    val lower = trimmed.lowercase(Locale.ROOT)
    if (lower in RED_PACKET_SENDER_EXCLUSIONS) return false
    if (PURE_NUMBER_REGEX.matches(trimmed)) return false
    if (trimmed.contains("未领取") ||
        trimmed.contains("已领取") ||
        trimmed.contains("红包") ||
        trimmed.contains("退还") ||
        trimmed.contains("退款") ||
        trimmed.contains("零钱") ||
        trimmed.contains("查看") ||
        trimmed.contains("记录") ||
        trimmed.contains("¥") ||
        trimmed.contains("￥") ||
        trimmed.contains("共")
    ) {
        return false
    }
    return trimmed.any { it.isLetterOrDigit() }
}

internal fun hasMaskedMerchantSuffix(raw: String): Boolean =
    TRAILING_MASKED_MERCHANT_SUFFIX_REGEX.containsMatchIn(raw.trim())

internal fun normalizeMerchantForMatch(raw: String): String {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return ""
    val stripped = TRAILING_MASKED_MERCHANT_SUFFIX_REGEX.replace(trimmed, "").trim()
    return (if (stripped.isNotEmpty()) stripped else trimmed).lowercase(Locale.ROOT)
}

internal fun isBankIssuerShellMerchant(raw: String): Boolean {
    val norm = normalizeMerchantForMatch(raw)
    return norm.isNotBlank() && BANK_ISSUER_SHELL_REGEX.matches(norm)
}

data class DedupMatch(
    val existingTransaction: TransactionEntity,
    val mergedRequest: RecordTransactionRequest,
    val reason: String
)

/**
 * 60 秒时间窗口跨渠道去重与信息融合引擎（纯 JVM 可测）。
 * 典型场景：微信/支付宝通知（含商户、无卡尾号） + 银行短信（含卡尾号6688与实际/折算人民币扣款额）自动融合。
 */
class CaptureDeduplicator(
    private val windowMillis: Long = DEFAULT_WINDOW_MILLIS,
    private val fxToleranceBps: Int = DEFAULT_FX_TOLERANCE_BPS
) {

    fun findMatchAndMerge(
        incomingDraft: ParsedBillDraft,
        incomingChannel: String,
        incomingSourcePackage: String,
        incomingRawText: String,
        recentTransactions: List<TransactionEntity>,
        recentLogsByTxId: Map<Long, RawCaptureLogEntity> = emptyMap(),
        accountsById: Map<Long, AccountEntity> = emptyMap(),
        categoriesById: Map<Long, CategoryEntity> = emptyMap(),
        rateResolver: (fromCurrency: String, toCurrency: String) -> Long = ::fallbackCrossRateMicros,
        customWindowMillis: Long = windowMillis,
        allowPlatformShellMerge: Boolean = false
    ): DedupMatch? {
        val effectiveWindowMillis = maxOf(0L, customWindowMillis)
        val candidates = recentTransactions
            .asSequence()
            .filter { tx ->
                tx.type == incomingDraft.type &&
                    abs(tx.timestamp - incomingDraft.timestamp) <= effectiveWindowMillis
            }
            .sortedBy { abs(it.timestamp - incomingDraft.timestamp) }
            .toList()

        for (tx in candidates) {
            val existingLog = recentLogsByTxId[tx.id]
            if (!isEligibleChannelPair(
                    existing = tx,
                    existingLog = existingLog,
                    incomingDraft = incomingDraft,
                    incomingChannel = incomingChannel,
                    incomingSourcePackage = incomingSourcePackage,
                    incomingRawText = incomingRawText,
                    allowPlatformShellMerge = allowPlatformShellMerge
                )
            ) {
                continue
            }
            val isRedPacket = isRedPacketHintText(
                tx.merchant,
                tx.note,
                incomingDraft.merchant,
                incomingDraft.note,
                incomingDraft.categoryName,
                incomingRawText
            )
            if (!isAmountMatching(tx, incomingDraft, rateResolver, isRedPacket = isRedPacket)) {
                continue
            }

            val merged = buildMergedRequest(
                existing = tx,
                existingLog = existingLog,
                incomingDraft = incomingDraft,
                incomingSourcePackage = incomingSourcePackage,
                accountsById = accountsById,
                categoriesById = categoriesById
            )
            val reason = buildString {
                append("与 ${tx.sourceType} 交易 #${tx.id} 在 ${effectiveWindowMillis / 1000}s 窗口内融合")
                if (merged.accountId != tx.accountId) append("（补全账户#${merged.accountId}）")
                if (merged.merchant != tx.merchant && merged.merchant.isNotBlank()) append("（补全商户:${merged.merchant}）")
                if (merged.origCurrency != tx.origCurrency || merged.manualAccountAmountMicros != null) {
                    append("（融合外币与实际折算扣款）")
                }
            }
            return DedupMatch(
                existingTransaction = tx,
                mergedRequest = merged,
                reason = reason
            )
        }
        return null
    }

    private fun isEligibleChannelPair(
        existing: TransactionEntity,
        existingLog: RawCaptureLogEntity?,
        incomingDraft: ParsedBillDraft,
        incomingChannel: String,
        incomingSourcePackage: String,
        incomingRawText: String,
        allowPlatformShellMerge: Boolean
    ): Boolean {
        if (hasConflictingOrderNo(existing, existingLog, incomingDraft, incomingSourcePackage)) {
            return false
        }

        val existingPkg = existingLog?.sourcePackage.orEmpty()
        val isDifferentChannel = !existing.sourceType.equals(incomingChannel, ignoreCase = true)
        val isDifferentPackage = existingPkg.isNotBlank() &&
            incomingSourcePackage.isNotBlank() &&
            !existingPkg.equals(incomingSourcePackage, ignoreCase = true)

        if (isDifferentChannel || isDifferentPackage) {
            // 跨渠道/跨应用：若双方都有明确且截然不同的商户或红包发送者冲突，避免误合并同一时间两笔不同消费
            if (!isMerchantCompatible(
                    existing = existing,
                    incomingDraft = incomingDraft,
                    allowPlatformShellMerge = allowPlatformShellMerge,
                    existingLog = existingLog,
                    incomingRawText = incomingRawText
                )
            ) {
                return false
            }
            return true
        }

        // 同渠道同包名：
        // 1）通知正文高度一致（系统重复回调同一通知）；
        // 2）同包名支付成功页重复刷新；
        // 3）同包名支付成功页紧接跳转订单详情页升级；
        // 4）同包名账单详情页跨态升级/补全（如微信转账待对方确认收款 -> 对方已收款，或 RemittanceDetailUI 无单号 -> 账单详情有单号）
        val existingRaw = existingLog?.let { "${it.title}\n${it.content}".trim() }.orEmpty()
        if (existingRaw.isNotBlank() && existingRaw == incomingRawText.trim()) {
            return true
        }
        if (isSamePackagePaySuccessRefresh(existing, existingLog, incomingDraft, incomingChannel, incomingSourcePackage, incomingRawText)) {
            return true
        }
        if (isSamePackagePaySuccessOrderUpgrade(existing, existingLog, incomingDraft, incomingChannel, incomingSourcePackage, incomingRawText)) {
            return true
        }
        if (isSamePackageBillDetailUpgrade(
                existing = existing,
                existingLog = existingLog,
                incomingDraft = incomingDraft,
                incomingChannel = incomingChannel,
                incomingSourcePackage = incomingSourcePackage,
                incomingRawText = incomingRawText,
                allowPlatformShellMerge = allowPlatformShellMerge
            )
        ) {
            return true
        }
        return false
    }

    private fun isSamePackageBillDetailUpgrade(
        existing: TransactionEntity,
        existingLog: RawCaptureLogEntity?,
        incomingDraft: ParsedBillDraft,
        incomingChannel: String,
        incomingSourcePackage: String,
        incomingRawText: String,
        allowPlatformShellMerge: Boolean
    ): Boolean {
        if (!incomingChannel.equals(CaptureChannel.SCREEN, ignoreCase = true)) return false
        if (!existing.sourceType.equals(CaptureChannel.SCREEN, ignoreCase = true)) return false
        val existingPkg = existingLog?.sourcePackage.orEmpty()
        if (existingPkg.isNotBlank() &&
            incomingSourcePackage.isNotBlank() &&
            !existingPkg.equals(incomingSourcePackage, ignoreCase = true)
        ) {
            return false
        }
        val pkgLower = incomingSourcePackage.trim().lowercase(Locale.ROOT)
            .ifBlank { existingPkg.trim().lowercase(Locale.ROOT) }
        if (pkgLower.isNotBlank() && pkgLower !in PAYMENT_WALLET_PACKAGES) {
            return false
        }
        val incomingIsBillDetail = incomingDraft.parserUsed == "SCREEN_BILL_DETAIL"
        if (!incomingIsBillDetail) return false

        val existingIsEligibleScreenRecord = existingLog == null ||
            existingLog.title.contains("账单详情") ||
            existingLog.parserUsed == "SCREEN_BILL_DETAIL" ||
            existingLog.title.contains("支付成功") ||
            existingLog.parserUsed == "SCREEN_PAY_SUCCESS" ||
            existingLog.parserUsed == "SCREEN_CHECKOUT_CONFIRMED"
        if (!existingIsEligibleScreenRecord) return false

        return isMerchantCompatible(
            existing = existing,
            incomingDraft = incomingDraft,
            allowPlatformShellMerge = allowPlatformShellMerge,
            existingLog = existingLog,
            incomingRawText = incomingRawText
        )
    }

    private fun isSamePackagePaySuccessOrderUpgrade(
        existing: TransactionEntity,
        existingLog: RawCaptureLogEntity?,
        incomingDraft: ParsedBillDraft,
        incomingChannel: String,
        incomingSourcePackage: String,
        incomingRawText: String = ""
    ): Boolean {
        if (!incomingChannel.equals(CaptureChannel.SCREEN, ignoreCase = true)) return false
        if (!existing.sourceType.equals(CaptureChannel.SCREEN, ignoreCase = true)) return false
        val existingPkg = existingLog?.sourcePackage.orEmpty()
        if (existingPkg.isNotBlank() &&
            incomingSourcePackage.isNotBlank() &&
            !existingPkg.equals(incomingSourcePackage, ignoreCase = true)
        ) {
            return false
        }
        if (abs(existing.timestamp - incomingDraft.timestamp) > SAME_PACKAGE_ORDER_UPGRADE_WINDOW_MILLIS) {
            return false
        }
        val existingIsPaySuccess = existingLog?.title?.contains("支付成功") == true ||
            existingLog?.parserUsed == "SCREEN_PAY_SUCCESS"
        val existingIsOrderDetail = existingLog?.title?.contains("订单详情") == true ||
            existingLog?.parserUsed == "SCREEN_ORDER_DETAIL"
        val incomingIsPaySuccess = incomingDraft.parserUsed == "SCREEN_PAY_SUCCESS"
        val incomingIsOrderDetail = incomingDraft.parserUsed == "SCREEN_ORDER_DETAIL"
        val isUpgradePair = (existingIsPaySuccess && incomingIsOrderDetail) ||
            (existingIsOrderDetail && incomingIsPaySuccess)
        if (!isUpgradePair) return false
        return isMerchantCompatible(
            existing = existing,
            incomingDraft = incomingDraft,
            allowPlatformShellMerge = true,
            existingLog = existingLog,
            incomingRawText = incomingRawText
        )
    }

    private fun isSamePackagePaySuccessRefresh(
        existing: TransactionEntity,
        existingLog: RawCaptureLogEntity?,
        incomingDraft: ParsedBillDraft,
        incomingChannel: String,
        incomingSourcePackage: String,
        incomingRawText: String = ""
    ): Boolean {
        if (!incomingChannel.equals(CaptureChannel.SCREEN, ignoreCase = true)) return false
        if (!existing.sourceType.equals(CaptureChannel.SCREEN, ignoreCase = true)) return false
        val existingPkg = existingLog?.sourcePackage.orEmpty()
        if (existingPkg.isNotBlank() &&
            incomingSourcePackage.isNotBlank() &&
            !existingPkg.equals(incomingSourcePackage, ignoreCase = true)
        ) {
            return false
        }
        val existingIsPaySuccess = existingLog?.title?.contains("支付成功") == true ||
            existingLog?.parserUsed == "SCREEN_PAY_SUCCESS"
        if (!existingIsPaySuccess) return false
        if (incomingDraft.parserUsed != "SCREEN_PAY_SUCCESS") return false
        return isMerchantCompatible(
            existing = existing,
            incomingDraft = incomingDraft,
            allowPlatformShellMerge = false,
            existingLog = existingLog,
            incomingRawText = incomingRawText
        )
    }

    internal fun hasConflictingOrderNo(
        existing: TransactionEntity,
        existingLog: RawCaptureLogEntity?,
        incomingDraft: ParsedBillDraft,
        incomingSourcePackage: String
    ): Boolean {
        val incomingOrderNo = incomingDraft.externalOrderNo.trim()
        if (incomingOrderNo.isBlank()) return false
        val existingOrderNo = extractOrderNoFromRecord(
            tx = existing,
            logs = listOfNotNull(existingLog)
        )
        if (existingOrderNo.isBlank() || existingOrderNo.equals(incomingOrderNo, ignoreCase = true)) {
            return false
        }

        // 电商/外卖订单号与支付宝/微信支付流水号分属不同单号体系，跨应用融合时不视为单号冲突
        val existingPkg = existingLog?.sourcePackage.orEmpty().lowercase(Locale.ROOT)
        val incomingPkg = incomingSourcePackage.trim().lowercase(Locale.ROOT)
        val existingIsOrderApp = existingPkg in NON_PAYMENT_ORDER_PACKAGES ||
            existingLog?.parserUsed == "SCREEN_ORDER_DETAIL"
        val incomingIsOrderApp = incomingPkg in NON_PAYMENT_ORDER_PACKAGES ||
            incomingDraft.parserUsed == "SCREEN_ORDER_DETAIL"
        val existingIsPaymentApp = existingPkg in PAYMENT_WALLET_PACKAGES
        val incomingIsPaymentApp = incomingPkg in PAYMENT_WALLET_PACKAGES
        if (existingIsOrderApp && incomingIsPaymentApp) {
            return false
        }
        if (incomingIsOrderApp && existingIsPaymentApp) {
            val existingLogOwnsOrderNo = existingLog != null && (
                extractOrderNoFromJson(existingLog.extractedJson).equals(existingOrderNo, ignoreCase = true) ||
                    existingLog.content.contains(existingOrderNo, ignoreCase = true)
                )
            if (existingLogOwnsOrderNo) {
                return false
            }
        }
        return true
    }

    private fun isAmountMatching(
        existing: TransactionEntity,
        incoming: ParsedBillDraft,
        rateResolver: (String, String) -> Long,
        isRedPacket: Boolean = false
    ): Boolean {
        if (existing.origCurrency.equals(incoming.origCurrency, ignoreCase = true)) {
            if (isRedPacket ||
                minOf(existing.origAmountMicros, incoming.origAmountMicros) < SMALL_EXACT_AMOUNT_THRESHOLD_MICROS
            ) {
                return existing.origAmountMicros == incoming.origAmountMicros
            }
            return abs(existing.origAmountMicros - incoming.origAmountMicros) <= SAME_CURRENCY_TOLERANCE_MICROS
        }

        // 跨币种匹配：如先捕获外币 $15.00 USD，后收到银行 CNY 扣款短信 ¥109.20
        val expectedInIncomingCurrency = if (existing.accountCurrency.equals(incoming.origCurrency, ignoreCase = true) &&
            existing.accountAmountMicros > 0L
        ) {
            existing.accountAmountMicros
        } else {
            val rate = rateResolver(existing.origCurrency, incoming.origCurrency)
            MoneyAmount.convert(existing.origAmountMicros, rate)
        }

        if (expectedInIncomingCurrency <= 0L) return false
        val tolerance = maxOf(
            MIN_FX_TOLERANCE_MICROS,
            expectedInIncomingCurrency * fxToleranceBps / 10_000L
        )
        return abs(expectedInIncomingCurrency - incoming.origAmountMicros) <= tolerance
    }

    private fun buildMergedRequest(
        existing: TransactionEntity,
        existingLog: RawCaptureLogEntity?,
        incomingDraft: ParsedBillDraft,
        incomingSourcePackage: String,
        accountsById: Map<Long, AccountEntity>,
        categoriesById: Map<Long, CategoryEntity>
    ): RecordTransactionRequest {
        val existingHasCardHint = existingLog?.let {
            CARD_HINT_REGEX.containsMatchIn("${it.title} ${it.content}")
        } == true
        val isPaySuccessRefresh = isSamePackagePaySuccessRefresh(
            existing = existing,
            existingLog = existingLog,
            incomingDraft = incomingDraft,
            incomingChannel = existing.sourceType,
            incomingSourcePackage = incomingSourcePackage
        )

        // 若新采集报文带有明确卡尾号（如银行短信 尾号6688），或原交易来自非支付电商/外卖页而新采集来自支付渠道，升级路由到真实资金账户
        val existingPkg = existingLog?.sourcePackage.orEmpty().lowercase(Locale.ROOT)
        val incomingPkg = incomingSourcePackage.trim().lowercase(Locale.ROOT)
        val existingIsNonPaymentOrderApp = existingPkg in NON_PAYMENT_ORDER_PACKAGES &&
            existing.sourceType.equals(CaptureChannel.SCREEN, ignoreCase = true)
        val incomingIsPaymentSource = incomingPkg.isNotBlank() &&
            incomingPkg !in NON_PAYMENT_ORDER_PACKAGES
        val existingAccName = accountsById[existing.accountId]?.name.orEmpty().trim()
        val incomingAccName = incomingDraft.accountId?.let { accountsById[it]?.name.orEmpty().trim() }.orEmpty()
        val incomingHasBetterAccount = incomingDraft.accountId != null &&
            incomingDraft.accountId != existing.accountId &&
            !existingHasCardHint &&
            (
                incomingDraft.accountHint.isNotBlank() ||
                    (existingIsNonPaymentOrderApp && incomingIsPaymentSource) ||
                    (incomingIsPaymentSource &&
                        existingAccName in GENERIC_WALLET_ACCOUNT_NAMES &&
                        incomingAccName.isNotBlank() &&
                        incomingAccName !in GENERIC_WALLET_ACCOUNT_NAMES)
                )

        val finalAccountId = when {
            incomingHasBetterAccount -> incomingDraft.accountId!!
            existing.accountId > 0L -> existing.accountId
            else -> incomingDraft.accountId ?: existing.accountId
        }

        val finalAccount = accountsById[finalAccountId]
        val finalAccountCurrency = finalAccount?.currencyCode ?: existing.accountCurrency

        // 融合币种与实际折算扣款额
        var finalOrigCurrency = existing.origCurrency
        var finalOrigAmountMicros = existing.origAmountMicros
        var manualAccountAmountMicros: Long? = null

        if (!existing.origCurrency.equals(incomingDraft.origCurrency, ignoreCase = true)) {
            // 优先保留外币作为原币种，人民币/账户币种作为真实入账折算金额
            val baseCurrency = CurrencyCatalog.DEFAULT_BASE_CURRENCY
            val existingIsBase = existing.origCurrency.equals(baseCurrency, ignoreCase = true)
            val incomingIsBase = incomingDraft.origCurrency.equals(baseCurrency, ignoreCase = true)

            val (foreignCurrency, foreignMicros, settlementCurrency, settlementMicros) = when {
                !existingIsBase && incomingIsBase ->
                    Quad(existing.origCurrency, existing.origAmountMicros, incomingDraft.origCurrency, incomingDraft.origAmountMicros)
                existingIsBase && !incomingIsBase ->
                    Quad(incomingDraft.origCurrency, incomingDraft.origAmountMicros, existing.origCurrency, existing.origAmountMicros)
                else ->
                    Quad(existing.origCurrency, existing.origAmountMicros, incomingDraft.origCurrency, incomingDraft.origAmountMicros)
            }

            finalOrigCurrency = foreignCurrency
            finalOrigAmountMicros = foreignMicros
            if (finalAccountCurrency.equals(settlementCurrency, ignoreCase = true) &&
                !finalAccountCurrency.equals(finalOrigCurrency, ignoreCase = true)
            ) {
                manualAccountAmountMicros = settlementMicros
            }
        } else if (existing.origCurrency != finalAccountCurrency &&
            existing.accountAmountMicros != existing.origAmountMicros &&
            existing.accountCurrency == finalAccountCurrency
        ) {
            manualAccountAmountMicros = existing.accountAmountMicros
        }

        // 融合商户：优先保留明确、非泛化的商户名
        val finalMerchant = chooseBetterMerchant(existing.merchant, incomingDraft.merchant)

        // 融合分类：支付成功页重复刷新时绝不用广告误判分类覆盖原有效分类；跨渠道融合则择优升级
        val finalCategoryId = if (isPaySuccessRefresh) {
            val existingCategoryName = existing.categoryId?.let { categoriesById[it]?.name?.trim() }
            when {
                existing.categoryId == null -> incomingDraft.categoryId
                existingCategoryName in FALLBACK_CATCHALL_CATEGORY_NAMES &&
                    incomingDraft.categoryId != null &&
                    categorySpecificityTier(categoriesById[incomingDraft.categoryId]) > 0 -> incomingDraft.categoryId
                else -> existing.categoryId
            }
        } else {
            chooseBetterCategoryId(
                existingCategoryId = existing.categoryId,
                incomingCategoryId = incomingDraft.categoryId,
                categoriesById = categoriesById
            )
        }

        // 融合备注与标签：同包名支付成功页刷新保留原标签与原备注，绝不并入底部推广标签
        val finalNote = if (isPaySuccessRefresh && existing.note.isNotBlank()) {
            existing.note
        } else {
            mergeNotes(existing.note, incomingDraft.accountHint, incomingDraft.note)
        }
        val finalTags = if (isPaySuccessRefresh) {
            existing.tags
        } else {
            TagTextCodec.merge(existing.tags, incomingDraft.tags)
        }

        return RecordTransactionRequest(
            existingId = existing.id,
            type = existing.type,
            timestamp = minOf(existing.timestamp, incomingDraft.timestamp),
            origAmountMicros = finalOrigAmountMicros,
            origCurrency = finalOrigCurrency,
            accountId = finalAccountId,
            manualAccountAmountMicros = manualAccountAmountMicros,
            toAccountId = existing.toAccountId,
            manualToAmountMicros = existing.toAmountMicros,
            categoryId = finalCategoryId,
            merchant = finalMerchant,
            note = finalNote,
            tags = finalTags,
            reimburseStatus = existing.reimburseStatus,
            sourceType = existing.sourceType,
            rawEventId = existing.rawEventId,
            status = existing.status
        )
    }

    private fun merchantSpecificityTier(merchant: String): Int = when {
        isBankIssuerShellMerchant(merchant) -> 0
        GENERIC_MERCHANTS.any { merchant.contains(it, ignoreCase = true) } -> 1
        else -> 2
    }

    private fun chooseBetterMerchant(existing: String, incoming: String): String {
        val a = existing.trim()
        val b = incoming.trim()
        if (a.isBlank()) return b
        if (b.isBlank()) return a
        val aTier = merchantSpecificityTier(a)
        val bTier = merchantSpecificityTier(b)
        if (aTier != bTier) {
            return if (aTier > bTier) a else b
        }
        val normA = normalizeMerchantForMatch(a)
        val normB = normalizeMerchantForMatch(b)
        if (normA.length >= 2 && normA == normB) {
            val aMasked = hasMaskedMerchantSuffix(a)
            val bMasked = hasMaskedMerchantSuffix(b)
            if (aMasked && !bMasked) return b
            if (!aMasked && bMasked) return a
        }
        return if (b.length > a.length && !b.contains("尾号")) b else a
    }

    private fun chooseBetterCategoryId(
        existingCategoryId: Long?,
        incomingCategoryId: Long?,
        categoriesById: Map<Long, CategoryEntity>
    ): Long? {
        if (existingCategoryId == null) return incomingCategoryId
        if (incomingCategoryId == null || existingCategoryId == incomingCategoryId) return existingCategoryId

        val existingTier = categorySpecificityTier(categoriesById[existingCategoryId])
        val incomingTier = categorySpecificityTier(categoriesById[incomingCategoryId])
        return if (incomingTier > existingTier) incomingCategoryId else existingCategoryId
    }

    private fun categorySpecificityTier(category: CategoryEntity?): Int {
        if (category == null) return 0
        val name = category.name.trim()
        return when {
            name in FALLBACK_CATCHALL_CATEGORY_NAMES -> 0
            name in BROAD_GENERIC_CATEGORY_NAMES -> 1
            category.parentId == null -> 2
            else -> 3
        }
    }

    private fun mergeNotes(existingNote: String, incomingAccountHint: String, incomingNote: String): String {
        val base = existingNote.trim()
        val incoming = incomingNote.trim()
        val hintTag = if (incomingAccountHint.isNotBlank() &&
            !base.contains(incomingAccountHint) &&
            !incoming.contains(incomingAccountHint)
        ) {
            "尾号$incomingAccountHint"
        } else {
            ""
        }

        if (base.isBlank() && incoming.isBlank()) return hintTag
        if (base.isBlank()) {
            return if (hintTag.isNotBlank()) "$incoming | $hintTag" else incoming
        }

        val extraIncomingParts = if (incoming.isBlank() || base.contains(incoming, ignoreCase = true)) {
            emptyList()
        } else {
            incoming.split(NOTE_PART_SPLIT_REGEX)
                .map { it.trim() }
                .filter { it.isNotEmpty() && !base.contains(it, ignoreCase = true) }
        }

        val combined = buildString {
            append(base)
            if (extraIncomingParts.isNotEmpty()) {
                append(" | ")
                append(extraIncomingParts.joinToString(" · "))
            }
            if (hintTag.isNotBlank() && !contains(hintTag)) {
                append(" | ")
                append(hintTag)
            }
        }
        return if (combined.length <= 200) combined else combined.take(197) + "..."
    }

    internal fun isMerchantCompatible(
        existing: TransactionEntity,
        incomingDraft: ParsedBillDraft,
        allowPlatformShellMerge: Boolean,
        existingLog: RawCaptureLogEntity? = null,
        incomingRawText: String = ""
    ): Boolean {
        val na = normalizeMerchantForMatch(existing.merchant)
        val nb = normalizeMerchantForMatch(incomingDraft.merchant)

        // 若双方均含明确的红包发送者且互不相同（如 来自张三的红包 vs 来自李四的红包），严禁误并
        val existingSender = extractRedPacketSender(existing.note, existingLog?.content.orEmpty())
        val incomingSender = extractRedPacketSender(incomingDraft.note, incomingRawText)
        if (existingSender.isNotBlank() && incomingSender.isNotBlank()) {
            val sa = existingSender.lowercase(Locale.ROOT)
            val sb = incomingSender.lowercase(Locale.ROOT)
            if (sa != sb && !sa.contains(sb) && !sb.contains(sa)) {
                return false
            }
        }

        // 若双方均含明确的群红包明细且身份特征冲突（抢光摘要/手气最佳/领取人集合无交集），严禁误并
        if (existingLog != null &&
            existingLog.content.isNotBlank() &&
            incomingRawText.isNotBlank() &&
            hasConflictingGroupRedPacketDetail(existingLog.content, incomingRawText)
        ) {
            return false
        }

        // 若一方是明确带发送者的红包，另一方带有非泛化商户名（如另一人名或真实商业门店）且与发送者完全无关，则不误并
        val existingIsRedPacket = isRedPacketHintText(existing.merchant, existing.note)
        val incomingIsRedPacket = isRedPacketHintText(
            incomingDraft.merchant,
            incomingDraft.note,
            incomingDraft.categoryName,
            incomingRawText
        )
        if (incomingIsRedPacket && incomingSender.isNotBlank() &&
            na.isNotBlank() && !isGenericPlatformMerchant(na)
        ) {
            val s = incomingSender.lowercase(Locale.ROOT)
            if (na != s && !na.contains(s) && !s.contains(na)) {
                return false
            }
        }
        if (existingIsRedPacket && existingSender.isNotBlank() &&
            nb.isNotBlank() && !isGenericPlatformMerchant(nb)
        ) {
            val s = existingSender.lowercase(Locale.ROOT)
            if (nb != s && !nb.contains(s) && !s.contains(nb)) {
                return false
            }
        }

        if (na.isBlank() || nb.isBlank()) return true
        if (na == nb || na.contains(nb) || nb.contains(na)) return true
        if (GENERIC_MERCHANTS.any { na.contains(it) || nb.contains(it) }) return true
        if (isBankIssuerShellMerchant(na) xor isBankIssuerShellMerchant(nb)) return true

        // 兼容对方名称记录在备注中的场景（如手工记账把具体商户/对方写在备注中）
        val existingNoteLower = existing.note.trim().lowercase(Locale.ROOT)
        val incomingNoteLower = incomingDraft.note.trim().lowercase(Locale.ROOT)
        if ((nb.length >= 2 && existingNoteLower.contains(nb)) ||
            (na.length >= 2 && incomingNoteLower.contains(na))
        ) {
            return true
        }

        if (allowPlatformShellMerge) {
            val existingTags = TagTextCodec.parse(existing.tags).map { it.lowercase(Locale.ROOT) }.toSet()
            val incomingTags = TagTextCodec.parse(incomingDraft.tags).map { it.lowercase(Locale.ROOT) }.toSet()
            val hasSharedPlatformTag = (existingTags intersect incomingTags).any { it in PLATFORM_MATCH_TAGS }
            val bothAreConcreteStores = CONCRETE_STORE_SUFFIX_REGEX.containsMatchIn(na) &&
                CONCRETE_STORE_SUFFIX_REGEX.containsMatchIn(nb)
            if (hasSharedPlatformTag && !bothAreConcreteStores) {
                return true
            }
        }
        return false
    }

    private data class Quad(
        val first: String,
        val second: Long,
        val third: String,
        val fourth: Long
    )

    companion object {
        const val DEFAULT_WINDOW_MILLIS = 60_000L
        const val ORDER_DETAIL_WINDOW_MILLIS = 600_000L
        private const val SAME_PACKAGE_ORDER_UPGRADE_WINDOW_MILLIS = 120_000L
        const val DEFAULT_FX_TOLERANCE_BPS = 500 // 5.00%
        private const val SAME_CURRENCY_TOLERANCE_MICROS = 100L // 0.01 元容差
        private const val SMALL_EXACT_AMOUNT_THRESHOLD_MICROS = 10_000L // 1.00 元以下必须精确匹配
        private const val MIN_FX_TOLERANCE_MICROS = 1_000L // 0.10 元最低容差

        private val CARD_HINT_REGEX = Regex(
            "(?:尾号|末四位|ending\\s+in|(?:信用|储蓄|借记|贷记|银行)卡(?:尾号)?|(?:账户|账号)(?:尾号)?)\\s*\\d{4}(?!\\d|\\.|元|块)",
            RegexOption.IGNORE_CASE
        )
        private val NOTE_PART_SPLIT_REGEX = Regex("\\s*(?:·|\\|)\\s*")
        private val CONCRETE_STORE_SUFFIX_REGEX = Regex("(?:旗舰店|专卖店|专营店|官方店|自营店|大药房|便利店|门店|店[)）]?)$")

        private val NON_PAYMENT_ORDER_PACKAGES = setOf(
            "com.xunmeng.pinduoduo",
            "com.taobao.taobao",
            "com.tmall.wireless",
            "com.jingdong.app.mall",
            "com.sankuai.meituan",
            "com.sankuai.meituan.takeoutnew",
            "me.ele",
            "com.ss.android.ugc.aweme"
        )

        private val PAYMENT_WALLET_PACKAGES = setOf(
            "com.eg.android.alipaygphone",
            "com.tencent.mm",
            "com.unionpay"
        )

        private val GENERIC_WALLET_ACCOUNT_NAMES = setOf(
            "支付宝", "微信零钱", "微信", "微信支付"
        )

        private val GENERIC_MERCHANTS = setOf(
            "微信支付", "微信转账", "微信红包", "转账", "红包",
            "支付宝", "网上消费", "银联消费", "快捷支付", "消费", "刷卡消费",
            "拼多多平台商户", "淘宝平台商户", "天猫平台商户", "京东平台商户", "美团平台商户",
            "北京三快在线", "三快在线", "上海拉扎斯", "拉扎斯", "财付通",
            "上海寻梦信息技术", "寻梦信息技术", "浙江淘宝网络", "浙江天猫技术", "北京京东世纪信息",
            "合众易宝", "网银在线", "抖音支付",
            "淘宝闪购", "美团外卖",
            "拼多多", "淘宝", "天猫", "京东", "美团", "饿了么", "抖音商城"
        )

        internal fun isGenericPlatformMerchant(raw: String): Boolean {
            val norm = normalizeMerchantForMatch(raw)
            if (norm.isBlank()) return false
            return GENERIC_MERCHANTS.any { norm.contains(it, ignoreCase = true) }
        }

        private val PLATFORM_MATCH_TAGS = setOf(
            "拼多多", "淘宝", "天猫", "京东", "美团", "外卖", "网购"
        )

        private val FALLBACK_CATCHALL_CATEGORY_NAMES = setOf(
            "其他支出", "其他收入"
        )

        private val BROAD_GENERIC_CATEGORY_NAMES = setOf(
            "日用购物", "网购百货", "餐饮美食"
        )

        fun fallbackCrossRateMicros(fromCurrency: String, toCurrency: String): Long {
            val from = fromCurrency.trim().uppercase()
            val to = toCurrency.trim().uppercase()
            if (from == to) return MoneyAmount.RATE_SCALE
            val fromToCny = CurrencyCatalog.find(from).fallbackRateToCnyMicros
            val toToCny = CurrencyCatalog.find(to).fallbackRateToCnyMicros
            return MoneyAmount.crossRate(fromToCny, toToCny)
        }
    }
}

private val DEDUP_LENIENT_JSON = Json {
    ignoreUnknownKeys = true
    isLenient = true
}

private val ORDER_NO_IN_NOTE_REGEX = Regex("单号\\s*[:：]\\s*([A-Za-z0-9_-]+)")

internal fun extractOrderNoFromJson(rawJson: String): String {
    if (rawJson.isBlank()) return ""
    return runCatching {
        val obj = DEDUP_LENIENT_JSON.parseToJsonElement(rawJson) as? JsonObject ?: return ""
        val primary = (obj["externalOrderNo"] as? JsonPrimitive)?.contentOrNull.orEmpty().trim()
        if (primary.isNotBlank()) return primary
        (obj["orderNo"] as? JsonPrimitive)?.contentOrNull.orEmpty().trim()
    }.getOrDefault("")
}

internal fun extractOrderNoFromRecord(
    tx: TransactionEntity,
    logs: List<RawCaptureLogEntity>
): String {
    for (log in logs) {
        val fromJson = extractOrderNoFromJson(log.extractedJson)
        if (fromJson.isNotBlank()) return fromJson
    }
    val fromNote = ORDER_NO_IN_NOTE_REGEX.find(tx.note)?.groupValues?.getOrNull(1)?.trim().orEmpty()
    if (fromNote.isNotBlank()) return fromNote
    for (log in logs) {
        val fromContent = ORDER_NO_IN_NOTE_REGEX.find(log.content)?.groupValues?.getOrNull(1)?.trim().orEmpty()
        if (fromContent.isNotBlank()) return fromContent
    }
    return ""
}
