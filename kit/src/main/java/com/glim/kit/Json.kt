package com.glim.kit

/**
 * 작은 JSON 읽기·쓰기. 안드로이드의 org.json 은 기기 밖 시험에서 비어 있어서,
 * 시험으로 지키고 싶은 자리에서는 이것을 씁니다.
 *
 * 읽으면 Map<String, Any?>, List<Any?>, String, Double, Boolean, null 이 나옵니다.
 */
object Json {

    fun parse(s: String?): Any? {
        if (s == null) return null
        return try { val p = P(s); p.ws(); val v = p.value(); p.ws(); if (p.i < s.length) null else v } catch (e: Exception) { null }
    }

    @Suppress("UNCHECKED_CAST")
    fun obj(s: String?): Map<String, Any?>? = parse(s) as? Map<String, Any?>

    /** 점으로 이은 길을 따라갑니다. 숫자는 배열의 자리. "choices.0.delta.content" */
    fun at(root: Any?, path: String): Any? {
        var cur = root
        for (k in path.split('.')) {
            cur = when (cur) {
                is Map<*, *> -> cur[k]
                is List<*> -> cur.getOrNull(k.toIntOrNull() ?: return null)
                else -> return null
            }
        }
        return cur
    }

    fun str(root: Any?, path: String): String = (at(root, path) as? String).orEmpty()
    fun num(root: Any?, path: String): Double? = when (val v = at(root, path)) {
        is Double -> v
        is String -> v.toDoubleOrNull()
        else -> null
    }
    @Suppress("UNCHECKED_CAST")
    fun list(root: Any?, path: String): List<Any?> = when (val v = at(root, path)) {
        is List<*> -> v as List<Any?>
        null -> emptyList()
        // 공공 API 는 하나뿐일 때 배열 대신 그것 하나만 주곤 합니다.
        else -> listOf(v)
    }

    /** 따옴표까지 붙인 JSON 문자열. */
    fun quote(s: String): String {
        val sb = StringBuilder(s.length + 2).append('"')
        for (c in s) when (c) {
            '"' -> sb.append("\\\""); '\\' -> sb.append("\\\\")
            '\n' -> sb.append("\\n"); '\r' -> sb.append("\\r"); '\t' -> sb.append("\\t")
            else -> if (c.code < 0x20) sb.append("\\u%04x".format(c.code)) else sb.append(c)
        }
        return sb.append('"').toString()
    }

    fun write(v: Any?): String = when (v) {
        null -> "null"
        is String -> quote(v)
        is Boolean -> v.toString()
        is Int, is Long -> v.toString()
        is Number -> v.toDouble().let { if (it == Math.floor(it) && Math.abs(it) < 1e15) it.toLong().toString() else it.toString() }
        is Map<*, *> -> v.entries.joinToString(",", "{", "}") { quote(it.key.toString()) + ":" + write(it.value) }
        is Iterable<*> -> v.joinToString(",", "[", "]") { write(it) }
        else -> quote(v.toString())
    }

    private class P(val s: String) {
        var i = 0
        fun ws() { while (i < s.length && s[i].isWhitespace()) i++ }
        fun value(): Any? {
            if (i >= s.length) throw IllegalStateException()
            return when (s[i]) {
                '{' -> {
                    i++; val m = LinkedHashMap<String, Any?>(); ws()
                    if (s[i] == '}') { i++; return m }
                    while (true) {
                        ws(); val k = string(); ws(); expect(':'); ws(); m[k] = value(); ws()
                        if (s[i] == ',') { i++; continue }
                        expect('}'); return m
                    }
                    @Suppress("UNREACHABLE_CODE") m
                }
                '[' -> {
                    i++; val l = ArrayList<Any?>(); ws()
                    if (s[i] == ']') { i++; return l }
                    while (true) {
                        ws(); l.add(value()); ws()
                        if (s[i] == ',') { i++; continue }
                        expect(']'); return l
                    }
                    @Suppress("UNREACHABLE_CODE") l
                }
                '"' -> string()
                't' -> { word("true"); true }
                'f' -> { word("false"); false }
                'n' -> { word("null"); null }
                else -> {
                    val from = i
                    while (i < s.length && (s[i].isDigit() || s[i] in "+-.eE")) i++
                    s.substring(from, i).toDouble()
                }
            }
        }
        fun expect(c: Char) { if (s[i] != c) throw IllegalStateException(); i++ }
        fun word(w: String) { if (!s.startsWith(w, i)) throw IllegalStateException(); i += w.length }
        fun string(): String {
            expect('"')
            val sb = StringBuilder()
            while (true) {
                val c = s[i++]
                when (c) {
                    '"' -> return sb.toString()
                    '\\' -> when (val e = s[i++]) {
                        'n' -> sb.append('\n'); 't' -> sb.append('\t'); 'r' -> sb.append('\r')
                        'b' -> sb.append('\b'); 'f' -> sb.append('\u000C')
                        'u' -> { sb.append(s.substring(i, i + 4).toInt(16).toChar()); i += 4 }
                        else -> sb.append(e)
                    }
                    else -> sb.append(c)
                }
            }
        }
    }
}
