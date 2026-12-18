import Foundation

/// 默认账本、账户及分类和标签的兼容升级。图标键沿用跨端备份中的名称。
public enum DefaultSeedData {

    // MARK: - Material Icon -> iOS 16+ SF Symbol Mapping

    private static let iconSymbolMap: [String: String] = [
        // 1. 餐饮美食 (9 内置唯一 + 扩展)
        "restaurant": "fork.knife",
        "ramen_dining": "takeoutbag.and.cup.and.straw.fill",
        "breakfast_egg": "sun.horizon.fill",
        "lunch_bento": "fork.knife.circle",
        "dinner_bowl": "moon.stars.fill",
        "snack_bag": "popcorn.fill",
        "delivery_dining": "scooter",
        "local_cafe": "cup.and.saucer.fill",
        "bakery_dining": "birthday.cake.fill",
        "local_grocery_store": "carrot.fill",
        "kitchen": "frying.pan.fill",
        "local_bar": "wineglass.fill",
        "emoji_food_beverage": "mug.fill",
        "lunch_dining": "fork.knife",
        "dinner_dining": "fork.knife.circle",
        "rice_bowl": "takeoutbag.and.cup.and.straw",
        "brunch_dining": "sun.and.horizon.fill",
        "fastfood": "fork.knife.circle.fill",
        "takeout_dining": "bag.circle",
        "bento": "square.grid.2x2",
        "coffee": "cup.and.saucer",
        "free_breakfast": "sunrise.fill",
        "breakfast_dining": "sun.max.fill",
        "cake": "gift.circle.fill",
        "cookie": "circle.dotted",
        "icecream": "snowflake",
        "soup_kitchen": "flame.fill",
        "wine_bar": "wineglass",
        "sports_bar": "sportscourt.fill",
        "liquor": "drop.triangle.fill",
        "tapas": "circle.grid.3x3.fill",
        "local_pizza": "triangle.fill",
        "egg_alt": "oval.fill",
        "outdoor_grill": "flame.circle.fill",

        // 2. 交通出行 (8 内置唯一 + 扩展)
        "directions_car": "car.fill",
        "subway": "tram.fill",
        "local_taxi": "car.2.fill",
        "pedal_bike": "bicycle",
        "train": "train.side.front.car",
        "local_gas_station": "fuelpump.fill",
        "local_parking": "parkingsign.circle.fill",
        "local_car_wash": "wrench.and.screwdriver.fill",
        "directions_bus": "bus.fill",
        "electric_car": "bolt.car.fill",
        "tram": "tram.circle.fill",
        "two_wheeler": "bicycle.circle.fill",
        "electric_scooter": "scooter",
        "directions_boat": "ferry.fill",
        "ev_station": "ev.charger.fill",
        "toll": "road.lanes",
        "build": "wrench.fill",

        // 3. 日用购物与快递 (5 内置唯一 + 扩展)
        "shopping_bag": "bag.fill",
        "local_mall": "cube.box.fill",
        "shopping_cart": "cart.fill",
        "weekend": "sofa.fill",
        "local_shipping": "shippingbox.fill",
        "add_shopping_cart": "cart.badge.plus",
        "store": "house.and.flag.fill",
        "storefront": "storefront.fill",
        "local_convenience_store": "building.fill",
        "inventory_2": "archivebox.fill",
        "qr_code_scanner": "qrcode.viewfinder",
        "shopping_basket": "basket.fill",

        // 4. 服饰美容 (5 内置唯一 + 扩展)
        "style": "wand.and.stars",
        "checkroom": "tshirt.fill",
        "sport_shoe": "figure.run",
        "face_retouching_natural": "sparkles",
        "personal_care": "shower.fill",
        "content_cut": "scissors",
        "diamond": "diamond.fill",
        "wrist_watch": "applewatch",
        "watch": "applewatch",
        "dry_cleaning": "washer.fill",
        "iron": "sparkles.rectangle.stack.fill",
        "auto_fix_high": "wand.and.rays",
        "filter_vintage": "camera.macro",
        "brush": "paintbrush.fill",
        "spa": "leaf.circle.fill",

        // 5. 数码家电 (4 内置唯一 + 扩展)
        "devices": "laptopcomputer.and.iphone",
        "smartphone_dev": "iphone",
        "laptop_mac": "laptopcomputer",
        "headphones": "headphones",
        "tv": "tv.fill",
        "appliance_washer": "washer.fill",
        "server_rack": "server.rack",
        "desktop_windows": "desktopcomputer",
        "tablet_mac": "ipad",
        "keyboard": "keyboard.fill",
        "speaker": "hifispeaker.fill",
        "print": "printer.fill",
        "camera_alt": "camera.fill",
        "phone_android": "iphone",
        "smartphone": "iphone.gen3",
        "sim_card": "simcard.fill",
        "router": "wifi.router.fill",

        // 6. 居家物业 (6 内置唯一 + 扩展)
        "home": "house.fill",
        "cottage": "key.fill",
        "house_contract": "doc.richtext.fill",
        "property_fee": "building.fill",
        "household_lamp": "lamp.desk.fill",
        "bolt": "bolt.fill",
        "electric_plug": "powerplug.fill",
        "handyman": "hammer.fill",
        "wifi": "wifi",
        "cleaning_services": "bubbles.and.sparkles.fill",
        "chair": "chair.lounge.fill",
        "bed": "bed.double.circle.fill",
        "water_drop": "drop.circle.fill",
        "lightbulb": "lightbulb.fill",
        "local_laundry_service": "washer",
        "yard": "leaf.fill",
        "bathtub": "bathtub.fill",
        "ac_unit": "snowflake.circle.fill",
        "propane_tank": "flame.fill",
        "local_fire_department": "flame.fill",
        "local_florist": "camera.macro.circle.fill",

        // 7. 数字订阅 (5 内置唯一 + 扩展)
        "subscriptions": "repeat.circle.fill",
        "cloud_done": "icloud.fill",
        "smart_toy": "cpu.fill",
        "music_note": "music.note",
        "sports_esports": "gamecontroller.fill",
        "virtual_recharge": "bolt.circle.fill",

        // 8. 休闲娱乐 (5 内置唯一 + 扩展)
        "theater_comedy": "theatermasks.fill",
        "movie": "film.fill",
        "celebration": "party.popper.fill",
        "fitness_center": "dumbbell.fill",
        "forest": "tree.fill",
        "sports_soccer": "soccerball",
        "self_improvement": "figure.mind.and.body",
        "beach_access": "beach.umbrella.fill",
        "mic": "mic.fill",
        "sports_basketball": "basketball.fill",
        "sports_tennis": "tennis.racket",
        "pool": "figure.pool.swim",
        "hiking": "figure.hiking",
        "park": "tree.circle.fill",
        "nightlife": "moon.stars.fill",

        // 9. 医疗健康 (5 内置唯一 + 扩展)
        "medical_services": "cross.case.fill",
        "local_hospital": "cross.circle.fill",
        "medication": "pills.fill",
        "monitor_heart": "stethoscope",
        "health_and_safety": "heart.text.square.fill",
        "local_pharmacy": "cross.vial.fill",
        "vaccines": "syringe.fill",
        "healing": "bandage.fill",
        "bloodtype": "drop.fill",
        "psychology": "brain.head.profile",
        "visibility": "eye.fill",

        // 10. 差旅住宿 (5 内置唯一 + 扩展)
        "explore": "safari.fill",
        "flight": "airplane",
        "airplane_ticket": "airplane.circle.fill",
        "hotel": "bed.double.fill",
        "confirmation_number": "ticket.fill",
        "backpack": "bag.circle.fill",
        "luggage": "suitcase.fill",
        "map": "map.fill",

        // 11. 学习成长 (5 内置唯一 + 扩展)
        "school": "graduationcap.fill",
        "book": "book.fill",
        "menu_course": "studentdesk",
        "science": "studentdesk",
        "edit_note": "pencil.and.list.clipboard",
        "stationery": "pencil.and.ruler.fill",
        "office_folder": "folder.fill",
        "palette": "pencil.and.ruler.fill",
        "menu_book": "book.closed.fill",

        // 12. 人情社交 (5 内置唯一 + 扩展)
        "groups": "person.3.fill",
        "card_giftcard": "envelope.fill",
        "redeem": "gift.fill",
        "elderly": "heart.circle.fill",
        "favorite": "heart.fill",
        "volunteer_activism": "hands.sparkles.fill",
        "handshake": "person.2.fill",
        "family_restroom": "house.circle.fill",

        // 13. 宠物生活 & 14. 亲子育儿 (8 内置唯一 + 扩展)
        "pets": "pawprint.fill",
        "pet_food": "fish.fill",
        "set_meal": "fish.fill",
        "pet_supplies": "tennisball.fill",
        "stroller": "figure.and.child.holdinghands",
        "child_care": "drop.fill",
        "toys": "puzzlepiece.fill",
        "baby_rattle": "teddybear.fill",
        "early_edu": "abc",
        "translate": "abc",

        // 15. 金融保险 & 16. 其他支出 (8 内置唯一)
        "assured_workload": "building.columns.circle.fill",
        "currency_exchange": "arrow.triangle.2.circlepath.circle.fill",
        "verified_user": "checkmark.shield.fill",
        "percent": "percent",
        "trending_down": "chart.line.downtrend.xyaxis",
        "more_horiz": "ellipsis.circle.fill",
        "priority_high": "exclamationmark.triangle.fill",

        // 17-25. 收入全大类与二级 (32 内置唯一 + 扩展)
        "work": "briefcase.fill",
        "payments": "banknote.fill",
        "schedule": "clock.fill",
        "emoji_events": "trophy.fill",
        "star": "star.circle.fill",
        "bar_chart": "chart.bar.fill",
        "trending_up": "chart.line.uptrend.xyaxis",
        "show_chart": "waveform.path.ecg",
        "multiline_chart": "chart.line.uptrend.xyaxis.circle.fill",
        "candlestick_chart": "chart.xyaxis.line",
        "savings": "dollarsign.square.fill",
        "pie_chart": "chart.pie.fill",
        "monetization_on": "eurosign.circle.fill",
        "replay": "arrow.uturn.backward.circle.fill",
        "receipt_long": "doc.text.fill",
        "refund_parcel": "arrow.uturn.left.square.fill",
        "local_post_office": "arrow.counterclockwise.circle.fill",
        "request_quote": "doc.plaintext.fill",
        "commute_allowance": "creditcard.circle.fill",
        "business_center": "case.fill",
        "sell": "tag.fill",
        "card_membership": "giftcard.fill",
        "chat": "message.fill",
        "point_of_sale": "qrcode",
        "corporate_fare": "building.2.fill",
        "account_balance": "building.columns.fill",
        "badge": "person.text.rectangle.fill",
        "calculate": "plus.forwardslash.minus",
        "local_offer": "rosette",
        "attach_money": "dollarsign.circle.fill",
        "category": "square.grid.2x2.fill",
        "label": "tag.square.fill",

        // 预置标签专属图标（28 个，与全量 115 预置分类 SF Symbols 零重叠）
        "tag_pdd": "flame.circle.fill",
        "tag_taobao": "bag.badge.plus",
        "tag_jd": "shippingbox.circle.fill",
        "tag_meituan": "fork.knife.circle.fill",
        "tag_ele": "bicycle.circle",
        "tag_eleme": "bicycle.circle",
        "tag_douyin": "play.rectangle.fill",
        "tag_xhs": "text.book.closed.fill",
        "tag_dewu": "seal.fill",
        "tag_vipshop": "star.square.fill",
        "tag_hema": "fish.circle.fill",
        "tag_sams": "cart.circle.fill",
        "tag_offline": "mappin.and.ellipse",
        "tag_crossborder": "globe.asia.australia.fill",
        "tag_commute": "tram.circle.fill",
        "tag_businesstrip": "suitcase.rolling.fill",
        "tag_travel": "camera.circle.fill",
        "tag_stockup": "cart.fill.badge.plus",
        "tag_essential": "checkmark.seal.fill",
        "tag_installment": "calendar.badge.clock",
        "tag_discount": "tag.circle.fill",
        "tag_impulse": "bolt.heart.fill",
        "tag_large": "crown.fill",
        "tag_self": "person.crop.circle.fill",
        "tag_family": "figure.2.and.child.holdinghands",
        "tag_partner": "heart.rectangle.fill",
        "tag_aa": "equal.circle.fill",
        "tag_taxdeduct": "doc.badge.gearshape.fill",
        "tag_renovation": "paintbrush.fill",

        // 账户 & 标签扩展图标
        "wallet": "wallet.pass.fill",
        "account_balance_wallet": "wallet.pass.fill",
        "credit_card": "creditcard.fill",
        "credit_score": "creditcard.circle.fill",
        "add_card": "plus.rectangle.fill",
        "local_atm": "banknote",
        "euro": "eurosign.circle.fill",
        "currency_pound": "sterlingsign.circle.fill",
        "currency_yen": "yensign.circle.fill",
        "currency_bitcoin": "bitcoinsign.circle.fill",
        "loyalty": "tag.circle.fill",
        "public": "globe",
        "verified": "checkmark.seal.fill",
        "person": "person.fill",
        "today": "calendar.circle.fill",
        "event_repeat": "repeat",
        "flag": "flag.fill",
        "bookmark": "bookmark.fill",
        "push_pin": "pin.fill",
        "check_circle": "checkmark.circle.fill",
        "auto_awesome": "sparkles.square.filled.on.square"
    ]

