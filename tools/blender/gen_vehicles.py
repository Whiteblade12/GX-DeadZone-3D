# GX Studio - v10 Blender vehicle factory (Bharat Battle Royale)
#   blender -b --python gen_vehicles.py -- OUTDIR [names...]
# Rebuilds all 15 vehicles + both wheel types as bevelled Blender models:
#   veh_<name>.gxm        opaque body (paint, trim, interior: seats / dashboard / steering, lights, plates)
#   veh_<name>_glass.gxm  glazing only (drawn translucent in-game so drivers are visible)
#   veh_wheel.gxm / veh_cwheel.gxm
# Game frame: X right(-) / left(+), Y up, Z forward (vehicle front = +Z), ground = 0.
# Dimensions follow VehicleTypes.java (HALF_W / HALF_L / HEIGHT / WHEELS) so physics stays unchanged.
import bpy, bmesh, math, os, struct, sys, json
from mathutils import Vector, Matrix

argv = sys.argv[sys.argv.index("--") + 1:] if "--" in sys.argv else []
OUT = argv[0] if argv else "/tmp/veh"
ONLY = set(argv[1:])
os.makedirs(OUT, exist_ok=True)


def G(x, y, z):            # game (x, y-up, z-fwd) -> blender
    return Vector((x, -z, y))


def clear():
    bpy.ops.wm.read_factory_settings(use_empty=True)


MATS = {}
def mat(name, rgb, rough=0.5, metal=0.0, alpha=1.0):
    if name in MATS: return MATS[name]
    m = bpy.data.materials.new(name); m.use_nodes = True
    b = m.node_tree.nodes["Principled BSDF"]
    b.inputs["Base Color"].default_value = (*rgb, 1); b.inputs["Roughness"].default_value = rough
    b.inputs["Metallic"].default_value = metal
    if alpha < 1:
        b.inputs["Alpha"].default_value = alpha
    m["gx_col"] = rgb
    MATS[name] = m
    return m


def obj_from_bm(name, bm, m):
    me = bpy.data.meshes.new(name); bm.to_mesh(me); bm.free()
    o = bpy.data.objects.new(name, me); bpy.context.scene.collection.objects.link(o)
    o.data.materials.append(m)
    return o


def bevel(o, w=0.04, seg=2, ang=35):
    md = o.modifiers.new("bv", "BEVEL"); md.width = w; md.segments = seg
    md.limit_method = "ANGLE"; md.angle_limit = math.radians(ang)
    return o


def box(name, c, s, m, bv=0.0, seg=2):
    """c, s in game coords (centre, full size)."""
    bpy.ops.mesh.primitive_cube_add(size=1, location=G(*c))
    o = bpy.context.object; o.name = name; o.scale = (s[0], s[2], s[1])
    bpy.ops.object.transform_apply(location=False, rotation=False, scale=True)
    o.data.materials.append(m)
    if bv > 0: bevel(o, bv, seg)
    return o


def beam(name, a, b, r, m, verts=8):
    a = G(*a); b = G(*b); d = b - a
    bpy.ops.mesh.primitive_cylinder_add(vertices=verts, radius=r, depth=max(d.length, 1e-4), location=(a + b) / 2)
    o = bpy.context.object; o.name = name
    o.rotation_euler = d.to_track_quat("Z", "Y").to_euler()
    bpy.ops.object.transform_apply(location=False, rotation=True, scale=True)
    o.data.materials.append(m)
    return o


def cylx(name, c, r, w, m, verts=20):
    """cylinder with its axis along game X"""
    return beam(name, (c[0] - w / 2, c[1], c[2]), (c[0] + w / 2, c[1], c[2]), r, m, verts)


def torus(name, c, R, r, m, axis="x", maj=24, mn=8):
    bpy.ops.mesh.primitive_torus_add(major_radius=R, minor_radius=r, major_segments=maj, minor_segments=mn, location=G(*c))
    o = bpy.context.object; o.name = name
    if axis == "x": o.rotation_euler = (0, math.radians(90), 0)
    elif axis == "z": o.rotation_euler = (math.radians(90), 0, 0)
    bpy.ops.object.transform_apply(location=False, rotation=True, scale=True)
    o.data.materials.append(m)
    return o


def prism(name, prof, hw0, hw1, m, belt=None, taper_from=None):
    """Extrude a side silhouette prof=[(z, y)...] (closed, any winding) across the width.
    Vertices above `taper_from` get their half-width linearly reduced toward hw1 at the top (tumblehome)."""
    bm = bmesh.new()
    ys = [p[1] for p in prof]; ytop = max(ys)
    L, R = [], []
    for z, y in prof:
        hw = hw0
        if taper_from is not None and y > taper_from:
            k = (y - taper_from) / max(1e-4, ytop - taper_from); hw = hw0 + (hw1 - hw0) * k
        L.append(bm.verts.new(G(hw, y, z))); R.append(bm.verts.new(G(-hw, y, z)))
    n = len(prof)
    bm.faces.new(L); bm.faces.new(list(reversed(R)))
    for i in range(n):
        j = (i + 1) % n
        bm.faces.new((L[i], R[i], R[j], L[j]))
    bmesh.ops.recalc_face_normals(bm, faces=bm.faces)
    return obj_from_bm(name, bm, m)


def arch_cut(o, wheels, extra=0.07, hw=2.0):
    for i, (wx, wy, wz, r) in enumerate(wheels):
        c = cylx("cut%d" % i, (0, wy, wz), r + extra, hw * 2 + 1, mat("cutter", (1, 0, 1)), 28)
        c.hide_render = True; c.hide_viewport = True; c["cutter"] = 1
        md = o.modifiers.new("arch%d" % i, "BOOLEAN"); md.operation = "DIFFERENCE"; md.object = c; md.solver = "EXACT"


def smooth(o, ang=40):
    for p in o.data.polygons: p.use_smooth = True
    try:
        bpy.context.view_layer.objects.active = o; o.select_set(True)
        bpy.ops.object.shade_smooth_by_angle(angle=math.radians(ang))
        o.select_set(False)
    except Exception:
        pass


def export(path, objs, ao_h=1.6):
    dg = bpy.context.evaluated_depsgraph_get()
    buf = []; ntri = 0
    for o in objs:
        if o.get("cutter"): continue
        oe = o.evaluated_get(dg); me = oe.to_mesh(); me.calc_loop_triangles()
        mw = o.matrix_world; nm = mw.to_3x3().inverted().transposed()
        cols = [tuple(ms.material["gx_col"]) if ms.material and "gx_col" in ms.material else (0.6, 0.6, 0.6)
                for ms in o.material_slots] or [(0.6, 0.6, 0.6)]
        try: cn = me.corner_normals
        except AttributeError: cn = None
        for lt in me.loop_triangles:
            c = cols[min(lt.material_index, len(cols) - 1)]
            fn = (nm @ lt.normal).normalized()
            for li, vi in zip(lt.loops, lt.vertices):
                p = mw @ me.vertices[vi].co
                ln = (cn[li].vector if cn is not None else me.loops[li].normal) if lt.use_smooth else lt.normal
                n = (nm @ ln).normalized()
                ao = 0.70 + 0.30 * min(1.0, max(0.0, p.z / ao_h))      # sill / underbody darker
                ao *= 0.88 + 0.12 * max(0.0, fn.z)
                buf += [p.x, p.z, -p.y, n.x, n.z, -n.y, c[0] * ao, c[1] * ao, c[2] * ao, 0.5, 0.5]
            ntri += 1
        oe.to_mesh_clear()
    with open(path, "wb") as f:
        f.write(struct.pack("<II", 0x4D585453, ntri * 3)); f.write(struct.pack("<%df" % len(buf), *buf))
    return ntri


# ------------------------------------------------------------------------------------------------ palette
def P():
    return dict(
        black=mat("black", (0.035, 0.035, 0.04), 0.4, 0.3), tyre=mat("tyre", (0.05, 0.05, 0.055), 0.9),
        trim=mat("trim", (0.10, 0.10, 0.11), 0.6), chrome=mat("chrome", (0.80, 0.80, 0.82), 0.15, 1.0),
        glass=mat("glass", (0.20, 0.30, 0.36), 0.05), head=mat("head", (1.0, 0.96, 0.82), 0.2),
        tail=mat("tail", (0.85, 0.06, 0.05), 0.3), amber=mat("amber", (1.0, 0.55, 0.05), 0.3),
        plate=mat("plate", (0.95, 0.95, 0.92), 0.5), plate_y=mat("plate_y", (0.98, 0.82, 0.10), 0.5),
        seat=mat("seat", (0.16, 0.12, 0.10), 0.8), dash=mat("dash", (0.09, 0.09, 0.10), 0.7),
        red=mat("red", (0.80, 0.07, 0.06), 0.4), blue=mat("blue", (0.06, 0.20, 0.75), 0.4),
        white=mat("white", (0.92, 0.92, 0.90), 0.35), yellow=mat("yellow", (0.98, 0.78, 0.06), 0.35),
        khaki=mat("khaki", (0.42, 0.40, 0.24), 0.8), olive=mat("olive", (0.26, 0.31, 0.16), 0.8),
        canvas=mat("canvas", (0.10, 0.10, 0.09), 0.9), steel=mat("steel", (0.45, 0.46, 0.48), 0.35, 0.8),
        wood=mat("wood", (0.40, 0.26, 0.14), 0.8), green=mat("green", (0.06, 0.45, 0.16), 0.4),
        orange=mat("orange", (0.95, 0.42, 0.05), 0.4), cream=mat("cream", (0.93, 0.88, 0.72), 0.5),
    )


