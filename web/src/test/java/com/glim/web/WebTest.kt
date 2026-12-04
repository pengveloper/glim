package com.glim.web

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 기기 없이 돌리는 시험. 읽기 엔진, 주소 다듬기, 읽기 대기열, 그리고 WebView 가 돌려주는
 * 글을 푸는 부분까지. 네트워크가 붙는 자리는 Page 의 load 안에만 있습니다.
 */
class WebTest {

    @Test fun `순수 로직 전부`() {
        assertEquals(0, Check.run())
    }

    /**
     * 본문 추출기(assets/extract.js)가 내보내는 모양 그대로를 읽습니다.
     * 아래 글은 실제 브라우저에서 추출기를 돌려 받은 것을 그대로 옮겨 둔 것입니다.
     */
    @Test fun `추출기가 내보낸 글을 읽는다`() {
        val out = """
            #t 안경 앱 만들기
            #s x-docs.rokid.com
            #l 1 https://x-docs.rokid.com/install 설치 안내
            #l 2 https://x-docs.rokid.com/toolbox 도구상자
            h 안경 앱 만들기
            p 안경은 Android 12 를 기반으로 돌고, 앱은 APK 하나로 넣습니다. 자세한 것은 설치 안내[1]를 보세요.
            h 화면
            p 화면은 폭 480 이고 초록 한 색입니다. 검은색은 투명하게 보입니다.
            i 폭 480
            i 시야 25도
            i 검은색은 투명
            q 작은 화면이 아니라 다른 화면입니다.
            h 설치
            c adb install -r app.apk
            + adb shell am start -n com.glim.web/.MainActivity
            p 케이블이 없으면 도구상자[2]로도 됩니다.
        """.trimIndent()

        val doc = Queue.read(out)
        assertNotNull(doc)
        assertEquals("안경 앱 만들기", doc!!.title)
        assertEquals("x-docs.rokid.com", doc.site)
        assertEquals(2, doc.links.size)
        assertEquals("https://x-docs.rokid.com/install", Reader.link(doc, 1)?.href)

        // 목록 세 줄이 하나로 뭉개지지 않습니다
        assertEquals(3, doc.blocks.count { it is Reader.Block.Item })
        // 코드 두 줄은 한 덩이입니다
        val code = doc.blocks.filterIsInstance<Reader.Block.Code>().single()
        assertEquals(2, code.text.split("\n").size)

        val pages = Reader.paginate(doc)
        assertTrue(pages.isNotEmpty())
        assertTrue(pages.all { it.lines.size <= Reader.LINES })
        val shown = pages.flatMap { it.lines }.joinToString(" ") { it.text }
        assertTrue(shown.contains("설치 안내[1]"))
        assertTrue(shown.contains("adb install"))
    }

    @Test fun `WebView 가 감싸 돌려준 글을 푼다`() {
        assertEquals("가\n나", Page.unquote("\"가\\n나\""))
        assertEquals("따옴표 \" 하나", Page.unquote("\"따옴표 \\\" 하나\""))
        assertEquals("역슬래시 \\", Page.unquote("\"역슬래시 \\\\\""))
        assertEquals("한", Page.unquote("\"\\ud55c\""))
        assertEquals("", Page.unquote("null"))
        assertEquals("", Page.unquote(null))
        // 감싸지 않은 글은 그대로
        assertEquals("벗은 글", Page.unquote("벗은 글"))
    }
}
