package com.godex.gxfps;

import android.content.res.AssetManager;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * GX DeadZone v6 - "Erangel"-style 4x4 km battle royale island.
 * Reads the offline layout (assets/map/erangel_layout.json + erangel_h.bin) and instantiates every
 * building (houses, apartments, school, warehouses, hangars, barracks, prison, container yards),
 * bridges, compound walls, forests, rocks, loot and vehicles onto the streamed heightfield.
 */
public final class BigMap {

    private BigMap() {}

    public static final float SIZE = 4000f;

    public static final class Poi {
        public String name, kind;
        public float x, z, r, y;
    }

    /** Island metadata shared with the renderer & BR director. */
    public static final class Data {
        public final List<Poi> pois = new ArrayList<Poi>();
        public int chunks;                    // per side
        public float chunkSize;
        // per chunk index lists (by element centre)
        public int[][] cWalls, cSlabs, cStairs, cDecor, cRoofs;
        // per chunk instanced vegetation {x,y,z,scale}*n
        public float[][] cTreesBroad, cTreesPine, cRocks;
        // per chunk far proxy boxes (11-float vertices)
        public float[][] cProxy;
        public final List<float[]> buildings = new ArrayList<float[]>(); // {type,x,z,rot,baseY,w,d,tier}
        public final List<float[]> lootSpots = new ArrayList<float[]>(); // {x,y,z,tier}
        public final List<float[]> roads = new ArrayList<float[]>();     // minimap polylines (flattened xz pairs)
    }

    private static final List<float[]> LOOT = new ArrayList<float[]>();

    // ------------------------------------------------------------------ public entry
    public static Level.MapDef build(AssetManager am, Terrain t) throws Exception {
        String js = new String(GxAssets.readAll(am, "map/erangel_layout.json"), "UTF-8");
        JSONObject L = new JSONObject(js);
        Level.MapDef m = new Level.MapDef();
        m.worldSize = (float) L.optDouble("size", SIZE);
        m.terrain = t;
        Data d = new Data();
        m.big = d;
        Random rng = new Random(424242L);

        JSONArray pois = L.getJSONArray("pois");
        for (int i = 0; i < pois.length(); i++) {
            JSONObject o = pois.getJSONObject(i);
            Poi p = new Poi();
            p.name = o.getString("name");
            p.kind = o.getString("kind");
            p.x = (float) o.getDouble("x");
            p.z = (float) o.getDouble("z");
            p.r = (float) o.getDouble("r");
            p.y = t.height(p.x, p.z);
            d.pois.add(p);
        }

        synchronized (Level.PENDING_DECOR) {
            JSONArray bl = L.getJSONArray("buildings");
            for (int i = 0; i < bl.length(); i++) {
                JSONArray b = bl.getJSONArray(i);
                int type = b.getInt(0);
                float x = (float) b.getDouble(1), z = (float) b.getDouble(2);
                int rot = b.getInt(3);
                float by = (float) b.getDouble(4);
                int variant = b.getInt(7);
                int tier = tierAt(d, x, z);
                instantiate(m, type, x, z, rot, by, variant, tier, rng);
                d.buildings.add(new float[]{type, x, z, rot, by, (float) b.getDouble(5), (float) b.getDouble(6), tier});
            }

            // compound / prison perimeter walls
            JSONArray wl = L.getJSONArray("walls");
            for (int i = 0; i < wl.length(); i++) {
                JSONArray w = wl.getJSONArray(i);
                float ax = (float) w.getDouble(0), az = (float) w.getDouble(1), bx = (float) w.getDouble(2), bz = (float) w.getDouble(3);
                float hgt = (float) w.getDouble(5);
                float len = (float) Math.hypot(bx - ax, bz - az);
                int segs = Math.max(1, (int) (len / 12f));
                for (int s = 0; s < segs; s++) {
                    float t0 = s / (float) segs, t1 = (s + 1) / (float) segs;
                    float x0 = ax + (bx - ax) * t0, z0 = az + (bz - az) * t0, x1 = ax + (bx - ax) * t1, z1 = az + (bz - az) * t1;
                    float gy = Math.min(t.height(x0, z0), t.height(x1, z1)) - 0.6f;
                    float top = Math.max(t.height(x0, z0), t.height(x1, z1)) + hgt;
                    if (Math.abs(bx - ax) > Math.abs(bz - az)) m.walls.add(new Level.WallBox(x0, gy, z0 - 0.3f, x1, top, z0 + 0.3f, 6));
                    else m.walls.add(new Level.WallBox(x0 - 0.3f, gy, z0, x0 + 0.3f, top, z1, 6));
                    // razor-wire crown (visual)
                    m.decor.add(new float[]{Math.min(x0, x1) - 0.35f, top, Math.min(z0, z1) - 0.35f, Math.max(x0, x1) + 0.35f, top + 0.12f, Math.max(z0, z1) + 0.35f, 0});
                }
            }
        }

        // bridges (axis-aligned decks along the dominant direction) + rails + piers
        JSONArray br = L.getJSONArray("bridges");
        for (int i = 0; i < br.length(); i++) {
            JSONObject o = br.getJSONObject(i);
            float x0 = (float) o.getDouble("x0"), z0 = (float) o.getDouble("z0"), x1 = (float) o.getDouble("x1"), z1 = (float) o.getDouble("z1");
            float y = (float) o.getDouble("y"), w = (float) o.getDouble("w");
            addBridge(m, x0, z0, x1, z1, y, w);
        }

        // vegetation & rocks -> collision props (rendered instanced per chunk)
        JSONArray tr = L.getJSONArray("trees");
        for (int i = 0; i < tr.length(); i++) {
            JSONArray a = tr.getJSONArray(i);
            float x = (float) a.getDouble(0), z = (float) a.getDouble(1);
            Level.EnvProp p = new Level.EnvProp(0, x, t.height(x, z) - 0.15f, z, 0.32f * (float) a.getDouble(3));
            p.kind = a.getInt(2);
            p.scale = (float) a.getDouble(3);
            m.props.add(p);
        }
        JSONArray rk = L.getJSONArray("rocks");
        for (int i = 0; i < rk.length(); i++) {
            JSONArray a = rk.getJSONArray(i);
            float x = (float) a.getDouble(0), z = (float) a.getDouble(1), s = (float) a.getDouble(2);
            Level.EnvProp p = new Level.EnvProp(1, x, t.height(x, z) - 0.25f * s, z, 0.75f * s);
            p.kind = i & 3;
            p.scale = s;
            m.props.add(p);
        }

        JSONArray vh = L.getJSONArray("vehicles");
        for (int i = 0; i < vh.length(); i++) {
            JSONArray a = vh.getJSONArray(i);
            m.vehicles.add(new float[]{a.getInt(3), (float) a.getDouble(0), (float) a.getDouble(1), (float) a.getDouble(2)});
        }

        JSONArray rd = L.getJSONArray("roads");
        for (int i = 0; i < rd.length(); i++) {
            JSONObject o = rd.getJSONObject(i);
            JSONArray pts = o.getJSONArray("pts");
            float[] f = new float[pts.length() * 2 + 1];
            f[0] = o.getInt("kind");
            for (int k = 0; k < pts.length(); k++) {
                JSONArray p = pts.getJSONArray(k);
                f[1 + k * 2] = (float) p.getDouble(0);
                f[2 + k * 2] = (float) p.getDouble(1);
            }
            d.roads.add(f);
        }

        // loot: every building interior spot gets a weighted roll (military & school = high tier)
        for (int i = 0; i < d.lootSpots.size(); i++) {
            float[] s = d.lootSpots.get(i);
            int tier = (int) s[3];
            float chance = tier >= 2 ? 0.92f : (tier == 1 ? 0.78f : 0.62f);
            if (rng.nextFloat() > chance) continue;
            int pk = rollLoot(rng, tier);
            m.pickups.add(new float[]{pk, s[0], s[1], s[2]});
            if (rng.nextFloat() < 0.35f) m.pickups.add(new float[]{Level.PK_AMMO, s[0] + 0.9f, s[1], s[2] + 0.5f});
        }

        // spawns = POI centres (used by TDM/fallback logic)
        for (Poi p : d.pois) m.spawns.add(new float[]{p.x, t.height(p.x, p.z), p.z});
        m.playerX = d.pois.get(0).x; m.playerZ = d.pois.get(0).z; m.playerY = t.height(m.playerX, m.playerZ);
        m.playerYaw = 0f;

        partitionChunks(m, t);
        m.grid = new SpatialGrid(m, 8f);
        return m;
    }

