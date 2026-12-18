package com.yubrae.app.domain

import com.yubrae.app.data.db.CategoryEntity
import com.yubrae.app.data.db.TransactionType.EXPENSE
import com.yubrae.app.data.db.TransactionType.INCOME
import java.util.Locale

/** 分类按用途组织，标签记录一笔交易可以同时具有的属性。历史标题用于升级、导入和识别。 */
internal object PresetCatalog {
    data class Child(
        val name: String,
        val icon: String,
        val previousName: String? = null,
        val previousParent: String? = null,
        val previousOrder: Int? = null
    )

    data class Group(
        val name: String,
        val icon: String,
        val type: String,
        val sortOrder: Int,
        val colorHex: Long,
        val previousName: String? = null,
        val children: List<Child>
    )

    val categories = listOf(
        Group("餐饮美食", "restaurant", EXPENSE, 10, 0xFFEA580CL, children = listOf(
            Child("三餐外食", "ramen_dining"),
            Child("外卖", "delivery_dining"),
            Child("咖啡茶饮", "local_cafe"),
            Child("零食甜品", "bakery_dining"),
            Child("水果生鲜", "local_grocery_store"),
            Child("买菜做饭", "kitchen"),
            Child("聚餐宴请", "local_bar", "聚餐请客"),
            Child("烟酒茶叶", "emoji_food_beverage", "烟酒茶")
        )),
        Group("交通出行", "directions_car", EXPENSE, 20, 0xFF0284C7L, children = listOf(
            Child("地铁公交", "subway"),
            Child("打车", "local_taxi", "网约打车"),
            Child("共享单车", "pedal_bike"),
            Child("高铁火车", "train"),
            Child("加油充电", "local_gas_station"),
            Child("停车路费", "local_parking", "停车过路"),
            Child("车辆养护", "local_car_wash", "养车维修"),
            Child("机票船票", "flight", previousParent = "旅行住宿", previousOrder = 101)
        )),
        Group("日用购物", "shopping_bag", EXPENSE, 30, 0xFFDB2777L, children = listOf(
            Child("网购百货", "local_mall"),
            Child("超市购物", "shopping_cart", "超市便利"),
            Child("家居日用", "weekend"),
            Child("快递邮费", "local_shipping", "快递邮寄")
        )),
        Group("服饰美妆", "style", EXPENSE, 40, 0xFFE11D48L, "服饰美容", children = listOf(
            Child("服饰鞋包", "checkroom"),
            Child("美妆护肤", "face_retouching_natural"),
            Child("理发美甲", "content_cut"),
            Child("珠宝配饰", "diamond", "配饰首饰")
        )),
        Group("数码家电", "devices", EXPENSE, 50, 0xFF4F46E5L, children = listOf(
            Child("手机电脑", "laptop_mac"),
            Child("数码配件", "headphones"),
            Child("家用电器", "tv")
        )),
        Group("居家缴费", "home", EXPENSE, 60, 0xFF0D9488L, "居家物业", children = listOf(
            Child("房租房贷", "cottage"),
            Child("水电燃气", "bolt"),
            Child("物业维修", "handyman"),
            Child("话费宽带", "wifi"),
            Child("家政服务", "cleaning_services")
        )),
        Group("数字服务", "subscriptions", EXPENSE, 70, 0xFF7C3AEDL, "数字订阅", children = listOf(
            Child("软件会员", "cloud_done"),
            Child("AI云服务", "smart_toy", "AI与云服务"),
            Child("影音会员", "music_note", "影音音乐"),
            Child("游戏充值", "sports_esports")
        )),
        Group("休闲娱乐", "theater_comedy", EXPENSE, 80, 0xFF9333EAL, children = listOf(
            Child("电影演出", "movie"),
            Child("休闲聚会", "celebration", "聚会玩乐"),
            Child("运动健身", "fitness_center"),
            Child("户外露营", "forest")
        )),
        Group("医疗健康", "medical_services", EXPENSE, 90, 0xFFDC2626L, children = listOf(
            Child("门诊住院", "local_hospital", "看病挂号"),
            Child("药品保健", "medication", "买药保健"),
            Child("体检口腔", "monitor_heart", "体检牙科"),
            Child("医疗保险", "health_and_safety")
        )),
        Group("旅行住宿", "explore", EXPENSE, 100, 0xFF2563EBL, "差旅住宿", children = listOf(
            Child("酒店民宿", "hotel"),
            Child("景点门票", "confirmation_number", "旅游门票"),
            Child("纪念品", "backpack", "特产纪念")
        )),
        Group("学习办公", "school", EXPENSE, 110, 0xFF1677FFL, "学习成长", children = listOf(
            Child("书籍资料", "book"),
            Child("课程培训", "menu_course"),
            Child("考试报名", "edit_note", "考试考证"),
            Child("文具办公", "stationery")
        )),
        Group("社交人情", "groups", EXPENSE, 120, 0xFFEC4899L, "人情社交", children = listOf(
            Child("红包礼金", "card_giftcard"),
            Child("赠送礼物", "redeem", "送礼请客"),
            Child("孝敬长辈", "elderly"),
            Child("恋爱约会", "favorite")
        )),
        Group("宠物生活", "pets", EXPENSE, 130, 0xFFD97706L, children = listOf(
            Child("宠物口粮", "pet_food", "宠物食品"),
            Child("宠物用品", "pet_supplies"),
            Child("宠物医疗", "healing")
        )),
        Group("亲子育儿", "stroller", EXPENSE, 140, 0xFFF59E0BL, children = listOf(
            Child("奶粉辅食", "child_care"),
            Child("童装玩具", "toys"),
            Child("早教托育", "early_edu", "早教培训")
        )),
        Group("金融保险", "assured_workload", EXPENSE, 150, 0xFF64748BL, children = listOf(
            Child("手续费", "currency_exchange", "汇损手续费"),
            Child("商业保险", "verified_user"),
            Child("利息罚息", "percent"),
            Child("投资亏损", "trending_down")
        )),
        Group("其他支出", "more_horiz", EXPENSE, 160, 0xFF475569L, children = listOf(
            Child("公益捐赠", "volunteer_activism"),
            Child("意外损失", "priority_high", "意外丢失")
        )),
        Group("工作薪酬", "work", INCOME, 10, 0xFF16A34AL, "工资薪金", children = listOf(
            Child("基本工资", "payments"),
            Child("加班费", "schedule", "加班津贴")
        )),
        Group("奖金福利", "star", INCOME, 20, 0xFF15803DL, "奖金补贴", children = listOf(
            Child("绩效奖金", "bar_chart"),
            Child("工作补贴", "commute_allowance", "餐补交通补"),
            Child("节日福利", "cake"),
            Child("年终奖", "emoji_events", previousParent = "工作薪酬", previousOrder = 13)
        )),
        Group("理财收益", "trending_up", INCOME, 30, 0xFF0D9488L, "投资理财", children = listOf(
            Child("股票基金", "candlestick_chart", "基金股票"),
            Child("银行利息", "savings"),
            Child("分红收益", "pie_chart"),
            Child("外汇收益", "monetization_on")
        )),
        Group("报销退款", "replay", INCOME, 40, 0xFF0284C7L, children = listOf(
            Child("费用报销", "receipt_long", "公司报销"),
            Child("购物退款", "refund_parcel"),
            Child("保险理赔", "request_quote")
        )),
        Group("兼职副业", "business_center", INCOME, 50, 0xFF2563EBL, children = listOf(
            Child("兼职接单", "desktop_windows", "外包私活"),
            Child("创作收入", "mic", "自媒体稿费")
        )),
        Group("人情礼金", "card_membership", INCOME, 60, 0xFFDB2777L, children = listOf(
            Child("收到红包", "chat", "微信红包"),
            Child("收到礼金", "handshake", "礼金往来")
        )),
        Group("经营收入", "storefront", INCOME, 70, 0xFFEA580CL, "经营所得", children = listOf(
            Child("门店营收", "point_of_sale"),
            Child("租金收入", "corporate_fare")
        )),
        Group("补贴退税", "account_balance", INCOME, 80, 0xFF006874L, "政策补贴", children = listOf(
            Child("公积金", "badge", "公积金提取"),
            Child("个税退税", "calculate"),
            Child("消费补贴", "local_offer")
        )),
        Group("其他收入", "attach_money", INCOME, 90, 0xFF475569L, children = listOf(
            Child("闲置转卖", "sell", "二手闲置", previousParent = "兼职副业", previousOrder = 53)
        ))
    )

