#!/usr/bin/env python3
"""
3000 Studios Audio Workbench — Legion backend job service.

Stdlib-only HTTP service (no pip dependencies for the server itself).
Engines are external tools invoked as subprocesses; each engine adapter
probes for its tool at health-check time and reports "unavailable"
honestly when the tool is not installed.

Endpoints:
  GET  /health
  POST /jobs                      (multipart form field "file") -> {"job_id"}
  POST /jobs/{id}/process         -> start parallel engine fan-out
  GET  /jobs/{id}                 -> job + per-version/per-engine status
  GET  /jobs/{id}/audio/{ver}     -> processed wav (master|clearvoice|uvr|sepformer|deepfilter)
  GET  /jobs/{id}/spectrogram/{ver}.png
  GET  /jobs/{id}/transcript/{engine}   (faster_whisper|whisperx) -> word timestamps
  GET  /jobs/{id}/transcript/merged     -> cross-verified segments
  GET  /jobs/{id}/export.zip
  POST /jobs/{id}/rescue/analyze  -> AI Vocal Rescue analysis + auto params
  POST /jobs/{id}/rescue/render   -> render rescued.wav from params (JSON body)
  GET  /jobs/{id}/rescue          -> rescue state (analysis, params, measures, words)

Original upload is stored as master.wav and NEVER modified.
"""
import io
import json
import os
import re
import shutil
import subprocess
import sys
import threading
import time
import uuid
import wave
import zipfile
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

ROOT = Path(os.environ.get("WORKBENCH_HOME", Path(__file__).resolve().parent))
JOBS = ROOT / "jobs"
JOBS.mkdir(parents=True, exist_ok=True)
PORT = int(os.environ.get("WORKBENCH_PORT", "8770"))

# Engine tool locations can be overridden by env; defaults probe D:\Tools on
# Windows (Legion) and PATH elsewhere.
TOOLS_DIR = os.environ.get("WORKBENCH_TOOLS", r"D:\Tools" if os.name == "nt" else "/opt/tools")


def _which(name):
    return shutil.which(name)


def probe_engines():
    """Return {engine: {"available": bool, "detail": str}} — honest probing."""
    engines = {}

    # DeepFilterNet: pip CLI `deepFilter`
    df = _which("deepFilter") or _which("deepfilter")
    engines["deepfilter"] = {"available": bool(df), "detail": df or "deepFilter CLI not on PATH"}

    # ClearerVoice-Studio: python package `clearvoice` in its folder under TOOLS_DIR
    cv_dir = Path(TOOLS_DIR) / "ClearerVoice-Studio"
    cv_ok = cv_dir.exists()
    engines["clearvoice"] = {
        "available": cv_ok,
        "detail": str(cv_dir) if cv_ok else f"not found at {cv_dir}",
    }

    # UVR: audio-separator CLI (the maintained CLI front-end for UVR models)
    # or the UVR GUI install folder (GUI alone is not scriptable -> unavailable).
    ausep = _which("audio-separator")
    uvr_dir = Path(TOOLS_DIR) / "UltimateVocalRemover"
    if ausep:
        engines["uvr"] = {"available": True, "detail": ausep}
    elif uvr_dir.exists():
        engines["uvr"] = {"available": False, "detail": "UVR GUI installed but no scriptable CLI (audio-separator) found"}
    else:
        engines["uvr"] = {"available": False, "detail": "UVR / audio-separator not found"}

    # SepFormer via SpeechBrain: python import probe is deferred to job time;
    # availability = a python env with speechbrain under TOOLS_DIR or PATH python.
    sb_dir = Path(TOOLS_DIR) / "sepformer"
    engines["sepformer"] = {
        "available": sb_dir.exists() or bool(_which("speechbrain")),
        "detail": str(sb_dir) if sb_dir.exists() else "speechbrain env not found",
    }

    # Faster-Whisper: python package in PATH python or a venv under TOOLS_DIR
    fw_ok = False
    fw_detail = "faster_whisper not importable by server python"
    try:
        import faster_whisper  # noqa: F401
        fw_ok = True
        fw_detail = "importable by server python"
    except Exception:
        fw_venv = Path(TOOLS_DIR) / "faster-whisper"
        if fw_venv.exists():
            fw_ok = True
            fw_detail = str(fw_venv)
    engines["faster_whisper"] = {"available": fw_ok, "detail": fw_detail}

    # WhisperX CLI
    wx = _which("whisperx")
    engines["whisperx"] = {"available": bool(wx), "detail": wx or "whisperx CLI not on PATH"}

    engines["ffmpeg"] = {"available": bool(_which("ffmpeg")), "detail": _which("ffmpeg") or "ffmpeg missing"}

    # AI Vocal Rescue: local DSP analysis (numpy) + ffmpeg render + FW transcript.
    try:
        import numpy  # noqa: F401
        import vocal_rescue  # noqa: F401
        engines["vocal_rescue"] = {"available": bool(_which("ffmpeg")),
                                   "detail": "numpy analysis + ffmpeg DSP (local)"}
    except Exception as e:
        engines["vocal_rescue"] = {"available": False, "detail": f"numpy/vocal_rescue missing: {e}"}
    return engines


