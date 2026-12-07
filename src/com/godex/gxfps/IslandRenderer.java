package com.godex.gxfps;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.opengl.GLES30;
import android.opengl.GLUtils;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.ShortBuffer;
import java.util.ArrayList;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * GX DeadZone v6 - streamed renderer for the 4x4 km island.
 *  - 16x16 terrain chunks, 4 LODs sharing one index buffer per LOD, skirts hide cracks
 *  - building geometry per chunk generated on a worker thread, uploaded with a per-frame budget,
 *    coloured box proxies at distance
 *  - GPU-instanced broadleaf / pine forests and rocks (full model near, low-poly far)
 *  - frustum culling per chunk AABB
 */
public final class IslandRenderer {

    private final GameView gv;
    private Level.MapDef map;
    private Terrain t;
    private BigMap.Data d;
    private int C;

    // terrain
    private final int[] lodIbo = new int[4];
    private final int[] lodIdxCount = new int[4];
    private int[] chunkVbo, chunkLod;
    private float[] cMinY, cMaxY;

    // buildings
    private GxAssets.GpuMesh[][] chunkMeshes;     // [chunk][tex]
    private boolean[] chunkRequested;
    private GxAssets.GpuMesh[] proxy;
    private final ConcurrentLinkedQueue<Object[]> ready = new ConcurrentLinkedQueue<Object[]>();
    private final ConcurrentLinkedQueue<Integer> requests = new ConcurrentLinkedQueue<Integer>();
    private Thread worker;
    private volatile boolean running;

    // vegetation instancing
    private int[] instBroad, instPine, instRock, instPalm;
    // v9: terrain-hugging road ribbons (built on the worker thread, uploaded only near the camera)
    private volatile MeshBuilder.Mesh[] roadCpu;
    private GxAssets.GpuMesh[] roadGpu;
    private volatile MeshBuilder.Mesh[] bridgeCpu;   // v10.1 bridge structures (deck, parapets, piers)
    private volatile MeshBuilder.Mesh[] railCpu;     // v10.2 railway (track, viaducts, OHE, platforms)
    private GxAssets.GpuMesh[] railGpu;
    private GxAssets.GpuMesh[] bridgeGpu;
    private int[] nBroad, nPine, nRock, nPalm;
    // v9 Blender trees: 0 neem, 1 peepal, 2 banyan, 3 pine, 4 palm, 5 bush; [species][lod0, lod1, impostor]
    static final String[] TREE_SP = {"neem", "peepal", "banyan", "pine", "palm", "bush"};
    private final GxAssets.GpuMesh[][] treeMesh = new GxAssets.GpuMesh[6][3];
    private boolean blenderTrees;
    private int texTreeAtlas;
    private int[][] instSp;   // [species][chunk]
    private int[][] nSp;
    private GxAssets.GpuMesh palmMesh;   // v8 coconut palm
    public GxAssets.GpuMesh treeFull, pineFull, treeLow, pineLow, rockMesh;

    // misc meshes
    public GxAssets.GpuMesh plane, chute, airCrate, propeller, smokePuff;
    public final GxAssets.GpuMesh[] shieldBlocks = new GxAssets.GpuMesh[12];
    public int texShield, texMap, texDetGrass, texDetRock, texNrmGrass, texNrmRock;
    public final int[] texNrm = new int[WorldBuilder.NUM_TEX];

    public static final float DETAIL_R = 420f;   // building detail stream radius
    public static final float FULL_TREE_R_MAX = 150f;
    public static final float VEG_FAR_R_MAX = 1100f;
    /** v7 perf: vegetation distances follow the graphics preset (Smooth / Balanced / Ultra). */
    private float vegFar() { int q = gv.quality(); return gv.lowTier() ? 520f : (q <= 0 ? 420f : (q == 1 ? 680f : VEG_FAR_R_MAX)); }
    private float midTree() { return gv.lowTier() ? 170f : (gv.quality() <= 0 ? 200f : 300f); }
    private float bushFar() { return gv.lowTier() ? 70f : (gv.quality() <= 0 ? 90f : 140f); }
        private float fullTree() { int q = gv.quality(); return q <= 0 ? 70f : (q == 1 ? 105f : FULL_TREE_R_MAX); }

    public IslandRenderer(GameView gv) {
        this.gv = gv;
    }

