# GX Studio - v10.2 Blender train factory: the VANDE BHARAT (Delhi - Jaipur - Kota - Ahmedabad - Mumbai)
#   blender -b --python gen_train.py -- OUTDIR
# Outputs (static GXM, game frame X lateral / Y up / Z forward, y = 0 at the rail top, z = 0 at the car centre):
#   train_nose.gxm   driving car with the aerodynamic nose toward +Z (the rear car is the same mesh turned 180 deg)
#   train_coach.gxm  intermediate coach (pantograph + roof AC)
# The body is lofted from dense superellipse cross sections (smooth nose, tumblehome sides, rounded roof) and the
# livery (white body, blue bands, black window strip, grey doors, dark windscreen) is assigned per face.
import bpy, bmesh, math, os, sys
from mathutils import Vector

HERE = os.path.dirname(os.path.abspath(__file__))
src = open(os.path.join(HERE, "gen_vehicles.py")).read()
exec(src[:src.index("\ndef interior(")])            # G, clear, mat, box, beam, cylx, smooth, bevel, export, P ...

argv = sys.argv[sys.argv.index("--") + 1:] if "--" in sys.argv else []
OUT = argv[0] if argv else "/tmp/train"
os.makedirs(OUT, exist_ok=True)

HW = 1.62            # half width of the body
FLOOR = 1.05         # body bottom (skirt top) above the rail
ROOF = 4.05          # roof top
RING = 72            # vertices per cross section (LOD0; LOD1 uses 24)
LOD = 0
GAUGE = 0.84         # half gauge (broad gauge 1.676 m)
WR = 0.46            # wheel radius


def pal():
    p = P()
    p["vb_white"] = mat("vb_white", (0.93, 0.93, 0.92), 0.25, 0.1)
    p["vb_blue"] = mat("vb_blue", (0.05, 0.17, 0.52), 0.3, 0.1)
    p["vb_win"] = mat("vb_win", (0.04, 0.05, 0.07), 0.08, 0.2)
    p["vb_door"] = mat("vb_door", (0.70, 0.71, 0.73), 0.3, 0.2)
    p["vb_skirt"] = mat("vb_skirt", (0.16, 0.17, 0.19), 0.6, 0.2)
    p["vb_saffron"] = mat("vb_saffron", (0.98, 0.50, 0.08), 0.35)
    p["vb_grey"] = mat("vb_grey", (0.42, 0.43, 0.45), 0.4, 0.5)
    return p


def section(hw, yb, yt, ex=3.2, n=None):
    """Superellipse ring (x, y) around (0, (yb+yt)/2); flatter bottom, rounded roof shoulders."""
    n = n or RING
    cy = (yb + yt) / 2; hh = (yt - yb) / 2
    pts = []
    for i in range(n):
        a = 2 * math.pi * i / n
        c, s = math.cos(a), math.sin(a)
        e = ex if s > 0 else ex * 1.9              # bottom corners sharper than the roof
        x = hw * math.copysign(abs(c) ** (2 / e), c)
        y = cy + hh * math.copysign(abs(s) ** (2 / e), s)
        # tumblehome: the upper body leans in slightly
        if y > cy: x *= 1.0 - 0.07 * ((y - cy) / hh) ** 2
        pts.append((x, y))
    return pts


def loft(name, secs, mats, paint):
    """secs = [(z, hw, yb, yt), ...] ordered by z.  paint(xc, yc, zc, nrm) -> material index."""
    bm = bmesh.new()
    rings = []
    for z, hw, yb, yt in secs:
        rings.append([bm.verts.new(G(x, y, z)) for x, y in section(hw, yb, yt)])
    n = RING
    for a, b in zip(rings[:-1], rings[1:]):
        for i in range(n):
            j = (i + 1) % n
            bm.faces.new((a[i], a[j], b[j], b[i]))
    # caps
    bm.faces.new(list(reversed(rings[0]))); bm.faces.new(rings[-1])
    bmesh.ops.recalc_face_normals(bm, faces=bm.faces)
    me = bpy.data.meshes.new(name); bm.to_mesh(me); bm.free()
    o = bpy.data.objects.new(name, me); bpy.context.scene.collection.objects.link(o)
    for m in mats: o.data.materials.append(m)
    for p in o.data.polygons:
        c = p.center; nrm = p.normal
        gx, gy, gz = c.x, c.z, -c.y                   # blender -> game
        p.material_index = paint(gx, gy, gz, (nrm.x, nrm.z, -nrm.y))
        p.use_smooth = True
    return o


