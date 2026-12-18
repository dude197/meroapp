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
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.platform.LocalUriHandler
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
internal fun WelcomeScreen(onLogin: () -> Unit, onCreateAccount: () -> Unit, loginOpen: Boolean) {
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
            if (loginOpen) return@Column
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
        val map = painterResource(R.drawable.welcome_moscow)
        Image(map, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
        // Keep the streets crisp around the pins and soften only the lower edge.
        if (android.os.Build.VERSION.SDK_INT >= 31) {
            Image(map, null, Modifier.matchParentSize()
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                .drawWithCache {
                    val fade = Brush.verticalGradient(
                        0.49f to Color.Transparent, 0.65f to Color.Black.copy(alpha = 0.4f),
                        0.79f to Color.Black,
                    )
                    onDrawWithContent {
                        drawContent()
                        drawRect(fade, blendMode = BlendMode.DstIn)
                    }
                }
                .blur(13.dp).graphicsLayer { scaleX = 1.06f; scaleY = 1.06f },
                contentScale = ContentScale.Crop)
        }
        val dark = MeroColors.Background
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(
            0f to dark.copy(alpha = 0.84f),
            0.34f to dark.copy(alpha = 0.06f),
            0.56f to dark.copy(alpha = 0.1f),
            0.72f to dark.copy(alpha = 0.38f),
            0.88f to dark.copy(alpha = 0.86f),
            1f to dark,
        )))
        Canvas(Modifier.matchParentSize()) {
            val w = size.width
            val h = size.height
            val glass = Path().apply {
                moveTo(0f, h * 0.71f)
                cubicTo(w * 0.32f, h * 0.86f, w * 0.59f, h * 0.59f, w, h * 0.7f)
            }
            drawPath(glass, Brush.horizontalGradient(
                0f to Color.Transparent, 0.18f to Color.White.copy(alpha = 0.13f),
                0.46f to Color.Transparent, 0.82f to Color.White.copy(alpha = 0.17f), 1f to Color.Transparent,
            ), style = Stroke(0.8.dp.toPx()))
            glass.lineTo(w, h)
            glass.lineTo(0f, h)
            glass.close()
            drawPath(glass, Brush.verticalGradient(
                0.65f to Color(0x169DB7D8), 0.85f to Color(0x069DB7D8), 1f to Color.Transparent,
            ))
        }
        if (!compact) {
            EventPin(R.drawable.ic_art, 40.dp, Modifier.align(Alignment.CenterStart)
                .fillMaxWidth(0.38f).offset(y = height * 0.08f))
            EventPin(R.drawable.ic_cinema, 36.dp, Modifier.align(Alignment.CenterEnd)
                .fillMaxWidth(0.38f).offset(y = height * 0.02f))
        }
        EventPin(R.drawable.ic_concert, if (compact) 40.dp else 54.dp,
            Modifier.align(Alignment.Center).offset(y = if (compact) 8.dp else height * -0.12f), featured = true)
        MapCredits(Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(end = 4.dp))
    }
}

@Composable
private fun MapCredits(modifier: Modifier) {
    var expanded by remember { mutableStateOf(false) }
    val links = remember {
        listOf(
            "OpenFreeMap" to "https://openfreemap.org/",
            "© OpenMapTiles" to "https://openmaptiles.org/",
            "© OpenStreetMap" to "https://www.openstreetmap.org/copyright",
        )
    }
    val browser = LocalUriHandler.current
    Box(modifier) {
        IconButton(onClick = { expanded = true }) {
            Icon(painterResource(R.drawable.ic_map_info), "Источники карты", Modifier.size(18.dp),
                tint = MeroColors.Text.copy(alpha = 0.65f))
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false },
            containerColor = MeroColors.Surface) {
            links.forEach { (label, url) ->
                DropdownMenuItem(text = { Text(label, style = MeroType.ListTitle, color = MeroColors.Text) },
                    onClick = {
                        expanded = false
                        browser.openUri(url)
                    })
            }
        }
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
