package com.studios3000.audioworkbench.data

import java.io.File

/** A recording imported into app-private storage. The file on disk is the untouched master. */
data class RecordingItem(
    val id: String,
    val file: File,
    val displayName: String,
    val durationMs: Long,
    val sizeBytes: Long,
    val importedAtMs: Long
)

/** Status of one processing engine / one output version, as reported by GET /jobs/{id}. */
data class EngineStatus(
    val key: String,
    val label: String,
    val status: String = "queued", // queued | running | done | failed | unavailable
    val progress: Float? = null,    // 0f..1f when the backend provides it
    val durationSec: Double? = null
)

data class JobStatus(
    val id: String,
    val status: String,
    val versions: Map<String, EngineStatus>,
    val transcripts: Map<String, EngineStatus>
)

data class WordItem(
    val text: String,
    val startSec: Double,
    val endSec: Double,
    val probability: Double?
)

data class MergedSegment(
    val startSec: Double,
    val endSec: Double,
    val text: String,
    /** confirmed | uncertain | inaudible */
    val classification: String
)

/** AI Vocal Rescue parameter set — populated by the backend analysis, editable in the UI. */
data class RescueParams(
    val hpFreqHz: Int = 100,
    val bandFreqsHz: List<Int> = listOf(60, 150, 300, 600, 1200, 2400, 4800, 9600),
    val bandGainsDb: List<Float> = List(8) { 0f },
    val denoiseDb: Float = 8f,
    val gateThresholdDb: Float = -40f,
    val compRatio: Float = 3f,
    val compThresholdDb: Float = -26f,
    val gainDb: Float = 0f
) {
    fun withBand(index: Int, gain: Float): RescueParams {
        val copy = bandGainsDb.toMutableList()
        if (index in copy.indices) copy[index] = gain.coerceIn(-12f, 12f)
        return copy(bandGainsDb = copy)
    }
}

/** Full rescue state as returned by GET /jobs/{id}/rescue. */
data class RescueState(
    val status: String = "idle",
    val analysis: Map<String, Double> = emptyMap(),
    val params: RescueParams? = null,
    val before: Map<String, Double> = emptyMap(),
    val after: Map<String, Double> = emptyMap(),
    val transcriptStatus: String? = null,
    val words: List<WordItem> = emptyList(),
    val error: String? = null
)

/** Canonical engine/version keys used across the whole app. */
object Engines {
    const val MASTER = "master"
    const val CLEARVOICE = "clearvoice"
    const val UVR = "uvr"
    const val SEPFORMER = "sepformer"
    const val DEEPFILTER = "deepfilter"
    const val RESCUE = "rescue"
    const val FASTER_WHISPER = "faster_whisper"
    const val WHISPERX = "whisperx"

    val VERSION_KEYS: List<String> = listOf(MASTER, CLEARVOICE, UVR, SEPFORMER, DEEPFILTER, RESCUE)

    val PROCESS_ROWS: List<Pair<String, String>> = listOf(
        MASTER to "Master",
        CLEARVOICE to "ClearerVoice — speech extraction",
        UVR to "UVR — vocal isolation",
        SEPFORMER to "SepFormer — speaker separation",
        DEEPFILTER to "DeepFilterNet — noise suppression",
        FASTER_WHISPER to "Faster-Whisper — transcript",
        WHISPERX to "WhisperX — transcript"
    )

    fun versionLabel(key: String): String = when (key) {
        MASTER -> "Master"
        CLEARVOICE -> "ClearerVoice"
        UVR -> "UVR"
        SEPFORMER -> "SepFormer"
        DEEPFILTER -> "DeepFilterNet"
        RESCUE -> "AI Vocal Rescue"
        else -> key
    }
}
