# v11 - GX gem currency (Bharat Battle Royale by GX Studio)
# usage: blender -b --python gen_gems.py -- OUTDIR
# Writes: gem_<tier>.png (256 px transparent Cycles icons, tiers bronze/silver/gold/diamond), gem_stack.png,
#         gem_pickup_<tier>.gxm (in-world pickup, GXM static, ~600 tris).
import bpy, bmesh, math, os, struct, sys
from mathutils import Vector, Matrix

argv = sys.argv[sys.argv.index("--") + 1:] if "--" in sys.argv else ["."]
OUT = argv[0]; os.makedirs(OUT, exist_ok=True)
TIERS = {
    "bronze": dict(col=(0.78, 0.30, 0.07), txt=(1.0, 0.80, 0.52)),
    "silver": dict(col=(0.55, 0.62, 0.74), txt=(0.95, 0.97, 1.0)),
    "gold": dict(col=(0.95, 0.58, 0.03), txt=(1.0, 0.92, 0.62)),
    "diamond": dict(col=(0.20, 0.72, 1.00), txt=(0.92, 1.0, 1.0)),
}


def clear():
    for o in list(bpy.data.objects): bpy.data.objects.remove(o)
    for m in list(bpy.data.meshes): bpy.data.meshes.remove(m)
    for m in list(bpy.data.materials): bpy.data.materials.remove(m)


def brilliant(name, R=1.0, n=8):
    """round brilliant-ish cut: table (n-gon), star + kite crown facets, girdle band, pavilion to a culet."""
    bm = bmesh.new()
    t_r, t_z = R * 0.56, 0.42 * R        # table
    c_r, c_z = R * 0.86, 0.26 * R        # crown break (mid crown ring, offset half a step)
    g_r, g_z0, g_z1 = R, 0.10 * R, 0.02 * R
    p_z = -0.86 * R                      # culet
    table = [bm.verts.new((t_r * math.cos(2 * math.pi * i / n), t_r * math.sin(2 * math.pi * i / n), t_z)) for i in range(n)]
    crown = [bm.verts.new((c_r * math.cos(2 * math.pi * (i + 0.5) / n), c_r * math.sin(2 * math.pi * (i + 0.5) / n), c_z)) for i in range(n)]
    g0 = [bm.verts.new((g_r * math.cos(2 * math.pi * i / (2 * n)), g_r * math.sin(2 * math.pi * i / (2 * n)), g_z0)) for i in range(2 * n)]
    g1 = [bm.verts.new((g_r * math.cos(2 * math.pi * i / (2 * n)), g_r * math.sin(2 * math.pi * i / (2 * n)), g_z1)) for i in range(2 * n)]
    pav = [bm.verts.new((0.45 * R * math.cos(2 * math.pi * (i + 0.5) / n), 0.45 * R * math.sin(2 * math.pi * (i + 0.5) / n), p_z * 0.55)) for i in range(n)]
    cul = bm.verts.new((0, 0, p_z))
    bm.faces.new(table)
    for i in range(n):
        j = (i + 1) % n
        bm.faces.new((table[i], crown[i], table[j]))                       # star facets
        bm.faces.new((table[i], g0[2 * i], crown[i]))                      # kite halves
        bm.faces.new((crown[i], g0[2 * i], g0[2 * i + 1]))
        bm.faces.new((crown[i], g0[2 * i + 1], g0[(2 * i + 2) % (2 * n)]))
        bm.faces.new((crown[i], g0[(2 * i + 2) % (2 * n)], table[j]))
    for i in range(2 * n):
        j = (i + 1) % (2 * n)
        bm.faces.new((g0[i], g1[i], g1[j], g0[j]))
    for i in range(n):
        j = (i + 1) % n
        bm.faces.new((g1[2 * i], pav[i], g1[2 * i + 1]))
        bm.faces.new((g1[2 * i + 1], pav[i], g1[(2 * i + 2) % (2 * n)]))
        bm.faces.new((g1[2 * i], pav[(i - 1) % n], pav[i]))
        bm.faces.new((pav[(i - 1) % n], cul, pav[i]))
    bmesh.ops.recalc_face_normals(bm, faces=bm.faces)
    me = bpy.data.meshes.new(name); bm.to_mesh(me); bm.free()
    ob = bpy.data.objects.new(name, me); bpy.context.scene.collection.objects.link(ob)
    return ob, t_z, t_r


def gx_text(name, z, size):
    cu = bpy.data.curves.new(name, "FONT"); cu.body = "GX"; cu.align_x = "CENTER"; cu.align_y = "CENTER"
    cu.size = size; cu.extrude = size * 0.06; cu.bevel_depth = size * 0.012; cu.bevel_resolution = 1
    ob = bpy.data.objects.new(name, cu); bpy.context.scene.collection.objects.link(ob)
    ob.location = (0, 0, z + size * 0.06); ob.data.space_character = 1.05
    bpy.context.view_layer.objects.active = ob; ob.select_set(True)
    bpy.ops.object.convert(target="MESH"); ob.select_set(False)
    return ob


def mat_glass(col):
    m = bpy.data.materials.new("glass"); m.use_nodes = True; nt = m.node_tree
    b = nt.nodes["Principled BSDF"]
    b.inputs["Base Color"].default_value = (*col, 1)
    b.inputs["Transmission Weight"].default_value = 0.3
    b.inputs["Roughness"].default_value = 0.02
    b.inputs["IOR"].default_value = 2.1
    b.inputs["Emission Color"].default_value = (*col, 1); b.inputs["Emission Strength"].default_value = 0.12
    b.inputs["Specular IOR Level"].default_value = 0.55
    return m


