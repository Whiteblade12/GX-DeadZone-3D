# v10.2 - Blender ram-air parachute for Bharat Battle Royale (GX Studio)
# usage: blender -b --python gen_parachute.py -- OUTDIR [QA]
# Writes chute_<k>.gxm + chute_<k>_lod1.gxm (k = skin 0..4) in the GXM static format.
# Canopy centre at the origin, nose toward game +Z (Blender -Y), lines converge on the risers at game y = -5.
import bpy, bmesh, math, os, struct, sys
from mathutils import Vector

argv = sys.argv[sys.argv.index("--") + 1:] if "--" in sys.argv else ["."]
OUT = argv[0]; QA = len(argv) > 1
os.makedirs(OUT, exist_ok=True)

CELLS = 13
SPAN = 8.8          # flat span (m)
CHORD = 3.2
THICK = 0.17        # max airfoil thickness as fraction of chord (ram-air canopies are fat)
ARC = 1.62          # anhedral arc (rad) across the span
RISER_Z = -5.0
NAMES = ["GX CLASSIC", "ROYAL GOLD", "TIRANGA", "NEON CYBER", "RAKSHAS INFERNO"]


# ----------------------------------------------------------------------------------------------- colours
def cell_col(skin, cell, under=False):
    t = cell / (CELLS - 1.0); mid = cell == CELLS // 2
    if skin == 1:
        k = cell % 3 == 1
        c = (0.10, 0.09, 0.08) if k else (1.0, 0.76, 0.18)
        if mid: c = (0.98, 0.96, 0.90)
    elif skin == 2:
        c = (1.0, 0.55, 0.12) if t < 0.34 else ((0.97, 0.97, 0.95) if t < 0.67 else (0.07, 0.53, 0.20))
        if mid: c = (0.06, 0.12, 0.55)
    elif skin == 3:
        m = cell % 4
        c = (0.05, 0.95, 1.0) if m == 0 else ((0.95, 0.10, 0.85) if m == 2 else (0.06, 0.06, 0.10))
    elif skin == 4:
        c = (0.85 + 0.15 * t, 0.12 + 0.40 * abs(t - 0.5), 0.04) if cell % 2 == 0 else (0.12, 0.03, 0.02)
    else:   # GX classic: crimson / white with a dark centre cell
        c = (0.86, 0.14, 0.10) if cell % 2 == 0 else (0.96, 0.95, 0.92)
        if mid: c = (0.10, 0.11, 0.13)
    if under: c = tuple(min(1.0, v * 0.88 + 0.03) for v in c)   # seen from below in TPP: keep the pattern readable
    return c


# ----------------------------------------------------------------------------------------------- geometry helpers
def airfoil(c):
    """upper / lower surface heights (fraction of chord) at chord fraction c (0 = nose). Clark-Y-like, flat-ish bottom."""
    t = THICK * (2.969 * math.sqrt(max(c, 1e-6)) - 1.26 * c - 3.516 * c * c + 2.843 * c ** 3 - 1.015 * c ** 4) / 1.0
    camber = 0.045 * math.sin(math.pi * min(1.0, c / 0.9)) * (1.0 - 0.3 * c)
    return camber + t * 0.62, camber - t * 0.38


def span_pos(u):
    """u in [-0.5, 0.5] -> (x, z offset) on the anhedral arc (Blender coords)."""
    a = u * ARC; R = SPAN / ARC
    return math.sin(a) * R, (math.cos(a) - 1.0) * R * 0.55


class Mesh:
    def __init__(self, cols=None, colidx=None):
        self.bm = bmesh.new(); self.cols = cols if cols is not None else []; self.colidx = colidx if colidx is not None else {}

    def col(self, c):
        c = tuple(round(v, 4) for v in c)
        if c not in self.colidx: self.colidx[c] = len(self.cols); self.cols.append(c)
        return self.colidx[c]

    def v(self, p):
        return self.bm.verts.new(p)

    def face(self, vs, c, smooth=True):
        try:
            f = self.bm.faces.new(vs)
        except ValueError:
            return None
        f.material_index = self.col(c); f.smooth = smooth
        return f

    def tube(self, a, b, r, c, sides=3):
        a = Vector(a); b = Vector(b); d = (b - a)
        if d.length < 1e-4: return
        d.normalize()
        t = d.cross(Vector((0, 0, 1)) if abs(d.z) < 0.9 else Vector((1, 0, 0))).normalized(); s = d.cross(t)
        ra = []; rb = []
        for k in range(sides):
            ang = 2 * math.pi * k / sides; o = (t * math.cos(ang) + s * math.sin(ang)) * r
            ra.append(self.v(a + o)); rb.append(self.v(b + o))
        for k in range(sides):
            j = (k + 1) % sides
            self.face((ra[k], ra[j], rb[j], rb[k]), c, smooth=True)