    private static int tierAt(Data d, float x, float z) {
        int tier = 0;
        for (Poi p : d.pois) {
            float dx = x - p.x, dz = z - p.z;
            if (dx * dx + dz * dz < (p.r * 1.4f) * (p.r * 1.4f)) {
                if (p.kind.equals("military")) return 2;
                if (p.kind.equals("school") || p.kind.equals("prison") || p.kind.equals("city")) tier = Math.max(tier, 1);
            }
        }
        return tier;
    }

    private static int rollLoot(Random r, int tier) {
        int v = r.nextInt(100);
        if (tier >= 2) {
            if (v < 14) return Level.PK_SCAR;
            if (v < 24) return Level.PK_AWM;
            if (v < 36) return Level.PK_VEST;
            if (v < 48) return Level.PK_HELMET;
            if (v < 60) return Level.PK_MEDKIT;
            if (v < 70) return Level.PK_GLOO;
            if (v < 80) return Level.PK_MP40;
            return Level.PK_AMMO;
        }
        if (v < 22) return Level.PK_AMMO;
        if (v < 38) return Level.PK_MEDKIT;
        if (v < 49) return Level.PK_MP40;
        if (v < 58) return Level.PK_SHOTGUN;
        if (v < 66 + tier * 3) return Level.PK_SCAR;
        if (v < 68 + tier * 3) return Level.PK_AWM;
        if (v < 78) return Level.PK_GLOO;
        if (v < 89) return Level.PK_VEST;
        return Level.PK_HELMET;
    }

    // ------------------------------------------------------------------ building instancing
    private static final int[] HOUSE_TEX = {1, 2, 4, 1};

