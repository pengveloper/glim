package com.glim.cook

import android.Manifest
import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Bundle
import com.glim.kit.Ears
import com.glim.kit.Eye
import com.glim.kit.Head
import com.glim.kit.Lens
import com.glim.kit.LensActivity
import com.glim.kit.Mind
import com.glim.kit.Nod
import com.glim.kit.Voice

/**
 * 요리 — 재료를 보여 주면 만들 것을 고르고, 차례를 한 줄씩 띄웁니다. 손은 쓰지 않습니다.
 *
 * 냉장고나 도마 위를 보고 탭합니다. "매운 걸로", "십오 분 안에"처럼 바라는 것을 말해도 됩니다.
 * 만들 수 있는 요리가 셋까지 뜨고, 하나를 고르면 차례가 한 줄씩 나옵니다. 손이 젖어 있어도
 * 끄덕이면 다음, 가로저으면 앞으로 돌아갑니다. 기다리는 차례에서는 탭하면 시간을 잽니다.
 *
 *   탭              재료 찍기 / 요리 고르기 / 시간 재기
 *   끄덕임 · 앞으로   다음 차례
 *   가로젓기 · 뒤로   앞 차례
 *   길게            처음부터 · 다른 요리 · 소리 끄기
 *
 * 사진은 내 모델에만 가고 남기지 않습니다. 차례는 모델이 지은 것입니다. 익힘의 기준은 눈으로도 확인하세요.
 */
class MainActivity : LensActivity() {

    private enum class Stage { IDLE, SHOT, HEAR, THINK, PICK, STEPS, STEP, FAIL }

    private lateinit var eye: Eye
    private lateinit var ears: Ears
    private lateinit var mind: Mind
    private lateinit var head: Head
    private lateinit var voice: Voice
    private var tone: ToneGenerator? = null
    private val keep by lazy { getSharedPreferences("cook", Context.MODE_PRIVATE) }

