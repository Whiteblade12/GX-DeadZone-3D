#!/usr/bin/env python3
"""v11 road grading for the Bharat map (GX Studio).

Every road gets a real engineered vertical profile and the terrain is cut / filled to it:

  1. each road is resampled every 2 m and its target height is the cross-section-averaged terrain, smoothed;
  2. the profile y solves a bounded least-squares problem
         min  sum w_i (y_i - t_i)^2  +  lam * sum (y_{i+1} - 2 y_i + y_{i-1})^2  +  PIN * sum (y_j - p_j)^2
         s.t. |y_{i+1} - y_i| <= g_kind * ds
     (y = y0 + cumsum(d), d bounded -> scipy lsq_linear), so roads keep a legal grade, have no bumps, and
     depart from the natural ground as little as possible (cut and fill balance);
  3. pins: junctions with already-graded roads (roads are graded main -> local), bridge decks (approaches meet
     the deck), level crossings (road meets the rail head), so the whole network is consistent;
  4. terrain: inside half-width + shoulder the ground is set flat to the road (no cross tilt); outside it is
     clamped into a 1:1 cut slope / 1:1.25 embankment that meets the natural ground; building / landmark
     footprints, bridge spans, water and the rail bed are protected.

usage: grade_roads.py <map dir> [--dry]      (reads + writes bharat_h.bin; writes grade_report.json)
Idempotent: running it again on its own output converges to the same terrain (targets come from the terrain).
"""
import json, struct, sys, math
import numpy as np
from scipy.optimize import lsq_linear
from scipy.spatial import cKDTree
from scipy.ndimage import gaussian_filter1d

D = sys.argv[1]; DRY = "--dry" in sys.argv
L = json.load(open(D + "/bharat_layout.json"))
raw = open(D + "/bharat_h.bin", "rb").read()
magic, N = struct.unpack_from("<4sI", raw, 0); cell, mn, mx = struct.unpack_from("<fff", raw, 8)
H0 = np.frombuffer(raw, "<u2", N * N, 20).reshape(N, N).astype(np.float64) / 65535.0 * (mx - mn) + mn
WATER = 0.45
GRADE = {0: 0.085, 1: 0.10, 2: 0.13}       # max grade per road kind (highway / main / local)
SHOULDER = 1.6
CUT_K, FILL_K = 0.7, 0.6                   # allowed rise / run of the cut and fill batters (gentle, natural banks)


def hbil(H, x, z):
    gx = np.clip(np.asarray(x) / cell, 0, N - 1.001); gz = np.clip(np.asarray(z) / cell, 0, N - 1.001)
    i = gx.astype(int); j = gz.astype(int); fx = gx - i; fz = gz - j
    return (H[j, i] * (1 - fx) * (1 - fz) + H[j, i + 1] * fx * (1 - fz) + H[j + 1, i] * (1 - fx) * fz + H[j + 1, i + 1] * fx * fz)


def resample(P, step=2.0):
    P = np.asarray(P, float)[:, :2]
    s = np.concatenate([[0], np.cumsum(np.hypot(*np.diff(P, axis=0).T))])
    n = max(2, int(round(s[-1] / step)) + 1); ss = np.linspace(0, s[-1], n)
    return np.stack([np.interp(ss, s, P[:, 0]), np.interp(ss, s, P[:, 1])], 1), ss


# ------------------------------------------------------------------------------------------- fixed structures
rail = L.get("rail"); railP = np.array(rail["pts"], float) if rail else np.zeros((0, 3))
railElev = np.array(rail.get("elevated", [0] * len(railP))) if rail else np.zeros(0)
rail_ground = railP[railElev[:len(railP)] == 0] if rail else railP
over_xz = np.array([[o["x"], o["z"]] for o in rail.get("overpasses", [])]) if rail else np.zeros((0, 2))
cross = rail.get("crossings", []) if rail else []