def interior(objs, pm, hw, zf, zb, seat_y, floor_y, rhd_x, rows=2, wheel=True, dash_y=None):
    """Seats + dashboard + steering wheel. rhd_x: driver x (India = right-hand drive => negative x)."""
    objs.append(box("floor", (0, floor_y, (zf + zb) / 2), (hw * 2 - 0.12, 0.05, zf - zb), pm["dash"]))
    dy = dash_y if dash_y else seat_y + 0.35
    objs.append(box("dash", (0, dy, zf - 0.12), (hw * 2 - 0.14, 0.16, 0.26), pm["dash"], 0.03))
    rowz = [zf - 0.85 - k * 0.85 for k in range(rows)]
    for k, rz in enumerate(rowz):
        if rz < zb + 0.2: break
        for sx in ((rhd_x, -rhd_x) if k == 0 else (0.0,)):
            w = 0.48 if k == 0 else hw * 2 - 0.25
            objs.append(box("cush", (sx, seat_y - 0.06, rz), (w, 0.12, 0.5), pm["seat"], 0.04))
            objs.append(box("back", (sx, seat_y + 0.28, rz - 0.27), (w, 0.62, 0.11), pm["seat"], 0.04))
            if k == 0: objs.append(box("hrest", (sx, seat_y + 0.66, rz - 0.29), (0.26, 0.17, 0.09), pm["seat"], 0.03))
    if wheel:
        sw = torus("steer", (rhd_x, dy + 0.12, zf - 0.38), 0.18, 0.022, pm["black"], "z", 20, 6)
        sw.rotation_euler = (math.radians(90 - 60), 0, 0)
        objs.append(sw)
        objs.append(beam("column", (rhd_x, dy + 0.12, zf - 0.38), (rhd_x, dy - 0.02, zf - 0.12), 0.03, pm["black"]))
    return rowz[0]


def lights(objs, pm, hw, zf, zb, y_head, y_tail, round_=False):
    for sx in (1, -1):
        if round_:
            c = cylx("hl", (0, y_head, zf + 0.005), 0.11, 0.02, pm["head"])
            c.rotation_euler = (math.radians(90), 0, 0); bpy.context.view_layer.update()
            o = beam("hl%d" % sx, (sx * (hw - 0.26), y_head, zf - 0.02), (sx * (hw - 0.26), y_head, zf + 0.03), 0.12, pm["head"], 16)
            bpy.data.objects.remove(c)
            objs.append(o)
        else:
            objs.append(box("hl", (sx * (hw - 0.24), y_head, zf), (0.34, 0.12, 0.05), pm["head"], 0.02))
        objs.append(box("ind", (sx * (hw - 0.05), y_head, zf - 0.01), (0.08, 0.10, 0.05), pm["amber"], 0.01))
        objs.append(box("tl", (sx * (hw - 0.18), y_tail, zb), (0.26, 0.14, 0.05), pm["tail"], 0.02))


def plates(objs, pm, zf, zb, y, yellow=False):
    m = pm["plate_y"] if yellow else pm["plate"]
    objs.append(box("plf", (0, y, zf + 0.01), (0.50, 0.12, 0.02), m))
    objs.append(box("plb", (0, y, zb - 0.01), (0.50, 0.12, 0.02), m))


def mirrors(objs, pm, hw, y, z, m):
    for sx in (1, -1):
        objs.append(beam("marm", (sx * hw, y - 0.02, z), (sx * (hw + 0.12), y, z - 0.03), 0.015, pm["black"]))
        objs.append(box("mir", (sx * (hw + 0.16), y + 0.02, z - 0.04), (0.11, 0.09, 0.05), m, 0.02))


SEATS = {}


# ------------------------------------------------------------------------------------------------ car family
def car(name, HW, HL, H, wheels, paint, roofm=None, style="sedan", livery=None, plate_yellow=False, belt=0.86):
    pm = P(); objs = []; glass = []
    clr = min(w[1] for w in wheels) * 0.55 + 0.05          # rocker height
    r0 = wheels[0][3]
    zf, zb = HL, -HL
    if style == "sedan":
        cowl, ws, rf, rr, rg = 0.62 * HL, 0.62 * HL, 0.02 * HL, -0.42 * HL, -0.62 * HL
        lower = [(zf, clr + 0.08), (zf + 0.02, belt - 0.22), (zf - 0.08, belt - 0.12), (zf - 0.30, belt - 0.04), (cowl, belt),
                 (rg, belt + 0.01), (zb + 0.20, belt - 0.03), (zb + 0.02, belt - 0.16), (zb, clr + 0.10), (zb + 0.25, clr), (zf - 0.25, clr)]
    elif style == "sports":
        cowl, ws, rf, rr, rg = 0.40 * HL, 0.40 * HL, -0.12 * HL, -0.45 * HL, -0.78 * HL
        lower = [(zf, clr + 0.06), (zf + 0.02, belt - 0.30), (zf - 0.30, belt - 0.12), (cowl, belt),
                 (rg, belt + 0.03), (zb + 0.08, belt + 0.02), (zb, belt - 0.14), (zb, clr + 0.08), (zb + 0.25, clr), (zf - 0.25, clr)]
    elif style == "suv":             # boxy SUV / van-like (police SUV, armored)
        cowl, ws, rf, rr, rg = 0.70 * HL, 0.70 * HL, 0.40 * HL, zb + 0.10, zb + 0.06
        lower = [(zf, clr + 0.10), (zf + 0.01, belt - 0.18), (zf - 0.06, belt - 0.06), (cowl, belt),
                 (zb + 0.04, belt), (zb, belt - 0.10), (zb, clr + 0.10), (zb + 0.25, clr), (zf - 0.25, clr)]
    elif style == "van":             # ambulance
        cowl, ws, rf, rr, rg = 0.78 * HL, 0.80 * HL, 0.55 * HL, zb + 0.05, zb + 0.03
        lower = [(zf, clr + 0.10), (zf + 0.01, belt - 0.12), (zf - 0.10, belt - 0.02), (cowl, belt),
                 (zb, belt), (zb, clr + 0.10), (zb + 0.25, clr), (zf - 0.25, clr)]
    body = prism(name + "_lower", lower, HW, HW, paint)
    arch_cut(body, wheels, 0.06, HW)
    bevel(body, 0.05, 3, 30); smooth(body, 35); objs.append(body)
    # greenhouse (glass prism) + roof + pillars
    roof_y = H - 0.03
    tum = 0.80 if style in ("sedan", "sports") else 0.94
    if style == "van":
        cab_end = rf - 0.75
        gh = [(ws, belt - 0.01), (rf, roof_y - 0.02), (cab_end, roof_y - 0.02), (cab_end, belt - 0.01)]
        vb = box("vanbox", (0, (belt + roof_y) / 2, (cab_end + zb) / 2), (HW * tum * 2 + 0.02, roof_y - belt + 0.04, cab_end - zb), paint, 0.05)
        objs.append(vb); rr = zb + 0.02
    else:
        gh = [(ws, belt - 0.01), (rf, roof_y - 0.02), (rr, roof_y - 0.02), (rg, belt - 0.01)]
    g = prism(name + "_glass", gh, HW * 0.96, HW * tum, pm["glass"], taper_from=belt)
    glass.append(g)
    roofw = HW * tum * 2 + 0.04
    rl = (rf - rr) + 0.10
    rm = roofm if roofm else paint
    objs.append(box("roof", (0, roof_y + 0.015, (rf + rr) / 2), (roofw, 0.06, rl), rm, 0.03))
    for sx in (1, -1):
        wb, wt = HW * 0.965, HW * tum + 0.005
        objs.append(beam("apil", (sx * wb, belt, ws - 0.02), (sx * wt, roof_y, rf), 0.035, rm, 6))
        objs.append(beam("cpil", (sx * wb, belt, rg + 0.02), (sx * wt, roof_y, rr), 0.05 if style != "sedan" else 0.06, rm, 6))
        bz = (rf + rr) / 2 + 0.05
        bzb = ws + (rg - ws) * ((bz - ws) / (rg - ws)) if rg != ws else bz
        objs.append(beam("bpil", (sx * wb, belt, bz), (sx * wt, roof_y, bz), 0.035, pm["black"], 6))
        # window seal strip along the beltline
        objs.append(beam("belt", (sx * (HW + 0.002), belt - 0.005, ws), (sx * (HW + 0.002), belt - 0.005, rg), 0.012, pm["chrome"], 4))
        # door shut lines
        for dz in ((ws + bz) / 2 + 0.4, bz):
            objs.append(box("dline", (sx * (HW + 0.004), (clr + belt) / 2, dz), (0.008, belt - clr - 0.12, 0.012), pm["black"]))
        objs.append(box("handle", (sx * (HW + 0.01), belt - 0.12, bz + 0.25), (0.02, 0.035, 0.14), pm["chrome"], 0.005))
    # bumpers, grille, lights, plates, mirrors
    objs.append(box("bumpf", (0, clr + 0.18, zf + 0.03), (HW * 2 - 0.02, 0.18, 0.12), pm["trim"], 0.04))
    objs.append(box("bumpb", (0, clr + 0.18, zb - 0.03), (HW * 2 - 0.02, 0.18, 0.12), pm["trim"], 0.04))
    objs.append(box("grille", (0, belt - 0.24, zf + 0.012), (HW * 0.9, 0.14, 0.04), pm["black"], 0.01))
    for k in range(4):
        objs.append(box("gbar", (0, belt - 0.29 + k * 0.035, zf + 0.03), (HW * 0.88, 0.01, 0.01), pm["chrome"]))
    lights(objs, pm, HW, zf + 0.005, zb - 0.005, belt - 0.22, belt - 0.12)
    plates(objs, pm, zf + 0.09, zb - 0.09, clr + 0.18, plate_yellow)
    mirrors(objs, pm, HW, belt + 0.08, ws - 0.15, paint)
    seat_y = clr + 0.30 + (0.1 if style in ("suv", "van") else 0.0)
    rz = interior(objs, pm, HW * 0.9, ws - 0.05, rg + 0.1, seat_y, clr + 0.12, -0.36 * (HW / 0.98),
                  rows=2 if HL > 2.0 else 1, dash_y=belt - 0.04)
    SEATS[name] = dict(x=round(-0.36 * (HW / 0.98), 3), y=round(seat_y, 3), z=round(rz, 3), pose="car")
    if livery: livery(objs, pm, HW, HL, H, belt, clr, roof_y, rf, rr)
    return objs, glass


