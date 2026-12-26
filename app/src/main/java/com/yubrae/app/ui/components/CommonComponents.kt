package com.yubrae.app.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Assignment
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.automirrored.rounded.MultilineChart
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.automirrored.rounded.ShowChart
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.rounded.AccountBalance
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.AccountBox
import androidx.compose.material.icons.rounded.AddCard
import androidx.compose.material.icons.rounded.AssuredWorkload
import androidx.compose.material.icons.rounded.Atm
import androidx.compose.material.icons.rounded.AttachMoney
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.BeachAccess
import androidx.compose.material.icons.rounded.Book
import androidx.compose.material.icons.rounded.BusinessCenter
import androidx.compose.material.icons.rounded.Calculate
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.CandlestickChart
import androidx.compose.material.icons.rounded.CardGiftcard
import androidx.compose.material.icons.rounded.CardMembership
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.Celebration
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChildCare
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ConfirmationNumber
import androidx.compose.material.icons.rounded.Contactless
import androidx.compose.material.icons.rounded.CorporateFare
import androidx.compose.material.icons.rounded.Cottage
import androidx.compose.material.icons.rounded.CreditCard
import androidx.compose.material.icons.rounded.CreditScore
import androidx.compose.material.icons.rounded.CurrencyBitcoin
import androidx.compose.material.icons.rounded.CurrencyExchange
import androidx.compose.material.icons.rounded.CurrencyPound
import androidx.compose.material.icons.rounded.CurrencyYen
import androidx.compose.material.icons.rounded.Diamond
import androidx.compose.material.icons.rounded.DirectionsBus
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Euro
import androidx.compose.material.icons.rounded.EventRepeat
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.FamilyRestroom
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FitnessCenter
import androidx.compose.material.icons.rounded.Flight
import androidx.compose.material.icons.rounded.Handshake
import androidx.compose.material.icons.rounded.Handyman
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Hotel
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.LaptopMac
import androidx.compose.material.icons.rounded.LocalAtm
import androidx.compose.material.icons.rounded.LocalGroceryStore
import androidx.compose.material.icons.rounded.Loyalty
import androidx.compose.material.icons.rounded.Luggage
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.MonetizationOn
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Nfc
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.Percent
import androidx.compose.material.icons.rounded.Pets
import androidx.compose.material.icons.rounded.PieChart
import androidx.compose.material.icons.rounded.PointOfSale
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.RequestQuote
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.Savings
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Sell
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.ShoppingBag
import androidx.compose.material.icons.rounded.SmartToy
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material.icons.rounded.Subway
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.TapAndPlay
import androidx.compose.material.icons.rounded.Train
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material.icons.rounded.Work
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.contentColorFor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.yubrae.app.core.model.CurrencyCatalog
import com.yubrae.app.core.model.CurrencyInfo
import com.yubrae.app.core.model.MoneyAmount
import com.yubrae.app.data.db.CaptureChannel
import com.yubrae.app.data.db.ParseStatus
import com.yubrae.app.data.db.TransactionType
import com.yubrae.app.domain.PresetCatalog
import com.yubrae.app.ui.theme.KairoTheme
import com.yubrae.app.ui.theme.liquidGlassPill
import com.yubrae.app.ui.theme.liquidGlassSurface
import com.yubrae.app.ui.theme.liquidGlassWithin
import com.yubrae.app.ui.theme.tabular
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

data class IconChoice(
    val key: String,
    val label: String,
    val group: String,
    private val source: ImageVector? = null
) {
    val vector: ImageVector
        get() = source ?: CartoonCategoryIcons.vector(key) ?: Icons.Rounded.Category
}

data class IconGroupSpec(
    val group: String,
    val items: List<IconChoice>
)

private fun iconGroup(
    group: String,
    vararg entries: Triple<String, String, ImageVector>
): IconGroupSpec = IconGroupSpec(
    group = group,
    items = entries.map { (key, label, vector) ->
        IconChoice(key = key, label = label, source = vector, group = group)
    }
)

object KairoIcons {
    val accountIconGroups: List<IconGroupSpec> = listOf(
        iconGroup(
            "钱包",
            Triple("account_balance_wallet", "钱包", Icons.Rounded.AccountBalanceWallet),
            Triple("payments", "现金", Icons.Rounded.Payments),
            Triple("local_atm", "零钱", Icons.Rounded.LocalAtm),
            Triple("monetization_on", "硬币", Icons.Rounded.MonetizationOn),
            Triple("attach_money", "美元", Icons.Rounded.AttachMoney),
            Triple("euro", "欧元", Icons.Rounded.Euro),
            Triple("currency_pound", "英镑", Icons.Rounded.CurrencyPound),
            Triple("currency_yen", "日元", Icons.Rounded.CurrencyYen)
        ),
        iconGroup(
            "银行卡",
            Triple("account_balance", "银行", Icons.Rounded.AccountBalance),
            Triple("atm", "ATM卡", Icons.Rounded.Atm),
            Triple("assured_workload", "工资卡", Icons.Rounded.AssuredWorkload),
            Triple("badge", "联名卡", Icons.Rounded.Badge),
            Triple("account_box", "个人户", Icons.Rounded.AccountBox),
            Triple("verified_user", "安全卡", Icons.Rounded.VerifiedUser),
            Triple("currency_exchange", "外币卡", Icons.Rounded.CurrencyExchange),
            Triple("language", "跨境户", Icons.Rounded.Language)
        ),
        iconGroup(
            "信用卡",
            Triple("credit_card", "信用卡", Icons.Rounded.CreditCard),
            Triple("credit_score", "信用分", Icons.Rounded.CreditScore),
            Triple("add_card", "副卡", Icons.Rounded.AddCard),
            Triple("calendar_month", "账单卡", Icons.Rounded.CalendarMonth),
            Triple("event_repeat", "分期付", Icons.Rounded.EventRepeat),
            Triple("percent", "免息期", Icons.Rounded.Percent),
            Triple("diamond", "白金卡", Icons.Rounded.Diamond),
            Triple("receipt_long", "花呗白条", Icons.AutoMirrored.Rounded.ReceiptLong)
        ),
        iconGroup(
            "移动支付",
            Triple("chat", "微信", Icons.AutoMirrored.Rounded.Chat),
            Triple("qr_code_2", "支付宝", Icons.Rounded.QrCode2),
            Triple("qr_code_scanner", "扫码付", Icons.Rounded.QrCodeScanner),
            Triple("contactless", "闪付", Icons.Rounded.Contactless),
            Triple("nfc", "NFC", Icons.Rounded.Nfc),
            Triple("tap_and_play", "碰一碰", Icons.Rounded.TapAndPlay),
            Triple("smartphone", "云钱包", Icons.Rounded.Smartphone),
            Triple("point_of_sale", "收款码", Icons.Rounded.PointOfSale)
        ),
        iconGroup(
            "理财",
            Triple("savings", "储蓄", Icons.Rounded.Savings),
            Triple("trending_up", "理财", Icons.AutoMirrored.Rounded.TrendingUp),
            Triple("candlestick_chart", "股票", Icons.Rounded.CandlestickChart),
            Triple("show_chart", "基金", Icons.AutoMirrored.Rounded.ShowChart),
            Triple("pie_chart", "资产包", Icons.Rounded.PieChart),
            Triple("bar_chart", "定投", Icons.Rounded.BarChart),
            Triple("multiline_chart", "债券", Icons.AutoMirrored.Rounded.MultilineChart),
            Triple("currency_bitcoin", "数字币", Icons.Rounded.CurrencyBitcoin)
        ),
        iconGroup(
            "卡券借贷",
            Triple("directions_bus", "公交卡", Icons.Rounded.DirectionsBus),
            Triple("subway", "地铁卡", Icons.Rounded.Subway),
            Triple("card_membership", "会员卡", Icons.Rounded.CardMembership),
            Triple("card_giftcard", "礼品卡", Icons.Rounded.CardGiftcard),
            Triple("confirmation_number", "储值券", Icons.Rounded.ConfirmationNumber),
            Triple("loyalty", "积分卡", Icons.Rounded.Loyalty),
            Triple("handshake", "借出款", Icons.Rounded.Handshake),
            Triple("request_quote", "借入款", Icons.Rounded.RequestQuote)
        )
    )