# ---------------------------------------------------------------- job store

def job_dir(job_id):
    return JOBS / job_id


def load_state(job_id):
    p = job_dir(job_id) / "state.json"
    if not p.exists():
        return None
    return json.loads(p.read_text("utf-8"))


def save_state(job_id, state):
    p = job_dir(job_id) / "state.json"
    tmp = p.with_suffix(".tmp")
    tmp.write_text(json.dumps(state, indent=2), "utf-8")
    tmp.replace(p)


def wav_duration(path):
    try:
        with wave.open(str(path), "rb") as w:
            return round(w.getnframes() / float(w.getframerate()), 3)
    except Exception:
        return None


# ---------------------------------------------------------------- engines

def run(cmd, cwd=None, timeout=3600):
    return subprocess.run(cmd, cwd=cwd, capture_output=True, text=True, timeout=timeout)


def engine_deepfilter(job_id, src, outdir):
    out = outdir / "deepfilter.wav"
    r = run(["deepFilter", str(src), "-o", str(outdir)])
    # deepFilter writes <name>_DeepFilterNet2.wav style outputs; normalise.
    produced = sorted(outdir.glob("*DeepFilter*.wav")) or sorted(outdir.glob("*.wav"))
    produced = [p for p in produced if p.name != src.name]
    if produced:
        produced[0].replace(out)
        return out
    raise RuntimeError(f"deepFilter failed: {r.stderr[-500:]}")


def engine_clearvoice(job_id, src, outdir):
    """ClearerVoice-Studio speech enhancement via its clearvoice package."""
    cv_dir = Path(TOOLS_DIR) / "ClearerVoice-Studio"
    script = (
        "import sys; sys.path.insert(0, r'%s');"
        "from clearvoice import ClearVoice;"
        "cv = ClearVoice(task='speech_enhancement', model_names=['FRCRN_SE_16K']);"
        "out = cv(input_path=r'%s', online_write=False);"
        "cv.write(out, output_path=r'%s')"
    ) % (str(cv_dir / "clearvoice"), str(src), str(outdir / "clearvoice.wav"))
    py = os.environ.get("WORKBENCH_CV_PYTHON", sys.executable)
    r = run([py, "-c", script], cwd=str(cv_dir))
    out = outdir / "clearvoice.wav"
    if out.exists():
        return out
    raise RuntimeError(f"clearvoice failed: {r.stderr[-500:]}")


def engine_uvr(job_id, src, outdir):
    """Vocal isolation via audio-separator (UVR model family)."""
    r = run(["audio-separator", str(src), "--output_dir", str(outdir),
             "--output_format", "WAV", "--single_stem", "Vocals"])
    produced = [p for p in outdir.glob("*.wav") if "Vocal" in p.name]
    if produced:
        out = outdir / "uvr.wav"
        produced[0].replace(out)
        return out
    raise RuntimeError(f"audio-separator failed: {r.stderr[-500:]}")


def engine_sepformer(job_id, src, outdir):
    """Speaker separation via SpeechBrain SepFormer; writes speaker1 take."""
    script = (
        "from speechbrain.inference.separation import SepformerSeparation as Separator;"
        "import torchaudio;"
        "m = Separator.from_hparams(source='speechbrain/sepformer-whamr16k', savedir=r'%s');"
        "est = m.separate_file(path=r'%s');"
        "torchaudio.save(r'%s', est[:, :, 0].detach().cpu(), 16000)"
    ) % (str(outdir / "sb_cache"), str(src), str(outdir / "sepformer.wav"))
    py = os.environ.get("WORKBENCH_SB_PYTHON", sys.executable)
    r = run([py, "-c", script])
    out = outdir / "sepformer.wav"
    if out.exists():
        return out
    raise RuntimeError(f"sepformer failed: {r.stderr[-500:]}")


