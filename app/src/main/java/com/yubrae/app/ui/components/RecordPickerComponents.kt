package com.yubrae.app.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.KeyboardHide
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SelectableChipColors
import androidx.compose.material3.Surface
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldColors
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalDensity
import com.yubrae.app.core.model.CurrencyCatalog
import com.yubrae.app.core.model.MoneyAmount
import com.yubrae.app.data.db.AccountEntity
import com.yubrae.app.data.db.AccountGroup
import com.yubrae.app.data.db.CategoryEntity
import com.yubrae.app.data.db.TagEntity
import com.yubrae.app.data.db.TransactionEntity
import com.yubrae.app.data.db.TransactionType
import com.yubrae.app.domain.PresetCatalog
import com.yubrae.app.domain.RecordUsageRanker
import com.yubrae.app.domain.TagDisplayItem
import com.yubrae.app.ui.theme.KairoTheme
import com.yubrae.app.ui.theme.liquidGlassPill
import com.yubrae.app.ui.theme.liquidGlassPress
import com.yubrae.app.ui.theme.liquidGlassSurface
import com.yubrae.app.ui.theme.liquidGlassWithin
import com.yubrae.app.ui.theme.tabular
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val QUICK_CATEGORY_ICON_KEYS: List<String> = listOf(
    "restaurant",
    "delivery_dining",
    "local_cafe",
    "shopping_bag",
    "directions_car",
    "subway",
    "home",
    "sports_esports",
    "subscriptions",
    "medical_services",
    "flight",
    "school",
    "card_giftcard",
    "pets",
    "work",
    "trending_up"
)

private val QUICK_TAG_ICON_KEYS = listOf("") + PresetCatalog.tags.map { it.icon }

private val SMART_TIME_FORMATTER = DateTimeFormatter.ofPattern("HH:mm")

internal fun formatSmartDateTimeChip(epochMillis: Long): String {
    val zone = ZoneId.systemDefault()
    val zdt = Instant.ofEpochMilli(epochMillis).atZone(zone)
    val date = zdt.toLocalDate()
    val today = LocalDate.now(zone)
    val timeStr = zdt.format(SMART_TIME_FORMATTER)
    val datePrefix = when (date) {
        today -> "今天"
        today.minusDays(1) -> "昨天"
        today.minusDays(2) -> "前天"
        else -> if (date.year == today.year) {
            "${date.monthValue}/${date.dayOfMonth}"
        } else {
            "${date.year % 100}/${date.monthValue}/${date.dayOfMonth}"
        }
    }
    return "$datePrefix $timeStr"
}

/** 用于智能记账草稿和自动记账规则，沿用悬浮窗的两级选择与旧名搜索。 */
@Composable
internal fun CaptureCategoryPickerDialog(
    txType: String,
    categories: List<CategoryEntity>,
    selectedCategoryId: Long?,
    onSelect: (CategoryEntity) -> Unit,
    onDismiss: () -> Unit
) {
    YubraeDialog(
        onDismissRequest = onDismiss,
        title = if (txType == TransactionType.INCOME) "选择收入分类" else "选择支出分类",
        confirmButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    ) {
        CategoryExplorerPanel(
            txType = txType,
            categories = categories,
            selectedCategoryId = selectedCategoryId,
            recentTransactions = null,
            onSelectCategory = { id -> categories.firstOrNull { it.id == id }?.let(onSelect) },
            confirmParent = true,
            compactMode = true
        )
    }
}

/** 用于智能记账草稿等弹窗场景的分组账户选择器，支持搜索与多账户流畅滚动。 */
@Composable
internal fun CaptureAccountPickerDialog(
    accounts: List<AccountEntity>,
    selectedAccountId: Long?,
    onSelect: (AccountEntity) -> Unit,
    onDismiss: () -> Unit,
    title: String = "选择账户",
    excludedAccountId: Long? = null
) {
    val selectedAccount = remember(accounts, selectedAccountId, excludedAccountId) {
        accounts.firstOrNull { it.id == selectedAccountId && it.id != excludedAccountId }
    }
    val subtitle = remember(selectedAccount) {
        if (selectedAccount != null) {
            "当前已选：${selectedAccount.name} · ${selectedAccount.currencyCode}"
        } else {
            "按分组浏览或搜索快速定位"
        }
    }
    YubraeDialog(
        onDismissRequest = onDismiss,
        title = title,
        subtitle = subtitle,
        icon = Icons.Rounded.AccountBalanceWallet,
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                shape = RoundedCornerShape(12.dp)
            ) {
                Text("关闭")
            }
        }
    ) {
        GroupedAccountPickerPanel(
            accounts = accounts,
            selectedAccountId = selectedAccountId,
            onSelect = { acc ->
                onSelect(acc)
                onDismiss()
            },
            excludedAccountId = excludedAccountId,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 400.dp),
            showSearch = true
        )
    }
}

