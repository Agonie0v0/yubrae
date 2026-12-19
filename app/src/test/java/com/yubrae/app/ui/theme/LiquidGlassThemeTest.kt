package com.yubrae.app.ui.theme

import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import com.yubrae.app.data.prefs.ThemeStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

class LiquidGlassThemeTest {

    @Test
    fun themePresets_includes11ThemesWithLiquidGlassMetadata() {
        assertEquals(11, ThemeStyle.all.distinct().size)
        assertTrue(ThemeStyle.LIQUID_GLASS in ThemeStyle.all)

        assertEquals(11, KairoThemePresets.all.size)
        assertEquals(ThemeStyle.YIMU_FRESH, KairoThemePresets.all.first().id)

        val glassPreset = KairoThemePresets.find(ThemeStyle.LIQUID_GLASS)
        assertEquals(ThemeStyle.LIQUID_GLASS, glassPreset.id)
        assertEquals("液态玻璃", glassPreset.nameZh)
        assertEquals("通透折光 · 冰晶浮层", glassPreset.taglineZh)
        assertEquals(Color(0xFF0A7AFF), glassPreset.previewPrimary)

        // 未知样式保持回退至默认薄荷清风
        assertEquals(ThemeStyle.YIMU_FRESH, KairoThemePresets.find("UNKNOWN_STYLE").id)
    }

    @Test
    fun semanticColors_nonLiquidGlassThemesStayZeroIntrusion() {
        val nonGlassStyles = ThemeStyle.all.filterNot { it == ThemeStyle.LIQUID_GLASS }
        assertEquals(10, nonGlassStyles.size)

        nonGlassStyles.forEach { style ->
            listOf(
                false to false,
                true to false,
                true to true
            ).forEach { (dark, oled) ->
                val semantic = resolveKairoSemanticColors(
                    themeStyle = style,
                    darkTheme = dark,
                    oledPureBlack = oled
                )
                assertFalse("Expected isLiquidGlass=false for $style ($dark, $oled)", semantic.isLiquidGlass)
                assertNull("Expected glass=null for $style ($dark, $oled)", semantic.glass)
            }
        }
    }

    @Test
    fun liquidGlassPalette_lightDarkOledColorsAndTokensMatchSpec() {
        val lightScheme = resolveThemeColorScheme(ThemeStyle.LIQUID_GLASS, darkTheme = false, oledPureBlack = false)
        assertEquals(Color(0xFF0F1D2E), lightScheme.onBackground)
        assertEquals(Color(0xFF0F1D2E), lightScheme.onSurface)
        assertEquals(Color(0xFF0A7AFF), lightScheme.primary)

        val darkScheme = resolveThemeColorScheme(ThemeStyle.LIQUID_GLASS, darkTheme = true, oledPureBlack = false)
        assertEquals(Color(0xFFEAF2FF), darkScheme.onBackground)
        assertEquals(Color(0xFFEAF2FF), darkScheme.onSurface)
        assertEquals(Color(0xFF66B8FF), darkScheme.primary)

        val oledScheme = resolveThemeColorScheme(ThemeStyle.LIQUID_GLASS, darkTheme = true, oledPureBlack = true)
        assertEquals(Color.Black, oledScheme.background)
        assertEquals(Color.Black, oledScheme.surface)
        assertEquals(Color(0xFFEAF2FF), oledScheme.onSurface)
        assertEquals(Color(0xFF66B8FF), oledScheme.primary)

        val lightTokens = resolveLiquidGlassTokens(darkTheme = false, oledPureBlack = false)
        assertFalse(lightTokens.isDark)
        assertFalse(lightTokens.isOledPureBlack)
        assertTrue(lightTokens.cardFill.alpha in 0.55f..0.85f)
        assertTrue(lightTokens.fabGradient.size >= 2)
        assertEquals(Color(0x0F000000), lightTokens.outerHairline)
        assertEquals(Color(0x0D000000), lightTokens.withinFill)
        assertEquals(Color(0x1A000000), lightTokens.withinActiveFill)
        assertEquals(3, lightTokens.chromaticRimColors.size)

        val darkTokens = resolveLiquidGlassTokens(darkTheme = true, oledPureBlack = false)
        assertTrue(darkTokens.isDark)
        assertFalse(darkTokens.isOledPureBlack)
        assertTrue(darkTokens.cardFill.alpha in 0.55f..0.85f)
        assertEquals(Color(0x1AFFFFFF), darkTokens.outerHairline)
        assertEquals(Color(0x16FFFFFF), darkTokens.withinFill)
        assertEquals(Color(0x26FFFFFF), darkTokens.withinActiveFill)
        assertEquals(3, darkTokens.chromaticRimColors.size)

        val oledTokens = resolveLiquidGlassTokens(darkTheme = true, oledPureBlack = true)
        assertTrue(oledTokens.isDark)
        assertTrue(oledTokens.isOledPureBlack)
        assertEquals(Color.Black, oledTokens.backdropBase)
        assertTrue(oledTokens.orbPrimary.alpha <= 0.12f)
        assertTrue(oledTokens.rimTopStart.blue > oledTokens.rimTopStart.red)
        assertTrue(oledTokens.rimTopStart.alpha in 0.18f..0.36f)
        assertEquals(Color(0x20FFFFFF), oledTokens.outerHairline)
        assertTrue(oledTokens.withinActiveFill.alpha > oledTokens.withinFill.alpha)
        assertEquals(3, oledTokens.chromaticRimColors.size)
    }

