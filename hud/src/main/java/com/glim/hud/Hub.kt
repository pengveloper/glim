package com.glim.hud

import android.content.Context

/**
 * 휴대폰과 이어진 자리 하나를 앱 전체가 같이 씁니다.
 *
 * 전에는 화면이 떠 있을 때만 휴대폰과 이어져 있었습니다. 이제 다른 Glim 앱이 자리를
 * 물어 올 때도 이어져 있어야 하므로, 화면과 따로 살아 있는 한 자리에 둡니다.
 * 화면이 없는 동안 온 알림은 몇 개만 들고 있다가 화면이 돌아오면 넘깁니다.
 */
object Hub {

    private var link: Link? = null
    private var watcher: Link.Watcher? = null
    private val missed = ArrayList<Note.Item>()

    /** 휴대폰이 마지막으로 알려 준 자리: "위도 경도 오차 시각(ms)". */
    @Volatile var spot: String? = null

    @Volatile private var wantUntil = 0L

    /** 다른 앱이 방금 자리를 물었는지. 물은 뒤 15초 동안 참입니다. */
    val wanted: Boolean get() = System.currentTimeMillis() < wantUntil

    fun want() { wantUntil = System.currentTimeMillis() + 15_000L }

    /** 휴대폰을 받는 자리를 엽니다. 이미 열려 있으면 그것을. 못 열면 null. */
    @Synchronized fun link(ctx: Context): Link? {
        link?.let { return it }
        val l = Link(Store(ctx.applicationContext).key())
        val ok = l.start(object : Link.Watcher {
            override fun came(notes: List<Note.Item>) {
                val w = watcher
                if (w != null) w.came(notes) else synchronized(missed) {
                    missed.addAll(notes)
                    while (missed.size > Deck.KEEP) missed.removeAt(0)
                }
            }
            override fun linked(on: Boolean) { watcher?.linked(on) }
        })
        if (!ok) return null
        link = l
        return l
    }

    // ---- 다른 Glim 앱이 휴대폰에 시키는 일 ----

    private val results = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, String>>()

    /** 휴대폰으로 보낼 줄에 섭니다. @return 나중에 결과를 물을 표. 받는 자리를 못 열었으면 null. */
    fun send(ctx: Context, line: String): String? {
        if (line.isBlank() || line.length > 8000) return null
        val l = link(ctx) ?: return null
        val id = java.util.UUID.randomUUID().toString().take(12)
        l.push(Note.Do.Act(id, line))
        return id
    }

    /** 휴대폰이 알려 온 결과. */
    fun done(id: String, ok: Boolean, msg: String) {
        if (id.isBlank()) return
        val now = System.currentTimeMillis()
        results[id] = now to ((if (ok) "1 " else "0 ") + msg.take(200))
        results.entries.removeIf { now - it.value.first > 5 * 60_000L }
    }

    /** "1 말" 이면 했고 "0 말" 이면 못 했습니다. 아직이면 null. */
    fun result(id: String): String? = results[id]?.second

    /** 휴대폰이 방금까지 붙어 있었는지. */
    fun phoneOn(): Boolean = link?.let { System.currentTimeMillis() - it.phoneSeen < 90_000L } ?: false

    /** 화면이 뜨면 자기를 걸어 두고, 내려가면 null 로 풉니다. */
    fun watch(w: Link.Watcher?) {
        watcher = w
        if (w == null) return
        val got = synchronized(missed) { ArrayList(missed).also { missed.clear() } }
        if (got.isNotEmpty()) w.came(got)
    }
}
