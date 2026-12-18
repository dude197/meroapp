package app.mero.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.remember
import androidx.compose.ui.draw.alpha
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.mero.R
import app.mero.model.AppNotification
import app.mero.model.Event
import app.mero.ui.theme.MeroColors
import app.mero.ui.theme.MeroType
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

internal fun eventIsPast(event: Event, now: Instant): Boolean =
    event.status == "finished" || event.status == "cancelled" ||
        runCatching { !Instant.parse(event.endAt ?: event.startAt).isAfter(now) }.getOrDefault(false)

internal fun eventCountLabel(count: Int): String {
    val word = when {
        count % 100 in 11..14 -> "событий"
        count % 10 == 1 -> "событие"
        count % 10 in 2..4 -> "события"
        else -> "событий"
    }
    return "$count $word"
}

@Composable
private fun SavedEvent(event: Event, past: Boolean, onSelect: (Event) -> Unit, onRemove: (Event) -> Unit) {
    var confirm by remember { mutableStateOf(false) }
    val swipe = rememberSwipeToDismissBoxState(confirmValueChange = { value ->
        if (value == SwipeToDismissBoxValue.EndToStart) confirm = true
        false
    })
    if (confirm) androidx.compose.material3.AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text("Убрать из избранного?") },
        text = { Text(event.title) },
        confirmButton = { MeroTextButton("Убрать", { confirm = false; onRemove(event) }, MeroColors.Danger) },
        dismissButton = { MeroTextButton("Оставить", { confirm = false }) },
    )
    SwipeToDismissBox(
        state = swipe, enableDismissFromStartToEnd = false,
        backgroundContent = {
            Box(Modifier.fillMaxSize().background(MeroColors.Danger).padding(end = 16.dp), contentAlignment = Alignment.CenterEnd) {
                Text("Убрать", style = MeroType.Button, color = MeroColors.Background)
            }
        },
    ) {
        Row(Modifier.fillMaxWidth().background(MeroColors.Background).clickable { onSelect(event) }
            .padding(vertical = 14.dp).alpha(if (past) 0.72f else 1f), verticalAlignment = Alignment.CenterVertically) {
            EventArtwork(event, Modifier.size(78.dp).clip(RoundedCornerShape(14.dp)), 32.dp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(event.title, style = MeroType.PanelTitle, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val place = event.address?.takeIf { it.isNotBlank() } ?: event.city
                Text("${eventDateTime(event)} · $place", style = MeroType.Meta, color = MeroColors.SecondaryText,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(eventStatusText(event) ?: eventPriceDetails(event), style = MeroType.ListTitle,
                    color = if (past) MeroColors.SecondaryText else MeroColors.Event)
            }
        }
    }
}

@Composable
fun EventListScreen(
    title: String,
    events: List<Event>,
    emptyText: String,
    onSelect: (Event) -> Unit,
    modifier: Modifier = Modifier,
    location: UserLocation? = null,
    onBack: (() -> Unit)? = null,
    onRemove: ((Event) -> Unit)? = null,
) {
    Column(modifier.fillMaxSize().background(MeroColors.Background)) {
        if (onBack != null) ScreenHeader(title, onBack) else {
            Column(Modifier.padding(18.dp)) {
                Text(title, style = MeroType.EventTitle, color = MeroColors.Text)
                Text(eventCountLabel(events.size), style = MeroType.Meta, color = MeroColors.SecondaryText)
            }
        }
        if (events.isEmpty()) {
            EmptyState("Пока пусто", emptyText, Modifier.weight(1f))
        } else if (onRemove != null) {
            val (past, upcoming) = remember(events) {
                val now = Instant.now()
                events.sortedBy { it.startAt }.partition { eventIsPast(it, now) }
            }
            LazyColumn(Modifier.padding(horizontal = 18.dp)) {
                items(upcoming, key = { it.id }) {
                    SavedEvent(it, false, onSelect, onRemove)
                    MeroDividerLine()
                }
                if (past.isNotEmpty()) item {
                    Text("Прошедшие", Modifier.padding(top = 24.dp, bottom = 4.dp), style = MeroType.PanelTitle)
                }
                items(past.asReversed(), key = { it.id }) {
                    SavedEvent(it, true, onSelect, onRemove)
                    MeroDividerLine()
                }
            }
        } else {
            LazyColumn {
                items(events, key = { it.id }) { event ->
                    EventRow(event = event, onClick = { onSelect(event) }, location = location)
                    MeroDividerLine()
                }
            }
        }
    }
}

@Composable
fun ChatListScreen(
    events: List<Event>,
    onOpen: (Event) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxSize().background(MeroColors.Background)) {
        Text("Чаты", style = MeroType.EventTitle, color = MeroColors.Text, modifier = Modifier.padding(16.dp))
        if (events.isEmpty()) {
            EmptyState("Чатов пока нет", "Чат появится после записи на событие.", Modifier.weight(1f))
        } else {
            LazyColumn {
                items(events, key = { it.id }) { event ->
                    Row(
                        Modifier.fillMaxWidth().clickable { onOpen(event) }.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        EventArtwork(event, Modifier.size(54.dp).clip(RoundedCornerShape(18.dp)), 26.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                event.title,
                                style = MeroType.ListTitle,
                                color = MeroColors.Text,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                "${participantCount(event.currentParticipants)} · ${eventTime(event)}",
                                style = MeroType.Meta,
                                color = MeroColors.SecondaryText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Icon(
                            painterResource(R.drawable.ic_chat),
                            contentDescription = "Открыть чат ${event.title}",
                            tint = MeroColors.Event,
                        )
                    }
                    MeroDividerLine()
                }
            }
        }
    }
}

@Composable
fun ProfileScreen(
    state: MeroUiState,
    onSettings: () -> Unit,
    onNotifications: () -> Unit,
    onMyEvents: () -> Unit,
    onMap: () -> Unit,
    onFavorites: () -> Unit,
    onChats: () -> Unit,
    onLogout: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val user = state.user ?: return
    val interests = (state.joinedEvents + state.favoriteEvents).map { it.tag }.distinct()
    var confirmLogout by remember { mutableStateOf(false) }
    if (confirmLogout) androidx.compose.material3.AlertDialog(
        onDismissRequest = { confirmLogout = false },
        title = { Text("Выйти из аккаунта?") },
        confirmButton = { MeroTextButton("Выйти", onLogout, MeroColors.Danger) },
        dismissButton = { MeroTextButton("Остаться", { confirmLogout = false }) },
    )
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Профиль", Modifier.weight(1f), style = MeroType.EventTitle)
            IconButton(onClick = onSettings) {
                Icon(painterResource(R.drawable.ic_filter), "Настройки", tint = MeroColors.SecondaryText)
            }
        }
        Spacer(Modifier.height(20.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            MemberAvatar(user.firstName, user.avatar, 88.dp)
            Spacer(Modifier.width(18.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("${user.firstName} ${user.lastName}".trim(), style = MeroType.ScreenTitle)
                Text(listOfNotNull(user.city?.takeIf { it.isNotBlank() }, roleTitle(user.role).takeIf { user.role != "user" })
                    .joinToString(" · "), style = MeroType.Meta, color = MeroColors.SecondaryText)
                Text(formatProfilePhone(user.phone), style = MeroType.Meta, color = MeroColors.SecondaryText)
            }
        }
        Row(Modifier.padding(vertical = 24.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            val now = Instant.now()
            ProfileStat(state.joinedEvents.count { !eventIsPast(it, now) }, "Иду", Modifier.weight(1f), onMyEvents)
            ProfileStat(state.favoriteEvents.size, "Избранное", Modifier.weight(1f), onFavorites)
            ProfileStat(state.joinedEvents.size, "Чаты", Modifier.weight(1f), onChats)
        }
        ProfileRow(R.drawable.ic_event, "Мои события", onMyEvents)
        ProfileRow(R.drawable.ic_favorite, "Избранное", onFavorites)
        ProfileRow(R.drawable.ic_notification, "Уведомления", onNotifications, state.notifications.count { !it.isRead })
        ProfileRow(R.drawable.ic_settings, "Настройки", onSettings)
        if (interests.isNotEmpty()) {
            Spacer(Modifier.height(16.dp))
            Text("Интересы", style = MeroType.Meta, color = MeroColors.SecondaryText)
            androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(interests) { MeroChip(it, selected = true) }
            }
        }
        Spacer(Modifier.height(20.dp))
        MeroSecondaryButton("Найти события на карте", onMap, Modifier.fillMaxWidth())
        Box(Modifier.align(Alignment.CenterHorizontally).padding(top = 8.dp)) {
            MeroTextButton("Выйти", { confirmLogout = true }, MeroColors.SecondaryText)
        }
    }
}

@Composable
private fun ProfileStat(value: Int, label: String, modifier: Modifier, onClick: () -> Unit) {
    Column(modifier.clip(RoundedCornerShape(14.dp)).background(MeroColors.Surface)
        .clickable(onClick = onClick).padding(vertical = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("$value", style = MeroType.ScreenTitle, color = MeroColors.Event)
        Text(label, style = MeroType.Meta, color = MeroColors.SecondaryText)
    }
}

@Composable
private fun ProfileRow(@DrawableRes icon: Int, title: String, onClick: () -> Unit, badgeCount: Int = 0) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 6.dp, vertical = 17.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(painterResource(icon), null, tint = MeroColors.Event, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(16.dp))
        Text(title, style = MeroType.Body, modifier = Modifier.weight(1f))
        if (badgeCount > 0) {
            Text("$badgeCount", Modifier.background(MeroColors.Event, CircleShape).padding(horizontal = 8.dp, vertical = 3.dp),
                style = MeroType.Caption, color = MeroColors.OnEvent)
            Spacer(Modifier.width(10.dp))
        }
        Text("›", style = MeroType.ScreenTitle, color = MeroColors.SecondaryText)
    }
    MeroDividerLine()
}

