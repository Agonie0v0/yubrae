package com.yubrae.app.data.db

import androidx.room.withTransaction
import com.yubrae.app.core.model.CurrencyCatalog
import com.yubrae.app.core.model.MoneyAmount
import com.yubrae.app.domain.PresetCatalog
import com.yubrae.app.domain.RecordUsageRanker
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import kotlin.math.abs

/**
 * 默认种子数据与幂等增量补齐：
 * - 默认账本
 * - 25 个大类、90 个二级分类和 28 个预置标签，按历史标题原位升级
 * - 默认账户（含公交卡钱包账户）与账户别名（含交通卡包名/关键字）
 * - 离线兜底汇率
 * - 内置动账正则规则（含手机钱包/NFC公交卡及通用交通卡规则）
 */
object DefaultSeedData {

    private data class TransitAliasSpec(
        val matchType: String,
        val pattern: String,
        val priority: Int
    )

    private val TRANSIT_ACCOUNT_NAME_KEYWORDS = listOf(
        "公交", "交通卡", "畅通卡", "一卡通", "通卡", "八达通", "地铁卡"
    )

    private val REMOVED_DUPLICATE_SYSTEM_CATEGORIES: Set<Pair<String, String>> = setOf(
        "其他杂项" to TransactionType.EXPENSE
    )

    private val REMOVED_DUPLICATE_SYSTEM_TAGS: Set<String> = setOf(
        "外卖", "网购", "聚餐", "宠物", "请客", "公司报销", "定期订阅"
    )

    private val LEGACY_CATEGORY_ICONS: Map<Pair<String, String>, Set<String>> = mapOf(
        ("三餐外食" to TransactionType.EXPENSE) to setOf("lunch_dining"),
        ("烟酒茶叶" to TransactionType.EXPENSE) to setOf("coffee"),
        ("车辆养护" to TransactionType.EXPENSE) to setOf("build"),
        ("家居日用" to TransactionType.EXPENSE) to setOf("store"),
        ("服饰美妆" to TransactionType.EXPENSE) to setOf("checkroom"),
        ("房租房贷" to TransactionType.EXPENSE) to setOf("home"),
        ("物业维修" to TransactionType.EXPENSE) to setOf("build"),
        ("休闲娱乐" to TransactionType.EXPENSE) to setOf("sports_esports"),
        ("体检口腔" to TransactionType.EXPENSE) to setOf("medical_services"),
        ("旅行住宿" to TransactionType.EXPENSE) to setOf("flight"),
        ("景点门票" to TransactionType.EXPENSE) to setOf("luggage"),
        ("纪念品" to TransactionType.EXPENSE) to setOf("redeem"),
        ("课程培训" to TransactionType.EXPENSE) to setOf("school", "science"),
        ("文具办公" to TransactionType.EXPENSE) to setOf("menu_book", "palette"),
        ("社交人情" to TransactionType.EXPENSE) to setOf("favorite"),
        ("孝敬长辈" to TransactionType.EXPENSE) to setOf("volunteer_activism"),
        ("宠物口粮" to TransactionType.EXPENSE) to setOf("pets", "set_meal"),
        ("宠物用品" to TransactionType.EXPENSE) to setOf("shopping_basket"),
        ("宠物医疗" to TransactionType.EXPENSE) to setOf("local_hospital"),
        ("亲子育儿" to TransactionType.EXPENSE) to setOf("child_care"),
        ("童装玩具" to TransactionType.EXPENSE) to setOf("redeem"),
        ("早教托育" to TransactionType.EXPENSE) to setOf("school", "translate"),
        ("金融保险" to TransactionType.EXPENSE) to setOf("currency_exchange"),
        ("商业保险" to TransactionType.EXPENSE) to setOf("health_and_safety"),
        ("加班费" to TransactionType.INCOME) to setOf("work"),
        ("年终奖" to TransactionType.INCOME) to setOf("card_giftcard"),
        ("奖金福利" to TransactionType.INCOME) to setOf("card_giftcard"),
        ("绩效奖金" to TransactionType.INCOME) to setOf("trending_up"),
        ("工作补贴" to TransactionType.INCOME) to setOf("directions_bus"),
        ("节日福利" to TransactionType.INCOME) to setOf("redeem"),
        ("股票基金" to TransactionType.INCOME) to setOf("trending_up"),
        ("分红收益" to TransactionType.INCOME) to setOf("attach_money"),
        ("外汇收益" to TransactionType.INCOME) to setOf("currency_exchange"),
        ("购物退款" to TransactionType.INCOME) to setOf("replay", "local_post_office"),
        ("保险理赔" to TransactionType.INCOME) to setOf("health_and_safety"),
        ("兼职副业" to TransactionType.INCOME) to setOf("laptop_mac"),
        ("兼职接单" to TransactionType.INCOME) to setOf("laptop_mac"),
        ("创作收入" to TransactionType.INCOME) to setOf("edit_note"),
        ("人情礼金" to TransactionType.INCOME) to setOf("redeem"),
        ("收到红包" to TransactionType.INCOME) to setOf("card_giftcard"),
        ("门店营收" to TransactionType.INCOME) to setOf("storefront"),
        ("租金收入" to TransactionType.INCOME) to setOf("home"),
        ("公积金" to TransactionType.INCOME) to setOf("account_balance"),
        ("个税退税" to TransactionType.INCOME) to setOf("receipt_long")
    )

    private val LEGACY_TAG_ICONS: Map<String, Set<String>> = mapOf(
        "拼多多" to setOf("loyalty"),
        "淘宝" to setOf("shopping_bag"),
        "京东" to setOf("local_shipping"),
        "美团" to setOf("fastfood"),
        "饿了么" to setOf("tag_eleme", "tag_meituan", "delivery_dining"),
        "抖音" to setOf("music_note"),
        "小红书" to setOf("book"),
        "得物" to setOf("sport_shoe"),
        "唯品会" to setOf("style"),
        "盒马" to setOf("local_grocery_store"),
        "山姆" to setOf("loyalty"),
        "线下" to setOf("storefront"),
        "跨境" to setOf("public"),
        "通勤" to setOf("subway"),
        "差旅" to setOf("luggage"),
        "旅行" to setOf("flight"),
        "大促囤货" to setOf("shopping_basket", "add_shopping_cart"),
        "刚需" to setOf("verified"),
        "分期" to setOf("credit_card"),
        "优惠立减" to setOf("local_offer"),
        "冲动消费" to setOf("bolt"),
        "大额" to setOf("diamond"),
        "自己" to setOf("person"),
        "家人" to setOf("home", "family_restroom"),
        "伴侣" to setOf("favorite"),
        "AA" to setOf("groups"),
        "可抵税" to setOf("calculate"),
        "装修" to setOf("build", "handyman")
    )

