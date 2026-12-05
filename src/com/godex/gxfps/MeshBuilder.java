package com.godex.gxfps;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.List;

/**
 * Procedural True-3D Mesh Builder for GX Dead Zone v4.0 (Free Fire Open-World Edition).
 * Vertex format (stride = 11 floats = 44 bytes):
 *   pos(x,y,z), normal(nx,ny,nz), color(r,g,b), uv(u,v)
 *
 * Includes smooth multi-slice anatomical lofting (addLoft) for natural seamless
 * human limbs/torsos, 5 iconic Free Fire weapons (3rd-person + 1st-person),
 * 2 driveable 3D vehicles (4x4 Jeep & Monster Pickup + spinning wheels),
 * curved 3D Gloo Wall shield, armor pickups, and environment props.
 */
public class MeshBuilder {

    public static final int FLOATS_PER_VERT = 11;
    public static final int STRIDE_BYTES = FLOATS_PER_VERT * 4;

    public static class Mesh {
        public final FloatBuffer buffer;
        public final int vertexCount;

        public Mesh(FloatBuffer buffer, int vertexCount) {
            this.buffer = buffer;
            this.vertexCount = vertexCount;
        }
    }

    private final List<Float> data = new ArrayList<Float>(4096);

    public void clear() {
        data.clear();
    }

    public int getVertexCount() {
        return data.size() / FLOATS_PER_VERT;
    }

    public void vert(float x, float y, float z,
                     float nx, float ny, float nz,
                     float r, float g, float b,
                     float u, float v) {
        data.add(x);  data.add(y);  data.add(z);
        data.add(nx); data.add(ny); data.add(nz);
        data.add(r);  data.add(g);  data.add(b);
        data.add(u);  data.add(v);
    }

    public void quad(
            float x0, float y0, float z0, float u0, float v0,
            float x1, float y1, float z1, float u1, float v1,
            float x2, float y2, float z2, float u2, float v2,
            float x3, float y3, float z3, float u3, float v3,
            float nx, float ny, float nz,
            float r, float g, float b) {
        vert(x0, y0, z0, nx, ny, nz, r, g, b, u0, v0);
        vert(x1, y1, z1, nx, ny, nz, r, g, b, u1, v1);
        vert(x2, y2, z2, nx, ny, nz, r, g, b, u2, v2);

        vert(x0, y0, z0, nx, ny, nz, r, g, b, u0, v0);
        vert(x2, y2, z2, nx, ny, nz, r, g, b, u2, v2);
        vert(x3, y3, z3, nx, ny, nz, r, g, b, u3, v3);
    }

    public void addBox(float cx, float cy, float cz,
                       float sx, float sy, float sz,
                       float r, float g, float b) {
        addBoxUV(cx, cy, cz, sx, sy, sz, r, g, b, 1f, 1f);
    }

    public void addBoxUV(float cx, float cy, float cz,
                         float sx, float sy, float sz,
                         float r, float g, float b,
                         float uScale, float vScale) {
        float hx = sx * 0.5f, hy = sy * 0.5f, hz = sz * 0.5f;
        float x0 = cx - hx, x1 = cx + hx;
        float y0 = cy - hy, y1 = cy + hy;
        float z0 = cz - hz, z1 = cz + hz;

        quad(x0, y0, z1, 0, vScale,  x1, y0, z1, uScale, vScale,
             x1, y1, z1, uScale, 0,  x0, y1, z1, 0, 0,
             0, 0, 1, r, g, b);
        quad(x1, y0, z0, 0, vScale,  x0, y0, z0, uScale, vScale,
             x0, y1, z0, uScale, 0,  x1, y1, z0, 0, 0,
             0, 0, -1, r * 0.90f, g * 0.90f, b * 0.90f);
        quad(x0, y0, z0, 0, vScale,  x0, y0, z1, uScale, vScale,
             x0, y1, z1, uScale, 0,  x0, y1, z0, 0, 0,
             -1, 0, 0, r * 0.86f, g * 0.86f, b * 0.86f);
        quad(x1, y0, z1, 0, vScale,  x1, y0, z0, uScale, vScale,
             x1, y1, z0, uScale, 0,  x1, y1, z1, 0, 0,
             1, 0, 0, r * 0.94f, g * 0.94f, b * 0.94f);
        quad(x0, y1, z1, 0, vScale,  x1, y1, z1, uScale, vScale,
             x1, y1, z0, uScale, 0,  x0, y1, z0, 0, 0,
             0, 1, 0, Math.min(1f, r * 1.07f), Math.min(1f, g * 1.07f), Math.min(1f, b * 1.07f));
        quad(x0, y0, z0, 0, vScale,  x1, y0, z0, uScale, vScale,
             x1, y0, z1, uScale, 0,  x0, y0, z1, 0, 0,
             0, -1, 0, r * 0.72f, g * 0.72f, b * 0.72f);
    }

    /**
     * Smooth multi-ring anatomical lofted tube along Y!
     * Connects elliptical cross-sections (y[i], rx[i], rz[i], zOff[i], rgb[i]) with smooth normals.
     */
    public void addLoftY(float cx, float cz, float[] ys, float[] rxs, float[] rzs, float[] zOff,
                         float[][] cols, int segs, boolean capEnds) {
        int rings = ys.length;
        for (int k = 0; k < rings - 1; k++) {
            float y0 = ys[k], y1 = ys[k + 1];
            float rx0 = rxs[k], rx1 = rxs[k + 1];
            float rz0 = rzs[k], rz1 = rzs[k + 1];
            float zo0 = (zOff != null) ? zOff[k] : 0f;
            float zo1 = (zOff != null) ? zOff[k + 1] : 0f;
            float[] c0 = cols[Math.min(k, cols.length - 1)];
            float[] c1 = cols[Math.min(k + 1, cols.length - 1)];

            for (int i = 0; i < segs; i++) {
                float a0 = (float) (i * 2.0 * Math.PI / segs);
                float a1 = (float) ((i + 1) * 2.0 * Math.PI / segs);
                float ca0 = (float) Math.cos(a0), sa0 = (float) Math.sin(a0);
                float ca1 = (float) Math.cos(a1), sa1 = (float) Math.sin(a1);

                float x00 = cx + ca0 * rx0, z00 = cz + zo0 + sa0 * rz0;
                float x10 = cx + ca1 * rx0, z10 = cz + zo0 + sa1 * rz0;
                float x01 = cx + ca0 * rx1, z01 = cz + zo1 + sa0 * rz1;
                float x11 = cx + ca1 * rx1, z11 = cz + zo1 + sa1 * rz1;

                float ny = (rx0 - rx1) * 0.35f;
                float inv0 = 1f / (float) Math.sqrt(ca0 * ca0 + ny * ny + sa0 * sa0 + 1e-5f);
                float inv1 = 1f / (float) Math.sqrt(ca1 * ca1 + ny * ny + sa1 * sa1 + 1e-5f);

                vert(x00, y0, z00, ca0 * inv0, ny * inv0, sa0 * inv0, c0[0], c0[1], c0[2], 0, 1);
                vert(x10, y0, z10, ca1 * inv1, ny * inv1, sa1 * inv1, c0[0], c0[1], c0[2], 1, 1);
                vert(x11, y1, z11, ca1 * inv1, ny * inv1, sa1 * inv1, c1[0], c1[1], c1[2], 1, 0);

                vert(x00, y0, z00, ca0 * inv0, ny * inv0, sa0 * inv0, c0[0], c0[1], c0[2], 0, 1);
                vert(x11, y1, z11, ca1 * inv1, ny * inv1, sa1 * inv1, c1[0], c1[1], c1[2], 1, 0);
                vert(x01, y1, z01, ca0 * inv0, ny * inv0, sa0 * inv0, c1[0], c1[1], c1[2], 0, 0);
            }
        }
        if (capEnds && rings >= 2) {
            float[] cb = cols[0], ct = cols[cols.length - 1];
            float zb = cz + (zOff != null ? zOff[0] : 0f);
            float zt = cz + (zOff != null ? zOff[rings - 1] : 0f);
            for (int i = 0; i < segs; i++) {
                float a0 = (float) (i * 2.0 * Math.PI / segs);
                float a1 = (float) ((i + 1) * 2.0 * Math.PI / segs);
                float ca0 = (float) Math.cos(a0), sa0 = (float) Math.sin(a0);
                float ca1 = (float) Math.cos(a1), sa1 = (float) Math.sin(a1);
                if (rxs[0] > 0.004f) {
                    vert(cx, ys[0], zb, 0, -1, 0, cb[0] * 0.8f, cb[1] * 0.8f, cb[2] * 0.8f, 0.5f, 0.5f);
                    vert(cx + ca1 * rxs[0], ys[0], zb + sa1 * rzs[0], 0, -1, 0, cb[0] * 0.8f, cb[1] * 0.8f, cb[2] * 0.8f, 1, 0);
                    vert(cx + ca0 * rxs[0], ys[0], zb + sa0 * rzs[0], 0, -1, 0, cb[0] * 0.8f, cb[1] * 0.8f, cb[2] * 0.8f, 0, 0);
                }
                int last = rings - 1;
                if (rxs[last] > 0.004f) {
                    vert(cx, ys[last], zt, 0, 1, 0, ct[0], ct[1], ct[2], 0.5f, 0.5f);
                    vert(cx + ca0 * rxs[last], ys[last], zt + sa0 * rzs[last], 0, 1, 0, ct[0], ct[1], ct[2], 0, 0);
                    vert(cx + ca1 * rxs[last], ys[last], zt + sa1 * rzs[last], 0, 1, 0, ct[0], ct[1], ct[2], 1, 0);
                }
            }
        }
    }

