package com.glim.price

import com.glim.kit.Checks

object Check : Checks() {
    private val won = mapOf("USD" to 1400.0, "EUR" to 1500.0, "JPY" to 9.0, "GBP" to 1800.0, "HKD" to 180.0, "THB" to 40.0, "AUD" to 900.0, "VND" to 0.055, "CNY" to 190.0)
    private fun one(s: String, plain: String = "USD") = Convert.all(s, won, plain).firstOrNull()?.out

    fun run(): Int {
        start()
        part("Convert · 수 읽기")
        same("보통", Convert.number("12.99"), 12.99)
        same("천 단위 쉼표", Convert.number("1,299"), 1299.0)
        same("둘 다", Convert.number("1,299.50"), 1299.5)
        same("유럽 꼴", Convert.number("1.299,50"), 1299.5)
        same("소수 쉼표", Convert.number("9,50"), 9.5)
        same("큰 수", Convert.number("1,200,000"), 1200000.0)
        same("끝의 마침표는 문장 부호", Convert.number("45."), 45.0)
        same("수가 아니면", Convert.number("abc"), null)

        part("Convert · 원으로")
        same("만 원 아래는 십 원까지", Convert.won(18186.0), "18,190원")
        same("작은 돈", Convert.won(450.4), "450원")
        same("십만 원 넘으면 백 원까지", Convert.won(123_456.0), "123,500원")
        same("백만 원 넘으면 만 단위", Convert.won(3_456_789.0), "345만 원")
        same("억", Convert.won(250_000_000.0), "2.5억 원")

        part("Convert · 글에서 찾아 바꾸기")
        same("달러", one("\$12.99"), "18,190원")
        same("뒤에 붙은 이름", one("12.99 USD"), "18,190원")
        same("유로, 소수 쉼표", one("€9,50"), "14,250원")
        same("엔", one("¥1,200"), "10,800원")
        same("엔(한자)", one("1200円"), "10,800원")
        same("홍콩 달러를 달러로 잘못 읽지 않는다", one("HK\$50"), "9,000원")
        same("그냥 달러 기호를 호주 달러로 보라고 하면", one("\$10", "AUD"), "9,000원")
        same("바트", one("฿120"), "4,800원")
        same("동", one("50,000₫"), "2,750원")
        same("모르는 돈은 건너뛴다", Convert.all("₽500", won).size, 0)

        same("파운드(무게)", one("5 lb"), "2.3kg")
        same("온스는 그램으로", one("16 oz"), "454g")
        same("액량 온스를 온스로 잘못 읽지 않는다", one("12 fl oz"), "355mL")
        same("화씨", one("72°F"), "22°C")
        same("영하", one("-4°F"), "-20°C")
        same("마일", one("26.2 miles"), "42.2km")
        same("시속", one("65 mph"), "105km/h")
        same("피트", one("6 ft"), "1.8m")
        same("인치", one("32 inch"), "81.3cm")
        same("키", one("5'11\""), "180cm")
        same("갤런", one("1 gallon"), "3.8L")
        same("제곱피트는 평까지", one("850 sq ft"), "79.0㎡ (23.9평)")
        ok("낱말 속의 in 에 속지 않는다", Convert.all("3 minutes", won).isEmpty(), Convert.all("3 minutes", won))

        val many = Convert.all("Ribeye \$12.99/lb, Milk 1 gallon \$4.29, oven 350°F", won)
        same("한 줄에 여럿, 나온 차례대로", many.map { it.raw }, listOf("\$12.99", "1 gallon", "\$4.29", "350°F"))
        same("단위당 값", Convert.perWeight("Ribeye \$12.99/lb", won), "100g 에 4,010원")
        same("온스당", Convert.perWeight("\$2.50 per oz", won), "100g 에 12,350원")
        same("단위당이 아니면", Convert.perWeight("\$12.99", won), null)

        part("Convert · 환율 받기")
        val r = Convert.rates("""{"result":"success","base_code":"KRW","rates":{"KRW":1,"USD":0.0007143,"EUR":0.000667,"JPY":0.1111,"GBP":0.000556,"CNY":0.00526,"XXX":5}}""")
        ok("원 기준 답을 뒤집어 읽는다", r != null && kotlin.math.abs(r["USD"]!! - 1400.0) < 1.0 && kotlin.math.abs(r["JPY"]!! - 9.0) < 0.01, r)
        ok("모자라거나 깨진 답은 쓰지 않는다", Convert.rates("""{"rates":{"USD":0.0007}}""") == null && Convert.rates("oops") == null && Convert.rates(null) == null)
        ok("내장 어림값에 흔한 돈이 다 있다", listOf("USD", "EUR", "JPY", "CNY", "GBP", "THB", "VND").all { it in Convert.ROUGH })
        ok("시키는 말", Convert.SYSTEM.contains("보이는 그대로") && Convert.SYSTEM.contains("없음"))
        return done()
    }
}

fun main() { kotlin.system.exitProcess(Check.run()) }
