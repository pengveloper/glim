package com.glim.room

/**
 * 나만 쓰는 판("내 이음"). 내 서버에 고정되어 있고, JASYNQ 요약을 렌즈에 띄울 수 있습니다.
 * 공개판(ieum 모듈)은 같은 코드를 쓰고 이 파일만 다릅니다.
 */
object Edition {
    const val MINE = true
    const val NAME = "내 이음"
    /** 이 판이 쓰는 서버. 공개판은 null 이고, 처음 열 때 휴대폰으로 자기 서버 주소를 넣습니다. */
    val BASE: String? = "https://glim-rooms.jason-jang-ko.workers.dev"
    /** JASYNQ 기기 연결을 쓸지(나만 쓰는 판만). */
    const val JASYNQ = "https://app.jasynq.com"
}