def transcribe_faster_whisper(job_id, src, outdir):
    model_name = os.environ.get("WORKBENCH_FW_MODEL", "large-v3")
    script = (
        "import json, subprocess;"
        "import numpy as np;"
        "_raw = subprocess.run(['ffmpeg','-v','error','-i', r'%s','-f','f32le','-ac','1','-ar','16000','-'], capture_output=True).stdout;"
        "_audio = np.frombuffer(_raw, dtype=np.float32);"
        "from faster_whisper import WhisperModel;"
        "import ctranslate2;"
        "_dev, _ct = ('cuda', 'float16') if ctranslate2.get_cuda_device_count() > 0 else ('cpu', 'int8');"
        "m = WhisperModel('%s', device=_dev, compute_type=_ct);"
        "segs, info = m.transcribe(_audio, word_timestamps=True);"
        "words = [];"
        "[words.append({'w': w.word.strip(), 'start': round(w.start,3), 'end': round(w.end,3), 'p': round(w.probability,3)})"
        " for s in segs for w in (s.words or [])];"
        "open(r'%s','w').write(json.dumps({'words': words, 'language': info.language}))"
    ) % (str(src), model_name, str(outdir / "faster_whisper.json"))
    py = os.environ.get("WORKBENCH_FW_PYTHON", sys.executable)
    r = run([py, "-c", script], timeout=7200)
    out = outdir / "faster_whisper.json"
    if out.exists():
        return out
    raise RuntimeError(f"faster-whisper failed: {r.stderr[-500:]}")


def transcribe_whisperx(job_id, src, outdir):
    r = run(["whisperx", str(src), "--output_dir", str(outdir), "--output_format", "json",
             "--model", os.environ.get("WORKBENCH_WX_MODEL", "large-v3"),
             "--device", "cuda", "--compute_type", "float16"])
    raw = outdir / (src.stem + ".json")
    if not raw.exists():
        raise RuntimeError(f"whisperx failed: {r.stderr[-500:]}")
    data = json.loads(raw.read_text("utf-8"))
    words = []
    for seg in data.get("segments", []):
        for w in seg.get("words", []):
            if "start" in w and "end" in w:
                words.append({"w": w.get("word", "").strip(),
                              "start": round(w["start"], 3), "end": round(w["end"], 3),
                              "p": round(w.get("score", 0.0), 3)})
    out = outdir / "whisperx.json"
    out.write_text(json.dumps({"words": words}), "utf-8")
    return out


AUDIO_ENGINES = {
    "clearvoice": engine_clearvoice,
    "uvr": engine_uvr,
    "sepformer": engine_sepformer,
    "deepfilter": engine_deepfilter,
}
TRANSCRIBERS = {
    "faster_whisper": transcribe_faster_whisper,
    "whisperx": transcribe_whisperx,
}


def make_spectrogram(src, png):
    """Same-size spectrogram PNG for any version via ffmpeg."""
    r = run(["ffmpeg", "-y", "-i", str(src),
             "-lavfi", "showspectrumpic=s=1024x256:legend=0:saturation=1",
             str(png)])
    if not png.exists():
        raise RuntimeError(f"spectrogram failed: {r.stderr[-300:]}")