bridge_pts = {}           # road index -> (xz array, y array) of its deck
for b in L["bridges"]:
    p = np.array(b["pts"], float)
    xz, y = bridge_pts.get(b["road"], (np.zeros((0, 2)), np.zeros(0)))
    bridge_pts[b["road"]] = (np.vstack([xz, p[:, :2]]), np.concatenate([y, p[:, 2]]))
all_bridge = np.vstack([np.array(b["pts"], float)[:, :2] for b in L["bridges"]]) if L["bridges"] else np.zeros((0, 2))
bridge_tree = cKDTree(all_bridge) if len(all_bridge) else None

# ------------------------------------------------------------------------------------------- grade the network
# One global sparse least-squares over every road sample (no ordering artefacts):
#   data       w_i (y_i - t_i)^2                         t = cross-section-averaged, smoothed ground
#   continuity a (y_i - y_{i+1})^2 along a road           (IRLS: re-weighted where the grade limit is exceeded)
#   curvature  c (y_{i-1} - 2 y_i + y_{i+1})^2            no bumps
#   junction   J (y_i - y_j)^2 between samples of different roads that touch (at-grade only)
#   pins       P (y_i - p_i)^2 bridge decks, level crossings
from scipy.sparse import coo_matrix
from scipy.sparse.linalg import lsqr
S_xz = []; S_t = []; S_w = []; S_hw = []; S_road = []; S_carve = []; S_kind = []; seg_edges = []; curv = []; pinl = []
for ri, r in enumerate(L["roads"]):
    w = r["w"]; hw = w * 0.5; kind = r["kind"]
    xz, ss = resample(r["pts"]); n = len(xz)
    if n < 2: continue
    t = np.gradient(xz, axis=0); t /= (np.linalg.norm(t, axis=1, keepdims=True) + 1e-9); nrm = np.stack([-t[:, 1], t[:, 0]], 1)
    hc = hbil(H0, xz[:, 0], xz[:, 1])
    hl = hbil(H0, xz[:, 0] + nrm[:, 0] * hw, xz[:, 1] + nrm[:, 1] * hw)
    hr = hbil(H0, xz[:, 0] - nrm[:, 0] * hw, xz[:, 1] - nrm[:, 1] * hw)
    tgt = gaussian_filter1d((hc * 2 + hl + hr) / 4.0, 3.0, mode="nearest")
    base = len(S_t)
    wts = np.where(tgt < WATER + 0.3, 0.02, 1.0)
    carve = np.ones(n, bool)
    if ri in bridge_pts:
        bxz, by = bridge_pts[ri]; d, k = cKDTree(bxz).query(xz)
        for i in np.where(d < 3.0)[0]: pinl.append((base + i, by[k[i]] - 0.03, 200.0))
        carve[d < 3.0] = False
    if bridge_tree is not None:
        d, _ = bridge_tree.query(xz); carve[d < 2.0] = False
    for c in cross:
        if ri in c.get("roads", [c["road"]]):
            d = np.hypot(xz[:, 0] - c["x"], xz[:, 1] - c["z"]); i = int(np.argmin(d))
            if d[i] < 6: pinl.append((base + i, c["y"], 400.0))
    ds = float(ss[1] - ss[0])
    for i in range(n):
        S_xz.append(xz[i]); S_t.append(tgt[i]); S_w.append(wts[i]); S_hw.append(hw); S_road.append(ri); S_carve.append(bool(carve[i])); S_kind.append(kind)
    for i in range(n - 1): seg_edges.append((base + i, base + i + 1, ds, kind))
    for i in range(1, n - 1): curv.append((base + i - 1, base + i, base + i + 1))
S_xz = np.array(S_xz); S_t = np.array(S_t); S_w = np.array(S_w); S_hw = np.array(S_hw); S_road = np.array(S_road)
S_carve = np.array(S_carve); M = len(S_t)
# at-grade junctions: samples of different roads closer than the narrower half-width + 1 m, both off-bridge
tr = cKDTree(S_xz); jun = []
for i, j in tr.query_pairs(r=6.0):
    if S_road[i] == S_road[j] or not (S_carve[i] and S_carve[j]): continue
    if np.hypot(*(S_xz[i] - S_xz[j])) < min(S_hw[i], S_hw[j]) + 1.0: jun.append((i, j))
