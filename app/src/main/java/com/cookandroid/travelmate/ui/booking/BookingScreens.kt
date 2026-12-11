package com.cookandroid.travelmate.ui.booking

import androidx.activity.compose.BackHandler
import androidx.compose.material3.AlertDialog
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.cookandroid.travelmate.BuildConfig
import com.cookandroid.travelmate.data.Booking
import com.cookandroid.travelmate.data.TravelApi
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private fun won(amount: Long) = NumberFormat.getNumberInstance(Locale.KOREA).format(amount) + "원"

private fun localTime(iso: String): String = runCatching {
    Instant.parse(iso).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("HH:mm"))
}.getOrDefault(iso)

private fun statusLabel(status: String) = when (status) {
    "pending_payment" -> "결제 대기"
    "processing" -> "처리 중"
    "confirmed" -> "예약 완료 (테스트)"
    "hotel_confirmed" -> "모의 예약 완료"
    "failed" -> "실패"
    else -> status
}

/** '예약' 탭: AI가 만든 예약 목록. */
@Composable
fun BookingsTab(
    bookings: List<Booking>,
    error: String?,
    onErrorShown: () -> Unit,
    onCheckout: (String) -> Unit,
    onDelete: (String) -> Unit,
) {
    val uriHandler = LocalUriHandler.current
    Column(Modifier.fillMaxSize()) {
        error?.let {
            Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.weight(1f))
                TextButton(onClick = onErrorShown) { Text("닫기") }
            }
        }
        if (bookings.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                Text("아직 예약이 없어요.\n'AI 대화'에서 항공편을 검색한 뒤 \"1번으로 예약해 줘\"라고 말해 보세요.")
            }
            return
        }
        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(bookings, key = { it.id }) { b ->
                Card(
                    Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                    colors = androidx.compose.material3.CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    elevation = androidx.compose.material3.CardDefaults.cardElevation(defaultElevation = 1.dp),
                ) {
                    Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                (if (b.kind == "hotel") "🏨 " else "✈️ ") + b.airline,
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.weight(1f),
                            )
                            StatusChip(b.status)
                        }
                        b.slices.forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        Text(
                            if (b.kind == "hotel") "총 ${won(b.amountKrw)} (예상가)" else "${won(b.amountKrw)}  (${b.totalAmount} ${b.currency})",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        if (b.kind == "hotel") {
                            Text("숙소 · 대표 투숙객 1명 입력", style = MaterialTheme.typography.bodySmall)
                        } else {
                            Text("탑승객 ${b.passengerSlots.size}명", style = MaterialTheme.typography.bodySmall)
                        }

                        when (b.status) {
                            "pending_payment" -> {
                                val expired = runCatching { Instant.parse(b.expiresAt).isBefore(Instant.now()) }.getOrDefault(false)
                                if (expired) {
                                    Text(
                                        if (b.kind == "hotel") "예약 대기 시간이 지났어요. AI에게 다시 예약해 달라고 해 주세요."
                                        else "가격 유효 시간이 지났어요. AI에게 항공편을 다시 찾아 달라고 해 주세요.",
                                        color = MaterialTheme.colorScheme.error,
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                } else {
                                    Text("이 가격은 ${localTime(b.expiresAt)}까지 유효해요.", style = MaterialTheme.typography.bodySmall)
                                }
                                if (b.errorMessage.isNotBlank()) {
                                    Text(b.errorMessage, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    // 만료된 예약은 결제할 수 없으니 버튼을 숨기고 삭제만 남긴다
                                    if (!expired) {
                                        Button(onClick = { onCheckout(b.id) }, shape = RoundedCornerShape(50)) {
                                            Text(if (b.kind == "hotel") "투숙객 입력 & 결제" else "탑승객 입력 & 결제")
                                        }
                                    }
                                    TextButton(onClick = { onDelete(b.id) }) { Text("삭제", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                                }
                            }
                            "confirmed" -> {
                                Text("예약번호: ${b.bookingReference}", style = MaterialTheme.typography.titleSmall)
                                if (b.paymentKey == "SIMULATED") {
                                    Text("결제창은 건너뛰었어요 (개발용 테스트)", style = MaterialTheme.typography.bodySmall)
                                }
                                if (b.ticketNumbers.isNotEmpty()) {
                                    Text("전자항공권: ${b.ticketNumbers.joinToString()}", style = MaterialTheme.typography.bodySmall)
                                }
                                if (b.passengerNames.isNotEmpty()) {
                                    Text(
                                        (if (b.kind == "hotel") "대표 투숙객: " else "탑승객: ") + b.passengerNames.joinToString(),
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                                if (b.receiptUrl.isNotBlank()) {
                                    TextButton(onClick = { uriHandler.openUri(b.receiptUrl) }) { Text("결제 영수증 보기") }
                                }
                            }
                            "failed" -> {
                                Text(b.errorMessage, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                                TextButton(onClick = { onDelete(b.id) }) { Text("삭제") }
                            }
                            "processing" -> Text("결제 승인과 발권을 처리하는 중이에요…", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
    }
}

/** 탑승객 한 명의 입력 값. */
class PassengerForm(val slot: TravelApi.PassengerSlot) {
    var familyName by mutableStateOf("")
    var givenName by mutableStateOf("")
    var bornOn by mutableStateOf("")
    var gender by mutableStateOf("m")
}

/**
 * 결제 화면에 다녀와도 입력이 지워지지 않도록 ViewModel이 들고 있는 입력 내용.
 * (화면에만 두면 결제창으로 바뀌는 순간 사라진다.)
 */
class CheckoutDraft(booking: Booking) {
    val forms: List<PassengerForm> = booking.passengerSlots.map { PassengerForm(it) }
    var email by mutableStateOf("")
    var phone by mutableStateOf("")
}

/** 탑승객 정보 입력 화면. 결제하기를 누르면 onSubmit이 결제창을 연다 (문제가 있으면 오류 문구 반환). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PassengerFormScreen(
    booking: Booking,
    draft: CheckoutDraft,
    processing: Boolean,
    error: String?,
    onSubmit: (passengers: List<TravelApi.PassengerInfo>, contactName: String) -> String?,
    onClose: () -> Unit,
    /** 개발용: 결제창 없이 바로 발권 (디버그 빌드에서만 버튼이 보임). */
    onSimulate: ((passengers: List<TravelApi.PassengerInfo>) -> String?)? = null,
) {
    BackHandler(enabled = !processing, onBack = onClose)
    val forms = draft.forms
    var email by draft::email
    var phone by draft::phone
    var problem by remember { mutableStateOf<String?>(null) }
    // 결제 직전 확인: 검사를 통과한 탑승객 목록과 '개발용 건너뛰기'인지 여부
    var confirm by remember { mutableStateOf<Pair<List<TravelApi.PassengerInfo>, Boolean>?>(null) }

    confirm?.let { (passengers, simulate) ->
        PaymentConfirmDialog(
            booking = booking,
            people = passengers.size,
            simulate = simulate,
            onConfirm = {
                confirm = null
                problem = if (simulate) {
                    onSimulate?.invoke(passengers)
                } else {
                    val contact = forms.first().let { "${it.familyName} ${it.givenName}" }
                    onSubmit(passengers, contact)
                }
            },
            onDismiss = { confirm = null },
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (booking.kind == "hotel") "투숙객 정보" else "탑승객 정보") },
                navigationIcon = { TextButton(onClick = onClose, enabled = !processing) { Text("← 닫기") } },
            )
        },
    ) { padding ->
        if (processing) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator()
                    Spacer(Modifier.height(12.dp))
                    Text("결제를 승인하고 항공권을 발권하고 있어요…")
                }
            }
            return@Scaffold
        }
        Column(
            Modifier.fillMaxSize().padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("${booking.airline} · ${won(booking.amountKrw)}", style = MaterialTheme.typography.titleMedium)
            booking.slices.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
            Text(
                "테스트 예약이에요. 실제 개인정보 대신 가짜 정보를 넣어도 돼요 (예: HONG / GILDONG). 이름은 여권처럼 영문으로 써 주세요.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
            )
            if (BuildConfig.DEBUG) {
                // 개발용: 가짜 탑승객 정보를 한 번에 채운다 (실제 개인정보를 넣지 않아도 되게).
                androidx.compose.material3.OutlinedButton(
                    onClick = {
                        val names = listOf("GILDONG", "MINJI", "JIHO", "SEOYUN", "JUNSEO", "HAEUN", "DOYUN", "SUA", "YEJUN")
                        forms.forEachIndexed { i, f ->
                            f.familyName = "HONG"
                            f.givenName = names[i % names.size]
                            f.gender = if (i % 2 == 0) "m" else "f"
                            f.bornOn = if (f.slot.type == "adult") {
                                "19${85 + i % 10}-0${1 + i % 9}-15"
                            } else {
                                // 아이는 나이에 맞는 생년월일 (만 나이가 slot.age가 되도록)
                                LocalDate.now().minusYears((f.slot.age ?: 8).toLong()).minusDays(30).toString()
                            }
                        }
                        email = "test@example.com"
                        phone = "010-1234-5678"
                        problem = null
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("테스트 정보 자동 입력") }
            }
            HorizontalDivider()

            forms.forEachIndexed { index, f ->
                val kind = when {
                    booking.kind == "hotel" -> "대표 투숙객"
                    f.slot.type == "adult" -> "어른"
                    f.slot.age != null -> "아이 (${f.slot.age}세)"
                    else -> f.slot.type
                }
                Text(if (booking.kind == "hotel") kind else "탑승객 ${index + 1} · $kind", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        f.familyName, { f.familyName = it.uppercase() }, label = { Text("성 (영문)") },
                        singleLine = true, modifier = Modifier.weight(1f),
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                    )
                    OutlinedTextField(
                        f.givenName, { f.givenName = it.uppercase() }, label = { Text("이름 (영문)") },
                        singleLine = true, modifier = Modifier.weight(1f),
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                    )
                }
                OutlinedTextField(
                    f.bornOn, { f.bornOn = it }, label = { Text("생년월일 (1990-01-31)") },
                    singleLine = true, modifier = Modifier.fillMaxWidth(),
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("성별")
                    FilterChip(selected = f.gender == "m", onClick = { f.gender = "m" }, label = { Text("남") })
                    FilterChip(selected = f.gender == "f", onClick = { f.gender = "f" }, label = { Text("여") })
                }
                HorizontalDivider()
            }

            Text("연락처 (모든 탑승객 공통)", style = MaterialTheme.typography.titleSmall)
            OutlinedTextField(
                email, { email = it.trim() }, label = { Text("이메일") }, singleLine = true,
                modifier = Modifier.fillMaxWidth(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
            )
            OutlinedTextField(
                phone, { phone = it }, label = { Text("휴대폰 번호 (010-1234-5678)") }, singleLine = true,
                modifier = Modifier.fillMaxWidth(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
            )

            (problem ?: error)?.let { Text(it, color = MaterialTheme.colorScheme.error) }

            Button(
                onClick = {
                    val result = validate(forms, email, phone)
                    problem = result.first
                    result.second?.let { passengers -> confirm = passengers to false }
                },
                modifier = Modifier.fillMaxWidth().height(56.dp),
                shape = RoundedCornerShape(16.dp),
            ) { Text("${won(booking.amountKrw)} 결제하기", style = MaterialTheme.typography.titleMedium) }

            if (BuildConfig.DEBUG && onSimulate != null) {
                androidx.compose.material3.OutlinedButton(
                    onClick = {
                        val result = validate(forms, email, phone)
                        problem = result.first
                        result.second?.let { passengers -> confirm = passengers to true }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                ) { Text("결제창 건너뛰고 발권 (개발용)") }
                Text(
                    "에뮬레이터에는 카드사·백신 앱이 없어 결제창을 끝까지 진행할 수 없어요. 이 버튼은 결제가 된 것으로 치고 Duffel 테스트 발권만 해요.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Spacer(Modifier.size(24.dp))
        }
    }
}

/** 입력 검사. (오류 문구, 정상일 때 탑승객 목록) */
private fun validate(
    forms: List<PassengerForm>,
    email: String,
    phone: String,
): Pair<String?, List<TravelApi.PassengerInfo>?> {
    val nameRegex = Regex("^[A-Z][A-Z '\\-]{0,19}$")
    if (!Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$").matches(email)) return "이메일 형식이 올바르지 않아요." to null
    val digits = phone.filter { it.isDigit() }
    if (!digits.startsWith("01") || digits.length !in 10..11) return "휴대폰 번호를 010-1234-5678 형식으로 넣어 주세요." to null
    val e164 = "+82" + digits.drop(1)

    val today = LocalDate.now()
    val result = forms.mapIndexed { i, f ->
        val n = i + 1
        if (!nameRegex.matches(f.familyName.trim()) || !nameRegex.matches(f.givenName.trim())) {
            return "탑승객 $n: 이름은 영문 대문자로 1~20자여야 해요." to null
        }
        val born = runCatching { LocalDate.parse(f.bornOn.trim()) }.getOrNull()
            ?: return "탑승객 $n: 생년월일을 1990-01-31 형식으로 넣어 주세요." to null
        if (born.isAfter(today)) return "탑승객 $n: 생년월일이 미래예요." to null
        val age = java.time.Period.between(born, today).years
        if (f.slot.type == "adult" && age < 18) return "탑승객 $n: 어른 자리는 만 18세 이상이어야 해요." to null
        TravelApi.PassengerInfo(
            slotId = f.slot.id,
            givenName = f.givenName.trim(),
            familyName = f.familyName.trim(),
            bornOn = born.toString(),
            gender = f.gender,
            email = email,
            phoneE164 = e164,
        )
    }
    return null to result
}

/** 결제 직전에 금액과 내용을 한 번 더 보여 주고 확인받는 창. */
@Composable
private fun PaymentConfirmDialog(
    booking: Booking,
    people: Int,
    simulate: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val hotel = booking.kind == "hotel"
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (simulate) "이대로 발권할까요?" else "이대로 결제할까요?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(won(booking.amountKrw), style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.primary)
                Column(
                    Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(14.dp))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(if (hotel) "🏨 ${booking.airline}" else "✈️ ${booking.airline}", style = MaterialTheme.typography.titleSmall)
                    booking.slices.take(if (hotel) 2 else 2).forEach {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text(
                        if (hotel) "대표 투숙객 1명" else "탑승객 ${people}명",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    if (simulate) "개발용 버튼이라 결제창 없이 바로 발권해요. 실제 돈은 나가지 않아요."
                    else "토스 테스트 결제창으로 이동해요. 테스트 결제라 실제 돈은 나가지 않아요.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            Button(onClick = onConfirm, shape = RoundedCornerShape(50)) { Text(if (simulate) "발권하기" else "결제하기") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("다시 볼게요") } },
    )
}

/** 예약 상태 배지: 확정은 민트, 결제 대기는 파랑, 실패는 빨강. */
@Composable
private fun StatusChip(status: String) {
    val (bg, fg) = when (status) {
        "confirmed" -> MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
        "failed" -> MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
        else -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
    }
    Text(
        statusLabel(status),
        modifier = Modifier.background(bg, RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 4.dp),
        color = fg,
        style = MaterialTheme.typography.labelMedium,
    )
}
