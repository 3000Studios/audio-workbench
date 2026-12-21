#!/usr/bin/env python3
"""
AI Vocal Rescue — analysis + auto-parameter DSP for buried vocals.

Pipeline (all local, $0, no cloud APIs):
  1. Decode the master to 16 kHz mono float samples via ffmpeg.
  2. Analyse: frame RMS, long-term spectrum, per-band energies, noise-floor
     estimate (10th-percentile frame spectrum), vocal-band SNR estimate,
     subsonic/rumble energy, hiss energy, dynamic range.
  3. Judge: derive a full parameter set from the measurements —
     high-pass frequency, 8 peaking-band EQ gains, noise-reduction
     strength, gate threshold, compressor settings, presence/clarity
     boost, and make-up gain aimed at a target RMS.
  4. Render: one ffmpeg pass built FROM those parameters
     (highpass -> afftdn -> 8x equalizer -> compand -> volume -> limiter).
  5. Measure before/after and report both, honestly.

The parameter dict is plain JSON so the phone UI can populate its
sliders from it and send user-adjusted values back for the render.
"""
import json
import math
import subprocess
from pathlib import Path

import numpy as np

SR = 16000
BANDS_HZ = [60, 150, 300, 600, 1200, 2400, 4800, 9600]
TARGET_RMS_DBFS = -20.0   # rescued vocal target loudness (pre-limiter)
MAX_GAIN_DB = 36.0


def _decode(path):
    raw = subprocess.run(
        ["ffmpeg", "-v", "error", "-i", str(path), "-f", "f32le",
         "-ac", "1", "-ar", str(SR), "-"],
        capture_output=True).stdout
    return np.frombuffer(raw, dtype=np.float32).astype(np.float64)


def _db(x):
    return 20.0 * math.log10(max(float(x), 1e-12))


def _band_energy(freqs, power, lo, hi):
    m = (freqs >= lo) & (freqs < hi)
    return float(power[m].sum()) if m.any() else 0.0


