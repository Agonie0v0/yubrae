package com.yubrae.app.capture

import com.yubrae.app.data.db.CategoryEntity
import com.yubrae.app.data.db.TransactionType
import com.yubrae.app.domain.PresetCatalog

/** 先按原文匹配用户分类，再尝试该候选的预置新旧名称，最后才轮到下一候选（通常是大类）。 */
internal fun findExactCategoryMatch(name: String, categories: List<CategoryEntity>): CategoryEntity? {
    categories.firstOrNull { it.name.equals(name, ignoreCase = true) }?.let { return it }
    // 一句话速记可以仅凭分类名称确定收支方向，别名只在对应方向内生效。
    val expense = PresetCatalog.alternateName(name, TransactionType.EXPENSE)
    val income = PresetCatalog.alternateName(name, TransactionType.INCOME)
    if (expense == null && income == null) return null
    return categories.firstOrNull {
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
    for (candidate in candidateNames) {
        categories.firstOrNull {
            it.name.contains(candidate, ignoreCase = true) || candidate.contains(it.name, ignoreCase = true)
        }?.let { return it }
    }
    return null
}
