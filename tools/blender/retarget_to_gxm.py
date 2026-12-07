# GX Studio v9 - fit MPFB characters onto the shipped 22-bone soldier skeleton so every new human
# re-uses soldier_anims.gxa (rifle/pistol/sprint/prone/crawl/freefall/parachute) unchanged.
#   python3 retarget_to_gxm.py <npz_dir> <soldier_bind.npz> <out_assets_dir> id [id...]
# Per bone b:  v' = J_s + R_b * S_b * (v - H_m)   (swing to soldier bone direction + stretch to its length)
# blended with the MPFB skin weights (linear-blend), normals rotated the same way.
import sys, os, struct
import numpy as np
from PIL import Image

src, bindf, out = sys.argv[1], sys.argv[2], sys.argv[3]
ids = sys.argv[4:]
B = np.load(bindf)
ibm = B["ibm22"].astype(np.float64)
Wsol = np.array([np.linalg.inv(m) for m in ibm])
J = Wsol[:, :3, 3]
CHILD = {0: 1, 1: 2, 2: 3, 3: 4, 4: 5, 6: 7, 7: 8, 8: 9, 10: 11, 11: 12, 12: 13, 14: 15, 15: 16, 16: 17, 18: 19, 19: 20, 20: 21}

def g(v):  # Blender (x, y, z) Z-up facing -Y  ->  game (x, y, z) Y-up facing +Z
    v = np.asarray(v, np.float64)
    return np.stack([v[..., 0], v[..., 2], -v[..., 1]], -1)

def rot_from(a, b):
    a = a / np.linalg.norm(a); b = b / np.linalg.norm(b)
    v = np.cross(a, b); c = float(np.dot(a, b))
    if c < -0.9999:
        ax = np.cross(a, [1, 0, 0]);
        if np.linalg.norm(ax) < 1e-6: ax = np.cross(a, [0, 1, 0])
        ax /= np.linalg.norm(ax); return 2 * np.outer(ax, ax) - np.eye(3)
    K = np.array([[0, -v[2], v[1]], [v[2], 0, -v[0]], [-v[1], v[0], 0]])
    return np.eye(3) + K + K @ K / (1 + c)

DQ = os.environ.get("RT_DQ", "1") == "1"
def mat2quat(Rm):
    q = np.zeros(4); t = np.trace(Rm)
    if t > 0:
        S = np.sqrt(t + 1.0) * 2; q[3] = 0.25 * S
        q[0] = (Rm[2, 1] - Rm[1, 2]) / S; q[1] = (Rm[0, 2] - Rm[2, 0]) / S; q[2] = (Rm[1, 0] - Rm[0, 1]) / S
    elif Rm[0, 0] > Rm[1, 1] and Rm[0, 0] > Rm[2, 2]:
        S = np.sqrt(1.0 + Rm[0, 0] - Rm[1, 1] - Rm[2, 2]) * 2; q[3] = (Rm[2, 1] - Rm[1, 2]) / S
        q[0] = 0.25 * S; q[1] = (Rm[0, 1] + Rm[1, 0]) / S; q[2] = (Rm[0, 2] + Rm[2, 0]) / S
    elif Rm[1, 1] > Rm[2, 2]:
        S = np.sqrt(1.0 + Rm[1, 1] - Rm[0, 0] - Rm[2, 2]) * 2; q[3] = (Rm[0, 2] - Rm[2, 0]) / S
        q[0] = (Rm[0, 1] + Rm[1, 0]) / S; q[1] = 0.25 * S; q[2] = (Rm[1, 2] + Rm[2, 1]) / S
    else:
        S = np.sqrt(1.0 + Rm[2, 2] - Rm[0, 0] - Rm[1, 1]) * 2; q[3] = (Rm[1, 0] - Rm[0, 1]) / S
        q[0] = (Rm[0, 2] + Rm[2, 0]) / S; q[1] = (Rm[1, 2] + Rm[2, 1]) / S; q[2] = 0.25 * S
    return q / np.linalg.norm(q)
def qmul(a, b):
    ax, ay, az, aw = a; bx, by, bz, bw = b
    return np.array([aw*bx + ax*bw + ay*bz - az*by, aw*by - ax*bz + ay*bw + az*bx, aw*bz + ax*by - ay*bx + az*bw, aw*bw - ax*bx - ay*by - az*bz])
