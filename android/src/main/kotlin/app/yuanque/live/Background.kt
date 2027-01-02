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
import app.yuanque.data.Renewal
import app.yuanque.data.Snapshot
import app.yuliang.forecast.Outlook
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atTime
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import java.util.concurrent.TimeUnit
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/** 没打开时也去拿数据。15 分钟是系统允许的最短间隔，省电模式下会更久。 */
class SyncWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val hub = App.of(applicationContext).hub
        // 没网就不去碰，等有网了马上补一次
        if (hub.online) hub.sync(every = 15.minutes) else { hub.tick(); enqueue(applicationContext, "sync back", online) }
        return Result.success()
    }

    companion object {
        /**
         * 系统说的“有网”要先连得上它自己的检测网址，连不上的（有的地区、公司网、代理后面）永远不算。
         * 所以平时不设这个条件，到点就跑，跑起来自己看有没有连着网。
         */
        private val online = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

        /** 用 UPDATE，从以前的版本升级上来的也会换成新的条件。 */
        fun schedule(context: Context) {
            WorkManager.getInstance(context).enqueueUniquePeriodicWork("sync", ExistingPeriodicWorkPolicy.UPDATE, PeriodicWorkRequestBuilder<SyncWorker>(15, TimeUnit.MINUTES).build())
            // 以前版本留下的那一份还带着老条件，可能永远等不到
            WorkManager.getInstance(context).cancelUniqueWork("sync now")
        }

        fun soon(context: Context) = enqueue(context, "sync soon", Constraints.NONE)

        private fun enqueue(context: Context, name: String, on: Constraints) {
            WorkManager.getInstance(context).enqueueUniqueWork(name, ExistingWorkPolicy.KEEP, OneTimeWorkRequestBuilder<SyncWorker>().setConstraints(on).build())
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
        } + listOfNotNull(s.settings.watching?.reset) + renewals(s, now)
        // 晚几秒再算，免得正好卡在那一刻上
        val next = moments.filter { it > now }.minOrNull()?.plus(5.seconds)?.takeIf { it - now < 24.hours }
        if (next == null) { alarms.cancel(bell); return }
        // 正在倒数时，小组件上的“约 45 分钟”也要跟着走；手机睡着时不叫醒它
        val soon = now + 10.minutes
        if (next > soon) alarms.setWindow(AlarmManager.RTC, soon.toEpochMilliseconds(), 10.minutes.inWholeMilliseconds, bell)
        else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.toEpochMilliseconds(), bell)
    }
}

/** 套餐到期提醒该响的那几个早上。后台任务被系统推迟时，靠它准时醒来。 */
private fun renewals(s: Snapshot, now: Instant, zone: TimeZone = TimeZone.currentSystemDefault()): List<Instant> = if (s.sample) emptyList() else
    now.toLocalDateTime(zone).date.let { today -> s.settings.renewals.values.mapNotNull { it.call(today)?.atTime(Renewal.HOUR, 0)?.toInstant(zone) } }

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
