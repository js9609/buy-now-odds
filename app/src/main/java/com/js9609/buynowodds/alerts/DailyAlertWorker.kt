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
import com.js9609.buynowodds.data.PositionEvaluator
import com.js9609.buynowodds.data.PositionStore
import com.js9609.buynowodds.data.PriceRepository
import com.js9609.buynowodds.data.TriggeredAlert
import com.js9609.buynowodds.data.TriggeredPositionAlert
import com.js9609.buynowodds.ui.ResultFormatters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * 등록된 감시 조건 및 가상 보유(Daily Monitoring) 포지션을 주기적으로(12시간 간격, 네트워크 연결 시)
 * 백그라운드 확인해 일봉 기준 조건 도달·목표 달성·흐름 이탈 시 로컬 푸시 알림을 발송하는 WorkManager Worker.
 */
class DailyAlertWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val cache = FilePriceCache(File(applicationContext.cacheDir, "price_cache"))
        val repository = PriceRepository(cache = cache)
        val alertStore = AlertStore(File(applicationContext.filesDir, ALERT_STORE_FILENAME))
        val positionStore = PositionStore(File(applicationContext.filesDir, POSITION_STORE_FILENAME))

        val alertSummary = runCatching {
            AlertEvaluator(repository, alertStore).evaluateAll(forceRefresh = true)
        }.getOrNull()

        val posSummary = runCatching {
            PositionEvaluator(repository, positionStore).evaluateAll(
                onlyDailyEnabled = true,
                forceRefresh = true,
                summaryBuilder = ResultFormatters::formatTodaySummary,
            )
        }.getOrNull()

        if (alertSummary == null && posSummary == null) {
            return@withContext Result.retry()
        }

        val triggeredAlerts = alertSummary?.newlyTriggered.orEmpty()
        val triggeredPositions = posSummary?.newlyTriggered.orEmpty()
        if (triggeredAlerts.isNotEmpty() || triggeredPositions.isNotEmpty()) {
            AlertNotifier.ensureChannel(applicationContext)
            for (item in triggeredAlerts) {
                AlertNotifier.notifyTriggered(applicationContext, item)
            }
            for (posEvent in triggeredPositions) {
                AlertNotifier.notifyPositionEvent(applicationContext, posEvent)
            }
        }
        Result.success()
    }

    companion object {
        const val ALERT_STORE_FILENAME = "alert_rules.tsv"
        const val POSITION_STORE_FILENAME = "tracked_positions.tsv"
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
    const val EXTRA_OPEN_POSITIONS = "extra_open_positions"
    const val EXTRA_SYMBOL = "extra_symbol"

    fun ensureChannel(context: Context) {
        val mgr = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "조건 도달 · 보유 추적 알림",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "등록한 최적 조건 도달 또는 가상 보유 종목의 목표 달성·흐름 이탈을 일봉 기준으로 알려줍니다."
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
        val notifId = alert.id.hashCode() and 0x3FFFFFFF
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

    fun notifyPositionEvent(context: Context, triggered: TriggeredPositionAlert) {
        if (!hasNotificationPermission(context)) return
        ensureChannel(context)
        val pos = triggered.position
        val eval = triggered.evaluation

        val title = "${eval.status.emoji} ${pos.symbol.name} ${eval.status.label} (${eval.asOf})"
        val body = eval.headline
        val expanded = buildString {
            append(eval.headline)
            append("\n")
            append(eval.holdGuidance)
            append("\n보유 ${eval.tradingDaysHeld}/${pos.horizonDays}거래일 · 매수가 ")
            append(ResultFormatters.formatPrice(pos.entryPrice, pos.symbol.market))
            append(" → 현재 ")
            append(ResultFormatters.formatPrice(eval.currentPrice, pos.symbol.market))
        }

        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_POSITIONS, true)
            putExtra(EXTRA_SYMBOL, pos.symbol.symbol)
        }
        val notifId = 0x40000000 or (pos.id.hashCode() and 0x3FFFFFFF)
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
            .setStyle(NotificationCompat.BigTextStyle().bigText(expanded))
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()

        runCatching {
            NotificationManagerCompat.from(context).notify(notifId, notification)
        }
    }
}
