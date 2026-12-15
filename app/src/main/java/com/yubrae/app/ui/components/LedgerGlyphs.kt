package com.yubrae.app.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp
import com.yubrae.app.domain.PresetCatalog

/** 自选图案跟随所属大类配色。预置项的标题与分组直接取自记账目录。 */
internal val extraCategoryIcons = mapOf(
    "restaurant" to listOf(
        "breakfast_egg" to "煎蛋", "breakfast_dining" to "包点", "brunch_dining" to "早午餐",
        "lunch_bento" to "午餐便当", "lunch_dining" to "正餐", "bento" to "盒饭",
        "dinner_bowl" to "晚餐", "dinner_dining" to "晚宴", "rice_bowl" to "米饭",
        "soup_kitchen" to "汤锅", "fastfood" to "快餐", "local_pizza" to "披萨",
        "outdoor_grill" to "烧烤", "takeout_dining" to "打包带走", "coffee" to "茶饮",
        "icecream" to "冰淇淋", "wine_bar" to "酒水", "free_breakfast" to "下午茶",
        "cookie" to "饼干", "egg_alt" to "轻食", "tapas" to "小吃",
        "sports_bar" to "夜宵", "liquor" to "洋酒", "snack_bag" to "零食"
    ),
    "directions_car" to listOf(
        "electric_car" to "电车", "directions_bus" to "公交车", "tram" to "轻轨",
        "two_wheeler" to "骑行", "electric_scooter" to "滑板车", "directions_boat" to "轮渡",
        "airplane_ticket" to "机票", "ev_station" to "充电", "toll" to "高速费",
        "build" to "维修"
    ),
    "shopping_bag" to listOf(
        "store" to "商店", "loyalty" to "会员", "add_shopping_cart" to "囤货",
        "local_convenience_store" to "便利店", "shopping_basket" to "篮筐", "inventory_2" to "包裹",
        "qr_code_scanner" to "扫码购", "local_post_office" to "退货寄回"
    ),
    "style" to listOf(
        "sport_shoe" to "运动鞋", "personal_care" to "个护洗护", "spa" to "美容",
        "wrist_watch" to "指针表", "watch" to "智能手表", "dry_cleaning" to "干洗",
        "iron" to "熨烫", "auto_fix_high" to "彩妆", "filter_vintage" to "香氛",
        "brush" to "美甲"
    ),
    "home" to listOf(
        "house_contract" to "房租还贷", "property_fee" to "物业费", "household_lamp" to "日常家居",
        "chair" to "家具", "bed" to "床品", "electric_plug" to "电费",
        "water_drop" to "水费", "lightbulb" to "照明", "local_laundry_service" to "洗护",
        "yard" to "园艺", "bathtub" to "卫浴", "ac_unit" to "空调",
        "propane_tank" to "燃气", "local_florist" to "绿植"
    ),
    "devices" to listOf(
        "smartphone_dev" to "手机数码", "phone_android" to "话费", "appliance_washer" to "生活电器",
        "camera_alt" to "摄影", "tablet_mac" to "平板", "keyboard" to "外设",
        "router" to "宽带", "sim_card" to "流量卡", "speaker" to "音响",
        "print" to "打印"
    ),
    "subscriptions" to listOf(
        "server_rack" to "服务器", "virtual_recharge" to "虚拟充值"
    ),
    "theater_comedy" to listOf(
        "sports_soccer" to "足球", "self_improvement" to "瑜伽", "sports_basketball" to "篮球",
        "sports_tennis" to "网球", "pool" to "游泳", "hiking" to "徒步",
        "park" to "公园", "nightlife" to "夜生活"
    ),
    "medical_services" to listOf(
        "local_pharmacy" to "药房", "vaccines" to "疫苗", "bloodtype" to "化验",
        "psychology" to "心理", "visibility" to "眼科"
    ),
    "explore" to listOf(
        "luggage" to "旅游", "beach_access" to "度假"
    ),
    "school" to listOf(
        "menu_book" to "读本", "office_folder" to "办公用品", "palette" to "画材",
        "science" to "实验课", "translate" to "语言"
    ),
    "pets" to listOf(
        "set_meal" to "喂食"
    ),
    "stroller" to listOf(
        "baby_rattle" to "母婴玩具"
    ),
    "assured_workload" to listOf(
        "account_balance_wallet" to "钱包", "credit_card" to "刷卡"
    ),
    "more_horiz" to listOf(
        "label" to "标签", "category" to "分类"
    )
)

