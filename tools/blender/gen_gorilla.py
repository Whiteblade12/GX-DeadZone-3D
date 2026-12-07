# GX Studio - v10 Blender "Rakshas" giant gorilla (Bharat Battle Royale)
#   blender -b --python gen_gorilla.py -- OUTDIR
# Writes static GXM parts so the game can animate a knuckle-walk / chest-beat / two-fist smash procedurally:
#   rak_g_body.gxm  (torso, head, horns, tusks; world space, feet at y = 0, facing +Z)
#   rak_g_armL.gxm / rak_g_armR.gxm   (local to the shoulder pivot)
#   rak_g_legL.gxm / rak_g_legR.gxm   (local to the hip pivot)
#   rak_g_eyes.gxm  (glowing eyes, drawn unlit)
#   rak_g_pivots.txt
import bpy, bmesh, math, os, struct, sys
from mathutils import Vector, noise

argv = sys.argv[sys.argv.index("--") + 1:] if "--" in sys.argv else []
OUT = argv[0] if argv else "/tmp/gorilla"
os.makedirs(OUT, exist_ok=True)
bpy.ops.wm.read_factory_settings(use_empty=True)
RES = float(os.environ.get("GOR_RES", "0.045"))


def G(x, y, z): return Vector((x, -z, y))           # game -> blender
def toG(v): return Vector((v.x, v.z, -v.y))           # blender -> game


# ---- calibrate metaball radius -> surface radius
def new_mb(name):
    mb = bpy.data.metaballs.new(name); mb.resolution = RES; mb.render_resolution = RES; mb.threshold = 0.6
    o = bpy.data.objects.new(name, mb); bpy.context.scene.collection.objects.link(o)
    return o


def mesh_of(o):
    dg = bpy.context.evaluated_depsgraph_get()
    oe = o.evaluated_get(dg); me = bpy.data.meshes.new_from_object(oe)
    return me


cal = new_mb("Calib"); e = cal.data.elements.new(); e.co = (0, 0, 0); e.radius = 1.0
me = mesh_of(cal); K = max(v.co.length for v in me.vertices); bpy.data.objects.remove(cal); bpy.data.meshes.remove(me)
print("metaball surface/radius", K)


def ball(o, c, r, neg=False, stiff=2.0):
    e = o.data.elements.new(); e.co = G(*c); e.radius = r / K; e.use_negative = neg; e.stiffness = stiff
    return e


def ell(o, c, rx, ry, rz, neg=False):
    e = o.data.elements.new(); e.type = "ELLIPSOID"; e.co = G(*c)
    m = max(rx, ry, rz); e.radius = m / K
    e.size_x = rx / m; e.size_y = rz / m; e.size_z = ry / m; e.use_negative = neg
    return e


def chain(o, a, b, ra, rb, step=0.12, bulge=0.0, bulge_dir=(0, 0, 0)):
    a = Vector(a); b = Vector(b); n = max(2, int((b - a).length / step) + 1)
    for i in range(n):
        t = i / (n - 1)
        r = ra + (rb - ra) * t + bulge * math.sin(t * math.pi)
        c = a.lerp(b, t) + Vector(bulge_dir) * bulge * math.sin(t * math.pi) * 0.6
        ball(o, tuple(c), r)


# ------------------------------------------------------------------------------------------------ anatomy
SH = {1: (1.10, 3.20, 0.35), -1: (-1.10, 3.20, 0.35)}         # shoulder pivots
HP = {1: (0.60, 1.50, -0.25), -1: (-0.60, 1.50, -0.25)}       # hip pivots

