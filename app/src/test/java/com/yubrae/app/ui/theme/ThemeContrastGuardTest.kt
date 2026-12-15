package com.yubrae.app.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import com.yubrae.app.data.prefs.ThemeStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

class ThemeContrastGuardTest {

    @Test
    fun all11Themes_darkAndOledCorePairsMeetWcagContrast() {
        assertEquals(11, AllThemePaletteSpecs.size)
        assertEquals(AllThemePaletteSpecs.map { it.id }.toSet(), ThemeStyle.all.toSet())

        AllThemePaletteSpecs.forEach { spec ->
            listOf(false, true).forEach { oledPureBlack ->
                val modeLabel = if (oledPureBlack) "OLED" else "Dark"
                val scheme = resolveThemeColorScheme(
                    themeStyle = spec.id,
                    darkTheme = true,
                    oledPureBlack = oledPureBlack
                )

                assertContrastAtLeast(
                    4.5,
                    scheme.onBackground,
                    scheme.background,
                    "${spec.id} $modeLabel onBackground/background"
                )
                assertContrastAtLeast(
                    4.5,
                    scheme.onSurface,
                    scheme.surface,
                    "${spec.id} $modeLabel onSurface/surface"
                )
                assertContrastAtLeast(
                    4.5,
                    scheme.onSurface,
                    scheme.surfaceContainerLowest,
                    "${spec.id} $modeLabel onSurface/surfaceContainerLowest"
                )
                assertContrastAtLeast(
                    4.5,
                    scheme.onSurface,
                    scheme.surfaceContainer,
                    "${spec.id} $modeLabel onSurface/surfaceContainer"
                )
                assertContrastAtLeast(
                    4.5,
                    scheme.onPrimary,
                    scheme.primary,
                    "${spec.id} $modeLabel onPrimary/primary"
                )
                assertContrastAtLeast(
                    4.5,
                    scheme.onPrimaryContainer,
                    scheme.primaryContainer,
                    "${spec.id} $modeLabel onPrimaryContainer/primaryContainer"
                )
                assertContrastAtLeast(
                    4.5,
                    scheme.onSurfaceVariant,
                    scheme.surface,
                    "${spec.id} $modeLabel onSurfaceVariant/surface"
                )
            }
        }
    }

    @Test
    fun liquidGlass_darkAndOledFillsAndFabGradientMeetContrastRequirements() {
        listOf(false, true).forEach { oledPureBlack ->
            val modeLabel = if (oledPureBlack) "OLED" else "Dark"
            val scheme = resolveThemeColorScheme(
                themeStyle = ThemeStyle.LIQUID_GLASS,
                darkTheme = true,
                oledPureBlack = oledPureBlack
            )

            listOf(0, 50, 100).forEach { transparency ->
                val tokens = resolveLiquidGlassTokens(
                    darkTheme = true,
                    oledPureBlack = oledPureBlack,
                    transparencyPercent = transparency
                )
                val backdropWithOrb = tokens.orbPrimary.compositeOver(tokens.backdropBase)
                val fills = linkedMapOf(
                    "sheetFill" to tokens.sheetFill,
                    "dialogFill" to tokens.dialogFill,
                    "cardFill" to tokens.cardFill,
                    "chipFill" to tokens.chipFill,
                    "inputFill" to tokens.inputFill
                )

                fills.forEach { (fillName, fillColor) ->
                    val overBase = fillColor.compositeOver(tokens.backdropBase)
                    val overOrb = fillColor.compositeOver(backdropWithOrb)
                    assertContrastAtLeast(
                        4.5,
                        scheme.onSurface,
                        overBase,
                        "LiquidGlass $modeLabel t=$transparency onSurface/$fillName(base)"
                    )
                    assertContrastAtLeast(
                        4.5,
                        scheme.onSurface,
                        overOrb,
                        "LiquidGlass $modeLabel t=$transparency onSurface/$fillName(orb)"
                    )
                }
            }

            val tokens = resolveLiquidGlassTokens(darkTheme = true, oledPureBlack = oledPureBlack)
            assertTrue("Expected at least 3 stops in fabGradient", tokens.fabGradient.size >= 3)

            val midStop = tokens.fabGradient[tokens.fabGradient.size / 2]
            val endStop = tokens.fabGradient.last()
            val meanColor = Color(
                red = tokens.fabGradient.map { it.red }.average().toFloat(),
                green = tokens.fabGradient.map { it.green }.average().toFloat(),
                blue = tokens.fabGradient.map { it.blue }.average().toFloat(),
                alpha = 1f
            )

            assertContrastAtLeast(
                3.0,
                Color.White,
                midStop,
                "LiquidGlass $modeLabel Color.White vs fabGradient mid"
            )
            assertContrastAtLeast(
                3.0,
                Color.White,
                endStop,
                "LiquidGlass $modeLabel Color.White vs fabGradient end"
            )
            assertContrastAtLeast(
                3.0,
                Color.White,
                meanColor,
                "LiquidGlass $modeLabel Color.White vs fabGradient mean"
            )

            val whiteOnEnd = contrastRatio(Color.White, endStop)
            val onPrimaryOnEnd = contrastRatio(scheme.onPrimary, endStop)
            assertTrue(
                "LiquidGlass $modeLabel expected Color.White (${"%.2f".format(whiteOnEnd)}) > onPrimary (${"%.2f".format(onPrimaryOnEnd)}) on fabGradient end",
                whiteOnEnd > onPrimaryOnEnd + 1.5
            )
            assertTrue(
                "Expected dark liquid glass onPrimary (#002B52) to fall below 3.0 on fabGradient end, was ${"%.2f".format(onPrimaryOnEnd)}",
                onPrimaryOnEnd < 3.0
            )
        }
    }

