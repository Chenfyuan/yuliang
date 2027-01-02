package app.yuanque.live

import android.content.Context
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import app.yuanque.MainActivity
import app.yuanque.R
import app.yuanque.data.Snapshot
import app.yuanque.words.A
import app.yuanque.words.wordingOf
import app.yuliang.words.W

/** 长按桌面图标出来的几样。都从 [MainActivity] 进，锁了圆缺的一样要先验指纹。 */
object Shortcuts {
    /** 现在摆着的是哪几样、哪种语言。没变就不去动，系统限制次数。 */
    private var shown: String? = null

    /** 还没加账户的只有“添加账户”，没有东西可刷新，也没有桌边画面可看。 */
    fun set(context: Context, s: Snapshot) {
        val say = wordingOf(context)
        val some = s.working && !s.sample
        val mark = "${say.language} $some"
        if (mark == shown) return
        val manager = context.getSystemService(ShortcutManager::class.java) ?: return
        fun one(id: String, action: String, title: String, icon: Int, rank: Int) =
            ShortcutInfo.Builder(context, id).setShortLabel(title).setIcon(Icon.createWithResource(context, icon)).setRank(rank).setIntent(MainActivity.intent(context).setAction(action)).build()
        val all = listOfNotNull(
            if (some) one("refresh", MainActivity.REFRESH, say[W.BUTTON_REFRESH], R.drawable.s_refresh, 0) else null,
            one("add", MainActivity.ADD, say[W.PAGE_ADD_ACCOUNT], R.drawable.s_plus, 1),
            if (some) one("desk", MainActivity.DESK, say[A.DESK], R.drawable.s_desk, 2) else null,
        )
        // 有的桌面不支持，系统也可能说“改得太勤了”，那就下次数据变了再来
        runCatching { manager.dynamicShortcuts = all }.onSuccess { shown = mark }
    }
}
