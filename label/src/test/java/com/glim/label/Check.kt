package com.glim.label

import com.glim.kit.Checks
import com.glim.label.Tag.Tongue

object Check : Checks() {
    fun run(): Int {
        start()
        part("Tag · 이름표")
        same("답을 읽는다", Tag.parse("kettle|케틀|주전자", Tongue.EN, 5), Tag.Word("kettle", "케틀", "주전자", Tongue.EN, 5))
        same("군더더기를 걷어낸다", Tag.parse("  \"kettle\" | 케틀 | 주전자.  ", Tongue.EN)?.word, "kettle")
        same("앞에 말이 붙어도 그 줄을 찾는다", Tag.parse("물건은 이것입니다.\nやかん|야칸|주전자", Tongue.JA)?.word, "やかん")
        same("굵은 글씨 표시를 뗀다", Tag.parse("**umbrella**|엄브렐러|우산", Tongue.EN)?.word, "umbrella")
        ok("없음은 없음", Tag.parse("없음", Tongue.EN) == null && Tag.parse("없음|–|없음", Tongue.EN) == null)
        ok("꼴이 다르면 버린다", Tag.parse("It is a kettle.", Tongue.EN) == null && Tag.parse("a|b", Tongue.EN) == null && Tag.parse("|x|뜻", Tongue.EN) == null)
        ok("너무 긴 것은 낱말이 아니다", Tag.parse("a".repeat(50) + "|x|뜻", Tongue.EN) == null)
        same("발음이 비어도 된다", Tag.parse("kettle||주전자", Tongue.EN)?.read, "")

        ok("시키는 말에 꼴이 들어 있다", Tag.system(Tongue.FR).let { it.contains("French") && it.contains("|") && it.contains("없음") })

        var all = Tag.add(emptyList(), Tag.Word("kettle", "케틀", "주전자", Tongue.EN, 1))
        all = Tag.add(all, Tag.Word("やかん", "야칸", "주전자", Tongue.JA, 2))
        all = Tag.add(all, Tag.Word("Kettle", "케틀", "주전자", Tongue.EN, 3))
        same("같은 낱말은 앞으로 옮기기만", all.map { it.word }, listOf("Kettle", "やかん"))
        same("적었다 읽으면 같다", Tag.read(Tag.write(all)), all)
        same("깨진 줄은 건너뛴다", Tag.read("x\ty\tz\tXX\n\nok\t오케이\t좋아\tEN\t7").map { it.word }, listOf("ok"))
        same("단어장 카드", Tag.card(all[0]), "Kettle" to "주전자 (케틀)")
        same("발음이 없으면 뜻만", Tag.card(Tag.Word("ok", "", "좋아", Tongue.EN)), "ok" to "좋아")
        var many = emptyList<Tag.Word>()
        repeat(Tag.MAX + 5) { many = Tag.add(many, Tag.Word("w$it", "", "뜻", Tongue.EN)) }
        same("한도", many.size, Tag.MAX)
        return done()
    }
}

fun main() { kotlin.system.exitProcess(Check.run()) }
