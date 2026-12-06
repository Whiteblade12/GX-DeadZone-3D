#!/usr/bin/env python3
"""
GX DeadZone v6 - "Erangel-like" 4x4 km island generator (runs on the 16 GB Codespace).

Outputs (into OUT/assets/map):
  erangel_h.bin      'GXHM' u32, N u32, cell f32, minH f32, maxH f32, N*N uint16 heights (row-major, z rows)
  erangel_color.jpg  4096x4096 macro colour map (grass/fields/forest/rock/sand/roads/town ground)
  erangel_mini.jpg   1024x1024 minimap
  erangel_layout.json  POIs, buildings, roads, bridges, trees, rocks, vehicles, loot hints

World: x east 0..4000, z south 0..4000 (north = z 0 = top of the minimap). Sea level y = 0.
"""
import json, math, os, sys, time
import numpy as np
from scipy import ndimage
from PIL import Image, ImageDraw, ImageFilter

T0 = time.time()
OUT = sys.argv[1] if len(sys.argv) > 1 else "/workspaces/v6bake/assets"
os.makedirs(OUT + "/map", exist_ok=True)
rng = np.random.default_rng(20261206)

S = 4000.0
N = 1025
CELL = S / (N - 1)
CN = 4096                      # colour map resolution
xs = np.linspace(0, S, N, dtype=np.float32)
X, Z = np.meshgrid(xs, xs)     # X[j,i] = x, Z[j,i] = z

def log(*a):
    print(f"[{time.time()-T0:6.1f}s]", *a, flush=True)

def noise(res, n=N, order=3, seed=None):
    r = np.random.default_rng(seed) if seed is not None else rng
    g = r.random((res + 3, res + 3)).astype(np.float32)
    z = ndimage.zoom(g, (n + (n * 3) / res) / (res + 3), order=order)
    return z[:n, :n]

def fbm(octs, base, n=N, gain=0.5, seed0=0):
    acc = np.zeros((n, n), np.float32); amp = 1.0; tot = 0.0
    for o in range(octs):
        acc += amp * (noise(base * (2 ** o), n, seed=seed0 + o) - 0.5)
        tot += amp; amp *= gain
    return acc / tot

def smoothstep(e0, e1, x):
    t = np.clip((x - e0) / (e1 - e0), 0, 1)
    return t * t * (3 - 2 * t)

# ------------------------------------------------------------------ POIs (Erangel-inspired, scaled to 4 km)
POIS = [
    # name, x, z, radius, kind
    ("Zharki",        560,  560, 120, "village"),
    ("Severny",      1650,  470, 150, "village"),
    ("Stalber",      2620,  430, 110, "hilltop"),
    ("Kameshki",     3420,  560, 110, "village"),
    ("Georgopol",     780, 1050, 260, "city"),
    ("Georgopol Docks", 560, 1330, 130, "containers"),
    ("Rozhok",       1880, 1420, 150, "town"),
    ("School",       2080, 1640, 120, "school"),
    ("Yasnaya Polyana", 2880, 1150, 240, "city"),
    ("Lipovka",      3560, 1780, 160, "town"),
    ("Gatka",         650, 2030, 130, "village"),
    ("Pochinki",     1700, 2180, 240, "city"),
    ("Prison",       3150, 2080, 110, "prison"),
    ("Mylta",        3330, 2600, 180, "town"),
    ("Quarry",       1020, 2620, 120, "quarry"),
    ("Primorsk",      760, 2840, 170, "town"),
    ("Novorepnoye",  2950, 2950, 160, "containers_town"),
    ("Ferry Pier",   1320, 3000, 90,  "village"),
    ("Military Base", 2060, 3560, 300, "military"),
    ("Shelter",      2480, 2380, 80,  "village"),
    ("Mansion",      2350, 1980, 70,  "village"),
]

# ------------------------------------------------------------------ base terrain
log("noise...")
warp_x = fbm(4, 3, seed0=10) * 420
warp_z = fbm(4, 3, seed0=20) * 420
WX, WZ = X + warp_x, Z + warp_z

def ellipse(cx, cz, rx, rz):
    return 1.0 - np.sqrt(((WX - cx) / rx) ** 2 + ((WZ - cz) / rz) ** 2)

main = ellipse(2000, 1660, 1760, 1470)
south = ellipse(2080, 3560, 1180, 330)
land = np.maximum(main, south)
coast_noise = fbm(5, 6, seed0=30) * 0.26 + fbm(3, 18, seed0=31) * 0.05
land = land + coast_noise
# every POI must sit well inland (no tiny islets)
for _n, _px, _pz, _r, _k in POIS:
    _d2 = (WX - _px) ** 2 + (WZ - _pz) ** 2
    land = np.maximum(land, 0.22 * np.exp(-_d2 / ((_r + 260.0) ** 2)) - 0.07 + coast_noise * 0.5)

