package com.godex.gxfps;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * v10.1: real road bridges for the Bharat map.
 *
 * v10 built every bridge as ONE axis-aligned box spanning the bounding box of the crossing: diagonal crossings
 * became giant platforms, decks floated above or sank into the banks, vehicles (which only follow the terrain)
 * dropped into the river under them, and duplicate crossings stacked boxes on top of each other.
 *
 * Now every bridge is a polyline that follows its road exactly ({@code pts = [[x,z,deckY],...]} every 2 m, baked
 * by tools/bake/fix_roads.py). The deck surface is an analytic function here, so players, bots AND vehicles drive
 * over it; the road ribbon is laid on top of the deck (seamless asphalt + markings from bank to bank), parapets
 * are opened wherever another road joins the bridge, and piers / girders are generated along the true direction.
 */
public final class Bridges {
    public static final class Bridge {
        float[] x, z, y;          // vertices along the centre line
        float hw;                 // half width of the deck
        int kind, road;
        boolean[] railL, railR;   // per segment: parapet present on left / right
        float minX, minZ, maxX, maxZ;
    }

    public final List<Bridge> list = new ArrayList<Bridge>();
    // broadphase: per 32 m cell -> packed (bridge << 16 | segment)
    private static final float CELL = 32f;
    private int gw;
    private int[][] cells;
    private static final float RAIL_H = 1.1f;