    val ledgerIconGroups: List<IconGroupSpec> = listOf(
        iconGroup(
            "日常与家庭",
            Triple("menu_book", "账本", Icons.AutoMirrored.Rounded.MenuBook),
            Triple("account_balance_wallet", "日常", Icons.Rounded.AccountBalanceWallet),
            Triple("home", "家庭", Icons.Rounded.Home),
            Triple("cottage", "小家", Icons.Rounded.Cottage),
            Triple("shopping_bag", "购物", Icons.Rounded.ShoppingBag),
            Triple("local_grocery_store", "菜篮", Icons.Rounded.LocalGroceryStore),
            Triple("restaurant", "三餐", Icons.Rounded.Restaurant),
            Triple("family_restroom", "亲情", Icons.Rounded.FamilyRestroom)
        ),
        iconGroup(
            "旅行与出行",
            Triple("flight", "旅行", Icons.Rounded.Flight),
            Triple("luggage", "出游", Icons.Rounded.Luggage),
            Triple("beach_access", "度假", Icons.Rounded.BeachAccess),
            Triple("explore", "探索", Icons.Rounded.Explore),
            Triple("map", "自驾", Icons.Rounded.Map),
            Triple("directions_car", "养车", Icons.Rounded.DirectionsCar),
            Triple("train", "高铁", Icons.Rounded.Train),
            Triple("hotel", "住宿", Icons.Rounded.Hotel)
        ),
        iconGroup(
            "工作与报销",
            Triple("work", "工作", Icons.Rounded.Work),
            Triple("business_center", "差旅", Icons.Rounded.BusinessCenter),
            Triple("receipt_long", "报销", Icons.AutoMirrored.Rounded.ReceiptLong),
            Triple("payments", "薪资", Icons.Rounded.Payments),
            Triple("laptop_mac", "项目", Icons.Rounded.LaptopMac),
            Triple("corporate_fare", "公司", Icons.Rounded.CorporateFare),
            Triple("calculate", "税费", Icons.Rounded.Calculate),
            Triple("assignment", "公账", Icons.AutoMirrored.Rounded.Assignment)
        ),
        iconGroup(
            "学习兴趣与宠物",
            Triple("school", "学习", Icons.Rounded.School),
            Triple("book", "读书", Icons.Rounded.Book),
            Triple("pets", "宠物", Icons.Rounded.Pets),
            Triple("sports_esports", "游戏", Icons.Rounded.SportsEsports),
            Triple("music_note", "音乐", Icons.Rounded.MusicNote),
            Triple("camera_alt", "摄影", Icons.Rounded.CameraAlt),
            Triple("fitness_center", "健身", Icons.Rounded.FitnessCenter),
            Triple("palette", "手账", Icons.Rounded.Palette)
        ),
        iconGroup(
            "专项储蓄与大事",
            Triple("savings", "储蓄", Icons.Rounded.Savings),
            Triple("favorite", "专项", Icons.Rounded.Favorite),
            Triple("handyman", "装修", Icons.Rounded.Handyman),
            Triple("celebration", "婚礼", Icons.Rounded.Celebration),
            Triple("child_care", "育儿", Icons.Rounded.ChildCare),
            Triple("storefront", "副业", Icons.Rounded.Storefront),
            Triple("auto_awesome", "心愿", Icons.Rounded.AutoAwesome),
            Triple("trending_up", "投资", Icons.AutoMirrored.Rounded.TrendingUp)
        )
    )

    val categoryIconGroups: List<IconGroupSpec> = PresetCatalog.categories.map { parent ->
        val choices = buildList {
            add(IconChoice(parent.icon, parent.name, parent.name))
            parent.children.forEach { child -> add(IconChoice(child.icon, child.name, parent.name)) }
            extraCategoryIcons[parent.icon]?.forEach { (key, label) -> add(IconChoice(key, label, parent.name)) }
        }
        IconGroupSpec(parent.name, choices)
    }

    val tagIconGroups: List<IconGroupSpec> = PresetCatalog.tagGroups.map { (group, tags) ->
        IconGroupSpec(group, tags.map { IconChoice(it.icon, it.name, group) })
    } + IconGroupSpec("更多图标", extraTagIcons.map { (key, label) -> IconChoice(key, label, "更多图标") })

    val selectableCategoryIcons: List<Pair<String, String>> =
        categoryIconGroups.flatMap { group -> group.items.map { it.key to it.label } }

    val selectableAccountIcons: List<Pair<String, String>> =
        accountIconGroups.flatMap { group -> group.items.map { it.key to it.label } }

    val selectableLedgerIcons: List<Pair<String, String>> =
        ledgerIconGroups.flatMap { group -> group.items.map { it.key to it.label } }

    val ledgerIconChoices: List<Pair<String, String>>
        get() = selectableLedgerIcons

    val selectableTagIcons: List<Pair<String, String>> =
        tagIconGroups.flatMap { group -> group.items.map { it.key to it.label } }

    private val accountIconMap: Map<String, ImageVector> = buildMap {
        accountIconGroups.forEach { group ->
            group.items.forEach { put(it.key, it.vector) }
        }
        put("wallet", Icons.Rounded.AccountBalanceWallet)
    }

    private val ledgerIconMap: Map<String, ImageVector> = buildMap {
        ledgerIconGroups.forEach { group ->
            group.items.forEach { put(it.key, it.vector) }
        }
    }

    private val allIconMap: Map<String, ImageVector> = buildMap {
        putAll(accountIconMap)
        putAll(ledgerIconMap)
        put("swap_horiz", Icons.Rounded.SwapHoriz)
        put("tune", Icons.Rounded.Tune)
    }

    fun categoryIcon(key: String): ImageVector = CartoonCategoryIcons.vector(key)
        ?: allIconMap[key.trim().lowercase(Locale.ROOT)] ?: Icons.Rounded.Category

    fun accountIcon(key: String): ImageVector {
        val normalized = key.trim().lowercase(Locale.ROOT)
        return accountIconMap[normalized] ?: allIconMap[normalized] ?: Icons.Rounded.AccountBalanceWallet
    }

    fun ledgerIcon(key: String): ImageVector {
        val normalized = key.trim().lowercase(Locale.ROOT)
        return ledgerIconMap[normalized] ?: allIconMap[normalized] ?: Icons.AutoMirrored.Rounded.MenuBook
    }

    fun tagIcon(key: String): ImageVector? {
        val normalized = key.trim().lowercase(Locale.ROOT)
        if (normalized.isEmpty()) return null
        return CartoonCategoryIcons.vector(normalized)
            ?: allIconMap[normalized]
            ?: Icons.Rounded.Sell
    }

    val selectableColorPalette: List<Long> = listOf(
        0xFF2AA876L,
        0xFF006874L,
        0xFF07C160L,
        0xFF16A34AL,
        0xFF0D9488L,
        0xFF0F766EL,
        0xFF0284C7L,
        0xFF1677FFL,
        0xFF1D4ED8L,
        0xFF4F46E5L,
        0xFF6D28D9L,
        0xFF7C3AEDL,
        0xFFDB2777L,
        0xFFEC4899L,
        0xFFE11D48L,
        0xFFDC2626L,
        0xFFEA580CL,
        0xFFD97706L,
        0xFFE89B2DL,
        0xFF475569L,
        0xFF5E8B7EL,
        0xFF6B7D9EL,
        0xFF9E7B9BL,
        0xFFB07D62L
    )

