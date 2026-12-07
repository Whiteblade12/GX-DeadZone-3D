# GX Studio - v10.2 Bharat terrain polish + railway corridor.
#   python3 polish_terrain.py <assets_dir> [--no-rail]
# Rewrites map/bharat_h.bin, map/bharat_layout.json (poi/landmark y, trees/rocks/vehicles off the rail,
# "rail" block) and map/bharat_color.jpg / bharat_mini.jpg (slope paint + rail bed) IN PLACE.
# NOT idempotent: restore map/ from git before re-running.
#
# What it fixes (v10.1 terrain looked "scattered"):
#   * city plateaus were flattened discs with 8-15 m cliffs at the rim, road cuts were vertical trenches,
#     building pads left little steps -> thermal slope limiter around fixed anchors turns every cliff into
#     a graded embankment (<= 27 deg in the plains, steeper only in real mountains),
#   * terrace/stair noise -> masked smoothing (anchors and water never move, coastline stays put),
#   * roads -> every road gets a smoothed longitudinal profile (grade-clamped, pinned at junctions and bridge
#     ends) and a flat cross-section with graded shoulders,
#   * colour map -> rock paint follows the NEW slopes (old cliff rings in-painted with the local ground colour).
import sys, os, json, struct, math, heapq
import numpy as np
from scipy import ndimage
from scipy.spatial import cKDTree
from PIL import Image, ImageDraw
import cv2

A = sys.argv[1]
DO_RAIL = "--no-rail" not in sys.argv
MAP = os.path.join(A, "map")
L = json.load(open(os.path.join(MAP, "bharat_layout.json"), encoding="utf-8"))
raw = open(os.path.join(MAP, "bharat_h.bin"), "rb").read()
N = struct.unpack_from("<I", raw, 4)[0]
CELL, MINH, MAXH = struct.unpack_from("<fff", raw, 8)
H0 = (np.frombuffer(raw, "<u2", N * N, 20).reshape(N, N).astype(np.float64) / 65535.0) * (MAXH - MINH) + MINH
H = H0.copy()
S = L["size"]
stats = {}
def log(*a): print("[polish]", *a, flush=True)

gx = np.arange(N) * CELL
XX, ZZ = np.meshgrid(gx, gx)          # H[i, j] -> x = j*CELL, z = i*CELL

def h_at(x, z, HH=None):
    HH = H if HH is None else HH
    fx = min(max(x / CELL, 0), N - 1.001); fz = min(max(z / CELL, 0), N - 1.001)
    j, i = int(fx), int(fz); tx, tz = fx - j, fz - i
    return (HH[i, j] * (1 - tx) + HH[i, j + 1] * tx) * (1 - tz) + (HH[i + 1, j] * (1 - tx) + HH[i + 1, j + 1] * tx) * tz

def rect_mask(x, z, w, d, rot, pad):
    """cells inside a (rotated by rot*90deg) rectangle + pad."""
    if rot % 2 == 1: w, d = d, w
    m = np.zeros((N, N), bool)
    j0, j1 = int((x - w / 2 - pad) / CELL), int(math.ceil((x + w / 2 + pad) / CELL))
    i0, i1 = int((z - d / 2 - pad) / CELL), int(math.ceil((z + d / 2 + pad) / CELL))
    m[max(0, i0):min(N, i1 + 1), max(0, j0):min(N, j1 + 1)] = True
    return m

def densify(pts, step=1.0):
    out = [pts[0]]
    for a, b in zip(pts[:-1], pts[1:]):
        L_ = math.hypot(b[0] - a[0], b[1] - a[1]); n = max(1, int(L_ / step))
        for k in range(1, n + 1):
            t = k / n; out.append((a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t))
    return np.array(out, np.float64)

def arclen(P):
    return np.concatenate([[0.0], np.cumsum(np.hypot(*np.diff(P, axis=0).T))])

# ------------------------------------------------------------------ railway alignment (designed, see tools/qa/rail_*.py)
# Delhi (terminus, SW sector) - Jaipur (west sector) - Kota (west of the junction) - Ahmedabad (east sector)
# - river bridge - Kevadia - Mumbai (terminus, north sector). Corners are filleted (R <= 90 m).
RAIL_WP = [(585, 583), (583, 620), (580, 688), (596, 732), (618, 772), (628, 805), (585, 840), (520, 868), (478, 905),
           (476, 960), (492, 1000), (497, 1060), (502, 1101)]