    /// 将 Android/跨端图标标识映射为 iOS 16+ 原生 SF Symbol 名称。
    public static func sfSymbol(for iconKey: String) -> String {
        let trimmed = iconKey.trimmingCharacters(in: .whitespacesAndNewlines)
        if trimmed.isEmpty { return "square.grid.2x2.fill" }
        if let mapped = iconSymbolMap[trimmed.lowercased()] {
            return mapped
        }
        // 若本身已经是 SF Symbol 风格（含点号），直接透传
        if trimmed.contains(".") {
            return trimmed
        }
        return "square.grid.2x2.fill"
    }

    // MARK: - Legacy catalog migration

    private static let removedDuplicateSystemCategories: Set<String> = [
        "\(TransactionType.EXPENSE)::其他杂项"
    ]

    private static let removedDuplicateSystemTags: Set<String> = [
        "外卖", "网购", "聚餐", "宠物", "请客", "公司报销", "定期订阅"
    ]

    private static let legacyCategoryIcons: [String: Set<String>] = [
        "\(TransactionType.EXPENSE)::三餐外食": ["lunch_dining"],
        "\(TransactionType.EXPENSE)::烟酒茶叶": ["coffee"],
        "\(TransactionType.EXPENSE)::车辆养护": ["build"],
        "\(TransactionType.EXPENSE)::家居日用": ["store"],
        "\(TransactionType.EXPENSE)::服饰美妆": ["checkroom"],
        "\(TransactionType.EXPENSE)::房租房贷": ["home"],
        "\(TransactionType.EXPENSE)::物业维修": ["build"],
        "\(TransactionType.EXPENSE)::休闲娱乐": ["sports_esports"],
        "\(TransactionType.EXPENSE)::体检口腔": ["medical_services"],
        "\(TransactionType.EXPENSE)::旅行住宿": ["flight"],
        "\(TransactionType.EXPENSE)::景点门票": ["luggage"],
        "\(TransactionType.EXPENSE)::纪念品": ["redeem"],
        "\(TransactionType.EXPENSE)::课程培训": ["school", "science"],
        "\(TransactionType.EXPENSE)::文具办公": ["menu_book", "palette"],
        "\(TransactionType.EXPENSE)::社交人情": ["favorite"],
        "\(TransactionType.EXPENSE)::孝敬长辈": ["volunteer_activism"],
        "\(TransactionType.EXPENSE)::宠物口粮": ["pets", "set_meal"],
        "\(TransactionType.EXPENSE)::宠物用品": ["shopping_basket"],
        "\(TransactionType.EXPENSE)::宠物医疗": ["local_hospital"],
        "\(TransactionType.EXPENSE)::亲子育儿": ["child_care"],
        "\(TransactionType.EXPENSE)::童装玩具": ["redeem"],
        "\(TransactionType.EXPENSE)::早教托育": ["school", "translate"],
        "\(TransactionType.EXPENSE)::金融保险": ["currency_exchange"],
        "\(TransactionType.EXPENSE)::商业保险": ["health_and_safety"],
        "\(TransactionType.INCOME)::加班费": ["work"],
        "\(TransactionType.INCOME)::年终奖": ["card_giftcard"],
        "\(TransactionType.INCOME)::奖金福利": ["card_giftcard"],
        "\(TransactionType.INCOME)::绩效奖金": ["trending_up"],
        "\(TransactionType.INCOME)::工作补贴": ["directions_bus"],
        "\(TransactionType.INCOME)::节日福利": ["redeem"],
        "\(TransactionType.INCOME)::股票基金": ["trending_up"],
        "\(TransactionType.INCOME)::分红收益": ["attach_money"],
        "\(TransactionType.INCOME)::外汇收益": ["currency_exchange"],
        "\(TransactionType.INCOME)::购物退款": ["replay", "local_post_office"],
        "\(TransactionType.INCOME)::保险理赔": ["health_and_safety"],
        "\(TransactionType.INCOME)::兼职副业": ["laptop_mac"],
        "\(TransactionType.INCOME)::兼职接单": ["laptop_mac"],
        "\(TransactionType.INCOME)::创作收入": ["edit_note"],
        "\(TransactionType.INCOME)::人情礼金": ["redeem"],
        "\(TransactionType.INCOME)::收到红包": ["card_giftcard"],
        "\(TransactionType.INCOME)::门店营收": ["storefront"],
        "\(TransactionType.INCOME)::租金收入": ["home"],
        "\(TransactionType.INCOME)::公积金": ["account_balance"],
        "\(TransactionType.INCOME)::个税退税": ["receipt_long"]
    ]

