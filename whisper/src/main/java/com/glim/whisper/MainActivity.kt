package com.glim.whisper

import android.Manifest
import android.content.Context
import android.os.Bundle
import com.glim.kit.Ears
import com.glim.kit.Lens
import com.glim.kit.LensActivity
import com.glim.kit.Mind
import com.glim.kit.Serve
import com.glim.kit.Voice

/**
 * 귓속말 — 대화를 옆에서 듣다가, 답할 거리가 필요한 순간에 한 줄을 건넵니다.
 *
 * 상대가 "그 계약 언제 끝나죠?" 하고 물으면 렌즈에 "2027년 3월 31일까지"가 뜹니다. 낯선 낱말이 나오면
 * 그 뜻이, 숫자를 물으면 그 숫자가. 회의나 상담에 들어가기 전에 휴대폰에서 '미리 알려 둘 것'을 적어 두면
 * 거기서 먼저 찾습니다. 도울 것이 없으면 아무것도 띄우지 않습니다.
 *
 *   (그냥 둠)     물음이 들리면 알아서
 *   탭            지금 들린 말에 대해 귀띔
 *   쓸기          지난 귀띔 다시 보기
 *   길게          귀에도 말해 주기 · 미리 알려 둘 것 · 알아서 하기 끄기
 *
 * 들은 말은 저장하지 않습니다. 마지막 몇 마디만 잠깐 들고 있다가 버리고, 귀띔을 부를 때만 내 모델로 갑니다.
 * 듣는 동안에는 렌즈에 늘 "듣는 중"이 떠 있습니다. 대화 상대에게 듣고 있다는 것을 알리는 일은 쓰는 사람의 몫입니다.
 */
class MainActivity : LensActivity() {

    private lateinit var ears: Ears
    private lateinit var mind: Mind
    private lateinit var voice: Voice
    private val keep by lazy { getSharedPreferences("whisper", Context.MODE_PRIVATE) }

