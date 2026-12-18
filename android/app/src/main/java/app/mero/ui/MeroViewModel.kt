package app.mero.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.mero.api.ApiException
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
    val joinedEvents: List<Event> = emptyList(),
    val favoriteEvents: List<Event> = emptyList(),
    val joinedEventIds: Set<String> = emptySet(),
    val favoriteEventIds: Set<String> = emptySet(),
    val notifications: List<AppNotification> = emptyList(),
    val messages: List<Message> = emptyList(),
    val activeChatEventId: String? = null,
    val userLocation: UserLocation? = null,
    val locationEnabled: Boolean = true,
    val loading: Boolean = false,
    val chatLoading: Boolean = false,
    val sendingMessage: Boolean = false,
    val error: String? = null,
)

class MeroViewModel(application: Application) : AndroidViewModel(application) {
    private val api = MeroApi()
    private val store = SessionStore(application)
    private val _state = MutableStateFlow(MeroUiState())
    val state: StateFlow<MeroUiState> = _state.asStateFlow()
    private var sessionVersion = 0L
    private var chatVersion = 0L
    private var lastTimepadAttemptAt = 0L

    init {
        val token = store.token()
        val user = store.user()
        _state.value = _state.value.copy(token = token, user = user, locationEnabled = store.locationEnabled())
        if (token != null && user != null) refreshEvents()
    }

    fun login(phone: String, password: String) = launchAuth {
        api.login(phone.trim(), password)
    }

    suspend fun requestPasswordReset(phone: String) = api.requestPasswordReset(phone)

