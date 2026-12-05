package com.glim.timer

import com.glim.kit.Lens

/** 여러 개가 같이 도는 타이머들. 시각은 모두 부팅 뒤 흐른 ms 입니다. */
object Timers {

    /** 끝난 타이머는 이만큼 '끝남' 으로 남아 있다가 사라집니다(ms). */
    const val LINGER_MS = 60_000L
    const val MAX = 8

    /**
     * @param endAt 끝나는 때. @param left 멈춰 있으면 남은 ms, 아니면 −1. @param rung 끝났다고 알렸는지.
     */
    data class One(val id: Int, val label: String, val total: Long, val endAt: Long, val left: Long = -1, val rung: Boolean = false) {
        val paused: Boolean get() = left >= 0
        fun remain(now: Long): Long = if (paused) left else (endAt - now).coerceAtLeast(0)
        fun done(now: Long): Boolean = !paused && now >= endAt
    }

    data class State(val all: List<One> = emptyList(), val next: Int = 1)

    fun add(st: State, label: String, secs: Int, now: Long): State {
        val name = label.ifBlank { "타이머 ${st.next}" }
        val t = One(st.next, name, secs * 1000L, now + secs * 1000L)
        return State((st.all + t).takeLast(MAX), st.next + 1)
    }

    /** @return 새 상태와, 방금 끝나서 알려야 할 것들. */
    fun tick(st: State, now: Long): Pair<State, List<One>> {
        val rang = ArrayList<One>()
        val all = st.all.mapNotNull { t ->
            when {
                t.done(now) && !t.rung -> t.copy(rung = true).also { rang.add(it) }
                t.done(now) && now - t.endAt > LINGER_MS -> null
                else -> t
            }
        }
        return st.copy(all = all) to rang
    }

    fun toggle(st: State, id: Int, now: Long): State = st.copy(all = st.all.map { t ->
        when {
            t.id != id || t.done(now) -> t
            t.paused -> t.copy(endAt = now + t.left, left = -1)
            else -> t.copy(left = t.remain(now))
        }
    })

    fun more(st: State, id: Int, secs: Int, now: Long): State = st.copy(all = st.all.map { t ->
        when {
            t.id != id -> t
            t.paused -> t.copy(left = t.left + secs * 1000L, total = t.total + secs * 1000L)
            // 끝난 것에 더하면 지금부터 다시 갑니다.
            t.done(now) -> t.copy(endAt = now + secs * 1000L, total = secs * 1000L, rung = false)
            else -> t.copy(endAt = t.endAt + secs * 1000L, total = t.total + secs * 1000L)
        }
    })

    fun drop(st: State, id: Int): State = st.copy(all = st.all.filter { it.id != id })

    /** 이름으로 지웁니다. 이름이 비면 가장 늦게 넣은 것. @return 지운 것이 없으면 그대로. */
    fun cancel(st: State, name: String): State {
        val hit = if (name.isBlank()) st.all.lastOrNull() else st.all.lastOrNull { it.label.contains(name) || name.contains(it.label) }
        return if (hit == null) st else drop(st, hit.id)
    }

    /** 곧 끝날 것부터. 멈춘 것은 뒤로. */
    fun sorted(st: State, now: Long): List<One> =
        st.all.sortedWith(compareBy<One> { if (it.paused) 1 else 0 }.thenBy { it.remain(now) })

    fun row(t: One, now: Long, picked: Boolean, cols: Int = Lens.COLS): String {
        val right = when {
            t.done(now) -> "끝남"
            t.paused -> "⏸ " + Lens.clock((t.left + 999) / 1000)
            else -> Lens.clock((t.remain(now) + 999) / 1000)
        }
        return Lens.row((if (picked) "▸ " else "  ") + t.label, right, cols)
    }

    /** 가장 먼저 끝날 것의 남은 시간. 큰 글자로 띄웁니다. */
    fun soonest(st: State, now: Long): One? = st.all.filter { !it.paused && !it.done(now) }.minByOrNull { it.remain(now) }
}