    // 标签名也保存在流水正文中，升级图标和分组时保留其原文。
    class Tag(
        val name: String,
        val icon: String,
        val colorHex: Long,
        val sortOrder: Int,
        val groupName: String,
        val previousGroup: String,
        vararg val keywords: String
    )

    val tags = listOf(
        Tag("通勤", "tag_commute", 0xFF0369A1L, 70, "使用场景", "场景行程", "地铁", "公交", "早晚高峰"),
        Tag("差旅", "tag_businesstrip", 0xFF2563EBL, 80, "使用场景", "场景行程", "出差", "商旅", "报销单"),
        Tag("旅行", "tag_travel", 0xFF0F766EL, 90, "使用场景", "场景行程", "旅游", "度假", "游玩", "打卡"),
        Tag("装修", "tag_renovation", 0xFF0D9488L, 210, "使用场景", "对象账务", "家装", "硬装", "软装", "改造"),
        Tag("自己", "tag_self", 0xFF2AA876L, 160, "消费对象", "对象账务", "个人", "私用"),
        Tag("家人", "tag_family", 0xFFEA580CL, 170, "消费对象", "对象账务", "父母", "家里", "家庭", "父母家"),
        Tag("伴侣", "tag_partner", 0xFFEC4899L, 180, "消费对象", "对象账务", "对象", "恋爱", "纪念日", "约会"),
        Tag("刚需", "tag_essential", 0xFF16A34AL, 110, "消费特点", "消费属性", "日常", "必需", "固定"),
        Tag("大促囤货", "tag_stockup", 0xFF9333EAL, 100, "消费特点", "场景行程", "囤货", "大促", "双11", "双十一", "618"),
        Tag("优惠立减", "tag_discount", 0xFF15803DL, 130, "消费特点", "消费属性", "立减", "优惠", "满减", "神券", "折扣", "返现"),
        Tag("冲动消费", "tag_impulse", 0xFFE11D48L, 140, "消费特点", "消费属性", "冲动", "种草", "剁手", "氪金"),
        Tag("大额", "tag_large", 0xFFDC2626L, 150, "消费特点", "消费属性", "贵重", "重磅"),
        Tag("AA", "tag_aa", 0xFF0284C7L, 190, "结算与税务", "对象账务", "均摊", "平摊", "分摊"),
        Tag("分期", "tag_installment", 0xFF64748BL, 120, "结算与税务", "消费属性", "白条", "花呗", "月供", "免息"),
        Tag("可抵税", "tag_taxdeduct", 0xFF4F46E5L, 200, "结算与税务", "对象账务", "抵税", "退税", "发票", "专项扣除"),
        Tag("线下", "tag_offline", 0xFF0D9488L, 50, "渠道平台", "渠道平台", "门店", "实体", "堂食"),
        Tag("跨境", "tag_crossborder", 0xFF4F46E5L, 60, "渠道平台", "渠道平台", "海淘", "免税", "进口", "关税"),
        Tag("淘宝", "tag_taobao", 0xFFD97706L, 20, "渠道平台", "渠道平台", "天猫", "闲鱼"),
        Tag("京东", "tag_jd", 0xFFDC2626L, 30, "渠道平台", "渠道平台", "京喜"),
        Tag("拼多多", "tag_pdd", 0xFFE11D48L, 10, "渠道平台", "渠道平台", "拼单", "百亿补贴"),
        Tag("美团", "tag_meituan", 0xFFF59E0BL, 40, "渠道平台", "渠道平台", "大众点评", "美团外卖", "闪购"),
        Tag("饿了么", "tag_ele", 0xFF0284C7L, 41, "渠道平台", "渠道平台", "拉扎斯", "ele.me"),
        Tag("抖音", "tag_douyin", 0xFF475569L, 42, "渠道平台", "渠道平台", "抖音商城", "douyin"),
        Tag("小红书", "tag_xhs", 0xFFE11D48L, 43, "渠道平台", "渠道平台", "xiaohongshu", "xhs"),
        Tag("得物", "tag_dewu", 0xFF0D9488L, 44, "渠道平台", "渠道平台", "识装", "duapp"),
        Tag("唯品会", "tag_vipshop", 0xFFDB2777L, 45, "渠道平台", "渠道平台", "唯品", "vipshop"),
        Tag("盒马", "tag_hema", 0xFF0284C7L, 46, "渠道平台", "渠道平台", "盒马鲜生", "freshippo"),
        Tag("山姆", "tag_sams", 0xFF1D4ED8L, 47, "渠道平台", "渠道平台", "山姆会员", "samsclub", "sam's club")
    )