    private static let legacyTagIcons: [String: Set<String>] = [
        "拼多多": ["loyalty"],
        "淘宝": ["shopping_bag"],
        "京东": ["local_shipping"],
        "美团": ["fastfood"],
        "饿了么": ["tag_eleme", "tag_meituan", "delivery_dining"],
        "抖音": ["music_note"],
        "小红书": ["book"],
        "得物": ["sport_shoe"],
        "唯品会": ["style"],
        "盒马": ["local_grocery_store"],
        "山姆": ["loyalty"],
        "线下": ["storefront"],
        "跨境": ["public"],
        "通勤": ["subway"],
        "差旅": ["luggage"],
        "旅行": ["flight"],
        "大促囤货": ["shopping_basket", "add_shopping_cart"],
        "刚需": ["verified"],
        "分期": ["credit_card"],
        "优惠立减": ["local_offer"],
        "冲动消费": ["bolt"],
        "大额": ["diamond"],
        "自己": ["person"],
        "家人": ["home", "family_restroom"],
        "伴侣": ["favorite"],
        "AA": ["groups"],
        "可抵税": ["calculate"],
        "装修": ["build", "handyman"]
    ]

    private static let synonymImportedParentMap: [String: String] = [
        "\(TransactionType.EXPENSE)::出行交通": "交通出行",
        "\(TransactionType.EXPENSE)::交通": "交通出行",
        "\(TransactionType.EXPENSE)::购物消费": "日用购物",
        "\(TransactionType.EXPENSE)::购物": "日用购物",
        "\(TransactionType.EXPENSE)::食品餐饮": "餐饮美食",
        "\(TransactionType.EXPENSE)::餐饮": "餐饮美食",
        "\(TransactionType.EXPENSE)::饮食": "餐饮美食",
        "\(TransactionType.EXPENSE)::居家生活": "居家缴费",
        "\(TransactionType.EXPENSE)::居家": "居家缴费",
        "\(TransactionType.EXPENSE)::住房物业": "居家缴费",
        "\(TransactionType.EXPENSE)::通讯物流": "居家缴费",
        "\(TransactionType.EXPENSE)::送礼人情": "社交人情",
        "\(TransactionType.EXPENSE)::人情往来": "社交人情",
        "\(TransactionType.EXPENSE)::人情": "社交人情",
        "\(TransactionType.EXPENSE)::健康医疗": "医疗健康",
        "\(TransactionType.EXPENSE)::医疗": "医疗健康",
        "\(TransactionType.EXPENSE)::衣饰美容": "服饰美妆",
        "\(TransactionType.EXPENSE)::服装美容": "服饰美妆",
        "\(TransactionType.EXPENSE)::服饰": "服饰美妆",
        "\(TransactionType.EXPENSE)::数码电器": "数码家电",
        "\(TransactionType.EXPENSE)::娱乐休闲": "休闲娱乐",
        "\(TransactionType.EXPENSE)::文教娱乐": "休闲娱乐",
        "\(TransactionType.EXPENSE)::娱乐": "休闲娱乐",
        "\(TransactionType.EXPENSE)::学习进修": "学习办公",
        "\(TransactionType.EXPENSE)::教育学习": "学习办公",
        "\(TransactionType.EXPENSE)::学习": "学习办公",
        "\(TransactionType.EXPENSE)::旅行出差": "旅行住宿",
        "\(TransactionType.EXPENSE)::旅游度假": "旅行住宿",
        "\(TransactionType.EXPENSE)::旅游": "旅行住宿",
        "\(TransactionType.EXPENSE)::宠物": "宠物生活",
        "\(TransactionType.EXPENSE)::母婴亲子": "亲子育儿",
        "\(TransactionType.EXPENSE)::育儿": "亲子育儿",
        "\(TransactionType.EXPENSE)::金融理财": "金融保险",
        "\(TransactionType.EXPENSE)::其他": "其他支出",
        "\(TransactionType.EXPENSE)::其它": "其他支出",
        "\(TransactionType.EXPENSE)::其它支出": "其他支出",
        "\(TransactionType.EXPENSE)::未分类": "其他支出",
        "\(TransactionType.INCOME)::职业收入": "工作薪酬",
        "\(TransactionType.INCOME)::薪资收入": "工作薪酬",
        "\(TransactionType.INCOME)::工资收入": "工作薪酬",
        "\(TransactionType.INCOME)::工资": "工作薪酬",
        "\(TransactionType.INCOME)::理财收入": "理财收益",
        "\(TransactionType.INCOME)::投资收益": "理财收益",
        "\(TransactionType.INCOME)::理财": "理财收益",
        "\(TransactionType.INCOME)::兼职收入": "兼职副业",
        "\(TransactionType.INCOME)::副业收入": "兼职副业",
        "\(TransactionType.INCOME)::人情往来": "人情礼金",
        "\(TransactionType.INCOME)::礼金人情": "人情礼金",
        "\(TransactionType.INCOME)::生意经营": "经营收入",
        "\(TransactionType.INCOME)::营业收入": "经营收入",
        "\(TransactionType.INCOME)::其他": "其他收入",
        "\(TransactionType.INCOME)::其它": "其他收入",
        "\(TransactionType.INCOME)::其它收入": "其他收入",
        "\(TransactionType.INCOME)::未分类": "其他收入"
    ]

