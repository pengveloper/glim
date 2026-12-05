package com.glim.kit

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View

/**
 * 렌즈에 선을 긋는 자리. 글자로 안 되는 것(수평선, 바늘, 하늘)을 그릴 때 본문 자리에 얹습니다.
 * 채우지 않고 선으로만 그립니다 — 켜는 화소가 적을수록 앞이 잘 보이고 배터리가 덜 닳습니다.
 */
class Sketch(ctx: Context, private val draw: (Canvas, Float, Float, Paint) -> Unit) : View(ctx) {

    private val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = LensActivity.LENS
        style = Paint.Style.STROKE
        strokeWidth = 3f
        strokeCap = Paint.Cap.ROUND
        textSize = 28f
    }

    override fun onDraw(c: Canvas) {
        pen.color = LensActivity.LENS; pen.style = Paint.Style.STROKE; pen.strokeWidth = 3f
        draw(c, width.toFloat(), height.toFloat(), pen)
    }
}
