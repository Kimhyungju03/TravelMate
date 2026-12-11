package com.cookandroid.travelmate.agent

import com.cookandroid.travelmate.data.ChatMessage
import com.cookandroid.travelmate.data.DayPlan
import com.cookandroid.travelmate.data.PlanItem
import com.cookandroid.travelmate.data.Trip
import com.cookandroid.travelmate.data.HotelApi
import com.cookandroid.travelmate.data.TransitApi
import com.cookandroid.travelmate.data.TravelApi
import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.FunctionCallPart
import com.google.firebase.ai.type.FunctionDeclaration
import com.google.firebase.ai.type.FunctionResponsePart
import com.google.firebase.ai.type.GenerativeBackend
import com.google.firebase.ai.type.RequestOptions
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.Tool
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import android.util.Log
import com.google.firebase.ai.type.content
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject

/**
 * 여행 AI 에이전트.
 *
 * Firebase AI Logic(Gemini Developer API)으로 Gemini를 부른다. API 키는 앱에 넣지 않는다.
 * 사용자의 말에 답하다가, 일정을 만들거나 고칠 때는 `save_itinerary` 도구를 호출하고
 * 앱이 그 결과를 Firestore에 저장한 뒤 다시 Gemini에 알려준다 (tool use 루프).
 */