def process_job(job_id):
    state = load_state(job_id)
    if not state:
        return
    jd = job_dir(job_id)
    master = jd / "master.wav"
    engines = probe_engines()
    state["status"] = "processing"
    save_state(job_id, state)

    def do_version(name, fn):
        st = load_state(job_id)
        st["versions"][name] = {"status": "running"}
        save_state(job_id, st)
        try:
            out = fn(job_id, master, jd)
            try:
                make_spectrogram(out, jd / f"spec_{name}.png")
            except Exception:
                pass
            st = load_state(job_id)
            st["versions"][name] = {"status": "done", "duration": wav_duration(out)}
            save_state(job_id, st)
        except Exception as e:  # honest failure, never faked
            st = load_state(job_id)
            st["versions"][name] = {"status": "failed", "error": str(e)[:400]}
            save_state(job_id, st)

    def do_transcript(name, fn):
        st = load_state(job_id)
        st["transcripts"][name] = {"status": "running"}
        save_state(job_id, st)
        try:
            fn(job_id, master, jd)
            st = load_state(job_id)
            st["transcripts"][name] = {"status": "done"}
            save_state(job_id, st)
        except Exception as e:
            st = load_state(job_id)
            st["transcripts"][name] = {"status": "failed", "error": str(e)[:400]}
            save_state(job_id, st)

    threads = []
    for name, fn in AUDIO_ENGINES.items():
        if engines.get(name, {}).get("available"):
            threads.append(threading.Thread(target=do_version, args=(name, fn), daemon=True))
        else:
            state["versions"][name] = {"status": "unavailable",
                                        "detail": engines.get(name, {}).get("detail", "")}
    for name, fn in TRANSCRIBERS.items():
        if engines.get(name, {}).get("available"):
            threads.append(threading.Thread(target=do_transcript, args=(name, fn), daemon=True))
        else:
            state["transcripts"][name] = {"status": "unavailable",
                                           "detail": engines.get(name, {}).get("detail", "")}
    save_state(job_id, state)
    for t in threads:
        t.start()
    for t in threads:
        t.join()
    st = load_state(job_id)
    st["status"] = "done"
    save_state(job_id, st)


# ------------------------------------------------------- AI Vocal Rescue

def _rescue_path(job_id):
    return job_dir(job_id) / "rescue.json"


def load_rescue(job_id):
    p = _rescue_path(job_id)
    if not p.exists():
        return {"status": "idle"}
    return json.loads(p.read_text("utf-8"))


def save_rescue(job_id, data):
    p = _rescue_path(job_id)
    tmp = p.with_suffix(".tmp")
    tmp.write_text(json.dumps(data, indent=2), "utf-8")
    tmp.replace(p)


def rescue_analyze(job_id):
    import vocal_rescue
    jd = job_dir(job_id)
    analysis, params = vocal_rescue.analyze(jd / "master.wav")
    data = {"status": "analyzed", "analysis": analysis, "params": params,
            "before": vocal_rescue.measure(jd / "master.wav")}
    save_rescue(job_id, data)
    return data


def rescue_render(job_id, params):
    import vocal_rescue
    jd = job_dir(job_id)
    data = load_rescue(job_id)
    data["status"] = "rendering"
    data["params"] = params
    save_rescue(job_id, data)
    try:
        out = jd / "rescue.wav"
        vocal_rescue.render(jd / "master.wav", params, out)
        try:
            make_spectrogram(out, jd / "spec_rescue.png")
        except Exception:
            pass
        data = load_rescue(job_id)
        data["after"] = vocal_rescue.measure(out)
        data["status"] = "transcribing"
        save_rescue(job_id, data)
        # Live transcription of the rescued vocal (local Faster-Whisper only).
        try:
            tx_dir = jd / "rescue_tx"
            tx_dir.mkdir(exist_ok=True)
            transcribe_faster_whisper(job_id, out, tx_dir)
            words = json.loads((tx_dir / "faster_whisper.json").read_text("utf-8"))
            data = load_rescue(job_id)
            data["transcript"] = words
            data["transcript_status"] = "done"
        except Exception as e:
            data = load_rescue(job_id)
            data["transcript_status"] = "unavailable"
            data["transcript_detail"] = str(e)[:300]
        data["status"] = "done"
        save_rescue(job_id, data)
        # Surface rescue as a comparable version in the job state.
        st = load_state(job_id)
        if st:
            st.setdefault("versions", {})["rescue"] = {
                "status": "done", "duration": wav_duration(out)}
            save_state(job_id, st)
    except Exception as e:
        data = load_rescue(job_id)
        data["status"] = "failed"
        data["error"] = str(e)[:400]
        save_rescue(job_id, data)


# ------------------------------------------------------- cross-verification

def _norm(w):
    return re.sub(r"[^a-z0-9']", "", w.lower())