    @Test
    fun sourceContract_yubraeThemeProvidesLocalContentColor() {
        val themeFile = locateMainSourceFile("com/yubrae/app/ui/theme/Theme.kt")
        val content = themeFile.readText()
        assertTrue(
            "Theme.kt must import LocalContentColor",
            content.contains("import androidx.compose.material3.LocalContentColor")
        )
        val yubraeThemeStart = content.indexOf("fun YubraeTheme(")
        assertTrue("Cannot find fun YubraeTheme in Theme.kt", yubraeThemeStart >= 0)
        val yubraeThemeSection = content.substring(yubraeThemeStart)
        assertTrue(
            "YubraeTheme must provide LocalContentColor provides colorScheme.onBackground",
            Regex("""LocalContentColor\s+provides\s+colorScheme\.onBackground""").containsMatchIn(yubraeThemeSection)
        )
    }

    @Test
    fun sourceContract_allModalBottomSheetsSpecifyContentColor() {
        val ktFiles = collectMainKotlinFiles()
        val callSites = ktFiles.flatMap { file ->
            findCallSites(file, "ModalBottomSheet")
        }
        assertTrue("Expected at least 5 ModalBottomSheet call sites, found ${callSites.size}", callSites.size >= 5)

        val missing = callSites.filterNot { site ->
            hasNamedArg(site.args, "contentColor")
        }
        assertTrue(
            "ModalBottomSheet missing contentColor=: ${missing.joinToString { "${it.file.name}:${it.line}" }}",
            missing.isEmpty()
        )
    }

    @Test
    fun sourceContract_allScreenContainerScaffoldsSpecifyContentColor() {
        val ktFiles = collectMainKotlinFiles()
        val screenScaffolds = ktFiles.flatMap { file ->
            findCallSites(file, "Scaffold")
        }.filter { site ->
            site.args.contains("KairoTheme.screenContainerColor")
        }
        assertTrue(
            "Expected at least 15 Scaffold calls using KairoTheme.screenContainerColor, found ${screenScaffolds.size}",
            screenScaffolds.size >= 15
        )

        val missing = screenScaffolds.filterNot { site ->
            hasNamedArg(site.args, "contentColor")
        }
        assertTrue(
            "Scaffold with screenContainerColor missing contentColor=: ${missing.joinToString { "${it.file.name}:${it.line}" }}",
            missing.isEmpty()
        )
    }

