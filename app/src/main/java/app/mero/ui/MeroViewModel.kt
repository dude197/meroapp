package app.mero.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.mero.api.MeroApi
import app.mero.data.SessionStore
import app.mero.model.Event
import app.mero.model.User
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class MeroUiState(
    val user: User? = null,
    val token: String? = null,
    val events: List<Event> = emptyList(),
    val selectedEvent: Event? = null,
    val joinedEventIds: Set<String> = emptySet(),
    val loading: Boolean = false,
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
                }
                .onFailure { _state.value = _state.value.copy(loading = false, error = it.message) }
        }
    }

    fun refreshEvents() {
        val token = _state.value.token ?: return
        viewModelScope.launch {
            _state.value = _state.value.copy(loading = true, error = null)
            runCatching { api.events(token) }
                .onSuccess { events -> _state.value = _state.value.copy(events = events, loading = false) }
                .onFailure { _state.value = _state.value.copy(loading = false, error = it.message) }
        }
    }

    fun selectEvent(event: Event?) {
        _state.value = _state.value.copy(selectedEvent = event)
    }

    fun join(event: Event) {
        val token = _state.value.token ?: return
        if (event.id.startsWith("tp_")) {
            _state.value = _state.value.copy(error = "Событие Timepad доступно только для просмотра")
            return
        }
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

    fun leave(event: Event) {
        val token = _state.value.token ?: return
        viewModelScope.launch {
            runCatching { api.leave(event.id, token) }
                .onSuccess {
                    _state.value = _state.value.copy(joinedEventIds = _state.value.joinedEventIds - event.id)
                }
                .onFailure { _state.value = _state.value.copy(error = it.message) }
        }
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
