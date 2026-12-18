import Foundation

/// 与 Android PresetCatalog 共用的预置名称、图标键和历史别名。账本中的 ID 由各自的存储层分配。
enum PresetCatalog {
    struct Child: Hashable {
        let name: String
        let icon: String
        let previousName: String?
        let previousParent: String?
        let previousOrder: Int?

        init(_ name: String, _ icon: String, previousName: String? = nil, previousParent: String? = nil, previousOrder: Int? = nil) {
            self.name = name
            self.icon = icon
            self.previousName = previousName
            self.previousParent = previousParent
            self.previousOrder = previousOrder
        }
    }

    struct Group: Hashable {
        let name: String
        let icon: String
        let type: String
        let sortOrder: Int
        let colorHex: Int64
        let previousName: String?
        let children: [Child]
    }

    struct Tag: Hashable {
        let name: String
        let icon: String
        let colorHex: Int64
        let sortOrder: Int
        let groupName: String
        let previousGroup: String
        let keywords: [String]
    }

    static let categories: [Group] = [
        Group(
            name: "餐饮美食", icon: "restaurant", type: TransactionType.EXPENSE,
            sortOrder: 10, colorHex: 0xFFEA580C, previousName: nil,
            children: [
                Child("三餐外食", "ramen_dining"),
                Child("外卖", "delivery_dining"),
                Child("咖啡茶饮", "local_cafe"),
                Child("零食甜品", "bakery_dining"),
                Child("水果生鲜", "local_grocery_store"),
                Child("买菜做饭", "kitchen"),
                Child("聚餐宴请", "local_bar", previousName: "聚餐请客"),
                Child("烟酒茶叶", "emoji_food_beverage", previousName: "烟酒茶")
            ]
        ),
        Group(
            name: "交通出行", icon: "directions_car", type: TransactionType.EXPENSE,
            sortOrder: 20, colorHex: 0xFF0284C7, previousName: nil,
            children: [
                Child("地铁公交", "subway"),
                Child("打车", "local_taxi", previousName: "网约打车"),
                Child("共享单车", "pedal_bike"),
                Child("高铁火车", "train"),
                Child("加油充电", "local_gas_station"),
                Child("停车路费", "local_parking", previousName: "停车过路"),
                Child("车辆养护", "local_car_wash", previousName: "养车维修"),
                Child("机票船票", "flight", previousParent: "旅行住宿", previousOrder: 101)
            ]
        ),
        Group(
            name: "日用购物", icon: "shopping_bag", type: TransactionType.EXPENSE,
            sortOrder: 30, colorHex: 0xFFDB2777, previousName: nil,
            children: [
                Child("网购百货", "local_mall"),
                Child("超市购物", "shopping_cart", previousName: "超市便利"),
                Child("家居日用", "weekend"),
                Child("快递邮费", "local_shipping", previousName: "快递邮寄")
            ]
        ),
        Group(
            name: "服饰美妆", icon: "style", type: TransactionType.EXPENSE,
            sortOrder: 40, colorHex: 0xFFE11D48, previousName: "服饰美容",
            children: [
                Child("服饰鞋包", "checkroom"),
                Child("美妆护肤", "face_retouching_natural"),
                Child("理发美甲", "content_cut"),
                Child("珠宝配饰", "diamond", previousName: "配饰首饰")
            ]
        ),
        Group(
            name: "数码家电", icon: "devices", type: TransactionType.EXPENSE,
            sortOrder: 50, colorHex: 0xFF4F46E5, previousName: nil,
            children: [
                Child("手机电脑", "laptop_mac"),
                Child("数码配件", "headphones"),
                Child("家用电器", "tv")
            ]
        ),
        Group(
            name: "居家缴费", icon: "home", type: TransactionType.EXPENSE,
            sortOrder: 60, colorHex: 0xFF0D9488, previousName: "居家物业",
            children: [
                Child("房租房贷", "cottage"),
                Child("水电燃气", "bolt"),
                Child("物业维修", "handyman"),
                Child("话费宽带", "wifi"),
                Child("家政服务", "cleaning_services")
            ]
        ),
        Group(
            name: "数字服务", icon: "subscriptions", type: TransactionType.EXPENSE,
            sortOrder: 70, colorHex: 0xFF7C3AED, previousName: "数字订阅",
            children: [
                Child("软件会员", "cloud_done"),
                Child("AI云服务", "smart_toy", previousName: "AI与云服务"),
                Child("影音会员", "music_note", previousName: "影音音乐"),
                Child("游戏充值", "sports_esports")
            ]
        ),
        Group(
            name: "休闲娱乐", icon: "theater_comedy", type: TransactionType.EXPENSE,
            sortOrder: 80, colorHex: 0xFF9333EA, previousName: nil,
            children: [
                Child("电影演出", "movie"),
                Child("休闲聚会", "celebration", previousName: "聚会玩乐"),
                Child("运动健身", "fitness_center"),
                Child("户外露营", "forest")
            ]
        ),
        Group(
            name: "医疗健康", icon: "medical_services", type: TransactionType.EXPENSE,
            sortOrder: 90, colorHex: 0xFFDC2626, previousName: nil,
            children: [
                Child("门诊住院", "local_hospital", previousName: "看病挂号"),
                Child("药品保健", "medication", previousName: "买药保健"),
                Child("体检口腔", "monitor_heart", previousName: "体检牙科"),
                Child("医疗保险", "health_and_safety")
            ]
        ),
        Group(
            name: "旅行住宿", icon: "explore", type: TransactionType.EXPENSE,
            sortOrder: 100, colorHex: 0xFF2563EB, previousName: "差旅住宿",
            children: [
                Child("酒店民宿", "hotel"),
                Child("景点门票", "confirmation_number", previousName: "旅游门票"),
                Child("纪念品", "backpack", previousName: "特产纪念")
            ]
        ),
        Group(
            name: "学习办公", icon: "school", type: TransactionType.EXPENSE,
            sortOrder: 110, colorHex: 0xFF1677FF, previousName: "学习成长",
            children: [
                Child("书籍资料", "book"),
                Child("课程培训", "menu_course"),
                Child("考试报名", "edit_note", previousName: "考试考证"),
                Child("文具办公", "stationery")
            ]
        ),
        Group(
            name: "社交人情", icon: "groups", type: TransactionType.EXPENSE,
            sortOrder: 120, colorHex: 0xFFEC4899, previousName: "人情社交",
            children: [
                Child("红包礼金", "card_giftcard"),
                Child("赠送礼物", "redeem", previousName: "送礼请客"),
                Child("孝敬长辈", "elderly"),
                Child("恋爱约会", "favorite")
            ]
        ),
        Group(
            name: "宠物生活", icon: "pets", type: TransactionType.EXPENSE,
            sortOrder: 130, colorHex: 0xFFD97706, previousName: nil,
            children: [
                Child("宠物口粮", "pet_food", previousName: "宠物食品"),
                Child("宠物用品", "pet_supplies"),
                Child("宠物医疗", "healing")
            ]
        ),
        Group(
            name: "亲子育儿", icon: "stroller", type: TransactionType.EXPENSE,
            sortOrder: 140, colorHex: 0xFFF59E0B, previousName: nil,
            children: [
                Child("奶粉辅食", "child_care"),
                Child("童装玩具", "toys"),
                Child("早教托育", "early_edu", previousName: "早教培训")
            ]
        ),
        Group(
            name: "金融保险", icon: "assured_workload", type: TransactionType.EXPENSE,
            sortOrder: 150, colorHex: 0xFF64748B, previousName: nil,
            children: [
                Child("手续费", "currency_exchange", previousName: "汇损手续费"),
                Child("商业保险", "verified_user"),
                Child("利息罚息", "percent"),
                Child("投资亏损", "trending_down")
            ]
        ),
        Group(
            name: "其他支出", icon: "more_horiz", type: TransactionType.EXPENSE,
            sortOrder: 160, colorHex: 0xFF475569, previousName: nil,
            children: [
                Child("公益捐赠", "volunteer_activism"),
                Child("意外损失", "priority_high", previousName: "意外丢失")
            ]
        ),
        Group(
            name: "工作薪酬", icon: "work", type: TransactionType.INCOME,
            sortOrder: 10, colorHex: 0xFF16A34A, previousName: "工资薪金",
            children: [
                Child("基本工资", "payments"),
                Child("加班费", "schedule", previousName: "加班津贴")
            ]
        ),
        Group(
            name: "奖金福利", icon: "star", type: TransactionType.INCOME,
            sortOrder: 20, colorHex: 0xFF15803D, previousName: "奖金补贴",
            children: [
                Child("绩效奖金", "bar_chart"),
                Child("工作补贴", "commute_allowance", previousName: "餐补交通补"),
                Child("节日福利", "cake"),
                Child("年终奖", "emoji_events", previousParent: "工作薪酬", previousOrder: 13)
            ]
        ),
        Group(
            name: "理财收益", icon: "trending_up", type: TransactionType.INCOME,
            sortOrder: 30, colorHex: 0xFF0D9488, previousName: "投资理财",
            children: [
                Child("股票基金", "candlestick_chart", previousName: "基金股票"),
                Child("银行利息", "savings"),
                Child("分红收益", "pie_chart"),
                Child("外汇收益", "monetization_on")
            ]
        ),
        Group(
            name: "报销退款", icon: "replay", type: TransactionType.INCOME,
            sortOrder: 40, colorHex: 0xFF0284C7, previousName: nil,
            children: [
                Child("费用报销", "receipt_long", previousName: "公司报销"),
                Child("购物退款", "refund_parcel"),
                Child("保险理赔", "request_quote")
            ]
        ),
        Group(
            name: "兼职副业", icon: "business_center", type: TransactionType.INCOME,
            sortOrder: 50, colorHex: 0xFF2563EB, previousName: nil,
            children: [
                Child("兼职接单", "desktop_windows", previousName: "外包私活"),
                Child("创作收入", "mic", previousName: "自媒体稿费")
            ]
        ),
        Group(
            name: "人情礼金", icon: "card_membership", type: TransactionType.INCOME,
            sortOrder: 60, colorHex: 0xFFDB2777, previousName: nil,
            children: [
                Child("收到红包", "chat", previousName: "微信红包"),
                Child("收到礼金", "handshake", previousName: "礼金往来")
            ]
        ),
        Group(
            name: "经营收入", icon: "storefront", type: TransactionType.INCOME,
            sortOrder: 70, colorHex: 0xFFEA580C, previousName: "经营所得",
            children: [
                Child("门店营收", "point_of_sale"),
                Child("租金收入", "corporate_fare")
            ]
        ),
        Group(
            name: "补贴退税", icon: "account_balance", type: TransactionType.INCOME,
            sortOrder: 80, colorHex: 0xFF006874, previousName: "政策补贴",
            children: [
                Child("公积金", "badge", previousName: "公积金提取"),
                Child("个税退税", "calculate"),
                Child("消费补贴", "local_offer")
            ]
        ),
        Group(
            name: "其他收入", icon: "attach_money", type: TransactionType.INCOME,
            sortOrder: 90, colorHex: 0xFF475569, previousName: nil,
            children: [
                Child("闲置转卖", "sell", previousName: "二手闲置", previousParent: "兼职副业", previousOrder: 53)
            ]
        )
    ]

