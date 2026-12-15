package app.mero.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.mero.ui.theme.MeroColors

private enum class ProfileDestination { NONE, MY_EVENTS, NOTIFICATIONS, SETTINGS }

@Composable
fun MeroApp(viewModel: MeroViewModel = viewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    if (state.user == null) LoginScreen(viewModel, state) else MainContent(viewModel, state)
}

@Composable
private fun MainContent(viewModel: MeroViewModel, state: MeroUiState) {
    var tab by remember { mutableStateOf(MeroTab.MAP) }
    var profileDestination by remember { mutableStateOf(ProfileDestination.NONE) }
    val snackbar = remember { SnackbarHostState() }
    val activity = LocalContext.current as FragmentActivity
    val activeChat = state.events.firstOrNull { it.id == state.activeChatEventId }

    LaunchedEffect(state.error) {
        state.error?.let {
            snackbar.showSnackbar(it)
            viewModel.clearError()
        }
    }

    Scaffold(
        containerColor = MeroColors.Background,
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            if (activeChat == null && profileDestination == ProfileDestination.NONE) {
                MeroBottomBar(tab) {
                    tab = it
                    if (it == MeroTab.PROFILE) viewModel.refreshNotifications()
                }
            }
        },
    ) { padding ->
        when {
            activeChat != null -> EventChatScreen(activeChat, state, viewModel)
            profileDestination == ProfileDestination.MY_EVENTS -> EventListScreen(
                title = "Мои события",
                events = state.events.filter { it.id in state.joinedEventIds },
                emptyText = "Отметьтесь участником события на карте.",
                onSelect = viewModel::selectEvent,
                modifier = Modifier.padding(padding),
                location = state.userLocation,
            )
            profileDestination == ProfileDestination.NOTIFICATIONS -> NotificationsScreen(
                notifications = state.notifications,
                onRead = viewModel::markNotificationRead,
                onBack = { profileDestination = ProfileDestination.NONE },
            )
            profileDestination == ProfileDestination.SETTINGS -> SettingsScreen(
                onBack = { profileDestination = ProfileDestination.NONE },
                onLogout = viewModel::logout,
            )
            tab == MeroTab.MAP -> MapScreen(
                events = state.events,
                location = state.userLocation,
                onSelect = viewModel::selectEvent,
                onLocationChange = viewModel::updateLocation,
                modifier = Modifier.padding(padding),
            )
            tab == MeroTab.FAVORITES -> EventListScreen(
                title = "Избранное",
                events = state.events.filter { it.id in state.favoriteEventIds },
                emptyText = "Сохраняйте события, чтобы не потерять.",
                onSelect = viewModel::selectEvent,
                modifier = Modifier.padding(padding),
                location = state.userLocation,
            )
            tab == MeroTab.CHATS -> EventListScreen(
                title = "Чаты",
                events = state.events.filter { it.id in state.joinedEventIds },
                emptyText = "Чат появится после записи на событие.",
                onSelect = viewModel::openChat,
                modifier = Modifier.padding(padding),
            )
            else -> ProfileScreen(
                state = state,
                onSettings = { profileDestination = ProfileDestination.SETTINGS },
                onNotifications = {
                    viewModel.refreshNotifications()
                    profileDestination = ProfileDestination.NOTIFICATIONS
                },
                onMyEvents = { profileDestination = ProfileDestination.MY_EVENTS },
                modifier = Modifier.padding(padding),
            )
        }
    }

    LaunchedEffect(state.selectedEvent?.id) {
        val eventId = state.selectedEvent?.id
        if (eventId == null) {
            EventBottomSheetDialogFragment.dismiss(activity)
        } else {
            EventBottomSheetDialogFragment.show(activity, eventId)
        }
    }

    LaunchedEffect(state.activeChatEventId) {
        if (state.activeChatEventId != null && activeChat == null) viewModel.closeChat()
    }
}
