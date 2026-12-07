package com.yubrae.app.ui.theme

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TopAppBarColors
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

/**
 * 液态玻璃主题光学 Token，统一覆盖浅色、深色与 OLED 纯黑三种视觉状态。
 */
@Immutable
data class LiquidGlassTokens(
    val backdropBase: Color,
    val orbPrimary: Color,
    val orbSecondary: Color,
    val orbTertiary: Color,
    val cardFill: Color,
    val cardElevatedFill: Color,
    val cardSpecularTop: Color,
    val cardSpecularBottom: Color,
    val rimTopStart: Color,
    val rimMid: Color,
    val rimBottomEnd: Color,
    val dockFill: Color,
    val dockRim: Color,
    val dockPillActiveFill: Color,
    val fabGradient: List<Color>,
    val sheetFill: Color,
    val dialogFill: Color,
    val chipFill: Color,
    val inputFill: Color,
    val hairline: Color,
    val topBarScrolledFill: Color,
    val accentColor: Color,
    val isDark: Boolean,
    val isOledPureBlack: Boolean
)

private val LightLiquidGlassTokens = LiquidGlassTokens(
    backdropBase = Color(0xFFE4EFFB),
    orbPrimary = Color(0xFF5FB0FF).copy(alpha = 0.24f),
    orbSecondary = Color(0xFF7AE1EC).copy(alpha = 0.20f),
    orbTertiary = Color(0xFFA7B8FF).copy(alpha = 0.17f),
    cardFill = Color(0xFFFFFFFF).copy(alpha = 0.68f),
    cardElevatedFill = Color(0xFFFFFFFF).copy(alpha = 0.82f),
    cardSpecularTop = Color(0xFFFFFFFF).copy(alpha = 0.64f),
    cardSpecularBottom = Color(0xFFFFFFFF).copy(alpha = 0.04f),
    rimTopStart = Color(0xFFFFFFFF).copy(alpha = 0.96f),
    rimMid = Color(0xFFB8D6F7).copy(alpha = 0.48f),
    rimBottomEnd = Color(0xFFFFFFFF).copy(alpha = 0.72f),
    dockFill = Color(0xFFF7FBFF).copy(alpha = 0.86f),
    dockRim = Color(0xFFFFFFFF).copy(alpha = 0.94f),
    dockPillActiveFill = Color(0xFF0A7AFF).copy(alpha = 0.15f),
    fabGradient = listOf(Color(0xFF42A2FF), Color(0xFF0A7AFF), Color(0xFF0062D6)),
    sheetFill = Color(0xFFF4F9FF).copy(alpha = 0.94f),
    dialogFill = Color(0xFFF7FBFF).copy(alpha = 0.96f),
    chipFill = Color(0xFFFFFFFF).copy(alpha = 0.62f),
    inputFill = Color(0xFFFFFFFF).copy(alpha = 0.74f),
    hairline = Color(0xFF7CA4CF).copy(alpha = 0.24f),
    topBarScrolledFill = Color(0xFFEDF5FD).copy(alpha = 0.88f),
    accentColor = Color(0xFF0A7AFF),
    isDark = false,
    isOledPureBlack = false
)