    // 标签名也保存在流水正文中。升级图标和分组时保留原文。
    static let tags: [Tag] = [
        Tag(name: "通勤", icon: "tag_commute", colorHex: 0xFF0369A1, sortOrder: 70,
            groupName: "使用场景", previousGroup: "场景行程", keywords: ["地铁", "公交", "早晚高峰"]),
        Tag(name: "差旅", icon: "tag_businesstrip", colorHex: 0xFF2563EB, sortOrder: 80,
            groupName: "使用场景", previousGroup: "场景行程", keywords: ["出差", "商旅", "报销单"]),
        Tag(name: "旅行", icon: "tag_travel", colorHex: 0xFF0F766E, sortOrder: 90,
            groupName: "使用场景", previousGroup: "场景行程", keywords: ["旅游", "度假", "游玩", "打卡"]),
        Tag(name: "装修", icon: "tag_renovation", colorHex: 0xFF0D9488, sortOrder: 210,
            groupName: "使用场景", previousGroup: "对象账务", keywords: ["家装", "硬装", "软装", "改造"]),
        Tag(name: "自己", icon: "tag_self", colorHex: 0xFF2AA876, sortOrder: 160,
            groupName: "消费对象", previousGroup: "对象账务", keywords: ["个人", "私用"]),
        Tag(name: "家人", icon: "tag_family", colorHex: 0xFFEA580C, sortOrder: 170,
            groupName: "消费对象", previousGroup: "对象账务", keywords: ["父母", "家里", "家庭", "父母家"]),
        Tag(name: "伴侣", icon: "tag_partner", colorHex: 0xFFEC4899, sortOrder: 180,
            groupName: "消费对象", previousGroup: "对象账务", keywords: ["对象", "恋爱", "纪念日", "约会"]),
        Tag(name: "刚需", icon: "tag_essential", colorHex: 0xFF16A34A, sortOrder: 110,
            groupName: "消费特点", previousGroup: "消费属性", keywords: ["日常", "必需", "固定"]),
        Tag(name: "大促囤货", icon: "tag_stockup", colorHex: 0xFF9333EA, sortOrder: 100,
            groupName: "消费特点", previousGroup: "场景行程", keywords: ["囤货", "大促", "双11", "双十一", "618"]),
        Tag(name: "优惠立减", icon: "tag_discount", colorHex: 0xFF15803D, sortOrder: 130,
            groupName: "消费特点", previousGroup: "消费属性", keywords: ["立减", "优惠", "满减", "神券", "折扣", "返现"]),
        Tag(name: "冲动消费", icon: "tag_impulse", colorHex: 0xFFE11D48, sortOrder: 140,
            groupName: "消费特点", previousGroup: "消费属性", keywords: ["冲动", "种草", "剁手", "氪金"]),
        Tag(name: "大额", icon: "tag_large", colorHex: 0xFFDC2626, sortOrder: 150,
            groupName: "消费特点", previousGroup: "消费属性", keywords: ["贵重", "重磅"]),
        Tag(name: "AA", icon: "tag_aa", colorHex: 0xFF0284C7, sortOrder: 190,
            groupName: "结算与税务", previousGroup: "对象账务", keywords: ["均摊", "平摊", "分摊"]),
        Tag(name: "分期", icon: "tag_installment", colorHex: 0xFF64748B, sortOrder: 120,
            groupName: "结算与税务", previousGroup: "消费属性", keywords: ["白条", "花呗", "月供", "免息"]),
        Tag(name: "可抵税", icon: "tag_taxdeduct", colorHex: 0xFF4F46E5, sortOrder: 200,
            groupName: "结算与税务", previousGroup: "对象账务", keywords: ["抵税", "退税", "发票", "专项扣除"]),
        Tag(name: "线下", icon: "tag_offline", colorHex: 0xFF0D9488, sortOrder: 50,
            groupName: "渠道平台", previousGroup: "渠道平台", keywords: ["门店", "实体", "堂食"]),
        Tag(name: "跨境", icon: "tag_crossborder", colorHex: 0xFF4F46E5, sortOrder: 60,
            groupName: "渠道平台", previousGroup: "渠道平台", keywords: ["海淘", "免税", "进口", "关税"]),
        Tag(name: "淘宝", icon: "tag_taobao", colorHex: 0xFFD97706, sortOrder: 20,
            groupName: "渠道平台", previousGroup: "渠道平台", keywords: ["天猫", "闲鱼"]),
        Tag(name: "京东", icon: "tag_jd", colorHex: 0xFFDC2626, sortOrder: 30,
            groupName: "渠道平台", previousGroup: "渠道平台", keywords: ["京喜"]),
        Tag(name: "拼多多", icon: "tag_pdd", colorHex: 0xFFE11D48, sortOrder: 10,
            groupName: "渠道平台", previousGroup: "渠道平台", keywords: ["拼单", "百亿补贴"]),
        Tag(name: "美团", icon: "tag_meituan", colorHex: 0xFFF59E0B, sortOrder: 40,
            groupName: "渠道平台", previousGroup: "渠道平台", keywords: ["大众点评", "美团外卖", "闪购"]),
        Tag(name: "饿了么", icon: "tag_ele", colorHex: 0xFF0284C7, sortOrder: 41,
            groupName: "渠道平台", previousGroup: "渠道平台", keywords: ["拉扎斯", "ele.me"]),
        Tag(name: "抖音", icon: "tag_douyin", colorHex: 0xFF475569, sortOrder: 42,
            groupName: "渠道平台", previousGroup: "渠道平台", keywords: ["抖音商城", "douyin"]),
        Tag(name: "小红书", icon: "tag_xhs", colorHex: 0xFFE11D48, sortOrder: 43,
            groupName: "渠道平台", previousGroup: "渠道平台", keywords: ["xiaohongshu", "xhs"]),
        Tag(name: "得物", icon: "tag_dewu", colorHex: 0xFF0D9488, sortOrder: 44,
            groupName: "渠道平台", previousGroup: "渠道平台", keywords: ["识装", "duapp", "poizon"]),
        Tag(name: "唯品会", icon: "tag_vipshop", colorHex: 0xFFDB2777, sortOrder: 45,
            groupName: "渠道平台", previousGroup: "渠道平台", keywords: ["唯品", "vipshop"]),
        Tag(name: "盒马", icon: "tag_hema", colorHex: 0xFF0284C7, sortOrder: 46,
            groupName: "渠道平台", previousGroup: "渠道平台", keywords: ["盒马鲜生", "freshippo"]),
        Tag(name: "山姆", icon: "tag_sams", colorHex: 0xFF1D4ED8, sortOrder: 47,
            groupName: "渠道平台", previousGroup: "渠道平台", keywords: ["山姆会员", "samsclub", "sam's club"])
    ]

