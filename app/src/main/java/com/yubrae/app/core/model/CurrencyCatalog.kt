package com.yubrae.app.core.model

import java.util.Locale

/**
 * ISO 4217 币种目录与默认参考汇率（以 1 外币折合 CNY 的微元/百万分位固定小数表示）。
 * 主币种默认 CNY，置顶常用外币：USD、EUR、GBP。
 */
data class CurrencyInfo(
    val code: String,
    val nameZh: String,
    val symbol: String,
    val flag: String,
    val minorDigits: Int,
    /** 1 unit of this currency in CNY, scaled by RATE_SCALE (1_000_000L). */
    val fallbackRateToCnyMicros: Long,
    val aliases: List<String> = emptyList()
)

object CurrencyCatalog {
    const val DEFAULT_BASE_CURRENCY = "CNY"
    val PINNED_CURRENCIES = listOf("CNY", "USD", "EUR", "GBP")

    val all: List<CurrencyInfo> = listOf(
        // 原置顶与常用 12 币种（保持原有顺序与基础配置零回归）
        CurrencyInfo("CNY", "人民币", "¥", "🇨🇳", 2, 1_000_000L, listOf("RMB", "元", "块", "￥")),
        CurrencyInfo("USD", "美元", "$", "🇺🇸", 2, 7_240_000L, listOf("美金", "US$", "美圆")),
        CurrencyInfo("EUR", "欧元", "€", "🇪🇺", 2, 7_620_000L, listOf("欧圆")),
        CurrencyInfo("GBP", "英镑", "£", "🇬🇧", 2, 9_150_000L),
        CurrencyInfo("HKD", "港币", "HK$", "🇭🇰", 2, 930_000L, listOf("港元")),
        CurrencyInfo("JPY", "日元", "JP¥", "🇯🇵", 0, 47_000L, listOf("日圆")),
        CurrencyInfo("SGD", "新加坡元", "S$", "🇸🇬", 2, 5_380_000L, listOf("新元", "新币")),
        CurrencyInfo("AUD", "澳元", "A$", "🇦🇺", 2, 4_710_000L, listOf("澳币", "澳大利亚元")),
        CurrencyInfo("CAD", "加元", "C$", "🇨🇦", 2, 5_160_000L, listOf("加币", "加拿大元")),
        CurrencyInfo("CHF", "瑞士法郎", "CHF", "🇨🇭", 2, 8_160_000L, listOf("瑞郎")),
        CurrencyInfo("TWD", "新台币", "NT$", "🇹🇼", 2, 223_000L, listOf("台币")),
        CurrencyInfo("KRW", "韩元", "₩", "🇰🇷", 0, 5_180L, listOf("韩币")),
        // 全球主要跨境消费与旅游币种（35 种）
        CurrencyInfo("TRY", "土耳其里拉", "₺", "🇹🇷", 2, 205_000L, listOf("新土耳其里拉", "土耳其里", "里拉", "TL")),
        CurrencyInfo("THB", "泰铢", "฿", "🇹🇭", 2, 210_000L, listOf("泰国铢")),
        CurrencyInfo("MYR", "马来西亚林吉特", "RM", "🇲🇾", 2, 1_630_000L, listOf("林吉特", "马币")),
        CurrencyInfo("MOP", "澳门元", "MOP$", "🇲🇴", 2, 900_000L, listOf("澳门币", "葡币")),
        CurrencyInfo("NZD", "新西兰元", "NZ$", "🇳🇿", 2, 4_200_000L, listOf("纽币", "纽元")),
        CurrencyInfo("RUB", "俄罗斯卢布", "₽", "🇷🇺", 2, 75_000L, listOf("卢布")),
        CurrencyInfo("INR", "印度卢比", "₹", "🇮🇳", 2, 85_000L, listOf("卢比")),
        CurrencyInfo("VND", "越南盾", "₫", "🇻🇳", 0, 285L, listOf("越盾")),
        CurrencyInfo("IDR", "印尼盾", "Rp", "🇮🇩", 0, 450L, listOf("印度尼西亚盾", "印尼卢比")),
        CurrencyInfo("PHP", "菲律宾比索", "₱", "🇵🇭", 2, 125_000L, listOf("菲比索")),
        CurrencyInfo("BRL", "巴西雷亚尔", "R$", "🇧🇷", 2, 1_220_000L, listOf("雷亚尔")),
        CurrencyInfo("MXN", "墨西哥比索", "MX$", "🇲🇽", 2, 360_000L, listOf("墨比索")),
        CurrencyInfo("AED", "阿联酋迪拉姆", "AED", "🇦🇪", 2, 1_970_000L, listOf("迪拉姆")),
        CurrencyInfo("SAR", "沙特里亚尔", "SAR", "🇸🇦", 2, 1_930_000L, listOf("里亚尔")),
        CurrencyInfo("PLN", "波兰兹罗提", "zł", "🇵🇱", 2, 1_790_000L, listOf("兹罗提")),
        CurrencyInfo("SEK", "瑞典克朗", "SEK", "🇸🇪", 2, 670_000L),
        CurrencyInfo("NOK", "挪威克朗", "NOK", "🇳🇴", 2, 655_000L),
        CurrencyInfo("DKK", "丹麦克朗", "DKK", "🇩🇰", 2, 1_020_000L),
        CurrencyInfo("ZAR", "南非兰特", "ZAR", "🇿🇦", 2, 395_000L, listOf("兰特")),
        CurrencyInfo("ARS", "阿根廷比索", "ARS", "🇦🇷", 2, 7_100L),
        CurrencyInfo("NGN", "尼日利亚奈拉", "₦", "🇳🇬", 2, 4_600L, listOf("奈拉")),
        CurrencyInfo("EGP", "埃及镑", "EGP", "🇪🇬", 2, 145_000L, listOf("埃镑")),
        CurrencyInfo("UAH", "乌克兰格里夫纳", "₴", "🇺🇦", 2, 175_000L, listOf("格里夫纳")),
        CurrencyInfo("CZK", "捷克克朗", "Kč", "🇨🇿", 2, 305_000L),
        CurrencyInfo("HUF", "匈牙利福林", "Ft", "🇭🇺", 0, 18_600L, listOf("福林")),
        CurrencyInfo("ILS", "以色列新谢克尔", "₪", "🇮🇱", 2, 1_980_000L, listOf("新谢克尔", "谢克尔")),
        CurrencyInfo("CLP", "智利比索", "CLP", "🇨🇱", 0, 7_400L),
        CurrencyInfo("COP", "哥伦比亚比索", "COP", "🇨🇴", 0, 1_680L),
        CurrencyInfo("PEN", "秘鲁索尔", "S/", "🇵🇪", 2, 1_930_000L, listOf("索尔")),
        CurrencyInfo("PKR", "巴基斯坦卢比", "PKR", "🇵🇰", 2, 26_000L),
        CurrencyInfo("KZT", "哈萨克斯坦坚戈", "₸", "🇰🇿", 2, 14_500L, listOf("坚戈")),
        CurrencyInfo("RON", "罗马尼亚列伊", "RON", "🇷🇴", 2, 1_530_000L, listOf("列伊")),
        CurrencyInfo("ISK", "冰岛克朗", "ISK", "🇮🇸", 0, 52_000L),
        CurrencyInfo("QAR", "卡塔尔里亚尔", "QAR", "🇶🇦", 2, 1_990_000L),
        CurrencyInfo("KWD", "科威特第纳尔", "KWD", "🇰🇼", 2, 23_500_000L, listOf("第纳尔"))
    )

