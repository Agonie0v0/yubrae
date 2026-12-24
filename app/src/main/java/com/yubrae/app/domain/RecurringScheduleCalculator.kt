package com.yubrae.app.domain

import com.yubrae.app.data.db.RecurringRuleEntity
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

/**
 * 周期账单下次触发时间、到期倒计时、提醒窗口与月均/年化折算计算器（纯 JVM，无 Android 依赖）：
 * - DAILY：按 1 天推进
 * - WEEKLY：按 7 天推进
 * - MONTHLY：按 1 个自然月推进，并依据 dayOfCycle 安全夹紧（如 1/31 -> 2/28 -> 3/31）
 * - QUARTERLY：按 3 个自然月推进并安全夹紧
 * - SEMI_ANNUALLY：按 6 个自然月推进并安全夹紧
 * - YEARLY：按 1 个自然年推进，妥善处理闰日 2/29 -> 2/28 边界
 */
object RecurringScheduleCalculator {

    const val CYCLE_DAILY = "DAILY"
    const val CYCLE_WEEKLY = "WEEKLY"
    const val CYCLE_MONTHLY = "MONTHLY"
    const val CYCLE_QUARTERLY = "QUARTERLY"
    const val CYCLE_SEMI_ANNUALLY = "SEMI_ANNUALLY"
    const val CYCLE_YEARLY = "YEARLY"

    const val REMIND_DISABLED = -1
    const val DEFAULT_WARNING_WINDOW_DAYS = 7

    private val BD_365 = BigDecimal(365)
    private val BD_52 = BigDecimal(52)
    private val BD_12 = BigDecimal(12)
    private val BD_6 = BigDecimal(6)
    private val BD_4 = BigDecimal(4)
    private val BD_3 = BigDecimal(3)
    private val BD_2 = BigDecimal(2)

    fun nextRunEpochMillis(
        rule: RecurringRuleEntity,
        currentRunMillis: Long = rule.nextRunEpochMillis,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): Long {
        val currentZdt = Instant.ofEpochMilli(currentRunMillis).atZone(zoneId)
        val nextZdt = when (rule.cycleType.trim().uppercase()) {
            CYCLE_DAILY -> currentZdt.plusDays(1)
            CYCLE_WEEKLY -> currentZdt.plusWeeks(1)
            CYCLE_QUARTERLY -> computeNextMonths(currentZdt, 3L, rule.dayOfCycle, zoneId)
            CYCLE_SEMI_ANNUALLY -> computeNextMonths(currentZdt, 6L, rule.dayOfCycle, zoneId)
            CYCLE_YEARLY -> {
                val nextYear = currentZdt.year + 1
                val nextYm = YearMonth.of(nextYear, currentZdt.monthValue)
                val desiredDay = if (rule.dayOfCycle in 2..31) rule.dayOfCycle else currentZdt.dayOfMonth
                val targetDay = desiredDay.coerceIn(1, nextYm.lengthOfMonth())
                ZonedDateTime.of(
                    LocalDate.of(nextYm.year, nextYm.month, targetDay),
                    currentZdt.toLocalTime(),
                    zoneId
                )
            }
            CYCLE_MONTHLY -> computeNextMonths(currentZdt, 1L, rule.dayOfCycle, zoneId)
            else -> computeNextMonths(currentZdt, 1L, rule.dayOfCycle, zoneId)
        }
        return nextZdt.toInstant().toEpochMilli()
    }

    /**
     * 推进至少一个周期；若规则已逾期多个周期，则对齐推进至下一个大于今日的未来扣款日。
     */
    fun advancePastRenewal(
        rule: RecurringRuleEntity,
        anchorMillis: Long,
        nowMillis: Long,
        zoneId: ZoneId = ZoneId.systemDefault(),
        maxHops: Int = 24
    ): Long {
        val today = Instant.ofEpochMilli(nowMillis).atZone(zoneId).toLocalDate()
        var candidate = nextRunEpochMillis(rule, anchorMillis, zoneId)
        if (candidate <= anchorMillis) {
            return Instant.ofEpochMilli(anchorMillis).atZone(zoneId).plusDays(1).toInstant().toEpochMilli()
        }
        var hops = 1
        while (hops < maxHops) {
            val candidateDate = Instant.ofEpochMilli(candidate).atZone(zoneId).toLocalDate()
            if (candidateDate.isAfter(today)) break
            val stepped = nextRunEpochMillis(rule, candidate, zoneId)
            if (stepped <= candidate) break
            candidate = stepped
            hops++
        }
        return candidate
    }

