package app.mero.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.mero.R

object MeroColors {
    val Background = Color(0xFF101010)
    val Surface = Color(0xFF211D22)
    val Text = Color(0xFFF1F2F2)
    val SecondaryText = Color(0xFFA9A5AD)
    val Event = Color(0xFFF2B84B)
    val Navigation = Color(0xFF8FB6E8)
    val Divider = Color(0xFF333036)
    val ControlOutline = Color(0xFF716B76)
    val OnEvent = Color(0xFF241A08)
    val Danger = Color(0xFFD98F7A)
    val Success = Color(0xFF9DBA8F)
    val Concert = Color(0xFFF2B84B)
    val Exhibition = Color(0xFF8FB6E8)
    val Walk = Color(0xFF9DBA8F)
    val Lecture = Color(0xFFC99BC0)
}

private val Onest = FontFamily(Font(R.font.onest))

object MeroType {
    val EventTitle = TextStyle(fontFamily = Onest, fontWeight = FontWeight.Bold, fontSize = 28.sp, lineHeight = 34.sp)
    val ScreenTitle = TextStyle(fontFamily = Onest, fontWeight = FontWeight.Bold, fontSize = 20.sp, lineHeight = 26.sp)
    val PanelTitle = TextStyle(fontFamily = Onest, fontWeight = FontWeight.Bold, fontSize = 17.sp, lineHeight = 24.sp)
    val Body = TextStyle(fontFamily = Onest, fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 24.sp)
    val ListTitle = TextStyle(fontFamily = Onest, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 19.sp)
    val Button = TextStyle(fontFamily = Onest, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 20.sp)
    val Time = TextStyle(fontFamily = Onest, fontWeight = FontWeight.Bold, fontSize = 15.sp, lineHeight = 20.sp, fontFeatureSettings = "tnum")
    val Meta = TextStyle(fontFamily = Onest, fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = 17.sp, fontFeatureSettings = "tnum")
    val Caption = TextStyle(fontFamily = Onest, fontWeight = FontWeight.Medium, fontSize = 11.sp, lineHeight = 15.sp)
}

private val colors = darkColorScheme(
    primary = MeroColors.Event,
    onPrimary = MeroColors.OnEvent,
    secondary = MeroColors.Navigation,
    onSecondary = MeroColors.Background,
    background = MeroColors.Background,
    surface = MeroColors.Surface,
    surfaceVariant = Color(0xFF26232A),
    onBackground = MeroColors.Text,
    onSurface = MeroColors.Text,
    onSurfaceVariant = MeroColors.SecondaryText,
    outline = MeroColors.ControlOutline,
    error = MeroColors.Danger,
)

private val typography = Typography(
    headlineLarge = MeroType.EventTitle,
    titleLarge = MeroType.ScreenTitle,
    titleMedium = MeroType.PanelTitle,
    bodyLarge = MeroType.Body,
    bodyMedium = MeroType.ListTitle,
    bodySmall = MeroType.Meta,
    labelLarge = MeroType.Button,
)

private val shapes = Shapes(
    extraSmall = RoundedCornerShape(3.dp),
    small = RoundedCornerShape(4.dp),
    medium = RoundedCornerShape(8.dp),
)

@Composable
fun MeroTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = colors, typography = typography, shapes = shapes, content = content)
}
