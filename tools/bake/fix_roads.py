"""v10.1 road network repair pass for the Bharat map (runs after gen_bharat.py on its outputs).

The v10 baker left three classes of defects that players could see:
  * dead-end roads   - JSON down-sampling dropped junction end points, coastal town streets ran into the sea,
                       town ring roads were cut at the coast and left dangling;
  * broken bridges   - a bridge was one axis-aligned box spanning the bounding box of the crossing, so diagonal
                       crossings produced giant platforms, decks floated metres above the approach or were buried
                       in the bank, and the same crossing was emitted twice for overlapping roads;
  * bridges on land  - shallow pond cells (<0.8 m) on dry roads created decks with no water under them.

This pass rebuilds the network from the final heightfield:
  1. trims road ends that stand in water,
  2. snaps every road end exactly onto the centre line of the road it meets,
  3. joins every remaining dead end to the nearest road with a smooth land-only connector that keeps clear of
     buildings / landmarks / walls, or removes the dangling stub back to its last junction,
  4. emits one bridge per real water crossing as a polyline that follows the road ({"road","kind","w","pts":[[x,z,y]]}),
     with a deck profile that starts flush with the approach road, rises to >= 1.7 m over the water at <= 10 %
     grade, and never dips into the bank,
  5. clears trees / rocks that a new connector runs over.
Usage: python3 fix_roads.py <assets_dir>
"""
import json, math, sys
import numpy as np

A = sys.argv[1] if len(sys.argv) > 1 else "assets"
LP = A + "/map/bharat_layout.json"
L = json.load(open(LP, encoding="utf-8"))
raw = open(A + "/map/bharat_h.bin", "rb").read()
N = int(np.frombuffer(raw[:8], np.uint32)[1]); CELL, MN, MX = [float(v) for v in np.frombuffer(raw[8:20], np.float32)]
H = np.frombuffer(raw[20:20 + N * N * 2], np.uint16).reshape(N, N).astype(np.float64) / 65535 * (MX - MN) + MN
S = float(L["size"])

WET = 0.9          # road centre below this -> needs a deck (RoadMeshes hides ribbons below 0.75)
LAND = 1.2         # solid ground for abutments / connectors
CLEAR = 1.7        # deck height over the water (low causeway-style decks: junctions on decks stay step-free)
GRADE = 0.10       # max approach grade (vehicles)
STEP = 3.0


def h(x, z):
    fx, fz = x / CELL, z / CELL
    if fx < 0 or fz < 0 or fx >= N - 1 or fz >= N - 1:
        return -12.0
    i, j = int(fx), int(fz); tx, tz = fx - i, fz - j
    a = H[j, i] + (H[j, i + 1] - H[j, i]) * tx; b = H[j + 1, i] + (H[j + 1, i + 1] - H[j + 1, i]) * tx
    return float(a + (b - a) * tz)


def hw_of(k): return 4.6 if k == 0 else (3.3 if k == 1 else 3.8)


def resample(p, step=STEP):
    p = np.asarray(p, float)
    seg = np.hypot(*(np.diff(p, axis=0)).T); s = np.concatenate([[0], np.cumsum(seg)])
    if s[-1] < 1e-6:
        return p[:1]
    n = max(2, int(math.ceil(s[-1] / step)) + 1)
    t = np.linspace(0, s[-1], n)
    return np.stack([np.interp(t, s, p[:, 0]), np.interp(t, s, p[:, 1])], 1)


def proj(e, q):
    a = q[:-1]; b = q[1:]; ab = b - a
    t = np.clip(((e - a) * ab).sum(1) / ((ab * ab).sum(1) + 1e-9), 0, 1)
    pr = a + ab * t[:, None]; d = np.hypot(*(pr - e).T); k = int(d.argmin())
    return float(d[k]), pr[k], k


roads = [[r["kind"], resample(r["pts"])] for r in L["roads"]]
stats = {}

# ---------------------------------------------------------------- obstacles for connectors
OBST = []   # (x, z, radius)
for b in L["buildings"]:
    OBST.append((b[1], b[2], 0.5 * math.hypot(b[5], b[6]) + 1.0))