    /**
     * 规则当前生效的目标到期时间戳：试用中优先取试用到期日，否则取下次扣款日。
     */
    fun effectiveDueEpochMillis(rule: RecurringRuleEntity): Long {
        if (rule.isTrial) {
            val trialEnd = rule.trialEndEpochMillis
            if (trialEnd != null && trialEnd > 0L) return trialEnd
        }
        return rule.nextRunEpochMillis
    }

    /**
     * 距离目标到期日的自然日天数差（<0 已逾期，0 今天到期，1 明天到期，>1 N天后）。
     */
    fun daysUntilDue(
        rule: RecurringRuleEntity,
        nowMillis: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): Int {
        val dueMillis = effectiveDueEpochMillis(rule)
        val today = Instant.ofEpochMilli(nowMillis).atZone(zoneId).toLocalDate()
        val dueDate = Instant.ofEpochMilli(dueMillis).atZone(zoneId).toLocalDate()
        return ChronoUnit.DAYS.between(today, dueDate).toInt()
    }

    /**
     * 判断该规则是否应进入顶部「即将到期/试用到期预警区」。
     */
    fun isUpcomingWarning(
        rule: RecurringRuleEntity,
        nowMillis: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
        defaultWindowDays: Int = DEFAULT_WARNING_WINDOW_DAYS
    ): Boolean {
        if (!rule.enabled) return false
        val dueMillis = effectiveDueEpochMillis(rule)
        if (dueMillis <= 0L) return false
        val windowDays = maxOf(defaultWindowDays, rule.remindDaysBefore.coerceAtLeast(0))
        return daysUntilDue(rule, nowMillis, zoneId) <= windowDays
    }

    /**
     * 判断是否应立即发送本地提前提醒通知（同一期严格去重）。
     */
    fun shouldTriggerReminder(
        rule: RecurringRuleEntity,
        nowMillis: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): Boolean {
        if (!rule.enabled) return false
        if (rule.remindDaysBefore < 0) return false
        val targetDue = effectiveDueEpochMillis(rule)
        if (targetDue <= 0L) return false
        if (rule.lastRemindedCycleMillis == targetDue) return false
        val daysLeft = daysUntilDue(rule, nowMillis, zoneId)
        return daysLeft <= rule.remindDaysBefore
    }

    /**
     * 将任意周期金额精确折算为月均金额（微元）。
     */
    fun monthlyEquivalentMicros(amountMicros: Long, cycleType: String): Long {
        if (amountMicros <= 0L) return 0L
        val bd = BigDecimal.valueOf(amountMicros)
        return when (cycleType.trim().uppercase()) {
            CYCLE_DAILY -> bd.multiply(BD_365).divide(BD_12, 0, RoundingMode.HALF_UP).toLong()
            CYCLE_WEEKLY -> bd.multiply(BD_52).divide(BD_12, 0, RoundingMode.HALF_UP).toLong()
            CYCLE_MONTHLY -> amountMicros
            CYCLE_QUARTERLY -> bd.divide(BD_3, 0, RoundingMode.HALF_UP).toLong()
            CYCLE_SEMI_ANNUALLY -> bd.divide(BD_6, 0, RoundingMode.HALF_UP).toLong()
            CYCLE_YEARLY -> bd.divide(BD_12, 0, RoundingMode.HALF_UP).toLong()
            else -> amountMicros
        }
    }

    /**
     * 将任意周期金额精确折算为年化金额（微元）。
     */
    fun yearlyEquivalentMicros(amountMicros: Long, cycleType: String): Long {
        if (amountMicros <= 0L) return 0L
        val bd = BigDecimal.valueOf(amountMicros)
        return when (cycleType.trim().uppercase()) {
            CYCLE_DAILY -> bd.multiply(BD_365).toLong()
            CYCLE_WEEKLY -> bd.multiply(BD_52).toLong()
            CYCLE_MONTHLY -> bd.multiply(BD_12).toLong()
            CYCLE_QUARTERLY -> bd.multiply(BD_4).toLong()
            CYCLE_SEMI_ANNUALLY -> bd.multiply(BD_2).toLong()
            CYCLE_YEARLY -> amountMicros
            else -> bd.multiply(BD_12).toLong()
        }
    }