def build(skin, lod):
    M = Mesh()
    W = Mesh(M.cols, M.colidx)          # lines / risers / slider: separate object, never subdivided
    SU = 5 if lod == 0 else 2          # spanwise subdivisions per cell
    NC = 13 if lod == 0 else 7         # chordwise stations
    MOUTH = 0.07                       # open cell mouth: lower skin starts behind the nose
    cs = [0.5 * (1 - math.cos(math.pi * i / (NC - 1))) for i in range(NC)]      # cosine spacing (dense at nose/tail)
    csl = [MOUTH + (1 - MOUTH) * c for c in cs]
    rib_pts = []                       # per rib: list of lower-surface points for line attachments
    for cell in range(CELLS):
        top = cell_col(skin, cell); bot = cell_col(skin, cell, True)
        U = []; L = []
        for si in range(SU + 1):
            v = si / SU                                     # 0 at rib, 1 at next rib
            u = (cell + v) / CELLS - 0.5
            x, zoff = span_pos(u)
            a = u * ARC; nx, nz = math.sin(a), math.cos(a)   # local "up" of the arc
            puff = math.sin(math.pi * v)                    # inflated between ribs, pinched at the ribs
            rowU = []; rowL = []
            for ci, c in enumerate(cs):
                hu, _ = airfoil(c)
                h = (hu + 0.028 * puff * math.sin(math.pi * min(1, c * 1.1))) * CHORD
                y = -(0.5 - c) * CHORD                      # nose toward Blender -Y (= game +Z)
                rowU.append(M.v((x + nx * h, y, zoff + nz * h)))
            for ci, c in enumerate(csl):
                _, hl = airfoil(c)
                h = (hl - 0.012 * puff * math.sin(math.pi * c)) * CHORD
                y = -(0.5 - c) * CHORD
                rowL.append(M.v((x + nx * h, y, zoff + nz * h)))
            U.append(rowU); L.append(rowL)
            if si == 0:
                rib_pts.append([L[0][min(NC - 1, int(round(f * (NC - 1))))].co.copy() for f in (0.08, 0.32, 0.58, 0.86)])
        for si in range(SU):
            for ci in range(NC - 1):
                # chord-wise tone: slightly lighter crown, darker trailing edge (fabric tension)
                k = 1.0 - 0.10 * (ci / (NC - 2)) ** 2
                cc = tuple(min(1.0, ch * k) for ch in top)
                M.face((U[si][ci], U[si + 1][ci], U[si + 1][ci + 1], U[si][ci + 1]), cc)
                M.face((L[si][ci + 1], L[si + 1][ci + 1], L[si + 1][ci], L[si][ci]), bot)
            # cell mouth (dark interior) between upper nose and lower start
            M.face((U[si + 1][0], U[si][0], L[si][0], L[si + 1][0]), tuple(ch * 0.18 for ch in top), smooth=False)
            # close the trailing edge
            M.face((U[si][NC - 1], U[si + 1][NC - 1], L[si + 1][NC - 1], L[si][NC - 1]), bot, smooth=False)
        # rib wall (visible through the open mouths)
        if lod == 0:
            ribc = tuple(ch * 0.45 for ch in bot)
            ring = [U[0][ci] for ci in range(NC)] + [L[0][ci] for ci in reversed(range(NC))]
            ctr = M.v(sum((p.co for p in ring), Vector()) / len(ring))
            for k in range(len(ring) - 1):
                M.face((ring[k], ring[k + 1], ctr), ribc, smooth=False)
    # last rib attachment row
    u = 0.5; x, zoff = span_pos(u); a = u * ARC
    rib_pts.append([Vector((x + math.sin(a) * airfoil(f)[1] * CHORD, -(0.5 - f) * CHORD, zoff + math.cos(a) * airfoil(f)[1] * CHORD))
                    for f in (0.08, 0.32, 0.58, 0.86)])

    # end stabilisers: triangular fabric fins hanging off both tips
    for sgn in (-1, 1):
        tip = rib_pts[0] if sgn < 0 else rib_pts[-1]
        fc = cell_col(skin, 0 if sgn < 0 else CELLS - 1, True)
        a0 = M.v(tip[0]); a1 = M.v(tip[3]); a2 = M.v(tip[1] + Vector((sgn * 0.05, 0.25, -0.75)))
        M.face((a0, a1, a2), fc, smooth=False); M.face((a2, a1, a0), fc, smooth=False)

    # suspension: cascaded A/B/C/D lines -> 4 risers, plus brake lines from the trailing edge
    linec = (0.92, 0.92, 0.88) if skin != 3 else (0.4, 1.0, 1.0)
    risers = {"A": Vector((-0.24, -0.10, RISER_Z)), "B": Vector((0.24, -0.10, RISER_Z)),
              "C": Vector((-0.24, 0.10, RISER_Z)), "D": Vector((0.24, 0.10, RISER_Z))}
    r_line = 0.022 if lod == 0 else 0.03     # sub-pixel lines alias into dots on phones
    step = 2 if lod == 0 else 3
    for ri in range(0, len(rib_pts), step):
        pts = rib_pts[ri]; side = -1 if ri < len(rib_pts) / 2 else 1
        for pair, front in ((pts[:2], True), (pts[2:], False)):
            mid = (pair[0] + pair[1]) * 0.5
            casc = mid + (Vector((side * 0.30, 0.0, RISER_Z)) - mid) * 0.28     # cascade junction
            R = risers[("A" if front else "C") if side < 0 else ("B" if front else "D")]
            for p in pair: W.tube(p, casc, r_line * 0.8, linec)
            W.tube(casc, R, r_line, linec)
    if lod == 0:
        for sgn in (-1, 1):   # brake lines (fan from the trailing edge of the outer cells)
            R = risers["C" if sgn < 0 else "D"] + Vector((0, 0.08, 0.15))
            casc = Vector((sgn * 1.7, CHORD * 0.75, -2.4))
            for cell in range(0, 5):
                u = sgn * (0.5 - (cell + 0.5) / CELLS); x, zoff = span_pos(u)
                W.tube((x, CHORD * 0.5, zoff), casc, 0.016, linec)
            W.tube(casc, R, 0.02, linec)
        # slider (square fabric panel with grommets, just below the canopy)
        sc = cell_col(skin, CELLS // 2 + 1, True); zs = -1.25
        q = [W.v((sx * 0.55, sy * 0.5, zs)) for sx, sy in ((-1, -1), (1, -1), (1, 1), (-1, 1))]
        W.face(q, sc, smooth=False); W.face(list(reversed(q)), sc, smooth=False)
        # risers (webbing) + toggles
        web = (0.08, 0.08, 0.09)
        for k, R in risers.items():
            W.tube(R, R + Vector((0, 0, -0.55)), 0.025, web, sides=4)
        # pilot chute on its bridle, trailing above the centre cell
        pc = cell_col(skin, CELLS // 2 - 1); base = Vector((0, CHORD * 0.1, 0.62))
        top = Vector((0, CHORD * 0.95, 1.55))
        W.tube(base, top, 0.012, linec)
        rim = [W.v(top + Vector((0.42 * math.cos(2 * math.pi * k / 10), 0.1, 0.42 * math.sin(2 * math.pi * k / 10)))) for k in range(10)]
        apex = W.v(top + Vector((0, 0.55, 0)))
        for k in range(10):
            j = (k + 1) % 10
            W.face((rim[k], rim[j], apex), pc); W.face((apex, rim[j], rim[k]), tuple(c * 0.6 for c in pc))

    me = bpy.data.meshes.new("chute%d_%d" % (skin, lod)); M.bm.to_mesh(me); M.bm.free()
    ob = bpy.data.objects.new(me.name, me); bpy.context.scene.collection.objects.link(ob)
    me2 = bpy.data.meshes.new("lines%d_%d" % (skin, lod)); W.bm.to_mesh(me2); W.bm.free()
    ob2 = bpy.data.objects.new(me2.name, me2); bpy.context.scene.collection.objects.link(ob2)
    if lod == 0:
        # rounded fabric: Catmull-Clark on the canopy only (ribs stay crisp thanks to the closed rib walls)
        pass   # native density + smooth normals (subsurf quadrupled the count -> 16k tris; mobile budget ~4k)
    return [ob, ob2], M.cols


def export(obs, cols, path):
    dg = bpy.context.evaluated_depsgraph_get()
    buf = []; ntri = 0
    for ob in obs:
        ntri += export_one(ob, cols, dg, buf)
    with open(path, "wb") as f:
        f.write(struct.pack("<II", 0x4D585453, ntri * 3)); f.write(struct.pack("<%df" % len(buf), *buf))
    return ntri


def export_one(ob, cols, dg, buf):
    oe = ob.evaluated_get(dg); me = oe.to_mesh(); me.calc_loop_triangles()
    try: cn = me.corner_normals
    except AttributeError: cn = None
    ntri = 0
    for lt in me.loop_triangles:
        c = cols[min(lt.material_index, len(cols) - 1)]
        fn = lt.normal
        for li, vi in zip(lt.loops, lt.vertices):
            p = me.vertices[vi].co
            n = (cn[li].vector if cn is not None else me.loops[li].normal) if lt.use_smooth else fn
            ao = 0.90 + 0.10 * max(0.0, fn.z)          # undersides of the cells read darker
            buf += [p.x, p.z, -p.y, n.x, n.z, -n.y, c[0] * ao, c[1] * ao, c[2] * ao, 0.5, 0.5]
        ntri += 1
    oe.to_mesh_clear()
    return ntri


for o in list(bpy.data.objects): bpy.data.objects.remove(o)
keep = []
for skin in range(5):
    for lod in (0, 1):
        obs, cols = build(skin, lod)
        n = export(obs, cols, os.path.join(OUT, "chute_%d%s.gxm" % (skin, "" if lod == 0 else "_lod1")))
        print("chute", skin, NAMES[skin], "lod", lod, "tris", n, flush=True)
        if QA and lod == 0 and skin in (0, 2):
            keep.append((skin, obs, cols))
        else:
            for o in obs: bpy.data.objects.remove(o)

if QA:
    sc = bpy.context.scene
    for i, (skin, obs, cols) in enumerate(keep):
        mats = []
        for k, c in enumerate(cols):
            m = bpy.data.materials.new("m%d_%d" % (i, k)); m.use_nodes = True
            b = m.node_tree.nodes["Principled BSDF"]; b.inputs["Base Color"].default_value = (*c, 1); b.inputs["Roughness"].default_value = 0.75
            mats.append(m)
        for o in obs:
            o.location.x = (i - 0.5) * 11.0
            for m in mats: o.data.materials.append(m)
    cam = bpy.data.cameras.new("cam"); co = bpy.data.objects.new("cam", cam); sc.collection.objects.link(co); sc.camera = co
    cam.lens = 30
    l = bpy.data.lights.new("sun", "SUN"); l.energy = 4.0; lo = bpy.data.objects.new("sun", l); sc.collection.objects.link(lo)
    lo.rotation_euler = (math.radians(35), math.radians(15), math.radians(40))
    w = bpy.data.worlds.new("w"); sc.world = w; w.use_nodes = True
    w.node_tree.nodes["Background"].inputs["Color"].default_value = (0.45, 0.62, 0.85, 1); w.node_tree.nodes["Background"].inputs["Strength"].default_value = 0.8
    sc.render.engine = "CYCLES"; sc.cycles.samples = 24; sc.cycles.device = "CPU"
    sc.render.resolution_x = 1280; sc.render.resolution_y = 640
    for name, loc, tgt in (("qa_chute.png", (9.0, -16.0, -1.0), (0, 0, -1.8)), ("qa_chute_front.png", (-5.5, -13.0, 2.2), (-5.5, 0, -1.6))):
        co.location = loc; look = Vector(tgt) - Vector(loc); co.rotation_euler = look.to_track_quat("-Z", "Y").to_euler()
        sc.render.filepath = os.path.join(OUT, name); bpy.ops.render.render(write_still=True)
