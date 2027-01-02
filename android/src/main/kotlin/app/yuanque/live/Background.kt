package app.yuanque.live

import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.yuanque.App
import app.yuanque.Model
import app.yuanque.data.Snapshot
import app.yuliang.forecast.Outlook
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.TimeUnit
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/** 没打开时也去拿数据。15 分钟是系统允许的最短间隔，省电模式下会更久。 */
class SyncWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        App.of(applicationContext).hub.sync(every = 15.minutes)
        return Result.success()
    }

    companion object {
        private val online = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

        fun schedule(context: Context) {
            WorkManager.getInstance(context).enqueueUniquePeriodicWork("sync", ExistingPeriodicWorkPolicy.KEEP, PeriodicWorkRequestBuilder<SyncWorker>(15, TimeUnit.MINUTES).setConstraints(online).build())
        }

        fun soon(context: Context) {
            WorkManager.getInstance(context).enqueueUniqueWork("sync now", ExistingWorkPolicy.KEEP, OneTimeWorkRequestBuilder<SyncWorker>().setConstraints(online).build())
        }
    }
}

/** 到了“用完”“重置”的那一刻，就算没有新数据，界面上的话也该变了。 */
object Bells {
    fun set(context: Context, s: Snapshot, now: Instant) {
        val alarms = context.getSystemService(AlarmManager::class.java)
        val bell = PendingIntent.getBroadcast(context, 0, Intent(context, Actions::class.java).setAction(Actions.TICK), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val windows = if (s.sample) emptyList() else s.overview(now).tools.flatMap { it.windows }
        val moments = windows.flatMap { w ->
            when (w.forecast.outlook) { Outlook.RUNS_OUT -> listOfNotNull(w.forecast.runsOutAt); Outlook.EXHAUSTED -> listOfNotNull(w.resetsAt); else -> emptyList() }
        } + listOfNotNull(s.settings.watching?.reset)
        // 晚几秒再算，免得正好卡在那一刻上
        val next = moments.filter { it > now }.minOrNull()?.plus(5.seconds)?.takeIf { it - now < 24.hours }
        if (next == null) { alarms.cancel(bell); return }
        // 正在倒数时，小组件上的“约 45 分钟”也要跟着走；手机睡着时不叫醒它
        val soon = now + 10.minutes
        if (next > soon) alarms.setWindow(AlarmManager.RTC, soon.toEpochMilliseconds(), 10.minutes.inWholeMilliseconds, bell)
        else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.toEpochMilliseconds(), bell)
    }
}

/** 通知上的按钮和定好的时间。 */
class Actions : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = App.of(context)
        val account = intent.data?.lastPathSegment
        val done = goAsync()
        app.scope.launch {
            try {
                withTimeoutOrNull(8.seconds) {
                    when (intent.action) {
                        WATCH -> if (account != null) {
                            Model.watch(app, account, true)
                            // 提醒已经办了，收起来
                            context.getSystemService(NotificationManager::class.java).let { m -> m.activeNotifications.filter { it.tag?.startsWith("$account ") == true }.forEach { m.cancel(it.tag, it.id) } }
                        }
                        UNWATCH -> if (account != null) Model.watch(app, account, false)
                        TICK -> { app.hub.tick(); SyncWorker.soon(context) }
                    }
                }
            } finally { done.finish() }
        }
    }

    companion object {
        const val WATCH = "app.yuanque.WATCH"
        const val UNWATCH = "app.yuanque.UNWATCH"
        const val TICK = "app.yuanque.TICK"

        fun pending(context: Context, action: String, account: String): PendingIntent = PendingIntent.getBroadcast(
            context, 0, Intent(context, Actions::class.java).setAction(action).setData(Uri.parse("yuanque://account/${Uri.encode(account)}")), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }
}
