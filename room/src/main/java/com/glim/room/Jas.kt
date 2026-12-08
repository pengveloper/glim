package com.glim.room

import com.glim.kit.Json

/**
 * JASYNQ 기기 연결(읽기만). 안경을 JASYNQ 의 "휴대폰 앱 기기"로 등록하고, 승인 대기·정할 것·알림·프로젝트 문제의
 * 짧은 요약만 렌즈에 띄웁니다. 승인과 실행은 JASYNQ 앱 안에서만 합니다(JASYNQ 의 원칙).
 *
 *   1. JASYNQ 연결 → 휴대폰 앱 → 연결 코드 만들기 (XXXXX-XXXXX, 5분)
 *   2. 휴대폰 이음 › 안경 › JASYNQ 연결에 그 코드를 넣으면 안경이 받아 갑니다
 *   3. 안경이 Keystore 에 P-256 키를 만들어 POST /api/device-auth/exchange
 *   4. 볼 때마다 "jasynq-device-session\n{deviceId}\n{ts}\n{nonce}" 에 서명해 15분짜리 세션을 받고
 *      GET /api/device/summary 를 읽습니다
 *
 * 여기에는 안드로이드 없이 시험할 수 있는 것만 둡니다(키와 서명은 [JasKey]).
 */
object Jas {

    data class Item(val kind: String, val title: String, val summary: String, val urgent: Boolean)
    data class Summary(val items: List<Item>, val unread: List<String>)

    /** 헷갈리는 글자(0·O·1·I·L·U)를 쓰지 않는 열 글자. 대소문자·빈칸·줄표는 상관없습니다. */
    fun code(s: String?): String? {
        val t = s.orEmpty().uppercase().filter { it.isLetterOrDigit() }
        if (t.length != 10 || t.any { it in "01OILU" }) return null
        return t.take(5) + "-" + t.drop(5)
    }

    fun exchangeBody(code: String, name: String, spki: String): String =
        Json.write(mapOf("code" to code, "name" to name, "publicKey" to spki))

    fun message(deviceId: String, ts: Long, nonce: String) = "jasynq-device-session\n$deviceId\n$ts\n$nonce"

    fun sessionBody(deviceId: String, ts: Long, nonce: String, signature: String): String =
        Json.write(mapOf("deviceId" to deviceId, "ts" to ts, "nonce" to nonce, "signature" to signature))

    fun deviceId(body: String?): String? = Json.obj(body)?.let { Json.str(it, "deviceId") }?.takeIf { Regex("[0-9a-f-]{36}").matches(it) }

    /** 세션 토큰. */
    fun token(body: String?): String? = Json.obj(body)?.let { Json.str(it, "token") }?.takeIf { it.startsWith("jqd_") }

    fun summary(body: String?): Summary? {
        val o = Json.obj(body) ?: return null
        if (Json.at(o, "items") !is List<*>) return null
        val items = Json.list(o, "items").mapNotNull { r ->
            val title = Json.str(r, "title")
            if (title.isEmpty()) null else Item(Json.str(r, "kind"), title, Json.str(r, "summary"), Json.at(r, "urgent") == true)
        }
        val unread = (Json.at(o, "unread") as? List<*>)?.mapNotNull { it as? String } ?: emptyList()
        return Summary(items, unread)
    }

    fun kindName(kind: String) = when (kind) {
        "approval" -> "승인"; "decision" -> "정할 것"; "project" -> "프로젝트"
        "schedule" -> "일정"; "prepared" -> "준비됨"; else -> "알림"
    }

    private fun sectionName(s: String) = when (s) { "approvals" -> "승인센터"; "notices" -> "알림"; "projects" -> "프로젝트"; else -> s }

    /** 처음 화면에 붙일 한 줄: "승인 2 · 정할 것 1 · 알림 3". 아무것도 없으면 "기다리는 것 없음". */
    fun line(s: Summary): String {
        val n = s.items.groupingBy { if (it.kind == "approval" || it.kind == "decision") it.kind else "other" }.eachCount()
        val parts = ArrayList<String>()
        n["approval"]?.let { parts.add("승인 $it") }
        n["decision"]?.let { parts.add("정할 것 $it") }
        n["other"]?.let { parts.add("알림 $it") }
        val head = if (parts.isEmpty()) "기다리는 것 없음" else parts.joinToString(" · ")
        return if (s.unread.isEmpty()) head else "$head · 못 읽음 ${s.unread.size}"
    }

    /** 읽지 못한 구역(그 구역을 "없음"으로 보이지 않게). */
    fun unreadLine(s: Summary): String = if (s.unread.isEmpty()) "" else "읽지 못한 구역: " + s.unread.joinToString(", ") { sectionName(it) }

    /** 실패한 까닭을 사람 말로. */
    fun why(status: Int, body: String?): String {
        val err = Json.obj(body)?.let { Json.str(it, "error") }.orEmpty()
        val html = body.orEmpty().trimStart().startsWith("<")
        return when {
            status <= 0 -> "JASYNQ 에 닿지 못했습니다"
            html || status == 302 || status == 403 && err.isEmpty() -> "JASYNQ 가 로그인 화면을 줍니다 · Access 에서 기기 경로 두 곳의 예외가 필요합니다"
            err == "PAIRING_CODE_INVALID" -> "연결 코드가 맞지 않거나 시간이 지났습니다 · JASYNQ 에서 새로 만들어 주세요"
            err == "DEVICE_LIMIT" -> "JASYNQ 에 등록할 수 있는 기기(다섯 대)가 다 찼습니다 · 안 쓰는 기기를 철회해 주세요"
            err == "DEVICE_KEY_REUSED" -> "이미 등록된 키입니다 · 다시 이어 주세요"
            err == "DEVICE_SESSION_REQUIRED" -> "JASYNQ 세션이 끝났습니다 · 다시 받는 중"
            err == "DEVICE_NOT_REGISTERED" || err == "DEVICE_NOT_FOUND" -> "JASYNQ 에서 이 안경이 철회되었습니다 · 다시 이어 주세요"
            err == "DEVICE_SIGNATURE_STALE" -> "안경 시각이 맞지 않습니다 · 날짜·시간을 맞춰 주세요"
            err == "DEVICE_SIGNATURE_INVALID" || err == "DEVICE_SIGNATURE_REPLAYED" -> "서명이 받아들여지지 않았습니다 · 다시 이어 주세요"
            err == "TOO_MANY_ATTEMPTS" || status == 429 -> "잠시 막혔습니다 · 15분쯤 뒤에 다시"
            status == 404 || err == "NOT_FOUND" -> "JASYNQ 에 기기 연결이 꺼져 있습니다"
            err.isNotEmpty() -> "JASYNQ: $err"
            else -> "JASYNQ 응답 $status"
        }
    }

    /** 다시 이어야 하는 실패인지(기기가 철회됨). */
    fun gone(status: Int, body: String?): Boolean {
        val err = Json.obj(body)?.let { Json.str(it, "error") }.orEmpty()
        return err == "DEVICE_NOT_REGISTERED" || err == "DEVICE_NOT_FOUND" || err == "DEVICE_SIGNATURE_INVALID"
    }
}
