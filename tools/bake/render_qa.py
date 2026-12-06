import pygltflib, numpy as np, io, trimesh
from PIL import Image, ImageDraw

g = pygltflib.GLTF2().load("/tmp/raw_assets/Soldier.glb")
blob = g.binary_blob()

def get_acc(idx):
    acc = g.accessors[idx]
    bv = g.bufferViews[acc.bufferView]
    off = (bv.byteOffset or 0) + (acc.byteOffset or 0)
    ctype = {5120:"b",5121:"B",5122:"h",5123:"H",5125:"I",5126:"f"}[acc.componentType]
    cnt = {"SCALAR":1,"VEC2":2,"VEC3":3,"VEC4":4,"MAT4":16}[acc.type]
    dt = np.dtype(f"<{ctype}")
    stride = bv.byteStride or (dt.itemsize * cnt)
    out = np.zeros((acc.count, cnt), dtype=np.float32 if ctype=="f" else np.int32)
    for i in range(acc.count):
        out[i] = np.frombuffer(blob, dtype=dt, count=cnt, offset=off + i * stride)
    return out

# Load diffuse texture (Image 1)
bv_img = g.bufferViews[g.images[1].bufferView]
tex_pil = Image.open(io.BytesIO(blob[bv_img.byteOffset:bv_img.byteOffset+bv_img.byteLength])).convert("RGB")
tex_np = np.asarray(tex_pil, dtype=np.float32) / 255.0
TH, TW, _ = tex_np.shape

# Quaternion & Matrix math (q = [x, y, z, w])
def q_norm(q):
    n = np.linalg.norm(q)
    return q / n if n > 1e-8 else np.array([0,0,0,1], dtype=np.float32)

def q_mul(a, b):
    ax,ay,az,aw = a; bx,by,bz,bw = b
    return np.array([
        aw*bx + ax*bw + ay*bz - az*by,
        aw*by - ax*bz + ay*bw + az*bx,
        aw*bz + ax*by - ay*bx + az*bw,
        aw*bw - ax*bx - ay*by - az*bz
    ], dtype=np.float32)

def q_conj(q):
    return np.array([-q[0], -q[1], -q[2], q[3]], dtype=np.float32)

def q_axis_angle(axis, rad):
    axis = np.asarray(axis, dtype=np.float32)
    axis = axis / (np.linalg.norm(axis) + 1e-9)
    s = np.sin(rad * 0.5)
    return np.array([axis[0]*s, axis[1]*s, axis[2]*s, np.cos(rad * 0.5)], dtype=np.float32)

def q_from_unit_vecs(u, v):
    u = u / (np.linalg.norm(u) + 1e-9)
    v = v / (np.linalg.norm(v) + 1e-9)
    d = float(np.dot(u, v))
    if d > 0.99999: return np.array([0,0,0,1], dtype=np.float32)
    if d < -0.99999:
        ortho = np.cross(np.array([1,0,0],dtype=np.float32), u)
        if np.linalg.norm(ortho) < 1e-4: ortho = np.cross(np.array([0,1,0],dtype=np.float32), u)
        return q_axis_angle(ortho, np.pi)
    c = np.cross(u, v)
    return q_norm(np.array([c[0], c[1], c[2], 1.0 + d], dtype=np.float32))

def q_slerp(a, b, t):
    d = float(np.dot(a, b))
    if d < 0: b = -b; d = -d
    if d > 0.9995: return q_norm(a + t*(b - a))
    th0 = np.arccos(np.clip(d, -1.0, 1.0))
    th = th0 * t
    s0 = np.cos(th) - d * np.sin(th) / np.sin(th0)
    s1 = np.sin(th) / np.sin(th0)
    return q_norm(s0 * a + s1 * b)

def q_to_mat3(q):
    x,y,z,w = q
    return np.array([
        [1-2*(y*y+z*z), 2*(x*y-z*w),   2*(x*z+y*w)],
        [2*(x*y+z*w),   1-2*(x*x+z*z), 2*(y*z-x*w)],
        [2*(x*z-y*w),   2*(y*z+x*w),   1-2*(x*x+y*y)]
    ], dtype=np.float32)

def trs_mat(t, r, s):
    M = np.eye(4, dtype=np.float32)
    R = q_to_mat3(r)
    M[:3,0] = R[:,0]*s[0]; M[:3,1] = R[:,1]*s[1]; M[:3,2] = R[:,2]*s[2]
    M[:3,3] = t
    return M

