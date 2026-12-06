import os, io, struct, math, json
import numpy as np
import pygltflib, trimesh
from PIL import Image, ImageDraw, ImageFilter, ImageEnhance

OUT_DIR = "/workspaces/v6bake/assets"
os.makedirs(f"{OUT_DIR}/models", exist_ok=True)
os.makedirs(f"{OUT_DIR}/textures", exist_ok=True)
os.makedirs(f"{OUT_DIR}/ui", exist_ok=True)

print("[1/5] Loading Soldier.glb & building smooth 22-bone GPU-skinned mesh + 8 Mocap+IK clips...")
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

# Quaternion helpers [x,y,z,w]
def q_norm(q):
    n = np.linalg.norm(q)
    return (q / n).astype(np.float32) if n > 1e-8 else np.array([0,0,0,1], dtype=np.float32)

def q_mul(a, b):
    ax,ay,az,aw = a; bx,by,bz,bw = b
    return np.array([
        aw*bx + ax*bw + ay*bz - az*by,
        aw*by - ax*bz + ay*bw + az*bx,
        aw*bz + ax*by - ay*bx + az*bw,
        aw*bw - ax*bx - ay*by - az*bz
    ], dtype=np.float32)

def q_conj(q): return np.array([-q[0], -q[1], -q[2], q[3]], dtype=np.float32)

def q_axis_angle(axis, rad):
    axis = np.asarray(axis, dtype=np.float32)
    axis = axis / (np.linalg.norm(axis) + 1e-9)
    s = math.sin(rad * 0.5)
    return np.array([axis[0]*s, axis[1]*s, axis[2]*s, math.cos(rad * 0.5)], dtype=np.float32)

def q_from_unit_vecs(u, v):
    u = u / (np.linalg.norm(u) + 1e-9)
    v = v / (np.linalg.norm(v) + 1e-9)
    d = float(np.dot(u, v))
    if d > 0.99999: return np.array([0,0,0,1], dtype=np.float32)
    if d < -0.99999:
        ortho = np.cross(np.array([1,0,0],dtype=np.float32), u)
        if np.linalg.norm(ortho) < 1e-4: ortho = np.cross(np.array([0,1,0],dtype=np.float32), u)
        return q_axis_angle(ortho, math.pi)
    c = np.cross(u, v)
    return q_norm(np.array([c[0], c[1], c[2], 1.0 + d], dtype=np.float32))

def q_slerp(a, b, t):
    d = float(np.dot(a, b))
    if d < 0: b = -b; d = -d
    if d > 0.9995: return q_norm(a + t*(b - a))
    th0 = math.acos(max(-1.0, min(1.0, d)))
    th = th0 * t
    s0 = math.cos(th) - d * math.sin(th) / math.sin(th0)
    s1 = math.sin(th) / math.sin(th0)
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
    c0 = R[:,0] / (np.linalg.norm(R[:,0])+1e-9)
    c1 = R[:,1] / (np.linalg.norm(R[:,1])+1e-9)
    c2 = R[:,2] / (np.linalg.norm(R[:,2])+1e-9)
    M = np.column_stack([c0, c1, c2])
    tr = float(M[0,0] + M[1,1] + M[2,2])
    if tr > 0:
        S = math.sqrt(tr + 1.0) * 2
        w = 0.25 * S; x = (M[2,1] - M[1,2]) / S; y = (M[0,2] - M[2,0]) / S; z = (M[1,0] - M[0,1]) / S
    elif (M[0,0] > M[1,1]) and (M[0,0] > M[2,2]):
        S = math.sqrt(1.0 + M[0,0] - M[1,1] - M[2,2]) * 2
        w = (M[2,1] - M[1,2]) / S; x = 0.25 * S; y = (M[0,1] + M[1,0]) / S; z = (M[0,2] + M[2,0]) / S
    elif M[1,1] > M[2,2]:
        S = math.sqrt(1.0 + M[1,1] - M[0,0] - M[2,2]) * 2
        w = (M[0,2] - M[2,0]) / S; x = (M[0,1] + M[1,0]) / S; y = 0.25 * S; z = (M[1,2] + M[2,1]) / S
    else:
        S = math.sqrt(1.0 + M[2,2] - M[0,0] - M[1,1]) * 2
        w = (M[1,0] - M[0,1]) / S; x = (M[0,2] + M[2,0]) / S; y = (M[1,2] + M[2,1]) / S; z = 0.25 * S
    return q_norm(np.array([x,y,z,w], dtype=np.float32))

N = len(g.nodes)
parents = [-1] * N
name_to_node = {}
for i, nd in enumerate(g.nodes):
    name_to_node[nd.name] = i
    for ch in (nd.children or []): parents[ch] = i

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

# Rotate root 180 deg around Y so Soldier faces +Z!
rest_R[0] = q_mul(q_axis_angle([0,1,0], math.pi), rest_R[0])

