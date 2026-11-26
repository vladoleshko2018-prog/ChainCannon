"""Chain Cannon audio sourcing, step 1 of 2: license check, cleaning and slicing. Rerunnable; the recordings are only read.

Run from the project root:   python tools/audio/process-chain-sounds.py [--ref PATH]
Needs:                       pip install numpy scipy soundfile
Then:                        python tools/audio/build-chain-sounds.py

Input (--ref, default <project>/reference/audio, else <project>/../reference/audio):
  SOURCES.csv               file,URL,author,license  (file relative to the reference/audio folder)
  my-recordings/<role>/     your own recordings: the build prefers them over raw/
  raw/<role>/[<sub>/]       collected recordings; a file's slice role is the folder that holds it (raw/grab/grab_attach/x.wav: grab_attach)

License gate: a file is used only if SOURCES.csv lists it with CC0, CC BY (no NC/ND/SA) or a license that says "game use allowed".
Everything else (unlisted, empty, NC, ...) is reported in slices/licenses.csv and never opened.

Per accepted file: mono (the louder channel when the stereo sides would cancel), 48 kHz float, DC removed, 50 Hz high-pass
(4th order), gentle 15 kHz low-pass (2nd order), and a mild spectral noise reduction (at most 6 dB, smoothed) only when the file has a
constant noise floor. Onsets are found on a 5 ms energy envelope; each becomes a one-shot of 30 to 600 ms (5 ms pre-roll, 3 ms fade-in,
20 ms fade-out after a natural decay, 60 to 80 ms when cut short). Slide and tension also give 1 to 4 s loop segments.

A slice is rejected (moved to slices/_rejected/ with the reason) for clipping, a voice, music, a microphone bump, a low signal-to-noise
ratio or being too short. The rest get a gentle matching EQ toward their role's median third-octave spectrum (at most +-4 dB), then one
loudness per role (-20 LUFS, BS.1770 K-weighting over 100 ms gated blocks, i.e. the active part) with peaks limited to -1 dBFS.

Output in tools/audio/slices/: <role>/*.wav (48 kHz mono 24-bit), index.csv, index.html (contact sheet), licenses.csv, sources.csv,
_rejected/. Delete any slice you do not like; the next run notices and lists it in _deleted.txt so it stays out (delete the line to undo).
"""
import argparse
import csv
import hashlib
import html
import os
import re
import shutil
import sys

import numpy as np
import soundfile as sf
from scipy import signal

RATE = 48000
HERE = os.path.dirname(os.path.abspath(__file__))
PROJECT = os.path.dirname(os.path.dirname(HERE))
SLICES = os.path.join(HERE, "slices")

LOOP_ROLES = {"slide", "tension"}
# split: a strong new onset ends the slice (single clinks); otherwise a slice runs through a rattle until it decays or hits max_len
ROLE_RULES = {"grab": {"split": True, "max_len": 0.45}}
DEFAULT_RULES = {"split": False, "max_len": 0.6}
LOOP_LEN = {"slide": 3.0, "tension": 2.5}          # seconds per loop segment

SLICE_LUFS = -20.0
CEILING = 10 ** (-1.0 / 20)                        # -1 dBFS
MIN_LEN, MAX_LEN = 0.03, 0.6
PRE_ROLL, FADE_IN = 0.005, 0.003
MIN_SNR = 20.0

HOP = 240                                          # 5 ms envelope hop
WIN = 480                                          # 10 ms envelope window


# ------------------------------------------------------------------ licenses

def license_verdict(lic, author, url):
    """(status, reason): status is 'ok' (no credit needed), 'credit' (CC BY), or 'unclear'."""
    s = (lic or "").strip()
    if not s:
        return "unclear", "no license given"
    if re.match(r"^(cc0|cc-0|cc zero|creative commons zero|public domain dedication)\b", s, re.I):
        return "ok", "CC0"
    if re.search(r"\b(nc|nd|sa)\b|non-?commercial|no ?deriv|share ?alike", s, re.I):
        return "unclear", f"license not allowed for the mod: {s}"
    if re.fullmatch(r"(cc[- ]?by|creative commons attribution)(\s*\d(\.\d)?)?(\s*international)?", s, re.I):
        if not (author or "").strip() or not (url or "").strip():
            return "unclear", f"{s} needs an author and a URL for the credit"
        return "credit", s
    if re.search(r"game use allowed", s, re.I):
        return "ok", s
    return "unclear", f"license not recognised as CC0, CC BY or game use allowed: {s}"


