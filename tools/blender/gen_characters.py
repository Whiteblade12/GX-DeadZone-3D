# GX Studio - v10 hero factory (20 named Indian heroes; v9 soldier factory upgraded) (Blender 4.2 + MPFB 2.0.18, CC0 MakeHuman assets only)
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

GREY_DIGI = [(0.0, (0.05, 0.05, 0.05)), (0.35, (0.12, 0.12, 0.115)), (0.6, (0.2, 0.2, 0.19)), (0.8, (0.08, 0.085, 0.08))]
KHAKI2 = [(0.0, (0.3, 0.22, 0.12)), (0.6, (0.36, 0.27, 0.15))]

def H(id, g=1.0, age=0.45, mus=0.75, wt=0.55, ht=0.6, prop=0.75, race=(0.45, 0.35, 0.2), skin="middleage_asian_male", tint=(0.78, 0.58, 0.44),
      suit="male_casualsuit01", camo=None, suit_tint=None, hair="short02", helmet=None, boots="shoes02", boot_tint=(0.2, 0.16, 0.12),
      gloves=False, vest=None, pack=False, extra=(), brows="eyebrow006", hat=None, **kw):
    d = dict(id=id, gender=g, age=age, muscle=mus, weight=wt, height=ht, prop=prop, race=race, skin=skin, tint=tint, suit=suit,
             camo=camo, suit_tint=suit_tint, hair=hair, helmet=helmet, boots=boots, boot_tint=boot_tint, gloves=gloves, vest=vest,
             pack=pack, extra=list(extra), brows=brows, hat=hat)
    d.update(kw); return d

CHARS = [
    H("ramesh", age=0.52, mus=0.62, wt=0.62, suit="male_casualsuit01", suit_tint=(0.45, 0.55, 0.8), hair="short01", extra=["moustache"]),
    H("mahesh", age=0.45, mus=1.0, wt=0.68, ht=0.7, skin="young_asian_male", tint=(0.7, 0.52, 0.4), suit="male_worksuit01", camo=OLIVE,
      boots="toigo_ankle_boots_male", boot_tint=(0.12, 0.1, 0.08), vest=(0.07, 0.08, 0.035), pack=True, extra=["beard"], hair="short02"),
    H("alok", age=0.33, mus=0.85, wt=0.45, skin="young_asian_male", tint=(0.82, 0.62, 0.47), suit="male_casualsuit04", suit_tint=(0.95, 0.45, 0.15),
      hair="short03", boots="shoes05"),
    H("akash", age=0.3, mus=0.9, wt=0.42, skin="young_asian_male", tint=(0.74, 0.55, 0.42), suit="male_casualsuit02", suit_tint=(0.85, 0.18, 0.14),
      hair="short04", boots="shoes03"),
    H("pankaj", age=0.42, mus=0.82, suit="male_worksuit01", camo=WOODLAND, helmet=(0.06, 0.07, 0.035), boots="toigo_ankle_boots_male",
      boot_tint=(0.25, 0.2, 0.15), gloves=True, vest=(0.06, 0.07, 0.03), pack=True),
    H("sunil", age=0.47, mus=0.72, wt=0.5, ht=0.55, race=(0.40, 0.35, 0.25), tint=(0.74, 0.54, 0.4), suit="male_worksuit01", camo=DESERT,
      helmet=(0.3, 0.23, 0.13), boots="toigo_ankle_boots_male", boot_tint=(0.55, 0.45, 0.32), gloves=True, vest=(0.3, 0.22, 0.12),
      extra=["shemagh"], shemagh=(0.6, 0.5, 0.36)),
    H("sushil", age=0.55, mus=0.62, wt=0.62, ht=0.55, skin="young_asian_male", tint=(0.75, 0.56, 0.42), suit="male_worksuit01", camo=KHAKI2,
      boots="toigo_ankle_boots_male", boot_tint=(0.06, 0.05, 0.05), hair="short04", extra=["beret", "moustache"], beret=(0.06, 0.09, 0.22)),
    H("manoj", age=0.5, mus=0.8, wt=0.6, suit="male_worksuit01", camo=GREY_DIGI, boots="toigo_ankle_boots_male", boot_tint=(0.1, 0.1, 0.1),
      vest=(0.1, 0.1, 0.1), pack=True, hair="short01", extra=["beard"]),
    H("reyansh", age=0.2, mus=0.55, wt=0.4, ht=0.55, skin="young_asian_male", tint=(0.86, 0.66, 0.52), suit="male_casualsuit05",
      suit_tint=(0.25, 0.75, 0.65), hair="short03", boots="shoes04"),
    H("sanjay", age=0.4, mus=1.0, wt=0.78, ht=0.72, race=(0.35, 0.25, 0.4), skin="young_african_male", tint=(0.86, 0.68, 0.55),
      suit="male_casualsuit06", suit_tint=(0.32, 0.32, 0.34), hair=None, boots="shoes01", extra=["beard"]),
    H("mahendra", age=0.55, mus=0.72, wt=0.55, ht=0.62, suit="male_casualsuit03", suit_tint=(0.25, 0.4, 0.85), hair="long01", boots="shoes01",
      extra=["moustache"]),
    H("jhonny", age=0.36, mus=0.78, wt=0.5, skin="young_asian_male", tint=(0.8, 0.6, 0.46), suit="toigo_male_suit_3", suit_tint=(0.2, 0.2, 0.24),
      hair="short02", hat="fedora01", boots="shoes06"),
    H("vikram", age=0.38, mus=0.92, wt=0.5, race=(0.45, 0.20, 0.35), tint=(0.66, 0.48, 0.35), suit="male_worksuit01", camo=URBAN_BLACK,
      helmet=(0.05, 0.05, 0.055), boots="toigo_ankle_boots_male", boot_tint=(0.08, 0.08, 0.08), gloves=True, vest=(0.045, 0.045, 0.05), pack=True),
    H("arjun", age=0.3, mus=0.88, wt=0.45, skin="young_asian_male", tint=(0.76, 0.57, 0.43), suit="male_worksuit01", camo=WOODLAND,
      boots="toigo_ankle_boots_male", gloves=True, vest=(0.07, 0.08, 0.035), hair="short04"),
    H("gurpreet", age=0.5, mus=0.78, wt=0.6, ht=0.75, prop=0.7, race=(0.45, 0.42, 0.13), skin="young_asian_male", tint=(0.86, 0.66, 0.5),
      suit="male_worksuit01", camo=OLIVE, hair=None, boots="toigo_ankle_boots_male", boot_tint=(0.12, 0.1, 0.08), vest=(0.07, 0.08, 0.035),
      extra=["turban", "beard"], turban=(0.55, 0.32, 0.06)),
    H("rohit", age=0.34, mus=0.82, wt=0.5, skin="young_asian_male", tint=(0.72, 0.53, 0.4), suit="male_casualsuit02", suit_tint=(0.12, 0.12, 0.13),
      hair="short02", gloves=True, boots="toigo_ankle_boots_male", boot_tint=(0.1, 0.08, 0.07)),
    H("priya", g=0.0, age=0.3, mus=0.6, wt=0.45, skin="young_asian_female", tint=(0.84, 0.64, 0.5), suit="female_casualsuit01",
      suit_tint=(0.85, 0.3, 0.45), hair="ponytail01", boots="toigo_ankle_boots_female", brows="eyebrow010"),
    H("anjali", g=0.0, age=0.32, mus=0.62, wt=0.42, skin="young_asian_female", tint=(0.8, 0.6, 0.46), suit="female_casualsuit02",
      suit_tint=(0.22, 0.22, 0.28), hair="braid01", boots="toigo_ankle_boots_female", boot_tint=(0.08, 0.07, 0.07), brows="eyebrow010"),
    H("meera", g=0.0, age=0.36, mus=0.66, wt=0.45, skin="young_asian_female", tint=(0.84, 0.64, 0.5), suit="male_worksuit01", camo=WOODLAND,
      hair="bob01", boots="toigo_ankle_boots_female", vest=(0.065, 0.075, 0.032), extra=["beret"], beret=(0.36, 0.05, 0.07), brows="eyebrow010"),
    H("kavya", g=0.0, age=0.28, mus=0.58, wt=0.42, skin="middleage_asian_female", tint=(0.86, 0.66, 0.52), suit="female_casualsuit01",
      suit_tint=(0.9, 0.72, 0.3), hair="long01", boots="toigo_ankle_boots_female", brows="eyebrow010"),
]