def fillet_poly(V, Rmax=90.0):
    V = [np.array(v, float) for v in V]; out = [V[0]]
    for k in range(1, len(V) - 1):
        a = V[k] - V[k - 1]; la = np.linalg.norm(a); a /= la
        c = V[k + 1] - V[k]; lc = np.linalg.norm(c); c /= lc
        th = math.acos(max(-1, min(1, float(a @ c))))
        if th < 1e-3: out.append(V[k]); continue
        Rr = min(Rmax, 0.5 * min(la, lc) / math.tan(th / 2))
        t = Rr * math.tan(th / 2); p0 = V[k] - a * t; p1 = V[k] + c * t
        nrm = np.array([-a[1], a[0]])
        if nrm @ c < 0: nrm = -nrm
        ctr = p0 + nrm * Rr
        a0 = math.atan2(p0[1] - ctr[1], p0[0] - ctr[0]); a1 = math.atan2(p1[1] - ctr[1], p1[0] - ctr[0])
        da = (a1 - a0 + math.pi) % (2 * math.pi) - math.pi
        n = max(2, int(abs(da) * Rr / 1.0))
        for q in range(n + 1): out.append(ctr + Rr * np.array([math.cos(a0 + da * q / n), math.sin(a0 + da * q / n)]))
    out.append(V[-1]); return np.array(out)
def resample_poly(Q, step):
    s_ = np.concatenate([[0.0], np.cumsum(np.hypot(*np.diff(Q, axis=0).T))]); n = max(2, int(s_[-1] / step) + 1)
    t = np.linspace(0, s_[-1], n); return np.stack([np.interp(t, s_, Q[:, 0]), np.interp(t, s_, Q[:, 1])], 1)
RAIL_P = resample_poly(fillet_poly(RAIL_WP), 2.0) if DO_RAIL else None
if DO_RAIL:
    keep_b = []; cleared = []
    for b in L["buildings"]:
        t_, x, z, rot, y, w, d, var = b
        dx = np.abs(RAIL_P[:, 0] - x) - w / 2; dz = np.abs(RAIL_P[:, 1] - z) - d / 2
        dd = np.hypot(np.maximum(dx, 0), np.maximum(dz, 0)) + np.minimum(np.maximum(dx, dz), 0)
        (cleared if dd.min() < 4.5 else keep_b).append(b)
    L["buildings"] = keep_b
    stats["rail_buildings_cleared"] = [[b[0], b[1], b[2]] for b in cleared]
    log("rail: cleared", len(cleared), "buildings from the alignment")

# ------------------------------------------------------------------ anchors (never move)
anchor = np.zeros((N, N), bool)
anchorH = H.copy()
for b in L["buildings"]:
    t_, x, z, rot, y, w, d, var = b
    m = rect_mask(x, z, w, d, 0, 2.5)          # footprints are axis-aligned in the colour bake too
    anchor |= m; anchorH[m] = H[m]
for lm in L["landmarks"]:
    m = rect_mask(lm["x"], lm["z"], lm.get("w", 20), lm.get("d", 20), 0, 3.0)
    anchor |= m
for wl in L["walls"]:
    P = densify([(wl[0], wl[1]), (wl[2], wl[3])], 1.0)
    for x, z in P:
        i, j = int(z / CELL), int(x / CELL); anchor[max(0, i - 1):i + 2, max(0, j - 1):j + 2] = True
water = H0 < 0.45
anchor |= water
# bridge ends: the deck end must keep meeting the ground
bridge_pins = []
for bi, br in enumerate(L["bridges"]):
    for end in (br["pts"][0], br["pts"][-1]):
        x, z, y = end
        r = br["w"] / 2 + 3.0
        m = (XX - x) ** 2 + (ZZ - z) ** 2 <= r * r
        m &= ~water
        anchor |= m
        bridge_pins.append((x, z, h_at(x, z, H0)))
log("anchors", int(anchor.sum()), "cells; water", int(water.sum()))

from scipy.sparse import coo_matrix
from scipy.sparse.linalg import spsolve

def harmonic(H, U):
    """Laplace fill: cells in U get the smooth (harmonic) interpolation of the surrounding fixed heights.
    No overshoot (max principle) -> cliffs become clean, monotone embankments."""
    U = U.copy(); U[0, :] = U[-1, :] = U[:, 0] = U[:, -1] = False
    n = int(U.sum())
    if n == 0: return 0
    idx = -np.ones((N, N), np.int64); idx[U] = np.arange(n)
    ui, uj = np.nonzero(U)
    rows = [np.arange(n)]; cols = [np.arange(n)]; vals = [np.full(n, 4.0)]; rhs = np.zeros(n)
    for di, dj in ((-1, 0), (1, 0), (0, -1), (0, 1)):
        ni, nj = ui + di, uj + dj
        k = idx[ni, nj]; inner = k >= 0
        rows.append(np.arange(n)[inner]); cols.append(k[inner]); vals.append(np.full(int(inner.sum()), -1.0))
        rhs[~inner] += H[ni[~inner], nj[~inner]]
    A = coo_matrix((np.concatenate(vals), (np.concatenate(rows), np.concatenate(cols))), shape=(n, n)).tocsr()
    H[U] = spsolve(A, rhs)
    return n

