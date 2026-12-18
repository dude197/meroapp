package app.mero.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.core.animateDp
import androidx.compose.ui.graphics.graphicsLayer
import java.time.Instant
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.mero.R
import app.mero.model.Event
import app.mero.ui.theme.MeroColors
import app.mero.ui.theme.MeroType

internal enum class PanelLevel { Pill, Half, Full }
private enum class FeedOrder(val label: String) {
    Distance("Ближе"), Time("По времени"), Popular("Популярные"), Live("Сейчас")
}

internal fun panelHeight(level: PanelLevel, height: Dp): Dp = when (level) {
    PanelLevel.Pill -> 76.dp
    PanelLevel.Half -> height * 0.53f
    PanelLevel.Full -> height
}

@Composable
internal fun MapFeed(
    level: PanelLevel,
    setLevel: (PanelLevel) -> Unit,
    available: Dp,
    visible: List<Event>,
    filtered: List<Event>,
    location: UserLocation?,
    now: Instant,
    favoriteIds: Set<String>,
    onFavorite: (Event) -> Unit,
    onSelect: (Event) -> Unit,
    updating: Boolean,
    failed: Boolean,
    notice: String?,
    onRetry: () -> Unit,
    modifier: Modifier,
) {
    val transition = updateTransition(level, label = "Панель событий")
    val reveal = transition.animateDp(transitionSpec = { tween(245) }, label = "Сдвиг") {
        if (it == PanelLevel.Pill) 0.dp else panelHeight(it, available)
    }
    val pill = level == PanelLevel.Pill
    val full = level == PanelLevel.Full
    val short = available < 490.dp
    val threshold = with(LocalDensity.current) { 24.dp.toPx() }
    var travel by remember { mutableFloatStateOf(0f) }
    val drag = rememberDraggableState { travel += it }
    val header = Modifier.draggable(drag, Orientation.Vertical,
        onDragStarted = { travel = 0f },
        onDragStopped = { speed ->
            when {
                travel < -threshold || speed < -650 -> setLevel(if (pill && !short) PanelLevel.Half else PanelLevel.Full)
                travel > threshold || speed > 650 -> setLevel(if (full && !short) PanelLevel.Half else PanelLevel.Pill)
            }
        },
    )
    BackHandler(!pill) { setLevel(if (full && !short) PanelLevel.Half else PanelLevel.Pill) }
    val previous = transition.currentState
    val collapsed = pill && previous == PanelLevel.Pill
    val sheetHeight = if (full || previous == PanelLevel.Full) available else panelHeight(PanelLevel.Half, available)
    val shape = if (collapsed) CircleShape else RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    val container = modifier.then(
        if (collapsed) Modifier.padding(vertical = 14.dp).height(48.dp)
            .widthIn(max = minOf(202.dp, (androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp.dp - 136.dp).coerceAtLeast(120.dp)))
        else Modifier.fillMaxWidth().height(sheetHeight).graphicsLayer {
            translationY = (sheetHeight - reveal.value).toPx()
        }.then(if (full) Modifier.statusBarsPadding() else Modifier)
    ).clip(shape).background(MeroColors.Background.copy(alpha = if (collapsed) 0.95f else 1f))
        .border(1.dp, Color.White.copy(alpha = 0.16f), shape)
    var all by rememberSaveable { mutableStateOf(false) }
    var order by rememberSaveable { mutableStateOf(FeedOrder.Time) }
    val activeOrder = if (location == null && order == FeedOrder.Distance) FeedOrder.Time else order
    val list = rememberLazyListState()
    fun changeFeed(showAll: Boolean, mode: FeedOrder) {
        all = showAll
        order = mode
        list.requestScrollToItem(0)
    }
    if (collapsed) {
        Row(container.then(header).clickable {
            if (failed && filtered.isEmpty()) onRetry()
            if (all) changeFeed(false, activeOrder)
            setLevel(if (short) PanelLevel.Full else PanelLevel.Half)
        }
            .padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (updating) CircularProgressIndicator(Modifier.size(16.dp), color = MeroColors.Event, strokeWidth = 2.dp)
            else Icon(painterResource(R.drawable.ic_feed), null, Modifier.size(19.dp), tint = MeroColors.Event)
            Text(if (failed && filtered.isEmpty()) "Повторить" else eventCountLabel(visible.size),
                color = MeroColors.Text, style = MeroType.ListTitle, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            Icon(painterResource(R.drawable.ic_chevron_up), "Открыть список", Modifier.size(18.dp), tint = MeroColors.Event)
        }
        return
    }

    val source = if (all) filtered else visible
    val events = remember(source, location, activeOrder, now) {
        when (activeOrder) {
            FeedOrder.Distance -> sortEventsForPanel(source, location)
            FeedOrder.Time -> byNextStart(source, now)
            FeedOrder.Popular -> source.sortedWith(compareByDescending<Event> { it.currentParticipants }
                .thenByDescending { it.isHot }.thenByDescending { it.priority })
            FeedOrder.Live -> sortEventsForPanel(EventFilters(date = "Сейчас").applyTo(source, location, now), location)
        }
    }
    // Only the layer moves during the transition. The list and the map keep stable constraints.
    Box(container) {
        Column(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxWidth().then(header).clickable {
                setLevel(if (full) PanelLevel.Pill else PanelLevel.Full)
            }) {
                Box(Modifier.align(Alignment.CenterHorizontally).padding(top = 9.dp)
                    .size(38.dp, 4.dp).background(MeroColors.SecondaryText.copy(alpha = 0.5f), CircleShape))
                Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 6.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(if (all) "Все события" else "На карте", style = MeroType.ScreenTitle, color = MeroColors.Text)
                    Text(events.size.toString(), Modifier.padding(start = 9.dp), color = MeroColors.Event, style = MeroType.PanelTitle)
                    Spacer(Modifier.weight(1f))
                    MeroTextButton(if (all) "В области" else "Показать все",
                        { changeFeed(!all, activeOrder) }, MeroColors.Event)
                    IconButton(onClick = { setLevel(PanelLevel.Pill) }) {
                        Icon(painterResource(R.drawable.ic_chevron_up), "Свернуть", Modifier.rotate(180f), tint = MeroColors.Event)
                    }
                }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FeedOrder.entries.filter { it != FeedOrder.Distance || location != null }.forEach { mode ->
                    MeroChip(mode.label, mode == activeOrder, { changeFeed(all, mode) })
                }
            }
            if (failed || notice != null) {
                Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (failed) "Не удалось обновить события" else notice.orEmpty(),
                        Modifier.weight(1f), color = MeroColors.SecondaryText, style = MeroType.Meta)
                    MeroTextButton("Обновить", onRetry, MeroColors.Event)
                }
            }
            if (updating) LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp), color = MeroColors.Event)
            else MeroDividerLine()
            LazyColumn(Modifier.fillMaxSize(), state = list,
                contentPadding = PaddingValues(bottom = if (full) 86.dp else 12.dp)) {
                if (events.isEmpty() && !updating) item {
                    Column(Modifier.fillMaxWidth().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(when {
                            activeOrder == FeedOrder.Live -> "Сейчас нет подходящих событий"
                            filtered.isEmpty() -> "События не найдены. Проверьте фильтры."
                            else -> "В этой области нет событий"
                        }, color = MeroColors.SecondaryText, style = MeroType.Body)
                        if (!all && filtered.isNotEmpty()) MeroTextButton("Все события", { changeFeed(true, FeedOrder.Time) }, MeroColors.Event)
                    }
                }
                items(events, key = { it.id }) { event ->
                    FeedRow(event, location, now, event.id in favoriteIds, { onSelect(event) }, { onFavorite(event) })
                    MeroDividerLine()
                }
            }
        }
        if (full) Button(
            onClick = { setLevel(PanelLevel.Pill) },
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp).height(48.dp),
            colors = ButtonDefaults.buttonColors(containerColor = MeroColors.Event, contentColor = MeroColors.OnEvent),
        ) {
            Icon(painterResource(R.drawable.ic_map), null, Modifier.size(19.dp))
            Text("На карту", Modifier.padding(start = 8.dp), style = MeroType.ListTitle)
        }
    }
}

