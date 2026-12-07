# Render a .gxm skinned with soldier_anims.gxa frames (exact in-game skinning math) for visual QA.
#   blender -b --python qa_render_gxm.py -- <assets_dir> <char_id> <out_png> [clip:frame ...]
import bpy, sys, struct, os, math
import numpy as np
from mathutils import Vector

a = sys.argv[sys.argv.index("--") + 1:]
assets, cid, outp = a[0], a[1], a[2]
poses = [tuple(map(int, p.split(":"))) for p in a[3:]] or [(-1, 0), (0, 5), (1, 8), (16, 6)]
FACE = bool(os.environ.get("QA_FACE"))   # v10: head close-up (face / brows / hair QA)
if FACE: poses = [(-1, 0)]
HAND = os.environ.get("QA_HAND")          # v10.2: right-hand close-up ("1" = rest pose, "c:f" = clip frame)
if HAND: poses = [(-1, 0)] if HAND == "1" else [tuple(map(int, HAND.split(":")))]
TORSO = os.environ.get("QA_TORSO")        # v11.1: chest/shoulder close-up ("1" front, "s" 3/4 side)
if TORSO: poses = [(-1, 0)]
TURN = os.environ.get("QA_TURN")          # v11.2: "c:f:yaw" single pose seen from one yaw (deg), full-body perspective
if TURN: poses = [tuple(map(int, TURN.split(":")[:2]))]
CLAY = bool(os.environ.get("QA_CLAY"))   # v11.1: untextured grey -> shows pure surface shading

def load_gxm(p):
    b = open(p, "rb").read(); mg, nv, ni = struct.unpack_from("<III", b, 0)
    v = np.frombuffer(b, "<f4", nv * 16, 12).reshape(nv, 16)
    i = np.frombuffer(b, "<u2", ni, 12 + nv * 64).reshape(-1, 3)
    return v, i

def load_gxa(p):
    b = open(p, "rb").read(); mg, nc, nf, nb = struct.unpack_from("<IIII", b, 0)
    bones = np.frombuffer(b, "<f4", nc * nf * nb * 12, 16).reshape(nc, nf, nb, 3, 4)
    gun = np.frombuffer(b, "<f4", nc * nf * 16, 16 + nc * nf * nb * 48).reshape(nc, nf, 4, 4)
    return bones, gun

V, I = load_gxm(f"{assets}/models/hum_{cid}.gxm") if cid != "soldier" else load_gxm(f"{assets}/models/soldier.gxm")
BN, GN = load_gxa(f"{assets}/models/soldier_anims.gxa")
tex = f"{assets}/textures/hum_{cid}.jpg" if cid != "soldier" else f"{assets}/textures/char_0.jpg"

for o in list(bpy.data.objects): bpy.data.objects.remove(o, do_unlink=True)
sc = bpy.context.scene; sc.render.engine = "CYCLES"; sc.cycles.samples = 24; sc.cycles.device = "CPU"
sc.render.resolution_x = 420; sc.render.resolution_y = 760; sc.render.film_transparent = False
w = bpy.data.worlds.new("w"); sc.world = w; w.use_nodes = True
w.node_tree.nodes["Background"].inputs[0].default_value = (0.55, 0.62, 0.7, 1); w.node_tree.nodes["Background"].inputs[1].default_value = 0.7
mat = bpy.data.materials.new("m"); mat.use_nodes = True
tn = mat.node_tree.nodes.new("ShaderNodeTexImage"); tn.image = bpy.data.images.load(tex)
if not CLAY: mat.node_tree.links.new(tn.outputs["Color"], mat.node_tree.nodes["Principled BSDF"].inputs["Base Color"])
else: mat.node_tree.nodes["Principled BSDF"].inputs["Base Color"].default_value = (0.5, 0.5, 0.5, 1)
mat.node_tree.nodes["Principled BSDF"].inputs["Roughness"].default_value = 0.75
gm = bpy.data.materials.new("gun"); gm.diffuse_color = (0.05, 0.05, 0.05, 1)
gm.use_nodes = True; gm.node_tree.nodes["Principled BSDF"].inputs["Base Color"].default_value = (0.04, 0.04, 0.045, 1)

