package com.yubrae.app.capture

import com.yubrae.app.core.contract.CaptureInput
import com.yubrae.app.core.contract.ParsedBillDraft
import com.yubrae.app.core.model.CurrencyCatalog
import com.yubrae.app.core.model.MoneyAmount
import com.yubrae.app.data.db.AccountAliasEntity
import com.yubrae.app.data.db.AccountEntity
import com.yubrae.app.data.db.AccountGroup
import com.yubrae.app.data.db.AliasMatchType
import com.yubrae.app.data.db.CaptureChannel
import com.yubrae.app.data.db.CategoryEntity
import com.yubrae.app.data.db.ParseRuleEntity
import com.yubrae.app.data.db.TagTextCodec
import com.yubrae.app.data.db.TransactionType
import java.util.Locale

/**
 * 本地规则引擎与启发式兜底解析器（纯 JVM 可测，不依赖 Android Framework）。
 */
class LocalRuleParser {

    fun isNoise(title: String, content: String): Boolean {
        val combined = "$title\n$content".trim()
        if (combined.isBlank()) return true
        val lower = combined.lowercase(Locale.ROOT)

        // “退款成功，预计 3 个工作日到账”是进度通知。正文的失败状态也优先于通用成功标题。
        if (isIncompletePayment(title, content)) return true

        // 1. 验证码 / 取件码 / 安全码等绝对噪声
        if (STRONG_NOISE_KEYWORDS.any { lower.contains(it) }) {
            return true
        }

        // 2. 营销推广 / 退订短信
        if (PROMO_NOISE_KEYWORDS.any { lower.contains(it) }) {
            return true
        }

        // 3. 系统更新 / 同步类通知
        if (SYSTEM_NOISE_KEYWORDS.any { lower.contains(it) }) {
            return true
        }

        // 4. 登录与安全验证类通知（无真实动账）
        val hasPaymentReceiptPhrase = PAYMENT_CONFIRM_KEYWORDS.any { lower.contains(it) }
        if (LOGIN_NOISE_KEYWORDS.any { lower.contains(it) } && !hasPaymentReceiptPhrase) {
            return true
        }

        // 5. 快递物流通知（如“快件已派送”“包裹已签收”，排除明确付款凭证）
        if (DELIVERY_NOISE_KEYWORDS.any { lower.contains(it) } && !hasPaymentReceiptPhrase) {
            return true
        }

        // 6. 账单到期/应还提醒（未实际扣款）
        if (BILL_REMINDER_KEYWORDS.any { lower.contains(it) } && !BILL_PAID_KEYWORDS.any { lower.contains(it) }) {
            return true
        }

        // 7. 交通卡纯进站 / 余额不足 / 开卡 / NFC 开启等非扣费状态（含明确扣费关键词及非余额金额时不滤）
        if (TRANSIT_NON_PAYMENT_NOISE_KEYWORDS.any { lower.contains(it) }) {
            val cleanedWithoutBalance = stripBalanceClauses(combined)
            val cleanedLower = cleanedWithoutBalance.lowercase(Locale.ROOT)
            val hasTransitChargeCue = !cleanedLower.contains("失败") &&
                TRANSIT_CHARGE_KEYWORDS.any { cleanedLower.contains(it) } &&
                extractAmountAndCurrency(cleanedWithoutBalance) != null
            if (!hasTransitChargeCue) {
                return true
            }
        }

        return false
    }

    fun parse(
        input: CaptureInput,
        rules: List<ParseRuleEntity>,
        aliases: List<AccountAliasEntity>,
        accounts: List<AccountEntity>,
        categories: List<CategoryEntity>
    ): ParsedBillDraft? {
        if (isNoise(input.title, input.content)) return null

        val activeAccounts = accounts.filter { !it.archived }.ifEmpty { accounts }
        val sortedRules = rules
            .filter { it.enabled }
            .sortedWith(compareByDescending<ParseRuleEntity> { it.priority }.thenBy { it.id })

        val ruleDraft = matchByParseRules(
            input = input,
            rules = sortedRules,
            aliases = aliases,
            accounts = activeAccounts,
            categories = categories
        )
        if (ruleDraft != null) return ruleDraft

        return parseHeuristically(
            input = input,
            aliases = aliases,
            accounts = activeAccounts,
            categories = categories
        )
    }

    fun parseExplicitRules(
        input: CaptureInput,
        rules: List<ParseRuleEntity>,
        aliases: List<AccountAliasEntity>,
        accounts: List<AccountEntity>,
        categories: List<CategoryEntity>
    ): ParsedBillDraft? {
        if (isNoise(input.title, input.content)) return null

        val activeAccounts = accounts.filter { !it.archived }.ifEmpty { accounts }
        val sortedRules = rules
            .filter { it.enabled }
            .sortedWith(compareByDescending<ParseRuleEntity> { it.priority }.thenBy { it.id })

        return matchByParseRules(
            input = input,
            rules = sortedRules,
            aliases = aliases,
            accounts = activeAccounts,
            categories = categories
        )
    }

    fun parseHeuristicallyOnly(
        input: CaptureInput,
        aliases: List<AccountAliasEntity>,
        accounts: List<AccountEntity>,
        categories: List<CategoryEntity>
    ): ParsedBillDraft? {
        if (isNoise(input.title, input.content)) return null

        val activeAccounts = accounts.filter { !it.archived }.ifEmpty { accounts }
        return parseHeuristically(
            input = input,
            aliases = aliases,
            accounts = activeAccounts,
            categories = categories
        )
    }

    private fun matchByParseRules(
        input: CaptureInput,
        rules: List<ParseRuleEntity>,
        aliases: List<AccountAliasEntity>,
        accounts: List<AccountEntity>,
        categories: List<CategoryEntity>
    ): ParsedBillDraft? {
        val combinedText = buildCombinedText(input.title, input.content)
        val hasSettledRefund = hasSettledRefundAmount(combinedText)
        val candidates = buildList {
            if (input.content.isNotBlank()) add(input.content)
            if (combinedText.isNotBlank() && combinedText != input.content) add(combinedText)
        }

        for (rule in rules) {
            // “原消费100元，退款到账20元”中的消费金额属于原单，交给退款金额解析。
            if (rule.isBuiltIn && hasSettledRefund) continue
            if (!matchesSourcePackage(rule.sourcePackage, input.sourcePackage)) continue
            if (!matchesChannel(rule.channelType, input.channel)) continue

            val regex = compileRegex(rule.regexPattern) ?: continue
            for (targetText in candidates) {
                val match = regex.find(targetText) ?: continue
                val amountRaw = groupValueOrNull(match, rule.amountGroup) ?: continue
                val amountMicros = MoneyAmount.parseToMicros(amountRaw) ?: continue
                if (amountMicros <= 0L) continue

                val currency = resolveRuleCurrency(
                    rule = rule,
                    match = match,
                    targetText = targetText,
                    amountGroup = rule.amountGroup
                )
                // 旧内置规则的尾号分组会吞掉带空格的四位金额，统一走带币种校验的提取器。
                val accountHint = if (rule.isBuiltIn) {
                    extractAccountHint(combinedText)
                } else {
                    groupValueOrNull(match, rule.accountHintGroup).orEmpty().trim().ifBlank { extractAccountHint(combinedText) }
                }

                val rawMerchant = groupValueOrNull(match, rule.merchantGroup).orEmpty()
                val ruleMerchantCandidate = cleanMerchant(rawMerchant)
                    .takeIf { it.isNotBlank() && !isAccountOrPlatformShellMerchant(it) }
                    ?: extractMerchant(input.title, input.content)

                val accountId = resolveAccountId(
                    input = input,
                    fullText = combinedText,
                    accountHint = accountHint,
                    currency = currency,
                    aliases = aliases,
                    accounts = accounts
                )
                val resolvedAccountName = accountId?.let { id ->
                    accounts.firstOrNull { it.id == id }?.name
                }.orEmpty()
                val cleanedMerchant = if (rule.transactionType.equals(TransactionType.TRANSFER, ignoreCase = true)) {
                    ruleMerchantCandidate
                } else {
                    sanitizeCounterpartyMerchant(ruleMerchantCandidate, resolvedAccountName)
                }

                // 自建规则里明确指定的分类优先。内置规则的默认值和通用“其他”仍作为兜底。
                val requested = rule.defaultCategoryName.trim()
                val specified = if (!rule.isBuiltIn && requested.isNotEmpty() && requested !in FALLBACK_CATEGORIES) {
                    findExactCategoryMatch(requested, categories.filter { it.type.equals(rule.transactionType, true) })
                } else null
                val category = specified ?: resolveCategory(
                    type = rule.transactionType,
                    merchant = cleanedMerchant,
                    fullText = combinedText,
                    // 微信、支付宝通用付款模板的“日用购物”只表示支付成功，无法确定商品类别。
                    ruleDefaultCategoryName = if (rule.isBuiltIn && requested != "日用购物") requested else "",
                    categories = categories
                )
                val resolvedCategoryName = category?.name ?: fallbackCategoryName(rule.transactionType)
                val autoTags = inferAutoTags(
                    sourcePackage = input.sourcePackage,
                    merchant = cleanedMerchant,
                    fullText = combinedText,
                    categoryName = resolvedCategoryName,
                    currency = currency
                )
                val settledAccountAmountMicros = resolveSettledAccountAmountMicros(
                    text = combinedText,
                    origCurrency = currency,
                    accountId = accountId,
                    accounts = accounts
                )

                return ParsedBillDraft(
                    type = rule.transactionType,
                    origAmountMicros = amountMicros,
                    origCurrency = currency,
                    accountId = accountId,
                    accountHint = accountHint,
                    categoryId = category?.id,
                    categoryName = resolvedCategoryName,
                    merchant = cleanedMerchant,
                    note = buildCompactNote(input.title, input.content, cleanedMerchant, accountHint),
                    timestamp = input.timestamp,
                    confidence = 0.94f,
                    parserUsed = "LOCAL_RULE:${rule.name}",
                    manualAccountAmountMicros = settledAccountAmountMicros,
                    tags = autoTags
                )
            }
        }
        return null
    }

    private fun parseHeuristically(
        input: CaptureInput,
        aliases: List<AccountAliasEntity>,
        accounts: List<AccountEntity>,
        categories: List<CategoryEntity>
    ): ParsedBillDraft? {
        val combinedText = buildCombinedText(input.title, input.content)
        val cleanedText = stripBalanceClauses(combinedText)
        val lower = cleanedText.lowercase(Locale.ROOT).replace(PAYMENT_CHANNEL_LABEL, " ")
        val refund = SETTLED_REFUND_AMOUNT.find(cleanedText)

        val hasExpenseCue = EXPENSE_VERBS.any { lower.contains(it) }
        val hasIncomeCue = INCOME_VERBS.any { lower.contains(it) }
        if (!hasExpenseCue && !hasIncomeCue) return null

        val type = when {
            refund != null -> TransactionType.INCOME
            hasIncomeCue && !hasExpenseCue -> TransactionType.INCOME
            hasExpenseCue && !hasIncomeCue -> TransactionType.EXPENSE
            else -> inferDominantType(lower)
        }

        val extracted = if (refund != null) amountFromMatch(refund, refund.value) else extractAmountAndCurrency(cleanedText)
        val (amountMicros, currency) = extracted ?: return null
        if (amountMicros <= 0L) return null

        val accountHint = extractAccountHint(combinedText)
        val rawMerchant = extractMerchant(input.title, input.content)
        val accountId = resolveAccountId(
            input = input,
            fullText = combinedText,
            accountHint = accountHint,
            currency = currency,
            aliases = aliases,
            accounts = accounts
        )
        val resolvedAccountName = accountId?.let { id ->
            accounts.firstOrNull { it.id == id }?.name
        }.orEmpty()
        val merchant = sanitizeCounterpartyMerchant(rawMerchant, resolvedAccountName)
        val defaultCat = fallbackCategoryName(type)
        val category = resolveCategory(
            type = type,
            merchant = merchant,
            fullText = combinedText,
            ruleDefaultCategoryName = defaultCat,
            categories = categories
        )
        val resolvedCategoryName = category?.name ?: defaultCat
        val autoTags = inferAutoTags(
            sourcePackage = input.sourcePackage,
            merchant = merchant,
            fullText = combinedText,
            categoryName = resolvedCategoryName,
            currency = currency
        )
        val settledAccountAmountMicros = resolveSettledAccountAmountMicros(
            text = combinedText,
            origCurrency = currency,
            accountId = accountId,
            accounts = accounts
        )

        return ParsedBillDraft(
            type = type,
            origAmountMicros = amountMicros,
            origCurrency = currency,
            accountId = accountId,
            accountHint = accountHint,
            categoryId = category?.id,
            categoryName = resolvedCategoryName,
            merchant = merchant,
            note = buildCompactNote(input.title, input.content, merchant, accountHint),
            timestamp = input.timestamp,
            confidence = 0.78f,
            parserUsed = "LOCAL_HEURISTIC",
            manualAccountAmountMicros = settledAccountAmountMicros,
            tags = autoTags
        )
    }

    private fun resolveRuleCurrency(
        rule: ParseRuleEntity,
        match: MatchResult,
        targetText: String,
        amountGroup: Int
    ): String {
        val explicit = groupValueOrNull(match, rule.currencyGroup)
        if (!explicit.isNullOrBlank()) {
            return normalizeCurrencyToken(explicit, rule.defaultCurrency)
        }

        // 若规则未配置 currencyGroup，检查金额紧邻上下文是否出现明确外币单位（如 "消费15.00美元"）
        val amountMatchGroup = match.groups[amountGroup]
        if (amountMatchGroup != null) {
            val start = (amountMatchGroup.range.first - 10).coerceAtLeast(0)
            val end = (amountMatchGroup.range.last + 10).coerceAtMost(targetText.length - 1)
            if (start <= end) {
                val snippet = targetText.substring(start, end + 1)
                val detected = CurrencyCatalog.detectCurrencyFromText(snippet, defaultCode = "")
                if (detected.isNotBlank()) return detected
            }
        }
        return normalizeCurrencyToken(rule.defaultCurrency, CurrencyCatalog.DEFAULT_BASE_CURRENCY)
    }

