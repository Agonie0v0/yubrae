package com.yubrae.app.ui.theme

import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TopAppBarColors
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.SuspendingPointerInputModifierNode
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DelegatingNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.node.invalidateMeasurement
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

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
    val outerHairline: Color,
    val withinFill: Color,
    val withinActiveFill: Color,
    val chromaticRimColors: List<Color>,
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
    outerHairline = Color(0x0F000000),
    withinFill = Color(0x0D000000),
    withinActiveFill = Color(0x1A000000),
    chromaticRimColors = listOf(
        Color(0xC26EE2F5),
        Color(0xF5FFFFFF),
        Color(0xC2A3B2FF)
    ),
    topBarScrolledFill = Color(0xFFEDF5FD).copy(alpha = 0.88f),
    accentColor = Color(0xFF0A7AFF),
    isDark = false,
    isOledPureBlack = false
)

private val DarkLiquidGlassTokens = LiquidGlassTokens(
    backdropBase = Color(0xFF090F18),
    orbPrimary = Color(0xFF2889E8).copy(alpha = 0.20f),
    orbSecondary = Color(0xFF1BB2C8).copy(alpha = 0.15f),
    orbTertiary = Color(0xFF4B6ED6).copy(alpha = 0.14f),
    cardFill = Color(0xFF141E2C).copy(alpha = 0.62f),
    cardElevatedFill = Color(0xFF1A2738).copy(alpha = 0.76f),
    cardSpecularTop = Color(0xFFDCEBFF).copy(alpha = 0.16f),
    cardSpecularBottom = Color(0xFF66B8FF).copy(alpha = 0.02f),
    rimTopStart = Color(0xFFE0F0FF).copy(alpha = 0.34f),
    rimMid = Color(0xFF66B8FF).copy(alpha = 0.13f),
    rimBottomEnd = Color(0xFFB5DAFF).copy(alpha = 0.20f),
    dockFill = Color(0xFF111B29).copy(alpha = 0.84f),
    dockRim = Color(0xFFD0E7FF).copy(alpha = 0.28f),
    dockPillActiveFill = Color(0xFF66B8FF).copy(alpha = 0.20f),
    fabGradient = listOf(Color(0xFF6BC0FF), Color(0xFF2891F5), Color(0xFF0D6FE0)),
    sheetFill = Color(0xFF0F1824).copy(alpha = 0.92f),
    dialogFill = Color(0xFF131E2D).copy(alpha = 0.94f),
    chipFill = Color(0xFF1B283A).copy(alpha = 0.68f),
    inputFill = Color(0xFF152130).copy(alpha = 0.76f),
    hairline = Color(0xFF8CC4FF).copy(alpha = 0.16f),
    outerHairline = Color(0x1AFFFFFF),
    withinFill = Color(0x16FFFFFF),
    withinActiveFill = Color(0x26FFFFFF),
    chromaticRimColors = listOf(
        Color(0xA67EEAFF),
        Color(0xEBFFFFFF),
        Color(0xA6B0AEFF)
    ),
    topBarScrolledFill = Color(0xFF0B131E).copy(alpha = 0.88f),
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
    outerHairline = Color(0x20FFFFFF),
    withinFill = Color(0x18FFFFFF),
    withinActiveFill = Color(0x28FFFFFF),
    chromaticRimColors = listOf(
        Color(0x947EEAFF),
        Color(0xDCFFFFFF),
        Color(0x94B0AEFF)
    ),
    topBarScrolledFill = Color(0xFF05080D).copy(alpha = 0.90f),
    accentColor = Color(0xFF66B8FF),
    isDark = true,
    isOledPureBlack = true
)

private data class GlassTransparencyEndpoints(
    val cardFillFrosted: Float,
    val cardFillCrystal: Float,
    val cardElevatedFillFrosted: Float,
    val cardElevatedFillCrystal: Float,
    val dockFillFrosted: Float,
    val dockFillCrystal: Float,
    val sheetFillFrosted: Float,
    val sheetFillCrystal: Float,
    val dialogFillFrosted: Float,
    val dialogFillCrystal: Float,
    val chipFillFrosted: Float,
    val chipFillCrystal: Float,
    val inputFillFrosted: Float,
    val inputFillCrystal: Float,
    val topBarScrolledFillFrosted: Float,
    val topBarScrolledFillCrystal: Float,
    val orbPrimaryFrosted: Float,
    val orbPrimaryCrystal: Float,
    val orbSecondaryFrosted: Float,
    val orbSecondaryCrystal: Float,
    val orbTertiaryFrosted: Float,
    val orbTertiaryCrystal: Float,
    val cardSpecularTopFrosted: Float,
    val cardSpecularTopCrystal: Float,
    val cardSpecularBottomFrosted: Float,
    val cardSpecularBottomCrystal: Float,
    val rimTopStartFrosted: Float,
    val rimTopStartCrystal: Float,
    val rimMidFrosted: Float,
    val rimMidCrystal: Float,
    val rimBottomEndFrosted: Float,
    val rimBottomEndCrystal: Float,
    val dockRimFrosted: Float,
    val dockRimCrystal: Float,
    val dockPillActiveFillFrosted: Float,
    val dockPillActiveFillCrystal: Float,
    val hairlineFrosted: Float,
    val hairlineCrystal: Float,
    val outerHairlineFrosted: Float,
    val outerHairlineCrystal: Float,
    val withinFillFrosted: Float,
    val withinFillCrystal: Float,
    val withinActiveFillFrosted: Float,
    val withinActiveFillCrystal: Float
)

private val LightGlassTransparencyEndpoints = GlassTransparencyEndpoints(
    cardFillFrosted = 0.90f, cardFillCrystal = 0.28f,
    cardElevatedFillFrosted = 0.95f, cardElevatedFillCrystal = 0.42f,
    dockFillFrosted = 0.95f, dockFillCrystal = 0.58f,
    sheetFillFrosted = 0.98f, sheetFillCrystal = 0.80f,
    dialogFillFrosted = 0.99f, dialogFillCrystal = 0.83f,
    chipFillFrosted = 0.88f, chipFillCrystal = 0.28f,
    inputFillFrosted = 0.92f, inputFillCrystal = 0.38f,
    topBarScrolledFillFrosted = 0.96f, topBarScrolledFillCrystal = 0.69f,
    orbPrimaryFrosted = 0.17f, orbPrimaryCrystal = 0.28f,
    orbSecondaryFrosted = 0.14f, orbSecondaryCrystal = 0.24f,
    orbTertiaryFrosted = 0.12f, orbTertiaryCrystal = 0.21f,
    cardSpecularTopFrosted = 0.48f, cardSpecularTopCrystal = 0.76f,
    cardSpecularBottomFrosted = 0.02f, cardSpecularBottomCrystal = 0.07f,
    rimTopStartFrosted = 0.86f, rimTopStartCrystal = 0.98f,
    rimMidFrosted = 0.36f, rimMidCrystal = 0.58f,
    rimBottomEndFrosted = 0.58f, rimBottomEndCrystal = 0.82f,
    dockRimFrosted = 0.86f, dockRimCrystal = 0.98f,
    dockPillActiveFillFrosted = 0.17f, dockPillActiveFillCrystal = 0.13f,
    hairlineFrosted = 0.26f, hairlineCrystal = 0.22f,
    outerHairlineFrosted = 0.05f, outerHairlineCrystal = 0.09f,
    withinFillFrosted = 0.07f, withinFillCrystal = 0.035f,
    withinActiveFillFrosted = 0.13f, withinActiveFillCrystal = 0.08f
)