# Define our 22 Major Body Bones (indices 0..21 in GPU uBones[22]!)
MAJOR_NAMES = [
    "mixamorig:Hips",          # 0
    "mixamorig:Spine",         # 1
    "mixamorig:Spine1",        # 2
    "mixamorig:Spine2",        # 3  (Upper body pitch pivot!)
    "mixamorig:Neck",          # 4
    "mixamorig:Head",          # 5
    "mixamorig:LeftShoulder",  # 6
    "mixamorig:LeftArm",       # 7
    "mixamorig:LeftForeArm",   # 8
    "mixamorig:LeftHand",      # 9
    "mixamorig:RightShoulder", # 10
    "mixamorig:RightArm",      # 11
    "mixamorig:RightForeArm",  # 12
    "mixamorig:RightHand",     # 13
    "mixamorig:LeftUpLeg",     # 14
    "mixamorig:LeftLeg",       # 15
    "mixamorig:LeftFoot",      # 16
    "mixamorig:LeftToeBase",   # 17
    "mixamorig:RightUpLeg",    # 18
    "mixamorig:RightLeg",      # 19
    "mixamorig:RightFoot",     # 20
    "mixamorig:RightToeBase",  # 21
]
major_nodes = [name_to_node[nm] for nm in MAJOR_NAMES]
# Upper-body subset indices (0..21) that pitch up/down when aiming vertically at 2nd floor / roofs!
UPPER_BODY_BONES = [2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13]

def eval_world(locT, locR, locS):
    W = [None]*N
    for u in topo:
        L = trs_mat(locT[u], locR[u], locS[u])
        W[u] = L if parents[u] == -1 else (W[parents[u]] @ L)
    return W

# Pre-curl all finger joints into a realistic closed tactical rifle grip in rest_R!
for side in ["LeftHand", "RightHand"]:
    for f in ["Index", "Middle", "Ring", "Pinky"]:
        for j, ang in [(1, 1.15), (2, 1.35), (3, 1.05)]:
            nm = f"mixamorig:{side}{f}{j}"
            if nm in name_to_node:
                u = name_to_node[nm]
                rest_R[u] = q_mul(rest_R[u], q_axis_angle([0,0,1], ang))
    for j, ang in [(1, 0.45), (2, 0.55), (3, 0.45)]:
        nm = f"mixamorig:{side}Thumb{j}"
        if nm in name_to_node:
            u = name_to_node[nm]
            rest_R[u] = q_mul(rest_R[u], q_axis_angle([0,1,1], ang))

# Compute bind-pose world matrices WITH curled fingers so we can bake curled fingers cleanly into Hand bone!
W_bind_curled = eval_world(rest_T, rest_R, rest_S)

skin0 = g.skins[0]
joints0 = skin0.joints
ibm0 = get_acc(skin0.inverseBindMatrices).reshape(-1, 4, 4).transpose(0, 2, 1)

# Map each of the 49 skin0 joints -> one of our 22 major bones!
j49_to_m22 = []
for ji, jnode in enumerate(joints0):
    jname = g.nodes[jnode].name
    if jname in MAJOR_NAMES:
        j49_to_m22.append(MAJOR_NAMES.index(jname))
    elif "LeftHand" in jname:
        j49_to_m22.append(9)  # LeftHand
    elif "RightHand" in jname:
        j49_to_m22.append(13) # RightHand
    else:
        j49_to_m22.append(0)

# Extract Mesh 0 (vanguard_Mesh) + Mesh 1 (vanguard_visor), bake curled-finger bind vertices & smooth normals!
p0 = g.meshes[0].primitives[0]
vp0 = get_acc(p0.attributes.POSITION)
vn0 = get_acc(p0.attributes.NORMAL)
uv0 = get_acc(p0.attributes.TEXCOORD_0)
jn0 = get_acc(p0.attributes.JOINTS_0)
wg0 = get_acc(p0.attributes.WEIGHTS_0)
ix0 = get_acc(p0.indices).reshape(-1, 3)

# Bake bind pose in world +Z meters (with curled fingers!) so GPU skinning uses clean meter-space IBMs!
SM_bind = np.zeros((len(joints0), 4, 4), dtype=np.float32)
for ji, jnode in enumerate(joints0):
    SM_bind[ji] = W_bind_curled[jnode] @ ibm0[ji]

pos4 = np.column_stack([vp0, np.ones(len(vp0), dtype=np.float32)])
Mv0 = (SM_bind[jn0[:,0]] * wg0[:,0,None,None] +
       SM_bind[jn0[:,1]] * wg0[:,1,None,None] +
       SM_bind[jn0[:,2]] * wg0[:,2,None,None] +
       SM_bind[jn0[:,3]] * wg0[:,3,None,None])
bind_pos0 = np.einsum("vij,vj->vi", Mv0, pos4)[:,:3]

