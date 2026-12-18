package app.mero.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import app.mero.R
import app.mero.model.Event
import app.mero.ui.map.distanceMeters
import app.mero.ui.theme.MeroColors
import app.mero.ui.theme.MeroType
import java.time.Instant

internal data class EventFilters(
    val query: String = "",
    val categories: Set<String> = emptySet(),
    val date: String = "Все",
    val free: Boolean = false,
    val radius: Int? = null,
) : java.io.Serializable {
    val count get() = listOf(query.isNotBlank(), categories.isNotEmpty(), date != "Все", free, radius != null).count { it }

    fun applyTo(events: List<Event>, location: UserLocation?, now: Instant = Instant.now()): List<Event> =
        events.filter { event ->
            (query.isBlank() || listOf(event.title, event.city, event.tag, event.address.orEmpty()).any {
                it.contains(query.trim(), ignoreCase = true)
            }) && (categories.isEmpty() || categoryOf(event) in categories) &&
                (!free || event.isFree) &&
                (if (date == "Сейчас") event.happeningAt(now) else matchesDateFilter(event, date)) &&
                (radius == null || (location != null &&
                    distanceMeters(location.lat, location.lng, event.lat, event.lng) <= radius * 1000))
        }
}

private fun Event.happeningAt(now: Instant): Boolean = runCatching {
    status == "active" && !Instant.parse(startAt).isAfter(now) && endAt != null && Instant.parse(endAt).isAfter(now)
}.getOrDefault(false)

internal val categoryIcons = linkedMapOf(
    "Концерты" to R.drawable.ic_concert, "Выставки" to R.drawable.ic_art,
    "Лекции" to R.drawable.ic_study, "Экскурсии" to R.drawable.ic_nature,
    "Спорт" to R.drawable.ic_sport, "Еда" to R.drawable.ic_food,
    "Вечеринки" to R.drawable.ic_party, "Дети" to R.drawable.ic_kids,
    "Кино" to R.drawable.ic_cinema, "Нетворкинг" to R.drawable.ic_people,
    "Игры" to R.drawable.ic_games, "Другое" to R.drawable.ic_event,
)

internal fun categoryOf(event: Event): String {
    val text = (if (event.tag == "Событие") event.title else event.tag).lowercase()
    return when {
        "концерт" in text || "музык" in text -> "Концерты"
        "выстав" in text || "искус" in text -> "Выставки"
        "лекц" in text || "учёб" in text || "образов" in text -> "Лекции"
        "экскурс" in text || "прогул" in text -> "Экскурсии"
        "спорт" in text -> "Спорт"
        "еда" == text || "кулинар" in text -> "Еда"
        "вечерин" in text -> "Вечеринки"
        "детск" in text || "дети" in text || "детей" in text -> "Дети"
        "кино" in text -> "Кино"
        "нетворк" in text -> "Нетворкинг"
        "игр" in text || "квест" in text -> "Игры"
        else -> "Другое"
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun EventFilterSheet(
    events: List<Event>,
    location: UserLocation?,
    initial: EventFilters,
    onClose: () -> Unit,
    onApply: (EventFilters) -> Unit,
) {
    var draft by rememberSaveable { mutableStateOf(initial) }
    val total = remember(events, location, draft) { draft.applyTo(events, location).size }
    ModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MeroColors.Background,
        dragHandle = null,
    ) {
        DarkSheetSystemBars()
        Column(Modifier.fillMaxHeight(0.96f).padding(horizontal = 20.dp).imePadding()) {
            Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Фильтры", style = MeroType.ScreenTitle, modifier = Modifier.weight(1f))
                IconButton(onClick = onClose) {
                    Icon(painterResource(R.drawable.ic_close), "Закрыть без изменений", tint = MeroColors.SecondaryText)
                }
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                MeroTextField(draft.query, { draft = draft.copy(query = it) }, "Поиск событий", Modifier.fillMaxWidth(), R.drawable.ic_search)
                Text("Когда", style = MeroType.PanelTitle, modifier = Modifier.padding(top = 16.dp, bottom = 6.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("Все", "Сейчас", "Сегодня", "Завтра", "Выходные").forEach { date ->
                        MeroChip(date, draft.date == date, { draft = draft.copy(date = date) })
                    }
                }
                Text("Категории", style = MeroType.PanelTitle, modifier = Modifier.padding(top = 12.dp, bottom = 6.dp))
                categoryIcons.keys.chunked(2).forEach { pair ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        pair.forEach { label ->
                            val chosen = label in draft.categories
                            Row(
                                Modifier.weight(1f).heightIn(min = 46.dp).clip(RoundedCornerShape(12.dp))
                                    .background(if (chosen) MeroColors.Event.copy(alpha = 0.15f) else Color.Transparent)
                                    .toggleable(chosen) { checked ->
                                        draft = draft.copy(categories = if (checked) draft.categories + label else draft.categories - label)
                                    }.padding(horizontal = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(painterResource(categoryIcons.getValue(label)), null, Modifier.size(21.dp), tint = MeroColors.Event)
                                Text(label, style = MeroType.ListTitle, color = if (chosen) MeroColors.Event else MeroColors.Text)
                            }
                        }
                    }
                }
                MeroDividerLine()
                Row(Modifier.fillMaxWidth().toggleable(draft.free) { draft = draft.copy(free = it) }.heightIn(min = 52.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(draft.free, null)
                    Spacer(Modifier.width(12.dp))
                    Text("Только бесплатные", style = MeroType.ListTitle)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (location == null) "Для радиуса нужна геолокация" else "Расстояние · " + (draft.radius?.let { "$it км" } ?: "любое"),
                        Modifier.weight(1f), style = MeroType.ListTitle, color = if (location == null) MeroColors.SecondaryText else MeroColors.Text)
                    Switch(draft.radius != null, { draft = draft.copy(radius = if (it) 5 else null) }, enabled = location != null)
                }
                Slider((draft.radius ?: 5).toFloat(), { draft = draft.copy(radius = Math.round(it)) },
                    enabled = location != null, valueRange = 1f..20f)
            }
            MeroPrimaryButton("Показать ${eventCountLabel(total)}", { onApply(draft) }, Modifier.fillMaxWidth().padding(top = 10.dp))
            Box(Modifier.align(Alignment.CenterHorizontally)) {
                MeroTextButton("Сбросить", { draft = EventFilters() }, MeroColors.SecondaryText)
            }
        }
    }
}