def bogie(objs, pm, zc):
    objs.append(box("bframe", (0, WR + 0.18, zc), (GAUGE * 2 + 0.5, 0.34, 2.9), pm["vb_skirt"], 0.04))
    for dz in (-1.15, 1.15):
        for sx in (1, -1):
            objs.append(cylx("wheel", (sx * GAUGE, WR, zc + dz), WR, 0.14, pm["steel"], 22 if LOD == 0 else 8))
            if LOD == 0: objs.append(cylx("hub", (sx * (GAUGE + 0.09), WR, zc + dz), 0.17, 0.06, pm["vb_grey"], 12))
        objs.append(beam("axle", (-GAUGE, WR, zc + dz), (GAUGE, WR, zc + dz), 0.07, pm["black"], 8))
    for sx in (1, -1):
        objs.append(box("spring", (sx * (GAUGE + 0.12), WR + 0.42, zc), (0.22, 0.32, 0.5), pm["black"], 0.03))
        if LOD == 0: objs.append(box("brake", (sx * (GAUGE + 0.14), WR + 0.05, zc), (0.12, 0.36, 1.2), pm["vb_grey"], 0.02))


def car_body(name, HL, nose):
    """HL = half length. nose: nose toward +Z."""
    pm = pal(); objs = []
    zf = HL; zb = -HL
    NL = 6.2                                          # nose length
    secs = []
    z = zb
    while z < (zf - NL if nose else zf) - 1e-6:
        secs.append((z, HW, FLOOR, ROOF)); z += 0.25 if LOD == 0 else 1.2
    if nose:
        k = 0
        steps = 90 if LOD == 0 else 14
        for i in range(steps + 1):
            t = i / steps                              # 0 at nose root, 1 at the tip
            zz = zf - NL + NL * t
            # side silhouette: roof drops in a long convex curve, the lower line rises slightly into a chin
            yt = ROOF - (ROOF - 1.85) * (t ** 1.7)
            yb = FLOOR + 0.25 * (t ** 2.2)
            hw = HW * (1.0 - 0.52 * t ** 2.4)
            if i == steps: hw *= 0.9; yt = max(yt, yb + 0.35)
            secs.append((zz, hw, yb, yt))
    else:
        secs.append((zf, HW, FLOOR, ROOF))
    door_z = [zb + 1.6, (zf - NL - 1.2) if nose else zf - 1.6]
    WIN_Y0, WIN_Y1 = 2.35, 3.15

    def paint(x, y, z, n):
        side = abs(n[0]) > 0.55
        in_nose = nose and z > zf - NL
        if in_nose:
            t = (z - (zf - NL)) / NL
            # windscreen: upper front faces of the nose
            hwz = HW * (1.0 - 0.52 * t ** 2.4)
            if y > 1.95 and ((t - 0.56) / 0.27) ** 2 + (x / (hwz * 0.80)) ** 2 < 1.0 and n[1] > -0.2: return 2
            if y < FLOOR + 0.55 and t < 0.97: return 1      # blue chin band continuing from the sides
            if 0.82 < t and abs(x) < 0.35 and y > 1.5: return 1   # blue nose tip stripe
            return 0
        if y < FLOOR + 0.40: return 1                 # lower blue skirt band
        if side:
            for dz in door_z:
                if abs(z - dz) < 0.62 and FLOOR + 0.30 < y < 3.45: return 3
            if WIN_Y0 < y < WIN_Y1: return 2          # continuous ribbon glazing
            if WIN_Y0 - 0.22 < y < WIN_Y0 - 0.06: return 1   # thin blue line under the windows
        return 0
    body = loft(name, secs, [pm["vb_white"], pm["vb_blue"], pm["vb_win"], pm["vb_door"]], paint)
    objs.append(body)
    # underframe skirt between the bogies, equipment boxes, end gangway bellows
    bz = HL - 3.1 - (1.0 if nose else 0.0)
    objs.append(box("skirt", (0, FLOOR - 0.28, 0), (HW * 2 - 0.25, 0.56, 2 * bz - 3.4), pm["vb_skirt"], 0.03))
    for k in (-1, 1):
        objs.append(box("equip", (0, FLOOR - 0.48, k * bz * 0.45), (HW * 2 - 0.6, 0.3, 2.2), pm["black"], 0.03))
    bogie(objs, pm, bz); bogie(objs, pm, -HL + 3.1)
    for e in ([zb] if nose else [zb, zf]):
        s = 1 if e > 0 else -1
        objs.append(box("gangway", (0, 2.45, e + s * 0.18), (2.2, 2.7, 0.36), pm["black"], 0.08))
        objs.append(box("coupler", (0, 0.95, e + s * 0.25), (0.35, 0.3, 0.5), pm["vb_grey"], 0.03))
    # roof: AC units + raised fairing
    for zc in ((-HL * 0.45, HL * 0.25) if not nose else (-HL * 0.5, -HL * 0.05)):
        objs.append(box("ac", (0, ROOF + 0.12, zc), (2.0, 0.28, 3.2), pm["vb_grey"], 0.08))
        for g in range(3):
            if LOD == 0: objs.append(box("grille", (0, ROOF + 0.27, zc - 1.0 + g), (1.5, 0.02, 0.5), pm["black"]))
    if not nose:
        # pantograph (folded diamond) on the coach roof
        zc = HL * 0.62
        objs.append(box("pbase", (0, ROOF + 0.12, zc), (1.2, 0.2, 1.4), pm["vb_skirt"], 0.03))
        for sx in (0.42, -0.42):
            objs.append(beam("parm1", (sx, ROOF + 0.22, zc - 0.6), (sx * 0.6, ROOF + 0.85, zc + 0.15), 0.035, pm["steel"], 6))
            objs.append(beam("parm2", (sx * 0.6, ROOF + 0.85, zc + 0.15), (sx * 0.5, ROOF + 1.15, zc - 0.25), 0.03, pm["steel"], 6))
        objs.append(box("phead", (0, ROOF + 1.17, zc - 0.25), (1.7, 0.06, 0.25), pm["vb_grey"], 0.02))
        for sx in (0.5, -0.5):
            objs.append(beam("ins", (sx, ROOF + 0.02, zc + 0.5), (sx, ROOF + 0.32, zc + 0.5), 0.07, pm["vb_saffron"], 8))
    if nose:
        tip = zf
        # headlight clusters + marker lights + small saffron "VB" mark
        for sx in (1, -1):
            objs.append(box("headl", (sx * 0.62, 1.78, tip - 1.05), (0.42, 0.13, 0.30), pm["head"], 0.04))
            objs.append(box("marker", (sx * 0.95, 1.62, tip - 1.75), (0.16, 0.09, 0.22), pm["tail"], 0.02))
        objs.append(box("cowcatcher", (0, 0.62, tip - 0.75), (2.3, 0.5, 0.9), pm["vb_skirt"], 0.06))
        objs.append(box("vbmark", (0, 2.05, tip - 0.62), (0.45, 0.2, 0.25), pm["vb_saffron"], 0.03))
        # driver cab interior silhouette behind the windscreen (seat + console)
        objs.append(box("console", (0, 2.1, tip - NL + 2.4), (2.2, 0.5, 0.8), pm["dash"], 0.04))
        objs.append(box("dseat", (-0.6, 1.75, tip - NL + 1.4), (0.55, 0.9, 0.55), pm["seat"], 0.05))
    smooth(body, 50)
    return objs


