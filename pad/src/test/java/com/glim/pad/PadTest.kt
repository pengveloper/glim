package com.glim.pad

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 기기 없이 돌리는 시험. 조작 읽기, 요청 읽기, 짝짓기 열쇠, 주소 고르기, QR 만들기.
 * 소켓과 접근성 서비스가 붙는 자리는 Server 와 Inject 에만 있습니다.
 */
class PadTest {

    /** 위 다섯 가지를 [Check] 가 일흔 가지 넘게 훑습니다. */
    @Test fun `순수 로직 전부`() {
        assertEquals(0, Check.run())
    }

    /**
     * 짝짓기 QR 은 tools/qr.js 와 모눈이 같아야 합니다.
     * 아래 기준 모눈은 그쪽에서 만들어 OpenCV 해독기로 되읽어 확인한 것입니다.
     * 한 칸만 달라도 휴대폰이 주소를 못 읽으므로 통째로 맞춰 봅니다.
     */
    @Test fun `QR 이 기준 모눈과 같다`() {
        val golden =
        "11111110110001110111101111111" +
        "10000010101011001010001000001" +
        "10111010010000001011101011101" +
        "10111010100110110101001011101" +
        "10111010001010101101001011101" +
        "10000010001101011011001000001" +
        "11111110101010101010101111111" +
        "00000000100100011100100000000" +
        "10110111011001010111001001011" +
        "10101101101011110011001111110" +
        "11101010101001001110110101110" +
        "10011100010100001010001101011" +
        "00010010110000110100000101111" +
        "00011100110110101001011000100" +
        "00011111101001011011001000011" +
        "10011001011000101011110000010" +
        "00000011100010111001100110011" +
        "01101100000000101110010101001" +
        "10000110111101111000111110000" +
        "00110100001001100110101011111" +
        "01101010110001101111111110111" +
        "00000000101000011110100011010" +
        "11111110100100110111101011110" +
        "10000010110011110010100010001" +
        "10111010011000001010111111101" +
        "10111010100001000001000010110" +
        "10111010110111000110100001101" +
        "10000010001000010110101011010" +
        "11111110101001000110111010010"
        val got = Qr.make("GLIM1 url=http://a.b model=m")
            .joinToString("") { row -> row.joinToString("") { if (it) "1" else "0" } }
        assertEquals(29 * 29, golden.length)
        assertEquals(golden, got)
    }

    @Test fun `열쇠가 다르면 서버가 막는다`() {
        val key = Pairing.newKey()
        assertTrue(Pairing.matches(key, key))
        assertTrue(!Pairing.matches(key, key.lowercase()))
    }

    @Test fun `조작 한 묶음을 끝에서 끝까지`() {
        // 휴대폰 쪽이 실제로 보내는 모양 그대로
        val body = buildString {
            append("t 240 320\n")
            append("s 240 512 240 128 201\n")
            append("x %EC%95%88%EB%85%95%20%ED%95%98%EC%84%B8%EC%9A%94\n")
            append("e\n")
            append("k back\n")
            append("d up\n")
            append("c\n")
        }
        val acts = Wire.parse(body, 480, 640)
        assertEquals(7, acts.size)
        assertEquals(Wire.Act.Tap(240, 320), acts[0])
        assertEquals(Wire.Act.Swipe(240, 512, 240, 128, 201), acts[1])
        assertEquals("안녕 하세요", (acts[2] as Wire.Act.Text).text)
        assertEquals(Wire.Act.Enter, acts[3])
        assertEquals(Wire.Act.Global("back"), acts[4])
        assertEquals(Wire.Act.Pad("up"), acts[5])
        assertEquals(Wire.Act.Clear, acts[6])
    }

    @Test fun `요청 한 벌을 끝에서 끝까지`() {
        val req = Http.parse(listOf(
            "POST /e HTTP/1.1",
            "Host: 192.168.0.12:8723",
            "Content-Type: text/plain;charset=utf-8",
            "X-Glim-Key: ABCD2345",
            "Content-Length: 9",
        ))!!
        assertEquals("POST", req.method)
        assertEquals("/e", req.path)
        assertEquals("ABCD2345", req.key())
        assertEquals(9, req.contentLength)
    }
}