    public void addCylinderY(float cx, float y0, float cz,
                             float rBot, float rTop, float h,
                             int segs, float r, float g, float b) {
        addLoftY(cx, cz, new float[]{y0, y0 + h}, new float[]{rBot, rTop}, new float[]{rBot, rTop},
                null, new float[][]{{r, g, b}, {r, g, b}}, segs, true);
    }

    public void addCylinderZ(float cx, float cy, float z0,
                             float radius, float len,
                             int segs, float r, float g, float b) {
        float z1 = z0 + len;
        for (int i = 0; i < segs; i++) {
            float a0 = (float) (i * 2.0 * Math.PI / segs);
            float a1 = (float) ((i + 1) * 2.0 * Math.PI / segs);
            float ca0 = (float) Math.cos(a0), sa0 = (float) Math.sin(a0);
            float ca1 = (float) Math.cos(a1), sa1 = (float) Math.sin(a1);
            quad(cx + ca0 * radius, cy + sa0 * radius, z0, 0, 0,
                 cx + ca1 * radius, cy + sa1 * radius, z0, 1, 0,
                 cx + ca1 * radius, cy + sa1 * radius, z1, 1, 1,
                 cx + ca0 * radius, cy + sa0 * radius, z1, 0, 1,
                 (ca0 + ca1) * 0.5f, (sa0 + sa1) * 0.5f, 0, r, g, b);
            vert(cx, cy, z1, 0, 0, 1, r, g, b, 0.5f, 0.5f);
            vert(cx + ca0 * radius, cy + sa0 * radius, z1, 0, 0, 1, r, g, b, 0, 0);
            vert(cx + ca1 * radius, cy + sa1 * radius, z1, 0, 0, 1, r, g, b, 1, 0);
            vert(cx, cy, z0, 0, 0, -1, r * 0.8f, g * 0.8f, b * 0.8f, 0.5f, 0.5f);
            vert(cx + ca1 * radius, cy + sa1 * radius, z0, 0, 0, -1, r * 0.8f, g * 0.8f, b * 0.8f, 1, 0);
            vert(cx + ca0 * radius, cy + sa0 * radius, z0, 0, 0, -1, r * 0.8f, g * 0.8f, b * 0.8f, 0, 0);
        }
    }

    /** Cylinder along X axis (used for 3D vehicle wheels!). */
    public void addCylinderX(float x0, float cy, float cz,
                             float radius, float width,
                             int segs, float r, float g, float b) {
        float x1 = x0 + width;
        for (int i = 0; i < segs; i++) {
            float a0 = (float) (i * 2.0 * Math.PI / segs);
            float a1 = (float) ((i + 1) * 2.0 * Math.PI / segs);
            float ca0 = (float) Math.cos(a0), sa0 = (float) Math.sin(a0);
            float ca1 = (float) Math.cos(a1), sa1 = (float) Math.sin(a1);
            quad(x0, cy + ca0 * radius, cz + sa0 * radius, 0, 0,
                 x1, cy + ca0 * radius, cz + sa0 * radius, 1, 0,
                 x1, cy + ca1 * radius, cz + sa1 * radius, 1, 1,
                 x0, cy + ca1 * radius, cz + sa1 * radius, 0, 1,
                 0, (ca0 + ca1) * 0.5f, (sa0 + sa1) * 0.5f, r, g, b);
            vert(x1, cy, cz, 1, 0, 0, r * 1.05f, g * 1.05f, b * 1.05f, 0.5f, 0.5f);
            vert(x1, cy + ca0 * radius, cz + sa0 * radius, 1, 0, 0, r, g, b, 0, 0);
            vert(x1, cy + ca1 * radius, cz + sa1 * radius, 1, 0, 0, r, g, b, 1, 0);
            vert(x0, cy, cz, -1, 0, 0, r * 0.9f, g * 0.9f, b * 0.9f, 0.5f, 0.5f);
            vert(x0, cy + ca1 * radius, cz + sa1 * radius, -1, 0, 0, r, g, b, 1, 0);
            vert(x0, cy + ca0 * radius, cz + sa0 * radius, -1, 0, 0, r, g, b, 0, 0);
        }
    }

    public void addEllipsoid(float cx, float cy, float cz,
                             float rx, float ry, float rz,
                             int stacks, int slices,
                             float r, float g, float b) {
        for (int i = 0; i < stacks; i++) {
            float p0 = (float) (-Math.PI * 0.5 + i * Math.PI / stacks);
            float p1 = (float) (-Math.PI * 0.5 + (i + 1) * Math.PI / stacks);
            float cp0 = (float) Math.cos(p0), sp0 = (float) Math.sin(p0);
            float cp1 = (float) Math.cos(p1), sp1 = (float) Math.sin(p1);
            for (int j = 0; j < slices; j++) {
                float t0 = (float) (j * 2.0 * Math.PI / slices);
                float t1 = (float) ((j + 1) * 2.0 * Math.PI / slices);
                float ct0 = (float) Math.cos(t0), st0 = (float) Math.sin(t0);
                float ct1 = (float) Math.cos(t1), st1 = (float) Math.sin(t1);

                float nx00 = cp0 * ct0, ny00 = sp0, nz00 = cp0 * st0;
                float nx10 = cp0 * ct1, ny10 = sp0, nz10 = cp0 * st1;
                float nx11 = cp1 * ct1, ny11 = sp1, nz11 = cp1 * st1;
                float nx01 = cp1 * ct0, ny01 = sp1, nz01 = cp1 * st0;

                vert(cx + nx00 * rx, cy + ny00 * ry, cz + nz00 * rz, nx00, ny00, nz00, r, g, b, 0, 0);
                vert(cx + nx11 * rx, cy + ny11 * ry, cz + nz11 * rz, nx11, ny11, nz11, r, g, b, 1, 1);
                vert(cx + nx10 * rx, cy + ny10 * ry, cz + nz10 * rz, nx10, ny10, nz10, r, g, b, 1, 0);

                vert(cx + nx00 * rx, cy + ny00 * ry, cz + nz00 * rz, nx00, ny00, nz00, r, g, b, 0, 0);
                vert(cx + nx01 * rx, cy + ny01 * ry, cz + nz01 * rz, nx01, ny01, nz01, r, g, b, 0, 1);
                vert(cx + nx11 * rx, cy + ny11 * ry, cz + nz11 * rz, nx11, ny11, nz11, r, g, b, 1, 1);
            }
        }
    }