# Weld positions (0.4 mm tolerance) to compute silky-smooth organic vertex normals!
qpos = np.round(bind_pos0 * 2500.0).astype(np.int64)
_, inv = np.unique(qpos, axis=0, return_inverse=True)
fn = np.cross(bind_pos0[ix0[:,1]] - bind_pos0[ix0[:,0]], bind_pos0[ix0[:,2]] - bind_pos0[ix0[:,0]])
sm_nrm0 = np.zeros_like(bind_pos0)
np.add.at(sm_nrm0, inv[ix0[:,0]], fn)
np.add.at(sm_nrm0, inv[ix0[:,1]], fn)
np.add.at(sm_nrm0, inv[ix0[:,2]], fn)
sm_nrm0 = sm_nrm0[inv]
sm_nrm0 /= (np.linalg.norm(sm_nrm0, axis=1, keepdims=True) + 1e-8)

# Fold 49-joint weights into 22-major-bone weights cleanly!
m22_jnt0 = np.zeros((len(vp0), 4), dtype=np.float32)
m22_wgt0 = np.zeros((len(vp0), 4), dtype=np.float32)
for vi in range(len(vp0)):
    acc_w = {}
    for k in range(4):
        w = float(wg0[vi, k])
        if w > 1e-5:
            mb = j49_to_m22[int(jn0[vi, k])]
            acc_w[mb] = acc_w.get(mb, 0.0) + w
    top4 = sorted(acc_w.items(), key=lambda x: -x[1])[:4]
    tot = sum(x[1] for x in top4) or 1.0
    for k, (mb, w) in enumerate(top4):
        m22_jnt0[vi, k] = float(mb)
        m22_wgt0[vi, k] = w / tot

# Also add Mesh 1 (vanguard_visor) bound 100% to Head (bone 5), mapped to glowing visor UV patch (0.02, 0.98)!
p1 = g.meshes[1].primitives[0]
vp1 = get_acc(p1.attributes.POSITION)
ix1 = get_acc(p1.indices).reshape(-1, 3)
skin1 = g.skins[1]
ibm1 = get_acc(skin1.inverseBindMatrices).reshape(-1, 4, 4).transpose(0, 2, 1)
jn1 = get_acc(p1.attributes.JOINTS_0)
wg1 = get_acc(p1.attributes.WEIGHTS_0)
SM_bind1 = np.array([W_bind_curled[jnode] @ ibm1[ji] for ji, jnode in enumerate(skin1.joints)], dtype=np.float32)
Mv1 = (SM_bind1[jn1[:,0]] * wg1[:,0,None,None] + SM_bind1[jn1[:,1]] * wg1[:,1,None,None])
bind_pos1 = np.einsum("vij,vj->vi", Mv1, np.column_stack([vp1, np.ones(len(vp1), dtype=np.float32)]))[:,:3]
fn1 = np.cross(bind_pos1[ix1[:,1]] - bind_pos1[ix1[:,0]], bind_pos1[ix1[:,2]] - bind_pos1[ix1[:,0]])
sm_nrm1 = np.zeros_like(bind_pos1)
for k in range(3): np.add.at(sm_nrm1, ix1[:,k], fn1)
sm_nrm1 /= (np.linalg.norm(sm_nrm1, axis=1, keepdims=True) + 1e-8)
uv1 = np.full((len(vp1), 2), [0.015, 0.985], dtype=np.float32) # dedicated visor glow corner in texture!
m22_jnt1 = np.zeros((len(vp1), 4), dtype=np.float32); m22_jnt1[:,0] = 5.0 # Head bone!
m22_wgt1 = np.zeros((len(vp1), 4), dtype=np.float32); m22_wgt1[:,0] = 1.0

all_pos = np.vstack([bind_pos0, bind_pos1])
all_nrm = np.vstack([sm_nrm0, sm_nrm1])
all_uv  = np.vstack([uv0, uv1])
all_jnt = np.vstack([m22_jnt0, m22_jnt1])
all_wgt = np.vstack([m22_wgt0, m22_wgt1])
all_idx = np.vstack([ix0, ix1 + len(bind_pos0)]).astype(np.uint16)

# Normalize character stature to 1.78m, feet at y=0!
y_min = float(all_pos[:,1].min())
h_cur = float(all_pos[:,1].max() - y_min)
char_scale = 1.78 / h_cur
S_norm = np.diag([char_scale, char_scale, char_scale, 1.0]).astype(np.float32)
S_norm[1, 3] = -y_min * char_scale

all_pos = all_pos * char_scale
all_pos[:,1] += -y_min * char_scale

# New meter-space Inverse Bind Matrices for our 22 Major Bones!
ibm22 = np.zeros((22, 4, 4), dtype=np.float32)
for bi, bnode in enumerate(major_nodes):
    W_norm = S_norm @ W_bind_curled[bnode]
    ibm22[bi] = np.linalg.inv(W_norm)

# Save soldier.gxm (interleaved 16 floats/vert: pos3, nrm3, uv2, jnt4, wgt4 + uint16 indices)
verts16 = np.hstack([all_pos, all_nrm, all_uv, all_jnt, all_wgt]).astype("<f4")
idx_flat = all_idx.reshape(-1).astype("<u2")
with open(f"{OUT_DIR}/models/soldier.gxm", "wb") as f:
    f.write(struct.pack("<III", 0x4D585347, len(verts16), len(idx_flat)))
    f.write(verts16.tobytes())
    f.write(idx_flat.tobytes())