    private static void instantiate(Level.MapDef g, int type, float x, float z, int rot, float by, int variant, int tier, Random rng) {
        Level.MapDef loc = new Level.MapDef();
        Level.PENDING_DECOR.clear();
        Level.PENDING_ROOFS.clear();
        LOOT.clear();
        int tex = HOUSE_TEX[variant & 3];
        switch (type) {
            case 0: {
                float W = 10.5f, D = 9.0f;
                Level.addTwoStoryHouse(loc, -W / 2, -D / 2, W, D, tex);
                LOOT.add(new float[]{1.5f, 0.02f, 0f}); LOOT.add(new float[]{2.0f, 3.02f, -1.5f}); LOOT.add(new float[]{-2.6f, 0.02f, 2.6f});
                break;
            }
            case 1: {
                float W = 8.5f, D = 7.5f;
                Level.addRoofClimbHouse(loc, -W / 2, -D / 2, W, D, tex, (variant & 1) == 0);
                LOOT.add(new float[]{0.5f, 0.02f, 0.3f}); LOOT.add(new float[]{1.5f, 3.12f, 1.0f});
                break;
            }
            case 2: hut(loc, 6.5f, 5.5f, tex); break;
            case 3: warehouse(loc, 18f, 12f); break;
            case 4: apartment(loc, 12f, 10f, (variant & 1) == 0 ? 6 : tex); break;
            case 5: school(loc); break;
            case 6: container(loc, variant); break;
            case 7: hangar(loc); break;
            case 8: Level.addWatchtower(loc, -2.3f, -2.3f); LOOT.add(new float[]{0f, 3.42f, 0f}); break;
            case 9: barracks(loc); break;
            case 11: prison(loc); break;
            default: hut(loc, 6.5f, 5.5f, tex); break;
        }
        // transform & merge
        for (Level.WallBox w : loc.walls) {
            float[] r = rotBox(w.x0, w.z0, w.x1, w.z1, rot);
            g.walls.add(new Level.WallBox(x + r[0], by + w.y0, z + r[1], x + r[2], by + w.y1, z + r[3], w.tex));
        }
        // a buried plinth under every building so slopes never show gaps
        for (Level.FloorSlab s : loc.slabs) {
            float[] r = rotBox(s.x0, s.z0, s.x1, s.z1, rot);
            g.slabs.add(new Level.FloorSlab(x + r[0], z + r[1], x + r[2], z + r[3], by + s.yTop, s.thickness, s.tex));
        }
        for (Level.StairRamp s : loc.stairs) {
            float[] r = rotBox(s.x0, s.z0, s.x1, s.z1, rot);
            g.stairs.add(new Level.StairRamp(x + r[0], z + r[1], x + r[2], z + r[3], by + s.yLow, by + s.yHigh, rotDir(s.dir, rot), s.tex));
        }
        for (float[] dcr : Level.PENDING_DECOR) {
            float[] r = rotBox(dcr[0], dcr[2], dcr[3], dcr[5], rot);
            g.decor.add(new float[]{x + r[0], by + dcr[1], z + r[1], x + r[2], by + dcr[4], z + r[3], dcr[6]});
        }
        for (float[] rf : Level.PENDING_ROOFS) {
            float[] r = rotBox(rf[0], rf[1], rf[2], rf[3], rot);
            g.roofs.add(new float[]{x + r[0], z + r[1], x + r[2], z + r[3], by + rf[4], rf[5]});
        }
        for (float[] lp : LOOT) {
            float[] p = rotPt(lp[0], lp[2], rot);
            g.big.lootSpots.add(new float[]{x + p[0], by + lp[1], z + p[1], tier});
        }
        // foundation plinth (visual + walkable step) hides terrain seams on slopes
        Level.PENDING_DECOR.clear();
        Level.PENDING_ROOFS.clear();
    }

    /** Rotate a local AABB by rot*90 degrees about the origin (exact for right angles). */
    private static float[] rotBox(float x0, float z0, float x1, float z1, int rot) {
        float[] a = rotPt(x0, z0, rot), b = rotPt(x1, z1, rot);
        return new float[]{Math.min(a[0], b[0]), Math.min(a[1], b[1]), Math.max(a[0], b[0]), Math.max(a[1], b[1])};
    }

    private static float[] rotPt(float x, float z, int rot) {
        switch (rot & 3) {
            case 1: return new float[]{z, -x};
            case 2: return new float[]{-x, -z};
            case 3: return new float[]{-z, x};
            default: return new float[]{x, z};
        }
    }

    /** Stair climb direction after rotation (0:+z 1:-z 2:+x 3:-x). */
    private static int rotDir(int dir, int rot) {
        float dx = dir == 2 ? 1 : (dir == 3 ? -1 : 0);
        float dz = dir == 0 ? 1 : (dir == 1 ? -1 : 0);
        float[] r = rotPt(dx, dz, rot);
        if (r[1] > 0.5f) return 0;
        if (r[1] < -0.5f) return 1;
        if (r[0] > 0.5f) return 2;
        return 3;
    }

    // ------------------------------------------------------------------ building types (local frame, centred)
    private static void seg(Level.MapDef m, float x0, float z0, float x1, float z1, float y0, float y1, int mode, int tex) {
        Level.addWallSegWithDoorOrWin(m.walls, x0, z0, x1, z1, y0, y1, mode, tex);
    }