    private val byCode: Map<String, CurrencyInfo> = all.associateBy { it.code }

    val KNOWN_CODES: Set<String> = all.mapTo(LinkedHashSet()) { it.code }

    /**
     * 易与英文常用词/缩写撞车的 ISO 代码集合：在正则与正文检测中要求严格大写并带词边界或紧邻金额。
     */
    internal val AMBIGUOUS_ASCII_CODES: Set<String> = setOf(
        "TRY", "PEN", "COP", "RON", "RUB", "MOP", "PHP", "ARS", "SAR", "NOK", "ILS"
    )

    private val URL_STRIP_REGEX = Regex(
        "(?:https?://\\S+|www\\.\\S+|\\b(?:pf1|t|dwz|url|u|mrw)\\.cn/\\S+)",
        RegexOption.IGNORE_CASE
    )

    /** 精确币种令牌映射表（供 normalizeCurrencyToken 及单令牌检测使用）。 */
    private val EXACT_TOKEN_TO_CODE: Map<String, String> = buildMap {
        // 先注册基础符号与别名（长名/明确代码后写可覆盖冲突，保持确定性）
        for (info in all) {
            put(info.code.uppercase(Locale.ROOT), info.code)
            put(info.nameZh.uppercase(Locale.ROOT), info.code)
            if (info.symbol.isNotBlank()) {
                put(info.symbol.uppercase(Locale.ROOT), info.code)
            }
            for (alias in info.aliases) {
                val key = alias.trim().uppercase(Locale.ROOT)
                if (key.isNotEmpty() && key !in this) {
                    put(key, info.code)
                }
            }
        }
        put("RMB", "CNY")
        put("￥", "CNY")
        put("¥", "CNY")
        put("元", "CNY")
        put("块", "CNY")
        put("US$", "USD")
        put("$", "USD")
        put("TL", "TRY")
        put("S/", "PEN")
    }