print(f"  -> soldier.gxm: {len(verts16)} verts, {len(idx_flat)//3} tris ({os.path.getsize(OUT_DIR+'/models/soldier.gxm')//1024} KB)")

# ---- Bake 8 Silky-Smooth 30-FPS Clips (24 frames each) with Exact Palm-Center IK! ----
def swing_bone(u, from_dir, to_dir, locT, locR, locS, W):
    dq = q_from_unit_vecs(from_dir, to_dir)
    wq = mat3_to_q(W[u][:3,:3])
    new_wq = q_mul(dq, wq)
    pu = parents[u]
    pwq = mat3_to_q(W[pu][:3,:3]) if pu != -1 else np.array([0,0,0,1], dtype=np.float32)
    locR[u] = q_mul(q_conj(pwq), new_wq)
    for v in topo:
        L = trs_mat(locT[v], locR[v], locS[v])
        W[v] = L if parents[v] == -1 else (W[parents[v]] @ L)

def set_world_rot(u, target_R3, locT, locR, locS, W):
    new_wq = mat3_to_q(target_R3)
    pu = parents[u]
    pwq = mat3_to_q(W[pu][:3,:3]) if pu != -1 else np.array([0,0,0,1], dtype=np.float32)
    locR[u] = q_mul(q_conj(pwq), new_wq)
    for v in topo:
        L = trs_mat(locT[v], locR[v], locS[v])
        W[v] = L if parents[v] == -1 else (W[parents[v]] @ L)

def solve_arm_palm_ik(u_arm, u_fore, u_hand, wrist_target, palm_normal_world, finger_axis_world, pole_dir, locT, locR, locS, W):
    a = W[u_arm][:3,3].copy()
    b = W[u_fore][:3,3].copy()
    c = W[u_hand][:3,3].copy()
    l1 = float(np.linalg.norm(b - a))
    l2 = float(np.linalg.norm(c - b))
    diff = wrist_target - a
    d = float(np.clip(np.linalg.norm(diff), abs(l1 - l2) + 1e-4, (l1 + l2)*0.996))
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
    swing_bone(u_fore, c2 - b2, wrist_target - b2, locT, locR, locS, W)
    # Orient Hand bone: local +Y = finger_axis_world, local -X = palm_normal_world!
    y_ax = finger_axis_world / (np.linalg.norm(finger_axis_world) + 1e-9)
    x_ax = -palm_normal_world
    x_ax = x_ax - y_ax * float(np.dot(x_ax, y_ax))
    x_ax /= (np.linalg.norm(x_ax) + 1e-9)
    z_ax = np.cross(x_ax, y_ax)
    R_hand = np.column_stack([x_ax, y_ax, z_ax])
    set_world_rot(u_hand, R_hand, locT, locR, locS, W)

def sample_gltf_clip(anim_idx, phase01):
    anim = g.animations[anim_idx]
    locT = [x.copy() for x in rest_T]
    locR = [x.copy() for x in rest_R]
    locS = [x.copy() for x in rest_S]
    # Find clip duration
    max_dur = max(float(get_acc(s.input)[-1,0]) for s in anim.samplers)
    t_sec = (phase01 % 1.0) * max_dur
    for ch in anim.channels:
        u = ch.target.node
        if u == 0: continue
        uname = g.nodes[u].name or ""
        # Keep our pre-curled fingers!
        if ("Thumb" in uname or "Index" in uname or "Middle" in uname or "Ring" in uname or "Pinky" in uname):
            continue
        samp = anim.samplers[ch.sampler]
        times = get_acc(samp.input)[:,0]
        vals = get_acc(samp.output)
        idx = max(0, min(int(np.searchsorted(times, t_sec, side="right")) - 1, len(times)-2))
        dt = float(times[idx+1] - times[idx])
        alpha = float(np.clip((t_sec - float(times[idx])) / dt if dt > 1e-6 else 0.0, 0.0, 1.0))
        if ch.target.path == "translation":
            v = vals[idx]*(1-alpha) + vals[idx+1]*alpha
            if u == name_to_node["mixamorig:Hips"]:
                v = v.copy()
                v[0] = rest_T[u][0]; v[1] = rest_T[u][1]
            locT[u] = v
        elif ch.target.path == "rotation":
            locR[u] = q_slerp(q_norm(vals[idx]), q_norm(vals[idx+1]), alpha)
        elif ch.target.path == "scale":
            locS[u] = vals[idx]*(1-alpha) + vals[idx+1]*alpha
    return locT, locR, locS

