package com.yubrae.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.yubrae.app.ui.theme.KairoTheme
import java.util.Locale

object CartoonCategoryIcons {
    private val glyphs = LedgerGlyphs().apply {
        everyday()
        life()
        income()
        tags()
        market()
        household()
        more()
    }

    // 已有账本、导入数据和早期版本可能仍在使用这些键。
    private val legacyKeys = mapOf(
        "tag_eleme" to "tag_ele", // 旧版 iOS 账本中的饿了么
        "family_restroom" to "tag_family", "local_fire_department" to "propane_tank",
        "smartphone" to "smartphone_dev", "map" to "explore", "public" to "tag_crossborder",
        "person" to "tag_self", "verified" to "tag_essential", "show_chart" to "trending_up",
        "multiline_chart" to "trending_up", "local_atm" to "payments", "euro" to "attach_money",
        "currency_pound" to "attach_money", "currency_yen" to "attach_money",
        "currency_bitcoin" to "attach_money", "wallet" to "account_balance_wallet",
        "credit_score" to "credit_card", "add_card" to "credit_card"
    )

    internal fun resolveVisualVariantId(iconKey: String): String {
        val key = iconKey.trim().lowercase(Locale.ROOT)
        return legacyKeys[key] ?: key.takeIf { it in glyphs } ?: "sticker"
    }

    fun hasBespokeIcon(iconKey: String): Boolean = resolveVisualVariantId(iconKey) != "sticker"

    internal fun vector(iconKey: String, dark: Boolean = false): ImageVector? =
        glyphs.vector(resolveVisualVariantId(iconKey), dark)

    /** 后台线程安全预热矢量路径解析，消除悬浮窗首次展开分类/标签面板的主线程掉帧。 */
    internal fun preload(iconKeys: Iterable<String>, dark: Boolean) {
        val seen = HashSet<String>()
        for (raw in iconKeys) {
            val resolved = resolveVisualVariantId(raw)
            if (resolved != "sticker" && seen.add(resolved)) {
                glyphs.vector(resolved, dark)
            }
        }
    }
}

@Composable
fun CartoonCategoryIcon(
    iconKey: String,
    size: Dp = 28.dp,
    fallbackColorHex: Long = 0xFF2AA876L,
    modifier: Modifier = Modifier
) {
    val vector = CartoonCategoryIcons.vector(iconKey, KairoTheme.semantic.isDark)
    if (vector != null) {
        Icon(
            imageVector = vector,
            contentDescription = null,
            tint = Color.Unspecified,
            modifier = modifier.size(size)
        )
    } else {
        CartoonStickerIcon(
            vector = KairoIcons.categoryIcon(iconKey),
            accentColor = Color(fallbackColorHex),
            size = size,
            modifier = modifier
        )
    }
}

/**
 * 账户卡通图标：优先识别微信/支付宝/银行/卡片/公交卡语义品牌色，呈现图 2 清爽鲜明的卡通质感。
 */
@Composable
fun CartoonAccountIcon(
    iconKey: String,
    accountName: String = "",
    colorHex: Long = 0xFF2AA876L,
    size: Dp = 30.dp,
    modifier: Modifier = Modifier
) {
    val brandStyle = remember(accountName, iconKey, colorHex) {
        resolveAccountBrandVisual(accountName = accountName, iconKey = iconKey, fallbackColorHex = colorHex)
    }
    if (brandStyle.bespokeKey != null) {
        val scratchPath = remember { Path() }
        Canvas(modifier = modifier.size(size)) {
            drawAccountBrandCanvas(this, brandStyle.bespokeKey, scratchPath)
        }
    } else {
        val accent = Color(brandStyle.accentHex)
        Surface(
            shape = CircleShape,
            color = accent.copy(alpha = 0.14f),
            border = BorderStroke(0.8.dp, accent.copy(alpha = 0.25f)),
            modifier = modifier.size(size)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = KairoIcons.accountIcon(iconKey),
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(size * 0.56f)
                )
            }
        }
    }
}

