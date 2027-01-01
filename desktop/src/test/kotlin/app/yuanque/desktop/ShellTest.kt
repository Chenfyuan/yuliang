package app.yuanque.desktop

import app.yuanque.desktop.host.APP_VERSION
import app.yuanque.desktop.host.Home
import app.yuanque.desktop.shell.Shell
import app.yuanque.desktop.shell.SingleInstance
import app.yuanque.desktop.shell.TrayIcon
import app.yuanque.desktop.shell.X11
import app.yuanque.desktop.shell.systemLanguage
import app.yuanque.desktop.ui.Chrome
import app.yuliang.words.Language
import app.yuliang.words.W
import app.yuliang.words.Word
import java.awt.Font
import java.awt.Point
import java.awt.Rectangle
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ShellTest {
    private val words: List<Word> = W.entries + D.entries

    /** 两种语言要填的东西一样，少一个就会把 {name} 原样显示出来或者漏掉。 */
    @Test fun bothLanguagesFillTheSameMarks() {
        fun marks(text: String) = Regex("\\{(\\w+)}").findAll(text).map { it.groupValues[1] }.toSet()
        assertEquals(emptyList(), D.entries.filter { marks(it.zh) != marks(it.en) })
    }

    /** 带的字体是裁过的，界面上用到的字都要在里面，不然会换成系统里别的字体。重新裁：desktop/tools/fonts.py。 */
    @Test fun fontsHaveEveryCharacter() {
        fun font(name: String) = ShellTest::class.java.getResourceAsStream("/fonts/$name").use { Font.createFont(Font.TRUETYPE_FONT, it) }
        val (chinese, latin) = font("NotoSansSC.ttf") to font("Inter.ttf")
        val missing = words.flatMap { listOfNotNull(it.zh, it.en, it.one) }.joinToString("").toSet().filterNot { c -> if (c.code >= 0x2E80) chinese.canDisplay(c) else latin.canDisplay(c) }
        assertEquals(emptyList(), missing)
    }

    @Test fun titleBarFollowsTheDesktop() {
        assertEquals(emptyList<Chrome>() to listOf(Chrome.CLOSE), Shell.buttonsOf("appmenu:close"))
        assertEquals(listOf(Chrome.CLOSE, Chrome.MINIMIZE, Chrome.MAXIMIZE) to emptyList(), Shell.buttonsOf("close,minimize,maximize:"))
        assertEquals(emptyList<Chrome>() to listOf(Chrome.MINIMIZE, Chrome.MAXIMIZE, Chrome.CLOSE), Shell.buttonsOf(null))
        assertEquals(listOf(Chrome.CLOSE) to emptyList(), Shell.buttonsOf("close"))
    }

    @Test fun scalesLikeTheDesktop() {
        assertEquals(1 to 1f, X11.split(null, null))
        assertEquals(1 to 1f, X11.split(96f, null))
        assertEquals(1 to 1.5f, X11.split(144f, null))
        assertEquals(2 to 1f, X11.split(192f, 2f))
        assertEquals(2 to 1f, X11.split(96f, 2f))
        assertEquals(2 to 1.25f, X11.split(240f, null))
        assertEquals(1 to 1f, X11.split(72f, null))
    }

    @Test fun systemLanguageComesFromTheUsualPlaces() {
        fun of(vararg env: Pair<String, String>) = Language.of(systemLanguage(env.toMap()))
        assertEquals(Language.ZH, of("LANG" to "zh_CN.UTF-8"))
        assertEquals(Language.ZH, of("LANG" to "en_US.UTF-8", "LC_MESSAGES" to "zh_TW.UTF-8"))
        assertEquals(Language.EN, of("LANG" to "zh_CN.UTF-8", "LANGUAGE" to "en_US:zh_CN"))
        assertEquals(Language.EN, of("LANG" to "C.UTF-8", "LANGUAGE" to "zh_CN"))
        assertEquals(Language.EN, of("LANG" to "ja_JP.UTF-8"))
        assertEquals(Language.EN, of())
    }

    /** 面板贴着托盘那一侧，不出屏幕。 */
    @Test fun panelStaysOnScreen() {
        val area = Rectangle(0, 30, 1400, 840)
        assertEquals(Point(1032, 462), TrayIcon.place(1390, 890, 360, 400, area))
        assertEquals(Point(520, 38), TrayIcon.place(700, 10, 360, 400, area))
        assertEquals(Point(8, 30), TrayIcon.place(0, 890, 360, 900, area))
    }

    @Test fun trayIconHasEverySize() {
        val icons = TrayIcon.draw(42.0, dark = true, tint = null)
        assertTrue(icons.all { it.argb.size == it.width * it.height * 4 })
        // 顶上正中是圆环，剩得再少也有底圈
        fun alpha(left: Double?) = TrayIcon.draw(left, true, null).first { it.width == 64 }.let { it.argb[(8 * 64 + 34) * 4].toInt() and 255 }
        assertEquals(255, alpha(42.0))
        assertTrue(alpha(0.0) in 1..200)
        assertTrue(alpha(null) in 1..200)
    }

    @Test fun onlyOneRunsAtATime() {
        val home = Home(Files.createTempDirectory("single"))
        val first = SingleInstance(home)
        assertTrue(first.acquire())
        assertNull(first.asked())
        assertFalse(SingleInstance(home).acquire())
        assertEquals(SingleInstance.Asked.SHOW, first.asked())
        assertNull(first.asked())
        // 升级以后点图标的是新版本，旧的要让位
        home.write("show-window", "$APP_VERSION-next")
        assertEquals(SingleInstance.Asked.MAKE_WAY, first.asked())
    }
}
