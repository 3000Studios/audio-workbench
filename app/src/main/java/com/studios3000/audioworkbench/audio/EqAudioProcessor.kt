package com.studios3000.audioworkbench.audio

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import com.studios3000.audioworkbench.data.EqParams
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.ArrayDeque
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.tanh

/**
 * Media3 [AudioProcessor] that runs the EQ/filter chain on the actual PCM
 * stream ExoPlayer plays — preamp -> high-pass -> 10 peaking bands ->
 * low-pass -> soft clip. Inserted into the player's audio sink, so every
 * version auditioned in Compare is heard through the current EQ settings.
 *
 * Parameters arrive from the UI thread through an [AtomicReference]; the
 * audio thread picks them up on the next buffer and updates biquad
 * coefficients in place (filter state is preserved, so dragging a slider
 * does not restart the filters). When the EQ is off or neutral the input
 * is copied through untouched.
 *
 * Supports PCM 16-bit and PCM float, 1–8 channels, any sample rate.
 */
@UnstableApi
class EqAudioProcessor : AudioProcessor {

    private val pendingParams = AtomicReference(EqParams())

    private var inputFormat: AudioProcessor.AudioFormat = AudioProcessor.AudioFormat.NOT_SET
    private val outputQueue = ArrayDeque<ByteBuffer>()
    private var streamEnded = false

    private var builtParams: EqParams? = null
    private var builtGain = 1.0
    private var builtSampleRate = -1
    private var builtChannels = -1
    private var channelChains: Array<Array<Biquad>> = emptyArray()
    private var preampLinear = 1.0

    /** Called from the UI thread whenever the EQ settings change. */
    fun setParams(params: EqParams) {
        pendingParams.set(params)
    }

    /**
     * Per-version playback gain (0f..2f) from Compare. Applied inside the
     * PCM chain so gains ABOVE 100% actually amplify — ExoPlayer's own
     * volume caps at 1.0, which silently ate the top half of the slider
     * before this stage existed (diagnosed 2026-12-21).
     */
    @Volatile
    var playbackGainLinear: Double = 1.0

    fun setPlaybackGain(gain: Float) {
        playbackGainLinear = gain.coerceIn(0f, 2f).toDouble()
    }

    fun currentParams(): EqParams = pendingParams.get()

    override fun configure(
        inputAudioFormat: AudioProcessor.AudioFormat
    ): AudioProcessor.AudioFormat {
        val encoding = inputAudioFormat.encoding
        if ((encoding != C.ENCODING_PCM_16BIT && encoding != C.ENCODING_PCM_FLOAT) ||
            inputAudioFormat.sampleRate <= 0 ||
            inputAudioFormat.channelCount !in 1..8
        ) {
            throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        }
        inputFormat = inputAudioFormat
        builtParams = null // force a chain rebuild for the new stream format
        return inputAudioFormat
    }

    override fun isActive(): Boolean = inputFormat.sampleRate > 0

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return
        val params = pendingParams.get()
        val out = ByteBuffer.allocateDirect(remaining).order(ByteOrder.nativeOrder())

        if ((!params.isAudible() && playbackGainLinear == 1.0) || inputFormat.sampleRate <= 0) {
            out.put(inputBuffer.duplicate())
            out.flip()
            outputQueue.addLast(out)
            return
        }