    @Test
    fun sourceContract_allTranslucentFabsSpecifyContentColor() {
        val ktFiles = collectMainKotlinFiles()
        val fabCalls = ktFiles.flatMap { file ->
            findCallSites(file, "FloatingActionButton")
        }
        val translucentFabs = fabCalls.filter { site ->
            val containerExpr = extractNamedArgValue(site.args, "containerColor") ?: ""
            val directAlpha = containerExpr.contains("copy(alpha") ||
                Regex("""copy\s*\(\s*alpha""").containsMatchIn(containerExpr)
            val varName = Regex("""^\s*([A-Za-z_][A-Za-z0-9_]*)\s*$""").find(containerExpr)?.groupValues?.get(1)
            val viaVarAlpha = varName != null &&
                Regex("""val\s+$varName\b[\s\S]{0,240}?copy\s*\(\s*alpha""").containsMatchIn(site.enclosingContext)
            directAlpha || viaVarAlpha
        }
        assertTrue(
            "Expected at least 3 translucent FloatingActionButton call sites, found ${translucentFabs.size}",
            translucentFabs.size >= 3
        )

        val missing = translucentFabs.filterNot { site ->
            hasNamedArg(site.args, "contentColor")
        }
        assertTrue(
            "Translucent FloatingActionButton missing contentColor=: ${missing.joinToString { "${it.file.name}:${it.line}" }}",
            missing.isEmpty()
        )
    }

    @Test
    fun sourceContract_reimburseCenterUsesWhiteOnActiveGlassBrush() {
        val file = locateMainSourceFile("com/yubrae/app/ui/screens/finance/ReimburseCenterScreen.kt")
        val content = file.readText()
        val blockStart = content.indexOf("val activeGlassBrush")
        assertTrue("Cannot find activeGlassBrush in ReimburseCenterScreen.kt", blockStart >= 0)
        val block = content.substring(blockStart, min(content.length, blockStart + 3500))

        assertTrue(
            "ReimburseCenterScreen must map activeGlassBrush != null to Color.White",
            Regex("""activeGlassBrush\s*!=\s*null\s*->\s*Color\.White""").containsMatchIn(block)
        )
        assertTrue(
            "ReimburseCenterScreen activeGlassBrush Surface must set contentColor = tabContentColor",
            Regex("""contentColor\s*=\s*tabContentColor""").containsMatchIn(block)
        )
        assertTrue(
            "ReimburseCenterScreen activeGlassBrush Text must set color = tabContentColor",
            Regex("""color\s*=\s*tabContentColor""").containsMatchIn(block)
        )
        assertFalse(
            "ReimburseCenterScreen must not unconditionally use onPrimary for active tab Text",
            Regex("""color\s*=\s*if\s*\(\s*active\s*\)\s*MaterialTheme\.colorScheme\.onPrimary""").containsMatchIn(block)
        )
    }

    private data class CallSite(
        val file: File,
        val line: Int,
        val args: String,
        val enclosingContext: String
    )

    private fun collectMainKotlinFiles(): List<File> {
        val mainJavaRoot = locateMainJavaRoot()
        return mainJavaRoot.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .sortedBy { it.path }
            .toList()
    }

    private fun locateMainSourceFile(relativeFromJava: String): File {
        val file = File(locateMainJavaRoot(), relativeFromJava)
        require(file.exists() && file.isFile) { "Cannot locate main source file: ${file.path}" }
        return file
    }

    private fun locateMainJavaRoot(): File {
        val relative = "app/src/main/java"
        val candidates = listOf(
            File(relative),
            File("..", relative),
            File("../..", relative)
        )
        return candidates.firstOrNull { it.exists() && it.isDirectory }
            ?: error("Cannot locate app/src/main/java (user.dir=${System.getProperty("user.dir")})")
    }

    private fun findCallSites(file: File, functionName: String): List<CallSite> {
        val raw = file.readText()
        val masked = maskCommentsAndStrings(raw)
        val regex = Regex("""(?<![A-Za-z0-9_])$functionName\s*\(""")
        val results = mutableListOf<CallSite>()

        for (match in regex.findAll(masked)) {
            val openParenIdx = masked.indexOf('(', match.range.first)
            if (openParenIdx < 0) continue
            val closeParenIdx = findMatchingParen(masked, openParenIdx)
            if (closeParenIdx < 0) continue

            val args = raw.substring(openParenIdx + 1, closeParenIdx)
            val line = raw.substring(0, match.range.first).count { it == '\n' } + 1
            val ctxStart = max(0, match.range.first - 1500)
            val enclosingContext = raw.substring(ctxStart, match.range.first)
            results += CallSite(
                file = file,
                line = line,
                args = args,
                enclosingContext = enclosingContext
            )
        }
        return results
    }

