# GX Studio - v9 character factory (Blender 4.2 + MPFB 2.0.18, CC0 MakeHuman assets only)
# Builds realistic Indian soldier/commando humans, models extra gear (turban, beard, shemagh, beret,
# plate-carrier vest, pouches, hydration pack), curls fingers into a rifle grip, decimates to mobile
# budgets, packs one UV atlas, bakes diffuse+AO with Cycles and exports skinning data (LOD0 + LOD1).
#   blender -b --python gen_characters.py -- <out_dir> [char_id ...]
import bpy, bmesh, sys, os, math, json
import numpy as np
from mathutils import Vector, Matrix, Euler
from bl_ext.user_default.mpfb.services.humanservice import HumanService

argv = sys.argv[sys.argv.index("--") + 1:] if "--" in sys.argv else []
OUT = argv[0] if argv else "/workspaces/blender_dl/out"
ONLY = set(argv[1:])
os.makedirs(OUT, exist_ok=True)
ATLAS = 2048

M22 = ["Hips", "Spine", "Spine1", "Spine2", "Neck", "Head",
       "LeftShoulder", "LeftArm", "LeftForeArm", "LeftHand",
       "RightShoulder", "RightArm", "RightForeArm", "RightHand",
       "LeftUpLeg", "LeftLeg", "LeftFoot", "LeftToeBase",
       "RightUpLeg", "RightLeg", "RightFoot", "RightToeBase"]
M22 = ["mixamorig:" + n for n in M22]

WOODLAND = [(0.0, (0.022, 0.02, 0.014)), (0.34, (0.11, 0.065, 0.03)), (0.47, (0.045, 0.085, 0.025)), (0.64, (0.16, 0.17, 0.07))]
DESERT = [(0.0, (0.2, 0.13, 0.07)), (0.40, (0.36, 0.26, 0.15)), (0.58, (0.5, 0.4, 0.25)), (0.78, (0.27, 0.19, 0.1))]
URBAN_BLACK = [(0.0, (0.035, 0.035, 0.04)), (0.55, (0.06, 0.06, 0.07))]
OLIVE = [(0.0, (0.07, 0.085, 0.035)), (0.55, (0.085, 0.1, 0.045))]
KHAKI = [(0.0, (0.36, 0.26, 0.13)), (0.6, (0.4, 0.3, 0.16))]

CHARS = [
    dict(id="para_sf", gender=1.0, age=0.42, muscle=0.82, weight=0.55, height=0.62, prop=0.75,
         race=(0.50, 0.28, 0.22), skin="middleage_asian_male", tint=(0.82, 0.62, 0.47),
         suit="male_worksuit01", camo=WOODLAND, hair="short02", helmet=(0.06, 0.07, 0.035),
         boots="culturalibre_male_boots", boot_tint=(0.25, 0.2, 0.15), gloves=True,
         vest=(0.06, 0.07, 0.03), pack=True, extra=[]),
    dict(id="sikh_jawan", gender=1.0, age=0.5, muscle=0.75, weight=0.6, height=0.75, prop=0.7,
         race=(0.45, 0.42, 0.13), skin="young_asian_male", tint=(0.86, 0.66, 0.5),
         suit="male_worksuit01", camo=OLIVE, hair=None, helmet=None,
         boots="culturalibre_male_boots", boot_tint=(0.12, 0.1, 0.08), gloves=False,
         vest=(0.07, 0.08, 0.035), pack=False, extra=["turban", "beard"], turban=(0.08, 0.09, 0.04)),
    dict(id="black_cat", gender=1.0, age=0.38, muscle=0.9, weight=0.5, height=0.6, prop=0.8,
         race=(0.45, 0.20, 0.35), skin="middleage_asian_male", tint=(0.66, 0.48, 0.35),
         suit="male_worksuit01", camo=URBAN_BLACK, hair="short04", helmet=(0.05, 0.05, 0.055),
         boots="culturalibre_male_boots", boot_tint=(0.08, 0.08, 0.08), gloves=True,
         vest=(0.045, 0.045, 0.05), pack=True, extra=[]),
    dict(id="desert_cmdo", gender=1.0, age=0.47, muscle=0.7, weight=0.5, height=0.55, prop=0.7,
         race=(0.40, 0.35, 0.25), skin="middleage_asian_male", tint=(0.74, 0.54, 0.4),
         suit="male_worksuit01", camo=DESERT, hair="short02", helmet=(0.3, 0.23, 0.13),
         boots="culturalibre_male_boots", boot_tint=(0.55, 0.45, 0.32), gloves=True,
         vest=(0.3, 0.22, 0.12), pack=False, extra=["shemagh"], shemagh=(0.6, 0.5, 0.36)),
    dict(id="female_cmdo", gender=0.0, age=0.38, muscle=0.65, weight=0.45, height=0.6, prop=0.8,
         race=(0.45, 0.40, 0.15), skin="young_asian_female", tint=(0.84, 0.64, 0.5),
         suit="male_worksuit01", camo=WOODLAND, hair="ponytail01", helmet=None,
         boots="toigo_ankle_boots_female", boot_tint=(0.2, 0.17, 0.12), gloves=False,
         vest=(0.065, 0.075, 0.032), pack=False, extra=["beret"], beret=(0.36, 0.05, 0.07)),
    dict(id="crpf_jawan", gender=1.0, age=0.55, muscle=0.6, weight=0.62, height=0.55, prop=0.6,
         race=(0.42, 0.33, 0.25), skin="young_asian_male", tint=(0.75, 0.56, 0.42),
         suit="male_worksuit01", camo=KHAKI, hair="short04", helmet=None,
         boots="culturalibre_male_boots", boot_tint=(0.06, 0.05, 0.05), gloves=False,
         vest=None, pack=False, extra=["beret", "moustache"], beret=(0.06, 0.09, 0.22)),
]

