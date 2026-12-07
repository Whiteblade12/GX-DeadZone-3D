package com.godex.gxfps;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * v10.2: the one railway of the Bharat map - the VANDE BHARAT, Delhi - Jaipur - Kota - Ahmedabad - Mumbai.
 *
 * The alignment, its vertical profile, level crossings, overpasses (rail bridges over roads), elevated (viaduct)
 * samples and station platforms are baked by tools/bake/polish_terrain.py + tools/bake/rail_stations.py into
 * layout["rail"].  The train runs all the time on a deterministic timetable (function of the match clock, so every
 * LAN peer sees the same train): it accelerates, cruises, brakes and dwells at every station, then shuttles back
 * (push-pull: driving cars with a nose at both ends).  It cannot be boarded.  Anything it hits is knocked out.
 */
public final class Railway {
    public static final float STEP = 2f;
    public static final float SPEED = 21f, ACC = 1.15f;            // cruise m/s, accel / brake m/s^2
    public static final float NOSE_L = 20f, COACH_L = 18f, GAP = 0.7f;
    public static final int COACHES = 3;
    public static final float HALF_W = 1.68f, ROOF = 4.05f;
    public static final float DWELL = 9f, TERMINAL = 14f;
    static final float DECK_HW = 3.0f, PLAT_IN = 1.78f, PLAT_OUT = 5.9f, PLAT_H = 0.78f, RAMP = 5f;

    public String name = "VANDE BHARAT";
    public float[] x, y, z, s;
    public boolean[] elev;
    public float len;
    public final List<float[]> crossings = new ArrayList<float[]>();   // {x, z, y, s, dir}
    public final List<float[]> overpasses = new ArrayList<float[]>();  // {x, z}
    public final List<String> stName = new ArrayList<String>();
    public final List<float[]> stations = new ArrayList<float[]>();    // {s, p0, p1, side, x, z}
    // timetable
    private float[] stopC;          // successive stop positions of the train centre (forward then back)
    private float[] legT0, legT;    // start time and run time of every leg (dwell precedes the leg)
    private float period;
    public final float trainLen;

    // ---------------------------------------------------------------- live state (updated by update())
    public float centre, speed, dir = 1f;          // train centre (arc length), |speed|, direction of travel
    public boolean moving;
    public int atStation = -1;
    public final float[][] car = new float[COACHES + 2][];   // {x, y, z, yaw, pitch, halfLen, kind(0 nose fwd,1 coach,2 nose back)}

    private Railway() {
        trainLen = 2 * NOSE_L + COACHES * COACH_L + (COACHES + 1) * GAP;
        for (int i = 0; i < car.length; i++) car[i] = new float[7];
    }

    public static Railway load(JSONObject o) throws Exception {
        Railway r = new Railway();
        r.name = o.optString("name", "VANDE BHARAT");
        JSONArray p = o.getJSONArray("pts");
        int n = p.length();
        r.x = new float[n]; r.y = new float[n]; r.z = new float[n]; r.s = new float[n]; r.elev = new boolean[n];
        JSONArray ev = o.optJSONArray("elevated");
        for (int i = 0; i < n; i++) {
            JSONArray q = p.getJSONArray(i);
            r.x[i] = (float) q.getDouble(0); r.z[i] = (float) q.getDouble(1); r.y[i] = (float) q.getDouble(2);
            if (i > 0) r.s[i] = r.s[i - 1] + (float) Math.hypot(r.x[i] - r.x[i - 1], r.z[i] - r.z[i - 1]);
            r.elev[i] = ev != null && i < ev.length() && ev.optInt(i, 0) != 0;
        }
        r.len = r.s[n - 1];
        JSONArray cr = o.optJSONArray("crossings");
        if (cr != null) for (int i = 0; i < cr.length(); i++) {
            JSONObject c = cr.getJSONObject(i);
            r.crossings.add(new float[]{(float) c.getDouble("x"), (float) c.getDouble("z"), (float) c.getDouble("y"),
                    (float) c.getDouble("s"), (float) c.optDouble("dir", 0)});
        }
        JSONArray ov = o.optJSONArray("overpasses");
        if (ov != null) for (int i = 0; i < ov.length(); i++) {
            JSONObject c = ov.getJSONObject(i);
            r.overpasses.add(new float[]{(float) c.getDouble("x"), (float) c.getDouble("z")});
        }
        JSONArray st = o.optJSONArray("stations");
        if (st != null) for (int i = 0; i < st.length(); i++) {
            JSONObject c = st.getJSONObject(i);
            r.stName.add(c.optString("name", "STATION").toUpperCase());
            float s0 = (float) c.optDouble("s", 0);
            r.stations.add(new float[]{s0, (float) c.optDouble("p0", -1), (float) c.optDouble("p1", -1), (float) c.optDouble("side", 1),
                    (float) c.optDouble("x", 0), (float) c.optDouble("z", 0)});
        }
        r.buildTimetable();
        r.index();
        r.update(37f);
        return r;
    }

    // ================================================================ geometry helpers
    /** Point on the centre line at arc length sv: out = {x, y, z, tx, tz}. */
    public void at(float sv, float[] out) {
        int n = s.length;
        if (sv <= 0f) sv = 0f; if (sv >= len) sv = len;
        int lo = 0, hi = n - 1;
        while (hi - lo > 1) { int m = (lo + hi) >>> 1; if (s[m] <= sv) lo = m; else hi = m; }
        float seg = Math.max(1e-4f, s[hi] - s[lo]), f = (sv - s[lo]) / seg;
        out[0] = x[lo] + (x[hi] - x[lo]) * f; out[1] = y[lo] + (y[hi] - y[lo]) * f; out[2] = z[lo] + (z[hi] - z[lo]) * f;
        float tx = x[hi] - x[lo], tz = z[hi] - z[lo], l = (float) Math.sqrt(tx * tx + tz * tz);
        out[3] = l > 1e-5f ? tx / l : 0f; out[4] = l > 1e-5f ? tz / l : 1f;
    }

