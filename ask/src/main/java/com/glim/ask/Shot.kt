package com.glim.ask

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import android.content.Context
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executor

/**
 * 안경 카메라로 한 장 찍고, 보내기 좋게 줄이고, 렌즈에 보여 줄 작은 초록 그림을 만듭니다.
 *
 * 12MP 원본을 그대로 보내면 느리고 배터리를 많이 씁니다. 긴 변 1024로 줄여 보냅니다.
 * 영상으로 들고 있지 않고 누를 때 한 장만 찍습니다. 찍은 사진은 보낸 뒤 들고 있지 않습니다.
 */
class Shot(private val ctx: Context, private val owner: LifecycleOwner) {

    private var capture: ImageCapture? = null
    private var provider: ProcessCameraProvider? = null
    private val main: Executor get() = ContextCompat.getMainExecutor(ctx)

    /** 카메라를 미리 붙여 둡니다. 탭했을 때 기다리지 않게 하려는 것입니다. */
    fun open(onFail: (String) -> Unit) {
        val future = ProcessCameraProvider.getInstance(ctx)
        future.addListener({
            try {
                val p = future.get()
                provider = p
                val cap = ImageCapture.Builder()
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                    .setTargetRotation(android.view.Surface.ROTATION_0)
                    .build()
                p.unbindAll()
                p.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, cap)
                capture = cap
            } catch (e: Exception) {
                onFail("카메라를 열지 못했습니다. 권한을 확인해 주세요")
            }
        }, main)
    }

    fun close() {
        try { provider?.unbindAll() } catch (_: Exception) {}
        capture = null
    }

    /** @param ok (보낼 JPEG, 렌즈에 띄울 작은 그림) */
    fun take(ok: (ByteArray, Bitmap) -> Unit, fail: (String) -> Unit) {
        val cap = capture ?: run { fail("카메라가 아직 준비되지 않았습니다"); return }
        cap.takePicture(main, object : ImageCapture.OnImageCapturedCallback() {
            override fun onCaptureSuccess(image: ImageProxy) {
                try {
                    val raw = image.planes[0].buffer.let { b -> ByteArray(b.remaining()).also { b.get(it) } }
                    val rot = image.imageInfo.rotationDegrees
                    image.close()
                    val big = BitmapFactory.decodeByteArray(raw, 0, raw.size)
                        ?: run { fail("사진을 읽지 못했습니다"); return }
                    val up = if (rot == 0) big else turn(big, rot)
                    val send = shrink(up, 1024)
                    val jpeg = ByteArrayOutputStream().also { send.compress(Bitmap.CompressFormat.JPEG, 80, it) }.toByteArray()
                    ok(jpeg, green(shrink(up, 240)))
                } catch (e: Exception) {
                    try { image.close() } catch (_: Exception) {}
                    fail("사진을 다루지 못했습니다")
                }
            }

            override fun onError(e: ImageCaptureException) {
                fail("찍지 못했습니다 (${e.imageCaptureError})")
            }
        })
    }

    companion object {
        fun turn(b: Bitmap, deg: Int): Bitmap =
            Bitmap.createBitmap(b, 0, 0, b.width, b.height, Matrix().apply { postRotate(deg.toFloat()) }, true)

        /** 긴 변을 [long]으로. 이미 작으면 그대로 둡니다. */
        fun shrink(b: Bitmap, long: Int): Bitmap {
            val m = maxOf(b.width, b.height)
            if (m <= long) return b
            val r = long.toFloat() / m
            return Bitmap.createScaledBitmap(b, (b.width * r).toInt().coerceAtLeast(1), (b.height * r).toInt().coerceAtLeast(1), true)
        }

        /**
         * 렌즈는 초록 한 색이라 사진을 그대로 띄우면 뭉갭니다. 밝기만 남기고
         * 오차 확산으로 점을 찍어 초록 두 단계로 만듭니다. 윤곽이 살아납니다.
         */
        fun green(src: Bitmap): Bitmap {
            val w = src.width
            val h = src.height
            val px = IntArray(w * h)
            src.getPixels(px, 0, w, 0, 0, w, h)

            val lum = FloatArray(w * h)
            for (i in px.indices) {
                val c = px[i]
                lum[i] = 0.299f * ((c shr 16) and 0xFF) + 0.587f * ((c shr 8) and 0xFF) + 0.114f * (c and 0xFF)
            }
            val on = 0xFF6EF7A0.toInt()
            val off = 0xFF04140B.toInt()
            for (y in 0 until h) for (x in 0 until w) {
                val i = y * w + x
                val old = lum[i]
                val new = if (old > 128f) 255f else 0f
                px[i] = if (new > 0f) on else off
                val err = old - new
                fun add(dx: Int, dy: Int, k: Float) {
                    val nx = x + dx; val ny = y + dy
                    if (nx in 0 until w && ny in 0 until h) lum[ny * w + nx] += err * k
                }
                add(1, 0, 7 / 16f); add(-1, 1, 3 / 16f); add(0, 1, 5 / 16f); add(1, 1, 1 / 16f)
            }
            return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
        }
    }
}