    private static void hut(Level.MapDef m, float W, float D, int tex) {
        float h = 2.9f, hx = -W / 2, hz = -D / 2;
        seg(m, hx, hz + D, hx + W, hz + D, 0, h, 1, tex);
        seg(m, hx, hz, hx + W, hz, 0, h, 2, tex);
        seg(m, hx, hz, hx, hz + D, 0, h, 2, tex);
        seg(m, hx + W, hz, hx + W, hz + D, 0, h, 0, tex);
        m.slabs.add(new Level.FloorSlab(hx - 0.2f, hz - 0.2f, hx + W + 0.2f, hz + D + 0.2f, h + 0.18f, 0.2f, 5));
        Level.PENDING_ROOFS.add(new float[]{hx - 0.45f, hz - 0.45f, hx + W + 0.45f, hz + D + 0.45f, h + 0.18f, 1.35f});
        LOOT.add(new float[]{0f, 0.02f, 0f});
    }

    private static void warehouse(Level.MapDef m, float W, float D) {
        float h = 6.4f, hx = -W / 2, hz = -D / 2, t = 0.3f;
        // front: wide roller-door opening (5 m)
        m.walls.add(new Level.WallBox(hx, 0, hz + D - t / 2, -2.5f, h, hz + D + t / 2, 3));
        m.walls.add(new Level.WallBox(2.5f, 0, hz + D - t / 2, hx + W, h, hz + D + t / 2, 3));
        m.walls.add(new Level.WallBox(-2.5f, 4.4f, hz + D - t / 2, 2.5f, h, hz + D + t / 2, 3));
        seg(m, hx, hz, hx + W, hz, 0, h, 1, 3);
        seg(m, hx, hz, hx, hz + D, 0, h, 2, 3);
        seg(m, hx + W, hz, hx + W, hz + D, 0, h, 2, 3);
        m.slabs.add(new Level.FloorSlab(hx - 0.3f, hz - 0.3f, hx + W + 0.3f, hz + D + 0.3f, h + 0.2f, 0.25f, 3));
        Level.PENDING_ROOFS.add(new float[]{hx - 0.5f, hz - 0.5f, hx + W + 0.5f, hz + D + 0.5f, h + 0.2f, 1.1f});
        // mezzanine along the back + stairs + rail
        float mz1 = hz + 3.6f;
        m.slabs.add(new Level.FloorSlab(hx + 2.2f, hz, hx + W, mz1, 3.2f, 0.2f, 5));
        m.slabs.add(new Level.FloorSlab(hx, hz, hx + 2.2f, hz + 1.2f, 3.2f, 0.2f, 5));
        m.stairs.add(new Level.StairRamp(hx + 0.4f, hz + 1.2f, hx + 2.1f, hz + 6.6f, 0f, 3.2f, 1, 5));
        m.walls.add(new Level.WallBox(hx + 2.2f, 3.2f, mz1 - 0.08f, hx + W, 4.2f, mz1 + 0.08f, 6));
        // cover crates
        m.walls.add(new Level.WallBox(-1.0f, 0, 0.5f, 0.4f, 1.4f, 1.9f, 7));
        m.walls.add(new Level.WallBox(3.2f, 0, -0.6f, 4.6f, 1.4f, 0.8f, 7));
        m.walls.add(new Level.WallBox(3.2f, 1.4f, -0.6f, 4.6f, 2.8f, 0.8f, 7));
        m.walls.add(new Level.WallBox(-6.5f, 0, 1.8f, -5.1f, 1.4f, 3.2f, 7));
        LOOT.add(new float[]{0f, 0.02f, -1.0f}); LOOT.add(new float[]{4f, 3.22f, hz + 1.8f}); LOOT.add(new float[]{-4f, 0.02f, 3.5f});
    }

    private static void apartment(Level.MapDef m, float W, float D, int tex) {
        float hx = -W / 2, hz = -D / 2;
        float[] fl = {0f, 3f, 6f, 9f};
        for (int f = 0; f < 3; f++) {
            seg(m, hx, hz + D, hx + W, hz + D, fl[f], fl[f + 1], f == 0 ? 1 : 2, tex);
            seg(m, hx, hz, hx + W, hz, fl[f], fl[f + 1], 2, tex);
            seg(m, hx, hz, hx, hz + D, fl[f], fl[f + 1], 2, tex);
            seg(m, hx + W, hz, hx + W, hz + D, fl[f], fl[f + 1], 2, tex);
            Level.decorBox(hx - 0.2f, fl[f + 1] - 0.12f, hz - 0.2f, hx + W + 0.2f, fl[f + 1] + 0.06f, hz - 0.12f, 0);
            Level.decorBox(hx - 0.2f, fl[f + 1] - 0.12f, hz + D + 0.12f, hx + W + 0.2f, fl[f + 1] + 0.06f, hz + D + 0.2f, 0);
        }
        float sx0 = hx + 0.35f, sx1 = hx + 2.15f, sz0 = hz + 1.3f, sz1 = hz + D - 1.4f;
        float ex0 = hx + W - 2.15f, ex1 = hx + W - 0.35f;
        m.stairs.add(new Level.StairRamp(sx0, sz0, sx1, sz1, 0f, 3f, 0, 5));
        m.slabs.add(new Level.FloorSlab(sx1, hz, hx + W, hz + D, 3f, 0.22f, 5));
        m.slabs.add(new Level.FloorSlab(hx, hz, sx1, sz0, 3f, 0.22f, 5));
        m.slabs.add(new Level.FloorSlab(hx, sz1, sx1, hz + D, 3f, 0.22f, 5));
        m.stairs.add(new Level.StairRamp(ex0, sz0, ex1, sz1, 3f, 6f, 1, 5));
        m.slabs.add(new Level.FloorSlab(hx, hz, ex0, hz + D, 6f, 0.22f, 5));
        m.slabs.add(new Level.FloorSlab(ex0, hz, hx + W, sz0, 6f, 0.22f, 5));
        m.slabs.add(new Level.FloorSlab(ex0, sz1, hx + W, hz + D, 6f, 0.22f, 5));
        m.slabs.add(new Level.FloorSlab(hx - 0.3f, hz - 0.3f, hx + W + 0.3f, hz + D + 0.3f, 9.2f, 0.25f, 6));
        m.walls.add(new Level.WallBox(hx - 0.3f, 9.2f, hz - 0.3f, hx + W + 0.3f, 10.1f, hz - 0.05f, 6));
        m.walls.add(new Level.WallBox(hx - 0.3f, 9.2f, hz + D + 0.05f, hx + W + 0.3f, 10.1f, hz + D + 0.3f, 6));
        m.walls.add(new Level.WallBox(hx - 0.3f, 9.2f, hz - 0.3f, hx - 0.05f, 10.1f, hz + D + 0.3f, 6));
        m.walls.add(new Level.WallBox(hx + W + 0.05f, 9.2f, hz - 0.3f, hx + W + 0.3f, 10.1f, hz + D + 0.3f, 6));
        float[][] c = {{hx, hz}, {hx + W, hz}, {hx, hz + D}, {hx + W, hz + D}};
        for (float[] p : c) m.walls.add(new Level.WallBox(p[0] - 0.22f, 0f, p[1] - 0.22f, p[0] + 0.22f, 9.3f, p[1] + 0.22f, 6));
        LOOT.add(new float[]{2f, 0.02f, 0f}); LOOT.add(new float[]{0f, 3.02f, -2f}); LOOT.add(new float[]{-2f, 6.02f, 1.5f});
    }