def mat3_to_q(R):
    # Orthonormal 3x3 -> quaternion
    c0 = R[:,0] / (np.linalg.norm(R[:,0])+1e-9)
    c1 = R[:,1] / (np.linalg.norm(R[:,1])+1e-9)
    c2 = R[:,2] / (np.linalg.norm(R[:,2])+1e-9)
    M = np.column_stack([c0, c1, c2])
    tr = M[0,0] + M[1,1] + M[2,2]
    if tr > 0:
        S = np.sqrt(tr + 1.0) * 2
        w = 0.25 * S
        x = (M[2,1] - M[1,2]) / S
        y = (M[0,2] - M[2,0]) / S
        z = (M[1,0] - M[0,1]) / S
    elif (M[0,0] > M[1,1]) and (M[0,0] > M[2,2]):
        S = np.sqrt(1.0 + M[0,0] - M[1,1] - M[2,2]) * 2
        w = (M[2,1] - M[1,2]) / S; x = 0.25 * S; y = (M[0,1] + M[1,0]) / S; z = (M[0,2] + M[2,0]) / S
    elif M[1,1] > M[2,2]:
        S = np.sqrt(1.0 + M[1,1] - M[0,0] - M[2,2]) * 2
        w = (M[0,2] - M[2,0]) / S; x = (M[0,1] + M[1,0]) / S; y = 0.25 * S; z = (M[1,2] + M[2,1]) / S
    else:
        S = np.sqrt(1.0 + M[2,2] - M[0,0] - M[1,1]) * 2
        w = (M[1,0] - M[0,1]) / S; x = (M[0,2] + M[2,0]) / S; y = (M[1,2] + M[2,1]) / S; z = 0.25 * S
    return q_norm(np.array([x,y,z,w], dtype=np.float32))

N = len(g.nodes)
parents = [-1] * N
name_to_node = {}
for i, nd in enumerate(g.nodes):
    name_to_node[nd.name] = i
    for ch in (nd.children or []): parents[ch] = i

# Topological order (parent always before child!)
topo = []
vis = [False]*N
def dfs(u):
    if vis[u]: return
    if parents[u] != -1: dfs(parents[u])
    vis[u] = True
    topo.append(u)
for i in range(N): dfs(i)

rest_T = [np.array(nd.translation or [0,0,0], dtype=np.float32) for nd in g.nodes]
rest_R = [q_norm(np.array(nd.rotation or [0,0,0,1], dtype=np.float32)) for nd in g.nodes]
rest_S = [np.array(nd.scale or [1,1,1], dtype=np.float32) for nd in g.nodes]

# Rotate Node 0 by 180 deg around World Y so Soldier faces +Z!
# Wait: Node 0 rest_R is -90 deg X. Pre-multiplying by 180 deg Y:
q_y180 = q_axis_angle([0,1,0], np.pi)
rest_R[0] = q_mul(q_y180, rest_R[0])

def eval_world(locT, locR, locS):
    W = [None]*N
    for u in topo:
        L = trs_mat(locT[u], locR[u], locS[u])
        W[u] = L if parents[u] == -1 else (W[parents[u]] @ L)
    return W

def sample_anim(anim_idx, t_sec):
    anim = g.animations[anim_idx]
    locT = [x.copy() for x in rest_T]
    locR = [x.copy() for x in rest_R]
    locS = [x.copy() for x in rest_S]
    for ch in anim.channels:
        u = ch.target.node
        if u == 0: continue # keep our +Z facing root!
        samp = anim.samplers[ch.sampler]
        times = get_acc(samp.input)[:,0]
        vals = get_acc(samp.output)
        dur = float(times[-1])
        tt = (t_sec % dur) if dur > 1e-4 else 0.0
        idx = int(np.searchsorted(times, tt, side="right")) - 1
        idx = max(0, min(idx, len(times)-2))
        dt = float(times[idx+1] - times[idx])
        alpha = (tt - float(times[idx])) / dt if dt > 1e-6 else 0.0
        alpha = np.clip(alpha, 0.0, 1.0)
        if ch.target.path == "translation":
            v = vals[idx]*(1-alpha) + vals[idx+1]*alpha
            if u == name_to_node["mixamorig:Hips"]:
                # Keep horizontal X/Z centered (in-place locomotion), keep vertical Y bob!
                v = v.copy()
                v[0] = rest_T[u][0]; v[1] = rest_T[u][1] # note: Hips parent is Node 0 (-90 X), so local Z is world Y!
            locT[u] = v
        elif ch.target.path == "rotation":
            locR[u] = q_slerp(q_norm(vals[idx]), q_norm(vals[idx+1]), alpha)
        elif ch.target.path == "scale":
            locS[u] = vals[idx]*(1-alpha) + vals[idx+1]*alpha
    return locT, locR, locS

