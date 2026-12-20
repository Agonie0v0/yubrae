package com.yubrae.app.ui.screens.transactions

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.Label
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.automirrored.rounded.Notes
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Receipt
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yubrae.app.core.model.MoneyAmount
import com.yubrae.app.data.db.AccountEntity
import com.yubrae.app.data.db.AliasMatchType
import com.yubrae.app.data.db.CategoryEntity
import com.yubrae.app.data.db.RawCaptureLogEntity
import com.yubrae.app.data.db.ReimburseStatus
import com.yubrae.app.data.db.TagEntity
import com.yubrae.app.data.db.TagTextCodec
import com.yubrae.app.data.db.TransactionEntity
import com.yubrae.app.data.db.TransactionStatus
import com.yubrae.app.data.db.TransactionType
import com.yubrae.app.ui.components.CartoonAccountIcon
import com.yubrae.app.ui.components.CartoonCategoryIcon
import com.yubrae.app.ui.components.CategoryIconBadge
import com.yubrae.app.ui.components.CompactHairlineDivider
import com.yubrae.app.ui.components.KairoFormats
import com.yubrae.app.ui.components.KairoIcons
import com.yubrae.app.ui.components.ReceiptThumbnailImage
import com.yubrae.app.ui.components.ReceiptZoomPreviewDialog
import com.yubrae.app.ui.components.TagBadgeChip
import com.yubrae.app.ui.components.YubraeDialog
import com.yubrae.app.ui.components.YubraeSheetShape
import com.yubrae.app.ui.components.formatPrivacyAmount
import com.yubrae.app.ui.components.transactionAmountColor
import com.yubrae.app.ui.components.yubraeSheetContainerColor
import com.yubrae.app.ui.theme.KairoTheme
import com.yubrae.app.ui.theme.liquidGlassPress
import com.yubrae.app.ui.theme.liquidGlassSurface
import com.yubrae.app.ui.theme.tabular
import com.yubrae.app.ui.viewmodel.KairoMainViewModel
import kotlin.math.abs

