package com.yubrae.app.capture.screen

import android.view.accessibility.AccessibilityEvent
import com.yubrae.app.data.prefs.AppSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KairoAccessibilityPowerPolicyTest {

    private val selfPkg = "com.yubrae.app.debug"

    @Test
    fun computeEffectiveWatchedPackages_masterDisabled_returnsOnlySelfPackage() {
        val settings = AppSettings(accessibilityCaptureEnabled = false)
        val result = KairoAccessibilityService.computeEffectiveWatchedPackages(
            selfPackageName = selfPkg,
            settings = settings,
            dynamicOcrPackages = setOf("com.example.bank")
        )
        assertEquals(setOf(selfPkg), result)
    }

    @Test
    fun computeEffectiveWatchedPackages_allSubSwitchesDisabled_returnsOnlySelfPackage() {
        val settings = AppSettings(
            accessibilityCaptureEnabled = true,
            accessibilityPaySuccessEnabled = false,
            accessibilityBillDetailEnabled = false,
            accessibilityOrderDetailEnabled = false,
            accessibilityDiagnosticCaptureEnabled = false
        )
        val result = KairoAccessibilityService.computeEffectiveWatchedPackages(
            selfPackageName = selfPkg,
            settings = settings,
            dynamicOcrPackages = setOf("com.example.bank")
        )
        assertEquals(setOf(selfPkg), result)
    }

    @Test
    fun computeEffectiveWatchedPackages_defaultSettings_includesCoreDynamicAndExcludesSelf() {
        val result = KairoAccessibilityService.computeEffectiveWatchedPackages(
            selfPackageName = selfPkg,
            settings = AppSettings(),
            dynamicOcrPackages = setOf("  com.custom.bank.app  ", "", selfPkg, "COM.YUBRAE.APP.DEBUG")
        )
        assertTrue(result.contains("com.tencent.mm"))
        assertTrue(result.contains("com.eg.android.AlipayGphone"))
        assertTrue(result.contains("com.taobao.taobao"))
        assertTrue(result.contains("com.ss.android.ugc.aweme"))
        assertTrue(result.contains("com.custom.bank.app"))
        assertFalse(result.any { it.equals(selfPkg, ignoreCase = true) })
    }

    @Test
    fun computeEffectiveWatchedPackages_orderAndPayDisabled_removesEcommerceRetainsWalletsAndBanks() {
        val settings = AppSettings(
            accessibilityCaptureEnabled = true,
            accessibilityPaySuccessEnabled = false,
            accessibilityBillDetailEnabled = true,
            accessibilityOrderDetailEnabled = false,
            accessibilityDiagnosticCaptureEnabled = false
        )
        val result = KairoAccessibilityService.computeEffectiveWatchedPackages(
            selfPackageName = selfPkg,
            settings = settings,
            dynamicOcrPackages = setOf("com.custom.bank.app", "COM.TAOBAO.TAOBAO")
        )
        assertTrue(result.contains("com.tencent.mm"))
        assertTrue(result.contains("com.eg.android.AlipayGphone"))
        assertTrue(result.contains("com.unionpay"))
        assertTrue(result.contains("cmb.pb"))
        assertTrue(result.contains("com.cmbchina.pb"))
        assertTrue(result.contains("com.custom.bank.app"))
        assertFalse(result.contains("com.taobao.taobao"))
        assertFalse(result.contains("COM.TAOBAO.TAOBAO"))
        assertFalse(result.contains("com.ss.android.ugc.aweme"))
        assertFalse(result.contains("com.xunmeng.pinduoduo"))
        assertFalse(result.contains("com.jingdong.app.mall"))
        assertFalse(result.contains("com.sankuai.meituan"))
        assertFalse(result.contains("me.ele"))
    }

    @Test
    fun shouldDropNonStage1EcommerceEvent_dropsScrollOnDouyinAndTaobao() {
        assertTrue(
            KairoAccessibilityService.shouldDropNonStage1EcommerceEvent(
                packageName = "com.ss.android.ugc.aweme",
                eventType = AccessibilityEvent.TYPE_VIEW_SCROLLED,
                isStage1Active = false,
                isDiagnosticCaptureEnabled = false,
                nowMillis = 10_000L,
                lastContentScanAtMillis = 0L
            )
        )
        assertTrue(
            KairoAccessibilityService.shouldDropNonStage1EcommerceEvent(
                packageName = "com.taobao.taobao",
                eventType = AccessibilityEvent.TYPE_VIEW_SCROLLED,
                isStage1Active = false,
                isDiagnosticCaptureEnabled = false,
                nowMillis = 10_000L,
                lastContentScanAtMillis = 0L
            )
        )
    }

    @Test
    fun shouldDropNonStage1EcommerceEvent_throttlesContentChangedWithin800msAndAllowsAtOrAfter800ms() {
        val lastScan = 10_000L
        assertFalse(
            KairoAccessibilityService.shouldDropNonStage1EcommerceEvent(
                packageName = "com.ss.android.ugc.aweme",
                eventType = AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED,
                isStage1Active = false,
                isDiagnosticCaptureEnabled = false,
                nowMillis = lastScan,
                lastContentScanAtMillis = 0L
            )
        )
        assertTrue(
            KairoAccessibilityService.shouldDropNonStage1EcommerceEvent(
                packageName = "com.ss.android.ugc.aweme",
                eventType = AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED,
                isStage1Active = false,
                isDiagnosticCaptureEnabled = false,
                nowMillis = lastScan + 799L,
                lastContentScanAtMillis = lastScan
            )
        )
        assertTrue(
            KairoAccessibilityService.shouldDropNonStage1EcommerceEvent(
                packageName = "com.taobao.taobao",
                eventType = AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED,
                isStage1Active = false,
                isDiagnosticCaptureEnabled = false,
                nowMillis = lastScan + 150L,
                lastContentScanAtMillis = lastScan
            )
        )
        assertFalse(
            KairoAccessibilityService.shouldDropNonStage1EcommerceEvent(
                packageName = "com.ss.android.ugc.aweme",
                eventType = AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED,
                isStage1Active = false,
                isDiagnosticCaptureEnabled = false,
                nowMillis = lastScan + 800L,
                lastContentScanAtMillis = lastScan
            )
        )
        assertFalse(
            KairoAccessibilityService.shouldDropNonStage1EcommerceEvent(
                packageName = "com.taobao.taobao",
                eventType = AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED,
                isStage1Active = false,
                isDiagnosticCaptureEnabled = false,
                nowMillis = lastScan + 1_200L,
                lastContentScanAtMillis = lastScan
            )
        )
    }

    @Test
    fun shouldDropNonStage1EcommerceEvent_allowsAllWhenStage1ActiveOrDiagnosticEnabled() {
        val lastScan = 10_000L
        assertFalse(
            KairoAccessibilityService.shouldDropNonStage1EcommerceEvent(
                packageName = "com.ss.android.ugc.aweme",
                eventType = AccessibilityEvent.TYPE_VIEW_SCROLLED,
                isStage1Active = true,
                isDiagnosticCaptureEnabled = false,
                nowMillis = lastScan + 100L,
                lastContentScanAtMillis = lastScan
            )
        )
        assertFalse(
            KairoAccessibilityService.shouldDropNonStage1EcommerceEvent(
                packageName = "com.taobao.taobao",
                eventType = AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED,
                isStage1Active = true,
                isDiagnosticCaptureEnabled = false,
                nowMillis = lastScan + 100L,
                lastContentScanAtMillis = lastScan
            )
        )
        assertFalse(
            KairoAccessibilityService.shouldDropNonStage1EcommerceEvent(
                packageName = "com.ss.android.ugc.aweme",
                eventType = AccessibilityEvent.TYPE_VIEW_SCROLLED,
                isStage1Active = false,
                isDiagnosticCaptureEnabled = true,
                nowMillis = lastScan + 100L,
                lastContentScanAtMillis = lastScan
            )
        )
        assertFalse(
            KairoAccessibilityService.shouldDropNonStage1EcommerceEvent(
                packageName = "com.taobao.taobao",
                eventType = AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED,
                isStage1Active = false,
                isDiagnosticCaptureEnabled = true,
                nowMillis = lastScan + 100L,
                lastContentScanAtMillis = lastScan
            )
        )
    }

    @Test
    fun shouldDropNonStage1EcommerceEvent_neverDropsWalletsOrWindowStateChanged() {
        val lastScan = 10_000L
        assertFalse(
            KairoAccessibilityService.shouldDropNonStage1EcommerceEvent(
                packageName = "com.tencent.mm",
                eventType = AccessibilityEvent.TYPE_VIEW_SCROLLED,
                isStage1Active = false,
                isDiagnosticCaptureEnabled = false,
                nowMillis = lastScan + 100L,
                lastContentScanAtMillis = lastScan
            )
        )
        assertFalse(
            KairoAccessibilityService.shouldDropNonStage1EcommerceEvent(
                packageName = "com.eg.android.AlipayGphone",
                eventType = AccessibilityEvent.TYPE_VIEW_SCROLLED,
                isStage1Active = false,
                isDiagnosticCaptureEnabled = false,
                nowMillis = lastScan + 100L,
                lastContentScanAtMillis = lastScan
            )
        )
        assertFalse(
            KairoAccessibilityService.shouldDropNonStage1EcommerceEvent(
                packageName = "com.ss.android.ugc.aweme",
                eventType = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED,
                isStage1Active = false,
                isDiagnosticCaptureEnabled = false,
                nowMillis = lastScan + 100L,
                lastContentScanAtMillis = lastScan
            )
        )
        assertFalse(
            KairoAccessibilityService.shouldDropNonStage1EcommerceEvent(
                packageName = "com.taobao.taobao",
                eventType = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED,
                isStage1Active = false,
                isDiagnosticCaptureEnabled = false,
                nowMillis = lastScan + 100L,
                lastContentScanAtMillis = lastScan
            )
        )
    }
}
