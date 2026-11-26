"""Chain Cannon audio sourcing, step 2 of 2: build the 16 chain sound events from the cleaned slices.

Run from the project root:   python tools/audio/build-chain-sounds.py [--ref PATH]
Needs:                       pip install numpy scipy soundfile, and a run of tools/audio/process-chain-sounds.py first

The event ids, triggers, distances and limits stay as they were in 1.2.0 (registry/ModSounds, sound/ChainSound); only the files change.
Each event is made from slices (tools/audio/slices/index.csv), preferring my-recordings over raw, with light layering: a bright slice
plus a low thud (a low-passed cannon slice) where it helps, a rattle under the cannon, air under a jump. One-shots get 3 to 6 variants;
slide, tension and the grapple pull are seamless loops of 3 to 6 s, chained from several random loop segments with 150 ms equal-power
crossfades and closed the same way. An event whose recordings are missing falls back to the synthesised 1.2.0 generator
(gen-chain-sounds.py) and is listed as a placeholder.

Final stage: every file is matched to its event's loudness (LOUDNESS below: grips quieter than fire and impacts, loops well under
the one-shots), limited to -1.5 dBFS before encoding, written as mono 48 kHz OGG Vorbis, decoded again and checked:
  - every sound event in ModSounds resolves to existing files in sounds.json, and has a subtitle in en_us, uk_ua and ru_ru;
  - the one-shot variants of an event are within 1.5 LU of each other;
  - no decoded sample above -1 dBFS;
  - one-shots start and end at silence, loop seams stay under the click threshold (the checkers test themselves first).
Nothing in the mod is touched unless every check passes (exit code 1 otherwise). On success it replaces sounds/chain/*.ogg, updates
sounds.json, writes CREDITS.md from SOURCES.csv for the recordings actually used, and tools/audio/loudness.csv.
"""
import argparse
import csv
import hashlib
import importlib.util
import json
import os
import re
import shutil
import sys
from fractions import Fraction

import numpy as np
import soundfile as sf
from scipy import signal

HERE = os.path.dirname(os.path.abspath(__file__))
PROJECT = os.path.dirname(os.path.dirname(HERE))
ASSETS = os.path.join(PROJECT, "src", "main", "resources", "assets", "chaincannon")
OUT = os.path.join(ASSETS, "sounds", "chain")
SLICES = os.path.join(HERE, "slices")
STAGE = os.path.join(HERE, "_build")
MOD_SOUNDS = os.path.join(PROJECT, "src", "main", "java", "com", "chaincannon", "registry", "ModSounds.java")
LANGS = ("en_us", "uk_ua", "ru_ru")


def _load(name, file):
    spec = importlib.util.spec_from_file_location(name, os.path.join(HERE, file))
    mod = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(mod)
    return mod


proc = _load("process_chain_sounds", "process-chain-sounds.py")       # shared DSP: loudness, limiter, fades
RATE = proc.RATE
lufs, limit, fade = proc.lufs, proc.limit, proc.fade

ENCODE_CEILING = 10 ** (-1.5 / 20)     # before Vorbis, leaving room for the encoder's overshoot
CHECK_CEILING = 10 ** (-1.0 / 20)      # what the decoded file must respect
VARIANT_SPREAD = 1.5                   # LU
XFADE = 0.15                           # loop crossfades, seconds

# Loudness per event (LUFS over gated 100 ms blocks, see process-chain-sounds.lufs). In game these are further scaled by the
# event's own volume rules (slide speed, rider count, chainVolume).
LOUDNESS = {
    "cannon_fire": -14.0,
    "chain_snap": -14.0,
    "hook_impact_stone": -15.0,
    "hook_impact_wood": -15.0,
    "hook_impact_metal": -15.0,
    "hook_impact_generic": -16.0,
    "chain_grab": -18.0,
    "chain_jump_off": -18.0,
    "chain_stress": -19.0,
    "chain_release": -20.0,
    "grip_warning": -20.0,
    "chain_grab_hand": -23.0,
    "chain_hang_idle": -30.0,
    "chain_slide": -22.0,
    "grapple_pull_loop": -23.0,
    "chain_tension": -26.0,
    "chain_mantle": -19.0,
}


