import os, io, struct, math, subprocess
import numpy as np
from scipy import ndimage, signal
import pygltflib, trimesh
from PIL import Image, ImageDraw, ImageFilter, ImageEnhance

OUT_DIR = "/workspaces/GX-DeadZone-3D/assets"
RAW_DIR = "/workspaces/GX-DeadZone-3D/res/raw"
os.makedirs(f"{OUT_DIR}/models", exist_ok=True)
os.makedirs(f"{OUT_DIR}/textures", exist_ok=True)
os.makedirs(f"{OUT_DIR}/ui", exist_ok=True)
os.makedirs(RAW_DIR, exist_ok=True)

def save_static_gxm(path, pos, nrm, col, uv):
    # Static mesh format (magic = 0x4D585453 "STXM", 11 floats/vert: pos3, nrm3, col3, uv2)
    verts11 = np.hstack([pos, nrm, col, uv]).astype("<f4")
    with open(path, "wb") as f:
        f.write(struct.pack("<II", 0x4D585453, len(verts11)))
        f.write(verts11.tobytes())
    print(f"  -> {os.path.basename(path)}: {len(verts11)//3} tris ({os.path.getsize(path)//1024} KB)")

# ==============================================================================
# [2/5] BAKE REAL QUATERNIUS 3D WEAPONS, KENNEY 3D VEHICLES & TROPICAL TREES!
# ==============================================================================
print("[2/5] Baking 5 Real Quaternius 3D Firearms, 2 Kenney 3D Vehicles & Bermuda Trees...")

GUN_DIR = "/tmp/raw_assets/guns_pack/Ultimate Gun Pack - July 2019/OBJ"

def parse_obj_with_materials(obj_path, palette_fn):
    mtl_kd = {}
    mtl_file = obj_path[:-4] + ".mtl"
    if os.path.exists(mtl_file):
        cm = None
        with open(mtl_file) as f:
            for ln in f:
                sp = ln.strip().split()
                if not sp: continue
                if sp[0] == "newmtl": cm = sp[1]
                elif sp[0] == "Kd" and cm: mtl_kd[cm] = [float(sp[1]), float(sp[2]), float(sp[3])]
    vs, vns, out_p, out_n, out_c = [], [], [], [], []
    cur_m = "default"
    with open(obj_path) as f:
        for ln in f:
            sp = ln.strip().split()
            if not sp: continue
            if sp[0] == "v": vs.append([float(sp[1]), float(sp[2]), float(sp[3])])
            elif sp[0] == "vn": vns.append([float(sp[1]), float(sp[2]), float(sp[3])])
            elif sp[0] == "usemtl": cur_m = sp[1]
            elif sp[0] == "f":
                toks = [t.split("/") for t in sp[1:]]
                vi = [int(t[0])-1 for t in toks]
                ni = [int(t[2])-1 if len(t)>2 and t[2] else -1 for t in toks]
                kd = mtl_kd.get(cur_m, [0.25, 0.27, 0.30])
                col = palette_fn(cur_m, kd)
                for k in range(1, len(vi)-1):
                    p0, p1, p2 = vs[vi[0]], vs[vi[k]], vs[vi[k+1]]
                    fn = np.cross(np.subtract(p1, p0), np.subtract(p2, p0))
                    fn = fn / (np.linalg.norm(fn) + 1e-9)
                    for idx_v, idx_n in [(vi[0], ni[0]), (vi[k], ni[k]), (vi[k+1], ni[k+1])]:
                        out_p.append(vs[idx_v])
                        out_n.append(vns[idx_n] if (idx_n >= 0 and idx_n < len(vns)) else fn)
                        out_c.append(col)
    return np.array(out_p, dtype=np.float32), np.array(out_n, dtype=np.float32), np.array(out_c, dtype=np.float32)

def build_gun(w_idx, main_obj, target_len, grip_z_offset, pal_fn, extra_objs=()):
    p, n, c = parse_obj_with_materials(f"{GUN_DIR}/{main_obj}", pal_fn)
    # Orient +X -> +Z: new_x = -z, new_y = y, new_z = x
    sc = target_len / (p[:,0].max() - p[:,0].min())
    mnx = p[:,0].min()
    gp = np.column_stack([-p[:,2]*sc, p[:,1]*sc, (p[:,0]-mnx)*sc + grip_z_offset]).astype(np.float32)
    gn = np.column_stack([-n[:,2], n[:,1], n[:,0]]).astype(np.float32)
    gn /= (np.linalg.norm(gn, axis=1, keepdims=True) + 1e-8)

    for ex_obj, ex_len, off_xyz, ex_col in extra_objs:
        ep, en, _ = parse_obj_with_materials(f"{GUN_DIR}/{ex_obj}", lambda m,k: ex_col)
        esc = ex_len / (ep[:,0].max() - ep[:,0].min())
        emnx = ep[:,0].min()
        egp = np.column_stack([-ep[:,2]*esc + off_xyz[0], ep[:,1]*esc + off_xyz[1], (ep[:,0]-emnx)*esc + off_xyz[2]]).astype(np.float32)
        egn = np.column_stack([-en[:,2], en[:,1], en[:,0]]).astype(np.float32)
        egn /= (np.linalg.norm(egn, axis=1, keepdims=True) + 1e-8)
        ec = np.full_like(egp, ex_col)
        gp = np.vstack([gp, egp]); gn = np.vstack([gn, egn]); c = np.vstack([c, ec])

    # Bake subtle vertical AO gradient so gun crevices pop in 3D!
    ao = np.clip(0.78 + 0.28 * ((gp[:,1] - gp[:,1].min()) / (np.ptp(gp[:,1]) + 1e-5)), 0.72, 1.08)[:,None]
    uv = np.zeros((len(gp), 2), dtype=np.float32)
    save_static_gxm(f"{OUT_DIR}/models/gun_{w_idx}.gxm", gp, gn, np.clip(c * ao, 0.05, 1.0), uv)
    return gp, gn, np.clip(c * ao, 0.05, 1.0)

# 0: G18 Tactical Pistol (Gunmetal slide + Matte Polymer grip)
g0 = build_gun(0, "Pistol_2.obj", 0.30, 0.14,
    lambda m, kd: [0.30, 0.34, 0.40] if sum(kd)>0.3 else [0.16, 0.17, 0.20])