# ------------------------------------------------------------------------------------------------ helpers
def clear_scene():
    for o in list(bpy.data.objects): bpy.data.objects.remove(o, do_unlink=True)
    for coll in (bpy.data.meshes, bpy.data.materials, bpy.data.images, bpy.data.armatures, bpy.data.node_groups):
        for d in list(coll):
            if d.users == 0: coll.remove(d)

def lum_node(nt, src):
    hs = nt.nodes.new("ShaderNodeHueSaturation"); hs.inputs["Saturation"].default_value = 0.0
    nt.links.new(src, hs.inputs["Color"]); return hs.outputs["Color"]

def base_color_link(mat):
    nt = mat.node_tree
    bsdf = [n for n in nt.nodes if n.type == "BSDF_PRINCIPLED"]
    if not bsdf: return None, None, None
    bsdf = bsdf[0]; inp = bsdf.inputs["Base Color"]
    src = inp.links[0].from_socket if inp.is_linked else None
    return nt, inp, src

def mix(nt, a, b, mode="MULTIPLY", fac=1.0):
    m = nt.nodes.new("ShaderNodeMixRGB"); m.blend_type = mode; m.inputs["Fac"].default_value = fac
    if isinstance(a, tuple): m.inputs["Color1"].default_value = a + (1,) if len(a) == 3 else a
    else: nt.links.new(a, m.inputs["Color1"])
    if isinstance(b, tuple): m.inputs["Color2"].default_value = b + (1,) if len(b) == 3 else b
    else: nt.links.new(b, m.inputs["Color2"])
    return m.outputs["Color"]

def camo_socket(nt, ramp, scale=4.5, seed=0.0):
    tc = nt.nodes.new("ShaderNodeTexCoord")
    mp = nt.nodes.new("ShaderNodeMapping"); mp.inputs["Location"].default_value = (seed, seed * 0.7, seed * 1.3)
    nt.links.new(tc.outputs["Object"], mp.inputs["Vector"])
    nz = nt.nodes.new("ShaderNodeTexNoise"); nz.inputs["Scale"].default_value = scale
    nz.inputs["Detail"].default_value = 3.0; nz.inputs["Roughness"].default_value = 0.62
    nt.links.new(mp.outputs["Vector"], nz.inputs["Vector"])
    cr = nt.nodes.new("ShaderNodeValToRGB"); cr.color_ramp.interpolation = "CONSTANT"
    els = cr.color_ramp.elements
    while len(els) > 1: els.remove(els[-1])
    els[0].position = ramp[0][0]; els[0].color = ramp[0][1] + (1,)
    for p, c in ramp[1:]:
        e = els.new(p); e.color = c + (1,)
    nt.links.new(nz.outputs["Fac"], cr.inputs["Fac"])
    return cr.outputs["Color"]

def recolor_fabric(mat, ramp, gain=2.1, scale=4.5, seed=0.0):
    nt, inp, src = base_color_link(mat)
    if nt is None: return
    camo = camo_socket(nt, ramp, scale, seed)
    if src is not None:
        l = lum_node(nt, src)
        g = mix(nt, l, (gain, gain, gain), "MULTIPLY")
        out = mix(nt, camo, g, "MULTIPLY")
    else:
        out = camo
    nt.links.new(out, inp)

def tint_material(mat, tint, desat=False, gain=1.0):
    nt, inp, src = base_color_link(mat)
    if nt is None: return
    if src is None:
        inp.default_value = tint + (1,); return
    s = lum_node(nt, src) if desat else src
    if gain != 1.0: s = mix(nt, s, (gain, gain, gain), "MULTIPLY")
    nt.links.new(mix(nt, s, tint, "MULTIPLY"), inp)

def new_proc_material(name, color, noise=0.18, scale=40.0, stripes=None, check=None):
    m = bpy.data.materials.new(name); m.use_nodes = True
    nt = m.node_tree; bsdf = nt.nodes["Principled BSDF"]
    tc = nt.nodes.new("ShaderNodeTexCoord")
    nz = nt.nodes.new("ShaderNodeTexNoise"); nz.inputs["Scale"].default_value = scale; nz.inputs["Detail"].default_value = 6
    nt.links.new(tc.outputs["Object"], nz.inputs["Vector"])
    cr = nt.nodes.new("ShaderNodeValToRGB")
    c0 = tuple(max(0.0, c * (1 - noise)) for c in color); c1 = tuple(min(1.0, c * (1 + noise)) for c in color)
    cr.color_ramp.elements[0].color = c0 + (1,); cr.color_ramp.elements[1].color = c1 + (1,)
    nt.links.new(nz.outputs["Fac"], cr.inputs["Fac"])
    out = cr.outputs["Color"]
    if stripes:   # wrapped cloth folds (turban)
        wv = nt.nodes.new("ShaderNodeTexWave"); wv.inputs["Scale"].default_value = stripes
        wv.bands_direction = "DIAGONAL"; wv.inputs["Distortion"].default_value = 2.0
        nt.links.new(tc.outputs["Object"], wv.inputs["Vector"])
        r2 = nt.nodes.new("ShaderNodeValToRGB")
        r2.color_ramp.elements[0].color = (0.72, 0.72, 0.72, 1); r2.color_ramp.elements[1].color = (1.05, 1.05, 1.05, 1)
        nt.links.new(wv.outputs["Fac"], r2.inputs["Fac"])
        out = mix(nt, out, r2.outputs["Color"], "MULTIPLY")
    if check:     # shemagh houndstooth-ish check
        ck = nt.nodes.new("ShaderNodeTexChecker"); ck.inputs["Scale"].default_value = check
        ck.inputs["Color1"].default_value = (1, 1, 1, 1); ck.inputs["Color2"].default_value = (0.55, 0.5, 0.45, 1)
        nt.links.new(tc.outputs["Object"], ck.inputs["Vector"])
        out = mix(nt, out, ck.outputs["Color"], "MULTIPLY")
    nt.links.new(out, bsdf.inputs["Base Color"])
    return m