    // ------------------------------------------------------------------ one-time GL resources
    public void initGl(android.content.Context ctx) {
        for (int lod = 0; lod < 4; lod++) {
            short[] idx = Terrain.buildLodIndices(lod);
            ShortBuffer sb = ByteBuffer.allocateDirect(idx.length * 2).order(ByteOrder.nativeOrder()).asShortBuffer();
            sb.put(idx).position(0);
            int[] id = new int[1];
            GLES30.glGenBuffers(1, id, 0);
            GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, id[0]);
            GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, idx.length * 2, sb, GLES30.GL_STATIC_DRAW);
            lodIbo[lod] = id[0];
            lodIdxCount[lod] = idx.length;
        }
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, 0);

        int w = gv.texWhiteId();
        texDetGrass = GxAssets.loadTexture(ctx, "textures/det_grass.jpg", w);
        texDetRock = GxAssets.loadTexture(ctx, "textures/det_rock.jpg", w);
        texNrmGrass = GxAssets.loadTexture(ctx, "textures/detn_grass.jpg", 0);
        texNrmRock = GxAssets.loadTexture(ctx, "textures/detn_rock.jpg", 0);
        for (int i = 1; i < WorldBuilder.NUM_TEX; i++) {
            if (i == 8) continue;
            texNrm[i] = GxAssets.loadTexture(ctx, "textures/nrm_" + i + ".jpg", 0);
        }
        texShield = makeShieldTexture();

        MeshBuilder mb = new MeshBuilder();
        buildPine(mb, false);
        pineFull = GxAssets.fromMeshBuilder(mb.build());
        mb = new MeshBuilder();
        buildPine(mb, true);
        pineLow = GxAssets.fromMeshBuilder(mb.build());
        mb = new MeshBuilder();
        buildBroadLow(mb);
        treeLow = GxAssets.fromMeshBuilder(mb.build());
        mb = new MeshBuilder();
        buildRock(mb);
        rockMesh = GxAssets.fromMeshBuilder(mb.build());
        plane = GxAssets.fromMeshBuilder(buildPlane());
        try {
            boolean ok = true;
            for (int i = 0; i < 6; i++) {
                treeMesh[i][0] = GxAssets.loadStatic(ctx.getAssets(), "models/tree_" + TREE_SP[i] + "_l0.gxm");
                treeMesh[i][1] = GxAssets.loadStatic(ctx.getAssets(), "models/tree_" + TREE_SP[i] + "_l1.gxm");
                treeMesh[i][2] = GxAssets.loadStatic(ctx.getAssets(), "models/tree_" + TREE_SP[i] + "_imp.gxm");
                ok &= treeMesh[i][0] != null && treeMesh[i][1] != null && treeMesh[i][2] != null;
            }
            boolean lo = gv.lowTier() || gv.ramGb() < 4.6f;
            texTreeAtlas = GxAssets.loadTextureAlpha(ctx, lo ? "textures/tree_atlas_lo.png" : "textures/tree_atlas.png", 0);
            blenderTrees = ok && texTreeAtlas != 0;
        } catch (Throwable ex) {
            blenderTrees = false;
            CrashGuard.recovered("trees", ex);
        }
        mb = new MeshBuilder();
        mb.addBox(0f, 0f, 0f, 0.12f, 2.6f, 0.12f, 0.25f, 0.25f, 0.27f);
        mb.addBox(0f, 0f, 0f, 2.6f, 0.12f, 0.12f, 0.25f, 0.25f, 0.27f);
        propeller = GxAssets.fromMeshBuilder(mb.build());
        // v10.2: Blender ram-air canopies (gen_parachute.py) with a 910-tri LOD; procedural fallback if an asset is missing
        for (int k = 0; k < CHUTE_SKINS; k++) {
            GxAssets.GpuMesh hi = null, lo = null;
            try {
                hi = GxAssets.loadStatic(ctx.getAssets(), "models/chute_" + k + ".gxm");
                lo = GxAssets.loadStatic(ctx.getAssets(), "models/chute_" + k + "_lod1.gxm");
            } catch (Throwable ex) {
                CrashGuard.recovered("chute" + k, ex);
            }
            if (hi == null) hi = GxAssets.fromMeshBuilder(buildChute(k));
            chuteSkins[k] = hi; chuteLod[k] = lo != null ? lo : hi;
        }
        chute = chuteSkins[0];
        airCrate = GxAssets.fromMeshBuilder(buildAirCrate());
        mb = new MeshBuilder();
        mb.addEllipsoid(0f, 0f, 0f, 1f, 1f, 1f, 10, 16, 1f, 1f, 1f);
        smokePuff = GxAssets.fromMeshBuilder(mb.build());
        for (int r = 0; r < 3; r++) for (int c = 0; c < 4; c++) shieldBlocks[r * 4 + c] = GxAssets.fromMeshBuilder(buildShieldBlock(c, r));
    }

    // ------------------------------------------------------------------ attach a world
    public void attach(Level.MapDef m, android.content.Context ctx) {
        detach();
        map = m;
        t = m.terrain;
        d = m.big;
        C = t.chunks;
        int NC = C * C;
        chunkVbo = new int[NC];
        chunkLod = new int[NC];
        cMinY = new float[NC];
        cMaxY = new float[NC];
        chunkMeshes = new GxAssets.GpuMesh[NC][];
        chunkRequested = new boolean[NC];
        roadCpu = null;
        roadGpu = new GxAssets.GpuMesh[NC];
        bridgeCpu = null;
        bridgeGpu = new GxAssets.GpuMesh[NC];
        railCpu = null;
        railGpu = new GxAssets.GpuMesh[NC];
        proxy = new GxAssets.GpuMesh[NC];
        for (int cz = 0; cz < C; cz++) for (int cx = 0; cx < C; cx++) {
            int c = cz * C + cx;
            chunkLod[c] = -1;
            cMinY[c] = t.chunkMinY(cx, cz) - Terrain.SKIRT;
            cMaxY[c] = Math.max(t.chunkMaxY(cx, cz), 0f) + 14f;
            float[] p = d.cProxy[c];
            if (p.length > 0) proxy[c] = GxAssets.uploadStatic(p, p.length / 11);
        }
        // macro colour map: 4096 on capable GPUs, 2048 on low tier
        if (texMap != 0) GLES30.glDeleteTextures(1, new int[]{texMap}, 0);
        texMap = GxAssets.loadTextureScaled(ctx, "map/bharat_color.jpg", gv.mapSample(), gv.texWhiteId());

        instBroad = new int[NC]; instPine = new int[NC]; instRock = new int[NC]; instPalm = new int[NC];
        nBroad = new int[NC]; nPine = new int[NC]; nRock = new int[NC]; nPalm = new int[NC];
        if (palmMesh == null) palmMesh = GxAssets.fromMeshBuilder(LandmarkMeshes.build(LandmarkMeshes.PALM));
        for (int c = 0; c < NC; c++) {
            nBroad[c] = d.cTreesBroad[c].length / 4; instBroad[c] = uploadInst(d.cTreesBroad[c]);
            nPine[c] = d.cTreesPine[c].length / 4; instPine[c] = uploadInst(d.cTreesPine[c]);
            nRock[c] = d.cRocks[c].length / 4; instRock[c] = uploadInst(d.cRocks[c]);
            if (d.cTreesPalm != null) { nPalm[c] = d.cTreesPalm[c].length / 4; instPalm[c] = uploadInst(d.cTreesPalm[c]); }
        }
        instSp = new int[6][NC]; nSp = new int[6][NC];
        if (blenderTrees) {
            for (int c = 0; c < NC; c++) {
                FloatBagL[] bag = new FloatBagL[6];
                for (int i = 0; i < 6; i++) bag[i] = new FloatBagL();
                float[] b = d.cTreesBroad[c];
                for (int i = 0; i + 3 < b.length; i += 4) {
                    int h = hash(b[i], b[i + 2]);
                    int sp = (h % 100) < 45 ? 0 : ((h % 100) < 80 ? 1 : 2);
                    float sc = b[i + 3] * (sp == 2 ? 0.85f : 0.92f);
                    bag[sp].add4(b[i], b[i + 1], b[i + 2], sc);
                    addBush(bag[5], b[i], b[i + 2], h);
                }
                float[] pn = d.cTreesPine[c];
                for (int i = 0; i + 3 < pn.length; i += 4) {
                    bag[3].add4(pn[i], pn[i + 1], pn[i + 2], pn[i + 3] * 0.85f);
                    if ((hash(pn[i], pn[i + 2]) & 1) == 0) addBush(bag[5], pn[i], pn[i + 2], hash(pn[i + 2], pn[i]));
                }
                if (d.cTreesPalm != null) {
                    float[] pl = d.cTreesPalm[c];
                    for (int i = 0; i + 3 < pl.length; i += 4) bag[4].add4(pl[i], pl[i + 1], pl[i + 2], pl[i + 3] * 0.95f);
                }
                for (int i = 0; i < 6; i++) { float[] arr = bag[i].arr(); nSp[i][c] = arr.length / 4; instSp[i][c] = uploadInst(arr); }
            }
        }
        running = true;
        worker = new Thread(new Runnable() {
            @Override public void run() { workerLoop(); }
        }, "gx-chunks");
        worker.setPriority(Thread.MIN_PRIORITY + 1);
        worker.start();
    }

    public boolean attached() { return map != null; }

    public void detach() {
        running = false;
        if (worker != null) { worker.interrupt(); worker = null; }
        if (map == null) return;
        int NC = C * C;
        for (int c = 0; c < NC; c++) {
            if (chunkVbo[c] != 0) GLES30.glDeleteBuffers(1, new int[]{chunkVbo[c]}, 0);
            freeChunk(c);
            if (proxy[c] != null) GLES30.glDeleteBuffers(1, new int[]{proxy[c].vbo}, 0);
            if (roadGpu != null && roadGpu[c] != null) { GLES30.glDeleteBuffers(1, new int[]{roadGpu[c].vbo}, 0); roadGpu[c] = null; }
            if (bridgeGpu != null && bridgeGpu[c] != null) { GLES30.glDeleteBuffers(1, new int[]{bridgeGpu[c].vbo}, 0); bridgeGpu[c] = null; }
            if (railGpu != null && railGpu[c] != null) { GLES30.glDeleteBuffers(1, new int[]{railGpu[c].vbo}, 0); railGpu[c] = null; }
            int[] ib = {instBroad[c], instPine[c], instRock[c], instPalm[c]};
            for (int b : ib) if (b != 0) GLES30.glDeleteBuffers(1, new int[]{b}, 0);
            if (instSp != null) for (int i = 0; i < 6; i++) if (instSp[i][c] != 0) { GLES30.glDeleteBuffers(1, new int[]{instSp[i][c]}, 0); instSp[i][c] = 0; }
        }
        ready.clear();
        requests.clear();
        map = null;
    }

    private static int hash(float x, float z) {
        int h = Float.floatToIntBits(x * 12.9898f) * 73856093 ^ Float.floatToIntBits(z * 78.233f) * 19349663;
        h ^= (h >>> 13); h *= 0x5bd1e995; h ^= (h >>> 15);
        return h & 0x7fffffff;
    }

    /** One undergrowth bush 3-6 m from a tree, on dry land and off roads (visual only, no collision). */
    private void addBush(FloatBagL bag, float x, float z, int h) {
        float a = (h % 628) * 0.01f, r = 3f + ((h >>> 10) % 30) * 0.1f;
        float bx = x + (float) Math.cos(a) * r, bz = z + (float) Math.sin(a) * r;
        float y = t.height(bx, bz);
        if (y < 1.2f) return;
        if (map.big != null && BigMap.nearRoad(map.big, bx, bz, 2.5f)) return;
        bag.add4(bx, y - 0.05f, bz, 0.75f + ((h >>> 5) % 50) * 0.01f);
    }

    private static final class FloatBagL {
        float[] a = new float[64]; int n;
        void add4(float x, float y, float z, float w) {
            if (n + 4 > a.length) a = java.util.Arrays.copyOf(a, a.length * 2);
            a[n++] = x; a[n++] = y; a[n++] = z; a[n++] = w;
        }
        float[] arr() { return java.util.Arrays.copyOf(a, n); }
    }

    private int uploadInst(float[] a) {
        if (a.length == 0) return 0;
        FloatBuffer fb = ByteBuffer.allocateDirect(a.length * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
        fb.put(a).position(0);
        int[] id = new int[1];
        GLES30.glGenBuffers(1, id, 0);
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, id[0]);
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, a.length * 4, fb, GLES30.GL_STATIC_DRAW);
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0);
        return id[0];
    }

    private void workerLoop() {
        try {
            Level.MapDef m0 = map;
            if (m0 != null && m0.big != null) roadCpu = RoadMeshes.build(m0);
        } catch (Throwable ex) {
            CrashGuard.recovered("roads", ex);
        }
        try {
            Level.MapDef m0 = map;
            if (m0 != null && m0.bridges != null) bridgeCpu = m0.bridges.buildMeshes(t);
        } catch (Throwable ex) {
            CrashGuard.recovered("bridges", ex);
        }
        try {
            Level.MapDef m0 = map;
            if (m0 != null && m0.railway != null) railCpu = m0.railway.buildMeshes(t);
        } catch (Throwable ex) {
            CrashGuard.recovered("railway", ex);
        }
        while (running) {
            Integer c = requests.poll();
            if (c == null) {
                try { Thread.sleep(8); } catch (InterruptedException e) { return; }
                continue;
            }
            Level.MapDef m = map;
            if (m == null) return;
            try {
                MeshBuilder.Mesh[] meshes = WorldBuilder.buildChunk(m, d.cWalls[c], d.cSlabs[c], d.cStairs[c], d.cDecor[c], d.cRoofs[c]);
                ready.add(new Object[]{c, meshes});
            } catch (Throwable ex) {             // v8.1: never let the chunk worker take the app down
                CrashGuard.recovered("chunk " + c, ex);
                ready.add(new Object[]{c, new MeshBuilder.Mesh[0]});
            }
        }
    }

    private void freeChunk(int c) {
        GxAssets.GpuMesh[] ms = chunkMeshes[c];
        if (ms != null) for (GxAssets.GpuMesh g : ms) if (g != null) GLES30.glDeleteBuffers(1, new int[]{g.vbo}, 0);
        chunkMeshes[c] = null;
        chunkRequested[c] = false;
    }

    // ------------------------------------------------------------------ streaming (GL thread, once per frame)
    public void stream(float camX, float camZ) {
        if (map == null) return;
        float cs = t.chunkSize;
        // finished building chunks -> GPU (budget 2/frame)
        for (int k = 0; k < 2; k++) {
            Object[] r = ready.poll();
            if (r == null) break;
            int c = (Integer) r[0];
            if (!chunkRequested[c]) continue;
            MeshBuilder.Mesh[] ms = (MeshBuilder.Mesh[]) r[1];
            GxAssets.GpuMesh[] old = chunkMeshes[c];   // v8.1: a duplicate build must not leak the previous VBOs
            if (old != null) for (GxAssets.GpuMesh o : old) if (o != null) GLES30.glDeleteBuffers(1, new int[]{o.vbo}, 0);
            GxAssets.GpuMesh[] g = new GxAssets.GpuMesh[ms.length];
            for (int i = 0; i < ms.length; i++) g[i] = ms[i] != null ? GxAssets.fromMeshBuilder(ms[i]) : null;
            chunkMeshes[c] = g;
        }
        int rebuilt = 0, roadUp = 0;
        MeshBuilder.Mesh[] rc = roadCpu, bc = bridgeCpu, lc = railCpu;
        for (int cz = 0; cz < C; cz++) for (int cx = 0; cx < C; cx++) {
            int c = cz * C + cx;
            float dist = rectDist(camX, camZ, cx * cs, cz * cs, (cx + 1) * cs, (cz + 1) * cs);
            if (rc != null && rc[c] != null) {
                if (roadGpu[c] == null && dist < ROAD_R && roadUp < 1) { roadGpu[c] = GxAssets.fromMeshBuilder(rc[c]); roadUp++; }
                else if (roadGpu[c] != null && dist > ROAD_R + 140f) { GLES30.glDeleteBuffers(1, new int[]{roadGpu[c].vbo}, 0); roadGpu[c] = null; }
            }
            if (bc != null && bc[c] != null) {
                if (bridgeGpu[c] == null && dist < BRIDGE_R && roadUp < 2) { bridgeGpu[c] = GxAssets.fromMeshBuilder(bc[c]); roadUp++; }
                else if (bridgeGpu[c] != null && dist > BRIDGE_R + 140f) { GLES30.glDeleteBuffers(1, new int[]{bridgeGpu[c].vbo}, 0); bridgeGpu[c] = null; }
            }
            if (lc != null && lc[c] != null) {
                if (railGpu[c] == null && dist < BRIDGE_R && roadUp < 3) { railGpu[c] = GxAssets.fromMeshBuilder(lc[c]); roadUp++; }
                else if (railGpu[c] != null && dist > BRIDGE_R + 140f) { GLES30.glDeleteBuffers(1, new int[]{railGpu[c].vbo}, 0); railGpu[c] = null; }
            }
            int lod = dist < 140f ? 0 : (dist < 420f ? 1 : (dist < 900f ? 2 : 3));
            if (chunkLod[c] < 0) lod = Math.max(lod, chunkVbo[c] == 0 && rebuilt > 40 ? 3 : lod);
            if (lod != chunkLod[c] && (rebuilt < 3 || chunkLod[c] < 0)) {
                float[] v = t.buildChunkVerts(cx, cz, lod);
                FloatBuffer fb = ByteBuffer.allocateDirect(v.length * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
                fb.put(v).position(0);
                if (chunkVbo[c] == 0) {
                    int[] id = new int[1];
                    GLES30.glGenBuffers(1, id, 0);
                    chunkVbo[c] = id[0];
                }
                GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, chunkVbo[c]);
                GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, v.length * 4, fb, GLES30.GL_STATIC_DRAW);
                chunkLod[c] = lod;
                rebuilt++;
            }
            // building detail streaming
            boolean want = dist < DETAIL_R;
            if (want && !chunkRequested[c] && (d.cWalls[c].length + d.cSlabs[c].length) > 0) {
                chunkRequested[c] = true;
                requests.add(c);
            } else if (!want && dist > DETAIL_R + 120f && chunkRequested[c]) {
                freeChunk(c);
            }
        }
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0);
    }

    private static float rectDist(float x, float z, float x0, float z0, float x1, float z1) {
        float dx = Math.max(Math.max(x0 - x, 0f), x - x1);
        float dz = Math.max(Math.max(z0 - z, 0f), z - z1);
        return (float) Math.sqrt(dx * dx + dz * dz);
    }

    /** AABB vs view-projection frustum (all 8 corners outside one clip plane = culled). */
    private boolean visible(float[] vp, float x0, float y0, float z0, float x1, float y1, float z1) {
        for (int plane = 0; plane < 5; plane++) {
            int out = 0;
            for (int k = 0; k < 8; k++) {
                float x = (k & 1) == 0 ? x0 : x1, y = (k & 2) == 0 ? y0 : y1, z = (k & 4) == 0 ? z0 : z1;
                float cx = vp[0] * x + vp[4] * y + vp[8] * z + vp[12];
                float cy = vp[1] * x + vp[5] * y + vp[9] * z + vp[13];
                float cz = vp[2] * x + vp[6] * y + vp[10] * z + vp[14];
                float cw = vp[3] * x + vp[7] * y + vp[11] * z + vp[15];
                float dd;
                switch (plane) {
                    case 0: dd = cw + cx; break;
                    case 1: dd = cw - cx; break;
                    case 2: dd = cw + cy; break;
                    case 3: dd = cw - cy; break;
                    default: dd = cw + cz; break;
                }
                if (dd < 0f) out++;
            }
            if (out == 8) return false;
        }
        return true;
    }

    // ------------------------------------------------------------------ drawing
    /** Terrain (main pass only - terrain receives shadows but does not cast them). */
    public void drawTerrain(float[] vp, float camX, float camZ) {
        if (map == null || gv.isShadowPass()) return;
        float cs = t.chunkSize;
        int prog = gv.progStaticId();
        int[] u = gv.staticUniforms();
        GLES30.glUseProgram(prog);
        GLES30.glUniformMatrix4fv(u[GameView.U_MODEL], 1, false, GameView.IDENTITY, 0);
        GLES30.glUniform4f(u[GameView.U_TINT], 1f, 1f, 1f, 1f);
        GLES30.glUniform1f(u[GameView.U_UNLIT], 0f);
        GLES30.glUniform1f(u[GameView.U_SPEC], 0.04f);
        GLES30.glUniform1f(u[GameView.U_RIM], 0f);
        GLES30.glUniform1i(u[GameView.U_MODE], 4);
        GLES30.glUniform1i(u[GameView.U_INST], 0);
        GLES30.glUniform1f(u[GameView.U_NRMON], texNrmGrass != 0 && !gv.lowTier() ? 1f : 0f);
        bindTex(0, texMap);
        bindTex(2, texDetGrass);
        bindTex(3, texDetRock);
        bindTex(4, texNrmGrass);
        bindTex(5, texNrmRock);
        for (int i = 0; i < 4; i++) GLES30.glEnableVertexAttribArray(i);
        GLES30.glDisableVertexAttribArray(4);
        float farCap = gv.fogCullDist();
        for (int cz = 0; cz < C; cz++) for (int cx = 0; cx < C; cx++) {
            int c = cz * C + cx;
            if (chunkVbo[c] == 0 || chunkLod[c] < 0) continue;
            if (cMaxY[c] < -6f) continue; // deep sea chunk fully under the ocean
            if (rectDist(camX, camZ, cx * cs, cz * cs, (cx + 1) * cs, (cz + 1) * cs) > farCap) continue;   // v7: hidden by fog
            if (!visible(vp, cx * cs, cMinY[c], cz * cs, (cx + 1) * cs, cMaxY[c], (cz + 1) * cs)) continue;
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, chunkVbo[c]);
            GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 44, 0);
            GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, 44, 12);
            GLES30.glVertexAttribPointer(2, 3, GLES30.GL_FLOAT, false, 44, 24);
            GLES30.glVertexAttribPointer(3, 2, GLES30.GL_FLOAT, false, 44, 36);
            int lod = chunkLod[c];
            GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, lodIbo[lod]);
            GLES30.glDrawElements(GLES30.GL_TRIANGLES, lodIdxCount[lod], GLES30.GL_UNSIGNED_SHORT, 0);
        }
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, 0);
        GLES30.glUniform1f(u[GameView.U_NRMON], 0f);
        bindTex(0, gv.texWhiteId());
    }

    private static void bindTex(int unit, int tex) {
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + unit);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex);
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
    }

    static final float ROAD_R = 380f;

    static final float BRIDGE_R = 520f;

    /** v10.1: bridge structures (concrete decks, parapets, piers); drawn in the main and the shadow pass. */
    public void drawBridges(float[] vp, float camX, float camZ, float focusX, float focusZ, float shadowHalf) {
        if (map == null || bridgeGpu == null) return;
        float cs = t.chunkSize;
        boolean sp = gv.isShadowPass();
        for (int cz = 0; cz < C; cz++) for (int cx = 0; cx < C; cx++) {
            int c = cz * C + cx;
            if (bridgeGpu[c] == null) continue;
            float x0 = cx * cs, z0 = cz * cs, x1 = x0 + cs, z1 = z0 + cs;
            if (sp) {
                if (focusX + shadowHalf < x0 || focusX - shadowHalf > x1 || focusZ + shadowHalf < z0 || focusZ - shadowHalf > z1) continue;
            } else {
                if (rectDist(camX, camZ, x0, z0, x1, z1) > BRIDGE_R) continue;
                if (!visible(vp, x0, cMinY[c] - 30f, z0, x1, cMaxY[c] + 12f, z1)) continue;
            }
            gv.drawStaticPublic(bridgeGpu[c], gv.worldTex(6), GameView.IDENTITY, 1f, 1f, 1f, 1f, 0f, 0.18f, 0f, 0);
        }
    }

    /** v10.2: railway structures (track, viaducts, overhead line, crossings, platforms); main + shadow pass. */
    public void drawRail(float[] vp, float camX, float camZ, float focusX, float focusZ, float shadowHalf) {
        if (map == null || railGpu == null) return;
        float cs = t.chunkSize;
        boolean sp = gv.isShadowPass();
        for (int cz = 0; cz < C; cz++) for (int cx = 0; cx < C; cx++) {
            int c = cz * C + cx;
            if (railGpu[c] == null) continue;
            float x0 = cx * cs, z0 = cz * cs, x1 = x0 + cs, z1 = z0 + cs;
            if (sp) {
                if (focusX + shadowHalf < x0 || focusX - shadowHalf > x1 || focusZ + shadowHalf < z0 || focusZ - shadowHalf > z1) continue;
            } else {
                if (rectDist(camX, camZ, x0, z0, x1, z1) > BRIDGE_R) continue;
                if (!visible(vp, x0, cMinY[c] - 30f, z0, x1, cMaxY[c] + 14f, z1)) continue;
            }
            gv.drawStaticPublic(railGpu[c], gv.worldTex(6), GameView.IDENTITY, 1f, 1f, 1f, 1f, 0f, 0.22f, 0f, 0);
        }
    }

    /** v9: asphalt road ribbons (main pass only), pulled toward the camera with polygon offset. */
    public void drawRoads(float[] vp, float camX, float camZ) {
        if (map == null || gv.isShadowPass() || roadGpu == null) return;
        float cs = t.chunkSize;
        GLES30.glEnable(GLES30.GL_POLYGON_OFFSET_FILL);
        GLES30.glPolygonOffset(-1.5f, -6f);
        for (int cz = 0; cz < C; cz++) for (int cx = 0; cx < C; cx++) {
            int c = cz * C + cx;
            if (roadGpu[c] == null) continue;
            float x0 = cx * cs, z0 = cz * cs, x1 = x0 + cs, z1 = z0 + cs;
            if (rectDist(camX, camZ, x0, z0, x1, z1) > ROAD_R) continue;
            if (!visible(vp, x0, cMinY[c], z0, x1, cMaxY[c], z1)) continue;
            gv.drawStaticPublic(roadGpu[c], gv.worldTex(10), GameView.IDENTITY, 1f, 1f, 1f, 1f, 0f, 0.10f, 0f, 0);
        }
        GLES30.glPolygonOffset(0f, 0f);
        GLES30.glDisable(GLES30.GL_POLYGON_OFFSET_FILL);
    }

    /** Buildings: detailed chunks near, proxies far. In the shadow pass only chunks near the light focus. */
    public void drawBuildings(float[] vp, float camX, float camZ, float focusX, float focusZ, float shadowHalf) {
        if (map == null) return;
        float cs = t.chunkSize;
        boolean sp = gv.isShadowPass();
        int[] u = gv.staticUniforms();
        for (int cz = 0; cz < C; cz++) for (int cx = 0; cx < C; cx++) {
            int c = cz * C + cx;
            float x0 = cx * cs, z0 = cz * cs, x1 = x0 + cs, z1 = z0 + cs;
            if (sp) {
                if (focusX + shadowHalf < x0 || focusX - shadowHalf > x1 || focusZ + shadowHalf < z0 || focusZ - shadowHalf > z1) continue;
            } else if (!visible(vp, x0, cMinY[c], z0, x1, cMaxY[c] + 12f, z1)) continue;
            GxAssets.GpuMesh[] ms = chunkMeshes[c];
            float dist = rectDist(camX, camZ, x0, z0, x1, z1);
            if (ms != null) {
                for (int tx = 1; tx < ms.length; tx++) {
                    if (ms[tx] == null) continue;
                    float spec = (tx == 3 || tx == 7 || tx == 10) ? 0.35f : (tx == 11 ? 0.25f : 0.12f);
                    if (!sp) {
                        boolean nrm = texNrm[tx] != 0 && dist < 90f && !gv.lowTier() && gv.quality() >= 2;
                        GLES30.glUseProgram(gv.progStaticId());
                        GLES30.glUniform1f(u[GameView.U_NRMON], nrm ? 1f : 0f);
                        if (nrm) bindTex(4, texNrm[tx]);
                    }
                    gv.drawStaticPublic(ms[tx], gv.worldTex(tx), GameView.IDENTITY, 1f, 1f, 1f, 1f, 0f, spec, 0f, 0);
                }
                if (!sp) GLES30.glUniform1f(u[GameView.U_NRMON], 0f);
            } else if (!sp && proxy[c] != null && dist < Math.min(1500f, gv.fogCullDist() * 0.85f)) {
                gv.drawStaticPublic(proxy[c], gv.texWhiteId(), GameView.IDENTITY, 1f, 1f, 1f, 1f, 0f, 0.05f, 0f, 0);
            }
        }
    }

    /** GPU-instanced vegetation and rocks. */
    public void drawVegetation(float[] vp, float camX, float camZ, float focusX, float focusZ, float shadowHalf) {
        if (map == null) return;
        float cs = t.chunkSize;
        boolean sp = gv.isShadowPass();
        float vegFarNow = vegFar(), fullTreeNow = fullTree();
        for (int cz = 0; cz < C; cz++) for (int cx = 0; cx < C; cx++) {
            int c = cz * C + cx;
            float x0 = cx * cs, z0 = cz * cs, x1 = x0 + cs, z1 = z0 + cs;
            float dist = rectDist(camX, camZ, x0, z0, x1, z1);
            if (sp) {
                if (focusX + shadowHalf < x0 || focusX - shadowHalf > x1 || focusZ + shadowHalf < z0 || focusZ - shadowHalf > z1) continue;
            } else {
                if (dist > vegFarNow) continue;
                if (!visible(vp, x0, cMinY[c], z0, x1, cMaxY[c] + 14f, z1)) continue;
            }
            boolean full = dist < fullTreeNow;
            if (blenderTrees) {
                // LOD0 near, LOD1 mid, 4-tri impostor far; shadows always use LOD1 (leafy but cheap)
                int lod = sp ? 1 : (full ? 0 : (dist < midTree() ? 1 : 2));
                for (int i = 0; i < 5; i++) {
                    if (nSp[i][c] > 0) drawInstanced(treeMesh[i][lod], instSp[i][c], nSp[i][c], 5, 0.05f, texTreeAtlas);
                }
                if (nSp[5][c] > 0 && dist < (sp ? 40f : bushFar())) drawInstanced(treeMesh[5][dist < fullTreeNow * 0.6f ? 0 : 1], instSp[5][c], nSp[5][c], 5, 0.04f, texTreeAtlas);
            } else {
                if (nBroad[c] > 0) drawInstanced(full ? treeFull : treeLow, instBroad[c], nBroad[c], 3, 0.08f);
                if (nPine[c] > 0) drawInstanced(full ? pineFull : pineLow, instPine[c], nPine[c], 3, 0.06f);
                if (nPalm[c] > 0) drawInstanced(palmMesh, instPalm[c], nPalm[c], 3, 0.07f);
            }
            if (nRock[c] > 0 && (sp || dist < 600f)) drawInstanced(rockMesh, instRock[c], nRock[c], 0, 0.1f);
        }
    }

    private void drawInstanced(GxAssets.GpuMesh m, int instVbo, int count, int mode, float spec) {
        drawInstanced(m, instVbo, count, mode, spec, 0);
    }

    private void drawInstanced(GxAssets.GpuMesh m, int instVbo, int count, int mode, float spec, int tex) {
        if (m == null || instVbo == 0) return;
        boolean sp = gv.isShadowPass();
        boolean alphaTest = tex != 0;
        if (sp) {
            GLES30.glUseProgram(gv.progDepthStaticId());
            GLES30.glUniform1i(gv.depthInstLoc(), 1);
            GLES30.glUniformMatrix4fv(gv.depthLightVPLoc(), 1, false, gv.lightVPMat(), 0);
            if (gv.depthAlphaLoc() >= 0) GLES30.glUniform1i(gv.depthAlphaLoc(), alphaTest ? 1 : 0);
            if (alphaTest) {
                if (gv.depthTexLoc() >= 0) GLES30.glUniform1i(gv.depthTexLoc(), 0);
                GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex);
            }
        } else {
            int[] u = gv.staticUniforms();
            GLES30.glUseProgram(gv.progStaticId());
            GLES30.glUniform1i(u[GameView.U_INST], 1);
            GLES30.glUniformMatrix4fv(u[GameView.U_MODEL], 1, false, GameView.IDENTITY, 0);
            GLES30.glUniform4f(u[GameView.U_TINT], 1f, 1f, 1f, 1f);
            GLES30.glUniform1f(u[GameView.U_UNLIT], 0f);
            GLES30.glUniform1f(u[GameView.U_SPEC], spec);
            GLES30.glUniform1f(u[GameView.U_RIM], 0.12f);
            GLES30.glUniform1i(u[GameView.U_MODE], mode);
            GLES30.glUniform1f(u[GameView.U_NRMON], 0f);
            bindTex(0, alphaTest ? tex : gv.texWhiteId());
        }
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, m.vbo);
        GLES30.glEnableVertexAttribArray(0);
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 44, 0);
        if (!sp) {
            for (int i = 1; i < 4; i++) GLES30.glEnableVertexAttribArray(i);
            GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, 44, 12);
            GLES30.glVertexAttribPointer(2, 3, GLES30.GL_FLOAT, false, 44, 24);
            GLES30.glVertexAttribPointer(3, 2, GLES30.GL_FLOAT, false, 44, 36);
        } else {
            for (int i = 1; i < 4; i++) GLES30.glDisableVertexAttribArray(i);
            if (alphaTest) {
                GLES30.glEnableVertexAttribArray(3);
                GLES30.glVertexAttribPointer(3, 2, GLES30.GL_FLOAT, false, 44, 36);
            }
        }
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, instVbo);
        GLES30.glEnableVertexAttribArray(4);
        GLES30.glVertexAttribPointer(4, 4, GLES30.GL_FLOAT, false, 16, 0);
        GLES30.glVertexAttribDivisor(4, 1);
        GLES30.glDrawArraysInstanced(GLES30.GL_TRIANGLES, 0, m.vertexCount, count);
        GLES30.glVertexAttribDivisor(4, 0);
        GLES30.glDisableVertexAttribArray(4);
        if (sp && alphaTest) {
            GLES30.glDisableVertexAttribArray(3);
            if (gv.depthAlphaLoc() >= 0) GLES30.glUniform1i(gv.depthAlphaLoc(), 0);
        }
        if (sp) GLES30.glUniform1i(gv.depthInstLoc(), 0);
        else GLES30.glUniform1i(gv.staticUniforms()[GameView.U_INST], 0);
    }

    // ------------------------------------------------------------------ procedural props (low-poly, art-directed)
    private static void buildPine(MeshBuilder mb, boolean low) {
        int seg = low ? 5 : 9;
        mb.addCylinderY(0f, 0f, 0f, 0.16f, 0.11f, 2.4f, seg, 0.36f, 0.25f, 0.17f);
        float[][] tiers = low ? new float[][]{{1.6f, 2.0f, 4.2f}, {3.6f, 1.4f, 3.4f}} :
                new float[][]{{1.4f, 2.3f, 3.0f}, {2.8f, 1.95f, 2.8f}, {4.1f, 1.55f, 2.5f}, {5.3f, 1.12f, 2.2f}, {6.4f, 0.7f, 1.8f}};
        for (int i = 0; i < tiers.length; i++) {
            float y = tiers[i][0], r = tiers[i][1], h = tiers[i][2];
            float shade = 0.82f + i * 0.05f;
            cone(mb, 0f, y, 0f, r, h, seg + (low ? 0 : 2), 0.16f * shade, 0.36f * shade, 0.17f * shade, i * 0.7f);
        }
    }

    private static void buildBroadLow(MeshBuilder mb) {
        mb.addCylinderY(0f, 0f, 0f, 0.2f, 0.14f, 2.6f, 5, 0.38f, 0.28f, 0.18f);
        mb.addEllipsoid(0f, 3.9f, 0f, 2.4f, 2.0f, 2.4f, 7, 10, 0.26f, 0.45f, 0.18f);
        mb.addEllipsoid(0.7f, 4.9f, 0.3f, 1.5f, 1.3f, 1.5f, 7, 10, 0.30f, 0.50f, 0.20f);
    }

    private static void buildRock(MeshBuilder mb) {
        // faceted boulder: perturbed ellipsoid shells
        mb.addEllipsoid(0f, 0.35f, 0f, 1.2f, 0.85f, 1.0f, 7, 10, 0.50f, 0.49f, 0.46f);
        mb.addEllipsoid(0.45f, 0.65f, -0.2f, 0.7f, 0.6f, 0.75f, 7, 10, 0.56f, 0.55f, 0.52f);
        mb.addEllipsoid(-0.5f, 0.25f, 0.35f, 0.65f, 0.45f, 0.6f, 7, 10, 0.46f, 0.45f, 0.42f);
    }

    /** Cone with a slight twist per tier so stacked pine tiers do not line up. */
    private static void cone(MeshBuilder mb, float cx, float y, float cz, float r, float h, int seg, float cr, float cg, float cb, float twist) {
        for (int i = 0; i < seg; i++) {
            float a0 = (float) (i * Math.PI * 2 / seg) + twist, a1 = (float) ((i + 1) * Math.PI * 2 / seg) + twist;
            float x0 = cx + (float) Math.sin(a0) * r, z0 = cz + (float) Math.cos(a0) * r;
            float x1 = cx + (float) Math.sin(a1) * r, z1 = cz + (float) Math.cos(a1) * r;
            float am = (a0 + a1) * 0.5f;
            float nx = (float) Math.sin(am) * h, ny = r, nz = (float) Math.cos(am) * h;
            float nl = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
            nx /= nl; ny /= nl; nz /= nl;
            float dark = 0.86f + 0.14f * (float) Math.abs(Math.sin(am * 3f));
            mb.vert(x0, y, z0, nx, ny, nz, cr * dark, cg * dark, cb * dark, 0f, 0f);
            mb.vert(x1, y, z1, nx, ny, nz, cr * dark, cg * dark, cb * dark, 1f, 0f);
            mb.vert(cx, y + h, cz, nx, ny, nz, cr * 1.15f, cg * 1.15f, cb * 1.1f, 0.5f, 1f);
            // underside
            mb.vert(x1, y, z1, 0f, -1f, 0f, cr * 0.55f, cg * 0.55f, cb * 0.55f, 0f, 0f);
            mb.vert(x0, y, z0, 0f, -1f, 0f, cr * 0.55f, cg * 0.55f, cb * 0.55f, 1f, 0f);
            mb.vert(cx, y + h * 0.12f, cz, 0f, -1f, 0f, cr * 0.5f, cg * 0.5f, cb * 0.5f, 0.5f, 1f);
        }
    }

    /** C-130-style cargo plane, ~30 m wingspan, nose toward +Z. */
    private static MeshBuilder.Mesh buildPlane() {
        MeshBuilder mb = new MeshBuilder();
        float gr = 0.46f, gg = 0.50f, gb = 0.44f;     // olive grey
        mb.addCylinderZ(0f, 0f, -11f, 1.75f, 19f, 14, gr, gg, gb);              // fuselage
        mb.addEllipsoid(0f, -0.1f, 8.4f, 1.75f, 1.65f, 2.6f, 7, 10, gr, gg, gb);        // nose
        mb.addEllipsoid(0f, 0.55f, 8.9f, 1.0f, 0.55f, 1.2f, 7, 10, 0.12f, 0.16f, 0.2f); // cockpit glass
        mb.addEllipsoid(0f, 0.45f, -12.4f, 1.62f, 1.55f, 5.2f, 8, 12, gr, gg, gb); // tail cone
        mb.addBox(0f, 1.75f, 1.2f, 31f, 0.42f, 3.6f, gr * 0.95f, gg * 0.95f, gb * 0.95f);       // wing
        mb.addBox(0f, 3.6f, -15.8f, 0.4f, 5.2f, 3.4f, gr, gg, gb);              // fin
        mb.addBox(0f, 1.4f, -16.2f, 11f, 0.3f, 2.6f, gr, gg, gb);               // tailplane
        float[] ex = {-10.5f, -5.4f, 5.4f, 10.5f};
        for (float x : ex) {
            mb.addCylinderZ(x, 1.3f, -0.6f, 0.6f, 4.4f, 10, 0.36f, 0.38f, 0.36f);
            mb.addEllipsoid(x, 1.3f, 3.9f, 0.4f, 0.4f, 0.4f, 7, 10, 0.2f, 0.2f, 0.2f);
        }
        mb.addBox(0f, -1.55f, -1f, 3.4f, 0.5f, 7f, 0.38f, 0.40f, 0.36f);         // gear pods
        // GX stripe
        mb.addBox(0f, 0.2f, 2.5f, 3.56f, 0.32f, 4f, 0.85f, 0.18f, 0.12f);
        return mb.build();
    }

    /** Square-ish ram-air canopy (centre at origin, lines down to the jumper at y = -5). */
    public static final int CHUTE_SKINS = 5;
    public static final String[] CHUTE_NAMES = {"GX CLASSIC", "ROYAL GOLD", "TIRANGA", "NEON CYBER", "RAKSHAS INFERNO"};
    public final GxAssets.GpuMesh[] chuteSkins = new GxAssets.GpuMesh[CHUTE_SKINS];
    public final GxAssets.GpuMesh[] chuteLod = new GxAssets.GpuMesh[CHUTE_SKINS];

    /** Cell colour for each skin pattern. */
    public static float[] chuteColor(int skin, int cell, int cells, boolean under) {
        float r, g, b;
        float t = cell / (float) (cells - 1);
        switch (skin) {
            case 1: {  // Royal Gold: gold / black with a white crown band
                boolean k = (cell % 3) == 1;
                r = k ? 0.10f : 1.0f; g = k ? 0.09f : 0.76f; b = k ? 0.08f : 0.18f;
                if (cell == cells / 2) { r = 0.98f; g = 0.96f; b = 0.90f; }
                break;
            }
            case 2: {  // Tiranga: saffron / white / green with a navy chakra cell
                if (t < 0.34f) { r = 1.0f; g = 0.55f; b = 0.12f; }
                else if (t < 0.67f) { r = 0.97f; g = 0.97f; b = 0.95f; }
                else { r = 0.07f; g = 0.53f; b = 0.20f; }
                if (cell == cells / 2) { r = 0.06f; g = 0.12f; b = 0.55f; }
                break;
            }
            case 3: {  // Neon Cyber: dark with cyan / magenta neon stripes
                int m = cell % 4;
                if (m == 0) { r = 0.05f; g = 0.95f; b = 1.0f; }
                else if (m == 2) { r = 1.0f; g = 0.10f; b = 0.80f; }
                else { r = 0.07f; g = 0.07f; b = 0.12f; }
                break;
            }
            case 4: {  // Rakshas Inferno: black -> crimson -> ember gradient
                float e = 1f - Math.abs(t - 0.5f) * 2f;
                r = 0.25f + 0.75f * e; g = 0.03f + 0.35f * e * e; b = 0.02f;
                if ((cell & 1) == 1) { r *= 0.35f; g *= 0.35f; b = 0.02f; }
                break;
            }
            default: { // GX Classic: red / yellow with white edges
                boolean red = (cell % 2) == 0;
                r = red ? 0.92f : 0.99f; g = red ? 0.20f : 0.80f; b = red ? 0.12f : 0.16f;
                if (cell == 0 || cell == cells - 1) { r = 0.97f; g = 0.97f; b = 0.97f; }
                break;
            }
        }
        if (under) { r *= 0.62f; g *= 0.62f; b *= 0.62f; }
        return new float[]{r, g, b};
    }

    /** Premium ram-air canopy: 13 cells with airfoil thickness, ribs, end stabilisers, cascaded lines + risers. */
    public static MeshBuilder.Mesh buildChute(int skin) {
        MeshBuilder mb = new MeshBuilder();
        int cells = 13;
        float span = 8.4f, chord = 3.1f, arc = 1.75f, thick = 0.34f;
        float lineCol = skin == 3 ? 0.55f : 0.16f;
        for (int i = 0; i < cells; i++) {
            float u0 = i / (float) cells - 0.5f, u1 = (i + 1) / (float) cells - 0.5f;
            float a0 = u0 * arc, a1 = u1 * arc;
            float R = span * 0.56f;
            float x0 = (float) Math.sin(a0) * R, y0 = (float) Math.cos(a0) * R * 0.42f - R * 0.42f;
            float x1 = (float) Math.sin(a1) * R, y1 = (float) Math.cos(a1) * R * 0.42f - R * 0.42f;
            float nx = (float) Math.sin((a0 + a1) * 0.5f), ny = (float) Math.cos((a0 + a1) * 0.5f);
            float[] top = chuteColor(skin, i, cells, false), bot = chuteColor(skin, i, cells, true);
            // airfoil: 4 chord segments, thick nose (front +Z) tapering to the trailing edge
            int segs = 4;
            for (int sgi = 0; sgi < segs; sgi++) {
                float c0 = sgi / (float) segs, c1 = (sgi + 1) / (float) segs;
                float z0 = chord * (0.5f - c0), z1 = chord * (0.5f - c1);
                float h0 = thick * (float) Math.sin(Math.PI * Math.min(1f, 0.15f + c0 * 0.95f)) * (1f - c0 * 0.55f);
                float h1 = thick * (float) Math.sin(Math.PI * Math.min(1f, 0.15f + c1 * 0.95f)) * (1f - c1 * 0.55f);
                float puff = 0.05f;   // inflated cell crown
                // top skin (bulged at mid-cell)
                float xm = (x0 + x1) * 0.5f, ym = (y0 + y1) * 0.5f;
                mb.quad(x0, y0 + h0, z0, 0f, 0f, xm, ym + h0 + puff, z0, 0.5f, 0f, xm, ym + h1 + puff, z1, 0.5f, 1f, x0, y0 + h1, z1, 0f, 1f,
                        nx, ny, 0f, top[0], top[1], top[2]);
                mb.quad(xm, ym + h0 + puff, z0, 0.5f, 0f, x1, y1 + h0, z0, 1f, 0f, x1, y1 + h1, z1, 1f, 1f, xm, ym + h1 + puff, z1, 0.5f, 1f,
                        nx, ny, 0f, top[0], top[1], top[2]);
                // bottom skin
                mb.quad(x0, y0, z1, 0f, 0f, x1, y1, z1, 1f, 0f, x1, y1, z0, 1f, 1f, x0, y0, z0, 0f, 1f,
                        -nx, -ny, 0f, bot[0], bot[1], bot[2]);
            }
            // nose: open cell mouths (dark) + rib
            float hN = thick * (float) Math.sin(Math.PI * 0.15f);
            mb.quad(x0, y0, chord * 0.5f, 0f, 0f, x1, y1, chord * 0.5f, 1f, 0f, x1, y1 + hN, chord * 0.5f, 1f, 1f, x0, y0 + hN, chord * 0.5f, 0f, 1f,
                    0f, 0f, 1f, top[0] * 0.25f, top[1] * 0.25f, top[2] * 0.25f);
            // rib wall at the left edge of each cell
            mb.quad(x0, y0, -chord * 0.5f, 0f, 0f, x0, y0, chord * 0.5f, 1f, 0f, x0, y0 + thick, chord * 0.2f, 1f, 1f, x0, y0 + thick * 0.2f, -chord * 0.5f, 0f, 1f,
                    -ny, nx, 0f, bot[0], bot[1], bot[2]);
            // cascaded suspension lines: 3 per rib (front, mid, rear) converging on 2 riser points
            if (i % 2 == 0 || i == cells - 1) {
                float rx = x0 < 0f ? -0.32f : 0.32f;
                for (int k = 0; k < 3; k++) {
                    float lz = chord * (0.35f - k * 0.35f);
                    addLine(mb, x0, y0, lz, rx, -5.0f, 0.05f, 0.012f, lineCol);
                }
            }
        }
        // end stabilisers (triangular fins)
        for (int sd = -1; sd <= 1; sd += 2) {
            float a = sd * arc * 0.5f, R = span * 0.56f;
            float x = (float) Math.sin(a) * R, y = (float) Math.cos(a) * R * 0.42f - R * 0.42f;
            float[] col = chuteColor(skin, sd < 0 ? 0 : cells - 1, cells, false);
            mb.quad(x, y, chord * 0.45f, 0f, 0f, x, y, -chord * 0.45f, 1f, 0f, x + sd * 0.05f, y - 0.9f, -chord * 0.1f, 1f, 1f, x + sd * 0.05f, y - 0.9f, chord * 0.1f, 0f, 1f,
                    sd, 0f, 0f, col[0], col[1], col[2]);
        }
        // risers + slider + toggles
        for (int sd = -1; sd <= 1; sd += 2) {
            addLine(mb, sd * 0.32f, -5.0f, 0f, sd * 0.24f, -5.9f, 0f, 0.03f, 0.12f);
            mb.addBox(sd * 0.28f, -5.0f, 0f, 0.12f, 0.06f, 0.12f, 0.75f, 0.75f, 0.78f);
        }
        mb.addBox(0f, -4.2f, 0f, 0.9f, 0.04f, 0.7f, lineCol + 0.3f, lineCol + 0.3f, lineCol + 0.32f);
        return mb.build();
    }

    private static void addLine(MeshBuilder mb, float ax, float ay, float az, float bx, float by, float bz, float w, float col) {
        float dx = bx - ax, dy = by - ay, dz = bz - az;
        float len = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (len < 1e-3f) return;
        // thin quad strip (two crossed ribbons) along the line
        float px = -dy / len * 0, pz = 0f;
        float ox1 = w, oz1 = 0f, ox2 = 0f, oz2 = w;
        mb.quad(ax - ox1, ay, az - oz1, 0f, 0f, ax + ox1, ay, az + oz1, 1f, 0f, bx + ox1, by, bz + oz1, 1f, 1f, bx - ox1, by, bz - oz1, 0f, 1f,
                0f, 0f, 1f, col, col, col);
        mb.quad(ax, ay, az - oz2 - px, 0f, 0f, ax, ay, az + oz2 + pz, 1f, 0f, bx, by, bz + oz2, 1f, 1f, bx, by, bz - oz2, 0f, 1f,
                1f, 0f, 0f, col, col, col);
    }

    private static MeshBuilder.Mesh buildAirCrate() {
        MeshBuilder mb = new MeshBuilder();
        mb.addBox(0f, 0.55f, 0f, 1.5f, 1.1f, 1.5f, 0.86f, 0.56f, 0.14f);
        mb.addBox(0f, 0.55f, 0f, 1.56f, 0.18f, 1.56f, 0.22f, 0.22f, 0.24f);
        mb.addBox(0f, 0.55f, 0f, 0.18f, 1.14f, 1.56f, 0.22f, 0.22f, 0.24f);
        mb.addBox(0f, 0.55f, 0f, 1.56f, 1.14f, 0.18f, 0.22f, 0.22f, 0.24f);
        mb.addBox(0f, 1.12f, 0f, 0.9f, 0.06f, 0.9f, 0.95f, 0.15f, 0.1f);
        return mb.build();
    }

    /** One 0.75 m Minecraft-style block of the 4x3 shield wall; the front face shows its slice of "GX STUDIO". */
    private static MeshBuilder.Mesh buildShieldBlock(int col, int row) {
        MeshBuilder mb = new MeshBuilder();
        float s = 0.75f, h = s * 0.5f;
        float cx = -1.5f + s * (col + 0.5f), cy = s * (row + 0.5f), cz = 0f;
        // front face (-Z faces the deployer since wall yaw = player yaw + PI): text atlas region v in [0, 0.5]
        float u0 = col / 4f, u1 = (col + 1) / 4f, v0 = 0.5f * (1f - (row + 1) / 3f), v1 = 0.5f * (1f - row / 3f);
        // +Z viewer sees -X on the left: column order = col, block left edge (x-h) = u0
        mb.quad(cx + h, cy - h, cz + h, u1, v1, cx - h, cy - h, cz + h, u0, v1, cx - h, cy + h, cz + h, u0, v0, cx + h, cy + h, cz + h, u1, v0, 0f, 0f, 1f, 1f, 1f, 1f);
        // -Z viewer sees +X on the left: column order = 3-col, block left edge (x+h) = (3-col)/4
        float w0 = (3 - col) / 4f, w1 = (4 - col) / 4f;
        mb.quad(cx - h, cy - h, cz - h, w1, v1, cx + h, cy - h, cz - h, w0, v1, cx + h, cy + h, cz - h, w0, v0, cx - h, cy + h, cz - h, w1, v0, 0f, 0f, -1f, 1f, 1f, 1f);
        // plain stone faces: v in [0.5, 1]
        mb.quad(cx + h, cy - h, cz - h, 0f, 1f, cx + h, cy - h, cz + h, 1f, 1f, cx + h, cy + h, cz + h, 1f, 0.5f, cx + h, cy + h, cz - h, 0f, 0.5f, 1f, 0f, 0f, 0.9f, 0.9f, 0.9f);
        mb.quad(cx - h, cy - h, cz + h, 0f, 1f, cx - h, cy - h, cz - h, 1f, 1f, cx - h, cy + h, cz - h, 1f, 0.5f, cx - h, cy + h, cz + h, 0f, 0.5f, -1f, 0f, 0f, 0.9f, 0.9f, 0.9f);
        mb.quad(cx - h, cy + h, cz - h, 0f, 1f, cx + h, cy + h, cz - h, 1f, 1f, cx + h, cy + h, cz + h, 1f, 0.5f, cx - h, cy + h, cz + h, 0f, 0.5f, 0f, 1f, 0f, 1f, 1f, 1f);
        mb.quad(cx - h, cy - h, cz + h, 0f, 1f, cx + h, cy - h, cz + h, 1f, 1f, cx + h, cy - h, cz - h, 1f, 0.5f, cx - h, cy - h, cz - h, 0f, 0.5f, 0f, -1f, 0f, 0.6f, 0.6f, 0.6f);
        return mb.build();
    }

    /** 512x512 atlas: top half = dark stone wall with glowing "GX STUDIO", bottom half = stone block tile. */
    private static int makeShieldTexture() {
        Bitmap bmp = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(bmp);
        java.util.Random r = new java.util.Random(7);
        Paint p = new Paint();
        // pixel-art stone: 16px cells, Minecraft-like noise
        for (int y = 0; y < 512; y += 8) for (int x = 0; x < 512; x += 8) {
            int v = 70 + r.nextInt(46);
            boolean top = y < 256;
            int rr = top ? (int) (v * 0.80f) : v, gg = top ? (int) (v * 0.78f) : v, bb = top ? (int) (v * 0.86f) : (int) (v * 1.03f);
            p.setColor(Color.rgb(Math.min(255, rr), Math.min(255, gg), Math.min(255, bb)));
            cv.drawRect(x, y, x + 8, y + 8, p);
        }
        // block seams (4x3 grid on the top half, single block on the bottom)
        p.setColor(Color.rgb(28, 26, 30));
        for (int c = 0; c <= 4; c++) cv.drawRect(c * 128 - 3, 0, c * 128 + 3, 256, p);
        for (int rw = 0; rw <= 3; rw++) cv.drawRect(0, rw * 85.33f - 3, 512, rw * 85.33f + 3, p);
        cv.drawRect(0, 256, 512, 262, p);
        cv.drawRect(0, 506, 512, 512, p);
        cv.drawRect(0, 256, 6, 512, p);
        cv.drawRect(506, 256, 512, 512, p);
        // cracks with ember glow
        Paint crack = new Paint(Paint.ANTI_ALIAS_FLAG);
        crack.setStrokeWidth(3f);
        crack.setColor(Color.rgb(255, 90, 30));
        for (int k = 0; k < 14; k++) {
            float x = r.nextInt(512), y = r.nextInt(240);
            for (int s = 0; s < 4; s++) {
                float nx = x + r.nextInt(40) - 20, ny = y + r.nextInt(30);
                cv.drawLine(x, y, nx, ny, crack);
                x = nx; y = ny;
            }
        }
        // GX STUDIO lettering: blocky font, red-orange glow, carved shadow
        Paint t = new Paint(Paint.ANTI_ALIAS_FLAG);
        t.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
        t.setTextAlign(Paint.Align.CENTER);
        t.setTextSize(118f);
        t.setColor(Color.rgb(15, 10, 10));
        cv.drawText("GX", 256 + 5, 112 + 5, t);
        t.setShadowLayer(18f, 0f, 0f, Color.rgb(255, 60, 10));
        t.setShader(new LinearGradient(0, 20, 0, 115, Color.rgb(255, 214, 90), Color.rgb(230, 40, 20), Shader.TileMode.CLAMP));
        cv.drawText("GX", 256, 112, t);
        t.setShader(null);
        t.setTextSize(70f);
        t.clearShadowLayer();
        t.setColor(Color.rgb(15, 10, 10));
        cv.drawText("STUDIO", 256 + 4, 205 + 4, t);
        t.setShadowLayer(14f, 0f, 0f, Color.rgb(255, 70, 20));
        t.setShader(new LinearGradient(0, 150, 0, 210, Color.rgb(255, 230, 140), Color.rgb(255, 80, 30), Shader.TileMode.CLAMP));
        cv.drawText("STUDIO", 256, 205, t);
        int[] id = new int[1];
        GLES30.glGenTextures(1, id, 0);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, id[0]);
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR_MIPMAP_LINEAR);
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_NEAREST);
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE);
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE);
        GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bmp, 0);
        GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D);
        bmp.recycle();
        return id[0];
    }
}