# 1: M1887 / Pump Tactical Shotgun (Rich Walnut Wood + Blued Steel)
g1 = build_gun(1, "Shotgun_1.obj", 0.84, 0.00,
    lambda m, kd: [0.58, 0.34, 0.17] if ("Wood" in m or kd[0]>kd[2]*1.15) else [0.26, 0.29, 0.34])

# 2: MP40 / SMG (Obsidian + Cobra Gold Trim)
g2 = build_gun(2, "SubmachineGun_3.obj", 0.64, 0.04,
    lambda m, kd: [0.88, 0.68, 0.18] if sum(kd)>0.45 else [0.22, 0.24, 0.29])

# 3: SCAR-L Assault Rifle + Holographic Optic!
g3 = build_gun(3, "AssaultRifle2_2.obj", 0.82, 0.00,
    lambda m, kd: [0.76, 0.65, 0.44] if sum(kd)>0.28 else [0.20, 0.22, 0.26],
    extra_objs=[("Accessories/Scope_1.obj", 0.14, (0.0, 0.115, 0.26), [0.18, 0.20, 0.24])])

# 4: AWM Arctic Bolt-Action Sniper + 8x Telescopic Scope + Bipod!
g4 = build_gun(4, "SniperRifle_1.obj", 1.08, -0.02,
    lambda m, kd: [0.25, 0.40, 0.26] if sum(kd)>0.25 else [0.18, 0.20, 0.24],
    extra_objs=[
        ("Accessories/Scope_3.obj", 0.28, (0.0, 0.115, 0.25), [0.15, 0.17, 0.21]),
        ("Accessories/Bipod.obj",   0.18, (0.0, -0.05, 0.66), [0.16, 0.18, 0.20])
    ])
gun_renders = [g0, g1, g2, g3, g4]

# ---- Bake Kenney 3D Vehicles (suv.glb = 4x4 Jeep, truckFlat.glb = Monster Pickup, wheelTruck.glb = Wheel) ----
CAR_DIR = "/tmp/raw_assets/3d_car_sphere/assets/GLTF format"

def bake_glb_vehicle(glb_path, out_name, target_len, exclude_wheels=True, custom_recolor=None):
    scene = trimesh.load(glb_path, force="scene")
    pts, nrms, cols = [], [], []
    for node_name in scene.graph.nodes_geometry:
        if exclude_wheels and "wheel" in node_name.lower():
            continue
        mat4, geom_name = scene.graph[node_name]
        geom = scene.geometry[geom_name].copy()
        geom.apply_transform(mat4)
        # Extract material baseColorFactor or texture color!
        fc = np.full((len(geom.faces), 3), [0.45, 0.48, 0.52], dtype=np.float32)
        if hasattr(geom.visual, "to_color"):
            try:
                cv = geom.visual.to_color()
                if cv.vertex_colors is not None and len(cv.vertex_colors) == len(geom.vertices):
                    vc = cv.vertex_colors[:, :3].astype(np.float32) / 255.0
                    fc = (vc[geom.faces[:,0]] + vc[geom.faces[:,1]] + vc[geom.faces[:,2]]) / 3.0
            except Exception:
                pass
        if custom_recolor is not None:
            fc = custom_recolor(node_name, geom_name, fc)
        v = geom.vertices.astype(np.float32)
        f = geom.faces
        p0, p1, p2 = v[f[:,0]], v[f[:,1]], v[f[:,2]]
        fn = np.cross(p1 - p0, p2 - p0)
        fn /= (np.linalg.norm(fn, axis=1, keepdims=True) + 1e-8)
        tri_p = np.empty((len(f)*3, 3), dtype=np.float32)
        tri_n = np.empty((len(f)*3, 3), dtype=np.float32)
        tri_c = np.empty((len(f)*3, 3), dtype=np.float32)
        tri_p[0::3] = p0; tri_p[1::3] = p1; tri_p[2::3] = p2
        tri_n[0::3] = fn; tri_n[1::3] = fn; tri_n[2::3] = fn
        tri_c[0::3] = fc; tri_c[1::3] = fc; tri_c[2::3] = fc
        pts.append(tri_p); nrms.append(tri_n); cols.append(tri_c)

    P = np.vstack(pts); N = np.vstack(nrms); C = np.vstack(cols)
    # Kenney cars face -Z or +Z along longest horizontal axis; center X/Z and scale to target_len!
    ext_z = np.ptp(P[:,2]); ext_x = np.ptp(P[:,0])
    if ext_x > ext_z:
        P = np.column_stack([-P[:,2], P[:,1], P[:,0]])
        N = np.column_stack([-N[:,2], N[:,1], N[:,0]])
    # Kenney cars face -Z by default; flip 180 around Y so headlights face +Z!
    P = np.column_stack([-P[:,0], P[:,1], -P[:,2]])
    N = np.column_stack([-N[:,0], N[:,1], -N[:,2]])
    sc = target_len / np.ptp(P[:,2])
    cx = 0.5*(P[:,0].min() + P[:,0].max())
    cz = 0.5*(P[:,2].min() + P[:,2].max())
    P[:,0] = (P[:,0] - cx) * sc
    P[:,1] = (P[:,1] - P[:,1].min()) * sc + (0.26 if exclude_wheels else 0.0)
    P[:,2] = (P[:,2] - cz) * sc
    if not exclude_wheels:
        # Center wheel at (0,0,0)!
        P[:,1] -= 0.5*(P[:,1].min() + P[:,1].max())
    uv = np.zeros((len(P), 2), dtype=np.float32)
    save_static_gxm(f"{OUT_DIR}/models/{out_name}", P, N, C, uv)

def jeep_palette(nd, gm, fc):
    # Recolor green/orange body panels into badass Military Olive-Khaki + Tinted Glass + Gold Headlights!
    out = fc.copy()
    for i in range(len(out)):
        r, g, b = out[i]
        if g > r*0.8 and r > 0.45 and b < 0.45: # body paint -> Tactical Olive Khaki!
            out[i] = [0.30, 0.37, 0.25]
        elif b > r*1.12 and b > 0.65: # windows -> glossy dark smoked cyan tint!
            out[i] = [0.22, 0.36, 0.48]
    return out

def pickup_palette(nd, gm, fc):
    out = fc.copy()
    for i in range(len(out)):
        r, g, b = out[i]
        if max(r,g,b) - min(r,g,b) > 0.18 and b < 0.65: # body paint -> Electric Racing Cobalt-Blue!
            out[i] = [0.14, 0.42, 0.86]
        elif b > r*1.12 and b > 0.65:
            out[i] = [0.20, 0.32, 0.45]
    return out

