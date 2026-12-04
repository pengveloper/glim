package com.glim.ask

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 기기 없이 돌리는 시험. 설정 QR 읽기, 렌즈 줄 나누기, 흐름, 흘러 들어오는 답 읽기,
 * 그리고 터치패드 키 표까지 봅니다. 카메라·마이크·네트워크가 붙는 자리는 액티비티에만 있습니다.
 */
class GlimTest {

    /** Setup · Lens · Flow 는 [Check] 가 100가지쯤 훑습니다. 여기서는 통째로 돌려 봅니다. */
    @Test fun `순수 로직 전부`() {
        assertEquals(0, Check.run())
    }

    // ---- 흘러 들어오는 답 ----

    @Test fun `조각을 모아 한 문장으로`() {
        val s = Sse()
        assertEquals("텀블러", s.line("""data: {"choices":[{"delta":{"content":"텀블러"}}]}"""))
        assertEquals(" 하나", s.line("""data: {"choices":[{"delta":{"content":" 하나"}}]}"""))
        assertEquals("텀블러 하나", s.text())
        assertFalse(s.done)
        s.line("data: [DONE]")
        assertTrue(s.done)
    }

    @Test fun `빈 줄과 주석은 넘긴다`() {
        val s = Sse()
        assertEquals("", s.line(""))
        assertEquals("", s.line(": keep-alive"))
        assertEquals("", s.text())
    }

    @Test fun `반쪽짜리 줄은 버리고 다음 줄을 받는다`() {
        val s = Sse()
        assertEquals("", s.line("""data: {"choices":[{"delta":{"con"""))
        assertEquals("가", s.line("""data: {"choices":[{"delta":{"content":"가"}}]}"""))
        assertEquals("가", s.text())
    }

    @Test fun `finish_reason 이 오면 끝난 것으로 본다`() {
        val s = Sse()
        s.line("""data: {"choices":[{"delta":{"content":"끝"},"finish_reason":"stop"}]}""")
        assertTrue(s.done)
        assertEquals("끝", s.text())
    }

    @Test fun `서버가 보낸 오류를 읽는다`() {
        val s = Sse()
        s.line("""data: {"error":{"message":"model not found"}}""")
        assertEquals("model not found", s.error)
        assertTrue(s.done)
    }

    @Test fun `Ollama 네이티브 꼴도 받는다`() {
        val s = Sse()
        assertEquals("안녕", s.line("""{"message":{"content":"안녕"},"done":false}"""))
        s.line("""{"message":{"content":""},"done":true}""")
        assertTrue(s.done)
    }

    @Test fun `스트림을 안 쓰는 서버의 한 방 답도 읽는다`() {
        val s = Sse()
        assertEquals("한 방", s.line("""{"choices":[{"message":{"content":"한 방"}}]}"""))
    }

    @Test fun `렌즈에 올리기 전에 마크다운을 걷어낸다`() {
        assertEquals("굵게 와 코드", Sse.tidy("**굵게** 와 `코드`"))
        assertEquals("가\n나", Sse.tidy("가\n\n\n나"))
        assertTrue(Sse.tidy("가".repeat(400)).endsWith("…"))
        assertEquals(181, Sse.tidy("가".repeat(400)).length)
    }

    // ---- 보내는 글 ----

    @Test fun `보내는 글에 사진과 질문이 들어간다`() {
        val conf = Setup.Conf("http://a.b/v1", "qwen2.5-vl")
        val body = Vision(conf).body(byteArrayOf(1, 2, 3), "뭐가 보여?", "ko")

        assertEquals("qwen2.5-vl", body.getString("model"))
        assertTrue(body.getBoolean("stream"))

        val msgs = body.getJSONArray("messages")
        assertEquals("system", msgs.getJSONObject(0).getString("role"))
        val user = msgs.getJSONObject(1).getJSONArray("content")
        assertEquals("뭐가 보여?", user.getJSONObject(0).getString("text"))
        val url = user.getJSONObject(1).getJSONObject("image_url").getString("url")
        assertTrue(url.startsWith("data:image/jpeg;base64,"))
    }

    @Test fun `답하는 말을 질문에 맞춘다`() {
        assertTrue(Vision.system("ko").contains("한국어"))
        assertTrue(Vision.system("en").contains("English"))
        // 둘 다 "모르면 지어내지 말 것"을 담고 있어야 합니다.
        assertTrue(Vision.system("ko").contains("지어내지"))
        assertTrue(Vision.system("en").contains("guessing"))
    }

    @Test fun `사람이 읽을 수 있는 실패 이유`() {
        assertTrue(Vision.httpReason(401, "").contains("키"))
        assertTrue(Vision.httpReason(404, "").contains("주소"))
        assertTrue(Vision.httpReason(500, "").contains("500"))
        assertEquals("no such model", Vision.httpReason(400, JSONObject().put("error", JSONObject().put("message", "no such model")).toString()))
        assertTrue(Vision.reasonOf(java.net.UnknownHostException("x")).contains("Wi-Fi"))
        assertTrue(Vision.reasonOf(java.net.SocketTimeoutException()).contains("답하지"))
        assertTrue(Vision.reasonOf(java.io.IOException("connect failed: ECONNREFUSED")).contains("PC"))
    }

    // ---- 터치패드 ----

    @Test fun `터치패드 키 표`() {
        assertEquals(Flow.Act.TAP, Input.meaning(android.view.KeyEvent.KEYCODE_DPAD_CENTER))
        assertEquals(Flow.Act.TAP, Input.meaning(android.view.KeyEvent.KEYCODE_ENTER))
        assertEquals(Flow.Act.SWIPE_F, Input.meaning(android.view.KeyEvent.KEYCODE_DPAD_RIGHT))
        assertEquals(Flow.Act.SWIPE_B, Input.meaning(android.view.KeyEvent.KEYCODE_DPAD_LEFT))
        assertEquals(Flow.Act.SWIPE_B, Input.meaning(android.view.KeyEvent.KEYCODE_BACK))
        // 모르는 키는 null 이고, 앱 안 "입력 배우기" 화면에 쌓입니다.
        assertEquals(null, Input.meaning(android.view.KeyEvent.KEYCODE_Z))
    }

    @Test fun `한 뜻에 두 키를 겹쳐 넣지 않는다`() {
        val all = Input.TAP + Input.FWD + Input.BACK
        assertEquals(Input.TAP.size + Input.FWD.size + Input.BACK.size, all.size)
    }
}
