package com.glim.kit

import android.content.Context

/** 렌즈와 눈의 맞춤을 적어 둡니다. 한 번 맞추면 세상에 그림을 그리는 모든 앱이 같이 씁니다. */
object Fits {
    fun load(ctx: Context): World.Fit {
        val p = ctx.getSharedPreferences("glim-kit", Context.MODE_PRIVATE)
        return World.Fit(p.getFloat("fov", 25f).toDouble(), p.getFloat("pitch0", 0f).toDouble())
    }

    fun save(ctx: Context, fit: World.Fit) {
        ctx.getSharedPreferences("glim-kit", Context.MODE_PRIVATE).edit()
            .putFloat("fov", fit.fov.toFloat()).putFloat("pitch0", fit.pitch0.toFloat()).apply()
    }
}
