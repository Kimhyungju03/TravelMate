package com.cookandroid.travelmate.ui.tripdetail

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cookandroid.travelmate.data.Booking
import com.cookandroid.travelmate.data.ChatMessage
import com.cookandroid.travelmate.data.Trip
import com.cookandroid.travelmate.ui.common.Badge
import com.cookandroid.travelmate.ui.common.dday
import com.cookandroid.travelmate.ui.common.tripPeriod
import com.cookandroid.travelmate.ui.theme.BubbleGradient
import com.cookandroid.travelmate.ui.theme.TripGradient
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import java.text.NumberFormat
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TripDetailScreen(
    trip: Trip?,
    messages: List<ChatMessage>,
    sending: Boolean,
    error: String?,
    onErrorShown: () -> Unit,
    onSend: (String) -> Unit,
    onClearChat: () -> Unit,
    onBack: () -> Unit,
    restoreInput: String? = null,
    onInputRestored: () -> Unit = {},
    status: String = "",
    bookingCount: Int = 0,
    bookingsContent: @Composable () -> Unit = {},
    tab: Int = 0,
    onTabChange: (Int) -> Unit = {},
    bookings: List<Booking> = emptyList(),
) {
    BackHandler(onBack = onBack)
    var confirmClear by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(trip?.title ?: "여행", style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (trip != null) {
                            Text(
                                "${trip.destination} · ${tripPeriod(trip.startDate, trip.endDate)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                },
                navigationIcon = { TextButton(onClick = onBack) { Text("‹ 목록", style = MaterialTheme.typography.titleMedium) } },
                actions = {
                    if (tab == 0 && messages.isNotEmpty()) {
                        TextButton(onClick = { confirmClear = true }) { Text("대화 지우기", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).imePadding()) {
            PrimaryTabRow(selectedTabIndex = tab, containerColor = MaterialTheme.colorScheme.background) {
                Tab(selected = tab == 0, onClick = { onTabChange(0) }, text = { Text("💬 AI 대화") })
                Tab(selected = tab == 1, onClick = { onTabChange(1) }, text = { Text("🗓 일정") })
                Tab(
                    selected = tab == 2, onClick = { onTabChange(2) },
                    text = { Text(if (bookingCount > 0) "🎫 예약 $bookingCount" else "🎫 예약") },
                )
            }
            if (trip == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            } else if (tab == 0) {
                ChatTab(trip, bookings, messages, sending, error, onErrorShown, onSend, restoreInput, onInputRestored, status, onTabChange)
            } else if (tab == 1) {
                ItineraryTab(trip)
            } else {
                bookingsContent()
            }
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("대화 지우기") },
            text = { Text("AI와 나눈 대화를 모두 지울까요? 저장된 일정과 예약은 그대로 남아요.") },
            confirmButton = {
                TextButton(onClick = {
                    onClearChat()
                    confirmClear = false
                }) { Text("지우기") }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("취소") } },
        )
    }
}

// ───────────────────────── 대시보드 ─────────────────────────

private data class FlightPick(val airline: String, val depart: String, val priceKrw: Long?, val price: String)
private data class HotelPick(val name: String, val type: String, val area: String)

private val json = Json { ignoreUnknownKeys = true }
private fun JsonElement?.str(): String = (this as? JsonPrimitive)?.contentOrNull.orEmpty()
private fun won(n: Long) = NumberFormat.getNumberInstance(Locale.KOREA).format(n) + "원"

/** 마지막 항공권 검색 결과(JSON)에서 대시보드에 보여 줄 3개를 꺼낸다. */
private fun flightsOf(trip: Trip): List<FlightPick> = runCatching {
    json.parseToJsonElement(trip.lastFlightSearch).jsonObject["offers"]!!.jsonArray.take(3).map { el ->
        val o = el.jsonObject
        val dep = o["slices"]?.jsonArray?.firstOrNull()?.jsonObject?.get("departAt").str()
        FlightPick(
            airline = o["airline"].str(),
            depart = dep.replace('T', ' ').take(16).drop(5).replace('-', '/'),
            priceKrw = o["totalKrwApprox"].str().toDoubleOrNull()?.toLong(),
            price = o["totalAmount"].str() + " " + o["currency"].str(),
        )
    }
}.getOrDefault(emptyList())

private fun hotelsOf(trip: Trip): List<HotelPick> = runCatching {
    json.parseToJsonElement(trip.lastHotelSearch).jsonObject["hotels"]!!.jsonArray.take(3).map { el ->
        val h = el.jsonObject
        HotelPick(h["name"].str(), h["type"].str(), h["address"].str().split(", ").take(2).joinToString(", "))
    }
}.getOrDefault(emptyList())

/** 채팅 위에 붙어 있는 요약판. 접으면 한 줄, 펼치면 일정·최근 검색·예약 상태. */
@Composable
private fun TripDashboard(trip: Trip, bookings: List<Booking>, onSend: (String) -> Unit, onTabChange: (Int) -> Unit, sending: Boolean) {
    var open by rememberSaveable(trip.id) { mutableStateOf(false) }
    val flights = remember(trip.lastFlightSearch) { flightsOf(trip) }
    val hotels = remember(trip.lastHotelSearch) { hotelsOf(trip) }
    val confirmed = bookings.count { it.status == "confirmed" }
    val pending = bookings.count { it.status == "pending_payment" }
    val badge = dday(trip.startDate, trip.endDate)

    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
    ) {
        // 접힌 상태에서도 보이는 한 줄 요약 (누르면 펼치기/접기)
        Row(
            Modifier
                .fillMaxWidth()
                .background(TripGradient)
                .clickable { open = !open }
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (badge.isNotEmpty()) {
                Badge(badge)
                Spacer(Modifier.width(8.dp))
            }
            Text(
                "🗓 ${trip.itinerary.size}일 · ✈️ ${flights.size} · 🏨 ${hotels.size} · 🎫 $confirmed",
                color = Color.White,
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(if (open) "접기 ▲" else "펼치기 ▼", color = Color.White, style = MaterialTheme.typography.labelMedium)
        }

        AnimatedVisibility(visible = open, enter = expandVertically(), exit = shrinkVertically()) {
            Column(
                Modifier
                    .heightIn(max = 300.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // 일정·예약 요약 (누르면 해당 탭으로)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatTile(
                        "🗓 일정",
                        if (trip.itinerary.isEmpty()) "아직 없음" else "${trip.itinerary.size}일 완성",
                        Modifier.weight(1f),
                    ) { onTabChange(1) }
                    StatTile(
                        "🎫 예약",
                        if (bookings.isEmpty()) "아직 없음" else "확정 $confirmed · 대기 $pending",
                        Modifier.weight(1f),
                    ) { onTabChange(2) }
                }

                SectionTitle("✈️ 최근 찾은 항공권")
                if (flights.isEmpty()) {
                    EmptyLine("아직 검색 전이에요. 아래 '항공권 찾기'를 눌러 보세요.")
                } else {
                    flights.forEachIndexed { i, f ->
                        PickRow(
                            no = i + 1,
                            title = f.airline,
                            sub = "${f.depart} 출발",
                            trailing = f.priceKrw?.let { won(it) } ?: f.price,
                            enabled = !sending,
                        ) { onSend("${i + 1}번 항공편으로 예약해 줘") }
                    }
                }

                SectionTitle("🏨 최근 찾은 숙소")
                if (hotels.isEmpty()) {
                    EmptyLine("아직 검색 전이에요. 아래 '숙소 찾기'를 눌러 보세요.")
                } else {
                    hotels.forEachIndexed { i, h ->
                        PickRow(
                            no = i + 1,
                            title = h.name,
                            sub = listOf(h.type, h.area).filter { it.isNotBlank() }.joinToString(" · "),
                            trailing = null,
                            enabled = !sending,
                        ) { onSend("${i + 1}번 숙소로 예약해 줘") }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatTile(label: String, value: String, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier
            .clip(MaterialTheme.shapes.small)
            .background(MaterialTheme.colorScheme.primaryContainer)
            .clickable(onClick = onClick)
            .padding(12.dp),
    ) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
        Text(value, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
private fun SectionTitle(text: String) = Text(text, style = MaterialTheme.typography.titleSmall)

@Composable
private fun EmptyLine(text: String) =
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun PickRow(no: Int, title: String, sub: String, trailing: String?, enabled: Boolean, onBook: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            "$no",
            modifier = Modifier.size(26.dp).background(MaterialTheme.colorScheme.primaryContainer, CircleShape).padding(top = 3.dp),
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.Bold,
            fontSize = 13.sp,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                listOfNotNull(sub.ifBlank { null }, trailing).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        TextButton(onClick = onBook, enabled = enabled) { Text("예약") }
    }
}

// ───────────────────────── 채팅 ─────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChatTab(
    trip: Trip,
    bookings: List<Booking>,
    messages: List<ChatMessage>,
    sending: Boolean,
    error: String?,
    onErrorShown: () -> Unit,
    onSend: (String) -> Unit,
    restoreInput: String?,
    onInputRestored: () -> Unit,
    status: String,
    onTabChange: (Int) -> Unit,
) {
    var input by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(restoreInput) {
        if (restoreInput != null) {
            if (input.isBlank()) input = restoreInput
            onInputRestored()
        }
    }
    val listState = rememberLazyListState()
    val itemCount = messages.size + (if (sending) 1 else 0)

    LaunchedEffect(itemCount) {
        if (itemCount > 0) listState.animateScrollToItem(itemCount - 1)
    }

    // 자주 하는 요청: 누르면 입력창에 채워 준다 (보내기 전에 고칠 수 있게)
    val quick = listOf(
        "🗓 일정 짜기" to "친구랑 둘이서 맛집 위주로 여유롭게 일정 짜 줘. 나머지는 알아서 정해 줘",
        "✈️ 항공권 찾기" to "인천에서 ${trip.destination} 가는 항공편 어른 2명으로 찾아 줘",
        "🏨 숙소 찾기" to "${trip.destination} 시내 숙소 찾아 줘",
        "🚇 공항 가는 길" to "서울역에서 인천공항 가는 길 알려 줘",
    )

    Column(Modifier.fillMaxSize()) {
        TripDashboard(trip, bookings, onSend, onTabChange, sending)

        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (messages.isEmpty() && !sending) {
                item {
                    Column(Modifier.fillMaxWidth().padding(vertical = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("🧳", fontSize = 44.sp)
                        Text("${trip.destination} 여행, 무엇부터 할까요?", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "아래 버튼을 누르거나 편하게 물어보세요",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            items(messages, key = { it.id }) { msg -> MessageBubble(msg) }
            if (sending) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AiAvatar()
                        Spacer(Modifier.width(8.dp))
                        Row(
                            Modifier
                                .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(18.dp))
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(8.dp))
                            Text(status.ifEmpty { "AI가 생각하고 있어요…" }, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }

        error?.let {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp)
                    .background(MaterialTheme.colorScheme.errorContainer, MaterialTheme.shapes.small)
                    .padding(start = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    it,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onErrorShown) { Text("닫기") }
            }
        }

        // 빠른 요청 칩
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            quick.forEach { (label, text) ->
                AssistChip(
                    onClick = { input = text },
                    label = { Text(label) },
                    shape = RoundedCornerShape(50),
                    colors = AssistChipDefaults.assistChipColors(containerColor = MaterialTheme.colorScheme.surface),
                )
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
        Row(
            Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                placeholder = { Text("무엇이든 물어보세요") },
                modifier = Modifier.weight(1f),
                maxLines = 4,
                shape = RoundedCornerShape(24.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                    unfocusedBorderColor = Color.Transparent,
                ),
            )
            Spacer(Modifier.width(8.dp))
            FilledIconButton(
                onClick = {
                    onSend(input)
                    input = ""
                },
                enabled = input.isNotBlank() && !sending,
                modifier = Modifier.size(48.dp),
            ) { Text("↑", fontSize = 22.sp, fontWeight = FontWeight.Bold) }
        }
    }
}

@Composable
private fun AiAvatar() {
    Box(
        Modifier.size(32.dp).background(TripGradient, CircleShape),
        contentAlignment = Alignment.Center,
    ) { Text("✈️", fontSize = 15.sp) }
}

@Composable
private fun MessageBubble(msg: ChatMessage) {
    val mine = msg.role == "user"
    if (mine) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
            Text(
                msg.text,
                modifier = Modifier
                    .widthIn(max = 300.dp)
                    .background(BubbleGradient, RoundedCornerShape(20.dp, 20.dp, 6.dp, 20.dp))
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                color = Color.White,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    } else {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            AiAvatar()
            Spacer(Modifier.width(8.dp))
            Text(
                msg.text,
                modifier = Modifier
                    .widthIn(max = 300.dp)
                    .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(6.dp, 20.dp, 20.dp, 20.dp))
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                color = MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

// ───────────────────────── 일정 ─────────────────────────

@Composable
private fun ItineraryTab(trip: Trip) {
    val context = androidx.compose.ui.platform.LocalContext.current
    if (trip.itinerary.isEmpty()) {
        Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("🗺️", fontSize = 44.sp)
                Text("아직 일정이 없어요", style = MaterialTheme.typography.titleMedium)
                Text(
                    "'AI 대화'에서 일정을 만들어 달라고 해 보세요",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        return
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (trip.itinerarySummary.isNotBlank()) {
            item {
                Text(
                    trip.itinerarySummary,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.primaryContainer, MaterialTheme.shapes.medium)
                        .padding(14.dp),
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
        }
        items(trip.itinerary.size) { dayIndex ->
            val day = trip.itinerary[dayIndex]
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Badge("DAY ${dayIndex + 1}", bg = MaterialTheme.colorScheme.primary, fg = Color.White)
                        Spacer(Modifier.width(8.dp))
                        Column {
                            Text(day.title, style = MaterialTheme.typography.titleMedium)
                            if (day.date.isNotBlank()) {
                                Text(day.date, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                    day.items.forEachIndexed { index, item ->
                        // 같은 날 바로 앞 장소에서 출발하는 길찾기 (첫 장소는 현재 위치에서 출발)
                        val previous = day.items.getOrNull(index - 1)?.place
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(MaterialTheme.shapes.small)
                                .clickable { openDirections(context, item.place, previous, trip.destination) }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            Text(
                                item.time,
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.width(56.dp),
                            )
                            Column(Modifier.weight(1f)) {
                                Text(item.place, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                                Text(item.activity, style = MaterialTheme.typography.bodyMedium)
                                if (item.note.isNotBlank()) {
                                    Text(item.note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            Text(
                                "길찾기 ›",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(start = 8.dp, top = 2.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Google 지도 길찾기를 연다 (지도 앱이 있으면 앱, 없으면 브라우저). 키·카드가 필요 없는 공개 주소 방식.
 * 장소 이름만으로는 다른 도시의 같은 이름이 잡힐 수 있어 여행 목적지를 함께 붙인다.
 */
private fun openDirections(context: android.content.Context, place: String, from: String?, city: String) {
    fun query(name: String) = if (city.isNotBlank() && !name.contains(city)) "$name, $city" else name
    val uri = android.net.Uri.parse("https://www.google.com/maps/dir/").buildUpon()
        .appendQueryParameter("api", "1")
        .appendQueryParameter("destination", query(place))
        .apply { if (!from.isNullOrBlank()) appendQueryParameter("origin", query(from)) }
        .appendQueryParameter("travelmode", "transit")
        .build()
    try {
        context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, uri))
    } catch (_: android.content.ActivityNotFoundException) {
        android.widget.Toast.makeText(context, "지도를 열 수 있는 앱이 없어요.", android.widget.Toast.LENGTH_SHORT).show()
    }
}
