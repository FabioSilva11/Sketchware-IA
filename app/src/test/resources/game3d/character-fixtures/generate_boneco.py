#!/usr/bin/env python3
# SPDX-License-Identifier: CC0-1.0
"""Generate an original two-joint colored robot as an embedded glTF 2 GLB."""

import argparse
import json
import math
from pathlib import Path
import struct

FLOAT = 5126
UBYTE = 5121
USHORT = 5123
ARRAY_BUFFER = 34962
ELEMENT_ARRAY_BUFFER = 34963
ARM_PIVOT = (0.33, 0.34, 0.0)

# (center, dimensions, joint index). Bind-pose geometry uses model space.
PARTS = (
    ("Turquesa", (0.025, 0.55, 0.46, 1.0), (
        ((0.0, 0.12, 0.0), (0.56, 0.55, 0.34), 0),
        ((-0.37, 0.09, 0.0), (0.14, 0.49, 0.16), 0),
    )),
    ("Osso", (0.95, 0.88, 0.58, 1.0), (
        ((0.0, 0.60, 0.0), (0.45, 0.36, 0.34), 0),
        ((0.35, -0.22, 0.0), (0.16, 0.14, 0.16), 1),
    )),
    ("Grafite", (0.05, 0.09, 0.16, 1.0), (
        ((-0.13, -0.47, 0.04), (0.19, 0.50, 0.22), 0),
        ((0.13, -0.47, 0.04), (0.19, 0.50, 0.22), 0),
        ((-0.105, 0.64, 0.178), (0.075, 0.08, 0.03), 0),
        ((0.105, 0.64, 0.178), (0.075, 0.08, 0.03), 0),
    )),
    ("Coral", (0.95, 0.16, 0.045, 1.0), (
        ((0.35, 0.075, 0.0), (0.16, 0.48, 0.19), 1),
    )),
)

# Each tangent pair is oriented so tangent × bitangent = outward normal.
FACES = (
    ((1, 0, 0), (0, 1, 0), (0, 0, 1)),
    ((-1, 0, 0), (0, -1, 0), (0, 0, 1)),
    ((0, 1, 0), (0, 0, 1), (1, 0, 0)),
    ((0, -1, 0), (0, 0, -1), (1, 0, 0)),
    ((0, 0, 1), (1, 0, 0), (0, 1, 0)),
    ((0, 0, -1), (-1, 0, 0), (0, 1, 0)),
)


class Glb:
    def __init__(self):
        self.data = bytearray()
        self.views = []
        self.accessors = []

    def accessor(self, rows, struct_type, component, shape, target=None, bounds=False):
        offset = len(self.data)
        for row in rows:
            self.data.extend(struct.pack("<" + struct_type * len(row), *row))
        view = {"buffer": 0, "byteOffset": offset, "byteLength": len(self.data) - offset}
        if target is not None:
            view["target"] = target
        accessor = {"bufferView": len(self.views), "componentType": component,
                    "count": len(rows), "type": shape}
        if bounds:
            accessor["min"] = [min(axis) for axis in zip(*rows)]
            accessor["max"] = [max(axis) for axis in zip(*rows)]
        self.views.append(view)
        self.data.extend(bytes(-len(self.data) % 4))
        self.accessors.append(accessor)
        return len(self.accessors) - 1

    def primitive(self, material, parts):
        positions, normals, joints, weights, indices = [], [], [], [], []
        for center, dimensions, joint in parts:
            half = tuple(v / 2 for v in dimensions)
            for normal, tangent, bitangent in FACES:
                start = len(positions)
                for u, v in ((-1, -1), (1, -1), (1, 1), (-1, 1)):
                    positions.append(tuple(
                        center[i] + half[i] * (normal[i] + u * tangent[i] + v * bitangent[i])
                        for i in range(3)
                    ))
                    normals.append(normal)
                    joints.append((joint, 0, 0, 0))
                    weights.append((1.0, 0.0, 0.0, 0.0))
                indices.extend((start + i,) for i in (0, 1, 2, 0, 2, 3))
        return {
            "attributes": {
                "POSITION": self.accessor(positions, "f", FLOAT, "VEC3", ARRAY_BUFFER, bounds=True),
                "NORMAL": self.accessor(normals, "f", FLOAT, "VEC3", ARRAY_BUFFER),
                "JOINTS_0": self.accessor(joints, "B", UBYTE, "VEC4", ARRAY_BUFFER),
                "WEIGHTS_0": self.accessor(weights, "f", FLOAT, "VEC4", ARRAY_BUFFER),
            },
            "indices": self.accessor(indices, "H", USHORT, "SCALAR", ELEMENT_ARRAY_BUFFER),
            "material": material,
            "mode": 4,
        }

    def animation(self, name, seconds, angles):
        rotations = [(0.0, 0.0, math.sin(angle / 2), math.cos(angle / 2)) for angle in angles]
        return {
            "name": name,
            "samplers": [{
                "input": self.accessor([(t,) for t in seconds], "f", FLOAT, "SCALAR", bounds=True),
                "output": self.accessor(rotations, "f", FLOAT, "VEC4"),
                "interpolation": "LINEAR",
            }],
            "channels": [{"sampler": 0, "target": {"node": 3, "path": "rotation"}}],
        }

    def pack(self, content):
        doc = {
            **content,
            "accessors": self.accessors,
            "bufferViews": self.views,
            "buffers": [{"byteLength": len(self.data)}],
        }
        raw = json.dumps(doc, separators=(",", ":"), ensure_ascii=True).encode("ascii")
        raw += b" " * (-len(raw) % 4)
        size = 12 + 8 + len(raw) + 8 + len(self.data)
        return (struct.pack("<4sII", b"glTF", 2, size) + struct.pack("<I4s", len(raw), b"JSON")
                + raw + struct.pack("<I4s", len(self.data), b"BIN\0") + self.data)


def generate():
    glb = Glb()
    primitives = [glb.primitive(i, parts) for i, (_, _, parts) in enumerate(PARTS)]
    mats = [{"name": name, "pbrMetallicRoughness": {
        "baseColorFactor": color, "metallicFactor": 0.0, "roughnessFactor": 0.72,
    }} for name, color, _ in PARTS]
    id_matrix = (1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1)
    arm_inverse = id_matrix[:12] + tuple(-v for v in ARM_PIVOT) + (1,)
    binds = glb.accessor([id_matrix, arm_inverse], "f", FLOAT, "MAT4")
    return glb.pack({
        "asset": {"version": "2.0", "generator": "Sketchware IA original character fixture",
                  "copyright": "Original fixture made for Sketchware IA; CC0-1.0"},
        "scene": 0,
        "scenes": [{"name": "Boneco Articulado", "nodes": [0]}],
        "nodes": [
            {"name": "BonecoArticulado", "children": [1, 2]},
            {"name": "Malha", "skin": 0, "mesh": 0},
            {"name": "Base", "children": [3]},
            {"name": "Braco", "translation": ARM_PIVOT},
        ],
        "meshes": [{"name": "Casco colorido", "primitives": primitives}],
        "skins": [{"name": "RigSimples", "skeleton": 2, "joints": [2, 3], "inverseBindMatrices": binds}],
        "materials": mats,
        "animations": [
            glb.animation("Parado", [0.0, 1.0], [0.0, 0.0]),
            glb.animation("Andar", [0.0, 0.5, 1.0], [-0.70, 0.70, -0.70]),
        ],
    })


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--out", type=Path, default=Path(__file__).with_name("boneco_articulado.glb"))
    args = parser.parse_args()
    args.out.write_bytes(generate())