    private static void school(Level.MapDef m) {
        float x0 = -20f, x1 = 20f, z0 = -11f, z1 = 3f, h1 = 3.4f, h2 = 6.8f;
        int tex = 4;
        int[] front = {2, 1, 2, 1, 2}, back = {2, 2, 1, 2, 2};
        for (int s = 0; s < 5; s++) {
            float a = x0 + s * 8f, b = a + 8f;
            seg(m, a, z1, b, z1, 0, h1, front[s], tex);
            seg(m, a, z0, b, z0, 0, h1, back[s], tex);
            seg(m, a, z1, b, z1, h1, h2, 2, tex);
            seg(m, a, z0, b, z0, h1, h2, 2, tex);
        }
        seg(m, x0, z0, x0, z1, 0, h1, 1, tex);
        seg(m, x1, z0, x1, z1, 0, h1, 2, tex);
        seg(m, x0, z0, x0, z1, h1, h2, 2, tex);
        seg(m, x1, z0, x1, z1, h1, h2, 2, tex);
        for (float px = -12f; px <= 12.1f; px += 8f) {
            seg(m, px, z0, px, z1, 0, h1, 1, 6);
            seg(m, px, z0, px, z1, h1, h2, 1, 6);
        }
        m.stairs.add(new Level.StairRamp(x0 + 0.4f, z0 + 1.5f, x0 + 2.2f, z0 + 9.5f, 0f, h1, 0, 5));
        m.stairs.add(new Level.StairRamp(x1 - 2.2f, z0 + 1.5f, x1 - 0.4f, z0 + 9.5f, 0f, h1, 0, 5));
        m.slabs.add(new Level.FloorSlab(x0 + 2.2f, z0, x1 - 2.2f, z1, h1, 0.24f, 6));
        m.slabs.add(new Level.FloorSlab(x0, z0, x0 + 2.2f, z0 + 1.5f, h1, 0.24f, 6));
        m.slabs.add(new Level.FloorSlab(x0, z0 + 9.5f, x0 + 2.2f, z1, h1, 0.24f, 6));
        m.slabs.add(new Level.FloorSlab(x1 - 2.2f, z0, x1, z0 + 1.5f, h1, 0.24f, 6));
        m.slabs.add(new Level.FloorSlab(x1 - 2.2f, z0 + 9.5f, x1, z1, h1, 0.24f, 6));
        m.slabs.add(new Level.FloorSlab(x0 - 0.3f, z0 - 0.3f, x1 + 0.3f, z1 + 0.3f, h2 + 0.2f, 0.26f, 6));
        m.walls.add(new Level.WallBox(x0 - 0.3f, h2 + 0.2f, z0 - 0.3f, x1 + 0.3f, h2 + 1.2f, z0, 6));
        m.walls.add(new Level.WallBox(x0 - 0.3f, h2 + 0.2f, z1, x1 + 0.3f, h2 + 1.2f, z1 + 0.3f, 6));
        m.walls.add(new Level.WallBox(x0 - 0.3f, h2 + 0.2f, z0, x0, h2 + 1.2f, z1, 6));
        m.walls.add(new Level.WallBox(x1, h2 + 0.2f, z0, x1 + 0.3f, h2 + 1.2f, z1, 6));
        // exterior roof access stairs (east)
        m.stairs.add(new Level.StairRamp(x1 + 0.3f, z0 + 0.5f, x1 + 2.1f, z1 - 0.5f, 0f, h2 + 0.2f, 1, 6));
        // courtyard fence with gate + water-tower-ish cover blocks
        m.walls.add(new Level.WallBox(x0, 0, 10.8f, -2.5f, 1.2f, 11.1f, 6));
        m.walls.add(new Level.WallBox(2.5f, 0, 10.8f, x1, 1.2f, 11.1f, 6));
        m.walls.add(new Level.WallBox(x0 - 0.15f, 0, z1, x0 + 0.15f, 1.2f, 11.1f, 6));
        m.walls.add(new Level.WallBox(x1 - 0.15f, 0, z1, x1 + 0.15f, 1.2f, 11.1f, 6));
        m.walls.add(new Level.WallBox(-9f, 0, 6f, -7f, 1.1f, 7f, 6));
        m.walls.add(new Level.WallBox(7f, 0, 6f, 9f, 1.1f, 7f, 6));
        for (float lx = -16f; lx <= 16.1f; lx += 8f) {
            LOOT.add(new float[]{lx, 0.02f, -4f});
            LOOT.add(new float[]{lx, h1 + 0.02f, -6f});
        }
        LOOT.add(new float[]{0f, h2 + 0.22f, -4f});
    }