    public static Bridges load(JSONArray arr, float worldSize) throws Exception {
        Bridges b = new Bridges();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.getJSONObject(i);
            if (!o.has("pts")) continue;                   // legacy axis-aligned record: ignored
            JSONArray p = o.getJSONArray("pts");
            if (p.length() < 2) continue;
            Bridge br = new Bridge();
            int n = p.length();
            br.x = new float[n]; br.z = new float[n]; br.y = new float[n];
            br.minX = br.minZ = 1e9f; br.maxX = br.maxZ = -1e9f;
            for (int k = 0; k < n; k++) {
                JSONArray q = p.getJSONArray(k);
                br.x[k] = (float) q.getDouble(0); br.z[k] = (float) q.getDouble(1); br.y[k] = (float) q.getDouble(2);
                br.minX = Math.min(br.minX, br.x[k]); br.maxX = Math.max(br.maxX, br.x[k]);
                br.minZ = Math.min(br.minZ, br.z[k]); br.maxZ = Math.max(br.maxZ, br.z[k]);
            }
            br.hw = (float) o.optDouble("w", 10.0) * 0.5f;
            br.kind = o.optInt("kind", 2);
            br.road = o.optInt("road", -1);
            br.railL = bits(o.optString("railL", ""), n - 1);
            br.railR = bits(o.optString("railR", ""), n - 1);
            b.list.add(br);
        }
        b.index(worldSize);
        return b;
    }

    private static boolean[] bits(String s, int n) {
        boolean[] r = new boolean[Math.max(0, n)];
        for (int i = 0; i < r.length; i++) r[i] = i >= s.length() || s.charAt(i) == '1';
        return r;
    }

    private void index(float S) {
        gw = Math.max(1, (int) Math.ceil(S / CELL));
        List<List<Integer>> tmp = new ArrayList<List<Integer>>(gw * gw);
        for (int i = 0; i < gw * gw; i++) tmp.add(null);
        for (int bi = 0; bi < list.size(); bi++) {
            Bridge b = list.get(bi);
            float pad = b.hw + 1.5f;
            for (int s = 0; s + 1 < b.x.length; s++) {
                int i0 = cl((Math.min(b.x[s], b.x[s + 1]) - pad) / CELL), i1 = cl((Math.max(b.x[s], b.x[s + 1]) + pad) / CELL);
                int j0 = cl((Math.min(b.z[s], b.z[s + 1]) - pad) / CELL), j1 = cl((Math.max(b.z[s], b.z[s + 1]) + pad) / CELL);
                for (int j = j0; j <= j1; j++) for (int i = i0; i <= i1; i++) {
                    List<Integer> c = tmp.get(j * gw + i);
                    if (c == null) { c = new ArrayList<Integer>(); tmp.set(j * gw + i, c); }
                    c.add((bi << 16) | s);
                }
            }
        }
        cells = new int[gw * gw][];
        for (int i = 0; i < cells.length; i++) {
            List<Integer> c = tmp.get(i);
            if (c == null) continue;
            cells[i] = new int[c.size()];
            for (int k = 0; k < c.size(); k++) cells[i][k] = c.get(k);
        }
    }

    private int cl(float v) { return Math.max(0, Math.min(gw - 1, (int) v)); }

    private int[] cellAt(float x, float z) {
        if (cells == null) return null;
        int i = (int) (x / CELL), j = (int) (z / CELL);
        if (i < 0 || j < 0 || i >= gw || j >= gw) return null;
        return cells[j * gw + i];
    }

    /** Deck surface height at (x,z) (highest deck if several overlap), or NaN when not over a deck. */
    public float deckY(float x, float z) {
        int[] c = cellAt(x, z);
        if (c == null) return Float.NaN;
        float best = Float.NaN;
        for (int e : c) {
            Bridge b = list.get(e >>> 16); int s = e & 0xFFFF;
            float ax = b.x[s], az = b.z[s], dx = b.x[s + 1] - ax, dz = b.z[s + 1] - az;
            float len2 = dx * dx + dz * dz;
            if (len2 < 1e-6f) continue;
            float len = (float) Math.sqrt(len2);
            float px = x - ax, pz = z - az;
            float u = (px * dx + pz * dz) / len;
            if (u < -0.6f || u > len + 0.6f) continue;     // joints overlap slightly (no cracks on bends)
            float v = (-px * dz + pz * dx) / len;
            if (Math.abs(v) > b.hw) continue;
            float f = Math.max(0f, Math.min(1f, u / len));
            float y = b.y[s] + (b.y[s + 1] - b.y[s]) * f;
            if (Float.isNaN(best) || y > best) best = y;
        }
        return best;
    }

    /** Walkable / drivable deck under a body standing at curY (it must not be far below the deck). */
    public float supportY(float x, float z, float curY, float stepUp) {
        float d = deckY(x, z);
        if (Float.isNaN(d) || curY < d - stepUp) return Float.NaN;
        return d;
    }

    /** True when a cylinder (radius r, feet y, height h) touches a parapet. */
    public boolean railHit(float x, float y, float z, float r, float h) {
        int[] c = cellAt(x, z);
        if (c == null) return false;
        for (int e : c) {
            Bridge b = list.get(e >>> 16); int s = e & 0xFFFF;
            float ax = b.x[s], az = b.z[s], dx = b.x[s + 1] - ax, dz = b.z[s + 1] - az;
            float len = (float) Math.sqrt(dx * dx + dz * dz);
            if (len < 1e-3f) continue;
            dx /= len; dz /= len;
            float px = x - ax, pz = z - az;
            float u = px * dx + pz * dz;
            if (u < -r || u > len + r) continue;
            float v = -px * dz + pz * dx;                  // + = left side
            float off = Math.abs(v) - b.hw;
            if (off < -0.35f - r || off > r + 0.05f) continue;
            if (v > 0 ? !b.railL[s] : !b.railR[s]) continue;
            float f = Math.max(0f, Math.min(1f, u / len));
            float deck = b.y[s] + (b.y[s + 1] - b.y[s]) * f;
            if (y + h > deck - 0.3f && y < deck + RAIL_H - 0.05f) return true;
        }
        return false;
    }

    // ================================================================ meshes
    private static final float CR = 0.80f, CG = 0.79f, CB = 0.76f;        // concrete
    private static final float SR = 0.55f, SG = 0.58f, SB = 0.62f;        // painted steel rail

    /** Bridge structure (deck slab, fascia girders, parapets with steel rail, piers) partitioned per terrain chunk. */
    public MeshBuilder.Mesh[] buildMeshes(Terrain t) {
        int C = t.chunks;
        float cs = t.chunkSize;
        MeshBuilder[] mbs = new MeshBuilder[C * C];
        for (Bridge b : list) {
            int n = b.x.length;
            float sinceP = 6f;
            for (int s = 0; s + 1 < n; s++) {
                float ax = b.x[s], az = b.z[s], bx = b.x[s + 1], bz = b.z[s + 1];
                float dx = bx - ax, dz = bz - az, len = (float) Math.sqrt(dx * dx + dz * dz);
                if (len < 1e-3f) continue;
                // mitred side normals at both ends (continuous edges around bends)
                float[] na = sideNormal(b, s), nb = sideNormal(b, s + 1);
                int ci = chunkOf(C, cs, (ax + bx) * 0.5f, (az + bz) * 0.5f);
                if (mbs[ci] == null) mbs[ci] = new MeshBuilder();
                MeshBuilder mb = mbs[ci];
                float ya = b.y[s], yb = b.y[s + 1];
                float hw = b.hw;
                float top = -0.03f, depth = 1.05f;          // deck top sits just under the asphalt ribbon
                float lax = ax + na[0] * hw, laz = az + na[1] * hw, lbx = bx + nb[0] * hw, lbz = bz + nb[1] * hw;
                float rax = ax - na[0] * hw, raz = az - na[1] * hw, rbx = bx - nb[0] * hw, rbz = bz - nb[1] * hw;
                float u0 = s * len / 4f, u1 = (s + 1) * len / 4f;
                // deck top (concrete edge strip visible beside the ribbon) + underside
                mb.quad(lax, ya + top, laz, 0f, u0, lbx, yb + top, lbz, 0f, u1, rbx, yb + top, rbz, hw / 2f, u1, rax, ya + top, raz, hw / 2f, u0,
                        0f, 1f, 0f, CR * 0.9f, CG * 0.9f, CB * 0.9f);
                mb.quad(rax, ya - depth, raz, 0f, u0, rbx, yb - depth, rbz, 0f, u1, lbx, yb - depth, lbz, hw / 2f, u1, lax, ya - depth, laz, hw / 2f, u0,
                        0f, -1f, 0f, CR * 0.55f, CG * 0.55f, CB * 0.55f);
                // fascia girders (outer faces)
                sideFace(mb, lax, laz, lbx, lbz, ya + top, yb + top, ya - depth, yb - depth, na[0], na[1], u0, u1, 0.85f);
                sideFace(mb, rbx, rbz, rax, raz, yb + top, ya + top, yb - depth, ya - depth, -na[0], -na[1], u1, u0, 0.85f);
                // parapets: low concrete curb + posts + steel top rail, only where no road joins the deck
                for (int side = 0; side < 2; side++) {
                    boolean on = side == 0 ? b.railL[s] : b.railR[s];
                    if (!on) continue;
                    float sg = side == 0 ? 1f : -1f;
                    float oxA = na[0] * sg, ozA = na[1] * sg, oxB = nb[0] * sg, ozB = nb[1] * sg;
                    // curb 0.45 m high, 0.35 m thick (outer face flush with the fascia)
                    float o0 = hw, o1 = hw - 0.35f;
                    float p0ax = ax + oxA * o0, p0az = az + ozA * o0, p0bx = bx + oxB * o0, p0bz = bz + ozB * o0;
                    float p1ax = ax + oxA * o1, p1az = az + ozA * o1, p1bx = bx + oxB * o1, p1bz = bz + ozB * o1;
                    float h0 = 0.45f;
                    if (side == 0) {
                        sideFace(mb, p0ax, p0az, p0bx, p0bz, ya + h0, yb + h0, ya + top, yb + top, oxA, ozA, u0, u1, 0.95f);
                        sideFace(mb, p1bx, p1bz, p1ax, p1az, yb + h0, ya + h0, yb + top, ya + top, -oxA, -ozA, u1, u0, 0.95f);
                        mb.quad(p0ax, ya + h0, p0az, 0f, u0, p0bx, yb + h0, p0bz, 0f, u1, p1bx, yb + h0, p1bz, 0.1f, u1, p1ax, ya + h0, p1az, 0.1f, u0,
                                0f, 1f, 0f, CR, CG, CB);
                    } else {
                        sideFace(mb, p0bx, p0bz, p0ax, p0az, yb + h0, ya + h0, yb + top, ya + top, oxA, ozA, u1, u0, 0.95f);
                        sideFace(mb, p1ax, p1az, p1bx, p1bz, ya + h0, yb + h0, ya + top, yb + top, -oxA, -ozA, u0, u1, 0.95f);
                        mb.quad(p1ax, ya + h0, p1az, 0f, u0, p1bx, yb + h0, p1bz, 0f, u1, p0bx, yb + h0, p0bz, 0.1f, u1, p0ax, ya + h0, p0az, 0.1f, u0,
                                0f, 1f, 0f, CR, CG, CB);
                    }
                    // steel post at the segment start + top rail over the curb centre
                    float mo = hw - 0.17f;
                    float qx = ax + oxA * mo, qz = az + ozA * mo, ex = bx + oxB * mo, ez = bz + ozB * mo;
                    box(mb, qx, ya + h0, qz, 0.07f, RAIL_H - h0, dx / len, dz / len, 0.07f, SR, SG, SB);
                    rail(mb, qx, ya + RAIL_H - 0.05f, qz, ex, yb + RAIL_H - 0.05f, ez, 0.06f, 0.05f);
                    rail(mb, qx, ya + 0.78f, qz, ex, yb + 0.78f, ez, 0.035f, 0.03f);
                }
                // piers every ~14 m where the deck stands clear of the ground
                sinceP += len;
                float mx = (ax + bx) * 0.5f, mz = (az + bz) * 0.5f, my = (ya + yb) * 0.5f;
                float g = t.height(mx, mz);
                if (sinceP >= 14f && my - g > 1.6f && s > 0 && s + 2 < n) {
                    sinceP = 0f;
                    float ux = dx / len, uz = dz / len;
                    float base = Math.min(g, t.height(mx + na[0] * hw * 0.5f, mz + na[1] * hw * 0.5f)) - 1.5f;
                    float capTop = my - depth;
                    // hammerhead cap beam across the deck
                    box(mb, mx, capTop - 0.7f, mz, 0.6f, 0.7f, ux, uz, hw * 0.92f, CR * 0.8f, CG * 0.8f, CB * 0.8f);
                    // two round-ish columns (octagonal prisms)
                    for (int k = -1; k <= 1; k += 2) {
                        float cx = mx + na[0] * hw * 0.45f * k, cz = mz + na[1] * hw * 0.45f * k;
                        column(mb, cx, base, cz, capTop - 0.7f, 0.55f);
                    }
                }
            }
        }
        MeshBuilder.Mesh[] out = new MeshBuilder.Mesh[C * C];
        for (int i = 0; i < out.length; i++) out[i] = (mbs[i] != null && mbs[i].getVertexCount() > 0) ? mbs[i].build() : null;
        return out;
    }

    private static int chunkOf(int C, float cs, float x, float z) {
        int cx = Math.max(0, Math.min(C - 1, (int) (x / cs))), cz = Math.max(0, Math.min(C - 1, (int) (z / cs)));
        return cz * C + cx;
    }

    /** Left-pointing unit normal at vertex k, mitred between adjacent segments (length-corrected). */
    private static float[] sideNormal(Bridge b, int k) {
        int n = b.x.length;
        float tx = 0f, tz = 0f;
        if (k > 0) { float dx = b.x[k] - b.x[k - 1], dz = b.z[k] - b.z[k - 1], l = (float) Math.sqrt(dx * dx + dz * dz); if (l > 1e-4f) { tx += dx / l; tz += dz / l; } }
        if (k + 1 < n) { float dx = b.x[k + 1] - b.x[k], dz = b.z[k + 1] - b.z[k], l = (float) Math.sqrt(dx * dx + dz * dz); if (l > 1e-4f) { tx += dx / l; tz += dz / l; } }
        float l = (float) Math.sqrt(tx * tx + tz * tz);
        if (l < 1e-4f) return new float[]{1f, 0f};
        tx /= l; tz /= l;
        // left of travel direction (x,z) is (-z, x)
        return new float[]{-tz, tx};
    }

    /** Vertical quad a->b with tops ya/yb and bottoms ba/bb, outward normal (nx,nz). */
    private static void sideFace(MeshBuilder mb, float ax, float az, float bx, float bz, float ya, float yb, float ba, float bb,
                                 float nx, float nz, float u0, float u1, float shade) {
        mb.quad(ax, ya, az, u0, ya / 4f, ax, ba, az, u0, ba / 4f, bx, bb, bz, u1, bb / 4f, bx, yb, bz, u1, yb / 4f,
                nx, 0f, nz, CR * shade, CG * shade, CB * shade);
    }

    /** Oriented box standing on y0 (height hgt): half extent hu along (ux,uz), hv across it. */
    private static void box(MeshBuilder mb, float cx, float y0, float cz, float hu, float hgt, float ux, float uz, float hv,
                            float r, float g, float bl) {
        float vx = -uz, vz = ux;
        float[][] c = new float[4][];
        c[0] = new float[]{cx - ux * hu - vx * hv, cz - uz * hu - vz * hv};
        c[1] = new float[]{cx + ux * hu - vx * hv, cz + uz * hu - vz * hv};
        c[2] = new float[]{cx + ux * hu + vx * hv, cz + uz * hu + vz * hv};
        c[3] = new float[]{cx - ux * hu + vx * hv, cz - uz * hu + vz * hv};
        float y1 = y0 + hgt;
        float[][] nrm = {{-vx, -vz}, {ux, uz}, {vx, vz}, {-ux, -uz}};
        for (int i = 0; i < 4; i++) {
            float[] a = c[i], b = c[(i + 1) & 3];
            mb.quad(a[0], y1, a[1], 0f, y1 / 4f, a[0], y0, a[1], 0f, y0 / 4f, b[0], y0, b[1], 0.5f, y0 / 4f, b[0], y1, b[1], 0.5f, y1 / 4f,
                    nrm[i][0], 0f, nrm[i][1], r, g, bl);
        }
        mb.quad(c[0][0], y1, c[0][1], 0f, 0f, c[3][0], y1, c[3][1], 0f, 0.5f, c[2][0], y1, c[2][1], 0.5f, 0.5f, c[1][0], y1, c[1][1], 0.5f, 0f,
                0f, 1f, 0f, r, g, bl);
    }

    /** Square-section steel rail between two points (half sizes w across, hgt vertical). */
    private static void rail(MeshBuilder mb, float ax, float ay, float az, float bx, float by, float bz, float w, float hh) {
        float dx = bx - ax, dz = bz - az, l = (float) Math.sqrt(dx * dx + dz * dz);
        if (l < 1e-4f) return;
        float vx = -dz / l * w, vz = dx / l * w;
        float k = 1.15f;
        // top
        mb.quad(ax - vx, ay + hh, az - vz, 0f, 0f, ax + vx, ay + hh, az + vz, 0.05f, 0f, bx + vx, by + hh, bz + vz, 0.05f, 0.5f, bx - vx, by + hh, bz - vz, 0f, 0.5f,
                0f, 1f, 0f, SR * k, SG * k, SB * k);
        // two sides
        mb.quad(ax + vx, ay + hh, az + vz, 0f, 0f, ax + vx, ay - hh, az + vz, 0.05f, 0f, bx + vx, by - hh, bz + vz, 0.05f, 0.5f, bx + vx, by + hh, bz + vz, 0f, 0.5f,
                vx / w, 0f, vz / w, SR, SG, SB);
        mb.quad(bx - vx, by + hh, bz - vz, 0f, 0f, bx - vx, by - hh, bz - vz, 0.05f, 0f, ax - vx, ay - hh, az - vz, 0.05f, 0.5f, ax - vx, ay + hh, az - vz, 0f, 0.5f,
                -vx / w, 0f, -vz / w, SR, SG, SB);
        // bottom
        mb.quad(bx - vx, by - hh, bz - vz, 0f, 0f, bx + vx, by - hh, bz + vz, 0.05f, 0f, ax + vx, ay - hh, az + vz, 0.05f, 0.5f, ax - vx, ay - hh, az - vz, 0f, 0.5f,
                0f, -1f, 0f, SR * 0.6f, SG * 0.6f, SB * 0.6f);
    }

    /** Octagonal concrete column. */
    private static void column(MeshBuilder mb, float cx, float y0, float cz, float y1, float r) {
        int seg = 8;
        for (int i = 0; i < seg; i++) {
            double a0 = Math.PI * 2 * i / seg, a1 = Math.PI * 2 * (i + 1) / seg, am = (a0 + a1) * 0.5;
            float x0 = cx + (float) Math.cos(a0) * r, z0 = cz + (float) Math.sin(a0) * r;
            float x1 = cx + (float) Math.cos(a1) * r, z1 = cz + (float) Math.sin(a1) * r;
            float nx = (float) Math.cos(am), nz = (float) Math.sin(am);
            float u0 = i / (float) seg, u1 = (i + 1) / (float) seg;
            mb.quad(x1, y1, z1, u1, y1 / 4f, x1, y0, z1, u1, y0 / 4f, x0, y0, z0, u0, y0 / 4f, x0, y1, z0, u0, y1 / 4f,
                    nx, 0f, nz, CR * 0.82f, CG * 0.82f, CB * 0.82f);
        }
    }
}
