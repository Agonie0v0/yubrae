package com.yubrae.app.ui.screens.assets

import com.yubrae.app.data.db.AccountEntity
import com.yubrae.app.data.db.AccountGroup
import com.yubrae.app.data.prefs.AppSettings
import com.yubrae.app.data.prefs.CustomAssetGroup
import com.yubrae.app.data.prefs.normalizeAccountAssetGroupOverrides
import com.yubrae.app.data.prefs.normalizeAssetGroupTitleOverrides
import com.yubrae.app.data.prefs.normalizeCustomAssetGroups
import com.yubrae.app.sync.KairoBackupSnapshot
import com.yubrae.app.sync.SettingsSnapshotDto
import com.yubrae.app.sync.applyOnto
import com.yubrae.app.sync.toSnapshotDto
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AssetGroupingTest {

    private val testJson = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private fun account(
        id: Long,
        name: String,
        groupType: String,
        currency: String = "CNY"
    ) = AccountEntity(
        id = id,
        name = name,
        groupType = groupType,
        currencyCode = currency
    )

    @Test
    fun resolveOrderedAssetSections_combinesBuiltinOverridesAndCustomGroupsInSavedOrder() {
        val customTravel = CustomAssetGroup(
            id = "custom_travel",
            name = "境外卡",
            icon = "public",
            colorHex = 0xFF7C3AEDL
        )
        val customFamily = CustomAssetGroup(
            id = "custom_family",
            name = "家庭备用金",
            icon = "home",
            colorHex = 0xFFE89B2DL
        )

        val sections = resolveOrderedAssetSections(
            savedOrder = listOf("custom_travel", "credit_accounts", "cash_funds", "missing_id"),
            customGroups = listOf(customTravel, customFamily),
            titleOverrides = mapOf("cash_funds" to "日常零钱")
        )

        assertEquals(
            listOf("custom_travel", "credit_accounts", "cash_funds", "invest_accounts", "debt_accounts", "custom_family"),
            sections.map { it.id }
        )
        assertEquals("境外卡", sections[0].title)
        assertTrue(sections[0].isCustom)
        assertEquals("日常零钱", sections[2].title)
        assertEquals("资金账户", sections[2].defaultTitle)
        assertFalse(sections[2].isCustom)
    }

    @Test
    fun partitionAccountsBySection_routesOverridesAndFallsBackWhenCustomGroupDeleted() {
        val customOverseas = CustomAssetGroup(
            id = "custom_overseas",
            name = "海外资产",
            icon = "public",
            colorHex = 0xFF3B82F6L
        )
        val sections = resolveOrderedAssetSections(
            savedOrder = emptyList(),
            customGroups = listOf(customOverseas)
        )
        val accounts = listOf(
            account(1L, "微信零钱", AccountGroup.WALLET),
            account(2L, "plasma one", AccountGroup.FOREIGN, "USD"),
            account(3L, "浦发信用卡", AccountGroup.CREDIT)
        )
        val overrides = mapOf(
            2L to "custom_overseas",
            3L to "custom_overseas"
        )

        val partitioned = partitionAccountsBySection(accounts, sections, overrides)
        assertEquals(listOf(1L), partitioned["cash_funds"]?.map { it.id })
        assertEquals(listOf(2L, 3L), partitioned["custom_overseas"]?.map { it.id })
        assertTrue(partitioned["credit_accounts"].orEmpty().isEmpty())

        // 删除自定义分组后，原本指向 custom_overseas 的账户必须安全回退至按账户类型归属的默认分组
        val afterDeleteSections = resolveOrderedAssetSections(savedOrder = emptyList())
        val fallbackPartitioned = partitionAccountsBySection(accounts, afterDeleteSections, overrides)
        assertEquals(listOf(1L, 2L), fallbackPartitioned["cash_funds"]?.map { it.id })
        assertEquals(listOf(3L), fallbackPartitioned["credit_accounts"]?.map { it.id })
    }

    @Test
    fun normalizeHelpers_trimAndFilterInvalidEntries() {
        val groups = normalizeCustomAssetGroups(
            listOf(
                CustomAssetGroup(" custom_1 ", " 常用 ", " ", 0xFF112233L),
                CustomAssetGroup("custom_1", "重复ID", "star", 0xFF445566L),
                CustomAssetGroup("", "空ID", "folder", 0xFF112233L),
                CustomAssetGroup("custom_2", "   ", "folder", 0xFF112233L)
            )
        )
        assertEquals(1, groups.size)
        assertEquals("custom_1", groups.first().id)
        assertEquals("常用", groups.first().name)
        assertEquals("folder", groups.first().icon)

        val titleOverrides = normalizeAssetGroupTitleOverrides(
            mapOf(" cash_funds " to " 流动资金 ", "credit_accounts" to "  ", "" to "无效")
        )
        assertEquals(mapOf("cash_funds" to "流动资金"), titleOverrides)

        val accountOverrides = normalizeAccountAssetGroupOverrides(
            mapOf(10L to " custom_1 ", 0L to "custom_1", 11L to "   ")
        )
        assertEquals(mapOf(10L to "custom_1"), accountOverrides)
    }

    @Test
    fun backupSnapshot_roundTripsCustomAssetGroupsAndPreservesLegacyCompatibility() {
        val original = AppSettings(
            assetGroupOrder = listOf("custom_daily", "cash_funds"),
            collapsedAssetGroups = setOf("custom_daily"),
            customAssetGroups = listOf(
                CustomAssetGroup(
                    id = "custom_daily",
                    name = "高频消费",
                    icon = "star",
                    colorHex = 0xFFE05252L
                )
            ),
            assetGroupTitleOverrides = mapOf("cash_funds" to "常用资金"),
            accountAssetGroupOverrides = mapOf(12L to "custom_daily", 25L to "invest_accounts")
        )

        val encoded = testJson.encodeToString(
            KairoBackupSnapshot(settings = original.toSnapshotDto())
        )
        val decoded = testJson.decodeFromString<KairoBackupSnapshot>(encoded)
        val restored = decoded.settings.applyOnto(AppSettings())

        assertEquals(original.customAssetGroups, restored.customAssetGroups)
        assertEquals(original.assetGroupTitleOverrides, restored.assetGroupTitleOverrides)
        assertEquals(original.accountAssetGroupOverrides, restored.accountAssetGroupOverrides)
        assertEquals(original.assetGroupOrder, restored.assetGroupOrder)

        // 旧版备份缺少新字段时安全回退为空默认值
        val legacyJson = """{"baseCurrency":"CNY","assetGroupOrder":["cash_funds"]}"""
        val legacyDto = testJson.decodeFromString<SettingsSnapshotDto>(legacyJson)
        val legacyRestored = legacyDto.applyOnto(AppSettings())
        assertTrue(legacyRestored.customAssetGroups.isEmpty())
        assertTrue(legacyRestored.assetGroupTitleOverrides.isEmpty())
        assertTrue(legacyRestored.accountAssetGroupOverrides.isEmpty())
    }
}
