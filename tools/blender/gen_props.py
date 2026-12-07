# GX Studio - v10 Blender props: zipline tower (+ QA render)
# blender -b --python gen_props.py -- OUTDIR
# Exports static GXM (0x4D585453: pos3 nrm3 col3 uv2, Y-up, -Z forward) with per-vertex colours
# taken from material base colours + baked-in cavity/AO darkening (no texture needed at runtime).
import bpy, bmesh, math, os, struct, sys
from mathutils import Vector, Matrix

argv = sys.argv[sys.argv.index("--") + 1:] if "--" in sys.argv else []
OUT = argv[0] if argv else "/tmp/props"
os.makedirs(OUT, exist_ok=True)


def clear():
    bpy.ops.wm.read_factory_settings(use_empty=True)


def mat(name, rgb, rough=0.6, metal=0.0):
    m = bpy.data.materials.get(name)
    if m: return m
    m = bpy.data.materials.new(name); m.use_nodes = True
    b = m.node_tree.nodes["Principled BSDF"]
    b.inputs["Base Color"].default_value = (*rgb, 1); b.inputs["Roughness"].default_value = rough
    b.inputs["Metallic"].default_value = metal
    m["gx_col"] = rgb
    return m


def box(name, c, s, m, bevel=0.0, rot=None):
    bpy.ops.mesh.primitive_cube_add(size=1, location=c)
    o = bpy.context.object; o.name = name; o.scale = s
    if rot: o.rotation_euler = rot
    bpy.ops.object.transform_apply(location=False, rotation=True, scale=True)
    o.data.materials.append(m)
    if bevel > 0:
        md = o.modifiers.new("bv", "BEVEL"); md.width = bevel; md.segments = 1; md.limit_method = "ANGLE"
    return o


def beam(name, a, b, r, m, verts=6):
    a = Vector(a); b = Vector(b); d = b - a
    bpy.ops.mesh.primitive_cylinder_add(vertices=verts, radius=r, depth=d.length, location=(a + b) / 2)
    o = bpy.context.object; o.name = name
    o.rotation_euler = d.to_track_quat("Z", "Y").to_euler()
    bpy.ops.object.transform_apply(location=False, rotation=True, scale=True)
    o.data.materials.append(m)
    return o


def cyl(name, c, r, h, m, verts=16, rot=None):
    bpy.ops.mesh.primitive_cylinder_add(vertices=verts, radius=r, depth=h, location=c)
    o = bpy.context.object; o.name = name
    if rot: o.rotation_euler = rot
    bpy.ops.object.transform_apply(location=False, rotation=True, scale=True)
    o.data.materials.append(m)
    return o


def export_gxm(path, objs, ao_height=None):
    """Triangulate evaluated meshes -> GXM. Colour = material colour * cheap AO (height + cavity)."""
    dg = bpy.context.evaluated_depsgraph_get()
    buf = []; ntri = 0
    for o in objs:
        oe = o.evaluated_get(dg); me = oe.to_mesh(); me.calc_loop_triangles()
        mw = o.matrix_world; nm = mw.to_3x3().inverted().transposed()
        cols = [tuple(ms.material["gx_col"]) if ms.material and "gx_col" in ms.material else (0.6, 0.6, 0.6)
                for ms in o.material_slots] or [(0.6, 0.6, 0.6)]
        for lt in me.loop_triangles:
            c = cols[min(lt.material_index, len(cols) - 1)]
            fn = (nm @ lt.normal).normalized()
            for li, vi in zip(lt.loops, lt.vertices):
                p = mw @ me.vertices[vi].co
                n = (nm @ (me.loops[li].normal if lt.use_smooth else lt.normal)).normalized()
                ao = 1.0
                if ao_height: ao *= 0.62 + 0.38 * min(1.0, max(0.0, p.z / ao_height))   # ground occlusion
                ao *= 0.86 + 0.14 * max(0.0, fn.z)                                           # up-facing brighter
                buf += [p.x, p.z, -p.y, n.x, n.z, -n.y, c[0] * ao, c[1] * ao, c[2] * ao, 0.5, 0.5]
            ntri += 1
        oe.to_mesh_clear()
    with open(path, "wb") as f:
        f.write(struct.pack("<II", 0x4D585453, ntri * 3))
        f.write(struct.pack("<%df" % len(buf), *buf))
    print("EXPORT", path, ntri, "tris")
    return ntri