    private val SYNONYM_IMPORTED_PARENT_MAP: Map<Pair<String, String>, String> = mapOf(
        ("出行交通" to TransactionType.EXPENSE) to "交通出行",
        ("交通" to TransactionType.EXPENSE) to "交通出行",
        ("购物消费" to TransactionType.EXPENSE) to "日用购物",
        ("购物" to TransactionType.EXPENSE) to "日用购物",
        ("食品餐饮" to TransactionType.EXPENSE) to "餐饮美食",
        ("餐饮" to TransactionType.EXPENSE) to "餐饮美食",
        ("饮食" to TransactionType.EXPENSE) to "餐饮美食",
        ("居家生活" to TransactionType.EXPENSE) to "居家缴费",
        ("居家" to TransactionType.EXPENSE) to "居家缴费",
        ("住房物业" to TransactionType.EXPENSE) to "居家缴费",
        ("通讯物流" to TransactionType.EXPENSE) to "居家缴费",
        ("送礼人情" to TransactionType.EXPENSE) to "社交人情",
        ("人情往来" to TransactionType.EXPENSE) to "社交人情",
        ("人情" to TransactionType.EXPENSE) to "社交人情",
        ("健康医疗" to TransactionType.EXPENSE) to "医疗健康",
        ("医疗" to TransactionType.EXPENSE) to "医疗健康",
        ("衣饰美容" to TransactionType.EXPENSE) to "服饰美妆",
        ("服装美容" to TransactionType.EXPENSE) to "服饰美妆",
        ("服饰" to TransactionType.EXPENSE) to "服饰美妆",
        ("数码电器" to TransactionType.EXPENSE) to "数码家电",
        ("娱乐休闲" to TransactionType.EXPENSE) to "休闲娱乐",
        ("文教娱乐" to TransactionType.EXPENSE) to "休闲娱乐",
        ("娱乐" to TransactionType.EXPENSE) to "休闲娱乐",
        ("学习进修" to TransactionType.EXPENSE) to "学习办公",
        ("教育学习" to TransactionType.EXPENSE) to "学习办公",
        ("学习" to TransactionType.EXPENSE) to "学习办公",
        ("旅行出差" to TransactionType.EXPENSE) to "旅行住宿",
        ("旅游度假" to TransactionType.EXPENSE) to "旅行住宿",
        ("旅游" to TransactionType.EXPENSE) to "旅行住宿",
        ("宠物" to TransactionType.EXPENSE) to "宠物生活",
        ("母婴亲子" to TransactionType.EXPENSE) to "亲子育儿",
        ("育儿" to TransactionType.EXPENSE) to "亲子育儿",
        ("金融理财" to TransactionType.EXPENSE) to "金融保险",
        ("其他" to TransactionType.EXPENSE) to "其他支出",
        ("其它" to TransactionType.EXPENSE) to "其他支出",
        ("其它支出" to TransactionType.EXPENSE) to "其他支出",
        ("未分类" to TransactionType.EXPENSE) to "其他支出",
        ("职业收入" to TransactionType.INCOME) to "工作薪酬",
        ("薪资收入" to TransactionType.INCOME) to "工作薪酬",
        ("工资收入" to TransactionType.INCOME) to "工作薪酬",
        ("工资" to TransactionType.INCOME) to "工作薪酬",
        ("理财收入" to TransactionType.INCOME) to "理财收益",
        ("投资收益" to TransactionType.INCOME) to "理财收益",
        ("理财" to TransactionType.INCOME) to "理财收益",
        ("兼职收入" to TransactionType.INCOME) to "兼职副业",
        ("副业收入" to TransactionType.INCOME) to "兼职副业",
        ("人情往来" to TransactionType.INCOME) to "人情礼金",
        ("礼金人情" to TransactionType.INCOME) to "人情礼金",
        ("生意经营" to TransactionType.INCOME) to "经营收入",
        ("营业收入" to TransactionType.INCOME) to "经营收入",
        ("其他" to TransactionType.INCOME) to "其他收入",
        ("其它" to TransactionType.INCOME) to "其他收入",
        ("其它收入" to TransactionType.INCOME) to "其他收入",
        ("未分类" to TransactionType.INCOME) to "其他收入"
    )

    private const val DEFAULT_CATEGORY_COLOR_HEX = 0xFF0B57D0L

    private val LEGACY_MISINFERRED_IMPORTED_ICONS: Map<String, Set<String>> = mapOf(
        "母婴玩具" to setOf("shopping_basket", "pets"),
        "电费" to setOf("bolt"),
        "水费" to setOf("bolt"),
        "燃气费" to setOf("bolt"),
        "服务器" to setOf("smart_toy"),
        "虚拟充值" to setOf("sports_esports"),
        "早餐" to setOf("ramen_dining"),
        "午餐" to setOf("ramen_dining"),
        "晚餐" to setOf("ramen_dining"),
        "休闲零食" to setOf("bakery_dining"),
        "办公用品" to setOf("palette"),
        "配饰腕表" to setOf("diamond"),
        "手机数码" to setOf("laptop_mac"),
        "日常家居" to setOf("weekend"),
        "房租还贷" to setOf("cottage"),
        "物业费" to setOf("handyman")
    )

    private val CATEGORY_REPAIR_FALLBACK_ICONS: List<String> = listOf(
        "qr_code_scanner",
        "account_balance_wallet",
        "credit_card",
        "camera_alt",
        "self_improvement",
        "psychology",
        "visibility",
        "luggage",
        "directions_bus",
        "fastfood",
        "breakfast_egg",
        "lunch_bento",
        "dinner_bowl",
        "snack_bag",
        "electric_plug",
        "water_drop",
        "propane_tank",
        "property_fee",
        "house_contract",
        "smartphone_dev",
        "appliance_washer",
        "wrist_watch",
        "server_rack",
        "virtual_recharge",
        "personal_care",
        "sport_shoe",
        "baby_rattle",
        "office_folder",
        "household_lamp"
    )

    private val TAG_REPAIR_FALLBACK_ICONS: List<String> = listOf(
        "sell",
        "bookmark",
        "star",
        "flag",
        "auto_awesome",
        "push_pin",
        "check_circle",
        "today",
        "event_repeat",
        "celebration",
        "schedule",
        "delivery_dining",
        "shopping_cart",
        "receipt_long",
        "subscriptions",
        "savings",
        "replay",
        "hotel",
        "beach_access",
        "pets",
        "redeem",
        "child_care",
        "elderly",
        "handshake",
        "card_giftcard",
        "priority_high"
    )

    internal fun canonicalImportedParentName(name: String, type: String): String? {
        val cleanName = name.trim()
        val cleanType = type.trim().uppercase(Locale.ROOT)
        return SYNONYM_IMPORTED_PARENT_MAP[cleanName to cleanType]
            ?: PresetCatalog.categories.firstOrNull { it.type == cleanType && it.previousName == cleanName }?.name
    }

    internal fun pickDistinctImportedCategoryIcon(
        name: String,
        parentIcon: String,
        siblingUsedIcons: Set<String>
    ): String {
        val cleanParent = parentIcon.trim()
        val blocked = HashSet<String>(siblingUsedIcons.size + 2).apply {
            for (used in siblingUsedIcons) {
                val clean = used.trim()
                if (clean.isNotEmpty()) add(clean)
            }
            if (cleanParent.isNotEmpty()) add(cleanParent)
            add("category")
        }
        for (candidate in RecordUsageRanker.suggestCategoryIconCandidates(name)) {
            val clean = candidate.trim()
            if (clean.isNotEmpty() && !clean.startsWith("tag_") && clean !in blocked) {
                return clean
            }
        }
        for (fallback in CATEGORY_REPAIR_FALLBACK_ICONS) {
            if (fallback !in blocked) {
                return fallback
            }
        }
        val nonParentPool = CATEGORY_REPAIR_FALLBACK_ICONS.filter { it != cleanParent }
        val pool = nonParentPool.ifEmpty { CATEGORY_REPAIR_FALLBACK_ICONS }
        return pool[abs(name.trim().hashCode()) % pool.size]
    }