# guaranteed ocean ring at the map border
edge = np.minimum(np.minimum(WX, S - WX), np.minimum(WZ, S - WZ))
land = np.minimum(land, (edge - 60.0) / 700.0)
edge2 = np.minimum(np.minimum(X, S - X), np.minimum(Z, S - Z))
land = np.minimum(land, (edge2 - 90.0) / 300.0)
# channel between the main island and Sosnovka (military island)
chan_z = 3215 + 45 * np.sin(X / 310.0) + 25 * np.sin(X / 97.0)
chan = np.abs(Z - chan_z)
land = np.where(chan < 70, np.minimum(land, -0.05 - (70 - chan) / 70 * 0.1), land)

low = fbm(5, 4, seed0=40)          # rolling hills
ridge = 1.0 - np.abs(fbm(5, 5, seed0=50) * 2.0)
ridge = ridge ** 3
H = 6 + 34 * (low + 0.5) + 30 * ridge * smoothstep(0.15, 0.6, land)
for (hx, hz, amp, rad) in [(2620, 430, 78, 420), (1250, 1700, 40, 500), (2550, 2700, 46, 520),
                           (3350, 900, 38, 450), (900, 2350, 34, 380), (2350, 3600, 26, 300)]:
    H += amp * np.exp(-(((X - hx) ** 2 + (Z - hz) ** 2) / (rad * rad)))
coastal = smoothstep(0.0, 0.16, land)
H = H * coastal + (land * 60.0) * (1 - coastal)          # beaches slope gently into the sea
H = np.where(land < 0, land * 80.0 - 0.8, H)
H = np.where(chan < 70, np.minimum(H, -4.0 + chan / 70 * 3.0), H)
H = ndimage.gaussian_filter(H, 1.0)
log("base terrain", float(H.min()), float(H.max()))

def h_at(x, z, HH=None):
    HH = H if HH is None else HH
    fx = np.clip(x / CELL, 0, N - 1.001); fz = np.clip(z / CELL, 0, N - 1.001)
    i = int(fx); j = int(fz); tx = fx - i; tz = fz - j
    a = HH[j, i] * (1 - tx) + HH[j, i + 1] * tx
    b = HH[j + 1, i] * (1 - tx) + HH[j + 1, i + 1] * tx
    return float(a * (1 - tz) + b * tz)

# ------------------------------------------------------------------ roads
EDGES = [
    ("Georgopol", "Zharki", 1), ("Georgopol", "Gatka", 0), ("Georgopol", "Rozhok", 0), ("Georgopol", "Severny", 1),
    ("Severny", "Rozhok", 1), ("Severny", "Stalber", 1), ("Stalber", "Kameshki", 1), ("Kameshki", "Yasnaya Polyana", 1),
    ("Yasnaya Polyana", "Rozhok", 0), ("Yasnaya Polyana", "Lipovka", 0), ("Yasnaya Polyana", "Prison", 1),
    ("Rozhok", "School", 0), ("School", "Pochinki", 0), ("School", "Mansion", 1), ("Pochinki", "Gatka", 0),
    ("Pochinki", "Primorsk", 0), ("Pochinki", "Shelter", 1), ("Shelter", "Mylta", 0), ("Prison", "Mylta", 1),
    ("Lipovka", "Mylta", 0), ("Mylta", "Novorepnoye", 0), ("Primorsk", "Quarry", 1), ("Quarry", "Pochinki", 1),
    ("Primorsk", "Ferry Pier", 1), ("Ferry Pier", "Pochinki", 1), ("Georgopol", "Georgopol Docks", 0),
    ("Mansion", "Prison", 1), ("Gatka", "Primorsk", 1),
]
P = {p[0]: p for p in POIS}
BRIDGE_ROUTES = [  # custom routes over the channel (two bridges like Erangel)
    ([(1700, 2180), (1560, 2700), (1440, 3080), (1440, 3360), (1760, 3520), (2060, 3560)], 0),
    ([(2950, 2950), (2870, 3060), (2860, 3360), (2500, 3520), (2060, 3560)], 0),
]

