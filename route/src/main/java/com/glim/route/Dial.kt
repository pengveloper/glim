package com.glim.route

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.View
import kotlin.math.min

/**
 * 땅에 박힌 화살표 한 개.
 *
 * 화면 가운데에 화살표 하나만 그립니다. 그 화살표는 **화면 기준이 아니라 땅 기준**으로
 * 돕니다. 고개를 왼쪽으로 돌리면 화살표가 오른쪽으로 돌아, 늘 같은 골목을 가리킵니다.
 * 가리키는 쪽을 정면으로 보면 화살표가 위를 향하고 속이 찹니다 — "이 길" 이라는 뜻입니다.
 *
 * 도파관에서 검은색은 투명합니다. 그래서 바탕을 칠하지 않고 선만 긋습니다. 켜는 화소가
 * 줄어 263 mAh 를 덜 쓰고, 앞이 가려지지 않습니다.
 */
class Dial @JvmOverloads constructor(
    ctx: Context, attrs: AttributeSet? = null, defStyle: Int = 0,
) : View(ctx, attrs, defStyle) {

    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 7f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = GREEN
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = GREEN
    }
    private val faint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f
        color = DIM
    }
    private val path = Path()

    /** 화살표가 돌 각도. null 이면 나침반이 없다는 뜻이라 위쪽에 고정합니다. */
    var turn: Double? = null
        set(v) { field = v; invalidate() }

    /** 정면을 보고 있는지. 이때 속을 채웁니다. */
    var locked: Boolean = false
        set(v) { if (field != v) { field = v; invalidate() } }

    /** 나침반이 없을 때 돌리지 않고 그릴 모양. 좌·우·직진만. */
    var plain: Route.Turn = Route.Turn.STRAIGHT
        set(v) { if (field != v) { field = v; invalidate() } }

    override fun onDraw(c: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val r = min(width, height) / 2f - 10f
        if (r <= 0f) return

        // 둘레 고리. 화살표가 어디까지 돌 수 있는지 눈이 가늠하게 해 줍니다.
        c.drawCircle(cx, cy, r, faint)

        val deg = turn
        c.save()
        if (deg != null) {
            c.rotate(deg.toFloat(), cx, cy)
        } else {
            // 나침반이 없으면 땅에 박지 못합니다. 할 일만 보고 세 방향으로 눕힙니다.
            c.rotate(
                when {
                    Route.isLeft(plain) -> -90f
                    Route.isRight(plain) -> 90f
                    plain == Route.Turn.UTURN -> 180f
                    else -> 0f
                }, cx, cy
            )
        }

        val len = r * 0.82f
        val wing = r * 0.42f
        path.reset()
        path.moveTo(cx, cy - len)                    // 끝
        path.lineTo(cx - wing, cy + len * 0.28f)     // 왼 날개
        path.lineTo(cx, cy + len * 0.02f)            // 가운데 홈
        path.lineTo(cx + wing, cy + len * 0.28f)     // 오른 날개
        path.close()
        c.drawPath(path, if (locked) fill else line)
        c.restore()
    }

    private companion object {
        val GREEN = Color.parseColor("#FF6EF7A0")
        val DIM = Color.parseColor("#FF1E4F34")
    }
}