/**
 * 纯内嵌分类浏览器（严禁 Dialog / DropdownMenu，可供 QuickRecordSheet 与 FloatingConfirmService 安全复用）：
 * - 实时搜索分类名/父级名，无精确匹配时一键带入新建；
 * - 常用分类横向快捷行（直接推荐二级细分分类，1-tap 选中）；
 * - 5 列多色卡通图标网格 + 紧贴选中行的二级子分类展开面板（含 + 子类）；
 * - 内联快速新建一/二级分类并自动选中。
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
internal fun CategoryExplorerPanel(
    txType: String,
    categories: List<CategoryEntity>,
    selectedCategoryId: Long?,
    recentTransactions: List<TransactionEntity>?,
    onSelectCategory: (Long) -> Unit,
    onCreateCategory: (suspend (CategoryEntity) -> Long?)? = null,
    confirmParent: Boolean = false,
    initialParentId: Long? = null,
    onOpenCategoryManager: (() -> Unit)? = null,
    onRequestImeFocus: () -> Unit = {},
    onReleaseImeFocus: () -> Unit = {},
    compactMode: Boolean = false,
    modifier: Modifier = Modifier
) {
    val focusManager = LocalFocusManager.current

    var searchQuery by remember(txType) { mutableStateOf("") }
    var isCreating by remember(txType) { mutableStateOf(false) }
    var createPresetName by remember(txType) { mutableStateOf("") }
    var createPresetParentId by remember(txType) { mutableStateOf<Long?>(null) }

    val typeCats = remember(categories, txType) {
        categories.filter { it.type.equals(txType, ignoreCase = true) }
            .sortedWith(compareBy<CategoryEntity> { it.sortOrder }.thenBy { it.id })
    }
    val parents = remember(typeCats) { typeCats.filter { it.parentId == null } }
    val childrenByParent = remember(typeCats) {
        typeCats.filter { it.parentId != null }.groupBy { it.parentId!! }
    }
    // 弹窗中展开大类只是浏览，直到点选子类或「只选一级」才改动账单。
    var browsingParentId by remember(txType, selectedCategoryId, initialParentId) { mutableStateOf(initialParentId) }
    val selectOrExpand: (CategoryEntity) -> Unit = { category ->
        if (confirmParent && category.parentId == null && !childrenByParent[category.id].isNullOrEmpty()) {
            browsingParentId = category.id
        } else {
            onSelectCategory(category.id)
        }
    }
    val frequentCats = remember(txType, typeCats, recentTransactions) {
        if (recentTransactions == null) emptyList() else RecordUsageRanker.rankFrequentCategories(
            type = txType,
            categories = typeCats,
            transactions = recentTransactions,
            limit = 8
        )
    }

    val openInlineCreate: (String, Long?) -> Unit = { presetName, presetParentId ->
        searchQuery = ""
        focusManager.clearFocus()
        createPresetName = presetName.trim()
        createPresetParentId = presetParentId
        isCreating = true
    }

    AnimatedContent(
        targetState = isCreating,
        transitionSpec = { fadeIn() togetherWith fadeOut() },
        label = "category_explorer_mode",
        modifier = modifier.fillMaxWidth()
    ) { creating ->
        if (creating && onCreateCategory != null) {
            QuickCreateCategoryInline(
                txType = txType,
                parents = parents,
                existingTypeCategories = typeCats,
                initialName = createPresetName,
                initialParentId = createPresetParentId,
                onBack = {
                    focusManager.clearFocus()
                    onReleaseImeFocus()
                    isCreating = false
                },
                onCreate = { newEntity ->
                    val savedId = onCreateCategory(newEntity)
                    if (savedId != null && savedId > 0L) {
                        onSelectCategory(savedId)
                    }
                    focusManager.clearFocus()
                    onReleaseImeFocus()
                    isCreating = false
                },
                onRequestImeFocus = onRequestImeFocus,
                onReleaseImeFocus = onReleaseImeFocus,
                compactMode = compactMode
            )
        } else {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(if (compactMode) 6.dp else 8.dp)
            ) {
                // 顶部搜索与新建入口栏
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    InlineSearchInputBar(
                        query = searchQuery,
                        onQueryChange = { searchQuery = it },
                        placeholder = "搜索分类或旧名称",
                        onFocusGained = onRequestImeFocus,
                        onFocusLost = onReleaseImeFocus,
                        onDone = {
                            focusManager.clearFocus()
                            onReleaseImeFocus()
                        },
                        height = if (compactMode) 32.dp else 35.dp,
                        modifier = Modifier.weight(1f)
                    )

                    if (onCreateCategory != null) {
                        GlassAdaptivePill(
                            selected = true,
                            accentTint = MaterialTheme.colorScheme.primary,
                            fallbackColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f),
                            fallbackBorder = BorderStroke(0.6.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)),
                            contentColor = MaterialTheme.colorScheme.primary,
                            onClick = { openInlineCreate("", null) },
                            modifier = Modifier.height(if (compactMode) 32.dp else 35.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Add,
                                    contentDescription = "新建分类",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = "新建",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }

                    if (onOpenCategoryManager != null) {
                        GlassAdaptivePill(
                            selected = false,
                            fallbackColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.75f),
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            onClick = onOpenCategoryManager,
                            modifier = Modifier.size(if (compactMode) 32.dp else 35.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.Tune,
                                    contentDescription = "分类管理",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }

                val trimmedQuery = searchQuery.trim()
                if (trimmedQuery.isNotEmpty()) {
                    val results = remember(trimmedQuery, txType, typeCats) {
                        RecordUsageRanker.searchCategories(trimmedQuery, txType, typeCats)
                    }
                    val exactExists = remember(trimmedQuery, txType, typeCats) {
                        RecordUsageRanker.hasExactCategoryName(trimmedQuery, txType, typeCats)
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (onCreateCategory != null && !exactExists) {
                            InlineQuickCreateBanner(
                                title = "新建「$trimmedQuery」分类",
                                subtitle = "一键创建并自动选中",
                                onClick = { openInlineCreate(trimmedQuery, null) }
                            )
                        }
                        if (results.isEmpty()) {
                            Text(
                                text = "未找到「$trimmedQuery」",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 10.dp)
                            )
                        } else {
                            results.forEach { item ->
                                val isSelected = selectedCategoryId == item.category.id
                                val catColor = Color(item.category.colorHex)
                                GlassAdaptiveSurface(
                                    shape = RoundedCornerShape(12.dp),
                                    elevated = isSelected,
                                    tintColor = if (isSelected) catColor.copy(alpha = 0.14f) else null,
                                    fallbackColor = if (isSelected) {
                                        catColor.copy(alpha = 0.13f)
                                    } else {
                                        MaterialTheme.colorScheme.surfaceContainerLow
                                    },
                                    fallbackBorder = if (isSelected) {
                                        BorderStroke(1.dp, catColor.copy(alpha = 0.7f))
                                    } else {
                                        BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
                                    },
                                    onClick = {
                                        focusManager.clearFocus()
                                        onReleaseImeFocus()
                                        searchQuery = ""
                                        selectOrExpand(item.category)
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 10.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        CartoonCategoryIcon(
                                            iconKey = item.category.icon,
                                            size = 28.dp,
                                            fallbackColorHex = item.category.colorHex
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = item.category.name,
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                                color = if (isSelected) catalogLabelColor(catColor) else MaterialTheme.colorScheme.onSurface
                                            )
                                            Text(
                                                text = item.parent?.let { "隶属于 ${it.name}" } ?: "一级分类",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        if (isSelected) {
                                            Icon(
                                                imageVector = Icons.Rounded.Check,
                                                contentDescription = "已选中",
                                                tint = catColor,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else {
                    val selectedCatObj = remember(typeCats, selectedCategoryId) {
                        typeCats.firstOrNull { it.id == selectedCategoryId }
                    }
                    val activeParentId = browsingParentId ?: selectedCatObj?.parentId ?: selectedCatObj?.id
                    val subCategories = remember(childrenByParent, activeParentId) {
                        if (activeParentId != null) childrenByParent[activeParentId].orEmpty() else emptyList()
                    }
                    val activeParent = remember(parents, activeParentId) {
                        parents.firstOrNull { it.id == activeParentId }
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(if (compactMode) 6.dp else 8.dp)
                    ) {
                        // 1. 常用分类横向快捷行（含高频二级分类直达）
                        if (frequentCats.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = "常用直达",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontWeight = FontWeight.Medium
                                )
                                LazyRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    items(frequentCats, key = { "freq_${it.id}" }) { cat ->
                                        val isSelected = selectedCategoryId == cat.id
                                        val catColor = Color(cat.colorHex)
                                        GlassAdaptivePill(
                                            selected = isSelected,
                                            accentTint = catColor,
                                            fallbackColor = if (isSelected) {
                                                catColor.copy(alpha = 0.16f)
                                            } else {
                                                MaterialTheme.colorScheme.surfaceContainerLow
                                            },
                                            fallbackBorder = BorderStroke(
                                                width = if (isSelected) 1.dp else 0.5.dp,
                                                color = if (isSelected) {
                                                    catColor.copy(alpha = 0.85f)
                                                } else {
                                                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
                                                }
                                            ),
                                            onClick = { selectOrExpand(cat) },
                                            modifier = Modifier.height(if (compactMode) 30.dp else 32.dp)
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 9.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                                            ) {
                                                CartoonCategoryIcon(
                                                    iconKey = cat.icon,
                                                    size = 18.dp,
                                                    fallbackColorHex = cat.colorHex
                                                )
                                                Text(
                                                    text = cat.name,
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = if (isSelected) catalogLabelColor(catColor) else MaterialTheme.colorScheme.onSurface,
                                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                                    maxLines = 1
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // 2. 全部分类自适应卡通网格（网格末自带 + 新建格）
                        if (parents.isEmpty()) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 18.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "暂无分类",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (onCreateCategory != null) {
                                    InlineQuickCreateBanner(
                                        title = "新建首个分类",
                                        subtitle = "无需跳出当前记账弹窗",
                                        onClick = { openInlineCreate("", null) }
                                    )
                                }

                            }
                        } else {
                            val gridSlots: List<CategoryEntity?> = remember(parents, onCreateCategory != null) {
                                if (onCreateCategory == null) parents else parents + null
                            }
                            BoxWithConstraints(Modifier.fillMaxWidth()) {
                                val labelWidth = with(LocalDensity.current) { 44.sp.toDp() }
                                val columns = (maxWidth / (labelWidth + 10.dp)).toInt().coerceIn(2, 5)
                                val parentRows = remember(gridSlots, columns) { gridSlots.chunked(columns) }
                                Column(verticalArrangement = Arrangement.spacedBy(if (compactMode) 4.dp else 6.dp)) {
                                    parentRows.forEach { rowSlots ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            rowSlots.forEach { slot ->
                                                if (slot == null) {
                                                    AddCategoryGridCell(
                                                        compactMode = compactMode,
                                                        onClick = { openInlineCreate("", null) },
                                                        modifier = Modifier.weight(1f)
                                                    )
                                                } else {
                                                    val isParentActive = activeParentId == slot.id
                                                    CategoryGridCellTile(
                                                        category = slot,
                                                        selected = isParentActive,
                                                        compactMode = compactMode,
                                                        onClick = { selectOrExpand(slot) },
                                                        modifier = Modifier.weight(1f)
                                                    )
                                                }
                                            }
                                            repeat(columns - rowSlots.size) {
                                                Spacer(modifier = Modifier.weight(1f))
                                            }
                                        }

                                        // 选中含子类的大类时，紧贴该行下方展示清晰二级分类与「+ 子类」入口
                                        val rowContainsActiveParent = activeParentId != null &&
                                            rowSlots.any { it?.id == activeParentId }
                                        if (rowContainsActiveParent && activeParent != null && subCategories.isNotEmpty()) {
                                            val requester = remember { BringIntoViewRequester() }
                                            LaunchedEffect(activeParent.id) {
                                                if (confirmParent) {
                                                    withFrameNanos { }
                                                    requester.bringIntoView()
                                                }
                                            }
                                            GlassAdaptiveSurface(
                                                shape = RoundedCornerShape(12.dp),
                                                tintColor = Color(activeParent.colorHex).copy(alpha = 0.08f),
                                                fallbackColor = MaterialTheme.colorScheme.surfaceContainerLow,
                                                fallbackBorder = BorderStroke(
                                                    0.6.dp,
                                                    Color(activeParent.colorHex).copy(alpha = 0.28f)
                                                ),
                                                modifier = Modifier.fillMaxWidth().bringIntoViewRequester(requester)
                                            ) {
                                                Column(
                                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                                ) {
                                                    Row(
                                                        modifier = Modifier.fillMaxWidth(),
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.SpaceBetween
                                                    ) {
                                                        Text(
                                                            text = "${activeParent.name} · 二级分类",
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = catalogLabelColor(Color(activeParent.colorHex)),
                                                            fontWeight = FontWeight.SemiBold,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis,
                                                            modifier = Modifier
                                                                .weight(1f, fill = false)
                                                                .padding(end = 8.dp)
                                                        )
                                                        if (confirmParent) {
                                                            GlassAdaptivePill(
                                                                fallbackColor = MaterialTheme.colorScheme.primaryContainer,
                                                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                                                onClick = { onSelectCategory(activeParent.id) }
                                                            ) {
                                                                Text(
                                                                    text = "只选一级",
                                                                    style = MaterialTheme.typography.labelMedium,
                                                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                                                )
                                                            }
                                                        } else {
                                                            Text(
                                                                text = if (selectedCategoryId == activeParent.id) "可选" else "再点一次取消",
                                                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                                maxLines = 1,
                                                                softWrap = false
                                                            )
                                                        }
                                                    }
                                                    FlowRow(
                                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                                    ) {
                                                        subCategories.forEach { sub ->
                                                            val isSubSelected = selectedCategoryId == sub.id
                                                            SubCategoryCartoonPill(
                                                                category = sub,
                                                                selected = isSubSelected,
                                                                onClick = {
                                                                    onSelectCategory(if (isSubSelected && !confirmParent) activeParent.id else sub.id)
                                                                }
                                                            )
                                                        }
                                                        if (onCreateCategory != null) {
                                                            val addSubContent: @Composable () -> Unit = {
                                                                Row(
                                                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                                                                    verticalAlignment = Alignment.CenterVertically,
                                                                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                                                                ) {
                                                                    Icon(
                                                                        imageVector = Icons.Rounded.Add,
                                                                        contentDescription = null,
                                                                        tint = MaterialTheme.colorScheme.primary,
                                                                        modifier = Modifier.size(13.dp)
                                                                    )
                                                                    Text(
                                                                        text = "子类",
                                                                        style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.5.sp),
                                                                        color = MaterialTheme.colorScheme.primary,
                                                                        fontWeight = FontWeight.SemiBold
                                                                    )
                                                                }
                                                            }
                                                            if (KairoTheme.semantic.isLiquidGlass) {
                                                                Surface(
                                                                    shape = CircleShape,
                                                                    color = Color.Transparent,
                                                                    contentColor = MaterialTheme.colorScheme.primary,
                                                                    modifier = Modifier
                                                                        .liquidGlassPress(maxScale = 1.045f)
                                                                        .clip(CircleShape)
                                                                        .liquidGlassWithin(
                                                                            shape = CircleShape,
                                                                            active = false,
                                                                            accentTint = MaterialTheme.colorScheme.primary
                                                                        )
                                                                        .clickable { openInlineCreate("", activeParent.id) },
                                                                    content = addSubContent
                                                                )
                                                            } else {
                                                                GlassAdaptivePill(
                                                                    selected = false,
                                                                    accentTint = MaterialTheme.colorScheme.primary,
                                                                    fallbackColor = Color.Transparent,
                                                                    fallbackBorder = BorderStroke(
                                                                        0.7.dp,
                                                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                                                                    ),
                                                                    contentColor = MaterialTheme.colorScheme.primary,
                                                                    onClick = { openInlineCreate("", activeParent.id) },
                                                                    content = addSubContent
                                                                )
                                                            }
                                                        }

                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CategoryGridCellTile(
    category: CategoryEntity,
    selected: Boolean,
    compactMode: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val catColor = Color(category.colorHex)
    val isGlass = KairoTheme.semantic.isLiquidGlass
    val tileShape = RoundedCornerShape(11.dp)
    Column(
        modifier = modifier
            .liquidGlassPress(maxScale = 1.045f)
            .clip(tileShape)
            .then(
                when {
                    isGlass && selected -> Modifier.liquidGlassSurface(
                        shape = tileShape,
                        elevated = true,
                        tintColor = catColor.copy(alpha = 0.14f),
                        borderWidth = 0.8.dp
                    )
                    selected -> Modifier.background(catColor.copy(alpha = 0.10f))
                    else -> Modifier
                }
            )
            .clickable(onClick = onClick)
            .padding(vertical = if (compactMode) 4.dp else 5.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        CategoryIconBadge(
            iconKey = category.icon,
            colorHex = category.colorHex,
            size = if (compactMode) 34.dp else 38.dp
        )
        Text(
            text = category.name,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = if (compactMode) 10.5.sp else 11.sp,
                lineHeight = 13.sp
            ),
            color = if (selected) catalogLabelColor(catColor) else MaterialTheme.colorScheme.onSurface,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun AddCategoryGridCell(
    compactMode: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val primary = MaterialTheme.colorScheme.primary
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(11.dp))
            .clickable(onClick = onClick)
            .padding(vertical = if (compactMode) 4.dp else 5.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        GlassAdaptivePill(
            selected = false,
            accentTint = primary,
            fallbackColor = primary.copy(alpha = 0.10f),
            fallbackBorder = BorderStroke(0.9.dp, primary.copy(alpha = 0.35f)),
            contentColor = primary,
            modifier = Modifier.size(if (compactMode) 34.dp else 38.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = "新建分类",
                    tint = primary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
        Text(
            text = "新建",
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = if (compactMode) 10.5.sp else 11.sp,
                lineHeight = 13.sp
            ),
            color = primary,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun SubCategoryCartoonPill(
    category: CategoryEntity,
    selected: Boolean,
    onClick: () -> Unit
) {
    val catColor = Color(category.colorHex)
    val content: @Composable () -> Unit = {
        Row(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            CartoonCategoryIcon(
                iconKey = category.icon,
                size = 18.dp,
                fallbackColorHex = category.colorHex
            )
            Text(
                text = category.name,
                style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.5.sp),
                color = if (selected) catalogLabelColor(catColor) else MaterialTheme.colorScheme.onSurface,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
    if (KairoTheme.semantic.isLiquidGlass) {
        Surface(
            shape = CircleShape,
            color = Color.Transparent,
            modifier = Modifier
                .liquidGlassPress(maxScale = 1.045f)
                .clip(CircleShape)
                .liquidGlassWithin(
                    shape = CircleShape,
                    active = selected,
                    accentTint = if (selected) catColor else null
                )
                .clickable(onClick = onClick),
            content = content
        )
    } else {
        GlassAdaptivePill(
            selected = selected,
            accentTint = catColor,
            fallbackColor = if (selected) catColor.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surfaceContainerHigh,
            fallbackBorder = if (selected) BorderStroke(1.dp, catColor.copy(alpha = 0.85f)) else null,
            onClick = onClick,
            content = content
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuickCreateCategoryInline(
    txType: String,
    parents: List<CategoryEntity>,
    existingTypeCategories: List<CategoryEntity>,
    initialName: String,
    initialParentId: Long?,
    onBack: () -> Unit,
    onCreate: suspend (CategoryEntity) -> Unit,
    onRequestImeFocus: () -> Unit,
    onReleaseImeFocus: () -> Unit,
    compactMode: Boolean
) {
    val coroutineScope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current

    var name by remember(initialName) { mutableStateOf(initialName) }
    var selectedParentId by remember(initialParentId) { mutableStateOf(initialParentId) }
    val initialParent = remember(parents, initialParentId) {
        parents.firstOrNull { it.id == initialParentId }
    }
    val initialSuggested = remember(initialName, initialParent) {
        RecordUsageRanker.suggestCategoryStyle(initialName, initialParent)
    }
    var selectedIcon by remember(initialName, initialParentId) { mutableStateOf(initialSuggested.first) }
    var selectedColor by remember(initialName, initialParentId) { mutableLongStateOf(initialSuggested.second) }
    var hasManualIcon by remember(initialName, initialParentId) { mutableStateOf(false) }
    var hasManualColor by remember(initialName, initialParentId) { mutableStateOf(false) }
    var showAllIcons by remember { mutableStateOf(false) }
    var isSaving by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    val typeLabel = if (txType == TransactionType.INCOME) "收入" else "支出"

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(if (compactMode) 8.dp else 10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            GlassAdaptivePill(
                selected = false,
                fallbackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                onClick = onBack,
                modifier = Modifier.size(30.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "返回分类列表",
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
            Text(
                text = if (selectedParentId != null) "新建二级${typeLabel}分类" else "新建${typeLabel}分类",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )
            CategoryIconBadge(
                iconKey = selectedIcon,
                colorHex = selectedColor,
                size = 32.dp,
                iconSize = 17.dp,
                selected = true
            )
        }

        InlineSearchInputBar(
            query = name,
            onQueryChange = { incoming ->
                name = incoming
                errorMsg = null
                val parent = parents.firstOrNull { it.id == selectedParentId }
                val (suggestedIcon, suggestedColor) = RecordUsageRanker.suggestCategoryStyle(incoming, parent)
                if (!hasManualIcon) selectedIcon = suggestedIcon
                if (!hasManualColor) selectedColor = suggestedColor
            },
            placeholder = "输入分类名称（如：瑞幸咖啡 / 养车）",
            leadingIcon = null,
            onFocusGained = onRequestImeFocus,
            onFocusLost = onReleaseImeFocus,
            onDone = {
                focusManager.clearFocus()
                onReleaseImeFocus()
            },
            height = 38.dp
        )

        if (errorMsg != null) {
            Text(
                text = errorMsg!!,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = "层级归属",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                item(key = "root_level") {
                    val isRoot = selectedParentId == null
                    FilterPillSmall(
                        label = "作为一级大类",
                        selected = isRoot,
                        accentColor = MaterialTheme.colorScheme.primary,
                        onClick = {
                            selectedParentId = null
                            if (!hasManualColor) {
                                selectedColor = RecordUsageRanker.suggestCategoryStyle(name, null).second
                            }
                        }
                    )
                }
                items(parents, key = { "p_${it.id}" }) { parent ->
                    val isSelected = selectedParentId == parent.id
                    FilterPillSmall(
                        label = parent.name,
                        selected = isSelected,
                        accentColor = Color(parent.colorHex),
                        leadingIconKey = parent.icon,
                        onClick = {
                            selectedParentId = parent.id
                            if (!hasManualColor) selectedColor = parent.colorHex
                            if (!hasManualIcon && name.isBlank()) selectedIcon = parent.icon
                        }
                    )
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "快捷图标",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable { showAllIcons = !showAllIcons }
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = if (showAllIcons) "收起图标库" else "展开全部图标",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold
                    )
                    Icon(
                        imageVector = if (showAllIcons) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }

            if (showAllIcons) {
                GroupedIconPicker(
                    groups = KairoIcons.categoryIconGroups,
                    selectedKey = selectedIcon,
                    onSelect = { key ->
                        hasManualIcon = true
                        selectedIcon = key
                    },
                    accentColor = Color(selectedColor),
                    gridMaxHeight = if (compactMode) 150.dp else 180.dp,
                    useCartoonCategoryIcons = true
                )
            } else {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(QUICK_CATEGORY_ICON_KEYS, key = { it }) { iconKey ->
                        val isSelected = selectedIcon.equals(iconKey, ignoreCase = true)
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable {
                                    hasManualIcon = true
                                    selectedIcon = iconKey
                                }
                                .padding(2.dp)
                        ) {
                            CategoryIconBadge(
                                iconKey = iconKey,
                                colorHex = selectedColor,
                                size = 34.dp,
                                iconSize = 18.dp,
                                selected = isSelected
                            )
                        }
                    }
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = "主题配色",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(KairoIcons.selectableColorPalette, key = { it }) { hex ->
                    val isSelected = selectedColor == hex
                    Box(
                        modifier = Modifier
                            .size(26.dp)
                            .clip(CircleShape)
                            .background(Color(hex))
                            .then(
                                if (isSelected) {
                                    Modifier.border(
                                        BorderStroke(2.dp, MaterialTheme.colorScheme.onSurface),
                                        CircleShape
                                    )
                                } else {
                                    Modifier
                                }
                            )
                            .clickable {
                                hasManualColor = true
                                selectedColor = hex
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        if (isSelected) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(13.dp)
                            )
                        }
                    }
                }
            }
        }

        Button(
            onClick = {
                val trimmed = name.trim()
                if (trimmed.isEmpty()) {
                    errorMsg = "请输入分类名称"
                    return@Button
                }
                val duplicate = existingTypeCategories.firstOrNull {
                    it.name.trim().equals(trimmed, ignoreCase = true) && it.parentId == selectedParentId
                }
                if (duplicate != null) {
                    errorMsg = "该层级已存在同名分类「${duplicate.name}」"
                    return@Button
                }
                if (!isSaving) {
                    isSaving = true
                    val maxOrder = existingTypeCategories.maxOfOrNull { it.sortOrder } ?: 100
                    coroutineScope.launch {
                        onCreate(
                            CategoryEntity(
                                parentId = selectedParentId,
                                name = trimmed,
                                type = txType,
                                icon = selectedIcon,
                                colorHex = selectedColor,
                                sortOrder = maxOrder + 10,
                                isSystem = false
                            )
                        )
                        isSaving = false
                    }
                }
            },
            enabled = !isSaving,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(40.dp)
        ) {
            if (isSaving) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onPrimary
                )
            } else {
                Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(17.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("保存并选中", fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

/**
 * 纯内嵌分组标签选择器（严禁 Dialog / DropdownMenu，支持搜索即一键新建、分组筛选与常用排行）：
 * 标签分组、搜索与快速新建。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GroupedTagPickerPanel(
    selectedTagNames: List<String>,
    availableTags: List<TagEntity>,
    allTransactions: List<TransactionEntity>,
    onToggleTag: (String) -> Unit,
    onClearTags: () -> Unit,
    onQuickCreateTag: suspend (name: String, groupName: String, colorHex: Long, icon: String) -> Unit,
    onDone: (() -> Unit)? = null,
    onRequestImeFocus: () -> Unit = {},
    onReleaseImeFocus: () -> Unit = {},
    compactMode: Boolean = false,
    modifier: Modifier = Modifier
) {
    val focusManager = LocalFocusManager.current
    val coroutineScope = rememberCoroutineScope()

    var searchQuery by remember { mutableStateOf("") }
    var activeGroup by remember { mutableStateOf(RecordUsageRanker.TAG_TAB_ALL) }
    var showCreateStyleDrawer by remember { mutableStateOf(false) }
    var newTagGroup by remember { mutableStateOf("自定义") }
    var newTagColor by remember { mutableLongStateOf(KairoIcons.selectableColorPalette.first()) }
    var newTagIcon by remember { mutableStateOf("") }
    var isCreating by remember { mutableStateOf(false) }

    val tagCatalogIndex = remember(availableTags, allTransactions) {
        RecordUsageRanker.buildTagCatalogIndex(
            availableTags = availableTags,
            allTransactions = allTransactions
        )
    }
    val extraSelectedTagNames = remember(selectedTagNames, tagCatalogIndex) {
        selectedTagNames.mapNotNull { raw ->
            raw.trim().takeIf { it.isNotEmpty() && it !in tagCatalogIndex.baseItemNames }
        }.distinct()
    }
    val browserData = remember(tagCatalogIndex, searchQuery, activeGroup, extraSelectedTagNames) {
        RecordUsageRanker.buildTagBrowserDataFromIndex(
            index = tagCatalogIndex,
            query = searchQuery,
            selectedGroup = activeGroup,
            extraSelectedNames = extraSelectedTagNames
        )
    }

    val tagMetaMap = remember(availableTags) {
        availableTags.associateBy { it.name.trim() }
    }
    val selectedSet = remember(selectedTagNames) { selectedTagNames.toSet() }
    val trimmedQuery = searchQuery.trim()

    val triggerCreate: () -> Unit = {
        if (trimmedQuery.isNotEmpty() && !isCreating) {
            isCreating = true
            val suggested = RecordUsageRanker.suggestTagStyle(trimmedQuery)
            val resolvedColor = if (showCreateStyleDrawer) {
                newTagColor
            } else {
                suggested.second
            }
            val resolvedGroup = if (showCreateStyleDrawer) newTagGroup else RecordUsageRanker.suggestTagGroup(trimmedQuery)
            val resolvedIcon = if (showCreateStyleDrawer && newTagIcon.isNotBlank()) {
                newTagIcon
            } else {
                suggested.first
            }
            coroutineScope.launch {
                onQuickCreateTag(trimmedQuery, resolvedGroup, resolvedColor, resolvedIcon)
                searchQuery = ""
                showCreateStyleDrawer = false
                isCreating = false
                focusManager.clearFocus()
                onReleaseImeFocus()
            }
        }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(if (compactMode) 6.dp else 8.dp)
    ) {
        // 顶栏标题 + 清空 / 完成
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "选择标签",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                if (selectedTagNames.isNotEmpty()) {
                    GlassAdaptivePill(
                        selected = true,
                        accentTint = MaterialTheme.colorScheme.primary,
                        fallbackColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                    ) {
                        Text(
                            text = "已选 ${selectedTagNames.size}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                        )
                    }
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (selectedTagNames.isNotEmpty()) {
                    Text(
                        text = "清空",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable(onClick = onClearTags)
                            .padding(horizontal = 6.dp, vertical = 3.dp)
                    )
                }
                if (onDone != null) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable {
                                focusManager.clearFocus()
                                onReleaseImeFocus()
                                onDone()
                            }
                    ) {
                        Text(
                            text = "完成",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onPrimary,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 4.dp)
                        )
                    }
                }
            }
        }

        // 搜索或直接输入新建栏
        InlineSearchInputBar(
            query = searchQuery,
            onQueryChange = { incoming ->
                searchQuery = incoming
                if (!showCreateStyleDrawer) {
                    newTagGroup = RecordUsageRanker.suggestTagGroup(incoming)
                    newTagColor = RecordUsageRanker.suggestTagStyle(incoming).second
                    newTagIcon = ""
                }
            },
            placeholder = "搜索或新建标签",
            onFocusGained = onRequestImeFocus,
            onFocusLost = onReleaseImeFocus,
            onDone = {
                if (browserData.canQuickCreate) {
                    triggerCreate()
                } else {
                    focusManager.clearFocus()
                    onReleaseImeFocus()
                }
            },
            height = if (compactMode) 33.dp else 36.dp
        )

        // 搜索词尚不存在时：立即呈现高亮「一键新建并选中」卡片 + 可选样式展开
        AnimatedVisibility(visible = browserData.canQuickCreate) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                GlassAdaptiveSurface(
                    shape = RoundedCornerShape(12.dp),
                    elevated = true,
                    tintColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.68f),
                    fallbackColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                    fallbackBorder = BorderStroke(0.7.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = !isCreating, onClick = triggerCreate)
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CartoonCategoryIcon(
                            iconKey = newTagIcon.ifBlank { RecordUsageRanker.suggestTagStyle(trimmedQuery).first },
                            size = 26.dp,
                            fallbackColorHex = newTagColor
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "新建并选中 #$trimmedQuery",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "分组：$newTagGroup（点右侧可微调分组/颜色）",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                            )
                        }
                        val styleBtnContent: @Composable () -> Unit = {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = if (showCreateStyleDrawer) "收起" else "样式",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Icon(
                                    imageVector = if (showCreateStyleDrawer) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(13.dp)
                                )
                            }
                        }
                        if (KairoTheme.semantic.isLiquidGlass) {
                            Surface(
                                shape = CircleShape,
                                color = Color.Transparent,
                                modifier = Modifier
                                    .liquidGlassPress(maxScale = 1.045f)
                                    .clip(CircleShape)
                                    .liquidGlassWithin(
                                        shape = CircleShape,
                                        active = showCreateStyleDrawer,
                                        accentTint = if (showCreateStyleDrawer) MaterialTheme.colorScheme.primary else null
                                    )
                                    .clickable { showCreateStyleDrawer = !showCreateStyleDrawer },
                                content = styleBtnContent
                            )
                        } else {
                            GlassAdaptivePill(
                                selected = showCreateStyleDrawer,
                                accentTint = MaterialTheme.colorScheme.primary,
                                fallbackColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.78f),
                                onClick = { showCreateStyleDrawer = !showCreateStyleDrawer },
                                content = styleBtnContent
                            )
                        }
                    }
                }

                AnimatedVisibility(visible = showCreateStyleDrawer) {
                    GlassAdaptiveSurface(
                        shape = RoundedCornerShape(12.dp),
                        fallbackColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        fallbackBorder = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(RecordUsageRanker.CANONICAL_TAG_GROUPS, key = { it }) { grp ->
                                    FilterPillSmall(
                                        label = grp,
                                        selected = newTagGroup == grp,
                                        accentColor = MaterialTheme.colorScheme.primary,
                                        withinCard = true,
                                        onClick = { newTagGroup = grp }
                                    )
                                }
                            }
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(KairoIcons.selectableColorPalette, key = { "tc_$it" }) { hex ->
                                    val selected = newTagColor == hex
                                    Box(
                                        modifier = Modifier
                                            .size(24.dp)
                                            .clip(CircleShape)
                                            .background(Color(hex))
                                            .then(
                                                if (selected) {
                                                    Modifier.border(
                                                        BorderStroke(2.dp, MaterialTheme.colorScheme.onSurface),
                                                        CircleShape
                                                    )
                                                } else Modifier
                                            )
                                            .clickable { newTagColor = hex },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (selected) {
                                            Icon(
                                                imageVector = Icons.Rounded.Check,
                                                contentDescription = null,
                                                tint = Color.White,
                                                modifier = Modifier.size(12.dp)
                                            )
                                        }
                                    }
                                }
                            }
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(QUICK_TAG_ICON_KEYS, key = { "ti_$it" }) { key ->
                                    val selected = newTagIcon == key
                                    val iconContent: @Composable () -> Unit = {
                                        Box(contentAlignment = Alignment.Center) {
                                            if (key.isEmpty()) {
                                                Text(
                                                    text = "自动",
                                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            } else {
                                                CartoonCategoryIcon(
                                                    iconKey = key,
                                                    size = 18.dp,
                                                    fallbackColorHex = newTagColor
                                                )
                                            }
                                        }
                                    }
                                    if (KairoTheme.semantic.isLiquidGlass) {
                                        Surface(
                                            shape = CircleShape,
                                            color = Color.Transparent,
                                            modifier = Modifier
                                                .size(28.dp)
                                                .liquidGlassPress(maxScale = 1.05f)
                                                .clip(CircleShape)
                                                .liquidGlassWithin(
                                                    shape = CircleShape,
                                                    active = selected,
                                                    accentTint = if (selected) Color(newTagColor) else null
                                                )
                                                .clickable { newTagIcon = key },
                                            content = iconContent
                                        )
                                    } else {
                                        GlassAdaptivePill(
                                            selected = selected,
                                            accentTint = Color(newTagColor),
                                            fallbackColor = if (selected) {
                                                Color(newTagColor).copy(alpha = 0.16f)
                                            } else {
                                                MaterialTheme.colorScheme.surfaceContainerHigh
                                            },
                                            fallbackBorder = if (selected) BorderStroke(1.dp, Color(newTagColor)) else null,
                                            onClick = { newTagIcon = key },
                                            modifier = Modifier.size(28.dp),
                                            content = iconContent
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 已选标签回显带（点一下直接取消）
        if (selectedTagNames.isNotEmpty()) {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                items(selectedTagNames, key = { "sel_$it" }) { tagName ->
                    val meta = tagMetaMap[tagName]
                    val colorHex = meta?.colorHex ?: RecordUsageRanker.stableFallbackColorHex(tagName)
                    val color = Color(colorHex)
                    val tagShape = RoundedCornerShape(7.dp)
                    val tagContent: @Composable () -> Unit = {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            CartoonCategoryIcon(
                                iconKey = meta?.icon?.takeIf { it.isNotBlank() } ?: RecordUsageRanker.suggestTagStyle(tagName).first,
                                size = 16.dp,
                                fallbackColorHex = colorHex
                            )
                            Text(
                                text = tagName,
                                style = MaterialTheme.typography.labelSmall,
                                color = catalogLabelColor(color),
                                fontWeight = FontWeight.Bold
                            )
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "移除",
                                tint = color,
                                modifier = Modifier.size(12.dp)
                            )
                        }
                    }
                    if (KairoTheme.semantic.isLiquidGlass) {
                        Surface(
                            shape = tagShape,
                            color = Color.Transparent,
                            modifier = Modifier
                                .liquidGlassPress(maxScale = 1.04f)
                                .clip(tagShape)
                                .liquidGlassWithin(
                                    shape = tagShape,
                                    active = true,
                                    accentTint = color
                                )
                                .clickable { onToggleTag(tagName) },
                            content = tagContent
                        )
                    } else {
                        GlassAdaptiveSurface(
                            shape = tagShape,
                            tintColor = color.copy(alpha = 0.18f),
                            fallbackColor = color.copy(alpha = 0.16f),
                            fallbackBorder = BorderStroke(0.9.dp, color.copy(alpha = 0.75f)),
                            onClick = { onToggleTag(tagName) },
                            content = tagContent
                        )
                    }
                }
            }
        }

        // 分组筛选
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            items(browserData.groups, key = { "grp_$it" }) { group ->
                FilterPillSmall(
                    label = group,
                    selected = activeGroup == group,
                    accentColor = MaterialTheme.colorScheme.primary,
                    onClick = { activeGroup = group }
                )
            }
        }

        // 舒展流式标签展示区
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (browserData.sections.isEmpty()) {
                Text(
                    text = if (trimmedQuery.isNotEmpty()) {
                        "未找到匹配「$trimmedQuery」的标签，点击上方即可新建"
                    } else {
                        "当前分组暂无标签"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 12.dp, horizontal = 4.dp)
                )
            } else {
                browserData.sections.forEach { section ->
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (activeGroup == RecordUsageRanker.TAG_TAB_ALL) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = section.groupName,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = "${section.tags.size}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                                )
                            }
                        }
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                            verticalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            section.tags.forEach { item: TagDisplayItem ->
                                val isSelected = item.name in selectedSet
                                TagBadgeChip(
                                    name = item.name,
                                    colorHex = item.colorHex,
                                    selected = isSelected,
                                    onClick = { onToggleTag(item.name) },
                                    iconKey = item.icon
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * 纯内嵌按分组账户列表（使用品牌卡通账户图标，支持排除账户、可选搜索与快捷回调）。
 */
