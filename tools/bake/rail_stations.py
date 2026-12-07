# GX Studio - v10.2: place one station platform per city along the baked railway (idempotent).
#   python3 rail_stations.py <map dir>
# For every station in layout["rail"]["stations"] it searches +-90 m of track around the city for a 48 m stretch
# where a platform strip (2.7 .. 6.9 m from the track centre, on one side) is free of roads, buildings, water,
# viaducts and level crossings, and writes  p0 / p1 (arc length) and side (+1 = left of increasing s, -1 = right).
import json, math, os, struct, sys
import numpy as np
from scipy.spatial import cKDTree

D = sys.argv[1]
L = json.load(open(os.path.join(D, "bharat_layout.json"), encoding="utf-8"))
b = open(os.path.join(D, "bharat_h.bin"), "rb").read()
N = struct.unpack_from("<I", b, 4)[0]; CELL, mn, mx = struct.unpack_from("<fff", b, 8)
H = np.frombuffer(b, "<u2", N * N, 20).reshape(N, N) / 65535.0 * (mx - mn) + mn
R = L["rail"]; P = np.array(R["pts"], float)
s = np.concatenate([[0], np.cumsum(np.hypot(*np.diff(P[:, :2], axis=0).T))])
elev = np.array(R.get("elevated", [0] * len(P)), bool)
HWR = {0: 4.6, 1: 3.3, 2: 3.8}
rp, rw = [], []
for rd in L["roads"]:
    Q = np.array(rd["pts"], float)
    for a, c in zip(Q[:-1], Q[1:]):
        n = max(1, int(np.hypot(*(c - a)) / 1.0))
        for t in np.linspace(0, 1, n + 1): rp.append(a + (c - a) * t); rw.append(HWR.get(rd["kind"], 4.0))
rtree = cKDTree(np.array(rp)); rw = np.array(rw)
blds = [(bb[1], bb[2], bb[5] / 2 + 1.0, bb[6] / 2 + 1.0) for bb in L["buildings"]]
cross_s = [c["s"] for c in R["crossings"]] + [float(s[int(cKDTree(P[:, :2]).query([o["x"], o["z"]])[1])]) for o in R.get("overpasses", [])]

def h_at(x, z):
    j = min(max(int(x / CELL), 0), N - 2); i = min(max(int(z / CELL), 0), N - 2)
    return H[i, j]

def frame(si):
    i = int(np.clip(np.searchsorted(s, si) - 1, 0, len(P) - 2))
    f = (si - s[i]) / max(s[i + 1] - s[i], 1e-6)
    x = P[i, 0] + (P[i + 1, 0] - P[i, 0]) * f; z = P[i, 1] + (P[i + 1, 1] - P[i, 1]) * f
    tx, tz = P[i + 1, 0] - P[i, 0], P[i + 1, 1] - P[i, 1]; l = math.hypot(tx, tz)
    return x, z, tx / l, tz / l, i

def free(a, side, LEN=48.0):
    if a < 2 or a + LEN > s[-1] - 2: return False
    for c in R["crossings"]:
        if a - 4.5 < c["s"] < a + LEN + 4.5: return False
    for si in np.arange(a, a + LEN + 0.1, 2.0):
        x, z, tx, tz, i = frame(si)
        up = elev[i] or elev[min(i + 1, len(P) - 1)]      # elevated: platform on the viaduct (roads below are fine)
        nx, nz = -tz * side, tx * side          # left of travel (x,z) is (-z, x)
        for off in (2.7, 4.2, 5.6, 6.9):
            px, pz = x + nx * off, z + nz * off
            if not up:
                d, k = rtree.query([px, pz])
                if d < rw[k] + 0.8: return False
                if h_at(px, pz) < 0.6: return False
            for bx, bz, hx, hz in blds:
                if abs(px - bx) < hx and abs(pz - bz) < hz: return False
    return True

pois = {p["name"]: p for p in L["pois"]}
for st in R["stations"]:
    for k in ("p0", "p1", "side"): st.pop(k, None)
    s0 = st["s"]; best = None
    for LEN in (44.0, 36.0, 28.0):
        for a in np.arange(s0 - 70, s0 + 70, 1.0):
            for side in (1, -1):
                if free(a, side, LEN):
                    cost = abs(a + LEN / 2 - s0)
                    if best is None or cost < best[0]: best = (cost, a, side, LEN)
        if best and best[0] < 40: break
    if best:
        st["p0"] = round(float(best[1]), 1); st["p1"] = round(float(best[1] + best[3]), 1); st["side"] = best[2]
        best = (best[0], best[1], best[2]); LEN = st["p1"] - st["p0"]
    print(st["name"], "s", st["s"], "->", ("platform %.0f..%.0f side %+d" % (st["p0"], st["p1"], st["side"])) if best else "NO PLATFORM")
json.dump(L, open(os.path.join(D, "bharat_layout.json"), "w", encoding="utf-8"), separators=(",", ":"))