@Composable
private fun CartoonStickerIcon(
    vector: ImageVector,
    accentColor: Color,
    size: Dp,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier.size(size),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(size * 0.32f),
            color = accentColor.copy(alpha = 0.16f),
            border = BorderStroke(0.8.dp, accentColor.copy(alpha = 0.34f)),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(contentAlignment = Alignment.Center) {
                // 左上角卡通高光气泡
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .offset(x = size * 0.14f, y = size * 0.12f)
                        .size(size * 0.14f)
                        .background(Color.White.copy(alpha = 0.72f), CircleShape)
                )
                Icon(
                    imageVector = vector,
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.size(size * 0.58f)
                )
                // 右下角撞色小徽点
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .offset(x = (-size * 0.1f), y = (-size * 0.1f))
                        .size(size * 0.17f)
                        .background(Color(0xFFFBBF24), CircleShape)
                )
            }
        }
    }
}

private data class AccountBrandVisual(
    val bespokeKey: String? = null,
    val accentHex: Long
)

private fun resolveAccountBrandVisual(
    accountName: String,
    iconKey: String,
    fallbackColorHex: Long
): AccountBrandVisual {
    val lowerName = accountName.trim().lowercase(Locale.ROOT)
    val lowerKey = iconKey.trim().lowercase(Locale.ROOT)
    return when {
        // 明确图标键优先区分，避免账户图标选择器内同组图标大面积撞车
        lowerKey == "receipt_long" -> AccountBrandVisual("credit_bill", 0xFF0EA5E9L)
        lowerKey == "attach_money" -> AccountBrandVisual(null, 0xFF16A34AL)
        lowerKey == "euro" -> AccountBrandVisual(null, 0xFF2563EBL)
        lowerKey == "currency_pound" -> AccountBrandVisual(null, 0xFF7C3AEDL)
        lowerKey == "currency_yen" -> AccountBrandVisual(null, 0xFFE11D48L)
        lowerKey == "currency_exchange" -> AccountBrandVisual("fx_coins", 0xFF0284C7L)
        lowerKey == "payments" -> AccountBrandVisual("cash_notes", 0xFF16A34AL)
        lowerKey == "local_atm" -> AccountBrandVisual(null, 0xFFF59E0BL)
        lowerKey == "atm" -> AccountBrandVisual(null, 0xFF0284C7L)
        lowerKey == "assured_workload" -> AccountBrandVisual(null, 0xFF0D9488L)
        lowerKey == "credit_score" -> AccountBrandVisual(null, 0xFF059669L)
        lowerKey == "add_card" -> AccountBrandVisual(null, 0xFF6366F1L)
        lowerKey == "calendar_month" -> AccountBrandVisual(null, 0xFFEA580CL)
        lowerKey == "subway" -> AccountBrandVisual(null, 0xFF0284C7L)
        lowerKey == "trending_up" -> AccountBrandVisual("trend_up", 0xFF16A34AL)
        lowerKey == "candlestick_chart" -> AccountBrandVisual(null, 0xFFDC2626L)
        lowerKey == "show_chart" -> AccountBrandVisual(null, 0xFF2563EBL)
        lowerKey == "pie_chart" -> AccountBrandVisual(null, 0xFF7C3AEDL)
        lowerKey == "bar_chart" -> AccountBrandVisual(null, 0xFF0D9488L)
        lowerKey == "currency_bitcoin" -> AccountBrandVisual(null, 0xFFF59E0BL)

        // 常见品牌账户语义识别
        lowerName.contains("微信") || lowerKey == "chat" -> AccountBrandVisual("wechat", 0xFF07C160L)
        lowerName.contains("花呗") && !lowerName.contains("白条") -> AccountBrandVisual("credit_bill", 0xFF06B6D4L)
        lowerName.contains("支付宝") || lowerName.contains("余利宝") ||
            lowerName.contains("余额宝") || lowerKey == "qr_code_2" -> AccountBrandVisual("alipay", 0xFF1677FFL)
        lowerName.contains("qq") -> AccountBrandVisual("qq", 0xFF1E293BL)
        lowerName.contains("京东") || lowerName.contains("白条") -> AccountBrandVisual("jd", 0xFFE11D48L)
        lowerName.contains("建行") || lowerName.contains("建设银行") -> AccountBrandVisual("bank_blue", 0xFF1D4ED8L)
        lowerName.contains("工商") || lowerName.contains("工行") -> AccountBrandVisual("bank_red", 0xFFC81E1EL)
        lowerName.contains("中行") || lowerName.contains("中国银行") -> AccountBrandVisual("bank_crimson", 0xFFB91C1CL)
        lowerName.contains("招商") || lowerName.contains("招行") -> AccountBrandVisual("bank_red", 0xFFE11D48L)
        lowerName.contains("邮政") || lowerName.contains("邮储") -> AccountBrandVisual("bank_green", 0xFF15803DL)
        lowerName.contains("农业") || lowerName.contains("农行") -> AccountBrandVisual("bank_green", 0xFF0D9488L)
        lowerName.contains("农商") || lowerName.contains("渝农") -> AccountBrandVisual("bank_rose", 0xFFDC2626L)
        lowerName.contains("光大") -> AccountBrandVisual("bank_purple", 0xFF7C3AEDL)
        lowerName.contains("公交") || lowerName.contains("畅通") || lowerName.contains("地铁") ||
            lowerName.contains("一卡通") || lowerKey == "directions_bus" ->
            AccountBrandVisual("transit_card", 0xFF10B981L)
        lowerKey == "credit_card" ||
            lowerName.contains("visa") || lowerName.contains("master") || lowerName.contains("plasma") ||
            lowerName.contains("信用卡") -> AccountBrandVisual("gold_card", 0xFFF59E0BL)
        lowerKey == "savings" ||
            lowerName.contains("基金") || lowerName.contains("股票") || lowerName.contains("理财") ->
            AccountBrandVisual("invest_pouch", 0xFFF59E0BL)
        lowerKey == "account_balance" ->
            AccountBrandVisual("bank_building", fallbackColorHex)
        lowerKey in setOf("account_balance_wallet", "wallet") ->
            AccountBrandVisual("wallet", fallbackColorHex)
        else -> AccountBrandVisual(null, fallbackColorHex)
    }
}