# ------------------------------------------------------------------------------------------------ licence guard
MPFB_DATA = os.path.expanduser("~/.config/blender/4.2/extensions/.user/user_default/mpfb/data")
def licence_ok(kind, name):
    """Reject any asset whose files mention AGPL / CC-BY (we only ship CC0)."""
    d = os.path.join(MPFB_DATA, kind, name)
    if not os.path.isdir(d): return True          # system asset (CC0 MakeHuman base)
    for f in os.listdir(d):
        if not f.endswith((".mhclo", ".mhmat", ".obj", ".proxy", ".mhskin")): continue
        try:
            with open(os.path.join(d, f), errors="ignore") as fh:
                for i, line in enumerate(fh):
                    if i > 60: break
                    l = line.lower()
                    if "license" in l and ("agpl" in l or "cc-by" in l or "cc by" in l or "attribution" in l):
                        print("  LICENCE REJECT", kind, name, f, line.strip()); return False
        except Exception:
            pass
    return True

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

def alpha_fill(mat, fill=(0.32, 0.3, 0.28)):
    """Hair cards: texels with alpha 0 get a hair-coloured fill (the bake ignores alpha -> skin-coloured holes)."""
    nt, inp, src = base_color_link(mat)
    if nt is None or src is None: return
    bsdf = inp.node; ain = bsdf.inputs["Alpha"]
    asrc = ain.links[0].from_socket if ain.is_linked else None
    if asrc is None and hasattr(src.node, "outputs") and "Alpha" in src.node.outputs: asrc = src.node.outputs["Alpha"]
    if asrc is None: return
    m = nt.nodes.new("ShaderNodeMixRGB"); m.blend_type = "MIX"
    nt.links.new(asrc, m.inputs["Fac"]); m.inputs["Color1"].default_value = fill + (1,)
    nt.links.new(src, m.inputs["Color2"]); nt.links.new(m.outputs["Color"], inp)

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

def fix_spikes(ob, bvh, maxd=0.02, off=0.003):
    """v11.2: glove vertices that sit far off the hand (long spikes) snap back onto the hand surface and copy the
    bone weights of the nearest good glove vertex."""
    me = ob.data; bad = []; good = []
    for v in me.vertices:
        loc, nrm, fi, dist = bvh.find_nearest(v.co, 1.0)
        if loc is not None and dist > maxd: bad.append((v.index, loc + nrm * off))
        else: good.append(v.index)
    if not bad or not good:
        print("    fix_spikes", ob.name, len(bad)); return
    from mathutils.kdtree import KDTree
    kd = KDTree(len(good))
    for j, i in enumerate(good): kd.insert(me.vertices[i].co, j)
    kd.balance()
    for i, p in bad:
        v = me.vertices[i]; v.co = p
        _, j, _ = kd.find(p); src = me.vertices[good[j]]
        old = [g.group for g in v.groups]; new = [(g.group, g.weight) for g in src.groups]
        for gi in old: ob.vertex_groups[gi].remove([i])
        for gi, w in new: ob.vertex_groups[gi].add([i], w, "REPLACE")
    me.update()
    print("    fix_spikes", ob.name, "snapped", len(bad), "of", len(me.vertices))

