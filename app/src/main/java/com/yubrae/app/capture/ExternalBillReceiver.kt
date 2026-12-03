package com.yubrae.app.capture

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.yubrae.app.core.contract.IntentConstants
import com.yubrae.app.data.db.CaptureChannel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 外部自动记账协议广播接收器（兼容 AutoAccounting / 钱迹字段 / Tasker / 快捷指令）：
 * 监听 IntentConstants.ACTION_ADD_RECORD，支持 money/amount, type, category/catename,
 * account/accountName/toAccount, merchant/shopName, shopItem, remark/note, tags,
 * orderNo, fee, discount, time, currency, showPrompt 等参数。
 */
class ExternalBillReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent == null || intent.action != IntentConstants.ACTION_ADD_RECORD) return
        val params = ExternalBillProtocolParser.fromIntent(intent) ?: return
        val sourcePackage = resolveBroadcastSourcePackage(intent)

        val appContext = context.applicationContext
        val pendingResult = goAsync()

        receiverScope.launch {
            try {
                withTimeoutOrNull(8_000L) {
                    val orchestrator = CaptureRuntimeHelper.orchestratorOrNull(appContext)
                        ?: return@withTimeoutOrNull
                    orchestrator.handleExternalBillRecord(
                        channel = CaptureChannel.AUTO_ACCOUNTING,
                        sourcePackage = sourcePackage,
                        type = params.type,
                        origAmountMicros = params.origAmountMicros,
                        origCurrency = params.currency,
                        accountNameOrHint = params.accountNameOrHint,
                        categoryName = params.categoryName,
                        merchant = params.merchant,
                        note = params.note,
                        timestamp = params.timestamp,
                        showFloatingPrompt = params.showFloatingPrompt,
                        tags = params.tags,
                        shopItem = params.shopItem,
                        toAccountNameOrHint = params.toAccountName,
                        externalOrderNo = params.externalOrderNo,
                        feeMicros = params.feeMicros,
                        discountMicros = params.discountMicros,
                        sourceBadge = SOURCE_BADGE_BROADCAST
                    )
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        internal const val SOURCE_BADGE_BROADCAST = "外部广播"
        private val receiverScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        /**
         * Android 8+ 显式广播的 `intent.`package`` 指向目标接收方（本应用包名）而非发送方，
         * 因此优先读取可选溯源 extra（source / sourcePackage / fromApp），缺省回退 "broadcast"。
         */
        internal fun resolveBroadcastSourcePackage(intent: Intent): String {
            return resolveBroadcastSourcePackage(
                source = runCatching { intent.getStringExtra("source") }.getOrNull(),
                sourcePackage = runCatching { intent.getStringExtra("sourcePackage") }.getOrNull(),
                fromApp = runCatching { intent.getStringExtra("fromApp") }.getOrNull()
            )
        }

        internal fun resolveBroadcastSourcePackage(
            source: String?,
            sourcePackage: String?,
            fromApp: String?
        ): String {
            return listOf(source, sourcePackage, fromApp)
                .firstNotNullOfOrNull { it?.trim()?.takeIf(String::isNotEmpty) }
                ?: ExternalBillProtocolParser.PROTOCOL_BROADCAST
        }
    }
}
