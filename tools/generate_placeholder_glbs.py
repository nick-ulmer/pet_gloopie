"""
Procedural glTF 2.0 (.glb) Asset Generator for Pet Gloopie
=========================================================

Generates valid, self-contained binary glTF 2.0 (.glb) assets with:
1. Rigged & skinned 3D placeholder models for Gloopie and Gloopie Primo,
   each with 7 distinct named skeletal animation clips so the dynamic clip
   discovery, crossfading, playback controls, and pet state machine work
   end-to-end before real Palworld Blender exports are supplied.
2. Stylized CC0-inspired scenic environment dioramas (Meadow & Beach).
3. Interactive 3D pet care props (Aqua Berry & Beach Ball).

All meshes use +Y up, +Z forward, meters scale, and ground contact at y = 0.0.
Vertex colors (COLOR_0) are stored in linear RGB space per the glTF 2.0 spec.
"""

from __future__ import annotations

import json
import math
import os
import struct
from pathlib import Path
from typing import Dict, List, Sequence, Tuple


def srgb_to_linear(c: float) -> float:
    return c / 12.92 if c <= 0.04045 else ((c + 0.055) / 1.055) ** 2.4


def hex_rgba(hex_str: str, alpha: float = 1.0) -> Tuple[float, float, float, float]:
    h = hex_str.lstrip("#")
    r = srgb_to_linear(int(h[0:2], 16) / 255.0)
    g = srgb_to_linear(int(h[2:4], 16) / 255.0)
    b = srgb_to_linear(int(h[4:6], 16) / 255.0)
    return (r, g, b, alpha)


def vec_norm(v: Tuple[float, float, float]) -> Tuple[float, float, float]:
    length = math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2])
    if length < 1e-8:
        return (0.0, 1.0, 0.0)
    return (v[0] / length, v[1] / length, v[2] / length)


def quat_from_euler_xyz(rx: float, ry: float, rz: float) -> Tuple[float, float, float, float]:
    """Return unit quaternion [x, y, z, w] for extrinsic XYZ / intrinsic ZYX rotation."""
    cx, sx = math.cos(rx * 0.5), math.sin(rx * 0.5)
    cy, sy = math.cos(ry * 0.5), math.sin(ry * 0.5)
    cz, sz = math.cos(rz * 0.5), math.sin(rz * 0.5)
    w = cx * cy * cz + sx * sy * sz
    x = sx * cy * cz - cx * sy * sz
    y = cx * sy * cz + sx * cy * sz
    z = cx * cy * sz - sx * sy * cz
    n = math.sqrt(x * x + y * y + z * z + w * w)
    return (x / n, y / n, z / n, w / n)


def inv_translation_mat4(tx: float, ty: float, tz: float) -> List[float]:
    """Column-major 4x4 inverse bind matrix for a joint resting at world (tx, ty, tz)."""
    return [
        1.0, 0.0, 0.0, 0.0,
        0.0, 1.0, 0.0, 0.0,
        0.0, 0.0, 1.0, 0.0,
        -tx, -ty, -tz, 1.0,
    ]


