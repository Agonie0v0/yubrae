package com.yubrae.app.capture

import com.yubrae.app.core.contract.CaptureInput
import com.yubrae.app.core.model.MoneyAmount
import com.yubrae.app.data.db.AccountAliasEntity
import com.yubrae.app.data.db.AccountEntity
import com.yubrae.app.data.db.AccountGroup
import com.yubrae.app.data.db.AliasMatchType
import com.yubrae.app.data.db.CaptureChannel
import com.yubrae.app.data.db.CategoryEntity
import com.yubrae.app.data.db.DefaultSeedData
import com.yubrae.app.data.db.ParseRuleEntity
import com.yubrae.app.data.db.TagTextCodec
import com.yubrae.app.data.db.TransactionType
import com.yubrae.app.domain.RecordUsageRanker
import com.yubrae.app.ui.components.CartoonCategoryIcons
import com.yubrae.app.ui.components.KairoIcons
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class LocalRuleParserTest {

    private val parser = LocalRuleParser()
    private lateinit var accounts: List<AccountEntity>
    private lateinit var aliases: List<AccountAliasEntity>
    private lateinit var categories: List<CategoryEntity>
    private lateinit var rules: List<ParseRuleEntity>

    @Before
    fun setup() = runTest {
        val accountDao = FakeAccountDao()
        val aliasDao = FakeAccountAliasDao()
        val categoryDao = FakeCategoryDao()
        val ruleDao = FakeParseRuleDao()
        CaptureTestFixtures.seedFixtures(accountDao, aliasDao, categoryDao, ruleDao)

        accounts = accountDao.getAll()
        aliases = aliasDao.getEnabled()
        categories = categoryDao.getAll()
        rules = ruleDao.getEnabled()
    }

    @Test
    fun filtersNonFinancialNoiseNotificationsAndSms() {
        val noiseSamples = listOf(
            CaptureInput(CaptureChannel.SMS, "1069000", "短信", "【招商银行】验证码849201，您正在登录手机银行，5分钟内有效。"),
            CaptureInput(CaptureChannel.NOTIFICATION, "com.sf.express", "顺丰速运", "您的快件SF102938已到达菜鸟驿站，取件码6-2-108。"),
            CaptureInput(CaptureChannel.SMS, "95508", "短信", "【广发银行】恭喜您获得最高20万元分期额度，点击领取立减金，回TD退订。"),
            CaptureInput(CaptureChannel.NOTIFICATION, "com.android.updater", "系统更新", "HyperOS 2.0.10 版本更新下载完成，请重启安装。"),
            CaptureInput(CaptureChannel.SMS, "95555", "短信", "【招商银行】您的信用卡本期应还人民币3,450.00元，最后还款日每月23日。"),
            CaptureInput(CaptureChannel.NOTIFICATION, "com.cmbchina.app", "安全提醒", "您的账户已成功登录手机银行，如非本人操作请修改密码。")
        )

        noiseSamples.forEach { sample ->
            assertNull("Expected noise to return null: ${sample.content}", parser.parse(sample, rules, aliases, accounts, categories))
        }
    }

    @Test
    fun matchesWeChatAndAlipayRulesWithSmartCategoryAndPackageRouting() {
        val wechatInput = CaptureInput(
            channel = CaptureChannel.NOTIFICATION,
            sourcePackage = "com.tencent.mm",
            title = "微信支付",
            content = "微信支付：向星巴克付款32.00元"
        )
        val wechatDraft = parser.parse(wechatInput, rules, aliases, accounts, categories)
        assertNotNull(wechatDraft)
        assertEquals(TransactionType.EXPENSE, wechatDraft!!.type)
        assertEquals(MoneyAmount.parseToMicros("32.00"), wechatDraft.origAmountMicros)
        assertEquals("CNY", wechatDraft.origCurrency)
        assertEquals("星巴克", wechatDraft.merchant)
        assertEquals("餐饮美食", wechatDraft.categoryName)
        assertEquals("微信零钱", accounts.first { it.id == wechatDraft.accountId }.name)

        val alipayInput = CaptureInput(
            channel = CaptureChannel.NOTIFICATION,
            sourcePackage = "com.eg.android.AlipayGphone",
            title = "支付宝",
            content = "你向滴滴出行付款28.60元"
        )
        val alipayDraft = parser.parse(alipayInput, rules, aliases, accounts, categories)
        assertNotNull(alipayDraft)
        assertEquals(TransactionType.EXPENSE, alipayDraft!!.type)
        assertEquals(MoneyAmount.parseToMicros("28.60"), alipayDraft.origAmountMicros)
        assertEquals("滴滴出行", alipayDraft.merchant)
        assertEquals("交通出行", alipayDraft.categoryName)
        assertEquals("支付宝", accounts.first { it.id == alipayDraft.accountId }.name)
    }

    @Test
    fun parsesForeignCurrencySmsAndRoutesByCardLast4() {
        val smsInput = CaptureInput(
            channel = CaptureChannel.SMS,
            sourcePackage = "95555",
            title = "短信 (95555)",
            content = "【招商银行】您尾号6688信用卡03月15日消费USD 15.00（折合人民币108.68元），商户：OpenAI"
        )
        val draft = parser.parse(smsInput, rules, aliases, accounts, categories)
        assertNotNull(draft)
        assertEquals(TransactionType.EXPENSE, draft!!.type)
        assertEquals(MoneyAmount.parseToMicros("15.00"), draft.origAmountMicros)
        assertEquals("USD", draft.origCurrency)
        assertEquals("6688", draft.accountHint)
        assertEquals("OpenAI", draft.merchant)
        assertEquals("数字订阅", draft.categoryName)
        assertEquals("招商信用卡6688", accounts.first { it.id == draft.accountId }.name)
    }

    @Test
    fun parsesEurAndGbpNotificationsAndSalaryIncomeWithoutConfusingBalance() {
        val eurInput = CaptureInput(
            channel = CaptureChannel.NOTIFICATION,
            sourcePackage = "com.revolut.revolut",
            title = "Revolut EUR",
            content = "You spent €24.50 at Hetzner"
        )
        val eurDraft = parser.parse(eurInput, rules, aliases, accounts, categories)
        assertNotNull(eurDraft)
        assertEquals("EUR", eurDraft!!.origCurrency)
        assertEquals(MoneyAmount.parseToMicros("24.50"), eurDraft.origAmountMicros)
        assertEquals("Hetzner", eurDraft.merchant)
        assertEquals("数字订阅", eurDraft.categoryName)
        assertEquals("欧元账户 (EUR)", accounts.first { it.id == eurDraft.accountId }.name)

        val gbpInput = CaptureInput(
            channel = CaptureChannel.NOTIFICATION,
            sourcePackage = "com.monzo.app",
            title = "Monzo",
            content = "Card charged £18.00 at Sainsbury"
        )
        val gbpDraft = parser.parse(gbpInput, rules, aliases, accounts, categories)
        assertNotNull(gbpDraft)
        assertEquals("GBP", gbpDraft!!.origCurrency)
        assertEquals(MoneyAmount.parseToMicros("18.00"), gbpDraft.origAmountMicros)
        assertEquals("Sainsbury", gbpDraft.merchant)
        assertEquals("英镑账户 (GBP)", accounts.first { it.id == gbpDraft.accountId }.name)

        val salaryInput = CaptureInput(
            channel = CaptureChannel.SMS,
            sourcePackage = "95588",
            title = "短信 (95588)",
            content = "【工商银行】您尾号6688账户03月15日入账工资人民币12,500.00元，余额25,000.00元。"
        )
        val salaryDraft = parser.parse(salaryInput, rules, aliases, accounts, categories)
        assertNotNull(salaryDraft)
        assertEquals(TransactionType.INCOME, salaryDraft!!.type)
        assertEquals(MoneyAmount.parseToMicros("12500.00"), salaryDraft.origAmountMicros)
        assertEquals("CNY", salaryDraft.origCurrency)
        assertEquals("工资薪金", salaryDraft.categoryName)
    }

    @Test
    fun fallsBackToHeuristicParserWhenNoRegexRuleMatches() {
        val subwayInput = CaptureInput(
            channel = CaptureChannel.SHARE,
            sourcePackage = "share",
            title = "出行通知",
            content = "刚刚在地铁闸机扣款5.00元，可用余额95.00元"
        )
        val subwayDraft = parser.parse(subwayInput, rules, aliases, accounts, categories)
        assertNotNull(subwayDraft)
        assertEquals("LOCAL_HEURISTIC", subwayDraft!!.parserUsed)
        assertEquals(TransactionType.EXPENSE, subwayDraft.type)
        assertEquals(MoneyAmount.parseToMicros("5.00"), subwayDraft.origAmountMicros)
        assertEquals("CNY", subwayDraft.origCurrency)
        assertEquals("交通出行", subwayDraft.categoryName)

        val wiseSms = CaptureInput(
            channel = CaptureChannel.SMS,
            sourcePackage = "Wise",
            title = "Wise",
            content = "Wise alert: USD 12.99 debited for purchase at Anthropic"
        )
        val wiseDraft = parser.parse(wiseSms, rules, aliases, accounts, categories)
        assertNotNull(wiseDraft)
        assertTrue(wiseDraft!!.parserUsed.startsWith("LOCAL_"))
        assertEquals(TransactionType.EXPENSE, wiseDraft.type)
        assertEquals("USD", wiseDraft.origCurrency)
        assertEquals(MoneyAmount.parseToMicros("12.99"), wiseDraft.origAmountMicros)
        assertEquals("数字订阅", wiseDraft.categoryName)
        assertEquals("美元账户 (USD)", accounts.first { it.id == wiseDraft.accountId }.name)
    }

    @Test
    fun respectsRulePriorityDescendingWhenMultipleRulesMatch() {
        val customHighRule = ParseRuleEntity(
            id = 999L,
            name = "高优瑞幸专属规则",
            sourcePackage = "com.tencent.mm",
            channelType = "NOTIFICATION",
            regexPattern = "向(瑞幸咖啡)付款([0-9]+\\.[0-9]{2})元",
            transactionType = TransactionType.EXPENSE,
            amountGroup = 2,
            merchantGroup = 1,
            defaultCurrency = "CNY",
            defaultCategoryName = "餐饮美食",
            priority = 200
        )
        val input = CaptureInput(
            channel = CaptureChannel.NOTIFICATION,
            sourcePackage = "com.tencent.mm",
            title = "微信支付",
            content = "向瑞幸咖啡付款18.50元"
        )
        val draft = parser.parse(input, rules + customHighRule, aliases, accounts, categories)
        assertNotNull(draft)
        assertEquals("LOCAL_RULE:高优瑞幸专属规则", draft!!.parserUsed)
        assertEquals("瑞幸咖啡", draft.merchant)
        assertEquals(MoneyAmount.parseToMicros("18.50"), draft.origAmountMicros)
    }

    @Test
    fun parsesMiWalletTransitCardDecimalsAndIntegersStrippingBalanceAndInfersCommuteTag() = runTest {
        val fullAccDao = FakeAccountDao()
        val fullAliasDao = FakeAccountAliasDao()
        val fullCatDao = FakeCategoryDao()
        val fullRuleDao = FakeParseRuleDao()
        DefaultSeedData.ensureAccountsAndTransitCard(fullAccDao, fullAliasDao)
        DefaultSeedData.ensurePresetCategories(fullCatDao)
        DefaultSeedData.ensurePresetParseRules(fullRuleDao)

        val fullAccounts = fullAccDao.getAll()
        val fullAliases = fullAliasDao.getEnabled()
        val fullCategories = fullCatDao.getAll()
        val fullRules = fullRuleDao.getEnabled()

        val decimalInput = CaptureInput(
            channel = CaptureChannel.NOTIFICATION,
            sourcePackage = "com.miui.tsmclient",
            title = "重庆畅通卡",
            content = "刷卡消费2.50元，卡内余额38.50元"
        )
        val decimalDraft = parser.parse(decimalInput, fullRules, fullAliases, fullAccounts, fullCategories)
        assertNotNull(decimalDraft)
        assertEquals(TransactionType.EXPENSE, decimalDraft!!.type)
        assertEquals(MoneyAmount.parseToMicros("2.50"), decimalDraft.origAmountMicros)
        assertEquals("CNY", decimalDraft.origCurrency)
        assertEquals("重庆畅通卡", decimalDraft.merchant)
        assertEquals("地铁公交", decimalDraft.categoryName)
        assertEquals("公交卡", fullAccounts.first { it.id == decimalDraft.accountId }.name)
        assertEquals("通勤", decimalDraft.tags)

        val integerInput = CaptureInput(
            channel = CaptureChannel.NOTIFICATION,
            sourcePackage = "com.mipay.wallet",
            title = "小米钱包",
            content = "重庆畅通卡 本次扣费2元，卡内余额38.50元"
        )
        val integerDraft = parser.parse(integerInput, fullRules, fullAliases, fullAccounts, fullCategories)
        assertNotNull(integerDraft)
        assertEquals(MoneyAmount.parseToMicros("2.00"), integerDraft!!.origAmountMicros)
        assertEquals("重庆畅通卡", integerDraft.merchant)
        assertEquals("地铁公交", integerDraft.categoryName)
        assertEquals("公交卡", fullAccounts.first { it.id == integerDraft.accountId }.name)
        assertEquals("通勤", integerDraft.tags)

        val heuristicTransitInput = CaptureInput(
            channel = CaptureChannel.NOTIFICATION,
            sourcePackage = "com.miui.tsmclient",
            title = "小米钱包",
            content = "重庆畅通卡 出站扣费2元，卡内余额38.50元"
        )
        val heuristicDraft = parser.parse(heuristicTransitInput, emptyList(), fullAliases, fullAccounts, fullCategories)
        assertNotNull(heuristicDraft)
        assertEquals("LOCAL_HEURISTIC", heuristicDraft!!.parserUsed)
        assertEquals(MoneyAmount.parseToMicros("2.00"), heuristicDraft.origAmountMicros)
        assertEquals("重庆畅通卡", heuristicDraft.merchant)
        assertEquals("地铁公交", heuristicDraft.categoryName)
        assertEquals("通勤", heuristicDraft.tags)
    }

    @Test
    fun ignoresTransitEntryAndLowBalanceNoiseUnlessExplicitDeductionPresent() = runTest {
        val fullAccDao = FakeAccountDao()
        val fullAliasDao = FakeAccountAliasDao()
        val fullCatDao = FakeCategoryDao()
        val fullRuleDao = FakeParseRuleDao()
        DefaultSeedData.ensureAccountsAndTransitCard(fullAccDao, fullAliasDao)
        DefaultSeedData.ensurePresetCategories(fullCatDao)
        DefaultSeedData.ensurePresetParseRules(fullRuleDao)

        val fullAccounts = fullAccDao.getAll()
        val fullAliases = fullAliasDao.getEnabled()
        val fullCategories = fullCatDao.getAll()
        val fullRules = fullRuleDao.getEnabled()

        val transitNoiseSamples = listOf(
            CaptureInput(CaptureChannel.NOTIFICATION, "com.miui.tsmclient", "重庆畅通卡", "进站成功"),
            CaptureInput(CaptureChannel.NOTIFICATION, "com.mipay.wallet", "小米钱包", "已进站，闸机已开启，卡内余额38.50元"),
            CaptureInput(CaptureChannel.NOTIFICATION, "com.miui.tsmclient", "重庆畅通卡", "刷卡进站，请刷卡出站"),
            CaptureInput(CaptureChannel.NOTIFICATION, "com.miui.tsmclient", "重庆畅通卡", "余额不足，卡内余额1.20元，请及时充值"),
            CaptureInput(CaptureChannel.NOTIFICATION, "com.mipay.wallet", "小米钱包", "开卡成功，欢迎使用手机交通卡"),
            CaptureInput(CaptureChannel.NOTIFICATION, "com.xiaomi.pass", "小米智能卡", "NFC已开启")
        )
        transitNoiseSamples.forEach { sample ->
            assertNull(
                "Expected transit non-charge noise to return null: ${sample.content}",
                parser.parse(sample, fullRules, fullAliases, fullAccounts, fullCategories)
            )
        }

        val exitDeductWithLowBalanceWarning = CaptureInput(
            channel = CaptureChannel.NOTIFICATION,
            sourcePackage = "com.miui.tsmclient",
            title = "重庆畅通卡",
            content = "出站扣费2元，余额不足，请及时充值，卡内余额0.50元"
        )
        val draft = parser.parse(exitDeductWithLowBalanceWarning, fullRules, fullAliases, fullAccounts, fullCategories)
        assertNotNull(draft)
        assertEquals(MoneyAmount.parseToMicros("2.00"), draft!!.origAmountMicros)
        assertEquals("重庆畅通卡", draft.merchant)
        assertEquals("通勤", draft.tags)
    }

    @Test
    fun matchesExpandedSubcategoriesAndAutoTagsWithFullSeededCatalog() = runTest {
        val fullAccDao = FakeAccountDao()
        val fullAliasDao = FakeAccountAliasDao()
        val fullCatDao = FakeCategoryDao()
        val fullRuleDao = FakeParseRuleDao()
        DefaultSeedData.ensureAccountsAndTransitCard(fullAccDao, fullAliasDao)
        DefaultSeedData.ensurePresetCategories(fullCatDao)
        DefaultSeedData.ensurePresetParseRules(fullRuleDao)

        val fullAccounts = fullAccDao.getAll()
        val fullAliases = fullAliasDao.getEnabled()
        val fullCategories = fullCatDao.getAll()
        val fullRules = fullRuleDao.getEnabled()

        val catFoodDraft = parser.parse(
            CaptureInput(
                channel = CaptureChannel.NOTIFICATION,
                sourcePackage = "com.tencent.mm",
                title = "微信支付",
                content = "微信支付：向淘宝付款68.00元，购买皇家猫粮2kg"
            ),
            fullRules, fullAliases, fullAccounts, fullCategories
        )
        assertNotNull(catFoodDraft)
        assertEquals("宠物口粮", catFoodDraft!!.categoryName)
        assertEquals(listOf("淘宝"), TagTextCodec.parse(catFoodDraft.tags))

        val takeoutDraft = parser.parse(
            CaptureInput(
                channel = CaptureChannel.NOTIFICATION,
                sourcePackage = "com.tencent.mm",
                title = "微信支付",
                content = "微信支付：向美团外卖付款26.50元"
            ),
            fullRules, fullAliases, fullAccounts, fullCategories
        )
        assertNotNull(takeoutDraft)
        assertEquals("外卖", takeoutDraft!!.categoryName)
        assertEquals(listOf("美团"), TagTextCodec.parse(takeoutDraft.tags))

        val bookDraft = parser.parse(
            CaptureInput(
                channel = CaptureChannel.SMS,
                sourcePackage = "95555",
                title = "短信 (95555)",
                content = "【招商银行】您尾号6688信用卡消费USD 19.99，商户：Amazon 买书"
            ),
            fullRules, fullAliases, fullAccounts, fullCategories
        )
        assertNotNull(bookDraft)
        assertEquals("书籍资料", bookDraft!!.categoryName)
        assertTrue(TagTextCodec.parse(bookDraft.tags).contains("跨境"))
    }

    @Test
    fun resolvesChineseBreakfastAndDiningMerchantFirstWithoutGroceryOrPlatformHijack() = runTest {
        val fullAccDao = FakeAccountDao()
        val fullAliasDao = FakeAccountAliasDao()
        val fullCatDao = FakeCategoryDao()
        val fullRuleDao = FakeParseRuleDao()
        DefaultSeedData.ensureAccountsAndTransitCard(fullAccDao, fullAliasDao)
        DefaultSeedData.ensurePresetCategories(fullCatDao)
        DefaultSeedData.ensurePresetParseRules(fullRuleDao)

        val fullAccounts = fullAccDao.getAll()
        val fullAliases = fullAliasDao.getEnabled()
        val fullCategories = fullCatDao.getAll()
        val fullRules = fullRuleDao.getEnabled()

        val diningCases = listOf(
            "逍遥优质胡辣汤（**华）" to "三餐外食",
            "兰州牛肉面" to "三餐外食",
            "淮南牛肉汤" to "三餐外食",
            "鸡蛋灌饼" to "三餐外食",
            "永和大王" to "三餐外食",
            "生煎锅贴" to "三餐外食",
            "大米先生" to "三餐外食",
            "美团买菜 蔬菜鸡蛋" to "买菜做饭"
        )
        diningCases.forEach { (merchantText, expectedCategory) ->
            val draft = parser.parse(
                CaptureInput(
                    channel = CaptureChannel.NOTIFICATION,
                    sourcePackage = "com.tencent.mm",
                    title = "微信支付",
                    content = "微信支付：向${merchantText}付款15.00元"
                ),
                fullRules, fullAliases, fullAccounts, fullCategories
            )
            assertNotNull("Expected draft for $merchantText", draft)
            assertEquals("Unexpected category for $merchantText", expectedCategory, draft!!.categoryName)
        }

        // 商户优先匹配：即使 fullText 含淘宝/买菜等干扰词，具体餐馆商户名依然优先锁定餐饮
        val merchantFirstCategory = parser.resolveCategory(
            type = TransactionType.EXPENSE,
            merchant = "逍遥优质胡辣汤（**华）",
            fullText = "逍遥优质胡辣汤（**华） 淘宝闪购可叠加立减 买菜",
            ruleDefaultCategoryName = "其他支出",
            categories = fullCategories
        )
        assertEquals("三餐外食", merchantFirstCategory?.name)

        // 泛平台壳商户仍保留商品关键词匹配（如“淘宝买猫粮 -> 宠物口粮”）
        val taobaoCatFood = parser.parse(
            CaptureInput(
                channel = CaptureChannel.NOTIFICATION,
                sourcePackage = "com.tencent.mm",
                title = "微信支付",
                content = "微信支付：向淘宝付款68.00元，购买皇家猫粮2kg"
            ),
            fullRules, fullAliases, fullAccounts, fullCategories
        )
        assertEquals("宠物口粮", taobaoCatFood!!.categoryName)

        // 当用户自建了“早餐”分类时，中式早餐词条优先命中“早餐”
        val categoriesWithBreakfast = fullCategories + CategoryEntity(
            id = 9999L,
            name = "早餐",
            type = TransactionType.EXPENSE
        )
        listOf("逍遥优质胡辣汤（**华）", "鸡蛋灌饼", "永和大王", "生煎锅贴").forEach { breakfastMerchant ->
            val cat = parser.resolveCategory(
                type = TransactionType.EXPENSE,
                merchant = breakfastMerchant,
                fullText = breakfastMerchant,
                ruleDefaultCategoryName = "其他支出",
                categories = categoriesWithBreakfast
            )
            assertEquals("Expected custom 早餐 for $breakfastMerchant", "早餐", cat?.name)
        }
        val noodleCat = parser.resolveCategory(
            type = TransactionType.EXPENSE,
            merchant = "兰州牛肉面",
            fullText = "兰州牛肉面",
            ruleDefaultCategoryName = "其他支出",
            categories = categoriesWithBreakfast
        )
        assertEquals("三餐外食", noodleCat?.name)
    }

    @Test
    fun matchesRenamedChildBeforeParentAndHonorsExactCustomNames() {
        val parent = CategoryEntity(id = 1, name = "数字服务", type = TransactionType.EXPENSE)
        val current = parent.copy(id = 2, parentId = 1, name = "AI云服务")
        val previous = current.copy(id = 3, name = "AI与云服务", isSystem = false)
        val candidates = listOf(previous.name, parent.name)
        assertEquals(current, findBestCategoryMatch(candidates, listOf(parent, current)))
        assertEquals(previous, findBestCategoryMatch(candidates, listOf(parent, current, previous)))
        assertEquals(previous, findBestCategoryMatch(listOf(current.name), listOf(parent, previous)))
        assertEquals(current, findExactCategoryMatch("ai与云服务", listOf(parent, current)))
        assertEquals(previous, findExactCategoryMatch("ai云服务", listOf(parent, previous)))
    }

    @Test
    fun categoryPathsResolveCurrentAndLegacyNamesWithoutLeakingAcrossParents() = runTest {
        val dao = FakeCategoryDao()
        DefaultSeedData.ensurePresetCategories(dao)
        val presets = dao.getAll()
        val parent = presets.single { it.name == "数字服务" }
        val child = presets.single { it.name == "AI云服务" }
        val duplicate = child.copy(id = 1001, parentId = presets.single { it.name == "数码家电" }.id, isSystem = false)
        val literal = child.copy(id = 1002, name = "数字服务/AI云服务", isSystem = false)
        val pool = listOf(duplicate) + presets
        assertNull(findExactCategoryMatch("AI云服务", pool))
        val customParent = parent.copy(name = "工作-订阅", isSystem = false)
        assertEquals(child, findExactCategoryMatch("工作-订阅 / AI云服务", listOf(customParent, child)))
        assertEquals(child, findExactCategoryMatch("数字服务/AI云服务", pool))
        assertEquals(child, findExactCategoryMatch(" 数字订阅 > ai与云服务 ", pool))
        assertEquals(duplicate, findExactCategoryMatch("数码家电／AI云服务", pool))
        assertEquals(literal, findExactCategoryMatch(literal.name, pool + literal))
        assertEquals("机票船票", findExactCategoryMatch("差旅住宿/机票船票", pool)?.name)
        assertNull(findBestCategoryMatch(listOf("餐饮美食/AI云服务"), pool))
        assertNull(findBestCategoryMatch(listOf("会员"), pool))
        assertNull(findBestCategoryMatch(listOf(" ", "数"), pool))
        assertNull(parser.resolveCategory(TransactionType.INCOME, "", "支付宝到账", "", listOf(parent)))
        assertNull(parser.resolveCategory(TransactionType.EXPENSE, "", "无分类线索", "", listOf(parent)))
        assertNull(parser.resolveCategory(TransactionType.TRANSFER, "星巴克", "付款", "", pool))
        assertEquals("其他支出", parser.resolveCategory(TransactionType.EXPENSE, "", "无分类线索", "", pool)?.name)
    }

    @Test
    fun customRuleCategoryTakesPriorityAndGenericDefaultsStillUseTheMerchant() = runTest {
        val dao = FakeCategoryDao()
        DefaultSeedData.ensurePresetCategories(dao)
        val presets = dao.getAll()
        val input = CaptureInput(CaptureChannel.NOTIFICATION, "com.tencent.mm", "微信支付", "向星巴克付款20元")
        val custom = ParseRuleEntity(
            name = "客户茶歇", regexPattern = "向(星巴克)付款([0-9]+)元", amountGroup = 2, merchantGroup = 1,
            defaultCategoryName = "餐饮美食 / 聚餐请客", priority = 200
        )
        fun parse(default: String) = parser.parseExplicitRules(
            input, listOf(custom.copy(defaultCategoryName = default)), aliases, accounts, presets
        )
        assertEquals(presets.single { it.name == "聚餐宴请" }.id, parse(custom.defaultCategoryName)?.categoryId)
        assertEquals("咖啡茶饮", parse("其他支出")?.categoryName)
        assertEquals("咖啡茶饮", parse("基本工资")?.categoryName)
        assertEquals("咖啡茶饮", parse("已经删除的分类")?.categoryName)
    }

    @Test
    fun productPurposeBeatsOverlappingWordsPlatformsAndDeliveryAddresses() = runTest {
        val dao = FakeCategoryDao()
        DefaultSeedData.ensurePresetCategories(dao)
        val presets = dao.getAll()
        val samples = listOf(
            Triple("京东", "购买笔记本电脑", "手机电脑"),
            Triple("淘宝", "iPhone 手机壳", "数码配件"),
            Triple("支付宝", "手机充值", "话费宽带"),
            Triple("手机银行", "国家电网缴费", "水电燃气"),
            Triple("山姆会员商店", "会员专属 抽纸", "家居日用"),
            Triple("拼多多", "五星酒店同款浴巾 收货地址：人民医院地铁站", "家居日用"),
            Triple("淘宝", "儿童地铁玩具", "童装玩具"),
            Triple("停车费", "停车场服务费", "停车路费"),
            Triple("滴滴打车费", "车费", "打车"),
            Triple("携程旅行", "高铁火车票", "高铁火车"),
            Triple("飞猪", "预订飞机票", "机票船票"),
            Triple("同程旅行", "景区门票", "景点门票"),
            Triple("医保缴费", "城乡医疗保险", "医疗保险"),
            Triple("Lawson", "消费", "超市购物"),
            Triple("Uber Eats", "消费", "外卖"),
            Triple("AWS", "消费", "AI云服务")
        )
        for ((merchant, details, expected) in samples) {
            val category = parser.resolveCategory(TransactionType.EXPENSE, merchant, details, "", presets)
            assertEquals("$merchant $details", expected, category?.name)
        }
        assertFalse(parser.inferAutoTags("", "停车费", "停车场服务费", "停车路费").contains("通勤"))
    }

    @Test
    fun ignoresUnsettledPreviewsAndReadsWalletRefundsAsIncome() = runTest {
        val dao = FakeCategoryDao()
        DefaultSeedData.ensurePresetCategories(dao)
        val presets = dao.getAll()
        for (title in listOf("微信支付", "支付宝")) {
            fun parse(body: String) = parser.parse(
                CaptureInput(CaptureChannel.NOTIFICATION, "wallet", title, body), rules, aliases, accounts, presets
            )
            for (status in listOf("待付款", "支付失败", "扣款失败", "退款处理中", "已提交退款申请")) {
                assertNull(status, parse("$status 88.00元"))
            }
            val refund = parse("订单已取消，退款到账88.00元")
            assertEquals(TransactionType.INCOME, refund?.type)
            assertEquals("购物退款", refund?.categoryName)
            assertEquals(MoneyAmount.parseToMicros("88.00"), refund?.origAmountMicros)
            val transfer = parse("收到好友转账，收款到账88.00元")
            assertEquals(TransactionType.INCOME, transfer?.type)
            assertEquals("其他收入", transfer?.categoryName)
        }
        val partial = parser.parse(
            CaptureInput(CaptureChannel.SMS, "95555", "短信", "您尾号6688原消费100元，商户：闲鱼，退款到账20元"),
            rules, aliases, accounts, presets
        )
        assertEquals(TransactionType.INCOME, partial?.type)
        assertEquals("购物退款", partial?.categoryName)
        assertEquals(MoneyAmount.parseToMicros("20"), partial?.origAmountMicros)
    }

    @Test
    fun incompleteBodyWinsOverSuccessTitleAndRefundPreviewsWaitForSettlement() {
        val samples = listOf(
            "支付成功" to "付款失败，未支付88.00元",
            "微信支付成功" to "你向星巴克付款20元，交易已取消",
            "退款成功" to "退款处理中，原支付金额100元",
            "微信支付" to "退款成功 88.00元，预计3个工作日到账",
            "支付宝" to "原路退回 88.00元，预计3天到账"
        )
        for ((title, content) in samples) {
            val input = CaptureInput(CaptureChannel.NOTIFICATION, "com.tencent.mm", title, content)
            assertNull(content, parser.parse(input, rules, aliases, accounts, categories))
            assertFalse(content, parser.hasSettledRefundAmount("$title $content"))
        }
        for (text in listOf("原消费100元，退款到账20", "原消费100元，退款已入账金额：20", "已退款20")) {
            val input = CaptureInput(CaptureChannel.NOTIFICATION, "com.tencent.mm", "微信支付", text)
            assertTrue(text, parser.hasSettledRefundAmount(text))
            val refund = parser.parse(input, rules, aliases, accounts, categories)
            assertEquals(text, TransactionType.INCOME, refund?.type)
            assertEquals(text, MoneyAmount.parseToMicros("20"), refund?.origAmountMicros)
            assertEquals(text, "CNY", refund?.origCurrency)
        }
    }

    @Test
    fun classifiesMealsAndGiftsSeparately() = runTest {
        val dao = FakeCategoryDao()
        DefaultSeedData.ensurePresetCategories(dao)
        val presets = dao.getAll()
        fun classify(text: String) = parser.resolveCategory(TransactionType.EXPENSE, "", text, "", presets)?.name
        assertEquals("聚餐宴请", classify("周末请客吃饭"))
        assertEquals("赠送礼物", classify("朋友生日礼物"))
    }

    @Test
    fun distinguishesReceivedAndSentRedPacketsAcrossPlatforms() = runTest {
        val fullCatDao = FakeCategoryDao()
        DefaultSeedData.ensurePresetCategories(fullCatDao)
        val fullCategories = fullCatDao.getAll()

        val alipayReceiveRedPacketCat = parser.resolveCategory(
            type = TransactionType.INCOME,
            merchant = "",
            fullText = "收到口令红包 账户余额 红包",
            ruleDefaultCategoryName = "其他收入",
            categories = fullCategories
        )
        assertEquals("收到红包", alipayReceiveRedPacketCat?.name)

        val wechatReceiveRedPacketCat = parser.resolveCategory(
            type = TransactionType.INCOME,
            merchant = "微信红包",
            fullText = "微信红包 已存入零钱",
            ruleDefaultCategoryName = "其他收入",
            categories = fullCategories
        )
        assertEquals("收到红包", wechatReceiveRedPacketCat?.name)

        val alipaySendRedPacketCat = parser.resolveCategory(
            type = TransactionType.EXPENSE,
            merchant = "支付宝红包",
            fullText = "支付宝红包 发口令红包",
            ruleDefaultCategoryName = "其他支出",
            categories = fullCategories
        )
        assertEquals("红包礼金", alipaySendRedPacketCat?.name)

        val wechatSendRedPacketCat = parser.resolveCategory(
            type = TransactionType.EXPENSE,
            merchant = "微信红包",
            fullText = "微信红包 发红包",
            ruleDefaultCategoryName = "其他支出",
            categories = fullCategories
        )
        assertEquals("红包礼金", wechatSendRedPacketCat?.name)
    }

    @Test
    fun parsesSpdbForeignCurrencySmsAndNotificationWithSignatureMerchantAndCardLast4() = runTest {
        val fullAccDao = FakeAccountDao()
        val fullAliasDao = FakeAccountAliasDao()
        val fullCatDao = FakeCategoryDao()
        val fullRuleDao = FakeParseRuleDao()
        DefaultSeedData.ensureAccountsAndTransitCard(fullAccDao, fullAliasDao)
        DefaultSeedData.ensurePresetCategories(fullCatDao)
        DefaultSeedData.ensurePresetParseRules(fullRuleDao)

        val spdbCreditId = fullAccDao.insert(
            AccountEntity(
                name = "浦发信用卡1277",
                groupType = AccountGroup.CREDIT,
                currencyCode = "CNY"
            )
        )
        fullAliasDao.insert(
            AccountAliasEntity(
                accountId = spdbCreditId,
                matchType = AliasMatchType.CARD_LAST4,
                pattern = "1277",
                priority = 50
            )
        )
        // 同时存在 SGD 外币账户时，仍必须优先命中物理卡尾号 1277
        fullAccDao.insert(
            AccountEntity(
                name = "新加坡元账户 (SGD)",
                groupType = AccountGroup.FOREIGN,
                currencyCode = "SGD"
            )
        )

        val fullAccounts = fullAccDao.getAll()
        val fullAliases = fullAliasDao.getEnabled()
        val fullCategories = fullCatDao.getAll()
        val fullRules = fullRuleDao.getEnabled()

        val smsContent =
            "信用卡1277于12月2日2:11通过MASTER线路消费新加坡元0.38,记账金额以账单显示为准，详情 https://pf1.cn/A/DcU7Q【浦发银行】"
        val inputs = listOf(
            CaptureInput(
                channel = CaptureChannel.SMS,
                sourcePackage = "95528",
                title = "短信 (95528)",
                content = smsContent
            ),
            CaptureInput(
                channel = CaptureChannel.NOTIFICATION,
                sourcePackage = "com.android.mms",
                title = "95528",
                content = smsContent
            )
        )

        for (input in inputs) {
            for ((label, ruleSet) in listOf("fullRules" to fullRules, "heuristic" to emptyList())) {
                val draft = parser.parse(input, ruleSet, fullAliases, fullAccounts, fullCategories)
                assertNotNull("Expected draft for ${input.channel}/$label", draft)
                assertEquals(TransactionType.EXPENSE, draft!!.type)
                assertEquals(MoneyAmount.parseToMicros("0.38"), draft.origAmountMicros)
                assertEquals("SGD", draft.origCurrency)
                assertEquals("1277", draft.accountHint)
                assertEquals(spdbCreditId, draft.accountId)
                assertEquals("", draft.merchant)
                assertTrue(
                    "Expected 跨境 tag in ${draft.tags}",
                    TagTextCodec.parse(draft.tags).contains("跨境")
                )
            }
        }
    }

    @Test
    fun parsesChinesePrefixedIntegerForeignCurrencySmsAndCardVariants() = runTest {
        val fullAccDao = FakeAccountDao()
        val fullAliasDao = FakeAccountAliasDao()
        val fullCatDao = FakeCategoryDao()
        val fullRuleDao = FakeParseRuleDao()
        DefaultSeedData.ensureAccountsAndTransitCard(fullAccDao, fullAliasDao)
        DefaultSeedData.ensurePresetCategories(fullCatDao)
        DefaultSeedData.ensurePresetParseRules(fullRuleDao)

        val spdbCreditId = fullAccDao.insert(
            AccountEntity(name = "浦发信用卡1277", groupType = AccountGroup.CREDIT, currencyCode = "CNY")
        )
        val cmbDebitId = fullAccDao.insert(
            AccountEntity(name = "招商储蓄卡8899", groupType = AccountGroup.DEBIT, currencyCode = "CNY")
        )
        fullAliasDao.insertAll(
            listOf(
                AccountAliasEntity(accountId = spdbCreditId, matchType = AliasMatchType.CARD_LAST4, pattern = "1277", priority = 50),
                AccountAliasEntity(accountId = cmbDebitId, matchType = AliasMatchType.CARD_LAST4, pattern = "8899", priority = 50)
            )
        )

        val fullAccounts = fullAccDao.getAll()
        val fullAliases = fullAliasDao.getEnabled()
        val fullCategories = fullCatDao.getAll()
        val fullRules = fullRuleDao.getEnabled()

        val usdInput = CaptureInput(
            channel = CaptureChannel.SMS,
            sourcePackage = "95528",
            title = "短信 (95528)",
            content = "信用卡1277于12月2日消费美元20【浦发银行】"
        )
        val hkdInput = CaptureInput(
            channel = CaptureChannel.NOTIFICATION,
            sourcePackage = "com.android.mms",
            title = "95555",
            content = "储蓄卡8899消费港币100【招商银行】"
        )

        for (ruleSet in listOf(fullRules, emptyList())) {
            val usdDraft = parser.parse(usdInput, ruleSet, fullAliases, fullAccounts, fullCategories)
            assertNotNull(usdDraft)
            assertEquals(TransactionType.EXPENSE, usdDraft!!.type)
            assertEquals(MoneyAmount.parseToMicros("20.00"), usdDraft.origAmountMicros)
            assertEquals("USD", usdDraft.origCurrency)
            assertEquals("1277", usdDraft.accountHint)
            assertEquals(spdbCreditId, usdDraft.accountId)
            assertEquals("", usdDraft.merchant)
            assertTrue(TagTextCodec.parse(usdDraft.tags).contains("跨境"))

            val hkdDraft = parser.parse(hkdInput, ruleSet, fullAliases, fullAccounts, fullCategories)
            assertNotNull(hkdDraft)
            assertEquals(TransactionType.EXPENSE, hkdDraft!!.type)
            assertEquals(MoneyAmount.parseToMicros("100.00"), hkdDraft.origAmountMicros)
            assertEquals("HKD", hkdDraft.origCurrency)
            assertEquals("8899", hkdDraft.accountHint)
            assertEquals(cmbDebitId, hkdDraft.accountId)
            assertEquals("", hkdDraft.merchant)
            assertTrue(TagTextCodec.parse(hkdDraft.tags).contains("跨境"))
        }

        // 其他卡种前缀与无意义签名跳过、纯数字短号过滤
        assertEquals("2345", parser.extractAccountHint("借记卡2345消费人民币10元"))
        assertEquals("3456", parser.extractAccountHint("贷记卡3456消费10元"))
        assertEquals("4567", parser.extractAccountHint("银行卡4567消费10元"))
        assertEquals("5678", parser.extractAccountHint("账户5678消费10元"))
        assertEquals("6789", parser.extractAccountHint("账号6789消费10元"))
        assertEquals("", parser.extractMerchant("95528", "[温馨提示] 信用卡1277消费新台币300【浦发银行】"))
        assertEquals("", parser.extractMerchant("10690000", "消费瑞士法郎50"))
    }

    @Test
    fun doesNotMistakeAmountAfterCardWordOrLongDigitsAsCardLast4() = runTest {
        assertEquals("", parser.extractAccountHint("信用卡1277元"))
        assertEquals("", parser.extractAccountHint("消费信用卡1277元"))
        assertEquals("", parser.extractAccountHint("信用卡1277.50"))
        assertEquals("", parser.extractAccountHint("信用卡12778"))
        assertEquals("", parser.extractAccountHint("信用卡1277美元"))
        assertEquals("", parser.extractAccountHint("信用卡1277 元"))
        assertEquals("", parser.extractAccountHint("信用卡1277 USD"))
        assertEquals("1277", parser.extractAccountHint("尾号1277 人民币消费50元"))

        val accDao = FakeAccountDao()
        val aliasDao = FakeAccountAliasDao()
        val catDao = FakeCategoryDao()
        val ruleDao = FakeParseRuleDao()
        val walletId = accDao.insert(AccountEntity(name = "微信零钱", groupType = AccountGroup.WALLET, currencyCode = "CNY"))
        val generalCreditId = accDao.insert(AccountEntity(name = "全币种信用卡", groupType = AccountGroup.CREDIT, currencyCode = "CNY"))
        val credit1277Id = accDao.insert(AccountEntity(name = "浦发信用卡1277", groupType = AccountGroup.CREDIT, currencyCode = "CNY"))
        aliasDao.insert(
            AccountAliasEntity(accountId = credit1277Id, matchType = AliasMatchType.CARD_LAST4, pattern = "1277", priority = 50)
        )
        DefaultSeedData.ensurePresetCategories(catDao)
        DefaultSeedData.ensurePresetParseRules(ruleDao)

        val testAccounts = accDao.getAll()
        val testAliases = aliasDao.getEnabled()
        val testCategories = catDao.getAll()
        val fullRules = ruleDao.getEnabled()

        val input = CaptureInput(
            channel = CaptureChannel.SMS,
            sourcePackage = "95528",
            title = "95528",
            content = "【浦发银行】消费信用卡1277元"
        )
        for (ruleSet in listOf(fullRules, emptyList())) {
            val draft = parser.parse(input, ruleSet, testAliases, testAccounts, testCategories)
            assertNotNull(draft)
            assertEquals(MoneyAmount.parseToMicros("1277.00"), draft!!.origAmountMicros)
            assertEquals("CNY", draft.origCurrency)
            assertEquals("", draft.accountHint)
            // 不误命中尾号 1277 专属卡，且因包含“信用卡”短信上下文优先落通用信用卡账户而非微信零钱
            assertEquals(generalCreditId, draft.accountId)
            assertTrue(draft.accountId != credit1277Id && draft.accountId != walletId)
            assertEquals("", draft.merchant)
        }

        val mixedInput = CaptureInput(
            channel = CaptureChannel.SMS,
            sourcePackage = "95528",
            title = "95528",
            content = "【浦发银行】信用卡1277元消费50元"
        )
        for (ruleSet in listOf(fullRules, emptyList())) {
            val mixedDraft = parser.parse(mixedInput, ruleSet, testAliases, testAccounts, testCategories)
            assertNotNull(mixedDraft)
            assertEquals(MoneyAmount.parseToMicros("50.00"), mixedDraft!!.origAmountMicros)
            assertEquals("", mixedDraft.accountHint)
            assertEquals(generalCreditId, mixedDraft.accountId)
            val spaced = parser.parse(
                mixedInput.copy(content = "【浦发银行】信用卡1277 元消费50元"), ruleSet, testAliases, testAccounts, testCategories
            )
            assertEquals("", spaced?.accountHint)
            assertEquals(generalCreditId, spaced?.accountId)
            val amountOnly = parser.parse(
                input.copy(content = "【浦发银行】消费信用卡1277 元"), ruleSet, testAliases, testAccounts, testCategories
            )
            assertEquals(MoneyAmount.parseToMicros("1277"), amountOnly?.origAmountMicros)
            assertEquals(generalCreditId, amountOnly?.accountId)
        }
    }

    @Test
    fun inferAutoTags_recognizesAll11ShoppingPlatformsMutuallyExclusivelyAndPreventsCrossPlatformBleed() {
        assertEquals(
            setOf("拼多多", "淘宝", "京东", "美团", "饿了么", "抖音", "小红书", "得物", "唯品会", "盒马", "山姆"),
            LocalRuleParser.SHOPPING_PLATFORM_TAGS
        )

        // 1. 来源包名第一优先级命中，且绝不叠加文本里的其他平台标签
        val packageCases = listOf(
            Triple("com.xunmeng.pinduoduo", "拼多多店铺", "可用京东白条优惠券 淘宝同款") to "拼多多",
            Triple("com.taobao.taobao", "旗舰店", "拼多多百亿补贴同款") to "淘宝",
            Triple("com.tmall.wireless", "天猫超市", "京东比价 唯品会") to "淘宝",
            Triple("com.taobao.idlefish", "闲鱼买家", "得物鉴别 抖音爆款") to "淘宝",
            Triple("com.jingdong.app.mall", "京东自营", "淘宝比价 小红书推荐") to "京东",
            Triple("com.jd.jrapp", "京东金融", "美团优惠") to "京东",
            Triple("com.sankuai.meituan", "美团外卖", "饿了么红包 抖音团购") to "美团",
            Triple("com.sankuai.meituan.takeoutnew", "外卖商家", "饿了么专享") to "美团",
            Triple("com.dianping.v1", "点评商户", "抖音团购") to "美团",
            Triple("me.ele", "肯德基宅急送", "美团配送 盒马生鲜") to "饿了么",
            Triple("com.ss.android.ugc.aweme", "抖音小店", "小红书种草 淘宝旗舰店") to "抖音",
            Triple("com.ss.android.ugc.aweme.lite", "抖音商城", "拼多多同款") to "抖音",
            Triple("com.xingin.xhs", "买手店", "淘宝链接 京东物流") to "小红书",
            Triple("com.shizhuang.duapp", "得物潮流", "淘宝同款 京东配送") to "得物",
            Triple("com.achievo.vipshop", "品牌特卖", "拼多多同款") to "唯品会",
            Triple("com.wudaokou.hippo", "盒马鲜生", "美团买菜 山姆同款") to "盒马",
            Triple("cn.samsclub.app", "山姆会员商店", "盒马生鲜 京东配送") to "山姆"
        )
        packageCases.forEach { (triple, expectedTag) ->
            val (pkg, merchant, text) = triple
            val tags = TagTextCodec.parse(parser.inferAutoTags(pkg, merchant, text))
            val platformTags = tags.filter { it in LocalRuleParser.SHOPPING_PLATFORM_TAGS }
            assertEquals("Expected [$expectedTag] for $pkg", listOf(expectedTag), platformTags)
        }

        // 2. 微信/支付宝/短信等非购物包名：有序单分支从 merchant 与 fullText 识别，同样最多 1 个平台标签
        val fallbackCases = listOf(
            Triple("com.tencent.mm", "天猫超市", "天猫超市购物 美团比价") to "淘宝",
            Triple("com.eg.android.AlipayGphone", "闲鱼", "闲鱼交易 京东") to "淘宝",
            Triple("com.tencent.mm", "大众点评", "大众点评团购券") to "美团",
            Triple("com.tencent.mm", "毒App", "毒App潮流球鞋") to "得物",
            Triple("com.eg.android.AlipayGphone", "毒", "向毒付款399.00元") to "得物",
            Triple("95555", "网银在线", "网银在线消费199.00元") to "京东",
            Triple("com.tencent.mm", "JD商城", "向JD付款88.00元") to "京东",
            Triple("com.tencent.mm", "拉扎斯", "饿了么外卖") to "饿了么",
            Triple("com.tencent.mm", "抖音支付", "抖音直播间下单 小红书同款") to "抖音",
            Triple("com.eg.android.AlipayGphone", "小红书商城", "小红书好物") to "小红书",
            Triple("com.tencent.mm", "唯品会特卖", "唯品会下单") to "唯品会",
            Triple("com.tencent.mm", "盒马鲜生", "盒马生鲜采购 淘宝登录") to "盒马",
            Triple("com.eg.android.AlipayGphone", "山姆会员商店", "山姆采购 京东快递") to "山姆",
            Triple("com.tencent.mm", "拼多多平台商户", "多多买菜订单") to "拼多多"
        )
        fallbackCases.forEach { (triple, expectedTag) ->
            val (pkg, merchant, text) = triple
            val tags = TagTextCodec.parse(parser.inferAutoTags(pkg, merchant, text))
            val platformTags = tags.filter { it in LocalRuleParser.SHOPPING_PLATFORM_TAGS }
            assertEquals("Expected [$expectedTag] for $merchant / $text", listOf(expectedTag), platformTags)
        }

        // 3. 多平台混杂正文在通用包名下也最多输出 1 个平台标签
        val mixedTextTags = TagTextCodec.parse(
            parser.inferAutoTags(
                sourcePackage = "com.tencent.mm",
                merchant = "微信支付",
                fullText = "京东订单可使用拼多多优惠与淘宝比价"
            )
        )
        assertEquals(1, mixedTextTags.count { it in LocalRuleParser.SHOPPING_PLATFORM_TAGS })

        // 4. 宽泛子串误伤防护："jd"、"毒"、"eleme" 边界校验
        val safeNoPlatformSamples = listOf(
            Triple("com.tencent.mm", "数码专营", "adjust支架 XJD123型号"),
            Triple("com.tencent.mm", "日用百货", "购买滴露消毒液与防毒面具"),
            Triple("com.tencent.mm", "软件商店", "杀毒软件会员"),
            Triple("com.tencent.mm", "潮玩店", "毒液手办摆件"),
            Triple("com.tencent.mm", "配件店", "Element Case手机壳")
        )
        safeNoPlatformSamples.forEach { (pkg, merchant, text) ->
            val tags = TagTextCodec.parse(parser.inferAutoTags(pkg, merchant, text))
            assertTrue(
                "Expected no platform tag for '$text', got $tags",
                tags.none { it in LocalRuleParser.SHOPPING_PLATFORM_TAGS }
            )
        }

        // 5. 11 个购物平台在 RecordUsageRanker 中均具备已注册且非空的卡通标签样式
        LocalRuleParser.SHOPPING_PLATFORM_TAGS.forEach { platformTag ->
            val (iconKey, colorHex) = RecordUsageRanker.suggestTagStyle(platformTag)
            assertTrue("Expected non-blank icon for $platformTag", iconKey.isNotBlank())
            assertTrue(
                "Expected registered CartoonCategoryIcons key for $platformTag, got $iconKey",
                CartoonCategoryIcons.hasBespokeIcon(iconKey)
            )
            assertNotNull("Expected KairoIcons.tagIcon for $platformTag ($iconKey)", KairoIcons.tagIcon(iconKey))
            assertTrue("Expected positive color for $platformTag", colorHex != 0L)
        }
    }

    @Test
    fun inferAutoTags_preventsCommuteAndTravelFalsePositivesWhilePreservingRealTrips() {
        // 1. 通勤防误触发：收货地址/地标/商品修饰词不触发 通勤
        val commuteFalsePositives = listOf(
            Triple("com.taobao.taobao", "家居百货", "纯棉抽纸 收货地址：朝阳区国贸地铁站旁") to "家居日用",
            Triple("com.sankuai.meituan.takeoutnew", "瑞幸咖啡", "拿铁 配送地址：建设路公交站对面") to "外卖",
            Triple("com.xunmeng.pinduoduo", "文具店", "卡通硅胶公交卡套门禁卡套") to "日用购物",
            Triple("com.taobao.taobao", "玩具旗舰店", "儿童电动地铁玩具轨道车") to "童装玩具",
            Triple("com.jingdong.app.mall", "模型馆", "1:87 复兴号高铁模型摆件") to "日用购物",
            Triple("com.tencent.mm", "顺丰速运", "收货地址：海淀区中关村地铁站附近") to "快递邮寄",
            // 即便误传了交通分类，明显属于商品修饰词/地址的样本也不应误打 通勤
            Triple("com.taobao.taobao", "旗舰店", "公交卡套 地铁玩具 高铁模型") to "地铁公交"
        )
        commuteFalsePositives.forEach { (triple, cat) ->
            val (pkg, merchant, text) = triple
            val tags = TagTextCodec.parse(parser.inferAutoTags(pkg, merchant, text, categoryName = cat))
            assertFalse("Must not infer 通勤 for '$text', got $tags", tags.contains("通勤"))
        }

        // 2. 通勤合法出行用例：地铁/公交/打车/NFC交通卡均正常命中（12306/高铁归差旅而非通勤）
        val commuteValidSamples = listOf(
            Triple("com.miui.tsmclient", "重庆畅通卡", "刷卡消费2.50元，卡内余额38.50元") to "地铁公交",
            Triple("com.tencent.mm", "深圳地铁", "微信支付：向深圳地铁乘车码付款4.00元") to "地铁公交",
            Triple("com.eg.android.AlipayGphone", "滴滴出行", "你向滴滴出行付款28.60元") to "交通出行",
            Triple("com.tencent.mm", "杭州公交", "向杭州公交乘车扣费2.00元") to "",
            Triple("share", "出行通知", "刚刚在地铁闸机扣款5.00元，可用余额95.00元") to "交通出行"
        )
        commuteValidSamples.forEach { (triple, cat) ->
            val (pkg, merchant, text) = triple
            val tags = TagTextCodec.parse(parser.inferAutoTags(pkg, merchant, text, categoryName = cat))
            assertTrue("Expected 通勤 for '$merchant / $text', got $tags", tags.contains("通勤"))
        }

        // 3. 差旅防误触发：商品修饰词与收货地址（含高铁模型/车站地标）不触发 差旅
        val travelFalsePositives = listOf(
            Triple("com.taobao.taobao", "数码配件店", "航空铝合金折叠手机支架") to "数码配件",
            Triple("com.xunmeng.pinduoduo", "日用店", "加厚一次性航空杯100只装") to "家居日用",
            Triple("com.jingdong.app.mall", "家纺店", "五星级酒店同款纯棉浴巾") to "家居日用",
            Triple("com.taobao.taobao", "香氛店", "法式酒店风无火香薰摆件") to "家居日用",
            Triple("com.xunmeng.pinduoduo", "洗护店", "便携旅行装洗发水沐浴露分装瓶") to "日用购物",
            Triple("com.taobao.taobao", "潮玩店", "99元机票盲盒兑换券") to "休闲娱乐",
            Triple("com.sankuai.meituan.takeoutnew", "瑞幸咖啡", "配送地址：全季酒店大堂") to "外卖",
            Triple("com.jingdong.app.mall", "模型馆", "1:87 复兴号高铁模型摆件") to "日用购物",
            Triple("com.taobao.taobao", "便利店", "收货地址：北京南站高铁站旁") to "超市便利"
        )
        travelFalsePositives.forEach { (triple, cat) ->
            val (pkg, merchant, text) = triple
            val tags = TagTextCodec.parse(parser.inferAutoTags(pkg, merchant, text, categoryName = cat))
            assertFalse("Must not infer 差旅 for '$text', got $tags", tags.contains("差旅"))
        }

        // 4. 差旅合法预订用例：机票/航旅/OTA/连锁酒店/12306高铁火车票均正常命中 差旅（且 12306 不再误标 通勤）
        val travelValidSamples = listOf(
            Triple("com.tencent.mm", "携程旅行", "机票预订 上海-北京 980.00元") to "机票船票",
            Triple("com.eg.android.AlipayGphone", "飞猪", "东方航空机票订单 1120.00元") to "",
            Triple("com.tencent.mm", "去哪儿旅行", "酒店预订 268.00元") to "",
            Triple("com.eg.android.AlipayGphone", "华住会", "汉庭酒店住宿订单 310.00元") to "酒店民宿",
            Triple("com.tencent.mm", "亚朵酒店", "亚朵住宿消费 480.00元") to "",
            Triple("com.sankuai.meituan", "全季酒店(中关村店)", "预订大床房1晚 398.00元") to "酒店民宿",
            Triple("com.tencent.mm", "中国铁路12306", "购买G102次高铁车票553.00元") to "高铁火车",
            Triple("com.eg.android.AlipayGphone", "铁路12306", "火车票订单 K123 次") to ""
        )
        travelValidSamples.forEach { (triple, cat) ->
            val (pkg, merchant, text) = triple
            val tags = TagTextCodec.parse(parser.inferAutoTags(pkg, merchant, text, categoryName = cat))
            assertTrue("Expected 差旅 for '$merchant / $text', got $tags", tags.contains("差旅"))
            if (merchant.contains("12306") || text.contains("高铁") || text.contains("火车票")) {
                assertFalse("12306/train ticket must not be tagged 通勤: $tags", tags.contains("通勤"))
            }
        }
    }

    @Test
    fun bankSmsWithoutCardAliasPrefersDebitOrCreditOverWeChatWalletAndExtractsSettledCny() = runTest {
        val accDao = FakeAccountDao()
        val aliasDao = FakeAccountAliasDao()
        val catDao = FakeCategoryDao()
        val ruleDao = FakeParseRuleDao()
        DefaultSeedData.ensureAccountsAndTransitCard(accDao, aliasDao)
        DefaultSeedData.ensurePresetCategories(catDao)
        DefaultSeedData.ensurePresetParseRules(ruleDao)

        val fullAccounts = accDao.getAll()
        val fullAliases = aliasDao.getEnabled()
        val fullCategories = catDao.getAll()
        val fullRules = ruleDao.getEnabled()
        val debitAcc = fullAccounts.first { it.groupType == AccountGroup.DEBIT }
        val creditAcc = fullAccounts.first { it.groupType == AccountGroup.CREDIT }

        // 1. 借记卡消费短信无尾号别名 -> 优先命中 银行储蓄卡（绝不落 微信零钱），且人民币不落 数字订阅
        val cnyDebitSms = CaptureInput(
            channel = CaptureChannel.SMS,
            sourcePackage = "95566",
            title = "短信 (95566)",
            content = "【中国银行】您尾号5588借记卡于03月15日消费RMB 50.00元，当前余额1200.00元，记账金额以账单显示为准，详情 https://boc.cn/a"
        )
        val debitDraft = parser.parse(cnyDebitSms, fullRules, fullAliases, fullAccounts, fullCategories)
        assertNotNull(debitDraft)
        assertEquals("CNY", debitDraft!!.origCurrency)
        assertEquals(MoneyAmount.parseToMicros("50.00"), debitDraft.origAmountMicros)
        assertEquals(debitAcc.id, debitDraft.accountId)
        assertEquals("其他支出", debitDraft.categoryName)
        assertFalse("Note must strip URL: ${debitDraft.note}", debitDraft.note.contains("https://"))
        assertFalse("Note must strip balance: ${debitDraft.note}", debitDraft.note.contains("当前余额"))
        assertFalse("Note must strip disclaimer: ${debitDraft.note}", debitDraft.note.contains("以账单显示为准"))

        // 2. 银行短信通知兜底同样优先储蓄卡而非微信零钱
        val smsNotifFallback = CaptureInput(
            channel = CaptureChannel.NOTIFICATION,
            sourcePackage = "com.android.mms",
            title = "95588",
            content = "【工商银行】您尾号7799银行卡于12月3日支出¥88.00元，余额500.00元"
        )
        val notifDraft = parser.parse(smsNotifFallback, fullRules, fullAliases, fullAccounts, fullCategories)
        assertNotNull(notifDraft)
        assertEquals(debitAcc.id, notifDraft!!.accountId)
        assertEquals("其他支出", notifDraft.categoryName)

        // 3. 外币信用卡消费短信提取 折合人民币 实扣额写入 manualAccountAmountMicros，无订阅词默认 其他支出
        val fxCmbSms = CaptureInput(
            channel = CaptureChannel.SMS,
            sourcePackage = "95555",
            title = "短信 (95555)",
            content = "【招商银行】您尾号9900信用卡03月15日消费USD 14.99（折合人民币108.50元），商户：Local Bakery"
        )
        val fxDraft = parser.parse(fxCmbSms, fullRules, fullAliases, fullAccounts, fullCategories)
        assertNotNull(fxDraft)
        assertEquals("USD", fxDraft!!.origCurrency)
        assertEquals(MoneyAmount.parseToMicros("14.99"), fxDraft.origAmountMicros)
        assertEquals(creditAcc.id, fxDraft.accountId)
        assertEquals(MoneyAmount.parseToMicros("108.50"), fxDraft.manualAccountAmountMicros)
        assertEquals("其他支出", fxDraft.categoryName)
    }

    @Test
    fun cleanSingleChannelNote_stripsBoilerplateUrlsBalancesAndGenericTemplates() {
        assertEquals(
            "使用花呗支付",
            LocalRuleParser.cleanSingleChannelNote("你有一笔32.00元的支出，使用花呗支付", merchant = "支付宝")
        )
        assertEquals(
            "",
            LocalRuleParser.cleanSingleChannelNote("你有一笔19.90元的扣款", merchant = "拼多多")
        )
        assertEquals(
            "",
            LocalRuleParser.cleanSingleChannelNote("拼多多支付", merchant = "拼多多")
        )
        val cleanedBank = LocalRuleParser.cleanSingleChannelNote(
            "【浦发银行】信用卡1277消费新加坡元0.38,记账金额以账单显示为准，当前余额1000.00元，详情 https://pf1.cn/A/DcU7Q 回TD退订",
            merchant = "浦发银行",
            accountHint = "1277"
        )
        assertFalse(cleanedBank.contains("https://"))
        assertFalse(cleanedBank.contains("记账金额以账单显示为准"))
        assertFalse(cleanedBank.contains("当前余额"))
        assertFalse(cleanedBank.contains("退订"))
        assertFalse(cleanedBank.contains("【浦发银行】"))
    }

    @Test
    fun spdbJpyCreditSmsRoutesToSpdbOrBankCreditCardAndNeverFallsBackToBaitiao() = runTest {
        val catDao = FakeCategoryDao()
        val ruleDao = FakeParseRuleDao()
        DefaultSeedData.ensurePresetCategories(catDao)
        DefaultSeedData.ensurePresetParseRules(ruleDao)
        val fullCategories = catDao.getAll()
        val fullRules = ruleDao.getEnabled()

        val spdbJpyInput = CaptureInput(
            channel = CaptureChannel.NOTIFICATION,
            sourcePackage = "com.android.mms",
            title = "浦发银行",
            content = "信用卡1277于12月18日18:57通过MASTER线路消费日元720,记账金额以账单显示为准，详情 https://pf1.cn/A/DcU7Q【浦发银行】"
        )

        val wechat = AccountEntity(id = 1L, name = "微信零钱", groupType = AccountGroup.WALLET, currencyCode = "CNY", sortOrder = 10)
        val baitiao = AccountEntity(id = 11L, name = "白条", groupType = AccountGroup.CREDIT, currencyCode = "CNY", sortOrder = 20)
        val huabei = AccountEntity(id = 12L, name = "花呗", groupType = AccountGroup.CREDIT, currencyCode = "CNY", sortOrder = 25)

        // 1. 账户名含尾号 1277（无手工别名）-> 直接命中该尾号卡，不落白条
        val spdbTailCard = AccountEntity(id = 15L, name = "浦发信用卡1277", groupType = AccountGroup.CREDIT, currencyCode = "CNY", sortOrder = 50)
        val draftByTailName = parser.parse(spdbJpyInput, fullRules, emptyList(), listOf(wechat, baitiao, spdbTailCard), fullCategories)
        assertNotNull(draftByTailName)
        assertEquals("JPY", draftByTailName!!.origCurrency)
        assertEquals(MoneyAmount.parseToMicros("720"), draftByTailName.origAmountMicros)
        assertEquals("1277", draftByTailName.accountHint)
        assertEquals(spdbTailCard.id, draftByTailName.accountId)

        // 2. 账户仅命名为“浦发银行”（哪怕分组在 DEBIT 且无尾号、无别名）-> 按银行机构命中浦发银行，不落白条
        val spdbBankNeutral = AccountEntity(id = 16L, name = "浦发银行", groupType = AccountGroup.DEBIT, currencyCode = "CNY", sortOrder = 60)
        val draftByBankName = parser.parse(spdbJpyInput, fullRules, emptyList(), listOf(wechat, baitiao, huabei, spdbBankNeutral), fullCategories)
        assertNotNull(draftByBankName)
        assertEquals(spdbBankNeutral.id, draftByBankName!!.accountId)

        // 3. 同时有“浦发银行(DEBIT)”与“浦发信用卡(CREDIT)”-> 同银行内信用卡线索优先浦发信用卡
        val spdbCredit = AccountEntity(id = 17L, name = "浦发信用卡", groupType = AccountGroup.CREDIT, currencyCode = "CNY", sortOrder = 70)
        val draftPreferCredit = parser.parse(spdbJpyInput, fullRules, emptyList(), listOf(wechat, baitiao, spdbBankNeutral, spdbCredit), fullCategories)
        assertNotNull(draftPreferCredit)
        assertEquals(spdbCredit.id, draftPreferCredit!!.accountId)

        // 4. 即便“白条”身上遗留了默认泛化别名（信用卡/Mastercard），依然命中“浦发万事达”
        val legacyGenericAliases = listOf(
            AccountAliasEntity(id = 1L, accountId = baitiao.id, matchType = AliasMatchType.KEYWORD, pattern = "信用卡", priority = 65),
            AccountAliasEntity(id = 2L, accountId = baitiao.id, matchType = AliasMatchType.KEYWORD, pattern = "Mastercard", priority = 60)
        )
        val spdbMaster = AccountEntity(id = 18L, name = "浦发万事达", groupType = AccountGroup.CREDIT, currencyCode = "CNY", sortOrder = 80)
        val draftBeatGenericAlias = parser.parse(spdbJpyInput, fullRules, legacyGenericAliases, listOf(wechat, baitiao, spdbMaster), fullCategories)
        assertNotNull(draftBeatGenericAlias)
        assertEquals(spdbMaster.id, draftBeatGenericAlias!!.accountId)

        // 5. 备注写尾号 1277 -> 优先命中备注匹配尾号的卡
        val spdbMainByNote = AccountEntity(id = 19L, name = "浦发银行主卡", groupType = AccountGroup.CREDIT, currencyCode = "CNY", note = "尾号1277", sortOrder = 90)
        val spdbSubByNote = AccountEntity(id = 20L, name = "浦发银行副卡", groupType = AccountGroup.CREDIT, currencyCode = "CNY", note = "尾号9988", sortOrder = 85)
        val draftByNote = parser.parse(spdbJpyInput, fullRules, emptyList(), listOf(wechat, baitiao, spdbSubByNote, spdbMainByNote), fullCategories)
        assertNotNull(draftByNote)
        assertEquals(spdbMainByNote.id, draftByNote!!.accountId)

        // 6. 完全没有浦发账户时：即便“白条”排在前面且挂着默认“信用卡”别名，也兜底到真实银行信用卡而非白条/花呗
        val cmbCredit = AccountEntity(id = 21L, name = "招行信用卡", groupType = AccountGroup.CREDIT, currencyCode = "CNY", sortOrder = 95)
        val draftFallbackBankCredit = parser.parse(spdbJpyInput, fullRules, legacyGenericAliases, listOf(wechat, baitiao, huabei, cmbCredit), fullCategories)
        assertNotNull(draftFallbackBankCredit)
        assertEquals(cmbCredit.id, draftFallbackBankCredit!!.accountId)
    }

    @Test
    fun parsesSpdbTurkishLiraSmsViaBuiltInForeignRuleAndHeuristicRoutingToSpdbNotBaitiao() = runTest {
        val catDao = FakeCategoryDao()
        val ruleDao = FakeParseRuleDao()
        DefaultSeedData.ensurePresetCategories(catDao)
        DefaultSeedData.ensurePresetParseRules(ruleDao)
        val fullCategories = catDao.getAll()
        val fullRules = ruleDao.getEnabled()

        val wechat = AccountEntity(id = 1L, name = "微信零钱", groupType = AccountGroup.WALLET, currencyCode = "CNY", sortOrder = 10)
        val baitiao = AccountEntity(id = 2L, name = "白条", groupType = AccountGroup.CREDIT, currencyCode = "CNY", sortOrder = 20)
        val huabei = AccountEntity(id = 3L, name = "花呗", groupType = AccountGroup.CREDIT, currencyCode = "CNY", sortOrder = 25)
        val cmbCredit = AccountEntity(id = 4L, name = "招商银行信用卡", groupType = AccountGroup.CREDIT, currencyCode = "CNY", sortOrder = 30)
        val spdbCredit = AccountEntity(id = 5L, name = "浦发银行信用卡", groupType = AccountGroup.CREDIT, currencyCode = "CNY", sortOrder = 40)
        val customAccounts = listOf(wechat, baitiao, huabei, cmbCredit, spdbCredit)

        val smsInput = CaptureInput(
            channel = CaptureChannel.SMS,
            sourcePackage = "95528",
            title = "短信 (95528)",
            content = "信用卡1277于12月19日21:59通过MASTER线路消费土耳其里拉75.00,记账金额以账单显示为准，详情 https://pf1.cn/A/DcU7Q【浦发银行】"
        )

        for ((label, ruleSet) in listOf("fullRules" to fullRules, "heuristic" to emptyList())) {
            val draft = parser.parse(smsInput, ruleSet, emptyList(), customAccounts, fullCategories)
            assertNotNull("Expected draft for $label", draft)
            assertEquals(TransactionType.EXPENSE, draft!!.type)
            assertEquals("TRY", draft.origCurrency)
            assertEquals(MoneyAmount.parseToMicros("75.00"), draft.origAmountMicros)
            assertEquals("1277", draft.accountHint)
            assertEquals(spdbCredit.id, draft.accountId)
            assertEquals("", draft.merchant)
            assertTrue("Expected 跨境 tag in ${draft.tags}", TagTextCodec.parse(draft.tags).contains("跨境"))
            assertFalse("Note should not start with punctuation: ${draft.note}", draft.note.startsWith("，") || draft.note.startsWith(","))
        }

        // Wise / 境外通知支持 TRY / ₺ / RM 等扩展国际币种
        val wiseTry = CaptureInput(
            channel = CaptureChannel.NOTIFICATION,
            sourcePackage = "com.transferwise.android",
            title = "Wise",
            content = "You spent TRY 75.00 at Istanbul Cafe"
        )
        val wiseMyr = CaptureInput(
            channel = CaptureChannel.NOTIFICATION,
            sourcePackage = "com.transferwise.android",
            title = "Wise",
            content = "You spent RM 35.50 at Kuala Lumpur"
        )
        for (ruleSet in listOf(fullRules, emptyList())) {
            val tryDraft = parser.parse(wiseTry, ruleSet, emptyList(), customAccounts, fullCategories)
            assertNotNull(tryDraft)
            assertEquals("TRY", tryDraft!!.origCurrency)
            assertEquals(MoneyAmount.parseToMicros("75.00"), tryDraft.origAmountMicros)
            assertEquals("Istanbul Cafe", tryDraft.merchant)

            val myrDraft = parser.parse(wiseMyr, ruleSet, emptyList(), customAccounts, fullCategories)
            assertNotNull(myrDraft)
            assertEquals("MYR", myrDraft!!.origCurrency)
            assertEquals(MoneyAmount.parseToMicros("35.50"), myrDraft.origAmountMicros)
            assertEquals("Kuala Lumpur", myrDraft.merchant)
        }
    }

    @Test
    fun sanitizesBankAndPlatformShellMerchantsWhileKeepingRealPayeesAndTransitCards() = runTest {
        // 1. 共享助手校验：发卡行 / 账户 / 支付平台壳全部清空
        val shells = listOf(
            "浦发银行", "招商银行", "招商银行信用卡", "浦发信用卡1277", "招商银行(6688)",
            "重庆农村商业银行", "重庆农商行", "微众银行", "网商银行", "银行信用卡中心", "招商银行一卡通",
            "HSBC", "Citi", "SPDB", "Wise", "Revolut", "PayPal",
            "微信", "微信支付", "微信零钱", "零钱通", "支付宝", "支付宝余额", "余额宝",
            "云闪付", "银联", "花呗", "蚂蚁花呗", "白条", "京东白条", "美团月付",
            "京东支付", "京东金融", "美团支付", "抖音支付", "Apple Pay", "华为钱包", "小米钱包", "现金", "信用卡"
        )
        for (shell in shells) {
            assertTrue("Expected shell: $shell", LocalRuleParser.isAccountOrPlatformShellMerchant(shell))
            assertEquals("Expected blank for shell: $shell", "", LocalRuleParser.sanitizeCounterpartyMerchant(shell))
        }
        assertEquals("", LocalRuleParser.sanitizeCounterpartyMerchant("私房储蓄卡", resolvedAccountName = "私房储蓄卡"))

        // 2. 真实商户与品牌前缀商户绝不误伤
        val realMerchants = listOf(
            "美团", "美团外卖", "京东", "京东商城", "京东超市", "Apple", "Apple.com/bill", "Apple Store",
            "滴滴出行", "淘宝", "拼多多", "星巴克", "Starbucks", "银行街餐馆", "微信红包", "支付宝红包", "QQ红包"
        )
        for (real in realMerchants) {
            assertFalse("Must not strip real merchant: $real", LocalRuleParser.isAccountOrPlatformShellMerchant(real))
            assertEquals(real, LocalRuleParser.sanitizeCounterpartyMerchant(real, resolvedAccountName = "招商银行信用卡"))
        }

        // 3. 公交/交通卡始终豁免保留
        val transitCards = listOf("岭南通", "上海交通卡", "北京一卡通", "重庆畅通卡", "公交卡", "小米钱包NFC公交卡")
        for (card in transitCards) {
            assertTrue("Expected transit card: $card", LocalRuleParser.isTransitCardMerchant(card))
            assertFalse("Transit card must not be stripped: $card", LocalRuleParser.isAccountOrPlatformShellMerchant(card, card))
            assertEquals(card, LocalRuleParser.sanitizeCounterpartyMerchant(card, card))
        }
        assertFalse(LocalRuleParser.isTransitCardMerchant("招商银行一卡通"))

        // 4. 端到端短信/通知解析：含明确交易方保留，无交易方银行短信（含利息/年费/标题为银行名）merchant 置空
        val catDao = FakeCategoryDao()
        val ruleDao = FakeParseRuleDao()
        DefaultSeedData.ensurePresetCategories(catDao)
        DefaultSeedData.ensurePresetParseRules(ruleDao)
        val fullCategories = catDao.getAll()
        val fullRules = ruleDao.getEnabled()

        val starbucksBankSms = CaptureInput(
            channel = CaptureChannel.SMS,
            sourcePackage = "95528",
            title = "浦发银行",
            content = "【浦发银行】信用卡1277于12月19日在Starbucks消费35.00元"
        )
        val meituanBankSms = CaptureInput(
            channel = CaptureChannel.SMS,
            sourcePackage = "95555",
            title = "招商银行",
            content = "【招商银行】您尾号6688向美团付款28.00元"
        )
        assertEquals("Starbucks", parser.parse(starbucksBankSms, fullRules, aliases, accounts, fullCategories)?.merchant)
        assertEquals("美团", parser.parse(meituanBankSms, fullRules, aliases, accounts, fullCategories)?.merchant)

        val noPayeeBankNotices = listOf(
            CaptureInput(CaptureChannel.NOTIFICATION, "com.android.mms", "招商银行", "您尾号6688信用卡消费人民币88.00元"),
            CaptureInput(CaptureChannel.SMS, "95555", "短信 (95555)", "【招商银行】您尾号6688账户入账利息12.34元"),
            CaptureInput(CaptureChannel.SMS, "95555", "短信 (95555)", "【招商银行】您尾号6688信用卡扣款年费300.00元")
        )
        for (sample in noPayeeBankNotices) {
            val parsed = parser.parse(sample, fullRules, aliases, accounts, fullCategories)
            assertNotNull("Expected parsed draft for ${sample.content}", parsed)
            assertEquals("Expected empty merchant for ${sample.content}", "", parsed!!.merchant)
        }

        // 5. 公交卡通知完整保留交通卡名
        val transitSamples = listOf(
            "岭南通" to "刷卡消费2.00元，卡内余额28.00元",
            "上海交通卡" to "本次扣费4.00元，卡内余额50.00元",
            "北京一卡通" to "刷卡消费3.00元，卡内余额40.00元",
            "小米钱包NFC公交卡" to "出站扣费2.00元，卡内余额38.00元"
        )
        for ((cardName, body) in transitSamples) {
            val draft = parser.parse(
                CaptureInput(CaptureChannel.NOTIFICATION, "com.miui.tsmclient", cardName, body),
                fullRules,
                aliases,
                accounts,
                fullCategories
            )
            assertNotNull("Expected transit draft for $cardName", draft)
            assertEquals(cardName, draft!!.merchant)
        }
    }
}