    /** 明确的多字符外币符号（优先于裸 $ / ¥ 匹配）。 */
    private val MULTI_CHAR_SYMBOL_RULES: List<Pair<Regex, String>> = listOf(
        Regex("(?<![A-Za-z])MOP\\$", RegexOption.IGNORE_CASE) to "MOP",
        Regex("(?<![A-Za-z])US\\$", RegexOption.IGNORE_CASE) to "USD",
        Regex("(?<![A-Za-z])HK\\$", RegexOption.IGNORE_CASE) to "HKD",
        Regex("(?<![A-Za-z])NT\\$", RegexOption.IGNORE_CASE) to "TWD",
        Regex("(?<![A-Za-z])NZ\\$", RegexOption.IGNORE_CASE) to "NZD",
        Regex("(?<![A-Za-z])MX\\$", RegexOption.IGNORE_CASE) to "MXN",
        Regex("(?<![A-Za-z])JP¥", RegexOption.IGNORE_CASE) to "JPY",
        Regex("(?<![A-Za-z])S\\$", RegexOption.IGNORE_CASE) to "SGD",
        Regex("(?<![A-Za-z])A\\$", RegexOption.IGNORE_CASE) to "AUD",
        Regex("(?<![A-Za-z])C\\$", RegexOption.IGNORE_CASE) to "CAD",
        Regex("(?<![A-Za-z])R\\$", RegexOption.IGNORE_CASE) to "BRL",
        Regex("(?<![A-Za-z/])(?-i:S/)\\s*\\d") to "PEN"
    )

    /** 全部外币中文名称与 2 字以上中文别名，按长度降序排列以防短词截胡长词（如“卡塔尔里亚尔”优先于“里亚尔”，“美元”优先于“元”）。 */
    private val FOREIGN_ZH_TOKEN_TO_CODE: List<Pair<String, String>> = buildList {
        val seen = HashSet<String>()
        for (info in all) {
            if (info.code == DEFAULT_BASE_CURRENCY) continue
            if (seen.add(info.nameZh)) {
                add(info.nameZh to info.code)
            }
            for (alias in info.aliases) {
                val trimmed = alias.trim()
                if (trimmed.length >= 2 && trimmed.any { it.code > 0x7F } && seen.add(trimmed)) {
                    add(trimmed to info.code)
                }
            }
        }
    }.sortedByDescending { it.first.length }

    /** 单字符无歧义外币 Unicode 符号（排除 $，裸 $ 在多字符符号之后单独处理）。 */
    private val UNICODE_FOREIGN_SYMBOL_RULES: List<Pair<String, String>> = listOf(
        "€" to "EUR",
        "£" to "GBP",
        "₩" to "KRW",
        "₺" to "TRY",
        "฿" to "THB",
        "₽" to "RUB",
        "₹" to "INR",
        "₫" to "VND",
        "₱" to "PHP",
        "₦" to "NGN",
        "₴" to "UAH",
        "₪" to "ILS",
        "₸" to "KZT"
    )

    private val DIACRITIC_SYMBOL_RULES: List<Pair<Regex, String>> = listOf(
        Regex("(?<![A-Za-z])zł(?![A-Za-z])", RegexOption.IGNORE_CASE) to "PLN",
        Regex("(?<![A-Za-z])Kč(?![A-Za-z])", RegexOption.IGNORE_CASE) to "CZK"
    )

