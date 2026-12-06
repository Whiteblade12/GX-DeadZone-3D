#!/usr/bin/env python3
"""GX Studio - Bharat Battle Royale v7 asset baker.

Bakes CC0 GLBs (Kenney Car/Watercraft/Graveyard kits, KayKit Halloween Bits,
Quaternius Public Transport / Animated Tanks / Ultimate Monsters / Zombie kit)
plus procedural Indian vehicles (tempo, motorcycle) and the GX shop kiosk into
the engine's static mesh format (.gxm, magic STXM, 11 floats/vert).

Output: <out>/models/*.gxm and <out>/models/v7_meta.json (wheel layouts etc).
Engine convention: +Y up, vehicle forward = +Z, ground at y = 0.
"""
import json, os, re, struct, sys
import numpy as np
import trimesh

SRC = sys.argv[1] if len(sys.argv) > 1 else "/workspaces/v7bake/glb"
OUT = sys.argv[2] if len(sys.argv) > 2 else "/workspaces/v7bake/out"
os.makedirs(f"{OUT}/models", exist_ok=True)
META = {"vehicles": {}, "props": {}}


def srgb(c):
    c = np.clip(np.asarray(c, dtype=np.float64), 0, 1)
    return np.where(c <= 0.0031308, c * 12.92, 1.055 * np.power(c, 1 / 2.4) - 0.055)


def save_gxm(name, P, N, C):
    uv = np.zeros((len(P), 2), dtype=np.float32)
    v = np.hstack([P, N, C, uv]).astype("<f4")
    with open(f"{OUT}/models/{name}", "wb") as f:
        f.write(struct.pack("<II", 0x4D585453, len(v)))
        f.write(v.tobytes())
    print(f"  {name}: {len(v)//3} tris, {os.path.getsize(f'{OUT}/models/{name}')//1024} KB")


# ---------------------------------------------------------------- GLB loading
def load_parts(fname, palette=None, linear_factors=True):
    """Returns list of dict(node, mat, V(n,3), F(m,3), FC(m,3))."""
    s = trimesh.load(f"{SRC}/{fname}", force="scene")
    out = []
    for nn in s.graph.nodes_geometry:
        m4, gn = s.graph[nn]
        g = s.geometry[gn].copy()
        g.apply_transform(m4)
        fc = np.full((len(g.faces), 3), 0.6)
        mat = getattr(g.visual, "material", None)
        mname = getattr(mat, "name", "") or ""
        got = False
        # textured (Kenney colormap) -> sample per vertex
        try:
            if getattr(g.visual, "uv", None) is not None and mat is not None and \
                    (getattr(mat, "baseColorTexture", None) is not None or getattr(mat, "image", None) is not None):
                cv = g.visual.to_color()
                vc = np.asarray(cv.vertex_colors)
                if vc.ndim == 2 and len(vc) == len(g.vertices):
                    vc = vc[:, :3] / 255.0
                    fc = (vc[g.faces[:, 0]] + vc[g.faces[:, 1]] + vc[g.faces[:, 2]]) / 3
                    got = True
        except Exception:
            pass
        if not got and mat is not None:
            bc = getattr(mat, "baseColorFactor", None)
            if bc is not None:
                bc = np.asarray(bc, dtype=np.float64).reshape(-1)[:3]
                if bc.max() > 1.0:
                    bc = bc / 255.0
                    fc[:] = bc
                else:
                    fc[:] = srgb(bc) if linear_factors else bc
                got = True
        if palette is not None:
            fc = palette(nn, mname, fc, np.asarray(g.vertices), np.asarray(g.faces))
        out.append(dict(node=nn, mat=mname, V=np.asarray(g.vertices, dtype=np.float64),
                        F=np.asarray(g.faces), FC=np.asarray(fc, dtype=np.float64)))
    return out


def orient(V, fwd):
    x, y, z = V[:, 0], V[:, 1], V[:, 2]
    if fwd == "+z": return np.column_stack([x, y, z])
    if fwd == "-z": return np.column_stack([-x, y, -z])
    if fwd == "+x": return np.column_stack([-z, y, x])
    if fwd == "-x": return np.column_stack([z, y, -x])
    raise ValueError(fwd)


