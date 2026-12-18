package app.mero.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.mero.R
import app.mero.model.Event
import app.mero.ui.theme.MeroColors
import app.mero.ui.theme.MeroType
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

fun eventTime(event: Event): String = runCatching {
    Instant.parse(event.startAt).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("dd.MM HH:mm"))
}.getOrElse { "—" }

fun eventDateTime(event: Event): String = runCatching {
    Instant.parse(event.startAt).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("d MMMM, HH:mm", Locale.forLanguageTag("ru")))
}.getOrElse { event.startAt }

fun distanceText(event: Event, location: UserLocation?): String {
    if (location == null) return "—"
    val lat1 = Math.toRadians(location.lat)
    val lat2 = Math.toRadians(event.lat)
    val dLat = lat2 - lat1
    val dLng = Math.toRadians(event.lng - location.lng)
    val a = sin(dLat / 2) * sin(dLat / 2) + cos(lat1) * cos(lat2) * sin(dLng / 2) * sin(dLng / 2)
    val meters = 6_371_000 * 2 * atan2(sqrt(a), sqrt(1 - a))
    return if (meters < 1000) "${meters.toInt()} м" else String.format(Locale.forLanguageTag("ru"), "%.1f км", meters / 1000)
}

fun eventCategoryColor(event: Event): Color = when {
    event.tag.contains("концерт", true) || event.tag.contains("музык", true) -> MeroColors.Concert
    event.tag.contains("выстав", true) || event.tag.contains("искус", true) -> MeroColors.Exhibition
    event.tag.contains("экскурс", true) || event.tag.contains("прогул", true) -> MeroColors.Walk
    event.tag.contains("лекц", true) || event.tag.contains("образ", true) -> MeroColors.Lecture
    else -> MeroColors.Event
}

@Composable
fun MeroPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    Button(
        onClick = onClick,
        modifier = modifier.heightIn(min = 48.dp),
        enabled = enabled,
        shape = RoundedCornerShape(16.dp),
        colors = ButtonDefaults.buttonColors(containerColor = MeroColors.Event, contentColor = MeroColors.OnEvent),
    ) {
        Text(text, style = MeroType.Button)
    }
}

@Composable
fun MeroSecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    color: Color = MeroColors.Text,
) {
    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .border(1.dp, color.copy(alpha = 0.5f), RoundedCornerShape(16.dp))
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = MeroType.Button, color = color)
    }
}

@Composable
fun MeroTextButton(text: String, onClick: () -> Unit, color: Color = MeroColors.Navigation) {
    TextButton(onClick = onClick) { Text(text, style = MeroType.Button, color = color) }
}

@Composable
fun MeroChip(
    text: String,
    selected: Boolean,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    selectedColor: Color = MeroColors.Event,
) {
    Box(
        modifier = modifier
            .heightIn(min = 32.dp)
            .minimumInteractiveComponentSize()
            .clip(CircleShape)
            .background(if (selected) selectedColor else Color.Transparent)
            .border(1.dp, if (selected) selectedColor else MeroColors.ControlOutline, CircleShape)
            .then(if (onClick == null) Modifier else Modifier.clickable(onClick = onClick))
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = MeroType.Caption, color = if (selected) MeroColors.OnEvent else MeroColors.SecondaryText)
    }
}

@Composable
fun MeroTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    @DrawableRes leadingIcon: Int? = null,
    keyboardType: KeyboardType = KeyboardType.Text,
    password: Boolean = false,
    maxLines: Int = 1,
    enabled: Boolean = true,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        enabled = enabled,
        modifier = modifier.heightIn(min = 56.dp).semantics { contentDescription = placeholder },
        placeholder = { Text(placeholder, style = MeroType.Body, color = MeroColors.SecondaryText) },
        textStyle = MeroType.Body.copy(color = MeroColors.Text),
        shape = RoundedCornerShape(16.dp),
        singleLine = maxLines == 1,
        maxLines = maxLines,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
        leadingIcon = leadingIcon?.let { icon ->
            {
                Icon(
                    painterResource(icon),
                    contentDescription = null,
                    tint = MeroColors.SecondaryText,
                    modifier = Modifier.size(20.dp),
                )
            }
        },
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = MeroColors.Surface,
            unfocusedContainerColor = MeroColors.Surface,
            focusedBorderColor = MeroColors.Navigation,
            unfocusedBorderColor = MeroColors.ControlOutline,
            cursorColor = MeroColors.Event,
        ),
    )
}

@Composable
fun EventRow(
    event: Event,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    location: UserLocation? = null,
) {
    val ended = event.status != "active"
    val fontScale = LocalDensity.current.fontScale
    BoxWithConstraints(modifier.fillMaxWidth().clickable(onClick = onClick).padding(16.dp)) {
        if (fontScale > 1.3f || maxWidth < 340.dp) {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        eventTime(event),
                        style = MeroType.Time,
                        color = if (ended) MeroColors.SecondaryText else MeroColors.Event,
                        maxLines = 1,
                    )
                    Spacer(Modifier.width(8.dp))
                    CategoryLabel(event, Modifier.weight(1f))
                    Spacer(Modifier.width(8.dp))
                    PriceText(event)
                }
                Spacer(Modifier.height(4.dp))
                EventBody(event, location)
            }
        } else {
            Row(verticalAlignment = Alignment.Top) {
                Text(
                    eventTime(event),
                    style = MeroType.Time,
                    color = if (ended) MeroColors.SecondaryText else MeroColors.Event,
                    modifier = Modifier.width(72.dp),
                    maxLines = 1,
                )
                Column(Modifier.weight(1f)) {
                    CategoryLabel(event)
                    EventBody(event, location)
                }
                Spacer(Modifier.width(8.dp))
                PriceText(event)
            }
        }
    }
}

