package app.mero.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.mero.api.ApiException
import app.mero.model.Event
import app.mero.model.NewEvent
import app.mero.model.User
import app.mero.ui.theme.MeroColors
import app.mero.ui.theme.MeroType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.time.*
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle

internal val adminRoles = setOf("moderator", "admin", "superAdmin")
private val moscow = ZoneId.of("Europe/Moscow")
private val dateFormat = DateTimeFormatter.ofPattern("dd.MM.uuuu HH:mm").withResolverStyle(ResolverStyle.STRICT)
private data class Decision(val title: String, val label: String, val apply: suspend () -> Unit)

@Composable
internal fun AdminScreen(vm: MeroViewModel, state: MeroUiState, back: () -> Unit, modifier: Modifier) {
    val me = state.user ?: return
    if (me.role !in adminRoles) return
    val canManageUsers = me.role != "moderator"
    var showReports by rememberSaveable(me.id) { mutableStateOf(false) }
    if (showReports) {
        ReportInbox(vm, modifier) { showReports = false }
        return
    }
    var usersTab by rememberSaveable(me.id, me.role) { mutableStateOf(false) }
    var query by remember(usersTab) { mutableStateOf("") }
    var users by remember { mutableStateOf(emptyList<User>()) }
    var events by remember { mutableStateOf(emptyList<Event>()) }
    var decision by remember { mutableStateOf<Decision?>(null) }
    var creating by rememberSaveable { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    suspend fun perform(action: suspend () -> Unit) {
        loading = true
        error = null
        try {
            action()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = (e as? ApiException)?.message ?: "Не удалось связаться с сервером"
        } finally {
            loading = false
        }
    }
    LaunchedEffect(usersTab, reload, me.id) {
        users = emptyList()
        events = emptyList()
        perform {
            if (usersTab && canManageUsers) users = vm.adminUsers() else events = vm.adminEvents()
        }
    }
    Column(modifier.fillMaxSize().padding(horizontal = 16.dp).statusBarsPadding().imePadding()) {
        ScreenHeader("Управление", back)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(false, { showReports = true }, { Text("Жалобы") }, enabled = !loading)
            FilterChip(!usersTab, { usersTab = false }, { Text("События") }, enabled = !loading)
            if (canManageUsers) FilterChip(usersTab, { usersTab = true }, { Text("Пользователи") }, enabled = !loading)
        }
        OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true,
            placeholder = { Text(if (usersTab) "Имя или телефон" else "Название или город") })
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            if (!usersTab) TextButton({ creating = true }, enabled = !loading) { Text("+ Создать событие", color = MeroColors.Event) }
            TextButton({ reload++ }, enabled = !loading) { Text("Обновить") }
        }
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth(), color = MeroColors.Event)
        error?.let { Text(it, color = MeroColors.Danger) }
        val q = query.trim()
        val people = users.filter { "${it.firstName} ${it.lastName} ${it.phone}".contains(q, true) }
        val matches = events.filter { "${it.title} ${it.city}".contains(q, true) }
        if (!loading && error == null && (if (usersTab) people.isEmpty() else matches.isEmpty())) {
            Text(if (usersTab || q.isNotEmpty()) "Ничего не найдено" else "В Mero пока нет своих событий. События Timepad управляются на стороне организатора.",
                color = MeroColors.SecondaryText, style = MeroType.Body)
        }
        key(usersTab, query) {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (usersTab && canManageUsers) items(people, key = { it.id }) { person ->
                    val allowed = person.id != me.id && person.isActive &&
                        (me.role == "superAdmin" || person.role in setOf("user", "moderator"))
                    val name = "${person.firstName} ${person.lastName}".trim()
                    val label = if (person.isBanned) "Разблокировать" else "Заблокировать"
                    AdminRow(name, "${roleTitle(person.role)} · ${person.phone.takeLast(4)}" +
                        if (person.isBanned) " · Заблокирован" else "", if (allowed) label else null, !loading) {
                        decision = Decision("$label аккаунт $name?", label) {
                            val changed = vm.setBanned(person.id, !person.isBanned)
                            users = users.map { if (it.id == changed.id) changed else it }
                        }
                    }
                } else items(matches, key = { it.id }) { event ->
                    val hidden = event.moderationStatus == "rejected"
                    val label = if (hidden) "Восстановить" else "Скрыть"
                    AdminRow(event.title, event.city + " · " + (event.starts?.atZone(moscow)?.format(dateFormat) ?: event.startAt) +
                        " МСК" + if (hidden) " · Скрыто" else "", label, !loading) {
                        decision = Decision("$label «${event.title}»?", label) {
                            val changed = vm.moderateEvent(event.id, if (hidden) "approved" else "rejected")
                            events = events.map { if (it.id == changed.id) changed else it }
                        }
                    }
                }
            }
        }
    }
    decision?.let { task ->
        AlertDialog(onDismissRequest = { decision = null }, title = { Text(task.title) },
            confirmButton = { TextButton({ decision = null; scope.launch { perform(task.apply) } }) { Text(task.label) } },
            dismissButton = { TextButton({ decision = null }) { Text("Отмена") } })
    }
    if (creating) EventForm(loading, error, { creating = false; error = null }) { draft ->
        scope.launch {
            perform {
                events = listOf(vm.publish(draft)) + events
                query = ""
                creating = false
            }
        }
    }
}

