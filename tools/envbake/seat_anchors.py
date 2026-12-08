"""Expose the baked chairs as independently movable glTF nodes. Run after the final light bake.

Usage: python3 tools/envbake/seat_anchors.py input.glb output.glb
The output shares the original vertices, baked light maps and textures. Each chair's
base, ambient and house light layers share a single anchor. Village and desert bakes
require Pillow, NumPy and basisu 2.50+ (on PATH or via BASISU). The private cinema also
reuses its own carpet atlas to move the baked contact shadows with its recliners.
"""

import argparse
from collections import defaultdict
import json
from pathlib import Path
import struct
from functools import partial
from seat_floor import movable_floor, stream


# Chair footprints from the glTF-space equivalents of the authored Blender chair calls.
# Extents include the arms and cushions, and exclude tables, rugs and the surroundings.
FOOTPRINTS = {
    "village_night": {
        "CENTER": (0, 0.15, 0.47, 0.51),
        "LEFT": (-2.10, -0.70, 0.64, 0.64),
        "RIGHT": (1.75, -1.30, 0.64, 0.64),
    },
    "space_lounge": {
        "CENTER": (0, 0.30, 0.52, 0.51),
        "LEFT": (-1.90, -4.35, 0.52, 0.51),
        "RIGHT": (1.90, -4.35, 0.52, 0.51),
        "LEFT_WINDOW": (-3.12, -4.60, 0.56, 0.54),
        "RIGHT_WINDOW": (3.12, -4.60, 0.56, 0.54),
    },
    "desert_camp": {"CENTER": (0, -0.06, 0.41, 0.49)},
}


def values(doc, data, accessor_id, fmt):
    acc = doc["accessors"][accessor_id]
    view = doc["bufferViews"][acc["bufferView"]]
    start = view.get("byteOffset", 0) + acc.get("byteOffset", 0)
    layout = struct.Struct("<" + fmt)
    stride = view.get("byteStride", layout.size)
    return [layout.unpack_from(data, start + i * stride) for i in range(acc["count"])]


def partition(doc, data, primitive, footprints):
    positions = values(doc, data, primitive["attributes"]["POSITION"], "fff")
    idx = doc["accessors"][primitive["indices"]]
    fmt = {5123: "H", 5125: "I"}[idx["componentType"]]
    indices = [v for (v,) in values(doc, data, primitive["indices"], fmt)]
    # Weld positions across UV seams solely to classify whole connected pieces (arms, feet, cushions).
    canonical = {}
    parent = [canonical.setdefault(p, i) for i, p in enumerate(positions)]

    def root(i):
        while i != parent[i]:
            parent[i] = parent[parent[i]]
            i = parent[i]
        return i

    for i in range(0, len(indices), 3):
        a, b, c = (root(v) for v in indices[i : i + 3])
        parent[a] = parent[b] = c
    parts = defaultdict(list)
    for i, p in enumerate(positions):
        parts[root(i)].append(p)
    keys = {}
    for key, points in parts.items():
        xs, ys, zs = zip(*points)
        keys[key] = next(
            (
                name
                for name, (x, z, rx, rz) in footprints.items()
                if max(ys) > 0.035
                and min(xs) >= x - rx
                and max(xs) <= x + rx
                and min(zs) >= z - rz
                and max(zs) <= z + rz
            ),
            "",
        )
    groups = defaultdict(list)
    for i in range(0, len(indices), 3):
        groups[keys[root(indices[i])]].extend(indices[i : i + 3])
    if set(groups) != {"", *footprints}:
        raise ValueError(f"Missing geometry in {set(footprints) - groups.keys()}")
    # Reuse the existing contiguous index buffer, one disjoint accessor per group.
    base = idx.get("byteOffset", 0)
    view_offset = doc["bufferViews"][idx["bufferView"]].get("byteOffset", 0)
    slices = {}
    for key, group in groups.items():
        packed = struct.pack("<" + str(len(group)) + fmt, *group)
        data[view_offset + base : view_offset + base + len(packed)] = packed
        slices[key] = len(doc["accessors"])
        doc["accessors"].append(
            dict(idx, count=len(group), byteOffset=base, min=[min(group)], max=[max(group)])
        )
        base += len(packed)
    return slices