for lm in L["landmarks"]:
    OBST.append((lm["x"], lm["z"], 0.5 * math.hypot(lm.get("w", 20), lm.get("d", 20)) + 2.0))
for w in L["walls"]:
    n = max(2, int(math.hypot(w[2] - w[0], w[3] - w[1]) / 3))
    for t in np.linspace(0, 1, n):
        OBST.append((w[0] + (w[2] - w[0]) * t, w[1] + (w[3] - w[1]) * t, 1.0))
OBST = np.array(OBST)


def path_ok(pts, hw):
    for x, z in pts:
        if h(x, z) < LAND or not (6 < x < S - 6 and 6 < z < S - 6):
            return False
    d = np.hypot(OBST[:, 0][None] - pts[:, 0][:, None], OBST[:, 1][None] - pts[:, 1][:, None])
    if (d < OBST[:, 2][None] + hw).any():
        return False
    ys = np.array([h(x, z) for x, z in pts])
    if len(ys) > 1 and (np.abs(np.diff(ys)) / STEP).max() > 0.35:    # no cliffs
        return False
    return True


# ---------------------------------------------------------------- 1. trim ends standing in water
trim = 0
for r in roads:
    p = r[1]
    i0, i1 = 0, len(p)
    while i0 < i1 and h(*p[i0]) < LAND: i0 += 1
    while i1 > i0 and h(*p[i1 - 1]) < LAND: i1 -= 1
    if i0 or i1 < len(p): trim += 1
    r[1] = p[i0:i1]
roads = [r for r in roads if len(r[1]) >= 4]
stats["ends_trimmed_from_water"] = trim

# ---------------------------------------------------------------- 2. exact snapping of near junctions
def snap_all(tol=7.0):
    n = 0
    for ri, r in enumerate(roads):
        for end in (0, -1):
            e = r[1][end]
            best = None
            for rj, (k2, q) in enumerate(roads):
                if rj == ri: continue
                d, pr, _ = proj(e, q)
                lim = hw_of(k2) + tol
                if d < lim and (best is None or d < best[0]): best = (d, pr)
            if best is None or best[0] < 0.3: continue
            seg = np.array([e, best[1]])
            ext = resample(seg, 2.0)[1:]
            if end == -1: r[1] = np.concatenate([r[1], ext])
            else: r[1] = np.concatenate([ext[::-1], r[1]])
            n += 1
    return n
stats["ends_snapped"] = snap_all()


def is_connected(ri, end):
    p = roads[ri][1]; e = p[end]
    if np.hypot(*(p[0] - p[-1])) < 3.0: return True          # closed ring
    for rj, (k2, q) in enumerate(roads):
        if rj == ri: continue
        if proj(e, q)[0] <= 0.6: return True
    return False


# ---------------------------------------------------------------- 3. connect or prune dead ends
def connector(ri, end):
    k, p = roads[ri]
    e = p[end]; inner = p[1] if end == 0 else p[-2]
    t = e - inner; t /= (np.linalg.norm(t) + 1e-9)
    hw = hw_of(k)
    own_s = np.concatenate([[0], np.cumsum(np.hypot(*np.diff(p, axis=0).T))])
    best = None
    for rj, (k2, q) in enumerate(roads):
        for qi in range(0, len(q), 2):
            target = q[qi]
            if rj == ri:
                s_e = own_s[0] if end == 0 else own_s[-1]
                if abs(own_s[qi] - s_e) < 80: continue
            v = target - e; L_ = float(np.hypot(*v))
            if L_ < 2 or L_ > 75: continue
            cosang = float(np.dot(v / L_, t))
            if cosang < -0.2: continue                      # do not U-turn
            score = L_ * (1.6 - cosang)
            if best is not None and score >= best[0]: continue
            ctrl = e + t * min(L_ * 0.45, 18.0)
            ts = np.linspace(0, 1, max(3, int(L_ / 2.0)))[:, None]
            curve = (1 - ts) ** 2 * e + 2 * (1 - ts) * ts * ctrl + ts ** 2 * target
            path = None
            for cand in (curve, resample(np.array([e, target]), 2.0)):
                # ignore the obstacle test on the first/last 4 m (they sit on existing roads)
                core = cand[2:-2] if len(cand) > 5 else cand
                if path_ok(core, hw + 0.5): path = cand; break
            if path is not None:
                best = (score, path, rj)
    return best