body = new_mb("Body")
ell(body, (0, 1.62, -0.25), 0.78, 0.58, 0.58)                  # pelvis
ell(body, (0, 2.22, 0.05), 0.88, 0.72, 0.78)                   # belly
ell(body, (0, 2.95, 0.32), 1.18, 0.82, 0.88)                   # barrel chest
ell(body, (0, 3.36, -0.02), 1.02, 0.62, 0.72)                  # back hump
for sx in (1, -1):
    ball(body, (sx * 0.92, 3.28, 0.30), 0.56)                 # trapezius / deltoid roots
    ell(body, (sx * 0.46, 2.98, 0.92), 0.46, 0.36, 0.28)       # pecs
    ell(body, (sx * 0.62, 2.30, 0.55), 0.30, 0.40, 0.30)       # flank
ell(body, (0, 3.56, 0.42), 0.62, 0.42, 0.46)                   # neck / traps
ell(body, (0, 3.80, 0.86), 0.48, 0.50, 0.50)                   # skull
ell(body, (0, 4.22, 0.66), 0.17, 0.32, 0.46)                   # sagittal crest
ell(body, (0, 3.93, 1.22), 0.46, 0.12, 0.16)                   # brow ridge
ell(body, (0, 3.62, 1.26), 0.36, 0.26, 0.25)                   # muzzle
ell(body, (0, 3.44, 1.05), 0.40, 0.22, 0.32)                   # jaw
for sx in (1, -1):
    ball(body, (sx * 0.17, 3.83, 1.30), 0.085, neg=True)       # eye sockets
    ball(body, (sx * 0.09, 3.66, 1.50), 0.05, neg=True)        # nostrils
    ell(body, (sx * 0.42, 3.82, 0.78), 0.08, 0.13, 0.10)       # ears
ell(body, (0, 3.50, 1.43), 0.26, 0.05, 0.10, neg=True)         # mouth line

arms = {}
for sx in (1, -1):
    a = new_mb("Arm" + ("L" if sx > 0 else "R")); arms[sx] = a
    S = Vector(SH[sx]); E = Vector((sx * 1.36, 1.90, 0.74)); W = Vector((sx * 1.30, 0.64, 1.00))
    ball(a, tuple(S), 0.54)                                      # deltoid
    ell(a, tuple(S + Vector((sx * 0.12, -0.35, 0.05))), 0.40, 0.46, 0.42)   # deltoid cap
    chain(a, S, E, 0.40, 0.25, step=0.09, bulge=0.10, bulge_dir=(0, 0, 1))  # upper arm + biceps bulge
    ell(a, tuple(S.lerp(E, 0.55) + Vector((0, 0, -0.18))), 0.28, 0.42, 0.24)  # triceps
    ball(a, tuple(E), 0.27)                                      # elbow
    Fm = E.lerp(W, 0.3)
    ell(a, tuple(Fm + Vector((sx * 0.06, 0, 0))), 0.36, 0.52, 0.33)          # forearm mass near the elbow
    chain(a, E, W, 0.30, 0.19, step=0.09)                        # forearm -> wrist
    ell(a, (sx * 1.30, 0.40, 1.08), 0.30, 0.30, 0.34)            # fist
    for k in range(4):
        ball(a, (sx * (1.16 + k * 0.095), 0.16, 1.20 - abs(k - 1.5) * 0.03), 0.10)   # knuckles
    ell(a, (sx * 1.10, 0.36, 1.24), 0.08, 0.10, 0.10)            # thumb

legs = {}
for sx in (1, -1):
    l = new_mb("Leg" + ("L" if sx > 0 else "R")); legs[sx] = l
    H = Vector(HP[sx]); Kn = Vector((sx * 0.82, 0.86, 0.10)); A = Vector((sx * 0.70, 0.22, -0.15))
    ball(l, tuple(H), 0.55)
    chain(l, H, Kn, 0.52, 0.38, bulge=0.05, bulge_dir=(sx, 0, 0))
    chain(l, Kn, A, 0.37, 0.25, bulge=0.04, bulge_dir=(0, 0, -1))
    ell(l, (sx * 0.72, 0.13, 0.08), 0.30, 0.14, 0.48)            # foot
    for k in range(3):
        ball(l, (sx * (0.60 + k * 0.11), 0.09, 0.50), 0.08)      # toes
    ball(l, (sx * 0.98, 0.10, 0.30), 0.09)                       # big toe (opposable)