    private var stage = Stage.IDLE
    private var camOk = false
    private var jpeg: ByteArray? = null
    private var wish = ""
    private var ideas: List<Recipe.Idea> = emptyList()
    private var at = 0
    private var dish: Recipe.Dish? = null
    private var step = 0
    private var why = ""
    private var aloud = true
    private var nod = Nod.Watch()
    private val timer = Recipe.Timer()

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        eye = Eye(this); ears = Ears(this); mind = Mind(this); head = Head(this); voice = Voice(this)
        tone = try { ToneGenerator(AudioManager.STREAM_ALARM, 90) } catch (e: Exception) { null }
        aloud = keep.getBoolean("aloud", true)
        // 하던 요리가 있으면 그 차례에서 잇습니다.
        dish = Recipe.dish(keep.getString("dish", null))
        if (dish != null) { step = keep.getInt("step", 0).coerceIn(0, dish!!.steps.size - 1); stage = Stage.STEP }
        every(500) {
            if (stage == Stage.STEP && timer.running) {
                if (timer.rings(System.currentTimeMillis())) { ring(); voice.say("시간이 됐습니다.") }
                if (!busy) draw()
            }
        }
        draw()
    }

    override fun onResume() {
        super.onResume()
        need(Manifest.permission.CAMERA) { ok -> if (ok) eye.start(ready = { camOk = true }, fail = { }) }
        head.start { look, t ->
            if (stage != Stage.STEP || busy) return@start
            when (nod.feed(t, look.yaw, look.pitch)) {
                Nod.Sign.YES -> move(1)
                Nod.Sign.NO -> move(-1)
                null -> {}
            }
        }
    }

    override fun onPause() {
        eye.stop(); camOk = false; head.stop(); ears.stop(); mind.cancel()
        if (stage != Stage.STEP && stage != Stage.PICK) stage = Stage.IDLE
        super.onPause()
    }

    override fun onDestroy() { voice.shut(); tone?.release(); super.onDestroy() }

    private fun ring() { try { tone?.startTone(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 900) } catch (e: Exception) {} }
    private fun fail(reason: String) { stage = Stage.FAIL; why = reason; jpeg = null; redraw() }

    // ---- 흐름 ----

    private fun begin() {
        if (!camOk) { fail("카메라가 아직 준비되지 않았습니다. 잠시 뒤 다시"); return }
        stage = Stage.SHOT; wish = ""; ideas = emptyList(); draw()
        eye.shot(ok = { shot -> jpeg = shot; listen() }, fail = { fail(it) })
    }

    private fun listen() {
        stage = Stage.HEAR; draw()
        need(Manifest.permission.RECORD_AUDIO) { ok ->
            if (!ok || !ears.available) { think(); return@need }
            ears.once("ko-KR", object : Ears.To {
                override fun hearing(said: String) { wish = said; redraw() }
                override fun heard(said: String) { if (stage == Stage.HEAR) { wish = said; think() } }
                override fun failed(reason: String) { if (stage == Stage.HEAR) think() }
            })
        }
    }

    private fun think() {
        ears.stop()
        val shot = jpeg ?: return fail("사진이 없습니다. 다시 탭해 주세요")
        stage = Stage.THINK; draw()
        mind.ask(Recipe.IDEAS_SYSTEM, Recipe.ideasAsk(wish), shot, tokens = 400, max = 3000, raw = true, to = object : Mind.To {
            override fun done(whole: String) {
                jpeg = null
                ideas = Recipe.ideas(whole)
                if (ideas.isEmpty()) fail("만들 만한 것을 찾지 못했습니다. 재료가 잘 보이게 다시 찍어 주세요")
                else { at = 0; stage = Stage.PICK; if (aloud) voice.say(ideas.joinToString(", ") { it.dish } + ". 고르세요."); redraw() }
            }
            override fun failed(reason: String) { fail(reason) }
        })
    }

    private fun pick(i: Recipe.Idea) {
        stage = Stage.STEPS; draw()
        mind.ask(Recipe.STEPS_SYSTEM, Recipe.stepsAsk(i, wish), null, tokens = 900, max = 6000, raw = true, to = object : Mind.To {
            override fun done(whole: String) {
                val d = Recipe.dish(whole) ?: return fail("차례를 받지 못했습니다. 탭해서 다시")
                dish = d; step = 0; timer.stop(); nod = Nod.Watch()
                keep.edit().putString("dish", Recipe.write(d)).putInt("step", 0).apply()
                stage = Stage.STEP; say(); redraw()
            }
            override fun failed(reason: String) { fail(reason) }
        })
    }

    private fun say() { val d = dish ?: return; if (aloud) voice.say(Recipe.speak(d, step)) }

    private fun move(by: Int) {
        val d = dish ?: return
        if (stage != Stage.STEP) return
        val to = step + by
        if (to < 0) return
        if (to >= d.steps.size) {
            voice.say("다 됐습니다. 맛있게 드세요.")
            dish = null; timer.stop(); keep.edit().remove("dish").remove("step").apply()
            stage = Stage.IDLE; why = "다 됐습니다. 맛있게 드세요"; draw(); return
        }
        step = to; timer.stop(); keep.edit().putInt("step", step).apply()
        say(); draw()
    }

    // ---- 손짓 ----

    override fun tap() {
        when (stage) {
            Stage.IDLE -> { why = ""; begin() }
            Stage.HEAR -> think()
            Stage.PICK -> ideas.getOrNull(at)?.let { pick(it) }
            Stage.STEP -> {
                val s = dish?.steps?.getOrNull(step) ?: return
                if (timer.running) timer.stop() else if (s.sec > 0) timer.start(System.currentTimeMillis(), s.sec) else move(1)
                draw()
            }
            Stage.FAIL -> if (ideas.isNotEmpty()) { stage = Stage.PICK; draw() } else { stage = Stage.IDLE; begin() }
            else -> {}
        }
    }

    override fun next() { when (stage) { Stage.PICK -> { at = (at + 1) % ideas.size; draw() }; Stage.STEP -> move(1); else -> {} } }
    override fun prev() { when (stage) { Stage.PICK -> { at = (at - 1 + ideas.size) % ideas.size; draw() }; Stage.STEP -> move(-1); else -> {} } }

    override fun back(): Boolean = when (stage) {
        Stage.IDLE, Stage.STEP -> false
        else -> { ears.stop(); mind.cancel(); voice.hush(); stage = if (dish != null) Stage.STEP else Stage.IDLE; draw(); true }
    }

    override fun hold() {
        if (stage != Stage.IDLE && stage != Stage.STEP && stage != Stage.FAIL) return
        val items = ArrayList<Pair<String, () -> Unit>>()
        if (dish != null) {
            items.add("처음 차례로" to { step = 0; timer.stop(); stage = Stage.STEP; say(); draw() })
            items.add("이 요리 그만두기" to { dish = null; timer.stop(); keep.edit().remove("dish").remove("step").apply(); stage = Stage.IDLE; draw() })
        }
        if (ideas.isNotEmpty()) items.add("다른 요리 고르기" to { stage = Stage.PICK; draw() })
        items.add("소리로 읽어 주기: ${if (aloud) "켜짐" else "꺼짐"}" to { aloud = !aloud; keep.edit().putBoolean("aloud", aloud).apply(); if (!aloud) voice.hush(); draw() })
        tools("요리", head, items)
    }

    // ---- 렌즈 ----

    override fun draw() {
        when (stage) {
            Stage.IDLE -> paint("◆ 요리", if (why.isNotEmpty()) why else "재료를 보고 탭하세요",
                listOf("냉장고 안, 도마 위, 장바구니", "\"매운 걸로\" · \"십오 분 안에\" · \"아이 먹을 것\""), "길게: 소리 · 도구")
            Stage.SHOT -> paint("◆ 요리", "찍는 중…", "", "재료가 다 보이게")
            Stage.HEAR -> paint("◆ 요리 · 듣는 중", "바라는 것이 있나요?", wish.ifEmpty { "\"매운 걸로\" · \"국물 있는 것\"\n\"십오 분 안에\"" }, "말이 없으면 알아서 고릅니다 · 탭: 바로")
            Stage.THINK -> paint("◆ 요리", "재료를 보는 중…", if (wish.isBlank()) "" else "\"$wish\"", "뒤로 가기: 그만")
            Stage.PICK -> {
                val rows = ideas.mapIndexed { i, it -> Lens.row((if (i == at) "▸ " else "  ") + it.dish, if (it.mins > 0) "${it.mins}분" else "") }
                val cur = ideas[at]
                paint("◆ 요리 · 고르기", "무엇을 만들까요?", rows + listOf("", Lens.clip("쓰는 것: ${cur.have}")) +
                    (if (cur.lack.isBlank()) emptyList() else listOf(Lens.clip("없는 것: ${cur.lack}"))), "쓸기: 옮김 · 탭: 이걸로", hot = true)
            }
            Stage.STEPS -> paint("◆ 요리", "${ideas.getOrNull(at)?.dish.orEmpty()} 차례를 짜는 중…", "", "뒤로 가기: 그만")
            Stage.STEP -> {
                val d = dish ?: return
                val s = d.steps[step]
                val now = System.currentTimeMillis()
                val big = when { timer.running && !timer.over -> Recipe.clock(timer.left(now)); timer.over -> "끝"; else -> "" }
                val foot = when {
                    timer.running && !timer.over -> "탭: 그만 재기 · 끄덕: 다음"
                    timer.over -> "시간이 됐습니다 · 끄덕: 다음"
                    s.sec > 0 -> "탭: ${Recipe.wait(s.sec)} 재기 · 끄덕: 다음 · 가로젓기: 앞"
                    else -> "끄덕: 다음 · 가로젓기: 앞 · 탭으로도"
                }
                paint("◆ ${d.name} · ${step + 1}/${d.steps.size}", s.text,
                    d.steps.getOrNull(step + 1)?.let { listOf("", Lens.clip("다음: ${it.text}")) } ?: listOf("", "마지막 차례입니다"), foot, hot = timer.over, big = big)
            }
            Stage.FAIL -> paint("▲ 요리", why, "", "탭: 다시", hot = true)
        }
    }
}