private val DarkGlassTransparencyEndpoints = GlassTransparencyEndpoints(
    cardFillFrosted = 0.88f, cardFillCrystal = 0.26f,
    cardElevatedFillFrosted = 0.92f, cardElevatedFillCrystal = 0.38f,
    dockFillFrosted = 0.94f, dockFillCrystal = 0.54f,
    sheetFillFrosted = 0.97f, sheetFillCrystal = 0.80f,
    dialogFillFrosted = 0.98f, dialogFillCrystal = 0.83f,
    chipFillFrosted = 0.86f, chipFillCrystal = 0.34f,
    inputFillFrosted = 0.90f, inputFillCrystal = 0.42f,
    topBarScrolledFillFrosted = 0.95f, topBarScrolledFillCrystal = 0.69f,
    orbPrimaryFrosted = 0.14f, orbPrimaryCrystal = 0.24f,
    orbSecondaryFrosted = 0.10f, orbSecondaryCrystal = 0.19f,
    orbTertiaryFrosted = 0.09f, orbTertiaryCrystal = 0.18f,
    cardSpecularTopFrosted = 0.11f, cardSpecularTopCrystal = 0.22f,
    cardSpecularBottomFrosted = 0.01f, cardSpecularBottomCrystal = 0.04f,
    rimTopStartFrosted = 0.24f, rimTopStartCrystal = 0.44f,
    rimMidFrosted = 0.10f, rimMidCrystal = 0.18f,
    rimBottomEndFrosted = 0.14f, rimBottomEndCrystal = 0.28f,
    dockRimFrosted = 0.22f, dockRimCrystal = 0.38f,
    dockPillActiveFillFrosted = 0.22f, dockPillActiveFillCrystal = 0.18f,
    hairlineFrosted = 0.18f, hairlineCrystal = 0.18f,
    outerHairlineFrosted = 0.08f, outerHairlineCrystal = 0.15f,
    withinFillFrosted = 0.11f, withinFillCrystal = 0.06f,
    withinActiveFillFrosted = 0.18f, withinActiveFillCrystal = 0.12f
)

private val OledGlassTransparencyEndpoints = GlassTransparencyEndpoints(
    cardFillFrosted = 0.94f, cardFillCrystal = 0.42f,
    cardElevatedFillFrosted = 0.96f, cardElevatedFillCrystal = 0.54f,
    dockFillFrosted = 0.96f, dockFillCrystal = 0.64f,
    sheetFillFrosted = 0.98f, sheetFillCrystal = 0.82f,
    dialogFillFrosted = 0.99f, dialogFillCrystal = 0.84f,
    chipFillFrosted = 0.92f, chipFillCrystal = 0.44f,
    inputFillFrosted = 0.94f, inputFillCrystal = 0.52f,
    topBarScrolledFillFrosted = 0.96f, topBarScrolledFillCrystal = 0.72f,
    orbPrimaryFrosted = 0.06f, orbPrimaryCrystal = 0.12f,
    orbSecondaryFrosted = 0.04f, orbSecondaryCrystal = 0.09f,
    orbTertiaryFrosted = 0.04f, orbTertiaryCrystal = 0.08f,
    cardSpecularTopFrosted = 0.06f, cardSpecularTopCrystal = 0.14f,
    cardSpecularBottomFrosted = 0.01f, cardSpecularBottomCrystal = 0.03f,
    rimTopStartFrosted = 0.20f, rimTopStartCrystal = 0.36f,
    rimMidFrosted = 0.08f, rimMidCrystal = 0.15f,
    rimBottomEndFrosted = 0.12f, rimBottomEndCrystal = 0.25f,
    dockRimFrosted = 0.18f, dockRimCrystal = 0.34f,
    dockPillActiveFillFrosted = 0.20f, dockPillActiveFillCrystal = 0.16f,
    hairlineFrosted = 0.17f, hairlineCrystal = 0.17f,
    outerHairlineFrosted = 0.10f, outerHairlineCrystal = 0.18f,
    withinFillFrosted = 0.12f, withinFillCrystal = 0.07f,
    withinActiveFillFrosted = 0.19f, withinActiveFillCrystal = 0.13f
)

internal fun interpolateGlassAlpha(
    transparencyPercent: Int,
    frostedAlpha: Float,
    standardAlpha: Float,
    crystalAlpha: Float
): Float {
    val p = transparencyPercent.coerceIn(0, 100)
    return when {
        p == 50 -> standardAlpha
        p < 50 -> {
            val t = p / 50f
            frostedAlpha + (standardAlpha - frostedAlpha) * t
        }
        else -> {
            val t = (p - 50) / 50f
            standardAlpha + (crystalAlpha - standardAlpha) * t
        }
    }.coerceIn(0f, 1f)
}

private fun Color.withInterpolatedAlpha(
    transparencyPercent: Int,
    frostedAlpha: Float,
    crystalAlpha: Float
): Color = copy(
    alpha = interpolateGlassAlpha(
        transparencyPercent = transparencyPercent,
        frostedAlpha = frostedAlpha,
        standardAlpha = alpha,
        crystalAlpha = crystalAlpha
    )
)

internal fun resolveLiquidGlassTokens(
    darkTheme: Boolean,
    oledPureBlack: Boolean,
    transparencyPercent: Int = 50
): LiquidGlassTokens {
    val clamped = transparencyPercent.coerceIn(0, 100)
    val base = when {
        darkTheme && oledPureBlack -> OledLiquidGlassTokens
        darkTheme -> DarkLiquidGlassTokens
        else -> LightLiquidGlassTokens
    }
    if (clamped == 50) return base

    val ep = when {
        darkTheme && oledPureBlack -> OledGlassTransparencyEndpoints
        darkTheme -> DarkGlassTransparencyEndpoints
        else -> LightGlassTransparencyEndpoints
    }
    val chromaticScale = if (clamped < 50) {
        0.88f + (1.0f - 0.88f) * (clamped / 50f)
    } else {
        1.0f + 0.08f * ((clamped - 50) / 50f)
    }

    return base.copy(
        orbPrimary = base.orbPrimary.withInterpolatedAlpha(clamped, ep.orbPrimaryFrosted, ep.orbPrimaryCrystal),
        orbSecondary = base.orbSecondary.withInterpolatedAlpha(clamped, ep.orbSecondaryFrosted, ep.orbSecondaryCrystal),
        orbTertiary = base.orbTertiary.withInterpolatedAlpha(clamped, ep.orbTertiaryFrosted, ep.orbTertiaryCrystal),
        cardFill = base.cardFill.withInterpolatedAlpha(clamped, ep.cardFillFrosted, ep.cardFillCrystal),
        cardElevatedFill = base.cardElevatedFill.withInterpolatedAlpha(clamped, ep.cardElevatedFillFrosted, ep.cardElevatedFillCrystal),
        cardSpecularTop = base.cardSpecularTop.withInterpolatedAlpha(clamped, ep.cardSpecularTopFrosted, ep.cardSpecularTopCrystal),
        cardSpecularBottom = base.cardSpecularBottom.withInterpolatedAlpha(clamped, ep.cardSpecularBottomFrosted, ep.cardSpecularBottomCrystal),
        rimTopStart = base.rimTopStart.withInterpolatedAlpha(clamped, ep.rimTopStartFrosted, ep.rimTopStartCrystal),
        rimMid = base.rimMid.withInterpolatedAlpha(clamped, ep.rimMidFrosted, ep.rimMidCrystal),
        rimBottomEnd = base.rimBottomEnd.withInterpolatedAlpha(clamped, ep.rimBottomEndFrosted, ep.rimBottomEndCrystal),
        dockFill = base.dockFill.withInterpolatedAlpha(clamped, ep.dockFillFrosted, ep.dockFillCrystal),
        dockRim = base.dockRim.withInterpolatedAlpha(clamped, ep.dockRimFrosted, ep.dockRimCrystal),
        dockPillActiveFill = base.dockPillActiveFill.withInterpolatedAlpha(clamped, ep.dockPillActiveFillFrosted, ep.dockPillActiveFillCrystal),
        sheetFill = base.sheetFill.withInterpolatedAlpha(clamped, ep.sheetFillFrosted, ep.sheetFillCrystal),
        dialogFill = base.dialogFill.withInterpolatedAlpha(clamped, ep.dialogFillFrosted, ep.dialogFillCrystal),
        chipFill = base.chipFill.withInterpolatedAlpha(clamped, ep.chipFillFrosted, ep.chipFillCrystal),
        inputFill = base.inputFill.withInterpolatedAlpha(clamped, ep.inputFillFrosted, ep.inputFillCrystal),
        hairline = base.hairline.withInterpolatedAlpha(clamped, ep.hairlineFrosted, ep.hairlineCrystal),
        outerHairline = base.outerHairline.withInterpolatedAlpha(clamped, ep.outerHairlineFrosted, ep.outerHairlineCrystal),
        withinFill = base.withinFill.withInterpolatedAlpha(clamped, ep.withinFillFrosted, ep.withinFillCrystal),
        withinActiveFill = base.withinActiveFill.withInterpolatedAlpha(clamped, ep.withinActiveFillFrosted, ep.withinActiveFillCrystal),
        chromaticRimColors = base.chromaticRimColors.map { stop ->
            stop.copy(alpha = (stop.alpha * chromaticScale).coerceIn(0f, 1f))
        },
        topBarScrolledFill = base.topBarScrolledFill.withInterpolatedAlpha(clamped, ep.topBarScrolledFillFrosted, ep.topBarScrolledFillCrystal)
    )
}

