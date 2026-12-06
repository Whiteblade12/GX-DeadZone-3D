# GX Studio v9 - Blender procedural tree factory (original, CC0).
# blender -b --python gen_trees.py -- <out_dir> <tree_atlas_base.png>
# Builds 6 Indian species with real branch skeletons + alpha-tested leaf cards:
#   0 neem, 1 peepal, 2 banyan (aerial roots), 3 chir pine, 4 coconut palm, 5 bush
# For each: LOD0 (full), LOD1 (~1/4 tris), LOD2 impostor (2 crossed quads, Cycles-rendered).
# Outputs: models/tree_<sp>_l0.gxm, _l1.gxm, _imp.gxm, textures/tree_atlas.png (+_lo), qa_trees.png
import bpy, math, random, struct, sys, os
from mathutils import Vector

argv = sys.argv[sys.argv.index("--") + 1:] if "--" in sys.argv else []
OUT = argv[0] if argv else "/tmp/trees"
ATLAS_BASE = argv[1] if len(argv) > 1 else "tree_atlas_base.png"
os.makedirs(OUT + "/models", exist_ok=True)
os.makedirs(OUT + "/textures", exist_ok=True)
A = 2048.0
SPECIES = ["neem", "peepal", "banyan", "pine", "palm", "bush"]
BARK = (0.0, 256 / A)           # u0, width
PALMBARK = (256 / A, 256 / A)