private val DetailHeroCardShape = RoundedCornerShape(20.dp)
private val DetailInfoCardShape = RoundedCornerShape(18.dp)
private val DetailLogCardShape = RoundedCornerShape(14.dp)
private val DetailActionShape = RoundedCornerShape(14.dp)
private val DetailThumbShape = RoundedCornerShape(12.dp)
private val BatchCategoryRowShape = RoundedCornerShape(12.dp)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun TransactionDetailSheet(
    transaction: TransactionEntity,
    account: AccountEntity?,
    toAccount: AccountEntity?,
    category: CategoryEntity?,
    parentCategory: CategoryEntity? = null,
    refundedMicros: Long = 0L,
    ledgerName: String?,
    tagMap: Map<String, TagEntity>,
    accounts: List<AccountEntity>,
    privacyMasked: Boolean,
    viewModel: KairoMainViewModel,
    onConfirm: () -> Unit,
    onEdit: () -> Unit,
    onRefund: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var captureLog by remember(transaction.rawEventId) { mutableStateOf<RawCaptureLogEntity?>(null) }
    var showRawCaptureLog by remember(transaction.id, transaction.rawEventId) { mutableStateOf(false) }
    var showPromoteDialog by remember { mutableStateOf(false) }
    var zoomImagePath by remember { mutableStateOf<String?>(null) }

    val attachments = remember(transaction.attachmentPaths) {
        transaction.attachmentPaths
            .split(";")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
    }
    val categoryDisplayName = remember(category?.name, parentCategory?.name) {
        when {
            category != null && parentCategory != null -> "${parentCategory.name}-${category.name}"
            category != null -> category.name
            else -> null
        }
    }

    LaunchedEffect(transaction.rawEventId) {
        val logId = transaction.rawEventId
        captureLog = if (logId != null) viewModel.findCaptureLogById(logId) else null
    }

    val semantic = KairoTheme.semantic
    val activeGlass = if (semantic.isLiquidGlass) semantic.glass else null
    val isGlass = activeGlass != null
    val sheetBgColor = if (activeGlass != null) {
        val minAlpha = when {
            activeGlass.isOledPureBlack -> 0.96f
            activeGlass.isDark -> 0.94f
            else -> 0.94f
        }
        activeGlass.sheetFill.copy(alpha = activeGlass.sheetFill.alpha.coerceAtLeast(minAlpha))
    } else {
        yubraeSheetContainerColor()
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = YubraeSheetShape,
        containerColor = sheetBgColor,
        contentColor = MaterialTheme.colorScheme.onSurface,
        tonalElevation = if (isGlass) 0.dp else BottomSheetDefaults.Elevation,
        dragHandle = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp, bottom = 6.dp),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(width = 36.dp, height = 4.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.26f))
                )
            }
        }
    ) {
        val isPendingStatus = transaction.status == TransactionStatus.PENDING
        val amountColor = transactionAmountColor(transaction.type)
        val signedOrig = when (transaction.type) {
            TransactionType.EXPENSE -> -abs(transaction.origAmountMicros)
            TransactionType.INCOME -> abs(transaction.origAmountMicros)
            else -> transaction.origAmountMicros
        }
        val showHeaderCurrencyCode = !transaction.origCurrency.equals("CNY", ignoreCase = true)
        val formattedHeaderAmount = formatPrivacyAmount(
            privacyMasked,
            MoneyAmount.format(
                signedOrig,
                transaction.origCurrency,
                showSign = transaction.type != TransactionType.TRANSFER,
                showCurrencyCode = showHeaderCurrencyCode
            )
        )
        val formattedCopyAmount = formatPrivacyAmount(
            privacyMasked,
            MoneyAmount.format(
                signedOrig,
                transaction.origCurrency,
                showSign = transaction.type != TransactionType.TRANSFER,
                showCurrencyCode = true
            )
        )
        val prettyCategoryLabel = remember(category?.name, parentCategory?.name) {
            when {
                category != null && parentCategory != null -> "${parentCategory.name} · ${category.name}"
                category != null -> category.name
                else -> null
            }
        }
        val heroTitle = when {
            transaction.type == TransactionType.TRANSFER -> {
                "${account?.name ?: "转出"} → ${toAccount?.name ?: "转入"}"
            }
            transaction.merchant.isNotBlank() -> transaction.merchant
            prettyCategoryLabel != null -> prettyCategoryLabel
            else -> KairoFormats.transactionTypeLabel(transaction.type)
        }
        val showCategorySubtitle = transaction.type != TransactionType.TRANSFER &&
            transaction.merchant.isNotBlank() &&
            prettyCategoryLabel != null

        val topControlFill = when {
            activeGlass != null && activeGlass.isOledPureBlack -> Color(0xFF1A2232).copy(alpha = 0.88f)
            activeGlass != null && activeGlass.isDark -> Color(0xFFFFFFFF).copy(alpha = 0.08f)
            activeGlass != null -> Color(0xFFFFFFFF).copy(alpha = 0.86f)
            else -> MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.72f)
        }
        val topControlBorder = when {
            activeGlass != null && activeGlass.isDark -> BorderStroke(0.75.dp, Color.White.copy(alpha = 0.12f))
            activeGlass != null -> BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.40f))
            else -> BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 1. 精简顶栏：来源胶囊 + 状态指示 | 复制 + 关闭圆形按钮
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = topControlFill,
                        border = topControlBorder
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = KairoFormats.channelIcon(transaction.sourceType),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = KairoFormats.channelLabel(transaction.sourceType),
                                style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.5.sp),
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                softWrap = false
                            )
                            if (!isPendingStatus) {
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(semantic.income)
                                )
                            }
                        }
                    }

                    if (isPendingStatus) {
                        Surface(
                            shape = CircleShape,
                            color = semantic.warning.copy(alpha = if (semantic.isDark) 0.18f else 0.14f),
                            border = BorderStroke(0.75.dp, semantic.warning.copy(alpha = 0.35f))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(semantic.warning)
                                )
                                Text(
                                    text = "待核对",
                                    style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.sp),
                                    fontWeight = FontWeight.SemiBold,
                                    color = semantic.warning,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.width(8.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = topControlFill,
                        border = topControlBorder,
                        modifier = Modifier
                            .size(32.dp)
                            .liquidGlassPress(maxScale = 1.06f)
                            .clip(CircleShape)
                            .clickable {
                                val summary = buildTransactionCopySummary(
                                    tx = transaction,
                                    formattedAmount = formattedCopyAmount,
                                    categoryLabel = categoryDisplayName,
                                    accountName = account?.name,
                                    toAccountName = toAccount?.name,
                                    ledgerName = ledgerName
                                )
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                clipboard?.setPrimaryClip(ClipData.newPlainText("transaction_detail", summary))
                                viewModel.showMessage("已复制账单详情")
                            }
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.ContentCopy,
                                contentDescription = "复制账单详情",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                    }

                    Surface(
                        shape = CircleShape,
                        color = topControlFill,
                        border = topControlBorder,
                        modifier = Modifier
                            .size(32.dp)
                            .liquidGlassPress(maxScale = 1.06f)
                            .clip(CircleShape)
                            .clickable(onClick = onDismiss)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "关闭",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }

            // 2. 居中 Hero 凭证主卡（语义色柔光 + 大图标 + 商户/分类 + 32sp 等宽金额 + 外币汇率与费用拆解）
            DetailReceiptCard(
                shape = DetailHeroCardShape,
                elevated = true
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .drawBehind {
                            if (size.width > 0f && size.height > 0f) {
                                drawRect(
                                    brush = Brush.radialGradient(
                                        colors = listOf(
                                            amountColor.copy(alpha = if (semantic.isDark) 0.22f else 0.13f),
                                            Color.Transparent
                                        ),
                                        center = Offset(size.width * 0.5f, 0f),
                                        radius = (size.width * 0.52f).coerceAtLeast(1f)
                                    )
                                )
                            }
                        }
                ) {

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        // 图标视觉锚点
                        when (transaction.type) {
                            TransactionType.TRANSFER -> {
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = semantic.transfer.copy(alpha = if (semantic.isDark) 0.16f else 0.10f),
                                    border = BorderStroke(0.75.dp, semantic.transfer.copy(alpha = 0.22f))
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        CartoonAccountIcon(
                                            iconKey = account?.icon ?: "wallet",
                                            accountName = account?.name.orEmpty(),
                                            colorHex = account?.colorHex ?: 0xFF2AA876L,
                                            size = 34.dp
                                        )
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                                            contentDescription = null,
                                            tint = semantic.transfer,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        CartoonAccountIcon(
                                            iconKey = toAccount?.icon ?: "wallet",
                                            accountName = toAccount?.name.orEmpty(),
                                            colorHex = toAccount?.colorHex ?: 0xFF3B82F6L,
                                            size = 34.dp
                                        )
                                    }
                                }
                            }
                            TransactionType.ADJUST -> {
                                CartoonAccountIcon(
                                    iconKey = account?.icon ?: "wallet",
                                    accountName = account?.name.orEmpty(),
                                    colorHex = account?.colorHex ?: 0xFF2AA876L,
                                    size = 50.dp
                                )
                            }
                            else -> {
                                val badgeColor = Color(category?.colorHex ?: 0xFF2AA876L)
                                Box(
                                    modifier = Modifier
                                        .size(52.dp)
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(
                                            badgeColor.copy(alpha = if (semantic.isDark) 0.22f else 0.14f)
                                        )
                                        .border(
                                            width = 0.8.dp,
                                            color = badgeColor.copy(alpha = if (semantic.isDark) 0.36f else 0.22f),
                                            shape = RoundedCornerShape(16.dp)
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    CartoonCategoryIcon(
                                        iconKey = category?.icon ?: "category",
                                        size = 36.dp,
                                        fallbackColorHex = category?.colorHex ?: 0xFF2AA876L
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        // 主标题（商户名优先，其次分类名）
                        Text(
                            text = heroTitle,
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontSize = 16.5.sp,
                                lineHeight = 22.sp
                            ),
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )

                        Spacer(modifier = Modifier.height(6.dp))

                        // 副标题与轻徽章行：分类 + 类型 + 退款/报销/统计标记
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                            verticalArrangement = Arrangement.spacedBy(5.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (showCategorySubtitle) {
                                Text(
                                    text = prettyCategoryLabel!!,
                                    style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.align(Alignment.CenterVertically)
                                )
                            }
                            DetailSemanticMicroPill(
                                text = KairoFormats.transactionTypeLabel(transaction.type),
                                tint = amountColor
                            )
                            if (transaction.refundOfTxId != null) {
                                DetailSemanticMicroPill(
                                    text = "关联退款",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                            if (transaction.reimburseStatus == ReimburseStatus.PENDING) {
                                DetailSemanticMicroPill(
                                    text = "待报销",
                                    tint = semantic.warning
                                )
                            } else if (transaction.reimburseStatus == ReimburseStatus.REIMBURSED) {
                                DetailSemanticMicroPill(
                                    text = "已报销",
                                    tint = semantic.income
                                )
                            }
                            if (transaction.excludeFromStats) {
                                DetailSemanticMicroPill(
                                    text = "不计入统计",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (transaction.excludeFromBudget) {
                                DetailSemanticMicroPill(
                                    text = "不计入预算",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        // 核心大号等宽金额
                        val heroAmountFontSize = when {
                            formattedHeaderAmount.length >= 16 -> 24.sp
                            formattedHeaderAmount.length >= 13 -> 28.sp
                            else -> 32.sp
                        }
                        Text(
                            text = formattedHeaderAmount,
                            style = MaterialTheme.typography.headlineLarge.copy(
                                fontSize = heroAmountFontSize,
                                lineHeight = (heroAmountFontSize.value + 6f).sp,
                                letterSpacing = (-0.6).sp
                            ).tabular(),
                            fontWeight = FontWeight.Bold,
                            color = amountColor,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )

                        // 多币种入账与折算副行
                        val hasAccountFx = !transaction.origCurrency.equals(transaction.accountCurrency, true)
                        val hasBaseFx = !transaction.origCurrency.equals(transaction.baseCurrency, true)
                        if (hasAccountFx || hasBaseFx) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (semantic.isDark) {
                                    Color.White.copy(alpha = 0.06f)
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.65f)
                                }
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    if (hasAccountFx) {
                                        Text(
                                            text = formatPrivacyAmount(
                                                privacyMasked,
                                                "账户入账 ${MoneyAmount.format(transaction.accountAmountMicros, transaction.accountCurrency, showCurrencyCode = true)} · 汇率 1 ${transaction.origCurrency} = ${MoneyAmount.formatRate(transaction.rateToAccountMicros)} ${transaction.accountCurrency}"
                                            ),
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp).tabular(),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            textAlign = TextAlign.Center
                                        )
                                    }
                                    if (hasBaseFx) {
                                        val frozenBase = MoneyAmount.convert(transaction.origAmountMicros, transaction.rateToBaseMicros)
                                        Text(
                                            text = formatPrivacyAmount(
                                                privacyMasked,
                                                "折算 ${transaction.baseCurrency} ${MoneyAmount.format(frozenBase, transaction.baseCurrency)} · 汇率 ${MoneyAmount.formatRate(transaction.rateToBaseMicros)}"
                                            ),
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp).tabular(),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            textAlign = TextAlign.Center
                                        )
                                    }
                                }
                            }
                        }

                        // 优惠 / 手续费 / 关联退款 / 转账双边小票拆解区
                        val hasLinkedRefund = transaction.type == TransactionType.EXPENSE && refundedMicros > 0L
                        if (transaction.discountAmountMicros > 0L || transaction.feeAmountMicros > 0L || hasLinkedRefund) {
                            val showOrigCode = !transaction.origCurrency.equals("CNY", ignoreCase = true)
                            Spacer(modifier = Modifier.height(12.dp))
                            ReceiptDashedDivider(
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                when (transaction.type) {
                                    TransactionType.TRANSFER -> {
                                        val resolvedToCur = transaction.toCurrency ?: transaction.origCurrency
                                        val resolvedToMicros = transaction.toAmountMicros
                                            ?: (transaction.origAmountMicros + transaction.discountAmountMicros - transaction.feeAmountMicros)
                                                .coerceAtLeast(0L)
                                        val showToCode = !resolvedToCur.equals("CNY", ignoreCase = true)
                                        DetailAmountBreakdownRow(
                                            label = "转出实扣",
                                            value = formatPrivacyAmount(
                                                privacyMasked,
                                                MoneyAmount.format(
                                                    transaction.origAmountMicros,
                                                    transaction.origCurrency,
                                                    showCurrencyCode = showOrigCode
                                                )
                                            )
                                        )
                                        DetailAmountBreakdownRow(
                                            label = "转入到账",
                                            value = formatPrivacyAmount(
                                                privacyMasked,
                                                MoneyAmount.format(
                                                    resolvedToMicros,
                                                    resolvedToCur,
                                                    showCurrencyCode = showToCode
                                                )
                                            ),
                                            valueColor = semantic.transfer,
                                            bold = true
                                        )
                                        if (transaction.discountAmountMicros > 0L) {
                                            DetailAmountBreakdownRow(
                                                label = "已享优惠",
                                                value = formatPrivacyAmount(
                                                    privacyMasked,
                                                    MoneyAmount.format(
                                                        transaction.discountAmountMicros,
                                                        transaction.origCurrency,
                                                        showCurrencyCode = showOrigCode
                                                    )
                                                ),
                                                valueColor = semantic.income,
                                                bold = true
                                            )
                                        }
                                        if (transaction.feeAmountMicros > 0L) {
                                            DetailAmountBreakdownRow(
                                                label = "手续费",
                                                value = formatPrivacyAmount(
                                                    privacyMasked,
                                                    MoneyAmount.format(
                                                        transaction.feeAmountMicros,
                                                        transaction.origCurrency,
                                                        showCurrencyCode = showOrigCode
                                                    )
                                                ),
                                                valueColor = semantic.warning,
                                                bold = true
                                            )
                                        }
                                    }
                                    TransactionType.EXPENSE -> {
                                        if (transaction.discountAmountMicros > 0L || transaction.feeAmountMicros > 0L) {
                                            val nominalMicros = (transaction.origAmountMicros + transaction.discountAmountMicros - transaction.feeAmountMicros)
                                                .coerceAtLeast(0L)
                                            DetailAmountBreakdownRow(
                                                label = "商品原价",
                                                value = formatPrivacyAmount(
                                                    privacyMasked,
                                                    MoneyAmount.format(
                                                        nominalMicros,
                                                        transaction.origCurrency,
                                                        showCurrencyCode = showOrigCode
                                                    )
                                                )
                                            )
                                            if (transaction.discountAmountMicros > 0L) {
                                                DetailAmountBreakdownRow(
                                                    label = "已享优惠",
                                                    value = formatPrivacyAmount(
                                                        privacyMasked,
                                                        "-${MoneyAmount.format(transaction.discountAmountMicros, transaction.origCurrency, showCurrencyCode = showOrigCode)}"
                                                    ),
                                                    valueColor = semantic.income,
                                                    bold = true
                                                )
                                            }
                                            if (transaction.feeAmountMicros > 0L) {
                                                DetailAmountBreakdownRow(
                                                    label = "手续费",
                                                    value = formatPrivacyAmount(
                                                        privacyMasked,
                                                        "+${MoneyAmount.format(transaction.feeAmountMicros, transaction.origCurrency, showCurrencyCode = showOrigCode)}"
                                                    ),
                                                    valueColor = semantic.warning,
                                                    bold = true
                                                )
                                            }
                                            DetailAmountBreakdownRow(
                                                label = "实际支付",
                                                value = formatPrivacyAmount(
                                                    privacyMasked,
                                                    MoneyAmount.format(
                                                        transaction.origAmountMicros,
                                                        transaction.origCurrency,
                                                        showCurrencyCode = showOrigCode
                                                    )
                                                ),
                                                valueColor = semantic.expense,
                                                bold = true
                                            )
                                        }
                                        if (hasLinkedRefund) {
                                            val netMicros = (abs(transaction.origAmountMicros) - refundedMicros).coerceAtLeast(0L)
                                            DetailAmountBreakdownRow(
                                                label = "已关联退款",
                                                value = formatPrivacyAmount(
                                                    privacyMasked,
                                                    MoneyAmount.format(refundedMicros, transaction.origCurrency, showCurrencyCode = showOrigCode)
                                                ),
                                                valueColor = semantic.warning,
                                                bold = true
                                            )
                                            DetailAmountBreakdownRow(
                                                label = "净支出",
                                                value = formatPrivacyAmount(
                                                    privacyMasked,
                                                    MoneyAmount.format(netMicros, transaction.origCurrency, showCurrencyCode = showOrigCode)
                                                ),
                                                valueColor = semantic.expense,
                                                bold = true
                                            )
                                        }
                                    }
                                    TransactionType.INCOME -> {
                                        val grossMicros = transaction.origAmountMicros + transaction.feeAmountMicros
                                        DetailAmountBreakdownRow(
                                            label = "应收原额",
                                            value = formatPrivacyAmount(
                                                privacyMasked,
                                                MoneyAmount.format(
                                                    grossMicros,
                                                    transaction.origCurrency,
                                                    showCurrencyCode = showOrigCode
                                                )
                                            )
                                        )
                                        if (transaction.feeAmountMicros > 0L) {
                                            DetailAmountBreakdownRow(
                                                label = "手续费",
                                                value = formatPrivacyAmount(
                                                    privacyMasked,
                                                    "-${MoneyAmount.format(transaction.feeAmountMicros, transaction.origCurrency, showCurrencyCode = showOrigCode)}"
                                                ),
                                                valueColor = semantic.warning,
                                                bold = true
                                            )
                                        }
                                        DetailAmountBreakdownRow(
                                            label = "实际入账",
                                            value = formatPrivacyAmount(
                                                privacyMasked,
                                                MoneyAmount.format(
                                                    transaction.origAmountMicros,
                                                    transaction.origCurrency,
                                                    showCurrencyCode = showOrigCode
                                                )
                                            ),
                                            valueColor = semantic.income,
                                            bold = true
                                        )
                                    }
                                    else -> Unit
                                }
                            }
                        }
                    }
                }
            }

            // 3. 结构化交易明细信息卡（高可读玻璃底 + 图标引导 + 内缩极细分割线）
            val detailTags = remember(transaction.tags) { TagTextCodec.parse(transaction.tags) }
            val accountFieldLabel = when (transaction.type) {
                TransactionType.EXPENSE -> "付款账户"
                TransactionType.INCOME -> "收款账户"
                TransactionType.TRANSFER -> "转账路径"
                else -> "关联账户"
            }

            DetailReceiptCard(
                shape = DetailInfoCardShape,
                elevated = false
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 4.dp)
                ) {
                    // 账户行（附带彩色账户图标）
                    DetailIconRow(
                        icon = Icons.Rounded.AccountBalanceWallet,
                        label = accountFieldLabel
                    ) {
                        if (toAccount != null) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                CartoonAccountIcon(
                                    iconKey = account?.icon ?: "wallet",
                                    accountName = account?.name.orEmpty(),
                                    colorHex = account?.colorHex ?: 0xFF2AA876L,
                                    size = 20.dp
                                )
                                Text(
                                    text = account?.name ?: "未知",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(13.dp)
                                )
                                CartoonAccountIcon(
                                    iconKey = toAccount.icon,
                                    accountName = toAccount.name,
                                    colorHex = toAccount.colorHex,
                                    size = 20.dp
                                )
                                Text(
                                    text = toAccount.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        } else {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                if (account != null) {
                                    CartoonAccountIcon(
                                        iconKey = account.icon,
                                        accountName = account.name,
                                        colorHex = account.colorHex,
                                        size = 20.dp
                                    )
                                }
                                Text(
                                    text = account?.name ?: "未知账户",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    if (!ledgerName.isNullOrBlank()) {
                        CompactHairlineDivider(startIndent = 24.dp)
                        DetailIconRow(
                            icon = Icons.AutoMirrored.Rounded.MenuBook,
                            label = "所属账本"
                        ) {
                            Text(
                                text = ledgerName,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    CompactHairlineDivider(startIndent = 24.dp)
                    DetailIconRow(
                        icon = Icons.Rounded.Schedule,
                        label = "交易时间"
                    ) {
                        Text(
                            text = KairoFormats.formatDateTime(transaction.timestamp),
                            style = MaterialTheme.typography.bodyMedium.tabular(),
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            softWrap = false
                        )
                    }

                    if (detailTags.isNotEmpty()) {
                        CompactHairlineDivider(startIndent = 24.dp)
                        DetailIconRow(
                            icon = Icons.AutoMirrored.Rounded.Label,
                            label = "标签",
                            verticalAlignment = Alignment.Top
                        ) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                detailTags.forEach { tagName ->
                                    val tag = tagMap[tagName]
                                    TagBadgeChip(
                                        name = tagName,
                                        colorHex = tag?.colorHex ?: KairoIcons.fallbackTagColorHex(tagName),
                                        compact = true,
                                        iconKey = tag?.icon.orEmpty()
                                    )
                                }
                            }
                        }
                    }

                    if (transaction.note.isNotBlank()) {
                        CompactHairlineDivider(startIndent = 24.dp)
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.Notes,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = "备注",
                                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (semantic.isDark) {
                                    Color.White.copy(alpha = 0.05f)
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.55f)
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = transaction.note,
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        fontSize = 13.sp,
                                        lineHeight = 19.sp
                                    ),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                                )
                            }
                        }
                    }
                }
            }

            // 4. 小票图片附件卡片（点击放大预览）
            if (attachments.isNotEmpty()) {
                DetailReceiptCard(
                    shape = DetailInfoCardShape,
                    elevated = false
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Receipt,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = "小票凭证 (${attachments.size})",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(attachments, key = { it }, contentType = { "receipt_thumb" }) { path ->
                                ReceiptThumbnailImage(
                                    path = path,
                                    modifier = Modifier
                                        .size(76.dp)
                                        .clip(DetailThumbShape)
                                        .clickable { zoomImagePath = path }
                                )
                            }
                        }
                    }
                }
            }

            // 5. 克制版原始捕获报文溯源收纳条（默认折叠）
            captureLog?.let { log ->
                val logBg = when {
                    activeGlass != null && activeGlass.isOledPureBlack -> Color(0xFF141B28).copy(alpha = 0.85f)
                    activeGlass != null && activeGlass.isDark -> Color.White.copy(alpha = 0.06f)
                    activeGlass != null -> Color.White.copy(alpha = 0.78f)
                    else -> MaterialTheme.colorScheme.surfaceContainerLow
                }
                val logBorder = when {
                    activeGlass != null && activeGlass.isDark -> BorderStroke(0.75.dp, Color.White.copy(alpha = 0.11f))
                    activeGlass != null -> BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                    else -> BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                }
                Surface(
                    shape = DetailLogCardShape,
                    color = logBg,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    border = logBorder,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(DetailLogCardShape)
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showRawCaptureLog = !showRawCaptureLog }
                                .padding(horizontal = 13.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(7.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Description,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = "自动识别溯源 · ${KairoFormats.channelLabel(log.channel)} (#${log.id})",
                                    style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp),
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = if (showRawCaptureLog) "收起" else "查看",
                                    style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp),
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Icon(
                                    imageVector = if (showRawCaptureLog) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                    contentDescription = if (showRawCaptureLog) "收起原始报文" else "查看原始报文",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(17.dp)
                                )
                            }
                        }
                        AnimatedVisibility(visible = showRawCaptureLog) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 13.dp, end = 13.dp, bottom = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (semantic.isDark) {
                                        Color.Black.copy(alpha = 0.28f)
                                    } else {
                                        MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.65f)
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text(
                                            text = "${log.sourcePackage} · ${log.parserUsed.ifBlank { "-" }}",
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontFamily = FontFamily.Monospace,
                                                fontSize = 11.sp
                                            ),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        if (log.title.isNotBlank()) {
                                            Text(
                                                text = "标题：${log.title}",
                                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp),
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                        }
                                        Text(
                                            text = log.content,
                                            style = MaterialTheme.typography.bodySmall.copy(
                                                fontFamily = FontFamily.Monospace,
                                                fontSize = 11.sp,
                                                lineHeight = 16.sp
                                            ),
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                }
                                TextButton(
                                    onClick = { showPromoteDialog = true },
                                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                                    modifier = Modifier.height(28.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Fingerprint,
                                        contentDescription = null,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = "设为账户指纹",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 6. 底部主次分层操作栏（左侧淡红删除图标钮 + 中间次级柔底钮 + 右侧主色实心 CTA）
            val secondaryBtnBg = when {
                activeGlass != null && activeGlass.isOledPureBlack -> Color(0xFF1A2232).copy(alpha = 0.90f)
                activeGlass != null && activeGlass.isDark -> Color.White.copy(alpha = 0.09f)
                activeGlass != null -> Color.White.copy(alpha = 0.92f)
                else -> MaterialTheme.colorScheme.surfaceContainerHigh
            }
            val secondaryBtnBorder = when {
                activeGlass != null && activeGlass.isDark -> BorderStroke(0.85.dp, Color.White.copy(alpha = 0.14f))
                activeGlass != null -> BorderStroke(0.85.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.42f))
                else -> BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(9.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // 克制防误触删除图标钮
                Surface(
                    shape = DetailActionShape,
                    color = MaterialTheme.colorScheme.error.copy(alpha = if (semantic.isDark) 0.15f else 0.10f),
                    border = BorderStroke(
                        width = 0.8.dp,
                        color = MaterialTheme.colorScheme.error.copy(alpha = if (semantic.isDark) 0.28f else 0.20f)
                    ),
                    modifier = Modifier
                        .size(46.dp)
                        .liquidGlassPress(maxScale = 1.05f)
                        .clip(DetailActionShape)
                        .clickable(onClick = onDelete)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Delete,
                            contentDescription = "删除账单",
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }

                if (isPendingStatus) {
                    // 待核对模式：次级「编辑」+ 主操作「确认入账」
                    Surface(
                        shape = DetailActionShape,
                        color = secondaryBtnBg,
                        border = secondaryBtnBorder,
                        modifier = Modifier
                            .weight(1f)
                            .height(46.dp)
                            .liquidGlassPress(maxScale = 1.03f)
                            .clip(DetailActionShape)
                            .clickable(onClick = onEdit)
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Edit,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "编辑",
                                style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp),
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }

                    Button(
                        onClick = onConfirm,
                        shape = DetailActionShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = semantic.income,
                            contentColor = Color.White
                        ),
                        contentPadding = PaddingValues(horizontal = 12.dp),
                        modifier = Modifier
                            .weight(1.45f)
                            .height(46.dp)
                            .liquidGlassPress(maxScale = 1.03f)
                    ) {
                        Icon(Icons.Rounded.Check, null, modifier = Modifier.size(17.dp))
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = "确认入账",
                            style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp),
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                } else {
                    // 常规模式：支出显示次级「退款」+ 主操作「编辑账单」
                    if (transaction.type == TransactionType.EXPENSE) {
                        Surface(
                            shape = DetailActionShape,
                            color = secondaryBtnBg,
                            border = secondaryBtnBorder,
                            modifier = Modifier
                                .weight(1f)
                                .height(46.dp)
                                .liquidGlassPress(maxScale = 1.03f)
                                .clip(DetailActionShape)
                                .clickable(onClick = onRefund)
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Replay,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = "退款",
                                    style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp),
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }

                    Button(
                        onClick = onEdit,
                        shape = DetailActionShape,
                        contentPadding = PaddingValues(horizontal = 14.dp),
                        modifier = Modifier
                            .weight(if (transaction.type == TransactionType.EXPENSE) 1.45f else 1f)
                            .height(46.dp)
                            .liquidGlassPress(maxScale = 1.03f)
                    ) {
                        Icon(Icons.Rounded.Edit, null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "编辑账单",
                            style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp),
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        }
    }

    zoomImagePath?.let { path ->
        ReceiptZoomPreviewDialog(
            imagePath = path,
            onDismiss = { zoomImagePath = null }
        )
    }

    if (showPromoteDialog && captureLog != null) {
        val log = captureLog!!
        var selectedAccountId by remember { mutableStateOf(transaction.accountId) }
        var matchType by remember { mutableStateOf(AliasMatchType.PACKAGE) }
        var pattern by remember { mutableStateOf(log.sourcePackage) }
        YubraeDialog(
            onDismissRequest = { showPromoteDialog = false },
            title = "沉淀为账户指纹",
            icon = Icons.Rounded.Fingerprint,
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.promoteLogToAlias(log.id, selectedAccountId, pattern.trim(), matchType) {
                            showPromoteDialog = false
                        }
                    },
                    shape = BatchCategoryRowShape
                ) { Text("保存指纹") }
            },
            dismissButton = {
                TextButton(
                    onClick = { showPromoteDialog = false },
                    shape = BatchCategoryRowShape
                ) { Text("取消") }
            }
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("目标账户：", style = MaterialTheme.typography.labelMedium)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(accounts, key = { it.id }, contentType = { "account_chip" }) { acc ->
                        val accSelected = selectedAccountId == acc.id
                        FilterChip(
                            selected = accSelected,
                            onClick = { selectedAccountId = acc.id },
                            colors = txGlassFilterChipColors(),
                            border = txGlassFilterChipBorder(accSelected),
                            label = { Text(acc.name) }
                        )
                    }
                }
                Text("匹配方式：", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        AliasMatchType.PACKAGE to "包名",
                        AliasMatchType.CARD_LAST4 to "尾号",
                        AliasMatchType.KEYWORD to "关键词"
                    ).forEach { (type, label) ->
                        val typeSelected = matchType == type
                        FilterChip(
                            selected = typeSelected,
                            onClick = {
                                matchType = type
                                if (type == AliasMatchType.PACKAGE) pattern = log.sourcePackage
                            },
                            colors = txGlassFilterChipColors(),
                            border = txGlassFilterChipBorder(typeSelected),
                            label = { Text(label) }
                        )
                    }
                }
                OutlinedTextField(
                    value = pattern,
                    onValueChange = { pattern = it },
                    label = { Text("匹配模式") },
                    singleLine = true,
                    colors = txGlassOutlinedTextFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

private fun buildTransactionCopySummary(
    tx: TransactionEntity,
    formattedAmount: String,
    categoryLabel: String?,
    accountName: String?,
    toAccountName: String?,
    ledgerName: String?
): String = buildString {
    append("${KairoFormats.transactionTypeLabel(tx.type)} $formattedAmount")
    if (!categoryLabel.isNullOrBlank()) append(" · $categoryLabel")
    if (toAccountName != null) {
        append("\n账户：${accountName ?: ""} → $toAccountName")
    } else if (!accountName.isNullOrBlank()) {
        append("\n账户：$accountName")
    }
    if (!ledgerName.isNullOrBlank()) append("\n账本：$ledgerName")
    if (tx.merchant.isNotBlank()) append("\n商户：${tx.merchant}")
    if (tx.note.isNotBlank()) append("\n备注：${tx.note}")
    append("\n时间：${KairoFormats.formatDateTime(tx.timestamp)}")
}

@Composable
internal fun BatchCategoryPickerDialog(
    categories: List<CategoryEntity>,
    selectedCount: Int,
    onPickCategory: (Long?) -> Unit,
    onDismiss: () -> Unit
) {
    var filterType by remember { mutableStateOf(TransactionType.EXPENSE) }
    val filteredCats = remember(categories, filterType) {
        val typed = categories.filter { it.type == filterType }
        val parents = typed.filter { it.parentId == null }.sortedWith(compareBy({ it.sortOrder }, { it.id }))
        val childMap = typed.filter { it.parentId != null }.groupBy { it.parentId!! }
        val parentIds = parents.map { it.id }.toSet()
        val treeList = parents.flatMap { p ->
            listOf(p) + childMap[p.id].orEmpty().sortedWith(compareBy({ it.sortOrder }, { it.id }))
        }
        val orphans = typed.filter { it.parentId != null && it.parentId !in parentIds }
        treeList + orphans
    }
    val isGlass = KairoTheme.semantic.isLiquidGlass
    YubraeDialog(
        onDismissRequest = onDismiss,
        title = "批量修改分类 ($selectedCount 笔)",
        icon = Icons.Rounded.Category,
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                shape = BatchCategoryRowShape
            ) { Text("取消") }
        }
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val isExpense = filterType == TransactionType.EXPENSE
                val isIncome = filterType == TransactionType.INCOME
                FilterChip(
                    selected = isExpense,
                    onClick = { filterType = TransactionType.EXPENSE },
                    colors = txGlassFilterChipColors(),
                    border = txGlassFilterChipBorder(isExpense),
                    label = { Text("支出") }
                )
                FilterChip(
                    selected = isIncome,
                    onClick = { filterType = TransactionType.INCOME },
                    colors = txGlassFilterChipColors(),
                    border = txGlassFilterChipBorder(isIncome),
                    label = { Text("收入") }
                )
            }
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 320.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(filteredCats, key = { it.id }, contentType = { "batch_cat_item" }) { cat ->
                    val isSub = cat.parentId != null
                    Surface(
                        shape = BatchCategoryRowShape,
                        color = if (isGlass) Color.Transparent else MaterialTheme.colorScheme.surfaceContainerLow,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(
                                if (isGlass) {
                                    Modifier.liquidGlassSurface(
                                        shape = BatchCategoryRowShape,
                                        borderWidth = 0.7.dp
                                    )
                                } else {
                                    Modifier
                                }
                            )
                            .clickable { onPickCategory(cat.id) }
                    ) {
                        Row(
                            modifier = Modifier.padding(
                                start = if (isSub) 24.dp else 12.dp,
                                end = 12.dp,
                                top = 9.dp,
                                bottom = 9.dp
                            ),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CategoryIconBadge(
                                iconKey = cat.icon,
                                colorHex = cat.colorHex,
                                size = 32.dp,
                                iconSize = 16.dp
                            )
                            Text(
                                text = cat.name,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (isSub) FontWeight.Normal else FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailReceiptCard(
    shape: RoundedCornerShape,
    elevated: Boolean,
    content: @Composable () -> Unit
) {
    val semantic = KairoTheme.semantic
    val activeGlass = if (semantic.isLiquidGlass) semantic.glass else null
    val cardBg = when {
        activeGlass != null && activeGlass.isOledPureBlack -> Color(0xFF141B28).copy(alpha = if (elevated) 0.94f else 0.88f)
        activeGlass != null && activeGlass.isDark -> Color(0xFF1B263A).copy(alpha = if (elevated) 0.92f else 0.86f)
        activeGlass != null -> Color(0xFFFFFFFF).copy(alpha = if (elevated) 0.96f else 0.91f)
        else -> MaterialTheme.colorScheme.surfaceContainerLowest
    }
    val cardBorder = when {
        activeGlass != null && activeGlass.isDark -> BorderStroke(0.85.dp, Color.White.copy(alpha = if (elevated) 0.14f else 0.10f))
        activeGlass != null -> BorderStroke(0.85.dp, Color.White.copy(alpha = 0.95f))
        else -> BorderStroke(0.65.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
    }
    Surface(
        shape = shape,
        color = cardBg,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = cardBorder,
        shadowElevation = if (elevated && !semantic.isDark) 3.dp else 0.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
    ) {
        content()
    }
}

@Composable
private fun DetailSemanticMicroPill(
    text: String,
    tint: Color
) {
    val isDark = KairoTheme.semantic.isDark
    Surface(
        shape = CircleShape,
        color = tint.copy(alpha = if (isDark) 0.18f else 0.12f)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
            fontWeight = FontWeight.SemiBold,
            color = tint,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.5.dp)
        )
    }
}

@Composable
private fun ReceiptDashedDivider(
    color: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.height(1.dp)) {
        drawLine(
            color = color,
            start = Offset(0f, size.height / 2f),
            end = Offset(size.width, size.height / 2f),
            strokeWidth = size.height,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f)
        )
    }
}

@Composable
private fun DetailIconRow(
    icon: ImageVector,
    label: String,
    verticalAlignment: Alignment.Vertical = Alignment.CenterVertically,
    content: @Composable () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 11.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = verticalAlignment
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Box(
            modifier = Modifier.weight(1f),
            contentAlignment = Alignment.CenterEnd
        ) {
            content()
        }
    }
}

@Composable
private fun DetailAmountBreakdownRow(
    label: String,
    value: String,
    valueColor: Color = MaterialTheme.colorScheme.onSurface,
    bold: Boolean = false
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall.tabular(),
            fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Medium,
            color = valueColor,
            maxLines = 1,
            softWrap = false
        )
    }
}