bpy.context.view_layer.update()


def realise(o, name, target_tris, fur=0.035):
    me = mesh_of(o)
    m = bpy.data.objects.new(name, me); bpy.context.scene.collection.objects.link(m)
    bpy.data.objects.remove(o)
    if fur > 0:
        tex = bpy.data.textures.new(name + "_fur", "CLOUDS"); tex.noise_scale = 0.05; tex.noise_depth = 2
        d = m.modifiers.new("fur", "DISPLACE"); d.texture = tex; d.strength = fur; d.mid_level = 0.5
        tex2 = bpy.data.textures.new(name + "_clump", "VORONOI"); tex2.noise_scale = 0.16
        d2 = m.modifiers.new("clump", "DISPLACE"); d2.texture = tex2; d2.strength = fur * 0.9; d2.mid_level = 0.6
    nt = len(me.polygons) * 2
    if nt > target_tris:
        dc = m.modifiers.new("dec", "DECIMATE"); dc.ratio = target_tris / nt
    bpy.context.view_layer.objects.active = m; m.select_set(True)
    for md in list(m.modifiers): bpy.ops.object.modifier_apply(modifier=md.name)
    m.select_set(False)
    for p in m.data.polygons: p.use_smooth = True
    return m


B = realise(body, "body", 9500)
AL = realise(arms[1], "armL", 2800); AR = realise(arms[-1], "armR", 2800)
LL = realise(legs[1], "legL", 1700); LR = realise(legs[-1], "legR", 1700)


def beam_curve(name, pts, r0, r1, verts=10):
    bm = bmesh.new(); rings = []
    for i, p in enumerate(pts):
        t = i / (len(pts) - 1); r = r0 + (r1 - r0) * t
        p = Vector(p); d = (Vector(pts[min(i + 1, len(pts) - 1)]) - Vector(pts[max(i - 1, 0)])).normalized()
        u = d.cross(Vector((0, 1, 0))) if abs(d.y) < 0.9 else d.cross(Vector((1, 0, 0)))
        u.normalize(); v = d.cross(u)
        rings.append([bm.verts.new(G(*(p + (u * math.cos(a) + v * math.sin(a)) * max(r, 0.004))))
                      for a in [k / verts * 2 * math.pi for k in range(verts)]])
    for a, b in zip(rings[:-1], rings[1:]):
        for k in range(verts): bm.faces.new((a[k], a[(k + 1) % verts], b[(k + 1) % verts], b[k]))
    bm.faces.new(list(reversed(rings[0])))
    me = bpy.data.meshes.new(name); bm.to_mesh(me); bm.free()
    o = bpy.data.objects.new(name, me); bpy.context.scene.collection.objects.link(o)
    for p in o.data.polygons: p.use_smooth = True
    return o


extras = []
for sx in (1, -1):        # Rakshas horns sweeping back from the brow + lower tusks
    pts = []
    for i in range(9):
        t = i / 8
        pts.append((sx * (0.30 + 0.22 * t), 4.02 + 0.55 * math.sin(t * 1.4), 0.95 - 0.75 * t * t))
    h = beam_curve("horn", pts, 0.10, 0.012); h["part"] = "horn"; extras.append(h)
    tk = beam_curve("tusk", [(sx * 0.20, 3.42, 1.30), (sx * 0.23, 3.58, 1.40), (sx * 0.22, 3.72, 1.42)], 0.045, 0.008)
    tk["part"] = "horn"; extras.append(tk)
eyes = []
for sx in (1, -1):
    bpy.ops.mesh.primitive_uv_sphere_add(segments=12, ring_count=8, radius=0.065, location=G(sx * 0.17, 3.83, 1.26))
    eyes.append(bpy.context.object)


