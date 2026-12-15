import AppIntents
import Foundation
import UIKit
import XCTest
@testable import Yubrae

final class ExternalBillAndUpdateTests: XCTestCase {

    // MARK: - External URL Scheme Tests

    func testParseYubraeAndLegacyKairoledgerURLs() throws {
        let nowMillis: Int64 = 1_772_500_000_000

        let url1 = try XCTUnwrap(URL(string: "yubrae://addbill?money=15.50&currency=USD&type=EXPENSE&category=%E6%95%B0%E5%AD%97%E8%AE%A2%E9%98%85&account=%E7%BE%8E%E5%85%83%E8%B4%A6%E6%88%B7&remark=OpenAI%20Plus&time=1772000000&showPrompt=false"))
        let p1 = try XCTUnwrap(ExternalBillUrlParser.parse(url: url1, nowMillis: nowMillis))
        XCTAssertEqual(p1.origAmountMicros, 155_000)
        XCTAssertEqual(p1.currency, "USD")
        XCTAssertEqual(p1.type, TransactionType.EXPENSE)
        XCTAssertEqual(p1.categoryName, "数字订阅")
        XCTAssertEqual(p1.accountNameOrHint, "美元账户")
        XCTAssertEqual(p1.merchant, "OpenAI Plus")
        XCTAssertEqual(p1.note, "OpenAI Plus")
        XCTAssertEqual(p1.timestamp, 1_772_000_000_000) // 秒级自动转毫秒
        XCTAssertFalse(p1.showFloatingPrompt)

        let url2 = try XCTUnwrap(URL(string: "kairoledger://record?amount=8800&type=1&accountName=%E9%93%B6%E8%A1%8C%E5%82%A8%E8%93%84%E5%8D%A1&shopName=%E5%85%AC%E5%8F%B8%E5%8F%91%E8%96%AA"))
        let p2 = try XCTUnwrap(ExternalBillUrlParser.parse(url: url2, nowMillis: nowMillis))
        XCTAssertEqual(p2.origAmountMicros, 88_000_000)
        XCTAssertEqual(p2.type, TransactionType.INCOME)
        XCTAssertEqual(p2.accountNameOrHint, "银行储蓄卡")
        XCTAssertEqual(p2.merchant, "公司发薪")
        XCTAssertTrue(p2.showFloatingPrompt)

        // 不支持的 Scheme 与非法金额返回 nil
        XCTAssertNil(ExternalBillUrlParser.parse(urlString: "https://example.com/addbill?money=10"))
        XCTAssertNil(ExternalBillUrlParser.parse(urlString: "yubrae://addbill?money=0"))
        XCTAssertNil(ExternalBillUrlParser.parse(urlString: "yubrae://addbill?money=abc"))

        // buildURL 往返校验
        let built = try XCTUnwrap(ExternalBillUrlParser.buildURL(
            amount: "29.90",
            type: TransactionType.EXPENSE,
            currency: "CNY",
            category: "咖啡茶饮",
            account: "微信零钱",
            remark: "瑞幸生椰拿铁"
        ))
        let reparsed = try XCTUnwrap(ExternalBillUrlParser.parse(url: built))
        XCTAssertEqual(reparsed.origAmountMicros, 299_000)
        XCTAssertEqual(reparsed.categoryName, "咖啡茶饮")
        XCTAssertEqual(reparsed.accountNameOrHint, "微信零钱")
    }