    // broadphase over segments (16 m cells)
    private static final float GC = 16f;
    private int gx0, gz0, gw, gh;
    private int[][] grid;

    private void index() {
        float mnx = 1e9f, mnz = 1e9f, mxx = -1e9f, mxz = -1e9f;
        for (int i = 0; i < x.length; i++) { mnx = Math.min(mnx, x[i]); mxx = Math.max(mxx, x[i]); mnz = Math.min(mnz, z[i]); mxz = Math.max(mxz, z[i]); }
        gx0 = (int) Math.floor((mnx - 12f) / GC); gz0 = (int) Math.floor((mnz - 12f) / GC);
        gw = (int) Math.ceil((mxx + 12f) / GC) - gx0 + 1; gh = (int) Math.ceil((mxz + 12f) / GC) - gz0 + 1;
        List<List<Integer>> tmp = new ArrayList<List<Integer>>();
        for (int i = 0; i < gw * gh; i++) tmp.add(null);
        float pad = 8f;
        for (int i = 0; i + 1 < x.length; i++) {
            int a0 = (int) Math.floor((Math.min(x[i], x[i + 1]) - pad) / GC) - gx0, a1 = (int) Math.floor((Math.max(x[i], x[i + 1]) + pad) / GC) - gx0;
            int b0 = (int) Math.floor((Math.min(z[i], z[i + 1]) - pad) / GC) - gz0, b1 = (int) Math.floor((Math.max(z[i], z[i + 1]) + pad) / GC) - gz0;
            for (int b = Math.max(0, b0); b <= Math.min(gh - 1, b1); b++) for (int a = Math.max(0, a0); a <= Math.min(gw - 1, a1); a++) {
                List<Integer> c = tmp.get(b * gw + a);
                if (c == null) { c = new ArrayList<Integer>(); tmp.set(b * gw + a, c); }
                c.add(i);
            }
        }
        grid = new int[gw * gh][];
        for (int i = 0; i < grid.length; i++) {
            List<Integer> c = tmp.get(i);
            if (c == null) continue;
            grid[i] = new int[c.size()];
            for (int k = 0; k < c.size(); k++) grid[i][k] = c.get(k);
        }
    }

    /** Nearest centre-line point within 8 m: out = {s, lateral (+ = left of increasing s), y, segIndex}; false if none. */
    public boolean nearest(float px, float pz, float[] out) {
        if (grid == null) return false;
        int a = (int) Math.floor(px / GC) - gx0, b = (int) Math.floor(pz / GC) - gz0;
        if (a < 0 || b < 0 || a >= gw || b >= gh || grid[b * gw + a] == null) return false;
        float best = 1e9f;
        for (int i : grid[b * gw + a]) {
            float ax = x[i], az = z[i], dx = x[i + 1] - ax, dz = z[i + 1] - az;
            float l2 = dx * dx + dz * dz;
            if (l2 < 1e-6f) continue;
            float t = ((px - ax) * dx + (pz - az) * dz) / l2;
            t = Math.max(0f, Math.min(1f, t));
            float qx = ax + dx * t - px, qz = az + dz * t - pz, d2 = qx * qx + qz * qz;
            if (d2 < best) {
                best = d2;
                float l = (float) Math.sqrt(l2);
                out[0] = s[i] + t * l;
                out[1] = ((px - ax) * -dz + (pz - az) * dx) / l;   // left of (dx,dz) is (-dz, dx)
                out[2] = y[i] + (y[i + 1] - y[i]) * t;
                out[3] = i;
            }
        }
        return best < 64f;
    }

    // ================================================================ timetable
    private float clampC(float c) { return Math.max(trainLen * 0.5f + 1f, Math.min(len - trainLen * 0.5f - 1f, c)); }

    private static float runTime(float d) {
        float dAcc = SPEED * SPEED / ACC;                 // accelerate + brake distance
        return d >= dAcc ? d / SPEED + SPEED / ACC : 2f * (float) Math.sqrt(d / ACC);
    }

    private static float runPos(float d, float t) {        // distance covered after t on a leg of length d
        float dAcc = SPEED * SPEED / ACC;
        if (d >= dAcc) {
            float ta = SPEED / ACC, tc = (d - dAcc) / SPEED;
            if (t < ta) return 0.5f * ACC * t * t;
            if (t < ta + tc) return 0.5f * SPEED * ta + SPEED * (t - ta);
            float tb = Math.min(ta, t - ta - tc);
            return 0.5f * SPEED * ta + SPEED * tc + SPEED * tb - 0.5f * ACC * tb * tb;
        }
        float th = (float) Math.sqrt(d / ACC);
        if (t < th) return 0.5f * ACC * t * t;
        float tb = Math.min(th, t - th);
        return d * 0.5f + ACC * th * tb - 0.5f * ACC * tb * tb;
    }

    private static float runSpeed(float d, float t) {
        float dAcc = SPEED * SPEED / ACC;
        if (d >= dAcc) {
            float ta = SPEED / ACC, tc = (d - dAcc) / SPEED;
            if (t < ta) return ACC * t;
            if (t < ta + tc) return SPEED;
            return Math.max(0f, SPEED - ACC * (t - ta - tc));
        }
        float th = (float) Math.sqrt(d / ACC);
        return t < th ? ACC * t : Math.max(0f, ACC * (2 * th - t));
    }

