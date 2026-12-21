# 3K Audio → Audio Workbench — Consolidation Map (2026-12-21)

One app (`com.studios3000.audioworkbench`), one repo (this one). Every
feature found across the 3K Audio sprawl, where it came from, and where
it lives now. Sources inventoried: `3k-audio-app` (web merge),
`3k-audio-clean-build`, `3k-audio-repo`, `3k-audio-upgrade`,
`audio-cleanup`, `audio-pipeline`, `audio-rescue`, `motionaudio-3000`,
the Muse spaces (frequency-isolator, voice-changer, noise-machine,
equalizer), Tuner mega-app v13, SubSonic Live Mic Amplifier,
Live Mic Monitor, and the Dec 4 inventory
(`goals/custom-tuner-live-transcriber-and-eq-app/hidden_files/3K-AUDIO-INVENTORY-2026-12-04.md`).

| Feature | Source | Now lives in Audio Workbench |
|---|---|---|
| Chromatic tuner (autocorrelation pitch, note + cents) | Tuner mega-app v13 | **3K Tools → Chromatic Tuner** (native, on-device mic) |
| 8-band parametric EQ, notch/peak/HP/LP/shelf, Q | Tuner v13 + standalone Equalizer space (10-band) | **EQ tab** — touch EQ curve, HP/LP with slopes, presets (v1.1.0) |
| Live transcriber (speech → timestamped words) | Tuner v13 Live Transcriber + audio-pipeline | **Words tab** (Faster-Whisper vs WhisperX + merged cross-verified view) + **Rescue live transcript** |
| Frequency Isolator (file-based isolation) | frequency-isolator space | **Rescue EQ + UVR isolation** (Process → Compare) and the Rescue band EQ |
| Voice Changer (42 voices + soundboard) | voice-changer space / LiveMicStudio | Engine-side voice work stays in **Process** (ClearerVoice/SepFormer takes); the 42-voice preset bank was a web-audio toy set — not ported as presets, see Retirement notes |
| Noise Machine (white/pink/brown) | noise-machine space | **3K Tools → Noise Machine** (native, on-device AudioTrack) |
| Vocal isolation (UVR) | 3K-Audio / UVR | **Process** engine `uvr`, A/B in **Compare** |
| Speech extraction (ClearerVoice) | ClearerVoice-Studio | **Process** engine `clearvoice` |
| Speaker separation (SepFormer) | SpeechBrain | **Process** engine `sepformer` |
| Noise suppression (DeepFilterNet) | DeepFilterNet | **Process** engine `deepfilter` |
| Parallel engine fan-out, per-engine status | Dec 20 unified design | **Process tab** |
| Synced A/B playback, per-version gain 0–200% | Dec 20 unified design | **Compare tab** (gain bug fixed 2026-12-21: >100% now really amplifies) |
| Spectrograms with tap-to-seek | Dec 20 unified design | **Compare tab** (per version, incl. Rescue) |
| Masters preserved untouched + export.zip | Dec 20 unified design | **Library / Export tabs** |
| Subsonic / buried-vocal amplification | SubSonic Live Mic Amplifier v3 + audio-rescue | **NEW: AI Vocal Rescue tab** — analysis-driven auto params, DSP rescue, live transcript (backend `vocal_rescue.py`) |
| Live mic monitor / bone-conduction / friction pickup | Live Mic Monitor, 3K Audio v4.3.0 Friction Pickup | Not ported: device-hardware DSP from the jadx-reconstructed 3K-Audio tree (execution-risk hold on that clone). Candidate for a future native port with Boss approval |
| AI Auto Clean pass | Tuner v13 | Superseded by **AI Vocal Rescue** analysis + the engine chain |

## Retirement candidates (NOT deleted — Boss decision)
- `~/workspace/3k-audio-app/` (web merge — superseded by the native app)
- `~/workspace/3k-audio-clean-build/`, `~/workspace/3k-audio-repo/`,
  `~/workspace/3k-audio-upgrade/` (jadx-reconstructed trees; execution-risk hold)
- `~/workspace/audio-cleanup/`, `~/workspace/audio-rescue/` (one-off job folders)
- `~/workspace/audio-pipeline/` (UBox transcription lane — server-side, still a lane, not app code)
- `~/workspace/motionaudio-3000/` (separate experiment)
- Muse spaces: frequency-isolator, voice-changer, noise-machine, equalizer
  (features folded in above; spaces themselves untouched)