def fit(d):
    P = g(d["pos"]); N = g(d["nrm"]); Hm = g(d["bone_head"]); Tm = g(d["bone_tail"])
    jn = d["jnt"].astype(int); w = d["wgt"].astype(np.float64)
    # global scale: head-joint height
    s = (J[5, 1]) / Hm[5, 1]
    P = P * s; Hm = Hm * s; Tm = Tm * s
    R = np.zeros((22, 3, 3)); A = np.zeros((22, 3, 3))
    for b in range(22):
        if b in CHILD:
            dm = Hm[CHILD[b]] - Hm[b]; ds = J[CHILD[b]] - J[b]
            k = np.clip(np.linalg.norm(ds) / max(1e-6, np.linalg.norm(dm)), 0.72, 1.4)
        else:
            dm = Tm[b] - Hm[b]; ds = Wsol[b, :3, 1]; k = 1.0
        Rb = rot_from(dm, ds)
        u = dm / np.linalg.norm(dm)
        S = np.eye(3) + (k - 1.0) * np.outer(u, u)
        R[b] = Rb; A[b] = Rb @ S
    outP = np.zeros_like(P); outN = np.zeros_like(N)
    if DQ:
        # v11.3: dual-quaternion blend of the A->T swing (no shoulder/elbow collapse or bulge); bone stretch is
        # applied first in the source pose (pure scaling along the bone, linear-blended, no rotation involved)
        Ps = np.zeros_like(P)
        for i in range(4):
            b = jn[:, i]; wi = w[:, i:i + 1]
            Ps += wi * (Hm[b] + np.einsum("vij,vj->vi", np.einsum("bij,bjk->bik", np.transpose(R[b], (0, 2, 1)), A[b]), P - Hm[b]))
        QR = np.array([mat2quat(R[b]) for b in range(22)])
        T = np.array([J[b] - R[b] @ Hm[b] for b in range(22)])
        QD = np.array([0.5 * qmul([T[b][0], T[b][1], T[b][2], 0.0], QR[b]) for b in range(22)])
        q0 = QR[jn[:, 0]]; br = np.zeros((len(P), 4)); bd = np.zeros((len(P), 4))
        for i in range(4):
            r = QR[jn[:, i]]; d = QD[jn[:, i]]; sg = np.where((r * q0).sum(1, keepdims=True) < 0, -1.0, 1.0)
            br += w[:, i:i + 1] * sg * r; bd += w[:, i:i + 1] * sg * d
        ln = np.linalg.norm(br, axis=1, keepdims=True); br /= ln; bd /= ln
        v = br[:, :3]; w0 = br[:, 3:4]; dv = bd[:, :3]; dw = bd[:, 3:4]
        outP = Ps + 2 * np.cross(v, np.cross(v, Ps) + w0 * Ps) + 2 * (w0 * dv - dw * v + np.cross(v, dv))
        outN = N + 2 * np.cross(v, np.cross(v, N) + w0 * N)
    else:
        for i in range(4):
            b = jn[:, i]; wi = w[:, i:i + 1]
            loc = P - Hm[b]
            outP += wi * (J[b] + np.einsum("vij,vj->vi", A[b], loc))
            outN += wi * np.einsum("vij,vj->vi", R[b], N)
    outN /= np.maximum(np.linalg.norm(outN, axis=1, keepdims=True), 1e-6)
    return outP.astype(np.float32), outN.astype(np.float32), s

def write_gxm(path, P, N, UV, jn, w, idx, skin=None):
    uv = UV.copy(); uv[:, 1] = 1.0 - uv[:, 1]           # GL texture origin: image row 0 at v=0
    if skin is not None: uv[skin > 0.5, 0] += 2.0          # v11: u >= 1.5 flags body skin (complexion tint in SKIN_VS)
    verts = np.hstack([P, N, uv, jn.astype(np.float32), w.astype(np.float32)]).astype("<f4")
    assert len(verts) < 65536, len(verts)
    ix = idx.reshape(-1).astype("<u2")
    with open(path, "wb") as f:
        f.write(struct.pack("<III", 0x4D585347, len(verts), len(ix))); f.write(verts.tobytes()); f.write(ix.tobytes())
    return os.path.getsize(path)

os.makedirs(out + "/models", exist_ok=True); os.makedirs(out + "/textures", exist_ok=True)
for cid in ids:
    for lod in (0, 1):
        d = np.load(f"{src}/{cid}_lod{lod}.npz")
        P, N, s = fit(d)
        sz = write_gxm(f"{out}/models/hum_{cid}{'_lod1' if lod else ''}.gxm", P, N, d["uv"], d["jnt"], d["wgt"], d["idx"], d["skin"] if "skin" in d.files else None)
        print(cid, "lod", lod, "verts", len(P), "tris", len(d["idx"]), "scale %.3f" % s,
              "bbox", np.round(P.min(0), 3), np.round(P.max(0), 3), "%d KB" % (sz // 1024))
    im = Image.open(f"{src}/{cid}_atlas.png").convert("RGB")
    im.resize((1024, 1024), Image.LANCZOS).save(f"{out}/textures/hum_{cid}.jpg", quality=90, optimize=True)
    im.resize((512, 512), Image.LANCZOS).save(f"{out}/textures/hum_{cid}_lo.jpg", quality=88, optimize=True)
