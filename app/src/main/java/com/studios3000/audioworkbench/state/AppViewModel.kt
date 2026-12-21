package com.studios3000.audioworkbench.state

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import com.studios3000.audioworkbench.audio.EqAudioProcessor
import com.studios3000.audioworkbench.data.ApiClient
import com.studios3000.audioworkbench.data.Engines
import com.studios3000.audioworkbench.data.EqParams
import com.studios3000.audioworkbench.data.EqPreset
import com.studios3000.audioworkbench.data.JobStatus
import com.studios3000.audioworkbench.data.MergedSegment
import com.studios3000.audioworkbench.data.RecordingItem
import com.studios3000.audioworkbench.data.SettingsStore
import com.studios3000.audioworkbench.data.WordItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

enum class Tab(val label: String) {
    LIBRARY("Library"),
    PROCESS("Process"),
    COMPARE("Compare"),
    EQ("EQ"),
    RESCUE("Rescue"),
    WORDS("Words"),
    EXPORT("Export"),
    TOOLS("3K Tools")
}

@OptIn(UnstableApi::class)
class AppViewModel(application: Application) : AndroidViewModel(application) {

    private val settings = SettingsStore(application)
    val api = ApiClient { backendUrl }

    // ---------- Settings / backend ----------
    var backendUrl by mutableStateOf(settings.backendUrl)
        private set
    var backendOnline by mutableStateOf<Boolean?>(null)
        private set
    var statusMessage by mutableStateOf<String?>(null)

    fun updateBackendUrl(value: String) {
        backendUrl = value
        settings.backendUrl = value
    }

    fun checkBackend() {
        viewModelScope.launch {
            backendOnline = api.health()
            statusMessage = if (backendOnline == true) "Backend online" else "Backend unreachable — check the URL and that the Legion is up"
        }
    }

    // ---------- Library ----------
    var recordings by mutableStateOf<List<RecordingItem>>(emptyList())
        private set
    var selectedRecording by mutableStateOf<RecordingItem?>(null)
        private set

    private fun mastersDir(): File =
        File(getApplication<Application>().filesDir, "masters").apply { mkdirs() }

    init {
        refreshRecordings()
    }

    fun refreshRecordings() {
        val dir = mastersDir()
        val items = dir.listFiles()
            ?.filter { it.isFile }
            ?.sortedByDescending { it.lastModified() }
            ?.map { file ->
                RecordingItem(
                    id = file.nameWithoutExtension,
                    file = file,
                    displayName = file.name,
                    durationMs = probeDurationMs(file),
                    sizeBytes = file.length(),
                    importedAtMs = file.lastModified()
                )
            }
            ?: emptyList()
        recordings = items
        if (selectedRecording == null) selectedRecording = items.firstOrNull()
        else if (items.none { it.id == selectedRecording?.id }) selectedRecording = items.firstOrNull()
    }

    fun selectRecording(item: RecordingItem) {
        selectedRecording = item
    }

