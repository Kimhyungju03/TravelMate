package com.cookandroid.travelmate.ui.tripdetail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cookandroid.travelmate.agent.TravelAgent
import com.cookandroid.travelmate.BuildConfig
import com.cookandroid.travelmate.data.Booking
import com.cookandroid.travelmate.data.ChatMessage
import com.cookandroid.travelmate.data.PaymentApi
import com.cookandroid.travelmate.data.TravelApi
import com.cookandroid.travelmate.ui.booking.CheckoutDraft
import com.cookandroid.travelmate.ui.booking.PaymentOutcome
import com.cookandroid.travelmate.ui.booking.PaymentRequest
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.Instant
import com.cookandroid.travelmate.data.TransitApi
import com.cookandroid.travelmate.data.Trip
import com.cookandroid.travelmate.data.TripRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class TripDetailViewModel(
    private val uid: String,
    private val tripId: String,
    private val transit: TransitApi? = null,
    private val repo: TripRepository = TripRepository(),
) : ViewModel() {

    /** 지금 AI가 무엇을 하고 있는지 (화면 표시용). */
    private val _status = MutableStateFlow("")
    val status: StateFlow<String> = _status.asStateFlow()

    private val travelApi = TravelApi()
    private val paymentApi = PaymentApi()

    private val agent = TravelAgent(
        saveItinerary = { summary, days -> repo.saveItinerary(uid, tripId, summary, days) },
        api = travelApi,
        transit = transit,
        rememberFlights = { result -> repo.saveLastFlightSearch(uid, tripId, result.toString()) },
        selectFlight = { offerId -> prepareBooking(offerId) },
        rememberHotels = { result -> repo.saveLastHotelSearch(uid, tripId, result.toString()) },
        selectHotel = { choice -> prepareHotelBooking(choice) },
    ).apply { onStatus = { _status.value = it } }

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private val _sending = MutableStateFlow(false)
    val sending: StateFlow<Boolean> = _sending.asStateFlow()

    val trip: StateFlow<Trip?> = repo.observeTrip(uid, tripId)
        .catch { _error.value = "여행을 불러오지 못했어요: ${it.message}" }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val messages: StateFlow<List<ChatMessage>> = repo.observeMessages(uid, tripId)
        .catch { _error.value = "대화를 불러오지 못했어요: ${it.message}" }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** 보내기에 실패해 입력창에 되돌려 놓을 글 (화면이 가져가면 null로). */
    private val _restoreInput = MutableStateFlow<String?>(null)
    val restoreInput: StateFlow<String?> = _restoreInput.asStateFlow()

    fun inputRestored() {
        _restoreInput.value = null
    }

    fun clearError() {
        _error.value = null
    }

    fun send(text: String) {
        val message = text.trim()
        val currentTrip = trip.value
        if (message.isEmpty() || _sending.value || currentTrip == null) return

        val history = messages.value
        _sending.value = true
        viewModelScope.launch {
            var userMessageId: String? = null
            try {
                userMessageId = repo.addMessage(uid, tripId, "user", message)
                val answer = agent.reply(currentTrip, history, message)
                repo.addMessage(uid, tripId, "model", answer)
            } catch (t: Throwable) {
                // 답을 못 받은 질문은 대화에서 빼고, 입력창에 되돌려 다시 보낼 수 있게 한다.
                userMessageId?.let { id -> runCatching { repo.deleteMessage(uid, tripId, id) } }
                _restoreInput.value = message
                _error.value = t.toKoreanMessage()
            } finally {
                _sending.value = false
            }
        }
    }

    // ───────────────────────── 예약 + 결제 ─────────────────────────

    val bookings: StateFlow<List<Booking>> = repo.observeBookings(uid, tripId)
        .catch { _error.value = "예약을 불러오지 못했어요: ${it.message}" }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** 탑승객 정보를 입력 중인 예약 (null이면 입력 화면 닫힘). */
    private val _checkoutBookingId = MutableStateFlow<String?>(null)
    val checkoutBookingId: StateFlow<String?> = _checkoutBookingId.asStateFlow()

    /** 열려 있는 결제창 (null이면 닫힘). */
    private val _payment = MutableStateFlow<PaymentRequest?>(null)
    val payment: StateFlow<PaymentRequest?> = _payment.asStateFlow()

    /** 결제 후 승인·발권 처리 중인지. */
    private val _processing = MutableStateFlow(false)
    val processing: StateFlow<Boolean> = _processing.asStateFlow()

    private val _bookingError = MutableStateFlow<String?>(null)
    val bookingError: StateFlow<String?> = _bookingError.asStateFlow()

    private var pendingPassengers: List<TravelApi.PassengerInfo> = emptyList()

    /** 예약별 입력 중인 탑승객 정보 (결제창에 다녀와도 남아 있게). */
    private val drafts = mutableMapOf<String, CheckoutDraft>()

    fun draftFor(booking: Booking): CheckoutDraft = drafts.getOrPut(booking.id) { CheckoutDraft(booking) }

    fun clearBookingError() {
        _bookingError.value = null
    }

    /** AI의 select_flight 도구: 최신 가격을 확인하고 '결제 대기' 예약을 만든다. */
    private suspend fun prepareBooking(offerId: String) = run {
        val offer = travelApi.getOffer(offerId)
        val rate = travelApi.krwRate(offer.currency)?.perUnit
            ?: error("환율을 가져오지 못해 원화 금액을 계산할 수 없어요. 잠시 뒤 다시 시도해 주세요.")
        val amountKrw = Math.round(offer.totalAmount.toDouble() * rate / 100.0) * 100
        val bookingId = repo.addBooking(uid, tripId, offer, amountKrw)
        buildJsonObject {
            put("ok", true)
            put("bookingId", bookingId)
            put("airline", offer.airline)
            put("amountKrw", amountKrw)
            put("originalPrice", "${offer.totalAmount} ${offer.currency}")
            put("expiresAt", offer.expiresAt)
            put("nextStep", "예약 탭에서 탑승객 정보 입력 후 테스트 결제")
        }
    }

    /** AI의 select_hotel 도구: 숙소 '모의 예약'을 결제 대기 상태로 만든다. */
    private suspend fun prepareHotelBooking(c: TravelAgent.HotelChoice) = run {
        val checkIn = java.time.LocalDate.parse(c.checkIn.trim())
        val checkOut = java.time.LocalDate.parse(c.checkOut.trim())
        val nights = java.time.temporal.ChronoUnit.DAYS.between(checkIn, checkOut)
        require(!checkIn.isBefore(java.time.LocalDate.now())) {
            "체크인 날짜(${checkIn})가 이미 지났어요. 오늘 이후 날짜로 다시 알려 주세요."
        }
        require(nights in 1..30) { "체크아웃은 체크인 다음 날부터 30박 이내여야 해요." }
        require(c.rooms in 1..5 && c.guests in 1..10) { "객실은 1~5개, 투숙객은 1~10명이어야 해요." }
        require(c.pricePerNightKrw in 10_000..5_000_000) { "1박 가격(원)이 올바르지 않아요." }
        val total = c.pricePerNightKrw * nights * c.rooms
        val lines = listOf(
            c.address.ifBlank { "주소 정보 없음" },
            "체크인 ${checkIn} → 체크아웃 ${checkOut} (${nights}박)",
            "객실 ${c.rooms}개 · 투숙객 ${c.guests}명 · 1박 예상가 ${"%,d".format(c.pricePerNightKrw)}원",
            "모의 예약 (실제 숙소에 예약되지 않아요)",
        )
        val bookingId = repo.addHotelBooking(uid, tripId, c.name, lines, c.pricePerNightKrw, total)
        buildJsonObject {
            put("ok", true)
            put("bookingId", bookingId)
            put("hotel", c.name)
            put("nights", nights)
            put("amountKrw", total)
            put("nextStep", "예약 탭에서 대표 투숙객 정보 입력 후 테스트 결제 (모의 예약)")
        }
    }

    fun openCheckout(bookingId: String) {
        _bookingError.value = null
        _checkoutBookingId.value = bookingId
    }

    fun closeCheckout() {
        _checkoutBookingId.value = null
    }

    fun deleteBooking(bookingId: String) {
        viewModelScope.launch {
            runCatching { repo.deleteBooking(uid, tripId, bookingId) }
                .onFailure { _bookingError.value = "예약을 지우지 못했어요: ${it.message}" }
        }
    }

    /** 탑승객 정보를 확인하고 결제창을 연다. 문제가 있으면 오류 문구를 돌려준다. */
    fun startPayment(booking: Booking, passengers: List<TravelApi.PassengerInfo>, contactName: String): String? {
        if (!paymentApi.isConfigured) {
            return "토스페이먼츠 테스트 키가 없어요. local.properties에 TOSS_CLIENT_KEY와 TOSS_SECRET_KEY를 넣고 다시 빌드해 주세요."
        }
        val expires = runCatching { Instant.parse(booking.expiresAt) }.getOrNull()
        if (expires != null && expires.isBefore(Instant.now().plusSeconds(120))) {
            return "이 항공편은 곧 만료되거나 이미 만료됐어요. AI에게 항공편을 다시 검색해 달라고 해 주세요."
        }
        pendingPassengers = passengers
        _payment.value = PaymentRequest(
            clientKey = paymentApi.clientKey,
            customerKey = "user_$uid".padEnd(22, '0'),
            // 결제 시도마다 다른 주문번호 (영문/숫자/-/_ 6~64자)
            orderId = "tm-${booking.id}-${System.currentTimeMillis() % 1_000_000}",
            orderName = if (booking.kind == "hotel") {
                "숙소 ${booking.airline}".take(100)
            } else {
                "항공권 ${booking.airline} ${booking.slices.firstOrNull()?.substringBefore("  ").orEmpty()}".trim()
            },
            amount = booking.amountKrw,
            customerEmail = passengers.first().email,
            customerName = contactName,
        )
        return null
    }

    /** 결제창 결과 처리: 결제 승인 → Duffel 발권. 발권이 실패하면 결제를 자동 취소(환불)한다. */
    fun onPaymentResult(outcome: PaymentOutcome) {
        val request = _payment.value ?: return
        _payment.value = null
        val bookingId = _checkoutBookingId.value ?: return
        val booking = bookings.value.firstOrNull { it.id == bookingId } ?: return

        when (outcome) {
            is PaymentOutcome.Failure -> {
                _bookingError.value = if (outcome.code == "USER_CANCEL" || outcome.code == "PAY_PROCESS_CANCELED") {
                    "결제를 취소했어요."
                } else {
                    "결제 실패: ${outcome.message}"
                }
            }

            is PaymentOutcome.Success -> {
                // 결제창이 돌려준 금액·주문번호가 우리가 요청한 것과 같은지 꼭 확인한다.
                if (outcome.orderId != request.orderId || outcome.amount != request.amount) {
                    _bookingError.value = "결제 정보가 요청과 달라요. 결제를 진행하지 않았어요."
                    return
                }
                _processing.value = true
                viewModelScope.launch {
                    try {
                        processPaidBooking(booking, outcome)
                        _checkoutBookingId.value = null
                    } catch (t: Throwable) {
                        _bookingError.value = t.message ?: "예약 처리 중 오류가 났어요."
                    } finally {
                        _processing.value = false
                    }
                }
            }
        }
    }

    /**
     * 개발용: 토스 결제창 없이 결제가 된 것으로 치고 Duffel 발권만 진행한다.
     * 에뮬레이터에는 카드사·백신 앱이 없어 실제 결제창을 끝까지 못 가기 때문에 만든 기능. 디버그 빌드에서만 동작.
     */
    fun simulatePayment(booking: Booking, passengers: List<TravelApi.PassengerInfo>): String? {
        if (!BuildConfig.DEBUG) return "개발용 빌드에서만 쓸 수 있어요."
        val expires = runCatching { Instant.parse(booking.expiresAt) }.getOrNull()
        if (expires != null && expires.isBefore(Instant.now().plusSeconds(60))) {
            return "이 항공편은 만료됐어요. AI에게 항공편을 다시 검색해 달라고 해 주세요."
        }
        pendingPassengers = passengers
        _processing.value = true
        viewModelScope.launch {
            try {
                processPaidBooking(booking, paid = null)
                _checkoutBookingId.value = null
            } catch (t: Throwable) {
                _bookingError.value = t.message ?: "예약 처리 중 오류가 났어요."
            } finally {
                _processing.value = false
            }
        }
        return null
    }

    /** paid가 null이면 개발용 '결제 건너뛰기' (토스 승인·취소를 하지 않는다). */
    private suspend fun processPaidBooking(booking: Booking, paid: PaymentOutcome.Success?) {
        repo.updateBooking(
            uid, tripId, booking.id,
            mapOf("status" to "processing", "paymentKey" to (paid?.paymentKey ?: "SIMULATED")),
        )

        // 1) 결제 승인 (여기서 실패하면 돈이 빠져나가지 않은 상태)
        val confirmed = if (paid == null) null else try {
            paymentApi.confirm(paid.paymentKey, paid.orderId, paid.amount)
        } catch (t: Throwable) {
            repo.updateBooking(uid, tripId, booking.id, mapOf("status" to "pending_payment", "errorMessage" to (t.message ?: "")))
            throw t
        }

        // 숙소는 모의 예약이라 Duffel 없이 앱이 확정 번호를 만든다.
        if (booking.kind == "hotel") {
            val code = "TMH-" + (1..6).map { "ABCDEFGHJKLMNPQRSTUVWXYZ23456789".random() }.joinToString("")
            repo.updateBooking(
                uid, tripId, booking.id,
                mapOf(
                    "status" to "confirmed",
                    "bookingReference" to code,
                    "passengerNames" to pendingPassengers.map { "${it.familyName} ${it.givenName}" },
                    "receiptUrl" to (confirmed?.receiptUrl ?: ""),
                    "paymentMethod" to if (paid == null) "결제 건너뜀 (개발용)" else (confirmed?.method ?: ""),
                    "errorMessage" to "",
                ),
            )
            return
        }

        // 2) Duffel 발권. 실패하면 방금 승인한 결제를 취소(환불)한다.
        try {
            val offer = travelApi.getOffer(booking.offerId)
            val order = travelApi.createOrder(offer, pendingPassengers)
            repo.updateBooking(
                uid, tripId, booking.id,
                mapOf(
                    "status" to "confirmed",
                    "bookingReference" to order.bookingReference,
                    "duffelOrderId" to order.orderId,
                    "ticketNumbers" to order.ticketNumbers,
                    "passengerNames" to pendingPassengers.map { "${it.familyName} ${it.givenName}" },
                    "receiptUrl" to (confirmed?.receiptUrl ?: ""),
                    "paymentMethod" to if (paid == null) "결제 건너뜀 (개발용)" else (confirmed?.method ?: ""),
                    "errorMessage" to "",
                ),
            )
        } catch (t: Throwable) {
            val message = if (paid == null) {
                "발권 실패: ${t.message}"
            } else {
                val refund = runCatching { paymentApi.cancel(paid.paymentKey, "항공권 발권 실패로 자동 취소") }
                "발권 실패: ${t.message}. " +
                    if (refund.isSuccess) "결제는 자동으로 취소(환불)했어요." else "결제 취소도 실패했어요: ${refund.exceptionOrNull()?.message}"
            }
            repo.updateBooking(uid, tripId, booking.id, mapOf("status" to "failed", "errorMessage" to message))
            throw IllegalStateException(message, t)
        }
    }

    fun clearChat() {
        viewModelScope.launch {
            try {
                repo.clearMessages(uid, tripId)
            } catch (t: Throwable) {
                _error.value = "대화를 지우지 못했어요: ${t.message}"
            }
        }
    }
}

