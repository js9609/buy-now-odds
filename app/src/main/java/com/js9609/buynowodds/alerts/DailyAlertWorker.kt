package com.js9609.buynowodds.alerts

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
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.js9609.buynowodds.MainActivity
import com.js9609.buynowodds.R
import com.js9609.buynowodds.data.AlertEvaluator
import com.js9609.buynowodds.data.AlertStore
import com.js9609.buynowodds.data.FilePriceCache
import com.js9609.buynowodds.data.PriceRepository
import com.js9609.buynowodds.data.TriggeredAlert
import com.js9609.buynowodds.ui.ResultFormatters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * 등록된 감시 조건을 주기적으로(12시간 간격, 네트워크 연결 시) 백그라운드 확인해
 * 일봉 기준 조건이 충족된 날 로컬 푸시 알림을 발송하는 WorkManager Worker.
 */
class DailyAlertWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val cache = FilePriceCache(File(applicationContext.cacheDir, "price_cache"))
        val repository = PriceRepository(cache = cache)
        val store = AlertStore(File(applicationContext.filesDir, ALERT_STORE_FILENAME))
        val evaluator = AlertEvaluator(repository, store)

        val summary = runCatching { evaluator.evaluateAll(forceRefresh = true) }.getOrElse {
            return@withContext Result.retry()
        }

        if (summary.newlyTriggered.isNotEmpty()) {
            AlertNotifier.ensureChannel(applicationContext)
            for (item in summary.newlyTriggered) {
                AlertNotifier.notifyTriggered(applicationContext, item)
            }
        }
        Result.success()
    }

    companion object {
        const val ALERT_STORE_FILENAME = "alert_rules.tsv"
    }
}

interface AlertScheduleBridge {
    fun syncSchedule(hasEnabledAlerts: Boolean)
}

object AlertScheduler {
    private const val UNIQUE_WORK_NAME = "buy_now_odds_daily_alerts"

    fun syncSchedule(context: Context, hasEnabledAlerts: Boolean) {
        val wm = WorkManager.getInstance(context.applicationContext)
        if (!hasEnabledAlerts) {
            wm.cancelUniqueWork(UNIQUE_WORK_NAME)
            return
        }
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val request = PeriodicWorkRequestBuilder<DailyAlertWorker>(12, TimeUnit.HOURS)
            .setConstraints(constraints)
            .build()
        wm.enqueueUniquePeriodicWork(
            UNIQUE_WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            request,
        )
    }

    fun bridge(context: Context): AlertScheduleBridge = object : AlertScheduleBridge {
        private val appContext = context.applicationContext
        override fun syncSchedule(hasEnabledAlerts: Boolean) {
            AlertScheduler.syncSchedule(appContext, hasEnabledAlerts)
        }
    }
}

object AlertNotifier {
    const val CHANNEL_ID = "buy_now_odds_condition_alerts"
    const val EXTRA_OPEN_ALERTS = "extra_open_alerts"
    const val EXTRA_SYMBOL = "extra_symbol"

    fun ensureChannel(context: Context) {
        val mgr = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "조건 도달 알림",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "등록한 최적 조건이 일봉 기준으로 충족되었을 때 알려줍니다."
        }
        mgr.createNotificationChannel(channel)
    }

    fun hasNotificationPermission(context: Context): Boolean {
        if (!androidx.core.app.NotificationManagerCompat.from(context).areNotificationsEnabled()) return false
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun notifyTriggered(context: Context, triggered: TriggeredAlert) {
        if (!hasNotificationPermission(context)) return
        ensureChannel(context)
        val alert = triggered.alert
        val eval = triggered.evaluation

        val title = "${alert.symbol.name} 조건 도달! (${eval.asOf})"
        val targetStr = ResultFormatters.formatTargetPct(alert.targetPct)
        val horizonStr = ResultFormatters.formatHorizonShort(alert.horizonDays)
        val probStr = ResultFormatters.formatPct1(alert.expectedHitProb * 100.0)
        val body = "${alert.rule.label()} · 과거 $horizonStr $targetStr 달성률 $probStr"

        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_ALERTS, true)
            putExtra(EXTRA_SYMBOL, alert.symbol.symbol)
        }
        val notifId = alert.id.hashCode() and 0x7FFFFFFF
        val pendingIntent = PendingIntent.getActivity(
            context,
            notifId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText("$body\n현재: ${eval.details.joinToString(" · ")}"))
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()

        runCatching {
            NotificationManagerCompat.from(context).notify(notifId, notification)
        }
    }
}