    private static void container(Level.MapDef m, int variant) {
        m.walls.add(new Level.WallBox(-6.1f, 0, -1.25f, 6.1f, 2.6f, 1.25f, 7));
        m.slabs.add(new Level.FloorSlab(-6.1f, -1.25f, 6.1f, 1.25f, 2.62f, 0.02f, 7));
        if ((variant & 1) == 1) {
            m.walls.add(new Level.WallBox(-6.1f, 2.62f, -1.25f, 6.1f, 5.22f, 1.25f, 3));
            m.slabs.add(new Level.FloorSlab(-6.1f, -1.25f, 6.1f, 1.25f, 5.24f, 0.02f, 3));
        }
        LOOT.add(new float[]{0f, 0.02f, 2.0f});
    }

    private static void hangar(Level.MapDef m) {
        float W = 26f, D = 16f, h = 9f, hx = -W / 2, hz = -D / 2, t = 0.35f;
        m.walls.add(new Level.WallBox(hx, 0, hz + D - t / 2, -6.5f, h, hz + D + t / 2, 3));
        m.walls.add(new Level.WallBox(6.5f, 0, hz + D - t / 2, hx + W, h, hz + D + t / 2, 3));
        m.walls.add(new Level.WallBox(-6.5f, 6.8f, hz + D - t / 2, 6.5f, h, hz + D + t / 2, 3));
        seg(m, hx, hz, hx + W, hz, 0, h, 1, 3);
        seg(m, hx, hz, hx, hz + D, 0, h, 1, 3);
        seg(m, hx + W, hz, hx + W, hz + D, 0, h, 2, 3);
        m.slabs.add(new Level.FloorSlab(hx - 0.4f, hz - 0.4f, hx + W + 0.4f, hz + D + 0.4f, h + 0.25f, 0.3f, 3));
        Level.PENDING_ROOFS.add(new float[]{hx - 0.6f, hz - 0.6f, hx + W + 0.6f, hz + D + 0.6f, h + 0.25f, 2.2f});
        m.walls.add(new Level.WallBox(-3f, 0, -2f, 3f, 1.6f, 0.5f, 7));
        m.walls.add(new Level.WallBox(-10f, 0, -6f, -7.5f, 2.6f, -3.5f, 7));
        m.walls.add(new Level.WallBox(8f, 0, -6.5f, 11f, 2.6f, -4.5f, 7));
        LOOT.add(new float[]{0f, 0.02f, 3f}); LOOT.add(new float[]{-8f, 0.02f, 2f}); LOOT.add(new float[]{9f, 0.02f, 0f});
    }

    private static void barracks(Level.MapDef m) {
        float W = 20f, D = 8f, h = 3.2f, hx = -W / 2, hz = -D / 2;
        int[] fm = {1, 2, 2, 1};
        for (int s = 0; s < 4; s++) {
            float a = hx + s * 5f;
            seg(m, a, hz + D, a + 5f, hz + D, 0, h, fm[s], 6);
            seg(m, a, hz, a + 5f, hz, 0, h, 2, 6);
        }
        seg(m, hx, hz, hx, hz + D, 0, h, 1, 6);
        seg(m, hx + W, hz, hx + W, hz + D, 0, h, 2, 6);
        seg(m, 0, hz, 0, hz + D, 0, h, 1, 6);
        m.slabs.add(new Level.FloorSlab(hx - 0.2f, hz - 0.2f, hx + W + 0.2f, hz + D + 0.2f, h + 0.1f, 0.22f, 6));
        m.walls.add(new Level.WallBox(hx - 0.2f, h + 0.1f, hz - 0.2f, hx + W + 0.2f, h + 0.95f, hz, 6));
        m.stairs.add(new Level.StairRamp(hx - 2.0f, hz + 0.6f, hx - 0.2f, hz + D - 0.6f, 0f, h + 0.1f, 1, 6));
        LOOT.add(new float[]{-5f, 0.02f, 0f}); LOOT.add(new float[]{5f, 0.02f, 0f}); LOOT.add(new float[]{0f, h + 0.12f, 1f});
    }

