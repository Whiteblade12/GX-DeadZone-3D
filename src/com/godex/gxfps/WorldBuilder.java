package com.godex.gxfps;

/**
 * Compiles a Level.MapDef (multi-story houses, doorways, windows, 2nd-floor slabs,
 * 12-step 3D staircases with handrails, asphalt highways, lush grass & mountain skyline)
 * into fast GPU static vertex buffers grouped by texture ID (1..11).
 */
public final class WorldBuilder {

    private WorldBuilder() {}

    public static final int NUM_TEX = 12; // 0 = white, 1..11 = world textures

    public static class WorldMeshes {
        public final MeshBuilder.Mesh[] byTex = new MeshBuilder.Mesh[NUM_TEX];
        public final MeshBuilder.Mesh skyHorizon;

        public WorldMeshes(MeshBuilder.Mesh[] byTex, MeshBuilder.Mesh skyHorizon) {
            for (int i = 0; i < NUM_TEX; i++) this.byTex[i] = byTex[i];
            this.skyHorizon = skyHorizon;
        }
    }

    private static void tri(MeshBuilder mb, float ax, float ay, float az, float bx, float by, float bz,
                            float cx, float cy, float cz, float r, float g, float b, float uvScale) {
        float ux = bx - ax, uy = by - ay, uz = bz - az, vx = cx - ax, vy = cy - ay, vz = cz - az;
        float nx = uy * vz - uz * vy, ny = uz * vx - ux * vz, nz = ux * vy - uy * vx;
        float nl = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
        if (nl < 1e-6f) return;
        nx /= nl; ny /= nl; nz /= nl;
        if (ny < 0f) { nx = -nx; ny = -ny; nz = -nz; }
        boolean planarX = Math.abs(nx) > Math.abs(nz);
        float au = planarX ? az : ax, bu = planarX ? bz : bx, cu = planarX ? cz : cx;
        mb.vert(ax, ay, az, nx, ny, nz, r, g, b, au * uvScale, -ay * uvScale * 1.6f);
        mb.vert(bx, by, bz, nx, ny, nz, r, g, b, bu * uvScale, -by * uvScale * 1.6f);
        mb.vert(cx, cy, cz, nx, ny, nz, r, g, b, cu * uvScale, -cy * uvScale * 1.6f);
    }

    /** Hip roof: ridge along the longer axis, 4 sloped faces + flat soffit underneath. */
    private static void addHipRoof(MeshBuilder roof, MeshBuilder trim, float x0, float z0, float x1, float z1, float yB, float rise) {
        float w = x1 - x0, d = z1 - z0, yT = yB + rise;
        float rr = 1.0f, rg = 1.0f, rb = 1.0f, uv = 0.55f;
        if (w >= d) {
            float inset = d * 0.5f, zc = (z0 + z1) * 0.5f;
            float ra = x0 + inset, rbx = x1 - inset;
            tri(roof, x0, yB, z0, x1, yB, z0, rbx, yT, zc, rr, rg, rb, uv);
            tri(roof, x0, yB, z0, rbx, yT, zc, ra, yT, zc, rr, rg, rb, uv);
            tri(roof, x1, yB, z1, x0, yB, z1, ra, yT, zc, rr, rg, rb, uv);
            tri(roof, x1, yB, z1, ra, yT, zc, rbx, yT, zc, rr, rg, rb, uv);
            tri(roof, x0, yB, z1, x0, yB, z0, ra, yT, zc, rr, rg, rb, uv);
            tri(roof, x1, yB, z0, x1, yB, z1, rbx, yT, zc, rr, rg, rb, uv);
        } else {
            float inset = w * 0.5f, xc = (x0 + x1) * 0.5f;
            float ra = z0 + inset, rbz = z1 - inset;
            tri(roof, x1, yB, z0, x1, yB, z1, xc, yT, rbz, rr, rg, rb, uv);
            tri(roof, x1, yB, z0, xc, yT, rbz, xc, yT, ra, rr, rg, rb, uv);
            tri(roof, x0, yB, z1, x0, yB, z0, xc, yT, ra, rr, rg, rb, uv);
            tri(roof, x0, yB, z1, xc, yT, ra, xc, yT, rbz, rr, rg, rb, uv);
            tri(roof, x0, yB, z0, x1, yB, z0, xc, yT, ra, rr, rg, rb, uv);
            tri(roof, x1, yB, z1, x0, yB, z1, xc, yT, rbz, rr, rg, rb, uv);
        }
        // White fascia band around the eaves
        float fh = 0.16f;
        trim.addBoxUV((x0 + x1) * 0.5f, yB - fh * 0.5f + 0.02f, z0, w, fh, 0.08f, 1.15f, 1.13f, 1.08f, w * 0.5f, 0.1f);
        trim.addBoxUV((x0 + x1) * 0.5f, yB - fh * 0.5f + 0.02f, z1, w, fh, 0.08f, 1.15f, 1.13f, 1.08f, w * 0.5f, 0.1f);
        trim.addBoxUV(x0, yB - fh * 0.5f + 0.02f, (z0 + z1) * 0.5f, 0.08f, fh, d, 1.15f, 1.13f, 1.08f, d * 0.5f, 0.1f);
        trim.addBoxUV(x1, yB - fh * 0.5f + 0.02f, (z0 + z1) * 0.5f, 0.08f, fh, d, 1.15f, 1.13f, 1.08f, d * 0.5f, 0.1f);
    }

