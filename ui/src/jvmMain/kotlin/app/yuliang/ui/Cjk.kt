@file:OptIn(ExperimentalTextApi::class)

package app.yuliang.ui

import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.SystemFont
import org.jetbrains.skia.FontMgr

internal actual val cjkFamily: FontFamily? by lazy {
    val installed = FontMgr.default.run { (0 until familiesCount).map { getFamilyName(it) }.toSet() }
    listOf("PingFang SC", "Microsoft YaHei UI", "Microsoft YaHei", "Noto Sans SC", "Noto Sans CJK SC", "Source Han Sans SC", "WenQuanYi Micro Hei")
        .firstOrNull { it in installed }
        ?.let { name -> FontFamily(listOf(400, 500, 600).map { SystemFont(name, FontWeight(it)) }) }
}
