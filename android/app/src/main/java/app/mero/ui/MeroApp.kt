package app.mero.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.mero.ui.theme.MeroColors

private enum class ProfileDestination { NONE, MY_EVENTS, NOTIFICATIONS, SETTINGS, ADMIN }

@Composable
fun MeroApp(viewModel: MeroViewModel = viewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    when {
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
private fun MainContent(viewModel: MeroViewModel, state: MeroUiState) {
    val prefs = androidx.compose.ui.platform.LocalContext.current.getSharedPreferences("mero_settings", android.content.Context.MODE_PRIVATE)
    var vectorEnabled by remember { mutableStateOf(prefs.getBoolean("vector_map", true)) }
    var tab by rememberSaveable { mutableStateOf(MeroTab.MAP) }
    var profileDestination by rememberSaveable { mutableStateOf(ProfileDestination.NONE) }
    var confirmLogout by rememberSaveable { mutableStateOf(false) }
    if (confirmLogout) {
        LogoutDialog(
            onStay = { confirmLogout = false },
            onLogout = {
                confirmLogout = false
                viewModel.logout()
            },
        )
    }
    val snackbar = remember { SnackbarHostState() }
    val screens = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    val selected = state.selectedEvent?.let { current ->
        state.events.firstOrNull { it.id == current.id } ?: current
    }
    val activeChat = (state.events + state.joinedEvents).firstOrNull { it.id == state.activeChatEventId }

    BackHandler(enabled = activeChat != null || selected != null || profileDestination != ProfileDestination.NONE) {
        when {
            activeChat != null -> viewModel.closeChat()
            selected != null -> viewModel.selectEvent(null)
            else -> profileDestination = ProfileDestination.NONE
        }
    }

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
            if (activeChat == null && selected == null && profileDestination == ProfileDestination.NONE) {
                MeroBottomBar(tab) {
                    tab = it
                    if (it == MeroTab.PROFILE) viewModel.refreshNotifications()
                }
            }
        },
    ) { padding ->
        when {
            activeChat != null -> EventChatScreen(activeChat, state, viewModel, Modifier.padding(padding))
            selected != null -> screens.SaveableStateProvider("detail-${selected.id}") {
                EventDetails(selected, state, viewModel, Modifier.padding(padding))
            }
            profileDestination == ProfileDestination.MY_EVENTS -> screens.SaveableStateProvider("joined") {
                EventListScreen(
                    title = "Мои события",
                    events = state.joinedEvents,
                    emptyText = "Отметьтесь участником события на карте.",
                    onSelect = viewModel::selectEvent,
                    modifier = Modifier.padding(padding),
                    location = state.userLocation,
                    onBack = { profileDestination = ProfileDestination.NONE },
                )
            }
            profileDestination == ProfileDestination.NOTIFICATIONS -> NotificationsScreen(
                notifications = state.notifications,
                onRead = viewModel::markNotificationRead,
                onBack = { profileDestination = ProfileDestination.NONE },
                modifier = Modifier.padding(padding),
            )
            profileDestination == ProfileDestination.ADMIN && state.user?.role in adminRoles -> AdminScreen(
                viewModel, state, { profileDestination = ProfileDestination.NONE }, Modifier.padding(padding)
            )
            profileDestination == ProfileDestination.SETTINGS -> SettingsScreen(
                viewModel = viewModel,
                vectorEnabled = vectorEnabled,
                onVectorEnabledChange = {
                    vectorEnabled = it
                    prefs.edit().putBoolean("vector_map", it).apply()
                },
                onBack = { profileDestination = ProfileDestination.NONE },
                onLogout = { confirmLogout = true },
                locationEnabled = state.locationEnabled,
                onLocationEnabledChange = viewModel::setLocationEnabled,
                modifier = Modifier.padding(padding),
            )
            tab == MeroTab.MAP -> screens.SaveableStateProvider("map") {
                MapScreen(
                    favoriteIds = state.favoriteEventIds,
                    onFavorite = viewModel::toggleFavorite,
                    vectorEnabled = vectorEnabled,
                    city = state.user?.city,
                    updating = state.loadingEvents || state.loadingTimepad,
                    loadFailed = state.eventsFailed,
                    timepadNotice = state.timepadNotice,
                    events = state.events,
                    location = state.userLocation,
                    locationEnabled = state.locationEnabled,
                    onSelect = viewModel::selectEvent,
                    onLocationChange = viewModel::updateLocation,
                    onLocationEnabledChange = viewModel::setLocationEnabled,
                    onRetry = viewModel::refreshEvents,
                    modifier = Modifier.padding(bottom = padding.calculateBottomPadding()),
                )
            }
            tab == MeroTab.FAVORITES -> screens.SaveableStateProvider("favorites") {
                EventListScreen(
                    title = "Избранное",
                    onRemove = viewModel::toggleFavorite,
                    events = state.favoriteEvents,
                    emptyText = "Сохраняйте события, чтобы не потерять.",
                    onSelect = viewModel::selectEvent,
                    modifier = Modifier.padding(padding),
                    location = state.userLocation,
                )
            }
            tab == MeroTab.CHATS -> screens.SaveableStateProvider("chats") {
                ChatListScreen(
                    previews = state.previews,
                    failed = state.previewsFailed,
                    userId = state.user?.id,
                    refresh = viewModel::refreshPreviews,
                    events = state.joinedEvents,
                    onOpen = viewModel::openChat,
                    modifier = Modifier.padding(padding),
                )
            }
            else -> ProfileScreen(
                state = state,
                onMap = { tab = MeroTab.MAP },
                onFavorites = { tab = MeroTab.FAVORITES },
                onChats = { tab = MeroTab.CHATS },
                onLogout = { confirmLogout = true },
                onAdmin = { profileDestination = ProfileDestination.ADMIN },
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

    var lastDetail by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(selected?.id) {
        if (lastDetail != selected?.id) lastDetail?.let { screens.removeState("detail-$it") }
        lastDetail = selected?.id
    }
    LaunchedEffect(state.activeChatEventId) {
        if (state.activeChatEventId != null && activeChat == null) viewModel.closeChat()
    }
}