@Composable
internal fun GroupedAccountPickerPanel(
    accounts: List<AccountEntity>,
    selectedAccountId: Long?,
    onSelect: (AccountEntity) -> Unit,
    excludedAccountId: Long? = null,
    modifier: Modifier = Modifier,
    showSearch: Boolean = false,
    onRequestImeFocus: () -> Unit = {},
    onReleaseImeFocus: () -> Unit = {}
) {
    val focusManager = LocalFocusManager.current
    var searchQuery by remember(excludedAccountId) { mutableStateOf("") }
    val listState = rememberLazyListState()

    val visibleAccounts = remember(accounts, excludedAccountId) {
        accounts.filter { it.id != excludedAccountId }
            .sortedWith(compareBy<AccountEntity> { it.sortOrder }.thenBy { it.id })
    }
    val normalizedQuery = remember(showSearch, searchQuery) {
        if (showSearch) searchQuery.trim().lowercase(Locale.ROOT) else ""
    }
    val filteredAccounts = remember(visibleAccounts, normalizedQuery) {
        if (normalizedQuery.isEmpty()) {
            visibleAccounts
        } else {
            val tokens = normalizedQuery.split(Regex("\\s+")).filter { it.isNotEmpty() }
            visibleAccounts.filter { acc ->
                val nameLower = acc.name.lowercase(Locale.ROOT)
                val codeLower = acc.currencyCode.lowercase(Locale.ROOT)
                val currencyNameLower = CurrencyCatalog.find(acc.currencyCode).nameZh.lowercase(Locale.ROOT)
                val groupLabelLower = AccountGroup.labelZh(acc.groupType).lowercase(Locale.ROOT)
                val noteLower = acc.note.lowercase(Locale.ROOT)
                tokens.all { token ->
                    nameLower.contains(token) ||
                        codeLower.contains(token) ||
                        currencyNameLower.contains(token) ||
                        groupLabelLower.contains(token) ||
                        noteLower.contains(token)
                }
            }
        }
    }
    val grouped = remember(filteredAccounts) {
        val byGroup = filteredAccounts.groupBy { it.groupType }
        val result = mutableListOf<Pair<String, List<AccountEntity>>>()
        AccountGroup.all.forEach { grp ->
            val list = byGroup[grp]
            if (!list.isNullOrEmpty()) {
                result.add(AccountGroup.labelZh(grp) to list)
            }
        }
        byGroup.forEach { (grp, list) ->
            if (grp !in AccountGroup.all && list.isNotEmpty()) {
                result.add(AccountGroup.labelZh(grp) to list)
            }
        }
        result
    }

    if (visibleAccounts.isEmpty()) {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .padding(vertical = 24.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "暂无可选账户",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        return
    }

    LaunchedEffect(normalizedQuery) {
        if (showSearch && grouped.isNotEmpty()) {
            listState.scrollToItem(0)
        }
    }

    val accountList: @Composable (Modifier) -> Unit = { listModifier ->
        if (grouped.isEmpty()) {
            Box(
                modifier = listModifier
                    .fillMaxWidth()
                    .padding(vertical = 24.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "未找到匹配账户",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = listModifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                grouped.forEachIndexed { idx, (groupLabel, groupAccounts) ->
                    item(key = "acc_hdr_${idx}_$groupLabel") {
                        Text(
                            text = groupLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(top = 4.dp, bottom = 2.dp, start = 2.dp)
                        )
                    }
                    items(groupAccounts, key = { "acc_${it.id}" }) { acc ->
                        val isSelected = acc.id == selectedAccountId
                        val accColor = Color(acc.colorHex)
                        GlassAdaptiveSurface(
                            shape = RoundedCornerShape(12.dp),
                            elevated = isSelected,
                            tintColor = if (isSelected) accColor.copy(alpha = 0.14f) else null,
                            fallbackColor = if (isSelected) {
                                accColor.copy(alpha = 0.12f)
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerLow
                            },
                            fallbackBorder = if (isSelected) {
                                BorderStroke(1.dp, accColor.copy(alpha = 0.7f))
                            } else {
                                BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
                            },
                            onClick = {
                                if (showSearch) {
                                    focusManager.clearFocus()
                                    onReleaseImeFocus()
                                }
                                onSelect(acc)
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 11.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                CartoonAccountIcon(
                                    iconKey = acc.icon,
                                    accountName = acc.name,
                                    colorHex = acc.colorHex,
                                    size = 32.dp
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = acc.name,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = if (isSelected) accColor else MaterialTheme.colorScheme.onSurface,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${acc.currencyCode} · 余额 ${MoneyAmount.format(acc.balanceMicros, acc.currencyCode)}",
                                        style = MaterialTheme.typography.bodySmall.tabular(),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (isSelected) {
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = "已选中",
                                        tint = accColor,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showSearch) {
        Column(
            modifier = modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            InlineSearchInputBar(
                query = searchQuery,
                onQueryChange = { searchQuery = it },
                placeholder = "搜索账户名、币种或分组",
                onFocusGained = onRequestImeFocus,
                onFocusLost = onReleaseImeFocus,
                onDone = {
                    focusManager.clearFocus()
                    onReleaseImeFocus()
                },
                height = 36.dp,
                modifier = Modifier.fillMaxWidth()
            )
            accountList(Modifier.weight(1f, fill = false))
        }
    } else {
        accountList(modifier)
    }
}

/**
 * 纯内嵌币种选择器（适用于无 Dialog 权限的悬浮窗及需要快速切换的场景，支持可选实时搜索）。
 */
@Composable
internal fun CurrencyInlinePickerPanel(
    selectedCode: String,
    pinnedCodes: List<String>,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
    showSearch: Boolean = false,
    onRequestImeFocus: () -> Unit = {},
    onReleaseImeFocus: () -> Unit = {}
) {
    val focusManager = LocalFocusManager.current
    var searchQuery by remember { mutableStateOf("") }
    val listState = rememberLazyListState()
    val effectiveQuery = if (showSearch) searchQuery else ""
    val currencies = remember(effectiveQuery, pinnedCodes) {
        CurrencyCatalog.search(effectiveQuery, pinnedCodes)
    }

    LaunchedEffect(effectiveQuery) {
        if (showSearch && currencies.isNotEmpty()) {
            listState.scrollToItem(0)
        }
    }

    val currencyList: @Composable (Modifier) -> Unit = { listModifier ->
        if (currencies.isEmpty()) {
            Box(
                modifier = listModifier
                    .fillMaxWidth()
                    .padding(vertical = 24.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "未找到匹配币种",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = listModifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(currencies, key = { "cur_${it.code}" }) { info ->
                    val isSelected = info.code.equals(selectedCode, ignoreCase = true)
                    GlassAdaptiveSurface(
                        shape = RoundedCornerShape(12.dp),
                        elevated = isSelected,
                        tintColor = if (isSelected) MaterialTheme.colorScheme.primaryContainer else null,
                        fallbackColor = if (isSelected) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerLow
                        },
                        fallbackBorder = if (isSelected) {
                            BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f))
                        } else {
                            BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
                        },
                        onClick = {
                            if (showSearch) {
                                focusManager.clearFocus()
                                onReleaseImeFocus()
                            }
                            onSelect(info.code)
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(text = info.flag, fontSize = 18.sp)
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${info.code} · ${info.nameZh}",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (isSelected) {
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    }
                                )
                                Text(
                                    text = "符号 ${info.symbol} · 小数位 ${info.minorDigits}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = "已选中",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showSearch) {
        Column(
            modifier = modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            InlineSearchInputBar(
                query = searchQuery,
                onQueryChange = { searchQuery = it },
                placeholder = "搜索币种代码或名称，如 TRY / 里拉",
                onFocusGained = onRequestImeFocus,
                onFocusLost = onReleaseImeFocus,
                onDone = {
                    focusManager.clearFocus()
                    onReleaseImeFocus()
                },
                height = 35.dp,
                modifier = Modifier.fillMaxWidth()
            )
            currencyList(Modifier.weight(1f, fill = false))
        }
    } else {
        currencyList(modifier)
    }
}

/**
 * 舒适触控 4 列数字计算器键盘（支持 + - × ÷ 四则算式与「再记一笔」双按钮模式）。
 */
@Suppress("UNUSED_PARAMETER")
@Composable
internal fun CompactCalculatorKeypad(
    hasOperator: Boolean,
    onDigit: (String) -> Unit,
    onDot: () -> Unit,
    onOperator: (Char) -> Unit,
    onEquals: () -> Unit,
    onBackspace: () -> Unit,
    onClear: () -> Unit,
    onHideKeypad: (() -> Unit)?,
    onSave: () -> Unit,
    saveLabel: String = "完成",
    showSaveAndContinue: Boolean = false,
    onSaveAndContinue: (() -> Unit)? = null,
    keyHeight: Dp = 44.dp,
    modifier: Modifier = Modifier
) {
    val gap = 5.dp
    val semantic = KairoTheme.semantic
    val isGlass = semantic.isLiquidGlass
    val glass = semantic.glass
    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (isGlass && glass != null) {
                    Modifier.background(glass.cardFill.copy(alpha = if (glass.isOledPureBlack) 0.28f else 0.18f))
                } else {
                    Modifier.background(MaterialTheme.colorScheme.surfaceContainerLowest)
                }
            )
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        val colWidth = (maxWidth - gap * 3) / 4
        val leftGroupWidth = colWidth * 3 + gap * 2

        Column(verticalArrangement = Arrangement.spacedBy(gap)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                CalcPadKey("清零", Modifier.width(colWidth), height = keyHeight, isSecondary = true, onClick = onClear)
                CalcPadKey("÷", Modifier.width(colWidth), height = keyHeight, isOperator = true) { onOperator('÷') }
                CalcPadKey("×", Modifier.width(colWidth), height = keyHeight, isOperator = true) { onOperator('×') }
                CalcPadIconKey(Icons.AutoMirrored.Rounded.Backspace, "退格", Modifier.width(colWidth), height = keyHeight, onClick = onBackspace)
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                CalcPadKey("7", Modifier.width(colWidth), height = keyHeight) { onDigit("7") }
                CalcPadKey("8", Modifier.width(colWidth), height = keyHeight) { onDigit("8") }
                CalcPadKey("9", Modifier.width(colWidth), height = keyHeight) { onDigit("9") }
                CalcPadKey("-", Modifier.width(colWidth), height = keyHeight, isOperator = true) { onOperator('-') }
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                CalcPadKey("4", Modifier.width(colWidth), height = keyHeight) { onDigit("4") }
                CalcPadKey("5", Modifier.width(colWidth), height = keyHeight) { onDigit("5") }
                CalcPadKey("6", Modifier.width(colWidth), height = keyHeight) { onDigit("6") }
                CalcPadKey("+", Modifier.width(colWidth), height = keyHeight, isOperator = true) { onOperator('+') }
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                Column(
                    modifier = Modifier.width(leftGroupWidth),
                    verticalArrangement = Arrangement.spacedBy(gap)
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                        CalcPadKey("1", Modifier.width(colWidth), height = keyHeight) { onDigit("1") }
                        CalcPadKey("2", Modifier.width(colWidth), height = keyHeight) { onDigit("2") }
                        CalcPadKey("3", Modifier.width(colWidth), height = keyHeight) { onDigit("3") }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                        if (onHideKeypad != null) {
                            CalcPadIconKey(
                                Icons.Rounded.KeyboardHide,
                                "收起键盘",
                                Modifier.width(colWidth),
                                height = keyHeight,
                                onClick = onHideKeypad
                            )
                        } else {
                            CalcPadKey("00", Modifier.width(colWidth), height = keyHeight) { onDigit("00") }
                        }
                        CalcPadKey("0", Modifier.width(colWidth), height = keyHeight) { onDigit("0") }
                        CalcPadKey(".", Modifier.width(colWidth), height = keyHeight, onClick = onDot)
                    }
                }

                if (showSaveAndContinue && onSaveAndContinue != null) {
                    Column(
                        modifier = Modifier.width(colWidth),
                        verticalArrangement = Arrangement.spacedBy(gap)
                    ) {
                        GlassAdaptiveSurface(
                            shape = RoundedCornerShape(11.dp),
                            elevated = true,
                            tintColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f),
                            fallbackColor = MaterialTheme.colorScheme.primaryContainer,
                            fallbackBorder = BorderStroke(0.6.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)),
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            onClick = onSaveAndContinue,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(keyHeight)
                                .liquidGlassPress(maxScale = 1.05f)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = "再记",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1
                                )
                            }
                        }
                        CalcPadPrimarySaveKey(
                            label = saveLabel,
                            textStyle = MaterialTheme.typography.titleSmall,
                            onClick = onSave,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(keyHeight)
                        )
                    }
                } else {
                    CalcPadPrimarySaveKey(
                        label = saveLabel,
                        textStyle = MaterialTheme.typography.titleMedium,
                        onClick = onSave,
                        modifier = Modifier
                            .width(colWidth)
                            .height(keyHeight * 2 + gap)
                    )
                }
            }
        }
    }
}

@Composable
private fun CalcPadPrimarySaveKey(
    label: String,
    textStyle: androidx.compose.ui.text.TextStyle,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val semantic = KairoTheme.semantic
    val glass = semantic.glass
    if (semantic.isLiquidGlass && glass != null) {
        val shape = remember { RoundedCornerShape(11.dp) }
        val fabBrush = remember(glass) { Brush.linearGradient(glass.fabGradient) }
        val rimBrush = remember(glass) {
            Brush.linearGradient(
                listOf(
                    Color.White.copy(alpha = if (glass.isDark) 0.48f else 0.85f),
                    glass.rimMid,
                    Color.White.copy(alpha = 0.28f)
                )
            )
        }
        Box(
            modifier = modifier
                .liquidGlassPress(maxScale = 1.05f)
                .clip(shape)
                .background(fabBrush)
                .border(BorderStroke(0.95.dp, rimBrush), shape)
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                style = textStyle,
                color = Color.White,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
        }
    } else {
        Button(
            onClick = onClick,
            shape = RoundedCornerShape(11.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary
            ),
            contentPadding = PaddingValues(0.dp),
            modifier = modifier
        ) {
            Text(
                text = label,
                style = textStyle,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun CalcPadKey(
    label: String,
    modifier: Modifier = Modifier,
    height: Dp = 44.dp,
    isOperator: Boolean = false,
    isSecondary: Boolean = false,
    onClick: () -> Unit
) {
    val semantic = KairoTheme.semantic
    val glass = semantic.glass
    val bg = when {
        isOperator -> MaterialTheme.colorScheme.secondaryContainer
        isSecondary -> MaterialTheme.colorScheme.surfaceContainerHigh
        else -> MaterialTheme.colorScheme.surfaceContainerLow
    }
    val fg = when {
        isOperator -> MaterialTheme.colorScheme.onSecondaryContainer
        isSecondary -> MaterialTheme.colorScheme.onSurfaceVariant
        else -> MaterialTheme.colorScheme.onSurface
    }
    val glassTint = when {
        isOperator && glass != null -> MaterialTheme.colorScheme.secondaryContainer.copy(
            alpha = if (glass.isDark) 0.56f else 0.68f
        )
        isSecondary && glass != null -> glass.chipFill
        else -> null
    }
    GlassAdaptiveSurface(
        shape = RoundedCornerShape(11.dp),
        elevated = !isSecondary,
        tintColor = glassTint,
        fallbackColor = bg,
        contentColor = fg,
        onClick = onClick,
        modifier = modifier
            .height(height)
            .liquidGlassPress(maxScale = 1.05f)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = label,
                style = if (isSecondary) {
                    MaterialTheme.typography.labelLarge
                } else {
                    MaterialTheme.typography.titleLarge.copy(fontSize = 18.sp).tabular()
                },
                color = fg,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun CalcPadIconKey(
    icon: ImageVector,
    contentDescription: String,
    modifier: Modifier = Modifier,
    height: Dp = 44.dp,
    onClick: () -> Unit
) {
    val glass = KairoTheme.semantic.glass
    GlassAdaptiveSurface(
        shape = RoundedCornerShape(11.dp),
        elevated = false,
        tintColor = glass?.chipFill,
        fallbackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        onClick = onClick,
        modifier = modifier
            .height(height)
            .liquidGlassPress(maxScale = 1.05f)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(19.dp)
            )
        }
    }
}

@Composable
internal fun InlineSearchInputBar(
    query: String,
    onQueryChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    leadingIcon: ImageVector? = Icons.Rounded.Search,
    onFocusGained: () -> Unit = {},
    onFocusLost: () -> Unit = {},
    onDone: () -> Unit = {},
    height: Dp = 35.dp
) {
    var hadFocus by remember { mutableStateOf(false) }
    val semantic = KairoTheme.semantic
    val isGlass = semantic.isLiquidGlass
    val glass = semantic.glass
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (isGlass && glass != null) glass.inputFill else MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(
            width = if (isGlass) 0.75.dp else 0.5.dp,
            color = if (isGlass && glass != null) glass.rimMid else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
        ),
        modifier = modifier.height(height)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (leadingIcon != null) {
                Icon(
                    imageVector = leadingIcon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(15.dp)
                )
            }
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterStart
            ) {
                if (query.isEmpty()) {
                    Text(
                        text = placeholder,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodySmall.copy(
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurface
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { onDone() }),
                    modifier = Modifier
                        .fillMaxWidth()
                        .onFocusChanged { state ->
                            if (state.isFocused) {
                                hadFocus = true
                                onFocusGained()
                            } else if (hadFocus) {
                                hadFocus = false
                                onFocusLost()
                            }
                        }
                )
            }
            if (query.isNotEmpty()) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "清除",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .size(15.dp)
                        .clip(CircleShape)
                        .clickable { onQueryChange("") }
                )
            }
        }
    }
}

@Composable
private fun InlineQuickCreateBanner(
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    GlassAdaptiveSurface(
        shape = RoundedCornerShape(12.dp),
        elevated = true,
        tintColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.68f),
        fallbackColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f),
        fallbackBorder = BorderStroke(0.7.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
        onClick = onClick,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(26.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                )
            }
        }
    }
}

@Composable
private fun FilterPillSmall(
    label: String,
    selected: Boolean,
    accentColor: Color,
    leadingIconKey: String? = null,
    withinCard: Boolean = false,
    onClick: () -> Unit
) {
    val pillContent: @Composable () -> Unit = {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (!leadingIconKey.isNullOrBlank()) {
                CartoonCategoryIcon(
                    iconKey = leadingIconKey,
                    size = 14.dp,
                    fallbackColorHex = 0xFF2AA876L
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp),
                color = if (selected) accentColor else MaterialTheme.colorScheme.onSurfaceVariant,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1
            )
        }
    }
    if (withinCard && KairoTheme.semantic.isLiquidGlass) {
        Surface(
            shape = CircleShape,
            color = Color.Transparent,
            modifier = Modifier
                .liquidGlassPress(maxScale = 1.045f)
                .clip(CircleShape)
                .liquidGlassWithin(
                    shape = CircleShape,
                    active = selected,
                    accentTint = if (selected) accentColor else null
                )
                .clickable(onClick = onClick),
            content = pillContent
        )
    } else {
        GlassAdaptivePill(
            selected = selected,
            accentTint = accentColor,
            fallbackColor = if (selected) {
                accentColor.copy(alpha = 0.14f)
            } else {
                MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.7f)
            },
            fallbackBorder = if (selected) {
                BorderStroke(0.9.dp, accentColor.copy(alpha = 0.75f))
            } else {
                null
            },
            onClick = onClick,
            content = pillContent
        )
    }
}

