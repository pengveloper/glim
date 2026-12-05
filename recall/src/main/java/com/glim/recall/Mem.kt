package com.glim.recall

import android.content.Context
import java.io.File

/**
 * 서비스와 화면이 같이 보는 기억. 한 프로세스 안에서만 살고, 화면 스레드에서만 만집니다.
 * 기록은 앱 안쪽의 파일 하나에 글로만 둡니다.
 */
object Mem {

    var all: List<Journal.Entry> = emptyList()
        private set
    var keepDays = 3
        private set
    var paused = false
        private set
    /** 왜 쉬고 있는지. 잘 돌고 있으면 빈 글. */
    var status = ""
    /** 켠 뒤로 본 장수. */
    var looks = 0

    /** 지금 찾고 있는 것. 찾는 중이 아니면 null. */
    var findTarget: String? = null
    var findSeen: Find.Seen? = null
    var findLooks = 0

    var onChange: (() -> Unit)? = null
    fun changed() { onChange?.invoke() }

    private var loaded = false
    private var dirty = false
    private var savedAt = 0L

    private fun file(ctx: Context) = File(ctx.filesDir, "journal.tsv")
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("recall", Context.MODE_PRIVATE)

    fun load(ctx: Context) {
        if (loaded) return
        loaded = true
        keepDays = prefs(ctx).getInt("keep", 3); paused = prefs(ctx).getBoolean("paused", false)
        val read = try { Journal.read(file(ctx).readText()) } catch (e: Exception) { emptyList() }
        all = Journal.expire(read, System.currentTimeMillis(), keepDays)
        dirty = all.size != read.size
    }

    fun add(ctx: Context, text: String, now: Long, lat: Double?, lon: Double?) {
        all = Journal.expire(Journal.add(all, text, now, lat, lon), now, keepDays)
        dirty = true
        // 한 줄마다 파일을 다시 쓰지 않습니다. 반 분에 한 번, 그리고 화면이나 서비스가 내려갈 때.
        if (now - savedAt > 30_000) save(ctx)
        changed()
    }

    fun forget(ctx: Context, since: Long) { all = Journal.forget(all, since); dirty = true; save(ctx); changed() }
    fun wipe(ctx: Context) { all = emptyList(); dirty = true; save(ctx); changed() }

    fun keep(ctx: Context, days: Int) {
        keepDays = days; prefs(ctx).edit().putInt("keep", days).apply()
        all = Journal.expire(all, System.currentTimeMillis(), days); dirty = true; save(ctx); changed()
    }

    fun pause(ctx: Context, on: Boolean) { paused = on; prefs(ctx).edit().putBoolean("paused", on).apply(); changed() }

    fun save(ctx: Context) {
        if (!dirty) return
        try { file(ctx).writeText(Journal.write(all)); dirty = false; savedAt = System.currentTimeMillis() } catch (e: Exception) {}
    }
}