def junction_positions(ri):
    k, p = roads[ri]
    js = []
    for i, pt in enumerate(p):
        for rj, (k2, q) in enumerate(roads):
            if rj == ri: continue
            if proj(pt, q)[0] <= hw_of(k2) * 0.5:
                js.append(i); break
    return js


conn = pruned = 0
new_roads = []
for _pass in range(2):
    for ri in range(len(roads)):
        for end in (0, -1):
            if len(roads[ri][1]) < 2 or is_connected(ri, end): continue
            c = connector(ri, end)
            if c is not None:
                new_roads.append([roads[ri][0] if roads[ri][0] == 2 else 2, c[1]])
                conn += 1
                # make the extension part of this road so the end is now on the target
                roads.append(new_roads[-1])
stats["dead_ends_connected"] = conn

for ri in range(len(roads)):
    for end in (0, -1):
        if len(roads[ri][1]) < 2 or is_connected(ri, end): continue
        js = junction_positions(ri)
        p = roads[ri][1]
        if not js:
            continue
        if end == -1:
            cut = js[-1]
            stub = len(p) - 1 - cut
            if stub * STEP <= 120: roads[ri][1] = p[:cut + 1]; pruned += 1
        else:
            cut = js[0]
            if cut * STEP <= 120: roads[ri][1] = p[cut:]; pruned += 1
roads = [r for r in roads if len(r[1]) >= 2 and np.hypot(*np.diff(r[1], axis=0).T).sum() >= 6.0]
stats["stubs_pruned"] = pruned
stats["snapped_after_prune"] = snap_all(3.0)

dead = [(ri, end) for ri in range(len(roads)) for end in (0, -1) if not is_connected(ri, end)]
stats["dead_ends_left"] = len(dead)
for ri, end in dead:
    print("  dead end left:", ri, roads[ri][0], np.round(roads[ri][1][end], 1))

# ---------------------------------------------------------------- 4. bridges along the real road polylines
def deck_y_at(pt, skip_road):
    best = None
    for bb in bridges:
        if bb["road"] == skip_road: continue
        Q = np.array(bb["pts"])
        d, pr, kq = proj(pt, Q[:, :2])
        if d < bb["w"] * 0.5 + 0.5:
            a, c = Q[kq], Q[kq + 1]
            f = np.linalg.norm(pr - a[:2]) / (np.linalg.norm(c[:2] - a[:2]) + 1e-9)
            y = a[2] + (c[2] - a[2]) * f
            best = y if best is None else max(best, y)
    return best


def dedupe(p):
    keep = [0]
    for i in range(1, len(p)):
        if np.hypot(*(p[i] - p[keep[-1]])) >= 0.5: keep.append(i)
    if keep[-1] != len(p) - 1: keep[-1] = len(p) - 1
    return p[keep]
roads = [[k, dedupe(p)] for k, p in roads]

bridges = []
runs_all = []
for ri, (k, p) in enumerate(roads):
    q = resample(p, 2.0)
    hs = np.array([h(x, z) for x, z in q])
    wet = hs < WET
    if not wet.any(): continue
    idx = np.where(wet)[0]
    runs = np.split(idx, np.where(np.diff(idx) > 10)[0] + 1)      # land gaps < 20 m are spanned too
    for g in runs:
        a, b = int(g[0]), int(g[-1])
        # abutments: walk out until 3 solid samples (6 m), then 2 m more
        def walk(i, d):
            ok = 0
            while 0 < i < len(q) - 1:
                ok = ok + 1 if hs[i] >= LAND else 0
                if ok >= 3: break
                i += d
            return int(np.clip(i + d, 0, len(q) - 1))
        a = walk(a, -1); b = walk(b, +1)
        if b - a < 2: continue
        runs_all.append((ri, k, q, a, b))