    fun fallbackTagColorHex(tagName: String): Long {
        val idx = kotlin.math.abs(tagName.hashCode()) % selectableColorPalette.size
        return selectableColorPalette[idx]
    }
}

object KairoFormats {
    private val dateFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd")
    private val dateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
    private val timeFormatter = DateTimeFormatter.ofPattern("HH:mm")
    private val monthDayFormatter = DateTimeFormatter.ofPattern("M月d日")
    private val yearMonthDayZhFormatter = DateTimeFormatter.ofPattern("yyyy年M月d日")
    private val noteSegmentSplitRegex = Regex("""\s+·\s+|\s*\|\s*|\r?\n|[；;]""")
    private val noteClauseSplitRegex = Regex("""[，。！!·]|,(?!\d{3}(?:\D|$))""")
    private val zeroWidthCharsRegex = Regex("""[\u200B-\u200D\uFEFF\u2060]""")
    private val unicodeSpaceCharsRegex = Regex("""[\u00A0\u1680\u2000-\u200A\u202F\u205F\u3000]""")
    private val inlineWhitespaceRunRegex = Regex("""[ \t\r\n\u2028\u2029]+""")
    private val structuredNoteMetadataRegex = Regex(
        """^(?:地址|创建用户|创建人|记账人|优惠|优惠金额|报销账户|报销金额|报销明细|报销说明|报销状态|多币种|退款|退款金额|退款明细|退款说明|其他|其它|附件\d*|交易单号|商户单号|流水号|交易订单号|商家订单号)\s*[:：].*$"""
    )
    private val importerDiscountNoteRegex = Regex(
        """^优惠\s+[¥￥$€£+\-]?\s*\d+(?:[.,]\d+)?(?:\s*(?:元|折|[A-Za-z]{3}))?$"""
    )
    private val autoNotifyStatusNoiseRegex = Regex(
        """^(?:刷卡完成|支付成功|付款成功|扣款成功|交易成功|收款成功|充值成功)[，,。！!]?$"""
    )
    private val autoNotifyAmountNoiseRegex = Regex(
        """^(?:充值|交易|消费|付款|扣款|支付|入账|转出|转入)金额\s*[:：]\s*[¥￥$€£+\-]?\s*\d+(?:[.,]\d+)*\s*(?:元|[A-Za-z]{3})?[，,。！!]?$"""
    )
    private val autoNotifyBalanceNoiseRegex = Regex(
        """^(?:卡内|账户|当前|可用|剩余)余额\s*[:：]\s*[¥￥$€£+\-]?\s*\d+(?:[.,]\d+)*\s*(?:元|[A-Za-z]{3})?[，,。！!]?$"""
    )
    private val notePlaceholderValues = setOf("/", "-", "--", "无")

    fun formatDate(epochMillis: Long): String {
        val zdt = Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault())
        return zdt.format(dateFormatter)
    }

    fun formatTime(epochMillis: Long): String {
        val zdt = Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault())
        return zdt.format(timeFormatter)
    }

    fun formatDateTime(epochMillis: Long): String {
        val zdt = Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault())
        return zdt.format(dateTimeFormatter)
    }

    fun formatDayHeader(date: LocalDate): String {
        val today = LocalDate.now()
        val prefix = when (date) {
            today -> "今天 · "
            today.minusDays(1) -> "昨天 · "
            else -> ""
        }
        val dayOfWeek = date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.SIMPLIFIED_CHINESE)
        return "$prefix${date.format(monthDayFormatter)} $dayOfWeek"
    }

    fun formatDayHeaderParts(
        date: LocalDate,
        today: LocalDate = LocalDate.now()
    ): Pair<String, String> {
        val dateText = if (date.year == today.year) {
            date.format(monthDayFormatter)
        } else {
            date.format(yearMonthDayZhFormatter)
        }
        val subText = when (date) {
            today -> "今天"
            today.minusDays(1) -> "昨天"
            else -> chineseShortDayOfWeek(date.dayOfWeek)
        }
        return dateText to subText
    }

    private fun chineseShortDayOfWeek(dayOfWeek: DayOfWeek): String = when (dayOfWeek) {
        DayOfWeek.MONDAY -> "周一"
        DayOfWeek.TUESDAY -> "周二"
        DayOfWeek.WEDNESDAY -> "周三"
        DayOfWeek.THURSDAY -> "周四"
        DayOfWeek.FRIDAY -> "周五"
        DayOfWeek.SATURDAY -> "周六"
        DayOfWeek.SUNDAY -> "周日"
    }

    /**
     * 输出带符号与货币单位的等宽金额（无论是否为主币种均统一展示货币符号或币种代码）。
     */
    @Suppress("UNUSED_PARAMETER")
    fun formatPlainSignedAmount(
        amountMicros: Long,
        currencyCode: String,
        baseCurrency: String,
        showSign: Boolean = true
    ): String {
        val normalizedCurrency = currencyCode.trim().uppercase(Locale.ROOT)
            .ifEmpty { CurrencyCatalog.DEFAULT_BASE_CURRENCY }
        val info = CurrencyCatalog.find(normalizedCurrency)
        val absVal = kotlin.math.abs(amountMicros)
        val sign = when {
            amountMicros < 0L -> "-"
            showSign && amountMicros > 0L -> "+"
            else -> ""
        }
        val numberStr = MoneyAmount.formatPlain(absVal, info.minorDigits, grouping = true)
        val signPrefix = if (sign.isNotEmpty()) "$sign${MoneyAmount.SIGN_GAP}" else ""
        return if (info.symbol.isBlank() || info.symbol.equals(info.code, ignoreCase = true)) {
            "$signPrefix$numberStr ${info.code}"
        } else {
            "$signPrefix${info.symbol}${MoneyAmount.SYMBOL_GAP}$numberStr"
        }
    }

    /**
     * 清洗不可见零宽字符与全角/不换行 Unicode 空白，避免列表行残留空白段与空点。
     */
    internal fun sanitizeInlineText(raw: String): String {
        if (raw.isEmpty()) return ""
        return raw
            .replace(zeroWidthCharsRegex, "")
            .replace(unicodeSpaceCharsRegex, " ")
            .replace(inlineWhitespaceRunRegex, " ")
            .trim()
    }

    private fun isNoiseNoteClause(text: String): Boolean =
        text.isEmpty() ||
            text in notePlaceholderValues ||
            structuredNoteMetadataRegex.matches(text) ||
            importerDiscountNoteRegex.matches(text) ||
            autoNotifyStatusNoiseRegex.matches(text) ||
            autoNotifyAmountNoiseRegex.matches(text) ||
            autoNotifyBalanceNoiseRegex.matches(text)

    /**
     * 仅用于列表行展示的备注清洗：过滤账单导入结构化元数据与自动通知/刷卡废话片段，绝不改写数据库原值。
     */
    fun cleanListRowNote(rawNote: String): String {
        if (rawNote.isEmpty()) return ""
        val normalizedNote = rawNote
            .replace(zeroWidthCharsRegex, "")
            .replace(unicodeSpaceCharsRegex, " ")
        if (normalizedNote.isBlank()) return ""
        val kept = noteSegmentSplitRegex.split(normalizedNote)
            .asSequence()
            .map { segment ->
                segment
                    .replace(inlineWhitespaceRunRegex, " ")
                    .trim { it == '·' || it.isWhitespace() }
            }
            .mapNotNull { segment ->
                if (isNoiseNoteClause(segment)) {
                    null
                } else {
                    val rawClauses = noteClauseSplitRegex.split(segment)
                    if (rawClauses.size <= 1) {
                        segment
                    } else {
                        val nonEmptyClauses = rawClauses
                            .map { it.replace(inlineWhitespaceRunRegex, " ").trim() }
                            .filter { it.isNotEmpty() }
                        val keptClauses = nonEmptyClauses.filterNot { isNoiseNoteClause(it) }
                        when {
                            keptClauses.isEmpty() -> null
                            keptClauses.size == nonEmptyClauses.size -> segment
                            else -> keptClauses.joinToString("，")
                        }
                    }
                }
            }
            .toList()
        return if (kept.isEmpty()) "" else kept.joinToString(" · ")
    }

    fun channelLabel(channel: String): String = when (channel) {
        CaptureChannel.MANUAL -> "手动记账"
        CaptureChannel.NOTIFICATION -> "自动通知"
        CaptureChannel.SMS -> "银行短信"
        CaptureChannel.SCREEN -> "页面识别"
        CaptureChannel.AUTO_ACCOUNTING -> "AutoAccounting"
        CaptureChannel.SHARE -> "分享导入"
        CaptureChannel.AI -> "AI 识别"
        CaptureChannel.IMPORT -> "账单导入"
        CaptureChannel.RECURRING -> "周期订阅"
        else -> channel
    }

    fun channelIcon(channel: String): ImageVector = when (channel) {
        CaptureChannel.MANUAL -> Icons.Rounded.Edit
        CaptureChannel.NOTIFICATION -> Icons.Rounded.Notifications
        CaptureChannel.SMS -> Icons.Rounded.Sms
        CaptureChannel.SCREEN -> Icons.Rounded.DocumentScanner
        CaptureChannel.AUTO_ACCOUNTING -> Icons.Rounded.AutoAwesome
        CaptureChannel.SHARE -> Icons.Rounded.Share
        CaptureChannel.AI -> Icons.Rounded.SmartToy
        CaptureChannel.IMPORT -> Icons.Rounded.UploadFile
        CaptureChannel.RECURRING -> Icons.Rounded.EventRepeat
        else -> Icons.AutoMirrored.Rounded.ReceiptLong
    }

    fun parseStatusLabel(status: String): String = when (status) {
        ParseStatus.MATCHED_LOCAL -> "本地规则命中"
        ParseStatus.MATCHED_AI -> "AI 兜底命中"
        ParseStatus.MERGED_DEDUP -> "跨渠道去重融合"
        ParseStatus.IGNORED -> "非动账已忽略"
        ParseStatus.FAILED -> "解析失败"
        else -> status
    }

    fun transactionTypeLabel(type: String): String = when (type) {
        TransactionType.EXPENSE -> "支出"
        TransactionType.INCOME -> "收入"
        TransactionType.TRANSFER -> "转账"
        TransactionType.ADJUST -> "余额校准"
        else -> type
    }
}