def read_sources(ref):
    path = os.path.join(ref, "SOURCES.csv")
    rows = {}
    if os.path.exists(path):
        with open(path, newline="", encoding="utf-8-sig") as f:
            for row in csv.DictReader(f):
                row = {k.strip().lower(): (v or "").strip() for k, v in row.items() if k}
                rows[row.get("file", "").replace("\\", "/")] = row
    return rows


def find_audio(ref):
    out = []
    for top, prio in (("my-recordings", 0), ("raw", 1)):
        base = os.path.join(ref, top)
        for dirpath, _, files in os.walk(base):
            for name in sorted(files):
                if name.lower().endswith((".wav", ".flac", ".ogg", ".aif", ".aiff")):
                    full = os.path.join(dirpath, name)
                    rel = os.path.relpath(full, ref).replace("\\", "/")
                    out.append((rel, os.path.basename(dirpath).lower(), prio))
    return sorted(out)


# ------------------------------------------------------------------ dsp helpers

def sos(kind, freq, order):
    return signal.butter(order, freq, kind, fs=RATE, output="sos")


HP50 = sos("highpass", 50, 4)
LP15K = sos("lowpass", 15000, 2)
LP40 = sos("lowpass", 40, 4)


def k_weight(x):
    x = signal.lfilter([1.53512485958697, -2.69169618940638, 1.19839281085285], [1.0, -1.69065929318241, 0.73248077421585], x)
    return signal.lfilter([1.0, -2.0, 1.0], [1.0, -1.99004745483398, 0.99007225036621], x)


