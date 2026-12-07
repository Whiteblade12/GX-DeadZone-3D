#!/usr/bin/env python3
"""v11 terrain rebuild for the Bharat map (GX Studio).

Fixes the "scattered" terrain: hundreds of square building pads punched into the ground, towns sitting on
plateaus with 10-40 m cliff walls at their edges, and spikes. Steps:

  1. smooth natural base: land-only normalised Gaussian (water never bleeds into land), coast + river banks
     get a beach ramp instead of a cliff, water cells keep their bed;
  2. towns: a best-fit plane over the town disc (grade clamped to 3.5 %) blended into the base with a wide
     smoothstep skirt whose width grows with the height difference (no walls, skirt slope <= ~22 %);
  3. landmarks: flat pad at the footprint, soft skirt; buildings + compound walls re-seated (baseY updated)
     on small soft pads; POI heights updated;
  4. rail: re-profiled on the new ground (grade <= 3.5 %, elevated runs keep their clearance), crossings /
     overpasses updated; the road grader (grade_roads.py) runs after this.

usage: rebuild_terrain.py <map dir>        writes bharat_h.bin + bharat_layout.json in place (back them up!)
"""
import json, struct, sys, math
import numpy as np
from scipy.ndimage import gaussian_filter, distance_transform_edt, gaussian_filter1d
from scipy.optimize import lsq_linear

D = sys.argv[1]
L = json.load(open(D + "/bharat_layout.json"))
raw = open(D + "/bharat_h.bin", "rb").read()
N = struct.unpack_from("<I", raw, 4)[0]; cell, mn, mx = struct.unpack_from("<fff", raw, 8)
H0 = np.frombuffer(raw, "<u2", N * N, 20).reshape(N, N).astype(np.float64) / 65535.0 * (mx - mn) + mn
WATER = 0.45
gx, gz = np.meshgrid(np.arange(N) * cell, np.arange(N) * cell)


def hbil(H, x, z):
    fx_ = np.clip(np.asarray(x, float) / cell, 0, N - 1.001); fz_ = np.clip(np.asarray(z, float) / cell, 0, N - 1.001)
    i = fx_.astype(int); j = fz_.astype(int); fx = fx_ - i; fz = fz_ - j
    return (H[j, i] * (1 - fx) * (1 - fz) + H[j, i + 1] * fx * (1 - fz) + H[j + 1, i] * (1 - fx) * fz + H[j + 1, i + 1] * fx * fz)


def smoothstep(t):
    t = np.clip(t, 0, 1); return t * t * (3 - 2 * t)


wet = H0 < WATER
land = ~wet
# ------------------------------------------------------------------------------------------------ 1. base
SIG = 5.5                                                   # cells (~14 m): kills pads / steps, keeps landforms
num = gaussian_filter(np.where(land, H0, 0.0), SIG); den = gaussian_filter(land.astype(float), SIG)
Hs = np.where(den > 1e-3, num / np.maximum(den, 1e-3), H0)
# second, wider pass only where the ground was very rough (pads, walls) -> natural rolling ground there
rough = gaussian_filter(np.abs(H0 - Hs) * land, 3.0)
num2 = gaussian_filter(np.where(land, Hs, 0.0), 11.0); den2 = gaussian_filter(land.astype(float), 11.0)
Hs2 = np.where(den2 > 1e-3, num2 / np.maximum(den2, 1e-3), Hs)
a = smoothstep((rough - 0.8) / 2.5)
B = Hs * (1 - a) + Hs2 * a
# coast / river banks: beach ramp (<= 30 % for the first metres), never below the water line on land
dw = distance_transform_edt(land) * cell                     # metres to the nearest water cell
B = np.where(land, np.maximum(WATER + 0.15, np.minimum(B, WATER + 0.15 + dw * 0.30 + np.maximum(dw - 18.0, 0.0) ** 2 * 0.025)), np.minimum(H0, WATER - 0.08))
print("base: max |change| %.1f m, rough cells %d" % (np.abs(B - H0)[land].max(), int((a > 0.5).sum())))