@Composable
fun CurrencyBadge(
    currencyCode: String,
    selected: Boolean = false,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val info = CurrencyCatalog.find(currencyCode)
    val semantic = KairoTheme.semantic
    val isGlass = semantic.isLiquidGlass
    val containerColor = when {
        isGlass -> Color.Transparent
        selected -> MaterialTheme.colorScheme.primaryContainer
        else -> MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val contentColor = if (selected) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    val border = when {
        isGlass -> null
        selected -> BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.6f))
        else -> null
    }

    Surface(
        modifier = modifier
            .clip(CircleShape)
            .then(
                if (isGlass) {
                    Modifier.liquidGlassWithin(
                        shape = CircleShape,
                        active = selected,
                        accentTint = if (selected) MaterialTheme.colorScheme.primary else null
                    )
                } else {
                    Modifier
                }
            )
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        shape = CircleShape,
        color = containerColor,
        contentColor = contentColor,
        border = border
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = info.flag,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                softWrap = false
            )
            Text(
                text = info.code,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

/**
 * 常用币种横向快捷选择行：统一 32dp 胶囊高度，消除与「更多」按钮的基线错位。
 */
@Composable
fun QuickCurrencySelectorRow(
    selectedCurrency: String,
    pinnedCurrencies: List<String>,
    onSelectCurrency: (String) -> Unit,
    onOpenMore: () -> Unit,
    modifier: Modifier = Modifier
) {
    val quickCodes = remember(pinnedCurrencies, selectedCurrency) {
        val base = pinnedCurrencies
            .map { it.trim().uppercase(Locale.ROOT) }
            .filter { it.isNotEmpty() }
            .distinct()
            .ifEmpty { CurrencyCatalog.PINNED_CURRENCIES }
        val normalizedSelected = selectedCurrency.trim().uppercase(Locale.ROOT)
        if (normalizedSelected.isNotEmpty() && base.none { it.equals(normalizedSelected, ignoreCase = true) }) {
            base + normalizedSelected
        } else {
            base
        }
    }

    LazyRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        items(quickCodes, key = { it }) { code ->
            CurrencyBadge(
                currencyCode = code,
                selected = code.equals(selectedCurrency, ignoreCase = true),
                onClick = { onSelectCurrency(code) },
                modifier = Modifier.height(32.dp)
            )
        }
        item(key = "__more_currencies__") {
            val isGlass = KairoTheme.semantic.isLiquidGlass
            Surface(
                modifier = Modifier
                    .height(32.dp)
                    .clip(CircleShape)
                    .then(if (isGlass) Modifier.liquidGlassWithin(shape = CircleShape) else Modifier)
                    .clickable(onClick = onOpenMore),
                shape = CircleShape,
                color = if (isGlass) Color.Transparent else MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                border = if (isGlass) {
                    null
                } else {
                    BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Text(
                        text = "更多",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        softWrap = false
                    )
                    Icon(
                        imageVector = Icons.Rounded.MoreHoriz,
                        contentDescription = "更多币种",
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
        }
    }
}

/**
 * 主 Tab 顶部状态栏渐隐遮罩：页面上滑时覆盖状态栏高度并附带 8dp 羽化过渡，
 * 避免滚动中的卡片/统计数字穿入系统状态栏与时间电量重叠。
 */
@Composable
fun TopStatusBarScrim(
    visible: Boolean,
    modifier: Modifier = Modifier
) {
    val semantic = KairoTheme.semantic
    val glass = semantic.glass
    val bgColor = if (semantic.isLiquidGlass && glass != null) {
        glass.topBarScrolledFill
    } else {
        MaterialTheme.colorScheme.background
    }
    val scrimAlpha by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = tween(durationMillis = 180),
        label = "top_status_bar_scrim_alpha"
    )
    if (scrimAlpha <= 0.001f) return
    Column(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer { alpha = scrimAlpha }
    ) {
        Spacer(
            modifier = Modifier
                .fillMaxWidth()
                .background(bgColor)
                .windowInsetsTopHeight(WindowInsets.statusBars)
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            bgColor,
                            bgColor.copy(alpha = 0f)
                        )
                    )
                )
        )
    }
}

