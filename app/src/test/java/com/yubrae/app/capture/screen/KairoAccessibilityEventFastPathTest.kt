package com.yubrae.app.capture.screen

import com.yubrae.app.core.model.MoneyAmount
import com.yubrae.app.data.db.TransactionType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

class KairoAccessibilityEventFastPathTest {

    @Test
    fun extractsStrongPaySuccessFromEventTextsAndContentDescription() {
        assertEquals(
            listOf("付款成功"),
            KairoAccessibilityService.extractStrongPaySuccessEventTexts(
                eventTexts = listOf("付款成功"),
                contentDescription = null
            )
        )

        assertEquals(
            listOf("支付成功", "淘宝闪购"),
            KairoAccessibilityService.extractStrongPaySuccessEventTexts(
                eventTexts = listOf("支付成功", "淘宝闪购"),
                contentDescription = null
            )
        )

        assertEquals(
            listOf("付款成功"),
            KairoAccessibilityService.extractStrongPaySuccessEventTexts(
                eventTexts = emptyList(),
                contentDescription = "付款成功"
            )
        )

        assertEquals(
            listOf("支付已完成", "交易成功"),
            KairoAccessibilityService.extractStrongPaySuccessEventTexts(
                eventTexts = listOf("  支付已完成  ", "", "支付已完成"),
                contentDescription = "交易成功\n支付已完成"
            )
        )
    }

    @Test
    fun blocksFingerprintPromptFailureQuestionsAndBlackboxNoise() {
        assertTrue(
            KairoAccessibilityService.extractStrongPaySuccessEventTexts(
                eventTexts = listOf("正在校验指纹...", "取消", "使用密码"),
                contentDescription = null
            ).isEmpty()
        )

        assertTrue(
            KairoAccessibilityService.extractStrongPaySuccessEventTexts(
                eventTexts = listOf("支付失败"),
                contentDescription = null
            ).isEmpty()
        )

        assertTrue(
            KairoAccessibilityService.extractStrongPaySuccessEventTexts(
                eventTexts = listOf("付款成功？如何查看"),
                contentDescription = null
            ).isEmpty()
        )

        assertTrue(
            KairoAccessibilityService.extractStrongPaySuccessEventTexts(
                eventTexts = listOf("返回", "更多_细11 按钮", "ꁭ", "11"),
                contentDescription = null
            ).isEmpty()
        )
    }

    @Test
    fun blocksMixedSuccessWithAnyForbiddenMarkerAcrossFields() {
        val blockedCases = listOf(
            listOf("付款成功") to "取消",
            listOf("付款成功", "待付款") to null,
            listOf("支付成功", "未支付") to null,
            listOf("付款成功", "付款失败") to null,
            listOf("交易成功", "已取消") to null,
            listOf("支付成功", "请重试") to null,
            listOf("验证指纹", "付款成功") to null,
            listOf("付款成功?") to null,
            listOf("支付成功", "怎么查看账单") to null,
            listOf("交易成功", "未完成") to null,
            emptyList<String>() to "   "
        )
        for ((texts, desc) in blockedCases) {
            assertTrue(
                "Expected empty list for texts=$texts desc=$desc",
                KairoAccessibilityService.extractStrongPaySuccessEventTexts(texts, desc).isEmpty()
            )
        }
    }