# ------------------------------------------------------------------------------------ zipline tower
def zip_tower():
    """19 m steel lattice tower, platform at 17 m with railing, ladder, cable pulley + GX sign.
    Local frame: base centre at origin, cable leaves towards +Y (Blender) == -Z in game == yaw 0 forward."""
    clear()
    steel = mat("steel", (0.30, 0.32, 0.34), 0.45, 0.8)
    rust = mat("rust", (0.46, 0.22, 0.12), 0.8)
    orange = mat("orange", (0.95, 0.45, 0.08), 0.5)
    white = mat("white", (0.92, 0.92, 0.90), 0.5)
    green = mat("green", (0.10, 0.50, 0.18), 0.5)
    wood = mat("wood", (0.42, 0.28, 0.16), 0.9)
    conc = mat("concrete", (0.58, 0.57, 0.54), 0.95)
    dark = mat("dark", (0.07, 0.07, 0.08), 0.4, 0.9)
    gold = mat("gold", (0.95, 0.72, 0.18), 0.3, 1.0)
    objs = []
    H = 17.0; B = 2.1; T = 1.05           # platform height (rider clears 2-storey houses), half base/top width
    legs = [(-1, -1), (1, -1), (1, 1), (-1, 1)]
    for i, (sx, sy) in enumerate(legs):
        objs.append(box("foot%d" % i, (sx * B, sy * B, 0.25), (0.7, 0.7, 0.5), conc, 0.05))
        objs.append(beam("leg%d" % i, (sx * B, sy * B, 0.4), (sx * T, sy * T, H + 1.2), 0.11, steel, 8))
    # horizontal rings + X bracing on every face (lattice)
    lv = [0.6 + (H - 0.6) * k / 6.0 for k in range(7)]
    def at(z, sx, sy):
        k = (z - 0.4) / (H + 0.8); w = B + (T - B) * k
        return (sx * w, sy * w, z)
    for j, z in enumerate(lv):
        for i in range(4):
            a = legs[i]; b = legs[(i + 1) % 4]
            objs.append(beam("ring%d_%d" % (j, i), at(z, *a), at(z, *b), 0.06, steel, 6))
            if j + 1 < len(lv):
                z2 = lv[j + 1]
                objs.append(beam("xa%d_%d" % (j, i), at(z, *a), at(z2, *b), 0.045, rust if (i + j) % 2 else steel, 5))
                objs.append(beam("xb%d_%d" % (j, i), at(z, *b), at(z2, *a), 0.045, steel, 5))
    # platform deck (wood planks on steel frame) + railing
    objs.append(box("deck", (0, 0.6, H + 0.06), (2 * T + 1.4, 2 * T + 2.6, 0.12), wood, 0.02))
    for k in range(9):
        objs.append(box("plank%d" % k, (0, -T - 0.6 + k * 0.5 + 0.6, H + 0.135), (2 * T + 1.3, 0.04, 0.02), dark))
    rx, ry0, ry1 = T + 0.68, -T - 0.7, T + 1.9
    for (a, b) in (((-rx, ry0), (rx, ry0)), ((-rx, ry0), (-rx, ry1)), ((rx, ry0), (rx, ry1))):
        for hh in (0.55, 1.05):
            objs.append(beam("rail", (a[0], a[1], H + hh), (b[0], b[1], H + hh), 0.035, orange, 6))
    for (x, y) in ((-rx, ry0), (rx, ry0), (-rx, ry1), (rx, ry1), (-rx, 0.6), (rx, 0.6)):
        objs.append(beam("post", (x, y, H), (x, y, H + 1.1), 0.04, orange, 6))
    # ladder on the back face
    for sx in (-0.28, 0.28):
        objs.append(beam("lad", (sx, -B - 0.25, 0.0), (sx, -T - 0.25, H + 1.0), 0.03, steel, 6))
    for k in range(int((H + 0.6) / 0.4)):
        z = 0.35 + k * 0.4; kk = z / (H + 1.0); y = -B - 0.25 + (B - T) * kk
        objs.append(beam("rung", (-0.28, y, z), (0.28, y, z), 0.022, steel, 5))
    # gantry arm with pulley wheel where the cable leaves (+Y)
    objs.append(beam("arm", (0, T, H + 1.2), (0, T + 2.3, H + 2.0), 0.09, steel, 8))
    objs.append(beam("armL", (-T, T, H + 1.2), (0, T + 2.3, H + 2.0), 0.06, steel, 6))
    objs.append(beam("armR", (T, T, H + 1.2), (0, T + 2.3, H + 2.0), 0.06, steel, 6))
    objs.append(cyl("pulley", (0, T + 2.3, H + 1.85), 0.32, 0.12, dark, 18, (0, math.radians(90), 0)))
    objs.append(cyl("hub", (0, T + 2.3, H + 1.85), 0.10, 0.2, gold, 10, (0, math.radians(90), 0)))
    # top cap / beacon
    objs.append(box("cap", (0, 0, H + 1.35), (2 * T + 0.2, 2 * T + 0.2, 0.18), steel, 0.03))
    objs.append(cyl("beacon", (0, 0, H + 1.75), 0.18, 0.5, orange, 12))
    # tricolour sign "ZIPLINE" board (saffron / white / green bands) on the front of the platform
    for k, m_ in enumerate((orange, white, green)):
        objs.append(box("sign%d" % k, (0, ry1 + 0.06, H - 0.45 - k * 0.32), (2.4, 0.06, 0.32), m_, 0.01))
    objs.append(cyl("chakra", (0, ry1 + 0.1, H - 0.77), 0.13, 0.02, mat("navy", (0.05, 0.1, 0.45)), 16,
                    (math.radians(90), 0, 0)))
    n = export_gxm(os.path.join(OUT, "zip_tower.gxm"), objs, ao_height=H)
    # QA render
    sc = bpy.context.scene
    bpy.ops.object.light_add(type="SUN", rotation=(math.radians(50), 0, math.radians(30))); bpy.context.object.data.energy = 4
    bpy.ops.object.camera_add(location=(21, -18, 12)); cam = bpy.context.object
    cam.rotation_euler = (Vector((0, 0, 9.5)) - cam.location).to_track_quat("-Z", "Y").to_euler(); sc.camera = cam
    sc.world = bpy.data.worlds.new("w"); sc.world.color = (0.55, 0.6, 0.66)
    sc.render.engine = "CYCLES"; sc.cycles.samples = 24; sc.render.resolution_x = 480; sc.render.resolution_y = 640
    sc.render.filepath = os.path.join(OUT, "zip_tower_qa.png"); bpy.ops.render.render(write_still=True)
    return n


if __name__ == "__main__":
    zip_tower()
    print("PROPSDONE")