@Composable
fun SettingsScreen(
    vectorEnabled: Boolean,
    onVectorEnabledChange: (Boolean) -> Unit,
    onBack: () -> Unit,
    onLogout: () -> Unit,
    locationEnabled: Boolean,
    onLocationEnabledChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxSize().background(MeroColors.Background).verticalScroll(rememberScrollState())) {
        ScreenHeader("Настройки", onBack)
        SettingSwitchRow("Векторная карта", "MapLibre · OpenFreeMap", vectorEnabled, onVectorEnabledChange)
        MeroDividerLine()
        SettingSwitchRow("Геолокация", "Показывать события рядом", locationEnabled, onLocationEnabledChange)
        MeroDividerLine()
        Spacer(Modifier.height(24.dp))
        Box(Modifier.align(Alignment.CenterHorizontally)) {
            MeroTextButton("Выйти из аккаунта", onLogout, MeroColors.Danger)
        }
    }
}

@Composable
fun NotificationsScreen(
    notifications: List<AppNotification>,
    onRead: (AppNotification) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val groups = notifications.groupBy { notificationDay(it.createdAt) }
    Column(modifier.fillMaxSize().background(MeroColors.Background)) {
        ScreenHeader("Уведомления", onBack)
        if (notifications.isEmpty()) {
            EmptyState("Уведомлений нет", "Здесь появятся напоминания и новости событий.", Modifier.weight(1f))
        } else {
            LazyColumn {
                groups.forEach { (day, dayNotifications) ->
                    item(key = "day-$day") {
                        Text(
                            day,
                            style = MeroType.Caption,
                            color = MeroColors.SecondaryText,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        )
                    }
                    items(dayNotifications, key = { it.id }) { notification ->
                        Column(
                            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(
                                    if (notification.isRead) MeroColors.Background else MeroColors.Surface,
                                    RoundedCornerShape(16.dp),
                                )
                                .clickable { onRead(notification) }
                                .padding(horizontal = 8.dp, vertical = 12.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(20.dp), contentAlignment = Alignment.Center) {
                                    if (!notification.isRead) {
                                        Box(Modifier.size(8.dp).background(MeroColors.Event, CircleShape))
                                    }
                                }
                                Text(
                                    notification.title,
                                    style = MeroType.ListTitle,
                                    color = if (notification.isRead) MeroColors.SecondaryText else MeroColors.Text,
                                    modifier = Modifier.weight(1f),
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    messageTime(notification.createdAt),
                                    style = MeroType.Caption,
                                    color = if (notification.isRead) MeroColors.SecondaryText else MeroColors.Event,
                                )
                            }
                            Text(
                                notification.body,
                                style = MeroType.Body,
                                color = MeroColors.SecondaryText,
                                modifier = Modifier.padding(start = 20.dp),
                            )
                        }
                        MeroDividerLine()
                    }
                }
            }
        }
    }
}

