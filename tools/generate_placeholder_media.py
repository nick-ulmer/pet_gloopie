"""
Procedural PNG Icon & WAV Sound Effect Generator for Pet Gloopie
=================================================================

Creates self-contained placeholder PNG icons and cute aquatic WAV sound cues in
`app/src/main/assets/placeholders/` using only the Python standard library.
Real extracted Palworld icons (`pals/*/icon.png`, `icons_and_ui/*.png`) and
Palworld audio files (`audio/custom/*.ogg|wav`) take automatic priority when supplied.
"""

from __future__ import annotations

import math
import struct
import wave
import zlib
from pathlib import Path
from typing import Callable, List, Tuple


def write_png_rgba(path: Path, width: int, height: int, pixel_fn: Callable[[int, int], Tuple[int, int, int, int]]) -> None:
    raw = bytearray()
    for y in range(height):
        raw.append(0)  # filter type 0 (None)
        for x in range(width):
            r, g, b, a = pixel_fn(x, y)
            raw.extend((r & 0xFF, g & 0xFF, b & 0xFF, a & 0xFF))

    def chunk(tag: bytes, data: bytes) -> bytes:
        return struct.pack(">I", len(data)) + tag + data + struct.pack(">I", zlib.crc32(tag + data) & 0xFFFFFFFF)

    ihdr = struct.pack(">IIBBBBB", width, height, 8, 6, 0, 0, 0)
    idat = zlib.compress(bytes(raw), level=9)
    png_bytes = b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", ihdr) + chunk(b"IDAT", idat) + chunk(b"IEND", b"")
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_bytes(png_bytes)


def make_pal_icon(path: Path, bg_rgb: Tuple[int, int, int], body_rgb: Tuple[int, int, int], crest_rgb: Tuple[int, int, int]) -> None:
    size = 96
    cx, cy = size * 0.5, size * 0.53

    def px(x: int, y: int) -> Tuple[int, int, int, int]:
        dx, dy = (x - cx) / (size * 0.45), (y - cy) / (size * 0.45)
        dist = math.sqrt(dx * dx + dy * dy)
        # Circular badge alpha mask
        edge = math.sqrt(((x - size * 0.5) / (size * 0.47)) ** 2 + ((y - size * 0.5) / (size * 0.47)) ** 2)
        if edge > 1.0:
            return (0, 0, 0, 0)
        alpha = int(max(0.0, min(1.0, (1.0 - edge) * 18.0)) * 255)

        # Head + cute ears + crest
        in_head = (dx * dx + (dy * 1.05) ** 2) < 0.34
        in_ear_l = ((dx + 0.56) ** 2 + (dy + 0.18) ** 2) < 0.04
        in_ear_r = ((dx - 0.56) ** 2 + (dy + 0.18) ** 2) < 0.04
        in_crest = abs(dx) < (0.14 * max(0.0, 1.0 - (dy + 0.72) * 2.2)) and -0.82 < dy < -0.45

        # Eyes & cheeks
        eye_l = ((dx + 0.21) ** 2 / 0.008 + (dy + 0.04) ** 2 / 0.014) < 1.0
        eye_r = ((dx - 0.21) ** 2 / 0.008 + (dy + 0.04) ** 2 / 0.014) < 1.0
        shine_l = ((dx + 0.19) ** 2 + (dy + 0.08) ** 2) < 0.0018
        shine_r = ((dx - 0.23) ** 2 + (dy + 0.08) ** 2) < 0.0018
        cheek_l = ((dx + 0.32) ** 2 / 0.012 + (dy - 0.12) ** 2 / 0.005) < 1.0
        cheek_r = ((dx - 0.32) ** 2 / 0.012 + (dy - 0.12) ** 2 / 0.005) < 1.0

        if shine_l or shine_r:
            return (255, 255, 255, alpha)
        if eye_l or eye_r:
            return (20, 28, 56, alpha)
        if cheek_l or cheek_r:
            return (255, 130, 172, alpha)
        if in_crest:
            return (*crest_rgb, alpha)
        if in_head or in_ear_l or in_ear_r:
            shade = max(0.72, 1.0 - dist * 0.28)
            return (int(body_rgb[0] * shade), int(body_rgb[1] * shade), int(body_rgb[2] * shade), alpha)
        return (*bg_rgb, alpha)

    write_png_rgba(path, size, size, px)