def add_group_weights(obj, weights):
    for gname, w in weights.items():
        vg = obj.vertex_groups.get(gname) or obj.vertex_groups.new(name=gname)
        vg.add(list(range(len(obj.data.vertices))), w, "REPLACE")

def mesh_obj(name, bm, mat, coll):
    me = bpy.data.meshes.new(name); bm.to_mesh(me); bm.free()
    for p in me.polygons: p.use_smooth = True
    ob = bpy.data.objects.new(name, me); coll.objects.link(ob)
    ob.data.materials.append(mat)
    return ob

def smart_uv(ob):
    bpy.ops.object.select_all(action="DESELECT")
    bpy.context.view_layer.objects.active = ob; ob.select_set(True)
    if not ob.data.uv_layers: ob.data.uv_layers.new(name="UVMap")
    bpy.ops.object.mode_set(mode="EDIT"); bpy.ops.mesh.select_all(action="SELECT")
    bpy.ops.uv.smart_project(angle_limit=1.15, island_margin=0.02)
    bpy.ops.object.mode_set(mode="OBJECT")

def verts_world(ob):
    mw = ob.matrix_world
    return np.array([mw @ v.co for v in ob.data.vertices], dtype=np.float64)

def group_mask(ob, gnames, thr=0.5):
    idx = {ob.vertex_groups[g].index for g in gnames if g in ob.vertex_groups}
    out = np.zeros(len(ob.data.vertices), bool)
    for v in ob.data.vertices:
        s = sum(g.weight for g in v.groups if g.group in idx)
        out[v.index] = s >= thr
    return out

def eval_to_mesh(ob):
    """Bake all (enabled) modifiers into the mesh data, keeping vertex groups."""
    dg = bpy.context.evaluated_depsgraph_get()
    eo = ob.evaluated_get(dg)
    me = bpy.data.meshes.new_from_object(eo, preserve_all_data_layers=True, depsgraph=dg)
    old = ob.data; ob.modifiers.clear(); ob.data = me
    if old.users == 0: bpy.data.meshes.remove(old)

def tri_count(ob):
    return sum(len(p.vertices) - 2 for p in ob.data.polygons)

def decimate_to(ob, target, merge=0.0):
    t = tri_count(ob)
    if t <= target: return
    if merge > 0:
        bm = bmesh.new(); bm.from_mesh(ob.data); bm.faces.ensure_lookup_table()
        seen = set(); kill = []
        for f0 in bm.faces:
            if f0.index in seen: continue
            stack = [f0]; isl = []; seen.add(f0.index)
            while stack:
                f = stack.pop(); isl.append(f)
                for e in f.edges:
                    for g2 in e.link_faces:
                        if g2.index not in seen: seen.add(g2.index); stack.append(g2)
            co = [v.co for f in isl for v in f.verts]
            mn = Vector((min(c.x for c in co), min(c.y for c in co), min(c.z for c in co)))
            mx = Vector((max(c.x for c in co), max(c.y for c in co), max(c.z for c in co)))
            if (mx - mn).length < merge: kill += isl
        bmesh.ops.delete(bm, geom=kill, context="FACES")
        bmesh.ops.remove_doubles(bm, verts=bm.verts, dist=0.0005)
        bm.to_mesh(ob.data); bm.free()
        print("    removed", len(kill), "faces of tiny loose parts")
    for _ in range(5):
        cur = tri_count(ob)
        if cur <= target * 1.05: break
        md = ob.modifiers.new("dec", "DECIMATE"); md.ratio = max(0.02, target / cur); md.use_collapse_triangulate = True
        eval_to_mesh(ob)
        if tri_count(ob) >= cur * 0.97:
            md = ob.modifiers.new("dec", "DECIMATE"); md.decimate_type = "UNSUBDIV"; md.iterations = 1
            eval_to_mesh(ob)
        if tri_count(ob) >= cur * 0.97: break
    print("    decimate", ob.name, t, "->", tri_count(ob), "target", target)

# ------------------------------------------------------------------------------------------------ gear
def head_box(body):
    P = verts_world(body); m = group_mask(body, ["mixamorig:Head"], 0.6)
    H = P[m]; return H.min(0), H.max(0), H

