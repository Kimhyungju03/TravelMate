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
import androidx.compose.material3.FloatingActionButton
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
        topBar = {
            TopAppBar(
                title = { Text("내 여행") },
                actions = { TextButton(onClick = onSignOut) { Text("로그아웃") } },
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { showAdd = true }) {
                Text("+", style = MaterialTheme.typography.headlineMedium)
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        if (trips.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                Text("$email 님, 아직 여행이 없어요.\n+ 버튼으로 첫 여행을 추가하세요.")
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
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
private fun TripCard(trip: Trip, onOpen: () -> Unit, onDelete: () -> Unit) {
    Card(onClick = onOpen, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(trip.title, style = MaterialTheme.typography.titleMedium)
                Text(trip.destination, style = MaterialTheme.typography.bodyMedium)
                Text("${trip.startDate} ~ ${trip.endDate}", style = MaterialTheme.typography.bodySmall)
                if (trip.memo.isNotBlank()) {
                    Text(trip.memo, style = MaterialTheme.typography.bodySmall)
                }
                Text(
                    if (trip.itinerary.isEmpty()) "눌러서 AI와 일정 짜기 →" else "일정 ${trip.itinerary.size}일 저장됨 →",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            TextButton(onClick = onDelete) { Text("삭제") }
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