def swing_bone(u, from_dir, to_dir, locT, locR, locS, W):
    dq = q_from_unit_vecs(from_dir, to_dir)
    wq = mat3_to_q(W[u][:3,:3])
    new_wq = q_mul(dq, wq)
    pu = parents[u]
    pwq = mat3_to_q(W[pu][:3,:3]) if pu != -1 else np.array([0,0,0,1], dtype=np.float32)
    locR[u] = q_mul(q_conj(pwq), new_wq)
    # Recompute subtree
    for v in topo:
        L = trs_mat(locT[v], locR[v], locS[v])
        W[v] = L if parents[v] == -1 else (W[parents[v]] @ L)

def solve_arm_ik(u_arm, u_fore, u_hand, target_pos, pole_dir, locT, locR, locS, W):
    a = W[u_arm][:3,3].copy()
    b = W[u_fore][:3,3].copy()
    c = W[u_hand][:3,3].copy()
    l1 = float(np.linalg.norm(b - a))
    l2 = float(np.linalg.norm(c - b))
    diff = target_pos - a
    d = float(np.clip(np.linalg.norm(diff), abs(l1 - l2) + 1e-4, (l1 + l2)*0.998))
    u = diff / (np.linalg.norm(diff) + 1e-9)
    cosA = float(np.clip((l1*l1 + d*d - l2*l2)/(2*l1*d), -1.0, 1.0))
    sinA = float(np.sqrt(max(0.0, 1.0 - cosA*cosA)))
    p = pole_dir - u * float(np.dot(pole_dir, u))
    if np.linalg.norm(p) < 1e-5: p = np.array([0,-1,0], dtype=np.float32)
    p = p / (np.linalg.norm(p) + 1e-9)
    elbow = a + u*(l1*cosA) + p*(l1*sinA)
    swing_bone(u_arm, b - a, elbow - a, locT, locR, locS, W)
    b2 = W[u_fore][:3,3].copy()
    c2 = W[u_hand][:3,3].copy()
    swing_bone(u_fore, c2 - b2, target_pos - b2, locT, locR, locS, W)

# Load Quaternius AssaultRifle2_2.obj to check exact bounds & orientation!
gun_tm = trimesh.load("/tmp/raw_assets/guns_pack/Ultimate Gun Pack - July 2019/OBJ/AssaultRifle2_2.obj", force="mesh")
print("AssaultRifle2_2 bounds:", gun_tm.bounds, "extents:", gun_tm.extents)

# Prepare skinned mesh vertices & indices
p0 = g.meshes[0].primitives[0]
v_pos = get_acc(p0.attributes.POSITION)
v_nrm = get_acc(p0.attributes.NORMAL)
v_uv  = get_acc(p0.attributes.TEXCOORD_0)
v_jnt = get_acc(p0.attributes.JOINTS_0)
v_wgt = get_acc(p0.attributes.WEIGHTS_0)
v_idx = get_acc(p0.indices).reshape(-1, 3)

skin0 = g.skins[0]
joints0 = skin0.joints
ibm0 = get_acc(skin0.inverseBindMatrices).reshape(-1, 4, 4).transpose(0, 2, 1)

