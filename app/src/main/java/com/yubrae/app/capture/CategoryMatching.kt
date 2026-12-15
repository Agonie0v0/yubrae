package com.yubrae.app.capture

import com.yubrae.app.data.db.CategoryEntity
import com.yubrae.app.data.db.TransactionType
import com.yubrae.app.domain.PresetCatalog

/** 先按原文匹配用户分类，再尝试该候选的预置新旧名称，最后才轮到下一候选（通常是大类）。 */
internal fun findExactCategoryMatch(name: String, categories: List<CategoryEntity>): CategoryEntity? {
    val target = name.trim()
    if (target.isEmpty()) return null
    // 自建分类可以包含分隔符，先完整匹配，再处理导入和模型返回的“大类 / 子类”。
    matchTitle(target, categories)?.let { return it }
    val separator = target.indexOf(" / ").takeIf { it >= 0 }?.plus(1) ?: target.indexOfAny(CATEGORY_SEPARATORS)
    if (separator <= 0) return null
    val parentName = target.substring(0, separator).trim()
    val childName = target.substring(separator + 1).trim()
    if (childName.isEmpty()) return null
    val parent = matchTitle(parentName, categories.filter { it.parentId == null }) ?: return null
    val children = categories.filter { it.parentId == parent.id && it.type == parent.type }
    matchTitle(childName, children)?.let { return it }

    // 导入旧路径时，兼容机票船票等已经迁到其他大类的系统子类。
    if (!parent.isSystem) return null
    val movedTo = PresetCatalog.movedParent(parentName, childName, parent.type) ?: return null
    val root = categories.firstOrNull { it.isSystem && it.type == parent.type && it.name == movedTo && it.parentId == null }
        ?: return null
    return matchTitle(childName, categories.filter { it.isSystem && it.type == root.type && it.parentId == root.id })
}

private val CATEGORY_SEPARATORS = charArrayOf('/', '／', '>', '＞', '›', '→', '·', '-')

private fun matchTitle(name: String, categories: List<CategoryEntity>): CategoryEntity? {
    val exact = categories.filter { it.name.equals(name, ignoreCase = true) }
    if (exact.isNotEmpty()) return exact.singleOrNull()
    // 一句话速记可以仅凭分类名称确定收支方向，别名只在对应方向内生效。
    val expense = PresetCatalog.alternateName(name, TransactionType.EXPENSE)
    val income = PresetCatalog.alternateName(name, TransactionType.INCOME)
    if (expense == null && income == null) return null
    return categories.singleOrNull {
        (it.type == TransactionType.EXPENSE && it.name.equals(expense, ignoreCase = true)) ||
            (it.type == TransactionType.INCOME && it.name.equals(income, ignoreCase = true))
    }
}

internal fun findBestCategoryMatch(
    candidateNames: List<String>,
    categories: List<CategoryEntity>
): CategoryEntity? {
    for (candidate in candidateNames) {
        findExactCategoryMatch(candidate, categories)?.let { return it }
    }
    for (name in candidateNames) {
        val candidate = name.trim()
        if (candidate.length < 2 || candidate.indexOfAny(CATEGORY_SEPARATORS) >= 0) continue
        // “会员”可能是软件会员或影音会员，歧义时交给下一条线索，不依赖数据库顺序。
        categories.singleOrNull {
            it.name.length >= 2 && (it.name.contains(candidate, ignoreCase = true) ||
                candidate.contains(it.name, ignoreCase = true))
        }?.let { return it }
    }
    return null
}