    private static let legacyMisinferredImportedIcons: [String: Set<String>] = [
        "母婴玩具": ["shopping_basket", "pets"],
        "电费": ["bolt"],
        "水费": ["bolt"],
        "燃气费": ["bolt"],
        "服务器": ["smart_toy"],
        "虚拟充值": ["sports_esports"],
        "早餐": ["ramen_dining"],
        "午餐": ["ramen_dining"],
        "晚餐": ["ramen_dining"],
        "休闲零食": ["bakery_dining"],
        "办公用品": ["palette"],
        "配饰腕表": ["diamond"],
        "手机数码": ["laptop_mac"],
        "日常家居": ["weekend"],
        "房租还贷": ["cottage"],
        "物业费": ["handyman"]
    ]

    private static let categoryRepairFallbackIcons: [String] = [
        "breakfast_egg", "lunch_bento", "dinner_bowl", "snack_bag",
        "electric_plug", "water_drop", "propane_tank", "property_fee",
        "house_contract", "smartphone_dev", "appliance_washer", "wrist_watch",
        "server_rack", "virtual_recharge", "personal_care", "sport_shoe",
        "baby_rattle", "office_folder", "household_lamp", "directions_bus",
        "fastfood", "luggage", "camera_alt", "self_improvement",
        "psychology", "visibility", "qr_code_scanner", "account_balance_wallet",
        "credit_card"
    ]

    public static func canonicalImportedParentName(name: String, type: String) -> String? {
        let cleanName = name.trimmingCharacters(in: .whitespacesAndNewlines)
        let cleanType = type.trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
        return synonymImportedParentMap["\(cleanType)::\(cleanName)"]
            ?? PresetCatalog.categories.first { $0.type == cleanType && $0.previousName == cleanName }?.name
    }

    public static func pickDistinctImportedCategoryIcon(
        name: String,
        parentIcon: String,
        siblingUsedIcons: Set<String>
    ) -> String {
        var blocked = Set(
            siblingUsedIcons
                .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
                .filter { !$0.isEmpty }
        )
        let cleanParent = parentIcon.trimmingCharacters(in: .whitespacesAndNewlines)
        if !cleanParent.isEmpty {
            blocked.insert(cleanParent)
        }
        blocked.insert("category")

        let candidates = IOSRecordUsageRanker.suggestCategoryIconCandidates(name: name)
            .filter { !$0.hasPrefix("tag_") }
        if let firstUnused = candidates.first(where: { !blocked.contains($0) }) {
            return firstUnused
        }
        if let firstFallback = categoryRepairFallbackIcons.first(where: { !blocked.contains($0) }) {
            return firstFallback
        }
        if let firstCandidate = candidates.first, !firstCandidate.isEmpty {
            return firstCandidate
        }
        return categoryRepairFallbackIcons.first ?? "more_horiz"
    }

    // MARK: - Builders

    public static func makeDefaultLedgers(nowMillis: Int64 = currentEpochMillis()) -> [LedgerDto] {
        [
            LedgerDto(
                id: 1,
                name: "默认账本",
                currencyCode: CurrencyCatalog.defaultBaseCurrency,
                icon: "menu_book",
                colorHex: 0xFF2AA876,
                sortOrder: 0,
                archived: false,
                createdAt: nowMillis
            )
        ]
    }

    public static func makeDefaultCategories() -> [CategoryDto] {
        var categories: [CategoryDto] = []
        _ = seedCategories(into: &categories)
        return categories
    }

    private static func normalizeDismissedCategoryKeys(_ keys: Set<String>) -> Set<String> {
        var result: Set<String> = []
        for raw in keys {
            let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
            guard !trimmed.isEmpty else { continue }
            if let range = trimmed.range(of: "::") {
                let typePart = trimmed[..<range.lowerBound].trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
                let namePart = trimmed[range.upperBound...].trimmingCharacters(in: .whitespacesAndNewlines)
                if !typePart.isEmpty && !namePart.isEmpty {
                    result.insert("\(typePart)::\(namePart)")
                }
            } else {
                result.insert(trimmed)
            }
        }
        return result
    }