# Parse OBJ with MTL colors for AssaultRifle2_2!
def load_obj_colored(obj_path):
    mtl_cols = {}
    mtl_path = obj_path[:-4] + ".mtl"
    cur_m = None
    with open(mtl_path) as f:
        for ln in f:
            sp = ln.strip().split()
            if not sp: continue
            if sp[0] == "newmtl": cur_m = sp[1]
            elif sp[0] == "Kd" and cur_m: mtl_cols[cur_m] = [float(sp[1]), float(sp[2]), float(sp[3])]
    vs, vn, tris, cols = [], [], [], []
    cur_c = [0.25, 0.27, 0.30]
    with open(obj_path) as f:
        for ln in f:
            sp = ln.strip().split()
            if not sp: continue
            if sp[0] == "v": vs.append([float(sp[1]), float(sp[2]), float(sp[3])])
            elif sp[0] == "vn": vn.append([float(sp[1]), float(sp[2]), float(sp[3])])
            elif sp[0] == "usemtl": cur_c = mtl_cols.get(sp[1], [0.3,0.3,0.3])
            elif sp[0] == "f":
                face = [int(tok.split("/")[0])-1 for tok in sp[1:]]
                for k in range(1, len(face)-1):
                    tris.append([face[0], face[k], face[k+1]])
                    cols.append(cur_c)
    vs = np.array(vs, dtype=np.float32)
    # Rotate +X -> +Z: new_x = -z, new_y = y, new_z = x; scale to 0.82m length, stock at z=0!
    scale = 0.82 / (vs[:,0].max() - vs[:,0].min())
    min_x = vs[:,0].min()
    g_pos = np.column_stack([-vs[:,2]*scale, vs[:,1]*scale, (vs[:,0] - min_x)*scale]).astype(np.float32)
    # Remap dark Quaternius grays into tactical SCAR tan + gunmetal steel!
    cols = np.array(cols, dtype=np.float32)
    return g_pos, np.array(tris, dtype=np.int32), np.clip(cols * 2.2 + 0.10, 0.12, 0.92)

gun_v, gun_f, gun_c = load_obj_colored("/tmp/raw_assets/guns_pack/Ultimate Gun Pack - July 2019/OBJ/AssaultRifle2_2.obj")