    static let tagGroups = tags.reduce(into: [String]()) { groups, tag in
        if !groups.contains(tag.groupName) { groups.append(tag.groupName) }
    }

    private struct Entry {
        let name: String
        let previousName: String?
        let type: String
        let icon: String
        let colorHex: Int64
    }

    private static let entries: [String: Entry] = {
        var index: [String: Entry] = [:]
        for group in categories {
            func register(_ name: String, icon: String, previousName: String?) {
                let entry = Entry(name: name, previousName: previousName, type: group.type, icon: icon, colorHex: group.colorHex)
                index[name.lowercased()] = entry
                if let previousName { index[previousName.lowercased()] = entry }
            }
            register(group.name, icon: group.icon, previousName: group.previousName)
            for child in group.children {
                register(child.name, icon: child.icon, previousName: child.previousName)
            }
        }
        return index
    }()

    private static let categoryKeysByTypeAndLower: [String: String] = {
        var map: [String: String] = [:]
        for group in categories {
            let upperType = group.type.uppercased()
            let groupCanonicalKey = "\(upperType)::\(group.name)"
            map["\(upperType)::\(group.name.lowercased())"] = groupCanonicalKey
            if let prev = group.previousName {
                map["\(upperType)::\(prev.lowercased())"] = groupCanonicalKey
            }
            for child in group.children {
                let childCanonicalKey = "\(upperType)::\(child.name)"
                map["\(upperType)::\(child.name.lowercased())"] = childCanonicalKey
                if let prev = child.previousName {
                    map["\(upperType)::\(prev.lowercased())"] = childCanonicalKey
                }
            }
        }
        return map
    }()