    internal fun resolveAccountId(
        input: CaptureInput,
        fullText: String,
        accountHint: String,
        currency: String,
        aliases: List<AccountAliasEntity>,
        accounts: List<AccountEntity>,
        allowFallback: Boolean = true
    ): Long? {
        if (accounts.isEmpty()) return null
        val accountsById = accounts.associateBy { it.id }
        val activeIds = accountsById.keys
        val enabledAliases = aliases
            .filter { it.enabled && it.accountId in activeIds }
            .sortedWith(compareByDescending<AccountAliasEntity> { it.priority }.thenBy { it.id })

        val cleanTail = accountHint.trim().takeIf { it.length == 4 && it.all(Char::isDigit) }.orEmpty()
        val isSmsSource = input.channel.equals(CaptureChannel.SMS, ignoreCase = true) ||
            SmsNotificationFilter.isSmsNotificationPackage(input.sourcePackage)
        val hasExplicitWalletCue = WALLET_ACCOUNT_CUES.any { fullText.contains(it, ignoreCase = true) }
        val hasBankCardCue = BANK_ACCOUNT_CUES.any { fullText.contains(it, ignoreCase = true) }
        val isCreditCardCue = CREDIT_CARD_CUES.any { fullText.contains(it, ignoreCase = true) }
        val isDebitCardCue = DEBIT_CARD_CUES.any { fullText.contains(it, ignoreCase = true) } && !isCreditCardCue
        val preferBankFallback = (isSmsSource || hasBankCardCue) && !hasExplicitWalletCue
        val hasConsumerCreditCue = CONSUMER_CREDIT_ACCOUNT_KEYWORDS.any { fullText.contains(it, ignoreCase = true) }
        val detectedBanks = detectBankIdentities(input.title, fullText)

        // 1a. 优先精确匹配银行卡尾号别名（物理卡指纹优先于通用渠道包名/关键字）
        val cardMatches = enabledAliases.filter { alias ->
            alias.matchType.equals(AliasMatchType.CARD_LAST4, ignoreCase = true) &&
                matchesCardLast4Alias(alias.pattern, accountHint, fullText)
        }
        if (cardMatches.isNotEmpty()) {
            val bestAlias = cardMatches.sortedWith(
                compareByDescending<AccountAliasEntity> { alias ->
                    val acc = accountsById[alias.accountId]
                    if (acc != null && detectedBanks.isNotEmpty() && accountMatchesAnyBank(acc, detectedBanks)) 1 else 0
                }.thenByDescending { alias ->
                    val acc = accountsById[alias.accountId]
                    if (acc != null) cardGroupPreferenceScore(acc, isCreditCardCue, isDebitCardCue) else 0
                }.thenByDescending { it.priority }
                    .thenBy { it.id }
            ).first()
            return bestAlias.accountId
        }

        // 1b. 未配置尾号别名时，若报文含明确 4 位尾号，直接匹配账户名或备注中的卡尾号
        if (cleanTail.isNotEmpty()) {
            val tailMatchedAccounts = accounts.filter { acc ->
                accountMatchesCardLast4(acc, cleanTail)
            }
            if (tailMatchedAccounts.isNotEmpty()) {
                return selectBestCandidateAccount(
                    candidates = tailMatchedAccounts,
                    detectedBanks = detectedBanks,
                    isCreditCardCue = isCreditCardCue,
                    isDebitCardCue = isDebitCardCue,
                    currency = currency
                ).id
            }
        }

        // 2. 按 priority 降序匹配具体非泛化 REGEX / KEYWORD 及 PACKAGE 别名
        // （默认种子里的“信用卡/储蓄卡/Visa/Mastercard”等泛化卡种词延后至 Tier 4，避免截胡具体银行账户）
        val deferredGenericAliases = mutableListOf<AccountAliasEntity>()
        for (alias in enabledAliases) {
            val matchType = alias.matchType.uppercase(Locale.ROOT)
            val pattern = alias.pattern.trim()
            if (pattern.isEmpty()) continue
            if (matchType == AliasMatchType.KEYWORD && isGenericCardAliasKeyword(pattern)) {
                deferredGenericAliases.add(alias)
                continue
            }
            val matched = when (matchType) {
                AliasMatchType.REGEX -> compileRegex(pattern)?.containsMatchIn(fullText) == true
                AliasMatchType.KEYWORD -> fullText.contains(pattern, ignoreCase = true)
                AliasMatchType.PACKAGE -> pattern.equals(input.sourcePackage.trim(), ignoreCase = true)
                else -> false
            }
            if (matched) return alias.accountId
        }

        // 3. 零别名银行机构与账户名称匹配（解决如“浦发银行信用卡1277”在未建别名时误落白条/默认卡）
        val tailBoundByAlias = buildMap<Long, MutableSet<String>> {
            for (alias in enabledAliases) {
                if (alias.matchType.equals(AliasMatchType.CARD_LAST4, ignoreCase = true)) {
                    val p = alias.pattern.trim()
                    if (p.length == 4 && p.all(Char::isDigit)) {
                        getOrPut(alias.accountId) { HashSet() }.add(p)
                    }
                }
            }
        }

        fun isEligibleForNameMatch(acc: AccountEntity): Boolean {
            if (hasConflictingCardTypeName(acc.name, isCreditCardCue, isDebitCardCue)) return false
            val boundTails = extractAccountBoundTails(acc, tailBoundByAlias[acc.id])
            if (boundTails.isEmpty()) return true
            // 报文无明确尾号时不误抢绑定了特定尾号的专属卡；有尾号时不允许跨尾号误匹配
            return cleanTail.isNotEmpty() && cleanTail in boundTails
        }

        if (detectedBanks.isNotEmpty()) {
            val bankMatchedAccounts = accounts.filter { acc ->
                !isConsumerCreditAccount(acc) &&
                    isEligibleForNameMatch(acc) &&
                    accountMatchesAnyBank(acc, detectedBanks)
            }
            if (bankMatchedAccounts.isNotEmpty()) {
                return selectBestCandidateAccount(
                    candidates = bankMatchedAccounts,
                    detectedBanks = detectedBanks,
                    isCreditCardCue = isCreditCardCue,
                    isDebitCardCue = isDebitCardCue,
                    currency = currency
                ).id
            }
        }

        val directNameMatches = accounts.filter { acc ->
            val cleanName = acc.name.trim()
            val lowerName = cleanName.lowercase(Locale.ROOT)
            cleanName.length >= 2 &&
                lowerName !in GENERIC_ACCOUNT_NAME_EXCLUSIONS &&
                isEligibleForNameMatch(acc) &&
                fullText.contains(cleanName, ignoreCase = true) &&
                !(preferBankFallback && isConsumerCreditAccount(acc) && !hasConsumerCreditCue)
        }
        if (directNameMatches.isNotEmpty()) {
            return directNameMatches.sortedWith(
                compareByDescending<AccountEntity> { cardGroupPreferenceScore(it, isCreditCardCue, isDebitCardCue) }
                    .thenByDescending { it.name.trim().length }
                    .thenBy { it.sortOrder }
                    .thenBy { it.id }
            ).first().id
        }

        // 4. 泛化卡种/卡组织别名（如默认“信用卡/储蓄卡/Mastercard”），银行卡场景下禁止落入白条/花呗等消费信贷
        for (alias in deferredGenericAliases) {
            val pattern = alias.pattern.trim()
            if (!fullText.contains(pattern, ignoreCase = true)) continue
            val targetAcc = accountsById[alias.accountId] ?: continue
            if (preferBankFallback && !hasConsumerCreditCue && isConsumerCreditAccount(targetAcc)) {
                continue
            }
            return alias.accountId
        }

        if (!allowFallback) return null

        // 5. 外币同币种与银行卡安全兜底（银行信用卡优先真实银行 CREDIT 账户，绝不优先白条/花呗等消费信贷）
        val upperCurrency = currency.uppercase(Locale.ROOT)
        val sameCurrencyAccounts = accounts.filter { it.currencyCode.equals(upperCurrency, ignoreCase = true) }
        if (sameCurrencyAccounts.isNotEmpty()) {
            val preferred = when {
                upperCurrency != CurrencyCatalog.DEFAULT_BASE_CURRENCY -> {
                    sameCurrencyAccounts.firstOrNull { it.groupType == AccountGroup.FOREIGN }
                }
                preferBankFallback && isCreditCardCue -> {
                    pickBankFallbackAccount(sameCurrencyAccounts, preferCredit = true)
                }
                preferBankFallback -> {
                    pickBankFallbackAccount(sameCurrencyAccounts, preferCredit = false)
                }
                else -> {
                    sameCurrencyAccounts.firstOrNull { it.groupType == AccountGroup.WALLET || it.groupType == AccountGroup.DEBIT }
                }
            }
            return (preferred ?: sameCurrencyAccounts.first()).id
        }

        if (preferBankFallback) {
            pickBankFallbackAccount(accounts, preferCredit = isCreditCardCue)?.let { return it.id }
        }

        return accounts.firstOrNull()?.id
    }

    private fun accountMatchesCardLast4(account: AccountEntity, cleanTail: String): Boolean {
        val escaped = Regex.escape(cleanTail)
        val nameRegex = Regex("(?<!\\d)$escaped(?!\\d|\\s*年)")
        if (nameRegex.containsMatchIn(account.name)) return true
        val cleanNote = account.note.trim()
        if (cleanNote.isEmpty()) return false
        if (cleanNote == cleanTail) return true
        val noteRegex = Regex(
            "(?:$CARD_LAST4_PREFIX_PATTERN|[*]{2,}|[（(])\\s*$escaped(?!\\d|\\s*年)",
            RegexOption.IGNORE_CASE
        )
        return noteRegex.containsMatchIn(cleanNote)
    }

    private fun extractAccountBoundTails(
        account: AccountEntity,
        aliasTails: Set<String>?
    ): Set<String> {
        val tails = HashSet<String>()
        if (aliasTails != null) tails.addAll(aliasTails)
        for (match in ACCOUNT_NAME_LAST4_REGEX.findAll(account.name)) {
            tails.add(match.groupValues[1])
        }
        return tails
    }

    private fun hasConflictingCardTypeName(
        accountName: String,
        isCreditCardCue: Boolean,
        isDebitCardCue: Boolean
    ): Boolean {
        val lower = accountName.trim().lowercase(Locale.ROOT)
        if (isCreditCardCue && (lower.contains("储蓄卡") || lower.contains("借记卡"))) return true
        if (isDebitCardCue && (lower.contains("信用卡") || lower.contains("贷记卡"))) return true
        return false
    }

    private fun cardGroupPreferenceScore(
        account: AccountEntity,
        isCreditCardCue: Boolean,
        isDebitCardCue: Boolean
    ): Int = when {
        isCreditCardCue && account.groupType == AccountGroup.CREDIT && !isConsumerCreditAccount(account) -> 3
        isDebitCardCue && account.groupType == AccountGroup.DEBIT -> 3
        isCreditCardCue && account.groupType == AccountGroup.DEBIT -> 1
        isDebitCardCue && account.groupType == AccountGroup.CREDIT && !isConsumerCreditAccount(account) -> 1
        !isCreditCardCue && !isDebitCardCue && (account.groupType == AccountGroup.DEBIT || account.groupType == AccountGroup.CREDIT) -> 2
        else -> 0
    }

    private fun selectBestCandidateAccount(
        candidates: List<AccountEntity>,
        detectedBanks: List<BankIdentity>,
        isCreditCardCue: Boolean,
        isDebitCardCue: Boolean,
        currency: String
    ): AccountEntity {
        val upperCurrency = currency.uppercase(Locale.ROOT)
        return candidates.sortedWith(
            compareByDescending<AccountEntity> { acc ->
                if (detectedBanks.isNotEmpty() && accountMatchesAnyBank(acc, detectedBanks)) 1 else 0
            }.thenByDescending { acc ->
                cardGroupPreferenceScore(acc, isCreditCardCue, isDebitCardCue)
            }.thenByDescending { acc ->
                if (!isConsumerCreditAccount(acc)) 1 else 0
            }.thenByDescending { acc ->
                if (acc.currencyCode.equals(upperCurrency, ignoreCase = true)) 1 else 0
            }.thenByDescending { it.name.trim().length }
                .thenBy { it.sortOrder }
                .thenBy { it.id }
        ).first()
    }

    private fun matchesCardLast4Alias(pattern: String, accountHint: String, fullText: String): Boolean {
        val cleanPattern = pattern.trim()
        if (cleanPattern.isEmpty()) return false
        if (accountHint.isNotBlank() && accountHint.equals(cleanPattern, ignoreCase = true)) {
            return true
        }
        val escaped = Regex.escape(cleanPattern)
        val cardRegex = Regex(
            "(?:$CARD_LAST4_PREFIX_PATTERN|[*]{2,}|[（(])\\s*$escaped$CARD_LAST4_LOOKAHEAD_PATTERN",
            RegexOption.IGNORE_CASE
        )
        return cardRegex.containsMatchIn(fullText)
    }

    internal fun resolveCategory(
        type: String,
        merchant: String,
        fullText: String,
        ruleDefaultCategoryName: String,
        categories: List<CategoryEntity>
    ): CategoryEntity? {
        val isIncome = type.equals(TransactionType.INCOME, ignoreCase = true)
        if (!isIncome && !type.equals(TransactionType.EXPENSE, ignoreCase = true)) return null
        val typedCategories = categories.filter { it.type.equals(type, ignoreCase = true) }
        if (typedCategories.isEmpty()) return null

        val mappingRules = if (isIncome) INCOME_CATEGORY_KEYWORDS else EXPENSE_CATEGORY_KEYWORDS
        val trimmedMerchant = classificationText(merchant)
        val fullHaystack = "$trimmedMerchant " + classificationText(fullText)

        // 退款单中的商户属于原交易，例如闲鱼退款与闲置转卖需要区分。
        if (isIncome && hasSettledRefundAmount(fullHaystack)) {
            findBestCategoryMatch(REFUND_CANDIDATE_CATEGORIES, typedCategories)?.let { return it }
        }

        // 商户优先匹配：若商户明确且不属于泛平台/泛渠道壳商户，优先仅基于商户名归类，防止底部广告/杂项词抢占分类
        if (trimmedMerchant.isNotEmpty() && !isGenericPlatformShellMerchant(trimmedMerchant)) {
            for ((keywords, candidateCategoryNames) in mappingRules) {
                if (keywords.any { matchesKeyword(trimmedMerchant, it) }) {
                    val matched = findBestCategoryMatch(candidateCategoryNames, typedCategories)
                    if (matched != null) {
                        if (!isIncome &&
                            shouldPreferTakeoutOverMerchantDining(candidateCategoryNames, fullHaystack)
                        ) {
                            findBestCategoryMatch(TAKEOUT_CANDIDATE_CATEGORIES, typedCategories)?.let { return it }
                        }
                        return matched
                    }
                }
            }
        }

        for ((keywords, candidateCategoryNames) in mappingRules) {
            if (keywords.any { matchesKeyword(fullHaystack, it) }) {
                findBestCategoryMatch(candidateCategoryNames, typedCategories)?.let { return it }
            }
        }

        if (ruleDefaultCategoryName.isNotBlank() && ruleDefaultCategoryName.trim() !in FALLBACK_CATEGORIES) {
            findBestCategoryMatch(listOf(ruleDefaultCategoryName), typedCategories)?.let { return it }
        }

        return findExactCategoryMatch(fallbackCategoryName(type), typedCategories)
    }

