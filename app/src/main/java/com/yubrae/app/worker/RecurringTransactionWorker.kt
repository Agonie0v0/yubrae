package com.yubrae.app.worker

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ListenableWorker
import androidx.work.WorkerParameters
import com.yubrae.app.KairoApplication
import com.yubrae.app.core.model.MoneyAmount
import com.yubrae.app.data.db.KairoDatabase
import com.yubrae.app.data.prefs.SettingsStore
import com.yubrae.app.data.repository.ExchangeRateRepositoryImpl
import com.yubrae.app.data.repository.LedgerRepositoryImpl
import com.yubrae.app.domain.RecurringScheduleCalculator
import kotlinx.coroutines.CancellationException
import okhttp3.OkHttpClient

/**
 * 后台周期记账与订阅预警 Worker：
 * 1. 检查所有启用且为「自动入账」模式的到期规则，自动完成记账与周期推进；
 * 2. 扫描进入提前提醒窗口的订阅与试用期规则，发送本地续费/试用到期预警通知并记录去重。
 */
class RecurringTransactionWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): ListenableWorker.Result {
        return try {
            val container = (applicationContext as? KairoApplication)?.container
            val db = container?.database ?: KairoDatabase.build(applicationContext)
            val settingsStore = container?.settingsStore ?: SettingsStore(applicationContext)
            val okHttpClient = container?.okHttpClient ?: OkHttpClient()
            val rateProvider = container?.exchangeRateProvider
                ?: ExchangeRateRepositoryImpl(db, okHttpClient, settingsStore)
            val ledgerService = container?.ledgerService
                ?: LedgerRepositoryImpl(db, rateProvider, settingsStore)

            val nowMillis = System.currentTimeMillis()
            ledgerService.processDueRecurringRules(nowMillis)

            val pendingReminders = ledgerService.collectPendingRecurringReminders(nowMillis)
            if (pendingReminders.isNotEmpty() && SubscriptionReminderNotifier.canPostNotifications(applicationContext)) {
                val baseCurrency = settingsStore.getSnapshot().baseCurrency
                for (rule in pendingReminders) {
                    val convertedBase = if (!rule.currencyCode.equals(baseCurrency, ignoreCase = true)) {
                        runCatching {
                            val quote = rateProvider.getRate(rule.currencyCode, baseCurrency)
                            MoneyAmount.convert(rule.amountMicros, quote.rateMicros)
                        }.getOrNull()
                    } else {
                        null
                    }
                    val posted = SubscriptionReminderNotifier.notifyRule(
                        context = applicationContext,
                        rule = rule,
                        baseCurrency = baseCurrency,
                        convertedBaseMicros = convertedBase,
                        nowMillis = nowMillis
                    )
                    if (posted) {
                        val targetCycle = RecurringScheduleCalculator.effectiveDueEpochMillis(rule)
                        ledgerService.markRecurringRuleReminded(rule.id, targetCycle)
                    }
                }
            }
            ListenableWorker.Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            if (runAttemptCount < MAX_RETRY_ATTEMPTS) {
                ListenableWorker.Result.retry()
            } else {
                ListenableWorker.Result.failure()
            }
        }
    }

    companion object {
        private const val MAX_RETRY_ATTEMPTS = 3
    }
}
