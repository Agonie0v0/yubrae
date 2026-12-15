import SwiftUI
import XCTest
@testable import Yubrae

final class LedgerGlyphTests: XCTestCase {
    func testBundledDrawingsAndPickerTitlesMatchTheLedger() {
        let categories = Set(LedgerGlyphs.categoryKeys)
        let tags = Set(LedgerGlyphs.tagKeys)
        XCTAssertEqual(categories.count, 219)
        XCTAssertEqual(tags.count, 54)
        XCTAssertEqual(categories.union(tags).count, 254)
        for key in categories.union(tags) {
            XCTAssertTrue(LedgerGlyphs.contains(key), key)
            XCTAssertFalse(LedgerGlyphs.title(for: key, inTags: tags.contains(key))?.isEmpty ?? true, key)
        }
        for group in PresetCatalog.categories {
            XCTAssertEqual(LedgerGlyphs.title(for: group.icon), group.name)
            for child in group.children {
                XCTAssertEqual(LedgerGlyphs.title(for: child.icon), child.name)
            }
        }
        for tag in PresetCatalog.tags {
            XCTAssertEqual(LedgerGlyphs.title(for: tag.icon, inTags: true), tag.name)
        }
        XCTAssertEqual(LedgerGlyphs.title(for: "savings"), "银行利息")
        XCTAssertEqual(LedgerGlyphs.title(for: "savings", inTags: true), "攒钱")
        XCTAssertEqual(LedgerGlyphs.title(for: " tag_eleme "), "饿了么")
        XCTAssertTrue(LedgerGlyphs.contains("family_restroom"))
        XCTAssertFalse(LedgerGlyphs.contains("circle.fill"))
    }

    @MainActor
    func testCategoryRendersInBothAppearances() throws {
        func image(_ scheme: ColorScheme) throws -> Data {
            let view = YubraeCategoryIconBadge(iconKey: "restaurant", colorHex: 0xFFEA580C)
                .environment(\.colorScheme, scheme)
            return try XCTUnwrap(ImageRenderer(content: view).uiImage?.pngData())
        }
        XCTAssertNotEqual(try image(.light), try image(.dark))
    }
}