    /**
     * Wind-animated grass blades scattered over open terrain (avoids roads & building footprints).
     * Layout = standard 11-float vertex; UV.y = 0 at blade root, 1 at tip (drives wind sway in shader).
     */
    public static float[] buildGrassBlades(Level.MapDef map, int[] outCount) {
        java.util.Random rng = new java.util.Random(1337L + (long) map.worldSize);
        float S = map.worldSize;
        int tufts = (int) Math.min(9000, S * S * 1.1f);
        float[] out = new float[tufts * 3 * 3 * 11];
        int n = 0;
        for (int t = 0; t < tufts; t++) {
            float x = rng.nextFloat() * S, z = rng.nextFloat() * S;
            if (blocked(map, x, z)) continue;
            float hue = rng.nextFloat();
            for (int b = 0; b < 3; b++) {
                float ang = rng.nextFloat() * 6.2832f;
                float h = 0.22f + rng.nextFloat() * 0.30f;
                float wdt = 0.035f + rng.nextFloat() * 0.025f;
                float ox = x + (rng.nextFloat() - 0.5f) * 0.25f, oz = z + (rng.nextFloat() - 0.5f) * 0.25f;
                float dx = (float) Math.cos(ang) * wdt, dz = (float) Math.sin(ang) * wdt;
                float lean = (rng.nextFloat() - 0.5f) * 0.12f;
                float nx = -dz, nz = dx;
                float nl = (float) Math.sqrt(nx * nx + nz * nz) + 1e-6f;
                nx /= nl; nz /= nl;
                float rBase = 0.20f + hue * 0.08f, gBase = 0.42f + hue * 0.10f, bBase = 0.14f;
                float rTip = 0.56f + hue * 0.18f, gTip = 0.80f + hue * 0.10f, bTip = 0.30f;
                float[][] v = {
                        {ox - dx, 0f, oz - dz, 0f, rBase, gBase, bBase},
                        {ox + dx, 0f, oz + dz, 0f, rBase, gBase, bBase},
                        {ox + lean, h, oz + lean * 0.5f, 1f, rTip, gTip, bTip}};
                for (int k = 0; k < 3; k++) {
                    out[n++] = v[k][0]; out[n++] = v[k][1]; out[n++] = v[k][2];
                    out[n++] = nx * 0.35f; out[n++] = 0.94f; out[n++] = nz * 0.35f;
                    out[n++] = v[k][4]; out[n++] = v[k][5]; out[n++] = v[k][6];
                    out[n++] = 0.5f; out[n++] = v[k][3];
                }
            }
        }
        outCount[0] = n / 11;
        return out;
    }