# ------------------------------------------------------------------ slices

class Pool:
    """The slices on disk (deleted ones are simply gone), handed out without repeats, my-recordings first, spread over sources."""

    def __init__(self, rows):
        self.by_key = {}
        for r in rows:
            path = os.path.join(SLICES, r["file"])
            if os.path.exists(path):
                self.by_key.setdefault((r["role"], r["kind"]), []).append(r)
        self.cache = {}

    def has(self, role, kind="oneshot", n=1):
        return len(self.by_key.get((role, kind), [])) >= n

    def audio(self, row):
        if row["file"] not in self.cache:
            x, sr = sf.read(os.path.join(SLICES, row["file"]), dtype="float64")
            assert sr == RATE and x.ndim == 1, row["file"]
            self.cache[row["file"]] = x
        return self.cache[row["file"]]

    def take(self, ctx, role, n, kind="oneshot", avoid=()):
        rows = list(self.by_key.get((role, kind), []))
        if not rows:
            raise LookupError(f"no {kind} slices for {role}")
        ctx.rng.shuffle(rows)
        rows.sort(key=lambda r: r["priority"] != "my-recordings")             # stable: my-recordings first, shuffled within
        fresh = [r for r in rows if r["file"] not in avoid]
        rows = fresh if len(fresh) >= n else rows
        # round-robin over source files so the variants do not all come from one recording
        by_src = {}
        for r in rows:
            by_src.setdefault(r["source"], []).append(r)
        order = []
        while len(order) < len(rows):
            for src in list(by_src):
                if by_src[src]:
                    order.append(by_src[src].pop(0))
        picked = [order[i % len(order)] for i in range(n)]
        for r in picked:
            ctx.used.add(r["source"])
            ctx.files.add(r["file"])
        return [self.audio(r) for r in picked]


class Ctx:
    def __init__(self, event, pool):
        self.event = event
        self.pool = pool
        self.rng = np.random.default_rng(int(hashlib.sha1(event.encode()).hexdigest()[:8], 16))
        self.used = set()
        self.files = set()

    def take(self, role, n, kind="oneshot", avoid=()):
        return self.pool.take(self, role, n, kind, avoid)

    def one(self, role, kind="oneshot"):
        return self.take(role, 1, kind)[0]


# ------------------------------------------------------------------ dsp

def lp(x, f, order=4):
    return signal.sosfilt(signal.butter(order, f, "lowpass", fs=RATE, output="sos"), x)


def hp(x, f, order=2):
    return signal.sosfilt(signal.butter(order, f, "highpass", fs=RATE, output="sos"), x)


def pitch(x, ratio):
    """Play back at ratio x speed (higher and shorter above 1)."""
    fr = Fraction(ratio).limit_denominator(64)
    return signal.resample_poly(x, fr.denominator, fr.numerator)


def glide(x, r0, r1):
    """Play back with the speed moving from r0 to r1: a pitch bend."""
    if max(r0, r1) > 1:
        x = lp(x, 0.45 * RATE / max(r0, r1))
    n = int(len(x) / ((r0 + r1) / 2))
    pos = np.concatenate([[0.0], np.cumsum(np.linspace(r0, r1, n))[:-1]])
    pos = pos[pos < len(x) - 1]
    return np.interp(pos, np.arange(len(x)), x)


def db(g):
    return 10 ** (g / 20)


def mix(*parts):
    """parts: (start seconds, signal, gain dB)."""
    length = max(int(s * RATE) + len(x) for s, x, _ in parts)
    out = np.zeros(length)
    for s, x, g in parts:
        a = int(s * RATE)
        out[a:a + len(x)] += x * db(g)
    return out


def cap(x, seconds, fout=0.06):
    n = int(seconds * RATE)
    return fade(x[:n], 0, fout) if len(x) > n else x


def window(x, seconds, rng):
    n = min(len(x), int(seconds * RATE))
    a = int(rng.integers(0, len(x) - n + 1))
    return x[a:a + n]


def thud(ctx, cutoff=180):
    """A low thump from a cannon slice, for weight under a bright hit."""
    x = lp(ctx.one("cannon"), cutoff)
    return fade(cap(x, 0.3, 0.12), 0.002, 0.02)