    private void buildTimetable() {
        List<Float> fw = new ArrayList<Float>();
        for (float[] st : stations) {
            float c = st[1] >= 0f ? (st[1] + st[2]) * 0.5f : st[0];
            c = clampC(c);
            if (fw.isEmpty() || Math.abs(c - fw.get(fw.size() - 1)) > 25f) fw.add(c);
        }
        if (fw.size() < 2) { fw.clear(); fw.add(clampC(0f)); fw.add(clampC(len)); }
        java.util.Collections.sort(fw);
        int m = fw.size();
        // stops: f0 f1 .. f(m-1) f(m-2) .. f1  (cycle)
        int ns = 2 * m - 2;
        stopC = new float[ns + 1];
        for (int i = 0; i < m; i++) stopC[i] = fw.get(i);
        for (int i = 1; i < m - 1; i++) stopC[m - 1 + i] = fw.get(m - 1 - i);
        stopC[ns] = fw.get(0);
        legT0 = new float[ns]; legT = new float[ns];
        float t = 0f;
        for (int k = 0; k < ns; k++) {
            boolean terminal = k == 0 || k == m - 1;
            t += terminal ? TERMINAL : DWELL;           // dwell at stop k before leaving
            legT0[k] = t;
            legT[k] = runTime(Math.abs(stopC[k + 1] - stopC[k]));
            t += legT[k];
        }
        period = t;
    }

    private final float[] tmp = new float[5], tmpB = new float[5];

    /** Advance to absolute time `time` (seconds) and refresh the car poses. */
    public void update(float time) {
        float t = time % period;
        if (t < 0f) t += period;
        int ns = legT.length;
        // the leg whose [dwell start, leg end] contains t (dwell at stop k precedes leg k)
        int k = ns - 1;
        for (int i = 0; i < ns; i++) if (t < legT0[i] + legT[i]) { k = i; break; }
        float a = stopC[k], b = stopC[k + 1], d = Math.abs(b - a);
        float sgn = b >= a ? 1f : -1f;
        dir = sgn;
        if (t < legT0[k]) {                         // dwelling at stop k
            centre = a; speed = 0f; moving = false;
            atStation = stationOf(a);
        } else {
            float tt = t - legT0[k];
            centre = a + sgn * runPos(d, tt); speed = runSpeed(d, tt); moving = speed > 0.3f;
            atStation = -1;
        }
        // cars: lead nose (faces dir), coaches, rear nose (faces -dir)
        float off = trainLen * 0.5f;
        for (int i = 0; i < car.length; i++) {
            boolean nose = i == 0 || i == car.length - 1;
            float L = nose ? NOSE_L : COACH_L;
            float cs = centre + dir * (off - L * 0.5f);
            off -= L + GAP;
            float hb = L * 0.5f - 3.1f;
            at(cs + dir * hb, tmp); at(cs - dir * hb, tmpB);
            float[] c = car[i];
            c[0] = (tmp[0] + tmpB[0]) * 0.5f; c[1] = (tmp[1] + tmpB[1]) * 0.5f; c[2] = (tmp[2] + tmpB[2]) * 0.5f;
            float fx = tmp[0] - tmpB[0], fz = tmp[2] - tmpB[2], fl = (float) Math.sqrt(fx * fx + fz * fz);
            float yawF = (float) Math.atan2(fx, fz);
            c[4] = (float) Math.atan2(tmp[1] - tmpB[1], Math.max(0.1f, fl));
            c[5] = L * 0.5f;
            if (i == 0) { c[3] = yawF; c[6] = 0f; }
            else if (i == car.length - 1) { c[3] = yawF + (float) Math.PI; c[4] = -c[4]; c[6] = 2f; }
            else {                                      // coaches always face +s (pantograph stays put)
                c[3] = dir > 0f ? yawF : yawF + (float) Math.PI; if (dir < 0f) c[4] = -c[4]; c[6] = 1f;
            }
        }
    }

    private int stationOf(float c) {
        for (int i = 0; i < stations.size(); i++) {
            float[] st = stations.get(i);
            float sc = st[1] >= 0f ? (st[1] + st[2]) * 0.5f : st[0];
            if (Math.abs(clampC(sc) - c) < 2f) return i;
        }
        return -1;
    }

    public String stationName(int i) { return i >= 0 && i < stName.size() ? stName.get(i) : ""; }

    /** Index of the next station the train is heading to (for HUD), or -1. */
    public int nextStation() {
        int best = -1; float bd = 1e9f;
        for (int i = 0; i < stations.size(); i++) {
            float[] st = stations.get(i);
            float sc = clampC(st[1] >= 0f ? (st[1] + st[2]) * 0.5f : st[0]);
            float d = (sc - centre) * dir;
            if (d > 1f && d < bd) { bd = d; best = i; }
        }
        return best;
    }

    // ================================================================ physics
    /** Car index whose body (expanded by r) contains the point/cylinder, or -1. */
    public int carHit(float px, float py, float pz, float r, float h) {
        float dx0 = px - car[car.length / 2][0], dz0 = pz - car[car.length / 2][2];
        float reach = trainLen * 0.5f + 6f;
        if (dx0 * dx0 + dz0 * dz0 > reach * reach) return -1;
        for (int i = 0; i < car.length; i++) {
            float[] c = car[i];
            float dx = px - c[0], dz = pz - c[2];
            float sy = (float) Math.sin(c[3]), cy = (float) Math.cos(c[3]);
            float along = dx * sy + dz * cy, lat = dx * cy - dz * sy;
            if (Math.abs(along) > c[5] + r + 0.2f || Math.abs(lat) > HALF_W + r) continue;
            float baseY = c[1] + along * (float) Math.tan(c[4]);
            if (py + h < baseY + 0.25f || py > baseY + ROOF) continue;
            return i;
        }
        return -1;
    }

