package com.studios3000.audioworkbench.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Single networking entry point for the Legion backend.
 * Every call runs on Dispatchers.IO and throws IOException with a readable
 * message on failure — callers surface that as UI state, never crash.
 */
class ApiClient(private val baseUrlProvider: () -> String) {

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(300, TimeUnit.SECONDS)
        .build()

    private fun base(): String = baseUrlProvider().trim().trimEnd('/')

    private fun requestBuilder(path: String): Request.Builder =
        Request.Builder().url(base() + path)

    private fun execute(request: Request): okhttp3.Response {
        val response = client.newCall(request).execute()
        if (!response.isSuccessful) {
            val body = runCatching { response.body?.string() }.getOrNull().orEmpty()
            response.close()
            throw IOException("HTTP ${response.code}${if (body.isNotBlank()) ": ${body.take(200)}" else ""}")
        }
        return response
    }

    private suspend fun getJson(path: String): JSONObject = withContext(Dispatchers.IO) {
        execute(requestBuilder(path).get().build()).use { response ->
            val text = response.body?.string() ?: throw IOException("Empty response from $path")
            JSONObject(text)
        }
    }

    /** GET /health -> true when the backend answers {"ok":true}. */
    suspend fun health(): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val json = getJson("/health")
            json.optBoolean("ok", false)
        }.getOrDefault(false)
    }

    /** POST /jobs (multipart field "file") -> job_id. */
    suspend fun createJob(file: File): String = withContext(Dispatchers.IO) {
        val body = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart(
                "file",
                file.name,
                file.asRequestBody("audio/*".toMediaTypeOrNull())
            )
            .build()
        val request = requestBuilder("/jobs").post(body).build()
        execute(request).use { response ->
            val text = response.body?.string() ?: throw IOException("Empty response creating job")
            JSONObject(text).optString("job_id")
                .ifBlank { throw IOException("Backend did not return a job_id") }
        }
    }

    /** POST /jobs/{id}/process — kicks off the full engine chain. */
    suspend fun startProcess(jobId: String) = withContext(Dispatchers.IO) {
        val empty = "".toRequestBody("application/json".toMediaTypeOrNull())
        execute(requestBuilder("/jobs/$jobId/process").post(empty).build()).use { response ->
            response.body?.string() // drain
        }
    }

    /** GET /jobs/{id} -> parsed job status. */
    suspend fun getJob(jobId: String): JobStatus = withContext(Dispatchers.IO) {
        val json = getJson("/jobs/$jobId")
        val versions = parseEngineMap(json.optJSONObject("versions"))
        val transcripts = parseEngineMap(json.optJSONObject("transcripts"))
        JobStatus(
            id = json.optString("id", jobId),
            status = json.optString("status", "unknown"),
            versions = versions,
            transcripts = transcripts
        )
    }

    private fun parseEngineMap(obj: JSONObject?): Map<String, EngineStatus> {
        if (obj == null) return emptyMap()
        val out = LinkedHashMap<String, EngineStatus>()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val entry = obj.optJSONObject(key) ?: continue
            val progressRaw = entry.optDouble("progress", Double.NaN)
            val durationRaw = entry.optDouble("duration", Double.NaN)
            out[key] = EngineStatus(
                key = key,
                label = Engines.versionLabel(key),
                status = entry.optString("status", "queued"),
                progress = if (progressRaw.isNaN()) null else progressRaw.toFloat().coerceIn(0f, 1f),
                durationSec = if (durationRaw.isNaN()) null else durationRaw
            )
        }
        return out
    }

    fun audioUrl(jobId: String, version: String): String =
        "${base()}/jobs/$jobId/audio/$version"

    /** GET /jobs/{id}/spectrogram/{version}.png -> decoded Bitmap (null on any failure). */
    suspend fun fetchSpectrogram(jobId: String, version: String): Bitmap? =
        withContext(Dispatchers.IO) {
            runCatching {
                execute(requestBuilder("/jobs/$jobId/spectrogram/$version.png").get().build())
                    .use { response ->
                        val bytes = response.body?.bytes() ?: return@runCatching null
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                    }
            }.getOrNull()
        }

    /** GET /jobs/{id}/transcript/{engine} -> word list. */
    suspend fun fetchTranscript(jobId: String, engine: String): List<WordItem> =
        withContext(Dispatchers.IO) {
            val json = getJson("/jobs/$jobId/transcript/$engine")
            val arr = json.optJSONArray("words") ?: return@withContext emptyList()
            val out = ArrayList<WordItem>(arr.length())
            for (i in 0 until arr.length()) {
                val w = arr.optJSONObject(i) ?: continue
                out.add(
                    WordItem(
                        text = w.optString("w", ""),
                        startSec = w.optDouble("start", 0.0),
                        endSec = w.optDouble("end", 0.0),
                        probability = if (w.has("p")) w.optDouble("p") else null
                    )
                )
            }
            out
        }

    /** GET /jobs/{id}/transcript/merged -> cross-verified segments. */
    suspend fun fetchMergedTranscript(jobId: String): List<MergedSegment> =
        withContext(Dispatchers.IO) {
            val json = getJson("/jobs/$jobId/transcript/merged")
            val arr = json.optJSONArray("segments") ?: return@withContext emptyList()
            val out = ArrayList<MergedSegment>(arr.length())
            for (i in 0 until arr.length()) {
                val s = arr.optJSONObject(i) ?: continue
                out.add(
                    MergedSegment(
                        startSec = s.optDouble("start", 0.0),
                        endSec = s.optDouble("end", 0.0),
                        text = s.optString("text", ""),
                        classification = s.optString("class", "uncertain")
                    )
                )
            }
            out
        }

    /** GET /jobs/{id}/audio/{version} streamed to [dest]. Returns dest. */
    suspend fun downloadAudio(jobId: String, version: String, dest: File): File =
        withContext(Dispatchers.IO) {
            dest.parentFile?.mkdirs()
            execute(requestBuilder("/jobs/$jobId/audio/$version").get().build()).use { response ->
                val body = response.body ?: throw IOException("Empty audio response")
                body.byteStream().use { input ->
                    dest.outputStream().use { output -> input.copyTo(output) }
                }
            }
            dest
        }

    // ---------- AI Vocal Rescue ----------

    /** POST /jobs/{id}/rescue/analyze -> analysis + AI-chosen params. */
    suspend fun rescueAnalyze(jobId: String): RescueState = withContext(Dispatchers.IO) {
        val empty = "".toRequestBody("application/json".toMediaTypeOrNull())
        execute(requestBuilder("/jobs/$jobId/rescue/analyze").post(empty).build()).use { response ->
            parseRescue(JSONObject(response.body?.string() ?: "{}"))
        }
    }

    /** POST /jobs/{id}/rescue/render with the (possibly user-tuned) params. */
    suspend fun rescueRender(jobId: String, params: RescueParams) = withContext(Dispatchers.IO) {
        val bands = org.json.JSONArray()
        params.bandGainsDb.forEach { bands.put(it.toDouble()) }
        val freqs = org.json.JSONArray()
        params.bandFreqsHz.forEach { freqs.put(it) }
        val p = JSONObject()
            .put("hp_freq_hz", params.hpFreqHz)
            .put("band_freqs_hz", freqs)
            .put("band_gains_db", bands)
            .put("denoise_db", params.denoiseDb.toDouble())
            .put("gate_threshold_db", params.gateThresholdDb.toDouble())
            .put("comp_ratio", params.compRatio.toDouble())
            .put("comp_threshold_db", params.compThresholdDb.toDouble())
            .put("gain_db", params.gainDb.toDouble())
            .put("presence_db", (params.bandGainsDb.getOrNull(5) ?: 0f).toDouble())
            .put("clarity_db", (params.bandGainsDb.getOrNull(6) ?: 0f).toDouble())
        val body = JSONObject().put("params", p).toString()
            .toRequestBody("application/json".toMediaTypeOrNull())
        execute(requestBuilder("/jobs/$jobId/rescue/render").post(body).build()).use { response ->
            response.body?.string() // drain
        }
    }

    /** GET /jobs/{id}/rescue -> full rescue state incl. transcript words. */
    suspend fun rescueState(jobId: String): RescueState = withContext(Dispatchers.IO) {
        parseRescue(getJson("/jobs/$jobId/rescue"))
    }

    private fun parseRescue(json: JSONObject): RescueState {
        fun numMap(obj: JSONObject?): Map<String, Double> {
            if (obj == null) return emptyMap()
            val out = LinkedHashMap<String, Double>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                out[k] = obj.optDouble(k, Double.NaN)
            }
            return out.filterValues { !it.isNaN() }
        }
        val p = json.optJSONObject("params")
        val params = p?.let {
            val freqs = it.optJSONArray("band_freqs_hz")
            val gains = it.optJSONArray("band_gains_db")
            RescueParams(
                hpFreqHz = it.optInt("hp_freq_hz", 100),
                bandFreqsHz = (0 until (freqs?.length() ?: 0)).map { i -> freqs!!.optInt(i) }
                    .ifEmpty { listOf(60, 150, 300, 600, 1200, 2400, 4800, 9600) },
                bandGainsDb = (0 until (gains?.length() ?: 0)).map { i -> gains!!.optDouble(i).toFloat() }
                    .ifEmpty { List(8) { 0f } },
                denoiseDb = it.optDouble("denoise_db", 8.0).toFloat(),
                gateThresholdDb = it.optDouble("gate_threshold_db", -40.0).toFloat(),
                compRatio = it.optDouble("comp_ratio", 3.0).toFloat(),
                compThresholdDb = it.optDouble("comp_threshold_db", -26.0).toFloat(),
                gainDb = it.optDouble("gain_db", 0.0).toFloat()
            )
        }
        val words = ArrayList<WordItem>()
        val tx = json.optJSONObject("transcript")
        val warr = tx?.optJSONArray("words")
        if (warr != null) {
            for (i in 0 until warr.length()) {
                val w = warr.optJSONObject(i) ?: continue
                words.add(
                    WordItem(
                        text = w.optString("w", ""),
                        startSec = w.optDouble("start", 0.0),
                        endSec = w.optDouble("end", 0.0),
                        probability = if (w.has("p")) w.optDouble("p") else null
                    )
                )
            }
        }
        return RescueState(
            status = json.optString("status", "idle"),
            analysis = numMap(json.optJSONObject("analysis")),
            params = params,
            before = numMap(json.optJSONObject("before")),
            after = numMap(json.optJSONObject("after")),
            transcriptStatus = json.optString("transcript_status").ifBlank { null },
            words = words,
            error = json.optString("error").ifBlank { null }
        )
    }

    /** GET /jobs/{id}/export.zip streamed to [dest]. Returns dest. */
    suspend fun downloadExportZip(jobId: String, dest: File): File =
        withContext(Dispatchers.IO) {
            dest.parentFile?.mkdirs()
            execute(requestBuilder("/jobs/$jobId/export.zip").get().build()).use { response ->
                val body = response.body ?: throw IOException("Empty export response")
                body.byteStream().use { input ->
                    dest.outputStream().use { output -> input.copyTo(output) }
                }
            }
            dest
        }
}
