package com.example.util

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
import com.example.MainActivity
import com.example.R
import com.example.data.model.PayableCategory
import com.example.data.model.PayableRecurrence
import com.example.data.model.SupplierInvoiceEntity
import com.example.data.model.roundUsd2
import java.util.Calendar
import java.util.Locale

data class PayableAlertItem(
    val invoice: SupplierInvoiceEntity,
    val remainingUsd: Double,
    val daysUntilDue: Long
) {
    val isOverdue: Boolean get() = daysUntilDue < 0L
    val isDueToday: Boolean get() = daysUntilDue == 0L
}

data class PayableAlertSummary(
    val overdueItems: List<PayableAlertItem> = emptyList(),
    val dueSoonItems: List<PayableAlertItem> = emptyList(),
    val allAlertItems: List<PayableAlertItem> = emptyList(),
    val totalAlertUsd: Double = 0.0
) {
    val hasAlerts: Boolean get() = allAlertItems.isNotEmpty()
}

object PayableReminderHelper {
    const val CHANNEL_ID = "chema_payables_due"
    const val NOTIFICATION_ID = 4102
    const val EXTRA_OPEN_SECTION = "extra_open_section"
    const val SECTION_PAYABLES = "PAYABLES"

    fun localMidnightMillis(timeMillis: Long): Long {
        val cal = Calendar.getInstance().apply {
            timeInMillis = timeMillis
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return cal.timeInMillis
    }

    fun calendarDaysUntilDue(dueDateMillis: Long, nowMillis: Long = System.currentTimeMillis()): Long {
        if (dueDateMillis <= 0L) return Long.MAX_VALUE
        val dueMidnight = localMidnightMillis(dueDateMillis)
        val todayMidnight = localMidnightMillis(nowMillis)
        return (dueMidnight - todayMidnight) / 86_400_000L
    }

    fun evaluatePayables(
        invoices: List<SupplierInvoiceEntity>,
        dueAlertDays: Long,
        effectiveRemaining: (SupplierInvoiceEntity) -> Double,
        nowMillis: Long = System.currentTimeMillis()
    ): PayableAlertSummary {
        val windowDays = dueAlertDays.coerceIn(0L, 30L)
        val alertItems = invoices.mapNotNull { inv ->
            val rem = effectiveRemaining(inv)
            if (rem <= 0.005 || inv.dueDateMillis <= 0L) return@mapNotNull null
            val days = calendarDaysUntilDue(inv.dueDateMillis, nowMillis)
            if (days <= windowDays) {
                PayableAlertItem(invoice = inv, remainingUsd = rem, daysUntilDue = days)
            } else null
        }.sortedWith(
            compareBy<PayableAlertItem> { it.daysUntilDue }
                .thenByDescending { it.remainingUsd }
        )

        val overdue = alertItems.filter { it.daysUntilDue < 0L }
        val dueSoon = alertItems.filter { it.daysUntilDue >= 0L }
        val total = roundUsd2(alertItems.sumOf { it.remainingUsd })
        return PayableAlertSummary(
            overdueItems = overdue,
            dueSoonItems = dueSoon,
            allAlertItems = alertItems,
            totalAlertUsd = total
        )
    }

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    "Recordatorios de Cuentas por Pagar",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "Alertas diarias de facturas por vencer y vencidas a proveedores"
                }
                nm.createNotificationChannel(channel)
            }
        }
    }

    fun hasNotificationPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun postDailyReminderIfNeeded(
        context: Context,
        summary: PayableAlertSummary,
        todayKey: String,
        lastNotifiedDateKey: String
    ): Boolean {
        if (!summary.hasAlerts) return false
        if (lastNotifiedDateKey == todayKey) return false
        if (!hasNotificationPermission(context)) return false

        ensureChannel(context)

        val overdueCount = summary.overdueItems.size
        val dueSoonCount = summary.dueSoonItems.size
        val title = when {
            overdueCount > 0 && dueSoonCount > 0 ->
                "CxP: $overdueCount vencida(s) y $dueSoonCount por vencer"
            overdueCount > 0 ->
                "CxP: $overdueCount cuenta(s) vencida(s) sin pagar"
            else ->
                "CxP: $dueSoonCount cuenta(s) próxima(s) a vencer"
        }

        val firstItem = summary.allAlertItems.first()
        val firstStatus = when {
            firstItem.daysUntilDue < 0L -> "vencida hace ${-firstItem.daysUntilDue}d"
            firstItem.daysUntilDue == 0L -> "vence HOY"
            else -> "vence en ${firstItem.daysUntilDue}d"
        }
        val totalFmt = String.format(Locale.US, "%.2f", summary.totalAlertUsd)
        val catLabel = PayableCategory.fromRaw(firstItem.invoice.payableCategory).label
        val rec = PayableRecurrence.fromRaw(firstItem.invoice.recurrence)
        val recPart = if (rec != PayableRecurrence.ONE_TIME) " • ${rec.label}" else ""
        val body = "[$catLabel$recPart] ${firstItem.invoice.supplierName} (#${firstItem.invoice.invoiceNumber}) $firstStatus. Total en alerta: $$totalFmt"

        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_SECTION, SECTION_PAYABLES)
        }
        val piFlags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val pendingIntent = PendingIntent.getActivity(context, NOTIFICATION_ID, intent, piFlags)

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher_round)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        return try {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
            true
        } catch (_: SecurityException) {
            false
        } catch (_: Exception) {
            false
        }
    }
}