class MeshBuilder:
    """Accumulates triangulated geometry with per-vertex colors and optional skin weights."""

    def __init__(self, skinned: bool = True):
        self.skinned = skinned
        self.positions: List[Tuple[float, float, float]] = []
        self.normals: List[Tuple[float, float, float]] = []
        self.colors: List[Tuple[float, float, float, float]] = []
        self.joints: List[Tuple[int, int, int, int]] = []
        self.weights: List[Tuple[float, float, float, float]] = []
        self.indices: List[int] = []

    def add_vertex(
        self,
        pos: Tuple[float, float, float],
        norm: Tuple[float, float, float],
        color: Tuple[float, float, float, float],
        joints: Tuple[int, int, int, int] = (0, 0, 0, 0),
        weights: Tuple[float, float, float, float] = (1.0, 0.0, 0.0, 0.0),
    ) -> int:
        idx = len(self.positions)
        self.positions.append(pos)
        self.normals.append(vec_norm(norm))
        self.colors.append(color)
        if self.skinned:
            w_sum = sum(weights)
            if w_sum > 1e-6:
                weights = tuple(w / w_sum for w in weights)  # type: ignore[assignment]
            else:
                weights = (1.0, 0.0, 0.0, 0.0)
            self.joints.append(joints)
            self.weights.append(weights)
        return idx

    def add_tri(self, a: int, b: int, c: int) -> None:
        self.indices.extend((a, b, c))

    def add_ellipsoid(
        self,
        center: Tuple[float, float, float],
        radii: Tuple[float, float, float],
        color_top: Tuple[float, float, float, float],
        color_bottom: Tuple[float, float, float, float] | None = None,
        rings: int = 14,
        sectors: int = 20,
        joints: Tuple[int, int, int, int] = (0, 0, 0, 0),
        weights: Tuple[float, float, float, float] = (1.0, 0.0, 0.0, 0.0),
        rot_x: float = 0.0,
        rot_y: float = 0.0,
        rot_z: float = 0.0,
    ) -> None:
        if color_bottom is None:
            color_bottom = color_top
        cx, cy, cz = center
        rx, ry, rz = radii

        def rotate_pt(p: Tuple[float, float, float]) -> Tuple[float, float, float]:
            px, py, pz = p
            if rot_x:
                c, s = math.cos(rot_x), math.sin(rot_x)
                py, pz = py * c - pz * s, py * s + pz * c
            if rot_y:
                c, s = math.cos(rot_y), math.sin(rot_y)
                px, pz = px * c + pz * s, -px * s + pz * c
            if rot_z:
                c, s = math.cos(rot_z), math.sin(rot_z)
                px, py = px * c - py * s, px * s + py * c
            return (px, py, pz)

        base_idx = len(self.positions)
        for i in range(rings + 1):
            v = i / rings
            phi = math.pi * v  # 0 (top) .. pi (bottom)
            sin_p = math.sin(phi)
            cos_p = math.cos(phi)
            t = 1.0 - v
            col = (
                color_bottom[0] * (1 - t) + color_top[0] * t,
                color_bottom[1] * (1 - t) + color_top[1] * t,
                color_bottom[2] * (1 - t) + color_top[2] * t,
                color_bottom[3] * (1 - t) + color_top[3] * t,
            )
            for j in range(sectors + 1):
                u = j / sectors
                theta = 2.0 * math.pi * u
                nx = sin_p * math.cos(theta)
                ny = cos_p
                nz = sin_p * math.sin(theta)
                lx, ly, lz = rotate_pt((nx * rx, ny * ry, nz * rz))
                rnx, rny, rnz = rotate_pt((nx / max(rx, 1e-4), ny / max(ry, 1e-4), nz / max(rz, 1e-4)))
                self.add_vertex(
                    (cx + lx, cy + ly, cz + lz),
                    (rnx, rny, rnz),
                    col,
                    joints,
                    weights,
                )

        stride = sectors + 1
        for i in range(rings):
            for j in range(sectors):
                a = base_idx + i * stride + j
                b = a + stride
                c = b + 1
                d = a + 1
                # Outward winding (CCW when viewed from outside)
                self.add_tri(a, d, b)
                self.add_tri(d, c, b)

    def add_flat_strip(
        self,
        p0: Tuple[float, float, float],
        p1: Tuple[float, float, float],
        half_width: float,
        color: Tuple[float, float, float, float],
    ) -> None:
        """Adds an upward-facing thin quad ribbon on the XZ plane from p0 to p1."""
        dx = p1[0] - p0[0]
        dz = p1[2] - p0[2]
        length = max(1e-6, math.hypot(dx, dz))
        px = -dz / length * half_width
        pz = dx / length * half_width
        y0, y1 = p0[1], p1[1]
        v0 = self.add_vertex((p0[0] - px, y0, p0[2] - pz), (0.0, 1.0, 0.0), color)
        v1 = self.add_vertex((p0[0] + px, y0, p0[2] + pz), (0.0, 1.0, 0.0), color)
        v2 = self.add_vertex((p1[0] + px, y1, p1[2] + pz), (0.0, 1.0, 0.0), color)
        v3 = self.add_vertex((p1[0] - px, y1, p1[2] - pz), (0.0, 1.0, 0.0), color)
        self.add_tri(v0, v1, v2)
        self.add_tri(v0, v2, v3)

    def add_cylinder_or_cone(
        self,
        p0: Tuple[float, float, float],
        p1: Tuple[float, float, float],
        r0: float,
        r1: float,
        color0: Tuple[float, float, float, float],
        color1: Tuple[float, float, float, float] | None = None,
        sectors: int = 12,
        rings: int = 4,
        joints0: Tuple[int, int, int, int] = (0, 0, 0, 0),
        weights0: Tuple[float, float, float, float] = (1.0, 0.0, 0.0, 0.0),
        joints1: Tuple[int, int, int, int] | None = None,
        weights1: Tuple[float, float, float, float] | None = None,
        cap_ends: bool = True,
    ) -> None:
        if color1 is None:
            color1 = color0
        if joints1 is None:
            joints1 = joints0
        if weights1 is None:
            weights1 = weights0

        dx = p1[0] - p0[0]
        dy = p1[1] - p0[1]
        dz = p1[2] - p0[2]
        axis = vec_norm((dx, dy, dz))
        ref = (0.0, 1.0, 0.0) if abs(axis[1]) < 0.9 else (1.0, 0.0, 0.0)
        # tangent u = ref x axis
        ux = ref[1] * axis[2] - ref[2] * axis[1]
        uy = ref[2] * axis[0] - ref[0] * axis[2]
        uz = ref[0] * axis[1] - ref[1] * axis[0]
        u_vec = vec_norm((ux, uy, uz))
        # bitangent v = axis x u
        vx = axis[1] * u_vec[2] - axis[2] * u_vec[1]
        vy = axis[2] * u_vec[0] - axis[0] * u_vec[2]
        vz = axis[0] * u_vec[1] - axis[1] * u_vec[0]
        v_vec = vec_norm((vx, vy, vz))

        base_idx = len(self.positions)
        for i in range(rings + 1):
            t = i / rings
            cx = p0[0] + dx * t
            cy = p0[1] + dy * t
            cz = p0[2] + dz * t
            rad = r0 * (1 - t) + r1 * t
            col = (
                color0[0] * (1 - t) + color1[0] * t,
                color0[1] * (1 - t) + color1[1] * t,
                color0[2] * (1 - t) + color1[2] * t,
                color0[3] * (1 - t) + color1[3] * t,
            )
            # Blend joint weights smoothly along segment if joints differ
            if joints0 == joints1:
                j_tuple = joints0
                w_tuple = weights0
            else:
                # Pick primary joint indices from joints0[0] and joints1[0]
                j_tuple = (joints0[0], joints1[0], 0, 0)
                w_tuple = (1.0 - t, t, 0.0, 0.0)

            for j in range(sectors + 1):
                ang = 2.0 * math.pi * (j / sectors)
                ca, sa = math.cos(ang), math.sin(ang)
                nx = u_vec[0] * ca + v_vec[0] * sa
                ny = u_vec[1] * ca + v_vec[1] * sa
                nz = u_vec[2] * ca + v_vec[2] * sa
                self.add_vertex(
                    (cx + nx * rad, cy + ny * rad, cz + nz * rad),
                    (nx, ny, nz),
                    col,
                    j_tuple,
                    w_tuple,
                )

        stride = sectors + 1
        for i in range(rings):
            for j in range(sectors):
                a = base_idx + i * stride + j
                b = a + stride
                c = b + 1
                d = a + 1
                self.add_tri(a, b, d)
                self.add_tri(d, b, c)

        if cap_ends and r0 > 1e-4:
            center0 = self.add_vertex(p0, (-axis[0], -axis[1], -axis[2]), color0, joints0, weights0)
            ring0 = []
            for j in range(sectors + 1):
                ang = 2.0 * math.pi * (j / sectors)
                ca, sa = math.cos(ang), math.sin(ang)
                nx = u_vec[0] * ca + v_vec[0] * sa
                ny = u_vec[1] * ca + v_vec[1] * sa
                nz = u_vec[2] * ca + v_vec[2] * sa
                ring0.append(
                    self.add_vertex(
                        (p0[0] + nx * r0, p0[1] + ny * r0, p0[2] + nz * r0),
                        (-axis[0], -axis[1], -axis[2]),
                        color0,
                        joints0,
                        weights0,
                    )
                )
            for j in range(sectors):
                self.add_tri(center0, ring0[j], ring0[j + 1])

        if cap_ends and r1 > 1e-4:
            center1 = self.add_vertex(p1, axis, color1, joints1, weights1)
            ring1 = []
            for j in range(sectors + 1):
                ang = 2.0 * math.pi * (j / sectors)
                ca, sa = math.cos(ang), math.sin(ang)
                nx = u_vec[0] * ca + v_vec[0] * sa
                ny = u_vec[1] * ca + v_vec[1] * sa
                nz = u_vec[2] * ca + v_vec[2] * sa
                ring1.append(
                    self.add_vertex(
                        (p1[0] + nx * r1, p1[1] + ny * r1, p1[2] + nz * r1),
                        axis,
                        color1,
                        joints1,
                        weights1,
                    )
                )
            for j in range(sectors):
                self.add_tri(center1, ring1[j + 1], ring1[j])

    def add_curved_tube(
        self,
        points: Sequence[Tuple[float, float, float]],
        radii: Sequence[float],
        colors: Sequence[Tuple[float, float, float, float]],
        joint_ids: Sequence[int],
        sectors: int = 10,
    ) -> None:
        """Build a smoothly skinned tentacle/limb along control points."""
        rings = len(points)
        base_idx = len(self.positions)
        for i in range(rings):
            p = points[i]
            if i == 0:
                tangent = vec_norm((points[1][0] - p[0], points[1][1] - p[1], points[1][2] - p[2]))
            elif i == rings - 1:
                tangent = vec_norm((p[0] - points[i - 1][0], p[1] - points[i - 1][1], p[2] - points[i - 1][2]))
            else:
                tangent = vec_norm((
                    points[i + 1][0] - points[i - 1][0],
                    points[i + 1][1] - points[i - 1][1],
                    points[i + 1][2] - points[i - 1][2],
                ))

            ref = (0.0, 1.0, 0.0) if abs(tangent[1]) < 0.9 else (1.0, 0.0, 0.0)
            ux = ref[1] * tangent[2] - ref[2] * tangent[1]
            uy = ref[2] * tangent[0] - ref[0] * tangent[2]
            uz = ref[0] * tangent[1] - ref[1] * tangent[0]
            u_vec = vec_norm((ux, uy, uz))
            vx = tangent[1] * u_vec[2] - tangent[2] * u_vec[1]
            vy = tangent[2] * u_vec[0] - tangent[0] * u_vec[2]
            vz = tangent[0] * u_vec[1] - tangent[1] * u_vec[0]
            v_vec = vec_norm((vx, vy, vz))

            rad = radii[i]
            col = colors[i]
            # Weight between root/base/tip joints smoothly along the tentacle
            t = i / max(1, rings - 1)
            if len(joint_ids) == 3:
                j_root, j_base, j_tip = joint_ids
                if t < 0.45:
                    w = t / 0.45
                    j_tup = (j_root, j_base, 0, 0)
                    w_tup = (1.0 - w, w, 0.0, 0.0)
                else:
                    w = (t - 0.45) / 0.55
                    j_tup = (j_base, j_tip, 0, 0)
                    w_tup = (1.0 - w, w, 0.0, 0.0)
            else:
                j_tup = (joint_ids[0], 0, 0, 0)
                w_tup = (1.0, 0.0, 0.0, 0.0)

            for j in range(sectors + 1):
                ang = 2.0 * math.pi * (j / sectors)
                ca, sa = math.cos(ang), math.sin(ang)
                nx = u_vec[0] * ca + v_vec[0] * sa
                ny = u_vec[1] * ca + v_vec[1] * sa
                nz = u_vec[2] * ca + v_vec[2] * sa
                self.add_vertex(
                    (p[0] + nx * rad, p[1] + ny * rad, p[2] + nz * rad),
                    (nx, ny, nz),
                    col,
                    j_tup,
                    w_tup,
                )

        stride = sectors + 1
        for i in range(rings - 1):
            for j in range(sectors):
                a = base_idx + i * stride + j
                b = a + stride
                c = b + 1
                d = a + 1
                self.add_tri(a, b, d)
                self.add_tri(d, b, c)

        # Rounded tip cap
        end_p = points[-1]
        end_t = vec_norm((end_p[0] - points[-2][0], end_p[1] - points[-2][1], end_p[2] - points[-2][2]))
        tip_j = (joint_ids[-1], 0, 0, 0)
        tip_center = self.add_vertex(
            (end_p[0] + end_t[0] * radii[-1] * 0.8,
             end_p[1] + end_t[1] * radii[-1] * 0.8,
             end_p[2] + end_t[2] * radii[-1] * 0.8),
            end_t,
            colors[-1],
            tip_j,
            (1.0, 0.0, 0.0, 0.0),
        )
        last_ring = base_idx + (rings - 1) * stride
        for j in range(sectors):
            self.add_tri(tip_center, last_ring + j + 1, last_ring + j)


class BinaryBufferWriter:
    """Packs binary data into a 4-byte aligned GLB BIN chunk and generates glTF views/accessors."""

    def __init__(self) -> None:
        self.data = bytearray()
        self.buffer_views: List[dict] = []
        self.accessors: List[dict] = []

    def _align4(self) -> None:
        while len(self.data) % 4 != 0:
            self.data.append(0)

    def add_accessor(
        self,
        packed: bytes,
        component_type: int,
        acc_type: str,
        count: int,
        target: int | None = None,
        min_vals: List[float] | None = None,
        max_vals: List[float] | None = None,
    ) -> int:
        self._align4()
        offset = len(self.data)
        self.data.extend(packed)
        bv: dict = {
            "buffer": 0,
            "byteOffset": offset,
            "byteLength": len(packed),
        }
        if target is not None:
            bv["target"] = target
        bv_idx = len(self.buffer_views)
        self.buffer_views.append(bv)

        acc: dict = {
            "bufferView": bv_idx,
            "componentType": component_type,
            "count": count,
            "type": acc_type,
        }
        if min_vals is not None:
            acc["min"] = min_vals
        if max_vals is not None:
            acc["max"] = max_vals
        acc_idx = len(self.accessors)
        self.accessors.append(acc)
        return acc_idx


