package com.glim.flip

import com.glim.kit.Checks
import com.glim.kit.Nod
import com.glim.kit.Spots

object Check : Checks() {
    fun run(): Int {
        start()
        part("Switches · 주소")
        same("괜찮은 주소", Switches.wrong("http://192.168.0.20/relay/0?turn=on"), null)
        ok("빈 주소", Switches.wrong("  ") != null)
        ok("다른 꼴", Switches.wrong("ftp://x/y") != null && Switches.wrong("javascript:alert(1)") != null)
        ok("기기 이름이 없는 주소", Switches.wrong("http:///x") != null)
        same("GET 에는 본문을 붙이지 않는다", Switches.call("get", "http://a/b", "x"), Switches.Call("GET", "http://a/b", ""))
        same("모르는 방법은 POST", Switches.call("PUT", "https://a/b", "{}"), Switches.Call("POST", "https://a/b", "{}"))
        same("나쁜 주소는 받지 않는다", Switches.call("POST", "a/b", ""), null)

        part("Switches · 켬과 끔")
        val on = Switches.Call("POST", "http://ha.local:8123/api/webhook/lamp_on")
        val off = Switches.Call("POST", "http://ha.local:8123/api/webhook/lamp_off")
        val lamp = Switches.One("lamp", "스탠드", on, off)
        val button = Switches.One("door", "현관문", on)
        same("꺼져 있으면 켠다", Switches.next(lamp).let { it.call to it.verb }, on to "켜기")
        same("켜져 있으면 끈다", Switches.next(lamp.copy(isOn = true)).let { it.call to it.verb }, off to "끄기")
        same("끄는 주소가 없으면 단추", Switches.next(button).verb, "누르기")
        val (lit, said) = Switches.after(lamp, Switches.next(lamp), 200)
        same("받아 주면 켜진 것으로", lit.isOn to said, true to "스탠드 · 켰습니다")
        same("다시 하면 꺼진다", Switches.after(lit, Switches.next(lit), 204).let { it.first.isOn to it.second }, false to "스탠드 · 껐습니다")
        same("거절하면 그대로", Switches.after(lamp, Switches.next(lamp), 401).let { it.first.isOn to it.second }, false to "스탠드 · 받아 주지 않았습니다 (401)")
        ok("닿지 못하면 그렇게 말한다", Switches.after(lamp, Switches.next(lamp), 0).second.contains("닿지 못했습니다"))
        same("단추는 상태가 없다", Switches.after(button, Switches.next(button), 200).let { it.first.isOn to it.second }, false to "현관문 · 눌렀습니다")

        part("Switches · 적어 두기 · 양식")
        val odd = Switches.One("x1", "탭\t이름", Switches.Call("POST", "http://a/b", "{\"a\":\"줄\n바꿈\\\\\"}"), null, true)
        val back = Switches.read(Switches.write(listOf(lamp, odd)))
        same("적었다 읽으면 같다", back, listOf(lamp, odd))
        same("깨진 줄은 버린다", Switches.read("a\tb\nlamp\t스탠드\tPOST\tnot-a-url\t\t\t\t\t0").size, 0)
        val form = mapOf("name" to " 스탠드 ", "method" to "POST", "on" to "http://a/on", "body" to "{}", "off" to "http://a/off", "offbody" to "")
        same("양식에서", Switches.fromForm(form, "n1").first, Switches.One("n1", "스탠드", Switches.Call("POST", "http://a/on", "{}"), Switches.Call("POST", "http://a/off", "")))
        same("끄는 주소 없이", Switches.fromForm(form - "off", "n1").first?.off, null)
        same("이름이 없으면", Switches.fromForm(form - "name", "n1").second, "이름을 넣어 주세요")
        ok("나쁜 주소면 까닭", Switches.fromForm(form + ("on" to "x"), "n1").let { it.first == null && it.second.startsWith("켤 때 주소") })
        ok("끄는 주소가 나빠도", Switches.fromForm(form + ("off" to "x"), "n1").second.startsWith("끌 때 주소"))
        val page = Switches.page(listOf(lamp.copy(name = "<b>"), button), "KEY", "넣었습니다")
        ok("쪽에 이름이 글자로 들어간다", page.contains("&lt;b&gt;") && !page.contains("<b><b>") && page.contains("/add?k=KEY") && page.contains("넣었습니다") && page.contains("단추"))

        part("Glance · 보고 끄덕이면")
        var g = Spots.Glance()
        same("막 봤을 때의 끄덕임은 먹지 않는다", g.feed(0, "lamp", Nod.Sign.YES), null)
        g = Spots.Glance()
        g.feed(0, "lamp", null); g.feed(500, "lamp", null)
        same("머물면 준비됨", g.armed(500), "lamp")
        // 끄덕이는 동안 고개가 그 점을 벗어납니다.
        g.feed(700, null, null); g.feed(1000, null, null)
        same("벗어난 채 끄덕여도 방금 본 것을 쏜다", g.feed(1300, null, Nod.Sign.YES), "lamp")
        same("바로 또 끄덕여도 한 번만", g.feed(1500, "lamp", Nod.Sign.YES), null)
        g.feed(4200, "lamp", null); g.feed(4700, "lamp", null)
        same("쉬고 나면 다시", g.feed(5000, "lamp", Nod.Sign.YES), "lamp")
        g = Spots.Glance()
        g.feed(0, "lamp", null); g.feed(500, "lamp", null)
        same("한참 뒤의 끄덕임은 먹지 않는다", g.feed(2600, null, Nod.Sign.YES), null)
        g = Spots.Glance()
        g.feed(0, "lamp", null); g.feed(500, "lamp", null)
        g.feed(600, null, Nod.Sign.NO)
        same("가로저으면 물린다", g.feed(900, null, Nod.Sign.YES), null)
        g = Spots.Glance()
        g.feed(0, "lamp", null); g.feed(500, "lamp", null); g.feed(600, "tv", null)
        same("스쳐 간 다른 점이 아니라 머문 점", g.feed(900, "tv", Nod.Sign.YES), "lamp")
        g.feed(4000, "tv", null); g.feed(4500, "tv", null)
        same("그 점에 머물면 그 점", g.feed(4800, "tv", Nod.Sign.YES), "tv")
        return done()
    }
}

fun main() {
    kotlin.system.exitProcess(Check.run())
}
