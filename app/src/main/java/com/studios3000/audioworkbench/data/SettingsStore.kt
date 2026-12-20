package com.studios3000.audioworkbench.data

import android.content.Context
import android.content.SharedPreferences

/** Persists the backend base URL (SharedPreferences). */
class SettingsStore(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("aw_settings", Context.MODE_PRIVATE)

    var backendUrl: String
        get() = prefs.getString(KEY_BACKEND_URL, DEFAULT_BACKEND_URL) ?: DEFAULT_BACKEND_URL
        set(value) {
            prefs.edit().putString(KEY_BACKEND_URL, value.trim().trimEnd('/')).apply()
        }

    companion object {
        const val DEFAULT_BACKEND_URL = "http://100.97.230.116:8770"
        private const val KEY_BACKEND_URL = "backend_url"
    }
}
