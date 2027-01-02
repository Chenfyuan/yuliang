package app.yuanque.live

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.IconCompat
import app.yuanque.MainActivity
import app.yuanque.R
import app.yuanque.data.Call
import app.yuanque.data.Snapshot
import app.yuanque.data.Urgent
import app.yuanque.data.accountOf
import app.yuanque.data.key
import app.yuanque.view.Telling
import app.yuanque.words.A
import app.yuanque.words.down
import app.yuanque.words.tight
import app.yuanque.words.wordingOf
import app.yuliang.forecast.AlertEngine
import app.yuliang.forecast.Outlook
import app.yuliang.model.Format
import app.yuliang.words.Language
import app.yuliang.words.W
import app.yuliang.words.Wording
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

/** 所有通知：到点的提醒，和用户点了“盯到重置”以后的倒计时。 */
object Notices {
    private const val ALERTS = "alerts"
    private const val WATCH = "watch"
    internal const val LOGIN = "login"
    private const val LIVE = 1

    fun channels(context: Context) {
        val say = wordingOf(context)
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(ALERTS, say[A.CHANNEL_ALERTS], NotificationManager.IMPORTANCE_DEFAULT).apply { description = say[A.CHANNEL_ALERTS_NOTE] })
        // 倒计时一直在更新，不出声
        manager.createNotificationChannel(NotificationChannel(WATCH, say[A.CHANNEL_WATCH], NotificationManager.IMPORTANCE_LOW).apply { description = say[A.CHANNEL_WATCH_NOTE]; setShowBadge(false) })
        manager.createNotificationChannel(NotificationChannel(LOGIN, say[A.CHANNEL_LOGIN], NotificationManager.IMPORTANCE_LOW).apply { description = say[A.CHANNEL_LOGIN_NOTE]; setShowBadge(false) })
    }

    private fun allowed(context: Context) = Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun open(context: Context, account: String, note: String? = null): PendingIntent =
        PendingIntent.getActivity(context, 0, MainActivity.intent(context, account).putExtra(MainActivity.NOTE, note).setData(Uri.parse("yuanque://account/${Uri.encode(account)}?${Uri.encode(note.orEmpty())}")), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    fun call(context: Context, s: Snapshot, calls: List<Call>, now: Instant) {
        if (calls.isEmpty() || !allowed(context)) return
        val say = wordingOf(context)
        // 同一件事的新提醒盖掉旧的，不堆成一串
        for (c in calls) NotificationManagerCompat.from(context).notify(tag(c), 0, note(context, s, c, say, now))
    }

    private fun tag(c: Call) = c.account.key + " " + when (c) { is Call.Near -> c.alert.window; is Call.Line -> c.window; is Call.Spare -> "spare"; is Call.Today -> "today"; is Call.Money -> "money"; is Call.Plan -> "plan"; is Call.Dead, is Call.Renew -> "key" }

    /** 换好了，那条就收起来。 */
    fun revived(context: Context, account: String) = NotificationManagerCompat.from(context).cancel("$account key", 0)

    internal fun note(context: Context, s: Snapshot, c: Call, say: Wording, now: Instant): Notification {
        val (title, text) = Telling(say).of(s, c, now)
        val id = c.account.key
        val reset = when (c) { is Call.Near -> c.alert.takeIf { it.level != AlertEngine.BACK }?.resetsAt; is Call.Line -> c.resetsAt; else -> null }
        return NotificationCompat.Builder(context, ALERTS).setSmallIcon(R.drawable.notification).setColor(ACCENT)
            .setContentTitle(title).setContentText(text).setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open(context, id, tag(c))).setAutoCancel(true).setCategory(if (c is Call.Dead) NotificationCompat.CATEGORY_ERROR else NotificationCompat.CATEGORY_STATUS)
            .apply {
                if (reset != null && reset > now && reset - now < 12.hours && s.settings.watching?.account != id) addAction(0, say[A.WATCH_START], Actions.pending(context, Actions.WATCH, id))
                if (c !is Call.Dead) addAction(0, say[A.OPEN], open(context, id, tag(c)))
            }.build()
    }

    /** 倒计时。安卓 16 起会升到锁屏最上面和状态栏上，更早的系统是一条不出声的常驻通知。 */
    fun live(context: Context, s: Snapshot, now: Instant) {
        val note = count(context, s, wordingOf(context), now)
        if (note == null) NotificationManagerCompat.from(context).cancel(LIVE) else if (allowed(context)) NotificationManagerCompat.from(context).notify(LIVE, note)
    }

    /** 没在盯、到点了，或者这个窗口已经提前重置，就没有倒计时。 */
    internal fun count(context: Context, s: Snapshot, say: Wording, now: Instant): Notification? {
        val w = s.settings.watching
        val account = w?.let { accountOf(it.account) }
        val overview = s.overview(now)
        val quota = overview.tool(account)?.windows?.firstOrNull { it.kind == w?.window }
        if (w == null || account == null || quota == null || w.reset <= now || s.sample || (quota.resetsAt?.let { it - w.reset > 10.minutes } == true)) return null
        val name = say.title(account)
        val out = quota.forecast.takeIf { it.outlook == Outlook.RUNS_OUT }?.runsOutAt
        val gone = quota.forecast.outlook == Outlook.EXHAUSTED
        val next = Urgent.next(s, overview, account, out ?: now)?.let(say::title)
        val resets = say.resets(w.reset, now)
        val title = when {
            gone -> say[A.LIVE_OUT, "name" to name, "back" to say[W.USABLE_AGAIN, "when" to say.whenAt(w.reset, now)].down()]
            out != null -> say[A.LIVE_RUNS_OUT, "name" to name, "out" to say.runsOut(out, now).down()]
            else -> say[A.LIVE_RUNS_OUT, "name" to name, "out" to resets.down()]
        }
        val left = say[A.LIVE_LEFT, "quota" to say.quota(w.window, account.provider), "left" to Format.percent(quota.leftPercent ?: 0.0)]
        val text = when {
            gone -> next?.let { say[W.HEADLINE_SWITCH_NOW, "name" to it].tight() } ?: resets
            out != null -> say.sentences(listOf(left, resets.down()).joinToString(if (say.language == Language.ZH) "，" else ", ") + say[A.SENTENCE_END], next?.let { say[W.HEADLINE_SWITCH_BETWEEN, "name" to it].tight() })
            else -> left
        }
        val total = ((w.reset - w.since).inWholeMinutes.toInt()).coerceAtLeast(2)
        val at = ((now - w.since).inWholeMinutes.toInt()).coerceIn(0, total)
        val gap = out?.let { (it - w.since).inWholeMinutes.toInt().coerceIn(1, total - 1) }
        val style = NotificationCompat.ProgressStyle().setProgress(at).setStyledByProgress(true)
        if (gap != null) style.addProgressSegment(NotificationCompat.ProgressStyle.Segment(gap).setColor(AMBER)).addProgressSegment(NotificationCompat.ProgressStyle.Segment(total - gap).setColor(GREY))
        else style.addProgressSegment(NotificationCompat.ProgressStyle.Segment(total).setColor(if (gone) GREY else ACCENT))
        style.addProgressPoint(NotificationCompat.ProgressStyle.Point(total).setColor(ACCENT))
        style.setProgressTrackerIcon(IconCompat.createWithResource(context, R.drawable.notification))
        // 数到用完的那一刻；已经用完就数到重置
        val target = out?.takeIf { it > now } ?: w.reset
        return NotificationCompat.Builder(context, WATCH).setSmallIcon(R.drawable.notification).setColor(ACCENT)
            .setContentTitle(title).setContentText(text).setStyle(style)
            .setWhen(target.toEpochMilliseconds()).setShowWhen(true).setUsesChronometer(true).setChronometerCountDown(true)
            .setOngoing(true).setOnlyAlertOnce(true).setRequestPromotedOngoing(true).setCategory(NotificationCompat.CATEGORY_STATUS).setVisibility(if (s.settings.lock) NotificationCompat.VISIBILITY_PRIVATE else NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(open(context, w.account)).setDeleteIntent(Actions.pending(context, Actions.UNWATCH, w.account))
            .setTimeoutAfter((w.reset - now).inWholeMilliseconds)
            .addAction(0, say[A.WATCH_STOP], Actions.pending(context, Actions.UNWATCH, w.account)).build()
    }

    internal const val ACCENT = 0xFF36618E.toInt()
    private const val AMBER = 0xFFB06A00.toInt()
    private const val GREY = 0xFF8D9199.toInt()
}