def write_glb(path: Path, gltf_json: dict, bin_data: bytes) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    json_bytes = json.dumps(gltf_json, separators=(",", ":")).encode("utf-8")
    while len(json_bytes) % 4 != 0:
        json_bytes += b" "

    bin_bytes = bytearray(bin_data)
    while len(bin_bytes) % 4 != 0:
        bin_bytes.append(0)

    total_length = 12 + 8 + len(json_bytes) + 8 + len(bin_bytes)
    with open(path, "wb") as f:
        # GLB Header
        f.write(struct.pack("<III", 0x46546C67, 2, total_length))
        # JSON Chunk
        f.write(struct.pack("<II", len(json_bytes), 0x4E4F534A))
        f.write(json_bytes)
        # BIN Chunk
        f.write(struct.pack("<II", len(bin_bytes), 0x004E4942))
        f.write(bin_bytes)


def pack_mesh_to_primitive(
    mesh: MeshBuilder,
    buf: BinaryBufferWriter,
    material_idx: int,
) -> dict:
    pos_bytes = bytearray()
    min_p = [float("inf"), float("inf"), float("inf")]
    max_p = [float("-inf"), float("-inf"), float("-inf")]
    for p in mesh.positions:
        pos_bytes.extend(struct.pack("<fff", *p))
        for k in range(3):
            min_p[k] = min(min_p[k], p[k])
            max_p[k] = max(max_p[k], p[k])

    norm_bytes = bytearray()
    for n in mesh.normals:
        norm_bytes.extend(struct.pack("<fff", *n))

    col_bytes = bytearray()
    for c in mesh.colors:
        col_bytes.extend(struct.pack("<ffff", *c))

    idx_bytes = bytearray()
    for idx in mesh.indices:
        idx_bytes.extend(struct.pack("<I", idx))

    pos_acc = buf.add_accessor(bytes(pos_bytes), 5126, "VEC3", len(mesh.positions), 34962, min_p, max_p)
    norm_acc = buf.add_accessor(bytes(norm_bytes), 5126, "VEC3", len(mesh.normals), 34962)
    col_acc = buf.add_accessor(bytes(col_bytes), 5126, "VEC4", len(mesh.colors), 34962)
    idx_acc = buf.add_accessor(bytes(idx_bytes), 5125, "SCALAR", len(mesh.indices), 34963)

    attributes: Dict[str, int] = {
        "POSITION": pos_acc,
        "NORMAL": norm_acc,
        "COLOR_0": col_acc,
    }

    if mesh.skinned:
        j_bytes = bytearray()
        for j in mesh.joints:
            j_bytes.extend(struct.pack("<HHHH", *j))
        w_bytes = bytearray()
        for w in mesh.weights:
            w_bytes.extend(struct.pack("<ffff", *w))
        attributes["JOINTS_0"] = buf.add_accessor(bytes(j_bytes), 5123, "VEC4", len(mesh.joints), 34962)
        attributes["WEIGHTS_0"] = buf.add_accessor(bytes(w_bytes), 5126, "VEC4", len(mesh.weights), 34962)

    return {
        "attributes": attributes,
        "indices": idx_acc,
        "material": material_idx,
    }


