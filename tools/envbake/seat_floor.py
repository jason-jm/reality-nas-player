"""Retouch the baked floor beneath each movable chair using that same room's atlases."""

import csv
from pathlib import Path
from math import cos, pi, sin
import struct


def stream(doc, data, rows, fmt, kind):
    data.extend(bytes(-len(data) % 4))
    offset = len(data)
    for row in rows:
        data.extend(struct.pack("<" + fmt, *row))
    is_index = kind == "SCALAR"
    view = len(doc["bufferViews"])
    doc["bufferViews"].append(
        {
            "buffer": 0,
            "byteOffset": offset,
            "byteLength": len(data) - offset,
            "target": 34963 if is_index else 34962,
        }
    )
    accessor = len(doc["accessors"])
    doc["accessors"].append(
        {
            "bufferView": view,
            "count": len(rows),
            "type": kind,
            "componentType": 5123 if is_index else 5126,
            "min": list(map(min, zip(*rows))),
            "max": list(map(max, zip(*rows))),
        }
    )
    return accessor


def area(a, b, p):
    return (b[0] - a[0]) * (p[1] - a[1]) - (b[1] - a[1]) * (p[0] - a[0])


def clip(poly, triangle):
    """Intersect convex polygons in floor (x,z) space, retaining the subject winding."""
    sign = 1 if area(*triangle) > 0 else -1
    for a, b in zip(triangle, triangle[1:] + triangle[:1]):
        if not poly:
            break
        result = []
        for u, v in zip(poly[-1:] + poly[:-1], poly):
            du, dv = sign * area(a, b, u), sign * area(a, b, v)
            if (du < 0) != (dv < 0):
                f = du / (du - dv)
                result.append((u[0] + f * (v[0] - u[0]), u[1] + f * (v[1] - u[1])))
            if dv >= 0:
                result.append(v)
        poly = result
    return poly


def interpolate(points, xz, weights):
    a, b, c = points
    scale = area(a, b, c)
    blend = [area(b, c, xz) / scale, area(c, a, xz) / scale, area(a, b, xz) / scale]
    return tuple(sum(w * v for w, v in zip(blend, axis)) for axis in zip(*weights))


class Surface:
    def __init__(self, doc, data, group, read, accepts):
        nodes = {n["name"]: n for n in doc["nodes"]}
        layers = [
            doc["meshes"][nodes[prefix + "_" + group]["mesh"]]["primitives"][0]
            for prefix in ("base", "amb", "house")
        ]
        p = layers[0]
        assert all(l["attributes"] == p["attributes"] for l in layers)
        self.materials = [l["material"] for l in layers]
        xyz = read(doc, data, p["attributes"]["POSITION"], "fff")
        tex = read(doc, data, p["attributes"]["TEXCOORD_0"], "ff")
        fmt = {5123: "H", 5125: "I"}[doc["accessors"][p["indices"]]["componentType"]]
        idx = [v for (v,) in read(doc, data, p["indices"], fmt)]
        self.triangles = []
        for i in range(0, len(idx), 3):
            ids = idx[i : i + 3]
            pts = [(xyz[j][0], xyz[j][2]) for j in ids]
            heights = [(xyz[j][1],) for j in ids]
            if abs(area(*pts)) < 1e-9 or not all(accepts(h[0]) for h in heights):
                continue
            bounds = (
                min(x for x, z in pts),
                min(z for x, z in pts),
                max(x for x, z in pts),
                max(z for x, z in pts),
            )
            self.triangles.append((bounds, pts, heights, [tex[j] for j in ids]))

    def within(self, rect):
        x0, z0, x1, z1 = rect
        return [
            t for t in self.triangles if t[0][0] < x1 and t[0][1] < z1 and t[0][2] > x0 and t[0][3] > z0
        ]

    def height(self, x, z):
        y = None
        for _, pts, ys, _ in self.within((x - 0.0001, z - 0.0001, x + 0.0001, z + 0.0001)):
            if min(area(a, b, (x, z)) / area(*pts) for a, b in zip(pts, pts[1:] + pts[:1])) >= -0.0001:
                (h,) = interpolate(pts, (x, z), ys)
                y = h if y is None else max(y, h)
        return y