    private static let tagNameByLower: [String: String] = {
        var map: [String: String] = [:]
        for tag in tags {
            map[tag.name.lowercased()] = tag.name
        }
        return map
    }()

    static func presetCategoryKey(name: String, type: String) -> String? {
        let cleanName = name.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        let cleanType = type.trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
        guard !cleanName.isEmpty, !cleanType.isEmpty else { return nil }
        return categoryKeysByTypeAndLower["\(cleanType)::\(cleanName)"]
    }

    static func presetTagKey(name: String) -> String? {
        let cleanName = name.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        guard !cleanName.isEmpty else { return nil }
        return tagNameByLower[cleanName]
    }

    private static func lookup(for name: String) -> Entry? {
        entries[name.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()]
    }

    static func categoryStyle(name: String) -> (icon: String, colorHex: Int64)? {
        guard let entry = lookup(for: name) else { return nil }
        return (entry.icon, entry.colorHex)
    }

    static func categoryType(name: String) -> String? {
        lookup(for: name)?.type
    }

    static func canonicalName(_ name: String, type: String) -> String {
        let clean = name.trimmingCharacters(in: .whitespacesAndNewlines)
        guard let entry = lookup(for: clean), entry.type == type,
              entry.previousName?.caseInsensitiveCompare(clean) == .orderedSame else { return name }
        return entry.name
    }

