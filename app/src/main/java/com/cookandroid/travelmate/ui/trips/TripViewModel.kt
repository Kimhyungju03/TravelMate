package com.cookandroid.travelmate.ui.trips

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cookandroid.travelmate.data.Trip
import com.cookandroid.travelmate.data.TripRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeParseException

class TripViewModel(
    private val repo: TripRepository = TripRepository(),
) : ViewModel() {

    private val uid = MutableStateFlow<String?>(null)

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    @OptIn(ExperimentalCoroutinesApi::class)
    val trips: StateFlow<List<Trip>> = uid
        .flatMapLatest { id ->
            if (id == null) flowOf(emptyList())
            else repo.observeTrips(id).catch { _error.value = "목록을 불러오지 못했어요: ${it.message}" }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** 로그인한 사용자가 바뀌면 호출. 로그아웃이면 null → 목록 읽기를 멈춘다. */
    fun setUser(id: String?) {
        if (uid.value != id) _error.value = null
        uid.value = id
    }

    fun clearError() {
        _error.value = null
    }

    /** 입력을 검사하고 저장한다. 문제가 있으면 오류 문구를 돌려준다(성공 시 null). */
    fun addTrip(title: String, destination: String, startDate: String, endDate: String, memo: String): String? {
        val id = uid.value ?: return "로그인이 필요해요."
        if (title.isBlank() || destination.isBlank()) return "여행 이름과 목적지를 입력하세요."
        val start = parseDate(startDate) ?: return "출발일을 2026-12-20 형식으로 입력하세요."
        val end = parseDate(endDate) ?: return "도착일을 2026-12-25 형식으로 입력하세요."
        if (end.isBefore(start)) return "도착일이 출발일보다 빨라요."

        viewModelScope.launch {
            try {
                repo.addTrip(
                    id,
                    Trip(
                        title = title.trim(),
                        destination = destination.trim(),
                        startDate = start.toString(),
                        endDate = end.toString(),
                        memo = memo.trim(),
                    ),
                )
            } catch (t: Throwable) {
                _error.value = "저장하지 못했어요: ${t.message}"
            }
        }
        return null
    }

    fun deleteTrip(tripId: String) {
        val id = uid.value ?: return
        viewModelScope.launch {
            try {
                repo.deleteTrip(id, tripId)
            } catch (t: Throwable) {
                _error.value = "삭제하지 못했어요: ${t.message}"
            }
        }
    }

    private fun parseDate(text: String): LocalDate? = try {
        LocalDate.parse(text.trim())
    } catch (_: DateTimeParseException) {
        null
    }
}
