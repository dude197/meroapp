package app.mero.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.mero.BuildConfig
import app.mero.R
import app.mero.model.Event
import app.mero.model.Participant
import app.mero.ui.theme.MeroColors
import app.mero.ui.theme.MeroType
import coil.compose.AsyncImage
import java.net.URI

internal fun eventPriceDetails(event: Event): String = when {
    event.isFree -> "Бесплатно"
    event.price != null -> (if (event.id.startsWith("tp_")) "от " else "") +
        java.math.BigDecimal.valueOf(event.price).stripTrailingZeros().toPlainString() + " ₽"
    else -> "Цена не указана"
}

internal fun timepadLink(url: String?): String? = url?.takeIf {
    runCatching {
        val uri = URI(it)
        val host = uri.host?.lowercase() ?: return@runCatching false
        uri.scheme == "https" && (host == "timepad.ru" || host.endsWith(".timepad.ru"))
    }.getOrDefault(false)
}

@Composable
internal fun MemberAvatar(name: String, avatar: String?, size: Dp, color: androidx.compose.ui.graphics.Color = MeroColors.Event) {
    Box(Modifier.size(size).clip(CircleShape)) {
        LetterAvatar(name, color, size = size)
        if (avatar?.startsWith("/uploads/") == true) {
            AsyncImage(BuildConfig.API_BASE_URL.substringBefore("/api/") + avatar, null,
                modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
    }
}

private val timepadImageId = Regex("/[0-9a-fA-F-]{36}/?")

internal fun posterUrl(raw: String?, thumbnail: Boolean = false): String? {
    val value = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val url = if (value.startsWith("//")) "https:$value" else value
    val uri = runCatching { URI(url) }.getOrNull() ?: return null
    if (uri.host == null || uri.scheme !in setOf("https", "http")) return null
    if (uri.host != "ucare.timepad.ru") return url
    val secure = url.replaceFirst("http://", "https://")
    if (!timepadImageId.matches(uri.path) || uri.query != null || uri.fragment != null) return secure
    val size = if (thumbnail) "360x360" else "1200x900"
    return secure.trimEnd('/') + "/-/preview/$size/"
}

@Composable
internal fun EventArtwork(event: Event, modifier: Modifier, iconSize: Dp) {
    Box(modifier.background(MeroColors.Surface), contentAlignment = Alignment.Center) {
        Icon(painterResource(categoryIcons.getValue(categoryOf(event))), null, Modifier.size(iconSize), tint = eventCategoryColor(event))
        val poster = remember(event.photoUrl, iconSize) { posterUrl(event.photoUrl, thumbnail = iconSize < 48.dp) }
        if (poster != null) {
            AsyncImage(poster, null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
    }
}

@Composable
private fun InfoLine(@DrawableRes icon: Int, label: String) {
    Row(Modifier.padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(painterResource(icon), null, Modifier.size(18.dp), tint = MeroColors.Event)
        Spacer(Modifier.width(10.dp))
        Text(label, style = MeroType.ListTitle, color = MeroColors.Text)
    }
}

@Composable
internal fun Participants(event: Event, viewModel: MeroViewModel) {
    var people by remember(event.id) { mutableStateOf<List<Participant>?>(null) }
    var failed by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(event.id, attempt) {
        failed = false
        try {
            people = viewModel.participants(event.id)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            failed = true
        }
    }
    when {
        failed -> MeroTextButton("Повторить загрузку участников", { attempt++ })
        people == null -> CircularProgressIndicator(Modifier.size(24.dp))
        else -> {
            people.orEmpty().forEach { member ->
                Row(Modifier.padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                    MemberAvatar(member.name, member.avatar, 36.dp)
                    Spacer(Modifier.width(12.dp))
                    Text(member.name, style = MeroType.ListTitle)
                }
            }
            if (people.orEmpty().size < event.currentParticipants) {
                Text("Показаны только открытые профили", style = MeroType.Meta, color = MeroColors.SecondaryText)
            }
        }
    }
}

@Composable
fun EventDetails(event: Event, state: MeroUiState, viewModel: MeroViewModel, modifier: Modifier = Modifier) {
    val joined = event.id in state.joinedEventIds
    val favorite = event.id in state.favoriteEventIds
    val external = event.id.startsWith("tp_")
    val link = timepadLink(event.externalUrl)
    val now by eventClock(remember(event) { listOf(event) })
    val status = eventStatusText(event) ?: if (eventIsPast(event, now)) "Завершено" else null
    val address = event.address?.takeIf { it.isNotBlank() } ?: event.city
    val clipboard = LocalClipboardManager.current
    val uriHandler = LocalUriHandler.current
    var section by rememberSaveable { mutableIntStateOf(0) }
    var confirmLeave by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var feedback by remember { mutableStateOf<String?>(null) }
    val scroll = rememberScrollState()
    fun open(url: String) {
        runCatching { uriHandler.openUri(url) }.onFailure { feedback = "Не удалось открыть ссылку" }
    }
    if (confirmLeave) {
        AlertDialog(
            onDismissRequest = { confirmLeave = false },
            title = { Text("Отменить участие?") },
            text = { Text("Вы потеряете доступ к чату события «${event.title}».") },
            confirmButton = { MeroTextButton("Отменить участие", {
                confirmLeave = false
                if (joined) viewModel.toggleParticipation(event)
            }, MeroColors.Danger) },
            dismissButton = { MeroTextButton("Остаться", { confirmLeave = false }) },
        )
    }
    Column(modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { viewModel.selectEvent(null) }) {
                Icon(painterResource(R.drawable.ic_back), "Назад")
            }
            Text("Событие", Modifier.weight(1f), style = MeroType.ListTitle, color = MeroColors.SecondaryText)
            IconButton(onClick = { viewModel.toggleFavorite(event) }) {
                Icon(painterResource(R.drawable.ic_favorite), if (favorite) "Удалить из избранного" else "В избранное",
                    Modifier.size(40.dp).background(if (favorite) MeroColors.Event else MeroColors.Surface, CircleShape).padding(10.dp),
                    tint = if (favorite) MeroColors.OnEvent else MeroColors.Text)
            }
        }
        Column(Modifier.weight(1f).verticalScroll(scroll)) {
            EventArtwork(event, Modifier.fillMaxWidth().height(192.dp), 62.dp)
            Column(Modifier.padding(18.dp)) {
                Text(event.title, style = MeroType.EventTitle)
                Spacer(Modifier.height(12.dp))
                val tag = if (event.tag == "Событие" && categoryOf(event) != "Другое") categoryOf(event) else event.tag
                Text(tag, Modifier.background(MeroColors.Event, CircleShape).padding(horizontal = 14.dp, vertical = 6.dp),
                    style = MeroType.Button, color = MeroColors.OnEvent)
                Spacer(Modifier.height(10.dp))
                val zone = if (event.eventZone.id == "Europe/Moscow") " МСК" else ""
                InfoLine(R.drawable.ic_event, eventDateTime(event) + zone)
                if (event.happeningAt(now)) {
                    Text("Идёт до ${eventEnding(event, now)}$zone", color = MeroColors.Success, style = MeroType.Meta)
                }
                InfoLine(R.drawable.ic_location, address + (state.userLocation?.let { " · " + distanceText(event, it) } ?: ""))
                InfoLine(R.drawable.ic_ticket, eventPriceDetails(event))
                if (event.ageMin > 0) InfoLine(R.drawable.ic_person, "Возраст от ${event.ageMin} лет")
                Spacer(Modifier.height(12.dp))
                if (!external) {
                    val capacity = if (event.maxParticipants > 0) " из ${event.maxParticipants}" else ""
                    Text("Участники · ${event.currentParticipants}$capacity", style = MeroType.Meta, color = MeroColors.SecondaryText)
                    Spacer(Modifier.height(10.dp))
                    Row(Modifier.fillMaxWidth().background(MeroColors.Surface, RoundedCornerShape(14.dp)).padding(4.dp)) {
                        listOf("Описание", "Участники", "Чат").forEachIndexed { index, label ->
                            val active = section == index
                            Box(Modifier.weight(1f).heightIn(min = 40.dp).clip(RoundedCornerShape(11.dp))
                                .background(if (active) MeroColors.Event else MeroColors.Surface)
                                .clickable {
                                    if (index == 2 && joined) viewModel.openChat(event) else section = index
                                }, contentAlignment = Alignment.Center) {
                                Text(label, style = MeroType.Button, color = if (active) MeroColors.OnEvent else MeroColors.SecondaryText)
                            }
                        }
                    }
                } else {
                    Text("Событие из Timepad", style = MeroType.ListTitle, color = MeroColors.Event)
                }
                Spacer(Modifier.height(15.dp))
                when {
                    section == 0 -> Text(event.description?.takeIf { it.isNotBlank() } ?: "Организатор пока не добавил описание.",
                        style = MeroType.Body, color = MeroColors.SecondaryText)
                    !joined -> Text("Запишитесь на событие, чтобы увидеть участников и открыть чат.", style = MeroType.Body)
                    section == 1 -> Participants(event, viewModel)
                    else -> MeroTextButton("Перейти в чат", { viewModel.openChat(event) })
                }
            }
        }
        MeroDividerLine()
        feedback?.let { Text(it, Modifier.padding(horizontal = 16.dp, vertical = 6.dp), style = MeroType.Meta) }
        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            val label = when {
                external -> if (link != null) "Открыть в Timepad" else "Скопировать название"
                joined -> "Открыть чат"
                status != null -> status
                event.isFree || event.price == null -> "Пойду"
                else -> "Пойду · " + eventPriceDetails(event)
            }
            MeroPrimaryButton(label, {
                when {
                    external && link != null -> open(link)
                    external -> {
                        clipboard.setText(AnnotatedString(event.title))
                        feedback = "Название скопировано. Ссылка Timepad недоступна."
                    }
                    joined -> viewModel.openChat(event)
                    else -> viewModel.toggleParticipation(event)
                }
            }, Modifier.weight(1f), enabled = !state.loading && (status == null || joined || external))
            Box {
                MeroSecondaryButton("•••", { menu = true }, Modifier.width(70.dp))
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("Скопировать адрес") }, onClick = {
                        menu = false
                        clipboard.setText(AnnotatedString(address))
                        feedback = "Адрес скопирован"
                    })
                    DropdownMenuItem(text = { Text("Открыть на карте") }, onClick = {
                        menu = false
                        open("geo:${event.lat},${event.lng}?q=${event.lat},${event.lng}")
                    })
                    if (joined && status == null) DropdownMenuItem(text = { Text("Отменить участие", color = MeroColors.Danger) },
                        onClick = { menu = false; confirmLeave = true })
                }
            }
        }
    }
}
