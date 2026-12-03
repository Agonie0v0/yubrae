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

    @Test
    fun computeEffectiveWatchedPackages_includesNewPlatformsAndSpdbDualPackages() {
        val allEnabled = KairoAccessibilityService.computeEffectiveWatchedPackages(
            selfPackageName = selfPkg,
            settings = AppSettings(),
            dynamicOcrPackages = emptySet()
        )
        assertTrue(allEnabled.contains("cn.com.spdb.mobilebank.per"))
        assertTrue(allEnabled.contains("com.spdb.mobilebank.per"))
        assertTrue(allEnabled.contains("com.cmbchina.ccd.pluto.cmbActivity"))
        assertTrue(allEnabled.contains("com.ss.android.ugc.aweme.lite"))
        assertTrue(allEnabled.contains("com.taobao.idlefish"))
        assertTrue(allEnabled.contains("com.dianping.v1"))

        val billDetailOnly = KairoAccessibilityService.computeEffectiveWatchedPackages(
            selfPackageName = selfPkg,
            settings = AppSettings(
                accessibilityCaptureEnabled = true,
                accessibilityPaySuccessEnabled = false,
                accessibilityBillDetailEnabled = true,
                accessibilityOrderDetailEnabled = false,
                accessibilityDiagnosticCaptureEnabled = false
            ),
            dynamicOcrPackages = emptySet()
        )
        assertTrue(billDetailOnly.contains("cn.com.spdb.mobilebank.per"))
        assertTrue(billDetailOnly.contains("com.spdb.mobilebank.per"))
        assertTrue(billDetailOnly.contains("com.cmbchina.ccd.pluto.cmbActivity"))
        assertFalse(billDetailOnly.contains("com.ss.android.ugc.aweme.lite"))
        assertFalse(billDetailOnly.contains("com.taobao.idlefish"))
        assertFalse(billDetailOnly.contains("com.dianping.v1"))
    }

    @Test
    fun activeTrackingIdleResetPolicy_resetsOnQuietWindowExpiryOrPackageSwitch() {
        val base = 100_000L
        val idleMs = KairoAccessibilityService.ACTIVE_WINDOW_IDLE_RESET_MS

        assertFalse(KairoAccessibilityService.isActiveTrackingStale(0L, base))
        assertFalse(KairoAccessibilityService.isActiveTrackingStale(base, base + idleMs - 1L))
        assertTrue(KairoAccessibilityService.isActiveTrackingStale(base, base + idleMs))
        assertTrue(KairoAccessibilityService.isActiveTrackingStale(base, base + idleMs + 30_000L))

        // 尚无历史活跃窗口时不触发复位
        assertFalse(
            KairoAccessibilityService.shouldResetActiveWindowOnEvent(
                lastWatchedEventAtMillis = base,
                nowMillis = base + idleMs + 5_000L,
                lastWindowPackage = "",
                currentPackage = "com.tencent.mm"
            )
        )
        // 同包名在静默窗口内持续活跃 -> 不复位
        assertFalse(
            KairoAccessibilityService.shouldResetActiveWindowOnEvent(
                lastWatchedEventAtMillis = base,
                nowMillis = base + idleMs - 1_000L,
                lastWindowPackage = "com.tencent.mm",
                currentPackage = "com.tencent.mm"
            )
        )
        // 同包名跨越静默窗口（例如期间退回桌面或本 App 被 packageNames 过滤未收到离场事件）-> 自动复位
        assertTrue(
            KairoAccessibilityService.shouldResetActiveWindowOnEvent(
                lastWatchedEventAtMillis = base,
                nowMillis = base + idleMs,
                lastWindowPackage = "com.tencent.mm",
                currentPackage = "com.tencent.mm"
            )
        )
        // 切换至另一白名单包名 -> 立即复位旧包追踪
        assertTrue(
            KairoAccessibilityService.shouldResetActiveWindowOnEvent(
                lastWatchedEventAtMillis = base,
                nowMillis = base + 500L,
                lastWindowPackage = "com.tencent.mm",
                currentPackage = "com.eg.android.AlipayGphone"
            )
        )
    }
}
