package com.godex.gxfps;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.List;

/**
 * Procedural 3D mesh generator for GX Dead Zone 3D.
 * Builds smooth-shaded organic limbs, helmets, armor, detailed 3D firearms,
 * props, pickups, and VFX meshes in pure Java (zero external .obj files).
 *
 * Interleaved vertex layout (STRIDE = 10 floats = 40 bytes):
 *   pos.x, pos.y, pos.z,  norm.x, norm.y, norm.z,  r, g, b, spec
 */
public class MeshBuilder {

    public static final int FLOATS_PER_VERT = 10;
    public static final int STRIDE_BYTES = FLOATS_PER_VERT * 4;

    public static class Mesh {
        public final FloatBuffer buf;
        public final int count;
        public int vbo;

        public Mesh(FloatBuffer buf, int count) {
            this.buf = buf;
            this.count = count;
        }
    }

    public static class Models {
        // 0=Raider, 1=Soldier, 2=Heavy, 3=Lobby Player Operator
        public final Mesh[] torso = new Mesh[4];
        public final Mesh[] head = new Mesh[4];
        public final Mesh[] upperArm = new Mesh[4];
        public final Mesh[] foreArm = new Mesh[4];
        public final Mesh[] thigh = new Mesh[4];
        public final Mesh[] shin = new Mesh[4];

        // Enemy held weapons
        public Mesh enemyMachete;
        public Mesh enemyCarbine;
        public Mesh enemyMinigun;

        // 3rd-person weapons for Lobby Operator (0=Pistol, 1=Shotgun, 2=Rifle)
        public final Mesh[] tpWeapon = new Mesh[3];

        // 1st-person viewmodel weapons + moving actions + gloved forearm
        public Mesh vmPistolFrame, vmPistolSlide;
        public Mesh vmShotgunBody, vmShotgunPump;
        public Mesh vmRifleBody, vmRifleBolt;
        public Mesh vmForearm;

        // World props (0=crate, 1=barrel, 2=sandbag) & pickups (0=med, 1=ammo, 2=sg, 3=ar)
        public final Mesh[] props = new Mesh[3];
        public final Mesh[] picks = new Mesh[4];

        // VFX & Lobby showcase meshes
        public Mesh unitBox;
        public Mesh shellCasing;
        public Mesh muzzleFlash;
        public Mesh dropShadow;
        public Mesh lobbyPad;
    }

    // ---------------------------------------------------------------- builder state
    private final List<Float> data = new ArrayList<Float>(4096);

    private void v(float x, float y, float z, float nx, float ny, float nz,
                   float r, float g, float b, float spec) {
        float len = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
        if (len > 1e-5f) {
            nx /= len; ny /= len; nz /= len;
        } else {
            nx = 0f; ny = 1f; nz = 0f;
        }
        data.add(x); data.add(y); data.add(z);
        data.add(nx); data.add(ny); data.add(nz);
        data.add(clamp01(r)); data.add(clamp01(g)); data.add(clamp01(b)); data.add(clamp01(spec));
    }

    private static float clamp01(float v) {
        return v < 0f ? 0f : (v > 1f ? 1f : v);
    }

    public Mesh finish() {
        return build();
    }

    private Mesh build() {
        int floats = data.size();
        float[] arr = new float[floats];
        for (int i = 0; i < floats; i++) arr[i] = data.get(i);
        ByteBuffer bb = ByteBuffer.allocateDirect(floats * 4);
        bb.order(ByteOrder.nativeOrder());
        FloatBuffer fb = bb.asFloatBuffer();
        fb.put(arr);
        fb.position(0);
        data.clear();
        return new Mesh(fb, floats / FLOATS_PER_VERT);
    }

    private void tri(float x0, float y0, float z0, float nx0, float ny0, float nz0,
                     float x1, float y1, float z1, float nx1, float ny1, float nz1,
                     float x2, float y2, float z2, float nx2, float ny2, float nz2,
                     float r, float g, float b, float spec) {
        v(x0, y0, z0, nx0, ny0, nz0, r, g, b, spec);
        v(x1, y1, z1, nx1, ny1, nz1, r, g, b, spec);
        v(x2, y2, z2, nx2, ny2, nz2, r, g, b, spec);
    }

    private void quadFlat(float x0, float y0, float z0,
                          float x1, float y1, float z1,
                          float x2, float y2, float z2,
                          float x3, float y3, float z3,
                          float nx, float ny, float nz,
                          float r, float g, float b, float spec) {
        v(x0, y0, z0, nx, ny, nz, r, g, b, spec);
        v(x1, y1, z1, nx, ny, nz, r, g, b, spec);
        v(x2, y2, z2, nx, ny, nz, r, g, b, spec);
        v(x0, y0, z0, nx, ny, nz, r, g, b, spec);
        v(x2, y2, z2, nx, ny, nz, r, g, b, spec);
        v(x3, y3, z3, nx, ny, nz, r, g, b, spec);
    }

    /** Axis-aligned box centered at (cx, cy, cz) with full dimensions (sx, sy, sz). */
    public void addBox(float cx, float cy, float cz, float sx, float sy, float sz,
                       float r, float g, float b, float spec) {
        float x0 = cx - sx * 0.5f, x1 = cx + sx * 0.5f;
        float y0 = cy - sy * 0.5f, y1 = cy + sy * 0.5f;
        float z0 = cz - sz * 0.5f, z1 = cz + sz * 0.5f;
        float rt = r * 1.06f, gt = g * 1.06f, bt = b * 1.06f;
        float rb = r * 0.86f, gb = g * 0.86f, bb = b * 0.86f;
        // +Z front
        quadFlat(x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1, 0, 0, 1, r, g, b, spec);
        // -Z back
        quadFlat(x1, y0, z0, x0, y0, z0, x0, y1, z0, x1, y1, z0, 0, 0, -1, r, g, b, spec);
        // +X right
        quadFlat(x1, y0, z1, x1, y0, z0, x1, y1, z0, x1, y1, z1, 1, 0, 0, r * 0.96f, g * 0.96f, b * 0.96f, spec);
        // -X left
        quadFlat(x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0, -1, 0, 0, r * 0.96f, g * 0.96f, b * 0.96f, spec);
        // +Y top
        quadFlat(x0, y1, z1, x1, y1, z1, x1, y1, z0, x0, y1, z0, 0, 1, 0, rt, gt, bt, spec);
        // -Y bottom
        quadFlat(x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1, 0, -1, 0, rb, gb, bb, spec);
    }