    @Test
    fun fastPathTextsFeedIntoCheckoutSessionTrackerCompletionSignal() {
        val parser = ScreenBillParser(zoneId = ZoneId.of("Asia/Shanghai"))
        val tracker = CheckoutSessionTracker()
        val baseTime = 1_732_810_000_000L

        val stage0 = ScreenSnapshot(
            packageName = "com.taobao.taobao",
            className = "com.taobao.order.ConfirmOrderActivity",
            texts = listOf("淘宝闪购", "确认订单", "书亦烧仙草(蔡家店) >", "实付 ¥15.09", "提交订单"),
            capturedAtMillis = baseTime
        )
        val stage1 = ScreenSnapshot(
            packageName = "com.taobao.taobao",
            className = "com.alipay.android.msp.ui.views.MspContainerActivity",
            texts = listOf("付款详情", "¥15.09", "淘宝闪购", "付款方式", "网商银行储蓄卡(6978)", "确认付款"),
            capturedAtMillis = baseTime + 2_000L
        )
        tracker.recordCheckout(parser.extractPendingCheckout(stage0)!!)
        tracker.recordCheckout(parser.extractPendingCheckout(stage1)!!)

        val fastTexts = KairoAccessibilityService.extractStrongPaySuccessEventTexts(
            eventTexts = listOf("付款成功", "淘宝闪购"),
            contentDescription = null
        )
        assertEquals(listOf("付款成功", "淘宝闪购"), fastTexts)

        val fastSnap = ScreenSnapshot(
            packageName = "com.eg.android.AlipayGphone",
            className = "com.alipay.android.msp.ui.views.MspContainerActivity",
            texts = fastTexts,
            capturedAtMillis = baseTime + 3_200L
        )
        val signal = parser.detectCheckoutCompletionSignal(fastSnap)
        assertNotNull(signal)

        val outcome = tracker.consumeIfConfirmed(fastSnap, signal!!, parser)
        assertNotNull(outcome)
        assertEquals(ScreenPageKind.PAY_SUCCESS, outcome!!.pageKind)
        assertEquals(TransactionType.EXPENSE, outcome.draft?.type)
        assertEquals(MoneyAmount.parseToMicros("15.09"), outcome.draft?.origAmountMicros)
        assertFalse(tracker.hasActivePendingCheckout(baseTime + 3_300L))
    }

    @Test
    fun watchesQqAndTimPackagesAndFiltersNoisyChatWindowsWhileAllowingWalletAndFragmentHosts() {
        val qqPackages = listOf("com.tencent.mobileqq", "com.tencent.tim")
        val watchedExact = ScreenBillParser.watchedExactPackages()

        val blockedClasses = listOf(
            "com.tencent.mobileqq.activity.SplashActivity",
            "com.tencent.mobileqq.activity.ChatActivity",
            "com.tencent.qqnt.aio.activity.AIOActivity",
            "com.qzone.reborn.feedx.activity.QZoneActivity",
            "com.tencent.mobileqq.guild.mainframe.GuildActivity",
            "com.tencent.mobileqq.activity.FriendProfileActivity",
            "com.tencent.mobileqq.search.SearchActivity"
        )
        val allowedClasses = listOf(
            "com.tencent.mobileqq.qwallet.QWalletActivity",
            "com.tencent.mobileqq.activity.QPublicFragmentActivity",
            "com.tencent.mobileqq.activity.QPublicTransFragmentActivity",
            "com.tencent.mobileqq.qwallet.hb.detail.HbDetailActivity",
            "com.tencent.mobileqq.activity.QQBrowserActivity",
            "android.app.Dialog",
            ""
        )

        for (pkg in qqPackages) {
            assertTrue("Expected $pkg in watchedExactPackages", pkg in watchedExact)
            assertTrue("Expected isWatchedPackage=true for $pkg", ScreenBillParser.isWatchedPackage(pkg))
            for (cls in blockedClasses) {
                assertTrue(
                    "Expected blocked window for pkg=$pkg cls=$cls",
                    ScreenBillParser.isBlockedChatOrFeedWindow(pkg, cls)
                )
            }
            for (cls in allowedClasses) {
                assertFalse(
                    "Expected allowed window for pkg=$pkg cls=$cls",
                    ScreenBillParser.isBlockedChatOrFeedWindow(pkg, cls)
                )
            }
        }
    }

    @Test
    fun resolvesWeChatPayOverlayDialogsWithoutStickingToBlockedChatWindowClass() {
        val wechatPkg = "com.tencent.mm"
        val launcherCls = "com.tencent.mm.ui.LauncherUI"
        val chattingCls = "com.tencent.mm.ui.chatting.ChattingUI"
        val orderInfoCls = "com.tencent.mm.plugin.wallet_core.ui.WalletOrderInfoNewUI"

        // 1. 微信 Kinda / Wallet 支付弹窗覆盖在聊天窗口上时，直接切换为该安全支付弹窗类名（不再停留在 LauncherUI/ChattingUI）
        val kindaDialog = "com.tencent.kinda.framework.widget.base.KindaPayDialog"
        assertEquals(
            kindaDialog,
            KairoAccessibilityService.resolveNextTrackedWindowClass(
                packageName = wechatPkg,
                currentTrackedClass = chattingCls,
                eventClassName = kindaDialog,
                windowChanged = false,
                isFullScreen = false
            )
        )
        assertFalse(ScreenBillParser.isBlockedChatOrFeedWindow(wechatPkg, kindaDialog))

        // 2. 微信全屏通用 Dialog 覆盖在被屏蔽的聊天窗口上时清空旧聊天类名，避免锁死后续事件
        assertEquals(
            "",
            KairoAccessibilityService.resolveNextTrackedWindowClass(
                packageName = wechatPkg,
                currentTrackedClass = launcherCls,
                eventClassName = "android.app.Dialog",
                windowChanged = false,
                isFullScreen = true
            )
        )

        // 3. 聊天窗口上的普通非全屏菜单/小弹窗继续保持原聊天类名拦截，避免额外扫描
        assertEquals(
            chattingCls,
            KairoAccessibilityService.resolveNextTrackedWindowClass(
                packageName = wechatPkg,
                currentTrackedClass = chattingCls,
                eventClassName = "com.tencent.mm.ui.widget.dialog.MMAlertDialog",
                windowChanged = false,
                isFullScreen = false
            )
        )

        // 4. 支付结果页上的普通小弹窗继续保留原支付页 Activity 类名
        assertEquals(
            orderInfoCls,
            KairoAccessibilityService.resolveNextTrackedWindowClass(
                packageName = wechatPkg,
                currentTrackedClass = orderInfoCls,
                eventClassName = "android.app.AlertDialog",
                windowChanged = false,
                isFullScreen = false
            )
        )
    }