def merged_transcript(job_id):
    jd = job_dir(job_id)
    def load(name):
        p = jd / f"{name}.json"
        if p.exists():
            return json.loads(p.read_text("utf-8")).get("words", [])
        return []
    a = load("faster_whisper")
    b = load("whisperx")
    if not a and not b:
        return {"segments": []}
    if not a or not b:
        src = a or b
        return {"segments": [{"start": w["start"], "end": w["end"], "text": w["w"],
                              "class": "uncertain"} for w in src]}
    used_b = set()
    merged_words = []
    for wa in a:
        best, best_ov = None, 0.0
        for i, wb in enumerate(b):
            ov = min(wa["end"], wb["end"]) - max(wa["start"], wb["start"])
            if ov > best_ov:
                best, best_ov = (i, wb), ov
        if best is not None and best_ov > 0:
            i, wb = best
            used_b.add(i)
            cls = "confirmed" if _norm(wa["w"]) == _norm(wb["w"]) else "uncertain"
            merged_words.append({"start": wa["start"], "end": wa["end"],
                                 "text": wa["w"], "class": cls})
        else:
            merged_words.append({"start": wa["start"], "end": wa["end"],
                                 "text": wa["w"], "class": "uncertain"})
    for i, wb in enumerate(b):
        if i not in used_b:
            merged_words.append({"start": wb["start"], "end": wb["end"],
                                 "text": wb["w"], "class": "uncertain"})
    merged_words.sort(key=lambda w: w["start"])
    # gaps > 1.0s between words = inaudible (silence / noise-only)
    segments = []
    prev_end = 0.0
    for w in merged_words:
        if w["start"] - prev_end > 1.0:
            segments.append({"start": round(prev_end, 3), "end": round(w["start"], 3),
                             "text": "", "class": "inaudible"})
        if segments and segments[-1]["class"] == w["class"] and w["start"] - segments[-1]["end"] < 0.6:
            segments[-1]["end"] = w["end"]
            segments[-1]["text"] = (segments[-1]["text"] + " " + w["text"]).strip()
        else:
            segments.append({"start": w["start"], "end": w["end"],
                             "text": w["text"], "class": w["class"]})
        prev_end = max(prev_end, w["end"])
    return {"segments": segments}


# ---------------------------------------------------------------- HTTP

def parse_multipart(body, content_type):
    m = re.search(r"boundary=(.+)$", content_type)
    if not m:
        return {}
    boundary = m.group(1).strip().strip('"').encode()
    parts = {}
    for chunk in body.split(b"--" + boundary):
        if b"\r\n\r\n" not in chunk:
            continue
        head, data = chunk.split(b"\r\n\r\n", 1)
        data = data.rstrip(b"\r\n-")
        nm = re.search(rb'name="([^"]+)"', head)
        if nm:
            parts[nm.group(1).decode()] = data
    return parts