    static func alternateName(_ name: String, type: String) -> String? {
        let clean = name.trimmingCharacters(in: .whitespacesAndNewlines)
        guard let entry = lookup(for: clean), entry.type == type else { return nil }
        return entry.name.caseInsensitiveCompare(clean) == .orderedSame ? entry.previousName : entry.name
    }

    static func matchesAlias(_ category: CategoryDto, query: String) -> Bool {
        category.isSystem && alternateName(category.name, type: category.type)?.localizedCaseInsensitiveContains(query) == true
    }

    static func matches(_ category: CategoryDto, query: String) -> Bool {
        category.name.localizedCaseInsensitiveContains(query) || matchesAlias(category, query: query)
    }

    static func path(for category: CategoryDto, in categories: [CategoryDto]) -> String {
        guard let parentId = category.parentId,
              let parent = categories.first(where: { $0.id == parentId && $0.type == category.type }) else {
            return category.name
        }
        return "\(parent.name) / \(category.name)"
    }

    private static let pathSeparators = CharacterSet(charactersIn: "/／>＞›→·-")

    private static func titleMatch(_ name: String, in categories: [CategoryDto]) -> CategoryDto? {
        let matches = categories.filter { $0.name.caseInsensitiveCompare(name) == .orderedSame }
        if !matches.isEmpty { return matches.count == 1 ? matches.first : nil }
        guard let type = categoryType(name: name), let alias = alternateName(name, type: type) else { return nil }
        let aliases = categories.filter {
            $0.isSystem && $0.type == type && $0.name.caseInsensitiveCompare(alias) == .orderedSame
        }
        return aliases.count == 1 ? aliases.first : nil
    }

