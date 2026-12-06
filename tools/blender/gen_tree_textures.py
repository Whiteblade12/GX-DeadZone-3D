# GX Studio v9 - procedural leaf-card + bark textures for the Blender tree factory (all original, CC0).
# Atlas (2048x2048 RGBA):
#   x 0-256    : broadleaf bark strip (full height)      x 256-512 : palm trunk strip (rings)
#   x 512-2048, y 0-1024 : 3x2 leaf-card tiles (512) -> 0 neem, 1 peepal, 2 banyan / 3 pine, 4 palm frond, 5 bush
#   x 512-2048, y 1024-1536 : 6 impostor tiles 256x512 (filled after the Blender render)
import sys, math, random
import numpy as np
from PIL import Image, ImageDraw, ImageFilter

out = sys.argv[1] if len(sys.argv) > 1 else "tree_atlas_base.png"
A = 2048
img = Image.new("RGBA", (A, A), (0, 0, 0, 0))
rng = random.Random(9)

def noise(w, h, scale, octaves=4, seed=0):
    r = np.random.RandomState(seed); acc = np.zeros((h, w), np.float32); amp = 1.0; tot = 0
    for o in range(octaves):
        s = max(1, int(scale * 2 ** o))
        g = r.rand(s + 1, s + 1).astype(np.float32)
        im = Image.fromarray((g * 255).astype(np.uint8)).resize((w, h), Image.BICUBIC)
        acc += np.asarray(im, np.float32) / 255 * amp; tot += amp; amp *= 0.5
    return acc / tot

# ---------------------------------------------------------------- bark strips
def bark(w, h, base, dark, seed, rings=False):
    n1 = noise(w, h, 6, 5, seed)
    # vertical fissures
    xs = np.linspace(0, 1, w)[None, :]
    fiss = noise(1, h, 3, 3, seed + 1)  # placeholder shape
    stripes = np.zeros((h, w), np.float32)
    r = np.random.RandomState(seed)
    for k in range(int(w / 9)):
        cx = r.rand() * w; wid = 1.5 + r.rand() * 3.5
        wav = noise(1, h, 4, 3, seed + 10 + k)[:, 0] * 18 - 9
        d = np.abs(np.arange(w)[None, :] - (cx + wav[:, None]))
        stripes = np.maximum(stripes, np.clip(1 - d / wid, 0, 1) * (0.5 + 0.5 * r.rand()))
    v = 0.55 + 0.45 * n1 - 0.55 * stripes
    if rings:
        yy = np.arange(h)[:, None]
        ring = (np.sin(yy / h * math.pi * 2 * 34) > 0.82).astype(np.float32)
        v = v - 0.35 * ring * (0.6 + 0.4 * noise(w, h, 8, 2, seed + 3))
    v = np.clip(v, 0, 1)[..., None]
    col = np.array(dark)[None, None, :] * (1 - v) + np.array(base)[None, None, :] * v
    a = np.full((h, w, 1), 255.0)
    return Image.fromarray(np.concatenate([col, a], 2).astype(np.uint8), "RGBA")

img.paste(bark(256, 2048, (122, 108, 92), (48, 40, 33), 3), (0, 0))
img.paste(bark(256, 2048, (140, 122, 98), (70, 58, 44), 5, rings=True), (256, 0))

# ---------------------------------------------------------------- leaf helpers
def leaf_poly(cx, cy, ang, L, W, shape="oval", tail=0.0):
    pts = []
    n = 14
    for i in range(n + 1):
        t = i / n
        if shape == "heart":    # peepal: broad base, long drip tip
            w = W * (math.sin(math.pi * min(1, t * 1.25)) ** 0.8) * (1 - 0.35 * t)
        elif shape == "lance":  # neem leaflet
            w = W * math.sin(math.pi * t) ** 1.1
        elif shape == "needle":
            w = W
        else:                   # oval (banyan / bush)
            w = W * math.sin(math.pi * t) ** 0.7
        pts.append((t * L, w))
    full = pts + [(x, -y) for x, y in reversed(pts)]
    if tail > 0:
        full.insert(len(pts), (L * (1 + tail), 0))
    ca, sa = math.cos(ang), math.sin(ang)
    return [(cx + x * ca - y * sa, cy + x * sa + y * ca) for x, y in full]

def shade(c, k):
    return tuple(int(max(0, min(255, v * k))) for v in c[:3]) + (255,)

