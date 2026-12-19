package app.mero.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.repeatOnLifecycle
import app.mero.R
import app.mero.model.Event
import app.mero.model.Participant
import app.mero.ui.theme.MeroColors
import app.mero.ui.theme.MeroType

internal fun participantCount(count: Int): String {
    val word = when {
        count % 100 in 11..14 -> "участников"
        count % 10 == 1 -> "участник"
        count % 10 in 2..4 -> "участника"
        else -> "участников"
    }
    return "$count $word"
}

private val accents = listOf(Color(0xFF91CEF0), Color(0xFFDEAAF2), Color(0xFF92D6BC), Color(0xFFFFB497))

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EventChatScreen(
    event: Event,
    state: MeroUiState,
    viewModel: MeroViewModel,
    modifier: Modifier = Modifier,
) {
    var draft by rememberSaveable(event.id) { mutableStateOf("") }
    val listState = rememberLazyListState()
    var members by remember(event.id) { mutableStateOf<Map<String, Participant>>(emptyMap()) }
    val senders = state.messages.map { it.senderId }.toSet()
    LaunchedEffect(event.id, senders) {
        if (senders.isNotEmpty()) {
            try {
                members = viewModel.participants(event.id).associateBy { it.id }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                // Keep chat readable when profile data is unavailable.
            }
        }
    }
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
        val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index
        if (state.messages.isNotEmpty() && (lastVisible == null || lastVisible >= state.messages.lastIndex - 1 ||
            state.messages.last().senderId == state.user?.id)) {
            listState.scrollToItem(state.messages.lastIndex)
        }
    }
    var showMembers by rememberSaveable { mutableStateOf(false) }
    if (showMembers) {
        ModalBottomSheet(onDismissRequest = { showMembers = false }, containerColor = MeroColors.Background) {
            DarkSheetSystemBars()
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp)) {
                Text("Участники", style = MeroType.ScreenTitle)
                Spacer(Modifier.height(12.dp))
                Participants(event, viewModel)
                Spacer(Modifier.height(20.dp))
            }
        }
    }
    Column(modifier.fillMaxSize().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = viewModel::closeChat) {
                Icon(painterResource(R.drawable.ic_back), "Назад")
            }
            Column(Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).clickable { showMembers = true }
                .padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(event.title, style = MeroType.PanelTitle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(participantCount(event.currentParticipants), style = MeroType.Meta, color = MeroColors.SecondaryText)
            }
            IconButton(onClick = { showMembers = true }) {
                Icon(painterResource(R.drawable.ic_people), "Участники", tint = MeroColors.Event)
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp)
                .clip(RoundedCornerShape(18.dp)).background(MeroColors.Surface)
                .clickable {
                    viewModel.closeChat()
                    viewModel.selectEvent(event)
                }.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(Modifier.size(40.dp).background(MeroColors.Event.copy(alpha = 0.12f), RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center) {
                Icon(painterResource(R.drawable.ic_event), null, Modifier.size(21.dp), tint = MeroColors.Event)
            }
            Column(Modifier.weight(1f)) {
                Text(eventDateTime(event), style = MeroType.ListTitle, color = MeroColors.Event)
                Text(event.address?.takeIf { it.isNotBlank() } ?: event.city, style = MeroType.Meta,
                    color = MeroColors.SecondaryText, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text("›", style = MeroType.ScreenTitle, color = MeroColors.SecondaryText)
        }
        var reporting by remember(event.id) { mutableStateOf<app.mero.model.Message?>(null) }
        reporting?.let { ReportDialog(it, viewModel) { reporting = null } }
        when {
            state.chatLoading -> Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = MeroColors.Event)
            }
            state.messages.isEmpty() -> EmptyState("Сообщений пока нет", "Начните общение с участниками события.", Modifier.weight(1f))
            else -> BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val bubbleWidth = maxWidth * 0.74f
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    itemsIndexed(state.messages, key = { _, message -> message.id }) { index, message ->
                        val outgoing = message.senderId == state.user?.id
                        val day = notificationDay(message.createdAt)
                        val previous = state.messages.getOrNull(index - 1)
                        val newDay = previous == null || notificationDay(previous.createdAt) != day
                        val first = newDay || previous?.senderId != message.senderId
                        val member = members[message.senderId]
                        val name = member?.name ?: "Участник " + message.senderId.take(4).uppercase()
                        val accent = accents[Math.floorMod(message.senderId.hashCode(), accents.size)]
                        if (newDay) DayDivider(day)
                        Row(
                            Modifier.fillMaxWidth().padding(top = if (first && !newDay) 8.dp else 0.dp),
                            horizontalArrangement = if (outgoing) Arrangement.End else Arrangement.Start,
                            verticalAlignment = Alignment.Top,
                        ) {
                            if (!outgoing) {
                                if (first) MemberAvatar(name, member?.avatar, 34.dp, accent)
                                else Spacer(Modifier.width(34.dp))
                                Spacer(Modifier.width(9.dp))
                            }
                            val shape = if (outgoing) RoundedCornerShape(18.dp, 18.dp, 5.dp, 18.dp)
                                else RoundedCornerShape(if (first) 5.dp else 18.dp, 18.dp, 18.dp, 18.dp)
                            Column(Modifier.widthIn(max = bubbleWidth)
                                .background(if (outgoing) MeroColors.Event else Color(0xFF242227), shape)
                                .clickable(enabled = !outgoing && !message.isHidden, onClickLabel = "Пожаловаться") { reporting = message }
                                .padding(horizontal = 14.dp, vertical = 10.dp)) {
                                if (!outgoing && first) {
                                    Text(name, style = MeroType.ListTitle, color = accent)
                                    Spacer(Modifier.height(3.dp))
                                }
                                MessageText(
                                    if (message.isHidden) "Сообщение скрыто модератором" else message.text,
                                    messageTime(message.createdAt), outgoing,
                                )
                            }
                        }
                    }
                }
            }
        }
        val canSend = draft.isNotBlank() && !state.chatLoading && !state.sendingMessage
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            BasicTextField(
                value = draft,
                onValueChange = { draft = it },
                modifier = Modifier.weight(1f),
                textStyle = MeroType.Body.copy(color = MeroColors.Text),
                cursorBrush = SolidColor(MeroColors.Event),
                maxLines = 5,
                enabled = !state.sendingMessage,
                decorationBox = { input ->
                    Box(Modifier.fillMaxWidth().heightIn(min = 50.dp)
                        .background(MeroColors.Surface, RoundedCornerShape(25.dp))
                        .border(1.dp, MeroColors.Divider, RoundedCornerShape(25.dp))
                        .padding(horizontal = 18.dp, vertical = 12.dp), contentAlignment = Alignment.CenterStart) {
                        if (draft.isEmpty()) Text("Сообщение…", style = MeroType.Body, color = MeroColors.SecondaryText)
                        input()
                    }
                },
            )
            IconButton(
                onClick = { viewModel.sendMessage(draft) { success -> if (success) draft = "" } },
                enabled = canSend,
                modifier = Modifier.size(50.dp).background(if (canSend) MeroColors.Event else Color(0xFF3A3020), CircleShape),
            ) {
                if (state.sendingMessage) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                else Icon(painterResource(R.drawable.ic_send), "Отправить",
                    tint = if (canSend) MeroColors.OnEvent else MeroColors.Event)
            }
        }
    }
}

