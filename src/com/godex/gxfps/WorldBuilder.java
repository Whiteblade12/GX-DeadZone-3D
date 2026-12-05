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
}