def make_turban(body, coll, color):
    lo, hi, H = head_box(body)
    c = (lo + hi) / 2; r = (hi - lo) / 2; h = hi[2] - lo[2]
    brow = lo[2] + 0.66 * h
    bm = bmesh.new(); bmesh.ops.create_uvsphere(bm, u_segments=40, v_segments=24, radius=1.0)
    keep = []
    for v in bm.verts:
        x, y, z = v.co
        # tilted cut: low at the nape (+y = back), at the brow in front (-y)
        cut = -0.05 - 0.55 * max(0.0, y)
        if z < cut: keep.append(v)
    bmesh.ops.delete(bm, geom=keep, context="VERTS")
    for v in bm.verts:
        x, y, z = v.co
        fold = 0.035 * math.sin((z * 1.1 + y * 0.9 + abs(x) * 0.6) * 9.0)           # wrapped layers
        peak = 0.10 * max(0.0, -y) * max(0.0, z)                                    # front pointed fold
        rr = 1.0 + fold
        v.co = Vector((c[0] + x * r[0] * 1.17 * rr,
                       c[1] - 0.006 + y * r[1] * 1.14 * rr,
                       brow + 0.012 + (z + 0.05) * (hi[2] - brow + 0.075) * (1.0 + peak) * rr))
    ob = mesh_obj("turban", bm, new_proc_material("turban_mat", color, 0.12, 70, stripes=7.0), coll)
    add_group_weights(ob, {"mixamorig:Head": 1.0}); smart_uv(ob); return ob

def make_helmet(body, coll, color):
    """v9: procedural PASGT/Patka-style combat helmet fitted to the head (replaces the MPFB M1 mesh whose
    72k-tri shards could not be decimated cleanly and produced a spike). Clean manifold ~900 tris."""
    lo, hi, H = head_box(body)
    c = (lo + hi) / 2; r = (hi - lo) / 2; h = hi[2] - lo[2]
    brow = lo[2] + 0.62 * h
    bm = bmesh.new(); bmesh.ops.create_uvsphere(bm, u_segments=30, v_segments=16, radius=1.0)
    kill = []
    for v in bm.verts:
        x, y, z = v.co
        cut = 0.02 - 0.62 * max(0.0, y) - 0.30 * abs(x) * (1.0 - max(0.0, -y))   # brow front, ears + nape lower
        if z < cut: kill.append(v)
    bmesh.ops.delete(bm, geom=kill, context="VERTS")
    for v in bm.verts:
        x, y, z = v.co
        cut = 0.02 - 0.62 * max(0.0, y) - 0.30 * abs(x) * (1.0 - max(0.0, -y))
        flare = 1.0 + 0.10 * max(0.0, 1.0 - (z - cut) / 0.28)                    # skirt flares out at the rim
        v.co = Vector((c[0] + x * r[0] * 1.24 * flare,
                       c[1] - 0.004 + y * r[1] * 1.20 * flare,
                       brow + 0.006 + (z + 0.02) * (hi[2] - brow + 0.05)))
    ob = mesh_obj("helmet_gx", bm, new_proc_material("helmet_mat", color, 0.35, 160), coll)
    sol = ob.modifiers.new("sol", "SOLIDIFY"); sol.thickness = 0.012; sol.offset = 1.0
    add_group_weights(ob, {"mixamorig:Head": 1.0}); smart_uv(ob); return ob

def make_beret(body, coll, color):
    lo, hi, H = head_box(body)
    c = (lo + hi) / 2; r = (hi - lo) / 2; h = hi[2] - lo[2]
    bm = bmesh.new(); bmesh.ops.create_uvsphere(bm, u_segments=28, v_segments=14, radius=1.0)
    for v in bm.verts:
        x, y, z = v.co
        z2 = z * (0.38 if z > 0 else 0.12)
        v.co = Vector((x * r[0] * 1.16, y * r[1] * 1.14, z2 * r[2]))
    rot = Matrix.Rotation(math.radians(-14), 4, "Y") @ Matrix.Rotation(math.radians(6), 4, "X")
    bmesh.ops.transform(bm, matrix=rot, verts=bm.verts)
    bmesh.ops.translate(bm, vec=Vector((c[0] - 0.012, c[1] + 0.004, hi[2] - 0.035 * h / 0.25)), verts=bm.verts)
    ob = mesh_obj("beret", bm, new_proc_material("beret_mat", color, 0.10, 120), coll)
    add_group_weights(ob, {"mixamorig:Head": 1.0}); smart_uv(ob); return ob

def make_face_hair(body, coll, kind):
    """Beard / moustache shell lifted off the face skin."""
    lo, hi, H = head_box(body)
    h = hi[2] - lo[2]; cy = (lo[1] + hi[1]) / 2
    src = body.copy(); src.data = body.data.copy(); coll.objects.link(src)
    bm = bmesh.new(); bm.from_mesh(src.data); bm.verts.ensure_lookup_table()
    gi = src.vertex_groups["mixamorig:Head"].index
    dl = bm.verts.layers.deform.verify()
    kill = []
    for f in bm.faces:
        cc = f.calc_center_median()
        hw = min(v[dl].get(gi, 0.0) for v in f.verts)
        zr = (cc.z - lo[2]) / h
        front = cc.y < cy + 0.01
        if kind == "beard":
            mouth = abs(cc.x) < 0.034 and 0.215 < zr < 0.305
            cheek_hi = zr > 0.34 and abs(cc.x) < 0.045
            ok = hw > 0.3 and front and 0.02 <= zr <= 0.40 and not mouth and not cheek_hi
        else:
            ok = hw > 0.3 and front and 0.27 <= zr <= 0.33 and abs(cc.x) < 0.03 and cc.y < lo[1] + 0.035
        if not ok: kill.append(f)
    bmesh.ops.delete(bm, geom=kill, context="FACES")
    bmesh.ops.delete(bm, geom=[v for v in bm.verts if not v.link_faces], context="VERTS")
    bm.normal_update()
    for v in bm.verts: v.co += v.normal * (0.006 if kind == "beard" else 0.004)
    bm.to_mesh(src.data); bm.free()
    src.data.materials.clear(); src.data.materials.append(new_proc_material(kind + "_mat", (0.055, 0.042, 0.032), 0.55, 420))
    src.modifiers.clear()
    sol = src.modifiers.new("sol", "SOLIDIFY"); sol.thickness = 0.006; sol.offset = 1.0
    eval_to_mesh(src); src.name = kind; smart_uv(src); return src