    public Mesh build() {
        int n = data.size();
        ByteBuffer bb = ByteBuffer.allocateDirect(n * 4).order(ByteOrder.nativeOrder());
        FloatBuffer fb = bb.asFloatBuffer();
        float[] arr = new float[n];
        for (int i = 0; i < n; i++) arr[i] = data.get(i);
        fb.put(arr);
        fb.position(0);
        return new Mesh(fb, n / FLOATS_PER_VERT);
    }

    // ================================================================ HIGH-DETAIL ATHLETIC HUMAN RIG
    // Total stature ~1.78m:
    //   Pelvis/Hip pivot at y = 0.90m
    //   Torso: 0.00 -> 0.56m (Shoulders at x = +-0.195m, y = 0.46m)
    //   Head:  neck 0.56 -> top 0.86m (total 1.76m!)
    //   Upper Arm (IK bone 1): 0.00 -> +0.26m along +Z (aimed by exact 2-bone IK!)
    //   Forearm + Hand (IK bone 2): 0.00 -> +0.25m along +Z (palm right at +0.25m!)
    //   Leg: Hip 0.00 -> Knee -0.44 -> Sole -0.90m (smooth articulated thigh + calf!)

    /** Athletic Upper Torso + Streetwear-Tactical Jacket + Collar (style: -1=Player Hero, 0..3=Squads) */
    public static Mesh buildHumanTorso(int style) {
        MeshBuilder m = new MeshBuilder();
        float[] jacket, shirt, belt, trim;
        if (style == -1) {
            // PLAYER HERO (Free Fire Kelly/Alok Gold-Black Pro Jacket!)
            jacket = new float[]{0.14f, 0.15f, 0.19f};
            shirt  = new float[]{0.92f, 0.92f, 0.95f};
            belt   = new float[]{0.10f, 0.10f, 0.12f};
            trim   = new float[]{0.98f, 0.76f, 0.16f}; // signature Free Fire gold!
        } else if (style == 0) {
            // Squad Rusher (Crimson Street Jacket)
            jacket = new float[]{0.76f, 0.16f, 0.18f};
            shirt  = new float[]{0.15f, 0.16f, 0.19f};
            belt   = new float[]{0.12f, 0.12f, 0.14f};
            trim   = new float[]{0.95f, 0.88f, 0.84f};
        } else if (style == 1) {
            // Squad Striker (Cobalt Tactical Jacket)
            jacket = new float[]{0.16f, 0.34f, 0.68f};
            shirt  = new float[]{0.86f, 0.89f, 0.94f};
            belt   = new float[]{0.13f, 0.14f, 0.17f};
            trim   = new float[]{0.28f, 0.78f, 0.98f};
        } else if (style == 2) {
            // Heavy Breacher (Olive Recon Jacket)
            jacket = new float[]{0.30f, 0.36f, 0.25f};
            shirt  = new float[]{0.52f, 0.46f, 0.36f};
            belt   = new float[]{0.18f, 0.16f, 0.13f};
            trim   = new float[]{0.84f, 0.68f, 0.30f};
        } else {
            // Elite Spec-Ops (Obsidian Crimson-Gold)
            jacket = new float[]{0.16f, 0.14f, 0.18f};
            shirt  = new float[]{0.65f, 0.12f, 0.16f};
            belt   = new float[]{0.10f, 0.10f, 0.12f};
            trim   = new float[]{0.96f, 0.74f, 0.20f};
        }

        // Smooth contoured athletic pelvis -> waist -> ribcage -> broad shoulders -> collar!
        float[] ys  = {-0.05f, 0.04f, 0.14f, 0.28f, 0.43f, 0.51f, 0.55f};
        float[] rxs = { 0.145f,0.142f,0.132f,0.158f,0.182f,0.162f,0.085f};
        float[] rzs = { 0.102f,0.098f,0.094f,0.112f,0.118f,0.102f,0.072f};
        float[] zos = { 0.000f,0.000f,0.004f,0.012f,0.014f,0.005f,0.000f};
        float[][] cols = {belt, belt, jacket, jacket, jacket, jacket, trim};
        m.addLoftY(0f, 0f, ys, rxs, rzs, zos, cols, 14, true);

        // Open-front jacket V-chest inner shirt + gold/accent racing stripes
        m.addBox(0f, 0.34f, 0.108f, 0.10f, 0.28f, 0.025f, shirt[0], shirt[1], shirt[2]);
        m.addBox(-0.065f, 0.32f, 0.112f, 0.018f, 0.32f, 0.022f, trim[0], trim[1], trim[2]);
        m.addBox( 0.065f, 0.32f, 0.112f, 0.018f, 0.32f, 0.022f, trim[0], trim[1], trim[2]);

        // Stylish popped jacket collar + shoulder deltoid caps
        m.addCylinderY(0f, 0.50f, -0.01f, 0.088f, 0.096f, 0.075f, 12, jacket[0] * 0.9f, jacket[1] * 0.9f, jacket[2] * 0.9f);
        m.addEllipsoid(-0.19f, 0.455f, 0.005f, 0.068f, 0.066f, 0.068f, 6, 10, jacket[0], jacket[1], jacket[2]);
        m.addEllipsoid( 0.19f, 0.455f, 0.005f, 0.068f, 0.066f, 0.068f, 6, 10, jacket[0], jacket[1], jacket[2]);

        // Tactical belt buckle & hip holsters
        m.addBox(0f, 0.05f, 0.105f, 0.055f, 0.042f, 0.025f, trim[0], trim[1], trim[2]);
        m.addBox(-0.15f, 0.02f, 0.01f, 0.038f, 0.09f, 0.08f, 0.14f, 0.14f, 0.16f);
        m.addBox( 0.15f, 0.02f, 0.01f, 0.038f, 0.09f, 0.08f, 0.14f, 0.14f, 0.16f);

        // Compact sleek tactical backpack on Player / Elite
        if (style == -1 || style >= 2) {
            m.addBox(0f, 0.31f, -0.135f, 0.21f, 0.27f, 0.085f, 0.16f, 0.17f, 0.20f);
            m.addBox(0f, 0.36f, -0.180f, 0.15f, 0.11f, 0.025f, trim[0], trim[1], trim[2]);
        }
        return m.build();
    }

    /** Visible Wearable Ballistic Vest Overlay (Lv.1 Olive, Lv.2 Kevlar Blue-Grey, Lv.3 White/Gold Heavy!) */
    public static Mesh buildArmorVestOverlay(int level) {
        MeshBuilder m = new MeshBuilder();
        float r, g, b, tr, tg, tb;
        if (level == 1) { r = 0.32f; g = 0.38f; b = 0.28f; tr = 0.20f; tg = 0.24f; tb = 0.18f; }
        else if (level == 2) { r = 0.24f; g = 0.30f; b = 0.38f; tr = 0.35f; tg = 0.72f; tb = 0.95f; }
        else { r = 0.82f; g = 0.84f; b = 0.88f; tr = 0.98f; tg = 0.76f; tb = 0.18f; }

        m.addBox(0f, 0.30f, 0.095f, 0.27f, 0.28f, 0.07f, r, g, b);
        m.addBox(0f, 0.31f, -0.085f, 0.26f, 0.26f, 0.06f, r * 0.9f, g * 0.9f, b * 0.9f);
        m.addBox(-0.10f, 0.46f, 0.01f, 0.055f, 0.05f, 0.19f, tr, tg, tb);
        m.addBox( 0.10f, 0.46f, 0.01f, 0.055f, 0.05f, 0.19f, tr, tg, tb);
        // 3 mag pouches on front plate
        for (int i = -1; i <= 1; i++) {
            m.addBox(i * 0.072f, 0.22f, 0.135f, 0.054f, 0.10f, 0.032f, tr * 0.8f, tg * 0.8f, tb * 0.8f);
        }
        return m.build();
    }

