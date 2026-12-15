import Foundation
#if canImport(ImageIO)
import ImageIO
#endif
#if canImport(UIKit)
import UIKit
#endif
#if canImport(Vision)
import Vision
#endif

// MARK: - Local Offline Natural Language Bill Parser

/// 纯本地离线自然语言多笔智能记账解析器（无需任何 API Key 即可使用，对齐 Android `SmartInputParser.kt`）。
public enum SmartTextBillParser {

    /// 判断输入文本是否为非动账噪声（验证码、营销退订、登录提醒、快递物流、未扣款账单提醒等）。
    public static func isNoise(_ text: String) -> Bool {
        let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return true }
        let lower = trimmed.lowercased()

        if firstMatch(expectedSettlementRegex, in: lower) != nil { return true }
        if firstMatch(incompletePaymentRegex, in: lower) != nil && firstMatch(settledRefundRegex, in: lower) == nil {
            return true
        }
        if strongNoiseKeywords.contains(where: { lower.contains($0) }) ||
            firstMatch(otpWordRegex, in: lower) != nil {
            return true
        }
        if promoNoiseKeywords.contains(where: { lower.contains($0) }) {
            return true
        }
        if systemNoiseKeywords.contains(where: { lower.contains($0) }) {
            return true
        }

        let hasPaymentConfirm = paymentConfirmKeywords.contains(where: { lower.contains($0) })
        if loginNoiseKeywords.contains(where: { lower.contains($0) }) && !hasPaymentConfirm {
            return true
        }
        if deliveryNoiseKeywords.contains(where: { lower.contains($0) }) && !hasPaymentConfirm {
            return true
        }
        if billReminderKeywords.contains(where: { lower.contains($0) }) &&
            !billPaidKeywords.contains(where: { lower.contains($0) }) {
            return true
        }
        if transitNonPaymentNoiseKeywords.contains(where: { lower.contains($0) }) {
            let cleanedWithoutBalance = stripBalanceClauses(trimmed)
            let cleanedLower = cleanedWithoutBalance.lowercased()
            let hasTransitCharge = !cleanedLower.contains("失败") &&
                transitChargeKeywords.contains(where: { cleanedLower.contains($0) }) &&
                extractAmountAndCurrency(
                    strippedText: stripNonAmountTokens(cleanedWithoutBalance, accounts: []),
                    originalText: cleanedWithoutBalance
                ) != nil
            if !hasTransitCharge {
                return true
            }
        }
        return false
    }

    /// 剥离银行短信/账单中的“当前余额/账户余额/可用额度...元”子句，避免被误拆为第二笔消费。
    public static func stripBalanceClauses(_ text: String) -> String {
        replaceRegex(balanceClauseRegex, in: text, withTemplate: " ")
    }

    public static func parseLocalBatch(
        text: String,
        accounts: [AccountDto],
        categories: [CategoryDto],
        aliases: [AccountAliasDto] = [],
        nowMillis: Int64 = currentEpochMillis(),
        timeZone: TimeZone = .current
    ) -> [ParsedBillDraft] {
        let cleanText = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !cleanText.isEmpty, !isNoise(cleanText) else { return [] }

        let activeAccounts = accounts.filter { !$0.archived }
        let usableAccounts = activeAccounts.isEmpty ? accounts : activeAccounts
        let withoutUrls = replaceRegex(urlRegex, in: cleanText, withTemplate: " ")
        let withoutBoilerplate = replaceRegex(smsBoilerplateTailRegex, in: withoutUrls, withTemplate: " ")
        let withoutBalance = stripBalanceClauses(withoutBoilerplate)
        // 退款通知常同时列出原消费金额与本次实退金额。只有带原单线索的单笔退款才合并解析。
        let isRefundNotice = firstMatch(originalOrderRegex, in: withoutBalance) != nil &&
            allMatches(settledRefundRegex, in: withoutBalance).count == 1
        let segments = isRefundNotice ? [withoutBalance] : splitClauses(withoutBalance)
        guard !segments.isEmpty else { return [] }

        var results: [ParsedBillDraft] = []
        var inheritedDayOffset = 0
        var pendingPrefix = ""

        for rawSegment in segments {
            let segment = rawSegment.trimmingCharacters(in: .whitespacesAndNewlines)
            if segment.isEmpty { continue }

            let explicitOffset = detectDayOffset(segment)
            if let explicitOffset {
                inheritedDayOffset = explicitOffset
            }

            let normalized = normalizeColloquialChineseMoney(segment)
            let hasDigit = normalized.unicodeScalars.contains { CharacterSet.decimalDigits.contains($0) }
            if !hasDigit {
                if !isPureTimeOrDatePhrase(segment) {
                    pendingPrefix = pendingPrefix.isEmpty ? segment : "\(pendingPrefix) \(segment)"
                }
                continue
            }

            let combinedClause = pendingPrefix.isEmpty ? segment : "\(pendingPrefix) \(segment)"
            pendingPrefix = ""

            if let draft = parseSingleClause(
                clause: combinedClause,
                effectiveDayOffset: explicitOffset ?? inheritedDayOffset,
                accounts: usableAccounts,
                categories: categories,
                aliases: aliases,
                nowMillis: nowMillis,
                timeZone: timeZone
            ) {
                results.append(draft)
            }
        }

        return results
    }

    /// 针对 Apple Vision 本地 OCR 提取的多行小票/支付截图文本进行整单解析（防多行误拆与订单号误识别）。
    public static func parseReceiptOcrText(
        _ ocrText: String,
        accounts: [AccountDto],
        categories: [CategoryDto],
        aliases: [AccountAliasDto] = [],
        nowMillis: Int64 = currentEpochMillis(),
        timeZone: TimeZone = .current
    ) -> ParsedBillDraft? {
        let trimmed = ocrText.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty, !isNoise(trimmed) else { return nil }

        let activeAccounts = accounts.filter { !$0.archived }
        let usableAccounts = activeAccounts.isEmpty ? accounts : activeAccounts

        let lines = trimmed
            .components(separatedBy: .newlines)
            .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
            .filter { !$0.isEmpty }
        guard !lines.isEmpty else { return nil }

        let withoutUrls = replaceRegex(urlRegex, in: trimmed, withTemplate: " ")
        let withoutBoilerplate = replaceRegex(smsBoilerplateTailRegex, in: withoutUrls, withTemplate: " ")
        let withoutBalance = stripBalanceClauses(withoutBoilerplate)
        let withoutOrderIds = replaceRegex(receiptOrderIdRegex, in: withoutBalance, withTemplate: " ")
        let withoutLongIds = replaceRegex(longSerialDigitsRegex, in: withoutOrderIds, withTemplate: " ")
        let sanitized = stripNonAmountTokens(withoutLongIds, accounts: usableAccounts)

        let amountMatch = extractReceiptPrimaryAmount(lines: lines, sanitizedText: sanitized, originalText: withoutBalance)
        guard let amountMatch, amountMatch.amountMicros > 0, amountMatch.amountMicros <= 100_000_000 * MoneyAmount.amountScale else {
            return nil
        }

        let lowerAll = withoutBalance.lowercased()
        let hasReceiptCue = amountMatch.hasExplicitCue ||
            receiptContextKeywords.contains(where: { lowerAll.contains($0) })
        guard hasReceiptCue else { return nil }

        let txType: String
        if amountMatch.isPositiveSigned ||
            (receiptIncomeStrongPhrases.contains(where: { lowerAll.contains($0) }) &&
                !receiptExpenseStrongPhrases.contains(where: { lowerAll.contains($0) })) {
            txType = TransactionType.INCOME
        } else if receiptExpenseStrongPhrases.contains(where: { lowerAll.contains($0) }) {
            txType = TransactionType.EXPENSE
        } else {
            txType = inferTransactionType(withoutBalance)
        }

        let accountHint = extractCardLast4(trimmed)
        let resolvedAccountId = resolveAccountId(
            clause: trimmed,
            accountHint: accountHint,
            currency: amountMatch.currency,
            aliases: aliases,
            accounts: usableAccounts
        )

        let merchant = extractReceiptMerchant(from: lines)
        let itemNote = extractReceiptNote(from: lines, merchant: merchant)
        let timestamp = extractReceiptTimestamp(from: trimmed, fallbackMillis: nowMillis, timeZone: timeZone)

        let resolvedCategory: CategoryDto?
        let resolvedCategoryName: String
        if txType == TransactionType.TRANSFER {
            resolvedCategory = nil
            resolvedCategoryName = ""
        } else {
            let defaultCat = txType == TransactionType.INCOME ? "其他收入" : "其他支出"
            let cat = resolveCategory(
                type: txType,
                merchant: merchant,
                fullText: "\(merchant) \(itemNote) \(withoutBalance)",
                defaultName: defaultCat,
                categories: categories
            )
            resolvedCategory = cat
            resolvedCategoryName = cat?.name ?? defaultCat
        }

        let autoTags = inferAutoTags(
            text: "\(merchant) \(itemNote) \(withoutBalance)",
            merchant: merchant,
            categoryName: resolvedCategoryName,
            currency: amountMatch.currency
        )

        return ParsedBillDraft(
            type: txType,
            origAmountMicros: amountMatch.amountMicros,
            origCurrency: amountMatch.currency,
            accountId: resolvedAccountId,
            accountHint: accountHint,
            categoryId: resolvedCategory?.id,
            categoryName: resolvedCategoryName,
            merchant: merchant,
            note: itemNote,
            timestamp: timestamp,
            confidence: 0.78,
            parserUsed: "LOCAL_VISION_OCR",
            tags: autoTags
        )
    }

    /// 根据交易类型、商户与文本启发式推断分类（不兜底“其他支出”，无匹配时返回 `nil`）。
    public static func inferCategory(
        type: String,
        merchant: String,
        fullText: String,
        categories: [CategoryDto]
    ) -> CategoryDto? {
        let pool = categories.filter { $0.type.caseInsensitiveCompare(type) == .orderedSame }
        guard !pool.isEmpty else { return nil }
        let rules = type == TransactionType.INCOME ? incomeCategoryRules : expenseCategoryRules
        let rawText = "\(merchant) \(fullText)".lowercased()
        let haystack = replaceRegex(categoryNoiseRegex, in: rawText, withTemplate: " ")

        for rule in rules {
            if rule.keywords.contains(where: { word in
                if let regex = shortKeywordRegexes[word] { return firstMatch(regex, in: haystack) != nil }
                return haystack.contains(word)
            }) {
                if let matched = PresetCatalog.bestMatch(rule.candidates, in: pool) {
                    return matched
                }
            }
        }
        return nil
    }

    // MARK: - Single Clause Parsing

    private static func parseSingleClause(
        clause: String,
        effectiveDayOffset: Int,
        accounts: [AccountDto],
        categories: [CategoryDto],
        aliases: [AccountAliasDto],
        nowMillis: Int64,
        timeZone: TimeZone
    ) -> ParsedBillDraft? {
        let normalizedClause = normalizeColloquialChineseMoney(clause)
        let clauseTimestamp = resolveClauseTimestamp(
            clause: normalizedClause,
            dayOffset: effectiveDayOffset,
            nowMillis: nowMillis,
            timeZone: timeZone
        )

        let stripped = stripNonAmountTokens(normalizedClause, accounts: accounts)
        guard let amountMatch = extractAmountAndCurrency(strippedText: stripped, originalText: normalizedClause),
              amountMatch.amountMicros > 0 else {
            return nil
        }

        // “分类名 + 金额”可以直接指定收支方向。先限定方向，再查找预置分类的新旧名称。
        let title = normalizedClause.replacingOccurrences(of: amountMatch.matchedToken, with: " ")
            .trimmingCharacters(in: .whitespacesAndNewlines)
        let presetType = PresetCatalog.categoryType(name: title)
        let pool = presetType.map { type in categories.filter { $0.type == type } } ?? categories
        let explicitCategory = PresetCatalog.exactMatch(title, in: pool)
        let txType = explicitCategory?.type ?? presetType ?? inferTransactionType(normalizedClause)
        let transfer = txType == TransactionType.TRANSFER
            ? extractTransferAccounts(title, accounts: accounts, aliases: aliases, currency: amountMatch.currency)
            : nil
        let transferToAccount = transfer?.toAccount

        let accountHint = extractCardLast4(normalizedClause)
        let resolvedAccountId = transfer != nil ? transfer?.fromAccountId : resolveAccountId(
            clause: normalizedClause,
            accountHint: accountHint,
            currency: amountMatch.currency,
            aliases: aliases,
            accounts: accounts,
            allowFallback: txType != TransactionType.TRANSFER
        )
        let effectiveHint = transferToAccount.map { "->\($0.name)" } ?? accountHint

        let merchant = extractCleanMerchant(
            clause: normalizedClause,
            matchedAmountToken: amountMatch.matchedToken,
            txType: txType,
            transferTargetName: transferToAccount?.name ?? ""
        )

        let resolvedCategory: CategoryDto?
        let resolvedCategoryName: String
        if txType == TransactionType.TRANSFER {
            resolvedCategory = nil
            resolvedCategoryName = ""
        } else {
            let defaultCat = txType == TransactionType.INCOME ? "其他收入" : "其他支出"
            let cat = explicitCategory ?? resolveCategory(
                type: txType,
                merchant: merchant,
                fullText: normalizedClause,
                defaultName: defaultCat,
                categories: categories
            )
            resolvedCategory = cat
            resolvedCategoryName = cat?.name ?? defaultCat
        }

        let autoTags = inferAutoTags(
            text: "\(merchant) \(normalizedClause) \(resolvedCategoryName)",
            merchant: merchant,
            categoryName: resolvedCategoryName,
            currency: amountMatch.currency
        )
        let cleanedNote = cleanOfflineNote(
            clause: clause,
            merchant: merchant,
            matchedAmountToken: amountMatch.matchedToken
        )

        return ParsedBillDraft(
            type: txType,
            origAmountMicros: amountMatch.amountMicros,
            origCurrency: amountMatch.currency,
            accountId: resolvedAccountId,
            toAccountId: transferToAccount?.id,
            accountHint: effectiveHint,
            categoryId: resolvedCategory?.id,
            categoryName: resolvedCategoryName,
            merchant: merchant,
            note: cleanedNote,
            timestamp: clauseTimestamp,
            confidence: 0.86,
            parserUsed: "LOCAL_SMART_INPUT",
            tags: autoTags
        )
    }

    // MARK: - Regex Definitions

    private static let primarySplitRegex = try! NSRegularExpression(
        pattern: #"(?:[，；;、。\r\n]+|(?<!\d),(?!\d)|,(?![0-9]{3}(?:\.[0-9]+)?(?:\D|$)))"#
    )
    private static let connectorSplitRegex = try! NSRegularExpression(
        pattern: #"(?:然后|接着|随后|另外|还有|以及|并且|(?<=\s|[0-9元块美元欧镑币])又|又(?=买|花|付|吃|喝|收|转|充|退|订|打|看))"#
    )
    private static let otpWordRegex = try! NSRegularExpression(
        pattern: #"(?<![a-z0-9])otp(?![a-z0-9])"#,
        options: .caseInsensitive
    )
    private static let balanceClauseRegex = try! NSRegularExpression(
        pattern: #"(?:当前可用余额|当前余额|可用余额|账户余额|活期余额|卡内余额|卡余额|卡上余额|剩余金额|剩余余额|余额|当前可用额度|可用额度|剩余额度)(?:为|：|:|\s)*(?:人民币|RMB|CNY|USD|EUR|GBP|HKD|JPY|SGD|AUD|CAD|CHF|TWD|KRW|US\$|HK\$|NT\$|S\$|A\$|C\$|JP¥|美元|美金|欧元|英镑|港币|港元|日元|新加坡元|新元|澳元|加元|瑞士法郎|瑞郎|新台币|韩元|[¥￥$€£])?\s*[0-9]+(?:,[0-9]{3})*(?:\.[0-9]{1,2})?\s*(?:元|美元|美金|欧元|英镑|港币|港元|日元|新加坡元|新元|澳元|加元|瑞士法郎|瑞郎|新台币|韩元|USD|EUR|GBP|HKD|JPY|SGD|AUD|CAD|CHF|TWD|KRW|CNY|RMB)?"#,
        options: .caseInsensitive
    )
    private static let smsBoilerplateTailRegex = try! NSRegularExpression(
        pattern: #"(?:详情请|如有疑问|详询|客服热线|客服电话|服务热线|如需查询|谨防诈骗|请勿泄露|回复\s*TD|退订请)[^\r\n]*"#,
        options: .caseInsensitive
    )
    private static let urlRegex = try! NSRegularExpression(
        pattern: #"https?://\S+"#,
        options: .caseInsensitive
    )
    private static let smsSignatureRegex = try! NSRegularExpression(
        pattern: #"[【\[]\s*[^】\]\r\n]{2,18}?\s*[】\]]"#
    )
    private static let receiptOrderIdRegex = try! NSRegularExpression(
        pattern: #"(?:交易单号|商户单号|订单编号|订单号|流水号|单号|参考号|授权码|批次号|终端号|凭证号)[：:\s]*[A-Za-z0-9\-]+"#,
        options: .caseInsensitive
    )
    private static let longSerialDigitsRegex = try! NSRegularExpression(
        pattern: #"(?<!\d)\d{8,}(?!\.\d)"#
    )
    private static let arabicYuanJiaoRegex = try! NSRegularExpression(pattern: #"(\d+)块(\d)(\d)?(?:[毛角]钱?|钱)?(?![0-9.])"#)
    private static let arabicYuanOnlyRegex = try! NSRegularExpression(pattern: #"(\d+(?:\.\d+)?)块钱?(?![0-9.])"#)
    private static let cnDigits = "零〇一壹二两俩贰三叁四肆五伍六陆七柒八捌九玖"
    private static let cnNumBody = "[\(cnDigits)十拾百佰千仟万萬半]+(?:点[\(cnDigits)半]+)?"
    private static let cnFxRegex = try! NSRegularExpression(
        pattern: "(\(cnNumBody))(美元|美金|港币|港元|欧元|日元|英镑|韩元|新台币|台币|泰铢|加元|澳元|新币|瑞士法郎)"
    )
    private static let cnYuanFracRegex = try! NSRegularExpression(
        pattern: "(花了|花费|消费了?|付款|支付了?|一共|共|合计|收了|收到|入账|发了|转了|充了|充值了?|扣了|交了|给了)?(\(cnNumBody))(块|元|圆)(半|零[\(cnDigits)]分?|([\(cnDigits)])(?:[毛角](?:([\(cnDigits)])分?)?)?)(钱)?(?=$|[\\s,，.。!！?？;；、)）多左右整了呢吧啊])"
    )
    private static let cnYuanRegex = try! NSRegularExpression(
        pattern: "(花了|花费|消费了?|付款|支付了?|一共|共|合计|收了|收到|入账|发了|转了|充了|充值了?|扣了|交了|给了)?(\(cnNumBody))(块钱|块|元钱?|圆钱?)"
    )
    private static let cnBarelyKuaiAfterRegex = try! NSRegularExpression(
        pattern: "^(?:多|左右|整|以内|吧|啊|呢|了|的)?(?=$|[\\s,，.。!！?？;；、)）])"
    )
    private static let cnSmallRmbRegex = try! NSRegularExpression(
        pattern: "(?!九毛九)([\(cnDigits)])([毛角分])(?:([\(cnDigits)])分?)?钱?"
    )
    private static let verbAnchoredCnRegex = try! NSRegularExpression(
        pattern: "(花了|花费|消费了?|付款|支付了?|一共|共|合计|收了|收到|入账|发了|转了|充了|充值了?|扣了|交了|给了)(\(cnNumBody))"
    )
    private static let nonMoneyClassifierAfterRegex = try! NSRegularExpression(
        pattern: "^(?:[个只条件张杯瓶碗盘份盒包袋斤两克次遍趟天日周月年时分秒号楼层线路岁倍成折%点块元圆毛角分])"
    )
    private static let explicitDateRegex = try! NSRegularExpression(pattern: #"\d{4}[-/.年]\d{1,2}[-/.月]\d{1,2}日?|\d{1,2}[-/.月]\d{1,2}日"#)
    private static let explicitClockRegex = try! NSRegularExpression(pattern: #"(?<!\d)(\d{1,2}):(\d{2})(?::\d{2})?(?!\d)"#)
    private static let cardLast4Regex = try! NSRegularExpression(
        pattern: #"(?:尾号|末四位|卡号[*xX]*|卡[（(]|ending\s+in|card\s*[*xX]*|[（(]\s*[•·*xX]{2,}|[•·]{2,}|(?:信用|储蓄|借记|贷记|银行)卡(?:尾号)?|(?:账户|账号)(?:尾号)?)\s*(\d{4})(?!\d|\.|(?:\s*(?:元|块|人民币|美元|美金|欧元|英镑|港币|港元|日元|新加坡元|新元|澳元|加元|瑞士法郎|瑞郎|新台币|韩元|USD|EUR|GBP|HKD|JPY|SGD|AUD|CAD|CHF|TWD|KRW|CNY|RMB)))"#,
        options: .caseInsensitive
    )
    private static let cardLast4StripRegex = try! NSRegularExpression(
        pattern: #"(?:(?:尾号|末四位|卡号[*xX]*)\s*\d{4}卡?|[(（]\s*[•·*xX]*\d{4}\s*[)）]|[•·]{2,}\s*\d{4}|(?:(?:信用|储蓄|借记|贷记|银行)卡(?:尾号)?|(?:账户|账号)(?:尾号)?)\s*\d{4}(?!\d|\.|(?:\s*(?:元|块|人民币|美元|美金|欧元|英镑|港币|港元|日元|新加坡元|新元|澳元|加元|瑞士法郎|瑞郎|新台币|韩元|USD|EUR|GBP|HKD|JPY|SGD|AUD|CAD|CHF|TWD|KRW|CNY|RMB))))"#,
        options: .caseInsensitive
    )
    private static let hyphenatedBrandRegex = try! NSRegularExpression(pattern: #"\b(?:7-11|7-eleven)\b"#, options: .caseInsensitive)
    private static let currencyAmountRegex = try! NSRegularExpression(
        pattern: #"(US\$|HK\$|NT\$|S\$|A\$|C\$|JP¥|USD|EUR|GBP|HKD|JPY|SGD|AUD|CAD|CHF|TWD|KRW|CNY|RMB|人民币|美元|美金|欧元|英镑|港币|港元|日元|新元|新加坡元|澳元|加元|瑞郎|新台币|韩元|\$|€|£|¥|￥|₩)?\s*([0-9]+(?:,[0-9]{3})*(?:\.[0-9]{1,2})?)\s*(元|美元|美金|欧元|英镑|港币|港元|日元|新元|新加坡元|澳元|加元|瑞郎|新台币|韩元|USD|EUR|GBP|HKD|JPY|SGD|AUD|CAD|CHF|TWD|KRW|CNY|RMB)?"#,
        options: .caseInsensitive
    )
    private static let bareNumberRegex = try! NSRegularExpression(pattern: #"[0-9]+(?:,[0-9]{3})*(?:\.[0-9]{1,2})?"#)
    private static let expectedSettlementRegex = try! NSRegularExpression(
        pattern: #"(?:预计|预估|等待|尚未|稍后|将于)[^，,。；;\n]{0,20}(?:到账|入账|退回)"#
    )
    private static let incompletePaymentRegex = try! NSRegularExpression(
        pattern: #"(?:支付|付款|扣款|交易|转账|退款|还款)(?:已)?(?:失败|取消|关闭|未完成|处理中)|等待(?:买家)?付款|待支付|待付款|未支付|订单已取消|退款申请|申请退款|退款审核中"#
    )
    private static let originalOrderRegex = try! NSRegularExpression(
        pattern: #"原(?:订单|交易|支付|消费|付款|价|单)|订单金额|实付金额|【[^】]+银行】"#
    )
    private static let settledRefundRegex = try! NSRegularExpression(
        pattern: #"(?:退款(?:已)?(?:成功|到账|入账)|已退款|已退回|消费退款)\s*(?:金额)?\s*[:：]?\s*[+＋]?"# + currencyAmountRegex.pattern,
        options: .caseInsensitive
    )
    private static let receiptLabeledAmountRegex = try! NSRegularExpression(
        pattern: #"(?:实付金额|实付款|实付合计|实付|应付金额|支付金额|付款金额|消费金额|扣款金额|转账金额|收款金额|总计|合计|总额|金额|total|subtotal|amount)\s*[：:=]?\s*([-+＋－])?\s*(US\$|HK\$|NT\$|S\$|A\$|C\$|JP¥|USD|EUR|GBP|HKD|JPY|SGD|AUD|CAD|CHF|TWD|KRW|CNY|RMB|人民币|美元|美金|欧元|英镑|港币|港元|日元|新元|新加坡元|澳元|加元|瑞郎|新台币|韩元|\$|€|£|¥|￥|₩)?\s*([-+＋－])?\s*([0-9]+(?:,[0-9]{3})*(?:\.[0-9]{1,2})?)\s*(元|美元|美金|欧元|英镑|港币|港元|日元|新元|新加坡元|澳元|加元|瑞郎|新台币|韩元|USD|EUR|GBP|HKD|JPY|SGD|AUD|CAD|CHF|TWD|KRW|CNY|RMB)?"#,
        options: .caseInsensitive
    )
    private static let receiptStandaloneAmountLineRegex = try! NSRegularExpression(
        pattern: #"^\s*([-+＋－])?\s*(US\$|HK\$|NT\$|S\$|A\$|C\$|JP¥|USD|EUR|GBP|HKD|JPY|SGD|AUD|CAD|CHF|TWD|KRW|CNY|RMB|人民币|\$|€|£|¥|￥|₩)?\s*([-+＋－])?\s*([0-9]+(?:,[0-9]{3})*\.[0-9]{1,2})\s*(元|USD|EUR|GBP|HKD|JPY|SGD|AUD|CAD|CHF|TWD|KRW|CNY|RMB)?\s*$"#,
        options: .caseInsensitive
    )
    private static let receiptMerchantLabelRegex = try! NSRegularExpression(
        pattern: #"^(?:商户名称|商户全称|收款商户|交易对方|收款方|商户|商家|对方户名)[：:\s]+(.{1,40})$"#,
        options: .caseInsensitive
    )
    private static let receiptNoteLabelRegex = try! NSRegularExpression(
        pattern: #"^(?:商品说明|商品名称|商品|交易说明|备注)[：:\s]+(.{1,60})$"#,
        options: .caseInsensitive
    )
    private static let receiptDateTimeRegex = try! NSRegularExpression(
        pattern: #"(\d{4})[-/.年](\d{1,2})[-/.月](\d{1,2})日?(?:[\sT]+(\d{1,2}):(\d{2})(?::(\d{2}))?)?"#
    )
    private static let smsMerchantExtractRegexes: [NSRegularExpression] = [
        try! NSRegularExpression(pattern: #"(?:商户|交易对方|收款方|商家|对方户名)[：:]\s*([^\r\n,，。;；]{1,36})"#),
        try! NSRegularExpression(pattern: #"(?:支出|消费|扣款|付款|支付)[(（]([^)）]{1,32})[)）]"#),
        try! NSRegularExpression(pattern: #"(?:向|给)\s*([^\s,，。;；()（）]{1,32}?)\s*(?:付款|支付|转账)"#),
        try! NSRegularExpression(pattern: #"(?:在)\s*([^\s,，。;；]{1,32}?)\s*(?:消费|刷卡|购买|下单)"#)
    ]
    private static let transferFromToRegex = try! NSRegularExpression(pattern: #"(?:从\s*)?([^\s,，。;；]+?)\s*转(?:账)?(?:到|入|给)\s*([^\s,，。;；]+)"#)
    private static let transferTargetRegex = try! NSRegularExpression(pattern: #"^()转(?:账)?(?:到|给)\s*([^\s,，。;；]+)"#)
    private static let repayCreditCardRegex = try! NSRegularExpression(pattern: #"(.*?)还\s*(信用卡)"#)
    private static let transferPersonRegex = try! NSRegularExpression(pattern: #"(?:转账给|转给)\s*([^\s,，。;；0-9¥￥$€£]{1,20})"#)
    private static let relativeDateRegex = try! NSRegularExpression(pattern: #"(?:大前天|前天|前日|前晚|昨天|昨日|昨晚|昨夜|今天|今日|今晚|今早|刚刚|刚才)"#)
    private static let timePeriodRegex = try! NSRegularExpression(pattern: #"(?:凌晨|早上|早晨|清晨|上午|中午|下午|傍晚|晚上|夜里)"#)
    private static let paymentAccountNoiseRegex = try! NSRegularExpression(
        pattern: #"(?:用|通过|使用|从)?\s*(?:微信零钱|微信支付|微信|支付宝|花呗|余额宝|公交卡|交通卡|储蓄卡|借记卡|信用卡|贷记卡|全币种信用卡|美元账户|欧元账户|英镑账户|现金)\s*(?:付款|支付|扣款|消费|入账|收款)?"#
    )
    private static let smsPhraseNoiseRegex = try! NSRegularExpression(
        pattern: #"(?:您的|您|的)?(?:快捷支付|网上银行|手机银行|银联无卡|人民币|于|成功|完成)"#
    )
    private static let leadingActionRegex = try! NSRegularExpression(pattern: #"^\s*(?:花了|花费|消费了|消费|支出|付款|支付|买了|买|收到|入账|发了|扣款|扣费)\s*"#)
    private static let trailingActionRegex = try! NSRegularExpression(pattern: #"\s*(?:花了|花费|消费了|消费|付款|支付|块钱|元|块|钱)\s*$"#)
    private static let whitespaceRunRegex = try! NSRegularExpression(pattern: #"\s+"#)

    // MARK: - Noise & Auto-Tag Rules

    private static let strongNoiseKeywords = [
        "验证码", "校验码", "动态码", "动态口令", "一次性密码", "安全码", "取件码", "提货码",
        "verification code", "security code", "one-time password", "passcode"
    ]
    private static let promoNoiseKeywords = [
        "回td", "td退订", "退订回t", "回复td", "回复t退订", "点击退订",
        "最高可借", "申请额度", "额度提升", "年化利率", "免息分期",
        "限时优惠", "专享礼遇", "立即领取", "立减金", "优惠券", "代金券",
        "邀您体验", "抽奖", "中奖通知"
    ]
    private static let systemNoiseKeywords = [
        "系统更新", "版本更新", "软件更新", "固件更新", "下载完成", "正在下载安装包",
        "system update", "software update", "download complete"
    ]
    private static let loginNoiseKeywords = [
        "登录验证", "异地登录", "登录提醒", "已成功登录", "账号登录",
        "密码修改", "密码重置", "修改密码", "login alert", "new sign-in"
    ]
    private static let deliveryNoiseKeywords = [
        "快件", "包裹", "已签收", "派送中", "正在派送", "派件", "已揽收",
        "菜鸟驿站", "丰巢", "快递柜", "运单号", "快递单号", "物流更新", "已发货"
    ]
    private static let billReminderKeywords = [
        "本期应还", "最后还款日", "最低还款", "未出账单", "账单已出", "请及时还款", "请按时还款"
    ]
    private static let billPaidKeywords = [
        "已扣款", "还款成功", "自动还款成功", "扣款成功"
    ]
    private static let transitNonPaymentNoiseKeywords = [
        "进站成功", "已进站", "刷卡进站", "闸机已开启", "请刷卡出站",
        "余额不足", "请及时充值", "开卡成功", "nfc已开启", "nfc 已开启"
    ]
    private static let transitChargeKeywords = [
        "出站扣费", "乘车扣费", "刷卡消费", "刷卡扣费", "本次消费", "本次扣费", "本次扣款",
        "扣费", "扣款", "消费", "实扣", "车费", "支出", "付款", "支付"
    ]
    private static let paymentConfirmKeywords = [
        "微信支付", "付款", "扣款", "消费", "支付成功", "实付", "入账", "到账", "收款", "支出",
        "you spent", "charged", "paid", "payment of"
    ]
    private static let receiptContextKeywords = [
        "支付", "付款", "实付", "合计", "总计", "消费", "收款", "转账", "交易", "订单",
        "账单", "收据", "小票", "元", "¥", "￥", "$", "€", "£", "receipt", "total", "paid", "已完成"
    ]
    private static let receiptIncomeStrongPhrases = [
        "收款成功", "退款成功", "已退款", "转入成功", "到账成功", "收款金额"
    ]
    private static let receiptExpenseStrongPhrases = [
        "支付成功", "付款成功", "消费成功", "扣款成功", "实付", "支付方式", "付款方式"
    ]
    private static let receiptGenericHeaderLines: Set<String> = [
        "微信", "微信支付", "微信收款助手", "支付宝", "云闪付", "账单详情", "交易详情",
        "全部账单", "支付成功", "付款成功", "交易成功", "已完成", "收款成功", "完成",
        "当前状态", "中国移动", "中国联通", "中国电信", "5g", "4g", "wi-fi"
    ]

    /// 已废弃的历史自动标签，严禁由自动推断或 AI 模板重新生成。
    public static let deprecatedAutoTags: Set<String> = ["外卖", "网购", "定期订阅"]

    private static let pddWordRegex = try! NSRegularExpression(pattern: #"(?<![a-z0-9])pdd(?![a-z0-9])"#, options: .caseInsensitive)
    private static let jdWordRegex = try! NSRegularExpression(pattern: #"(?<![a-z0-9])jd(?![a-z0-9])"#, options: .caseInsensitive)
    private static let elemeWordRegex = try! NSRegularExpression(pattern: #"(?<![a-z0-9])ele\.?me(?![a-z0-9])"#, options: .caseInsensitive)
    private static let douyinWordRegex = try! NSRegularExpression(pattern: #"(?<![a-z0-9])douyin(?![a-z0-9])"#, options: .caseInsensitive)
    private static let xhsWordRegex = try! NSRegularExpression(pattern: #"(?<![a-z0-9])(?:xiaohongshu|xhs)(?![a-z0-9])"#, options: .caseInsensitive)
    private static let duappWordRegex = try! NSRegularExpression(pattern: #"(?<![a-z0-9])(?:duapp|poizon)(?![a-z0-9])"#, options: .caseInsensitive)
    private static let vipshopWordRegex = try! NSRegularExpression(pattern: #"(?<![a-z0-9])vipshop(?![a-z0-9])"#, options: .caseInsensitive)
    private static let freshippoWordRegex = try! NSRegularExpression(pattern: #"(?<![a-z0-9])freshippo(?![a-z0-9])"#, options: .caseInsensitive)
    private static let samsclubWordRegex = try! NSRegularExpression(pattern: #"(?<![a-z0-9])samsclub(?![a-z0-9])"#, options: .caseInsensitive)
    private static let dewuDuAliasRegex = try! NSRegularExpression(
        pattern: #"(?:^|[\s:：,，。·(\[]|[向在给])毒(?:\s*app|商城|平台)?(?=$|[\s:：,，。·)\]]|付款|支付|消费|订单)"#,
        options: .caseInsensitive
    )

    private static let transitCardNames = [
        "京津冀互联互通卡", "重庆畅通卡", "上海交通卡", "深圳通互联互通卡",
        "广州羊城通", "羊城通", "岭南通", "深圳通", "长安通", "天府通",
        "金陵通", "江苏交通一卡通", "武汉通", "琴岛通", "燕赵通", "绿城通",
        "潇湘卡", "甬城通", "苏州市民卡", "合肥通", "洪城一卡通", "广西交通一卡通",
        "吉林通", "哈尔滨城市通", "八达通", "畅通卡", "交通一卡通", "交通联合卡",
        "公交卡", "交通卡", "地铁卡"
    ]
    private static let commuteTagCategories: Set<String> = [
        "地铁公交", "打车", "共享单车", "交通出行", "交通", "通勤"
    ]
    private static let commuteExplicitPhrases = [
        "乘车码", "扫码乘车", "刷码乘车", "出站扣费", "进站扣费", "乘车扣费", "地铁闸机", "地铁扣费",
        "地铁车费", "地铁票", "地铁乘车", "地铁刷卡", "地铁出行", "公交扣费", "公交车费", "公交票",
        "公交乘车", "公交刷卡", "公共交通", "公交出行", "轨道交通", "刷卡乘车", "车费",
        "滴滴", "高德打车", "曹操出行", "t3出行", "花小猪", "享道出行", "如祺出行",
        "首汽约车", "神州专车", "网约车", "出租车", "打车",
        "共享单车", "哈啰单车", "青桔单车", "美团单车", "哈啰出行"
    ]
    private static let commuteMerchantKeywords = [
        "地铁", "公交", "轻轨", "轨道交通", "滴滴", "打车", "网约车", "出租车", "共享单车"
    ]
    private static let commuteNonRideItemModifiers = [
        "卡套", "保护套", "卡贴", "玩具", "模型", "积木", "手办", "摆件",
        "拼图", "绘本", "贴纸", "挂件", "钥匙扣", "车模", "周边", "海报", "同款"
    ]
    private static let transitAddressOrMerchNoiseRegex = try! NSRegularExpression(
        pattern: #"(?:收货地址|配送地址|收件地址|寄送地址|送货地址|联系地址|送达地址|收货人|收件人|地址)[:：]?\s*[^\r\n;；。·]*|(?:公交卡|交通卡|地铁卡|一卡通|乘车卡|门禁卡|公交|地铁|高铁|动车|火车)\s*(?:保护)?(?:套|壳|贴纸|贴|挂件|挂绳|夹|袋)|(?:地铁|公交|公交车|高铁|动车|火车|轻轨|列车|轨道|铁路)\s*(?:玩具|模型|积木|拼图|绘本|贴纸|摆件|手办|挂件|车模|抱枕|周边|海报|钥匙扣|同款|拼装)|(?:玩具|模型|积木|拼图|手办|摆件|挂件|钥匙扣|贴纸|周边)[^\r\n,，。;；]{0,6}(?:地铁|公交|高铁|动车|火车|轻轨|列车)|(?:地铁|公交|轻轨|高铁|火车|汽车)站?(?:旁|边|附近|对面|门口|路口|出口|入口|[a-z0-9]+口)|(?:地铁站|公交站|高铁站|火车站)(?:台|牌)?(?![\s\S]{0,12}(?:进站|出站|乘车|扣费|闸机|购票|车票))"#,
        options: .caseInsensitive
    )

    private static let railTravelKeywords = [
        "12306", "中国铁路", "铁路购票", "火车票", "高铁票", "动车票", "高铁车票", "动车车票",
        "高铁", "动车", "火车"
    ]
    private static let travelTagCategories: Set<String> = [
        "旅行住宿", "机票船票", "酒店民宿", "景点门票", "高铁火车", "差旅", "住宿", "旅行"
    ]
    private static let travelBookingBrands = [
        "携程", "飞猪", "去哪儿", "同程", "途牛", "马蜂窝", "航旅纵横",
        "国航", "东航", "南航", "海航", "厦航", "川航", "深航", "山航",
        "春秋航空", "吉祥航空", "航空公司", "airlines", "airways",
        "华住", "亚朵", "全季", "汉庭", "如家", "桔子酒店", "桔子水晶",
        "锦江之星", "维也纳酒店", "格林豪泰", "海友", "漫心",
        "希尔顿", "万豪", "洲际", "喜来登", "凯悦", "香格里拉", "威斯汀",
        "皇冠假日", "丽思卡尔顿", "悦榕庄", "airbnb", "booking", "agoda",
        "expedia", "trip.com", "hilton", "marriott", "hyatt"
    ]
    private static let travelExplicitPhrases = [
        "机票预订", "机票订单", "往返机票", "单程机票", "登机牌", "电子客票", "航班", "船票",
        "酒店预订", "酒店订单", "酒店住宿", "民宿预订", "民宿订单", "宾馆住宿",
        "订房", "房费", "入住", "房晚", "大床房", "双床房", "标间", "钟点房",
        "flight", "airline", "hotel"
    ]
    private static let travelMerchantKeywords = [
        "酒店", "宾馆", "民宿", "客栈", "旅馆", "度假村", "航空", "航旅", "12306", "铁路"
    ]
    private static let travelNonBookingItemModifiers = [
        "同款", "风格", "风味", "铝合金", "水杯", "茶杯", "纸杯", "盲盒", "旅行装",
        "分装", "玩具", "模型", "摆件", "手办", "香薰", "浴巾", "毛巾", "布草",
        "收纳", "茶具", "枕头", "床单", "四件套", "拖鞋", "牙刷"
    ]
    private static let travelAddressOrMerchNoiseRegex = try! NSRegularExpression(
        pattern: #"(?:收货地址|配送地址|收件地址|寄送地址|送货地址|联系地址|送达地址|收货人|收件人|地址)[:：]?\s*[^\r\n;；。·]*|航空(?:铝合金|铝|级|杯|水杯|箱|包|材质|材料|模型|玩具|件|配件|路|街|巷|大道|区|小区|大厦)|机票盲盒|(?:飞机|客机|航班)(?:模型|玩具|摆件|积木|周边)|(?:酒店|宾馆|民宿|客栈|旅馆)(?:同款|风|风格|专用|用品|布草|香薰|拖鞋|洗漱|毛巾|浴巾|枕头|床单|四件套|一次性|模型|玩具|旁|边|附近|对面|门口|楼下|大堂)|(?:便携|分装|迷你|小样|出差)?旅行(?:装|套装|分装|瓶|包|袋|盒|杯|壶|茶具|枕|收纳|箱|配件|用品)"#,
        options: .caseInsensitive
    )
    private static let offlineSceneKeywords = [
        "堂食", "门店", "实体店", "线下消费", "线下门店", "刷卡消费", "pos消费", "收银台",
        "便利店", "超市", "菜市场", "7-11", "全家", "罗森", "沃尔玛", "永辉"
    ]

    private static let strongIncomePhrases = ["转账收到", "收到转账", "收到的转账", "收到红包", "转入我", "received transfer"]
    private static let incomeKeywords = [
        "发工资", "工资", "薪资", "收款", "奖金", "退款", "退回", "报销",
        "入账", "到账", "分红", "返现", "兼职", "稿费", "收入", "收到",
        "工作薪酬", "工作补贴", "餐补", "交通补贴", "加班费", "加班津贴", "年终奖",
        "闲置转卖", "转卖闲置", "卖掉闲置", "理财收益", "个税退税",
        "salary", "bonus", "refund", "reimburse", "income", "received"
    ]
    private static let strongTransferPhrases = ["转账给", "转给", "转到", "还信用卡", "还花呗", "还白条", "还款"]

    private static let categoryNoiseRegex = try! NSRegularExpression(
        pattern: #"(?:收货|配送|收件|寄送|送货|联系|送达)地址[:：]?\s*[^\n;；。·]*|(?:地铁|公交车?|高铁|动车|火车|轻轨|铁路)(?=玩具|模型|积木|拼图|绘本|贴纸|摆件|手办|挂件|周边|同款)|(?:酒店|宾馆|民宿|旅馆)(?=同款|风|专用|用品|拖鞋|洗漱|毛巾|浴巾|枕头|床单|四件套|一次性|模型|玩具)|手机(?:银行|钱包)|会员(?:商店|超市|专属|折扣|优惠|积分|价)"#
    )
    private static let shortKeywordRegexes = Dictionary(uniqueKeysWithValues: ["aws", "bus", "etc", "psn", "kfc"].map { word in
        (word, try! NSRegularExpression(pattern: #"(?<![a-z])\#(word)(?![a-z])"#))
    })

    private static let expenseCategoryRules: [(keywords: [String], candidates: [String])] = [
        (["手机充值", "充话费", "话费充值"], ["话费宽带", "居家缴费"]),
        (["手机壳", "手机套", "手机膜", "充电线", "充电器", "数据线", "保护膜", "耳机", "键盘", "鼠标", "airpods"], ["数码配件", "数码家电"]),
        (["抽纸", "纸巾", "牙膏", "牙刷", "毛巾", "浴巾", "洗衣液"], ["家居日用", "日用购物"]),
        (["玩具", "积木", "童装", "童鞋"], ["童装玩具", "亲子育儿"]),
        (["医保缴费", "医疗保险", "居民医保"], ["医疗保险", "医疗健康"]),
        (["美团外卖", "饿了么", "拉扎斯", "外卖", "点餐", "uber eats", "doordash"], ["外卖", "餐饮美食"]),
        (["星巴克", "starbucks", "瑞幸", "luckin", "库迪", "喜茶", "奈雪", "霸王茶姬", "蜜雪冰城", "咖啡", "奶茶", "果茶"], ["咖啡茶饮", "餐饮美食"]),
        (["零食", "蛋糕", "面包", "烘焙", "甜品", "冰淇淋"], ["零食甜品", "餐饮美食"]),
        (["盒马", "叮咚买菜", "水果", "海鲜", "生鲜"], ["水果生鲜", "餐饮美食"]),
        (["火锅", "海底捞", "烧烤", "烤肉", "酒吧", "聚餐"], ["聚餐请客", "餐饮美食"]),
        (["买菜", "菜市场", "蔬菜", "猪肉", "牛肉", "鸡蛋"], ["买菜做饭", "餐饮美食"]),
        (["早饭", "早餐", "午饭", "午餐", "晚饭", "晚餐", "夜宵", "吃饭", "肯德基", "kfc", "麦当劳", "拉面", "面馆", "食堂", "快餐", "便当", "餐饮", "饭店", "大众点评"], ["三餐外食", "餐饮美食"]),
        (["地铁", "公交", "畅通卡", "交通卡", "公交卡", "一卡通", "羊城通", "岭南通", "深圳通", "八达通", "乘车码", "轻轨", "subway", "bus"], ["地铁公交", "交通出行"]),
        (["滴滴", "打车", "出租车", "网约车", "uber", "taxi", "高德打车"], ["网约打车", "交通出行"]),
        (["单车", "骑车", "哈啰", "青桔", "共享单车"], ["共享单车", "交通出行"]),
        (["12306", "中国铁路", "高铁", "动车", "火车", "train"], ["高铁火车", "交通出行"]),
        (["加油", "中石化", "中石油", "充电桩", "油费"], ["加油充电", "交通出行"]),
        (["停车", "高速", "过路费", "etc"], ["停车过路", "交通出行"]),
        (["洗车", "汽修", "养车", "车辆养护"], ["车辆养护", "交通出行"]),
        (["openai", "chatgpt", "claude", "gemini", "cursor", "icloud", "aws", "cloudflare", "阿里云", "腾讯云", "云服务", "网盘"], ["AI云服务", "数字服务"]),
        (["影音会员", "影音音乐", "spotify", "netflix", "youtube", "bilibili", "b站", "爱奇艺", "腾讯视频", "网易云", "qq音乐", "apple music"], ["影音会员", "数字服务"]),
        (["steam", "switch", "psn", "原神", "王者荣耀", "游戏充值"], ["游戏充值", "数字订阅"]),
        (["app store", "github", "notion", "会员", "订阅", "subscription"], ["软件会员", "数字订阅"]),
        (["机票", "船票", "航空", "航班", "flight"], ["机票船票", "交通出行", "旅行住宿"]),
        (["门票", "景区", "景点"], ["景点门票", "旅行住宿"]),
        (["酒店", "宾馆", "民宿", "亚朵", "全季", "华住", "汉庭", "如家", "希尔顿", "万豪", "携程", "飞猪", "去哪儿", "airbnb", "hotel"], ["酒店民宿", "差旅住宿"]),
        (["房租", "月租", "租房", "房贷"], ["房租房贷", "居家物业"]),
        (["水费", "电费", "燃气", "水电费", "国家电网"], ["水电燃气", "居家物业"]),
        (["话费", "宽带", "网费", "中国移动", "中国联通", "中国电信"], ["话费宽带", "居家物业"]),
        (["物业", "维修", "装修"], ["物业维修", "居家物业"]),
        (["药店", "药房", "买药", "药品", "感冒", "保健品"], ["买药保健", "医疗健康"]),
        (["体检", "牙科", "口腔", "洗牙"], ["体检口腔", "医疗健康"]),
        (["医院", "门诊", "住院", "挂号", "看病"], ["门诊住院", "医疗健康"]),
        (["买书", "书籍", "图书", "书店", "当当", "kindle"], ["书籍资料", "学习成长"]),
        (["考试", "考证"], ["考试报名", "学习办公"]),
        (["课程", "网课", "培训", "学费"], ["课程培训", "学习办公"]),
        (["电影", "影院", "演唱会", "猫眼", "大麦"], ["电影演出", "休闲娱乐"]),
        (["健身", "瑜伽", "游泳", "羽毛球", "运动"], ["运动健身", "休闲娱乐"]),
        (["iphone", "ipad", "macbook", "手机", "电脑", "数码"], ["手机电脑", "数码家电"]),
        (["理发", "美发", "美甲"], ["理发美甲", "服饰美妆"]),
        (["护肤", "化妆品", "防晒"], ["美妆护肤", "服饰美妆"]),
        (["优衣库", "uniqlo", "nike", "衣服", "外套", "裤子", "鞋", "服饰"], ["服饰鞋包", "服饰美妆"]),
        (["猫粮", "狗粮", "猫砂", "宠物"], ["宠物口粮", "宠物生活"]),
        (["送礼", "礼物", "礼品", "鲜花"], ["赠送礼物", "社交人情"]),
        (["红包", "礼金", "份子钱", "请客", "约会"], ["红包礼金", "社交人情"]),
        (["顺丰", "快递", "邮费"], ["快递邮寄", "日用购物"]),
        (["家居", "日用品", "日用百货", "收纳"], ["家居日用", "日用购物"]),
        (["便利店", "7-11", "全家", "罗森", "lawson", "山姆", "沃尔玛", "永辉", "超市", "买水", "饮料"], ["超市购物", "日用购物"]),
        (["淘宝", "天猫", "闲鱼", "京东", "拼多多", "抖音商城", "小红书", "得物", "唯品会", "amazon", "网购", "购物"], ["网购百货", "日用购物"])
    ]

    private static let incomeCategoryRules: [(keywords: [String], candidates: [String])] = [
        (["退款", "退货", "退回", "refund"], ["购物退款", "报销退款"]),
        (["报销", "reimburse"], ["费用报销", "报销退款"]),
        (["退税", "个税"], ["个税退税", "补贴退税"]),
        (["年终奖", "十三薪"], ["年终奖", "奖金福利", "工作薪酬"]),
        (["加班费", "加班津贴", "夜班费"], ["加班费", "工作薪酬"]),
        (["工资", "薪资", "发薪", "工作薪酬", "salary"], ["工作薪酬", "基本工资"]),
        (["工作补贴", "餐补", "饭补", "交通补", "话补", "房补"], ["工作补贴", "奖金福利"]),
        (["奖金", "绩效", "补贴", "津贴", "bonus"], ["奖金福利", "绩效奖金"]),
        (["利息", "分红", "基金", "股票", "理财", "收益"], ["理财收益", "股票基金"]),
        (["闲鱼", "二手", "闲置"], ["闲置转卖", "其他收入"]),
        (["稿费", "创作收入"], ["创作收入", "兼职副业"]),
        (["兼职", "副业", "外包", "私活"], ["兼职接单", "兼职副业"]),
        (["红包"], ["收到红包", "人情礼金"]),
        (["礼金"], ["收到礼金", "人情礼金"])
    ]

    // MARK: - Helper Functions

    private static func splitClauses(_ text: String) -> [String] {
        let primary = splitRegex(primarySplitRegex, text: text)
        var out: [String] = []
        for piece in primary {
            let subs = splitRegex(connectorSplitRegex, text: piece)
            for sub in subs {
                let t = sub.trimmingCharacters(in: .whitespacesAndNewlines)
                if !t.isEmpty { out.append(t) }
            }
        }
        return out
    }

    static func normalizeColloquialChineseMoney(_ text: String) -> String {
        var s = replaceRegexMatches(arabicYuanJiaoRegex, in: text) { match, ns in
            let yuan = captureGroup(match, at: 1, in: ns)
            let jiao = captureGroup(match, at: 2, in: ns)
            let fen = captureGroup(match, at: 3, in: ns)
            return "\(yuan).\(jiao)\(fen)元"
        }
        s = replaceRegexMatches(arabicYuanOnlyRegex, in: s) { match, ns in
            let yuan = captureGroup(match, at: 1, in: ns)
            return "\(yuan)元"
        }
        s = normalizeChineseNumeralsToMoney(s)
        return s
    }

    private static func normalizeChineseNumeralsToMoney(_ text: String) -> String {
        var s = text

        s = replaceRegexMatches(cnFxRegex, in: s) { match, ns in
            let full = ns.substring(with: match.range)
            if isProtectedNonMoneyToken(full) { return nil }
            let cnPart = captureGroup(match, at: 1, in: ns)
            let unit = captureGroup(match, at: 2, in: ns)
            guard let num = parseChineseNumber(cnPart) else { return nil }
            return "\(formatAmountNumber(num))\(unit)"
        }

        s = replaceRegexMatches(cnYuanFracRegex, in: s) { match, ns in
            let prefix = captureGroup(match, at: 1, in: ns)
            let cnPart = captureGroup(match, at: 2, in: ns)
            let unitWord = captureGroup(match, at: 3, in: ns)
            let fracToken = captureGroup(match, at: 4, in: ns)
            let jiaoStr = captureGroup(match, at: 5, in: ns)
            let fenStr = captureGroup(match, at: 6, in: ns)
            let suffix = captureGroup(match, at: 7, in: ns)
            if isProtectedNonMoneyToken(cnPart + unitWord) { return nil }
            guard let yuanNum = parseChineseNumber(cnPart) else { return nil }

            let total: Double
            if fracToken == "半" {
                total = yuanNum + 0.5
            } else if fracToken.hasPrefix("零"), fracToken.count >= 2, let lastChar = fracToken.last,
                      let fenDigit = parseChineseSingleDigit(String(lastChar)) {
                total = yuanNum + Double(fenDigit) / 100.0
            } else if let jiao = parseChineseSingleDigit(jiaoStr) {
                let fen = fenStr.isEmpty ? 0 : (parseChineseSingleDigit(fenStr) ?? 0)
                total = yuanNum + Double(jiao) / 10.0 + Double(fen) / 100.0
            } else {
                return nil
            }
            return "\(prefix)\(formatAmountNumber(total))元\(suffix)"
        }

        s = replaceRegexMatches(cnYuanRegex, in: s) { match, ns in
            let verb = captureGroup(match, at: 1, in: ns)
            let cnPart = captureGroup(match, at: 2, in: ns)
            let unitPart = captureGroup(match, at: 3, in: ns)
            if isProtectedNonMoneyToken(cnPart + unitPart) { return nil }
            if unitPart == "块" && verb.isEmpty {
                let afterLoc = match.range.location + match.range.length
                let after = afterLoc < ns.length ? ns.substring(from: afterLoc) : ""
                let afterRange = NSRange(location: 0, length: (after as NSString).length)
                let boundaryOk = after.isEmpty || cnBarelyKuaiAfterRegex.firstMatch(in: after, range: afterRange) != nil
                if !boundaryOk { return nil }
                if cnPart == "半" { return nil }
            }
            guard let num = parseChineseNumber(cnPart) else { return nil }
            return "\(verb)\(formatAmountNumber(num))元"
        }

        s = replaceRegexMatches(cnSmallRmbRegex, in: s) { match, ns in
            let full = ns.substring(with: match.range)
            if isProtectedNonMoneyToken(full) || full == "九毛九" { return nil }
            guard let mainDigit = parseChineseSingleDigit(captureGroup(match, at: 1, in: ns)) else { return nil }
            let unit = captureGroup(match, at: 2, in: ns)
            let subStr = captureGroup(match, at: 3, in: ns)
            let subDigit = subStr.isEmpty ? 0 : (parseChineseSingleDigit(subStr) ?? 0)
            let amount: Double
            switch unit {
            case "毛", "角":
                amount = Double(mainDigit) / 10.0 + Double(subDigit) / 100.0
            case "分":
                amount = Double(mainDigit) / 100.0
            default:
                return nil
            }
            return "\(formatAmountNumber(amount))元"
        }

        s = replaceRegexMatches(verbAnchoredCnRegex, in: s) { match, ns in
            let verb = captureGroup(match, at: 1, in: ns)
            let cnPart = captureGroup(match, at: 2, in: ns)
            let afterLoc = match.range.location + match.range.length
            let after = afterLoc < ns.length ? ns.substring(from: afterLoc) : ""
            if !after.isEmpty {
                let afterRange = NSRange(location: 0, length: (after as NSString).length)
                if nonMoneyClassifierAfterRegex.firstMatch(in: after, range: afterRange) != nil {
                    return nil
                }
            }
            if cnPart == "半" { return nil }
            guard let num = parseChineseNumber(cnPart) else { return nil }
            return "\(verb)\(formatAmountNumber(num))元"
        }

        return s
    }

    private static func captureGroup(_ match: NSTextCheckingResult, at index: Int, in ns: NSString) -> String {
        guard index < match.numberOfRanges else { return "" }
        let range = match.range(at: index)
        guard range.location != NSNotFound else { return "" }
        return ns.substring(with: range)
    }

    private static func replaceRegexMatches(
        _ regex: NSRegularExpression,
        in text: String,
        transform: (NSTextCheckingResult, NSString) -> String?
    ) -> String {
        let mutable = NSMutableString(string: text)
        let snapshot = mutable as NSString
        let matches = regex.matches(in: text, range: NSRange(location: 0, length: snapshot.length))
        for match in matches.reversed() {
            if let replacement = transform(match, snapshot) {
                mutable.replaceCharacters(in: match.range, with: replacement)
            }
        }
        return mutable as String
    }

    private static func isProtectedNonMoneyToken(_ token: String) -> Bool {
        token == "九毛九" || token.contains("星期") || token.contains("号") || token.contains("线")
    }

    private static func formatAmountNumber(_ value: Double) -> String {
        let rounded = (value * 100.0).rounded() / 100.0
        let intVal = Int64(rounded)
        if abs(rounded - Double(intVal)) < 1e-6 {
            return String(intVal)
        }
        var formatted = String(format: "%.2f", rounded)
        while formatted.hasSuffix("0") {
            formatted.removeLast()
        }
        if formatted.hasSuffix(".") {
            formatted.removeLast()
        }
        return formatted
    }

    private static func parseChineseSingleDigit(_ ch: String) -> Int? {
        switch ch {
        case "零", "〇": return 0
        case "一", "壹": return 1
        case "二", "两", "俩", "贰": return 2
        case "三", "叁": return 3
        case "四", "肆": return 4
        case "五", "伍": return 5
        case "六", "陆": return 6
        case "七", "柒": return 7
        case "八", "捌": return 8
        case "九", "玖": return 9
        default: return nil
        }
    }

    private static func parseChineseNumber(_ raw: String) -> Double? {
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        if trimmed.isEmpty { return nil }
        if trimmed == "半" { return 0.5 }
        let parts = trimmed.split(separator: "点", omittingEmptySubsequences: false).map(String.init)
        if parts.count > 2 { return nil }
        guard let intVal = parseChineseInteger(parts[0]) else { return nil }
        if parts.count == 1 { return Double(intVal) }
        let fracStr = parts[1]
        if fracStr.isEmpty { return nil }
        if fracStr == "半" { return Double(intVal) + 0.5 }
        var frac = 0.0
        var scale = 0.1
        for c in fracStr {
            guard let d = parseChineseSingleDigit(String(c)) else { return nil }
            frac += Double(d) * scale
            scale *= 0.1
        }
        return Double(intVal) + frac
    }

    private static func parseChineseInteger(_ raw: String) -> Int64? {
        if raw.isEmpty { return nil }
        if raw == "零" || raw == "〇" { return 0 }
        var total: Int64 = 0
        var section: Int64 = 0
        var current: Int64 = -1
        var lastUnit: Int64 = 0
        var sawZero = false

        for c in raw {
            let s = String(c)
            if let d = parseChineseSingleDigit(s) {
                if d == 0 {
                    sawZero = true
                    current = -1
                } else {
                    if current > 0 { return nil }
                    current = Int64(d)
                }
                continue
            }
            switch c {
            case "十", "拾":
                let v = current <= 0 ? 1 : current
                section += v * 10
                current = -1
                lastUnit = 10
                sawZero = false
            case "百", "佰":
                let v = current <= 0 ? 1 : current
                section += v * 100
                current = -1
                lastUnit = 100
                sawZero = false
            case "千", "仟":
                let v = current <= 0 ? 1 : current
                section += v * 1000
                current = -1
                lastUnit = 1000
                sawZero = false
            case "万", "萬":
                if current > 0 { section += current }
                total += (section == 0 ? 1 : section) * 10000
                section = 0
                current = -1
                lastUnit = 10000
                sawZero = false
            default:
                return nil
            }
        }
        if current > 0 {
            if !sawZero && lastUnit >= 100 {
                section += current * (lastUnit / 10)
            } else {
                section += current
            }
        }
        return total + section
    }

    private static func detectDayOffset(_ clause: String) -> Int? {
        if clause.contains("大前天") { return -3 }
        if clause.contains("前天") || clause.contains("前日") || clause.contains("前晚") { return -2 }
        if clause.contains("昨天") || clause.contains("昨日") || clause.contains("昨晚") || clause.contains("昨夜") { return -1 }
        if clause.contains("今天") || clause.contains("今日") || clause.contains("今晚") ||
            clause.contains("今早") || clause.contains("刚刚") || clause.contains("刚才") { return 0 }
        return nil
    }

    private static func isPureTimeOrDatePhrase(_ segment: String) -> Bool {
        var cleaned = replaceRegex(relativeDateRegex, in: segment, withTemplate: "")
        cleaned = replaceRegex(timePeriodRegex, in: cleaned, withTemplate: "")
        return cleaned.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
    }

    private static func resolveClauseTimestamp(
        clause: String,
        dayOffset: Int,
        nowMillis: Int64,
        timeZone: TimeZone
    ) -> Int64 {
        var cal = Calendar(identifier: .gregorian)
        cal.timeZone = timeZone
        let baseDate = Date(timeIntervalSince1970: Double(nowMillis) / 1000.0)
        var targetDate = cal.date(byAdding: .day, value: dayOffset, to: baseDate) ?? baseDate

        if let match = firstMatch(explicitClockRegex, in: clause),
           let hStr = groupString(match, at: 1, in: clause),
           let mStr = groupString(match, at: 2, in: clause),
           let hour = Int(hStr), let minute = Int(mStr),
           (0...23).contains(hour), (0...59).contains(minute) {
            if let set = cal.date(bySettingHour: hour, minute: minute, second: 0, of: targetDate) {
                return Int64((set.timeIntervalSince1970 * 1000.0).rounded())
            }
        }

        let period: (Int, Int)?
        if clause.contains("凌晨") { period = (2, 0) }
        else if clause.contains("早上") || clause.contains("早晨") || clause.contains("今早") || clause.contains("清晨") { period = (8, 30) }
        else if clause.contains("上午") { period = (10, 0) }
        else if clause.contains("中午") { period = (12, 30) }
        else if clause.contains("下午") { period = (15, 0) }
        else if clause.contains("傍晚") { period = (18, 0) }
        else if clause.contains("晚上") || clause.contains("昨晚") || clause.contains("今晚") || clause.contains("前晚") || clause.contains("昨夜") || clause.contains("夜里") { period = (20, 30) }
        else { period = nil }

        if let (h, m) = period,
           let set = cal.date(bySettingHour: h, minute: m, second: 0, of: targetDate) {
            targetDate = set
        }
        return Int64((targetDate.timeIntervalSince1970 * 1000.0).rounded())
    }

    private static func stripNonAmountTokens(_ text: String, accounts: [AccountDto]) -> String {
        var s = replaceRegex(explicitDateRegex, in: text, withTemplate: " ")
        s = replaceRegex(explicitClockRegex, in: s, withTemplate: " ")
        s = replaceRegex(cardLast4StripRegex, in: s, withTemplate: " ")
        s = replaceRegex(hyphenatedBrandRegex, in: s, withTemplate: " ")
        for acc in accounts where acc.name.count >= 2 && acc.name.unicodeScalars.contains(where: { CharacterSet.decimalDigits.contains($0) }) {
            s = s.replacingOccurrences(of: acc.name, with: " ", options: .caseInsensitive)
        }
        return s.trimmingCharacters(in: .whitespacesAndNewlines)
    }

    private static func settledRefundAmount(_ text: String) -> (amountMicros: Int64, currency: String, matchedToken: String)? {
        guard let match = firstMatch(settledRefundRegex, in: text),
              let number = groupString(match, at: 2, in: text),
              let amount = MoneyAmount.parseToMicros(number), amount > 0 else { return nil }
        let token = groupString(match, at: 1, in: text) ?? groupString(match, at: 3, in: text)
        let currency = token.map(normalizeCurrencyToken) ?? CurrencyCatalog.detectCurrency(from: text)
        return (amount, currency, number)
    }

    private static func extractAmountAndCurrency(
        strippedText: String,
        originalText: String
    ) -> (amountMicros: Int64, currency: String, matchedToken: String)? {
        if let refund = settledRefundAmount(strippedText) { return refund }
        // 1. 优先匹配显式带币种前缀或后缀的金额
        for match in allMatches(currencyAmountRegex, in: strippedText) {
            let prefixCur = groupString(match, at: 1, in: strippedText) ?? ""
            let numStr = groupString(match, at: 2, in: strippedText) ?? ""
            let suffixCur = groupString(match, at: 3, in: strippedText) ?? ""
            if !prefixCur.isEmpty || !suffixCur.isEmpty,
               let micros = MoneyAmount.parseToMicros(numStr),
               micros > 0 {
                let rawCur = !prefixCur.isEmpty ? prefixCur : suffixCur
                let currency = normalizeCurrencyToken(rawCur)
                let matchedToken = groupString(match, at: 0, in: strippedText) ?? numStr
                return (micros, currency, matchedToken)
            }
        }

        // 2. 兜底匹配裸数字（排除 1900...2100 四位年份）
        var bareCandidates: [(Int64, String)] = []
        for match in allMatches(bareNumberRegex, in: strippedText) {
            guard let rawNum = groupString(match, at: 0, in: strippedText) else { continue }
            let intPart = rawNum.split(separator: ".").first.map(String.init)?.replacingOccurrences(of: ",", with: "") ?? ""
            if !rawNum.contains("."), intPart.count == 4, let yr = Int(intPart), (1900...2100).contains(yr) {
                continue
            }
            if let micros = MoneyAmount.parseToMicros(rawNum), micros > 0 {
                bareCandidates.append((micros, rawNum))
            }
        }
        guard let picked = bareCandidates.last else { return nil }
        let currency = CurrencyCatalog.detectCurrency(from: originalText)
        return (picked.0, currency, picked.1)
    }

    private static func normalizeCurrencyToken(_ raw: String) -> String {
        let upper = raw.trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
        switch upper {
        case "CNY", "RMB", "人民币", "元", "¥", "￥": return "CNY"
        case "USD", "US$", "$", "美元", "美金": return "USD"
        case "EUR", "€", "欧元": return "EUR"
        case "GBP", "£", "英镑": return "GBP"
        case "HKD", "HK$", "港币", "港元": return "HKD"
        case "JPY", "JP¥", "日元": return "JPY"
        case "SGD", "S$", "新元", "新加坡元": return "SGD"
        case "AUD", "A$", "澳元": return "AUD"
        case "CAD", "C$", "加元": return "CAD"
        case "CHF", "瑞郎", "瑞士法郎": return "CHF"
        case "TWD", "NT$", "新台币": return "TWD"
        case "KRW", "₩", "韩元": return "KRW"
        default: return CurrencyCatalog.detectCurrency(from: raw)
        }
    }

    private static func inferTransactionType(_ text: String) -> String {
        let lower = text.lowercased()
        if firstMatch(settledRefundRegex, in: text) != nil { return TransactionType.INCOME }
        if strongIncomePhrases.contains(where: { lower.contains($0) }) {
            return TransactionType.INCOME
        }
        if firstMatch(transferFromToRegex, in: text) != nil ||
            strongTransferPhrases.contains(where: { lower.contains($0) }) {
            return TransactionType.TRANSFER
        }
        if incomeKeywords.contains(where: { lower.contains($0) }) {
            return TransactionType.INCOME
        }
        if lower.contains("转账") || lower.contains("transfer") {
            return TransactionType.TRANSFER
        }
        return TransactionType.EXPENSE
    }

    private static func extractTransferAccounts(
        _ clause: String,
        accounts: [AccountDto],
        aliases: [AccountAliasDto],
        currency: String
    ) -> (fromAccountId: Int64?, toAccount: AccountDto?)? {
        guard let match = firstMatch(transferFromToRegex, in: clause) ?? firstMatch(repayCreditCardRegex, in: clause)
                ?? firstMatch(transferTargetRegex, in: clause),
              let fromPart = groupString(match, at: 1, in: clause)?.trimmingCharacters(in: .whitespacesAndNewlines),
              let toPart = groupString(match, at: 2, in: clause)?.trimmingCharacters(in: .whitespacesAndNewlines) else {
            return nil
        }
        func matchSide(_ text: String) -> Int64? {
            guard !text.isEmpty else { return nil }
            return resolveAccountId(
                clause: text, accountHint: extractCardLast4(text), currency: currency,
                aliases: aliases, accounts: accounts, allowFallback: false
            )
        }
        let fromId = matchSide(fromPart)
        let toId = matchSide(toPart)
        if toId == nil && fromPart.isEmpty && clause.contains("给") { return nil }
        return (fromId, accounts.first { $0.id == toId && $0.id != fromId })
    }

    public static func extractCardLast4(_ text: String) -> String {
        guard let match = firstMatch(cardLast4Regex, in: text),
              let digits = groupString(match, at: 1, in: text) else {
            return ""
        }
        return digits
    }

    private static func resolveAccountId(
        clause: String,
        accountHint: String,
        currency: String,
        aliases: [AccountAliasDto],
        accounts: [AccountDto],
        allowFallback: Bool = true
    ) -> Int64? {
        guard !accounts.isEmpty else { return nil }
        if let direct = findDirectAccountMatch(text: clause, accounts: accounts) {
            return direct.id
        }
        if !accountHint.isEmpty, let byHint = accounts.first(where: { $0.name.contains(accountHint) }) {
            return byHint.id
        }

        let activeIds = Set(accounts.map(\.id))
        let sortedAliases = aliases
            .filter { $0.enabled && activeIds.contains($0.accountId) }
            .sorted { lhs, rhs in
                if lhs.priority != rhs.priority { return lhs.priority > rhs.priority }
                return lhs.id < rhs.id
            }

        // 优先匹配显式尾号别名，避免被泛化关键词（如“储蓄卡”“信用卡”）抢先吞掉
        if !accountHint.isEmpty {
            for alias in sortedAliases where alias.matchType.uppercased() == AliasMatchType.CARD_LAST4 {
                let pattern = alias.pattern.trimmingCharacters(in: .whitespacesAndNewlines)
                if !pattern.isEmpty && accountHint.caseInsensitiveCompare(pattern) == .orderedSame {
                    return alias.accountId
                }
            }
        }
        for alias in sortedAliases {
            let pattern = alias.pattern.trimmingCharacters(in: .whitespacesAndNewlines)
            guard !pattern.isEmpty else { continue }
            switch alias.matchType.uppercased() {
            case AliasMatchType.REGEX:
                if let regex = try? NSRegularExpression(pattern: pattern, options: .caseInsensitive),
                   firstMatch(regex, in: clause) != nil {
                    return alias.accountId
                }
            case AliasMatchType.KEYWORD:
                if clause.localizedCaseInsensitiveContains(pattern) {
                    return alias.accountId
                }
            default:
                break
            }
        }

        let common = accounts.filter { matchesCommonAccountKeyword(text: clause, account: $0) }
        if !common.isEmpty && (allowFallback || common.count == 1) { return common.first?.id }
        guard allowFallback else { return nil }

        let upperCur = CurrencyCatalog.normalizeAlias(currency)
        let sameCur = accounts.filter { $0.currencyCode.uppercased() == upperCur }
        if !sameCur.isEmpty {
            if upperCur != CurrencyCatalog.defaultBaseCurrency {
                return (sameCur.first { $0.groupType == AccountGroup.FOREIGN } ?? sameCur.first)?.id
            }
            let lower = clause.lowercased()
            if lower.contains("信用卡") || lower.contains("贷记卡") {
                if let credit = sameCur.first(where: { $0.groupType == AccountGroup.CREDIT }) {
                    return credit.id
                }
            }
            if !accountHint.isEmpty || lower.contains("银行") || lower.contains("储蓄卡") ||
                lower.contains("借记卡") || lower.contains("尾号") || lower.contains("刷卡") {
                if let debit = sameCur.first(where: { $0.groupType == AccountGroup.DEBIT }) {
                    return debit.id
                }
            }
            return (sameCur.first { $0.groupType == AccountGroup.WALLET || $0.groupType == AccountGroup.DEBIT } ?? sameCur.first)?.id
        }
        return accounts.first?.id
    }

    private static func findDirectAccountMatch(text: String, accounts: [AccountDto]) -> AccountDto? {
        let sorted = accounts.sorted { $0.name.count > $1.name.count }
        for acc in sorted where acc.name.count >= 2 {
            if text.localizedCaseInsensitiveContains(acc.name) {
                return acc
            }
        }
        return nil
    }

    private static func matchesCommonAccountKeyword(text: String, account: AccountDto) -> Bool {
        let lowerText = text.lowercased()
        let lowerName = account.name.lowercased()
        if lowerText.contains("微信") && lowerName.contains("微信") { return true }
        if (lowerText.contains("支付宝") || lowerText.contains("花呗") || lowerText.contains("余额宝")) && lowerName.contains("支付宝") { return true }
        if (lowerText.contains("公交卡") || lowerText.contains("交通卡")) && (lowerName.contains("公交") || lowerName.contains("交通卡")) { return true }
        if (lowerText.contains("信用卡") || lowerText.contains("贷记卡")) && (account.groupType == AccountGroup.CREDIT || lowerName.contains("信用卡")) { return true }
        if (lowerText.contains("储蓄卡") || lowerText.contains("借记卡") || lowerText.contains("工资卡")) &&
            (account.groupType == AccountGroup.DEBIT || lowerName.contains("储蓄卡")) { return true }
        if lowerText.contains("现金") && lowerName.contains("现金") { return true }
        if (lowerText.contains("美元账户") || lowerText.contains("美金账户")) && account.currencyCode.uppercased() == "USD" { return true }
        if lowerText.contains("欧元账户") && account.currencyCode.uppercased() == "EUR" { return true }
        if lowerText.contains("英镑账户") && account.currencyCode.uppercased() == "GBP" { return true }
        return false
    }

    private static func resolveCategory(
        type: String,
        merchant: String,
        fullText: String,
        defaultName: String,
        categories: [CategoryDto]
    ) -> CategoryDto? {
        guard !categories.isEmpty else { return nil }
        if let inferred = inferCategory(type: type, merchant: merchant, fullText: fullText, categories: categories) {
            return inferred
        }
        let pool = categories.filter { $0.type.caseInsensitiveCompare(type) == .orderedSame }
        return PresetCatalog.exactMatch(defaultName, in: pool)
    }

    private static func extractCleanMerchant(
        clause: String,
        matchedAmountToken: String,
        txType: String,
        transferTargetName: String
    ) -> String {
        if txType == TransactionType.TRANSFER {
            if let match = firstMatch(transferPersonRegex, in: clause),
               let person = groupString(match, at: 1, in: clause)?.trimmingCharacters(in: .whitespacesAndNewlines),
               !person.isEmpty {
                return String(person.prefix(32))
            }
            if !transferTargetName.isEmpty {
                return String("转入\(transferTargetName)".prefix(32))
            }
        }

        // 优先命中银行短信/账单中的显式商户格式（如“支出(星巴克)”“在美团消费”“商户：xxx”）
        for regex in smsMerchantExtractRegexes {
            if let match = firstMatch(regex, in: clause),
               let extracted = groupString(match, at: 1, in: clause)?
                .trimmingCharacters(in: CharacterSet(charactersIn: " ，,。；;：:()（）")),
               !extracted.isEmpty,
               extracted.count <= 32 {
                return String(extracted.prefix(36))
            }
        }

        var s = clause
        if !matchedAmountToken.isEmpty {
            s = s.replacingOccurrences(of: matchedAmountToken, with: " ")
        }
        s = replaceRegex(smsSignatureRegex, in: s, withTemplate: " ")
        s = replaceRegex(cardLast4StripRegex, in: s, withTemplate: " ")
        s = replaceRegex(explicitDateRegex, in: s, withTemplate: " ")
        s = replaceRegex(explicitClockRegex, in: s, withTemplate: " ")
        s = replaceRegex(relativeDateRegex, in: s, withTemplate: " ")
        s = replaceRegex(timePeriodRegex, in: s, withTemplate: " ")
        s = replaceRegex(paymentAccountNoiseRegex, in: s, withTemplate: " ")
        s = replaceRegex(smsPhraseNoiseRegex, in: s, withTemplate: " ")
        s = replaceRegex(whitespaceRunRegex, in: s, withTemplate: " ")
        s = s.trimmingCharacters(in: CharacterSet(charactersIn: " ，,。；;：:()（）"))
        s = replaceRegex(leadingActionRegex, in: s, withTemplate: "")
        s = replaceRegex(trailingActionRegex, in: s, withTemplate: "")
        s = replaceRegex(whitespaceRunRegex, in: s, withTemplate: " ")
        s = s.trimmingCharacters(in: CharacterSet(charactersIn: " ，,。；;：:()（）"))
        return String(s.prefix(36))
    }

    private static func cleanOfflineNote(
        clause: String,
        merchant: String,
        matchedAmountToken: String
    ) -> String {
        var s = stripBalanceClauses(clause)
        s = replaceRegex(urlRegex, in: s, withTemplate: " ")
        s = replaceRegex(smsBoilerplateTailRegex, in: s, withTemplate: " ")
        s = replaceRegex(smsSignatureRegex, in: s, withTemplate: " ")
        s = replaceRegex(explicitDateRegex, in: s, withTemplate: " ")
        s = replaceRegex(explicitClockRegex, in: s, withTemplate: " ")
        s = replaceRegex(cardLast4StripRegex, in: s, withTemplate: " ")
        if !matchedAmountToken.isEmpty {
            s = s.replacingOccurrences(of: matchedAmountToken, with: " ")
        }
        s = replaceRegex(whitespaceRunRegex, in: s, withTemplate: " ")
        s = s.trimmingCharacters(in: CharacterSet(charactersIn: " ，,。；;：:-—()（）"))
        s = replaceRegex(trailingActionRegex, in: s, withTemplate: "")
        s = s.trimmingCharacters(in: CharacterSet(charactersIn: " ，,。；;：:-—()（）"))

        if s.isEmpty {
            if !merchant.isEmpty {
                return String(merchant.prefix(80))
            }
            return String(clause.trimmingCharacters(in: .whitespacesAndNewlines).prefix(80))
        }
        return String(s.prefix(80))
    }

    /// 离线自动标签推断（与 Android `12933f0` 对齐：11 大电商平台 + 通勤/差旅/线下/跨境，严禁输出已废弃标签，12306/高铁/火车归差旅）。
    public static func inferAutoTags(
        text: String,
        merchant: String = "",
        categoryName: String = "",
        currency: String = CurrencyCatalog.defaultBaseCurrency
    ) -> String {
        let rawMerchant = merchant.trimmingCharacters(in: .whitespacesAndNewlines)
        let rawText = text.trimmingCharacters(in: .whitespacesAndNewlines)
        let cat = PresetCatalog.canonicalName(
            categoryName.trimmingCharacters(in: .whitespacesAndNewlines),
            type: TransactionType.EXPENSE
        )
        let normalizedCur = CurrencyCatalog.normalizeAlias(currency)
        var tags: [String] = []

        let shoppingPlatformTag = resolveShoppingPlatformTag(merchant: rawMerchant, fullText: rawText)
        let isTravel = isBusinessTripScene(merchant: rawMerchant, fullText: rawText, categoryName: cat)
        let isCommute = !isTravel && isCommuteScene(
            merchant: rawMerchant,
            fullText: rawText,
            categoryName: cat,
            shoppingPlatformTag: shoppingPlatformTag
        )

        if isCommute {
            tags.append("通勤")
        }
        if let shoppingPlatformTag {
            tags.append(shoppingPlatformTag)
        }
        if isTravel {
            tags.append("差旅")
        }
        if shoppingPlatformTag == nil && !isCommute && !isTravel {
            let combinedLower = "\(rawMerchant) \(rawText)".lowercased()
            if offlineSceneKeywords.contains(where: { combinedLower.contains($0) }) {
                tags.append("线下")
            }
        }
        if !normalizedCur.isEmpty && normalizedCur != CurrencyCatalog.defaultBaseCurrency {
            tags.append("跨境")
        }
        return TagTextCodec.format(tags)
    }

    private static func resolveShoppingPlatformTag(merchant: String, fullText: String) -> String? {
        let merchantLower = merchant.lowercased()
        if !merchantLower.isEmpty, let matched = matchShoppingPlatform(in: merchantLower) {
            return matched
        }
        let fullTextLower = fullText.lowercased()
        if !fullTextLower.isEmpty, let matched = matchShoppingPlatform(in: fullTextLower) {
            return matched
        }
        return nil
    }

    private static func matchShoppingPlatform(in lower: String) -> String? {
        if lower.contains("拼多多") || lower.contains("多多买菜") || lower.contains("寻梦") ||
            lower.contains("pinduoduo") || firstMatch(pddWordRegex, in: lower) != nil {
            return "拼多多"
        }
        if lower.contains("淘宝") || lower.contains("天猫") || lower.contains("闲鱼") ||
            lower.contains("taobao") || lower.contains("tmall") || lower.contains("idlefish") {
            return "淘宝"
        }
        if lower.contains("京东") || lower.contains("京喜") || lower.contains("网银在线") ||
            lower.contains("jingdong") || firstMatch(jdWordRegex, in: lower) != nil {
            return "京东"
        }
        if lower.contains("美团") || lower.contains("大众点评") || lower.contains("三快在线") ||
            lower.contains("meituan") || lower.contains("dianping") {
            return "美团"
        }
        if lower.contains("饿了么") || lower.contains("拉扎斯") || firstMatch(elemeWordRegex, in: lower) != nil {
            return "饿了么"
        }
        if lower.contains("抖音") || lower.contains("合众易宝") || firstMatch(douyinWordRegex, in: lower) != nil {
            return "抖音"
        }
        if lower.contains("小红书") || lower.contains("行吟信息") || firstMatch(xhsWordRegex, in: lower) != nil {
            return "小红书"
        }
        if lower.contains("得物") || lower.contains("识装") ||
            firstMatch(duappWordRegex, in: lower) != nil || firstMatch(dewuDuAliasRegex, in: lower) != nil {
            return "得物"
        }
        if lower.contains("唯品会") || lower.contains("唯品") || firstMatch(vipshopWordRegex, in: lower) != nil {
            return "唯品会"
        }
        if lower.contains("盒马") || firstMatch(freshippoWordRegex, in: lower) != nil {
            return "盒马"
        }
        if lower.contains("山姆") || lower.contains("sam's club") || firstMatch(samsclubWordRegex, in: lower) != nil {
            return "山姆"
        }
        return nil
    }

    private static func isCommuteScene(
        merchant: String,
        fullText: String,
        categoryName: String,
        shoppingPlatformTag: String?
    ) -> Bool {
        if categoryName == "高铁火车" || categoryName == "停车路费" || categoryName == "停车过路" { return false }

        let rawCombined = "\(merchant) \(fullText)"
        let rawLower = rawCombined.lowercased()
        let hasFalsePositiveNoise = firstMatch(transitAddressOrMerchNoiseRegex, in: rawCombined) != nil
        let hasShoppingItemNoise = commuteNonRideItemModifiers.contains(where: { rawLower.contains($0) })

        let cleanMerchant = replaceRegex(transitAddressOrMerchNoiseRegex, in: merchant, withTemplate: " ")
            .lowercased().trimmingCharacters(in: .whitespacesAndNewlines)
        let cleanFullText = replaceRegex(transitAddressOrMerchNoiseRegex, in: fullText, withTemplate: " ")
            .lowercased().trimmingCharacters(in: .whitespacesAndNewlines)
        let cleanCombined = "\(cleanMerchant) \(cleanFullText)".trimmingCharacters(in: .whitespacesAndNewlines)

        // 12306 / 高铁 / 火车明确归入差旅，不打通勤标签
        if !hasShoppingItemNoise && railTravelKeywords.contains(where: { cleanCombined.contains($0) }) {
            return false
        }

        let hasExplicitOperatorOrFare = !hasShoppingItemNoise && (
            transitCardNames.contains(where: { cleanCombined.contains($0.lowercased()) }) ||
            commuteExplicitPhrases.contains(where: { cleanCombined.contains($0) }) ||
            commuteMerchantKeywords.contains(where: { cleanMerchant.contains($0) })
        )
        if hasExplicitOperatorOrFare {
            return true
        }

        let isGoodsEcommerce = shoppingPlatformTag != nil && shoppingPlatformTag != "美团" && shoppingPlatformTag != "饿了么"
        if !isGoodsEcommerce && !hasShoppingItemNoise && (
            cleanCombined.contains("地铁") ||
            cleanCombined.contains("公交") ||
            cleanCombined.contains("轻轨") ||
            cleanCombined.contains("轨道交通")
        ) {
            return true
        }

        return commuteTagCategories.contains(categoryName) && !hasFalsePositiveNoise && !hasShoppingItemNoise
    }

    private static func isBusinessTripScene(
        merchant: String,
        fullText: String,
        categoryName: String
    ) -> Bool {
        let rawCombined = "\(merchant) \(fullText)"
        let rawLower = rawCombined.lowercased()
        let hasTravelNoise = firstMatch(travelAddressOrMerchNoiseRegex, in: rawCombined) != nil
        let hasTransitNoise = firstMatch(transitAddressOrMerchNoiseRegex, in: rawCombined) != nil
        let hasItemNoise = travelNonBookingItemModifiers.contains(where: { rawLower.contains($0) }) ||
            commuteNonRideItemModifiers.contains(where: { rawLower.contains($0) })

        var cleanMerchant = replaceRegex(travelAddressOrMerchNoiseRegex, in: merchant, withTemplate: " ")
        cleanMerchant = replaceRegex(transitAddressOrMerchNoiseRegex, in: cleanMerchant, withTemplate: " ")
            .lowercased().trimmingCharacters(in: .whitespacesAndNewlines)
        var cleanFullText = replaceRegex(travelAddressOrMerchNoiseRegex, in: fullText, withTemplate: " ")
        cleanFullText = replaceRegex(transitAddressOrMerchNoiseRegex, in: cleanFullText, withTemplate: " ")
            .lowercased().trimmingCharacters(in: .whitespacesAndNewlines)
        let cleanCombined = "\(cleanMerchant) \(cleanFullText)".trimmingCharacters(in: .whitespacesAndNewlines)

        let hasRailCue = !hasItemNoise && railTravelKeywords.contains(where: { cleanCombined.contains($0) })
        let hasExplicitBrand = travelBookingBrands.contains(where: { cleanCombined.contains($0) })
        let hasExplicitBookingPhrase = travelExplicitPhrases.contains(where: { cleanCombined.contains($0) })
        let hasMerchantTravelCue = !hasItemNoise && travelMerchantKeywords.contains(where: { cleanMerchant.contains($0) })
        let hasHotelNonShoppingCue = !travelNonBookingItemModifiers.contains(where: { cleanCombined.contains($0) }) &&
            (cleanCombined.contains("酒店") || cleanCombined.contains("民宿") || cleanCombined.contains("宾馆"))
        let hasFlightNonShoppingCue = !travelNonBookingItemModifiers.contains(where: { cleanCombined.contains($0) }) &&
            (cleanCombined.contains("机票") || cleanCombined.contains("航空"))

        if hasRailCue || hasExplicitBrand || hasExplicitBookingPhrase || hasMerchantTravelCue ||
            hasHotelNonShoppingCue || hasFlightNonShoppingCue {
            return true
        }

        let isTravelCategory = travelTagCategories.contains(categoryName) ||
            categoryName.contains("差旅") ||
            categoryName.contains("住宿") ||
            categoryName.contains("旅行")
        return isTravelCategory && !hasTravelNoise && !hasTransitNoise && !hasItemNoise
    }

    // MARK: - Receipt OCR Parsing Helpers

    private static func extractReceiptPrimaryAmount(
        lines: [String],
        sanitizedText: String,
        originalText: String
    ) -> (amountMicros: Int64, currency: String, hasExplicitCue: Bool, isPositiveSigned: Bool)? {
        if let refund = settledRefundAmount(sanitizedText) {
            return (refund.amountMicros, refund.currency, true, true)
        }
        // 1. 优先提取显式“实付/合计/总计/支付金额”标签后的金额（取最后一次出现，避开明细项）
        let labeledMatches = allMatches(receiptLabeledAmountRegex, in: sanitizedText)
        for match in labeledMatches.reversed() {
            let sign1 = groupString(match, at: 1, in: sanitizedText) ?? ""
            let prefixCur = groupString(match, at: 2, in: sanitizedText) ?? ""
            let sign2 = groupString(match, at: 3, in: sanitizedText) ?? ""
            let numStr = groupString(match, at: 4, in: sanitizedText) ?? ""
            let suffixCur = groupString(match, at: 5, in: sanitizedText) ?? ""
            if let micros = MoneyAmount.parseToMicros(numStr), micros > 0 {
                let rawCur = !prefixCur.isEmpty ? prefixCur : suffixCur
                let currency = rawCur.isEmpty
                    ? CurrencyCatalog.detectCurrency(from: originalText)
                    : normalizeCurrencyToken(rawCur)
                let sign = !sign1.isEmpty ? sign1 : sign2
                return (micros, currency, true, sign == "+" || sign == "＋")
            }
        }

        // 2. 其次匹配微信/支付宝/Apple Wallet 顶部独立的带正负号或币种小数金额行（如 -38.00 / ¥38.00）
        for line in lines {
            let cleanLine = stripBalanceClauses(line).trimmingCharacters(in: .whitespacesAndNewlines)
            if cleanLine.isEmpty { continue }
            if let match = firstMatch(receiptStandaloneAmountLineRegex, in: cleanLine) {
                let sign1 = groupString(match, at: 1, in: cleanLine) ?? ""
                let prefixCur = groupString(match, at: 2, in: cleanLine) ?? ""
                let sign2 = groupString(match, at: 3, in: cleanLine) ?? ""
                let numStr = groupString(match, at: 4, in: cleanLine) ?? ""
                let suffixCur = groupString(match, at: 5, in: cleanLine) ?? ""
                if let micros = MoneyAmount.parseToMicros(numStr), micros > 0 {
                    let rawCur = !prefixCur.isEmpty ? prefixCur : suffixCur
                    let currency = rawCur.isEmpty
                        ? CurrencyCatalog.detectCurrency(from: originalText)
                        : normalizeCurrencyToken(rawCur)
                    let sign = !sign1.isEmpty ? sign1 : sign2
                    let explicitCue = !sign.isEmpty || !rawCur.isEmpty
                    return (micros, currency, explicitCue, sign == "+" || sign == "＋")
                }
            }
        }

        // 3. 兜底使用通用金额提取
        if let fallback = extractAmountAndCurrency(strippedText: sanitizedText, originalText: originalText) {
            let hasCurSymbol = fallback.matchedToken.contains("¥") || fallback.matchedToken.contains("￥") ||
                fallback.matchedToken.contains("$") || fallback.matchedToken.contains("元") ||
                fallback.currency != CurrencyCatalog.defaultBaseCurrency
            return (fallback.amountMicros, fallback.currency, hasCurSymbol, false)
        }
        return nil
    }

    private static func extractReceiptMerchant(from lines: [String]) -> String {
        for line in lines {
            if let match = firstMatch(receiptMerchantLabelRegex, in: line),
               let value = groupString(match, at: 1, in: line)?
                .trimmingCharacters(in: CharacterSet(charactersIn: " ：:，,。")),
               !value.isEmpty {
                return String(value.prefix(36))
            }
        }
        for line in lines {
            let trimmed = line.trimmingCharacters(in: .whitespacesAndNewlines)
            let lower = trimmed.lowercased()
            if trimmed.count < 2 || trimmed.count > 40 { continue }
            if receiptGenericHeaderLines.contains(lower) { continue }
            if firstMatch(receiptStandaloneAmountLineRegex, in: trimmed) != nil { continue }
            if firstMatch(explicitClockRegex, in: trimmed) != nil && trimmed.count <= 8 { continue }
            if lower.hasPrefix("当前状态") || lower.hasPrefix("支付时间") || lower.hasPrefix("创建时间") ||
                lower.hasPrefix("支付方式") || lower.hasPrefix("付款方式") || lower.hasPrefix("交易单号") ||
                lower.hasPrefix("商户单号") || lower.hasPrefix("订单号") || lower.hasPrefix("商品说明") ||
                lower.hasPrefix("实付") || lower.hasPrefix("合计") || lower.hasPrefix("总计") {
                continue
            }
            return String(trimmed.prefix(36))
        }
        return ""
    }

    private static func extractReceiptNote(from lines: [String], merchant: String) -> String {
        for line in lines {
            if let match = firstMatch(receiptNoteLabelRegex, in: line),
               let value = groupString(match, at: 1, in: line)?
                .trimmingCharacters(in: CharacterSet(charactersIn: " ：:，,。")),
               !value.isEmpty {
                return String(value.prefix(80))
            }
        }
        return String(merchant.prefix(80))
    }

    private static func extractReceiptTimestamp(
        from text: String,
        fallbackMillis: Int64,
        timeZone: TimeZone
    ) -> Int64 {
        guard let match = firstMatch(receiptDateTimeRegex, in: text),
              let yStr = groupString(match, at: 1, in: text),
              let mStr = groupString(match, at: 2, in: text),
              let dStr = groupString(match, at: 3, in: text),
              let year = Int(yStr), let month = Int(mStr), let day = Int(dStr),
              (2000...2100).contains(year), (1...12).contains(month), (1...31).contains(day) else {
            return fallbackMillis
        }
        var cal = Calendar(identifier: .gregorian)
        cal.timeZone = timeZone
        var comps = DateComponents()
        comps.year = year
        comps.month = month
        comps.day = day
        if let hStr = groupString(match, at: 4, in: text),
           let minStr = groupString(match, at: 5, in: text),
           let hour = Int(hStr), let minute = Int(minStr),
           (0...23).contains(hour), (0...59).contains(minute) {
            comps.hour = hour
            comps.minute = minute
            comps.second = Int(groupString(match, at: 6, in: text) ?? "") ?? 0
        } else {
            let fb = Date(timeIntervalSince1970: Double(fallbackMillis) / 1000.0)
            let fbComps = cal.dateComponents([.hour, .minute, .second], from: fb)
            comps.hour = fbComps.hour
            comps.minute = fbComps.minute
            comps.second = fbComps.second
        }
        guard let date = cal.date(from: comps) else { return fallbackMillis }
        return Int64((date.timeIntervalSince1970 * 1000.0).rounded())
    }

    // MARK: - NSRegularExpression Utilities

    private static func splitRegex(_ regex: NSRegularExpression, text: String) -> [String] {
        let nsRange = NSRange(text.startIndex..., in: text)
        let matches = regex.matches(in: text, range: nsRange)
        if matches.isEmpty { return [text] }
        var pieces: [String] = []
        var cursor = text.startIndex
        for match in matches {
            guard let range = Range(match.range, in: text) else { continue }
            pieces.append(String(text[cursor..<range.lowerBound]))
            cursor = range.upperBound
        }
        pieces.append(String(text[cursor..<text.endIndex]))
        return pieces
    }

    private static func replaceRegex(_ regex: NSRegularExpression, in text: String, withTemplate template: String) -> String {
        let range = NSRange(text.startIndex..., in: text)
        return regex.stringByReplacingMatches(in: text, range: range, withTemplate: template)
    }

    private static func firstMatch(_ regex: NSRegularExpression, in text: String) -> NSTextCheckingResult? {
        regex.firstMatch(in: text, range: NSRange(text.startIndex..., in: text))
    }

    private static func allMatches(_ regex: NSRegularExpression, in text: String) -> [NSTextCheckingResult] {
        regex.matches(in: text, range: NSRange(text.startIndex..., in: text))
    }

    private static func groupString(_ match: NSTextCheckingResult, at index: Int, in text: String) -> String? {
        guard index < match.numberOfRanges else { return nil }
        let nsRange = match.range(at: index)
        guard nsRange.location != NSNotFound, let range = Range(nsRange, in: text) else { return nil }
        return String(text[range])
    }
}

// MARK: - OpenAI-Compatible LLM + Vision Bill Service

public enum LlmServiceError: LocalizedError {
    case emptyBaseUrl
    case invalidEndpoint(String)
    case missingApiKey
    case emptyImageData
    case httpError(Int, String)
    case invalidResponse(String)

    public var errorDescription: String? {
        switch self {
        case .emptyBaseUrl:
            return "LLM Base URL 不能为空"
        case .invalidEndpoint(let raw):
            return "LLM 接口地址格式无效：\(raw)"
        case .missingApiKey:
            return "请先配置 LLM API Key"
        case .emptyImageData:
            return "图片数据不能为空"
        case .httpError(let code, let detail):
            return "HTTP \(code): \(detail)"
        case .invalidResponse(let detail):
            return detail
        }
    }
}

/// OpenAI 兼容 `/chat/completions` 智能记账与 Vision 小票识图客户端（与 Android `LlmBillParser.kt` 协议对齐）。
public final class LlmBillService: Sendable {
    private let session: URLSession

    public init(session: URLSession = .shared) {
        self.session = session
    }

    /// 优先调用大模型拆单，若未启用或请求失败则自动回退本地 `SmartTextBillParser`（无 API Key 也能用）。
    public func parseSmartInput(
        text: String,
        settings: AppSettings,
        accounts: [AccountDto],
        categories: [CategoryDto],
        aliases: [AccountAliasDto] = [],
        nowMillis: Int64 = currentEpochMillis()
    ) async -> [ParsedBillDraft] {
        let cleaned = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !cleaned.isEmpty, !SmartTextBillParser.isNoise(cleaned) else { return [] }

        if settings.llmEnabled && Self.hasUsableLlmConfig(settings) {
            if let aiDrafts = try? await parseNaturalLanguageBatch(
                text: cleaned,
                settings: settings,
                accounts: accounts,
                categories: categories,
                aliases: aliases,
                nowMillis: nowMillis
            ), !aiDrafts.isEmpty {
                return aiDrafts
            }
        }

        return SmartTextBillParser.parseLocalBatch(
            text: cleaned,
            accounts: accounts,
            categories: categories,
            aliases: aliases,
            nowMillis: nowMillis
        )
    }

    public func testConnection(settings: AppSettings) async throws -> String {
        let endpoint = try Self.buildChatCompletionsURL(from: settings.llmBaseUrl)
        try Self.validateSettings(settings, endpoint: endpoint)

        let model = settings.llmModel.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            ? "gpt-4o-mini"
            : settings.llmModel
        let payload: [String: Any] = [
            "model": model,
            "temperature": 0.0,
            "max_tokens": 16,
            "messages": [
                ["role": "user", "content": "Reply with OK only."]
            ]
        ]
        let responseData = try await executeChatRequest(endpoint: endpoint, apiKey: settings.llmApiKey, payload: payload)
        let reply = try Self.extractAssistantContent(from: responseData)
            .trimmingCharacters(in: .whitespacesAndNewlines)
        return "连接成功 (\(model)): \(reply.isEmpty ? "OK" : String(reply.prefix(60)))"
    }

    public func parseNaturalLanguageBatch(
        text: String,
        settings: AppSettings,
        accounts: [AccountDto],
        categories: [CategoryDto],
        aliases: [AccountAliasDto] = [],
        nowMillis: Int64 = currentEpochMillis()
    ) async throws -> [ParsedBillDraft] {
        let cleaned = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !cleaned.isEmpty else { return [] }

        let endpoint = try Self.buildChatCompletionsURL(from: settings.llmBaseUrl)
        try Self.validateSettings(settings, endpoint: endpoint)

        let model = settings.llmModel.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            ? "gpt-4o-mini"
            : settings.llmModel
        let systemPrompt = Self.buildBatchSystemPrompt(accounts: accounts, categories: categories, aliases: aliases)
        let userPrompt = "请将以下口语或文本拆解为记账明细 JSON 数组：\n\(cleaned)"

        let payload: [String: Any] = [
            "model": model,
            "temperature": 0.1,
            "messages": [
                ["role": "system", "content": systemPrompt],
                ["role": "user", "content": userPrompt]
            ]
        ]

        let responseData = try await executeChatRequest(endpoint: endpoint, apiKey: settings.llmApiKey, payload: payload)
        let content = try Self.extractAssistantContent(from: responseData)
        return try Self.extractBatchDrafts(
            fromContent: content,
            nowMillis: nowMillis,
            accounts: accounts,
            categories: categories,
            aliases: aliases
        )
    }

    /// 多模态 Vision 小票/支付截图识图记账（OpenAI Chat Completions `image_url` Base64 Data URI 格式）。
    public func parseReceiptImage(
        imageData: Data,
        mimeType: String = "image/jpeg",
        settings: AppSettings,
        accounts: [AccountDto],
        categories: [CategoryDto],
        aliases: [AccountAliasDto] = [],
        nowMillis: Int64 = currentEpochMillis()
    ) async throws -> ParsedBillDraft? {
        guard !imageData.isEmpty else {
            throw LlmServiceError.emptyImageData
        }
        let cleanMime = mimeType.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? "image/jpeg" : mimeType.trimmingCharacters(in: .whitespacesAndNewlines)
        let endpoint = try Self.buildChatCompletionsURL(from: settings.llmBaseUrl)
        try Self.validateSettings(settings, endpoint: endpoint)

        let model = settings.llmModel.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            ? "gpt-4o-mini"
            : settings.llmModel
        let base64 = imageData.base64EncodedString()
        let systemPrompt = Self.buildVisionSystemPrompt(accounts: accounts, categories: categories, aliases: aliases)

        let userContentParts: [[String: Any]] = [
            [
                "type": "text",
                "text": "请识别这张小票、购物收据或支付凭证图片中的真实交易信息，若无法识别或非账单请返回 {\"isTransaction\": false}："
            ],
            [
                "type": "image_url",
                "image_url": [
                    "url": "data:\(cleanMime);base64,\(base64)"
                ]
            ]
        ]
        let messages: [[String: Any]] = [
            ["role": "system", "content": systemPrompt],
            ["role": "user", "content": userContentParts]
        ]
        let payload: [String: Any] = [
            "model": model,
            "temperature": 0.1,
            "messages": messages
        ]

        let responseData = try await executeChatRequest(endpoint: endpoint, apiKey: settings.llmApiKey, payload: payload)
        let content = try Self.extractAssistantContent(from: responseData)
        return try Self.extractSingleDraft(
            fromContent: content,
            timestamp: nowMillis,
            accounts: accounts,
            categories: categories,
            aliases: aliases,
            parserUsed: "LLM_VISION"
        )
    }

    /// 识图记账统一入口：已配置视觉大模型时优先调用；未配置或调用失败（如纯文本模型/断网）时自动无缝回退本机 Apple Vision OCR + 本地正则解析。
    public func parseReceiptImageWithFallback(
        imageData: Data,
        mimeType: String = "image/jpeg",
        settings: AppSettings,
        accounts: [AccountDto],
        categories: [CategoryDto],
        aliases: [AccountAliasDto] = [],
        nowMillis: Int64 = currentEpochMillis()
    ) async throws -> ParsedBillDraft? {
        guard !imageData.isEmpty else {
            throw LlmServiceError.emptyImageData
        }

        if settings.llmEnabled && Self.hasUsableLlmConfig(settings) {
            do {
                return try await parseReceiptImage(
                    imageData: imageData,
                    mimeType: mimeType,
                    settings: settings,
                    accounts: accounts,
                    categories: categories,
                    aliases: aliases,
                    nowMillis: nowMillis
                )
            } catch {
                // 视觉大模型不可用（例如配置了 DeepSeek 等纯文本模型或断网）时无缝降级至本地 Apple Vision OCR
            }
        }

        let ocrText = try await Self.recognizeTextFromReceiptImage(imageData: imageData)
        return SmartTextBillParser.parseReceiptOcrText(
            ocrText,
            accounts: accounts,
            categories: categories,
            aliases: aliases,
            nowMillis: nowMillis
        )
    }

    /// 使用 iOS 原生 Apple Vision (`VNRecognizeTextRequest`) 在设备本地离线提取图片文字。
    public static func recognizeTextFromReceiptImage(imageData: Data) async throws -> String {
        guard !imageData.isEmpty else {
            throw LlmServiceError.emptyImageData
        }
        #if canImport(Vision) && canImport(UIKit)
        return try await Task.detached(priority: .userInitiated) {
            guard let image = UIImage(data: imageData), let cgImage = image.cgImage else {
                throw LlmServiceError.invalidResponse("无法解码图片数据以执行本地 OCR")
            }
            let orientation = Self.cgImageOrientation(from: image.imageOrientation)
            let request = VNRecognizeTextRequest()
            request.recognitionLevel = .accurate
            request.usesLanguageCorrection = true
            request.recognitionLanguages = ["zh-Hans", "en-US"]

            let handler = VNImageRequestHandler(cgImage: cgImage, orientation: orientation, options: [:])
            try handler.perform([request])
            let observations = request.results ?? []
            return Self.assembleOcrLines(from: observations)
        }.value
        #else
        throw LlmServiceError.invalidResponse("当前平台不支持本地 Vision OCR")
        #endif
    }

    #if canImport(Vision) && canImport(UIKit)
    private static func cgImageOrientation(from orientation: UIImage.Orientation) -> CGImagePropertyOrientation {
        switch orientation {
        case .up: return .up
        case .down: return .down
        case .left: return .left
        case .right: return .right
        case .upMirrored: return .upMirrored
        case .downMirrored: return .downMirrored
        case .leftMirrored: return .leftMirrored
        case .rightMirrored: return .rightMirrored
        @unknown default: return .up
        }
    }

    private static func assembleOcrLines(from observations: [VNRecognizedTextObservation]) -> String {
        struct BoxText {
            let text: String
            let box: CGRect
        }
        let items: [BoxText] = observations.compactMap { obs in
            guard let candidate = obs.topCandidates(1).first?.string
                .trimmingCharacters(in: .whitespacesAndNewlines),
                  !candidate.isEmpty else {
                return nil
            }
            return BoxText(text: candidate, box: obs.boundingBox)
        }
        guard !items.isEmpty else { return "" }

        // Vision 坐标系原点在左下角，按 midY 降序即从上到下，再合并同一水平行的左右文本框
        let sortedByY = items.sorted { $0.box.midY > $1.box.midY }
        var rows: [[BoxText]] = []
        for item in sortedByY {
            if var lastRow = rows.last, let anchor = lastRow.first {
                let tolerance = max(0.015, max(anchor.box.height, item.box.height) * 0.6)
                if abs(item.box.midY - anchor.box.midY) <= tolerance {
                    lastRow.append(item)
                    rows[rows.count - 1] = lastRow
                    continue
                }
            }
            rows.append([item])
        }
        return rows.map { row in
            row.sorted { $0.box.minX < $1.box.minX }
                .map(\.text)
                .joined(separator: " ")
        }.joined(separator: "\n")
    }
    #endif

    // MARK: - Testable Helpers & Parsers

    public static func hasUsableLlmConfig(_ settings: AppSettings) -> Bool {
        let trimmedUrl = settings.llmBaseUrl.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmedUrl.isEmpty else { return false }
        let isLocal = trimmedUrl.contains("127.0.0.1") || trimmedUrl.contains("localhost")
        return !settings.llmApiKey.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty || isLocal
    }

    public static func buildChatCompletionsURL(from baseUrl: String) throws -> URL {
        let trimmed = baseUrl.trimmingCharacters(in: .whitespacesAndNewlines)
            .trimmingCharacters(in: CharacterSet(charactersIn: "/"))
        guard !trimmed.isEmpty else {
            throw LlmServiceError.emptyBaseUrl
        }
        let target = trimmed.lowercased().hasSuffix("/chat/completions")
            ? trimmed
            : "\(trimmed)/chat/completions"
        guard let url = URL(string: target), url.scheme != nil, url.host != nil else {
            throw LlmServiceError.invalidEndpoint(target)
        }
        return url
    }

    public static func extractSingleDraft(
        fromContent rawContent: String,
        timestamp: Int64,
        accounts: [AccountDto],
        categories: [CategoryDto],
        aliases: [AccountAliasDto] = [],
        parserUsed: String = "LLM"
    ) throws -> ParsedBillDraft? {
        guard let snippet = extractBalancedJSON(from: rawContent, open: "{", close: "}"),
              let data = snippet.data(using: .utf8),
              let obj = try JSONSerialization.jsonObject(with: data) as? [String: Any] else {
            throw LlmServiceError.invalidResponse("无法从 LLM 输出中提取 JSON 对象")
        }
        return try parseDraftObject(
            obj,
            defaultTimestamp: timestamp,
            accounts: accounts,
            categories: categories,
            aliases: aliases,
            parserUsed: parserUsed
        )
    }

    public static func extractBatchDrafts(
        fromContent rawContent: String,
        nowMillis: Int64,
        accounts: [AccountDto],
        categories: [CategoryDto],
        aliases: [AccountAliasDto] = []
    ) throws -> [ParsedBillDraft] {
        guard let snippet = extractFirstJSONArrayOrObject(from: rawContent),
              let data = snippet.data(using: .utf8) else {
            throw LlmServiceError.invalidResponse("无法从 LLM 输出中提取 JSON 数组或对象")
        }
        let parsed = try JSONSerialization.jsonObject(with: data)
        let itemObjects: [[String: Any]]
        if let arr = parsed as? [[String: Any]] {
            itemObjects = arr
        } else if let obj = parsed as? [String: Any] {
            if let isTx = boolValue(obj["isTransaction"]), !isTx {
                return []
            }
            if let arr = (obj["items"] ?? obj["bills"] ?? obj["transactions"] ?? obj["records"]) as? [[String: Any]] {
                itemObjects = arr
            } else if obj["amount"] != nil {
                itemObjects = [obj]
            } else {
                itemObjects = []
            }
        } else {
            itemObjects = []
        }

        var drafts: [ParsedBillDraft] = []
        for item in itemObjects {
            let offsetDays = intValue(item["timestampOffsetDays"]) ?? 0
            let ts = resolveRelativeTimestamp(nowMillis: nowMillis, offsetDays: offsetDays)
            if let draft = try parseDraftObject(
                item,
                defaultTimestamp: ts,
                accounts: accounts,
                categories: categories,
                aliases: aliases,
                parserUsed: "LLM_SMART_BATCH"
            ) {
                drafts.append(draft)
            }
        }
        return drafts
    }

    // MARK: - Private Request & JSON Helpers

    private static func validateSettings(_ settings: AppSettings, endpoint: URL) throws {
        let host = (endpoint.host ?? "").lowercased()
        let isLocal = host == "127.0.0.1" || host == "localhost"
        if settings.llmApiKey.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty && !isLocal {
            throw LlmServiceError.missingApiKey
        }
    }

    private func executeChatRequest(endpoint: URL, apiKey: String, payload: [String: Any]) async throws -> Data {
        var request = URLRequest(url: endpoint)
        request.httpMethod = "POST"
        request.timeoutInterval = 45
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        let trimmedKey = apiKey.trimmingCharacters(in: .whitespacesAndNewlines)
        if !trimmedKey.isEmpty {
            request.setValue("Bearer \(trimmedKey)", forHTTPHeaderField: "Authorization")
        }
        request.httpBody = try JSONSerialization.data(withJSONObject: payload)

        let (data, response) = try await session.data(for: request)
        guard let http = response as? HTTPURLResponse else {
            throw LlmServiceError.invalidResponse("无效的 HTTP 响应")
        }
        guard (200...299).contains(http.statusCode) else {
            let detail = Self.extractErrorMessage(from: data)
            throw LlmServiceError.httpError(
                http.statusCode,
                detail.isEmpty ? HTTPURLResponse.localizedString(forStatusCode: http.statusCode) : detail
            )
        }
        guard !data.isEmpty else {
            throw LlmServiceError.invalidResponse("LLM 返回空响应体")
        }
        return data
    }

    private static func extractErrorMessage(from data: Data) -> String {
        if let obj = try? JSONSerialization.jsonObject(with: data) as? [String: Any] {
            if let err = obj["error"] as? [String: Any], let msg = err["message"] as? String {
                return msg
            }
            if let msg = obj["message"] as? String {
                return msg
            }
        }
        return String((String(data: data, encoding: .utf8) ?? "").prefix(180))
    }

    private static func extractAssistantContent(from data: Data) throws -> String {
        guard let root = try JSONSerialization.jsonObject(with: data) as? [String: Any],
              let choices = root["choices"] as? [[String: Any]],
              let first = choices.first,
              let message = first["message"] as? [String: Any],
              let content = message["content"] else {
            throw LlmServiceError.invalidResponse("LLM 响应缺少 choices/message/content")
        }
        if let text = content as? String {
            return text
        }
        if let parts = content as? [[String: Any]] {
            let joined = parts.compactMap { $0["text"] as? String }.joined(separator: "\n")
            if !joined.isEmpty { return joined }
        }
        throw LlmServiceError.invalidResponse("LLM 响应内容为空")
    }

    private static func parseDraftObject(
        _ obj: [String: Any],
        defaultTimestamp: Int64,
        accounts: [AccountDto],
        categories: [CategoryDto],
        aliases: [AccountAliasDto] = [],
        parserUsed: String
    ) throws -> ParsedBillDraft? {
        if let isTx = boolValue(obj["isTransaction"]), !isTx {
            return nil
        }
        let rawType = stringValue(obj["type"])?.uppercased() ?? ""
        let type: String
        switch rawType {
        case TransactionType.INCOME, "收入": type = TransactionType.INCOME
        case TransactionType.TRANSFER, "转账": type = TransactionType.TRANSFER
        default: type = TransactionType.EXPENSE
        }

        guard let amountRaw = stringValue(obj["amount"]),
              let origAmountMicros = MoneyAmount.parseToMicros(amountRaw),
              origAmountMicros > 0 else {
            throw LlmServiceError.invalidResponse("LLM 返回缺失或非法金额")
        }

        let rawCurrency = stringValue(obj["currency"]) ?? ""
        let origCurrency = rawCurrency.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            ? CurrencyCatalog.defaultBaseCurrency
            : CurrencyCatalog.normalizeAlias(rawCurrency)

        let activeAccounts = accounts.filter { !$0.archived }
        let accountPool = activeAccounts.isEmpty ? accounts : activeAccounts
        let accountHint = (stringValue(obj["accountHint"]) ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        let requestedAccountId = int64Value(obj["accountId"])
        let requestedAccountName = (stringValue(obj["accountName"]) ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        let resolvedAccountId = resolveAccountId(
            requestedId: requestedAccountId,
            requestedName: requestedAccountName,
            accountHint: accountHint,
            currency: origCurrency,
            aliases: aliases,
            accounts: accountPool,
            allowFallback: type != TransactionType.TRANSFER
        )
        let toAccountId: Int64?
        if type == TransactionType.TRANSFER {
            toAccountId = resolveAccountId(
                requestedId: int64Value(obj["toAccountId"]),
                requestedName: (stringValue(obj["toAccountName"]) ?? "").trimmingCharacters(in: .whitespacesAndNewlines),
                accountHint: (stringValue(obj["toAccountHint"]) ?? "").trimmingCharacters(in: .whitespacesAndNewlines),
                currency: origCurrency, aliases: aliases, accounts: accountPool, allowFallback: false
            )
        } else {
            toAccountId = nil
        }

        let merchant = (stringValue(obj["merchant"]) ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        let note = (stringValue(obj["note"]) ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        let categoryPool = categories.filter { $0.type.caseInsensitiveCompare(type) == .orderedSame }
        let requestedCatId = int64Value(obj["categoryId"])
        let requestedCatName = (stringValue(obj["categoryName"]) ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        let resolvedCategory: CategoryDto?
        if type == TransactionType.TRANSFER {
            resolvedCategory = nil
        } else {
            resolvedCategory = resolveCategory(
                requestedId: requestedCatId,
                requestedName: requestedCatName,
                type: type,
                merchant: merchant,
                note: note,
                categories: categoryPool
            )
        }

        let confidence = min(1.0, max(0.0, doubleValue(obj["confidence"]) ?? 0.85))
        let dateStr = (stringValue(obj["date"]) ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        let finalTimestamp = dateStr.isEmpty
            ? defaultTimestamp
            : (parseOptionalDateMillis(dateStr, fallbackMillis: defaultTimestamp) ?? defaultTimestamp)

        let llmTags = parseTagsField(obj["tags"] ?? obj["tag"])
        let resolvedCategoryName = resolvedCategory?.name ?? ""
        let autoTags = SmartTextBillParser.inferAutoTags(
            text: "\(merchant) \(note)",
            merchant: merchant,
            categoryName: resolvedCategoryName,
            currency: origCurrency
        )
        let mergedTags = TagTextCodec.merge(llmTags, with: autoTags)

        return ParsedBillDraft(
            type: type,
            origAmountMicros: origAmountMicros,
            origCurrency: origCurrency,
            accountId: resolvedAccountId,
            toAccountId: toAccountId == resolvedAccountId ? nil : toAccountId,
            accountHint: accountHint,
            categoryId: resolvedCategory?.id,
            categoryName: resolvedCategoryName,
            merchant: merchant,
            note: note,
            timestamp: finalTimestamp,
            confidence: confidence,
            parserUsed: parserUsed,
            tags: mergedTags
        )
    }

    private static func parseTagsField(_ raw: Any?) -> String {
        var collected: [String] = []
        if let arr = raw as? [Any] {
            for item in arr {
                if let text = stringValue(item) {
                    let normalized = ExternalBillUrlParser.normalizeTags(text)
                    collected.append(contentsOf: TagTextCodec.parse(normalized))
                }
            }
        } else if let str = stringValue(raw) {
            let normalized = ExternalBillUrlParser.normalizeTags(str)
            collected.append(contentsOf: TagTextCodec.parse(normalized))
        }
        let filtered = collected.filter { !SmartTextBillParser.deprecatedAutoTags.contains($0) }
        return TagTextCodec.format(filtered)
    }

    private static func resolveAccountId(
        requestedId: Int64?,
        requestedName: String,
        accountHint: String,
        currency: String,
        aliases: [AccountAliasDto],
        accounts: [AccountDto],
        allowFallback: Bool
    ) -> Int64? {
        guard !accounts.isEmpty else { return nil }
        if let id = requestedId, accounts.contains(where: { $0.id == id }) { return id }
        if !requestedName.isEmpty {
            if let exact = accounts.first(where: { $0.name.caseInsensitiveCompare(requestedName) == .orderedSame }) { return exact.id }
            if let contains = accounts.first(where: { $0.name.localizedCaseInsensitiveContains(requestedName) }) { return contains.id }
            if let rev = accounts.first(where: { $0.name.count >= 2 && requestedName.localizedCaseInsensitiveContains($0.name) }) { return rev.id }
        }

        let extractedLast4: String = {
            if accountHint.count == 4, accountHint.allSatisfy(\.isNumber) {
                return accountHint
            }
            let fromHint = SmartTextBillParser.extractCardLast4(accountHint)
            if !fromHint.isEmpty { return fromHint }
            return SmartTextBillParser.extractCardLast4(requestedName)
        }()

        if !extractedLast4.isEmpty, let byLast4 = accounts.first(where: { $0.name.contains(extractedLast4) }) {
            return byLast4.id
        }
        if !accountHint.isEmpty, let byHint = accounts.first(where: { $0.name.localizedCaseInsensitiveContains(accountHint) }) {
            return byHint.id
        }

        let activeIds = Set(accounts.map(\.id))
        let sortedAliases = aliases
            .filter { $0.enabled && activeIds.contains($0.accountId) }
            .sorted { lhs, rhs in
                if lhs.priority != rhs.priority { return lhs.priority > rhs.priority }
                return lhs.id < rhs.id
            }

        let probeText = "\(requestedName) \(accountHint)".trimmingCharacters(in: .whitespacesAndNewlines)
        if !extractedLast4.isEmpty {
            for alias in sortedAliases where alias.matchType.uppercased() == AliasMatchType.CARD_LAST4 {
                let pattern = alias.pattern.trimmingCharacters(in: .whitespacesAndNewlines)
                if !pattern.isEmpty && extractedLast4.caseInsensitiveCompare(pattern) == .orderedSame {
                    return alias.accountId
                }
            }
        }
        if !probeText.isEmpty {
            for alias in sortedAliases {
                let pattern = alias.pattern.trimmingCharacters(in: .whitespacesAndNewlines)
                guard !pattern.isEmpty else { continue }
                switch alias.matchType.uppercased() {
                case AliasMatchType.REGEX:
                    if let regex = try? NSRegularExpression(pattern: pattern, options: .caseInsensitive),
                       regex.firstMatch(in: probeText, range: NSRange(probeText.startIndex..., in: probeText)) != nil {
                        return alias.accountId
                    }
                case AliasMatchType.KEYWORD:
                    if probeText.localizedCaseInsensitiveContains(pattern) {
                        return alias.accountId
                    }
                default:
                    break
                }
            }
        }

        guard allowFallback else { return nil }
        if let byCurrency = accounts.first(where: { $0.currencyCode.caseInsensitiveCompare(currency) == .orderedSame }) { return byCurrency.id }
        return accounts.first?.id
    }

    private static func resolveCategory(
        requestedId: Int64?,
        requestedName: String,
        type: String,
        merchant: String,
        note: String,
        categories: [CategoryDto]
    ) -> CategoryDto? {
        guard !categories.isEmpty else { return nil }
        let fallback = type == TransactionType.INCOME ? "其他收入" : "其他支出"
        let byName = PresetCatalog.exactMatch(requestedName, in: categories)
        let selected = categories.first { $0.id == requestedId } ?? byName
        if let selected, selected.name != fallback {
            if selected.parentId == nil && selected.isSystem {
                if let byName, byName.parentId == selected.id { return byName }
                if let child = SmartTextBillParser.inferCategory(
                    type: type, merchant: merchant, fullText: note, categories: categories
                ), child.parentId == selected.id { return child }
            }
            return selected
        }
        return SmartTextBillParser.inferCategory(type: type, merchant: merchant, fullText: note, categories: categories)
            ?? PresetCatalog.bestMatch([requestedName], in: categories)
            ?? PresetCatalog.exactMatch(fallback, in: categories)
    }

    private static func stripCodeFence(_ raw: String) -> String {
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        guard let regex = try? NSRegularExpression(pattern: #"```(?:json)?\s*([\s\S]*?)```"#, options: .caseInsensitive),
              let match = regex.firstMatch(in: trimmed, range: NSRange(trimmed.startIndex..., in: trimmed)),
              match.numberOfRanges > 1,
              let range = Range(match.range(at: 1), in: trimmed) else {
            return trimmed
        }
        return String(trimmed[range]).trimmingCharacters(in: .whitespacesAndNewlines)
    }

    private static func extractFirstJSONArrayOrObject(from raw: String) -> String? {
        let stripped = stripCodeFence(raw)
        let firstBracket = stripped.firstIndex(of: "[")
        let firstBrace = stripped.firstIndex(of: "{")
        if let b = firstBracket, firstBrace == nil || b < firstBrace! {
            return extractBalancedJSON(from: stripped, open: "[", close: "]")
                ?? extractBalancedJSON(from: stripped, open: "{", close: "}")
        }
        if firstBrace != nil {
            return extractBalancedJSON(from: stripped, open: "{", close: "}")
                ?? extractBalancedJSON(from: stripped, open: "[", close: "]")
        }
        return nil
    }

    private static func extractBalancedJSON(from raw: String, open: Character, close: Character) -> String? {
        let stripped = stripCodeFence(raw)
        var startIndex: String.Index?
        var depth = 0
        var inString = false
        var escaped = false

        var idx = stripped.startIndex
        while idx < stripped.endIndex {
            let ch = stripped[idx]
            if escaped {
                escaped = false
            } else if ch == "\\" && inString {
                escaped = true
            } else if ch == "\"" {
                inString.toggle()
            } else if !inString {
                if ch == open {
                    if depth == 0 { startIndex = idx }
                    depth += 1
                } else if ch == close && depth > 0 {
                    depth -= 1
                    if depth == 0, let start = startIndex {
                        return String(stripped[start...idx])
                    }
                }
            }
            idx = stripped.index(after: idx)
        }
        return nil
    }

    private static func formatContext(
        accounts: [AccountDto],
        categories: [CategoryDto],
        aliases: [AccountAliasDto] = []
    ) -> (String, String, String) {
        let active = accounts.filter { !$0.archived }
        let usable = active.isEmpty ? accounts : active
        let accById = Dictionary(uniqueKeysWithValues: usable.map { ($0.id, $0.name) })
        let accList = usable.map {
            "- id=\($0.id), name=\"\($0.name)\", currency=\($0.currencyCode), group=\($0.groupType)"
        }.joined(separator: "\n")
        let catList = categories.map {
            "- id=\($0.id), name=\"\(PresetCatalog.path(for: $0, in: categories))\", type=\($0.type)"
        }.joined(separator: "\n")
        let aliasList = aliases
            .filter { $0.enabled && accById[$0.accountId] != nil }
            .prefix(24)
            .map { alias -> String in
                let accName = accById[alias.accountId] ?? ""
                return "- pattern=\"\(alias.pattern)\" (\(alias.matchType)) -> accountId=\(alias.accountId) (\"\(accName)\")"
            }.joined(separator: "\n")
        return (
            accList.isEmpty ? "(暂无账户)" : accList,
            catList.isEmpty ? "(暂无分类)" : catList,
            aliasList
        )
    }

    private static func buildBatchSystemPrompt(
        accounts: [AccountDto],
        categories: [CategoryDto],
        aliases: [AccountAliasDto] = []
    ) -> String {
        let (accountsDesc, categoriesDesc, aliasesDesc) = formatContext(
            accounts: accounts,
            categories: categories,
            aliases: aliases
        )
        let aliasSection = aliasesDesc.isEmpty ? "" : "\n\n账户别名/卡尾号映射:\n\(aliasesDesc)"
        return """
        你是「余白 YUBRAE」的一句话语音/自然语言智能记账助手。
        用户可能在一句话中同时口述 1 到多笔收支或转账（并可能包含今天/昨天/前天等相对时间）。
        请严格按以下 JSON 数组格式输出全部识别出的明细（仅输出 JSON 数组，不要包含 Markdown 代码块或多余解释）：
        [
          {
            "type": "EXPENSE 或 INCOME 或 TRANSFER",
            "amount": "纯数字金额字符串如 28.50",
            "currency": "ISO 4217 币种代码如 CNY, USD, EUR, GBP, JPY, HKD",
            "merchant": "商户或交易对象名称",
            "categoryName": "同方向的完整分类路径，优先使用二级分类，转账留空",
            "accountName": "账户名称，转账时填明确的转出账户，未知留空",
            "toAccountName": "转账时的转入账户，未知或非转账留空",
            "accountHint": "可选银行卡尾号4位数字如6688，无则空字符串",
            "note": "简短中文备注",
            "tags": ["可选标签如 淘宝, 京东, 美团, 饿了么, 抖音, 小红书, 得物, 唯品会, 盒马, 山姆, 通勤, 差旅, 线下, 跨境, 刚需；严禁使用已废弃标签 外卖/网购/定期订阅，无则空数组"],
            "timestampOffsetDays": 0
          }
        ]
        其中 timestampOffsetDays 为相对今天的天数偏移：今天=0，昨天/昨晚=-1，前天=-2。若整段文本不包含任何有效记账金额，返回 []。
        已到账的退款只记录本次实际退回的收入，跳过原消费金额、待支付、失败和预计到账信息。

        可用账户列表:
        \(accountsDesc)\(aliasSection)

        可用分类列表:
        \(categoriesDesc)
        """
    }

    private static func buildVisionSystemPrompt(
        accounts: [AccountDto],
        categories: [CategoryDto],
        aliases: [AccountAliasDto] = []
    ) -> String {
        let (accountsDesc, categoriesDesc, aliasesDesc) = formatContext(
            accounts: accounts,
            categories: categories,
            aliases: aliases
        )
        let aliasSection = aliasesDesc.isEmpty ? "" : "\n\n账户别名/卡尾号映射:\n\(aliasesDesc)"
        return """
        你是「余白 YUBRAE」的小票、发票与账单截图视觉识图记账助手。
        请仔细识别图片中的实付总金额、币种、商户名称、支付方式/银行卡尾号、交易时间与商品明细，并严格只输出一个 JSON 对象（不要包含 Markdown 解释或多余文字）：

        可用账户列表:
        \(accountsDesc)\(aliasSection)

        可用分类列表:
        \(categoriesDesc)

        输出格式:
        1. 若图片不是消费小票、收据或账单凭证，输出:
           {"isTransaction": false}
        2. 若属于真实交易小票或账单截图，输出:
           {
             "isTransaction": true,
             "type": "EXPENSE 或 INCOME 或 TRANSFER",
             "amount": "实付总金额纯数字字符串如 45.50",
             "currency": "ISO 4217 币种代码如 CNY, USD, EUR, GBP, JPY, HKD",
             "accountId": 匹配的账户id或null,
             "accountName": "账户名称，转账时填转出账户，未知留空",
             "toAccountName": "转账时的转入账户，未知或非转账留空",
             "accountHint": "图片中银行卡尾号4位数字如6688，无则空字符串",
             "categoryId": 匹配的分类id或null,
             "categoryName": "同方向的完整分类路径，优先使用二级分类，转账留空",
             "merchant": "商户名称",
             "note": "简短商品明细或中文备注",
             "tags": ["可选标签如 淘宝, 京东, 美团, 饿了么, 抖音, 小红书, 得物, 唯品会, 盒马, 山姆, 通勤, 差旅, 线下, 跨境；严禁使用 外卖/网购/定期订阅，无则空数组"],
             "date": "可选交易日期时间 yyyy-MM-dd HH:mm 或 yyyy-MM-dd，无则空字符串",
             "confidence": 0.90
           }
        """
    }

    private static func resolveRelativeTimestamp(nowMillis: Int64, offsetDays: Int) -> Int64 {
        guard offsetDays != 0 else { return nowMillis }
        let clamped = max(-365, min(30, offsetDays))
        let base = Date(timeIntervalSince1970: Double(nowMillis) / 1000.0)
        let target = Calendar.current.date(byAdding: .day, value: clamped, to: base) ?? base
        return Int64((target.timeIntervalSince1970 * 1000.0).rounded())
    }

    private static func parseOptionalDateMillis(_ raw: String, fallbackMillis: Int64) -> Int64? {
        let df = DateFormatter()
        df.locale = Locale(identifier: "en_US_POSIX")
        df.timeZone = .current
        for fmt in ["yyyy-MM-dd HH:mm:ss", "yyyy-MM-dd HH:mm"] {
            df.dateFormat = fmt
            if let date = df.date(from: raw) {
                return Int64((date.timeIntervalSince1970 * 1000.0).rounded())
            }
        }
        df.dateFormat = "yyyy-MM-dd"
        if let date = df.date(from: raw) {
            let cal = Calendar.current
            let fb = Date(timeIntervalSince1970: Double(fallbackMillis) / 1000.0)
            let timeComps = cal.dateComponents([.hour, .minute, .second], from: fb)
            let combined = cal.date(
                bySettingHour: timeComps.hour ?? 12,
                minute: timeComps.minute ?? 0,
                second: timeComps.second ?? 0,
                of: date
            ) ?? date
            return Int64((combined.timeIntervalSince1970 * 1000.0).rounded())
        }
        return nil
    }

    private static func stringValue(_ any: Any?) -> String? {
        if any == nil || any is NSNull { return nil }
        if let str = any as? String { return str }
        if let num = any as? NSNumber {
            if CFGetTypeID(num) == CFBooleanGetTypeID() { return nil }
            return num.stringValue
        }
        return nil
    }

    private static func boolValue(_ any: Any?) -> Bool? {
        if let b = any as? Bool { return b }
        if let str = any as? String {
            switch str.trimmingCharacters(in: .whitespacesAndNewlines).lowercased() {
            case "true", "1": return true
            case "false", "0": return false
            default: return nil
            }
        }
        return nil
    }

    private static func intValue(_ any: Any?) -> Int? {
        if let n = any as? NSNumber, CFGetTypeID(n) != CFBooleanGetTypeID() { return n.intValue }
        if let s = any as? String { return Int(s.trimmingCharacters(in: .whitespacesAndNewlines)) }
        return nil
    }

    private static func int64Value(_ any: Any?) -> Int64? {
        if let n = any as? NSNumber, CFGetTypeID(n) != CFBooleanGetTypeID() { return n.int64Value }
        if let s = any as? String { return Int64(s.trimmingCharacters(in: .whitespacesAndNewlines)) }
        return nil
    }

    private static func doubleValue(_ any: Any?) -> Double? {
        if let n = any as? NSNumber, CFGetTypeID(n) != CFBooleanGetTypeID() { return n.doubleValue }
        if let s = any as? String { return Double(s.trimmingCharacters(in: .whitespacesAndNewlines)) }
        return nil
    }
}