@Composable
private fun DayDivider(day: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 14.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        HorizontalDivider(Modifier.weight(1f), color = MeroColors.Divider)
        Text(day, style = MeroType.Meta, color = MeroColors.SecondaryText)
        HorizontalDivider(Modifier.weight(1f), color = MeroColors.Divider)
    }
}

// Short messages share a line with the timestamp. Long text gets the full available width.
@Composable
private fun MessageText(body: String, time: String, outgoing: Boolean) {
    Layout(content = {
        Text(body, style = MeroType.Body, color = if (outgoing) MeroColors.OnEvent else MeroColors.Text)
        Text(time, style = MeroType.Caption, color = if (outgoing) Color(0xFF694610) else MeroColors.SecondaryText)
    }) { children, constraints ->
        val text = children[0].measure(constraints)
        val stamp = children[1].measure(constraints)
        val inlineWidth = text.width + 12.dp.roundToPx() + stamp.width
        val inline = inlineWidth <= constraints.maxWidth
        val width = if (inline) inlineWidth else maxOf(text.width, stamp.width)
        val height = if (inline) maxOf(text.height, stamp.height) else text.height + stamp.height
        layout(width, height) {
            text.placeRelative(0, 0)
            stamp.placeRelative(width - stamp.width, height - stamp.height)
        }
    }
}
