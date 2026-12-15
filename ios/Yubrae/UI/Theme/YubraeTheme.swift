import SwiftUI
import UIKit
import UniformTypeIdentifiers

// MARK: - Custom UTType & KLBK Backup FileDocument

public extension UTType {
    static let yubraeKlbk = UTType(exportedAs: "com.yubrae.app.klbk", conformingTo: .data)
}

public struct KlbkBackupDocument: FileDocument {
    public static var readableContentTypes: [UTType] { [.yubraeKlbk, .data] }
    public static var writableContentTypes: [UTType] { [.yubraeKlbk, .data] }

    public var data: Data

    public init(data: Data = Data()) {
        self.data = data
    }

    public init(configuration: ReadConfiguration) throws {
        guard let fileData = configuration.file.regularFileContents else {
            throw CocoaError(.fileReadCorruptFile)
        }
        self.data = fileData
    }

    public func fileWrapper(configuration: WriteConfiguration) throws -> FileWrapper {
        FileWrapper(regularFileWithContents: data)
    }
}

// MARK: - Color Hex Helper

public extension Color {
    init(argbHex: Int64) {
        let comps = colorComponents(fromARGBHex: argbHex)
        self.init(.sRGB, red: comps.red, green: comps.green, blue: comps.blue, opacity: comps.alpha)
    }
}

// MARK: - Theme Palette & Visual Tokens

public struct YubraePalette {
    public let style: ThemeStyle
    public let isDark: Bool
    public let isOledPureBlack: Bool
    public let isLiquidGlass: Bool
    public let primary: Color
    public let onPrimary: Color
    public let primaryContainer: Color
    public let onPrimaryContainer: Color
    public let background: Color
    public let surface: Color
    public let surfaceSecondary: Color
    public let outline: Color
    public let textPrimary: Color
    public let textSecondary: Color
    public let textTertiary: Color
    public let expenseColor: Color
    public let incomeColor: Color
    public let transferColor: Color
    public let warningColor: Color
    public let dangerColor: Color
    public let heroGradient: LinearGradient
    public let ambientColors: [Color]
    public let glassTint: Color
    public let glassElevatedTint: Color
    public let glassHighlight: Color
    public let glassBorderTop: Color
    public let glassBorderBottom: Color
    public let glassRimGradient: LinearGradient
    public let glassShadowColor: Color
    public let dockGradientColors: [Color]
    public let dockActivePillFill: Color
    public let heroBorder: Color
    public let heroPillFill: Color
    public let outerHairline: Color
    public let withinFill: Color
    public let withinActiveFill: Color
    public let chromaticRimGradient: LinearGradient
    public let liquidGlassTransparency: Int
    public let glassMaterialOpacity: Double
    public let glassElevatedMaterialOpacity: Double
    public let glassListRowFill: Color
    public let glassInputFill: Color

    public var accentSoftFill: Color {
        isDark ? primary.opacity(0.22) : primaryContainer
    }
}

public enum YubraeTheme {
    public static func colorScheme(for mode: ThemeMode) -> ColorScheme? {
        switch mode {
        case .system: return nil
        case .light: return .light
        case .dark: return .dark
        }
    }

    private static func liquidGlassAlpha(
        frosted v0: Double,
        baseline v50: Double,
        clear v100: Double,
        transparency: Int
    ) -> Double {
        let clamped = AppSettings.clampLiquidGlassTransparency(transparency)
        if clamped == 50 { return v50 }
        if clamped < 50 {
            let factor = Double(50 - clamped) / 50.0
            return v50 + (v0 - v50) * factor
        } else {
            let factor = Double(clamped - 50) / 50.0
            return v50 + (v100 - v50) * factor
        }
    }

    fileprivate static func liquidGlassSegmentedThumbAlpha(isDark: Bool, transparency: Int) -> Double {
        liquidGlassAlpha(
            frosted: isDark ? 0.97 : 0.98,
            baseline: isDark ? 0.90 : 0.94,
            clear: isDark ? 0.74 : 0.78,
            transparency: transparency
        )
    }