    /** Pitch-rotated box around X axis (deg) centered at (cx, cy, cz) - great for grips & mags. */
    public void addPitchedBox(float cx, float cy, float cz, float sx, float sy, float sz,
                              float pitchDeg, float r, float g, float b, float spec) {
        float rad = (float) Math.toRadians(pitchDeg);
        float co = (float) Math.cos(rad), si = (float) Math.sin(rad);
        float hx = sx * 0.5f, hy = sy * 0.5f, hz = sz * 0.5f;
        float[][] corners = new float[8][3];
        int k = 0;
        for (int iy = -1; iy <= 1; iy += 2) {
            for (int iz = -1; iz <= 1; iz += 2) {
                for (int ix = -1; ix <= 1; ix += 2) {
                    float ly = iy * hy, lz = iz * hz;
                    corners[k][0] = cx + ix * hx;
                    corners[k][1] = cy + ly * co - lz * si;
                    corners[k][2] = cz + ly * si + lz * co;
                    k++;
                }
            }
        }
        // indices: bit0=x, bit1=z, bit2=y -> 0:(-,-,-) 1:(+,-,-) 2:(-,+,-) 3:(+,+,-) 4:(-,-,+) 5:(+,-,+) 6:(-,+,+) 7:(+,+,+)
        addRotQuad(corners, 2, 3, 7, 6, 0, -si, co, r, g, b, spec);   // +Z
        addRotQuad(corners, 1, 0, 4, 5, 0, si, -co, r, g, b, spec);   // -Z
        addRotQuad(corners, 3, 1, 5, 7, 1, 0, 0, r, g, b, spec);      // +X
        addRotQuad(corners, 0, 2, 6, 4, -1, 0, 0, r, g, b, spec);     // -X
        addRotQuad(corners, 6, 7, 5, 4, 0, co, si, r * 1.05f, g * 1.05f, b * 1.05f, spec); // +Y
        addRotQuad(corners, 0, 1, 3, 2, 0, -co, -si, r * 0.85f, g * 0.85f, b * 0.85f, spec); // -Y
    }

    private void addRotQuad(float[][] c, int a, int b, int d, int e,
                            float nx, float ny, float nz,
                            float r, float g, float bl, float spec) {
        quadFlat(c[a][0], c[a][1], c[a][2], c[b][0], c[b][1], c[b][2],
                 c[d][0], c[d][1], c[d][2], c[e][0], c[e][1], c[e][2],
                 nx, ny, nz, r, g, bl, spec);
    }

    /** Smooth vertical tapered elliptical tube from y0 to y1 centered at (cx, cz). */
    public void addVerticalTube(float cx, float cz, float y0, float rx0, float rz0,
                                float y1, float rx1, float rz1, int segs, boolean caps,
                                float r, float g, float b, float spec) {
        float slopeY = (rx0 - rx1) / Math.max(0.001f, Math.abs(y1 - y0)) * 0.5f;
        for (int i = 0; i < segs; i++) {
            double a0 = (i * 2.0 * Math.PI) / segs;
            double a1 = ((i + 1) * 2.0 * Math.PI) / segs;
            float c0 = (float) Math.cos(a0), s0 = (float) Math.sin(a0);
            float c1 = (float) Math.cos(a1), s1 = (float) Math.sin(a1);

            float x00 = cx + c0 * rx0, z00 = cz + s0 * rz0;
            float x10 = cx + c1 * rx0, z10 = cz + s1 * rz0;
            float x11 = cx + c1 * rx1, z11 = cz + s1 * rz1;
            float x01 = cx + c0 * rx1, z01 = cz + s0 * rz1;

            tri(x00, y0, z00, c0, slopeY, s0,
                x01, y1, z01, c0, slopeY, s0,
                x11, y1, z11, c1, slopeY, s1, r, g, b, spec);
            tri(x00, y0, z00, c0, slopeY, s0,
                x11, y1, z11, c1, slopeY, s1,
                x10, y0, z10, c1, slopeY, s1, r, g, b, spec);

            if (caps) {
                float nyTop = y1 >= y0 ? 1f : -1f;
                tri(cx, y1, cz, 0, nyTop, 0, x01, y1, z01, 0, nyTop, 0, x11, y1, z11, 0, nyTop, 0,
                        r * 1.05f, g * 1.05f, b * 1.05f, spec);
                tri(cx, y0, cz, 0, -nyTop, 0, x10, y0, z10, 0, -nyTop, 0, x00, y0, z00, 0, -nyTop, 0,
                        r * 0.85f, g * 0.85f, b * 0.85f, spec);
            }
        }
    }

    /** Smooth horizontal cylinder along Z axis from z0 to z1 (great for gun barrels & scopes). */
    public void addBarrelZ(float cx, float cy, float z0, float z1, float rx, float ry,
                           int segs, boolean caps, float r, float g, float b, float spec) {
        for (int i = 0; i < segs; i++) {
            double a0 = (i * 2.0 * Math.PI) / segs;
            double a1 = ((i + 1) * 2.0 * Math.PI) / segs;
            float c0 = (float) Math.cos(a0), s0 = (float) Math.sin(a0);
            float c1 = (float) Math.cos(a1), s1 = (float) Math.sin(a1);

            float x0 = cx + c0 * rx, y0 = cy + s0 * ry;
            float x1 = cx + c1 * rx, y1 = cy + s1 * ry;

            tri(x0, y0, z0, c0, s0, 0, x1, y1, z0, c1, s1, 0, x1, y1, z1, c1, s1, 0, r, g, b, spec);
            tri(x0, y0, z0, c0, s0, 0, x1, y1, z1, c1, s1, 0, x0, y0, z1, c0, s0, 0, r, g, b, spec);
            if (caps) {
                float nz = z1 >= z0 ? 1f : -1f;
                tri(cx, cy, z1, 0, 0, nz, x0, y0, z1, 0, 0, nz, x1, y1, z1, 0, 0, nz,
                        r * 0.7f, g * 0.7f, b * 0.7f, spec);
                tri(cx, cy, z0, 0, 0, -nz, x1, y1, z0, 0, 0, -nz, x0, y0, z0, 0, 0, -nz,
                        r * 0.9f, g * 0.9f, b * 0.9f, spec);
            }
        }
    }

    /** Smooth 3D ellipsoid centered at (cx, cy, cz) with radii (rx, ry, rz). */
    public void addEllipsoid(float cx, float cy, float cz, float rx, float ry, float rz,
                             int latSegs, int lonSegs, float r, float g, float b, float spec) {
        addHemisphere(cx, cy, cz, rx, ry, rz, latSegs, lonSegs, -0.5f * (float) Math.PI, 0.5f * (float) Math.PI,
                r, g, b, spec);
    }

    public void addHemisphere(float cx, float cy, float cz, float rx, float ry, float rz,
                              int latSegs, int lonSegs, float lat0, float lat1,
                              float r, float g, float b, float spec) {
        for (int i = 0; i < latSegs; i++) {
            float p0 = lat0 + (lat1 - lat0) * (i / (float) latSegs);
            float p1 = lat0 + (lat1 - lat0) * ((i + 1) / (float) latSegs);
            float cp0 = (float) Math.cos(p0), sp0 = (float) Math.sin(p0);
            float cp1 = (float) Math.cos(p1), sp1 = (float) Math.sin(p1);
            for (int j = 0; j < lonSegs; j++) {
                double t0 = (j * 2.0 * Math.PI) / lonSegs;
                double t1 = ((j + 1) * 2.0 * Math.PI) / lonSegs;
                float ct0 = (float) Math.cos(t0), st0 = (float) Math.sin(t0);
                float ct1 = (float) Math.cos(t1), st1 = (float) Math.sin(t1);

                float nx00 = cp0 * ct0, ny00 = sp0, nz00 = cp0 * st0;
                float nx10 = cp0 * ct1, ny10 = sp0, nz10 = cp0 * st1;
                float nx11 = cp1 * ct1, ny11 = sp1, nz11 = cp1 * st1;
                float nx01 = cp1 * ct0, ny01 = sp1, nz01 = cp1 * st0;

                tri(cx + nx00 * rx, cy + ny00 * ry, cz + nz00 * rz, nx00, ny00, nz00,
                    cx + nx01 * rx, cy + ny01 * ry, cz + nz01 * rz, nx01, ny01, nz01,
                    cx + nx11 * rx, cy + ny11 * ry, cz + nz11 * rz, nx11, ny11, nz11,
                    r, g, b, spec);
                tri(cx + nx00 * rx, cy + ny00 * ry, cz + nz00 * rz, nx00, ny00, nz00,
                    cx + nx11 * rx, cy + ny11 * ry, cz + nz11 * rz, nx11, ny11, nz11,
                    cx + nx10 * rx, cy + ny10 * ry, cz + nz10 * rz, nx10, ny10, nz10,
                    r, g, b, spec);
            }
        }
    }