internal val extraTagIcons = listOf(
    "receipt_long" to "报销", "subscriptions" to "订阅", "savings" to "攒钱",
    "replay" to "退款", "delivery_dining" to "外卖", "shopping_cart" to "购物",
    "celebration" to "聚会", "hotel" to "住宿", "schedule" to "加班",
    "today" to "周末", "event_repeat" to "周期", "beach_access" to "假日",
    "pets" to "宠物", "redeem" to "送礼", "child_care" to "育儿",
    "elderly" to "长辈", "handshake" to "心意", "card_giftcard" to "送红包",
    "star" to "奖励", "flag" to "重点", "bookmark" to "待查",
    "push_pin" to "置顶", "priority_high" to "注意", "check_circle" to "已核",
    "sell" to "转卖", "auto_awesome" to "心愿"
)

/** 24 × 24 双色印章。首次使用时解析路径，滚动列表和明细复用同一矢量图。 */
internal class LedgerGlyphs {
    private val colors = buildMap {
        for (group in PresetCatalog.categories) {
            put(group.icon, group.colorHex)
            group.children.forEach { put(it.icon, group.colorHex) }
            extraCategoryIcons[group.icon]?.forEach { (key, _) -> put(key, group.colorHex) }
        }
        for (tag in PresetCatalog.tags) put(tag.icon, tag.colorHex)
    }
    private val entries = mutableMapOf<String, Pair<Lazy<ImageVector>, Lazy<ImageVector>>>()

    fun glyph(key: String, draw: GlyphBuilder.() -> Unit) {
        val color = colors[key] ?: 0xFF0D9488L
        fun build(dark: Boolean) = lazy { GlyphBuilder(key, color, dark).apply(draw).build() }
        check(entries.put(key, build(false) to build(true)) == null) { "重复图标 $key" }
    }

    fun vector(key: String, dark: Boolean): ImageVector? {
        val pair = entries[key] ?: return null
        return if (dark) pair.second.value else pair.first.value
    }

    operator fun contains(key: String): Boolean = key in entries
}

internal class GlyphBuilder(key: String, colorHex: Long, dark: Boolean) {
    private val builder = ImageVector.Builder(key, 24.dp, 24.dp, 24f, 24f)
    private val color = when (key) {
        "tag_meituan" -> Color(0xFFFFD83F)
        "tag_douyin" -> Color(0xFF252437)
        "tag_sams" -> Color(0xFF146BCC)
        else -> Color(colorHex)
    }
    private val main = SolidColor(color)
    private val paper = SolidColor(lerp(if (dark) Color(0xFF142133) else Color.White, color, 0.16f))
    private val contour = SolidColor(
        when {
            dark -> lerp(Color.White, color, 0.22f)
            key == "tag_meituan" -> Color(0xFF593810)
            else -> lerp(Color(0xFF162538), color, 0.30f)
        }
    )
    private val highlight = SolidColor(Color.White)
    private val contrast = SolidColor(
        when (key) {
            "tag_douyin" -> Color(0xFF24E5E9)
            "tag_sams" -> Color(0xFF35CBA3)
            else -> Color(0xFFFFCB50)
        }
    )

    fun shape(path: String) = layer(path, paper, contour)
    fun solid(path: String) = layer(path, main, contour)
    fun fill(path: String) = layer(path, main)
    fun accent(path: String) = layer(path, contrast)
    fun white(path: String) = layer(path, highlight)
    fun ink(path: String) = layer(path, contour)
    fun line(path: String) = layer(path, stroke = contour)
    fun shine(path: String) = layer(path, stroke = highlight)

    private fun layer(path: String, fill: SolidColor? = null, stroke: SolidColor? = null) {
        builder.addPath(
            pathData = PathParser().parsePathString(path).toNodes(),
            fill = fill,
            stroke = stroke,
            strokeLineWidth = 1.65f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        )
    }

    fun build(): ImageVector = builder.build()
}
