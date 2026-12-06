package com.godex.gxfps;

import android.content.res.AssetManager;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.ShortBuffer;

/**
 * GX DeadZone v6 - 4x4 km streamed heightfield island (baked offline by tools/bake/gen_erangel.py).
 * 1025x1025 samples (3.9 m spacing), chunked 16x16 (250 m chunks, 64 cells each) with 4 LOD levels
 * that share one index buffer per LOD (vertex grids are topologically identical across chunks).
 */
public final class Terrain {

    public static final int CHUNK_CELLS = 64;
    public static final int[] LOD_STEP = {1, 2, 4, 8};
    public static final float SKIRT = 9f;

    public final int N;
    public final float cell, size, minH, maxH;
    public final float[] h;
    public final int chunks;          // chunks per side (16)
    public final float chunkSize;     // metres (250)

    private Terrain(int n, float cell, float minH, float maxH, float[] h) {
        this.N = n;
        this.cell = cell;
        this.size = cell * (n - 1);
        this.minH = minH;
        this.maxH = maxH;
        this.h = h;
        this.chunks = (n - 1) / CHUNK_CELLS;
        this.chunkSize = CHUNK_CELLS * cell;
    }

    public static Terrain load(AssetManager am, String path) {
        byte[] raw = GxAssets.readAll(am, path);
        if (raw == null || raw.length < 20) return null;
        ByteBuffer bb = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN);
        int magic = bb.getInt();
        int n = bb.getInt();
        if (magic != 0x4D485847 || n < 3) return null;
        float cell = bb.getFloat(), mn = bb.getFloat(), mx = bb.getFloat();
        ShortBuffer sb = bb.slice().order(ByteOrder.LITTLE_ENDIAN).asShortBuffer();
        float[] h = new float[n * n];
        float sc = (mx - mn) / 65535f;
        for (int i = 0; i < n * n; i++) h[i] = mn + (sb.get(i) & 0xFFFF) * sc;
        return new Terrain(n, cell, mn, mx, h);
    }

    /** Raw grid sample (clamped). */
    public float sample(int i, int j) {
        if (i < 0) i = 0; else if (i >= N) i = N - 1;
        if (j < 0) j = 0; else if (j >= N) j = N - 1;
        return h[j * N + i];
    }

    /** Bilinear height at world (x,z); open ocean outside the map. */
    public float height(float x, float z) {
        float fx = x / cell, fz = z / cell;
        if (fx < 0f || fz < 0f || fx >= N - 1 || fz >= N - 1) return -12f;
        int i = (int) fx, j = (int) fz;
        float tx = fx - i, tz = fz - j;
        int o = j * N + i;
        float a = h[o] + (h[o + 1] - h[o]) * tx;
        float b = h[o + N] + (h[o + N + 1] - h[o + N]) * tx;
        return a + (b - a) * tz;
    }

    public void normal(float x, float z, float[] out) {
        float e = cell;
        float hx = height(x + e, z) - height(x - e, z);
        float hz = height(x, z + e) - height(x, z - e);
        float nx = -hx, ny = 2f * e, nz = -hz;
        float l = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
        out[0] = nx / l; out[1] = ny / l; out[2] = nz / l;
    }

    public boolean isWater(float x, float z) {
        return height(x, z) < -0.35f;
    }

    /** Ray vs heightfield: adaptive march + bisection refine. Returns hit distance or maxT. */
    public float raycast(float ox, float oy, float oz, float dx, float dy, float dz, float maxT) {
        float t = 0f;
        float prevT = 0f;
        float prevGap = oy - height(ox, oz);
        if (prevGap < 0f) return 0f;
        int guard = 0;
        while (t < maxT && guard++ < 900) {
            float gap = (oy + dy * t) - height(ox + dx * t, oz + dz * t);
            if (gap <= 0f) {
                float a = prevT, b = t;
                for (int k = 0; k < 8; k++) {
                    float m = (a + b) * 0.5f;
                    float g = (oy + dy * m) - height(ox + dx * m, oz + dz * m);
                    if (g > 0f) a = m; else b = m;
                }
                return (a + b) * 0.5f;
            }
            prevT = t;
            prevGap = gap;
            float step = Math.max(0.6f, Math.min(gap * 0.6f, 12f));
            if (dy > 0.05f && gap > 30f) step = Math.max(step, 25f);
            t += step;
        }
        return maxT;
    }

    // ------------------------------------------------------------------ chunk meshes (indexed)
    public static int lodGridVerts(int lod) {
        int n = CHUNK_CELLS / LOD_STEP[lod] + 1;
        return n * n + 4 * (n - 1);      // grid + skirt ring
    }

    /** 11-float vertices (pos, normal, colour, uv). UV = world xz / map size (macro colour map). */
    public float[] buildChunkVerts(int cx, int cz, int lod) {
        int step = LOD_STEP[lod];
        int n = CHUNK_CELLS / step + 1;
        int nv = lodGridVerts(lod);
        float[] v = new float[nv * 11];
        int i0 = cx * CHUNK_CELLS, j0 = cz * CHUNK_CELLS;
        int k = 0;
        float inv = 1f / size;
        for (int b = 0; b < n; b++) {
            for (int a = 0; a < n; a++) {
                int gi = i0 + a * step, gj = j0 + b * step;
                k = putVert(v, k, gi, gj, 0f, inv);
            }
        }
        // skirt ring: walk the border once (n-1 per side), vertices pushed down by SKIRT
        for (int a = 0; a < n - 1; a++) k = putVert(v, k, i0 + a * step, j0, SKIRT, inv);
        for (int b = 0; b < n - 1; b++) k = putVert(v, k, i0 + (n - 1) * step, j0 + b * step, SKIRT, inv);
        for (int a = n - 1; a > 0; a--) k = putVert(v, k, i0 + a * step, j0 + (n - 1) * step, SKIRT, inv);
        for (int b = n - 1; b > 0; b--) k = putVert(v, k, i0, j0 + b * step, SKIRT, inv);
        return v;
    }

    private int putVert(float[] v, int k, int gi, int gj, float drop, float inv) {
        float x = gi * cell, z = gj * cell;
        float y = sample(gi, gj) - drop;
        float hx = sample(gi + 1, gj) - sample(gi - 1, gj);
        float hz = sample(gi, gj + 1) - sample(gi, gj - 1);
        float nx = -hx, ny = 2f * cell, nz = -hz;
        float l = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
        nx /= l; ny /= l; nz /= l;
        // soft cavity darkening from local curvature (cheap baked AO)
        float c = sample(gi, gj) * 4f - sample(gi + 2, gj) - sample(gi - 2, gj) - sample(gi, gj + 2) - sample(gi, gj - 2);
        float ao = 1f + Math.max(-0.18f, Math.min(0.10f, c * 0.012f));
        v[k++] = x; v[k++] = y; v[k++] = z;
        v[k++] = nx; v[k++] = ny; v[k++] = nz;
        v[k++] = ao; v[k++] = ao; v[k++] = ao;
        v[k++] = x * inv; v[k++] = z * inv;
        return k;
    }

    /** Shared triangle index list for an LOD (grid + skirt quads). */
    public static short[] buildLodIndices(int lod) {
        int n = CHUNK_CELLS / LOD_STEP[lod] + 1;
        int quads = (n - 1) * (n - 1);
        int ring = 4 * (n - 1);
        short[] idx = new short[quads * 6 + ring * 6];
        int k = 0;
        for (int b = 0; b < n - 1; b++) {
            for (int a = 0; a < n - 1; a++) {
                int i00 = b * n + a, i10 = i00 + 1, i01 = i00 + n, i11 = i01 + 1;
                // alternate diagonal for smoother silhouettes
                if (((a + b) & 1) == 0) {
                    idx[k++] = (short) i00; idx[k++] = (short) i01; idx[k++] = (short) i11;
                    idx[k++] = (short) i00; idx[k++] = (short) i11; idx[k++] = (short) i10;
                } else {
                    idx[k++] = (short) i00; idx[k++] = (short) i01; idx[k++] = (short) i10;
                    idx[k++] = (short) i10; idx[k++] = (short) i01; idx[k++] = (short) i11;
                }
            }
        }
        // border ring indices of the grid in the same walk order as the skirt verts
        int[] border = new int[ring];
        int q = 0;
        for (int a = 0; a < n - 1; a++) border[q++] = a;
        for (int b = 0; b < n - 1; b++) border[q++] = b * n + (n - 1);
        for (int a = n - 1; a > 0; a--) border[q++] = (n - 1) * n + a;
        for (int b = n - 1; b > 0; b--) border[q++] = b * n;
        int s0 = n * n;
        for (int r = 0; r < ring; r++) {
            int g0 = border[r], g1 = border[(r + 1) % ring];
            int sk0 = s0 + r, sk1 = s0 + (r + 1) % ring;
            idx[k++] = (short) g0; idx[k++] = (short) sk0; idx[k++] = (short) g1;
            idx[k++] = (short) g1; idx[k++] = (short) sk0; idx[k++] = (short) sk1;
        }
        return idx;
    }

    public float chunkMinY(int cx, int cz) {
        float m = 1e9f;
        int i0 = cx * CHUNK_CELLS, j0 = cz * CHUNK_CELLS;
        for (int b = 0; b <= CHUNK_CELLS; b += 8)
            for (int a = 0; a <= CHUNK_CELLS; a += 8) m = Math.min(m, sample(i0 + a, j0 + b));
        return m;
    }

    public float chunkMaxY(int cx, int cz) {
        float m = -1e9f;
        int i0 = cx * CHUNK_CELLS, j0 = cz * CHUNK_CELLS;
        for (int b = 0; b <= CHUNK_CELLS; b += 4)
            for (int a = 0; a <= CHUNK_CELLS; a += 4) m = Math.max(m, sample(i0 + a, j0 + b));
        return m;
    }
}
