# 3000 Studios Audio Workbench

One unified phone app that absorbs 3K Audio and fronts the full
3000 Studios audio toolchain. The phone is the control, playback and
comparison surface; the heavy GPU engines run on the Legion backend.

## Pieces

- `app/` — Android app (Kotlin, Jetpack Compose, Media3 ExoPlayer).
  Screens: Library (import, master preserved untouched), Process
  (one-tap parallel fan-out with per-engine status), Compare (synced
  A/B playback with per-version gain + spectrograms with tap-to-seek),
  Words (Faster-Whisper vs WhisperX word timestamps + cross-verified
  merged view: confirmed / uncertain / inaudible), Export, and
  3K Tools (the absorbed 3K Audio module home in the new design).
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