def render_qa(objs, path, HL):
    sc = bpy.context.scene
    bpy.ops.object.light_add(type="SUN", rotation=(math.radians(50), 0, math.radians(35))); bpy.context.object.data.energy = 4
    bpy.ops.object.camera_add(location=G(HL * 1.5, 4.5, HL * 2.1)); cam = bpy.context.object
    cam.rotation_euler = (G(0, 2.0, HL * 0.2) - cam.location).to_track_quat("-Z", "Y").to_euler(); sc.camera = cam
    cam.data.lens = 35
    sc.world = bpy.data.worlds.new("w"); sc.world.color = (0.55, 0.6, 0.66)
    sc.render.engine = "CYCLES"; sc.cycles.samples = 24; sc.render.resolution_x = 720; sc.render.resolution_y = 400
    sc.render.filepath = path; bpy.ops.render.render(write_still=True)


for lod in (0, 1):
    LOD = lod; RING = 72 if lod == 0 else 24
    for name, HL, nose in (("train_nose", 10.0, True), ("train_coach", 9.0, False)):
        clear(); MATS.clear()
        objs = car_body(name, HL, nose)
        bpy.context.view_layer.update()
        fn = name + ("" if lod == 0 else "_lod1")
        n = export(os.path.join(OUT, fn + ".gxm"), objs, ROOF)
        print("TRAIN", fn, n, "tris")
        if lod == 0 and os.environ.get("TRAIN_QA"): render_qa(objs, os.path.join(OUT, "qa_" + name + ".png"), HL)
print("TRAINDONE")