/**
 * 读取系统是否开启「减少动画 / 移除动画」（ANIMATOR_DURATION_SCALE == 0f），
 * 开启时将按压形变与长位移自动退化为极简淡入淡出。
 */
@Composable
fun rememberReducedMotion(): Boolean {
    if (LocalInspectionMode.current) return false
    val context = LocalContext.current
    var reducedMotion by remember(context) { mutableStateOf(readAnimatorDisabled(context)) }
    DisposableEffect(context) {
        val resolver = context.contentResolver
        val uri = runCatching {
            Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE)
        }.getOrNull()
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                reducedMotion = readAnimatorDisabled(context)
            }
        }
        val registered = if (uri != null) {
            runCatching {
                resolver.registerContentObserver(uri, false, observer)
                true
            }.getOrDefault(false)
        } else {
            false
        }
        reducedMotion = readAnimatorDisabled(context)
        onDispose {
            if (registered) {
                runCatching { resolver.unregisterContentObserver(observer) }
            }
        }
    }
    return reducedMotion
}

private object ReducedMotionCache {
    @Volatile
    private var initialized = false

    @Volatile
    private var cachedDisabled = false

    fun isDisabled(context: Context): Boolean {
        if (!initialized) {
            synchronized(this) {
                if (!initialized) {
                    val appCtx = context.applicationContext ?: context
                    cachedDisabled = readAnimatorDisabled(appCtx)
                    val uri = runCatching {
                        Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE)
                    }.getOrNull()
                    if (uri != null) {
                        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
                            override fun onChange(selfChange: Boolean) {
                                cachedDisabled = readAnimatorDisabled(appCtx)
                            }
                        }
                        runCatching {
                            appCtx.contentResolver.registerContentObserver(uri, false, observer)
                        }
                    }
                    initialized = true
                }
            }
        }
        return cachedDisabled
    }
}

private fun readAnimatorDisabled(context: Context): Boolean = runCatching {
    Settings.Global.getFloat(
        context.contentResolver,
        Settings.Global.ANIMATOR_DURATION_SCALE,
        1f
    ) <= 0f
}.getOrDefault(false)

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
 * 统一玻璃容器表面修饰器：半透明填充 + 对角镜面光泽 + 3 段折光描边 + 0.5dp 外细轮廓边。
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
 * Glisse Glass-on-Glass 内嵌降噪修饰器：用于玻璃卡内部的芯片、子指标卡与输入轨。
 * 绘制纯柔底与极微弱 0.5dp 内凹轮廓边，消除双层亮边叠层噪声；非 LIQUID_GLASS 主题零绘制。
 */
fun Modifier.liquidGlassWithin(
    shape: Shape,
    active: Boolean = false,
    accentTint: Color? = null
): Modifier = this.then(
    LiquidGlassWithinElement(
        shape = shape,
        active = active,
        accentTint = accentTint
    )
)

/**
 * Glisse 触点追光与弹簧膨润按压动效修饰器。
 * 使用 PointerEventPass.Initial 监听且绝不调用 consume()，保证 clickable / combinedClickable 正常响应；
 * 所有缩放与位移通过 RenderLayer 执行，零重排；系统减动画开启时自动退化为轻微高亮反馈。
 */
fun Modifier.liquidGlassPress(
    enabled: Boolean = true,
    maxScale: Float = 1.055f,
    enableGlow: Boolean = true,
    enableStretch: Boolean = false
): Modifier = this.then(
    LiquidGlassPressElement(
        enabled = enabled,
        maxScale = maxScale,
        enableGlow = enableGlow,
        enableStretch = enableStretch
    )
)

/**
 * Glisse 连续滑动分段选择器：内置单实例滑行玻璃透镜胶囊，支持点击弹簧滑行与横向拖动切换。
 * 拖动时透镜微抬膨胀并点亮 chromaticRimColors 虹彩光边，跨槽触发轻触感反馈。
 */
