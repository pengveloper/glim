package com.glim.nodok

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Bundle
import com.glim.kit.Head
import com.glim.kit.Lens
import com.glim.kit.LensActivity
import com.glim.kit.Nod
import com.glim.kit.Voice

/**
 * 끄덕 승인 — 컴퓨터의 "계속할까요?" 에 고개로 답합니다.
 *
 *     curl -s "http://안경주소:8725/ask?k=열쇠" -d "운영 서버에 올릴까요?"
 *     → 끄덕이면 yes, 가로저으면 no, 답이 없으면 timeout
 *
 *   끄덕임 / 탭          예
 *   가로젓기 / 뒤로 쓸기  아니오
 *   길게                 도구 (물음 읽어 주기, 열쇠 새로)
 *
 * 같은 Wi-Fi 안에서만, 렌즈에 뜬 열쇠를 아는 쪽만 물을 수 있습니다.
 */
class MainActivity : LensActivity() {

    private lateinit var head: Head
    private lateinit var voice: Voice
    private var tone: ToneGenerator? = null
    private val keep by lazy { getSharedPreferences("nodok", Context.MODE_PRIVATE) }
    private var door: Door? = null
    private var key = ""
    private var open = true
    private var read = true
    private val line = ArrayList<Door.Pending>()
    private val past = ArrayList<String>()
    private var nod = Nod.Watch()

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        head = Head(this); voice = Voice(this)
        tone = try { ToneGenerator(AudioManager.STREAM_NOTIFICATION, 80) } catch (e: Exception) { null }
        key = keep.getString("key", null) ?: fresh()
        read = keep.getBoolean("read", true)
        listen()
        draw()
    }

    private fun fresh(): String = Ask.key { (Math.random() * it).toInt() }.also { keep.edit().putString("key", it).apply() }

    private fun listen() {
        door?.stop()
        val d = Door(key,
            onAsk = { p -> ui.post { arrived(p) } },
            onGone = { p -> ui.post { left(p) } })
        open = d.start()
        door = d
    }

    private fun arrived(p: Door.Pending) {
        line.add(p)
        if (line.size == 1) announce()
        redraw()
    }

    private fun announce() {
        val p = line.firstOrNull() ?: return
        nod = Nod.Watch()
        try { tone?.startTone(ToneGenerator.TONE_PROP_BEEP2, 200) } catch (e: Exception) {}
        if (read) voice.say(p.text)
    }

    /** 답했거나, 기다리다 끝났거나. */
    private fun left(p: Door.Pending) {
        val first = line.firstOrNull() === p
        if (!line.remove(p)) return
        past.add(0, Ask.line(p.text, p.answer)); while (past.size > 12) past.removeAt(past.size - 1)
        if (first) announce()
        redraw()
    }

    private fun answer(yes: Boolean) {
        val p = line.firstOrNull() ?: return
        p.answer(yes)
        try { tone?.startTone(if (yes) ToneGenerator.TONE_PROP_ACK else ToneGenerator.TONE_PROP_NACK, 150) } catch (e: Exception) {}
    }

    override fun onResume() {
        super.onResume()
        head.start { look, t ->
            if (line.isEmpty() || busy) return@start
            when (nod.feed(t, look.yaw, look.pitch)) {
                Nod.Sign.YES -> answer(true)
                Nod.Sign.NO -> answer(false)
                null -> {}
            }
        }
    }

    override fun onPause() { head.stop(); super.onPause() }
    override fun onDestroy() { door?.stop(); voice.shut(); tone?.release(); super.onDestroy() }

    override fun tap() = answer(true)
    override fun prev() = answer(false)
    override fun hold() = tools("끄덕 승인", head, listOf(
        "물음 읽어 주기: ${if (read) "켜짐" else "꺼짐"}" to { read = !read; keep.edit().putBoolean("read", read).apply(); draw() },
        "열쇠 새로 만들기" to { key = fresh(); listen(); draw() },
    ))

    override fun draw() {
        val p = line.firstOrNull()
        if (p != null) {
            paint("▲ 묻습니다" + (if (line.size > 1) " · 뒤에 ${line.size - 1}개 더" else ""), "",
                Lens.wrap(p.text).take(6), "끄덕: 예 · 가로젓기: 아니오 · ${p.from}", hot = true)
            return
        }
        if (!open) { paint("▲ 끄덕 승인", "자리(${Ask.PORT})를 열지 못했습니다", "앱을 닫았다 다시 켜 보세요.", hot = true); return }
        val ip = Door.ip()
        paint("◆ 끄덕 승인 · 기다리는 중",
            if (ip == null) "Wi-Fi 에 붙어 있지 않습니다" else "$ip:${Ask.PORT}  열쇠 $key",
            if (past.isEmpty()) listOf("컴퓨터에서 이렇게 묻습니다:", "curl -s \"http://${ip ?: "안경주소"}:${Ask.PORT}", "  /ask?k=$key\" -d \"물음\"", "", "yes · no · timeout 이 돌아갑니다.")
            else past.take(6).map { Lens.clip(it) },
            "길게: 도구 · 같은 Wi-Fi 안에서만")
    }
}
