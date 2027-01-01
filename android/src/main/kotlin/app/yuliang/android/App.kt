package app.yuliang.android

import android.Manifest
import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.glance.appwidget.updateAll
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.yuliang.forecast.Alert
import app.yuliang.forecast.Alerts
import java.util.concurrent.TimeUnit
import kotlin.time.Clock

open class App : Application() {
    val repository by lazy { Repository(this) }

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(CHANNEL, "额度提醒", NotificationManager.IMPORTANCE_DEFAULT))
        // 15 分钟是系统允许的最短间隔
        val request = PeriodicWorkRequestBuilder<SyncWorker>(15, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()
        WorkManager.getInstance(this).enqueueUniquePeriodicWork("sync", ExistingPeriodicWorkPolicy.KEEP, request)
    }

    /** 取数、刷新小组件、弹提醒。后台任务和打开 App 时走同一条路。 */
    suspend fun syncNow() {
        val alerts = repository.sync()
        refreshWidgets()
        alerts.forEach(::notify)
    }

    suspend fun refreshWidgets() {
        QuotaWidget(compact = true).updateAll(this)
        QuotaWidget(compact = false).updateAll(this)
    }

    private fun notify(alert: Alert) {
        if (android.os.Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val now = Clock.System.now()
        val (title, text) = Alerts.text(alert, repository.overview(now), now)
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val note = NotificationCompat.Builder(this, CHANNEL).setSmallIcon(R.drawable.notification)
            .setContentTitle(title).setContentText(text).setContentIntent(open).setAutoCancel(true).build()
        // 同一个窗口的新提醒盖掉旧的，不堆成一串
        NotificationManagerCompat.from(this).notify(alert.provider.ordinal * 10 + alert.window.ordinal, note)
    }

    companion object {
        private const val CHANNEL = "alerts"
        fun of(context: Context): App = context.applicationContext as App
    }
}

class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        App.of(applicationContext).syncNow()
        return Result.success()
    }
}
