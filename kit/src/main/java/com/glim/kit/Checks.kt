package com.glim.kit

import kotlin.math.abs

/**
 * 순수 로직을 기기 없이 돌려 보는 작은 틀. 각 앱의 Check 가 이것을 이어받습니다.
 * `kotlinc` 만으로도 돌고, JUnit 에서는 [done] 이 0 인지만 봅니다.
 */
open class Checks {
    var pass = 0; private set
    var fail = 0; private set

    fun start() { pass = 0; fail = 0 }

    fun part(name: String) = println(name)

    fun ok(what: String, cond: Boolean, got: Any? = null) {
        if (cond) pass++ else { fail++; println("  FAIL  $what" + if (got != null) "  (받은 값: $got)" else "") }
    }

    fun near(what: String, got: Double, want: Double, within: Double) =
        ok(what, abs(got - want) <= within, got)

    fun same(what: String, got: Any?, want: Any?) = ok(what, got == want, got)

    fun done(): Int {
        println()
        println("통과 $pass, 실패 $fail")
        return fail
    }
}