def catmull(pts, step=6.0):
    pts = [pts[0]] + pts + [pts[-1]]
    out = []
    for k in range(1, len(pts) - 2):
        p0, p1, p2, p3 = [np.array(p, np.float64) for p in pts[k - 1:k + 3]]
        seg = np.linalg.norm(p2 - p1); n = max(2, int(seg / step))
        for t in np.linspace(0, 1, n, endpoint=False):
            t2, t3 = t * t, t * t * t
            out.append(0.5 * ((2 * p1) + (-p0 + p2) * t + (2 * p0 - 5 * p1 + 4 * p2 - p3) * t2 + (-p0 + 3 * p1 - 3 * p2 + p3) * t3))
    out.append(np.array(pts[-2], np.float64))
    return np.array(out)

roads = []
rr = np.random.default_rng(7)
for a, b, kind in EDGES:
    A = np.array(P[a][1:3], float); B = np.array(P[b][1:3], float)
    d = B - A; L = np.linalg.norm(d); perp = np.array([-d[1], d[0]]) / L
    m1 = A + d * 0.33 + perp * rr.uniform(-0.12, 0.12) * L
    m2 = A + d * 0.66 + perp * rr.uniform(-0.12, 0.12) * L
    roads.append((catmull([tuple(A), tuple(m1), tuple(m2), tuple(B)]), kind))
for pts, kind in BRIDGE_ROUTES:
    roads.append((catmull(pts), kind))

# town street grids (axis aligned so buildings can stay axis aligned)
TOWN_KINDS = {"city", "town", "village", "containers_town", "hilltop"}
streets = []   # (x0,z0,x1,z1) axis aligned segments
for name, px, pz, r, kind in POIS:
    if kind not in TOWN_KINDS:
        continue
    streets.append((px - r, pz, px + r, pz))
    streets.append((px, pz - r, px, pz + r))
    if kind == "city":
        streets.append((px - r * 0.85, pz - r * 0.5, px + r * 0.85, pz - r * 0.5))
        streets.append((px - r * 0.85, pz + r * 0.5, px + r * 0.85, pz + r * 0.5))
        streets.append((px - r * 0.5, pz - r * 0.85, px - r * 0.5, pz + r * 0.85))
        streets.append((px + r * 0.5, pz - r * 0.85, px + r * 0.5, pz + r * 0.85))
for (x0, z0, x1, z1) in streets:
    L = max(abs(x1 - x0), abs(z1 - z0)); n = max(2, int(L / 6))
    roads.append((np.stack([np.linspace(x0, x1, n), np.linspace(z0, z1, n)], 1), 2))

# ------------------------------------------------------------------ flatten pads (towns / POIs)
log("pads...")
pad_w = np.zeros_like(H); pad_h = np.zeros_like(H)
for name, px, pz, r, kind in POIS:
    target = max(3.0, h_at(px, pz))
    if kind == "hilltop":
        target = h_at(px, pz)
    if kind == "military":
        target = max(4.0, h_at(px, pz))
    d = np.sqrt((X - px) ** 2 + (Z - pz) ** 2)
    w = 1.0 - smoothstep(r * 0.95, r * 1.6, d)
    if kind == "quarry":
        w = 1.0 - smoothstep(r * 0.6, r * 1.1, d)
        target = target - 14.0
    upd = w > pad_w
    pad_h = np.where(upd, target, pad_h)
    pad_w = np.maximum(pad_w, w)
H = H * (1 - pad_w) + pad_h * pad_w
# keep land above water inside pads, but the channel stays open water
H = np.where((pad_w > 0.5) & (H < 1.5) & (chan > 90), 1.5, H)
H = np.where(chan < 70, np.minimum(H, -4.0 + chan / 70 * 3.0), H)
H = np.where((chan >= 70) & (chan < 110), np.minimum(H, -1.0 + (chan - 70) / 40 * 3.0), H)

