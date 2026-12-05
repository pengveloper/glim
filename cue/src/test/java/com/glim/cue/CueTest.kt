package com.glim.cue

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 기기 없이 돌리는 시험. 낱말 다듬기, 줄 나누기, 말소리 따라가기, 남은 시간.
 * 마이크가 붙는 자리는 Hear 에만 있습니다.
 */
class CueTest {

    /** 위 네 가지를 [Check] 가 쉰 가지 넘게 훑습니다. */
    @Test fun `순수 로직 전부`() {
        assertEquals(0, Check.run())
    }
}
