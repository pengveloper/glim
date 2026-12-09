package com.glim.bus

import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.concurrent.thread

/**
 * 공개 API 에서 둘레 정류소와 도착 시각을 받아 옵니다.
 *
 * 두 곳의 생김새가 꽤 다릅니다. 서울시 쪽은 사람이 읽으라고 만든 글(`"3분26초후"`)을
 * 주고 혼잡도까지 얹어 주며, 전국 쪽은 숫자로 깔끔하게 주는 대신 도시 코드를 요구하고
 * 혼잡도가 없습니다. 그 차이를 여기서 흡수해 [Bus] 의 같은 모양으로 내보냅니다.
 *
 * 받아 온 것은 어디에도 적지 않습니다. 버스 도착 시각은 삼십 초 뒤면 거짓이 됩니다.
 */
class Feed(private val conf: Setup.Conf) {

    interface Stops {
        fun got(stops: List<Bus.Stop>)
        /** 렌즈에 그대로 띄울 한 줄. */
        fun failed(reason: String)
    }

    interface Times {
        fun got(lines: List<Bus.Line>)
        fun failed(reason: String)
    }

    private val ui = Handler(Looper.getMainLooper())
    @Volatile private var dropped = false

    fun cancel() { dropped = true }

    // ---- 둘레 정류소 ----

    fun near(lat: Double, lon: Double, w: Stops) {
        dropped = false
        thread(name = "glim-bus-stops") { com.glim.kit.Hud.Work.job {
            try {
                val got = if (conf.where == Setup.Where.SEOUL) seoulStops(lat, lon) else tagoStops(lat, lon)
                if (dropped) return@thread
                if (got.isEmpty()) post { w.failed("둘레 ${Bus.NEAR}m 안에 정류소가 없습니다") }
                else post { w.got(Bus.near(got)) }
            } catch (e: Throwable) {
                if (!dropped) post { w.failed(why(e)) }
            }
        }}
    }

    private fun seoulStops(lat: Double, lon: Double): List<Bus.Stop> {
        val url = "http://ws.bus.go.kr/api/rest/stationinfo/getStationByPos" +
            "?serviceKey=" + enc(conf.key) +
            "&tmX=$lon&tmY=$lat&radius=${Bus.NEAR}&resultType=json"
        val body = get(url) ?: return emptyList()
        val items = seoulItems(body)
        return (0 until items.length()).mapNotNull { i ->
            val o = items.optJSONObject(i) ?: return@mapNotNull null
            Bus.Stop(
                id = o.optString("arsId"),
                ars = o.optString("arsId"),
                name = o.optString("stationNm"),
                meters = o.optString("dist").toDoubleOrNull()?.toInt() ?: -1,
            )
        }
    }

    private fun tagoStops(lat: Double, lon: Double): List<Bus.Stop> {
        val url = "http://apis.data.go.kr/1613000/BusSttnInfoInqireService/getCrdntPrxmtSttnList" +
            "?serviceKey=" + enc(conf.key) +
            "&gpsLati=$lat&gpsLong=$lon&numOfRows=20&pageNo=1&_type=json"
        val body = get(url) ?: return emptyList()
        return tagoItems(body).map { o ->
            Bus.Stop(
                id = o.optString("nodeid"),
                ars = o.optString("nodeno"),
                name = o.optString("nodenm"),
                meters = o.optDouble("citydistance", -1.0).let { if (it < 0) -1 else it.toInt() },
            )
        }
    }

    // ---- 도착 시각 ----

    fun times(stop: Bus.Stop, w: Times) {
        dropped = false
        thread(name = "glim-bus-times") { com.glim.kit.Hud.Work.job {
            try {
                val got = if (conf.where == Setup.Where.SEOUL) seoulTimes(stop) else tagoTimes(stop)
                if (dropped) return@thread
                if (got.isEmpty()) post { w.failed("지금 이 정류소에 오는 버스가 없습니다") }
                else post { w.got(Bus.sort(got)) }
            } catch (e: Throwable) {
                if (!dropped) post { w.failed(why(e)) }
            }
        }}
    }

    private fun seoulTimes(stop: Bus.Stop): List<Bus.Line> {
        val url = "http://ws.bus.go.kr/api/rest/stationinfo/getStationByUid" +
            "?serviceKey=" + enc(conf.key) + "&arsId=" + enc(stop.ars) + "&resultType=json"
        val body = get(url) ?: return emptyList()
        val items = seoulItems(body)
        return (0 until items.length()).mapNotNull { i ->
            val o = items.optJSONObject(i) ?: return@mapNotNull null
            val first = Bus.readMsg(o.optString("arrmsg1")).copy(
                low = o.optString("busType1") == "1",
                crowd = o.optString("congestion1").toIntOrNull() ?: 0,
            )
            Bus.Line(
                name = o.optString("rtNm"),
                kind = seoulKind(o.optString("routeType")),
                first = first,
                second = Bus.readMsg(o.optString("arrmsg2")),
            )
        }
    }