@Composable
fun <T> LiquidGlassSegmentedControl(
    items: List<T>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    itemLabel: (T) -> String,
    modifier: Modifier = Modifier,
    accentColor: Color? = null
) {
    if (items.isEmpty()) return
    val count = items.size
    val safeSelected = selectedIndex.coerceIn(0, count - 1)
    val semantic = KairoTheme.semantic
    val glass = semantic.glass.takeIf { semantic.isLiquidGlass }
    val reducedMotion = rememberReducedMotion()
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val paddingPx = with(density) { 3.dp.toPx() }

    val latestOnSelect by rememberUpdatedState(onSelect)
    val latestSelected by rememberUpdatedState(safeSelected)

    val lensPosAnim = remember(count) { Animatable(safeSelected.toFloat()) }
    val liftAnim = remember { Animatable(0f) }
    var isDragging by remember { mutableStateOf(false) }
    var dragPosState by remember(count) { mutableFloatStateOf(safeSelected.toFloat()) }
    var pendingReleaseFromPos by remember(count) { mutableStateOf<Float?>(null) }
    var dragReleaseTrigger by remember(count) { mutableIntStateOf(0) }
    val trackWidthHolder = remember { FloatArray(1) }

    LaunchedEffect(isDragging, reducedMotion) {
        if (reducedMotion) {
            liftAnim.snapTo(0f)
        } else if (isDragging) {
            liftAnim.animateTo(
                targetValue = 1f,
                animationSpec = spring(dampingRatio = 0.65f, stiffness = Spring.StiffnessMedium)
            )
        } else {
            liftAnim.animateTo(
                targetValue = 0f,
                animationSpec = spring(dampingRatio = 0.62f, stiffness = Spring.StiffnessMedium)
            )
        }
    }

    LaunchedEffect(safeSelected, isDragging, dragReleaseTrigger, reducedMotion) {
        if (isDragging) return@LaunchedEffect
        val releaseFrom = pendingReleaseFromPos
        if (releaseFrom != null) {
            lensPosAnim.snapTo(releaseFrom)
            pendingReleaseFromPos = null
        }
        val target = safeSelected.toFloat()
        if (reducedMotion) {
            lensPosAnim.snapTo(target)
        } else {
            lensPosAnim.animateTo(
                targetValue = target,
                animationSpec = spring(
                    dampingRatio = 0.74f,
                    stiffness = Spring.StiffnessMediumLow
                )
            )
        }
    }

    val resolvedAccent = accentColor ?: glass?.accentColor ?: MaterialTheme.colorScheme.primary
    val animatedAccent by animateColorAsState(
        targetValue = resolvedAccent,
        animationSpec = if (reducedMotion) tween(0) else tween(160),
        label = "segmented_accent"
    )
    val onSurface = MaterialTheme.colorScheme.onSurface
    val unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
    val selectedTextColor = when {
        glass != null && accentColor != null -> if (glass.isDark) {
            lerp(animatedAccent, Color.White, 0.25f)
        } else {
            lerp(animatedAccent, Color(0xFF0F1D2E), 0.28f)
        }
        glass != null -> onSurface
        accentColor != null -> animatedAccent
        else -> MaterialTheme.colorScheme.onPrimaryContainer
    }
    val fallbackTrackColor = MaterialTheme.colorScheme.surfaceContainerHigh
    val fallbackLensColor = MaterialTheme.colorScheme.surfaceContainerLowest
    val fallbackBorderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)

    Box(
        modifier = modifier
            .defaultMinSize(minHeight = 40.dp)
            .clip(CircleShape)
            .drawWithCache {
                val trackColor = glass?.withinFill ?: fallbackTrackColor
                val strokeColor = glass?.outerHairline ?: fallbackBorderColor
                val strokePx = 0.5.dp.toPx()
                val halfStroke = strokePx * 0.5f
                val cornerRadius = CornerRadius(size.minDimension * 0.5f)
                onDrawBehind {
                    drawRoundRect(color = trackColor, cornerRadius = cornerRadius)
                    if (size.width > strokePx && size.height > strokePx) {
                        val innerRadius = CornerRadius((cornerRadius.x - halfStroke).coerceAtLeast(0f))
                        drawRoundRect(
                            color = strokeColor,
                            topLeft = Offset(halfStroke, halfStroke),
                            size = Size(size.width - strokePx, size.height - strokePx),
                            cornerRadius = innerRadius,
                            style = Stroke(width = strokePx)
                        )
                    }
                }
            }
            .pointerInput(count, reducedMotion, isRtl) {
                if (count <= 1) {
                    isDragging = false
                    return@pointerInput
                }
                var dragStartFromActive = false
                var dragStartTab = latestSelected
                var dragAccumulatedPx = 0f
                var dragPos = latestSelected.toFloat()
                var lastHapticIndex = latestSelected

                fun offsetToLogicalX(rawX: Float, innerWidth: Float): Float {
                    val x = rawX - paddingPx
                    return if (isRtl) innerWidth - x else x
                }

                try {
                    detectHorizontalDragGestures(
                        onDragStart = { startOffset ->
                            val innerWidth = trackWidthHolder[0]
                            if (innerWidth <= 0f) return@detectHorizontalDragGestures
                            val slotWidth = innerWidth / count
                            val logicalX = offsetToLogicalX(startOffset.x, innerWidth)
                            val touchedSlot = (logicalX / slotWidth)
                                .toInt()
                                .coerceIn(0, count - 1)
                            dragStartTab = latestSelected
                            dragStartFromActive = touchedSlot == dragStartTab
                            dragAccumulatedPx = 0f
                            dragPos = if (dragStartFromActive) {
                                dragStartTab.toFloat()
                            } else {
                                (logicalX / slotWidth - 0.5f)
                                    .coerceIn(0f, (count - 1).toFloat())
                            }
                            lastHapticIndex = dragPos.roundToInt().coerceIn(0, count - 1)
                            dragPosState = dragPos
                            pendingReleaseFromPos = null
                            isDragging = true
                        },
                        onHorizontalDrag = { change, dragAmount ->
                            val innerWidth = trackWidthHolder[0]
                            if (innerWidth <= 0f) return@detectHorizontalDragGestures
                            change.consume()
                            val slotWidth = innerWidth / count
                            dragAccumulatedPx += if (isRtl) -dragAmount else dragAmount
                            dragPos = if (dragStartFromActive) {
                                (dragStartTab.toFloat() + dragAccumulatedPx / slotWidth)
                                    .coerceIn(0f, (count - 1).toFloat())
                            } else {
                                val logicalX = offsetToLogicalX(change.position.x, innerWidth)
                                (logicalX / slotWidth - 0.5f)
                                    .coerceIn(0f, (count - 1).toFloat())
                            }
                            val hovered = dragPos.roundToInt().coerceIn(0, count - 1)
                            if (hovered != lastHapticIndex) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                lastHapticIndex = hovered
                            }
                            dragPosState = dragPos
                        },
                        onDragEnd = {
                            val targetIndex = dragPos.roundToInt().coerceIn(0, count - 1)
                            pendingReleaseFromPos = dragPosState
                            dragReleaseTrigger++
                            isDragging = false
                            if (targetIndex != latestSelected) {
                                latestOnSelect(targetIndex)
                            }
                        },
                        onDragCancel = {
                            pendingReleaseFromPos = dragPosState
                            dragReleaseTrigger++
                            isDragging = false
                        }
                    )
                } finally {
                    if (isDragging) {
                        pendingReleaseFromPos = dragPosState
                        dragReleaseTrigger++
                    }
                    isDragging = false
                }
            }
    ) {
        Layout(
            modifier = Modifier.fillMaxSize(),
            content = {
                // Child 0: 单实例连续滑行玻璃透镜胶囊
                Box(
                    modifier = Modifier
                        .graphicsLayer {
                            val dirSign = if (isRtl) -1f else 1f
                            val activePos = when {
                                isDragging -> dragPosState
                                pendingReleaseFromPos != null -> pendingReleaseFromPos!!
                                else -> lensPosAnim.value
                            }
                            translationX = activePos * size.width * dirSign
                            val lift = if (reducedMotion) 0f else liftAnim.value
                            scaleX = 1f + 0.055f * lift
                            scaleY = 1f + 0.08f * lift
                        }
                        .drawWithCache {
                            val cornerRadius = CornerRadius(size.minDimension * 0.5f)
                            val strokePx = 0.85.dp.toPx()
                            val halfStroke = strokePx * 0.5f
                            val liftStrokePx = 1.15.dp.toPx()
                            val halfLiftStroke = liftStrokePx * 0.5f
                            val innerRadius = CornerRadius((cornerRadius.x - halfStroke).coerceAtLeast(0f))
                            val liftInnerRadius = CornerRadius((cornerRadius.x - halfLiftStroke).coerceAtLeast(0f))

                            val lensBaseColor = if (glass != null) {
                                if (glass.isDark) {
                                    val lensAlpha = (glass.cardElevatedFill.alpha + 0.14f).coerceIn(0.78f, 0.96f)
                                    Color(0xFF27384F).copy(alpha = lensAlpha)
                                } else {
                                    val lensAlpha = (glass.cardElevatedFill.alpha + 0.12f).coerceIn(0.78f, 0.97f)
                                    Color.White.copy(alpha = lensAlpha)
                                }
                            } else {
                                fallbackLensColor
                            }
                            val specularBrush = if (glass != null) {
                                Brush.verticalGradient(
                                    0.0f to glass.cardSpecularTop.copy(alpha = if (glass.isDark) 0.24f else 0.72f),
                                    0.55f to Color.Transparent
                                )
                            } else {
                                null
                            }
                            val restingRimBrush = if (glass != null) {
                                Brush.verticalGradient(
                                    0.0f to glass.rimTopStart,
                                    1.0f to glass.rimMid
                                )
                            } else {
                                null
                            }
                            val chromaticRimBrush = if (glass != null) {
                                Brush.linearGradient(colors = glass.chromaticRimColors)
                            } else {
                                null
                            }
                            onDrawBehind {
                                drawRoundRect(color = lensBaseColor, cornerRadius = cornerRadius)
                                if (accentColor != null) {
                                    val accentWashAlpha = if (glass != null) {
                                        if (glass.isDark) 0.22f else 0.13f
                                    } else {
                                        0.12f
                                    }
                                    drawRoundRect(
                                        color = animatedAccent.copy(alpha = accentWashAlpha),
                                        cornerRadius = cornerRadius
                                    )
                                }
                                if (specularBrush != null) {
                                    drawRoundRect(brush = specularBrush, cornerRadius = cornerRadius)
                                }
                                val lift = if (reducedMotion) 0f else liftAnim.value
                                if (restingRimBrush != null && size.width > strokePx && size.height > strokePx) {
                                    val restAlpha = (1f - lift * 0.85f).coerceIn(0f, 1f)
                                    if (restAlpha > 0.01f) {
                                        drawRoundRect(
                                            brush = restingRimBrush,
                                            topLeft = Offset(halfStroke, halfStroke),
                                            size = Size(size.width - strokePx, size.height - strokePx),
                                            cornerRadius = innerRadius,
                                            alpha = restAlpha,
                                            style = Stroke(width = strokePx)
                                        )
                                    }
                                }
                                if (chromaticRimBrush != null && lift > 0.01f && size.width > liftStrokePx && size.height > liftStrokePx) {
                                    drawRoundRect(
                                        brush = chromaticRimBrush,
                                        topLeft = Offset(halfLiftStroke, halfLiftStroke),
                                        size = Size(size.width - liftStrokePx, size.height - liftStrokePx),
                                        cornerRadius = liftInnerRadius,
                                        alpha = lift,
                                        style = Stroke(width = liftStrokePx)
                                    )
                                }
                            }
                        }
                )

                // Children 1..N: 文本槽位
                val labelBaseStyle = MaterialTheme.typography.labelLarge
                items.forEachIndexed { index, item ->
                    val isSelected = index == safeSelected
                    val interactionSource = remember { MutableInteractionSource() }
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .semantics {
                                role = Role.Tab
                                selected = isSelected
                            }
                            .clickable(
                                interactionSource = interactionSource,
                                indication = null,
                                onClick = { latestOnSelect(index) }
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        BasicText(
                            text = itemLabel(item),
                            style = labelBaseStyle.copy(
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium
                            ),
                            color = {
                                val currentPos = when {
                                    isDragging -> dragPosState
                                    pendingReleaseFromPos != null -> pendingReleaseFromPos!!
                                    else -> lensPosAnim.value
                                }
                                val fraction = (1f - abs(index - currentPos)).coerceIn(0f, 1f)
                                lerp(unselectedTextColor, selectedTextColor, fraction)
                            },
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        ) { measurables, constraints ->
            val padPx = 3.dp.roundToPx()
            val minTrackHeight = 40.dp.roundToPx()
            val totalWidth = if (constraints.hasBoundedWidth) {
                constraints.maxWidth
            } else {
                (count * 84.dp.roundToPx()).coerceAtLeast(constraints.minWidth)
            }
            val totalHeight = if (constraints.hasFixedHeight) {
                constraints.maxHeight
            } else {
                minTrackHeight.coerceIn(constraints.minHeight, constraints.maxHeight)
            }
            val innerWidth = (totalWidth - padPx * 2).coerceAtLeast(count)
            val innerHeight = (totalHeight - padPx * 2).coerceAtLeast(1)
            trackWidthHolder[0] = innerWidth.toFloat()

            val slotWidth = (innerWidth / count).coerceAtLeast(1)
            val lensPlaceable = measurables[0].measure(
                Constraints.fixed(width = slotWidth, height = innerHeight)
            )
            val slotPlaceables = ArrayList<androidx.compose.ui.layout.Placeable>(count)
            for (i in 0 until count) {
                val widthForSlot = if (i == count - 1) {
                    (innerWidth - slotWidth * (count - 1)).coerceAtLeast(1)
                } else {
                    slotWidth
                }
                slotPlaceables.add(
                    measurables[i + 1].measure(
                        Constraints.fixed(width = widthForSlot, height = innerHeight)
                    )
                )
            }

            layout(totalWidth, totalHeight) {
                lensPlaceable.placeRelative(padPx, padPx)
                var x = padPx
                for (i in 0 until count) {
                    val p = slotPlaceables[i]
                    p.placeRelative(x, padPx)
                    x += p.width
                }
            }
        }
    }
}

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

private class CachedOutlineHelper {
    private var lastSize: Size = Size.Unspecified
    private var lastDirection: LayoutDirection? = null
    private var lastShape: Shape? = null
    private var cachedOutline: Outline? = null
    val clipPath = Path()

    fun resolve(scope: ContentDrawScope, targetShape: Shape): Outline {
        val currentOutline = cachedOutline
        if (currentOutline != null &&
            lastSize == scope.size &&
            lastDirection == scope.layoutDirection &&
            lastShape == targetShape
        ) {
            return currentOutline
        }
        val outline = targetShape.createOutline(scope.size, scope.layoutDirection, scope)
        cachedOutline = outline
        lastSize = scope.size
        lastDirection = scope.layoutDirection
        lastShape = targetShape
        clipPath.reset()
        when (outline) {
            is Outline.Rounded -> if (!isUniformRoundedRect(scope, outline)) {
                clipPath.addRoundRect(outline.roundRect)
            }
            is Outline.Generic -> clipPath.addPath(outline.path)
            is Outline.Rectangle -> Unit
        }
        return outline
    }

    fun isUniformRoundedRect(scope: ContentDrawScope, outline: Outline.Rounded): Boolean {
        val rr = outline.roundRect
        if (rr.left != 0f || rr.top != 0f || rr.right != scope.size.width || rr.bottom != scope.size.height) {
            return false
        }
        val cr = rr.topLeftCornerRadius
        return rr.topRightCornerRadius == cr &&
            rr.bottomLeftCornerRadius == cr &&
            rr.bottomRightCornerRadius == cr
    }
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

    private val outlineHelper = CachedOutlineHelper()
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

        val outline = outlineHelper.resolve(this, shape)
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

        ensureBrushes(glass)
        val specularBrush = cachedSpecularBrush!!
        val rimBrush = cachedRimBrush!!

        // 标准等圆角矩形跳过 clipPath 模板裁剪，使用硬件 drawRoundRect + 外细轮廓边 + 内缩折光描边快速路径
        if (outline is Outline.Rounded && outlineHelper.isUniformRoundedRect(this, outline)) {
            val cornerRadius = outline.roundRect.topLeftCornerRadius
            drawRoundRect(color = resolvedFill, cornerRadius = cornerRadius)
            if (extraTint != null) {
                drawRoundRect(color = extraTint, cornerRadius = cornerRadius)
            }
            drawRoundRect(brush = specularBrush, cornerRadius = cornerRadius)
            drawContent()
            if (borderWidth > 0.dp) {
                val outerStrokePx = 0.5.dp.toPx()
                val halfOuter = outerStrokePx * 0.5f
                val strokePx = borderWidth.toPx()
                val halfStroke = strokePx * 0.5f
                val rimInset = outerStrokePx * 0.55f + halfStroke
                val rimDiameterInset = rimInset * 2f
                if (size.width > rimDiameterInset && size.height > rimDiameterInset) {
                    val innerRadius = CornerRadius(
                        x = (cornerRadius.x - rimInset).coerceAtLeast(0f),
                        y = (cornerRadius.y - rimInset).coerceAtLeast(0f)
                    )
                    drawRoundRect(
                        brush = rimBrush,
                        topLeft = Offset(rimInset, rimInset),
                        size = Size(size.width - rimDiameterInset, size.height - rimDiameterInset),
                        cornerRadius = innerRadius,
                        style = Stroke(width = strokePx)
                    )
                }
                if (size.width > outerStrokePx && size.height > outerStrokePx) {
                    val outerRadius = CornerRadius(
                        x = (cornerRadius.x - halfOuter).coerceAtLeast(0f),
                        y = (cornerRadius.y - halfOuter).coerceAtLeast(0f)
                    )
                    drawRoundRect(
                        color = glass.outerHairline,
                        topLeft = Offset(halfOuter, halfOuter),
                        size = Size(size.width - outerStrokePx, size.height - outerStrokePx),
                        cornerRadius = outerRadius,
                        style = Stroke(width = outerStrokePx)
                    )
                }
            }
            return
        }

        drawClippedToOutline(outline, outlineHelper.clipPath) {
            drawOutline(outline = outline, color = resolvedFill)
            if (extraTint != null) {
                drawOutline(outline = outline, color = extraTint)
            }
            drawOutline(outline = outline, brush = specularBrush)
            drawContent()
            if (borderWidth > 0.dp) {
                val outerStrokePx = 0.5.dp.toPx()
                drawOutline(
                    outline = outline,
                    brush = rimBrush,
                    style = Stroke(width = borderWidth.toPx() * 2f + outerStrokePx)
                )
                drawOutline(
                    outline = outline,
                    color = glass.outerHairline,
                    style = Stroke(width = outerStrokePx * 2f)
                )
            }
        }
    }

    private fun ContentDrawScope.ensureBrushes(glass: LiquidGlassTokens) {
        if (cachedSpecularBrush != null && cachedRimBrush != null && lastBrushSize == size && lastBrushGlass === glass) {
            return
        }
        cachedSpecularBrush = Brush.linearGradient(
            0.0f to glass.cardSpecularTop,
            0.46f to glass.cardSpecularBottom,
            1.0f to Color.Transparent,
            start = Offset.Zero,
            end = Offset(size.width * 0.90f, size.height * 0.80f)
        )
        cachedRimBrush = Brush.linearGradient(
            0.0f to glass.rimTopStart,
            0.48f to glass.rimMid,
            1.0f to glass.rimBottomEnd,
            start = Offset.Zero,
            end = Offset(size.width, size.height)
        )
        lastBrushSize = size
        lastBrushGlass = glass
    }
}

private data class LiquidGlassWithinElement(
    val shape: Shape,
    val active: Boolean,
    val accentTint: Color?
) : ModifierNodeElement<LiquidGlassWithinNode>() {
    override fun create(): LiquidGlassWithinNode = LiquidGlassWithinNode(
        shape = shape,
        active = active,
        accentTint = accentTint
    )

    override fun update(node: LiquidGlassWithinNode) {
        node.shape = shape
        node.active = active
        node.accentTint = accentTint
        node.invalidateDraw()
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "liquidGlassWithin"
        properties["shape"] = shape
        properties["active"] = active
        properties["accentTint"] = accentTint
    }
}

private class LiquidGlassWithinNode(
    var shape: Shape,
    var active: Boolean,
    var accentTint: Color?
) : Modifier.Node(), DrawModifierNode, CompositionLocalConsumerModifierNode {

    private val outlineHelper = CachedOutlineHelper()

    override fun ContentDrawScope.draw() {
        val semantic = currentValueOf(LocalKairoSemanticColors)
        val glass = semantic.glass
        if (!semantic.isLiquidGlass || glass == null || size.width <= 0f || size.height <= 0f) {
            drawContent()
            return
        }

        val outline = outlineHelper.resolve(this, shape)
        val baseFill = if (active) glass.withinActiveFill else glass.withinFill
        val accent = accentTint?.takeIf { it != Color.Transparent }
        val accentOverlay = when {
            accent == null -> null
            accent.alpha >= 0.98f -> accent.copy(
                alpha = if (active) {
                    if (glass.isDark) 0.22f else 0.14f
                } else {
                    if (glass.isDark) 0.13f else 0.09f
                }
            )
            else -> accent
        }
        val innerHairline = when {
            active && accent != null -> accent.copy(alpha = if (glass.isDark) 0.34f else 0.24f)
            else -> glass.outerHairline.copy(alpha = glass.outerHairline.alpha * 0.85f)
        }
        val strokePx = 0.5.dp.toPx()
        val halfStroke = strokePx * 0.5f

        if (outline is Outline.Rounded && outlineHelper.isUniformRoundedRect(this, outline)) {
            val cornerRadius = outline.roundRect.topLeftCornerRadius
            drawRoundRect(color = baseFill, cornerRadius = cornerRadius)
            if (accentOverlay != null) {
                drawRoundRect(color = accentOverlay, cornerRadius = cornerRadius)
            }
            drawContent()
            if (size.width > strokePx && size.height > strokePx) {
                val innerRadius = CornerRadius(
                    x = (cornerRadius.x - halfStroke).coerceAtLeast(0f),
                    y = (cornerRadius.y - halfStroke).coerceAtLeast(0f)
                )
                drawRoundRect(
                    color = innerHairline,
                    topLeft = Offset(halfStroke, halfStroke),
                    size = Size(size.width - strokePx, size.height - strokePx),
                    cornerRadius = innerRadius,
                    style = Stroke(width = strokePx)
                )
            }
            return
        }

        drawClippedToOutline(outline, outlineHelper.clipPath) {
            drawOutline(outline = outline, color = baseFill)
            if (accentOverlay != null) {
                drawOutline(outline = outline, color = accentOverlay)
            }
            drawContent()
            drawOutline(
                outline = outline,
                color = innerHairline,
                style = Stroke(width = strokePx * 2f)
            )
        }
    }
}

private data class LiquidGlassPressElement(
    val enabled: Boolean,
    val maxScale: Float,
    val enableGlow: Boolean,
    val enableStretch: Boolean
) : ModifierNodeElement<LiquidGlassPressNode>() {
    override fun create(): LiquidGlassPressNode = LiquidGlassPressNode(
        enabled = enabled,
        maxScale = maxScale,
        enableGlow = enableGlow,
        enableStretch = enableStretch
    )

    override fun update(node: LiquidGlassPressNode) {
        val layoutChanged = node.enabled != enabled || node.enableStretch != enableStretch
        node.enabled = enabled
        node.maxScale = maxScale
        node.enableGlow = enableGlow
        node.enableStretch = enableStretch
        if (!enabled) {
            node.resetPressState()
        }
        if (layoutChanged) {
            node.invalidateMeasurement()
        }
        node.invalidateDraw()
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "liquidGlassPress"
        properties["enabled"] = enabled
        properties["maxScale"] = maxScale
        properties["enableGlow"] = enableGlow
        properties["enableStretch"] = enableStretch
    }
}

private class LiquidGlassPressNode(
    var enabled: Boolean,
    var maxScale: Float,
    var enableGlow: Boolean,
    var enableStretch: Boolean
) : DelegatingNode(),
    LayoutModifierNode,
    DrawModifierNode,
    CompositionLocalConsumerModifierNode {

    private var isLiquidGlassCached = false
    private var isDarkCached = false
    private var reducedMotionCached = false
    private var isInspectionCached = false
    private var contextCached: Context? = null
    private var touchSlopSqCached = 64f
    private var nodeSize: Size = Size.Zero

    private var isPressed = false
    private var activePointerId = PointerId(-1L)
    private var pressStartPos = Offset.Zero
    private var pressFractionX = 0.5f
    private var pressFractionY = 0.5f

    private val scaleAnim = Animatable(1f)
    private val glowAnim = Animatable(0f)
    private val stretchXAnim = Animatable(0f)
    private val stretchYAnim = Animatable(0f)

    private var lastGlowRadius = -1f
    private var lastGlowDark: Boolean? = null
    private var cachedGlowBrush: Brush? = null

    @Suppress("unused")
    private val pointerInputNode = delegate(
        SuspendingPointerInputModifierNode {
            try {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        if (!enabled || !isLiquidGlassCached) {
                            if (isPressed) endPress()
                            continue
                        }
                        val changes = event.changes
                        if (changes.isEmpty()) continue
                        val primaryChange = if (activePointerId.value != -1L) {
                            changes.firstOrNull { it.id == activePointerId } ?: changes.first()
                        } else {
                            changes.first()
                        }
                        when (event.type) {
                            PointerEventType.Press -> {
                                activePointerId = primaryChange.id
                                pressStartPos = primaryChange.position
                                updateTouchFraction(primaryChange.position)
                                startPress()
                            }
                            PointerEventType.Move -> {
                                if (isPressed) {
                                    val anyPressed = changes.any { it.pressed }
                                    if (!anyPressed || !primaryChange.pressed) {
                                        endPress()
                                    } else {
                                        val w = size.width.toFloat().coerceAtLeast(nodeSize.width)
                                        val h = size.height.toFloat().coerceAtLeast(nodeSize.height)
                                        val pad = if (enableStretch) 40f else 20f
                                        val inside = primaryChange.position.x in -pad..(w + pad) &&
                                            primaryChange.position.y in -pad..(h + pad)
                                        val dx = primaryChange.position.x - pressStartPos.x
                                        val dy = primaryChange.position.y - pressStartPos.y
                                        val movedTooFar = (dx * dx + dy * dy) > touchSlopSqCached * 2.25f
                                        if (!inside || (movedTooFar && !enableStretch)) {
                                            endPress()
                                        } else {
                                            updateTouchFraction(primaryChange.position)
                                            if (enableStretch && !reducedMotionCached) {
                                                updateStretchTarget()
                                            }
                                        }
                                    }
                                }
                            }
                            PointerEventType.Release, PointerEventType.Exit -> {
                                if (isPressed && changes.none { it.pressed }) {
                                    endPress()
                                }
                            }
                        }
                        // 绝对不调用 consume()，确保 clickable / combinedClickable / 滚动手势正常响应
                    }
                }
            } finally {
                if (isPressed) {
                    endPress()
                }
            }
        }
    )

    override fun onReset() {
        resetPressState()
    }

    override fun onDetach() {
        isPressed = false
        activePointerId = PointerId(-1L)
        contextCached = null
    }

    fun resetPressState() {
        isPressed = false
        activePointerId = PointerId(-1L)
        if (isAttached) {
            coroutineScope.launch {
                scaleAnim.snapTo(1f)
                glowAnim.snapTo(0f)
                stretchXAnim.snapTo(0f)
                stretchYAnim.snapTo(0f)
            }
        }
    }

    private fun updateTouchFraction(position: Offset) {
        val w = nodeSize.width
        val h = nodeSize.height
        if (w > 0f && h > 0f) {
            pressFractionX = (position.x / w).coerceIn(0f, 1f)
            pressFractionY = (position.y / h).coerceIn(0f, 1f)
        }
    }

    private fun startPress() {
        reducedMotionCached = !isInspectionCached &&
            (contextCached?.let { ReducedMotionCache.isDisabled(it) } ?: false)
        isPressed = true
        if (!isAttached) return
        if (reducedMotionCached) {
            coroutineScope.launch { scaleAnim.snapTo(1f) }
            if (enableGlow) {
                coroutineScope.launch {
                    glowAnim.animateTo(0.65f, tween(durationMillis = 80))
                }
            }
            return
        }
        coroutineScope.launch {
            scaleAnim.animateTo(
                targetValue = maxScale,
                animationSpec = spring(
                    dampingRatio = 0.65f,
                    stiffness = Spring.StiffnessMedium
                )
            )
        }
        if (enableGlow) {
            coroutineScope.launch {
                glowAnim.animateTo(
                    targetValue = 1f,
                    animationSpec = spring(
                        dampingRatio = 0.85f,
                        stiffness = Spring.StiffnessMedium
                    )
                )
            }
        }
        if (enableStretch) {
            updateStretchTarget()
        }
    }

    private fun updateStretchTarget() {
        if (!isAttached || reducedMotionCached) return
        val maxShiftPx = (nodeSize.minDimension * 0.06f).coerceIn(2f, 8f)
        val targetX = (pressFractionX - 0.5f) * 2f * maxShiftPx
        val targetY = (pressFractionY - 0.5f) * 2f * maxShiftPx
        coroutineScope.launch {
            stretchXAnim.animateTo(
                targetValue = targetX,
                animationSpec = spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMedium)
            )
        }
        coroutineScope.launch {
            stretchYAnim.animateTo(
                targetValue = targetY,
                animationSpec = spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMedium)
            )
        }
    }

    private fun endPress() {
        isPressed = false
        activePointerId = PointerId(-1L)
        if (!isAttached) return
        if (reducedMotionCached) {
            coroutineScope.launch {
                scaleAnim.snapTo(1f)
                stretchXAnim.snapTo(0f)
                stretchYAnim.snapTo(0f)
                glowAnim.animateTo(0f, tween(durationMillis = 110))
            }
            return
        }
        coroutineScope.launch {
            scaleAnim.animateTo(
                targetValue = 1f,
                animationSpec = spring(
                    dampingRatio = 0.58f,
                    stiffness = Spring.StiffnessMedium
                )
            )
        }
        coroutineScope.launch {
            glowAnim.animateTo(
                targetValue = 0f,
                animationSpec = tween(durationMillis = 160)
            )
        }
        if (enableStretch) {
            coroutineScope.launch {
                stretchXAnim.animateTo(
                    targetValue = 0f,
                    animationSpec = spring(dampingRatio = 0.58f, stiffness = Spring.StiffnessMedium)
                )
            }
            coroutineScope.launch {
                stretchYAnim.animateTo(
                    targetValue = 0f,
                    animationSpec = spring(dampingRatio = 0.58f, stiffness = Spring.StiffnessMedium)
                )
            }
        }
    }

    override fun MeasureScope.measure(
        measurable: Measurable,
        constraints: Constraints
    ): MeasureResult {
        val semantic = currentValueOf(LocalKairoSemanticColors)
        isLiquidGlassCached = semantic.isLiquidGlass
        isDarkCached = semantic.isDark
        val slop = currentValueOf(LocalViewConfiguration).touchSlop
        touchSlopSqCached = slop * slop
        contextCached = currentValueOf(LocalContext)
        isInspectionCached = currentValueOf(LocalInspectionMode)
        val placeable = measurable.measure(constraints)
        nodeSize = Size(placeable.width.toFloat(), placeable.height.toFloat())
        if (!enabled || !isLiquidGlassCached) {
            return layout(placeable.width, placeable.height) {
                placeable.place(0, 0)
            }
        }
        return layout(placeable.width, placeable.height) {
            placeable.placeWithLayer(0, 0) {
                val s = scaleAnim.value
                scaleX = s
                scaleY = s
                if (enableStretch && !reducedMotionCached) {
                    translationX = stretchXAnim.value
                    translationY = stretchYAnim.value
                }
            }
        }
    }

    override fun ContentDrawScope.draw() {
        drawContent()
        val semantic = currentValueOf(LocalKairoSemanticColors)
        isLiquidGlassCached = semantic.isLiquidGlass
        isDarkCached = semantic.isDark
        if (!enabled || !semantic.isLiquidGlass || !enableGlow) return
        val glowAlpha = glowAnim.value
        if (glowAlpha <= 0.004f || size.width <= 0f || size.height <= 0f) return

        val glowRadius = (size.minDimension * 0.56f).coerceAtLeast(1f)
        val glowBrush = resolveGlowBrush(glowRadius, semantic.isDark)
        val cx = (0.5f + (pressFractionX - 0.5f) * 0.45f) * size.width
        val cy = (0.5f + (pressFractionY - 0.5f) * 0.45f) * size.height
        clipRect {
            translate(left = cx, top = cy) {
                drawCircle(
                    brush = glowBrush,
                    radius = glowRadius,
                    center = Offset.Zero,
                    alpha = glowAlpha
                )
            }
        }
    }

    private fun resolveGlowBrush(radius: Float, isDark: Boolean): Brush {
        val prev = cachedGlowBrush
        if (prev != null && abs(lastGlowRadius - radius) < 0.5f && lastGlowDark == isDark) {
            return prev
        }
        val colors = if (isDark) {
            listOf(
                Color(0xFFEAF4FF).copy(alpha = 0.28f),
                Color(0xFF7EC8FF).copy(alpha = 0.10f),
                Color.Transparent
            )
        } else {
            listOf(
                Color.White.copy(alpha = 0.44f),
                Color(0xFFB8E6FF).copy(alpha = 0.14f),
                Color.Transparent
            )
        }
        val brush = Brush.radialGradient(
            colors = colors,
            center = Offset.Zero,
            radius = radius
        )
        cachedGlowBrush = brush
        lastGlowRadius = radius
        lastGlowDark = isDark
        return brush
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

internal data class LiquidGlassPillStyle(
    val accentWashColor: Color?,
    val specularTopColor: Color,
    val borderWidthDp: Float,
    val borderTopColor: Color,
    val borderBottomColor: Color,
    val outerHairlineColor: Color?
)

internal fun resolveLiquidGlassPillStyle(
    glass: LiquidGlassTokens,
    selected: Boolean,
    accentTint: Color?
): LiquidGlassPillStyle {
    val accent = accentTint ?: glass.accentColor
    return if (selected) {
        LiquidGlassPillStyle(
            accentWashColor = accent.copy(alpha = if (glass.isDark) 0.22f else 0.14f),
            specularTopColor = glass.cardSpecularTop.copy(
                alpha = glass.cardSpecularTop.alpha * (if (glass.isDark) 0.55f else 0.48f)
            ),
            borderWidthDp = 0.85f,
            borderTopColor = lerp(
                accent,
                Color.White,
                if (glass.isDark) 0.22f else 0.16f
            ).copy(alpha = if (glass.isDark) 0.62f else 0.48f),
            borderBottomColor = accent.copy(alpha = if (glass.isDark) 0.52f else 0.42f),
            outerHairlineColor = null
        )
    } else {
        LiquidGlassPillStyle(
            accentWashColor = null,
            specularTopColor = glass.cardSpecularTop.copy(
                alpha = glass.cardSpecularTop.alpha * (if (glass.isDark) 0.50f else 0.45f)
            ),
            borderWidthDp = 0.75f,
            borderTopColor = glass.rimTopStart.copy(
                alpha = glass.rimTopStart.alpha * (if (glass.isDark) 0.90f else 0.85f)
            ),
            borderBottomColor = glass.rimMid.copy(
                alpha = (glass.rimMid.alpha * 1.15f).coerceAtMost(0.90f)
            ),
            outerHairlineColor = glass.outerHairline
        )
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
    private var cachedStyle: LiquidGlassPillStyle? = null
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
        ensureBrushes(glass)
        val style = cachedStyle!!
        val specularBrush = cachedSpecularBrush!!
        val rimBrush = cachedRimBrush!!
        val strokePx = style.borderWidthDp.dp.toPx()
        val halfStroke = strokePx * 0.5f

        drawRoundRect(color = glass.chipFill, cornerRadius = pillCornerRadius)
        style.accentWashColor?.let { wash ->
            drawRoundRect(color = wash, cornerRadius = pillCornerRadius)
        }
        drawRoundRect(brush = specularBrush, cornerRadius = pillCornerRadius)
        drawContent()
        val outerHairline = style.outerHairlineColor
        if (outerHairline != null) {
            val outerStrokePx = 0.5.dp.toPx()
            val halfOuter = outerStrokePx * 0.5f
            val rimInset = outerStrokePx * 0.55f + halfStroke
            val rimDiameterInset = rimInset * 2f
            if (size.width > rimDiameterInset && size.height > rimDiameterInset) {
                val innerRadius = CornerRadius((radiusPx - rimInset).coerceAtLeast(0f))
                drawRoundRect(
                    brush = rimBrush,
                    topLeft = Offset(rimInset, rimInset),
                    size = Size(size.width - rimDiameterInset, size.height - rimDiameterInset),
                    cornerRadius = innerRadius,
                    style = Stroke(width = strokePx)
                )
            }
            if (size.width > outerStrokePx && size.height > outerStrokePx) {
                val outerRadius = CornerRadius((radiusPx - halfOuter).coerceAtLeast(0f))
                drawRoundRect(
                    color = outerHairline,
                    topLeft = Offset(halfOuter, halfOuter),
                    size = Size(size.width - outerStrokePx, size.height - outerStrokePx),
                    cornerRadius = outerRadius,
                    style = Stroke(width = outerStrokePx)
                )
            }
        } else if (size.width > strokePx && size.height > strokePx) {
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

    private fun ContentDrawScope.ensureBrushes(glass: LiquidGlassTokens) {
        if (cachedStyle != null &&
            cachedSpecularBrush != null &&
            cachedRimBrush != null &&
            lastBrushSize == size &&
            lastBrushGlass === glass &&
            lastBrushSelected == selected &&
            lastBrushAccentTint == accentTint
        ) {
            return
        }
        val style = resolveLiquidGlassPillStyle(
            glass = glass,
            selected = selected,
            accentTint = accentTint
        )
        cachedStyle = style
        cachedSpecularBrush = Brush.verticalGradient(
            0.0f to style.specularTopColor,
            0.52f to Color.Transparent
        )
        cachedRimBrush = Brush.verticalGradient(
            0.0f to style.borderTopColor,
            1.0f to style.borderBottomColor
        )
        lastBrushSize = size
        lastBrushGlass = glass
        lastBrushSelected = selected
        lastBrushAccentTint = accentTint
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