    /** Realistic Sculpted Human Head + Styled Hair / Cap / Sunglasses (style: -1=Player, 0..3=Squads) */
    public static Mesh buildHumanHead(int style) {
        MeshBuilder m = new MeshBuilder();
        float sr = (style == 1) ? 0.66f : 0.87f;
        float sg = (style == 1) ? 0.49f : 0.69f;
        float sb = (style == 1) ? 0.37f : 0.56f;
        float[][] skinCols = {{sr * 0.92f, sg * 0.92f, sb * 0.92f}, {sr, sg, sb}};

        // Smooth neck -> jawline -> cheekbones -> forehead -> cranium!
        float[] ys  = {0.53f, 0.60f, 0.64f, 0.71f, 0.78f, 0.83f};
        float[] rxs = {0.054f,0.052f,0.082f,0.095f,0.092f,0.055f};
        float[] rzs = {0.054f,0.052f,0.092f,0.106f,0.102f,0.062f};
        float[] zos = {0.000f,0.004f,0.014f,0.012f,0.004f,0.000f};
        m.addLoftY(0f, 0f, ys, rxs, rzs, zos, skinCols, 14, true);

        // Ears, sculpted nose bridge, lips, eyebrows & expressive eyes!
        m.addEllipsoid(-0.095f, 0.71f, 0.00f, 0.016f, 0.028f, 0.018f, 4, 6, sr * 0.92f, sg * 0.92f, sb * 0.92f);
        m.addEllipsoid( 0.095f, 0.71f, 0.00f, 0.016f, 0.028f, 0.018f, 4, 6, sr * 0.92f, sg * 0.92f, sb * 0.92f);
        m.addBox(0f, 0.705f, 0.116f, 0.022f, 0.036f, 0.024f, sr * 0.95f, sg * 0.93f, sb * 0.91f);
        m.addBox(0f, 0.665f, 0.108f, 0.038f, 0.011f, 0.014f, sr * 0.76f, sg * 0.52f, sb * 0.48f);

        // Eyes + dark irises + eyebrows
        m.addBox(-0.036f, 0.728f, 0.108f, 0.026f, 0.013f, 0.010f, 0.96f, 0.97f, 0.99f);
        m.addBox( 0.036f, 0.728f, 0.108f, 0.026f, 0.013f, 0.010f, 0.96f, 0.97f, 0.99f);
        m.addBox(-0.036f, 0.728f, 0.112f, 0.012f, 0.012f, 0.010f, 0.12f, 0.15f, 0.20f);
        m.addBox( 0.036f, 0.728f, 0.112f, 0.012f, 0.012f, 0.010f, 0.12f, 0.15f, 0.20f);
        m.addBox(-0.036f, 0.744f, 0.110f, 0.032f, 0.007f, 0.010f, 0.14f, 0.11f, 0.09f);
        m.addBox( 0.036f, 0.744f, 0.110f, 0.032f, 0.007f, 0.010f, 0.14f, 0.11f, 0.09f);

        if (style == -1) {
            // Player Hero: Stylish swept jet-black Free Fire hair + sporty gold-trim sunglasses & headset!
            m.addEllipsoid(0f, 0.79f, -0.008f, 0.104f, 0.072f, 0.114f, 7, 12, 0.11f, 0.10f, 0.13f);
            m.addBox(0.02f, 0.835f, 0.04f, 0.11f, 0.038f, 0.10f, 0.13f, 0.12f, 0.16f);
            // Sporty wraparound shades
            m.addBox(0f, 0.730f, 0.114f, 0.145f, 0.028f, 0.018f, 0.10f, 0.12f, 0.16f);
            m.addBox(0f, 0.744f, 0.116f, 0.148f, 0.006f, 0.018f, 0.98f, 0.76f, 0.18f);
        } else if (style == 0) {
            // Rusher: Crimson Street Cap + Dark Visor Shades
            m.addEllipsoid(0f, 0.79f, 0.0f, 0.103f, 0.065f, 0.112f, 6, 12, 0.78f, 0.16f, 0.18f);
            m.addBox(0f, 0.765f, -0.11f, 0.11f, 0.022f, 0.09f, 0.15f, 0.15f, 0.18f); // backwards brim!
            m.addBox(0f, 0.730f, 0.114f, 0.14f, 0.026f, 0.016f, 0.12f, 0.13f, 0.16f);
        } else if (style == 1) {
            // Striker: Styled brown hair + glowing blue tactical comms headset
            m.addEllipsoid(0f, 0.79f, -0.01f, 0.102f, 0.068f, 0.112f, 6, 12, 0.22f, 0.15f, 0.10f);
            m.addBox(-0.105f, 0.72f, 0.0f, 0.026f, 0.062f, 0.056f, 0.16f, 0.36f, 0.72f);
            m.addBox( 0.105f, 0.72f, 0.0f, 0.026f, 0.062f, 0.056f, 0.16f, 0.36f, 0.72f);
        } else if (style == 2) {
            // Breacher: Ballistic Helmet + Goggles
            m.addEllipsoid(0f, 0.79f, -0.005f, 0.112f, 0.082f, 0.120f, 7, 12, 0.30f, 0.35f, 0.26f);
            m.addBox(0f, 0.732f, 0.112f, 0.15f, 0.034f, 0.022f, 0.85f, 0.58f, 0.16f);
        } else {
            // Elite Commander: Crimson-Gold Beret + Tactical Mask
            m.addEllipsoid(0.018f, 0.815f, 0.0f, 0.108f, 0.046f, 0.112f, 6, 12, 0.72f, 0.12f, 0.16f);
            m.addBox(0f, 0.675f, 0.075f, 0.14f, 0.075f, 0.09f, 0.14f, 0.14f, 0.17f);
            m.addBox(0f, 0.730f, 0.114f, 0.145f, 0.026f, 0.016f, 0.96f, 0.74f, 0.20f);
        }
        return m.build();
    }

    /** Wearable Ballistic Helmet Overlay for Player (Lv.1 Olive, Lv.2 Blue-Steel, Lv.3 Spetsnaz Visor!) */
    public static Mesh buildHelmetOverlay(int level) {
        MeshBuilder m = new MeshBuilder();
        if (level == 1) {
            m.addEllipsoid(0f, 0.795f, -0.005f, 0.112f, 0.078f, 0.120f, 7, 12, 0.34f, 0.40f, 0.30f);
        } else if (level == 2) {
            m.addEllipsoid(0f, 0.795f, -0.005f, 0.114f, 0.082f, 0.122f, 7, 12, 0.26f, 0.34f, 0.44f);
            m.addBox(0f, 0.78f, 0.112f, 0.09f, 0.032f, 0.025f, 0.35f, 0.75f, 0.98f);
        } else {
            // Iconic Free Fire Lv.3 Armored Mask Helmet!
            m.addEllipsoid(0f, 0.790f, -0.004f, 0.116f, 0.088f, 0.124f, 8, 12, 0.84f, 0.86f, 0.90f);
            m.addBox(0f, 0.715f, 0.098f, 0.165f, 0.095f, 0.055f, 0.20f, 0.22f, 0.26f);
            m.addBox(0f, 0.732f, 0.126f, 0.135f, 0.022f, 0.012f, 0.98f, 0.78f, 0.20f);
        }
        return m.build();
    }

    /**
     * Upper Arm Segment for 2-Bone Analytic IK!
     * Origin (0,0,0) = Shoulder Joint; extends along +Z from z=0.00 -> z=+0.26m (Elbow).
     */
    public static Mesh buildUpperArmIK(int style) {
        MeshBuilder m = new MeshBuilder();
        float r, g, b;
        if (style == -1) { r = 0.15f; g = 0.16f; b = 0.20f; }
        else if (style == 0) { r = 0.76f; g = 0.16f; b = 0.18f; }
        else if (style == 1) { r = 0.16f; g = 0.34f; b = 0.68f; }
        else if (style == 2) { r = 0.30f; g = 0.36f; b = 0.25f; }
        else { r = 0.16f; g = 0.14f; b = 0.18f; }

        m.addEllipsoid(0f, 0f, 0.01f, 0.054f, 0.054f, 0.054f, 5, 8, r, g, b);
        m.addCylinderZ(0f, 0f, 0.01f, 0.049f, 0.24f, 10, r, g, b);
        if (style == -1) {
            m.addCylinderZ(0f, 0f, 0.11f, 0.052f, 0.03f, 10, 0.98f, 0.76f, 0.16f); // gold armband!
        }
        m.addEllipsoid(0f, 0f, 0.255f, 0.045f, 0.045f, 0.045f, 5, 8, r * 0.9f, g * 0.9f, b * 0.9f);
        return m.build();
    }