    private static boolean blocked(Level.MapDef map, float x, float z) {
        for (int i = 0; i < map.roads.size(); i++) {
            Level.RoadRect r = map.roads.get(i);
            if (x > r.x0 - 0.3f && x < r.x1 + 0.3f && z > r.z0 - 0.3f && z < r.z1 + 0.3f) return true;
        }
        for (int i = 0; i < map.slabs.size(); i++) {
            Level.FloorSlab s = map.slabs.get(i);
            if (x > s.x0 - 0.3f && x < s.x1 + 0.3f && z > s.z0 - 0.3f && z < s.z1 + 0.3f) return true;
        }
        for (int i = 0; i < map.walls.size(); i++) {
            Level.WallBox w = map.walls.get(i);
            if (x > w.x0 - 0.2f && x < w.x1 + 0.2f && z > w.z0 - 0.2f && z < w.z1 + 0.2f) return true;
        }
        for (int i = 0; i < map.stairs.size(); i++) {
            Level.StairRamp s = map.stairs.get(i);
            if (x > s.x0 - 0.2f && x < s.x1 + 0.2f && z > s.z0 - 0.2f && z < s.z1 + 0.2f) return true;
        }
        return false;
    }

    public static WorldMeshes buildWorld(Level.MapDef map) {
        MeshBuilder[] mbs = new MeshBuilder[NUM_TEX];
        for (int i = 0; i < NUM_TEX; i++) mbs[i] = new MeshBuilder();

        float S = map.worldSize;

        // 1. Lush Bermuda Grass Terrain (tiled 2x2m quads for smooth distance fog & shading)
        MeshBuilder grass = mbs[9];
        float step = 3.0f;
        for (float z = -6f; z < S + 6f; z += step) {
            for (float x = -6f; x < S + 6f; x += step) {
                float x1 = x + step, z1 = z + step;
                float shade = 0.94f + 0.06f * (float) Math.sin(x * 0.17f + z * 0.13f);
                grass.quad(x, 0f, z1, 0f, 1.5f,
                           x1, 0f, z1, 1.5f, 1.5f,
                           x1, 0f, z, 1.5f, 0f,
                           x, 0f, z, 0f, 0f,
                           0f, 1f, 0f, shade, shade, shade);
            }
        }

        // 2. Paved Asphalt Highways (slightly raised at y=0.018m so zero Z-fighting!)
        MeshBuilder road = mbs[10];
        for (int i = 0; i < map.roads.size(); i++) {
            Level.RoadRect rr = map.roads.get(i);
            if (rr.ns) {
                float vRep = (rr.z1 - rr.z0) / 6.0f;
                road.quad(rr.x0, 0.018f, rr.z1, 0f, vRep,
                          rr.x1, 0.018f, rr.z1, 1f, vRep,
                          rr.x1, 0.018f, rr.z0, 1f, 0f,
                          rr.x0, 0.018f, rr.z0, 0f, 0f,
                          0f, 1f, 0f, 1f, 1f, 1f);
            } else {
                float vRep = (rr.x1 - rr.x0) / 6.0f;
                road.quad(rr.x0, 0.016f, rr.z0, 0f, 0f,
                          rr.x0, 0.016f, rr.z1, 1f, 0f,
                          rr.x1, 0.016f, rr.z1, 1f, vRep,
                          rr.x1, 0.016f, rr.z0, 0f, vRep,
                          0f, 1f, 0f, 1f, 1f, 1f);
            }
        }

        // 3. Multi-Story House & Cover Walls (WallBox)
        for (int i = 0; i < map.walls.size(); i++) {
            Level.WallBox wb = map.walls.get(i);
            int tid = (wb.tex >= 1 && wb.tex < NUM_TEX) ? wb.tex : 6;
            float sx = wb.x1 - wb.x0, sy = wb.y1 - wb.y0, sz = wb.z1 - wb.z0;
            float cx = (wb.x0 + wb.x1) * 0.5f;
            float cy = (wb.y0 + wb.y1) * 0.5f;
            float cz = (wb.z0 + wb.z1) * 0.5f;
            float uScale = Math.max(sx, sz) * 0.45f;
            float vScale = sy * 0.45f;
            mbs[tid].addBoxUV(cx, cy, cz, sx, sy, sz, 1f, 1f, 1f, uScale, vScale);
        }

        // 4. 2nd-Floor Walkable Decks, Balconies & Rooftops (FloorSlab)
        for (int i = 0; i < map.slabs.size(); i++) {
            Level.FloorSlab sl = map.slabs.get(i);
            int tid = (sl.tex >= 1 && sl.tex < NUM_TEX) ? sl.tex : 5;
            float sx = sl.x1 - sl.x0, sz = sl.z1 - sl.z0;
            float cx = (sl.x0 + sl.x1) * 0.5f;
            float cy = sl.yTop - sl.thickness * 0.5f;
            float cz = (sl.z0 + sl.z1) * 0.5f;
            mbs[tid].addBoxUV(cx, cy, cz, sx, sl.thickness, sz, 1f, 1f, 1f, sx * 0.4f, sz * 0.4f);
        }

        // 5. Real 12-Step 3D Staircases + Side Stringers & Handrails!
        for (int i = 0; i < map.stairs.size(); i++) {
            Level.StairRamp st = map.stairs.get(i);
            int tid = (st.tex >= 1 && st.tex < NUM_TEX) ? st.tex : 5;
            int steps = 12;
            float dy = (st.yHigh - st.yLow) / steps;

            for (int k = 0; k < steps; k++) {
                float yBot = st.yLow + k * dy;
                float yStep = yBot + dy;
                float f0 = k / (float) steps;
                float f1 = (k + 1) / (float) steps;

                float bx0 = st.x0, bx1 = st.x1, bz0 = st.z0, bz1 = st.z1;
                if (st.dir == 0) {
                    bz0 = st.z0 + (st.z1 - st.z0) * f0;
                    bz1 = st.z0 + (st.z1 - st.z0) * f1;
                } else if (st.dir == 1) {
                    bz1 = st.z1 - (st.z1 - st.z0) * f0;
                    bz0 = st.z1 - (st.z1 - st.z0) * f1;
                } else if (st.dir == 2) {
                    bx0 = st.x0 + (st.x1 - st.x0) * f0;
                    bx1 = st.x0 + (st.x1 - st.x0) * f1;
                } else {
                    bx1 = st.x1 - (st.x1 - st.x0) * f0;
                    bx0 = st.x1 - (st.x1 - st.x0) * f1;
                }
                float sx = bx1 - bx0, sz = bz1 - bz0;
                // Solid step riser + tread
                mbs[tid].addBoxUV((bx0 + bx1) * 0.5f, yStep - dy * 0.6f, (bz0 + bz1) * 0.5f,
                        sx, dy * 1.25f, sz, 0.96f, 0.96f, 0.96f, 0.6f, 0.3f);

                // Handrail posts on step 0, 5, 11
                if (k == 0 || k == 5 || k == 11) {
                    if (st.dir == 0 || st.dir == 1) {
                        mbs[6].addBox(bx1 - 0.05f, yStep + 0.42f, (bz0 + bz1) * 0.5f,
                                0.06f, 0.84f, 0.06f, 0.30f, 0.32f, 0.36f);
                    } else {
                        mbs[6].addBox((bx0 + bx1) * 0.5f, yStep + 0.42f, bz1 - 0.05f,
                                0.06f, 0.84f, 0.06f, 0.30f, 0.32f, 0.36f);
                    }
                }
            }
        }

        // 5b. Architectural trim: window frames, stone sills, louvre shutters, cornices (visual only)
        for (int i = 0; i < map.decor.size(); i++) {
            float[] d = map.decor.get(i);
            float sx = d[3] - d[0], sy = d[4] - d[1], sz = d[5] - d[2];
            float cxd = (d[0] + d[3]) * 0.5f, cyd = (d[1] + d[4]) * 0.5f, czd = (d[2] + d[5]) * 0.5f;
            if (d[6] < 0.5f) {
                mbs[6].addBoxUV(cxd, cyd, czd, sx, sy, sz, 1.18f, 1.16f, 1.10f, Math.max(sx, sz) * 0.5f, sy * 0.5f);
            } else {
                mbs[5].addBoxUV(cxd, cyd, czd, sx, sy, sz, 0.42f, 0.86f, 0.80f, Math.max(sx, sz) * 0.8f, sy * 0.8f);
            }
        }

        // 5c. Pitched terracotta hip roofs with soffits
        for (int i = 0; i < map.roofs.size(); i++) {
            float[] r = map.roofs.get(i);
            addHipRoof(mbs[11], mbs[6], r[0], r[1], r[2], r[3], r[4], r[5]);
        }

        // 5d. Sandy beach ring around the island (blends grass into the ocean)
        MeshBuilder sand = mbs[6];
        float b0 = -6f, b1 = S + 6f, bw = 16f;
        float sr = 1.22f, sg = 1.06f, sbl = 0.78f;
        sand.quad(b0 - bw, -0.04f, b0, 0f, bw * 0.3f, b1 + bw, -0.04f, b0, (b1 - b0 + 2 * bw) * 0.3f, bw * 0.3f,
                  b1 + bw, -0.04f, b0 - bw, (b1 - b0 + 2 * bw) * 0.3f, 0f, b0 - bw, -0.04f, b0 - bw, 0f, 0f,
                  0f, 1f, 0f, sr, sg, sbl);
        sand.quad(b0 - bw, -0.04f, b1 + bw, 0f, bw * 0.3f, b1 + bw, -0.04f, b1 + bw, (b1 - b0 + 2 * bw) * 0.3f, bw * 0.3f,
                  b1 + bw, -0.04f, b1, (b1 - b0 + 2 * bw) * 0.3f, 0f, b0 - bw, -0.04f, b1, 0f, 0f,
                  0f, 1f, 0f, sr, sg, sbl);
        sand.quad(b0 - bw, -0.04f, b1, 0f, (b1 - b0) * 0.3f, b0, -0.04f, b1, bw * 0.3f, (b1 - b0) * 0.3f,
                  b0, -0.04f, b0, bw * 0.3f, 0f, b0 - bw, -0.04f, b0, 0f, 0f,
                  0f, 1f, 0f, sr, sg, sbl);
        sand.quad(b1, -0.04f, b1, 0f, (b1 - b0) * 0.3f, b1 + bw, -0.04f, b1, bw * 0.3f, (b1 - b0) * 0.3f,
                  b1 + bw, -0.04f, b0, bw * 0.3f, 0f, b1, -0.04f, b0, 0f, 0f,
                  0f, 1f, 0f, sr, sg, sbl);

        // 6. Distant Mountain & Island Horizon Ring (gives epic outdoor Bermuda Vista!)
        MeshBuilder sky = new MeshBuilder();
        float cx = S * 0.5f, cz = S * 0.5f, rad = S * 0.95f + 26f;
        int segs = 32;
        for (int i = 0; i < segs; i++) {
            float a0 = (float) (i * 2.0 * Math.PI / segs);
            float a1 = (float) ((i + 1) * 2.0 * Math.PI / segs);
            float x0 = cx + (float) Math.cos(a0) * rad, z0 = cz + (float) Math.sin(a0) * rad;
            float x1 = cx + (float) Math.cos(a1) * rad, z1 = cz + (float) Math.sin(a1) * rad;
            float xm = cx + (float) Math.cos((a0 + a1) * 0.5f) * (rad - 4f);
            float zm = cz + (float) Math.sin((a0 + a1) * 0.5f) * (rad - 4f);
            float peakH = 10f + 7f * Math.abs((float) Math.sin(i * 1.7f + 0.4f));
            sky.vert(x0, -1f, z0, 0, 0.5f, 0, 0.32f, 0.48f, 0.56f, 0, 1);
            sky.vert(x1, -1f, z1, 0, 0.5f, 0, 0.32f, 0.48f, 0.56f, 1, 1);
            sky.vert(xm, peakH, zm, 0, 1f, 0, 0.52f, 0.66f, 0.78f, 0.5f, 0);
        }

        MeshBuilder.Mesh[] built = new MeshBuilder.Mesh[NUM_TEX];
        for (int i = 0; i < NUM_TEX; i++) {
            built[i] = (mbs[i].getVertexCount() > 0) ? mbs[i].build() : null;
        }
        return new WorldMeshes(built, sky.build());
    }

