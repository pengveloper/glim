package com.glim.price

import android.Manifest
import android.content.Context
import android.os.Bundle
import com.glim.kit.Eye
import com.glim.kit.Lens
import com.glim.kit.LensActivity
import com.glim.kit.Mind
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

/**
 * 값 바꾸기 — 가격표를 보고 탭하면 원으로, 내 단위로.
 *
 *   탭      지금 보는 것 바꾸기
 *   쓸기    결과가 많을 때 쪽 넘기기
 *   길게    "$" 를 어느 나라 달러로 볼지, 환율 다시 받기
 *
 * 글자는 모델이 읽고 셈은 안경이 합니다. 환율은 하루에 한 번 받아 두고,
 * 받지 못했으면 내장 어림값을 쓰면서 그렇다고 밝힙니다.
 */
class MainActivity : LensActivity() {

    private lateinit var eye: Eye
    private lateinit var mind: Mind
    private val keep by lazy { getSharedPreferences("price", Context.MODE_PRIVATE) }
    private var won: Map<String, Double> = Convert.ROUGH
    private var ratesAt = 0L
    private var plain = "USD"
    private var rows: List<String> = emptyList()
    private var page = 0
    private var working = ""
    private var why = ""

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        eye = Eye(this); mind = Mind(this)
        plain = keep.getString("plain", "USD") ?: "USD"
        Convert.rates(keep.getString("rates", null))?.let { won = it; ratesAt = keep.getLong("ratesAt", 0) }
        if (System.currentTimeMillis() - ratesAt > 20 * 3_600_000L) fetch()
        draw()
    }

    /** 환율은 열쇠 없이 받을 수 있는 공개 표에서. 원을 기준으로 받아 뒤집어 씁니다. */
    private fun fetch() {
        thread(isDaemon = true) { com.glim.kit.Hud.Work.job {
            val body = try {
                val c = URL("https://open.er-api.com/v6/latest/KRW").openConnection() as HttpURLConnection
                c.connectTimeout = 6000; c.readTimeout = 8000
                try { if (c.responseCode in 200..299) c.inputStream.bufferedReader().use { it.readText() } else null } finally { c.disconnect() }
            } catch (e: Exception) { null }
            val r = Convert.rates(body) ?: return@thread
            ui.post {
                won = r; ratesAt = System.currentTimeMillis()
                keep.edit().putString("rates", body).putLong("ratesAt", ratesAt).apply()
                redraw()
            }
        }}
    }

    override fun onResume() {
        super.onResume()
        need(Manifest.permission.CAMERA) { ok ->
            if (!ok) { why = "카메라 권한이 없으면 볼 수 없습니다"; draw() }
            else eye.start(ready = { }, fail = { why = it; draw() })
        }
    }

    override fun onPause() { eye.stop(); mind.cancel(); working = ""; super.onPause() }

    override fun tap() {
        if (working.isNotEmpty()) return
        why = ""; working = "보는 중…"; draw()
        eye.shot(ok = { jpeg ->
            working = "읽는 중…"; draw()
            mind.ask(Convert.SYSTEM, Convert.ASK, jpeg, tokens = 220, max = 600, to = object : Mind.To {
                override fun done(whole: String) {
                    working = ""
                    val out = ArrayList<String>()
                    for (line in whole.lines().map { it.trim() }.filter { it.isNotEmpty() && it != "없음" }) {
                        val found = Convert.all(line, won, plain)
                        if (found.isEmpty()) continue
                        out.add(Lens.clip(line))
                        for (f in found) out.add("  " + Lens.row(f.raw, "→ " + f.out, Lens.COLS - 2))
                        Convert.perWeight(line, won, plain)?.let { out.add("  $it") }
                    }
                    rows = out; page = 0
                    if (out.isEmpty()) why = "가격이나 단위가 붙은 숫자를 찾지 못했습니다. 가까이서 다시"
                    draw()
                }
                override fun failed(reason: String) { working = ""; why = reason; draw() }
            })
        }, fail = { working = ""; why = it; draw() })
    }

    private fun pages() = Lens.pages(rows, Lens.LINES)
    override fun next() { if (page + 1 < pages().size) { page++; draw() } }
    override fun prev() { if (page > 0) { page--; draw() } }

    override fun hold() {
        val items = ArrayList<Pair<String, () -> Unit>>()
        for (code in listOf("USD", "AUD", "CAD", "SGD", "HKD", "TWD", "NZD")) if (code != plain)
            items.add("\"$\" 를 ${Convert.MONEY.first { it.code == code }.say}로 보기" to { plain = code; keep.edit().putString("plain", code).apply(); draw() })
        items.add("환율 다시 받기" to { fetch() })
        tools("값 바꾸기", extra = items)
    }

    override fun draw() {
        val rate = if (ratesAt == 0L) "어림 환율(정확하지 않음)" else "환율 " + SimpleDateFormat("M월 d일", Locale.KOREA).format(Date(ratesAt))
        val usd = won[plain]?.let { "1${Convert.MONEY.first { m -> m.code == plain }.say} = ${Convert.won(it)}" } ?: ""
        if (working.isNotEmpty()) { paint("◆ 값 바꾸기", working, "", "가격표가 가운데 오게 보세요"); return }
        if (why.isNotEmpty()) { paint("▲ 값 바꾸기", why, "", "탭: 다시", hot = true); return }
        if (rows.isEmpty()) {
            paint("◆ 값 바꾸기", "가격표나 단위를 보고 탭", "달러·유로·엔·위안·바트… → 원\n파운드·온스·마일·피트·화씨 → 우리 단위", "$usd · $rate")
            return
        }
        val ps = pages()
        paint("◆ 값 바꾸기" + Lens.pageNo(page, ps.size).let { if (it.isEmpty()) "" else " · $it" }, "",
            ps[page.coerceIn(0, ps.size - 1)], "탭: 다시 보기 · $rate", hot = ratesAt == 0L)
    }
}