def floor_land(H):
    m = (H0 >= 0.45) & (H < 0.5); H[m] = 0.5

def smooth_in(H, U, sigma, passes=1):
    for _ in range(passes):
        Hs = ndimage.gaussian_filter(H, sigma, mode="nearest"); H[U] = Hs[U]

def grade_stat(HH):
    gy, gx_ = np.gradient(HH, CELL); g = np.hypot(gx_, gy); land = (H0 > 0.5) & (H0 < 40)
    return {t: round(float((g[land] > t).mean()), 4) for t in (0.5, 0.8, 1.2)}

stats["grade_before"] = grade_stat(H0)
# ---- town pass: every city disc + 55 m ring becomes one smooth surface pinned at the buildings
town = np.zeros((N, N), bool)
for p in L["pois"]:
    town |= (XX - p["x"]) ** 2 + (ZZ - p["z"]) ** 2 <= (p["r"] + 55.0) ** 2
U = town & ~anchor & (H0 < 45)
Ht_ = H.copy()
log("town harmonic cells", harmonic(H, U))
# never pull a valley up towards a mountain left fixed inside the ring (seen: +32.9 m)
H[:] = Ht_ + np.clip(H - Ht_, -30.0, 6.0)
floor_land(H)
# ------------------------------------------------------------------ road profiles
roads = L["roads"]
HW = {0: 4.6, 1: 3.3, 2: 3.8}
written = np.zeros((N, N), bool)      # cells already owned by a road corridor
roadH = np.full((N, N), np.nan)
bridge_xy = np.array([[p[0], p[1]] for p in bridge_pins]) if bridge_pins else np.zeros((0, 2))
bridge_tree = cKDTree(bridge_xy) if len(bridge_xy) else None
deck_pts = np.array([[p[0], p[1]] for br in L["bridges"] for p in br["pts"]])
deck_tree = cKDTree(deck_pts)