    // ================================================================ v6: per-chunk build (streamed island)
    /** Builds only the given element indices (one 250 m chunk) into per-texture meshes. Safe off the GL thread. */
    public static MeshBuilder.Mesh[] buildChunk(Level.MapDef map, int[] walls, int[] slabs, int[] stairs, int[] decor, int[] roofs) {
        MeshBuilder[] mbs = new MeshBuilder[NUM_TEX];
        for (int i = 0; i < NUM_TEX; i++) mbs[i] = new MeshBuilder();
        for (int wi : walls) addWallBox(mbs, map.walls.get(wi));
        for (int si : slabs) addSlab(mbs, map.slabs.get(si));
        for (int si : stairs) addStair(mbs, map.stairs.get(si));
        for (int di : decor) addDecor(mbs, map.decor.get(di));
        for (int ri : roofs) { float[] r = map.roofs.get(ri); addHipRoof(mbs[11], mbs[6], r[0], r[1], r[2], r[3], r[4], r[5]); }
        MeshBuilder.Mesh[] out = new MeshBuilder.Mesh[NUM_TEX];
        for (int i = 0; i < NUM_TEX; i++) out[i] = mbs[i].getVertexCount() > 0 ? mbs[i].build() : null;
        return out;
    }

    static void addWallBox(MeshBuilder[] mbs, Level.WallBox wb) {
        if (wb.tex == -2) return;   // v8: invisible collider (landmark meshes draw themselves)
        int tid = (wb.tex >= 1 && wb.tex < NUM_TEX) ? wb.tex : 6;
        float sx = wb.x1 - wb.x0, sy = wb.y1 - wb.y0, sz = wb.z1 - wb.z0;
        mbs[tid].addBoxUV((wb.x0 + wb.x1) * 0.5f, (wb.y0 + wb.y1) * 0.5f, (wb.z0 + wb.z1) * 0.5f, sx, sy, sz,
                1f, 1f, 1f, Math.max(sx, sz) * 0.45f, sy * 0.45f);
    }