def build_gloopie_model(out_path: Path, is_primo: bool) -> None:
    """Build either Gloopie or Gloopie Primo rigged & animated placeholder .glb."""
    mesh = MeshBuilder(skinned=True)

    # Color palettes
    if not is_primo:
        body_top = hex_rgba("#2FA8FF")
        body_bot = hex_rgba("#8AE4FF")
        tent_mid = hex_rgba("#3B9BFF")
        tent_tip = hex_rgba("#D6F6FF")
        crest_col = hex_rgba("#FFD54F")
        fin_col = hex_rgba("#52CCFF")
        blush_col = hex_rgba("#FF82A9")
        eye_col = hex_rgba("#121B33")
        eye_shine = hex_rgba("#FFFFFF")
        scale_h = 1.0
        clip_names = [
            "Idle",
            "Walk",
            "Happy_Jump",
            "Eat_Snack",
            "Sleep_Curl",
            "Wave_Greeting",
            "Aqua_Splash",
        ]
    else:
        body_top = hex_rgba("#FF4F8B")
        body_bot = hex_rgba("#FFC2D9")
        tent_mid = hex_rgba("#FF6AA3")
        tent_tip = hex_rgba("#FFE270")
        crest_col = hex_rgba("#FFE066")
        fin_col = hex_rgba("#FF8CB8")
        blush_col = hex_rgba("#FF9EBB")
        eye_col = hex_rgba("#2D1140")
        eye_shine = hex_rgba("#FFFDF5")
        scale_h = 1.12
        clip_names = [
            "Idle_Primo",
            "Walk_Primo",
            "Joy_Dance",
            "Snack_Munch",
            "Nap_Drift",
            "Cheer_Wave",
            "Bubble_Burst",
        ]

    # Joint layout (skin joint indices 0..13):
    # 0: root (0, 0.34*scale_h, 0)
    # 1: head (0, 0.56*scale_h, 0)
    # 2..7: tentacle_base_0..5
    # 8..13: tentacle_tip_0..5
    root_y = 0.34 * scale_h
    head_y = 0.56 * scale_h

    joint_world_pos: List[Tuple[float, float, float]] = [
        (0.0, root_y, 0.0),
        (0.0, head_y, 0.0),
    ]

    tentacle_angles = [math.radians(30 + i * 60) for i in range(6)]
    for ang in tentacle_angles:
        bx = math.cos(ang) * 0.21
        bz = math.sin(ang) * 0.21
        joint_world_pos.append((bx, 0.24 * scale_h, bz))
    for ang in tentacle_angles:
        tx = math.cos(ang) * 0.37
        bz = math.sin(ang) * 0.37
        joint_world_pos.append((tx, 0.08 * scale_h, bz))

    # Build cute rounded head & squishy mantle (weighted to joint 1=head, slight blend to 0=root)
    mesh.add_ellipsoid(
        center=(0.0, 0.62 * scale_h, 0.0),
        radii=(0.31 * scale_h, 0.29 * scale_h, 0.30 * scale_h),
        color_top=body_top,
        color_bottom=body_bot,
        rings=18,
        sectors=24,
        joints=(1, 0, 0, 0),
        weights=(0.92, 0.08, 0.0, 0.0),
    )
    # Lower squishy skirt / hub
    mesh.add_ellipsoid(
        center=(0.0, 0.36 * scale_h, 0.0),
        radii=(0.24 * scale_h, 0.16 * scale_h, 0.24 * scale_h),
        color_top=body_bot,
        color_bottom=tent_mid,
        rings=12,
        sectors=20,
        joints=(0, 1, 0, 0),
        weights=(0.85, 0.15, 0.0, 0.0),
    )

    # Expressive eyes (+Z front)
    for side in (-1.0, 1.0):
        ex = side * 0.13 * scale_h
        ey = 0.62 * scale_h
        ez = 0.255 * scale_h
        mesh.add_ellipsoid(
            center=(ex, ey, ez),
            radii=(0.052 * scale_h, 0.068 * scale_h, 0.032 * scale_h),
            color_top=eye_col,
            rings=10,
            sectors=14,
            joints=(1, 0, 0, 0),
            weights=(1.0, 0.0, 0.0, 0.0),
        )
        # Specular sparkle dot
        mesh.add_ellipsoid(
            center=(ex + 0.016 * scale_h, ey + 0.025 * scale_h, ez + 0.026 * scale_h),
            radii=(0.017 * scale_h, 0.020 * scale_h, 0.012 * scale_h),
            color_top=eye_shine,
            rings=6,
            sectors=10,
            joints=(1, 0, 0, 0),
            weights=(1.0, 0.0, 0.0, 0.0),
        )
        # Cheek blush
        mesh.add_ellipsoid(
            center=(side * 0.19 * scale_h, 0.53 * scale_h, 0.225 * scale_h),
            radii=(0.045 * scale_h, 0.026 * scale_h, 0.022 * scale_h),
            color_top=blush_col,
            rings=8,
            sectors=12,
            joints=(1, 0, 0, 0),
            weights=(1.0, 0.0, 0.0, 0.0),
        )
        # Cute side droplet ears / fins
        mesh.add_ellipsoid(
            center=(side * 0.30 * scale_h, 0.72 * scale_h, -0.02 * scale_h),
            radii=(0.11 * scale_h, 0.075 * scale_h, 0.055 * scale_h),
            color_top=fin_col,
            color_bottom=body_top,
            rings=10,
            sectors=14,
            joints=(1, 0, 0, 0),
            weights=(1.0, 0.0, 0.0, 0.0),
            rot_z=side * 0.55,
        )

    # Top head crest (droplet for Gloopie, crown/star crest for Primo)
    if not is_primo:
        mesh.add_cylinder_or_cone(
            (0.0, 0.87 * scale_h, 0.04 * scale_h),
            (0.0, 1.04 * scale_h, -0.03 * scale_h),
            r0=0.075,
            r1=0.012,
            color0=crest_col,
            color1=eye_shine,
            sectors=12,
            rings=4,
            joints0=(1, 0, 0, 0),
            weights0=(1.0, 0.0, 0.0, 0.0),
        )
    else:
        for k in range(3):
            a = math.radians((k - 1) * 28)
            mesh.add_cylinder_or_cone(
                (math.sin(a) * 0.08, 0.88 * scale_h, 0.02),
                (math.sin(a) * 0.15, 1.06 * scale_h + (0.04 if k == 1 else 0.0), 0.02),
                r0=0.048,
                r1=0.010,
                color0=crest_col,
                color1=eye_shine,
                sectors=10,
                rings=3,
                joints0=(1, 0, 0, 0),
                weights0=(1.0, 0.0, 0.0, 0.0),
            )

    # Build 6 curved, grounded, smoothly-skinned tentacles
    for i, ang in enumerate(tentacle_angles):
        ca, sa = math.cos(ang), math.sin(ang)
        pts = [
            (ca * 0.14, 0.30 * scale_h, sa * 0.14),
            (ca * 0.23, 0.22 * scale_h, sa * 0.23),
            (ca * 0.32, 0.12 * scale_h, sa * 0.32),
            (ca * 0.40, 0.055, sa * 0.40),
            (ca * 0.47, 0.075, sa * 0.47),
        ]
        rads = [0.092 * scale_h, 0.082 * scale_h, 0.068 * scale_h, 0.054, 0.038]
        cols = [body_bot, tent_mid, tent_mid, tent_tip, tent_tip]
        j_ids = (0, 2 + i, 8 + i)
        mesh.add_curved_tube(pts, rads, cols, j_ids, sectors=10)

    # Assemble binary buffer
    buf = BinaryBufferWriter()
    primitive = pack_mesh_to_primitive(mesh, buf, material_idx=0)

    # Inverse bind matrices for the 14 skin joints
    ibm_bytes = bytearray()
    for wx, wy, wz in joint_world_pos:
        ibm_bytes.extend(struct.pack("<16f", *inv_translation_mat4(wx, wy, wz)))
    ibm_acc = buf.add_accessor(bytes(ibm_bytes), 5126, "MAT4", len(joint_world_pos), None)

    # glTF Node Hierarchy:
    # node 0: SceneRoot -> children: [1 (SkinnedMesh), 2 (SkeletonRootJoint)]
    # node 1: GloopieMesh (mesh=0, skin=0)
    # node 2: joint 0 (root) -> translation (0, root_y, 0), children: [3 (head), 4..9 (tentacle_base_0..5)]
    # node 3: joint 1 (head) -> local translation (0, head_y - root_y, 0)
    # nodes 4..9: joint 2..7 (tentacle_base_i) -> children: [10+i]
    # nodes 10..15: joint 8..13 (tentacle_tip_i)
    base_node_offset = 2
    head_local_t = [0.0, head_y - root_y, 0.0]

    nodes: List[dict] = [
        {"name": "PalRoot", "children": [1, 2]},
        {"name": "PalSkinnedMesh", "mesh": 0, "skin": 0},
        {
            "name": "joint_root",
            "translation": list(joint_world_pos[0]),
            "rotation": [0.0, 0.0, 0.0, 1.0],
            "scale": [1.0, 1.0, 1.0],
            "children": [3, 4, 5, 6, 7, 8, 9],
        },
        {
            "name": "joint_head",
            "translation": head_local_t,
            "rotation": [0.0, 0.0, 0.0, 1.0],
            "scale": [1.0, 1.0, 1.0],
        },
    ]

    for i in range(6):
        bp = joint_world_pos[2 + i]
        rp = joint_world_pos[0]
        nodes.append({
            "name": f"joint_tentacle_base_{i}",
            "translation": [bp[0] - rp[0], bp[1] - rp[1], bp[2] - rp[2]],
            "rotation": [0.0, 0.0, 0.0, 1.0],
            "scale": [1.0, 1.0, 1.0],
            "children": [10 + i],
        })

    for i in range(6):
        tp = joint_world_pos[8 + i]
        bp = joint_world_pos[2 + i]
        nodes.append({
            "name": f"joint_tentacle_tip_{i}",
            "translation": [tp[0] - bp[0], tp[1] - bp[1], tp[2] - bp[2]],
            "rotation": [0.0, 0.0, 0.0, 1.0],
            "scale": [1.0, 1.0, 1.0],
        })

    joint_node_indices = [base_node_offset + j for j in range(14)]

    # Build keyframed animations
    animations: List[dict] = []

    def add_clip(name: str, duration: float, steps: int, eval_fn) -> None:
        times = [duration * (k / steps) for k in range(steps + 1)]
        time_bytes = struct.pack(f"<{len(times)}f", *times)
        time_acc = buf.add_accessor(time_bytes, 5126, "SCALAR", len(times), None, [times[0]], [times[-1]])

        # Collect track samples keyed by (node_idx, path)
        tracks: Dict[Tuple[int, str], List[Tuple[float, ...]]] = {}
        for t in times:
            phase = t / duration
            sample: Dict[Tuple[int, str], Tuple[float, ...]] = eval_fn(phase, t)
            for key, val in sample.items():
                tracks.setdefault(key, []).append(val)

        samplers: List[dict] = []
        channels: List[dict] = []
        for (node_idx, path_prop), values in tracks.items():
            if path_prop == "rotation":
                acc_type = "VEC4"
                packed = b"".join(struct.pack("<ffff", *v) for v in values)
            else:
                acc_type = "VEC3"
                packed = b"".join(struct.pack("<fff", *v) for v in values)
            val_acc = buf.add_accessor(packed, 5126, acc_type, len(values), None)
            s_idx = len(samplers)
            samplers.append({"input": time_acc, "interpolation": "LINEAR", "output": val_acc})
            channels.append({"sampler": s_idx, "target": {"node": node_idx, "path": path_prop}})

        animations.append({"name": name, "samplers": samplers, "channels": channels})

    # Clip 0: Idle (gentle breathing + rhythmic tentacle wave)
    def eval_idle(phase: float, _t: float):
        a = phase * 2.0 * math.pi
        bob = math.sin(a) * 0.028
        sq = 1.0 + math.sin(a) * 0.035
        d: Dict[Tuple[int, str], Tuple[float, ...]] = {
            (2, "translation"): (0.0, root_y + bob, 0.0),
            (3, "scale"): (1.0 / math.sqrt(sq), sq, 1.0 / math.sqrt(sq)),
            (3, "rotation"): quat_from_euler_xyz(math.sin(a) * 0.04, math.sin(a * 0.5) * 0.08, math.cos(a) * 0.04),
        }
        for i in range(6):
            p_i = a + i * (math.pi / 3.0)
            d[(4 + i, "rotation")] = quat_from_euler_xyz(math.sin(p_i) * 0.14, 0.0, math.cos(p_i) * 0.14)
            d[(10 + i, "rotation")] = quat_from_euler_xyz(math.cos(p_i) * 0.22, 0.0, math.sin(p_i) * 0.22)
        return d

    # Clip 1: Walk (bouncy waddle + alternating stride)
    def eval_walk(phase: float, _t: float):
        a = phase * 2.0 * math.pi
        hop = abs(math.sin(a)) * 0.08
        d: Dict[Tuple[int, str], Tuple[float, ...]] = {
            (2, "translation"): (math.sin(a) * 0.03, root_y + hop, 0.0),
            (2, "rotation"): quat_from_euler_xyz(0.08, math.sin(a) * 0.12, math.cos(a) * 0.09),
            (3, "rotation"): quat_from_euler_xyz(0.05, math.sin(a) * 0.10, -math.cos(a) * 0.08),
        }
        for i in range(6):
            stride = a + (0.0 if i % 2 == 0 else math.pi)
            d[(4 + i, "rotation")] = quat_from_euler_xyz(math.sin(stride) * 0.34, 0.0, math.cos(stride) * 0.22)
            d[(10 + i, "rotation")] = quat_from_euler_xyz(-math.sin(stride) * 0.28, 0.0, 0.0)
        return d

    # Clip 2: Happy Jump / Joy Dance (crouch -> high jump + spin -> squishy landing)
    def eval_happy(phase: float, _t: float):
        a = phase * 2.0 * math.pi
        if phase < 0.2:
            k = math.sin((phase / 0.2) * math.pi)
            y_off = -0.06 * k
            sy = 1.0 - 0.18 * k
            spin = 0.0
        elif phase < 0.78:
            u = (phase - 0.2) / 0.58
            arc = math.sin(u * math.pi)
            y_off = 0.42 * arc
            sy = 1.0 + 0.14 * arc
            spin = u * 2.0 * math.pi
        else:
            u = (phase - 0.78) / 0.22
            k = math.sin(u * math.pi)
            y_off = -0.05 * k
            sy = 1.0 - 0.16 * k
            spin = 2.0 * math.pi
        d: Dict[Tuple[int, str], Tuple[float, ...]] = {
            (2, "translation"): (0.0, root_y + y_off, 0.0),
            (2, "rotation"): quat_from_euler_xyz(0.0, spin, 0.0),
            (3, "scale"): (1.0 / math.sqrt(sy), sy, 1.0 / math.sqrt(sy)),
        }
        for i in range(6):
            d[(4 + i, "rotation")] = quat_from_euler_xyz(math.sin(a * 2.0 + i) * 0.38, 0.0, math.cos(a * 2.0 + i) * 0.38)
            d[(10 + i, "rotation")] = quat_from_euler_xyz(0.35 * math.sin(a * 3.0), 0.0, 0.0)
        return d

    # Clip 3: Eat / Snack Munch (eager forward lean + triple chomp nod)
    def eval_eat(phase: float, _t: float):
        a = phase * 2.0 * math.pi
        chomp = abs(math.sin(phase * 3.0 * math.pi))
        d: Dict[Tuple[int, str], Tuple[float, ...]] = {
            (2, "translation"): (0.0, root_y - 0.02 + chomp * 0.03, math.sin(a) * 0.03),
            (3, "rotation"): quat_from_euler_xyz(0.24 - chomp * 0.28, math.sin(a * 2.0) * 0.08, 0.0),
            (3, "scale"): (1.0 + chomp * 0.06, 1.0 - chomp * 0.05, 1.0 + chomp * 0.06),
        }
        for i in range(6):
            wiggle = math.sin(a * 3.0 + i) * 0.20
            d[(4 + i, "rotation")] = quat_from_euler_xyz(wiggle, 0.0, wiggle * 0.5)
        return d

    # Clip 4: Sleep Curl (low rest + slow peaceful breathing)
    def eval_sleep(phase: float, _t: float):
        a = phase * 2.0 * math.pi
        breath = math.sin(a)
        d: Dict[Tuple[int, str], Tuple[float, ...]] = {
            (2, "translation"): (0.0, root_y - 0.09 + breath * 0.01, 0.0),
            (3, "rotation"): quat_from_euler_xyz(0.22 + breath * 0.03, 0.12, 0.14),
            (3, "scale"): (1.03 + breath * 0.04, 0.90 - breath * 0.03, 1.03 + breath * 0.04),
        }
        for i in range(6):
            d[(4 + i, "rotation")] = quat_from_euler_xyz(-0.18 + breath * 0.04, 0.0, 0.0)
            d[(10 + i, "rotation")] = quat_from_euler_xyz(-0.24, 0.0, 0.0)
        return d

    # Clip 5: Wave Greeting (raises front-right tentacle & waves energetically)
    def eval_wave(phase: float, _t: float):
        a = phase * 2.0 * math.pi
        lift = math.sin(min(1.0, phase * 1.4) * math.pi) if phase < 0.72 else math.sin((1.0 - phase) / 0.28 * 0.5 * math.pi)
        wave = math.sin(phase * 6.0 * math.pi)
        d: Dict[Tuple[int, str], Tuple[float, ...]] = {
            (2, "translation"): (0.0, root_y + math.sin(a) * 0.03, 0.0),
            (3, "rotation"): quat_from_euler_xyz(-0.08, -0.25, math.sin(a * 2.0) * 0.08),
        }
        for i in range(6):
            if i == 1:  # Front-right tentacle waves high
                d[(4 + i, "rotation")] = quat_from_euler_xyz(-0.95 * lift, 0.0, wave * 0.48)
                d[(10 + i, "rotation")] = quat_from_euler_xyz(-0.55 * lift, 0.0, wave * 0.65)
            else:
                d[(4 + i, "rotation")] = quat_from_euler_xyz(math.sin(a + i) * 0.10, 0.0, 0.0)
        return d

    # Clip 6: Aqua Splash / Bubble Burst (windup + explosive water-burst spin)
    def eval_splash(phase: float, _t: float):
        a = phase * 2.0 * math.pi
        flare = math.sin(phase * math.pi)
        d: Dict[Tuple[int, str], Tuple[float, ...]] = {
            (2, "translation"): (0.0, root_y + flare * 0.25, 0.0),
            (2, "rotation"): quat_from_euler_xyz(0.0, phase * 4.0 * math.pi, 0.0),
            (3, "scale"): (1.0 + flare * 0.15, 1.0 - flare * 0.10, 1.0 + flare * 0.15),
        }
        for i in range(6):
            d[(4 + i, "rotation")] = quat_from_euler_xyz(-0.55 * flare, 0.0, math.sin(a * 4.0 + i) * 0.35)
            d[(10 + i, "rotation")] = quat_from_euler_xyz(-0.45 * flare, 0.0, 0.0)
        return d

    add_clip(clip_names[0], 2.4, 24, eval_idle)
    add_clip(clip_names[1], 1.2, 16, eval_walk)
    add_clip(clip_names[2], 1.4, 20, eval_happy)
    add_clip(clip_names[3], 1.8, 22, eval_eat)
    add_clip(clip_names[4], 3.0, 20, eval_sleep)
    add_clip(clip_names[5], 1.6, 20, eval_wave)
    add_clip(clip_names[6], 1.5, 22, eval_splash)

    gltf_json = {
        "asset": {"version": "2.0", "generator": "pet_gloopie procedural glb builder"},
        "scene": 0,
        "scenes": [{"name": "PalScene", "nodes": [0]}],
        "nodes": nodes,
        "meshes": [{"name": "GloopiePlaceholderMesh", "primitives": [primitive]}],
        "skins": [
            {
                "name": "GloopieArmature",
                "inverseBindMatrices": ibm_acc,
                "skeleton": 2,
                "joints": joint_node_indices,
            }
        ],
        "materials": [
            {
                "name": "PalSquishyMat",
                "pbrMetallicRoughness": {
                    "baseColorFactor": [1.0, 1.0, 1.0, 1.0],
                    "metallicFactor": 0.05,
                    "roughnessFactor": 0.38,
                },
            }
        ],
        "animations": animations,
        "buffers": [{"byteLength": len(buf.data)}],
        "bufferViews": buf.buffer_views,
        "accessors": buf.accessors,
    }

    write_glb(out_path, gltf_json, bytes(buf.data))


