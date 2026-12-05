package com.glim.hud

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 기기 없이 돌리는 시험. 보내는 글꼴, 거르는 규칙, 묶고 줄이기.
 * 소켓과 마이크가 붙는 자리는 Link 와 Hear 에만 있습니다.
 */
class HudTest {

    /** 위 세 가지를 [Check] 가 일흔 가지 넘게 훑습니다. */
    @Test fun `순수 로직 전부`() {
        assertEquals(0, Check.run())
    }
}
