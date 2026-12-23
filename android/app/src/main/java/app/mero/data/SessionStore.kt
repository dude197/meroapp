package app.mero.data

import android.content.Context
import app.mero.BuildConfig
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import app.mero.model.User
import app.mero.model.Event
import kotlinx.serialization.json.Json
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString

class SessionStore(context: Context) {
    private val json = Json { ignoreUnknownKeys = true }
    private val settings = context.getSharedPreferences("mero_settings", Context.MODE_PRIVATE)
    private val preferences = EncryptedSharedPreferences.create(
        context,
        if (BuildConfig.DEBUG && BuildConfig.API_BASE_URL.startsWith("https://")) "mero_session_server" else "mero_session",
        MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
    )

    fun save(token: String, user: User) = preferences.edit()
        .putString("token", token)
        .putString("user", json.encodeToString(user))
        .apply()

    fun token(): String? = preferences.getString("token", null)
    fun user(): User? = preferences.getString("user", null)?.let {
        runCatching { json.decodeFromString<User>(it) }.getOrNull()
    }

    fun locationEnabled(): Boolean = settings.getBoolean("location_enabled", true)

    fun setLocationEnabled(enabled: Boolean) {
        settings.edit().putBoolean("location_enabled", enabled).apply()
    }

    // Timepad IDs are external to Mero's favorites API.
    fun timepadFavorites(userId: String): List<Event> =
        settings.getString("timepad_favorites_$userId", null)?.let {
            runCatching { json.decodeFromString<List<Event>>(it) }.getOrNull()
        }.orEmpty()

    fun saveTimepadFavorites(userId: String, events: List<Event>) {
        settings.edit().putString("timepad_favorites_$userId", json.encodeToString(events)).apply()
    }

    fun clear() = preferences.edit().clear().apply()
}
