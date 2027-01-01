package app.yuanque.pair

import android.content.Context
import androidx.camera.compose.CameraXViewfinder
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceRequest
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.lifecycle.awaitInstance
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.LuminanceSource
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.awaitCancellation
import java.util.concurrent.Executors

/** 相机画面。看到二维码就把内容交出去，认不认得由外面说了算。画面只在手机上处理，不保存。 */
@Composable
fun Scanner(onText: (String) -> Unit, onBroken: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    var surface by remember { mutableStateOf<SurfaceRequest?>(null) }
    val found by rememberUpdatedState(onText)
    val broken by rememberUpdatedState(onBroken)
    LaunchedEffect(owner) {
        try { watch(context, owner, { surface = it }) { found(it) } } catch (e: CancellationException) { throw e } catch (_: Exception) { broken() }
    }
    surface?.let { CameraXViewfinder(it, modifier) }
}

private suspend fun watch(context: Context, owner: LifecycleOwner, onSurface: (SurfaceRequest) -> Unit, onText: (String) -> Unit) {
    val camera = ProcessCameraProvider.awaitInstance(context)
    val thread = Executors.newSingleThreadExecutor()
    val main = context.mainExecutor
    val preview = Preview.Builder().build().apply { setSurfaceProvider { onSurface(it) } }
    val analysis = ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
    analysis.setAnalyzer(thread) { image -> image.use { read(it)?.let { text -> main.execute { onText(text) } } } }
    try {
        camera.unbindAll()
        val side = if (camera.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)) CameraSelector.DEFAULT_BACK_CAMERA else CameraSelector.DEFAULT_FRONT_CAMERA
        camera.bindToLifecycle(owner, side, preview, analysis)
        awaitCancellation()
    } finally {
        camera.unbind(preview, analysis)
        thread.shutdown()
    }
}

private fun read(image: ImageProxy): String? {
    val plane = image.planes[0]
    val bytes = ByteArray(plane.buffer.remaining()).also(plane.buffer::get)
    val rows = minOf(image.height, (bytes.size + plane.rowStride - image.width) / plane.rowStride)
    return Codes.read(PlanarYUVLuminanceSource(bytes, plane.rowStride, rows, 0, 0, image.width, rows, false))
}

object Codes {
    private val hints = mapOf(DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE), DecodeHintType.CHARACTER_SET to "UTF-8", DecodeHintType.TRY_HARDER to true)

    /** 深色模式下电脑上的码可能是反色的，正着认不出就反过来再认一次。 */
    fun read(source: LuminanceSource): String? = attempt(source) ?: attempt(source.invert())

    private fun attempt(source: LuminanceSource): String? = runCatching { QRCodeReader().decode(BinaryBitmap(HybridBinarizer(source)), hints).text }.getOrNull()
}