private val DarkLiquidGlassTokens = LiquidGlassTokens(
    backdropBase = Color(0xFF07111F),
    orbPrimary = Color(0xFF2889E8).copy(alpha = 0.22f),
    orbSecondary = Color(0xFF1BB2C8).copy(alpha = 0.16f),
    orbTertiary = Color(0xFF4B6ED6).copy(alpha = 0.15f),
    cardFill = Color(0xFF13243B).copy(alpha = 0.64f),
    cardElevatedFill = Color(0xFF182E4B).copy(alpha = 0.78f),
    cardSpecularTop = Color(0xFFD6EAFF).copy(alpha = 0.16f),
    cardSpecularBottom = Color(0xFF66B8FF).copy(alpha = 0.02f),
    rimTopStart = Color(0xFFDCEEFF).copy(alpha = 0.36f),
    rimMid = Color(0xFF66B8FF).copy(alpha = 0.14f),
    rimBottomEnd = Color(0xFFB5DAFF).copy(alpha = 0.22f),
    dockFill = Color(0xFF0F2138).copy(alpha = 0.86f),
    dockRim = Color(0xFFCDE6FF).copy(alpha = 0.30f),
    dockPillActiveFill = Color(0xFF66B8FF).copy(alpha = 0.20f),
    fabGradient = listOf(Color(0xFF6BC0FF), Color(0xFF2891F5), Color(0xFF0D6FE0)),
    sheetFill = Color(0xFF0E1D31).copy(alpha = 0.93f),
    dialogFill = Color(0xFF102238).copy(alpha = 0.95f),
    chipFill = Color(0xFF1A314F).copy(alpha = 0.68f),
    inputFill = Color(0xFF13263E).copy(alpha = 0.76f),
    hairline = Color(0xFF8CC4FF).copy(alpha = 0.16f),
    topBarScrolledFill = Color(0xFF0B192C).copy(alpha = 0.88f),
    accentColor = Color(0xFF66B8FF),
    isDark = true,
    isOledPureBlack = false
)

private val OledLiquidGlassTokens = LiquidGlassTokens(
    backdropBase = Color.Black,
    orbPrimary = Color(0xFF1F6EC2).copy(alpha = 0.09f),
    orbSecondary = Color(0xFF168A9E).copy(alpha = 0.07f),
    orbTertiary = Color(0xFF2F53B0).copy(alpha = 0.06f),
    cardFill = Color(0xFF0B111A).copy(alpha = 0.80f),
    cardElevatedFill = Color(0xFF101926).copy(alpha = 0.88f),
    cardSpecularTop = Color(0xFFD6E9FF).copy(alpha = 0.09f),
    cardSpecularBottom = Color(0xFF66B8FF).copy(alpha = 0.01f),
    rimTopStart = Color(0xFFD6E9FF).copy(alpha = 0.28f),
    rimMid = Color(0xFF66B8FF).copy(alpha = 0.10f),
    rimBottomEnd = Color(0xFFA8D2FF).copy(alpha = 0.18f),
    dockFill = Color(0xFF0A1019).copy(alpha = 0.90f),
    dockRim = Color(0xFFD2E7FF).copy(alpha = 0.24f),
    dockPillActiveFill = Color(0xFF66B8FF).copy(alpha = 0.18f),
    fabGradient = listOf(Color(0xFF5DB6FF), Color(0xFF1D80E8), Color(0xFF0B5EC2)),
    sheetFill = Color(0xFF090F17).copy(alpha = 0.94f),
    dialogFill = Color(0xFF0C131E).copy(alpha = 0.96f),
    chipFill = Color(0xFF121C2A).copy(alpha = 0.78f),
    inputFill = Color(0xFF0E1622).copy(alpha = 0.86f),
    hairline = Color(0xFF9AC5F5).copy(alpha = 0.15f),
    topBarScrolledFill = Color(0xFF05080D).copy(alpha = 0.90f),
    accentColor = Color(0xFF66B8FF),
    isDark = true,
    isOledPureBlack = true
)

internal fun resolveLiquidGlassTokens(
    darkTheme: Boolean,
    oledPureBlack: Boolean
): LiquidGlassTokens = when {
    darkTheme && oledPureBlack -> OledLiquidGlassTokens
    darkTheme -> DarkLiquidGlassTokens
    else -> LightLiquidGlassTokens
}

/**
 * 全局环境光晕背景：仅在 LIQUID_GLASS 主题下绘制静态低耗电径向光球，其余主题零绘制开销。
 * 通过 graphicsLayer 固化为单层硬件 RenderNode，并配合 drawWithCache 缓存画笔，避免滚动重绘。
 */