@Composable
internal fun GlassAdaptiveSurface(
    shape: Shape,
    modifier: Modifier = Modifier,
    elevated: Boolean = false,
    tintColor: Color? = null,
    fallbackColor: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    fallbackBorder: BorderStroke? = null,
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
    tonalElevation: Dp = 0.dp,
    shadowElevation: Dp = 0.dp,
    onClick: (() -> Unit)? = null,
    content: @Composable () -> Unit
) {
    val isGlass = KairoTheme.semantic.isLiquidGlass
    val glassModifier = modifier
        .clip(shape)
        .then(
            if (isGlass) {
                Modifier.liquidGlassSurface(
                    shape = shape,
                    elevated = elevated,
                    tintColor = tintColor
                )
            } else {
                Modifier
            }
        )
        .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)

    Surface(
        modifier = glassModifier,
        shape = shape,
        color = if (isGlass) Color.Transparent else fallbackColor,
        contentColor = contentColor,
        border = if (isGlass) null else fallbackBorder,
        tonalElevation = if (isGlass) 0.dp else tonalElevation,
        shadowElevation = if (isGlass) 0.dp else shadowElevation,
        content = content
    )
}

@Composable
internal fun GlassAdaptivePill(
    selected: Boolean = false,
    accentTint: Color? = null,
    modifier: Modifier = Modifier,
    fallbackColor: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    fallbackBorder: BorderStroke? = null,
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
    onClick: (() -> Unit)? = null,
    content: @Composable () -> Unit
) {
    val isGlass = KairoTheme.semantic.isLiquidGlass
    val pillModifier = modifier
        .clip(CircleShape)
        .then(
            if (isGlass) {
                Modifier.liquidGlassPill(selected = selected, accentTint = accentTint)
            } else {
                Modifier
            }
        )
        .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)

    Surface(
        modifier = pillModifier,
        shape = CircleShape,
        color = if (isGlass) Color.Transparent else fallbackColor,
        contentColor = contentColor,
        border = if (isGlass) null else fallbackBorder,
        content = content
    )
}

