package com.studios3000.audioworkbench.data

import org.json.JSONArray
import org.json.JSONObject

/**
 * Complete state of the touch equalizer + filters. Persisted as JSON in
 * SharedPreferences (see SettingsStore) and applied live to the playback
 * chain by EqAudioProcessor.
 */
data class EqParams(
    val enabled: Boolean = false,
    val preampDb: Float = 0f,
    val bandGainsDb: List<Float> = List(BAND_COUNT) { 0f },
    val hpEnabled: Boolean = false,
    val hpFreqHz: Float = 80f,
    /** 12 or 24 dB/octave. */
    val hpSlopeDb: Int = 24,
    val lpEnabled: Boolean = false,
    val lpFreqHz: Float = 16000f,
    /** 12 or 24 dB/octave. */
    val lpSlopeDb: Int = 12
) {
    fun withBandGain(index: Int, gainDb: Float): EqParams {
        if (index !in bandGainsDb.indices) return this
        val copy = bandGainsDb.toMutableList()
        copy[index] = gainDb.coerceIn(-MAX_GAIN_DB, MAX_GAIN_DB)
        return copy(bandGainsDb = copy)
    }

    /** True when the chain would change the sound (drives processor bypass). */
    fun isAudible(): Boolean =
        enabled && (preampDb != 0f || bandGainsDb.any { it != 0f } || hpEnabled || lpEnabled)

    fun toJson(): JSONObject {
        val bands = JSONArray()
        bandGainsDb.forEach { bands.put(it.toDouble()) }
        return JSONObject()
            .put("enabled", enabled)
            .put("preampDb", preampDb.toDouble())
            .put("bands", bands)
            .put("hpEnabled", hpEnabled)
            .put("hpFreqHz", hpFreqHz.toDouble())
            .put("hpSlopeDb", hpSlopeDb)
            .put("lpEnabled", lpEnabled)
            .put("lpFreqHz", lpFreqHz.toDouble())
            .put("lpSlopeDb", lpSlopeDb)
    }

    companion object {
        const val BAND_COUNT = 10
        const val MAX_GAIN_DB = 15f
        const val BAND_Q = 1.4142135623730951 // ~1 octave bandwidth

        val BAND_FREQUENCIES_HZ: List<Float> =
            listOf(31f, 62f, 125f, 250f, 500f, 1000f, 2000f, 4000f, 8000f, 16000f)

        val BAND_LABELS: List<String> =
            listOf("31", "62", "125", "250", "500", "1K", "2K", "4K", "8K", "16K")

        fun fromJson(json: JSONObject): EqParams {
            val bandsArray = json.optJSONArray("bands")
            val bands = MutableList(BAND_COUNT) { 0f }
            if (bandsArray != null) {
                for (i in 0 until minOf(BAND_COUNT, bandsArray.length())) {
                    bands[i] = bandsArray.optDouble(i, 0.0).toFloat()
                        .coerceIn(-MAX_GAIN_DB, MAX_GAIN_DB)
                }
            }
            return EqParams(
                enabled = json.optBoolean("enabled", false),
                preampDb = json.optDouble("preampDb", 0.0).toFloat()
                    .coerceIn(-MAX_GAIN_DB, MAX_GAIN_DB),
                bandGainsDb = bands,
                hpEnabled = json.optBoolean("hpEnabled", false),
                hpFreqHz = json.optDouble("hpFreqHz", 80.0).toFloat().coerceIn(20f, 1000f),
                hpSlopeDb = if (json.optInt("hpSlopeDb", 24) >= 24) 24 else 12,
                lpEnabled = json.optBoolean("lpEnabled", false),
                lpFreqHz = json.optDouble("lpFreqHz", 16000.0).toFloat().coerceIn(500f, 20000f),
                lpSlopeDb = if (json.optInt("lpSlopeDb", 12) >= 24) 24 else 12
            )
        }
    }
}

/** A named snapshot of EqParams — factory or user-saved. */
data class EqPreset(val name: String, val params: EqParams) {
    fun toJson(): JSONObject = JSONObject().put("name", name).put("params", params.toJson())

    companion object {
        fun fromJson(json: JSONObject): EqPreset? {
            val name = json.optString("name").takeIf { it.isNotBlank() } ?: return null
            val paramsJson = json.optJSONObject("params") ?: return null
            return EqPreset(name, EqParams.fromJson(paramsJson))
        }
    }
}

/** Factory presets shipped with the app. Applying one turns the EQ on. */
object EqPresets {

    private fun bands(vararg gains: Float): List<Float> =
        (gains.toList() + List(EqParams.BAND_COUNT) { 0f }).take(EqParams.BAND_COUNT)

    val FACTORY: List<EqPreset> = listOf(
        EqPreset("Flat", EqParams(enabled = true)),
        EqPreset(
            "Bass Boost",
            EqParams(
                enabled = true, preampDb = -2f,
                bandGainsDb = bands(6f, 5f, 4f, 2f, 0f, 0f, 0f, 0f, 0f, 0f)
            )
        ),
        EqPreset(
            "Treble Boost",
            EqParams(
                enabled = true, preampDb = -2f,
                bandGainsDb = bands(0f, 0f, 0f, 0f, 0f, 1f, 2f, 4f, 5f, 6f)
            )
        ),
        EqPreset(
            "Vocal Clarity",
            EqParams(
                enabled = true, preampDb = -1f,
                bandGainsDb = bands(-2f, -1f, 0f, 2f, 4f, 4f, 3f, 1f, 0f, 0f)
            )
        ),
        EqPreset(
            "Podcast / Spoken Word",
            EqParams(
                enabled = true, preampDb = 0f,
                bandGainsDb = bands(-4f, -2f, 0f, 2f, 3f, 3f, 2f, 0f, -1f, -2f),
                hpEnabled = true, hpFreqHz = 90f, hpSlopeDb = 24
            )
        ),
        EqPreset(
            "Warm",
            EqParams(
                enabled = true,
                bandGainsDb = bands(3f, 3f, 2f, 1f, 0f, -1f, -1f, -2f, -2f, -3f)
            )
        ),
        EqPreset(
            "Bright",
            EqParams(
                enabled = true,
                bandGainsDb = bands(-2f, -1f, 0f, 0f, 1f, 2f, 3f, 4f, 4f, 5f)
            )
        ),
        EqPreset(
            "Rumble Remove",
            EqParams(
                enabled = true,
                bandGainsDb = bands(-6f, -3f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f),
                hpEnabled = true, hpFreqHz = 120f, hpSlopeDb = 24
            )
        ),
        EqPreset(
            "Loudness",
            EqParams(
                enabled = true, preampDb = -3f,
                bandGainsDb = bands(5f, 4f, 2f, 0f, 0f, 0f, 1f, 2f, 4f, 5f)
            )
        )
    )
}