def analyze(path):
    """Return (analysis_dict, params_dict) for an audio file."""
    x = _decode(path)
    if x.size < SR // 2:
        raise ValueError("audio too short to analyse (<0.5 s)")
    peak = float(np.max(np.abs(x)))
    rms = float(np.sqrt(np.mean(x ** 2)))

    # Frame analysis: 50 ms frames, 50% hop.
    frame = int(SR * 0.05)
    hop = frame // 2
    n_frames = max(1, (len(x) - frame) // hop)
    specs = []
    frame_rms = []
    for i in range(n_frames):
        seg = x[i * hop: i * hop + frame] * np.hanning(frame)
        spec = np.abs(np.fft.rfft(seg)) ** 2
        specs.append(spec)
        frame_rms.append(float(np.sqrt(np.mean(seg ** 2)) + 1e-12))
    specs = np.array(specs)
    freqs = np.fft.rfftfreq(frame, 1.0 / SR)
    mean_power = specs.mean(axis=0)
    noise_power = np.percentile(specs, 10, axis=0)  # quietest frames ~ noise
    frame_rms = np.array(frame_rms)

    total = float(mean_power.sum()) + 1e-20
    subsonic = _band_energy(freqs, mean_power, 5, 80) / total
    rumble = _band_energy(freqs, mean_power, 80, 200) / total
    vocal = _band_energy(freqs, mean_power, 300, 3400) / total
    presence = _band_energy(freqs, mean_power, 3400, 7000) / total
    hiss = _band_energy(freqs, mean_power, 7000, 8000) / total

    vocal_noise = _band_energy(freqs, noise_power, 300, 3400)
    # Speech is sparse: judge signal from the LOUDEST frames (p90 spectrum),
    # not the mean — the mean dilutes a sparse voice into the noise and
    # understated SNR badly in proof testing (2026-12-21).
    loud_power = np.percentile(specs, 90, axis=0)
    vocal_sig = max(_band_energy(freqs, loud_power, 300, 3400) - vocal_noise, 1e-20)
    snr_db = 10.0 * math.log10(vocal_sig / max(vocal_noise, 1e-20))

    p95 = float(np.percentile(frame_rms, 95))
    p10 = float(np.percentile(frame_rms, 10))
    dyn_db = _db(p95) - _db(p10)
    noise_floor_db = _db(p10)
    buried = TARGET_RMS_DBFS - _db(rms)  # how far below target the whole file sits

    # Vocal-level view: judge loudness/gate on a crude high-passed copy so a
    # loud rumble bed cannot masquerade as a loud vocal (first proof run:
    # total RMS said "fine" while the voice sat ~12 dB under the rumble).
    kernel = np.ones(80) / 80.0
    x_hp = x - np.convolve(x, kernel, mode="same")
    hp_frames = []
    for i in range(n_frames):
        seg = x_hp[i * hop: i * hop + frame]
        hp_frames.append(float(np.sqrt(np.mean(seg ** 2)) + 1e-12))
    hp_frames = np.array(hp_frames)
    hp_floor_db = _db(float(np.percentile(hp_frames, 10)))
    hp_dyn_db = _db(float(np.percentile(hp_frames, 95))) - hp_floor_db
    # Speaking-level estimate: p90 of high-passed frame RMS tracks the voice
    # while it is actually speaking (calibrated 2026-12-21 against a
    # known-level reference: p90 read -35.4 for a -37.6 RMS sparse voice;
    # the old band-share method read -43.4 and over-gained into the limiter).
    hp_p90_db = _db(float(np.percentile(hp_frames, 90)))
    vocal_rms_db = hp_p90_db - 3.0
    vocal_buried = TARGET_RMS_DBFS - vocal_rms_db

    analysis = {
        "duration_sec": round(len(x) / SR, 2),
        "peak_dbfs": round(_db(peak), 1),
        "rms_dbfs": round(_db(rms), 1),
        "vocal_band_share": round(vocal, 3),
        "subsonic_share": round(subsonic, 3),
        "rumble_share": round(rumble, 3),
        "presence_share": round(presence, 3),
        "hiss_share": round(hiss, 3),
        "vocal_snr_db_est": round(snr_db, 1),
        "dynamic_range_db": round(dyn_db, 1),
        "noise_floor_dbfs": round(noise_floor_db, 1),
        "buried_by_db": round(max(buried, 0.0), 1),
        "vocal_rms_dbfs_est": round(vocal_rms_db, 1),
        "vocal_buried_by_db": round(max(vocal_buried, 0.0), 1),
        "hp_noise_floor_dbfs": round(hp_floor_db, 1),
    }

    # ---------------- the judgment call ----------------
    # High-pass: heavy subsonic/rumble -> cut higher.
    if subsonic > 0.25 or rumble > 0.30:
        hp = 140
    elif subsonic > 0.10 or rumble > 0.18:
        hp = 100
    else:
        hp = 70

    # Per-band EQ: pull down rumble/hiss bands, lift the vocal body and
    # presence in proportion to how buried / how weak they measure.
    deficit = min(max(vocal_buried, 0.0), 24.0)    # 0..24, vocal-band based
    vocal_lift = min(3.0 + deficit * 0.30, 9.0)    # capped: hotter narrow
    # boosts rang and distorted in proof testing; +9 dB is the ceiling.
    gains = []
    for f in BANDS_HZ:
        if f <= 60:
            g = -9.0 if subsonic > 0.15 else -4.0
        elif f <= 150:
            g = -5.0 if rumble > 0.20 else -2.0
        elif f in (300, 600):
            g = vocal_lift * 0.8
        elif f in (1200, 2400):
            g = vocal_lift
        elif f == 4800:
            g = vocal_lift * 0.6 + (2.0 if presence < 0.05 else 0.0)
        else:  # 9600 — air vs hiss
            g = -4.0 if hiss > 0.06 else 1.5
        gains.append(round(float(max(-12.0, min(12.0, g))), 1))

    # Noise reduction: stronger when the estimated vocal SNR is poor.
    nr_db = float(max(4.0, min(24.0, 18.0 - snr_db))) if snr_db < 18 else 4.0
    # Gate: just above the HIGH-PASSED noise floor (the floor the gate will
    # actually see after the high-pass stage runs first in the chain).
    gate_db = round(hp_floor_db + 6.0, 1)
    # Compression: wide dynamic range -> firmer squeeze.
    ratio = round(float(max(2.0, min(8.0, max(dyn_db, hp_dyn_db) / 4.0))), 1)
    # Make-up gain: lift the VOCAL to target, capped; EQ lift adds some.
    gain_db = round(float(max(0.0, min(MAX_GAIN_DB, vocal_buried))), 1)

    params = {
        "hp_freq_hz": hp,
        "band_gains_db": gains,
        "band_freqs_hz": BANDS_HZ,
        "denoise_db": round(nr_db, 1),
        "gate_threshold_db": gate_db,
        "comp_ratio": ratio,
        "comp_threshold_db": round(TARGET_RMS_DBFS - 6.0, 1),
        "gain_db": gain_db,
        "presence_db": gains[5],          # 2400 Hz band mirrors presence slider
        "clarity_db": gains[6],           # 4800 Hz band mirrors clarity slider
    }
    return analysis, params


def render(src, params, out_path):
    """Render the rescued WAV from (possibly user-adjusted) params."""
    filters = [f"highpass=f={int(params['hp_freq_hz'])}"]
    nr = float(params.get("denoise_db", 0.0))
    if nr > 0.5:
        filters.append(f"afftdn=nr={nr:.1f}:nf=-25")
    for f, g in zip(params["band_freqs_hz"], params["band_gains_db"]):
        if abs(float(g)) >= 0.1:
            filters.append(f"equalizer=f={f}:width_type=o:width=1:g={float(g):.1f}")
    thr = float(params["comp_threshold_db"])
    ratio = float(params["comp_ratio"])
    filters.append(
        f"acompressor=threshold={10 ** (thr / 20.0):.4f}:ratio={ratio:.1f}:"
        f"attack=5:release=200:makeup=1:knee=6"
    )
    gate = float(params["gate_threshold_db"])
    filters.append(f"agate=threshold={10 ** (gate / 20.0):.5f}:ratio=2:attack=2:release=120")
    gain = float(params["gain_db"])
    if abs(gain) >= 0.1:
        filters.append(f"volume={gain:.1f}dB")
    filters.append("alimiter=limit=0.94")
    cmd = ["ffmpeg", "-y", "-v", "error", "-i", str(src), "-af", ",".join(filters),
           "-ar", "44100", "-ac", "1", str(out_path)]
    r = subprocess.run(cmd, capture_output=True, text=True)
    if not Path(out_path).exists():
        raise RuntimeError(f"rescue render failed: {r.stderr[-400:]}")
    # Headroom guard: if the limiter had to crush peaks (peak > -1 dBFS),
    # back the make-up gain off by the overshoot and render once more —
    # a limiter-squashed vocal transcribes worse than a slightly quieter one.
    try:
        peak_db = _db(float(np.max(np.abs(_decode(out_path)))))
        if peak_db > -1.0 and gain > 1.0:
            params2 = dict(params)
            params2["gain_db"] = round(gain - (peak_db + 1.0) - 1.0, 1)
            return render(src, params2, out_path)
    except Exception:
        pass
    return out_path


def measure(path):
    x = _decode(path)
    if x.size == 0:
        return {}
    frame = int(SR * 0.05)
    hop = frame // 2
    specs, fr = [], []
    for i in range(max(1, (len(x) - frame) // hop)):
        seg = x[i * hop: i * hop + frame] * np.hanning(frame)
        specs.append(np.abs(np.fft.rfft(seg)) ** 2)
        fr.append(float(np.sqrt(np.mean(seg ** 2)) + 1e-12))
    specs = np.array(specs)
    freqs = np.fft.rfftfreq(frame, 1.0 / SR)
    loud_power = np.percentile(specs, 90, axis=0)
    noise_power = np.percentile(specs, 10, axis=0)
    vn = _band_energy(freqs, noise_power, 300, 3400)
    vs = max(_band_energy(freqs, loud_power, 300, 3400) - vn, 1e-20)
    return {
        "rms_dbfs": round(_db(float(np.sqrt(np.mean(x ** 2)))), 1),
        "peak_dbfs": round(_db(float(np.max(np.abs(x)))), 1),
        "vocal_snr_db_est": round(10.0 * math.log10(vs / max(vn, 1e-20)), 1),
    }


if __name__ == "__main__":
    import sys
    a, p = analyze(sys.argv[1])
    print(json.dumps({"analysis": a, "params": p}, indent=2))
