package com.godex.gxfps;

/**
 * v9: real 3D road ribbons for the India map.
 * Roads used to exist only as paint in the 1 m/px macro texture (half-res on <=7 GB phones), which looked
 * blurry and "broken" next to terrain LOD. Here every highway / state road / town street becomes a
 * terrain-hugging asphalt ribbon (resampled every 2.5 m) with gravel shoulders, white edge lines and a dashed
 * centre line, partitioned per terrain chunk so only nearby chunks are drawn. v10.1: over water the ribbon is
 * laid on the bridge deck (Bridges.deckY), so the asphalt and markings continue across every bridge.
 */
public final class RoadMeshes {
    private RoadMeshes() {}

    static final float STEP = 3.0f;
    private static final float[] OFF = {-1f, -1f, 0f, 1f, 1f};

    public static MeshBuilder.Mesh[] build(Level.MapDef m) {
        Terrain t = m.terrain;
        BigMap.Data d = m.big;
        int C = t.chunks;
        float cs = t.chunkSize;
        MeshBuilder[] mbs = new MeshBuilder[C * C];
        Bridges br = m.bridges;
        int ri = 0;
        for (float[] r : d.roads) {
            int kind = (int) r[0];
            float hw = kind == 0 ? 4.6f : (kind == 1 ? 3.3f : 3.8f);
            float lift = 0.07f + (ri & 3) * 0.006f;           // junction overlap without z-fighting
            ri++;
            int np = (r.length - 1) / 2;
            if (np < 2) continue;
            // resample the polyline at a fixed step
            float next = 0f, acc = 0f, vAlong = 0f, prevSx = 0f, prevSz = 0f;
            float[] prevC = null;
            boolean prevOk = false;
            int slice = 0;
            for (int k = 1; k < np; k++) {
                float ax = r[1 + (k - 1) * 2], az = r[2 + (k - 1) * 2];
                float bx = r[1 + k * 2], bz = r[2 + k * 2];
                float sx = bx - ax, sz = bz - az;
                float len = (float) Math.sqrt(sx * sx + sz * sz);
                if (len < 1e-3f) continue;
                float dx = sx / len, dz = sz / len;
                // tangent at the far end blends into the next segment (no kinks at polyline joints)
                float ndx = dx, ndz = dz;
                if (k + 1 < np) {
                    float nx2 = r[1 + (k + 1) * 2] - bx, nz2 = r[2 + (k + 1) * 2] - bz;
                    float l2 = (float) Math.sqrt(nx2 * nx2 + nz2 * nz2);
                    if (l2 > 1e-3f) { ndx = (dx + nx2 / l2) * 0.5f; ndz = (dz + nz2 / l2) * 0.5f; }
                }
                while (next <= acc + len) {
                    float s0 = next - acc, f = s0 / len;
                    float cx = ax + dx * s0, cz = az + dz * s0;
                    float tx = dx + (ndx - dx) * f * f, tz = dz + (ndz - dz) * f * f;
                    float tl = (float) Math.sqrt(tx * tx + tz * tz); tx /= tl; tz /= tl;
                    float rx = tz, rz = -tx;
                    float hc = t.height(cx, cz);
                    // v10.1: on a bridge the ribbon runs over the deck (one continuous road from bank to bank)
                    float deck = br != null ? br.deckY(cx, cz) : Float.NaN;
                    boolean onDeck = !Float.isNaN(deck);
                    boolean ok = onDeck || hc > 0.75f;
                    float[] sec = new float[15];
                    for (int q = 0; q < 5; q++) {
                        float o = OFF[q] * hw + (q == 0 ? -1.3f : (q == 4 ? 1.3f : 0f));
                        float x = cx + rx * o, z = cz + rz * o;
                        float y;
                        if (onDeck) {
                            y = deck + (q == 0 || q == 4 ? 0.03f : lift);
                            float te = t.height(x, z);             // bank end of the deck: never sink under the ground
                            if (te + 0.03f > y) y = te + (q == 0 || q == 4 ? 0.03f : lift);
                        } else {
                            y = t.height(x, z) + (q == 0 || q == 4 ? 0.03f : lift);
                            if (q > 0 && q < 4) y = Math.max(y, hc + lift - 0.05f);
                        }
                        sec[q * 3] = x; sec[q * 3 + 1] = y; sec[q * 3 + 2] = z;
                    }
                    if (prevOk && ok && prevC != null) {
                        float mx = (cx + prevSx) * 0.5f, mz = (cz + prevSz) * 0.5f;
                        int ccx = Math.max(0, Math.min(C - 1, (int) (mx / cs))), ccz = Math.max(0, Math.min(C - 1, (int) (mz / cs)));
                        int ci = ccz * C + ccx;
                        if (mbs[ci] == null) mbs[ci] = new MeshBuilder();
                        emit(mbs[ci], prevC, sec, vAlong - STEP / (hw * 2f), vAlong, kind, slice);
                    }
                    prevC = sec; prevOk = ok; prevSx = cx; prevSz = cz;
                    vAlong += STEP / (hw * 2f);
                    slice++;
                    next += STEP;
                }
                acc += len;
            }
        }
        MeshBuilder.Mesh[] out = new MeshBuilder.Mesh[C * C];
        for (int i = 0; i < out.length; i++) out[i] = (mbs[i] != null && mbs[i].getVertexCount() > 0) ? mbs[i].build() : null;
        return out;
    }