    @Test
    fun liquidGlass_chromaticRimAndWithinTokensMaintainOpticalHierarchy() {
        listOf(
            false to false,
            true to false,
            true to true
        ).forEach { (dark, oled) ->
            val tokens = resolveLiquidGlassTokens(darkTheme = dark, oledPureBlack = oled)
            assertTrue(
                "withinActiveFill alpha should exceed withinFill alpha for ($dark,$oled)",
                tokens.withinActiveFill.alpha > tokens.withinFill.alpha
            )
            val cyanStop = tokens.chromaticRimColors[0]
            val highlightStop = tokens.chromaticRimColors[1]
            val violetStop = tokens.chromaticRimColors[2]
            assertTrue(cyanStop.blue > cyanStop.red)
            assertTrue(highlightStop.red > 0.95f && highlightStop.green > 0.95f && highlightStop.blue > 0.95f)
            assertTrue(highlightStop.alpha > cyanStop.alpha)
            assertTrue(violetStop.blue > violetStop.green)
        }
    }

    @Test
    fun liquidGlass_dynamicColorOverridesGlassMode() {
        val dynamicScheme = lightColorScheme()
        val semantic = resolveKairoSemanticColors(
            themeStyle = ThemeStyle.LIQUID_GLASS,
            darkTheme = false,
            oledPureBlack = false,
            dynamicBaseScheme = dynamicScheme
        )
        assertFalse(semantic.isLiquidGlass)
        assertNull(semantic.glass)

        val activeSemantic = resolveKairoSemanticColors(
            themeStyle = ThemeStyle.LIQUID_GLASS,
            darkTheme = false,
            oledPureBlack = false,
            dynamicBaseScheme = null
        )
        assertTrue(activeSemantic.isLiquidGlass)
        assertNotNull(activeSemantic.glass)
    }