def add_horizon_ring(mesh: MeshBuilder, water_col: Tuple[float, float, float, float], hill_a: Tuple[float, float, float, float], hill_b: Tuple[float, float, float, float]) -> None:
    """Adds a lightweight low-poly ocean horizon & distant outer islets (16-38m) for exploration."""
    # Wide low-poly outer sea / valley disc sitting gently below island shore at y = -0.22
    mesh.add_cylinder_or_cone((0.0, -0.35, 0.0), (0.0, -0.22, 0.0), 42.0, 42.0, water_col, water_col, sectors=28, rings=1)
    # Distant outer stylized boundary mounds around the perimeter
    islets = [
        (-16.0, -13.0, 5.2, 2.4, 4.4),
        (17.5, -14.5, 6.0, 2.9, 4.8),
        (21.0, 6.5, 4.5, 1.8, 4.0),
        (-19.5, 8.5, 5.4, 2.2, 4.6),
        (2.5, -23.0, 7.2, 3.3, 5.2),
        (-3.5, 22.0, 5.8, 2.0, 4.2),
    ]
    for idx, (ix, iz, rx, ry, rz) in enumerate(islets):
        col = hill_a if idx % 2 == 0 else hill_b
        mesh.add_ellipsoid((ix, -0.25, iz), (rx, ry, rz), col, water_col, rings=6, sectors=10)


def add_interactive_zone_markers(mesh: MeshBuilder, mat_col: Tuple[float, float, float, float], stump_col: Tuple[float, float, float, float], ring_col: Tuple[float, float, float, float], pool_col: Tuple[float, float, float, float]) -> None:
    """Places low-poly visual station landmarks aligned cleanly with WorldStation coordinates."""
    # 1. Cozy Nap Mat (-2.3, -1.6)
    mesh.add_cylinder_or_cone((-2.3, 0.0, -1.6), (-2.3, 0.025, -1.6), 0.92, 0.88, mat_col, mat_col, sectors=16, rings=1)
    # 2. Picnic Snack Stump (+2.2, -1.4)
    mesh.add_cylinder_or_cone((2.2, 0.0, -1.4), (2.2, 0.04, -1.4), 0.72, 0.68, stump_col, ring_col, sectors=14, rings=1)
    # 3. Splash Tidepool (+2.0, +1.8) - wide water basin marker
    mesh.add_cylinder_or_cone((2.05, 0.0, 1.75), (2.05, 0.02, 1.75), 1.32, 1.24, ring_col, pool_col, sectors=22, rings=1)
    # 4. Play Pebble Ring (-1.9, +1.6)
    mesh.add_cylinder_or_cone((-1.9, 0.0, 1.6), (-1.9, 0.022, 1.6), 0.84, 0.80, ring_col, ring_col, sectors=16, rings=1)


