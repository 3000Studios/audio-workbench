# 3000 Studios Audio Workbench

One unified phone app that absorbs 3K Audio and fronts the full
3000 Studios audio toolchain. The phone is the control, playback and
comparison surface; the heavy GPU engines run on the Legion backend.

## Pieces

- `app/` — Android app (Kotlin, Jetpack Compose, Media3 ExoPlayer).
  Screens: Library (import, master preserved untouched), Process
  (one-tap parallel fan-out with per-engine status), Compare (synced
  A/B playback with per-version gain + spectrograms with tap-to-seek),
  EQ (touch EQ + HP/LP + presets), **AI Vocal Rescue** (v1.2.0, below),
  Words (Faster-Whisper vs WhisperX word timestamps + cross-verified
  merged view: confirmed / uncertain / inaudible), Export, and
  3K Tools (consolidated 3K Audio modules: native Chromatic Tuner +
  Noise Machine on-device, engine tools routed to their real screens —
  see `CONSOLIDATION.md`).

## AI Vocal Rescue (v1.2.0)

`backend/vocal_rescue.py` — all-local analysis + DSP, no cloud APIs.
It decodes the master, measures per-band energy, subsonic masking,
vocal-band SNR and speaking level, then JUDGES a full parameter set
(high-pass, 8-band EQ, denoise, gate, compressor, make-up gain) and
returns it to the app, which populates every slider with the AI's
values. The user fine-tunes, renders (one ffmpeg pass built from the
params, with a limiter-headroom guard), and gets before/after
measurements plus a Faster-Whisper transcript of the rescued vocal
with word-by-word live highlighting during playback.
Endpoints: `POST /jobs/{id}/rescue/analyze`, `POST /jobs/{id}/rescue/render`,
`GET /jobs/{id}/rescue`; the result is also a Compare version (`rescue`).
Proof run: `proof-2026-12-21/`.
- `backend/` — stdlib-only Python job service for the Legion
  (RTX 4070). Fans one upload out in parallel to ClearerVoice-Studio,
  Ultimate Vocal Remover (via audio-separator), SepFormer
  (SpeechBrain), DeepFilterNet, Faster-Whisper large-v3 and WhisperX.
  Engines that are not installed report `unavailable` — never faked.
  See `backend/README.md` for the one-command start.

## Build

APK is built by GitHub Actions (`.github/workflows/build-apk.yml`,
Gradle 8.7, JDK 17, `assembleDebug`) and published as the
`audio-workbench-apk` artifact.

## Backend contract

`GET /health` · `POST /jobs` (multipart `file`) · `POST /jobs/{id}/process` ·
`GET /jobs/{id}` · `GET /jobs/{id}/audio/{version}` ·
`GET /jobs/{id}/spectrogram/{version}.png` ·
`GET /jobs/{id}/transcript/{engine}` · `GET /jobs/{id}/transcript/merged` ·
`GET /jobs/{id}/export.zip`
