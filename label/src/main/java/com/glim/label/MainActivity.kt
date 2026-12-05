package com.glim.label

import android.Manifest
import android.content.Context
import android.os.Bundle
import com.glim.kit.Eye
import com.glim.kit.Lens
import com.glim.kit.LensActivity
import com.glim.kit.Mind
import com.glim.kit.Voice
import java.util.Locale

/**
 * 이름표 — 보고 탭하면 외국어 이름.
 *
 *   탭      한가운데 물건의 이름 (소리로도 읽어 줍니다)
 *   쓸기    모은 낱말 넘겨 보기
 *   길게    배울 말 고르기, 다시 듣기, 지우기
 *
 * 모은 낱말은 단어장 앱으로 넘어갑니다. 사진은 내 모델에만 가고 어디에도 남기지 않습니다.
 */
class MainActivity : LensActivity() {

    private lateinit var eye: Eye
    private lateinit var mind: Mind
    private lateinit var voice: Voice
    private val keep by lazy { getSharedPreferences("label", Context.MODE_PRIVATE) }
    private var all: List<Tag.Word> = emptyList()
    private var tongue = Tag.Tongue.EN
    private var at = 0
    private var busyNow = false
    private var why = ""

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        eye = Eye(this); mind = Mind(this); voice = Voice(this)
        all = Tag.read(keep.getString("all", null))
        tongue = Tag.Tongue.values().firstOrNull { it.name == keep.getString("tongue", "EN") } ?: Tag.Tongue.EN
        draw()
    }

    override fun onResume() {
        super.onResume()
        need(Manifest.permission.CAMERA) { ok ->
            if (!ok) { why = "카메라 권한이 없으면 볼 수 없습니다"; draw() }
            else eye.start(ready = { }, fail = { why = it; draw() })
        }
    }

    override fun onPause() { eye.stop(); mind.cancel(); busyNow = false; super.onPause() }
    override fun onDestroy() { voice.shut(); super.onDestroy() }

    private fun say(w: Tag.Word) = voice.say(w.word, Locale.forLanguageTag(w.tongue.code))

    override fun tap() {
        if (busyNow) return
        why = ""; busyNow = true; draw()
        eye.shot(ok = { jpeg ->
            mind.ask(Tag.system(tongue), Tag.ASK, jpeg, tokens = 40, max = 80, to = object : Mind.To {
                override fun done(whole: String) {
                    busyNow = false
                    val w = Tag.parse(whole, tongue, System.currentTimeMillis())
                    if (w == null) why = "한가운데에 뚜렷한 물건이 안 보입니다. 가까이 가서 다시"
                    else { all = Tag.add(all, w); keep.edit().putString("all", Tag.write(all)).apply(); at = 0; say(w) }
                    draw()
                }
                override fun failed(reason: String) { busyNow = false; why = reason; draw() }
            })
        }, fail = { busyNow = false; why = it; draw() })
    }

    override fun next() { if (all.isNotEmpty()) { at = (at + 1) % all.size; why = ""; draw() } }
    override fun prev() { if (all.isNotEmpty()) { at = (at - 1 + all.size) % all.size; why = ""; draw() } }

    override fun hold() {
        val w = all.getOrNull(at)
        val items = ArrayList<Pair<String, () -> Unit>>()
        if (w != null) {
            items.add("다시 듣기" to { say(w) })
            items.add("이 낱말 지우기" to { all = all.filterIndexed { i, _ -> i != at }; keep.edit().putString("all", Tag.write(all)).apply(); at = 0; draw() })
        }
        for (t in Tag.Tongue.values()) if (t != tongue) items.add("배울 말: ${t.say}" to { tongue = t; keep.edit().putString("tongue", t.name).apply(); draw() })
        tools("이름표", extra = items)
    }

    override fun draw() {
        if (busyNow) { paint("◆ 이름표 · ${tongue.say}", "보는 중…", "", "가운데 물건을 봅니다"); return }
        val w = all.getOrNull(at)
        if (why.isNotEmpty()) { paint("▲ 이름표 · ${tongue.say}", why, "", "탭: 다시", hot = true); return }
        if (w == null) {
            paint("◆ 이름표 · ${tongue.say}", "물건을 보고 탭", "이름이 뜨고 소리로 읽어 줍니다.\n모은 낱말은 단어장 앱으로 넘어갑니다.", "길게: 배울 말 고르기")
            return
        }
        paint("◆ 이름표 · ${w.tongue.say} · ${at + 1}/${all.size}", w.mean, w.read, "탭: 새로 보기 · 쓸기: 모은 낱말 · 길게: 더", big = Lens.clip(w.word, 16))
    }
}
