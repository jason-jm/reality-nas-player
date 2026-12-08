"""Make a small, edge-matched correction from the original baked floor and its clean neighbour.
Requires basisu 2.50+, Pillow and NumPy on the bake machine. The app only reads the resulting GLB."""

from copy import deepcopy
from io import BytesIO
from pathlib import Path
import os
import subprocess
import tempfile

import numpy as np
from PIL import Image


class FloorAtlases:
    def __init__(self):
        self.rgb = {}
        self.sampler = None

    def decoded(self, doc, data, material):
        if material not in self.rgb:
            texture = doc["materials"][material]["pbrMetallicRoughness"]["baseColorTexture"]["index"]
            image = doc["textures"][texture]["extensions"]["KHR_texture_basisu"]["source"]
            view = doc["bufferViews"][doc["images"][image]["bufferView"]]
            start = view.get("byteOffset", 0)
            with tempfile.TemporaryDirectory() as folder:
                src, dst = Path(folder) / "floor.ktx2", Path(folder) / "floor.dds"
                src.write_bytes(data[start : start + view["byteLength"]])
                subprocess.run(
                    [
                        os.environ.get("BASISU", "basisu"),
                        "-export_dds",
                        "RGBA32",
                        "-file",
                        str(src),
                        "-output_file",
                        str(dst),
                    ],
                    check=True,
                    stdout=subprocess.DEVNULL,
                )
                with Image.open(dst) as image:
                    self.rgb[material] = np.asarray(image.convert("RGB"))
        return self.rgb[material]

    def material(self, doc, data, material, old_uv, clean_uv, weight, name):
        rgb = self.decoded(doc, data, material)

        def sample(uv):
            h, w = rgb.shape[:2]
            uv = np.clip(uv * np.array([w, h]) - 0.5, [0, 0], [w - 1.001, h - 1.001])
            lo = uv.astype(np.int32)
            u, v = lo[:, :, 0], lo[:, :, 1]
            s, t = np.moveaxis((uv - lo)[:, :, :, None], 2, 0)
            return (1 - t) * ((1 - s) * rgb[v, u] + s * rgb[v, u + 1]) + t * (
                (1 - s) * rgb[v + 1, u] + s * rgb[v + 1, u + 1]
            )

        old, clean = sample(old_uv) / 255.0, sample(clean_uv) / 255.0
        rgb_out = 255.0 * ((1 - weight) * old**2.2 + weight * clean**2.2) ** (1 / 2.2)
        image = Image.fromarray(np.clip(rgb_out + 0.5, 0, 255).astype(np.uint8))
        png, jpg = BytesIO(), BytesIO()
        image.save(png, format="PNG", optimize=True)
        image.save(jpg, format="JPEG", quality=96, subsampling=0)
        blob, mime = min(
            [(png.getvalue(), "image/png"), (jpg.getvalue(), "image/jpeg")],
            key=lambda pair: len(pair[0]),
        )
        data.extend(bytes(-len(data) % 4))
        view = len(doc["bufferViews"])
        doc["bufferViews"].append({"buffer": 0, "byteOffset": len(data), "byteLength": len(blob)})
        data.extend(blob)
        idx = len(doc["images"])
        doc["images"].append({"name": name, "bufferView": view, "mimeType": mime})
        if self.sampler is None:
            self.sampler = len(doc["samplers"])
            doc["samplers"].append(
                {"magFilter": 9729, "minFilter": 9729, "wrapS": 33071, "wrapT": 33071}
            )
        tex = len(doc["textures"])
        doc["textures"].append({"sampler": self.sampler, "source": idx})
        mat = deepcopy(doc["materials"][material])
        mat["name"] += "_" + name
        mat["pbrMetallicRoughness"]["baseColorTexture"] = {"index": tex}
        idx = len(doc["materials"])
        doc["materials"].append(mat)
        return idx


def texture_coordinates(rect, positions, old_tex, clean_tex):
    x0, z0, x1, z1 = rect
    w, h = [max(32, round(length * 235)) for length in (x1 - x0, z1 - z0)]
    planar = np.asarray([((x - x0) / (x1 - x0), (z - z0) / (z1 - z0)) for x, y, z in positions])
    ras = planar * [w, h] - 0.5
    a = np.zeros((h, w, 2), dtype=np.float32)
    b = np.zeros_like(a)
    old, clean = np.asarray(old_tex), np.asarray(clean_tex)
    for i in range(0, len(ras), 3):
        p, q, r = ras[i : i + 3]
        min_x, min_y = np.maximum([0, 0], np.ceil(np.min(ras[i : i + 3], axis=0) - 0.001)).astype(int)
        max_x, max_y = np.minimum(
            [w - 1, h - 1], np.floor(np.max(ras[i : i + 3], axis=0) + 0.001)
        ).astype(int)
        if max_x < min_x or max_y < min_y:
            continue
        xx, yy = np.meshgrid(np.arange(min_x, max_x + 1) - p[0], np.arange(min_y, max_y + 1) - p[1])
        d = q - p
        e = r - p
        det = d[0] * e[1] - d[1] * e[0]
        if abs(det) < 1e-10:
            continue
        v = (xx * e[1] - yy * e[0]) / det
        u = (yy * d[0] - xx * d[1]) / det
        mask = (v >= -0.00001) & (u >= -0.00001) & (u + v <= 1.00001)
        bary = np.stack([1 - v - u, v, u], axis=-1)
        for output, tex in ((a, old), (b, clean)):
            tile = output[min_y : max_y + 1, min_x : max_x + 1]
            tile[mask] = bary[mask] @ tex[i : i + 3]
    yy, xx = np.mgrid[0:h, 0:w]
    edge = np.minimum(np.minimum(xx, w - 1 - xx), np.minimum(yy, h - 1 - yy))
    t = np.clip(edge / (235 * 0.28), 0, 1)
    weight = (t * t * (3 - 2 * t))[:, :, None]
    return planar.tolist(), a, b, weight