    /**
     * Forearm + Tactical Gloved Hand for 2-Bone Analytic IK!
     * Origin (0,0,0) = Elbow Joint; extends along +Z to Palm Grip Center at z=+0.25m!
     */
    public static Mesh buildForearmHandIK(int style) {
        MeshBuilder m = new MeshBuilder();
        float sr = (style == 1) ? 0.66f : 0.87f;
        float sg = (style == 1) ? 0.49f : 0.69f;
        float sb = (style == 1) ? 0.37f : 0.56f;

        // Rolled-up sleeve cuff -> toned forearm -> tactical fingerless combat glove!
        m.addCylinderZ(0f, 0f, 0.00f, 0.044f, 0.06f, 10, 0.18f, 0.19f, 0.23f);
        m.addCylinderZ(0f, 0f, 0.06f, 0.039f, 0.13f, 10, sr, sg, sb);
        // Wristband + Gloved Palm & curled fingers right around z = 0.25m!
        m.addCylinderZ(0f, 0f, 0.185f, 0.041f, 0.03f, 10, 0.14f, 0.15f, 0.18f);
        m.addBox(0f, 0f, 0.242f, 0.062f, 0.072f, 0.078f, 0.16f, 0.17f, 0.20f);
        m.addBox(0f, -0.02f, 0.275f, 0.056f, 0.048f, 0.035f, sr * 0.95f, sg * 0.95f, sb * 0.95f);
        return m.build();
    }

    /** Upper Thigh (Hip y=0 -> Knee y=-0.44m) + Lower Calf & High-Top Sneaker (Knee y=0 -> Sole y=-0.46m)! */
    public static Mesh buildUpperLeg(int style) {
        MeshBuilder m = new MeshBuilder();
        float r, g, b, tr, tg, tb;
        if (style == -1) { r = 0.14f; g = 0.15f; b = 0.19f; tr = 0.98f; tg = 0.76f; tb = 0.16f; }
        else if (style == 0) { r = 0.16f; g = 0.17f; b = 0.21f; tr = 0.80f; tg = 0.18f; tb = 0.20f; }
        else if (style == 1) { r = 0.18f; g = 0.22f; b = 0.30f; tr = 0.28f; tg = 0.76f; tb = 0.96f; }
        else if (style == 2) { r = 0.34f; g = 0.32f; b = 0.24f; tr = 0.22f; tg = 0.22f; tb = 0.20f; }
        else { r = 0.14f; g = 0.13f; b = 0.16f; tr = 0.96f; tg = 0.74f; tb = 0.20f; }

        float[] ys  = {-0.44f, -0.32f, -0.14f, 0.02f};
        float[] rxs = { 0.056f, 0.065f, 0.076f, 0.078f};
        float[] rzs = { 0.058f, 0.068f, 0.080f, 0.082f};
        float[][] cols = {{r * 0.92f, g * 0.92f, b * 0.92f}, {r, g, b}, {r, g, b}, {r, g, b}};
        m.addLoftY(0f, 0f, ys, rxs, rzs, null, cols, 12, true);
        // Tactical knee pad at y=-0.41m
        m.addBox(0f, -0.41f, 0.052f, 0.086f, 0.090f, 0.032f, 0.12f, 0.13f, 0.15f);
        m.addBox(0f, -0.22f, 0.0f, 0.156f, 0.028f, 0.156f, tr, tg, tb); // thigh strap accent!
        return m.build();
    }

    public static Mesh buildLowerLegBoot(int style) {
        MeshBuilder m = new MeshBuilder();
        float r = (style == 2) ? 0.32f : 0.15f;
        float g = (style == 2) ? 0.30f : 0.16f;
        float b = (style == 2) ? 0.22f : 0.20f;
        float ar = (style == -1) ? 0.98f : (style == 0 ? 0.85f : 0.92f);
        float ag = (style == -1) ? 0.76f : (style == 0 ? 0.20f : 0.94f);
        float ab = (style == -1) ? 0.16f : (style == 0 ? 0.22f : 0.96f);

        // Smooth calf taper from knee (y=0) -> ankle (y=-0.36m)
        float[] ys  = {-0.36f, -0.22f, -0.08f, 0.02f};
        float[] rxs = { 0.044f, 0.054f, 0.058f, 0.054f};
        float[] rzs = { 0.046f, 0.058f, 0.062f, 0.056f};
        float[][] cols = {{r, g, b}, {r, g, b}, {r, g, b}, {r, g, b}};
        m.addLoftY(0f, 0f, ys, rxs, rzs, null, cols, 10, true);

        // Sleek Free Fire High-Top Tactical Sneaker / Boot (y=-0.35 .. -0.46m)!
        m.addBox(0f, -0.38f, 0.01f, 0.098f, 0.095f, 0.12f, 0.14f, 0.15f, 0.18f);
        m.addBox(0f, -0.415f, 0.048f, 0.104f, 0.065f, 0.225f, 0.18f, 0.19f, 0.23f);
        // Clean white/gold athletic sneaker midsole!
        m.addBox(0f, -0.448f, 0.048f, 0.110f, 0.026f, 0.235f, ar, ag, ab);
        return m.build();
    }

    // ================================================================ 5 ICONIC WEAPONS (3RD-PERSON IK + 1ST-PERSON)
    // 3rd-Person Weapon Coordinate Convention:
    //   Origin (0,0,0) = Buttstock / Receiver rear
    //   Pistol Grip Center = (0.00, -0.06, 0.10)  <-- Right Hand IK target!
    //   Forend Grip Center = (0.00, -0.02, 0.34)  <-- Left Hand IK target!
    //   Barrel points along +Z!

