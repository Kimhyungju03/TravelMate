package com.cookandroid.travelmate.ui.trips

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.cookandroid.travelmate.ui.common.Badge
import com.cookandroid.travelmate.ui.common.dday
import com.cookandroid.travelmate.ui.common.tripPeriod
import com.cookandroid.travelmate.ui.theme.TripGradient
import com.cookandroid.travelmate.data.Trip

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TripListScreen(
    email: String,
    trips: List<Trip>,
    error: String?,
    onErrorShown: () -> Unit,
    onAddTrip: (title: String, destination: String, start: String, end: String, memo: String) -> String?,
    onDeleteTrip: (String) -> Unit,
    onOpenTrip: (String) -> Unit,
    onSignOut: () -> Unit,
) {
    var showAdd by rememberSaveable { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<Trip?>(null) }
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(error) {
        if (error != null) {
            snackbar.showSnackbar(error)
            onErrorShown()
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {},
                actions = { TextButton(onClick = onSignOut) { Text("로그아웃") } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { showAdd = true },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                text = { Text("새 여행", fontWeight = FontWeight.Bold) },
                icon = { Text("+", style = MaterialTheme.typography.titleLarge) },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item {
                Column(Modifier.padding(bottom = 4.dp)) {
                    Text("안녕하세요 👋", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        if (trips.isEmpty()) "어디로 떠나볼까요?" else "다가오는 여행 ${trips.size}개",
                        style = MaterialTheme.typography.headlineLarge,
                    )
                }
            }
            if (trips.isEmpty()) {
                item { EmptyTrips(onAdd = { showAdd = true }) }
            } else {
                items(trips, key = { it.id }) { trip ->
                    TripCard(trip, onOpen = { onOpenTrip(trip.id) }, onDelete = { pendingDelete = trip })
                }
            }
        }
    }

    if (showAdd) {
        AddTripDialog(
            onDismiss = { showAdd = false },
            onSave = { t, d, s, e, m ->
                val problem = onAddTrip(t, d, s, e, m)
                if (problem == null) showAdd = false
                problem
            },
        )
    }

    pendingDelete?.let { trip ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("여행 삭제") },
            text = { Text("'${trip.title}'을(를) 삭제할까요? 되돌릴 수 없어요.") },
            confirmButton = {
                TextButton(onClick = {
                    onDeleteTrip(trip.id)
                    pendingDelete = null
                }) { Text("삭제") }
            },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("취소") } },
        )
    }
}

@Composable
private fun EmptyTrips(onAdd: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(Modifier.padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("✈️", fontSize = 48.sp)
            Spacer(Modifier.height(8.dp))
            Text("아직 계획한 여행이 없어요", style = MaterialTheme.typography.titleMedium)
            Text(
                "여행을 만들면 AI가 일정·항공권·숙소까지 챙겨 줘요",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(16.dp))
            Button(onClick = onAdd, shape = RoundedCornerShape(50)) { Text("첫 여행 만들기") }
        }
    }
}

@Composable
private fun TripCard(trip: Trip, onOpen: () -> Unit, onDelete: () -> Unit) {
    val badge = dday(trip.startDate, trip.endDate)
    Card(
        onClick = onOpen,
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
    ) {
        // 그라데이션 머리: 목적지를 크게, 오른쪽 위에 D-day
        Box(
            Modifier
                .fillMaxWidth()
                .height(120.dp)
                .background(TripGradient)
                .padding(18.dp),
        ) {
            if (badge.isNotEmpty()) Badge(badge, Modifier.align(Alignment.TopEnd))
            Column(Modifier.align(Alignment.BottomStart)) {
                Text(trip.destination, color = Color.White, style = MaterialTheme.typography.headlineMedium)
                Text(tripPeriod(trip.startDate, trip.endDate), color = Color.White.copy(alpha = 0.9f), style = MaterialTheme.typography.bodyMedium)
            }
        }
        Row(Modifier.padding(start = 18.dp, end = 6.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(trip.title, style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(6.dp))
                Text(
                    if (trip.itinerary.isEmpty()) "🗓 AI와 일정 짜기" else "🗓 일정 ${trip.itinerary.size}일 완성",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(50))
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                )
            }
            TextButton(onClick = onDelete) { Text("삭제", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

@Composable
private fun AddTripDialog(
    onDismiss: () -> Unit,
    onSave: (String, String, String, String, String) -> String?,
) {
    var title by rememberSaveable { mutableStateOf("") }
    var destination by rememberSaveable { mutableStateOf("") }
    var start by rememberSaveable { mutableStateOf("") }
    var end by rememberSaveable { mutableStateOf("") }
    var memo by rememberSaveable { mutableStateOf("") }
    var problem by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("새 여행") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(title, { title = it }, label = { Text("여행 이름") }, singleLine = true)
                OutlinedTextField(destination, { destination = it }, label = { Text("목적지 (예: 도쿄)") }, singleLine = true)
                OutlinedTextField(start, { start = it }, label = { Text("출발일 (2026-12-20)") }, singleLine = true)
                OutlinedTextField(end, { end = it }, label = { Text("도착일 (2026-12-25)") }, singleLine = true)
                OutlinedTextField(memo, { memo = it }, label = { Text("메모 (선택)") })
                problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(onClick = { problem = onSave(title, destination, start, end, memo) }) { Text("저장") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("취소") } },
    )
}
