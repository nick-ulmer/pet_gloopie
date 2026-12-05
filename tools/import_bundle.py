"""
Bundle Drop-In Helper for Pet Gloopie
======================================

Validates and imports an exported `gloopie_export_bundle/` copied from your FModel
extraction machine into the untracked Android `app/src/main/assets/` folders.

Usage:
    python tools/import_bundle.py C:\\path\\to\\gloopie_export_bundle
    python tools/import_bundle.py C:\\path\\to\\gloopie_export_bundle --install
"""

from __future__ import annotations

import argparse
import json
import shutil
import struct
import subprocess
import sys
from pathlib import Path
from typing import List, Tuple


def inspect_glb(path: Path) -> Tuple[bool, List[str], str]:
    data = path.read_bytes()
    if len(data) < 20:
        return False, [], "File too small to be a valid .glb"
    magic, version, total_len = struct.unpack("<III", data[:12])
    if magic != 0x46546C67 or version != 2 or total_len > len(data):
        return False, [], f"Invalid GLB header (magic={hex(magic)}, version={version})"
    jlen, jtype = struct.unpack("<II", data[12:20])
    if jtype != 0x4E4F534A or 20 + jlen > len(data):
        return False, [], "Missing or truncated JSON chunk"
    gltf = json.loads(data[20:20 + jlen].decode("utf-8"))
    clips = [a.get("name", f"Clip_{i}") for i, a in enumerate(gltf.get("animations", []))]
    meshes = len(gltf.get("meshes", []))
    skins = len(gltf.get("skins", []))
    return True, clips, f"{meshes} mesh(es), {skins} skin(s), {len(clips)} animation(s)"


def copy_pal_glb_with_eye_uv_transform(src: Path, dst: Path) -> bool:
    """
    Copies a `.glb` while ensuring any `Eye` sprite-atlas material declares `KHR_texture_transform`
    with an initial identity offset `[0, 0]`, so Filament glTFio `UbershaderProvider` exposes the
    runtime `baseColorUvMatrix` uniform for dynamic blinking & mood eye-atlas switching.
    """
    data = src.read_bytes()
    if len(data) < 20:
        return False
    magic, version, _ = struct.unpack("<III", data[:12])
    if magic != 0x46546C67 or version != 2:
        return False
    jlen, jtype = struct.unpack("<II", data[12:20])
    if jtype != 0x4E4F534A:
        return False

    gltf = json.loads(data[20:20 + jlen].decode("utf-8"))
    modified = False
    for mat in gltf.get("materials", []):
        name = mat.get("name", "").lower()
        base_tex = mat.get("pbrMetallicRoughness", {}).get("baseColorTexture")
        if "eye" in name and isinstance(base_tex, dict):
            exts = base_tex.setdefault("extensions", {})
            if "KHR_texture_transform" not in exts:
                exts["KHR_texture_transform"] = {"offset": [0.0, 0.0], "scale": [1.0, 1.0]}
                modified = True

    dst.parent.mkdir(parents=True, exist_ok=True)
    if not modified:
        shutil.copy2(src, dst)
        return False

    used = gltf.setdefault("extensionsUsed", [])
    if "KHR_texture_transform" not in used:
        used.append("KHR_texture_transform")

    new_json = json.dumps(gltf, separators=(",", ":"), ensure_ascii=False).encode("utf-8")
    pad_len = (-len(new_json)) % 4
    new_json_padded = new_json + (b" " * pad_len)
    rest_chunks = data[20 + jlen:]
    total_len = 12 + 8 + len(new_json_padded) + len(rest_chunks)
    header = struct.pack("<III", 0x46546C67, 2, total_len) + struct.pack("<II", len(new_json_padded), 0x4E4F534A)
    dst.write_bytes(header + new_json_padded + rest_chunks)
    return True


def copy_if_exists(src: Path, dst: Path) -> bool:
    if not src.exists():
        return False
    dst.parent.mkdir(parents=True, exist_ok=True)
    shutil.copy2(src, dst)
    return True


def main() -> int:
    parser = argparse.ArgumentParser(description="Import gloopie_export_bundle into Android assets")
    parser.add_argument("bundle_dir", type=Path, help="Path to gloopie_export_bundle folder")
    parser.add_argument("--all-props", action="store_true", help="Include heavy optional props such as cake_set.glb (16 MB)")
    parser.add_argument("--install", action="store_true", help="Run gradlew.bat installDebug after importing")
    args = parser.parse_args()

    bundle: Path = args.bundle_dir.resolve()
    if not bundle.is_dir():
        print(f"ERROR: Bundle folder not found: {bundle}", file=sys.stderr)
        return 1

    repo_root = Path(__file__).resolve().parents[1]
    assets_root = repo_root / "app" / "src" / "main" / "assets"

    pal_targets = [
        ("gloopie", bundle / "pals" / "gloopie" / "gloopie.glb", bundle / "pals" / "gloopie" / "icon.png"),
        ("gloopie_primo", bundle / "pals" / "gloopie_primo" / "gloopie_primo.glb", bundle / "pals" / "gloopie_primo" / "icon.png"),
    ]

    for pal_key, glb_src, icon_src in pal_targets:
        if glb_src.exists():
            ok, clips, summary = inspect_glb(glb_src)
            if not ok:
                print(f"ERROR in {glb_src}: {summary}", file=sys.stderr)
                return 2
            dst_glb = assets_root / "pals" / pal_key / f"{pal_key}.glb"
            patched_eye_uv = copy_pal_glb_with_eye_uv_transform(glb_src, dst_glb)
            uv_note = " + eye KHR_texture_transform" if patched_eye_uv else ""
            print(f"[OK] Imported {pal_key}.glb ({summary}{uv_note})")
            print(f"     Clips: {clips}")
        else:
            print(f"[SKIP] Missing {glb_src}")

        if copy_if_exists(icon_src, assets_root / "pals" / pal_key / "icon.png"):
            print(f"[OK] Imported {pal_key}/icon.png")

    # Optional extra folders
    for folder_name, target_sub in [
        ("icons_and_ui", "icons_and_ui"),
        ("props", "props"),
        ("audio", "audio/custom"),
    ]:
        src_dir = bundle / folder_name
        if src_dir.is_dir():
            dst_dir = assets_root / target_sub
            dst_dir.mkdir(parents=True, exist_ok=True)
            copied = 0
            for item in src_dir.rglob("*"):
                if item.is_file():
                    if folder_name == "props" and not args.all_props and item.name == "cake_set.glb":
                        print(f"[SKIP] Skipping oversized optional prop {item.name} ({item.stat().st_size // 1024} KB; pass --all-props to include)")
                        continue
                    rel = item.relative_to(src_dir)
                    target = dst_dir / rel
                    target.parent.mkdir(parents=True, exist_ok=True)
                    shutil.copy2(item, target)
                    copied += 1
            print(f"[OK] Copied {copied} file(s) from {folder_name}/ -> assets/{target_sub}/")

    if args.install:
        print("Running gradlew.bat installDebug...")
        res = subprocess.run([str(repo_root / "gradlew.bat"), "installDebug"], cwd=str(repo_root))
        return res.returncode

    return 0


if __name__ == "__main__":
    raise SystemExit(main())
