import SwiftUI

/// Both platforms share the drawings, palettes and picker order. Regenerate the resource
/// with node ios/scripts/export-glyphs.mjs when changing the Android glyph definitions.
enum LedgerGlyphs {
    private struct Catalog: Decodable {
        let categoryKeys: [String]
        let tagKeys: [String]
        let titles: [String: String]
        let tagTitles: [String: String]
        let aliases: [String: String]
        let palettes: [String: GlyphPalette]
        let glyphs: [String: Glyph]
    }

    private static let catalog: Catalog? = {
        guard let url = Bundle.main.url(forResource: "LedgerGlyphs", withExtension: "json") else { return nil }
        return try? JSONDecoder().decode(Catalog.self, from: Data(contentsOf: url))
    }()

    static let categoryKeys = catalog?.categoryKeys ?? []
    static let tagKeys = catalog?.tagKeys ?? []

    private static func resolved(_ key: String) -> String {
        let normalized = key.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        return catalog?.aliases[normalized] ?? normalized
    }

    static func title(for key: String, inTags: Bool = false) -> String? {
        let icon = resolved(key)
        if inTags, let title = catalog?.tagTitles[icon] { return title }
        return catalog?.titles[icon] ?? catalog?.tagTitles[icon]
    }

    static func contains(_ key: String) -> Bool {
        drawing(for: key) != nil
    }

    fileprivate static func drawing(for key: String) -> (Glyph, GlyphPalette)? {
        guard let catalog, let glyph = catalog.glyphs[resolved(key)],
              let palette = catalog.palettes[glyph.palette] else { return nil }
        return (glyph, palette)
    }
}

private struct Glyph: Decodable {
    let palette: String
    let layers: [GlyphLayer]
}

private struct GlyphLayer: Decodable {
    enum Style: String, Decodable {
        case solid, fill, soft, pale, accent, white, ink, line, rim, shine
    }

    let style: Style
    let path: Path
    private enum CodingKeys: CodingKey { case style, path }

    init(from decoder: Decoder) throws {
        let values = try decoder.container(keyedBy: CodingKeys.self)
        style = try values.decode(Style.self, forKey: .style)
        let source = try values.decode(String.self, forKey: .path)
        guard let parsed = Self.parse(source) else {
            throw DecodingError.dataCorruptedError(forKey: .path, in: values, debugDescription: "Invalid glyph path")
        }
        path = parsed
    }

    // The exporter emits only absolute commands with explicit space-separated operands.
    // Decode once, so scrolling a transaction list never reparses a path.
    private static func parse(_ source: String) -> Path? {
        var tokens = source.split(separator: " ").makeIterator()
        func number() -> CGFloat? {
            guard let token = tokens.next(), let value = Double(token), value.isFinite else { return nil }
            return CGFloat(value)
        }
        func point() -> CGPoint? {
            guard let x = number(), let y = number() else { return nil }
            return CGPoint(x: x, y: y)
        }
        var path = Path()
        while let command = tokens.next() {
            switch command {
            case "M":
                guard let end = point() else { return nil }
                path.move(to: end)
            case "L":
                guard let end = point() else { return nil }
                path.addLine(to: end)
            case "H":
                guard let x = number(), let current = path.currentPoint else { return nil }
                path.addLine(to: CGPoint(x: x, y: current.y))
            case "V":
                guard let y = number(), let current = path.currentPoint else { return nil }
                path.addLine(to: CGPoint(x: current.x, y: y))
            case "Q":
                guard let control = point(), let end = point() else { return nil }
                path.addQuadCurve(to: end, control: control)
            case "C":
                guard let first = point(), let second = point(), let end = point() else { return nil }
                path.addCurve(to: end, control1: first, control2: second)
            case "Z": path.closeSubpath()
            default: return nil
            }
        }
        return path.isEmpty ? nil : path
    }
}

private struct GlyphPalette: Decodable {
    let light: Int64
    let base: Int64
    let accent: Int64

    private func mix(_ start: Int64, _ end: Int64, _ amount: Double) -> Int64 {
        var result: Int64 = 0
        for shift in [16, 8, 0] {
            let a = Double((start >> shift) & 255)
            let b = Double((end >> shift) & 255)
            result |= Int64((a + (b - a) * amount).rounded()) << shift
        }
        return result
    }

    func draw(_ glyph: Glyph, in context: inout GraphicsContext, dark: Bool) {
        let main = mix(light, base, dark ? 0.45 : 0.70)
        let detail = dark ? base : mix(base, 0x323777, 0.19)
        let gradient = Gradient(colors: [Color(argbHex: light), Color(argbHex: dark ? mix(base, light, 0.22) : base)])
        for layer in glyph.layers {
            switch layer.style {
            case .solid:
                context.fill(layer.path, with: .linearGradient(
                    gradient, startPoint: CGPoint(x: 5, y: 3), endPoint: CGPoint(x: 17, y: 21)
                ))
            case .fill: context.fill(layer.path, with: .color(Color(argbHex: main)))
            case .soft: context.fill(layer.path, with: .color(Color(argbHex: mix(main, 0xFFFFFF, 0.47))))
            case .pale: context.fill(layer.path, with: .color(Color(argbHex: mix(main, 0xFFFFFF, 0.73))))
            case .accent: context.fill(layer.path, with: .color(Color(argbHex: accent)))
            case .ink: context.fill(layer.path, with: .color(Color(argbHex: detail)))
            case .white: context.fill(layer.path, with: .color(.white))
            case .line, .rim, .shine:
                let color = layer.style == .shine ? Color.white : Color(argbHex: layer.style == .rim ? main : detail)
                let width: CGFloat = layer.style == .shine ? 1.65 : (layer.style == .rim ? 1.8 : 1.7)
                context.stroke(layer.path, with: .color(color), style: StrokeStyle(
                    lineWidth: width, lineCap: .round, lineJoin: .round
                ))
            }
        }
    }
}

struct YubraeGlyph: View {
    let iconKey: String
    let size: CGFloat
    @Environment(\.colorScheme) private var colorScheme

    var body: some View {
        Group {
            if let (glyph, palette) = LedgerGlyphs.drawing(for: iconKey) {
                let dark = colorScheme == .dark
                Canvas { context, bounds in
                    context.scaleBy(x: bounds.width / 24, y: bounds.height / 24)
                    palette.draw(glyph, in: &context, dark: dark)
                }
            } else {
                Image(systemName: DefaultSeedData.sfSymbol(for: iconKey))
                    .font(.system(size: size * 0.7, weight: .medium))
            }
        }
        .frame(width: size, height: size)
        .accessibilityHidden(true)
    }
}