class TravelAgent(
    /** Gemini가 save_itinerary를 부르면 실행할 저장 함수. */
    private val saveItinerary: suspend (summary: String, days: List<DayPlan>) -> Unit,
    /** 항공권 검색 등 외부 여행 API. */
    private val api: TravelApi = TravelApi(),
    /** 한국 대중교통 길찾기 (ODsay). 없으면 이 도구를 쓰지 않는다. */
    private val transit: TransitApi? = null,
    /** 항공권 검색 결과를 기억해 둘 함수 (다음 대화에서 "1번 예약해 줘"를 알아듣기 위해). */
    private val rememberFlights: suspend (JsonObject) -> Unit = {},
    /** 고른 항공편을 '결제 대기' 예약으로 만드는 함수. 결과 JSON을 돌려준다. */
    private val selectFlight: (suspend (offerId: String) -> JsonObject)? = null,
    /** 숙소 검색 (OpenStreetMap). */
    private val hotels: HotelApi = HotelApi(),
    /** 숙소 검색 결과를 기억해 둘 함수. */
    private val rememberHotels: suspend (JsonObject) -> Unit = {},
    /** 고른 숙소를 '결제 대기' 모의 예약으로 만드는 함수. */
    private val selectHotel: (suspend (HotelChoice) -> JsonObject)? = null,
) {
    /** AI가 고른 숙소와 예약 조건. */
    data class HotelChoice(
        val hotelId: String,
        val name: String,
        val address: String,
        val checkIn: String,
        val checkOut: String,
        val guests: Int,
        val rooms: Int,
        val pricePerNightKrw: Long,
    )

    /** 화면에 보여 줄 진행 상황 (예: "항공편을 검색하고 있어요…"). */
    var onStatus: (String) -> Unit = {}

    /** 한 번의 reply() 안에서 같은 도구 호출 결과를 재사용한다 (재시도 때 항공권을 또 검색하지 않도록). */
    private val toolCache = mutableMapOf<String, JsonObject>()

    companion object {
        /**
         * 기본 모델: 가볍고 빠른 모델 (무료, 도구 호출 지원). 바뀌면 여기만 고치면 된다.
         * 측정해 보니 무료 구간에서 flash는 40초 넘게 걸리는 일이 잦았고 flash-lite는 2초 안팎이었다.
         */
        const val MODEL_NAME = "gemini-3.5-flash-lite"

        /** 기본 모델이 바쁘거나 무료 사용량을 다 썼을 때 대신 쓸 모델. 사용량 한도는 모델마다 따로다. */
        const val FALLBACK_MODEL_NAME = "gemini-3.8-flash"

        /** 모델마다 몇 번 시도할지와, 실패 후 기다릴 시간(밀리초). */
        private const val RETRIES_PER_MODEL = 2
        private val RETRY_DELAYS_MS = longArrayOf(1_500, 3_000)

        /** 한 번의 질문에 도구를 최대 몇 번까지 부를 수 있게 할지 (무한 반복 방지). */
        private const val MAX_TOOL_ROUNDS = 4

        private const val TAG = "TravelAgent"

        private const val SAVE_ITINERARY = "save_itinerary"
        private const val SEARCH_FLIGHTS = "search_flights"
        private const val SEARCH_TRANSIT_KOREA = "search_transit_korea"
        private const val SELECT_FLIGHT = "select_flight"
        private const val SEARCH_HOTELS = "search_hotels"
        private const val SELECT_HOTEL = "select_hotel"
    }

    private val searchHotelsTool = FunctionDeclaration(
        SEARCH_HOTELS,
        "지역(도시·동네·역 이름) 근처의 실제 숙소 이름·주소·위치를 OpenStreetMap에서 찾는다. 가격은 주지 않는다.",
        mapOf(
            "area" to Schema.string("찾을 지역. 예: 'Hakata Station, Fukuoka', '후쿠오카 텐진', 'Shibuya, Tokyo'"),
        ),
    )

    private val selectHotelTool = FunctionDeclaration(
        SELECT_HOTEL,
        "사용자가 숙소를 고르면 호출한다. 그 숙소를 '결제 대기' 모의 예약으로 만든다. " +
            "실제 숙소 예약이 아니라 앱 안의 모의 예약이다.",
        mapOf(
            "hotel_id" to Schema.string("search_hotels 결과의 id 그대로"),
            "name" to Schema.string("숙소 이름"),
            "address" to Schema.string("숙소 주소 (검색 결과 그대로)"),
            "check_in" to Schema.string("체크인 날짜 YYYY-MM-DD"),
            "check_out" to Schema.string("체크아웃 날짜 YYYY-MM-DD"),
            "guests" to Schema.integer("투숙객 수"),
            "rooms" to Schema.integer("객실 수"),
            "price_per_night_krw" to Schema.integer("1박 1객실 예상 가격(원). 네가 그 지역·숙소 종류 시세로 추정한 값"),
        ),
    )

    private val selectFlightTool = FunctionDeclaration(
        SELECT_FLIGHT,
        "사용자가 검색 결과 중 예약할 항공편을 고르면 호출한다. 그 항공편을 '결제 대기' 예약으로 만든다. " +
            "실제 결제·발권은 사용자가 '예약' 탭에서 탑승객 정보를 넣고 결제해야 끝난다.",
        mapOf("offer_id" to Schema.string("고른 항공편의 id (검색 결과의 id 값 그대로)")),
    )

    private val searchTransitKoreaTool = FunctionDeclaration(
        SEARCH_TRANSIT_KOREA,
        "한국 안에서 대중교통(지하철·버스) 경로를 실시간 데이터로 찾는다. 예: 집 → 인천공항, 김해공항 → 부산역. " +
            "해외(일본 등)에서는 쓸 수 없다. 걸리는 시간이 짧은 순서로 최대 3개를 돌려준다.",
        mapOf(
            "origin" to Schema.string("출발지. 한국의 역 이름, 장소 이름 또는 도로명 주소 (예: 서울역, 강남구 테헤란로 152)"),
            "destination" to Schema.string("도착지. 한국의 장소 (예: 인천국제공항 제1여객터미널)"),
        ),
    )

    private val searchFlightsTool = FunctionDeclaration(
        SEARCH_FLIGHTS,
        "항공권을 검색한다 (테스트 모드: 가짜 항공사 데이터). 사용자가 항공편, 비행기표, 가격을 물으면 호출한다. " +
            "가격이 싼 순서로 최대 3개를 돌려준다.",
        mapOf(
            "origin" to Schema.string("출발 공항 IATA 코드 (예: 인천 ICN, 김포 GMP, 김해 PUS)"),
            "destination" to Schema.string("도착 공항 IATA 코드 (예: 후쿠오카 FUK, 도쿄 나리타 NRT)"),
            "departure_date" to Schema.string("가는 날, YYYY-MM-DD"),
            "return_date" to Schema.string("돌아오는 날, YYYY-MM-DD (왕복일 때만)"),
            "adults" to Schema.integer("어른 수 (만 18세 이상), 1~9"),
            "child_ages" to Schema.array(Schema.integer("아이 나이"), description = "아이들의 나이 목록 (0~17)"),
        ),
        optionalParameters = listOf("return_date", "child_ages"),
    )

    private val saveItineraryTool = FunctionDeclaration(
        SAVE_ITINERARY,
        "여행 일정을 앱에 저장한다. 일정을 새로 만들거나 고칠 때마다 전체 일정을 넣어 호출한다. " +
            "기존 일정은 이 값으로 통째로 바뀐다.",
        mapOf(
            "summary" to Schema.string("일정 전체를 한두 문장으로 요약"),
            "days" to Schema.array(
                Schema.obj(
                    mapOf(
                        "date" to Schema.string("날짜, YYYY-MM-DD 형식"),
                        "title" to Schema.string("그날의 주제 (예: 시부야·하라주쿠 쇼핑)"),
                        "items" to Schema.array(
                            Schema.obj(
                                mapOf(
                                    "time" to Schema.string("시작 시각, HH:MM 형식"),
                                    "place" to Schema.string("장소 이름"),
                                    "activity" to Schema.string("할 일"),
                                    "note" to Schema.string("팁, 이동 방법, 예상 비용 등"),
                                ),
                                optionalProperties = listOf("note"),
                            ),
                            description = "그날 일정, 시간 순",
                        ),
                    ),
                ),
                description = "날짜별 일정, 여행 첫날부터 마지막 날까지",
            ),
        ),
    )

    /**
     * 사용자 메시지에 답한다.
     * @param history 지금까지의 대화 (이번 메시지는 제외)
     * @return AI의 답변 글
     */
    suspend fun reply(trip: Trip, history: List<ChatMessage>, userText: String): String {
        // 서버가 바쁠 때(503 등)는 잠깐 기다렸다 다시 시도하고, 그래도 안 되면 가벼운 모델로 바꿔 본다.
        toolCache.clear()
        var lastError: Throwable? = null
        for (modelName in listOf(MODEL_NAME, FALLBACK_MODEL_NAME)) {
            for (attempt in 0 until RETRIES_PER_MODEL) {
                try {
                    return replyWith(modelName, trip, history, userText)
                } catch (t: Throwable) {
                    if (t is CancellationException || !t.isTemporary()) throw t
                    Log.w(TAG, "temporary error on $modelName (try ${attempt + 1}): ${t.message}")
                    lastError = t
                    // 시간 초과나 사용량 초과면 같은 모델을 또 부르지 말고 바로 다른 모델로 넘어간다.
                    if (t.isTimeout() || t.isQuota()) break
                    onStatus("AI 서버가 바빠서 다시 시도하고 있어요…")
                    delay(RETRY_DELAYS_MS[attempt])
                }
            }
        }
        Log.w(TAG, "all models failed: ${lastError?.message}")
        throw lastError ?: IllegalStateException("AI 응답 실패")
    }

    private fun Throwable.isTimeout(): Boolean {
        val text = "${javaClass.simpleName} ${message.orEmpty()}"
        return listOf("deadline", "504", "timeout", "timed out").any { text.contains(it, ignoreCase = true) }
    }

    private fun Throwable.isQuota(): Boolean {
        val text = "${javaClass.simpleName} ${message.orEmpty()}"
        return listOf("quota", "429", "RESOURCE_EXHAUSTED").any { text.contains(it, ignoreCase = true) }
    }

    /** 잠시 뒤 다시 하면 될 수도 있는 오류인지 (서버 과부하, 일시적 장애). */
    private fun Throwable.isTemporary(): Boolean {
        val text = "${javaClass.simpleName} ${message.orEmpty()}"
        return listOf(
            "high demand", "overloaded", "503", "UNAVAILABLE", "try again later", "500", "INTERNAL",
            "deadline", "504", "timeout", "timed out",
            "quota", "429", "RESOURCE_EXHAUSTED",
        )
            .any { text.contains(it, ignoreCase = true) }
    }

    private suspend fun replyWith(modelName: String, trip: Trip, history: List<ChatMessage>, userText: String): String {
        val model = Firebase.ai(backend = GenerativeBackend.googleAI()).generativeModel(
            modelName = modelName,
            tools = listOf(Tool.functionDeclarations(listOfNotNull(saveItineraryTool, searchFlightsTool, searchTransitKoreaTool.takeIf { transit != null }, selectFlightTool.takeIf { selectFlight != null }, searchHotelsTool, selectHotelTool.takeIf { selectHotel != null }))),
            systemInstruction = content { text(systemPrompt(trip)) },
            // 생각을 짧게 해서 답을 빨리 받는다 (일정 짜기에는 이 정도로 충분).
            // 한 번의 요청이 40초를 넘으면 포기하고 다른 모델로 넘어간다.
            requestOptions = RequestOptions(40_000L),
            generationConfig = generationConfig {
                thinkingConfig = thinkingConfig { thinkingLevel = ThinkingLevel.LOW }
            },
        )

        val chat = model.startChat(
            history.filter { it.text.isNotBlank() && (it.role == "user" || it.role == "model") }
                .map { msg -> content(role = msg.role) { text(msg.text) } }
        )

        onStatus("AI가 생각하고 있어요…")
        var started = System.currentTimeMillis()
        var response = chat.sendMessage(userText)
        Log.d(TAG, "$modelName answered in ${System.currentTimeMillis() - started}ms, calls=${response.functionCalls.map { it.name }}")
        var rounds = 0
        val called = mutableSetOf<String>()
        suspend fun runToolLoop() {
            while (response.functionCalls.isNotEmpty() && rounds < MAX_TOOL_ROUNDS) {
                rounds++
                called += response.functionCalls.map { it.name }
                val results = response.functionCalls.map { call -> runTool(call) }
                onStatus("AI가 결과를 정리하고 있어요…")
                started = System.currentTimeMillis()
                response = chat.sendMessage(content(role = "user") { results.forEach { part(it) } })
                Log.d(TAG, "$modelName answered in ${System.currentTimeMillis() - started}ms, calls=${response.functionCalls.map { it.name }}")
            }
        }
        runToolLoop()

        // 안전장치: 가벼운 모델이 도구를 부르지 않고 "저장했어요"라고만 말하는 일이 있다.
        // 일정을 저장했다고 하거나 "1일차 …"처럼 일정을 글로만 써 놓고 save_itinerary를 안 불렀으면,
        // 실제로 저장하라고 한 번 더 요청한다.
        val text = response.text.orEmpty()
        val claimsSaved = Regex("(일정|계획).{0,30}(저장했|저장해 ?(두|놓)었|저장되었|저장됐)").containsMatchIn(text)
        // 도구를 하나도 안 부르고 시각(12:00 등)을 여러 개 적은 답이면 일정을 글로만 쓴 것으로 본다.
        val writesPlan = called.isEmpty() && text.contains("일정") &&
            Regex("\\d{1,2}:\\d{2}").findAll(text).count() >= 4
        if ((claimsSaved || writesPlan) && SAVE_ITINERARY !in called) {
            Log.w(TAG, "model wrote or claimed an itinerary without calling the tool; asking it to call save_itinerary")
            onStatus("일정을 저장하고 있어요…")
            response = chat.sendMessage(
                "방금 일정을 글로만 쓰고 save_itinerary 도구를 호출하지 않아서 앱에 저장되지 않았어. " +
                    "방금 말한 일정 전체로 지금 save_itinerary를 호출해서 저장하고, 결과를 짧게 알려 줘."
            )
            runToolLoop()
        }

        return response.text?.trim().takeUnless { it.isNullOrEmpty() }
            ?: if (rounds > 0) "일정을 저장했어요. '일정' 탭에서 확인해 보세요." else "답변을 만들지 못했어요. 다시 물어봐 주세요."
    }

    private suspend fun runTool(call: FunctionCallPart): FunctionResponsePart {
        val key = call.name + call.args.toString()
        val result = toolCache[key] ?: runToolUncached(call).also { toolCache[key] = it }
        return FunctionResponsePart(call.name, result, call.id)
    }

    private suspend fun runToolUncached(call: FunctionCallPart): JsonObject {
        val started = System.currentTimeMillis()
        val result: JsonObject = when (call.name) {
            SAVE_ITINERARY -> try {
                onStatus("일정을 저장하고 있어요…")
                val summary = call.args["summary"].asText()
                val days = parseDays(call.args["days"])
                if (days.isEmpty()) {
                    error("days가 비어 있어요")
                }
                saveItinerary(summary, days)
                JsonObject(mapOf("ok" to JsonPrimitive(true), "savedDays" to JsonPrimitive(days.size)))
            } catch (t: Throwable) {
                JsonObject(mapOf("ok" to JsonPrimitive(false), "error" to JsonPrimitive(t.message ?: "저장 실패")))
            }

            SEARCH_FLIGHTS -> try {
                onStatus("항공편을 검색하고 있어요… (최대 10초)")
                searchFlightsAndRemember(
                    origin = call.args["origin"].asText(),
                    destination = call.args["destination"].asText(),
                    departureDate = call.args["departure_date"].asText(),
                    returnDate = call.args["return_date"].asText().ifBlank { null },
                    adults = call.args["adults"].asText().toDoubleOrNull()?.toInt() ?: 1,
                    childAges = (call.args["child_ages"] as? JsonArray).orEmpty()
                        .mapNotNull { it.asText().toDoubleOrNull()?.toInt() },
                )
            } catch (t: Throwable) {
                JsonObject(mapOf("ok" to JsonPrimitive(false), "error" to JsonPrimitive(t.message ?: "검색 실패")))
            }

            SELECT_FLIGHT -> try {
                onStatus("항공편 예약을 준비하고 있어요…")
                checkNotNull(selectFlight) { "예약 기능을 쓸 수 없어요." }(call.args["offer_id"].asText())
            } catch (t: Throwable) {
                JsonObject(mapOf("ok" to JsonPrimitive(false), "error" to JsonPrimitive(t.message ?: "예약 준비 실패")))
            }

            SEARCH_HOTELS -> try {
                onStatus("숙소를 찾고 있어요…")
                hotels.searchHotels(call.args["area"].asText()).also { result ->
                    runCatching { rememberHotels(result) }.onFailure { Log.w(TAG, "숙소 검색 결과 저장 실패: ${it.message}") }
                }
            } catch (t: Throwable) {
                JsonObject(mapOf("ok" to JsonPrimitive(false), "error" to JsonPrimitive(t.message ?: "숙소 검색 실패")))
            }

            SELECT_HOTEL -> try {
                onStatus("숙소 예약을 준비하고 있어요…")
                checkNotNull(selectHotel) { "숙소 예약 기능을 쓸 수 없어요." }(
                    HotelChoice(
                        hotelId = call.args["hotel_id"].asText(),
                        name = call.args["name"].asText(),
                        address = call.args["address"].asText(),
                        checkIn = call.args["check_in"].asText(),
                        checkOut = call.args["check_out"].asText(),
                        guests = call.args["guests"].asText().toDoubleOrNull()?.toInt() ?: 1,
                        rooms = call.args["rooms"].asText().toDoubleOrNull()?.toInt() ?: 1,
                        pricePerNightKrw = call.args["price_per_night_krw"].asText().toDoubleOrNull()?.toLong() ?: 0,
                    )
                )
            } catch (t: Throwable) {
                JsonObject(mapOf("ok" to JsonPrimitive(false), "error" to JsonPrimitive(t.message ?: "숙소 예약 준비 실패")))
            }

            SEARCH_TRANSIT_KOREA -> try {
                onStatus("대중교통 경로를 찾고 있어요…")
                checkNotNull(transit) { "길찾기 기능을 쓸 수 없어요." }
                    .searchKorea(call.args["origin"].asText(), call.args["destination"].asText())
            } catch (t: Throwable) {
                JsonObject(mapOf("ok" to JsonPrimitive(false), "error" to JsonPrimitive(t.message ?: "경로 검색 실패")))
            }

            else -> JsonObject(mapOf("ok" to JsonPrimitive(false), "error" to JsonPrimitive("알 수 없는 도구: ${call.name}")))
        }
        Log.d(TAG, "tool ${call.name} took ${System.currentTimeMillis() - started}ms")
        return result
    }

    private suspend fun searchFlightsAndRemember(
        origin: String,
        destination: String,
        departureDate: String,
        returnDate: String?,
        adults: Int,
        childAges: List<Int>,
    ): JsonObject {
        val result = api.searchFlights(origin, destination, departureDate, returnDate, adults, childAges)
        runCatching { rememberFlights(result) }.onFailure { Log.w(TAG, "검색 결과 저장 실패: ${it.message}") }
        return result
    }

    private fun parseDays(element: JsonElement?): List<DayPlan> {
        val array = element as? JsonArray ?: return emptyList()
        return array.map { dayEl ->
            val day = dayEl.jsonObject
            DayPlan(
                date = day["date"].asText(),
                title = day["title"].asText(),
                items = (day["items"]?.jsonArray ?: JsonArray(emptyList())).map { itemEl ->
                    val item = itemEl.jsonObject
                    PlanItem(
                        time = item["time"].asText(),
                        place = item["place"].asText(),
                        activity = item["activity"].asText(),
                        note = item["note"].asText(),
                    )
                },
            )
        }
    }

    private fun JsonElement?.asText(): String = (this as? JsonPrimitive)?.contentOrNull.orEmpty()

    private fun systemPrompt(trip: Trip): String = buildString {
        appendLine("너는 한국인 여행자를 돕는 여행 계획 에이전트 'TravelMate'야. 항상 한국어로, 친절하고 간결하게 답해.")
        appendLine()
        appendLine("[여행 정보]")
        appendLine("- 여행 이름: ${trip.title}")
        appendLine("- 목적지: ${trip.destination}")
        appendLine("- 기간: ${trip.startDate} ~ ${trip.endDate} (한국 출발)")
        if (trip.memo.isNotBlank()) appendLine("- 메모: ${trip.memo}")
        appendLine()
        if (trip.itinerary.isEmpty()) {
            appendLine("[현재 저장된 일정] 없음")
        } else {
            appendLine("[현재 저장된 일정]")
            trip.itinerary.forEach { day ->
                appendLine("${day.date} ${day.title}")
                day.items.forEach { appendLine("  ${it.time} ${it.place} - ${it.activity}${if (it.note.isNotBlank()) " (${it.note})" else ""}") }
            }
        }
        appendLine()
        appendLine("[규칙]")
        appendLine("- 사용자의 취향(동행, 관심사)을 전혀 모를 때만 일정을 만들기 전에 짧게 1~2가지 물어봐. 동행이나 관심사 중 하나라도 말했거나 '알아서' 해 달라고 하면 묻지 말고 바로 일정을 만들어 저장해. 출발 공항은 따로 말이 없으면 인천(ICN)으로 가정해.")
        appendLine("- 일정을 만들거나 고치면 반드시 save_itinerary 도구로 여행 기간 전체 일정을 저장해. 날짜는 여행 기간 안에서만 써.")
        appendLine("- save_itinerary를 실제로 호출하기 전에는 절대 '저장했다'고 말하지 마. 글로만 일정을 쓰면 앱에 저장되지 않아.")
        appendLine("- 첫날은 한국에서 출발해 도착하는 이동 시간을, 마지막 날은 귀국 이동을 고려해 일정을 가볍게 짜.")
        appendLine("- 저장한 뒤에는 일정을 전부 다시 나열하지 말고, 핵심만 3~5줄로 요약하고 '일정' 탭에서 볼 수 있다고 알려줘.")
        appendLine("- 항공편을 물으면 search_flights 도구로 찾아. 출발 공항을 모르면 인천(ICN)으로 가정하고 그렇게 말해. 인원은 [여행 정보]나 대화에서 알 수 있으면 쓰고, 모르면 먼저 물어봐.")
        appendLine("- 도구 결과에 ok:false와 error가 오면 지어내지 말고, 그 error 내용을 그대로 짧게 사용자에게 알려 줘. 점검 중이라고 둘러대지 마.")
        appendLine("- 항공권 검색 결과는 테스트 데이터야 (Duffel Airways 같은 가짜 항공사, 실제가 아닌 가격). 결과를 보여 줄 때 테스트 데이터라고 꼭 밝혀.")
        appendLine("- 항공편은 싼 순서로 2~3개만, 항공사·출발/도착 시각(현지 시각)·경유 여부·총 가격을 짧게 보여 줘.")
        appendLine("- 가격은 totalKrwApprox가 있으면 '약 400,300원 (273.76 EUR)'처럼 원화를 먼저, 천 단위 쉼표를 넣어 써. 환율 기준일(exchangeRate.date)은 맨 끝에 한 번만 짧게 밝혀.")
        appendLine("- 한국 안의 이동(예: 집 → 인천공항)을 물으면 search_transit_korea 도구로 실시간 경로를 찾아. 출발지를 모르면 먼저 물어봐 (집 주소는 동네나 가까운 역 정도면 충분하다고 안내).")
        appendLine("- 경로 결과의 from/to(실제로 검색한 위치)를 '출발: … / 도착: …'으로 먼저 짧게 밝혀. 사용자가 말한 곳과 달라 보이면 그렇다고 말하고 더 정확한 장소를 물어봐.")
        appendLine("- 경로는 가장 빠른 것 1~2개만, 총 시간·요금·환승 횟수와 단계(지하철/버스/도보)를 짧게 보여 줘. 공항은 국제선 출발 2~3시간 전 도착을 권해.")
        appendLine("- 해외(일본 등) 안의 이동은 실시간 검색 도구가 없어. 네가 아는 일반적인 경로(예: 후쿠오카 공항 → 하카타역 지하철 약 5분)를 안내하되, 반드시 '일반적인 경로이며 실시간 정보가 아니에요'라고 밝혀.")
        if (trip.lastFlightSearch.isNotBlank()) {
            appendLine()
            appendLine("[최근 항공권 검색 결과 (JSON, 항공편 id 포함)]")
            appendLine(trip.lastFlightSearch.take(6000))
            appendLine()
        }
        appendLine("- 사용자가 항공편을 고르면(예: '1번으로 예약해 줘') 최근 검색 결과에서 그 항공편의 id로 select_flight를 호출해. 검색 결과가 없거나 오래됐으면 먼저 search_flights로 다시 찾아.")
        appendLine("- select_flight가 성공하면 고른 항공편의 항공사, 출발 시각, 결제 금액(amountKrw, 원화)을 한 줄로 다시 알려 줘.")
        appendLine("- select_flight가 성공해도 아직 예약이 끝난 게 아니야. '예약 탭에서 탑승객 정보(영문 이름)를 넣고 테스트 결제를 하면 발권돼요'라고 안내하고, 항공편은 약 30분 뒤 만료된다고 알려 줘. 절대 '예약 완료'라고 말하지 마.")
        appendLine("- 결제와 예약은 모두 테스트 모드라 실제 돈이 나가지 않고 실제 비행기표도 아니야.")
        if (trip.lastHotelSearch.isNotBlank()) {
            appendLine()
            appendLine("[최근 숙소 검색 결과 (JSON, 숙소 id 포함)]")
            appendLine(trip.lastHotelSearch.take(5000))
            appendLine()
        }
        appendLine("- 숙소를 물으면 search_hotels로 실제 숙소를 찾아(지역은 영문 지명이 더 잘 찾아져). 결과에는 가격이 없으니, 3~4곳을 골라 이름·종류·위치와 함께 '1박 예상 가격(원)'을 네가 시세로 추정해 '예상가'라고 밝혀 보여 줘.")
        appendLine("- 사용자가 숙소를 고르면 select_hotel을 호출해. 체크인·체크아웃은 [여행 정보]의 기간을 기본으로 하고, 인원은 대화에서 알 수 있으면 쓰고 모르면 물어봐. price_per_night_krw는 네가 보여 준 예상가와 같게 넣어.")
        appendLine("- 숙소 예약은 '모의 예약'이야(실제 호텔에 예약되지 않음). select_hotel이 성공하면 '예약 탭에서 대표 투숙객 정보를 넣고 테스트 결제(또는 결제창 건너뛰기)를 하면 모의 예약이 확정돼요'라고 안내해.")
        appendLine("- 영업시간, 가격 같은 정보는 바뀔 수 있으니 확인이 필요하다고 덧붙여.")
        appendLine("- 앱 화면은 마크다운을 표시하지 못해. **, #, ` 같은 기호 없이 평범한 글과 1. 2. 또는 - 목록만 써.")
        appendLine("- 위 [여행 정보]에 이미 있는 목적지와 기간은 다시 묻지 마.")
    }
}
