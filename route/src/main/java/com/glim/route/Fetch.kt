package com.glim.route

import com.glim.kit.Geo
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.concurrent.thread

/**
 * 목적지를 찾고, 거기까지 걷는 길을 받아 옵니다.
 *
 * 걷는 길은 Valhalla 에 물어봅니다. 차 길만 아는 서비스로 걸으면 일방통행과 육교를
 * 거꾸로 알려 줘서, 안경을 쓰고 걷다가 엉뚱한 데로 갑니다. 주소는 Nominatim 에 물어봅니다.
 *
 * 둘 다 주소를 [Setup] 에서 바꿀 수 있습니다. 한국 안에서 더 잘 맞는 쪽이 있으면
 * 그쪽으로 돌려 두면 됩니다 — 답을 Valhalla 꼴로 내주기만 하면 그대로 돕니다.
 */
class Fetch(private val setup: Setup.Conf) {

    interface Watcher {
        fun got(trip: Route.Trip)
        /** 렌즈에 그대로 띄울 한 줄. */
        fun failed(reason: String)
    }

    private val ui = Handler(Looper.getMainLooper())
    @Volatile private var dropped = false

    fun cancel() { dropped = true }

    /**
     * [query] 가 좌표(`37.5745,126.9590`)면 그대로 쓰고, 아니면 이름으로 찾습니다.
     * 좌표를 그대로 넣는 길을 남겨 둔 것은, 이름 찾기가 한국에서 자주 빗나가기 때문입니다.
     */
    fun go(from: Geo.At, query: String, w: Watcher) {
        dropped = false
        thread(name = "glim-route") { com.glim.kit.Hud.Work.job {
            try {
                val dest = coords(query) ?: find(query)
                if (dropped) return@thread
                if (dest == null) {
                    done { w.failed("\"$query\" 를 찾지 못했습니다") }; return@thread
                }
                val trip = walk(from, dest.first, dest.second)
                if (dropped) return@thread
                if (trip == null || trip.isEmpty()) {
                    done { w.failed("거기까지 걷는 길을 찾지 못했습니다") }
                } else {
                    done { w.got(trip) }
                }
            } catch (e: Throwable) {
                if (!dropped) done { w.failed(why(e)) }
            }
        }}
    }

    private fun done(run: () -> Unit) = ui.post { if (!dropped) run() }

    /** `37.5745,126.9590` 또는 `37.5745 126.9590`. */
    internal fun coords(s: String): Pair<Geo.At, String>? {
        val m = Regex("^\\s*(-?\\d{1,3}\\.\\d+)\\s*[, ]\\s*(-?\\d{1,3}\\.\\d+)\\s*$").find(s) ?: return null
        val lat = m.groupValues[1].toDoubleOrNull() ?: return null
        val lon = m.groupValues[2].toDoubleOrNull() ?: return null
        if (lat < -90 || lat > 90 || lon < -180 || lon > 180) return null
        return Geo.At(lat, lon) to "${m.groupValues[1]}, ${m.groupValues[2]}"
    }

    /** 이름으로 자리를 찾습니다. @return 자리와 보여 줄 이름. */
    private fun find(query: String): Pair<Geo.At, String>? {
        val url = setup.find.trimEnd('/') +
            "?format=jsonv2&limit=1&accept-language=ko&q=" + URLEncoder.encode(query, "UTF-8")
        val body = get(url) ?: return null
        val arr = JSONArray(body)
        if (arr.length() == 0) return null
        val o = arr.getJSONObject(0)
        val lat = o.optString("lat").toDoubleOrNull() ?: return null
        val lon = o.optString("lon").toDoubleOrNull() ?: return null
        val name = o.optString("display_name").split(',').firstOrNull()?.trim().orEmpty()
        return Geo.At(lat, lon) to name.ifBlank { query }
    }

    /** 걷는 길을 받아 옵니다. */
    private fun walk(from: Geo.At, to: Geo.At, name: String): Route.Trip? {
        val req = JSONObject()
            .put("locations", JSONArray()
                .put(JSONObject().put("lat", from.lat).put("lon", from.lon))
                .put(JSONObject().put("lat", to.lat).put("lon", to.lon)))
            .put("costing", "pedestrian")
            .put("directions_options", JSONObject().put("units", "kilometers").put("language", "ko-KR"))
        val url = setup.route.trimEnd('/') + "?json=" + URLEncoder.encode(req.toString(), "UTF-8")
        val body = get(url) ?: return null
        return parse(body, name)
    }

    /**
     * Valhalla 의 답을 [Route.Trip] 으로. 거리는 km 로 오므로 m 로 바꿉니다.
     * 길(shape)은 눌린 폴리라인이고 자릿수가 1e6 입니다.
     */
    internal fun parse(body: String, destName: String): Route.Trip? {
        val trip = JSONObject(body).optJSONObject("trip") ?: return null
        val legs = trip.optJSONArray("legs") ?: return null
        if (legs.length() == 0) return null

        val steps = ArrayList<Route.Step>()
        var meters = 0.0
        for (li in 0 until legs.length()) {
            val leg = legs.getJSONObject(li)
            val shape = Route.decode(leg.optString("shape"), 1e6)
            val mans = leg.optJSONArray("maneuvers") ?: continue
            for (mi in 0 until mans.length()) {
                val m = mans.getJSONObject(mi)
                val turn = Route.turnOfCode(m.optInt("type", 0))
                val km = m.optDouble("length", 0.0)
                val a = m.optInt("begin_shape_index", 0).coerceIn(0, maxOf(0, shape.size - 1))
                val b = m.optInt("end_shape_index", a).coerceIn(a, maxOf(0, shape.size - 1))
                val path = if (shape.isEmpty()) emptyList() else shape.subList(a, minOf(b + 1, shape.size)).toList()
                val names = m.optJSONArray("street_names")
                val street = if (names != null && names.length() > 0) names.optString(0) else ""
                steps.add(
                    Route.Step(
                        turn = turn,
                        name = street,
                        meters = km * 1000.0,
                        at = path.lastOrNull() ?: shape.lastOrNull() ?: Geo.At(0.0, 0.0),
                        path = path,
                        exit = m.optInt("roundabout_exit_count", 0),
                    )
                )
                meters += km * 1000.0
            }
        }
        if (steps.isEmpty()) return null
        val summary = trip.optJSONObject("summary")
        return Route.Trip(
            steps = steps,
            dest = destName,
            meters = if (summary != null) summary.optDouble("length", meters / 1000.0) * 1000.0 else meters,
            seconds = summary?.optDouble("time", 0.0)?.toInt() ?: 0,
        )
    }

    private fun get(url: String): String? {
        var conn: HttpURLConnection? = null
        try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10000
                readTimeout = 20000
                // Nominatim 은 자기를 쓰는 쪽이 누구인지 밝히기를 요구합니다.
                setRequestProperty("User-Agent", "Glim/0.1 (안경 길 안내)")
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

    private fun why(e: Throwable): String = when (e) {
        is java.net.UnknownHostException -> "길 찾기 서버를 찾지 못했습니다. Wi-Fi 를 보세요"
        is java.net.SocketTimeoutException -> "길 찾기 서버가 답하지 않습니다"
        else -> "길을 받지 못했습니다"
    }
}
