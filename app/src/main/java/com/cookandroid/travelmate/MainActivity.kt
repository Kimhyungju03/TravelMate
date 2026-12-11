package com.cookandroid.travelmate

import android.content.pm.ApplicationInfo
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.google.firebase.Firebase
import com.google.firebase.appcheck.appCheck
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory
import com.cookandroid.travelmate.data.TransitApi
import com.cookandroid.travelmate.ui.auth.AuthViewModel
import com.cookandroid.travelmate.ui.booking.BookingsTab
import com.cookandroid.travelmate.ui.booking.PassengerFormScreen
import com.cookandroid.travelmate.ui.booking.TossPaymentScreen
import com.cookandroid.travelmate.ui.auth.LoginScreen
import com.cookandroid.travelmate.ui.auth.SessionState
import com.cookandroid.travelmate.ui.theme.TravelMateTheme
import com.cookandroid.travelmate.ui.tripdetail.TripDetailScreen
import com.cookandroid.travelmate.ui.tripdetail.TripDetailViewModel
import com.cookandroid.travelmate.ui.trips.TripListScreen
import com.cookandroid.travelmate.ui.trips.TripViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 개발(디버그) 빌드에서는 App Check 디버그 토큰을 쓴다. AI Logic 호출에 필요.
        // 처음 실행 시 Logcat에 찍히는 디버그 토큰을 Firebase 콘솔 App Check에 등록해야 한다.
        if (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) {
            Firebase.appCheck.installAppCheckProviderFactory(DebugAppCheckProviderFactory.getInstance())
        }
        enableEdgeToEdge()
        setContent {
            TravelMateTheme {
                TravelMateApp()
            }
        }
    }
}

/** 로그인 상태에 따라 로그인 화면 또는 여행 목록 화면을 보여준다. */
@Composable
fun TravelMateApp(
    authViewModel: AuthViewModel = viewModel(),
    tripViewModel: TripViewModel = viewModel(),
) {
    val session by authViewModel.session.collectAsStateWithLifecycle()

    // 로그인 사용자가 바뀌거나 로그아웃하면 여행 목록 구독도 바꾼다.
    val uid = (session as? SessionState.SignedIn)?.user?.uid
    LaunchedEffect(uid) { tripViewModel.setUser(uid) }

    when (val s = session) {
        SessionState.Checking -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }

        SessionState.SignedOut -> {
            val ui by authViewModel.ui.collectAsStateWithLifecycle()
            Scaffold(Modifier.fillMaxSize()) { padding ->
                LoginScreen(
                    ui = ui,
                    onSignIn = authViewModel::signIn,
                    onSignUp = authViewModel::signUp,
                    modifier = Modifier.padding(padding),
                )
            }
        }

        is SessionState.SignedIn -> {
            // 열어 둔 여행 (null이면 목록). 다른 계정으로 바뀌면 초기화.
            var openTripId by rememberSaveable(s.user.uid) { mutableStateOf<String?>(null) }
            val tripId = openTripId
            if (tripId != null) {
                val detail: TripDetailViewModel = viewModel(
                    key = "trip-$tripId",
                    factory = viewModelFactory {
                        initializer {
                            val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY]!!
                            TripDetailViewModel(s.user.uid, tripId, TransitApi(app))
                        }
                    },
                )
                val trip by detail.trip.collectAsStateWithLifecycle()
                val messages by detail.messages.collectAsStateWithLifecycle()
                val sending by detail.sending.collectAsStateWithLifecycle()
                val detailError by detail.error.collectAsStateWithLifecycle()
                val restoreInput by detail.restoreInput.collectAsStateWithLifecycle()
                val status by detail.status.collectAsStateWithLifecycle()
                val bookings by detail.bookings.collectAsStateWithLifecycle()
                val checkoutId by detail.checkoutBookingId.collectAsStateWithLifecycle()
                val payment by detail.payment.collectAsStateWithLifecycle()
                val processing by detail.processing.collectAsStateWithLifecycle()
                val bookingError by detail.bookingError.collectAsStateWithLifecycle()
                val checkoutBooking = bookings.firstOrNull { it.id == checkoutId }
                // 탭 위치는 결제 화면에 다녀와도 유지되게 여기서 기억한다.
                var tab by rememberSaveable(tripId) { mutableIntStateOf(0) }

                // 결제창 → 탑승객 입력 → 여행 상세 순서로, 열려 있는 화면 하나만 보여 준다.
                payment?.let { request ->
                    TossPaymentScreen(request = request, onResult = detail::onPaymentResult)
                    return
                }
                if (checkoutBooking != null) {
                    LaunchedEffect(checkoutBooking.id) { tab = 2 }
                    PassengerFormScreen(
                        booking = checkoutBooking,
                        draft = detail.draftFor(checkoutBooking),
                        processing = processing,
                        error = bookingError,
                        onSubmit = { passengers, contact -> detail.startPayment(checkoutBooking, passengers, contact) },
                        onClose = detail::closeCheckout,
                        onSimulate = { passengers -> detail.simulatePayment(checkoutBooking, passengers) },
                    )
                    return
                }
                TripDetailScreen(
                    trip = trip,
                    messages = messages,
                    sending = sending,
                    error = detailError,
                    onErrorShown = detail::clearError,
                    onSend = detail::send,
                    onClearChat = detail::clearChat,
                    onBack = { openTripId = null },
                    restoreInput = restoreInput,
                    onInputRestored = detail::inputRestored,
                    status = status,
                    bookingCount = bookings.size,
                    bookings = bookings,
                    tab = tab,
                    onTabChange = { tab = it },
                    bookingsContent = {
                        BookingsTab(
                            bookings = bookings,
                            error = bookingError,
                            onErrorShown = detail::clearBookingError,
                            onCheckout = detail::openCheckout,
                            onDelete = detail::deleteBooking,
                        )
                    },
                )
                return
            }
            val trips by tripViewModel.trips.collectAsStateWithLifecycle()
            val error by tripViewModel.error.collectAsStateWithLifecycle()
            TripListScreen(
                email = s.user.email.orEmpty(),
                trips = trips,
                error = error,
                onErrorShown = tripViewModel::clearError,
                onAddTrip = tripViewModel::addTrip,
                onDeleteTrip = tripViewModel::deleteTrip,
                onOpenTrip = { openTripId = it },
                onSignOut = authViewModel::signOut,
            )
        }
    }
}
