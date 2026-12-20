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

/** Canonical engine/version keys used across the whole app. */
object Engines {
    const val MASTER = "master"
    const val CLEARVOICE = "clearvoice"
    const val UVR = "uvr"
    const val SEPFORMER = "sepformer"
    const val DEEPFILTER = "deepfilter"
    const val FASTER_WHISPER = "faster_whisper"
    const val WHISPERX = "whisperx"

    val VERSION_KEYS: List<String> = listOf(MASTER, CLEARVOICE, UVR, SEPFORMER, DEEPFILTER)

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
        else -> key
    }
}