    public static func palette(
        for settings: AppSettings,
        colorScheme: ColorScheme,
        liquidGlassTransparency: Int? = nil
    ) -> YubraePalette {
        let style = ThemeStyle.from(settings.themeStyle)
        let isDark = colorScheme == .dark
        let isOledPureBlack = isDark && settings.oledPureBlack
        let isLiquidGlass = style == .liquidGlass
        let effectiveTransparency = AppSettings.clampLiquidGlassTransparency(
            liquidGlassTransparency ?? settings.liquidGlassTransparency
        )
        let basePrimary = Color(argbHex: style.primaryColorHex)
        let baseContainer = Color(argbHex: style.containerColorHex)

        let primary: Color
        if isLiquidGlass {
            primary = isDark ? Color(argbHex: 0xFF3FA0FF) : basePrimary
        } else if isDark && style == .obsidianMono {
            primary = Color(argbHex: 0xFFE5E7EB)
        } else if isDark {
            primary = lightenedColor(fromARGBHex: style.primaryColorHex, factor: 0.20)
        } else {
            primary = basePrimary
        }

        let onPrimary: Color = (isDark && style == .obsidianMono) ? Color(argbHex: 0xFF111318) : .white

        let primaryContainer: Color = isDark
            ? primary.opacity(0.22)
            : baseContainer

        let onPrimaryContainer: Color = isDark
            ? Color.white.opacity(0.95)
            : (isLiquidGlass ? Color(argbHex: 0xFF0552B5) : Color(argbHex: style.primaryColorHex))

        let background: Color
        let surface: Color
        let surfaceSecondary: Color
        let outline: Color

        if isLiquidGlass {
            if isDark {
                if isOledPureBlack {
                    background = .black
                    surface = Color(argbHex: 0xFF0A0F16).opacity(
                        liquidGlassAlpha(frosted: 0.96, baseline: 0.84, clear: 0.52, transparency: effectiveTransparency)
                    )
                    surfaceSecondary = Color(argbHex: 0xFF121A24).opacity(
                        liquidGlassAlpha(frosted: 0.94, baseline: 0.82, clear: 0.48, transparency: effectiveTransparency)
                    )
                    outline = Color(argbHex: 0xFF8CC8FF).opacity(
                        liquidGlassAlpha(frosted: 0.28, baseline: 0.20, clear: 0.15, transparency: effectiveTransparency)
                    )
                } else {
                    background = Color(argbHex: 0xFF071324)
                    surface = Color(argbHex: 0xFF111C2B).opacity(
                        liquidGlassAlpha(frosted: 0.92, baseline: 0.72, clear: 0.38, transparency: effectiveTransparency)
                    )
                    surfaceSecondary = Color(argbHex: 0xFF1A283B).opacity(
                        liquidGlassAlpha(frosted: 0.88, baseline: 0.66, clear: 0.34, transparency: effectiveTransparency)
                    )
                    outline = Color(argbHex: 0xFF94C9FF).opacity(
                        liquidGlassAlpha(frosted: 0.32, baseline: 0.22, clear: 0.16, transparency: effectiveTransparency)
                    )
                }
            } else {
                background = lightBackground(for: style)
                surface = Color.white.opacity(
                    liquidGlassAlpha(frosted: 0.94, baseline: 0.74, clear: 0.38, transparency: effectiveTransparency)
                )
                surfaceSecondary = Color(argbHex: 0xFFE6F1FC).opacity(
                    liquidGlassAlpha(frosted: 0.94, baseline: 0.76, clear: 0.42, transparency: effectiveTransparency)
                )
                outline = Color(argbHex: 0xFFC5DFF8).opacity(
                    liquidGlassAlpha(frosted: 0.92, baseline: 0.82, clear: 0.62, transparency: effectiveTransparency)
                )
            }
        } else if isDark {
            if settings.oledPureBlack {
                background = .black
                surface = Color(argbHex: 0xFF101316)
                surfaceSecondary = Color(argbHex: 0xFF1A1F24)
                outline = Color.white.opacity(0.10)
            } else {
                background = Color(argbHex: 0xFF0E1412)
                surface = Color(argbHex: 0xFF161E1B)
                surfaceSecondary = Color(argbHex: 0xFF1F2A26)
                outline = Color.white.opacity(0.09)
            }
        } else {
            background = lightBackground(for: style)
            surface = .white
            surfaceSecondary = Color(argbHex: 0xFFF3F6F5)
            outline = Color(argbHex: 0xFFE3EAE7)
        }

        let textPrimary: Color
        let textSecondary: Color
        let textTertiary: Color
        if isLiquidGlass {
            textPrimary = isDark ? Color(argbHex: 0xFFF1F7FF) : Color(argbHex: 0xFF0F1B2D)
            textSecondary = isDark ? Color(argbHex: 0xFF9EB7D4) : Color(argbHex: 0xFF4A5F7A)
            textTertiary = isDark ? Color(argbHex: 0xFF6883A3) : Color(argbHex: 0xFF7B90AA)
        } else {
            textPrimary = isDark ? Color(argbHex: 0xFFF2F6F4) : Color(argbHex: 0xFF17211D)
            textSecondary = isDark ? Color(argbHex: 0xFF9EB0A8) : Color(argbHex: 0xFF5D6F67)
            textTertiary = isDark ? Color(argbHex: 0xFF6E8078) : Color(argbHex: 0xFF8EA098)
        }

        let redTone = isDark ? Color(argbHex: 0xFFF87171) : Color(argbHex: 0xFFD9383A)
        let greenTone = isDark ? Color(argbHex: 0xFF34D399) : Color(argbHex: 0xFF1E9E6B)
        let expenseColor = settings.greenExpenseMode ? greenTone : redTone
        let incomeColor = settings.greenExpenseMode ? redTone : greenTone
        let transferColor = isDark ? Color(argbHex: 0xFF60A5FA) : Color(argbHex: 0xFF2563EB)
        let warningColor = isDark ? Color(argbHex: 0xFFFBBF24) : Color(argbHex: 0xFFD97706)
        let dangerColor = redTone

        let gradientColors: [Color]
        if isLiquidGlass {
            if isDark {
                gradientColors = isOledPureBlack
                    ? [Color(argbHex: 0xFF0D3259).opacity(0.92), Color(argbHex: 0xFF071526).opacity(0.96)]
                    : [Color(argbHex: 0xFF11528C).opacity(0.90), Color(argbHex: 0xFF092D55).opacity(0.94)]
            } else {
                gradientColors = [
                    Color(argbHex: 0xFF1882FF).opacity(0.92),
                    Color(argbHex: 0xFF0B5CD6).opacity(0.94)
                ]
            }
        } else if isDark {
            gradientColors = [
                Color(argbHex: style.primaryColorHex).opacity(0.82),
                Color(argbHex: 0xFF12231D)
            ]
        } else {
            gradientColors = [
                basePrimary,
                darkenedColor(fromARGBHex: style.primaryColorHex, factor: 0.16)
            ]
        }

        let ambientColors: [Color]
        let glassTint: Color
        let glassElevatedTint: Color
        let glassHighlight: Color
        let glassBorderTop: Color
        let glassBorderMid: Color
        let glassBorderBottom: Color
        let glassShadowColor: Color
        let dockGradientColors: [Color]
        let dockActivePillFill: Color
        let heroBorder: Color
        let heroPillFill: Color
        let outerHairline: Color
        let withinFill: Color
        let withinActiveFill: Color
        let chromaticRimGradient: LinearGradient
        let glassMaterialOpacity: Double
        let glassElevatedMaterialOpacity: Double
        let glassListRowFill: Color
        let glassInputFill: Color

        if isLiquidGlass {
            if isDark {
                if isOledPureBlack {
                    ambientColors = [Color.black, Color(argbHex: 0xFF040911), Color.black]
                    glassTint = Color(argbHex: 0xFF0B1018).opacity(
                        liquidGlassAlpha(frosted: 0.90, baseline: 0.66, clear: 0.28, transparency: effectiveTransparency)
                    )
                    glassElevatedTint = Color(argbHex: 0xFF131B26).opacity(
                        liquidGlassAlpha(frosted: 0.94, baseline: 0.78, clear: 0.56, transparency: effectiveTransparency)
                    )
                    glassHighlight = Color(argbHex: 0xFFAAD9FF).opacity(
                        liquidGlassAlpha(frosted: 0.34, baseline: 0.26, clear: 0.20, transparency: effectiveTransparency)
                    )
                    glassBorderTop = Color(argbHex: 0xFFC2E8FF).opacity(
                        liquidGlassAlpha(frosted: 0.42, baseline: 0.32, clear: 0.24, transparency: effectiveTransparency)
                    )
                    glassBorderMid = Color(argbHex: 0xFF6FB4F7).opacity(
                        liquidGlassAlpha(frosted: 0.22, baseline: 0.15, clear: 0.12, transparency: effectiveTransparency)
                    )
                    glassBorderBottom = Color(argbHex: 0xFF2D4F73).opacity(
                        liquidGlassAlpha(frosted: 0.16, baseline: 0.11, clear: 0.09, transparency: effectiveTransparency)
                    )
                    glassShadowColor = Color(argbHex: 0xFF0A7AFF).opacity(
                        liquidGlassAlpha(frosted: 0.20, baseline: 0.14, clear: 0.10, transparency: effectiveTransparency)
                    )
                    dockGradientColors = [
                        Color(argbHex: 0xFF101822).opacity(
                            liquidGlassAlpha(frosted: 0.94, baseline: 0.76, clear: 0.38, transparency: effectiveTransparency)
                        ),
                        Color(argbHex: 0xFF06090E).opacity(
                            liquidGlassAlpha(frosted: 0.90, baseline: 0.72, clear: 0.30, transparency: effectiveTransparency)
                        )
                    ]
                    dockActivePillFill = Color(argbHex: 0xFF4CA8FF).opacity(
                        liquidGlassAlpha(frosted: 0.30, baseline: 0.22, clear: 0.16, transparency: effectiveTransparency)
                    )
                    outerHairline = Color.white.opacity(
                        liquidGlassAlpha(frosted: 0.18, baseline: 0.13, clear: 0.10, transparency: effectiveTransparency)
                    )
                    withinFill = Color.white.opacity(
                        liquidGlassAlpha(frosted: 0.12, baseline: 0.08, clear: 0.05, transparency: effectiveTransparency)
                    )
                    withinActiveFill = Color.white.opacity(
                        liquidGlassAlpha(frosted: 0.20, baseline: 0.15, clear: 0.11, transparency: effectiveTransparency)
                    )
                    glassListRowFill = Color(argbHex: 0xFF132033).opacity(
                        liquidGlassAlpha(frosted: 0.96, baseline: 0.86, clear: 0.54, transparency: effectiveTransparency)
                    )
                    glassInputFill = Color(argbHex: 0xFF0A1829).opacity(
                        liquidGlassAlpha(frosted: 0.80, baseline: 0.42, clear: 0.18, transparency: effectiveTransparency)
                    )
                    glassMaterialOpacity = liquidGlassAlpha(frosted: 1.00, baseline: 1.00, clear: 0.58, transparency: effectiveTransparency)
                    glassElevatedMaterialOpacity = liquidGlassAlpha(frosted: 1.00, baseline: 1.00, clear: 0.84, transparency: effectiveTransparency)
                } else {
                    ambientColors = [
                        Color(argbHex: 0xFF06111F),
                        Color(argbHex: 0xFF0C223D),
                        Color(argbHex: 0xFF0A2C42),
                        Color(argbHex: 0xFF111936)
                    ]
                    glassTint = Color(argbHex: 0xFF101A28).opacity(
                        liquidGlassAlpha(frosted: 0.84, baseline: 0.46, clear: 0.16, transparency: effectiveTransparency)
                    )
                    glassElevatedTint = Color(argbHex: 0xFF18263A).opacity(
                        liquidGlassAlpha(frosted: 0.90, baseline: 0.60, clear: 0.44, transparency: effectiveTransparency)
                    )
                    glassHighlight = Color(argbHex: 0xFFCDE8FF).opacity(
                        liquidGlassAlpha(frosted: 0.38, baseline: 0.30, clear: 0.24, transparency: effectiveTransparency)
                    )
                    glassBorderTop = Color(argbHex: 0xFFE2F2FF).opacity(
                        liquidGlassAlpha(frosted: 0.46, baseline: 0.36, clear: 0.28, transparency: effectiveTransparency)
                    )
                    glassBorderMid = Color(argbHex: 0xFF8CC5FF).opacity(
                        liquidGlassAlpha(frosted: 0.24, baseline: 0.17, clear: 0.14, transparency: effectiveTransparency)
                    )
                    glassBorderBottom = Color(argbHex: 0xFF4778B0).opacity(
                        liquidGlassAlpha(frosted: 0.18, baseline: 0.12, clear: 0.10, transparency: effectiveTransparency)
                    )
                    glassShadowColor = Color.black.opacity(
                        liquidGlassAlpha(frosted: 0.54, baseline: 0.44, clear: 0.30, transparency: effectiveTransparency)
                    )
                    dockGradientColors = [
                        Color(argbHex: 0xFF162336).opacity(
                            liquidGlassAlpha(frosted: 0.90, baseline: 0.64, clear: 0.26, transparency: effectiveTransparency)
                        ),
                        Color(argbHex: 0xFF0C1420).opacity(
                            liquidGlassAlpha(frosted: 0.84, baseline: 0.54, clear: 0.18, transparency: effectiveTransparency)
                        )
                    ]
                    dockActivePillFill = Color(argbHex: 0xFF4CA8FF).opacity(
                        liquidGlassAlpha(frosted: 0.32, baseline: 0.24, clear: 0.18, transparency: effectiveTransparency)
                    )
                    outerHairline = Color.white.opacity(
                        liquidGlassAlpha(frosted: 0.16, baseline: 0.11, clear: 0.09, transparency: effectiveTransparency)
                    )
                    withinFill = Color.white.opacity(
                        liquidGlassAlpha(frosted: 0.14, baseline: 0.09, clear: 0.06, transparency: effectiveTransparency)
                    )
                    withinActiveFill = Color.white.opacity(
                        liquidGlassAlpha(frosted: 0.22, baseline: 0.16, clear: 0.12, transparency: effectiveTransparency)
                    )
                    glassListRowFill = Color(argbHex: 0xFF132033).opacity(
                        liquidGlassAlpha(frosted: 0.92, baseline: 0.72, clear: 0.38, transparency: effectiveTransparency)
                    )
                    glassInputFill = Color(argbHex: 0xFF0A1829).opacity(
                        liquidGlassAlpha(frosted: 0.80, baseline: 0.42, clear: 0.18, transparency: effectiveTransparency)
                    )
                    glassMaterialOpacity = liquidGlassAlpha(frosted: 1.00, baseline: 1.00, clear: 0.56, transparency: effectiveTransparency)
                    glassElevatedMaterialOpacity = liquidGlassAlpha(frosted: 1.00, baseline: 1.00, clear: 0.84, transparency: effectiveTransparency)
                }
                heroBorder = Color(argbHex: 0xFF9AD4FF).opacity(0.32)
                heroPillFill = Color.white.opacity(0.14)
                chromaticRimGradient = LinearGradient(
                    colors: [
                        Color(argbHex: 0xFF38BDF8).opacity(0.64),
                        Color.white.opacity(0.78),
                        Color(argbHex: 0xFF818CF8).opacity(0.54),
                        Color(argbHex: 0xFF67E8F9).opacity(0.44)
                    ],
                    startPoint: .topLeading,
                    endPoint: .bottomTrailing
                )
            } else {
                ambientColors = [
                    Color(argbHex: 0xFFEAF3FF),
                    Color(argbHex: 0xFFD9ECFF),
                    Color(argbHex: 0xFFE5F6FB),
                    Color(argbHex: 0xFFECE9FF)
                ]
                glassTint = Color.white.opacity(
                    liquidGlassAlpha(frosted: 0.86, baseline: 0.46, clear: 0.14, transparency: effectiveTransparency)
                )
                glassElevatedTint = Color.white.opacity(
                    liquidGlassAlpha(frosted: 0.92, baseline: 0.62, clear: 0.44, transparency: effectiveTransparency)
                )
                glassHighlight = Color.white.opacity(
                    liquidGlassAlpha(frosted: 0.96, baseline: 0.88, clear: 0.76, transparency: effectiveTransparency)
                )
                glassBorderTop = Color.white.opacity(
                    liquidGlassAlpha(frosted: 0.98, baseline: 0.92, clear: 0.82, transparency: effectiveTransparency)
                )
                glassBorderMid = Color(argbHex: 0xFFC4E4FF).opacity(
                    liquidGlassAlpha(frosted: 0.68, baseline: 0.54, clear: 0.40, transparency: effectiveTransparency)
                )
                glassBorderBottom = Color(argbHex: 0xFF7CBFFF).opacity(
                    liquidGlassAlpha(frosted: 0.48, baseline: 0.34, clear: 0.26, transparency: effectiveTransparency)
                )
                glassShadowColor = Color(argbHex: 0xFF1B4F8C).opacity(
                    liquidGlassAlpha(frosted: 0.14, baseline: 0.10, clear: 0.06, transparency: effectiveTransparency)
                )
                dockGradientColors = [
                    Color.white.opacity(
                        liquidGlassAlpha(frosted: 0.92, baseline: 0.64, clear: 0.24, transparency: effectiveTransparency)
                    ),
                    Color(argbHex: 0xFFE6F3FF).opacity(
                        liquidGlassAlpha(frosted: 0.80, baseline: 0.44, clear: 0.14, transparency: effectiveTransparency)
                    )
                ]
                dockActivePillFill = Color(argbHex: 0xFF0A7AFF).opacity(
                    liquidGlassAlpha(frosted: 0.22, baseline: 0.15, clear: 0.11, transparency: effectiveTransparency)
                )
                heroBorder = Color.white.opacity(0.58)
                heroPillFill = Color.white.opacity(0.22)
                outerHairline = Color.black.opacity(
                    liquidGlassAlpha(frosted: 0.09, baseline: 0.06, clear: 0.05, transparency: effectiveTransparency)
                )
                withinFill = Color.black.opacity(
                    liquidGlassAlpha(frosted: 0.09, baseline: 0.05, clear: 0.03, transparency: effectiveTransparency)
                )
                withinActiveFill = Color.black.opacity(
                    liquidGlassAlpha(frosted: 0.14, baseline: 0.10, clear: 0.07, transparency: effectiveTransparency)
                )
                glassListRowFill = Color.white.opacity(
                    liquidGlassAlpha(frosted: 0.94, baseline: 0.76, clear: 0.40, transparency: effectiveTransparency)
                )
                glassInputFill = Color.white.opacity(
                    liquidGlassAlpha(frosted: 0.82, baseline: 0.45, clear: 0.18, transparency: effectiveTransparency)
                )
                glassMaterialOpacity = liquidGlassAlpha(frosted: 1.00, baseline: 1.00, clear: 0.54, transparency: effectiveTransparency)
                glassElevatedMaterialOpacity = liquidGlassAlpha(frosted: 1.00, baseline: 1.00, clear: 0.84, transparency: effectiveTransparency)
                chromaticRimGradient = LinearGradient(
                    colors: [
                        Color(argbHex: 0xFF38BDF8).opacity(0.68),
                        Color.white.opacity(0.95),
                        Color(argbHex: 0xFFA5B4FC).opacity(0.66),
                        Color(argbHex: 0xFF67E8F9).opacity(0.55)
                    ],
                    startPoint: .topLeading,
                    endPoint: .bottomTrailing
                )
            }
        } else {
            ambientColors = [background, background]
            glassTint = surface
            glassElevatedTint = surface
            glassHighlight = Color.white.opacity(isDark ? 0.12 : 0.45)
            glassBorderTop = outline
            glassBorderMid = outline
            glassBorderBottom = outline
            glassShadowColor = Color.black.opacity(isDark ? 0.28 : 0.08)
            dockGradientColors = [surface.opacity(isDark ? 0.78 : 0.84), surface.opacity(isDark ? 0.78 : 0.84)]
            dockActivePillFill = isDark ? primary.opacity(0.22) : primaryContainer
            heroBorder = Color.white.opacity(0.18)
            heroPillFill = Color.white.opacity(0.16)
            outerHairline = outline
            withinFill = surfaceSecondary
            withinActiveFill = isDark ? primary.opacity(0.22) : primaryContainer
            glassListRowFill = surface
            glassInputFill = surfaceSecondary
            glassMaterialOpacity = 1.0
            glassElevatedMaterialOpacity = 1.0
            chromaticRimGradient = LinearGradient(
                colors: [outline, outline],
                startPoint: .topLeading,
                endPoint: .bottomTrailing
            )
        }

        let glassRimGradient = LinearGradient(
            colors: [glassBorderTop, glassBorderMid, glassBorderBottom],
            startPoint: .topLeading,
            endPoint: .bottomTrailing
        )

        return YubraePalette(
            style: style,
            isDark: isDark,
            isOledPureBlack: isOledPureBlack,
            isLiquidGlass: isLiquidGlass,
            primary: primary,
            onPrimary: onPrimary,
            primaryContainer: primaryContainer,
            onPrimaryContainer: onPrimaryContainer,
            background: background,
            surface: surface,
            surfaceSecondary: surfaceSecondary,
            outline: outline,
            textPrimary: textPrimary,
            textSecondary: textSecondary,
            textTertiary: textTertiary,
            expenseColor: expenseColor,
            incomeColor: incomeColor,
            transferColor: transferColor,
            warningColor: warningColor,
            dangerColor: dangerColor,
            heroGradient: LinearGradient(
                colors: gradientColors,
                startPoint: .topLeading,
                endPoint: .bottomTrailing
            ),
            ambientColors: ambientColors,
            glassTint: glassTint,
            glassElevatedTint: glassElevatedTint,
            glassHighlight: glassHighlight,
            glassBorderTop: glassBorderTop,
            glassBorderBottom: glassBorderBottom,
            glassRimGradient: glassRimGradient,
            glassShadowColor: glassShadowColor,
            dockGradientColors: dockGradientColors,
            dockActivePillFill: dockActivePillFill,
            heroBorder: heroBorder,
            heroPillFill: heroPillFill,
            outerHairline: outerHairline,
            withinFill: withinFill,
            withinActiveFill: withinActiveFill,
            chromaticRimGradient: chromaticRimGradient,
            liquidGlassTransparency: effectiveTransparency,
            glassMaterialOpacity: glassMaterialOpacity,
            glassElevatedMaterialOpacity: glassElevatedMaterialOpacity,
            glassListRowFill: glassListRowFill,
            glassInputFill: glassInputFill
        )
    }