    val tagGroups = tags.groupBy { it.groupName }
    val tagByName = tags.associateBy { it.name.lowercase() }

    // 两级分类共享同一份名称及图标索引，避免识别、样式推荐和选择器各维护一份词表。
    private val currentByOld = buildMap<Pair<String, String>, String> {
        for (group in categories) {
            group.previousName?.let { put(it.uppercase() to group.type, group.name) }
            for (child in group.children) {
                child.previousName?.let { put(it.uppercase() to group.type, child.name) }
            }
        }
    }
    private val oldByCurrent = currentByOld.entries.associate { (old, name) ->
        (name to old.second) to old.first
    }
    private val styles = buildMap<String, Pair<String, Long>> {
        for (group in categories) {
            put(group.name.lowercase(), group.icon to group.colorHex)
            group.previousName?.let { put(it.lowercase(), group.icon to group.colorHex) }
            for (child in group.children) {
                put(child.name.lowercase(), child.icon to group.colorHex)
                child.previousName?.let { put(it.lowercase(), child.icon to group.colorHex) }
            }
        }
    }

    private val categoryKeyByLower = buildMap<Pair<String, String>, String> {
        for (group in categories) {
            val upperType = group.type.uppercase(Locale.ROOT)
            val groupCanonicalKey = "$upperType::${group.name}"
            put(group.name.lowercase(Locale.ROOT) to upperType, groupCanonicalKey)
            group.previousName?.let { put(it.lowercase(Locale.ROOT) to upperType, groupCanonicalKey) }
            for (child in group.children) {
                val childCanonicalKey = "$upperType::${child.name}"
                put(child.name.lowercase(Locale.ROOT) to upperType, childCanonicalKey)
                child.previousName?.let { put(it.lowercase(Locale.ROOT) to upperType, childCanonicalKey) }
            }
        }
    }