    private fun tagoTimes(stop: Bus.Stop): List<Bus.Line> {
        val url = "http://apis.data.go.kr/1613000/ArvlInfoInqireService/getSttnAcctoArvlPrearngeInfoList" +
            "?serviceKey=" + enc(conf.key) +
            "&cityCode=" + enc(conf.city) + "&nodeId=" + enc(stop.id) +
            "&numOfRows=30&pageNo=1&_type=json"
        val body = get(url) ?: return emptyList()
        // 같은 노선이 두 번 올 수 있습니다. 빠른 쪽을 첫 차로, 다음 것을 둘째 차로 묶습니다.
        val byName = LinkedHashMap<String, MutableList<Bus.Coming>>()
        val kinds = HashMap<String, String>()
        for (o in tagoItems(body)) {
            val name = o.optString("routeno")
            if (name.isBlank()) continue
            kinds[name] = o.optString("routetp")
            byName.getOrPut(name) { ArrayList() }.add(
                Bus.fromSeconds(o.optInt("arrtime", -1), o.optInt("arrprevstationcnt", -1))
            )
        }
        return byName.map { (name, comings) ->
            val sorted = comings.sortedBy { if (it.seconds < 0) Int.MAX_VALUE else it.seconds }
            Bus.Line(name, kinds[name].orEmpty(), sorted.getOrNull(0), sorted.getOrNull(1))
        }
    }

    private fun seoulKind(code: String): String = when (code) {
        "1" -> "공항"
        "2" -> "마을"
        "3" -> "간선"
        "4" -> "지선"
        "5" -> "순환"
        "6" -> "광역"
        "7" -> "인천"
        "8" -> "경기"
        else -> ""
    }

    // ---- 응답에서 알맹이 꺼내기 ----

    /** 서울시 쪽은 `msgBody.itemList`. 하나만 올 때는 배열이 아니라 객체로 옵니다. */
    private fun seoulItems(body: String): JSONArray {
        val root = JSONObject(body)
        val head = root.optJSONObject("msgHeader")
        val code = head?.optString("headerCd").orEmpty()
        // 0 과 4 (결과 없음) 말고는 열쇠 문제이거나 서버 문제입니다.
        if (code.isNotEmpty() && code != "0" && code != "4") {
            throw ApiTrouble(head?.optString("headerMsg").orEmpty().ifBlank { "서울시 API 오류 $code" })
        }
        val b = root.optJSONObject("msgBody") ?: return JSONArray()
        b.optJSONArray("itemList")?.let { return it }
        b.optJSONObject("itemList")?.let { return JSONArray().put(it) }
        return JSONArray()
    }

    /** 전국 쪽은 `response.body.items.item`. 여기도 하나면 객체로 옵니다. */
    private fun tagoItems(body: String): List<JSONObject> {
        val root = JSONObject(body)
        val resp = root.optJSONObject("response") ?: return emptyList()
        val head = resp.optJSONObject("header")
        val code = head?.optString("resultCode").orEmpty()
        if (code.isNotEmpty() && code != "00" && code != "03") {
            throw ApiTrouble(head?.optString("resultMsg").orEmpty().ifBlank { "전국 API 오류 $code" })
        }
        val items = resp.optJSONObject("body")?.opt("items")
        val arr = when (items) {
            is JSONObject -> items.optJSONArray("item")
                ?: items.optJSONObject("item")?.let { JSONArray().put(it) }
                ?: JSONArray()
            is JSONArray -> items
            else -> JSONArray()
        }
        return (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
    }

    private class ApiTrouble(msg: String) : Exception(msg)

    // ---- 바닥 ----

    private fun post(run: () -> Unit) = ui.post { if (!dropped) run() }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    private fun get(url: String): String? {
        var conn: HttpURLConnection? = null
        try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                // 버스는 기다려 주지 않습니다. 오래 걸리면 끊고 다시 묻는 편이 낫습니다.
                connectTimeout = 5000
                readTimeout = 8000
                setRequestProperty("Accept", "application/json")
            }
            if (conn.responseCode !in 200..299) return null
            return conn.inputStream.bufferedReader().use { it.readText() }
        } catch (e: Exception) {
            return null
        } finally {
            try { conn?.disconnect() } catch (e: Exception) {}
        }
    }

    private fun why(e: Throwable): String = when {
        e is ApiTrouble -> {
            val m = e.message.orEmpty()
            // 열쇠 문제는 사람이 고칠 수 있는 것이라 따로 알려 줍니다.
            if (m.contains("SERVICE KEY") || m.contains("인증") || m.contains("등록되지"))
                "열쇠가 맞지 않습니다. QR 을 다시 만들어 보여 주세요"
            else m
        }
        e is java.net.UnknownHostException -> "버스 정보 서버를 찾지 못했습니다. Wi-Fi 를 보세요"
        e is java.net.SocketTimeoutException -> "버스 정보 서버가 답하지 않습니다"
        else -> "버스 정보를 받지 못했습니다"
    }
}