def xfade_chain(pieces, xf=XFADE):
    n = int(xf * RATE)
    t = np.linspace(0, np.pi / 2, n)
    out = pieces[0]
    for p in pieces[1:]:
        out = np.concatenate([out[:-n], out[-n:] * np.cos(t) + p[:n] * np.sin(t), p[n:]])
    return out


def close_loop(y, xf=XFADE):
    """The tail crossfades into the head, so the last sample flows into the first."""
    n = int(xf * RATE)
    t = np.linspace(0, np.pi / 2, n)
    z = y[n:].copy()
    z[-n:] = y[-n:] * np.cos(t) + y[:n] * np.sin(t)
    return z


def build_loop(ctx, role, seconds, piece=(1.4, 2.0), ratio=1.0, avoid=()):
    """A seamless loop of exactly `seconds` from random windows of several loop segments."""
    segs = ctx.take(role, 6, kind="loop", avoid=avoid)
    n = int(XFADE * RATE)
    need = int(seconds * RATE) + n
    pieces, total, i = [], 0, 0
    while total < need + n:
        seg = segs[i % len(segs)]
        if ratio != 1.0:
            seg = pitch(seg, ratio)
        p = window(seg, ctx.rng.uniform(*piece), ctx.rng)
        pieces.append(p)
        total += len(p) - n
        i += 1
    y = xfade_chain(pieces)[:need]
    return close_loop(y)


# ------------------------------------------------------------------ the events: (recipe, variants, attenuation distance, roles)

def hand(ctx, n):
    return [cap(x, 0.35) for x in ctx.take("grab", n)]


def hang_idle(ctx, n):
    # the same struck links, darker and a little lower: a link settling, never in front
    return [fade(lp(pitch(cap(x, 0.3), 0.85), 3500, 2), 0.003, 0.03) for x in ctx.take("grab", n, avoid=HAND_FILES)]


def grab(ctx, n):
    return [mix((0, x, 0), (0.0, thud(ctx), -10)) for x in ctx.take("grab_attach", n)]


def release(ctx, n):
    a, b = ctx.take("release", n), ctx.take("release", n)
    return [mix((0, x, 0), (ctx.rng.uniform(0.22, 0.35), y, -6)) for x, y in zip(a, b[1:] + b[:1])]


def jump_off(ctx, n):
    return [mix((0, x, 0), (0, a, -3)) for x, a in zip(ctx.take("jump_off", n), ctx.take("air", n))]


def grip_warning(ctx, n):
    # a strained creak bending upwards: the loop segments of the tension recordings, sped up 1.0 -> 1.3
    out = []
    for seg in ctx.take("tension", n, kind="loop"):
        x = glide(window(seg, 0.9, ctx.rng), 1.0, 1.3)
        out.append(fade(x, 0.06, 0.08))
    return out


def cannon_fire(ctx, n):
    shots, rattles, air = ctx.take("cannon", n), ctx.take("release", n), ctx.take("air", n)
    return [mix((0, s, 0), (0.04, r, -7), (0.02, a, -8)) for s, r, a in zip(shots, rattles, air)]


def impact(role, thud_db):
    def make(ctx, n):
        return [mix((0, x, 0), (0, thud(ctx), thud_db)) for x in ctx.take(role, n)]
    return make


