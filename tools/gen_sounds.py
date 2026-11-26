"""Synthesises Chain Cannon's sounds (original, made from code) and writes them as OGG Vorbis into
src/main/resources/assets/chaincannon/sounds/, plus sounds.json.

Needs:  pip install soundfile numpy      Run from the project root:  python tools/gen_sounds.py

Every sound is built from the same few pieces: inharmonic metal partials (a struck iron bar), filtered noise bursts (powder, scraping,
air), and low thumps. Replace any .ogg with your own (same name) to change a sound.
"""
import json
import os
import sys

import numpy as np
import soundfile as sf

RATE = 44100
OUT = os.path.join("src", "main", "resources", "assets", "chaincannon", "sounds")
rng = np.random.default_rng(20261124)


def t(seconds):
    return np.arange(int(RATE * seconds)) / RATE


def env(n, attack=0.002, decay=0.2):
    x = np.arange(n) / RATE
    a = np.clip(x / max(attack, 1e-4), 0, 1)
    return a * np.exp(-x / decay)


def metal(seconds, base, decay, partials=(1.0, 2.76, 5.40, 8.93, 13.34), brightness=0.6):
    """A struck iron bar: inharmonic partials, the higher ones dying faster."""
    x = t(seconds)
    out = np.zeros_like(x)
    for i, p in enumerate(partials):
        f = base * p * (1 + rng.normal(0, 0.004))
        out += (brightness ** i) * np.sin(2 * np.pi * f * x + rng.uniform(0, 6.28)) * np.exp(-x / (decay / (1 + i * 0.6)))
    return out / max(1e-9, np.max(np.abs(out)))


def noise(seconds, lo=0.0, hi=1.0):
    """White noise smoothed (low-pass) and differenced (high-pass) to roughly band-limit it."""
    n = rng.normal(0, 1, int(RATE * seconds))
    if hi < 1.0:
        k = max(1, int(1 / hi))
        n = np.convolve(n, np.ones(k) / k, mode="same")
    if lo > 0.0:
        k = max(1, int(1 / lo))
        n = n - np.convolve(n, np.ones(k) / k, mode="same")
    return n / max(1e-9, np.max(np.abs(n)))


def thump(seconds, f0, f1, decay):
    x = t(seconds)
    f = f1 + (f0 - f1) * np.exp(-x / 0.05)
    phase = 2 * np.pi * np.cumsum(f) / RATE
    return np.sin(phase) * np.exp(-x / decay)


def mix(length, *parts):
    out = np.zeros(int(RATE * length))
    for start, sig, gain in parts:
        s = int(start * RATE)
        e = min(len(out), s + len(sig))
        out[s:e] += sig[: e - s] * gain
    return out


def finish(sig, peak=0.85):
    sig = sig - np.mean(sig)
    fade = min(len(sig), int(0.01 * RATE))
    sig[-fade:] *= np.linspace(1, 0, fade)
    return (sig / max(1e-9, np.max(np.abs(sig))) * peak).astype(np.float32)


def link_clink(base):
    return metal(0.12, base, 0.03, brightness=0.7) * env(int(0.12 * RATE), 0.001, 0.03)


def fire(v):
    """Powder crack, a low thump, the chain whipping out behind the hook."""
    crack = noise(0.25, lo=0.05) * env(int(0.25 * RATE), 0.001, 0.035)
    boom = thump(0.5, 140, 45, 0.12)
    whip = noise(0.5, hi=0.4) * env(int(0.5 * RATE), 0.08, 0.15)
    parts = [(0, crack, 0.9), (0, boom, 1.0), (0.05, whip, 0.25)]
    for i in range(6 + v):
        parts.append((0.05 + i * 0.045 + rng.uniform(0, 0.01), link_clink(rng.uniform(1800, 2600)), 0.18))
    return finish(mix(0.6, *parts))


def impact(v):
    """Iron claws biting into stone: a sharp clank, grit, a short ring."""
    clank = metal(0.6, rng.uniform(380, 460), 0.18) * env(int(0.6 * RATE), 0.001, 0.2)
    grit = noise(0.2, lo=0.1) * env(int(0.2 * RATE), 0.001, 0.04)
    thud = thump(0.25, 110, 60, 0.06)
    return finish(mix(0.6, (0, clank, 0.8), (0, grit, 0.5), (0, thud, 0.6)))


def bounce(v):
    """Glancing off: a higher, thinner ping with no bite."""
    ping = metal(0.5, rng.uniform(900, 1100), 0.15, brightness=0.5)
    scrape = noise(0.15, lo=0.2) * env(int(0.15 * RATE), 0.001, 0.05)
    return finish(mix(0.5, (0, ping, 0.8), (0, scrape, 0.3)))


def rattle(v):
    """One second of links running through gloved hands, made to loop (no fade-in, a short crossfade)."""
    length = 1.0
    parts = []
    tt = 0.0
    while tt < length - 0.05:
        parts.append((tt, link_clink(rng.uniform(1500, 3200)), rng.uniform(0.15, 0.4)))
        tt += rng.uniform(0.03, 0.08)
    sig = mix(length, *parts) + noise(length, hi=0.3) * 0.05
    x = int(0.05 * RATE)
    sig[:x] = sig[:x] * np.linspace(0, 1, x) + sig[-x:] * np.linspace(1, 0, x)
    sig = sig[:-x]
    return (sig / max(1e-9, np.max(np.abs(sig))) * 0.8).astype(np.float32)