def tris(V, F, FC):
    p0, p1, p2 = V[F[:, 0]], V[F[:, 1]], V[F[:, 2]]
    n = np.cross(p1 - p0, p2 - p0)
    n /= (np.linalg.norm(n, axis=1, keepdims=True) + 1e-12)
    P = np.empty((len(F) * 3, 3)); N = np.empty_like(P); C = np.empty_like(P)
    P[0::3], P[1::3], P[2::3] = p0, p1, p2
    for k in range(3):
        N[k::3] = n; C[k::3] = FC
    return P, N, C


def merge(parts):
    Ps, Ns, Cs = [], [], []
    for p in parts:
        a, b, c = tris(p["V"], p["F"], p["FC"])
        Ps.append(a); Ns.append(b); Cs.append(c)
    return np.vstack(Ps), np.vstack(Ns), np.vstack(Cs)


def bake_vehicle(key, fname, fwd, length, wheel_re=r"(?i)wheel", palette=None, out=None,
                 drop_re=None, linear=True, wheel_mesh="veh_wheel", extra=None, shade_boost=1.0, width=None, height=None):
    parts = load_parts(fname, palette, linear)
    if drop_re:
        parts = [p for p in parts if not re.search(drop_re, p["node"])]
    for p in parts:
        p["V"] = orient(p["V"], fwd)
    allV = np.vstack([p["V"] for p in parts])
    lo, hi = allV.min(0), allV.max(0)
    sc = length / (hi[2] - lo[2])
    sx = width / (hi[0] - lo[0]) if width else sc
    sy = height / (hi[1] - lo[1]) if height else sc
    cx, cz = (lo[0] + hi[0]) / 2, (lo[2] + hi[2]) / 2
    for p in parts:
        p["V"] = np.column_stack([(p["V"][:, 0] - cx) * sx, (p["V"][:, 1] - lo[1]) * sy, (p["V"][:, 2] - cz) * sc])
        p["FC"] = np.clip(p["FC"] * shade_boost, 0, 1)
    body = [p for p in parts if not (wheel_re and re.search(wheel_re, p["node"]))]
    wheels = []
    if wheel_re:
        for p in parts:
            if not re.search(wheel_re, p["node"]): continue
            V = p["V"]
            groups = [V[V[:, 0] < 0], V[V[:, 0] >= 0]] if (V[:, 0].min() < -0.05 and V[:, 0].max() > 0.05) else [V]
            for gv in groups:
                if len(gv) < 8: continue
                c = (gv.min(0) + gv.max(0)) / 2
                r = (gv[:, 1].max() - gv[:, 1].min()) / 2
                wheels.append([round(float(c[0]), 3), round(float(c[1]), 3), round(float(c[2]), 3), round(float(r), 3)])
    if extra is not None:
        body += extra(sc)
    P, N, C = merge(body)
    name = out or f"veh_{key}.gxm"
    save_gxm(name, P.astype(np.float32), N.astype(np.float32), C.astype(np.float32))
    bl, bh = P.min(0), P.max(0)
    META["vehicles"][key] = dict(mesh=name, wheels=sorted(wheels, key=lambda w: (-w[2], w[0])), wheel_mesh=wheel_mesh,
                                 half_w=round(float(max(-bl[0], bh[0])), 3), half_l=round(float(max(-bl[2], bh[2])), 3),
                                 height=round(float(bh[1]), 3))
    print(f"    {key}: L={bh[2]-bl[2]:.2f} W={bh[0]-bl[0]:.2f} H={bh[1]:.2f} wheels={len(wheels)}")
    return parts


# ---------------------------------------------------------------- palettes
def by_mat(table, default=None):
    def f(nn, mn, fc, V, F):
        for k, col in table.items():
            if re.search(k, mn) or re.search(k, nn):
                out = np.empty_like(fc); out[:] = col; return out
        if default is not None:
            out = np.empty_like(fc); out[:] = default; return out
        return fc
    return f


def recolor_body(target, glass=(0.18, 0.30, 0.40), keep_dark=True):
    """Kenney colormap: repaint saturated paint into `target`, keep greys/lights."""
    t = np.array(target)
    def f(nn, mn, fc, V, F):
        out = fc.copy()
        mx, mn_ = out.max(1), out.min(1)
        sat = mx - mn_
        paint = (sat > 0.16) & ~((out[:, 2] > out[:, 0] * 1.12) & (out[:, 2] > 0.65)) & ~((out[:, 0] > 0.7) & (out[:, 1] > 0.55) & (out[:, 2] < 0.3))
        lum = (out[paint] @ np.array([0.3, 0.55, 0.15]))[:, None]
        out[paint] = np.clip(t * (0.55 + lum * 0.9), 0, 1)
        win = (out[:, 2] > out[:, 0] * 1.12) & (out[:, 2] > 0.65)
        out[win] = glass
        return out
    return f