    /// 按升级前的名称判断换组。这让下次同步能够保留用户手动调回的父级和排序。
    private static func seedCategories(
        into categories: inout [CategoryDto],
        dismissedCategoryKeys: Set<String> = []
    ) -> Int {
        let normalizedDismissed = normalizeDismissedCategoryKeys(dismissedCategoryKeys)
        let original = categories
        let roots = original.filter { $0.parentId == nil }
        let rootsById = Dictionary(roots.map { ($0.id, $0) }, uniquingKeysWith: { first, _ in first })
        let occupied = Set(original.map { "\($0.type)::\($0.name)" })
        var indexByKey: [String: Int] = [:]
        for (index, row) in original.enumerated() {
            let name = PresetCatalog.canonicalName(row.name, type: row.type)
            let key = "\(row.type)::\(name)"
            // 自建同名分类和旧系统分类都有可能已被引用，分别保留两者的 ID。
            if row.isSystem, name == row.name || !occupied.contains(key) {
                let renamed = name != row.name
                if renamed { categories[index].name = name }
                let replaceIcon = row.icon.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
                    || (renamed && row.icon == "category") || legacyCategoryIcons[key]?.contains(row.icon) == true
                if replaceIcon, PresetCatalog.categoryType(name: name) == row.type,
                   let style = PresetCatalog.categoryStyle(name: name) {
                    categories[index].icon = style.icon
                }
            }
            let actualKey = "\(row.type)::\(categories[index].name)"
            if row.isSystem || indexByKey[actualKey] == nil { indexByKey[actualKey] = index }
        }

        var nextId = (categories.map(\.id).max() ?? 0) + 1
        for group in PresetCatalog.categories {
            // 只允许一级分类成为父级，避免误用名称恰好相同的自建子类。
            let candidates = roots.filter { $0.type == group.type }
            let parent: CategoryDto
            if let existing = candidates.first(where: { $0.isSystem && $0.name == group.name })
                ?? candidates.first(where: { $0.isSystem && $0.name == group.previousName })
                ?? candidates.first(where: { $0.name == group.name }) {
                parent = existing
            } else if normalizedDismissed.contains("\(group.type.uppercased())::\(group.name)") {
                continue
            } else {
                parent = CategoryDto(id: nextId, name: group.name, type: group.type, icon: group.icon,
                                     colorHex: group.colorHex, sortOrder: group.sortOrder)
                categories.append(parent)
                nextId += 1
            }

            for (offset, child) in group.children.enumerated() {
                let sortOrder = group.sortOrder + offset + 1
                guard let index = indexByKey["\(group.type)::\(child.name)"] else {
                    if !normalizedDismissed.contains("\(group.type.uppercased())::\(child.name)") {
                        categories.append(CategoryDto(id: nextId, parentId: parent.id, name: child.name,
                                                      type: group.type, icon: child.icon, colorHex: group.colorHex,
                                                      sortOrder: sortOrder))
                        nextId += 1
                    }
                    continue
                }
                let row = original[index]
                guard let previousParent = child.previousParent, row.isSystem, parent.isSystem,
                      let sourceId = row.parentId, let source = rootsById[sourceId], source.isSystem,
                      source.type == group.type,
                      PresetCatalog.canonicalName(source.name, type: group.type) == previousParent,
                      source.name != previousParent || row.name != child.name else { continue }
                categories[index].parentId = parent.id
                if row.colorHex == source.colorHex { categories[index].colorHex = parent.colorHex }
                if row.sortOrder == child.previousOrder { categories[index].sortOrder = sortOrder }
            }
        }
        return categories.count - original.count
    }

    private static func normalizeCategoryNameKey(_ name: String) -> String {
        name.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
    }

    private static func remapCategoryReferences(
        from oldId: Int64,
        to newId: Int64,
        transactions: inout [TransactionDto],
        budgets: inout [BudgetDto],
        recurringRules: inout [RecurringRuleDto],
        installments: inout [InstallmentPlanDto]
    ) -> Bool {
        guard oldId != newId else { return false }
        var changed = false
        for i in transactions.indices where transactions[i].categoryId == oldId {
            transactions[i].categoryId = newId
            changed = true
        }
        for i in budgets.indices where budgets[i].categoryId == oldId {
            budgets[i].categoryId = newId
            changed = true
        }
        for i in recurringRules.indices where recurringRules[i].categoryId == oldId {
            recurringRules[i].categoryId = newId
            changed = true
        }
        for i in installments.indices where installments[i].categoryId == oldId {
            installments[i].categoryId = newId
            changed = true
        }
        return changed
    }

    private static func needsImportedCategoryIconRepair(
        _ cat: CategoryDto,
        parent: CategoryDto?,
        legacyParentIcon: String?
    ) -> Bool {
        guard !cat.isSystem else { return false }
        let icon = cat.icon.trimmingCharacters(in: .whitespacesAndNewlines)
        if icon.isEmpty || icon == "category" || icon.hasPrefix("tag_") {
            return true
        }
        if let parent, icon == parent.icon.trimmingCharacters(in: .whitespacesAndNewlines) {
            return true
        }
        if let legacyParentIcon {
            let cleanLegacy = legacyParentIcon.trimmingCharacters(in: .whitespacesAndNewlines)
            if !cleanLegacy.isEmpty && icon == cleanLegacy {
                return true
            }
        }
        let normName = cat.name.trimmingCharacters(in: .whitespacesAndNewlines)
        return legacyMisinferredImportedIcons[normName]?.contains(icon) == true
    }

    /// 同步预置分类与标签目录（兼容旧 3 参数调用）。
    @discardableResult
    public static func syncPresetCatalog(
        categories: inout [CategoryDto],
        tags: inout [TagDto],
        transactions: inout [TransactionDto],
        dismissedCategoryKeys: Set<String> = [],
        dismissedTagNames: Set<String> = []
    ) -> (changed: Bool, addedCategories: Int, addedTags: Int) {
        var emptyBudgets: [BudgetDto] = []
        var emptyRules: [RecurringRuleDto] = []
        var emptyInstallments: [InstallmentPlanDto] = []
        return syncPresetCatalog(
            categories: &categories,
            tags: &tags,
            transactions: &transactions,
            budgets: &emptyBudgets,
            recurringRules: &emptyRules,
            installments: &emptyInstallments,
            dismissedCategoryKeys: dismissedCategoryKeys,
            dismissedTagNames: dismissedTagNames
        )
    }