# land-to-land crossings first, then the decks whose end sits on another deck (junction over the water)
# ---- steep river banks: cut a graded approach into the high bank (road cutting) so decks stay <= ~15 %
XX, ZZ = np.meshgrid(np.arange(N) * CELL, np.arange(N) * CELL)
BLD = np.array([(b[1], b[2], 0.5 * math.hypot(b[5], b[6])) for b in L["buildings"]] +
               [(lm["x"], lm["z"], 0.5 * math.hypot(lm.get("w", 20), lm.get("d", 20))) for lm in L["landmarks"]])
MAXG = 0.15
regraded = skipped = 0
def cut_corridor(pts, ys, hw):
    """Lower the terrain to ys along polyline pts (never raises), side slopes ~1:1.2."""
    pts = np.asarray(pts); ys = np.asarray(ys)
    depth = float(np.max([max(0.0, h(x, z) - y) for (x, z), y in zip(pts, ys)] + [0.0]))
    fall = max(6.0, depth * 1.2)
    x0, x1 = pts[:, 0].min() - hw - fall - 3, pts[:, 0].max() + hw + fall + 3
    z0, z1 = pts[:, 1].min() - hw - fall - 3, pts[:, 1].max() + hw + fall + 3
    i0, i1 = max(0, int(x0 / CELL)), min(N, int(x1 / CELL) + 2); j0, j1 = max(0, int(z0 / CELL)), min(N, int(z1 / CELL) + 2)
    sx = XX[j0:j1, i0:i1]; sz = ZZ[j0:j1, i0:i1]
    best_d = np.full(sx.shape, 1e9); best_y = np.zeros(sx.shape)
    for i in range(len(pts) - 1):
        a, c = pts[i], pts[i + 1]; ab = c - a; L2 = float((ab * ab).sum()) + 1e-9
        t = np.clip(((sx - a[0]) * ab[0] + (sz - a[1]) * ab[1]) / L2, 0, 1)
        d = np.hypot(sx - (a[0] + ab[0] * t), sz - (a[1] + ab[1] * t))
        y = ys[i] + (ys[i + 1] - ys[i]) * t
        m = d < best_d; best_d[m] = d[m]; best_y[m] = y[m]
    tt = np.clip((best_d - (hw + 1.5)) / fall, 0, 1); w = 1 - tt * tt * (3 - 2 * tt)
    sub = H[j0:j1, i0:i1]
    H[j0:j1, i0:i1] = np.where(sub > best_y, sub - w * (sub - best_y), sub)

def regrade(ri, k, q, a, b):
    global regraded, skipped
    hs = np.array([h(x, z) for x, z in q])
    if hs[a] < LAND or hs[b] < LAND: return
    s = np.concatenate([[0], np.cumsum(np.hypot(*np.diff(q, axis=0).T))])
    Ls = s[b] - s[a]
    if abs(hs[b] - hs[a]) <= MAXG * Ls: return
    hi_b = hs[b] > hs[a]
    yL = hs[a] if hi_b else hs[b]
    ystar = yL + 0.12 * Ls
    hw = hw_of(k)
    # approach beyond the high end at <= 12 % until it meets the natural ground
    idx = range(b, len(q)) if hi_b else range(a, -1, -1)
    end = b if hi_b else a
    ap_pts, ap_y = [], []
    for i in idx:
        R = ystar + 0.12 * abs(s[i] - s[end])
        ap_pts.append(q[i]); ap_y.append(R)
        if R >= hs[i] or abs(s[i] - s[end]) > 160: break
    # deck span: straight grade from the low end to y*, cut anything above it
    span = list(range(a, b + 1))
    sp_y = [yL + (ystar - yL) * ((s[i] - s[a]) / Ls if hi_b else (s[b] - s[i]) / Ls) - 0.6 for i in span]
    corr = np.array([q[i] for i in span] + ap_pts)
    if len(BLD) and (np.hypot(BLD[:, 0][None] - corr[:, 0][:, None], BLD[:, 1][None] - corr[:, 1][:, None]) < BLD[:, 2][None] + hw + 10).any():
        skipped += 1; return
    if ap_y and ap_y[-1] < hs[idx[0] if False else (len(q) - 1 if hi_b else 0)] - 0.5 and abs(s[(len(q) - 1) if hi_b else 0] - s[end]) <= 160:
        pass
    cut_corridor([q[i] for i in span], sp_y, hw + 1.0)
    cut_corridor(ap_pts, ap_y, hw)
    regraded += 1
