package com.yubrae.app.capture

import com.yubrae.app.core.contract.CaptureInput
import com.yubrae.app.core.contract.ParsedBillDraft
import com.yubrae.app.core.model.CurrencyCatalog
import com.yubrae.app.core.model.MoneyAmount
import com.yubrae.app.data.db.AccountAliasEntity
import com.yubrae.app.data.db.AccountEntity
import com.yubrae.app.data.db.AccountGroup
import com.yubrae.app.data.db.CaptureChannel
import com.yubrae.app.data.db.CategoryEntity
import com.yubrae.app.data.db.TransactionType
import com.yubrae.app.data.prefs.AppSettings
import com.yubrae.app.domain.PresetCatalog
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

/**
 * 一句话语音/自然语言多笔智能记账解析器：
 * - 纯 JVM 可测入口：[parseLocalBatch]；
 * - 优先走大模型拆单、失败/未启用自动回退本地规则的入口：[parseSmartInput]。
 */
class SmartInputParser(
    private val localRuleParser: LocalRuleParser = LocalRuleParser(),
    private val llmBillParser: LlmBillParser? = null,
    private val zoneId: ZoneId = ZoneId.systemDefault()
) {

    suspend fun parseSmartInput(
        text: String,
        settings: AppSettings,
        accounts: List<AccountEntity>,
        categories: List<CategoryEntity>,
        aliases: List<AccountAliasEntity> = emptyList(),
        nowMillis: Long = System.currentTimeMillis()
    ): List<ParsedBillDraft> {
        val cleanText = text.trim()
        if (cleanText.isEmpty()) return emptyList()

        if (localRuleParser.isSingleRefundNotice(cleanText) || localRuleParser.isIncompletePayment("", cleanText)) {
            return parseLocalBatch(cleanText, accounts, categories, aliases, nowMillis)
        }

        if (settings.llmEnabled && llmBillParser != null && hasUsableLlmConfig(settings)) {
            val aiResult = llmBillParser.parseNaturalLanguageBatch(
                text = cleanText,
                settings = settings,
                accounts = accounts,
                categories = categories,
                nowMillis = nowMillis
            )
            val aiDrafts = aiResult.getOrNull()
            if (!aiDrafts.isNullOrEmpty()) {
                return aiDrafts
            }
        }

        return parseLocalBatch(
            text = cleanText,
            accounts = accounts,
            categories = categories,
            aliases = aliases,
            nowMillis = nowMillis
        )
    }

    fun parseLocalBatch(
        text: String,
        accounts: List<AccountEntity>,
        categories: List<CategoryEntity>,
        aliases: List<AccountAliasEntity> = emptyList(),
        nowMillis: Long = System.currentTimeMillis()
    ): List<ParsedBillDraft> {
        val cleanText = text.trim()
        if (cleanText.isEmpty()) return emptyList()

        val activeAccounts = accounts.filter { !it.archived }
        // 粘贴多条通知时逐行检查状态，单条内的原消费和实退金额属于同一笔退款；结构化银行/支付短信保持整行不按逗号切碎。
        val rawSegments = cleanText.lines().flatMap { line ->
            when {
                localRuleParser.isIncompletePayment("", line) -> emptyList()
                localRuleParser.isSingleRefundNotice(line) -> listOf(line)
                isStructuredBankOrPaymentNotice(line) -> listOf(line)
                else -> splitClauses(line)
            }
        }
        if (rawSegments.isEmpty()) return emptyList()

        val results = mutableListOf<ParsedBillDraft>()
        var inheritedDayOffset = 0
        var pendingPrefix = ""

        for (rawSegment in rawSegments) {
            val segment = rawSegment.trim()
            if (segment.isEmpty()) continue

            val explicitDayOffset = detectDayOffset(segment)
            if (explicitDayOffset != null) {
                inheritedDayOffset = explicitDayOffset
            }

            val normalizedAmountText = normalizeColloquialChineseMoney(segment)
            val hasAnyDigit = normalizedAmountText.any { it.isDigit() }
            if (!hasAnyDigit) {
                if (!isPureTimeOrDatePhrase(segment)) {
                    pendingPrefix = if (pendingPrefix.isBlank()) segment else "$pendingPrefix $segment"
                }
                continue
            }

            val combinedClause = if (pendingPrefix.isNotBlank()) {
                "$pendingPrefix $segment"
            } else {
                segment
            }
            pendingPrefix = ""

            val draft = parseSingleClause(
                clause = combinedClause,
                effectiveDayOffset = explicitDayOffset ?: inheritedDayOffset,
                accounts = activeAccounts,
                categories = categories,
                aliases = aliases,
                nowMillis = nowMillis
            )
            if (draft != null) {
                results.add(draft)
            }
        }

        return results
    }

    private fun parseSingleClause(
        clause: String,
        effectiveDayOffset: Int,
        accounts: List<AccountEntity>,
        categories: List<CategoryEntity>,
        aliases: List<AccountAliasEntity>,
        nowMillis: Long
    ): ParsedBillDraft? {
        val normalizedClause = normalizeColloquialChineseMoney(clause)
        val clauseTimestamp = resolveClauseTimestamp(normalizedClause, effectiveDayOffset, nowMillis)

        if (localRuleParser.hasSettledRefundAmount(normalizedClause)) {
            val input = CaptureInput(CaptureChannel.SHARE, "smart_input", "", normalizedClause, clauseTimestamp)
            return localRuleParser.parseHeuristicallyOnly(input, aliases, accounts, categories)
                ?.copy(parserUsed = "LOCAL_SMART_INPUT")
        }

        val strippedForAmount = stripNonAmountTokens(normalizedClause, accounts)
        val amountMatch = extractAmountAndCurrency(strippedForAmount, normalizedClause) ?: return null
        val (amountMicros, currency, matchedToken) = amountMatch
        if (amountMicros <= 0L) return null

        // “分类名 + 金额”本身就是完整的记账指令，优先使用它指定的分类和收支方向。
        val title = normalizedClause.replace(matchedToken, "").trim()
        val presetType = PresetCatalog.categories.firstOrNull { group ->
            group.name.equals(title, true) || group.previousName.equals(title, true) || group.children.any {
                it.name.equals(title, true) || it.previousName.equals(title, true)
            }
        }?.type
        val explicitCategory = if (presetType != null) {
            findExactCategoryMatch(title, categories.filter { it.type == presetType })
        } else {
            // 同名分类有歧义时仍按语义判断，唯一的自建分类可以直接指定收支方向。
            findExactCategoryMatch(title, categories)
        }
        val txType = explicitCategory?.type ?: presetType ?: inferTransactionType(normalizedClause)
        val transferPair = if (txType == TransactionType.TRANSFER) {
            // 金额可能正好隔开收款人和付款账户，保留分隔，避免把“张三 微信”当成一个账户。
            extractTransferAccounts(normalizedClause.replaceFirst(matchedToken, " ").trim(), accounts, aliases, currency)
        } else {
            null
        }

        val accountHint = localRuleParser.extractAccountHint(normalizedClause)
        val accountId = if (transferPair != null) transferPair.first else resolveSmartAccountId(
            clause = normalizedClause,
            accountHint = accountHint,
            currency = currency,
            aliases = aliases,
            accounts = accounts,
            allowFallback = txType != TransactionType.TRANSFER
        )
        val transferTarget = transferPair?.second
        val resolvedAccountName = accountId?.let { id ->
            accounts.firstOrNull { it.id == id }?.name
        }.orEmpty()

        val merchant = extractCleanMerchant(
            clause = normalizedClause,
            matchedAmountToken = matchedToken,
            txType = txType,
            transferTargetName = transferTarget?.name.orEmpty(),
            resolvedAccountName = resolvedAccountName
        )

        val (resolvedCategoryId, resolvedCategoryName) = if (txType == TransactionType.TRANSFER) {
            null to ""
        } else {
            val defaultCat = if (txType == TransactionType.INCOME) "其他收入" else "其他支出"
            val augmentedContext = augmentCategoryKeywords(normalizedClause)
            val cat = explicitCategory ?: localRuleParser.resolveCategory(
                type = txType,
                merchant = merchant,
                fullText = augmentedContext,
                ruleDefaultCategoryName = defaultCat,
                categories = categories
            )
            cat?.id to (cat?.name ?: defaultCat)
        }

        val autoTags = if (txType == TransactionType.TRANSFER) {
            ""
        } else {
            localRuleParser.inferAutoTags(
                sourcePackage = "smart_input",
                merchant = merchant,
                fullText = normalizedClause,
                categoryName = resolvedCategoryName,
                currency = currency
            )
        }
        val settledAccountAmountMicros = if (txType == TransactionType.TRANSFER) {
            null
        } else {
            localRuleParser.resolveSettledAccountAmountMicros(
                text = normalizedClause,
                origCurrency = currency,
                accountId = accountId,
                accounts = accounts
            )
        }
        val cleanNote = if (isStructuredBankOrPaymentNotice(clause)) {
            LocalRuleParser.cleanSingleChannelNote(
                rawNote = clause,
                merchant = merchant,
                accountHint = accountHint,
                maxLength = 80
            )
        } else {
            clause.trim().take(80)
        }

        return ParsedBillDraft(
            type = txType,
            origAmountMicros = amountMicros,
            origCurrency = currency,
            accountId = accountId,
            accountHint = transferTarget?.let { "->${it.name}" } ?: accountHint,
            toAccountId = transferTarget?.id,
            toAccountHint = transferTarget?.name.orEmpty(),
            categoryId = resolvedCategoryId,
            categoryName = resolvedCategoryName,
            merchant = merchant,
            note = cleanNote,
            timestamp = clauseTimestamp,
            confidence = 0.86f,
            parserUsed = "LOCAL_SMART_INPUT",
            manualAccountAmountMicros = settledAccountAmountMicros,
            tags = autoTags
        )
    }

    private fun splitClauses(text: String): List<String> {
        val primaryPieces = PRIMARY_SPLIT_REGEX.split(text)
        val finalPieces = mutableListOf<String>()
        for (piece in primaryPieces) {
            val subPieces = CONNECTOR_SPLIT_REGEX.split(piece)
            for (sub in subPieces) {
                val trimmed = sub.trim()
                if (trimmed.isNotEmpty()) {
                    finalPieces.add(trimmed)
                }
            }
        }
        return finalPieces
    }

    internal fun normalizeColloquialChineseMoney(text: String): String {
        var s = ARABIC_YUAN_JIAO_REGEX.replace(text) { m ->
            val fen = m.groupValues[3]
            if (fen.isNotEmpty()) "${m.groupValues[1]}.${m.groupValues[2]}${fen}元"
            else "${m.groupValues[1]}.${m.groupValues[2]}元"
        }
        s = ARABIC_YUAN_ONLY_REGEX.replace(s) { m ->
            "${m.groupValues[1]}元"
        }
        s = normalizeChineseNumeralsToMoney(s)
        return s
    }

    private fun normalizeChineseNumeralsToMoney(text: String): String {
        var s = text

        // 1) 外币中文数字（例如：十美元、两百日元）
        s = CN_FX_REGEX.replace(s) { m ->
            if (isProtectedNonMoneyToken(m.value)) return@replace m.value
            val num = parseChineseNumber(m.groupValues[1]) ?: return@replace m.value
            "${formatAmountNumber(num)}${m.groupValues[2]}"
        }

        // 2) 元/块 + 角/分口语（例如：九块五、九块五毛、九块零五、九块半、九块五毛钱）
        s = CN_YUAN_FRAC_REGEX.replace(s) { m ->
            val prefix = m.groupValues[1]
            val yuanNum = parseChineseNumber(m.groupValues[2]) ?: return@replace m.value
            val fracToken = m.groupValues[3]
            val unitWord = m.groupValues[4]
            val jiaoStr = m.groupValues[5]
            val fenStr = m.groupValues[6]
            val suffix = m.groupValues[7]
            if (isProtectedNonMoneyToken(m.groupValues[2] + unitWord)) return@replace m.value

            val total = if (fracToken == "半") {
                yuanNum + 0.5
            } else if (fracToken.startsWith("零") && fracToken.length >= 2) {
                val fenDigit = parseChineseSingleDigit(fracToken.last().toString()) ?: return@replace m.value
                yuanNum + fenDigit / 100.0
            } else {
                val jiao = parseChineseSingleDigit(jiaoStr) ?: return@replace m.value
                val fen = if (fenStr.isNotEmpty()) parseChineseSingleDigit(fenStr) ?: 0 else 0
                yuanNum + jiao / 10.0 + fen / 100.0
            }
            "$prefix${formatAmountNumber(total)}元$suffix"
        }

        // 3) 中文数字 + 元/圆/块钱/块（区分“一块蛋糕”等量词与“九块钱/花了九块/九块”金额）
        s = CN_YUAN_REGEX.replace(s) { m ->
            val verb = m.groupValues[1]
            val cnPart = m.groupValues[2]
            val unitPart = m.groupValues[3]
            val lookaheadStart = m.range.last + 1
            val after = if (lookaheadStart < s.length) s.substring(lookaheadStart) else ""

            if (isProtectedNonMoneyToken(cnPart + unitPart)) return@replace m.value
            if (unitPart == "块" && verb.isEmpty()) {
                val boundaryOk = after.isEmpty() || CN_BARELY_KUAI_AFTER_REGEX.containsMatchIn(after)
                if (!boundaryOk) return@replace m.value
                if (cnPart == "半") return@replace m.value
            }
            val num = parseChineseNumber(cnPart) ?: return@replace m.value
            "$verb${formatAmountNumber(num)}元"
        }

        // 4) 中文数字 + 毛/角/分（保护“九毛九”）
        s = CN_SMALL_RMB_REGEX.replace(s) { m ->
            if (isProtectedNonMoneyToken(m.value)) return@replace m.value
            if (m.value == "九毛九") return@replace m.value
            val mainDigit = parseChineseSingleDigit(m.groupValues[1]) ?: return@replace m.value
            val unit = m.groupValues[2]
            val subDigit = if (m.groupValues[3].isNotEmpty()) parseChineseSingleDigit(m.groupValues[3]) ?: 0 else 0
            val amount = when (unit) {
                "毛", "角" -> mainDigit / 10.0 + subDigit / 100.0
                "分" -> mainDigit / 100.0
                else -> return@replace m.value
            }
            "${formatAmountNumber(amount)}元"
        }

        // 5) 消费动词锚定的无单位中文数字（如：打车花了二十、花了三十买水；排除“花了三天/两个小时”）
        s = VERB_ANCHORED_CN_REGEX.replace(s) { m ->
            val verb = m.groupValues[1]
            val cnPart = m.groupValues[2]
            val lookaheadStart = m.range.last + 1
            val after = if (lookaheadStart < s.length) s.substring(lookaheadStart) else ""
            if (after.isNotEmpty() && NON_MONEY_CLASSIFIER_AFTER_REGEX.containsMatchIn(after)) {
                return@replace m.value
            }
            if (cnPart == "半") return@replace m.value
            val num = parseChineseNumber(cnPart) ?: return@replace m.value
            "$verb${formatAmountNumber(num)}元"
        }

        return s
    }

    private fun isProtectedNonMoneyToken(token: String): Boolean {
        return token == "九毛九" || token.contains("星期") || token.contains("号") || token.contains("线")
    }

    private fun formatAmountNumber(value: Double): String {
        val rounded = kotlin.math.round(value * 100.0) / 100.0
        val longVal = rounded.toLong()
        if (kotlin.math.abs(rounded - longVal.toDouble()) < 1e-6) {
            return longVal.toString()
        }
        return String.format(java.util.Locale.US, "%.2f", rounded).trimEnd('0').trimEnd('.')
    }

    private fun parseChineseSingleDigit(ch: String): Int? = when (ch) {
        "零", "〇" -> 0
        "一", "壹" -> 1
        "二", "两", "俩", "贰" -> 2
        "三", "叁" -> 3
        "四", "肆" -> 4
        "五", "伍" -> 5
        "六", "陆" -> 6
        "七", "柒" -> 7
        "八", "捌" -> 8
        "九", "玖" -> 9
        else -> null
    }

    private fun parseChineseNumber(raw: String): Double? {
        if (raw.isBlank()) return null
        if (raw == "半") return 0.5
        val dotParts = raw.split('点')
        if (dotParts.size > 2) return null

        val intVal = parseChineseInteger(dotParts[0]) ?: return null
        if (dotParts.size == 1) return intVal.toDouble()

        val fracStr = dotParts[1]
        if (fracStr.isEmpty()) return null
        if (fracStr == "半") return intVal + 0.5
        var frac = 0.0
        var scale = 0.1
        for (c in fracStr) {
            val d = parseChineseSingleDigit(c.toString()) ?: return null
            frac += d * scale
            scale *= 0.1
        }
        return intVal + frac
    }

    private fun parseChineseInteger(raw: String): Long? {
        if (raw.isEmpty()) return null
        if (raw == "零" || raw == "〇") return 0L
        var total = 0L
        var section = 0L
        var current = -1L
        var lastUnit = 0L
        var sawZero = false

        for (c in raw) {
            val s = c.toString()
            val d = parseChineseSingleDigit(s)
            if (d != null) {
                if (d == 0) {
                    sawZero = true
                    current = -1L
                } else {
                    if (current > 0L) return null
                    current = d.toLong()
                }
                continue
            }
            when (c) {
                '十', '拾' -> {
                    val v = if (current <= 0L) 1L else current
                    section += v * 10L
                    current = -1L
                    lastUnit = 10L
                    sawZero = false
                }
                '百', '佰' -> {
                    val v = if (current <= 0L) 1L else current
                    section += v * 100L
                    current = -1L
                    lastUnit = 100L
                    sawZero = false
                }
                '千', '仟' -> {
                    val v = if (current <= 0L) 1L else current
                    section += v * 1000L
                    current = -1L
                    lastUnit = 1000L
                    sawZero = false
                }
                '万', '萬' -> {
                    if (current > 0L) section += current
                    total += (if (section == 0L) 1L else section) * 10000L
                    section = 0L
                    current = -1L
                    lastUnit = 10000L
                    sawZero = false
                }
                else -> return null
            }
        }
        if (current > 0L) {
            section += if (!sawZero && lastUnit >= 100L) {
                current * (lastUnit / 10L)
            } else {
                current
            }
        }
        return total + section
    }

    private fun detectDayOffset(clause: String): Int? = when {
        clause.contains("大前天") -> -3
        clause.contains("前天") || clause.contains("前日") || clause.contains("前晚") -> -2
        clause.contains("昨天") || clause.contains("昨日") || clause.contains("昨晚") || clause.contains("昨夜") -> -1
        clause.contains("今天") || clause.contains("今日") || clause.contains("今晚") ||
            clause.contains("今早") || clause.contains("刚刚") || clause.contains("刚才") -> 0
        else -> null
    }

    private fun isPureTimeOrDatePhrase(segment: String): Boolean {
        val cleaned = RELATIVE_DATE_WORDS_REGEX.replace(segment, "")
            .replace(TIME_PERIOD_WORDS_REGEX, "")
            .trim()
        return cleaned.isEmpty()
    }

    private fun resolveClauseTimestamp(
        clause: String,
        dayOffset: Int,
        nowMillis: Long
    ): Long {
        val nowZdt = Instant.ofEpochMilli(nowMillis).atZone(zoneId)
        val explicitDate = parseExplicitDate(clause, nowZdt.toLocalDate())
        var zdt = if (explicitDate != null) {
            nowZdt.with(explicitDate)
        } else {
            nowZdt.plusDays(dayOffset.toLong())
        }

        EXPLICIT_CLOCK_REGEX.find(clause)?.let { match ->
            val hour = match.groupValues[1].toIntOrNull()
            val minute = match.groupValues[2].toIntOrNull()
            if (hour != null && minute != null && hour in 0..23 && minute in 0..59) {
                zdt = zdt.withHour(hour).withMinute(minute).withSecond(0).withNano(0)
                return zdt.toInstant().toEpochMilli()
            }
        }

        val periodTime = when {
            clause.contains("凌晨") -> 2 to 0
            clause.contains("早上") || clause.contains("早晨") || clause.contains("今早") || clause.contains("清晨") -> 8 to 30
            clause.contains("上午") -> 10 to 0
            clause.contains("中午") -> 12 to 30
            clause.contains("下午") -> 15 to 0
            clause.contains("傍晚") -> 18 to 0
            clause.contains("晚上") || clause.contains("昨晚") || clause.contains("今晚") ||
                clause.contains("前晚") || clause.contains("昨夜") || clause.contains("夜里") -> 20 to 30
            else -> null
        }
        if (periodTime != null) {
            zdt = zdt.withHour(periodTime.first).withMinute(periodTime.second).withSecond(0).withNano(0)
        }
        return zdt.toInstant().toEpochMilli()
    }

    private fun parseExplicitDate(clause: String, today: LocalDate): LocalDate? {
        EXPLICIT_FULL_DATE_REGEX.find(clause)?.let { match ->
            val year = match.groupValues[1].toIntOrNull()
            val month = match.groupValues[2].toIntOrNull()
            val day = match.groupValues[3].toIntOrNull()
            if (year != null && month != null && day != null &&
                year in 1970..2100 && month in 1..12 && day in 1..31
            ) {
                runCatching { LocalDate.of(year, month, day) }.getOrNull()?.let { return it }
            }
        }

        EXPLICIT_MONTH_DAY_REGEX.find(clause)?.let { match ->
            val month = match.groupValues[1].toIntOrNull()
            val day = match.groupValues[2].toIntOrNull()
            if (month != null && day != null && month in 1..12 && day in 1..31) {
                val thisYearDate = runCatching { LocalDate.of(today.year, month, day) }.getOrNull()
                if (thisYearDate != null) {
                    return if (thisYearDate.isAfter(today.plusDays(1))) {
                        runCatching { LocalDate.of(today.year - 1, month, day) }.getOrNull() ?: thisYearDate
                    } else {
                        thisYearDate
                    }
                }
                // 例如非闰年出现 2月29日：安全回退检查上一年
                runCatching { LocalDate.of(today.year - 1, month, day) }.getOrNull()?.let { return it }
            }
        }

        return null
    }

    private fun isStructuredBankOrPaymentNotice(line: String): Boolean {
        val trimmed = line.trim()
        if (trimmed.isEmpty()) return false
        if (SMS_SIGNATURE_BRACKET_REGEX.containsMatchIn(trimmed)) return true
        if (SMS_BOILERPLATE_CUES_REGEX.containsMatchIn(trimmed)) return true
        if (URL_REGEX.containsMatchIn(trimmed) && BANK_OR_CARD_CUE_REGEX.containsMatchIn(trimmed)) return true
        if (STRUCTURED_CARD_HEADER_REGEX.containsMatchIn(trimmed)) return true
        return false
    }

    private fun stripNonAmountTokens(text: String, accounts: List<AccountEntity>): String {
        var s = text
            .replace(URL_REGEX, " ")
            .replace(LocalRuleParser.BALANCE_CLAUSE_REGEX, " ")
            .replace(EXPLICIT_DATE_REGEX, " ")
            .replace(EXPLICIT_CLOCK_REGEX, " ")
            .replace(CARD_LAST4_STRIP_REGEX, " ")
            .replace(HYPHENATED_BRAND_REGEX, " ")
        for (acc in accounts) {
            if (acc.name.length >= 2 && acc.name.any { it.isDigit() }) {
                s = s.replace(acc.name, " ", ignoreCase = true)
            }
        }
        return s.trim()
    }

    private fun extractAmountAndCurrency(
        strippedText: String,
        originalText: String
    ): Triple<Long, String, String>? {
        // 1. 优先匹配显式带币种前缀或后缀的数字
        for (match in CURRENCY_AMOUNT_REGEX.findAll(strippedText)) {
            val prefixCur = match.groupValues.getOrNull(1).orEmpty()
            val numStr = match.groupValues.getOrNull(2).orEmpty()
            val suffixCur = match.groupValues.getOrNull(3).orEmpty()
            if (prefixCur.isNotBlank() || suffixCur.isNotBlank()) {
                val micros = MoneyAmount.parseToMicros(numStr) ?: continue
                if (micros <= 0L) continue
                val rawCur = if (suffixCur == "元" &&
                    prefixCur.trim().uppercase(Locale.ROOT) in CurrencyCatalog.AMBIGUOUS_ASCII_CODES
                ) {
                    suffixCur
                } else {
                    prefixCur.ifBlank { suffixCur }
                }
                val currency = localRuleParser.normalizeCurrencyToken(rawCur, CurrencyCatalog.DEFAULT_BASE_CURRENCY)
                return Triple(micros, currency, match.value)
            }
        }

        // 2. 兜底匹配裸小数或裸整数（如 "打车 35"、"买菜 42.5"），排除 1900..2100 年份数字
        val bareCandidates = mutableListOf<Pair<Long, String>>()
        for (match in BARE_NUMBER_REGEX.findAll(strippedText)) {
            val rawNum = match.value
            val intPart = rawNum.substringBefore('.').replace(",", "")
            if (!rawNum.contains('.') && intPart.length == 4 && (intPart.toIntOrNull() in 1900..2100)) {
                continue
            }
            val micros = MoneyAmount.parseToMicros(rawNum) ?: continue
            if (micros > 0L) {
                bareCandidates.add(micros to rawNum)
            }
        }
        val picked = bareCandidates.lastOrNull() ?: return null
        val detectedCurrency = CurrencyCatalog.detectCurrencyFromText(
            originalText,
            CurrencyCatalog.DEFAULT_BASE_CURRENCY
        )
        return Triple(picked.first, detectedCurrency, picked.second)
    }

    private fun inferTransactionType(text: String): String {
        val lower = text.lowercase(Locale.ROOT)
        if (STRONG_INCOME_PHRASES.any { lower.contains(it) }) {
            return TransactionType.INCOME
        }
        if (TRANSFER_FROM_TO_REGEX.containsMatchIn(text) ||
            STRONG_TRANSFER_PHRASES.any { lower.contains(it) }
        ) {
            return TransactionType.TRANSFER
        }
        if (INCOME_KEYWORDS.any { lower.contains(it) }) {
            return TransactionType.INCOME
        }
        if (lower.contains("转账") || lower.contains("transfer")) {
            return TransactionType.TRANSFER
        }
        return TransactionType.EXPENSE
    }

    private fun extractTransferAccounts(
        clause: String,
        accounts: List<AccountEntity>,
        aliases: List<AccountAliasEntity>,
        currency: String
    ): Pair<Long?, AccountEntity?>? {
        val match = TRANSFER_FROM_TO_REGEX.find(clause)
            ?: CREDIT_REPAYMENT_REGEX.find(clause)
            ?: TRANSFER_TO_ONLY_REGEX.find(clause)
            ?: return null
        // 两端独立判断。不能用“第一个同币种账户”替代未识别出的转出或转入账户。
        fun matchSide(text: String): Long? {
            if (text.isBlank()) return null
            return resolveSmartAccountId(
                clause = text,
                accountHint = localRuleParser.extractAccountHint(text),
                currency = currency,
                aliases = aliases,
                accounts = accounts,
                allowFallback = false
            )
        }

        val fromId = if (match.groupValues.size == 3) matchSide(match.groupValues[1]) else null
        val toId = matchSide(match.groupValues.last())
        // “转账给张三 200 元微信”中张三是收款人，仍可从后文提取付款账户。
        if (toId == null && match.value.startsWith("转") && match.value.contains("给")) return null
        return fromId to accounts.firstOrNull { it.id == toId && it.id != fromId }
    }

    private fun resolveSmartAccountId(
        clause: String,
        accountHint: String,
        currency: String,
        aliases: List<AccountAliasEntity>,
        accounts: List<AccountEntity>,
        allowFallback: Boolean = true
    ): Long? {
        if (accounts.isEmpty()) return null

        // 1. 直接匹配账户名称（长名优先，避免短关键词覆盖具体账户）
        findDirectAccountMatch(clause, accounts)?.let { return it.id }

        // 2. 卡尾号 4 位匹配
        if (accountHint.isNotBlank()) {
            accounts.firstOrNull { it.name.contains(accountHint) }?.let { return it.id }
        }

        // 3. 优先委托 LocalRuleParser 精确路由（尾号别名/银行机构识别如【浦发银行】->浦发银行信用卡/非泛化别名），先不走兜底
        val input = CaptureInput(
            channel = CaptureChannel.SHARE,
            sourcePackage = "smart_input",
            title = "",
            content = clause
        )
        localRuleParser.resolveAccountId(
            input = input,
            fullText = clause,
            accountHint = accountHint,
            currency = currency,
            aliases = aliases,
            accounts = accounts,
            allowFallback = false
        )?.let { return it }

        // 4. 常见口语账户词映射（如 "微信" -> "微信零钱", "信用卡" -> 真实银行 CREDIT 账户，严禁误落白条/花呗等消费信贷）
        val detectedBanks = LocalRuleParser.detectBankIdentities("", clause)
        val hasDedicatedHuabei = accounts.any { it.name.contains("花呗", ignoreCase = true) }
        val matches = accounts.filter {
            matchesCommonAccountKeyword(
                text = clause,
                account = it,
                hasDedicatedHuabei = hasDedicatedHuabei,
                hasDetectedBank = detectedBanks.isNotEmpty()
            )
        }
        if (allowFallback || matches.size == 1) matches.firstOrNull()?.let { return it.id }

        if (!allowFallback) return null

        // 5. 最终安全兜底（外币同币种 / 真实银行卡 / 默认账户）
        return localRuleParser.resolveAccountId(
            input = input,
            fullText = clause,
            accountHint = accountHint,
            currency = currency,
            aliases = aliases,
            accounts = accounts,
            allowFallback = true
        )
    }

    private fun findDirectAccountMatch(text: String, accounts: List<AccountEntity>): AccountEntity? {
        val sorted = accounts.sortedByDescending { it.name.length }
        for (acc in sorted) {
            if (acc.name.length >= 2 && text.contains(acc.name, ignoreCase = true)) {
                return acc
            }
        }
        return null
    }

    private fun matchesCommonAccountKeyword(
        text: String,
        account: AccountEntity,
        hasDedicatedHuabei: Boolean = false,
        hasDetectedBank: Boolean = false
    ): Boolean {
        val lowerText = text.lowercase(Locale.ROOT)
        val lowerName = account.name.lowercase(Locale.ROOT)
        return when {
            lowerText.contains("微信") && lowerName.contains("微信") -> true
            lowerText.contains("花呗") && lowerName.contains("花呗") -> true
            lowerText.contains("白条") && lowerName.contains("白条") -> true
            (lowerText.contains("支付宝") ||
                (!hasDedicatedHuabei && lowerText.contains("花呗")) ||
                lowerText.contains("余额宝")) &&
                lowerName.contains("支付宝") -> true
            !hasDetectedBank && lowerText.contains("信用卡") &&
                !LocalRuleParser.isConsumerCreditAccount(account) &&
                (account.groupType == AccountGroup.CREDIT || lowerName.contains("信用卡")) -> true
            !hasDetectedBank && (lowerText.contains("储蓄卡") || lowerText.contains("借记卡") || lowerText.contains("工资卡")) &&
                (account.groupType == AccountGroup.DEBIT || lowerName.contains("储蓄卡")) -> true
            lowerText.contains("现金") && lowerName.contains("现金") -> true
            (lowerText.contains("美元账户") || lowerText.contains("美金账户")) &&
                account.currencyCode.equals("USD", ignoreCase = true) -> true
            lowerText.contains("欧元账户") &&
                account.currencyCode.equals("EUR", ignoreCase = true) -> true
            lowerText.contains("英镑账户") &&
                account.currencyCode.equals("GBP", ignoreCase = true) -> true
            else -> false
        }
    }

    private fun augmentCategoryKeywords(clause: String): String {
        val lower = clause.lowercase(Locale.ROOT)
        val extra = buildList {
            if (listOf("早饭", "午饭", "晚饭", "夜宵", "吃饭", "水果", "买菜", "零食", "买水", "饮料", "点餐").any { lower.contains(it) }) {
                add("餐饮")
            }
            if (listOf("买书", "书籍", "图书", "网购", "日用品").any { lower.contains(it) }) {
                add("购物")
            }
            if (listOf("打车", "滴滴", "地铁", "公交", "骑车", "单车", "停车", "车费").any { lower.contains(it) }) {
                add("交通")
            }
        }
        return if (extra.isEmpty()) clause else "$clause ${extra.joinToString(" ")}"
    }

    private fun extractCleanMerchant(
        clause: String,
        matchedAmountToken: String,
        txType: String,
        transferTargetName: String,
        resolvedAccountName: String = ""
    ): String {
        if (txType == TransactionType.TRANSFER) {
            val giveMatch = TRANSFER_TARGET_PERSON_REGEX.find(clause)
            val person = giveMatch?.groupValues?.getOrNull(1)?.trim().orEmpty()
            if (person.isNotBlank()) return person.take(32)
            if (transferTargetName.isNotBlank()) return "转入$transferTargetName".take(32)
        }

        if (isStructuredBankOrPaymentNotice(clause)) {
            val extracted = localRuleParser.extractMerchant("", clause).trim()
            return LocalRuleParser.sanitizeCounterpartyMerchant(extracted, resolvedAccountName).take(36)
        }

        var s = clause
        if (matchedAmountToken.isNotBlank()) {
            s = s.replace(matchedAmountToken, " ")
        }
        s = s.replace(URL_REGEX, " ")
            .replace(LocalRuleParser.BALANCE_CLAUSE_REGEX, " ")
            .replace(SMS_DISCLAIMER_NOISE_REGEX, " ")
            .replace(SMS_SIGNATURE_BRACKET_REGEX, " ")
            .replace(CARD_TAIL_NOISE_REGEX, " ")
            .replace(CARD_NETWORK_NOISE_REGEX, " ")
            .replace(EXPLICIT_DATE_REGEX, " ")
            .replace(EXPLICIT_CLOCK_REGEX, " ")
            .replace(RELATIVE_DATE_WORDS_REGEX, " ")
            .replace(TIME_PERIOD_WORDS_REGEX, " ")
            .replace(PAYMENT_ACCOUNT_NOISE_REGEX, " ")
            .replace(WHITESPACE_RUN_REGEX, " ")
            .trim(' ', '，', ',', '。', '；', ';', '：', ':')
            .replace(LEADING_ACTION_FILLER_REGEX, "")
            .replace(TRAILING_ACTION_FILLER_REGEX, "")
            .replace(WHITESPACE_RUN_REGEX, " ")
            .trim(' ', '，', ',', '。', '；', ';', '：', ':')

        if (s.isBlank()) {
            val fallback = localRuleParser.extractMerchant("", clause).trim()
            val sanitizedFallback = LocalRuleParser.sanitizeCounterpartyMerchant(fallback, resolvedAccountName)
            if (sanitizedFallback.isNotBlank()) return sanitizedFallback.take(36)
        }

        return LocalRuleParser.sanitizeCounterpartyMerchant(s, resolvedAccountName).take(36)
    }

    private fun hasUsableLlmConfig(settings: AppSettings): Boolean {
        val url = settings.llmBaseUrl.trim()
        if (url.isEmpty()) return false
        val isLocal = url.contains("127.0.0.1") || url.contains("localhost")
        return settings.llmApiKey.isNotBlank() || isLocal
    }

    companion object {
        private val PRIMARY_SPLIT_REGEX = Regex("(?:[，；;、。\\r\\n]+|(?<!\\d),(?!\\d)|,(?![0-9]{3}(?:\\.[0-9]+)?(?:\\D|$)))")
        private val CONNECTOR_SPLIT_REGEX = Regex("(?:然后|接着|随后|另外|还有|以及|并且|(?<=\\s|[0-9元块美元欧镑币])又|又(?=买|花|付|吃|喝|收|转|充|退|订|打|看))")

        private const val CN_DIGITS = "零〇一壹二两俩贰三叁四肆五伍六陆七柒八捌九玖"
        private const val CN_NUM_BODY = "[${CN_DIGITS}十拾百佰千仟万萬半]+(?:点[${CN_DIGITS}半]+)?"
        private val ARABIC_YUAN_JIAO_REGEX = Regex("(\\d+)块(\\d)(\\d)?(?:[毛角]钱?|钱)?(?![0-9.])")
        private val ARABIC_YUAN_ONLY_REGEX = Regex("(\\d+(?:\\.\\d+)?)块钱?(?![0-9.])")
        private val CN_FX_REGEX = Regex("($CN_NUM_BODY)(${CurrencyCatalog.CHINESE_FOREIGN_CURRENCY_REGEX_PATTERN})")
        private val CN_YUAN_FRAC_REGEX = Regex("(花了|花费|消费了?|付款|支付了?|一共|共|合计|收了|收到|入账|发了|转了|充了|充值了?|扣了|交了|给了|)?($CN_NUM_BODY)(块|元|圆)(半|零[${CN_DIGITS}]分?|([${CN_DIGITS}])(?:[毛角](?:([${CN_DIGITS}])分?)?)?)(钱)?(?=$|[\\s,，.。!！?？;；、)）多左右整了呢吧啊])")
        private val CN_YUAN_REGEX = Regex("(花了|花费|消费了?|付款|支付了?|一共|共|合计|收了|收到|入账|发了|转了|充了|充值了?|扣了|交了|给了|)?($CN_NUM_BODY)(块钱|块|元钱?|圆钱?)")
        private val CN_BARELY_KUAI_AFTER_REGEX = Regex("^(?:多|左右|整|以内|吧|啊|呢|了|的)?(?=$|[\\s,，.。!！?？;；、)）])")
        private val CN_SMALL_RMB_REGEX = Regex("(?!九毛九)([${CN_DIGITS}])([毛角分])(?:([${CN_DIGITS}])分?)?钱?")
        private val VERB_ANCHORED_CN_REGEX = Regex("(花了|花费|消费了?|付款|支付了?|一共|共|合计|收了|收到|入账|发了|转了|充了|充值了?|扣了|交了|给了)($CN_NUM_BODY)")
        private val NON_MONEY_CLASSIFIER_AFTER_REGEX = Regex("^(?:[个只条件张杯瓶碗盘份盒包袋斤两克次遍趟天日周月年时分秒号楼层线路岁倍成折%点块元圆毛角分])")

        private val EXPLICIT_FULL_DATE_REGEX = Regex("(?<!\\d)(\\d{4})[-/.年](\\d{1,2})[-/.月](\\d{1,2})(?:[日号]|(?!\\d))")
        private val EXPLICIT_MONTH_DAY_REGEX = Regex("(?<!\\d)(\\d{1,2})[-/.月](\\d{1,2})[日号]")
        private val EXPLICIT_DATE_REGEX = Regex("\\d{4}[-/.年]\\d{1,2}[-/.月]\\d{1,2}[日号]?|\\d{1,2}[-/.月]\\d{1,2}[日号]")
        private val EXPLICIT_CLOCK_REGEX = Regex("(?<!\\d)(\\d{1,2}):(\\d{2})(?::\\d{2})?(?!\\d)")
        private val URL_REGEX = Regex(
            "(?:https?://\\S+|www\\.\\S+|\\b(?:pf1|t|dwz|url|u|mrw)\\.cn/\\S+)",
            RegexOption.IGNORE_CASE
        )
        private val SMS_SIGNATURE_BRACKET_REGEX = Regex("【[^】\\n]{2,16}】")
        private val SMS_BOILERPLATE_CUES_REGEX = Regex(
            "(?:记账金额以账单显示为准|以账单显示为准|当前余额|可用余额|账户余额|卡内余额|卡余额|剩余余额|可用额度|剩余额度|折合人民币|回\\s*TD\\s*退订|通过\\s*(?:MASTER(?:CARD)?|VISA|JCB|AMEX|UNIONPAY|银联|万事达|运通)\\s*线路)",
            RegexOption.IGNORE_CASE
        )
        private val BANK_OR_CARD_CUE_REGEX = Regex("(?:银行|信用卡|储蓄卡|借记卡|贷记卡|尾号\\s*\\d{4}|消费|扣款|支付|入账)")
        private val STRUCTURED_CARD_HEADER_REGEX = Regex(
            "^(?:您)?(?:尾号|信用卡|储蓄卡|借记卡|贷记卡|银行卡)\\s*\\d{4}(?:于|\\s*\\d{1,2}月|消费|支出|扣款|入账|转入|转出)"
        )
        private val SMS_DISCLAIMER_NOISE_REGEX = Regex(
            "(?:记账金额以账单显示为准|以账单显示为准|回[复]?\\s*(?:td|t|n|r)\\s*退订|退订\\s*回[复]?\\s*(?:td|t|n|r)|点击查看详情[>》]*|查看详情[>》]*|详情请(?:查|见|登录|点击)[^，,。;；\\n]*|详情[:：]?|谨防诈骗[^。\\n]*|详询\\d{4,12}[^。\\n]*|如有疑问[^。\\n]*)",
            RegexOption.IGNORE_CASE
        )
        private val CARD_TAIL_NOISE_REGEX = Regex(
            "(?:您)?(?:尾号|末四位|卡号[*xX]*|信用卡|储蓄卡|借记卡|贷记卡|银行卡|账户|账号)\\s*\\d{4}(?:\\s*于)?",
            RegexOption.IGNORE_CASE
        )
        private val CARD_NETWORK_NOISE_REGEX = Regex(
            "(?:通过|经由)?\\s*(?:MASTER(?:CARD)?|VISA|JCB|AMEX|UNIONPAY|银联|万事达|运通)\\s*(?:线路|渠道|通道|网络)?",
            RegexOption.IGNORE_CASE
        )
        private val CARD_LAST4_STRIP_REGEX = Regex(
            "(?:(?:尾号|末四位|卡号[*xX]*)\\s*\\d{4}|[(（]\\s*\\d{4}\\s*[)）]|(?:信用卡|储蓄卡|借记卡|贷记卡|银行卡|账户|账号)\\s*\\d{4}(?!\\d|\\.|\\s*(?:元|块|人民币|${CurrencyCatalog.SUFFIX_CURRENCY_REGEX_PATTERN})))",
            RegexOption.IGNORE_CASE
        )
        private val HYPHENATED_BRAND_REGEX = Regex("\\b(?:7-11|7-eleven)\\b", RegexOption.IGNORE_CASE)

        private val CURRENCY_AMOUNT_REGEX = Regex(
            "(${CurrencyCatalog.PREFIX_CURRENCY_REGEX_PATTERN})?\\s*" +
                "([0-9]+(?:,[0-9]{3})*(?:\\.[0-9]{1,2})?)\\s*" +
                "(${CurrencyCatalog.SUFFIX_CURRENCY_REGEX_PATTERN})?",
            RegexOption.IGNORE_CASE
        )
        private val BARE_NUMBER_REGEX = Regex("[0-9]+(?:,[0-9]{3})*(?:\\.[0-9]{1,2})?")

        private val STRONG_INCOME_PHRASES = listOf(
            "转账收到", "收到转账", "收到的转账", "收到红包", "转入我", "received transfer"
        )
        private val INCOME_KEYWORDS = listOf(
            "发工资", "工资", "薪资", "收款", "奖金", "退款", "退回", "报销",
            "入账", "到账", "分红", "返现", "兼职", "稿费", "收入", "收到",
            "工作薪酬", "工作补贴", "餐补", "交通补贴", "加班费", "加班津贴", "年终奖",
            "闲置转卖", "转卖闲置", "卖掉闲置", "理财收益", "个税退税",
            "salary", "bonus", "refund", "reimburse", "income", "received"
        )

        private val TRANSFER_FROM_TO_REGEX = Regex(
            "(?:从\\s*)?([^\\s,，。;；]+?)\\s*转(?:账)?(?:到|入|给)\\s*([^\\s,，。;；]+)"
        )
        private val CREDIT_REPAYMENT_REGEX = Regex("(.*?)还\\s*(信用卡)")
        private val TRANSFER_TO_ONLY_REGEX = Regex("^转(?:账)?(?:到|给)\\s*([^\\s,，。;；]+)")
        private val STRONG_TRANSFER_PHRASES = listOf(
            "转账给", "转给", "转到", "还信用卡", "还花呗", "还白条", "还款"
        )
        private val TRANSFER_TARGET_PERSON_REGEX = Regex("(?:转账给|转给)\\s*([^\\s,，。;；0-9¥￥$€£]{1,20})")

        private val RELATIVE_DATE_WORDS_REGEX = Regex("(?:大前天|前天|前日|前晚|昨天|昨日|昨晚|昨夜|今天|今日|今晚|今早|刚刚|刚才)")
        private val TIME_PERIOD_WORDS_REGEX = Regex("(?:凌晨|早上|早晨|清晨|上午|中午|下午|傍晚|晚上|夜里)")
        private val PAYMENT_ACCOUNT_NOISE_REGEX = Regex(
            "(?:用|通过|使用|从)?\\s*(?:微信零钱|微信支付|微信|支付宝|花呗|余额宝|储蓄卡|借记卡|信用卡|全币种信用卡|招商信用卡\\d{0,4}|美元账户|欧元账户|英镑账户|现金)\\s*(?:付款|支付|扣款|消费|入账|收款)?"
        )
        private val LEADING_ACTION_FILLER_REGEX = Regex("^\\s*(?:花了|花费|消费了|消费|支出|付款|支付|买了|买|收到|入账|发了)\\s*")
        private val TRAILING_ACTION_FILLER_REGEX = Regex("\\s*(?:花了|花费|消费了|消费|付款|支付|块钱|元|块|钱)\\s*$")
        private val WHITESPACE_RUN_REGEX = Regex("\\s+")
    }
}
