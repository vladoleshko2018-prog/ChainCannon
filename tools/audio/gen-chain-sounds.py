"""Chain Cannon 1.2 chain sounds: synthesised from parameters, no samples (original work, released with the mod under MIT; see CREDITS.md).

Since 1.2.1 the shipped chain sounds are built from recordings by process-chain-sounds.py and build-chain-sounds.py; this generator is
their placeholder fallback (build-chain-sounds.py uses it for any event that has no usable recording). Running it on its own puts the
synthesised 1.2.0 set back.

Run from the project root:   python tools/audio/gen-chain-sounds.py
Needs:                       pip install numpy scipy soundfile

Writes mono, normalised OGG Vorbis files to src/main/resources/assets/chaincannon/sounds/chain/ and merges their events into sounds.json
(with attenuation distances: 16 blocks for grips and loops, 32 for the cannon, impacts, snaps and stress). Every sound is built from a few
layers: short damped metallic resonances (struck iron links), filtered noise bursts (leather, grit, air), band-passed rattles (many tiny link
ticks), slow modulated creaks (a loaded chain), and a light reverb. Loops are crossfaded end-to-start so they repeat without a click.
Each generator takes a variant number and a seeded random source, so a run always reproduces the same files.
"""
import json
import os

import numpy as np
import soundfile as sf
from scipy import signal

RATE = 44100
ROOT = os.path.join("src", "main", "resources", "assets", "chaincannon")
OUT = os.path.join(ROOT, "sounds", "chain")
PEAK = 0.85                      # about -1.4 dBFS: headroom for the Vorbis encoder, never clipping


def secs(n):
    return np.arange(int(RATE * n)) / RATE


def band(x, lo, hi, order=2):
    """Band-pass (lo or hi may be None for high- or low-pass)."""
    nyq = RATE / 2
    if lo is None:
        b, a = signal.butter(order, hi / nyq, "low")
    elif hi is None:
        b, a = signal.butter(order, lo / nyq, "high")
    else:
        b, a = signal.butter(order, [lo / nyq, hi / nyq], "band")
    return signal.lfilter(b, a, x)


def env(n, attack, decay):
    t = np.arange(n) / RATE
    return np.clip(t / max(attack, 1e-4), 0, 1) * np.exp(-t / decay)


def resonance(rng, length, base, decay, partials=(1.0, 2.76, 5.40, 8.93), bright=0.55):
    """A struck iron link: inharmonic partials, the higher ones dying faster."""
    t = secs(length)
    out = np.zeros_like(t)
    for i, p in enumerate(partials):
        f = base * p * (1 + rng.normal(0, 0.006))
        out += bright ** i * np.sin(2 * np.pi * f * t + rng.uniform(0, 6.28)) * np.exp(-t / (decay / (1 + 0.7 * i)))
    return out


def noise(rng, length):
    return rng.normal(0, 1, int(RATE * length))


def tick(rng, base_lo=1500, base_hi=3200, length=0.06):
    """One tiny link knocking against the next."""
    return resonance(rng, length, rng.uniform(base_lo, base_hi), 0.012, bright=0.6) * env(int(RATE * length), 0.0005, 0.012)


def mix(length, *parts):
    out = np.zeros(int(RATE * length))
    for start, sig, gain in parts:
        s = int(start * RATE)
        e = min(len(out), s + len(sig))
        if e > s:
            out[s:e] += sig[: e - s] * gain
    return out


def rattle(rng, length, density, decay=None, lo=1500, hi=3200, gain=0.3):
    """Many link ticks: density per second, thinning out with decay (seconds) if given."""
    parts = []
    t = 0.0
    while t < length - 0.06:
        level = gain * (np.exp(-t / decay) if decay else 1.0) * rng.uniform(0.5, 1.0)
        parts.append((t, tick(rng, lo, hi), level))
        t += rng.exponential(1.0 / density)
    return mix(length, *parts)


def reverb(x, rng, size=0.35, wet=0.15):
    """A small room: convolution with decaying, darkened noise."""
    ir = band(rng.normal(0, 1, int(RATE * size)), None, 5000) * np.exp(-np.arange(int(RATE * size)) / RATE / (size / 4))
    ir /= np.sqrt(np.sum(ir ** 2)) + 1e-9
    wet_sig = signal.fftconvolve(x, ir)[: len(x) + len(ir)]
    out = np.concatenate([x, np.zeros(len(ir))])[: len(wet_sig)]
    return out * (1 - wet) + wet_sig * wet