# ------------------------------------------------------------------------------------------------ colour + export
FUR = Vector((0.075, 0.068, 0.072)); SILVER = Vector((0.46, 0.46, 0.48)); SKIN = Vector((0.15, 0.125, 0.12))
CHEST = Vector((0.19, 0.155, 0.145)); RED = Vector((0.62, 0.05, 0.03)); BONE = Vector((0.86, 0.80, 0.66))


def ss(a, b, x):
    t = max(0.0, min(1.0, (x - a) / (b - a))); return t * t * (3 - 2 * t)


def colour(part, p, n):
    """p, n in game space (world)."""
    if part == "horn":
        t = ss(3.9, 4.6, p.y) if p.y > 3.8 else ss(3.4, 3.75, p.y)
        return BONE.lerp(Vector((0.25, 0.2, 0.15)), t * 0.8)
    if part == "eye":
        return Vector((1.0, 0.25, 0.05))
    # fur: strand streaks (stretched along gravity) + clumps
    st = noise.noise(Vector((p.x * 16, p.y * 3.0, p.z * 16)))
    cl = noise.noise(p * 4.0)
    c = FUR * (0.95 + 0.55 * st + 0.25 * cl)
    if part == "body":
        back = ss(0.0, -0.55, n.z) * ss(1.7, 2.3, p.y) * (1 - ss(3.45, 3.8, p.y))
        c = c.lerp(SILVER * (0.85 + 0.35 * st), back * 0.9)
        face = ss(3.30, 3.45, p.y) * ss(0.95, 1.10, p.z) * ss(0.1, 0.5, n.z)
        chest = ss(2.45, 2.65, p.y) * (1 - ss(3.2, 3.35, p.y)) * ss(0.45, 0.75, n.z) * (1 - ss(0.7, 0.95, abs(p.x)))
        skin = max(face, chest)
        if skin > 0:
            base = SKIN if face >= chest else CHEST
            base = base * (0.9 + 0.2 * noise.noise(p * 22.0))
            # war-paint: three diagonal claw stripes across the chest + a red tilak on the brow
            if chest > 0.5:
                u = (p.y + p.x * 0.55) * 5.0
                if abs(u - round(u)) < 0.15 and abs(p.x) < 0.65: base = RED
            if face > 0.5 and p.y > 3.86 and abs(p.x) < 0.07: base = RED
            c = c.lerp(base, skin)
    elif part.startswith("arm"):
        hand = 1 - ss(0.30, 0.52, p.y)
        c = c.lerp(SKIN * (0.9 + 0.2 * noise.noise(p * 20.0)), hand * ss(-0.2, 0.4, n.z + (0.5 if p.y < 0.24 else 0)))
        if 2.0 < p.y < 2.45 and abs(abs(p.x) - 1.3) < 0.6:          # red armband
            band = abs(p.y - 2.22) < 0.07
            if band: c = RED * 0.9
    elif part.startswith("leg"):
        sole = 1 - ss(0.06, 0.20, p.y)
        c = c.lerp(SKIN, sole)
    ao = 0.68 + 0.32 * (0.5 + 0.5 * n.y)
    return c * ao


def export(path, objs, origin=(0, 0, 0)):
    O = Vector(origin); buf = []; nt = 0
    for o in objs:
        part = o.get("part", o.name)
        me = o.data; me.calc_loop_triangles()
        mw = o.matrix_world; nm = mw.to_3x3().inverted().transposed()
        try: cn = me.corner_normals
        except AttributeError: cn = None
        for lt in me.loop_triangles:
            for li, vi in zip(lt.loops, lt.vertices):
                pb = mw @ me.vertices[vi].co
                ln = cn[li].vector if cn is not None else me.loops[li].normal
                nb = (nm @ ln).normalized()
                p = toG(pb); n = toG(nb)
                c = colour(part, p, n)
                q = p - O
                buf += [q.x, q.y, q.z, n.x, n.y, n.z, min(1, c.x), min(1, c.y), min(1, c.z), 0.5, 0.5]
            nt += 1
    with open(path, "wb") as f:
        f.write(struct.pack("<II", 0x4D585453, nt * 3)); f.write(struct.pack("<%df" % len(buf), *buf))
    return nt