def release(v):
    """The hook pulled free and the chain reeling in: a clack and a quick run of links."""
    clack = metal(0.3, 700, 0.06) * env(int(0.3 * RATE), 0.001, 0.06)
    parts = [(0, clack, 0.7)]
    for i in range(10):
        parts.append((0.05 + i * 0.03, link_clink(rng.uniform(2000, 3000)), 0.25 * (1 - i / 12)))
    return finish(mix(0.5, *parts))


def snap(v):
    """A link breaking under load: hard crack, high ring, links scattering."""
    crack = noise(0.15, lo=0.08) * env(int(0.15 * RATE), 0.0005, 0.02)
    ring = metal(0.9, rng.uniform(1200, 1400), 0.3, brightness=0.75)
    parts = [(0, crack, 1.0), (0, ring, 0.5)]
    for i in range(8):
        parts.append((0.08 + rng.uniform(0, 0.4), link_clink(rng.uniform(1500, 2800)), 0.3))
    return finish(mix(0.9, *parts))


def reload(v):
    """Two dry clicks: the next hook seated in the muzzle."""
    c1 = metal(0.08, 1800, 0.012) * env(int(0.08 * RATE), 0.0005, 0.012)
    c2 = metal(0.1, 1300, 0.02) * env(int(0.1 * RATE), 0.0005, 0.02)
    return finish(mix(0.3, (0, c1, 0.8), (0.12, c2, 1.0)), 0.6)


def anchor(v):
    """An anchor biting and the chain snapping taut: a struck iron twang that bends down in pitch, and a short run of links."""
    x = t(0.9)
    base = rng.uniform(260, 320)
    bend = base * (1.0 + 0.25 * np.exp(-x / 0.05))
    phase = 2 * np.pi * np.cumsum(bend) / RATE
    twang = (np.sin(phase) + 0.45 * np.sin(2.76 * phase) + 0.2 * np.sin(5.4 * phase)) * np.exp(-x / 0.25)
    clank = metal(0.3, rng.uniform(500, 600), 0.08) * env(int(0.3 * RATE), 0.001, 0.08)
    parts = [(0, twang, 0.8), (0, clank, 0.6)]
    for i in range(5):
        parts.append((0.06 + i * 0.035, link_clink(rng.uniform(1800, 2800)), 0.2))
    return finish(mix(0.9, *parts))


def creak(v):
    """One second of a loaded chain under a moving climber, made to loop: slow groaning links and a faint metal squeak."""
    length = 1.0
    parts = []
    tt = 0.0
    while tt < length - 0.1:
        groan = metal(0.25, rng.uniform(140, 200), 0.12, brightness=0.4) * env(int(0.25 * RATE), 0.03, 0.1)
        parts.append((tt, groan, rng.uniform(0.3, 0.5)))
        parts.append((tt + 0.02, link_clink(rng.uniform(1200, 2000)), 0.12))
        tt += rng.uniform(0.18, 0.3)
    x = t(length)
    squeak = np.sin(2 * np.pi * (900 + 60 * np.sin(2 * np.pi * 1.5 * x)) * x) * 0.04
    sig = mix(length, *parts) + squeak + noise(length, hi=0.2) * 0.03
    xf = int(0.05 * RATE)
    sig[:xf] = sig[:xf] * np.linspace(0, 1, xf) + sig[-xf:] * np.linspace(1, 0, xf)
    sig = sig[:-xf]
    return (sig / max(1e-9, np.max(np.abs(sig))) * 0.7).astype(np.float32)


SOUNDS = {
    "item.chain_cannon.fire": ("fire", fire, 3, "subtitles.chaincannon.fire"),
    "item.chain_cannon.reload": ("reload", reload, 2, "subtitles.chaincannon.reload"),
    "entity.grapple_hook.impact": ("impact", impact, 3, "subtitles.chaincannon.impact"),
    "entity.grapple_hook.bounce": ("bounce", bounce, 2, "subtitles.chaincannon.bounce"),
    "entity.grapple_hook.rattle": ("rattle", rattle, 1, "subtitles.chaincannon.rattle"),
    "entity.grapple_hook.release": ("release", release, 2, "subtitles.chaincannon.release"),
    "entity.grapple_hook.break": ("break", snap, 2, "subtitles.chaincannon.break"),
    "block.chain_line.anchor": ("anchor", anchor, 2, "subtitles.chaincannon.anchor"),
    "block.chain_line.creak": ("creak", creak, 1, "subtitles.chaincannon.creak"),
}


def main():
    os.makedirs(OUT, exist_ok=True)
    index = {}
    for event, (name, make, variants, subtitle) in SOUNDS.items():
        files = []
        for v in range(variants):
            fname = f"{name}{v + 1}" if variants > 1 else name
            sf.write(os.path.join(OUT, fname + ".ogg"), make(v), RATE, format="OGG", subtype="VORBIS")
            files.append("chaincannon:" + fname)
        index[event] = {"subtitle": subtitle, "sounds": files}
    with open(os.path.join(os.path.dirname(OUT), "sounds.json"), "w", encoding="utf-8") as f:
        json.dump(index, f, indent=2)
        f.write("\n")
    print("gen_sounds:", sum(v[2] for v in SOUNDS.values()), "files in", OUT)


if __name__ == "__main__":
    sys.exit(main())
