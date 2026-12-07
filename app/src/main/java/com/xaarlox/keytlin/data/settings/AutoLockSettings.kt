package com.xaarlox.keytlin.data.settings

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** How long the app may stay in the background before the vault is locked */
enum class AutoLockTimeout(val millis: Long?, val label: String) {
    IMMEDIATELY(0L, "Immediately"),
    ONE_MINUTE(60_000L, "After 1 minute"),
    FIVE_MINUTES(5 * 60_000L, "After 5 minutes"),
    FIFTEEN_MINUTES(15 * 60_000L, "After 15 minutes"),
    NEVER(null, "Never");

    companion object {
        val DEFAULT = FIVE_MINUTES
    }
}

interface AutoLockSettings {
    val timeout: StateFlow<AutoLockTimeout>

    fun setTimeout(timeout: AutoLockTimeout)
}

/** Not a secret, so plain SharedPreferences are enough */
class SharedPreferencesAutoLockSettings(context: Context) : AutoLockSettings {

    private val preferences =
        context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)

    private val _timeout = MutableStateFlow(
        preferences.getString(KEY_TIMEOUT, null)
            ?.let { name -> AutoLockTimeout.entries.find { it.name == name } }
            ?: AutoLockTimeout.DEFAULT
    )
    override val timeout: StateFlow<AutoLockTimeout> = _timeout.asStateFlow()

    override fun setTimeout(timeout: AutoLockTimeout) {
        preferences.edit().putString(KEY_TIMEOUT, timeout.name).apply()
        _timeout.value = timeout
    }

    private companion object {
        const val PREFERENCES_NAME = "keytlin_settings"
        const val KEY_TIMEOUT = "auto_lock_timeout"
    }
}