DQ = bool(os.environ.get("QA_DQ"))       # v11.3: dual-quaternion skinning (same maths as the game shader)
def mat2quat(R):
    q = np.zeros(4); t = np.trace(R)
    if t > 0:
        S = math.sqrt(t + 1.0) * 2; q[3] = 0.25 * S
        q[0] = (R[2, 1] - R[1, 2]) / S; q[1] = (R[0, 2] - R[2, 0]) / S; q[2] = (R[1, 0] - R[0, 1]) / S
    elif R[0, 0] > R[1, 1] and R[0, 0] > R[2, 2]:
        S = math.sqrt(1.0 + R[0, 0] - R[1, 1] - R[2, 2]) * 2; q[3] = (R[2, 1] - R[1, 2]) / S
        q[0] = 0.25 * S; q[1] = (R[0, 1] + R[1, 0]) / S; q[2] = (R[0, 2] + R[2, 0]) / S
    elif R[1, 1] > R[2, 2]:
        S = math.sqrt(1.0 + R[1, 1] - R[0, 0] - R[2, 2]) * 2; q[3] = (R[0, 2] - R[2, 0]) / S
        q[0] = (R[0, 1] + R[1, 0]) / S; q[1] = 0.25 * S; q[2] = (R[1, 2] + R[2, 1]) / S
    else:
        S = math.sqrt(1.0 + R[2, 2] - R[0, 0] - R[1, 1]) * 2; q[3] = (R[1, 0] - R[0, 1]) / S
        q[0] = (R[0, 2] + R[2, 0]) / S; q[1] = (R[1, 2] + R[2, 1]) / S; q[2] = 0.25 * S
    return q / np.linalg.norm(q)
def qmul(a, b):
    ax, ay, az, aw = a; bx, by, bz, bw = b
    return np.array([aw*bx + ax*bw + ay*bz - az*by, aw*by - ax*bz + ay*bw + az*bx, aw*bz + ax*by - ay*bx + az*bw, aw*bw - ax*bx - ay*by - az*bz])
def dq_skin(M, jn, wt, P):
    QR = np.array([mat2quat(m[:, :3]) for m in M]); QD = np.array([0.5 * qmul([m[0, 3], m[1, 3], m[2, 3], 0.0], q) for m, q in zip(M, QR)])
    q0 = QR[jn[:, 0]]; br = np.zeros((len(P), 4)); bd = np.zeros((len(P), 4))
    for k in range(4):
        r = QR[jn[:, k]]; d = QD[jn[:, k]]; w = wt[:, k:k + 1] * np.sign(np.sign((r * q0).sum(1, keepdims=True)) + 0.5)
        br += w * r; bd += w * d
    ln = np.linalg.norm(br, axis=1, keepdims=True); br /= ln; bd /= ln
    v = br[:, :3]; w0 = br[:, 3:4]; dv = bd[:, :3]; dw = bd[:, 3:4]
    pr = P + 2 * np.cross(v, np.cross(v, P) + w0 * P)
    return pr + 2 * (w0 * dv - dw * v + np.cross(v, dv))
def to_b(p): return [(x, -z, y) for x, y, z in p]

xoff = 0.0
for (c, f) in poses:
    P = V[:, :3].astype(np.float64)
    if c >= 0:
        M = BN[c, f].astype(np.float64)
        jn = V[:, 8:12].astype(int); wt = V[:, 12:16].astype(np.float64)
        if DQ:
            P = dq_skin(M, jn, wt, P)
        else:
            out = np.zeros_like(P)
            for k in range(4):
                Mk = M[jn[:, k]]
                out += wt[:, k:k + 1] * (np.einsum("vij,vj->vi", Mk[:, :, :3], P) + Mk[:, :, 3])
            P = out
    me = bpy.data.meshes.new("c"); me.from_pydata(to_b(P + np.array([xoff, 0, 0])), [], I.tolist())
    uv = me.uv_layers.new(name="UVMap")
    lu = V[I.reshape(-1), 6:8].copy(); lu[:, 1] = 1.0 - lu[:, 1]
    lu[:, 0] = np.where(lu[:, 0] > 1.5, lu[:, 0] - 2.0, lu[:, 0])   # v11 skin flag (complexion) offset
    uv.data.foreach_set("uv", lu.ravel())
    for p in me.polygons: p.use_smooth = True
    ob = bpy.data.objects.new("c", me); sc.collection.objects.link(ob); me.materials.append(mat)
    if c >= 0:   # rifle stick at the baked gun socket
        G = GN[c, f].T.astype(np.float64)
        bpy.ops.mesh.primitive_cube_add(size=1)
        gun = bpy.context.active_object
        gun.scale = (0.03, 0.07, 0.36)  # local: x right, y up, z forward (0.72 m long)
        base = G[:3, 3] + G[:3, 2] * 0.30 + np.array([xoff, 0, 0])
        from mathutils import Matrix
        Rg = Matrix([[G[0, 0], G[0, 1], G[0, 2]], [G[1, 0], G[1, 1], G[1, 2]], [G[2, 0], G[2, 1], G[2, 2]]])
        C = Matrix(((1, 0, 0), (0, 0, -1), (0, 1, 0)))
        gun.matrix_world = (C @ Rg).to_4x4() @ Matrix.Diagonal((0.03, 0.07, 0.72, 1.0))
        gun.location = Vector(to_b([base])[0]); gun.data.materials.append(gm)
    xoff += 1.15