@Composable
private fun FeedRow(event: Event, location: UserLocation?, now: Instant, saved: Boolean, open: () -> Unit, save: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = open).padding(start = 16.dp, end = 4.dp, top = 13.dp, bottom = 13.dp),
        verticalAlignment = Alignment.CenterVertically) {
        EventArtwork(event, Modifier.size(72.dp).clip(RoundedCornerShape(15.dp)), 30.dp)
        Column(Modifier.weight(1f).padding(start = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(event.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MeroType.ListTitle, color = MeroColors.Text)
            val live = event.happeningAt(now)
            val time = if (live) "Идёт до ${eventEnding(event, now)}" else eventDateTime(event)
            Text(time + (location?.let { " · " + distanceText(event, it) } ?: ""),
                color = if (live) MeroColors.Success else MeroColors.SecondaryText, style = MeroType.Meta, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (event.isFree || event.price != null) Text(eventPriceDetails(event), color = MeroColors.Event, style = MeroType.Meta)
            else Text(event.address ?: event.city, color = MeroColors.SecondaryText, style = MeroType.Meta,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        IconButton(onClick = save) {
            Icon(painterResource(if (saved) R.drawable.ic_saved else R.drawable.ic_favorite),
                if (saved) "Удалить из избранного" else "В избранное", Modifier.size(22.dp),
                tint = if (saved) MeroColors.Event else MeroColors.SecondaryText)
        }
    }
}

internal fun byNextStart(events: List<Event>, now: Instant): List<Event> {
    val (upcoming, started) = events.partition { it.starts?.isAfter(now) == true }
    return upcoming.sortedBy { it.starts } + started.sortedBy { it.ends }
}