    @Test
    fun blocksBackgroundAltWindowFromPromotingOverForegroundStage1Cashier() {
        val altScores = listOf(
            KairoAccessibilityService.SCORE_CLASSIFIED_PAGE,
            KairoAccessibilityService.SCORE_COMPLETION_SIGNAL,
            KairoAccessibilityService.SCORE_CASHIER_STAGE1,
            KairoAccessibilityService.SCORE_CHECKOUT_STAGE0,
            KairoAccessibilityService.SCORE_UNPAID_OR_FAILED,
            KairoAccessibilityService.SCORE_DIAGNOSTIC_CUE,
            KairoAccessibilityService.SCORE_FALLBACK_WATCHED
        )
        for (altScore in altScores) {
            assertFalse(
                "Expected altScore=$altScore to be blocked when primary is SCORE_CASHIER_STAGE1",
                KairoAccessibilityService.shouldAllowAltWindowToPromoteOverPrimary(
                    primaryScore = KairoAccessibilityService.SCORE_CASHIER_STAGE1,
                    altScore = altScore
                )
            )
        }
    }

    @Test
    fun allowsHigherScoredAltWindowWhenPrimaryIsNotStage1Cashier() {
        val nonStage1PrimaryScores = listOf<Int?>(
            null,
            KairoAccessibilityService.SCORE_FALLBACK_WATCHED,
            KairoAccessibilityService.SCORE_DIAGNOSTIC_CUE,
            KairoAccessibilityService.SCORE_CHECKOUT_STAGE0
        )
        val higherAltScores = listOf(
            KairoAccessibilityService.SCORE_CASHIER_STAGE1,
            KairoAccessibilityService.SCORE_COMPLETION_SIGNAL,
            KairoAccessibilityService.SCORE_CLASSIFIED_PAGE
        )
        for (primaryScore in nonStage1PrimaryScores) {
            for (altScore in higherAltScores) {
                assertTrue(
                    "Expected altScore=$altScore to be allowed over primaryScore=$primaryScore",
                    KairoAccessibilityService.shouldAllowAltWindowToPromoteOverPrimary(
                        primaryScore = primaryScore,
                        altScore = altScore
                    )
                )
            }
        }

        // 无主窗候选时允许任意受监控备选窗口成为候选；主窗已有更高或同等分数时不允许低/同分备选窗口覆盖
        assertTrue(
            KairoAccessibilityService.shouldAllowAltWindowToPromoteOverPrimary(
                primaryScore = null,
                altScore = KairoAccessibilityService.SCORE_FALLBACK_WATCHED
            )
        )
        assertFalse(
            KairoAccessibilityService.shouldAllowAltWindowToPromoteOverPrimary(
                primaryScore = KairoAccessibilityService.SCORE_CHECKOUT_STAGE0,
                altScore = KairoAccessibilityService.SCORE_CHECKOUT_STAGE0
            )
        )
        assertFalse(
            KairoAccessibilityService.shouldAllowAltWindowToPromoteOverPrimary(
                primaryScore = KairoAccessibilityService.SCORE_CHECKOUT_STAGE0,
                altScore = KairoAccessibilityService.SCORE_DIAGNOSTIC_CUE
            )
        )
    }
}