@Composable
internal fun kairoOutlinedTextFieldColors(): TextFieldColors {
    val semantic = KairoTheme.semantic
    val glass = semantic.glass
    if (!semantic.isLiquidGlass || glass == null) {
        return OutlinedTextFieldDefaults.colors()
    }
    return OutlinedTextFieldDefaults.colors(
        focusedContainerColor = glass.inputFill,
        unfocusedContainerColor = glass.inputFill,
        disabledContainerColor = glass.inputFill.copy(alpha = 0.55f),
        focusedBorderColor = glass.accentColor,
        unfocusedBorderColor = glass.rimMid
    )
}

@Composable
internal fun kairoFilterChipColors(): SelectableChipColors {
    val semantic = KairoTheme.semantic
    val glass = semantic.glass
    if (!semantic.isLiquidGlass || glass == null) {
        return FilterChipDefaults.filterChipColors()
    }
    return FilterChipDefaults.filterChipColors(
        containerColor = glass.chipFill,
        labelColor = MaterialTheme.colorScheme.onSurface,
        iconColor = MaterialTheme.colorScheme.onSurfaceVariant,
        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer.copy(
            alpha = if (glass.isDark) 0.78f else 0.85f
        ),
        selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
        selectedLeadingIconColor = MaterialTheme.colorScheme.primary
    )
}

