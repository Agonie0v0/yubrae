package com.yubrae.app.ui.screens.assets

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Label
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.rounded.AccountBalance
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.CreditCard
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Handshake
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Savings
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Work
import androidx.compose.ui.graphics.vector.ImageVector
import com.yubrae.app.data.db.AccountEntity
import com.yubrae.app.data.db.AccountGroup
import com.yubrae.app.data.prefs.CustomAssetGroup
import com.yubrae.app.data.prefs.normalizeCustomAssetGroups

internal data class AssetGroupIconOption(
    val key: String,
    val label: String,
    val icon: ImageVector
)

internal val AssetGroupIconOptions: List<AssetGroupIconOption> = listOf(
    AssetGroupIconOption("folder", "分组", Icons.Rounded.Folder),
    AssetGroupIconOption("wallet", "钱包", Icons.Rounded.AccountBalanceWallet),
    AssetGroupIconOption("bank", "银行", Icons.Rounded.AccountBalance),
    AssetGroupIconOption("credit_card", "信用", Icons.Rounded.CreditCard),
    AssetGroupIconOption("trending_up", "理财", Icons.AutoMirrored.Rounded.TrendingUp),
    AssetGroupIconOption("savings", "储蓄", Icons.Rounded.Savings),
    AssetGroupIconOption("public", "跨境", Icons.Rounded.Public),
    AssetGroupIconOption("home", "家庭", Icons.Rounded.Home),
    AssetGroupIconOption("work", "工作", Icons.Rounded.Work),
    AssetGroupIconOption("star", "常用", Icons.Rounded.Star),
    AssetGroupIconOption("handshake", "借贷", Icons.Rounded.Handshake),
    AssetGroupIconOption("label", "标签", Icons.AutoMirrored.Rounded.Label)
)

internal fun resolveAssetGroupIcon(iconKey: String): ImageVector =
    AssetGroupIconOptions.firstOrNull { it.key == iconKey.trim() }?.icon ?: Icons.Rounded.Folder

internal data class AssetSectionSpec(
    val id: String,
    val title: String,
    val groupCodes: Set<String>,
    val defaultGroupType: String,
    val icon: ImageVector,
    val accentColorHex: Long,
    val defaultTitle: String = title,
    val iconKey: String = "folder",
    val isCustom: Boolean = false
)

internal val YimuAssetSections: List<AssetSectionSpec> = listOf(
    AssetSectionSpec(
        id = "cash_funds",
        title = "资金账户",
        defaultTitle = "资金账户",
        groupCodes = setOf(AccountGroup.WALLET, AccountGroup.DEBIT, AccountGroup.FOREIGN),
        defaultGroupType = AccountGroup.WALLET,
        iconKey = "wallet",
        icon = Icons.Rounded.AccountBalanceWallet,
        accentColorHex = 0xFF2AA876L,
        isCustom = false
    ),
    AssetSectionSpec(
        id = "credit_accounts",
        title = "信用账户",
        defaultTitle = "信用账户",
        groupCodes = setOf(AccountGroup.CREDIT),
        defaultGroupType = AccountGroup.CREDIT,
        iconKey = "credit_card",
        icon = Icons.Rounded.CreditCard,
        accentColorHex = 0xFFE05252L,
        isCustom = false
    ),
    AssetSectionSpec(
        id = "invest_accounts",
        title = "理财账户",
        defaultTitle = "理财账户",
        groupCodes = setOf(AccountGroup.INVEST),
        defaultGroupType = AccountGroup.INVEST,
        iconKey = "trending_up",
        icon = Icons.AutoMirrored.Rounded.TrendingUp,
        accentColorHex = 0xFF3B82F6L,
        isCustom = false
    ),
    AssetSectionSpec(
        id = "debt_accounts",
        title = "借贷往来",
        defaultTitle = "借贷往来",
        groupCodes = setOf(AccountGroup.DEBT),
        defaultGroupType = AccountGroup.DEBT,
        iconKey = "handshake",
        icon = Icons.Rounded.Handshake,
        accentColorHex = 0xFFE89B2DL,
        isCustom = false
    )
)

