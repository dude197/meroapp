package app.mero.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.mero.api.ApiException
import app.mero.api.MeroApi
import app.mero.data.SessionStore
import app.mero.data.TimepadCache
import app.mero.data.TimepadSnapshot
import app.mero.model.AppNotification
import app.mero.model.Event
import app.mero.model.Message
import app.mero.model.ChatPreview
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
    val loadingEvents: Boolean = false,
    val loadingTimepad: Boolean = false,
    val eventsFailed: Boolean = false,
    val timepadNotice: String? = null,
    val selectedEvent: Event? = null,
    val joinedEvents: List<Event> = emptyList(),
    val favoriteEvents: List<Event> = emptyList(),
    val joinedEventIds: Set<String> = emptySet(),
    val favoriteEventIds: Set<String> = emptySet(),
    val notifications: List<AppNotification> = emptyList(),
    val previews: Map<String, ChatPreview>? = null,
    val previewsFailed: Boolean = false,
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
    private val feed = TimepadCache(java.io.File(application.cacheDir, "timepad-events.json"))
    private val _state = MutableStateFlow(MeroUiState())
    val state: StateFlow<MeroUiState> = _state.asStateFlow()
    private var sessionVersion = 0L
    private var chatVersion = 0L
    private var lastTimepadSuccessAt = 0L

    init {
        val token = store.token()
        val user = store.user()
        _state.value = _state.value.copy(token = token, user = user, locationEnabled = store.locationEnabled())
        if (token != null && user != null) {
            restoreFavorites(user.id)
            refreshEvents()
        }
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
        api.register(phone.trim(), password, firstName.trim(), lastName.trim(), city.trim(), age, consentVersion = "1.0")
    }

    private fun launchAuth(call: suspend () -> app.mero.model.AuthResponse) {
        lastTimepadSuccessAt = 0L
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
                    restoreFavorites(response.user.id)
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

    private fun session() = checkNotNull(_state.value.token)
    internal suspend fun report(messageId: String, reason: String) = api.report(session(), messageId, reason)
    internal suspend fun reports() = api.reports(session())
    internal suspend fun resolve(report: app.mero.model.Report, hide: Boolean) = api.resolve(session(), report, hide)
    internal suspend fun deleteAccount(password: String) {
        val token = session()
        api.deleteAccount(token, password)
        if (token == _state.value.token) logout()
    }
    internal suspend fun adminUsers() = api.adminUsers(session())
    internal suspend fun adminEvents() = api.adminEvents(session())
    internal suspend fun setBanned(id: String, banned: Boolean) = api.setBanned(session(), id, banned)
    internal suspend fun moderateEvent(id: String, status: String) =
        api.moderateEvent(session(), id, status).also { refreshEvents() }
    internal suspend fun publish(event: app.mero.model.NewEvent) =
        api.createEvent(session(), event).also { refreshEvents() }

    fun refreshEvents() {
        val token = _state.value.token ?: return
        val version = sessionVersion
        if (_state.value.loadingEvents) return
        _state.value = _state.value.copy(loadingEvents = true, eventsFailed = false, error = null)
        viewModelScope.launch {
            if (lastTimepadSuccessAt == 0L && !_state.value.loadingTimepad) {
                val now = System.currentTimeMillis()
                val saved = feed.read(now)
                if (!isCurrent(token, version)) return@launch
                if (saved != null && saved.events.isNotEmpty()) {
                    val local = _state.value.events.filterNot { it.id.startsWith("tp_") }
                    _state.value = _state.value.copy(events = local + saved.events)
                    if (saved.fresh(now)) lastTimepadSuccessAt = saved.savedAt
                }
            }
            runCatching { api.events(token) }
                .onSuccess { local ->
                    if (!isCurrent(token, version)) return@launch
                    val existing = _state.value.events.filter { it.id.startsWith("tp_") }
                    _state.value = _state.value.copy(events = local + existing, loadingEvents = false)
                    refreshTimepad(token, version)
                }
                .onFailure {
                    if (!isCurrent(token, version)) return@launch
                    _state.value = _state.value.copy(loadingEvents = false, eventsFailed = true)
                    handleFailure(it, token, version)
                    return@launch
                }
            runCatching { api.myEvents(token) to api.favorites(token) }
                .onSuccess { (joined, remote) ->
                    if (!isCurrent(token, version)) return@onSuccess
                    val favorites = remote + _state.value.favoriteEvents.filter { it.id.startsWith("tp_") }
                    _state.value = _state.value.copy(
                        joinedEvents = joined,
                        favoriteEvents = favorites,
                        joinedEventIds = joined.mapTo(mutableSetOf()) { it.id },
                        favoriteEventIds = favorites.mapTo(mutableSetOf()) { it.id },
                    )
                }
                .onFailure { handleFailure(it, token, version) }
        }
    }

    private fun refreshTimepad(token: String, version: Long) {
        if (_state.value.loadingTimepad || System.currentTimeMillis() - lastTimepadSuccessAt < 30 * 60 * 1000L) return
        _state.value = _state.value.copy(loadingTimepad = true, timepadNotice = null)
        viewModelScope.launch {
            runCatching { api.timepadEvents(token) }
                .onSuccess { external ->
                    if (!isCurrent(token, version)) return@onSuccess
                    lastTimepadSuccessAt = System.currentTimeMillis()
                    val local = _state.value.events.filterNot { it.id.startsWith("tp_") }
                    val snapshot = TimepadSnapshot(lastTimepadSuccessAt, external).activeAt(lastTimepadSuccessAt)
                    _state.value = _state.value.copy(events = local + snapshot.events, loadingTimepad = false)
                    feed.save(snapshot)
                }
                .onFailure {
                    if (!isCurrent(token, version)) return@onFailure
                    if (it is ApiException && it.statusCode == 401) {
                        handleFailure(it, token, version)
                    } else {
                        _state.value = _state.value.copy(
                            loadingTimepad = false,
                            timepadNotice = when {
                                _state.value.events.any { event -> event.id.startsWith("tp_") } ->
                                    "Показаны сохранённые события Timepad"
                                it is ApiException && it.statusCode == 429 ->
                                    "Лимит Timepad. Попробуйте позже"
                                else -> "Timepad временно недоступен"
                            },
                        )
                    }
                }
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
                        selectedEvent = _state.value.selectedEvent?.let { if (it.id == updated.id) updated else it },
                        favoriteEvents = _state.value.favoriteEvents.map { if (it.id == updated.id) updated else it },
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

    private fun restoreFavorites(userId: String) {
        val saved = store.timepadFavorites(userId)
        _state.value = _state.value.copy(favoriteEvents = saved, favoriteEventIds = saved.map { it.id }.toSet())
    }

    fun toggleFavorite(event: Event) {
        val token = _state.value.token ?: return
        val version = sessionVersion
        if (event.id.startsWith("tp_")) {
            val state = _state.value
            val userId = state.user?.id ?: return
            val saved = if (event.id in state.favoriteEventIds) state.favoriteEvents.filterNot { it.id == event.id }
                else state.favoriteEvents + event
            store.saveTimepadFavorites(userId, saved.filter { it.id.startsWith("tp_") })
            _state.value = state.copy(favoriteEvents = saved, favoriteEventIds = saved.map { it.id }.toSet())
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

    suspend fun participants(eventId: String): List<app.mero.model.Participant> {
        val token = _state.value.token ?: return emptyList()
        return api.participants(eventId, token)
    }

    suspend fun refreshPreviews() {
        val token = _state.value.token ?: return
        val version = sessionVersion
        val request = chatVersion
        try {
            val result = api.chatPreviews(token).associateBy { it.eventId }
            if (isCurrent(token, version) && request == chatVersion) {
                _state.value = _state.value.copy(previews = result, previewsFailed = false)
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isCurrent(token, version) || request != chatVersion) return
            if (e is ApiException && e.statusCode == 401) handleFailure(e, token, version)
            else _state.value = _state.value.copy(previewsFailed = true)
        }
    }

    fun openChat(event: Event) {
        if (_state.value.token == null) return
        chatVersion++
        _state.value = _state.value.copy(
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
            val merged = (messages + pending).distinctBy { it.id }
            val last = merged.lastOrNull { !it.isHidden }
            val old = _state.value.previews.orEmpty()
            val preview = last?.let {
                ChatPreview(eventId, it.senderId, old[eventId]?.takeIf { p -> p.senderId == it.senderId }?.senderName,
                    it.text, it.createdAt, 0)
            }
            _state.value = _state.value.copy(
                previews = if (preview == null) old - eventId else old + (eventId to preview),
                messages = merged,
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
        lastTimepadSuccessAt = 0L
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
}