def finish(x, peak=PEAK, fade=0.01):
    x = x - np.mean(x)
    n = min(len(x), int(fade * RATE))
    x[-n:] *= np.linspace(1, 0, n)
    idx = np.nonzero(np.abs(x) > 1e-4 * np.max(np.abs(x)))[0]
    if len(idx):
        x = x[: idx[-1] + 1]
    return (x / (np.max(np.abs(x)) + 1e-9) * peak).astype(np.float32)


def loopify(x, cross=0.12, peak=0.8):
    """Seamless loop: the tail is crossfaded over the head, so the end flows into the start."""
    n = int(cross * RATE)
    head, body, tail = x[:n], x[n:-n], x[-n:]
    fade = np.linspace(0, 1, n)
    joined = np.concatenate([body, tail * (1 - fade) + head * fade])
    joined = joined - np.mean(joined)
    return (joined / (np.max(np.abs(joined)) + 1e-9) * peak).astype(np.float32)


# ------------------------------------------------------------------ the sounds

def grab_hand(v, rng):
    """A gloved hand landing on the chain: leather slap, a muffled clank, two tiny link ticks."""
    slap = band(noise(rng, 0.03), 300, 1600) * env(int(RATE * 0.03), 0.001, 0.008)
    clank = resonance(rng, 0.3, rng.uniform(650, 1050), 0.035, bright=0.45) * env(int(RATE * 0.3), 0.001, 0.04)
    x = mix(0.35, (0, slap, 0.9), (0.004, clank, 0.55), (rng.uniform(0.03, 0.06), tick(rng), 0.25), (rng.uniform(0.07, 0.12), tick(rng), 0.15))
    return finish(reverb(x, rng, 0.25, 0.1), 0.8)


def slide(v, rng):
    """Links racing through gloved hands: hiss, dense ticks, a low rumble. Looped."""
    length = 2.2
    t = secs(length)
    hiss = band(noise(rng, length), 1500, 5000) * (0.6 + 0.4 * np.sin(2 * np.pi * 3.1 * t) * np.sin(2 * np.pi * 0.7 * t))
    rumble = band(noise(rng, length), 70, 160) * 0.8
    ticks = rattle(rng, length, 32, lo=1800, hi=3600, gain=0.35)
    return loopify(hiss * 0.25 + rumble * 0.2 + ticks)


def tension(v, rng):
    """A loaded chain: a slow low creak with pulses and a wandering pitch. Looped."""
    length = 3.0
    t = secs(length)
    f = 105 + 18 * np.sin(2 * np.pi * 0.33 * t) + 6 * np.sin(2 * np.pi * 0.9 * t)
    phase = 2 * np.pi * np.cumsum(f) / RATE
    saw = signal.sawtooth(phase) * (0.55 + 0.45 * np.sin(2 * np.pi * 11 * t) ** 2)
    creak = band(saw, 150, 1400) * (0.5 + 0.5 * np.sin(2 * np.pi * 0.5 * t) ** 2)
    groan = resonance(rng, length, 140, 1.2, bright=0.4) * 0.15
    return loopify(creak * 0.5 + groan + rattle(rng, length, 3, lo=1200, hi=2200, gain=0.1), peak=0.7)


def hang_idle(v, rng):
    """A link settling under a still climber: one or two soft clinks and a faint creak. Very quiet in game."""
    creak = band(signal.sawtooth(2 * np.pi * np.cumsum(np.full(int(RATE * 0.5), 120.0 + 15 * v)) / RATE), 200, 900) * env(int(RATE * 0.5), 0.08, 0.15)
    x = mix(0.7, (0, creak, 0.25), (0.15, tick(rng, 1200, 2200, 0.1), 0.5), (0.32, tick(rng, 1200, 2200, 0.1), 0.3))
    return finish(reverb(x, rng, 0.3, 0.12), 0.6)


def grab(v, rng):
    """Taking hold of a chain line: a firm slap, a solid clank, a short rattle."""
    slap = band(noise(rng, 0.04), 250, 1400) * env(int(RATE * 0.04), 0.001, 0.012)
    clank = resonance(rng, 0.45, rng.uniform(420, 560), 0.09) * env(int(RATE * 0.45), 0.001, 0.1)
    x = mix(0.5, (0, slap, 1.0), (0.005, clank, 0.7), (0.03, rattle(rng, 0.25, 40, 0.08), 1.0))
    return finish(reverb(x, rng, 0.3, 0.12))