def make_shemagh(body, coll, color, rig):
    P = verts_world(body)
    z0 = rig.data.bones["mixamorig:Neck"].head_local.z; z1 = rig.data.bones["mixamorig:Head"].head_local.z
    m = (P[:, 2] > z0 - 0.01) & (P[:, 2] < z1 + 0.01) & (np.abs(P[:, 0]) < 0.11)
    N = P[m]; c = N.mean(0); rx = (N[:, 0].max() - N[:, 0].min()) / 2; ry = (N[:, 1].max() - N[:, 1].min()) / 2
    bm = bmesh.new()
    bmesh.ops.create_circle(bm, cap_ends=False, radius=1.0, segments=36)
    ring = list(bm.verts)
    # sweep a fat lumpy tube around the neck
    bm2 = bmesh.new()
    rings = []
    for i in range(36):
        a = 2 * math.pi * i / 36
        cx, cy = math.sin(a), -math.cos(a)            # -y = front
        droop = 0.03 * max(0.0, -cy) ** 2
        lump = 1.0 + 0.12 * math.sin(a * 5.0)
        base = Vector((c[0] + cx * (rx + 0.03), c[1] + cy * (ry + 0.035), N[:, 2].min() + 0.015 - droop))
        rr = []
        for j in range(10):
            b = 2 * math.pi * j / 10
            off = Vector((cx * math.cos(b), cy * math.cos(b), math.sin(b))) * 0.03 * lump
            off.z *= 1.25
            rr.append(bm2.verts.new(base + off))
        rings.append(rr)
    for i in range(36):
        for j in range(10):
            a, b2 = rings[i][j], rings[i][(j + 1) % 10]; cc, d = rings[(i + 1) % 36][(j + 1) % 10], rings[(i + 1) % 36][j]
            bm2.faces.new((a, b2, cc, d))
    bm.free(); bmesh.ops.recalc_face_normals(bm2, faces=bm2.faces)
    ob = mesh_obj("shemagh", bm2, new_proc_material("shemagh_mat", color, 0.10, 90, check=60.0), coll)
    add_group_weights(ob, {"mixamorig:Neck": 0.55, "mixamorig:Spine2": 0.45}); smart_uv(ob); return ob

def make_vest(suit, coll, color, rig, pack):
    """Plate carrier: torso shell lifted from the uniform + pouches + optional hydration pack."""
    ob = suit.copy(); ob.data = suit.data.copy(); coll.objects.link(ob); ob.modifiers.clear()
    hip_z = rig.data.bones["mixamorig:Spine"].head_local.z
    sh_z = rig.data.bones["mixamorig:LeftShoulder"].head_local.z
    torso = {ob.vertex_groups[g].index for g in ("mixamorig:Spine", "mixamorig:Spine1", "mixamorig:Spine2") if g in ob.vertex_groups}
    bm = bmesh.new(); bm.from_mesh(ob.data); dl = bm.verts.layers.deform.verify()
    kill = []
    for f in bm.faces:
        ok = True
        for v in f.verts:
            w = sum(val for k, val in v[dl].items() if k in torso)
            if w < 0.55 or not (hip_z + 0.02 < v.co.z < sh_z + 0.01): ok = False; break
        if not ok: kill.append(f)
    bmesh.ops.delete(bm, geom=kill, context="FACES")
    bmesh.ops.delete(bm, geom=[v for v in bm.verts if not v.link_faces], context="VERTS")
    bm.normal_update()
    for v in bm.verts: v.co += v.normal * 0.024
    bm.to_mesh(ob.data); bm.free()
    ob.data.materials.clear(); ob.data.materials.append(new_proc_material("vest_mat", color, 0.16, 55))
    sol = ob.modifiers.new("sol", "SOLIDIFY"); sol.thickness = 0.014; sol.offset = 1.0
    eval_to_mesh(ob); ob.name = "vest"; smart_uv(ob)
    V = verts_world(ob)
    if len(V) == 0: return [ob]
    out = [ob]
    front_y = V[:, 1].min(); back_y = V[:, 1].max()
    pm = new_proc_material("pouch_mat", tuple(c * 0.85 for c in color), 0.2, 80)
    for k, x in enumerate((-0.085, 0.0, 0.085)):
        bmp = bmesh.new(); bmesh.ops.create_cube(bmp, size=1.0)
        bmesh.ops.scale(bmp, vec=Vector((0.072, 0.04, 0.10)), verts=bmp.verts)
        bmesh.ops.bevel(bmp, geom=list(bmp.edges), offset=0.008, segments=2, affect="EDGES")
        bmesh.ops.translate(bmp, vec=Vector((x, front_y - 0.012, hip_z + 0.16)), verts=bmp.verts)
        po = mesh_obj("pouch%d" % k, bmp, pm, coll); add_group_weights(po, {"mixamorig:Spine1": 1.0}); smart_uv(po); out.append(po)
    if pack:
        bmp = bmesh.new(); bmesh.ops.create_cube(bmp, size=1.0)
        bmesh.ops.scale(bmp, vec=Vector((0.25, 0.085, 0.36)), verts=bmp.verts)
        bmesh.ops.bevel(bmp, geom=list(bmp.edges), offset=0.025, segments=3, affect="EDGES")
        bmesh.ops.translate(bmp, vec=Vector((0.0, back_y + 0.035, sh_z - 0.19)), verts=bmp.verts)
        po = mesh_obj("pack", bmp, new_proc_material("pack_mat", tuple(c * 0.92 for c in color), 0.2, 60), coll)
        add_group_weights(po, {"mixamorig:Spine2": 0.7, "mixamorig:Spine1": 0.3}); smart_uv(po); out.append(po)
    return out

