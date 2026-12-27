#!/usr/bin/env python3
"""Regenerate the bundled Replay 26 backing track (requires numpy)."""
from __future__ import annotations

import math
import re
import wave
from pathlib import Path

import numpy as np

RATE = 44_100
BEAT = 6.5 / 12.0
ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / "android/app/src/main/assets/replay26/soundtrack.wav"
CUE_SOURCE = ROOT / "android/app/src/main/java/app/trosic/replay26/ReplayCues.kt"


def cue(name: str) -> float:
    source = CUE_SOURCE.read_text()
    match = re.search(rf"const val {re.escape(name)} = ([0-9.]+)", source)
    if not match:
        raise ValueError(f"ReplayCues.{name} is missing or is not a numeric cue")
    return float(match.group(1))


LENGTH = cue("DURATION")
OFFSET = cue("MONTHS") % BEAT


def cue_list(name: str) -> list[float]:
    source = CUE_SOURCE.read_text()
    match = re.search(rf"val {re.escape(name)} = listOf[(](.*?)[)]", source, re.S)
    if not match:
        raise ValueError(f"ReplayCues.{name} list is missing")
    values = []
    for token in match.group(1).split(","):
        token = token.strip()
        if not token:
            continue
        values.append(cue(token) if token[0].isalpha() else float(token))
    return values


def samples(seconds: float, fn):
    t = np.arange(int(seconds * RATE), dtype=np.float64) / RATE
    return fn(t)


def main() -> None:
    rng = np.random.default_rng(26)
    mix = np.zeros(int(LENGTH * RATE), dtype=np.float64)

    def add(at: float, sound: np.ndarray, gain: float) -> None:
        start = max(0, int(at * RATE))
        count = min(sound.size, mix.size - start)
        if count > 0:
            mix[start : start + count] += sound[:count] * gain

    def kick() -> np.ndarray:
        return samples(.35, lambda t: np.sin(2 * math.pi * (48 * t + 90 * (1 - np.exp(-t * 30)) / 30)) * np.exp(-t * 11))

    def noise(seconds: float, decay: float) -> np.ndarray:
        n = rng.standard_normal(int(seconds * RATE))
        high = np.empty_like(n)
        high[0] = n[0]
        high[1:] = n[1:] - n[:-1]
        t = np.arange(n.size, dtype=np.float64) / RATE
        return high * np.exp(-t * decay)

    def tone(freq: float, seconds: float, decay: float, attack: float = .005) -> np.ndarray:
        return samples(seconds, lambda t: (np.sin(2 * math.pi * freq * t) + .3 * np.sin(4 * math.pi * freq * t) +
            .12 * np.sin(6 * math.pi * freq * t)) * np.minimum(1.0, t / attack) * np.exp(-t * decay))

    def whoosh(seconds: float = .55) -> np.ndarray:
        n = rng.standard_normal(int(seconds * RATE))
        filt = np.convolve(n, np.ones(12) / 12, mode="same")
        t = np.arange(n.size, dtype=np.float64) / RATE
        return filt * np.sin(math.pi * np.arange(n.size) / max(1, n.size - 1)) ** 3

    chords = ((57, 60, 64), (53, 57, 60), (48, 55, 64), (55, 59, 62))
    bar = BEAT * 4
    step = 0
    t = OFFSET
    while t < LENGTH:
        chord = chords[int((t - OFFSET) / bar) % 4]
        quiet = cue("TOP_SONG") <= t < cue("SONG_REVEAL")
        if not quiet and t >= 1.0:
            add(t, kick(), .75)
            add(t + BEAT / 2, noise(.08, 60.0), .10)
            add(t + BEAT / 2, tone(440 * 2 ** ((chord[0] - 12 - 69) / 12), .26, 9.0), .20)
            if step % 2 == 1:
                add(t, noise(.2, 24.0), .16)
        for index, note in enumerate((chord[0], chord[2], chord[1], chord[2])):
            add(t + index * BEAT / 4, tone(440 * 2 ** ((note + 12 - 69) / 12), .3, 12.0), .07 if quiet else .045)
        if step % 4 == 0:
            for note in chord:
                add(t, tone(440 * 2 ** ((note - 69) / 12), bar, .7, .25), .045)
        t += BEAT
        step += 1

    for cut in cue_list("soundtrackWhooshes"):
        add(cut - .3, whoosh(), .5)
    for hit in cue_list("soundtrackImpacts"):
        add(hit, kick(), .9)
        add(hit, noise(1.3, 3.2), .14)
    for end in (cue("TOP_ARTIST"), cue("SONG_REVEAL")):
        riser = noise(1.6, 0.0)
        riser *= (np.arange(riser.size, dtype=np.float64) / riser.size) ** 3
        add(end - 1.6, riser, .16)
    for start, duration in ((cue("MINUTES_COUNTER"), 1.7), (cue("BIGGEST_DAY_COUNTER"), 1.0),
                           (cue("LIBRARY_SONGS_COUNTER"), .95), (cue("LIBRARY_ALBUMS_COUNTER"), .95),
                           (cue("LIBRARY_ARTISTS_COUNTER"), .95), (cue("SUMMARY_MINUTES_COUNTER"), 1.2)):
        x = 0.0
        while x < duration:
            add(start + x, tone(1900.0, .03, 120.0), .05)
            x += .07

    mix = np.tanh(mix * 1.1)
    fade = int(.6 * RATE)
    mix[-fade:] *= np.linspace(1.0, 0.0, fade)
    peak = max(1e-6, float(np.max(np.abs(mix))))
    pcm = np.clip(mix * (.89 / peak) * 32767, -32768, 32767).astype("<i2")
    OUT.parent.mkdir(parents=True, exist_ok=True)
    with wave.open(str(OUT), "wb") as output:
        output.setnchannels(1)
        output.setsampwidth(2)
        output.setframerate(RATE)
        output.writeframes(pcm.tobytes())


if __name__ == "__main__":
    main()