def tile_uv(i, inset=5):
    tx = 512 + (i % 3) * 512; ty = (i // 3) * 512
    return ((tx + inset) / A, (ty + inset) / A, (tx + 512 - inset) / A, (ty + 512 - inset) / A)   # u0 v0(top) u1 v1(bottom)


def imp_uv(i):
    tx = 512 + i * 256; ty = 1024
    return ((tx + 1) / A, (ty + 1) / A, (tx + 255) / A, (ty + 511) / A)


class M:
    def __init__(self):
        self.P = []; self.N = []; self.C = []; self.U = []; self.T = []

    def v(self, p, n, c, uv):
        self.P.append(Vector(p)); self.N.append(Vector(n).normalized() if Vector(n).length > 1e-8 else Vector((0, 0, 1)))
        self.C.append(tuple(c)); self.U.append(tuple(uv))
        return len(self.P) - 1

    def tri(self, a, b, c):
        self.T.append((a, b, c))

    def ntris(self):
        return len(self.T)

    def export(self, path):
        with open(path, "wb") as f:
            f.write(struct.pack("<II", 0x4D585453, len(self.T) * 3))
            buf = []
            for t in self.T:
                for i in t:
                    p, n, c, u = self.P[i], self.N[i], self.C[i], self.U[i]
                    buf += [p.x, p.z, -p.y, n.x, n.z, -n.y, c[0], c[1], c[2], u[0], u[1]]
            f.write(struct.pack("<%df" % len(buf), *buf))

    def to_blender(self, name, mat):
        me = bpy.data.meshes.new(name)
        me.from_pydata([tuple(p) for p in self.P], [], [tuple(t) for t in self.T])
        me.update()
        me.color_attributes.new("Col", "FLOAT_COLOR", "CORNER")
        me.uv_layers.new(name="UV")
        col = me.color_attributes["Col"]          # re-fetch: adding layers reallocates attribute storage
        uvl = me.uv_layers["UV"]
        for poly in me.polygons:
            for li in poly.loop_indices:
                vi = me.loops[li].vertex_index
                u = self.U[vi]
                uvl.data[li].uv = (u[0], 1.0 - u[1])
                c = self.C[vi]
                col.data[li].color = (c[0], c[1], c[2], 1.0)
        try:
            me.normals_split_custom_set_from_vertices([tuple(n) for n in self.N])
        except Exception as ex:
            print("custom normals failed", ex)
        ob = bpy.data.objects.new(name, me)
        ob.data.materials.append(mat)
        bpy.context.scene.collection.objects.link(ob)
        return ob


def tube(m, pts, rads, sides, uvr, col, vscale=0.2, ao_base=0.72, ao_h=3.0):
    n = len(pts)
    if n < 2:
        return
    t0 = (pts[1] - pts[0]).normalized()
    ref = Vector((1, 0, 0)) if abs(t0.x) < 0.9 else Vector((0, 1, 0))
    nrm = t0.cross(ref).normalized()
    rings = []; L = 0.0
    for i in range(n):
        if i == 0: t = t0
        elif i == n - 1: t = (pts[i] - pts[i - 1]).normalized()
        else: t = (pts[i + 1] - pts[i - 1]).normalized()
        if i > 0:
            L += (pts[i] - pts[i - 1]).length
            nrm = (nrm - t * nrm.dot(t)).normalized()
        bn = t.cross(nrm)
        ao = min(1.0, ao_base + (1 - ao_base) * max(0.0, pts[i].z) / ao_h)
        cc = (col[0] * ao, col[1] * ao, col[2] * ao)
        ring = []
        for k in range(sides + 1):
            a = 2 * math.pi * k / sides
            d = nrm * math.cos(a) + bn * math.sin(a)
            ring.append(m.v(pts[i] + d * rads[i], d, cc, (uvr[0] + uvr[1] * k / sides, L * vscale)))
        rings.append(ring)
    for i in range(n - 1):
        for k in range(sides):
            a, b, c, d = rings[i][k], rings[i][k + 1], rings[i + 1][k + 1], rings[i + 1][k]
            m.tri(a, b, c); m.tri(a, c, d)


def rvec(r):
    while True:
        v = Vector((r.uniform(-1, 1), r.uniform(-1, 1), r.uniform(-1, 1)))
        if 0.05 < v.length <= 1:
            return v.normalized()


def path(start, d, length, nseg, r, gravity, wobble):
    pts = [start.copy()]; p = start.copy(); d = d.normalized()
    for i in range(nseg):
        d = (d + rvec(r) * wobble + Vector((0, 0, gravity))).normalized()
        p = p + d * (length / nseg); pts.append(p.copy())
    return pts


def point_at(pts, t):
    L = [0.0]
    for i in range(1, len(pts)): L.append(L[-1] + (pts[i] - pts[i - 1]).length)
    s = t * L[-1]
    for i in range(1, len(pts)):
        if L[i] >= s:
            f = (s - L[i - 1]) / max(1e-6, L[i] - L[i - 1])
            return pts[i - 1].lerp(pts[i], f), (pts[i] - pts[i - 1]).normalized()
    return pts[-1], (pts[-1] - pts[-2]).normalized()


def perp(d, r, angle):
    side = d.cross(rvec(r)).normalized()
    return (d * math.cos(angle) + side * math.sin(angle)).normalized()


# --------------------------------------------------------------------------- broadleaf skeleton
class Br:
    def __init__(self, pts, r0, r1, depth):
        self.pts = pts; self.r0 = r0; self.r1 = r1; self.depth = depth

    def rads(self):
        n = len(self.pts)
        return [self.r0 + (self.r1 - self.r0) * (i / (n - 1)) ** 0.8 for i in range(n)]


def broad_skeleton(P, seed):
    r = random.Random(seed)
    brs = []
    trunk = path(Vector((0, 0, -0.35)), Vector((r.uniform(-.06, .06), r.uniform(-.06, .06), 1)), P["trunk_h"] + 0.35, 6, r, 0.0, P["trunk_wob"])
    brs.append(Br(trunk, P["trunk_r"], P["trunk_r"] * 0.55, 0))
    if P.get("extra_trunks"):
        for k in range(P["extra_trunks"]):
            a = k * 2.4 + r.uniform(-.3, .3)
            off = Vector((math.cos(a), math.sin(a), 0)) * P["trunk_r"] * 0.75
            tp = path(Vector((0, 0, -0.35)) + off, Vector((math.cos(a) * .25, math.sin(a) * .25, 1)), P["trunk_h"] * r.uniform(.8, 1.0), 5, r, 0.0, .07)
            brs.append(Br(tp, P["trunk_r"] * 0.55, P["trunk_r"] * 0.3, 0))
    # limbs (+ central leaders that fill the middle of the crown)
    nl = P["limbs"]; nlead = P.get("leaders", 0)
    for k in range(nl + nlead):
        lead = k >= nl
        t = 1.0 if lead else P["limb_t"][0] + (P["limb_t"][1] - P["limb_t"][0]) * (k / max(1, nl - 1))
        base, d0 = point_at(trunk, t)
        az = k * 2.39996 + r.uniform(-.35, .35)
        el = math.radians(r.uniform(4, 16) if lead else r.uniform(*P["limb_ang"]))
        d = Vector((math.cos(az) * math.sin(el), math.sin(az) * math.sin(el), math.cos(el)))
        ln = P["limb_len"] * r.uniform(.8, 1.15) * (1.0 - 0.35 * (t - P["limb_t"][0])) * (0.8 if lead else 1.0)
        lp = path(base, d, ln, 5, r, P["limb_grav"], 0.14)
        rr = P["trunk_r"] * 0.55 * r.uniform(.6, .8)
        limb = Br(lp, rr, rr * 0.3, 1)
        brs.append(limb)
        for j in range(P["twigs"]):
            tt = 0.3 + 0.7 * (j + r.random() * .6) / P["twigs"]
            b2, d2 = point_at(lp, min(.98, tt))
            dd = perp(d2, r, math.radians(r.uniform(30, 60)))
            dd = (dd + Vector((0, 0, P["twig_up"]))).normalized()
            l2 = ln * P["twig_len"] * r.uniform(.7, 1.2)
            brs.append(Br(path(b2, dd, l2, 3, r, P["limb_grav"] * 0.5, .2), rr * 0.32, 0.012, 2))
        # leader continuation
        if P.get("leader", True):
            b2, d2 = point_at(lp, 1.0)
            brs.append(Br(path(b2, d2, ln * P["twig_len"], 3, r, 0.02, .2), rr * 0.3, 0.012, 2))
    return brs


def card(r, p, d, crown_out, size, up_bias=0.25):
    out = crown_out.normalized() if crown_out.length > 1e-4 else Vector((0, 0, 1))
    u = (d * 0.55 + out * 0.6 + Vector((0, 0, up_bias)) + rvec(r) * 0.35).normalized()
    side = u.cross(rvec(r)).normalized()
    base = p - u * size * 0.12
    return [base - side * size * 0.5, base + side * size * 0.5, base + side * size * 0.5 + u * size, base - side * size * 0.5 + u * size]


def emit_cards(m, cards, tile, tint, r, crown=None):
    if not cards:
        return
    cs = [sum(c, Vector()) / 4 for c in cards]
    cen = sum(cs, Vector()) / len(cs) if crown is None else crown[0]
    if crown is None:
        rx = max(.5, (sum((c.x - cen.x) ** 2 for c in cs) / len(cs)) ** .5 * 1.7)
        ry = max(.5, (sum((c.y - cen.y) ** 2 for c in cs) / len(cs)) ** .5 * 1.7)
        rz = max(.5, (sum((c.z - cen.z) ** 2 for c in cs) / len(cs)) ** .5 * 1.7)
    else:
        rx, ry, rz = crown[1]
    u0, v0, u1, v1 = tile
    uvs = [(u0, v1), (u1, v1), (u1, v0), (u0, v0)]
    for c, cc in zip(cards, cs):
        q = Vector(((cc.x - cen.x) / rx, (cc.y - cen.y) / ry, (cc.z - cen.z) / rz))
        rad = min(1.0, q.length)
        ao = 0.5 + 0.5 * rad ** 0.85 + 0.08 * max(-1, min(1, q.z))
        hv = (r.uniform(.93, 1.07), r.uniform(.94, 1.06), r.uniform(.92, 1.05))
        col = (tint[0] * ao * hv[0], tint[1] * ao * hv[1], tint[2] * ao * hv[2])
        idx = []
        for k in range(4):
            qq = Vector(((c[k].x - cen.x) / rx, (c[k].y - cen.y) / ry, (c[k].z - cen.z) / rz + 0.35))
            idx.append(m.v(c[k], qq, col, uvs[k]))
        m.tri(idx[0], idx[1], idx[2]); m.tri(idx[0], idx[2], idx[3])


BROAD = {
    "neem":   dict(trunk_h=2.6, trunk_r=0.21, trunk_wob=.07, limbs=7, limb_t=(.55, 1.0), limb_ang=(28, 70), limb_len=3.0, limb_grav=.03, leaders=2,
                   twigs=5, twig_len=.45, twig_up=.25, cards=8, card_size=1.15, lod1_size=2.0, tile=0, tint=(1.0, 1.0, 1.0)),
    "peepal": dict(trunk_h=3.3, trunk_r=0.25, trunk_wob=.06, limbs=6, limb_t=(.5, 1.0), limb_ang=(18, 55), limb_len=3.6, limb_grav=.04, leaders=2,
                   twigs=5, twig_len=.45, twig_up=.35, cards=7, card_size=1.35, lod1_size=2.3, tile=1, tint=(1.0, 1.02, 0.98)),
    "banyan": dict(trunk_h=2.3, trunk_r=0.55, trunk_wob=.05, limbs=7, limb_t=(.7, 1.0), limb_ang=(58, 82), limb_len=4.6, limb_grav=.035, leaders=2,
                   twigs=6, twig_len=.38, twig_up=.55, cards=8, card_size=1.45, lod1_size=2.5, tile=2, tint=(0.96, 1.0, 0.95),
                   extra_trunks=3, roots=14),
    "bush":   None,
}


def build_broad(sp, seed, lod):
    P = BROAD[sp]
    r = random.Random(seed * 7 + lod)
    rs = random.Random(seed)
    brs = broad_skeleton(P, seed)
    m = M()
    bark = (0.95, 0.92, 0.88) if sp != "peepal" else (1.05, 1.02, 0.98)
    sides = {0: (8, 5), 1: (6, 4), 2: (3, 0)}
    tips = []
    for b in brs:
        s = sides[b.depth][lod]
        if s > 0:
            tube(m, b.pts, b.rads(), s, BARK, bark, ao_h=P["trunk_h"] + 2)
        if b.depth == 2:
            tips.append(b)
    # aerial roots (banyan)
    if P.get("roots"):
        limbs = [b for b in brs if b.depth == 1]
        nr = P["roots"] if lod == 0 else 6
        rr = random.Random(seed + 99)
        for k in range(nr):
            lb = limbs[k % len(limbs)]
            p, _ = point_at(lb.pts, rr.uniform(.35, .9))
            h = p.z + 0.3
            pts = [p.copy()]
            seg = 3 if lod == 0 else 1
            for j in range(1, seg + 1):
                q = p + Vector((rr.uniform(-.08, .08), rr.uniform(-.08, .08), -h * j / seg))
                pts.append(q)
            rad = rr.uniform(.035, .07) * (1.6 if k % 4 == 0 else 1.0)
            tube(m, pts, [rad * 0.7] + [rad] * seg, 3 if lod == 0 else 3, BARK, (0.85, 0.80, 0.74), vscale=.35)
    # leaf cards
    cards = []
    allpts = []
    for b in tips:
        n = P["cards"] if lod == 0 else 2
        for j in range(n):
            t = (0.3 + 0.7 * (j + r.random() * 0.7) / n) if lod == 0 else (0.55 + 0.45 * j)
            p, d = point_at(b.pts, min(1.0, t))
            allpts.append(p)
            cards.append((p, d))
    cen = sum(allpts, Vector()) / len(allpts)
    out = []
    for p, d in cards:
        out.append(card(r, p, d, p - cen + Vector((0, 0, 0.6)), (P["card_size"] if lod == 0 else P["lod1_size"]) * r.uniform(.85, 1.15)))
    emit_cards(m, out, tile_uv(P["tile"]), P["tint"], r)
    return m


def build_bush(seed, lod):
    r = random.Random(seed * 7 + lod); rs = random.Random(seed)
    m = M()
    stems = []
    for k in range(7):
        az = k * 2.39996 + rs.uniform(-.3, .3); el = math.radians(rs.uniform(18, 55))
        d = Vector((math.cos(az) * math.sin(el), math.sin(az) * math.sin(el), math.cos(el)))
        stems.append(path(Vector((0, 0, -0.1)), d, rs.uniform(1.0, 1.5), 3, rs, 0.02, .2))
    cards = []
    for s in stems:
        if lod == 0:
            tube(m, s, [0.03, 0.022, 0.016, 0.01], 3, BARK, (0.8, 0.75, 0.68), ao_h=1.5)
        n = 6 if lod == 0 else 2
        for j in range(n):
            p, d = point_at(s, (0.35 + 0.65 * (j + r.random() * .6) / n) if lod == 0 else (0.6 + 0.4 * j))
            cards.append((p, d))
    cen = Vector((0, 0, 0.75))
    out = [card(r, p, d, p - cen + Vector((0, 0, .3)), (0.85 if lod == 0 else 1.35) * r.uniform(.85, 1.15), 0.15) for p, d in cards]
    emit_cards(m, out, tile_uv(5), (1.0, 1.0, 1.0), r, crown=(cen, (1.2, 1.2, 0.85)))
    return m


def build_pine(seed, lod):
    r = random.Random(seed * 7 + lod); rs = random.Random(seed)
    m = M()
    H = 10.5
    trunk = path(Vector((0, 0, -0.35)), Vector((0, 0, 1)), H + .35, 8, rs, 0.0, .025)
    tube(m, trunk, [0.30 - 0.27 * (i / 8) ** 0.9 for i in range(9)], 8 if lod == 0 else 5, BARK, (0.92, 0.80, 0.70), ao_h=6)
    tile = tile_uv(3)
    cards = []
    z = 2.6; k = 0
    while z < H - 0.3:
        f = (z - 2.6) / (H - 2.6)
        ln = 3.0 * (1 - f) ** 0.9 + 0.45
        nb = 5 if f < .8 else 4
        if lod == 1 and k % 2 == 1:
            z += 0.62; k += 1; continue
        for j in range(nb):
            az = j * 2 * math.pi / nb + k * 0.7 + rs.uniform(-.25, .25)
            d = Vector((math.cos(az), math.sin(az), rs.uniform(-.25, .05) + 0.25 * f)).normalized()
            base, _ = point_at(trunk, min(1, (z + .35) / (H + .35)))
            bp = path(base, d, ln * rs.uniform(.85, 1.1), 2, rs, -0.06, .08)
            if lod == 0:
                tube(m, bp, [0.05 * (1 - f) + 0.02, 0.025, 0.01], 3, BARK, (0.8, 0.7, 0.6), ao_h=8)
            npair = (3 if ln > 2.0 else 2) if lod == 0 else 1
            for q in range(npair):
                t0 = q / npair
                p0, dd = point_at(bp, t0 * 0.9)
                L = ln * (1.25 if lod else 1.15) / npair + 0.55
                side_h = dd.cross(Vector((0, 0, 1))).normalized()
                side_v = side_h.cross(dd).normalized()
                for side in (side_h, side_v):
                    w = L * 1.25
                    b0 = p0 - dd * 0.1
                    cards.append([b0 - side * w / 2, b0 + side * w / 2, b0 + side * w / 2 + dd * L, b0 - side * w / 2 + dd * L])
        z += 0.62 if lod == 0 else 0.62; k += 1
    # crown top spike
    top = trunk[-1]
    for a in (0, math.pi / 2):
        side = Vector((math.cos(a), math.sin(a), 0))
        cards.append([top - side * .55 - Vector((0, 0, .8)), top + side * .55 - Vector((0, 0, .8)), top + side * .55 + Vector((0, 0, .9)), top - side * .55 + Vector((0, 0, .9))])
    emit_cards(m, cards, tile, (0.95, 1.0, 0.95), r, crown=(Vector((0, 0, 6.2)), (2.6, 2.6, 4.6)))
    return m


def build_palm(seed, lod):
    r = random.Random(seed * 7 + lod); rs = random.Random(seed)
    m = M()
    H = 9.6
    lean = Vector((0.9, 0.25, 0))
    pts = []
    n = 10
    for i in range(n + 1):
        t = i / n
        pts.append(Vector((0, 0, -0.35)) + lean * (t ** 1.7) + Vector((0, 0, (H + 0.35) * t)) + Vector((math.sin(t * 5) * 0.06, 0, 0)))
    rads = [0.27 - 0.1 * (i / n) ** 0.7 for i in range(n + 1)]
    rads[0] = 0.36
    tube(m, pts, rads, 8 if lod == 0 else 5, PALMBARK, (1.0, 0.95, 0.88), vscale=.28, ao_h=5)
    top = pts[-1]
    tile = tile_uv(4)
    u0, v0, u1, v1 = tile
    um = (u0 + u1) / 2
    nf = 14 if lod == 0 else 9
    segs = 5 if lod == 0 else 3
    for f in range(nf):
        az = f * 2.39996 + rs.uniform(-.2, .2)
        rise = rs.uniform(-0.15, 0.75) if f % 3 else rs.uniform(-0.6, -0.1)
        d = Vector((math.cos(az), math.sin(az), rise)).normalized()
        side = Vector((-math.sin(az), math.cos(az), 0))
        L = rs.uniform(3.6, 4.4)
        W = 1.15
        p = top.copy(); dd = d.copy()
        prev = None
        tint = (r.uniform(.92, 1.05), r.uniform(.95, 1.05), 1.0)
        for s in range(segs + 1):
            t = s / segs
            ao = 0.65 + 0.35 * t
            col = (tint[0] * ao, tint[1] * ao, tint[2] * ao)
            w = W * math.sin(math.pi * (0.12 + 0.88 * t)) ** 0.6 * 0.5
            fold = Vector((0, 0, -0.18 * w))
            up = side.cross(dd).normalized()
            nrm = (up + Vector((0, 0, .5))).normalized()
            v_ = v1 + (v0 - v1) * t
            L_ = m.v(p - side * w + fold, nrm, col, (u0, v_))
            C_ = m.v(p + up * 0.04, nrm, col, (um, v_))
            R_ = m.v(p + side * w + fold, nrm, col, (u1, v_))
            if prev:
                pl, pc, pr = prev
                m.tri(pl, pc, C_); m.tri(pl, C_, L_)
                m.tri(pc, pr, R_); m.tri(pc, R_, C_)
            prev = (L_, C_, R_)
            p = p + dd * (L / segs)
            dd = (dd + Vector((0, 0, -0.28 - 0.1 * t))).normalized()
    # coconuts
    if lod == 0:
        for k in range(7):
            a = k * 0.9 + rs.uniform(-.2, .2)
            c = top + Vector((math.cos(a) * .32, math.sin(a) * .32, -0.35 - rs.uniform(0, .25)))
            sphere(m, c, 0.15, (0.55, 0.62, 0.28))
    return m


def sphere(m, c, rad, col):
    V = [Vector((1, 0, 0)), Vector((-1, 0, 0)), Vector((0, 1, 0)), Vector((0, -1, 0)), Vector((0, 0, 1)), Vector((0, 0, -1))]
    F = [(0, 2, 4), (2, 1, 4), (1, 3, 4), (3, 0, 4), (2, 0, 5), (1, 2, 5), (3, 1, 5), (0, 3, 5)]
    for a, b, d in F:
        A_, B_, D_ = V[a], V[b], V[d]
        ab = (A_ + B_).normalized(); bd = (B_ + D_).normalized(); da = (D_ + A_).normalized()
        for tri in ((A_, ab, da), (ab, B_, bd), (da, bd, D_), (ab, bd, da)):
            idx = [m.v(c + q * rad, q, col, (0.06, 0.5)) for q in tri]
            m.tri(*idx)


def build(sp, lod, seed=11):
    if sp in ("neem", "peepal", "banyan"):
        return build_broad(sp, seed + SPECIES.index(sp) * 13, lod)
    if sp == "bush":
        return build_bush(seed + 5, lod)
    if sp == "pine":
        return build_pine(seed + 3, lod)
    return build_palm(seed + 4, lod)


# --------------------------------------------------------------------------- Blender scene / rendering
def clear():
    for o in list(bpy.data.objects):
        bpy.data.objects.remove(o, do_unlink=True)


def make_mat(img):
    mat = bpy.data.materials.new("tree_mat")
    mat.use_nodes = True
    nt = mat.node_tree
    bsdf = nt.nodes["Principled BSDF"]
    tex = nt.nodes.new("ShaderNodeTexImage"); tex.image = img; tex.interpolation = "Linear"
    vc = nt.nodes.new("ShaderNodeVertexColor"); vc.layer_name = "Col"
    mul = nt.nodes.new("ShaderNodeMix"); mul.data_type = "RGBA"; mul.blend_type = "MULTIPLY"; mul.inputs[0].default_value = 1.0
    nt.links.new(tex.outputs["Color"], mul.inputs[6]); nt.links.new(vc.outputs["Color"], mul.inputs[7])
    nt.links.new(mul.outputs[2], bsdf.inputs["Base Color"])
    # hard alpha test like the game shader
    gt = nt.nodes.new("ShaderNodeMath"); gt.operation = "GREATER_THAN"; gt.inputs[1].default_value = 0.5
    nt.links.new(tex.outputs["Alpha"], gt.inputs[0]); nt.links.new(gt.outputs[0], bsdf.inputs["Alpha"])
    bsdf.inputs["Roughness"].default_value = 0.85
    try:
        bsdf.inputs["Specular IOR Level"].default_value = 0.2
    except Exception:
        pass
    return mat


def setup_render(w, h, samples, transparent):
    sc = bpy.context.scene
    sc.render.engine = "CYCLES"
    sc.cycles.device = "CPU"
    sc.cycles.samples = samples
    sc.cycles.use_denoising = True
    sc.cycles.max_bounces = 4
    sc.cycles.transparent_max_bounces = 48
    sc.render.resolution_x = w; sc.render.resolution_y = h; sc.render.resolution_percentage = 100
    sc.render.film_transparent = transparent
    sc.render.image_settings.file_format = "PNG"; sc.render.image_settings.color_mode = "RGBA"
    sc.view_settings.view_transform = "Standard"
    if sc.world is None:
        sc.world = bpy.data.worlds.new("W")
    sc.world.use_nodes = True
    bg = sc.world.node_tree.nodes["Background"]
    return sc, bg


def add_sun(strength, rot):
    ld = bpy.data.lights.new("sun", "SUN"); ld.energy = strength; ld.angle = math.radians(3)
    ob = bpy.data.objects.new("sun", ld); ob.rotation_euler = rot
    bpy.context.scene.collection.objects.link(ob)
    return ob


def bbox(m):
    xs = [p.x for p in m.P]; ys = [p.y for p in m.P]; zs = [p.z for p in m.P]
    return min(xs), max(xs), min(ys), max(ys), max(0.0, min(zs)), max(zs)


def main():
    from PIL import Image
    img = bpy.data.images.load(ATLAS_BASE)
    img.alpha_mode = "STRAIGHT"
    mat = make_mat(img)
    meshes = {}
    for sp in SPECIES:
        m0 = build(sp, 0); m1 = build(sp, 1)
        meshes[sp] = (m0, m1)
        m0.export(f"{OUT}/models/tree_{sp}_l0.gxm"); m1.export(f"{OUT}/models/tree_{sp}_l1.gxm")
        print("TREE", sp, "lod0", m0.ntris(), "lod1", m1.ntris(), "bbox", [round(v, 2) for v in bbox(m0)], flush=True)

    # ---- impostors: front ortho render, transparent, ambient-dominant light
    imps = {}
    for i, sp in enumerate(SPECIES):
        clear()
        m0 = meshes[sp][0]
        ob = m0.to_blender(sp, mat)
        x0, x1, y0, y1, z0, z1 = bbox(m0)
        half = max(abs(x0), abs(x1), abs(y0), abs(y1))
        Hh = z1
        osz = max(Hh, 4 * half) * 1.03
        sc, bg = setup_render(256, 512, 48, True)
        bg.inputs[0].default_value = (0.85, 0.9, 1.0, 1); bg.inputs[1].default_value = 0.9
        add_sun(1.6, (math.radians(50), 0, math.radians(20)))
        cd = bpy.data.cameras.new("cam"); cd.type = "ORTHO"; cd.ortho_scale = osz
        cam = bpy.data.objects.new("cam", cd); sc.collection.objects.link(cam); sc.camera = cam
        cam.location = (0, -60, osz / 2); cam.rotation_euler = (math.radians(90), 0, 0)
        sc.render.filepath = f"{OUT}/imp_{sp}.png"
        bpy.ops.render.render(write_still=True)
        imps[sp] = osz
        print("IMP", sp, round(osz, 2), flush=True)
        # impostor mesh: 2 crossed quads w = osz/2, h = osz, base at z=0
        mi = M(); u0, v0, u1, v1 = imp_uv(i)
        w = osz / 2
        for a in (0.0, math.pi / 2):
            sx, sy = math.cos(a), math.sin(a)
            cols = (1.0, 1.0, 1.0)
            ids = []
            for (s, z, uv) in ((-1, 0, (u0, v1)), (1, 0, (u1, v1)), (1, osz, (u1, v0)), (-1, osz, (u0, v0))):
                n = Vector((s * sx * 0.45, s * sy * 0.45, 0.9))
                ids.append(mi.v(Vector((s * sx * w / 2, s * sy * w / 2, z - 0.05)), n, cols, uv))
            mi.tri(ids[0], ids[1], ids[2]); mi.tri(ids[0], ids[2], ids[3])
        mi.export(f"{OUT}/models/tree_{sp}_imp.gxm")

    # ---- compose final atlas (impostors into row y=1024), dilate colours into empty texels
    import numpy as np
    at = Image.open(ATLAS_BASE).convert("RGBA")
    for i, sp in enumerate(SPECIES):
        im = Image.open(f"{OUT}/imp_{sp}.png").convert("RGBA")
        arr = np.asarray(im).astype(np.float32)
        a = arr[..., 3:4] / 255.0
        avg = (arr[..., :3] * a).sum((0, 1)) / max(1.0, a.sum())
        arr[..., :3] = arr[..., :3] * a + avg * (1 - a)
        arr[..., 3] = np.where(arr[..., 3] > 110, 255, 0)
        at.paste(Image.fromarray(arr.astype(np.uint8), "RGBA"), (512 + i * 256, 1024))
    at.save(f"{OUT}/textures/tree_atlas.png", optimize=True)
    at.resize((1024, 1024), Image.LANCZOS).save(f"{OUT}/textures/tree_atlas_lo.png", optimize=True)
    print("ATLAS done", flush=True)

    # ---- QA render: LOD0 row and LOD1 row, perspective, sun + sky, ground
    img2 = bpy.data.images.load(f"{OUT}/textures/tree_atlas.png"); img2.alpha_mode = "STRAIGHT"
    mat2 = make_mat(img2)
    for lod in (0, 1):
        clear()
        xs = [-16, -9.5, -2, 5.5, 11.5, 16.5]
        for i, sp in enumerate(SPECIES):
            ob = meshes[sp][lod].to_blender(f"{sp}{lod}", mat2)
            ob.location = (xs[i], 0, 0)
        bpy.ops.mesh.primitive_plane_add(size=200, location=(0, 0, 0))
        g = bpy.context.active_object
        gm = bpy.data.materials.new("g"); gm.use_nodes = True
        gm.node_tree.nodes["Principled BSDF"].inputs["Base Color"].default_value = (0.32, 0.27, 0.17, 1)
        g.data.materials.append(gm)
        sc, bg = setup_render(1400, 560, 40, False)
        bg.inputs[0].default_value = (0.55, 0.7, 1.0, 1); bg.inputs[1].default_value = 0.8
        add_sun(3.2, (math.radians(48), 0, math.radians(35)))
        cd = bpy.data.cameras.new("cam"); cd.lens = 32
        cam = bpy.data.objects.new("cam", cd); sc.collection.objects.link(cam); sc.camera = cam
        cam.location = (0, -34, 5.2); cam.rotation_euler = (math.radians(86), 0, 0)
        sc.render.filepath = f"{OUT}/qa_lod{lod}.png"
        bpy.ops.render.render(write_still=True)
        print("QA lod", lod, flush=True)
    print("TREESDONE", flush=True)


main()