def patch(doc, data, children, surface, rect, sample, name, atlases=None):
    """A small piece of original floor, with bare material from a nearby matching course.
    Intersect triangles on both sides, so neither an atlas seam nor a grout line is bridged."""
    x0, z0, x1, z1 = rect
    sx, sz, dx, dz = sample
    sources = surface.within((x0 * sx + dx, z0 * sz + dz, x1 * sx + dx, z1 * sz + dz))
    positions, tex, original_tex, idx = [], [], [], []
    for _, target, heights, original in surface.within(rect):
        target_poly = clip([(x0, z0), (x0, z1), (x1, z1), (x1, z0)], target)
        if not target_poly:
            continue
        for _, source, _, uv in sources:
            source_at_target = [((x - dx) / sx, (z - dz) / sz) for x, z in source]
            poly = clip(target_poly, source_at_target)
            if len(poly) < 3:
                continue
            for i in range(1, len(poly) - 1):
                face = [poly[0], poly[i], poly[i + 1]]
                if abs(area(*face)) < 1e-9:
                    continue
                for x, z in face:
                    (h,) = interpolate(target, (x, z), heights)
                    idx.append((len(positions),))
                    positions.append((x, h + 0.0013, z))
                    tex.append(interpolate(source, (x * sx + dx, z * sz + dz), uv))
                    if atlases is not None:
                        original_tex.append(interpolate(target, (x, z), original))
    if not positions:
        raise ValueError("No floor triangles for " + name)
    materials = surface.materials
    if atlases is not None:
        from seat_floor_atlas import texture_coordinates

        tex, original_uv, clean_uv, blend = texture_coordinates(rect, positions, original_tex, tex)
        materials = [
            atlases.material(doc, data, m, original_uv, clean_uv, blend, name + "_" + str(m))
            for m in materials
        ]
    attrs = {
        "POSITION": stream(doc, data, positions, "fff", "VEC3"),
        "TEXCOORD_0": stream(doc, data, tex, "ff", "VEC2"),
    }
    indices = stream(doc, data, idx, "H", "SCALAR")
    for material in materials:
        emit(doc, children, name + "_" + str(material), attrs, indices, material)


def emit(doc, children, name, attrs, indices, material):
    children.append(len(doc["nodes"]))
    doc["nodes"].append({"name": name, "mesh": len(doc["meshes"])})
    doc["meshes"].append(
        {"name": name, "primitives": [{"attributes": attrs, "indices": indices, "material": material}]}
    )


def contact(doc, data, parent, material, ground, rug, x, z, rx, rz):
    positions, colours, idx = [], [], []
    for radius, opacity in ((0.08, 0.34), (0.56, 0.24), (0.84, 0.11), (1.0, 0.0)):
        for i in range(20):
            a = 2 * pi * i / 20
            px, pz = x + rx * radius * cos(a), z + rz * radius * sin(a)
            floor_y = ground.height(px, pz) or 0.0
            rug_y = rug.height(px, pz) if rug is not None else None
            positions.append((px, max(floor_y, rug_y or floor_y) + 0.004, pz))
            colours.append((1.0, 1.0, 1.0, opacity))
    for i in range(1, 19):
        idx.extend([(0,), (i + 1,), (i,)])
    for ring in range(3):
        for i in range(20):
            a = ring * 20 + i
            b = ring * 20 + (i + 1) % 20
            idx.extend([(a,), (b,), (b + 20,), (a,), (b + 20,), (a + 20,)])
    attrs = {
        "POSITION": stream(doc, data, positions, "fff", "VEC3"),
        "COLOR_0": stream(doc, data, colours, "ffff", "VEC4"),
    }
    emit(doc, parent, "seat_contact", attrs, stream(doc, data, idx, "H", "SCALAR"), material)