    @MainActor
    func testHandleIncomingURLRecordsTransactionIntoStore() throws {
        let dir = FileManager.default.temporaryDirectory
            .appendingPathComponent("yubrae-url-test-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: dir) }

        let store = LedgerStore(storageDirectory: dir, useKeychain: false)
        let url = try XCTUnwrap(ExternalBillUrlParser.buildURL(
            amount: "36.50",
            type: TransactionType.EXPENSE,
            currency: "CNY",
            category: "外卖",
            account: "支付宝",
            remark: "午饭外卖"
        ))
        let saved = try XCTUnwrap(try store.handleIncomingURL(url))
        XCTAssertEqual(saved.origAmountMicros, 365_000)
        XCTAssertEqual(saved.sourceType, CaptureChannel.AUTO_ACCOUNTING)
        let alipay = try XCTUnwrap(store.accounts.first(where: { $0.name == "支付宝" }))
        XCTAssertEqual(alipay.balanceMicros, -365_000)
    }

    // MARK: - Local Smart Natural Language Parser Tests

    func testSmartTextBillParserMultiClauseColloquialInput() throws {
        let (accounts, aliases) = DefaultSeedData.makeDefaultAccounts()
        let categories = DefaultSeedData.makeDefaultCategories()
        let tz = TimeZone(secondsFromGMT: 8 * 3600)!
        var cal = Calendar(identifier: .gregorian)
        cal.timeZone = tz
        let anchorDate = try XCTUnwrap(cal.date(from: DateComponents(year: 2026, month: 6, day: 15, hour: 14, minute: 0)))
        let anchorMillis = Int64((anchorDate.timeIntervalSince1970 * 1000.0).rounded())

        let input = "昨天晚上用微信买瑞幸咖啡35块5，然后滴滴打车42元，今天上午发工资8000，再从银行储蓄卡转到支付宝500元"
        let drafts = SmartTextBillParser.parseLocalBatch(
            text: input,
            accounts: accounts,
            categories: categories,
            aliases: aliases,
            nowMillis: anchorMillis,
            timeZone: tz
        )

        XCTAssertEqual(drafts.count, 4)

        // 1. 昨天晚上 瑞幸咖啡 35.50 微信
        XCTAssertEqual(drafts[0].type, TransactionType.EXPENSE)
        XCTAssertEqual(drafts[0].origAmountMicros, 355_000)
        XCTAssertEqual(drafts[0].origCurrency, "CNY")
        XCTAssertEqual(drafts[0].categoryName, "咖啡茶饮")
        XCTAssertEqual(drafts[0].accountId, accounts.first(where: { $0.name == "微信零钱" })?.id)
        let day0 = cal.component(.day, from: Date(timeIntervalSince1970: Double(drafts[0].timestamp) / 1000.0))
        XCTAssertEqual(day0, 14) // 昨天

        // 2. 滴滴打车 42.00（继承昨天偏移）
        XCTAssertEqual(drafts[1].type, TransactionType.EXPENSE)
        XCTAssertEqual(drafts[1].origAmountMicros, 420_000)
        XCTAssertEqual(drafts[1].categoryName, "打车")
        let day1 = cal.component(.day, from: Date(timeIntervalSince1970: Double(drafts[1].timestamp) / 1000.0))
        XCTAssertEqual(day1, 14)

        // 3. 今天上午 发工资 8000
        XCTAssertEqual(drafts[2].type, TransactionType.INCOME)
        XCTAssertEqual(drafts[2].origAmountMicros, 80_000_000)
        XCTAssertEqual(drafts[2].categoryName, "工作薪酬")
        let day2 = cal.component(.day, from: Date(timeIntervalSince1970: Double(drafts[2].timestamp) / 1000.0))
        XCTAssertEqual(day2, 15)

        // 4. 从银行储蓄卡转到支付宝 500
        XCTAssertEqual(drafts[3].type, TransactionType.TRANSFER)
        XCTAssertEqual(drafts[3].origAmountMicros, 5_000_000)
        XCTAssertEqual(drafts[3].accountId, accounts.first(where: { $0.name == "银行储蓄卡" })?.id)
        XCTAssertEqual(drafts[3].toAccountId, accounts.first(where: { $0.name == "支付宝" })?.id)
    }

    func testSmartTextBillParserForeignCurrency() {
        let (accounts, aliases) = DefaultSeedData.makeDefaultAccounts()
        let categories = DefaultSeedData.makeDefaultCategories()
        let drafts = SmartTextBillParser.parseLocalBatch(
            text: "OpenAI 订阅 $20.00",
            accounts: accounts,
            categories: categories,
            aliases: aliases
        )
        XCTAssertEqual(drafts.count, 1)
        XCTAssertEqual(drafts[0].origCurrency, "USD")
        XCTAssertEqual(drafts[0].origAmountMicros, 200_000)
        XCTAssertEqual(drafts[0].categoryName, "AI云服务")
        XCTAssertEqual(drafts[0].accountId, accounts.first(where: { $0.currencyCode == "USD" })?.id)
    }

    func testSmartInputMatchesCurrentAndPreviousTitlesInTheRightDirection() throws {
        let (accounts, aliases) = DefaultSeedData.makeDefaultAccounts()
        let presets = DefaultSeedData.makeDefaultCategories()
        let custom = CategoryDto(id: 9_999, name: "工资薪金", type: TransactionType.EXPENSE, isSystem: false)
        let cases = [
            ("聚餐请客", "聚餐宴请"), ("昨天买日用品", "家居日用"), ("买了机票", "机票船票"),
            ("昨天续费影音会员", "影音会员"), ("ai与云服务", "AI云服务"), ("本月工作补贴", "工作补贴"),
            ("年终奖", "年终奖"), ("昨天闲置转卖", "闲置转卖"), ("二手闲置", "闲置转卖"),
            ("收到费用报销", "费用报销"), ("工资薪金", "工作薪酬")
        ]
        for (text, name) in cases {
            let expected = try XCTUnwrap(presets.first { $0.name == name }, name)
            let drafts = SmartTextBillParser.parseLocalBatch(
                text: "\(text) 88元", accounts: accounts, categories: [custom] + presets, aliases: aliases
            )
            XCTAssertEqual(drafts.count, 1, text)
            let draft = try XCTUnwrap(drafts.first, text)
            XCTAssertEqual(draft.categoryId, expected.id, text)
            XCTAssertEqual(draft.type, expected.type, text)
        }
    }

    func testCategoryPathsDisambiguateNamesAndFollowMovedPresets() throws {
        var categories = DefaultSeedData.makeDefaultCategories()
        let expense = TransactionType.EXPENSE
        let shopping = try XCTUnwrap(categories.first { $0.name == "日用购物" })
        let transport = try XCTUnwrap(categories.first { $0.name == "交通出行" })
        categories.append(CategoryDto(id: 9_901, parentId: shopping.id, name: "周末", type: expense, isSystem: false))
        categories.append(CategoryDto(id: 9_902, parentId: transport.id, name: "周末", type: expense, isSystem: false))
        XCTAssertNil(PresetCatalog.bestMatch(["周末"], in: categories))
        XCTAssertNil(PresetCatalog.bestMatch(["会员"], in: categories))
        XCTAssertNil(PresetCatalog.bestMatch(["日用购物 / 打车"], in: categories))
        XCTAssertEqual(PresetCatalog.exactMatch("交通出行 / 周末", in: categories)?.id, 9_902)
        XCTAssertEqual(PresetCatalog.path(for: try XCTUnwrap(categories.last), in: categories), "交通出行 / 周末")
        for (path, name) in [
            ("交通出行 / 网约打车", "打车"), ("差旅住宿/机票船票", "机票船票"),
            ("工资薪金 > 年终奖", "年终奖"), ("兼职副业 → 二手闲置", "闲置转卖")
        ] {
            XCTAssertEqual(PresetCatalog.exactMatch(path, in: categories)?.name, name, path)
        }
        let input = SmartTextBillParser.parseLocalBatch(text: "日用购物 / 周末 30元", accounts: [], categories: categories)
        XCTAssertEqual(input.first?.categoryId, 9_901)
    }

    func testProductKeywordsBeatPlatformsAndDeliveryAddresses() {
        let categories = DefaultSeedData.makeDefaultCategories()
        for (merchant, item, expected) in [
            ("京东", "购买笔记本电脑", "手机电脑"), ("淘宝", "iPhone 手机壳", "数码配件"),
            ("支付宝", "手机充值", "话费宽带"), ("手机银行", "国家电网缴费", "水电燃气"),
            ("山姆会员商店", "会员专属 抽纸", "家居日用"), ("拼多多", "五星酒店同款浴巾 收货地址：人民医院地铁站", "家居日用"),
            ("淘宝", "儿童地铁玩具", "童装玩具"), ("停车费", "停车场服务费", "停车路费"),
            ("滴滴打车费", "车费", "打车"), ("携程旅行", "高铁火车票", "高铁火车"),
            ("飞猪", "预订飞机票", "机票船票"), ("同程旅行", "景区门票", "景点门票"),
            ("医保缴费", "城乡医疗保险", "医疗保险"), ("Lawson", "消费", "超市购物"),
            ("Uber Eats", "消费", "外卖"), ("AWS", "消费", "AI云服务")
        ] {
            let selected = SmartTextBillParser.inferCategory(
                type: TransactionType.EXPENSE, merchant: merchant, fullText: item, categories: categories
            )
            XCTAssertEqual(selected?.name, expected, "\(merchant) \(item)")
        }
    }

    func testRefundUsesOnlyAmountReceivedAndRejectsUnsettledNotifications() throws {
        let categories = DefaultSeedData.makeDefaultCategories()
        for text in ["原消费100元，退款到账20元", "原消费100元，退款已入账金额：20", "【招商银行】您账户1234消费100元，商户：闲鱼，退款到账20元"] {
            let drafts = SmartTextBillParser.parseLocalBatch(text: text, accounts: [], categories: categories)
            XCTAssertEqual(drafts.count, 1, text)
            let draft = try XCTUnwrap(drafts.first)
            XCTAssertEqual(draft.origAmountMicros, 200_000)
            XCTAssertEqual(draft.type, TransactionType.INCOME)
            XCTAssertEqual(draft.categoryName, "购物退款")
        }
        let receipt = try XCTUnwrap(SmartTextBillParser.parseReceiptOcrText(
            "支付成功\n实付金额100元\n退款到账20.00元", accounts: [], categories: categories
        ))
        XCTAssertEqual(receipt.origAmountMicros, 200_000)
        XCTAssertEqual(receipt.type, TransactionType.INCOME)
        for text in ["支付成功\n付款失败，未支付88.00元", "待付款88元", "退款处理中88元", "退款成功88元，预计3个工作日到账"] {
            XCTAssertTrue(SmartTextBillParser.isNoise(text), text)
        }
    }

    func testCategorySearchAndSuggestionsAcceptPresetAliasesOnlyForSystemCategories() {
        let categories = DefaultSeedData.makeDefaultCategories()
        let expense = TransactionType.EXPENSE
        let results = IOSRecordUsageRanker.searchCategories(query: "数字订阅", type: expense, categories: categories)
        XCTAssertEqual(results.first?.category.name, "数字服务")
        XCTAssertTrue(results.contains { $0.category.name == "AI云服务" })
        XCTAssertTrue(IOSRecordUsageRanker.hasExactCategoryName(name: "ai与云服务", type: expense, categories: categories))
        let custom = CategoryDto(id: 1, name: "数字服务", type: expense, isSystem: false)
        XCTAssertFalse(IOSRecordUsageRanker.hasExactCategoryName(name: "数字订阅", type: expense, categories: [custom]))
        XCTAssertTrue(IOSRecordUsageRanker.searchCategories(query: "数字订阅", type: expense, categories: [custom]).isEmpty)
        XCTAssertEqual(IOSRecordUsageRanker.suggestCategoryStyle(name: "影音音乐").icon, "music_note")
        XCTAssertEqual(IOSRecordUsageRanker.suggestCategoryIconCandidates(name: "影音会员").first, "music_note")
        XCTAssertEqual(IOSRecordUsageRanker.suggestCategoryStyle(name: "影音会员", parent: custom).colorHex, custom.colorHex)
    }

    func testTagSuggestionsAndHistoricalTagsRespectCustomStyles() throws {
        XCTAssertEqual(IOSRecordUsageRanker.canonicalTagGroups, ["使用场景", "消费对象", "消费特点", "结算与税务", "渠道平台", "自定义"])
        for tag in DefaultSeedData.makeDefaultTags() {
            let style = IOSRecordUsageRanker.suggestTagStyle(name: tag.name)
            XCTAssertEqual(style.icon, tag.icon, tag.name)
            XCTAssertEqual(style.colorHex, tag.colorHex, tag.name)
            XCTAssertEqual(IOSRecordUsageRanker.suggestTagGroup(name: tag.name), tag.groupName, tag.name)
        }
        XCTAssertEqual(IOSRecordUsageRanker.suggestTagStyle(name: "饿了么外卖").icon, "tag_ele")
        XCTAssertEqual(IOSRecordUsageRanker.suggestTagStyle(name: "山姆会员").icon, "tag_sams")
        XCTAssertEqual(IOSRecordUsageRanker.suggestTagStyle(name: "外卖").icon, "delivery_dining")
        XCTAssertEqual(IOSRecordUsageRanker.suggestTagGroup(name: "旅行淘宝"), "渠道平台")
        XCTAssertEqual(IOSRecordUsageRanker.suggestTagGroup(name: "日常手冲咖啡"), "自定义")
        XCTAssertEqual(IOSRecordUsageRanker.resolvedTagIcon(name: "饿了么", icon: "tag_eleme"), "tag_ele")

        let history = TransactionDto(
            type: TransactionType.EXPENSE, timestamp: 100, origAmountMicros: 10_000, origCurrency: "CNY",
            accountId: 1, accountAmountMicros: 10_000, accountCurrency: "CNY", tags: "饿了么,山姆,得物"
        )
        let tags = [
            TagDto(id: 1, name: "山姆", groupName: "自定义", isSystem: false),
            TagDto(id: 2, name: "得物", groupName: "收藏", colorHex: 0xFF123456, isSystem: false, icon: "star")
        ]
        let browser = IOSRecordUsageRanker.buildTagBrowserData(
            query: "", selectedGroup: nil, availableTags: tags, selectedTagNames: [], allTransactions: [history]
        )
        let platforms = try XCTUnwrap(browser.sections.first { $0.groupName == "渠道平台" })
        XCTAssertEqual(Set(platforms.tags.map(\.icon)), ["tag_ele", "tag_sams"])
        let custom = try XCTUnwrap(browser.flatFiltered.first { $0.name == "得物" })
        XCTAssertEqual(custom.groupName, "收藏")
        XCTAssertEqual(custom.icon, "star")
        XCTAssertEqual(custom.colorHex, 0xFF123456)
    }

    // MARK: - WebDAV Multi-Status XML Parsing Tests

    func testWebDavMultiStatusXmlParsing() throws {
        let xml = """
        <?xml version="1.0" encoding="utf-8"?>
        <D:multistatus xmlns:D="DAV:">
          <D:response>
            <D:href>/dav/Yubrae/</D:href>
            <D:propstat><D:prop><D:resourcetype><D:collection/></D:resourcetype></D:prop></D:propstat>
          </D:response>
          <d:response xmlns:d="DAV:">
            <d:href>/dav/Yubrae/yubrae_backup_20260501_100000_000.klbk</d:href>
            <d:propstat>
              <d:prop>
                <d:getcontentlength>1024</d:getcontentlength>
                <d:getlastmodified>Fri, 01 May 2026 10:00:00 GMT</d:getlastmodified>
                <d:resourcetype/>
              </d:prop>
            </d:propstat>
          </d:response>
          <response>
            <href>/dav/Yubrae/yubrae_backup_20260502_120000_000.klbk</href>
            <propstat>
              <prop>
                <getcontentlength>2048</getcontentlength>
                <getlastmodified>Sat, 02 May 2026 12:00:00 GMT</getlastmodified>
                <resourcetype/>
              </prop>
            </propstat>
          </response>
          <D:response>
            <D:href>/dav/Yubrae/readme.txt</D:href>
            <D:propstat><D:prop><D:getcontentlength>12</D:getcontentlength></D:prop></D:propstat>
          </D:response>
        </D:multistatus>
        """
        let dirURL = try XCTUnwrap(URL(string: "https://dav.jianguoyun.com/dav/Yubrae/"))
        let files = WebDavClient.parseMultiStatusXML(xml, dirURL: dirURL)
        XCTAssertEqual(files.count, 2)
        XCTAssertEqual(files[0].name, "yubrae_backup_20260502_120000_000.klbk")
        XCTAssertEqual(files[0].sizeBytes, 2048)
        XCTAssertEqual(files[1].name, "yubrae_backup_20260501_100000_000.klbk")
        XCTAssertEqual(files[1].sizeBytes, 1024)
    }

    // MARK: - AppUpdateChecker Semver, Mirror & IPA Matching Tests

    func testSemverComparisonAndMirrorValidation() {
        XCTAssertEqual(AppUpdateChecker.compareVersions("v1.10.0", "1.2.0"), 1)
        XCTAssertEqual(AppUpdateChecker.compareVersions("1.1.0", "v1.1.0-debug"), 0)
        XCTAssertEqual(AppUpdateChecker.compareVersions("v1.1.0-perf", "1.1.0"), 0)
        XCTAssertEqual(AppUpdateChecker.compareVersions("1.2.0", "1.2.0-beta.1"), 1)
        XCTAssertEqual(AppUpdateChecker.compareVersions("1.2.0-beta.1", "1.2.0"), -1)
        XCTAssertEqual(AppUpdateChecker.compareVersions("1.0.9", "1.1.0"), -1)

        XCTAssertEqual(AppUpdateChecker.validateMirrorPrefix(""), .valid(normalizedPrefix: ""))
        XCTAssertEqual(
            AppUpdateChecker.validateMirrorPrefix("https://gh-proxy.com"),
            .valid(normalizedPrefix: "https://gh-proxy.com/")
        )
        if case .invalid = AppUpdateChecker.validateMirrorPrefix("http://example.com/") {
            // expected
        } else {
            XCTFail("Non-HTTPS remote mirror must be rejected")
        }
        if case .invalid = AppUpdateChecker.validateMirrorPrefix("https://gh-proxy.com/?a=1") {
            // expected
        } else {
            XCTFail("Mirror with query string must be rejected")
        }
    }

    func testIpaAssetMatchingAndReleaseEvaluation() {
        let release = GitHubReleaseDto(
            tagName: "v1.2.0",
            name: "余白 v1.2.0 双端互通版",
            body: "- 新增 iOS 原生版\n- 支持 WebDAV 与 .klbk 双向同步",
            draft: false,
            prerelease: false,
            publishedAt: "2026-06-01T08:00:00Z",
            htmlUrl: "https://github.com/Agonie0v0/yubrae/releases/tag/v1.2.0",
            assets: [
                GitHubReleaseAssetDto(name: "yubrae-v1.2.0-release.apk", size: 12_000_000, browserDownloadUrl: "https://github.com/Agonie0v0/yubrae/releases/download/v1.2.0/yubrae-v1.2.0-release.apk"),
                GitHubReleaseAssetDto(name: "Yubrae-simulator.ipa", size: 8_000_000, browserDownloadUrl: "https://github.com/Agonie0v0/yubrae/releases/download/v1.2.0/Yubrae-simulator.ipa"),
                GitHubReleaseAssetDto(name: "yubrae-v1.2.0-ios-unsigned.ipa", size: 9_500_000, browserDownloadUrl: "https://github.com/Agonie0v0/yubrae/releases/download/v1.2.0/yubrae-v1.2.0-ios-unsigned.ipa"),
                GitHubReleaseAssetDto(name: "SHA256SUMS.txt", size: 256, browserDownloadUrl: "https://github.com/Agonie0v0/yubrae/releases/download/v1.2.0/SHA256SUMS.txt")
            ]
        )

        let result = AppUpdateChecker.evaluateRelease(
            release,
            currentVersion: "1.1.0",
            mirrorPrefix: "https://gh-proxy.com"
        )
        guard case .updateAvailable(let info) = result else {
            return XCTFail("Expected updateAvailable, got \(result)")
        }
        let expectedDirectUrl = "https://github.com/Agonie0v0/yubrae/releases/download/v1.2.0/yubrae-v1.2.0-ios-unsigned.ipa"
        XCTAssertEqual(info.versionName, "1.2.0")
        XCTAssertEqual(info.ipaAssetName, "yubrae-v1.2.0-ios-unsigned.ipa")
        XCTAssertEqual(info.ipaDownloadUrl, expectedDirectUrl)
        XCTAssertEqual(
            AppUpdateChecker.applyMirrorPrefix(rawUrl: expectedDirectUrl, mirrorPrefix: "https://gh-proxy.com"),
            "https://gh-proxy.com/\(expectedDirectUrl)"
        )
        XCTAssertEqual(
            AppUpdateChecker.applyMirrorPrefix(rawUrl: expectedDirectUrl, mirrorPrefix: "https://mirror-b.example.com/"),
            "https://mirror-b.example.com/\(expectedDirectUrl)"
        )
        XCTAssertEqual(info.htmlUrl, "https://github.com/Agonie0v0/yubrae/releases/tag/v1.2.0")
        XCTAssertNotNil(info.sha256AssetUrl)

        let upToDate = AppUpdateChecker.evaluateRelease(release, currentVersion: "1.2.0")
        XCTAssertEqual(upToDate, .upToDate(currentVersion: "1.2.0", latestTag: "v1.2.0"))
    }

    // MARK: - RootTab Navigation & YubraeTab Tests

    func testYubraeTabOrderingMetadataAndShiftedBounds() {
        XCTAssertEqual(YubraeTab.allCases, [.transactions, .assets, .stats, .mine])
        XCTAssertEqual(YubraeTab.allCases.map(\.rawValue), [0, 1, 2, 3])

        for tab in YubraeTab.allCases {
            XCTAssertFalse(tab.title.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
            XCTAssertFalse(tab.systemImage.isEmpty)
            XCTAssertFalse(tab.selectedSystemImage.isEmpty)
        }

        XCTAssertEqual(YubraeTab.transactions.title, "明细")
        XCTAssertEqual(YubraeTab.assets.title, "资产")
        XCTAssertEqual(YubraeTab.stats.title, "统计")
        XCTAssertEqual(YubraeTab.mine.title, "我的")

        // 首尾越界钳制
        XCTAssertEqual(YubraeTab.transactions.shifted(by: -1), .transactions)
        XCTAssertEqual(YubraeTab.transactions.shifted(by: -99), .transactions)
        XCTAssertEqual(YubraeTab.transactions.shifted(by: Int.min), .transactions)
        XCTAssertEqual(YubraeTab.mine.shifted(by: 1), .mine)
        XCTAssertEqual(YubraeTab.mine.shifted(by: 99), .mine)
        XCTAssertEqual(YubraeTab.mine.shifted(by: Int.max), .mine)

        // 中间下标与跨步切换
        XCTAssertEqual(YubraeTab.transactions.shifted(by: 1), .assets)
        XCTAssertEqual(YubraeTab.transactions.shifted(by: 3), .mine)
        XCTAssertEqual(YubraeTab.transactions.shifted(by: 10), .mine)
        XCTAssertEqual(YubraeTab.assets.shifted(by: -1), .transactions)
        XCTAssertEqual(YubraeTab.assets.shifted(by: 0), .assets)
        XCTAssertEqual(YubraeTab.assets.shifted(by: 1), .stats)
        XCTAssertEqual(YubraeTab.stats.shifted(by: -1), .assets)
        XCTAssertEqual(YubraeTab.stats.shifted(by: 1), .mine)
        XCTAssertEqual(YubraeTab.mine.shifted(by: -1), .stats)
        XCTAssertEqual(YubraeTab.mine.shifted(by: -10), .transactions)
    }

    // MARK: - Smart Text Chinese Numerals (Issue #4)

    func testSmartTextParserHandlesChineseNumeralsAndProtectsNonMoneyTokens() {
        let (accounts, aliases) = DefaultSeedData.makeDefaultAccounts()
        let categories = DefaultSeedData.makeDefaultCategories()
        let tz = TimeZone(secondsFromGMT: 8 * 3600)!
        let nowMs: Int64 = 1_763_899_200_000

        let cnSubway = SmartTextBillParser.parseLocalBatch(
            text: "今天地铁花了九块钱",
            accounts: accounts,
            categories: categories,
            aliases: aliases,
            nowMillis: nowMs,
            timeZone: tz
        )
        XCTAssertEqual(cnSubway.count, 1)
        XCTAssertEqual(cnSubway[0].type, TransactionType.EXPENSE)
        XCTAssertEqual(cnSubway[0].origCurrency, "CNY")
        XCTAssertEqual(cnSubway[0].origAmountMicros, MoneyAmount.parseToMicros("9.00"))
        XCTAssertEqual(cnSubway[0].merchant, "地铁")

        let arabicSubway = SmartTextBillParser.parseLocalBatch(
            text: "今天地铁花了9块钱",
            accounts: accounts,
            categories: categories,
            aliases: aliases,
            nowMillis: nowMs,
            timeZone: tz
        )
        XCTAssertEqual(arabicSubway.count, 1)
        XCTAssertEqual(arabicSubway[0].origAmountMicros, MoneyAmount.parseToMicros("9.00"))
        XCTAssertEqual(arabicSubway[0].merchant, "地铁")

        let frac = SmartTextBillParser.parseLocalBatch(
            text: "瑞幸咖啡花了九块五",
            accounts: accounts,
            categories: categories,
            aliases: aliases,
            nowMillis: nowMs,
            timeZone: tz
        )
        XCTAssertEqual(frac.first?.origAmountMicros, MoneyAmount.parseToMicros("9.50"))

        let jiao = SmartTextBillParser.parseLocalBatch(
            text: "便利店五毛钱",
            accounts: accounts,
            categories: categories,
            aliases: aliases,
            nowMillis: nowMs,
            timeZone: tz
        )
        XCTAssertEqual(jiao.first?.origAmountMicros, MoneyAmount.parseToMicros("0.50"))

        let brand = SmartTextBillParser.parseLocalBatch(
            text: "在九毛九花了八十八",
            accounts: accounts,
            categories: categories,
            aliases: aliases,
            nowMillis: nowMs,
            timeZone: tz
        )
        XCTAssertEqual(brand.count, 1)
        XCTAssertEqual(brand[0].origAmountMicros, MoneyAmount.parseToMicros("88.00"))
        XCTAssertTrue(brand[0].merchant.contains("九毛九"))

        let weekday = SmartTextBillParser.parseLocalBatch(
            text: "星期三麦当劳花了三十八块五",
            accounts: accounts,
            categories: categories,
            aliases: aliases,
            nowMillis: nowMs,
            timeZone: tz
        )
        XCTAssertEqual(weekday.first?.origAmountMicros, MoneyAmount.parseToMicros("38.50"))

        let classifier = SmartTextBillParser.parseLocalBatch(
            text: "买了一块面包花了十二块钱",
            accounts: accounts,
            categories: categories,
            aliases: aliases,
            nowMillis: nowMs,
            timeZone: tz
        )
        XCTAssertEqual(classifier.first?.origAmountMicros, MoneyAmount.parseToMicros("12.00"))

        let fx = SmartTextBillParser.parseLocalBatch(
            text: "亚马逊十美元",
            accounts: accounts,
            categories: categories,
            aliases: aliases,
            nowMillis: nowMs,
            timeZone: tz
        )
        XCTAssertEqual(fx.first?.origCurrency, "USD")
        XCTAssertEqual(fx.first?.origAmountMicros, MoneyAmount.parseToMicros("10.00"))

        let nonMoney = SmartTextBillParser.parseLocalBatch(
            text: "今天加班花了三个小时",
            accounts: accounts,
            categories: categories,
            aliases: aliases,
            nowMillis: nowMs,
            timeZone: tz
        )
        XCTAssertTrue(nonMoney.isEmpty)
    }

    // MARK: - Release Notes Markdown Formatter Tests

    func testReleaseNotesFormatterCleansMarkdownAndParsesAttributedLines() {
        let raw = """
        ## What's Changed\r
        ### **核心体验优化**\r
        - **双端互通**：支持 `.klbk` 加密备份与 [WebDAV 指南](https://example.com/webdav)\r
          * 嵌套要点说明\r
        * 修复残留 **未闭合加粗\r
        - 说明 ** 孤立星号\r
        ---\r
        ****\r
        **Full Changelog**: https://github.com/Agonie0v0/yubrae/compare/v1.2.1...v1.2.2
        """

        let lines = YubraeReleaseNotesFormatter.attributedLines(raw)
        let plain = YubraeReleaseNotesFormatter.cleanedPlainText(raw)

        XCTAssertEqual(lines.count, 7)
        XCTAssertFalse(plain.contains("**"))
        XCTAssertFalse(plain.contains("##"))
        XCTAssertEqual(plain, lines.map { String($0.characters) }.joined(separator: "\n"))

        // 1. 标题行解析为加粗且剥离 ## / ###
        XCTAssertEqual(String(lines[0].characters), "What's Changed")
        XCTAssertTrue(lines[0].runs.contains { $0.inlinePresentationIntent?.contains(.stronglyEmphasized) == true })

        XCTAssertEqual(String(lines[1].characters), "核心体验优化")
        XCTAssertTrue(lines[1].runs.contains { $0.inlinePresentationIntent?.contains(.stronglyEmphasized) == true })

        // 2. 列表行转换圆点、加粗、行内代码与链接文本
        XCTAssertEqual(String(lines[2].characters), "• 双端互通：支持 .klbk 加密备份与 WebDAV 指南")
        XCTAssertTrue(lines[2].runs.contains {
            String(lines[2][$0.range].characters) == "双端互通"
                && $0.inlinePresentationIntent?.contains(.stronglyEmphasized) == true
        })
        XCTAssertTrue(lines[2].runs.contains {
            String(lines[2][$0.range].characters) == ".klbk"
                && $0.inlinePresentationIntent?.contains(.code) == true
        })

        // 3. 缩进子列表保留两格缩进
        XCTAssertEqual(String(lines[3].characters), "  • 嵌套要点说明")

        // 4. 残留未闭合 ** 与孤立 ** 均被剥离且折叠多余空格
        XCTAssertEqual(String(lines[4].characters), "• 修复残留 未闭合加粗")
        XCTAssertFalse(String(lines[4].characters).contains("**"))
        XCTAssertEqual(String(lines[5].characters), "• 说明 孤立星号")
        XCTAssertFalse(String(lines[5].characters).contains("**"))

        // 5. GitHub 自动生成的 Full Changelog 行无裸露 ** 且保留完整链接
        XCTAssertEqual(
            String(lines[6].characters),
            "Full Changelog: https://github.com/Agonie0v0/yubrae/compare/v1.2.1...v1.2.2"
        )
        XCTAssertTrue(lines[6].runs.contains {
            String(lines[6][$0.range].characters) == "Full Changelog"
                && $0.inlinePresentationIntent?.contains(.stronglyEmphasized) == true
        })

        // 空输入与纯空白返回空
        XCTAssertEqual(YubraeReleaseNotesFormatter.cleanedPlainText("  \n\r\n  "), "")
        XCTAssertTrue(YubraeReleaseNotesFormatter.attributedLines("   \n  ").isEmpty)
    }

    // MARK: - Smart Input Launch & Receipt Vision Intent Tests (Issue #5)

    func testSmartInputLaunchURLParsing() throws {
        let smartPhotoURL = try XCTUnwrap(URL(string: "yubrae://smartinput?mode=photo&autoPick=true&autoParse=true"))
        let smartPhotoReq = try XCTUnwrap(ExternalBillUrlParser.parseSmartInputLaunch(url: smartPhotoURL))
        XCTAssertEqual(smartPhotoReq.initialMode, .receiptImage)
        XCTAssertTrue(smartPhotoReq.autoOpenPhotoPicker)
        XCTAssertTrue(smartPhotoReq.autoParseOnPick)

        let receiptURL = try XCTUnwrap(URL(string: "yubrae://receipt"))
        let receiptReq = try XCTUnwrap(ExternalBillUrlParser.parseSmartInputLaunch(url: receiptURL))
        XCTAssertEqual(receiptReq.initialMode, .receiptImage)
        XCTAssertTrue(receiptReq.autoOpenPhotoPicker)
        XCTAssertTrue(receiptReq.autoParseOnPick)

        let legacyScanURL = try XCTUnwrap(URL(string: "kairoledger://scan?autoParse=false"))
        let legacyScanReq = try XCTUnwrap(ExternalBillUrlParser.parseSmartInputLaunch(url: legacyScanURL))
        XCTAssertEqual(legacyScanReq.initialMode, .receiptImage)
        XCTAssertTrue(legacyScanReq.autoOpenPhotoPicker)
        XCTAssertFalse(legacyScanReq.autoParseOnPick)

        let smartTextURL = try XCTUnwrap(URL(string: "yubrae://smartinput"))
        let smartTextReq = try XCTUnwrap(ExternalBillUrlParser.parseSmartInputLaunch(url: smartTextURL))
        XCTAssertEqual(smartTextReq.initialMode, .text)
        XCTAssertFalse(smartTextReq.autoOpenPhotoPicker)
        XCTAssertFalse(smartTextReq.autoParseOnPick)

        let addBillURL = try XCTUnwrap(URL(string: "yubrae://addbill?money=28.50&type=EXPENSE"))
        XCTAssertNil(ExternalBillUrlParser.parseSmartInputLaunch(url: addBillURL))

        let webURL = try XCTUnwrap(URL(string: "https://example.com/receipt"))
        XCTAssertNil(ExternalBillUrlParser.parseSmartInputLaunch(url: webURL))
    }

    @MainActor
    func testLedgerStoreSmartInputLaunchRequestFlow() throws {
        let dir = FileManager.default.temporaryDirectory
            .appendingPathComponent("yubrae-smart-input-test-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: dir) }

        let store = LedgerStore(storageDirectory: dir, useKeychain: false)
        XCTAssertNil(store.pendingSmartInputLaunch)

        store.requestSmartInputLaunch(
            mode: .receiptImage,
            autoOpenPhotoPicker: true,
            autoParseOnPick: true
        )

        let pending = try XCTUnwrap(store.pendingSmartInputLaunch)
        XCTAssertEqual(pending.initialMode, .receiptImage)
        XCTAssertTrue(pending.autoOpenPhotoPicker)
        XCTAssertTrue(pending.autoParseOnPick)

        let consumed = try XCTUnwrap(store.consumePendingSmartInputLaunch())
        XCTAssertEqual(consumed, pending)
        XCTAssertNil(store.pendingSmartInputLaunch)
        XCTAssertNil(store.consumePendingSmartInputLaunch())
    }

    func testReceiptImageNormalizerResizesAndConvertsToJPEG() throws {
        let renderer = UIGraphicsImageRenderer(size: CGSize(width: 2000, height: 1000))
        let pngData = renderer.pngData { context in
            UIColor.systemBlue.setFill()
            context.fill(CGRect(x: 0, y: 0, width: 2000, height: 1000))
        }
        XCTAssertFalse(pngData.isEmpty)

        let normalized = try XCTUnwrap(
            YubraeReceiptImageNormalizer.prepareForVision(
                data: pngData,
                fallbackMimeType: "image/png",
                maxDimension: 1600
            )
        )
        XCTAssertEqual(normalized.mimeType, "image/jpeg")
        XCTAssertFalse(normalized.data.isEmpty)

        let outputImage = try XCTUnwrap(UIImage(data: normalized.data))
        let maxSide = max(outputImage.size.width, outputImage.size.height)
        XCTAssertLessThanOrEqual(maxSide, 1600)
        XCTAssertEqual(outputImage.size.width, 1600, accuracy: 1)
        XCTAssertEqual(outputImage.size.height, 800, accuracy: 1)

        XCTAssertNil(YubraeReceiptImageNormalizer.prepareForVision(data: Data()))

        let unreadable = Data([0x01, 0x02, 0x03, 0x04])
        let fallbackHeic = try XCTUnwrap(
            YubraeReceiptImageNormalizer.prepareForVision(
                data: unreadable,
                fallbackMimeType: " image/heic "
            )
        )
        XCTAssertEqual(fallbackHeic.data, unreadable)
        XCTAssertEqual(fallbackHeic.mimeType, "image/heic")

        let fallbackBlank = try XCTUnwrap(
            YubraeReceiptImageNormalizer.prepareForVision(
                data: unreadable,
                fallbackMimeType: "  "
            )
        )
        XCTAssertEqual(fallbackBlank.data, unreadable)
        XCTAssertEqual(fallbackBlank.mimeType, "image/jpeg")
    }

    @MainActor
    func testPickPhotoAndReceiptImageIntents() async throws {
        _ = YubraeRuntime.sharedStore.consumePendingSmartInputLaunch()
        defer { _ = YubraeRuntime.sharedStore.consumePendingSmartInputLaunch() }

        XCTAssertFalse(YubraeReceiptImageIntent.openAppWhenRun)
        XCTAssertTrue(YubraePickPhotoReceiptIntent.openAppWhenRun)

        _ = try await YubraePickPhotoReceiptIntent().perform()
        let pending = try XCTUnwrap(YubraeRuntime.sharedStore.pendingSmartInputLaunch)
        XCTAssertEqual(pending.initialMode, .receiptImage)
        XCTAssertTrue(pending.autoOpenPhotoPicker)
        XCTAssertTrue(pending.autoParseOnPick)

        let consumed = YubraeRuntime.sharedStore.consumePendingSmartInputLaunch()
        XCTAssertEqual(consumed, pending)
        XCTAssertNil(YubraeRuntime.sharedStore.pendingSmartInputLaunch)

        XCTAssertTrue(YubraeReceiptImageIntent.missingImageGuidance.contains("相册"))
        XCTAssertTrue(YubraeReceiptImageIntent.missingImageGuidance.contains("选择照片"))

        let receiptIntent = YubraeReceiptImageIntent()
        _ = try await receiptIntent.perform()
    }

    // MARK: - QuickExprEvaluator Direct Evaluation & Period Pickers Tests (Issues #6, #9, #10, #11)

    func testQuickExprEvaluatorDirectOperatorEvaluation() {
        XCTAssertTrue(QuickExprEvaluator.containsOperator("120+35×2"))
        XCTAssertEqual(QuickExprEvaluator.evaluateToMicros("120+35×2"), 1_900_000)

        XCTAssertTrue(QuickExprEvaluator.containsOperator("50+"))
        XCTAssertEqual(QuickExprEvaluator.evaluateToMicros("50+"), 500_000)

        XCTAssertTrue(QuickExprEvaluator.containsOperator("10÷0"))
        XCTAssertNil(QuickExprEvaluator.evaluateToMicros("10÷0"))

        XCTAssertTrue(QuickExprEvaluator.containsOperator("10-20"))
        XCTAssertNil(QuickExprEvaluator.evaluateToMicros("10-20"))

        XCTAssertNil(QuickExprEvaluator.evaluateToMicros("10-10"))
        XCTAssertFalse(QuickExprEvaluator.containsOperator("-10"))
        XCTAssertFalse(QuickExprEvaluator.containsOperator("88.50"))
    }

    func testYubraePeriodHelperWeekYearAndSummary() throws {
        let tz = try XCTUnwrap(TimeZone(secondsFromGMT: 8 * 3600))
        let cal = YubraePeriodHelper.sundayCalendar(timeZone: tz)
        XCTAssertEqual(cal.firstWeekday, 1)
        XCTAssertEqual(cal.minimumDaysInFirstWeek, 1)

        // 1. 普通周（2026-11-25 周三 -> 周日 11/22 ~ 周六 11/28）
        let wed = try XCTUnwrap(cal.date(from: DateComponents(year: 2026, month: 11, day: 25, hour: 14, minute: 30)))
        let normalBounds = YubraePeriodHelper.weekBounds(for: wed, calendar: cal)
        let normalStart = cal.dateComponents([.year, .month, .day, .weekday], from: normalBounds.start)
        let normalEnd = cal.dateComponents([.year, .month, .day, .weekday], from: normalBounds.end)
        XCTAssertEqual(normalStart.year, 2026)
        XCTAssertEqual(normalStart.month, 11)
        XCTAssertEqual(normalStart.day, 22)
        XCTAssertEqual(normalStart.weekday, 1) // Sunday
        XCTAssertEqual(normalEnd.year, 2026)
        XCTAssertEqual(normalEnd.month, 11)
        XCTAssertEqual(normalEnd.day, 28)
        XCTAssertEqual(normalEnd.weekday, 7) // Saturday
        XCTAssertTrue(normalBounds.start <= wed && wed <= normalBounds.end)
        XCTAssertEqual(YubraePeriodHelper.formatWeekRangeText(for: wed, calendar: cal), "2026/11/22 - 11/28")

        // 1b. 周日与周六边界（2026-11-22 周日、2026-11-28 周六同属 11/22~11/28；2026-11-29 周日开启下一自然周 11/29~12/05）
        let sun = try XCTUnwrap(cal.date(from: DateComponents(year: 2026, month: 11, day: 22, hour: 0, minute: 5)))
        let sat = try XCTUnwrap(cal.date(from: DateComponents(year: 2026, month: 11, day: 28, hour: 23, minute: 55)))
        let nextSun = try XCTUnwrap(cal.date(from: DateComponents(year: 2026, month: 11, day: 29, hour: 0, minute: 1)))
        XCTAssertEqual(YubraePeriodHelper.formatWeekRangeText(for: sun, calendar: cal), "2026/11/22 - 11/28")
        XCTAssertEqual(YubraePeriodHelper.formatWeekRangeText(for: sat, calendar: cal), "2026/11/22 - 11/28")
        XCTAssertEqual(YubraePeriodHelper.formatWeekRangeText(for: nextSun, calendar: cal), "2026/11/29 - 12/05")

        // 2. 闰年跨月（2024-02-29 周四 -> 周日 02/25 ~ 周六 03/02）
        let leapDay = try XCTUnwrap(cal.date(from: DateComponents(year: 2024, month: 2, day: 29, hour: 9, minute: 0)))
        let leapBounds = YubraePeriodHelper.weekBounds(for: leapDay, calendar: cal)
        let leapStart = cal.dateComponents([.year, .month, .day], from: leapBounds.start)
        let leapEnd = cal.dateComponents([.year, .month, .day], from: leapBounds.end)
        XCTAssertEqual(leapStart.year, 2024)
        XCTAssertEqual(leapStart.month, 2)
        XCTAssertEqual(leapStart.day, 25)
        XCTAssertEqual(leapEnd.year, 2024)
        XCTAssertEqual(leapEnd.month, 3)
        XCTAssertEqual(leapEnd.day, 2)
        XCTAssertEqual(YubraePeriodHelper.formatWeekRangeText(for: leapDay, calendar: cal), "2024/02/25 - 03/02")

        // 3. 跨年周（2025-12-31 周三 -> 周日 2025/12/28 ~ 周六 2026/01/03，校验非 week-year）
        let yearEnd = try XCTUnwrap(cal.date(from: DateComponents(year: 2025, month: 12, day: 31, hour: 23, minute: 0)))
        let crossBounds = YubraePeriodHelper.weekBounds(for: yearEnd, calendar: cal)
        let crossStart = cal.dateComponents([.year, .month, .day], from: crossBounds.start)
        let crossEnd = cal.dateComponents([.year, .month, .day], from: crossBounds.end)
        XCTAssertEqual(crossStart.year, 2025)
        XCTAssertEqual(crossStart.month, 12)
        XCTAssertEqual(crossStart.day, 28)
        XCTAssertEqual(crossEnd.year, 2026)
        XCTAssertEqual(crossEnd.month, 1)
        XCTAssertEqual(crossEnd.day, 3)
        XCTAssertEqual(YubraePeriodHelper.formatWeekRangeText(for: yearEnd, calendar: cal), "2025/12/28 - 01/03")

        // 4. 12 年分页网格与负数保护
        XCTAssertEqual(YubraePeriodHelper.yearGridRange(for: 2026), Array(2016...2027))
        XCTAssertEqual(YubraePeriodHelper.yearGridRange(for: 2016), Array(2016...2027))
        XCTAssertEqual(YubraePeriodHelper.yearGridRange(for: 2027), Array(2016...2027))
        XCTAssertEqual(YubraePeriodHelper.yearGridRange(for: 2028), Array(2028...2039))
        let negGrid = YubraePeriodHelper.yearGridRange(for: -15)
        XCTAssertEqual(negGrid.count, 12)
        XCTAssertTrue(negGrid.allSatisfy { $0 >= 1 })
        XCTAssertEqual(YubraePeriodHelper.yearGridRange(for: 0), Array(1...12))

        // 5. 月度收支汇总复制文案
        let copyText = YubraePeriodHelper.formatMonthSummaryCopyText(
            title: "2026年11月",
            currency: "CNY",
            expenseText: "¥12,345,678.90",
            incomeText: "¥9,876,543.21",
            balanceText: "-¥2,469,135.69"
        )
        XCTAssertTrue(copyText.contains("2026年11月"))
        XCTAssertTrue(copyText.contains("CNY"))
        XCTAssertTrue(copyText.contains("本月支出：¥12,345,678.90"))
        XCTAssertTrue(copyText.contains("本月收入：¥9,876,543.21"))
        XCTAssertTrue(copyText.contains("月度结余：-¥2,469,135.69"))
    }

    // MARK: - Auto-Bookkeeping Protocol, SMS, Auto-Tags, OCR & LLM Tests

    func testExternalBillUrlParserTagsShopItemCurrencyAliasesAndRoundTrip() throws {
        let encodedTags = "#淘宝，刚需 办公;淘宝".addingPercentEncoding(withAllowedCharacters: .urlQueryAllowed)!
        let rawUrl = "yubrae://addbill?money=88.50&type=0&currency=RMB&cateName=\("网购百货".addingPercentEncoding(withAllowedCharacters: .urlQueryAllowed)!)&accountNameFrom=\("花呗".addingPercentEncoding(withAllowedCharacters: .urlQueryAllowed)!)&shop=\("淘宝旗舰店".addingPercentEncoding(withAllowedCharacters: .urlQueryAllowed)!)&shopItem=\("无线鼠标".addingPercentEncoding(withAllowedCharacters: .urlQueryAllowed)!)&note=\("办公升级".addingPercentEncoding(withAllowedCharacters: .urlQueryAllowed)!)&tags=\(encodedTags)"
        let parsed = try XCTUnwrap(ExternalBillUrlParser.parse(urlString: rawUrl))

        XCTAssertEqual(parsed.origAmountMicros, 885_000)
        XCTAssertEqual(parsed.type, TransactionType.EXPENSE)
        XCTAssertEqual(parsed.currency, "CNY")
        XCTAssertEqual(parsed.categoryName, "网购百货")
        XCTAssertEqual(parsed.accountNameOrHint, "花呗")
        XCTAssertEqual(parsed.merchant, "淘宝旗舰店")
        XCTAssertEqual(parsed.shopItem, "无线鼠标")
        XCTAssertEqual(parsed.note, "办公升级")
        XCTAssertEqual(parsed.tags, "淘宝,刚需,办公")

        // 转账 account2 / 币种别名归一化
        let transferRaw = "yubrae://addbill?money=100&type=2&currency=%E7%BE%8E%E5%85%83&accountname=\("储蓄卡".addingPercentEncoding(withAllowedCharacters: .urlQueryAllowed)!)&account2=\("支付宝".addingPercentEncoding(withAllowedCharacters: .urlQueryAllowed)!)"
        let transferParsed = try XCTUnwrap(ExternalBillUrlParser.parse(urlString: transferRaw))
        XCTAssertEqual(transferParsed.type, TransactionType.TRANSFER)
        XCTAssertEqual(transferParsed.currency, "USD")
        XCTAssertEqual(transferParsed.accountNameOrHint, "储蓄卡")
        XCTAssertEqual(transferParsed.toAccountNameOrHint, "支付宝")

        XCTAssertEqual(CurrencyCatalog.normalizeAlias("RMB"), "CNY")
        XCTAssertEqual(CurrencyCatalog.normalizeAlias("人民币"), "CNY")
        XCTAssertEqual(CurrencyCatalog.normalizeAlias("$"), "USD")
        XCTAssertEqual(CurrencyCatalog.normalizeAlias("港币"), "HKD")
        XCTAssertEqual(CurrencyCatalog.normalizeAlias("€"), "EUR")
        XCTAssertEqual(CurrencyCatalog.normalizeAlias("£"), "GBP")
        XCTAssertEqual(CurrencyCatalog.normalizeAlias("日元"), "JPY")
        XCTAssertEqual(CurrencyCatalog.normalizeAlias("新元"), "SGD")

        // buildURL 往返支持 toAccount / tags / shopItem
        let built = try XCTUnwrap(ExternalBillUrlParser.buildURL(
            amount: "199.00",
            type: TransactionType.EXPENSE,
            currency: "CNY",
            category: "数码家电",
            account: "招行信用卡",
            merchant: "京东自营",
            remark: "年度换新",
            tags: "#京东，刚需",
            shopItem: "机械键盘"
        ))
        let reparsed = try XCTUnwrap(ExternalBillUrlParser.parse(url: built))
        XCTAssertEqual(reparsed.tags, "京东,刚需")
        XCTAssertEqual(reparsed.shopItem, "机械键盘")
        XCTAssertEqual(reparsed.merchant, "京东自营")
    }

    func testBankSmsOfflineParsingNoiseFilterBalanceStripAndCardLast4() throws {
        var (accounts, aliases) = DefaultSeedData.makeDefaultAccounts()
        let categories = DefaultSeedData.makeDefaultCategories()
        let customIcbc = AccountDto(
            id: 901,
            name: "工行工资卡",
            groupType: AccountGroup.DEBIT,
            currencyCode: "CNY"
        )
        accounts.append(customIcbc)
        aliases.append(AccountAliasDto(id: 901, accountId: 901, matchType: AliasMatchType.CARD_LAST4, pattern: "1234", priority: 100))

        // 1. 含余额与客服热线尾部的银行短信：仅拆 1 笔，余额与 95588 均不被拆出，且正确提取尾号1234卡
        let icbcSms = "【工商银行】您尾号1234卡12月03日10:05快捷支付支出(星巴克)38.50元，余额12,345.67元。如有疑问请致电95588。"
        let icbcDrafts = SmartTextBillParser.parseLocalBatch(
            text: icbcSms,
            accounts: accounts,
            categories: categories,
            aliases: aliases
        )
        XCTAssertEqual(icbcDrafts.count, 1)
        XCTAssertEqual(icbcDrafts[0].origAmountMicros, 385_000)
        XCTAssertEqual(icbcDrafts[0].accountHint, "1234")
        XCTAssertEqual(icbcDrafts[0].accountId, 901)
        XCTAssertEqual(icbcDrafts[0].merchant, "星巴克")
        XCTAssertEqual(icbcDrafts[0].categoryName, "咖啡茶饮")
        XCTAssertFalse(icbcDrafts[0].note.contains("12,345.67"))
        XCTAssertFalse(icbcDrafts[0].note.contains("95588"))

        // 2. 招行账户6688含当前可用余额，无专属尾号别名时优先落 DEBIT 而不是微信零钱
        let cmbSms = "【招商银行】您账户6688于12月03日消费人民币128.00元，当前可用余额9,876.54元。"
        let cmbDrafts = SmartTextBillParser.parseLocalBatch(
            text: cmbSms,
            accounts: accounts,
            categories: categories,
            aliases: aliases
        )
        XCTAssertEqual(cmbDrafts.count, 1)
        XCTAssertEqual(cmbDrafts[0].origAmountMicros, 1_280_000)
        XCTAssertEqual(cmbDrafts[0].accountHint, "6688")
        XCTAssertEqual(cmbDrafts[0].accountId, accounts.first(where: { $0.groupType == AccountGroup.DEBIT })?.id)
        XCTAssertFalse(cmbDrafts[0].note.contains("9,876.54"))

        // 3. 验证码 / 营销退订 / 登录验证 / 未扣款账单提醒全部过滤返回空数组
        XCTAssertTrue(SmartTextBillParser.isNoise("【招商银行】验证码839201，您正在进行尾号1234卡消费100.00元支付验证，请勿泄露。"))
        XCTAssertTrue(SmartTextBillParser.parseLocalBatch(
            text: "【招商银行】验证码839201，您正在进行尾号1234卡消费100.00元支付验证，请勿泄露。",
            accounts: accounts,
            categories: categories,
            aliases: aliases
        ).isEmpty)

        XCTAssertTrue(SmartTextBillParser.parseLocalBatch(
            text: "【某银行】限时优惠立减金50元，最高可借20万元，回TD退订。",
            accounts: accounts,
            categories: categories,
            aliases: aliases
        ).isEmpty)

        XCTAssertTrue(SmartTextBillParser.parseLocalBatch(
            text: "【支付宝】您的账号于12:00在新设备登录验证，如非本人操作请及时修改密码。",
            accounts: accounts,
            categories: categories,
            aliases: aliases
        ).isEmpty)

        XCTAssertTrue(SmartTextBillParser.parseLocalBatch(
            text: "【招商银行】您本期应还3,280.50元，最后还款日12月20日，请按时还款。",
            accounts: accounts,
            categories: categories,
            aliases: aliases
        ).isEmpty)
    }

    func testAutoTagsElevenPlatformsFalsePositiveGuardsAndNoDeprecatedTags() {
        // 1. 11 大电商平台及别名全覆盖
        let platformCases: [(merchant: String, text: String, expected: String)] = [
            ("多多买菜", "寻梦科技 买菜", "拼多多"),
            ("闲鱼卖家", "天猫超市日用", "淘宝"),
            ("网银在线", "JD自营下单", "京东"),
            ("大众点评", "三快在线消费", "美团"),
            ("拉扎斯网络", "饿了么点餐", "饿了么"),
            ("合众易宝", "抖音商城订单", "抖音"),
            ("行吟信息", "小红书好物", "小红书"),
            ("上海识装信息", "毒App 球鞋", "得物"),
            ("唯品会特卖", "vipshop订单", "唯品会"),
            ("盒马鲜生", "freshippo买菜", "盒马"),
            ("山姆会员商店", "Sam's Club 采购", "山姆")
        ]
        for testCase in platformCases {
            let result = TagTextCodec.parse(SmartTextBillParser.inferAutoTags(
                text: testCase.text,
                merchant: testCase.merchant,
                categoryName: "",
                currency: "CNY"
            ))
            XCTAssertTrue(result.contains(testCase.expected), "Expected \(testCase.expected) for \(testCase.merchant), got \(result)")
            for deprecated in SmartTextBillParser.deprecatedAutoTags {
                XCTAssertFalse(result.contains(deprecated), "Deprecated tag \(deprecated) should never be emitted")
            }
        }

        // 2. 彻底移除历史废弃标签（外卖 / 网购 / 定期订阅）
        let takeoutTags = TagTextCodec.parse(SmartTextBillParser.inferAutoTags(text: "美团外卖 午餐", merchant: "美团外卖", categoryName: "外卖", currency: "CNY"))
        XCTAssertTrue(takeoutTags.contains("美团"))
        XCTAssertFalse(takeoutTags.contains("外卖"))

        let subTags = TagTextCodec.parse(SmartTextBillParser.inferAutoTags(text: "OpenAI 订阅 $20", merchant: "OpenAI", categoryName: "AI与云服务", currency: "USD"))
        XCTAssertTrue(subTags.contains("跨境"))
        XCTAssertFalse(subTags.contains("定期订阅"))

        // 3. 12306 / 高铁票 / 火车票归差旅而非通勤
        let railTags = TagTextCodec.parse(SmartTextBillParser.inferAutoTags(text: "12306买高铁票320元", merchant: "中国铁路12306", categoryName: "高铁火车", currency: "CNY"))
        XCTAssertTrue(railTags.contains("差旅"))
        XCTAssertFalse(railTags.contains("通勤"))

        // 4. 通勤正例与防误触守卫
        let commuteTags = TagTextCodec.parse(SmartTextBillParser.inferAutoTags(text: "重庆畅通卡 地铁出站扣费 3元", merchant: "重庆畅通卡", categoryName: "地铁公交", currency: "CNY"))
        XCTAssertTrue(commuteTags.contains("通勤"))

        let cardCaseTags = TagTextCodec.parse(SmartTextBillParser.inferAutoTags(text: "淘宝 地铁卡套 15元", merchant: "淘宝店", categoryName: "网购百货", currency: "CNY"))
        XCTAssertTrue(cardCaseTags.contains("淘宝"))
        XCTAssertFalse(cardCaseTags.contains("通勤"))

        let hotelTowelTags = TagTextCodec.parse(SmartTextBillParser.inferAutoTags(text: "京东 酒店同款毛巾 49元", merchant: "京东自营", categoryName: "网购百货", currency: "CNY"))
        XCTAssertTrue(hotelTowelTags.contains("京东"))
        XCTAssertFalse(hotelTowelTags.contains("差旅"))

        let addressNoiseTags = TagTextCodec.parse(SmartTextBillParser.inferAutoTags(text: "淘宝日用品 收货地址：地铁站旁A口", merchant: "淘宝", categoryName: "网购百货", currency: "CNY"))
        XCTAssertTrue(addressNoiseTags.contains("淘宝"))
        XCTAssertFalse(addressNoiseTags.contains("通勤"))

        let offlineTags = TagTextCodec.parse(SmartTextBillParser.inferAutoTags(text: "全家便利店 堂食 26.5元", merchant: "全家便利店", categoryName: "超市便利", currency: "CNY"))
        XCTAssertTrue(offlineTags.contains("线下"))
    }

    @MainActor
    func testRecordExternalBillAliasMatchingCategoryInferenceAndAutoTagRegistration() throws {
        let dir = FileManager.default.temporaryDirectory
            .appendingPathComponent("yubrae-ext-bill-test-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: dir) }
        try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)

        var snapshot = DefaultSeedData.makeInitialSnapshot()
        let customCard = AccountDto(id: 950, name: "招商信用卡", groupType: AccountGroup.CREDIT, currencyCode: "CNY")
        snapshot.accounts.append(customCard)
        snapshot.accountAliases.append(AccountAliasDto(id: 950, accountId: 950, matchType: AliasMatchType.CARD_LAST4, pattern: "6688", priority: 100))
        try JSONEncoder().encode(snapshot).write(to: dir.appendingPathComponent("snapshot.json"))

        let store = LedgerStore(storageDirectory: dir, useKeychain: false)

        // 1. 花呗别名匹配支付宝 + 省略分类自动推断“咖啡茶饮” + 新标签自动注册入 store.tags
        let saved1 = try store.recordExternalBill(ExternalBillParams(
            origAmountMicros: 320_000,
            type: TransactionType.EXPENSE,
            categoryName: nil,
            accountNameOrHint: "花呗",
            merchant: "星巴克",
            note: "下午茶",
            currency: "RMB",
            tags: "工作社交,自定义联名标签",
            shopItem: "燕麦拿铁"
        ))
        XCTAssertEqual(saved1.origCurrency, "CNY")
        XCTAssertEqual(store.account(byId: saved1.accountId)?.name, "支付宝")
        XCTAssertEqual(store.category(byId: saved1.categoryId)?.name, "咖啡茶饮")
        XCTAssertTrue(saved1.note.contains("燕麦拿铁"))
        XCTAssertTrue(TagTextCodec.parse(saved1.tags).contains("自定义联名标签"))
        XCTAssertTrue(store.tags.contains { $0.name == "自定义联名标签" })

        // 2. Apple Pay 卡片尾号 6688 优先命中自定义招商信用卡（不被通用“信用卡”吞掉）+ 自动推断平台标签“得物”
        let saved2 = try store.recordExternalBill(ExternalBillParams(
            origAmountMicros: 5_990_000,
            type: TransactionType.EXPENSE,
            categoryName: nil,
            accountNameOrHint: "招行信用卡 尾号6688",
            merchant: "得物",
            note: "潮流球鞋",
            currency: "人民币"
        ))
        XCTAssertEqual(saved2.accountId, 950)
        XCTAssertEqual(saved2.origCurrency, "CNY")
        XCTAssertEqual(store.category(byId: saved2.categoryId)?.name, "服饰鞋包")
        XCTAssertTrue(TagTextCodec.parse(saved2.tags).contains("得物"))

        let legacy = try store.recordExternalBill(ExternalBillParams(
            origAmountMicros: 300_000, type: TransactionType.EXPENSE, categoryName: "旅游门票"
        ))
        XCTAssertEqual(store.category(byId: legacy.categoryId)?.name, "景点门票")
        XCTAssertTrue(TagTextCodec.parse(legacy.tags).contains("差旅"))
    }

    @MainActor
    func testSmartDraftCategoryDirectionMerchantHistoryAndTransferValidation() throws {
        let dir = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString, isDirectory: true)
        defer { try? FileManager.default.removeItem(at: dir) }
        try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        let store = LedgerStore(storageDirectory: dir, useKeychain: false)
        let salary = try XCTUnwrap(store.categories.first { $0.name == "基本工资" })
        let account = try XCTUnwrap(store.activeAccounts.first)
        let draft = ParsedBillDraft(
            type: TransactionType.EXPENSE, origAmountMicros: 300_000, accountId: account.id,
            categoryId: salary.id, categoryName: salary.name, merchant: "星巴克"
        )
        let saved = try store.recordParsedDraft(draft)
        XCTAssertEqual(store.category(byId: saved.categoryId)?.name, "咖啡茶饮")
        func capture(_ path: String?, _ time: Int64) throws -> String? {
            let tx = try store.recordExternalBill(ExternalBillParams(
                origAmountMicros: 200_000, type: TransactionType.EXPENSE, categoryName: path,
                merchant: "西溪小铺", timestamp: 1_763_899_200_000 + time
            ))
            return store.category(byId: tx.categoryId)?.name
        }
        XCTAssertEqual(try capture("交通出行 / 网约打车", 1), "打车")
        XCTAssertEqual(try capture("书籍资料", 2), "书籍资料")
        XCTAssertEqual(try capture("书籍资料", 9), "书籍资料")
        XCTAssertEqual(try capture(nil, 3), "其他支出")
        XCTAssertEqual(try capture("打车", 4), "打车")
        XCTAssertEqual(try capture(nil, 5), "打车")
        let targetOnly = try XCTUnwrap(SmartTextBillParser.parseLocalBatch(
            text: "转账给支付宝 100元", accounts: store.activeAccounts, categories: store.categories
        ).first)
        XCTAssertNil(targetOnly.accountId)
        XCTAssertEqual(targetOnly.toAccountId, store.activeAccounts.first { $0.name == "支付宝" }?.id)
        let toPerson = try XCTUnwrap(SmartTextBillParser.parseLocalBatch(
            text: "转账给张三 200 元微信", accounts: store.activeAccounts, categories: store.categories
        ).first)
        XCTAssertEqual(toPerson.accountId, store.activeAccounts.first { $0.name == "微信零钱" }?.id)
        XCTAssertNil(toPerson.toAccountId)
        XCTAssertThrowsError(try store.recordParsedDraft(targetOnly))
        XCTAssertThrowsError(try store.recordExternalBill(ExternalBillParams(
            origAmountMicros: 20_000, type: TransactionType.TRANSFER, accountNameOrHint: "微信零钱"
        )))
    }

    func testModelUsesTypedCategoryPathsAndRequiresTransferAccounts() throws {
        let (accounts, _) = DefaultSeedData.makeDefaultAccounts()
        let categories = DefaultSeedData.makeDefaultCategories()
        func parse(_ json: String) throws -> ParsedBillDraft {
            try XCTUnwrap(LlmBillService.extractSingleDraft(
                fromContent: json, timestamp: 1_763_899_200_000, accounts: accounts, categories: categories
            ))
        }
        XCTAssertEqual(try parse(#"{"amount":"5","categoryName":"交通出行 / 网约打车"}"#).categoryName, "打车")
        XCTAssertEqual(try parse(#"{"amount":"5","categoryName":"交通出行","note":"机票"}"#).categoryName, "机票船票")
        XCTAssertEqual(try parse(#"{"amount":"5","categoryName":"基本工资","merchant":"星巴克"}"#).categoryName, "咖啡茶饮")
        XCTAssertEqual(try parse(#"{"amount":"5","categoryId":-1}"#).categoryName, "其他支出")
        let transfer = try parse(#"{"type":"TRANSFER","amount":"10","toAccountName":"支付宝","categoryName":"打车"}"#)
        XCTAssertNil(transfer.accountId)
        XCTAssertNil(transfer.categoryId)
        XCTAssertEqual(transfer.categoryName, "")
        XCTAssertEqual(transfer.toAccountId, accounts.first { $0.name == "支付宝" }?.id)
    }

    func testLlmBillServiceExtractDraftsTagsAliasesAndCurrencyNormalization() throws {
        var (accounts, aliases) = DefaultSeedData.makeDefaultAccounts()
        let categories = DefaultSeedData.makeDefaultCategories()
        let customCard = AccountDto(id: 960, name: "招商全币种卡", groupType: AccountGroup.CREDIT, currencyCode: "CNY")
        accounts.append(customCard)
        aliases.append(AccountAliasDto(id: 960, accountId: 960, matchType: AliasMatchType.CARD_LAST4, pattern: "6688", priority: 100))

        let visionJson = """
        {
          "isTransaction": true,
          "type": "EXPENSE",
          "amount": "599.00",
          "currency": "RMB",
          "accountName": "",
          "accountHint": "6688",
          "categoryName": "服饰鞋包",
          "merchant": "上海识装信息",
          "note": "球鞋订单",
          "tags": ["#刚需", "网购", "球鞋"],
          "confidence": 0.95
        }
        """
        let single = try XCTUnwrap(try LlmBillService.extractSingleDraft(
            fromContent: visionJson,
            timestamp: 1_763_899_200_000,
            accounts: accounts,
            categories: categories,
            aliases: aliases,
            parserUsed: "LLM_VISION"
        ))
        XCTAssertEqual(single.origCurrency, "CNY")
        XCTAssertEqual(single.accountId, 960)
        let singleTags = TagTextCodec.parse(single.tags)
        XCTAssertTrue(singleTags.contains("刚需"))
        XCTAssertTrue(singleTags.contains("球鞋"))
        XCTAssertTrue(singleTags.contains("得物"))
        XCTAssertFalse(singleTags.contains("网购"))

        let legacy = try XCTUnwrap(try LlmBillService.extractSingleDraft(
            fromContent: #"{"type":"EXPENSE","amount":"28","categoryName":"网约打车"}"#,
            timestamp: 1_763_899_200_000, accounts: accounts, categories: categories
        ))
        XCTAssertEqual(legacy.categoryName, "打车")
        XCTAssertTrue(TagTextCodec.parse(legacy.tags).contains("通勤"))

        let batchJson = """
        [
          {
            "type": "EXPENSE",
            "amount": "48.50",
            "currency": "美元",
            "merchant": "12306",
            "categoryName": "高铁火车",
            "accountName": "美元账户",
            "note": "出差高铁票",
            "tags": "报销,出差",
            "timestampOffsetDays": 0
          }
        ]
        """
        let batch = try LlmBillService.extractBatchDrafts(
            fromContent: batchJson,
            nowMillis: 1_763_899_200_000,
            accounts: accounts,
            categories: categories,
            aliases: aliases
        )
        XCTAssertEqual(batch.count, 1)
        XCTAssertEqual(batch[0].origCurrency, "USD")
        let batchTags = TagTextCodec.parse(batch[0].tags)
        XCTAssertTrue(batchTags.contains("报销"))
        XCTAssertTrue(batchTags.contains("差旅"))
        XCTAssertTrue(batchTags.contains("跨境"))
        XCTAssertFalse(batchTags.contains("通勤"))
    }

    func testReceiptOcrTextParsing() throws {
        var (accounts, aliases) = DefaultSeedData.makeDefaultAccounts()
        let categories = DefaultSeedData.makeDefaultCategories()
        let customCard = AccountDto(id: 970, name: "招商银行卡", groupType: AccountGroup.CREDIT, currencyCode: "CNY")
        accounts.append(customCard)
        aliases.append(AccountAliasDto(id: 970, accountId: 970, matchType: AliasMatchType.CARD_LAST4, pattern: "6688", priority: 100))

        // 1. 微信支付详情截图 OCR 文本（忽略超长交易单号，提取 -38.00 与 6688 尾号）
        let wechatOcr = """
        星巴克咖啡
        -38.00
        当前状态 支付成功
        支付时间 2026-12-03 10:05:12
        支付方式 招商银行信用卡(6688)
        交易单号 4200002198202612031234567890
        """
        let wechatDraft = try XCTUnwrap(SmartTextBillParser.parseReceiptOcrText(
            wechatOcr,
            accounts: accounts,
            categories: categories,
            aliases: aliases
        ))
        XCTAssertEqual(wechatDraft.type, TransactionType.EXPENSE)
        XCTAssertEqual(wechatDraft.origAmountMicros, 380_000)
        XCTAssertEqual(wechatDraft.merchant, "星巴克咖啡")
        XCTAssertEqual(wechatDraft.categoryName, "咖啡茶饮")
        XCTAssertEqual(wechatDraft.accountHint, "6688")
        XCTAssertEqual(wechatDraft.accountId, 970)
        XCTAssertEqual(wechatDraft.parserUsed, "LOCAL_VISION_OCR")

        // 2. 纸质小票多行明细 + 实付合计（应取实付合计 ¥26.50 而非单项 12.00）
        let receiptOcr = """
        全家便利店 FamilyMart
        美式咖啡 12.00
        三明治 14.50
        实付合计：¥26.50
        2026-12-03 08:30
        """
        let receiptDraft = try XCTUnwrap(SmartTextBillParser.parseReceiptOcrText(
            receiptOcr,
            accounts: accounts,
            categories: categories,
            aliases: aliases
        ))
        XCTAssertEqual(receiptDraft.origAmountMicros, 265_000)
        XCTAssertEqual(receiptDraft.merchant, "全家便利店 FamilyMart")
        XCTAssertTrue(TagTextCodec.parse(receiptDraft.tags).contains("线下"))

        // 3. 非账单系统截图返回 nil
        let nonBillOcr = """
        设置
        无线局域网
        蓝牙
        蜂窝网络
        """
        XCTAssertNil(SmartTextBillParser.parseReceiptOcrText(
            nonBillOcr,
            accounts: accounts,
            categories: categories,
            aliases: aliases
        ))
    }
}
