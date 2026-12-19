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
import com.yubrae.app.data.db.TransactionStatus
import com.yubrae.app.data.db.TransactionType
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
    Regex("来自\\s*([^\\s|·,，;；:：]{1,24}?)\\s*(?:发送|发出|发)?的(?:微信|支付宝|QQ|qq)?(?:拼手气|口令|专属|拜年|普通|现金|语音|画图|接龙|一笔画|K歌|k歌)?红包")
private val RED_PACKET_OWNER_PREFIX_REGEX =
    Regex("^(.{1,24}?)\\s*(?:发送|发出|发)?的(?:微信|支付宝|QQ|qq)?(?:拼手气|口令|专属|拜年|普通|现金|语音|画图|接龙|一笔画|K歌|k歌)?红包$")
private val RED_PACKET_SPLIT_SUFFIX_REGEX =
    Regex("^(?:(?:发送|发出|发)?的)(?:微信|支付宝|QQ|qq)?(?:拼手气|口令|专属|拜年|普通|现金|语音|画图|接龙|一笔画|K歌|k歌)?红包$")
private val RED_PACKET_SENDER_LEADING_VERB_REGEX =
    Regex("^(?:来自|收到|你领取了|您领取了|已领取|领取了|领取)\\s*")
private val PURE_NUMBER_REGEX = Regex("^\\d+(?:\\.\\d+)?$")
private val GROUP_RP_FINISHED_SUMMARY_REGEX =
    Regex("(\\d+)个红包[，,\\s]*(\\d+(?:\\.\\d+)?(?:秒|分钟|分|小时)被抢光)")
private val GROUP_RP_QQ_FINISHED_SUMMARY_REGEX =
    Regex("(\\d+)个红包[，,\\s]*已领完(?:[，,\\s]*共\\s*(\\d+(?:\\.\\d{1,2})?)\\s*元)?")
private val GROUP_RP_IN_PROGRESS_REGEX =
    Regex("(?:已领取|领取)\\s*\\d+\\s*/\\s*\\d+\\s*个")
private val GROUP_RP_COUNT_SUMMARY_REGEX = Regex("\\d+\\s*个红包")
private val GROUP_RP_CLAIM_DECIMAL_AMOUNT_REGEX =
    Regex("^(?:[¥￥]\\s*)?(\\d+\\.\\d{1,2})\\s*元?$")
private val GROUP_RP_CLAIM_YUAN_AMOUNT_REGEX =
    Regex("^(?:[¥￥]\\s*)?(\\d+(?:\\.\\d{1,2})?)\\s*元$")
private val GROUP_RP_TIME_ONLY_LINE_REGEX =
    Regex("^(?:(?:昨天|今天)\\s*)?\\d{1,2}:\\d{2}(?::\\d{2})?$")
private val GROUP_RP_DATE_TIME_LINE_REGEX =
    Regex("^(?:\\d{4}[-/.年])?\\d{1,2}[-/.月]\\d{1,2}日?\\s*\\d{1,2}:\\d{2}(?::\\d{2})?$")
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
    "未领取的红包，将于24小时后发起退款",
    "领取成功，已存入余额",
    "领取成功",
    "已存入余额",
    "已存入支付宝余额",
    "已存入余额宝",
    "已转入余额",
    "已入账余额",
    "红包答谢",
    "发红包",
    "口令红包",
    "下拉查看封面",
    "关闭小程序",
    "小程序菜单",
    "答谢红包若24小时内未被领，将自动到账收方账户余额",
    "QQ红包",
    "qq红包",
    "收到的红包已存入余额",
    "收到的红包已存入余额 >",
    "已存入余额 >",
    "已存入QQ钱包",
    "已存入QQ钱包余额",
    "收到的红包已存入QQ钱包"
)
private val RED_PACKET_SENDER_EXCLUSIONS = setOf(
    "微信", "支付宝", "qq", "qq红包", "qq钱包", "我", "本人", "自己", "他", "她", "ta", "对方", "朋友", "好友",
    "群", "群里", "未领取", "已领取", "未领完", "已领完", "已过期", "收到", "发出", "发送", "发",
    "一个", "1个", "来自", "该红包", "查看", "红包记录", "口令", "专属", "拼手气", "语音",
    "画图", "接龙", "一笔画", "k歌", "领取", "领取成功", "答谢", "的头像", "头像", "恭喜发财", "大吉大利"
)