def profile(P, pins, win=24.0, gmax=None, fade=30.0):
    """smoothed height profile along densified polyline P (1 m step). Pins (index, h) are met exactly; their
    correction fades out over `fade` metres. No global grade clamp: roads keep following the land (a clamp
    turned hill roads into 10-90 m cuts)."""
    s = arclen(P)
    raw_ = np.array([h_at(x, z) for x, z in P])
    k = max(1, int(win / 1.0) // 2)
    pad = np.pad(raw_, k, mode="edge")
    ker = np.hanning(2 * k + 1); ker /= ker.sum()
    p = np.convolve(pad, ker, mode="valid")[:len(raw_)]
    if pins:
        idx = np.array([q[0] for q in pins]); val = np.array([q[1] for q in pins])
        order = np.argsort(idx); idx, val = idx[order], val[order]
        delta = val - p[idx]
        # weighted blend of pin corrections; weight = smooth falloff with distance
        num = np.zeros_like(p); den = np.zeros_like(p)
        for i, dv in zip(idx, delta):
            t = np.clip(1.0 - np.abs(s - s[i]) / fade, 0, 1); w = t * t * (3 - 2 * t)
            num += w * dv; den += w
        # between two close pins, interpolate (keeps level crossings / junction pairs consistent)
        dl = np.where(den > 1e-6, num / np.maximum(den, 1e-6), 0.0) * np.clip(den, 0, 1)
        p = p + dl
        p[idx] = val
    if gmax:
        pinset = set(int(q[0]) for q in pins)
        # between two pins that need a steeper grade than gmax, spread that grade evenly (no spikes)
        gl = np.full(len(p), float(gmax))
        if pins:
            pi = sorted(pinset)
            for a, b in zip(pi[:-1], pi[1:]):
                need = abs(p[b] - p[a]) / max(s[b] - s[a], 1e-6) * 1.02
                if need > gmax: gl[a:b + 1] = need
        for _ in range(3):
            for i in range(1, len(p)):
                d = s[i] - s[i - 1]
                if i not in pinset: p[i] = min(max(p[i], p[i - 1] - gl[i] * d), p[i - 1] + gl[i] * d)
            for i in range(len(p) - 2, -1, -1):
                d = s[i + 1] - s[i]
                if i not in pinset: p[i] = min(max(p[i], p[i + 1] - gl[i] * d), p[i + 1] + gl[i] * d)
    return p

def write_corridor(P, p, hw, shoulder, owner_mask, val_mask, protect):
    """flat cross-section within hw, blend to the ground over `shoulder` metres."""
    x0, z0 = P.min(0) - hw - shoulder - 3; x1, z1 = P.max(0) + hw + shoulder + 3
    j0, j1 = max(0, int(x0 / CELL)), min(N - 1, int(x1 / CELL) + 1)
    i0, i1 = max(0, int(z0 / CELL)), min(N - 1, int(z1 / CELL) + 1)
    sub = np.stack([XX[i0:i1 + 1, j0:j1 + 1].ravel(), ZZ[i0:i1 + 1, j0:j1 + 1].ravel()], 1)
    tr = cKDTree(P)
    d, k = tr.query(sub, distance_upper_bound=hw + shoulder + 0.01)
    ok = np.isfinite(d)
    ii = (np.arange(i0, i1 + 1)[:, None] * np.ones(j1 - j0 + 1, int)[None, :]).ravel()[ok]
    jj = (np.ones(i1 - i0 + 1, int)[:, None] * np.arange(j0, j1 + 1)[None, :]).ravel()[ok]
    d = d[ok]; ph = p[k[ok]]
    core = d <= hw + 0.9
    pr = protect[ii, jj]
    # core: exact road height (unless a building/landmark/water cell)
    c = core & ~pr
    H[ii[c], jj[c]] = ph[c]; owner_mask[ii[c], jj[c]] = True; val_mask[ii[c], jj[c]] = ph[c]
    sh = ~core & ~pr & ~owner_mask[ii, jj]
    t = np.clip((d[sh] - hw - 0.9) / shoulder, 0, 1); t = t * t * (3 - 2 * t)
    H[ii[sh], jj[sh]] = ph[sh] * (1 - t) + H[ii[sh], jj[sh]] * t

protect_r = anchor & ~np.zeros_like(anchor)   # buildings, landmarks, walls, water, bridge-end discs
# bridge-end discs must take the ROAD height, so they are not protected from road writing
bend = np.zeros((N, N), bool)
for (x, z, y) in bridge_pins:
    bend |= (XX - x) ** 2 + (ZZ - z) ** 2 <= 49.0
protect_r = protect_r & ~bend | water

road_order = sorted(range(len(roads)), key=lambda r: {0: 0, 2: 1, 1: 2}[roads[r]["kind"]])
max_jump = 0.0
for r in road_order:
    rd = roads[r]
    P = densify([tuple(q) for q in rd["pts"]], 1.0)
    if len(P) < 3: continue
    hw = HW.get(rd["kind"], rd["w"] / 2)
    # skip samples on bridge decks (the deck carries the road there)
    dd, _ = deck_tree.query(P)
    pins = []
    # pins: bridge ends (original deck end height), cells already owned by an earlier road (junctions/crossings)
    if bridge_tree is not None:
        db, kb = bridge_tree.query(P)
        for i in np.where(db < 2.5)[0]:
            pins.append((int(i), bridge_pins[kb[i]][2]))
    for i in range(0, len(P)):
        x, z = P[i]; ci, cj = int(round(z / CELL)), int(round(x / CELL))
        if 0 <= ci < N and 0 <= cj < N and written[ci, cj] and dd[i] > 3.0:
            pins.append((i, float(roadH[ci, cj])))
    # thin out pins (one per 3 m)
    pins.sort(); thin = []
    for q in pins:
        if not thin or q[0] - thin[-1][0] >= 3: thin.append(q)
    p = profile(P, thin, win=26.0 if rd["kind"] == 0 else 18.0)
    keep = dd > hw * 0.5 + 1.0      # do not write the ground under bridge decks
    if keep.sum() < 2: continue
    # write in contiguous off-deck runs
    runs = np.split(np.arange(len(P)), np.where(np.diff(keep.astype(int)) != 0)[0] + 1)
    for run in runs:
        if not keep[run[0]] or len(run) < 2: continue
        write_corridor(P[run], p[run], hw, 1.5, written, roadH, protect_r)
log("roads profiled", len(road_order))

# ------------------------------------------------------------------ railway (Delhi - Jaipur - Kota - Ahmedabad - Mumbai)
rail = None
if DO_RAIL:
    pois = {p["name"]: p for p in L["pois"]}
    ROUTE = ["Delhi", "Jaipur", "Kota", "Ahmedabad", "Mumbai"]
    roadcell = ~np.isnan(roadH)
    P = RAIL_P
    s = arclen(P)
    hd = np.unwrap(np.arctan2(np.diff(P[:, 1]), np.diff(P[:, 0])))
    w_ = 5; rr = (s[w_ + 1:] - s[1:-w_]) / np.maximum(np.abs(hd[w_:] - hd[:-w_]), 1e-6)
    stats["rail_min_radius"] = round(float(rr.min()), 1); stats["rail_len"] = round(float(s[-1]), 1)
    ii = (P[:, 1] / CELL).astype(int); jj = (P[:, 0] / CELL).astype(int)
    occ_b = np.zeros((N, N), bool)
    for b in L["buildings"]:
        t_, x, z, rot, y, w, d, var = b; occ_b |= rect_mask(x, z, w, d, 0, 1.0)
    stats["rail_blocked_samples"] = int(occ_b[ii, jj].sum())
    # vertical profile: pins at every road crossing (level crossings), gentle grade elsewhere
    tr = cKDTree(P)
    pins = []; crossings = []; mins = np.full(len(P), -1e9); overpasses = []
    for r in range(len(roads)):
        Q = densify([tuple(q) for q in roads[r]["pts"]], 1.0)
        d, k = tr.query(Q)
        hits = np.where(d < 1.2)[0]
        if len(hits) == 0: continue
        groups = np.split(hits, np.where(np.diff(hits) > 4)[0] + 1)
        for gq in groups:
            qi = gq[np.argmin(d[gq])]; ki = int(k[qi]); x, z = Q[qi]
            dd_, kd = deck_tree.query([x, z])
            if dd_ < 6.0:
                # the road is on a bridge here -> the railway flies over it
                dy = max(p_[2] for br in L["bridges"] for p_ in br["pts"] if math.hypot(p_[0] - x, p_[1] - z) < 8.0)
                lo, hi = max(0, ki - 6), min(len(P), ki + 7)
                mins[lo:hi] = np.maximum(mins[lo:hi], dy + 6.2)
                overpasses.append({"road": r, "x": round(float(x), 2), "z": round(float(z), 2), "deck": round(float(dy), 2)})
                continue
            ci, cj = int(round(z / CELL)), int(round(x / CELL))
            hy = float(roadH[ci, cj]) if not np.isnan(roadH[ci, cj]) else float(h_at(x, z))
            pins.append((ki, hy))
            a = Q[max(0, qi - 2)]; b = Q[min(len(Q) - 1, qi + 2)]
            crossings.append({"road": r, "x": round(float(x), 2), "z": round(float(z), 2), "y": round(hy, 2),
                              "s": round(float(s[ki]), 1), "dir": round(math.atan2(b[0] - a[0], b[1] - a[1]), 3)})
    # one candidate per index (a junction can produce two hits): average; dedupe crossings within 5 m
    order_ = np.argsort([c["s"] for c in crossings]); crossings = [crossings[i] for i in order_]
    pins = sorted(pins)
    cand = []   # [ki, y, [crossing dicts]]
    for (ki, hy), c in zip(sorted(pins), crossings):
        if cand and (ki - cand[-1][0] <= 3):
            cand[-1][1] = (cand[-1][1] * len(cand[-1][2]) + hy) / (len(cand[-1][2]) + 1); cand[-1][2].append(c)
        else: cand.append([ki, hy, [c]])
    wet = np.array([h_at(x, z, H0) < 0.45 for x, z in P])
    mins = np.where(wet, np.maximum(mins, 3.2), mins)
    GR = 0.06; CLR = 6.5
    base = profile(P, [], win=70.0)
    base = np.maximum(base, mins)
    # DP over crossings: each is a level crossing (rail = road y) or the rail bridges over the road (y + CLR)
    opts = [[(c[1], 0), (c[1] + CLR, 1)] for c in cand]
    if cand:
        INF = 1e18
        def tcost(y0, s0, y1, s1):
            g = abs(y1 - y0) / max(s1 - s0, 1e-6)
            return 0.0 if g <= GR else 1e4 * (g - GR) * (s1 - s0)
        cost = [[abs(o[0] - base[cand[0][0]]) + 2.0 * o[1] + tcost(base[0], 0, o[0], s[cand[0][0]]) for o in opts[0]]]
        back = [[0, 0]]
        for n in range(1, len(cand)):
            row, br = [], []
            for o in opts[n]:
                best, bi = INF, 0
                for m, q in enumerate(opts[n - 1]):
                    v = cost[-1][m] + tcost(q[0], s[cand[n - 1][0]], o[0], s[cand[n][0]])
                    if v < best: best, bi = v, m
                row.append(best + abs(o[0] - base[cand[n][0]]) + 2.0 * o[1]); br.append(bi)
            cost.append(row); back.append(br)
        ch = [int(np.argmin(cost[-1]))]
        for n in range(len(cand) - 1, 0, -1): ch.append(back[n][ch[-1]])
        ch = ch[::-1]
    else: ch = []
    thin = []; crossings = []
    for c, k_ in zip(cand, ch):
        ki = c[0]
        if k_ == 0:
            thin.append((ki, float(c[1])))
            cc = dict(c[2][0]); cc["y"] = round(float(c[1]), 2); cc["roads"] = [q["road"] for q in c[2]]; crossings.append(cc)
        else:
            lo, hi = max(0, ki - 7), min(len(P), ki + 8)
            mins[lo:hi] = np.maximum(mins[lo:hi], c[1] + CLR)
            for q in c[2]: overpasses.append({"road": q["road"], "x": q["x"], "z": q["z"], "deck": round(float(c[1]), 2)})
    for _ in range(2):        # make the minimum heights grade-feasible (no steps between overlapping overpasses)
        for i in range(1, len(P)): mins[i] = max(mins[i], mins[i - 1] - GR * (s[i] - s[i - 1]))
        for i in range(len(P) - 2, -1, -1): mins[i] = max(mins[i], mins[i + 1] - GR * (s[i + 1] - s[i]))
    py = profile(P, thin, win=60.0, gmax=GR, fade=60.0)
    for it in range(6):   # raise to the minimum heights (bridges / overpasses), keeping level crossings exact
        low = np.where(py < mins - 0.05)[0]
        if len(low) == 0: break
        pinned = dict(thin)
        for i in low:
            if int(i) not in pinned: pinned[int(i)] = float(mins[i])
        py = profile(P, sorted(pinned.items()), win=60.0, gmax=GR, fade=60.0)
    stats["rail_overpasses"] = overpasses
    gnd = np.array([h_at(x, z) for x, z in P])
    wet = wet | (py - gnd > 4.0)          # elevated (bridge / viaduct) samples: no embankment fill under them
    # tidy: no isolated short ground / elevated islands (< 12 m) -> continuous viaducts
    wet = ndimage.binary_closing(wet, structure=np.ones(13, bool)) | wet
    wet = ndimage.binary_opening(wet, structure=np.ones(5, bool)) | (np.array([h_at(x, z, H0) < 0.45 for x, z in P]))
    # make the rail own its corridor: bed half-width 3.2 m, shoulder 7 m (cuts and embankments graded later)
    railH = np.full((N, N), np.nan); rail_own = np.zeros((N, N), bool)
    keep = ~wet
    runs = np.split(np.arange(len(P)), np.where(np.diff(keep.astype(int)) != 0)[0] + 1)
    protect_rail = (anchor & ~bend) | water | written     # never re-level a road (crossings share its height)
    # road cells stay owned by the road except exactly at the crossings (same height by construction)
    for run in runs:
        if not keep[run[0]] or len(run) < 2: continue
        write_corridor(P[run], py[run] - 0.35, 2.8, 1.5, rail_own, railH, protect_rail)
    # trees / rocks / vehicles off the corridor
    def off(lst, rad):
        keep_ = []
        for o in lst:
            d_, _ = tr.query([o[0], o[1]])
            if d_ > rad: keep_.append(o)
        return keep_
    nt, nr, nv = len(L["trees"]), len(L["rocks"]), len(L["vehicles"])
    L["trees"] = off(L["trees"], 7.0); L["rocks"] = off(L["rocks"], 6.0)
    moved = 0
    for v in L["vehicles"]:
        d_, k_ = tr.query([v[0], v[1]])
        if d_ < 9.0:
            # push sideways 12 m
            a = P[max(0, k_ - 1)]; b = P[min(len(P) - 1, k_ + 1)]; t = b - a; t /= np.linalg.norm(t) + 1e-9
            nrm = np.array([-t[1], t[0]]); side = np.sign(np.dot(np.array(v[:2]) - P[k_], nrm)) or 1.0
            v[0] = round(float(P[k_][0] + nrm[0] * side * 12.0), 1); v[1] = round(float(P[k_][1] + nrm[1] * side * 12.0), 1)
            moved += 1
    stats["rail_removed"] = {"trees": nt - len(L["trees"]), "rocks": nr - len(L["rocks"]), "vehicles_moved": moved}
    rail = {"name": "VANDE BHARAT", "pts": [[round(float(x), 2), round(float(z), 2), round(float(y), 2)] for (x, z), y in zip(P, py)],
            "crossings": crossings, "overpasses": overpasses, "elevated": [int(v) for v in wet], "stations": [{"name": n, "x": pois[n]["x"], "z": pois[n]["z"],
            "s": round(float(s[int(tr.query([pois[n]["x"], pois[n]["z"]])[1])]), 1)} for n in ROUTE]}
    stats["rail_crossings"] = len(crossings); stats["rail_bridge_samples"] = int(wet.sum())
    log("rail", stats["rail_len"], "m, crossings", len(crossings), "min radius", stats["rail_min_radius"], "blocked", stats["rail_blocked_samples"])
    written |= rail_own

# ------------------------------------------------------------------ final grading: banks of roads / rail cuts
fixed2 = (anchor & ~bend) | written | water
band = ndimage.binary_dilation(written, iterations=9) & ~fixed2      # ~23 m banks either side
Hb_ = H.copy()
log("bank harmonic cells", harmonic(H, band))
# cap: banks may re-grade a little, never reshape a mountain (seen: -58.9 / +47.7 m)
dH_ = H - Hb_
cap_ = np.full(H.shape, 80.0)     # (banks repair road-cut walls; a cap only preserved the walls)
H[:] = Hb_ + np.clip(dH_, -cap_, cap_)
stats["bank_capped_cells"] = int((np.abs(dH_) > cap_).sum())
floor_land(H)
smooth_in(H, (band | (town & ~anchor)) & ~fixed2 & ~ndimage.binary_dilation(written, iterations=1), 1.0, 2)
floor_land(H)
stats["grade_after"] = grade_stat(H)
diff = H - H0
stats["moved_cells_gt_0.5m"] = int((np.abs(diff) > 0.5).sum())
stats["max_lower"] = round(float(diff.min()), 2); stats["max_raise"] = round(float(diff.max()), 2)
bld_err = [abs(h_at(b[1], b[2]) - h_at(b[1], b[2], H0)) for b in L["buildings"]]
stats["building_ground_err_max"] = round(float(max(bld_err)), 3)
log(json.dumps(stats))

# ---- bridge decks: the ground under a deck may never rise above it (harmonic / smoothing passes can lift it)
nclamp = 0
enddisc = np.zeros((N, N), bool)
for br in L["bridges"]:
    for end in (br["pts"][0], br["pts"][-1]):
        r = br["w"] / 2 + 3.0
        enddisc |= ((XX - end[0]) ** 2 + (ZZ - end[1]) ** 2 <= r * r) & ~water
for br in L["bridges"]:
    D3 = np.array(br["pts"], float)
    Q = []
    for a, b in zip(D3[:-1], D3[1:]):
        n_ = max(1, int(math.hypot(b[0] - a[0], b[1] - a[1]) / 0.5))
        for t in np.linspace(0, 1, n_ + 1): Q.append(a + (b - a) * t)
    Q = np.array(Q); tq = cKDTree(Q[:, :2]); r_ = br["w"] / 2 + CELL * 1.5
    x0, z0 = Q[:, :2].min(0) - r_; x1, z1 = Q[:, :2].max(0) + r_
    j0, j1 = max(0, int(x0 / CELL)), min(N - 1, int(x1 / CELL) + 1); i0, i1 = max(0, int(z0 / CELL)), min(N - 1, int(z1 / CELL) + 1)
    sub = np.stack([XX[i0:i1 + 1, j0:j1 + 1].ravel(), ZZ[i0:i1 + 1, j0:j1 + 1].ravel()], 1)
    dd, kk = tq.query(sub)
    m = dd <= r_
    blk = H[i0:i1 + 1, j0:j1 + 1].ravel()
    lim = Q[kk, 2] - 0.02
    hit = m & (blk > lim) & ~enddisc[i0:i1 + 1, j0:j1 + 1].ravel()
    nclamp += int(hit.sum()); blk[hit] = lim[hit]
    H[i0:i1 + 1, j0:j1 + 1] = blk.reshape(i1 - i0 + 1, j1 - j0 + 1)
H[enddisc] = H0[enddisc]      # bridge ends meet the deck exactly (as baked)
stats["bridge_ground_clamped"] = nclamp; log("bridge ground clamped", nclamp)
# ------------------------------------------------------------------ write height
mn, mx_ = float(H.min()), float(H.max())
q = np.clip(np.round((H - mn) / (mx_ - mn) * 65535.0), 0, 65535).astype("<u2")
with open(os.path.join(MAP, "bharat_h.bin"), "wb") as f:
    f.write(b"GXHM"); f.write(struct.pack("<I", N)); f.write(struct.pack("<fff", CELL, mn, mx_)); f.write(q.tobytes())
for p in L["pois"]: p["y"] = round(float(h_at(p["x"], p["z"])), 2)
for lm in L["landmarks"]:
    if "y" in lm: lm["y"] = round(float(h_at(lm["x"], lm["z"])), 2)
if rail is not None: L["rail"] = rail
json.dump(L, open(os.path.join(MAP, "bharat_layout.json"), "w", encoding="utf-8"), separators=(",", ":"), ensure_ascii=False)
json.dump(stats, open(os.path.join(MAP, "..", "..", "polish_stats.json") if False else "/tmp/polish_stats.json", "w"), indent=1)

# ------------------------------------------------------------------ colour maps
def slope_of(HH):
    sx = ndimage.sobel(HH, 1) / (8 * CELL); sz = ndimage.sobel(HH, 0) / (8 * CELL); return np.sqrt(sx * sx + sz * sz)
for name, CN in (("bharat_color.jpg", None), ("bharat_mini.jpg", None)):
    path = os.path.join(MAP, name)
    im = cv2.imread(path, cv2.IMREAD_COLOR)            # BGR uint8
    CN = im.shape[0]; sc = CN / S
    up = CN / N
    rw_old = np.clip((ndimage.zoom(slope_of(H0), up, order=1)[:CN, :CN] - 0.38) * 3.5, 0, 1).astype(np.float32)
    rw_new = np.clip((ndimage.zoom(slope_of(H), up, order=1)[:CN, :CN] - 0.38) * 3.5, 0, 1).astype(np.float32)
    # painted features (roads, buildings, landmarks, water on the minimap) stay untouched
    feat = Image.new("L", (CN, CN), 0); dr = ImageDraw.Draw(feat)
    for rd in roads:
        dr.line([(p[0] * sc, p[1] * sc) for p in rd["pts"]], fill=255, width=max(1, int((rd["w"] + 6) * sc)), joint="curve")
    for b in L["buildings"]:
        t_, x, z, rot, y, w, d, var = b; m = 3.0
        dr.rectangle([(x - w / 2 - m) * sc, (z - d / 2 - m) * sc, (x + w / 2 + m) * sc, (z + d / 2 + m) * sc], fill=255)
    for lm in L["landmarks"]:
        w2, d2 = lm.get("w", 20) / 2 + 2, lm.get("d", 20) / 2 + 2
        dr.rectangle([(lm["x"] - w2) * sc, (lm["z"] - d2) * sc, (lm["x"] + w2) * sc, (lm["z"] + d2) * sc], fill=255)
    for br in L["bridges"]:
        dr.line([(p[0] * sc, p[1] * sc) for p in br["pts"]], fill=255, width=max(1, int((br["w"] + 4) * sc)))
    featm = np.array(feat) > 0
    wat = ndimage.zoom((H0 < 0.45).astype(np.float32), up, order=1)[:CN, :CN] > 0.5
    keepm = featm | (wat if "mini" in name else np.zeros_like(wat))
    # local ground colour: normalized convolution over non-rock, non-feature pixels
    imf = im.astype(np.float32)
    wgt = ((rw_old < 0.05) & ~featm).astype(np.float32)
    k = int(CN / 2000 * 34) | 1
    num = cv2.GaussianBlur(imf * wgt[..., None], (0, 0), k / 3.0); den = cv2.GaussianBlur(wgt, (0, 0), k / 3.0)
    ground = num / np.maximum(den[..., None], 1e-3)
    # remove old rock paint (rock = (0.50,0.48,0.45) mixed by rw_old) and re-apply with rw_new
    rock = np.array([0.45, 0.48, 0.50], np.float32) * 255   # BGR
    # recover the pre-rock colour where possible; where rw_old ~ 1 use the neighbourhood ground colour
    rec = np.where(rw_old[..., None] < 0.95, (imf - rock * rw_old[..., None]) / np.maximum(1 - rw_old[..., None], 0.05), ground)
    blend = np.clip(rw_old * 1.6, 0, 1)[..., None]            # partial rock -> trust the neighbourhood more
    base = rec * (1 - blend) + ground * blend
    base = np.where((rw_old > 0.02)[..., None], base, imf)
    # gentle texture so the in-painted band is not flat
    rng = np.random.default_rng(7)
    nz = cv2.GaussianBlur(rng.standard_normal((CN, CN)).astype(np.float32), (0, 0), max(1.0, CN / 2000 * 3)) * 0.0
    out = base * (1 - rw_new[..., None]) + (rock * (0.92 + 0.08 * nz[..., None])) * rw_new[..., None]
    if rail is not None:
        rimg = Image.new("L", (CN, CN), 0); rd_ = ImageDraw.Draw(rimg)
        rp = [(p[0] * sc, p[1] * sc) for p in rail["pts"]]
        rd_.line(rp, fill=255, width=max(2, int(6.4 * sc)), joint="curve")
        bed = cv2.GaussianBlur(np.array(rimg).astype(np.float32) / 255.0, (0, 0), max(0.6, sc * 0.6))
        ballast = np.array([0.43, 0.45, 0.47], np.float32) * 255
        if "mini" in name: ballast = np.array([40, 40, 150], np.float32)    # rail drawn red-brown on the minimap
        out = out * (1 - bed[..., None]) + ballast * bed[..., None]
        featm |= np.array(rimg) > 0
    out = np.where(keepm[..., None] & ~(np.array(rimg) > 0 if rail is not None else np.zeros_like(keepm))[..., None], imf, out)
    cv2.imwrite(path, np.clip(out, 0, 255).astype(np.uint8), [cv2.IMWRITE_JPEG_QUALITY, 90 if "mini" not in name else 92])
    log("repainted", name, CN)
print("POLISH_DONE")