def build_meadow_environment(out_path: Path) -> None:
    """Build explorable low-poly meadow island grounded at y = 0.0 with outer horizon boundary."""
    mesh = MeshBuilder(skinned=False)

    grass_top = hex_rgba("#67C95B")
    grass_edge = hex_rgba("#4CA648")
    earth_col = hex_rgba("#7C583E")
    water_col = hex_rgba("#4FC3F7")
    sea_col = hex_rgba("#38A5DB")
    trunk_col = hex_rgba("#7B5237")
    leaf_a = hex_rgba("#47B84F")
    leaf_b = hex_rgba("#7AE065")
    rock_col = hex_rgba("#909AA6")
    flower_pink = hex_rgba("#FF82B8")
    flower_gold = hex_rgba("#FFE066")
    mat_lavender = hex_rgba("#9C8EFF")

    add_horizon_ring(mesh, sea_col, leaf_a, grass_edge)

    # Large walkable grassy meadow island (radius ~8.6m, top surface at y = 0.0)
    mesh.add_cylinder_or_cone((0.0, -0.30, 0.0), (0.0, 0.0, 0.0), 8.6, 8.3, grass_edge, grass_top, sectors=36, rings=2)
    mesh.add_cylinder_or_cone((0.0, -1.25, 0.0), (0.0, -0.30, 0.0), 6.2, 8.5, earth_col, earth_col, sectors=28, rings=2)

    add_interactive_zone_markers(mesh, mat_lavender, trunk_col, flower_gold, water_col)

    # Stylized rounded trees placed near island perimeter (leaves clear central roaming path)
    tree_spots = [(-5.4, -4.6, 1.25), (-1.4, -6.2, 1.4), (5.2, -4.8, 1.15), (-6.2, 1.2, 1.05), (5.6, 3.8, 1.10)]
    for tx, tz, sc in tree_spots:
        mesh.add_cylinder_or_cone((tx, 0.0, tz), (tx, 1.05 * sc, tz), 0.17 * sc, 0.11 * sc, trunk_col, trunk_col, sectors=8, rings=2)
        mesh.add_ellipsoid((tx, 1.45 * sc, tz), (0.68 * sc, 0.56 * sc, 0.68 * sc), leaf_b, leaf_a, rings=8, sectors=12)

    # Perimeter boulders & scattered wildflowers
    rocks = [(-4.2, 0.18, 4.1, 0.52, 0.30, 0.42), (4.8, 0.16, -0.8, 0.46, 0.28, 0.40), (1.2, 0.18, -5.2, 0.58, 0.34, 0.48)]
    for rx, ry, rz, sx, sy, sz in rocks:
        mesh.add_ellipsoid((rx, ry, rz), (sx, sy, sz), rock_col, earth_col, rings=7, sectors=10)

    flowers = [(-3.4, 2.2), (-3.9, -2.5), (3.5, 2.8), (4.1, -2.2), (0.4, -3.9), (-0.8, 4.2)]
    for idx, (fx, fz) in enumerate(flowers):
        mesh.add_cylinder_or_cone((fx, 0.0, fz), (fx, 0.15, fz), 0.02, 0.015, grass_edge, grass_top, sectors=6, rings=1)
        fcol = flower_pink if idx % 2 == 0 else flower_gold
        mesh.add_ellipsoid((fx, 0.165, fz), (0.08, 0.04, 0.08), fcol, fcol, rings=5, sectors=8)

    buf = BinaryBufferWriter()
    prim = pack_mesh_to_primitive(mesh, buf, material_idx=0)
    gltf_json = {
        "asset": {"version": "2.0", "generator": "pet_gloopie procedural glb builder"},
        "scene": 0,
        "scenes": [{"name": "MeadowDiorama", "nodes": [0]}],
        "nodes": [{"name": "MeadowIsland", "mesh": 0}],
        "meshes": [{"name": "MeadowMesh", "primitives": [prim]}],
        "materials": [
            {
                "name": "MeadowMatte",
                "pbrMetallicRoughness": {"baseColorFactor": [1.0, 1.0, 1.0, 1.0], "metallicFactor": 0.0, "roughnessFactor": 0.84},
            }
        ],
        "buffers": [{"byteLength": len(buf.data)}],
        "bufferViews": buf.buffer_views,
        "accessors": buf.accessors,
    }
    write_glb(out_path, gltf_json, bytes(buf.data))


def build_beach_environment(out_path: Path) -> None:
    """Build explorable tropical beach island with center sand pad at y = 0.0 and outer ocean horizon."""
    mesh = MeshBuilder(skinned=False)

    sand_light = hex_rgba("#F7DF9C")
    sand_wet = hex_rgba("#D9B873")
    water_col = hex_rgba("#2AD4E8")
    sea_deep = hex_rgba("#1689C8")
    foam_col = hex_rgba("#D6FBFF")
    trunk_col = hex_rgba("#8D6644")
    palm_col = hex_rgba("#52C759")
    rock_col = hex_rgba("#8E8782")
    star_col = hex_rgba("#FF6F61")

    add_horizon_ring(mesh, sea_deep, sand_wet, rock_col)

    # Outer shallow turquoise lagoon reef ring
    mesh.add_cylinder_or_cone((0.0, -0.24, 0.0), (0.0, -0.07, 0.0), 9.5, 9.5, water_col, foam_col, sectors=36, rings=1)
    # Wide walkable golden sand island (flat top at y = 0.0)
    mesh.add_cylinder_or_cone((0.0, -0.16, 0.0), (0.0, 0.0, 0.0), 7.8, 7.5, sand_wet, sand_light, sectors=32, rings=2)

    add_interactive_zone_markers(mesh, hex_rgba("#B39DDB"), trunk_col, sand_wet, water_col)

    # Curved coconut palm trees on island perimeter
    palms = [(-4.8, -3.9, 1.25, 0.35), (4.6, -4.4, 1.15, -0.32), (-5.2, 3.6, 1.10, 0.28)]
    for px, pz, sc, lean in palms:
        pts = [
            (px, 0.0, pz),
            (px + lean * 0.30, 0.55 * sc, pz + 0.10),
            (px + lean * 0.70, 1.15 * sc, pz + 0.22),
            (px + lean * 1.00, 1.62 * sc, pz + 0.30),
        ]
        mesh.add_curved_tube(pts, [0.15 * sc, 0.13 * sc, 0.10 * sc, 0.07 * sc], [trunk_col] * 4, [0], sectors=7)
        top_x, top_y, top_z = pts[-1]
        for k in range(5):
            ang = math.radians(k * 72 + 15)
            mesh.add_ellipsoid(
                (top_x + math.cos(ang) * 0.48 * sc, top_y - 0.05 * sc, top_z + math.sin(ang) * 0.48 * sc),
                (0.50 * sc, 0.06 * sc, 0.16 * sc),
                palm_col,
                palm_col,
                rings=5,
                sectors=8,
                rot_y=-ang,
                rot_z=-0.28,
            )

    mesh.add_ellipsoid((-4.6, 0.22, 1.2), (0.58, 0.32, 0.48), rock_col, rock_col, rings=7, sectors=10)
    mesh.add_ellipsoid((4.2, 0.18, 2.8), (0.48, 0.26, 0.40), rock_col, rock_col, rings=7, sectors=10)
    mesh.add_ellipsoid((0.95, 0.025, 3.1), (0.18, 0.04, 0.18), star_col, star_col, rings=5, sectors=8)

    buf = BinaryBufferWriter()
    prim = pack_mesh_to_primitive(mesh, buf, material_idx=0)
    gltf_json = {
        "asset": {"version": "2.0", "generator": "pet_gloopie procedural glb builder"},
        "scene": 0,
        "scenes": [{"name": "BeachDiorama", "nodes": [0]}],
        "nodes": [{"name": "BeachCove", "mesh": 0}],
        "meshes": [{"name": "BeachMesh", "primitives": [prim]}],
        "materials": [
            {
                "name": "BeachMat",
                "pbrMetallicRoughness": {"baseColorFactor": [1.0, 1.0, 1.0, 1.0], "metallicFactor": 0.04, "roughnessFactor": 0.72},
            }
        ],
        "buffers": [{"byteLength": len(buf.data)}],
        "bufferViews": buf.buffer_views,
        "accessors": buf.accessors,
    }
    write_glb(out_path, gltf_json, bytes(buf.data))