def taxi_palette(nn, mn, fc, V, F):
    """Indian kaali-peeli taxi: black lower body, yellow upper half/roof."""
    out = fc.copy()
    if "body" not in nn: return out
    cy = V[F].mean(1)[:, 1]
    hi = cy > (V[:, 1].min() + 0.55 * (V[:, 1].max() - V[:, 1].min()))
    sat = fc.max(1) - fc.min(1)
    win = (fc[:, 2] > fc[:, 0] * 1.12) & (fc[:, 2] > 0.55)
    paint = (sat > 0.16) & ~win
    out[paint & hi] = (0.98, 0.80, 0.10)
    out[paint & ~hi] = (0.07, 0.07, 0.08)
    out[win] = (0.16, 0.26, 0.34)
    return out


# ---------------------------------------------------------------- procedural builders
def box(c, s, col):
    m = trimesh.creation.box(extents=s); m.apply_translation(c)
    return dict(node="box", mat="", V=np.asarray(m.vertices), F=np.asarray(m.faces), FC=np.tile(col, (len(m.faces), 1)).astype(float))


def cyl(p0, p1, r, col, sections=14):
    m = trimesh.creation.cylinder(radius=r, segment=[p0, p1], sections=sections)
    return dict(node="cyl", mat="", V=np.asarray(m.vertices), F=np.asarray(m.faces), FC=np.tile(col, (len(m.faces), 1)).astype(float))


def ell(c, r, col, sub=2):
    m = trimesh.creation.icosphere(subdivisions=sub, radius=1.0)
    m.vertices = m.vertices * np.array(r) + np.array(c)
    return dict(node="ell", mat="", V=np.asarray(m.vertices), F=np.asarray(m.faces), FC=np.tile(col, (len(m.faces), 1)).astype(float))


def rounded_box(c, s, col, r=0.08):
    try:
        m = trimesh.creation.box(extents=s)
        m = m.subdivide().subdivide()
        # pull toward rounded shape (superellipse)
        v = m.vertices / (np.array(s) / 2)
        k = 6.0
        nrm = np.power(np.sum(np.abs(v) ** k, axis=1), 1 / k)[:, None]
        v = v / nrm
        m.vertices = v * (np.array(s) / 2) + np.array(c)
        return dict(node="rbox", mat="", V=np.asarray(m.vertices), F=np.asarray(m.faces), FC=np.tile(col, (len(m.faces), 1)).astype(float))
    except Exception:
        return box(c, s, col)


