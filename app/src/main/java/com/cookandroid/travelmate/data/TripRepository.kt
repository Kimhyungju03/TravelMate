package com.cookandroid.travelmate.data

import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await

/** 여행 한 건. 날짜는 "2026-12-20" 형식의 문자열. */
data class Trip(
    val id: String = "",
    val title: String = "",
    val destination: String = "",
    val startDate: String = "",
    val endDate: String = "",
    val memo: String = "",
    /** AI가 만든 일정 요약 (없으면 빈 문자열). */
    val itinerarySummary: String = "",
    /** AI가 만든 날짜별 일정. */
    val itinerary: List<DayPlan> = emptyList(),
    /** 마지막 항공권 검색 결과 (JSON 글). AI가 "1번 예약해 줘"를 알아듣게 기억해 둔다. */
    val lastFlightSearch: String = "",
    /** 마지막 숙소 검색 결과 (JSON 글). */
    val lastHotelSearch: String = "",
)

/** 항공권 예약 한 건. 상태: pending_payment → processing → confirmed / failed. */
data class Booking(
    val id: String,
    val status: String,
    /** "flight"(항공권) 또는 "hotel"(숙소, 모의 예약). */
    val kind: String = "flight",
    val offerId: String,
    val airline: String,
    val slices: List<String>,
    val totalAmount: String,
    val currency: String,
    val amountKrw: Long,
    val passengerSlots: List<TravelApi.PassengerSlot>,
    val expiresAt: String,
    val bookingReference: String = "",
    val ticketNumbers: List<String> = emptyList(),
    val passengerNames: List<String> = emptyList(),
    val receiptUrl: String = "",
    val paymentKey: String = "",
    val errorMessage: String = "",
)

/** 하루 일정. */
data class DayPlan(
    val date: String,
    val title: String,
    val items: List<PlanItem>,
)

/** 일정 한 줄. */
data class PlanItem(
    val time: String,
    val place: String,
    val activity: String,
    val note: String = "",
)

/** AI 대화 한 줄. role: "user"(나) 또는 "model"(AI). */
data class ChatMessage(
    val id: String,
    val role: String,
    val text: String,
)

/**
 * Firestore에 여행을 저장한다.
 * 경로: users/{uid}/trips/{tripId}            — 여행 + AI 일정
 *       users/{uid}/trips/{tripId}/messages   — AI 대화 기록
 */
