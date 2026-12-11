package com.cookandroid.travelmate.ui.theme

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

// 상큼한 블루: 하늘·바다 느낌의 파랑을 메인으로, 민트를 포인트로 쓴다.
val SkyBlue = Color(0xFF2F6BFF)
val SkyBlueDeep = Color(0xFF1E4FD9)
val SkyBlueSoft = Color(0xFFE8F0FF)
val Mint = Color(0xFF14C8A8)
val MintSoft = Color(0xFFDDF8F2)
val Sunny = Color(0xFFFFB627)

val Ink = Color(0xFF191F28)
val InkSub = Color(0xFF6B7684)
val Line = Color(0xFFE5E8EB)
val Canvas = Color(0xFFF4F6FA)

val NightBg = Color(0xFF101318)
val NightCard = Color(0xFF1B1F27)
val NightLine = Color(0xFF2A303A)
val NightBlue = Color(0xFF6E9BFF)

/** 여행 카드 머리, 내 말풍선 등에 쓰는 파랑 → 민트 그라데이션. */
val TripGradient = Brush.linearGradient(listOf(SkyBlue, Color(0xFF3D8BFF), Mint))
val BubbleGradient = Brush.linearGradient(listOf(SkyBlue, Color(0xFF4C7DFF)))
