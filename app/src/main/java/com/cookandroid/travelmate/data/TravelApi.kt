package com.cookandroid.travelmate.data

import com.cookandroid.travelmate.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.time.format.DateTimeParseException

/**
 * 외부 여행 API를 부른다.
 *
 * 주의: 대학 프로젝트라 서버 없이 앱이 직접 부른다. 그래서 **테스트 키만** 쓴다
 * (돈이 나갈 수 없는 키). 키는 local.properties → BuildConfig로 들어오며 코드에는 없다.
 * 실제 서비스로 바꿀 때는 이 부분을 반드시 서버로 옮겨야 한다.
 */
class TravelApi(
    private val duffelToken: String = BuildConfig.DUFFEL_TEST_TOKEN,
) {
    /** 항공권 검색 (Duffel 테스트 모드). 결과는 AI에게 그대로 넘길 수 있는 JSON. */
    suspend fun searchFlights(
        origin: String,
        destination: String,
        departureDate: String,
        returnDate: String?,
        adults: Int,
        childAges: List<Int>,
    ): JsonObject = withContext(Dispatchers.IO) {
        check(duffelToken.isNotEmpty()) {
            "Duffel 테스트 토큰이 없어요. local.properties에 DUFFEL_TEST_TOKEN을 넣고 앱을 다시 빌드해 주세요."
        }
        val from = origin.trim().uppercase()
        val to = destination.trim().uppercase()
        validate(from, to, departureDate, returnDate, adults, childAges)

        val body = buildJsonObject {
            put("data", buildJsonObject {
                put("cabin_class", "economy")
                put("slices", buildJsonArray {
                    add(slice(from, to, departureDate))
                    if (returnDate != null) add(slice(to, from, returnDate))
                })
                put("passengers", buildJsonArray {
                    repeat(adults) { add(buildJsonObject { put("type", "adult") }) }
                    childAges.forEach { age -> add(buildJsonObject { put("age", age) }) }
                })
            })
        }

        val response = duffel("POST", DUFFEL_URL, body.toString(), "항공권 검색")
        val data = response["data"]?.jsonObject ?: error("항공권 검색 결과를 읽지 못했어요.")
        val offers = data["offers"]?.jsonArray.orEmpty()
            .map { it.jsonObject }
            .sortedBy { it["total_amount"].text().toDoubleOrNull() ?: Double.MAX_VALUE }

        // 원화 환산 (Duffel 테스트 계정은 유로 등 외화로 가격을 준다).
        val currency = offers.firstOrNull()?.get("total_currency").text()
        val rate = if (currency.isEmpty()) null else krwRate(currency)

        val summaries = offers.map { toOfferSummary(it, rate?.perUnit) }
            // 항공사·시각이 같은 거의 똑같은 항공편은 하나만 보여 준다.
            .distinctBy { o -> o["airline"].text() + o["slices"]?.jsonArray.orEmpty().joinToString { it.jsonObject["departAt"].text() } }
            .take(MAX_OFFERS)

        buildJsonObject {
            put("ok", true)
            put("testMode", true)
            put("offerRequestId", data["id"].text())
            put("passengerIds", JsonArray(data["passengers"]?.jsonArray.orEmpty().map { JsonPrimitive(it.jsonObject["id"].text()) }))
            if (rate != null) {
                put("exchangeRate", buildJsonObject {
                    put("currency", currency)
                    put("krwPerUnit", rate.perUnit)
                    put("date", rate.date)
                })
            }
            put("offers", JsonArray(summaries))
        }
    }

    /** 환율 (외화 1단위 = 몇 원). */
    data class KrwRate(val perUnit: Double, val date: String)

    /**
     * 외화 1단위가 몇 원인지 가져온다. 키가 필요 없는 무료 환율 API를 쓰고, 6시간 동안 기억해 둔다.
     * 실패하면 null (그때는 원래 통화로만 보여 준다).
     */
    suspend fun krwRate(currency: String): KrwRate? = withContext(Dispatchers.IO) {
        val code = currency.uppercase()
        if (code == "KRW") return@withContext KrwRate(1.0, "")
        rateCache[code]?.takeIf { System.currentTimeMillis() - it.second < RATE_CACHE_MS }?.let { return@withContext it.first }

        val rate = runCatching {
            // 1순위: 유럽중앙은행 기준 환율 (frankfurter)
            val json = get("https://api.frankfurter.dev/v1/latest?base=$code&symbols=KRW")
            KrwRate(json["rates"]!!.jsonObject["KRW"].text().toDouble(), json["date"].text())
        }.recoverCatching {
            // 2순위: open.er-api.com
            val json = get("https://open.er-api.com/v6/latest/$code")
            KrwRate(json["rates"]!!.jsonObject["KRW"].text().toDouble(), json["time_last_update_utc"].text().take(16))
        }.getOrNull()

        rate?.also { rateCache[code] = it to System.currentTimeMillis() }
    }

    private fun get(url: String): JsonObject {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 5_000
            readTimeout = 5_000
            setRequestProperty("Accept", "application/json")
        }
        try {
            check(conn.responseCode in 200..299) { "HTTP ${conn.responseCode}" }
            return Json.parseToJsonElement(conn.inputStream.bufferedReader().use { it.readText() }).jsonObject
        } finally {
            conn.disconnect()
        }
    }

    private fun slice(from: String, to: String, date: String) = buildJsonObject {
        put("origin", from)
        put("destination", to)
        put("departure_date", date)
    }

    private fun validate(from: String, to: String, departure: String, returnDate: String?, adults: Int, childAges: List<Int>) {
        val iata = Regex("^[A-Z]{3}$")
        require(iata.matches(from) && iata.matches(to)) { "공항 코드는 ICN, FUK처럼 영문 3글자여야 해요." }
        require(from != to) { "출발지와 도착지가 같아요." }
        val dep = parseDate(departure) ?: throw IllegalArgumentException("가는 날은 YYYY-MM-DD 형식이어야 해요.")
        require(!dep.isBefore(LocalDate.now())) { "지난 날짜는 검색할 수 없어요." }
        if (returnDate != null) {
            val ret = parseDate(returnDate) ?: throw IllegalArgumentException("오는 날은 YYYY-MM-DD 형식이어야 해요.")
            require(!ret.isBefore(dep)) { "돌아오는 날이 가는 날보다 빨라요." }
        }
        require(adults in 1..9) { "어른은 1~9명이어야 해요." }
        require(childAges.size <= 8 && childAges.all { it in 0..17 }) { "아이 나이는 0~17 사이여야 해요." }
    }

    private fun parseDate(text: String): LocalDate? = try {
        LocalDate.parse(text.trim())
    } catch (_: DateTimeParseException) {
        null
    }

    /** Duffel 응답에서 앱과 AI가 쓸 정보만 골라낸다. */
    private fun toOfferSummary(offer: JsonObject, krwPerUnit: Double?): JsonObject = buildJsonObject {
        put("id", offer["id"].text())
        put("airline", offer["owner"]?.jsonObject?.get("name").text())
        put("totalAmount", offer["total_amount"].text())
        put("currency", offer["total_currency"].text())
        val amount = offer["total_amount"].text().toDoubleOrNull()
        if (amount != null && krwPerUnit != null) {
            // 100원 단위로 반올림한 대략의 원화 가격
            put("totalKrwApprox", Math.round(amount * krwPerUnit / 100.0) * 100)
        }
        put("expiresAt", offer["expires_at"].text())
        put("slices", JsonArray(offer["slices"]?.jsonArray.orEmpty().map { sliceEl ->
            val slice = sliceEl.jsonObject
            val segments = slice["segments"]?.jsonArray.orEmpty().map { it.jsonObject }
            val first = segments.firstOrNull()
            val last = segments.lastOrNull()
            buildJsonObject {
                put("from", first?.get("origin")?.jsonObject?.get("iata_code").text())
                put("to", last?.get("destination")?.jsonObject?.get("iata_code").text())
                put("departAt", first?.get("departing_at").text())
                put("arriveAt", last?.get("arriving_at").text())
                put("duration", slice["duration"].text())
                put("stops", (segments.size - 1).coerceAtLeast(0))
                put("flights", JsonArray(segments.map { seg ->
                    val carrier = seg["marketing_carrier"]?.jsonObject
                    val operating = seg["operating_carrier"]?.jsonObject?.get("name").text()
                    val number = carrier?.get("iata_code").text() + seg["marketing_carrier_flight_number"].text()
                    JsonPrimitive("${operating.ifEmpty { carrier?.get("name").text() }} $number".trim())
                }))
            }
        }))
    }

    /** 예약할 항공편의 최신 정보 (가격, 만료 시각, 탑승객 자리). 만료됐으면 예외. */
    data class OfferDetails(
        val offerId: String,
        val airline: String,
        val totalAmount: String,
        val currency: String,
        val expiresAt: String,
        /** 탑승객 자리: Duffel 탑승객 id와 종류(adult) 또는 나이. */
        val passengers: List<PassengerSlot>,
        /** 화면에 보여 줄 구간 요약 (예: "ICN → FUK 2026-12-20 09:00 출발, Duffel Airways ZZ123"). */
        val slices: List<String>,
    )

    data class PassengerSlot(val id: String, val type: String, val age: Int?)

    /** 탑승객 정보 (영문 이름, 생년월일 YYYY-MM-DD, 성별 m/f). */
    data class PassengerInfo(
        val slotId: String,
        val givenName: String,
        val familyName: String,
        val bornOn: String,
        val gender: String,
        val email: String,
        val phoneE164: String,
    )

    data class OrderResult(val orderId: String, val bookingReference: String, val ticketNumbers: List<String>)

    suspend fun getOffer(offerId: String): OfferDetails = withContext(Dispatchers.IO) {
        check(duffelToken.isNotEmpty()) { "Duffel 테스트 토큰이 없어요." }
        require(Regex("^[A-Za-z0-9_]{5,80}$").matches(offerId)) { "항공편 id 형식이 올바르지 않아요: $offerId" }
        val offer = duffel("GET", "https://api.duffel.com/air/offers/$offerId", null, "항공편 확인")["data"]?.jsonObject
            ?: error("항공편 정보를 읽지 못했어요.")
        OfferDetails(
            offerId = offer["id"].text(),
            airline = offer["owner"]?.jsonObject?.get("name").text(),
            totalAmount = offer["total_amount"].text(),
            currency = offer["total_currency"].text(),
            expiresAt = offer["expires_at"].text(),
            passengers = offer["passengers"]?.jsonArray.orEmpty().map { el ->
                val p = el.jsonObject
                PassengerSlot(p["id"].text(), p["type"].text(), p["age"].text().toIntOrNull())
            },
            slices = toOfferSummary(offer, null)["slices"]?.jsonArray.orEmpty().map { el ->
                val sl = el.jsonObject
                val flights = sl["flights"]?.jsonArray.orEmpty().joinToString(", ") { it.text() }
                "${sl["from"].text()} → ${sl["to"].text()}  ${sl["departAt"].text().replace('T', ' ').take(16)} 출발 · $flights"
            },
        )
    }

    /** Duffel 테스트 예약(발권)을 만든다. 결제는 Duffel 테스트 잔액(balance)으로 처리된다. */
    suspend fun createOrder(offer: OfferDetails, passengers: List<PassengerInfo>): OrderResult = withContext(Dispatchers.IO) {
        val body = buildJsonObject {
            put("data", buildJsonObject {
                put("type", "instant")
                put("selected_offers", buildJsonArray { add(JsonPrimitive(offer.offerId)) })
                put("passengers", buildJsonArray {
                    passengers.forEach { p ->
                        add(buildJsonObject {
                            put("id", p.slotId)
                            put("title", if (p.gender == "f") "ms" else "mr")
                            put("gender", p.gender)
                            put("given_name", p.givenName)
                            put("family_name", p.familyName)
                            put("born_on", p.bornOn)
                            put("email", p.email)
                            put("phone_number", p.phoneE164)
                        })
                    }
                })
                put("payments", buildJsonArray {
                    add(buildJsonObject {
                        put("type", "balance")
                        put("currency", offer.currency)
                        put("amount", offer.totalAmount)
                    })
                })
            })
        }
        val order = duffel("POST", "https://api.duffel.com/air/orders", body.toString(), "항공권 예약")["data"]?.jsonObject
            ?: error("예약 결과를 읽지 못했어요.")
        OrderResult(
            orderId = order["id"].text(),
            bookingReference = order["booking_reference"].text(),
            ticketNumbers = order["documents"]?.jsonArray.orEmpty().map { it.jsonObject["unique_identifier"].text() },
        )
    }

    /** Duffel API 호출. 실패하면 Duffel이 준 오류 문구로 예외를 던진다. */
    private fun duffel(method: String, url: String, json: String?, what: String): JsonObject {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 15_000
            readTimeout = 40_000
            doOutput = json != null
            setRequestProperty("Authorization", "Bearer $duffelToken")
            setRequestProperty("Duffel-Version", "v2")
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Content-Type", "application/json")
        }
        try {
            if (json != null) conn.outputStream.use { it.write(json.toByteArray()) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            val parsed = runCatching { Json.parseToJsonElement(text).jsonObject }.getOrNull()
            if (code !in 200..299) {
                val err = parsed?.get("errors")?.jsonArray?.firstOrNull()?.jsonObject
                if (err?.get("code").text() == "offer_no_longer_available") {
                    error("이 항공편은 시간이 지나 만료됐어요. 항공편을 다시 검색해 주세요.")
                }
                error("$what 실패: ${err?.get("message").text().ifEmpty { "HTTP $code" }}")
            }
            return parsed ?: error("$what 결과를 읽지 못했어요.")
        } finally {
            conn.disconnect()
        }
    }

    private fun JsonElement?.text(): String = (this as? JsonPrimitive)?.contentOrNull.orEmpty()

    companion object {
        private const val DUFFEL_URL =
            "https://api.duffel.com/air/offer_requests?return_offers=true&supplier_timeout=10000"
        private const val MAX_OFFERS = 3
        private const val RATE_CACHE_MS = 6 * 60 * 60 * 1000L
        private val rateCache = java.util.concurrent.ConcurrentHashMap<String, Pair<KrwRate, Long>>()
    }
}