@Composable
fun LiquidGlassAmbientBackground(modifier: Modifier = Modifier) {
    val semantic = KairoTheme.semantic
    val glass = semantic.glass
    if (!semantic.isLiquidGlass || glass == null) return

    Box(
        modifier = Modifier
            .fillMaxSize()
            .then(modifier)
            .graphicsLayer()
            .drawWithCache {
                val maxDim = size.maxDimension
                val topSheenBrush = if (!glass.isOledPureBlack) {
                    Brush.verticalGradient(
                        0.0f to glass.cardSpecularTop.copy(alpha = if (glass.isDark) 0.05f else 0.34f),
                        0.5f to Color.Transparent,
                        1.0f to glass.orbSecondary.copy(alpha = if (glass.isDark) 0.04f else 0.08f)
                    )
                } else {
                    null
                }
                val orb1Center = Offset(size.width * 0.16f, size.height * 0.14f)
                val orb1Radius = (maxDim * 0.62f).coerceAtLeast(1f)
                val orb1Brush = Brush.radialGradient(
                    colors = listOf(glass.orbPrimary, Color.Transparent),
                    center = orb1Center,
                    radius = orb1Radius
                )
                val orb2Center = Offset(size.width * 0.88f, size.height * 0.36f)
                val orb2Radius = (maxDim * 0.54f).coerceAtLeast(1f)
                val orb2Brush = Brush.radialGradient(
                    colors = listOf(glass.orbSecondary, Color.Transparent),
                    center = orb2Center,
                    radius = orb2Radius
                )
                val orb3Center = Offset(size.width * 0.32f, size.height * 0.82f)
                val orb3Radius = (maxDim * 0.58f).coerceAtLeast(1f)
                val orb3Brush = Brush.radialGradient(
                    colors = listOf(glass.orbTertiary, Color.Transparent),
                    center = orb3Center,
                    radius = orb3Radius
                )
                onDrawBehind {
                    drawRect(color = glass.backdropBase)
                    if (maxDim <= 1f) return@onDrawBehind
                    if (topSheenBrush != null) {
                        drawRect(brush = topSheenBrush)
                    }
                    drawCircle(brush = orb1Brush, radius = orb1Radius, center = orb1Center)
                    drawCircle(brush = orb2Brush, radius = orb2Radius, center = orb2Center)
                    drawCircle(brush = orb3Brush, radius = orb3Radius, center = orb3Center)
                }
            }
    )
}

/**
 * 统一玻璃容器表面修饰器：半透明填充 + 对角镜面光泽 + 3 段折光描边。
 * 非 LIQUID_GLASS 主题下不做任何绘制。
 */
fun Modifier.liquidGlassSurface(
    shape: Shape,
    elevated: Boolean = false,
    tintColor: Color? = null,
    borderWidth: Dp = 0.85.dp
): Modifier = this.then(
    LiquidGlassSurfaceElement(
        shape = shape,
        elevated = elevated,
        tintColor = tintColor,
        borderWidth = borderWidth
    )
)

/**
 * 统一胶囊筛选标签与按钮玻璃修饰器。
 * 非 LIQUID_GLASS 主题下不做任何绘制。
 */
fun Modifier.liquidGlassPill(
    selected: Boolean = false,
    accentTint: Color? = null
): Modifier = this.then(
    LiquidGlassPillElement(
        selected = selected,
        accentTint = accentTint
    )
)

/**
 * 液态玻璃自适应顶栏色：未滚动全透明融入环境光晕，滚动吸顶后呈现轻雾玻璃态。
 */