for r_ in runs_all:
    regrade(*r_)
stats["banks_regraded"] = regraded; stats["banks_regrade_skipped_buildings"] = skipped
# remaining steep crossings: carry the deck on as a viaduct over the LOW bank until a <= 12 % descent meets the
# ground (stops at junctions - nothing may join a road where it is in the air)
dense_all = [(rj, kj, resample(pj, 2.0)) for rj, (kj, pj) in enumerate(roads)]
def junction_free(ri, k, pt):
    for rj, kj, qj in dense_all:
        if rj == ri: continue
        if abs(qj[:, 0] - pt[0]).min() > 15 or abs(qj[:, 1] - pt[1]).min() > 15: continue
        if proj(pt, qj)[0] < hw_of(kj) + hw_of(k) + 1.5: return False
    return True
viaducts = 0
runs2 = []
for ri, k, q, a, b in runs_all:
    hs = np.array([h(x, z) for x, z in q])
    s = np.concatenate([[0], np.cumsum(np.hypot(*np.diff(q, axis=0).T))])
    Ls = s[b] - s[a]
    new_low = None
    if hs[a] >= LAND and hs[b] >= LAND and abs(hs[b] - hs[a]) > MAXG * Ls:
        hi_b = hs[b] > hs[a]
        yH = max(hs[a], hs[b]); end = b if hi_b else a
        rng_ = range(a - 1, -1, -1) if hi_b else range(b + 1, len(q))
        new_low = None
        for i in rng_:
            D = yH - 0.12 * abs(s[end] - s[i])
            if not junction_free(ri, k, q[i]) or abs(s[i] - s[end]) > 190: break
            if D <= hs[i] + 0.05: new_low = i; break
        if new_low is not None:
            if hi_b: a = new_low
            else: b = new_low
            viaducts += 1
    runs2.append((ri, k, q[a:b + 1], hs[a:b + 1], new_low is not None if 'new_low' in dir() else False))
    new_low = None
runs_all = runs2
runs_all.sort(key=lambda r: (r[3][0] < LAND) + (r[3][-1] < LAND))
for ri, k, seg, sh, viaduct in runs_all:
        s = np.concatenate([[0], np.cumsum(np.hypot(*np.diff(seg, axis=0).T))]); Ls = s[-1]
        landA, landB = sh[0] >= LAND, sh[-1] >= LAND      # an end still in water = junction on another deck
        yA = sh[0] if landA else (deck_y_at(seg[0], ri) or CLEAR)
        yB = sh[-1] if landB else (deck_y_at(seg[-1], ri) or CLEAR)
        lin = yA + (yB - yA) * s / Ls
        if viaduct:              # viaduct: hold the high end level, descend at 12 % toward the low end
            lin = np.maximum(lin, np.maximum(yA - 0.12 * s, yB - 0.12 * (Ls - s)))
        ramp = np.minimum(np.minimum(yA + GRADE * s, yB + GRADE * (Ls - s)), max(CLEAR, min(yA, yB)))
        fade = np.minimum(1.0, np.minimum(s, Ls - s) / 4.0)
        shm = sh.copy(); shm[1:] = np.maximum(shm[1:], sh[:-1]); shm[:-1] = np.maximum(shm[:-1], sh[1:])
        y = np.maximum(np.maximum(lin, ramp), shm + 0.3 * fade)     # local max: no bank bulge between vertices
        for _ in range(4):
            y[1:-1] = np.maximum(y[1:-1], 0.25 * y[:-2] + 0.5 * y[1:-1] + 0.25 * y[2:])
        y[0], y[-1] = yA, yB
        bridges.append({"road": ri, "kind": int(k), "viaduct": bool(viaduct), "w": round(2 * hw_of(k) + (2.8 if k < 2 else 1.2), 2),
                        "len": round(float(Ls), 1), "wet": round(float((sh < WET).mean()), 2),
                        "pts": [[round(float(seg[i][0]), 2), round(float(seg[i][1]), 2), round(float(y[i]), 2)] for i in range(len(seg))]})