    private fun hasNamedArg(args: String, name: String): Boolean {
        val masked = maskCommentsAndStrings(args)
        var depth = 0
        var i = 0
        while (i < masked.length) {
            when (masked[i]) {
                '(', '{', '[' -> depth++
                ')', '}', ']' -> depth--
                else -> if (depth == 0) {
                    val atBoundary = i == 0 || !masked[i - 1].isLetterOrDigit() && masked[i - 1] != '_'
                    if (atBoundary && masked.startsWith(name, i)) {
                        val afterName = i + name.length
                        var j = afterName
                        while (j < masked.length && masked[j].isWhitespace()) j++
                        if (j < masked.length && masked[j] == '=' && (j + 1 >= masked.length || masked[j + 1] != '=')) {
                            return true
                        }
                    }
                }
            }
            i++
        }
        return false
    }

    private fun extractNamedArgValue(args: String, name: String): String? {
        val masked = maskCommentsAndStrings(args)
        var depth = 0
        var i = 0
        while (i < masked.length) {
            when (masked[i]) {
                '(', '{', '[' -> depth++
                ')', '}', ']' -> depth--
                else -> if (depth == 0) {
                    val atBoundary = i == 0 || !masked[i - 1].isLetterOrDigit() && masked[i - 1] != '_'
                    if (atBoundary && masked.startsWith(name, i)) {
                        var j = i + name.length
                        while (j < masked.length && masked[j].isWhitespace()) j++
                        if (j < masked.length && masked[j] == '=' && (j + 1 >= masked.length || masked[j + 1] != '=')) {
                            val valueStart = j + 1
                            var k = valueStart
                            var innerDepth = 0
                            while (k < masked.length) {
                                when (masked[k]) {
                                    '(', '{', '[' -> innerDepth++
                                    ')', '}', ']' -> innerDepth--
                                    ',' -> if (innerDepth == 0) {
                                        return args.substring(valueStart, k).trim()
                                    }
                                }
                                k++
                            }
                            return args.substring(valueStart).trim()
                        }
                    }
                }
            }
            i++
        }
        return null
    }

    private fun findMatchingParen(masked: String, openParenIdx: Int): Int {
        var depth = 0
        for (i in openParenIdx until masked.length) {
            when (masked[i]) {
                '(' -> depth++
                ')' -> {
                    depth--
                    if (depth == 0) return i
                }
            }
        }
        return -1
    }

    private fun maskCommentsAndStrings(source: String): String {
        val out = StringBuilder(source.length)
        var i = 0
        var inLineComment = false
        var blockCommentDepth = 0
        var inString = false
        var inTripleString = false
        var escaped = false

        while (i < source.length) {
            val ch = source[i]
            val next = if (i + 1 < source.length) source[i + 1] else '\u0000'
            when {
                inLineComment -> {
                    if (ch == '\n') {
                        inLineComment = false
                        out.append('\n')
                    } else {
                        out.append(' ')
                    }
                    i++
                }
                blockCommentDepth > 0 -> {
                    if (ch == '/' && next == '*') {
                        blockCommentDepth++
                        out.append("  ")
                        i += 2
                    } else if (ch == '*' && next == '/') {
                        blockCommentDepth--
                        out.append("  ")
                        i += 2
                    } else {
                        out.append(if (ch == '\n') '\n' else ' ')
                        i++
                    }
                }
                inTripleString -> {
                    if (source.startsWith("\"\"\"", i)) {
                        inTripleString = false
                        out.append("   ")
                        i += 3
                    } else {
                        out.append(if (ch == '\n') '\n' else ' ')
                        i++
                    }
                }
                inString -> {
                    if (escaped) {
                        escaped = false
                        out.append(' ')
                    } else if (ch == '\\') {
                        escaped = true
                        out.append(' ')
                    } else if (ch == '"') {
                        inString = false
                        out.append(' ')
                    } else {
                        out.append(' ')
                    }
                    i++
                }
                else -> {
                    if (ch == '/' && next == '/') {
                        inLineComment = true
                        out.append("  ")
                        i += 2
                    } else if (ch == '/' && next == '*') {
                        blockCommentDepth = 1
                        out.append("  ")
                        i += 2
                    } else if (source.startsWith("\"\"\"", i)) {
                        inTripleString = true
                        out.append("   ")
                        i += 3
                    } else if (ch == '"') {
                        inString = true
                        out.append(' ')
                        i++
                    } else {
                        out.append(ch)
                        i++
                    }
                }
            }
        }
        return out.toString()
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