def skin_character_pose(mode):
    if mode == "idle":
        locT, locR, locS = sample_anim(0, 0.3)
    elif mode == "run":
        locT, locR, locS = sample_anim(1, 0.22)
    elif mode == "ads":
        locT, locR, locS = sample_anim(0, 0.1)
    elif mode == "crouch":
        locT, locR, locS = sample_anim(3, 0.25)

    W = eval_world(locT, locR, locS)

    # Apply Crouch knee/hip bend if crouch!
    if mode == "crouch":
        for side_u, side_l, side_f in [("mixamorig:LeftUpLeg","mixamorig:LeftLeg","mixamorig:LeftFoot"),
                                       ("mixamorig:RightUpLeg","mixamorig:RightLeg","mixamorig:RightFoot")]:
            uu, ul, uf = name_to_node[side_u], name_to_node[side_l], name_to_node[side_f]
            # Swing thigh forward (+Z & up) and shin back (-Z & down)!
            a = W[uu][:3,3]; b = W[ul][:3,3]
            swing_bone(uu, b - a, np.array([b[0]-a[0], -0.20, 0.38], dtype=np.float32), locT, locR, locS, W)
            b2 = W[ul][:3,3]; c2 = W[uf][:3,3]
            swing_bone(ul, c2 - b2, np.array([0.0, -0.38, -0.16], dtype=np.float32), locT, locR, locS, W)
        # Lean spine slightly forward & plant lowest foot on y=0!
        sp = name_to_node["mixamorig:Spine1"]
        wq = mat3_to_q(W[sp][:3,:3])
        dq = q_axis_angle([1,0,0], 0.26)
        pu = parents[sp]
        locR[sp] = q_mul(q_conj(mat3_to_q(W[pu][:3,:3])), q_mul(dq, wq))
        W = eval_world(locT, locR, locS)

    # Anchor rifle relative to Spine2!
    # Remember: character faces +Z, Right shoulder is at x ~ -0.20, Left shoulder is at x ~ +0.20!
    sp2 = W[name_to_node["mixamorig:Spine2"]][:3,3]
    if mode == "ads":
        stock_pos = sp2 + np.array([-0.10, 0.08, 0.06], dtype=np.float32)
        gun_dir = np.array([0.04, 0.01, 1.0], dtype=np.float32)
    elif mode == "run":
        stock_pos = sp2 + np.array([-0.14, -0.04, 0.08], dtype=np.float32)
        gun_dir = np.array([0.38, -0.12, 0.90], dtype=np.float32)
    else:
        stock_pos = sp2 + np.array([-0.13, 0.01, 0.06], dtype=np.float32)
        gun_dir = np.array([0.08, -0.03, 0.99], dtype=np.float32)
    gun_dir /= np.linalg.norm(gun_dir)
    gun_right = np.cross(np.array([0,1,0],dtype=np.float32), gun_dir); gun_right /= np.linalg.norm(gun_right)
    gun_up = np.cross(gun_dir, gun_right)

    gun_M = np.eye(4, dtype=np.float32)
    gun_M[:3,0] = gun_right; gun_M[:3,1] = gun_up; gun_M[:3,2] = gun_dir; gun_M[:3,3] = stock_pos

    # Exact grip points on the SCAR rifle (stock=0, pistol_grip=0.22m, handguard=0.50m)
    r_grip = stock_pos + gun_dir * 0.21 - gun_up * 0.06
    l_grip = stock_pos + gun_dir * 0.48 - gun_up * 0.03

    solve_arm_ik(name_to_node["mixamorig:RightArm"], name_to_node["mixamorig:RightForeArm"], name_to_node["mixamorig:RightHand"],
                 r_grip, np.array([-0.45, -0.80, -0.25], dtype=np.float32), locT, locR, locS, W)
    solve_arm_ik(name_to_node["mixamorig:LeftArm"], name_to_node["mixamorig:LeftForeArm"], name_to_node["mixamorig:LeftHand"],
                 l_grip, np.array([0.45, -0.85, -0.15], dtype=np.float32), locT, locR, locS, W)

    # Orient hands & curl fingers into tactical grip!
    for hname, sign in [("mixamorig:RightHand", -1.0), ("mixamorig:LeftHand", 1.0)]:
        uh = name_to_node[hname]
        # Keep palm natural!

    # Compute skin matrices (49, 4, 4)
    SM = np.zeros((len(joints0), 4, 4), dtype=np.float32)
    for ji, jnode in enumerate(joints0):
        SM[ji] = W[jnode] @ ibm0[ji]

    # Skin vertices
    pos4 = np.column_stack([v_pos, np.ones(len(v_pos), dtype=np.float32)])
    M_vert = (SM[v_jnt[:,0]] * v_wgt[:,0,None,None] +
              SM[v_jnt[:,1]] * v_wgt[:,1,None,None] +
              SM[v_jnt[:,2]] * v_wgt[:,2,None,None] +
              SM[v_jnt[:,3]] * v_wgt[:,3,None,None])
    sk_pos = np.einsum("vij,vj->vi", M_vert, pos4)[:,:3]
    sk_nrm = np.einsum("vij,vj->vi", M_vert[:,:3,:3], v_nrm)
    sk_nrm /= (np.linalg.norm(sk_nrm, axis=1, keepdims=True) + 1e-8)

    # Shift Y so lowest vertex touches y=0!
    y_shift = -sk_pos[:,1].min()
    sk_pos[:,1] += y_shift
    gun_M[1,3] += y_shift

    gv = (gun_v @ gun_M[:3,:3].T) + gun_M[:3,3]
    return sk_pos, sk_nrm, gv

# Fast NumPy Z-buffer rasterizer for 4-panel QA image!
W_IMG, H_IMG = 1400, 720
canvas = np.full((H_IMG, W_IMG, 3), [0.16, 0.20, 0.26], dtype=np.float32)
zbuf = np.full((H_IMG, W_IMG), 1e9, dtype=np.float32)

light = np.array([-0.45, 0.75, 0.55], dtype=np.float32); light /= np.linalg.norm(light)

