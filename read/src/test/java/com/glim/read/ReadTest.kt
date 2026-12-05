package com.glim.read

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 기기 없이 돌리는 시험. 폭 재기, 모델이 붙인 꾸밈 걷어내기, 줄 접기, 쪽 나누기,
 * 소리로 읽을 토막. 카메라와 모델이 붙는 자리는 보고 묻기(ask)와 같은 파일에 있습니다.
 */
class ReadTest {

    /** 위 다섯 가지를 [Check] 가 마흔 가지 넘게 훑습니다. */
    @Test fun `순수 로직 전부`() {
        assertEquals(0, Check.run())
    }
}
