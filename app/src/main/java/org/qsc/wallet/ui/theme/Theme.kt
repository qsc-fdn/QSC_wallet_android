package org.qsc.wallet.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.Typography

val QscBackground = Color(0xFF0A0D12)
val QscSurface = Color(0xFF121722)
val QscSurfaceHigh = Color(0xFF1A2130)
val QscGold = Color(0xFFE6B450)
val QscTeal = Color(0xFF6FB7A8)
val QscText = Color(0xFFF2F4F8)
val QscMuted = Color(0xFF9AA4B5)
val QscOutline = Color(0xFF2A3345)
val QscError = Color(0xFFFF7B72)
val QscSuccess = Color(0xFF7BC69A)

private val Colors = darkColorScheme(
    primary = QscGold,
    onPrimary = Color(0xFF1B1400),
    primaryContainer = Color(0xFF3A2E12),
    onPrimaryContainer = QscGold,
    secondary = QscTeal,
    onSecondary = Color(0xFF062019),
    background = QscBackground,
    onBackground = QscText,
    surface = QscSurface,
    onSurface = QscText,
    surfaceVariant = QscSurfaceHigh,
    onSurfaceVariant = QscMuted,
    outline = QscOutline,
    error = QscError,
    onError = Color(0xFF2A0503),
)

private val QscTypography = Typography(
    displaySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 36.sp,
        letterSpacing = (-0.5).sp,
    ),
    headlineSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 24.sp,
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 16.sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = 16.sp,
        lineHeight = 24.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontSize = 11.sp,
        letterSpacing = 0.4.sp,
    ),
)

@Composable
fun QscTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = Colors,
        typography = QscTypography,
        shapes = Shapes(
            extraSmall = RoundedCornerShape(8.dp),
            small = RoundedCornerShape(10.dp),
            medium = RoundedCornerShape(14.dp),
            large = RoundedCornerShape(20.dp),
            extraLarge = RoundedCornerShape(28.dp),
        ),
        content = content,
    )
}
