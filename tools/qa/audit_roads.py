"""Road / bridge audit for the Bharat map: reproduces what the game builds (RoadMeshes ribbons skip
terrain < 0.75 m, BigMap bridge decks) and reports dead ends, uncovered water gaps, bad bridges."""
import json, sys, math, numpy as np
from PIL import Image, ImageDraw
A = sys.argv[1] if len(sys.argv) > 1 else "assets/map"
OUT = sys.argv[2] if len(sys.argv) > 2 else "/home/user/qa/roads_audit.png"
L = json.load(open(A + "/bharat_layout.json"))
raw = open(A + "/bharat_h.bin", "rb").read()
hdr = np.frombuffer(raw[:8], np.uint32); N = int(hdr[1]); CELL, mn, mx = np.frombuffer(raw[8:20], np.float32)
H = np.frombuffer(raw[20:20 + N * N * 2], np.uint16).reshape(N, N).astype(np.float32) / 65535 * (mx - mn) + mn
def h(x, z):
    fx, fz = x / CELL, z / CELL
    if fx < 0 or fz < 0 or fx >= N - 1 or fz >= N - 1: return -12.0
    i, j = int(fx), int(fz); tx, tz = fx - i, fz - j
    a = H[j, i] + (H[j, i + 1] - H[j, i]) * tx; b = H[j + 1, i] + (H[j + 1, i + 1] - H[j + 1, i]) * tx
    return a + (b - a) * tz
roads = [(r["kind"], np.array([[p[0], p[1]] for p in r["pts"]], float)) for r in L["roads"]]
BR = L["bridges"]
def hw_of(k): return 4.6 if k == 0 else (3.3 if k == 1 else 3.8)
def seg_dist(e, q):
    a = q[:-1]; b = q[1:]; ab = b - a
    t = np.clip(((e - a) * ab).sum(1) / ((ab * ab).sum(1) + 1e-9), 0, 1)
    pr = a + ab * t[:, None]; d = np.hypot(*(pr - e).T); k = int(d.argmin()); return d[k], pr[k]
def deck_rects(b):
    """Return list of oriented deck quads (cx,cz,dirx,dirz,halfLen,halfW,y) as the game builds them."""
    if "pts" in b:   # v10.1 oriented multi-segment deck
        out = []
        P = b["pts"]
        for i in range(len(P) - 1):
            ax, az, ay = P[i]; bx, bz, by = P[i + 1]
            L_ = math.hypot(bx - ax, bz - az) or 1e-3
            out.append(((ax + bx) / 2, (az + bz) / 2, (bx - ax) / L_, (bz - az) / L_, L_ / 2 + 0.3, b["w"] / 2, (ay + by) / 2))
        return out
    x0, z0, x1, z1, y, w = b["x0"], b["z0"], b["x1"], b["z1"], b["y"], b["w"]
    ns = abs(z1 - z0) >= abs(x1 - x0)
    if ns:
        xa, xb = min(x0, x1) - w / 2, max(x0, x1) + w / 2; za, zb = min(z0, z1) - 6, max(z0, z1) + 6
    else:
        xa, xb = min(x0, x1) - 6, max(x0, x1) + 6; za, zb = min(z0, z1) - w / 2, max(z0, z1) + w / 2
    return [((xa + xb) / 2, (za + zb) / 2, 0.0, 1.0, (zb - za) / 2, (xb - xa) / 2, y)]
RECTS = [deck_rects(b) for b in BR]
def on_deck(x, z):
    for bi, rs in enumerate(RECTS):
        for (cx, cz, dx, dz, hl, hw_, y) in rs:
            u = (x - cx) * dx + (z - cz) * dz; v = -(x - cx) * dz + (z - cz) * dx
            if abs(u) <= hl and abs(v) <= hw_: return bi
    return -1
issues = {"dead_end": [], "water_gap": [], "bridge_bloat": [], "bridge_dry": [], "bridge_step": [], "bridge_dupe": []}
# 1. dead ends
for ri, (k, p) in enumerate(roads):
    for end in (0, -1):
        e = p[end]; best = 1e9
        for rj, (k2, q) in enumerate(roads):
            if rj == ri: continue
            d, _ = seg_dist(e, q); best = min(best, d - hw_of(k2))
        # also loop closure (ring road)
        if np.hypot(*(p[0] - p[-1])) < 3: best = 0
        if best > 0.5:
            issues["dead_end"].append((ri, k, float(e[0]), float(e[1]), round(float(best), 1)))
# 2. water gaps (ribbon skipped and no deck under it)
for ri, (k, p) in enumerate(roads):
    run = []
    for i in range(len(p) - 1):
        a, b = p[i], p[i + 1]; n = max(1, int(np.hypot(*(b - a)) / 3))
        for t in np.arange(n) / n:
            q = a + (b - a) * t
            if h(*q) <= 0.75 and on_deck(*q) < 0: run.append(q)
            elif run:
                issues["water_gap"].append((ri, k, float(run[0][0]), float(run[0][1]), len(run) * 3)); run = []
    if run: issues["water_gap"].append((ri, k, float(run[0][0]), float(run[0][1]), len(run) * 3))