def build_tempo():
    """Classic Indian 3-wheeler cargo tempo: green/yellow cab, blue tarp cargo bed."""
    G, Y, BL, K, GL, CH, W = (0.10, 0.48, 0.22), (0.98, 0.78, 0.08), (0.12, 0.33, 0.70), (0.06, 0.06, 0.07), (0.14, 0.24, 0.32), (0.75, 0.76, 0.78), (0.96, 0.95, 0.85)
    P = []
    P.append(box((0, 0.40, -0.25), (1.30, 0.14, 2.75), K))                       # chassis
    P.append(rounded_box((0, 0.86, 0.85), (1.22, 0.78, 0.95), G))                # lower cab (green)
    P.append(rounded_box((0, 1.47, 0.80), (1.26, 0.46, 1.05), Y))                # upper cab (yellow)
    P.append(box((0, 1.74, 0.78), (1.34, 0.08, 1.15), Y))                        # roof lip
    P.append(box((0, 1.38, 1.30), (1.06, 0.40, 0.04), GL))                       # windscreen
    P.append(box((0.64, 1.30, 0.75), (0.03, 0.34, 0.60), GL))                    # side windows
    P.append(box((-0.64, 1.30, 0.75), (0.03, 0.34, 0.60), GL))
    P.append(cyl((0, 0.90, 1.32), (0, 0.90, 1.37), 0.11, W))                     # headlight
    P.append(cyl((0.42, 0.62, 1.32), (0.42, 0.62, 1.35), 0.05, (1.0, 0.62, 0.1)))# indicators
    P.append(cyl((-0.42, 0.62, 1.32), (-0.42, 0.62, 1.35), 0.05, (1.0, 0.62, 0.1)))
    P.append(box((0, 0.66, 1.05), (0.34, 0.10, 0.36), K))                        # front mudguard
    P.append(box((0, 0.37, 1.31), (1.00, 0.10, 0.06), CH))                       # bumper
    # cargo bed
    P.append(box((0, 0.56, -0.75), (1.40, 0.10, 1.75), (0.30, 0.22, 0.14)))       # bed floor (wood)
    for sx in (-0.69, 0.69):
        P.append(box((sx, 0.80, -0.75), (0.04, 0.42, 1.75), G))
    P.append(box((0, 0.80, -1.62), (1.40, 0.42, 0.04), G))
    P.append(box((0, 0.80, 0.11), (1.40, 0.42, 0.04), G))
    P.append(rounded_box((0, 1.30, -0.75), (1.38, 0.62, 1.72), BL))             # tarp
    P.append(box((0, 0.68, -1.66), (0.9, 0.10, 0.03), (0.9, 0.1, 0.08)))         # tail lights bar
    P.append(box((0.5, 0.95, -1.645), (0.30, 0.12, 0.02), Y))                     # "horn ok please" plate
    P.append(cyl((0.30, 0.34, -1.30), (0.30, 0.34, -1.75), 0.05, CH))            # exhaust
    V, F, C = [], [], []
    return P


def build_motorcycle():
    """Royal-style street bike. Wheels drawn by the engine (veh_cwheel)."""
    R, K, CH, M, W, BR = (0.72, 0.06, 0.06), (0.05, 0.05, 0.06), (0.80, 0.80, 0.82), (0.22, 0.22, 0.24), (0.97, 0.96, 0.86), (0.42, 0.26, 0.12)
    zf, zr, r = 0.74, -0.70, 0.33
    P = []
    P.append(ell((0, 0.98, 0.18), (0.17, 0.13, 0.32), R, 3))                      # fuel tank
    P.append(box((0, 0.98, 0.18), (0.035, 0.12, 0.30), (0.95, 0.80, 0.25)))        # tank stripe
    P.append(rounded_box((0, 0.92, -0.32), (0.28, 0.10, 0.62), BR))               # seat
    P.append(box((0, 0.56, 0.06), (0.30, 0.34, 0.40), M))                         # engine block
    for i in range(5):
        P.append(box((0, 0.68 + i * 0.045, 0.20), (0.36, 0.015, 0.16), CH))       # fins
    P.append(cyl((0, 0.85, 0.42), (0, 0.48, -0.05), 0.035, K))                    # down tube
    P.append(cyl((0, 0.95, 0.42), (0, 0.88, -0.52), 0.032, K))                    # top tube
    P.append(cyl((0, 0.88, -0.52), (0, r, zr), 0.03, K))                          # seat stays
    P.append(cyl((0.08, r, zr), (0.08, 0.45, -0.05), 0.028, K))                   # swing arm
    P.append(cyl((-0.08, r, zr), (-0.08, 0.45, -0.05), 0.028, K))
    P.append(cyl((0.18, 0.40, 0.10), (0.18, 0.46, -0.95), 0.045, CH))             # exhaust
    P.append(cyl((0.18, 0.46, -0.95), (0.18, 0.48, -1.02), 0.055, CH))
    for sx in (-0.09, 0.09):
        P.append(cyl((sx, r, zf), (sx, 1.08, 0.52), 0.03, CH))                    # forks
    P.append(cyl((-0.36, 1.13, 0.48), (0.36, 1.13, 0.48), 0.022, CH))             # handlebar
    for sx in (-0.36, 0.36):
        P.append(cyl((sx * 1.0, 1.13, 0.48), (sx * 1.25, 1.13, 0.48), 0.03, K))   # grips
    P.append(ell((0, 1.03, 0.62), (0.11, 0.11, 0.08), CH))                        # headlight shell
    P.append(ell((0, 1.03, 0.68), (0.085, 0.085, 0.03), W))                       # lamp
    P.append(rounded_box((0, r + 0.33, zf + 0.02), (0.16, 0.05, 0.42), R))        # front fender
    P.append(rounded_box((0, r + 0.36, zr - 0.05), (0.18, 0.05, 0.48), R))        # rear fender
    P.append(box((0, 0.74, -1.02), (0.12, 0.05, 0.03), (1.0, 0.1, 0.05)))          # tail light
    return P, [[0.0, r, zf, r], [0.0, r, zr, r]]


