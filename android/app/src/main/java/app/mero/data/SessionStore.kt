package app.mero.data

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import app.mero.model.User
import kotlinx.serialization.json.Json
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString

class SessionStore(context: Context) {
    private val json = Json { ignoreUnknownKeys = true }
    private val settings = context.getSharedPreferences("mero_settings", Context.MODE_PRIVATE)
    private val preferences = EncryptedSharedPreferences.create(
        context,
        "mero_session",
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

    fun clear() = preferences.edit().clear().apply()
}
