package app.mero.ui

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.mero.R
import app.mero.ui.theme.MeroColors
import app.mero.ui.theme.MeroType

@Composable
internal fun WelcomeScreen(onLogin: () -> Unit, onCreateAccount: () -> Unit) {
    val intro = remember { Animatable(0f) }
    LaunchedEffect(Unit) { intro.animateTo(1f, tween(400)) }
    BoxWithConstraints(Modifier.fillMaxSize().background(MeroColors.Background)) {
        val compact = maxHeight < 600.dp
        val artHeight = (maxHeight * 0.46f).coerceIn(130.dp, 460.dp)
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = maxHeight)
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            CityHeader(artHeight, compact)
            Image(
                painterResource(R.drawable.ic_mero_wordmark), "Mero",
                Modifier.widthIn(max = if (compact) 230.dp else 320.dp).fillMaxWidth().height(if (compact) 54.dp else 78.dp)
                    .clipToBounds().graphicsLayer {
                        alpha = intro.value
                        translationY = (1f - intro.value) * 10.dp.toPx()
                    },
                contentScale = ContentScale.Crop,
            )
            Spacer(Modifier.height(if (compact) 12.dp else 24.dp))
            Text("Открой свой город", Modifier.padding(horizontal = 16.dp), style = MeroType.EventTitle,
                color = MeroColors.Text, textAlign = TextAlign.Center)
            Spacer(Modifier.height(10.dp))
            Text(
                "Находи интересные события и людей, с которыми хочется туда пойти.",
                Modifier.widthIn(max = 374.dp).padding(horizontal = 24.dp),
                style = MeroType.Body, color = MeroColors.SecondaryText, textAlign = TextAlign.Center,
            )
            Spacer(Modifier.weight(1f))
            Column(Modifier.widthIn(max = 480.dp).fillMaxWidth().padding(horizontal = 24.dp)
                .padding(top = 28.dp, bottom = if (compact) 16.dp else 32.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)) {
                MeroPrimaryButton("Войти", onLogin, Modifier.fillMaxWidth().heightIn(min = 54.dp))
                MeroSecondaryButton("Создать аккаунт", onCreateAccount, Modifier.fillMaxWidth().heightIn(min = 54.dp))
            }
        }
    }
}

@Composable
private fun CityHeader(height: Dp, compact: Boolean) {
    Box(Modifier.fillMaxWidth().height(height)) {
        Image(painterResource(R.drawable.map_dark), null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
        val dark = MeroColors.Background
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(
            0f to dark.copy(alpha = 0.85f),
            0.36f to dark.copy(alpha = 0.22f),
            0.62f to dark.copy(alpha = 0.38f),
            1f to dark,
        )))
        if (!compact) {
            EventPin(R.drawable.ic_art, 40.dp, Modifier.align(Alignment.CenterStart)
                .fillMaxWidth(0.38f).offset(y = height * 0.08f))
            EventPin(R.drawable.ic_cinema, 36.dp, Modifier.align(Alignment.CenterEnd)
                .fillMaxWidth(0.38f).offset(y = height * 0.02f))
        }
        EventPin(R.drawable.ic_concert, if (compact) 40.dp else 54.dp,
            Modifier.align(Alignment.Center).offset(y = if (compact) 8.dp else height * -0.12f), featured = true)
    }
}

@Composable
private fun EventPin(@DrawableRes icon: Int, diameter: Dp, modifier: Modifier, featured: Boolean = false) {
    val gold = MeroColors.Event
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(diameter * 2)) {
            val r = size.width / 4
            val tip = center.y + r + 7.dp.toPx()
            drawCircle(Brush.radialGradient(listOf(gold.copy(alpha = 0.28f), Color.Transparent)), r * 2)
            if (featured) drawCircle(gold.copy(alpha = 0.28f), r + 6.dp.toPx(), style = Stroke(1.dp.toPx()))
            drawCircle(Color.Black.copy(alpha = 0.5f), r + 2.dp.toPx(), center + Offset(0f, 3.dp.toPx()))
            drawPath(Path().apply {
                moveTo(center.x - 8.dp.toPx(), center.y + r - 2.dp.toPx())
                lineTo(center.x, tip)
                lineTo(center.x + 8.dp.toPx(), center.y + r - 2.dp.toPx())
                close()
            }, gold)
            drawCircle(if (featured) gold else Color(0xFF271F18), r)
            drawCircle(if (featured) Color(0xFFFFD888) else gold, r, style = Stroke(1.5.dp.toPx()))
        }
        Icon(painterResource(icon), null, Modifier.size(diameter * 0.52f),
            tint = if (featured) MeroColors.OnEvent else gold)
    }
}