    public static Mesh buildWeapon3P(int wType) {
        MeshBuilder m = new MeshBuilder();
        if (wType == 0) {
            // 0: G18 / USP Tactical Pistol
            m.addBox(0f, 0.015f, 0.14f, 0.036f, 0.044f, 0.21f, 0.22f, 0.24f, 0.28f);
            m.addCylinderZ(0f, 0.018f, 0.24f, 0.011f, 0.05f, 8, 0.12f, 0.13f, 0.15f);
            m.addBox(0f, -0.050f, 0.095f, 0.032f, 0.105f, 0.046f, 0.14f, 0.15f, 0.17f);
            m.addBox(0f, 0.040f, 0.23f, 0.008f, 0.010f, 0.012f, 0.20f, 0.98f, 0.45f);
        } else if (wType == 1) {
            // 1: M1887 Lever/Pump Double-Barrel Shotgun (Wood stock + gunmetal twin barrels!)
            m.addBox(0f, -0.015f, -0.04f, 0.044f, 0.075f, 0.18f, 0.52f, 0.31f, 0.16f); // walnut stock
            m.addBox(0f, 0.005f, 0.14f, 0.050f, 0.068f, 0.20f, 0.26f, 0.28f, 0.32f);   // steel receiver
            m.addBox(0f, -0.058f, 0.095f, 0.036f, 0.095f, 0.048f, 0.48f, 0.28f, 0.15f); // grip
            m.addCylinderZ(-0.013f, 0.022f, 0.24f, 0.014f, 0.44f, 8, 0.18f, 0.20f, 0.24f);
            m.addCylinderZ( 0.013f, 0.022f, 0.24f, 0.014f, 0.44f, 8, 0.18f, 0.20f, 0.24f);
            m.addBox(0f, -0.015f, 0.35f, 0.052f, 0.046f, 0.20f, 0.54f, 0.33f, 0.17f);   // wood forend!
        } else if (wType == 2) {
            // 2: MP40 Submachine Gun (Compact rusher powerhouse + vertical mag + gold trim!)
            m.addBox(0f, 0.00f, -0.03f, 0.032f, 0.048f, 0.14f, 0.16f, 0.17f, 0.20f);
            m.addBox(0f, 0.012f, 0.16f, 0.048f, 0.066f, 0.28f, 0.20f, 0.22f, 0.26f);
            m.addBox(0f, 0.048f, 0.16f, 0.036f, 0.012f, 0.24f, 0.96f, 0.74f, 0.18f);   // Cobra/Gold skin stripe!
            m.addBox(0f, -0.058f, 0.095f, 0.034f, 0.105f, 0.046f, 0.14f, 0.14f, 0.16f); // pistol grip
            m.addBox(0f, -0.105f, 0.28f, 0.028f, 0.17f, 0.040f, 0.15f, 0.16f, 0.19f);   // iconic vertical MP40 mag!
            m.addBox(0f, -0.015f, 0.34f, 0.044f, 0.044f, 0.14f, 0.18f, 0.19f, 0.22f);   // handguard
            m.addCylinderZ(0f, 0.015f, 0.30f, 0.013f, 0.22f, 8, 0.14f, 0.15f, 0.18f);
        } else if (wType == 3) {
            // 3: SCAR Assault Rifle (Tan/Gold Tactical AR + 2x Red-Dot Optic + Curved Mag!)
            m.addBox(0f, -0.005f, -0.04f, 0.044f, 0.082f, 0.17f, 0.72f, 0.62f, 0.44f); // SCAR polymer stock
            m.addBox(0f, 0.012f, 0.18f, 0.052f, 0.076f, 0.30f, 0.76f, 0.66f, 0.48f);   // upper receiver
            m.addBox(0f, -0.058f, 0.10f, 0.036f, 0.105f, 0.048f, 0.16f, 0.16f, 0.18f); // pistol grip
            m.addBox(0f, -0.095f, 0.22f, 0.032f, 0.145f, 0.058f, 0.20f, 0.20f, 0.23f); // 30-rd magazine
            m.addBox(0f, -0.005f, 0.36f, 0.048f, 0.058f, 0.18f, 0.22f, 0.23f, 0.26f);  // quad-rail handguard
            m.addCylinderZ(0f, 0.014f, 0.44f, 0.013f, 0.22f, 8, 0.14f, 0.15f, 0.18f);
            // Red-dot holographic optic on top rail
            m.addBox(0f, 0.068f, 0.17f, 0.038f, 0.040f, 0.075f, 0.15f, 0.16f, 0.19f);
            m.addBox(0f, 0.072f, 0.17f, 0.024f, 0.024f, 0.012f, 0.25f, 0.92f, 0.98f);
        } else {
            // 4: AWM Bolt-Action Sniper Rifle (Arctic Olive Chassis + Big 8x Telescopic Scope + Long Barrel!)
            m.addBox(0f, -0.008f, -0.05f, 0.044f, 0.082f, 0.19f, 0.24f, 0.36f, 0.24f);
            m.addBox(0f, 0.008f, 0.20f, 0.050f, 0.068f, 0.34f, 0.26f, 0.40f, 0.26f);
            m.addBox(0f, -0.058f, 0.10f, 0.036f, 0.105f, 0.048f, 0.15f, 0.16f, 0.18f);
            m.addBox(0f, -0.065f, 0.23f, 0.036f, 0.085f, 0.085f, 0.16f, 0.17f, 0.19f); // .300 Magnum box mag
            m.addBox(0f, -0.008f, 0.38f, 0.046f, 0.052f, 0.20f, 0.24f, 0.36f, 0.24f);
            m.addCylinderZ(0f, 0.018f, 0.46f, 0.014f, 0.38f, 8, 0.15f, 0.16f, 0.19f);  // long sniper barrel
            m.addBox(0f, 0.018f, 0.84f, 0.034f, 0.028f, 0.055f, 0.12f, 0.13f, 0.15f);  // muzzle brake!
            // Large 8x Sniper Scope!
            m.addCylinderZ(0f, 0.072f, 0.10f, 0.022f, 0.24f, 10, 0.14f, 0.15f, 0.18f);
            m.addCylinderZ(0f, 0.072f, 0.31f, 0.028f, 0.05f, 10, 0.12f, 0.13f, 0.16f);
            m.addCylinderZ(0f, 0.072f, 0.355f, 0.024f, 0.008f, 10, 0.22f, 0.85f, 0.98f);
        }
        return m.build();
    }

    /** 1st-Person Viewmodel Weapon (points along -Z in camera space for FPP mode!). */
    public static Mesh buildWeapon1P(int wType) {
        MeshBuilder m = new MeshBuilder();
        // Forearm + glove supporting weapon in FPP
        m.addBox(0.01f, -0.09f, -0.22f, 0.07f, 0.07f, 0.24f, 0.16f, 0.17f, 0.20f);
        if (wType == 0) {
            m.addBox(0f, 0.01f, -0.14f, 0.052f, 0.058f, 0.28f, 0.22f, 0.24f, 0.28f);
            m.addBox(0f, -0.07f, -0.04f, 0.044f, 0.13f, 0.062f, 0.14f, 0.15f, 0.17f);
            m.addBox(0f, 0.044f, -0.26f, 0.010f, 0.014f, 0.016f, 0.25f, 0.98f, 0.45f);
        } else if (wType == 1) {
            m.addBox(0f, -0.01f, -0.12f, 0.064f, 0.082f, 0.28f, 0.26f, 0.28f, 0.32f);
            m.addCylinderZ(-0.018f, 0.02f, -0.64f, 0.018f, 0.50f, 10, 0.18f, 0.20f, 0.24f);
            m.addCylinderZ( 0.018f, 0.02f, -0.64f, 0.018f, 0.50f, 10, 0.18f, 0.20f, 0.24f);
            m.addBox(0f, -0.025f, -0.38f, 0.068f, 0.058f, 0.24f, 0.54f, 0.33f, 0.17f);
        } else if (wType == 2) {
            m.addBox(0f, 0.00f, -0.20f, 0.060f, 0.082f, 0.38f, 0.20f, 0.22f, 0.26f);
            m.addBox(0f, 0.046f, -0.20f, 0.044f, 0.014f, 0.34f, 0.96f, 0.74f, 0.18f);
            m.addBox(0f, -0.13f, -0.28f, 0.036f, 0.20f, 0.050f, 0.15f, 0.16f, 0.19f);
            m.addCylinderZ(0f, 0.01f, -0.56f, 0.016f, 0.24f, 10, 0.14f, 0.15f, 0.18f);
        } else if (wType == 3) {
            m.addBox(0f, 0.00f, -0.22f, 0.066f, 0.090f, 0.44f, 0.74f, 0.64f, 0.46f);
            m.addBox(0f, -0.11f, -0.24f, 0.040f, 0.17f, 0.072f, 0.20f, 0.20f, 0.23f);
            m.addCylinderZ(0f, 0.01f, -0.66f, 0.016f, 0.26f, 10, 0.14f, 0.15f, 0.18f);
            m.addBox(0f, 0.068f, -0.18f, 0.048f, 0.048f, 0.09f, 0.15f, 0.16f, 0.19f);
            m.addBox(0f, 0.072f, -0.18f, 0.032f, 0.028f, 0.012f, 0.25f, 0.92f, 0.98f);
        } else {
            m.addBox(0f, 0.00f, -0.24f, 0.064f, 0.085f, 0.48f, 0.26f, 0.40f, 0.26f);
            m.addCylinderZ(0f, 0.015f, -0.82f, 0.017f, 0.42f, 10, 0.15f, 0.16f, 0.19f);
            m.addCylinderZ(0f, 0.078f, -0.34f, 0.028f, 0.28f, 12, 0.14f, 0.15f, 0.18f);
            m.addCylinderZ(0f, 0.078f, -0.345f, 0.024f, 0.008f, 12, 0.22f, 0.85f, 0.98f);
        }
        return m.build();
    }