def impact_generic(ctx, n):
    # anything that is not stone, wood or metal: the stone and wood hits, muffled, with more thump
    hits = ctx.take("impact_stone", (n + 1) // 2) + ctx.take("impact_wood", n // 2)
    return [mix((0, lp(x, 1500, 2), 0), (0, thud(ctx), -4)) for x in hits[:n]]


def snap(ctx, n):
    links = ctx.take("release", n)
    return [mix((0, x, 0), (0, thud(ctx), -8), (0.12, r, -9)) for x, r in zip(ctx.take("snap", n), links)]


def stress(ctx, n):
    # a deep groan sliding down (tension segments slowed 0.9 -> 0.72), with grit from a dark rattle
    out = []
    for seg, grit in zip(ctx.take("tension", n, kind="loop"), ctx.take("release", n)):
        g = glide(window(seg, 0.8, ctx.rng), 0.9, 0.72)
        out.append(fade(mix((0, g, 0), (0.3, lp(grit, 3000, 2), -16)), 0.05, 0.08))
    return out


def mantle(ctx, n):
    # pulling up over an edge: hands slap onto the ledge, the body swings up (air), the feet land (a low thump)
    hands, air = ctx.take("grab_attach", n), ctx.take("air", n)
    return [fade(mix((0, cap(h, 0.35), 0), (0.08, a, -6), (0.26, thud(ctx, 150), -5)), 0.003, 0.04) for h, a in zip(hands, air)]


def slide_loop(ctx, n):
    # links racing through gloved hands: two staggered chains of the shaken-chain segments, so one fills the other's gaps
    a = build_loop(ctx, "slide", 4.5)
    b = build_loop(ctx, "slide", 4.5, avoid=ctx.files)
    return [a + np.roll(b, len(b) // 2) * db(-3)]


def tension_loop(ctx, n):
    return [build_loop(ctx, "tension", 5.0, piece=(1.6, 2.2))]


def pull_loop(ctx, n):
    # the chain hauled over the hook: the shaken-chain segments slowed to 0.85, over a low strain from the tension recordings
    a = build_loop(ctx, "slide", 4.0, ratio=0.85)
    b = build_loop(ctx, "tension", 4.0, piece=(1.6, 2.2))
    return [a + b * db(-10)]


# event: (file prefix, recipe, variants, attenuation distance, loop, roles it needs as (role, kind))
EVENTS = {
    "chain_grab_hand": ("hand", hand, 5, 16, False, [("grab", "oneshot")]),
    "chain_slide": ("slide", slide_loop, 1, 16, True, [("slide", "loop")]),
    "chain_tension": ("tension", tension_loop, 1, 16, True, [("tension", "loop")]),
    "chain_hang_idle": ("idle", hang_idle, 3, 16, False, [("grab", "oneshot")]),
    "chain_grab": ("grab", grab, 4, 16, False, [("grab_attach", "oneshot"), ("cannon", "oneshot")]),
    "chain_release": ("release", release, 4, 16, False, [("release", "oneshot")]),
    "chain_jump_off": ("jump", jump_off, 4, 16, False, [("jump_off", "oneshot"), ("air", "oneshot")]),
    "grip_warning": ("grip_warning", grip_warning, 3, 16, False, [("tension", "loop")]),
    "cannon_fire": ("fire", cannon_fire, 4, 32, False, [("cannon", "oneshot"), ("release", "oneshot"), ("air", "oneshot")]),
    "hook_impact_stone": ("impact_stone", impact("impact_stone", -10), 4, 32, False, [("impact_stone", "oneshot"), ("cannon", "oneshot")]),
    "hook_impact_wood": ("impact_wood", impact("impact_wood", -10), 4, 32, False, [("impact_wood", "oneshot"), ("cannon", "oneshot")]),
    "hook_impact_metal": ("impact_metal", impact("impact_iron", -14), 4, 32, False, [("impact_iron", "oneshot"), ("cannon", "oneshot")]),
    "hook_impact_generic": ("impact_generic", impact_generic, 3, 32, False,
                            [("impact_stone", "oneshot"), ("impact_wood", "oneshot"), ("cannon", "oneshot")]),
    "grapple_pull_loop": ("pull_loop", pull_loop, 1, 32, True, [("slide", "loop"), ("tension", "loop")]),
    "chain_snap": ("snap", snap, 4, 32, False, [("snap", "oneshot"), ("release", "oneshot"), ("cannon", "oneshot")]),
    "chain_stress": ("stress", stress, 3, 32, False, [("tension", "loop"), ("release", "oneshot")]),
    "chain_mantle": ("mantle", mantle, 3, 16, False, [("grab_attach", "oneshot"), ("air", "oneshot"), ("cannon", "oneshot")]),
}
# what each event is made of, for the report and CREDITS.md
DERIVED = {
    "chain_hang_idle": "grip clinks (grab), lowered and darkened",
    "grip_warning": "tension creak, bent upwards",
    "chain_stress": "tension creak, bent downwards, with release rattle",
    "hook_impact_generic": "stone and wood impacts, muffled, with a cannon thump",
    "grapple_pull_loop": "slide rattle slowed, over the tension creak",
}
HAND_FILES = set()


# ------------------------------------------------------------------ finishing and checks

def finish_oneshot(x, target):
    x = fade(x - np.mean(x), 0.003, 0.02)
    return proc.normalize(x, target, ENCODE_CEILING)


def finish_loop(z, target, ceiling=ENCODE_CEILING):
    """Gain to the target, limited circularly (the middle of three copies) so the seam stays seamless, then turned so the loop
    starts at its quietest 10 ms (the loop point never sits on a link tick, and the sound fades in from a calm spot)."""
    z = z - np.mean(z)
    for _ in range(4):
        z = z * db(target - lufs(np.tile(z, 2)))
        tiled = limit(np.tile(z, 3), ceiling)
        z = tiled[len(z):2 * len(z)]
        if abs(lufs(np.tile(z, 2)) - target) < 0.2:
            break
    w = int(0.01 * RATE)
    energy = np.convolve(np.concatenate([z, z[:w]]) ** 2, np.ones(w), "valid")[: len(z)]
    return np.roll(z, -int(np.argmin(energy) + w // 2))


SEAM_HF_LIMIT = 6.0


def _hf_ratios(z, w, k):
    """High-frequency energy (second difference) of every 2 ms block of the circular loop, over the mean of the blocks within
    50 ms around it."""
    d2 = np.diff(np.concatenate([z[-2:], z]), 2) ** 2
    blocks = d2[: len(d2) // w * w].reshape(-1, w).mean(axis=1)
    ring = np.concatenate([blocks[-k:], blocks, blocks[:k]])
    kernel = np.ones(2 * k + 1)
    kernel[k - 1:k + 2] = 0
    near = np.convolve(ring, kernel / kernel.sum(), "valid")
    return blocks / (near + 1e-20)


def seam_ok(z):
    """The click test of a loop point: the jump from the last sample to the first is no bigger than the loop's own 99.5th percentile
    sample step, and the seam's high-frequency energy against its 50 ms surroundings is no spikier than 6x, or than the loop's own
    content (the 99.5th percentile of the same ratio over all its blocks: a rattle's link ticks are spiky by nature)."""
    steps = np.abs(np.diff(z))
    jump = abs(z[0] - z[-1])
    limit_step = np.percentile(steps, 99.5)
    w, k = int(0.002 * RATE), 25
    s = (k + 1) * w
    wrap = np.concatenate([z[-s:], z[:s]])
    d2 = np.diff(wrap, 2) ** 2
    blocks = d2[: len(d2) // w * w].reshape(-1, w).mean(axis=1)
    at = {(s - 2) // w, s // w}
    seam_e = max(blocks[i] for i in at)
    near = [blocks[i] for i in range(len(blocks)) if all(abs(i - j) > 1 for j in at)]
    ratio = seam_e / (np.mean(near) + 1e-20)
    allowed = max(SEAM_HF_LIMIT, float(np.percentile(_hf_ratios(z, w, k), 99.5)))
    return (jump <= limit_step and ratio < allowed,
            f"seam jump {jump:.4f} (limit {limit_step:.4f}), HF {ratio:.2f}x its surroundings (limit {allowed:.1f})")


def selftest_checks():
    """The checkers must pass a closed loop and fail a hard cut, a clicky one-shot and a clean one must be told apart."""
    rng = np.random.default_rng(7)
    t = np.arange(int(3 * RATE)) / RATE
    y = 0.3 * np.sin(2 * np.pi * 220 * t) + lp(rng.normal(0, 0.02, len(t)), 4000)
    assert seam_ok(close_loop(y))[0], "seam check rejects a crossfaded loop"
    assert not seam_ok(y[: int(1.6123 * RATE)])[0], "seam check accepts a tone cut mid-phase"
    assert clickless(fade(y[:RATE], 0.003, 0.02))[0] and not clickless(y[37:RATE + 37])[0], "click check is wrong"


def clickless(x):
    edge = max(abs(x[0]), abs(x[-1]))
    return edge < 0.01, f"edges {edge:.4f}"


def encode(x, path):
    sf.write(path, x.astype(np.float32), RATE, format="OGG", subtype="VORBIS")
    y, sr = sf.read(path, dtype="float64")
    assert sr == RATE and y.ndim == 1
    return y


def mod_sound_ids():
    text = open(MOD_SOUNDS, encoding="utf-8").read()
    return re.findall(r'event\("([a-z0-9_./]+)"\)', text)


def resolves(index, staged_names):
    missing = []
    for ev in mod_sound_ids():
        entry = index.get(ev)
        if not entry or not entry.get("sounds"):
            missing.append(f"{ev}: no entry in sounds.json")
            continue
        for s in entry["sounds"]:
            name = s["name"] if isinstance(s, dict) else s
            rel = name.split(":", 1)[1]
            if rel in staged_names:
                continue
            if not os.path.exists(os.path.join(ASSETS, "sounds", rel + ".ogg")):
                missing.append(f"{ev}: {name} has no file")
    return missing


def subtitles_missing():
    out = []
    for lang in LANGS:
        keys = json.load(open(os.path.join(ASSETS, "lang", lang + ".json"), encoding="utf-8"))
        out += [f"{lang}: subtitles.chaincannon.{ev}" for ev in EVENTS if f"subtitles.chaincannon.{ev}" not in keys]
    return out


# ------------------------------------------------------------------ credits

AI_DISCLOSURE = (
    "Chain Cannon was made with AI assistance. The code, the generator that draws the textures, models and icon, and the synthesiser of\n"
    "the 1.0 sounds were written with Claude, an AI assistant by Anthropic, under the author's direction; the author designed, tested and\n"
    "reviewed the mod. The chain sounds are built from sound effects the author generated with ElevenLabs Sound Effects (paid plan,\n"
    "commercial use allowed), then cleaned, sliced and mixed by the scripts in `tools/audio/`. No assets are taken from Minecraft, other\n"
    "mods or stock sound sites.")

def write_credits(ref, used_by_event, placeholders):
    sources = proc.read_sources(ref)
    used = {}
    for ev, srcs in used_by_event.items():
        for s in srcs:
            used.setdefault(s, set()).add(ev)
    lines = ["# Credits", "",
             "Chain Cannon by LindIce. Code, textures, models and the icon: MIT (see LICENSE). Sounds: see below.", "",
             "## Code", "",
             "Written for Chain Cannon with the help of Claude (Anthropic), an AI assistant, under the author's direction. MIT.", "",
             "Runtime dependency (not bundled): [Fabric API](https://github.com/FabricMC/fabric) (Apache-2.0), on Fabric Loader (Apache-2.0)",
             "and Minecraft. Nothing else is bundled or shaded into the jar.", "",
             "## Textures, models, icon", "",
             "All original 16x16 pixel art and item models, drawn by the generator program `tools/AssetGen.java` (written with Claude), not",
             "copied or traced from Minecraft or any other mod. MIT. Files: `textures/item/*`, `textures/item/cannon/*`, `textures/item/hook/*`,",
             "`textures/entity/chain_link.png`, `textures/particle/spark_*.png`, `models/item/*`, `icon.png`.", "",
             "## Sounds", "", "### Chain sounds (`sounds/chain/`, the chain events)", "",
             "Built by `tools/audio/build-chain-sounds.py` from slices that `tools/audio/process-chain-sounds.py` cut from the recordings",
             "below. This list is generated from `reference/audio/SOURCES.csv` and names every recording actually used; only recordings with",
             "CC0, CC BY or an explicitly game-use-allowed license are used.", "",
             "| Recordings | Author | Source | License | Used in |", "|---|---|---|---|---|"]
    credit = []
    groups = {}
    for src in sorted(used):
        row = sources.get(src, {})
        status, _ = proc.license_verdict(row.get("license"), row.get("author"), row.get("url"))
        if status == "credit":
            credit.append(f"- \"{os.path.basename(src)}\" by {row['author']} ({row['url']}), licensed under {row['license']}.")
        key = (os.path.dirname(src), row.get("author", "?"), row.get("url", "?"), row.get("license", "?"))
        groups.setdefault(key, [set(), 0])
        groups[key][0] |= used[src]
        groups[key][1] += 1
    for (folder, author, url, lic), (events, count) in sorted(groups.items()):
        lines.append(f"| `{folder}/` ({count} file{'s' if count > 1 else ''}) | {author} | {url} | {lic} | {', '.join(sorted(events))} |")
    lines += ["", "**Attribution (CC BY):** " + ("" if credit else "none of the recordings used needs attribution.")]
    lines += credit
    lines += ["", "**Made from another role's recordings:** " + "; ".join(f"{ev}: {how}" for ev, how in DERIVED.items()) + ".", ""]
    if placeholders:
        lines += ["**Placeholders** (no usable recording yet; synthesised by `tools/audio/gen-chain-sounds.py`, original, MIT): "
                  + ", ".join(sorted(placeholders)) + ".", ""]
    else:
        lines += ["**Placeholders:** none; every chain event is built from recordings.", ""]
    lines += ["### 1.0 and 1.1 sounds (`sounds/*.ogg`)", "",
              "`fire*`, `impact*`, `bounce*`, `rattle`, `release*`, `break*`, `reload*`, `anchor*`, `creak`: synthesised by",
              "`tools/gen_sounds.py` (numpy: inharmonic metal partials, filtered noise, thumps; written with Claude). Original, MIT.", "",
              "To rebuild the chain sounds: `python tools/audio/process-chain-sounds.py`, then `python tools/audio/build-chain-sounds.py`",
              "(`pip install numpy scipy soundfile`).", "",
              "## AI disclosure", "", AI_DISCLOSURE, ""]
    with open(os.path.join(PROJECT, "CREDITS.md"), "w", encoding="utf-8", newline="\n") as f:
        f.write("\n".join(lines))


# ------------------------------------------------------------------ main

def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--ref", help="the reference/audio folder (for SOURCES.csv)")
    args = ap.parse_args()
    ref = proc.locate_ref(args.ref)
    index_csv = os.path.join(SLICES, "index.csv")
    if not os.path.exists(index_csv):
        sys.exit("build-chain-sounds: no slices; run tools/audio/process-chain-sounds.py first")
    with open(index_csv, newline="", encoding="utf-8") as f:
        pool = Pool(list(csv.DictReader(f)))
    synth = _load("gen_chain_sounds", "gen-chain-sounds.py")
    selftest_checks()

    if os.path.isdir(STAGE):
        shutil.rmtree(STAGE)
    os.makedirs(STAGE)
    with open(os.path.join(ASSETS, "sounds.json"), encoding="utf-8") as f:
        index = json.load(f)
    old_loudness = {}
    for ev, entry in index.items():
        if ev in EVENTS:
            vals = []
            for s in entry["sounds"]:
                p = os.path.join(ASSETS, "sounds", s["name"].split(":", 1)[1] + ".ogg")
                if os.path.exists(p):
                    y, _ = sf.read(p, dtype="float64")
                    vals.append(lufs(y) if _ == RATE else lufs(signal.resample_poly(y, 160, 147)))
            old_loudness[ev] = float(np.mean(vals)) if vals else float("nan")

    failures, table, used_by_event, placeholders, staged = [], [], {}, set(), set()
    for event, (prefix, recipe, variants, distance, loop, roles) in EVENTS.items():
        ctx = Ctx(event, pool)
        target = LOUDNESS[event]
        if all(pool.has(r, k) for r, k in roles):
            raw = recipe(ctx, variants)
            how = "recordings"
        else:
            placeholders.add(event)
            make = synth.SOUNDS[event][1]
            raw = [signal.resample_poly(make(v, np.random.default_rng(1200 + v)).astype(np.float64), 160, 147) for v in range(variants)]
            raw = [close_loop(x) for x in raw] if loop else raw
            how = "PLACEHOLDER (synthesised)"
        if event == "chain_grab_hand":
            HAND_FILES.update(ctx.files)
        used_by_event[event] = ctx.used
        names, levels, peaks, lengths = [], [], [], []
        for v, x in enumerate(raw):
            name = f"{prefix}{v + 1}" if variants > 1 else prefix
            ceiling = ENCODE_CEILING
            for attempt in range(5):
                y = finish_loop(x, target, ceiling) if loop else finish_oneshot(x, target)
                if not loop and attempt:
                    y = proc.normalize(y, target, ceiling)
                dec = encode(y, os.path.join(STAGE, name + ".ogg"))
                if np.max(np.abs(dec)) <= CHECK_CEILING:
                    break
                ceiling *= db(-0.5)
            peak = np.max(np.abs(dec))
            if peak > CHECK_CEILING:
                failures.append(f"{event}/{name}: decoded peak {20 * np.log10(peak):.2f} dBFS")
            ok, why = seam_ok(dec) if loop else clickless(dec)
            if not ok:
                failures.append(f"{event}/{name}: {'loop seam' if loop else 'click'} ({why})")
            levels.append(lufs(np.tile(dec, 2)) if loop else lufs(dec))
            peaks.append(20 * np.log10(peak))
            lengths.append(len(dec) / RATE)
            names.append({"name": "chaincannon:chain/" + name, "attenuation_distance": distance})
            staged.add("chain/" + name)
        spread_lu = max(levels) - min(levels)
        if not loop and not (3 <= variants <= 6):
            failures.append(f"{event}: {variants} variants (one-shots need 3 to 6)")
        if spread_lu > VARIANT_SPREAD:
            failures.append(f"{event}: variants spread {spread_lu:.2f} LU (> {VARIANT_SPREAD})")
        index[event] = {"subtitle": "subtitles.chaincannon." + event, "sounds": names}
        table.append({"event": event, "target_lufs": target, "min_lufs": round(min(levels), 1), "max_lufs": round(max(levels), 1),
                      "spread_lu": round(spread_lu, 2), "max_peak_dbfs": round(max(peaks), 2),
                      "length_s": f"{min(lengths):.2f}" if loop else f"{min(lengths):.2f}-{max(lengths):.2f}",
                      "variants": variants, "loop": loop, "was_lufs": round(old_loudness.get(event, float("nan")), 1), "made_from": how})

    failures += resolves(index, staged)
    failures += [f"missing subtitle {m}" for m in subtitles_missing()]

    print(f"{'event':22s} {'target':>7s} {'LUFS':>13s} {'spread':>7s} {'peak':>7s} {'length s':>10s} {'was':>6s}")
    for r in table:
        print(f"{r['event']:22s} {r['target_lufs']:7.1f} {r['min_lufs']:6.1f}..{r['max_lufs']:<6.1f} {r['spread_lu']:7.2f} "
              f"{r['max_peak_dbfs']:7.2f} {r['length_s']:>10s} {r['was_lufs']:6.1f}  {r['variants']}x {r['made_from']}")
    if failures:
        print("\nbuild-chain-sounds: FAILED, the mod's sounds were not changed:")
        for f in failures:
            print("  - " + f)
        sys.exit(1)

    # every check passed: replace the chain sounds, the index and the credits
    for name in os.listdir(OUT):
        if name.endswith(".ogg"):
            os.remove(os.path.join(OUT, name))
    for name in os.listdir(STAGE):
        shutil.move(os.path.join(STAGE, name), os.path.join(OUT, name))
    shutil.rmtree(STAGE)
    with open(os.path.join(ASSETS, "sounds.json"), "w", encoding="utf-8", newline="\n") as f:
        json.dump(index, f, indent=2)
        f.write("\n")
    leftover = resolves(index, set())
    if leftover:
        sys.exit("build-chain-sounds: after copying: " + "; ".join(leftover))
    write_credits(ref, used_by_event, placeholders)
    with open(os.path.join(HERE, "loudness.csv"), "w", newline="", encoding="utf-8") as f:
        w = csv.DictWriter(f, fieldnames=list(table[0].keys()))
        w.writeheader()
        w.writerows(table)
    used = set().union(*used_by_event.values())
    print(f"\nbuild-chain-sounds: {sum(r['variants'] for r in table)} files in {OUT}, {len(used)} recordings used, "
          f"placeholders: {', '.join(sorted(placeholders)) or 'none'}; all checks passed")


if __name__ == "__main__":
    main()