    private fun fallbackCategoryName(type: String): String = when {
        type.equals(TransactionType.INCOME, true) -> "其他收入"
        type.equals(TransactionType.EXPENSE, true) -> "其他支出"
        else -> ""
    }

    // 移除配送地址、站点地标和商品修饰语，保留“酒店同款浴巾”“地铁玩具”等商品本身。
    private fun classificationText(raw: String): String = raw.lowercase(Locale.ROOT)
        .replace(CLASSIFICATION_NOISE, " ")
        .trim()

    // 短英文缩写只接受完整词。Lawson 中的 aws、Business 中的 bus 都不是分类线索。
    private fun matchesKeyword(text: String, keyword: String): Boolean =
        SHORT_KEYWORD_PATTERNS[keyword]?.containsMatchIn(text) ?: text.contains(keyword)

    private fun isGenericPlatformShellMerchant(merchant: String): Boolean {
        val trimmed = merchant.trim()
        if (trimmed.isEmpty()) return true
        val lower = trimmed.lowercase(Locale.ROOT)
        if (lower in GENERIC_PLATFORM_SHELL_MERCHANTS) return true
        if (GENERIC_MERCHANT_PREFIXES.any { lower.startsWith(it) }) return true
        if (GENERIC_MERCHANT_SUFFIXES.any { lower.endsWith(it) }) return true
        if (GENERIC_PLATFORM_SHELL_SUBSTRINGS.any { lower.contains(it) }) return true
        return PLATFORM_STORE_SUFFIX_REGEX.containsMatchIn(lower)
    }

    private fun shouldPreferTakeoutOverMerchantDining(
        candidateCategoryNames: List<String>,
        fullHaystack: String
    ): Boolean {
        if (candidateCategoryNames.none { it in DINING_CATEGORY_NAMES }) return false
        return TAKEOUT_OVERRIDE_KEYWORDS.any { fullHaystack.contains(it) }
    }

    internal fun hasSettledRefundAmount(text: String): Boolean =
        SETTLED_REFUND_AMOUNT.containsMatchIn(text) && !EXPECTED_SETTLEMENT.containsMatchIn(text)

    internal fun isIncompletePayment(title: String, content: String): Boolean =
        EXPECTED_SETTLEMENT.containsMatchIn(content) || EXPECTED_SETTLEMENT.containsMatchIn(title) ||
            (INCOMPLETE_PAYMENT.containsMatchIn(content) && !COMPLETED_PAYMENT.containsMatchIn(content)) ||
            (INCOMPLETE_PAYMENT.containsMatchIn(title) && !COMPLETED_PAYMENT.containsMatchIn(content) &&
                !COMPLETED_PAYMENT.containsMatchIn(title))

    internal fun isSingleRefundNotice(text: String): Boolean =
        ORIGINAL_ORDER.containsMatchIn(text) && SETTLED_REFUND_AMOUNT.findAll(text).take(2).count() == 1

    private fun amountFromMatch(match: MatchResult, text: String): Pair<Long, String>? {
        val (_, prefix, number, suffix) = match.groupValues
        val amount = MoneyAmount.parseToMicros(number) ?: return null
        if (amount <= 0L) return null
        return amount to resolveCurrencyFromTokens(prefix, suffix, text)
    }

    private fun extractAmountAndCurrency(cleanedText: String): Pair<Long, String>? {
        // 优先 1：动账动词紧跟币种与金额
        VERB_AMOUNT_REGEX.find(cleanedText)?.let { match ->
            amountFromMatch(match, cleanedText)?.let { return it }
        }

        // 优先 2：明确带币种符号或货币单位的金额（使用 findAll 跳过日期/编号等无币种纯数字）
        for (match in CURRENCY_AMOUNT_REGEX.findAll(cleanedText)) {
            if (match.groupValues[1].isNotBlank() || match.groupValues[3].isNotBlank()) {
                amountFromMatch(match, cleanedText)?.let { return it }
            }
        }

        // 优先 3：裸小数金额（排除日期/时间/4位纯整数尾号）
        DECIMAL_AMOUNT_REGEX.find(cleanedText)?.let { match ->
            val micros = MoneyAmount.parseToMicros(match.value)
            if (micros != null && micros > 0L) {
                val cur = CurrencyCatalog.detectCurrencyFromText(cleanedText, CurrencyCatalog.DEFAULT_BASE_CURRENCY)
                return micros to cur
            }
        }
        return null
    }

    private fun resolveCurrencyFromTokens(
        prefixCur: String,
        suffixCur: String,
        fullText: String
    ): String {
        val rawToken = if (suffixCur == "元" &&
            prefixCur.trim().uppercase(Locale.ROOT) in CurrencyCatalog.AMBIGUOUS_ASCII_CODES
        ) {
            suffixCur
        } else {
            prefixCur.ifBlank { suffixCur }
        }
        if (rawToken.isNotBlank()) {
            return normalizeCurrencyToken(rawToken, CurrencyCatalog.DEFAULT_BASE_CURRENCY)
        }
        return CurrencyCatalog.detectCurrencyFromText(fullText, CurrencyCatalog.DEFAULT_BASE_CURRENCY)
    }

    internal fun normalizeCurrencyToken(raw: String, defaultCode: String): String =
        CurrencyCatalog.normalizeCurrencyToken(raw, defaultCode)