    /// 同步预置分类与标签目录：补齐缺失项、无损升级旧默认系统图标、归并导入同义大类并修复非系统分类/标签图标（不丢流水与预算/周期/分期引用）。
    @discardableResult
    public static func syncPresetCatalog(
        categories: inout [CategoryDto],
        tags: inout [TagDto],
        transactions: inout [TransactionDto],
        budgets: inout [BudgetDto],
        recurringRules: inout [RecurringRuleDto],
        installments: inout [InstallmentPlanDto],
        dismissedCategoryKeys: Set<String> = [],
        dismissedTagNames: Set<String> = []
    ) -> (changed: Bool, addedCategories: Int, addedTags: Int) {
        let beforeCategories = categories
        let addedCategories = seedCategories(into: &categories, dismissedCategoryKeys: dismissedCategoryKeys)
        var didMutate = beforeCategories != categories

        // a) 无损移除历史冗余系统子分类（如 “其他支出/其他杂项”），并将对应引用归并至父级
        let fallbackOtherExpenseId = categories.first {
            $0.type == TransactionType.EXPENSE && $0.name == "其他支出" && $0.parentId == nil
        }?.id
        var removedCategoryIds: Set<Int64> = []
        for cat in categories where cat.isSystem {
            let key = "\(cat.type)::\(cat.name)"
            if removedDuplicateSystemCategories.contains(key) {
                removedCategoryIds.insert(cat.id)
            }
        }
        if !removedCategoryIds.isEmpty {
            if let fallbackId = fallbackOtherExpenseId {
                for oldId in removedCategoryIds {
                    if remapCategoryReferences(
                        from: oldId,
                        to: fallbackId,
                        transactions: &transactions,
                        budgets: &budgets,
                        recurringRules: &recurringRules,
                        installments: &installments
                    ) {
                        didMutate = true
                    }
                }
            }
            categories.removeAll { removedCategoryIds.contains($0.id) }
            didMutate = true
        }

        // b) 仅归并既有导入同义词，自建分类碰巧使用系统旧名时保留其引用。
        var preMergeLegacyParentIconByChildId: [Int64: String] = [:]
        var mergedParentIds: Set<Int64> = []
        var deletedChildIds: Set<Int64> = []

        let candidateParents = categories
            .filter { !$0.isSystem && $0.parentId == nil }
            .sorted { $0.id < $1.id }

        for sourceParent in candidateParents {
            let name = sourceParent.name.trimmingCharacters(in: .whitespacesAndNewlines)
            let type = sourceParent.type.trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
            guard !mergedParentIds.contains(sourceParent.id),
                  let canonicalName = synonymImportedParentMap["\(type)::\(name)"] else {
                continue
            }
            let targetParent = categories
                .filter {
                    $0.parentId == nil &&
                        $0.id != sourceParent.id &&
                        !mergedParentIds.contains($0.id) &&
                        $0.type.caseInsensitiveCompare(sourceParent.type) == .orderedSame &&
                        $0.name.trimmingCharacters(in: .whitespacesAndNewlines) == canonicalName
                }
                .sorted { ($0.isSystem ? 0 : 1, $0.id) < ($1.isSystem ? 0 : 1, $1.id) }
                .first
            guard let targetParent else { continue }

            if remapCategoryReferences(
                from: sourceParent.id,
                to: targetParent.id,
                transactions: &transactions,
                budgets: &budgets,
                recurringRules: &recurringRules,
                installments: &installments
            ) {
                didMutate = true
            }

            var targetChildByNormName: [String: CategoryDto] = [:]
            for existingChild in categories where existingChild.parentId == targetParent.id && !deletedChildIds.contains(existingChild.id) {
                let norm = normalizeCategoryNameKey(existingChild.name)
                if let prev = targetChildByNormName[norm] {
                    if !prev.isSystem && existingChild.isSystem {
                        targetChildByNormName[norm] = existingChild
                    }
                } else {
                    targetChildByNormName[norm] = existingChild
                }
            }

            for childIdx in categories.indices {
                guard categories[childIdx].parentId == sourceParent.id,
                      !deletedChildIds.contains(categories[childIdx].id) else {
                    continue
                }
                let child = categories[childIdx]
                preMergeLegacyParentIconByChildId[child.id] = sourceParent.icon
                let normChildName = normalizeCategoryNameKey(child.name)
                if let existingTargetChild = targetChildByNormName[normChildName], existingTargetChild.id != child.id {
                    _ = remapCategoryReferences(
                        from: child.id,
                        to: existingTargetChild.id,
                        transactions: &transactions,
                        budgets: &budgets,
                        recurringRules: &recurringRules,
                        installments: &installments
                    )
                    deletedChildIds.insert(child.id)
                    didMutate = true
                } else {
                    categories[childIdx].parentId = targetParent.id
                    if categories[childIdx].colorHex == 0xFF0B57D0 || categories[childIdx].colorHex == sourceParent.colorHex {
                        categories[childIdx].colorHex = targetParent.colorHex
                    }
                    targetChildByNormName[normChildName] = categories[childIdx]
                    didMutate = true
                }
            }

            mergedParentIds.insert(sourceParent.id)
            didMutate = true
        }

        if !mergedParentIds.isEmpty || !deletedChildIds.isEmpty {
            categories.removeAll { mergedParentIds.contains($0.id) || deletedChildIds.contains($0.id) }
            didMutate = true
        }

        // c) 自动修复非系统分类异常/撞图图标（空白、"category"、沿用父图标或历史误判图标），同级防撞图
        var byId: [Int64: CategoryDto] = Dictionary(categories.map { ($0.id, $0) }, uniquingKeysWith: { first, _ in first })
        func scopeKey(for cat: CategoryDto) -> String {
            cat.parentId.map { "PARENT::\($0)" } ?? "ROOT::\(cat.type.trimmingCharacters(in: .whitespacesAndNewlines).uppercased())"
        }

        var usedIconsByScope: [String: Set<String>] = [:]
        var colorOnlyRepairIndices: [Int] = []
        for (idx, cat) in categories.enumerated() {
            let scope = scopeKey(for: cat)
            let parent = cat.parentId.flatMap { byId[$0] }
            if let parent {
                let pIcon = parent.icon.trimmingCharacters(in: .whitespacesAndNewlines)
                if !pIcon.isEmpty {
                    usedIconsByScope[scope, default: []].insert(pIcon)
                }
            }
            if cat.isSystem || !needsImportedCategoryIconRepair(
                cat,
                parent: parent,
                legacyParentIcon: preMergeLegacyParentIconByChildId[cat.id]
            ) {
                let cleanIcon = cat.icon.trimmingCharacters(in: .whitespacesAndNewlines)
                if !cleanIcon.isEmpty {
                    usedIconsByScope[scope, default: []].insert(cleanIcon)
                }
                if !cat.isSystem, parent != nil, cat.colorHex == 0xFF0B57D0 {
                    colorOnlyRepairIndices.append(idx)
                }
            }
        }

        let orderedIndices = categories.indices.filter { !categories[$0].isSystem }.sorted { lhs, rhs in
            let a = categories[lhs]
            let b = categories[rhs]
            let aDepth = a.parentId == nil ? 0 : 1
            let bDepth = b.parentId == nil ? 0 : 1
            if aDepth != bDepth { return aDepth < bDepth }
            let aHasMatch = IOSRecordUsageRanker.suggestCategoryIconCandidates(name: a.name).isEmpty ? 1 : 0
            let bHasMatch = IOSRecordUsageRanker.suggestCategoryIconCandidates(name: b.name).isEmpty ? 1 : 0
            if aHasMatch != bHasMatch { return aHasMatch < bHasMatch }
            if a.sortOrder != b.sortOrder { return a.sortOrder < b.sortOrder }
            return a.id < b.id
        }
        for idx in orderedIndices {
            let cat = categories[idx]
            let parent = cat.parentId.flatMap { byId[$0] }
            guard needsImportedCategoryIconRepair(
                cat,
                parent: parent,
                legacyParentIcon: preMergeLegacyParentIconByChildId[cat.id]
            ) else {
                continue
            }
            let scope = scopeKey(for: cat)
            let used = usedIconsByScope[scope] ?? []
            let repairedIcon = pickDistinctImportedCategoryIcon(
                name: cat.name,
                parentIcon: parent?.icon ?? "",
                siblingUsedIcons: used
            )
            usedIconsByScope[scope, default: []].insert(repairedIcon)
            if categories[idx].icon != repairedIcon {
                categories[idx].icon = repairedIcon
                didMutate = true
            }
            if let parent, categories[idx].colorHex == 0xFF0B57D0 && categories[idx].colorHex != parent.colorHex {
                categories[idx].colorHex = parent.colorHex
                didMutate = true
            }
            byId[categories[idx].id] = categories[idx]
        }

        for idx in colorOnlyRepairIndices {
            guard let parentId = categories[idx].parentId,
                  let parent = byId[parentId],
                  categories[idx].colorHex != parent.colorHex else {
                continue
            }
            categories[idx].colorHex = parent.colorHex
            didMutate = true
        }

        let beforeTags = tags
        let addedTags = mergeMissingPresetTags(into: &tags, dismissedTagNames: dismissedTagNames)
        return (didMutate || tags != beforeTags, addedCategories, addedTags)
    }