def build_lagoon_environment(out_path: Path) -> None:
    """Build explorable Starlight Lagoon sanctuary with stone pad at y = 0.0 and outer crystal atolls."""
    mesh = MeshBuilder(skinned=False)

    stone_top = hex_rgba("#526488")
    stone_rim = hex_rgba("#384463")
    water_glow = hex_rgba("#3CE8FF")
    water_deep = hex_rgba("#12396B")
    crystal_col = hex_rgba("#90F7FF")
    lantern_gold = hex_rgba("#FFE07D")
    moss_col = hex_rgba("#4BBFA5")

    add_horizon_ring(mesh, water_deep, stone_rim, moss_col)

    # Outer glowing aqua spring terrace
    mesh.add_cylinder_or_cone((0.0, -0.26, 0.0), (0.0, -0.06, 0.0), 9.2, 9.2, water_deep, water_glow, sectors=36, rings=1)
    # Central smooth sandstone/slate sanctuary (top at y = 0.0)
    mesh.add_cylinder_or_cone((0.0, -0.15, 0.0), (0.0, 0.0, 0.0), 7.6, 7.2, stone_rim, stone_top, sectors=32, rings=2)

    add_interactive_zone_markers(mesh, hex_rgba("#7E57C2"), moss_col, stone_rim, water_glow)

    # Cozy mossy boulders & glowing crystal pillars around island perimeter
    pillars = [(-4.8, -4.2, 1.3), (4.6, -4.4, 1.2), (-0.8, -5.8, 1.45), (5.2, 3.2, 1.15), (-5.4, 2.8, 1.2)]
    for px, pz, sc in pillars:
        mesh.add_ellipsoid((px, 0.18, pz), (0.55 * sc, 0.30 * sc, 0.48 * sc), moss_col, stone_rim, rings=7, sectors=10)
        mesh.add_cylinder_or_cone((px, 0.14, pz), (px, 1.35 * sc, pz), 0.20 * sc, 0.04 * sc, water_deep, crystal_col, sectors=6, rings=2)
        mesh.add_ellipsoid((px + 0.24 * sc, 0.56 * sc, pz + 0.16 * sc), (0.09, 0.09, 0.09), lantern_gold, lantern_gold, rings=5, sectors=8)

    buf = BinaryBufferWriter()
    prim = pack_mesh_to_primitive(mesh, buf, material_idx=0)
    gltf_json = {
        "asset": {"version": "2.0", "generator": "pet_gloopie procedural glb builder"},
        "scene": 0,
        "scenes": [{"name": "LagoonDiorama", "nodes": [0]}],
        "nodes": [{"name": "StarlightLagoon", "mesh": 0}],
        "meshes": [{"name": "LagoonMesh", "primitives": [prim]}],
        "materials": [
            {
                "name": "LagoonMat",
                "pbrMetallicRoughness": {"baseColorFactor": [1.0, 1.0, 1.0, 1.0], "metallicFactor": 0.08, "roughnessFactor": 0.55},
            }
        ],
        "buffers": [{"byteLength": len(buf.data)}],
        "bufferViews": buf.buffer_views,
        "accessors": buf.accessors,
    }
    write_glb(out_path, gltf_json, bytes(buf.data))


def build_grid_and_avatars(out_dir: Path) -> None:
    """Builds toggleable reference floor grid + simple low-poly gray 3P companion & 1P hands."""
    # 1. Floor Reference Grid (10m x 10m meter lines at y = 0.012m)
    grid = MeshBuilder(skinned=False)
    minor_col = hex_rgba("#60728A", 0.65)
    major_col = hex_rgba("#52D1FF", 0.85)
    x_axis_col = hex_rgba("#FF647C", 0.95)
    z_axis_col = hex_rgba("#4BA3FF", 0.95)
    y_g = 0.012
    span = 5.0
    for step in range(-10, 11):
        coord = step * 0.5
        is_major = (step % 2 == 0)
        if step == 0:
            grid.add_flat_strip((-span, y_g + 0.002, 0.0), (span, y_g + 0.002, 0.0), 0.018, x_axis_col)
            grid.add_flat_strip((0.0, y_g + 0.002, -span), (0.0, y_g + 0.002, span), 0.018, z_axis_col)
        else:
            col = major_col if is_major else minor_col
            hw = 0.011 if is_major else 0.006
            grid.add_flat_strip((-span, y_g, coord), (span, y_g, coord), hw, col)
            grid.add_flat_strip((coord, y_g, -span), (coord, y_g, span), hw, col)

    buf_g = BinaryBufferWriter()
    prim_g = pack_mesh_to_primitive(grid, buf_g, 0)
    write_glb(
        out_dir / "prop_grid_reference.glb",
        {
            "asset": {"version": "2.0", "generator": "pet_gloopie procedural glb builder"},
            "scene": 0,
            "scenes": [{"nodes": [0]}],
            "nodes": [{"name": "ReferenceGrid", "mesh": 0}],
            "meshes": [{"primitives": [prim_g]}],
            "materials": [{
                "doubleSided": True,
                "alphaMode": "BLEND",
                "pbrMetallicRoughness": {"baseColorFactor": [1, 1, 1, 1], "metallicFactor": 0.0, "roughnessFactor": 0.95},
            }],
            "buffers": [{"byteLength": len(buf_g.data)}],
            "bufferViews": buf_g.buffer_views,
            "accessors": buf_g.accessors,
        },
        bytes(buf_g.data),
    )

    # 2. 3P Companion Gray Avatar (simple head + torso + twin floating gray hands, grounded y = 0)
    av = MeshBuilder(skinned=False)
    gray_body = hex_rgba("#7B828E")
    gray_head = hex_rgba("#AEB6C2")
    gray_hand = hex_rgba("#C2C9D4")
    visor_dark = hex_rgba("#2B313B")
    # Rounded capsule torso
    av.add_ellipsoid((0.0, 0.42, 0.0), (0.20, 0.36, 0.16), gray_head, gray_body, rings=10, sectors=14)
    # Floating rounded gray head
    av.add_ellipsoid((0.0, 0.96, 0.0), (0.19, 0.20, 0.19), gray_head, gray_body, rings=10, sectors=14)
    # Minimal visor eye bar facing +Z
    av.add_ellipsoid((0.0, 0.96, 0.165), (0.11, 0.045, 0.045), visor_dark, visor_dark, rings=6, sectors=10)
    # Twin floating gray hands
    av.add_ellipsoid((-0.30, 0.48, 0.14), (0.075, 0.075, 0.095), gray_hand, gray_body, rings=8, sectors=10)
    av.add_ellipsoid((0.30, 0.48, 0.14), (0.075, 0.075, 0.095), gray_hand, gray_body, rings=8, sectors=10)

    buf_a = BinaryBufferWriter()
    prim_a = pack_mesh_to_primitive(av, buf_a, 0)
    write_glb(
        out_dir / "avatar_companion_placeholder.glb",
        {
            "asset": {"version": "2.0", "generator": "pet_gloopie procedural glb builder"},
            "scene": 0,
            "scenes": [{"nodes": [0]}],
            "nodes": [{"name": "GrayCompanion", "mesh": 0}],
            "meshes": [{"primitives": [prim_a]}],
            "materials": [{"pbrMetallicRoughness": {"baseColorFactor": [1, 1, 1, 1], "metallicFactor": 0.04, "roughnessFactor": 0.65}}],
            "buffers": [{"byteLength": len(buf_a.data)}],
            "bufferViews": buf_a.buffer_views,
            "accessors": buf_a.accessors,
        },
        bytes(buf_a.data),
    )

    # 3. 1P Foreground Gray Hands (pair of clean low-poly neutral gray hands)
    hands = MeshBuilder(skinned=False)
    hands.add_ellipsoid((-0.24, 0.0, -0.35), (0.065, 0.065, 0.09), gray_hand, gray_body, rings=8, sectors=10)
    hands.add_ellipsoid((0.24, 0.0, -0.35), (0.065, 0.065, 0.09), gray_hand, gray_body, rings=8, sectors=10)
    buf_h = BinaryBufferWriter()
    prim_h = pack_mesh_to_primitive(hands, buf_h, 0)
    write_glb(
        out_dir / "avatar_fp_hands_placeholder.glb",
        {
            "asset": {"version": "2.0", "generator": "pet_gloopie procedural glb builder"},
            "scene": 0,
            "scenes": [{"nodes": [0]}],
            "nodes": [{"name": "GrayFPHands", "mesh": 0}],
            "meshes": [{"primitives": [prim_h]}],
            "materials": [{"pbrMetallicRoughness": {"baseColorFactor": [1, 1, 1, 1], "metallicFactor": 0.04, "roughnessFactor": 0.65}}],
            "buffers": [{"byteLength": len(buf_h.data)}],
            "bufferViews": buf_h.buffer_views,
            "accessors": buf_h.accessors,
        },
        bytes(buf_h.data),
    )


