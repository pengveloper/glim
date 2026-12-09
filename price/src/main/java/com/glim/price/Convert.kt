package com.glim.price

import com.glim.kit.Json

/**
 * 값 바꾸기 — 가격표와 단위를 내 기준으로.
 *
 * 외국 마트에서 "$12.99 / lb" 를 보면 머릿속으로 두 번 셈해야 합니다. 원으로 얼마인지,
 * 그리고 파운드가 몇 그램인지. 식당 메뉴판의 화씨, 표지판의 마일, 집 광고의 제곱피트도
 * 마찬가지입니다. 보고 탭하면 한꺼번에 바꿔 줍니다.
 *
 * 글자를 읽는 것은 모델이 하고, 셈은 여기서 합니다. 모델에게 셈을 맡기면 그럴듯한
 * 틀린 숫자가 나옵니다.
 */
object Convert {

    /** @param won 그 돈 1 단위가 몇 원인지. */
    data class Money(val code: String, val say: String, val marks: List<String>)

    /** 앞에 붙는 기호와 뒤에 붙는 이름. 긴 것부터 찾아야 "HK$" 를 "$" 로 잘못 읽지 않습니다. */
    val MONEY = listOf(
        Money("HKD", "홍콩 달러", listOf("HK$", "HKD")), Money("TWD", "대만 달러", listOf("NT$", "TWD")),
        Money("AUD", "호주 달러", listOf("A$", "AU$", "AUD")), Money("CAD", "캐나다 달러", listOf("C$", "CA$", "CAD")),
        Money("SGD", "싱가포르 달러", listOf("S$", "SGD")), Money("NZD", "뉴질랜드 달러", listOf("NZ$", "NZD")),
        Money("USD", "달러", listOf("US$", "USD", "$", "＄", "달러")),
        Money("EUR", "유로", listOf("€", "EUR", "유로")), Money("GBP", "파운드", listOf("£", "GBP")),
        Money("CNY", "위안", listOf("CNY", "RMB", "元", "위안")), Money("JPY", "엔", listOf("JPY", "円", "¥", "￥", "엔")),
        Money("THB", "바트", listOf("฿", "THB", "바트")), Money("VND", "동", listOf("₫", "VND", "đ")),
        Money("PHP", "페소", listOf("₱", "PHP")), Money("MYR", "링깃", listOf("RM", "MYR")),
        Money("IDR", "루피아", listOf("Rp", "IDR")), Money("CHF", "프랑", listOf("CHF", "Fr.")),
        Money("INR", "루피", listOf("₹", "INR")),
    )

    /**
     * 내장 어림 환율(1 단위당 원). 통신이 안 될 때만 쓰고, 쓸 때는 어림값이라고 밝힙니다.
     * 환율은 날마다 바뀌므로 이 값으로 큰돈을 셈하면 안 됩니다.
     */
    val ROUGH = mapOf("USD" to 1400.0, "EUR" to 1550.0, "GBP" to 1800.0, "JPY" to 9.3, "CNY" to 193.0, "HKD" to 180.0, "TWD" to 44.0,
        "AUD" to 910.0, "CAD" to 1000.0, "SGD" to 1050.0, "NZD" to 820.0, "THB" to 40.0, "VND" to 0.055, "PHP" to 24.0,
        "MYR" to 310.0, "IDR" to 0.086, "CHF" to 1600.0, "INR" to 16.0)

    /** open.er-api.com 의 답(원 기준)에서 "1 단위당 원" 표를 만듭니다. 쓸 수 없으면 null. */
    fun rates(json: String?): Map<String, Double>? {
        val o = Json.obj(json) ?: return null
        @Suppress("UNCHECKED_CAST")
        val r = o["rates"] as? Map<String, Any?> ?: return null
        val out = HashMap<String, Double>()
        for (m in MONEY) { val v = (r[m.code] as? Double) ?: continue; if (v > 0) out[m.code] = 1.0 / v }
        return if (out.size < 5) null else out
    }

    data class Unit(val names: List<String>, val to: String, val factor: Double, val offset: Double = 0.0)

    val UNITS = listOf(
        Unit(listOf("fl oz", "fl. oz", "floz"), "mL", 29.5735), Unit(listOf("sq ft", "sqft", "ft²", "sq. ft"), "㎡", 0.092903),
        Unit(listOf("°F", "℉", "degrees F"), "°C", 5.0 / 9.0, -32.0),
        Unit(listOf("lbs", "lb", "pounds", "pound"), "kg", 0.453592), Unit(listOf("oz", "ounces", "ounce"), "g", 28.3495),
        Unit(listOf("gallons", "gallon", "gal"), "L", 3.78541), Unit(listOf("quart", "qt"), "L", 0.946353), Unit(listOf("pint", "pt"), "mL", 473.176),
        Unit(listOf("mph"), "km/h", 1.60934), Unit(listOf("miles", "mile", "mi"), "km", 1.60934),
        Unit(listOf("yards", "yard", "yd"), "m", 0.9144), Unit(listOf("feet", "foot", "ft"), "m", 0.3048),
        Unit(listOf("inches", "inch", "in", "\""), "cm", 2.54), Unit(listOf("acres", "acre"), "㎡", 4046.86),
    )

    data class Found(val raw: String, val out: String)

    /** 수는 숫자로 끝나야 합니다. 그러지 않으면 뒤따르는 쉼표나 마침표까지 삼킵니다. */
    private const val NUM = "\\d(?:[\\d,.]*\\d)?"

