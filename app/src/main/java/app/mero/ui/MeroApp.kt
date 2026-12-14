package app.mero.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.mero.model.Event
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
fun MeroApp(viewModel: MeroViewModel = viewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    if (state.user == null) {
        LoginScreen(viewModel, state)
    } else {
        MainContent(viewModel, state)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MainContent(viewModel: MeroViewModel, state: MeroUiState) {
    var tab by remember { mutableIntStateOf(0) }
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(state.error) {
        state.error?.let {
            snackbar.showSnackbar(it)
            viewModel.clearError()
        }
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Mero") },
                actions = { TextButton(onClick = viewModel::refreshEvents) { Text("Обновить") } },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(tab == 0, { tab = 0 }, icon = { Text("M") }, label = { Text("Карта") })
                NavigationBarItem(tab == 1, { tab = 1 }, icon = { Text("=") }, label = { Text("События") })
                NavigationBarItem(tab == 2, { tab = 2 }, icon = { Text("П") }, label = { Text("Профиль") })
            }
        },
    ) { padding ->
        when (tab) {
            0 -> MapScreen(state.events, viewModel::selectEvent, Modifier.padding(padding))
            1 -> EventListScreen(state.events, viewModel::selectEvent, Modifier.padding(padding))
            else -> ProfileScreen(viewModel, state, Modifier.padding(padding))
        }
    }
    state.selectedEvent?.let { event ->
        ModalBottomSheet(onDismissRequest = { viewModel.selectEvent(null) }) {
            EventDetails(event, state, viewModel)
        }
    }
}

@Composable
private fun EventListScreen(
    events: List<Event>,
    onSelect: (Event) -> Unit,
    modifier: Modifier = Modifier,
) {
    var filter by remember { mutableIntStateOf(0) }
    val filtered = when (filter) {
        1 -> events.filter { it.isHot }
        2 -> events.filter { it.isFree }
        else -> events
    }
    Column(modifier.fillMaxSize()) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(horizontal = 16.dp)) {
            FilterChip(filter == 0, { filter = 0 }, label = { Text("Все") })
            FilterChip(filter == 1, { filter = 1 }, label = { Text("Горячие") })
            FilterChip(filter == 2, { filter = 2 }, label = { Text("Бесплатно") })
        }
        if (filtered.isEmpty()) {
            Text("Событий не найдено", modifier = Modifier.padding(16.dp))
        }
        LazyColumn {
            items(filtered, key = { it.id }) { event ->
                EventRow(event, onSelect)
                HorizontalDivider(color = MaterialTheme.colorScheme.outline)
            }
        }
    }
}

@Composable
private fun EventRow(event: Event, onSelect: (Event) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onSelect(event) }
            .padding(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(eventTime(event), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
        Column(modifier = Modifier.weight(1f)) {
            Text(event.title, style = MaterialTheme.typography.titleLarge)
            Text("${event.city} · ${event.tag}", color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("${event.currentParticipants} участников", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(if (event.isFree) "0 ₽" else "${event.price?.toInt() ?: 0} ₽")
    }
}

@Composable
private fun EventDetails(event: Event, state: MeroUiState, viewModel: MeroViewModel) {
    val joined = state.joinedEventIds.contains(event.id)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(event.title, style = MaterialTheme.typography.headlineLarge)
        Text("${eventTime(event)} · ${event.tag}", color = MaterialTheme.colorScheme.primary)
        Text(event.address ?: event.city)
        event.description?.let { Text(it) }
        Text("${event.currentParticipants} участников")
        if (event.id.startsWith("tp_")) {
            Text("Внешнее событие доступно только для просмотра")
        } else if (joined) {
            Button(onClick = { viewModel.leave(event) }, modifier = Modifier.fillMaxWidth()) {
                Text("Отменить запись")
            }
        } else {
            Button(onClick = { viewModel.join(event) }, enabled = !state.loading, modifier = Modifier.fillMaxWidth()) {
                Text("Пойду")
            }
        }
    }
}

@Composable
private fun ProfileScreen(viewModel: MeroViewModel, state: MeroUiState, modifier: Modifier = Modifier) {
    val user = state.user ?: return
    Column(modifier = modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("${user.firstName} ${user.lastName}".trim(), style = MaterialTheme.typography.headlineLarge)
        Text(user.phone)
        Text("Роль: ${user.role}", color = MaterialTheme.colorScheme.primary)
        Text("Событий: ${user.meetings} · Рейтинг: ${user.rating}")
        Button(onClick = viewModel::logout, modifier = Modifier.fillMaxWidth()) { Text("Выйти") }
    }
}

private fun eventTime(event: Event): String = runCatching {
    Instant.parse(event.startAt).atZone(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofPattern("dd.MM HH:mm"))
}.getOrElse { event.startAt }