B["part"] = "body"; AL["part"] = "armL"; AR["part"] = "armR"; LL["part"] = "legL"; LR["part"] = "legR"
for e_ in eyes: e_["part"] = "eye"
print("BODY", export(os.path.join(OUT, "rak_g_body.gxm"), [B] + extras))
print("ARML", export(os.path.join(OUT, "rak_g_armL.gxm"), [AL], SH[1]))
print("ARMR", export(os.path.join(OUT, "rak_g_armR.gxm"), [AR], SH[-1]))
print("LEGL", export(os.path.join(OUT, "rak_g_legL.gxm"), [LL], HP[1]))
print("LEGR", export(os.path.join(OUT, "rak_g_legR.gxm"), [LR], HP[-1]))
print("EYES", export(os.path.join(OUT, "rak_g_eyes.gxm"), eyes))
with open(os.path.join(OUT, "rak_g_pivots.txt"), "w") as f:
    f.write("shoulderL %s\nshoulderR %s\nhipL %s\nhipR %s\n" % (SH[1], SH[-1], HP[1], HP[-1]))

# ------------------------------------------------------------------------------------------------ QA render
if os.environ.get("GOR_QA"):
    allo = [B, AL, AR, LL, LR] + extras + eyes
    m = bpy.data.materials.new("vc"); m.use_nodes = True
    nt_ = m.node_tree; bsdf = nt_.nodes["Principled BSDF"]
    at = nt_.nodes.new("ShaderNodeVertexColor"); at.layer_name = "Col"
    nt_.links.new(at.outputs["Color"], bsdf.inputs["Base Color"]); bsdf.inputs["Roughness"].default_value = 0.85
    for o in allo:
        part = o.get("part", o.name); me = o.data
        ca = me.color_attributes.new("Col", "FLOAT_COLOR", "CORNER")
        mw = o.matrix_world; nm = mw.to_3x3().inverted().transposed()
        for poly in me.polygons:
            for li in poly.loop_indices:
                vi = me.loops[li].vertex_index
                p = toG(mw @ me.vertices[vi].co); n = toG((nm @ me.vertices[vi].normal).normalized())
                c = colour(part, p, n); ca.data[li].color = (c.x, c.y, c.z, 1)
        me.materials.clear(); me.materials.append(m)
    sc = bpy.context.scene
    bpy.ops.object.light_add(type="SUN", rotation=(math.radians(55), 0, math.radians(30))); bpy.context.object.data.energy = 4.5
    bpy.ops.object.light_add(type="SUN", rotation=(math.radians(70), 0, math.radians(200))); bpy.context.object.data.energy = 1.5
    sc.world = bpy.data.worlds.new("w"); sc.world.color = (0.5, 0.55, 0.62)
    sc.render.engine = "CYCLES"; sc.cycles.samples = 24; sc.render.resolution_x = 520; sc.render.resolution_y = 600
    for nm_, loc, tgt in (("front", G(3.2, 3.2, 7.5), G(0, 2.4, 0)), ("side", G(8.0, 2.8, 2.0), G(0, 2.2, 0.3)),
                          ("face", G(0.9, 3.9, 3.0), G(0, 3.75, 1.0))):
        bpy.ops.object.camera_add(location=loc); cam = bpy.context.object
        cam.rotation_euler = (tgt - loc).to_track_quat("-Z", "Y").to_euler(); sc.camera = cam
        if nm_ == "face": cam.data.lens = 70
        sc.render.filepath = os.path.join(OUT, "qa_%s.png" % nm_); bpy.ops.render.render(write_still=True)
print("GORDONE")