@Composable
fun ChannelChip(
    channel: String,
    modifier: Modifier = Modifier
) {
    val label = KairoFormats.channelLabel(channel)
    val icon = KairoFormats.channelIcon(channel)
    val isGlass = KairoTheme.semantic.isLiquidGlass
    val shape = RoundedCornerShape(6.dp)
    Surface(
        modifier = modifier.then(
            if (isGlass) Modifier.liquidGlassWithin(shape = shape) else Modifier
        ),
        shape = shape,
        color = if (isGlass) {
            Color.Transparent
        } else {
            MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)
        },
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        border = null
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(10.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 10.sp,
                    lineHeight = 13.sp
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun ParseStatusChip(
    status: String,
    modifier: Modifier = Modifier
) {
    val semantic = KairoTheme.semantic
    val (bg, fg) = when (status) {
        ParseStatus.MATCHED_LOCAL -> semantic.incomeContainer to semantic.income
        ParseStatus.MATCHED_AI -> semantic.transferContainer to semantic.transfer
        ParseStatus.MERGED_DEDUP -> MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer
        ParseStatus.IGNORED -> MaterialTheme.colorScheme.surfaceContainerHighest to MaterialTheme.colorScheme.onSurfaceVariant
        ParseStatus.FAILED -> semantic.expenseContainer to semantic.expense
        else -> MaterialTheme.colorScheme.surfaceContainerHigh to MaterialTheme.colorScheme.onSurfaceVariant
    }
    val isGlass = semantic.isLiquidGlass
    val shape = RoundedCornerShape(8.dp)
    Surface(
        modifier = modifier.then(
            if (isGlass) {
                Modifier.liquidGlassWithin(
                    shape = shape,
                    active = false,
                    accentTint = bg.copy(alpha = if (semantic.isDark) 0.52f else 0.68f)
                )
            } else {
                Modifier
            }
        ),
        shape = shape,
        color = if (isGlass) Color.Transparent else bg,
        contentColor = fg,
        border = null
    ) {
        Text(
            text = KairoFormats.parseStatusLabel(status),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

@Composable
fun EmptyStateCard(
    icon: ImageVector,
    title: String,
    subtitle: String = "",
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val isGlass = KairoTheme.semantic.isLiquidGlass
    val shape = RoundedCornerShape(18.dp)
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .then(if (isGlass) Modifier.liquidGlassSurface(shape = shape) else Modifier),
        shape = shape,
        color = if (isGlass) Color.Transparent else MaterialTheme.colorScheme.surfaceContainerLow,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = if (isGlass) {
            null
        } else {
            BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f))
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f),
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(48.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center
            )
            if (subtitle.isNotBlank()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
            if (actionLabel != null && onAction != null) {
                Spacer(modifier = Modifier.height(12.dp))
                FilledTonalButton(
                    onClick = onAction,
                    shape = CircleShape,
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    modifier = Modifier.height(34.dp)
                ) {
                    Text(
                        text = actionLabel,
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        }
    }
}

/**
 * 通用精简开关行组件，供设置页与配置面板复用。
 */
@Composable
fun CompactSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    detail: String? = null,
    enabled: Boolean = true
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(enabled = enabled) { onCheckedChange(!checked) }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = if (enabled) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                }
            )
            if (!detail.isNullOrBlank()) {
                Text(
                    text = detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (enabled) {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
                    }
                )
            }
        }
        Spacer(modifier = Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled
        )
    }
}

val YubraeDialogShape = RoundedCornerShape(24.dp)
val YubraeSheetShape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)

@Composable
fun yubraeDialogContainerColor(): Color = KairoTheme.dialogContainerColor

@Composable
fun yubraeSheetContainerColor(): Color = KairoTheme.sheetContainerColor