n = len(poses)
sc.render.resolution_x = 340 * n
cam = bpy.data.cameras.new("cam"); cam.type = "ORTHO"; cam.ortho_scale = max(2.3, 1.2 * n)
co = bpy.data.objects.new("cam", cam); sc.collection.objects.link(co); sc.camera = co
cx = (n - 1) * 1.15 / 2
co.location = (cx + 2.0, -6.0, 0.92); co.rotation_euler = (math.radians(90), 0, math.radians(20))
sc.render.resolution_y = int(sc.render.resolution_x / max(1.0, cam.ortho_scale / 2.0) * 1.0) if n > 1 else 760
sc.render.resolution_y = int(340 * n * 2.05 / cam.ortho_scale)
if FACE:
    top = max(v.co.z for o in sc.objects if o.type == "MESH" for v in o.data.vertices)
    cam.type = "PERSP"; cam.lens = 85
    sc.render.resolution_x = 640; sc.render.resolution_y = 720
    co.location = (0.45, -1.15, top - 0.13); co.rotation_euler = (math.radians(90), 0, math.radians(21))
if HAND:
    jn0 = V[:, 8:12].astype(int); wt0 = V[:, 12:16]
    sel = ((jn0 == 13) & (wt0 > 0.5)).any(1)
    obm = [o for o in sc.objects if o.type == "MESH" and o.name.startswith("c")][0]
    pts = np.array([obm.data.vertices[i].co[:] for i in np.where(sel)[0]])
    c0 = pts.mean(0); ext = float(np.ptp(pts, 0).max())
    cam.type = "PERSP"; cam.lens = 60
    sc.render.resolution_x = 640; sc.render.resolution_y = 640
    d = max(0.35, ext * 2.4)
    co.location = (c0[0] - d * 0.55, c0[1] - d * 0.8, c0[2] + d * 0.15)
    look = Vector(c0) - Vector(co.location); co.rotation_euler = look.to_track_quat("-Z", "Y").to_euler()
    print("HAND centre", c0, "ext", ext, "verts", int(sel.sum()))
if TORSO:
    top = max(v.co.z for o in sc.objects if o.type == "MESH" for v in o.data.vertices)
    cam.type = "PERSP"; cam.lens = 50
    sc.render.resolution_x = 760; sc.render.resolution_y = 640
    ang = 0 if TORSO == "1" else 38
    d = 2.1; cz = top - 0.42
    co.location = (d * math.sin(math.radians(ang)), -d * math.cos(math.radians(ang)), cz)
    co.rotation_euler = (math.radians(90), 0, math.radians(ang))
if TURN:
    ang = float(TURN.split(":")[2])
    cam.type = "PERSP"; cam.lens = 70
    sc.render.resolution_x = 560; sc.render.resolution_y = 900
    d = 5.2
    co.location = (d * math.sin(math.radians(ang)), -d * math.cos(math.radians(ang)), 0.95)
    co.rotation_euler = (math.radians(90), 0, math.radians(ang))
    sc.cycles.samples = 48
l = bpy.data.lights.new("sun", "SUN"); l.energy = 3.5; lo = bpy.data.objects.new("sun", l); sc.collection.objects.link(lo)
lo.rotation_euler = (math.radians(50), math.radians(10), math.radians(30))
sc.render.filepath = outp; bpy.ops.render.render(write_still=True)
print("RENDERED", outp)