    private val TRANSIT_ALIASES: List<TransitAliasSpec> = listOf(
        TransitAliasSpec(AliasMatchType.PACKAGE, "com.miui.tsmclient", 110),
        TransitAliasSpec(AliasMatchType.PACKAGE, "com.mipay.wallet", 105),
        TransitAliasSpec(AliasMatchType.PACKAGE, "com.xiaomi.pass", 100),
        TransitAliasSpec(AliasMatchType.PACKAGE, "com.huawei.wallet", 100),
        TransitAliasSpec(AliasMatchType.PACKAGE, "com.hihonor.wallet", 100),
        TransitAliasSpec(AliasMatchType.PACKAGE, "com.finshell.wallet", 100),
        TransitAliasSpec(AliasMatchType.PACKAGE, "com.coloros.wallet", 100),
        TransitAliasSpec(AliasMatchType.PACKAGE, "com.vivo.wallet", 100),
        TransitAliasSpec(AliasMatchType.KEYWORD, "重庆畅通卡", 110),
        TransitAliasSpec(AliasMatchType.KEYWORD, "畅通卡", 100),
        TransitAliasSpec(AliasMatchType.KEYWORD, "公交卡", 95),
        TransitAliasSpec(AliasMatchType.KEYWORD, "交通卡", 95),
        TransitAliasSpec(AliasMatchType.KEYWORD, "互联互通", 90)
    )

    private val PRESET_PARSE_RULES: List<ParseRuleEntity> = listOf(
        ParseRuleEntity(
            name = "手机钱包/NFC公交卡刷卡扣费通知",
            sourcePackage = "com.miui.tsmclient,com.mipay.wallet,com.xiaomi.pass,com.huawei.wallet,com.hihonor.wallet,com.finshell.wallet,com.coloros.wallet,com.vivo.wallet,com.samsung.android.spay",
            channelType = "NOTIFICATION",
            regexPattern = "(?:刷卡|乘车|出站|扣费|扣款|消费|支出)(?:成功|完成)?(?:[，,：:\\s]*(?:本次|交易|实际)?(?:扣费|扣款|消费|支出|支付|金额))?(?:为|：|:|\\s)*[￥¥]?\\s*([0-9]+(?:,[0-9]{3})*(?:\\.[0-9]{1,2})?)(?![0-9.])(?!\\s*(?:年|月|日|号|时|分|秒|路|线|号线|次|-|/|:\\d))\\s*元?",
            transactionType = TransactionType.EXPENSE,
            amountGroup = 1,
            currencyGroup = 0,
            defaultCurrency = "CNY",
            defaultCategoryName = "地铁公交",
            priority = 106,
            isBuiltIn = true
        ),
        ParseRuleEntity(
            name = "通用交通卡/畅通卡乘车扣费通知",
            sourcePackage = "*",
            channelType = "ANY",
            regexPattern = "(?:重庆畅通卡|畅通卡|交通卡|公交卡|一卡通|羊城通|岭南通|深圳通|上海交通卡|京津冀|长安通|天府通|金陵通|乘车码|轨道交通|地铁出站).*?(?:扣费|扣款|消费|支出|支付)(?:[，,：:\\s]*(?:本次|交易|实际)?(?:扣费|扣款|消费|支出|支付|金额))?(?:为|：|:|\\s)*[￥¥]?\\s*([0-9]+(?:,[0-9]{3})*(?:\\.[0-9]{1,2})?)(?![0-9.])(?!\\s*(?:年|月|日|号|时|分|秒|路|线|号线|次|-|/|:\\d))\\s*元?",
            transactionType = TransactionType.EXPENSE,
            amountGroup = 1,
            currencyGroup = 0,
            defaultCurrency = "CNY",
            defaultCategoryName = "地铁公交",
            priority = 102,
            isBuiltIn = true
        ),
        ParseRuleEntity(
            name = "微信支付付款通知",
            sourcePackage = "com.tencent.mm",
            channelType = "NOTIFICATION",
            regexPattern = "(?:微信支付|向)(.*?)付款(?:人民币|RMB)?[￥¥]?([0-9]+(?:,[0-9]{3})*(?:\\.[0-9]{1,2})?)元?",
            transactionType = TransactionType.EXPENSE,
            amountGroup = 2,
            currencyGroup = 0,
            defaultCurrency = "CNY",
            merchantGroup = 1,
            defaultCategoryName = "日用购物",
            priority = 100,
            isBuiltIn = true
        ),
        ParseRuleEntity(
            name = "微信收款到账通知",
            sourcePackage = "com.tencent.mm",
            channelType = "NOTIFICATION",
            regexPattern = "(?:收款|到账|微信转账)[￥¥]?([0-9]+(?:,[0-9]{3})*(?:\\.[0-9]{1,2})?)元?",
            transactionType = TransactionType.INCOME,
            amountGroup = 1,
            defaultCurrency = "CNY",
            defaultCategoryName = "其他收入",
            priority = 95,
            isBuiltIn = true
        ),
        ParseRuleEntity(
            name = "支付宝支付/扣款通知",
            sourcePackage = "com.eg.android.AlipayGphone",
            channelType = "NOTIFICATION",
            regexPattern = "(?:向(.*?)付款|消费|支付|扣款)[￥¥]?([0-9]+(?:,[0-9]{3})*(?:\\.[0-9]{1,2})?)元?",
            transactionType = TransactionType.EXPENSE,
            amountGroup = 2,
            defaultCurrency = "CNY",
            merchantGroup = 1,
            defaultCategoryName = "日用购物",
            priority = 100,
            isBuiltIn = true
        ),
        ParseRuleEntity(
            name = "支付宝收款通知",
            sourcePackage = "com.eg.android.AlipayGphone",
            channelType = "NOTIFICATION",
            regexPattern = "(?:你已成功收款|到账|转入)[￥¥]?([0-9]+(?:,[0-9]{3})*(?:\\.[0-9]{1,2})?)元?",
            transactionType = TransactionType.INCOME,
            amountGroup = 1,
            defaultCurrency = "CNY",
            defaultCategoryName = "其他收入",
            priority = 95,
            isBuiltIn = true
        ),
        ParseRuleEntity(
            name = "银行外币消费通用规则(USD/EUR/GBP)",
            sourcePackage = "*",
            channelType = "ANY",
            regexPattern = "(?:尾号|信用卡|储蓄卡|借记卡|贷记卡|银行卡)(\\d{4})(?!\\d|\\.|元|块).*?(?:消费|支出|扣款|支付|spent|charged)\\s*(${CurrencyCatalog.PREFIX_FOREIGN_CURRENCY_REGEX_PATTERN})\\s*([0-9]+(?:,[0-9]{3})*(?:\\.[0-9]{1,2})?)",
            transactionType = TransactionType.EXPENSE,
            amountGroup = 3,
            currencyGroup = 2,
            defaultCurrency = "USD",
            accountHintGroup = 1,
            defaultCategoryName = "其他支出",
            priority = 90,
            isBuiltIn = true
        ),
        ParseRuleEntity(
            name = "银行人民币支出通用短信/通知",
            sourcePackage = "*",
            channelType = "ANY",
            regexPattern = "(?:尾号|信用卡|储蓄卡|借记卡|贷记卡|银行卡)(\\d{4})(?!\\d|\\.|元|块).*?(?:支出|消费|扣款|付款|转出).*?(?:人民币|RMB|CNY|¥|￥)?\\s*([0-9]+(?:,[0-9]{3})*(?:\\.[0-9]{1,2})?)\\s*元?",
            transactionType = TransactionType.EXPENSE,
            amountGroup = 2,
            defaultCurrency = "CNY",
            accountHintGroup = 1,
            defaultCategoryName = "其他支出",
            priority = 80,
            isBuiltIn = true
        ),
        ParseRuleEntity(
            name = "银行人民币收入/入账短信",
            sourcePackage = "*",
            channelType = "ANY",
            regexPattern = "(?:尾号|信用卡|储蓄卡|借记卡|贷记卡|银行卡)(\\d{4})(?!\\d|\\.|元|块).*?(?:收入|入账|转入|到账|工资).*?(?:人民币|RMB|CNY|¥|￥)?\\s*([0-9]+(?:,[0-9]{3})*(?:\\.[0-9]{1,2})?)\\s*元?",
            transactionType = TransactionType.INCOME,
            amountGroup = 2,
            defaultCurrency = "CNY",
            accountHintGroup = 1,
            defaultCategoryName = "其他收入",
            priority = 80,
            isBuiltIn = true
        ),
        ParseRuleEntity(
            name = "英文境外卡/Wise/Revolut扣款通知",
            sourcePackage = "*",
            channelType = "ANY",
            regexPattern = "(?:You spent|Paid|Charged|Payment of)\\s*(${CurrencyCatalog.PREFIX_CURRENCY_REGEX_PATTERN})\\s*([0-9]+(?:,[0-9]{3})*(?:\\.[0-9]{1,2})?)\\s*(?:at|to)\\s+([^.\\n]+)",
            transactionType = TransactionType.EXPENSE,
            amountGroup = 2,
            currencyGroup = 1,
            defaultCurrency = "USD",
            merchantGroup = 3,
            defaultCategoryName = "其他支出",
            priority = 88,
            isBuiltIn = true
        )
    )