/** 자주 나는 AI 오류를 알아보기 쉽게 바꾼다. */
private fun Throwable.toKoreanMessage(): String {
    val raw = "${javaClass.simpleName}: ${message.orEmpty()}"
    return when {
        raw.contains("App Check", ignoreCase = true) || raw.contains("AppCheck", ignoreCase = true) ->
            "App Check 인증에 실패했어요. Logcat의 디버그 토큰을 Firebase 콘솔에 등록해 주세요.\n($raw)"
        raw.contains("ServiceDisabled") ||
            raw.contains("API has not been used", ignoreCase = true) || raw.contains("SERVICE_DISABLED") ->
            "Firebase 콘솔 → AI Logic에서 '시작하기'를 눌러 Gemini Developer API를 켜 주세요. 켠 직후라면 몇 분 뒤 다시 시도하세요."
        raw.contains("deadline", ignoreCase = true) || raw.contains("timeout", ignoreCase = true) ->
            "AI 응답이 너무 오래 걸려 여러 번 시도했지만 실패했어요. 잠시 뒤에 다시 보내 주세요."
        raw.contains("high demand", ignoreCase = true) || raw.contains("overloaded", ignoreCase = true) ||
            raw.contains("503") ->
            "지금 Gemini 서버가 붐벼서 여러 번 시도했지만 답을 받지 못했어요. 잠시 뒤에 다시 보내 주세요."
        raw.contains("quota", ignoreCase = true) || raw.contains("429") ->
            "두 AI 모델의 무료 사용량을 모두 넘었어요. 분당 한도면 1분 뒤, 하루 한도면 오후 5시(한국 시간)쯤 다시 쓸 수 있어요."
        raw.contains("not found", ignoreCase = true) && raw.contains("model", ignoreCase = true) ->
            "모델(${TravelAgent.MODEL_NAME})을 찾지 못했어요. 모델 이름을 확인해야 해요.\n($raw)"
        else -> "AI 응답 중 오류가 났어요.\n($raw)"
    }
}
