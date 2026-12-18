package app.mero.ui

import androidx.annotation.DrawableRes
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.mero.R
import app.mero.model.AppNotification
import app.mero.model.Event
import app.mero.ui.theme.MeroColors
import app.mero.ui.theme.MeroType
import coil.compose.AsyncImage
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun EventDetails(event: Event, state: MeroUiState, viewModel: MeroViewModel) {
    val joined = state.joinedEventIds.contains(event.id)
    val favorite = state.favoriteEventIds.contains(event.id)
    val external = event.id.startsWith("tp_")
    val statusText = eventStatusText(event)
    val clipboard = LocalClipboardManager.current
    val address = event.address ?: event.city
    var confirmLeave by rememberSaveable(event.id) { mutableStateOf(false) }
    if (confirmLeave) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { confirmLeave = false },
            title = { Text("Отменить участие?") },
            text = { Text("Вы потеряете доступ к чату события «${event.title}».") },
            confirmButton = {
                MeroTextButton("Отменить участие", {
                    confirmLeave = false
                    if (event.id in state.joinedEventIds) viewModel.toggleParticipation(event)
                }, MeroColors.Danger)
            },
            dismissButton = { MeroTextButton("Остаться", { confirmLeave = false }) },
        )
    }
    var addressCopied by rememberSaveable(event.id) { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
            .background(MeroColors.Background).verticalScroll(rememberScrollState()),
    ) {
        Box(Modifier.fillMaxWidth().height(220.dp)) {
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(
                        listOf(eventCategoryColor(event).copy(alpha = 0.35f), MeroColors.Background),
                    ),
                ),
            )
            Box(
                Modifier.align(Alignment.Center).size(88.dp)
                    .background(MeroColors.Background.copy(alpha = 0.45f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painterResource(eventCategoryIcon(event)),
                    contentDescription = null,
                    tint = MeroColors.Text,
                    modifier = Modifier.size(42.dp),
                )
            }
            if (!event.photoUrl.isNullOrBlank()) {
                AsyncImage(
                    model = event.photoUrl,
                    contentDescription = "Обложка события ${event.title}",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(
                        listOf(
                            MeroColors.Background.copy(alpha = 0.05f),
                            MeroColors.Background.copy(alpha = 0.2f),
                            MeroColors.Background.copy(alpha = 0.9f),
                        ),
                    ),
                ),
            )
            Box(
                Modifier.align(Alignment.TopCenter).padding(top = 10.dp).size(38.dp, 4.dp)
                    .background(MeroColors.Text.copy(alpha = 0.45f), RoundedCornerShape(2.dp)),
            )
            Text(
                event.tag,
                style = MeroType.ListTitle,
                color = MeroColors.Text,
                modifier = Modifier.align(Alignment.BottomStart).padding(16.dp)
                    .background(MeroColors.Background.copy(alpha = 0.8f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp, vertical = 7.dp),
            )
            if (!external) {
                IconButton(
                    onClick = { viewModel.toggleFavorite(event) },
                    modifier = Modifier.align(Alignment.TopEnd).padding(12.dp)
                        .background(MeroColors.Background.copy(alpha = 0.7f), RoundedCornerShape(14.dp)),
                ) {
                    Icon(
                        painterResource(R.drawable.ic_favorite),
                        contentDescription = if (favorite) "Удалить из избранного" else "В избранное",
                        tint = if (favorite) MeroColors.Event else MeroColors.Text,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
        }
        Column(Modifier.widthIn(max = 720.dp).align(Alignment.CenterHorizontally).padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(painterResource(R.drawable.ic_event), null, tint = MeroColors.Event, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(eventDateTime(event), style = MeroType.Time, color = MeroColors.Event)
            }
            Spacer(Modifier.height(10.dp))
            Text(event.title, style = MeroType.EventTitle, color = MeroColors.Text)
            Spacer(Modifier.height(18.dp))
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(MeroColors.Surface)
                    .clickable {
                        clipboard.setText(AnnotatedString(address))
                        addressCopied = true
                    }.padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(painterResource(R.drawable.ic_location), null, tint = MeroColors.Event, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        address,
                        style = MeroType.Body,
                        color = MeroColors.Text,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (state.userLocation != null) {
                        Text(distanceText(event, state.userLocation), style = MeroType.Meta, color = MeroColors.SecondaryText)
                    }
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    if (addressCopied) "Скопировано" else "Копировать",
                    style = MeroType.Caption,
                    color = if (addressCopied) MeroColors.Success else MeroColors.Navigation,
                )
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                EventMetaCard("Стоимость", eventPriceDetails(event), Modifier.weight(1f))
                if (!external) {
                    EventMetaCard(
                        title = "Участники",
                        value = "${event.currentParticipants}" + if (event.maxParticipants > 0) " / ${event.maxParticipants}" else "",
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            Spacer(Modifier.height(24.dp))
            Text("О событии", style = MeroType.PanelTitle, color = MeroColors.Text)
            Spacer(Modifier.height(8.dp))
            Text(
                event.description.orEmpty().ifBlank { "Организатор пока не добавил описание." },
                style = MeroType.Body,
                color = MeroColors.SecondaryText,
            )
            state.error?.let {
                Spacer(Modifier.height(12.dp))
                Text(it, style = MeroType.Body, color = MeroColors.Danger)
            }
            Spacer(Modifier.height(24.dp))
            if (external) {
                Row(
                    Modifier.fillMaxWidth().background(MeroColors.Surface, RoundedCornerShape(18.dp)).padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(painterResource(R.drawable.ic_event), null, tint = MeroColors.SecondaryText)
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text("Событие из Timepad", style = MeroType.ListTitle, color = MeroColors.Text)
                        Text(
                            "Запись и чат в Mero для него недоступны.",
                            style = MeroType.Meta,
                            color = MeroColors.SecondaryText,
                        )
                    }
                }
            } else {
                if (statusText != null) {
                    Text(statusText, style = MeroType.PanelTitle, color = MeroColors.SecondaryText)
                } else {
                    MeroPrimaryButton(
                        text = if (joined) "Отменить участие" else "Пойду",
                        onClick = { if (joined) confirmLeave = true else viewModel.toggleParticipation(event) },
                        enabled = !state.loading,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (joined) {
                    Spacer(Modifier.height(10.dp))
                    MeroSecondaryButton(
                        text = "Открыть чат события",
                        onClick = { viewModel.openChat(event) },
                        modifier = Modifier.fillMaxWidth(),
                        color = MeroColors.Event,
                    )
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun EventMetaCard(title: String, value: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.background(MeroColors.Surface, RoundedCornerShape(18.dp)).padding(16.dp),
    ) {
        Text(title, style = MeroType.Caption, color = MeroColors.SecondaryText)
        Spacer(Modifier.height(4.dp))
        Text(value, style = MeroType.ListTitle, color = MeroColors.Text, maxLines = 2)
    }
}

private fun eventPriceDetails(event: Event): String = when {
    event.isFree -> "Бесплатно"
    event.price != null -> "${event.price.toInt()} ₽"
    else -> "Не указана"
}

@DrawableRes
private fun eventCategoryIcon(event: Event): Int = when {
    event.tag.contains("концерт", true) || event.tag.contains("музык", true) -> R.drawable.ic_concert
    event.tag.contains("выстав", true) || event.tag.contains("искус", true) -> R.drawable.ic_art
    event.tag.contains("экскурс", true) || event.tag.contains("прогул", true) -> R.drawable.ic_nature
    event.tag.contains("лекц", true) || event.tag.contains("образ", true) -> R.drawable.ic_study
    event.tag.contains("спорт", true) -> R.drawable.ic_sport
    event.tag.contains("еда", true) -> R.drawable.ic_food
    event.tag.contains("кино", true) -> R.drawable.ic_cinema
    event.tag.contains("игр", true) -> R.drawable.ic_games
    event.tag.contains("нетворк", true) -> R.drawable.ic_person
    else -> R.drawable.ic_event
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
) {
    Column(modifier.fillMaxSize().background(MeroColors.Background)) {
        if (onBack == null) {
            Text(title, style = MeroType.ScreenTitle, color = MeroColors.Text, modifier = Modifier.padding(16.dp))
        } else {
            ScreenHeader(title, onBack)
        }
        if (events.isEmpty()) {
            EmptyState("Пока пусто", emptyText, Modifier.weight(1f))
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
        Text("Чаты", style = MeroType.ScreenTitle, color = MeroColors.Text, modifier = Modifier.padding(16.dp))
        if (events.isEmpty()) {
            EmptyState("Чатов пока нет", "Чат появится после записи на событие.", Modifier.weight(1f))
        } else {
            LazyColumn {
                items(events, key = { it.id }) { event ->
                    Row(
                        Modifier.fillMaxWidth().clickable { onOpen(event) }.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        LetterAvatar(event.title, eventCategoryColor(event))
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
                                "Чат участников · ${event.currentParticipants}",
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
fun EventChatScreen(
    event: Event,
    state: MeroUiState,
    viewModel: MeroViewModel,
    modifier: Modifier = Modifier,
) {
    var draft by rememberSaveable(event.id) { mutableStateOf("") }
    val listState = rememberLazyListState()
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    LaunchedEffect(owner, event.id) {
        owner.lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
            while (true) {
                viewModel.refreshChat(event.id)
                kotlinx.coroutines.delay(5_000)
            }
        }
    }
    LaunchedEffect(state.messages.size) {
        if (state.messages.isNotEmpty()) listState.animateScrollToItem(state.messages.lastIndex)
    }
    Column(modifier.fillMaxSize().background(MeroColors.Background).imePadding()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = viewModel::closeChat) {
                Icon(painterResource(R.drawable.ic_back), "Назад", tint = MeroColors.Text)
            }
            Column(Modifier.weight(1f)) {
                Text(event.title, style = MeroType.PanelTitle, color = MeroColors.Text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text("Чат участников", style = MeroType.Meta, color = MeroColors.SecondaryText)
            }
        }
        if (state.chatLoading) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = MeroColors.Event)
            }
        } else if (state.messages.isEmpty()) {
            EmptyState("Сообщений пока нет", "Начните общение с участниками события.", Modifier.weight(1f))
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(state.messages, key = { it.id }) { message ->
                    val outgoing = message.senderId == state.user?.id
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = if (outgoing) Alignment.End else Alignment.Start) {
                        if (!outgoing) {
                            Text("Участник", style = MeroType.Caption, color = MeroColors.SecondaryText)
                            Spacer(Modifier.height(2.dp))
                        }
                        Column(
                            Modifier.widthIn(max = 560.dp).background(
                                if (outgoing) MeroColors.Event else MeroColors.Surface,
                                RoundedCornerShape(16.dp),
                            ).padding(horizontal = 12.dp, vertical = 8.dp),
                        ) {
                            Text(
                                if (message.isHidden) "Сообщение скрыто модератором" else message.text,
                                style = MeroType.Body,
                                color = if (outgoing) MeroColors.OnEvent else MeroColors.Text,
                            )
                            Text(
                                messageTime(message.createdAt),
                                style = MeroType.Caption,
                                color = if (outgoing) MeroColors.OnEvent else MeroColors.SecondaryText,
                            )
                        }
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            MeroTextField(
                value = draft,
                onValueChange = { draft = it },
                placeholder = "Сообщение",
                modifier = Modifier.weight(1f),
                maxLines = 4,
                enabled = !state.sendingMessage,
            )
            Spacer(Modifier.width(8.dp))
            IconButton(
                onClick = {
                    viewModel.sendMessage(draft) { success ->
                        if (success) draft = ""
                    }
                },
                enabled = draft.isNotBlank() && !state.chatLoading && !state.sendingMessage,
                modifier = Modifier.size(48.dp).background(MeroColors.Surface, RoundedCornerShape(16.dp)),
            ) {
                if (state.sendingMessage) {
                    CircularProgressIndicator(
                        color = MeroColors.Event,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(22.dp),
                    )
                } else {
                    Icon(
                        painterResource(R.drawable.ic_send),
                        "Отправить",
                        tint = if (draft.isNotBlank() && !state.chatLoading) MeroColors.Event else MeroColors.SecondaryText,
                    )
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
    modifier: Modifier = Modifier,
) {
    val user = state.user ?: return
    val interests = (state.joinedEvents + state.favoriteEvents).map { it.tag }.distinct()
    val unreadCount = state.notifications.count { !it.isRead }
    Column(
        modifier = modifier.fillMaxSize().background(MeroColors.Background)
            .verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(
            Modifier.fillMaxWidth().background(MeroColors.Surface, RoundedCornerShape(24.dp)).padding(18.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                LetterAvatar(user.firstName, MeroColors.Lecture, size = 56.dp)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        "${user.firstName} ${user.lastName}".trim(),
                        style = MeroType.PanelTitle,
                        color = MeroColors.Text,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    user.city?.takeIf { it.isNotBlank() }?.let {
                        Text(it, style = MeroType.Meta, color = MeroColors.SecondaryText)
                    }
                }
                IconButton(onClick = onSettings) {
                    Icon(painterResource(R.drawable.ic_settings), "Настройки", tint = MeroColors.SecondaryText)
                }
            }
            Spacer(Modifier.height(12.dp))
            Text(formatProfilePhone(user.phone), style = MeroType.Body, color = MeroColors.SecondaryText)
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ProfileStat(state.joinedEvents.size, "Мои события", Modifier.weight(1f))
                ProfileStat(state.favoriteEvents.size, "Избранное", Modifier.weight(1f))
            }
        }
        if (interests.isNotEmpty()) {
            Column {
                Text("Интересы", style = MeroType.ListTitle, color = MeroColors.Text)
                Spacer(Modifier.height(10.dp))
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    interests.forEach { interest -> MeroChip(interest, selected = true) }
                }
            }
        }
        Text(
            "Аккаунт",
            style = MeroType.Caption,
            color = MeroColors.SecondaryText,
            modifier = Modifier.padding(start = 4.dp),
        )
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(MeroColors.Surface)) {
            ProfileRow(R.drawable.ic_event, "Мои события", "Отметки участия и чаты", onMyEvents)
            MeroDividerLine()
            ProfileRow(
                icon = R.drawable.ic_notification,
                title = "Уведомления",
                subtitle = "Напоминания и новости событий",
                onClick = onNotifications,
                badgeCount = unreadCount,
            )
            if (user.role != "user") {
                MeroDividerLine()
                ProfileRow(R.drawable.ic_person, "Доступ", roleTitle(user.role))
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun ProfileStat(value: Int, label: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.background(MeroColors.Background.copy(alpha = 0.6f), RoundedCornerShape(16.dp))
            .padding(horizontal = 8.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("$value", style = MeroType.EventTitle, color = MeroColors.Event)
        Text(label, style = MeroType.Caption, color = MeroColors.SecondaryText, maxLines = 1)
    }
}

@Composable
private fun ProfileRow(
    @DrawableRes icon: Int,
    title: String,
    subtitle: String,
    onClick: (() -> Unit)? = null,
    badgeCount: Int = 0,
) {
    val interaction = if (onClick == null) Modifier else Modifier.clickable(onClick = onClick)
    Row(
        Modifier.fillMaxWidth().then(interaction).padding(horizontal = 14.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(40.dp).background(MeroColors.Event.copy(alpha = 0.12f), RoundedCornerShape(14.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(painterResource(icon), null, tint = MeroColors.Event, modifier = Modifier.size(21.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MeroType.ListTitle, color = MeroColors.Text)
            Text(subtitle, style = MeroType.Meta, color = MeroColors.SecondaryText)
        }
        if (badgeCount > 0) {
            Box(
                Modifier.background(MeroColors.Event, RoundedCornerShape(12.dp)).padding(horizontal = 8.dp, vertical = 3.dp),
            ) {
                Text("$badgeCount", style = MeroType.Caption, color = MeroColors.OnEvent)
            }
        } else if (onClick != null) {
            Text("›", style = MeroType.PanelTitle, color = MeroColors.SecondaryText)
        }
    }
}

@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onLogout: () -> Unit,
    locationEnabled: Boolean,
    onLocationEnabledChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxSize().background(MeroColors.Background).verticalScroll(rememberScrollState())) {
        ScreenHeader("Настройки", onBack)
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

private fun notificationDay(value: String): String {
    val date = runCatching { Instant.parse(value).atZone(ZoneId.systemDefault()).toLocalDate() }.getOrNull()
        ?: return "Ранее"
    return when (date) {
        LocalDate.now() -> "Сегодня"
        LocalDate.now().minusDays(1) -> "Вчера"
        else -> date.format(DateTimeFormatter.ofPattern("d MMMM", Locale.forLanguageTag("ru")))
    }
}

private fun messageTime(value: String): String = runCatching {
    Instant.parse(value).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("HH:mm"))
}.getOrElse { "" }