internal fun buildAllAssetSections(
    customGroups: List<CustomAssetGroup> = emptyList(),
    titleOverrides: Map<String, String> = emptyMap()
): List<AssetSectionSpec> {
    val builtinIds = YimuAssetSections.mapTo(HashSet()) { it.id }
    val builtins = YimuAssetSections.map { base ->
        val customTitle = titleOverrides[base.id]?.trim().orEmpty()
        if (customTitle.isNotEmpty()) base.copy(title = customTitle) else base
    }
    val customs = normalizeCustomAssetGroups(customGroups)
        .filter { it.id !in builtinIds }
        .map { custom ->
            AssetSectionSpec(
                id = custom.id,
                title = custom.name,
                defaultTitle = custom.name,
                groupCodes = emptySet(),
                defaultGroupType = AccountGroup.WALLET,
                iconKey = custom.icon,
                icon = resolveAssetGroupIcon(custom.icon),
                accentColorHex = custom.colorHex,
                isCustom = true
            )
        }
    return builtins + customs
}

internal fun resolveOrderedAssetSections(
    savedOrder: List<String>,
    customGroups: List<CustomAssetGroup> = emptyList(),
    titleOverrides: Map<String, String> = emptyMap()
): List<AssetSectionSpec> {
    val allSections = buildAllAssetSections(
        customGroups = customGroups,
        titleOverrides = titleOverrides
    )
    if (savedOrder.isEmpty()) return allSections
    val byId = allSections.associateBy { it.id }
    val seen = LinkedHashSet<String>(allSections.size)
    val ordered = ArrayList<AssetSectionSpec>(allSections.size)
    savedOrder.forEach { rawId ->
        val id = rawId.trim()
        val spec = byId[id]
        if (spec != null && seen.add(id)) {
            ordered.add(spec)
        }
    }
    allSections.forEach { spec ->
        if (seen.add(spec.id)) {
            ordered.add(spec)
        }
    }
    return ordered
}

internal fun findAssetSectionForGroup(
    groupType: String,
    titleOverrides: Map<String, String> = emptyMap()
): AssetSectionSpec {
    val base = YimuAssetSections.firstOrNull { groupType in it.groupCodes } ?: YimuAssetSections.first()
    val customTitle = titleOverrides[base.id]?.trim().orEmpty()
    return if (customTitle.isNotEmpty()) base.copy(title = customTitle) else base
}

internal fun resolveSectionIdForAccount(
    account: AccountEntity,
    validSectionIds: Set<String>,
    accountGroupOverrides: Map<Long, String>
): String {
    val overrideId = accountGroupOverrides[account.id]?.trim().orEmpty()
    if (overrideId.isNotEmpty() && overrideId in validSectionIds) {
        return overrideId
    }
    return findAssetSectionForGroup(account.groupType).id
}

internal fun resolveSectionForAccount(
    account: AccountEntity,
    sections: List<AssetSectionSpec>,
    accountGroupOverrides: Map<Long, String>
): AssetSectionSpec {
    if (sections.isEmpty()) return findAssetSectionForGroup(account.groupType)
    val byId = sections.associateBy { it.id }
    val sectionId = resolveSectionIdForAccount(
        account = account,
        validSectionIds = byId.keys,
        accountGroupOverrides = accountGroupOverrides
    )
    return byId[sectionId] ?: sections.first()
}

internal fun partitionAccountsBySection(
    accounts: List<AccountEntity>,
    sections: List<AssetSectionSpec>,
    accountGroupOverrides: Map<Long, String>
): Map<String, List<AccountEntity>> {
    val validIds = sections.mapTo(HashSet()) { it.id }
    val buckets = LinkedHashMap<String, MutableList<AccountEntity>>(sections.size)
    sections.forEach { buckets[it.id] = mutableListOf() }
    accounts.forEach { account ->
        val targetId = resolveSectionIdForAccount(
            account = account,
            validSectionIds = validIds,
            accountGroupOverrides = accountGroupOverrides
        )
        val bucket = buckets[targetId] ?: buckets.values.firstOrNull()
        bucket?.add(account)
    }
    return buckets
}
