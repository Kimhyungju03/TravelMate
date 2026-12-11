package com.cookandroid.travelmate.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.time.format.DateTimeParseException
import java.time.temporal.ChronoUnit

/** 출발일·도착일로 D-day 문구를 만든다. 예: "D-35", "D-DAY", "여행 중", "다녀옴". */
fun dday(start: String, end: String, today: LocalDate = LocalDate.now()): String {
    val s = parse(start) ?: return ""
    val e = parse(end) ?: s
    return when {
        today.isBefore(s) -> "D-" + ChronoUnit.DAYS.between(today, s)
        today == s -> "D-DAY"
        !today.isAfter(e) -> "여행 중"
        else -> "다녀옴"
    }
}

/** "2027-01-15" ~ "2027-01-18" → "1.15 – 1.18 · 3박 4일" */
fun tripPeriod(start: String, end: String): String {
    val s = parse(start) ?: return "$start ~ $end"
    val e = parse(end) ?: return "$start ~ $end"
    val nights = ChronoUnit.DAYS.between(s, e)
    val range = "${s.monthValue}.${s.dayOfMonth} – ${e.monthValue}.${e.dayOfMonth}"
    return if (nights >= 1) "$range · ${nights}박 ${nights + 1}일" else range
}

private fun parse(t: String): LocalDate? = try {
    LocalDate.parse(t.trim())
} catch (_: DateTimeParseException) {
    null
}

/** 흰 바탕 알약 모양 배지 (그라데이션 위에서 쓰는 D-day 표시). */
@Composable
fun Badge(text: String, modifier: Modifier = Modifier, bg: Color = Color.White, fg: Color = MaterialTheme.colorScheme.primary) {
    Text(
        text,
        modifier = modifier
            .background(bg, RoundedCornerShape(50))
            .padding(horizontal = 10.dp, vertical = 4.dp),
        color = fg,
        fontSize = 13.sp,
        fontWeight = FontWeight.ExtraBold,
    )
}