def taxi_livery(objs, pm, HW, HL, H, belt, clr, roof_y, rf, rr):
    objs.append(box("taxisign", (0, roof_y + 0.12, (rf + rr) / 2), (0.6, 0.16, 0.22), pm["yellow"], 0.03))
    objs.append(box("taxisignb", (0, roof_y + 0.12, (rf + rr) / 2), (0.62, 0.08, 0.06), pm["black"]))


def police_livery(objs, pm, HW, HL, H, belt, clr, roof_y, rf, rr):
    zc = (rf + rr) / 2 + 0.2
    objs.append(box("lbar", (0, roof_y + 0.07, zc), (1.1, 0.08, 0.25), pm["black"], 0.02))
    objs.append(box("lr", (0.28, roof_y + 0.13, zc), (0.45, 0.07, 0.2), pm["red"], 0.02))
    objs.append(box("lb", (-0.28, roof_y + 0.13, zc), (0.45, 0.07, 0.2), pm["blue"], 0.02))
    for sx in (1, -1):
        objs.append(box("stripe", (sx * (HW + 0.006), (clr + belt) / 2 + 0.05, 0), (0.006, 0.10, HL * 1.7), pm["blue"]))
        objs.append(box("stripe2", (sx * (HW + 0.007), (clr + belt) / 2 - 0.06, 0), (0.006, 0.05, HL * 1.7), pm["red"]))


def amb_livery(objs, pm, HW, HL, H, belt, clr, roof_y, rf, rr):
    objs.append(box("lbar", (0, roof_y + 0.07, rf - 0.15), (1.2, 0.09, 0.25), pm["black"], 0.02))
    objs.append(box("lr", (0.3, roof_y + 0.13, rf - 0.15), (0.5, 0.08, 0.2), pm["red"], 0.02))
    objs.append(box("lb", (-0.3, roof_y + 0.13, rf - 0.15), (0.5, 0.08, 0.2), pm["blue"], 0.02))
    for sx in (1, -1):
        x = sx * (HW + 0.006)
        objs.append(box("crossv", (x, belt + 0.45, -0.6), (0.006, 0.55, 0.16), pm["red"]))
        objs.append(box("crossh", (x, belt + 0.45, -0.6), (0.006, 0.16, 0.55), pm["red"]))
        objs.append(box("band", (x, belt - 0.1, 0), (0.006, 0.12, HL * 1.8), pm["red"]))
    # glass is only the cab: the van box is opaque (handled by caller), rear box doors
    objs.append(box("rdoor", (0, (clr + H) / 2, -HL - 0.005), (HW * 1.6, H - clr - 0.4, 0.01), pm["black"]))


# ------------------------------------------------------------------------------------------------ special types
def jeep(name, HW, HL, H, wheels, paint):
    """Open-top Indian 4x4 (Gypsy/Thar style): tub body, fold-down windshield, roll cage, spare wheel."""
    pm = P(); objs = []; glass = []
    clr = 0.45; belt = 1.12
    tub = [(HL - 0.05, clr + 0.05), (HL, 0.98), (HL - 0.75, 1.10), (0.55, 1.12), (0.55, belt), (-HL, belt), (-HL, clr + 0.05),
           (-HL + 0.3, clr), (HL - 0.3, clr)]
    body = prism(name + "_tub", tub, HW - 0.04, HW - 0.04, paint)
    arch_cut(body, wheels, 0.08, HW); bevel(body, 0.04, 2, 30); smooth(body); objs.append(body)
    for sx in (1, -1):         # flared fenders
        for (wx, wy, wz, r) in wheels:
            f = torus("fender", (sx * (HW - 0.03), wy, wz), r + 0.10, 0.05, pm["black"], "x", 24, 6)
            # keep only upper half of the flare: cut with a box
            bm = bmesh.new(); bm.from_mesh(f.data)
            bmesh.ops.delete(bm, geom=[v for v in bm.verts if v.co.z < -0.02], context="VERTS")
            bm.to_mesh(f.data); bm.free(); objs.append(f)
    # windshield frame + glass
    wz = 0.50
    for sx in (1, -1):
        objs.append(beam("wsf", (sx * (HW - 0.06), belt, wz), (sx * (HW - 0.10), belt + 0.48, wz - 0.12), 0.03, paint, 6))
    objs.append(beam("wst", (HW - 0.10, belt + 0.48, wz - 0.12), (-HW + 0.10, belt + 0.48, wz - 0.12), 0.03, paint, 6))
    gp = [(wz + 0.01, belt + 0.02), (wz - 0.11, belt + 0.46), (wz - 0.13, belt + 0.46), (wz - 0.01, belt + 0.02)]
    glass.append(prism("ws", gp, HW - 0.12, HW - 0.12, pm["glass"]))
    # roll cage
    for sx in (1, -1):
        x = sx * (HW - 0.10)
        objs.append(beam("rc1", (x, belt, -0.25), (x, H - 0.02, -0.30), 0.035, pm["black"]))
        objs.append(beam("rc2", (x, belt, -HL + 0.15), (x, H - 0.05, -HL + 0.2), 0.035, pm["black"]))
        objs.append(beam("rc3", (x, H - 0.02, -0.30), (x, H - 0.05, -HL + 0.2), 0.035, pm["black"]))
        objs.append(beam("rc4", (x, H - 0.02, -0.30), (sx * (HW - 0.10), belt + 0.48, wz - 0.12), 0.03, pm["black"]))
    objs.append(beam("rcx", (HW - 0.10, H - 0.02, -0.30), (-HW + 0.10, H - 0.02, -0.30), 0.035, pm["black"]))
    objs.append(beam("rcx2", (HW - 0.10, H - 0.05, -HL + 0.2), (-HW + 0.10, H - 0.05, -HL + 0.2), 0.035, pm["black"]))
    # bonnet details, grille slots, round headlamps, bumper, spare wheel, jerry can
    objs.append(box("grille", (0, 0.80, HL + 0.01), (1.0, 0.30, 0.03), pm["black"], 0.01))
    for k in range(7):
        objs.append(box("slot", ((k - 3) * 0.12, 0.80, HL + 0.025), (0.05, 0.24, 0.01), pm["trim"]))
    for sx in (1, -1):
        objs.append(beam("hl", (sx * (HW - 0.28), 0.82, HL - 0.01), (sx * (HW - 0.28), 0.82, HL + 0.04), 0.10, pm["head"], 16))
        objs.append(torus("hlr", (sx * (HW - 0.28), 0.82, HL + 0.03), 0.10, 0.015, pm["chrome"], "z", 16, 4))
        objs.append(box("tl", (sx * (HW - 0.15), 0.85, -HL - 0.01), (0.14, 0.2, 0.04), pm["tail"], 0.02))
    objs.append(box("bump", (0, 0.52, HL + 0.08), (HW * 2 + 0.06, 0.16, 0.14), pm["black"], 0.03))
    objs.append(box("bumpb", (0, 0.52, -HL - 0.06), (HW * 2, 0.14, 0.12), pm["black"], 0.03))
    objs.append(cylx("spare", (0, 0.95, -HL - 0.17), 0.36, 0.22, pm["tyre"], 24))
    objs.append(cylx("spareh", (0, 0.95, -HL - 0.17), 0.18, 0.24, pm["steel"], 12))
    for o in objs[-2:]:
        o.rotation_euler = (0, 0, math.radians(90)); bpy.context.view_layer.objects.active = o
    bpy.context.view_layer.update()
    for o in objs[-2:]:
        o.select_set(True); bpy.context.view_layer.objects.active = o
        bpy.ops.object.transform_apply(location=False, rotation=True, scale=False); o.select_set(False)
    objs.append(box("can", (HW - 0.25, 1.30, -HL + 0.2), (0.16, 0.36, 0.26), pm["olive"], 0.02))
    plates(objs, pm, HL + 0.16, -HL - 0.13, 0.55)
    mirrors(objs, pm, HW - 0.04, belt + 0.1, 0.45, pm["black"])
    seat_y = 0.86
    rz = interior(objs, pm, HW - 0.12, 0.45, -HL + 0.2, seat_y, 0.6, -0.40, rows=2, dash_y=1.02)
    SEATS[name] = dict(x=-0.40, y=seat_y, z=round(rz, 3), pose="car")
    return objs, glass