    public static func masked(_ text: String, isMasked: Bool) -> String {
        isMasked ? "••••" : text
    }

    public static func formatDate(_ epochMillis: Int64, pattern: String = "MM-dd HH:mm") -> String {
        let df = DateFormatter()
        df.locale = Locale(identifier: "zh_CN")
        df.dateFormat = pattern
        return df.string(from: Date(timeIntervalSince1970: Double(epochMillis) / 1000.0))
    }

    public static func formatDaySectionTitle(_ epochMillis: Int64) -> String {
        let date = Date(timeIntervalSince1970: Double(epochMillis) / 1000.0)
        let cal = Calendar.current
        if cal.isDateInToday(date) {
            return "今天 · \(formatDate(epochMillis, pattern: "M月d日"))"
        }
        if cal.isDateInYesterday(date) {
            return "昨天 · \(formatDate(epochMillis, pattern: "M月d日"))"
        }
        return formatDate(epochMillis, pattern: "M月d日 EEEE")
    }

    private static let weekdayShortLabelsZh = ["周日", "周一", "周二", "周三", "周四", "周五", "周六"]
    private static let notePlaceholderValues: Set<String> = ["/", "-", "--", "无"]
    private static let noteDotTrimCharacterSet = CharacterSet(charactersIn: "·")
    private static let noteSegmentSplitRegex: NSRegularExpression = {
        try! NSRegularExpression(pattern: #"\s+·\s+|\s*\|\s*|\r?\n|；"#)
    }()
    private static let noteClauseSplitRegex: NSRegularExpression = {
        try! NSRegularExpression(pattern: #"[，。！!]|(?<!\d),(?!\d)"#)
    }()
    private static let structuredNoteMetadataRegex: NSRegularExpression = {
        try! NSRegularExpression(
            pattern: #"^(?:地址|创建用户|创建人|记账人|优惠|优惠金额|报销账户|报销金额|报销明细|报销说明|报销状态|多币种|退款|退款金额|退款明细|退款说明|其他|其它|附件\d*|交易单号|商户单号|流水号|交易订单号|商家订单号)\s*[:：].*$"#
        )
    }()
    private static let importerDiscountNoteRegex: NSRegularExpression = {
        try! NSRegularExpression(
            pattern: #"^优惠\s+[¥￥$€£+\-]?\s*\d+(?:[.,]\d+)*(?:\s*(?:元|折|[A-Za-z]{3}))?$"#
        )
    }()
    private static let autoNotifyStatusRegex: NSRegularExpression = {
        try! NSRegularExpression(
            pattern: #"^(?:刷卡完成|支付成功|付款成功|扣款成功|交易成功|收款成功|充值成功)[，,。！!]?$"#
        )
    }()
    private static let autoNotifyAmountRegex: NSRegularExpression = {
        try! NSRegularExpression(
            pattern: #"^(?:充值|交易|消费|付款|扣款|支付|入账|转出|转入)金额\s*[:：]\s*[¥￥$€£+\-]?\s*\d+(?:[.,]\d+)*\s*(?:元|[A-Za-z]{3})?[。！!]?$"#
        )
    }()
    private static let autoNotifyBalanceRegex: NSRegularExpression = {
        try! NSRegularExpression(
            pattern: #"^(?:卡内|账户|当前|可用|剩余)余额\s*[:：]\s*[¥￥$€£+\-]?\s*\d+(?:[.,]\d+)*\s*(?:元|[A-Za-z]{3})?[。！!]?$"#
        )
    }()

    /// 清洗展示字段中的零宽字符（`\u{200B}` / `\u{2060}` / `\u{FEFF}`）及不可见 Unicode 空白符（`\u{00A0}` / `\u{3000}` / `\u{2009}` / `\u{200A}` / `\u{202F}`），
    /// 避免在列表行副标题拼接时产生看不见的空段与空点间隔。
    public static func sanitizeDisplayField(_ raw: String) -> String {
        guard !raw.isEmpty else { return "" }
        var normalized = raw
        for zeroWidth in ["\u{200B}", "\u{2060}", "\u{FEFF}"] {
            if normalized.contains(zeroWidth) {
                normalized = normalized.replacingOccurrences(of: zeroWidth, with: "")
            }
        }
        for unicodeSpace in ["\u{00A0}", "\u{3000}", "\u{2009}", "\u{200A}", "\u{202F}"] {
            if normalized.contains(unicodeSpace) {
                normalized = normalized.replacingOccurrences(of: unicodeSpace, with: " ")
            }
        }
        return normalized.trimmingCharacters(in: .whitespacesAndNewlines)
    }

    /// 列表行第二行副标题拼接（商户 + 清洗后备注），自动剔除不可见空白符及与主标题/分类/账户重复的文案。
    public static func buildListRowMetaText(
        merchant rawMerchant: String,
        rawNote: String,
        excludedNames: [String?]
    ) -> String {
        let excluded: Set<String> = Set(
            excludedNames.compactMap { name -> String? in
                guard let name else { return nil }
                let cleaned = sanitizeDisplayField(name).lowercased()
                return cleaned.isEmpty ? nil : cleaned
            }
        )

        let merchant = sanitizeDisplayField(rawMerchant)
        let cleanedNote = cleanListRowNote(rawNote)

        let keepMerchant = !merchant.isEmpty && !excluded.contains(merchant.lowercased())
        let keepNote = !cleanedNote.isEmpty && !excluded.contains(cleanedNote.lowercased())

        if keepMerchant && keepNote {
            if cleanedNote.localizedCaseInsensitiveContains(merchant) {
                return cleanedNote
            }
            if merchant.localizedCaseInsensitiveContains(cleanedNote) {
                return merchant
            }
            return "\(merchant) · \(cleanedNote)"
        }
        if keepMerchant { return merchant }
        if keepNote { return cleanedNote }
        return ""
    }

    /// 仅用于列表行展示的备注清洗：过滤账单导入结构化元数据与自动通知机器废话，绝不改写持久化原值。
    public static func cleanListRowNote(_ rawNote: String) -> String {
        let trimmedRaw = sanitizeDisplayField(rawNote)
        guard !trimmedRaw.isEmpty else { return "" }

        var keptSegments: [String] = []
        for rawSegment in split(trimmedRaw, using: noteSegmentSplitRegex) {
            let segment = sanitizeDisplayField(rawSegment)
                .trimmingCharacters(in: noteDotTrimCharacterSet)
                .trimmingCharacters(in: .whitespacesAndNewlines)
            guard !segment.isEmpty,
                  !notePlaceholderValues.contains(segment),
                  !isNoiseNoteClause(segment) else {
                continue
            }

            let clauses = split(segment, using: noteClauseSplitRegex)
                .map { sanitizeDisplayField($0) }
            if clauses.count > 1 {
                let hasNoiseClause = clauses.contains { clause in
                    !clause.isEmpty && (notePlaceholderValues.contains(clause) || isNoiseNoteClause(clause))
                }
                if hasNoiseClause {
                    let surviving = clauses.filter { clause in
                        !clause.isEmpty &&
                            !notePlaceholderValues.contains(clause) &&
                            !isNoiseNoteClause(clause)
                    }
                    if !surviving.isEmpty {
                        keptSegments.append(surviving.joined(separator: "，"))
                    }
                    continue
                }
            }

            keptSegments.append(segment)
        }
        return keptSegments.joined(separator: " · ")
    }

    /// 返回日期分组头拆分的 `(dateText, subText)`：
    /// 如 `("11月27日", "今天")` / `("11月26日", "昨天")` / `("11月25日", "周三")`，跨年时 `dateText` 带年份（如 `"2025年11月25日"`）。
    public static func formatDayHeaderParts(_ epochMillis: Int64) -> (dateText: String, subText: String) {
        formatDayHeaderParts(epochMillis, referenceDate: Date(), calendar: .current)
    }

    public static func formatDayHeaderParts(
        _ epochMillis: Int64,
        referenceDate: Date,
        calendar: Calendar = .current
    ) -> (dateText: String, subText: String) {
        let date = Date(timeIntervalSince1970: Double(epochMillis) / 1000.0)
        let comps = calendar.dateComponents([.year, .month, .day, .weekday], from: date)
        let refYear = calendar.component(.year, from: referenceDate)
        let year = comps.year ?? refYear
        let month = comps.month ?? 1
        let day = comps.day ?? 1

        let dateText = year == refYear
            ? "\(month)月\(day)日"
            : "\(year)年\(month)月\(day)日"

        let subText: String
        if calendar.isDate(date, inSameDayAs: referenceDate) {
            subText = "今天"
        } else if let yesterday = calendar.date(byAdding: .day, value: -1, to: referenceDate),
                  calendar.isDate(date, inSameDayAs: yesterday) {
            subText = "昨天"
        } else {
            let weekdayIdx = (comps.weekday ?? 1) - 1
            subText = (0..<weekdayShortLabelsZh.count).contains(weekdayIdx)
                ? weekdayShortLabelsZh[weekdayIdx]
                : ""
        }

        return (dateText: dateText, subText: subText)
    }

    /// 全币种清晰带符号金额格式：所有币种（含主币种）均保留清晰货币符号，
    /// 正负号与货币符号/数字间插入不换行空格 `\u{00A0}`，前置货币符号与数字间插入窄空格 `\u{2009}`
    /// （如 `-\u{00A0}¥\u{2009}1.80` / `+\u{00A0}¥\u{2009}106.00` / `¥\u{2009}50.00` / `¥\u{2009}0.00` / `-\u{00A0}$\u{2009}53.16` / `-\u{00A0}JP¥\u{2009}1,200` / `-\u{00A0}12.00 CHF`）。
    public static func formatPlainSignedAmount(
        _ micros: Int64,
        currencyCode: String,
        baseCurrency: String = CurrencyCatalog.defaultBaseCurrency,
        showSign: Bool = true
    ) -> String {
        _ = baseCurrency
        let normCurrency = CurrencyCatalog.normalize(currencyCode)
        let info = CurrencyCatalog.find(normCurrency)
        let sign: String
        if micros < 0 {
            sign = "-"
        } else if showSign && micros > 0 {
            sign = "+"
        } else {
            sign = ""
        }
        let signPart = sign.isEmpty ? "" : "\(sign)\(MoneyAmount.signGap)"
        let absMicros: Int64 = micros == Int64.min ? Int64.max : abs(micros)
        let numberStr = MoneyAmount.formatPlain(absMicros, minorDigits: info.minorDigits, grouping: true)
        let trimmedSymbol = info.symbol.trimmingCharacters(in: .whitespacesAndNewlines)
        if trimmedSymbol.isEmpty || trimmedSymbol.caseInsensitiveCompare(info.code) == .orderedSame {
            return "\(signPart)\(numberStr) \(info.code)"
        }
        return "\(signPart)\(trimmedSymbol)\(MoneyAmount.symbolGap)\(numberStr)"
    }

    private static func isNoiseNoteClause(_ text: String) -> Bool {
        fullMatch(text, using: structuredNoteMetadataRegex)
            || fullMatch(text, using: importerDiscountNoteRegex)
            || fullMatch(text, using: autoNotifyStatusRegex)
            || fullMatch(text, using: autoNotifyAmountRegex)
            || fullMatch(text, using: autoNotifyBalanceRegex)
    }

    private static func split(_ text: String, using regex: NSRegularExpression) -> [String] {
        let nsText = text as NSString
        let fullRange = NSRange(location: 0, length: nsText.length)
        let matches = regex.matches(in: text, options: [], range: fullRange)
        guard !matches.isEmpty else { return [text] }
        var parts: [String] = []
        var lastEnd = 0
        for match in matches {
            let segmentRange = NSRange(location: lastEnd, length: match.range.location - lastEnd)
            parts.append(nsText.substring(with: segmentRange))
            lastEnd = match.range.location + match.range.length
        }
        let tailRange = NSRange(location: lastEnd, length: nsText.length - lastEnd)
        parts.append(nsText.substring(with: tailRange))
        return parts
    }

    private static func fullMatch(_ text: String, using regex: NSRegularExpression) -> Bool {
        let nsText = text as NSString
        let fullRange = NSRange(location: 0, length: nsText.length)
        return regex.firstMatch(in: text, options: [], range: fullRange) != nil
    }

    public static func formatFileSize(_ bytes: Int64) -> String {
        if bytes <= 0 { return "未知大小" }
        let formatter = ByteCountFormatter()
        formatter.allowedUnits = [.useKB, .useMB, .useGB]
        formatter.countStyle = .file
        return formatter.string(fromByteCount: bytes)
    }

    private static func lightBackground(for style: ThemeStyle) -> Color {
        switch style {
        case .yimuFresh: return Color(argbHex: 0xFFF4F8F6)
        case .prismTeal: return Color(argbHex: 0xFFF3F8FA)
        case .sakuraPink: return Color(argbHex: 0xFFFCF5F8)
        case .skyBlue: return Color(argbHex: 0xFFF3F7FC)
        case .amberWarm: return Color(argbHex: 0xFFFCF8F2)
        case .lavenderMist: return Color(argbHex: 0xFFF7F5FC)
        case .forestMatcha: return Color(argbHex: 0xFFF6F8F3)
        case .coralSunset: return Color(argbHex: 0xFFFCF5F3)
        case .obsidianMono: return Color(argbHex: 0xFFF4F5F7)
        case .latteMocha: return Color(argbHex: 0xFFFAF6F2)
        case .liquidGlass: return Color(argbHex: 0xFFEEF5FD)
        }
    }

    private static func lightenedColor(fromARGBHex hex: Int64, factor: Double) -> Color {
        let c = colorComponents(fromARGBHex: hex)
        return Color(
            .sRGB,
            red: min(1.0, c.red + (1.0 - c.red) * factor),
            green: min(1.0, c.green + (1.0 - c.green) * factor),
            blue: min(1.0, c.blue + (1.0 - c.blue) * factor),
            opacity: 1.0
        )
    }

    private static func darkenedColor(fromARGBHex hex: Int64, factor: Double) -> Color {
        let c = colorComponents(fromARGBHex: hex)
        return Color(
            .sRGB,
            red: max(0.0, c.red * (1.0 - factor)),
            green: max(0.0, c.green * (1.0 - factor)),
            blue: max(0.0, c.blue * (1.0 - factor)),
            opacity: 1.0
        )
    }
}

// MARK: - Brand Mark, Liquid Glass Material System & Reusable UI Components

private struct YubraeFloatingTabBottomInsetKey: EnvironmentKey {
    static let defaultValue: CGFloat = 0
}

private struct YubraeLiveGlassTransparencyPreviewKey: EnvironmentKey {
    static var defaultValue: Binding<Int?>? { nil }
}

public extension EnvironmentValues {
    var yubraeFloatingTabBottomInset: CGFloat {
        get { self[YubraeFloatingTabBottomInsetKey.self] }
        set { self[YubraeFloatingTabBottomInsetKey.self] = newValue }
    }

    var yubraeLiveGlassTransparencyPreview: Binding<Int?>? {
        get { self[YubraeLiveGlassTransparencyPreviewKey.self] }
        set { self[YubraeLiveGlassTransparencyPreviewKey.self] = newValue }
    }
}

/// 液态玻璃主题全屏光学环境光晕底图；非 `LIQUID_GLASS` 主题直接返回纯色 `palette.background`。
public struct YubraeAmbientBackground: View {
    public let palette: YubraePalette

    public init(palette: YubraePalette) {
        self.palette = palette
    }

    public var body: some View {
        if !palette.isLiquidGlass {
            palette.background
        } else if palette.isDark && palette.isOledPureBlack {
            ZStack {
                Color.black
                RadialGradient(
                    colors: [Color(argbHex: 0xFF0A7AFF).opacity(0.09), Color.clear],
                    center: UnitPoint(x: 0.14, y: 0.10),
                    startRadius: 16,
                    endRadius: 340
                )
                RadialGradient(
                    colors: [Color(argbHex: 0xFF38BDF8).opacity(0.06), Color.clear],
                    center: UnitPoint(x: 0.88, y: 0.86),
                    startRadius: 16,
                    endRadius: 320
                )
            }
            .drawingGroup()
        } else {
            ZStack {
                LinearGradient(
                    colors: palette.ambientColors,
                    startPoint: .topLeading,
                    endPoint: .bottomTrailing
                )

                RadialGradient(
                    colors: [
                        (palette.isDark ? Color(argbHex: 0xFF0EA5E9) : Color(argbHex: 0xFF8CC8FF))
                            .opacity(palette.isDark ? 0.24 : 0.42),
                        Color.clear
                    ],
                    center: UnitPoint(x: 0.12, y: 0.08),
                    startRadius: 18,
                    endRadius: 360
                )

                RadialGradient(
                    colors: [
                        (palette.isDark ? Color(argbHex: 0xFF38BDF8) : Color(argbHex: 0xFFA5F3FC))
                            .opacity(palette.isDark ? 0.16 : 0.34),
                        Color.clear
                    ],
                    center: UnitPoint(x: 0.90, y: 0.20),
                    startRadius: 14,
                    endRadius: 300
                )

                RadialGradient(
                    colors: [
                        (palette.isDark ? Color(argbHex: 0xFF6366F1) : Color(argbHex: 0xFFC7B8FF))
                            .opacity(palette.isDark ? 0.16 : 0.24),
                        Color.clear
                    ],
                    center: UnitPoint(x: 0.18, y: 0.84),
                    startRadius: 20,
                    endRadius: 340
                )

                RadialGradient(
                    colors: [
                        (palette.isDark ? Color(argbHex: 0xFF0284C7) : Color(argbHex: 0xFFBAE6FD))
                            .opacity(palette.isDark ? 0.18 : 0.36),
                        Color.clear
                    ],
                    center: UnitPoint(x: 0.86, y: 0.88),
                    startRadius: 16,
                    endRadius: 350
                )
            }
            .drawingGroup()
        }
    }
}

/// 供 `List` / `Form` 的 `.listRowBackground(...)` 复用的半透明玻璃行底层。
public struct YubraeGlassListRowBackground: View {
    public let palette: YubraePalette

    public init(palette: YubraePalette) {
        self.palette = palette
    }

    public var body: some View {
        if palette.isLiquidGlass {
            Rectangle()
                .fill(palette.glassListRowFill)
                .overlay(alignment: .top) {
                    Rectangle()
                        .fill(palette.glassHighlight.opacity(palette.isDark ? 0.18 : 0.38))
                        .frame(height: 0.5)
                }
        } else {
            palette.surface
        }
    }
}

/// 供 `List` / `Form` 尾部使用的透明安全区占位 Section，确保末行可滚动越过悬浮胶囊底栏。
public struct YubraeFloatingTabBottomSpacerSection: View {
    public let palette: YubraePalette
    @Environment(\.yubraeFloatingTabBottomInset) private var bottomInset

    public init(palette: YubraePalette) {
        self.palette = palette
    }

    public var body: some View {
        if palette.isLiquidGlass && bottomInset > 0 {
            Section {
                Color.clear
                    .frame(height: max(0, bottomInset - 18))
                    .listRowBackground(Color.clear)
                    .listRowInsets(EdgeInsets())
                    .listRowSeparator(.hidden)
            }
        }
    }
}

private struct YubraeGlassCardBackground: View {
    let palette: YubraePalette
    let cornerRadius: CGFloat
    let elevated: Bool

    var body: some View {
        if palette.isLiquidGlass {
            ZStack {
                RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
                    .fill(elevated ? .thinMaterial : .ultraThinMaterial)
                    .opacity(elevated ? palette.glassElevatedMaterialOpacity : palette.glassMaterialOpacity)
                RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
                    .fill(elevated ? palette.glassElevatedTint : palette.glassTint)
                RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
                    .fill(
                        LinearGradient(
                            colors: [
                                palette.glassHighlight.opacity(elevated ? 0.42 : 0.28),
                                palette.glassHighlight.opacity(0.05),
                                Color.clear
                            ],
                            startPoint: .topLeading,
                            endPoint: .bottomTrailing
                        )
                    )
            }
        } else {
            RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
                .fill(palette.surface)
        }
    }
}

private struct YubraeFloatingTabScrollBottomPaddingModifier: ViewModifier {
    let palette: YubraePalette
    let base: CGFloat
    @Environment(\.yubraeFloatingTabBottomInset) private var bottomInset

    func body(content: Content) -> some View {
        content.padding(.bottom, palette.isLiquidGlass ? max(base, bottomInset) : base)
    }
}

/// 「余白 YUBRAE」薄荷清风几何品牌徽标。
public struct YubraeBrandMark: View {
    public var size: CGFloat = 56
    public var primaryColor: Color = Color(argbHex: ThemeStyle.yimuFresh.primaryColorHex)

    public init(size: CGFloat = 56, primaryColor: Color = Color(argbHex: ThemeStyle.yimuFresh.primaryColorHex)) {
        self.size = size
        self.primaryColor = primaryColor
    }

    public var body: some View {
        ZStack {
            RoundedRectangle(cornerRadius: size * 0.28, style: .continuous)
                .fill(
                    LinearGradient(
                        colors: [primaryColor, primaryColor.opacity(0.76)],
                        startPoint: .topLeading,
                        endPoint: .bottomTrailing
                    )
                )
            Circle()
                .strokeBorder(Color.white.opacity(0.32), lineWidth: max(1.5, size * 0.035))
                .frame(width: size * 0.68, height: size * 0.68)
            Image(systemName: "leaf.fill")
                .font(.system(size: size * 0.42, weight: .semibold))
                .foregroundColor(.white)
        }
        .frame(width: size, height: size)
        .shadow(color: primaryColor.opacity(0.24), radius: size * 0.16, x: 0, y: size * 0.08)
    }
}

public struct YubraeCategoryIconBadge: View {
    public let iconKey: String
    public let colorHex: Int64
    public var size: CGFloat = 38
    public let isCategory: Bool

    public init(iconKey: String, colorHex: Int64, size: CGFloat = 38, isCategory: Bool = true) {
        self.iconKey = iconKey
        self.colorHex = colorHex
        self.size = size
        self.isCategory = isCategory
    }

    public var body: some View {
        if isCategory && LedgerGlyphs.contains(iconKey) {
            YubraeGlyph(iconKey: iconKey, size: size * 0.9)
                .frame(width: size, height: size)
        } else {
            let tint = Color(argbHex: colorHex)
            ZStack {
                Circle()
                    .fill(tint.opacity(0.15))
                Image(systemName: DefaultSeedData.sfSymbol(for: iconKey))
                    .font(.system(size: size * 0.44, weight: .semibold))
                    .foregroundColor(tint)
            }
            .frame(width: size, height: size)
        }
    }
}

public struct YubraeCard<Content: View>: View {
    public let palette: YubraePalette
    public var padding: CGFloat = 16
    public var cornerRadius: CGFloat = 18
    public var elevated: Bool = false
    @ViewBuilder public let content: () -> Content

    public init(
        palette: YubraePalette,
        padding: CGFloat = 16,
        cornerRadius: CGFloat = 18,
        elevated: Bool = false,
        @ViewBuilder content: @escaping () -> Content
    ) {
        self.palette = palette
        self.padding = padding
        self.cornerRadius = cornerRadius
        self.elevated = elevated
        self.content = content
    }

    public var body: some View {
        content()
            .padding(padding)
            .yubraeGlassCard(palette: palette, cornerRadius: cornerRadius, elevated: elevated)
    }
}

/// iOS 16 原生兼容的空态视图（不依赖 iOS 17 ContentUnavailableView）。
public struct YubraeEmptyStateView: View {
    public let icon: String
    public let title: String
    public let subtitle: String
    public let palette: YubraePalette
    public var actionTitle: String? = nil
    public var action: (() -> Void)? = nil

    public init(
        icon: String,
        title: String,
        subtitle: String,
        palette: YubraePalette,
        actionTitle: String? = nil,
        action: (() -> Void)? = nil
    ) {
        self.icon = icon
        self.title = title
        self.subtitle = subtitle
        self.palette = palette
        self.actionTitle = actionTitle
        self.action = action
    }

    public var body: some View {
        VStack(spacing: 12) {
            ZStack {
                if palette.isLiquidGlass {
                    Circle()
                        .fill(.ultraThinMaterial)
                        .overlay(Circle().fill(palette.accentSoftFill.opacity(0.62)))
                        .overlay(Circle().strokeBorder(palette.glassRimGradient, lineWidth: 1.0))
                        .frame(width: 62, height: 62)
                        .shadow(color: palette.glassShadowColor, radius: 10, x: 0, y: 4)
                } else {
                    Circle()
                        .fill(palette.accentSoftFill)
                        .frame(width: 60, height: 60)
                }
                Image(systemName: icon)
                    .font(.system(size: 24, weight: .semibold))
                    .foregroundColor(palette.primary)
            }
            Text(title)
                .font(.headline)
                .foregroundColor(palette.textPrimary)
            Text(subtitle)
                .font(.subheadline)
                .foregroundColor(palette.textSecondary)
                .multilineTextAlignment(.center)
                .padding(.horizontal, 24)
            if let actionTitle, let action {
                Button(action: action) {
                    Text(actionTitle)
                        .font(.subheadline.weight(.semibold))
                        .foregroundColor(palette.onPrimary)
                        .padding(.horizontal, 18)
                        .padding(.vertical, 9)
                        .yubraeGlassPill(palette: palette, selected: true)
                }
                .buttonStyle(.plain)
                .padding(.top, 4)
            }
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, 36)
    }
}

public struct YubraeToastBanner: View {
    public let text: String
    public let isError: Bool
    public var palette: YubraePalette?

    public init(text: String, isError: Bool = false, palette: YubraePalette? = nil) {
        self.text = text
        self.isError = isError
        self.palette = palette
    }

    public var body: some View {
        let isGlass = palette?.isLiquidGlass == true
        let iconColor: Color = {
            if isGlass, let palette {
                return isError ? palette.dangerColor : palette.incomeColor
            }
            return isError ? Color(argbHex: 0xFFFCA5A5) : Color(argbHex: 0xFF6EE7B7)
        }()
        let textColor: Color = (isGlass ? palette?.textPrimary : nil) ?? .white

        HStack(spacing: 8) {
            Image(systemName: isError ? "exclamationmark.triangle.fill" : "checkmark.circle.fill")
                .foregroundColor(iconColor)
            Text(text)
                .font(.subheadline.weight(.medium))
                .foregroundColor(textColor)
                .lineLimit(2)
        }
        .padding(.horizontal, 16)
        .padding(.vertical, 11)
        .background {
            if isGlass, let palette {
                ZStack {
                    Capsule(style: .continuous)
                        .fill(.thinMaterial)
                        .opacity(palette.glassElevatedMaterialOpacity)
                    Capsule(style: .continuous)
                        .fill(palette.glassElevatedTint)
                    Capsule(style: .continuous)
                        .fill(
                            LinearGradient(
                                colors: [palette.glassHighlight.opacity(0.32), Color.clear],
                                startPoint: .top,
                                endPoint: .bottom
                            )
                        )
                }
                .overlay(
                    Capsule(style: .continuous)
                        .strokeBorder(palette.glassRimGradient, lineWidth: 1.0)
                )
                .shadow(color: palette.glassShadowColor, radius: 14, x: 0, y: 6)
            } else {
                Capsule(style: .continuous)
                    .fill(Color(argbHex: 0xFF15221D).opacity(0.94))
                    .shadow(color: Color.black.opacity(0.22), radius: 12, x: 0, y: 6)
            }
        }
        .padding(.horizontal, 20)
    }
}

/// iOS 16+ 统一居中确认弹窗，替代原生简陋 `.alert`。
public struct YubraeConfirmDialog: View {
    @Binding public var isPresented: Bool
    public let palette: YubraePalette
    public let icon: String
    public let title: String
    public let message: String
    public var confirmTitle: String
    public var cancelTitle: String
    public var isDestructive: Bool
    public var onCancel: (() -> Void)?
    public let onConfirm: () -> Void

    public init(
        isPresented: Binding<Bool>,
        palette: YubraePalette,
        icon: String,
        title: String,
        message: String,
        confirmTitle: String = "确认",
        cancelTitle: String = "取消",
        isDestructive: Bool = false,
        onCancel: (() -> Void)? = nil,
        onConfirm: @escaping () -> Void
    ) {
        self._isPresented = isPresented
        self.palette = palette
        self.icon = icon
        self.title = title
        self.message = message
        self.confirmTitle = confirmTitle
        self.cancelTitle = cancelTitle
        self.isDestructive = isDestructive
        self.onCancel = onCancel
        self.onConfirm = onConfirm
    }

    public var body: some View {
        ZStack {
            if isPresented {
                Color.black.opacity(palette.isLiquidGlass ? 0.34 : 0.42)
                    .ignoresSafeArea()
                    .contentShape(Rectangle())
                    .onTapGesture {
                        dismissDialog(invokeCancel: true)
                    }
                    .transition(.opacity)

                dialogCard
                    .padding(.horizontal, 24)
                    .transition(.scale(scale: 0.92).combined(with: .opacity))
                    .zIndex(1)
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .allowsHitTesting(isPresented)
        .animation(.spring(response: 0.28, dampingFraction: 0.86), value: isPresented)
    }

    private var dialogCard: some View {
        YubraeConfirmDialogCard(
            palette: palette,
            icon: icon,
            title: title,
            message: message,
            confirmTitle: confirmTitle,
            cancelTitle: cancelTitle,
            isDestructive: isDestructive,
            onCancel: {
                dismissDialog(invokeCancel: true)
            },
            onConfirm: {
                dismissDialog(invokeCancel: false)
                onConfirm()
            }
        )
    }

    private func dismissDialog(invokeCancel: Bool) {
        withAnimation(.spring(response: 0.28, dampingFraction: 0.86)) {
            isPresented = false
        }
        if invokeCancel {
            onCancel?()
        }
    }
}

private struct YubraeConfirmDialogCard: View {
    let palette: YubraePalette
    let icon: String
    let title: String
    let message: String
    let confirmTitle: String
    let cancelTitle: String
    let isDestructive: Bool
    let onCancel: () -> Void
    let onConfirm: () -> Void

    var body: some View {
        let accent = isDestructive ? palette.dangerColor : palette.primary
        let confirmFill = LinearGradient(
            colors: isDestructive
                ? [palette.dangerColor, palette.dangerColor.opacity(0.88)]
                : [palette.primary, palette.primary.opacity(0.86)],
            startPoint: .topLeading,
            endPoint: .bottomTrailing
        )

        VStack(spacing: 16) {
            ZStack {
                if palette.isLiquidGlass {
                    Circle()
                        .fill(.ultraThinMaterial)
                        .overlay(Circle().fill(accent.opacity(palette.isDark ? 0.24 : 0.14)))
                        .overlay(Circle().strokeBorder(palette.glassRimGradient, lineWidth: 0.9))
                        .frame(width: 54, height: 54)
                } else {
                    Circle()
                        .fill(accent.opacity(palette.isDark ? 0.22 : 0.14))
                        .frame(width: 52, height: 52)
                }
                Image(systemName: icon)
                    .font(.system(size: 22, weight: .semibold))
                    .foregroundColor(accent)
            }

            VStack(spacing: 8) {
                Text(title)
                    .font(.headline.weight(.bold))
                    .foregroundColor(palette.textPrimary)
                    .multilineTextAlignment(.center)

                Text(message)
                    .font(.subheadline)
                    .foregroundColor(palette.textSecondary)
                    .multilineTextAlignment(.center)
                    .fixedSize(horizontal: false, vertical: true)
            }

            HStack(spacing: 12) {
                Button(action: onCancel) {
                    Text(cancelTitle)
                        .font(.subheadline.weight(.semibold))
                        .lineLimit(1)
                        .minimumScaleFactor(0.85)
                        .foregroundColor(palette.textPrimary)
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 12)
                        .padding(.horizontal, 8)
                        .yubraeGlassInputStyle(palette: palette, cornerRadius: 12)
                }
                .buttonStyle(.plain)

                Button(action: onConfirm) {
                    Text(confirmTitle)
                        .font(.subheadline.weight(.semibold))
                        .lineLimit(1)
                        .minimumScaleFactor(0.85)
                        .foregroundColor(isDestructive ? .white : palette.onPrimary)
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 12)
                        .padding(.horizontal, 8)
                        .background(
                            RoundedRectangle(cornerRadius: 12, style: .continuous)
                                .fill(confirmFill)
                        )
                        .overlay(
                            RoundedRectangle(cornerRadius: 12, style: .continuous)
                                .strokeBorder(
                                    palette.isLiquidGlass
                                        ? Color.white.opacity(palette.isDark ? 0.34 : 0.56)
                                        : Color.clear,
                                    lineWidth: 0.9
                                )
                        )
                }
                .buttonStyle(.plain)
            }
            .padding(.top, 4)
        }
        .padding(22)
        .frame(maxWidth: 340)
        .yubraeGlassCard(palette: palette, cornerRadius: 24, elevated: true)
        .shadow(
            color: Color.black.opacity(palette.isDark ? 0.45 : (palette.isLiquidGlass ? 0.14 : 0.18)),
            radius: 22,
            x: 0,
            y: 10
        )
    }
}

private struct ClearFullScreenCoverBackground: UIViewRepresentable {
    func makeUIView(context: Context) -> UIView {
        let view = ProbeView()
        view.backgroundColor = .clear
        return view
    }

    func updateUIView(_ uiView: UIView, context: Context) {}

    private final class ProbeView: UIView {
        override func didMoveToWindow() {
            super.didMoveToWindow()
            clearHostingBackground()
        }

        override func layoutSubviews() {
            super.layoutSubviews()
            clearHostingBackground()
        }

        private func clearHostingBackground() {
            superview?.superview?.backgroundColor = .clear
            var responder: UIResponder? = self
            while let next = responder?.next {
                if let vc = next as? UIViewController {
                    vc.view.backgroundColor = .clear
                    break
                }
                responder = next
            }
        }
    }
}

private extension View {
    @ViewBuilder
    func yubraeClearFullScreenBackground() -> some View {
        if #available(iOS 16.4, *) {
            self.presentationBackground(Color.clear)
        } else {
            self.background(ClearFullScreenCoverBackground())
        }
    }
}

private struct YubraeConfirmDialogModifier: ViewModifier {
    private enum PendingOutcome {
        case confirm
        case cancel
    }

