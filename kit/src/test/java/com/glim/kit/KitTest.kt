package com.glim.kit

import org.junit.Assert.assertEquals
import org.junit.Test

/** 기기 없이 돌리는 시험. 글 폭, 머리 자세, 고갯짓, 방위 맞추기, 자리 고르기. */
class KitTest {
    @Test fun `순수 로직 전부`() {
        assertEquals(0, Check.run())
    }
}