# ------------------------------------------------------------------------------------------------ finger grip
def curl_fingers(rig):
    bpy.context.view_layer.objects.active = rig
    bpy.ops.object.mode_set(mode="POSE")
    def tip(name):
        bpy.context.view_layer.update()
        pb = rig.pose.bones[name]; return (rig.matrix_world @ pb.tail).copy()
    for side, sgn in (("Left", 1.0), ("Right", -1.0)):
        hand = rig.pose.bones["mixamorig:%sHand" % side]
        # pick curl sign: fingertips move toward the body midline (palms face the thighs in the A-pose)
        best = None
        for s in (1.0, -1.0):
            for f in ("Index", "Middle", "Ring", "Pinky"):
                for j in (1, 2, 3):
                    pb = rig.pose.bones["mixamorig:%sHand%s%d" % (side, f, j)]; pb.rotation_mode = "XYZ"
                    pb.rotation_euler = (0, 0, 0)
            t0 = tip("mixamorig:%sHandMiddle3" % side)
            for f in ("Index", "Middle", "Ring", "Pinky"):
                for j, a in ((1, 1.15), (2, 1.35), (3, 1.05)):
                    rig.pose.bones["mixamorig:%sHand%s%d" % (side, f, j)].rotation_euler = (s * a, 0, 0)
            t1 = tip("mixamorig:%sHandMiddle3" % side)
            gain = (abs(t0.x) - abs(t1.x))
            if best is None or gain > best[0]: best = (gain, s)
        s = best[1]
        for f in ("Index", "Middle", "Ring", "Pinky"):
            for j, a in ((1, 1.15), (2, 1.35), (3, 1.05)):
                rig.pose.bones["mixamorig:%sHand%s%d" % (side, f, j)].rotation_euler = (s * a, 0, 0)
        # thumb: choose axis/sign that brings the tip closest to the curled middle finger
        target = tip("mixamorig:%sHandIndex2" % side)
        bestT = None
        for ax in (0, 2):
            for s2 in (1.0, -1.0):
                for j, a in ((1, 0.35), (2, 0.5), (3, 0.45)):
                    pb = rig.pose.bones["mixamorig:%sHandThumb%d" % (side, j)]; pb.rotation_mode = "XYZ"
                    e = [0.0, 0.0, 0.0]; e[ax] = s2 * a; pb.rotation_euler = e
                d = (tip("mixamorig:%sHandThumb3" % side) - target).length
                if bestT is None or d < bestT[0]: bestT = (d, ax, s2)
        for j, a in ((1, 0.35), (2, 0.5), (3, 0.45)):
            e = [0.0, 0.0, 0.0]; e[bestT[1]] = bestT[2] * a
            rig.pose.bones["mixamorig:%sHandThumb%d" % (side, j)].rotation_euler = e
        print("  curl", side, "sign", s, "thumb", bestT)
    bpy.ops.object.mode_set(mode="OBJECT")
    bpy.context.view_layer.update()

# ------------------------------------------------------------------------------------------------ export
def map22(name):
    if name in M22: return M22.index(name)
    if not name.startswith("mixamorig:"): return -1
    n = name[10:]
    if n.startswith("LeftHand"): return 9
    if n.startswith("RightHand"): return 13
    if n.startswith("LeftToe"): return 17
    if n.startswith("RightToe"): return 21
    if n.startswith("HeadTop") or "Eye" in n: return 5
    return -1

def export_npz(ob, rig, path):
    me = ob.data; me.calc_loop_triangles()
    uv = me.uv_layers["atlas"].data
    cn = me.corner_normals
    gmap = {vg.index: map22(vg.name) for vg in ob.vertex_groups}
    VW = np.zeros((len(me.vertices), 22), np.float32)
    for v in me.vertices:
        for g in v.groups:
            k = gmap.get(g.group, -1)
            if k >= 0: VW[v.index, k] += g.weight
    nz = VW.sum(1) <= 1e-6
    print("  unweighted verts:", int(nz.sum()))
    VW[nz, 3] = 1.0
    P = np.array([v.co for v in me.vertices], np.float32)
    key = {}; pos = []; nrm = []; uvs = []; vid = []; idx = []
    for lt in me.loop_triangles:
        tri = []
        for li in lt.loops:
            vi = me.loops[li].vertex_index
            n = cn[li].vector; u = uv[li].uv
            k = (vi, round(n.x, 3), round(n.y, 3), round(n.z, 3), round(u.x, 5), round(u.y, 5))
            j = key.get(k)
            if j is None:
                j = len(pos); key[k] = j
                pos.append(P[vi]); nrm.append((n.x, n.y, n.z)); uvs.append((u.x, u.y)); vid.append(vi)
            tri.append(j)
        idx.append(tri)
    vid = np.array(vid)
    W = VW[vid]
    top = np.argsort(-W, 1)[:, :4]
    tw = np.take_along_axis(W, top, 1); tw = tw / np.maximum(tw.sum(1, keepdims=True), 1e-6)
    bh = np.array([rig.data.bones[n].head_local for n in M22], np.float32)
    bt = np.array([rig.data.bones[n].tail_local for n in M22], np.float32)
    np.savez(path, pos=np.array(pos, np.float32), nrm=np.array(nrm, np.float32), uv=np.array(uvs, np.float32),
             idx=np.array(idx, np.int32), jnt=top.astype(np.float32), wgt=tw.astype(np.float32), bone_head=bh, bone_tail=bt)
    print("  export", os.path.basename(path), len(pos), "verts", len(idx), "tris")
    return len(pos), len(idx)