# Clips:
# 0 = RIFLE_IDLE, 1 = RIFLE_WALK, 2 = RIFLE_RUN, 3 = RIFLE_ADS,
# 4 = CROUCH_IDLE, 5 = CROUCH_WALK, 6 = JUMP_AIR, 7 = DEATH_FALL
FRAMES = 24
PISTOL = [False]
NUM_CLIPS = 8
NUM_ALL = 13  # + v6: 8 SPRINT, 9 PRONE, 10 CRAWL, 11 FREEFALL, 12 PARACHUTE
anim_bones = np.zeros((NUM_ALL, FRAMES, 22, 12), dtype=np.float32) # 3x4 row-major per bone!
anim_gun   = np.zeros((NUM_ALL, FRAMES, 16), dtype=np.float32)     # 4x4 column-major gun matrix!

def build_pose_frame(clip_id, f_idx):
    ph = f_idx / float(FRAMES)
    if clip_id == 0:   locT, locR, locS = sample_gltf_clip(0, ph) # Idle
    elif clip_id == 1: locT, locR, locS = sample_gltf_clip(3, ph) # Walk
    elif clip_id == 2: locT, locR, locS = sample_gltf_clip(1, ph) # Run
    elif clip_id == 3: locT, locR, locS = sample_gltf_clip(0, ph) # ADS
    elif clip_id == 4: locT, locR, locS = sample_gltf_clip(0, ph) # Crouch Idle
    elif clip_id == 5: locT, locR, locS = sample_gltf_clip(3, ph) # Crouch Walk
    elif clip_id == 6: locT, locR, locS = sample_gltf_clip(1, 0.18) # Jump Air
    elif clip_id == 7: locT, locR, locS = sample_gltf_clip(0, 0.0)  # Death Fall
    elif clip_id == 8: locT, locR, locS = sample_gltf_clip(1, ph)   # Sprint (run base)
    else:              locT, locR, locS = sample_gltf_clip(0, ph)   # Prone/Crawl/Freefall/Parachute (idle base)

    W = eval_world(locT, locR, locS)

    # Stabilize Spine/Head facing +Z during Walk/Run!
    if clip_id in (0, 1, 2, 3, 4, 5, 6):
        sp2_u = name_to_node["mixamorig:Spine2"]
        hd_u  = name_to_node["mixamorig:Head"]

    # Deep Tactical Crouch (clips 4 & 5)!
    if clip_id in (4, 5):
        stride = math.sin(ph * 2 * math.pi) * (0.22 if clip_id == 5 else 0.0)
        for s_i, (side_u, side_l, side_f) in enumerate([
            ("mixamorig:LeftUpLeg","mixamorig:LeftLeg","mixamorig:LeftFoot"),
            ("mixamorig:RightUpLeg","mixamorig:RightLeg","mixamorig:RightFoot")
        ]):
            uu, ul, uf = name_to_node[side_u], name_to_node[side_l], name_to_node[side_f]
            sw = stride if s_i == 0 else -stride
            a = W[uu][:3,3]; b = W[ul][:3,3]
            # Deep crouch: thighs pitched high forward (+Z), shins tucked sharply back!
            thigh_to = np.array([(0.10 if s_i==0 else -0.10), -0.08, 0.42 + sw*0.3], dtype=np.float32)
            swing_bone(uu, b - a, thigh_to, locT, locR, locS, W)
            b2 = W[ul][:3,3]; c2 = W[uf][:3,3]
            shin_to = np.array([0.0, -0.34, -0.28 + sw*0.25], dtype=np.float32)
            swing_bone(ul, c2 - b2, shin_to, locT, locR, locS, W)
            # Keep foot sole flat on ground (+Z)!
            f_y = np.array([0, 0, 1], dtype=np.float32)
            f_z = np.array([0, 1, 0], dtype=np.float32)
            f_x = np.cross(f_y, f_z)
            set_world_rot(uf, np.column_stack([f_x, f_y, f_z]), locT, locR, locS, W)

        # Forward combat lean on Spine1
        sp1 = name_to_node["mixamorig:Spine1"]
        wq = mat3_to_q(W[sp1][:3,:3])
        pu = parents[sp1]
        locR[sp1] = q_mul(q_conj(mat3_to_q(W[pu][:3,:3])), q_mul(q_axis_angle([1,0,0], 0.30), wq))
        W = eval_world(locT, locR, locS)

    # Athletic Jump Pose (clip 6)!
    if clip_id == 6:
        bob = math.sin(ph * 2 * math.pi) * 0.03
        for s_i, (side_u, side_l) in enumerate([("mixamorig:LeftUpLeg","mixamorig:LeftLeg"), ("mixamorig:RightUpLeg","mixamorig:RightLeg")]):
            uu, ul = name_to_node[side_u], name_to_node[side_l]
            uf = name_to_node["mixamorig:LeftFoot" if s_i==0 else "mixamorig:RightFoot"]
            a = W[uu][:3,3]; b = W[ul][:3,3]
            swing_bone(uu, b - a, np.array([0.08 if s_i==0 else -0.08, -0.22 + (0.08 if s_i==0 else -0.04), 0.34 + bob], dtype=np.float32), locT, locR, locS, W)
            b2 = W[ul][:3,3]; c2 = W[uf][:3,3]
            swing_bone(ul, c2 - b2, np.array([0.0, -0.32, -0.26], dtype=np.float32), locT, locR, locS, W)

    # Dramatic Knee-Buckle Death Collapse (clip 7: non-looping 0 -> 1)!
    if clip_id == 7:
        t = min(1.0, f_idx / float(FRAMES - 1))
        hip_u = name_to_node["mixamorig:Hips"]
        # Buckle knees first (0..0.5), then fall forward/sideways onto ground (0.3..1.0)!
        bk = min(1.0, t * 2.0)
        fall_ang = (t ** 1.4) * 1.48
        wq = mat3_to_q(W[hip_u][:3,:3])
        pu = parents[hip_u]
        dq = q_mul(q_axis_angle([0,0,1], 0.28 * t), q_axis_angle([1,0,0], fall_ang))
        locR[hip_u] = q_mul(q_conj(mat3_to_q(W[pu][:3,:3])), q_mul(dq, wq))
        W = eval_world(locT, locR, locS)

    # ================= v6 BGMI-style extra clips =================
    def world_rot(u, axis, ang):
        wq = mat3_to_q(W[u][:3,:3]); pu = parents[u]
        pwq = mat3_to_q(W[pu][:3,:3]) if pu != -1 else np.array([0,0,0,1], dtype=np.float32)
        locR[u] = q_mul(q_conj(pwq), q_mul(q_axis_angle(axis, ang), wq))
        W[:] = eval_world(locT, locR, locS)
    def aim_bone(u_name, child_name, to_dir):
        u = name_to_node[u_name]; c = name_to_node[child_name]
        swing_bone(u, W[c][:3,3] - W[u][:3,3], np.array(to_dir, dtype=np.float32), locT, locR, locS, W)
    sw = math.sin(ph * 2 * math.pi); cw = math.cos(ph * 2 * math.pi)
    if clip_id == 8:  # SPRINT: strong forward lean
        world_rot(name_to_node["mixamorig:Spine1"], [1,0,0], 0.26)
        world_rot(name_to_node["mixamorig:Neck"], [1,0,0], -0.18)
    if clip_id in (9, 10):  # PRONE / CRAWL: lie face down, chest raised on elbows
        world_rot(name_to_node["mixamorig:Hips"], [1,0,0], 1.50 + (0.02 * sw if clip_id == 10 else 0.0))
        world_rot(name_to_node["mixamorig:Spine1"], [1,0,0], -0.22)
        world_rot(name_to_node["mixamorig:Spine2"], [1,0,0], -0.16)
        world_rot(name_to_node["mixamorig:Neck"], [1,0,0], -0.55)
        if clip_id == 10:
            world_rot(name_to_node["mixamorig:Hips"], [0,1,0], 0.10 * sw)
        for side, sx in (("Left", 1.0), ("Right", -1.0)):
            k = (max(0.0, sw) if side == "Left" else max(0.0, -sw)) if clip_id == 10 else 0.0
            aim_bone(f"mixamorig:{side}UpLeg", f"mixamorig:{side}Leg", [sx * (0.16 + 0.55 * k), -0.02, -1.0 + 0.45 * k])
            aim_bone(f"mixamorig:{side}Leg", f"mixamorig:{side}Foot", [sx * (0.05 + 0.25 * k), 0.05 + 0.10 * k, -1.0])
    if clip_id == 11:  # FREEFALL skydive: belly to earth, arms out, knees bent
        world_rot(name_to_node["mixamorig:Hips"], [1,0,0], 1.30 + 0.03 * sw)
        world_rot(name_to_node["mixamorig:Spine1"], [1,0,0], -0.20)
        world_rot(name_to_node["mixamorig:Spine2"], [1,0,0], -0.12)
        world_rot(name_to_node["mixamorig:Neck"], [1,0,0], -0.50)
        for side, sx in (("Left", 1.0), ("Right", -1.0)):
            f = 0.06 * (sw if side == "Left" else -sw)
            aim_bone(f"mixamorig:{side}Arm", f"mixamorig:{side}ForeArm", [sx * 0.92, 0.18 + f, 0.30])
            aim_bone(f"mixamorig:{side}ForeArm", f"mixamorig:{side}Hand", [sx * 0.30, 0.22 + f, 0.92])
            aim_bone(f"mixamorig:{side}UpLeg", f"mixamorig:{side}Leg", [sx * 0.22, 0.10, -1.0])
            aim_bone(f"mixamorig:{side}Leg", f"mixamorig:{side}Foot", [sx * 0.10, 0.75 + f, -0.65])
    if clip_id == 12:  # PARACHUTE: hanging, hands up on toggles, legs dangling
        world_rot(name_to_node["mixamorig:Hips"], [1,0,0], 0.10 + 0.03 * sw)
        for side, sx in (("Left", 1.0), ("Right", -1.0)):
            f = 0.05 * (sw if side == "Left" else -sw)
            aim_bone(f"mixamorig:{side}Arm", f"mixamorig:{side}ForeArm", [sx * 0.42, 0.88, 0.18])
            aim_bone(f"mixamorig:{side}ForeArm", f"mixamorig:{side}Hand", [sx * 0.05, 1.0, 0.12])
            aim_bone(f"mixamorig:{side}UpLeg", f"mixamorig:{side}Leg", [sx * 0.14, -0.92, 0.30 + f])
            aim_bone(f"mixamorig:{side}Leg", f"mixamorig:{side}Foot", [sx * 0.04, -1.0, -0.12 + f])
    NO_IK = clip_id in (11, 12)

    # Weapon Placement + Exact Palm-Wrapped 2-Bone Arm IK!
    sp2_pos = W[name_to_node["mixamorig:Spine2"]][:3,3].copy()
    head_pos = W[name_to_node["mixamorig:Head"]][:3,3].copy()
    sway = math.sin(ph * 2 * math.pi)

    if clip_id == 8: # SPRINT: rifle low-diagonal across chest (BGMI sprint carry)
        stock_pos = sp2_pos + np.array([-0.12, -0.11 + sway*0.02, 0.10], dtype=np.float32)
        gun_dir   = np.array([0.55, -0.32 + sway*0.05, 0.77], dtype=np.float32)
        if PISTOL[0]:
            stock_pos = sp2_pos + np.array([-0.10, -0.26, 0.16], dtype=np.float32)
            gun_dir = np.array([0.20, -0.62, 0.76], dtype=np.float32)
    elif clip_id in (9, 10): # PRONE: rifle shouldered flat, aiming forward along ground
        stock_pos = sp2_pos + np.array([-0.12, 0.10, 0.14 + (0.03 * sway if clip_id == 10 else 0.0)], dtype=np.float32)
        gun_dir   = np.array([0.04, 0.02, 1.0], dtype=np.float32)
    elif clip_id in (11, 12): # FREEFALL / PARACHUTE: weapon slung on back
        if clip_id == 11:
            stock_pos = sp2_pos + np.array([0.10, 0.20, -0.05], dtype=np.float32)
            gun_dir = np.array([-0.45, 0.10, -0.89], dtype=np.float32)
        else:
            stock_pos = sp2_pos + np.array([0.12, 0.12, -0.20], dtype=np.float32)
            gun_dir = np.array([-0.40, -0.90, -0.10], dtype=np.float32)
    elif clip_id == 3: # Shouldered ADS Sight Alignment!
        stock_pos = sp2_pos + np.array([-0.10, 0.03, 0.08], dtype=np.float32)
        gun_dir   = np.array([0.03, 0.01, 1.0], dtype=np.float32)
    elif clip_id == 2: # Tactical Across-Chest Sprint!
        stock_pos = sp2_pos + np.array([-0.14, -0.04 + sway*0.015, 0.09], dtype=np.float32)
        gun_dir   = np.array([0.42, -0.10 + sway*0.04, 0.88], dtype=np.float32)
    elif clip_id == 7: # Death drop
        t = min(1.0, f_idx / float(FRAMES - 1))
        stock_pos = sp2_pos + np.array([-0.14, -0.05, 0.10], dtype=np.float32)
        gun_dir   = np.array([0.20, -0.35*t, 0.92], dtype=np.float32)
    else: # Combat Ready Idle / Walk / Crouch / Jump!
        stock_pos = sp2_pos + np.array([-0.13, -0.01 + sway*0.008, 0.07], dtype=np.float32)
        gun_dir   = np.array([0.07, -0.02, 0.99], dtype=np.float32)

    gun_dir /= np.linalg.norm(gun_dir)
    gun_right = np.cross(np.array([0,1,0],dtype=np.float32), gun_dir); gun_right /= np.linalg.norm(gun_right)
    gun_up = np.cross(gun_dir, gun_right)
    if PISTOL[0] and clip_id not in (2, 8, 9, 10, 11, 12):
        # Arms extended Weaver/isosceles stance: pistol pushed forward & raised toward eye line
        stock_pos = stock_pos + gun_dir * 0.02 + gun_up * 0.015 + gun_right * 0.05

    # Grip centers on the weapon:
    # Pistol grip center = stock + 0.20m forward - 0.05m down
    # Handguard center   = stock + 0.46m forward - 0.02m down
    # Remember: Hand bone origin is WRIST, and curled palm center is +0.095m along hand +Y and +0.025m along palm_normal!
    r_grip_center = stock_pos + gun_dir * 0.20 - gun_up * 0.055
    r_finger_ax   = q_to_mat3(q_axis_angle(gun_right, 0.35)) @ gun_dir # fingers point slightly down-forward along grip
    r_palm_norm   = gun_right # Right hand (-X side) palm faces +gun_right (inward onto right side of grip!)
    r_wrist_tgt   = r_grip_center - r_finger_ax * 0.095 - r_palm_norm * 0.028

    l_grip_center = stock_pos + gun_dir * 0.45 - gun_up * 0.028
    l_finger_ax   = gun_dir
    l_palm_norm   = (gun_up * 0.65 - gun_right * 0.75); l_palm_norm /= np.linalg.norm(l_palm_norm) # Left hand cradles under/left of barrel!
    if PISTOL[0]:
        # Support hand cups the pistol grip from the left/below (two-handed pistol grip)
        l_grip_center = stock_pos + gun_dir * 0.195 - gun_up * 0.085 + gun_right * 0.040
        l_finger_ax   = q_to_mat3(q_axis_angle(gun_up, 0.55)) @ gun_dir
        l_palm_norm   = (gun_up * 0.55 - gun_right * 0.85); l_palm_norm /= np.linalg.norm(l_palm_norm)
    l_wrist_tgt   = l_grip_center - l_finger_ax * 0.095 - l_palm_norm * 0.028

    if not NO_IK: solve_arm_palm_ik(name_to_node["mixamorig:RightArm"], name_to_node["mixamorig:RightForeArm"], name_to_node["mixamorig:RightHand"],
                      r_wrist_tgt, r_palm_norm, r_finger_ax, np.array([-0.55, -0.80, -0.25], dtype=np.float32), locT, locR, locS, W)
    if not NO_IK: solve_arm_palm_ik(name_to_node["mixamorig:LeftArm"], name_to_node["mixamorig:LeftForeArm"], name_to_node["mixamorig:LeftHand"],
                      l_wrist_tgt, l_palm_norm, l_finger_ax, np.array([0.45, -0.85, -0.20], dtype=np.float32), locT, locR, locS, W)

    # Plant lowest vertex cleanly on y=0 (except Jump clip 6 which stays tucked slightly above y=0.05)!
    W_norm_22 = [S_norm @ W[bnode] for bnode in major_nodes]
    SM22 = np.array([W_norm_22[bi] @ ibm22[bi] for bi in range(22)], dtype=np.float32)

    # Check exact foot ground contact on mesh!
    j_int = all_jnt.astype(np.int32)
    Mv_test = (SM22[j_int[:,0]] * all_wgt[:,0,None,None] +
               SM22[j_int[:,1]] * all_wgt[:,1,None,None] +
               SM22[j_int[:,2]] * all_wgt[:,2,None,None] +
               SM22[j_int[:,3]] * all_wgt[:,3,None,None])
    test_y = np.einsum("vj,vj->v", Mv_test[:,1,:3], all_pos) + Mv_test[:,1,3]
    target_min_y = 0.06 if clip_id == 6 else 0.0
    dy_fix = target_min_y - float(test_y.min())

    for bi in range(22):
        SM22[bi, 1, 3] += dy_fix
        anim_bones[clip_id, f_idx, bi] = SM22[bi, :3, :].reshape(12)

    gun_M = np.eye(4, dtype=np.float32)
    gun_M[:3,0] = gun_right * char_scale
    gun_M[:3,1] = gun_up * char_scale
    gun_M[:3,2] = gun_dir * char_scale
    # Keep gun unscaled 1:1 meters!
    gun_M[:3,0] = gun_right; gun_M[:3,1] = gun_up; gun_M[:3,2] = gun_dir
    gun_M[:3,3] = stock_pos * char_scale + np.array([0.0, -y_min * char_scale + dy_fix, 0.0], dtype=np.float32)
    anim_gun[clip_id, f_idx] = gun_M.T.reshape(16) # OpenGL column-major!