    /** 需紧邻数字且区分大小写的短 ASCII 货币符号（防 rm/ft/rp/tl 误触发）。 */
    private val SHORT_ASCII_AMOUNT_SYMBOL_RULES: List<Pair<Regex, String>> = listOf(
        Regex("(?:(?<![A-Za-z])(?-i:RM)\\s*\\d|\\d\\s*(?-i:RM)(?![A-Za-z]))") to "MYR",
        Regex("(?:(?<![A-Za-z])(?-i:Rp)\\s*\\d|\\d\\s*(?-i:Rp)(?![A-Za-z]))") to "IDR",
        Regex("(?:(?<![A-Za-z])(?-i:Ft)\\s*\\d|\\d\\s*(?-i:Ft)(?![A-Za-z]))") to "HUF",
        Regex("\\d\\s*(?-i:TL)(?![A-Za-z])") to "TRY"
    )

    /** 无歧义外币 ISO 4217 代码（非英文常用词，按词边界大小写不敏感匹配）。 */
    private val UNAMBIGUOUS_FOREIGN_ISO_CODES: List<String> = all
        .map { it.code }
        .filter { it != DEFAULT_BASE_CURRENCY && it !in AMBIGUOUS_ASCII_CODES }

    private val UNAMBIGUOUS_FOREIGN_ISO_RULES: List<Pair<Regex, String>> =
        UNAMBIGUOUS_FOREIGN_ISO_CODES.map { code ->
            Regex("(?<![A-Za-z])$code(?![A-Za-z])", RegexOption.IGNORE_CASE) to code
        }

    /** 易撞英文词的外币 ISO 代码：在自由文本中仅接受严格大写且紧邻金额数字（如 "TRY 75.00" / "75.00 TRY"）。 */
    private val AMBIGUOUS_FOREIGN_ISO_RULES: List<Pair<Regex, String>> =
        AMBIGUOUS_ASCII_CODES.map { code ->
            Regex("(?:(?<![A-Za-z])(?-i:$code)\\s*\\d|\\d\\s*(?-i:$code)(?![A-Za-z]))") to code
        }

    private val CNY_ISO_REGEX = Regex("(?<![A-Za-z])(?:CNY|RMB)(?![A-Za-z])", RegexOption.IGNORE_CASE)

    private val REGEX_META_CHARS = Regex("[\\\\.^$|?*+()\\[\\]{}]")

    private fun escapeRegexLiteral(token: String): String =
        REGEX_META_CHARS.replace(token) { "\\${it.value}" }

    /** 供自然语言中文数字金额规范化（如“七十五土耳其里拉”）复用的外币中文词 alternation。 */
    val CHINESE_FOREIGN_CURRENCY_REGEX_PATTERN: String =
        FOREIGN_ZH_TOKEN_TO_CODE.joinToString("|") { escapeRegexLiteral(it.first) }

    /**
     * 外币前置货币正则片段（严禁包含 CNY / RMB / 人民币 / ¥ / ￥ / 元，供银行外币消费规则复用）。
     * 全程使用非捕获分组，不改变调用方正则捕获组序号。
     */
    val PREFIX_FOREIGN_CURRENCY_REGEX_PATTERN: String = buildPrefixPattern(includeCny = false)

    /**
     * 全币种前置货币正则片段（含 CNY/RMB/人民币/¥/￥ 及全部 46 种外币代码、符号与中文名）。
     * 全程使用非捕获分组，不改变调用方正则捕获组序号。
     */
    val PREFIX_CURRENCY_REGEX_PATTERN: String = buildPrefixPattern(includeCny = true)

    /**
     * 全币种后置货币正则片段（含 元/人民币/CNY/RMB、全部外币中文名、ISO 代码与常见后置符号）。
     * 全程使用非捕获分组，不改变调用方正则捕获组序号。
     */
    val SUFFIX_CURRENCY_REGEX_PATTERN: String = buildSuffixPattern()