@ExperimentalMaterial3Api
@Composable
fun liquidGlassTopAppBarColors(): TopAppBarColors {
    val semantic = KairoTheme.semantic
    val glass = semantic.glass
    if (!semantic.isLiquidGlass || glass == null) {
        return TopAppBarDefaults.topAppBarColors()
    }
    return TopAppBarDefaults.topAppBarColors(
        containerColor = Color.Transparent,
        scrolledContainerColor = glass.topBarScrolledFill,
        navigationIconContentColor = MaterialTheme.colorScheme.onSurface,
        titleContentColor = MaterialTheme.colorScheme.onSurface,
        actionIconContentColor = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

private data class LiquidGlassSurfaceElement(
    val shape: Shape,
    val elevated: Boolean,
    val tintColor: Color?,
    val borderWidth: Dp
) : ModifierNodeElement<LiquidGlassSurfaceNode>() {
    override fun create(): LiquidGlassSurfaceNode = LiquidGlassSurfaceNode(
        shape = shape,
        elevated = elevated,
        tintColor = tintColor,
        borderWidth = borderWidth
    )

    override fun update(node: LiquidGlassSurfaceNode) {
        node.shape = shape
        node.elevated = elevated
        node.tintColor = tintColor
        node.borderWidth = borderWidth
        node.invalidateDraw()
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "liquidGlassSurface"
        properties["shape"] = shape
        properties["elevated"] = elevated
        properties["tintColor"] = tintColor
        properties["borderWidth"] = borderWidth
    }
}

private class LiquidGlassSurfaceNode(
    var shape: Shape,
    var elevated: Boolean,
    var tintColor: Color?,
    var borderWidth: Dp
) : Modifier.Node(), DrawModifierNode, CompositionLocalConsumerModifierNode {

    private var lastSize: Size = Size.Unspecified
    private var lastDirection: LayoutDirection? = null
    private var lastShape: Shape? = null
    private var cachedOutline: Outline? = null
    private val cachedClipPath = Path()

    private var lastBrushSize: Size = Size.Unspecified
    private var lastBrushGlass: LiquidGlassTokens? = null
    private var cachedSpecularBrush: Brush? = null
    private var cachedRimBrush: Brush? = null

    override fun ContentDrawScope.draw() {
        val semantic = currentValueOf(LocalKairoSemanticColors)
        val glass = semantic.glass
        if (!semantic.isLiquidGlass || glass == null || size.width <= 0f || size.height <= 0f) {
            drawContent()
            return
        }

        val outline = resolveOutline(shape)
        val baseFill = if (elevated) glass.cardElevatedFill else glass.cardFill
        val resolvedFill: Color
        val extraTint: Color?
        if (tintColor == null || tintColor == Color.Transparent) {
            resolvedFill = baseFill
            extraTint = null
        } else if (tintColor!!.alpha >= 0.98f) {
            val blendWeight = if (glass.isDark) 0.38f else 0.44f
            val targetAlpha = if (elevated) {
                (baseFill.alpha + 0.06f).coerceAtMost(0.95f)
            } else {
                (baseFill.alpha + 0.04f).coerceAtMost(0.92f)
            }
            resolvedFill = lerp(baseFill.copy(alpha = 1f), tintColor!!, blendWeight).copy(alpha = targetAlpha)
            extraTint = null
        } else {
            resolvedFill = baseFill
            extraTint = tintColor
        }

        val (specularBrush, rimBrush) = resolveBrushes(glass)

        // 标准等圆角矩形跳过 clipPath 模板裁剪，使用硬件 drawRoundRect + 内缩描边快速路径
        if (outline is Outline.Rounded && isUniformRoundedRect(outline)) {
            val cornerRadius = outline.roundRect.topLeftCornerRadius
            drawRoundRect(color = resolvedFill, cornerRadius = cornerRadius)
            if (extraTint != null) {
                drawRoundRect(color = extraTint, cornerRadius = cornerRadius)
            }
            drawRoundRect(brush = specularBrush, cornerRadius = cornerRadius)
            drawContent()
            if (borderWidth > 0.dp) {
                val strokePx = borderWidth.toPx()
                val halfStroke = strokePx * 0.5f
                if (size.width > strokePx && size.height > strokePx) {
                    val innerRadius = CornerRadius(
                        x = (cornerRadius.x - halfStroke).coerceAtLeast(0f),
                        y = (cornerRadius.y - halfStroke).coerceAtLeast(0f)
                    )
                    drawRoundRect(
                        brush = rimBrush,
                        topLeft = Offset(halfStroke, halfStroke),
                        size = Size(size.width - strokePx, size.height - strokePx),
                        cornerRadius = innerRadius,
                        style = Stroke(width = strokePx)
                    )
                }
            }
            return
        }

        drawClippedToOutline(outline, cachedClipPath) {
            drawOutline(outline = outline, color = resolvedFill)
            if (extraTint != null) {
                drawOutline(outline = outline, color = extraTint)
            }
            drawOutline(outline = outline, brush = specularBrush)
            drawContent()
            if (borderWidth > 0.dp) {
                drawOutline(
                    outline = outline,
                    brush = rimBrush,
                    style = Stroke(width = borderWidth.toPx() * 2f)
                )
            }
        }
    }

    private fun ContentDrawScope.isUniformRoundedRect(outline: Outline.Rounded): Boolean {
        val rr = outline.roundRect
        if (rr.left != 0f || rr.top != 0f || rr.right != size.width || rr.bottom != size.height) {
            return false
        }
        val cr = rr.topLeftCornerRadius
        return rr.topRightCornerRadius == cr &&
            rr.bottomLeftCornerRadius == cr &&
            rr.bottomRightCornerRadius == cr
    }

    private fun ContentDrawScope.resolveBrushes(glass: LiquidGlassTokens): Pair<Brush, Brush> {
        val prevSpec = cachedSpecularBrush
        val prevRim = cachedRimBrush
        if (prevSpec != null && prevRim != null && lastBrushSize == size && lastBrushGlass === glass) {
            return prevSpec to prevRim
        }
        val spec = Brush.linearGradient(
            0.0f to glass.cardSpecularTop,
            0.46f to glass.cardSpecularBottom,
            1.0f to Color.Transparent,
            start = Offset.Zero,
            end = Offset(size.width * 0.90f, size.height * 0.80f)
        )
        val rim = Brush.linearGradient(
            0.0f to glass.rimTopStart,
            0.48f to glass.rimMid,
            1.0f to glass.rimBottomEnd,
            start = Offset.Zero,
            end = Offset(size.width, size.height)
        )
        cachedSpecularBrush = spec
        cachedRimBrush = rim
        lastBrushSize = size
        lastBrushGlass = glass
        return spec to rim
    }

    private fun ContentDrawScope.resolveOutline(targetShape: Shape): Outline {
        val currentOutline = cachedOutline
        if (currentOutline != null &&
            lastSize == size &&
            lastDirection == layoutDirection &&
            lastShape == targetShape
        ) {
            return currentOutline
        }
        val outline = targetShape.createOutline(size, layoutDirection, this)
        cachedOutline = outline
        lastSize = size
        lastDirection = layoutDirection
        lastShape = targetShape
        cachedClipPath.reset()
        when (outline) {
            is Outline.Rounded -> if (!isUniformRoundedRect(outline)) {
                cachedClipPath.addRoundRect(outline.roundRect)
            }
            is Outline.Generic -> cachedClipPath.addPath(outline.path)
            is Outline.Rectangle -> Unit
        }
        return outline
    }
}

private data class LiquidGlassPillElement(
    val selected: Boolean,
    val accentTint: Color?
) : ModifierNodeElement<LiquidGlassPillNode>() {
    override fun create(): LiquidGlassPillNode = LiquidGlassPillNode(
        selected = selected,
        accentTint = accentTint
    )

    override fun update(node: LiquidGlassPillNode) {
        node.selected = selected
        node.accentTint = accentTint
        node.invalidateDraw()
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "liquidGlassPill"
        properties["selected"] = selected
        properties["accentTint"] = accentTint
    }
}

private class LiquidGlassPillNode(
    var selected: Boolean,
    var accentTint: Color?
) : Modifier.Node(), DrawModifierNode, CompositionLocalConsumerModifierNode {

    private var lastBrushSize: Size = Size.Unspecified
    private var lastBrushGlass: LiquidGlassTokens? = null
    private var lastBrushSelected: Boolean = false
    private var lastBrushAccentTint: Color? = null
    private var cachedSpecularBrush: Brush? = null
    private var cachedRimBrush: Brush? = null

    override fun ContentDrawScope.draw() {
        val semantic = currentValueOf(LocalKairoSemanticColors)
        val glass = semantic.glass
        if (!semantic.isLiquidGlass || glass == null || size.width <= 0f || size.height <= 0f) {
            drawContent()
            return
        }

        val radiusPx = size.minDimension * 0.5f
        val pillCornerRadius = CornerRadius(radiusPx, radiusPx)
        val accent = accentTint ?: glass.accentColor
        val (specularBrush, rimBrush) = resolveBrushes(glass, accent)
        val strokePx = (if (selected) 0.95.dp else 0.75.dp).toPx()
        val halfStroke = strokePx * 0.5f

        drawRoundRect(color = glass.chipFill, cornerRadius = pillCornerRadius)
        if (selected) {
            drawRoundRect(
                color = accent.copy(alpha = if (glass.isDark) 0.24f else 0.16f),
                cornerRadius = pillCornerRadius
            )
        }
        drawRoundRect(brush = specularBrush, cornerRadius = pillCornerRadius)
        drawContent()
        if (size.width > strokePx && size.height > strokePx) {
            val innerRadius = CornerRadius((radiusPx - halfStroke).coerceAtLeast(0f))
            drawRoundRect(
                brush = rimBrush,
                topLeft = Offset(halfStroke, halfStroke),
                size = Size(size.width - strokePx, size.height - strokePx),
                cornerRadius = innerRadius,
                style = Stroke(width = strokePx)
            )
        }
    }

    private fun ContentDrawScope.resolveBrushes(glass: LiquidGlassTokens, accent: Color): Pair<Brush, Brush> {
        val prevSpec = cachedSpecularBrush
        val prevRim = cachedRimBrush
        if (prevSpec != null &&
            prevRim != null &&
            lastBrushSize == size &&
            lastBrushGlass === glass &&
            lastBrushSelected == selected &&
            lastBrushAccentTint == accentTint
        ) {
            return prevSpec to prevRim
        }
        val spec = Brush.linearGradient(
            0.0f to glass.cardSpecularTop.copy(alpha = glass.cardSpecularTop.alpha * 0.72f),
            0.55f to Color.Transparent,
            start = Offset.Zero,
            end = Offset(size.width * 0.85f, size.height)
        )
        val rim = if (selected) {
            Brush.linearGradient(
                0.0f to accent.copy(alpha = if (glass.isDark) 0.72f else 0.58f),
                0.5f to glass.rimTopStart.copy(alpha = 0.68f),
                1.0f to accent.copy(alpha = if (glass.isDark) 0.42f else 0.34f),
                start = Offset.Zero,
                end = Offset(size.width, size.height)
            )
        } else {
            Brush.linearGradient(
                0.0f to glass.rimTopStart,
                0.5f to glass.rimMid,
                1.0f to glass.rimBottomEnd,
                start = Offset.Zero,
                end = Offset(size.width, size.height)
            )
        }
        cachedSpecularBrush = spec
        cachedRimBrush = rim
        lastBrushSize = size
        lastBrushGlass = glass
        lastBrushSelected = selected
        lastBrushAccentTint = accentTint
        return spec to rim
    }
}

private inline fun ContentDrawScope.drawClippedToOutline(
    outline: Outline,
    clipPath: Path,
    crossinline block: () -> Unit
) {
    when (outline) {
        is Outline.Rectangle -> clipRect(
            left = outline.rect.left,
            top = outline.rect.top,
            right = outline.rect.right,
            bottom = outline.rect.bottom
        ) {
            block()
        }
        is Outline.Rounded, is Outline.Generic -> clipPath(clipPath) {
            block()
        }
    }
}
