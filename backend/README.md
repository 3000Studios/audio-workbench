# 3000 Studios Audio Workbench — Legion backend

Stdlib-only Python job service that fronts the GPU audio toolchain.
The phone app talks to it over the tailnet/LAN; the original upload is
stored as `master.wav` and never modified.

## One-command start (Legion)

```
start-workbench.bat
```

or directly:

```
python workbench_server.py
```

Listens on `0.0.0.0:8770` (override with `WORKBENCH_PORT`).
Jobs live under `jobs/` next to the script (override with `WORKBENCH_HOME`).

## Engine wiring (environment)

| Variable | Meaning |
|---|---|
| `WORKBENCH_TOOLS` | Tools root probed for engines (default `D:\Tools` on Windows) |
| `WORKBENCH_CV_PYTHON` | Python for ClearerVoice-Studio (default: server python) |
| `WORKBENCH_SB_PYTHON` | Python for SpeechBrain/SepFormer (default: server python) |
| `WORKBENCH_FW_PYTHON` | Python for Faster-Whisper (default: server python) |
| `WORKBENCH_FW_MODEL` | Faster-Whisper model (default `large-v3`; GPU float16 when CUDA is present, CPU int8 fallback) |
| `WORKBENCH_WX_MODEL` | WhisperX model (default `large-v3`) |

Engines probed at `/health`: DeepFilterNet (`deepFilter` CLI),
ClearerVoice-Studio (`D:\Tools\ClearerVoice-Studio`), UVR via the
`audio-separator` CLI (UVR model family), SepFormer (SpeechBrain env),
Faster-Whisper, WhisperX, ffmpeg (spectrograms). Anything missing is
reported `unavailable` in job state — never faked.

## Processing model

`POST /jobs/{id}/process` fans out in parallel threads: each available
audio engine gets the untouched master and writes its own WAV;
transcribers run on the master; a same-size spectrogram PNG is rendered
per version with ffmpeg `showspectrumpic`. Cross-verification merges
the Faster-Whisper and WhisperX word streams: overlapping words that
agree are `confirmed`, disagreements and single-engine words are
`uncertain`, and gaps over 1.0 s with no words from either engine are
`inaudible`.