    @Binding var isPresented: Bool
    let palette: YubraePalette
    let icon: String
    let title: String
    let message: String
    let confirmTitle: String
    let cancelTitle: String
    let isDestructive: Bool
    let onCancel: (() -> Void)?
    let onConfirm: () -> Void

    @State private var pendingOutcome: PendingOutcome?
    @State private var backdropVisible = false

    func body(content: Content) -> some View {
        content
            .fullScreenCover(isPresented: $isPresented, onDismiss: {
                backdropVisible = false
                let outcome = pendingOutcome
                pendingOutcome = nil
                switch outcome {
                case .confirm:
                    onConfirm()
                case .cancel:
                    onCancel?()
                case nil:
                    break
                }
            }) {
                ZStack {
                    Color.black.opacity(backdropVisible ? (palette.isLiquidGlass ? 0.34 : 0.42) : 0.0)
                        .ignoresSafeArea()
                        .contentShape(Rectangle())
                        .onTapGesture {
                            dismissCover(outcome: .cancel)
                        }

                    YubraeConfirmDialogCard(
                        palette: palette,
                        icon: icon,
                        title: title,
                        message: message,
                        confirmTitle: confirmTitle,
                        cancelTitle: cancelTitle,
                        isDestructive: isDestructive,
                        onCancel: {
                            dismissCover(outcome: .cancel)
                        },
                        onConfirm: {
                            dismissCover(outcome: .confirm)
                        }
                    )
                    .padding(.horizontal, 24)
                    .opacity(backdropVisible ? 1 : 0)
                    .scaleEffect(backdropVisible ? 1 : 0.94)
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .background(Color.clear)
                .onAppear {
                    withAnimation(.spring(response: 0.24, dampingFraction: 0.88)) {
                        backdropVisible = true
                    }
                }
                .yubraeClearFullScreenBackground()
            }
    }

    private func dismissCover(outcome: PendingOutcome) {
        pendingOutcome = outcome
        withAnimation(.easeOut(duration: 0.12)) {
            backdropVisible = false
        }
        isPresented = false
    }
}

public extension View {
    func yubraeConfirmDialog(
        isPresented: Binding<Bool>,
        palette: YubraePalette,
        icon: String,
        title: String,
        message: String,
        confirmTitle: String = "确认",
        cancelTitle: String = "取消",
        isDestructive: Bool = false,
        onCancel: (() -> Void)? = nil,
        onConfirm: @escaping () -> Void
    ) -> some View {
        modifier(
            YubraeConfirmDialogModifier(
                isPresented: isPresented,
                palette: palette,
                icon: icon,
                title: title,
                message: message,
                confirmTitle: confirmTitle,
                cancelTitle: cancelTitle,
                isDestructive: isDestructive,
                onCancel: onCancel,
                onConfirm: onConfirm
            )
        )
    }

