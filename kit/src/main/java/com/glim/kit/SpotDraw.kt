package com.glim.kit

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface

/**
 * 자리에 붙은 점들을 렌즈에 그립니다. 시야 안의 것은 그 자리에 고리와 이름으로, 밖의 것은 가장자리의 화살표로.
 * 눈짓 스위치와 붙임쪽지가 같이 씁니다.
 */
class SpotDraw(private val density: Float) {

    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; typeface = Typeface.MONOSPACE; textAlign = Paint.Align.CENTER }
    private val path = Path()

    private fun dp(v: Float) = v * density

    fun label(c: Canvas, s: String, x: Float, y: Float, size: Float, color: Int, bold: Boolean = false, align: Paint.Align = Paint.Align.CENTER) {
        text.textSize = dp(size); text.color = color; text.isFakeBoldText = bold; text.textAlign = align
        c.drawText(s, x, y, text)
    }

    /** 가운데 겨냥점. */
    fun reticle(c: Canvas, w: Float, h: Float, hot: Boolean) {
        line.color = if (hot) LensActivity.HOT else LensActivity.DIM; line.strokeWidth = dp(1.5f)
        val r = dp(if (hot) 9f else 6f)
        c.drawCircle(w / 2, h / 2, r, line)
        c.drawLine(w / 2 - r - dp(5f), h / 2, w / 2 - r - dp(1f), h / 2, line)
        c.drawLine(w / 2 + r + dp(1f), h / 2, w / 2 + r + dp(5f), h / 2, line)
    }

    /**
     * @param focus 지금 보고 있는 점. 밝게 그립니다.
     * @param name 점마다 띄울 짧은 글.
     */
    fun spots(c: Canvas, eye: World.Eye, list: List<Spots.One>, focus: String?, name: (Spots.One) -> String) {
        for (o in list) {
            val d = World.Dir(o.az, o.alt)
            val p = eye.at(d)
            val on = o.id == focus
            val color = if (on) LensActivity.HOT else LensActivity.LENS
            if (p != null && eye.inside(p, -dp(8f))) {
                line.color = color; line.strokeWidth = dp(if (on) 2.4f else 1.6f)
                c.drawCircle(p.x, p.y, dp(if (on) 13f else 8f), line)
                fill.color = color
                c.drawCircle(p.x, p.y, dp(2.2f), fill)
                label(c, Lens.clip(name(o), 14), p.x, p.y - dp(if (on) 20f else 14f), if (on) 14f else 11f, color, bold = on)
            } else {
                val e = eye.edge(d, dp(16f)) ?: continue
                fill.color = LensActivity.DIM
                c.save(); c.translate(e.x, e.y); c.rotate(e.angle)
                path.reset(); path.moveTo(dp(9f), 0f); path.lineTo(-dp(5f), -dp(6f)); path.lineTo(-dp(5f), dp(6f)); path.close()
                c.drawPath(path, fill)
                c.restore()
            }
        }
    }

    /** 아래쪽에 가운데 맞춘 글줄들. 마지막 줄이 맨 아래. */
    fun foot(c: Canvas, w: Float, h: Float, rows: List<Pair<String, Int>>, size: Float = 13f) {
        var y = h - dp(10f) - (rows.size - 1) * dp(size) * 1.45f
        for ((s, color) in rows) { label(c, s, w / 2, y, size, color); y += dp(size) * 1.45f }
    }

    /** 위쪽 머리줄. */
    fun head(c: Canvas, w: Float, s: String, color: Int = LensActivity.DIM) = label(c, s, w / 2, dp(18f), 12f, color)
}
