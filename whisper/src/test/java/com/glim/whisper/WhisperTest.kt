package com.glim.whisper

import org.junit.Assert.assertEquals
import org.junit.Test

/** 기기 없이 돌리는 시험. 순수 로직을 [Check] 가 훑습니다. */
class WhisperTest {
    @Test fun `순수 로직 전부`() {
        assertEquals(0, Check.run())
    }
}