def pickup(name, HW, HL, H, wheels, paint):
    objs, glass = car(name, HW, HL * 0.62, H, [(0.0, 0.41, 99.0, 0.41)], paint, style="suv", belt=1.02)
    # move the cab forward: the car() helper built a short car centred at 0; shift everything +z
    shift = HL - HL * 0.62
    for o in objs + glass:
        o.location = o.location + G(0, 0, shift) - G(0, 0, 0)
    SEATS[name]["z"] = round(SEATS[name]["z"] + shift, 3)
    pm = P()
    bz0, bz1 = -HL, HL - 2 * HL * 0.62 + 0.0 + shift - 0.0
    bz1 = shift - HL * 0.62 - 0.02
    bed = [(bz1, 0.55), (bz1, 1.05), (bz0, 1.05), (bz0, 0.55)]
    b = prism("bedside", bed, HW, HW, paint)
    arch_cut(b, [w for w in wheels if w[2] < 0], 0.07, HW); bevel(b, 0.03, 2); objs.append(b)
    # hollow the bed: inner floor + dark interior box
    objs.append(box("bedin", (0, 1.0, (bz0 + bz1) / 2), (HW * 2 - 0.12, 0.06, (bz1 - bz0) - 0.12), pm["trim"]))
    objs.append(box("tailg", (0, 0.82, bz0 - 0.02), (HW * 2 - 0.02, 0.5, 0.05), paint, 0.02))
    objs.append(box("bump", (0, 0.5, bz0 - 0.08), (HW * 2, 0.15, 0.12), pm["chrome"], 0.03))
    for sx in (1, -1):
        objs.append(box("tl", (sx * (HW - 0.12), 0.9, bz0 - 0.05), (0.14, 0.26, 0.03), pm["tail"], 0.01))
    # front arches were cut on the cab body with its own wheel list: re-cut with the real front wheels
    cab = objs[0]
    for md in list(cab.modifiers):
        if md.type == "BOOLEAN": cab.modifiers.remove(md)
    arch_cut(cab, [w for w in wheels if w[2] > 0], 0.07, HW)       # cutters in world space (cab already moved)
    return objs, glass


def truck(name, HW, HL, H, wheels, paint):
    """Indian goods truck: bonneted cab with glass, colourful painted cargo body with high wooden sides."""
    pm = P(); objs = []; glass = []
    cab_z1, cab_z0 = HL, HL - 2.1
    clr = 0.55; belt = 1.55
    cab = [(cab_z1, clr + 0.1), (cab_z1 + 0.02, 1.25), (cab_z1 - 0.55, 1.45), (cab_z1 - 0.75, belt), (cab_z0, belt),
           (cab_z0, clr + 0.1), (cab_z0 + 0.3, clr), (cab_z1 - 0.3, clr)]
    c = prism("cab", cab, HW - 0.05, HW - 0.05, paint)
    arch_cut(c, [w for w in wheels if w[2] > 0], 0.08, HW); bevel(c, 0.05, 2, 30); smooth(c); objs.append(c)
    gh = [(cab_z1 - 0.76, belt - 0.01), (cab_z1 - 0.95, 2.38), (cab_z0 + 0.05, 2.38), (cab_z0 + 0.05, belt - 0.01)]
    glass.append(prism("cabg", gh, HW - 0.07, HW - 0.12, pm["glass"], taper_from=belt))
    objs.append(box("cabroof", (0, 2.45, (cab_z1 - 0.95 + cab_z0) / 2), (HW * 2 - 0.12, 0.14, cab_z1 - 0.95 - cab_z0 + 0.15), paint, 0.05))
    objs.append(box("visor", (0, 2.52, cab_z1 - 0.9), (HW * 2 - 0.1, 0.1, 0.35), pm["orange"], 0.03))
    for sx in (1, -1):
        objs.append(beam("ap", (sx * (HW - 0.07), belt, cab_z1 - 0.76), (sx * (HW - 0.12), 2.38, cab_z1 - 0.95), 0.045, paint, 6))
        objs.append(beam("bp", (sx * (HW - 0.07), belt, cab_z0 + 0.7), (sx * (HW - 0.12), 2.38, cab_z0 + 0.7), 0.04, paint, 6))
        objs.append(box("step", (sx * (HW - 0.1), clr + 0.05, cab_z0 + 0.5), (0.2, 0.05, 0.5), pm["steel"]))
        objs.append(box("mirr", (sx * (HW + 0.22), 2.0, cab_z1 - 0.85), (0.06, 0.38, 0.18), pm["black"], 0.02))
        objs.append(beam("marm", (sx * (HW - 0.05), 1.95, cab_z1 - 0.85), (sx * (HW + 0.2), 2.0, cab_z1 - 0.85), 0.015, pm["black"]))
    objs.append(box("grille", (0, 1.0, cab_z1 + 0.02), (1.3, 0.45, 0.04), pm["chrome"], 0.02))
    for k in range(6):
        objs.append(box("gb", (0, 0.82 + k * 0.07, cab_z1 + 0.045), (1.25, 0.02, 0.01), pm["black"]))
    lights(objs, pm, HW - 0.05, cab_z1 + 0.02, -HL - 0.01, 0.95, 0.9, round_=True)
    objs.append(box("bump", (0, 0.62, cab_z1 + 0.1), (HW * 2, 0.22, 0.16), pm["black"], 0.03))
    # chassis + cargo body
    objs.append(box("chassis", (0, 0.75, (cab_z0 - HL) / 2), (1.0, 0.18, cab_z0 + HL), pm["black"]))
    bz1 = cab_z0 - 0.08
    objs.append(box("bedfloor", (0, 1.1, (bz1 - HL) / 2), (HW * 2, 0.12, bz1 + HL), pm["wood"], 0.02))
    bands = [pm["orange"], pm["green"], pm["blue"], pm["yellow"]]
    for k in range(4):
        y = 1.25 + k * 0.33
        for sx in (1, -1):
            objs.append(box("side%d" % k, (sx * (HW - 0.03), y, (bz1 - HL) / 2), (0.06, 0.32, bz1 + HL - 0.02), bands[k], 0.01))
        objs.append(box("backs%d" % k, (0, y, -HL + 0.03), (HW * 2 - 0.02, 0.32, 0.06), bands[(k + 1) % 4], 0.01))
        objs.append(box("fronts%d" % k, (0, y + 0.2, bz1 - 0.03), (HW * 2 - 0.02, 0.32, 0.06), bands[(k + 2) % 4], 0.01))
    for zz in (bz1 - 0.05, -HL + 0.05, (bz1 - HL) / 2):
        for sx in (1, -1):
            objs.append(box("post", (sx * (HW - 0.01), 1.8, zz), (0.08, 1.4, 0.08), pm["steel"]))
    # rear lights + "HORN OK PLEASE" board (painted panel)
    for sx in (1, -1):
        objs.append(box("tl", (sx * (HW - 0.2), 0.95, -HL - 0.02), (0.2, 0.12, 0.04), pm["tail"], 0.01))
    objs.append(box("hop", (0, 0.88, -HL - 0.03), (1.0, 0.22, 0.02), pm["yellow"]))
    objs.append(box("mudf", (0, 0.65, -HL - 0.04), (HW * 2 - 0.3, 0.35, 0.02), pm["black"]))
    plates(objs, pm, cab_z1 + 0.19, -HL - 0.05, 0.62, True)
    seat_y = 1.62
    rz = interior(objs, pm, HW - 0.15, cab_z1 - 0.8, cab_z0 + 0.1, seat_y, 1.25, -0.45, rows=1, dash_y=1.72)
    SEATS[name] = dict(x=-0.45, y=seat_y, z=round(rz, 3), pose="car")
    return objs, glass