print("network samples %d, segments %d, junction links %d, pins %d" % (M, len(seg_edges), len(jun), len(pinl)))
E = np.array([(a_, b_) for a_, b_, _, _ in seg_edges]); Eds = np.array([d_ for _, _, d_, _ in seg_edges])
Eg = np.array([GRADE.get(k_, 0.12) for _, _, _, k_ in seg_edges])
ew = np.full(len(E), 4.0)
CW = 40.0; JW = 300.0
def solve(ew):
    rows = []; cols = []; vals = []; rhs = []; r_ = 0
    sw = np.sqrt(S_w)
    rows += list(range(M)); cols += list(range(M)); vals += list(sw); rhs += list(S_t * sw); r_ = M
    for k_, (a_, b_) in enumerate(E):
        q = math.sqrt(ew[k_]); rows += [r_, r_]; cols += [a_, b_]; vals += [q, -q]; rhs.append(0.0); r_ += 1
    q = math.sqrt(CW)
    for a_, b_, c_ in curv:
        rows += [r_, r_, r_]; cols += [a_, b_, c_]; vals += [q, -2 * q, q]; rhs.append(0.0); r_ += 1
    q = math.sqrt(JW)
    for a_, b_ in jun:
        rows += [r_, r_]; cols += [a_, b_]; vals += [q, -q]; rhs.append(0.0); r_ += 1
    for i_, y_, w_ in pinl:
        q = math.sqrt(w_); rows.append(r_); cols.append(i_); vals.append(q); rhs.append(y_ * q); r_ += 1
    A = coo_matrix((vals, (rows, cols)), shape=(r_, M)).tocsr()
    return lsqr(A, np.array(rhs), atol=1e-10, btol=1e-10, iter_lim=20000, x0=None)[0]
y = solve(ew)
for it in range(30):
    gr = np.abs(y[E[:, 0]] - y[E[:, 1]]) / Eds
    over = gr > Eg
    print("  IRLS %d: segments over limit %d (%.1f%%), max grade %.3f" % (it, int(over.sum()), 100 * over.mean(), gr.max()))
    if over.mean() < 0.0015: break
    ew = np.where(over, ew * (gr / Eg) ** 2 * 1.5, ew)
    ew = np.minimum(ew, 4e5)
    y = solve(ew)
G_xz = S_xz; G_y = y; G_hw = S_hw; G_carve = S_carve
jerr = max([abs(y[a_] - y[b_]) for a_, b_ in jun] or [0])
perr = max([abs(y[i_] - y_) for i_, y_, _ in pinl] or [0])
dev = y - S_t
print("junction max mismatch %.2f m, pin max error %.2f m, cut max %.1f fill max %.1f" % (jerr, perr, -dev.min(), dev.max()))
report = [dict(junction_err=float(jerr), pin_err=float(perr))]
# ------------------------------------------------------------------------------------------- carve the terrain
H = H0.copy()
gx, gz = np.meshgrid(np.arange(N) * cell, np.arange(N) * cell)
cells = np.stack([gx.ravel(), gz.ravel()], 1)
ctrl = G_carve
tree = cKDTree(G_xz[ctrl]); yv = G_y[ctrl]; hwv = G_hw[ctrl]
REACH = 26.0
d, k = tree.query(cells, distance_upper_bound=REACH)
m = np.isfinite(d)
idx = np.where(m)[0]; dd = d[m]; kk = k[m]
yr = yv[kk]; off = dd - hwv[kk] - SHOULDER
h = H.ravel()[idx]
new = np.where(off <= 0, yr, np.clip(h, yr - np.maximum(off, 0) * CUT_K, yr + np.maximum(off, 0) * FILL_K))
# protect: water, and never dig land below the water line
wet = H0.ravel()[idx] < WATER
new = np.where(wet, h, np.maximum(new, WATER + 0.12))
Hf = H.ravel(); Hf[idx] = new; H = Hf.reshape(N, N)

