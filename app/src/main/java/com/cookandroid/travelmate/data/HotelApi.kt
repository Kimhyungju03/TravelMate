package com.cookandroid.travelmate.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * 숙소 검색 (OpenStreetMap Nominatim, 무료·키 없음).
 *
 * 실제로 존재하는 숙소의 이름·주소·위치를 찾는다. 가격과 예약은 제공하지 않으므로
 * 가격은 AI 예상가, 예약은 앱 안의 '모의 예약'으로 처리한다.
 * Nominatim 이용 규칙: 1초에 1번 이하, 앱을 알 수 있는 User-Agent 필수.
 */
class HotelApi {

    /** 지역(도시·동네·역 이름) 근처 숙소를 최대 8개 찾는다. */
    suspend fun searchHotels(area: String): JsonObject = withContext(Dispatchers.IO) {
        val q = area.trim()
        require(q.isNotEmpty()) { "어느 지역의 숙소를 찾을지 알려 주세요." }

        // 1) 지역 이름 → 좌표
        val place = nominatim("search?format=json&limit=1&accept-language=ko,en&q=${enc(q)}")
            .jsonArray.firstOrNull()?.jsonObject
            ?: error("'$q' 위치를 찾지 못했어요. 도시나 역 이름(영문도 가능)으로 다시 알려 주세요.")
        val lat = place["lat"].text().toDouble()
        val lon = place["lon"].text().toDouble()

        // 2) 그 주변(약 3km 안) 숙소 검색
        val d = 0.03
        val viewbox = "${lon - d},${lat + d},${lon + d},${lat - d}"
        val results = nominatim(
            "search?format=json&limit=20&bounded=1&extratags=1&namedetails=1&accept-language=ko,en" +
                "&viewbox=$viewbox&q=hotel"
        ).jsonArray.map { it.jsonObject }
            .filter { it["type"].text() in setOf("hotel", "hostel", "guest_house", "apartment", "motel") }
            .distinctBy { it["osm_id"].text() }
            .take(MAX_HOTELS)

        if (results.isEmpty()) error("'$q' 근처에서 숙소를 찾지 못했어요. 더 큰 지역 이름으로 다시 시도해 주세요.")

        buildJsonObject {
            put("ok", true)
            put("area", place["display_name"].text().take(80))
            put("source", "OpenStreetMap (실제 숙소 정보, 가격 없음)")
            put("hotels", JsonArray(results.map { h ->
                val names = h["namedetails"] as? JsonObject
                val tags = h["extratags"] as? JsonObject
                buildJsonObject {
                    put("id", "${h["osm_type"].text()}/${h["osm_id"].text()}")
                    put("name", h["name"].text().ifEmpty { names?.get("name").text() })
                    names?.get("name:en")?.text()?.takeIf { it.isNotEmpty() }?.let { put("nameEn", it) }
                    put("type", h["type"].text())
                    tags?.get("stars")?.text()?.takeIf { it.isNotEmpty() }?.let { put("stars", it) }
                    put("address", h["display_name"].text().split(", ").drop(1).take(4).joinToString(", "))
                    put("lat", h["lat"].text())
                    put("lon", h["lon"].text())
                }
            }))
        }
    }

    private suspend fun nominatim(path: String): JsonElement = rateLimit.withLock {
        val wait = lastCall + 1_100 - System.currentTimeMillis()
        if (wait > 0) delay(wait)
        lastCall = System.currentTimeMillis()
        val conn = (URL("https://nominatim.openstreetmap.org/$path").openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 15_000
            setRequestProperty("User-Agent", "TravelMate/1.0 (university student project)")
            setRequestProperty("Accept", "application/json")
        }
        try {
            check(conn.responseCode in 200..299) { "숙소 검색 서버 응답 오류 (HTTP ${conn.responseCode})" }
            Json.parseToJsonElement(conn.inputStream.bufferedReader().use { it.readText() })
        } finally {
            conn.disconnect()
        }
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
    private fun JsonElement?.text(): String = (this as? JsonPrimitive)?.contentOrNull.orEmpty()

    companion object {
        private const val MAX_HOTELS = 8
        private val rateLimit = Mutex()
        @Volatile private var lastCall = 0L
    }
}