    static void addSlab(MeshBuilder[] mbs, Level.FloorSlab sl) {
        if (sl.tex == -2) return;   // v8: invisible walkable surface
        int tid = (sl.tex >= 1 && sl.tex < NUM_TEX) ? sl.tex : 5;
        float sx = sl.x1 - sl.x0, sz = sl.z1 - sl.z0;
        mbs[tid].addBoxUV((sl.x0 + sl.x1) * 0.5f, sl.yTop - sl.thickness * 0.5f, (sl.z0 + sl.z1) * 0.5f, sx, sl.thickness, sz,
                1f, 1f, 1f, sx * 0.4f, sz * 0.4f);
    }

    static void addStair(MeshBuilder[] mbs, Level.StairRamp st) {
        int tid = (st.tex >= 1 && st.tex < NUM_TEX) ? st.tex : 5;
        int steps = Math.max(8, Math.min(24, (int) ((st.yHigh - st.yLow) / 0.25f)));
        float dy = (st.yHigh - st.yLow) / steps;
        for (int k = 0; k < steps; k++) {
            float yStep = st.yLow + (k + 1) * dy;
            float f0 = k / (float) steps, f1 = (k + 1) / (float) steps;
            float bx0 = st.x0, bx1 = st.x1, bz0 = st.z0, bz1 = st.z1;
            if (st.dir == 0) { bz0 = st.z0 + (st.z1 - st.z0) * f0; bz1 = st.z0 + (st.z1 - st.z0) * f1; }
            else if (st.dir == 1) { bz1 = st.z1 - (st.z1 - st.z0) * f0; bz0 = st.z1 - (st.z1 - st.z0) * f1; }
            else if (st.dir == 2) { bx0 = st.x0 + (st.x1 - st.x0) * f0; bx1 = st.x0 + (st.x1 - st.x0) * f1; }
            else { bx1 = st.x1 - (st.x1 - st.x0) * f0; bx0 = st.x1 - (st.x1 - st.x0) * f1; }
            mbs[tid].addBoxUV((bx0 + bx1) * 0.5f, yStep - dy * 0.6f, (bz0 + bz1) * 0.5f,
                    bx1 - bx0, dy * 1.25f, bz1 - bz0, 0.96f, 0.96f, 0.96f, 0.6f, 0.3f);
        }
    }

    static void addDecor(MeshBuilder[] mbs, float[] d) {
        float sx = d[3] - d[0], sy = d[4] - d[1], sz = d[5] - d[2];
        float cxd = (d[0] + d[3]) * 0.5f, cyd = (d[1] + d[4]) * 0.5f, czd = (d[2] + d[5]) * 0.5f;
        if (d[6] < 0.5f) mbs[6].addBoxUV(cxd, cyd, czd, sx, sy, sz, 1.18f, 1.16f, 1.10f, Math.max(sx, sz) * 0.5f, sy * 0.5f);
        else mbs[5].addBoxUV(cxd, cyd, czd, sx, sy, sz, 0.42f, 0.86f, 0.80f, Math.max(sx, sz) * 0.8f, sy * 0.8f);
    }
}