    @ViewBuilder
    func yubraeScreenBackground(palette: YubraePalette) -> some View {
        self.background(
            YubraeAmbientBackground(palette: palette)
                .ignoresSafeArea()
        )
    }

    @ViewBuilder
    func yubraeGlassCard(
        palette: YubraePalette,
        cornerRadius: CGFloat = 18,
        elevated: Bool = false
    ) -> some View {
        if palette.isLiquidGlass {
            if elevated {
                self
                    .background(
                        YubraeGlassCardBackground(palette: palette, cornerRadius: cornerRadius, elevated: true)
                            .shadow(color: palette.glassShadowColor, radius: 16, x: 0, y: 8)
                    )
                    .overlay(
                        RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
                            .strokeBorder(palette.glassRimGradient, lineWidth: 1.15)
                            .allowsHitTesting(false)
                    )
                    .overlay(
                        RoundedRectangle(cornerRadius: cornerRadius + 0.5, style: .continuous)
                            .strokeBorder(palette.outerHairline, lineWidth: 0.5)
                            .padding(-0.5)
                            .allowsHitTesting(false)
                    )
            } else {
                self
                    .background(
                        YubraeGlassCardBackground(palette: palette, cornerRadius: cornerRadius, elevated: false)
                    )
                    .overlay(
                        RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
                            .strokeBorder(palette.glassRimGradient, lineWidth: 0.90)
                            .allowsHitTesting(false)
                    )
                    .overlay(
                        RoundedRectangle(cornerRadius: cornerRadius + 0.5, style: .continuous)
                            .strokeBorder(palette.outerHairline, lineWidth: 0.5)
                            .padding(-0.5)
                            .allowsHitTesting(false)
                    )
            }
        } else {
            self
                .background(
                    RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
                        .fill(palette.surface)
                )
                .overlay(
                    RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
                        .strokeBorder(palette.outline, lineWidth: 0.8)
                        .allowsHitTesting(false)
                )
        }
    }