def private_floor_patches(doc, data, roots):
    nodes, meshes = doc["nodes"], doc["meshes"]
    layers = [meshes[n["mesh"]]["primitives"][0] for n in nodes if n["name"].endswith("_room_b")]
    assert len(layers) == 3 and all(p["attributes"] == layers[0]["attributes"] for p in layers)
    source = layers[0]
    pos = values(doc, data, source["attributes"]["POSITION"], "fff")
    uv = values(doc, data, source["attributes"]["TEXCOORD_0"], "ff")
    index_format = {5123: "H", 5125: "I"}[doc["accessors"][source["indices"]]["componentType"]]
    indices = [index for (index,) in values(doc, data, source["indices"], index_format)]
    tops = []
    for i in range(0, len(indices), 3):
        a, b, c = indices[i : i + 3]
        x, y, z = zip(pos[a], pos[b], pos[c])
        if max(y) - min(y) < 0.0001 and min(x) < -1.73 and max(x) > 1.73:
            tops.append((a, b, c))

    def sample_carpet(x, y, z):
        for a, b, c in tops:
            ax, ay, az = pos[a]
            if abs(ay - y) > 0.0001:
                continue
            bx, _, bz = pos[b]
            cx, _, cz = pos[c]
            d = (bx - ax) * (cz - az) - (cx - ax) * (bz - az)
            if abs(d) < 1e-8:
                continue
            s = ((x - ax) * (cz - az) - (cx - ax) * (z - az)) / d
            t = ((bx - ax) * (z - az) - (x - ax) * (bz - az)) / d
            if min(s, t, 1 - s - t) >= -0.00001:
                return tuple((1 - s - t) * u + s * v + t * w for u, v, w in zip(uv[a], uv[b], uv[c]))
        raise ValueError(f"Carpet surface not found at {(x, y, z)}")

    write = partial(stream, doc, data)
    quad = write([(v,) for v in (0, 2, 1, 0, 3, 2)], "H", "SCALAR")
    for distance, step in (("NEAR", -1), ("FAR", 1)):
        children = []
        # The two sides of the empty patch use nearby carpet on the same riser.
        # This preserves that riser's lighting gradient right up to the step edge.
        panels = []
        for side in (-1, 1):
            xs = (-1.73, 0.0) if side < 0 else (0.0, 1.73)
            panel = [(xs[0], 4.79), (xs[1], 4.79), (xs[1], 6.38), (xs[0], 6.38)]
            samples = [(side * (2.12 if x == 0.0 else 1.73), z) for x, z in panel]
            panels.append((f"empty_{side}", 0, panel, samples))
        footprint = [(-1.53, 4.89), (1.53, 4.89), (1.53, 6.14), (-1.53, 6.14)]
        panels.append(("occupied", step, footprint, footprint))
        for label, target, panel, samples in panels:
            xyz = [(x, 0.36 + 0.36 * target + 0.003, z + 1.7 * target) for x, z in panel]
            tex = [sample_carpet(x, 0.36, z) for x, z in samples]
            attrs = {"POSITION": write(xyz, "fff", "VEC3"), "TEXCOORD_0": write(tex, "ff", "VEC2")}
            for layer in layers:
                mat = layer["material"]
                name = f"carpet_{distance}_{label}_" + doc["materials"][mat]["name"]
                children.append(len(nodes))
                nodes.append({"name": name, "mesh": len(meshes)})
                meshes.append(
                    {
                        "name": name,
                        "primitives": [{"attributes": attrs, "indices": quad, "material": mat}],
                    }
                )
        roots.append(len(nodes))
        nodes.append({"name": "seat_floor_" + distance, "children": children})
    data.extend(bytes(-len(data) % 4))
    doc["buffers"][0]["byteLength"] = len(data)


def prepare(source, output):
    raw = source.read_bytes()
    size, kind = struct.unpack_from("<I4s", raw, 12)
    assert raw[:4] == b"glTF" and kind == b"JSON"
    doc = json.loads(raw[20 : 20 + size])
    data = bytearray(raw[28 + size :])
    nodes, meshes = doc["nodes"], doc["meshes"]
    roots = doc["scenes"][doc.get("scene", 0)]["nodes"]
    anchors = defaultdict(list)
    room = source.stem
    if any(n.get("name", "").startswith("seat_anchor_") for n in nodes):
        raise ValueError("Input already has seat anchors")
    slices = None
    for i in list(roots):
        n = nodes[i]
        if room == "private_theater":
            # The three recliners have shared consoles and sit on one stepped platform.
            if n["name"].endswith("_seats"):
                anchors["ROW"].append(i)
                roots.remove(i)
            continue
        if not n["name"].endswith("_near"):
            continue
        assert set(n) == {"name", "mesh"}
        mesh = meshes[n["mesh"]]
        (p,) = mesh["primitives"]
        if slices is None:
            slices = partition(doc, data, p, FOOTPRINTS[room])
            shared = (p["indices"], p["attributes"])
        assert (p["indices"], p["attributes"]) == shared
        mesh["primitives"] = [dict(p, indices=slices[""])]
        for key, accessor in slices.items():
            if not key:
                continue
            name = n["name"] + "_" + key
            anchors[key].append(len(nodes))
            nodes.append({"name": name, "mesh": len(meshes)})
            meshes.append({"name": name, "primitives": [dict(p, indices=accessor)]})
    assert anchors and all(len(children) == 3 for children in anchors.values())
    for key, children in anchors.items():
        roots.append(len(nodes))
        nodes.append({"name": "seat_anchor_" + key, "children": children})
    if room == "private_theater":
        private_floor_patches(doc, data, roots)
    else:
        movable_floor(doc, data, roots, room, FOOTPRINTS[room], values)
    header = json.dumps(doc, separators=(",", ":")).encode()
    header += b" " * (-len(header) % 4)
    length = 28 + len(header) + len(data)
    output.write_bytes(
        struct.pack("<4sIIII", b"glTF", 2, length, len(header), 0x4E4F534A)
        + header
        + struct.pack("<I4s", len(data), b"BIN\0")
        + data
    )
    print(
        f"{room}: {len(anchors)} anchors, original texture data shared, {length - len(raw):+d} bytes total"
    )


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("source", type=Path)
    parser.add_argument("output", type=Path)
    args = parser.parse_args()
    prepare(args.source, args.output)