@Composable
private fun CategoryLabel(event: Event, modifier: Modifier = Modifier) {
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(6.dp).background(eventCategoryColor(event)))
        Spacer(Modifier.width(6.dp))
        Text(
            event.tag,
            style = MeroType.Meta,
            color = MeroColors.SecondaryText,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun EventBody(event: Event, location: UserLocation?) {
    val ended = event.status != "active"
    Spacer(Modifier.height(2.dp))
    Text(
        event.title,
        style = MeroType.ListTitle,
        color = if (ended) MeroColors.SecondaryText else MeroColors.Text,
        maxLines = 3,
        overflow = TextOverflow.Ellipsis,
    )
    Spacer(Modifier.height(2.dp))
    Text(
        "${event.address ?: event.city} · ${distanceText(event, location)}",
        style = MeroType.Meta,
        color = MeroColors.SecondaryText,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
    eventStatusText(event)?.let {
        Text(it, style = MeroType.Caption, color = MeroColors.SecondaryText)
    }
}

internal fun eventStatusText(event: Event): String? = when (event.status) {
    "finished" -> "Завершено"
    "cancelled" -> "Отменено"
    else -> null
}

@Composable
fun PriceText(event: Event) {
    val (text, color) = when {
        event.status != "active" && event.isFree -> "0 ₽" to MeroColors.SecondaryText
        event.status != "active" && event.price != null -> "${event.price.toInt()} ₽" to MeroColors.SecondaryText
        event.status != "active" -> "" to MeroColors.SecondaryText
        event.isFree -> "0 ₽" to MeroColors.Navigation
        event.price == null -> "цена не указана" to MeroColors.SecondaryText
        else -> "${event.price.toInt()} ₽" to MeroColors.Text
    }
    Text(
        text,
        style = MeroType.Meta,
        color = color,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.widthIn(max = 104.dp),
    )
}

@Composable
fun MeroDividerLine() {
    HorizontalDivider(thickness = 1.dp, color = MeroColors.Divider)
}

@Composable
fun LetterAvatar(name: String, color: Color, modifier: Modifier = Modifier, size: Dp = 40.dp) {
    Box(
        modifier = modifier.size(size).clip(CircleShape).background(color),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            name.firstOrNull()?.uppercase() ?: "?",
            style = if (size >= 56.dp) MeroType.EventTitle else MeroType.PanelTitle,
            color = MeroColors.OnEvent,
        )
    }
}

@Composable
fun SettingSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MeroType.ListTitle, color = if (enabled) MeroColors.Text else MeroColors.SecondaryText)
            Text(subtitle, style = MeroType.Meta, color = MeroColors.SecondaryText)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
            colors = SwitchDefaults.colors(
                checkedTrackColor = MeroColors.Event,
                checkedThumbColor = MeroColors.OnEvent,
                uncheckedTrackColor = MeroColors.Surface,
                uncheckedThumbColor = MeroColors.SecondaryText,
                uncheckedBorderColor = MeroColors.Divider,
            ),
        )
    }
}

@Composable
fun EmptyState(title: String, subtitle: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(title, style = MeroType.PanelTitle, color = MeroColors.Text, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(subtitle, style = MeroType.Body, color = MeroColors.SecondaryText, textAlign = TextAlign.Center)
    }
}

@Composable
fun MeroWordmark(modifier: Modifier = Modifier, maxSize: androidx.compose.ui.unit.TextUnit = 72.sp) {
    BoxWithConstraints(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center,
    ) {
        val density = LocalDensity.current
        val widthLimitedFontSize = with(density) { maxWidth.toSp() / 2.7f }
        val fontSize = if (widthLimitedFontSize < maxSize) widthLimitedFontSize else maxSize
        Text(
            text = "Mero",
            style = MeroType.EventTitle.copy(
                fontSize = fontSize,
                lineHeight = fontSize * 1.0625f,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = fontSize * -0.015625f,
            ),
            color = MeroColors.Text,
            maxLines = 1,
            softWrap = false,
        )
    }
}

enum class MeroTab(val title: String, @DrawableRes val icon: Int) {
    MAP("Карта", R.drawable.ic_map),
    FAVORITES("Избранное", R.drawable.ic_favorite),
    CHATS("Чаты", R.drawable.ic_chat),
    PROFILE("Профиль", R.drawable.ic_person),
}

@Composable
fun MeroBottomBar(current: MeroTab, onSelect: (MeroTab) -> Unit) {
    val largeFont = LocalDensity.current.fontScale > 1.3f
    Column(Modifier.background(MeroColors.Background).navigationBarsPadding()) {
        MeroDividerLine()
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            MeroTab.entries.forEach { tab ->
                val active = tab == current
                val color = if (active) MeroColors.Event else MeroColors.SecondaryText
                Column(
                    modifier = Modifier.weight(1f).clip(RoundedCornerShape(8.dp)).clickable { onSelect(tab) }.padding(horizontal = 4.dp, vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(painterResource(tab.icon), tab.title, tint = color, modifier = Modifier.size(24.dp))
                    if (!largeFont) {
                        Text(
                            tab.title,
                            style = MeroType.Caption,
                            color = color,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun DarkSheetSystemBars() {
    val view = androidx.compose.ui.platform.LocalView.current
    androidx.compose.runtime.DisposableEffect(view) {
        val window = (view.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window
        val update = Runnable {
            if (window != null) {
                val bars = androidx.core.view.WindowCompat.getInsetsController(window, view)
                bars.isAppearanceLightStatusBars = false
                bars.isAppearanceLightNavigationBars = false
            }
        }
        view.post(update)
        onDispose { view.removeCallbacks(update) }
    }
}
