"""Build the dark cinema's freestanding upholstered chair, in metres around the seated viewer."""

import json
import math
from pathlib import Path
import struct
import sys

vertices, colors, faces = [], [], []


def rounded_part(center, size, color, pitch=0, power=0.32):
    def signed(value):
        return math.copysign(abs(value) ** power, value)

    first = len(vertices)
    radians = math.radians(pitch)
    for row in range(15):
        lat = math.pi * (row / 14 - 0.5)
        for column in range(32):
            lon = math.tau * column / 32
            x = signed(math.cos(lat)) * signed(math.cos(lon))
            y = signed(math.sin(lat))
            z = signed(math.cos(lat)) * signed(math.sin(lon))
            px, py, pz = (v * length / 2 for v, length in zip((x, y, z), size))
            vertices.append(
                (
                    px + center[0],
                    py * math.cos(radians) - pz * math.sin(radians) + center[1],
                    py * math.sin(radians) + pz * math.cos(radians) + center[2],
                )
            )
            # The fixed, diffuse aisle light models the edge of each cushion in a dark room.
            light = 0.55 + 0.3 * max(0, math.sin(lat)) + 0.15 * max(0, -math.sin(lon) * math.cos(lat))
            colors.append(tuple(round(v * light) for v in color) + (255,))
    for row in range(14):
        for index in range(32):
            a = first + row * 32 + index
            b = first + row * 32 + (index + 1) % 32
            faces.extend((a, a + 32, b, b, a + 32, b + 32))


rounded_part((0, 0.14, 0.04), (0.64, 0.27, 0.69), (8, 10, 13))
rounded_part((0, 0.40, -0.03), (0.68, 0.21, 0.70), (19, 25, 31))
rounded_part((0, 0.80, 0.30), (0.70, 0.73, 0.17), (19, 24, 30), 11)
rounded_part((0, 1.18, 0.365), (0.58, 0.27, 0.15), (22, 28, 33), 11)
for side in (-1, 1):
    rounded_part((side * 0.395, 0.40, -0.015), (0.14, 0.49, 0.67), (13, 17, 22))
    rounded_part((side * 0.395, 0.638, -0.025), (0.155, 0.085, 0.63), (23, 28, 34))

streams = [
    b"".join(struct.pack("<3f", *v) for v in vertices),
    bytes(channel for v in colors for channel in v),
    struct.pack("<" + "H" * len(faces), *faces),
]
data = bytearray()
views = []
for stream in streams:
    views.append(dict(buffer=0, byteOffset=len(data), byteLength=len(stream)))
    data.extend(stream)
    data.extend(bytes(-len(data) % 4))
doc = dict(
    asset=dict(version="2.0"),
    scene=0,
    scenes=[dict(nodes=[0])],
    nodes=[dict(name="seat_anchor_CENTER", children=[1]), dict(name="recliner", mesh=0)],
    meshes=[dict(primitives=[dict(attributes=dict(POSITION=0, COLOR_0=1), indices=2, material=0)])],
    materials=[dict(name="upholstery", doubleSided=True, extensions=dict(KHR_materials_unlit={}))],
    extensionsUsed=["KHR_materials_unlit"],
    buffers=[dict(byteLength=len(data))],
    bufferViews=views,
    accessors=[
        dict(
            bufferView=0,
            componentType=5126,
            count=len(vertices),
            type="VEC3",
            min=[min(axis) for axis in zip(*vertices)],
            max=[max(axis) for axis in zip(*vertices)],
        ),
        dict(bufferView=1, componentType=5121, normalized=True, count=len(colors), type="VEC4"),
        dict(bufferView=2, componentType=5123, count=len(faces), type="SCALAR"),
    ],
)
header = json.dumps(doc, separators=(",", ":")).encode()
header += b" " * (-len(header) % 4)
Path(sys.argv[1]).write_bytes(
    struct.pack("<4sIIII", b"glTF", 2, 28 + len(header) + len(data), len(header), 0x4E4F534A)
    + header
    + struct.pack("<I4s", len(data), b"BIN\x00")
    + data
)