# 3. bridge checks
for bi, (b, rs) in enumerate(zip(BR, RECTS)):
    area = sum(4 * r[4] * r[5] for r in rs)
    length = sum(2 * r[4] for r in rs); ideal = length * b["w"]
    if area > ideal * 1.6 + 40: issues["bridge_bloat"].append((bi, round(area), round(ideal)))
    if "pts" in b:
        P = np.array(b["pts"]); wet = 0; steps = []
        for i in range(len(P) - 1):
            for f in np.linspace(0, 1, 4, endpoint=False):
                x, z, y = P[i] + (P[i + 1] - P[i]) * f
                g = h(x, z)
                if g < 0.9: wet += 1
                if g > y + 0.05: steps.append(("buried", round(float(g - y), 2)))
        for e in (P[0], P[-1]):
            g = h(e[0], e[1])
            if g >= 1.2 and abs(g - e[2]) > 0.05: steps.append(("end_step", round(float(g - e[2]), 2)))
        cs_ = np.concatenate([[0], np.cumsum(np.hypot(*np.diff(P[:, :2], axis=0).T))])
        gmax = 0.0
        for i in range(len(P)):
            j = int(np.searchsorted(cs_, cs_[i] + 6.0))
            if j < len(P): gmax = max(gmax, abs(P[j, 2] - P[i, 2]) / max(1e-3, cs_[j] - cs_[i]))
        if gmax > 0.45: steps.append(("steep", round(float(gmax), 2)))
    else:
        wet = 0; steps = []
        for (cx, cz, dx, dz, hl, hw_, y) in rs:
            for u in np.linspace(-hl, hl, max(3, int(hl))):
                x, z = cx + dx * u, cz + dz * u
                if h(x, z) < 0.3: wet += 1
                if h(x, z) > y + 0.35: steps.append(("buried", round(h(x, z) - y, 1)))
    if wet == 0: issues["bridge_dry"].append((bi,))
    if steps: issues["bridge_step"].append((bi, steps[:3]))
# 4. buildings / landmarks on roads
issues["building_on_road"] = []
dense = []
for k, p in roads:
    for i in range(len(p) - 1):
        a, b_ = p[i], p[i + 1]; n = max(1, int(np.hypot(*(b_ - a)) / 1.5))
        for t in np.arange(n) / n: dense.append((*(a + (b_ - a) * t), hw_of(k)))
dense = np.array(dense)
for bi_, bd in enumerate(L["buildings"]):
    x, z, w_, d_ = bd[1], bd[2], bd[5], bd[6]
    if bd[3] % 2 == 1: w_, d_ = d_, w_
    dx = np.maximum(np.abs(dense[:, 0] - x) - w_ / 2, 0); dz = np.maximum(np.abs(dense[:, 1] - z) - d_ / 2, 0)
    if (np.hypot(dx, dz) < dense[:, 2] * 0.8).any(): issues["building_on_road"].append((bi_, x, z))
for i in range(len(BR)):
    for j in range(i + 1, len(BR)):
        ci = np.mean([[r[0], r[1]] for r in RECTS[i]], 0); cj = np.mean([[r[0], r[1]] for r in RECTS[j]], 0)
        if np.hypot(*(ci - cj)) < 12: issues["bridge_dupe"].append((i, j))
for k, v in issues.items():
    print(f"{k}: {len(v)}")
    for x in v[:12]: print("   ", x)
# render
S = 2000; sc = 2
img = Image.new("RGB", (S // sc, S // sc), (30, 60, 30)); px = img.load()
Hs = H[::1, ::1]
im = np.zeros((N, N, 3), np.uint8)
im[...] = np.where((H < 0.0)[..., None], np.array([30, 70, 160], np.uint8), np.array([70, 110, 60], np.uint8))
im[(H >= 0) & (H < 0.75)] = (80, 140, 200)
img = Image.fromarray(im).resize((S // sc, S // sc), Image.NEAREST); dr = ImageDraw.Draw(img)
for k, p in roads:
    dr.line([tuple(q / sc) for q in p], fill=(250, 200, 60) if k == 0 else ((230, 230, 230) if k == 1 else (170, 170, 170)), width=2 if k == 0 else 1)
for rs in RECTS:
    for (cx, cz, dx, dz, hl, hw_, y) in rs:
        c = [(cx + dx * hl * a - dz * hw_ * b_, cz + dz * hl * a + dx * hw_ * b_) for a, b_ in ((-1, -1), (1, -1), (1, 1), (-1, 1))]
        dr.polygon([(x / sc, z / sc) for x, z in c], outline=(255, 0, 255), fill=(150, 60, 150))
for (ri, k, x, z, d) in issues["dead_end"]: dr.ellipse((x / sc - 4, z / sc - 4, x / sc + 4, z / sc + 4), outline=(255, 0, 0), width=2)
for (ri, k, x, z, n) in issues["water_gap"]: dr.rectangle((x / sc - 3, z / sc - 3, x / sc + 3, z / sc + 3), outline=(0, 255, 255), width=2)
img.save(OUT)
json.dump(issues, open(OUT.rsplit(".", 1)[0] + ".json", "w"), indent=0, default=float)