class Handler(BaseHTTPRequestHandler):
    def log_message(self, fmt, *args):
        sys.stderr.write("%s - %s\n" % (self.address_string(), fmt % args))

    def _json(self, obj, code=200):
        body = json.dumps(obj).encode()
        self.send_response(code)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def _file(self, path, ctype):
        if not path.exists():
            return self._json({"error": "not found"}, 404)
        data = path.read_bytes()
        self.send_response(200)
        self.send_header("Content-Type", ctype)
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def do_GET(self):
        p = self.path.split("?")[0]
        if p == "/health":
            return self._json({"ok": True, "service": "3000 Studios Audio Workbench",
                               "engines": probe_engines()})
        m = re.match(r"^/jobs/([\w-]+)$", p)
        if m:
            st = load_state(m.group(1))
            return self._json(st) if st else self._json({"error": "no such job"}, 404)
        m = re.match(r"^/jobs/([\w-]+)/audio/(\w+)$", p)
        if m:
            f = job_dir(m.group(1)) / ("master.wav" if m.group(2) == "master"
                                       else f"{m.group(2)}.wav")
            return self._file(f, "audio/wav")
        m = re.match(r"^/jobs/([\w-]+)/spectrogram/(\w+)\.png$", p)
        if m:
            jd = job_dir(m.group(1))
            png = jd / f"spec_{m.group(2)}.png"
            if not png.exists():
                src = jd / ("master.wav" if m.group(2) == "master" else f"{m.group(2)}.wav")
                try:
                    make_spectrogram(src, png)
                except Exception as e:
                    return self._json({"error": str(e)[:200]}, 500)
            return self._file(png, "image/png")
        m = re.match(r"^/jobs/([\w-]+)/rescue$", p)
        if m:
            if not load_state(m.group(1)):
                return self._json({"error": "no such job"}, 404)
            return self._json(load_rescue(m.group(1)))
        m = re.match(r"^/jobs/([\w-]+)/transcript/merged$", p)
        if m:
            return self._json(merged_transcript(m.group(1)))
        m = re.match(r"^/jobs/([\w-]+)/transcript/(\w+)$", p)
        if m:
            return self._file(job_dir(m.group(1)) / f"{m.group(2)}.json", "application/json")
        m = re.match(r"^/jobs/([\w-]+)/export\.zip$", p)
        if m:
            jd = job_dir(m.group(1))
            buf = io.BytesIO()
            with zipfile.ZipFile(buf, "w", zipfile.ZIP_DEFLATED) as z:
                for f in sorted(jd.glob("*.wav")):
                    z.write(f, f.name)
                merged = merged_transcript(m.group(1))
                z.writestr("transcript-merged.json", json.dumps(merged, indent=2))
                lines = ["# Cross-verified transcript", ""]
                for s in merged["segments"]:
                    lines.append(f"[{s['start']:.2f} - {s['end']:.2f}] ({s['class']}) {s['text']}")
                z.writestr("transcript-merged.md", "\n".join(lines))
                for name in ("faster_whisper", "whisperx"):
                    f = jd / f"{name}.json"
                    if f.exists():
                        z.write(f, f"transcript-{name}.json")
            body = buf.getvalue()
            self.send_response(200)
            self.send_header("Content-Type", "application/zip")
            self.send_header("Content-Length", str(len(body)))
            self.end_headers()
            self.wfile.write(body)
            return
        return self._json({"error": "not found"}, 404)

    def do_POST(self):
        p = self.path.split("?")[0]
        if p == "/jobs":
            length = int(self.headers.get("Content-Length", "0"))
            body = self.rfile.read(length)
            parts = parse_multipart(body, self.headers.get("Content-Type", ""))
            data = parts.get("file")
            if not data:
                return self._json({"error": "no file field"}, 400)
            job_id = uuid.uuid4().hex[:12]
            jd = job_dir(job_id)
            jd.mkdir(parents=True)
            # Ingest fix (2026-12-21): uploads arrive as mp3/m4a/etc but were
            # stored verbatim as "master.wav" — a mislabeled file that broke
            # wav parsing and wav-expecting engines. Keep the original bytes,
            # then normalise to a real PCM WAV master via ffmpeg.
            raw = jd / "master_original"
            raw.write_bytes(data)
            conv = run(["ffmpeg", "-y", "-v", "error", "-i", str(raw),
                        "-ar", "44100", "-ac", "1", str(jd / "master.wav")])
            if not (jd / "master.wav").exists():
                # ffmpeg could not decode it — fall back to the raw bytes so
                # the job exists and the failure surfaces in processing.
                (jd / "master.wav").write_bytes(data)
            try:
                make_spectrogram(jd / "master.wav", jd / "spec_master.png")
            except Exception:
                pass
            state = {"id": job_id, "status": "uploaded",
                     "created": time.time(),
                     "versions": {"master": {"status": "done",
                                             "duration": wav_duration(jd / "master.wav")}},
                     "transcripts": {}}
            save_state(job_id, state)
            return self._json({"job_id": job_id})
        m = re.match(r"^/jobs/([\w-]+)/process$", p)
        if m:
            job_id = m.group(1)
            if not load_state(job_id):
                return self._json({"error": "no such job"}, 404)
            threading.Thread(target=process_job, args=(job_id,), daemon=True).start()
            return self._json({"ok": True, "job_id": job_id})
        m = re.match(r"^/jobs/([\w-]+)/rescue/analyze$", p)
        if m:
            job_id = m.group(1)
            if not load_state(job_id):
                return self._json({"error": "no such job"}, 404)
            try:
                return self._json(rescue_analyze(job_id))
            except Exception as e:
                return self._json({"error": str(e)[:300]}, 500)
        m = re.match(r"^/jobs/([\w-]+)/rescue/render$", p)
        if m:
            job_id = m.group(1)
            if not load_state(job_id):
                return self._json({"error": "no such job"}, 404)
            length = int(self.headers.get("Content-Length", "0"))
            body = self.rfile.read(length) if length else b"{}"
            try:
                params = json.loads(body or b"{}").get("params") or load_rescue(job_id).get("params")
            except Exception:
                params = None
            if not params:
                return self._json({"error": "no params — run analyze first"}, 400)
            threading.Thread(target=rescue_render, args=(job_id, params), daemon=True).start()
            return self._json({"ok": True, "job_id": job_id, "status": "rendering"})
        return self._json({"error": "not found"}, 404)


if __name__ == "__main__":
    print(f"Audio Workbench backend on :{PORT}, jobs at {JOBS}", flush=True)
    ThreadingHTTPServer(("0.0.0.0", PORT), Handler).serve_forever()