    private fun buildPrefixPattern(includeCny: Boolean): String {
        val parts = mutableListOf<String>()
        // 1. 多字符符号优先于裸符号（MOP$/US$/HK$/NT$/NZ$/MX$/JP¥/S$/A$/C$/R$）
        val multiSymbols = listOf("MOP$", "US$", "HK$", "NT$", "NZ$", "MX$", "JP¥", "S$", "A$", "C$", "R$")
        parts += "(?<![A-Za-z])(?:${multiSymbols.joinToString("|") { escapeRegexLiteral(it) }})"
        // S/ 需防止 URL 路径 /S/ 误判且保持大小写敏感
        parts += "(?<![A-Za-z/])(?-i:S/)"

        // 2. 中文货币名称与别名（按长度降序）
        val zhTokens = buildList {
            if (includeCny) add("人民币")
            addAll(FOREIGN_ZH_TOKEN_TO_CODE.map { it.first })
        }.sortedByDescending { it.length }
        parts += zhTokens.joinToString("|") { escapeRegexLiteral(it) }

        // 3. 无歧义 ISO 4217 代码（词边界保护，防 fraud 误命中 AUD）
        val unambiguousIso = buildList {
            addAll(UNAMBIGUOUS_FOREIGN_ISO_CODES)
            if (includeCny) {
                add("CNY")
                add("RMB")
            }
        }
        parts += "(?<![A-Za-z])(?:${unambiguousIso.joinToString("|")})(?![A-Za-z])"

        // 4. 易撞英文词的 ISO 代码与短 ASCII 符号（严格大小写 + 词边界，防 try/pen/cop/rm/ft/rp 误伤）
        val strictAsciiTokens = (AMBIGUOUS_ASCII_CODES + setOf("RM", "Rp", "Ft"))
            .sortedByDescending { it.length }
        parts += "(?<![A-Za-z])(?-i:${strictAsciiTokens.joinToString("|") { escapeRegexLiteral(it) }})(?![A-Za-z])"

        // 5. 带变音符号货币标记与单字符 Unicode 符号
        parts += "(?<![A-Za-z])(?:zł|Kč)(?![A-Za-z])"
        val singleSymbols = buildList {
            add("$")
            addAll(UNICODE_FOREIGN_SYMBOL_RULES.map { it.first })
            if (includeCny) {
                add("¥")
                add("￥")
            }
        }
        parts += singleSymbols.joinToString("|") { escapeRegexLiteral(it) }

        return parts.joinToString("|")
    }

    private fun buildSuffixPattern(): String {
        val parts = mutableListOf<String>()
        // 1. 中文货币名（长名优先，裸“元”排在所有“*元”之后）
        val zhTokens = buildList {
            addAll(FOREIGN_ZH_TOKEN_TO_CODE.map { it.first })
            add("人民币")
            add("元")
        }.distinct().sortedByDescending { it.length }
        parts += zhTokens.joinToString("|") { escapeRegexLiteral(it) }

        // 2. 无歧义 ISO 4217 代码
        val unambiguousIso = UNAMBIGUOUS_FOREIGN_ISO_CODES + listOf("CNY", "RMB")
        parts += "(?<![A-Za-z])(?:${unambiguousIso.joinToString("|")})(?![A-Za-z])"

        // 3. 易撞英文词 ISO 代码与短 ASCII 后置符号（含 TL/Ft/RM/Rp，严格大小写 + 词边界）
        val strictAsciiTokens = (AMBIGUOUS_ASCII_CODES + setOf("TL", "Ft", "RM", "Rp"))
            .sortedByDescending { it.length }
        parts += "(?<![A-Za-z])(?-i:${strictAsciiTokens.joinToString("|") { escapeRegexLiteral(it) }})(?![A-Za-z])"

        // 4. 常见后置变音/Unicode 货币符号（如 75₺、24.50€、120 zł、500 Kč）
        parts += "(?<![A-Za-z])(?:zł|Kč)(?![A-Za-z])"
        parts += UNICODE_FOREIGN_SYMBOL_RULES.joinToString("|") { escapeRegexLiteral(it.first) }

        return parts.joinToString("|")
    }

    fun find(code: String): CurrencyInfo {
        val upper = code.trim().uppercase(Locale.ROOT)
        return byCode[upper] ?: CurrencyInfo(
            code = upper.ifEmpty { DEFAULT_BASE_CURRENCY },
            nameZh = upper.ifEmpty { "人民币" },
            symbol = upper.ifEmpty { "¥" },
            flag = "🌐",
            minorDigits = 2,
            fallbackRateToCnyMicros = 1_000_000L
        )
    }

    fun symbolOf(code: String): String = find(code).symbol

    fun orderedCodes(pinned: List<String> = PINNED_CURRENCIES): List<String> {
        val normalizedPinned = pinned.map { it.trim().uppercase(Locale.ROOT) }.filter { it.isNotEmpty() }.distinct()
        val remaining = all.map { it.code }.filterNot { it in normalizedPinned }
        return normalizedPinned + remaining
    }