    private static void prison(Level.MapDef m) {
        float x0 = -17f, x1 = 17f, z0 = -12f, z1 = 0f, h1 = 3.2f, h2 = 6.4f;
        for (int s = 0; s < 4; s++) {
            float a = x0 + s * 8.5f, b = a + 8.5f;
            seg(m, a, z1, b, z1, 0, h1, s == 1 || s == 2 ? 1 : 2, 6);
            seg(m, a, z0, b, z0, 0, h1, 2, 6);
            seg(m, a, z1, b, z1, h1, h2, 2, 6);
            seg(m, a, z0, b, z0, h1, h2, 2, 6);
        }
        seg(m, x0, z0, x0, z1, 0, h1, 1, 6);
        seg(m, x1, z0, x1, z1, 0, h1, 2, 6);
        seg(m, x0, z0, x0, z1, h1, h2, 2, 6);
        seg(m, x1, z0, x1, z1, h1, h2, 2, 6);
        for (float cx = -13f; cx <= 13.1f; cx += 4.3f) m.walls.add(new Level.WallBox(cx - 0.12f, 0, z0, cx + 0.12f, h1, z0 + 4.5f, 6));
        m.stairs.add(new Level.StairRamp(x0 + 0.4f, z0 + 5f, x0 + 2.2f, z1 - 0.6f, 0f, h1, 1, 6));
        m.slabs.add(new Level.FloorSlab(x0 + 2.2f, z0, x1, z1, h1, 0.24f, 6));
        m.slabs.add(new Level.FloorSlab(x0, z0, x0 + 2.2f, z0 + 5f, h1, 0.24f, 6));
        m.slabs.add(new Level.FloorSlab(x0 - 0.3f, z0 - 0.3f, x1 + 0.3f, z1 + 0.3f, h2 + 0.2f, 0.26f, 6));
        LOOT.add(new float[]{-8f, 0.02f, -3f}); LOOT.add(new float[]{8f, 0.02f, -3f}); LOOT.add(new float[]{0f, h1 + 0.02f, -6f});
        LOOT.add(new float[]{-11f, 0.02f, -10f});
    }

    private static void addBridge(Level.MapDef m, float x0, float z0, float x1, float z1, float y, float w) {
        boolean ns = Math.abs(z1 - z0) >= Math.abs(x1 - x0);
        float hw = w * 0.5f;
        if (ns) {
            float xc = (x0 + x1) * 0.5f, za = Math.min(z0, z1) - 6f, zb = Math.max(z0, z1) + 6f;
            float xa = Math.min(x0, x1) - hw, xb = Math.max(x0, x1) + hw;
            m.slabs.add(new Level.FloorSlab(xa, za, xb, zb, y, 0.6f, 6));
            m.walls.add(new Level.WallBox(xa - 0.3f, y, za, xa, y + 1.1f, zb, 6));
            m.walls.add(new Level.WallBox(xb, y, za, xb + 0.3f, y + 1.1f, zb, 6));
            for (float z = za + 12f; z < zb - 8f; z += 24f) m.walls.add(new Level.WallBox(xc - 1.2f, -8f, z - 1.2f, xc + 1.2f, y - 0.6f, z + 1.2f, 6));
        } else {
            float zc = (z0 + z1) * 0.5f, xa = Math.min(x0, x1) - 6f, xb = Math.max(x0, x1) + 6f;
            float za = Math.min(z0, z1) - hw, zb = Math.max(z0, z1) + hw;
            m.slabs.add(new Level.FloorSlab(xa, za, xb, zb, y, 0.6f, 6));
            m.walls.add(new Level.WallBox(xa, y, za - 0.3f, xb, y + 1.1f, za, 6));
            m.walls.add(new Level.WallBox(xa, y, zb, xb, y + 1.1f, zb + 0.3f, 6));
            for (float x = xa + 12f; x < xb - 8f; x += 24f) m.walls.add(new Level.WallBox(x - 1.2f, -8f, zc - 1.2f, x + 1.2f, y - 0.6f, zc + 1.2f, 6));
        }
    }