def build_kiosk():
    """GX shop terminal: steel kiosk + glowing screen + saffron canopy."""
    S, K, O, G, SC, W = (0.55, 0.57, 0.62), (0.10, 0.11, 0.13), (1.0, 0.55, 0.10), (1.0, 0.82, 0.30), (0.20, 0.85, 1.0), (0.95, 0.95, 0.95)
    P = []
    P.append(box((0, 0.06, 0), (1.6, 0.12, 1.2), K))
    P.append(rounded_box((0, 1.0, -0.15), (1.2, 1.9, 0.7), S))
    P.append(box((0, 1.25, 0.21), (0.85, 0.6, 0.04), SC))      # screen (emissive in engine via color)
    P.append(box((0, 0.72, 0.30), (0.95, 0.06, 0.32), K))      # counter
    P.append(box((0, 1.70, 0.21), (1.0, 0.18, 0.05), O))       # header plate
    P.append(box((0, 2.45, 0.1), (1.9, 0.08, 1.5), O))         # canopy
    P.append(box((0, 2.38, 0.85), (1.9, 0.12, 0.04), G))
    for sx in (-0.88, 0.88):
        P.append(cyl((sx, 0.1, 0.78), (sx, 2.42, 0.78), 0.04, W))
    return P


def proc_vehicle(key, parts, wheels, wheel_mesh="veh_wheel"):
    P, N, C = merge(parts)
    name = f"veh_{key}.gxm"
    save_gxm(name, P.astype(np.float32), N.astype(np.float32), C.astype(np.float32))
    bl, bh = P.min(0), P.max(0)
    META["vehicles"][key] = dict(mesh=name, wheels=wheels, wheel_mesh=wheel_mesh,
                                 half_w=round(float(max(-bl[0], bh[0])), 3), half_l=round(float(max(-bl[2], bh[2])), 3),
                                 height=round(float(bh[1]), 3))
    print(f"    {key}: L={bh[2]-bl[2]:.2f} H={bh[1]:.2f}")


def bake_prop(key, fname, height=None, length=None, fwd="+z", palette=None, linear=True, ground=True):
    parts = load_parts(fname, palette, linear)
    for p in parts:
        p["V"] = orient(p["V"], fwd)
    allV = np.vstack([p["V"] for p in parts])
    lo, hi = allV.min(0), allV.max(0)
    sc = height / (hi[1] - lo[1]) if height else (length / max(hi[0] - lo[0], hi[2] - lo[2]))
    cx, cz = (lo[0] + hi[0]) / 2, (lo[2] + hi[2]) / 2
    for p in parts:
        p["V"] = np.column_stack([(p["V"][:, 0] - cx) * sc, (p["V"][:, 1] - lo[1]) * sc, (p["V"][:, 2] - cz) * sc])
    P, N, C = merge(parts)
    save_gxm(f"{key}.gxm", P.astype(np.float32), N.astype(np.float32), C.astype(np.float32))
    bh = P.max(0); bl = P.min(0)
    META["props"][key] = dict(r=round(float(max(bh[0] - bl[0], bh[2] - bl[2]) / 2), 3), h=round(float(bh[1]), 3))
    return parts, sc


# ================================================================ VEHICLES
print("[1/4] vehicles")
bake_vehicle("sedan", "sedan.glb", "+z", 4.45, width=1.95, height=1.55, palette=recolor_body((0.85, 0.85, 0.88)))
bake_vehicle("sports", "hatchback_sports.glb", "+z", 4.25, width=1.95, height=1.35, palette=recolor_body((0.95, 0.30, 0.05)))
bake_vehicle("taxi", "taxi.glb", "+z", 4.30, width=1.95, height=1.80, palette=taxi_palette)
bake_vehicle("police", "police.glb", "+z", 4.70, width=2.0, height=1.75)
bake_vehicle("truck", "delivery.glb", "+z", 7.20, width=2.5, height=3.1, palette=recolor_body((0.95, 0.45, 0.08)))
bake_vehicle("ambulance", "ambulance.glb", "+z", 5.40, width=2.2, height=2.6)

