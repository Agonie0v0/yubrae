package com.yubrae.app.capture

import android.app.Notification
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.yubrae.app.AppContainer
import com.yubrae.app.capture.screen.CheckoutNotificationConfirmHelper
import com.yubrae.app.capture.screen.ScreenBillParser
import com.yubrae.app.capture.screen.ScreenPageKind
import com.yubrae.app.capture.screen.ScreenParseOutcome
import com.yubrae.app.capture.screen.ScreenSnapshot
import com.yubrae.app.core.contract.CaptureInput
import com.yubrae.app.data.db.AliasMatchType
import com.yubrae.app.data.db.CaptureChannel
import com.yubrae.app.data.prefs.AppSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * 通知栏自动记账监听服务：
 * 监听微信、支付宝、云闪付、主流中资/外资银行、Wise/Revolut/PayPal/Play Store 等动账通知，
 * 并在 Stage 1 收银台激活期内支持电商/外卖常驻实时通知与澎湃超级岛履约确认；
 * 过滤自身包名、非候选常驻通知、摘要通知及微信群聊/普通聊天通知。
 */
class KairoNotificationListenerService : NotificationListenerService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val screenBillParser = ScreenBillParser()
    private val localRuleParser = LocalRuleParser()
    private val recentDispatchCache = ConcurrentHashMap<String, Long>()
    private val recentStage1DiagCache = ConcurrentHashMap<String, Long>()

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        val pkg = sbn.packageName ?: return
        if (pkg == packageName || pkg in IGNORED_SYSTEM_PACKAGES) return

        val notification = sbn.notification ?: return
        if ((notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return

        val isOngoing = (notification.flags and Notification.FLAG_ONGOING_EVENT) != 0
        val isStage1CandidatePkg = pkg.lowercase(Locale.ROOT) in CheckoutNotificationConfirmHelper.STAGE1_FULFILLMENT_PACKAGES
        if (isOngoing && !isStage1CandidatePkg) return

        val extras = notification.extras ?: Bundle.EMPTY
        val title = readCharSeq(extras, Notification.EXTRA_TITLE)
        val body = extractNotificationContent(extras)
        val focusParam = readCharSeq(extras, KEY_MIUI_FOCUS_PARAM)
        val focusTexts = CheckoutNotificationConfirmHelper.extractHyperOsFocusTexts(focusParam)
        if (title.isBlank() && body.isBlank() && focusTexts.isEmpty()) return

        if (pkg == PKG_WECHAT && !isLikelyWeChatPayment(title, body, extras)) {
            return
        }

        val timestamp = sbn.postTime.takeIf { it > 0L } ?: System.currentTimeMillis()
        val dedupKey = "$pkg|$title|$body|${focusParam.hashCode()}"
        if (!tryAcquireCooldownSlot(recentDispatchCache, dedupKey, timestamp, SAME_POST_DEBOUNCE_MS)) {
            return
        }

        val extraKeys = if (isStage1CandidatePkg) {
            extras.keySet().orEmpty().toList()
        } else {
            emptyList()
        }

        serviceScope.launch {
            val container = CaptureRuntimeHelper.containerOrNull(applicationContext) ?: return@launch
            val settings = runSuspendCatching { container.settingsStore.getSnapshot() }.getOrNull()
            if (settings != null && !settings.notificationCaptureEnabled) return@launch

            if (isStage1CandidatePkg) {
                val handled = handleStage1CandidateNotification(
                    pkg = pkg,
                    isOngoing = isOngoing,
                    title = title,
                    body = body,
                    focusTexts = focusTexts,
                    extraKeys = extraKeys,
                    timestamp = timestamp,
                    container = container,
                    settings = settings
                )
                if (handled) return@launch
            }

            if (isOngoing) return@launch

            val isSmsNotifPkg = SmsNotificationFilter.isSmsNotificationPackage(pkg)
            if (isSmsNotifPkg) {
                if (settings != null && !settings.smsCaptureEnabled) return@launch
                if (!SmsNotificationFilter.isLikelyFinancialSmsNotification(title, body, localRuleParser)) {
                    return@launch
                }
                val engine = container.captureEngine ?: return@launch
                engine.handleIncomingCapture(
                    input = CaptureInput(
                        channel = CaptureChannel.NOTIFICATION,
                        sourcePackage = pkg,
                        title = title,
                        content = body,
                        timestamp = timestamp
                    ),
                    showFloatingPrompt = true
                )
                return@launch
            }

            if (!isPackageWatched(pkg, container)) return@launch

            val engine = container.captureEngine ?: return@launch
            engine.handleIncomingCapture(
                input = CaptureInput(
                    channel = CaptureChannel.NOTIFICATION,
                    sourcePackage = pkg,
                    title = title,
                    content = body,
                    timestamp = timestamp
                ),
                showFloatingPrompt = true
            )
        }
    }

    private suspend fun handleStage1CandidateNotification(
        pkg: String,
        isOngoing: Boolean,
        title: String,
        body: String,
        focusTexts: List<String>,
        extraKeys: List<String>,
        timestamp: Long,
        container: AppContainer,
        settings: AppSettings?
    ): Boolean {
        val tracker = container.checkoutSessionTracker
        val pending = tracker.peekActivePendingCheckout(timestamp) ?: return false
        if (!CheckoutNotificationConfirmHelper.isEligibleStage1FulfillmentPackage(pkg, pending)) {
            return false
        }
        if (settings?.accessibilityCaptureEnabled == false) {
            return false
        }

        val orchestrator = container.captureEngine as? CaptureOrchestrator
        val confirmSnapshot = CheckoutNotificationConfirmHelper.buildFulfillmentConfirmationSnapshot(
            pkg = pkg,
            title = title,
            content = body,
            focusTexts = focusTexts,
            timestampMillis = timestamp
        )
        val signal = confirmSnapshot?.let {
            CheckoutNotificationConfirmHelper.resolveNotificationCompletionSignal(it, screenBillParser)
        }
        if (confirmSnapshot == null || signal == null) {
            if (orchestrator != null && tryAcquireCooldownSlot(recentStage1DiagCache, pkg, timestamp, STAGE1_DIAG_COOLDOWN_MS)) {
                val diagSummary = CheckoutNotificationConfirmHelper.buildCompactNotificationDiagSummary(
                    pkg = pkg,
                    isOngoing = isOngoing,
                    title = title,
                    content = body,
                    focusTexts = focusTexts,
                    extraKeys = extraKeys
                )
                val diagSnapshot = ScreenSnapshot(
                    packageName = pkg,
                    className = "NotificationFulfillment",
                    texts = buildList {
                        if (title.isNotBlank()) add(title)
                        if (body.isNotBlank()) add(body)
                        addAll(focusTexts)
                    }.distinct(),
                    capturedAtMillis = timestamp
                )
                val diagOutcome = ScreenParseOutcome(
                    pageKind = ScreenPageKind.UNKNOWN,
                    draft = null,
                    summaryText = diagSummary,
                    shouldFallbackToLlm = false,
                    ignoredReason = "[diag-notif] Stage1激活期电商通知未命中履约确认词 | $diagSummary"
                )
                orchestrator.handleScreenCapture(diagSnapshot, diagOutcome)
            }
            return false
        }

        if (!isPageKindEnabled(signal.pageKind, settings) || orchestrator == null) {
            return false
        }

        val db = container.database
        val allAccounts = runSuspendCatching { db.accountDao().getAll() }.getOrDefault(emptyList())
        val activeAccounts = allAccounts.filter { !it.archived }.ifEmpty { allAccounts }
        val aliases = runSuspendCatching { db.accountAliasDao().getEnabled() }.getOrDefault(emptyList())
        val categories = runSuspendCatching { db.categoryDao().getAll() }.getOrDefault(emptyList())

        val outcome = tracker.consumeIfConfirmed(
            snapshot = confirmSnapshot,
            signal = signal,
            parser = screenBillParser,
            aliases = aliases,
            accounts = activeAccounts,
            categories = categories
        ) ?: return false

        orchestrator.handleScreenCapture(confirmSnapshot, outcome)
        return true
    }

    private fun isPageKindEnabled(pageKind: ScreenPageKind, settings: AppSettings?): Boolean {
        if (settings == null) return true
        return when (pageKind) {
            ScreenPageKind.PAY_SUCCESS -> settings.accessibilityPaySuccessEnabled
            ScreenPageKind.ORDER_DETAIL -> settings.accessibilityOrderDetailEnabled
            ScreenPageKind.BILL_DETAIL -> settings.accessibilityBillDetailEnabled
            ScreenPageKind.UNKNOWN -> true
        }
    }

    private suspend inline fun <T> runSuspendCatching(block: suspend () -> T): Result<T> =
        try {
            Result.success(block())
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Result.failure(t)
        }

    private suspend fun isPackageWatched(
        pkg: String,
        container: com.yubrae.app.AppContainer
    ): Boolean {
        if (pkg in DEFAULT_WATCHED_PACKAGES) return true
        val dynamicNoticePackages = runCatching {
            container.cloudRuleRepository.currentWatchedNoticePackages()
        }.getOrDefault(emptySet())
        if (pkg in dynamicNoticePackages || dynamicNoticePackages.any { it.equals(pkg, ignoreCase = true) }) {
            return true
        }
        val db = container.database
        val hasAlias = runCatching {
            db.accountAliasDao().getEnabled().any {
                it.matchType.equals(AliasMatchType.PACKAGE, ignoreCase = true) &&
                    it.pattern.trim().equals(pkg, ignoreCase = true)
            }
        }.getOrDefault(false)
        if (hasAlias) return true

        return runCatching {
            db.parseRuleDao().getEnabled().any { rule ->
                rule.sourcePackage != "*" &&
                    rule.sourcePackage.split(",").any { it.trim().equals(pkg, ignoreCase = true) }
            }
        }.getOrDefault(false)
    }

    private fun extractNotificationContent(extras: Bundle): String {
        val bigText = readCharSeq(extras, Notification.EXTRA_BIG_TEXT)
        val text = readCharSeq(extras, Notification.EXTRA_TEXT)
        val subText = readCharSeq(extras, Notification.EXTRA_SUB_TEXT)
        val lines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
            ?.mapNotNull { it?.toString()?.trim()?.takeIf { line -> line.isNotEmpty() } }
            .orEmpty()

        val primary = when {
            bigText.isNotBlank() -> bigText
            lines.isNotEmpty() -> lines.joinToString("\n")
            else -> text
        }
        return if (subText.isNotBlank() && !primary.contains(subText)) {
            "$primary $subText".trim()
        } else {
            primary.trim()
        }
    }

    private fun isLikelyWeChatPayment(title: String, content: String, extras: Bundle): Boolean {
        if (extras.getBoolean("android.isGroupConversation", false)) return false

        val normalizedTitle = title.trim()
        val combined = "$normalizedTitle\n$content"
        if (WECHAT_GROUP_PREFIX_REGEX.containsMatchIn(content.trim())) return false

        if (WECHAT_PAYMENT_TITLES.any { normalizedTitle.contains(it) }) {
            return true
        }
        return WECHAT_PAYMENT_CONTENT_CUES.any { combined.contains(it) }
    }

    private fun readCharSeq(extras: Bundle, key: String): String =
        extras.getCharSequence(key)?.toString()?.trim().orEmpty()

    private fun tryAcquireCooldownSlot(
        cache: ConcurrentHashMap<String, Long>,
        key: String,
        nowMillis: Long,
        cooldownMs: Long
    ): Boolean {
        var acquired = false
        cache.compute(key) { _, prev ->
            if (prev == null || nowMillis - prev >= cooldownMs) {
                acquired = true
                nowMillis
            } else {
                prev
            }
        }
        if (acquired) {
            pruneTimestampCache(cache, nowMillis, cooldownMs * 4)
        }
        return acquired
    }

    private fun pruneTimestampCache(
        cache: ConcurrentHashMap<String, Long>,
        nowMillis: Long,
        maxAgeMs: Long
    ) {
        if (cache.size <= 64) return
        val iterator = cache.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            if (nowMillis - entry.value > maxAgeMs) {
                iterator.remove()
            }
        }
    }

    companion object {
        private const val PKG_WECHAT = "com.tencent.mm"
        private const val PKG_ALIPAY = "com.eg.android.AlipayGphone"
        private const val KEY_MIUI_FOCUS_PARAM = "miui.focus.param"
        private const val SAME_POST_DEBOUNCE_MS = 3_000L
        private const val STAGE1_DIAG_COOLDOWN_MS = 5_000L

        private val WECHAT_GROUP_PREFIX_REGEX = Regex("^\\[\\d+条\\]")

        private val WECHAT_PAYMENT_TITLES = setOf(
            "微信支付", "微信收款", "微信收款助手", "微信收款商业版", "微信转账", "服务通知", "零钱通", "退款发起通知"
        )

        private val WECHAT_PAYMENT_CONTENT_CUES = listOf(
            "微信支付", "付款", "支付成功", "收款", "已存入零钱", "二维码收款", "赞赏码", "扣款成功", "已扣费", "退款金额"
        )

        private val IGNORED_SYSTEM_PACKAGES = setOf(
            "android",
            "com.android.systemui",
            "com.android.providers.downloads"
        )

        val DEFAULT_WATCHED_PACKAGES = setOf(
            // 国民钱包与支付平台
            PKG_WECHAT,
            PKG_ALIPAY,
            "com.unionpay",
            "com.jd.jrapp",
            "com.sankuai.meituan",
            // 手机钱包与 NFC 交通卡服务
            "com.miui.tsmclient",
            "com.mipay.wallet",
            "com.xiaomi.pass",
            "com.huawei.wallet",
            "com.hihonor.wallet",
            "com.finshell.wallet",
            "com.coloros.wallet",
            "com.vivo.wallet",
            "com.samsung.android.spay",
            "com.bmac.nfc",
            "com.sptcc.shanghai",
            "com.lingnan.pass",
            "com.cqrcb.cqpass",
            // 主流中资银行
            "com.icbc",
            "com.icbc.androidclient",
            "com.chinamworld.main",
            "com.ccb.longzhifu",
            "com.android.bankabc",
            "com.chinamworld.bocmbci",
            "com.boc.bocsoft.mobilebanking",
            "cmb.pb",
            "com.cmbchina.ccd.pluto.cmbActivity",
            "com.bankcomm.Bankcomm",
            "com.yitong.mbank.psbc",
            "com.ecitic.bank.mobile",
            "com.spdb.mobilebank.per",
            "com.cib.cibmb",
            "cn.com.cmbc.newmbank",
            "com.cebbank.mobile.cemb",
            "com.pingan.paces.ccms",
            "com.cgbchina.xpt",
            "com.hxb.mobile.client",
            "com.webank.wemoney",
            "com.mybank.android.phone",
            // 境外银行、跨境钱包与数字商店
            "com.transferwise.android",
            "com.revolut.revolut",
            "com.paypal.android.p2pmobile",
            "com.android.vending",
            "com.google.android.apps.walletnfcrel",
            "com.hsbc.hsbcchina",
            "uk.co.hsbc.hsbcukmobilebanking",
            "com.hk.hsbc.mobile",
            "com.citi.citimobile",
            "com.chase.sig.android",
            "co.uk.getmondo",
            "de.number26.android",
            "hk.alipay.wallet",
            "com.octopuscards.nfc_reader",
            "com.starlingbank.android"
        )
    }
}