@Composable
private fun AdminRow(title: String, info: String, action: String?, enabled: Boolean, click: () -> Unit) {
    Surface(Modifier.fillMaxWidth(), color = MeroColors.Surface, shape = MaterialTheme.shapes.medium) {
        Column(Modifier.padding(14.dp)) {
            Text(title, style = MeroType.ListTitle, color = MeroColors.Text)
            Text(info, style = MeroType.Meta, color = MeroColors.SecondaryText)
            if (action != null) TextButton(click, enabled = enabled) { Text(action, color = MeroColors.Event) }
        }
    }
}

@Composable
private fun EventForm(busy: Boolean, error: String?, close: () -> Unit, publish: (NewEvent) -> Unit) {
    var title by rememberSaveable { mutableStateOf("") }
    var description by rememberSaveable { mutableStateOf("") }
    var city by rememberSaveable { mutableStateOf("Москва") }
    var address by rememberSaveable { mutableStateOf("") }
    var date by rememberSaveable { mutableStateOf("") }
    var lat by rememberSaveable { mutableStateOf("") }
    var lon by rememberSaveable { mutableStateOf("") }
    var cost by rememberSaveable { mutableStateOf("0") }
    var problem by remember { mutableStateOf<String?>(null) }
    AlertDialog(onDismissRequest = { if (!busy) close() }, title = { Text("Новое событие") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(title, { title = it }, label = { Text("Название") })
                OutlinedTextField(description, { description = it }, label = { Text("Описание") })
                OutlinedTextField(city, { city = it }, label = { Text("Город") })
                OutlinedTextField(address, { address = it }, label = { Text("Адрес") })
                OutlinedTextField(date, { date = it }, label = { Text("ДД.ММ.ГГГГ ЧЧ:ММ (МСК)") })
                OutlinedTextField(lat, { lat = it }, label = { Text("Широта") })
                OutlinedTextField(lon, { lon = it }, label = { Text("Долгота") })
                OutlinedTextField(cost, { cost = it }, label = { Text("Цена в ₽, 0 — бесплатно") })
                (problem ?: error)?.let { Text(it, color = MeroColors.Danger) }
            }
        },
        confirmButton = {
            TextButton(enabled = !busy, onClick = {
                fun String.number() = trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() }
                val x = lat.number()
                val y = lon.number()
                val price = cost.number()
                val start = runCatching { LocalDateTime.parse(date.trim(), dateFormat).atZone(moscow).toInstant() }.getOrNull()
                problem = when {
                    title.isBlank() || address.isBlank() || city.isBlank() -> "Укажи название, город и адрес"
                    start == null || start <= Instant.now() -> "Укажи дату и время в будущем"
                    x == null || y == null || x !in -90.0..90.0 || y !in -180.0..180.0 -> "Проверь координаты"
                    price == null || price < 0 -> "Проверь цену"
                    else -> {
                        publish(NewEvent(title.trim(), description.trim(), city.trim(), address.trim(), x, y,
                            start.toString(), price == 0.0, price))
                        null
                    }
                }
            }) { Text("Опубликовать") }
        }, dismissButton = { TextButton(close, enabled = !busy) { Text("Отмена") } })
}