    suspend fun ensureSeeded(
        db: KairoDatabase,
        settingsStore: com.yubrae.app.data.prefs.SettingsStore? = null
    ) {
        val settings = settingsStore?.getSnapshot()
        val shouldSeedInitialAccounts = !(settings?.initialAccountsSeeded ?: false)
        val dismissedCategoryKeys = settings?.dismissedPresetCategories.orEmpty()
        val dismissedTagNames = settings?.dismissedPresetTags.orEmpty()
        db.withTransaction {
            ensureSeeded(
                ledgerDao = db.ledgerDao(),
                categoryDao = db.categoryDao(),
                tagDao = db.tagDao(),
                accountDao = db.accountDao(),
                accountAliasDao = db.accountAliasDao(),
                exchangeRateDao = db.exchangeRateDao(),
                parseRuleDao = db.parseRuleDao(),
                seedInitialAccounts = shouldSeedInitialAccounts,
                seedTransitCardIfMissing = shouldSeedInitialAccounts,
                transactionDao = db.transactionDao(),
                budgetDao = db.budgetDao(),
                recurringRuleDao = db.recurringRuleDao(),
                installmentPlanDao = db.installmentPlanDao(),
                dismissedCategoryKeys = dismissedCategoryKeys,
                dismissedTagNames = dismissedTagNames
            )
        }
        if (shouldSeedInitialAccounts) {
            settingsStore?.markInitialAccountsSeeded()
        }
    }

    suspend fun ensureSeeded(
        ledgerDao: LedgerDao,
        categoryDao: CategoryDao,
        tagDao: TagDao,
        accountDao: AccountDao,
        accountAliasDao: AccountAliasDao,
        exchangeRateDao: ExchangeRateDao,
        parseRuleDao: ParseRuleDao,
        seedInitialAccounts: Boolean = true,
        seedTransitCardIfMissing: Boolean = true,
        transactionDao: TransactionDao? = null,
        budgetDao: BudgetDao? = null,
        recurringRuleDao: RecurringRuleDao? = null,
        installmentPlanDao: InstallmentPlanDao? = null,
        dismissedCategoryKeys: Set<String> = emptySet(),
        dismissedTagNames: Set<String> = emptySet()
    ) {
        ensureDefaultLedger(ledgerDao)
        ensurePresetCategories(
            categoryDao = categoryDao,
            transactionDao = transactionDao,
            budgetDao = budgetDao,
            recurringRuleDao = recurringRuleDao,
            installmentPlanDao = installmentPlanDao,
            dismissedKeys = dismissedCategoryKeys
        )
        ensurePresetTags(tagDao, dismissedNames = dismissedTagNames)
        ensureAccountsAndTransitCard(
            accountDao = accountDao,
            aliasDao = accountAliasDao,
            seedInitialDefaults = seedInitialAccounts,
            seedTransitCardIfMissing = seedTransitCardIfMissing
        )
        ensureFallbackRates(exchangeRateDao)
        ensurePresetParseRules(parseRuleDao)
    }

    suspend fun ensureDefaultLedger(db: KairoDatabase): Long =
        ensureDefaultLedger(db.ledgerDao())

    /**
     * 仅在 ledgers 表完全为空时创建默认账本；若已存在其他账本（例如用户已删除初始默认账本），绝不按 1L 复活。
     */
    suspend fun ensureDefaultLedger(ledgerDao: LedgerDao): Long {
        val existing = ledgerDao.getAll()
        if (existing.isEmpty()) {
            return ledgerDao.insert(
                LedgerEntity(
                    name = "默认账本",
                    currencyCode = CurrencyCatalog.DEFAULT_BASE_CURRENCY,
                    icon = "menu_book",
                    colorHex = 0xFF2AA876L,
                    sortOrder = 0
                )
            )
        }
        return existing.firstOrNull { !it.archived }?.id ?: existing.first().id
    }

    suspend fun ensurePresetCategories(
        db: KairoDatabase,
        dismissedKeys: Set<String> = emptySet()
    ): Int =
        ensurePresetCategories(
            categoryDao = db.categoryDao(),
            transactionDao = db.transactionDao(),
            budgetDao = db.budgetDao(),
            recurringRuleDao = db.recurringRuleDao(),
            installmentPlanDao = db.installmentPlanDao(),
            dismissedKeys = dismissedKeys
        )