# ------------------------------------------------------------------ road profiles + terrain blending
log("roads...")
road_data = []
bridges = []
road_mask_main = np.zeros_like(H)
road_prof = np.zeros_like(H)
for pts, kind in roads:
    hs = np.array([h_at(p[0], p[1]) for p in pts])
    water = hs < 0.8
    prof = ndimage.uniform_filter1d(np.maximum(hs, 2.5), size=21, mode="nearest")
    # bridge segments: deck height flat at max of ends
    if kind == 2:
        water[:] = False
    if water.any():
        idx = np.where(water)[0]
        groups = np.split(idx, np.where(np.diff(idx) > 1)[0] + 1)
        for g in groups:
            if len(g) < 2:
                continue
            a = max(0, g[0] - 4); b = min(len(pts) - 1, g[-1] + 4)
            zc = float(np.mean(pts[g][:, 1])); xc = float(np.mean(pts[g][:, 0]))
            in_chan = abs(zc - (3215 + 45 * math.sin(xc / 310.0) + 25 * math.sin(xc / 97.0))) < 160
            if not in_chan:
                water[g] = False          # causeway: terrain gets raised to the road profile
                prof[a:b + 1] = np.maximum(prof[a:b + 1], 2.5)
                continue
            deck = max(prof[a], prof[b], 4.0)
            prof[a:b + 1] = deck
            bridges.append({"x0": float(pts[a][0]), "z0": float(pts[a][1]), "x1": float(pts[b][0]),
                            "z1": float(pts[b][1]), "y": float(deck), "w": 9.0})
    hw = 5.0 if kind == 0 else (3.6 if kind == 1 else 4.2)
    road_data.append({"kind": kind, "w": hw * 2, "pts": [[round(float(p[0]), 1), round(float(p[1]), 1), round(float(y), 2)]
                                                         for p, y in zip(pts[::2], prof[::2])], "water": bool(water.any())})
    # rasterize into the heightmap (coarse: per sample disc)
    for p, y, wtr in zip(pts, prof, water):
        if wtr:
            continue
        i0 = int((p[0] - hw - 12) / CELL); i1 = int((p[0] + hw + 12) / CELL) + 2
        j0 = int((p[1] - hw - 12) / CELL); j1 = int((p[1] + hw + 12) / CELL) + 2
        i0, j0 = max(i0, 0), max(j0, 0); i1, j1 = min(i1, N), min(j1, N)
        sx = X[j0:j1, i0:i1]; sz = Z[j0:j1, i0:i1]
        d = np.sqrt((sx - p[0]) ** 2 + (sz - p[1]) ** 2)
        w = 1.0 - smoothstep(hw, hw + 12, d)
        cur = road_mask_main[j0:j1, i0:i1]
        upd = w > cur
        road_prof[j0:j1, i0:i1] = np.where(upd, y, road_prof[j0:j1, i0:i1])
        road_mask_main[j0:j1, i0:i1] = np.maximum(cur, w)
H = H * (1 - road_mask_main) + road_prof * road_mask_main
log("bridges:", len(bridges))

# ------------------------------------------------------------------ buildings
log("buildings...")
def road_dist_fn():
    allp = np.concatenate([p for p, k in roads], 0)
    from scipy.spatial import cKDTree
    return cKDTree(allp), allp
road_tree, _ = road_dist_fn()

buildings = []   # [type, x, z, rot(0..3), baseY, w, d, variant]
occupied = []    # (x0,z0,x1,z1)
def free(x0, z0, x1, z1):
    for o in occupied:
        if x0 < o[2] and x1 > o[0] and z0 < o[3] and z1 > o[1]:
            return False
    return True

FOOT = {0: (10.5, 9.0), 1: (8.5, 7.5), 2: (6.5, 5.5), 3: (18, 12), 4: (12, 10), 5: (40, 22), 6: (12.5, 2.6),
        7: (26, 16), 8: (3.6, 3.6), 9: (20, 8), 11: (34, 24)}

def place(t, x, z, rot, variant=0, pad=1.5, check_road=True):
    w, d = FOOT[t]
    if rot % 2 == 1:
        w, d = d, w
    x0, z0, x1, z1 = x - w / 2 - pad, z - d / 2 - pad, x + w / 2 + pad, z + d / 2 + pad
    if x0 < 40 or z0 < 40 or x1 > S - 40 or z1 > S - 40:
        return False
    if not free(x0, z0, x1, z1):
        return False
    if check_road:
        near = road_tree.query_ball_point([x, z], r=max(w, d) * 0.5 + 4.0)
        if near:
            return False
    corners = [h_at(x0, z0), h_at(x1, z0), h_at(x0, z1), h_at(x1, z1), h_at(x, z)]
    if min(corners) < 1.0 or max(corners) - min(corners) > 3.5:
        return False
    occupied.append((x0, z0, x1, z1))
    buildings.append([t, round(x, 2), round(z, 2), rot, 0.0, w, d, variant])
    return True