# ------------------------------------------------------------------------------------------------ v11.1 cloth surface
def smooth_cloth(ob, body_bvh=None, iters=70, lam=0.62, mu=-0.65, clear=0.004):
    """Remove the wavy wrinkle/dent noise of fitted MPFB clothes (Taubin band-pass, normal-projected so the
    texture does not slide and the muscle silhouette survives), then push the cloth out of the body."""
    me = ob.data; nv = len(me.vertices)
    if nv < 50: return
    P = np.array([v.co for v in me.vertices], np.float64)
    E = np.array([e.vertices[:] for e in me.edges], np.int64)
    if len(E) == 0: return
    # islands (pockets, buttons, collars stitched as loose parts) follow the nearest vertex of the main shell
    par = np.arange(nv)
    def root(i):
        while par[i] != i:
            par[i] = par[par[i]]; i = par[i]
        return i
    for a, b in E:
        ra, rb = root(a), root(b)
        if ra != rb: par[ra] = rb
    R = np.array([root(i) for i in range(nv)])
    ids, cnt = np.unique(R, return_counts=True)
    big = set(ids[cnt >= max(200, 0.04 * nv)].tolist())
    main = np.array([r in big for r in R])
    deg = np.bincount(E.ravel(), minlength=nv).astype(np.float64)
    # boundary vertices (hems, cuffs, collar) smooth at half strength
    from collections import Counter
    ec = Counter()
    for f in me.polygons:
        vs = f.vertices
        for k in range(len(vs)):
            a, b = vs[k], vs[(k + 1) % len(vs)]; ec[(min(a, b), max(a, b))] += 1
    bnd = np.zeros(nv, bool)
    for (a, b), c in ec.items():
        if c == 1: bnd[a] = bnd[b] = True
    wv = np.where(bnd, 0.5, 1.0)[:, None]
    def normals(Q):
        N = np.zeros_like(Q)
        for f in me.polygons:
            vs = list(f.vertices)
            if len(vs) < 3: continue
            fn_ = np.cross(Q[vs[1]] - Q[vs[0]], Q[vs[2]] - Q[vs[0]])
            if len(vs) == 4: fn_ += np.cross(Q[vs[2]] - Q[vs[0]], Q[vs[3]] - Q[vs[0]])
            N[vs] += fn_
        return N / np.maximum(np.linalg.norm(N, axis=1, keepdims=True), 1e-12)
    Q = P.copy()
    for it in range(iters):
        if it % 4 == 0: N = normals(Q)
        for f_ in (lam, mu):
            S = np.zeros_like(Q)
            np.add.at(S, E[:, 0], Q[E[:, 1]]); np.add.at(S, E[:, 1], Q[E[:, 0]])
            L = S / np.maximum(deg, 1)[:, None] - Q
            L = (L * N).sum(1, keepdims=True) * N              # normal component only
            Q = Q + f_ * wv * L * main[:, None]
    D = Q - P
    if (~main).any() and main.any():
        from mathutils.kdtree import KDTree
        mi = np.where(main)[0]; kd = KDTree(len(mi))
        for j, i in enumerate(mi): kd.insert(P[i], j)
        kd.balance()
        for i in np.where(~main)[0]:
            _, j, _ = kd.find(P[i]); D[i] = D[mi[j]]
    Q = P + D
    moved = 0
    if body_bvh is not None:
        NQ = normals(Q)
        for i in range(nv):
            loc, nrm, fi, dist = body_bvh.find_nearest(Vector(Q[i]), 0.03)
            if loc is None: continue
            side = (Vector(Q[i]) - loc).dot(nrm)
            # only shallow, same-facing contacts (closed full body -> well-defined normals, no spikes at mask edges)
            if -0.02 < side < clear and Vector(NQ[i]).dot(nrm) > 0.35:
                Q[i] = np.array(loc + nrm * clear); moved += 1
    for i, v in enumerate(me.vertices): v.co = Q[i]
    me.update()
    print("    smooth_cloth", ob.name, nv, "verts, mean shift %.1f mm, max %.1f mm, pushed out %d" %
          (1000 * np.linalg.norm(D, axis=1).mean(), 1000 * np.linalg.norm(D, axis=1).max(), moved))

def tri_count(ob):
    return sum(len(p.vertices) - 2 for p in ob.data.polygons)

def decimate_to(ob, target, merge=0.0, protect=None, sym=False):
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
        if sym: md.use_symmetry = True; md.symmetry_axis = "X"
        if protect and protect in ob.vertex_groups:
            # weight-0 (after invert) vertices are expensive to collapse -> the face keeps its detail
            md.vertex_group = protect; md.invert_vertex_group = True; md.vertex_group_factor = 6.0
        eval_to_mesh(ob)
        if tri_count(ob) >= cur * 0.97:
            md = ob.modifiers.new("dec", "DECIMATE"); md.decimate_type = "UNSUBDIV"; md.iterations = 1
            eval_to_mesh(ob)
        if tri_count(ob) >= cur * 0.97: break
    if protect and protect in ob.vertex_groups and tri_count(ob) > target * 1.2:
        # protected regions stalled the collapse: one softer pass (protection 1.0) to reach the mobile budget
        cur = tri_count(ob)
        # the protected set alone exceeds the budget -> gentle uniform pass (ratio >= 0.6 keeps fingers/face shape)
        md = ob.modifiers.new("dec", "DECIMATE"); md.ratio = max(0.6, target * 1.5 / cur); md.use_collapse_triangulate = True
        eval_to_mesh(ob)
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