    /** 仅替换已知系统默认值。沿用原 ID，流水、预算、分期和周期账单无需重写。 */
    internal fun upgradeCategories(rows: List<CategoryEntity>): List<CategoryEntity> {
        val byId = rows.associateBy { it.id }
        val occupied = rows.associateBy { it.name to it.type }
        val roots = rows.filter { it.parentId == null && it.isSystem }
            .associateBy { PresetCatalog.canonicalName(it.name, it.type) to it.type }
        return rows.map { row ->
            if (!row.isSystem) return@map row
            val name = PresetCatalog.canonicalName(row.name, row.type)
            val key = name to row.type
            // 用户已另建同名分类时，保留两条记录及其各自的引用。
            if (name != row.name && key in occupied) return@map row
            val useDefaultIcon = row.icon.isBlank() || (row.icon == "category" && name != row.name) ||
                row.icon in LEGACY_CATEGORY_ICONS[key].orEmpty()
            val icon = if (useDefaultIcon) {
                PresetCatalog.categoryStyle(name)?.first ?: row.icon
            } else row.icon
            val updated = row.copy(name = name, icon = icon)
            val source = byId[row.parentId]?.takeIf { it.isSystem } ?: return@map updated
            // 只有旧标题能触发换组，后续用户主动移回时尊重其选择。
            if (name == row.name && PresetCatalog.canonicalName(source.name, source.type) == source.name) return@map updated
            val targetName = PresetCatalog.movedParent(source.name, name, row.type) ?: return@map updated
            val target = roots[targetName to row.type] ?: return@map updated
            val group = PresetCatalog.categories.first { it.name == targetName && it.type == row.type }
            val index = group.children.indexOfFirst { it.name == name }
            updated.copy(
                parentId = target.id,
                colorHex = if (row.colorHex == source.colorHex) target.colorHex else row.colorHex,
                sortOrder = if (row.sortOrder == group.children[index].previousOrder) group.sortOrder + index + 1 else row.sortOrder
            )
        }
    }

    internal fun upgradeTag(row: TagEntity): TagEntity {
        if (!row.isSystem) return row
        val spec = PresetCatalog.tagByName[row.name.lowercase()] ?: return row
        val replaceIcon = row.icon.isBlank() || row.icon in LEGACY_TAG_ICONS[row.name].orEmpty()
        return row.copy(
            icon = if (replaceIcon) spec.icon else row.icon,
            groupName = if (row.groupName.isBlank() || row.groupName == spec.previousGroup) spec.groupName else row.groupName,
            colorHex = if (row.name == "饿了么" && (row.colorHex == 0xFFF59E0BL || row.colorHex == 0xFF0097FFL)) {
                spec.colorHex
            } else row.colorHex
        )
    }

    private suspend fun remapCategoryReferences(
        fromId: Long,
        toId: Long,
        transactionDao: TransactionDao?,
        budgetDao: BudgetDao?,
        recurringRuleDao: RecurringRuleDao?,
        installmentPlanDao: InstallmentPlanDao?
    ) {
        if (fromId <= 0L || toId <= 0L || fromId == toId) return
        if (transactionDao != null) {
            val affectedTxIds = transactionDao.getAll()
                .asSequence()
                .filter { it.categoryId == fromId }
                .map { it.id }
                .toList()
            if (affectedTxIds.isNotEmpty()) {
                transactionDao.updateCategoryForIds(affectedTxIds, toId)
            }
        }
        if (budgetDao != null) {
            for (budget in budgetDao.getAll()) {
                if (budget.categoryId == fromId) {
                    budgetDao.update(budget.copy(categoryId = toId))
                }
            }
        }
        if (recurringRuleDao != null) {
            for (rule in recurringRuleDao.getAll()) {
                if (rule.categoryId == fromId) {
                    recurringRuleDao.update(rule.copy(categoryId = toId))
                }
            }
        }
        if (installmentPlanDao != null) {
            for (plan in installmentPlanDao.getAll()) {
                if (plan.categoryId == fromId) {
                    installmentPlanDao.update(plan.copy(categoryId = toId))
                }
            }
        }
    }

