package app.hito.android.player

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import app.hito.kit.playback.KeyValueStore

class SharedPrefsKeyValueStore(
    private val preferences: SharedPreferences
) : KeyValueStore {
    constructor(context: Context, name: String = DEFAULT_PREFS_NAME) : this(
        context.applicationContext.getSharedPreferences(name, Context.MODE_PRIVATE)
    )

    override fun getString(key: String): String? = preferences.getString(key, null)

    override fun putString(key: String, value: String) {
        preferences.edit { putString(key, value) }
    }

    override fun remove(key: String) {
        preferences.edit { remove(key) }
    }

    companion object {
        const val DEFAULT_PREFS_NAME: String = "app.hito.playback.store"
    }
}