    // ================================================================ 3D DRIVEABLE VEHICLES
    /**
     * Vehicle 0: Tactical Open-Top 4x4 Battleground Jeep!
     * Faces +Z; length ~3.5m (-1.75..+1.75), width ~1.85m, ground clearance y=0.36m.
     */
    public static Mesh buildJeepBody() {
        MeshBuilder m = new MeshBuilder();
        float r = 0.29f, g = 0.36f, b = 0.24f; // military olive-khaki
        // Heavy steel chassis frame + front/rear bumpers
        m.addBox(0f, 0.46f, 0f, 1.72f, 0.26f, 3.40f, 0.16f, 0.17f, 0.19f);
        m.addBox(0f, 0.44f, 1.76f, 1.82f, 0.20f, 0.18f, 0.12f, 0.12f, 0.14f);
        m.addBox(0f, 0.44f, -1.76f, 1.82f, 0.20f, 0.18f, 0.12f, 0.12f, 0.14f);

        // Front engine hood + side fenders + rear tub walls
        m.addBox(0f, 0.82f, 1.05f, 1.66f, 0.50f, 1.28f, r, g, b);
        m.addBox(0f, 1.08f, 1.02f, 1.44f, 0.08f, 1.12f, r * 1.08f, g * 1.08f, b * 1.08f); // hood bulge
        // Glowing round headlights + grille slats!
        m.addCylinderZ(-0.56f, 0.84f, 1.68f, 0.14f, 0.05f, 10, 1.0f, 0.96f, 0.78f);
        m.addCylinderZ( 0.56f, 0.84f, 1.68f, 0.14f, 0.05f, 10, 1.0f, 0.96f, 0.78f);
        m.addBox(0f, 0.82f, 1.70f, 0.76f, 0.34f, 0.04f, 0.14f, 0.15f, 0.16f);

        // Cabin side doors/tub + rear tailgate + spare wheel on back!
        m.addBox(-0.80f, 0.84f, -0.45f, 0.14f, 0.52f, 2.35f, r, g, b);
        m.addBox( 0.80f, 0.84f, -0.45f, 0.14f, 0.52f, 2.35f, r, g, b);
        m.addBox(0f, 0.84f, -1.58f, 1.68f, 0.52f, 0.14f, r, g, b);
        m.addCylinderZ(0f, 0.96f, -1.80f, 0.38f, 0.20f, 12, 0.14f, 0.15f, 0.17f); // spare tire!
        // Tail lights
        m.addBox(-0.66f, 0.82f, -1.66f, 0.22f, 0.12f, 0.04f, 0.95f, 0.18f, 0.16f);
        m.addBox( 0.66f, 0.82f, -1.66f, 0.22f, 0.12f, 0.04f, 0.95f, 0.18f, 0.16f);

        // Interior bucket seats + dashboard + steering wheel
        m.addBox(-0.42f, 0.88f, -0.15f, 0.52f, 0.58f, 0.48f, 0.18f, 0.17f, 0.16f);
        m.addBox( 0.42f, 0.88f, -0.15f, 0.52f, 0.58f, 0.48f, 0.18f, 0.17f, 0.16f);
        m.addBox(0f, 0.92f, 0.36f, 1.50f, 0.32f, 0.22f, 0.15f, 0.16f, 0.18f);
        m.addCylinderZ(-0.42f, 1.06f, 0.18f, 0.18f, 0.04f, 10, 0.10f, 0.10f, 0.12f);

        // Windshield frame + tinted glass + tubular roll-cage!
        m.addBox(-0.78f, 1.38f, 0.38f, 0.08f, 0.66f, 0.08f, 0.14f, 0.15f, 0.17f);
        m.addBox( 0.78f, 1.38f, 0.38f, 0.08f, 0.66f, 0.08f, 0.14f, 0.15f, 0.17f);
        m.addBox(0f, 1.68f, 0.38f, 1.64f, 0.08f, 0.08f, 0.14f, 0.15f, 0.17f);
        m.addBox(0f, 1.36f, 0.38f, 1.48f, 0.54f, 0.03f, 0.48f, 0.76f, 0.92f); // windshield glass
        // Rear roll-bar + roof bars
        m.addBox(-0.76f, 1.38f, -0.85f, 0.08f, 0.66f, 0.08f, 0.14f, 0.15f, 0.17f);
        m.addBox( 0.76f, 1.38f, -0.85f, 0.08f, 0.66f, 0.08f, 0.14f, 0.15f, 0.17f);
        m.addBox(0f, 1.68f, -0.85f, 1.60f, 0.08f, 0.08f, 0.14f, 0.15f, 0.17f);
        m.addBox(-0.76f, 1.68f, -0.24f, 0.07f, 0.07f, 1.25f, 0.14f, 0.15f, 0.17f);
        m.addBox( 0.76f, 1.68f, -0.24f, 0.07f, 0.07f, 1.25f, 0.14f, 0.15f, 0.17f);
        return m.build();
    }

    /** Vehicle 1: Monster Sports Pickup Truck (Free Fire Blue/Gold Pickup!). */
    public static Mesh buildPickupBody() {
        MeshBuilder m = new MeshBuilder();
        float r = 0.14f, g = 0.42f, b = 0.84f; // electric racing blue!
        m.addBox(0f, 0.48f, 0f, 1.80f, 0.28f, 3.80f, 0.15f, 0.16f, 0.18f);
        // Front hood + racing stripe + bull-bar
        m.addBox(0f, 0.86f, 1.22f, 1.76f, 0.54f, 1.28f, r, g, b);
        m.addBox(0f, 1.14f, 1.22f, 0.44f, 0.03f, 1.24f, 0.98f, 0.78f, 0.18f);
        m.addBox(0f, 0.64f, 1.92f, 1.72f, 0.36f, 0.14f, 0.12f, 0.13f, 0.15f);
        m.addBox(-0.62f, 0.88f, 1.87f, 0.30f, 0.16f, 0.05f, 1.0f, 0.96f, 0.82f);
        m.addBox( 0.62f, 0.88f, 1.87f, 0.30f, 0.16f, 0.05f, 1.0f, 0.96f, 0.82f);

        // Enclosed Sport Cab + Tinted Windows + Roof Light-Bar!
        m.addBox(0f, 0.86f, 0.10f, 1.76f, 0.54f, 1.08f, r, g, b);
        m.addBox(0f, 1.44f, 0.05f, 1.62f, 0.62f, 1.02f, 0.22f, 0.32f, 0.46f);
        m.addBox(0f, 1.74f, 0.05f, 1.66f, 0.08f, 1.06f, r, g, b);
        for (int i = -2; i <= 2; i++) {
            m.addBox(i * 0.28f, 1.84f, 0.46f, 0.16f, 0.12f, 0.10f, 1.0f, 0.92f, 0.55f);
        }

        // Open Rear Pickup Cargo Bed!
        m.addBox(-0.82f, 0.86f, -1.18f, 0.14f, 0.54f, 1.48f, r, g, b);
        m.addBox( 0.82f, 0.86f, -1.18f, 0.14f, 0.54f, 1.48f, r, g, b);
        m.addBox(0f, 0.86f, -1.86f, 1.76f, 0.54f, 0.14f, r, g, b);
        m.addBox(-0.68f, 0.86f, -1.94f, 0.24f, 0.14f, 0.04f, 0.96f, 0.18f, 0.16f);
        m.addBox( 0.68f, 0.86f, -1.94f, 0.24f, 0.14f, 0.04f, 0.96f, 0.18f, 0.16f);
        return m.build();
    }

    /** 3D Off-Road Tire + Silver Alloy Spoke Rim (centered at 0,0,0, spins around X!). */
    public static Mesh buildVehicleWheel() {
        MeshBuilder m = new MeshBuilder();
        m.addCylinderX(-0.16f, 0f, 0f, 0.40f, 0.32f, 14, 0.13f, 0.14f, 0.16f);
        m.addCylinderX(-0.17f, 0f, 0f, 0.23f, 0.34f, 10, 0.76f, 0.79f, 0.84f);
        m.addBox(0f, 0f, 0f, 0.36f, 0.40f, 0.07f, 0.28f, 0.30f, 0.34f);
        m.addBox(0f, 0f, 0f, 0.36f, 0.07f, 0.40f, 0.28f, 0.30f, 0.34f);
        return m.build();
    }