    private final float[] nq = new float[4];

    /** Walkable surface of the railway (viaduct deck, station platforms) under a body at curY, or NaN. */
    public float supportY(float px, float pz, float curY, float stepUp) {
        if (!nearest(px, pz, nq)) return Float.NaN;
        float sv = nq[0], lat = nq[1], ry = nq[2];
        float best = Float.NaN;
        int i = (int) nq[3];
        if ((elev[i] || elev[Math.min(i + 1, elev.length - 1)]) && Math.abs(lat) < DECK_HW) best = ry - 0.28f;
        for (float[] st : stations) {
            if (st[1] < 0f || sv < st[1] || sv > st[2]) continue;
            float l = lat * st[3];
            if (l < PLAT_IN || l > PLAT_OUT) continue;
            float e = Math.min(sv - st[1], st[2] - sv);
            float top = ry + PLAT_H - (e < RAMP ? (PLAT_H + 0.45f) * (1f - e / RAMP) : 0f);
            if (Float.isNaN(best) || top > best) best = top;
        }
        if (Float.isNaN(best) || curY < best - stepUp) return Float.NaN;
        return best;
    }

    /** Solid parts for walkers: platform side walls (higher than a step) and the stopped train. */
    public boolean solidHit(float px, float py, float pz, float r, float h) {
        if (!moving && carHit(px, py, pz, r, h) >= 0) return true;
        if (!nearest(px, pz, nq)) return false;
        float sv = nq[0], lat = nq[1], ry = nq[2];
        for (float[] st : stations) {
            if (st[1] < 0f || sv < st[1] - r || sv > st[2] + r) continue;
            float l = lat * st[3];
            if (l < PLAT_IN - r || l > PLAT_OUT + r) continue;
            float e = Math.min(sv - st[1], st[2] - sv);
            float top = ry + PLAT_H - (e < RAMP ? (PLAT_H + 0.45f) * (1f - Math.max(0f, e) / RAMP) : 0f);
            if (top - py > 0.45f && py < top - 0.05f && (l < PLAT_IN + 0.35f || l > PLAT_OUT - 0.35f)) return true;
        }
        return false;
    }

    /** Barrier state at crossing i: 0 = raised .. 1 = lowered (train within ~150 m). */
    public float barrier(int i) {
        float[] c = crossings.get(i);
        float head = centre + dir * trainLen * 0.5f, tail = centre - dir * trainLen * 0.5f;
        float ahead = (c[3] - head) * dir, behind = (tail - c[3]) * dir;
        if (ahead > -trainLen - 2f && ahead < 150f && behind < 6f) {
            float k = ahead > 110f ? (150f - ahead) / 40f : 1f;
            return Math.max(0f, Math.min(1f, k));
        }
        if (behind >= 6f && behind < 30f) return Math.max(0f, 1f - (behind - 6f) / 24f);
        return 0f;
    }

    // ================================================================ meshes
    private static final float CR = 0.78f, CG = 0.77f, CB = 0.74f;   // concrete
    private static final float BR = 0.40f, BG = 0.37f, BB = 0.34f;   // ballast
    private static final float SR = 0.50f, SG = 0.50f, SB = 0.52f;   // rail steel (head polished below)