bus_pal = by_mat({"Material": (0.80, 0.14, 0.10), "Bottom": (0.20, 0.20, 0.22), "Windows": (0.16, 0.26, 0.34),
                  "Details": (0.62, 0.62, 0.64), "Bumper": (0.12, 0.12, 0.13), "Lights": (1.0, 0.92, 0.6),
                  "Top": (0.93, 0.88, 0.74), "Wheel": (0.08, 0.08, 0.08)})
BUS_FWD = os.environ.get("BUS_FWD", "-x")
bake_vehicle("bus", "bus.glb", BUS_FWD, 11.0, width=2.6, height=3.2, wheel_re=r"Wheels", palette=bus_pal)

TANK_FWD = os.environ.get("TANK_FWD", "-x")
def tank_pal(nn, mn, fc, V, F):
    return np.clip(fc * 1.45 + np.array([0.03, 0.04, 0.0]), 0, 1)
tparts = bake_vehicle("tank", "tank.glb", TANK_FWD, 8.6, width=3.8, height=3.0, wheel_re=None, palette=tank_pal)

def boat_pal(nn, mn, fc, V, F):
    out = fc.copy()
    blue = (out[:, 2] > out[:, 0] * 1.3) & (out[:, 2] > 0.45) & (out[:, 1] < 0.6)
    out[blue] = np.clip(out[blue][:, [2, 1, 0]] * np.array([1.0, 0.55, 0.3]) + np.array([0.0, 0.05, 0.0]), 0, 1)  # blue -> saffron/red
    return out
bake_vehicle("boat", "boat_speed_a.glb", "+z", 5.6, width=2.3, height=1.9, wheel_re=None, palette=boat_pal)

cyc_pal = by_mat({"Wheel": (0.07, 0.07, 0.08), "Bike": (0.10, 0.45, 0.85), "Handle": (0.12, 0.12, 0.13), "Material": (0.70, 0.70, 0.72)})
cparts = bake_vehicle("cycle", "bicycle.glb", "+z", 1.85, wheel_re=r"(?i)wheel", palette=cyc_pal, wheel_mesh="veh_cwheel")
# spoked wheel mesh normalised to radius 1 (engine scales by the wheel radius)
fw = [p for p in cparts if re.search("(?i)frontwheel", p["node"])][0]
V = fw["V"]; c = (V.min(0) + V.max(0)) / 2; r = (V[:, 1].max() - V[:, 1].min()) / 2
fw2 = dict(fw); fw2["V"] = (V - c) / r
P, N, C = merge([fw2]); save_gxm("veh_cwheel.gxm", P.astype(np.float32), N.astype(np.float32), C.astype(np.float32))

arm_pal = None
bake_vehicle("armored", "vehicle_pickup_armored.glb", os.environ.get("ARM_FWD", "+z"), 5.4, width=2.45, height=2.0, wheel_re=r"(?i)wheel")
proc_vehicle("tempo", build_tempo(), [[0.0, 0.32, 1.05, 0.32], [-0.62, 0.32, -0.95, 0.32], [0.62, 0.32, -0.95, 0.32]])
mp, mw = build_motorcycle()
proc_vehicle("moto", mp, mw, wheel_mesh="veh_cwheel")

