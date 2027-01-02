package app.yuanque

import app.yuanque.data.EndClient
import app.yuanque.data.Lan
import app.yuanque.data.printOf
import app.yuanque.pair.Codes
import app.yuanque.pair.PairLink
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.qrcode.QRCodeWriter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PairLinkTest {
    private val text = "yuanque://pair?v=2&code=K7QMR2XW9D&name=%E4%B9%A6%E6%88%BF%E7%94%B5%E8%84%91&at=http%3A%2F%2F192.168.1.5%3A8787&at=http%3A%2F%2FDESKTOP-ABC.local%3A8787"
    private val link = PairLink("K7QMR2XW9D", "书房电脑", listOf("http://192.168.1.5:8787", "http://DESKTOP-ABC.local:8787"))

    @Test fun parse() {
        assertEquals(link, PairLink.parse(text))
        assertNull(PairLink.parse("https://example.com/pair?code=K7QMR2XW9D&at=http://192.168.1.5"))
        assertNull(PairLink.parse("yuanque://pair?code=K7QMR2XW9D"))
        assertNull(PairLink.parse("yuanque://pair?code=short&at=http://192.168.1.5:8787"))
        assertNull(PairLink.parse("随便写的"))
    }

    @Test fun code() {
        assertEquals("K7QMR2XW9D", PairLink.code(" k7qmr-2xw9d "))
        assertNull(PairLink.code("K7QMR2XW90"))
    }

    /** 带了指纹的，没加密的地址一个都不留；指纹写坏了就当认不出，不退回没加密的。 */
    @Test fun print() {
        val print = printOf(byteArrayOf(1, 2, 3))
        assertEquals(43, print.length)
        val both = "yuanque://pair?code=K7QMR2XW9D&at=http%3A%2F%2F192.168.1.5%3A8787&at=https%3A%2F%2F192.168.1.5%3A8788&fp="
        assertEquals(PairLink("K7QMR2XW9D", null, listOf("https://192.168.1.5:8788"), print), PairLink.parse(both + print))
        assertNull(PairLink.parse(both + "abc"))
        assertNull(PairLink.parse(both))
        assertNull(PairLink.parse("$text&fp=$print"))
    }

    /** 真的画一张二维码出来再认，正色反色都要认得出。 */
    @Test fun draw() {
        val size = 400
        val bits = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, mapOf(EncodeHintType.CHARACTER_SET to "UTF-8"))
        for ((ink, paper) in listOf(0xFF16181B.toInt() to -1, -1 to 0xFF16181B.toInt())) {
            val pixels = IntArray(size * size) { if (bits[it % size, it / size]) ink else paper }
            assertEquals(link, PairLink.parse(Codes.read(RGBLuminanceSource(size, size, pixels))!!))
        }
    }

    @Test fun whichAddressesNeedPermission() {
        listOf("http://192.168.1.5:8787", "http://10.0.0.2", "http://172.20.1.1:80", "http://PC.local:8787").forEach { assertTrue(it, Lan.near(it)) }
        listOf("https://home.example.com", "http://100.100.1.2:8787", "http://box.tail1234.ts.net", "http://172.40.1.1").forEach { assertFalse(it, Lan.near(it)) }
        assertEquals("192.168.1.5:8787", EndClient.host("http://192.168.1.5:8787"))
        assertEquals("home.example.com", EndClient.host("https://home.example.com"))
    }
}