    public MeshBuilder.Mesh[] buildMeshes(Terrain t) {
        int C = t.chunks; float cs = t.chunkSize;
        MeshBuilder[] mbs = new MeshBuilder[C * C];
        int n = x.length;
        float sinceSleeper = 0f, sincePier = 9f, sinceMast = 15f;
        int mastSide = 1;
        for (int i = 0; i + 1 < n; i++) {
            float ax = x[i], az = z[i], bx = x[i + 1], bz = z[i + 1];
            float dx = bx - ax, dz = bz - az, l = (float) Math.sqrt(dx * dx + dz * dz);
            if (l < 1e-3f) continue;
            float ux = dx / l, uz = dz / l;
            float[] na = side(i), nb = side(i + 1);
            MeshBuilder mb = mb(mbs, C, cs, (ax + bx) * 0.5f, (az + bz) * 0.5f);
            float ya = y[i], yb = y[i + 1];
            boolean up = elev[i] || elev[i + 1];
            float u0 = s[i] / 4f, u1 = s[i + 1] / 4f;
            if (up) {
                // box-girder deck: top at rail - 0.28, 1.7 m deep, tapered soffit, parapets
                float top = -0.28f, bot = -1.95f, hw = DECK_HW, hb = 1.9f;
                quadStrip(mb, ax, az, bx, bz, na, nb, ya + top, yb + top, hw, -hw, 0f, 1f, 0f, BR, BG, BB, u0, u1);
                quadStrip(mb, ax, az, bx, bz, na, nb, ya + bot, yb + bot, -hb, hb, 0f, -1f, 0f, CR * 0.55f, CG * 0.55f, CB * 0.55f, u0, u1);
                for (int sd = -1; sd <= 1; sd += 2) {
                    float wa = hw * sd, wb = hb * sd;
                    // sloped web from deck edge to soffit
                    vquad(mb, ax + na[0] * wa, az + na[1] * wa, bx + nb[0] * wa, bz + nb[1] * wa, ya + top, yb + top,
                            ax + na[0] * wb, az + na[1] * wb, bx + nb[0] * wb, bz + nb[1] * wb, ya + bot, yb + bot, na[0] * sd, na[1] * sd, 0.85f, u0, u1, sd > 0);
                    // parapet 0.9 m, 0.22 thick
                    float o0 = hw * sd, o1 = (hw - 0.22f) * sd, ph = 0.95f;
                    vquad(mb, ax + na[0] * o0, az + na[1] * o0, bx + nb[0] * o0, bz + nb[1] * o0, ya + top + ph, yb + top + ph,
                            ax + na[0] * o0, az + na[1] * o0, bx + nb[0] * o0, bz + nb[1] * o0, ya + top, yb + top, na[0] * sd, na[1] * sd, 0.95f, u0, u1, sd > 0);
                    vquad(mb, ax + na[0] * o1, az + na[1] * o1, bx + nb[0] * o1, bz + nb[1] * o1, ya + top + ph, yb + top + ph,
                            ax + na[0] * o1, az + na[1] * o1, bx + nb[0] * o1, bz + nb[1] * o1, ya + top, yb + top, -na[0] * sd, -na[1] * sd, 0.9f, u0, u1, sd < 0);
                    quadStrip(mb, ax, az, bx, bz, na, nb, ya + top + ph, yb + top + ph, sd > 0 ? o0 : o1, sd > 0 ? o1 : o0, 0f, 1f, 0f, CR, CG, CB, u0, u1);
                }
                // piers (hammerhead) where the deck stands clear, never on a road
                sincePier += l;
                float mx = (ax + bx) * 0.5f, mz = (az + bz) * 0.5f, my = (ya + yb) * 0.5f;
                float g = t.height(mx, mz);
                if (sincePier >= 17f && my + bot - g > 1.2f && !nearOverpass(mx, mz, 8f) && !nearCrossing(mx, mz, 9f)) {
                    sincePier = 0f;
                    float capY = my + bot;
                    box(mb, mx, capY - 0.9f, mz, 0.7f, 0.9f, ux, uz, 2.4f, CR * 0.8f, CG * 0.8f, CB * 0.8f);
                    column(mb, mx, Math.min(g, t.height(mx + na[0] * 1.2f, mz + na[1] * 1.2f)) - 1.5f, mz, capY - 0.9f, 0.85f);
                }
            } else {
                // ballast shoulder (trapezoid) on the bed
                float top = -0.27f, toe = -0.62f, hwT = 1.75f, hwB = 2.75f;
                quadStrip(mb, ax, az, bx, bz, na, nb, ya + top, yb + top, hwT, -hwT, 0f, 1f, 0f, BR, BG, BB, u0, u1);
                for (int sd = -1; sd <= 1; sd += 2) {
                    float wa = hwT * sd, wb = hwB * sd;
                    vquad(mb, ax + na[0] * wa, az + na[1] * wa, bx + nb[0] * wa, bz + nb[1] * wa, ya + top, yb + top,
                            ax + na[0] * wb, az + na[1] * wb, bx + nb[0] * wb, bz + nb[1] * wb, ya + toe, yb + toe, na[0] * sd * 0.5f, na[1] * sd * 0.5f, 0.8f, u0, u1, sd > 0);
                }
            }
            // sleepers every 0.72 m (prestressed concrete)
            sinceSleeper += l;
            while (sinceSleeper >= 0.72f) {
                sinceSleeper -= 0.72f;
                float f = 1f - sinceSleeper / l;
                float sx = ax + dx * f, sz = az + dz * f, sy = ya + (yb - ya) * f;
                box(mb, sx, sy - 0.30f, sz, 0.13f, 0.16f, ux, uz, 1.32f, 0.62f, 0.61f, 0.58f);
            }
            // two rails (gauge 1.676 m): head + foot
            for (int sd = -1; sd <= 1; sd += 2) {
                float o = 0.838f * sd;
                float rax = ax + na[0] * o, raz = az + na[1] * o, rbx = bx + nb[0] * o, rbz = bz + nb[1] * o;
                rail(mb, rax, ya - 0.04f, raz, rbx, yb - 0.04f, rbz, 0.036f, 0.04f, SR * 1.25f, SG * 1.25f, SB * 1.25f);
                rail(mb, rax, ya - 0.12f, raz, rbx, yb - 0.12f, rbz, 0.012f, 0.05f, SR * 0.6f, SG * 0.55f, SB * 0.5f);
                rail(mb, rax, ya - 0.155f, raz, rbx, yb - 0.155f, rbz, 0.065f, 0.012f, SR * 0.55f, SG * 0.5f, SB * 0.45f);
            }
            // overhead line: masts every ~30 m (alternating side), cantilever, catenary + contact wire
            sinceMast += l;
            if (sinceMast >= 30f && !nearCrossing(ax, az, 7f) && !nearOverpass(ax, az, 6f)) {
                sinceMast = 0f; mastSide = -mastSide;
                float off = (up ? DECK_HW - 0.35f : 3.3f) * mastSide;
                float mxp = ax + na[0] * off, mzp = az + na[1] * off;
                float base = up ? ya - 0.28f : Math.min(ya - 0.5f, t.height(mxp, mzp)) - 0.3f;
                box(mb, mxp, base, mzp, 0.13f, ya + 7.0f - base, ux, uz, 0.13f, 0.36f, 0.38f, 0.40f);
                // cantilever arm over the track + dropper
                rail(mb, mxp, ya + 6.6f, mzp, ax, ya + 6.4f, az, 0.04f, 0.04f, 0.36f, 0.38f, 0.40f);
                rail(mb, ax, ya + 5.25f, az, ax, ya + 6.4f, az + 0.001f, 0.015f, 0.6f, 0.30f, 0.30f, 0.30f);
                box(mb, mxp, ya + 6.9f, mzp, 0.2f, 0.18f, ux, uz, 0.2f, 0.75f, 0.45f, 0.20f);   // insulator cap
            }
            rail(mb, ax, ya + 5.25f, az, bx, yb + 5.25f, bz, 0.012f, 0.012f, 0.22f, 0.20f, 0.18f);      // contact wire
            rail(mb, ax, ya + 6.35f, az, bx, yb + 6.35f, bz, 0.01f, 0.01f, 0.22f, 0.20f, 0.18f);        // catenary
        }
        // level crossings: posts with warning lights and cross-bucks (the boom arms are animated by the renderer)
        for (float[] c : crossings) {
            float rdx = (float) Math.sin(c[4]), rdz = (float) Math.cos(c[4]);
            float tx = -rdz, tz = rdx;
            for (int sd = -1; sd <= 1; sd += 2) {
                float px = c[0] + rdx * 4.6f * sd + tx * 4.4f * sd, pz = c[1] + rdz * 4.6f * sd + tz * 4.4f * sd;
                float g = t.height(px, pz);
                MeshBuilder mb = mb(mbs, C, cs, px, pz);
                box(mb, px, g, pz, 0.09f, 3.1f, rdx, rdz, 0.09f, 0.92f, 0.92f, 0.90f);
                for (int k = 0; k < 4; k++) box(mb, px, g + 0.4f + k * 0.7f, pz, 0.095f, 0.32f, rdx, rdz, 0.095f, 0.85f, 0.10f, 0.08f);
                box(mb, px, g + 3.1f, pz, 0.05f, 0.12f, tx, tz, 0.6f, 0.95f, 0.95f, 0.95f);
                box(mb, px, g + 0.0f, pz, 0.32f, 1.0f, rdx, rdz, 0.32f, 0.20f, 0.20f, 0.22f);   // barrier pedestal
            }
        }
        // station platforms with ramps, canopy columns and roof, name boards
        float[] p = new float[5];
        for (int si = 0; si < stations.size(); si++) {
            float[] st = stations.get(si);
            if (st[1] < 0f) continue;
            float side = st[3];
            float sinceCol = 3f;
            for (float sv = st[1]; sv < st[2] - 0.01f; sv += STEP) {
                float sv2 = Math.min(st[2], sv + STEP);
                at(sv, p); float ax = p[0], ay = p[1], az = p[2];
                tangentAt(sv, tq); float nax = -tq[1] * side, naz = tq[0] * side;
                at(sv2, p); float bx = p[0], by = p[1], bz = p[2];
                tangentAt(sv2, tq); float nbx = -tq[1] * side, nbz = tq[0] * side;
                float ea = Math.min(sv - st[1], st[2] - sv), eb = Math.min(sv2 - st[1], st[2] - sv2);
                float ta = ay + PLAT_H - (ea < RAMP ? (PLAT_H + 0.45f) * (1f - ea / RAMP) : 0f);
                float tb = by + PLAT_H - (eb < RAMP ? (PLAT_H + 0.45f) * (1f - eb / RAMP) : 0f);
                MeshBuilder mb = mb(mbs, C, cs, (ax + bx) * 0.5f, (az + bz) * 0.5f);
                float[] na2 = {nax, naz}, nb2 = {nbx, nbz};
                // top surface (light concrete) with a yellow safety line at the edge
                quadStrip2(mb, ax, az, bx, bz, na2, nb2, ta, tb, PLAT_OUT, PLAT_IN + 0.55f, 0.80f, 0.78f, 0.72f, sv / 4f, sv2 / 4f);
                quadStrip2(mb, ax, az, bx, bz, na2, nb2, ta + 0.005f, tb + 0.005f, PLAT_IN + 0.55f, PLAT_IN + 0.3f, 0.95f, 0.78f, 0.10f, sv / 4f, sv2 / 4f);
                quadStrip2(mb, ax, az, bx, bz, na2, nb2, ta, tb, PLAT_IN + 0.3f, PLAT_IN, 0.70f, 0.68f, 0.64f, sv / 4f, sv2 / 4f);
                // faces: track-side wall and outer wall down to the ground (or a slab edge on viaducts)
                float ga = Math.min(ay - 0.4f, t.height(ax + nax * PLAT_OUT, az + naz * PLAT_OUT)), gb = Math.min(by - 0.4f, t.height(bx + nbx * PLAT_OUT, bz + nbz * PLAT_OUT));
                int ia = idx(sv), ib = idx(sv2);
                boolean upA = elev[ia], upB = elev[ib];
                float da = upA ? ta - 1.2f : ga - 0.3f, db = upB ? tb - 1.2f : gb - 0.3f;
                float ia0 = ay - 0.3f, ib0 = by - 0.3f;
                vquad(mb, ax + nax * PLAT_IN, az + naz * PLAT_IN, bx + nbx * PLAT_IN, bz + nbz * PLAT_IN, ta, tb,
                        ax + nax * PLAT_IN, az + naz * PLAT_IN, bx + nbx * PLAT_IN, bz + nbz * PLAT_IN, Math.min(ia0, ta), Math.min(ib0, tb), -nax, -naz, 0.7f, sv / 4f, sv2 / 4f, side < 0);
                vquad(mb, ax + nax * PLAT_OUT, az + naz * PLAT_OUT, bx + nbx * PLAT_OUT, bz + nbz * PLAT_OUT, ta, tb,
                        ax + nax * PLAT_OUT, az + naz * PLAT_OUT, bx + nbx * PLAT_OUT, bz + nbz * PLAT_OUT, da, db, nax, naz, 0.85f, sv / 4f, sv2 / 4f, side > 0);
                if (upA || upB) quadStrip2(mb, ax, az, bx, bz, na2, nb2, da, db, PLAT_IN, PLAT_OUT, CR * 0.5f, CG * 0.5f, CB * 0.5f, sv / 4f, sv2 / 4f);
                // canopy: columns every 7 m on the platform centre line, roof slab 3.6 m above
                sinceCol += STEP;
                float mid = (PLAT_IN + PLAT_OUT) * 0.5f + 0.4f;
                if (ea > RAMP && eb > RAMP) {
                    float roofA = ta + 3.7f, roofB = tb + 3.7f;
                    quadStrip2(mb, ax, az, bx, bz, na2, nb2, roofA, roofB, PLAT_IN + 0.25f, PLAT_OUT + 0.5f, 0.15f, 0.36f, 0.62f, sv / 4f, sv2 / 4f);
                    quadStrip2Down(mb, ax, az, bx, bz, na2, nb2, roofA - 0.12f, roofB - 0.12f, PLAT_OUT + 0.5f, PLAT_IN + 0.25f, 0.85f, 0.85f, 0.82f, sv / 4f, sv2 / 4f);
                    if (sinceCol >= 7f) {
                        sinceCol = 0f;
                        float cx = ax + nax * mid, cz = az + naz * mid;
                        column(mb, cx, ta, cz, roofA - 0.12f, 0.16f);
                    }
                }
            }
            // name boards at both platform ends (station colour band)
            for (int e = 0; e < 2; e++) {
                float sv = e == 0 ? st[1] + RAMP + 1.5f : st[2] - RAMP - 1.5f;
                at(sv, p);
                float bx = p[0] - p[4] * side * (PLAT_OUT - 0.6f), bz = p[2] + p[3] * side * (PLAT_OUT - 0.6f), by = p[1] + PLAT_H;
                MeshBuilder mb = mb(mbs, C, cs, bx, bz);
                box(mb, bx + p[3] * 1.1f, by, bz + p[4] * 1.1f, 0.06f, 2.0f, p[3], p[4], 0.06f, 0.3f, 0.3f, 0.32f);
                box(mb, bx - p[3] * 1.1f, by, bz - p[4] * 1.1f, 0.06f, 2.0f, p[3], p[4], 0.06f, 0.3f, 0.3f, 0.32f);
                box(mb, bx, by + 2.0f, bz, 1.4f, 0.75f, p[3], p[4], 0.06f, 0.98f, 0.82f, 0.10f);
            }
        }
        MeshBuilder.Mesh[] out = new MeshBuilder.Mesh[C * C];
        for (int i = 0; i < out.length; i++) out[i] = (mbs[i] != null && mbs[i].getVertexCount() > 0) ? mbs[i].build() : null;
        return out;
    }