    suspend fun ensurePresetCategories(
        categoryDao: CategoryDao,
        transactionDao: TransactionDao? = null,
        budgetDao: BudgetDao? = null,
        recurringRuleDao: RecurringRuleDao? = null,
        installmentPlanDao: InstallmentPlanDao? = null,
        dismissedKeys: Set<String> = emptySet()
    ): Int {
        val normalizedDismissed = dismissedKeys.asSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .map { entry ->
                val sep = entry.indexOf("::")
                if (sep > 0) {
                    entry.substring(0, sep).uppercase(Locale.ROOT) + "::" + entry.substring(sep + 2).trim()
                } else {
                    entry
                }
            }
            .toSet()
        val before = categoryDao.getAll().toMutableList()
        val roots = before.filter { it.parentId == null }
        var addedCount = 0

        // 先补全一级分类，避免将同名的自定义二级分类用作父级；已主动删除的一级系统分类不再复活。
        val parentIds = buildMap<Pair<String, String>, Long> {
            for (group in PresetCatalog.categories) {
                val key = group.name to group.type
                val existing = roots.firstOrNull { it.isSystem && it.type == group.type && it.name == group.name }
                    ?: roots.firstOrNull { it.isSystem && it.type == group.type && it.name == group.previousName }
                    ?: roots.firstOrNull { it.type == group.type && it.name == group.name }
                if (existing != null) {
                    put(key, existing.id)
                    continue
                }
                val dismissedKey = "${group.type.uppercase(Locale.ROOT)}::${group.name}"
                if (dismissedKey in normalizedDismissed) {
                    continue
                }
                val parent = CategoryEntity(
                    name = group.name,
                    type = group.type,
                    icon = group.icon,
                    colorHex = group.colorHex,
                    sortOrder = group.sortOrder,
                    isSystem = true
                )
                val id = categoryDao.insert(parent)
                before.add(parent.copy(id = id))
                addedCount++
                put(key, id)
            }
        }

        val existingByKey = LinkedHashMap<Pair<String, String>, CategoryEntity>(before.size)
        upgradeCategories(before).forEachIndexed { index, cat ->
            if (before[index] != cat) categoryDao.update(cat)
            val key = cat.name to cat.type
            if (key !in existingByKey || cat.isSystem) existingByKey[key] = cat
        }
        for (group in PresetCatalog.categories) {
            val parentId = parentIds[group.name to group.type] ?: continue
            group.children.forEachIndexed { index, child ->
                val key = child.name to group.type
                if (key in existingByKey) return@forEachIndexed
                val dismissedChildKey = "${group.type.uppercase(Locale.ROOT)}::${child.name}"
                if (dismissedChildKey in normalizedDismissed) return@forEachIndexed
                val entity = CategoryEntity(
                    parentId = parentId,
                    name = child.name,
                    type = group.type,
                    icon = child.icon,
                    colorHex = group.colorHex,
                    sortOrder = group.sortOrder + index + 1,
                    isSystem = true
                )
                existingByKey[key] = entity.copy(id = categoryDao.insert(entity))
                addedCount++
            }
        }

        // 无损移除历史版本中与一级分类重叠的系统子分类（如 “其他支出/其他杂项”），并将关联记录归并到父分类
        val fallbackOtherExpenseId = parentIds["其他支出" to TransactionType.EXPENSE]
        for (removedKey in REMOVED_DUPLICATE_SYSTEM_CATEGORIES) {
            val legacy = existingByKey[removedKey] ?: continue
            if (!legacy.isSystem) continue
            if (fallbackOtherExpenseId != null && legacy.id > 0L) {
                remapCategoryReferences(
                    fromId = legacy.id,
                    toId = fallbackOtherExpenseId,
                    transactionDao = transactionDao,
                    budgetDao = budgetDao,
                    recurringRuleDao = recurringRuleDao,
                    installmentPlanDao = installmentPlanDao
                )
            }
            categoryDao.deleteById(legacy.id)
            existingByKey.remove(removedKey)
        }

        // 无损合并历史导入产生的同义一级分类（如 “居家生活” -> “居家缴费”，“购物消费” -> “日用购物”）
        val postSeedCategories = categoryDao.getAll()
        val topLevelByNameAndType = LinkedHashMap<Pair<String, String>, CategoryEntity>()
        for (cat in postSeedCategories) {
            if (cat.parentId != null) continue
            val key = cat.name.trim() to cat.type.trim().uppercase(Locale.ROOT)
            val prev = topLevelByNameAndType[key]
            if (prev == null || (!prev.isSystem && cat.isSystem)) {
                topLevelByNameAndType[key] = cat
            }
        }
        val childrenByParentId = postSeedCategories
            .filter { it.parentId != null }
            .groupBy { it.parentId!! }
        val targetChildrenByParentId = HashMap<Long, MutableMap<String, CategoryEntity>>()
        val preMergeLegacyParentIconByChildId = HashMap<Long, String>()

        for (cat in postSeedCategories) {
            if (cat.isSystem || cat.parentId != null || cat.id <= 0L) continue
            val typeNormalized = cat.type.trim().uppercase(Locale.ROOT)
            val canonicalName = SYNONYM_IMPORTED_PARENT_MAP[cat.name.trim() to typeNormalized] ?: continue
            val targetParent = topLevelByNameAndType[canonicalName to typeNormalized] ?: continue
            if (targetParent.id == cat.id) continue

            remapCategoryReferences(
                fromId = cat.id,
                toId = targetParent.id,
                transactionDao = transactionDao,
                budgetDao = budgetDao,
                recurringRuleDao = recurringRuleDao,
                installmentPlanDao = installmentPlanDao
            )

            val targetChildren = targetChildrenByParentId.getOrPut(targetParent.id) {
                val map = LinkedHashMap<String, CategoryEntity>()
                for (existingChild in childrenByParentId[targetParent.id].orEmpty()) {
                    val norm = existingChild.name.trim().lowercase(Locale.ROOT)
                    val prev = map[norm]
                    if (prev == null || (!prev.isSystem && existingChild.isSystem)) {
                        map[norm] = existingChild
                    }
                }
                map
            }

            for (child in childrenByParentId[cat.id].orEmpty()) {
                preMergeLegacyParentIconByChildId[child.id] = cat.icon
                val childNorm = child.name.trim().lowercase(Locale.ROOT)
                val existingTargetChild = targetChildren[childNorm]
                if (existingTargetChild != null) {
                    remapCategoryReferences(
                        fromId = child.id,
                        toId = existingTargetChild.id,
                        transactionDao = transactionDao,
                        budgetDao = budgetDao,
                        recurringRuleDao = recurringRuleDao,
                        installmentPlanDao = installmentPlanDao
                    )
                    categoryDao.deleteById(child.id)
                } else {
                    val nextColorHex = if (
                        child.colorHex == DEFAULT_CATEGORY_COLOR_HEX ||
                        child.colorHex == cat.colorHex
                    ) {
                        targetParent.colorHex
                    } else {
                        child.colorHex
                    }
                    val reparented = child.copy(
                        parentId = targetParent.id,
                        colorHex = nextColorHex
                    )
                    categoryDao.update(reparented)
                    targetChildren[childNorm] = reparented
                }
            }

            categoryDao.deleteById(cat.id)
        }

        // 自动修复非系统分类空白/占位/继承父级/旧版误判图标，并在同级作用域内防止撞图
        val postMergeCategories = categoryDao.getAll()
        val categoryById = postMergeCategories.associateBy { it.id }
        val usedIconsByScope = HashMap<String, MutableSet<String>>()

        fun scopeKeyFor(cat: CategoryEntity): String = if (cat.parentId == null) {
            "ROOT::${cat.type.trim().uppercase(Locale.ROOT)}"
        } else {
            "PARENT::${cat.parentId}"
        }

        fun needsIconRepair(cat: CategoryEntity, parent: CategoryEntity?): Boolean {
            if (cat.isSystem) return false
            val icon = cat.icon.trim()
            if (icon.isEmpty() || icon == "category" || icon.startsWith("tag_")) return true
            if (parent != null && icon == parent.icon.trim()) return true
            val legacyParentIcon = preMergeLegacyParentIconByChildId[cat.id]?.trim()
            if (!legacyParentIcon.isNullOrEmpty() && icon == legacyParentIcon) return true
            return icon in LEGACY_MISINFERRED_IMPORTED_ICONS[cat.name.trim()].orEmpty()
        }

        val iconRepairTargets = mutableListOf<CategoryEntity>()
        val colorOnlyRepairTargets = mutableListOf<CategoryEntity>()

        for (cat in postMergeCategories) {
            val parent = cat.parentId?.let { categoryById[it] }
            val scopeKey = scopeKeyFor(cat)
            val scopeUsed = usedIconsByScope.getOrPut(scopeKey) { HashSet() }
            if (parent != null) {
                val pIcon = parent.icon.trim()
                if (pIcon.isNotEmpty()) scopeUsed.add(pIcon)
            }
            if (cat.isSystem || !needsIconRepair(cat, parent)) {
                val icon = cat.icon.trim()
                if (icon.isNotEmpty()) scopeUsed.add(icon)
                if (!cat.isSystem && parent != null && cat.colorHex == DEFAULT_CATEGORY_COLOR_HEX) {
                    colorOnlyRepairTargets.add(cat)
                }
            } else {
                iconRepairTargets.add(cat)
            }
        }

        val orderedIconRepairTargets = iconRepairTargets.sortedWith(
            compareBy<CategoryEntity> { if (it.parentId == null) 0 else 1 }
                .thenBy { if (RecordUsageRanker.suggestCategoryIconCandidates(it.name).isNotEmpty()) 0 else 1 }
        )
        val repairedParentIcons = HashMap<Long, String>()

        for (cat in orderedIconRepairTargets) {
            val parent = cat.parentId?.let { categoryById[it] }
            val parentIcon = parent?.let { repairedParentIcons[it.id] ?: it.icon }.orEmpty()
            val scopeKey = scopeKeyFor(cat)
            val scopeUsed = usedIconsByScope.getOrPut(scopeKey) { HashSet() }
            val newIcon = pickDistinctImportedCategoryIcon(
                name = cat.name,
                parentIcon = parentIcon,
                siblingUsedIcons = scopeUsed
            )
            scopeUsed.add(newIcon)
            if (cat.parentId == null) {
                repairedParentIcons[cat.id] = newIcon
            }
            val nextColorHex = if (parent != null && cat.colorHex == DEFAULT_CATEGORY_COLOR_HEX) {
                parent.colorHex
            } else {
                cat.colorHex
            }
            if (newIcon != cat.icon || nextColorHex != cat.colorHex) {
                categoryDao.update(cat.copy(icon = newIcon, colorHex = nextColorHex))
            }
        }

        for (cat in colorOnlyRepairTargets) {
            val parent = cat.parentId?.let { categoryById[it] } ?: continue
            if (cat.colorHex != parent.colorHex) {
                categoryDao.update(cat.copy(colorHex = parent.colorHex))
            }
        }

        return addedCount
    }

