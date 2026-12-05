package com.glim.route

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 기기 없이 돌리는 시험. 거리·방위, 폴리라인, 단계 진행과 이탈 판정, 안내 문구,
 * 화살표 고정. GPS·나침반·네트워크가 붙는 자리는 Where 와 Fetch 에만 있습니다.
 */
class RouteTest {

    /** 위 다섯 가지를 [Check] 가 백서른 가지 넘게 훑습니다. */
    @Test fun `순수 로직 전부`() {
        assertEquals(0, Check.run())
    }
}
