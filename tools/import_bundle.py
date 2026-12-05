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


def copy_pal_glb_with_eye_uv_transform(src: Path, dst: Path) -> Tuple[bool, bool, bool]:
    """
    Copies a Pal `.glb` while:
    1) Ensuring any `Eye` sprite-atlas material declares `KHR_texture_transform`
    2) Fixing baked `(2.0, 2.0, 2.0)` bone scales in `AS_OctopusGirl_Hit` across 91 structural
       bones (which otherwise compound through the hierarchy to 100x+ size growth)
    3) Extracting the `Eye` sprite-atlas PNG next to the `.glb` as `eye_atlas.png` for custom
       PBR runtime UV expression switching.
    """
    data = src.read_bytes()
    if len(data) < 20:
        return False, False, False
    magic, version, _ = struct.unpack("<III", data[:12])
    if magic != 0x46546C67 or version != 2:
        return False, False, False
    jlen, jtype = struct.unpack("<II", data[12:20])
    if jtype != 0x4E4F534A:
        return False, False, False

    gltf = json.loads(data[20:20 + jlen].decode("utf-8"))
    blen, btype = struct.unpack("<II", data[20 + jlen:28 + jlen])
    bin_bytes = bytearray(data[28 + jlen:28 + jlen + blen])
    tail_bytes = data[28 + jlen + blen:]

    modified_json = False
    fixed_hit_scale = False
    extracted_eye = False

    # 1) Inject KHR_texture_transform & extract Eye atlas PNG
    images = gltf.get("images", [])
    textures = gltf.get("textures", [])
    buffer_views = gltf.get("bufferViews", [])
    for mat in gltf.get("materials", []):
        name = mat.get("name", "").lower()
        base_tex = mat.get("pbrMetallicRoughness", {}).get("baseColorTexture")
        if "eye" in name and isinstance(base_tex, dict):
            exts = base_tex.setdefault("extensions", {})
            if "KHR_texture_transform" not in exts:
                exts["KHR_texture_transform"] = {"offset": [0.0, 0.0], "scale": [1.0, 1.0]}
                modified_json = True

            tex_idx = base_tex.get("index")
            if isinstance(tex_idx, int) and 0 <= tex_idx < len(textures) and not extracted_eye:
                img_idx = textures[tex_idx].get("source")
                if isinstance(img_idx, int) and 0 <= img_idx < len(images):
                    bv_idx = images[img_idx].get("bufferView")
                    if isinstance(bv_idx, int) and 0 <= bv_idx < len(buffer_views):
                        bv = buffer_views[bv_idx]
                        start = bv.get("byteOffset", 0)
                        end = start + bv.get("byteLength", 0)
                        if end <= len(bin_bytes):
                            dst.parent.mkdir(parents=True, exist_ok=True)
                            (dst.parent / "eye_atlas.png").write_bytes(bytes(bin_bytes[start:end]))
                            extracted_eye = True

    if modified_json:
        used = gltf.setdefault("extensionsUsed", [])
        if "KHR_texture_transform" not in used:
            used.append("KHR_texture_transform")

    # 2) Fix structural 2.0x compounded bone scales in AS_OctopusGirl_Hit
    nodes = gltf.get("nodes", [])
    accessors = gltf.get("accessors", [])
    facial_hide_bones = {"mouth", "teeth", "socket_mouth", "teethb_l", "teethb_r", "teethc_l", "teethc_r", "teethd", "teetha"}
    for anim in gltf.get("animations", []):
        if anim.get("name") == "AS_OctopusGirl_Hit":
            for ch in anim.get("channels", []):
                if ch.get("target", {}).get("path") != "scale":
                    continue
                node_idx = ch["target"].get("node", -1)
                node_name = nodes[node_idx].get("name", "").lower() if 0 <= node_idx < len(nodes) else ""
                if node_name in facial_hide_bones or node_name.startswith("teeth"):
                    continue
                smp = anim["samplers"][ch["sampler"]]
                acc = accessors[smp["output"]]
                bv = buffer_views[acc["bufferView"]]
                off = bv.get("byteOffset", 0) + acc.get("byteOffset", 0)
                cnt = acc["count"]
                changed = False
                for k in range(cnt):
                    sx, sy, sz = struct.unpack_from("<fff", bin_bytes, off + k * 12)
                    if sx > 1.2 or sy > 1.2 or sz > 1.2:
                        struct.pack_into("<fff", bin_bytes, off + k * 12, 1.0, 1.0, 1.0)
                        changed = True
                if changed:
                    if "min" in acc:
                        acc["min"] = [1.0, 1.0, 1.0]
                    if "max" in acc:
                        acc["max"] = [1.0, 1.0, 1.0]
                    fixed_hit_scale = True

    dst.parent.mkdir(parents=True, exist_ok=True)
    if not modified_json and not fixed_hit_scale:
        shutil.copy2(src, dst)
        return False, False, extracted_eye

    new_json = json.dumps(gltf, separators=(",", ":"), ensure_ascii=False).encode("utf-8")
    pad_len = (-len(new_json)) % 4
    new_json_padded = new_json + (b" " * pad_len)
    bin_pad = (-len(bin_bytes)) % 4
    bin_padded = bytes(bin_bytes) + (b"\x00" * bin_pad)
    total_len = 12 + 8 + len(new_json_padded) + 8 + len(bin_padded) + len(tail_bytes)
    header = (
        struct.pack("<III", 0x46546C67, 2, total_len)
        + struct.pack("<II", len(new_json_padded), 0x4E4F534A)
    )
    bin_header = struct.pack("<II", len(bin_padded), btype)
    dst.write_bytes(header + new_json_padded + bin_header + bin_padded + tail_bytes)
    return modified_json, fixed_hit_scale, extracted_eye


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
            patched_uv, fixed_hit, got_eye = copy_pal_glb_with_eye_uv_transform(glb_src, dst_glb)
            notes = []
            if patched_uv:
                notes.append("eye KHR_texture_transform")
            if fixed_hit:
                notes.append("normalized AS_OctopusGirl_Hit bone scale")
            if got_eye:
                notes.append("extracted eye_atlas.png")
            note_str = f" + {', '.join(notes)}" if notes else ""
            print(f"[OK] Imported {pal_key}.glb ({summary}{note_str})")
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
