package com.glim.talk

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 기기 없이 돌리는 시험. 말 고르기, 모델이 붙인 꾸밈 걷어내기, 주고받은 말, 렌즈에 쌓기.
 * 마이크와 모델이 붙는 자리는 Hear 와 Turn 에만 있습니다.
 */
class TalkTest {

    /** 위 네 가지를 [Check] 가 마흔 가지 넘게 훑습니다. */
    @Test fun `순수 로직 전부`() {
        assertEquals(0, Check.run())
    }
}
