package com.godex.gxfps;

/**
 * Uniform-grid broadphase (CSR layout) for the 4 km island: walls, slabs, stairs and props are bucketed into
 * square cells so collision / support / ray queries touch only nearby geometry instead of 10k+ boxes.
 * Not thread safe: used only under the GameState lock.
 */
public final class SpatialGrid {

    public static final int CAT_WALL = 0, CAT_SLAB = 1, CAT_STAIR = 2, CAT_PROP = 3;

    public final float cell;
    public final int n;
    private final int[][] start = new int[4][];
    private final int[][] items = new int[4][];
    private final int[][] stamp = new int[4][];
    private final int[] stampId = new int[4];
    private final Level.MapDef m;

    public SpatialGrid(Level.MapDef m, float cell) {
        this.m = m;
        this.cell = cell;
        this.n = Math.max(1, (int) Math.ceil(m.worldSize / cell));
        build(CAT_WALL, m.walls.size());
        build(CAT_SLAB, m.slabs.size());
        build(CAT_STAIR, m.stairs.size());
        build(CAT_PROP, m.props.size());
    }

    private void bounds(int cat, int i, float[] b) {
        switch (cat) {
            case CAT_WALL: { Level.WallBox w = m.walls.get(i); b[0] = w.x0; b[1] = w.z0; b[2] = w.x1; b[3] = w.z1; break; }
            case CAT_SLAB: { Level.FloorSlab s = m.slabs.get(i); b[0] = s.x0; b[1] = s.z0; b[2] = s.x1; b[3] = s.z1; break; }
            case CAT_STAIR: { Level.StairRamp s = m.stairs.get(i); b[0] = s.x0 - 0.3f; b[1] = s.z0 - 0.3f; b[2] = s.x1 + 0.3f; b[3] = s.z1 + 0.3f; break; }
            default: { Level.EnvProp p = m.props.get(i); b[0] = p.x - p.radius; b[1] = p.z - p.radius; b[2] = p.x + p.radius; b[3] = p.z + p.radius; break; }
        }
    }

    private int ci(float v) {
        int c = (int) (v / cell);
        return c < 0 ? 0 : (c >= n ? n - 1 : c);
    }

    private void build(int cat, int count) {
        int cells = n * n;
        int[] cnt = new int[cells + 1];
        float[] b = new float[4];
        for (int i = 0; i < count; i++) {
            bounds(cat, i, b);
            int x0 = ci(b[0]), z0 = ci(b[1]), x1 = ci(b[2]), z1 = ci(b[3]);
            for (int z = z0; z <= z1; z++) for (int x = x0; x <= x1; x++) cnt[z * n + x + 1]++;
        }
        for (int c = 0; c < cells; c++) cnt[c + 1] += cnt[c];
        int[] it = new int[cnt[cells]];
        int[] fill = new int[cells];
        for (int i = 0; i < count; i++) {
            bounds(cat, i, b);
            int x0 = ci(b[0]), z0 = ci(b[1]), x1 = ci(b[2]), z1 = ci(b[3]);
            for (int z = z0; z <= z1; z++) for (int x = x0; x <= x1; x++) {
                int c = z * n + x;
                it[cnt[c] + fill[c]++] = i;
            }
        }
        start[cat] = cnt;
        items[cat] = it;
        stamp[cat] = new int[Math.max(1, count)];
    }

    /** Collect unique item indices whose cells overlap the xz rectangle. Returns count written to out. */
    public int query(int cat, float x0, float z0, float x1, float z1, int[] out) {
        int sid = ++stampId[cat];
        if (sid == Integer.MAX_VALUE) { java.util.Arrays.fill(stamp[cat], 0); stampId[cat] = sid = 1; }
        int[] st = start[cat], it = items[cat], sp = stamp[cat];
        int cx0 = ci(x0), cz0 = ci(z0), cx1 = ci(x1), cz1 = ci(z1);
        int k = 0;
        for (int z = cz0; z <= cz1; z++) {
            for (int x = cx0; x <= cx1; x++) {
                int c = z * n + x;
                for (int q = st[c]; q < st[c + 1]; q++) {
                    int i = it[q];
                    if (sp[i] == sid) continue;
                    sp[i] = sid;
                    if (k < out.length) out[k++] = i;
                }
            }
        }
        return k;
    }

    /** Begin a fresh dedupe pass (for ray traversal across many cells). */
    public int beginStamp(int cat) {
        int sid = ++stampId[cat];
        if (sid == Integer.MAX_VALUE) { java.util.Arrays.fill(stamp[cat], 0); stampId[cat] = sid = 1; }
        return sid;
    }

    /** Items of one cell, deduped against the given stamp id. */
    public int cellItems(int cat, int cx, int cz, int sid, int[] out) {
        if (cx < 0 || cz < 0 || cx >= n || cz >= n) return 0;
        int[] st = start[cat], it = items[cat], sp = stamp[cat];
        int c = cz * n + cx, k = 0;
        for (int q = st[c]; q < st[c + 1]; q++) {
            int i = it[q];
            if (sp[i] == sid) continue;
            sp[i] = sid;
            if (k < out.length) out[k++] = i;
        }
        return k;
    }
}