# ================================================================ RAKSHAS (2 parts: body + club)
print("[2/4] rakshas")
def rak_pal(nn, mn, fc, V, F):
    cen = V[F].mean(1)
    y = (cen[:, 1] - V[:, 1].min()) / (np.ptp(V[:, 1]) + 1e-9)
    if re.search("(?i)weapon", nn):
        out = np.empty_like(fc); out[:] = (0.30, 0.20, 0.12)
        spikes = y > 0.0
        # iron spikes on the club head: faces far from the club axis
        d = np.linalg.norm(cen[:, [0, 2]] - cen[:, [0, 2]].mean(0), axis=1)
        out[d > np.percentile(d, 70)] = (0.55, 0.55, 0.58)
        return out
    # skin: deep blue-black rakshasa skin with red chest + bone horns/tusks (top-most & spiky)
    p0, p1, p2 = V[F[:, 0]], V[F[:, 1]], V[F[:, 2]]
    n = np.cross(p1 - p0, p2 - p0); n /= np.linalg.norm(n, axis=1, keepdims=True) + 1e-12
    out = np.empty_like(fc)
    base = np.array([0.16, 0.20, 0.42])
    out[:] = base * (0.75 + 0.5 * y[:, None])
    cxm = 0.5 * (V[:, 0].min() + V[:, 0].max()); hw = 0.5 * np.ptp(V[:, 0])
    torso = np.abs(cen[:, 0] - cxm) < hw * 0.30
    belt = (y > 0.33) & (y < 0.39) & torso
    out[belt] = (0.55, 0.12, 0.06)
    cloth = (y > 0.16) & (y <= 0.33) & torso
    out[cloth] = (0.85, 0.42, 0.05)                    # saffron dhoti
    neck = (y > 0.52) & (y < 0.60) & torso
    out[neck & (np.sin(cen[:, 0] * 18) > 0.3)] = (0.95, 0.75, 0.2)   # gold necklace beads
    tip = (y > 0.88)
    out[tip] = (0.92, 0.88, 0.74)                      # bone horns
    zf = cen[:, 2] - V[:, 2].min(); front = zf > np.percentile(zf, 93)
    eyes = front & (y > 0.70) & (y < 0.82)
    out[eyes] = (1.0, 0.15, 0.05)                      # ember eyes (emissive in engine)
    return out
rparts, rsc = bake_prop("rakshas_full", "orc_skull.glb", height=4.6, fwd="+z", palette=rak_pal)
body = [p for p in rparts if not re.search("(?i)weapon", p["node"])]
club = [p for p in rparts if re.search("(?i)weapon", p["node"])]
P, N, C = merge(body); save_gxm("rakshas_body.gxm", P.astype(np.float32), N.astype(np.float32), C.astype(np.float32))
if club:
    cv = np.vstack([p["V"] for p in club])
    grip = cv[np.argmax(cv[:, 1])]       # top end of the club = in the fist
    for p in club: p["V"] = p["V"] - grip
    P, N, C = merge(club); save_gxm("rakshas_club.gxm", P.astype(np.float32), N.astype(np.float32), C.astype(np.float32))
    META["props"]["rakshas_club_pivot"] = [round(float(v), 3) for v in grip]

# ================================================================ HAUNTED HOUSE + LOOT PROPS
print("[3/4] haunted props")
hal = {"crypt": (6.0, None), "gravestone": (1.4, None), "grave_a": (1.2, None), "pumpkin_orange_jackolantern": (0.7, None),
       "post_skull": (2.6, None), "lantern_standing": (0.9, None), "coffin": (0.7, None), "arch_gate": (4.6, None),
       "character_ghost": (2.2, None), "fence": (1.1, None), "fire_basket": (0.9, None)}
stone = (0.46, 0.46, 0.50)
def hal_pal(key):
    cols = {"crypt": stone, "gravestone": (0.52, 0.53, 0.56), "grave_a": (0.50, 0.50, 0.52), "pumpkin_orange_jackolantern": (0.95, 0.45, 0.06),
            "post_skull": (0.38, 0.27, 0.18), "lantern_standing": (0.20, 0.20, 0.22), "coffin": (0.30, 0.18, 0.10),
            "arch_gate": (0.18, 0.18, 0.20), "character_ghost": (0.86, 0.92, 1.0), "fence": (0.16, 0.16, 0.18), "fire_basket": (0.22, 0.20, 0.18)}
    def f(nn, mn, fc, V, F):
        g = fc.mean(1)
        # untextured / stripped atlas -> paint by name, keep shading variance
        if np.ptp(g) < 0.05 or np.allclose(fc, 0.6):
            out = np.empty_like(fc); out[:] = cols.get(key, (0.5, 0.5, 0.5))
            if "skull" in nn: out[:] = (0.92, 0.88, 0.76)
            return out
        return fc
    return f
for k, (h, _) in hal.items():
    bake_prop(f"hh_{k}", f"{k}.glb", height=h, palette=hal_pal(k))
bake_prop("stash_chest", "chest_special.glb", length=1.15, palette=None)
kp = build_kiosk(); P, N, C = merge(kp); save_gxm("shop_kiosk.gxm", P.astype(np.float32), N.astype(np.float32), C.astype(np.float32))

with open(f"{OUT}/models/v7_meta.json", "w") as f:
    json.dump(META, f, indent=1)
print("[4/4] meta written")

