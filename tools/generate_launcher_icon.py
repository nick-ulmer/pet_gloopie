"""
Launcher Icon Generator for Pet Gloopie
=======================================

Generates Android adaptive (`drawable/ic_launcher_background.xml` + `drawable-nodpi/ic_launcher_foreground.png`)
and legacy mipmap (`mipmap-*/ic_launcher.webp` & `ic_launcher_round.webp`) icons using Gloopie's game icon
(preferring `app/src/main/assets/pals/gloopie/icon.png`, falling back to `placeholders/icon_gloopie_placeholder.png`).

Usage:
    python tools/generate_launcher_icon.py
"""

from __future__ import annotations

from pathlib import Path
from PIL import Image, ImageDraw


DENSITY_SIZES = {
    "mipmap-mdpi": 48,
    "mipmap-hdpi": 72,
    "mipmap-xhdpi": 96,
    "mipmap-xxhdpi": 144,
    "mipmap-xxxhdpi": 192,
}


def make_lagoon_backdrop(size: int) -> Image.Image:
    """Draws a crisp vertical ocean-to-sky aqua gradient matching Gloopie's palette."""
    img = Image.new("RGBA", (size, size))
    top = (20, 44, 92)
    mid = (36, 114, 178)
    bot = (78, 212, 224)
    pixels = img.load()
    for y in range(size):
        t = y / max(1, size - 1)
        if t < 0.55:
            u = t / 0.55
            c = tuple(int(top[i] + (mid[i] - top[i]) * u) for i in range(3)) + (255,)
        else:
            u = (t - 0.55) / 0.45
            c = tuple(int(mid[i] + (bot[i] - mid[i]) * u) for i in range(3)) + (255,)
        for x in range(size):
            pixels[x, y] = c
    return img


def composite_icon(gloopie_src: Image.Image, canvas_size: int, padding_ratio: float, round_mask: bool) -> Image.Image:
    base = make_lagoon_backdrop(canvas_size)
    inner = int(canvas_size * (1.0 - 2.0 * padding_ratio))
    fg = gloopie_src.convert("RGBA").resize((inner, inner), Image.Resampling.LANCZOS)
    offset = (canvas_size - inner) // 2
    base.alpha_composite(fg, (offset, offset))

    if round_mask:
        mask = Image.new("L", (canvas_size, canvas_size), 0)
        ImageDraw.Draw(mask).ellipse((0, 0, canvas_size - 1, canvas_size - 1), fill=255)
        out = Image.new("RGBA", (canvas_size, canvas_size), (0, 0, 0, 0))
        out.paste(base, (0, 0), mask)
        return out

    # Subtle squircle corners for legacy square icons
    mask = Image.new("L", (canvas_size, canvas_size), 0)
    r = max(6, int(canvas_size * 0.22))
    ImageDraw.Draw(mask).rounded_rectangle((0, 0, canvas_size - 1, canvas_size - 1), radius=r, fill=255)
    out = Image.new("RGBA", (canvas_size, canvas_size), (0, 0, 0, 0))
    out.paste(base, (0, 0), mask)
    return out


def main() -> int:
    repo = Path(__file__).resolve().parents[1]
    assets = repo / "app" / "src" / "main" / "assets"
    res = repo / "app" / "src" / "main" / "res"

    real_icon = assets / "pals" / "gloopie" / "icon.png"
    placeholder_icon = assets / "placeholders" / "icon_gloopie_placeholder.png"
    src_path = real_icon if real_icon.exists() else placeholder_icon
    if not src_path.exists():
        raise FileNotFoundError("No Gloopie icon PNG found to build launcher icons.")

    gloopie = Image.open(src_path).convert("RGBA")

    # 1. Adaptive foreground bitmap inside drawable-nodpi/ (removing old vector foreground XML if present)
    old_fg_xml = res / "drawable" / "ic_launcher_foreground.xml"
    if old_fg_xml.exists():
        old_fg_xml.unlink()

    nodpi = res / "drawable-nodpi"
    nodpi.mkdir(parents=True, exist_ok=True)
    fg_canvas = Image.new("RGBA", (432, 432), (0, 0, 0, 0))
    inner = 276  # fits safely inside the 66% adaptive icon safe circle
    fg_resized = gloopie.resize((inner, inner), Image.Resampling.LANCZOS)
    fg_pos = (432 - inner) // 2
    fg_canvas.alpha_composite(fg_resized, (fg_pos, fg_pos))
    fg_canvas.save(nodpi / "ic_launcher_foreground.png", format="PNG")

    # 2. Sleek aquatic gradient background vector for adaptive icons
    bg_xml = res / "drawable" / "ic_launcher_background.xml"
    bg_xml.write_text(
        '''<?xml version="1.0" encoding="utf-8"?>
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    xmlns:aapt="http://schemas.android.com/aapt"
    android:width="108dp"
    android:height="108dp"
    android:viewportWidth="108"
    android:viewportHeight="108">
    <path android:pathData="M0,0h108v108h-108z">
        <aapt:attr name="android:fillColor">
            <gradient
                android:startX="54"
                android:startY="0"
                android:endX="54"
                android:endY="108"
                android:type="linear">
                <item android:offset="0.0" android:color="#FF142C5C" />
                <item android:offset="0.55" android:color="#FF2472B2" />
                <item android:offset="1.0" android:color="#FF4ED4E0" />
            </gradient>
        </aapt:attr>
    </path>
</vector>
''',
        encoding="utf-8",
    )

    # 3. Legacy mipmap .webp icons across all Android densities
    for folder, px in DENSITY_SIZES.items():
        d = res / folder
        d.mkdir(parents=True, exist_ok=True)
        composite_icon(gloopie, px, padding_ratio=0.10, round_mask=False).save(
            d / "ic_launcher.webp", format="WEBP", quality=95
        )
        composite_icon(gloopie, px, padding_ratio=0.10, round_mask=True).save(
            d / "ic_launcher_round.webp", format="WEBP", quality=95
        )

    print(f"Generated Gloopie launcher icons from {src_path.name}!")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