/**
 * 余白全局统一弹窗容器：24dp 圆角、柔和边框与头部徽章，正文保持非滚动以兼容内部 LazyColumn。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun YubraeDialog(
    onDismissRequest: () -> Unit,
    title: String,
    subtitle: String? = null,
    icon: ImageVector? = null,
    iconTint: Color = MaterialTheme.colorScheme.primary,
    iconContainerColor: Color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f),
    leadingBadge: (@Composable () -> Unit)? = null,
    dismissOnBackPress: Boolean = true,
    dismissOnClickOutside: Boolean = true,
    confirmButton: @Composable () -> Unit,
    dismissButton: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val maxDialogHeight = (LocalConfiguration.current.screenHeightDp * 0.85f).dp
    val semantic = KairoTheme.semantic
    val isGlass = semantic.isLiquidGlass
    val glass = semantic.glass
    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(
            dismissOnBackPress = dismissOnBackPress,
            dismissOnClickOutside = dismissOnClickOutside,
            usePlatformDefaultWidth = false
        )
    ) {
        Surface(
            modifier = Modifier
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical))
                .imePadding()
                .padding(horizontal = 20.dp, vertical = 20.dp)
                .widthIn(max = 420.dp)
                .heightIn(max = maxDialogHeight)
                .fillMaxWidth()
                .then(
                    if (isGlass && glass != null) {
                        Modifier.liquidGlassSurface(
                            shape = YubraeDialogShape,
                            elevated = true,
                            tintColor = glass.dialogFill,
                            borderWidth = 0.9.dp
                        )
                    } else {
                        Modifier
                    }
                ),
            shape = YubraeDialogShape,
            color = if (isGlass) Color.Transparent else yubraeDialogContainerColor(),
            contentColor = MaterialTheme.colorScheme.onSurface,
            border = if (isGlass) {
                null
            } else {
                BorderStroke(0.8.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
            },
            shadowElevation = if (isGlass) 0.dp else 10.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (leadingBadge != null) {
                        leadingBadge()
                    } else if (icon != null) {
                        Surface(
                            modifier = Modifier.size(40.dp),
                            shape = RoundedCornerShape(12.dp),
                            color = iconContainerColor,
                            contentColor = iconTint
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = icon,
                                    contentDescription = null,
                                    tint = iconTint,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        if (!subtitle.isNullOrBlank()) {
                            Text(
                                text = subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false),
                    content = content
                )

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    HorizontalDivider(
                        thickness = 0.5.dp,
                        color = glass?.hairline ?: MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
                    )
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        dismissButton?.invoke()
                        confirmButton()
                    }
                }
            }
        }
    }
}

@Composable
fun ConfirmActionDialog(
    title: String,
    message: String,
    confirmText: String = "确认",
    isDestructive: Boolean = false,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    YubraeDialog(
        onDismissRequest = onDismiss,
        title = title,
        icon = if (isDestructive) Icons.Rounded.WarningAmber else Icons.AutoMirrored.Rounded.HelpOutline,
        iconTint = if (isDestructive) {
            MaterialTheme.colorScheme.error
        } else {
            MaterialTheme.colorScheme.primary
        },
        iconContainerColor = if (isDestructive) {
            MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.72f)
        } else {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f)
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                shape = RoundedCornerShape(12.dp),
                colors = if (isDestructive) {
                    ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    )
                } else {
                    ButtonDefaults.buttonColors()
                }
            ) {
                Text(confirmText)
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                shape = RoundedCornerShape(12.dp)
            ) {
                Text("取消")
            }
        }
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
fun CurrencyPickerDialog(
    selectedCode: String,
    pinnedCodes: List<String> = CurrencyCatalog.PINNED_CURRENCIES,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val focusManager = LocalFocusManager.current
    var searchQuery by remember { mutableStateOf("") }
    val listState = rememberLazyListState()
    val selectedInfo = remember(selectedCode) { CurrencyCatalog.find(selectedCode) }
    val normalizedPinnedSet = remember(pinnedCodes) {
        pinnedCodes.map { it.trim().uppercase(Locale.ROOT) }.filter { it.isNotEmpty() }.toSet()
    }
    val filteredCurrencies = remember(searchQuery, pinnedCodes) {
        CurrencyCatalog.search(searchQuery, pinnedCodes)
    }
    val isSearching = searchQuery.isNotBlank()
    val pinnedCurrencies = remember(filteredCurrencies, normalizedPinnedSet, isSearching) {
        if (isSearching) emptyList()
        else filteredCurrencies.filter { it.code.uppercase(Locale.ROOT) in normalizedPinnedSet }
    }
    val moreCurrencies = remember(filteredCurrencies, normalizedPinnedSet, isSearching) {
        if (isSearching) emptyList()
        else filteredCurrencies.filterNot { it.code.uppercase(Locale.ROOT) in normalizedPinnedSet }
    }

    LaunchedEffect(searchQuery) {
        if (filteredCurrencies.isNotEmpty()) {
            listState.scrollToItem(0)
        }
    }

    val semantic = KairoTheme.semantic
    val isGlass = semantic.isLiquidGlass
    val glass = semantic.glass

    YubraeDialog(
        onDismissRequest = onDismiss,
        title = "选择币种",
        subtitle = "当前已选 ${selectedInfo.code} · ${selectedInfo.nameZh}",
        icon = Icons.Rounded.CurrencyExchange,
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                shape = RoundedCornerShape(12.dp)
            ) {
                Text("关闭")
            }
        }
    ) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = if (isGlass && glass != null) {
                glass.inputFill
            } else {
                MaterialTheme.colorScheme.surfaceContainerLow
            },
            contentColor = MaterialTheme.colorScheme.onSurface,
            border = BorderStroke(
                width = if (isGlass) 0.75.dp else 0.6.dp,
                color = if (isGlass && glass != null) {
                    glass.rimMid
                } else {
                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                }
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(40.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Search,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.CenterStart
                ) {
                    if (searchQuery.isEmpty()) {
                        Text(
                            text = "搜索币种代码或名称，如 TRY / 里拉",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    BasicTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                            color = MaterialTheme.colorScheme.onSurface
                        ),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (searchQuery.isNotEmpty()) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "清空搜索",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .size(18.dp)
                            .clip(CircleShape)
                            .clickable { searchQuery = "" }
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        if (filteredCurrencies.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 28.dp),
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
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .heightIn(max = 380.dp),
                contentPadding = PaddingValues(vertical = 2.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (isSearching) {
                    items(filteredCurrencies, key = { "search_${it.code}" }) { info ->
                        CurrencyPickerOptionRow(
                            info = info,
                            isSelected = info.code.equals(selectedCode, ignoreCase = true),
                            isGlass = isGlass,
                            onClick = {
                                focusManager.clearFocus()
                                onSelect(info.code)
                                onDismiss()
                            }
                        )
                    }
                } else {
                    if (pinnedCurrencies.isNotEmpty()) {
                        item(key = "hdr_pinned") {
                            Text(
                                text = "常用币种",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(top = 2.dp, bottom = 2.dp, start = 4.dp)
                            )
                        }
                        items(pinnedCurrencies, key = { "pinned_${it.code}" }) { info ->
                            CurrencyPickerOptionRow(
                                info = info,
                                isSelected = info.code.equals(selectedCode, ignoreCase = true),
                                isGlass = isGlass,
                                onClick = {
                                    focusManager.clearFocus()
                                    onSelect(info.code)
                                    onDismiss()
                                }
                            )
                        }
                    }
                    if (moreCurrencies.isNotEmpty()) {
                        if (pinnedCurrencies.isNotEmpty()) {
                            item(key = "hdr_more") {
                                Text(
                                    text = "更多国际币种",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(top = 6.dp, bottom = 2.dp, start = 4.dp)
                                )
                            }
                        }
                        items(moreCurrencies, key = { "more_${it.code}" }) { info ->
                            CurrencyPickerOptionRow(
                                info = info,
                                isSelected = info.code.equals(selectedCode, ignoreCase = true),
                                isGlass = isGlass,
                                onClick = {
                                    focusManager.clearFocus()
                                    onSelect(info.code)
                                    onDismiss()
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CurrencyPickerOptionRow(
    info: CurrencyInfo,
    isSelected: Boolean,
    isGlass: Boolean,
    onClick: () -> Unit
) {
    val itemShape = RoundedCornerShape(14.dp)
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (isGlass) {
                    Modifier.liquidGlassSurface(
                        shape = itemShape,
                        elevated = isSelected,
                        tintColor = if (isSelected) MaterialTheme.colorScheme.primaryContainer else null
                    )
                } else {
                    Modifier
                }
            )
            .clip(itemShape)
            .clickable(onClick = onClick),
        shape = itemShape,
        color = when {
            isGlass -> Color.Transparent
            isSelected -> MaterialTheme.colorScheme.primaryContainer
            else -> MaterialTheme.colorScheme.surfaceContainerLow
        },
        border = if (!isGlass && isSelected) {
            BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f))
        } else {
            null
        },
        contentColor = if (isSelected) {
            MaterialTheme.colorScheme.onPrimaryContainer
        } else {
            MaterialTheme.colorScheme.onSurface
        }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(text = info.flag, style = MaterialTheme.typography.titleLarge)
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${info.code} · ${info.nameZh}",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                    color = if (isSelected) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    }
                )
                Text(
                    text = "符号 ${info.symbol} · 小数位 ${info.minorDigits}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (isSelected) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = "已选中",
                    tint = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

@Composable
fun transactionAmountColor(type: String): Color {
    val semantic = KairoTheme.semantic
    return when (type) {
        TransactionType.EXPENSE -> semantic.expense
        TransactionType.INCOME -> semantic.income
        TransactionType.TRANSFER -> semantic.transfer
        else -> MaterialTheme.colorScheme.onSurface
    }
}

val LocalPrivacyMasked = compositionLocalOf { false }

/** 全局响应式当前本地日期（由 KairoAppRoot 在回前台、系统日期/时区变更及跨午夜时自动刷新）。 */
val LocalTodayDate = compositionLocalOf<LocalDate> { LocalDate.now() }

/**
 * 计算从指定时间戳到下一本地自然日 00:00:00 的剩余毫秒数（最少 1 秒，避免午夜临界点忙等）。
 */
internal fun millisUntilNextMidnight(
    nowMillis: Long = System.currentTimeMillis(),
    zoneId: ZoneId = ZoneId.systemDefault()
): Long {
    val nowZdt = Instant.ofEpochMilli(nowMillis).atZone(zoneId)
    val nextMidnightMillis = nowZdt.toLocalDate()
        .plusDays(1)
        .atStartOfDay(zoneId)
        .toInstant()
        .toEpochMilli()
    return (nextMidnightMillis - nowMillis).coerceAtLeast(1_000L)
}

fun formatPrivacyAmount(masked: Boolean, raw: String): String =
    if (masked) "****" else raw

/**
 * 余白风格统一轻量圆角卡片容器。
 */
