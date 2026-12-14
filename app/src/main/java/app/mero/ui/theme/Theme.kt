package app.mero.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object MeroColors {
    val Background = Color(0xFF111111)
    val Surface = Color(0xFF1F1B1F)
    val Text = Color(0xFFF1F2F2)
    val SecondaryText = Color(0xFF95979A)
    val Event = Color(0xFFE9B457)
    val Navigation = Color(0xFF8FB6E8)
    val Divider = Color(0xFF333036)
    val OnEvent = Color(0xFF241A08)
    val Danger = Color(0xFFD98F7A)
}

private val colors = darkColorScheme(
    primary = MeroColors.Event,
    onPrimary = MeroColors.OnEvent,
    secondary = MeroColors.Navigation,
    background = MeroColors.Background,
    surface = MeroColors.Surface,
    onBackground = MeroColors.Text,
    onSurface = MeroColors.Text,
    onSurfaceVariant = MeroColors.SecondaryText,
    outline = MeroColors.Divider,
    error = MeroColors.Danger,
)

private val typography = Typography(
    headlineLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = 28.sp,
        lineHeight = 34.sp,
        fontWeight = FontWeight.Bold,
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = 20.sp,
        lineHeight = 26.sp,
        fontWeight = FontWeight.Bold,
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = 16.sp,
        lineHeight = 24.sp,
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = 14.sp,
        fontWeight = FontWeight.SemiBold,
    ),
)

@Composable
fun MeroTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = colors, typography = typography, content = content)
}
