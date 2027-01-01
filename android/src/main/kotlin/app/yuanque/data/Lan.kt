package app.yuanque.data

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import io.ktor.http.Url

/** 安卓 17 起，连局域网里的设备要用户点头，没点头时连接会一直等到超时。 */
object Lan {
    const val PERMISSION = "android.permission.ACCESS_LOCAL_NETWORK"

    /** 是不是局域网地址。Tailscale 走的是 VPN，不算。 */
    fun near(address: String): Boolean {
        val host = runCatching { Url(address).host }.getOrDefault("")
        return host.endsWith(".local", true) || Regex("""(10|192\.168|172\.(1[6-9]|2\d|3[01])|169\.254)\..*""").matches(host)
    }

    private fun granted(context: Context) = Build.VERSION.SDK_INT < 37 || context.checkSelfPermission(PERMISSION) == PackageManager.PERMISSION_GRANTED

    /** 这几个地址里有没有因为没点头而连不了的。 */
    fun missing(context: Context, at: List<String>): Boolean = !granted(context) && at.any(::near)

    fun allows(context: Context, address: String): Boolean = granted(context) || !near(address)
}