    private val talk = Hint.Talk()
    private val gate = Hint.Gate()
    private var hints: List<String> = emptyList()
    private var at = 0
    private var hearing = ""
    private var thinking = false
    private var listening = false
    private var why = ""
    private var auto = true
    private var aloud = false
    private var about = ""
    private var serve: Serve? = null
    private val serveKey by lazy { Serve.key() }

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        ears = Ears(this); mind = Mind(this); voice = Voice(this)
        voice.volume = 0.3f
        auto = keep.getBoolean("auto", true); aloud = keep.getBoolean("aloud", false)
        about = keep.getString("about", "").orEmpty()
        draw()
    }

    override fun onResume() { super.onResume(); listen() }

    override fun onPause() { ears.stop(); listening = false; mind.cancel(); thinking = false; talk.clear(); hearing = ""; super.onPause() }

    override fun onDestroy() { serve?.stop(); voice.shut(); super.onDestroy() }

    private fun listen() {
        need(Manifest.permission.RECORD_AUDIO) { ok ->
            if (!ok) { why = "마이크 권한이 없으면 들을 수 없습니다"; draw(); return@need }
            if (!ears.available) { why = "이 안경에는 받아 적기가 없어 귓속말을 쓸 수 없습니다"; draw(); return@need }
            why = ""; listening = true; draw()
            ears.keep("ko-KR", object : Ears.To {
                override fun hearing(said: String) { hearing = said; if (!busy) draw() }
                override fun heard(said: String) {
                    hearing = ""
                    val now = System.currentTimeMillis()
                    // 내가 소리로 건넨 귀띔이 마이크로 되돌아온 것은 버립니다.
                    if (aloud && hints.isNotEmpty() && Hint.echo(said, hints.last())) return
                    talk.add(now, said)
                    if (auto && !thinking && gate.due(now, said)) hint() else if (!busy) draw()
                }
                override fun failed(reason: String) { listening = false; why = reason; if (!busy) draw() }
            })
        }
    }

    /** 지금까지 들린 말로 귀띔을 부릅니다. 도울 것이 없다는 답이면 아무것도 바꾸지 않습니다. */
    private fun hint() {
        val now = System.currentTimeMillis()
        val lines = talk.recent(now)
        if (lines.isEmpty() || thinking) return
        thinking = true; gate.fired(now); if (!busy) draw()
        mind.ask(Hint.SYSTEM, Hint.ask(lines, about), null, tokens = 80, max = 200, raw = true, to = object : Mind.To {
            override fun done(whole: String) {
                thinking = false
                val h = Hint.parse(whole)
                if (h != null) { hints = (hints + h).takeLast(8); at = hints.size - 1; if (aloud) voice.say(h) }
                if (!busy) draw()
            }
            override fun failed(reason: String) { thinking = false; why = reason; if (!busy) draw() }
        })
    }

    override fun tap() { if (why.isNotEmpty() && !listening) { listen(); return }; why = ""; hint() }
    override fun next() { if (hints.isNotEmpty()) { at = (at + 1).coerceAtMost(hints.size - 1); draw() } }
    override fun prev() { if (hints.isNotEmpty()) { at = (at - 1).coerceAtLeast(0); draw() } }

    override fun hold() {
        val items = ArrayList<Pair<String, () -> Unit>>()
        items.add("물음이 들리면 알아서: ${if (auto) "켜짐" else "꺼짐 (탭할 때만)"}" to { auto = !auto; keep.edit().putBoolean("auto", auto).apply(); draw() })
        items.add("귀에도 작게 말해 주기: ${if (aloud) "켜짐" else "꺼짐"}" to { aloud = !aloud; keep.edit().putBoolean("aloud", aloud).apply(); if (!aloud) voice.hush(); draw() })
        items.add("미리 알려 둘 것 (휴대폰에서)" + (if (about.isBlank()) "" else " · 있음") to { phone() })
        if (about.isNotBlank()) items.add("미리 알려 둔 것 지우기" to { about = ""; keep.edit().remove("about").apply(); draw() })
        if (hints.isNotEmpty()) items.add("지난 귀띔 지우기" to { hints = emptyList(); at = 0; draw() })
        tools("귓속말", null, items)
    }

    /** 회의나 상담에 앞서 알아 둘 것을 휴대폰에서 적습니다. 귀띔은 여기서 먼저 찾습니다. */
    private fun phone() {
        val key = serveKey
        val s = serve ?: Serve(8736, key) { req ->
            var msg = ""
            if (req.method == "POST") {
                about = req.form["about"].orEmpty().trim().take(Hint.ABOUT_CHARS)
                keep.edit().putString("about", about).apply()
                msg = "<p><b>적어 두었습니다.</b></p>"
            }
            Serve.Reply(200, Serve.page("귓속말 · 미리 알려 둘 것", msg +
                "<p>이름, 날짜, 숫자, 낯선 낱말의 뜻처럼 대화 중에 바로 떠올라야 할 것을 적어 두세요. 귀띔은 여기서 먼저 찾습니다. 안경에만 저장됩니다.</p>" +
                "<form method=post action='/?k=$key'><textarea name=about rows=12 maxlength=${Hint.ABOUT_CHARS} placeholder='A사 계약: 2027년 3월 31일 만료, 담당 김하늘 과장&#10;견적: 월 120만 원, 연 단위 10% 할인'>${Serve.esc(about)}</textarea><button>적어 두기</button></form>"))
        }.also { serve = it; it.start() }
        val url = s.url()
        open(object : Modal {
            override fun draw() = paint("◆ 귓속말 · 미리 알려 둘 것", if (url == null) "Wi-Fi 에 붙어 있지 않습니다" else "휴대폰에서 이 주소를 여세요",
                url ?: "안경과 휴대폰이 같은 Wi-Fi 여야 합니다", "탭: 닫기")
            override fun tap() { close() }
        })
    }

    override fun draw() {
        val state = when { why.isNotEmpty() && !listening -> "멈춤"; thinking -> "● 듣는 중 · 찾는 중…"; listening -> "● 듣는 중"; else -> "준비 중" }
        val head = "◆ 귓속말 · $state" + (if (about.isNotBlank()) " · 쪽지 있음" else "")
        if (why.isNotEmpty() && !listening) { paint("▲ 귓속말", why, "", "탭: 다시 듣기", hot = true); return }
        val heard = hearing.ifEmpty { talk.last() }
        val rows = ArrayList<String>()
        if (heard.isNotEmpty()) rows.addAll(Lens.wrap("들린 말: $heard").take(2))
        if (hints.size > 1) rows.add("귀띔 ${at + 1}/${hints.size}")
        val h = hints.getOrNull(at)
        paint(head, h ?: if (auto) "물음이 들리면 귀띔합니다" else "탭하면 귀띔합니다", rows,
            (if (auto) "탭: 지금 귀띔" else "탭: 귀띔") + (if (hints.size > 1) " · 쓸기: 지난 귀띔" else "") + " · 길게: 더", hot = h != null && at == hints.size - 1)
    }
}