    /**
     * "1,299.50", "9,50", "1.299,50" 를 수로. 마지막에 온 구분 기호 뒤가 두 자리면 소수점으로 봅니다.
     * 세 자리면 천 단위 구분입니다.
     */
    fun number(s: String): Double? {
        val t = s.trim().trimEnd(',', '.')
        if (t.isEmpty() || !t[0].isDigit()) return null
        val last = maxOf(t.lastIndexOf(','), t.lastIndexOf('.'))
        if (last < 0) return t.toDoubleOrNull()
        val tail = t.length - last - 1
        val both = t.contains(',') && t.contains('.')
        val decimal = both || tail != 3
        val clean = if (decimal) t.substring(0, last).replace(",", "").replace(".", "") + "." + t.substring(last + 1)
            else t.replace(",", "").replace(".", "")
        return clean.toDoubleOrNull()
    }

    /** 원으로. 큰돈은 만 단위로 읽기 쉽게. */
    fun won(v: Double): String {
        val r = when { v >= 100_000 -> Math.round(v / 100) * 100; v >= 1000 -> Math.round(v / 10) * 10; else -> Math.round(v) }
        return when {
            r >= 100_000_000 -> "%.1f억 원".format(r / 100_000_000.0).replace(".0억", "억")
            r >= 1_000_000 -> "${"%,d".format(r / 10_000)}만 원"
            else -> "${"%,d".format(r)}원"
        }
    }

    private fun amount(v: Double, unit: String): String = when {
        unit == "g" && v >= 1000 -> "%.2fkg".format(v / 1000)
        unit == "mL" && v >= 1000 -> "%.2fL".format(v / 1000)
        unit == "m" && v < 1 -> "%.0fcm".format(v * 100)
        unit == "㎡" -> "%.1f㎡ (%.1f평)".format(v, v / 3.3058)
        unit == "°C" -> "%.0f°C".format(v)
        v >= 100 -> "%.0f%s".format(v, unit)
        else -> "%.1f%s".format(v, unit).replace(".0$unit", unit)
    }

    /**
     * 글에서 돈과 단위를 찾아 바꿉니다.
     * @param won 1 단위당 원. @param plain 기호가 "$" 뿐일 때 어느 나라 달러로 볼지.
     */
    fun all(text: String, won: Map<String, Double>, plain: String = "USD"): List<Found> {
        val out = ArrayList<Found>()
        val used = ArrayList<IntRange>()
        fun free(r: IntRange) = used.none { it.first <= r.last && r.first <= it.last }

        for (m in MONEY) for (mark in m.marks) {
            val q = Regex.escape(mark)
            for (rx in listOf(Regex("$q\\s?($NUM)"), Regex("($NUM)\\s?$q"))) for (hit in rx.findAll(text)) {
                if (!free(hit.range)) continue
                val n = number(hit.groupValues[1]) ?: continue
                val code = if (mark == "$" || mark == "＄" || mark == "달러") plain else m.code
                val rate = won[code] ?: continue
                used.add(hit.range)
                out.add(Found(hit.value.trim(), won(n * rate)))
            }
        }
        // 5'11" 같은 키.
        for (hit in Regex("(\\d)'\\s?(\\d{1,2})\"?").findAll(text)) {
            if (!free(hit.range)) continue
            used.add(hit.range)
            out.add(Found(hit.value, "%.0fcm".format((hit.groupValues[1].toIntOrNull() ?: 0) * 30.48 + (hit.groupValues[2].toIntOrNull() ?: 0) * 2.54)))
        }
        for (u in UNITS) for (name in u.names) {
            val q = Regex.escape(name)
            val rx = Regex("(-?$NUM)\\s?$q(?![A-Za-z])", RegexOption.IGNORE_CASE)
            for (hit in rx.findAll(text)) {
                if (!free(hit.range)) continue
                val neg = hit.groupValues[1].startsWith("-")
                val n = number(hit.groupValues[1].removePrefix("-")) ?: continue
                used.add(hit.range)
                out.add(Found(hit.value.trim(), amount(((if (neg) -n else n) + u.offset) * u.factor, u.to)))
            }
        }
        return out.sortedBy { text.indexOf(it.raw) }
    }

    /** 단위당 값: "$12.99/lb" → 100g 에 얼마. 마트에서 가장 쓸모 있는 한 줄입니다. */
    fun perWeight(text: String, won: Map<String, Double>, plain: String = "USD"): String? {
        val hit = Regex("[$＄]\\s?($NUM)\\s?(?:/|per|a)\\s?(lb|oz|pound|ounce)", RegexOption.IGNORE_CASE).find(text) ?: return null
        val n = number(hit.groupValues[1]) ?: return null
        val rate = won[plain] ?: return null
        val grams = if (hit.groupValues[2].lowercase().startsWith("l") || hit.groupValues[2].lowercase().startsWith("p")) 453.592 else 28.3495
        return "100g 에 " + won(n * rate / grams * 100)
    }

    val SYSTEM = "너는 사진에서 숫자를 읽는다. 가격과, 단위가 붙은 숫자(무게, 길이, 부피, 온도, 넓이, 빠르기)를 보이는 그대로 한 줄에 하나씩 적는다. " +
        "통화 기호와 단위를 빼먹지 말고, 무엇의 값인지 알 수 있으면 숫자 뒤에 두세 낱말로 붙인다. 예: $12.99/lb 소고기. " +
        "셈하거나 바꾸지 말고 보이는 대로만 적는다. 그런 숫자가 없으면 '없음' 이라고만 답한다."

    const val ASK = "가격과 단위가 붙은 숫자를 읽어 줘."
}