    private final float[] tq = new float[2], tA = new float[5], tB = new float[5];

    /** Smooth unit tangent (central difference over +-1.5 m): shared by neighbouring quads -> no saw-tooth edges. */
    private void tangentAt(float sv, float[] out) {
        at(sv - 1.5f, tA); at(sv + 1.5f, tB);
        float dx = tB[0] - tA[0], dz = tB[2] - tA[2], l = (float) Math.sqrt(dx * dx + dz * dz);
        if (l < 1e-4f) { out[0] = 0f; out[1] = 1f; return; }
        out[0] = dx / l; out[1] = dz / l;
    }

    private int idx(float sv) {
        int lo = 0, hi = s.length - 1;
        while (hi - lo > 1) { int m = (lo + hi) >>> 1; if (s[m] <= sv) lo = m; else hi = m; }
        return lo;
    }

    private boolean nearOverpass(float px, float pz, float r) {
        for (float[] o : overpasses) if ((o[0] - px) * (o[0] - px) + (o[1] - pz) * (o[1] - pz) < r * r) return true;
        return false;
    }

    private boolean nearCrossing(float px, float pz, float r) {
        for (float[] o : crossings) if ((o[0] - px) * (o[0] - px) + (o[1] - pz) * (o[1] - pz) < r * r) return true;
        return false;
    }