    /** Copies a picked / shared audio Uri into app storage as the untouched MASTER. */
    fun importFromUri(uri: Uri) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val app = getApplication<Application>()
                    val name = queryDisplayName(uri) ?: "recording-${System.currentTimeMillis()}.wav"
                    val safeName = name.replace(Regex("[^A-Za-z0-9._-]"), "_")
                    val dest = File(mastersDir(), "${System.currentTimeMillis()}_$safeName")
                    app.contentResolver.openInputStream(uri)?.use { input ->
                        dest.outputStream().use { output -> input.copyTo(output) }
                    } ?: error("Could not open the selected file")
                    dest
                }
            }
            result.onSuccess { file ->
                refreshRecordings()
                recordings.firstOrNull { it.file == file }?.let { selectedRecording = it }
                statusMessage = "Imported master: ${file.name}"
            }.onFailure { e ->
                statusMessage = "Import failed: ${e.message}"
            }
        }
    }

    private fun queryDisplayName(uri: Uri): String? {
        val resolver = getApplication<Application>().contentResolver
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) return cursor.getString(idx)
            }
        }
        return uri.lastPathSegment
    }

    private fun probeDurationMs(file: File): Long {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
        } catch (e: Exception) {
            0L
        } finally {
            runCatching { retriever.release() }
        }
    }

    // ---------- Processing ----------
    var jobId by mutableStateOf<String?>(null)
        private set
    var jobStatus by mutableStateOf<JobStatus?>(null)
        private set
    var processing by mutableStateOf(false)
        private set
    var processError by mutableStateOf<String?>(null)
        private set
    private var pollJob: Job? = null

    /** PROCESS ALL: upload master -> start processing -> poll every 2s. */
    fun processAll() {
        val recording = selectedRecording ?: run {
            processError = "Pick a recording in Library first"
            return
        }
        if (processing) return
        processing = true
        processError = null
        spectrograms.clear()
        transcripts.clear()
        mergedSegments = emptyList()
        viewModelScope.launch {
            try {
                val id = api.createJob(recording.file)
                jobId = id
                api.startProcess(id)
                pollUntilDone(id)
            } catch (e: Exception) {
                processError = e.message ?: "Processing failed"
                processing = false
            }
        }
    }

    private suspend fun pollUntilDone(id: String) {
        pollJob?.cancel()
        while (true) {
            try {
                val status = api.getJob(id)
                jobStatus = status
                if (isTerminal(status)) {
                    processing = false
                    loadTranscripts(id)
                    return
                }
            } catch (e: Exception) {
                processError = e.message ?: "Status poll failed"
                processing = false
                return
            }
            delay(2000)
        }
    }

    private fun isTerminal(status: JobStatus): Boolean {
        if (status.status.equals("done", true) || status.status.equals("failed", true)) return true
        val all = status.versions.values + status.transcripts.values
        return all.isNotEmpty() && all.all {
            it.status in listOf("done", "failed", "unavailable")
        }
    }

    fun engineRow(key: String): com.studios3000.audioworkbench.data.EngineStatus? {
        val status = jobStatus ?: return null
        return status.versions[key] ?: status.transcripts[key]
    }

    fun isVersionReady(version: String): Boolean =
        version == Engines.MASTER && (jobId != null || selectedRecording != null) ||
            jobStatus?.versions?.get(version)?.status == "done" ||
            (version == Engines.RESCUE && rescueState.status == "done")

    // ---------- Equalizer / filters ----------
    var eqParams by mutableStateOf(settings.loadEqParams())
        private set

    /** Runs the EQ chain on the player's PCM stream (see EqAudioProcessor). */
    val eqProcessor: EqAudioProcessor = EqAudioProcessor().apply { setParams(eqParams) }

    var userPresets by mutableStateOf(settings.loadUserPresets())
        private set

    /** Single write path for every EQ change: state, processor, disk. */
    fun updateEq(params: EqParams) {
        eqParams = params
        eqProcessor.setParams(params)
        settings.saveEqParams(params)
    }

    /** Applying a preset always turns the EQ on so the change is audible. */
    fun applyEqPreset(params: EqParams) {
        updateEq(params.copy(enabled = true))
        statusMessage = "EQ preset applied"
    }

    fun saveUserPreset(name: String) {
        val trimmed = name.trim()
        if (trimmed.isBlank()) return
        val updated = userPresets.filterNot { it.name.equals(trimmed, ignoreCase = true) } +
            EqPreset(trimmed, eqParams)
        userPresets = updated
        settings.saveUserPresets(updated)
        statusMessage = "Preset saved: $trimmed"
    }

    fun deleteUserPreset(name: String) {
        val updated = userPresets.filterNot { it.name == name }
        userPresets = updated
        settings.saveUserPresets(updated)
        statusMessage = "Preset deleted: $name"
    }

    // ---------- Playback (single ExoPlayer, instant A/B switch) ----------
    val player: ExoPlayer = run {
        val renderersFactory = object : DefaultRenderersFactory(application) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean
            ): AudioSink = DefaultAudioSink.Builder()
                .setAudioProcessors(arrayOf(eqProcessor))
                .setEnableFloatOutput(enableFloatOutput)
                .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                .build()
        }
        ExoPlayer.Builder(application, renderersFactory).build()
    }
    var isPlaying by mutableStateOf(false)
        private set
    var positionMs by mutableStateOf(0L)
        private set
    var durationMs by mutableStateOf(0L)
        private set
    var activeVersion by mutableStateOf(Engines.MASTER)
        private set

    /** Id of the recording whose local file is currently loaded as the MASTER. */
    var loadedMasterId by mutableStateOf<String?>(null)
        private set

    /** Per-version gain, 0f..2f (0–200%). Stored for every version. */
    val gains = mutableStateMapOf<String, Float>().apply {
        Engines.VERSION_KEYS.forEach { put(it, 1f) }
    }

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(playing: Boolean) {
            isPlaying = playing
        }
        override fun onPlaybackStateChanged(state: Int) {
            if (state == Player.STATE_READY || state == Player.STATE_ENDED) {
                durationMs = player.duration.coerceAtLeast(0L)
            }
        }
    }

    init {
        player.addListener(playerListener)
        viewModelScope.launch {
            while (isActive) {
                if (player.isPlaying) {
                    positionMs = player.currentPosition
                    val d = player.duration
                    if (d > 0) durationMs = d
                }
                delay(250)
            }
        }
    }

    /**
     * Loads [version] into the single player. When switching versions the
     * current position is preserved so A/B comparison is instant and synced.
     */
    fun playVersion(version: String, keepPosition: Boolean = true) {
        // FIX (2026-12-21): the MASTER is a local file — it must play with no
        // backend and no job. Previously every playback path demanded a
        // backend jobId, so an imported recording could not be played at all
        // while the Legion backend was down.
        if (version == Engines.MASTER) {
            val local = selectedRecording?.file
            if (local != null && local.exists()) {
                val wasPlaying = player.isPlaying
                val resumeAt = if (keepPosition && activeVersion == Engines.MASTER) {
                    player.currentPosition
                } else 0L
                activeVersion = version
                loadedMasterId = selectedRecording?.id
                applyGain(version)
                player.setMediaItem(MediaItem.fromUri(Uri.fromFile(local)), resumeAt)
                player.prepare()
                player.playWhenReady = wasPlaying || resumeAt == 0L
                if (resumeAt > 0) positionMs = resumeAt
                return
            }
        }
        val id = jobId ?: run {
            statusMessage = "Run PROCESS ALL first so the backend has this recording"
            return
        }
        val wasPlaying = player.isPlaying
        val resumeAt = if (keepPosition) player.currentPosition else 0L
        activeVersion = version
        applyGain(version)
        player.setMediaItem(MediaItem.fromUri(api.audioUrl(id, version)), resumeAt)
        player.prepare()
        player.playWhenReady = wasPlaying || resumeAt == 0L
        if (resumeAt > 0) positionMs = resumeAt
    }

    fun togglePlayPause() {
        if (player.currentMediaItem == null) {
            playVersion(activeVersion, keepPosition = false)
            return
        }
        if (player.isPlaying) player.pause() else player.play()
    }

    fun seekTo(ms: Long) {
        player.seekTo(ms.coerceAtLeast(0L))
        positionMs = ms.coerceAtLeast(0L)
    }

    fun seekToFraction(fraction: Float) {
        val d = durationMs
        if (d > 0) seekTo((fraction.coerceIn(0f, 1f) * d).toLong())
    }

    fun seekToSeconds(seconds: Double) = seekTo((seconds * 1000).toLong())

    fun setGain(version: String, gain: Float) {
        gains[version] = gain.coerceIn(0f, 2f)
        if (version == activeVersion) applyGain(version)
    }

    private fun applyGain(version: String) {
        // FIX (2026-12-21): route the full 0–200% range through the PCM
        // processor's gain stage. ExoPlayer volume alone caps at 1.0 and
        // silently ignored every setting above 100%.
        val g = (gains[version] ?: 1f).coerceIn(0f, 2f)
        eqProcessor.setPlaybackGain(g)
        player.volume = 1f
    }

    // ---------- Spectrograms ----------
    val spectrograms = mutableStateMapOf<String, Bitmap>()

    fun loadSpectrogram(version: String) {
        val id = jobId ?: return
        if (spectrograms.containsKey(version)) return
        viewModelScope.launch {
            api.fetchSpectrogram(id, version)?.let { spectrograms[version] = it }
        }
    }

    // ---------- Transcripts ----------
    val transcripts = mutableStateMapOf<String, List<WordItem>>()
    var mergedSegments by mutableStateOf<List<MergedSegment>>(emptyList())
        private set
    var transcriptsLoading by mutableStateOf(false)
        private set

    fun loadTranscripts(id: String? = null) {
        val resolvedId = id ?: jobId ?: return
        if (transcriptsLoading) return
        transcriptsLoading = true
        viewModelScope.launch {
            try {
                val fw = runCatching { api.fetchTranscript(resolvedId, Engines.FASTER_WHISPER) }.getOrDefault(emptyList())
                val wx = runCatching { api.fetchTranscript(resolvedId, Engines.WHISPERX) }.getOrDefault(emptyList())
                if (fw.isNotEmpty()) transcripts[Engines.FASTER_WHISPER] = fw
                if (wx.isNotEmpty()) transcripts[Engines.WHISPERX] = wx
                mergedSegments = runCatching { api.fetchMergedTranscript(resolvedId) }.getOrDefault(emptyList())
            } finally {
                transcriptsLoading = false
            }
        }
    }

    // ---------- AI Vocal Rescue ----------
    var rescueState by mutableStateOf(com.studios3000.audioworkbench.data.RescueState())
        private set
    var rescueParams by mutableStateOf<com.studios3000.audioworkbench.data.RescueParams?>(null)
    var rescueBusy by mutableStateOf(false)
        private set
    var rescueError by mutableStateOf<String?>(null)
        private set
    private var rescuePoll: Job? = null

    /** Uploads the selected master if the backend has no job for it yet. */
    private suspend fun ensureJobId(): String {
        jobId?.let { return it }
        val recording = selectedRecording ?: error("Pick a recording in Library first")
        val id = api.createJob(recording.file)
        jobId = id
        return id
    }

    fun analyzeRescue() {
        if (rescueBusy) return
        rescueBusy = true
        rescueError = null
        viewModelScope.launch {
            try {
                val id = ensureJobId()
                val state = api.rescueAnalyze(id)
                rescueState = state
                rescueParams = state.params
                statusMessage = "AI analysis complete — settings populated"
            } catch (e: Exception) {
                rescueError = e.message ?: "Analysis failed"
            } finally {
                rescueBusy = false
            }
        }
    }

    fun renderRescue() {
        val params = rescueParams ?: run {
            rescueError = "Run the AI analysis first"
            return
        }
        if (rescueBusy) return
        rescueBusy = true
        rescueError = null
        viewModelScope.launch {
            try {
                val id = ensureJobId()
                api.rescueRender(id, params)
                rescuePoll?.cancel()
                while (true) {
                    val state = api.rescueState(id)
                    rescueState = state
                    if (state.status == "done" || state.status == "failed") {
                        if (state.status == "failed") rescueError = state.error ?: "Render failed"
                        break
                    }
                    delay(2000)
                }
            } catch (e: Exception) {
                rescueError = e.message ?: "Rescue failed"
            } finally {
                rescueBusy = false
            }
        }
    }

    fun playRescued() = playVersion(Engines.RESCUE, keepPosition = false)

    // ---------- Export / share ----------
    /** Downloads export.zip to a temp file; the caller writes it to a CreateDocument Uri. */
    suspend fun downloadExportZipToCache(): File? {
        val id = jobId ?: run {
            statusMessage = "Nothing to export yet — process a recording first"
            return null
        }
        return try {
            val dest = File(getApplication<Application>().cacheDir, "export-$id.zip")
            api.downloadExportZip(id, dest)
        } catch (e: Exception) {
            statusMessage = "Export failed: ${e.message}"
            null
        }
    }

    /** Downloads (or reuses) a version WAV in cache for the share sheet. */
    suspend fun cachedVersionFile(version: String): File? {
        val id = jobId ?: run {
            statusMessage = "Nothing to share yet — process a recording first"
            return null
        }
        return try {
            val dir = File(getApplication<Application>().cacheDir, "shared").apply { mkdirs() }
            val dest = File(dir, "$id-$version.wav")
            if (dest.exists() && dest.length() > 0) dest else api.downloadAudio(id, version, dest)
        } catch (e: Exception) {
            statusMessage = "Share download failed: ${e.message}"
            null
        }
    }

    override fun onCleared() {
        pollJob?.cancel()
        player.removeListener(playerListener)
        player.release()
        super.onCleared()
    }
}