    // ================================================================ MASTER BUILD
    public static Models buildAll() {
        MeshBuilder mb = new MeshBuilder();
        Models m = new Models();

        mb.addBox(0, 0, 0, 1f, 1f, 1f, 1f, 1f, 1f, 0.35f);
        m.unitBox = mb.build();

        for (int t = 0; t < 4; t++) {
            m.torso[t] = mb.buildHumanTorso(t);
            m.head[t] = mb.buildHumanHead(t);
            m.upperArm[t] = mb.buildUpperArm(t);
            m.foreArm[t] = mb.buildForeArm(t);
            m.thigh[t] = mb.buildThigh(t);
            m.shin[t] = mb.buildShin(t);
        }

        m.enemyMachete = mb.buildMachete();
        m.enemyCarbine = mb.buildThirdPersonCarbine();
        m.enemyMinigun = mb.buildMinigun();

        m.tpWeapon[0] = mb.buildThirdPersonPistol();
        m.tpWeapon[1] = mb.buildThirdPersonShotgun();
        m.tpWeapon[2] = m.enemyCarbine;

        mb.buildViewmodelPistol(m);
        mb.buildViewmodelShotgun(m);
        mb.buildViewmodelRifle(m);
        m.vmForearm = mb.buildViewmodelArm();

        m.props[0] = mb.buildCrate();
        m.props[1] = mb.buildBarrel();
        m.props[2] = mb.buildSandbags();

        m.picks[0] = mb.buildMedkitPickup();
        m.picks[1] = mb.buildAmmoPickup();
        m.picks[2] = mb.buildShotgunPickup();
        m.picks[3] = mb.buildRiflePickup();

        m.shellCasing = mb.buildShellCasing();
        m.muzzleFlash = mb.buildMuzzleFlash();
        m.dropShadow = mb.buildDropShadow();
        m.lobbyPad = mb.buildLobbyPad();
        return m;
    }

    // ---------------------------------------------------------------- HUMAN CHARACTERS
    private float[] palette(int t) {
        // {skinR,G,B, shirtR,G,B, vestR,G,B, pantsR,G,B, helmR,G,B}
        if (t == 0) { // Mercenary Raider: urban tan jacket, slate cargo pants, crimson accent
            return new float[]{
                0.80f, 0.58f, 0.42f,
                0.44f, 0.34f, 0.23f,
                0.22f, 0.20f, 0.19f,
                0.20f, 0.23f, 0.28f,
                0.16f, 0.15f, 0.16f
            };
        } else if (t == 1) { // Spec-Ops Soldier: olive tactical uniform, Coyote plate carrier, FAST helmet
            return new float[]{
                0.84f, 0.65f, 0.50f,
                0.24f, 0.31f, 0.22f,
                0.46f, 0.39f, 0.27f,
                0.21f, 0.27f, 0.20f,
                0.28f, 0.34f, 0.25f
            };
        } else if (t == 2) { // Heavy Juggernaut: dark gunmetal EOD blast armor + hazard trim
            return new float[]{
                0.62f, 0.42f, 0.28f,
                0.18f, 0.20f, 0.22f,
                0.26f, 0.28f, 0.30f,
                0.15f, 0.17f, 0.19f,
                0.20f, 0.22f, 0.24f
            };
        } else { // Player Tier-1 Operator (Lobby): sleek midnight-slate stealth suit + tan/carbon rig
            return new float[]{
                0.83f, 0.64f, 0.49f,
                0.15f, 0.19f, 0.25f,
                0.38f, 0.34f, 0.26f,
                0.14f, 0.17f, 0.22f,
                0.18f, 0.21f, 0.26f
            };
        }
    }

    private Mesh buildHumanTorso(int t) {
        float[] p = palette(t);
        float wMul = (t == 2) ? 1.24f : 1.0f;
        // Pelvis + tactical belt (y = -0.04 .. 0.12)
        addVerticalTube(0, 0, -0.04f, 0.15f * wMul, 0.10f * wMul, 0.12f, 0.145f * wMul, 0.095f * wMul,
                12, true, p[9], p[10], p[11], 0.18f);
        addVerticalTube(0, 0, 0.08f, 0.155f * wMul, 0.108f * wMul, 0.135f, 0.155f * wMul, 0.108f * wMul,
                12, true, 0.12f, 0.12f, 0.13f, 0.45f);
        // Belt buckle
        addBox(0, 0.108f, 0.11f * wMul, 0.055f, 0.045f, 0.02f, 0.55f, 0.50f, 0.35f, 0.80f);

        // Tapered waist to broad athletic chest (y = 0.12 .. 0.54)
        addVerticalTube(0, 0, 0.12f, 0.142f * wMul, 0.095f * wMul, 0.34f, 0.185f * wMul, 0.120f * wMul,
                12, false, p[3], p[4], p[5], 0.18f);
        addVerticalTube(0, 0, 0.34f, 0.185f * wMul, 0.120f * wMul, 0.54f, 0.195f * wMul, 0.115f * wMul,
                12, true, p[3], p[4], p[5], 0.18f);

        // Collar / traps
        addVerticalTube(0, -0.005f, 0.52f, 0.11f * wMul, 0.09f * wMul, 0.58f, 0.085f, 0.075f,
                10, true, p[6] * 0.85f, p[7] * 0.85f, p[8] * 0.85f, 0.20f);

        if (t == 0) {
            // Raider chest harness + diagonal bandolier + hood collar
            addBox(0, 0.35f, 0.01f, 0.31f, 0.28f, 0.22f, p[6], p[7], p[8], 0.28f);
            addBox(-0.08f, 0.26f, 0.125f, 0.065f, 0.11f, 0.04f, 0.30f, 0.25f, 0.20f, 0.25f);
            addBox(0.08f, 0.26f, 0.125f, 0.065f, 0.11f, 0.04f, 0.30f, 0.25f, 0.20f, 0.25f);
            // Red mercenary armband / chest badge
            addBox(0.11f, 0.43f, 0.125f, 0.06f, 0.03f, 0.02f, 0.78f, 0.14f, 0.12f, 0.40f);
        } else {
            // Tactical Plate Carrier Vest (Soldier, Heavy, Operator)
            addBox(0, 0.35f, 0.015f, 0.33f * wMul, 0.31f, 0.235f * wMul, p[6], p[7], p[8], 0.32f);
            // Shoulder straps
            addBox(-0.11f * wMul, 0.52f, 0.01f, 0.075f, 0.06f, 0.21f * wMul, p[6], p[7], p[8], 0.30f);
            addBox(0.11f * wMul, 0.52f, 0.01f, 0.075f, 0.06f, 0.21f * wMul, p[6], p[7], p[8], 0.30f);
            // 3 Rifle Mag Pouches on front of plate carrier
            for (int i = -1; i <= 1; i++) {
                addBox(i * 0.085f * wMul, 0.27f, 0.142f * wMul, 0.068f, 0.125f, 0.045f,
                        p[6] * 0.82f, p[7] * 0.82f, p[8] * 0.82f, 0.25f);
            }
            // Tactical backpack / hydration pack on back
            addBox(0, 0.36f, -0.145f * wMul, 0.24f * wMul, 0.28f, 0.09f,
                    p[6] * 0.78f, p[7] * 0.78f, p[8] * 0.78f, 0.25f);
            if (t == 2) {
                // Juggernaut heavy ballistic collar & groin plate & hazard stripe
                addVerticalTube(0, 0, 0.50f, 0.17f, 0.15f, 0.61f, 0.16f, 0.14f, 12, false,
                        0.22f, 0.24f, 0.26f, 0.65f);
                addBox(0, 0.04f, 0.13f, 0.22f, 0.16f, 0.04f, 0.24f, 0.26f, 0.28f, 0.55f);
                addBox(0, 0.44f, 0.155f, 0.22f, 0.035f, 0.02f, 0.88f, 0.62f, 0.10f, 0.75f);
            }
        }
        return build();
    }