br = np.random.default_rng(99)
for name, px, pz, r, kind in POIS:
    if kind in ("city", "town", "village", "containers_town", "hilltop"):
        spacing = 21.0 if kind == "city" else 24.0
        segs = [s for s in streets if (abs((s[0] + s[2]) / 2 - px) < r + 1 and abs((s[1] + s[3]) / 2 - pz) < r + 1)]
        for (x0, z0, x1, z1) in segs:
            horiz = abs(z1 - z0) < 1
            L = abs(x1 - x0) if horiz else abs(z1 - z0)
            n = int(L / spacing)
            for k in range(n):
                t0 = (k + 0.5) / n
                cx = x0 + (x1 - x0) * t0 + br.uniform(-3, 3); cz = z0 + (z1 - z0) * t0 + br.uniform(-3, 3)
                for side in (-1, 1):
                    roll = br.random()
                    if kind == "city":
                        t = 4 if roll < 0.18 else (0 if roll < 0.62 else (1 if roll < 0.82 else (3 if roll < 0.9 else 2)))
                    elif kind == "village" or kind == "hilltop":
                        t = 2 if roll < 0.35 else (1 if roll < 0.65 else 0)
                    else:
                        t = 0 if roll < 0.45 else (1 if roll < 0.7 else (2 if roll < 0.85 else 4))
                    off = 16.0 if t in (0, 1, 2) else (19.0 if t == 4 else 22.0)
                    if horiz:
                        bx, bz, rot = cx + br.uniform(-2, 2), cz + side * off, (0 if side < 0 else 2)
                    else:
                        bx, bz, rot = cx + side * off, cz + br.uniform(-2, 2), (1 if side < 0 else 3)
                    if br.random() < (0.12 if kind == "city" else 0.25):
                        continue
                    place(t, bx, bz, rot, variant=int(br.integers(0, 4)))
        if kind == "containers_town":
            for k in range(14):
                place(6, px + br.uniform(-r, r) * 0.6, pz + r * 0.75 + br.uniform(-30, 30), int(br.integers(0, 2)), int(br.integers(0, 4)), pad=1.0)
    elif kind == "containers":
        for gx in range(-3, 4):
            for gz in range(-3, 4):
                if br.random() < 0.72:
                    place(6, px + gx * 15 + br.uniform(-1, 1), pz + gz * 7.5, 0, int(br.integers(0, 4)), pad=0.6, check_road=False)
        place(3, px - r * 0.75, pz - r * 0.6, 0); place(3, px + r * 0.7, pz - r * 0.65, 1)
        place(8, px - r, pz - r, 0, check_road=False); place(8, px + r, pz + r * 0.8, 0, check_road=False)
    elif kind == "school":
        place(5, px, pz, 0, check_road=False)
        for dx, dz in ((-70, -45), (70, -45), (-70, 50), (70, 50)):
            place(4, px + dx, pz + dz, 0 if dz < 0 else 2)
    elif kind == "military":
        # perimeter + hangars + barracks + towers
        for gx in (-150, -90, -30):
            place(7, px + gx, pz - 70, 0, check_road=False)
        for k, gx in enumerate((40, 90, 140)):
            place(9, px + gx, pz - 80, 0, check_road=False)
            place(9, px + gx, pz - 40, 0, check_road=False)
        for gx in (-120, -60, 0, 60, 120):
            place(4, px + gx, pz + 45, 2, check_road=False)
        place(3, px - 160, pz + 50, 1, check_road=False); place(3, px + 175, pz + 40, 1, check_road=False)
        for cx_, cz_ in ((-235, -150), (235, -150), (-235, 140), (235, 140), (0, -150)):
            place(8, px + cx_, pz + cz_, 0, check_road=False)
    elif kind == "prison":
        place(11, px, pz, 0, check_road=False)
        for cx_, cz_ in ((-26, -20), (26, -20), (-26, 20), (26, 20)):
            place(8, px + cx_, pz + cz_, 0, pad=0.2, check_road=False)
    elif kind == "quarry":
        for k in range(4):
            place(2, px + br.uniform(-r, r), pz + br.uniform(-r, r) * 0.6, int(br.integers(0, 4)))
        place(3, px + r * 0.9, pz - r * 0.8, 0)

# scattered farmhouses across the countryside
far = 0
for k in range(900):
    x, z = br.uniform(150, S - 150), br.uniform(150, S - 150)
    if min((x - p[1]) ** 2 + (z - p[2]) ** 2 for p in POIS) < 330 ** 2:
        continue
    if h_at(x, z) < 3:
        continue
    t = 0 if br.random() < 0.5 else (1 if br.random() < 0.6 else 2)
    if place(t, x, z, int(br.integers(0, 4)), int(br.integers(0, 4))):
        far += 1
        if br.random() < 0.6:
            place(2, x + br.uniform(14, 20) * (1 if br.random() < 0.5 else -1), z + br.uniform(-6, 6), int(br.integers(0, 4)))
    if far > 70:
        break
log("buildings placed:", len(buildings))

