package com.glim.ask

import android.content.Context
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * 설정 QR 읽기.
 *
 * 안경에는 키보드가 없으므로 모델 주소와 키는 QR로 들어옵니다. 휴대폰이나 PC에서
 * tools/setup-qr.html 을 열어 만든 QR을 보기만 하면 됩니다. 읽는 동안 사진은 저장하지 않고
 * 한 장씩 보고 버립니다.
 */
class Scan(private val ctx: Context, private val owner: LifecycleOwner) {

    private var provider: ProcessCameraProvider? = null
    private var pool: ExecutorService? = null
    private val reader = QRCodeReader()
    private var stopped = false

    /** @param found 설정을 읽었을 때 한 번만 부릅니다. @param bad 사람이 볼 수 있게 한 줄. */
    fun start(found: (Setup.Conf) -> Unit, bad: (String) -> Unit) {
        stopped = false
        val ex = Executors.newSingleThreadExecutor()
        pool = ex
        val future = ProcessCameraProvider.getInstance(ctx)
        future.addListener({
            try {
                val p = future.get()
                provider = p
                val analysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                analysis.setAnalyzer(ex) { image -> look(image, found, bad) }
                p.unbindAll()
                p.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, analysis)
            } catch (e: Exception) {
                bad("카메라를 열지 못했습니다")
            }
        }, ContextCompat.getMainExecutor(ctx))
    }

    fun stop() {
        stopped = true
        try { provider?.unbindAll() } catch (_: Exception) {}
        provider = null
        pool?.shutdown()
        pool = null
    }

    private var lastBad = 0L

    private fun look(image: ImageProxy, found: (Setup.Conf) -> Unit, bad: (String) -> Unit) {
        if (stopped) { image.close(); return }
        try {
            val plane = image.planes[0]
            val buf = plane.buffer
            val data = ByteArray(buf.remaining()).also { buf.get(it) }
            val w = image.width
            val h = image.height
            val source = PlanarYUVLuminanceSource(data, plane.rowStride, h, 0, 0, w, h, false)
            val text = reader.decode(
                BinaryBitmap(HybridBinarizer(source)),
                mapOf(DecodeHintType.TRY_HARDER to true),
            ).text

            when (val r = Setup.parse(text)) {
                is Setup.Result.Ok -> {
                    stop()
                    ContextCompat.getMainExecutor(ctx).execute { found(r.conf) }
                }
                is Setup.Result.Bad -> {
                    // QR 은 읽혔는데 우리 것이 아닌 경우. 너무 자주 알리지 않습니다.
                    val now = System.currentTimeMillis()
                    if (now - lastBad > 2000) {
                        lastBad = now
                        ContextCompat.getMainExecutor(ctx).execute { bad(r.reason) }
                    }
                }
            }
        } catch (e: Exception) {
            // QR 이 화면에 없는 보통의 경우. 아무 말도 하지 않습니다.
        } finally {
            // 다음 장을 깨끗한 상태로 보게 합니다.
            try { reader.reset() } catch (_: Exception) {}
            try { image.close() } catch (_: Exception) {}
        }
    }
}
