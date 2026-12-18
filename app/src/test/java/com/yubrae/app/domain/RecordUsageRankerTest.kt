package com.yubrae.app.domain

import com.yubrae.app.data.db.CategoryEntity
import com.yubrae.app.data.db.TagEntity
import com.yubrae.app.data.db.TransactionEntity
import com.yubrae.app.data.db.TransactionType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RecordUsageRankerTest {

    private val now = 1_800_000_000_000L
    private val dayMs = 86_400_000L

    private fun sampleCategories(): List<CategoryEntity> = listOf(
        CategoryEntity(id = 1L, parentId = null, name = "餐饮美食", type = TransactionType.EXPENSE, icon = "restaurant", colorHex = 0xFFEA580CL, sortOrder = 10),
        CategoryEntity(id = 2L, parentId = 1L, name = "外卖", type = TransactionType.EXPENSE, icon = "delivery_dining", colorHex = 0xFFEA580CL, sortOrder = 11),
        CategoryEntity(id = 3L, parentId = 1L, name = "咖啡茶饮", type = TransactionType.EXPENSE, icon = "local_cafe", colorHex = 0xFFEA580CL, sortOrder = 12),
        CategoryEntity(id = 4L, parentId = null, name = "交通出行", type = TransactionType.EXPENSE, icon = "directions_car", colorHex = 0xFF0284C7L, sortOrder = 20),
        CategoryEntity(id = 5L, parentId = 4L, name = "地铁公交", type = TransactionType.EXPENSE, icon = "subway", colorHex = 0xFF0284C7L, sortOrder = 21),
        CategoryEntity(id = 6L, parentId = null, name = "日用购物", type = TransactionType.EXPENSE, icon = "shopping_bag", colorHex = 0xFFDB2777L, sortOrder = 30),
        CategoryEntity(id = 7L, parentId = null, name = "居家物业", type = TransactionType.EXPENSE, icon = "home", colorHex = 0xFF0D9488L, sortOrder = 40),
        CategoryEntity(id = 8L, parentId = null, name = "休闲娱乐", type = TransactionType.EXPENSE, icon = "sports_esports", colorHex = 0xFF9333EAL, sortOrder = 50),
        CategoryEntity(id = 9L, parentId = null, name = "工资薪金", type = TransactionType.INCOME, icon = "work", colorHex = 0xFF16A34AL, sortOrder = 10)
    )

    private fun tx(
        id: Long,
        type: String = TransactionType.EXPENSE,
        categoryId: Long? = null,
        tags: String = "",
        daysAgo: Long = 1L
    ): TransactionEntity = TransactionEntity(
        id = id,
        type = type,
        timestamp = now - daysAgo * dayMs,
        origAmountMicros = 100_000L,
        origCurrency = "CNY",
        accountId = 1L,
        accountAmountMicros = 100_000L,
        accountCurrency = "CNY",
        categoryId = categoryId,
        tags = tags
    )

    @Test
    fun rankFrequentCategories_surfacesChildCategoriesWithRecencyDecayAndBackfillsParents() {
        val cats = sampleCategories()
        val txs = listOf(
            // 二级「咖啡茶饮」近3天用过3次，应排第一
            tx(1L, categoryId = 3L, daysAgo = 1L),
            tx(2L, categoryId = 3L, daysAgo = 2L),
            tx(3L, categoryId = 3L, daysAgo = 3L),
            // 二级「地铁公交」15天前用过2次，应排第二
            tx(4L, categoryId = 5L, daysAgo = 15L),
            tx(5L, categoryId = 5L, daysAgo = 20L),
            // 一级「日用购物」120天前用过1次，权重较低
            tx(6L, categoryId = 6L, daysAgo = 120L)
        )

        val frequent = RecordUsageRanker.rankFrequentCategories(
            type = TransactionType.EXPENSE,
            categories = cats,
            transactions = txs,
            nowMillis = now,
            limit = 6
        )

        assertEquals(3L, frequent[0].id)
        assertEquals(5L, frequent[1].id)
        assertEquals(6L, frequent[2].id)
        // 因历史仅 3 个 (<5)，会按 sortOrder 补足一级大类「餐饮美食」「交通出行」到至少 5 个
        assertTrue(frequent.size >= 5)
        assertTrue(frequent.none { it.type == TransactionType.INCOME })
    }

    @Test
    fun searchCategories_matchesChildAndParentWithPrefixPriority() {
        val cats = sampleCategories()
        val results = RecordUsageRanker.searchCategories("咖啡", TransactionType.EXPENSE, cats)
        assertEquals(1, results.size)
        assertEquals("咖啡茶饮", results.first().category.name)
        assertEquals("餐饮美食", results.first().parent?.name)

        val parentMatches = RecordUsageRanker.searchCategories("餐饮", TransactionType.EXPENSE, cats)
        assertTrue(parentMatches.any { it.category.name == "餐饮美食" && it.parent == null })
        assertTrue(parentMatches.any { it.category.name == "外卖" && it.parent?.name == "餐饮美食" })

        assertTrue(RecordUsageRanker.hasExactCategoryName(" 外卖 ", TransactionType.EXPENSE, cats))
        assertFalse(RecordUsageRanker.hasExactCategoryName("奶茶", TransactionType.EXPENSE, cats))
    }

    @Test
    fun buildTagBrowserData_mergesHistoricalTagsSupportsGroupFilterAndQuickCreate() {
        val presetTags = listOf(
            TagEntity(id = 1L, name = "外卖", groupName = "渠道平台", colorHex = 0xFFEA580CL, sortOrder = 10, icon = "delivery_dining"),
            TagEntity(id = 2L, name = "通勤", groupName = "场景行程", colorHex = 0xFF0369A1L, sortOrder = 20, icon = "subway"),
            TagEntity(id = 3L, name = "刚需", groupName = "消费属性", colorHex = 0xFF16A34AL, sortOrder = 30, icon = "verified")
        )
        val txs = listOf(
            tx(1L, tags = "外卖,手冲咖啡", daysAgo = 1L),
            tx(2L, tags = "外卖,通勤", daysAgo = 5L)
        )

        val allData = RecordUsageRanker.buildTagBrowserData(
            query = "",
            selectedGroup = null,
            availableTags = presetTags,
            selectedTagNames = listOf("手冲咖啡"),
            allTransactions = txs,
            nowMillis = now
        )

        assertTrue(allData.groups.contains(RecordUsageRanker.TAG_TAB_ALL))
        assertTrue(allData.groups.contains(RecordUsageRanker.TAG_TAB_FREQUENT))
        assertTrue(allData.groups.contains("渠道平台"))
        assertTrue(allData.groups.contains("自定义"))
        assertEquals("外卖", allData.frequentTags.first().name)
        assertTrue(allData.flatFiltered.any { it.name == "手冲咖啡" && it.groupName == "自定义" })
        assertFalse(allData.canQuickCreate)

        val searchNew = RecordUsageRanker.buildTagBrowserData(
            query = "瑞幸生椰",
            selectedGroup = RecordUsageRanker.TAG_TAB_ALL,
            availableTags = presetTags,
            selectedTagNames = emptyList(),
            allTransactions = txs,
            nowMillis = now
        )
        assertTrue(searchNew.canQuickCreate)
        assertTrue(searchNew.flatFiltered.isEmpty())

        val searchExisting = RecordUsageRanker.buildTagBrowserData(
            query = "外卖",
            selectedGroup = "渠道平台",
            availableTags = presetTags,
            selectedTagNames = emptyList(),
            allTransactions = txs,
            nowMillis = now
        )
        assertFalse(searchExisting.canQuickCreate)
        assertEquals(listOf("外卖"), searchExisting.flatFiltered.map { it.name })
    }

    @Test
    fun suggestCategoryStyle_infersIconAndInheritsParentColor() {
        val parent = CategoryEntity(id = 1L, name = "餐饮美食", type = TransactionType.EXPENSE, icon = "restaurant", colorHex = 0xFF123456L)
        val (icon1, color1) = RecordUsageRanker.suggestCategoryStyle("瑞幸咖啡", parent)
        assertEquals("local_cafe", icon1)
        assertEquals(0xFF123456L, color1)

        val (icon2, color2) = RecordUsageRanker.suggestCategoryStyle("宠物驱虫", null)
        assertEquals("healing", icon2)
        assertEquals(0xFFD97706L, color2)

        val expectedGranularIcons = mapOf(
            "早餐" to "breakfast_egg",
            "午餐" to "lunch_bento",
            "晚餐" to "dinner_bowl",
            "休闲零食" to "snack_bag",
            "电费" to "electric_plug",
            "水费" to "water_drop",
            "燃气费" to "propane_tank",
            "物业费" to "property_fee",
            "房租还贷" to "house_contract",
            "手机数码" to "smartphone_dev",
            "生活电器" to "appliance_washer",
            "配饰腕表" to "wrist_watch",
            "服务器" to "server_rack",
            "虚拟充值" to "virtual_recharge",
            "办公用品" to "office_folder",
            "日常家居" to "household_lamp",
            "个护美妆" to "personal_care",
            "服饰运动" to "sport_shoe",
            "母婴玩具" to "baby_rattle",
            "公共交通" to "directions_bus"
        )
        expectedGranularIcons.forEach { (name, expectedIcon) ->
            assertEquals("Unexpected icon for $name", expectedIcon, RecordUsageRanker.suggestCategoryStyle(name, null).first)
        }

        val candidates = RecordUsageRanker.suggestCategoryIconCandidates("日常家居")
        assertTrue(candidates.isNotEmpty())
        assertEquals("household_lamp", candidates.first())
        assertTrue("weekend" in candidates)
    }

    @Test
    fun suggestTagStyle_assignsBespokeAndDistinctTagIcons() {
        assertEquals("tag_pdd", RecordUsageRanker.suggestTagStyle("拼多多").first)
        assertEquals("tag_taobao", RecordUsageRanker.suggestTagStyle("淘宝").first)
        assertEquals("tag_meituan", RecordUsageRanker.suggestTagStyle("美团外卖").first)
        assertEquals("celebration", RecordUsageRanker.suggestTagStyle("聚餐").first)
        val fallbackIcon = RecordUsageRanker.suggestTagStyle("咖啡续命").first
        assertTrue(fallbackIcon.isNotBlank() && fallbackIcon != "category")
    }

    @Test
    fun buildTagBrowserData_groupsAllSevenNewEcommercePlatformsIntoChannelPlatformWithIcons() {
        val sevenNewPlatforms = listOf("饿了么", "抖音", "小红书", "得物", "唯品会", "盒马", "山姆")
        val legacyPresetTags = listOf(
            TagEntity(id = 1L, name = "淘宝", groupName = "渠道平台", colorHex = 0xFFD97706L, sortOrder = 10, icon = "tag_taobao"),
            // 模拟历史遗留：自动落库到「自定义」且无图标的平台标签
            TagEntity(id = 2L, name = "抖音", groupName = "自定义", colorHex = 0xFF475569L, sortOrder = 99, isSystem = false, icon = "")
        )
        val txs = listOf(
            tx(10L, tags = "饿了么,小红书,得物,手冲咖啡", daysAgo = 1L),
            tx(11L, tags = "唯品会,盒马,山姆", daysAgo = 2L)
        )

        val browserData = RecordUsageRanker.buildTagBrowserData(
            query = "",
            selectedGroup = null,
            availableTags = legacyPresetTags,
            selectedTagNames = listOf("抖音", "盒马"),
            allTransactions = txs,
            nowMillis = now
        )

        val channelSection = browserData.sections.firstOrNull { it.groupName == "渠道平台" }
        assertTrue("Expected 渠道平台 section", channelSection != null)
        val customSection = browserData.sections.firstOrNull { it.groupName == "自定义" }
        assertTrue("Expected 自定义 section for 手冲咖啡", customSection != null)

        val channelItemsByName = channelSection!!.tags.associateBy { it.name }
        for (platform in sevenNewPlatforms) {
            assertEquals("Expected suggestTagGroup=渠道平台 for $platform", "渠道平台", RecordUsageRanker.suggestTagGroup(platform))
            val item = channelItemsByName[platform]
            assertTrue("Expected $platform in 渠道平台 section, got sections=${browserData.sections.map { it.groupName to it.tags.map { t -> t.name } }}", item != null)
            assertEquals("渠道平台", item!!.groupName)
            assertTrue("Expected non-blank icon for $platform", item.icon.isNotBlank())
            assertEquals(RecordUsageRanker.suggestTagStyle(platform).first, item.icon)
            assertFalse("Platform $platform must not fall back to 自定义", customSection!!.tags.any { it.name == platform })
        }

        // 普通未知标签依然留在「自定义」
        assertEquals("自定义", RecordUsageRanker.suggestTagGroup("手冲咖啡"))
        assertTrue(customSection!!.tags.any { it.name == "手冲咖啡" })
    }

    @Test
    fun tagCatalogIndexProducesIdenticalBrowserDataAndAvoidsOrphanMismatch() {
        val presetTags = listOf(
            TagEntity(id = 1L, name = "跨境", groupName = "场景行程", colorHex = 0xFF4F46E5L, sortOrder = 10, icon = "tag_crossborder"),
            TagEntity(id = 2L, name = "淘宝", groupName = "渠道平台", colorHex = 0xFFEA580CL, sortOrder = 20, icon = "tag_taobao"),
            TagEntity(id = 3L, name = "刚需", groupName = "消费属性", colorHex = 0xFF16A34AL, sortOrder = 30, icon = "tag_essential")
        )
        val txs = listOf(
            tx(1L, tags = "跨境,淘宝", daysAgo = 1L),
            tx(2L, tags = "跨境,历史自定义", daysAgo = 3L)
        )

        val index = RecordUsageRanker.buildTagCatalogIndex(
            availableTags = presetTags,
            allTransactions = txs,
            nowMillis = now
        )
        assertTrue("跨境" in index.baseItemNames)
        assertTrue("历史自定义" in index.baseItemNames)
        assertFalse("临时孤立标签" in index.baseItemNames)

        for (group in listOf(null, RecordUsageRanker.TAG_TAB_ALL, RecordUsageRanker.TAG_TAB_FREQUENT, "场景行程", "自定义")) {
            for (query in listOf("", "跨", "临时", "不存在的新标签")) {
                val selected = listOf("跨境", "临时孤立标签")
                val expected = RecordUsageRanker.buildTagBrowserData(
                    query = query,
                    selectedGroup = group,
                    availableTags = presetTags,
                    selectedTagNames = selected,
                    allTransactions = txs,
                    nowMillis = now
                )
                val actual = RecordUsageRanker.buildTagBrowserDataFromIndex(
                    index = index,
                    query = query,
                    selectedGroup = group,
                    extraSelectedNames = selected
                )
                assertEquals("Mismatch for group=$group query=$query", expected, actual)
            }
        }
    }
}
