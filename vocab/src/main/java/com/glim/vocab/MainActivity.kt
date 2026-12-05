package com.glim.vocab

import android.content.Context
import android.net.Uri
import android.os.Bundle
import com.glim.kit.Head
import com.glim.kit.Lens
import com.glim.kit.LensActivity
import com.glim.kit.Nod

/**
 * 단어장 — 끄덕이면 안다, 가로저으면 모른다.
 *
 * 낱말이 뜨면 뜻을 떠올려 보고, 탭해서 맞는지 본 뒤 고개로 답합니다.
 * 아는 것은 며칠 뒤에, 모르는 것은 십 분 뒤에 다시 나옵니다.
 *
 *   탭              뜻 보기
 *   끄덕임 / 앞으로  안다
 *   가로젓기 / 뒤로  모른다
 *   길게            도구
 *
 * '이름표' 앱에서 모은 낱말이 저절로 여기에 더해집니다.
 */
class MainActivity : LensActivity() {

    private val words: Uri = Uri.parse("content://com.glim.label.words/all")
    private lateinit var head: Head
    private val keep by lazy { getSharedPreferences("vocab", Context.MODE_PRIVATE) }
    private var all: List<Deck.Card> = emptyList()
    private var card: Deck.Card? = null
    private var shown = false
    private var nod = Nod.Watch()
    private var done = 0
    private var added = 0

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        head = Head(this)
        all = Deck.read(keep.getString("all", null))
        if (all.isEmpty()) all = Deck.merge(all, Deck.STARTER, System.currentTimeMillis())
        draw()
    }

    /** 이름표 앱이 모아 둔 낱말을 가져옵니다. 그 앱이 없으면 아무 일도 없습니다. */
    private fun pull() {
        val more = ArrayList<Pair<String, String>>()
        try {
            contentResolver.query(words, null, null, null, null)?.use { c ->
                while (c.moveToNext()) more.add(c.getString(0).orEmpty() to c.getString(1).orEmpty())
            }
        } catch (e: Exception) {}
        val before = all.size
        all = Deck.merge(all, more, System.currentTimeMillis())
        added = all.size - before
        if (added > 0) save()
    }

    private fun save() { keep.edit().putString("all", Deck.write(all)).apply() }

    private fun deal() {
        card = Deck.due(all, System.currentTimeMillis()).firstOrNull()
        shown = false; nod = Nod.Watch()
    }

    override fun onResume() {
        super.onResume()
        pull(); deal()
        head.start { look, t ->
            if (card == null || busy) return@start
            when (nod.feed(t, look.yaw, look.pitch)) {
                Nod.Sign.YES -> mark(true)
                Nod.Sign.NO -> mark(false)
                null -> {}
            }
        }
        draw()
    }

    override fun onPause() { head.stop(); super.onPause() }

    private fun mark(knew: Boolean) {
        val c = card ?: return
        all = Deck.replace(all, Deck.answer(c, knew, System.currentTimeMillis()))
        save(); done++
        deal(); draw()
    }

    override fun tap() { if (card != null) { shown = !shown; draw() } else { deal(); draw() } }
    override fun next() = mark(true)
    override fun prev() = mark(false)
    override fun hold() = tools("단어장", head, listOf(
        "처음부터 다시 배우기" to { all = all.map { it.copy(box = 0, due = 0) }; save(); deal(); draw() },
    ))

    override fun draw() {
        val now = System.currentTimeMillis()
        val left = Deck.due(all, now).size
        val c = card
        if (c == null) {
            paint("◆ 단어장 · ${all.size}장", "지금 볼 카드가 없습니다",
                listOf("다음 카드  " + Deck.nextIn(all, now), "칸마다     " + Deck.boxes(all).joinToString(" · "),
                    if (done > 0) "이번에     ${done}장 봤습니다" else "", if (added > 0) "이름표에서 ${added}장을 더했습니다" else "").filter { it.isNotEmpty() },
                "탭: 다시 보기 · 길게: 도구")
            return
        }
        paint("◆ 단어장 · 남은 ${left}장 · ${c.box + 1}번 칸",
            if (shown) c.back else "뜻을 떠올리고 탭",
            if (shown) "" else "",
            if (shown) "끄덕: 안다 · 가로젓기: 모른다" else "탭: 뜻 보기 · 끄덕: 안다 · 가로젓기: 모른다",
            big = Lens.clip(c.front, 16))
    }
}
