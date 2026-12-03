package com.yubrae.app.capture

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import com.yubrae.app.MainActivity
import com.yubrae.app.core.contract.CaptureHandleResult
import com.yubrae.app.core.contract.IntentConstants
import com.yubrae.app.core.model.MoneyAmount
import com.yubrae.app.data.db.CaptureChannel
import com.yubrae.app.data.db.ParseStatus
import com.yubrae.app.data.db.TransactionStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * URI Scheme 外部记账入口：
 * 支持 `yubrae://addbill?...`、`kairoledger://addbill?...`、
 * `autoaccounting://addbill|record|bill?...` 与 `qianji://publicapi/addbill?...` / `qianji://addbill?...`。
 */
class AutoAccountingSchemeActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val incomingIntent = intent
        val uri = incomingIntent?.data
        if (uri == null) {
            finish()
            return
        }

        val params = ExternalBillProtocolParser.fromUri(uri)
        if (params == null) {
            Toast.makeText(applicationContext, "账单参数不完整，已打开快捷记账", Toast.LENGTH_SHORT).show()
            startActivity(
                Intent(this, MainActivity::class.java).apply {
                    putExtra(IntentConstants.EXTRA_OPEN_QUICK_RECORD, true)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                }
            )
            finish()
            return
        }

        val isFromBrowser = ExternalBillProtocolParser.isFromBrowserIntent(incomingIntent) ||
            ExternalBillProtocolParser.isBrowserOrExternalWebLaunch(
                hasBrowsableCategory = false,
                referrer = runCatching { referrer?.toString() }.getOrNull(),
                browserAppId = null
            )
        val effectiveShowFloatingPrompt = ExternalBillProtocolParser.shouldRequireConfirmationPrompt(
            params = params,
            isFromBrowser = isFromBrowser
        )

        val appContext = applicationContext
        lifecycleScope.launch {
            val orchestrator = CaptureRuntimeHelper.orchestratorOrNull(appContext)
            if (orchestrator == null) {
                Toast.makeText(appContext, "余白引擎尚未就绪，请稍后重试", Toast.LENGTH_SHORT).show()
                finish()
                return@launch
            }

            val (result, savedTxStatus, pendingByFloatingPrompt) = withContext(Dispatchers.IO) {
                val settingsSnapshot = runCatching {
                    CaptureRuntimeHelper.settingsStoreOrNull(appContext)?.getSnapshot()
                }.getOrNull()
                val handleResult = orchestrator.handleExternalBillRecord(
                    channel = CaptureChannel.AUTO_ACCOUNTING,
                    sourcePackage = params.protocolSource,
                    type = params.type,
                    origAmountMicros = params.origAmountMicros,
                    origCurrency = params.currency,
                    accountNameOrHint = params.accountNameOrHint,
                    categoryName = params.categoryName,
                    merchant = params.merchant,
                    note = params.note,
                    timestamp = params.timestamp,
                    showFloatingPrompt = effectiveShowFloatingPrompt,
                    tags = params.tags,
                    shopItem = params.shopItem,
                    toAccountNameOrHint = params.toAccountName,
                    externalOrderNo = params.externalOrderNo,
                    feeMicros = params.feeMicros,
                    discountMicros = params.discountMicros,
                    sourceBadge = params.protocolSource
                )
                val txStatus = if (
                    (handleResult.status == ParseStatus.MATCHED_LOCAL || handleResult.status == ParseStatus.MATCHED_AI) &&
                    !handleResult.mergedIntoExisting
                ) {
                    handleResult.transactionId?.let { txId ->
                        runCatching {
                            CaptureRuntimeHelper.containerOrNull(appContext)?.database?.transactionDao()?.getById(txId)?.status
                        }.getOrNull()
                    }
                } else {
                    null
                }
                val floatingEnabled = settingsSnapshot?.floatingConfirmEnabled ?: true
                Triple(handleResult, txStatus, effectiveShowFloatingPrompt && floatingEnabled)
            }

            val toastText = buildSchemeResultToast(
                result = result,
                savedTxStatus = savedTxStatus,
                pendingByFloatingPrompt = pendingByFloatingPrompt
            )
            Toast.makeText(appContext, toastText, Toast.LENGTH_SHORT).show()
            finish()
        }
    }

    companion object {
        internal fun buildSchemeResultToast(
            result: CaptureHandleResult,
            savedTxStatus: String? = null,
            pendingByFloatingPrompt: Boolean = false
        ): String {
            val draft = result.draft
            val formatted = if (draft != null) {
                MoneyAmount.format(draft.origAmountMicros, draft.origCurrency, showCurrencyCode = true)
            } else {
                ""
            }
            return when {
                result.status == ParseStatus.MERGED_DEDUP || result.mergedIntoExisting -> {
                    if (formatted.isNotEmpty()) "余白已合并至已有账单 $formatted" else "余白已合并至已有账单"
                }
                result.status == ParseStatus.MATCHED_LOCAL || result.status == ParseStatus.MATCHED_AI -> {
                    val isPending = when (savedTxStatus) {
                        TransactionStatus.PENDING -> true
                        TransactionStatus.CONFIRMED -> false
                        else -> pendingByFloatingPrompt
                    }
                    if (isPending) {
                        if (formatted.isNotEmpty()) "余白待确认入账 $formatted" else "余白待确认入账"
                    } else {
                        if (formatted.isNotEmpty()) "余白已自动入账 $formatted" else "余白已自动入账"
                    }
                }
                else -> "自动记账未执行：${result.message}"
            }.trim()
        }
    }
}