internal fun detectRedPacketWallet(
    merchant: String,
    sourcePackage: String,
    vararg extraTexts: String
): String {
    val pkg = sourcePackage.trim().lowercase(Locale.ROOT)
    return when {
        pkg == "com.tencent.mm" -> "WECHAT"
        pkg == "com.eg.android.alipaygphone" -> "ALIPAY"
        pkg == "com.tencent.mobileqq" || pkg == "com.tencent.tim" -> "QQ"
        merchant.contains("微信", ignoreCase = true) -> "WECHAT"
        merchant.contains("支付宝", ignoreCase = true) -> "ALIPAY"
        merchant.contains("qq红包", ignoreCase = true) ||
            merchant.contains("qq钱包", ignoreCase = true) ||
            merchant.contains("qq余额", ignoreCase = true) ||
            merchant.contains("qq零钱", ignoreCase = true) -> "QQ"
        extraTexts.any {
            it.contains("QQ红包", ignoreCase = true) ||
                it.contains("收到的红包已存入余额")
        } -> "QQ"
        extraTexts.any {
            it.contains("微信红包", ignoreCase = true) ||
                it.contains("已存入零钱")
        } -> "WECHAT"
        extraTexts.any {
            it.contains("支付宝红包", ignoreCase = true) ||
                it.contains("领取成功，已存入余额") ||
                it.contains("已存入支付宝余额") ||
                it.contains("已存入余额宝")
        } -> "ALIPAY"
        extraTexts.any {
            it.contains("QQ钱包", ignoreCase = true) ||
                it.contains("QQ余额", ignoreCase = true) ||
                it.contains("QQ零钱", ignoreCase = true)
        } -> "QQ"
        extraTexts.any {
            val trimmed = it.trim()
            trimmed.equals("微信", ignoreCase = true) ||
                trimmed.contains("微信零钱", ignoreCase = true) ||
                trimmed.contains("微信支付", ignoreCase = true) ||
                trimmed.contains("零钱通", ignoreCase = true)
        } -> "WECHAT"
        extraTexts.any {
            it.contains("支付宝", ignoreCase = true) ||
                it.contains("余额宝", ignoreCase = true) ||
                it.contains("花呗", ignoreCase = true)
        } -> "ALIPAY"
        else -> ""
    }
}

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
        val lines = text.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toList()
        for (i in 0 until lines.size - 1) {
            if (!RED_PACKET_SPLIT_SUFFIX_REGEX.matches(lines[i + 1])) continue
            val rawCandidate = lines[i].let { line ->
                if (line.endsWith("的头像")) line.removeSuffix("的头像").trim() else line
            }
            val candidate = RED_PACKET_SENDER_LEADING_VERB_REGEX.replace(rawCandidate, "").trim()
            if (isValidRedPacketSender(candidate)) return candidate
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

internal fun isValidGroupRedPacketClaimerName(line: String): Boolean {
    val trimmed = line.trim()
    if (trimmed.isEmpty()) return false
    if (trimmed in GROUP_RP_CLAIM_UI_WORDS) return false
    if (trimmed.contains("已存入零钱") ||
        trimmed.contains("回复表情到聊天") ||
        trimmed.contains("查看零钱明细") ||
        trimmed.contains("领取成功") ||
        trimmed.contains("已存入余额") ||
        trimmed.contains("已存入支付宝余额") ||
        trimmed.contains("已存入余额宝") ||
        trimmed.contains("已转入余额") ||
        trimmed.contains("已入账余额") ||
        trimmed.contains("红包答谢") ||
        trimmed.contains("答谢红包") ||
        trimmed.contains("查看红包记录") ||
        trimmed.contains("下拉查看封面") ||
        trimmed.contains("未被领") ||
        trimmed.contains("未领取的红包") ||
        trimmed.contains("收到的红包已存入") ||
        trimmed.contains("已存入qq钱包", ignoreCase = true) ||
        trimmed.equals("qq红包", ignoreCase = true) ||
        trimmed.endsWith("的头像")
    ) {
        return false
    }
    if (GROUP_RP_FINISHED_SUMMARY_REGEX.containsMatchIn(trimmed) ||
        GROUP_RP_QQ_FINISHED_SUMMARY_REGEX.containsMatchIn(trimmed) ||
        GROUP_RP_IN_PROGRESS_REGEX.containsMatchIn(trimmed) ||
        GROUP_RP_COUNT_SUMMARY_REGEX.containsMatchIn(trimmed)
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
    val qqFinishedMatch = if (finishedMatch == null) GROUP_RP_QQ_FINISHED_SUMMARY_REGEX.find(rawText) else null
    val finishedSummary = when {
        finishedMatch != null -> "${finishedMatch.groupValues[1]}|${finishedMatch.groupValues[2]}"
        qqFinishedMatch != null -> "${qqFinishedMatch.groupValues[1]}|已领完|${qqFinishedMatch.groupValues[2]}"
        else -> ""
    }
    val isInProgress = finishedSummary.isBlank() && GROUP_RP_IN_PROGRESS_REGEX.containsMatchIn(rawText)

    val lines = rawText.lineSequence()
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .toList()
    val headerLimit = minOf(18, lines.size)
    var boundaryIdx = -1
    for (idx in 0 until headerLimit) {
        val line = lines[idx]
        if (GROUP_RP_FINISHED_SUMMARY_REGEX.containsMatchIn(line) ||
            GROUP_RP_QQ_FINISHED_SUMMARY_REGEX.containsMatchIn(line) ||
            GROUP_RP_IN_PROGRESS_REGEX.containsMatchIn(line) ||
            GROUP_RP_COUNT_SUMMARY_REGEX.containsMatchIn(line) ||
            line.contains("已存入零钱") ||
            line.contains("回复表情到聊天") ||
            line.contains("领取成功") ||
            line.contains("已存入余额") ||
            line.contains("已存入支付宝余额") ||
            line.contains("已存入余额宝") ||
            line.contains("已转入余额") ||
            line.contains("已入账余额") ||
            line.contains("收到的红包已存入") ||
            line.contains("已存入qq钱包", ignoreCase = true)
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
    if (trimmed in GROUP_RP_CLAIM_UI_WORDS) return false
    val lower = trimmed.lowercase(Locale.ROOT)
    if (lower in RED_PACKET_SENDER_EXCLUSIONS) return false
    if (PURE_NUMBER_REGEX.matches(trimmed)) return false
    if (trimmed.contains("未领取") ||
        trimmed.contains("已领取") ||
        trimmed.contains("红包") ||
        trimmed.contains("退还") ||
        trimmed.contains("退款") ||
        trimmed.contains("零钱") ||
        trimmed.contains("余额") ||
        trimmed.contains("答谢") ||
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

/** 自动补全只能更新识别字段。其余字段若走 RecordTransactionRequest 缺省值，会抹掉已保存的编辑。 */
internal fun RecordTransactionRequest.preserveDetailsOf(tx: TransactionEntity): RecordTransactionRequest = copy(
    ledgerId = tx.ledgerId,
    excludeFromStats = tx.excludeFromStats,
    excludeFromBudget = tx.excludeFromBudget,
    refundOfTxId = tx.refundOfTxId,
    attachmentPaths = tx.attachmentPaths,
    reimbursedTxId = tx.reimbursedTxId,
    discountAmountMicros = tx.discountAmountMicros,
    feeAmountMicros = tx.feeAmountMicros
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

        val incomingAccountName = incomingDraft.accountId?.let { accountsById[it]?.name }.orEmpty()
        for (tx in candidates) {
            val existingLog = recentLogsByTxId[tx.id]
            val existingCategoryName = tx.categoryId?.let { categoriesById[it]?.name }.orEmpty()
            val existingAccountName = accountsById[tx.accountId]?.name.orEmpty()
            if (!isEligibleChannelPair(
                    existing = tx,
                    existingLog = existingLog,
                    incomingDraft = incomingDraft,
                    incomingChannel = incomingChannel,
                    incomingSourcePackage = incomingSourcePackage,
                    incomingRawText = incomingRawText,
                    allowPlatformShellMerge = allowPlatformShellMerge,
                    existingCategoryName = existingCategoryName,
                    existingAccountName = existingAccountName,
                    incomingAccountName = incomingAccountName
                )
            ) {
                continue
            }
            val isRedPacket = isRedPacketHintText(
                tx.merchant,
                tx.note,
                existingCategoryName,
                existingLog?.content.orEmpty(),
                existingLog?.title.orEmpty(),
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
                incomingChannel = incomingChannel,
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
        allowPlatformShellMerge: Boolean,
        existingCategoryName: String = "",
        existingAccountName: String = "",
        incomingAccountName: String = ""
    ): Boolean {
        if (hasConflictingOrderNo(existing, existingLog, incomingDraft, incomingSourcePackage)) {
            return false
        }
        if (hasConflictingCardLast4(existing, existingLog, incomingDraft, incomingRawText)) {
            return false
        }

        val existingPkg = existingLog?.sourcePackage.orEmpty()
        val isDifferentChannel = !existing.sourceType.equals(incomingChannel, ignoreCase = true)
        val isDifferentPackage = existingPkg.isNotBlank() &&
            incomingSourcePackage.isNotBlank() &&
            !existingPkg.equals(incomingSourcePackage, ignoreCase = true)

        // 来自不同银行短号的两条银行短信（即使均无明确商户）属于两家不同发卡行，绝不跨号合并
        if (existing.sourceType.equals(CaptureChannel.SMS, ignoreCase = true) &&
            incomingChannel.equals(CaptureChannel.SMS, ignoreCase = true) &&
            isDifferentPackage
        ) {
            return false
        }

        if (isDifferentChannel || isDifferentPackage) {
            // 跨渠道/跨应用：若双方都有明确且截然不同的商户或红包发送者冲突，避免误合并同一时间两笔不同消费
            if (!isMerchantCompatible(
                    existing = existing,
                    incomingDraft = incomingDraft,
                    allowPlatformShellMerge = allowPlatformShellMerge,
                    existingLog = existingLog,
                    incomingRawText = incomingRawText,
                    incomingSourcePackage = incomingSourcePackage,
                    existingCategoryName = existingCategoryName,
                    existingAccountName = existingAccountName,
                    incomingAccountName = incomingAccountName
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
        if (isSamePackagePaySuccessRefresh(existing, existingLog, incomingDraft, incomingChannel, incomingSourcePackage, incomingRawText, existingCategoryName, existingAccountName, incomingAccountName)) {
            return true
        }
        if (isSamePackagePaySuccessOrderUpgrade(existing, existingLog, incomingDraft, incomingChannel, incomingSourcePackage, incomingRawText, existingCategoryName, existingAccountName, incomingAccountName)) {
            return true
        }
        if (isSamePackageBillDetailUpgrade(
                existing = existing,
                existingLog = existingLog,
                incomingDraft = incomingDraft,
                incomingChannel = incomingChannel,
                incomingSourcePackage = incomingSourcePackage,
                incomingRawText = incomingRawText,
                allowPlatformShellMerge = allowPlatformShellMerge,
                existingCategoryName = existingCategoryName,
                existingAccountName = existingAccountName,
                incomingAccountName = incomingAccountName
            )
        ) {
            return true
        }
        if (isSamePackageOrderDetailMatch(
                existing = existing,
                existingLog = existingLog,
                incomingDraft = incomingDraft,
                incomingChannel = incomingChannel,
                incomingSourcePackage = incomingSourcePackage,
                incomingRawText = incomingRawText,
                existingCategoryName = existingCategoryName,
                existingAccountName = existingAccountName,
                incomingAccountName = incomingAccountName
            )
        ) {
            return true
        }
        return false
    }

    private fun isSamePackageOrderDetailMatch(
        existing: TransactionEntity,
        existingLog: RawCaptureLogEntity?,
        incomingDraft: ParsedBillDraft,
        incomingChannel: String,
        incomingSourcePackage: String,
        incomingRawText: String = "",
        existingCategoryName: String = "",
        existingAccountName: String = "",
        incomingAccountName: String = ""
    ): Boolean {
        if (!incomingChannel.equals(CaptureChannel.SCREEN, ignoreCase = true)) return false
        if (!existing.sourceType.equals(CaptureChannel.SCREEN, ignoreCase = true)) return false
        val existingPkg = existingLog?.sourcePackage.orEmpty().trim()
        val incomingPkg = incomingSourcePackage.trim()
        if (existingPkg.isNotBlank() &&
            incomingPkg.isNotBlank() &&
            !existingPkg.equals(incomingPkg, ignoreCase = true)
        ) {
            return false
        }
        if (incomingDraft.parserUsed != "SCREEN_ORDER_DETAIL") return false
        val existingIsOrderOrPayScreen = existingLog == null ||
            existingLog.parserUsed in SAME_PACKAGE_ORDER_DETAIL_ELIGIBLE_PARSERS ||
            existingLog.title.contains("订单详情") ||
            existingLog.title.contains("支付成功")
        if (!existingIsOrderOrPayScreen) return false
        return isMerchantCompatible(
            existing = existing,
            incomingDraft = incomingDraft,
            allowPlatformShellMerge = true,
            existingLog = existingLog,
            incomingRawText = incomingRawText,
            incomingSourcePackage = incomingSourcePackage,
            existingCategoryName = existingCategoryName,
            existingAccountName = existingAccountName,
            incomingAccountName = incomingAccountName
        )
    }

    private fun isSamePackageBillDetailUpgrade(
        existing: TransactionEntity,
        existingLog: RawCaptureLogEntity?,
        incomingDraft: ParsedBillDraft,
        incomingChannel: String,
        incomingSourcePackage: String,
        incomingRawText: String,
        allowPlatformShellMerge: Boolean,
        existingCategoryName: String = "",
        existingAccountName: String = "",
        incomingAccountName: String = ""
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
            incomingRawText = incomingRawText,
            incomingSourcePackage = incomingSourcePackage,
            existingCategoryName = existingCategoryName,
            existingAccountName = existingAccountName,
            incomingAccountName = incomingAccountName
        )
    }

    private fun isSamePackagePaySuccessOrderUpgrade(
        existing: TransactionEntity,
        existingLog: RawCaptureLogEntity?,
        incomingDraft: ParsedBillDraft,
        incomingChannel: String,
        incomingSourcePackage: String,
        incomingRawText: String = "",
        existingCategoryName: String = "",
        existingAccountName: String = "",
        incomingAccountName: String = ""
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
            incomingRawText = incomingRawText,
            incomingSourcePackage = incomingSourcePackage,
            existingCategoryName = existingCategoryName,
            existingAccountName = existingAccountName,
            incomingAccountName = incomingAccountName
        )
    }

    private fun isSamePackagePaySuccessRefresh(
        existing: TransactionEntity,
        existingLog: RawCaptureLogEntity?,
        incomingDraft: ParsedBillDraft,
        incomingChannel: String,
        incomingSourcePackage: String,
        incomingRawText: String = "",
        existingCategoryName: String = "",
        existingAccountName: String = "",
        incomingAccountName: String = ""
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
            incomingRawText = incomingRawText,
            incomingSourcePackage = incomingSourcePackage,
            existingCategoryName = existingCategoryName,
            existingAccountName = existingAccountName,
            incomingAccountName = incomingAccountName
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

    /**
     * 判断同币种金额是否匹配（1.00 元以下精确匹配，1.00 元及以上容差 0.01 元）。
     */
    internal fun isSameCurrencyAmountClose(
        existingAmountMicros: Long,
        incomingAmountMicros: Long,
        isRedPacket: Boolean = false
    ): Boolean {
        if (isRedPacket ||
            minOf(existingAmountMicros, incomingAmountMicros) < SMALL_EXACT_AMOUNT_THRESHOLD_MICROS
        ) {
            return existingAmountMicros == incomingAmountMicros
        }
        return abs(existingAmountMicros - incomingAmountMicros) <= SAME_CURRENCY_TOLERANCE_MICROS
    }

    private fun isAmountMatching(
        existing: TransactionEntity,
        incoming: ParsedBillDraft,
        rateResolver: (String, String) -> Long,
        isRedPacket: Boolean = false
    ): Boolean {
        if (existing.origCurrency.equals(incoming.origCurrency, ignoreCase = true)) {
            return isSameCurrencyAmountClose(
                existingAmountMicros = existing.origAmountMicros,
                incomingAmountMicros = incoming.origAmountMicros,
                isRedPacket = isRedPacket
            )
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
        incomingChannel: String,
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
            incomingChannel = incomingChannel,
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

        val finalCategoryId = chooseBetterCategoryId(
            existing, existingLog, incomingDraft.categoryId, categoriesById, isPaySuccessRefresh
        )

        // 融合备注与标签：同包名支付成功页刷新保留原标签与原备注，绝不并入底部推广标签
        val finalNote = if (isPaySuccessRefresh && existing.note.isNotBlank()) {
            existing.note
        } else {
            mergeNotes(existing.note, incomingDraft.accountHint, incomingDraft.note)
        }
        val finalTags = if (isPaySuccessRefresh) {
            existing.tags
        } else {
            mergeTagsWithPlatformExclusion(
                existingTags = existing.tags,
                incomingTags = incomingDraft.tags,
                existing = existing,
                existingLog = existingLog,
                incomingDraft = incomingDraft,
                incomingChannel = incomingChannel,
                incomingSourcePackage = incomingSourcePackage
            )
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
        ).preserveDetailsOf(existing)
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

    internal fun chooseBetterCategoryId(
        existing: TransactionEntity,
        existingLog: RawCaptureLogEntity?,
        incomingCategoryId: Long?,
        categoriesById: Map<Long, CategoryEntity>,
        isPaySuccessRefresh: Boolean = false
    ): Long? {
        if (existing.type == TransactionType.TRANSFER) return null
        if (categoriesById.isEmpty()) return existing.categoryId ?: incomingCategoryId
        val current = existing.categoryId?.let { categoriesById[it] }?.takeIf { it.type == existing.type }
        val incoming = incomingCategoryId?.let { categoriesById[it] }?.takeIf { it.type == existing.type }
        if (current == null) return incoming?.id
        if (incoming == null || categorySpecificityTier(incoming) <= categorySpecificityTier(current)) return current.id
        // 支付页刷新常混入广告。更详细的跨渠道账单也应尊重手动选择的一级分类。
        if (isPaySuccessRefresh && current.name !in FALLBACK_CATCHALL_CATEGORY_NAMES) return current.id
        if (existing.status == TransactionStatus.CONFIRMED) {
            if (existing.sourceType == CaptureChannel.MANUAL || !current.isSystem) return current.id
            if (existingLog != null && existingLog.id == existing.rawEventId) {
                val initial = runCatching {
                    DEDUP_LENIENT_JSON.parseToJsonElement(existingLog.extractedJson) as? JsonObject
                }.getOrNull()
                if (initial != null && "categoryId" in initial) {
                    val originalId = (initial["categoryId"] as? JsonPrimitive)?.contentOrNull?.toLongOrNull()
                    if (originalId != current.id) return current.id
                }
            }
        }
        return incoming.id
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

    internal fun mergeTagsForEnrichment(
        existingTags: String,
        incomingTags: String,
        existing: TransactionEntity,
        existingLog: RawCaptureLogEntity?,
        incomingDraft: ParsedBillDraft,
        incomingChannel: String,
        incomingSourcePackage: String
    ): String = mergeTagsWithPlatformExclusion(
        existingTags = existingTags,
        incomingTags = incomingTags,
        existing = existing,
        existingLog = existingLog,
        incomingDraft = incomingDraft,
        incomingChannel = incomingChannel,
        incomingSourcePackage = incomingSourcePackage
    )

    internal fun mergeNotesForEnrichment(
        existingNote: String,
        incomingAccountHint: String,
        incomingNote: String
    ): String = mergeNotes(existingNote, incomingAccountHint, incomingNote)

    private fun mergeTagsWithPlatformExclusion(
        existingTags: String,
        incomingTags: String,
        existing: TransactionEntity,
        existingLog: RawCaptureLogEntity?,
        incomingDraft: ParsedBillDraft,
        incomingChannel: String,
        incomingSourcePackage: String
    ): String {
        val existingList = TagTextCodec.parse(existingTags)
        val incomingList = TagTextCodec.parse(incomingTags)
        if (existingList.isEmpty() && incomingList.isEmpty()) return ""

        val platformSet = LocalRuleParser.SHOPPING_PLATFORM_TAGS
        val existingPlatforms = existingList.filter { it in platformSet }
        val incomingPlatforms = incomingList.filter { it in platformSet }

        val winningPlatform = when {
            existingPlatforms.isEmpty() && incomingPlatforms.isEmpty() -> null
            existingPlatforms.isNotEmpty() && incomingPlatforms.isEmpty() -> {
                resolveShoppingPlatformAuthority(
                    channel = existing.sourceType,
                    sourcePackage = existingLog?.sourcePackage.orEmpty(),
                    parserUsed = existingLog?.parserUsed.orEmpty(),
                    merchant = existing.merchant,
                    candidatePlatforms = existingPlatforms
                ).first
            }
            existingPlatforms.isEmpty() && incomingPlatforms.isNotEmpty() -> {
                resolveShoppingPlatformAuthority(
                    channel = incomingChannel,
                    sourcePackage = incomingSourcePackage,
                    parserUsed = incomingDraft.parserUsed,
                    merchant = incomingDraft.merchant,
                    candidatePlatforms = incomingPlatforms
                ).first
            }
            else -> {
                val (existingWinner, existingAuthority) = resolveShoppingPlatformAuthority(
                    channel = existing.sourceType,
                    sourcePackage = existingLog?.sourcePackage.orEmpty(),
                    parserUsed = existingLog?.parserUsed.orEmpty(),
                    merchant = existing.merchant,
                    candidatePlatforms = existingPlatforms
                )
                val (incomingWinner, incomingAuthority) = resolveShoppingPlatformAuthority(
                    channel = incomingChannel,
                    sourcePackage = incomingSourcePackage,
                    parserUsed = incomingDraft.parserUsed,
                    merchant = incomingDraft.merchant,
                    candidatePlatforms = incomingPlatforms
                )
                if (incomingAuthority > existingAuthority) incomingWinner else existingWinner
            }
        }

        val mergedList = buildList {
            for (tag in existingList) {
                if (tag !in platformSet || tag == winningPlatform) {
                    add(tag)
                }
            }
            for (tag in incomingList) {
                if (tag !in platformSet || tag == winningPlatform) {
                    add(tag)
                }
            }
        }
        return TagTextCodec.format(mergedList)
    }

    private fun resolveShoppingPlatformAuthority(
        channel: String,
        sourcePackage: String,
        parserUsed: String,
        merchant: String,
        candidatePlatforms: List<String>
    ): Pair<String, Int> {
        val pkgLower = sourcePackage.trim().lowercase(Locale.ROOT)
        val pkgPlatform = NATIVE_SHOPPING_PACKAGE_PLATFORMS[pkgLower]
        val channelUpper = channel.trim().uppercase(Locale.ROOT)
        val isSmsSource = channelUpper == CaptureChannel.SMS ||
            SmsNotificationFilter.isSmsNotificationPackage(pkgLower) ||
            NUMERIC_SMS_SENDER_REGEX.matches(pkgLower)
        val isCheckoutOrOrderScreen = parserUsed == "SCREEN_CHECKOUT_CONFIRMED" ||
            parserUsed == "SCREEN_ORDER_DETAIL"
        val isPaymentWalletPkg = pkgLower in PAYMENT_WALLET_PACKAGES

        var bestPlatform = candidatePlatforms.first()
        var bestScore = Int.MIN_VALUE

        for (platform in candidatePlatforms) {
            val merchantMatches = merchantMatchesShoppingPlatform(merchant, platform)
            val score = when {
                pkgPlatform != null && pkgPlatform == platform -> 50
                pkgPlatform != null -> 40
                isCheckoutOrOrderScreen && !isPaymentWalletPkg && merchantMatches -> 45
                isCheckoutOrOrderScreen && !isPaymentWalletPkg -> 40
                channelUpper == CaptureChannel.MANUAL || channelUpper == CaptureChannel.IMPORT -> 35
                !isSmsSource && merchantMatches -> 30
                !isSmsSource && isCheckoutOrOrderScreen -> 25
                !isSmsSource && channelUpper == CaptureChannel.SCREEN -> 22
                !isSmsSource -> 20
                merchantMatches -> 15
                else -> 10
            }
            if (score > bestScore) {
                bestScore = score
                bestPlatform = platform
            }
        }
        return bestPlatform to bestScore
    }

    private fun merchantMatchesShoppingPlatform(merchant: String, platform: String): Boolean {
        val lower = merchant.trim().lowercase(Locale.ROOT)
        if (lower.isBlank()) return false
        return when (platform) {
            "拼多多" -> lower.contains("拼多多") || lower.contains("多多买菜") || lower.contains("寻梦")
            "淘宝" -> lower.contains("淘宝") || lower.contains("天猫") || lower.contains("闲鱼")
            "京东" -> lower.contains("京东") || lower.contains("京喜") || lower.contains("网银在线")
            "美团" -> lower.contains("美团") || lower.contains("大众点评") || lower.contains("三快在线")
            "饿了么" -> lower.contains("饿了么") || lower.contains("拉扎斯")
            "抖音" -> lower.contains("抖音") || lower.contains("合众易宝")
            "小红书" -> lower.contains("小红书") || lower.contains("行吟信息")
            "得物" -> lower.contains("得物") || lower.contains("识装")
            "唯品会" -> lower.contains("唯品会") || lower.contains("唯品")
            "盒马" -> lower.contains("盒马")
            "山姆" -> lower.contains("山姆")
            else -> lower.contains(platform.lowercase(Locale.ROOT))
        }
    }

    private fun mergeNotes(existingNote: String, incomingAccountHint: String, incomingNote: String): String {
        val base = existingNote.trim()
        val incoming = incomingNote.trim()

        val baseIsSmsOrNotif = isRawSmsOrGenericNotifBoilerplate(base)
        val baseIsGenericScreen = isGenericScreenBoilerplate(base)
        val baseIsBoilerplate = base.isNotBlank() && (baseIsSmsOrNotif || baseIsGenericScreen)

        val incomingIsSmsOrNotif = isRawSmsOrGenericNotifBoilerplate(incoming)
        val incomingIsGenericScreen = isGenericScreenBoilerplate(incoming)
        val incomingIsBoilerplate = incoming.isNotBlank() && (incomingIsSmsOrNotif || incomingIsGenericScreen)

        if (base.isBlank() && incoming.isBlank()) {
            return appendFinancialHints("", incomingAccountHint)
        }

        if (base.isBlank()) {
            return if (incomingIsBoilerplate) {
                appendFinancialHints("", incomingAccountHint, incoming)
            } else {
                appendFinancialHints(incoming, incomingAccountHint)
            }
        }

        if (incoming.isBlank()) {
            return if (baseIsGenericScreen) {
                appendFinancialHints("", incomingAccountHint, base)
            } else {
                appendFinancialHints(base, incomingAccountHint)
            }
        }

        if (!baseIsBoilerplate && incomingIsBoilerplate) {
            return appendFinancialHints(base, incomingAccountHint, incoming)
        }
        if (baseIsBoilerplate && !incomingIsBoilerplate) {
            return appendFinancialHints(incoming, incomingAccountHint, base)
        }

        if (baseIsBoilerplate && incomingIsBoilerplate) {
            val preferredBoilerplate = when {
                baseIsGenericScreen && !incomingIsGenericScreen -> {
                    if (hasSmsUrlOrDisclaimer(incoming)) "" else incoming
                }
                !baseIsGenericScreen && incomingIsGenericScreen -> {
                    if (hasSmsUrlOrDisclaimer(base)) "" else base
                }
                baseIsGenericScreen && incomingIsGenericScreen -> ""
                hasSmsUrlOrDisclaimer(base) && !hasSmsUrlOrDisclaimer(incoming) -> incoming
                else -> base
            }
            val discardedSource = if (preferredBoilerplate == incoming) base else incoming
            return appendFinancialHints(preferredBoilerplate, incomingAccountHint, discardedSource)
        }

        val extraIncomingParts = if (base.contains(incoming, ignoreCase = true)) {
            emptyList()
        } else {
            incoming.split(NOTE_PART_SPLIT_REGEX)
                .map { it.trim() }
                .filter { part ->
                    part.isNotEmpty() &&
                        !base.contains(part, ignoreCase = true) &&
                        !isRawSmsOrGenericNotifBoilerplate(part) &&
                        !isGenericScreenBoilerplateSegment(part)
                }
        }

        val combined = buildString {
            append(base)
            if (extraIncomingParts.isNotEmpty()) {
                append(" | ")
                append(extraIncomingParts.joinToString(" · "))
            }
        }
        return appendFinancialHints(combined, incomingAccountHint, incoming)
    }

    private fun appendFinancialHints(
        noteBody: String,
        incomingAccountHint: String,
        vararg discardedSources: String
    ): String {
        val base = noteBody.trim()
        val trimmedHint = incomingAccountHint.trim()
        val cardDigits = trimmedHint.takeIf { it.length == 4 && it.all(Char::isDigit) }
            ?: extractCardLast4FromNote(trimmedHint).takeIf { it.isNotBlank() }
            ?: discardedSources.firstNotNullOfOrNull { extractCardLast4FromNote(it) }.orEmpty()
        val hintTag = if (cardDigits.isNotBlank() && !base.contains(cardDigits, ignoreCase = true)) {
            "尾号$cardDigits"
        } else {
            ""
        }
        val orderNo = discardedSources.firstNotNullOfOrNull { src ->
            ORDER_NO_IN_NOTE_REGEX.find(src)?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotBlank() }
        }.orEmpty()
        val orderTag = if (orderNo.isNotBlank() && !base.contains(orderNo, ignoreCase = true)) {
            "单号:$orderNo"
        } else {
            ""
        }

        val combined = buildString {
            append(base)
            if (hintTag.isNotBlank() && !contains(hintTag)) {
                if (isNotEmpty()) append(" | ")
                append(hintTag)
            }
            if (orderTag.isNotBlank() && !contains(orderTag)) {
                if (isNotEmpty()) append(" | ")
                append(orderTag)
            }
        }
        return if (combined.length <= 200) combined else combined.take(197) + "..."
    }

    private fun hasConflictingCardLast4(
        existing: TransactionEntity,
        existingLog: RawCaptureLogEntity?,
        incomingDraft: ParsedBillDraft,
        incomingRawText: String
    ): Boolean {
        val existingLast4 = extractCardLast4FromNote(existing.note)
            .ifBlank { existingLog?.let { extractCardLast4FromNote("${it.title} ${it.content}") }.orEmpty() }
        if (existingLast4.isBlank()) return false
        val trimmedHint = incomingDraft.accountHint.trim()
        val incomingLast4 = trimmedHint.takeIf { it.length == 4 && it.all(Char::isDigit) }
            ?: extractCardLast4FromNote(trimmedHint).ifBlank {
                extractCardLast4FromNote(incomingDraft.note).ifBlank {
                    extractCardLast4FromNote(incomingRawText)
                }
            }
        if (incomingLast4.isBlank()) return false
        return existingLast4 != incomingLast4
    }

    private fun extractCardLast4FromNote(note: String): String {
        if (note.isBlank()) return ""
        return CARD_LAST4_CAPTURE_REGEX.find(note)?.groupValues?.getOrNull(1)?.trim().orEmpty()
    }

    private fun hasSmsUrlOrDisclaimer(note: String): Boolean {
        if (note.isBlank()) return false
        val lower = note.lowercase(Locale.ROOT)
        return RAW_SMS_URL_REGEX.containsMatchIn(lower) ||
            lower.contains("记账金额以账单显示为准") ||
            lower.contains("以账单显示为准") ||
            lower.contains("点击查看详情") ||
            lower.contains("详情请查")
    }

    private fun isRawSmsOrGenericNotifBoilerplate(note: String): Boolean {
        val trimmed = note.trim()
        if (trimmed.isEmpty()) return false
        val lower = trimmed.lowercase(Locale.ROOT)
        if (RAW_SMS_URL_REGEX.containsMatchIn(lower)) return true
        if (RAW_SMS_OR_NOTIF_BOILERPLATE_KEYWORDS.any { lower.contains(it) }) return true
        if (RAW_BANK_SMS_TEMPLATE_REGEX.containsMatchIn(trimmed)) return true
        return RAW_GENERIC_PAYMENT_NOTIF_REGEX.containsMatchIn(trimmed)
    }

    private fun isGenericScreenBoilerplate(note: String): Boolean {
        val trimmed = note.trim()
        if (trimmed.isEmpty()) return false
        val parts = trimmed.split(NOTE_BOILERPLATE_PART_SPLIT_REGEX)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        if (parts.isEmpty()) return true
        var hasScreenBoilerplate = false
        for (part in parts) {
            when {
                isGenericScreenBoilerplateSegment(part) -> hasScreenBoilerplate = true
                isPaymentHintOnlySegment(part) || ORDER_NO_IN_NOTE_REGEX.matches(part) -> Unit
                else -> return false
            }
        }
        return hasScreenBoilerplate
    }

    private fun isGenericScreenBoilerplateSegment(segment: String): Boolean {
        val stripped = TRAILING_SEGMENT_AMOUNT_REGEX.replace(segment.trim(), "").trim()
        if (stripped.isEmpty()) return true
        val lower = stripped.lowercase(Locale.ROOT)
        if (lower in GENERIC_SCREEN_EXACT_BOILERPLATE) return true
        if (GENERIC_SCREEN_ORDER_SHELL_REGEX.matches(lower)) return true
        return GENERIC_SCREEN_PROMO_CONTAINS.any { lower.contains(it) }
    }

    private fun isPaymentHintOnlySegment(segment: String): Boolean {
        val trimmed = segment.trim()
        if (trimmed.isEmpty()) return false
        return CARD_LAST4_CAPTURE_REGEX.matches(trimmed) ||
            PAYMENT_METHOD_SEGMENT_REGEX.matches(trimmed)
    }

    /**
     * 判断无显式时间或跨时段场景下，已有交易与电商/外卖订单详情页是否存在强关联（防止误并无平台标签的银行短信或不同门店）。
     */
    internal fun hasStrongEcommerceOrderAssociation(
        existing: TransactionEntity,
        existingLog: RawCaptureLogEntity?,
        incomingDraft: ParsedBillDraft,
        sourcePackage: String,
        incomingRawText: String = "",
        existingCategoryName: String = "",
        existingAccountName: String = "",
        incomingAccountName: String = ""
    ): Boolean {
        if (hasConflictingOrderNo(existing, existingLog, incomingDraft, sourcePackage)) {
            return false
        }
        val na = normalizeMerchantForMatch(existing.merchant)
        val nb = normalizeMerchantForMatch(incomingDraft.merchant)
        if (hasRedPacketConflict(
                existing = existing,
                incomingDraft = incomingDraft,
                existingLog = existingLog,
                incomingRawText = incomingRawText,
                na = na,
                nb = nb,
                incomingSourcePackage = sourcePackage,
                existingCategoryName = existingCategoryName,
                existingAccountName = existingAccountName,
                incomingAccountName = incomingAccountName
            )
        ) {
            return false
        }
        if (isRedPacketHintText(
                existing.merchant,
                existing.note,
                existingCategoryName,
                existingLog?.content.orEmpty(),
                existingLog?.title.orEmpty()
            ) ||
            isRedPacketHintText(incomingDraft.merchant, incomingDraft.note, incomingDraft.categoryName, incomingRawText)
        ) {
            return false
        }

        val merchantsDistinct = na.isNotBlank() && nb.isNotBlank() &&
            na != nb && !na.contains(nb) && !nb.contains(na)
        val bothAreDistinctConcreteStores = merchantsDistinct &&
            CONCRETE_STORE_SUFFIX_REGEX.containsMatchIn(na) &&
            CONCRETE_STORE_SUFFIX_REGEX.containsMatchIn(nb)
        val bothAreDistinctNonShellMerchants = merchantsDistinct &&
            !isPlatformOrCorporateShell(na) &&
            !isPlatformOrCorporateShell(nb)

        if (bothAreDistinctConcreteStores || bothAreDistinctNonShellMerchants) {
            return false
        }

        if (hasSameShoppingPlatformAssociation(
                existing = existing,
                existingLog = existingLog,
                incomingDraft = incomingDraft,
                sourcePackage = sourcePackage
            )
        ) {
            return true
        }

        val aIsConcrete = isNonGenericConcreteMerchant(na)
        val bIsConcrete = isNonGenericConcreteMerchant(nb)
        if (aIsConcrete && bIsConcrete && (na == nb || na.contains(nb) || nb.contains(na))) {
            return true
        }

        return hasConcreteStoreOrGoodsNoteAssociation(
            existing = existing,
            incomingDraft = incomingDraft,
            na = na,
            nb = nb
        )
    }

    private fun hasSameShoppingPlatformAssociation(
        existing: TransactionEntity,
        existingLog: RawCaptureLogEntity?,
        incomingDraft: ParsedBillDraft,
        sourcePackage: String
    ): Boolean {
        val pkgLower = sourcePackage.trim().lowercase(Locale.ROOT)
        val existingPkgLower = existingLog?.sourcePackage.orEmpty().trim().lowercase(Locale.ROOT)
        val incomingPkgPlatform = NATIVE_SHOPPING_PACKAGE_PLATFORMS[pkgLower]
        val existingPkgPlatform = NATIVE_SHOPPING_PACKAGE_PLATFORMS[existingPkgLower]

        val existingTags = TagTextCodec.parse(existing.tags).map { it.lowercase(Locale.ROOT) }.toSet()
        val incomingTags = TagTextCodec.parse(incomingDraft.tags).map { it.lowercase(Locale.ROOT) }.toSet()

        val existingSpecificPlatforms = extractSpecificShoppingPlatforms(
            pkgPlatform = existingPkgPlatform,
            tags = existingTags,
            merchant = existing.merchant
        )
        val incomingSpecificPlatforms = extractSpecificShoppingPlatforms(
            pkgPlatform = incomingPkgPlatform,
            tags = incomingTags,
            merchant = incomingDraft.merchant
        )

        if (existingSpecificPlatforms.isNotEmpty() &&
            incomingSpecificPlatforms.isNotEmpty() &&
            (existingSpecificPlatforms intersect incomingSpecificPlatforms).isEmpty()
        ) {
            return false
        }

        if ((existingSpecificPlatforms intersect incomingSpecificPlatforms).isNotEmpty()) {
            return true
        }
        if (existingPkgLower.isNotBlank() && pkgLower.isNotBlank() && existingPkgLower == pkgLower) {
            return true
        }

        val existingIsSms = existing.sourceType.equals(CaptureChannel.SMS, ignoreCase = true) ||
            SmsNotificationFilter.isSmsNotificationPackage(existingPkgLower) ||
            NUMERIC_SMS_SENDER_REGEX.matches(existingPkgLower)
        val sharedGenericPlatformTag = (existingTags intersect incomingTags).any { it in PLATFORM_MATCH_TAGS }
        if (sharedGenericPlatformTag &&
            !isBankIssuerShellMerchant(existing.merchant) &&
            !(existingIsSms && existing.merchant.isBlank())
        ) {
            return true
        }
        return false
    }

    private fun extractSpecificShoppingPlatforms(
        pkgPlatform: String?,
        tags: Set<String>,
        merchant: String
    ): Set<String> {
        val result = LinkedHashSet<String>()
        if (!pkgPlatform.isNullOrBlank()) {
            result.add(pkgPlatform)
        }
        for (tag in tags) {
            PLATFORM_TAG_TO_CANONICAL[tag]?.let { result.add(it) }
        }
        for (platform in LocalRuleParser.SHOPPING_PLATFORM_TAGS) {
            if (merchantMatchesShoppingPlatform(merchant, platform)) {
                result.add(platform)
            }
        }
        return result
    }

    private fun isPlatformOrCorporateShell(normMerchant: String): Boolean {
        if (normMerchant.isBlank()) return true
        if (isBankIssuerShellMerchant(normMerchant)) return true
        if (isGenericPlatformMerchant(normMerchant)) return true
        if (CORPORATE_SETTLEMENT_SHELL_REGEX.containsMatchIn(normMerchant)) return true
        return LocalRuleParser.SHOPPING_PLATFORM_TAGS.any {
            merchantMatchesShoppingPlatform(normMerchant, it)
        }
    }

    private fun isNonGenericConcreteMerchant(normMerchant: String): Boolean {
        if (normMerchant.length < 2) return false
        if (isBankIssuerShellMerchant(normMerchant)) return false
        if (normMerchant in GENERIC_MERCHANTS_LOWER) return false
        if (CORPORATE_SETTLEMENT_SHELL_REGEX.containsMatchIn(normMerchant)) return false
        return true
    }

    private fun hasConcreteStoreOrGoodsNoteAssociation(
        existing: TransactionEntity,
        incomingDraft: ParsedBillDraft,
        na: String,
        nb: String
    ): Boolean {
        val existingNoteLower = existing.note.trim().lowercase(Locale.ROOT)
        val incomingNoteLower = incomingDraft.note.trim().lowercase(Locale.ROOT)
        if (isNonGenericConcreteMerchant(nb) && nb.length >= 3 && existingNoteLower.contains(nb)) {
            return true
        }
        if (isNonGenericConcreteMerchant(na) && na.length >= 3 && incomingNoteLower.contains(na)) {
            return true
        }

        val existingTerms = extractMeaningfulNoteTerms(existing.note)
        val incomingTerms = extractMeaningfulNoteTerms(incomingDraft.note)
        if (existingTerms.isEmpty() || incomingTerms.isEmpty()) return false

        for (a in existingTerms) {
            for (b in incomingTerms) {
                if (a == b || a.contains(b) || b.contains(a)) {
                    return true
                }
                val common = findLongestValidCommonSubstring(a, b, minLen = 3)
                if (common != null) {
                    return true
                }
            }
        }
        return false
    }

    private fun extractMeaningfulNoteTerms(rawNote: String): List<String> {
        if (rawNote.isBlank()) return emptyList()
        return rawNote.split(NOTE_PART_SPLIT_REGEX)
            .asSequence()
            .map { part ->
                var s = part.trim()
                s = ORDER_NO_IN_NOTE_REGEX.replace(s, " ")
                s = CARD_LAST4_CAPTURE_REGEX.replace(s, " ")
                s = TRAILING_QUANTITY_SUFFIX_REGEX.replace(s, "")
                s.trim()
            }
            .filter { part ->
                part.length >= 3 &&
                    !isRawSmsOrGenericNotifBoilerplate(part) &&
                    !isGenericScreenBoilerplateSegment(part) &&
                    !isPaymentHintOnlySegment(part)
            }
            .flatMap { part ->
                val cleanedFiller = NOTE_PLATFORM_FILLER_REGEX.replace(part, " ").trim()
                val splitTokens = cleanedFiller.split(NOTE_SUBTOKEN_SPLIT_REGEX)
                    .map { it.trim() }
                    .filter { it.length >= 3 }
                (listOf(part, cleanedFiller) + splitTokens).asSequence()
            }
            .map { it.lowercase(Locale.ROOT) }
            .filter { isValidOrderNoteToken(it) }
            .distinct()
            .toList()
    }

    private fun isValidOrderNoteToken(token: String): Boolean {
        if (token.length < 3) return false
        if (token in GENERIC_NOTE_TERM_EXCLUSIONS) return false
        if (token in GENERIC_MERCHANTS_LOWER) return false
        if (PURE_NUMBER_REGEX.matches(token)) return false
        if (isBankIssuerShellMerchant(token)) return false
        return token.count { it.isLetter() } >= 2
    }

    private fun findLongestValidCommonSubstring(a: String, b: String, minLen: Int): String? {
        if (a.length < minLen || b.length < minLen) return null
        val dp = IntArray(b.length + 1)
        var bestLen = 0
        var bestEndInA = -1
        for (i in 1..a.length) {
            var prevDiag = 0
            for (j in 1..b.length) {
                val temp = dp[j]
                if (a[i - 1] == b[j - 1]) {
                    dp[j] = prevDiag + 1
                    if (dp[j] > bestLen) {
                        bestLen = dp[j]
                        bestEndInA = i
                    }
                } else {
                    dp[j] = 0
                }
                prevDiag = temp
            }
        }
        if (bestLen < minLen || bestEndInA < bestLen) return null
        val candidate = a.substring(bestEndInA - bestLen, bestEndInA).trim()
        return candidate.takeIf { isValidOrderNoteToken(it) }
    }

    private fun hasRedPacketConflict(
        existing: TransactionEntity,
        incomingDraft: ParsedBillDraft,
        existingLog: RawCaptureLogEntity?,
        incomingRawText: String,
        na: String,
        nb: String,
        incomingSourcePackage: String = "",
        existingCategoryName: String = "",
        existingAccountName: String = "",
        incomingAccountName: String = ""
    ): Boolean {
        // 若双方均含明确的红包发送者且互不相同（如 来自张三的红包 vs 来自李四的红包），严禁误并
        val existingSender = extractRedPacketSender(existing.note, existingLog?.content.orEmpty())
        val incomingSender = extractRedPacketSender(incomingDraft.note, incomingRawText)
        if (existingSender.isNotBlank() && incomingSender.isNotBlank()) {
            val sa = existingSender.lowercase(Locale.ROOT)
            val sb = incomingSender.lowercase(Locale.ROOT)
            if (sa != sb && !sa.contains(sb) && !sb.contains(sa)) {
                return true
            }
        }

        // 若双方均含明确的群红包明细且身份特征冲突（抢光摘要/手气最佳/领取人集合无交集），严禁误并
        if (existingLog != null &&
            existingLog.content.isNotBlank() &&
            incomingRawText.isNotBlank() &&
            hasConflictingGroupRedPacketDetail(existingLog.content, incomingRawText)
        ) {
            return true
        }

        // 若一方是明确带发送者的红包，另一方带有非泛化商户名（如另一人名或真实商业门店）且与发送者完全无关，则不误并
        val existingIsRedPacket = isRedPacketHintText(
            existing.merchant,
            existing.note,
            existingCategoryName,
            existingLog?.content.orEmpty(),
            existingLog?.title.orEmpty()
        )
        val incomingIsRedPacket = isRedPacketHintText(
            incomingDraft.merchant,
            incomingDraft.note,
            incomingDraft.categoryName,
            incomingRawText
        )
        if (existingIsRedPacket && incomingIsRedPacket) {
            val existingWallet = detectRedPacketWallet(
                existing.merchant,
                existingLog?.sourcePackage.orEmpty(),
                existing.note,
                existingLog?.content.orEmpty(),
                existingAccountName
            )
            val incomingWallet = detectRedPacketWallet(
                incomingDraft.merchant,
                incomingSourcePackage,
                incomingDraft.note,
                incomingRawText,
                incomingAccountName
            )
            if (existingWallet.isNotBlank() && incomingWallet.isNotBlank() && existingWallet != incomingWallet) {
                return true
            }
        }
        if (incomingIsRedPacket && incomingSender.isNotBlank() &&
            na.isNotBlank() && !isGenericPlatformMerchant(na)
        ) {
            val s = incomingSender.lowercase(Locale.ROOT)
            if (na != s && !na.contains(s) && !s.contains(na)) {
                return true
            }
        }
        if (existingIsRedPacket && existingSender.isNotBlank() &&
            nb.isNotBlank() && !isGenericPlatformMerchant(nb)
        ) {
            val s = existingSender.lowercase(Locale.ROOT)
            if (nb != s && !nb.contains(s) && !s.contains(nb)) {
                return true
            }
        }
        return false
    }

    internal fun isMerchantCompatible(
        existing: TransactionEntity,
        incomingDraft: ParsedBillDraft,
        allowPlatformShellMerge: Boolean,
        existingLog: RawCaptureLogEntity? = null,
        incomingRawText: String = "",
        incomingSourcePackage: String = "",
        existingCategoryName: String = "",
        existingAccountName: String = "",
        incomingAccountName: String = ""
    ): Boolean {
        val na = normalizeMerchantForMatch(existing.merchant)
        val nb = normalizeMerchantForMatch(incomingDraft.merchant)

        if (hasRedPacketConflict(
                existing = existing,
                incomingDraft = incomingDraft,
                existingLog = existingLog,
                incomingRawText = incomingRawText,
                na = na,
                nb = nb,
                incomingSourcePackage = incomingSourcePackage,
                existingCategoryName = existingCategoryName,
                existingAccountName = existingAccountName,
                incomingAccountName = incomingAccountName
            )
        ) {
            return false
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
        private val SAME_PACKAGE_ORDER_DETAIL_ELIGIBLE_PARSERS = setOf(
            "SCREEN_ORDER_DETAIL",
            "SCREEN_CHECKOUT_CONFIRMED",
            "SCREEN_PAY_SUCCESS"
        )
        const val DEFAULT_FX_TOLERANCE_BPS = 500 // 5.00%
        private const val SAME_CURRENCY_TOLERANCE_MICROS = 100L // 0.01 元容差
        private const val SMALL_EXACT_AMOUNT_THRESHOLD_MICROS = 10_000L // 1.00 元以下必须精确匹配
        private const val MIN_FX_TOLERANCE_MICROS = 1_000L // 0.10 元最低容差

        private val CORPORATE_SETTLEMENT_SHELL_REGEX = Regex(
            "(?:有限公司|有限责任公司|股份有限公司|信息技术|网络科技|电子商务|信息科技|科技公司|特约商户|收款商户|商户收款|平台商户)$"
        )
        private val TRAILING_QUANTITY_SUFFIX_REGEX = Regex("\\s*[x×*]\\s*\\d+\\s*$", RegexOption.IGNORE_CASE)
        private val NOTE_SUBTOKEN_SPLIT_REGEX = Regex("[\\s,，;；/()（）\\[\\]【】]+")
        private val NOTE_PLATFORM_FILLER_REGEX = Regex(
            "(?:在|从|去)?(?:拼多多|淘宝|天猫|京东|美团|饿了么|抖音|小红书|得物|唯品会|盒马|山姆|微信|支付宝)?(?:购买了?|买了?个?|下单了?|网购了?|点的|买的|的)"
        )

        private val CARD_HINT_REGEX = Regex(
            "(?:尾号|末四位|ending\\s+in|(?:信用|储蓄|借记|贷记|银行)卡(?:尾号)?|(?:账户|账号)(?:尾号)?)\\s*\\d{4}(?!\\d|\\.|元|块)",
            RegexOption.IGNORE_CASE
        )
        private val CARD_LAST4_CAPTURE_REGEX = Regex(
            "(?:尾号|末四位|ending\\s+in|(?:信用|储蓄|借记|贷记|银行)卡(?:尾号)?|(?:账户|账号)(?:尾号)?)\\s*[(（]?\\s*(\\d{4})\\s*[)）]?(?!\\d|\\.|元|块)",
            RegexOption.IGNORE_CASE
        )
        private val NOTE_PART_SPLIT_REGEX = Regex("\\s*(?:·|\\|)\\s*")
        private val NOTE_BOILERPLATE_PART_SPLIT_REGEX = Regex("\\s*(?:·|\\||、|,|，|;|；)\\s*")
        private val TRAILING_SEGMENT_AMOUNT_REGEX = Regex(
            "\\s*(?:[¥￥$€£₩]\\s*[0-9]+(?:,[0-9]{3})*(?:\\.[0-9]{1,2})?|[0-9]+(?:\\.[0-9]{1,2})?\\s*元)$",
            RegexOption.IGNORE_CASE
        )
        private val CONCRETE_STORE_SUFFIX_REGEX = Regex("(?:旗舰店|专卖店|专营店|官方店|自营店|大药房|便利店|门店|店[)）]?)$")
        private val NUMERIC_SMS_SENDER_REGEX = Regex("^\\+?\\d{4,15}$")

        private val RAW_SMS_URL_REGEX = Regex(
            "(?:https?://|www\\.|\\b(?:pf1|t|dwz|url|u|mrw)\\.cn/)",
            RegexOption.IGNORE_CASE
        )

        private val RAW_SMS_OR_NOTIF_BOILERPLATE_KEYWORDS = listOf(
            "记账金额以账单显示为准", "以账单显示为准",
            "点击查看详情", "详情请查", "详情请见", "详情请登录", "详情点击",
            "交易提醒", "动账提醒", "消费提醒", "账户变动提醒",
            "账单提醒", "支出提醒", "扣款提醒", "入账提醒", "余额变动提醒",
            "您尾号", "您账户", "可用余额", "当前余额", "账户余额", "卡内余额", "卡上余额", "剩余余额",
            "回td退订", "退订回"
        )

        private val RAW_BANK_SMS_TEMPLATE_REGEX = Regex(
            "(?:【[^】]{2,16}(?:银行|信用卡|农信社|邮储)[^】]*】.*(?:消费|支出|扣款|入账|退款|转出|转入|尾号|信用卡|储蓄卡|借记卡)|(?:信用卡|储蓄卡|借记卡|贷记卡|银行卡|尾号)\\s*\\d{4}.*(?:消费|支出|扣款|入账|退款|转出|转入|交易).*(?:元|rmb|cny|usd|sgd|eur|gbp|jpy|hkd|\\d+(?:\\.\\d{1,2})?))",
            RegexOption.IGNORE_CASE
        )

        private val RAW_GENERIC_PAYMENT_NOTIF_REGEX = Regex(
            "(?:^微信支付\\s*[:：]\\s*向|^微信支付(?:收款|凭证|通知)|^支付宝交易提醒|^(?:微信支付|支付宝|云闪付)?\\s*[:：]?\\s*(?:你向|您已向|您已成功向|向)\\s*.{1,32}?付款\\s*[¥￥$]?\\d)",
            RegexOption.IGNORE_CASE
        )

        private val GENERIC_SCREEN_EXACT_BOILERPLATE = setOf(
            "在线支付", "在线付款", "在线下单", "线上支付", "线上付款",
            "货到付款", "免密支付", "快捷支付", "扫码支付", "组合支付", "分期付款",
            "白条支付", "京东支付", "微信支付", "支付宝支付", "银行卡支付", "信用卡支付", "零钱支付", "余额支付",
            "支付成功", "付款成功", "下单成功", "交易成功", "交易完成", "支付完成", "付款完成",
            "确认付款", "确认支付", "立即支付", "立即付款", "去支付", "去付款",
            "付款详情", "收银台", "等待买家付款", "待付款", "查看订单",
            "点击去查看订单详情", "查看订单详情", "去查看订单", "返回首页", "回到首页",
            "继续购物", "完成", "稍等一下", "稍等一下...", "正在支付", "使用密码",
            "购物车结算", "合并付款", "合并支付", "待付款订单", "待支付订单",
            "商场订单", "平台订单", "购买商品", "商品购买", "默认商品", "未知商品", "暂无商品", "无商品",
            "无可用优惠", "享优惠", "立即领取", "点击领百元券", "以旧换新", "摇一摇有优惠", "摇一摇"
        )

        private val GENERIC_SCREEN_PROMO_CONTAINS = listOf(
            "点击领", "立即领取", "去领取", "免费领", "马上领", "一键领取",
            "领百元券", "领神券", "领优惠券", "领券", "立减金", "百元券", "优惠券", "代金券", "红包雨",
            "以旧换新", "本单可享", "最高补贴", "国家补贴", "政府补贴", "换新补贴",
            "摇一摇有优惠", "摇一摇", "去看看", "去抽奖", "抽免单",
            "猜你喜欢", "为你推荐", "看了又看", "百亿补贴精选",
            "开通plus", "开通省钱卡", "省钱卡", "邀请好友", "分享领"
        )

        private val GENERIC_SCREEN_ORDER_SHELL_REGEX = Regex(
            "^(?:拼多多|淘宝|天猫|淘宝闪购|京东|京东商城|京东自营|美团|美团外卖|饿了么|抖音|抖音商城|小红书|得物|唯品会|盒马|盒马鲜生|山姆|山姆会员商店|线上购物|网上购物|在线购物|网购|普通|默认)?(?:平台|商城)?(?:订单|商品|订单商品|消费|购物|结算)$",
            RegexOption.IGNORE_CASE
        )

        private val PAYMENT_METHOD_SEGMENT_REGEX = Regex(
            "^(?:蚂蚁花呗|花呗支付|花呗|网商银行|余额宝|余利宝|支付宝余额|账户余额|微信零钱|零钱通|零钱|微众银行|支付宝|微信支付|微信|(?:QQ|qq)(?:钱包|余额)|财付通|云闪付|(?:中国)?[\\u4e00-\\u9fa5]{2,8}银行)(?:储蓄卡|借记卡|信用卡|快捷支付|支付)?(?:\\s*[(（](?:尾号)?\\d{4}[)）])?$"
        )

        private val NATIVE_SHOPPING_PACKAGE_PLATFORMS: Map<String, String> = mapOf(
            "com.xunmeng.pinduoduo" to "拼多多",
            "com.taobao.taobao" to "淘宝",
            "com.tmall.wireless" to "淘宝",
            "com.taobao.idlefish" to "淘宝",
            "com.jingdong.app.mall" to "京东",
            "com.jd.jrapp" to "京东",
            "com.sankuai.meituan" to "美团",
            "com.sankuai.meituan.takeoutnew" to "美团",
            "com.dianping.v1" to "美团",
            "me.ele" to "饿了么",
            "com.ss.android.ugc.aweme" to "抖音",
            "com.ss.android.ugc.aweme.lite" to "抖音",
            "com.xingin.xhs" to "小红书",
            "com.shizhuang.duapp" to "得物",
            "com.achievo.vipshop" to "唯品会",
            "com.wudaokou.hippo" to "盒马",
            "cn.samsclub.app" to "山姆"
        )

        private val NON_PAYMENT_ORDER_PACKAGES = setOf(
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

        private val PAYMENT_WALLET_PACKAGES = setOf(
            "com.eg.android.alipaygphone",
            "com.tencent.mm",
            "com.tencent.mobileqq",
            "com.tencent.tim",
            "com.unionpay"
        )

        private val GENERIC_WALLET_ACCOUNT_NAMES = setOf(
            "支付宝", "微信零钱", "微信", "微信支付"
        )

        private val GENERIC_MERCHANTS = setOf(
            "微信支付", "微信转账", "微信红包", "支付宝红包", "QQ红包", "qq红包", "口令红包", "转账", "红包",
            "支付宝", "QQ钱包", "网上消费", "银联消费", "快捷支付", "消费", "刷卡消费",
            "拼多多平台商户", "淘宝平台商户", "天猫平台商户", "京东平台商户", "美团平台商户",
            "抖音平台商户", "饿了么平台商户", "小红书平台商户", "得物平台商户", "唯品会平台商户",
            "盒马平台商户", "山姆平台商户",
            "北京三快在线", "三快在线", "上海拉扎斯", "拉扎斯", "财付通",
            "上海寻梦信息技术", "寻梦信息技术", "浙江淘宝网络", "浙江天猫技术", "北京京东世纪信息",
            "合众易宝", "网银在线", "抖音支付",
            "行吟信息", "识装",
            "淘宝闪购", "美团外卖",
            "拼多多", "淘宝", "天猫", "闲鱼", "京东", "美团", "大众点评", "饿了么",
            "抖音", "抖音商城", "小红书", "小红书商城", "得物", "得物app",
            "唯品会", "盒马", "盒马鲜生", "山姆", "山姆会员商店", "山姆会员店"
        )

        internal fun isGenericPlatformMerchant(raw: String): Boolean {
            val norm = normalizeMerchantForMatch(raw)
            if (norm.isBlank()) return false
            return GENERIC_MERCHANTS.any { norm.contains(it, ignoreCase = true) }
        }

        private val PLATFORM_MATCH_TAGS = LocalRuleParser.SHOPPING_PLATFORM_TAGS + setOf(
            "天猫", "外卖", "网购"
        )

        private val PLATFORM_TAG_TO_CANONICAL: Map<String, String> =
            LocalRuleParser.SHOPPING_PLATFORM_TAGS.associateBy { it.lowercase(Locale.ROOT) } +
                mapOf("天猫" to "淘宝")

        private val GENERIC_MERCHANTS_LOWER: Set<String> =
            GENERIC_MERCHANTS.map { it.lowercase(Locale.ROOT) }.toSet() + setOf(
                "手工记账", "现金消费", "未知商户", "其他商户", "默认商户", "扫码消费", "扫码付款", "二维码收款"
            )

        private val GENERIC_NOTE_TERM_EXCLUSIONS = setOf(
            "旗舰店", "专卖店", "专营店", "官方店", "自营店", "大药房", "便利店", "有限公司",
            "淘宝网", "淘宝闪购", "京东自营", "美团外卖", "小红书", "唯品会", "盒马鲜生", "山姆会员",
            "支付宝", "支付宝余额", "支付宝红包", "qq红包", "qq钱包", "口令红包", "微信支付", "微信零钱", "微信红包", "微信转账", "云闪付", "银行卡", "信用卡", "储蓄卡",
            "借记卡", "花呗支付", "余额宝", "人民币", "实付款", "商品总价", "优惠券", "百亿补贴", "已优惠",
            "打包费", "配送费", "订单号", "交易单号", "订单详情", "支付成功", "付款成功", "交易成功",
            "买家已付款", "卖家已发货", "商家已发货", "待收货", "已签收", "已完成", "手工记账", "默认商品",
            "购买商品", "平台订单", "商场订单"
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