# ------------------------------------------------------------------------------------------------ 2. towns
H = B.copy()
towns = sorted([p for p in L["pois"] if p.get("r", 0) > 15], key=lambda p: -p["r"])
for p in towns:
    x, z, r = p["x"], p["z"], p["r"]
    R0 = r + 4.0
    d = np.hypot(gx - x, gz - z)
    disc = (d < R0) & land
    if disc.sum() < 10: continue
    # best-fit plane h = c0 + c1 (x - x0) + c2 (z - z0), gradient clamped
    X = np.stack([np.ones(disc.sum()), gx[disc] - x, gz[disc] - z], 1)
    c, *_ = np.linalg.lstsq(X, H[disc], rcond=None)
    gmag = math.hypot(c[1], c[2])
    if gmag > 0.035: c[1] *= 0.035 / gmag; c[2] *= 0.035 / gmag
    c[0] = float(np.median(H[disc] - c[1] * (gx[disc] - x) - c[2] * (gz[disc] - z)))
    P = c[0] + c[1] * (gx - x) + c[2] * (gz - z)
    # skirt width: at least 45 m, wide enough to keep the skirt under ~22 % slope
    ring = (d > R0) & (d < R0 + 30) & land
    dh = np.abs(H[ring] - P[ring]).max() if ring.any() else 0
    S = max(45.0, dh / 0.22 * 1.2)
    t = smoothstep((d - R0) / S)
    blend = np.where(d < R0, 1.0, 1.0 - t)
    newH = P * blend + H * (1 - blend)
    H = np.where(land & (d < R0 + S), np.maximum(newH, WATER + 0.15), H)
    p["y"] = round(float(hbil(H, x, z)), 2)
    print("  town %-12s r %4.0f plane grade %.3f skirt %4.0f m (dh %.1f)" % (p["name"], r, min(gmag, 0.035), S, dh))


# ------------------------------------------------------------------------------------------------ 3. pads
def pad(x, z, hw, hd, rot, skirt, y=None):
    """flat rectangular pad (rot in 90-degree steps) with a smooth skirt; returns pad height"""
    global H
    if rot % 2 == 1: hw, hd = hd, hw
    rr = math.hypot(hw, hd) + skirt + 2
    i0, i1 = int(max(0, (x - rr) / cell)), int(min(N - 1, (x + rr) / cell)) + 1
    j0, j1 = int(max(0, (z - rr) / cell)), int(min(N - 1, (z + rr) / cell)) + 1
    sx = np.abs(gx[j0:j1, i0:i1] - x) - hw; sz = np.abs(gz[j0:j1, i0:i1] - z) - hd
    out = np.hypot(np.maximum(sx, 0), np.maximum(sz, 0))      # distance outside the rectangle
    inside = (sx <= 0) & (sz <= 0)
    sub = H[j0:j1, i0:i1]; lnd = land[j0:j1, i0:i1]
    if y is None:
        y = float(np.mean(sub[inside & lnd])) if (inside & lnd).any() else float(hbil(H, x, z))
    wgt = np.where(inside, 1.0, 1.0 - smoothstep(out / skirt))
    H[j0:j1, i0:i1] = np.where(lnd, sub * (1 - wgt) + y * wgt, sub)
    return y


for lm in L["landmarks"]:
    lm["y"] = round(pad(lm["x"], lm["z"], lm["w"] * 0.5 + 2, lm["d"] * 0.5 + 2, lm.get("rot", 0), 18.0), 2)
nb = 0
for b in L["buildings"]:
    _, x, z, rot, by, bw, bd = b[:7]
    b[4] = round(pad(x, z, bw * 0.5 + 0.8, bd * 0.5 + 0.8, int(rot), 5.0), 2); nb += 1