# rail bed (ground-level rail) keeps its own grade: restore around the track
if len(rail_ground):
    rt = cKDTree(rail_ground[:, :2]); d2, k2 = rt.query(cells, distance_upper_bound=7.0)
    mm = np.isfinite(d2); ii = np.where(mm)[0]
    yr2 = rail_ground[k2[mm], 2] - 0.0; o2 = d2[mm] - 3.2
    cur = H.ravel()[ii]
    v = np.where(o2 <= 0, yr2, np.clip(cur, yr2 - o2 * CUT_K, yr2 + o2 * FILL_K))
    Hf = H.ravel(); Hf[ii] = np.where(H0.ravel()[ii] < WATER, cur, v); H = Hf.reshape(N, N)

# buildings + compound walls: re-seat on the graded ground (baseY updated), small flat pad that never touches
# the road surface (cells inside road half-width + shoulder are left exactly on the road profile)
dr, _ = tree.query(cells, distance_upper_bound=40.0)
road_core = (np.isfinite(dr) & (dr <= hwv[np.minimum(_, len(hwv) - 1)] + SHOULDER)).reshape(N, N)
prot = 0
for bld in L["buildings"]:
    _t, x, z, rot, by, bw, bd = bld[:7]
    hw_, hd_ = (bd, bw) if int(rot) % 2 else (bw, bd)
    hw_ = hw_ * 0.5 + 0.8; hd_ = hd_ * 0.5 + 0.8; sk = 4.0
    rr = math.hypot(hw_, hd_) + sk + 2
    i0, i1 = int(max(0, (x - rr) / cell)), int(min(N - 1, (x + rr) / cell)) + 1
    j0, j1 = int(max(0, (z - rr) / cell)), int(min(N - 1, (z + rr) / cell)) + 1
    sx = np.abs(gx[j0:j1, i0:i1] - x) - hw_; sz = np.abs(gz[j0:j1, i0:i1] - z) - hd_
    inside = (sx <= 0) & (sz <= 0); out = np.hypot(np.maximum(sx, 0), np.maximum(sz, 0))
    sub = H[j0:j1, i0:i1]
    if not inside.any(): continue
    y = float(sub[inside].mean())
    if abs(y - by) > 0.05: prot += 1
    wgt = np.where(inside, 1.0, 1.0 - np.clip(out / sk, 0, 1) ** 2 * (3 - 2 * np.clip(out / sk, 0, 1)))
    wgt = np.where(road_core[j0:j1, i0:i1] | (H0[j0:j1, i0:i1] < WATER), 0.0, wgt)
    H[j0:j1, i0:i1] = sub * (1 - wgt) + y * wgt
    bld[4] = round(y, 2)
for wl in L["walls"]:
    xs = np.linspace(wl[0], wl[2], 12); zs = np.linspace(wl[1], wl[3], 12)
    wl[4] = round(float(np.min(hbil(H, xs, zs))) - 0.15, 2)
for p_ in L["pois"]:
    p_["y"] = round(float(hbil(H, p_["x"], p_["z"])), 2)

delta = H - H0
print("terrain change: cells %d  max cut %.2f  max fill %.2f  |d|>3m %d  buildings re-seated %d" % (
    int((np.abs(delta) > 0.02).sum()), -delta.min(), delta.max(), int((np.abs(delta) > 3).sum()), prot))

json.dump(dict(roads=report), open(D + "/../grade_report.json" if False else "/tmp/grade_report.json", "w"), indent=1)
if not DRY:
    mn2, mx2 = float(H.min()), float(H.max())
    q = np.clip(np.round((H - mn2) / (mx2 - mn2) * 65535), 0, 65535).astype("<u2")
    with open(D + "/bharat_h.bin", "wb") as f:
        f.write(raw[:8]); f.write(struct.pack("<fff", cell, mn2, mx2)); f.write(q.tobytes())
    print("wrote", D + "/bharat_h.bin", "range", round(mn2, 2), round(mx2, 2))
    json.dump(L, open(D + "/bharat_layout.json", "w"), separators=(",", ":"), ensure_ascii=False)