def make_face_hair(body, coll, kind, card=False):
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
            ok = hw > 0.3 and front and 0.24 <= zr <= 0.36 and abs(cc.x) < 0.045 and cc.y < lo[1] + 0.045
        if not ok: kill.append(f)
    bmesh.ops.delete(bm, geom=kill, context="FACES")
    bmesh.ops.delete(bm, geom=[v for v in bm.verts if not v.link_faces], context="VERTS")
    bm.normal_update()
    if card:   # v10: painted into the atlas (analytic moustache shape), never exported as geometry
        bm.to_mesh(src.data); bm.free(); src.modifiers.clear(); eval_to_mesh(src)
        src.name = "CARD_" + kind; src["lo_z"] = float(lo[2]); src["h"] = float(h); src.hide_render = True
        return src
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
    """v10.2 (rev 3): relaxed natural half-grip. Each finger joint is flexed about its OWN local X axis and the sign
    is measured per joint (the one that moves the fingertip toward the palm side) - no guessed world axes, so no
    sideways-bent or backwards fingers. Moderate angles keep the fingers readable (no fused fist / mitten blob)."""
    bpy.context.view_layer.objects.active = rig
    bpy.ops.object.mode_set(mode="POSE")
    P = rig.pose.bones
    upd = bpy.context.view_layer.update
    GRIP = {"Index": (0.30, 0.42, 0.28), "Middle": (0.42, 0.55, 0.34), "Ring": (0.50, 0.62, 0.38), "Pinky": (0.58, 0.68, 0.42)}
    for side in ("Left", "Right"):
        pre = "mixamorig:%sHand" % side
        for bn in P:
            if bn.name.startswith(pre) and bn.name != pre:
                bn.rotation_mode = "XYZ"; bn.rotation_euler = (0, 0, 0)
        upd()
        hand = P[pre]
        d = (P[pre + "Middle1"].head - hand.head).normalized()
        a = (P[pre + "Index1"].head - P[pre + "Pinky1"].head).normalized()
        n = d.cross(a).normalized()
        if n.x * hand.head.x > 0: n = -n          # palms face the thighs in the A-pose -> palm normal toward midline
        log = []
        for f, angs in GRIP.items():
            tipb = P["%s%s3" % (pre, f)]
            for j, ang in zip((1, 2, 3), angs):
                pb = P["%s%s%d" % (pre, f, j)]
                best = None
                for ax in (0, 2):
                    for sg in (1.0, -1.0):
                        e = [0.0, 0.0, 0.0]; e[ax] = sg * ang; pb.rotation_euler = e; upd()
                        v = tipb.tail - pb.head
                        # toward the palm, and staying in the finger's plane (penalise sideways swing along a)
                        score = v.dot(n) - 0.6 * abs(v.dot(a) - (tipb.tail - pb.head).dot(a) * 0)
                        lat = abs((tipb.tail - P["%s%s1" % (pre, f)].head).dot(a))
                        score = v.dot(n) - 0.8 * lat
                        if best is None or score > best[0]: best = (score, ax, sg)
                e = [0.0, 0.0, 0.0]; e[best[1]] = best[2] * ang; pb.rotation_euler = e; upd()
                log.append("%s%d:%s%s" % (f[0], j, "+-"[best[2] < 0], "XZ"[best[1] // 2]))
        # thumb: light opposition toward the index middle joint (measured axis + sign per joint)
        target = P[pre + "Index2"].head.copy()
        for j, ang in ((1, 0.18), (2, 0.22), (3, 0.18)):
            pb = P["%sThumb%d" % (pre, j)]
            best = None
            for ax in (0, 1, 2):
                for sg in (1.0, -1.0):
                    e = [0.0, 0.0, 0.0]; e[ax] = sg * ang; pb.rotation_euler = e; upd()
                    dist = (P[pre + "Thumb3"].tail - target).length
                    if best is None or dist < best[0]: best = (dist, ax, sg)
            e = [0.0, 0.0, 0.0]; e[best[1]] = best[2] * ang; pb.rotation_euler = e; upd()
        print("  grip", side, " ".join(log))
    bpy.ops.object.mode_set(mode="OBJECT")
    upd()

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
    # v11.2: wrist/glove verts that carry shoulder/spine weight next to a hand weight stretch into spikes after the
    # A->T retarget (toigo glove cuff ships 50/50 RightHand+RightShoulder) -> move that weight to the forearm
    for hand, fore, far in ((9, 8, [6, 7, 0, 1, 2, 3, 4, 5]), (13, 12, [10, 11, 0, 1, 2, 3, 4, 5])):
        hv = VW[:, hand] > 0.15
        for k in far:
            VW[hv, fore] += VW[hv, k]; VW[hv, k] = 0.0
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
    sgi = ob.vertex_groups["skinflag"].index if "skinflag" in ob.vertex_groups else -1
    SK = np.zeros(len(me.vertices), np.float32)
    if sgi >= 0:
        for v in me.vertices:
            for g in v.groups:
                if g.group == sgi and g.weight > 0.5: SK[v.index] = 1.0
    W = VW[vid]
    top = np.argsort(-W, 1)[:, :4]
    tw = np.take_along_axis(W, top, 1); tw = tw / np.maximum(tw.sum(1, keepdims=True), 1e-6)
    bh = np.array([rig.data.bones[n].head_local for n in M22], np.float32)
    bt = np.array([rig.data.bones[n].tail_local for n in M22], np.float32)
    np.savez(path, pos=np.array(pos, np.float32), nrm=np.array(nrm, np.float32), uv=np.array(uvs, np.float32),
             idx=np.array(idx, np.int32), jnt=top.astype(np.float32), wgt=tw.astype(np.float32), bone_head=bh, bone_tail=bt,
             skin=SK[vid])
    print("  export", os.path.basename(path), len(pos), "verts", len(idx), "tris")
    return len(pos), len(idx)

# ------------------------------------------------------------------------------------------------ build one
BUDGET = {"body": 9200, "fedora01": 700, "suit": 5000, "helmet": 1000, "boots": 800, "hair": 1000, "eyes": 200,
          "gloves": 1600, "turban": 1100, "vest": 1100, "beard": 700, "moustache": 200, "shemagh": 720, "beret": 500}

# ------------------------------------------------------------------------------------------------ v11 body shape
_TGT_DIR = None
def _target_exists(name):
    global _TGT_DIR
    if _TGT_DIR is None:
        import glob
        _TGT_DIR = {os.path.basename(p)[:-len(".target.gz")] for p in glob.glob(os.path.expanduser(
            "~/.config/blender/4.2/extensions/user_default/mpfb/data/targets/*/*.target.gz"))}
    return name in _TGT_DIR

def body_targets(spec):
    """v11 (rev4): athletic, readable silhouettes. Men: V-taper, pecs, lats, delts, biceps/forearms, quads.
    Women: fuller bust, narrow waist, wider hips, fuller glutes, toned arms/thighs. Scaled by the hero's muscle value."""
    m = spec["muscle"]; k = 0.55 + 0.6 * max(0.0, min(1.0, m))
    t = []
    def both(n, v): t.extend([("l-" + n, v), ("r-" + n, v)])
    if spec["gender"] > 0.5:
        # rev5 (v11.3): balanced athletic build. Measured rev4: upper arm 46-56 cm vs forearm 26-31 / wrist 14-16 (real
        # athletic ratio forearm/upperarm ~0.83) -> lighter biceps/delts, fuller forearms/wrists/calves, less slab chest.
        t += [("torso-vshape-incr", 0.42 * k), ("torso-muscle-pectoral-incr", 0.42 * k), ("torso-muscle-dorsi-incr", 0.32 * k),
              ("measure-shoulder-dist-incr", 0.15 * k), ("neck-scale-horiz-incr", 0.20 * k), ("measure-waist-circ-decr", 0.18 * k),
              ("stomach-tone-incr", 0.5 * k), ("measure-wrist-circ-incr", 0.45), ("measure-calf-circ-incr", 0.25),
              ("stomach-pregnant-decr", 0.30)]
        both("upperarm-muscle-incr", 0.40 * k); both("upperarm-shoulder-muscle-incr", 0.38 * k); both("lowerarm-muscle-incr", 0.75 * k)
        both("lowerarm-scale-horiz-incr", 0.30); both("lowerarm-scale-depth-incr", 0.25)
        both("upperleg-muscle-incr", 0.45 * k); both("lowerleg-muscle-incr", 0.55 * k)
    else:
        # rev5: natural hourglass (rev4 waist/hip 0.58 -> ~0.70), shoulders a touch broader (the 40.5 cm soldier rig was
        # stretching rev4 shoulders by 26 %), fuller forearms/wrists/calves so limbs taper evenly.
        t += [("measure-bust-circ-incr", 0.28), ("breast-trans-up", 0.25), ("breast-point-incr", 0.12),
              ("measure-waist-circ-decr", 0.12), ("hip-scale-horiz-incr", 0.18), ("measure-hips-circ-incr", 0.12),
              ("buttocks-volume-incr", 0.30), ("stomach-tone-incr", 0.45), ("measure-shoulder-dist-incr", 0.50),
              ("measure-wrist-circ-incr", 0.40), ("measure-calf-circ-incr", 0.15)]
        both("upperarm-muscle-incr", 0.25 * k); both("upperarm-shoulder-muscle-incr", 0.25 * k)
        both("lowerarm-muscle-incr", 0.45 * k); both("lowerarm-scale-horiz-incr", 0.25)
        both("upperleg-muscle-incr", 0.25 * k); both("lowerleg-muscle-incr", 0.35 * k)
    out = [{"target": n, "value": round(min(1.0, v), 3)} for n, v in t if _target_exists(n)]
    miss = [n for n, _ in t if not _target_exists(n)]
    if miss: print("  body targets missing:", miss)
    return out

def build(spec):
    clear_scene()
    info = HumanService._create_default_human_info_dict()
    ra, rc, rf = spec["race"]
    info["phenotype"].update({"gender": spec["gender"], "age": spec["age"], "muscle": spec["muscle"], "weight": spec["weight"],
                              "height": spec["height"], "proportions": max(spec["prop"], 0.9),
                              "cupsize": 0.45 if spec["gender"] > 0.5 else 0.74, "firmness": 0.6 if spec["gender"] > 0.5 else 0.78,
                              "race": {"asian": ra, "caucasian": rc, "african": rf}})
    if not licence_ok("clothes", spec["suit"]): spec["suit"] = "male_worksuit01" if spec["gender"] > 0.5 else "female_casualsuit01"
    if not licence_ok("clothes", spec["boots"]): spec["boots"] = "shoes02"
    if spec["hair"] and not licence_ok("hair", spec["hair"]): spec["hair"] = "short02"
    clothes = ["%s/%s.mhclo" % (spec["suit"], spec["suit"]), "%s/%s.mhclo" % (spec["boots"], spec["boots"])]
    if spec.get("hat") and licence_ok("clothes", spec["hat"]): clothes.append("%s/%s.mhclo" % (spec["hat"], spec["hat"]))
    if spec["gloves"]: clothes.append("toigo_gloves_short/toigo_gloves_short.mhclo")
    proxy = "male_muscle_13290/male_muscle_13290.proxy" if spec["gender"] > 0.5 else "female_muscle_13442/female_muscle_13442.proxy"
    info.update({"rig": "mixamo", "eyes": "low-poly/low-poly.mhclo",
                 "hair": ("%s/%s.mhclo" % (spec["hair"], spec["hair"])) if (spec["hair"] and not spec["helmet"]) else "",
                 "proxy": proxy, "clothes": clothes,
                 "eyebrows": "%s/%s.mhclo" % (spec["brows"], spec["brows"]), "eyelashes": "", "teeth": "", "tongue": "",
                 "skin_mhmat": "%s/%s.mhmat" % (spec["skin"], spec["skin"]), "skin_material_type": "MAKESKIN",
                 "clothes_material_type": "MAKESKIN", "eyes_material_type": "MAKESKIN"})
    info["targets"] = body_targets(spec)
    print("  body targets", len(info["targets"]))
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
    for ms in suit.material_slots:
        if spec.get("camo"): recolor_fabric(ms.material, spec["camo"], 1.45, 6.0, sum(map(ord, spec["id"])) % 7)
        elif spec.get("suit_tint"): tint_material(ms.material, spec["suit_tint"], desat=True, gain=1.7)
    brow = find("eyebrow")
    if brow is not None: objs.remove(brow)
    for o in objs:
        if "helmet" in o.name and spec["helmet"]:
            for ms in o.material_slots: tint_material(ms.material, spec["helmet"], desat=True, gain=1.9)
        if spec["boots"] in o.name:
            for ms in o.material_slots: tint_material(ms.material, spec["boot_tint"], desat=True, gain=1.6)
        if spec["hair"] and spec["hair"] in o.name:
            for ms in o.material_slots: alpha_fill(ms.material)
            for ms in o.material_slots: tint_material(ms.material, (0.30, 0.24, 0.20), desat=True, gain=0.55)
        if spec.get("hat") and spec["hat"] in o.name:
            for ms in o.material_slots: tint_material(ms.material, (0.22, 0.17, 0.12), desat=True, gain=1.3)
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
    hb_lo, hb_hi, _ = head_box(eval_body)
    if spec["helmet"]: gear.append(make_helmet(eval_body, coll, spec["helmet"]))
    if "turban" in spec["extra"]: gear.append(make_turban(eval_body, coll, spec["turban"]))
    if "beret" in spec["extra"]: gear.append(make_beret(eval_body, coll, spec["beret"]))
    beard = make_face_hair(eval_body, coll, "beard", card=True) if "beard" in spec["extra"] else None
    mous = None
    if "beard" in spec["extra"] or "moustache" in spec["extra"]:
        mous = make_face_hair(eval_body, coll, "moustache", card=True)
    if "shemagh" in spec["extra"]: gear.append(make_shemagh(eval_body, coll, spec["shemagh"], rig))
    try:
        from mathutils.bvhtree import BVHTree
        _mw = eval_body.matrix_world
        full_bvh = BVHTree.FromPolygons([_mw @ v.co for v in eval_body.data.vertices], [p.vertices[:] for p in eval_body.data.polygons])
    except Exception as ex:
        full_bvh = None; print("  full body bvh failed", ex)
    bpy.data.objects.remove(eval_body, do_unlink=True)
    if spec["vest"]:
        sc = suit.copy(); sc.data = suit.data.copy(); coll.objects.link(sc); sc.modifiers.clear()
        gear += make_vest(sc, coll, spec["vest"], rig, spec["pack"])
        bpy.data.objects.remove(sc, do_unlink=True)
    for g in gear + [c for c in (mous, beard) if c is not None]:
        g.parent = rig
        am = g.modifiers.new("Armature", "ARMATURE"); am.object = rig; am.show_viewport = False
    # ---- curl fingers, then bake armature (grip pose) + masks into every mesh
    curl_fingers(rig)
    allm = objs + gear
    for o in allm:
        for md in o.modifiers:
            if md.type == "ARMATURE": md.show_viewport = True
    bpy.context.view_layer.update()
    # v11.2: posed (grip) full body, masks off -> reference surface for glove spike repair
    posed_bvh = None
    if any("gloves" in o.name for o in allm):
        try:
            from mathutils.bvhtree import BVHTree
            pb = body.copy(); pb.data = body.data.copy(); coll.objects.link(pb)
            for md in list(pb.modifiers):
                if md.type == "MASK": pb.modifiers.remove(md)
            bpy.context.view_layer.update()
            dg = bpy.context.evaluated_depsgraph_get(); pe = pb.evaluated_get(dg); pm = pe.to_mesh(); mw = pb.matrix_world
            posed_bvh = BVHTree.FromPolygons([mw @ v.co for v in pm.vertices], [q.vertices[:] for q in pm.polygons])
            pe.to_mesh_clear(); bpy.data.objects.remove(pb, do_unlink=True)
        except Exception as ex: print("  posed bvh failed", ex)
    for o in allm:
        eval_to_mesh(o)
        o.parent = None; o.matrix_world = Matrix.Identity(4)
    if posed_bvh is not None:
        for o in allm:
            if "gloves" in o.name:
                try: fix_spikes(o, posed_bvh)
                except Exception as ex: print("  fix_spikes failed", ex)
    for cd in (mous, beard):
        if cd is None: continue
        cd.modifiers["Armature"].show_viewport = True; bpy.context.view_layer.update()
        eval_to_mesh(cd); cd.parent = None; cd.matrix_world = Matrix.Identity(4)
    # ---- v10: brow (posed) kept aside for painting (never rendered / exported)
    if brow is not None:
        for md in brow.modifiers:
            if md.type == "ARMATURE": md.show_viewport = True
        bpy.context.view_layer.update()
        eval_to_mesh(brow); brow.parent = None; brow.matrix_world = Matrix.Identity(4); brow.hide_render = True
    bpy.data.objects.remove(basemesh, do_unlink=True)
    # ---- v11.1: smooth clothes surface (no lumps / dents) + clear the body
    try:
        from mathutils.bvhtree import BVHTree
        for o in allm:
            nm = o.name.lower()
            if o is suit: smooth_cloth(o, full_bvh)
            elif nm.startswith("vest"): smooth_cloth(o, None, iters=24)
    except Exception as ex: print("  smooth_cloth failed", ex)
    # ---- v10: darken the scalp wherever hair cards cover it (no skin showing through card gaps)
    hairo = [o for o in allm if spec["hair"] and spec["hair"] in o.name]
    # v10: push hair / headgear vertices that sit in or on the skin out to +3.5 mm (no fringe z-fighting blotches)
    try:
        from mathutils.bvhtree import BVHTree
        bvh_b = BVHTree.FromObject(body, bpy.context.evaluated_depsgraph_get())
        for o in allm:
            if o is body or not any(k in o.name.lower() for k in (spec["hair"] or "#", "turban", "helmet", "beret", "fedora", "shemagh", "cap")):
                continue
            mw = o.matrix_world; inv = mw.inverted(); moved = 0
            for v in o.data.vertices:
                w = mw @ v.co
                loc, nrm, fi, dist = bvh_b.find_nearest(w, 0.02)
                if loc is None: continue
                side = (w - loc).dot(nrm)
                if side < 0.0035:
                    v.co = inv @ (loc + nrm * 0.0035); moved += 1
            print("  pushed out", o.name, moved)
    except Exception as ex: print("  push-out failed", ex)
    if hairo:
        try: scalp_mask(body, hairo[0])
        except Exception as ex: print("  scalp mask failed", ex)
    # ---- high-poly copy for the normal-map bake
    his = []
    for o in allm:
        h = o.copy(); h.data = o.data.copy(); coll.objects.link(h); h.modifiers.clear()
        if o is body:
            sd = h.modifiers.new("sd", "SUBSURF"); sd.levels = 1; sd.render_levels = 1
            eval_to_mesh(h)
        his.append(h)
    bpy.ops.object.select_all(action="DESELECT")
    for h in his: h.select_set(True)
    bpy.context.view_layer.objects.active = his[0]
    bpy.ops.object.join()
    hi = his[0]; hi.name = "HI_" + spec["id"]
    for p in hi.data.polygons: p.use_smooth = True
    hi.hide_render = True
    # protect the face during body decimation
    # v10.2: hands + face keep their detail (fingers were collapsed into mittens); forearms decimate normally
    pidx = {vg.index for vg in body.vertex_groups if vg.name in ("mixamorig:Head", "mixamorig:Neck") or "Hand" in vg.name
            or "ForeArm" in vg.name or vg.name in ("mixamorig:LeftArm", "mixamorig:RightArm")
            or "UpLeg" in vg.name or vg.name in ("mixamorig:LeftLeg", "mixamorig:RightLeg")}   # v11.3: bare legs (shorts) collapsed to spikes   # v11: arms kept round (forearms collapsed)
    if pidx:
        pg = body.vertex_groups.new(name="protect")
        ids = [v.index for v in body.data.vertices if any(g.group in pidx and g.weight > 0.3 for g in v.groups)]
        pg.add(ids, 1.0, "REPLACE")
    # ---- decimate per part
    for o in allm:
        n = o.name.lower()
        cat = ("body" if o is body else "suit" if o is suit else "helmet" if "helmet" in n else "boots" if spec["boots"] in o.name
               else "eyes" if "low-poly" in n else "gloves" if "gloves" in n else "hair" if (spec["hair"] and spec["hair"] in n) else
               "vest" if n.startswith("vest") else n.split(".")[0])
        if n.startswith("pouch") or n.startswith("pack"): continue
        decimate_to(o, BUDGET.get(cat, 1500), merge=0.05 if cat == "helmet" else 0.0, protect="protect" if o is body else None,
                    sym=cat in ("body", "suit", "vest"))
        if cat == "gloves" and posed_bvh is not None:
            try: fix_spikes(o, posed_bvh)          # collapse decimation can throw a vertex off the hand
            except Exception as ex: print("  fix_spikes failed", ex)
    # ---- v11 complexion: tag every body-skin vertex (face, neck, arms, hands) before the join
    sg = body.vertex_groups.new(name="skinflag"); sg.add([v.index for v in body.data.vertices], 1.0, "REPLACE")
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
    ch["hi"] = hi.name; ch["brow"] = brow.name if brow is not None else ""
    ch["mous"] = mous.name if mous is not None else ""
    ch["beard"] = beard.name if beard is not None else ""
    ch["hb"] = [float(v) for v in hb_lo] + [float(v) for v in hb_hi]
    ch["facehair"] = ("beard" if "beard" in spec["extra"] else "") + ("moustache" if ("moustache" in spec["extra"] or "beard" in spec["extra"]) else "")
    return ch, rig

def scalp_mask(body, hair, col=(0.04, 0.032, 0.026)):
    from mathutils.bvhtree import BVHTree
    dg = bpy.context.evaluated_depsgraph_get()
    bvh = BVHTree.FromObject(hair, dg)
    me = body.data
    a = me.attributes.new("scalp", "FLOAT", "POINT")
    vals = [0.0] * len(me.vertices); n = 0
    for v in me.vertices:
        fwd = v.normal.y < -0.45              # face / forehead: visible, only mask if hair sits right on it
        hit = bvh.ray_cast(v.co + v.normal * 0.001, v.normal, 0.012 if fwd else 0.05)
        if hit[0] is None and not fwd:
            hit = bvh.find_nearest(v.co, 0.012)
        if hit[0] is not None: vals[v.index] = 1.0; n += 1
    a.data.foreach_set("value", vals)
    for ms in body.material_slots:
        nt, inp, src = base_color_link(ms.material)
        if nt is None: continue
        at = nt.nodes.new("ShaderNodeAttribute"); at.attribute_name = "scalp"
        m = nt.nodes.new("ShaderNodeMixRGB"); m.blend_type = "MIX"
        nt.links.new(at.outputs["Fac"], m.inputs["Fac"])
        if src is not None: nt.links.new(src, m.inputs["Color1"])
        else: m.inputs["Color1"].default_value = tuple(inp.default_value)
        m.inputs["Color2"].default_value = col + (1,)
        nt.links.new(m.outputs["Color"], inp)
    print("  scalp verts under hair:", n)

def scale_head_islands(ch, factor):
    """Give head islands (face, hair, headgear) `factor` x texel density before packing."""
    neck_z = None
    for o in bpy.data.objects:
        if o.type == "ARMATURE" and "mixamorig:Neck" in o.data.bones:
            neck_z = o.data.bones["mixamorig:Neck"].head_local.z; break
    if neck_z is None: return
    bm = bmesh.new(); bm.from_mesh(ch.data); bm.faces.ensure_lookup_table()
    uvl = bm.loops.layers.uv["atlas"]
    par = list(range(len(bm.faces)))
    def fd(a):
        while par[a] != a: par[a] = par[par[a]]; a = par[a]
        return a
    for e in bm.edges:
        lf = e.link_faces
        if len(lf) != 2: continue
        f1, f2 = lf
        u1 = {l.vert.index: l[uvl].uv for l in f1.loops}; u2 = {l.vert.index: l[uvl].uv for l in f2.loops}
        a0, a1 = e.verts[0].index, e.verts[1].index
        if (u1[a0] - u2[a0]).length < 1e-5 and (u1[a1] - u2[a1]).length < 1e-5:
            r1, r2 = fd(f1.index), fd(f2.index)
            if r1 != r2: par[r1] = r2
    groups = {}
    for f in bm.faces: groups.setdefault(fd(f.index), []).append(f)
    n = 0
    for g in groups.values():
        hz = sum(1 for f in g if f.calc_center_median().z > neck_z)
        if hz * 2 > len(g):
            n += 1
            for f in g:
                for l in f.loops: l[uvl].uv = l[uvl].uv * factor
    bm.to_mesh(ch.data); bm.free()
    print("  head islands scaled:", n)

def paint_face_hair(ch, final, beard):
    """Analytic moustache / beard painted on the head's own triangles (no cards, no seam holes)."""
    hb = list(ch["hb"]); lo = np.array(hb[:3]); hi = np.array(hb[3:])
    h = hi[2] - lo[2]; cy = (lo[1] + hi[1]) / 2; cx = (lo[0] + hi[0]) / 2
    rng = np.random.default_rng(11)
    def ss(e): e = np.clip(e, 0, 1); return e * e * (3 - 2 * e)
    def shape(P):
        x = P[..., 0] - cx; y = P[..., 1]; zr = (P[..., 2] - lo[2]) / h; ax = np.abs(x)
        front = ss((cy + 0.03 - y) / 0.02)
        u = ax / 0.036
        zc = 0.300 - 0.034 * u * u; t = 0.025 * (1.0 - 0.5 * np.minimum(u, 1))
        mous = ss((t - np.abs(zr - zc)) / 0.006) * ss((1.0 - u) / 0.12) * ss((lo[1] + 0.05 - y) / 0.01)
        if not beard: return mous
        # cheek line: diagonal from the moustache corner up to the ear; sideburn strip only near the ear
        ub = 0.300 + 0.115 * np.clip((ax - 0.030) / 0.040, 0, 1)
        ub = np.maximum(ub, 0.50 * ss((ax - 0.074) / 0.004))
        top = ss((ub - zr) / 0.045)
        bot = ss((zr + 0.03) / 0.05)
        mouth = ((x / 0.024) ** 2 + ((zr - 0.262) / 0.019) ** 2)
        mh = ss((mouth - 1.0) / 0.8)
        bd = top * bot * front * mh
        return np.maximum(bd, mous)
    me = ch.data; me.calc_loop_triangles()
    uvl = me.uv_layers["atlas"].data
    V = np.array([v.co[:] for v in me.vertices])
    H_, W_ = final.shape[:2]
    col = np.array((0.032, 0.026, 0.021), np.float32)
    zmin = lo[2] - 0.06; painted = 0
    for lt in me.loop_triangles:
        vi = list(lt.vertices); Pw = V[vi]
        if Pw[:, 2].min() < zmin or Pw[:, 2].max() > lo[2] + 0.6 * h: continue
        if np.abs(Pw[:, 0] - cx).max() > (hi[0] - lo[0]) * 0.65: continue
        A = np.array([(uvl[li].uv[0] * W_, uvl[li].uv[1] * H_) for li in lt.loops])
        x0, y0 = np.floor(A.min(0)).astype(int); x1, y1 = np.ceil(A.max(0)).astype(int)
        if x1 - x0 > 120 or y1 - y0 > 120: continue
        xs, ys = np.meshgrid(np.arange(x0, x1 + 1) + 0.5, np.arange(y0, y1 + 1) + 0.5)
        d = (A[1, 1] - A[2, 1]) * (A[0, 0] - A[2, 0]) + (A[2, 0] - A[1, 0]) * (A[0, 1] - A[2, 1])
        if abs(d) < 1e-9: continue
        l0 = ((A[1, 1] - A[2, 1]) * (xs - A[2, 0]) + (A[2, 0] - A[1, 0]) * (ys - A[2, 1])) / d
        l1 = ((A[2, 1] - A[0, 1]) * (xs - A[2, 0]) + (A[0, 0] - A[2, 0]) * (ys - A[2, 1])) / d
        l2 = 1 - l0 - l1
        m = (l0 >= -0.02) & (l1 >= -0.02) & (l2 >= -0.02)
        if not m.any(): continue
        P = l0[..., None] * Pw[0] + l1[..., None] * Pw[1] + l2[..., None] * Pw[2]
        # natural lip tint (MakeHuman lips read as a pale slab once the beard frames them)
        if beard:
            xm = P[..., 0] - cx; zm = (P[..., 2] - lo[2]) / h
            lip = ss(1.0 - ((xm / 0.021) ** 2 + ((zm - 0.262) / 0.013) ** 2)) * ss((cy + 0.03 - P[..., 1]) / 0.02) * m * 0.35
            if lip.max() > 0.01:
                pxl = np.clip(xs.astype(int), 0, W_ - 1); pyl = np.clip(ys.astype(int), 0, H_ - 1)
                for c, lc in enumerate((0.42, 0.20, 0.18)):
                    final[pyl, pxl, c] = final[pyl, pxl, c] * (1 - lip) + lc * lip
        sh = shape(P); r_ = rng.random(m.shape)
        # stippled falloff: dense core, sparse individual hairs at the edges (no hard cut-out border)
        al = np.clip((sh - 0.45 * r_) / 0.55, 0, 1) * m * 0.93
        if al.max() <= 0.01: continue
        px = np.clip(xs.astype(int), 0, W_ - 1); py = np.clip(ys.astype(int), 0, H_ - 1)
        for c in range(3):
            final[py, px, c] = final[py, px, c] * (1 - al) + col[c] * al
        painted += int((al > 0.3).sum())
    print("  face hair painted px:", painted)

def paint_brows(ch, brow, final, shape=None, col=(0.035, 0.027, 0.022), strength=0.88):
    """Project the MPFB eyebrow card onto the baked atlas (no alpha geometry at runtime)."""
    from mathutils.bvhtree import BVHTree
    from mathutils.geometry import barycentric_transform, intersect_point_tri
    img = None
    for ms in brow.material_slots:
        if ms.material and ms.material.use_nodes:
            for nd in ms.material.node_tree.nodes:
                if nd.type == "TEX_IMAGE" and nd.image is not None and nd.image.size[0] > 0: img = nd.image; break
        if img: break
    if img is None and shape is None: print("  no brow texture"); return
    if img is not None:
        bw, bh = img.size
        B = np.array(img.pixels[:], np.float32).reshape(bh, bw, 4)
    rng = np.random.default_rng(7)
    bm = bmesh.new(); bm.from_mesh(ch.data); bm.faces.ensure_lookup_table(); bm.verts.ensure_lookup_table()
    uvl = bm.loops.layers.uv["atlas"]
    bvh = BVHTree.FromBMesh(bm)
    H_, W_ = final.shape[:2]
    def atlas_uv(co):
        loc, nrm, fi, dist = bvh.find_nearest(co)
        if fi is None: return None
        f = bm.faces[fi]; ls = list(f.loops)
        for k in range(1, len(ls) - 1):
            a, b, c = ls[0], ls[k], ls[k + 1]
            if intersect_point_tri(loc, a.vert.co, b.vert.co, c.vert.co) or k == len(ls) - 2:
                uv = barycentric_transform(loc, a.vert.co, b.vert.co, c.vert.co,
                                           a[uvl].uv.to_3d(), b[uvl].uv.to_3d(), c[uvl].uv.to_3d())
                return (uv.x, uv.y)
        return None
    me = brow.data; me.calc_loop_triangles()
    buv = me.uv_layers.active.data if me.uv_layers.active is not None else None
    col = np.array(col, np.float32)
    painted = 0
    for lt in me.loop_triangles:
        A = []; T = []; Pw = []
        for li in lt.loops:
            co = me.vertices[me.loops[li].vertex_index].co
            r = atlas_uv(co)
            if r is None: break
            A.append((r[0] * W_, r[1] * H_)); T.append(tuple(buv[li].uv) if buv is not None else (0.0, 0.0)); Pw.append(tuple(co))
        if len(A) < 3: continue
        A = np.array(A); T = np.array(T)
        x0, y0 = np.floor(A.min(0)).astype(int); x1, y1 = np.ceil(A.max(0)).astype(int)
        if x1 - x0 > 80 or y1 - y0 > 80: continue           # seam-crossing triangle: skip
        xs, ys = np.meshgrid(np.arange(x0, x1 + 1) + 0.5, np.arange(y0, y1 + 1) + 0.5)
        d = (A[1, 1] - A[2, 1]) * (A[0, 0] - A[2, 0]) + (A[2, 0] - A[1, 0]) * (A[0, 1] - A[2, 1])
        if abs(d) < 1e-9: continue
        l0 = ((A[1, 1] - A[2, 1]) * (xs - A[2, 0]) + (A[2, 0] - A[1, 0]) * (ys - A[2, 1])) / d
        l1 = ((A[2, 1] - A[0, 1]) * (xs - A[2, 0]) + (A[0, 0] - A[2, 0]) * (ys - A[2, 1])) / d
        l2 = 1 - l0 - l1
        m = (l0 >= -0.01) & (l1 >= -0.01) & (l2 >= -0.01)
        if not m.any(): continue
        if shape is None:
            tu = l0 * T[0, 0] + l1 * T[1, 0] + l2 * T[2, 0]; tv = l0 * T[0, 1] + l1 * T[1, 1] + l2 * T[2, 1]
            bx = np.clip((tu % 1.0) * bw, 0, bw - 1).astype(int); by = np.clip((tv % 1.0) * bh, 0, bh - 1).astype(int)
            al = B[by, bx, 3] * m * strength
        else:
            Pw_ = np.array(Pw)
            px_ = l0 * Pw_[0, 0] + l1 * Pw_[1, 0] + l2 * Pw_[2, 0]; pz_ = l0 * Pw_[0, 2] + l1 * Pw_[1, 2] + l2 * Pw_[2, 2]
            al = shape(px_, pz_) * m * strength * (0.7 + 0.3 * rng.random(m.shape))
        px = np.clip(xs.astype(int), 0, W_ - 1); py = np.clip(ys.astype(int), 0, H_ - 1)
        for c in range(3):
            final[py, px, c] = final[py, px, c] * (1 - al) + col[c] * al
        painted += int(m.sum())
    bm.free()
    print("  brows painted px:", painted)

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
    bpy.ops.object.mode_set(mode="OBJECT")
    scale_head_islands(ch, 2.2)
    bpy.ops.object.mode_set(mode="EDIT"); bpy.ops.mesh.select_all(action="SELECT")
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
    set_targets(imgs["ao"]); sc.cycles.samples = 40
    bpy.ops.object.bake(type="AO", margin=12, margin_type="EXTEND", use_clear=True)
    # ---- v10 tangent-space normal map from the subdivided high-poly (muscle + face definition)
    hi = bpy.data.objects.get(ch.get("hi", ""))
    if hi is not None:
        nimg = bpy.data.images.new("%s_nrm" % cid, ATLAS, ATLAS, alpha=False)
        nimg.colorspace_settings.name = "Non-Color"
        set_targets(nimg); sc.cycles.samples = 1; hi.hide_render = False
        bpy.ops.object.select_all(action="DESELECT"); hi.select_set(True); ch.select_set(True)
        bpy.context.view_layer.objects.active = ch
        try:
            bpy.ops.object.bake(type="NORMAL", normal_space="TANGENT", use_selected_to_active=True, cage_extrusion=0.012,
                                max_ray_distance=0.035, margin=12, margin_type="EXTEND", use_clear=True)
            nimg.filepath_raw = os.path.join(OUT, cid + "_nrm.png"); nimg.file_format = "PNG"; nimg.save()
            print("  baked normal map")
        except Exception as ex:
            print("  normal bake failed", ex)
        bpy.data.objects.remove(hi, do_unlink=True)
        bpy.ops.object.select_all(action="DESELECT"); ch.select_set(True)
    col = np.array(imgs["col"].pixels[:], np.float32).reshape(ATLAS, ATLAS, 4)
    ao = np.array(imgs["ao"].pixels[:], np.float32).reshape(ATLAS, ATLAS, 4)
    final = col.copy(); final[..., :3] = col[..., :3] * (0.42 + 0.58 * ao[..., :3])
    brow = bpy.data.objects.get(ch.get("brow", ""))
    if brow is not None:
        try: paint_brows(ch, brow, final)
        except Exception as ex: print("  brow paint failed", ex)
        bpy.data.objects.remove(brow, do_unlink=True)
    for nm in ("mous", "beard"):
        o = bpy.data.objects.get(ch.get(nm, ""))
        if o is not None: bpy.data.objects.remove(o, do_unlink=True)
    fh = ch.get("facehair", "")
    if fh:
        try: paint_face_hair(ch, final, "beard" in fh)
        except Exception as ex: print("  face hair paint failed", ex)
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