def build_props(out_dir: Path) -> None:
    # 1. Glowing Aqua Berry prop
    berry = MeshBuilder(skinned=False)
    berry_col = hex_rgba("#3CE8FF")
    berry_deep = hex_rgba("#1A78FF")
    leaf_col = hex_rgba("#52D95C")
    berry.add_ellipsoid((0.0, 0.14, 0.0), (0.14, 0.13, 0.14), berry_col, berry_deep, rings=12, sectors=16)
    for k in range(3):
        a = math.radians(k * 120)
        berry.add_ellipsoid(
            (math.cos(a) * 0.07, 0.27, math.sin(a) * 0.07),
            (0.08, 0.025, 0.04),
            leaf_col,
            leaf_col,
            rings=6,
            sectors=8,
            rot_y=-a,
            rot_z=0.3,
        )
    buf = BinaryBufferWriter()
    prim = pack_mesh_to_primitive(berry, buf, 0)
    write_glb(
        out_dir / "prop_berry_placeholder.glb",
        {
            "asset": {"version": "2.0", "generator": "pet_gloopie procedural glb builder"},
            "scene": 0,
            "scenes": [{"nodes": [0]}],
            "nodes": [{"name": "AquaBerry", "mesh": 0}],
            "meshes": [{"primitives": [prim]}],
            "materials": [{"pbrMetallicRoughness": {"baseColorFactor": [1, 1, 1, 1], "metallicFactor": 0.05, "roughnessFactor": 0.30}}],
            "buffers": [{"byteLength": len(buf.data)}],
            "bufferViews": buf.buffer_views,
            "accessors": buf.accessors,
        },
        bytes(buf.data),
    )

    # 2. Beach Ball prop
    ball = MeshBuilder(skinned=False)
    c_coral = hex_rgba("#FF6289")
    c_cream = hex_rgba("#FFFDF5")
    c_sky = hex_rgba("#38B6FF")
    ball.add_ellipsoid((0.0, 0.17, 0.0), (0.17, 0.17, 0.17), c_sky, c_coral, rings=12, sectors=18)
    ball.add_ellipsoid((0.0, 0.17, 0.0), (0.173, 0.055, 0.173), c_cream, c_cream, rings=6, sectors=18)
    buf2 = BinaryBufferWriter()
    prim2 = pack_mesh_to_primitive(ball, buf2, 0)
    write_glb(
        out_dir / "prop_ball_placeholder.glb",
        {
            "asset": {"version": "2.0", "generator": "pet_gloopie procedural glb builder"},
            "scene": 0,
            "scenes": [{"nodes": [0]}],
            "nodes": [{"name": "BeachBall", "mesh": 0}],
            "meshes": [{"primitives": [prim2]}],
            "materials": [{"pbrMetallicRoughness": {"baseColorFactor": [1, 1, 1, 1], "metallicFactor": 0.05, "roughnessFactor": 0.25}}],
            "buffers": [{"byteLength": len(buf2.data)}],
            "bufferViews": buf2.buffer_views,
            "accessors": buf2.accessors,
        },
        bytes(buf2.data),
    )

    # 3. Cozy Nap Cushion prop
    cushion = MeshBuilder(skinned=False)
    c_lav = hex_rgba("#8A7CFF")
    c_soft = hex_rgba("#C8C2FF")
    c_star = hex_rgba("#FFE066")
    cushion.add_ellipsoid((0.0, 0.08, 0.0), (0.28, 0.09, 0.28), c_soft, c_lav, rings=10, sectors=18)
    cushion.add_ellipsoid((0.0, 0.17, 0.0), (0.06, 0.03, 0.06), c_star, c_star, rings=6, sectors=10)
    buf3 = BinaryBufferWriter()
    prim3 = pack_mesh_to_primitive(cushion, buf3, 0)
    write_glb(
        out_dir / "prop_cushion_placeholder.glb",
        {
            "asset": {"version": "2.0", "generator": "pet_gloopie procedural glb builder"},
            "scene": 0,
            "scenes": [{"nodes": [0]}],
            "nodes": [{"name": "CozyCushion", "mesh": 0}],
            "meshes": [{"primitives": [prim3]}],
            "materials": [{"pbrMetallicRoughness": {"baseColorFactor": [1, 1, 1, 1], "metallicFactor": 0.02, "roughnessFactor": 0.78}}],
            "buffers": [{"byteLength": len(buf3.data)}],
            "bufferViews": buf3.buffer_views,
            "accessors": buf3.accessors,
        },
        bytes(buf3.data),
    )

    # 4. Bath Sponge / Bubble Cluster prop for Splash
    sponge = MeshBuilder(skinned=False)
    sp_gold = hex_rgba("#FFE66D")
    sp_foam = hex_rgba("#E0FAFF")
    sponge.add_ellipsoid((0.0, 0.10, 0.0), (0.16, 0.10, 0.12), sp_gold, sp_gold, rings=10, sectors=14)
    for bx, by, bz, br in [(-0.10, 0.22, 0.04, 0.06), (0.08, 0.24, -0.02, 0.075), (0.0, 0.28, 0.06, 0.05)]:
        sponge.add_ellipsoid((bx, by, bz), (br, br, br), sp_foam, sp_foam, rings=8, sectors=10)
    buf4 = BinaryBufferWriter()
    prim4 = pack_mesh_to_primitive(sponge, buf4, 0)
    write_glb(
        out_dir / "prop_sponge_placeholder.glb",
        {
            "asset": {"version": "2.0", "generator": "pet_gloopie procedural glb builder"},
            "scene": 0,
            "scenes": [{"nodes": [0]}],
            "nodes": [{"name": "BubbleSponge", "mesh": 0}],
            "meshes": [{"primitives": [prim4]}],
            "materials": [{"pbrMetallicRoughness": {"baseColorFactor": [1, 1, 1, 1], "metallicFactor": 0.02, "roughnessFactor": 0.45}}],
            "buffers": [{"byteLength": len(buf4.data)}],
            "bufferViews": buf4.buffer_views,
            "accessors": buf4.accessors,
        },
        bytes(buf4.data),
    )


    # 5. Interactive 3D Water Pool / Oasis Basin prop (placed permanently in world)
    pool = MeshBuilder(skinned=False)
    stone_outer = hex_rgba("#A8B4BE")
    stone_top = hex_rgba("#CBD5DE")
    sand_floor = hex_rgba("#C8B88A")
    water_deep = hex_rgba("#1E9CE0")
    water_top = hex_rgba("#52D8FF", alpha=0.90)
    ripple_foam = hex_rgba("#D6F9FF")
    lily_pad = hex_rgba("#53B85A")

    # Outer stone basin ring + sunken sand basin floor
    pool.add_cylinder_or_cone((0.0, 0.0, 0.0), (0.0, 0.14, 0.0), 1.08, 0.98, stone_outer, stone_top, sectors=24, rings=2)
    pool.add_cylinder_or_cone((0.0, 0.02, 0.0), (0.0, 0.05, 0.0), 0.86, 0.84, sand_floor, sand_floor, sectors=22, rings=1)
    # Main shimmering aqua pool water disk + bright ripple rings
    pool.add_cylinder_or_cone((0.0, 0.05, 0.0), (0.0, 0.115, 0.0), 0.88, 0.88, water_deep, water_top, sectors=24, rings=2)
    pool.add_cylinder_or_cone((0.0, 0.118, 0.0), (0.0, 0.123, 0.0), 0.62, 0.60, ripple_foam, water_top, sectors=20, rings=1)
    # Rim stones & cute floating lotus leaf + bubbles
    rim_rocks = [
        (0.95, 0.13, 0.15, 0.16, 0.11, 0.14),
        (0.76, 0.14, -0.64, 0.18, 0.12, 0.15),
        (-0.88, 0.13, 0.42, 0.17, 0.10, 0.16),
        (-0.55, 0.13, -0.82, 0.15, 0.10, 0.14),
    ]
    for rx, ry, rz, sx, sy, sz in rim_rocks:
        pool.add_ellipsoid((rx, ry, rz), (sx, sy, sz), stone_top, stone_outer, rings=6, sectors=10)
    pool.add_cylinder_or_cone((-0.34, 0.125, 0.28), (-0.34, 0.145, 0.28), 0.18, 0.17, lily_pad, lily_pad, sectors=12, rings=1)
    for bx, by, bz, br in [(0.36, 0.15, -0.22, 0.055), (0.45, 0.17, -0.14, 0.040)]:
        pool.add_ellipsoid((bx, by, bz), (br, br, br), ripple_foam, water_top, rings=6, sectors=8)

    buf5 = BinaryBufferWriter()
    prim5 = pack_mesh_to_primitive(pool, buf5, 0)
    write_glb(
        out_dir / "prop_water_pool_placeholder.glb",
        {
            "asset": {"version": "2.0", "generator": "pet_gloopie procedural glb builder"},
            "scene": 0,
            "scenes": [{"nodes": [0]}],
            "nodes": [{"name": "WaterPoolBasin", "mesh": 0}],
            "meshes": [{"primitives": [prim5]}],
            "materials": [{"pbrMetallicRoughness": {"baseColorFactor": [1, 1, 1, 1], "metallicFactor": 0.08, "roughnessFactor": 0.16}}],
            "buffers": [{"byteLength": len(buf5.data)}],
            "bufferViews": buf5.buffer_views,
            "accessors": buf5.accessors,
        },
        bytes(buf5.data),
    )


def main() -> None:
    repo_root = Path(__file__).resolve().parents[1]
    out_dir = repo_root / "app" / "src" / "main" / "assets" / "placeholders"
    out_dir.mkdir(parents=True, exist_ok=True)

    build_gloopie_model(out_dir / "gloopie_placeholder.glb", is_primo=False)
    build_gloopie_model(out_dir / "gloopie_primo_placeholder.glb", is_primo=True)
    build_meadow_environment(out_dir / "env_meadow_placeholder.glb")
    build_beach_environment(out_dir / "env_beach_placeholder.glb")
    build_lagoon_environment(out_dir / "env_lagoon_placeholder.glb")
    build_props(out_dir)
    build_grid_and_avatars(out_dir)

    for p in sorted(out_dir.glob("*.glb")):
        print(f"Generated {p.name}: {p.stat().st_size} bytes")


if __name__ == "__main__":
    main()