    // ------------------------------------------------------------------ chunk partition + far proxies
    private static void partitionChunks(Level.MapDef m, Terrain t) {
        Data d = m.big;
        int C = t.chunks;
        float cs = t.chunkSize;
        d.chunks = C;
        d.chunkSize = cs;
        int NC = C * C;
        IntBag[] w = bags(NC), s = bags(NC), st = bags(NC), de = bags(NC), ro = bags(NC);
        for (int i = 0; i < m.walls.size(); i++) { Level.WallBox b = m.walls.get(i); w[cidx(C, cs, (b.x0 + b.x1) * 0.5f, (b.z0 + b.z1) * 0.5f)].add(i); }
        for (int i = 0; i < m.slabs.size(); i++) { Level.FloorSlab b = m.slabs.get(i); s[cidx(C, cs, (b.x0 + b.x1) * 0.5f, (b.z0 + b.z1) * 0.5f)].add(i); }
        for (int i = 0; i < m.stairs.size(); i++) { Level.StairRamp b = m.stairs.get(i); st[cidx(C, cs, (b.x0 + b.x1) * 0.5f, (b.z0 + b.z1) * 0.5f)].add(i); }
        for (int i = 0; i < m.decor.size(); i++) { float[] b = m.decor.get(i); de[cidx(C, cs, (b[0] + b[3]) * 0.5f, (b[2] + b[5]) * 0.5f)].add(i); }
        for (int i = 0; i < m.roofs.size(); i++) { float[] b = m.roofs.get(i); ro[cidx(C, cs, (b[0] + b[2]) * 0.5f, (b[1] + b[3]) * 0.5f)].add(i); }
        d.cWalls = toArr(w); d.cSlabs = toArr(s); d.cStairs = toArr(st); d.cDecor = toArr(de); d.cRoofs = toArr(ro);

        FloatBag[] tb = fbags(NC), tp = fbags(NC), rk = fbags(NC);
        for (Level.EnvProp p : m.props) {
            int c = cidx(C, cs, p.x, p.z);
            FloatBag bag = p.type == 1 ? rk[c] : (p.kind == 1 ? tp[c] : tb[c]);
            bag.add(p.x); bag.add(p.y); bag.add(p.z); bag.add(p.scale);
        }
        d.cTreesBroad = new float[NC][]; d.cTreesPine = new float[NC][]; d.cRocks = new float[NC][];
        for (int c = 0; c < NC; c++) { d.cTreesBroad[c] = tb[c].arr(); d.cTreesPine[c] = tp[c].arr(); d.cRocks[c] = rk[c].arr(); }

        // proxies: one coloured box + roof cap per building, grouped per chunk
        FloatBag[] px = fbags(NC);
        for (float[] b : d.buildings) {
            int type = (int) b[0];
            float x = b[1], z = b[2], by = b[4], bw = b[5], bd = b[6];
            float hgt = type == 4 ? 9.3f : (type == 5 || type == 11 ? 6.9f : (type == 7 ? 9.3f : (type == 3 ? 6.6f : (type == 0 ? 6.2f : (type == 6 ? 2.6f : (type == 8 ? 6.2f : 3.2f))))));
            float r = 0.86f, g = 0.80f, bl = 0.66f;
            if (type == 3 || type == 7) { r = 0.62f; g = 0.66f; bl = 0.68f; }
            else if (type == 6) { r = 0.75f; g = 0.30f; bl = 0.18f; }
            else if (type == 5) { r = 0.70f; g = 0.40f; bl = 0.32f; }
            else if (type == 4 || type == 9 || type == 11) { r = 0.70f; g = 0.70f; bl = 0.68f; }
            int c = cidx(C, cs, x, z);
            proxyBox(px[c], x, by + hgt * 0.5f, z, bw, hgt, bd, r, g, bl);
            if (type == 0 || type == 1 || type == 2 || type == 3)
                proxyBox(px[c], x, by + hgt + 0.6f, z, bw + 0.8f, 1.2f, bd + 0.8f, 0.62f, 0.30f, 0.20f);
        }
        d.cProxy = new float[NC][];
        for (int c = 0; c < NC; c++) d.cProxy[c] = px[c].arr();
    }

    private static void proxyBox(FloatBag f, float cx, float cy, float cz, float sx, float sy, float sz, float r, float g, float b) {
        float x0 = cx - sx / 2, x1 = cx + sx / 2, y0 = cy - sy / 2, y1 = cy + sy / 2, z0 = cz - sz / 2, z1 = cz + sz / 2;
        float[][] faces = {
                {x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1, 0, 0, 1},
                {x1, y0, z0, x0, y0, z0, x0, y1, z0, x1, y1, z0, 0, 0, -1},
                {x1, y0, z1, x1, y0, z0, x1, y1, z0, x1, y1, z1, 1, 0, 0},
                {x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0, -1, 0, 0},
                {x0, y1, z1, x1, y1, z1, x1, y1, z0, x0, y1, z0, 0, 1, 0}};
        int[] ord = {0, 1, 2, 0, 2, 3};
        for (float[] q : faces) {
            for (int k : ord) {
                f.add(q[k * 3]); f.add(q[k * 3 + 1]); f.add(q[k * 3 + 2]);
                f.add(q[12]); f.add(q[13]); f.add(q[14]);
                f.add(r); f.add(g); f.add(b);
                f.add(0.5f); f.add(0.5f);
            }
        }
    }

    static int cidx(int C, float cs, float x, float z) {
        int cx = (int) (x / cs), cz = (int) (z / cs);
        cx = cx < 0 ? 0 : (cx >= C ? C - 1 : cx);
        cz = cz < 0 ? 0 : (cz >= C ? C - 1 : cz);
        return cz * C + cx;
    }

    // tiny growable primitive bags
    static final class IntBag {
        int[] a = new int[16]; int n;
        void add(int v) { if (n == a.length) a = java.util.Arrays.copyOf(a, n * 2); a[n++] = v; }
    }

    static final class FloatBag {
        float[] a = new float[64]; int n;
        void add(float v) { if (n == a.length) a = java.util.Arrays.copyOf(a, n * 2); a[n++] = v; }
        float[] arr() { return java.util.Arrays.copyOf(a, n); }
    }

    private static IntBag[] bags(int n) { IntBag[] b = new IntBag[n]; for (int i = 0; i < n; i++) b[i] = new IntBag(); return b; }
    private static FloatBag[] fbags(int n) { FloatBag[] b = new FloatBag[n]; for (int i = 0; i < n; i++) b[i] = new FloatBag(); return b; }
    private static int[][] toArr(IntBag[] b) { int[][] r = new int[b.length][]; for (int i = 0; i < b.length; i++) r[i] = java.util.Arrays.copyOf(b[i].a, b[i].n); return r; }
}