def render_panel(panel_idx, mode, yaw_deg):
    sk_pos, sk_nrm, gv = skin_character_pose(mode)
    ang = np.radians(yaw_deg)
    ca, sa = np.cos(ang), np.sin(ang)
    R = np.array([[ca, 0, sa], [0, 1, 0], [-sa, 0, ca]], dtype=np.float32)

    cx = 175 + panel_idx * 350
    cy = 640
    scale = 330.0

    # 1. Soldier triangles
    p_rot = sk_pos @ R.T
    n_rot = sk_nrm @ R.T
    sx = cx + p_rot[:,0] * scale
    sy = cy - p_rot[:,1] * scale
    sz = -p_rot[:,2]

    for f in v_idx:
        i0, i1, i2 = f
        x0,y0,z0 = sx[i0],sy[i0],sz[i0]
        x1,y1,z1 = sx[i1],sy[i1],sz[i1]
        x2,y2,z2 = sx[i2],sy[i2],sz[i2]
        area = (x1 - x0)*(y2 - y0) - (x2 - x0)*(y1 - y0)
        if area >= 0: continue # backface
        xmin = max(0, int(min(x0,x1,x2))); xmax = min(W_IMG-1, int(max(x0,x1,x2)))
        ymin = max(0, int(min(y0,y1,y2))); ymax = min(H_IMG-1, int(max(y0,y1,y2)))
        if xmin > xmax or ymin > ymax: continue
        uv = (v_uv[i0] + v_uv[i1] + v_uv[i2]) / 3.0
        tx = int(uv[0] % 1.0 * (TW-1)); ty = int(uv[1] % 1.0 * (TH-1))
        base_c = tex_np[ty, tx]
        n_avg = (n_rot[i0] + n_rot[i1] + n_rot[i2]) / 3.0
        shade = np.clip(0.42 + 0.68 * max(0.0, float(np.dot(n_avg, light))), 0.3, 1.15)
        col = np.clip(base_c * shade, 0, 1)
        z_avg = (z0 + z1 + z2) / 3.0
        for py in range(ymin, ymax+1):
            for px in range(xmin, xmax+1):
                w0 = (x1-x0)*(py-y0) - (y1-y0)*(px-x0)
                w1 = (x2-x1)*(py-y1) - (y2-y1)*(px-x1)
                w2 = (x0-x2)*(py-y2) - (y0-y2)*(px-x2)
                if w0 <= 0 and w1 <= 0 and w2 <= 0 and z_avg < zbuf[py, px]:
                    zbuf[py, px] = z_avg
                    canvas[py, px] = col

    # 2. Rifle triangles
    gp_rot = gv @ R.T
    gsx = cx + gp_rot[:,0]*scale; gsy = cy - gp_rot[:,1]*scale; gsz = -gp_rot[:,2]
    for fi, f in enumerate(gun_f):
        i0,i1,i2 = f
        x0,y0,z0 = gsx[i0],gsy[i0],gsz[i0]; x1,y1,z1 = gsx[i1],gsy[i1],gsz[i1]; x2,y2,z2 = gsx[i2],gsy[i2],gsz[i2]
        xmin = max(0, int(min(x0,x1,x2))); xmax = min(W_IMG-1, int(max(x0,x1,x2)))
        ymin = max(0, int(min(y0,y1,y2))); ymax = min(H_IMG-1, int(max(y0,y1,y2)))
        if xmin > xmax or ymin > ymax: continue
        fn = np.cross(gp_rot[i1]-gp_rot[i0], gp_rot[i2]-gp_rot[i0])
        fn /= (np.linalg.norm(fn)+1e-9)
        shade = 0.45 + 0.65 * abs(float(np.dot(fn, light)))
        col = np.clip(gun_c[fi] * shade, 0, 1)
        z_avg = (z0+z1+z2)/3.0
        for py in range(ymin, ymax+1):
            for px in range(xmin, xmax+1):
                w0 = (x1-x0)*(py-y0) - (y1-y0)*(px-x0)
                w1 = (x2-x1)*(py-y1) - (y2-y1)*(px-x1)
                w2 = (x0-x2)*(py-y2) - (y0-y2)*(px-x2)
                if (w0<=0 and w1<=0 and w2<=0) or (w0>=0 and w1>=0 and w2>=0):
                    if z_avg < zbuf[py, px]:
                        zbuf[py, px] = z_avg
                        canvas[py, px] = col

for idx, (m, ang) in enumerate([("idle", 28), ("run", 35), ("ads", -32), ("crouch", 32)]):
    render_panel(idx, m, ang)

out_im = Image.fromarray((canvas * 255).astype(np.uint8))
dr = ImageDraw.Draw(out_im)
for idx, lbl in enumerate(["1. RIFLE IDLE (Mocap+IK)", "2. TACTICAL SPRINT (Mocap+IK)", "3. SHOULDERED ADS AIM", "4. CROUCH PEEK (IK)"]):
    dr.text((40 + idx*350, 24), lbl, fill=(255, 215, 64))
out_im.save("/tmp/qa_soldier_poses.png")
print("Saved /tmp/qa_soldier_poses.png!")
