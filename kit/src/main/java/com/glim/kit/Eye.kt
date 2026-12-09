package com.glim.kit

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureFailure
import android.hardware.camera2.CaptureRequest
import android.media.Image
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.util.Size
import kotlin.math.abs

/**
 * 안경 카메라. 한 장 찍기([shot])와, 가운데가 무슨 색인지 계속 보기([start] 의 onFrame).
 *
 * 렌즈에는 미리보기를 띄우지 않습니다 — 보고 있는 것이 곧 찍히는 것이라 필요가 없고,
 * 화소를 켜는 만큼 배터리가 닳습니다. 찍은 것은 넘겨주고 나면 들고 있지 않습니다.
 */
class Eye(private val ctx: Context) {

    /**
     * 한 장에서 뽑은 것. 그림 자체는 넘기지 않습니다.
     * @param rgb 가운데 작은 네모의 색. @param luma 그 밝기(0~255).
     * @param sig 화면을 가로 여덟, 세로 여섯으로 나눈 칸마다의 밝기. 장면이 바뀌었는지 볼 때 씁니다.
     */
    class Frame(val rgb: Tint.Rgb, val luma: Double, val sig: IntArray)

    companion object {
        const val SIG_W = 8
        const val SIG_H = 6
    }

    private val ui = Handler(Looper.getMainLooper())
    private var thread: HandlerThread? = null
    private var bg: Handler? = null
    private var cam: CameraDevice? = null
    private var session: CameraCaptureSession? = null
    private var stills: ImageReader? = null
    private var frames: ImageReader? = null
    private var openedAt = 0L
    private var orient = 0
    private var lastFrame = 0L
    @Volatile private var want: ((ByteArray) -> Unit)? = null
    @Volatile private var onFrame: ((Frame) -> Unit)? = null
    private var onLost: (() -> Unit)? = null

    val ready: Boolean get() = session != null

    /** 이미 켜 둔 카메라에서 장면 지문 받기를 켜거나 끕니다(다시 열지 않고). */
    fun watch(f: ((Frame) -> Unit)?) { onFrame = f }

    private fun pick(sizes: Array<Size>?, area: Int): Size =
        sizes?.minByOrNull { abs(it.width * it.height - area) } ?: Size(640, 480)

    /**
     * @param onFrame 주면 초당 열 번쯤 가운데 색과 장면의 지문을 알려 줍니다.
     * @param lost 켜진 뒤에 카메라를 빼앗겼을 때(다른 앱이 카메라를 열었을 때). 오래 켜 두는 쪽이 다시 열 때 씁니다.
     */
    @SuppressLint("MissingPermission")
    fun start(onFrame: ((Frame) -> Unit)? = null, lost: (() -> Unit)? = null, ready: () -> Unit, fail: (String) -> Unit) {
        stop()
        this.onFrame = onFrame; this.onLost = lost
        val cm = ctx.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val id = try {
            cm.cameraIdList.firstOrNull {
                cm.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
            } ?: cm.cameraIdList.firstOrNull()
        } catch (e: Exception) { null }
        if (id == null) { fail("카메라가 없습니다"); return }
        try {
            val ch = cm.getCameraCharacteristics(id)
            orient = ch.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 0
            val map = ch.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
            val big = pick(map?.getOutputSizes(ImageFormat.JPEG), 1280 * 960)
            val small = pick(map?.getOutputSizes(ImageFormat.YUV_420_888), 320 * 240)
            val t = HandlerThread("glim-eye").also { it.start() }
            thread = t
            val h = Handler(t.looper); bg = h

            stills = ImageReader.newInstance(big.width, big.height, ImageFormat.JPEG, 2).apply {
                setOnImageAvailableListener({ r ->
                    val img = try { r.acquireLatestImage() } catch (e: Exception) { null }
                    if (img != null) {
                        val buf = img.planes[0].buffer
                        val bytes = ByteArray(buf.remaining()); buf.get(bytes); img.close()
                        val w = want; want = null
                        if (w != null) ui.post { w(bytes) }
                    }
                }, h)
            }
            frames = ImageReader.newInstance(small.width, small.height, ImageFormat.YUV_420_888, 2).apply {
                setOnImageAvailableListener({ r ->
                    val img = try { r.acquireLatestImage() } catch (e: Exception) { null }
                    if (img != null) {
                        val f = this@Eye.onFrame
                        val now = SystemClock.elapsedRealtime()
                        if (f != null && now - lastFrame >= 100) {
                            lastFrame = now
                            val fr = try { center(img) } catch (e: Exception) { null }
                            if (fr != null) ui.post { f(fr) }
                        }
                        img.close()
                    }
                }, h)
            }
            cm.openCamera(id, object : CameraDevice.StateCallback() {
                override fun onOpened(c: CameraDevice) { cam = c; begin(c, ready, fail) }
                override fun onDisconnected(c: CameraDevice) {
                    val was = session != null
                    c.close(); cam = null; session = null
                    if (was) ui.post { onLost?.invoke() }
                }
                override fun onError(c: CameraDevice, e: Int) {
                    c.close(); cam = null; session = null
                    ui.post { fail("카메라를 열지 못했습니다 ($e)") }
                }
            }, h)
        } catch (e: SecurityException) {
            fail("카메라 권한이 없습니다")
        } catch (e: Exception) {
            fail("카메라를 열지 못했습니다")
        }
    }