# flatten building footprints exactly
for b in buildings:
    t, x, z, rot, _, w, d, var = b
    hb = max(1.2, np.mean([h_at(x - w / 2, z - d / 2), h_at(x + w / 2, z - d / 2), h_at(x - w / 2, z + d / 2),
                           h_at(x + w / 2, z + d / 2), h_at(x, z)]))
    b[4] = round(float(hb), 3)
    i0 = int((x - w / 2 - 10) / CELL); i1 = int((x + w / 2 + 10) / CELL) + 2
    j0 = int((z - d / 2 - 10) / CELL); j1 = int((z + d / 2 + 10) / CELL) + 2
    i0, j0, i1, j1 = max(i0, 0), max(j0, 0), min(i1, N), min(j1, N)
    sx = X[j0:j1, i0:i1]; sz = Z[j0:j1, i0:i1]
    dx = np.maximum(np.abs(sx - x) - w / 2, 0); dz = np.maximum(np.abs(sz - z) - d / 2, 0)
    dd = np.sqrt(dx * dx + dz * dz)
    wgt = 1.0 - smoothstep(0.5, 9.0, dd)
    H[j0:j1, i0:i1] = H[j0:j1, i0:i1] * (1 - wgt) + (hb - 0.06) * wgt

# military perimeter wall segments (separate list, java builds them)
walls = []
mp = P["Military Base"]
mx, mz = mp[1], mp[2]
for (ax, az, bx, bz) in ((-250, -165, 250, -165), (250, -165, 250, 160), (250, 160, 30, 160), (-30, 160, -250, 160), (-250, 160, -250, -165)):
    walls.append([mx + ax, mz + az, mx + bx, mz + bz, round(h_at(mx, mz), 2), 3.2])
pp = P["Prison"]
for (ax, az, bx, bz) in ((-30, -24, 30, -24), (30, -24, 30, 24), (30, 24, 5, 24), (-5, 24, -30, 24), (-30, 24, -30, -24)):
    walls.append([pp[1] + ax, pp[2] + az, pp[1] + bx, pp[2] + bz, round(h_at(pp[1], pp[2]), 2), 5.0])

# ------------------------------------------------------------------ vegetation, rocks, vehicles
log("vegetation...")
slope_x = ndimage.sobel(H, 1) / (8 * CELL); slope_z = ndimage.sobel(H, 0) / (8 * CELL)
slope = np.sqrt(slope_x ** 2 + slope_z ** 2)
forest = fbm(5, 5, seed0=70) + 0.12 * fbm(3, 24, seed0=71)
dist_bld = np.ones_like(H)
for b in buildings:
    t, x, z, rot, hb, w, d, var = b
    i0 = int((x - w / 2 - 6) / CELL); i1 = int((x + w / 2 + 6) / CELL) + 2
    j0 = int((z - d / 2 - 6) / CELL); j1 = int((z + d / 2 + 6) / CELL) + 2
    dist_bld[max(j0, 0):min(j1, N), max(i0, 0):min(i1, N)] = 0
town_mask = np.zeros_like(H)
for name, px, pz, r, kind in POIS:
    town_mask = np.maximum(town_mask, 1.0 - smoothstep(r * 0.7, r * 1.05, np.sqrt((X - px) ** 2 + (Z - pz) ** 2)))

trees = []
cand = rng.random((N, N)) < 0.07
ok = cand & (H > 2.2) & (slope < 0.55) & (road_mask_main < 0.05) & (dist_bld > 0.5)
dens = np.clip((forest + 0.11) * 5.0, 0, 1) * (1 - town_mask * 0.92)
ok &= rng.random((N, N)) < dens
jj, ii = np.where(ok)
for j, i in zip(jj, ii):
    x = i * CELL + rng.uniform(-1.8, 1.8); z = j * CELL + rng.uniform(-1.8, 1.8)
    kind = 1 if forest[j, i] > 0.03 else (0 if H[j, i] < 6 else int(rng.integers(0, 2)))
    trees.append([round(x, 1), round(z, 1), kind, round(float(rng.uniform(0.8, 1.35)), 2)])
# sparse lone trees in fields
lone = (rng.random((N, N)) < 0.0012) & (H > 2.5) & (slope < 0.5) & (road_mask_main < 0.05) & (dist_bld > 0.5)
for j, i in zip(*np.where(lone)):
    trees.append([round(i * CELL, 1), round(j * CELL, 1), int(rng.integers(0, 2)), round(float(rng.uniform(0.9, 1.4)), 2)])
log("trees:", len(trees))