def card(tile, kind, seed):
    S = 512
    T = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    d = ImageDraw.Draw(T)
    r = random.Random(seed)
    twig = (78, 62, 44, 255)
    if kind in ("neem", "peepal", "banyan", "bush"):
        base = {"neem": (62, 112, 40), "peepal": (70, 120, 46), "banyan": (48, 92, 36), "bush": (66, 108, 42)}[kind]
        n_twigs = {"neem": 7, "peepal": 5, "banyan": 6, "bush": 9}[kind]
        for tw in range(n_twigs):
            # twig from card bottom-centre region fanning upward
            x0 = S * 0.5 + r.uniform(-60, 60); y0 = S * 0.98
            ang = -math.pi / 2 + r.uniform(-0.95, 0.95)
            Lt = r.uniform(S * 0.45, S * 0.8)
            x1 = x0 + math.cos(ang) * Lt; y1 = y0 + math.sin(ang) * Lt
            d.line([(x0, y0), (x1, y1)], fill=twig, width=4)
            n_leaf = {"neem": 14, "peepal": 6, "banyan": 7, "bush": 12}[kind]
            for k in range(n_leaf):
                t = 0.25 + 0.75 * k / n_leaf
                px = x0 + (x1 - x0) * t; py = y0 + (y1 - y0) * t
                side = 1 if k % 2 == 0 else -1
                la = ang + side * r.uniform(0.6, 1.1)
                if kind == "neem":   L, W, sh, tail = r.uniform(34, 46), r.uniform(6, 8), "lance", 0
                elif kind == "peepal": L, W, sh, tail = r.uniform(62, 82), r.uniform(26, 34), "heart", 0.35
                elif kind == "banyan": L, W, sh, tail = r.uniform(58, 76), r.uniform(22, 28), "oval", 0
                else:                L, W, sh, tail = r.uniform(26, 36), r.uniform(11, 15), "oval", 0
                k2 = r.uniform(0.72, 1.18)
                c = shade(base, k2)
                poly = leaf_poly(px, py, la, L, W, sh, tail)
                d.polygon(poly, fill=c)
                # midrib + light edge
                tip = poly[len(poly) // 4 * 2] if False else (px + math.cos(la) * L, py + math.sin(la) * L)
                d.line([(px, py), tip], fill=shade(base, k2 * 1.35), width=1)
            # terminal leaf
            d.polygon(leaf_poly(x1, y1, ang, 40 if kind != "peepal" else 80, 8 if kind == "neem" else 26,
                                "lance" if kind == "neem" else ("heart" if kind == "peepal" else "oval"), 0.3 if kind == "peepal" else 0),
                      fill=shade(base, 1.1))
    elif kind == "pine":
        base = (44, 82, 46)
        for tw in range(15):
            x0 = S * 0.5 + r.uniform(-60, 60); y0 = S * 0.97
            ang = -math.pi / 2 + r.uniform(-1.0, 1.0)
            Lt = r.uniform(S * 0.5, S * 0.85)
            x1 = x0 + math.cos(ang) * Lt; y1 = y0 + math.sin(ang) * Lt
            d.line([(x0, y0), (x1, y1)], fill=twig, width=3)
            for k in range(160):
                t = r.random() ** 0.8
                px = x0 + (x1 - x0) * t; py = y0 + (y1 - y0) * t
                la = ang + r.choice((-1, 1)) * r.uniform(0.3, 1.0)
                L = r.uniform(30, 48)
                d.line([(px, py), (px + math.cos(la) * L, py + math.sin(la) * L)], fill=shade(base, r.uniform(0.7, 1.3)), width=3)
    elif kind == "palm":
        base = (78, 118, 46)
        # one feather frond along the card's vertical axis (rachis at x=S/2), pinnae both sides
        d.line([(S / 2, S), (S / 2, 6)], fill=(112, 120, 60, 255), width=6)
        for k in range(46):
            t = k / 46
            py = S - t * (S - 10)
            Lp = (S * 0.48) * (math.sin(math.pi * (0.12 + 0.88 * t)) ** 0.6)
            for side in (-1, 1):
                droop = 0.25 + 0.35 * t
                la = (-math.pi / 2) + side * (math.pi / 2 - droop)
                poly = leaf_poly(S / 2, py, la, Lp, 5.5, "lance")
                d.polygon(poly, fill=shade(base, r.uniform(0.75, 1.15)))
    T = T.filter(ImageFilter.SMOOTH)
    # soft inner shading: darker toward card bottom (inside of the crown)
    arr = np.asarray(T).astype(np.float32)
    yy = np.linspace(0.78, 1.08, S)[:, None, None]
    arr[..., :3] *= yy
    # fill transparent texels with the average leaf colour (prevents dark mip halos)
    a = arr[..., 3:4] / 255
    avg = (arr[..., :3] * a).sum((0, 1)) / max(1, a.sum())
    arr[..., :3] = arr[..., :3] * a + avg[None, None, :] * (1 - a)
    return Image.fromarray(np.clip(arr, 0, 255).astype(np.uint8), "RGBA")

kinds = ["neem", "peepal", "banyan", "pine", "palm", "bush"]
for i, k in enumerate(kinds):
    tx = 512 + (i % 3) * 512; ty = (i // 3) * 512
    img.paste(card(i, k, 100 + i), (tx, ty))
img.save(out)
print("saved", out)