    private fun begin(c: CameraDevice, ready: () -> Unit, fail: (String) -> Unit) {
        val a = stills?.surface; val b = frames?.surface
        if (a == null || b == null) { ui.post { fail("카메라를 준비하지 못했습니다") }; return }
        try {
            @Suppress("DEPRECATION")
            c.createCaptureSession(listOf(a, b), object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(s: CameraCaptureSession) {
                    try {
                        // 밝기와 색이 자리를 잡도록 작은 화면을 계속 돌려 둡니다.
                        val req = c.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                            addTarget(b)
                            set(CaptureRequest.CONTROL_MODE, CameraMetadata.CONTROL_MODE_AUTO)
                        }
                        s.setRepeatingRequest(req.build(), null, bg)
                        session = s
                        openedAt = SystemClock.elapsedRealtime()
                        ui.post(ready)
                    } catch (e: Exception) { ui.post { fail("카메라를 준비하지 못했습니다") } }
                }
                override fun onConfigureFailed(s: CameraCaptureSession) { ui.post { fail("카메라를 준비하지 못했습니다") } }
            }, bg)
        } catch (e: Exception) { ui.post { fail("카메라를 준비하지 못했습니다") } }
    }

    /** 한 장. JPEG 그대로 화면 스레드로 넘깁니다. */
    fun shot(ok: (ByteArray) -> Unit, fail: (String) -> Unit) {
        val c = cam; val s = session; val st = stills; val h = bg
        if (c == null || s == null || st == null || h == null) { fail("카메라가 아직 준비되지 않았습니다"); return }
        val go = Runnable {
            try {
                want = ok
                val req = c.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
                    addTarget(st.surface)
                    set(CaptureRequest.CONTROL_MODE, CameraMetadata.CONTROL_MODE_AUTO)
                    set(CaptureRequest.JPEG_QUALITY, 85.toByte())
                    set(CaptureRequest.JPEG_ORIENTATION, orient)
                }
                s.capture(req.build(), object : CameraCaptureSession.CaptureCallback() {
                    override fun onCaptureFailed(s: CameraCaptureSession, r: CaptureRequest, f: CaptureFailure) {
                        want = null
                        ui.post { fail("찍지 못했습니다") }
                    }
                }, h)
            } catch (e: Exception) {
                want = null
                ui.post { fail("찍지 못했습니다") }
            }
        }
        // 켜자마자 찍으면 어둡습니다. 밝기가 자리 잡을 틈을 줍니다.
        val wait = 700 - (SystemClock.elapsedRealtime() - openedAt)
        if (wait > 0) h.postDelayed(go, wait) else h.post(go)
    }

    private fun center(img: Image): Frame {
        val w = img.width; val h = img.height
        val bw = (w / 8).coerceAtLeast(4); val bh = (h / 8).coerceAtLeast(4)
        val x0 = (w - bw) / 2; val y0 = (h - bh) / 2
        val yP = img.planes[0]; val uP = img.planes[1]; val vP = img.planes[2]
        var ys = 0.0; var n = 0
        var y = y0
        while (y < y0 + bh) {
            var x = x0
            while (x < x0 + bw) { ys += yP.buffer.get(y * yP.rowStride + x * yP.pixelStride).toInt() and 0xFF; n++; x += 2 }
            y += 2
        }
        var us = 0.0; var vs = 0.0; var m = 0
        var cy = y0 / 2
        while (cy < (y0 + bh) / 2) {
            var cx = x0 / 2
            while (cx < (x0 + bw) / 2) {
                us += uP.buffer.get(cy * uP.rowStride + cx * uP.pixelStride).toInt() and 0xFF
                vs += vP.buffer.get(cy * vP.rowStride + cx * vP.pixelStride).toInt() and 0xFF
                m++; cx++
            }
            cy++
        }
        val yy = if (n > 0) ys / n else 0.0
        // 장면의 지문: 칸마다 몇 점만 찍어 평균 냅니다.
        val sig = IntArray(SIG_W * SIG_H)
        val cw = w / SIG_W; val ch = h / SIG_H
        for (gy in 0 until SIG_H) for (gx in 0 until SIG_W) {
            var s = 0; var k = 0
            var py = gy * ch + ch / 6
            while (py < (gy + 1) * ch) {
                var px = gx * cw + cw / 6
                while (px < (gx + 1) * cw) { s += yP.buffer.get(py * yP.rowStride + px * yP.pixelStride).toInt() and 0xFF; k++; px += (cw / 3).coerceAtLeast(1) }
                py += (ch / 3).coerceAtLeast(1)
            }
            sig[gy * SIG_W + gx] = if (k > 0) s / k else 0
        }
        return Frame(Tint.rgb(yy, if (m > 0) us / m else 128.0, if (m > 0) vs / m else 128.0), yy, sig)
    }

    fun stop() {
        want = null; onFrame = null; onLost = null
        try { session?.close() } catch (e: Exception) {}
        try { cam?.close() } catch (e: Exception) {}
        try { stills?.close() } catch (e: Exception) {}
        try { frames?.close() } catch (e: Exception) {}
        session = null; cam = null; stills = null; frames = null
        try { thread?.quitSafely() } catch (e: Exception) {}
        thread = null; bg = null
    }
}