# ------------------------------------------------------------------------------------------------ build one
BUDGET = {"body": 4300, "suit": 3800, "helmet": 1000, "boots": 800, "hair": 1000, "eyes": 200,
          "gloves": 500, "turban": 1100, "vest": 1100, "beard": 700, "moustache": 200, "shemagh": 720, "beret": 500}

def build(spec):
    clear_scene()
    info = HumanService._create_default_human_info_dict()
    ra, rc, rf = spec["race"]
    info["phenotype"].update({"gender": spec["gender"], "age": spec["age"], "muscle": spec["muscle"], "weight": spec["weight"],
                              "height": spec["height"], "proportions": spec["prop"], "cupsize": 0.45, "firmness": 0.6,
                              "race": {"asian": ra, "caucasian": rc, "african": rf}})
    clothes = ["%s/%s.mhclo" % (spec["suit"], spec["suit"]), "%s/%s.mhclo" % (spec["boots"], spec["boots"])]
    if spec["gloves"]: clothes.append("toigo_gloves_short/toigo_gloves_short.mhclo")
    proxy = "male_muscle_13290/male_muscle_13290.proxy" if spec["gender"] > 0.5 else "female_muscle_13442/female_muscle_13442.proxy"
    info.update({"rig": "mixamo", "eyes": "low-poly/low-poly.mhclo",
                 "hair": ("%s/%s.mhclo" % (spec["hair"], spec["hair"])) if (spec["hair"] and not spec["helmet"]) else "",
                 "proxy": proxy, "clothes": clothes,
                 "skin_mhmat": "%s/%s.mhmat" % (spec["skin"], spec["skin"]), "skin_material_type": "MAKESKIN",
                 "clothes_material_type": "MAKESKIN", "eyes_material_type": "MAKESKIN"})
    s = HumanService.get_default_deserialization_settings(); s["subdiv_levels"] = 0
    basemesh = HumanService.deserialize_from_dict(info, s)
    coll = bpy.context.scene.collection
    rig = [o for o in bpy.data.objects if o.type == "ARMATURE"][0]
    objs = [o for o in bpy.data.objects if o.type == "MESH" and o is not basemesh]
    def find(sub):
        r = [o for o in objs if sub in o.name]; return r[0] if r else None
    body = find("_muscle_"); suit = find(spec["suit"])
    # ---- materials
    for ms in body.material_slots: tint_material(ms.material, spec["tint"])
    for ms in suit.material_slots: recolor_fabric(ms.material, spec["camo"], 1.45, 6.0, sum(map(ord, spec["id"])) % 7)
    for o in objs:
        if "helmet" in o.name and spec["helmet"]:
            for ms in o.material_slots: tint_material(ms.material, spec["helmet"], desat=True, gain=1.9)
        if spec["boots"] in o.name:
            for ms in o.material_slots: tint_material(ms.material, spec["boot_tint"], desat=True, gain=1.6)
        if "gloves" in o.name:
            for ms in o.material_slots: tint_material(ms.material, (0.07, 0.065, 0.06), desat=True, gain=1.5)
    # ---- bake masks (rest pose) for body before gear that reads its shape
    for o in objs:
        for md in o.modifiers:
            if md.type == "ARMATURE": md.show_viewport = False
    bpy.context.view_layer.update()
    gear = []
    eval_body = body.copy(); eval_body.data = body.data.copy(); coll.objects.link(eval_body)
    for md in list(eval_body.modifiers):
        if md.type == "MASK": eval_body.modifiers.remove(md)
    eval_to_mesh(eval_body)
    if spec["helmet"]: gear.append(make_helmet(eval_body, coll, spec["helmet"]))
    if "turban" in spec["extra"]: gear.append(make_turban(eval_body, coll, spec["turban"]))
    if "beret" in spec["extra"]: gear.append(make_beret(eval_body, coll, spec["beret"]))
    if "beard" in spec["extra"]: gear.append(make_face_hair(eval_body, coll, "beard"))
    if "beard" in spec["extra"] or "moustache" in spec["extra"]: gear.append(make_face_hair(eval_body, coll, "moustache"))
    if "shemagh" in spec["extra"]: gear.append(make_shemagh(eval_body, coll, spec["shemagh"], rig))
    bpy.data.objects.remove(eval_body, do_unlink=True)
    if spec["vest"]:
        sc = suit.copy(); sc.data = suit.data.copy(); coll.objects.link(sc); sc.modifiers.clear()
        gear += make_vest(sc, coll, spec["vest"], rig, spec["pack"])
        bpy.data.objects.remove(sc, do_unlink=True)
    for g in gear:
        g.parent = rig
        am = g.modifiers.new("Armature", "ARMATURE"); am.object = rig; am.show_viewport = False
    # ---- curl fingers, then bake armature (grip pose) + masks into every mesh
    curl_fingers(rig)
    allm = objs + gear
    for o in allm:
        for md in o.modifiers:
            if md.type == "ARMATURE": md.show_viewport = True
    bpy.context.view_layer.update()
    for o in allm:
        eval_to_mesh(o)
        o.parent = None; o.matrix_world = Matrix.Identity(4)
    bpy.data.objects.remove(basemesh, do_unlink=True)
    # ---- decimate per part
    for o in allm:
        n = o.name.lower()
        cat = ("body" if o is body else "suit" if o is suit else "helmet" if "helmet" in n else "boots" if spec["boots"] in o.name
               else "eyes" if "low-poly" in n else "gloves" if "gloves" in n else "hair" if (spec["hair"] and spec["hair"] in n) else
               "vest" if n.startswith("vest") else n.split(".")[0])
        if n.startswith("pouch") or n.startswith("pack"): continue
        decimate_to(o, BUDGET.get(cat, 1500), merge=0.05 if cat == "helmet" else 0.0)
    # ---- join
    bpy.ops.object.select_all(action="DESELECT")
    for o in allm: o.select_set(True)
    bpy.context.view_layer.objects.active = body
    bpy.ops.object.join()
    ch = body; ch.name = spec["id"]
    for p in ch.data.polygons: p.use_smooth = True
    if ch.data.has_custom_normals:
        bpy.context.view_layer.objects.active = ch; bpy.ops.mesh.customdata_custom_splitnormals_clear()
    print("  joined tris", tri_count(ch), "verts", len(ch.data.vertices))
    return ch, rig

