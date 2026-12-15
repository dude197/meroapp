package app.mero.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.mero.api.MeroApi
import app.mero.data.SessionStore
import app.mero.model.AppNotification
import app.mero.model.Event
import app.mero.model.Message
import app.mero.model.User
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class UserLocation(val lat: Double, val lng: Double)

data class MeroUiState(
    val user: User? = null,
    val token: String? = null,
    val events: List<Event> = emptyList(),
    val selectedEvent: Event? = null,
    val joinedEventIds: Set<String> = emptySet(),
    val favoriteEventIds: Set<String> = emptySet(),
    val notifications: List<AppNotification> = emptyList(),
    val messages: List<Message> = emptyList(),
    val activeChatEventId: String? = null,
    val userLocation: UserLocation? = null,
    val loading: Boolean = false,
    val chatLoading: Boolean = false,
    val error: String? = null,
)

class MeroViewModel(application: Application) : AndroidViewModel(application) {
    private val api = MeroApi()
    private val store = SessionStore(application)
    private val _state = MutableStateFlow(MeroUiState())
    val state: StateFlow<MeroUiState> = _state.asStateFlow()

    init {
        val token = store.token()
        val user = store.user()
        _state.value = _state.value.copy(token = token, user = user)
        if (token != null && user != null) refreshEvents()
    }

    fun login(phone: String, password: String) = launchAuth {
        api.login(phone.trim(), password)
    }

    fun register(
        phone: String,
        password: String,
        firstName: String,
        lastName: String,
        city: String,
        age: Int?,
    ) = launchAuth {
        api.register(phone.trim(), password, firstName.trim(), lastName.trim(), city.trim(), age)
    }

    private fun launchAuth(call: suspend () -> app.mero.model.AuthResponse) {
        viewModelScope.launch {
            _state.value = _state.value.copy(loading = true, error = null)
            runCatching { call() }
                .onSuccess { response ->
                    store.save(response.token, response.user)
                    _state.value = _state.value.copy(
                        token = response.token,
                        user = response.user,
                        loading = false,
                    )
                    refreshEvents()
                    refreshNotifications()
                }
                .onFailure { _state.value = _state.value.copy(loading = false, error = it.message) }
        }
    }

    fun refreshEvents() {
        val token = _state.value.token ?: return
        viewModelScope.launch {
            _state.value = _state.value.copy(loading = true, error = null)
            runCatching {
                val localEvents = api.events(token)
                val externalEvents = runCatching { api.timepadEvents(token) }.getOrDefault(emptyList())
                val events = localEvents + externalEvents
                val joined = api.myEvents(token).mapTo(mutableSetOf()) { it.id }
                val favorites = api.favorites(token).mapTo(mutableSetOf()) { it.id }
                Triple(events, joined, favorites)
            }.onSuccess { (events, joined, favorites) ->
                _state.value = _state.value.copy(
                    events = events,
                    joinedEventIds = joined,
                    favoriteEventIds = favorites,
                    loading = false,
                )
            }.onFailure {
                _state.value = _state.value.copy(loading = false, error = it.message)
            }
        }
    }

    fun refreshNotifications() {
        val token = _state.value.token ?: return
        viewModelScope.launch {
            runCatching { api.notifications(token) }
                .onSuccess { _state.value = _state.value.copy(notifications = it) }
                .onFailure { _state.value = _state.value.copy(error = it.message) }
        }
    }

    fun selectEvent(event: Event?) {
        _state.value = _state.value.copy(selectedEvent = event)
    }

    fun toggleParticipation(event: Event) {
        if (event.id.startsWith("tp_")) {
            _state.value = _state.value.copy(error = "Внешнее событие доступно только для просмотра")
            return
        }
        if (_state.value.joinedEventIds.contains(event.id)) leave(event) else join(event)
    }