    /// Glisse Glass-on-Glass 卡片内部嵌套控件降噪柔底：替代多层亮面折光边框重叠，无离屏阴影。
    @ViewBuilder
    func yubraeGlassWithin(
        palette: YubraePalette,
        cornerRadius: CGFloat = 12,
        active: Bool = false,
        tint: Color? = nil
    ) -> some View {
        if palette.isLiquidGlass {
            let fillColor: Color = {
                if let tint {
                    return tint.opacity(active ? (palette.isDark ? 0.24 : 0.16) : (palette.isDark ? 0.13 : 0.08))
                }
                return active ? palette.withinActiveFill : palette.withinFill
            }()
            let strokeColor: Color = {
                if active {
                    return (tint ?? palette.primary).opacity(palette.isDark ? 0.42 : 0.30)
                }
                return palette.isDark ? Color.white.opacity(0.08) : Color.black.opacity(0.05)
            }()
            self
                .background(
                    RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
                        .fill(fillColor)
                )
                .overlay(
                    RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
                        .strokeBorder(strokeColor, lineWidth: active ? 0.75 : 0.5)
                        .allowsHitTesting(false)
                )
        } else {
            let fillColor: Color = {
                if let tint {
                    return tint.opacity(active ? 0.16 : 0.09)
                }
                return active ? palette.accentSoftFill : palette.surfaceSecondary
            }()
            let strokeColor: Color = active
                ? (tint ?? palette.primary).opacity(0.42)
                : palette.outline.opacity(0.75)
            self
                .background(
                    RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
                        .fill(fillColor)
                )
                .overlay(
                    RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
                        .strokeBorder(strokeColor, lineWidth: 0.7)
                        .allowsHitTesting(false)
                )
        }
    }

    @ViewBuilder
    func yubraeGlassHeroCard(
        palette: YubraePalette,
        cornerRadius: CGFloat = 22
    ) -> some View {
        if palette.isLiquidGlass {
            self
                .background(
                    ZStack {
                        RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
                            .fill(palette.heroGradient)
                        RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
                            .fill(
                                LinearGradient(
                                    colors: [
                                        Color.white.opacity(palette.isDark ? 0.16 : 0.28),
                                        Color.white.opacity(0.03),
                                        Color.clear
                                    ],
                                    startPoint: .topLeading,
                                    endPoint: .bottomTrailing
                                )
                            )
                    }
                    .shadow(color: palette.primary.opacity(palette.isDark ? 0.30 : 0.24), radius: 16, x: 0, y: 8)
                )
                .overlay(
                    RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
                        .strokeBorder(
                            LinearGradient(
                                colors: [
                                    palette.heroBorder,
                                    Color.white.opacity(0.18),
                                    palette.glassBorderBottom
                                ],
                                startPoint: .topLeading,
                                endPoint: .bottomTrailing
                            ),
                            lineWidth: 1.1
                        )
                        .allowsHitTesting(false)
                )
        } else {
            self
                .background(
                    RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
                        .fill(palette.heroGradient)
                        .shadow(color: palette.primary.opacity(0.22), radius: 14, x: 0, y: 8)
                )
        }
    }

    @ViewBuilder
    func yubraeGlassPill(
        palette: YubraePalette,
        selected: Bool = false
    ) -> some View {
        if palette.isLiquidGlass {
            if selected {
                self
                    .background(
                        ZStack {
                            Capsule(style: .continuous)
                                .fill(
                                    LinearGradient(
                                        colors: [palette.primary, palette.primary.opacity(0.84)],
                                        startPoint: .topLeading,
                                        endPoint: .bottomTrailing
                                    )
                                )
                            Capsule(style: .continuous)
                                .fill(
                                    LinearGradient(
                                        colors: [Color.white.opacity(0.28), Color.clear],
                                        startPoint: .top,
                                        endPoint: .bottom
                                    )
                                )
                        }
                    )
                    .overlay(
                        Capsule(style: .continuous)
                            .strokeBorder(
                                LinearGradient(
                                    colors: [
                                        Color.white.opacity(palette.isDark ? 0.44 : 0.68),
                                        Color.white.opacity(0.12)
                                    ],
                                    startPoint: .topLeading,
                                    endPoint: .bottomTrailing
                                ),
                                lineWidth: 0.9
                            )
                            .allowsHitTesting(false)
                    )
                    .shadow(color: palette.primary.opacity(palette.isDark ? 0.34 : 0.22), radius: 7, x: 0, y: 3)
            } else {
                self
                    .background(
                        ZStack {
                            Capsule(style: .continuous)
                                .fill(.ultraThinMaterial)
                                .opacity(palette.glassMaterialOpacity)
                            Capsule(style: .continuous)
                                .fill(palette.glassTint)
                            Capsule(style: .continuous)
                                .fill(
                                    LinearGradient(
                                        colors: [palette.glassHighlight.opacity(0.26), Color.clear],
                                        startPoint: .topLeading,
                                        endPoint: .bottomTrailing
                                    )
                                )
                        }
                    )
                    .overlay(
                        Capsule(style: .continuous)
                            .strokeBorder(palette.glassRimGradient, lineWidth: 0.85)
                            .allowsHitTesting(false)
                    )
            }
        } else {
            self
                .background(
                    Capsule(style: .continuous)
                        .fill(selected ? palette.primary : palette.surfaceSecondary)
                )
                .overlay(
                    Capsule(style: .continuous)
                        .strokeBorder(selected ? Color.clear : palette.outline.opacity(0.7), lineWidth: 0.7)
                        .allowsHitTesting(false)
                )
        }
    }

    @ViewBuilder
    func yubraeGlassInputStyle(
        palette: YubraePalette,
        cornerRadius: CGFloat = 12
    ) -> some View {
        if palette.isLiquidGlass {
            self
                .background(
                    ZStack {
                        RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
                            .fill(.ultraThinMaterial)
                            .opacity(palette.glassMaterialOpacity)
                        RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
                            .fill(palette.glassInputFill)
                    }
                )
                .overlay(
                    RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
                        .strokeBorder(palette.glassRimGradient, lineWidth: 0.9)
                        .allowsHitTesting(false)
                )
        } else {
            self
                .background(
                    RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
                        .fill(palette.surfaceSecondary)
                )
                .overlay(
                    RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
                        .strokeBorder(palette.outline, lineWidth: 0.8)
                        .allowsHitTesting(false)
                )
        }
    }

    @ViewBuilder
    func yubraeGlassListRowBackground(palette: YubraePalette) -> some View {
        if palette.isLiquidGlass {
            self.listRowBackground(YubraeGlassListRowBackground(palette: palette))
        } else {
            self
        }
    }

    func yubraeFloatingTabScrollBottomPadding(
        palette: YubraePalette,
        base: CGFloat = 16
    ) -> some View {
        modifier(YubraeFloatingTabScrollBottomPaddingModifier(palette: palette, base: base))
    }

    @ViewBuilder
    func yubraeSheetStyle(palette: YubraePalette) -> some View {
        if #available(iOS 16.4, *) {
            if palette.isLiquidGlass {
                self
                    .presentationDragIndicator(.visible)
                    .presentationCornerRadius(28)
                    .presentationBackground(.thinMaterial)
                    .tint(palette.primary)
                    .environment(\.yubraeFloatingTabBottomInset, 0)
            } else {
                self
                    .presentationDragIndicator(.visible)
                    .presentationCornerRadius(24)
                    .tint(palette.primary)
                    .environment(\.yubraeFloatingTabBottomInset, 0)
            }
        } else {
            self
                .presentationDragIndicator(.visible)
                .tint(palette.primary)
                .environment(\.yubraeFloatingTabBottomInset, 0)
        }
    }
}

/// 轻量 GitHub Release Notes Markdown 清洗与富文本解析工具（iOS 16+）。
public enum YubraeReleaseNotesFormatter {
    public static func cleanedPlainText(_ raw: String) -> String {
        attributedLines(raw)
            .map { String($0.characters) }
            .joined(separator: "\n")
    }