PISTOL[0] = True
for cid in range(NUM_ALL):
    for fi in range(FRAMES):
        build_pose_frame(cid, fi)
pistol_bones = anim_bones.copy(); pistol_gun = anim_gun.copy()
PISTOL[0] = False
for cid in range(NUM_ALL):
    for fi in range(FRAMES):
        build_pose_frame(cid, fi)
# Order: 0-7 rifle, 8-15 pistol, 16 SPRINT, 17 PRONE, 18 CRAWL, 19 FREEFALL, 20 PARACHUTE, 21 SPRINT_P, 22 PRONE_P, 23 CRAWL_P
all_bones = np.concatenate([anim_bones[:8], pistol_bones[:8], anim_bones[8:13], pistol_bones[8:11]], axis=0)
all_gun = np.concatenate([anim_gun[:8], pistol_gun[:8], anim_gun[8:13], pistol_gun[8:11]], axis=0)
TOTAL_CLIPS = all_bones.shape[0]
with open(f"{OUT_DIR}/models/soldier_anims.gxa", "wb") as f:
    f.write(struct.pack("<IIII", 0x41585347, TOTAL_CLIPS, FRAMES, 22))
    f.write(all_bones.astype("<f4").tobytes())
    f.write(all_gun.astype("<f4").tobytes())
# Bind-pose joint positions (normalized meters) for runtime spine-pitch pivots
bind_j = np.array([np.linalg.inv(ibm22[bi])[:3,3] for bi in range(22)], dtype="<f4")
print("BIND_JOINTS", [list(map(lambda v: round(float(v),4), bind_j[k])) for k in (1,2,3,5)])
print(f"  -> soldier_anims.gxa: {NUM_CLIPS} clips x {FRAMES} frames ({os.path.getsize(OUT_DIR+'/models/soldier_anims.gxa')//1024} KB)")