    /** 按币种代码、中文名、符号与别名搜索币种（空查询时按置顶顺序返回全部币种）。 */
    fun search(query: String, pinned: List<String> = PINNED_CURRENCIES): List<CurrencyInfo> {
        val ordered = orderedCodes(pinned).map(::find)
        val q = query.trim()
        if (q.isEmpty()) return ordered
        return ordered.filter { info ->
            info.code.contains(q, ignoreCase = true) ||
                info.nameZh.contains(q, ignoreCase = true) ||
                info.symbol.contains(q, ignoreCase = true) ||
                info.aliases.any { it.contains(q, ignoreCase = true) }
        }
    }

    /** 将已提取的货币符号、ISO 代码或中文名称规范化为 ISO 4217 代码。 */
    fun normalizeCurrencyToken(raw: String, defaultCode: String = DEFAULT_BASE_CURRENCY): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return defaultCode
        EXACT_TOKEN_TO_CODE[trimmed.uppercase(Locale.ROOT)]?.let { return it }
        return detectCurrencyFromText(trimmed, defaultCode)
    }

    private val STRICT_CASE_EXACT_TOKENS: Set<String> =
        AMBIGUOUS_ASCII_CODES + setOf("RM", "RP", "FT", "TL", "S/")

    /** 根据文本中的货币符号、中文名称或 ISO 代码检测币种（带防误触边界保护）。 */
    fun detectCurrencyFromText(text: String, defaultCode: String = DEFAULT_BASE_CURRENCY): String {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return defaultCode

        // 纯单令牌输入（如 "TRY"、"土耳其里拉"、"₺"）直接精确命中；易撞英文词的小写形式（如 "try"/"pen"）不误判
        val upperTrimmed = trimmed.uppercase(Locale.ROOT)
        EXACT_TOKEN_TO_CODE[upperTrimmed]?.let { code ->
            if (upperTrimmed !in STRICT_CASE_EXACT_TOKENS ||
                trimmed == upperTrimmed ||
                trimmed == "Rp" ||
                trimmed == "Ft"
            ) {
                return code
            }
        }

        // 先剥离 URL，避免短链随机字母数字（如 https://pf1.cn/A/DcU7Q）触发币种误判
        val cleaned = URL_STRIP_REGEX.replace(trimmed, " ")

        // 1. 多字符专属符号（优先于裸 $ / ¥）
        for ((regex, code) in MULTI_CHAR_SYMBOL_RULES) {
            if (regex.containsMatchIn(cleaned)) return code
        }

        // 2. 外币中文全称与别名（长名优先，且全部优先于 CNY 的单字“元”）
        for ((zhToken, code) in FOREIGN_ZH_TOKEN_TO_CODE) {
            if (cleaned.contains(zhToken)) return code
        }

        // 3. 单字符无歧义外币 Unicode 符号与变音符号
        for ((sym, code) in UNICODE_FOREIGN_SYMBOL_RULES) {
            if (cleaned.contains(sym)) return code
        }
        for ((regex, code) in DIACRITIC_SYMBOL_RULES) {
            if (regex.containsMatchIn(cleaned)) return code
        }

        // 4. 裸 $ 视为 USD（因 HK$/S$/A$/C$/NT$/NZ$/MX$/MOP$/R$/US$ 已在步骤 1 处理）
        if (cleaned.contains('$')) return "USD"

        // 5. 无歧义外币 ISO 4217 代码（词边界保护）
        for ((regex, code) in UNAMBIGUOUS_FOREIGN_ISO_RULES) {
            if (regex.containsMatchIn(cleaned)) return code
        }

        // 6. 易撞英文词的外币 ISO 代码与短 ASCII 符号（严格大小写 + 紧邻金额数字）
        for ((regex, code) in AMBIGUOUS_FOREIGN_ISO_RULES) {
            if (regex.containsMatchIn(cleaned)) return code
        }
        for ((regex, code) in SHORT_ASCII_AMOUNT_SYMBOL_RULES) {
            if (regex.containsMatchIn(cleaned)) return code
        }

        // 7. 人民币标识兜底
        if (CNY_ISO_REGEX.containsMatchIn(cleaned) ||
            cleaned.contains("人民币") ||
            cleaned.contains("¥") ||
            cleaned.contains("￥") ||
            cleaned.contains("元")
        ) {
            return DEFAULT_BASE_CURRENCY
        }

        return defaultCode
    }
}