    private Mesh buildHumanHead(int t) {
        float[] p = palette(t);
        // Muscular neck (y = -0.02 .. 0.08)
        addVerticalTube(0, -0.01f, -0.02f, 0.062f, 0.062f, 0.08f, 0.056f, 0.058f,
                10, false, p[0] * 0.90f, p[1] * 0.90f, p[2] * 0.90f, 0.15f);

        // Sculpted skull + jawline (y = 0.07 .. 0.28)
        addEllipsoid(0, 0.185f, 0f, 0.102f, 0.118f, 0.112f, 8, 12, p[0], p[1], p[2], 0.20f);
        // Jaw / chin contour
        addVerticalTube(0, 0.02f, 0.075f, 0.068f, 0.072f, 0.155f, 0.092f, 0.092f,
                10, true, p[0] * 0.95f, p[1] * 0.95f, p[2] * 0.95f, 0.18f);
        // Nose bridge
        addPitchedBox(0, 0.175f, 0.112f, 0.026f, 0.045f, 0.028f, -15f,
                p[0] * 1.03f, p[1] * 1.03f, p[2] * 1.03f, 0.22f);
        // Ears
        addEllipsoid(-0.103f, 0.175f, -0.005f, 0.018f, 0.032f, 0.022f, 4, 6, p[0] * 0.92f, p[1] * 0.92f, p[2] * 0.92f, 0.18f);
        addEllipsoid(0.103f, 0.175f, -0.005f, 0.018f, 0.032f, 0.022f, 4, 6, p[0] * 0.92f, p[1] * 0.92f, p[2] * 0.92f, 0.18f);

        if (t == 0) {
            // Raider: dark knit beanie + lower tactical half-mask + dark eyebrows/eyes + headset
            addHemisphere(0, 0.20f, -0.005f, 0.110f, 0.105f, 0.120f, 6, 12,
                    0.05f, 0.5f * (float) Math.PI, p[12], p[13], p[14], 0.15f);
            // Lower face bandana/mask
            addVerticalTube(0, 0.018f, 0.070f, 0.074f, 0.082f, 0.155f, 0.098f, 0.104f,
                    10, true, 0.15f, 0.15f, 0.17f, 0.22f);
            // Eyes & dark tactical sunglasses
            addBox(0, 0.192f, 0.104f, 0.155f, 0.038f, 0.030f, 0.08f, 0.09f, 0.11f, 0.92f);
            // Comms ear-cup
            addBox(0.112f, 0.178f, -0.005f, 0.032f, 0.068f, 0.058f, 0.18f, 0.20f, 0.22f, 0.50f);
        } else if (t == 1 || t == 3) {
            // Soldier / Operator: FAST Ballistic Helmet + Reflective Tactical Goggles + Balaclava
            addVerticalTube(0, 0.012f, 0.065f, 0.075f, 0.082f, 0.162f, 0.098f, 0.104f,
                    10, true, 0.14f, 0.15f, 0.16f, 0.18f);
            addHemisphere(0, 0.195f, -0.006f, 0.120f, 0.118f, 0.130f, 6, 12,
                    -0.05f, 0.5f * (float) Math.PI, p[12], p[13], p[14], 0.42f);
            // Side ARC rails + ear-pro headsets
            addBox(-0.116f, 0.182f, -0.01f, 0.035f, 0.072f, 0.065f, 0.16f, 0.17f, 0.18f, 0.55f);
            addBox(0.116f, 0.182f, -0.01f, 0.035f, 0.072f, 0.065f, 0.16f, 0.17f, 0.18f, 0.55f);
            // Ballistic Visor / Goggles (sleek reflective dark/cyan-amber lens)
            addBox(0, 0.192f, 0.098f, 0.175f, 0.052f, 0.052f, 0.12f, 0.13f, 0.15f, 0.60f);
            if (t == 3) {
                addBox(0, 0.192f, 0.116f, 0.155f, 0.038f, 0.022f, 0.12f, 0.55f, 0.78f, 0.98f);
                // NVG shroud mount on forehead
                addBox(0, 0.255f, 0.118f, 0.052f, 0.045f, 0.030f, 0.15f, 0.16f, 0.18f, 0.75f);
            } else {
                addBox(0, 0.192f, 0.116f, 0.155f, 0.038f, 0.022f, 0.22f, 0.28f, 0.24f, 0.95f);
            }
        } else {
            // Heavy Juggernaut: Armored EOD Helmet + Thick Blast Face Shield + Glowing Amber Visor Slit
            addHemisphere(0, 0.185f, -0.005f, 0.138f, 0.135f, 0.145f, 6, 12,
                    -0.15f, 0.5f * (float) Math.PI, p[12], p[13], p[14], 0.65f);
            // Curved armored faceplate
            addBox(0, 0.175f, 0.105f, 0.21f, 0.16f, 0.07f, 0.25f, 0.27f, 0.30f, 0.75f);
            // Glowing tactical optic slit
            addBox(0, 0.195f, 0.136f, 0.15f, 0.026f, 0.02f, 1.0f, 0.42f, 0.08f, 1.0f);
        }
        return build();
    }

    private Mesh buildUpperArm(int t) {
        float[] p = palette(t);
        float rMul = (t == 2) ? 1.28f : 1.0f;
        // Rounded shoulder deltoid cap at pivot (0,0,0)
        addEllipsoid(0, -0.02f, 0, 0.072f * rMul, 0.075f * rMul, 0.072f * rMul,
                6, 10, p[3], p[4], p[5], 0.22f);
        if (t >= 1) {
            // Armored shoulder pauldron
            addBox(0, -0.03f, 0, 0.145f * rMul, 0.11f, 0.135f * rMul,
                    p[6] * 0.90f, p[7] * 0.90f, p[8] * 0.90f, 0.45f);
        }
        // Tapered bicep down to elbow (y = -0.03 .. -0.28)
        addVerticalTube(0, 0, -0.28f, 0.052f * rMul, 0.052f * rMul, -0.03f, 0.064f * rMul, 0.064f * rMul,
                10, true, p[3], p[4], p[5], 0.18f);
        // Elbow pad
        addEllipsoid(0, -0.27f, -0.015f, 0.048f * rMul, 0.048f, 0.052f * rMul,
                5, 8, 0.14f, 0.15f, 0.16f, 0.50f);
        return build();
    }