def bus(name, HW, HL, H, wheels, paint):
    pm = P(); objs = []; glass = []
    clr = 0.32; belt = 1.35; top = H - 0.08
    prof = [(HL, clr + 0.1), (HL + 0.02, belt), (-HL, belt), (-HL, clr + 0.1), (-HL + 0.3, clr), (HL - 0.3, clr)]
    b = prism("lower", prof, HW, HW, pm["cream"])
    arch_cut(b, wheels, 0.07, HW); bevel(b, 0.05, 2); smooth(b); objs.append(b)
    gh = [(HL, belt), (HL - 0.10, top - 0.15), (-HL + 0.02, top - 0.15), (-HL + 0.02, belt)]
    glass.append(prism("bglass", gh, HW - 0.02, HW - 0.05, pm["glass"], taper_from=belt))
    objs.append(box("roof", (0, top, 0), (HW * 2 - 0.04, 0.2, HL * 2 - 0.04), pm["cream"], 0.08))
    objs.append(box("rack", (0, top + 0.16, -0.5), (HW * 2 - 0.4, 0.08, HL * 1.3), pm["steel"], 0.02))
    nwin = 9
    for sx in (1, -1):
        for k in range(nwin + 1):
            z = -HL + 0.05 + k * (2 * HL - 0.1) / nwin
            objs.append(beam("pil", (sx * (HW - 0.015), belt, z), (sx * (HW - 0.045), top - 0.12, z), 0.04, pm["cream"], 6))
        objs.append(box("redband", (sx * (HW + 0.005), belt - 0.18, 0), (0.01, 0.22, HL * 2 - 0.1), pm["red"]))
        objs.append(box("redband2", (sx * (HW + 0.005), clr + 0.25, 0), (0.01, 0.12, HL * 2 - 0.1), pm["red"]))
        objs.append(box("door", (sx * (HW + 0.004), (clr + top) / 2 - 0.2, HL - 1.0), (0.01, top - clr - 0.5, 0.9), pm["black"])) if sx < 0 else None
    objs = [o for o in objs if o is not None]
    objs.append(box("bump", (0, clr + 0.15, HL + 0.04), (HW * 2, 0.22, 0.1), pm["black"], 0.03))
    objs.append(box("bumpb", (0, clr + 0.15, -HL - 0.04), (HW * 2, 0.22, 0.1), pm["black"], 0.03))
    objs.append(box("dest", (0, top - 0.32, HL + 0.01), (1.6, 0.22, 0.03), pm["black"]))
    objs.append(box("destl", (0, top - 0.32, HL + 0.025), (1.4, 0.12, 0.01), pm["amber"]))
    lights(objs, pm, HW, HL + 0.01, -HL - 0.01, clr + 0.45, clr + 0.6, round_=True)
    mirrors(objs, pm, HW, belt + 0.55, HL - 0.15, pm["black"])
    plates(objs, pm, HL + 0.1, -HL - 0.1, clr + 0.15, True)
    seat_y = 1.25
    objs.append(box("floor", (0, 0.95, 0), (HW * 2 - 0.1, 0.05, HL * 2 - 0.2), pm["dash"]))
    for k in range(9):
        z = HL - 2.2 - k * 0.95
        for sx in (1, -1):
            objs.append(box("bs", (sx * (HW - 0.45), 1.15, z), (0.75, 0.1, 0.45), pm["blue"], 0.03))
            objs.append(box("bb", (sx * (HW - 0.45), 1.45, z - 0.22), (0.75, 0.55, 0.08), pm["blue"], 0.03))
    objs.append(box("dash", (0, 1.45, HL - 0.25), (HW * 2 - 0.2, 0.2, 0.35), pm["dash"]))
    sw = torus("steer", (-0.6, 1.62, HL - 0.6), 0.25, 0.025, pm["black"], "z", 20, 6)
    sw.rotation_euler = (math.radians(90 - 35), 0, 0); objs.append(sw)
    objs.append(box("dseat", (-0.6, seat_y - 0.06, HL - 1.1), (0.5, 0.12, 0.5), pm["seat"], 0.04))
    objs.append(box("dback", (-0.6, seat_y + 0.28, HL - 1.37), (0.5, 0.62, 0.1), pm["seat"], 0.04))
    SEATS[name] = dict(x=-0.6, y=seat_y, z=HL - 1.1, pose="car")
    return objs, glass


def tempo(name, HW, HL, H, wheels, paint):
    """Auto-rickshaw: green lower body, yellow canvas-top, open sides, single front wheel, handlebar steering."""
    pm = P(); objs = []; glass = []
    yel = pm["yellow"]; grn = mat("autogreen", (0.05, 0.40, 0.16), 0.4)
    clr = 0.30
    nose = [(HL - 0.05, 0.45), (HL, 0.95), (HL - 0.35, 1.15), (HL - 0.55, 1.15), (HL - 0.55, 0.45)]
    objs.append(bevel(prism("nose", nose, 0.42, 0.42, grn), 0.05, 3)); smooth(objs[-1])
    floor = [(HL - 0.55, clr + 0.12), (HL - 0.55, 0.62), (-HL + 0.05, 0.62), (-HL, clr + 0.15), (-HL + 0.15, clr + 0.05)]
    f = prism("tub", floor, HW - 0.02, HW - 0.02, grn); arch_cut(f, [w for w in wheels if w[2] < 0], 0.06, HW)
    bevel(f, 0.04, 2); objs.append(f)
    gp = [(HL - 0.32, 1.17), (HL - 0.48, 1.62), (HL - 0.52, 1.62), (HL - 0.38, 1.17)]
    glass.append(prism("ws", gp, 0.40, 0.40, pm["glass"]))
    # canopy: rounded canvas roof on a frame
    can = [(HL - 0.45, 1.62), (HL - 0.60, H - 0.04), (-HL + 0.10, H - 0.02), (-HL - 0.02, 1.10), (-HL + 0.04, 1.10),
           (-HL + 0.14, H - 0.08), (HL - 0.58, H - 0.10), (HL - 0.49, 1.60)]
    cp = prism("canopy", can, HW, HW * 0.92, pm["canvas"], taper_from=1.6); bevel(cp, 0.03, 2); smooth(cp); objs.append(cp)
    objs.append(box("yband", (0, H - 0.05, 0), (HW * 2 * 0.93, 0.06, HL * 2 - 0.5), yel, 0.02))
    for sx in (1, -1):
        objs.append(beam("pole", (sx * (HW - 0.04), 0.62, HL - 0.55), (sx * (HW - 0.06), H - 0.06, HL - 0.6), 0.025, pm["black"]))
        objs.append(beam("pole2", (sx * (HW - 0.04), 0.62, -0.25), (sx * (HW - 0.06), H - 0.05, -0.25), 0.025, pm["black"]))
        objs.append(box("yskirt", (sx * (HW + 0.005), 0.5, -0.4), (0.01, 0.16, 1.2), yel))
    # handlebar + front fork + headlamp + seats
    objs.append(beam("fork", (0, 0.35, HL - 0.15), (0, 1.15, HL - 0.42), 0.035, pm["black"]))
    objs.append(beam("hbar", (0.30, 1.22, HL - 0.62), (-0.30, 1.22, HL - 0.62), 0.02, pm["chrome"]))
    objs.append(beam("hstem", (0, 1.05, HL - 0.5), (0, 1.22, HL - 0.62), 0.025, pm["black"]))
    objs.append(beam("hl", (0, 0.88, HL - 0.02), (0, 0.88, HL + 0.04), 0.09, pm["head"], 16))
    objs.append(box("mudg", (0, 0.66, HL - 0.15), (0.2, 0.05, 0.45), grn, 0.02))
    objs.append(box("dseat", (0, 0.86, HL - 1.05), (0.55, 0.12, 0.42), pm["seat"], 0.04))
    objs.append(box("pseat", (0, 0.80, -HL + 0.55), (HW * 2 - 0.15, 0.14, 0.5), pm["seat"], 0.04))
    objs.append(box("pback", (0, 1.15, -HL + 0.28), (HW * 2 - 0.15, 0.6, 0.1), pm["seat"], 0.04))
    for sx in (1, -1): objs.append(box("tl", (sx * (HW - 0.12), 0.55, -HL - 0.01), (0.12, 0.1, 0.03), pm["tail"]))
    plates(objs, pm, HL + 0.05, -HL - 0.02, 0.5, True)
    SEATS[name] = dict(x=0.0, y=0.92, z=round(HL - 1.05, 3), pose="bike")
    return objs, glass