    /// 幂等补齐缺失的预置分类，返回新增数量。
    public static func mergeMissingPresetCategories(
        into categories: inout [CategoryDto],
        dismissedCategoryKeys: Set<String> = []
    ) -> Int {
        let added = seedCategories(into: &categories, dismissedCategoryKeys: dismissedCategoryKeys)
        categories.removeAll { $0.isSystem && removedDuplicateSystemCategories.contains("\($0.type)::\($0.name)") }
        return added
    }

    public static func presetCategoryIconKeys() -> [String: String] {
        var result: [String: String] = [:]
        for parent in PresetCatalog.categories {
            result["\(parent.type)::\(parent.name)"] = parent.icon
            for child in parent.children {
                result["\(parent.type)::\(child.name)"] = child.icon
            }
        }
        return result
    }

    public static func presetTagIconKeys() -> [String: String] {
        Dictionary(uniqueKeysWithValues: PresetCatalog.tags.map { ($0.name, $0.icon) })
    }

    public static func makeDefaultTags() -> [TagDto] {
        var tags: [TagDto] = []
        _ = mergeMissingPresetTags(into: &tags)
        return tags
    }

    /// 保留 ID、标签原名及用户自定的分组、图标、颜色和排序。
    public static func mergeMissingPresetTags(
        into tags: inout [TagDto],
        dismissedTagNames: Set<String> = []
    ) -> Int {
        let normalizedDismissed = Set(
            dismissedTagNames
                .map { $0.trimmingCharacters(in: .whitespacesAndNewlines).lowercased() }
                .filter { !$0.isEmpty }
        )
        var nextId = (tags.map(\.id).max() ?? 0) + 1
        tags.removeAll { $0.isSystem && removedDuplicateSystemTags.contains($0.name) }
        let originalCount = tags.count
        let existing = Set(tags.map(\.name))
        for spec in PresetCatalog.tags {
            if !existing.contains(spec.name) {
                if normalizedDismissed.contains(spec.name.lowercased()) {
                    continue
                }
                tags.append(TagDto(id: nextId, name: spec.name, groupName: spec.groupName,
                                   colorHex: spec.colorHex, sortOrder: spec.sortOrder, icon: spec.icon))
                nextId += 1
                continue
            }
            for index in tags.indices where tags[index].isSystem && tags[index].name == spec.name {
                let tag = tags[index]
                if tag.icon.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty || legacyTagIcons[tag.name]?.contains(tag.icon) == true {
                    tags[index].icon = spec.icon
                }
                if tag.groupName.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty || tag.groupName == spec.previousGroup {
                    tags[index].groupName = spec.groupName
                }
                // 早期 Android 和 iOS 的饿了么分别沿用美团橙色、旧版蓝色。
                if tag.name == "饿了么", tag.colorHex == 0xFFF59E0B || tag.colorHex == 0xFF0097FF {
                    tags[index].colorHex = spec.colorHex
                }
            }
        }

        for index in tags.indices where !tags[index].isSystem {
            let tag = tags[index]
            guard tag.icon.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else { continue }
            tags[index].icon = IOSRecordUsageRanker.suggestTagStyle(name: tag.name).icon
            if tag.groupName.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty || tag.groupName == "自定义" {
                tags[index].groupName = IOSRecordUsageRanker.suggestTagGroup(name: tag.name)
            }
        }
        return tags.count - originalCount
    }