def release(v, rng):
    """Letting go: the freed links swing and rattle out over a second and a half."""
    clack = resonance(rng, 0.3, rng.uniform(600, 800), 0.06) * env(int(RATE * 0.3), 0.001, 0.06)
    x = mix(1.8, (0, clack, 0.6), (0.02, rattle(rng, 1.7, 28, decay=0.45 + 0.1 * v), 1.0))
    return finish(reverb(x, rng, 0.45, 0.18))


def jump_off(v, rng):
    """Jumping off: the release, plus a rush of air."""
    length = 0.9
    t = secs(length)
    air = noise(rng, length)
    sweep = np.sum([band(air, f, f * 1.6) * np.exp(-((t - c) / 0.12) ** 2) for f, c in [(400, 0.1), (700, 0.2), (1100, 0.32), (800, 0.45)]], axis=0)
    rel = release(v, rng)[: int(RATE * length)]
    x = mix(length, (0, rel, 0.7), (0, sweep, 0.6))
    return finish(x)


def grip_warning(v, rng):
    """The grip giving way: a straining creak that rises, and a glove slipping on iron."""
    length = 0.8
    t = secs(length)
    f = 150 + 90 * t / length
    creak = band(signal.sawtooth(2 * np.pi * np.cumsum(f) / RATE), 200, 1500) * env(int(RATE * length), 0.1, 0.4)
    squeak = band(noise(rng, length), 1700, 2100, order=3) * np.exp(-((t - 0.45) / 0.1) ** 2)
    return finish(creak * 0.6 + squeak * 0.8)


def cannon_fire(v, rng):
    """The cannon: powder crack, a low thump, the chain whipping out behind the hook."""
    crack = band(noise(rng, 0.25), 600, None) * env(int(RATE * 0.25), 0.001, 0.03)
    t = secs(0.6)
    f = 45 + 100 * np.exp(-t / 0.05)
    thump = np.sin(2 * np.pi * np.cumsum(f) / RATE) * np.exp(-t / 0.12)
    whip = band(noise(rng, 0.5), None, 2500) * env(int(RATE * 0.5), 0.08, 0.15)
    x = mix(0.7, (0, crack, 0.9), (0, thump, 1.0), (0.04, whip, 0.25), (0.05, rattle(rng, 0.4, 25, 0.2, 1800, 2800), 0.8))
    return finish(reverb(x, rng, 0.5, 0.12))


def impact(material):
    def make(v, rng):
        if material == "stone":
            ring = resonance(rng, 0.6, rng.uniform(380, 460), 0.16) * env(int(RATE * 0.6), 0.001, 0.18)
            grit = band(noise(rng, 0.2), 1500, None) * env(int(RATE * 0.2), 0.001, 0.04)
            x = mix(0.6, (0, ring, 0.8), (0, grit, 0.5))
        elif material == "wood":
            t = secs(0.4)
            knock = np.sin(2 * np.pi * rng.uniform(170, 210) * t) * np.exp(-t / 0.05) + 0.5 * np.sin(2 * np.pi * 480 * t) * np.exp(-t / 0.02)
            chip = band(noise(rng, 0.08), 800, 3000) * env(int(RATE * 0.08), 0.001, 0.015)
            clank = resonance(rng, 0.3, 520, 0.05) * env(int(RATE * 0.3), 0.001, 0.05)
            x = mix(0.4, (0, knock, 1.0), (0, chip, 0.4), (0, clank, 0.35))
        elif material == "metal":
            ring = resonance(rng, 1.4, rng.uniform(900, 1150), 0.5, partials=(1.0, 2.32, 4.25, 6.63, 9.38), bright=0.7)
            ring *= env(int(RATE * 1.4), 0.0005, 0.5)
            x = mix(1.4, (0, ring, 0.9), (0, band(noise(rng, 0.05), 3000, None) * env(int(RATE * 0.05), 0.0005, 0.008), 0.4))
        else:
            t = secs(0.35)
            thud = np.sin(2 * np.pi * np.cumsum(90 + 60 * np.exp(-t / 0.03)) / RATE) * np.exp(-t / 0.07)
            muffle = band(resonance(rng, 0.3, 500, 0.04), None, 1200) * env(int(RATE * 0.3), 0.001, 0.04)
            x = mix(0.4, (0, thud, 1.0), (0, muffle, 0.4), (0, band(noise(rng, 0.1), None, 900) * env(int(RATE * 0.1), 0.001, 0.03), 0.5))
        return finish(reverb(x, rng, 0.4, 0.12))
    return make