    private fun join(event: Event) {
        val token = _state.value.token ?: return
        viewModelScope.launch {
            _state.value = _state.value.copy(loading = true, error = null)
            runCatching { api.join(event.id, token) }
                .onSuccess { updated ->
                    val events = _state.value.events.map { if (it.id == updated.id) updated else it }
                    _state.value = _state.value.copy(
                        events = events,
                        selectedEvent = updated,
                        joinedEventIds = _state.value.joinedEventIds + updated.id,
                        loading = false,
                    )
                }
                .onFailure { _state.value = _state.value.copy(loading = false, error = it.message) }
        }
    }

    private fun leave(event: Event) {
        val token = _state.value.token ?: return
        viewModelScope.launch {
            _state.value = _state.value.copy(loading = true, error = null)
            runCatching { api.leave(event.id, token) }
                .onSuccess {
                    _state.value = _state.value.copy(
                        joinedEventIds = _state.value.joinedEventIds - event.id,
                        activeChatEventId = null,
                        loading = false,
                    )
                    refreshEvents()
                }
                .onFailure { _state.value = _state.value.copy(loading = false, error = it.message) }
        }
    }

    fun toggleFavorite(event: Event) {
        val token = _state.value.token ?: return
        if (event.id.startsWith("tp_")) {
            _state.value = _state.value.copy(error = "Внешнее событие нельзя сохранить в избранное")
            return
        }
        val favorite = _state.value.favoriteEventIds.contains(event.id)
        viewModelScope.launch {
            runCatching {
                if (favorite) api.removeFavorite(event.id, token) else api.addFavorite(event.id, token)
            }.onSuccess { response ->
                val ids = _state.value.favoriteEventIds
                _state.value = _state.value.copy(
                    favoriteEventIds = if (response.isFavorite) ids + event.id else ids - event.id,
                )
            }.onFailure { _state.value = _state.value.copy(error = it.message) }
        }
    }

    fun openChat(event: Event) {
        val token = _state.value.token ?: return
        _state.value = _state.value.copy(
            selectedEvent = null,
            activeChatEventId = event.id,
            messages = emptyList(),
            chatLoading = true,
            error = null,
        )
        viewModelScope.launch {
            runCatching { api.eventMessages(event.id, token) }
                .onSuccess { _state.value = _state.value.copy(messages = it, chatLoading = false) }
                .onFailure {
                    _state.value = _state.value.copy(chatLoading = false, error = it.message)
                }
        }
    }

    fun sendMessage(text: String) {
        val token = _state.value.token ?: return
        val eventId = _state.value.activeChatEventId ?: return
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            runCatching { api.sendEventMessage(eventId, trimmed, token) }
                .onSuccess { _state.value = _state.value.copy(messages = _state.value.messages + it) }
                .onFailure { _state.value = _state.value.copy(error = it.message) }
        }
    }

    fun closeChat() {
        _state.value = _state.value.copy(activeChatEventId = null, messages = emptyList())
    }

    fun markNotificationRead(notification: AppNotification) {
        val token = _state.value.token ?: return
        if (notification.isRead) return
        viewModelScope.launch {
            runCatching { api.markNotificationRead(notification.id, token) }
                .onSuccess {
                    _state.value = _state.value.copy(
                        notifications = _state.value.notifications.map {
                            if (it.id == notification.id) it.copy(isRead = true) else it
                        },
                    )
                }
                .onFailure { _state.value = _state.value.copy(error = it.message) }
        }
    }

    fun updateLocation(lat: Double, lng: Double) {
        val current = _state.value.userLocation
        if (current != null && kotlin.math.abs(current.lat - lat) <= 0.0001 && kotlin.math.abs(current.lng - lng) <= 0.0001) return
        _state.value = _state.value.copy(userLocation = UserLocation(lat, lng))
    }

    fun clearError() {
        _state.value = _state.value.copy(error = null)
    }

    fun logout() {
        viewModelScope.launch {
            _state.value.token?.let { runCatching { api.logout(it) } }
            store.clear()
            _state.value = MeroUiState()
        }
    }

    override fun onCleared() {
        api.close()
        super.onCleared()
    }
}