bake_glb_vehicle(f"{CAR_DIR}/suv.glb", "veh_jeep.gxm", 3.65, exclude_wheels=True, custom_recolor=jeep_palette)
bake_glb_vehicle(f"{CAR_DIR}/truckFlat.glb", "veh_pickup.gxm", 4.10, exclude_wheels=True, custom_recolor=pickup_palette)
bake_glb_vehicle(f"{CAR_DIR}/wheelTruck.glb", "veh_wheel.gxm", 0.82, exclude_wheels=False)

# ---- Bake Real Tropical Bermuda Palm Tree, Spreading Oak Tree & Military Supply Crate! ----
def bake_obj_prop(obj_path, out_name, target_height, color_fn):
    p, n, c = parse_obj_with_materials(obj_path, color_fn)
    sc = target_height / (np.ptp(p[:,1]) + 1e-6)
    cx = 0.5*(p[:,0].min() + p[:,0].max())
    cz = 0.5*(p[:,2].min() + p[:,2].max())
    P = np.column_stack([(p[:,0]-cx)*sc, (p[:,1]-p[:,1].min())*sc, (p[:,2]-cz)*sc]).astype(np.float32)
    # Smooth canopy shading gradient (brighter sunlit crown, shaded trunk base!)
    h01 = P[:,1] / (target_height + 1e-5)
    ao = (0.72 + 0.36 * h01)[:,None]
    uv = np.zeros((len(P), 2), dtype=np.float32)
    save_static_gxm(f"{OUT_DIR}/models/{out_name}", P, n, np.clip(c * ao, 0.06, 1.0), uv)

bake_obj_prop("/tmp/raw_assets/palm_pack/palm_dual_bend.obj", "prop_palm.gxm", 5.8,
    lambda m, kd: [0.22, 0.58, 0.20] if (kd[1] > kd[0] or "leaf" in m.lower() or "frond" in m.lower() or "green" in m.lower()) else [0.46, 0.32, 0.20])

bake_obj_prop("/tmp/raw_assets/trees_pack/dist/obj_mtl/tree-spreading.obj", "prop_tree.gxm", 5.4,
    lambda m, kd: [0.20, 0.54, 0.19] if kd[1] >= kd[0]*0.95 else [0.40, 0.27, 0.17])

bake_obj_prop("/tmp/raw_assets/crate_pack/weapon_box.obj", "prop_crate.gxm", 0.78,
    lambda m, kd: [0.30, 0.36, 0.24] if sum(kd)>0.2 else [0.18, 0.20, 0.22])

# ==============================================================================
# [3/5] BAKE 4 1024x1024 CHARACTER SKINS + 12 HIGH-RES 512x512 WORLD TEXTURES!
# ==============================================================================
print("[3/5] Baking 4x 1024x1024 Character Uniforms (UV-seam dilated!) + 12x 512x512 PBR World Textures...")

g_sol = pygltflib.GLTF2().load("/tmp/raw_assets/Soldier.glb")
blob_sol = g_sol.binary_blob()
bv_diff = g_sol.bufferViews[g_sol.images[1].bufferView]
bv_norm = g_sol.bufferViews[g_sol.images[0].bufferView]
diff_im = Image.open(io.BytesIO(blob_sol[bv_diff.byteOffset:bv_diff.byteOffset+bv_diff.byteLength])).convert("RGB")
norm_im = Image.open(io.BytesIO(blob_sol[bv_norm.byteOffset:bv_norm.byteOffset+bv_norm.byteLength])).convert("RGB")

diff_np = np.asarray(diff_im, dtype=np.float32) / 255.0
norm_np = np.asarray(norm_im, dtype=np.float32) / 255.0

# Dilate black UV background margins (< 0.04) so bilinear mipmaps NEVER bleed dark seam lines!
mask_bg = (diff_np.max(axis=2) < 0.045)
_, nearest_idx = ndimage.distance_transform_edt(mask_bg, return_indices=True)
diff_clean = diff_np[nearest_idx[0], nearest_idx[1]].copy()

# Bake crisp micro-relief from Soldier's 1024x1024 Normal Map right into the albedo AO/cavity detail!
nx = norm_np[:,:,0]*2.0 - 1.0
ny = norm_np[:,:,1]*2.0 - 1.0
nz = norm_np[:,:,2]*2.0 - 1.0
micro_light = np.clip(0.84 + 0.24 * (nx*0.3 + ny*0.5 + nz*0.8), 0.72, 1.16)[:,:,None]
base_albedo = np.clip(diff_clean * micro_light, 0.0, 1.0)

# Armor plates are warm tan (high luminance, low saturation); dark fabric/straps are low luminance.
lum = 0.299*base_albedo[:,:,0] + 0.587*base_albedo[:,:,1] + 0.114*base_albedo[:,:,2]
armor_mask = np.clip((lum - 0.28) / 0.25, 0.0, 1.0)[:,:,None]

outfits = [
    # 0: Player Hero — Obsidian Carbon-Black & Free Fire Gold Spec-Ops + Glowing Gold Visor!
    ("char_0.jpg", [0.22, 0.23, 0.27], [0.96, 0.74, 0.16], [1.0, 0.78, 0.18]),
    # 1: Rusher Squad — Crimson Viper Assault + Glowing Red Visor!
    ("char_1.jpg", [0.78, 0.17, 0.19], [0.16, 0.17, 0.20], [1.0, 0.22, 0.18]),
    # 2: Striker Squad — Urban Cobalt SWAT + Glowing Cyan Visor!
    ("char_2.jpg", [0.20, 0.42, 0.78], [0.18, 0.20, 0.25], [0.20, 0.86, 1.0]),
    # 3: Breacher / Commander — Desert Olive Commando + Amber Tactical Visor!
    ("char_3.jpg", [0.44, 0.48, 0.32], [0.22, 0.20, 0.16], [0.98, 0.62, 0.14]),
]
for fname, armor_tint, strap_tint, visor_col in outfits:
    tinted_armor = lum[:,:,None] * np.array(armor_tint, dtype=np.float32) * 1.45
    tinted_dark  = base_albedo * np.array(strap_tint, dtype=np.float32) * 2.2
    c_out = base_albedo * 0.22 + (tinted_armor * armor_mask + tinted_dark * (1.0 - armor_mask)) * 0.78
    # Paint glowing visor corner (uv = 0.015, 0.985 -> rows 980..1024, cols 0..48)
    c_out[980:1024, 0:48] = visor_col
    c_out = np.clip(c_out, 0.0, 1.0)
    Image.fromarray((c_out * 255).astype(np.uint8)).save(f"{OUT_DIR}/textures/{fname}", quality=92)