    @Test
    fun liquidGlass_financialAndBodyTextMeetWcagContrastAcrossAllModes() {
        listOf(
            false to false,
            true to false,
            true to true
        ).forEach { (dark, oled) ->
            val scheme = resolveThemeColorScheme(ThemeStyle.LIQUID_GLASS, darkTheme = dark, oledPureBlack = oled)
            val semantic = resolveKairoSemanticColors(ThemeStyle.LIQUID_GLASS, darkTheme = dark, oledPureBlack = oled)
            val swappedSemantic = resolveKairoSemanticColors(
                themeStyle = ThemeStyle.LIQUID_GLASS,
                darkTheme = dark,
                oledPureBlack = oled,
                greenExpenseMode = true
            )
            val tokens = requireNotNull(semantic.glass)

            val compositedCard = tokens.cardFill.compositeOver(tokens.backdropBase)
            val compositedElevated = tokens.cardElevatedFill.compositeOver(tokens.backdropBase)
            val compositedWithOrb = tokens.cardFill.compositeOver(tokens.orbPrimary.compositeOver(tokens.backdropBase))

            listOf(compositedCard, compositedElevated, compositedWithOrb).forEach { surface ->
                assertContrastAtLeast(4.5, scheme.onSurface, surface, "onSurface ($dark,$oled)")
                assertContrastAtLeast(4.5, scheme.onSurfaceVariant, surface, "onSurfaceVariant ($dark,$oled)")
                assertContrastAtLeast(4.5, semantic.expense, surface, "expense ($dark,$oled)")
                assertContrastAtLeast(4.5, semantic.income, surface, "income ($dark,$oled)")
                assertContrastAtLeast(4.5, semantic.transfer, surface, "transfer ($dark,$oled)")
                assertContrastAtLeast(4.5, swappedSemantic.expense, surface, "swappedExpense ($dark,$oled)")
                assertContrastAtLeast(4.5, swappedSemantic.income, surface, "swappedIncome ($dark,$oled)")
            }
        }
    }

    @Test
    fun overlayThemeColors_liquidGlassMaintainsHighReadabilityOverAnyAppBackground() {
        listOf(
            false to false,
            true to false,
            true to true
        ).forEach { (dark, oled) ->
            val overlay = resolveOverlayThemeColors(
                themeStyle = ThemeStyle.LIQUID_GLASS,
                isDark = dark,
                oledPureBlack = oled
            )
            val cardBg = Color(overlay.cardBg)
            assertTrue(
                "Overlay glass alpha should be in 0.90..0.95 for ($dark,$oled), was ${cardBg.alpha}",
                cardBg.alpha in 0.90f..0.95f
            )

            // 模拟下层是极端的纯黑或纯白第三方应用界面
            listOf(Color.Black, Color.White).forEach { thirdPartyBg ->
                val effectiveBg = cardBg.compositeOver(thirdPartyBg)
                assertContrastAtLeast(4.5, Color(overlay.textPrimary), effectiveBg, "overlay textPrimary ($dark,$oled)")
                assertContrastAtLeast(4.5, Color(overlay.textSecondary), effectiveBg, "overlay textSecondary ($dark,$oled)")
                assertContrastAtLeast(4.5, Color(overlay.expenseColor), effectiveBg, "overlay expense ($dark,$oled)")
                assertContrastAtLeast(4.5, Color(overlay.incomeColor), effectiveBg, "overlay income ($dark,$oled)")
                assertContrastAtLeast(4.5, Color(overlay.transferColor), effectiveBg, "overlay transfer ($dark,$oled)")
            }
        }

        // 其余主题悬浮窗保持不透明实色卡片不变
        val yimuOverlay = resolveOverlayThemeColors(ThemeStyle.YIMU_FRESH, isDark = false)
        assertEquals(1f, Color(yimuOverlay.cardBg).alpha, 0.001f)
    }

    @Test
    fun liquidGlassTransparency_50MatchesExactV152BaselineAndClampsOutOfRange() {
        listOf(
            false to false,
            true to false,
            true to true
        ).forEach { (dark, oled) ->
            val defaultTokens = resolveLiquidGlassTokens(darkTheme = dark, oledPureBlack = oled)
            val explicit50 = resolveLiquidGlassTokens(darkTheme = dark, oledPureBlack = oled, transparencyPercent = 50)
            assertSame(defaultTokens, explicit50)
            assertEquals(defaultTokens, explicit50)

            assertEquals(
                resolveLiquidGlassTokens(darkTheme = dark, oledPureBlack = oled, transparencyPercent = 0),
                resolveLiquidGlassTokens(darkTheme = dark, oledPureBlack = oled, transparencyPercent = -40)
            )
            assertEquals(
                resolveLiquidGlassTokens(darkTheme = dark, oledPureBlack = oled, transparencyPercent = 100),
                resolveLiquidGlassTokens(darkTheme = dark, oledPureBlack = oled, transparencyPercent = 180)
            )
        }
    }

