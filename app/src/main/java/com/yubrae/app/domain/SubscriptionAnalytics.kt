package com.yubrae.app.domain

import com.yubrae.app.core.model.CurrencyCatalog
import com.yubrae.app.core.model.MoneyAmount
import com.yubrae.app.data.db.ExchangeRateEntity
import com.yubrae.app.data.db.RecurringExecutionMode
import com.yubrae.app.data.db.RecurringRuleEntity
import com.yubrae.app.data.db.TagTextCodec
import com.yubrae.app.data.db.TransactionType
import java.time.ZoneId

enum class SubscriptionUrgency {
    OVERDUE,
    DUE_TODAY,
    SOON,
    UPCOMING,
    NORMAL,
    PAUSED
}

data class SubscriptionItemMetrics(
    val rule: RecurringRuleEntity,
    val effectiveDueMillis: Long,
    val daysUntilDue: Int,
    val isUpcomingWarning: Boolean,
    val urgency: SubscriptionUrgency,
    val baseCurrency: String,
    val singleBaseMicros: Long,
    val monthlyBaseMicros: Long,
    val yearlyBaseMicros: Long,
    val remainingThisMonthBaseMicros: Long,
    val parsedTags: List<String>
) {
    val needsBaseConversionHint: Boolean
        get() = !rule.currencyCode.equals(baseCurrency, ignoreCase = true) ||
            !rule.cycleType.equals(RecurringScheduleCalculator.CYCLE_MONTHLY, ignoreCase = true)

    val isAutoRecord: Boolean
        get() = rule.executionMode.equals(RecurringExecutionMode.AUTO_RECORD, ignoreCase = true) && !rule.isTrial
}

data class SubscriptionOverview(
    val baseCurrency: String,
    val items: List<SubscriptionItemMetrics>,
    val warningItems: List<SubscriptionItemMetrics>,
    val monthlyExpenseBaseMicros: Long,
    val yearlyExpenseBaseMicros: Long,
    val remainingThisMonthExpenseBaseMicros: Long,
    val activeExpenseCount: Int,
    val activeOtherTypeCount: Int,
    val trialCount: Int,
    val warningCount: Int,
    val pausedCount: Int,
    val dueAutoRecordCount: Int,
    val allTags: List<String>
)

/**
 * 订阅与周期账单多币种折算、倒计时与状态统计计算引擎（纯 JVM）。
 */
object SubscriptionAnalytics {