def make_berry_icon(path: Path) -> None:
    size = 64

    def px(x: int, y: int) -> Tuple[int, int, int, int]:
        dx, dy = (x - 32) / 22.0, (y - 36) / 20.0
        in_berry = (dx * dx + dy * dy) < 0.72
        in_leaf = ((dx * 0.8) ** 2 + (dy + 0.92) ** 2 * 4.5) < 0.28
        in_shine = ((dx + 0.28) ** 2 + (dy + 0.25) ** 2) < 0.06
        if in_shine and in_berry:
            return (220, 252, 255, 255)
        if in_leaf:
            return (82, 224, 110, 255)
        if in_berry:
            t = max(0.55, 1.0 - (dy + 0.8) * 0.25)
            return (int(42 * t), int(218 * t), int(255 * t), 255)
        return (0, 0, 0, 0)

    write_png_rgba(path, size, size, px)


def make_ball_icon(path: Path) -> None:
    size = 64

    def px(x: int, y: int) -> Tuple[int, int, int, int]:
        dx, dy = (x - 32) / 24.0, (y - 32) / 24.0
        r2 = dx * dx + dy * dy
        if r2 > 0.88:
            return (0, 0, 0, 0)
        if abs(dx) < 0.28:
            return (255, 248, 225, 255)
        if dx < 0:
            return (255, 98, 138, 255)
        return (56, 182, 255, 255)

    write_png_rgba(path, size, size, px)


def write_wav(path: Path, samples: List[float], sample_rate: int = 22050) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    with wave.open(str(path), "wb") as wf:
        wf.setnchannels(1)
        wf.setsampwidth(2)
        wf.setframerate(sample_rate)
        pcm = bytearray()
        for s in samples:
            clamped = max(-1.0, min(1.0, s))
            pcm.extend(struct.pack("<h", int(clamped * 28000)))
        wf.writeframes(bytes(pcm))


def synth_notes(notes: List[Tuple[float, float, float, float]], sample_rate: int = 22050, bubbly: bool = False) -> List[float]:
    """Synthesize sequence of (start_sec, dur_sec, f0_hz, f1_hz) soft sine/harmonic tones."""
    total_sec = max(st + dur for st, dur, _, _ in notes) + 0.04
    buf = [0.0] * int(total_sec * sample_rate)
    for st, dur, f0, f1 in notes:
        i0 = int(st * sample_rate)
        n = int(dur * sample_rate)
        phase = 0.0
        for k in range(n):
            idx = i0 + k
            if idx >= len(buf):
                break
            u = k / max(1, n - 1)
            freq = f0 + (f1 - f0) * (u * u if bubbly else u)
            phase += 2.0 * math.pi * freq / sample_rate
            env = math.sin(math.pi * min(1.0, u / 0.15)) * ((1.0 - u) ** 1.4) if u < 0.15 else ((1.0 - u) ** 1.4)
            tone = 0.72 * math.sin(phase) + 0.18 * math.sin(2.0 * phase)
            buf[idx] += tone * env * 0.55
    return buf


def main() -> None:
    repo_root = Path(__file__).resolve().parents[1]
    out_dir = repo_root / "app" / "src" / "main" / "assets" / "placeholders"

    make_pal_icon(out_dir / "icon_gloopie_placeholder.png", (18, 66, 110), (74, 198, 255), (255, 215, 85))
    make_pal_icon(out_dir / "icon_primo_placeholder.png", (86, 26, 62), (255, 102, 160), (255, 232, 110))
    make_berry_icon(out_dir / "icon_berry_placeholder.png")
    make_ball_icon(out_dir / "icon_ball_placeholder.png")

    write_wav(out_dir / "sfx_pet.wav", synth_notes([(0.0, 0.14, 480, 720), (0.11, 0.18, 660, 920)], bubbly=True))
    write_wav(out_dir / "sfx_eat.wav", synth_notes([(0.0, 0.08, 360, 480), (0.09, 0.08, 410, 540), (0.18, 0.12, 520, 720)], bubbly=True))
    write_wav(out_dir / "sfx_play.wav", synth_notes([(0.0, 0.10, 523.25, 587.33), (0.09, 0.11, 659.25, 783.99), (0.18, 0.18, 783.99, 1046.5)]))
    write_wav(out_dir / "sfx_nap.wav", synth_notes([(0.0, 0.24, 520, 410), (0.20, 0.34, 410, 310)]))
    write_wav(out_dir / "sfx_wave.wav", synth_notes([(0.0, 0.11, 587.33, 698.46), (0.11, 0.16, 783.99, 880.0)]))
    write_wav(out_dir / "sfx_splash.wav", synth_notes([(0.0, 0.09, 380, 960), (0.06, 0.11, 520, 1240), (0.12, 0.16, 720, 1520)], bubbly=True))
    write_wav(out_dir / "sfx_levelup.wav", synth_notes([(0.0, 0.11, 523.25, 523.25), (0.10, 0.11, 659.25, 659.25), (0.20, 0.12, 783.99, 783.99), (0.30, 0.28, 1046.5, 1046.5)]))

    print("Generated placeholder PNG icons and WAV sound effects.")


if __name__ == "__main__":
    main()
