package com.cookandroid.travelmate.ui.tripdetail

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cookandroid.travelmate.data.ChatMessage
import com.cookandroid.travelmate.data.Trip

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
) {
    BackHandler(onBack = onBack)
    var confirmClear by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(trip?.title ?: "여행") },
                navigationIcon = { TextButton(onClick = onBack) { Text("← 목록") } },
                actions = {
                    if (tab == 0 && messages.isNotEmpty()) {
                        TextButton(onClick = { confirmClear = true }) { Text("대화 지우기") }
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).imePadding()) {
            PrimaryTabRow(selectedTabIndex = tab) {
                Tab(selected = tab == 0, onClick = { onTabChange(0) }, text = { Text("AI 대화") })
                Tab(selected = tab == 1, onClick = { onTabChange(1) }, text = { Text("일정") })
                Tab(
                    selected = tab == 2, onClick = { onTabChange(2) },
                    text = { Text(if (bookingCount > 0) "예약 ($bookingCount)" else "예약") },
                )
            }
            if (trip == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            } else if (tab == 0) {
                ChatTab(trip, messages, sending, error, onErrorShown, onSend, restoreInput, onInputRestored, status)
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
            text = { Text("AI와 나눈 대화를 모두 지울까요? 저장된 일정은 그대로 남아요.") },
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

@Composable
private fun ChatTab(
    trip: Trip,
    messages: List<ChatMessage>,
    sending: Boolean,
    error: String?,
    onErrorShown: () -> Unit,
    onSend: (String) -> Unit,
    restoreInput: String?,
    onInputRestored: () -> Unit,
    status: String,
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

    Column(Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (messages.isEmpty() && !sending) {
                item {
                    Text(
                        "${trip.destination} 여행(${trip.startDate} ~ ${trip.endDate}) 일정을 AI와 함께 짜 보세요.\n" +
                            "예: \"맛집 위주로 여유롭게 일정 짜 줘\", \"둘째 날은 쇼핑으로 바꿔 줘\"",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(8.dp),
                    )
                }
            }
            items(messages, key = { it.id }) { msg -> MessageBubble(msg) }
            if (sending) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(8.dp)) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text(status.ifEmpty { "AI가 생각하고 있어요…" }, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }

        error?.let {
            Row(
                Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.errorContainer).padding(8.dp),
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

        HorizontalDivider()
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                placeholder = { Text("AI에게 물어보기") },
                modifier = Modifier.weight(1f),
                maxLines = 4,
            )
            Spacer(Modifier.width(8.dp))
            Button(
                onClick = {
                    onSend(input)
                    input = ""
                },
                enabled = input.isNotBlank() && !sending,
            ) { Text("보내기") }
        }
    }
}

@Composable
private fun MessageBubble(msg: ChatMessage) {
    val mine = msg.role == "user"
    Box(Modifier.fillMaxWidth(), contentAlignment = if (mine) Alignment.CenterEnd else Alignment.CenterStart) {
        Text(
            msg.text,
            modifier = Modifier
                .widthIn(max = 300.dp)
                .background(
                    if (mine) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                    RoundedCornerShape(12.dp),
                )
                .padding(horizontal = 12.dp, vertical = 8.dp),
            color = if (mine) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ItineraryTab(trip: Trip) {
    val context = androidx.compose.ui.platform.LocalContext.current
    if (trip.itinerary.isEmpty()) {
        Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
            Text("아직 일정이 없어요.\n'AI 대화' 탭에서 일정을 만들어 달라고 해 보세요.")
        }
        return
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (trip.itinerarySummary.isNotBlank()) {
            item { Text(trip.itinerarySummary, style = MaterialTheme.typography.bodyMedium) }
        }
        items(trip.itinerary) { day ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("${day.date}  ${day.title}", style = MaterialTheme.typography.titleMedium)
                    day.items.forEachIndexed { index, item ->
                        // 같은 날 바로 앞 장소에서 출발하는 길찾기 (첫 장소는 현재 위치에서 출발)
                        val previous = day.items.getOrNull(index - 1)?.place
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { openDirections(context, item.place, previous, trip.destination) },
                            verticalAlignment = Alignment.Top,
                        ) {
                            Text(item.time, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.width(56.dp))
                            Column(Modifier.weight(1f)) {
                                Text("${item.place} · ${item.activity}", style = MaterialTheme.typography.bodyMedium)
                                if (item.note.isNotBlank()) {
                                    Text(item.note, style = MaterialTheme.typography.bodySmall)
                                }
                            }
                            Text(
                                "길찾기",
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
