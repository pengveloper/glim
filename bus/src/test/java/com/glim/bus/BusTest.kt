package com.glim.bus

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 기기 없이 돌리는 시험. 도착 메시지 풀기, 사람이 읽을 꼴, 줄 세우기, 렌즈에 올리기,
 * 열쇠 QR. 통신과 위치가 붙는 자리는 Feed 와 MainActivity 에만 있습니다.
 */
class BusTest {

    /** 위 다섯 가지를 [Check] 가 여든 가지 넘게 훑습니다. */
    @Test fun `순수 로직 전부`() {
        assertEquals(0, Check.run())
    }
}
