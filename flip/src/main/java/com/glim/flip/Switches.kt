package com.glim.flip

import com.glim.kit.Serve
import com.glim.kit.Spots

/**
 * 눈짓 스위치의 규칙. 스위치 하나는 "켤 때 부를 주소"와 (있다면) "끌 때 부를 주소"입니다.
 *
 * 집의 기기를 직접 다루지 않습니다. 이미 쓰고 있는 것 — 홈 어시스턴트의 웹훅, 스마트 플러그의 주소,
 * IFTTT 같은 것 — 을 부를 뿐입니다. 주소는 같은 Wi-Fi 의 휴대폰에서 넣습니다.
 */
object Switches {

    data class Call(val method: String, val url: String, val body: String = "")

    /** @param off 없으면 누를 때마다 같은 것을 부르는 단추입니다. @param isOn 마지막으로 켰는지. */
    data class One(val id: String, val name: String, val on: Call, val off: Call? = null, val isOn: Boolean = false)

    /** 쓸 수 있는 주소인가. 안 되면 까닭. */
    fun wrong(url: String): String? {
        val u = url.trim()
        if (u.isEmpty()) return "주소가 비었습니다"
        if (u.length > 600) return "주소가 너무 깁니다"
        if (!u.startsWith("http://") && !u.startsWith("https://")) return "http:// 나 https:// 로 시작해야 합니다"
        val host = u.substringAfter("://").substringBefore('/').substringBefore('?')
        if (host.isBlank() || host.any { it.isWhitespace() }) return "주소에 기기 이름이 없습니다"
        return null
    }

    fun call(method: String?, url: String?, body: String?): Call? {
        val u = url.orEmpty().trim()
        if (wrong(u) != null) return null
        val m = if (method.orEmpty().trim().uppercase() == "GET") "GET" else "POST"
        return Call(m, u, if (m == "GET") "" else body.orEmpty().take(2000))
    }

    data class Shot(val call: Call, val turnsOn: Boolean, val verb: String)

    /** 이번에 부를 것. 끄는 주소가 있으면 켬과 끔을 번갈아, 없으면 늘 같은 것을. */
    fun next(sw: One): Shot = when {
        sw.off == null -> Shot(sw.on, true, "누르기")
        sw.isOn -> Shot(sw.off, false, "끄기")
        else -> Shot(sw.on, true, "켜기")
    }

    /** 부른 뒤. 받아 주었을 때만 켬·끔을 바꿉니다. @param status 0 은 닿지 못한 것. */
    fun after(sw: One, shot: Shot, status: Int): Pair<One, String> = when {
        status in 200..299 -> (if (sw.off == null) sw else sw.copy(isOn = shot.turnsOn)) to
            (if (sw.off == null) "${sw.name} · 눌렀습니다" else "${sw.name} · " + (if (shot.turnsOn) "켰습니다" else "껐습니다"))
        status == 0 -> sw to "${sw.name} · 닿지 못했습니다. 같은 Wi-Fi 인지 보세요"
        else -> sw to "${sw.name} · 받아 주지 않았습니다 ($status)"
    }

    private fun esc(s: String) = s.replace("\\", "\\\\").replace("\t", "\\t").replace("\n", "\\n").replace("\r", "")
    private fun unesc(s: String): String {
        val sb = StringBuilder(); var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && i + 1 < s.length) { sb.append(when (s[i + 1]) { 't' -> '\t'; 'n' -> '\n'; else -> s[i + 1] }); i += 2 } else { sb.append(c); i++ }
        }
        return sb.toString()
    }

    fun write(list: List<One>): String = list.joinToString("\n") { s ->
        listOf(s.id, s.name, s.on.method, s.on.url, s.on.body, s.off?.method.orEmpty(), s.off?.url.orEmpty(), s.off?.body.orEmpty(), if (s.isOn) "1" else "0")
            .joinToString("\t") { esc(it) }
    }

    fun read(s: String?): List<One> = s.orEmpty().split('\n').mapNotNull { line ->
        val f = line.split('\t').map { unesc(it) }
        if (f.size < 9 || f[0].isBlank() || f[1].isBlank()) return@mapNotNull null
        val on = call(f[2], f[3], f[4]) ?: return@mapNotNull null
        One(f[0], f[1], on, call(f[5], f[6], f[7]), f[8] == "1")
    }

    /** 휴대폰의 양식에서. @return 스위치, 아니면 까닭. */
    fun fromForm(f: Map<String, String>, id: String): Pair<One?, String> {
        val name = f["name"].orEmpty().trim().take(16)
        if (name.isEmpty()) return null to "이름을 넣어 주세요"
        wrong(f["on"].orEmpty())?.let { return null to "켤 때 주소: $it" }
        val on = call(f["method"], f["on"], f["body"])!!
        val offUrl = f["off"].orEmpty().trim()
        val off = if (offUrl.isEmpty()) null else {
            wrong(offUrl)?.let { return null to "끌 때 주소: $it" }
            call(f["method"], offUrl, f["offbody"])
        }
        return One(id, name, on, off) to ""
    }

    fun page(list: List<One>, key: String, msg: String = ""): String {
        val e = { x: String -> Serve.esc(x) }
        val rows = list.joinToString("") { s ->
            "<li><b>${e(s.name)}</b> <small>${if (s.off == null) "단추" else if (s.isOn) "켜짐" else "꺼짐"} · ${e(s.on.method)} ${e(s.on.url.take(60))}</small>" +
            "<form method=post action='/fire?k=$key'><input type=hidden name=id value='${e(s.id)}'><button>지금 해 보기</button></form>" +
            "<form method=post action='/drop?k=$key'><input type=hidden name=id value='${e(s.id)}'><button style='background:#5a2a22'>지우기</button></form></li>"
        }
        return (if (msg.isEmpty()) "" else "<p><b>${e(msg)}</b></p>") +
            "<p>안경이 부를 주소를 넣습니다. 홈 어시스턴트의 웹훅, 스마트 플러그의 주소처럼 이미 쓰고 있는 것이면 됩니다. " +
            "넣은 뒤 안경에서 <b>길게 › 스위치 붙이기</b>로 그 물건을 보고 탭하면 그 자리에 붙습니다.</p>" +
            "<ul>$rows</ul><h1>새 스위치</h1><form method=post action='/add?k=$key'>" +
            "<p>이름<input name=name maxlength=16 placeholder='스탠드' required></p>" +
            "<p>부르는 법<select name=method style='width:100%;padding:.6em;border-radius:8px;background:#101a14;color:inherit'><option>POST<option>GET</select></p>" +
            "<p>켤 때 주소<input name=on placeholder='http://homeassistant.local:8123/api/webhook/…' required></p>" +
            "<p>켤 때 본문 (없어도 됨)<textarea name=body rows=2></textarea></p>" +
            "<p>끌 때 주소 (비우면 누를 때마다 같은 주소를 부르는 단추)<input name=off></p>" +
            "<p>끌 때 본문<textarea name=offbody rows=2></textarea></p><button>넣기</button></form>" +
            "<p><small>주소에 열쇠가 들어 있으면 안경에 그대로 저장됩니다. 같은 Wi-Fi 안의 주소를 권합니다.</small></p>"
    }
}