@Composable
internal fun kairoFilterChipBorder(
    enabled: Boolean = true,
    selected: Boolean
): BorderStroke {
    val semantic = KairoTheme.semantic
    val glass = semantic.glass
    if (!semantic.isLiquidGlass || glass == null) {
        return FilterChipDefaults.filterChipBorder(enabled = enabled, selected = selected)
    }
    return FilterChipDefaults.filterChipBorder(
        enabled = enabled,
        selected = selected,
        borderColor = glass.rimMid,
        selectedBorderColor = glass.accentColor.copy(alpha = if (glass.isDark) 0.72f else 0.55f),
        borderWidth = 0.75.dp,
        selectedBorderWidth = 1.dp
    )
}

@Composable
internal fun kairoTabContainerColor(): Color =
    if (KairoTheme.semantic.isLiquidGlass) Color.Transparent else TabRowDefaults.primaryContainerColor

@Composable
internal fun KairoTabDivider() {
    HorizontalDivider(
        thickness = 0.5.dp,
        color = KairoTheme.semantic.glass?.hairline
            ?: MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun rememberLiquidGlassTopAppBarScrollBehavior(): TopAppBarScrollBehavior? =
    if (KairoTheme.semantic.isLiquidGlass) TopAppBarDefaults.pinnedScrollBehavior() else null

@Composable
internal fun Modifier.liquidGlassFabHighlight(
    shape: Shape = CircleShape
): Modifier {
    val glass = KairoTheme.semantic.glass
    return if (KairoTheme.semantic.isLiquidGlass && glass != null) {
        this.border(0.95.dp, glass.rimTopStart.copy(alpha = 0.78f), shape)
    } else {
        this
    }
}