class TripRepository(
    private val db: FirebaseFirestore = FirebaseFirestore.getInstance(),
) {
    private fun trips(uid: String) = db.collection("users").document(uid).collection("trips")
    private fun messages(uid: String, tripId: String) =
        trips(uid).document(tripId).collection("messages")
    private fun bookings(uid: String, tripId: String) =
        trips(uid).document(tripId).collection("bookings")

    suspend fun saveLastFlightSearch(uid: String, tripId: String, json: String) {
        trips(uid).document(tripId).update("lastFlightSearch", json).await()
    }

    suspend fun saveLastHotelSearch(uid: String, tripId: String, json: String) {
        trips(uid).document(tripId).update("lastHotelSearch", json).await()
    }

    /** 숙소 '모의 예약'을 결제 대기 상태로 저장한다. lines는 카드에 보여 줄 설명 줄들. */
    suspend fun addHotelBooking(
        uid: String,
        tripId: String,
        hotelName: String,
        lines: List<String>,
        pricePerNightKrw: Long,
        amountKrw: Long,
    ): String = bookings(uid, tripId).add(
        mapOf(
            "kind" to "hotel",
            "status" to "pending_payment",
            "offerId" to "",
            "airline" to hotelName,
            "slices" to lines,
            "totalAmount" to pricePerNightKrw.toString(),
            "currency" to "KRW/박",
            "amountKrw" to amountKrw,
            "passengerSlots" to listOf(mapOf("id" to "guest", "type" to "adult", "age" to null)),
            "expiresAt" to java.time.Instant.now().plusSeconds(30 * 60).toString(),
            "createdAt" to Timestamp.now(),
        )
    ).await().id

    /** 고른 항공편을 '결제 대기' 예약으로 저장하고 id를 돌려준다. */
    suspend fun addBooking(uid: String, tripId: String, offer: TravelApi.OfferDetails, amountKrw: Long): String =
        bookings(uid, tripId).add(
            mapOf(
                "status" to "pending_payment",
                "offerId" to offer.offerId,
                "airline" to offer.airline,
                "slices" to offer.slices,
                "totalAmount" to offer.totalAmount,
                "currency" to offer.currency,
                "amountKrw" to amountKrw,
                "passengerSlots" to offer.passengers.map { mapOf("id" to it.id, "type" to it.type, "age" to it.age) },
                "expiresAt" to offer.expiresAt,
                "createdAt" to Timestamp.now(),
            )
        ).await().id

    suspend fun updateBooking(uid: String, tripId: String, bookingId: String, fields: Map<String, Any?>) {
        bookings(uid, tripId).document(bookingId).update(fields + ("updatedAt" to Timestamp.now())).await()
    }

    suspend fun deleteBooking(uid: String, tripId: String, bookingId: String) {
        bookings(uid, tripId).document(bookingId).delete().await()
    }

    @Suppress("UNCHECKED_CAST")
    fun observeBookings(uid: String, tripId: String): Flow<List<Booking>> = callbackFlow {
        val registration = bookings(uid, tripId)
            .orderBy("createdAt", Query.Direction.DESCENDING)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    close(error)
                    return@addSnapshotListener
                }
                val list = snapshot?.documents.orEmpty().map { d ->
                    Booking(
                        id = d.id,
                        status = d.getString("status").orEmpty(),
                        kind = d.getString("kind") ?: "flight",
                        offerId = d.getString("offerId").orEmpty(),
                        airline = d.getString("airline").orEmpty(),
                        slices = (d.get("slices") as? List<String>).orEmpty(),
                        totalAmount = d.getString("totalAmount").orEmpty(),
                        currency = d.getString("currency").orEmpty(),
                        amountKrw = d.getLong("amountKrw") ?: 0,
                        passengerSlots = (d.get("passengerSlots") as? List<Map<String, Any?>>).orEmpty().map {
                            TravelApi.PassengerSlot(
                                id = it["id"] as? String ?: "",
                                type = it["type"] as? String ?: "",
                                age = (it["age"] as? Number)?.toInt(),
                            )
                        },
                        expiresAt = d.getString("expiresAt").orEmpty(),
                        bookingReference = d.getString("bookingReference").orEmpty(),
                        ticketNumbers = (d.get("ticketNumbers") as? List<String>).orEmpty(),
                        passengerNames = (d.get("passengerNames") as? List<String>).orEmpty(),
                        receiptUrl = d.getString("receiptUrl").orEmpty(),
                        paymentKey = d.getString("paymentKey").orEmpty(),
                        errorMessage = d.getString("errorMessage").orEmpty(),
                    )
                }
                trySend(list)
            }
        awaitClose { registration.remove() }
    }

    /** 여행 목록을 실시간으로 내보낸다 (출발일 순). */
    fun observeTrips(uid: String): Flow<List<Trip>> = callbackFlow {
        val registration = trips(uid)
            .orderBy("startDate", Query.Direction.ASCENDING)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    close(error)
                    return@addSnapshotListener
                }
                trySend(snapshot?.documents.orEmpty().map { it.toTrip() })
            }
        awaitClose { registration.remove() }
    }

    /** 여행 한 건을 실시간으로 내보낸다 (삭제되면 null). */
    fun observeTrip(uid: String, tripId: String): Flow<Trip?> = callbackFlow {
        val registration = trips(uid).document(tripId).addSnapshotListener { snapshot, error ->
            if (error != null) {
                close(error)
                return@addSnapshotListener
            }
            trySend(snapshot?.takeIf { it.exists() }?.toTrip())
        }
        awaitClose { registration.remove() }
    }

    suspend fun addTrip(uid: String, trip: Trip) {
        trips(uid).add(
            mapOf(
                "title" to trip.title,
                "destination" to trip.destination,
                "startDate" to trip.startDate,
                "endDate" to trip.endDate,
                "memo" to trip.memo,
                "createdAt" to Timestamp.now(),
            )
        ).await()
    }

    /** 여행과 그 대화 기록, 예약 기록까지 함께 지운다. */
    suspend fun deleteTrip(uid: String, tripId: String) {
        clearMessages(uid, tripId)
        bookings(uid, tripId).get().await().documents.forEach { it.reference.delete().await() }
        trips(uid).document(tripId).delete().await()
    }

    /** AI가 만든 일정을 여행 문서에 저장한다 (기존 일정은 덮어씀). */
    suspend fun saveItinerary(uid: String, tripId: String, summary: String, days: List<DayPlan>) {
        trips(uid).document(tripId).update(
            mapOf(
                "itinerarySummary" to summary,
                "itinerary" to days.map { day ->
                    mapOf(
                        "date" to day.date,
                        "title" to day.title,
                        "items" to day.items.map { item ->
                            mapOf(
                                "time" to item.time,
                                "place" to item.place,
                                "activity" to item.activity,
                                "note" to item.note,
                            )
                        },
                    )
                },
                "itineraryUpdatedAt" to Timestamp.now(),
            )
        ).await()
    }

    /** 대화 기록을 시간 순으로 실시간 내보낸다. */
    fun observeMessages(uid: String, tripId: String): Flow<List<ChatMessage>> = callbackFlow {
        val registration = messages(uid, tripId)
            .orderBy("createdAt", Query.Direction.ASCENDING)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    close(error)
                    return@addSnapshotListener
                }
                val list = snapshot?.documents.orEmpty().map { doc ->
                    ChatMessage(
                        id = doc.id,
                        role = doc.getString("role").orEmpty(),
                        text = doc.getString("text").orEmpty(),
                    )
                }
                trySend(list)
            }
        awaitClose { registration.remove() }
    }

    /** 메시지를 저장하고 그 id를 돌려준다. */
    suspend fun addMessage(uid: String, tripId: String, role: String, text: String): String =
        messages(uid, tripId).add(
            mapOf("role" to role, "text" to text, "createdAt" to Timestamp.now())
        ).await().id

    suspend fun deleteMessage(uid: String, tripId: String, messageId: String) {
        messages(uid, tripId).document(messageId).delete().await()
    }

    suspend fun clearMessages(uid: String, tripId: String) {
        val msgs = messages(uid, tripId).get().await()
        msgs.documents.chunked(400).forEach { chunk ->
            val batch = db.batch()
            chunk.forEach { batch.delete(it.reference) }
            batch.commit().await()
        }
    }
}

@Suppress("UNCHECKED_CAST")
private fun DocumentSnapshot.toTrip(): Trip {
    val rawDays = get("itinerary") as? List<Map<String, Any?>> ?: emptyList()
    val days = rawDays.map { d ->
        val rawItems = d["items"] as? List<Map<String, Any?>> ?: emptyList()
        DayPlan(
            date = d["date"] as? String ?: "",
            title = d["title"] as? String ?: "",
            items = rawItems.map { i ->
                PlanItem(
                    time = i["time"] as? String ?: "",
                    place = i["place"] as? String ?: "",
                    activity = i["activity"] as? String ?: "",
                    note = i["note"] as? String ?: "",
                )
            },
        )
    }
    return Trip(
        id = id,
        title = getString("title").orEmpty(),
        destination = getString("destination").orEmpty(),
        startDate = getString("startDate").orEmpty(),
        endDate = getString("endDate").orEmpty(),
        memo = getString("memo").orEmpty(),
        itinerarySummary = getString("itinerarySummary").orEmpty(),
        itinerary = days,
        lastFlightSearch = getString("lastFlightSearch").orEmpty(),
        lastHotelSearch = getString("lastHotelSearch").orEmpty(),
    )
}
