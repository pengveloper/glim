package com.glim.kit

/** 카메라가 주는 YUV 를 RGB 로. 색을 보는 앱이 씁니다. */
object Tint {
    data class Rgb(val r: Int, val g: Int, val b: Int)

    /** BT.601 전 범위. */
    fun rgb(y: Double, u: Double, v: Double): Rgb {
        val cb = u - 128.0; val cr = v - 128.0
        fun c(x: Double) = Math.round(x).toInt().coerceIn(0, 255)
        return Rgb(c(y + 1.402 * cr), c(y - 0.344136 * cb - 0.714136 * cr), c(y + 1.772 * cb))
    }
}