def boat(name, HW, HL, H, wheels, paint):
    pm = P(); objs = []; glass = []
    bm = bmesh.new()
    # V-hull from stations: (z, half-width at deck, deck y, keel y, chine)
    st = [(HL, 0.02, 1.05, 0.75), (HL - 0.6, 0.65, 1.0, 0.25), (HL - 1.6, 1.05, 0.95, 0.05), (0.0, 1.13, 0.92, 0.0),
          (-HL + 0.5, 1.12, 0.9, 0.02), (-HL, 1.05, 0.9, 0.1)]
    rings = []
    for z, hw, dy, ky in st:
        pts = [(-hw, dy), (-hw * 0.88, (dy + ky) * 0.5), (-hw * 0.35, ky + 0.06), (0, ky), (hw * 0.35, ky + 0.06), (hw * 0.88, (dy + ky) * 0.5), (hw, dy)]
        rings.append([bm.verts.new(G(x, y, z)) for x, y in pts])
    for a, b in zip(rings[:-1], rings[1:]):
        for i in range(len(a) - 1):
            bm.faces.new((a[i], a[i + 1], b[i + 1], b[i]))
    bm.faces.new(list(reversed(rings[-1])))
    deck = [r[0] for r in rings] + [r[-1] for r in reversed(rings)]
    bm.faces.new(deck)
    bmesh.ops.recalc_face_normals(bm, faces=bm.faces)
    hull = obj_from_bm("hull", bm, pm["white"]); bevel(hull, 0.03, 2, 40); smooth(hull, 50); objs.append(hull)
    objs.append(box("stripe", (0, 0.82, 0), (2.29, 0.08, HL * 1.6), pm["blue"]))
    objs.append(box("console", (0, 1.25, 0.2), (0.9, 0.6, 0.7), pm["white"], 0.06))
    gp = [(0.55, 1.55), (0.35, 1.9), (0.3, 1.9), (0.48, 1.55)]
    glass.append(prism("ws", gp, 0.5, 0.42, pm["glass"]))
    sw = torus("steer", (-0.25, 1.62, 0.3), 0.16, 0.02, pm["black"], "z", 16, 6)
    sw.rotation_euler = (math.radians(90 - 50), 0, 0); objs.append(sw)
    objs.append(box("seat", (-0.25, 1.05, -0.5), (0.5, 0.18, 0.5), pm["seat"], 0.05))
    objs.append(box("seatb", (-0.25, 1.35, -0.75), (0.5, 0.5, 0.12), pm["seat"], 0.05))
    objs.append(box("bench", (0, 1.0, -HL + 0.6), (1.9, 0.18, 0.5), pm["seat"], 0.05))
    objs.append(box("motor", (0, 1.2, -HL - 0.2), (0.4, 0.6, 0.4), pm["black"], 0.08))
    objs.append(box("motorleg", (0, 0.6, -HL - 0.25), (0.12, 0.8, 0.18), pm["black"], 0.03))
    for sx in (1, -1):
        objs.append(beam("rail", (sx * 0.95, 1.2, HL - 1.0), (sx * 1.05, 1.2, -HL + 0.3), 0.02, pm["chrome"]))
    SEATS[name] = dict(x=-0.25, y=1.11, z=-0.5, pose="car")
    return objs, glass


def tank(name, HW, HL, H, wheels, paint):
    pm = P(); objs = []; glass = []
    ol = pm["olive"]; dk = mat("olivedk", (0.17, 0.20, 0.11), 0.85)
    hull = [(HL, 0.9), (HL - 0.9, 1.65), (-HL + 0.3, 1.65), (-HL, 1.35), (-HL, 0.7), (HL - 0.6, 0.55)]
    h = prism("hull", hull, HW - 0.55, HW - 0.55, ol); bevel(h, 0.06, 2); objs.append(h)
    objs.append(box("skirtL", (HW - 0.32, 1.25, 0), (0.62, 0.12, HL * 2 - 0.4), dk, 0.03))
    objs.append(box("skirtR", (-HW + 0.32, 1.25, 0), (0.62, 0.12, HL * 2 - 0.4), dk, 0.03))
    for sx in (1, -1):
        x = sx * (HW - 0.32)
        tr = [(HL - 0.2, 0.25), (HL, 0.75), (HL - 0.4, 1.12), (-HL + 0.4, 1.12), (-HL, 0.75), (-HL + 0.2, 0.25), (HL - 0.2, 0.06), (-HL + 0.2, 0.06)]
        tr = [(HL - 0.15, 0.55), (HL - 0.5, 1.1), (-HL + 0.5, 1.1), (-HL + 0.15, 0.55), (-HL + 0.6, 0.02), (HL - 0.6, 0.02)]
        t = prism("track", tr, 0.3, 0.3, pm["tyre"]); t.location = G(x, 0, 0); bevel(t, 0.05, 2); objs.append(t)
        for k in range(6):
            z = -HL + 0.8 + k * (2 * HL - 1.6) / 5
            objs.append(cylx("roadw", (x, 0.42, z), 0.38, 0.5, dk, 18))
        objs.append(cylx("sprk", (x, 0.6, HL - 0.45), 0.32, 0.52, pm["steel"], 14))
        for k in range(int(HL * 2 / 0.18)):
            z = -HL + 0.6 + k * 0.18
            if z > HL - 0.6: break
            objs.append(box("shoe", (x, 0.02, z), (0.62, 0.05, 0.12), pm["trim"]))
    tur = [(1.1, 1.65), (0.7, 2.45), (-1.3, 2.45), (-1.7, 2.15), (-1.7, 1.65)]
    t = prism("turret", tur, 1.05, 0.85, ol, taper_from=1.66); bevel(t, 0.06, 2); objs.append(t)
    objs.append(beam("gun", (0, 2.1, 0.9), (0, 2.12, HL + 1.6), 0.09, dk, 14))
    objs.append(beam("mantlet", (0, 2.1, 0.7), (0, 2.1, 1.2), 0.22, dk, 14))
    objs.append(beam("muzzle", (0, 2.12, HL + 1.45), (0, 2.12, HL + 1.75), 0.13, dk, 14))
    objs.append(beam("cupola", (0.4, 2.45, -0.6), (0.4, 2.62, -0.6), 0.32, dk, 16))
    objs.append(beam("hatch", (0.4, 2.62, -0.6), (0.4, 2.66, -0.6), 0.28, ol, 16))
    objs.append(beam("mg", (-0.5, 2.6, -0.4), (-0.5, 2.62, 0.5), 0.03, pm["black"]))
    for k in range(3):
        objs.append(box("ammo", (-HW + 0.75 - 0, 1.75, -1.3 + k * 0.4), (0.3, 0.2, 0.3), pm["khaki"], 0.02))
    objs.append(box("flag", (0.85, 3.0, -1.5), (0.02, 0.35, 0.5), pm["orange"]))
    objs.append(beam("ant", (0.85, 2.45, -1.5), (0.85, 3.2, -1.5), 0.01, pm["black"]))
    SEATS[name] = dict(x=0.4, y=1.95, z=-0.6, pose="hatch")
    return objs, glass