@Composable
fun YimuCard(
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerLowest,
    cornerRadius: Dp = 14.dp,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = RoundedCornerShape(cornerRadius)
    val baseModifier = modifier.fillMaxWidth()
    val semantic = KairoTheme.semantic
    if (semantic.isLiquidGlass) {
        val cs = MaterialTheme.colorScheme
        val rgbColor = containerColor.copy(alpha = 1f)
        val isNeutralSurface = containerColor == Color.Transparent ||
            rgbColor == cs.surfaceContainerLowest.copy(alpha = 1f) ||
            rgbColor == cs.surfaceContainerLow.copy(alpha = 1f) ||
            rgbColor == cs.surfaceContainer.copy(alpha = 1f) ||
            rgbColor == cs.surfaceContainerHigh.copy(alpha = 1f) ||
            rgbColor == cs.surface.copy(alpha = 1f) ||
            rgbColor == cs.background.copy(alpha = 1f)
        val tintColor = if (isNeutralSurface) null else containerColor
        val elevated = rgbColor == cs.surfaceContainerLowest.copy(alpha = 1f)
        val contentColor = if (isNeutralSurface) {
            cs.onSurface
        } else {
            val matched = contentColorFor(containerColor)
            if (matched == Color.Unspecified) cs.onSurface else matched
        }
        val glassModifier = baseModifier.liquidGlassSurface(
            shape = shape,
            elevated = elevated,
            tintColor = tintColor
        )
        if (onClick != null) {
            Surface(
                modifier = glassModifier,
                shape = shape,
                color = Color.Transparent,
                contentColor = contentColor,
                onClick = onClick
            ) {
                Column(content = content)
            }
        } else {
            Surface(
                modifier = glassModifier,
                shape = shape,
                color = Color.Transparent,
                contentColor = contentColor
            ) {
                Column(content = content)
            }
        }
        return
    }

    val border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.32f))
    val nonGlassContentColor = contentColorFor(containerColor).takeOrElse {
        MaterialTheme.colorScheme.onSurface
    }
    if (onClick != null) {
        Surface(
            modifier = baseModifier,
            shape = shape,
            color = containerColor,
            contentColor = nonGlassContentColor,
            border = border,
            onClick = onClick
        ) {
            Column(content = content)
        }
    } else {
        Surface(
            modifier = baseModifier,
            shape = shape,
            color = containerColor,
            contentColor = nonGlassContentColor,
            border = border
        ) {
            Column(content = content)
        }
    }
}

/**
 * 分类与通用彩色卡通图标徽章：默认展示高清晰多色扁平卡通图，选中态叠加柔彩光环描边。
 */
@Composable
fun CategoryIconBadge(
    iconKey: String,
    colorHex: Long,
    size: Dp = 34.dp,
    iconSize: Dp = 17.dp,
    selected: Boolean = false,
    modifier: Modifier = Modifier
) {
    val accentColor = Color(colorHex)
    val resolvedIconSize = if (selected) {
        (size * 0.76f).coerceAtLeast(iconSize)
    } else {
        (size * 0.86f).coerceAtLeast(iconSize)
    }
    if (selected) {
        Surface(
            modifier = modifier.size(size),
            shape = CircleShape,
            color = accentColor.copy(alpha = 0.14f),
            contentColor = MaterialTheme.colorScheme.onSurface,
            border = BorderStroke(1.5.dp, accentColor)
        ) {
            Box(contentAlignment = Alignment.Center) {
                CartoonCategoryIcon(
                    iconKey = iconKey,
                    size = resolvedIconSize,
                    fallbackColorHex = colorHex
                )
            }
        }
    } else {
        Box(
            modifier = modifier.size(size),
            contentAlignment = Alignment.Center
        ) {
            CartoonCategoryIcon(
                iconKey = iconKey,
                size = resolvedIconSize,
                fallbackColorHex = colorHex
            )
        }
    }
}

@Composable
fun AmountText(
    amountMicros: Long,
    currencyCode: String,
    showSign: Boolean = false,
    showCurrencyCode: Boolean = false,
    color: Color = MaterialTheme.colorScheme.onSurface,
    style: androidx.compose.ui.text.TextStyle = MaterialTheme.typography.titleMedium,
    modifier: Modifier = Modifier
) {
    val privacyMasked = LocalPrivacyMasked.current
    val formatted = if (privacyMasked) {
        "****"
    } else {
        com.yubrae.app.core.model.MoneyAmount.format(
            amountMicros = amountMicros,
            currencyCode = currencyCode,
            showSign = showSign,
            showCurrencyCode = showCurrencyCode
        )
    }
    Text(
        text = formatted,
        color = color,
        style = style.tabular(),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
    )
}

/** 在浅色和深色的选中底色上保留分类色相，提高小字的对比度。 */
@Composable
internal fun catalogLabelColor(accent: Color): Color =
    lerp(accent, MaterialTheme.colorScheme.onSurface, if (KairoTheme.semantic.isDark) 0.62f else 0.50f)

/**
 * 彩色标签胶囊组件（支持展示态、可选前置小图标与多选交互态）。
 */
@Composable
fun TagBadgeChip(
    name: String,
    colorHex: Long,
    selected: Boolean = false,
    compact: Boolean = false,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    iconKey: String = ""
) {
    val tagColor = Color(colorHex)
    val glass = KairoTheme.semantic.glass
    val isGlass = KairoTheme.semantic.isLiquidGlass && glass != null
    val shape = RoundedCornerShape(6.dp)
    val bgColor = when {
        isGlass -> Color.Transparent
        selected -> tagColor.copy(alpha = 0.16f)
        onClick == null -> tagColor.copy(alpha = 0.10f)
        else -> MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.85f)
    }
    val fgColor = if (selected || onClick == null) catalogLabelColor(tagColor) else MaterialTheme.colorScheme.onSurface
    val border = when {
        isGlass && selected -> BorderStroke(1.dp, tagColor.copy(alpha = 0.85f))
        isGlass -> null
        selected -> BorderStroke(1.dp, tagColor.copy(alpha = 0.85f))
        onClick == null -> BorderStroke(0.5.dp, tagColor.copy(alpha = 0.22f))
        else -> null
    }
    val glassModifier = if (isGlass) {
        val withinTint = when {
            selected -> tagColor.copy(alpha = if (glass!!.isDark) 0.24f else 0.14f)
            onClick == null -> tagColor.copy(alpha = if (glass!!.isDark) 0.15f else 0.10f)
            else -> null
        }
        Modifier.liquidGlassWithin(
            shape = shape,
            active = selected,
            accentTint = withinTint
        )
    } else {
        Modifier
    }

    val clickModifier = if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier
    Surface(
        modifier = modifier
            .then(glassModifier)
            .then(clickModifier),
        shape = shape,
        color = bgColor,
        contentColor = fgColor,
        border = border
    ) {
        Row(
            modifier = Modifier.padding(
                horizontal = if (compact) 5.dp else 8.dp,
                vertical = if (compact) 2.dp else 4.dp
            ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 5.dp)
        ) {
            if (iconKey.isNotBlank()) {
                CartoonCategoryIcon(
                    iconKey = iconKey,
                    size = if (compact) 15.dp else 18.dp,
                    fallbackColorHex = colorHex
                )
            } else {
                Surface(
                    shape = CircleShape,
                    color = tagColor,
                    modifier = Modifier.size(if (compact) 5.dp else 6.dp)
                ) {}
            }
            Text(
                text = name,
                style = if (compact) {
                    MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, lineHeight = 13.sp)
                } else {
                    MaterialTheme.typography.labelMedium.copy(fontSize = 11.sp, lineHeight = 14.sp)
                },
                color = fgColor,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (selected && onClick != null && !compact) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = null,
                    tint = tagColor,
                    modifier = Modifier.size(12.dp)
                )
            }
        }
    }
}

/**
 * 共享分组图标选择器：内置紧凑搜索框、横向分组筛选胶囊与 5 列有限高紧凑网格。
 * 网格高度受限于 [gridMaxHeight]，可安全嵌入 ModalBottomSheet、AlertDialog 或垂直滚动页面。
 */