private fun drawAccountBrandCanvas(scope: DrawScope, bespokeKey: String, p: Path) {
    val unit = scope.size.minDimension / 24f
    if (unit <= 0f) return
    scope.scale(scaleX = unit, scaleY = unit, pivot = Offset.Zero) {
        when (bespokeKey) {
            "wechat" -> {
                drawCircle(color = Color(0xFF07C160), radius = 10.5f, center = Offset(12f, 12f))
                drawOval(color = Color.White, topLeft = Offset(5.5f, 7.2f), size = Size(10f, 7.6f))
                drawCircle(color = Color(0xFF07C160), radius = 0.75f, center = Offset(8.8f, 10.6f))
                drawCircle(color = Color(0xFF07C160), radius = 0.75f, center = Offset(12.2f, 10.6f))
                drawOval(color = Color(0xFFDCFCE7), topLeft = Offset(10.5f, 10.2f), size = Size(8.2f, 6.4f))
                drawCircle(color = Color(0xFF07C160), radius = 0.65f, center = Offset(13.2f, 13f))
                drawCircle(color = Color(0xFF07C160), radius = 0.65f, center = Offset(15.8f, 13f))
            }
            "alipay" -> {
                drawRoundRect(
                    color = Color(0xFF1677FF),
                    topLeft = Offset(2f, 2f),
                    size = Size(20f, 20f),
                    cornerRadius = CornerRadius(5.5f, 5.5f)
                )
                drawLine(Color.White, Offset(7.2f, 8.2f), Offset(16.8f, 8.2f), strokeWidth = 1.6f, cap = StrokeCap.Round)
                drawLine(Color.White, Offset(12f, 5.5f), Offset(12f, 12f), strokeWidth = 1.6f, cap = StrokeCap.Round)
                drawLine(Color.White, Offset(8.5f, 11.5f), Offset(15.5f, 11.5f), strokeWidth = 1.4f, cap = StrokeCap.Round)
                drawArc(
                    color = Color.White,
                    startAngle = 10f,
                    sweepAngle = 210f,
                    useCenter = false,
                    topLeft = Offset(6.8f, 12.2f),
                    size = Size(9.5f, 6f),
                    style = Stroke(width = 1.6f, cap = StrokeCap.Round)
                )
                drawLine(Color.White, Offset(13.2f, 13.8f), Offset(18.2f, 17.8f), strokeWidth = 1.6f, cap = StrokeCap.Round)
            }
            "qq" -> {
                drawCircle(color = Color(0xFF0F172A), radius = 10f, center = Offset(12f, 12.2f))
                drawOval(color = Color.White, topLeft = Offset(7.2f, 10.8f), size = Size(9.6f, 8.6f))
                drawOval(color = Color(0xFFF43F5E), topLeft = Offset(7.2f, 9.6f), size = Size(9.6f, 2.3f))
                drawCircle(color = Color.White, radius = 1.4f, center = Offset(9.8f, 7.6f))
                drawCircle(color = Color.White, radius = 1.4f, center = Offset(14.2f, 7.6f))
                drawCircle(color = Color(0xFF0F172A), radius = 0.6f, center = Offset(10f, 7.6f))
                drawCircle(color = Color(0xFF0F172A), radius = 0.6f, center = Offset(14f, 7.6f))
                drawOval(color = Color(0xFFF59E0B), topLeft = Offset(9.5f, 8.4f), size = Size(5f, 2f))
            }
            "jd" -> {
                drawCircle(color = Color(0xFFE11D48), radius = 10f, center = Offset(12f, 12f))
                drawCircle(color = Color.White, radius = 5.4f, center = Offset(12f, 13f))
                drawCircle(color = Color.White, radius = 2.6f, center = Offset(7.4f, 8.6f))
                drawCircle(color = Color.White, radius = 2.6f, center = Offset(16.6f, 8.6f))
                drawCircle(color = Color(0xFFE11D48), radius = 0.8f, center = Offset(10.2f, 12f))
                drawCircle(color = Color(0xFFE11D48), radius = 0.8f, center = Offset(13.8f, 12f))
                drawCircle(color = Color(0xFFE11D48), radius = 1.1f, center = Offset(12f, 14f))
            }
            "bank_blue" -> {
                drawCircle(color = Color(0xFF1D4ED8), radius = 10f, center = Offset(12f, 12f))
                drawCircle(color = Color.White, radius = 5.4f, center = Offset(12f, 12f), style = Stroke(width = 2.1f))
                drawRect(color = Color(0xFF1D4ED8), topLeft = Offset(11.2f, 5.5f), size = Size(1.6f, 13f))
                drawRect(color = Color.White, topLeft = Offset(10f, 10f), size = Size(4f, 4f))
            }
            "bank_red", "bank_crimson" -> {
                val red = if (bespokeKey == "bank_red") Color(0xFFD92638) else Color(0xFFB91C1C)
                drawCircle(color = red, radius = 10f, center = Offset(12f, 12f))
                drawCircle(color = Color.White, radius = 5.4f, center = Offset(12f, 12f), style = Stroke(width = 1.8f))
                drawLine(Color.White, Offset(12f, 6.4f), Offset(12f, 17.6f), strokeWidth = 1.6f)
                drawRoundRect(
                    color = red,
                    topLeft = Offset(9.7f, 9.7f),
                    size = Size(4.6f, 4.6f),
                    cornerRadius = CornerRadius(0.6f, 0.6f)
                )
                drawRoundRect(
                    color = Color.White,
                    topLeft = Offset(9.7f, 9.7f),
                    size = Size(4.6f, 4.6f),
                    cornerRadius = CornerRadius(0.6f, 0.6f),
                    style = Stroke(width = 1.3f)
                )
            }
            "bank_rose" -> {
                drawCircle(color = Color(0xFFDC2626), radius = 10f, center = Offset(12f, 12f))
                drawArc(
                    color = Color.White,
                    startAngle = 35f,
                    sweepAngle = 290f,
                    useCenter = false,
                    topLeft = Offset(6.5f, 6.5f),
                    size = Size(11f, 11f),
                    style = Stroke(width = 2.2f, cap = StrokeCap.Round)
                )
                drawCircle(color = Color(0xFFFDE047), radius = 2.1f, center = Offset(12f, 12f))
            }
            "bank_green" -> {
                drawCircle(color = Color(0xFF15803D), radius = 10f, center = Offset(12f, 12f))
                drawLine(Color.White, Offset(7f, 8.5f), Offset(17f, 8.5f), strokeWidth = 1.8f, cap = StrokeCap.Round)
                drawLine(Color.White, Offset(8.5f, 12f), Offset(15.5f, 12f), strokeWidth = 1.8f, cap = StrokeCap.Round)
                drawLine(Color.White, Offset(7f, 15.5f), Offset(17f, 15.5f), strokeWidth = 1.8f, cap = StrokeCap.Round)
            }
            "bank_purple" -> {
                drawCircle(color = Color(0xFF7C3AED), radius = 10f, center = Offset(12f, 12f))
                drawOval(
                    color = Color(0xFFFDE047),
                    topLeft = Offset(6.5f, 8f),
                    size = Size(11f, 8f),
                    style = Stroke(width = 2f)
                )
                drawCircle(color = Color.White, radius = 2.1f, center = Offset(12f, 12f))
            }
            "transit_card" -> {
                drawRoundRect(
                    color = Color(0xFF10B981),
                    topLeft = Offset(2.5f, 4.5f),
                    size = Size(19f, 15f),
                    cornerRadius = CornerRadius(3.5f, 3.5f)
                )
                drawRoundRect(
                    color = Color(0xFFECFDF5),
                    topLeft = Offset(6.5f, 7f),
                    size = Size(11f, 5.2f),
                    cornerRadius = CornerRadius(1.5f, 1.5f)
                )
                drawCircle(color = Color(0xFFFDE047), radius = 1.2f, center = Offset(7.8f, 15.6f))
                drawCircle(color = Color(0xFFFDE047), radius = 1.2f, center = Offset(16.2f, 15.6f))
            }
            "gold_card" -> drawGoldCard()
            "invest_pouch" -> drawMoneyPouch(p)
            "trend_up" -> drawTrendUp(p)
            "fx_coins" -> drawExchangeCoins()
            "cash_notes" -> drawCashNotes()
            "credit_bill" -> drawReceiptNote(p)
            "bank_building" -> drawBankBuilding(p)
            else -> drawLeatherWallet()
        }
    }
}