def armored(name, HW, HL, H, wheels, paint):
    objs, glass = car(name, HW, HL, H, wheels, paint, style="suv", belt=1.30)
    pm = P()
    for sx in (1, -1):                       # armour slats / bolts / grab rails
        for k in range(5):
            objs.append(box("slat", (sx * (HW + 0.02), 0.95, -HL + 0.6 + k * 0.95), (0.04, 0.5, 0.7), mat("armdk", (0.34, 0.31, 0.18), 0.85), 0.02))
        objs.append(beam("grab", (sx * (HW + 0.05), 1.55, -1.5), (sx * (HW + 0.05), 1.55, 1.0), 0.02, pm["black"]))
    objs.append(box("ram", (0, 0.7, HL + 0.18), (HW * 2 + 0.1, 0.5, 0.18), pm["black"], 0.04))
    objs.append(beam("turretring", (0, H - 0.02, -0.4), (0, H + 0.12, -0.4), 0.45, pm["black"], 18))
    objs.append(beam("hmg", (0, H + 0.3, -0.4), (0, H + 0.32, 0.8), 0.04, pm["black"]))
    objs.append(box("shield", (0, H + 0.35, -0.1), (0.8, 0.4, 0.05), mat("armdk", (0.34, 0.31, 0.18), 0.85), 0.02))
    return objs, glass


def cycle(name, HW, HL, H, wheels, paint):
    pm = P(); objs = []
    zr, zf, r = wheels[1][2], wheels[0][2], wheels[0][3]
    yb = r
    bb = (0, 0.36, 0.0)              # bottom bracket
    seat = (0, 0.92, -0.18); head = (0, 0.92, zf - 0.17); headlo = (0, 0.70, zf - 0.12)
    tube = 0.022
    for a, b in ((bb, seat), (seat, head), (bb, headlo), (headlo, head)):
        objs.append(beam("tube", a, b, tube, paint))
    for sx in (1, -1):
        objs.append(beam("chain", (sx * 0.05, yb, zr), bb, 0.014, paint))
        objs.append(beam("seatst", (sx * 0.05, yb, zr), seat, 0.014, paint))
        objs.append(beam("forkl", (sx * 0.05, yb, zf), headlo, 0.018, pm["chrome"]))
    objs.append(beam("stem", head, (0, 1.02, zf - 0.22), 0.02, pm["chrome"]))
    objs.append(beam("bar", (0.28, 1.04, zf - 0.27), (-0.28, 1.04, zf - 0.27), 0.016, pm["chrome"]))
    for sx in (1, -1): objs.append(beam("grip", (sx * 0.22, 1.04, zf - 0.27), (sx * 0.3, 1.04, zf - 0.27), 0.024, pm["black"]))
    objs.append(beam("post", seat, (0, 1.0, -0.21), 0.016, pm["chrome"]))
    objs.append(box("saddle", (0, 1.02, -0.2), (0.15, 0.06, 0.26), pm["black"], 0.03))
    objs.append(cylx("crank", bb, 0.1, 0.04, pm["steel"], 16))
    for sx in (1, -1):
        objs.append(beam("arm", (sx * 0.07, 0.36, 0), (sx * 0.08, 0.2, 0.08), 0.012, pm["steel"]))
        objs.append(box("pedal", (sx * 0.12, 0.2, 0.08), (0.08, 0.02, 0.06), pm["black"]))
    objs.append(box("carrier", (0, 0.78, zr + 0.05), (0.14, 0.02, 0.32), pm["steel"]))
    objs.append(box("bell", (0.18, 1.06, zf - 0.27), (0.04, 0.03, 0.04), pm["chrome"], 0.01))
    SEATS[name] = dict(x=0.0, y=1.0, z=-0.2, pose="cycle")
    return objs, []


def moto(name, HW, HL, H, wheels, paint):
    """Bullet-style Indian motorcycle: teardrop tank, single seat, round headlamp, chrome exhaust, engine block."""
    pm = P(); objs = []
    zf, zr, r = wheels[0][2], wheels[1][2], wheels[0][3]
    yb = r
    head = (0, 0.95, zf - 0.28)
    objs.append(beam("frame1", (0, 0.42, -0.05), head, 0.03, pm["black"]))
    objs.append(beam("frame2", (0, 0.80, -0.35), head, 0.03, pm["black"]))
    objs.append(beam("frame3", (0, 0.42, -0.05), (0, 0.80, -0.35), 0.03, pm["black"]))
    for sx in (1, -1):
        objs.append(beam("fork", (sx * 0.07, yb, zf), (sx * 0.07, 0.98, zf - 0.30), 0.024, pm["chrome"]))
        objs.append(beam("swing", (sx * 0.08, yb, zr), (sx * 0.06, 0.45, -0.15), 0.022, pm["black"]))
        objs.append(beam("shock", (sx * 0.09, yb + 0.05, zr + 0.05), (sx * 0.09, 0.80, -0.45), 0.02, pm["chrome"]))
    bpy.ops.mesh.primitive_uv_sphere_add(segments=16, ring_count=10, radius=1, location=G(0, 0.92, 0.22))
    t = bpy.context.object; t.scale = (0.15, 0.30, 0.12); t.name = "tank"
    bpy.ops.object.transform_apply(location=False, scale=True); t.data.materials.append(paint); smooth(t, 80); objs.append(t)
    objs.append(box("tankstripe", (0, 1.035, 0.22), (0.035, 0.02, 0.5), pm["chrome"], 0.008))
    objs.append(box("seat", (0, 0.92, -0.32), (0.26, 0.09, 0.55), pm["black"], 0.04))
    objs.append(box("engine", (0, 0.50, 0.08), (0.26, 0.30, 0.42), pm["steel"], 0.04))
    for k in range(5):
        objs.append(box("fin", (0, 0.68 + k * 0.035, 0.20), (0.30, 0.012, 0.22), pm["steel"]))
    objs.append(beam("exh", (-0.14, 0.40, 0.18), (-0.16, 0.35, -0.85), 0.04, pm["chrome"], 12))
    objs.append(beam("exhs", (-0.16, 0.35, -0.55), (-0.17, 0.37, -0.95), 0.055, pm["chrome"], 12))
    objs.append(beam("hl", (0, 0.98, zf - 0.20), (0, 0.98, zf - 0.08), 0.10, pm["chrome"], 16))
    objs.append(beam("hlg", (0, 0.98, zf - 0.08), (0, 0.98, zf - 0.07), 0.085, pm["head"], 16))
    objs.append(beam("bar", (0.36, 1.10, zf - 0.40), (-0.36, 1.10, zf - 0.40), 0.018, pm["chrome"]))
    objs.append(beam("bstem", (0, 1.0, zf - 0.32), (0, 1.10, zf - 0.40), 0.022, pm["chrome"]))
    for sx in (1, -1):
        objs.append(beam("grip", (sx * 0.28, 1.10, zf - 0.40), (sx * 0.37, 1.10, zf - 0.40), 0.026, pm["black"]))
        objs.append(beam("mir", (sx * 0.25, 1.10, zf - 0.40), (sx * 0.30, 1.30, zf - 0.42), 0.008, pm["chrome"]))
        objs.append(beam("mirh", (sx * 0.30, 1.30, zf - 0.42), (sx * 0.30, 1.30, zf - 0.40), 0.045, pm["chrome"], 12))
        objs.append(box("peg", (sx * 0.2, 0.36, -0.05), (0.12, 0.025, 0.04), pm["black"]))
    objs.append(box("fmud", (0, yb + r + 0.05, zf), (0.14, 0.03, 0.55), paint, 0.02))
    objs.append(box("rmud", (0, yb + r + 0.05, zr - 0.05), (0.18, 0.03, 0.6), paint, 0.02))
    objs.append(box("tl", (0, 0.85, zr - 0.30), (0.1, 0.06, 0.04), pm["tail"], 0.01))
    objs.append(box("plate", (0, 0.72, zr - 0.33), (0.2, 0.1, 0.01), pm["plate"]))
    SEATS[name] = dict(x=0.0, y=0.96, z=-0.30, pose="bike")
    return objs, []


# ------------------------------------------------------------------------------------------------ wheels
def wheel_car():
    pm = P(); objs = []
    r, w = 0.41, 0.30
    t = torus("tyre", (0, 0, 0), r - 0.085, 0.085, pm["tyre"], "x", 36, 10)
    t.scale = (w / 0.17, 1, 1); bpy.ops.object.select_all(action="DESELECT"); t.select_set(True)
    bpy.context.view_layer.objects.active = t; bpy.ops.object.transform_apply(scale=True); smooth(t, 50); objs.append(t)
    for k in range(18):                       # tread blocks
        a = k / 18 * 2 * math.pi
        y, z = math.cos(a) * (r - 0.01), math.sin(a) * (r - 0.01)
        b = box("tread", (0, y, z), (w * 0.85, 0.04, 0.07), pm["tyre"])
        b.rotation_euler = (a, 0, 0); objs.append(b)
    # rim face modelled on -X: the renderer mirrors wheels on the +X side so the face always points outward
    objs.append(cylx("rimface", (-0.06, 0, 0), 0.25, 0.04, pm["steel"], 24))
    objs.append(cylx("hub", (-0.09, 0, 0), 0.07, 0.04, pm["chrome"], 12))
    for k in range(6):
        a = k / 6 * 2 * math.pi
        objs.append(beam("spoke", (-0.09, math.cos(a) * 0.06, math.sin(a) * 0.06), (-0.08, math.cos(a) * 0.24, math.sin(a) * 0.24), 0.022, pm["steel"], 6))
    objs.append(cylx("barrel", (0, 0, 0), 0.24, 0.22, pm["trim"], 24))
    return objs