    /**
     * 统计某条规则在当前自然月内预计还需支付的次数（用于“本月待付”汇总）：
     * - 包含本月内尚未过去的扣款/试用到期日（>= today 且落在当前 YearMonth）；
     * - 对于本月内已过期但尚未确认处理的条目也计入 1 次（提醒用户本月待结清）。
     */
    fun remainingOccurrencesInCurrentMonth(
        rule: RecurringRuleEntity,
        nowMillis: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): Int {
        if (!rule.enabled) return 0
        val dueMillis = effectiveDueEpochMillis(rule)
        if (dueMillis <= 0L) return 0
        val today = Instant.ofEpochMilli(nowMillis).atZone(zoneId).toLocalDate()
        val currentYm = YearMonth.from(today)
        val firstDueDate = Instant.ofEpochMilli(dueMillis).atZone(zoneId).toLocalDate()
        val firstYm = YearMonth.from(firstDueDate)
        if (firstYm.isAfter(currentYm)) return 0
        if (firstYm.isBefore(currentYm)) {
            // 跨月逾期未处理：仍算作当前待处理 1 笔
            return 1
        }
        if (rule.isTrial) {
            return 1
        }

        var count = 0
        var cursorMillis = dueMillis
        var guard = 0
        while (guard < 35) {
            val cursorDate = Instant.ofEpochMilli(cursorMillis).atZone(zoneId).toLocalDate()
            val cursorYm = YearMonth.from(cursorDate)
            if (cursorYm.isAfter(currentYm)) break
            if (cursorYm == currentYm) {
                count++
            }
            val next = nextRunEpochMillis(rule, cursorMillis, zoneId)
            if (next <= cursorMillis) break
            cursorMillis = next
            guard++
        }
        return count
    }

    fun cycleUnitLabel(cycleType: String): String = when (cycleType.trim().uppercase()) {
        CYCLE_DAILY -> "/天"
        CYCLE_WEEKLY -> "/周"
        CYCLE_MONTHLY -> "/月"
        CYCLE_QUARTERLY -> "/季"
        CYCLE_SEMI_ANNUALLY -> "/半年"
        CYCLE_YEARLY -> "/年"
        else -> "/月"
    }

    fun cycleShortLabel(cycleType: String, dayOfCycle: Int = 1): String = when (cycleType.trim().uppercase()) {
        CYCLE_DAILY -> "每天"
        CYCLE_WEEKLY -> "每周"
        CYCLE_MONTHLY -> "每月 ${dayOfCycle.coerceIn(1, 31)} 日"
        CYCLE_QUARTERLY -> "每季度 ${dayOfCycle.coerceIn(1, 31)} 日"
        CYCLE_SEMI_ANNUALLY -> "每半年 ${dayOfCycle.coerceIn(1, 31)} 日"
        CYCLE_YEARLY -> "每年"
        else -> "每月 ${dayOfCycle.coerceIn(1, 31)} 日"
    }

    fun remindOptionLabel(daysBefore: Int): String = when {
        daysBefore < 0 -> "不提醒"
        daysBefore == 0 -> "当天提醒"
        else -> "提前 $daysBefore 天"
    }

    fun countdownLabel(daysUntilDue: Int, isTrial: Boolean = false): String = when {
        daysUntilDue < 0 -> if (isTrial) "试用已逾期 ${-daysUntilDue} 天" else "已逾期 ${-daysUntilDue} 天"
        daysUntilDue == 0 -> if (isTrial) "试用今天到期" else "今天到期"
        daysUntilDue == 1 -> if (isTrial) "试用明天到期" else "明天到期"
        else -> if (isTrial) "试用剩 $daysUntilDue 天" else "$daysUntilDue 天后"
    }

    private fun computeNextMonths(
        currentZdt: ZonedDateTime,
        monthsToAdd: Long,
        dayOfCycle: Int,
        zoneId: ZoneId
    ): ZonedDateTime {
        val nextYm = YearMonth.from(currentZdt).plusMonths(monthsToAdd)
        val desiredDay = if (dayOfCycle in 1..31) dayOfCycle else currentZdt.dayOfMonth
        val targetDay = desiredDay.coerceIn(1, nextYm.lengthOfMonth())
        return ZonedDateTime.of(
            LocalDate.of(nextYm.year, nextYm.month, targetDay),
            currentZdt.toLocalTime(),
            zoneId
        )
    }
}