def mat_metal(col):
    m = bpy.data.materials.new("metal"); m.use_nodes = True; b = m.node_tree.nodes["Principled BSDF"]
    b.inputs["Base Color"].default_value = (*col, 1); b.inputs["Metallic"].default_value = 1.0; b.inputs["Roughness"].default_value = 0.18
    b.inputs["Emission Color"].default_value = (*col, 1); b.inputs["Emission Strength"].default_value = 0.25
    return m


def export_gxm(objs_cols, path):
    dg = bpy.context.evaluated_depsgraph_get(); buf = []; ntri = 0
    for ob, col, flat in objs_cols:
        oe = ob.evaluated_get(dg); me = oe.to_mesh(); me.calc_loop_triangles(); mw = ob.matrix_world
        nm = mw.to_3x3().inverted().transposed()
        for lt in me.loop_triangles:
            n = (nm @ lt.normal).normalized()
            # facet sparkle: brighten facets that face up / toward the typical camera
            k = 0.78 + 0.32 * max(0.0, n.z) + 0.12 * max(0.0, -n.y)
            c = [min(1.0, ch * k) for ch in col]
            for vi in lt.vertices:
                p = mw @ me.vertices[vi].co
                buf += [p.x, p.z, -p.y, n.x, n.z, -n.y, c[0], c[1], c[2], 0.5, 0.5]
            ntri += 1
        oe.to_mesh_clear()
    with open(path, "wb") as f:
        f.write(struct.pack("<II", 0x4D585453, ntri * 3)); f.write(struct.pack("<%df" % len(buf), *buf))
    return ntri


def setup_render(sc):
    sc.render.engine = "CYCLES"; sc.cycles.samples = 64; sc.cycles.device = "CPU"
    sc.render.film_transparent = True
    sc.render.resolution_x = 256; sc.render.resolution_y = 256
    sc.view_settings.view_transform = "AgX"; sc.view_settings.look = "AgX - Punchy"
    w = bpy.data.worlds.new("w"); sc.world = w; w.use_nodes = True
    bg = w.node_tree.nodes["Background"]; bg.inputs["Color"].default_value = (0.9, 0.95, 1.0, 1); bg.inputs["Strength"].default_value = 0.22
    cam = bpy.data.cameras.new("cam"); co = bpy.data.objects.new("cam", cam); sc.collection.objects.link(co); sc.camera = co
    cam.type = "ORTHO"; cam.ortho_scale = 2.55
    co.location = (0, -3.6, 2.9); co.rotation_euler = (math.radians(51), 0, 0)
    for i, (rot, en) in enumerate((((50, 0, 30), 2.2), ((60, 0, -140), 1.0), ((-40, 0, 200), 0.6))):
        l = bpy.data.lights.new("sun%d" % i, "SUN"); l.energy = en; lo = bpy.data.objects.new("sun%d" % i, l)
        sc.collection.objects.link(lo); lo.rotation_euler = [math.radians(a) for a in rot]
    # a soft card behind for refraction sparkle (invisible to camera)
    pl = bpy.data.meshes.new("card"); bm = bmesh.new()
    bmesh.ops.create_grid(bm, x_segments=1, y_segments=1, size=4); bm.to_mesh(pl); bm.free()
    po = bpy.data.objects.new("card", pl); sc.collection.objects.link(po); po.location = (0, 1.6, 0); po.rotation_euler = (math.radians(90), 0, 0)
    em = bpy.data.materials.new("cardm"); em.use_nodes = True; e = em.node_tree.nodes["Principled BSDF"]
    e.inputs["Emission Color"].default_value = (1, 1, 1, 1); e.inputs["Emission Strength"].default_value = 0.5
    po.data.materials.append(em); po.visible_camera = False


for tier, spec in TIERS.items():
    clear()
    sc = bpy.context.scene
    gem, tz, tr = brilliant("gem")
    gem.rotation_euler = (0, 0, math.radians(22.5)); bpy.context.view_layer.update()
    txt = gx_text("gx", tz, tr * 0.95)
    # pickup GXM: upright gem standing on its culet, letters on the table (faces the player when spinning on Y)
    n = export_gxm([(gem, spec["col"], True), (txt, spec["txt"], True)], os.path.join(OUT, "gem_pickup_%s.gxm" % tier))
    print("gem", tier, "pickup tris", n, flush=True)
    gem.data.materials.append(mat_glass(spec["col"])); txt.data.materials.append(mat_metal(spec["txt"]))
    root = bpy.data.objects.new("root", None); sc.collection.objects.link(root)
    gem.parent = root; txt.parent = root; root.rotation_euler = (math.radians(8), 0, 0); root.location = (0, 0, 0.05)
    for p in gem.data.polygons: p.use_smooth = False
    setup_render(sc)
    sc.render.filepath = os.path.join(OUT, "gem_%s.png" % tier); bpy.ops.render.render(write_still=True)
    if tier == "diamond":
        # stack icon for gem packs: three gems
        for k, (dx, dz, s, t2) in enumerate(((-0.62, -0.25, 0.62, "gold"), (0.62, -0.25, 0.62, "silver"))):
            g2, _, _ = brilliant("g%d" % k); g2.scale = (s, s, s); g2.location = (dx, 0.4, dz); g2.rotation_euler = (0, 0, math.radians(10 + 20 * k))
            g2.data.materials.append(mat_glass(TIERS[t2]["col"]))
        gem.location = (0, -0.3, 0.12); txt.location.y = -0.3; txt.location.z += 0.12
        sc.camera.data.ortho_scale = 3.1
        sc.render.filepath = os.path.join(OUT, "gem_stack.png"); bpy.ops.render.render(write_still=True)
print("done")