rocks = []
rk = (rng.random((N, N)) < 0.0035) & (H > 1.0) & (road_mask_main < 0.05) & (dist_bld > 0.5)
rk |= (rng.random((N, N)) < 0.03) & (slope > 0.45) & (H > 2) & (road_mask_main < 0.05) & (dist_bld > 0.5)
for j, i in zip(*np.where(rk)):
    rocks.append([round(i * CELL + rng.uniform(-1, 1), 1), round(j * CELL + rng.uniform(-1, 1), 1), round(float(rng.uniform(0.7, 2.2)), 2)])
log("rocks:", len(rocks))

vehicles = []
main_roads = [r for r in road_data if r["kind"] == 0 and not r["water"]]
for k in range(34):
    rd = main_roads[int(rng.integers(0, len(main_roads)))]
    pts = rd["pts"]
    q = int(rng.integers(2, len(pts) - 2))
    a, b = pts[q], pts[q + 1]
    yaw = math.atan2(b[0] - a[0], b[1] - a[1])
    nx, nz = math.cos(yaw), -math.sin(yaw)
    vehicles.append([round(a[0] + nx * 7.5, 1), round(a[1] + nz * 7.5, 1), round(yaw, 3), int(rng.integers(0, 2))])

# ------------------------------------------------------------------ export height
H = H.astype(np.float32)
minH, maxH = float(H.min()), float(H.max())
q = np.round((H - minH) / (maxH - minH) * 65535).astype(np.uint16)
with open(OUT + "/map/erangel_h.bin", "wb") as f:
    f.write(np.array([0x4D485847, N], np.uint32).tobytes())
    f.write(np.array([CELL, minH, maxH], np.float32).tobytes())
    f.write(q.tobytes())
log("height exported", minH, maxH)

# ------------------------------------------------------------------ colour map 4096^2
log("colour map...")
up = CN / N
Hc = ndimage.zoom(H, up, order=1)[:CN, :CN]
Sc = ndimage.zoom(slope.astype(np.float32), up, order=1)[:CN, :CN]
Fc = ndimage.zoom(forest.astype(np.float32), up, order=1)[:CN, :CN]
Tc = ndimage.zoom(town_mask.astype(np.float32), up, order=1)[:CN, :CN]

def cnoise(res, seed):
    return noise(res, CN, seed=seed)