    private Mesh buildForeArm(int t) {
        float[] p = palette(t);
        float rMul = (t == 2) ? 1.22f : 1.0f;
        boolean bareForearm = (t == 0);
        float ar = bareForearm ? p[0] : p[3];
        float ag = bareForearm ? p[1] : p[4];
        float ab = bareForearm ? p[2] : p[5];
        // Muscular tapered forearm (y = 0 .. -0.21)
        addVerticalTube(0, 0, -0.21f, 0.040f * rMul, 0.042f * rMul, 0f, 0.053f * rMul, 0.053f * rMul,
                10, true, ar, ag, ab, 0.20f);
        // Tactical glove + curled fist (y = -0.20 .. -0.29)
        addBox(0, -0.245f, 0.008f, 0.072f * rMul, 0.085f, 0.082f * rMul, 0.13f, 0.14f, 0.15f, 0.42f);
        // Carbon knuckle guard
        addBox(0, -0.24f, 0.046f * rMul, 0.068f * rMul, 0.032f, 0.02f, 0.24f, 0.26f, 0.28f, 0.75f);
        return build();
    }

    private Mesh buildThigh(int t) {
        float[] p = palette(t);
        float rMul = (t == 2) ? 1.22f : 1.0f;
        // Hip ball joint + muscular thigh (y = 0 .. -0.40)
        addEllipsoid(0, -0.02f, 0, 0.082f * rMul, 0.080f, 0.082f * rMul,
                5, 10, p[9], p[10], p[11], 0.18f);
        addVerticalTube(0, 0, -0.40f, 0.064f * rMul, 0.066f * rMul, -0.02f, 0.082f * rMul, 0.084f * rMul,
                10, true, p[9], p[10], p[11], 0.18f);
        // Side cargo pocket / drop-leg holster detail
        addBox(0.065f * rMul, -0.20f, 0.01f, 0.04f, 0.13f, 0.10f,
                p[9] * 0.80f, p[10] * 0.80f, p[11] * 0.80f, 0.25f);
        // Armored kneecap at bottom (-0.39)
        addEllipsoid(0, -0.39f, 0.042f * rMul, 0.056f * rMul, 0.058f, 0.045f,
                5, 8, 0.15f, 0.16f, 0.18f, 0.60f);
        return build();
    }

    private Mesh buildShin(int t) {
        float[] p = palette(t);
        float rMul = (t == 2) ? 1.22f : 1.0f;
        // Calf down to ankle (y = 0 .. -0.31)
        addVerticalTube(0, -0.005f, -0.31f, 0.048f * rMul, 0.050f * rMul, 0f, 0.064f * rMul, 0.068f * rMul,
                10, true, p[9], p[10], p[11], 0.18f);
        if (t == 2) {
            // Heavy shin armor plate
            addBox(0, -0.16f, 0.055f, 0.12f, 0.24f, 0.05f, 0.22f, 0.24f, 0.26f, 0.65f);
        }
        // Combat Boot: ankle collar + heel + extended toe box + thick tread sole (bottom at y = -0.42)
        addVerticalTube(0, 0f, -0.38f, 0.055f * rMul, 0.062f * rMul, -0.28f, 0.053f * rMul, 0.056f * rMul,
                10, true, 0.14f, 0.13f, 0.12f, 0.40f);
        addEllipsoid(0, -0.375f, 0.045f, 0.056f * rMul, 0.042f, 0.098f,
                5, 10, 0.15f, 0.14f, 0.13f, 0.45f);
        addBox(0, -0.405f, 0.035f, 0.112f * rMul, 0.032f, 0.205f, 0.08f, 0.08f, 0.09f, 0.30f);
        return build();
    }

    // ---------------------------------------------------------------- ENEMY & 3P WEAPONS
    private Mesh buildMachete() {
        // Handle at origin, gleaming steel blade extending along +Z / +Y
        addBarrelZ(0, 0, -0.08f, 0.08f, 0.022f, 0.028f, 8, true, 0.15f, 0.13f, 0.12f, 0.35f);
        addBox(0, 0, 0.085f, 0.025f, 0.09f, 0.018f, 0.25f, 0.26f, 0.28f, 0.75f);
        addBox(0, 0.01f, 0.32f, 0.014f, 0.058f, 0.46f, 0.72f, 0.76f, 0.80f, 0.95f);
        addBox(0, -0.015f, 0.33f, 0.006f, 0.022f, 0.46f, 0.90f, 0.93f, 0.96f, 1.0f);
        return build();
    }

    private Mesh buildThirdPersonPistol() {
        addPitchedBox(0, -0.05f, 0.0f, 0.038f, 0.12f, 0.052f, 14f, 0.14f, 0.15f, 0.16f, 0.35f);
        addBox(0, 0.025f, 0.07f, 0.040f, 0.048f, 0.22f, 0.26f, 0.29f, 0.33f, 0.85f);
        addBarrelZ(0, 0.03f, 0.16f, 0.21f, 0.014f, 0.014f, 8, true, 0.12f, 0.12f, 0.13f, 0.90f);
        return build();
    }

    private Mesh buildThirdPersonShotgun() {
        addPitchedBox(0, -0.03f, -0.18f, 0.048f, 0.095f, 0.26f, -10f, 0.38f, 0.24f, 0.14f, 0.35f);
        addBox(0, 0.01f, 0.05f, 0.055f, 0.075f, 0.26f, 0.22f, 0.24f, 0.27f, 0.80f);
        addBarrelZ(0, 0.032f, 0.16f, 0.62f, 0.020f, 0.020f, 10, true, 0.20f, 0.22f, 0.25f, 0.90f);
        addBarrelZ(0, -0.002f, 0.16f, 0.56f, 0.018f, 0.018f, 10, true, 0.16f, 0.18f, 0.20f, 0.85f);
        addBarrelZ(0, -0.005f, 0.22f, 0.44f, 0.030f, 0.030f, 10, true, 0.42f, 0.27f, 0.15f, 0.35f);
        return build();
    }

    private Mesh buildThirdPersonCarbine() {
        // SOPMOD Stock + Receiver + Quad Rail + STANAG Mag + Red Dot + Barrel
        addBox(0, 0.0f, -0.22f, 0.048f, 0.10f, 0.20f, 0.16f, 0.17f, 0.19f, 0.40f);
        addBox(0, 0.015f, 0.02f, 0.056f, 0.085f, 0.28f, 0.20f, 0.22f, 0.25f, 0.78f);
        addPitchedBox(0, -0.075f, -0.05f, 0.040f, 0.12f, 0.05f, 16f, 0.14f, 0.14f, 0.15f, 0.35f);
        addPitchedBox(0, -0.095f, 0.08f, 0.038f, 0.16f, 0.068f, -12f, 0.22f, 0.23f, 0.25f, 0.65f);
        addBox(0, 0.02f, 0.27f, 0.052f, 0.068f, 0.24f, 0.18f, 0.20f, 0.22f, 0.72f);
        addBarrelZ(0, 0.022f, 0.38f, 0.58f, 0.016f, 0.016f, 8, true, 0.12f, 0.13f, 0.15f, 0.92f);
        addBox(0, 0.082f, 0.04f, 0.048f, 0.052f, 0.09f, 0.15f, 0.16f, 0.18f, 0.80f);
        return build();
    }