    @Test
    fun liquidGlassTransparency_monotonicFillsAndProtectedRimsAcross0And50And100() {
        listOf(
            false to false,
            true to false,
            true to true
        ).forEach { (dark, oled) ->
            val t0 = resolveLiquidGlassTokens(darkTheme = dark, oledPureBlack = oled, transparencyPercent = 0)
            val t50 = resolveLiquidGlassTokens(darkTheme = dark, oledPureBlack = oled, transparencyPercent = 50)
            val t100 = resolveLiquidGlassTokens(darkTheme = dark, oledPureBlack = oled, transparencyPercent = 100)

            assertTrue(t0.cardFill.alpha > t50.cardFill.alpha && t50.cardFill.alpha > t100.cardFill.alpha)
            assertTrue(t0.cardElevatedFill.alpha > t50.cardElevatedFill.alpha && t50.cardElevatedFill.alpha > t100.cardElevatedFill.alpha)
            assertTrue(t0.dockFill.alpha > t50.dockFill.alpha && t50.dockFill.alpha > t100.dockFill.alpha)
            assertTrue(t0.sheetFill.alpha > t50.sheetFill.alpha && t50.sheetFill.alpha > t100.sheetFill.alpha)
            assertTrue(t0.dialogFill.alpha > t50.dialogFill.alpha && t50.dialogFill.alpha > t100.dialogFill.alpha)
            assertTrue(t0.chipFill.alpha > t50.chipFill.alpha && t50.chipFill.alpha > t100.chipFill.alpha)
            assertTrue(t0.inputFill.alpha > t50.inputFill.alpha && t50.inputFill.alpha > t100.inputFill.alpha)

            // 越透亮（100%）光晕穿透增强，0% 更偏柔和磨砂
            assertTrue(t100.orbPrimary.alpha > t50.orbPrimary.alpha && t50.orbPrimary.alpha > t0.orbPrimary.alpha)

            // 弹窗与 BottomSheet 可读性安全底线
            assertTrue(t100.sheetFill.alpha >= 0.80f)
            assertTrue(t100.dialogFill.alpha >= 0.82f)
            assertTrue(t100.topBarScrolledFill.alpha >= 0.68f)

            // 100% 透亮下高光描边、微弱折射边与内嵌层阶保护
            assertTrue(t100.rimTopStart.alpha >= t50.rimTopStart.alpha)
            assertTrue(t100.cardSpecularTop.alpha >= t50.cardSpecularTop.alpha)
            assertTrue(t100.outerHairline.alpha >= t50.outerHairline.alpha)
            assertTrue(t100.chromaticRimColors[1].alpha >= 0.90f)
            assertTrue(t0.withinActiveFill.alpha > t0.withinFill.alpha)
            assertTrue(t100.withinActiveFill.alpha > t100.withinFill.alpha)
        }
    }

    @Test
    fun liquidGlassTransparency_wcagContrastHoldsAt0And50And100() {
        listOf(0, 50, 100).forEach { transparency ->
            listOf(
                false to false,
                true to false,
                true to true
            ).forEach { (dark, oled) ->
                val scheme = resolveThemeColorScheme(ThemeStyle.LIQUID_GLASS, darkTheme = dark, oledPureBlack = oled)
                val semantic = resolveKairoSemanticColors(
                    themeStyle = ThemeStyle.LIQUID_GLASS,
                    darkTheme = dark,
                    oledPureBlack = oled,
                    liquidGlassTransparency = transparency
                )
                val tokens = requireNotNull(semantic.glass)
                val compositedCard = tokens.cardFill.compositeOver(tokens.backdropBase)
                val compositedWithOrb = tokens.cardFill.compositeOver(tokens.orbPrimary.compositeOver(tokens.backdropBase))

                listOf(compositedCard, compositedWithOrb).forEach { surface ->
                    assertContrastAtLeast(4.5, scheme.onSurface, surface, "onSurface t=$transparency ($dark,$oled)")
                    assertContrastAtLeast(4.5, scheme.onSurfaceVariant, surface, "onSurfaceVariant t=$transparency ($dark,$oled)")
                    assertContrastAtLeast(4.5, semantic.expense, surface, "expense t=$transparency ($dark,$oled)")
                    assertContrastAtLeast(4.5, semantic.income, surface, "income t=$transparency ($dark,$oled)")
                    assertContrastAtLeast(4.5, semantic.transfer, surface, "transfer t=$transparency ($dark,$oled)")
                }
            }
        }
    }