def atlas_and_bake(ch, cid):
    me = ch.data
    for u in list(me.uv_layers):
        if u.name != "UVMap": pass
    me.uv_layers.active = me.uv_layers["UVMap"]
    at = me.uv_layers.new(name="atlas", do_init=True)
    me.uv_layers["UVMap"].active_render = True
    me.uv_layers.active = at
    bpy.context.view_layer.objects.active = ch
    bpy.context.scene.tool_settings.use_uv_select_sync = True
    bpy.ops.object.mode_set(mode="EDIT"); bpy.ops.mesh.select_all(action="SELECT")
    bpy.ops.uv.average_islands_scale()
    bpy.ops.uv.pack_islands(rotate=True, margin=0.004)
    bpy.ops.object.mode_set(mode="OBJECT")
    sc = bpy.context.scene; sc.render.engine = "CYCLES"; sc.cycles.device = "CPU"
    if sc.world is None: sc.world = bpy.data.worlds.new("w")
    sc.world.light_settings.distance = 0.25
    imgs = {}
    for kind in ("col", "ao"):
        img = bpy.data.images.new("%s_%s" % (cid, kind), ATLAS, ATLAS, alpha=False)
        imgs[kind] = img
    def set_targets(img):
        for ms in ch.material_slots:
            m = ms.material
            if m is None: continue
            m.use_nodes = True
            n = m.node_tree.nodes.get("BAKE_T") or m.node_tree.nodes.new("ShaderNodeTexImage")
            n.name = "BAKE_T"; n.image = img; m.node_tree.nodes.active = n
    bpy.ops.object.select_all(action="DESELECT"); ch.select_set(True)
    set_targets(imgs["col"]); sc.cycles.samples = 4
    bpy.ops.object.bake(type="DIFFUSE", pass_filter={"COLOR"}, margin=12, margin_type="EXTEND", use_clear=True)
    set_targets(imgs["ao"]); sc.cycles.samples = 64
    bpy.ops.object.bake(type="AO", margin=12, margin_type="EXTEND", use_clear=True)
    col = np.array(imgs["col"].pixels[:], np.float32).reshape(ATLAS, ATLAS, 4)
    ao = np.array(imgs["ao"].pixels[:], np.float32).reshape(ATLAS, ATLAS, 4)
    final = col.copy(); final[..., :3] = col[..., :3] * (0.42 + 0.58 * ao[..., :3])
    out = bpy.data.images.new(cid + "_atlas", ATLAS, ATLAS, alpha=False)
    out.pixels = final.ravel()
    out.filepath_raw = os.path.join(OUT, cid + "_atlas.png"); out.file_format = "PNG"; out.save()
    print("  baked atlas", out.filepath_raw)

def main():
    summary = {}
    for spec in CHARS:
        if ONLY and spec["id"] not in ONLY: continue
        print("=== building", spec["id"])
        ch, rig = build(spec)
        atlas_and_bake(ch, spec["id"])
        v0, t0 = export_npz(ch, rig, os.path.join(OUT, spec["id"] + "_lod0.npz"))
        decimate_to(ch, 3800)
        v1, t1 = export_npz(ch, rig, os.path.join(OUT, spec["id"] + "_lod1.npz"))
        summary[spec["id"]] = dict(lod0=[v0, t0], lod1=[v1, t1])
        bpy.ops.wm.save_as_mainfile(filepath=os.path.join(OUT, spec["id"] + ".blend"))
    print("SUMMARY", json.dumps(summary))

main()
