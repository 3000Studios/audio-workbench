package com.studios3000.audioworkbench.data

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/** Persists the backend base URL and the EQ state (SharedPreferences). */
class SettingsStore(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("aw_settings", Context.MODE_PRIVATE)

    var backendUrl: String
        get() = prefs.getString(KEY_BACKEND_URL, DEFAULT_BACKEND_URL) ?: DEFAULT_BACKEND_URL
        set(value) {
            prefs.edit().putString(KEY_BACKEND_URL, value.trim().trimEnd('/')).apply()
        }

    // ---------- Equalizer ----------

    fun loadEqParams(): EqParams {
        val raw = prefs.getString(KEY_EQ_PARAMS, null) ?: return EqParams()
        return runCatching { EqParams.fromJson(JSONObject(raw)) }.getOrDefault(EqParams())
    }

    fun saveEqParams(params: EqParams) {
        prefs.edit().putString(KEY_EQ_PARAMS, params.toJson().toString()).apply()
    }

    fun loadUserPresets(): List<EqPreset> {
        val raw = prefs.getString(KEY_EQ_USER_PRESETS, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { i ->
                array.optJSONObject(i)?.let { EqPreset.fromJson(it) }
            }
        }.getOrDefault(emptyList())
    }

    fun saveUserPresets(presets: List<EqPreset>) {
        val array = JSONArray()
        presets.forEach { array.put(it.toJson()) }
        prefs.edit().putString(KEY_EQ_USER_PRESETS, array.toString()).apply()
    }

    companion object {
        const val DEFAULT_BACKEND_URL = "http://100.97.230.116:8770"
        private const val KEY_BACKEND_URL = "backend_url"
        private const val KEY_EQ_PARAMS = "eq_params"
        private const val KEY_EQ_USER_PRESETS = "eq_user_presets"
    }
}
