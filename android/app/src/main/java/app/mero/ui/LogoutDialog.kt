package app.mero.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.mero.R
import app.mero.ui.theme.MeroColors
import app.mero.ui.theme.MeroType

@Composable
internal fun LogoutDialog(onStay: () -> Unit, onLogout: () -> Unit) {
    Dialog(onDismissRequest = onStay, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val enter = remember { Animatable(0f) }
        LaunchedEffect(Unit) { enter.animateTo(1f, tween(180)) }
        val shape = RoundedCornerShape(26.dp)
        Column(
            modifier = Modifier.widthIn(max = 410.dp).fillMaxWidth(0.9f)
                .graphicsLayer {
                    alpha = enter.value
                    scaleX = 0.96f + 0.04f * enter.value
                    scaleY = scaleX
                }
                .clip(shape).background(MeroColors.Surface)
                .border(1.dp, MeroColors.Text.copy(alpha = 0.09f), shape)
                .verticalScroll(rememberScrollState()).padding(22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                Modifier.size(58.dp).background(MeroColors.Event.copy(alpha = 0.12f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(painterResource(R.drawable.ic_logout), null, Modifier.size(28.dp), tint = MeroColors.Event)
            }
            Spacer(Modifier.height(16.dp))
            Text("Выйти из аккаунта?", Modifier.semantics { heading() }, style = MeroType.ScreenTitle,
                color = MeroColors.Text, textAlign = TextAlign.Center)
            Spacer(Modifier.height(8.dp))
            Text("Ваши чаты и избранное сохранятся.", style = MeroType.Body.copy(fontSize = 14.sp, lineHeight = 20.sp),
                color = MeroColors.SecondaryText, textAlign = TextAlign.Center)
            Spacer(Modifier.height(24.dp))
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                if (maxWidth < 260.dp || LocalDensity.current.fontScale > 1.2f) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        MeroPrimaryButton("Остаться", onStay, Modifier.fillMaxWidth())
                        MeroSecondaryButton("Выйти", onLogout, Modifier.fillMaxWidth(), MeroColors.Danger)
                    }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        MeroPrimaryButton("Остаться", onStay, Modifier.weight(1f))
                        MeroSecondaryButton("Выйти", onLogout, Modifier.weight(1f), MeroColors.Danger)
                    }
                }
            }
        }
    }
}