    // ================================================================ CURVED 3D GLOO WALL SHIELD!
    /**
     * Signature Free Fire Curved 3D Gloo Wall!
     * Centered at (0, y=0..2.05m, 0), facing +Z; 2.65m wide curved crystal arc!
     */
    public static Mesh buildGlooWall() {
        MeshBuilder m = new MeshBuilder();
        int panels = 5;
        float halfSpan = 0.62f; // radians (~71 deg arc)
        float rad = 2.25f;
        float thick = 0.28f;
        float h = 2.02f;
        for (int i = 0; i < panels; i++) {
            float a0 = -halfSpan + (2f * halfSpan * i) / panels;
            float a1 = -halfSpan + (2f * halfSpan * (i + 1)) / panels;
            float x0 = (float) Math.sin(a0) * rad, z0 = (float) (Math.cos(a0) * rad - rad);
            float x1 = (float) Math.sin(a1) * rad, z1 = (float) (Math.cos(a1) * rad - rad);
            float xb0 = x0 * 0.88f, zb0 = z0 - thick;
            float xb1 = x1 * 0.88f, zb1 = z1 - thick;
            float topH = h - Math.abs(i - 2) * 0.10f; // cool sculpted Free Fire Gloo crest!
            float u0 = i / (float) panels, u1 = (i + 1) / (float) panels;

            // Front curved crystal face
            m.quad(x0, 0f, z0, u0, 1f,  x1, 0f, z1, u1, 1f,
                   x1, topH, z1, u1, 0f,  x0, topH, z0, u0, 0f,
                   (x0 + x1) * 0.2f, 0.1f, 1f, 0.88f, 0.98f, 1.0f);
            // Back curved face
            m.quad(xb1, 0f, zb1, u1, 1f,  xb0, 0f, zb0, u0, 1f,
                   xb0, topH, zb0, u0, 0f,  xb1, topH, zb1, u1, 0f,
                   0f, 0.1f, -1f, 0.72f, 0.90f, 1.0f);
            // Solid top ridge (walkable if jumped onto!)
            m.quad(x0, topH, z0, u0, 1f,  x1, topH, z1, u1, 1f,
                   xb1, topH, zb1, u1, 0f,  xb0, topH, zb0, u0, 0f,
                   0f, 1f, 0f, 0.95f, 1.0f, 1.0f);
        }
        // Glowing base anchor crystal
        m.addBox(0f, 0.12f, -0.18f, 2.30f, 0.24f, 0.42f, 0.55f, 0.90f, 1.0f);
        return m.build();
    }

    // ================================================================ OPEN-WORLD PROPS & LOOT PICKUPS
    public static Mesh buildTreeMesh() {
        MeshBuilder m = new MeshBuilder();
        m.addCylinderY(0f, 0f, 0f, 0.30f, 0.20f, 2.4f, 10, 0.42f, 0.27f, 0.15f);
        // 3 lush sunlit tropical/pine foliage tiers
        m.addCylinderY(0f, 1.8f, 0f, 1.55f, 0.35f, 1.55f, 10, 0.18f, 0.52f, 0.20f);
        m.addCylinderY(0f, 2.8f, 0f, 1.25f, 0.28f, 1.40f, 10, 0.22f, 0.60f, 0.23f);
        m.addCylinderY(0f, 3.7f, 0f, 0.90f, 0.05f, 1.25f, 10, 0.28f, 0.68f, 0.26f);
        return m.build();
    }

    public static Mesh buildBoulderMesh() {
        MeshBuilder m = new MeshBuilder();
        m.addEllipsoid(0f, 0.42f, 0f, 0.78f, 0.56f, 0.70f, 6, 9, 0.52f, 0.53f, 0.55f);
        m.addEllipsoid(0.32f, 0.28f, 0.25f, 0.46f, 0.38f, 0.44f, 5, 8, 0.46f, 0.47f, 0.50f);
        return m.build();
    }

    public static Mesh buildSupplyCrateMesh() {
        MeshBuilder m = new MeshBuilder();
        m.addBox(0f, 0.45f, 0f, 0.88f, 0.90f, 0.88f, 0.62f, 0.44f, 0.24f);
        m.addBox(0f, 0.86f, 0f, 0.92f, 0.10f, 0.92f, 0.24f, 0.26f, 0.30f);
        m.addBox(0f, 0.06f, 0f, 0.92f, 0.10f, 0.92f, 0.24f, 0.26f, 0.30f);
        return m.build();
    }

    public static Mesh buildBarrelMesh() {
        MeshBuilder m = new MeshBuilder();
        m.addCylinderY(0f, 0f, 0f, 0.34f, 0.34f, 0.98f, 14, 0.82f, 0.18f, 0.16f);
        m.addCylinderY(0f, 0.30f, 0f, 0.355f, 0.355f, 0.06f, 14, 0.94f, 0.76f, 0.20f);
        m.addCylinderY(0f, 0.64f, 0f, 0.355f, 0.355f, 0.06f, 14, 0.94f, 0.76f, 0.20f);
        return m.build();
    }

    public static Mesh buildMedkitPickup() {
        MeshBuilder m = new MeshBuilder();
        m.addBox(0f, 0.14f, 0f, 0.44f, 0.24f, 0.34f, 0.95f, 0.97f, 0.99f);
        m.addBox(0f, 0.27f, 0f, 0.20f, 0.025f, 0.065f, 0.15f, 0.88f, 0.38f);
        m.addBox(0f, 0.27f, 0f, 0.065f, 0.025f, 0.20f, 0.15f, 0.88f, 0.38f);
        return m.build();
    }

    public static Mesh buildAmmoPickup() {
        MeshBuilder m = new MeshBuilder();
        m.addBox(0f, 0.14f, 0f, 0.40f, 0.24f, 0.26f, 0.24f, 0.34f, 0.22f);
        m.addBox(0f, 0.16f, 0f, 0.41f, 0.06f, 0.27f, 0.98f, 0.76f, 0.18f);
        return m.build();
    }

    public static Mesh buildGlooOrbPickup() {
        MeshBuilder m = new MeshBuilder();
        m.addCylinderY(0f, 0.04f, 0f, 0.16f, 0.16f, 0.06f, 10, 0.22f, 0.26f, 0.32f);
        m.addEllipsoid(0f, 0.22f, 0f, 0.18f, 0.20f, 0.18f, 7, 12, 0.22f, 0.88f, 1.0f);
        return m.build();
    }

    /** Translucent 3D Safe Zone Ring Cylinder (unit radius=1, height=14m, open top/bottom). */
    public static Mesh buildSafeZoneCylinder() {
        MeshBuilder m = new MeshBuilder();
        int segs = 36;
        for (int i = 0; i < segs; i++) {
            float a0 = (float) (i * 2.0 * Math.PI / segs);
            float a1 = (float) ((i + 1) * 2.0 * Math.PI / segs);
            float x0 = (float) Math.cos(a0), z0 = (float) Math.sin(a0);
            float x1 = (float) Math.cos(a1), z1 = (float) Math.sin(a1);
            // Both inward & outward faces so visible from inside & outside!
            m.quad(x0, 0f, z0, 0, 1,  x1, 0f, z1, 1, 1,
                   x1, 14f, z1, 1, 0,  x0, 14f, z0, 0, 0,
                   -x0, 0f, -z0, 0.22f, 0.68f, 1.0f);
            m.quad(x1, 0f, z1, 1, 1,  x0, 0f, z0, 0, 1,
                   x0, 14f, z0, 0, 0,  x1, 14f, z1, 1, 0,
                   x0, 0f, z0, 0.22f, 0.68f, 1.0f);
        }
        return m.build();
    }

    public static Mesh buildMuzzleFlash() {
        MeshBuilder m = new MeshBuilder();
        m.addBox(0f, 0f, 0f, 0.24f, 0.045f, 0.045f, 1.0f, 0.94f, 0.52f);
        m.addBox(0f, 0f, 0f, 0.045f, 0.24f, 0.045f, 1.0f, 0.88f, 0.36f);
        m.addBox(0f, 0f, 0f, 0.045f, 0.045f, 0.24f, 1.0f, 0.97f, 0.75f);
        return m.build();
    }

    public static Mesh buildTracerCube() {
        MeshBuilder m = new MeshBuilder();
        m.addBox(0f, 0f, 0f, 1f, 1f, 1f, 1f, 1f, 1f);
        return m.build();
    }
}