# Fast tileable 512x512 multi-octave FBM noise generator using FFT!
S = 512
def tileable_fbm(seed, octaves=5, persistence=0.55):
    rng = np.random.default_rng(seed)
    acc = np.zeros((S, S), dtype=np.float32)
    amp = 1.0
    tot = 0.0
    for o in range(octaves):
        freq = 2 ** (o + 2)
        small = rng.standard_normal((freq, freq)).astype(np.float32)
        up = np.asarray(Image.fromarray(small).resize((S, S), Image.BICUBIC), dtype=np.float32)
        acc += up * amp
        tot += amp
        amp *= persistence
    acc /= tot
    acc = (acc - acc.min()) / (np.ptp(acc) + 1e-6)
    return acc

def bake_bump_shade(col_img, height_map, strength=2.2):
    gy, gx = np.gradient(height_map)
    shade = np.clip(1.0 + (-gx * 0.6 - gy * 0.8) * strength, 0.72, 1.28)[:,:,None]
    return np.clip(col_img * shade, 0.0, 1.0)

yy, xx = np.mgrid[0:S, 0:S].astype(np.float32)

# Tex 1: Warm Sunlit Mediterranean Pochinok Stucco + Stone Plinth & Crown Molding
n1 = tileable_fbm(101)
t1 = np.zeros((S, S, 3), dtype=np.float32)
t1[:] = [0.93, 0.84, 0.67]
t1 += (n1[:,:,None] - 0.5) * 0.11
plinth = (yy > S * 0.86)
t1[plinth] = np.array([0.48, 0.45, 0.41]) + (n1[plinth,None] - 0.5) * 0.14
trim = (yy < S * 0.05) | ((yy > S * 0.83) & (yy <= S * 0.86))
t1[trim] = [0.97, 0.96, 0.93]
t1 = bake_bump_shade(t1, n1, 1.8)
Image.fromarray((t1*255).astype(np.uint8)).save(f"{OUT_DIR}/textures/tex_1.jpg", quality=92)

# Tex 2: Coastal Cape-Town Azure Stucco + Crisp White Wainscoting
n2 = tileable_fbm(202)
t2 = np.zeros((S, S, 3), dtype=np.float32)
t2[:] = [0.52, 0.74, 0.90]
t2 += (n2[:,:,None] - 0.5) * 0.10
t2[yy > S * 0.86] = [0.44, 0.48, 0.53]
t2[(yy < S * 0.05) | ((yy > S * 0.83) & (yy <= S * 0.86))] = [0.97, 0.98, 1.0]
t2 = bake_bump_shade(t2, n2, 1.8)
Image.fromarray((t2*255).astype(np.uint8)).save(f"{OUT_DIR}/textures/tex_2.jpg", quality=92)