    @Test
    fun liquidGlassTransparency_nonLiquidGlassThemesStayCompletelyUnaffected() {
        val nonGlassStyles = ThemeStyle.all.filterNot { it == ThemeStyle.LIQUID_GLASS }
        assertEquals(10, nonGlassStyles.size)

        nonGlassStyles.forEach { style ->
            listOf(
                false to false,
                true to false,
                true to true
            ).forEach { (dark, oled) ->
                val s0 = resolveKairoSemanticColors(style, dark, oled, liquidGlassTransparency = 0)
                val s50 = resolveKairoSemanticColors(style, dark, oled, liquidGlassTransparency = 50)
                val s100 = resolveKairoSemanticColors(style, dark, oled, liquidGlassTransparency = 100)
                assertFalse(s0.isLiquidGlass)
                assertNull(s0.glass)
                assertEquals(s50, s0)
                assertEquals(s50, s100)

                val o0 = resolveOverlayThemeColors(style, dark, oled, liquidGlassTransparency = 0)
                val o50 = resolveOverlayThemeColors(style, dark, oled, liquidGlassTransparency = 50)
                val o100 = resolveOverlayThemeColors(style, dark, oled, liquidGlassTransparency = 100)
                assertEquals(o50, o0)
                assertEquals(o50, o100)
            }
        }
    }

    @Test
    fun overlayThemeColors_liquidGlassTransparencyPreservesMonotonicityAndWcagFloor() {
        listOf(
            false to false,
            true to false,
            true to true
        ).forEach { (dark, oled) ->
            val o0 = resolveOverlayThemeColors(ThemeStyle.LIQUID_GLASS, dark, oled, liquidGlassTransparency = 0)
            val o50 = resolveOverlayThemeColors(ThemeStyle.LIQUID_GLASS, dark, oled, liquidGlassTransparency = 50)
            val o100 = resolveOverlayThemeColors(ThemeStyle.LIQUID_GLASS, dark, oled, liquidGlassTransparency = 100)
            assertEquals(resolveOverlayThemeColors(ThemeStyle.LIQUID_GLASS, dark, oled), o50)

            val alpha0 = Color(o0.cardBg).alpha
            val alpha50 = Color(o50.cardBg).alpha
            val alpha100 = Color(o100.cardBg).alpha
            assertTrue(alpha0 > alpha50 && alpha50 > alpha100)
            assertTrue("Expected overlay safety floor >= 0.82f at 100%, got $alpha100", alpha100 >= 0.82f)

            listOf(o0, o50, o100).forEach { overlay ->
                val cardBg = Color(overlay.cardBg)
                listOf(Color.Black, Color.White).forEach { thirdPartyBg ->
                    val effectiveBg = cardBg.compositeOver(thirdPartyBg)
                    assertContrastAtLeast(4.5, Color(overlay.textPrimary), effectiveBg, "overlay textPrimary ($dark,$oled)")
                    assertContrastAtLeast(4.5, Color(overlay.textSecondary), effectiveBg, "overlay textSecondary ($dark,$oled)")
                    assertContrastAtLeast(4.5, Color(overlay.expenseColor), effectiveBg, "overlay expense ($dark,$oled)")
                    assertContrastAtLeast(4.5, Color(overlay.incomeColor), effectiveBg, "overlay income ($dark,$oled)")
                    assertContrastAtLeast(4.5, Color(overlay.transferColor), effectiveBg, "overlay transfer ($dark,$oled)")
                }
            }
        }
    }

