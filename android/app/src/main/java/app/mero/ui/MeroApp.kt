package app.mero.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.mero.R
import app.mero.ui.theme.MeroColors
import kotlinx.coroutines.delay

private enum class ProfileDestination { NONE, MY_EVENTS, NOTIFICATIONS, SETTINGS }

@Composable
fun MeroApp(viewModel: MeroViewModel = viewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var showSplash by rememberSaveable { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        delay(350)
        showSplash = false
    }
    when {
        showSplash -> MeroSplashScreen()
        state.user == null -> AuthContent(viewModel, state)
        else -> MainContent(viewModel, state)
    }
}

@Composable
private fun AuthContent(viewModel: MeroViewModel, state: MeroUiState) {
    var showRegistration by rememberSaveable { mutableStateOf(false) }

    var openLogin by rememberSaveable { mutableStateOf(false) }
    if (showRegistration) {
        RegistrationScreen(
            viewModel = viewModel,
            state = state,
            onLogin = {
                viewModel.clearError()
                openLogin = true
                showRegistration = false
            },
            onBack = {
                viewModel.clearError()
                showRegistration = false
            },
        )
    } else {
        LoginScreen(
            viewModel = viewModel,
            state = state,
            initialLogin = openLogin,
            onCreateAccount = {
                openLogin = false
                viewModel.clearError()
                showRegistration = true
            },
        )
    }
}

@Composable
private fun MeroSplashScreen() {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MeroColors.Background)
            .safeDrawingPadding()
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        MeroWordmark()
    }
}

@Composable
private fun MainContent(viewModel: MeroViewModel, state: MeroUiState) {
    var tab by rememberSaveable { mutableStateOf(MeroTab.MAP) }
    var profileDestination by rememberSaveable { mutableStateOf(ProfileDestination.NONE) }
    val snackbar = remember { SnackbarHostState() }
    val activity = LocalContext.current as FragmentActivity
    val activeChat = (state.events + state.joinedEvents).firstOrNull { it.id == state.activeChatEventId }

    BackHandler(enabled = activeChat != null || profileDestination != ProfileDestination.NONE) {
        if (activeChat != null) viewModel.closeChat() else profileDestination = ProfileDestination.NONE
    }

    LaunchedEffect(state.error) {
        state.error?.let {
            if (state.selectedEvent == null) {
                snackbar.showSnackbar(it)
                viewModel.clearError()
            }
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
            activeChat != null -> EventChatScreen(activeChat, state, viewModel, Modifier.padding(padding))
            profileDestination == ProfileDestination.MY_EVENTS -> EventListScreen(
                title = "Мои события",
                events = state.joinedEvents,
                emptyText = "Отметьтесь участником события на карте.",
                onSelect = viewModel::selectEvent,
                modifier = Modifier.padding(padding),
                location = state.userLocation,
                onBack = { profileDestination = ProfileDestination.NONE },
            )
            profileDestination == ProfileDestination.NOTIFICATIONS -> NotificationsScreen(
                notifications = state.notifications,
                onRead = viewModel::markNotificationRead,
                onBack = { profileDestination = ProfileDestination.NONE },
                modifier = Modifier.padding(padding),
            )
            profileDestination == ProfileDestination.SETTINGS -> SettingsScreen(
                onBack = { profileDestination = ProfileDestination.NONE },
                onLogout = viewModel::logout,
                locationEnabled = state.locationEnabled,
                onLocationEnabledChange = viewModel::setLocationEnabled,
                modifier = Modifier.padding(padding),
            )
            tab == MeroTab.MAP -> MapScreen(
                city = state.user?.city,
                updating = state.loadingEvents || state.loadingTimepad,
                loadFailed = state.eventsFailed,
                events = state.events,
                location = state.userLocation,
                locationEnabled = state.locationEnabled,
                onSelect = viewModel::selectEvent,
                onLocationChange = viewModel::updateLocation,
                onLocationEnabledChange = viewModel::setLocationEnabled,
                onRetry = viewModel::refreshEvents,
                modifier = Modifier.padding(bottom = padding.calculateBottomPadding()),
            )
            tab == MeroTab.FAVORITES -> EventListScreen(
                title = "Избранное",
                events = state.favoriteEvents,
                emptyText = "Сохраняйте события, чтобы не потерять.",
                onSelect = viewModel::selectEvent,
                modifier = Modifier.padding(padding),
                location = state.userLocation,
            )
            tab == MeroTab.CHATS -> ChatListScreen(
                events = state.joinedEvents,
                onOpen = viewModel::openChat,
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