    suspend fun ensurePresetTags(
        db: KairoDatabase,
        dismissedNames: Set<String> = emptySet()
    ): Int =
        ensurePresetTags(db.tagDao(), dismissedNames = dismissedNames)

    suspend fun ensurePresetTags(
        tagDao: TagDao,
        dismissedNames: Set<String> = emptySet()
    ): Int {
        val normalizedDismissed = dismissedNames.asSequence()
            .map { it.trim().lowercase(Locale.ROOT) }
            .filter { it.isNotEmpty() }
            .toSet()
        val allExisting = tagDao.getAll()
        val existingByName = HashMap<String, TagEntity>(allExisting.size)
        for (tag in allExisting) {
            if (tag.isSystem && tag.name in REMOVED_DUPLICATE_SYSTEM_TAGS) {
                tagDao.deleteById(tag.id)
            } else {
                existingByName[tag.name] = tag
            }
        }

        val toInsert = mutableListOf<TagEntity>()
        for (spec in PresetCatalog.tags) {
            val existing = existingByName[spec.name]
            if (existing == null) {
                if (spec.name.lowercase(Locale.ROOT) in normalizedDismissed) {
                    continue
                }
                val entity = TagEntity(
                    name = spec.name,
                    groupName = spec.groupName,
                    colorHex = spec.colorHex,
                    sortOrder = spec.sortOrder,
                    isSystem = true,
                    icon = spec.icon
                )
                toInsert.add(entity)
                existingByName[spec.name] = entity
            } else {
                val upgraded = upgradeTag(existing)
                if (upgraded != existing) tagDao.update(upgraded)
            }
        }
        if (toInsert.isNotEmpty()) {
            tagDao.insertAll(toInsert)
        }

        // 自动为历史遗留的空白图标非系统标签补全风格图标，优先避免与现有标签撞图
        val allAfterSeed = tagDao.getAll()
        val usedTagIcons = HashSet<String>(allAfterSeed.size).apply {
            for (tag in allAfterSeed) {
                val clean = tag.icon.trim()
                if (clean.isNotEmpty()) add(clean)
            }
        }
        for (tag in allAfterSeed) {
            if (tag.isSystem || tag.icon.isNotBlank()) continue
            val suggested = RecordUsageRanker.suggestTagStyle(tag.name).first.trim()
            val resolvedIcon = if (suggested.isNotEmpty() && suggested !in usedTagIcons) {
                suggested
            } else {
                TAG_REPAIR_FALLBACK_ICONS.firstOrNull { it !in usedTagIcons }
                    ?: suggested.ifEmpty { "sell" }
            }
            usedTagIcons.add(resolvedIcon)
            val group = if (tag.groupName.isBlank() || tag.groupName == "自定义") {
                RecordUsageRanker.suggestTagGroup(tag.name)
            } else tag.groupName
            tagDao.update(tag.copy(icon = resolvedIcon, groupName = group))
        }

        return toInsert.size
    }

    suspend fun ensureAccountsAndTransitCard(
        db: KairoDatabase,
        seedInitialDefaults: Boolean = true,
        seedTransitCardIfMissing: Boolean = true
    ) {
        ensureAccountsAndTransitCard(
            accountDao = db.accountDao(),
            aliasDao = db.accountAliasDao(),
            seedInitialDefaults = seedInitialDefaults,
            seedTransitCardIfMissing = seedTransitCardIfMissing
        )
    }

    suspend fun ensureAccountsAndTransitCard(
        accountDao: AccountDao,
        aliasDao: AccountAliasDao,
        seedInitialDefaults: Boolean = true,
        seedTransitCardIfMissing: Boolean = true
    ) {
        val existingAccounts = accountDao.getAll()
        if (existingAccounts.isEmpty()) {
            if (!seedInitialDefaults) return
            val wechatId = accountDao.insert(
                AccountEntity(
                    name = "微信零钱",
                    groupType = AccountGroup.WALLET,
                    currencyCode = "CNY",
                    balanceMicros = 0L,
                    icon = "chat",
                    colorHex = 0xFF07C160L,
                    sortOrder = 10
                )
            )
            val alipayId = accountDao.insert(
                AccountEntity(
                    name = "支付宝",
                    groupType = AccountGroup.WALLET,
                    currencyCode = "CNY",
                    balanceMicros = 0L,
                    icon = "account_balance_wallet",
                    colorHex = 0xFF1677FFL,
                    sortOrder = 20
                )
            )
            val transitId = accountDao.insert(createDefaultTransitCardAccount())
            val cashId = accountDao.insert(
                AccountEntity(
                    name = "现金",
                    groupType = AccountGroup.WALLET,
                    currencyCode = "CNY",
                    balanceMicros = 0L,
                    icon = "payments",
                    colorHex = 0xFF0F766EL,
                    sortOrder = 30
                )
            )
            val debitId = accountDao.insert(
                AccountEntity(
                    name = "银行储蓄卡",
                    groupType = AccountGroup.DEBIT,
                    currencyCode = "CNY",
                    balanceMicros = 0L,
                    icon = "account_balance",
                    colorHex = 0xFF0B57D0L,
                    sortOrder = 40
                )
            )
            val creditId = accountDao.insert(
                AccountEntity(
                    name = "全币种信用卡",
                    groupType = AccountGroup.CREDIT,
                    currencyCode = "CNY",
                    balanceMicros = 0L,
                    creditLimitMicros = 50_000L * MoneyAmount.AMOUNT_SCALE,
                    billingDay = 5,
                    repaymentDay = 23,
                    icon = "credit_card",
                    colorHex = 0xFFDC2626L,
                    sortOrder = 50
                )
            )
            val usdId = accountDao.insert(
                AccountEntity(
                    name = "美元账户 (USD)",
                    groupType = AccountGroup.FOREIGN,
                    currencyCode = "USD",
                    balanceMicros = 0L,
                    icon = "attach_money",
                    colorHex = 0xFF1D4ED8L,
                    sortOrder = 60
                )
            )
            val eurId = accountDao.insert(
                AccountEntity(
                    name = "欧元账户 (EUR)",
                    groupType = AccountGroup.FOREIGN,
                    currencyCode = "EUR",
                    balanceMicros = 0L,
                    icon = "euro",
                    colorHex = 0xFF0369A1L,
                    sortOrder = 70
                )
            )
            val gbpId = accountDao.insert(
                AccountEntity(
                    name = "英镑账户 (GBP)",
                    groupType = AccountGroup.FOREIGN,
                    currencyCode = "GBP",
                    balanceMicros = 0L,
                    icon = "currency_pound",
                    colorHex = 0xFF6D28D9L,
                    sortOrder = 80
                )
            )

            aliasDao.insertAll(
                listOf(
                    AccountAliasEntity(accountId = wechatId, matchType = AliasMatchType.PACKAGE, pattern = "com.tencent.mm", priority = 100),
                    AccountAliasEntity(accountId = wechatId, matchType = AliasMatchType.KEYWORD, pattern = "微信支付", priority = 80),
                    AccountAliasEntity(accountId = wechatId, matchType = AliasMatchType.KEYWORD, pattern = "零钱", priority = 70),
                    AccountAliasEntity(accountId = alipayId, matchType = AliasMatchType.PACKAGE, pattern = "com.eg.android.AlipayGphone", priority = 100),
                    AccountAliasEntity(accountId = alipayId, matchType = AliasMatchType.KEYWORD, pattern = "支付宝", priority = 85),
                    AccountAliasEntity(accountId = alipayId, matchType = AliasMatchType.KEYWORD, pattern = "余额宝", priority = 80),
                    AccountAliasEntity(accountId = alipayId, matchType = AliasMatchType.KEYWORD, pattern = "花呗", priority = 75),
                    AccountAliasEntity(accountId = debitId, matchType = AliasMatchType.KEYWORD, pattern = "储蓄卡", priority = 60),
                    AccountAliasEntity(accountId = creditId, matchType = AliasMatchType.KEYWORD, pattern = "信用卡", priority = 65),
                    AccountAliasEntity(accountId = creditId, matchType = AliasMatchType.KEYWORD, pattern = "Visa", priority = 60),
                    AccountAliasEntity(accountId = creditId, matchType = AliasMatchType.KEYWORD, pattern = "Mastercard", priority = 60),
                    AccountAliasEntity(accountId = usdId, matchType = AliasMatchType.KEYWORD, pattern = "美元账户", priority = 70),
                    AccountAliasEntity(accountId = eurId, matchType = AliasMatchType.KEYWORD, pattern = "欧元账户", priority = 70),
                    AccountAliasEntity(accountId = gbpId, matchType = AliasMatchType.KEYWORD, pattern = "英镑账户", priority = 70),
                    AccountAliasEntity(accountId = cashId, matchType = AliasMatchType.KEYWORD, pattern = "现金", priority = 40)
                )
            )
            ensureMissingTransitAliases(transitId, aliasDao)
            return
        }

        val transitAccount = existingAccounts.firstOrNull { account ->
            TRANSIT_ACCOUNT_NAME_KEYWORDS.any { keyword ->
                account.name.contains(keyword, ignoreCase = true)
            }
        }
        val transitAccountId = transitAccount?.id ?: if (seedTransitCardIfMissing) {
            accountDao.insert(createDefaultTransitCardAccount())
        } else {
            return
        }
        ensureMissingTransitAliases(transitAccountId, aliasDao)
    }