    private Mesh buildMinigun() {
        // Heavy rotary receiver + ammo drum + 4 barrels
        addBox(0, 0, -0.05f, 0.18f, 0.18f, 0.34f, 0.20f, 0.22f, 0.24f, 0.75f);
        addBox(0, -0.14f, -0.02f, 0.22f, 0.16f, 0.22f, 0.28f, 0.32f, 0.20f, 0.45f);
        float[][] offs = {{-0.04f, 0.04f}, {0.04f, 0.04f}, {-0.04f, -0.04f}, {0.04f, -0.04f}};
        for (int i = 0; i < 4; i++) {
            addBarrelZ(offs[i][0], offs[i][1], 0.12f, 0.68f, 0.018f, 0.018f, 8, true, 0.30f, 0.33f, 0.36f, 0.92f);
        }
        addBarrelZ(0, 0, 0.52f, 0.58f, 0.078f, 0.078f, 12, true, 0.22f, 0.24f, 0.26f, 0.85f);
        return build();
    }

    // ---------------------------------------------------------------- FIRST-PERSON VIEWMODELS
    // Camera looks down -Z in view space! So forward = -Z, right = +X, up = +Y.
    private void buildViewmodelPistol(Models m) {
        // Frame, ergonomic grip, trigger guard, under-barrel tactical laser/light, barrel
        addPitchedBox(0, -0.105f, 0.045f, 0.046f, 0.165f, 0.068f, -16f, 0.15f, 0.16f, 0.18f, 0.38f);
        // Textured grip panels
        addPitchedBox(0, -0.105f, 0.045f, 0.050f, 0.120f, 0.048f, -16f, 0.24f, 0.21f, 0.17f, 0.25f);
        // Magazine baseplate
        addPitchedBox(0, -0.188f, 0.068f, 0.050f, 0.022f, 0.076f, -16f, 0.10f, 0.10f, 0.11f, 0.65f);
        // Lower polymer/alloy dust cover & rail
        addBox(0, -0.015f, -0.065f, 0.044f, 0.032f, 0.24f, 0.18f, 0.19f, 0.22f, 0.55f);
        // Trigger guard + curved trigger
        addBox(0, -0.052f, -0.025f, 0.022f, 0.012f, 0.085f, 0.14f, 0.15f, 0.16f, 0.55f);
        addBox(0, -0.035f, -0.065f, 0.022f, 0.038f, 0.012f, 0.14f, 0.15f, 0.16f, 0.55f);
        addPitchedBox(0, -0.032f, -0.020f, 0.012f, 0.032f, 0.012f, 22f, 0.45f, 0.46f, 0.48f, 0.90f);
        // Under-barrel tactical light/laser module
        addBox(0, -0.040f, -0.125f, 0.040f, 0.030f, 0.095f, 0.12f, 0.13f, 0.15f, 0.70f);
        addBarrelZ(0, -0.040f, -0.182f, -0.170f, 0.013f, 0.013f, 10, true, 0.70f, 0.92f, 1.0f, 1.0f);
        // Fixed steel barrel + threaded muzzle compensator (visible when slide blows back!)
        addBarrelZ(0, 0.022f, -0.215f, 0.02f, 0.014f, 0.014f, 12, true, 0.16f, 0.17f, 0.19f, 0.95f);
        addBox(0, 0.022f, -0.02f, 0.030f, 0.028f, 0.055f, 0.72f, 0.62f, 0.34f, 0.95f); // TiN gold/brass chamber!
        m.vmPistolFrame = build();

        // Reciprocating Machined Brushed-Steel Slide + Tritium Night Sights
        addBox(0, 0.024f, -0.065f, 0.048f, 0.046f, 0.255f, 0.30f, 0.33f, 0.38f, 0.92f);
        // Top beveled crown
        addBox(0, 0.048f, -0.065f, 0.036f, 0.010f, 0.250f, 0.36f, 0.40f, 0.45f, 0.95f);
        // Slide serrations (rear)
        for (int i = 0; i < 5; i++) {
            addBox(0, 0.022f, 0.015f + i * 0.010f, 0.051f, 0.036f, 0.004f, 0.16f, 0.18f, 0.20f, 0.70f);
        }
        // Rear iron sight notch + 2 glowing green tritium dots
        addBox(-0.013f, 0.059f, 0.048f, 0.010f, 0.015f, 0.018f, 0.12f, 0.13f, 0.14f, 0.60f);
        addBox(0.013f, 0.059f, 0.048f, 0.010f, 0.015f, 0.018f, 0.12f, 0.13f, 0.14f, 0.60f);
        addBox(-0.013f, 0.060f, 0.058f, 0.005f, 0.005f, 0.003f, 0.20f, 1.0f, 0.45f, 1.0f);
        addBox(0.013f, 0.060f, 0.058f, 0.005f, 0.005f, 0.003f, 0.20f, 1.0f, 0.45f, 1.0f);
        // Front blade sight + glowing green dot
        addBox(0, 0.060f, -0.178f, 0.007f, 0.016f, 0.018f, 0.12f, 0.13f, 0.14f, 0.60f);
        addBox(0, 0.062f, -0.168f, 0.005f, 0.005f, 0.004f, 0.25f, 1.0f, 0.45f, 1.0f);
        m.vmPistolSlide = build();
    }

