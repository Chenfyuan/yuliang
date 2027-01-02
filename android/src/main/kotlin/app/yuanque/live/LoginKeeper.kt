package app.yuanque.live

import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import app.yuanque.MainActivity
import app.yuanque.R
import app.yuanque.words.A
import app.yuanque.words.tight
import app.yuanque.words.wordingOf

/**
 * 网页登录时陪着。用户在浏览器里填账号，圆缺在后面听着等网页跳回来；系统会把退到后面的 App 冻住，
 * 一冻住网页就一直转圈。这段时间挂一条通知，系统就不冻它，点通知也能回来。
 * 系统只给三分钟，过了就把通知留在那里：点一下回到圆缺，等着的登录会接着走完。
 */
class LoginKeeper : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val say = wordingOf(this)
        val name = intent?.getStringExtra(NAME).orEmpty()
        val back = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java).setAction(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), PendingIntent.FLAG_IMMUTABLE)
        val note = NotificationCompat.Builder(this, Notices.LOGIN).setSmallIcon(R.drawable.notification).setColor(Notices.ACCENT)
            .setContentTitle(say[A.LOGIN_KEEP, "name" to name].tight()).setContentText(say[A.LOGIN_KEEP_NOTE]).setContentIntent(back)
            .setOngoing(true).setOnlyAlertOnce(true).setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE).build()
        runCatching { ServiceCompat.startForeground(this, ID, note, if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SHORT_SERVICE else 0) }.onFailure { stopSelf() }
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int) {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_DETACH)
        stopSelf()
    }

    companion object {
        private const val NAME = "name"
        private const val ID = 2

        /** 要在圆缺还在屏幕上时叫，退到后面就不让起了。 */
        fun start(context: Context, name: String) { runCatching { ContextCompat.startForegroundService(context, Intent(context, LoginKeeper::class.java).putExtra(NAME, name)) } }

        fun stop(context: Context) {
            context.stopService(Intent(context, LoginKeeper::class.java))
            NotificationManagerCompat.from(context).cancel(ID)
        }
    }
}
