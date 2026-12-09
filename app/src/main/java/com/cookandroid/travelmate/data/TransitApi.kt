package com.cookandroid.travelmate.data

import android.content.Context
import android.location.Geocoder
import android.util.Log
import com.cookandroid.travelmate.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

/**
 * 한국 대중교통 길찾기 (ODsay).
 *
 * 1) 장소 이름/주소 → 좌표: 안드로이드 기본 Geocoder (키 필요 없음)
 * 2) 좌표 → 대중교통 경로: ODsay searchPubTransPathT
 *
 * ODsay 무료 플랜은 한국만 지원한다. 해외 이동은 AI가 일반 지식으로 안내한다.
 */
class TransitApi(
    context: Context,
    private val apiKey: String = BuildConfig.ODSAY_API_KEY,
) {
    private val geocoder = Geocoder(context.applicationContext, Locale.KOREA)

    /** 출발지와 도착지(한국 안의 장소 이름이나 주소)로 대중교통 경로를 최대 3개 찾는다. */
    suspend fun searchKorea(origin: String, destination: String): JsonObject = withContext(Dispatchers.IO) {
        check(apiKey.isNotEmpty()) {
            "ODsay API 키가 없어요. local.properties에 ODSAY_API_KEY를 넣고 앱을 다시 빌드해 주세요."
        }
        val from = locate(origin)
        val to = locate(destination)

        val url = "https://api.odsay.com/v1/api/searchPubTransPathT" +
            "?SX=${from.lng}&SY=${from.lat}&EX=${to.lng}&EY=${to.lat}" +
            "&OPT=0&apiKey=${URLEncoder.encode(apiKey, "UTF-8")}"
        val json = get(url)

        json["error"]?.let { error("경로 검색 실패: ${it.describeError()}") }
        val result = json["result"]?.jsonObject ?: error("경로 검색 결과를 읽지 못했어요.")
        val paths = result["path"]?.jsonArray.orEmpty().map { it.jsonObject }
            .sortedBy { it["info"]?.jsonObject?.get("totalTime").int() }
            .take(MAX_ROUTES)
        if (paths.isEmpty()) error("대중교통 경로를 찾지 못했어요.")

        buildJsonObject {
            put("ok", true)
            put("from", from.label)
            put("to", to.label)
            put("routes", JsonArray(paths.map { toRouteSummary(it) }))
        }
    }

    private data class Place(val lat: Double, val lng: Double, val label: String)

    /** 장소 이름이나 주소를 좌표로 바꾼다. */
    @Suppress("DEPRECATION")
    private fun locate(query: String): Place {
        val q = query.trim()
        require(q.isNotEmpty()) { "장소가 비어 있어요." }
        knownAirport(q)?.let {
            Log.d(TAG, "'$q' → 공항 좌표표: ${it.label}")
            return it
        }
        val address = runCatching { geocoder.getFromLocationName(q, 1)?.firstOrNull() }.getOrNull()
            ?: throw IllegalArgumentException("'$q' 위치를 찾지 못했어요. 역 이름이나 도로명 주소처럼 더 구체적으로 알려 주세요.")
        require(address.countryCode == null || address.countryCode == "KR") {
            "'$q'은(는) 한국이 아니에요. 대중교통 검색은 한국 안에서만 돼요."
        }
        return Place(address.latitude, address.longitude, address.getAddressLine(0) ?: q)
            .also { Log.d(TAG, "'$q' → Geocoder: ${it.label} (${it.lat}, ${it.lng})") }
    }

    /**
     * 기본 Geocoder는 "인천공항" 같은 이름을 엉뚱한 곳(예: 연안여객터미널)으로 찾는 일이 있어서,
     * 자주 쓰는 공항은 정확한 터미널 좌표를 직접 쓴다.
     */
    private fun knownAirport(query: String): Place? {
        val q = query.replace(" ", "").uppercase()
        val isAirport = q.contains("공항") || q.contains("AIRPORT") || Regex("^[A-Z]{3}$").matches(q)
        if (!isAirport) return null
        return when {
            q.contains("인천") || q == "ICN" ->
                if (q.contains("제2") || q.contains("2터미널") || q.contains("T2")) {
                    Place(37.4602, 126.4407, "인천국제공항 제2여객터미널")
                } else {
                    Place(37.4492, 126.4509, "인천국제공항 제1여객터미널")
                }
            q.contains("김포") || q == "GMP" -> Place(37.5587, 126.7945, "김포국제공항")
            q.contains("김해") || q.contains("부산") || q == "PUS" -> Place(35.1731, 128.9463, "김해국제공항")
            q.contains("제주") || q == "CJU" -> Place(33.5104, 126.4914, "제주국제공항")
            q.contains("대구") || q == "TAE" -> Place(35.8941, 128.6589, "대구국제공항")
            q.contains("청주") || q == "CJJ" -> Place(36.7166, 127.4991, "청주국제공항")
            else -> null
        }
    }

    /** ODsay 경로 하나를 AI가 읽기 쉬운 형태로 줄인다. */
    private fun toRouteSummary(path: JsonObject): JsonObject {
        val info = path["info"]?.jsonObject
        val steps = path["subPath"]?.jsonArray.orEmpty().mapNotNull { el ->
            val sub = el.jsonObject
            val minutes = sub["sectionTime"].int()
            when (sub["trafficType"].int()) {
                1 -> "지하철 ${laneNames(sub["lane"], "name")}: ${sub["startName"].text()} → ${sub["endName"].text()} " +
                    "(${sub["stationCount"].int()}개 역, ${minutes}분)"
                2 -> "버스 ${laneNames(sub["lane"], "busNo")}: ${sub["startName"].text()} → ${sub["endName"].text()} " +
                    "(${sub["stationCount"].int()}개 정류장, ${minutes}분)"
                3 -> if (minutes > 0) "도보 ${minutes}분" else null
                else -> "${sub["startName"].text()} → ${sub["endName"].text()} (${minutes}분)"
            }
        }
        return buildJsonObject {
            put("totalMinutes", info?.get("totalTime").int())
            put("fareKrw", info?.get("payment").int())
            put("transfers", (info?.get("busTransitCount").int() + info?.get("subwayTransitCount").int() - 1).coerceAtLeast(0))
            put("walkMeters", info?.get("totalWalk").int())
            put("steps", JsonArray(steps.map { JsonPrimitive(it) }))
        }
    }

    /** lane은 객체 하나이거나 배열일 수 있다. 노선 이름들을 "/"로 잇는다. */
    private fun laneNames(lane: JsonElement?, field: String): String {
        val lanes = when (lane) {
            is JsonArray -> lane.map { it.jsonObject }
            is JsonObject -> listOf(lane)
            else -> emptyList()
        }
        return lanes.map { it[field].text().ifEmpty { it["name"].text() } }.filter { it.isNotEmpty() }
            .distinct().take(3).joinToString("/")
    }

    private fun JsonElement.describeError(): String = when (this) {
        is JsonArray -> firstOrNull()?.describeError() ?: toString()
        is JsonObject -> listOf("msg", "message").firstNotNullOfOrNull { this[it]?.text()?.ifEmpty { null } }
            ?.let { msg -> "$msg (code ${this["code"].text()})" } ?: toString()
        else -> toString()
    }

    private fun get(url: String): JsonObject {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 15_000
            setRequestProperty("Accept", "application/json")
        }
        try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            return runCatching { Json.parseToJsonElement(text).jsonObject }.getOrNull()
                ?: error("경로 검색에 실패했어요: HTTP $code")
        } finally {
            conn.disconnect()
        }
    }

    private fun JsonElement?.text(): String = (this as? JsonPrimitive)?.contentOrNull.orEmpty()
    private fun JsonElement?.int(): Int = (this as? JsonPrimitive)?.let { it.intOrNull ?: it.contentOrNull?.toDoubleOrNull()?.toInt() } ?: 0

    companion object {
        private const val MAX_ROUTES = 3
        private const val TAG = "TransitApi"
    }
}