n1 = cnoise(48, 101); n2 = cnoise(260, 102); n3 = cnoise(900, 103); fld = cnoise(14, 104); n4 = cnoise(2048, 105)
grassA = np.array([0.36, 0.50, 0.20]); grassB = np.array([0.50, 0.58, 0.26]); grassC = np.array([0.30, 0.42, 0.17])
dry = np.array([0.66, 0.62, 0.36]); dirt = np.array([0.47, 0.39, 0.28]); rock = np.array([0.50, 0.49, 0.46])
sand = np.array([0.84, 0.77, 0.58]); wet = np.array([0.60, 0.55, 0.42]); forestC = np.array([0.20, 0.31, 0.13])
townG = np.array([0.52, 0.49, 0.43])
img = np.zeros((CN, CN, 3), np.float32)
t = n1[..., None]
img[:] = grassA * (1 - t) + grassB * t
img = img * (1 - (n2[..., None] * 0.35)) + grassC * (n2[..., None] * 0.35)
# patchwork farm fields (Erangel's yellow/green squares)
gx = (np.arange(CN) * S / CN)
FX, FZ = np.meshgrid(gx, gx)
cellf = ((FX // 140).astype(np.int32) * 73856093 ^ (FZ // 110).astype(np.int32) * 19349663) & 1023
fieldsel = (cellf % 5 == 0) & (fld > 0.52) & (Sc < 0.25) & (Tc < 0.2)
img[fieldsel] = img[fieldsel] * 0.35 + dry * 0.65
fieldsel2 = (cellf % 7 == 1) & (fld > 0.45) & (Sc < 0.25) & (Tc < 0.2)
stripe = (np.sin(FX * 0.9 + FZ * 0.05) > 0)[..., None]
img[fieldsel2] = (img * 0.5 + (np.where(stripe, grassB * 1.08, grassC * 1.1)) * 0.5)[fieldsel2]
fw = np.clip((Fc + 0.09) * 6, 0, 1)[..., None] * (1 - Tc[..., None])
img = img * (1 - fw * 0.8) + forestC * (fw * 0.8)
rw = np.clip((Sc - 0.38) * 3.5, 0, 1)[..., None]
img = img * (1 - rw) + rock * rw
img = img * (1 - Tc[..., None] * 0.55) + (townG * 0.6 + dirt * 0.4) * (Tc[..., None] * 0.55)
sw = (1 - smoothstep(1.2, 2.8, Hc))[..., None]
img = img * (1 - sw) + sand * sw
ww = (1 - smoothstep(-0.6, 0.6, Hc))[..., None]
img = img * (1 - ww) + wet * ww
img *= (0.9 + 0.2 * n3[..., None]) * (0.94 + 0.12 * n4[..., None])
# subtle slope shading baked in (ambient occlusion-ish for valleys)
img *= (0.95 + 0.08 * np.clip(Hc / 40.0, 0, 1))[..., None]

# roads painted on top (antialiased with PIL at 4096)
im = Image.fromarray((np.clip(img, 0, 1) * 255).astype(np.uint8))
dr = ImageDraw.Draw(im, "RGBA")
sc = CN / S
for kind in (1, 2, 0):
    for rdd in road_data:
        if rdd["kind"] != kind:
            continue
        pts = [(p[0] * sc, p[1] * sc) for p in rdd["pts"]]
        w = rdd["w"] * sc
        if kind == 0:
            dr.line(pts, fill=(96, 92, 84, 255), width=int(w + 6 * sc), joint="curve")
            dr.line(pts, fill=(58, 58, 60, 255), width=int(w), joint="curve")
        elif kind == 2:
            dr.line(pts, fill=(84, 80, 72, 255), width=int(w + 4 * sc), joint="curve")
            dr.line(pts, fill=(70, 68, 66, 255), width=int(w), joint="curve")
        else:
            dr.line(pts, fill=(122, 98, 70, 255), width=int(w), joint="curve")
for rdd in road_data:
    if rdd["kind"] == 0:
        pts = [(p[0] * sc, p[1] * sc) for p in rdd["pts"]]
        for k in range(0, len(pts) - 1, 2):
            dr.line([pts[k], pts[k + 1]], fill=(222, 210, 150, 230), width=max(1, int(0.35 * sc * 2)))
# building pads / concrete
for b in buildings:
    t_, x, z, rot, hb, w, d, var = b
    m = 2.5
    dr.rectangle([(x - w / 2 - m) * sc, (z - d / 2 - m) * sc, (x + w / 2 + m) * sc, (z + d / 2 + m) * sc], fill=(112, 106, 96, 200))
for wl in walls:
    dr.line([(wl[0] * sc, wl[1] * sc), (wl[2] * sc, wl[3] * sc)], fill=(100, 100, 96, 255), width=int(3 * sc))
im = im.filter(ImageFilter.GaussianBlur(0.45))
im.save(OUT + "/map/erangel_color.jpg", quality=97, subsampling=0)
log("colour map saved", os.path.getsize(OUT + "/map/erangel_color.jpg"))

# minimap: colour map + water
mini = im.resize((1024, 1024), Image.LANCZOS)
Hm = ndimage.zoom(H, 1024 / N, order=1)[:1024, :1024]
ma = np.array(mini).astype(np.float32)
water = (Hm < 0.0)[..., None]
deep = np.clip(-Hm / 12.0, 0, 1)[..., None]
wc = np.array([70, 140, 170]) * (1 - deep) + np.array([30, 80, 120]) * deep
ma = np.where(water, wc, ma)
mi = Image.fromarray(ma.astype(np.uint8))
md = ImageDraw.Draw(mi, "RGBA")
for b in buildings:
    t_, x, z, rot, hb, w, d, var = b
    s2 = 1024 / S
    md.rectangle([(x - w / 2) * s2, (z - d / 2) * s2, (x + w / 2) * s2, (z + d / 2) * s2], fill=(180, 170, 160, 255), outline=(70, 60, 55, 255))
mi.save(OUT + "/map/erangel_mini.jpg", quality=90)

layout = {
    "size": S, "N": N, "cell": CELL, "sea": 0.0,
    "pois": [{"name": p[0], "x": p[1], "z": p[2], "r": p[3], "kind": p[4], "y": round(h_at(p[1], p[2]), 2)} for p in POIS],
    "buildings": buildings,
    "walls": walls,
    "roads": [{"kind": r["kind"], "w": r["w"], "pts": [[p[0], p[1]] for p in r["pts"][::2]]} for r in road_data],
    "bridges": bridges,
    "trees": trees,
    "rocks": rocks,
    "vehicles": vehicles,
}
with open(OUT + "/map/erangel_layout.json", "w") as f:
    json.dump(layout, f, separators=(",", ":"))
log("layout saved", os.path.getsize(OUT + "/map/erangel_layout.json"), "buildings", len(buildings), "trees", len(trees),
    "rocks", len(rocks), "bridges", len(bridges))
print("ERANGEL_DONE")