def wheel_cycle():
    pm = P(); objs = []
    objs.append(torus("tyre", (0, 0, 0), 0.94, 0.06, pm["tyre"], "x", 40, 8))
    objs.append(torus("rim", (0, 0, 0), 0.86, 0.035, pm["chrome"], "x", 40, 6))
    objs.append(cylx("hub", (0, 0, 0), 0.07, 0.3, pm["chrome"], 12))
    for k in range(16):
        a = k / 16 * 2 * math.pi; sx = 0.12 if k % 2 else -0.12
        objs.append(beam("spoke", (sx, 0, 0), (0, math.cos(a) * 0.86, math.sin(a) * 0.86), 0.008, pm["steel"], 4))
    return objs


# ------------------------------------------------------------------------------------------------ catalogue
# (name, builder, HW, HL, H, wheels(x,y,z,r) from VehicleTypes.WHEELS, paint)
def W(*l): return [tuple(x) for x in l]
CAT = [
    ("jeep", jeep, 1.10, 1.83, 1.88, W((-0.82, 0.41, 1.10, 0.41), (0.82, 0.41, 1.10, 0.41), (-0.82, 0.41, -1.05, 0.41), (0.82, 0.41, -1.05, 0.41)), ("olive2", (0.24, 0.30, 0.16))),
    ("pickup", pickup, 1.12, 2.05, 1.80, W((-0.86, 0.41, 1.25, 0.41), (0.86, 0.41, 1.25, 0.41), (-0.86, 0.41, -1.20, 0.41), (0.86, 0.41, -1.20, 0.41)), ("pkblue", (0.10, 0.30, 0.62))),
    ("sedan", lambda *a: car(*a, style="sedan"), 0.98, 2.22, 1.55, W((-0.553, 0.358, 1.195, 0.358), (0.553, 0.358, 1.195, 0.358), (-0.553, 0.358, -1.108, 0.358), (0.553, 0.358, -1.108, 0.358)), ("silver", (0.62, 0.63, 0.66))),
    ("sports", lambda *a: car(*a, style="sports", belt=0.90), 0.98, 2.12, 1.35, W((-0.638, 0.368, 1.245, 0.368), (0.638, 0.368, 1.245, 0.368), (-0.638, 0.368, -1.171, 0.368), (0.638, 0.368, -1.171, 0.368)), ("racered", (0.78, 0.05, 0.04))),
    ("taxi", lambda n, hw, hl, h, w, p: car(n, hw, hl, h, w, p, roofm=P()["yellow"], style="sedan", livery=taxi_livery, plate_yellow=True), 0.98, 2.15, 1.80, W((-0.585, 0.36, 1.227, 0.36), (0.585, 0.36, 1.227, 0.36), (-0.585, 0.36, -1.149, 0.36), (0.585, 0.36, -1.149, 0.36)), ("taxiblack", (0.04, 0.04, 0.045))),
    ("truck", truck, 1.25, 3.60, 3.10, W((-0.75, 0.564, 2.293, 0.564), (0.75, 0.564, 2.293, 0.564), (-0.75, 0.564, -1.296, 0.564), (0.75, 0.564, -1.296, 0.564)), ("truckred", (0.70, 0.10, 0.06))),
    ("bus", bus, 1.30, 5.50, 3.20, W((-1.121, 0.314, 3.835, 0.314), (1.122, 0.314, 3.835, 0.314), (-1.045, 0.314, -3.832, 0.314), (1.05, 0.314, -3.832, 0.314)), ("buscream", (0.93, 0.88, 0.72))),
    ("tempo", tempo, 0.71, 1.75, 1.78, W((0.0, 0.32, 1.05, 0.32), (-0.62, 0.32, -0.95, 0.32), (0.62, 0.32, -0.95, 0.32)), ("autogreen", (0.05, 0.40, 0.16))),
    ("tank", tank, 1.90, 4.30, 2.60, [], ("olive", (0.26, 0.31, 0.16))),
    ("boat", boat, 1.15, 2.80, 1.90, [], ("white", (0.92, 0.92, 0.90))),
    ("cycle", cycle, 0.30, 0.92, 1.00, W((0.0, 0.302, 0.623, 0.302), (0.0, 0.302, -0.623, 0.302)), ("cycleblk", (0.05, 0.05, 0.06))),
    ("moto", moto, 0.40, 1.04, 1.16, W((0.0, 0.33, 0.74, 0.33), (0.0, 0.33, -0.70, 0.33)), ("bulletmaroon", (0.35, 0.03, 0.05))),
    ("armored", armored, 1.22, 2.70, 2.00, W((-0.869, 0.439, 1.70, 0.439), (0.869, 0.439, 1.70, 0.439), (-0.869, 0.439, -1.354, 0.439), (0.869, 0.439, -1.354, 0.439)), ("armour", (0.46, 0.42, 0.26))),
    ("police", lambda n, hw, hl, h, w, p: car(n, hw, hl, h, w, p, style="suv", livery=police_livery, belt=0.95), 1.00, 2.35, 1.75, W((-0.60, 0.404, 1.228, 0.404), (0.60, 0.404, 1.228, 0.404), (-0.60, 0.404, -1.228, 0.404), (0.60, 0.404, -1.228, 0.404)), ("policewhite", (0.90, 0.90, 0.92))),
    ("ambulance", lambda n, hw, hl, h, w, p: car(n, hw, hl, h, w, p, style="van", livery=amb_livery, belt=1.05), 1.10, 2.70, 2.60, W((-0.66, 0.433, 1.72, 0.433), (0.66, 0.433, 1.72, 0.433), (-0.66, 0.433, -1.47, 0.433), (0.66, 0.433, -1.47, 0.433)), ("ambwhite", (0.93, 0.93, 0.93))),
]


def render_qa(objs, glass, path, H, HL):
    sc = bpy.context.scene
    for o in glass:
        o.data.materials[0] = mat("qaglass", (0.2, 0.3, 0.36), 0.05, 0.0, 0.35)
    bpy.ops.object.light_add(type="SUN", rotation=(math.radians(50), 0, math.radians(35))); bpy.context.object.data.energy = 4
    d = max(4.5, HL * 2.4)
    bpy.ops.object.camera_add(location=G(d * 0.75, H * 1.4 + 1.0, d * 0.8)); cam = bpy.context.object
    cam.rotation_euler = (G(0, H * 0.45, 0) - cam.location).to_track_quat("-Z", "Y").to_euler(); sc.camera = cam
    sc.world = bpy.data.worlds.new("w"); sc.world.color = (0.55, 0.6, 0.66)
    sc.render.engine = "CYCLES"; sc.cycles.samples = 16; sc.render.resolution_x = 480; sc.render.resolution_y = 320
    sc.render.filepath = path; bpy.ops.render.render(write_still=True)


def main():
    meta = {}
    for name, fn, HW, HL, H, wheels, (pn, pc) in CAT:
        if ONLY and name not in ONLY and not (ONLY & {"all"}): continue
        clear(); MATS.clear()
        paint = mat(pn, pc, 0.25, 0.35)
        try:
            objs, glass = fn("veh_" + name, HW, HL, H, wheels, paint)
        except Exception as ex:
            import traceback; traceback.print_exc(); print("FAILED", name, ex); continue
        bpy.context.view_layer.update()
        nb = export(os.path.join(OUT, "veh_%s.gxm" % name), objs, H)
        ng = export(os.path.join(OUT, "veh_%s_glass.gxm" % name), glass, H) if glass else 0
        print("VEH", name, nb, "tris body", ng, "glass")
        meta[name] = SEATS.get("veh_" + name, {})
        if os.environ.get("VEH_QA"):
            render_qa(objs, glass, os.path.join(OUT, "qa_%s.png" % name), H, HL)
    if not ONLY or "wheels" in ONLY or "all" in ONLY:
        clear(); MATS.clear(); print("WHEEL", export(os.path.join(OUT, "veh_wheel.gxm"), wheel_car(), 0.82))
        clear(); MATS.clear(); print("CWHEEL", export(os.path.join(OUT, "veh_cwheel.gxm"), wheel_cycle(), 2.0))
    with open(os.path.join(OUT, "veh_seats.json"), "w") as f: json.dump(meta, f, indent=1)
    print("SEATS", json.dumps(meta))
    print("VEHDONE")


main()
