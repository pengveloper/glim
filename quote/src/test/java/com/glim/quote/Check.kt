package com.glim.quote

import com.glim.kit.Checks

object Check : Checks() {
    fun run(): Int {
        start()
        part("Lines · 문장 모으기")
        same("따옴표를 뗀다", Lines.tidy("\"모든 행복한 가정은 서로 닮았다.\""), "모든 행복한 가정은 서로 닮았다.")
        same("줄바꿈을 잇는다", Lines.tidy("모든 행복한 가정은\n서로 닮았고,\n 불행한 가정은 제각각이다."), "모든 행복한 가정은 서로 닮았고, 불행한 가정은 제각각이다.")
        same("붙임표로 끊긴 낱말을 잇는다", Lines.tidy("Happy fami-\nlies are all alike"), "Happy families are all alike")
        same("겹낫표를 뗀다", Lines.tidy("『문장입니다』"), "문장입니다")
        ok("읽지 못했으면 null", Lines.tidy("읽을 수 없음") == null && Lines.tidy(" 읽을수없음. ") == null && Lines.tidy("") == null && Lines.tidy("\"\"") == null)
        ok("아주 긴 것은 자른다", Lines.tidy("가".repeat(2000))!!.length == 600)
        ok("시키는 말", Lines.SYSTEM.contains("그대로") && Lines.SYSTEM.contains("읽을 수 없음"))

        var all = Lines.add(emptyList(), "첫 문장", "안나 카레니나", 1)
        all = Lines.add(all, "둘째 문장", "안나 카레니나", 2)
        all = Lines.add(all, "둘째 문장", "안나 카레니나", 3)
        same("같은 문장을 거듭 찍으면 한 번만", all.size, 2)
        all = Lines.add(all, "다른 책의 문장", "", 4)
        all = Lines.add(all, "탭\t과 줄\n바꿈 \\ 역슬래시", "이상한 \t 책", 5)
        same("적었다 읽으면 같다", Lines.read(Lines.write(all)), all)
        same("깨진 줄은 건너뛴다", Lines.read("x\ty\tz\n7\t책\t살아남음\n8\t책\t").map { it.text }, listOf("살아남음"))
        same("지운다", Lines.drop(all, 0).size, 3)

        val by = Lines.byBook(all)
        same("책별로, 늦게 읽은 책부터", by.map { it.first }, listOf("이상한 \t 책", "책 이름 없음", "안나 카레니나"))
        same("책 안에서는 읽은 차례", by.last().second.map { it.text }, listOf("첫 문장", "둘째 문장"))

        val md = Lines.markdown(all.drop(1))
        same("마크다운", md, "## 책 이름 없음\n\n> 다른 책의 문장\n\n## 안나 카레니나\n\n> 첫 문장\n\n> 둘째 문장\n")
        val html = Lines.html(listOf(Lines.Line("<b>꺾쇠</b> & 따옴표\"", "책 <1>", 1)), "책 \"지금\"", "KEY")
        ok("꺾쇠를 막는다", html.contains("&lt;b&gt;꺾쇠&lt;/b&gt; &amp; 따옴표&quot;") && html.contains("책 &lt;1&gt;") && !html.contains("<b>꺾쇠"))
        ok("책 이름 칸에 지금 책이 들어 있다", html.contains("value=\"책 &quot;지금&quot;\"") && html.contains("action='/book?k=KEY'"))
        ok("비어 있을 때", Lines.html(emptyList(), "", "K").contains("아직 모은 문장이 없습니다"))
        ok("긴 문장은 쪽으로", Lines.pages(Lines.Line("가나다라 ".repeat(60), "", 0)).size > 1)
        return done()
    }
}

fun main() { kotlin.system.exitProcess(Check.run()) }