stats["viaduct_extensions"] = viaducts
stats["bridges"] = len(bridges)
stats["bridge_len_max"] = max(b["len"] for b in bridges) if bridges else 0

# overlapping decks of two different roads (handled in-game: rails are opened where decks meet)
ov = 0
for i in range(len(bridges)):
    for j in range(i + 1, len(bridges)):
        pi = np.array([[x, z] for x, z, _ in bridges[i]["pts"]]); pj = np.array([[x, z] for x, z, _ in bridges[j]["pts"]])
        d = np.hypot(pi[:, 0][:, None] - pj[:, 0][None], pi[:, 1][:, None] - pj[:, 1][None]).min()
        if d < (bridges[i]["w"] + bridges[j]["w"]) * 0.5: ov += 1
stats["bridge_pairs_touching"] = ov

# rails: open the parapet wherever another road joins / crosses the deck or another deck overlaps it
dense_roads = [(ri, k, resample(p, 2.0)) for ri, (k, p) in enumerate(roads)]
def blocked_by_other(pt, own_road, own_bi):
    for ri, k, q in dense_roads:
        if ri == own_road: continue
        if abs(q[:, 0] - pt[0]).min() > 12 and abs(q[:, 1] - pt[1]).min() > 12: continue
        if proj(pt, q)[0] < hw_of(k) + 1.0: return True
    for bj, bb in enumerate(bridges):
        if bj == own_bi: continue
        Q = np.array([[x, z] for x, z, _ in bb["pts"]])
        if proj(pt, Q)[0] < bb["w"] * 0.5 + 0.3: return True
    return False
gaps = 0
for bi, b in enumerate(bridges):
    Q = np.array([[x, z] for x, z, _ in b["pts"]]); hw = b["w"] * 0.5
    sides = []
    for sgn in (1, -1):
        bits = ""
        for i in range(len(Q) - 1):
            a, c = Q[i], Q[i + 1]; t = (c - a) / (np.linalg.norm(c - a) + 1e-9); nrm = np.array([-t[1], t[0]])
            ok = True
            for f in (0.15, 0.5, 0.85):
                pt = a + (c - a) * f + nrm * hw * sgn
                if blocked_by_other(pt, b["road"], bi): ok = False; break
            bits += "1" if ok else "0"
            gaps += 0 if ok else 1
        sides.append(bits)
    b["railL"], b["railR"] = sides
stats["rail_gaps"] = gaps

# ---------------------------------------------------------------- 5. clear props off the new connectors
newp = np.concatenate([resample(r[1], 2.0) for r in new_roads]) if new_roads else np.zeros((0, 2))
def clear(lst, rad):
    if not len(newp): return lst, 0
    out = []
    for it in lst:
        d = np.hypot(newp[:, 0] - it[0], newp[:, 1] - it[1]).min()
        if d > rad: out.append(it)
    return out, len(lst) - len(out)
L["trees"], nt = clear(L["trees"], 6.5)
L["rocks"], nr = clear(L["rocks"], 6.5)
stats["trees_cleared"] = nt; stats["rocks_cleared"] = nr

L["roads"] = [{"kind": int(k), "w": hw_of(k) * 2, "pts": [[round(float(x), 1), round(float(z), 1)] for x, z in resample(p, 4.0)]}
              for k, p in roads]
# resample(…, 4.0) keeps the exact first/last point, so junction snapping survives the export
L["bridges"] = bridges
L["roadsVersion"] = 101
q16 = np.round((np.clip(H, MN, MX) - MN) / (MX - MN) * 65535).astype(np.uint16)
with open(A + "/map/bharat_h.bin", "wb") as f:
    f.write(raw[:20]); f.write(q16.tobytes()); f.write(raw[20 + N * N * 2:])
with open(LP, "w", encoding="utf-8") as f:
    json.dump(L, f, separators=(",", ":"), ensure_ascii=False)
print("FIX_ROADS", json.dumps(stats))