    /// 自建分类名也能包含分隔符。先匹配完整名称，重名时由父级路径限定范围。
    static func exactMatch(_ name: String, in pool: [CategoryDto]) -> CategoryDto? {
        let text = name.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !text.isEmpty else { return nil }
        if let match = titleMatch(text, in: pool) { return match }
        guard let separator = text.range(of: " / ") ?? text.rangeOfCharacter(from: pathSeparators) else { return nil }
        let parentName = text[..<separator.lowerBound].trimmingCharacters(in: .whitespacesAndNewlines)
        let childName = text[separator.upperBound...].trimmingCharacters(in: .whitespacesAndNewlines)
        guard !parentName.isEmpty, !childName.isEmpty,
              let parent = titleMatch(parentName, in: pool.filter { $0.parentId == nil }) else { return nil }
        let children = pool.filter { $0.parentId == parent.id && $0.type == parent.type }
        if let match = titleMatch(childName, in: children) { return match }

        // 旧账本中的机票船票、年终奖和二手闲置迁移过父级，仅接受记录在预置表里的历史路径。
        guard parent.isSystem else { return nil }
        let oldGroup = canonicalName(parentName, type: parent.type)
        let item = canonicalName(childName, type: parent.type)
        guard let group = categories.first(where: { group in
            group.type == parent.type && group.children.contains { $0.name == item && $0.previousParent == oldGroup }
        }), let root = pool.first(where: {
            $0.isSystem && $0.parentId == nil && $0.type == parent.type && $0.name == group.name
        }) else { return nil }
        return titleMatch(item, in: pool.filter { $0.isSystem && $0.type == parent.type && $0.parentId == root.id })
    }

    static func bestMatch(_ candidates: [String], in categories: [CategoryDto]) -> CategoryDto? {
        for name in candidates {
            if let match = exactMatch(name, in: categories) { return match }
        }
        for candidate in candidates {
            let name = candidate.trimmingCharacters(in: .whitespacesAndNewlines)
            guard name.count >= 2, name.rangeOfCharacter(from: pathSeparators) == nil else { continue }
            let matches = categories.filter {
                $0.name.count >= 2 && ($0.name.localizedCaseInsensitiveContains(name) || name.localizedCaseInsensitiveContains($0.name))
            }
            if matches.count == 1 { return matches.first }
        }
        return nil
    }
}