        ensureChain(params)
        val channels = inputFormat.channelCount
        val start = inputBuffer.position()
        when (inputFormat.encoding) {
            C.ENCODING_PCM_16BIT -> {
                val src = inputBuffer.duplicate().order(ByteOrder.LITTLE_ENDIAN)
                val bytesPerFrame = 2 * channels
                val frames = remaining / bytesPerFrame
                for (frame in 0 until frames) {
                    val base = start + frame * bytesPerFrame
                    for (ch in 0 until channels) {
                        val raw = src.getShort(base + ch * 2).toDouble() / 32768.0
                        val clipped = softClip(processSample(raw, ch)).coerceIn(-1.0, 1.0)
                        out.putShort(base - start + ch * 2, (clipped * 32767.0).toInt().toShort())
                    }
                }
                copyTrailingBytes(inputBuffer, out, frames * bytesPerFrame, remaining)
            }
            C.ENCODING_PCM_FLOAT -> {
                val src = inputBuffer.duplicate().order(ByteOrder.LITTLE_ENDIAN)
                val bytesPerFrame = 4 * channels
                val frames = remaining / bytesPerFrame
                for (frame in 0 until frames) {
                    val base = start + frame * bytesPerFrame
                    for (ch in 0 until channels) {
                        val raw = src.getFloat(base + ch * 4).toDouble()
                        val clipped = softClip(processSample(raw, ch)).coerceIn(-1.0, 1.0)
                        out.putFloat(base - start + ch * 4, clipped.toFloat())
                    }
                }
                copyTrailingBytes(inputBuffer, out, frames * bytesPerFrame, remaining)
            }
            else -> {
                out.put(inputBuffer.duplicate())
            }
        }
        outputQueue.addLast(out)
    }

    override fun getOutput(): ByteBuffer {
        while (true) {
            val head = outputQueue.peekFirst() ?: return AudioProcessor.EMPTY_BUFFER
            if (head.hasRemaining()) return head
            outputQueue.pollFirst()
        }
    }

    override fun queueEndOfStream() {
        streamEnded = true
    }

    override fun isEnded(): Boolean {
        if (!streamEnded) return false
        while (true) {
            val head = outputQueue.peekFirst() ?: return true
            if (head.hasRemaining()) return false
            outputQueue.pollFirst()
        }
    }

    override fun flush() {
        outputQueue.clear()
        streamEnded = false
        for (chain in channelChains) for (section in chain) section.reset()
    }

    override fun reset() {
        flush()
        inputFormat = AudioProcessor.AudioFormat.NOT_SET
        builtParams = null
        channelChains = emptyArray()
    }

    // ---------- internals ----------

    private fun processSample(x: Double, channel: Int): Double {
        var y = x * preampLinear
        val chain = channelChains[channel]
        for (section in chain) y = section.process(y)
        return y
    }

    /** Soft knee above 0.9 so boosted bands saturate instead of hard-clipping. */
    private fun softClip(x: Double): Double {
        val ax = abs(x)
        if (ax <= 0.9) return x
        val sign = if (x < 0) -1.0 else 1.0
        return sign * (0.9 + 0.1 * tanh((ax - 0.9) / 0.1))
    }

    private fun ensureChain(params: EqParams) {
        val format = inputFormat
        if (builtParams == params && builtGain == playbackGainLinear &&
            builtSampleRate == format.sampleRate &&
            builtChannels == format.channelCount &&
            channelChains.isNotEmpty()
        ) {
            return
        }
        val template = EqChain.buildSections(params, format.sampleRate)
        preampLinear = 10.0.pow(params.preampDb.toDouble() / 20.0) * playbackGainLinear
        val existing = channelChains
        channelChains = if (existing.size == format.channelCount &&
            existing.all { it.size == template.size }
        ) {
            // Same shape: update coefficients in place, keep filter state.
            for (chain in existing) {
                for (i in chain.indices) chain[i].setCoefficientsFrom(template[i])
            }
            existing
        } else {
            Array(format.channelCount) { template.map { it.freshCopy() }.toTypedArray() }
        }
        builtParams = params
        builtGain = playbackGainLinear
        builtSampleRate = format.sampleRate
        builtChannels = format.channelCount
    }

    private fun copyTrailingBytes(input: ByteBuffer, out: ByteBuffer, from: Int, total: Int) {
        if (from >= total) return
        val src = input.duplicate()
        val start = input.position()
        for (i in from until total) {
            out.put(i, src.get(start + i))
        }
    }
}