@Composable
private fun ScreenHeader(title: String, onBack: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) {
            Icon(painterResource(R.drawable.ic_back), "Назад", tint = MeroColors.Text)
        }
        Text(title, style = MeroType.ScreenTitle, color = MeroColors.Text)
    }
}

private fun roleTitle(role: String): String = when (role) {
    "superAdmin" -> "Главный администратор"
    "admin" -> "Администратор"
    "moderator" -> "Модератор"
    else -> "Пользователь"
}

private fun formatProfilePhone(phone: String): String {
    val digits = phone.filter { it.isDigit() }
    val national = if (digits.length == 11 && (digits.startsWith("7") || digits.startsWith("8"))) {
        digits.drop(1)
    } else {
        digits
    }
    return if (national.length == 10) "+7 ${formatRegistrationPhone(national)}" else phone
}

internal fun notificationDay(value: String): String {
    val date = runCatching { Instant.parse(value).atZone(ZoneId.systemDefault()).toLocalDate() }.getOrNull()
        ?: return "Ранее"
    return when (date) {
        LocalDate.now() -> "Сегодня"
        LocalDate.now().minusDays(1) -> "Вчера"
        else -> date.format(DateTimeFormatter.ofPattern("d MMMM", Locale.forLanguageTag("ru")))
    }
}

internal fun messageTime(value: String): String = runCatching {
    Instant.parse(value).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("HH:mm"))
}.getOrElse { "" }
