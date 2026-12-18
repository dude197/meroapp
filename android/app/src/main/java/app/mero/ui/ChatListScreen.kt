package app.mero.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.mero.R
import app.mero.model.ChatPreview
import app.mero.model.Event
import app.mero.ui.theme.MeroColors
import app.mero.ui.theme.MeroType
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.delay

internal enum class InboxTab(val label: String) {
    All("Все"), Unread("Непрочитанные"), Archive("Архив")
}

internal fun inboxEvents(
    events: List<Event>, previews: Map<String, ChatPreview>, tab: InboxTab, query: String, now: Instant,
): List<Event> {
    val term = query.trim()
    return events.filter { event ->
        val preview = previews[event.id]
        val matches = when (tab) {
            InboxTab.All -> !eventIsPast(event, now)
            InboxTab.Unread -> (preview?.unread ?: 0) > 0
            InboxTab.Archive -> eventIsPast(event, now)
        }
        matches && (term.isEmpty() || event.title.contains(term, true) ||
            preview?.senderName?.contains(term, true) == true || preview?.text?.contains(term, true) == true)
    }.sortedWith(compareByDescending<Event> { event ->
        previews[event.id]?.let { runCatching { Instant.parse(it.createdAt) }.getOrNull() }
    }.thenBy { it.starts })
}

private val compactDate = DateTimeFormatter.ofPattern("dd.MM")
internal fun inboxTime(value: String, now: Instant, zone: ZoneId = ZoneId.systemDefault()): String {
    val date = runCatching { Instant.parse(value).atZone(zone) }.getOrNull() ?: return ""
    val today = now.atZone(zone).toLocalDate()
    return when (date.toLocalDate()) {
        today -> date.format(DateTimeFormatter.ofPattern("HH:mm"))
        today.minusDays(1) -> "Вчера"
        else -> date.format(compactDate)
    }
}

@Composable
internal fun ChatListScreen(
    events: List<Event>,
    previews: Map<String, ChatPreview>?,
    failed: Boolean,
    userId: String?,
    refresh: suspend () -> Unit,
    onOpen: (Event) -> Unit,
    modifier: Modifier = Modifier,
) {
    val owner = LocalLifecycleOwner.current
    var retry by remember { mutableIntStateOf(0) }
    val reload by rememberUpdatedState(refresh)
    LaunchedEffect(owner, userId, events.isEmpty(), retry) {
        if (events.isNotEmpty()) owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                reload()
                delay(10_000)
            }
        }
    }
    val now by eventClock(events)
    var query by rememberSaveable(userId) { mutableStateOf("") }
    var tab by rememberSaveable(userId) { mutableStateOf(InboxTab.All) }
    val hasArchive = events.any { eventIsPast(it, now) }
    val hasActive = events.any { !eventIsPast(it, now) }
    val showTabs = events.size >= 3 || hasArchive
    val current = when {
        !showTabs -> InboxTab.All
        !hasActive && tab == InboxTab.All -> InboxTab.Archive
        !hasArchive && tab == InboxTab.Archive -> InboxTab.All
        else -> tab
    }
    val showSearch = events.size >= 3
    val results = remember(events, previews, current, query, now) {
        inboxEvents(events, previews.orEmpty(), current, if (showSearch) query else "", now)
    }

    Column(modifier.fillMaxSize().background(MeroColors.Background)) {
        Text("Чаты", style = MeroType.EventTitle, color = MeroColors.Text, modifier = Modifier.padding(16.dp))
        if (events.isEmpty()) {
            EmptyState("Чатов пока нет", "Чат появится после записи на событие.", Modifier.weight(1f))
            return
        }
        if (showSearch) MeroTextField(query, { query = it }, "Поиск чатов",
            Modifier.fillMaxWidth().padding(horizontal = 16.dp), leadingIcon = R.drawable.ic_search)
        if (showTabs) Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            InboxTab.entries.forEach { option ->
                if (option != InboxTab.All || hasActive) MeroChip(option.label, option == current, { tab = option })
            }
        }
        if (failed) Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Не удалось обновить чаты", Modifier.weight(1f), color = MeroColors.SecondaryText, style = MeroType.Meta)
            MeroTextButton("Повторить", { retry++ }, MeroColors.Event)
        }
        if (results.isEmpty()) {
            val empty = when {
                query.isNotBlank() && showSearch -> "Ничего не найдено"
                current == InboxTab.Unread -> "Нет непрочитанных сообщений"
                else -> "В архиве пока пусто"
            }
            Text(empty, Modifier.padding(20.dp), style = MeroType.Body, color = MeroColors.SecondaryText)
        }
        key(current, query) {
            LazyColumn(Modifier.fillMaxSize()) {
                items(results, key = { it.id }) { event ->
                    ChatRow(event, previews?.get(event.id), userId, now, previews == null && !failed, failed) { onOpen(event) }
                    Box(Modifier.padding(start = 90.dp, end = 16.dp)) { MeroDividerLine() }
                }
            }
        }
    }
}

@Composable
private fun ChatRow(
    event: Event, preview: ChatPreview?, userId: String?, now: Instant, loading: Boolean, unavailable: Boolean, onOpen: () -> Unit,
) {
    val unread = preview?.unread ?: 0
    val highlighted = unread > 0
    Row(Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(13.dp)) {
        EventArtwork(event, Modifier.size(61.dp).clip(RoundedCornerShape(20.dp)), 29.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(event.title, Modifier.weight(1f), style = MeroType.PanelTitle.copy(fontSize = 16.sp, lineHeight = 21.sp), color = MeroColors.Text,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (preview != null) Text(inboxTime(preview.createdAt, now), style = MeroType.Caption,
                    color = if (highlighted) MeroColors.Event else MeroColors.SecondaryText)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val line = buildAnnotatedString {
                    if (preview == null) {
                        append(when {
                            unavailable -> "Сообщения недоступны"
                            loading -> "Загружаем сообщения…"
                            eventIsPast(event, now) -> "Нет сообщений"
                            else -> "Начните обсуждение"
                        })
                    } else {
                        val sender = if (preview.senderId == userId) "Вы" else preview.senderName ?: "Участник"
                        withStyle(SpanStyle(color = MeroColors.Event)) { append("$sender: ") }
                        append(preview.text.replace('\n', ' '))
                    }
                }
                Text(line, Modifier.weight(1f), style = MeroType.Body.copy(fontSize = 14.sp, lineHeight = 20.sp),
                    color = if (highlighted) MeroColors.Text else MeroColors.SecondaryText,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (highlighted) Box(Modifier.defaultMinSize(minWidth = 22.dp, minHeight = 22.dp)
                    .background(MeroColors.Event, CircleShape).padding(horizontal = 6.dp),
                    contentAlignment = Alignment.Center) {
                    Text(if (unread > 99) "99+" else unread.toString(), style = MeroType.Caption, color = MeroColors.OnEvent)
                }
            }
            Text("${participantCount(event.currentParticipants)} · ${eventDateTime(event)}",
                style = MeroType.Meta, color = MeroColors.SecondaryText, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