    private void buildViewmodelShotgun(Models m) {
        // Stock + pistol grip
        addPitchedBox(0, -0.055f, 0.22f, 0.052f, 0.105f, 0.28f, 10f, 0.18f, 0.18f, 0.20f, 0.35f);
        addPitchedBox(0, -0.105f, 0.07f, 0.046f, 0.14f, 0.062f, -18f, 0.14f, 0.14f, 0.16f, 0.32f);
        // Heavy steel receiver
        addBox(0, 0.012f, -0.04f, 0.062f, 0.088f, 0.28f, 0.24f, 0.27f, 0.31f, 0.88f);
        // Ejection port detail (right side)
        addBox(0.029f, 0.022f, -0.05f, 0.008f, 0.036f, 0.10f, 0.68f, 0.72f, 0.76f, 0.95f);
        // Side-saddle 4 crimson 12-gauge shells on left receiver!
        for (int i = 0; i < 4; i++) {
            float sz = -0.11f + i * 0.032f;
            addVerticalTube(-0.038f, sz, -0.015f, 0.011f, 0.011f, 0.038f, 0.011f, 0.011f,
                    8, true, 0.82f, 0.14f, 0.14f, 0.55f);
            addVerticalTube(-0.038f, sz, 0.038f, 0.0115f, 0.0115f, 0.052f, 0.0115f, 0.0115f,
                    8, true, 0.85f, 0.70f, 0.28f, 0.95f);
        }
        // Top Picatinny rail + ghost ring rear sight
        addBox(0, 0.062f, -0.04f, 0.032f, 0.014f, 0.22f, 0.16f, 0.17f, 0.19f, 0.75f);
        addBarrelZ(0, 0.082f, 0.03f, 0.05f, 0.016f, 0.016f, 10, false, 0.14f, 0.15f, 0.16f, 0.70f);
        // Heavy upper barrel + ventilated heat shield + lower magazine tube
        addBarrelZ(0, 0.035f, -0.68f, -0.17f, 0.021f, 0.021f, 12, true, 0.22f, 0.25f, 0.28f, 0.92f);
        addBarrelZ(0, 0.038f, -0.50f, -0.19f, 0.026f, 0.024f, 10, false, 0.16f, 0.18f, 0.20f, 0.80f);
        addBarrelZ(0, -0.008f, -0.64f, -0.17f, 0.019f, 0.019f, 12, true, 0.18f, 0.20f, 0.23f, 0.88f);
        // Barrel clamp + front fiber-optic red sight
        addBox(0, 0.014f, -0.58f, 0.048f, 0.072f, 0.028f, 0.14f, 0.15f, 0.17f, 0.75f);
        addBox(0, 0.066f, -0.65f, 0.008f, 0.022f, 0.024f, 0.14f, 0.15f, 0.16f, 0.70f);
        addBox(0, 0.074f, -0.64f, 0.006f, 0.006f, 0.016f, 1.0f, 0.22f, 0.15f, 1.0f);
        m.vmShotgunBody = build();

        // Sliding Ribbed Pump Forend
        addBarrelZ(0, -0.012f, -0.48f, -0.25f, 0.034f, 0.036f, 12, true, 0.36f, 0.24f, 0.15f, 0.35f);
        for (int i = 0; i < 6; i++) {
            float rz = -0.45f + i * 0.034f;
            addBarrelZ(0, -0.012f, rz - 0.008f, rz + 0.008f, 0.037f, 0.039f, 12, false,
                    0.26f, 0.17f, 0.10f, 0.30f);
        }
        m.vmShotgunPump = build();
    }

    private void buildViewmodelRifle(Models m) {
        // SOPMOD Buttstock + Buffer tube
        addBox(0, -0.015f, 0.24f, 0.056f, 0.115f, 0.22f, 0.22f, 0.21f, 0.18f, 0.35f);
        addBarrelZ(0, 0.012f, 0.08f, 0.28f, 0.022f, 0.022f, 10, true, 0.16f, 0.17f, 0.19f, 0.75f);
        // Upper & Lower Anodized Receiver (Two-tone FDE / Gunmetal)
        addBox(0, 0.018f, -0.03f, 0.060f, 0.082f, 0.26f, 0.22f, 0.24f, 0.27f, 0.85f);
        addBox(0, -0.032f, -0.04f, 0.056f, 0.048f, 0.22f, 0.34f, 0.30f, 0.23f, 0.55f);
        // Ergonomic Pistol Grip
        addPitchedBox(0, -0.115f, 0.035f, 0.044f, 0.145f, 0.058f, -18f, 0.28f, 0.25f, 0.19f, 0.32f);
        // Curved 30-Round STANAG Magazine
        addPitchedBox(0, -0.135f, -0.115f, 0.042f, 0.195f, 0.075f, 14f, 0.32f, 0.28f, 0.21f, 0.55f);
        // Free-float M-LOK / Picatinny Handguard + Rail teeth
        addBox(0, 0.020f, -0.30f, 0.056f, 0.072f, 0.30f, 0.30f, 0.27f, 0.21f, 0.72f);
        for (int i = 0; i < 10; i++) {
            addBox(0, 0.063f, -0.43f + i * 0.036f, 0.034f, 0.012f, 0.018f, 0.18f, 0.19f, 0.21f, 0.80f);
        }
        // Angled Foregrip under handguard
        addPitchedBox(0, -0.032f, -0.31f, 0.040f, 0.048f, 0.11f, 22f, 0.15f, 0.16f, 0.17f, 0.40f);
        // Barrel + Gas block + Tactical Suppressor / Compensator
        addBarrelZ(0, 0.020f, -0.64f, -0.44f, 0.016f, 0.016f, 12, true, 0.16f, 0.18f, 0.20f, 0.92f);
        addBarrelZ(0, 0.020f, -0.72f, -0.58f, 0.026f, 0.026f, 12, true, 0.24f, 0.25f, 0.27f, 0.88f);
        // Side PEQ-15 Tactical Laser Box on right rail
        addBox(0.042f, 0.025f, -0.36f, 0.036f, 0.032f, 0.10f, 0.34f, 0.30f, 0.22f, 0.55f);

        // 3D HOLOGRAPHIC RED-DOT OPTIC (open window frame + glowing red reticle dot!)
        addBox(0, 0.074f, -0.04f, 0.050f, 0.020f, 0.11f, 0.16f, 0.17f, 0.19f, 0.80f); // base
        addBox(-0.024f, 0.104f, -0.04f, 0.008f, 0.046f, 0.09f, 0.18f, 0.19f, 0.21f, 0.85f); // left hood
        addBox(0.024f, 0.104f, -0.04f, 0.008f, 0.046f, 0.09f, 0.18f, 0.19f, 0.21f, 0.85f);  // right hood
        addBox(0, 0.128f, -0.04f, 0.056f, 0.008f, 0.09f, 0.18f, 0.19f, 0.21f, 0.85f);       // top hood
        // Glowing crimson holo dot floating inside sight window!
        addBox(0, 0.104f, -0.04f, 0.006f, 0.006f, 0.004f, 1.0f, 0.15f, 0.15f, 1.0f);
        // Folded backup front sight
        addBox(0, 0.074f, -0.42f, 0.028f, 0.016f, 0.038f, 0.15f, 0.16f, 0.18f, 0.75f);
        m.vmRifleBody = build();

        // Reciprocating Chrome/Steel Bolt Carrier visible in ejection port
        addBox(0.026f, 0.024f, -0.04f, 0.014f, 0.032f, 0.095f, 0.72f, 0.75f, 0.80f, 0.96f);
        m.vmRifleBolt = build();
    }

    private Mesh buildViewmodelArm() {
        // Forearm along Z from +0.26 (elbow) to 0.0 (gloved hand)
        addBarrelZ(0, 0, 0.04f, 0.30f, 0.046f, 0.044f, 10, true, 0.16f, 0.20f, 0.26f, 0.22f);
        // Tactical watch / cuff
        addBarrelZ(0, 0, 0.03f, 0.06f, 0.049f, 0.047f, 10, true, 0.10f, 0.11f, 0.12f, 0.65f);
        // Gloved hand + carbon knuckle plate
        addBox(0, -0.005f, -0.01f, 0.075f, 0.065f, 0.090f, 0.14f, 0.15f, 0.17f, 0.40f);
        addBox(0, 0.028f, -0.01f, 0.068f, 0.016f, 0.050f, 0.26f, 0.28f, 0.32f, 0.85f);
        return build();
    }