    public static func makeDefaultAccounts(nowMillis: Int64 = currentEpochMillis()) -> (accounts: [AccountDto], aliases: [AccountAliasDto]) {
        let accounts: [AccountDto] = [
            AccountDto(id: 1, name: "微信零钱", groupType: AccountGroup.WALLET, currencyCode: "CNY", balanceMicros: 0, icon: "chat", colorHex: 0xFF07C160, sortOrder: 10, createdAt: nowMillis, updatedAt: nowMillis),
            AccountDto(id: 2, name: "支付宝", groupType: AccountGroup.WALLET, currencyCode: "CNY", balanceMicros: 0, icon: "account_balance_wallet", colorHex: 0xFF1677FF, sortOrder: 20, createdAt: nowMillis, updatedAt: nowMillis),
            AccountDto(id: 3, name: "公交卡", groupType: AccountGroup.WALLET, currencyCode: "CNY", balanceMicros: 0, icon: "directions_bus", colorHex: 0xFF0284C7, sortOrder: 25, createdAt: nowMillis, updatedAt: nowMillis),
            AccountDto(id: 4, name: "现金", groupType: AccountGroup.WALLET, currencyCode: "CNY", balanceMicros: 0, icon: "payments", colorHex: 0xFF0F766E, sortOrder: 30, createdAt: nowMillis, updatedAt: nowMillis),
            AccountDto(id: 5, name: "银行储蓄卡", groupType: AccountGroup.DEBIT, currencyCode: "CNY", balanceMicros: 0, icon: "account_balance", colorHex: 0xFF0B57D0, sortOrder: 40, createdAt: nowMillis, updatedAt: nowMillis),
            AccountDto(id: 6, name: "全币种信用卡", groupType: AccountGroup.CREDIT, currencyCode: "CNY", balanceMicros: 0, creditLimitMicros: 50_000 * MoneyAmount.amountScale, billingDay: 5, repaymentDay: 23, icon: "credit_card", colorHex: 0xFFDC2626, sortOrder: 50, createdAt: nowMillis, updatedAt: nowMillis),
            AccountDto(id: 7, name: "美元账户 (USD)", groupType: AccountGroup.FOREIGN, currencyCode: "USD", balanceMicros: 0, icon: "attach_money", colorHex: 0xFF1D4ED8, sortOrder: 60, createdAt: nowMillis, updatedAt: nowMillis),
            AccountDto(id: 8, name: "欧元账户 (EUR)", groupType: AccountGroup.FOREIGN, currencyCode: "EUR", balanceMicros: 0, icon: "euro", colorHex: 0xFF0369A1, sortOrder: 70, createdAt: nowMillis, updatedAt: nowMillis),
            AccountDto(id: 9, name: "英镑账户 (GBP)", groupType: AccountGroup.FOREIGN, currencyCode: "GBP", balanceMicros: 0, icon: "currency_pound", colorHex: 0xFF6D28D9, sortOrder: 80, createdAt: nowMillis, updatedAt: nowMillis)
        ]

        let aliases: [AccountAliasDto] = [
            AccountAliasDto(id: 1, accountId: 1, matchType: AliasMatchType.KEYWORD, pattern: "微信支付", priority: 80),
            AccountAliasDto(id: 2, accountId: 1, matchType: AliasMatchType.KEYWORD, pattern: "零钱", priority: 70),
            AccountAliasDto(id: 3, accountId: 2, matchType: AliasMatchType.KEYWORD, pattern: "支付宝", priority: 85),
            AccountAliasDto(id: 4, accountId: 2, matchType: AliasMatchType.KEYWORD, pattern: "余额宝", priority: 80),
            AccountAliasDto(id: 5, accountId: 2, matchType: AliasMatchType.KEYWORD, pattern: "花呗", priority: 75),
            AccountAliasDto(id: 6, accountId: 3, matchType: AliasMatchType.KEYWORD, pattern: "公交卡", priority: 95),
            AccountAliasDto(id: 7, accountId: 3, matchType: AliasMatchType.KEYWORD, pattern: "交通卡", priority: 95),
            AccountAliasDto(id: 8, accountId: 4, matchType: AliasMatchType.KEYWORD, pattern: "现金", priority: 40),
            AccountAliasDto(id: 9, accountId: 5, matchType: AliasMatchType.KEYWORD, pattern: "储蓄卡", priority: 60),
            AccountAliasDto(id: 10, accountId: 6, matchType: AliasMatchType.KEYWORD, pattern: "信用卡", priority: 65),
            AccountAliasDto(id: 11, accountId: 6, matchType: AliasMatchType.KEYWORD, pattern: "Visa", priority: 60),
            AccountAliasDto(id: 12, accountId: 6, matchType: AliasMatchType.KEYWORD, pattern: "Mastercard", priority: 60),
            AccountAliasDto(id: 13, accountId: 7, matchType: AliasMatchType.KEYWORD, pattern: "美元账户", priority: 70),
            AccountAliasDto(id: 14, accountId: 8, matchType: AliasMatchType.KEYWORD, pattern: "欧元账户", priority: 70),
            AccountAliasDto(id: 15, accountId: 9, matchType: AliasMatchType.KEYWORD, pattern: "英镑账户", priority: 70),
            // 对齐 Android 手机钱包/NFC 公交卡别名（兼容 Apple Pay 快捷交通卡与跨端备份）
            AccountAliasDto(id: 16, accountId: 3, matchType: AliasMatchType.KEYWORD, pattern: "重庆畅通卡", priority: 110),
            AccountAliasDto(id: 17, accountId: 3, matchType: AliasMatchType.KEYWORD, pattern: "畅通卡", priority: 100),
            AccountAliasDto(id: 18, accountId: 3, matchType: AliasMatchType.KEYWORD, pattern: "互联互通", priority: 90),
            AccountAliasDto(id: 19, accountId: 3, matchType: AliasMatchType.KEYWORD, pattern: "一卡通", priority: 90),
            AccountAliasDto(id: 20, accountId: 3, matchType: AliasMatchType.KEYWORD, pattern: "交通联合", priority: 90),
            AccountAliasDto(id: 21, accountId: 3, matchType: AliasMatchType.KEYWORD, pattern: "羊城通", priority: 90),
            AccountAliasDto(id: 22, accountId: 3, matchType: AliasMatchType.KEYWORD, pattern: "岭南通", priority: 90),
            AccountAliasDto(id: 23, accountId: 3, matchType: AliasMatchType.KEYWORD, pattern: "深圳通", priority: 90),
            AccountAliasDto(id: 24, accountId: 3, matchType: AliasMatchType.KEYWORD, pattern: "上海交通卡", priority: 90),
            AccountAliasDto(id: 25, accountId: 3, matchType: AliasMatchType.KEYWORD, pattern: "京津冀", priority: 90),
            AccountAliasDto(id: 26, accountId: 3, matchType: AliasMatchType.KEYWORD, pattern: "八达通", priority: 90),
            AccountAliasDto(id: 27, accountId: 3, matchType: AliasMatchType.KEYWORD, pattern: "地铁卡", priority: 90)
        ]

        return (accounts, aliases)
    }

    public static func makeDefaultExchangeRates(nowMillis: Int64 = currentEpochMillis()) -> [ExchangeRateDto] {
        let today = formatISODate(epochMillis: nowMillis)
        var result: [ExchangeRateDto] = []
        var nextId: Int64 = 1
        for info in CurrencyCatalog.all where info.code != CurrencyCatalog.defaultBaseCurrency {
            let toCny = info.fallbackRateToCnyMicros
            let fromCny = MoneyAmount.invertRate(toCny)
            result.append(
                ExchangeRateDto(
                    id: nextId,
                    baseCurrency: info.code,
                    targetCurrency: CurrencyCatalog.defaultBaseCurrency,
                    rateMicros: toCny,
                    date: today,
                    source: "BUILTIN",
                    updatedAt: nowMillis
                )
            )
            nextId += 1
            result.append(
                ExchangeRateDto(
                    id: nextId,
                    baseCurrency: CurrencyCatalog.defaultBaseCurrency,
                    targetCurrency: info.code,
                    rateMicros: fromCny,
                    date: today,
                    source: "BUILTIN",
                    updatedAt: nowMillis
                )
            )
            nextId += 1
        }
        return result
    }

    /// 创建全新的初始化完整快照（含默认账本、全量分类、28 标签、9 账户与离线兜底汇率）。
    public static func makeInitialSnapshot(nowMillis: Int64 = currentEpochMillis()) -> KairoBackupSnapshot {
        let ledgers = makeDefaultLedgers(nowMillis: nowMillis)
        let categories = makeDefaultCategories()
        let tags = makeDefaultTags()
        let (accounts, aliases) = makeDefaultAccounts(nowMillis: nowMillis)
        let rates = makeDefaultExchangeRates(nowMillis: nowMillis)
        var settings = SettingsSnapshotDto()
        settings.activeLedgerId = ledgers.first?.id ?? 1

        return KairoBackupSnapshot(
            formatVersion: KairoBackupSnapshot.currentFormatVersion,
            exportedAtMillis: nowMillis,
            appName: KairoBackupSnapshot.appName,
            settings: settings,
            accounts: accounts,
            categories: categories,
            transactions: [],
            exchangeRates: rates,
            accountAliases: aliases,
            parseRules: [],
            rawCaptureLogs: [],
            budgets: [],
            recurringRules: [],
            ledgers: ledgers,
            debts: [],
            installments: [],
            tags: tags
        )
    }

    public static func formatISODate(epochMillis: Int64, timeZone: TimeZone = .current) -> String {
        let formatter = DateFormatter()
        formatter.locale = Locale(identifier: "en_US_POSIX")
        formatter.timeZone = timeZone
        formatter.dateFormat = "yyyy-MM-dd"
        return formatter.string(from: Date(timeIntervalSince1970: Double(epochMillis) / 1000.0))
    }
}