def movable_floor(doc, data, roots, room, seats, read):
    is_lounge = room == "space_lounge"
    group = "floor" if is_lounge else "gnear"
    ground = Surface(
        doc, data, group, read, (lambda y: abs(y) < 0.0001) if is_lounge else (lambda y: True)
    )
    rug = Surface(doc, data, "near", read, lambda y: abs(y - 0.012) < 0.0001) if is_lounge else None
    path = Path(__file__).resolve().parents[2] / "app/src/main/resources/cinema-layouts.csv"
    with path.open() as stream_in:
        plan = next(row for row in csv.DictReader(stream_in) if row["id"] == room)
    material = len(doc["materials"])
    doc["materials"].append(
        {
            "name": "seat_contact_shadow",
            "extensions": {"KHR_materials_unlit": {}},
            "alphaMode": "BLEND",
            "doubleSided": True,
            "pbrMetallicRoughness": {
                "baseColorFactor": [0.0, 0.0, 0.0, 1.0],
                "metallicFactor": 0.0,
                "roughnessFactor": 1.0,
            },
        }
    )
    atlases = None
    if not is_lounge:
        from seat_floor_atlas import FloorAtlases

        atlases = FloorAtlases()
    for key, (x, z, rx, rz) in seats.items():
        children = []
        bounds = (x - rx - 0.12, z - rz - 0.12, x + rx + 0.12, z + rz + 0.12)
        if is_lounge and key == "CENTER":
            # Adjacent whole slabs match the half-bond, while the original inlay lies
            # above the replacement marble at its authored height.
            for i, (left, front, right, back) in enumerate(
                ((-0.6, -1.2, 0.0, 1.2), (0.0, -0.6, 0.6, 1.8))
            ):
                patch(
                    doc,
                    data,
                    children,
                    ground,
                    (left, front, right, back),
                    (1.0, 1.0, 1.2, 0.0),
                    "marble_" + str(i),
                )
        elif is_lounge:
            # The four club chairs sit on the two oval rugs. Take a clean piece of pile
            # from the same rug; clipping keeps its rolled edge and the visible marble.
            side = 1 if x > 0 else -1
            patch(
                doc,
                data,
                children,
                rug,
                bounds,
                (0.35, 0.35, side * 2.36 - 0.35 * x, -5.59 - 0.35 * z),
                "pile_" + key,
            )
        else:
            delta = -1.0 if x < -1 else (2.0 if key == "CENTER" else 1.0)
            bounds = (x - rx - 0.31, z - rz - 0.38, x + rx + 0.31, z + rz + 0.52)
            if room == "desert_camp":
                # Bare sand beside the camp, free of the black baked footprints under rocks.
                clean = (1.0, 1.0, 2.5, -2.4)
            else:
                # The square's original cobblestone photograph repeats every metre.
                clean = (1.0, 1.0, delta, 0.0)
            patch(doc, data, children, ground, bounds, clean, "floor_" + key, atlases)
        roots.append(len(doc["nodes"]))
        doc["nodes"].append({"name": "seat_floor_" + key, "children": children})
        for distance in ("NEAR", "STANDARD", "FAR"):
            prefix = distance.lower()
            target_x = x * float(plan[prefix + "Spread"])
            # The centre chair's upholstered mesh is slightly behind the authored eye pivot.
            target_z = float(plan["screenZ"]) + float(plan[prefix + "Depth"]) + (z if key == "CENTER" else 0.0)
            contacts = []
            contact(
                doc, data, contacts, material, ground, rug, target_x, target_z, rx * 1.12, rz * 1.10
            )
            roots.append(len(doc["nodes"]))
            doc["nodes"].append({"name": "seat_floor_" + key + "_" + distance, "children": contacts})
    data.extend(bytes(-len(data) % 4))
    doc["buffers"][0]["byteLength"] = len(data)