    /**
     * 严格币种规范化：仅返回 CurrencyCatalog 中合法的 ISO 4217 币种代码；无法识别时返回 null，避免造出脏币种。
     */
    internal fun normalizeStrictCurrencyCode(raw: String?): String? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        val normalized = normalizeCurrencyToken(trimmed, defaultCode = "").trim().uppercase(Locale.ROOT)
        if (normalized.isEmpty()) return null
        return KNOWN_CURRENCY_CODES.firstOrNull { it.equals(normalized, ignoreCase = true) }
    }

    /**
     * 从外币消费短信/通知中提取显式实扣人民币金额（如“折合人民币108.50元” / “折合CNY 108.50”）。
     */
    internal fun extractSettledCnyMicros(text: String, origCurrency: String): Long? {
        if (origCurrency.equals(CurrencyCatalog.DEFAULT_BASE_CURRENCY, ignoreCase = true)) return null
        if (text.isBlank()) return null
        val cleaned = classificationText(stripBalanceClauses(text))
        val match = SETTLED_CNY_AMOUNT_REGEX.find(cleaned) ?: return null
        val numStr = match.groupValues.getOrNull(1)?.takeIf { it.isNotBlank() }
            ?: match.groupValues.getOrNull(2)?.takeIf { it.isNotBlank() }
            ?: return null
        return MoneyAmount.parseToMicros(numStr)?.takeIf { it > 0L }
    }

    internal fun resolveSettledAccountAmountMicros(
        text: String,
        origCurrency: String,
        accountId: Long?,
        accounts: List<AccountEntity>
    ): Long? {
        val settledCny = extractSettledCnyMicros(text, origCurrency) ?: return null
        val targetAccCurrency = accountId?.let { id ->
            accounts.firstOrNull { it.id == id }?.currencyCode
        } ?: CurrencyCatalog.DEFAULT_BASE_CURRENCY
        return if (targetAccCurrency.equals(CurrencyCatalog.DEFAULT_BASE_CURRENCY, ignoreCase = true)) {
            settledCny
        } else {
            null
        }
    }

    internal fun extractAccountHint(text: String): String {
        val match = CARD_LAST4_REGEX.find(text) ?: return ""
        return match.groupValues.getOrNull(1).orEmpty().trim()
    }

    internal fun extractMerchant(title: String, content: String): String {
        val candidates = listOf(content, title)
        for (text in candidates) {
            for (pattern in MERCHANT_EXTRACT_REGEXES) {
                for (match in pattern.findAll(text)) {
                    val extracted = cleanMerchant(match.groupValues.getOrNull(1).orEmpty())
                    if (extracted.isNotBlank() && !isAccountOrPlatformShellMerchant(extracted)) {
                        return extracted
                    }
                }
            }
        }
        extractTransitCardName(content)?.let { return it }
        extractTransitCardName(title)?.let { return it }

        val cleanTitle = cleanMerchant(title)
        if (cleanTitle.isNotBlank() &&
            !PURE_SHORTCODE_REGEX.matches(cleanTitle) &&
            !GENERIC_TITLES.any { cleanTitle.equals(it, ignoreCase = true) || cleanTitle.startsWith("短信 (") } &&
            !isAccountOrPlatformShellMerchant(cleanTitle)
        ) {
            return cleanTitle
        }

        for (text in candidates) {
            for (match in SMS_SIGNATURE_REGEX.findAll(text)) {
                val rawSig = match.groupValues.getOrNull(1).orEmpty().trim()
                if (rawSig.isBlank()) continue
                if (MEANINGLESS_SMS_SIGNATURES.any { rawSig.equals(it, ignoreCase = true) }) continue
                val cleaned = cleanMerchant(rawSig)
                if (cleaned.isNotBlank() &&
                    !MEANINGLESS_SMS_SIGNATURES.any { cleaned.equals(it, ignoreCase = true) } &&
                    !PURE_SHORTCODE_REGEX.matches(cleaned) &&
                    !isAccountOrPlatformShellMerchant(cleaned)
                ) {
                    return cleaned
                }
            }
        }
        return ""
    }

    internal fun extractTransitCardName(text: String): String? {
        if (text.isBlank()) return null
        val cleaned = stripBalanceClauses(text)
        return TRANSIT_CARD_NAMES.firstOrNull { cleaned.contains(it, ignoreCase = true) }
    }

    fun inferAutoTags(
        sourcePackage: String,
        merchant: String,
        fullText: String,
        categoryName: String = "",
        currency: String = "CNY"
    ): String {
        val pkg = sourcePackage.trim().lowercase(Locale.ROOT)
        val rawMerchant = merchant.trim()
        val rawFullText = fullText.trim()
        val cat = categoryName.trim()
        val cur = currency.trim().uppercase(Locale.ROOT)
        val tags = mutableListOf<String>()

        val shoppingPlatformTag = resolveShoppingPlatformTag(
            sourcePackageLower = pkg,
            merchant = rawMerchant,
            fullText = rawFullText
        )

        if (isCommuteScene(pkg, rawMerchant, rawFullText, cat, shoppingPlatformTag)) {
            tags.add("通勤")
        }

        if (shoppingPlatformTag != null) {
            tags.add(shoppingPlatformTag)
        }

        if (isBusinessTripScene(rawMerchant, rawFullText, cat)) {
            tags.add("差旅")
        }

        if (cur.isNotBlank() && cur != CurrencyCatalog.DEFAULT_BASE_CURRENCY) {
            tags.add("跨境")
        }

        return TagTextCodec.format(tags)
    }

    private fun resolveShoppingPlatformTag(
        sourcePackageLower: String,
        merchant: String,
        fullText: String
    ): String? {
        PACKAGE_TO_SHOPPING_PLATFORM[sourcePackageLower]?.let { return it }

        val merchantLower = merchant.lowercase(Locale.ROOT)
        if (merchantLower.isNotBlank()) {
            matchShoppingPlatformInText(merchantLower)?.let { return it }
        }

        val fullTextLower = fullText.lowercase(Locale.ROOT)
        if (fullTextLower.isNotBlank()) {
            matchShoppingPlatformInText(fullTextLower)?.let { return it }
        }
        return null
    }

    private fun matchShoppingPlatformInText(lower: String): String? = when {
        lower.contains("拼多多") ||
            lower.contains("多多买菜") ||
            lower.contains("寻梦") ||
            lower.contains("pinduoduo") ||
            PDD_WORD_REGEX.containsMatchIn(lower) -> "拼多多"

        lower.contains("淘宝") ||
            lower.contains("天猫") ||
            lower.contains("闲鱼") ||
            lower.contains("taobao") ||
            lower.contains("tmall") ||
            lower.contains("idlefish") -> "淘宝"

        lower.contains("京东") ||
            lower.contains("京喜") ||
            lower.contains("网银在线") ||
            lower.contains("jingdong") ||
            JD_WORD_REGEX.containsMatchIn(lower) -> "京东"

        lower.contains("美团") ||
            lower.contains("大众点评") ||
            lower.contains("三快在线") ||
            lower.contains("meituan") ||
            lower.contains("dianping") -> "美团"

        lower.contains("饿了么") ||
            lower.contains("拉扎斯") ||
            ELEME_WORD_REGEX.containsMatchIn(lower) -> "饿了么"

        lower.contains("抖音") ||
            lower.contains("合众易宝") ||
            DOUYIN_WORD_REGEX.containsMatchIn(lower) -> "抖音"

        lower.contains("小红书") ||
            lower.contains("行吟信息") ||
            XHS_WORD_REGEX.containsMatchIn(lower) -> "小红书"

        lower.contains("得物") ||
            lower.contains("识装") ||
            DUAPP_WORD_REGEX.containsMatchIn(lower) ||
            DEWU_DU_ALIAS_REGEX.containsMatchIn(lower) -> "得物"

        lower.contains("唯品会") ||
            lower.contains("唯品") ||
            VIPSHOP_WORD_REGEX.containsMatchIn(lower) -> "唯品会"

        lower.contains("盒马") ||
            FRESHIPPO_WORD_REGEX.containsMatchIn(lower) -> "盒马"

        lower.contains("山姆") ||
            lower.contains("sam's club") ||
            SAMSCLUB_WORD_REGEX.containsMatchIn(lower) -> "山姆"

        else -> null
    }

    private fun isCommuteScene(
        pkg: String,
        merchant: String,
        fullText: String,
        categoryName: String,
        shoppingPlatformTag: String?
    ): Boolean {
        if (pkg in STRICT_TRANSIT_PACKAGES) return true

        val rawCombined = "$merchant $fullText"
        val cleanMerchant = TRANSIT_ADDRESS_OR_MERCH_NOISE_REGEX.replace(merchant, " ").lowercase(Locale.ROOT).trim()
        val cleanFullText = TRANSIT_ADDRESS_OR_MERCH_NOISE_REGEX.replace(fullText, " ").lowercase(Locale.ROOT).trim()
        val cleanCombined = "$cleanMerchant $cleanFullText".trim()

        if (pkg in WALLET_TRANSIT_PACKAGES && (
                cleanCombined.contains("刷卡") ||
                    cleanCombined.contains("乘车") ||
                    cleanCombined.contains("出站") ||
                    cleanCombined.contains("扣费") ||
                    TRANSIT_CARD_NAMES.any { cleanCombined.contains(it.lowercase(Locale.ROOT)) }
                )
        ) {
            return true
        }

        val hasFalsePositiveNoise = TRANSIT_ADDRESS_OR_MERCH_NOISE_REGEX.containsMatchIn(rawCombined)
        val hasShoppingItemNoise = COMMUTE_NON_RIDE_ITEM_MODIFIERS.any { rawCombined.lowercase(Locale.ROOT).contains(it) }
        val hasExplicitOperatorOrFare =
            TRANSIT_CARD_NAMES.any { cleanCombined.contains(it.lowercase(Locale.ROOT)) } ||
                COMMUTE_EXPLICIT_PHRASES.any { cleanCombined.contains(it) } ||
                COMMUTE_MERCHANT_KEYWORDS.any { cleanMerchant.contains(it) }

        if (hasExplicitOperatorOrFare) {
            return true
        }

        val isGoodsEcommerce = shoppingPlatformTag != null && shoppingPlatformTag != "美团" && shoppingPlatformTag != "饿了么"
        if (!isGoodsEcommerce && !hasShoppingItemNoise && (
                cleanCombined.contains("地铁") ||
                    cleanCombined.contains("公交") ||
                    cleanCombined.contains("轻轨") ||
                    cleanCombined.contains("轨道交通")
                )
        ) {
            return true
        }

        return categoryName in COMMUTE_TAG_CATEGORIES && !hasFalsePositiveNoise && !hasShoppingItemNoise
    }

    private fun isBusinessTripScene(
        merchant: String,
        fullText: String,
        categoryName: String
    ): Boolean {
        val rawCombined = "$merchant $fullText"
        val hasFalsePositiveNoise = TRAVEL_ADDRESS_OR_MERCH_NOISE_REGEX.containsMatchIn(rawCombined)
        val cleanMerchant = TRAVEL_ADDRESS_OR_MERCH_NOISE_REGEX.replace(merchant, " ").lowercase(Locale.ROOT).trim()
        val cleanFullText = TRAVEL_ADDRESS_OR_MERCH_NOISE_REGEX.replace(fullText, " ").lowercase(Locale.ROOT).trim()
        val cleanCombined = "$cleanMerchant $cleanFullText".trim()

        val hasExplicitBrand = TRAVEL_BOOKING_BRANDS.any { cleanCombined.contains(it) }
        val hasExplicitBookingPhrase = TRAVEL_EXPLICIT_PHRASES.any { cleanCombined.contains(it) }
        val hasMerchantTravelCue = TRAVEL_MERCHANT_KEYWORDS.any { cleanMerchant.contains(it) }
        val hasHotelNonShoppingCue = !TRAVEL_NON_BOOKING_ITEM_MODIFIERS.any { cleanCombined.contains(it) } &&
            (cleanCombined.contains("酒店") || cleanCombined.contains("民宿") || cleanCombined.contains("宾馆"))
        val hasFlightNonShoppingCue = !TRAVEL_NON_BOOKING_ITEM_MODIFIERS.any { cleanCombined.contains(it) } &&
            (cleanCombined.contains("机票") || cleanCombined.contains("航空"))

        if (hasExplicitBrand || hasExplicitBookingPhrase || hasMerchantTravelCue ||
            hasHotelNonShoppingCue || hasFlightNonShoppingCue
        ) {
            return true
        }

        val isTravelCategory = categoryName in TRAVEL_TAG_CATEGORIES ||
            categoryName.contains("差旅") ||
            categoryName.contains("住宿") ||
            categoryName.contains("旅行")
        return isTravelCategory && !hasFalsePositiveNoise
    }

    private fun cleanMerchant(raw: String): String {
        var s = raw.trim()
        // 剥离开头常见介词、标点与前缀
        s = s.replace(Regex("^[：:，,。\\-—\\s向在给于]+"), "")
        s = s.replace(Regex("[：:，,。.;；\\s]+$"), "")
        // 截断后半句常见连接词及余额/扣费残余
        s = MERCHANT_TRAILING_NOISE_REGEX.replace(s, "").trim()
        s = s.replace(Regex("^[：:，,。\\-—\\s向在给于]+"), "")
        s = s.replace(Regex("[：:，,。.;；\\s]+$"), "")
        return s.take(40)
    }

    private fun inferDominantType(lowerText: String): String {
        val expenseIdx = EXPENSE_VERBS.mapNotNull { verb ->
            lowerText.indexOf(verb).takeIf { it >= 0 }
        }.minOrNull() ?: Int.MAX_VALUE
        val incomeIdx = INCOME_VERBS.mapNotNull { verb ->
            lowerText.indexOf(verb).takeIf { it >= 0 }
        }.minOrNull() ?: Int.MAX_VALUE
        return if (incomeIdx < expenseIdx) TransactionType.INCOME else TransactionType.EXPENSE
    }

    private fun stripBalanceClauses(text: String): String {
        return text
            .replace(BALANCE_CLAUSE_REGEX, " ")
            .replace(CARD_LAST4_REGEX, " ")
    }

    private fun buildCombinedText(title: String, content: String): String {
        val t = title.trim()
        val c = content.trim()
        return when {
            t.isBlank() -> c
            c.isBlank() -> t
            c.contains(t) -> c
            else -> "$t $c"
        }
    }

    private fun buildCompactNote(
        title: String,
        content: String,
        merchant: String,
        accountHint: String = ""
    ): String {
        val raw = content.trim().ifBlank { title.trim() }
        return cleanSingleChannelNote(
            rawNote = raw,
            merchant = merchant,
            accountHint = accountHint,
            maxLength = 80
        )
    }

    private fun matchesSourcePackage(rulePkg: String, inputPkg: String): Boolean {
        val trimmed = rulePkg.trim()
        if (trimmed.isEmpty() || trimmed == "*") return true
        return trimmed.split(",").any { it.trim().equals(inputPkg.trim(), ignoreCase = true) }
    }

    private fun matchesChannel(ruleChannel: String, inputChannel: String): Boolean {
        val trimmed = ruleChannel.trim()
        if (trimmed.isEmpty() || trimmed.equals("ANY", ignoreCase = true)) return true
        return trimmed.equals(inputChannel.trim(), ignoreCase = true)
    }

    private fun compileRegex(pattern: String): Regex? =
        runCatching { Regex(pattern, setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)) }.getOrNull()

    private fun groupValueOrNull(match: MatchResult, groupIndex: Int): String? {
        if (groupIndex <= 0 || groupIndex >= match.groupValues.size) return null
        return match.groupValues[groupIndex].takeIf { it.isNotBlank() }
    }

    companion object {
        private val FALLBACK_CATEGORIES = setOf("其他支出", "其他收入")
        private val SHORT_KEYWORD_PATTERNS = listOf("aws", "bus", "spa", "etc", "psn", "wps", "ssd", "ktv", "kfc")
            .associateWith { Regex("(?<![a-z])$it(?![a-z])") }
        private val EXPECTED_SETTLEMENT = Regex("(?:预计|预估|等待|尚未|稍后|将于)[^，,。；;\\n]{0,20}(?:到账|入账|退回)")
        private val INCOMPLETE_PAYMENT = Regex(
            "(?:支付|付款|扣款|交易|转账|退款|还款)(?:已)?(?:失败|取消|关闭|未完成|处理中)" +
                "|等待(?:买家)?付款|待支付|待付款|未支付|订单已取消|退款申请|申请退款|退款审核中"
        )
        private val COMPLETED_PAYMENT = Regex(
            "(?:支付|付款|扣款|收款|转账|退款|还款)成功|退款(?:已)?(?:到账|入账)|(?:已|原路)退回|已全额退款"
        )
        private val PAYMENT_CHANNEL_LABEL = Regex("支付宝|微信支付(?!成功|完成|[：:\\s]*[¥￥0-9])|微信收款助手|收款方|付款方")
        private val CLASSIFICATION_NOISE = Regex(
            "(?:收货|配送|收件|寄送|送货|联系|送达)地址[:：]?\\s*[^\\n;；。·]*" +
                "|(?:公交卡|交通卡|地铁卡|一卡通)(?=(?:保护)?(?:套|壳|贴|挂件|挂绳|夹|袋))" +
                "|(?:地铁|公交车?|高铁|动车|火车|轻轨|铁路)(?=玩具|模型|积木|拼图|绘本|贴纸|摆件|手办|挂件|周边|同款)" +
                "|(?:地铁|公交|高铁|火车)站?(?=旁|边|附近|对面|门口|路口|出口|入口)" +
                "|(?:酒店|宾馆|民宿|客栈|旅馆)(?=同款|风|专用|用品|布草|香薰|拖鞋|洗漱|毛巾|浴巾|枕头|床单|四件套|一次性|模型|玩具)" +
                "|航空(?=铝|级|杯|水杯|箱|包|材质|材料|模型|玩具)|机票(?=盲盒)" +
                "|手机(?:银行|钱包)|会员(?:商店|超市|专属|折扣|优惠|积分|价)"
        )

        private val STRONG_NOISE_KEYWORDS = listOf(
            "验证码", "校验码", "动态码", "动态口令", "一次性密码", "安全码", "取件码", "提货码",
            "verification code", "security code", "one-time password", "passcode", " otp"
        )

        private val PROMO_NOISE_KEYWORDS = listOf(
            "回td", "td退订", "退订回t", "回复td", "回复t退订", "点击退订",
            "最高可借", "申请额度", "额度提升", "年化利率", "免息分期",
            "限时优惠", "专享礼遇", "立即领取", "立减金", "优惠券", "代金券",
            "邀您体验", "抽奖", "中奖通知"
        )

        private val SYSTEM_NOISE_KEYWORDS = listOf(
            "系统更新", "版本更新", "软件更新", "固件更新", "下载完成", "正在下载安装包",
            "system update", "software update", "download complete"
        )

        private val LOGIN_NOISE_KEYWORDS = listOf(
            "登录验证", "异地登录", "登录提醒", "已成功登录", "账号登录",
            "密码修改", "密码重置", "修改密码", "login alert", "new sign-in"
        )

        private val DELIVERY_NOISE_KEYWORDS = listOf(
            "快件", "包裹", "已签收", "派送中", "正在派送", "派件", "已揽收",
            "菜鸟驿站", "丰巢", "快递柜", "运单号", "快递单号", "物流更新", "已发货"
        )

        private val BILL_REMINDER_KEYWORDS = listOf(
            "本期应还", "最后还款日", "最低还款", "未出账单", "账单已出", "请及时还款", "请按时还款"
        )

        private val BILL_PAID_KEYWORDS = listOf(
            "已扣款", "还款成功", "自动还款成功", "扣款成功"
        )

        private val TRANSIT_NON_PAYMENT_NOISE_KEYWORDS = listOf(
            "进站成功", "已进站", "刷卡进站", "闸机已开启", "请刷卡出站",
            "余额不足", "请及时充值", "开卡成功", "nfc已开启", "nfc 已开启"
        )

        private val TRANSIT_CHARGE_KEYWORDS = listOf(
            "出站扣费", "乘车扣费", "刷卡消费", "刷卡扣费", "本次消费", "本次扣费", "本次扣款",
            "扣费", "扣款", "消费", "实扣", "车费", "支出", "付款", "支付"
        )

        private val PAYMENT_CONFIRM_KEYWORDS = listOf(
            "微信支付", "付款", "扣款", "消费", "支付成功", "实付", "入账", "到账", "收款",
            "you spent", "charged", "paid", "payment of"
        )

        private val EXPENSE_VERBS = listOf(
            "出站扣费", "乘车扣费", "刷卡消费", "刷卡扣费", "本次消费", "本次扣费", "本次扣款",
            "支出", "消费", "扣款", "付款", "支付", "转出", "代扣", "已扣", "刷卡", "扣费", "实扣", "车费",
            "spent", "paid", "charged", "payment", "purchase", "debited", "deducted"
        )

        private val INCOME_VERBS = listOf(
            "收入", "入账", "转入", "到账", "收款", "退款", "退回", "返现", "工资", "奖金",
            "分红", "报销", "存入", "received", "credited", "deposited", "refund", "cashback"
        )

        private val GENERIC_TITLES = setOf(
            "微信", "微信支付", "微信收款助手", "服务通知", "支付宝", "云闪付",
            "短信", "信息", "通知", "系统通知", "银行通知"
        )

        private val TRANSIT_CARD_NAMES = listOf(
            "小米钱包NFC公交卡", "京津冀互联互通卡", "重庆畅通卡", "上海交通卡", "深圳通互联互通卡",
            "市政交通一卡通", "北京一卡通", "广州羊城通", "羊城通", "岭南通", "深圳通", "长安通", "天府通",
            "金陵通", "江苏交通一卡通", "武汉通", "琴岛通", "燕赵通", "绿城通",
            "潇湘卡", "甬城通", "苏州市民卡", "合肥通", "洪城一卡通", "广西交通一卡通",
            "吉林通", "哈尔滨城市通", "八达通", "畅通卡", "交通一卡通", "交通联合卡",
            "公交卡", "交通卡", "地铁卡"
        )

        private val TRANSIT_CARD_EXEMPT_KEYWORDS = listOf(
            "公交卡", "交通卡", "地铁卡", "一卡通", "通卡", "八达通"
        )

        private val TRAILING_CARD_TAIL_SUFFIX_REGEX = Regex(
            "(?:\\s*[（(]\\s*(?:尾号\\s*)?(?:[*xX]*\\d{4}|[A-Za-z]{3})\\s*[)）]|\\s*(?:尾号)?\\s*\\d{4})+$"
        )

        private val EXTENDED_BANK_ISSUER_SHELL_REGEX = Regex(
            "^(?:中国)?[\\u4e00-\\u9fa5]{2,10}(?:银行|信用社|农信社?|农商行?|农商银行)(?:信用卡|储蓄卡|借记卡|贷记卡|银行卡|一卡通|龙卡|万事达|信用卡中心|账单|通知|电子银行|手机银行|网上银行|掌上银行|客服|服务|提醒)?$" +
                "|^(?:工行|农行|中行|建行|交行|招行|浦发|中信|兴业|光大|民生|广发|平安|华夏|邮储|微众|网商|汇丰|渣打|花旗)(?:信用卡|储蓄卡|借记卡|贷记卡|银行卡|万事达|龙卡|一卡通|银行)?$" +
                "|^(?:手机银行|网上银行|电子银行|掌上银行|银行通知|银行账单|发卡银行|银行信用卡中心|信用卡中心|全币种信用卡|银行储蓄卡|银行信用卡|默认账户)$" +
                "|^(?:hsbc|citibank|citi|amex|american express|chase|standard chartered|monzo|starling|barclays|dbs|ocbc|uob|bank of america|boa|capital one|discover|visa|mastercard|unionpay|wise|revolut|paypal|spdb|cmb|icbc|ccb|abc|boc|psbc|citic|ceb|hxb|cmbc|cgb|pab|cib)(?:\\s+(?:bank|card|credit|debit|usd|eur|gbp|hkd|sgd|jpy|cny))?$",
            RegexOption.IGNORE_CASE
        )

        private val ACCOUNT_OR_PLATFORM_SHELL_MERCHANTS: Set<String> = setOf(
            "微信", "微信支付", "微信零钱", "微信收款助手", "零钱", "零钱通",
            "支付宝", "支付宝支付", "支付宝余额", "支付宝小荷包", "支付宝零花钱", "余额宝", "余利宝",
            "云闪付", "银联", "银联云闪付", "财付通",
            "qq钱包", "qq余额", "qq零钱",
            "京东支付", "京东金融", "美团支付", "美团月付", "抖音支付", "拼多多支付",
            "apple pay", "华为钱包", "小米钱包", "手机钱包", "钱包",
            "花呗", "蚂蚁花呗", "白条", "京东白条", "借呗", "微粒贷", "月付", "分付", "先用后付", "信用购", "放心借", "任性付", "拿去花",
            "现金", "信用卡", "储蓄卡", "借记卡", "贷记卡", "银行卡", "银行", "账户", "账号",
            "wise", "revolut", "paypal"
        )

        private fun normalizeShellCandidate(raw: String): String {
            val base = normalizeMerchantForMatch(raw)
            if (base.isEmpty()) return ""
            val strippedTail = TRAILING_CARD_TAIL_SUFFIX_REGEX.replace(base, "").trim()
            return strippedTail.ifEmpty { base }
        }

        internal fun isTransitCardMerchant(candidate: String): Boolean {
            val trimmed = candidate.trim()
            if (trimmed.isEmpty()) return false
            if (trimmed.contains("银行") &&
                !trimmed.contains("公交卡") &&
                !trimmed.contains("交通卡") &&
                !trimmed.contains("地铁卡") &&
                !trimmed.contains("交通一卡通") &&
                !trimmed.contains("畅通卡")
            ) {
                return false
            }
            return TRANSIT_CARD_NAMES.any { trimmed.contains(it, ignoreCase = true) } ||
                TRANSIT_CARD_EXEMPT_KEYWORDS.any { trimmed.contains(it, ignoreCase = true) }
        }

        internal fun isAccountOrPlatformShellMerchant(
            candidate: String,
            resolvedAccountName: String = ""
        ): Boolean {
            val trimmed = candidate.trim()
            if (trimmed.isEmpty()) return false
            if (isTransitCardMerchant(trimmed)) return false

            val norm = normalizeMerchantForMatch(trimmed)
            val stripped = normalizeShellCandidate(trimmed)

            if (isBankIssuerShellMerchant(norm) || isBankIssuerShellMerchant(stripped)) return true
            if (EXTENDED_BANK_ISSUER_SHELL_REGEX.matches(norm) || EXTENDED_BANK_ISSUER_SHELL_REGEX.matches(stripped)) return true
            if (norm in ACCOUNT_OR_PLATFORM_SHELL_MERCHANTS || stripped in ACCOUNT_OR_PLATFORM_SHELL_MERCHANTS) return true

            val cleanResolvedAcc = resolvedAccountName.trim()
            if (cleanResolvedAcc.isNotEmpty() && !isTransitCardMerchant(cleanResolvedAcc)) {
                val normAcc = normalizeMerchantForMatch(cleanResolvedAcc)
                val strippedAcc = normalizeShellCandidate(cleanResolvedAcc)
                if (norm == normAcc || (stripped.length >= 2 && stripped == strippedAcc)) {
                    return true
                }
            }
            return false
        }

        internal fun sanitizeCounterpartyMerchant(
            candidate: String,
            resolvedAccountName: String = ""
        ): String {
            val trimmed = candidate.trim()
            if (trimmed.isEmpty()) return ""
            return if (isAccountOrPlatformShellMerchant(trimmed, resolvedAccountName)) "" else trimmed
        }

        private val STRICT_TRANSIT_PACKAGES = setOf(
            "com.miui.tsmclient", "com.bmac.nfc", "com.sptcc.shanghai",
            "com.lingnan.pass", "com.cqrcb.cqpass", "com.octopuscards.nfc_reader"
        )

        private val WALLET_TRANSIT_PACKAGES = setOf(
            "com.mipay.wallet", "com.xiaomi.pass", "com.huawei.wallet",
            "com.hihonor.wallet", "com.finshell.wallet", "com.coloros.wallet",
            "com.vivo.wallet", "com.samsung.android.spay"
        )

        internal val SHOPPING_PLATFORM_TAGS: Set<String> = setOf(
            "拼多多", "淘宝", "京东", "美团", "饿了么", "抖音", "小红书", "得物", "唯品会", "盒马", "山姆"
        )

        private val PACKAGE_TO_SHOPPING_PLATFORM: Map<String, String> = mapOf(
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

        private val PDD_WORD_REGEX = Regex("(?<![a-z0-9])pdd(?![a-z0-9])")
        private val JD_WORD_REGEX = Regex("(?<![a-z0-9])jd(?![a-z0-9])")
        private val ELEME_WORD_REGEX = Regex("(?<![a-z0-9])ele\\.?me(?![a-z0-9])")
        private val DOUYIN_WORD_REGEX = Regex("(?<![a-z0-9])douyin(?![a-z0-9])")
        private val XHS_WORD_REGEX = Regex("(?<![a-z0-9])(?:xiaohongshu|xhs)(?![a-z0-9])")
        private val DUAPP_WORD_REGEX = Regex("(?<![a-z0-9])(?:duapp|poizon)(?![a-z0-9])")
        private val VIPSHOP_WORD_REGEX = Regex("(?<![a-z0-9])vipshop(?![a-z0-9])")
        private val FRESHIPPO_WORD_REGEX = Regex("(?<![a-z0-9])freshippo(?![a-z0-9])")
        private val SAMSCLUB_WORD_REGEX = Regex("(?<![a-z0-9])samsclub(?![a-z0-9])")
        private val DEWU_DU_ALIAS_REGEX = Regex(
            "(?:^|[\\s:：,，。·(\\[]|[向在给])毒(?:\\s*app|商城|平台)?(?=$|[\\s:：,，。·)\\]]|付款|支付|消费|订单)",
            RegexOption.IGNORE_CASE
        )

        private val COMMUTE_TAG_CATEGORIES = setOf(
            "地铁公交", "打车", "网约打车", "共享单车", "交通出行", "交通", "通勤"
        )

        private val COMMUTE_EXPLICIT_PHRASES = listOf(
            "乘车码", "扫码乘车", "刷码乘车", "出站扣费", "进站扣费", "乘车扣费", "地铁闸机", "地铁扣费",
            "地铁车费", "地铁票", "地铁乘车", "地铁刷卡", "地铁出行", "公交扣费", "公交车费", "公交票",
            "公交乘车", "公交刷卡", "公共交通", "公交出行", "轨道交通", "刷卡乘车",
            "滴滴", "高德打车", "曹操出行", "t3出行", "花小猪", "享道出行", "如祺出行",
            "首汽约车", "神州专车", "网约车", "出租车", "打车",
            "共享单车", "哈啰单车", "青桔单车", "美团单车", "哈啰出行"
        )

        private val COMMUTE_MERCHANT_KEYWORDS = listOf(
            "地铁", "公交", "轻轨", "轨道交通", "滴滴", "打车", "网约车", "出租车",
            "共享单车"
        )

        private val COMMUTE_NON_RIDE_ITEM_MODIFIERS = listOf(
            "卡套", "保护套", "卡贴", "玩具", "模型", "积木", "手办", "摆件",
            "拼图", "绘本", "贴纸", "挂件", "钥匙扣", "车模", "周边", "海报", "同款"
        )

        private val TRANSIT_ADDRESS_OR_MERCH_NOISE_REGEX = Regex(
            "(?:收货地址|配送地址|收件地址|寄送地址|送货地址|联系地址|送达地址|收货人|收件人|地址)[:：]?\\s*[^\\n;；。·]*" +
                "|(?:公交卡|交通卡|地铁卡|一卡通|乘车卡|门禁卡|公交|地铁|高铁|动车|火车)\\s*(?:保护)?(?:套|壳|贴纸|贴|挂件|挂绳|夹|袋)" +
                "|(?:地铁|公交|公交车|高铁|动车|火车|轻轨|列车|轨道|铁路)\\s*(?:玩具|模型|积木|拼图|绘本|贴纸|摆件|手办|挂件|车模|抱枕|周边|海报|钥匙扣|同款|拼装)" +
                "|(?:玩具|模型|积木|拼图|手办|摆件|挂件|钥匙扣|贴纸|周边)[^\\n,，。;；]{0,6}(?:地铁|公交|高铁|动车|火车|轻轨|列车)" +
                "|(?:地铁|公交|轻轨|高铁|火车|汽车)站?(?:旁|边|附近|对面|门口|路口|出口|入口|[a-z0-9]+口)" +
                "|(?:地铁站|公交站|高铁站|火车站)(?:台|牌)?(?![\\s\\S]{0,12}(?:进站|出站|乘车|扣费|闸机|购票|车票))",
            RegexOption.IGNORE_CASE
        )

        private val TRAVEL_TAG_CATEGORIES = setOf(
            "旅行住宿", "差旅住宿", "机票船票", "高铁火车", "酒店民宿", "景点门票", "旅游门票", "差旅", "住宿", "旅行"
        )

        private val TRAVEL_BOOKING_BRANDS = listOf(
            "携程", "飞猪", "去哪儿", "同程", "途牛", "马蜂窝", "航旅纵横",
            "12306", "中国铁路",
            "国航", "东航", "南航", "海航", "厦航", "川航", "深航", "山航",
            "春秋航空", "吉祥航空", "航空公司", "airlines", "airways",
            "华住", "亚朵", "全季", "汉庭", "如家", "桔子酒店", "桔子水晶",
            "锦江之星", "维也纳酒店", "格林豪泰", "海友", "漫心",
            "希尔顿", "万豪", "洲际", "喜来登", "凯悦", "香格里拉", "威斯汀",
            "皇冠假日", "丽思卡尔顿", "悦榕庄", "airbnb", "booking", "agoda",
            "expedia", "trip.com", "hilton", "marriott", "hyatt"
        )

        private val TRAVEL_EXPLICIT_PHRASES = listOf(
            "机票预订", "机票订单", "往返机票", "单程机票", "登机牌", "电子客票", "航班", "船票",
            "铁路购票", "火车票", "高铁票", "动车票", "高铁车票", "动车车票",
            "酒店预订", "酒店订单", "酒店住宿", "民宿预订", "民宿订单", "宾馆住宿",
            "订房", "房费", "入住", "房晚", "大床房", "双床房", "标间", "钟点房",
            "flight", "airline", "hotel"
        )

        private val TRAVEL_MERCHANT_KEYWORDS = listOf(
            "酒店", "宾馆", "民宿", "客栈", "旅馆", "度假村", "航空", "航旅", "12306", "铁路"
        )

        private val TRAVEL_NON_BOOKING_ITEM_MODIFIERS = listOf(
            "同款", "风格", "风味", "铝合金", "水杯", "茶杯", "纸杯", "盲盒", "旅行装",
            "分装", "玩具", "模型", "摆件", "手办", "香薰", "浴巾", "毛巾", "布草",
            "收纳", "茶具", "枕头", "床单", "四件套", "拖鞋", "牙刷"
        )

        private val TRAVEL_ADDRESS_OR_MERCH_NOISE_REGEX = Regex(
            "(?:收货地址|配送地址|收件地址|寄送地址|送货地址|联系地址|送达地址|收货人|收件人|地址)[:：]?\\s*[^\\n;；。·]*" +
                "|航空(?:铝合金|铝|级|杯|水杯|箱|包|材质|材料|模型|玩具|件|配件|路|街|巷|大道|区|小区|大厦)" +
                "|机票盲盒" +
                "|(?:飞机|客机|航班|高铁|动车|火车|列车|铁路)\\s*(?:模型|玩具|积木|拼图|绘本|贴纸|摆件|手办|挂件|车模|周边|同款|拼装)" +
                "|(?:高铁|火车)站(?:旁|边|附近|对面|门口|路口|出口|入口)" +
                "|(?:酒店|宾馆|民宿|客栈|旅馆)(?:同款|风|风格|专用|用品|布草|香薰|拖鞋|洗漱|毛巾|浴巾|枕头|床单|四件套|一次性|模型|玩具|旁|边|附近|对面|门口|楼下|大堂)" +
                "|(?:便携|分装|迷你|小样|出差)?旅行(?:装|套装|分装|瓶|包|袋|盒|杯|壶|茶具|枕|收纳|箱|配件|用品)",
            RegexOption.IGNORE_CASE
        )

        private val SMS_SIGNATURE_REGEX = Regex("[【\\[]\\s*([^】\\]\\n]{2,16}?)\\s*[】\\]]")

        private val PURE_SHORTCODE_REGEX = Regex("^\\+?\\d{3,15}$")

        private val MEANINGLESS_SMS_SIGNATURES = setOf(
            "提醒", "通知", "短信", "信息", "温馨提示", "重要提醒", "重要提示",
            "安全提醒", "安全提示", "系统通知", "银行通知", "服务通知", "系统提示",
            "温馨提醒", "风险提示", "交易提醒", "动账提醒", "消费提醒"
        )

        private const val CARD_LAST4_PREFIX_PATTERN =
            "(?:尾号|末四位|卡号[*xX]*|卡[（(]|ending\\s+in|card\\s*[*xX]*|\\([*]{2,}|(?:信用|储蓄|借记|贷记|银行)卡(?:尾号)?|(?:账户|账号)(?:尾号)?)"

        private val PREFIX_CURRENCY_PATTERN: String = CurrencyCatalog.PREFIX_CURRENCY_REGEX_PATTERN

        private val SUFFIX_CURRENCY_PATTERN: String = CurrencyCatalog.SUFFIX_CURRENCY_REGEX_PATTERN

        private val MERCHANT_TRAILING_NOISE_REGEX = Regex(
            "\\s*(?:卡内余额|卡余额|卡上余额|剩余金额|剩余余额|当前余额|可用余额|账户余额|本次扣费|本次消费|本次扣款|出站扣费|乘车扣费|刷卡消费|刷卡扣费|刷卡成功|消费|付款|支付|扣款|扣费|实扣|车费|金额|人民币|USD|EUR|GBP|CNY|折合|(?:$PREFIX_CURRENCY_PATTERN)\\s*[0-9]).*$"
        )

        private val CARD_LAST4_LOOKAHEAD_PATTERN: String =
            "(?!\\d|\\.|\\s*(?:元|块|(?:人民币|$SUFFIX_CURRENCY_PATTERN)(?!\\s*(?:消费|支出|扣款|入账|[0-9]))))"

        private const val AMOUNT_NUMBER_PATTERN =
            "([0-9]+(?:,[0-9]{3})*(?:\\.[0-9]{1,2})?)(?![0-9.])(?!\\s*(?:年|月|日|号|时|分|秒|路|线|号线|次|站|-|/|:\\d))"

        private val ORIGINAL_ORDER = Regex("原(?:订单|交易|支付|消费|付款|价|单)|订单金额|实付金额|【[^】]+银行】")
        private val SETTLED_REFUND_AMOUNT = Regex(
            "(?:退款(?:已)?(?:成功|到账|入账)|已退款|已退回|消费退款)\\s*(?:金额)?\\s*[:：]?\\s*[+＋]?" +
                "($PREFIX_CURRENCY_PATTERN)?\\s*$AMOUNT_NUMBER_PATTERN\\s*($SUFFIX_CURRENCY_PATTERN)?",
            RegexOption.IGNORE_CASE
        )

        private val CARD_LAST4_REGEX = Regex(
            "$CARD_LAST4_PREFIX_PATTERN\\s*(\\d{4})$CARD_LAST4_LOOKAHEAD_PATTERN",
            RegexOption.IGNORE_CASE
        )

        internal val BALANCE_CLAUSE_REGEX = Regex(
            "(?:当前余额|可用余额|账户余额|卡内余额|卡余额|卡上余额|剩余金额|剩余余额|余额|可用额度|剩余额度)(?:为|：|:|\\s)*(?:$PREFIX_CURRENCY_PATTERN)?\\s*[0-9]+(?:,[0-9]{3})*(?:\\.[0-9]{1,2})?\\s*(?:$SUFFIX_CURRENCY_PATTERN)?",
            RegexOption.IGNORE_CASE
        )

        private val KNOWN_CURRENCY_CODES: Set<String> = CurrencyCatalog.KNOWN_CODES

        private val BANK_ACCOUNT_CUES = listOf(
            "银行", "尾号", "储蓄卡", "信用卡", "借记卡", "贷记卡", "银行卡", "一卡通", "账户", "账号", "农信", "农商"
        )

        private val CREDIT_CARD_CUES = listOf(
            "信用卡", "贷记卡", "信用账户", "visa", "mastercard", "master", "运通", "amex", "jcb"
        )

        private val DEBIT_CARD_CUES = listOf(
            "储蓄卡", "借记卡", "工资卡", "一卡通", "活期"
        )

        private val WALLET_ACCOUNT_CUES = listOf(
            "微信零钱", "零钱通", "支付宝余额", "余额宝", "支付宝", "微信支付", "花呗", "财付通"
        )

        private val CONSUMER_CREDIT_ACCOUNT_KEYWORDS = listOf(
            "白条", "花呗", "月付", "分付", "借呗", "微粒贷", "先用后付", "放心借", "任性付", "拿去花", "信用购"
        )

        private val GENERIC_CARD_ALIAS_KEYWORDS = setOf(
            "储蓄卡", "借记卡", "信用卡", "贷记卡", "银行卡",
            "visa", "mastercard", "master", "银联", "unionpay", "amex", "jcb"
        )

        private val GENERIC_ACCOUNT_NAME_EXCLUSIONS = setOf(
            "储蓄卡", "借记卡", "信用卡", "贷记卡", "银行卡", "全币种信用卡", "银行储蓄卡",
            "钱包", "现金", "账户", "账号", "默认账户", "银行", "微信", "微信支付", "支付宝", "云闪付", "银联"
        )

        private val ACCOUNT_NAME_LAST4_REGEX = Regex("(?<!\\d)(\\d{4})(?!\\d|\\s*年)")

        private val GENERIC_BANK_NAME_REGEX = Regex("([\\u4e00-\\u9fa5]{2,5}银行)")

        private val GENERIC_BANK_NON_ISSUER_WORDS = setOf(
            "手机银行", "网上银行", "电子银行", "网络银行", "人民银行", "中央银行",
            "商业银行", "农村银行", "村镇银行", "地方银行", "外资银行", "私人银行",
            "企业银行", "个人银行", "掌上银行", "发卡银行", "收款银行", "开户银行"
        )

        private val GENERIC_CITY_BANK_STEMS = setOf(
            "中国", "北京", "上海", "天津", "重庆", "广州", "深圳", "杭州", "南京", "宁波", "苏州",
            "成都", "武汉", "长沙", "青岛", "江苏", "浙江", "广东", "四川", "中原", "齐鲁", "徽商", "交通"
        )

        internal data class BankIdentity(
            val canonical: String,
            val textTokens: List<String>,
            val accountTokens: List<String>,
            val asciiWordTokens: List<String> = emptyList()
        )

        private val KNOWN_BANK_IDENTITIES = listOf(
            BankIdentity("浦发银行", listOf("浦发银行", "上海浦东发展银行", "浦发信用卡", "浦发"), listOf("浦发银行", "浦发"), listOf("spdb")),
            BankIdentity("招商银行", listOf("招商银行", "招行信用卡", "招行"), listOf("招商银行", "招商", "招行"), listOf("cmb")),
            BankIdentity("工商银行", listOf("工商银行", "中国工商银行", "工行信用卡", "工行"), listOf("工商银行", "工商", "工行"), listOf("icbc")),
            BankIdentity("建设银行", listOf("建设银行", "中国建设银行", "建行信用卡", "建行"), listOf("建设银行", "建行", "建设信用", "建设储蓄", "建设卡"), listOf("ccb")),
            BankIdentity("农业银行", listOf("农业银行", "中国农业银行", "农行信用卡", "农行"), listOf("农业银行", "农行", "农业信用", "农业储蓄", "农业卡"), listOf("abc")),
            BankIdentity("中国银行", listOf("中国银行", "中行信用卡", "中行"), listOf("中国银行", "中行"), listOf("boc")),
            BankIdentity("交通银行", listOf("交通银行", "交行信用卡", "交行"), listOf("交通银行", "交行"), listOf("bocom")),
            BankIdentity("邮储银行", listOf("邮储银行", "中国邮政储蓄银行", "邮政储蓄", "邮储"), listOf("邮储银行", "邮储", "邮政"), listOf("psbc")),
            BankIdentity("中信银行", listOf("中信银行", "中信信用卡", "中信"), listOf("中信银行", "中信"), listOf("citic")),
            BankIdentity("光大银行", listOf("光大银行", "中国光大银行", "光大信用卡", "光大"), listOf("光大银行", "光大"), listOf("ceb")),
            BankIdentity("华夏银行", listOf("华夏银行", "华夏信用卡", "华夏"), listOf("华夏银行", "华夏"), listOf("hxb")),
            BankIdentity("民生银行", listOf("民生银行", "中国民生银行", "民生信用卡", "民生"), listOf("民生银行", "民生"), listOf("cmbc")),
            BankIdentity("广发银行", listOf("广发银行", "广发信用卡", "广发"), listOf("广发银行", "广发"), listOf("cgb")),
            BankIdentity("平安银行", listOf("平安银行", "平安信用卡", "平安借记卡", "平安储蓄卡"), listOf("平安银行", "平安信用", "平安储蓄", "平安借记", "平安卡"), listOf("pab")),
            BankIdentity("兴业银行", listOf("兴业银行", "兴业信用卡", "兴业"), listOf("兴业银行", "兴业"), listOf("cib")),
            BankIdentity("浙商银行", listOf("浙商银行", "浙商"), listOf("浙商银行", "浙商")),
            BankIdentity("渤海银行", listOf("渤海银行", "渤海"), listOf("渤海银行", "渤海")),
            BankIdentity("恒丰银行", listOf("恒丰银行", "恒丰"), listOf("恒丰银行", "恒丰")),
            BankIdentity("重庆农商行", listOf("重庆农村商业银行", "重庆农商银行", "重庆农商", "渝农商"), listOf("重庆农商", "渝农")),
            BankIdentity("微众银行", listOf("微众银行", "微众"), listOf("微众银行", "微众")),
            BankIdentity("网商银行", listOf("网商银行", "网商"), listOf("网商银行", "网商")),
            BankIdentity("汇丰银行", listOf("汇丰银行", "汇丰中国", "汇丰"), listOf("汇丰银行", "汇丰"), listOf("hsbc")),
            BankIdentity("渣打银行", listOf("渣打银行", "渣打"), listOf("渣打银行", "渣打"), listOf("scb")),
            BankIdentity("花旗银行", listOf("花旗银行", "花旗"), listOf("花旗银行", "花旗"), listOf("citi"))
        )

        private val ASCII_WORD_TOKEN_REGEX_CACHE: Map<String, Regex> = KNOWN_BANK_IDENTITIES
            .flatMap { it.asciiWordTokens }
            .distinct()
            .associateWith { token ->
                Regex("(?<![a-z0-9])${Regex.escape(token)}(?![a-z0-9])", RegexOption.IGNORE_CASE)
            }

        internal fun isGenericCardAliasKeyword(pattern: String): Boolean =
            pattern.trim().lowercase(Locale.ROOT) in GENERIC_CARD_ALIAS_KEYWORDS

        internal fun isConsumerCreditAccount(account: AccountEntity): Boolean {
            val name = account.name.trim().lowercase(Locale.ROOT)
            if (name.isEmpty()) return false
            if (name.contains("银行") || name.contains("信用卡") || name.contains("贷记卡") ||
                name.contains("储蓄卡") || name.contains("借记卡")
            ) {
                return false
            }
            return CONSUMER_CREDIT_ACCOUNT_KEYWORDS.any { name.contains(it) }
        }

        internal fun pickBankFallbackAccount(
            accounts: List<AccountEntity>,
            preferCredit: Boolean
        ): AccountEntity? {
            return if (preferCredit) {
                accounts.firstOrNull { it.groupType == AccountGroup.CREDIT && !isConsumerCreditAccount(it) }
                    ?: accounts.firstOrNull { it.groupType == AccountGroup.DEBIT }
                    ?: accounts.firstOrNull { it.groupType == AccountGroup.CREDIT }
            } else {
                accounts.firstOrNull { it.groupType == AccountGroup.DEBIT }
                    ?: accounts.firstOrNull { it.groupType == AccountGroup.CREDIT && !isConsumerCreditAccount(it) }
                    ?: accounts.firstOrNull { it.groupType == AccountGroup.CREDIT }
            }
        }

        internal fun detectBankIdentities(title: String, fullText: String): List<BankIdentity> {
            val haystack = listOf(title, fullText).filter { it.isNotBlank() }.joinToString(" ")
            if (haystack.isBlank()) return emptyList()
            val found = LinkedHashMap<String, BankIdentity>()
            for (bank in KNOWN_BANK_IDENTITIES) {
                val matched = bank.textTokens.any { haystack.contains(it, ignoreCase = true) } ||
                    bank.asciiWordTokens.any { ASCII_WORD_TOKEN_REGEX_CACHE[it]?.containsMatchIn(haystack) == true }
                if (matched) {
                    found[bank.canonical] = bank
                }
            }
            for (match in GENERIC_BANK_NAME_REGEX.findAll(haystack)) {
                val fullBankName = match.groupValues[1]
                if (fullBankName in GENERIC_BANK_NON_ISSUER_WORDS || fullBankName in found) continue
                val stem = fullBankName.removeSuffix("银行")
                val accountTokens = buildList {
                    add(fullBankName)
                    if (stem.length >= 2 && stem !in GENERIC_CITY_BANK_STEMS) {
                        add(stem)
                    } else if (stem.length >= 2) {
                        add("${stem}信用")
                        add("${stem}储蓄")
                        add("${stem}借记")
                        add("${stem}卡")
                    }
                }
                found[fullBankName] = BankIdentity(
                    canonical = fullBankName,
                    textTokens = listOf(fullBankName),
                    accountTokens = accountTokens
                )
            }
            return found.values.toList()
        }

        internal fun accountMatchesAnyBank(
            account: AccountEntity,
            banks: List<BankIdentity>
        ): Boolean {
            val target = listOf(account.name, account.note)
                .filter { it.isNotBlank() }
                .joinToString(" ")
            if (target.isBlank()) return false
            return banks.any { bank ->
                bank.accountTokens.any { target.contains(it, ignoreCase = true) } ||
                    bank.asciiWordTokens.any { ASCII_WORD_TOKEN_REGEX_CACHE[it]?.containsMatchIn(target) == true }
            }
        }

        private val SETTLED_CNY_AMOUNT_REGEX = Regex(
            "(?:(?:折合|约合|折算|折|实扣|实际扣款|入账|结算)(?:金额)?(?:为|：|:|\\s)*(?:人民币|RMB|CNY|[¥￥])\\s*([0-9]+(?:,[0-9]{3})*(?:\\.[0-9]{1,2})?)\\s*元?|" +
                "(?:折合|约合|折算|折|实扣|实际扣款|入账|结算)(?:金额)?(?:为|：|:|\\s)*([0-9]+(?:,[0-9]{3})*(?:\\.[0-9]{1,2})?)\\s*(?:元|人民币|RMB|CNY))",
            RegexOption.IGNORE_CASE
        )

        private val NOTE_URL_REGEX = Regex(
            "(?:https?://\\S+|www\\.\\S+|\\b(?:pf1|t|dwz|url|u|mrw)\\.cn/\\S+)",
            RegexOption.IGNORE_CASE
        )

        private val NOTE_UNSUBSCRIBE_AND_DISCLAIMER_REGEX = Regex(
            "(?:[，,。.;；\\s]*(?:回[复]?\\s*(?:td|t|n|r)\\s*退订|退订\\s*回[复]?\\s*(?:td|t|n|r)|拒收请回[^，,。;；\\n]*|记账金额以账单显示为准|以账单显示为准|点击查看详情[>》]*|查看详情[>》]*|详情请(?:查|见|登录|点击)[^，,。;；\\n]*|详情[:：]?|谨防诈骗[^。\\n]*|详询\\d{4,12}[^。\\n]*|如有疑问[^。\\n]*))",
            RegexOption.IGNORE_CASE
        )

        private val NOTE_GENERIC_PAYMENT_SENTENCE_REGEX = Regex(
            "(?:你|您)(?:有|收到)一笔\\s*[¥￥$€£]?[0-9]+(?:,[0-9]{3})*(?:\\.[0-9]{1,2})?\\s*元的(?:支出|扣款|消费|付款|退款|入账)[，,。！!\\s]*",
            RegexOption.IGNORE_CASE
        )

        private val NOTE_JS_CHANNEL_SHELL_REGEX = Regex(
            "^(?:微信支付|微信红包|支付宝|支付宝小荷包|支付宝零花钱|云闪付|拼多多|京东|京东商城|美团|美团月付|滴滴出行|网商银行|[\\u4e00-\\u9fa5]{2,8}银行)\\s*\\[[^\\]]+\\]$"
        )

        private val NOTE_GENERIC_SINGLE_PHRASES = setOf(
            "拼多多支付", "微信支付", "支付宝支付", "支付宝", "云闪付", "京东支付",
            "美团订单支付", "美团月付消费", "银行卡支付", "信用卡支付", "快捷支付", "在线支付"
        )

        private val NOTE_BANK_SIGNATURE_REGEX = Regex("[【\\[]\\s*[^】\\]\\n]{2,16}?(?:银行|信用卡|农信社?|邮储|农商行?)\\s*[】\\]]")

        private val NOTE_MULTI_PUNCT_REGEX = Regex("([，,。;；·|])\\s*[，,。;；·|]+")

        private val NOTE_CARD_LAST4_DIGITS_REGEX = Regex("\\d{4}")

        /**
         * 单通道（短信 / 通知 / JS 规则 / 外部协议）备注统一清洗：
         * 剥离网址、余额、退订语、免责声明与泛化模板噪音（如“你有一笔xx元的扣款”、“拼多多支付”），保留干净可读的商品/消费摘要。
         */
        internal fun cleanSingleChannelNote(
            rawNote: String,
            merchant: String = "",
            accountHint: String = "",
            maxLength: Int = 80
        ): String {
            var s = rawNote.trim()
            if (s.isEmpty()) return ""

            // 1. 剥离 URL、余额子句、免责/退订语及泛化“你有一笔xx元的扣款”模板前缀
            s = NOTE_URL_REGEX.replace(s, " ")
            s = BALANCE_CLAUSE_REGEX.replace(s, " ")
            s = NOTE_UNSUBSCRIBE_AND_DISCLAIMER_REGEX.replace(s, " ")
            s = NOTE_GENERIC_PAYMENT_SENTENCE_REGEX.replace(s, " ")
            s = NOTE_BANK_SIGNATURE_REGEX.replace(s, " ")

            // 2. 折叠空白与重复标点
            s = s.replace(Regex("[\\r\\n]+"), " ")
                .replace(Regex("\\s+"), " ")
                .replace(NOTE_MULTI_PUNCT_REGEX, "$1")
                .trim(' ', ',', '，', '。', '.', ';', '；', ':', '：', '·', '|', '-', '—')

            // 3. 过滤纯通道壳 / 泛化无信息短语
            val lower = s.lowercase(Locale.ROOT)
            val isGenericShell = s.isEmpty() ||
                NOTE_JS_CHANNEL_SHELL_REGEX.matches(s) ||
                lower in NOTE_GENERIC_SINGLE_PHRASES ||
                (merchant.isNotBlank() && s.equals(merchant.trim(), ignoreCase = true))

            if (isGenericShell) {
                val tail = NOTE_CARD_LAST4_DIGITS_REGEX.find(accountHint)?.value.orEmpty()
                return if (tail.isNotBlank() && !merchant.contains(tail)) "尾号$tail" else ""
            }

            return if (s.length <= maxLength) s else s.take((maxLength - 3).coerceAtLeast(1)) + "..."
        }

        private val VERB_AMOUNT_REGEX = Regex(
            "(?:出站扣费|乘车扣费|刷卡消费|刷卡扣费|本次消费|本次扣费|本次扣款|刷卡|扣费|实扣|车费|消费|支出|扣款|付款|支付|转出|代扣|收入|入账|转入|到账|收款|退款|退回|报销|spent|paid|charged|payment\\s+of|received|credited|debited)(?:成功|完成)?\\s*" +
                "(?:为|：|:)?\\s*(?:金额(?:为|：|:)?)?\\s*" +
                "($PREFIX_CURRENCY_PATTERN)?\\s*" +
                "$AMOUNT_NUMBER_PATTERN\\s*" +
                "($SUFFIX_CURRENCY_PATTERN)?",
            RegexOption.IGNORE_CASE
        )

        private val CURRENCY_AMOUNT_REGEX = Regex(
            "($PREFIX_CURRENCY_PATTERN)?\\s*" +
                "$AMOUNT_NUMBER_PATTERN\\s*" +
                "($SUFFIX_CURRENCY_PATTERN)?",
            RegexOption.IGNORE_CASE
        )

        private val DECIMAL_AMOUNT_REGEX = Regex("\\b[0-9]+(?:,[0-9]{3})*\\.[0-9]{1,2}\\b")

        private val MERCHANT_EXTRACT_REGEXES = listOf(
            Regex("(?:向|给)\\s*([^\\s,，。;；()（）]{1,32}?)\\s*(?:付款|支付|转账)"),
            Regex("(?:商户|交易对方|收款方|商家|对方户名)[:：]\\s*([^\\n,，。;；]{1,36})"),
            Regex("(?:在)\\s*([^\\s,，。;；]{1,32}?)\\s*(?:消费|刷卡|购买|下单)"),
            Regex("(?:at|to|from)\\s+([A-Za-z0-9 &._/'-]{2,40}?)(?:\\s+on\\b|\\s+using\\b|\\s+with\\b|[.,;\\n]|$)", RegexOption.IGNORE_CASE)
        )

        private val GENERIC_PLATFORM_SHELL_MERCHANTS = setOf(
            "淘宝", "淘宝网", "淘宝闪购", "天猫", "天猫超市", "京东", "京东商城", "京东自营",
            "京东到家", "京东小时达", "京东超市", "拼多多", "多多买菜",
            "美团", "美团外卖", "美团买菜", "美团优选", "大众点评", "饿了么",
            "抖音", "抖音商城", "抖音支付", "小红书", "amazon", "亚马逊", "唯品会", "得物",
            "微信", "微信支付", "微信收款助手", "支付宝", "财付通", "银联", "云闪付", "网银在线",
            "盒马", "盒马鲜生", "叮咚买菜", "山姆", "山姆会员商店", "costco", "朴朴", "小象超市",
            "超市", "便利店", "百货"
        )

        private val GENERIC_MERCHANT_PREFIXES = listOf(
            "平台商户", "个体户", "商户_"
        )

        private val GENERIC_MERCHANT_SUFFIXES = listOf(
            "平台商户", "技术有限公司", "信息技术有限公司", "网络有限公司",
            "科技有限公司", "科技有限责任公司", "电子商务有限公司", "超市", "便利店"
        )

        private val GENERIC_PLATFORM_SHELL_SUBSTRINGS = listOf(
            "平台商户", "信息技术", "技术有限公司", "淘宝闪购", "京东自营",
            "携程", "飞猪", "去哪儿", "同程旅行", "马蜂窝"
        )

        private val PLATFORM_STORE_SUFFIX_REGEX = Regex(
            "(?:淘宝|天猫|京东|拼多多|抖音|小红书).*(?:旗舰店|专卖店|专营店|官方店|自营|店铺|小店)$"
        )

        private val TAKEOUT_CANDIDATE_CATEGORIES = listOf("外卖", "餐饮美食", "餐饮")

        private val DINING_CATEGORY_NAMES = setOf(
            "早餐", "三餐外食", "咖啡茶饮", "零食甜品", "聚餐宴请", "餐饮美食", "餐饮"
        )

        private val TAKEOUT_OVERRIDE_KEYWORDS = listOf(
            "美团外卖", "饿了么", "外卖", "宅急送", "uber eats", "doordash"
        )

        private val EXPENSE_CATEGORY_KEYWORDS: List<Pair<List<String>, List<String>>> = listOf(
            // 1. 具体商品/垂直领域优先于泛电商平台（如 淘宝买猫粮 -> 宠物口粮，Amazon 买书 -> 书籍资料/日用购物）
            listOf(
                "猫粮", "狗粮", "猫条", "猫罐头", "冻干", "宠物食品", "宠物口粮", "宠物零食", "幼猫粮", "成猫粮"
            ) to listOf("宠物口粮", "宠物生活", "日用购物"),
            listOf(
                "宠物医院", "宠物医疗", "宠物疫苗", "驱虫", "绝育", "宠物看病", "宠物体检"
            ) to listOf("宠物医疗", "宠物生活", "医疗健康"),
            listOf(
                "猫砂", "猫窝", "猫抓板", "牵引绳", "狗窝", "宠物用品", "宠物洗护", "宠物美容", "宠物"
            ) to listOf("宠物用品", "宠物生活", "日用购物"),

            listOf(
                "买书", "买本书", "一本书", "书籍", "图书", "书店", "新华书店", "当当",
                "教材", "教辅", "课本", "绘本", "电子书", "kindle", "books", "bookstore",
                "读物", "杂志", "期刊", "参考书", "工具书", "编程书", "专业书", "二手书"
            ) to listOf("书籍资料", "学习成长", "日用购物"),
            listOf(
                "课程", "网课", "培训", "得到", "极客时间", "慕课", "coursera", "udemy", "学费", "辅导班", "驾校"
            ) to listOf("课程培训", "学习成长", "日用购物"),
            listOf(
                "考试", "报名费", "考证", "四六级", "雅思", "托福", "考研", "软考", "公考"
            ) to listOf("考试考证", "学习成长", "其他支出"),
            // 先匹配用途，避免“手机壳”“手机充值”“笔记本电脑”命中更短的词。
            listOf(
                "话费", "手机充值", "流量包", "中国移动", "中国联通", "中国电信", "宽带", "网费"
            ) to listOf("话费宽带", "居家缴费", "数字服务"),
            listOf(
                "耳机", "airpods", "充电器", "充电宝", "数据线", "键盘", "鼠标",
                "手机壳", "手机支架", "保护壳", "钢化膜", "路由器", "u盘", "移动硬盘"
            ) to listOf("数码配件", "数码家电", "日用购物"),
            listOf(
                "iphone", "ipad", "macbook", "手机", "电脑", "笔记本电脑", "平板",
                "小米手机", "红米", "redmi", "华为手机", "thinkpad", "显卡", "内存条", "固态硬盘", "ssd", "显示器"
            ) to listOf("手机电脑", "数码家电", "日用购物"),
            listOf("数码") to listOf("数码配件", "数码家电", "日用购物"),
            listOf(
                "文具", "笔记本", "中性笔", "钢笔", "晨光", "得力", "a4纸", "打印", "复印", "办公用品"
            ) to listOf("文具办公", "学习办公", "日用购物"),
            listOf(
                "水费", "电费", "燃气费", "燃气", "天然气", "煤气", "水电费", "国网", "国家电网", "南方电网", "自来水"
            ) to listOf("水电燃气", "居家缴费", "其他支出"),
            listOf(
                "空调", "冰箱", "洗衣机", "电视", "微波炉", "电饭煲", "吹风机",
                "扫地机器人", "吸尘器", "空气净化器", "加湿器", "家电", "美的电器", "海尔", "格力", "戴森"
            ) to listOf("家用电器", "数码家电", "日用购物"),

            listOf(
                "优衣库", "uniqlo", "zara", "nike", "耐克", "adidas", "阿迪达斯", "李宁", "安踏", "lululemon",
                "羽绒服", "外套", "卫衣", "毛衣", "衬衫", "t恤", "裤子", "牛仔裤", "裙子", "连衣裙",
                "运动鞋", "跑鞋", "皮鞋", "拖鞋", "袜子", "内衣", "帽子", "双肩包", "手提包",
                "衣服", "服饰", "鞋包", "男装", "女装"
            ) to listOf("服饰鞋包", "服饰美容", "日用购物"),
            listOf(
                "口红", "粉底", "面霜", "精华", "防晒", "卸妆", "洗面奶", "洁面", "面膜",
                "水乳", "眼霜", "香水", "护肤", "美妆", "化妆品", "丝芙兰", "sephora", "兰蔻", "雅诗兰黛", "欧莱雅"
            ) to listOf("美妆护肤", "服饰美容", "日用购物"),
            listOf(
                "理发", "剪发", "烫发", "染发", "美发", "理发店", "美甲", "美睫", "美容院", "spa"
            ) to listOf("理发美甲", "服饰美容", "日用购物"),
            listOf(
                "项链", "耳环", "戒指", "手链", "手表", "墨镜", "太阳镜", "眼镜", "配饰", "首饰", "珠宝", "周大福", "老凤祥"
            ) to listOf("配饰首饰", "服饰美容", "日用购物"),

            listOf(
                "奶粉", "辅食", "纸尿裤", "尿不湿", "奶瓶", "婴儿", "宝宝", "母婴"
            ) to listOf("奶粉辅食", "亲子育儿", "日用购物"),
            listOf(
                "童装", "童鞋", "玩具", "乐高", "lego", "泡泡玛特", "popmart", "积木"
            ) to listOf("童装玩具", "亲子育儿", "日用购物"),
            listOf(
                "早教", "托育", "幼儿园", "少儿", "亲子"
            ) to listOf("早教培训", "亲子育儿", "学习成长"),

            listOf(
                "美团买药", "叮当快药", "药店", "药房", "大药房", "买药", "药物", "药品",
                "保健品", "维生素", "益生菌", "感冒", "消炎药", "创可贴", "口罩"
            ) to listOf("买药保健", "医疗健康", "日用购物"),
            listOf(
                "体检", "牙科", "口腔", "洗牙", "拔牙", "补牙", "眼科", "配镜"
            ) to listOf("体检牙科", "医疗健康", "其他支出"),
            listOf(
                "医保", "医疗险", "医疗保险", "百万医疗", "惠民保"
            ) to listOf("医疗保险", "医疗健康", "金融保险"),
            listOf(
                "医院", "门诊", "挂号", "诊所", "急诊", "住院", "就医", "医疗"
            ) to listOf("门诊住院", "医疗健康", "其他支出"),

            listOf(
                "房租", "月租", "租房", "房贷", "按揭", "住房贷款"
            ) to listOf("房租房贷", "居家物业", "其他支出"),
            listOf(
                "物业费", "物业", "维修费", "修水管", "开锁", "五金", "家装", "装修"
            ) to listOf("物业维修", "居家物业", "日用购物"),
            listOf(
                "家政", "保洁", "天鹅到家"
            ) to listOf("家政服务", "居家物业", "日用购物"),

            listOf(
                "手续费", "汇损", "货币转换费", "转账费"
            ) to listOf("汇损手续费", "金融保险", "其他支出"),
            listOf(
                "商业保险", "车险", "意外险", "重疾险", "寿险", "平安保险", "中国人寿", "保险"
            ) to listOf("商业保险", "金融保险", "其他支出"),
            listOf(
                "滞纳金", "违约金", "罚息", "分期利息", "利息"
            ) to listOf("利息罚息", "金融保险", "其他支出"),

            listOf(
                "微信红包", "支付宝红包", "qq红包", "口令红包", "发口令红包", "发红包", "份子钱", "随礼", "礼金", "红包礼金"
            ) to listOf("红包礼金", "人情社交", "其他支出"),
            listOf(
                "送礼", "礼品", "礼物", "花束", "鲜花"
            ) to listOf("赠送礼物", "社交人情", "其他支出"),
            listOf(
                "孝敬", "给妈妈", "给爸爸"
            ) to listOf("孝敬长辈", "人情社交", "其他支出"),
            listOf(
                "约会", "纪念日", "情人节"
            ) to listOf("恋爱约会", "人情社交", "其他支出"),

            listOf(
                "机票", "航空", "国航", "东航", "南航", "海航", "春秋航空", "吉祥航空",
                "登机牌", "船票", "flight", "airline"
            ) to listOf("机票船票", "交通出行", "旅行住宿"),
            listOf(
                "酒店", "宾馆", "民宿", "客栈", "全季", "亚朵", "汉庭", "如家",
                "万豪", "希尔顿", "洲际", "airbnb", "booking", "agoda", "hotel"
            ) to listOf("酒店民宿", "差旅住宿", "其他支出"),
            listOf(
                "景区", "门票", "迪士尼", "环球影城", "乐园", "博物馆"
            ) to listOf("旅游门票", "差旅住宿", "休闲娱乐"),
            listOf("纪念品", "旅行特产", "伴手礼") to listOf("纪念品", "旅行住宿"),

            listOf(
                "openai", "chatgpt", "anthropic", "claude", "gemini", "copilot", "cursor", "midjourney", "云服务",
                "hetzner", "aws", "cloudflare", "vultr", "digitalocean", "linode", "vercel",
                "阿里云", "腾讯云", "百度网盘", "夸克网盘", "icloud", "onedrive"
            ) to listOf("AI与云服务", "数字订阅", "订阅"),
            listOf(
                "spotify", "netflix", "youtube", "disney+", "bilibili", "b站", "大会员", "影音会员", "影音音乐",
                "爱奇艺", "腾讯视频", "优酷", "芒果tv", "网易云", "qq音乐", "酷狗", "apple music"
            ) to listOf("影音音乐", "数字订阅", "休闲娱乐"),
            listOf(
                "steam", "playstation", "psn", "xbox", "nintendo", "switch", "原神", "王者荣耀",
                "和平精英", "米哈游", "点卡", "游戏充值"
            ) to listOf("游戏充值", "数字订阅", "休闲娱乐"),
            listOf(
                "apple", "app store", "google play", "github", "adobe", "microsoft",
                "office", "wps", "notion", "1password", "软件会员", "订阅", "subscription"
            ) to listOf("软件会员", "数字订阅", "订阅"),

            listOf(
                "电影", "影城", "影院", "猫眼", "淘票票", "万达影城", "imax", "演唱会", "音乐会", "话剧", "livehouse", "大麦"
            ) to listOf("电影演出", "休闲娱乐", "娱乐"),
            listOf(
                "健身", "瑜伽", "普拉提", "游泳", "羽毛球", "网球", "篮球", "台球", "攀岩", "keep", "乐刻"
            ) to listOf("运动健身", "休闲娱乐", "娱乐"),
            listOf(
                "露营", "徒步", "滑雪", "温泉", "钓鱼"
            ) to listOf("户外露营", "休闲娱乐", "娱乐"),
            listOf(
                "剧本杀", "密室", "ktv", "电玩", "网吧", "桌游", "轰趴", "足浴", "按摩", "洗浴"
            ) to listOf("聚会玩乐", "休闲娱乐", "娱乐"),

            // 交通出行二级
            listOf("uber eats") to TAKEOUT_CANDIDATE_CATEGORIES,
            listOf(
                "重庆畅通卡", "畅通卡", "羊城通", "岭南通", "深圳通", "上海交通卡", "京津冀",
                "长安通", "天府通", "金陵通", "一卡通", "交通卡", "公交卡", "地铁卡",
                "地铁", "公交", "乘车码", "轨道交通", "轻轨", "metro", "transit", "subway", "bus"
            ) to listOf("地铁公交", "交通出行", "交通"),
            listOf(
                "滴滴", "didi", "高德打车", "曹操出行", "t3出行", "享道", "花小猪",
                "打车", "出租车", "网约车", "uber", "grab", "lyft", "taxi"
            ) to listOf("网约打车", "交通出行", "交通"),
            listOf(
                "哈啰", "青桔", "美团单车", "摩拜", "单车", "骑车", "共享单车"
            ) to listOf("共享单车", "交通出行", "交通"),
            listOf(
                "12306", "铁路", "高铁", "动车", "火车", "train"
            ) to listOf("高铁火车", "交通出行", "交通"),
            listOf(
                "加油", "中石化", "中石油", "壳牌", "汽油", "柴油", "充电桩", "特来电", "星星充电"
            ) to listOf("加油充电", "交通出行", "交通"),
            listOf(
                "停车", "停车场", "高速", "过路费", "etc", "parking"
            ) to listOf("停车过路", "交通出行", "交通"),
            listOf(
                "洗车", "保养", "汽修", "4s店", "换胎", "途虎", "养车", "车辆养护"
            ) to listOf("养车维修", "交通出行", "交通"),
            listOf("车费") to listOf("交通出行", "交通"),
            listOf("携程", "去哪儿", "飞猪", "同程旅行", "马蜂窝") to listOf("旅行住宿"),

            // 餐饮美食二级（外卖优先于普通餐饮）
            listOf(
                "美团外卖", "饿了么", "外卖", "点餐", "doordash"
            ) to listOf("外卖", "餐饮美食", "餐饮"),
            listOf(
                "星巴克", "starbucks", "瑞幸", "luckin", "库迪", "cotti", "manner", "m stand",
                "喜茶", "奈雪", "霸王茶姬", "蜜雪冰城", "茶百道", "古茗", "沪上阿姨", "一点点",
                "书亦烧仙草", "coco", "costa", "peet", "咖啡", "奶茶", "果茶", "柠檬茶", "cafe"
            ) to listOf("咖啡茶饮", "餐饮美食", "餐饮"),
            listOf(
                "零食", "薯片", "辣条", "坚果", "饼干", "巧克力", "糖果", "蛋糕",
                "面包", "烘焙", "糕点", "甜品", "冰淇淋", "好利来", "鲍师傅",
                "三只松鼠", "良品铺子", "来伊份", "绝味", "周黑鸭"
            ) to listOf("零食甜品", "餐饮美食", "餐饮"),
            listOf(
                "水果", "车厘子", "草莓", "西瓜", "芒果", "榴莲", "海鲜", "生鲜"
            ) to listOf("水果生鲜", "餐饮美食", "餐饮"),
            listOf(
                "火锅", "海底捞", "巴奴", "烧烤", "烤肉", "烤鱼", "小龙虾", "酒吧", "清吧", "精酿", "聚餐", "请客", "宴请", "西贝"
            ) to listOf("聚餐宴请", "餐饮美食", "餐饮"),
            listOf(
                "香烟", "卷烟", "茅台", "五粮液", "白酒", "红酒", "啤酒", "茶叶", "普洱", "龙井"
            ) to listOf("烟酒茶", "餐饮美食", "餐饮"),
            listOf(
                "胡辣汤", "豆腐脑", "豆花", "油条", "豆浆", "早点", "早餐", "早饭", "早餐店",
                "小笼包", "小笼", "水煎包", "生煎", "锅贴", "灌汤包", "汤包", "包子", "馒头",
                "花卷", "发糕", "油茶", "煎饼", "煎饼果子", "手抓饼", "鸡蛋灌饼", "灌饼", "杂粮煎饼",
                "肉夹馍", "烧饼", "肠粉", "粥铺", "米粥", "白粥", "皮蛋瘦肉粥", "八宝粥",
                "糯米饭", "糯米鸡", "饭团", "粢饭团", "热干面", "馄饨", "云吞", "抄手",
                "巴比", "永和大王", "庆丰", "嘉和一品", "吉祥馄饨", "袁记云饺"
            ) to listOf("早餐", "三餐外食", "餐饮美食", "餐饮"),
            listOf(
                "肯德基", "kfc", "麦当劳", "mcdonald", "汉堡王", "必胜客", "萨莉亚", "塔斯汀",
                "老乡鸡", "乡村基", "大米先生", "米村拌饭", "麻辣烫", "杨国福", "张亮",
                "沙县", "兰州拉面", "黄焖鸡", "牛肉面", "烩面", "板面", "刀削面", "炸酱面",
                "螺蛳粉", "米粉", "凉皮", "牛肉汤", "羊肉汤", "粉丝汤", "鸭血粉丝", "瓦罐汤",
                "砂锅", "盖浇饭", "盖饭", "煲仔饭", "猪脚饭", "木桶饭", "烤冷面", "炸串",
                "卤味", "熟食", "冒菜", "串串", "钵钵鸡", "锅盔", "鸡排",
                "面庄", "粉馆", "汤馆", "小吃", "美食", "小馆", "小厨", "食府", "茶餐厅", "大排档",
                "真功夫", "和府捞面", "遇见小面", "华莱士", "德克士",
                "餐饮", "饭店", "餐厅", "食堂", "面馆", "拉面", "米线", "酸辣粉", "嗨客多",
                "饺子", "水饺", "小面", "牛肉粉", "羊肉粉",
                "炸鸡", "汉堡", "披萨", "快餐", "便当", "午饭", "晚饭", "夜宵",
                "午餐", "晚餐", "吃饭", "restaurant", "sainsbury"
            ) to listOf("三餐外食", "餐饮美食", "餐饮"),
            listOf(
                "买菜", "菜市场", "蔬菜", "猪肉", "牛肉", "鸡肉", "鸡蛋", "大米", "食用油", "调味品"
            ) to listOf("买菜做饭", "餐饮美食", "餐饮"),

            // 日用购物二级（家居/超市/快递优先，泛电商平台兜底）
            listOf(
                "顺丰", "中通", "圆通", "申通", "韵达", "极兔", "京东快递", "菜鸟裹裹", "寄快递", "快递费", "邮费"
            ) to listOf("快递邮寄", "日用购物", "购物"),
            listOf(
                "四件套", "床单", "被套", "被子", "枕头", "家纺", "南极人", "水星家纺", "富安娜", "洁丽雅",
                "毛巾", "浴巾", "纸巾", "抽纸", "卷纸", "卫生纸", "洗洁精", "洗衣液", "沐浴露", "洗发水",
                "牙膏", "牙刷", "垃圾袋", "收纳", "衣架", "宜家", "ikea", "家居", "日用品", "日用百货"
            ) to listOf("家居日用", "日用购物", "购物"),
            listOf("盒马", "山姆", "costco", "朴朴", "小象超市") to listOf("水果生鲜", "餐饮美食", "餐饮"),
            listOf(
                "便利店", "便利蜂", "7-11", "711", "7-eleven", "全家", "罗森", "lawson",
                "美宜佳", "屈臣氏", "名创优品", "miniso", "永辉", "大润发", "沃尔玛", "walmart",
                "家乐福", "物美", "超市"
            ) to listOf("超市便利", "日用购物", "购物"),
            listOf("美团", "大众点评") to listOf("三餐外食", "餐饮美食", "餐饮"),
            listOf(
                "淘宝", "天猫", "京东", "拼多多", "amazon", "亚马逊", "唯品会", "得物",
                "小红书", "抖音商城", "百货", "网购", "购物"
            ) to listOf("网购百货", "日用购物", "购物"),

            listOf(
                "公益", "捐款", "捐赠", "水滴筹", "腾讯公益", "蚂蚁森林"
            ) to listOf("公益捐赠", "其他支出"),
            listOf("会员") to listOf("软件会员", "数字服务"),
            listOf("服务费") to listOf("手续费", "金融保险", "其他支出")
        )

        private val REFUND_CANDIDATE_CATEGORIES = listOf("购物退款", "报销退款", "退款")
        private val INCOME_CATEGORY_KEYWORDS: List<Pair<List<String>, List<String>>> = listOf(
            listOf("购物退款", "退货", "退款", "退回", "refund") to REFUND_CANDIDATE_CATEGORIES,
            listOf("报销", "reimburse") to listOf("公司报销", "报销退款", "退款"),
            listOf("理赔", "赔付") to listOf("保险理赔", "报销退款", "退款"),
            listOf("微信红包", "支付宝红包", "口令红包", "qq红包", "收到红包") to listOf("收到红包", "人情礼金", "奖金福利"),
            listOf("公积金") to listOf("公积金提取", "政策补贴", "其他收入"),
            listOf("退税", "个税") to listOf("个税退税", "政策补贴", "其他收入"),
            listOf("政府补贴", "国补", "消费补贴", "以旧换新") to listOf("消费补贴", "政策补贴", "其他收入"),
            listOf("年终奖", "十三薪", "13薪") to listOf("年终奖", "奖金福利", "工作薪酬", "工资"),
            listOf("加班费", "加班津贴", "夜班费") to listOf("加班津贴", "工资薪金", "工资"),
            listOf("基本工资", "底薪") to listOf("基本工资", "工资薪金", "工资"),
            listOf("工作补贴", "餐补", "饭补", "交通补", "话补", "房补", "高温补贴") to listOf("工作补贴", "奖金福利", "奖金"),
            listOf("节日福利", "过节费", "福利") to listOf("节日福利", "奖金补贴", "奖金"),
            listOf("绩效", "奖金", "bonus") to listOf("绩效奖金", "奖金补贴", "奖金"),
            listOf("工资", "薪资", "发薪", "代发工资", "salary", "payroll") to listOf("工资薪金", "基本工资", "工资"),
            listOf("补贴", "津贴") to listOf("奖金补贴", "绩效奖金", "奖金"),
            listOf("利息", "结息", "interest") to listOf("银行利息", "投资理财", "理财"),
            listOf("分红", "股息", "派息", "dividend") to listOf("分红收益", "投资理财", "理财"),
            listOf("外汇", "结汇", "汇兑收益") to listOf("外汇收益", "投资理财", "理财"),
            listOf("稿费", "打赏", "赞赏", "创作收益", "创作收入", "流量主") to listOf("创作收入", "兼职副业", "兼职"),
            listOf("理财", "基金", "股票", "收益", "余额宝", "余利宝", "零钱通") to listOf("基金股票", "投资理财", "理财"),
            listOf("闲鱼", "转转", "二手", "闲置") to listOf("闲置转卖", "其他收入"),
            listOf("兼职", "副业", "劳务", "外包", "私活") to listOf("外包私活", "兼职副业", "兼职"),
            listOf("红包") to listOf("收到红包", "人情礼金", "收到礼金", "奖金福利"),
            listOf("礼金", "压岁钱", "随礼") to listOf("礼金往来", "人情礼金", "其他收入"),
            listOf("收租", "房租收入", "租金收入") to listOf("租金收入", "经营所得", "其他收入"),
            listOf("扫码收款", "收钱码", "收款码", "商户收款", "营收", "营业额") to listOf("门店营收", "经营所得", "其他收入")
        )
    }
}