    @Test
    fun liquidGlassPillStyle_uniformVerticalRimAndHairlineAcrossAllModes() {
        val customAccent = Color(0xFFE53935)
        listOf(
            false to false,
            true to false,
            true to true
        ).forEach { (dark, oled) ->
            val tokens = resolveLiquidGlassTokens(darkTheme = dark, oledPureBlack = oled)

            val selectedStyle = resolveLiquidGlassPillStyle(
                glass = tokens,
                selected = true,
                accentTint = customAccent
            )
            assertNotNull(selectedStyle.accentWashColor)
            assertEquals(if (dark) 0.22f else 0.14f, selectedStyle.accentWashColor!!.alpha, 0.005f)
            assertNull(selectedStyle.outerHairlineColor)
            assertEquals(0.85f, selectedStyle.borderWidthDp, 0.001f)
            assertEquals(if (dark) 0.62f else 0.48f, selectedStyle.borderTopColor.alpha, 0.005f)
            assertEquals(if (dark) 0.52f else 0.42f, selectedStyle.borderBottomColor.alpha, 0.005f)
            // 确保上下描边均保留主色色度且无过曝泛白断层
            assertTrue(
                "Selected top border should preserve red accent chroma for ($dark,$oled)",
                selectedStyle.borderTopColor.red - selectedStyle.borderTopColor.green > 0.35f
            )
            assertTrue(
                "Selected bottom border should preserve red accent chroma for ($dark,$oled)",
                selectedStyle.borderBottomColor.red - selectedStyle.borderBottomColor.green > 0.50f
            )
            assertTrue(
                "Selected rim top/bottom alpha delta should stay bounded for ($dark,$oled)",
                abs(selectedStyle.borderTopColor.alpha - selectedStyle.borderBottomColor.alpha) <= 0.15f
            )
            assertTrue(
                "Selected specular sheen should be softer than card specular top for ($dark,$oled)",
                selectedStyle.specularTopColor.alpha < tokens.cardSpecularTop.alpha
            )

            // 默认 accentTint=null 时回退到主题 accentColor
            val defaultAccentSelected = resolveLiquidGlassPillStyle(
                glass = tokens,
                selected = true,
                accentTint = null
            )
            assertEquals(tokens.accentColor.red, defaultAccentSelected.accentWashColor!!.red, 0.001f)
            assertEquals(tokens.accentColor.green, defaultAccentSelected.accentWashColor!!.green, 0.001f)
            assertEquals(tokens.accentColor.blue, defaultAccentSelected.accentWashColor!!.blue, 0.001f)

            val unselectedStyle = resolveLiquidGlassPillStyle(
                glass = tokens,
                selected = false,
                accentTint = customAccent
            )
            assertNull(unselectedStyle.accentWashColor)
            assertEquals(tokens.outerHairline, unselectedStyle.outerHairlineColor)
            assertEquals(0.75f, unselectedStyle.borderWidthDp, 0.001f)
            assertEquals(
                tokens.rimTopStart.alpha * (if (dark) 0.90f else 0.85f),
                unselectedStyle.borderTopColor.alpha,
                0.005f
            )
            assertEquals(
                (tokens.rimMid.alpha * 1.15f).coerceAtMost(0.90f),
                unselectedStyle.borderBottomColor.alpha,
                0.005f
            )
            assertTrue(
                "Unselected specular sheen should be softer than card specular top for ($dark,$oled)",
                unselectedStyle.specularTopColor.alpha < tokens.cardSpecularTop.alpha
            )
        }
    }

    private fun assertContrastAtLeast(minRatio: Double, fg: Color, bg: Color, label: String) {
        val ratio = contrastRatio(fg, bg)
        assertTrue(
            "Contrast for $label expected >= $minRatio, but was ${"%.2f".format(ratio)}",
            ratio >= minRatio
        )
    }

    private fun contrastRatio(fg: Color, bg: Color): Double {
        val opaqueFg = if (fg.alpha < 1f) fg.compositeOver(bg) else fg
        val l1 = relativeLuminance(opaqueFg)
        val l2 = relativeLuminance(bg)
        val lighter = max(l1, l2)
        val darker = min(l1, l2)
        return (lighter + 0.05) / (darker + 0.05)
    }

    private fun relativeLuminance(color: Color): Double {
        fun linearize(channel: Float): Double {
            val c = channel.toDouble()
            return if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * linearize(color.red) +
            0.7152 * linearize(color.green) +
            0.0722 * linearize(color.blue)
    }
}
