package com.yubrae.app.worker

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.yubrae.app.MainActivity
import com.yubrae.app.R
import com.yubrae.app.core.contract.IntentConstants
import com.yubrae.app.core.model.MoneyAmount
import com.yubrae.app.data.db.RecurringRuleEntity
import com.yubrae.app.domain.RecurringScheduleCalculator
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 订阅与周期账单提前预警本地通知发送器：
 * - 独立通知渠道（订阅与续费提醒），支持试用期强警告与常规续费提醒；
 * - 点击通知直达「周期账单与订阅」工作台执行续费/顺延/改价/停订闭环。
 */
object SubscriptionReminderNotifier {

    const val CHANNEL_SUBSCRIPTION_REMINDER = "yubrae_subscription_reminder"
    private const val NOTIF_ID_OFFSET = 42_000
    private val DATE_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("MM月dd日")

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (nm.getNotificationChannel(CHANNEL_SUBSCRIPTION_REMINDER) != null) return
        val channel = NotificationChannel(
            CHANNEL_SUBSCRIPTION_REMINDER,
            "订阅与续费提醒",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "周期账单续费预警与免费试用到期提前提醒"
            enableVibration(true)
        }
        nm.createNotificationChannel(channel)
    }

    fun canPostNotifications(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return false
        }
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    /**
     * 发送单条订阅提醒；若成功送出返回 true，以便调用方记录去重时间戳。
     */
    fun notifyRule(
        context: Context,
        rule: RecurringRuleEntity,
        baseCurrency: String,
        convertedBaseMicros: Long? = null,
        nowMillis: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): Boolean {
        if (!canPostNotifications(context)) return false
        ensureChannel(context)

        val dueMillis = RecurringScheduleCalculator.effectiveDueEpochMillis(rule)
        val daysLeft = RecurringScheduleCalculator.daysUntilDue(rule, nowMillis, zoneId)
        val dateLabel = Instant.ofEpochMilli(dueMillis).atZone(zoneId).toLocalDate().format(DATE_FMT)
        val origAmountText = MoneyAmount.format(
            amountMicros = rule.amountMicros,
            currencyCode = rule.currencyCode,
            showCurrencyCode = !rule.currencyCode.equals("CNY", ignoreCase = true)
        )
        val baseHint = if (convertedBaseMicros != null && !rule.currencyCode.equals(baseCurrency, ignoreCase = true)) {
            "（≈ ${MoneyAmount.format(convertedBaseMicros, baseCurrency)}）"
        } else {
            ""
        }
        val cycleUnit = RecurringScheduleCalculator.cycleUnitLabel(rule.cycleType)

        val title = if (rule.isTrial) {
            when {
                daysLeft < 0 -> "试用已到期：${rule.name}"
                daysLeft == 0 -> "试用今天到期：${rule.name}"
                daysLeft == 1 -> "试用明天到期：${rule.name}"
                else -> "试用还有 $daysLeft 天到期：${rule.name}"
            }
        } else {
            when {
                daysLeft < 0 -> "续费已到期：${rule.name}"
                daysLeft == 0 -> "今日扣费提醒：${rule.name}"
                daysLeft == 1 -> "明天即将续费：${rule.name}"
                else -> "$daysLeft 天后即将续费：${rule.name}"
            }
        }

        val content = if (rule.isTrial) {
            "将于 $dateLabel 结束试用，如不取消将按 $origAmountText$cycleUnit$baseHint 自动扣费，点击查看决定留不留。"
        } else {
            "预计 $dateLabel 扣款 $origAmountText$cycleUnit$baseHint，点击查看可一键确认续费、仅顺延或停订。"
        }

        val launchIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(IntentConstants.EXTRA_OPEN_RECURRING, true)
        }
        val notifId = NOTIF_ID_OFFSET + (rule.id % 10_000L).toInt()
        val contentPendingIntent = PendingIntent.getActivity(
            context,
            notifId,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_SUBSCRIPTION_REMINDER)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(content)
            .setStyle(NotificationCompat.BigTextStyle().bigText(content))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(contentPendingIntent)
            .build()

        return runCatching {
            NotificationManagerCompat.from(context).notify(notifId, notification)
            true
        }.getOrDefault(false)
    }
}