    // ---------------------------------------------------------------- 3D PROPS & PICKUPS
    private Mesh buildCrate() {
        // 0.78m military supply crate sitting on y=0
        addBox(0, 0.39f, 0, 0.74f, 0.74f, 0.74f, 0.50f, 0.36f, 0.21f, 0.25f);
        // Raised outer frame beams
        float[] e = {-0.35f, 0.35f};
        for (int i = 0; i < 2; i++) {
            for (int j = 0; j < 2; j++) {
                addBox(e[i], 0.39f, e[j], 0.09f, 0.78f, 0.09f, 0.36f, 0.25f, 0.14f, 0.30f);
                addBox(e[i], 0.045f + j * 0.69f, 0, 0.09f, 0.09f, 0.78f, 0.36f, 0.25f, 0.14f, 0.30f);
                addBox(0, 0.045f + j * 0.69f, e[i], 0.78f, 0.09f, 0.09f, 0.36f, 0.25f, 0.14f, 0.30f);
            }
        }
        // Steel corner bumpers
        for (int ix = -1; ix <= 1; ix += 2) {
            for (int iy = 0; iy <= 1; iy++) {
                for (int iz = -1; iz <= 1; iz += 2) {
                    addBox(ix * 0.36f, 0.06f + iy * 0.66f, iz * 0.36f, 0.11f, 0.11f, 0.11f,
                            0.22f, 0.25f, 0.27f, 0.80f);
                }
            }
        }
        return build();
    }

    private Mesh buildBarrel() {
        // Smooth 16-sided industrial hazard drum (height 0.96m, radius 0.29m)
        addVerticalTube(0, 0, 0f, 0.28f, 0.28f, 0.96f, 0.28f, 0.28f, 16, true, 0.20f, 0.30f, 0.38f, 0.78f);
        // Center hazard yellow/orange band
        addVerticalTube(0, 0, 0.34f, 0.284f, 0.284f, 0.62f, 0.284f, 0.284f, 16, false, 0.86f, 0.56f, 0.10f, 0.72f);
        // 3 Raised steel rolling ribs + top rim
        float[] ry = {0.03f, 0.32f, 0.64f, 0.93f};
        for (int i = 0; i < ry.length; i++) {
            addVerticalTube(0, 0, ry[i], 0.298f, 0.298f, ry[i] + 0.035f, 0.298f, 0.298f, 16, true,
                    0.30f, 0.34f, 0.38f, 0.90f);
        }
        // Top bung cap
        addVerticalTube(0.11f, 0.06f, 0.96f, 0.04f, 0.04f, 0.99f, 0.04f, 0.04f, 8, true,
                0.65f, 0.68f, 0.72f, 0.95f);
        return build();
    }

    private Mesh buildSandbags() {
        // Multi-row curved rounded sandbag barricade
        for (int ix = -1; ix <= 1; ix++) {
            addEllipsoid(ix * 0.28f, 0.11f, 0, 0.20f, 0.11f, 0.16f, 5, 10, 0.62f, 0.55f, 0.38f, 0.15f);
        }
        addEllipsoid(-0.15f, 0.29f, 0, 0.21f, 0.11f, 0.15f, 5, 10, 0.65f, 0.58f, 0.40f, 0.15f);
        addEllipsoid(0.15f, 0.29f, 0, 0.21f, 0.11f, 0.15f, 5, 10, 0.64f, 0.57f, 0.39f, 0.15f);
        addEllipsoid(0f, 0.46f, 0, 0.22f, 0.10f, 0.14f, 5, 10, 0.67f, 0.60f, 0.42f, 0.15f);
        return build();
    }

    private Mesh buildMedkitPickup() {
        addBox(0, 0, 0, 0.44f, 0.30f, 0.16f, 0.92f, 0.94f, 0.96f, 0.75f);
        addBox(0, 0.18f, 0, 0.16f, 0.05f, 0.05f, 0.30f, 0.34f, 0.38f, 0.85f);
        // Red cross on both front and back faces
        addBox(0, 0, 0, 0.07f, 0.18f, 0.175f, 0.90f, 0.12f, 0.15f, 0.85f);
        addBox(0, 0, 0, 0.18f, 0.07f, 0.175f, 0.90f, 0.12f, 0.15f, 0.85f);
        return build();
    }

    private Mesh buildAmmoPickup() {
        addBox(0, -0.02f, 0, 0.42f, 0.28f, 0.20f, 0.28f, 0.36f, 0.20f, 0.55f);
        addBox(0, 0.13f, 0, 0.44f, 0.05f, 0.22f, 0.22f, 0.29f, 0.16f, 0.65f);
        addBox(0, 0.0f, 0, 0.43f, 0.05f, 0.205f, 0.88f, 0.68f, 0.16f, 0.75f);
        for (int i = -2; i <= 2; i++) {
            addVerticalTube(i * 0.065f, 0, 0.15f, 0.020f, 0.020f, 0.26f, 0.012f, 0.012f,
                    8, true, 0.92f, 0.74f, 0.26f, 0.98f);
        }
        return build();
    }

    private Mesh buildShotgunPickup() {
        return buildThirdPersonShotgun();
    }

    private Mesh buildRiflePickup() {
        return buildThirdPersonCarbine();
    }

    private Mesh buildShellCasing() {
        addBarrelZ(0, 0, -0.022f, 0.022f, 0.008f, 0.008f, 8, true, 0.95f, 0.78f, 0.28f, 1.0f);
        return build();
    }

    private Mesh buildMuzzleFlash() {
        // Bright 3D crossed star planes + forward cone
        addBox(0, 0, 0, 0.26f, 0.035f, 0.035f, 1.0f, 0.86f, 0.35f, 1.0f);
        addBox(0, 0, 0, 0.035f, 0.26f, 0.035f, 1.0f, 0.86f, 0.35f, 1.0f);
        addBox(0, 0, -0.08f, 0.055f, 0.055f, 0.22f, 1.0f, 0.95f, 0.65f, 1.0f);
        return build();
    }

    private Mesh buildDropShadow() {
        // 16-sided flat disc at y = 0.012f (drawn with dark translucent color)
        int segs = 16;
        float y = 0.012f;
        for (int i = 0; i < segs; i++) {
            double a0 = (i * 2.0 * Math.PI) / segs;
            double a1 = ((i + 1) * 2.0 * Math.PI) / segs;
            float x0 = (float) Math.cos(a0) * 0.5f, z0 = (float) Math.sin(a0) * 0.5f;
            float x1 = (float) Math.cos(a1) * 0.5f, z1 = (float) Math.sin(a1) * 0.5f;
            v(0, y, 0, 0, 1, 0, 0f, 0f, 0f, 0.52f);
            v(x0, y, z0, 0, 1, 0, 0f, 0f, 0f, 0.0f);
            v(x1, y, z1, 0, 1, 0, 0f, 0f, 0f, 0.0f);
        }
        return build();
    }

    private Mesh buildLobbyPad() {
        // Circular armored turntable platform + glowing cyan/amber ring
        addVerticalTube(0, 0, -0.10f, 0.92f, 0.92f, 0.0f, 0.86f, 0.86f, 24, true,
                0.15f, 0.17f, 0.21f, 0.80f);
        addVerticalTube(0, 0, -0.02f, 0.90f, 0.90f, 0.008f, 0.88f, 0.88f, 24, false,
                0.15f, 0.78f, 0.98f, 1.0f);
        addVerticalTube(0, 0, 0.0f, 0.72f, 0.72f, 0.015f, 0.70f, 0.70f, 24, true,
                0.22f, 0.25f, 0.30f, 0.88f);
        return build();
    }
}