# Tex 3: Ribbed Factory Industrial Steel + Hazard Baseboard
n3 = tileable_fbm(303)
rib = np.sin(xx / 32.0 * 2 * math.pi) * 0.10
t3 = np.zeros((S, S, 3), dtype=np.float32) + np.array([0.46, 0.50, 0.56]) + rib[:,:,None] + (n3[:,:,None]-0.5)*0.07
haz = yy > S * 0.90
stripe = (((xx + yy) // 24) % 2 == 0) & haz
t3[haz] = [0.16, 0.17, 0.19]
t3[stripe] = [0.92, 0.70, 0.12]
Image.fromarray((np.clip(t3,0,1)*255).astype(np.uint8)).save(f"{OUT_DIR}/textures/tex_3.jpg", quality=92)

# Tex 4: Peak Villa Weathered Terracotta Brick + Recessed Mortar AO!
n4 = tileable_fbm(404)
row = (yy // 32).astype(np.int32)
by = yy % 32
bx = (xx + (row % 2) * 32) % 64
col_id = ((xx + (row % 2) * 32) // 64).astype(np.int32)
mortar = (by < 4) | (bx < 4)
brick_var = ((col_id * 37 + row * 17) % 19 - 9) / 90.0
t4 = np.zeros((S, S, 3), dtype=np.float32)
t4[:,:,0] = 0.70 + brick_var + (n4-0.5)*0.10
t4[:,:,1] = 0.31 + brick_var*0.5 + (n4-0.5)*0.07
t4[:,:,2] = 0.24 + brick_var*0.3 + (n4-0.5)*0.06
t4[mortar] = np.array([0.82, 0.80, 0.76]) + (n4[mortar,None]-0.5)*0.06
h4 = np.where(mortar, 0.2, 0.8 + n4*0.2)
t4 = bake_bump_shade(t4, h4, 2.5)
Image.fromarray((t4*255).astype(np.uint8)).save(f"{OUT_DIR}/textures/tex_4.jpg", quality=92)

# Tex 5: Polished Hardwood Planks (2nd-floor interiors & staircases)
n5 = tileable_fbm(505, octaves=6)
grain = np.asarray(Image.fromarray(n5).resize((S, S//4), Image.BICUBIC).resize((S, S), Image.BICUBIC))
plank = (yy // 64).astype(np.int32)
seam = (yy % 64 < 3) | ((xx + plank * 137) % 256 < 3)
tone = ((plank * 29) % 11 - 5) / 80.0
t5 = np.dstack([0.66 + tone + (grain-0.5)*0.16, 0.45 + tone*0.8 + (grain-0.5)*0.12, 0.27 + tone*0.5 + (grain-0.5)*0.08])
t5[seam] = [0.24, 0.15, 0.09]
Image.fromarray((np.clip(t5,0,1)*255).astype(np.uint8)).save(f"{OUT_DIR}/textures/tex_5.jpg", quality=92)

# Tex 6: Architectural Concrete Panels & Balusters
n6 = tileable_fbm(606)
t6 = np.dstack([0.74 + (n6-0.5)*0.12]*3)
t6[(xx % 128 < 3) | (yy % 128 < 3)] *= 0.82
t6 = bake_bump_shade(t6, n6, 1.9)
Image.fromarray((t6*255).astype(np.uint8)).save(f"{OUT_DIR}/textures/tex_6.jpg", quality=92)

# Tex 7: Corrugated Cargo Container (Crimson-Orange)
n7 = tileable_fbm(707)
rib7 = np.cos(xx / 20.0 * 2 * math.pi) * 0.12
t7 = np.dstack([0.78 + rib7, 0.28 + rib7*0.5, 0.16 + rib7*0.3]) + (n7[:,:,None]-0.5)*0.06
Image.fromarray((np.clip(t7,0,1)*255).astype(np.uint8)).save(f"{OUT_DIR}/textures/tex_7.jpg", quality=92)

# Tex 8: Translucent Glowing Hexagonal Crystal Gloo Wall (PNG with Alpha!)
n8 = tileable_fbm(808)
r_hex = (yy // 36).astype(np.int32)
hx = (xx + (r_hex % 2) * 21) % 42 - 21
hy = (yy % 36) - 18
hd = np.maximum(np.abs(hx), np.abs(hx)*0.5 + np.abs(hy)*0.866)
hex_edge = np.clip((hd - 15.5) / 3.0, 0.0, 1.0)
t8 = np.zeros((S, S, 4), dtype=np.float32)
t8[:,:,0] = 0.12 + hex_edge * 0.68 + n8 * 0.12
t8[:,:,1] = 0.72 + hex_edge * 0.28 + n8 * 0.08
t8[:,:,2] = 0.96 + hex_edge * 0.04
t8[:,:,3] = 0.86 + hex_edge * 0.14
Image.fromarray((np.clip(t8,0,1)*255).astype(np.uint8), "RGBA").save(f"{OUT_DIR}/textures/tex_8.png")

# Tex 9: Lush Multi-Layered Sunlit Bermuda Meadow Grass!
n9a = tileable_fbm(909, octaves=6)
n9b = tileable_fbm(919, octaves=4)
blades = np.random.default_rng(929).uniform(-0.05, 0.06, (S, S)).astype(np.float32)
t9 = np.zeros((S, S, 3), dtype=np.float32)
t9[:,:,0] = 0.26 + n9a * 0.16 + (1.0 - n9b) * 0.08 + blades * 0.6
t9[:,:,1] = 0.50 + n9a * 0.22 + n9b * 0.08 + blades
t9[:,:,2] = 0.17 + n9a * 0.10 + blades * 0.4
t9 = bake_bump_shade(t9, n9a * 0.6 + blades * 0.4, 1.5)
Image.fromarray((t9*255).astype(np.uint8)).save(f"{OUT_DIR}/textures/tex_9.jpg", quality=92)

# Tex 10: Weathered Asphalt Highway with Painted Yellow Dashes & Tire Wear!
n10 = tileable_fbm(1010, octaves=6)
grit = np.random.default_rng(1020).uniform(-0.04, 0.04, (S, S)).astype(np.float32)
wear = np.exp(-((xx - S*0.30)**2)/(2*45**2)) + np.exp(-((xx - S*0.70)**2)/(2*45**2))
t10 = np.dstack([0.24 + n10*0.08 - wear*0.03 + grit]*3)
t10[:,:,2] += 0.02
shoulder = ((xx >= 22) & (xx <= 34)) | ((xx >= S-35) & (xx <= S-23))
t10[shoulder] = np.array([0.88, 0.89, 0.90]) + grit[shoulder,None]
center_dash = (np.abs(xx - S*0.5) <= 7) & ((yy % 128) < 76)
t10[center_dash] = np.array([0.96, 0.76, 0.14]) + grit[center_dash,None]
Image.fromarray((np.clip(t10,0,1)*255).astype(np.uint8)).save(f"{OUT_DIR}/textures/tex_10.jpg", quality=92)

# Tex 11: Warm Terracotta Barrel Roof Tiles!
n11 = tileable_fbm(1111)
wave = np.sin(xx / 32.0 * math.pi)
row_seam = (yy % 48) < 4
t11 = np.dstack([0.64 + wave*0.10, 0.32 + wave*0.05, 0.24 + wave*0.04]) + (n11[:,:,None]-0.5)*0.07
t11[row_seam] *= 0.68
Image.fromarray((np.clip(t11,0,1)*255).astype(np.uint8)).save(f"{OUT_DIR}/textures/tex_11.jpg", quality=92)

# Tex 12: Sparkling Tropical Bermuda Ocean Water!
n12a = tileable_fbm(1212, octaves=5)
n12b = tileable_fbm(1222, octaves=5)
caustic = np.clip(1.0 - np.abs(n12a - n12b) * 4.2, 0.0, 1.0) ** 2
t12 = np.zeros((S, S, 3), dtype=np.float32)
t12[:,:,0] = 0.08 + n12a * 0.10 + caustic * 0.45
t12[:,:,1] = 0.48 + n12a * 0.18 + caustic * 0.38
t12[:,:,2] = 0.74 + n12a * 0.16 + caustic * 0.24
Image.fromarray((np.clip(t12,0,1)*255).astype(np.uint8)).save(f"{OUT_DIR}/textures/tex_12.jpg", quality=92)

# ==============================================================================
# [4/5] BAKE 15 SUPERSAMPLED (512->128) TRANSPARENT PNG PRO HUD ICONS + 3D GUN ICONS!
# ==============================================================================
print("[4/5] Rendering 15 Crisp Supersampled Pro HUD Icons + Real 3D Weapon Silhouette Cards...")

def make_icon(name, ring_rgb, fill_rgba, draw_fn):
    SS = 512
    im = Image.new("RGBA", (SS, SS), (0, 0, 0, 0))
    d = ImageDraw.Draw(im)
    # Outer soft glow + metallic double ring
    d.ellipse((18, 18, SS-18, SS-18), fill=fill_rgba, outline=(*ring_rgb, 240), width=14)
    d.ellipse((38, 38, SS-38, SS-38), outline=(255, 255, 255, 70), width=4)
    draw_fn(d, SS)
    im.resize((128, 128), Image.LANCZOS).save(f"{OUT_DIR}/ui/{name}.png")

# Fire Button (Bullet + Muzzle Starburst!)
def dr_fire(d, S):
    cx, cy = S//2, S//2
    # 8-point muzzle flash burst
    pts = []
    for i in range(16):
        ang = i * math.pi / 8.0
        rad = 155 if i % 2 == 0 else 78
        pts.append((cx + math.cos(ang)*rad, cy + math.sin(ang)*rad))
    d.polygon(pts, fill=(255, 196, 48, 185))
    # Tilted sleek rifle bullet in center!
    d.polygon([(175,325),(215,365),(335,245),(365,165),(295,195)], fill=(255, 248, 225, 255))
    d.polygon([(145,355),(185,395),(205,375),(165,335)], fill=(255, 208, 64, 255))

def dr_scope(d, S):
    c = S//2
    d.ellipse((120, 120, S-120, S-120), outline=(240, 250, 255, 255), width=16)
    d.line((75, c, 185, c), fill=(240, 250, 255, 255), width=14)
    d.line((S-185, c, S-75, c), fill=(240, 250, 255, 255), width=14)
    d.line((c, 75, c, 185), fill=(240, 250, 255, 255), width=14)
    d.line((c, S-185, c, S-75), fill=(240, 250, 255, 255), width=14)
    d.ellipse((c-18, c-18, c+18, c+18), fill=(255, 64, 64, 255))

def dr_jump(d, S):
    # Dynamic leaping athlete silhouette + upward chevron!
    d.ellipse((235, 105, 295, 165), fill=(255, 255, 255, 255)) # head
    d.line((260, 170, 235, 265), fill=(255, 255, 255, 255), width=32) # torso
    d.line((255, 190, 335, 135), fill=(255, 255, 255, 255), width=22) # raised arm
    d.line((250, 195, 175, 225), fill=(255, 255, 255, 255), width=22) # back arm
    d.line((235, 260, 315, 285), fill=(255, 255, 255, 255), width=26) # front knee
    d.line((315, 285, 295, 365), fill=(255, 255, 255, 255), width=22)
    d.line((235, 260, 165, 345), fill=(255, 255, 255, 255), width=24) # trailing leg
    d.line((175, 405, 256, 365), fill=(110, 225, 255, 240), width=14)
    d.line((256, 365, 337, 405), fill=(110, 225, 255, 240), width=14)

def dr_crouch(d, S):
    # Tactical kneeling shooter silhouette!
    d.ellipse((235, 135, 295, 195), fill=(255, 255, 255, 255)) # head
    d.line((255, 200, 215, 290), fill=(255, 255, 255, 255), width=34) # angled torso
    d.line((245, 220, 345, 220), fill=(255, 255, 255, 255), width=20) # aiming arms + rifle!
    d.line((280, 212, 385, 212), fill=(255, 214, 68, 255), width=12)
    d.line((215, 285, 305, 305), fill=(255, 255, 255, 255), width=26) # front bent leg
    d.line((305, 305, 305, 385), fill=(255, 255, 255, 255), width=24)
    d.line((215, 285, 185, 375), fill=(255, 255, 255, 255), width=24) # kneeling back knee
    d.line((185, 375, 135, 375), fill=(255, 255, 255, 255), width=20)

def dr_sprint(d, S):
    # Double forward speed chevrons + sprinting figure!
    for ox in (0, 68):
        d.line((155+ox, 155, 245+ox, 256), fill=(255, 220, 68, 255), width=26)
        d.line((245+ox, 256, 155+ox, 357), fill=(255, 220, 68, 255), width=26)

def dr_gloo(d, S):
    # Curved Hexagonal Cyan Gloo Shield Crest!
    d.polygon([(125,355),(105,195),(195,135),(317,135),(407,195),(387,355)],
              fill=(55, 215, 255, 220), outline=(215, 252, 255, 255), width=14)
    d.polygon([(195,335),(180,215),(256,175),(332,215),(317,335)],
              outline=(255, 255, 255, 180), width=8)

def dr_medkit(d, S):
    d.rounded_rectangle((135, 165, 377, 355), radius=28, fill=(245, 252, 248, 255))
    d.rectangle((234, 200, 278, 320), fill=(24, 188, 88, 255))
    d.rectangle((196, 238, 316, 282), fill=(24, 188, 88, 255))

def dr_drive(d, S):
    c = S//2
    d.ellipse((115, 115, S-115, S-115), outline=(255, 255, 255, 255), width=24)
    d.ellipse((216, 216, 296, 296), fill=(255, 214, 64, 255))
    d.line((125, c, 387, c), fill=(255, 255, 255, 255), width=20)
    d.line((c, c, c, 387), fill=(255, 255, 255, 255), width=20)

make_icon("ic_fire",   (255, 204, 56),  (195, 38, 28, 215),  dr_fire)
make_icon("ic_scope",  (135, 218, 255), (18, 30, 48, 195),   dr_scope)
make_icon("ic_jump",   (210, 235, 255), (18, 30, 48, 195),   dr_jump)
make_icon("ic_crouch", (210, 235, 255), (18, 30, 48, 195),   dr_crouch)
make_icon("ic_sprint", (255, 208, 52),  (22, 32, 48, 195),   dr_sprint)
make_icon("ic_gloo",   (110, 245, 255), (12, 88, 132, 215),  dr_gloo)
make_icon("ic_medkit", (92, 242, 152),  (14, 72, 44, 205),   dr_medkit)
make_icon("ic_drive",  (120, 255, 168), (18, 118, 64, 220),  dr_drive)

# Render crisp 256x112 side-profile PNG silhouettes of the 5 REAL 3D Quaternius Weapons!
for wi, (gp, gn, gc) in enumerate(gun_renders):
    IW, IH = 384, 160
    buf = np.zeros((IH, IW, 4), dtype=np.float32)
    zb = np.full((IH, IW), 1e9, dtype=np.float32)
    # Side view: Z -> X_img, Y -> -Y_img!
    mnz, mxz = gp[:,2].min(), gp[:,2].max()
    mny, mxy = gp[:,1].min(), gp[:,1].max()
    sc = min((IW - 44) / (mxz - mnz + 1e-5), (IH - 32) / (mxy - mny + 1e-5))
    ox = (IW - (mxz - mnz)*sc)*0.5 - mnz*sc
    oy = (IH + (mxy - mny)*sc)*0.5 + mny*sc
    sx = ox + gp[:,2]*sc
    sy = oy - gp[:,1]*sc
    sz = gp[:,0]
    lt = np.array([-0.6, 0.6, 0.5], dtype=np.float32); lt /= np.linalg.norm(lt)
    for t in range(0, len(gp), 3):
        x0,y0,z0 = sx[t],sy[t],sz[t]; x1,y1,z1 = sx[t+1],sy[t+1],sz[t+1]; x2,y2,z2 = sx[t+2],sy[t+2],sz[t+2]
        xmin = max(0, int(min(x0,x1,x2))); xmax = min(IW-1, int(max(x0,x1,x2)))
        ymin = max(0, int(min(y0,y1,y2))); ymax = min(IH-1, int(max(y0,y1,y2)))
        if xmin > xmax or ymin > ymax: continue
        lit = 0.55 + 0.55 * abs(float(np.dot(gn[t], lt)))
        rgb = np.clip(gc[t] * lit * 1.25 + 0.08, 0.15, 1.0)
        z_a = (z0+z1+z2)/3.0
        for py in range(ymin, ymax+1):
            for px in range(xmin, xmax+1):
                w0 = (x1-x0)*(py-y0) - (y1-y0)*(px-x0)
                w1 = (x2-x1)*(py-y1) - (y2-y1)*(px-x1)
                w2 = (x0-x2)*(py-y2) - (y0-y2)*(px-x2)
                if (w0<=0 and w1<=0 and w2<=0) or (w0>=0 and w1>=0 and w2>=0):
                    if z_a < zb[py, px]:
                        zb[py, px] = z_a
                        buf[py, px, :3] = rgb
                        buf[py, px, 3] = 1.0
    im_w = Image.fromarray((buf*255).astype(np.uint8), "RGBA").resize((192, 80), Image.LANCZOS)
    im_w.save(f"{OUT_DIR}/ui/wpn_{wi}.png")

# ==============================================================================
# [5/5] MASTER STUDIO-QUALITY 44.1 kHz STEREO .OGG AUDIO INTO res/raw/!
# ==============================================================================
print("[5/5] Mastering 44.1 kHz Stereo Multi-Layered Acoustic Weapon/Foley SFX + Lobby Theme BGM...")
SR = 44100

def write_ogg(name, stereo_f32):
    stereo_f32 = np.clip(stereo_f32, -0.98, 0.98)
    pcm16 = (stereo_f32 * 32767.0).astype("<i2")
    wav_tmp = f"/tmp/{name}.wav"
    with open(wav_tmp, "wb") as f:
        nbytes = pcm16.nbytes
        f.write(b"RIFF" + struct.pack("<I", 36 + nbytes) + b"WAVEfmt ")
        f.write(struct.pack("<IHHIIHH", 16, 1, 2, SR, SR*4, 4, 16))
        f.write(b"data" + struct.pack("<I", nbytes) + pcm16.tobytes())
    subprocess.run(["ffmpeg", "-y", "-loglevel", "error", "-i", wav_tmp, "-c:a", "libvorbis", "-q:a", "5", f"{RAW_DIR}/{name}.ogg"], check=True)
    os.remove(wav_tmp)

rng_s = np.random.default_rng(777)

def make_realistic_gunshot(dur, sub_freq, crack_cutoff, tail_decay, mech_delay=0.04, bolt_rack=False):
    n = int(SR * dur)
    t = np.arange(n, dtype=np.float32) / SR
    # 1. Supersonic muzzle blast (band-shaped white/pink burst)
    noise_L = rng_s.standard_normal(n).astype(np.float32)
    noise_R = rng_s.standard_normal(n).astype(np.float32)
    b, a = signal.butter(2, min(0.95, crack_cutoff / (SR*0.5)), btype="low")
    blast_L = signal.lfilter(b, a, noise_L) * np.exp(-t * 42.0)
    blast_R = signal.lfilter(b, a, noise_R) * np.exp(-t * 40.0)
    # 2. Chest-thumping sub-bass transient punch!
    sub = np.sin(2*np.pi * sub_freq * np.exp(-t * 16.0) * t) * np.exp(-t * 22.0) * 0.95
    # 3. Mechanical steel receiver clack + brass shell casing tinkle!
    mt = np.maximum(0.0, t - mech_delay)
    mech = (t >= mech_delay) * np.sin(2*np.pi * 2450.0 * mt) * np.exp(-mt * 95.0) * 0.32
    # 4. Outdoor canyon/town stereo reflection tail!
    b_t, a_t = signal.butter(2, [180/(SR*0.5), 2600/(SR*0.5)], btype="band")
    tail_L = signal.lfilter(b_t, a_t, noise_L) * np.exp(-t * tail_decay) * 0.42
    tail_R = signal.lfilter(b_t, a_t, noise_R) * np.exp(-t * (tail_decay*0.92)) * 0.42

    L = blast_L * 1.15 + sub + mech + tail_L
    R = blast_R * 1.15 + sub + mech * 0.85 + tail_R

    if bolt_rack and dur > 0.65:
        for d_off, f_hz in [(0.36, 1650.0), (0.50, 2150.0)]:
            bt = np.maximum(0.0, t - d_off)
            ck = (t >= d_off) * (rng_s.standard_normal(n)*0.5 + np.sin(2*np.pi*f_hz*bt)*0.6) * np.exp(-bt * 65.0) * 0.45
            L += ck; R += ck * 0.9
    # Soft analog saturation limiter for punchy loudness!
    st = np.column_stack([L, R])
    return np.tanh(st * 1.45)

write_ogg("sfx_pistol",  make_realistic_gunshot(0.32, 165.0, 5200.0, 12.0, 0.03))
write_ogg("sfx_shotgun", make_realistic_gunshot(0.75,  82.0, 3600.0,  6.5, 0.05, bolt_rack=True))
write_ogg("sfx_mp40",    make_realistic_gunshot(0.24, 190.0, 6200.0, 15.0, 0.02))
write_ogg("sfx_scar",    make_realistic_gunshot(0.42, 128.0, 4800.0,  9.5, 0.035))
write_ogg("sfx_awm",     make_realistic_gunshot(0.95,  68.0, 3200.0,  4.8, 0.06, bolt_rack=True))

# Crisp Hitmarker & Free Fire Helmet-Ding Headshot Bell!
t_hit = np.arange(int(SR*0.08), dtype=np.float32)/SR
hit_s = (np.sin(2*np.pi*2100*t_hit)*0.6 + rng_s.standard_normal(len(t_hit))*0.4) * np.exp(-t_hit*65.0) * 0.75
write_ogg("sfx_hit", np.column_stack([hit_s, hit_s]))

t_hs = np.arange(int(SR*0.26), dtype=np.float32)/SR
hs_s = (np.sin(2*np.pi*2637*t_hs)*0.55 + np.sin(2*np.pi*3951*t_hs)*0.40 + rng_s.standard_normal(len(t_hs))*0.2*np.exp(-t_hs*80)) * np.exp(-t_hs*14.0) * 0.85
write_ogg("sfx_headshot", np.column_stack([hs_s, hs_s*0.95]))

# Realistic 3-stage Tactical Magazine Reload (mag release -> mag slap -> bolt rack!)
t_rl = np.arange(int(SR*0.85), dtype=np.float32)/SR
rl = np.zeros_like(t_rl)
for off, f0, dec in [(0.05, 1350, 75), (0.38, 420, 45), (0.41, 1850, 85), (0.66, 1580, 60), (0.74, 2240, 70)]:
    dt = np.maximum(0.0, t_rl - off)
    rl += (t_rl >= off) * (np.sin(2*np.pi*f0*dt)*0.6 + rng_s.standard_normal(len(t_rl))*0.45) * np.exp(-dt*dec) * 0.65
write_ogg("sfx_reload", np.column_stack([rl, rl*0.92]))

# Footsteps (Grass & Hard floor), Jump, Gloo Crystal Deploy, Hurt, Heal, Booyah!
t_st = np.arange(int(SR*0.14), dtype=np.float32)/SR
b_g, a_g = signal.butter(2, [450/(SR*0.5), 4200/(SR*0.5)], btype="band")
st_grass = signal.lfilter(b_g, a_g, rng_s.standard_normal(len(t_st))) * np.exp(-t_st*28.0) * 0.55
write_ogg("sfx_step_grass", np.column_stack([st_grass, st_grass]))

st_hard = (np.sin(2*np.pi*160*t_st)*0.6 + rng_s.standard_normal(len(t_st))*0.35) * np.exp(-t_st*42.0) * 0.60
write_ogg("sfx_step_hard", np.column_stack([st_hard, st_hard]))

t_gl = np.arange(int(SR*0.38), dtype=np.float32)/SR
gl_s = (np.sin(2*np.pi*(520 + t_gl*2200)*t_gl)*0.45 + np.sin(2*np.pi*1760*t_gl)*0.35 + rng_s.standard_normal(len(t_gl))*0.25) * np.exp(-t_gl*9.0) * 0.75
write_ogg("sfx_gloo", np.column_stack([gl_s, gl_s*0.9]))

t_hu = np.arange(int(SR*0.22), dtype=np.float32)/SR
hu_s = (np.sin(2*np.pi*(135 - 50*t_hu)*t_hu)*0.8 + rng_s.standard_normal(len(t_hu))*0.25) * np.exp(-t_hu*16.0) * 0.85
write_ogg("sfx_hurt", np.column_stack([hu_s, hu_s]))

t_hl = np.arange(int(SR*0.32), dtype=np.float32)/SR
hl_s = (np.sin(2*np.pi*587.3*t_hl)*(t_hl<0.14) + np.sin(2*np.pi*880.0*t_hl)*(t_hl>=0.14)) * np.exp(-(t_hl%0.14)*14.0) * 0.55
write_ogg("sfx_heal", np.column_stack([hl_s, hl_s]))

t_by = np.arange(int(SR*1.1), dtype=np.float32)/SR
by_s = np.zeros_like(t_by)
for idx_n, freq in enumerate([523.25, 659.25, 783.99, 1046.50]):
    st_t = idx_n * 0.16
    dt = np.maximum(0.0, t_by - st_t)
    by_s += (t_by >= st_t) * (np.sin(2*np.pi*freq*dt)*0.55 + np.sin(2*np.pi*freq*2*dt)*0.22) * np.exp(-dt*4.5)
write_ogg("sfx_booyah", np.tanh(np.column_stack([by_s, by_s]) * 0.9))

# 16-second Seamless Cinematic Battle Royale Dark Synth-Brass & War-Drum Lobby Theme (bgm_theme.ogg)!
BPM = 120.0 # 1 beat = 0.5s, 32 beats = 16.0s exact seamless loop!
DUR_BGM = 16.0
nb = int(SR * DUR_BGM)
tb = np.arange(nb, dtype=np.float32) / SR
bgm_L = np.zeros(nb, dtype=np.float32)
bgm_R = np.zeros(nb, dtype=np.float32)

# Minor progression: D2 (73.42Hz) -> Bb1 (58.27Hz) -> F2 (87.31Hz) -> C2 (65.41Hz) (4s per bar!)
roots = [73.42, 58.27, 87.31, 65.41]
for bar, f_root in enumerate(roots):
    b0 = int(bar * 4.0 * SR); b1 = int((bar + 1) * 4.0 * SR)
    lt = tb[b0:b1] - bar * 4.0
    env = np.minimum(1.0, lt / 0.15) * np.minimum(1.0, (4.0 - lt) / 0.15)
    # Warm detuned stereo sawtooth-pad + fifth!
    pad_L = (np.sin(2*np.pi*f_root*lt) + 0.5*np.sin(2*np.pi*f_root*2.003*lt) + 0.35*np.sin(2*np.pi*f_root*1.498*lt)) * env * 0.16
    pad_R = (np.sin(2*np.pi*f_root*lt) + 0.5*np.sin(2*np.pi*f_root*1.997*lt) + 0.35*np.sin(2*np.pi*f_root*1.502*lt)) * env * 0.16
    bgm_L[b0:b1] += pad_L
    bgm_R[b0:b1] += pad_R

# Driving tactical kick + crisp hi-hat pulse every beat!
for beat in range(32):
    s0 = int(beat * 0.5 * SR)
    kl = min(int(0.28 * SR), nb - s0)
    kt = np.arange(kl, dtype=np.float32) / SR
    if beat % 2 == 0 or beat % 8 == 7:
        kick = np.sin(2*np.pi * (95.0 * np.exp(-kt*18.0) + 42.0) * kt) * np.exp(-kt*11.0) * 0.30
        bgm_L[s0:s0+kl] += kick; bgm_R[s0:s0+kl] += kick
    # Offbeat tactical metallic pulse
    h0 = s0 + int(0.25 * SR)
    if h0 + int(0.08*SR) < nb:
        hl = int(0.08 * SR); ht = np.arange(hl, dtype=np.float32)/SR
        hat = rng_s.standard_normal(hl).astype(np.float32) * np.exp(-ht*55.0) * 0.06
        bgm_L[h0:h0+hl] += hat; bgm_R[h0:h0+hl] += hat * 0.85

write_ogg("bgm_theme", np.column_stack([bgm_L, bgm_R]))
print("ALL 16GB RAM ASSETS BAKED SUCCESSFULLY!")
subprocess.run(["du", "-sh", f"{OUT_DIR}/models", f"{OUT_DIR}/textures", f"{OUT_DIR}/ui", RAW_DIR])
