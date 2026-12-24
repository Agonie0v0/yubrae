package com.yubrae.app.domain

import com.yubrae.app.core.model.MoneyAmount
import com.yubrae.app.data.db.AccountEntity
import com.yubrae.app.data.db.AccountGroup
import com.yubrae.app.data.db.CaptureChannel
import com.yubrae.app.data.db.ExchangeRateEntity
import com.yubrae.app.data.db.RecurringExecutionMode
import com.yubrae.app.data.db.RecurringRuleEntity
import com.yubrae.app.data.db.TransactionType
import com.yubrae.app.data.network.ExchangeRateApi
import com.yubrae.app.data.prefs.AppSettings
import com.yubrae.app.data.repository.ExchangeRateRepositoryImpl
import com.yubrae.app.data.repository.LedgerRepositoryImpl
import com.yubrae.app.sync.KairoBackupSnapshot
import com.yubrae.app.sync.toEntity
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class SubscriptionReminderTest {

    private val zoneId: ZoneId = ZoneId.of("Asia/Shanghai")
    private var nowMillis: Long = millisOf(2026, 12, 24, 10, 0)

    private lateinit var accountDao: FakeAccountDao
    private lateinit var transactionDao: FakeTransactionDao
    private lateinit var categoryDao: FakeCategoryDao
    private lateinit var budgetDao: FakeBudgetDao
    private lateinit var recurringRuleDao: FakeRecurringRuleDao
    private lateinit var exchangeRateDao: FakeExchangeRateDao
    private lateinit var ledgerDao: FakeLedgerDao
    private lateinit var debtRecordDao: FakeDebtRecordDao
    private lateinit var installmentPlanDao: FakeInstallmentPlanDao
    private lateinit var tagDao: FakeTagDao
    private lateinit var rateProvider: ExchangeRateRepositoryImpl
    private lateinit var ledger: LedgerRepositoryImpl

    private fun millisOf(year: Int, month: Int, day: Int, hour: Int = 9, minute: Int = 0): Long =
        LocalDateTime.of(year, month, day, hour, minute).atZone(zoneId).toInstant().toEpochMilli()

    private fun localDateOf(millis: Long): LocalDate =
        Instant.ofEpochMilli(millis).atZone(zoneId).toLocalDate()

    @Before
    fun setUp() {
        accountDao = FakeAccountDao()
        transactionDao = FakeTransactionDao()
        categoryDao = FakeCategoryDao()
        budgetDao = FakeBudgetDao()
        recurringRuleDao = FakeRecurringRuleDao()
        exchangeRateDao = FakeExchangeRateDao()
        ledgerDao = FakeLedgerDao()
        debtRecordDao = FakeDebtRecordDao()
        installmentPlanDao = FakeInstallmentPlanDao()
        tagDao = FakeTagDao()

        rateProvider = ExchangeRateRepositoryImpl(
            exchangeRateDao = exchangeRateDao,
            exchangeRateApi = ExchangeRateApi(OkHttpClient()),
            currentDateProvider = { LocalDate.of(2026, 12, 24) },
            clockMillisProvider = { nowMillis }
        )
        ledger = LedgerRepositoryImpl(
            accountDao = accountDao,
            transactionDao = transactionDao,
            categoryDao = categoryDao,
            budgetDao = budgetDao,
            recurringRuleDao = recurringRuleDao,
            exchangeRateProvider = rateProvider,
            ledgerDao = ledgerDao,
            debtRecordDao = debtRecordDao,
            installmentPlanDao = installmentPlanDao,
            tagDao = tagDao,
            getSettings = { AppSettings(baseCurrency = "CNY") },
            updateSettings = {},
            zoneId = zoneId,
            clockMillisProvider = { nowMillis }
        )
    }

    @Test
    fun scheduleCalculator_supportsQuarterlyAndSemiAnnuallyWithMonthEndClamping() {
        val quarterlyRule = RecurringRuleEntity(
            name = "季度会员",
            amountMicros = 90_000_000L,
            currencyCode = "CNY",
            accountId = 1L,
            cycleType = RecurringScheduleCalculator.CYCLE_QUARTERLY,
            dayOfCycle = 31,
            nextRunEpochMillis = millisOf(2026, 1, 31)
        )
        val q2 = RecurringScheduleCalculator.nextRunEpochMillis(quarterlyRule, quarterlyRule.nextRunEpochMillis, zoneId)
        assertEquals(LocalDate.of(2026, 4, 30), localDateOf(q2))
        val q3 = RecurringScheduleCalculator.nextRunEpochMillis(quarterlyRule, q2, zoneId)
        assertEquals(LocalDate.of(2026, 7, 31), localDateOf(q3))

        val semiRule = quarterlyRule.copy(
            cycleType = RecurringScheduleCalculator.CYCLE_SEMI_ANNUALLY,
            dayOfCycle = 31,
            nextRunEpochMillis = millisOf(2026, 8, 31)
        )
        val nextHalf = RecurringScheduleCalculator.nextRunEpochMillis(semiRule, semiRule.nextRunEpochMillis, zoneId)
        assertEquals(LocalDate.of(2027, 2, 28), localDateOf(nextHalf))
    }

    @Test
    fun scheduleCalculator_computesMonthlyYearlyEquivalentsAndTriggerWindow() {
        assertEquals(10_000_000L, RecurringScheduleCalculator.monthlyEquivalentMicros(120_000_000L, RecurringScheduleCalculator.CYCLE_YEARLY))
        assertEquals(30_000_000L, RecurringScheduleCalculator.monthlyEquivalentMicros(90_000_000L, RecurringScheduleCalculator.CYCLE_QUARTERLY))
        assertEquals(20_000_000L, RecurringScheduleCalculator.monthlyEquivalentMicros(120_000_000L, RecurringScheduleCalculator.CYCLE_SEMI_ANNUALLY))
        assertEquals(360_000_000L, RecurringScheduleCalculator.yearlyEquivalentMicros(90_000_000L, RecurringScheduleCalculator.CYCLE_QUARTERLY))
        assertEquals(240_000_000L, RecurringScheduleCalculator.yearlyEquivalentMicros(120_000_000L, RecurringScheduleCalculator.CYCLE_SEMI_ANNUALLY))

        val trialDue = millisOf(2026, 12, 27, 9, 0) // 3 days from 12/24
        val trialRule = RecurringRuleEntity(
            name = "Notion AI",
            amountMicros = 10_000_000L,
            currencyCode = "USD",
            accountId = 1L,
            nextRunEpochMillis = millisOf(2027, 1, 20),
            remindDaysBefore = 3,
            isTrial = true,
            trialEndEpochMillis = trialDue
        )
        assertEquals(trialDue, RecurringScheduleCalculator.effectiveDueEpochMillis(trialRule))
        assertEquals(3, RecurringScheduleCalculator.daysUntilDue(trialRule, nowMillis, zoneId))
        assertTrue(RecurringScheduleCalculator.shouldTriggerReminder(trialRule, nowMillis, zoneId))
        assertFalse(
            RecurringScheduleCalculator.shouldTriggerReminder(
                trialRule.copy(lastRemindedCycleMillis = trialDue),
                nowMillis,
                zoneId
            )
        )
        assertFalse(
            RecurringScheduleCalculator.shouldTriggerReminder(
                trialRule.copy(remindDaysBefore = RecurringScheduleCalculator.REMIND_DISABLED),
                nowMillis,
                zoneId
            )
        )
    }

    @Test
    fun subscriptionAnalytics_convertsMultiCurrencyAndExcludesIncomeFromMonthlyExpense() {
        val rates = listOf(
            ExchangeRateEntity(
                baseCurrency = "USD",
                targetCurrency = "CNY",
                rateMicros = 7_200_000L,
                date = "2026-12-24",
                source = "TEST"
            )
        )
        val rules = listOf(
            // $20/月 -> 144 CNY/月, 本月 12/26 待付 144 CNY
            RecurringRuleEntity(
                id = 1L,
                name = "ChatGPT Plus",
                type = TransactionType.EXPENSE,
                amountMicros = 20_000_000L,
                currencyCode = "USD",
                accountId = 1L,
                cycleType = RecurringScheduleCalculator.CYCLE_MONTHLY,
                nextRunEpochMillis = millisOf(2026, 12, 26),
                tags = "AI,美区AppleID"
            ),
            // 120 CNY/年 -> 10 CNY/月, 下个月才到期 -> 本月待付 0
            RecurringRuleEntity(
                id = 2L,
                name = "iCloud 年付",
                type = TransactionType.EXPENSE,
                amountMicros = 120_000_000L,
                currencyCode = "CNY",
                accountId = 1L,
                cycleType = RecurringScheduleCalculator.CYCLE_YEARLY,
                nextRunEpochMillis = millisOf(2027, 1, 15),
                tags = "效率"
            ),
            // 周期收入：不应计入月均订阅支出
            RecurringRuleEntity(
                id = 3L,
                name = "房租收入",
                type = TransactionType.INCOME,
                amountMicros = 3_000_000_000L,
                currencyCode = "CNY",
                accountId = 1L,
                cycleType = RecurringScheduleCalculator.CYCLE_MONTHLY,
                nextRunEpochMillis = millisOf(2027, 1, 5)
            ),
            // 已停用：不计入统计
            RecurringRuleEntity(
                id = 4L,
                name = "已取消视频会员",
                type = TransactionType.EXPENSE,
                amountMicros = 30_000_000L,
                currencyCode = "CNY",
                accountId = 1L,
                cycleType = RecurringScheduleCalculator.CYCLE_MONTHLY,
                nextRunEpochMillis = millisOf(2026, 12, 25),
                enabled = false
            )
        )

        val overview = SubscriptionAnalytics.computeOverview(
            rules = rules,
            baseCurrency = "CNY",
            rates = rates,
            nowMillis = nowMillis,
            zoneId = zoneId
        )

        assertEquals(154_000_000L, overview.monthlyExpenseBaseMicros) // 144 + 10
        assertEquals(1_848_000_000L, overview.yearlyExpenseBaseMicros) // 144*12 + 120
        assertEquals(144_000_000L, overview.remainingThisMonthExpenseBaseMicros)
        assertEquals(2, overview.activeExpenseCount)
        assertEquals(1, overview.activeOtherTypeCount)
        assertEquals(1, overview.warningCount)
        assertEquals(1, overview.pausedCount)
        assertEquals(listOf("AI", "美区AppleID", "效率"), overview.allTags)
    }

    @Test
    fun processDueRecurringRules_skipsRemindOnlyAndTrialRules_butAutoRecordsNormalRules() = runTest {
        val accId = accountDao.insert(
            AccountEntity(name = "招行卡", groupType = AccountGroup.DEBIT, currencyCode = "CNY", balanceMicros = 1_000_000_000L)
        )
        val pastDue = millisOf(2026, 12, 23, 9, 0)

        val autoId = ledger.saveRecurringRule(
            RecurringRuleEntity(
                name = "宽带月租",
                amountMicros = 100_000_000L,
                currencyCode = "CNY",
                accountId = accId,
                cycleType = RecurringScheduleCalculator.CYCLE_MONTHLY,
                dayOfCycle = 23,
                nextRunEpochMillis = pastDue,
                executionMode = RecurringExecutionMode.AUTO_RECORD,
                tags = "居家"
            )
        )
        val remindOnlyId = ledger.saveRecurringRule(
            RecurringRuleEntity(
                name = "iCloud+ 2TB",
                amountMicros = 68_000_000L,
                currencyCode = "CNY",
                accountId = accId,
                cycleType = RecurringScheduleCalculator.CYCLE_MONTHLY,
                dayOfCycle = 23,
                nextRunEpochMillis = pastDue,
                executionMode = RecurringExecutionMode.REMIND_ONLY
            )
        )
        val trialId = ledger.saveRecurringRule(
            RecurringRuleEntity(
                name = "Claude Pro 试用",
                amountMicros = 140_000_000L,
                currencyCode = "CNY",
                accountId = accId,
                cycleType = RecurringScheduleCalculator.CYCLE_MONTHLY,
                dayOfCycle = 23,
                nextRunEpochMillis = pastDue,
                executionMode = RecurringExecutionMode.AUTO_RECORD,
                isTrial = true,
                trialEndEpochMillis = pastDue
            )
        )

        val executed = ledger.processDueRecurringRules(nowMillis)
        assertEquals(1, executed)

        val txs = transactionDao.getAll()
        assertEquals(1, txs.size)
        assertEquals("宽带月租", txs.first().merchant)
        assertEquals("居家", txs.first().tags)
        assertEquals(CaptureChannel.RECURRING, txs.first().sourceType)

        // 自动入账规则已推进至下个月，其余两条保持原到期日待用户确认
        assertEquals(LocalDate.of(2027, 1, 23), localDateOf(recurringRuleDao.getById(autoId)!!.nextRunEpochMillis))
        assertEquals(pastDue, recurringRuleDao.getById(remindOnlyId)!!.nextRunEpochMillis)
        assertEquals(pastDue, recurringRuleDao.getById(trialId)!!.trialEndEpochMillis)
    }

    @Test
    fun renewalActions_coverConfirmRecord_skipWithoutDuplicate_changePrice_andCancel() = runTest {
        val accId = accountDao.insert(
            AccountEntity(name = "支付宝", groupType = AccountGroup.WALLET, currencyCode = "CNY", balanceMicros = 500_000_000L)
        )
        val trialEnd = millisOf(2026, 12, 25, 9, 0)
        val ruleId = ledger.saveRecurringRule(
            RecurringRuleEntity(
                name = "Apple Music",
                amountMicros = 11_000_000L,
                currencyCode = "CNY",
                accountId = accId,
                cycleType = RecurringScheduleCalculator.CYCLE_MONTHLY,
                dayOfCycle = 25,
                nextRunEpochMillis = trialEnd,
                executionMode = RecurringExecutionMode.REMIND_ONLY,
                isTrial = true,
                trialEndEpochMillis = trialEnd,
                tags = "影音,国区"
            )
        )

        // 1. 改价并转正入账：11 -> 15 元，结束试用，生成 1 笔流水，推进到 2027-01-25
        val renewed = ledger.confirmRecurringRuleRenewed(
            ruleId = ruleId,
            overrideAmountMicros = 15_000_000L,
            recordTransaction = true,
            nowMillis = nowMillis
        ).getOrThrow()
        assertFalse(renewed.isTrial)
        assertNull(renewed.trialEndEpochMillis)
        assertEquals(15_000_000L, renewed.amountMicros)
        assertEquals(LocalDate.of(2027, 1, 25), localDateOf(renewed.nextRunEpochMillis))
        assertEquals(1, transactionDao.getAll().size)
        assertEquals(15_000_000L, transactionDao.getAll().first().origAmountMicros)
        assertEquals(485_000_000L, accountDao.getById(accId)!!.balanceMicros)

        // 2. 仅顺延一期：不新增流水、不动余额，直接推进到 2027-02-25
        val skipped = ledger.confirmRecurringRuleRenewed(
            ruleId = ruleId,
            overrideAmountMicros = null,
            recordTransaction = false,
            nowMillis = nowMillis
        ).getOrThrow()
        assertEquals(LocalDate.of(2027, 2, 25), localDateOf(skipped.nextRunEpochMillis))
        assertEquals(1, transactionDao.getAll().size)
        assertEquals(485_000_000L, accountDao.getById(accId)!!.balanceMicros)

        // 3. 停订（「不续了」）
        val cancelled = ledger.cancelRecurringRule(ruleId).getOrThrow()
        assertFalse(cancelled.enabled)
    }

    @Test
    fun collectReminders_deduplicatesSameCycleAndResetsOnReschedule() = runTest {
        val due = millisOf(2026, 12, 26, 9, 0) // 2 days from 12/24
        val ruleId = ledger.saveRecurringRule(
            RecurringRuleEntity(
                name = "Spotify",
                amountMicros = 18_000_000L,
                currencyCode = "CNY",
                accountId = 1L,
                nextRunEpochMillis = due,
                remindDaysBefore = 3,
                executionMode = RecurringExecutionMode.REMIND_ONLY
            )
        )

        val firstBatch = ledger.collectPendingRecurringReminders(nowMillis)
        assertEquals(1, firstBatch.size)
        assertEquals(ruleId, firstBatch.first().id)

        // 标记已提醒后不再重复触发
        ledger.markRecurringRuleReminded(ruleId, due)
        assertTrue(ledger.collectPendingRecurringReminders(nowMillis).isEmpty())

        // 用户编辑调整到期日后，新周期应重新具备提醒资格
        val newDue = millisOf(2026, 12, 25, 9, 0)
        val saved = recurringRuleDao.getById(ruleId)!!
        ledger.saveRecurringRule(saved.copy(nextRunEpochMillis = newDue))
        val afterReschedule = ledger.collectPendingRecurringReminders(nowMillis)
        assertEquals(1, afterReschedule.size)
    }

    @Test
    fun legacyBackupJsonWithoutSubscriptionFields_deserializesWithSafeDefaults() {
        val legacyJson = """
            {
              "formatVersion": 3,
              "exportedAtMillis": 1735000000000,
              "appName": "Yubrae",
              "recurringRules": [
                {
                  "id": 9,
                  "name": "旧版云盘会员",
                  "type": "EXPENSE",
                  "amountMicros": 19000000,
                  "currencyCode": "CNY",
                  "accountId": 1,
                  "cycleType": "MONTHLY",
                  "dayOfCycle": 10,
                  "nextRunEpochMillis": 1765328400000,
                  "enabled": true
                }
              ]
            }
        """.trimIndent()

        val json = Json { ignoreUnknownKeys = true }
        val snapshot = json.decodeFromString<KairoBackupSnapshot>(legacyJson)
        assertEquals(1, snapshot.recurringRules.size)

        val entity = snapshot.recurringRules.first().toEntity()
        assertEquals("旧版云盘会员", entity.name)
        assertEquals(3, entity.remindDaysBefore)
        assertEquals(RecurringExecutionMode.AUTO_RECORD, entity.executionMode)
        assertFalse(entity.isTrial)
        assertNull(entity.trialEndEpochMillis)
        assertEquals(0L, entity.lastRemindedCycleMillis)
        assertEquals("", entity.tags)
    }
}