    private fun createDefaultTransitCardAccount() = AccountEntity(
        name = "公交卡",
        groupType = AccountGroup.WALLET,
        currencyCode = "CNY",
        balanceMicros = 0L,
        icon = "directions_bus",
        colorHex = 0xFF0284C7L,
        sortOrder = 25
    )

    private suspend fun ensureMissingTransitAliases(
        transitAccountId: Long,
        aliasDao: AccountAliasDao
    ) {
        val existingKeys = aliasDao.getAll().mapTo(HashSet()) { alias ->
            aliasKey(alias.matchType, alias.pattern)
        }
        val toInsert = mutableListOf<AccountAliasEntity>()
        for (spec in TRANSIT_ALIASES) {
            if (existingKeys.add(aliasKey(spec.matchType, spec.pattern))) {
                toInsert.add(
                    AccountAliasEntity(
                        accountId = transitAccountId,
                        matchType = spec.matchType,
                        pattern = spec.pattern,
                        priority = spec.priority
                    )
                )
            }
        }
        if (toInsert.isNotEmpty()) {
            aliasDao.insertAll(toInsert)
        }
    }

    private fun aliasKey(matchType: String, pattern: String): String =
        "${matchType.trim().uppercase(Locale.ROOT)}::${pattern.trim().lowercase(Locale.ROOT)}"

    suspend fun ensureFallbackRates(exchangeRateDao: ExchangeRateDao) {
        val existingPairs = exchangeRateDao.getAll().mapTo(HashSet()) { rate ->
            "${rate.baseCurrency.trim().uppercase(Locale.ROOT)}->${rate.targetCurrency.trim().uppercase(Locale.ROOT)}"
        }
        val today = LocalDate.now(ZoneId.systemDefault()).toString()
        val now = System.currentTimeMillis()
        val missingRates = mutableListOf<ExchangeRateEntity>()
        for (info in CurrencyCatalog.all) {
            if (info.code == CurrencyCatalog.DEFAULT_BASE_CURRENCY) continue
            val toCny = info.fallbackRateToCnyMicros
            val fromCny = MoneyAmount.invertRate(toCny)
            val forwardKey = "${info.code}->${CurrencyCatalog.DEFAULT_BASE_CURRENCY}"
            if (existingPairs.add(forwardKey)) {
                missingRates.add(
                    ExchangeRateEntity(
                        baseCurrency = info.code,
                        targetCurrency = CurrencyCatalog.DEFAULT_BASE_CURRENCY,
                        rateMicros = toCny,
                        date = today,
                        source = "BUILTIN",
                        updatedAt = now
                    )
                )
            }
            val reverseKey = "${CurrencyCatalog.DEFAULT_BASE_CURRENCY}->${info.code}"
            if (existingPairs.add(reverseKey)) {
                missingRates.add(
                    ExchangeRateEntity(
                        baseCurrency = CurrencyCatalog.DEFAULT_BASE_CURRENCY,
                        targetCurrency = info.code,
                        rateMicros = fromCny,
                        date = today,
                        source = "BUILTIN",
                        updatedAt = now
                    )
                )
            }
        }
        if (missingRates.isNotEmpty()) {
            exchangeRateDao.upsertAll(missingRates)
        }
    }

    suspend fun ensurePresetParseRules(db: KairoDatabase) {
        ensurePresetParseRules(db.parseRuleDao())
    }

    suspend fun ensurePresetParseRules(parseRuleDao: ParseRuleDao) {
        val existingRules = parseRuleDao.getAll()
        val legacyRuleName = "小米钱包/NFC公交卡刷卡扣费通知"
        val unifiedRuleName = "手机钱包/NFC公交卡刷卡扣费通知"
        val hasUnifiedRule = existingRules.any { it.name == unifiedRuleName }
        if (!hasUnifiedRule) {
            existingRules.firstOrNull { it.isBuiltIn && it.name == legacyRuleName }?.let { legacy ->
                parseRuleDao.update(legacy.copy(name = unifiedRuleName))
            }
        }
        val latestRules = parseRuleDao.getAll()
        val presetByName = PRESET_PARSE_RULES.associateBy { it.name }
        val upgradeTargets = setOf(
            "银行外币消费通用规则(USD/EUR/GBP)",
            "英文境外卡/Wise/Revolut扣款通知"
        )
        for (existing in latestRules) {
            if (!existing.isBuiltIn || existing.name !in upgradeTargets) continue
            val target = presetByName[existing.name] ?: continue
            if (existing.regexPattern != target.regexPattern ||
                existing.channelType != target.channelType ||
                existing.defaultCategoryName != target.defaultCategoryName
            ) {
                parseRuleDao.update(
                    target.copy(
                        id = existing.id,
                        enabled = existing.enabled
                    )
                )
            }
        }
        val existingNames = latestRules.mapTo(HashSet()) { it.name }
        val toInsert = PRESET_PARSE_RULES.filter { existingNames.add(it.name) }
        if (toInsert.isNotEmpty()) {
            parseRuleDao.insertAll(toInsert)
        }
    }
}