    public static func attributedLines(_ raw: String) -> [AttributedString] {
        let normalized = raw
            .replacingOccurrences(of: "\r\n", with: "\n")
            .replacingOccurrences(of: "\r", with: "\n")

        var result: [AttributedString] = []
        for rawLine in normalized.split(separator: "\n", omittingEmptySubsequences: false) {
            let lineStr = String(rawLine)
            let trimmed = lineStr.trimmingCharacters(in: .whitespaces)
            if trimmed.isEmpty || isHorizontalRule(trimmed) {
                continue
            }

            let leadingSpaces = lineStr.prefix(while: { $0 == " " || $0 == "\t" }).count
            if let headingContent = stripHeadingPrefix(trimmed) {
                let parsed = parseInline(headingContent, forceBold: true)
                if !String(parsed.characters).trimmingCharacters(in: .whitespaces).isEmpty {
                    result.append(parsed)
                }
                continue
            }

            if let bulletContent = stripBulletPrefix(trimmed) {
                let bulletPrefix = leadingSpaces >= 2 ? "  • " : "• "
                let contentAttr = parseInline(bulletContent, forceBold: false)
                if !String(contentAttr.characters).trimmingCharacters(in: .whitespaces).isEmpty {
                    var lineAttr = AttributedString(bulletPrefix)
                    lineAttr.append(contentAttr)
                    result.append(lineAttr)
                }
                continue
            }

            let parsed = parseInline(trimmed, forceBold: false)
            if !String(parsed.characters).trimmingCharacters(in: .whitespaces).isEmpty {
                result.append(parsed)
            }
        }
        return result
    }

    private static func isHorizontalRule(_ trimmed: String) -> Bool {
        let stripped = trimmed.replacingOccurrences(of: " ", with: "")
        guard stripped.count >= 3, let first = stripped.first else { return false }
        guard first == "-" || first == "*" || first == "_" else { return false }
        return stripped.allSatisfy { $0 == first }
    }

    private static func stripHeadingPrefix(_ trimmed: String) -> String? {
        var hashCount = 0
        var idx = trimmed.startIndex
        while idx < trimmed.endIndex && trimmed[idx] == "#" {
            hashCount += 1
            idx = trimmed.index(after: idx)
        }
        guard hashCount >= 1 && hashCount <= 6 else { return nil }
        guard idx < trimmed.endIndex && trimmed[idx].isWhitespace else { return nil }
        let rest = trimmed[idx...].trimmingCharacters(in: .whitespaces)
        return rest.replacingOccurrences(of: #"\s+#+\s*$"#, with: "", options: .regularExpression)
    }

    private static func stripBulletPrefix(_ trimmed: String) -> String? {
        for marker in ["- ", "* ", "+ ", "• "] {
            if trimmed.hasPrefix(marker) {
                return String(trimmed.dropFirst(marker.count)).trimmingCharacters(in: .whitespaces)
            }
        }
        return nil
    }

    private static func replaceMarkdownLinks(_ input: String) -> String {
        guard input.contains("[") && input.contains("](") else { return input }
        return input.replacingOccurrences(
            of: #"\[([^\]]+)\]\((https?://[^\s\)]+)\)"#,
            with: "$1",
            options: .regularExpression
        )
    }

    private static func parseInline(_ input: String, forceBold: Bool) -> AttributedString {
        let linkCleaned = replaceMarkdownLinks(input)
        var output = AttributedString()
        var cursor = linkCleaned.startIndex
        let end = linkCleaned.endIndex

        while cursor < end {
            if linkCleaned[cursor...].hasPrefix("***") {
                let afterOpen = linkCleaned.index(cursor, offsetBy: 3)
                if let closeRange = linkCleaned.range(of: "***", range: afterOpen..<end) {
                    let inner = String(linkCleaned[afterOpen..<closeRange.lowerBound])
                        .replacingOccurrences(of: "**", with: "")
                        .replacingOccurrences(of: "`", with: "")
                    if !inner.isEmpty {
                        output.append(makeSegment(inner, bold: true, italic: true, code: false))
                    }
                    cursor = closeRange.upperBound
                    continue
                }
            }

            if linkCleaned[cursor...].hasPrefix("**") {
                let afterOpen = linkCleaned.index(cursor, offsetBy: 2)
                if let closeRange = linkCleaned.range(of: "**", range: afterOpen..<end) {
                    let inner = String(linkCleaned[afterOpen..<closeRange.lowerBound])
                        .replacingOccurrences(of: "**", with: "")
                        .replacingOccurrences(of: "`", with: "")
                    if !inner.isEmpty {
                        output.append(makeSegment(inner, bold: true, italic: false, code: false))
                    }
                    cursor = closeRange.upperBound
                    continue
                } else {
                    cursor = afterOpen
                    continue
                }
            }

            if linkCleaned[cursor] == "`" {
                let afterOpen = linkCleaned.index(after: cursor)
                if let closeIdx = linkCleaned[afterOpen..<end].firstIndex(of: "`") {
                    let inner = String(linkCleaned[afterOpen..<closeIdx])
                    if !inner.isEmpty {
                        output.append(makeSegment(inner, bold: forceBold, italic: false, code: true))
                    }
                    cursor = linkCleaned.index(after: closeIdx)
                    continue
                } else {
                    cursor = afterOpen
                    continue
                }
            }

            let nextStart = cursor
            var scan = linkCleaned.index(after: cursor)
            while scan < end {
                if linkCleaned[scan] == "`" || linkCleaned[scan...].hasPrefix("**") {
                    break
                }
                scan = linkCleaned.index(after: scan)
            }
            let plain = String(linkCleaned[nextStart..<scan])
            output.append(makeSegment(plain, bold: forceBold, italic: false, code: false))
            cursor = scan
        }

        return normalizeSpaces(output)
    }

    private static func makeSegment(_ text: String, bold: Bool, italic: Bool, code: Bool) -> AttributedString {
        var seg = AttributedString(text)
        var intent: InlinePresentationIntent = []
        if bold { intent.insert(.stronglyEmphasized) }
        if italic { intent.insert(.emphasized) }
        if code { intent.insert(.code) }
        if !intent.isEmpty {
            seg.inlinePresentationIntent = intent
        }
        return seg
    }

    private static func normalizeSpaces(_ attr: AttributedString) -> AttributedString {
        var result = attr
        while let range = result.range(of: "  ") {
            result.replaceSubrange(range, with: AttributedString(" "))
        }
        while let first = result.characters.first, first.isWhitespace {
            let nextIdx = result.index(afterCharacter: result.startIndex)
            result.removeSubrange(result.startIndex..<nextIdx)
        }
        while let last = result.characters.last, last.isWhitespace {
            let prevIdx = result.index(beforeCharacter: result.endIndex)
            result.removeSubrange(prevIdx..<result.endIndex)
        }
        return result
    }
}

/// Glisse 级液态玻璃按压样式：敏捷弹簧膨润微扩至 `1.05x` 并叠顶部冷白镜面闪光，松手清脆弹性回弹；尊重 `accessibilityReduceMotion`。
public struct YubraeLiquidPressStyle: ButtonStyle {
    public var palette: YubraePalette?
    public var scale: CGFloat
    public var cornerRadius: CGFloat
    public var showSpecularFlash: Bool

    public init(
        palette: YubraePalette? = nil,
        scale: CGFloat = 1.05,
        cornerRadius: CGFloat = 14,
        showSpecularFlash: Bool = true
    ) {
        self.palette = palette
        self.scale = scale
        self.cornerRadius = cornerRadius
        self.showSpecularFlash = showSpecularFlash
    }

    public func makeBody(configuration: Configuration) -> some View {
        YubraeLiquidPressBody(
            configuration: configuration,
            palette: palette,
            scale: scale,
            cornerRadius: cornerRadius,
            showSpecularFlash: showSpecularFlash
        )
    }
}

private struct YubraeLiquidPressBody: View {
    let configuration: ButtonStyle.Configuration
    let palette: YubraePalette?
    let scale: CGFloat
    let cornerRadius: CGFloat
    let showSpecularFlash: Bool

    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        if palette?.isLiquidGlass == false {
            configuration.label
        } else if reduceMotion {
            configuration.label
                .opacity(configuration.isPressed ? 0.72 : 1.0)
                .animation(.easeOut(duration: 0.14), value: configuration.isPressed)
        } else {
            let isDark = palette?.isDark ?? false
            configuration.label
                .overlay {
                    if showSpecularFlash {
                        RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
                            .fill(
                                LinearGradient(
                                    colors: [
                                        Color.white.opacity(isDark ? 0.28 : 0.44),
                                        Color.white.opacity(0.06),
                                        Color.clear
                                    ],
                                    startPoint: .top,
                                    endPoint: .bottom
                                )
                            )
                            .opacity(configuration.isPressed ? 1.0 : 0.0)
                            .allowsHitTesting(false)
                    }
                }
                .scaleEffect(configuration.isPressed ? scale : 1.0)
                .animation(
                    configuration.isPressed
                        ? .spring(response: 0.24, dampingFraction: 0.68)
                        : .spring(response: 0.34, dampingFraction: 0.60),
                    value: configuration.isPressed
                )
        }
    }
}

private struct YubraeSegmentedWidthPreferenceKey: PreferenceKey {
    static var defaultValue: CGFloat = 0
    static func reduce(value: inout CGFloat, nextValue: () -> CGFloat) {
        let next = nextValue()
        if next > 0 {
            value = next
        }
    }
}

/// Glisse 级连续滑动液态分段控制器：支持点击弹簧滑行、横向拖拽切换、抬起虹彩光边与触感反馈。
public struct YubraeLiquidSegmentedControl<Item: Hashable>: View {
    public let items: [Item]
    @Binding public var selection: Item
    public let palette: YubraePalette
    public var accentColor: Color?
    public let label: (Item) -> String

    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.scenePhase) private var scenePhase
    @State private var controlWidth: CGFloat = 0
    @State private var isDragging = false
    @State private var dragFractionIndex: CGFloat? = nil
    @State private var lastHapticIndex: Int? = nil
    @GestureState private var isDragGestureTracking = false

    public init(
        items: [Item],
        selection: Binding<Item>,
        palette: YubraePalette,
        accentColor: Color? = nil,
        label: @escaping (Item) -> String
    ) {
        self.items = items
        self._selection = selection
        self.palette = palette
        self.accentColor = accentColor
        self.label = label
    }

    private func resetDragState(animated: Bool) {
        guard isDragging || dragFractionIndex != nil || lastHapticIndex != nil else { return }
        let resetBlock = {
            isDragging = false
            dragFractionIndex = nil
            lastHapticIndex = nil
        }
        if animated {
            withAnimation(
                reduceMotion
                    ? .easeOut(duration: 0.14)
                    : .spring(response: 0.34, dampingFraction: 0.76)
            ) {
                resetBlock()
            }
        } else {
            var tx = Transaction()
            tx.disablesAnimations = true
            withTransaction(tx) {
                resetBlock()
            }
        }
    }