@Composable
fun GroupedIconPicker(
    groups: List<IconGroupSpec>,
    selectedKey: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
    accentColor: Color = MaterialTheme.colorScheme.primary,
    allowClear: Boolean = false,
    clearLabel: String = "无图标",
    gridMaxHeight: Dp = 240.dp,
    searchPlaceholder: String = "搜索图标名称或分组",
    useCartoonCategoryIcons: Boolean = false,
    useCartoonAccountIcons: Boolean = false
) {
    var searchQuery by remember(groups) { mutableStateOf("") }
    var selectedGroup by remember(groups) { mutableStateOf<String?>(null) }
    val groupListState = rememberLazyListState()
    val showGroupRightFade by remember { derivedStateOf { groupListState.canScrollForward } }

    val normalizedQuery = searchQuery.trim().lowercase(Locale.ROOT)
    val filteredItems = remember(groups, selectedGroup, normalizedQuery) {
        val baseItems = if (selectedGroup == null) {
            groups.flatMap { it.items }
        } else {
            groups.firstOrNull { it.group == selectedGroup }?.items.orEmpty()
        }
        if (normalizedQuery.isEmpty()) {
            baseItems
        } else {
            val tokens = normalizedQuery.split(Regex("\\s+")).filter { it.isNotEmpty() }
            baseItems.filter { item ->
                val labelLower = item.label.lowercase(Locale.ROOT)
                val groupLower = item.group.lowercase(Locale.ROOT)
                val keyLower = item.key.lowercase(Locale.ROOT)
                tokens.all { token ->
                    labelLower.contains(token) ||
                        groupLower.contains(token) ||
                        keyLower.contains(token)
                }
            }
        }
    }

    val glass = KairoTheme.semantic.glass
    val isGlass = KairoTheme.semantic.isLiquidGlass && glass != null
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = if (isGlass) glass!!.inputFill else MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.65f),
            contentColor = MaterialTheme.colorScheme.onSurface,
            border = BorderStroke(
                width = if (isGlass) 0.7.dp else 0.5.dp,
                color = if (isGlass) glass!!.rimMid else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(36.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Search,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.CenterStart
                ) {
                    if (searchQuery.isEmpty()) {
                        Text(
                            text = searchPlaceholder,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    BasicTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodySmall.copy(
                            color = MaterialTheme.colorScheme.onSurface
                        ),
                        cursorBrush = SolidColor(accentColor),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (searchQuery.isNotEmpty()) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "清空搜索",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .size(16.dp)
                            .clip(CircleShape)
                            .clickable { searchQuery = "" }
                    )
                }
            }
        }

        LazyRow(
            state = groupListState,
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                .drawWithContent {
                    drawContent()
                    if (showGroupRightFade && size.width > 0f) {
                        val fadeFraction = (20.dp.toPx() / size.width).coerceIn(0f, 0.25f)
                        drawRect(
                            brush = Brush.horizontalGradient(
                                0f to Color.Black,
                                (1f - fadeFraction) to Color.Black,
                                1f to Color.Transparent
                            ),
                            blendMode = BlendMode.DstIn
                        )
                    }
                },
            contentPadding = PaddingValues(end = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (allowClear) {
                item(key = "__clear__") {
                    PickerFilterPill(
                        label = clearLabel,
                        selected = selectedKey.isBlank(),
                        accentColor = accentColor,
                        onClick = { onSelect("") }
                    )
                }
            }
            item(key = "__all__") {
                PickerFilterPill(
                    label = "全部",
                    selected = selectedGroup == null,
                    accentColor = accentColor,
                    onClick = { selectedGroup = null }
                )
            }
            items(groups, key = { it.group }) { groupSpec ->
                PickerFilterPill(
                    label = groupSpec.group,
                    selected = selectedGroup == groupSpec.group,
                    accentColor = accentColor,
                    onClick = {
                        selectedGroup = if (selectedGroup == groupSpec.group) null else groupSpec.group
                    }
                )
            }
        }

        Surface(
            shape = RoundedCornerShape(12.dp),
            color = if (isGlass) glass!!.cardFill else MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.55f),
            contentColor = MaterialTheme.colorScheme.onSurface,
            border = BorderStroke(
                width = if (isGlass) 0.7.dp else 0.5.dp,
                color = if (isGlass) glass!!.rimMid else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.30f)
            ),
            modifier = Modifier.fillMaxWidth()
        ) {
            if (filteredItems.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(140.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "未找到匹配的图标",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                LazyVerticalGrid(
                    columns = if (useCartoonCategoryIcons) {
                        GridCells.Adaptive(with(LocalDensity.current) { 44.sp.toDp().coerceAtLeast(48.dp) })
                    } else GridCells.Fixed(5),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 140.dp, max = gridMaxHeight.coerceAtLeast(140.dp)),
                    contentPadding = PaddingValues(6.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(filteredItems, key = { it.key }) { item ->
                        val isSelected = selectedKey.trim().equals(item.key, ignoreCase = true)
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { onSelect(item.key) },
                            shape = RoundedCornerShape(10.dp),
                            color = if (isSelected) accentColor.copy(alpha = 0.13f) else Color.Transparent,
                            contentColor = if (isSelected) accentColor else MaterialTheme.colorScheme.onSurface,
                            border = if (isSelected) BorderStroke(1.2.dp, accentColor) else null
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 2.dp, vertical = 5.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Box(
                                    modifier = Modifier.size(30.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    when {
                                        useCartoonCategoryIcons -> CartoonCategoryIcon(
                                            iconKey = item.key,
                                            size = 28.dp,
                                            fallbackColorHex = KairoIcons.fallbackTagColorHex(item.group)
                                        )
                                        useCartoonAccountIcons -> CartoonAccountIcon(
                                            iconKey = item.key,
                                            accountName = item.label,
                                            colorHex = KairoIcons.fallbackTagColorHex(item.group),
                                            size = 28.dp
                                        )
                                        else -> Box(
                                            modifier = Modifier
                                                .size(28.dp)
                                                .clip(CircleShape)
                                                .background(
                                                    if (isSelected) accentColor else accentColor.copy(alpha = 0.10f)
                                                ),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = item.vector,
                                                contentDescription = item.label,
                                                tint = if (isSelected) Color.White else accentColor,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    }
                                }
                                Text(
                                    text = item.label,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = 10.sp,
                                        lineHeight = 13.sp
                                    ),
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (isSelected) catalogLabelColor(accentColor) else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PickerFilterPill(
    label: String,
    selected: Boolean,
    accentColor: Color,
    onClick: () -> Unit
) {
    val isGlass = KairoTheme.semantic.isLiquidGlass
    Surface(
        modifier = Modifier
            .clip(RoundedCornerShape(16.dp))
            .then(
                if (isGlass) {
                    Modifier.liquidGlassPill(selected = selected, accentTint = accentColor)
                } else {
                    Modifier
                }
            )
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        color = when {
            isGlass -> Color.Transparent
            selected -> accentColor.copy(alpha = 0.14f)
            else -> MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.65f)
        },
        contentColor = if (selected) accentColor else MaterialTheme.colorScheme.onSurfaceVariant,
        border = when {
            isGlass -> null
            selected -> BorderStroke(1.dp, accentColor.copy(alpha = 0.75f))
            else -> null
        }
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 11.sp,
                lineHeight = 14.sp
            ),
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) catalogLabelColor(accentColor) else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
        )
    }
}

/**
 * 「余白 · YUBRAE」品牌徽标：直接展示方案 A1 桌面同源图标资产 `ic_yubrae_mark`。
 */
@Composable
fun YubraeBrandMark(
    size: Dp = 36.dp,
    modifier: Modifier = Modifier
) {
    Image(
        painter = painterResource(com.yubrae.app.R.drawable.ic_yubrae_mark),
        contentDescription = "余白",
        contentScale = ContentScale.Crop,
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(size * 0.24f))
    )
}

/**
 * 0.5dp 轻盈极细列表分隔线。
 */
@Composable
fun CompactHairlineDivider(
    modifier: Modifier = Modifier,
    startIndent: Dp = 56.dp
) {
    val glass = KairoTheme.semantic.glass
    HorizontalDivider(
        modifier = modifier.padding(start = startIndent),
        thickness = 0.5.dp,
        color = glass?.hairline ?: MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
    )
}