    private static void tri(MeshBuilder mb, float[] a, int ia, float[] b, int ib, float[] c, int ic,
                            float ua, float va, float ub, float vb, float uc, float vc, float cr, float cg, float cb) {
        float e1x = b[ib] - a[ia], e1z = b[ib + 2] - a[ia + 2], e2x = c[ic] - a[ia], e2z = c[ic + 2] - a[ia + 2];
        float ny = e1z * e2x - e1x * e2z;                  // y of e1 x e2
        mb.vert(a[ia], a[ia + 1], a[ia + 2], 0f, 1f, 0f, cr, cg, cb, ua, va);
        if (ny >= 0f) {
            mb.vert(b[ib], b[ib + 1], b[ib + 2], 0f, 1f, 0f, cr, cg, cb, ub, vb);
            mb.vert(c[ic], c[ic + 1], c[ic + 2], 0f, 1f, 0f, cr, cg, cb, uc, vc);
        } else {
            mb.vert(c[ic], c[ic + 1], c[ic + 2], 0f, 1f, 0f, cr, cg, cb, uc, vc);
            mb.vert(b[ib], b[ib + 1], b[ib + 2], 0f, 1f, 0f, cr, cg, cb, ub, vb);
        }
    }

    /** One 2.5 m slice: 4 strips (shoulder, asphalt L, asphalt R, shoulder) + painted lines. */
    private static void emit(MeshBuilder mb, float[] p, float[] c, float v0, float v1, int kind, int sliceIdx) {
        float[] us = {-0.12f, 0f, 0.5f, 1f, 1.12f};
        for (int q = 0; q < 4; q++) {
            boolean shoulder = q == 0 || q == 3;
            if (shoulder && kind >= 2) continue;            // town streets: asphalt only (keeps memory low)
            float cr = shoulder ? 0.62f : 0.80f, cg = shoulder ? 0.55f : 0.80f, cb = shoulder ? 0.45f : 0.82f;
            int i0 = q * 3, i1 = (q + 1) * 3;
            // CCW seen from above (+Y)
            tri(mb, p, i0, c, i0, c, i1, us[q], v0, us[q], v1, us[q + 1], v1, cr, cg, cb);
            tri(mb, p, i0, c, i1, p, i1, us[q], v0, us[q + 1], v1, us[q + 1], v0, cr, cg, cb);
        }
        // painted markings (thin raised strips): edge lines always, centre dashes on highways / state roads
        if (kind >= 2) return;
        line(mb, p, c, 1, 2, 0.30f, 0.12f, 0.95f, 0.95f, 0.92f);
        line(mb, p, c, 3, 2, 0.30f, 0.12f, 0.95f, 0.95f, 0.92f);
        if (kind <= 1 && (sliceIdx & 1) == 0) {
            float cr = kind == 0 ? 1.0f : 0.95f, cg = kind == 0 ? 0.82f : 0.95f, cb = kind == 0 ? 0.25f : 0.92f;
            line(mb, p, c, 2, 1, 0.0f, 0.075f, cr, cg, cb);
        }
    }

    /** Strip of half-width w, inset 'in' metres from section vertex q toward vertex qIn. */
    private static void line(MeshBuilder mb, float[] p, float[] c, int q, int qIn, float in, float w,
                             float cr, float cg, float cb) {
        float[] a = new float[6], b = new float[6];
        for (int s = 0; s < 2; s++) {
            float[] src = s == 0 ? p : c;
            float ex = src[qIn * 3] - src[q * 3], ez = src[qIn * 3 + 2] - src[q * 3 + 2];
            float el = (float) Math.sqrt(ex * ex + ez * ez);
            if (el < 1e-4f) { ex = 1f; ez = 0f; el = 1f; }
            ex /= el; ez /= el;
            float bx = src[q * 3] + ex * in, bz = src[q * 3 + 2] + ez * in, by = src[q * 3 + 1] + 0.012f;
            float[] dst = s == 0 ? a : b;
            dst[0] = bx - ex * w; dst[1] = by; dst[2] = bz - ez * w;
            dst[3] = bx + ex * w; dst[4] = by; dst[5] = bz + ez * w;
        }
        float k = 2.4f;
        tri(mb, a, 0, b, 0, b, 3, 0.5f, 0.5f, 0.5f, 0.5f, 0.5f, 0.5f, cr * k, cg * k, cb * k);
        tri(mb, a, 0, b, 3, a, 3, 0.5f, 0.5f, 0.5f, 0.5f, 0.5f, 0.5f, cr * k, cg * k, cb * k);
    }
}
