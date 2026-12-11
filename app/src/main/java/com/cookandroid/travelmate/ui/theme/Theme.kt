package com.cookandroid.travelmate.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val LightColors = lightColorScheme(
    primary = SkyBlue,
    onPrimary = Color.White,
    primaryContainer = SkyBlueSoft,
    onPrimaryContainer = SkyBlueDeep,
    secondary = Mint,
    onSecondary = Color.White,
    secondaryContainer = MintSoft,
    onSecondaryContainer = Color(0xFF0B6B5A),
    tertiary = Sunny,
    background = Canvas,
    onBackground = Ink,
    surface = Color.White,
    onSurface = Ink,
    surfaceVariant = Color(0xFFF2F4F6),
    onSurfaceVariant = InkSub,
    surfaceContainer = Color.White,
    surfaceContainerHigh = Color.White,
    surfaceContainerHighest = Color(0xFFF2F4F6),
    outline = Line,
    outlineVariant = Line,
)

private val DarkColors = darkColorScheme(
    primary = NightBlue,
    onPrimary = Color.White,
    primaryContainer = Color(0xFF1E2B4A),
    onPrimaryContainer = Color(0xFFCFDDFF),
    secondary = Mint,
    onSecondary = Color(0xFF00382D),
    secondaryContainer = Color(0xFF103A33),
    onSecondaryContainer = MintSoft,
    tertiary = Sunny,
    background = NightBg,
    onBackground = Color(0xFFF2F4F6),
    surface = NightCard,
    onSurface = Color(0xFFF2F4F6),
    surfaceVariant = Color(0xFF242A34),
    onSurfaceVariant = Color(0xFFA5AEBB),
    surfaceContainer = NightCard,
    surfaceContainerHigh = NightCard,
    surfaceContainerHighest = Color(0xFF242A34),
    outline = NightLine,
    outlineVariant = NightLine,
)

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

/**
 * 앱 테마. 안드로이드 12+의 '배경화면 색 자동 적용(dynamic color)'은 끄고
 * 항상 TravelMate 브랜드 색(블루 + 민트)을 쓴다.
 */
@Composable
fun TravelMateTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = Typography,
        shapes = AppShapes,
        content = content,
    )
}