def lufs(x, block=0.1):
    """BS.1770 loudness over gated 100 ms blocks (75 % overlap): -70 LUFS absolute and -10 LU relative gates, so it measures the
    active part of short sounds."""
    y = k_weight(np.asarray(x, dtype=np.float64)) ** 2
    n = max(16, min(int(block * RATE), len(y)))
    hop = max(1, n // 4)
    c = np.concatenate([[0.0], np.cumsum(y)])
    starts = np.arange(0, len(y) - n + 1, hop)
    ms = (c[starts + n] - c[starts]) / n
    ld = -0.691 + 10 * np.log10(ms + 1e-20)
    ms = ms[ld > -70]
    if not len(ms):
        return -70.0
    rel = -0.691 + 10 * np.log10(ms.mean()) - 10
    ms = ms[-0.691 + 10 * np.log10(ms) > rel]
    return float(-0.691 + 10 * np.log10(ms.mean()))


def limit(x, ceiling=CEILING, attack=0.0015, release=0.06):
    """Look-ahead peak limiter: the gain is never above what keeps every sample under the ceiling."""
    x = np.asarray(x, dtype=np.float64)
    need = np.minimum(1.0, ceiling / np.maximum(np.abs(x), 1e-12))
    if need.min() >= 1.0:
        return x
    w = max(1, int(attack * RATE))
    padded = np.concatenate([need, np.ones(w)])
    ahead = np.array([padded[i:i + len(need)] for i in range(w + 1)]).min(axis=0)       # min over [n, n + w]
    c = np.concatenate([np.ones(w), ahead])
    cs = np.cumsum(np.concatenate([[0.0], c]))
    smooth = (cs[w + 1:] - cs[:-w - 1]) / (w + 1)                                            # mean over [n - w, n]: still <= need[n]
    rec = 1 - np.exp(-1.0 / (release * RATE))
    g = np.empty_like(smooth)
    prev = 1.0
    for i, s in enumerate(smooth):
        prev = min(s, prev + (1 - prev) * rec)
        g[i] = prev
    return x * g


def normalize(x, target, ceiling=CEILING):
    """Gain to the target loudness, limit, and repeat so a limited peak does not leave the sound quieter than its siblings."""
    for _ in range(4):
        x = x * 10 ** ((target - lufs(x)) / 20)
        x = limit(x, ceiling)
        if abs(lufs(x) - target) < 0.2:
            break
    return np.clip(x, -ceiling, ceiling)


def fade(x, fin, fout):
    x = x.copy()
    a, b = int(fin * RATE), int(fout * RATE)
    if a:
        x[:a] *= 0.5 - 0.5 * np.cos(np.linspace(0, np.pi, a))
    if b:
        x[-b:] *= 0.5 + 0.5 * np.cos(np.linspace(0, np.pi, b))
    return x


def envelope_db(x):
    n = max(1, (len(x) - WIN) // HOP + 1)
    idx = np.arange(n)[:, None] * HOP + np.arange(WIN)[None, :]
    idx = np.minimum(idx, len(x) - 1)
    return 10 * np.log10(np.mean(x[idx] ** 2, axis=1) + 1e-20)


def centroid(x):
    mag = np.abs(np.fft.rfft(x * np.hanning(len(x))))
    f = np.fft.rfftfreq(len(x), 1 / RATE)
    return float(np.sum(f * mag) / (np.sum(mag) + 1e-12))


THIRDS = np.array([1000 * 2 ** (k / 3) for k in range(-13, 13)])          # 50 Hz .. 16 kHz


def third_octave_db(x):
    f, p = signal.welch(x, RATE, nperseg=min(2048, len(x)))
    out = []
    for fc in THIRDS:
        m = (f >= fc / 2 ** (1 / 6)) & (f < fc * 2 ** (1 / 6))
        out.append(10 * np.log10(np.sum(p[m]) + 1e-20) if m.any() else -200.0)
    return np.array(out)


def match_eq(x, correction_db):
    """Minimum-phase FIR (no pre-echo on transients) with the given third-octave corrections."""
    freqs = np.concatenate([[0.0], THIRDS, [RATE / 2]])
    gains = np.concatenate([[correction_db[0]], correction_db, [correction_db[-1]]])
    h = signal.firwin2(1025, freqs, 10 ** (2 * gains / 20), fs=RATE)     # squared: minimum_phase halves the magnitude in dB
    h = signal.minimum_phase(h)
    return signal.fftconvolve(x, h)[: len(x)]


# ------------------------------------------------------------------ loading and cleaning

def load(path):
    d, sr = sf.read(path, always_2d=True, dtype="float64")
    clip = np.zeros(len(d), dtype=bool)
    for ch in range(d.shape[1]):
        hot = np.abs(d[:, ch]) >= 0.999
        run = np.convolve(hot.astype(int), np.ones(3, dtype=int), "same") >= 3
        clip |= np.convolve(run.astype(int), np.ones(3, dtype=int), "same") > 0
    note = "mono"
    if d.shape[1] == 1:
        x = d[:, 0]
    else:
        mid = d.mean(axis=1)
        side = (d[:, 0] - d[:, 1]) / 2
        if np.sum(side ** 2) > 0.5 * np.sum(mid ** 2):                 # sides within 3 dB of the sum: summing would cancel or comb
            ch = int(np.argmax(np.sum(d ** 2, axis=0)))
            x, note = d[:, ch], f"wide stereo: channel {ch + 1} only"
        else:
            x, note = mid, "L+R"
    if sr != RATE:
        g = np.gcd(sr, RATE)
        x = signal.resample_poly(x, RATE // g, sr // g)
        clip = np.interp(np.arange(len(x)) * sr / RATE, np.arange(len(clip)), clip.astype(float)) > 0
        note += f", resampled from {sr} Hz"
    return x, clip, note


def denoise(x):
    """Mild spectral subtraction, only for a constant noise floor: the quiet frames form a plateau (5th and 20th percentile within
    4 dB) that is audible (> -80 dBFS), well below the content (25 dB) and broadband (spectral flatness > 0.2)."""
    f, t, X = signal.stft(x, RATE, nperseg=1024, noverlap=768)
    P = np.abs(X) ** 2
    frame_db = 10 * np.log10(P.mean(axis=0) + 1e-20)
    live = frame_db > -100
    if live.sum() < 40:
        return x, "no (too short)", None
    p5, p20, p95 = np.percentile(frame_db[live], [5, 20, 95])
    quiet = live & (frame_db <= p20)
    noise = np.median(np.abs(X[:, quiet]), axis=1)
    band = (f > 100) & (f < 15000)
    flat = float(np.exp(np.mean(np.log(noise[band] ** 2 + 1e-30))) / (np.mean(noise[band] ** 2) + 1e-30))
    info = f"floor {p20:.0f} dBFS, plateau {p20 - p5:.1f} dB, flatness {flat:.2f}"
    if not (p20 - p5 < 4 and p20 > -80 and p95 - p20 > 25 and flat > 0.2):
        return x, "no", info
    mag = np.abs(X)
    gain = np.sqrt(np.maximum(1 - (noise[:, None] / (mag + 1e-12)) ** 2, 0.25))      # at most -6 dB
    gain = signal.convolve2d(gain, np.ones((3, 3)) / 9, mode="same", boundary="symm")  # smoothed: no musical noise
    _, y = signal.istft(X * gain, RATE, nperseg=1024, noverlap=768)
    return y[: len(x)], "yes", info


def clean(x):
    x = x - np.mean(x)
    x = signal.sosfilt(HP50, x)
    x = signal.sosfilt(LP15K, x)
    return denoise(x)


# ------------------------------------------------------------------ detectors

def autocorr_pitch(fr, lo, hi):
    n = len(fr)
    spec = np.fft.rfft(fr * np.hanning(n), 2 * n)
    r = np.fft.irfft(np.abs(spec) ** 2)[:n]
    if r[0] <= 0:
        return 0.0, 0.0
    r = r / r[0]
    a, b = int(RATE / hi), min(n - 1, int(RATE / lo))
    k = a + int(np.argmax(r[a:b]))
    return float(r[k]), RATE / k


VOICE_BP = sos("bandpass", [70, 1000], 4)
MUSIC_BP = sos("bandpass", [70, 2000], 4)
SPEECH_BP = sos("bandpass", [300, 3400], 4)


def voice_check(x):
    """Speech: periodic frames (autocorrelation > 0.8, 80-400 Hz) for at least 200 ms, with a smooth, moving pitch contour and more than
    55 % of the energy in the 300-3400 Hz speech band. Struck metal is steady and inharmonic, creaks are jumpy; both stay below."""
    b = signal.sosfilt(VOICE_BP, x)
    fl, hop = int(0.04 * RATE), int(0.01 * RATE)
    if len(b) < fl:
        return False, "too short to test"
    starts = range(0, len(b) - fl + 1, hop)
    edb = np.array([10 * np.log10(np.mean(b[s:s + fl] ** 2) + 1e-20) for s in starts])
    f0 = []
    for s, e in zip(starts, edb):
        if e < edb.max() - 25:
            f0.append(0.0)
            continue
        r, p = autocorr_pitch(b[s:s + fl], 80, 400)
        f0.append(p if r > 0.8 else 0.0)
    f0 = np.array(f0)
    voiced = f0 > 0
    t = voiced.sum() * 0.01
    if t < 0.2:
        return False, f"voiced {t:.2f} s"
    lp = np.log2(f0[voiced])
    both = voiced[1:] & voiced[:-1]
    steps = np.abs(np.diff(np.log2(np.where(voiced, f0, 1.0))))[both] if both.sum() > 1 else np.array([1.0])
    sp = signal.sosfilt(SPEECH_BP, x)
    ratio = np.sum(sp ** 2) / (np.sum(x ** 2) + 1e-20)
    is_voice = 0.03 < np.std(lp) < 0.5 and np.median(steps) < 0.04 and ratio > 0.55
    return bool(is_voice), f"voiced {t:.2f} s, pitch spread {np.std(lp):.3f} oct, step {np.median(steps):.3f}, speech band {ratio:.2f}"


def music_check(x):
    """Music: a steady harmonic tone (autocorrelation > 0.9, pitch within 1 %, three or more harmonics) held for 400 ms or more."""
    b = signal.sosfilt(MUSIC_BP, x)
    fl, hop = 4096, int(0.02 * RATE)
    if len(b) < fl + 20 * hop:
        return False, "too short to hold a note"
    f = np.fft.rfftfreq(fl, 1 / RATE)
    win = np.hanning(fl)
    run, best, last = 0, 0, 0.0
    for s in range(0, len(b) - fl + 1, hop):
        fr = b[s:s + fl]
        r, p = autocorr_pitch(fr, 70, 1000)
        tonal = False
        if r > 0.9:
            mag = np.abs(np.fft.rfft(fr * win))
            ref = np.median(mag) + 1e-12
            harmonics = sum(1 for k in range(1, 6) if k * p < 2000 and mag[np.argmin(np.abs(f - k * p))] > 10 * ref)
            tonal = harmonics >= 3 and (run == 0 or abs(p / last - 1) < 0.01)
        run = run + 1 if tonal else 0
        last = p if tonal else 0.0
        best = max(best, run)
    held = best * hop / RATE
    return held >= 0.4, f"steady harmonic tone {held:.2f} s"


def bump_check(raw_region):
    """A microphone bump: most of the energy below 40 Hz."""
    low = signal.sosfilt(LP40, raw_region)
    share = np.sum(low ** 2) / (np.sum(raw_region ** 2) + 1e-20)
    return share > 0.4, f"{share * 100:.0f} % below 40 Hz"


# ------------------------------------------------------------------ slicing

def find_onsets(env, floor_db):
    """Envelope frames that rise 9 dB above the minimum of the previous 30 ms, within 45 dB of the loudest frame; each moved back
    to the start of its rise. A sound already playing at the first sample counts as an onset there; a slow swell with no sharp rise
    gets one where it first comes within 30 dB of its peak."""
    top = env.max()
    padded = np.concatenate([np.full(6, -200.0), env])
    onsets = []
    for i in range(6, len(padded)):
        rise = padded[i] - padded[i - 6:i].min()
        if rise > 9 and padded[i] > max(top - 45, floor_db + 10) and (not onsets or i - onsets[-1] >= 8):
            onsets.append(i)
    starts = sorted({max(0, i - 12 + int(np.argmin(padded[i - 6:i + 1]))) for i in onsets})
    if not starts and len(env):
        starts = [int(np.argmax(env > top - 30))]
    return starts


def cut_oneshots(x, env, floor_db, rules):
    """(start, end, fade_out) in samples."""
    onsets = find_onsets(env, floor_db)
    onset_set = set(onsets)
    out = []
    pos = 0
    max_frames = int(rules["max_len"] * RATE / HOP) - 2
    for o in onsets:
        if o < pos:
            continue
        peak = env[o]
        end, fout = None, 0.02
        quiet_run = 0
        for i in range(o + 1, min(len(env), o + max_frames)):
            peak = max(peak, env[i])
            if rules["split"] and i - o > 8 and i in onset_set and env[min(len(env) - 1, i + 3)] > peak - 12:
                end, fout = i, 0.015
                break
            quiet_run = quiet_run + 1 if env[i] < max(peak - 40, floor_db + 8) else 0
            if quiet_run >= 6:
                end = i
                break
        if end is None:                                     # still sounding: cut at the quietest frame of the last 100 ms
            last = min(len(env), o + max_frames)
            lo = max(o + 1, last - 20)
            end = lo + int(np.argmin(env[lo:last])) if last > lo else last
            fout = 0.08 if end - o >= 0.3 * RATE / HOP else 0.06
        start = max(0, o * HOP - int(PRE_ROLL * RATE))
        stop = min(len(x), end * HOP + WIN)
        out.append((start, stop, fout))
        pos = end
    return out


def cut_loops(x, env, role, per_file=3):
    """The steadiest stretches of the file for loops, judged on a 50 ms envelope: windows every 0.25 s are ranked by their spread
    (90th minus 10th percentile, smaller is steadier) and the best non-overlapping ones kept, as long as they sound (median within
    35 dB of the file's loudest 50 ms) and have no long silence (spread under 40 dB). Shaken-chain recordings come in bursts, so the
    build layers two staggered chains of these to fill the gaps."""
    length = int(LOOP_LEN[role] * RATE)
    margin = int(0.25 * RATE)
    smooth = 10 * np.log10(np.convolve(10 ** (env / 10), np.ones(10) / 10, "same") + 1e-20)
    top = smooth.max()
    cands = []
    for s in range(margin, len(x) - length - margin + 1, int(0.25 * RATE)):
        seg = smooth[s // HOP:(s + length) // HOP]
        p10, p50, p90 = np.percentile(seg, [10, 50, 90])
        if p90 - p10 < 40 and p50 > top - 35:
            cands.append((p90 - p10, s))
    out = []
    for _, s in sorted(cands):
        if len(out) < per_file and all(abs(s - o) >= length for o, _, _ in out):
            out.append((s, s + length, 0.01))
    return sorted(out)


def spread(cuts, n):
    """At most n cuts, evenly spaced through the file."""
    if len(cuts) <= n:
        return cuts
    return [cuts[int(round(i))] for i in np.linspace(0, len(cuts) - 1, n)]


# ------------------------------------------------------------------ main

def slice_name(role, rel, n, kind, prio):
    tag = hashlib.sha1(rel.encode()).hexdigest()[:6]
    return f"{'my_' if prio == 0 else ''}{'loop_' if kind == 'loop' else ''}{role}_{tag}_{n:02d}.wav"


def locate_ref(arg):
    if arg:
        return os.path.abspath(arg)
    for cand in (os.path.join(PROJECT, "reference", "audio"), os.path.join(os.path.dirname(PROJECT), "reference", "audio")):
        if os.path.isdir(cand):
            return cand
    sys.exit("process-chain-sounds: no reference/audio folder found; pass --ref")


def remembered_deletions():
    deleted = set()
    path = os.path.join(SLICES, "_deleted.txt")
    if os.path.exists(path):
        deleted |= {l.strip() for l in open(path, encoding="utf-8") if l.strip() and not l.startswith("#")}
    index = os.path.join(SLICES, "index.csv")
    if os.path.exists(index):
        with open(index, newline="", encoding="utf-8") as f:
            for row in csv.DictReader(f):
                if not os.path.exists(os.path.join(SLICES, row["file"])):
                    deleted.add(row["file"])
    return deleted


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--ref", help="the reference/audio folder")
    args = ap.parse_args()
    ref = locate_ref(args.ref)
    deleted = remembered_deletions()

    # fresh output, keeping only the list of slices the user deleted
    if os.path.isdir(SLICES):
        for name in os.listdir(SLICES):
            p = os.path.join(SLICES, name)
            if name != "_deleted.txt":
                shutil.rmtree(p) if os.path.isdir(p) else os.remove(p)
    os.makedirs(os.path.join(SLICES, "_rejected"), exist_ok=True)
    with open(os.path.join(SLICES, "_deleted.txt"), "w", encoding="utf-8", newline="\n") as f:
        f.write("# slices removed after auditioning; process-chain-sounds.py skips them (delete a line to bring a slice back)\n")
        for d in sorted(deleted):
            f.write(d + "\n")

    sources = read_sources(ref)
    audio = find_audio(ref)
    on_disk = {rel for rel, _, _ in audio}
    licenses, accepted = [], []
    for rel, role, prio in audio:
        row = sources.get(rel)
        if row is None:
            status, reason = "unclear", "not listed in SOURCES.csv"
        else:
            status, reason = license_verdict(row.get("license"), row.get("author"), row.get("url"))
        licenses.append((rel, status, reason))
        if status != "unclear":
            accepted.append((rel, role, prio))
    for rel in sorted(set(sources) - on_disk):
        licenses.append((rel, "missing", "listed in SOURCES.csv but not found"))
    with open(os.path.join(SLICES, "licenses.csv"), "w", newline="", encoding="utf-8") as f:
        w = csv.writer(f)
        w.writerow(["file", "status", "reason"])
        w.writerows(licenses)
    unclear = [l for l in licenses if l[1] in ("unclear", "missing")]
    print(f"licenses: {len(accepted)} usable, {len(unclear)} unclear or missing")
    for rel, status, reason in unclear:
        print(f"  {status:8s} {rel}: {reason}")

    kept, rejected, source_log = [], [], []
    for rel, role, prio in accepted:
        x_raw, clip, note = load(os.path.join(ref, rel))
        x, nr, nr_info = clean(x_raw)
        env = envelope_db(x)
        live = env[env > -100]
        floor_db = float(np.percentile(live, 10)) if len(live) else -100.0
        rules = ROLE_RULES.get(role, DEFAULT_RULES)
        oneshots = cut_oneshots(x, env, floor_db, rules)
        if role in LOOP_ROLES:                              # long continuous files: a sample of one-shots, plus the loop segments
            oneshots = spread(oneshots, 10)
        cuts = [("oneshot", c) for c in oneshots]
        if role in LOOP_ROLES:
            cuts += [("loop", c) for c in cut_loops(x, env, role)]
        n_kept = n_rej = 0
        counters = {"oneshot": 0, "loop": 0}
        for kind, (s, e, fout) in cuts:
            counters[kind] += 1
            name = slice_name(role, rel, counters[kind], kind, prio)
            seg = x[s:e]
            dur = len(seg) / RATE
            reason = None
            if kind == "oneshot" and dur < MIN_LEN:
                reason = f"too short ({dur * 1000:.0f} ms)"
            elif clip[s:e].any():
                reason = f"clipping ({int(clip[s:e].sum())} samples at full scale)"
            else:
                bump, why = bump_check(x_raw[s:e])
                if bump:
                    reason = f"microphone bump ({why})"
            if reason is None:
                level = float(np.percentile(env[s // HOP:max(s // HOP + 1, e // HOP)], 95))
                snr = level - floor_db
                if snr < MIN_SNR and role not in LOOP_ROLES:
                    reason = f"low signal-to-noise ({snr:.0f} dB over the file's floor)"
            v_info = m_info = ""
            if reason is None:
                is_voice, v_info = voice_check(seg)
                is_music, m_info = music_check(seg)
                if is_voice:
                    reason = f"voice ({v_info})"
                elif is_music:
                    reason = f"music ({m_info})"
            item = {"name": name, "role": role, "kind": kind, "source": rel, "prio": prio, "start": s / RATE, "fout": fout,
                    "seg": seg, "s": s, "e": e, "x": x, "notes": "; ".join(n for n in (v_info, m_info) if n)}
            if reason:
                item["reason"] = reason
                rejected.append(item)
                n_rej += 1
            elif f"{role}/{name}" in deleted:
                n_rej += 1
            else:
                kept.append(item)
                n_kept += 1
        source_log.append((rel, role, note, nr, nr_info or "", n_kept, n_rej))
        print(f"  {rel}: {note}, noise reduction {nr}{' (' + nr_info + ')' if nr_info else ''}: {n_kept} kept, {n_rej} rejected/deleted")

    # gentle matching EQ toward each group's median spectrum
    groups = {}
    for it in kept:
        groups.setdefault((it["role"], it["kind"]), []).append(it)
    for (role, kind), items in groups.items():
        spectra = [third_octave_db(it["seg"]) for it in items]
        median = np.median(spectra, axis=0)
        for it, spec in zip(items, spectra):
            corr = np.clip(0.7 * (median - spec), -4, 4) if len(items) >= 3 else np.zeros_like(median)
            corr = np.convolve(np.pad(corr, 1, mode="edge"), [0.25, 0.5, 0.25], "valid")
            it["eq"] = float(np.max(np.abs(corr)))
            pad = int(0.05 * RATE)
            a = max(0, it["s"] - pad)
            wide = it["x"][a:it["e"] + pad]
            eq = match_eq(wide, corr) if it["eq"] > 0.1 else wide
            seg = eq[it["s"] - a:it["s"] - a + len(it["seg"])]
            seg = fade(seg, FADE_IN if it["kind"] == "oneshot" else 0.01, it["fout"])
            loud = np.nonzero(np.abs(seg) > np.max(np.abs(seg)) * 1e-3)[0]      # trim a silent tail left after a natural decay
            if it["kind"] == "oneshot" and len(loud) and loud[-1] + 1 < len(seg) and loud[-1] + 1 >= MIN_LEN * RATE:
                seg = fade(seg[: loud[-1] + 1], 0, 0.01)
            it["out"] = normalize(seg, SLICE_LUFS)

    rows = []
    for it in kept:
        folder = os.path.join(SLICES, it["role"])
        os.makedirs(folder, exist_ok=True)
        sf.write(os.path.join(folder, it["name"]), it["out"].astype(np.float32), RATE, subtype="PCM_24")
        y = it["out"]
        rows.append({"file": f"{it['role']}/{it['name']}", "role": it["role"], "kind": it["kind"], "duration_s": f"{len(y) / RATE:.3f}",
                     "lufs": f"{lufs(y):.1f}", "peak_dbfs": f"{20 * np.log10(np.max(np.abs(y)) + 1e-12):.2f}",
                     "centroid_hz": f"{centroid(y):.0f}", "source": it["source"], "start_s": f"{it['start']:.3f}",
                     "priority": "my-recordings" if it["prio"] == 0 else "raw", "eq_max_db": f"{it['eq']:.1f}"})
    rows.sort(key=lambda r: (r["role"], r["kind"], r["priority"] != "my-recordings", r["file"]))
    fields = ["file", "role", "kind", "duration_s", "lufs", "peak_dbfs", "centroid_hz", "source", "start_s", "priority", "eq_max_db"]
    with open(os.path.join(SLICES, "index.csv"), "w", newline="", encoding="utf-8") as f:
        w = csv.DictWriter(f, fieldnames=fields)
        w.writeheader()
        w.writerows(rows)

    with open(os.path.join(SLICES, "_rejected", "rejected.csv"), "w", newline="", encoding="utf-8") as f:
        w = csv.writer(f)
        w.writerow(["file", "role", "kind", "source", "start_s", "reason"])
        for it in rejected:
            name = f"{it['role']}__{it['name']}"
            seg = it["seg"] if len(it["seg"]) > 64 else np.pad(it["seg"], (0, 64))
            seg = fade(seg, 0.001, 0.001)
            sf.write(os.path.join(SLICES, "_rejected", name), seg.astype(np.float32), RATE, subtype="PCM_24")
            w.writerow([name, it["role"], it["kind"], it["source"], f"{it['start']:.3f}", it["reason"]])

    with open(os.path.join(SLICES, "sources.csv"), "w", newline="", encoding="utf-8") as f:
        w = csv.writer(f)
        w.writerow(["source", "role", "channels", "noise_reduction", "noise_floor", "slices_kept", "slices_rejected"])
        w.writerows(source_log)

    write_contact_sheet(rows, rejected)
    by_role = {}
    for r in rows:
        by_role.setdefault((r["role"], r["kind"]), []).append(r)
    print(f"slices: {len(rows)} kept, {len(rejected)} rejected, {len(deleted)} deleted by you")
    for (role, kind), rs in sorted(by_role.items()):
        print(f"  {role:12s} {kind:7s} {len(rs):3d}")
    reasons = {}
    for it in rejected:
        key = it["reason"].split(" (")[0]
        reasons[key] = reasons.get(key, 0) + 1
    for k, v in sorted(reasons.items()):
        print(f"  rejected for {k}: {v}")


def write_contact_sheet(rows, rejected):
    parts = ["<!doctype html><meta charset='utf-8'><title>Chain Cannon slices</title>",
             "<style>body{font:14px system-ui,sans-serif;margin:24px;max-width:1100px}table{border-collapse:collapse;width:100%}"
             "td,th{padding:4px 8px;border-bottom:1px solid #ddd;text-align:left;font-variant-numeric:tabular-nums}"
             "h2{margin-top:28px}audio{height:28px;width:260px}code{font-size:12px}</style>",
             "<h1>Chain Cannon slices</h1><p>Audition, then delete the files you do not want from <code>tools/audio/slices/&lt;role&gt;/</code>. "
             "The next run of <code>process-chain-sounds.py</code> remembers the deletions in <code>_deleted.txt</code>; then run "
             "<code>build-chain-sounds.py</code>.</p>"]
    roles = {}
    for r in rows:
        roles.setdefault(r["role"], []).append(r)
    for role, rs in sorted(roles.items()):
        parts.append(f"<h2>{html.escape(role)} ({len(rs)})</h2><table><tr><th>listen</th><th>file</th><th>kind</th><th>ms</th>"
                     "<th>LUFS</th><th>peak dBFS</th><th>centroid Hz</th><th>source @ s</th></tr>")
        for r in rs:
            parts.append(f"<tr><td><audio controls preload='none' src='{html.escape(r['file'])}'></audio></td><td><code>{html.escape(r['file'])}</code></td>"
                         f"<td>{r['kind']}</td><td>{float(r['duration_s']) * 1000:.0f}</td><td>{r['lufs']}</td><td>{r['peak_dbfs']}</td>"
                         f"<td>{r['centroid_hz']}</td><td><code>{html.escape(os.path.basename(r['source']))}</code> @ {r['start_s']}</td></tr>")
        parts.append("</table>")
    parts.append(f"<h2>Rejected ({len(rejected)})</h2><table><tr><th>listen</th><th>file</th><th>reason</th></tr>")
    for it in rejected:
        name = f"_rejected/{it['role']}__{it['name']}"
        parts.append(f"<tr><td><audio controls preload='none' src='{html.escape(name)}'></audio></td><td><code>{html.escape(name)}</code></td>"
                     f"<td>{html.escape(it['reason'])}</td></tr>")
    parts.append("</table>")
    with open(os.path.join(SLICES, "index.html"), "w", encoding="utf-8") as f:
        f.write("\n".join(parts))


if __name__ == "__main__":
    main()