    fun computeOverview(
        rules: List<RecurringRuleEntity>,
        baseCurrency: String,
        rates: List<ExchangeRateEntity>,
        nowMillis: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): SubscriptionOverview {
        val normalizedBase = LedgerAnalytics.normalizeCurrency(baseCurrency)
        val rateCache = HashMap<String, Long>()

        fun rateToBase(fromCurrency: String): Long {
            val from = LedgerAnalytics.normalizeCurrency(fromCurrency)
            if (from == normalizedBase) return MoneyAmount.RATE_SCALE
            return rateCache.getOrPut(from) {
                resolveRate(from, normalizedBase, rates)
            }
        }

        val metricsList = rules.map { rule ->
            val effectiveDue = RecurringScheduleCalculator.effectiveDueEpochMillis(rule)
            val daysLeft = RecurringScheduleCalculator.daysUntilDue(rule, nowMillis, zoneId)
            val warning = RecurringScheduleCalculator.isUpcomingWarning(rule, nowMillis, zoneId)
            val urgency = when {
                !rule.enabled -> SubscriptionUrgency.PAUSED
                daysLeft < 0 -> SubscriptionUrgency.OVERDUE
                daysLeft == 0 -> SubscriptionUrgency.DUE_TODAY
                daysLeft <= 3 -> SubscriptionUrgency.SOON
                warning -> SubscriptionUrgency.UPCOMING
                else -> SubscriptionUrgency.NORMAL
            }
            val singleBase = MoneyAmount.convert(rule.amountMicros, rateToBase(rule.currencyCode))
            val monthlyBase = RecurringScheduleCalculator.monthlyEquivalentMicros(singleBase, rule.cycleType)
            val yearlyBase = RecurringScheduleCalculator.yearlyEquivalentMicros(singleBase, rule.cycleType)
            val occurrencesThisMonth = RecurringScheduleCalculator.remainingOccurrencesInCurrentMonth(
                rule = rule,
                nowMillis = nowMillis,
                zoneId = zoneId
            )
            val remainingMonthBase = singleBase * occurrencesThisMonth.toLong()

            SubscriptionItemMetrics(
                rule = rule,
                effectiveDueMillis = effectiveDue,
                daysUntilDue = daysLeft,
                isUpcomingWarning = warning,
                urgency = urgency,
                baseCurrency = normalizedBase,
                singleBaseMicros = singleBase,
                monthlyBaseMicros = monthlyBase,
                yearlyBaseMicros = yearlyBase,
                remainingThisMonthBaseMicros = remainingMonthBase,
                parsedTags = TagTextCodec.parse(rule.tags)
            )
        }.sortedWith(
            compareBy<SubscriptionItemMetrics> { !it.rule.enabled }
                .thenBy { it.daysUntilDue }
                .thenByDescending { it.monthlyBaseMicros }
                .thenBy { it.rule.id }
        )

        var monthlyExpense = 0L
        var yearlyExpense = 0L
        var remainingMonthExpense = 0L
        var activeExpenseCount = 0
        var activeOtherTypeCount = 0
        var trialCount = 0
        var pausedCount = 0
        var dueAutoRecordCount = 0
        val tagSet = LinkedHashSet<String>()

        for (item in metricsList) {
            item.parsedTags.forEach { tagSet.add(it) }
            if (!item.rule.enabled) {
                pausedCount++
                continue
            }
            if (item.rule.isTrial) {
                trialCount++
            }
            if (item.isAutoRecord && item.rule.nextRunEpochMillis <= nowMillis) {
                dueAutoRecordCount++
            }
            if (item.rule.type == TransactionType.EXPENSE) {
                activeExpenseCount++
                monthlyExpense += item.monthlyBaseMicros
                yearlyExpense += item.yearlyBaseMicros
                remainingMonthExpense += item.remainingThisMonthBaseMicros
            } else {
                activeOtherTypeCount++
            }
        }

        val warnings = metricsList.filter { it.isUpcomingWarning }

        return SubscriptionOverview(
            baseCurrency = normalizedBase,
            items = metricsList,
            warningItems = warnings,
            monthlyExpenseBaseMicros = monthlyExpense,
            yearlyExpenseBaseMicros = yearlyExpense,
            remainingThisMonthExpenseBaseMicros = remainingMonthExpense,
            activeExpenseCount = activeExpenseCount,
            activeOtherTypeCount = activeOtherTypeCount,
            trialCount = trialCount,
            warningCount = warnings.size,
            pausedCount = pausedCount,
            dueAutoRecordCount = dueAutoRecordCount,
            allTags = tagSet.toList()
        )
    }

    private fun resolveRate(
        from: String,
        to: String,
        rates: List<ExchangeRateEntity>
    ): Long {
        if (from == to) return MoneyAmount.RATE_SCALE

        val direct = rates
            .filter { it.baseCurrency.equals(from, true) && it.targetCurrency.equals(to, true) }
            .maxByOrNull { it.date + "_" + it.updatedAt }
        if (direct != null) return direct.rateMicros

        val inverse = rates
            .filter { it.baseCurrency.equals(to, true) && it.targetCurrency.equals(from, true) }
            .maxByOrNull { it.date + "_" + it.updatedAt }
        if (inverse != null) return MoneyAmount.invertRate(inverse.rateMicros)

        val cny = CurrencyCatalog.DEFAULT_BASE_CURRENCY
        val fromToCny = if (from == cny) MoneyAmount.RATE_SCALE else {
            rates.filter { it.baseCurrency.equals(from, true) && it.targetCurrency.equals(cny, true) }
                .maxByOrNull { it.date + "_" + it.updatedAt }?.rateMicros
                ?: rates.filter { it.baseCurrency.equals(cny, true) && it.targetCurrency.equals(from, true) }
                    .maxByOrNull { it.date + "_" + it.updatedAt }?.let { MoneyAmount.invertRate(it.rateMicros) }
                ?: CurrencyCatalog.find(from).fallbackRateToCnyMicros
        }
        val toToCny = if (to == cny) MoneyAmount.RATE_SCALE else {
            rates.filter { it.baseCurrency.equals(to, true) && it.targetCurrency.equals(cny, true) }
                .maxByOrNull { it.date + "_" + it.updatedAt }?.rateMicros
                ?: rates.filter { it.baseCurrency.equals(cny, true) && it.targetCurrency.equals(to, true) }
                    .maxByOrNull { it.date + "_" + it.updatedAt }?.let { MoneyAmount.invertRate(it.rateMicros) }
                ?: CurrencyCatalog.find(to).fallbackRateToCnyMicros
        }
        return MoneyAmount.crossRate(fromToCny, toToCny)
    }
}