def pull_loop(v, rng):
    """The grapple reeling in: a ratchet clicking, the chain rattling over it, a low winch hum. Looped."""
    length = 1.6
    t = secs(length)
    clicks = mix(length, *[(i / 18.0, tick(rng, 2400, 3000, 0.04), 0.5) for i in range(int(length * 18))])
    hum = np.sin(2 * np.pi * 70 * t) * 0.15 + band(noise(rng, length), 60, 140) * 0.25
    return loopify(clicks + rattle(rng, length, 22, gain=0.25) + hum)


def snap(v, rng):
    """A chain giving way: a hard crack, a high ring, links scattering."""
    crack = band(noise(rng, 0.15), 500, None) * env(int(RATE * 0.15), 0.0005, 0.02)
    ring = resonance(rng, 1.0, rng.uniform(1200, 1400), 0.3, bright=0.75)
    x = mix(1.1, (0, crack, 1.0), (0, ring, 0.5), (0.06, rattle(rng, 0.9, 20, 0.3), 1.0))
    return finish(reverb(x, rng, 0.5, 0.15))


def stress(v, rng):
    """Half a second before a chain breaks: a deep groan sliding down, creak pulses, grit trickling."""
    length = 0.9
    t = secs(length)
    f = 95 - 25 * t / length
    groan = band(signal.sawtooth(2 * np.pi * np.cumsum(f) / RATE), 120, 800) * (0.6 + 0.4 * np.sin(2 * np.pi * 9 * t) ** 2)
    groan *= env(int(RATE * length), 0.05, 0.5)
    grit = band(noise(rng, length), 2500, None) * (rng.random(int(RATE * length)) > 0.995) * 3
    return finish(reverb(groan * 0.8 + grit * 0.4 + resonance(rng, length, 160, 0.5) * 0.2, rng, 0.4, 0.15))


# event: (file prefix, generator, variants, attenuation distance in blocks)
SOUNDS = {
    "chain_grab_hand": ("hand", grab_hand, 5, 16),
    "chain_slide": ("slide", slide, 1, 16),
    "chain_tension": ("tension", tension, 1, 16),
    "chain_hang_idle": ("idle", hang_idle, 2, 16),
    "chain_grab": ("grab", grab, 2, 16),
    "chain_release": ("release", release, 3, 16),
    "chain_jump_off": ("jump", jump_off, 2, 16),
    "grip_warning": ("grip_warning", grip_warning, 1, 16),
    "cannon_fire": ("fire", cannon_fire, 3, 32),
    "hook_impact_stone": ("impact_stone", impact("stone"), 2, 32),
    "hook_impact_wood": ("impact_wood", impact("wood"), 2, 32),
    "hook_impact_metal": ("impact_metal", impact("metal"), 2, 32),
    "hook_impact_generic": ("impact_generic", impact("generic"), 2, 32),
    "grapple_pull_loop": ("pull_loop", pull_loop, 1, 32),
    "chain_snap": ("snap", snap, 2, 32),
    "chain_stress": ("stress", stress, 2, 32),
}


def main():
    os.makedirs(OUT, exist_ok=True)
    index_path = os.path.join(ROOT, "sounds.json")
    with open(index_path, encoding="utf-8") as f:
        index = json.load(f)
    for n, (event, (prefix, make, variants, distance)) in enumerate(SOUNDS.items()):
        names = []
        for v in range(variants):
            rng = np.random.default_rng(1200 + n * 16 + v)
            name = f"{prefix}{v + 1}" if variants > 1 else prefix
            data = make(v, rng)
            assert np.max(np.abs(data)) <= 0.95, f"{name} would clip"
            sf.write(os.path.join(OUT, name + ".ogg"), data, RATE, format="OGG", subtype="VORBIS")
            names.append({"name": "chaincannon:chain/" + name, "attenuation_distance": distance})
        index[event] = {"subtitle": "subtitles.chaincannon." + event, "sounds": names}
    with open(index_path, "w", encoding="utf-8", newline="\n") as f:
        json.dump(index, f, indent=2)
        f.write("\n")
    print("gen-chain-sounds:", sum(s[2] for s in SOUNDS.values()), "files in", OUT)


if __name__ == "__main__":
    main()
