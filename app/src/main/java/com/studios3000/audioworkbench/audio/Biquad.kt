package com.studios3000.audioworkbench.audio

import com.studios3000.audioworkbench.data.EqParams
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * One RBJ-cookbook biquad section (Direct Form I, double precision).
 * Coefficients are immutable per instance; [freshCopy] makes a zero-state
 * copy with the same coefficients for another channel.
 */
class Biquad(
    var b0: Double,
    var b1: Double,
    var b2: Double,
    var a1: Double,
    var a2: Double
) {
    private var x1 = 0.0
    private var x2 = 0.0
    private var y1 = 0.0
    private var y2 = 0.0

    fun reset() {
        x1 = 0.0; x2 = 0.0; y1 = 0.0; y2 = 0.0
    }

    /** Adopts [other]'s coefficients but keeps this section's filter state. */
    fun setCoefficientsFrom(other: Biquad) {
        b0 = other.b0; b1 = other.b1; b2 = other.b2
        a1 = other.a1; a2 = other.a2
    }

    fun freshCopy(): Biquad = Biquad(b0, b1, b2, a1, a2)

    fun process(x: Double): Double {
        val y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
        x2 = x1; x1 = x
        y2 = y1; y1 = y
        return y
    }

    /** |H(e^jw)| with w in radians/sample. Used to draw the real response curve. */
    fun magnitude(w: Double): Double {
        val cosW = cos(w)
        val cos2W = cos(2.0 * w)
        val sinW = sin(w)
        val sin2W = sin(2.0 * w)
        val numR = b0 + b1 * cosW + b2 * cos2W
        val numI = -b1 * sinW - b2 * sin2W
        val denR = 1.0 + a1 * cosW + a2 * cos2W
        val denI = -a1 * sinW - a2 * sin2W
        val den = denR * denR + denI * denI
        if (den <= 0.0) return 1.0
        return sqrt((numR * numR + numI * numI) / den)
    }

    companion object {
        fun passthrough(): Biquad = Biquad(1.0, 0.0, 0.0, 0.0, 0.0)

        fun peaking(sampleRate: Double, freq: Double, q: Double, gainDb: Double): Biquad {
            val bigA = 10.0.pow(gainDb / 40.0)
            val w0 = 2.0 * PI * freq / sampleRate
            val alpha = sin(w0) / (2.0 * q)
            val cosW0 = cos(w0)
            val a0 = 1.0 + alpha / bigA
            return Biquad(
                b0 = (1.0 + alpha * bigA) / a0,
                b1 = (-2.0 * cosW0) / a0,
                b2 = (1.0 - alpha * bigA) / a0,
                a1 = (-2.0 * cosW0) / a0,
                a2 = (1.0 - alpha / bigA) / a0
            )
        }

        fun highPass(sampleRate: Double, freq: Double, q: Double): Biquad {
            val w0 = 2.0 * PI * freq / sampleRate
            val alpha = sin(w0) / (2.0 * q)
            val cosW0 = cos(w0)
            val a0 = 1.0 + alpha
            return Biquad(
                b0 = ((1.0 + cosW0) / 2.0) / a0,
                b1 = (-(1.0 + cosW0)) / a0,
                b2 = ((1.0 + cosW0) / 2.0) / a0,
                a1 = (-2.0 * cosW0) / a0,
                a2 = (1.0 - alpha) / a0
            )
        }

        fun lowPass(sampleRate: Double, freq: Double, q: Double): Biquad {
            val w0 = 2.0 * PI * freq / sampleRate
            val alpha = sin(w0) / (2.0 * q)
            val cosW0 = cos(w0)
            val a0 = 1.0 + alpha
            return Biquad(
                b0 = ((1.0 - cosW0) / 2.0) / a0,
                b1 = (1.0 - cosW0) / a0,
                b2 = ((1.0 - cosW0) / 2.0) / a0,
                a1 = (-2.0 * cosW0) / a0,
                a2 = (1.0 - alpha) / a0
            )
        }
    }
}

/**
 * Builds the full filter chain for [EqParams] and evaluates the combined
 * frequency response. Shared by the audio processor (real DSP) and the EQ
 * screen (the curve it draws is the chain's actual response, not a sketch).
 *
 * Chain order: high-pass -> 10 peaking bands -> low-pass. Preamp is applied
 * separately as a linear gain. A 24 dB/oct slope is two cascaded sections
 * with 4th-order Butterworth Q values.
 */
object EqChain {

    private const val Q_BUTTER_2ND = 0.7071067811865476
    private const val Q_BUTTER_4TH_A = 0.541196100146147
    private const val Q_BUTTER_4TH_B = 1.306562964876377

    fun buildSections(params: EqParams, sampleRate: Int): List<Biquad> {
        if (sampleRate <= 0) return emptyList()
        val sr = sampleRate.toDouble()
        val nyquistGuard = sr * 0.45
        val sections = mutableListOf<Biquad>()

        if (params.hpEnabled) {
            val f = params.hpFreqHz.toDouble().coerceIn(10.0, nyquistGuard)
            if (params.hpSlopeDb >= 24) {
                sections += Biquad.highPass(sr, f, Q_BUTTER_4TH_A)
                sections += Biquad.highPass(sr, f, Q_BUTTER_4TH_B)
            } else {
                sections += Biquad.highPass(sr, f, Q_BUTTER_2ND)
            }
        }

        params.bandGainsDb.forEachIndexed { index, gainDb ->
            if (gainDb != 0f && index < EqParams.BAND_FREQUENCIES_HZ.size) {
                val f = EqParams.BAND_FREQUENCIES_HZ[index].toDouble().coerceAtMost(nyquistGuard)
                sections += Biquad.peaking(sr, f, EqParams.BAND_Q, gainDb.toDouble())
            }
        }

        if (params.lpEnabled) {
            val f = params.lpFreqHz.toDouble().coerceIn(100.0, nyquistGuard)
            if (params.lpSlopeDb >= 24) {
                sections += Biquad.lowPass(sr, f, Q_BUTTER_4TH_A)
                sections += Biquad.lowPass(sr, f, Q_BUTTER_4TH_B)
            } else {
                sections += Biquad.lowPass(sr, f, Q_BUTTER_2ND)
            }
        }

        return sections
    }

    /** Combined response in dB (filters + preamp) at [freqHz]. */
    fun responseDb(params: EqParams, sampleRate: Int, freqHz: Double): Double {
        if (!params.enabled || sampleRate <= 0) return 0.0
        val w = 2.0 * PI * freqHz / sampleRate.toDouble()
        var mag = 10.0.pow(params.preampDb.toDouble() / 20.0)
        for (section in buildSections(params, sampleRate)) {
            mag *= section.magnitude(w)
        }
        if (mag <= 0.0) return -60.0
        return 20.0 * log10(mag)
    }
}