    suspend fun resetPassword(phone: String, code: String, password: String) =
        api.resetPassword(phone, code, password)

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
        val version = ++sessionVersion
        viewModelScope.launch {
            _state.value = _state.value.copy(loading = true, error = null)
            runCatching { call() }
                .onSuccess { response ->
                    if (version != sessionVersion) return@onSuccess
                    store.save(response.token, response.user)
                    _state.value = _state.value.copy(
                        token = response.token,
                        user = response.user,
                        loading = false,
                    )
                    refreshEvents()
                    refreshNotifications()
                }
                .onFailure {
                    if (version == sessionVersion) {
                        _state.value = _state.value.copy(loading = false, error = it.message)
                    }
                }
        }
    }

    fun refreshEvents() {
        val token = _state.value.token ?: return
        val version = sessionVersion
        viewModelScope.launch {
            _state.value = _state.value.copy(loading = true, error = null)
            runCatching {
                val localEvents = api.events(token)
                val existingExternal = _state.value.events.filter { it.id.startsWith("tp_") }
                if (isCurrent(token, version)) {
                    _state.value = _state.value.copy(events = localEvents + existingExternal, loading = false)
                }
                val now = System.currentTimeMillis()
                val shouldFetchExternal = now - lastTimepadAttemptAt >= 30 * 60 * 1000L
                var externalWarning: String? = null
                val externalEvents = if (shouldFetchExternal) {
                    lastTimepadAttemptAt = now
                    runCatching { api.timepadEvents(token) }.getOrElse {
                        externalWarning = "Timepad временно недоступен. Показаны сохранённые события."
                        existingExternal
                    }
                } else {
                    existingExternal
                }
                val joinedEvents = api.myEvents(token)
                val favoriteEvents = api.favorites(token)
                RefreshResult(localEvents + externalEvents, joinedEvents, favoriteEvents, externalWarning)
            }.onSuccess { result ->
                if (!isCurrent(token, version)) return@onSuccess
                _state.value = _state.value.copy(
                    events = result.events,
                    joinedEvents = result.joinedEvents,
                    favoriteEvents = result.favoriteEvents,
                    joinedEventIds = result.joinedEvents.mapTo(mutableSetOf()) { it.id },
                    favoriteEventIds = result.favoriteEvents.mapTo(mutableSetOf()) { it.id },
                    loading = false,
                    error = result.warning,
                )
            }.onFailure { handleFailure(it, token, version) }
        }
    }

    fun refreshNotifications() {
        val token = _state.value.token ?: return
        val version = sessionVersion
        viewModelScope.launch {
            runCatching { api.notifications(token) }
                .onSuccess {
                    if (isCurrent(token, version)) _state.value = _state.value.copy(notifications = it)
                }
                .onFailure { handleFailure(it, token, version) }
        }
    }

    fun selectEvent(event: Event?) {
        _state.value = _state.value.copy(selectedEvent = event, error = null)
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
        val version = sessionVersion
        viewModelScope.launch {
            _state.value = _state.value.copy(loading = true, error = null)
            runCatching { api.join(event.id, token) }
                .onSuccess { updated ->
                    if (!isCurrent(token, version)) return@onSuccess
                    val events = _state.value.events.map { if (it.id == updated.id) updated else it }
                    val joinedEvents = _state.value.joinedEvents.filterNot { it.id == updated.id } + updated
                    _state.value = _state.value.copy(
                        events = events,
                        joinedEvents = joinedEvents,
                        selectedEvent = updated,
                        joinedEventIds = joinedEvents.mapTo(mutableSetOf()) { it.id },
                        loading = false,
                    )
                }
                .onFailure { handleFailure(it, token, version) }
        }
    }

    private fun leave(event: Event) {
        val token = _state.value.token ?: return
        val version = sessionVersion
        viewModelScope.launch {
            _state.value = _state.value.copy(loading = true, error = null)
            runCatching { api.leave(event.id, token) }
                .onSuccess {
                    if (!isCurrent(token, version)) return@onSuccess
                    val joinedEvents = _state.value.joinedEvents.filterNot { joined -> joined.id == event.id }
                    if (_state.value.activeChatEventId == event.id) closeChat()
                    _state.value = _state.value.copy(
                        joinedEvents = joinedEvents,
                        joinedEventIds = joinedEvents.mapTo(mutableSetOf()) { it.id },
                        loading = false,
                    )
                    refreshEvents()
                }
                .onFailure { handleFailure(it, token, version) }
        }
    }

    fun toggleFavorite(event: Event) {
        val token = _state.value.token ?: return
        val version = sessionVersion
        if (event.id.startsWith("tp_")) {
            _state.value = _state.value.copy(error = "Внешнее событие нельзя сохранить в избранное")
            return
        }
        val favorite = _state.value.favoriteEventIds.contains(event.id)
        viewModelScope.launch {
            runCatching {
                if (favorite) api.removeFavorite(event.id, token) else api.addFavorite(event.id, token)
            }.onSuccess { response ->
                if (!isCurrent(token, version)) return@onSuccess
                val favorites = if (response.isFavorite) {
                    _state.value.favoriteEvents.filterNot { it.id == event.id } + event
                } else {
                    _state.value.favoriteEvents.filterNot { it.id == event.id }
                }
                _state.value = _state.value.copy(
                    favoriteEvents = favorites,
                    favoriteEventIds = favorites.mapTo(mutableSetOf()) { it.id },
                )
            }.onFailure { handleFailure(it, token, version) }
        }
    }

    fun openChat(event: Event) {
        if (_state.value.token == null) return
        chatVersion++
        _state.value = _state.value.copy(
            selectedEvent = null,
            activeChatEventId = event.id,
            messages = emptyList(),
            chatLoading = true,
            sendingMessage = false,
            error = null,
        )
    }

    suspend fun refreshChat(eventId: String) {
        val token = _state.value.token ?: return
        val session = sessionVersion
        val request = chatVersion
        if (!isCurrentChat(token, session, request, eventId)) return
        val previous = _state.value.messages
        try {
            val messages = api.eventMessages(eventId, token)
            if (!isCurrentChat(token, session, request, eventId)) return
            // A send may have completed while the server was preparing this snapshot.
            val current = _state.value.messages
            val pending = if (current === previous) emptyList() else current.drop(previous.size)
            _state.value = _state.value.copy(
                messages = (messages + pending).distinctBy { it.id },
                chatLoading = false,
            )
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isCurrentChat(token, session, request, eventId)) return
            val initial = _state.value.chatLoading
            _state.value = _state.value.copy(chatLoading = false)
            if (initial || (e is ApiException && e.statusCode == 401)) handleFailure(e, token, session)
        }
    }

    fun sendMessage(text: String, onResult: (Boolean) -> Unit = {}) {
        val token = _state.value.token ?: return
        val eventId = _state.value.activeChatEventId ?: return
        val session = sessionVersion
        val request = chatVersion
        val trimmed = text.trim()
        if (trimmed.isEmpty() || _state.value.chatLoading || _state.value.sendingMessage) return
        _state.value = _state.value.copy(sendingMessage = true)
        viewModelScope.launch {
            runCatching { api.sendEventMessage(eventId, trimmed, token) }
                .onSuccess {
                    if (isCurrentChat(token, session, request, eventId)) {
                        _state.value = _state.value.copy(
                            messages = (_state.value.messages + it).distinctBy { message -> message.id },
                            sendingMessage = false,
                        )
                        onResult(true)
                    }
                }
                .onFailure {
                    if (isCurrentChat(token, session, request, eventId)) {
                        _state.value = _state.value.copy(sendingMessage = false)
                        handleFailure(it, token, session)
                        onResult(false)
                    }
                }
        }
    }

    fun closeChat() {
        chatVersion++
        _state.value = _state.value.copy(
            activeChatEventId = null,
            messages = emptyList(),
            chatLoading = false,
            sendingMessage = false,
        )
    }

    fun markNotificationRead(notification: AppNotification) {
        val token = _state.value.token ?: return
        val version = sessionVersion
        if (notification.isRead) return
        viewModelScope.launch {
            runCatching { api.markNotificationRead(notification.id, token) }
                .onSuccess {
                    if (!isCurrent(token, version)) return@onSuccess
                    _state.value = _state.value.copy(
                        notifications = _state.value.notifications.map {
                            if (it.id == notification.id) it.copy(isRead = true) else it
                        },
                    )
                }
                .onFailure { handleFailure(it, token, version) }
        }
    }

    fun updateLocation(lat: Double, lng: Double) {
        if (!_state.value.locationEnabled) return
        val current = _state.value.userLocation
        if (current != null && kotlin.math.abs(current.lat - lat) <= 0.0001 && kotlin.math.abs(current.lng - lng) <= 0.0001) return
        _state.value = _state.value.copy(userLocation = UserLocation(lat, lng))
    }

    fun setLocationEnabled(enabled: Boolean) {
        store.setLocationEnabled(enabled)
        _state.value = _state.value.copy(
            locationEnabled = enabled,
            userLocation = if (enabled) _state.value.userLocation else null,
        )
    }

    fun clearError() {
        _state.value = _state.value.copy(error = null)
    }

    fun logout() {
        val oldToken = _state.value.token
        sessionVersion++
        chatVersion++
        lastTimepadAttemptAt = 0L
        store.clear()
        _state.value = MeroUiState()
        viewModelScope.launch {
            oldToken?.let { runCatching { api.logout(it) } }
        }
    }

    private fun isCurrent(token: String, version: Long) =
        version == sessionVersion && _state.value.token == token

    private fun isCurrentChat(token: String, session: Long, request: Long, eventId: String) =
        isCurrent(token, session) && request == chatVersion && _state.value.activeChatEventId == eventId

    private fun handleFailure(error: Throwable, token: String, version: Long) {
        if (!isCurrent(token, version)) return
        if (error is ApiException && error.statusCode == 401) {
            sessionVersion++
            chatVersion++
            store.clear()
            _state.value = MeroUiState(error = "Сессия истекла. Войдите снова.")
        } else {
            _state.value = _state.value.copy(loading = false, error = error.message)
        }
    }

    override fun onCleared() {
        sessionVersion++
        chatVersion++
        api.close()
        super.onCleared()
    }

    private data class RefreshResult(
        val events: List<Event>,
        val joinedEvents: List<Event>,
        val favoriteEvents: List<Event>,
        val warning: String?,
    )
}