    fun presetCategoryKey(name: String, type: String): String? =
        categoryKeyByLower[name.trim().lowercase(Locale.ROOT) to type.trim().uppercase(Locale.ROOT)]

    fun presetTagKey(name: String): String? =
        tagByName[name.trim().lowercase(Locale.ROOT)]?.name

    fun categoryStyle(name: String): Pair<String, Long>? = styles[name.trim().lowercase()]

    fun canonicalName(name: String, type: String): String = currentByOld[name.trim().uppercase() to type] ?: name

    fun previousName(name: String, type: String): String? = oldByCurrent[name.trim().uppercase() to type]

    fun alternateName(name: String, type: String): String? = currentByOld[name.trim().uppercase() to type] ?: previousName(name, type)

    fun movedParent(parentName: String, childName: String, type: String): String? {
        val parent = canonicalName(parentName, type)
        val child = canonicalName(childName, type)
        return categories.firstOrNull { group ->
            group.type == type && group.children.any { it.previousParent == parent && it.name == child }
        }?.name
    }

    fun matches(category: CategoryEntity, query: String): Boolean =
        category.name.contains(query, ignoreCase = true) || matchesAlias(category, query)

    fun matchesAlias(category: CategoryEntity, query: String): Boolean = category.isSystem &&
        alternateName(category.name, category.type)?.contains(query, ignoreCase = true) == true
}