    public var body: some View {
        if items.isEmpty {
            EmptyView()
        } else {
            let inset: CGFloat = 3
            let count = items.count
            let selectedIndex = items.firstIndex(of: selection) ?? 0
            let activeProgress = (isDragging ? dragFractionIndex : nil) ?? CGFloat(selectedIndex)
            let highlightedIndex = min(max(Int(activeProgress.rounded()), 0), count - 1)
            let resolvedAccent = accentColor ?? palette.primary

            HStack(spacing: 0) {
                ForEach(Array(items.enumerated()), id: \.offset) { index, item in
                    let isHighlighted = index == highlightedIndex
                    let textColor: Color = {
                        if isHighlighted {
                            if accentColor != nil {
                                return resolvedAccent
                            }
                            return palette.textPrimary
                        }
                        return palette.textSecondary
                    }()

                    Text(label(item))
                        .font(.system(size: 13, weight: isHighlighted ? .semibold : .medium))
                        .lineLimit(1)
                        .minimumScaleFactor(0.75)
                        .foregroundColor(textColor)
                        .padding(.horizontal, 8)
                        .frame(maxWidth: .infinity, minHeight: 30)
                        .contentShape(Rectangle())
                        .onTapGesture {
                            if isDragging || dragFractionIndex != nil || lastHapticIndex != nil {
                                resetDragState(animated: true)
                            }
                            guard selection != item else { return }
                            triggerSelectionHaptic()
                            if reduceMotion {
                                selection = item
                            } else {
                                withAnimation(.spring(response: 0.34, dampingFraction: 0.76)) {
                                    selection = item
                                }
                            }
                        }
                        .accessibilityElement(children: .ignore)
                        .accessibilityLabel(label(item))
                        .accessibilityAddTraits(index == selectedIndex ? [.isButton, .isSelected] : [.isButton])
                }
            }
            .padding(inset)
            .background {
                GeometryReader { geo in
                    let trackWidth = max(1, geo.size.width - inset * 2)
                    let slotWidth = trackWidth / CGFloat(count)
                    let thumbHeight = max(20, geo.size.height - inset * 2)
                    let thumbCenterX = inset + (activeProgress + 0.5) * slotWidth
                    let thumbCenterY = geo.size.height / 2

                    ZStack(alignment: .topLeading) {
                        if palette.isLiquidGlass {
                            Capsule(style: .continuous)
                                .fill(palette.withinFill)
                                .overlay(
                                    Capsule(style: .continuous)
                                        .strokeBorder(palette.outerHairline, lineWidth: 0.5)
                                )
                        } else {
                            RoundedRectangle(cornerRadius: 9, style: .continuous)
                                .fill(palette.surfaceSecondary)
                                .overlay(
                                    RoundedRectangle(cornerRadius: 9, style: .continuous)
                                        .strokeBorder(palette.outline.opacity(0.8), lineWidth: 0.6)
                                )
                        }

                        if geo.size.width > inset * 2 && geo.size.height > inset * 2 {
                            segmentedThumbView(
                                width: max(16, slotWidth),
                                height: thumbHeight,
                                resolvedAccent: resolvedAccent
                            )
                            .position(x: thumbCenterX, y: thumbCenterY)
                        }
                    }
                    .frame(width: geo.size.width, height: geo.size.height, alignment: .topLeading)
                    .preference(key: YubraeSegmentedWidthPreferenceKey.self, value: geo.size.width)
                }
                .allowsHitTesting(false)
            }
            .onPreferenceChange(YubraeSegmentedWidthPreferenceKey.self) { newWidth in
                controlWidth = newWidth
            }
            .simultaneousGesture(
                DragGesture(minimumDistance: 6, coordinateSpace: .local)
                    .updating($isDragGestureTracking) { _, state, _ in
                        state = true
                    }
                    .onChanged { value in
                        guard count > 1, controlWidth > inset * 2 else { return }
                        if !isDragging {
                            if abs(value.translation.height) > abs(value.translation.width) * 1.15
                                && abs(value.translation.height) > 6 {
                                return
                            }
                            guard abs(value.translation.width) >= 6 else { return }
                            withAnimation(
                                reduceMotion
                                    ? .easeOut(duration: 0.12)
                                    : .spring(response: 0.22, dampingFraction: 0.72)
                            ) {
                                isDragging = true
                            }
                        }
                        let trackWidth = max(1, controlWidth - inset * 2)
                        let slotWidth = trackWidth / CGFloat(count)
                        let raw = (value.location.x - inset - slotWidth * 0.5) / slotWidth
                        let clamped = min(max(raw, 0), CGFloat(count - 1))
                        dragFractionIndex = clamped
                        let hovered = min(max(Int(clamped.rounded()), 0), count - 1)
                        if lastHapticIndex != hovered {
                            lastHapticIndex = hovered
                            triggerSelectionHaptic()
                        }
                    }
                    .onEnded { value in
                        guard isDragging else {
                            dragFractionIndex = nil
                            lastHapticIndex = nil
                            return
                        }
                        let trackWidth = max(1, controlWidth - inset * 2)
                        let slotWidth = trackWidth / CGFloat(count)
                        let raw = (value.location.x - inset - slotWidth * 0.5) / slotWidth
                        let clamped = min(max(raw, 0), CGFloat(count - 1))
                        let finalIndex = min(max(Int(clamped.rounded()), 0), count - 1)
                        if lastHapticIndex != finalIndex {
                            triggerSelectionHaptic()
                        }
                        lastHapticIndex = nil
                        let targetItem = items[finalIndex]
                        withAnimation(
                            reduceMotion
                                ? .easeOut(duration: 0.14)
                                : .spring(response: 0.34, dampingFraction: 0.76)
                        ) {
                            isDragging = false
                            dragFractionIndex = nil
                            if selection != targetItem {
                                selection = targetItem
                            }
                        }
                    }
            )
            .onChange(of: scenePhase) { newPhase in
                if newPhase != .active {
                    resetDragState(animated: false)
                }
            }
            .onChange(of: selection) { _ in
                if isDragging || dragFractionIndex != nil || lastHapticIndex != nil {
                    resetDragState(animated: true)
                }
            }
            .onChange(of: isDragGestureTracking) { tracking in
                if !tracking && (isDragging || dragFractionIndex != nil || lastHapticIndex != nil) {
                    DispatchQueue.main.async {
                        if !isDragGestureTracking && (isDragging || dragFractionIndex != nil || lastHapticIndex != nil) {
                            resetDragState(animated: true)
                        }
                    }
                }
            }
            .onChange(of: items.count) { _ in
                resetDragState(animated: false)
            }
            .onDisappear {
                resetDragState(animated: false)
            }
            .animation(
                reduceMotion
                    ? .easeOut(duration: 0.14)
                    : .spring(response: 0.34, dampingFraction: 0.76),
                value: selectedIndex
            )
        }
    }

    @ViewBuilder
    private func segmentedThumbView(width: CGFloat, height: CGFloat, resolvedAccent: Color) -> some View {
        let liftScale: CGFloat = (isDragging && !reduceMotion) ? 1.045 : 1.0
        if palette.isLiquidGlass {
            let thumbFill: Color = {
                if let accentColor {
                    return accentColor.opacity(palette.isDark ? 0.28 : 0.18)
                }
                let thumbAlpha = YubraeTheme.liquidGlassSegmentedThumbAlpha(
                    isDark: palette.isDark,
                    transparency: palette.liquidGlassTransparency
                )
                return palette.isDark
                    ? Color(argbHex: 0xFF273952).opacity(thumbAlpha)
                    : Color.white.opacity(thumbAlpha)
            }()
            let restingBorder: LinearGradient = {
                if let accentColor {
                    return LinearGradient(
                        colors: [accentColor.opacity(0.50), accentColor.opacity(0.24)],
                        startPoint: .topLeading,
                        endPoint: .bottomTrailing
                    )
                }
                return palette.glassRimGradient
            }()

            ZStack {
                Capsule(style: .continuous)
                    .fill(thumbFill)
                Capsule(style: .continuous)
                    .fill(
                        LinearGradient(
                            colors: [
                                Color.white.opacity(palette.isDark ? 0.22 : 0.74),
                                Color.clear
                            ],
                            startPoint: .top,
                            endPoint: .bottom
                        )
                    )
            }
            .overlay(
                Capsule(style: .continuous)
                    .strokeBorder(
                        isDragging ? palette.chromaticRimGradient : restingBorder,
                        lineWidth: isDragging ? 1.15 : 0.85
                    )
            )
            .frame(width: width, height: height)
            .scaleEffect(liftScale)
            .shadow(
                color: isDragging ? palette.glassShadowColor : Color.clear,
                radius: isDragging ? 8 : 0,
                x: 0,
                y: isDragging ? 3 : 0
            )
        } else {
            let thumbFill: Color = accentColor != nil
                ? resolvedAccent.opacity(palette.isDark ? 0.26 : 0.16)
                : palette.surface
            let strokeColor: Color = accentColor != nil
                ? resolvedAccent.opacity(0.42)
                : palette.outline.opacity(0.65)
            RoundedRectangle(cornerRadius: 7, style: .continuous)
                .fill(thumbFill)
                .overlay(
                    RoundedRectangle(cornerRadius: 7, style: .continuous)
                        .strokeBorder(strokeColor, lineWidth: 0.65)
                )
                .frame(width: width, height: height)
                .scaleEffect(liftScale)
                .shadow(
                    color: Color.black.opacity(palette.isDark ? 0.24 : 0.08),
                    radius: isDragging ? 5 : 2,
                    x: 0,
                    y: 1
                )
        }
    }

    private func triggerSelectionHaptic() {
        let generator = UISelectionFeedbackGenerator()
        generator.prepare()
        generator.selectionChanged()
    }
}

/// iOS 16+ 原生 `Layout` 协议流式换行布局，用于标签与快捷选项芯片。
public struct YubraeFlowLayout: Layout {
    public var spacing: CGFloat
    public var lineSpacing: CGFloat

    public init(spacing: CGFloat = 8, lineSpacing: CGFloat = 8) {
        self.spacing = spacing
        self.lineSpacing = lineSpacing
    }

    private struct RowItem {
        let index: Int
        let size: CGSize
        let xOffset: CGFloat
    }

    private struct Row {
        var items: [RowItem] = []
        var width: CGFloat = 0
        var height: CGFloat = 0
    }

    private func resolvedMaxWidth(for proposal: ProposedViewSize) -> CGFloat {
        proposal.width ?? proposal.replacingUnspecifiedDimensions(by: CGSize(width: 320, height: 0)).width
    }

    private func computeRows(maxWidth: CGFloat, subviews: Subviews) -> [Row] {
        guard !subviews.isEmpty else { return [] }
        let clampWidth: CGFloat? = (maxWidth.isFinite && maxWidth > 0) ? maxWidth : nil
        var rows: [Row] = []
        var currentRow = Row()
        var currentX: CGFloat = 0

        for (index, subview) in subviews.enumerated() {
            let idealSize = subview.sizeThatFits(.unspecified)
            let itemSize: CGSize
            if let clampWidth, idealSize.width > clampWidth {
                let constrained = subview.sizeThatFits(ProposedViewSize(width: clampWidth, height: nil))
                itemSize = CGSize(width: min(constrained.width, clampWidth), height: constrained.height)
            } else if let clampWidth {
                itemSize = CGSize(width: min(idealSize.width, clampWidth), height: idealSize.height)
            } else {
                itemSize = idealSize
            }

            if !currentRow.items.isEmpty && currentX + itemSize.width > maxWidth {
                rows.append(currentRow)
                currentRow = Row()
                currentX = 0
            }

            currentRow.items.append(RowItem(index: index, size: itemSize, xOffset: currentX))
            currentRow.width = currentX + itemSize.width
            currentRow.height = max(currentRow.height, itemSize.height)
            currentX += itemSize.width + spacing
        }

        if !currentRow.items.isEmpty {
            rows.append(currentRow)
        }
        return rows
    }

    public func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let maxWidth = resolvedMaxWidth(for: proposal)
        let rows = computeRows(maxWidth: maxWidth, subviews: subviews)
        guard !rows.isEmpty else { return .zero }

        let totalWidth = rows.map(\.width).max() ?? 0
        let totalHeight = rows.reduce(CGFloat(0)) { $0 + $1.height }
            + CGFloat(max(0, rows.count - 1)) * lineSpacing
        let finalWidth = maxWidth.isFinite ? min(maxWidth, totalWidth) : totalWidth
        return CGSize(width: finalWidth, height: totalHeight)
    }

    public func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        let maxWidth = bounds.width > 0 ? bounds.width : resolvedMaxWidth(for: proposal)
        let rows = computeRows(maxWidth: maxWidth, subviews: subviews)
        var currentY = bounds.minY

        for row in rows {
            for item in row.items {
                let y = currentY + (row.height - item.size.height) / 2
                subviews[item.index].place(
                    at: CGPoint(x: bounds.minX + item.xOffset, y: y),
                    proposal: ProposedViewSize(width: item.size.width, height: item.size.height)
                )
            }
            currentY += row.height + lineSpacing
        }
    }
}