for w in L["walls"]:
    x0, z0, x1, z1 = w[:4]
    xs = np.linspace(x0, x1, 12); zs = np.linspace(z0, z1, 12)
    w[4] = round(float(np.min(hbil(H, xs, zs))) - 0.15, 2)    # sink a bit so no gap shows on gentle slopes
print("pads: landmarks %d buildings %d walls %d" % (len(L["landmarks"]), nb, len(L["walls"])))

# ------------------------------------------------------------------------------------------------ 4. rail
R = L.get("rail")
if R:
    P = np.array(R["pts"], float); n = len(P)
    elev = np.array(R.get("elevated", [0] * n))[:n]
    hold = hbil(H0, P[:, 0], P[:, 1]); hnew = hbil(H, P[:, 0], P[:, 1])
    clear = P[:, 2] - hold
    tgt = np.where(elev == 1, hnew + np.maximum(clear, 0.0), hnew)
    tgt = gaussian_filter1d(tgt, 4.0, mode="nearest")
    wts = np.where(elev == 1, 0.3, 1.0)
    ds = float(np.mean(np.hypot(*np.diff(P[:, :2], axis=0).T))); g = 0.035 * ds
    C = np.tril(np.ones((n, n)))
    S = np.zeros((n - 2, n)); ii = np.arange(n - 2); S[ii, ii + 2] = 10.0; S[ii, ii + 1] = -10.0
    lo = np.full(n, -g); hi = np.full(n, g); lo[0] = -1e4; hi[0] = 1e4
    need = np.where(elev == 1, hnew + np.maximum(clear, 0) * 0.9, hnew - 6.0)   # min height (clearance / max cut)
    pin = np.zeros(n)
    for it in range(10):
        wv = wts + pin
        tv = np.where(pin > 0, need + 0.15, tgt)
        A = np.vstack([C * np.sqrt(wv)[:, None], S]); bb = np.concatenate([tv * np.sqrt(wv), np.zeros(n - 2)])
        y = C @ lsq_linear(A, bb, bounds=(lo, hi), method="trf", max_iter=3000).x
        viol = y < need - 0.05
        if not viol.any(): break
        pin[viol] += 25.0      # elevated runs keep their clearance, ground runs never sink into a canyon
    print("rail solve iterations", it + 1, "remaining violations", int((y < need - 0.05).sum()))
    s = np.concatenate([[0], np.cumsum(np.hypot(*np.diff(P[:, :2], axis=0).T))])
    yold = P[:, 2].copy()
    P[:, 2] = np.round(y, 2); R["pts"] = P.tolist()
    for c in R.get("crossings", []):
        c["y"] = round(float(np.interp(c["s"], s, y)), 2)
    for o in R.get("overpasses", []):
        k = int(np.argmin(np.hypot(P[:, 0] - o["x"], P[:, 1] - o["z"])))
        o["deck"] = round(o["deck"] + float(y[k] - yold[k]), 2)
    print("rail: max grade %.3f, max move %.1f m, ground dev max %.1f m" % (
        np.abs(np.diff(y)).max() / ds, np.abs(y - yold).max(), np.abs((y - hnew)[elev == 0]).max()))

# ------------------------------------------------------------------------------------------------ write
gyy, gxx = np.gradient(H, cell); slope = np.hypot(gxx, gyy)
print("cliff cells (slope>1): before %d after %d" % (
    int((np.hypot(*np.gradient(H0, cell)) > 1)[land].sum()), int((slope > 1)[land].sum())))
mn2, mx2 = float(H.min()), float(H.max())
q = np.clip(np.round((H - mn2) / (mx2 - mn2) * 65535), 0, 65535).astype("<u2")
with open(D + "/bharat_h.bin", "wb") as f:
    f.write(raw[:8]); f.write(struct.pack("<fff", cell, mn2, mx2)); f.write(q.tobytes())
json.dump(L, open(D + "/bharat_layout.json", "w"), separators=(",", ":"), ensure_ascii=False)
print("wrote", D)