    private static MeshBuilder mb(MeshBuilder[] mbs, int C, float cs, float px, float pz) {
        int cx = Math.max(0, Math.min(C - 1, (int) (px / cs))), cz = Math.max(0, Math.min(C - 1, (int) (pz / cs)));
        int c = cz * C + cx;
        if (mbs[c] == null) mbs[c] = new MeshBuilder();
        return mbs[c];
    }

    /** Left-pointing mitred unit normal at vertex k. */
    private float[] side(int k) {
        int n = x.length;
        float tx = 0f, tz = 0f;
        if (k > 0) { float dx = x[k] - x[k - 1], dz = z[k] - z[k - 1], l = (float) Math.sqrt(dx * dx + dz * dz); if (l > 1e-4f) { tx += dx / l; tz += dz / l; } }
        if (k + 1 < n) { float dx = x[k + 1] - x[k], dz = z[k + 1] - z[k], l = (float) Math.sqrt(dx * dx + dz * dz); if (l > 1e-4f) { tx += dx / l; tz += dz / l; } }
        float l = (float) Math.sqrt(tx * tx + tz * tz);
        if (l < 1e-4f) return new float[]{1f, 0f};
        return new float[]{-tz / l, tx / l};
    }

    /** Horizontal strip between lateral offsets wa (left edge) and wb at heights ya/yb (facing up or down by ny). */
    private static void quadStrip(MeshBuilder mb, float ax, float az, float bx, float bz, float[] na, float[] nb, float ya, float yb,
                                  float wa, float wb, float nx, float ny, float nz, float r, float g, float bl, float u0, float u1) {
        float p0x = ax + na[0] * wa, p0z = az + na[1] * wa, p1x = bx + nb[0] * wa, p1z = bz + nb[1] * wa;
        float p2x = bx + nb[0] * wb, p2z = bz + nb[1] * wb, p3x = ax + na[0] * wb, p3z = az + na[1] * wb;
        mb.quad(p0x, ya, p0z, 0f, u0, p1x, yb, p1z, 0f, u1, p2x, yb, p2z, 0.5f, u1, p3x, ya, p3z, 0.5f, u0, nx, ny, nz, r, g, bl);
    }