private fun DrawScope.drawExchangeCoins() {
    drawCircle(color = Color(0xFFFBBF24), radius = 5.4f, center = Offset(14.8f, 14.2f))
    drawCircle(color = Color(0xFFFDE047), radius = 3.8f, center = Offset(14.8f, 14.2f), style = Stroke(width = 1.2f))
    drawCircle(color = Color(0xFF38BDF8), radius = 5.4f, center = Offset(9.2f, 9.8f))
    drawCircle(color = Color.White, radius = 3.6f, center = Offset(9.2f, 9.8f), style = Stroke(width = 1.2f))
}

private fun DrawScope.drawTrendUp(p: Path) {
    drawRoundRect(Color(0xFFDCFCE7), topLeft = Offset(3.5f, 4f), size = Size(17f, 16f), cornerRadius = CornerRadius(3.5f, 3.5f))
    p.reset()
    p.moveTo(6.2f, 15.8f)
    p.lineTo(10.5f, 11.4f)
    p.lineTo(13.6f, 13.8f)
    p.lineTo(17.8f, 8.2f)
    drawPath(p, color = Color(0xFF16A34A), style = Stroke(width = 2.1f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    drawCircle(color = Color(0xFFF59E0B), radius = 1.6f, center = Offset(17.8f, 8.2f))
}

private fun DrawScope.drawCashNotes() {
    drawRoundRect(Color(0xFF22C55E), topLeft = Offset(3.8f, 6.2f), size = Size(16.4f, 11.4f), cornerRadius = CornerRadius(2.4f, 2.4f))
    drawRoundRect(Color(0xFF16A34A), topLeft = Offset(5.6f, 8f), size = Size(12.8f, 7.8f), cornerRadius = CornerRadius(1.6f, 1.6f), style = Stroke(width = 1.3f))
    drawCircle(color = Color(0xFFFDE047), radius = 2.5f, center = Offset(12f, 11.9f))
}

private fun DrawScope.drawMoneyPouch(p: Path) {
    drawRoundRect(Color(0xFFEA580C), topLeft = Offset(8.5f, 4f), size = Size(7f, 3.4f), cornerRadius = CornerRadius(1.4f, 1.4f))
    drawCircle(color = Color(0xFFFBBF24), radius = 7.4f, center = Offset(12f, 13.8f))
    drawRoundRect(Color(0xFFEF4444), topLeft = Offset(8.2f, 6.8f), size = Size(7.6f, 1.8f), cornerRadius = CornerRadius(0.9f, 0.9f))
    p.reset()
    p.moveTo(9.8f, 11.4f)
    p.lineTo(12f, 14f)
    p.lineTo(14.2f, 11.4f)
    p.moveTo(12f, 14f)
    p.lineTo(12f, 17f)
    p.moveTo(9.8f, 14.8f)
    p.lineTo(14.2f, 14.8f)
    drawPath(p, color = Color(0xFF92400E), style = Stroke(width = 1.5f, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

private fun DrawScope.drawReceiptNote(p: Path) {
    drawRoundRect(Color(0xFF38BDF8), topLeft = Offset(5.8f, 3.8f), size = Size(12.4f, 16.4f), cornerRadius = CornerRadius(2.2f, 2.2f))
    drawRoundRect(Color.White, topLeft = Offset(7.2f, 5.4f), size = Size(9.6f, 13.2f), cornerRadius = CornerRadius(1.2f, 1.2f))
    drawLine(Color(0xFF0284C7), Offset(9f, 8.6f), Offset(15f, 8.6f), strokeWidth = 1.4f, cap = StrokeCap.Round)
    drawLine(Color(0xFF0284C7), Offset(9f, 11.8f), Offset(15f, 11.8f), strokeWidth = 1.4f, cap = StrokeCap.Round)
    drawLine(Color(0xFFF97316), Offset(9f, 15f), Offset(13f, 15f), strokeWidth = 1.6f, cap = StrokeCap.Round)
    p.reset()
}

private fun DrawScope.drawBankBuilding(p: Path) {
    p.reset()
    p.moveTo(3.5f, 9.5f)
    p.lineTo(12f, 3.8f)
    p.lineTo(20.5f, 9.5f)
    p.close()
    drawPath(p, color = Color(0xFF2563EB))
    drawLine(Color(0xFF60A5FA), Offset(6.5f, 11f), Offset(6.5f, 17f), strokeWidth = 2.2f, cap = StrokeCap.Round)
    drawLine(Color(0xFF60A5FA), Offset(12f, 11f), Offset(12f, 17f), strokeWidth = 2.2f, cap = StrokeCap.Round)
    drawLine(Color(0xFF60A5FA), Offset(17.5f, 11f), Offset(17.5f, 17f), strokeWidth = 2.2f, cap = StrokeCap.Round)
    drawRoundRect(Color(0xFF1D4ED8), topLeft = Offset(3.5f, 17.4f), size = Size(17f, 2.8f), cornerRadius = CornerRadius(1f, 1f))
}

private fun DrawScope.drawLeatherWallet() {
    drawRoundRect(Color(0xFF2AA876), topLeft = Offset(3.6f, 5.8f), size = Size(16.8f, 13.2f), cornerRadius = CornerRadius(3.2f, 3.2f))
    drawRoundRect(Color(0xFF15803D), topLeft = Offset(13.2f, 10.2f), size = Size(7.8f, 4.6f), cornerRadius = CornerRadius(2.2f, 2.2f))
    drawCircle(color = Color(0xFFFDE047), radius = 1.3f, center = Offset(16f, 12.5f))
}

private fun DrawScope.drawGoldCard() {
    drawRoundRect(Color(0xFFF59E0B), topLeft = Offset(3f, 5.2f), size = Size(18f, 13.4f), cornerRadius = CornerRadius(2.8f, 2.8f))
    drawRect(Color(0xFF92400E), topLeft = Offset(3f, 8.2f), size = Size(18f, 2.6f))
    drawRoundRect(Color(0xFFFEF08A), topLeft = Offset(5.2f, 12.8f), size = Size(4.2f, 3f), cornerRadius = CornerRadius(0.8f, 0.8f))
}