    private static void quadStrip2(MeshBuilder mb, float ax, float az, float bx, float bz, float[] na, float[] nb, float ya, float yb,
                                   float wa, float wb, float r, float g, float bl, float u0, float u1) {
        // winding follows the side: for a strip on the right (normals pointing right) the order flips
        float p0x = ax + na[0] * wa, p0z = az + na[1] * wa, p1x = bx + nb[0] * wa, p1z = bz + nb[1] * wa;
        float p2x = bx + nb[0] * wb, p2z = bz + nb[1] * wb, p3x = ax + na[0] * wb, p3z = az + na[1] * wb;
        float cx = (p1x - p0x) * (p3z - p0z) - (p1z - p0z) * (p3x - p0x);
        if (cx < 0f) mb.quad(p0x, ya, p0z, 0f, u0, p1x, yb, p1z, 0f, u1, p2x, yb, p2z, 0.5f, u1, p3x, ya, p3z, 0.5f, u0, 0f, 1f, 0f, r, g, bl);
        else mb.quad(p3x, ya, p3z, 0.5f, u0, p2x, yb, p2z, 0.5f, u1, p1x, yb, p1z, 0f, u1, p0x, ya, p0z, 0f, u0, 0f, 1f, 0f, r, g, bl);
    }

    private static void quadStrip2Down(MeshBuilder mb, float ax, float az, float bx, float bz, float[] na, float[] nb, float ya, float yb,
                                       float wa, float wb, float r, float g, float bl, float u0, float u1) {
        float p0x = ax + na[0] * wa, p0z = az + na[1] * wa, p1x = bx + nb[0] * wa, p1z = bz + nb[1] * wa;
        float p2x = bx + nb[0] * wb, p2z = bz + nb[1] * wb, p3x = ax + na[0] * wb, p3z = az + na[1] * wb;
        float cx = (p1x - p0x) * (p3z - p0z) - (p1z - p0z) * (p3x - p0x);
        if (cx > 0f) mb.quad(p0x, ya, p0z, 0f, u0, p1x, yb, p1z, 0f, u1, p2x, yb, p2z, 0.5f, u1, p3x, ya, p3z, 0.5f, u0, 0f, -1f, 0f, r, g, bl);
        else mb.quad(p3x, ya, p3z, 0.5f, u0, p2x, yb, p2z, 0.5f, u1, p1x, yb, p1z, 0f, u1, p0x, ya, p0z, 0f, u0, 0f, -1f, 0f, r, g, bl);
    }

    /** Wall between an upper edge (a->b at ya/yb) and a lower edge (c->d at yc/yd); flip chooses the winding. */
    private static void vquad(MeshBuilder mb, float ax, float az, float bx, float bz, float ya, float yb,
                              float cx, float cz, float dx, float dz, float yc, float yd, float nx, float nz, float shade, float u0, float u1, boolean flip) {
        float l = (float) Math.sqrt(nx * nx + nz * nz); if (l > 1e-4f) { nx /= l; nz /= l; }
        float r = CR * shade, g = CG * shade, b = CB * shade;
        if (!flip) mb.quad(ax, ya, az, u0, ya / 4f, cx, yc, cz, u0, yc / 4f, dx, yd, dz, u1, yd / 4f, bx, yb, bz, u1, yb / 4f, nx, 0f, nz, r, g, b);
        else mb.quad(bx, yb, bz, u1, yb / 4f, dx, yd, dz, u1, yd / 4f, cx, yc, cz, u0, yc / 4f, ax, ya, az, u0, ya / 4f, nx, 0f, nz, r, g, b);
    }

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
                0f, 1f, 0f, r * 1.05f, g * 1.05f, bl * 1.05f);
    }

    private static void rail(MeshBuilder mb, float ax, float ay, float az, float bx, float by, float bz, float w, float hh,
                             float r, float g, float bl) {
        float dx = bx - ax, dz = bz - az, l = (float) Math.sqrt(dx * dx + dz * dz);
        float vx, vz;
        if (l < 1e-4f) { vx = w; vz = 0f; } else { vx = -dz / l * w; vz = dx / l * w; }
        mb.quad(ax - vx, ay + hh, az - vz, 0f, 0f, ax + vx, ay + hh, az + vz, 0.05f, 0f, bx + vx, by + hh, bz + vz, 0.05f, 0.5f, bx - vx, by + hh, bz - vz, 0f, 0.5f,
                0f, 1f, 0f, r * 1.2f, g * 1.2f, bl * 1.2f);
        mb.quad(ax + vx, ay + hh, az + vz, 0f, 0f, ax + vx, ay - hh, az + vz, 0.05f, 0f, bx + vx, by - hh, bz + vz, 0.05f, 0.5f, bx + vx, by + hh, bz + vz, 0f, 0.5f,
                vx / w, 0f, vz / w, r, g, bl);
        mb.quad(bx - vx, by + hh, bz - vz, 0f, 0f, bx - vx, by - hh, bz - vz, 0.05f, 0f, ax - vx, ay - hh, az - vz, 0.05f, 0.5f, ax - vx, ay + hh, az - vz, 0f, 0.5f,
                -vx / w, 0f, -vz / w, r, g, bl);
        mb.quad(bx - vx, by - hh, bz - vz, 0f, 0f, bx + vx, by - hh, bz + vz, 0.05f, 0f, ax + vx, ay - hh, az + vz, 0.05f, 0.5f, ax - vx, ay - hh, az - vz, 0f, 0.5f,
                0f, -1f, 0f, r * 0.6f, g * 0.6f, bl * 0.6f);
    }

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
